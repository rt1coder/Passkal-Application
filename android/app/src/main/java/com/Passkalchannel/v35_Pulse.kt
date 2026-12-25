// v35: always connected while the app is open. One small live line to the server ("pulse"): when a post,
// a message to a channel, or a story arrives, the server pings this phone at once and only that channel is
// fetched (no polling every second, which would cost the server a read per phone per second).
// The line closes 20 seconds after the app goes to the background and opens again when it comes back.
package com.Passkalchannel

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference

object Pulse {
    private val main = Handler(Looper.getMainLooper())
    private var ws: RoomWs? = null
    private var app: Context? = null
    @Volatile var connected = false
        private set
    private var wantOpen = false
    private var backoff = 1000L
    private val listeners = ArrayList<WeakReference<(Long, String) -> Unit>>()
    private val dmListeners = ArrayList<WeakReference<(Long, String, String, List<String>) -> Unit>>()
    private val dmMsgListeners = ArrayList<WeakReference<(Long, String, String, JSONObject) -> Unit>>()
    private var sentSubs = ""
    // Last targeted event applied (the server's per-person seq): sent back on reconnect for catch-up.
    private var lastSeq = 0L
    private var evDone = ""

    /** True once when [k] on [chId] was already applied from its payload (no fetch needed). */
    fun consumeEv(chId: Long, k: String): Boolean {
        val key = "$chId:$k"
        if (evDone != key) return false
        evDone = ""
        return true
    }

    /** [f] hears (channel id, kind): "post", "edit", "del", "pin", "dm", "dmin", "story". */
    fun listen(f: (Long, String) -> Unit) {
        listeners.removeAll { it.get() == null }
        if (listeners.any { it.get() === f }) return
        listeners.add(WeakReference(f))
    }

    /** DM deletions: [f] hears (channel id, "dmclear"/"dmblock"/"dmdel", whose thread, deleted ids). */
    fun listenDm(f: (Long, String, String, List<String>) -> Unit) {
        dmListeners.removeAll { it.get() == null }
        if (dmListeners.any { it.get() === f }) return
        dmListeners.add(WeakReference(f))
    }

    /** A DM message itself, carried by the targeted pulse: [f] hears (channel id, kind, whose thread, message). */
    fun listenDmMsg(f: (Long, String, String, JSONObject) -> Unit) {
        dmMsgListeners.removeAll { it.get() == null }
        if (dmMsgListeners.any { it.get() === f }) return
        dmMsgListeners.add(WeakReference(f))
    }

    private var started = 0

    /** Every screen of the app (BaseActivity): the line is open while any is on screen. */
    fun screenStarted(ctx: Context) {
        started++
        foreground(ctx)
    }

    fun screenStopped() {
        started = (started - 1).coerceAtLeast(0)
        if (started == 0) background()
    }

    fun foreground(ctx: Context) {
        app = ctx.applicationContext
        main.removeCallbacks(closeLater)
        wantOpen = true
        if (ws == null) connect()
        else subscribe()
    }

    fun background() {
        main.removeCallbacks(closeLater)
        main.postDelayed(closeLater, 20_000L)
    }

    private val closeLater = Runnable {
        wantOpen = false
        ws?.close()
        ws = null
        connected = false
    }

    private fun connect() {
        val a = app ?: return
        if (!Backend.REMOTE || !Session.loggedIn(a) || !wantOpen) return
        val uid = Session.key(a)
        val token = Tokens.access(uid)
        if (token == null) {
            // A fresh sign-in token first (the request renews it), then the line.
            Api.call(a, "POST", "/v1/lock/status", JSONObject()) { main.postDelayed({ if (ws == null) connect() }, 200) }
            return
        }
        val url = Backend.API_BASE + "/v1/pulse/ws"
        val h = mapOf(
            "X-Device" to DeviceSig.hash(a),
            "X-App-Sig" to DeviceSig.appSignature(a),
            "X-App-Ver" to UpdateGate.version(a).toString(),
            "Authorization" to "Bearer $token",
        )
        lateinit var w: RoomWs
        w = RoomWs(url, h, object : RoomWs.Listener {
            override fun onOpen() {
                main.post {
                    if (ws !== w) return@post
                    connected = true
                    backoff = 1000L
                    sentSubs = ""
                    val prefs = a.getSharedPreferences("pulse", Context.MODE_PRIVATE)
                    lastSeq = if (prefs.getString("uid", "") == Session.key(a)) prefs.getLong("seq", 0L) else 0L
                    subscribe()
                    // Catch-up: replay the targeted events missed while away (or a gap = fetch once).
                    w.send(JSONObject().put("t", "hello").put("seq", lastSeq).toString())
                    // Anything that happened while the line was closed comes now.
                    Cloud.sync(a, force = true)
                }
            }

            override fun onText(s: String) {
                val m = try { JSONObject(s) } catch (e: Throwable) { return }
                val t = m.optString("t")
                if (t == "hello" || t == "gap") {
                    main.post {
                        if (ws !== w) return@post
                        lastSeq = m.optLong("seq")
                        app?.let { it.getSharedPreferences("pulse", Context.MODE_PRIVATE).edit().putString("uid", Session.key(it)).putLong("seq", lastSeq).apply() }
                        if (t == "gap") app?.let { Cloud.sync(it, force = true) }
                    }
                    return
                }
                if (t != "n") return
                val ch = m.optLong("ch")
                val k = m.optString("k")
                val du = m.optString("du")
                val ids = ArrayList<String>()
                m.optJSONArray("ids")?.let { a -> for (i in 0 until a.length()) ids.add(a.optString(i)) }
                val msg = m.optJSONObject("m")
                val ev = m.optJSONObject("ev")
                val seq = m.optLong("seq")
                main.post {
                    if (ws !== w) return@post
                    if (seq > 0) {
                        if (seq <= lastSeq) return@post // a replay of something already applied
                        lastSeq = seq
                        app?.let { it.getSharedPreferences("pulse", Context.MODE_PRIVATE).edit().putString("uid", Session.key(it)).putLong("seq", seq).apply() }
                    }
                    arrived(ch, k, du, ids, msg, ev)
                }
            }

            override fun onClosed(code: Int, why: String) {
                main.post {
                    if (ws !== w) return@post
                    ws = null
                    connected = false
                    if (!wantOpen) return@post
                    // Exponential backoff with jitter, so many phones never reconnect in one wave.
                    main.postDelayed({ if (ws == null && wantOpen) connect() }, backoff + (Math.random() * backoff / 2).toLong())
                    backoff = (backoff * 2).coerceAtMost(30_000L)
                }
            }
        })
        ws = w
        w.connect()
    }

    /** The channels this phone follows (joined, owned, and the one on the screen). */
    fun subscribe(extra: Long = 0L) {
        val w = ws ?: return
        if (!connected) return
        val ids = Demo.channels.filter { it.cloud && it.removed.isEmpty() }.map { it.id }.toMutableSet()
        if (extra > 0) ids.add(extra)
        currentOpen.takeIf { it > 0 }?.let { ids.add(it) }
        val list = ids.sorted().take(500)
        val key = list.joinToString(",")
        if (key == sentSubs) return
        if (w.send(JSONObject().put("t", "sub").put("ch", JSONArray(list)).toString())) sentSubs = key
    }

    /** The channel on the screen (also a found channel you're only looking at). */
    var currentOpen = 0L
        set(v) { field = v; subscribe() }

    private fun arrived(chId: Long, k: String, du: String = "", ids: List<String> = emptyList(), msg: JSONObject? = null, ev: JSONObject? = null) {
        val a = app ?: return
        // The change itself rode the line: apply it now, and the screens only redraw (no fetch).
        evDone = ""
        if (ev != null) Demo.find(chId)?.let { if (Cloud.applyEv(a, it, k, ev)) evDone = "$chId:$k" }
        listeners.toList().forEach { it.get()?.invoke(chId, k) }
        if (k == "dmclear" || k == "dmblock" || k == "dmdel") dmListeners.toList().forEach { it.get()?.invoke(chId, k, du, ids) }
        if ((k == "dm" || k == "dmin") && msg != null) dmMsgListeners.toList().forEach { it.get()?.invoke(chId, k, du, msg) }
        val ch = Demo.find(chId) ?: return
        when (k) {
            // The open channel fetches itself (pulseHere); fetching here too was a second concurrent pull.
            "post", "edit", "del", "pin", "rx" -> if (evDone != "$chId:$k" && currentOpen != chId) Cloud.loadPosts(a, ch, quick = true) { changed ->
                if (changed) {
                    ReadMarks.count(a, ch)
                    Demo.save(a)
                    Cloud.onChange?.invoke()
                }
            }
            "story" -> Cloud.sync(a, force = true)
        }
    }
}
