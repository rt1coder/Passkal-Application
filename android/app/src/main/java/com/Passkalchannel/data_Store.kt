// Saves your own channels and posts on the phone (JSON in SharedPreferences, one per account),
// plus the demo channels you deleted from your list.
package com.Passkalchannel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object Store {
    /** One store per Passkal account, so each account sees only its own channels. */
    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("passkal_store_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)

    fun saveOwned(ctx: Context, list: List<Channel>) {
        val arr = JSONArray()
        list.forEach { ch ->
            val posts = JSONArray()
            ch.posts.forEach { p ->
                posts.put(
                    JSONObject()
                        .put("id", p.id)
                        .put("date", p.date)
                        .put("text", p.text)
                        .put("image", p.imagePath ?: "")
                        .put("edited", p.edited)
                        .put("cloud", p.cloud)
                        .put("views", p.views)
                        .put("media", p.media?.toJson())
                        .put("ents", p.ents)
                        .put("rx", Rx12.toJson(p.rx))
                        .put("my", p.myRx)
                        .put("call", p.call)
                        .put("album", org.json.JSONArray().also { a -> p.album.forEach { m -> a.put(m.toJson()) } })
                        .put("lalbum", org.json.JSONArray().also { a -> p.localAlbum.forEach { a.put(it) } }),
                )
            }
            arr.put(
                JSONObject()
                    .put("id", ch.id)
                    .put("title", ch.title)
                    .put("username", ch.username)
                    .put("about", ch.about)
                    .put("subscribers", ch.subscribers)
                    .put("muted", ch.muted)
                    .put("photo", ch.photoPath ?: "")
                    .put("public", ch.isPublic)
                    .put("invite", ch.inviteLink)
                    .put("prot", ch.prot)
                    .put("created", ch.createdAt)
                    .put("cloud", ch.cloud)
                    .put("photo_key", ch.photoKey)
                    .put("photos", JSONArray(ch.photoKeys))
                    .put("interest", ch.interest)
                    .put("interests", JSONArray(ch.interests))
                    .put("verified", ch.verified)
                    .put("rev", ch.serverRev)
                    .put("rev_seen", ch.rev)
                    .put("last_text", ch.lastText)
                    .put("last_at", ch.lastAt)
                    .put("last_pid", ch.lastPid)
                    .put("top_pid", ch.topPid)
                    .put("rx_mode", ch.rxMode)
                    .put("rx_list", JSONArray(ch.rxList))
                    .put("posts", posts),
            )
        }
        prefs(ctx).edit().putString("owned", arr.toString()).apply()
    }

    fun loadOwned(ctx: Context): List<Channel> {
        val raw = prefs(ctx).getString("owned", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val postsArr = o.optJSONArray("posts") ?: JSONArray()
                val posts = (0 until postsArr.length()).map { j ->
                    val p = postsArr.getJSONObject(j)
                    Post(
                        id = p.optInt("id"),
                        date = p.optLong("date"),
                        text = p.optString("text"),
                        edited = p.optBoolean("edited"),
                        imagePath = p.optString("image").ifEmpty { null },
                    ).also {
                        it.cloud = p.optBoolean("cloud")
                        it.views = p.optInt("views")
                        it.media = p.optJSONObject("media")?.let { m -> CloudMedia.from(m) }
                        it.album = AlbumData.parse(p.optJSONArray("album"))
                        it.localAlbum = AlbumData.paths(p.optJSONArray("lalbum"))
                        it.ents = p.optString("ents")
                        it.rx = Rx12.parse(p.optJSONObject("rx"))
                        it.myRx = p.optString("my")
                    }
                }.toMutableList()
                Channel(
                    id = o.optLong("id"),
                    title = o.optString("title"),
                    username = o.optString("username"),
                    about = o.optString("about"),
                    subscribers = o.optInt("subscribers", 1),
                    muted = o.optBoolean("muted"),
                    posts = posts,
                    photoPath = o.optString("photo").ifEmpty { null },
                    isPublic = o.optBoolean("public", true),
                    inviteLink = o.optString("invite"),
                    owned = true,
                    createdAt = o.optLong("created"),
                ).also {
                    it.cloud = o.optBoolean("cloud")
                    it.prot = o.optBoolean("prot")
                    it.photoKey = o.optString("photo_key")
                    it.photoKeys = Cloud.keysOf(o.optJSONArray("photos"))
                    it.interest = o.optString("interest")
                    it.interests = Interests.fromJson(o)
                    it.verified = o.optBoolean("verified")
                    it.serverRev = o.optLong("rev")
                    it.rev = o.optLong("rev_seen")
                    it.lastText = o.optString("last_text")
                    it.lastAt = o.optLong("last_at")
                    it.lastPid = o.optInt("last_pid")
                    it.topPid = o.optInt("top_pid")
                    Rx12.readSettings(it, o)
                }
            }
        } catch (e: Throwable) { Watch.caught(e, "data_Store.kt:90");
            emptyList()
        }
    }

    /** Server channels you joined (their details only; the server has the rest). */
    fun saveJoined(ctx: Context, list: List<Channel>) {
        val arr = JSONArray()
        list.forEach { ch ->
            // Details + the last 100 posts and the picture already downloaded, so it opens at once.
            val posts = org.json.JSONArray()
            ch.posts.takeLast(100).forEach { posts.put(Cloud.postToJson(it)) }
            arr.put(Cloud.toJson(ch).put("posts", posts).put("photo_path", ch.photoPath ?: ""))
        }
        prefs(ctx).edit().putString("joined", arr.toString()).apply()
    }

    fun loadJoined(ctx: Context): List<Channel> = try {
        val arr = JSONArray(prefs(ctx).getString("joined", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Cloud.fromJson(o, owned = false).also { ch ->
                ch.photoPath = o.optString("photo_path").ifEmpty { null }?.takeIf { java.io.File(it).exists() }
                val posts = o.optJSONArray("posts")
                if (posts != null) for (k in 0 until posts.length()) Cloud.postFromJson(posts.getJSONObject(k)).takeIf { it.call.isEmpty() }?.let { ch.posts.add(it) }
            }
        }
    } catch (e: Throwable) { Watch.caught(e, "data_Store.kt:117");
        emptyList()
    }

    fun hiddenDemo(ctx: Context): Set<Long> =
        prefs(ctx).getString("hidden_demo", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }.toSet()

    fun hideDemo(ctx: Context, id: Long) {
        val set = hiddenDemo(ctx) + id
        prefs(ctx).edit().putString("hidden_demo", set.joinToString(",")).apply()
    }
}
