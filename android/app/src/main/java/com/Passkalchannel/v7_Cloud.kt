// v7: channels and profile on the Passkal server. The server decides (limits, names, owners);
// the phone keeps a copy so the lists open instantly and work for a moment without internet.
package com.Passkalchannel

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.security.SecureRandom
import org.json.JSONObject

object Cloud {
    @Volatile var listSynced = false
    /**
     * v36: two admins posting in the same channel at the same instant: one gets "busy" and sends again.
     * Up to 6 tries, each waiting a little longer, with a random part so the phones don't collide again.
     */
    fun busyWait(tries: Int): Long = 250L * (tries + 1) + (Math.random() * 400).toLong()

    private val main = Handler(Looper.getMainLooper())
    private var lastSync = 0L
    private var syncing = false

    /** Channels created / joined in the last minute: a list fetched just before doesn't drop them. */
    private val fresh = HashMap<Long, Long>()
    private val pushTried = HashSet<Long>()

    private fun isFresh(id: Long) = System.currentTimeMillis() - (fresh[id] ?: 0L) < 60_000L

    /** New channel ids: random, so two phones never pick the same one (the server checks too). */
    fun newChannelId(): Long {
        val r = SecureRandom()
        return 1_000_000_000_000L + (r.nextLong() and Long.MAX_VALUE) % 8_000_000_000_000_000L
    }

    fun keysOf(a: org.json.JSONArray?): List<String> =
        if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.take(9)

    /** The owner sets the channel's other pictures (keys, in order). done(null) = saved. */
    fun setPhotos(ctx: Context, ch: Channel, keys: List<String>, done: (String?) -> Unit) {
        Api.call(ctx, "POST", "/v1/channels/photos", JSONObject().put("id", ch.id).put("photos", org.json.JSONArray(keys))) { r ->
            if (!r.ok) return@call done(r.error ?: "network")
            ch.photoKeys = keysOf(r.data?.optJSONObject("channel")?.optJSONArray("photos"))
            ch.version++
            Demo.save(ctx)
            done(null)
        }
    }

    fun toJson(ch: Channel): JSONObject = JSONObject()
        .put("id", ch.id).put("title", ch.title).put("about", ch.about).put("username", ch.username)
        .put("is_public", ch.isPublic).put("invite", ch.inviteLink).put("subscribers", ch.subscribers)
        .put("verified", ch.verified).put("e2ee", ch.e2ee).put("idle_left", ch.idleLeft).put("created_at", ch.createdAt).put("photo", ch.photoKey).put("photos", org.json.JSONArray(ch.photoKeys))
        .put("last_text", ch.lastText).put("last_at", ch.lastAt).put("last_pid", ch.lastPid).put("unread", ch.unread)
        .put("official", ch.official).put("removed", ch.removed).put("perms", org.json.JSONArray(ch.perms)).put("interest", ch.interest)
        .put("top_pid", ch.topPid)
        // v47: a new channel's interests (1 to 3) go with it; none = not sent (the server refuses an empty list).
        .also { if (ch.interests.isNotEmpty()) it.put("interests", org.json.JSONArray(ch.interests)) }
        .put("rev", ch.serverRev).put("rev_seen", ch.rev).put("rx_mode", ch.rxMode).put("rx_list", org.json.JSONArray(ch.rxList))
        // New post numbers start after the ones only on this phone (never the same number twice).
        .put("first_post", (ch.posts.filter { !it.cloud }.maxOfOrNull { it.id } ?: 0) + 1)

    /** What the server may see: a sealed channel's real name, description and picture stay on the phone / in the MLS log. */
    private fun serverJson(ch: Channel): JSONObject = toJson(ch).also {
        if (ch.e2ee) it.put("title", Txt.privateChannel).put("about", "").put("photo", "").put("photos", org.json.JSONArray())
    }

    fun fromJson(o: JSONObject, owned: Boolean = o.optBoolean("owned")): Channel = Channel(
        id = o.optLong("id"), title = o.optString("title"), username = o.optString("username"),
        about = o.optString("about"), subscribers = o.optInt("subscribers"), verified = o.optBoolean("verified"),
        posts = mutableListOf(), isPublic = o.optBoolean("is_public", true), inviteLink = o.optString("invite"),
        owned = owned, createdAt = o.optLong("created_at", System.currentTimeMillis() / 1000L),
    ).also {
        it.cloud = true
        it.prot = o.optBoolean("prot")
        it.idleLeft = o.optInt("idle_left")
        it.e2ee = o.optBoolean("e2ee")
        it.photoKey = o.optString("photo")
        it.photoKeys = keysOf(o.optJSONArray("photos"))
        it.interest = o.optString("interest")
        it.interests = Interests.fromJson(o)
        it.perms = o.optJSONArray("perms")?.let { a -> (0 until a.length()).map { i -> a.optString(i) } }.orEmpty()
        it.lastText = o.optString("last_text")
        it.lastAt = o.optLong("last_at")
        it.lastPid = o.optInt("last_pid")
        it.topPid = o.optInt("top_pid")
        it.unread = o.optInt("unread")
        it.official = o.optBoolean("official")
        it.removed = o.optString("removed")
        it.serverRev = o.optLong("rev")
        it.rev = o.optLong("rev_seen")
        Rx12.readSettings(it, o)
        // v35: colour, room picture, messages, boosts, story (kept on the phone).
        PkSpanCtx.app?.let { app -> if (o.has("color") || o.has("dm") || o.has("boosts")) ChExtra.read(app, it.id, o) }
    }

    private fun copyDetails(from: Channel, to: Channel) {
        // A sealed channel's server copy is generic; never overwrite the real identity kept on this phone.
        val keepIdentity = (to.e2ee || from.e2ee) && to.title.isNotEmpty() && to.title != Txt.privateChannel && to.title != "قناة خاصة"
        if (!keepIdentity) {
            to.title = from.title
            to.about = from.about
        }
        to.username = from.username
        to.isPublic = from.isPublic
        if (from.e2ee) to.e2ee = true
        to.subscribers = from.subscribers
        if (to.owned) to.inviteLink = from.inviteLink.ifEmpty { to.inviteLink }
        to.lastText = from.lastText
        to.lastAt = from.lastAt
        to.lastPid = from.lastPid
        to.topPid = from.topPid
        to.official = from.official
        to.serverRev = from.serverRev
        to.rxMode = from.rxMode
        to.rxList = from.rxList
        if (from.removed != to.removed) {
            to.removed = from.removed
            if (from.removed.isNotEmpty()) to.posts.clear()
        }
        if (!keepIdentity) to.photoKeys = from.photoKeys
        to.perms = from.perms
        to.verified = from.verified
        if (from.interest.isNotEmpty() || to.owned) {
            to.interest = from.interest
            to.interests = from.interests
        }
        if (!keepIdentity && from.photoKey != to.photoKey) {
            to.photoKey = from.photoKey
            if (from.photoKey.isEmpty() && !to.owned) to.photoPath = null
        }
        to.cloud = true
        to.version++
    }

    /** Downloads channel pictures that aren't on this phone yet. */
    private fun fetchPictures(ctx: Context) {
        Demo.channels.filter { it.cloud && it.photoKey.isNotEmpty() && (it.photoPath == null || !java.io.File(it.photoPath!!).exists()) }.forEach { ch ->
            val key = ch.photoKey
            val f = MediaFiles.target(ctx, key, "avatar", "")
            if (f.exists()) {
                ch.photoPath = f.absolutePath
                ch.version++
                return@forEach
            }
            Transfer.download(ctx, key, f, 0, {}) { ok ->
                if (ok && ch.photoKey == key) {
                    ch.photoPath = f.absolutePath
                    ch.version++
                    Demo.save(ctx)
                    onChange?.invoke()
                }
            }
        }
    }

    /** Called when something arrives in the background (a picture), so open lists can redraw. */
    var onChange: (() -> Unit)? = null

    /* ---------- sync ---------- */

    /**
     * Brings this phone in line with the server: your profile, your channels and the ones you
     * joined. Channels made on this phone before the server existed are sent up once.
     * At most every 20 s unless [force].
     */
    fun sync(ctx: Context, force: Boolean = false, done: (Boolean) -> Unit = {}) {
        if (!Backend.REMOTE || !Session.loggedIn(ctx)) return done(false)
        val now = System.currentTimeMillis()
        if (syncing || (!force && now - lastSync < 20_000L)) return done(false)
        syncing = true
        val app = ctx.applicationContext
        val uid = Session.key(app)
        Api.call(app, "POST", "/v1/me/get", JSONObject()) { me ->
            if (Session.key(app) == uid) me.data?.takeIf { me.ok }?.let {
                ProfileStore.fromServer(app, it.optString("name"), "", it.optString("bio"))
                ProfileMore.fromServer(app, it)
                ProfileStore.setPid(app, it.optString("pid"))
                LockState.fromServer(app, it.optBoolean("lock"), it.optBoolean("f2k"), if (it.has("away")) it.optLong("away") else -1L)
                profilePicture(app, it.optString("photo"))
            }
            Api.call(app, "POST", "/v1/channels/mine", JSONObject()) { r ->
                syncing = false
                if (!r.ok || Session.key(app) != uid) { listSynced = true; return@call done(false) }
                lastSync = System.currentTimeMillis()
                listSynced = true
                Demo.load(app)
                val list = r.data?.optJSONArray("channels")
                val seen = HashSet<Long>()
                if (list != null) for (i in 0 until list.length()) {
                    val s = fromJson(list.getJSONObject(i))
                    seen.add(s.id)
                    val here = Demo.find(s.id)
                    if (here != null && here.owned == s.owned) {
                        copyDetails(s, here)
                        here.preview = false
                    } else {
                        here?.let { Demo.channels.remove(it) }
                        Demo.channels.add(s)
                    }
                    if (!s.owned) ChannelPrefs.setJoinedHere(app, s, true)
                }
                // Unread: posts newer than the last one you saw in that channel.
                Demo.channels.filter { it.cloud && !it.preview }.forEach { ReadMarks.count(app, it) }
                // Gone on the server (deleted, or you left on another phone): gone here too.
                Demo.channels.removeAll { it.cloud && !it.preview && it.id !in seen && !isFresh(it.id) }
                Demo.save(app)
                // Every channel's posts (and pictures) come down now, so each opens at once.
                Prefetch.all(app)
                FileQueue.resume(app)
                pushLocalOnly(app)
                Demo.channels.filter { it.owned && it.cloud && it.posts.any { p -> pushable(app, it, p) } }.forEach { pushOldPosts(app, it) }
                fetchPictures(app)
                // v46: the list says which channels have a story now: the stories row follows it (asks only if
                // that changed, or its last try failed), after signing in and after coming back too.
                StoriesBar.warm(app, ifChanged = true)
                done(true)
            }
        }
    }

    /** Your channels from before the server: created there once (same id), then they're searchable. */
    private fun pushLocalOnly(ctx: Context) {
        Demo.channels.filter { it.owned && !it.cloud && pushTried.add(it.id) }.forEach { ch ->
            create(ctx, ch) { err -> if (err == null) Demo.save(ctx) }
        }
    }

    /* ---------- channels ---------- */

    /** done(null) = saved on the server; otherwise the error code. */
    fun create(ctx: Context, ch: Channel, done: (String?) -> Unit) {
        Api.call(ctx, "POST", "/v1/channels/create", serverJson(ch)) { r ->
            if (r.ok) {
                r.data?.optJSONObject("channel")?.let { copyDetails(fromJson(it, owned = true), ch) }
                ch.cloud = true
                fresh[ch.id] = System.currentTimeMillis()
                if (ch.e2ee) E2ee.makeGroup(ctx, ch)
            }
            done(if (r.ok) null else r.error ?: "network")
        }
    }

    fun update(ctx: Context, ch: Channel, done: (String?) -> Unit) {
        if (!ch.cloud) return create(ctx, ch, done)
        Api.call(ctx, "POST", "/v1/channels/update", serverJson(ch)) { r ->
            if (r.ok && ch.e2ee) E2ee.sendMeta(ctx, ch)
            done(if (r.ok) null else r.error ?: "network")
        }
    }

    fun delete(ctx: Context, ch: Channel, done: (String?) -> Unit) {
        if (!ch.cloud) return done(null)
        Api.call(ctx, "POST", "/v1/channels/delete", JSONObject().put("id", ch.id)) { r ->
            done(if (r.ok || r.code == 404) null else r.error ?: "network")
        }
    }

    /** v35: after a join (the welcome message; similar channels). */
    var onWelcome: ((Channel) -> Unit)? = null
    var onJoined: ((Channel) -> Unit)? = null

    /** Join / leave: the count moves at once; if the server says no, it moves back. */
    fun setJoined(ctx: Context, ch: Channel, value: Boolean) {
        val app = ctx.applicationContext
        val before = ch.subscribers
        ch.subscribers = (before + if (value) 1 else -1).coerceAtLeast(0)
        if (value) {
            ch.preview = false
            fresh[ch.id] = System.currentTimeMillis()
        }
        Demo.save(app)
        E2ee.topUp(app)
        val body = JSONObject().put("id", ch.id).put("invite", ch.inviteLink)
        Api.call(app, "POST", if (value) "/v1/channels/join" else "/v1/channels/leave", body) { r ->
            when {
                r.ok && r.data?.optBoolean("requested") == true -> {
                    // "Approve new members" is on: a request went to the owner; not a member yet.
                    ch.subscribers = before
                    ChannelPrefs.setJoinedHere(app, ch, false)
                    JoinRequests.set(app, ch.id, true)
                    onJoinResult?.invoke(ch, "requested")
                }
                r.ok -> {
                    ch.subscribers = r.data?.optInt("subscribers", ch.subscribers) ?: ch.subscribers
                    JoinRequests.set(app, ch.id, false)
                    // v35: the channel's welcome message, only for you (3 minutes).
                    if (value) r.data?.optString("welcome")?.takeIf { it.isNotBlank() }?.let { w ->
                        AfterJoin.welcomed(ch.id, w)
                        onWelcome?.invoke(ch)
                    }
                    if (value) onJoined?.invoke(ch)
                }
                r.error == "link_dead" -> {
                    ch.subscribers = before
                    ChannelPrefs.setJoinedHere(app, ch, false)
                    onJoinResult?.invoke(ch, "dead")
                }
                r.error == "already" || r.error == "not_joined" -> {}
                r.error == "channel_banned" -> {
                    ch.subscribers = before
                    ChBan.mark(app, ch, r.data?.optString("title").orEmpty())
                    onChange?.invoke()
                }
                else -> {
                    ch.subscribers = before
                    ChannelPrefs.setJoinedHere(app, ch, !value)
                }
            }
            ch.version++
            Demo.save(app)
        }
    }

    /** A join that became a request ("requested"), or a link that no longer works ("dead"). */
    var onJoinResult: ((Channel, String) -> Unit)? = null

    /** After leaving a server channel: off the list on this phone. */
    fun forget(ctx: Context, ch: Channel) {
        if (!ch.cloud || ch.owned) return
        Demo.channels.remove(ch)
        Demo.save(ctx)
    }

    /** The server says the channel is gone: "deleted" or "violation". Its posts leave this phone. */
    fun markRemoved(ctx: Context, ch: Channel, kind: String) {
        if (ch.removed == kind) return
        ch.removed = kind
        ch.posts.clear()
        ch.lastText = ""
        ch.unread = 0
        ch.version++
        Demo.save(ctx)
        onChange?.invoke()
    }

    /** "Remove from my list" for a deleted channel (and leaving a normal one). */
    fun removeFromList(ctx: Context, ch: Channel) {
        val app = ctx.applicationContext
        ChannelPrefs.setJoinedHere(app, ch, false)
        Demo.channels.remove(ch)
        Demo.save(app)
        if (Backend.REMOTE && ch.cloud && !ch.owned) Api.call(app, "POST", "/v1/channels/leave", JSONObject().put("id", ch.id)) {}
    }

    /* ---------- search ---------- */

    /** Public channels anywhere on Passkal (not only yours). */
    fun search(ctx: Context, query: String, done: (List<Channel>) -> Unit) {
        Api.call(ctx, "POST", "/v1/search", JSONObject().put("q", query.take(Rules6.SEARCH_MAX))) { r ->
            val arr = r.data?.optJSONArray("channels")
            val out = ArrayList<Channel>()
            if (r.ok && arr != null) for (i in 0 until arr.length()) out.add(fromJson(arr.getJSONObject(i)))
            done(out)
        }
    }

    /** Opens a search result: the channel you already have, or a preview with a Join button. */
    fun openable(ctx: Context, found: Channel): Channel {
        Demo.find(found.id)?.let {
            // Opened by another (temporary) link: joining uses the link that was just opened.
            if (!it.owned && found.inviteLink.isNotEmpty()) it.inviteLink = found.inviteLink
            return it
        }
        found.preview = true
        Prefetch.take(found)
        ChannelPrefs.setJoinedHere(ctx, found, false)
        Demo.channels.add(found)
        return found
    }

    /* ---------- posts ---------- */

    fun postToJson(p: Post): JSONObject = JSONObject().put("id", p.id).put("text", p.text).put("date", p.date)
        .put("edited", p.edited).put("views", p.views).put("media", p.media?.toJson()).put("image", p.imagePath ?: "")
        .put("ents", p.ents).put("rx", Rx12.toJson(p.rx)).put("my", p.myRx).put("call", p.call)
        .put("album", org.json.JSONArray().also { a -> p.album.forEach { m -> a.put(m.toJson()) } })
        .put("lalbum", org.json.JSONArray().also { a -> p.localAlbum.forEach { a.put(it) } })

    fun postFromJson(o: JSONObject): Post = Post(
        id = o.optInt("id"), date = o.optLong("date"), text = o.optString("text"), edited = o.optBoolean("edited"),
        imagePath = o.optString("image").ifEmpty { null }?.takeIf { java.io.File(it).exists() },
    ).also {
        it.cloud = true
        it.views = o.optInt("views")
        it.cmt = if (o.has("cmt")) o.optInt("cmt") else -1
        it.faces = keysOf(o.optJSONArray("faces")).take(3)
        it.media = o.optJSONObject("media")?.let { m -> CloudMedia.from(m) }
        it.album = AlbumData.parse(o.optJSONArray("album"))
        it.localAlbum = AlbumData.paths(o.optJSONArray("lalbum"))
        // From the server: a JSON array; saved on the phone: the same array as text.
        it.ents = o.optJSONArray("ents")?.takeIf { a -> a.length() > 0 }?.toString() ?: o.optString("ents").takeIf { e -> e.startsWith("[") }.orEmpty()
        it.rx = Rx12.parse(o.optJSONObject("rx"))
        it.myRx = o.optString("my")
        it.call = o.optJSONObject("call")?.toString() ?: o.optString("call").takeIf { c -> c.startsWith("{") }.orEmpty()
    }

    fun postFromServer(ctx: Context, o: JSONObject): Post = postFromJson(o).also { p ->
        p.media?.takeIf { it.isPhoto }?.let { m -> p.imagePath = MediaFiles.cached(ctx, m) }
    }

    /** The newest 50 posts from the server, merged in. done(true) when something changed. */
    private val loadingPosts = HashSet<Long>()

    fun loadPosts(ctx: Context, ch: Channel, quick: Boolean = false, done: (Boolean) -> Unit) {
        if (!Backend.REMOTE || !ch.cloud) return done(false)
        if (ch.e2ee) return E2ee.sync(ctx, ch, done)
        // While a post of yours is on its way, wait (it would show twice for a moment).
        if (ch.posts.any { it.pending == 1 }) return done(false)
        if (!loadingPosts.add(ch.id)) return done(false)
        val app = ctx.applicationContext
        val body = JSONObject().put("channel", ch.id)
        // Quick: "is there anything newer than my copy?" (one read on the server when nothing changed).
        if (quick && ch.posts.any { it.cloud } && !ChBan.has(app, ch.id)) body.put("rev", ch.rev)
        Api.call(app, "POST", "/v1/posts/list", body) { r -> loadingPosts.remove(ch.id); applyPosts(app, ch, r, done) }
    }

    /** The body of a quick "anything newer?" ask for [ch] (null = this channel can't be asked now). */
    fun quickBody(app: Context, ch: Channel): JSONObject? {
        if (!Backend.REMOTE || !ch.cloud || ch.e2ee || ch.posts.any { it.pending == 1 }) return null
        val body = JSONObject().put("channel", ch.id)
        if (ch.posts.any { it.cloud } && !ChBan.has(app, ch.id)) body.put("rev", ch.rev)
        return body
    }

    /** One channel's answer (from /v1/posts/list or one part of /v1/posts/batch) applied to the copy on the phone. */
    fun applyPosts(app: Context, ch: Channel, r: ApiResult, done: (Boolean) -> Unit) {
        run {
            if (r.ok) retryDeletes(app, ch.id)
            // Deleted while you had it open (by its owner, by Passkal, or its owner was banned).
            if (r.code == 410 && r.error?.startsWith("removed_") == true) {
                markRemoved(app, ch, r.error.removePrefix("removed_"))
                return@run done(true)
            }
            // Its owner removed you: the "removed" screen (and it leaves your list).
            if (r.error == "channel_banned") {
                val first = !ChBan.has(app, ch.id)
                ChBan.mark(app, ch, r.data?.optString("title").orEmpty())
                return@run done(first)
            }
            if (r.ok && ChBan.has(app, ch.id)) {
                ChBan.clear(app, ch.id)
                ch.version++
            }
            if (r.ok && r.data?.optBoolean("same") == true) return@run done(false)
            val arr = r.data?.optJSONArray("posts")
            if (!r.ok || arr == null) return@run done(false)
            val mineMap = r.data.optJSONObject("mine")
            val got = (0 until arr.length()).map { postFromServer(app, arr.getJSONObject(it)).also { p -> p.myRx = mineMap?.optString(p.id.toString()).orEmpty() } }.filter { it.call.isEmpty() }.filter { !Tombs.has(it.id) && !PendingDel.has(app, ch.id, it.id) }
            var changed = false
            // v45: the Passkal team's notices to this person only (with the first page of the Passkal channel).
            if (Notices45.isFor(ch)) r.data.optJSONArray("notices")?.let { na -> if (Notices45.apply(app, na)) changed = true }
            val rev = r.data.optLong("rev", -1L)
            if (rev >= 0 && ch.rev != rev) {
                ch.rev = rev
                ch.serverRev = maxOf(ch.serverRev, rev)
                changed = true
            }
            if (r.data.has("rx_mode")) {
                val oldMode = ch.rxMode
                val oldList = ch.rxList
                Rx12.readSettings(ch, r.data)
                if (oldMode != ch.rxMode || oldList != ch.rxList) changed = true
            }
            if (r.data.has("discuss")) {
                val on = r.data.optBoolean("discuss")
                if (ch.discuss != on) {
                    ch.discuss = on
                    changed = true
                }
            }
            r.data.optJSONArray("pins")?.let { pa ->
                val pins = (0 until pa.length()).map { postFromServer(app, pa.getJSONObject(it)) }
                if (pins.map { it.id to it.text } != ch.pins.map { it.id to it.text }) {
                    ch.pins = pins
                    changed = true
                }
            }
            val mine = ch.posts.filter { it.cloud }.associateBy { it.id }
            got.forEach { s ->
                val here = mine[s.id]
                if (here == null) {
                    ch.posts.add(s)
                    changed = true
                } else {
                    if (here.text != s.text || here.edited != s.edited || here.views != s.views || here.ents != s.ents) {
                        here.text = s.text
                        here.edited = s.edited
                        here.views = s.views
                        here.ents = s.ents
                        changed = true
                    }
                    if (here.media == null && s.media != null) {
                        here.media = s.media
                        changed = true
                    }
                    if (here.cmt != s.cmt || here.faces != s.faces) {
                        here.cmt = s.cmt
                        here.faces = s.faces
                        changed = true
                    }
                    // An album saved by an older version as one picture: now the whole album.
                    if (s.album.isNotEmpty() && here.album.size != s.album.size) {
                        here.album = s.album
                        if (here.media == null) here.media = s.media
                        changed = true
                    }
                    // A reaction of yours on its way: the screen keeps showing it until the server answers.
                    if (!Rx12.busy(ch.id, here.id) && (here.rx != s.rx || here.myRx != s.myRx)) {
                        here.rx = s.rx
                        here.myRx = s.myRx
                        changed = true
                    }
                }
            }
            // Deleted on the server (within the stretch we just got): deleted here too.
            val ids = got.map { it.id }.toSet()
            val oldest = got.minOfOrNull { it.id } ?: Int.MAX_VALUE
            val more = r.data?.optBoolean("more") == true
            // v47: from here on the phone's copy is the server's (for the unread count).
            ReadMarks.loaded(ch.id, if (!more) 0 else oldest)
            val gone = ch.posts.filter { it.cloud && it.id !in ids && (it.id >= oldest || (got.isEmpty() && !more)) }
            if (gone.isNotEmpty()) {
                ch.posts.removeAll(gone)
                Playback.gone(ch, gone)
                changed = true
            }
            // v63: the newest number is what the server shows now (a deleted post is no longer "new").
            val topNow = got.maxOfOrNull { it.id } ?: 0
            if (topNow < ch.lastPid && (got.isNotEmpty() || !more)) {
                ch.lastPid = topNow
                ch.topPid = minOf(ch.topPid, maxOf(topNow, ch.posts.filter { it.cloud }.maxOfOrNull { it.id } ?: 0))
                ReadMarks.count(app, ch)
                changed = true
            }
            if (changed) {
                ch.posts.sortBy { it.id }
                ch.version++
                Demo.save(app)
            }
            done(changed)
        }
    }

    /** One live event from the pulse line, applied at once (no fetch). False = fall back to fetching. */
    fun applyEv(app: Context, ch: Channel, k: String, ev: JSONObject): Boolean {
        if (ch.e2ee || !ch.cloud) return false
        var changed = false
        when (k) {
            "post", "edit" -> {
                val o = ev.optJSONObject("post") ?: return false
                if (Tombs.has(o.optInt("id")) || PendingDel.has(app, ch.id, o.optInt("id"))) return true
                val s = postFromServer(app, o)
                val here = ch.posts.firstOrNull { it.cloud && it.id == s.id }
                if (here == null) {
                    if (k == "edit") return false
                    ch.posts.add(s); changed = true
                } else if (here.text != s.text || here.edited != s.edited || here.ents != s.ents || (here.media == null && s.media != null)) {
                    here.text = s.text; here.edited = s.edited; here.ents = s.ents
                    if (here.media == null) here.media = s.media
                    if (s.album.isNotEmpty()) here.album = s.album
                    changed = true
                }
                if (s.id >= ch.lastPid) {
                    ch.lastPid = s.id; ch.topPid = maxOf(ch.topPid, s.id)
                    // The chat-list preview, spoilers hidden exactly as the server hides them.
                    val chars = s.text.toCharArray()
                    try {
                        val ents = org.json.JSONArray(s.ents.ifEmpty { "[]" })
                        for (i in 0 until ents.length()) {
                            val e = ents.optJSONObject(i) ?: continue
                            if (e.optString("t") == "s") for (j in e.optInt("o") until minOf(chars.size, e.optInt("o") + e.optInt("n"))) if (!chars[j].isWhitespace()) chars[j] = '▒'
                        }
                    } catch (e: Throwable) { }
                    ch.lastText = String(chars).take(200).ifEmpty {
                        when (s.media?.kind) { "photo" -> "🖼"; "voice" -> "🎤"; "video" -> "🎬"; null -> ""; else -> "📎" }
                    }
                    ch.lastAt = maxOf(ch.lastAt, s.date)
                }
            }
            "del" -> {
                val ids = HashSet<Int>()
                ev.optJSONArray("pids")?.let { a -> for (i in 0 until a.length()) ids.add(a.optInt(i)) }
                if (ev.optInt("pid") > 0) ids.add(ev.optInt("pid"))
                if (ids.isEmpty()) return false
                val gone = ch.posts.filter { it.cloud && it.id in ids }
                if (gone.isNotEmpty()) { ch.posts.removeAll(gone); Playback.gone(ch, gone); changed = true }
                if (ch.pins.any { it.id in ids }) { ch.pins = ch.pins.filter { it.id !in ids }; changed = true }
                if (ids.any { it >= ch.lastPid }) return false // the preview needs the server's word
            }
            "pin" -> {
                val a = ev.optJSONArray("pins") ?: return false
                val known = HashMap<Int, Post>()
                ch.pins.forEach { known[it.id] = it }
                ch.posts.filter { it.cloud }.forEach { known[it.id] = it }
                val pins = (0 until a.length()).map { known[a.optInt(it)] }
                if (pins.any { it == null }) return false
                ch.pins = pins.filterNotNull(); changed = true
            }
            "rx" -> {
                val here = ch.posts.firstOrNull { it.cloud && it.id == ev.optInt("pid") } ?: return true
                if (!Rx12.busy(ch.id, here.id)) { here.rx = Rx12.parse(ev.optJSONObject("rx")); changed = true }
            }
            else -> return false
        }
        if (changed) {
            ch.posts.sortBy { it.id }
            ch.version++
            ReadMarks.count(app, ch)
            Demo.save(app)
            onChange?.invoke()
        }
        return true
    }

    /** The owner pins a post on top of the channel (3 at most) or unpins it. done(null) = done. */
    fun pinPost(ctx: Context, ch: Channel, post: Post, on: Boolean, done: (String?) -> Unit) {
        Api.call(ctx, "POST", "/v1/posts/pin", JSONObject().put("channel", ch.id).put("id", post.id).put("on", on)) { r ->
            val ids = r.data?.optJSONArray("pins")
            if (!r.ok || ids == null) return@call done(r.error ?: "network")
            val known = HashMap<Int, Post>()
            ch.pins.forEach { known[it.id] = it }
            ch.posts.filter { it.cloud }.forEach { known[it.id] = it }
            known[post.id] = post
            ch.pins = (0 until ids.length()).mapNotNull { known[ids.optInt(it)] }
            done(null)
        }
    }

    private fun createPost(ctx: Context, ch: Channel, text: String, media: JSONObject?, date: Long?, tries: Int = 0, ents: String = "", done: (Post?, String?) -> Unit) {
        // v35: a caption may carry its formatting (RichCap) from the photo / video / album boxes.
        if (ch.e2ee) {
            if (media != null) return done(null, "e2ee_media")
            return E2ee.send(ctx, ch, text, done)
        }
        val fitted = Ents.fit(RichCap.text(text), ents.ifEmpty { RichCap.ents(text) })
        val shown = fitted.first
        val format = fitted.second
        val body = JSONObject().put("channel", ch.id).put("text", shown)
        if (silentOn(ctx, ch.id)) body.put("silent", true)
        if (format.startsWith("[")) body.put("ents", org.json.JSONArray(format))
        if (media != null) body.put("media", media)
        if (date != null) body.put("date", date)
        Api.call(ctx, "POST", "/v1/posts/create", body) { r ->
            val o = r.data?.optJSONObject("post")
            when {
                r.ok && o != null -> done(postFromServer(ctx, o), null)
                // Two posts at the same moment: send it again.
                r.error == "busy" && tries < 6 -> main.postDelayed({ createPost(ctx, ch, text, media, date, tries + 1, ents, done) }, busyWait(tries))
                else -> done(null, r.error ?: "network")
            }
        }
    }

    fun postText(ctx: Context, ch: Channel, text: String, date: Long? = null, ents: String = "", done: (Post?, String?) -> Unit) =
        createPost(ctx, ch, text, null, date, ents = ents, done = done)

    /** A picture already checked and re-drawn on this phone ([path]): sent, then posted with [caption]. */
    fun postPhoto(ctx: Context, ch: Channel, path: String, caption: String, date: Long? = null, ents: String = "", done: (Post?, String?) -> Unit) {
        val thumb = Thumbs6.make(path)
        Transfer.upload(ctx, java.io.File(path), "photo", "photo.jpg", "image/jpeg") { u ->
            if (!u.ok) return@upload done(null, u.error)
            createPost(ctx, ch, caption, JSONObject().put("id", u.id).put("thumb", thumb), date, ents = ents) { p, err ->
                p?.imagePath = path
                done(p, err)
            }
        }
    }

    /**
     * A picture that starts going up the moment it's picked (not when its turn in the queue comes):
     * the post itself is then made in order, as soon as the upload is done. Sending feels instant.
     */
    class EarlyUp(ctx: Context, val path: String) {
        val thumb: String = Thumbs6.make(path)
        private var res: Pair<String?, String?>? = null
        private var wait: ((String?, String?) -> Unit)? = null

        init {
            Transfer.upload(ctx, java.io.File(path), "photo", "photo.jpg", "image/jpeg") { u ->
                // v35: our own picture is already on this phone: it is kept as the downloaded copy, so the
                // chat shows it at once next time (no blurred preview and download ring first).
                if (u.ok && u.id.isNotEmpty()) MediaFiles.keepOwn(ctx, u.id, path)
                res = Pair(if (u.ok) u.id else null, if (u.ok) null else (u.error ?: "network"))
                wait?.invoke(res!!.first, res!!.second)
                wait = null
            }
        }

        fun then(cb: (String?, String?) -> Unit) {
            val r = res
            if (r != null) cb(r.first, r.second) else wait = cb
        }
    }

    fun postPhotoEarly(ctx: Context, ch: Channel, up: EarlyUp, caption: String, done: (Post?, String?) -> Unit) {
        up.then { id, err ->
            if (id == null) return@then done(null, err)
            createPost(ctx, ch, caption, JSONObject().put("id", id).put("thumb", up.thumb), null) { p, e ->
                p?.imagePath = up.path
                done(p, e)
            }
        }
    }

    fun postAlbumEarly(ctx: Context, ch: Channel, ups: List<EarlyUp>, caption: String, done: (Post?, String?) -> Unit) {
        val items = arrayOfNulls<JSONObject>(ups.size)
        fun next(i: Int) {
            if (i >= ups.size) {
                val arr = org.json.JSONArray()
                items.forEach { arr.put(it) }
                return createAlbum(ctx, ch, caption, arr, 0) { p, err ->
                    p?.localAlbum = ups.map { it.path }
                    p?.imagePath = ups.firstOrNull()?.path
                    done(p, err)
                }
            }
            ups[i].then { id, err ->
                if (id == null) return@then done(null, err)
                items[i] = JSONObject().put("id", id).put("thumb", ups[i].thumb)
                try { java.io.File(ups[i].path).copyTo(MediaFiles.target(ctx, id, "photo", "photo.jpg"), overwrite = true) } catch (e: Throwable) {}
                next(i + 1)
            }
        }
        next(0)
    }

    /** Several pictures in one post: each is sent, then one post holds them all (in order). */
    fun postAlbum(ctx: Context, ch: Channel, paths: List<String>, caption: String, done: (Post?, String?) -> Unit) {
        val items = arrayOfNulls<JSONObject>(paths.size)
        fun next(i: Int) {
            if (i >= paths.size) {
                val arr = org.json.JSONArray()
                items.forEach { arr.put(it) }
                return createAlbum(ctx, ch, caption, arr, 0) { p, err ->
                    p?.localAlbum = paths
                    p?.imagePath = paths.firstOrNull()
                    done(p, err)
                }
            }
            val path = paths[i]
            val thumb = Thumbs6.make(path)
            Transfer.upload(ctx, java.io.File(path), "photo", "photo.jpg", "image/jpeg") { u ->
                if (!u.ok) return@upload done(null, u.error)
                items[i] = JSONObject().put("id", u.id).put("thumb", thumb)
                // The picture is already on this phone: kept as the downloaded copy.
                try { java.io.File(path).copyTo(MediaFiles.target(ctx, u.id, "photo", "photo.jpg"), overwrite = true) } catch (e: Throwable) {}
                next(i + 1)
            }
        }
        next(0)
    }

    fun createAlbum(ctx: Context, ch: Channel, text: String, album: org.json.JSONArray, tries: Int, done: (Post?, String?) -> Unit) {
        val fitted = Ents.fit(RichCap.text(text), RichCap.ents(text))
        val body = JSONObject().put("channel", ch.id).put("text", fitted.first).put("album", album)
        fitted.second.let { if (it.startsWith("[")) body.put("ents", org.json.JSONArray(it)) }
        if (silentOn(ctx, ch.id)) body.put("silent", true)
        Api.call(ctx, "POST", "/v1/posts/create", body) { r ->
            val o = r.data?.optJSONObject("post")
            when {
                r.ok && o != null -> done(postFromServer(ctx, o), null)
                r.error == "busy" && tries < 6 -> main.postDelayed({ createAlbum(ctx, ch, text, album, tries + 1, done) }, busyWait(tries))
                else -> done(null, r.error ?: "network")
            }
        }
    }

    /** A voice message (m4a, 3 minutes at most) with its length and waveform. */
    fun postVoice(ctx: Context, ch: Channel, path: String, dur: Int, wave: String, done: (Post?, String?) -> Unit) {
        val extra = mapOf("X-Dur" to dur.toString(), "X-Wave" to wave)
        Transfer.upload(ctx, java.io.File(path), "voice", "voice.m4a", "audio/mp4", extra) { u ->
            if (!u.ok) return@upload done(null, u.error)
            val keep = MediaFiles.target(ctx, u.id, "voice", "voice.m4a")
            try { java.io.File(path).copyTo(keep, overwrite = true) } catch (e: Throwable) { Watch.caught(e, "v7_Cloud.kt:postVoice") }
            createPost(ctx, ch, "", JSONObject().put("id", u.id), null, done = done)
        }
    }

    /** A video already sent by [VideoQueue]: posted with its first frame and caption. */
    fun postVideo(ctx: Context, ch: Channel, id: String, thumb: String, caption: String, done: (Post?, String?) -> Unit) {
        createPost(ctx, ch, caption, JSONObject().put("id", id).put("thumb", thumb), null, done = done)
    }

    /** A file already sent in pieces by [FileQueue]: posted (with its caption). */
    fun postUploaded(ctx: Context, ch: Channel, id: String, caption: String, done: (Post?, String?) -> Unit) {
        createPost(ctx, ch, caption, JSONObject().put("id", id), null, done = done)
    }

    /** A file already copied into the app: sent, then posted. */
    fun postFile(ctx: Context, ch: Channel, a: Attachment, caption: String, date: Long? = null, done: (Post?, String?) -> Unit) {
        Transfer.upload(ctx, java.io.File(a.path), "file", a.name, a.mime) { u ->
            if (!u.ok) return@upload done(null, u.error)
            createPost(ctx, ch, caption, JSONObject().put("id", u.id), date, done = done)
        }
    }

    /** Your channel: all reactions, only some (in order), or none. */
    fun setReactions(ctx: Context, ch: Channel, mode: String, list: List<String>, done: (String?) -> Unit) {
        val body = JSONObject().put("id", ch.id).put("mode", mode).put("list", org.json.JSONArray(list))
        Api.call(ctx, "POST", "/v1/channels/reactions", body) { r ->
            if (r.ok && r.data != null) {
                Rx12.readSettings(ch, r.data)
                ch.version++
                Demo.save(ctx)
            }
            done(if (r.ok) null else r.error ?: "network")
        }
    }

    fun editPost(ctx: Context, ch: Channel, post: Post, text: String, ents: String = "", done: (String?) -> Unit) {
        val fitted = Ents.fit(text, ents)
        val body = JSONObject().put("channel", ch.id).put("id", post.id).put("text", fitted.first)
        if (fitted.second.startsWith("[")) body.put("ents", org.json.JSONArray(fitted.second))
        Api.call(ctx, "POST", "/v1/posts/edit", body) { r -> done(if (r.ok) null else r.error ?: "network") }
    }

    fun deletePosts(ctx: Context, ch: Channel, list: List<Post>, done: (String?) -> Unit) {
        list.forEach { Tombs.add(it.id) }
        list.filter { it.cloud }.forEach { PendingDel.add(ctx, ch.id, it.id) }
        done(null)
        retryDeletes(ctx, ch.id)
    }

    fun deletePost(ctx: Context, ch: Channel, post: Post, done: (String?) -> Unit) {
        Tombs.add(post.id)
        if (!post.cloud) return done(null)
        PendingDel.add(ctx, ch.id, post.id)
        done(null)
        retryDeletes(ctx, ch.id)
    }

    private val delBusy = HashSet<Long>()

    /** Deletions stay on the phone until the server confirms them (done or already gone); each sync tries again. */
    fun retryDeletes(ctx: Context, channel: Long) {
        val app = ctx.applicationContext
        val ids = PendingDel.ids(app, channel)
        if (ids.isEmpty()) return
        synchronized(delBusy) { if (!delBusy.add(channel)) return }
        val arr = org.json.JSONArray()
        ids.take(50).forEach { arr.put(it) }
        Api.call(app, "POST", "/v1/posts/delete_many", JSONObject().put("channel", channel).put("ids", arr)) { r ->
            synchronized(delBusy) { delBusy.remove(channel) }
            if (r.ok || r.code == 404 || r.code == 403 || r.code == 410) {
                ids.take(50).forEach { PendingDel.remove(app, channel, it) }
                if (ids.size > 50) retryDeletes(app, channel)
            }
        }
    }

    /** Posts written before the server: sent up one by one (oldest first, same date), then they're everyone's. */
    private val pushing = HashSet<Long>()

    private fun pushOldPosts(ctx: Context, ch: Channel) {
        if (!pushing.add(ch.id)) return
        // First make sure the server numbers new posts after these.
        update(ctx, ch) { err ->
            if (err != null) {
                pushing.remove(ch.id)
                return@update
            }
            pushNext(ctx, ch)
        }
    }

    /** An old phone-only post that can go up (videos can't: they stay on this phone). */
    private fun pushable(ctx: Context, ch: Channel, p: Post): Boolean =
        !p.cloud && p.pending != 1 && AttachStore.get(ctx, ch, p)?.isVideo != true

    private fun pushNext(ctx: Context, ch: Channel) {
        val old = ch.posts.filter { pushable(ctx, ch, it) }.minByOrNull { it.id }
        if (old == null) {
            pushing.remove(ch.id)
            return
        }
        val att = AttachStore.get(ctx, ch, old)
        val swap: (Post?, String?) -> Unit = { p, err ->
            if (p == null) {
                pushing.remove(ch.id)
            } else {
                val i = ch.posts.indexOf(old)
                if (i >= 0) ch.posts[i] = p else ch.posts.add(p)
                if (att != null) {
                    AttachStore.remove(ctx, ch, old)
                    AttachStore.put(ctx, ch, p, att)
                }
                ch.posts.sortBy { it.id }
                ch.version++
                Demo.save(ctx)
                onChange?.invoke()
                pushNext(ctx, ch)
            }
        }
        val path = old.imagePath
        when {
            path != null && java.io.File(path).exists() -> postPhoto(ctx, ch, path, old.text, old.date, old.ents, swap)
            att != null && !att.isVideo && java.io.File(att.path).exists() -> postFile(ctx, ch, att, old.text, old.date, swap)
            old.text.isNotBlank() -> postText(ctx, ch, old.text, old.date, old.ents, swap)
            else -> {
                ch.posts.remove(old)
                pushNext(ctx, ch)
            }
        }
    }

    /* ---------- views ---------- */

    private val viewQueue = HashMap<Long, MutableSet<Int>>()
    private var viewFlush: Runnable? = null

    /** A server post seen for the first time on this phone: counted (sent in one go after a moment). */
    fun queueView(ctx: Context, ch: Channel, post: Post) {
        if (!Backend.REMOTE || !post.cloud) return
        viewQueue.getOrPut(ch.id) { HashSet() }.add(post.id)
        if (viewFlush != null) return
        val app = ctx.applicationContext
        val r = Runnable {
            viewFlush = null
            val all = HashMap(viewQueue)
            viewQueue.clear()
            all.forEach { (cid, ids) ->
                ids.chunked(50).forEach { part ->
                    Api.call(app, "POST", "/v1/posts/view", JSONObject().put("channel", cid).put("ids", org.json.JSONArray(part))) {}
                }
            }
        }
        viewFlush = r
        main.postDelayed(r, 1500L)
    }

    /* ---------- invite links ---------- */

    private val inviteRx = Regex("\\+([A-Za-z0-9]{8,32})\\s*$")

    fun looksLikeInvite(text: String): Boolean = inviteRx.containsMatchIn(text.trim())

    /** What the last opened private link said: already a member, the owner approves new members, already asked. */
    var inviteMember = false
    var inviteApprove = false
    var inviteAsked = false

    /** A private channel's link: the channel (to preview / join), or null + error. */
    fun openInvite(ctx: Context, link: String, done: (Channel?, String?) -> Unit) {
        Api.call(ctx, "POST", "/v1/invite", JSONObject().put("link", link.trim())) { r ->
            if (r.error == "channel_banned") ChBan.lastTitle = r.data?.optString("title").orEmpty()
            val o = r.data?.optJSONObject("channel")
            if (!r.ok || o == null) return@call done(null, r.error ?: "network")
            val ch = fromJson(o)
            ch.inviteLink = o.optString("invite")
            r.data?.let { d -> if (d.optBoolean("member") || !d.optBoolean("requested")) JoinRequests.set(ctx, ch.id, false) else JoinRequests.set(ctx, ch.id, true) }
            inviteMember = r.data?.optBoolean("member") == true
            inviteApprove = r.data?.optBoolean("approve") == true
            inviteAsked = r.data?.optBoolean("requested") == true
            done(ch, null)
        }
    }

    /* ---------- pictures for profile / channel ---------- */

    /** Sends a profile / channel picture; done(id, null) or (null, error). */
    fun uploadPicture(ctx: Context, path: String, done: (String?, String?) -> Unit) {
        if (GifCodec.isGifFile(path)) {
            Transfer.upload(ctx, java.io.File(path), "gif", "avatar.gif", "image/gif") { u -> done(if (u.ok) u.id else null, u.error) }
            return
        }
        Transfer.upload(ctx, java.io.File(path), "avatar", "avatar.jpg", "image/jpeg") { u -> done(if (u.ok) u.id else null, u.error) }
    }

    private fun profilePicture(ctx: Context, key: String) {
        if (key == ProfileStore.photoKey(ctx)) return
        if (key.isEmpty()) {
            ProfileStore.setPhotoFromServer(ctx, "", null)
            return
        }
        val f = MediaFiles.target(ctx, key, "avatar", "")
        if (f.exists()) return ProfileStore.setPhotoFromServer(ctx, key, f.absolutePath)
        Transfer.download(ctx, key, f, 0, {}) { ok -> if (ok) ProfileStore.setPhotoFromServer(ctx, key, f.absolutePath) }
    }

    /* ---------- account ---------- */

    /** Deletes the account on the server: its channels, posts, files and names. */
    fun deleteAccount(ctx: Context, reason: String, done: (String?) -> Unit) {
        Api.call(ctx, "POST", "/v1/me/delete", JSONObject().put("reason", reason)) { r -> done(if (r.ok) null else r.error ?: "network") }
    }

    /* ---------- profile ---------- */

    /** Your name, picture and bio (profiles have no @username). */
    fun saveProfile(ctx: Context, name: String, photo: String, bio: String, done: (String?) -> Unit) {
        val body = JSONObject().put("name", name).put("photo", photo).put("bio", bio)
        Api.call(ctx, "POST", "/v1/me/update", body) { r -> done(if (r.ok) null else r.error ?: "network") }
    }

    /** Server error code → message for the red bar. */
    fun message(code: String?): String = when (code) {
        "username_taken" -> Tx6.usernameUnavailable
        "channel_limit" -> Tx6.channelLimit
        "not_owner", "private" -> Tx6.errGeneric
        "e2ee_media" -> Tx63.e2eeMedia
        "waiting" -> Tx63.e2eeWait
        "bad_name", "bad_title", "bad_text" -> Tx6.badText
        "photo_day_limit" -> Tx6.photoDayLimit
        "video_not_allowed" -> Tx6.videoNotAllowed
        "too_big" -> Tx6.fileTooBig3
        "apk_too_big" -> Tx6.apkTooBig
        "type_mismatch" -> Tx6.fileMismatch
        "file_busy" -> Tx6.fileBusy
        "file_day_limit" -> Tx6.fileDayLimit
        "file_gone" -> Tx6.fileGone
        "storage_full" -> Tx6.storageFullNote
        "empty" -> Tx6.fileEmpty
        "already" -> Tx6.reportAlready
        "files_off" -> Tx6.filesOff
        "reason_needed" -> Tx6.delChoose
        "banned" -> Tx6.bannedKey
        "banned_device" -> Tx6.bannedDevice
        "removed_deleted", "removed_violation" -> Tx6.channelDeletedNote
        "channel_banned" -> Tx6.chBannedShort
        "ban_limit" -> Tx6.banLimit
        "bad_link" -> Tx6.linkBad
        "bad_format" -> Tx6.errGeneric
        // v35
        "restricted" -> Tx35.restrictedYou
        "feature_off" -> Tx35.featureOff
        "maintenance" -> Tx35.maintTitle
        "dm_blocked" -> Tx35.dmBlockedYou
        "dm_off" -> Tx35.dmOff
        "members_only" -> Tx35.dmMembersOnly
        "story_day_limit" -> Tx35.storyDayLimit
        "video_too_long" -> Tx35.storyTooLong
        "channel_full" -> Tx35.channelFull
        "channels_limit" -> Tx65.channelsLimit
        "member_channels_limit" -> Tx65.memberChannelsLimit
        "report_blocked" -> Tx61.blocked
        "already" -> Tx61.already
        "bad_interest" -> Tx47.catNeed
        "bad_time" -> Tx6.errGeneric
        else -> Tx6.serverError(code)
    }
}

/**
 * The newest post you've seen in each channel (this account, this phone): unread = what's newer.
 * v47: the mark never goes back. Before, deleting posts (by hand or the channel's auto-delete) lowered the
 * channel's newest number (last_pid, even to 0); opening the channel then put the mark that low, and the next
 * post counted every number since (20, 24…) while the chat held one message. Now the mark only goes up, starts
 * at the highest number the server ever gave (top_pid), and the count is the posts really there when the phone
 * has them all (deleted numbers in between aren't messages).
 */
object ReadMarks {
    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v8_read_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)

    /** Per channel: from which post number the phone's copy matches the server's (the last page it got). */
    private val whole = HashMap<Long, Int>()

    /** [from] = the oldest post number of a page just got from the server (0 = it has every post). */
    fun loaded(chId: Long, from: Int) {
        whole[chId] = from
    }

    /** Unread count for [ch]. A channel seen for the first time starts at 0 (old posts aren't "new"). */
    fun count(ctx: Context, ch: Channel) {
        if (ch.owned) {
            ch.unread = 0
            return
        }
        val prefs = p(ctx)
        val key = "r_${ch.id}"
        val cloud = ch.posts.filter { it.cloud }
        val localMax = cloud.maxOfOrNull { it.id } ?: 0
        val newest = maxOf(ch.lastPid, localMax)
        if (!prefs.contains(key)) {
            if (maxOf(newest, ch.topPid) <= 0) {
                ch.unread = 0
                return
            }
            prefs.edit().putInt(key, maxOf(newest, ch.topPid)).apply()
        }
        val seen = prefs.getInt(key, newest)
        if (newest <= seen) {
            ch.unread = 0
            return
        }
        val from = whole[ch.id]
        ch.unread = if (from != null && from <= seen + 1) {
            // The phone has every post after the mark: count them, plus newer ones it hasn't got yet.
            cloud.count { it.id > seen } + (ch.lastPid - localMax).coerceAtLeast(0)
        } else {
            newest - seen
        }
    }

    /** Id of the first post newer than the read mark (0 = nothing unread / first visit). */
    fun firstUnread(ctx: Context, ch: Channel): Int {
        if (ch.owned) return 0
        val prefs = p(ctx)
        val key = "r_${ch.id}"
        if (!prefs.contains(key)) return 0
        val seen = prefs.getInt(key, 0)
        return ch.posts.filter { it.cloud && it.id > seen }.minOfOrNull { it.id } ?: 0
    }

    /** You opened / looked at the channel: everything in it is seen (the mark never goes back). */
    fun seen(ctx: Context, ch: Channel) {
        val newest = maxOf(ch.lastPid, ch.topPid, ch.posts.filter { it.cloud }.maxOfOrNull { it.id } ?: 0)
        val prefs = p(ctx)
        val key = "r_${ch.id}"
        val old = prefs.getInt(key, 0)
        if (newest > old || !prefs.contains(key)) prefs.edit().putInt(key, maxOf(newest, old)).apply()
        ch.unread = 0
    }
}


/** Posts just deleted here: a check that was already on its way must not bring them back for a moment (v57). */
object PendingDel {
    private const val P = "passkal_v63_pdel"
    private fun sp(c: Context) = c.getSharedPreferences(P, Context.MODE_PRIVATE)
    fun add(c: Context, ch: Long, id: Int) {
        val s = (sp(c).getStringSet("k", emptySet()) ?: emptySet()).toMutableSet()
        s.add("$ch:$id")
        sp(c).edit().putStringSet("k", s).apply()
    }
    fun remove(c: Context, ch: Long, id: Int) {
        val s = (sp(c).getStringSet("k", emptySet()) ?: emptySet()).toMutableSet()
        if (s.remove("$ch:$id")) sp(c).edit().putStringSet("k", s).apply()
    }
    fun ids(c: Context, ch: Long): List<Int> =
        (sp(c).getStringSet("k", emptySet()) ?: emptySet()).mapNotNull { it.split(":").let { p -> if (p.size == 2 && p[0] == ch.toString()) p[1].toIntOrNull() else null } }
    private var cache: Set<String> = emptySet()
    private var at = 0L
    fun has(c: Context, ch: Long, id: Int): Boolean {
        val now = System.currentTimeMillis()
        if (now - at > 1500) { cache = sp(c).getStringSet("k", emptySet()) ?: emptySet(); at = now }
        return "$ch:$id" in cache
    }
}

object Tombs {
    private val gone = HashMap<Int, Long>()
    fun add(id: Int) { if (id > 0) synchronized(gone) { gone[id] = System.currentTimeMillis() + 90_000L } }
    fun drop(id: Int) { synchronized(gone) { gone.remove(id) } }
    fun has(id: Int): Boolean = synchronized(gone) {
        val t = gone[id] ?: return false
        if (t < System.currentTimeMillis()) { gone.remove(id); false } else true
    }
}
