package com.Passkalchannel

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject

object SearchCache {
    private const val TTL = 10 * 60_000L
    private const val KEEP = 40
    private val main = Handler(Looper.getMainLooper())
    private val mem = LinkedHashMap<String, Pair<Long, List<Channel>>>()
    private var loaded = false
    private val inFlight = HashMap<String, MutableList<(List<Channel>) -> Unit>>()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("passkal_v20_search_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)

    private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val o = JSONObject(prefs(ctx).getString("c", "{}") ?: "{}")
            val now = System.currentTimeMillis()
            o.keys().forEach { k ->
                val e = o.optJSONObject(k) ?: return@forEach
                val at = e.optLong("at")
                if (now - at > TTL) return@forEach
                val arr = e.optJSONArray("l") ?: JSONArray()
                mem[k] = at to (0 until arr.length()).map { Cloud.fromJson(arr.getJSONObject(it)) }
            }
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Search.kt:load")
        }
    }

    private fun persist(ctx: Context) {
        val o = JSONObject()
        mem.entries.toList().takeLast(KEEP).forEach { (k, v) ->
            val arr = JSONArray()
            v.second.forEach { arr.put(Cloud.toJson(it)) }
            o.put(k, JSONObject().put("at", v.first).put("l", arr))
        }
        prefs(ctx).edit().putString("c", o.toString()).apply()
    }

    fun key(q: String): String = SearchNorm.norm(q.take(Rules6.SEARCH_MAX))

    fun cached(ctx: Context, q: String): List<Channel>? {
        load(ctx)
        val e = mem[key(q)] ?: return null
        if (System.currentTimeMillis() - e.first > TTL) {
            mem.remove(key(q))
            return null
        }
        return e.second
    }

    fun search(ctx: Context, q: String, onPhoto: () -> Unit, done: (List<Channel>) -> Unit) {
        val app = ctx.applicationContext
        cached(app, q)?.let { list ->
            attachPhotos(app, list, onPhoto)
            return done(list)
        }
        val k = key(q)
        inFlight[k]?.let { it.add(done); return }
        inFlight[k] = mutableListOf(done)
        Cloud.search(app, q) { found ->
            mem.remove(k)
            mem[k] = System.currentTimeMillis() to found
            while (mem.size > KEEP) mem.remove(mem.keys.first())
            persist(app)
            // v35: the list shows with its pictures ready: pictures not on the phone yet come down first
            // (0.6 s at most; a slow one is put in place when it arrives).
            val need = found.count { ch -> ch.photoKey.isNotEmpty() && !MediaFiles.target(app, ch.photoKey, "avatar", "").let { it.exists() && it.length() > 0 } && Demo.find(ch.id)?.photoPath?.let { java.io.File(it).exists() } != true }
            var got = 0
            var delivered = false
            val deliver = {
                if (!delivered) {
                    delivered = true
                    val waiting = inFlight.remove(k).orEmpty()
                    waiting.forEach { it(found) }
                }
            }
            attachPhotos(app, found) {
                onPhoto()
                if (++got >= need) deliver()
            }
            // The first results' posts come down while you look at the list.
            Prefetch.results(app, found)
            if (need == 0) deliver() else main.postDelayed({ deliver() }, 600)
        }
    }

    private val loading = HashSet<String>()

    fun attachPhotos(ctx: Context, list: List<Channel>, onPhoto: () -> Unit) {
        list.forEach { ch ->
            val key = ch.photoKey
            if (key.isEmpty()) return@forEach
            Demo.find(ch.id)?.photoPath?.takeIf { java.io.File(it).exists() }?.let {
                ch.photoPath = it
                return@forEach
            }
            val f = MediaFiles.target(ctx, key, "avatar", "")
            if (f.exists() && f.length() > 0) {
                ch.photoPath = f.absolutePath
                return@forEach
            }
            if (!loading.add(key)) return@forEach
            Transfer.download(ctx, key, f, 0, {}) { ok ->
                main.post {
                    loading.remove(key)
                    if (ok) {
                        list.filter { it.photoKey == key }.forEach { it.photoPath = f.absolutePath }
                        onPhoto()
                    }
                }
            }
        }
    }

    fun clear(ctx: Context) {
        mem.clear()
        prefs(ctx).edit().clear().apply()
    }
}

object SearchDebounce {
    const val PAUSE_MS = 900L

    fun ready(q: String): Boolean {
        val t = q.trim().replace("@", "")
        return t.length >= 2
    }
}
