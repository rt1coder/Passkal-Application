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
    private var sentSubs = ""

    /** [f] hears (channel id, kind): "post", "edit", "del", "pin", "dm", "dmin", "story". */
    fun listen(f: (Long, String) -> Unit) {
        listeners.removeAll { it.get() == null }
        if (listeners.any { it.get() === f }) return
        listeners.add(WeakReference(f))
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
                    subscribe()
                    // Anything that happened while the line was closed comes now.
                    Cloud.sync(a, force = true)
                }
            }

            override fun onText(s: String) {
                val m = try { JSONObject(s) } catch (e: Throwable) { return }
                if (m.optString("t") != "n") return
                val ch = m.optLong("ch")
                val k = m.optString("k")
                main.post { if (ws === w) arrived(ch, k) }
            }

            override fun onClosed(code: Int, why: String) {
                main.post {
                    if (ws !== w) return@post
                    ws = null
                    connected = false
                    if (!wantOpen) return@post
                    main.postDelayed({ if (ws == null && wantOpen) connect() }, backoff)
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

    private fun arrived(chId: Long, k: String) {
        val a = app ?: return
        listeners.toList().forEach { it.get()?.invoke(chId, k) }
        val ch = Demo.find(chId) ?: return
        when (k) {
            "post", "edit", "del", "pin" -> Cloud.loadPosts(a, ch, quick = true) { changed ->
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
