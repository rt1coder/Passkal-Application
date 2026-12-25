// v17: channel rooms (live voice). This file: the live connection (WebSocket), the voice (WebRTC
// through Cloudflare's SFU) and the room's state on this phone. Zero trust: the phone holds no keys and
// decides nothing. The server (the room's Durable Object) checks every action: who may speak, who is
// muted or kicked, which voices this phone may receive. Nothing is recorded, anywhere.
package com.Passkalchannel

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/* ======================================================================================
 * A small WebSocket client (TLS, RFC 6455): no extra library needed.
 * ====================================================================================== */

class RoomWs(private val url: String, private val headers: Map<String, String>, private val l: Listener) {
    interface Listener {
        fun onOpen()
        fun onText(s: String)
        fun onClosed(code: Int, why: String)
    }

    @Volatile private var sock: Socket? = null
    @Volatile private var out: OutputStream? = null
    @Volatile private var done = false
    @Volatile private var lastRx = 0L
    @Volatile private var closing = false
    private val rnd = SecureRandom()
    private val wlock = Any()
    // Everything going out is written on its own thread, never on the screen's thread: Android refuses
    // network work there (the message would be lost — e.g. "end" — and a slow network would freeze the screen).
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "room-ws-out").apply { isDaemon = true } }

    fun connect() {
        Thread({ run() }, "room-ws").start()
    }

    private fun run() {
        var code = 1006
        var why = "lost"
        try {
            val u = java.net.URI(url)
            val host = u.host
            val path = (u.rawPath ?: "/") + (u.rawQuery?.let { "?$it" } ?: "")
            val plain = Socket()
            plain.connect(InetSocketAddress(host, 443), 10_000)
            val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain, host, 443, true) as SSLSocket
            s.startHandshake()
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.session)) throw IllegalStateException("host")
            sock = s
            val o = s.getOutputStream()
            out = o
            val i = s.getInputStream()
            val keyBytes = ByteArray(16).also { rnd.nextBytes(it) }
            val key = Base64.encodeToString(keyBytes, Base64.NO_WRAP)
            val req = StringBuilder()
                .append("GET ").append(path).append(" HTTP/1.1\r\n")
                .append("Host: ").append(host).append("\r\n")
                .append("Upgrade: websocket\r\nConnection: Upgrade\r\n")
                .append("Sec-WebSocket-Key: ").append(key).append("\r\n")
                .append("Sec-WebSocket-Version: 13\r\n")
            headers.forEach { (k, v) -> req.append(k).append(": ").append(v).append("\r\n") }
            req.append("\r\n")
            o.write(req.toString().toByteArray(Charsets.UTF_8))
            o.flush()
            val head = readHead(i)
            val status = head.lineSequence().firstOrNull().orEmpty()
            if (!status.contains(" 101")) {
                code = Regex(" (\\d{3})").find(status)?.groupValues?.get(1)?.toIntOrNull() ?: 1002
                why = "http"
                throw IllegalStateException("status $status")
            }
            val accept = Base64.encodeToString(
                MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()), Base64.NO_WRAP)
            if (!head.lines().any { it.startsWith("Sec-WebSocket-Accept:", true) && it.substringAfter(":").trim() == accept }) throw IllegalStateException("accept")
            lastRx = System.currentTimeMillis()
            l.onOpen()
            startPing()
            readLoop(i)?.let { (c, w) ->
                code = c
                why = w
            }
        } catch (e: Throwable) {
            if (code == 1006) why = e.javaClass.simpleName
        } finally {
            finish(code, why)
        }
    }

    private fun readHead(i: InputStream): String {
        val b = java.io.ByteArrayOutputStream()
        var n = 0
        while (b.size() < 16_384) {
            val c = i.read()
            if (c < 0) throw java.io.EOFException()
            b.write(c)
            n = if ((c == '\r'.code && (n == 0 || n == 2)) || (c == '\n'.code && (n == 1 || n == 3))) n + 1 else 0
            if (n == 4) break
        }
        return b.toString("UTF-8")
    }

    private fun readFully(i: InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var got = 0
        while (got < n) {
            val r = i.read(buf, got, n - got)
            if (r < 0) throw java.io.EOFException()
            got += r
        }
        return buf
    }

    /** Frames until the server closes; returns its close code. */
    private fun readLoop(i: InputStream): Pair<Int, String>? {
        val text = java.io.ByteArrayOutputStream()
        while (!done) {
            val h = readFully(i, 2)
            val fin = (h[0].toInt() and 0x80) != 0
            val op = h[0].toInt() and 0x0f
            val masked = (h[1].toInt() and 0x80) != 0
            var len = (h[1].toInt() and 0x7f).toLong()
            if (len == 126L) {
                val x = readFully(i, 2)
                len = (((x[0].toInt() and 0xff) shl 8) or (x[1].toInt() and 0xff)).toLong()
            } else if (len == 127L) {
                val x = readFully(i, 8)
                len = 0
                for (k in 0 until 8) len = (len shl 8) or (x[k].toLong() and 0xff)
            }
            if (len > 4_000_000) throw IllegalStateException("too big")
            val mask = if (masked) readFully(i, 4) else null
            val data = readFully(i, len.toInt())
            if (mask != null) for (k in data.indices) data[k] = (data[k].toInt() xor mask[k % 4].toInt()).toByte()
            lastRx = System.currentTimeMillis()
            when (op) {
                0x1, 0x0 -> {
                    text.write(data)
                    if (fin) {
                        val s = text.toString("UTF-8")
                        text.reset()
                        if (s != "pong") l.onText(s)
                    }
                }
                0x8 -> {
                    val c = if (data.size >= 2) ((data[0].toInt() and 0xff) shl 8) or (data[1].toInt() and 0xff) else 1005
                    val w = if (data.size > 2) String(data, 2, data.size - 2, Charsets.UTF_8) else ""
                    try { frame(0x8, data.copyOfRange(0, minOf(2, data.size))) } catch (e: Throwable) {}
                    return c to w
                }
                0x9 -> frame(0xA, data)
            }
        }
        return null
    }

    private fun frame(op: Int, payload: ByteArray) {
        val o = out ?: throw IllegalStateException("closed")
        val head = java.io.ByteArrayOutputStream()
        head.write(0x80 or op)
        val n = payload.size
        when {
            n < 126 -> head.write(0x80 or n)
            n < 65_536 -> { head.write(0x80 or 126); head.write(n shr 8); head.write(n and 0xff) }
            else -> { head.write(0x80 or 127); for (k in 7 downTo 0) head.write(((n.toLong() shr (8 * k)) and 0xff).toInt()) }
        }
        val mask = ByteArray(4).also { rnd.nextBytes(it) }
        head.write(mask)
        val body = ByteArray(n) { (payload[it].toInt() xor mask[it % 4].toInt()).toByte() }
        synchronized(wlock) {
            o.write(head.toByteArray())
            o.write(body)
            o.flush()
        }
    }

    /** Queued and sent in order. A failed write closes the line (the room then reconnects). */
    fun send(s: String): Boolean {
        if (done || closing) return false
        val bytes = s.toByteArray(Charsets.UTF_8)
        return try {
            writer.execute {
                if (done) return@execute
                try {
                    frame(0x1, bytes)
                } catch (e: Throwable) {
                    try { sock?.close() } catch (x: Throwable) {}
                }
            }
            true
        } catch (e: Throwable) {
            false
        }
    }

    private fun startPing() {
        Thread({
            while (!done) {
                try { Thread.sleep(15_000) } catch (e: InterruptedException) { break }
                if (done) break
                // Answered by the server without waking the room; 40 s of silence = the line is dead.
                if (System.currentTimeMillis() - lastRx > 40_000) {
                    try { sock?.close() } catch (e: Throwable) {}
                    break
                }
                send("ping")
            }
        }, "room-ping").apply { isDaemon = true }.start()
    }

    /** Says goodbye after what is already queued (e.g. "leave", "end"), then closes. Any thread. */
    fun close() {
        if (done || closing) return
        closing = true
        val bye = Runnable {
            try { if (!done) frame(0x8, byteArrayOf(0x03, 0xE8.toByte())) } catch (e: Throwable) {}
            done = true
            try { sock?.close() } catch (e: Throwable) {}
        }
        try {
            writer.execute(bye)
            writer.shutdown()
        } catch (e: Throwable) {
            Thread(bye, "room-ws-bye").start()
        }
    }

    @Volatile private var reported = false
    private fun finish(code: Int, why: String) {
        done = true
        try { sock?.close() } catch (e: Throwable) {}
        try { writer.shutdown() } catch (e: Throwable) {}
        if (reported) return
        reported = true
        l.onClosed(code, why)
    }
}

/* ======================================================================================
 * The room on this phone
 * ====================================================================================== */

class RoomPerson(val uid: String, var name: String, var photo: String)

class RoomSeat(val n: Int, val uid: String?, val name: String, val photo: String, val lock: Boolean, val fm: Boolean, val mic: Boolean, val live: Boolean, val away: Boolean = false, val music: String = "")

object RoomEngine {
    // What the screens listen to: "snap", "state", "people", "levels", "react", "say", "note", "check",
    // "you_speak", "you_muted", "you_unmuted", "you_down", "kicked", "ended", "error", "mic".
    private val listeners = ArrayList<java.lang.ref.WeakReference<(String, JSONObject) -> Unit>>()
    private val main = Handler(Looper.getMainLooper())
    private val rtc = Executors.newSingleThreadExecutor { r -> Thread(r, "room-rtc") }

    @Volatile var ch = 0L
        private set
    var chTitle = ""
        private set
    var me = ""
        private set
    var owner = ""
        private set
    /** True when the host opened the call as the channel (its name and picture), false for the personal profile. */
    var hostAsChannel = false
        private set
    var type = "open"
        private set
    var title = ""
        private set
    var cap = 0
        private set
    var started = 0L
        private set
    var count = 0
        private set
    var seats: List<RoomSeat> = emptyList()
        private set
    val hands = ArrayList<RoomPerson>()
    /** Account numbers (the "ID" in the profile) of the people seen in this room. */
    val pids = HashMap<String, String>()

    private fun pidOf(o: JSONObject) {
        val u = o.optString("uid")
        val p = o.optString("pid")
        if (u.isNotEmpty() && u != "null" && p.isNotEmpty()) pids[u] = p
    }

    /** People the host took off the mics for this room (they still listen). */
    val nomic = HashSet<String>()
    val people = LinkedHashMap<String, RoomPerson>()
    val levels = HashMap<String, Float>()
    @Volatile var connected = false
        private set
    var micOn = false
        private set
    var handUp = false
        private set
    var lastSpeechAt = 0L
        private set

    private var app: Context? = null
    private var ws: RoomWs? = null
    private var pass: String? = null
    private var leaving = false
    private var retries = 0
    // After a reconnect: your voice goes back out (muted again if it was muted).
    private var resumeMic = false
    @Volatile private var resumeMuted = false
    private var iceFails = 0
    // Candidates found for the current offer (voice thread).
    private val cands = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var srflx = false

    // WebRTC (all on the "room-rtc" thread)
    private var factory: PeerConnectionFactory? = null
    @Volatile private var inited = false
    private var adm: JavaAudioDeviceModule? = null
    @Volatile private var pc: PeerConnection? = null
    private var micSource: AudioSource? = null
    private var micTrack: AudioTrack? = null
    private var micTr: RtpTransceiver? = null
    @Volatile private var publishing = false
    // Read by the stats thread, written by the voice thread.
    private val midToUid = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val trackToMid = java.util.concurrent.ConcurrentHashMap<String, String>()
    // Main thread only.
    private val pulled = HashSet<String>()

    // One voice step at a time (publish / pull); the next waits.
    private val ops = ArrayDeque<() -> Unit>()
    private var opBusy = false
    private var opToken = 0

    val active: Boolean get() = ch != 0L
    val isHost: Boolean get() = me.isNotEmpty() && me == owner
    var yt: JSONObject? = null
        private set
    var ytCtlUid = ""
        private set
    var ytCtlName = ""
        private set
    /** Who has the YouTube controls: the owner, or the one person the owner handed them to. */
    val ytControls: Boolean get() = me.isNotEmpty() && (me == owner || me == ytCtlUid)
    /** Who sees the YouTube button: the owner always (to open the "handed over" sheet), and the holder. */
    val ytButton: Boolean get() = me.isNotEmpty()
    val ytLocked: Boolean get() = !ytControls
    private var ytPending: JSONObject? = null
    fun ytForce() {
        val p = ytPending ?: return
        ytPending = null
        send(p.put("force", true))
    }
    fun ytGrant(uid: String) = send(JSONObject().put("t", "ytgrant").put("uid", uid))
    fun ytRevoke() = send(JSONObject().put("t", "ytrevoke"))
    private fun readYtCtl(uid: String, name: String) {
        ytCtlUid = uid
        ytCtlName = if (uid.isEmpty()) "" else name
    }

    fun ytSend(act: String, v: String, at: Double, title: String) {
        val o = JSONObject().put("t", "yt").put("act", act).put("v", v).put("at", at).put("title", title.take(80))
        ytPending = if (act == "play" || act == "load") JSONObject(o.toString()) else null
        send(o)
    }
    val mySeat: RoomSeat? get() = seats.firstOrNull { it.uid == me }

    fun listen(f: (String, JSONObject) -> Unit) {
        listeners.removeAll { it.get() == null || it.get() === f }
        listeners.add(java.lang.ref.WeakReference(f))
    }

    fun unlisten(f: (String, JSONObject) -> Unit) {
        listeners.removeAll { it.get() == null || it.get() === f }
    }

    private fun emit(ev: String, data: JSONObject = JSONObject()) {
        main.post { listeners.toList().forEach { it.get()?.invoke(ev, data) } }
    }

    /* ---------- joining ---------- */

    /** Opens a room (owner) on the server, then joins it. done(null) = in; else an error code. */
    fun create(ctx: Context, channel: Channel, body: JSONObject, done: (String?, JSONObject?) -> Unit) {
        if (RecState48.on()) return done("recording", null)
        if (active && ch != channel.id) return done("in_call", null)
        body.put("channel", channel.id)
        Api.call(ctx, "POST", "/v1/rooms/create", body) { r ->
            val t = r.data?.optString("ticket").orEmpty()
            if (!r.ok || t.isEmpty()) return@call done(r.error ?: "network", r.data)
            pass = body.optString("pass").ifEmpty { null }
            connect(ctx, channel, t)
            done(null, r.data)
        }
    }

    /** A ticket asked early (when the room's bar shows) for an open room: joining skips that wait. */
    private var early: Triple<Long, Long, JSONObject>? = null
    private var earlyAsking = false

    fun preTicket(ctx: Context, channel: Channel, type: String) {
        if (type == "pass" || earlyAsking || (active && ch == channel.id)) return
        val e = early
        if (e != null && e.first == channel.id && System.currentTimeMillis() - e.second < 40_000L) return
        earlyAsking = true
        Api.call(ctx, "POST", "/v1/rooms/join", JSONObject().put("channel", channel.id)) { r ->
            earlyAsking = false
            val d = r.data
            if (r.ok && d != null && d.optString("ticket").isNotEmpty()) early = Triple(channel.id, System.currentTimeMillis(), d)
        }
    }

    /** Joins a live room (password rooms: [password]). */
    fun join(ctx: Context, channel: Channel, password: String?, done: (String?, JSONObject?) -> Unit) {
        if (active && ch == channel.id && connected) return done(null, null)
        if (RecState48.on()) return done("recording", null)
        if (active && ch != channel.id) return done("in_call", null)
        // Asked a moment ago (tickets live 60 s): straight in.
        val e = early
        early = null
        if (password.isNullOrEmpty() && e != null && e.first == channel.id && System.currentTimeMillis() - e.second < 45_000L) {
            pass = null
            connect(ctx, channel, e.third.optString("ticket"))
            return done(null, e.third)
        }
        val body = JSONObject().put("channel", channel.id)
        if (!password.isNullOrEmpty()) body.put("pass", password)
        Api.call(ctx, "POST", "/v1/rooms/join", body) { r ->
            val t = r.data?.optString("ticket").orEmpty()
            if (!r.ok || t.isEmpty()) return@call done(r.error ?: "network", r.data)
            pass = password
            connect(ctx, channel, t)
            done(null, r.data)
        }
    }

    private fun connect(ctx: Context, channel: Channel, ticket: String) {
        Watch.crumb("room connect", true)
        Watch.room(true)
        if (active && ch != channel.id) leave()
        app = ctx.applicationContext
        ch = channel.id
        chTitle = channel.title
        leaving = false
        retries = 0
        openWs(ticket)
    }

    private fun openWs(ticket: String) {
        val a = app ?: return
        val url = Backend.API_BASE.replace("https://", "https://") + "/v1/rooms/ws?ch=" + ch + "&t=" + URLEncoder.encode(ticket, "UTF-8")
        val h = mapOf(
            "X-Device" to DeviceSig.hash(a),
            "X-App-Sig" to DeviceSig.appSignature(a),
            "X-App-Ver" to UpdateGate.version(a).toString(),
        )
        ws?.close()
        lateinit var w: RoomWs
        // Only the current line counts: messages from an older one (closed, replaced) are dropped.
        w = RoomWs(url, h, object : RoomWs.Listener {
            override fun onOpen() {
                main.post {
                    if (ws !== w) return@post
                    connected = true
                    retries = 0
                }
            }

            override fun onText(s: String) {
                val m = try { JSONObject(s) } catch (e: Throwable) { return }
                main.post { if (ws === w) onMessage(m) }
            }

            override fun onClosed(code: Int, why: String) {
                main.post { if (ws === w) onClosed(code) }
            }
        })
        ws = w
        w.connect()
    }

    private fun send(m: JSONObject): Boolean = ws?.send(m.toString()) == true

    private fun onClosed(code: Int) {
        connected = false
        if (leaving || !active) return
        // 4000 ended, 4002 replaced (another phone), 4003 kicked, 401/403/404: no way back in.
        if (code == 4000 || code == 4002 || code == 4003 || code == 401 || code == 403 || code == 404 || retries >= 3) {
            if (code == 4002) emit("error", JSONObject().put("e", "replaced"))
            else if (code != 4000 && code != 4003) emit("ended", JSONObject().put("reason", "lost"))
            return cleanup()
        }
        // The line dropped: a new ticket and a new voice connection (the old one belonged to it).
        retries++
        val a = app ?: return cleanup()
        val wait = longArrayOf(1000, 3000, 6000)[minOf(retries - 1, 2)]
        main.postDelayed({
            if (!active || leaving) return@postDelayed
            val body = JSONObject().put("channel", ch)
            pass?.let { body.put("pass", it) }
            Api.call(a, "POST", "/v1/rooms/join", body) { r ->
                val t = r.data?.optString("ticket").orEmpty()
                if (!active || leaving) return@call
                if (!r.ok || t.isEmpty()) {
                    emit("ended", JSONObject().put("reason", r.error ?: "lost"))
                    return@call cleanup()
                }
                pulled.clear()
                ops.clear()
                opBusy = false
                if (publishing) {
                    resumeMic = true
                    resumeMuted = !micOn
                }
                micOn = false
                rtc.execute { resetPc() }
                openWs(t)
            }
        }, wait)
    }

    /* ---------- messages from the room ---------- */

    private fun onMessage(m: JSONObject) {
        when (m.optString("t")) {
            "snap" -> {
                me = m.optString("me")
                owner = m.optString("owner")
                hostAsChannel = m.optInt("asch", 0) == 1
                type = m.optString("type")
                title = m.optString("title")
                cap = m.optInt("cap")
                started = m.optLong("started")
                readState(m)
                people.clear()
                m.optJSONArray("people")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { p -> pidOf(p); people[p.optString("uid")] = RoomPerson(p.optString("uid"), p.optString("name"), p.optString("photo")) } }
                RoomService.start(app ?: return, mySeat != null && micAllowed())
                if (!startedSound) {
                    startedSound = true
                    sound(ToneGenerator.TONE_PROP_ACK)
                }
                // Host (or a speaker back after a reconnect): the voice goes out at once. Everyone: the voices come in.
                if (mySeat != null && mySeat?.fm != true && (isHost || resumeMic)) startMic()
                resumeMic = false
                pullMissing()
                yt = m.optJSONObject("yt")?.put("rx", android.os.SystemClock.elapsedRealtime())
                readYtCtl(m.optJSONObject("ytctl")?.optString("uid").orEmpty(), m.optJSONObject("ytctl")?.optString("name").orEmpty())
                main.post { YtHost.refresh() }
                emit("snap", m)
            }
            "state" -> {
                val wasOnSeat = mySeat != null
                readState(m)
                if (wasOnSeat && mySeat == null) stopMic(false)
                if (mySeat?.fm == true && publishing) stopMic(false)
                pullMissing()
                main.post { YtHost.ensure() }
                emit("state", m)
            }
            "people" -> {
                m.optJSONArray("add")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { p -> pidOf(p); if (seats.none { it.uid == p.optString("uid") }) people[p.optString("uid")] = RoomPerson(p.optString("uid"), p.optString("name"), p.optString("photo")) } }
                m.optJSONArray("del")?.let { a -> for (i in 0 until a.length()) people.remove(a.optString(i)) }
                count = m.optInt("count", count)
                emit("people", m)
            }
            "track" -> {
                val uid = m.optString("uid")
                if (uid != me) {
                    pulled.remove(uid)
                    pullMissing()
                }
            }
            "pub_ok" -> rtc.execute { onPubAnswer(m.optString("sdp")) }
            "pull_offer" -> rtc.execute { onPullOffer(m.optString("sdp"), m.optJSONArray("tracks")) }
            "pull_ok", "pull_none", "answer_ok" -> {
                if (m.optString("t") == "pull_ok") rtc.execute { mapTracks(m.optJSONArray("tracks")) }
                opDone()
            }
            "err" -> {
                val op = m.optString("op")
                if (op == "pub" || op == "pull" || op == "answer") {
                    if (op == "pub") publishing = false
                    opDone()
                }
                emit("error", m)
            }
            "you_speak" -> emit("you_speak", m)
            "you_muted" -> {
                stopMic(false)
                emit("you_muted", m)
            }
            "you_unmuted" -> emit("you_unmuted", m)
            "you_down" -> {
                stopMic(false)
                emit("you_down", m)
            }
            "kicked" -> {
                leaving = true
                emit("kicked", m)
                cleanup()
            }
            "ended" -> {
                leaving = true
                sound(ToneGenerator.TONE_PROP_NACK)
                emit("ended", m)
                cleanup()
            }
            "check" -> {
                // "Still here?": if someone spoke in the last 5 minutes, the app answers by itself.
                if (System.currentTimeMillis() - lastSpeechAt < 300_000) alive() else emit("check", m)
            }
            "react", "say", "note" -> emit(m.optString("t"), m)
            "ytbusy" -> emit("ytbusy", m)
            "ytctl" -> {
                readYtCtl(m.optString("uid"), m.optString("name"))
                main.post { YtHost.refresh() }
                emit("ytctl", m)
            }
            "yt" -> {
                m.put("rx", android.os.SystemClock.elapsedRealtime())
                yt = m
                main.post { YtHost.refresh() }
                emit("yt", m)
            }
        }
    }

    private var startedSound = false

    private fun readState(m: JSONObject) {
        val before = seats
        val list = ArrayList<RoomSeat>()
        m.optJSONArray("seats")?.let { a ->
            for (i in 0 until a.length()) {
                val s = a.optJSONObject(i) ?: continue
                pidOf(s)
                list.add(RoomSeat(s.optInt("n"), s.optString("uid").takeIf { it.isNotEmpty() && it != "null" }, s.optString("name"), s.optString("photo"),
                    s.optBoolean("lock"), s.optBoolean("fm"), s.optBoolean("mic"), s.optBoolean("live"), s.optBoolean("away"), s.optString("music")))
            }
        }
        seats = list
        // Off a mic but still here: back with the listeners (a "left" follows if they really left).
        before.forEach { o -> val u = o.uid; if (u != null && list.none { it.uid == u }) people[u] = RoomPerson(u, o.name, o.photo) }
        hands.clear()
        m.optJSONArray("hands")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { p -> pidOf(p); hands.add(RoomPerson(p.optString("uid"), p.optString("name"), p.optString("photo"))) } }
        if (hands.none { it.uid == me }) handUp = false
        nomic.clear()
        m.optJSONArray("nomic")?.let { a -> for (i in 0 until a.length()) nomic.add(a.optString(i)) }
        list.forEach { s -> s.uid?.let { people.remove(it) } }
        count = m.optInt("count", count)
        // Seats that stopped sending: forget them (pulled again when they speak again).
        val live = list.filter { it.live && it.uid != null }.map { it.uid!! }.toSet()
        pulled.retainAll(live)
    }

    /* ---------- actions (the server checks each one) ---------- */

    fun micAllowed(): Boolean {
        val a = app ?: return false
        return Build.VERSION.SDK_INT < 23 || a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    /** Big middle button for a speaker: on / off (and back on after the host unmuted you). */
    fun toggleMic() {
        val seat = mySeat ?: return
        if (seat.fm) return emit("error", JSONObject().put("e", "muted_by_host"))
        if (!publishing) return startMic()
        micOn = !micOn
        rtc.execute { try { micTrack?.setEnabled(micOn) } catch (e: Throwable) {} }
        send(JSONObject().put("t", "mic").put("on", micOn))
        emit("mic")
    }

    fun raiseHand(up: Boolean) {
        handUp = up
        send(JSONObject().put("t", "hand").put("up", up))
        emit("mic")
    }

    fun approve(uid: String) = send(JSONObject().put("t", "approve").put("uid", uid))
    fun forceMute(uid: String, on: Boolean) = send(JSONObject().put("t", "fmute").put("uid", uid).put("on", on))
    fun down(uid: String) = send(JSONObject().put("t", "down").put("uid", uid))
    fun kick(uid: String, hours: Int) = send(JSONObject().put("t", "kick").put("uid", uid).put("h", hours))
    fun lockSeat(n: Int, on: Boolean) = send(JSONObject().put("t", "lock").put("n", n).put("on", on))
    /** Host: off the mics for the rest of this room, or back. */
    fun suspendMic(uid: String, on: Boolean, mins: Int = 30) = send(JSONObject().put("t", "nomic").put("uid", uid).put("on", on).put("mins", mins))

    /** The host moves to another (free) mic. */
    fun moveSeat(n: Int) = send(JSONObject().put("t", "move").put("n", n))
    fun react(to: String, e: String) = send(JSONObject().put("t", "react").put("to", to).put("e", e))
    // v35: phrases ("bring me up", "let's talk") show at once; the server takes one every 3 seconds, so a quick
    // second one waits in line here (the person never sees the wait).
    private var lastSayAt = 0L
    private var sayPending = -1
    private val sayRun = Runnable { if (sayPending >= 0) { val k = sayPending; sayPending = -1; sayNow(k) } }
    var lastLocalSay = -1
        private set
    var lastLocalSayAt = 0L
        private set

    fun say(i: Int) {
        lastLocalSay = i
        lastLocalSayAt = System.currentTimeMillis()
        emit("say", JSONObject().put("uid", me).put("name", nameOf(me)).put("i", i).put("local", true))
        val wait = 3100L - (System.currentTimeMillis() - lastSayAt)
        if (wait <= 0) return sayNow(i)
        sayPending = i
        main.removeCallbacks(sayRun)
        main.postDelayed(sayRun, wait)
    }

    fun nameOf(uid: String): String = seats.firstOrNull { it.uid == uid }?.name ?: people[uid]?.name ?: ""
    fun photoOf(uid: String): String = seats.firstOrNull { it.uid == uid }?.photo ?: people[uid]?.photo ?: ""
    fun onMic(uid: String): Boolean = seats.any { it.uid == uid }

    private fun sayNow(i: Int) {
        lastSayAt = System.currentTimeMillis()
        send(JSONObject().put("t", "say").put("i", i))
    }
    fun alive() = send(JSONObject().put("t", "alive"))

    fun leave() {
        if (!active) return
        leaving = true
        send(JSONObject().put("t", "leave"))
        cleanup()
    }

    /** Host: ends the room for everyone (over the live line, and over HTTPS in case the line is down). */
    fun end() {
        if (!active) return
        val id = ch
        val a = app
        leaving = true
        send(JSONObject().put("t", "end"))
        var finished = false
        val finish = {
            if (!finished) {
                finished = true
                if (active && ch == id) cleanup()
            }
        }
        if (a != null) Api.call(a, "POST", "/v1/rooms/end", JSONObject().put("channel", id)) { _ -> main.post { finish() } }
        main.postDelayed({ finish() }, 3000)
    }

    private fun cleanup() {
        Watch.crumb("room closed")
        Watch.room(false)
        yt = null
        readYtCtl("", "")
        main.post { YtRoom.destroy() }
        val w = ws
        val was = ch
        ws = null
        main.postDelayed({ w?.close() }, 300)
        connected = false
        ch = 0L
        me = ""
        owner = ""
        hostAsChannel = false
        seats = emptyList()
        hands.clear()
        people.clear()
        levels.clear()
        micOn = false
        handUp = false
        startedSound = false
        ops.clear()
        opBusy = false
        pulled.clear()
        resumeMic = false
        resumeMuted = false
        iceFails = 0
        main.removeCallbacks(statsLoop)
        rtc.execute { resetPc(); releaseEngine() }
        app?.let { RoomService.stop(it) }
        audioMode(false)
        soundBack()
        // The strip in the channel asks the server again (no "live" left behind).
        if (was != 0L) emit("gone", JSONObject().put("ch", was))
    }

    /** Loads the voice engine early (while the room opens), so the first voice doesn't wait for it. */
    fun prewarm(ctx: Context) {
        if (factory != null || warming) return
        warming = true
        if (app == null) app = ctx.applicationContext
        rtc.execute {
            try { initFactory() } catch (e: Throwable) { Watch.caught(e, "v17_RoomCore.kt:prewarm") }
        }
    }

    @Volatile private var warming = false

    /** The voice connection failed (network change): a fresh line and voice, at most 3 times in a row. */
    private fun voiceLost() {
        if (!active || leaving) return
        iceFails++
        if (iceFails > 3) return emit("error", JSONObject().put("e", "voice_failed"))
        ws?.close()
    }

    /* ---------- voice ---------- */

    private fun initFactory() {
        if (factory != null) return
        val a = app ?: return
        Watch.room(true)
        Watch.crumb("voice: engine start", true)
        if (!inited) {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(a).createInitializationOptions())
            inited = true
        }
        Watch.crumb("voice: audio device", true)
        val b = JavaAudioDeviceModule.builder(a)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
        val m = b.createAudioDeviceModule()
        adm = m
        Watch.crumb("voice: factory", true)
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(m).createPeerConnectionFactory()
        Watch.crumb("voice: ready", true)
    }

    private fun ensurePc(): PeerConnection? {
        pc?.let { return it }
        initFactory()
        Watch.crumb("voice: connection", true)
        val f = factory ?: return null
        val cfg = PeerConnection.RTCConfiguration(listOf(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()))
        cfg.bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
        var made: PeerConnection? = null
        val p = f.createPeerConnection(cfg, object : PeerConnection.Observer {
            override fun onSignalingChange(s: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) {
                when (s) {
                    PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> main.post { iceFails = 0 }
                    PeerConnection.IceConnectionState.FAILED -> main.post { if (made != null && pc === made) voiceLost() }
                    else -> {}
                }
            }
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) {}
            override fun onIceCandidate(c: IceCandidate) {
                cands.incrementAndGet()
                if (c.sdp?.contains(" typ srflx") == true) srflx = true
            }
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
            override fun onAddStream(s: MediaStream) {}
            override fun onRemoveStream(s: MediaStream) {}
            override fun onDataChannel(d: DataChannel) {}
            override fun onRenegotiationNeeded() {}
            // Written out on purpose (see above): never rely on the library's defaults here.
            override fun onStandardizedIceConnectionChange(s: PeerConnection.IceConnectionState) {}
            override fun onConnectionChange(s: PeerConnection.PeerConnectionState) {}
            override fun onIceCandidateError(e: org.webrtc.IceCandidateErrorEvent) {}
            override fun onSelectedCandidatePairChanged(e: org.webrtc.CandidatePairChangeEvent) {}
            override fun onAddTrack(r: org.webrtc.RtpReceiver, s: Array<out MediaStream>) {}
            override fun onRemoveTrack(r: org.webrtc.RtpReceiver) {}
            override fun onTrack(t: RtpTransceiver) {}
        }) ?: return null
        made = p
        pc = p
        main.post {
            // v35: only while this connection is still the room's (a late post after the room closed must not
            // leave the phone in call mode: that froze videos and muted them).
            if (pc !== p || !active || leaving) return@post
            audioMode(true)
            main.removeCallbacks(statsLoop)
            main.postDelayed(statsLoop, 400)
        }
        return p
    }

    private fun resetPc() {
        publishing = false
        micTr = null
        midToUid.clear()
        trackToMid.clear()
        try { pc?.close() } catch (e: Throwable) {}
        try { pc?.dispose() } catch (e: Throwable) {}
        pc = null
        try { micTrack?.dispose() } catch (e: Throwable) {}
        try { micSource?.dispose() } catch (e: Throwable) {}
        micTrack = null
        micSource = null
    }

    private fun queue(op: () -> Unit) {
        main.post {
            ops.addLast(op)
            next()
        }
    }

    private fun next() {
        if (opBusy) return
        val op = ops.removeFirstOrNull() ?: return
        opBusy = true
        val token = ++opToken
        // Nothing back in 7 s: give up this step and go on (the next one isn't held up for long).
        main.postDelayed({ if (opBusy && opToken == token) opDone() }, 7_000)
        rtc.execute { try { op() } catch (e: Throwable) { Watch.caught(e, "v17_RoomCore.kt:op"); opDone() } }
    }

    private fun opDone() {
        main.post {
            opBusy = false
            next()
        }
    }

    /** Voices on the seats this phone doesn't receive yet. */
    private fun pullMissing() {
        val want = seats.filter { it.live && it.uid != null && it.uid != me && it.uid !in pulled }.map { it.uid!! }
        if (want.isEmpty()) return
        pulled.addAll(want)
        queue {
            if (ensurePc() == null) return@queue opDone()
            if (!send(JSONObject().put("t", "pull").put("uids", JSONArray(want)))) opDone()
        }
    }

    private fun onPullOffer(sdp: String, tracks: JSONArray?) {
        Watch.crumb("voice: hear others", true)
        val p = pc ?: return opDone()
        mapTracks(tracks)
        p.setRemoteDescription(object : SdpAdapter() {
            override fun set() {
                p.createAnswer(object : SdpAdapter() {
                    override fun created(d: SessionDescription) {
                        p.setLocalDescription(object : SdpAdapter() {
                            override fun set() {
                                rtc.execute {
                                    indexReceivers()
                                    if (!send(JSONObject().put("t", "answer").put("sdp", p.localDescription?.description ?: d.description))) opDone()
                                }
                            }
                            override fun failed(e: String) = opDone()
                        }, d)
                    }
                    override fun failed(e: String) = opDone()
                }, MediaConstraints())
            }
            override fun failed(e: String) = opDone()
        }, SessionDescription(SessionDescription.Type.OFFER, sdp))
    }

    private fun mapTracks(tracks: JSONArray?) {
        if (tracks == null) return
        for (i in 0 until tracks.length()) tracks.optJSONObject(i)?.let { midToUid[it.optString("mid")] = it.optString("uid") }
    }

    private fun indexReceivers() {
        try {
            pc?.transceivers?.forEach { t ->
                val mid = t.mid ?: return@forEach
                val id = t.receiver?.track()?.id() ?: return@forEach
                trackToMid[id] = mid
            }
        } catch (e: Throwable) {}
    }

    /** Your voice goes out (host at once; others after the host let them speak). */
    fun startMic() {
        if (!micAllowed()) return emit("need_mic")
        if (publishing) return
        publishing = true
        micOn = true
        app?.let { RoomService.start(it, true) }
        queue { publish() }
        emit("mic")
    }

    private fun publish() {
        Watch.crumb("voice: mic on", true)
        val p = ensurePc() ?: return opDone()
        val f = factory ?: return opDone()
        if (micTrack == null) {
            val src = f.createAudioSource(MediaConstraints())
            micSource = src
            micTrack = f.createAudioTrack("mic", src)
        }
        val track = micTrack ?: return opDone()
        track.setEnabled(true)
        val tr = p.addTransceiver(track, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY, listOf("room")))
        micTr = tr
        // 24 kbit/s is plenty for speech (and keeps the monthly free data far).
        try {
            val prm = tr.sender.parameters
            prm.encodings.forEach { it.maxBitrateBps = 24_000 }
            tr.sender.setParameters(prm)
        } catch (e: Throwable) {}
        cands.set(0)
        srflx = false
        p.createOffer(object : SdpAdapter() {
            override fun created(d: SessionDescription) {
                p.setLocalDescription(object : SdpAdapter() {
                    override fun set() {
                        rtc.execute {
                            waitIce(p)
                            val mid = tr.mid
                            val sdp = p.localDescription?.description ?: d.description
                            if (mid == null || !send(JSONObject().put("t", "pub").put("sdp", sdp).put("mid", mid))) {
                                publishing = false
                                opDone()
                            }
                        }
                    }
                    override fun failed(e: String) { publishing = false; opDone() }
                }, d)
            }
            override fun failed(e: String) { publishing = false; opDone() }
        }, MediaConstraints())
    }

    /**
     * Short, bounded wait for this phone's network addresses (Cloudflare's advice): done as soon as
     * gathering finishes, the public address is known, or after 250 ms with any address; 800 ms at most.
     * (A connection that is already up has nothing new to gather, so this returns at once.)
     */
    private fun waitIce(p: PeerConnection) {
        val start = System.currentTimeMillis()
        while (true) {
            val t = System.currentTimeMillis() - start
            if (t >= 800) return
            val st = try { p.iceGatheringState() } catch (e: Throwable) { return }
            if (st == PeerConnection.IceGatheringState.COMPLETE || srflx) return
            if (cands.get() > 0 && t >= 250) return
            try { Thread.sleep(25) } catch (e: InterruptedException) { return }
        }
    }

    private fun onPubAnswer(sdp: String) {
        val p = pc ?: return opDone()
        p.setRemoteDescription(object : SdpAdapter() {
            override fun set() {
                opDone()
                if (resumeMuted) {
                    resumeMuted = false
                    main.post { if (publishing && micOn) toggleMic() }
                }
                emit("mic")
            }
            override fun failed(e: String) {
                publishing = false
                opDone()
            }
        }, SessionDescription(SessionDescription.Type.ANSWER, sdp))
    }

    /** Your voice stops (the server already closed it when the host muted / moved / kicked you). */
    fun stopMic(tellServer: Boolean) {
        if (tellServer) send(JSONObject().put("t", "unpub"))
        publishing = false
        micOn = false
        rtc.execute {
            try { micTr?.sender?.setTrack(null, false) } catch (e: Throwable) {}
            try { micTrack?.setEnabled(false) } catch (e: Throwable) {}
            micTr = null
        }
        app?.let { if (active) RoomService.start(it, false) }
        emit("mic")
    }

    /** Leave the seat yourself (back to listening). */
    fun leaveSeat() {
        stopMic(false)
        send(JSONObject().put("t", "down").put("uid", me))
    }

    /* ---------- who is speaking (levels, for the rings and the big button) ---------- */

    private val statsLoop: Runnable = object : Runnable {
        override fun run() {
            if (!active) return
            rtc.execute {
                val p = pc ?: return@execute
                try {
                    p.getStats { report -> try {
                        val got = HashMap<String, Float>()
                        var mine = 0f
                        for (st in report.statsMap.values) {
                            val mem = st.members
                            if (mem["kind"] != "audio") continue
                            val lvl = (mem["audioLevel"] as? Number)?.toFloat() ?: continue
                            when (st.type) {
                                "inbound-rtp" -> {
                                    val mid = (mem["mid"] as? String) ?: trackToMid[mem["trackIdentifier"] as? String ?: ""]
                                    midToUid[mid ?: ""]?.let { got[it] = maxOf(got[it] ?: 0f, lvl) }
                                }
                                "media-source" -> mine = lvl
                            }
                        }
                        main.post {
                            levels.clear()
                            levels.putAll(got)
                            if (publishing && micOn) levels[me] = mine
                            if (levels.values.any { it > 0.04f }) lastSpeechAt = System.currentTimeMillis()
                            emit("levels")
                        }
                    } catch (t: Throwable) {} }
                } catch (e: Throwable) {}
            }
            main.postDelayed(this, 300)
        }
    }

    /* ---------- sound ---------- */

    private var savedMode = AudioManager.MODE_NORMAL
    private var savedSpeaker = false
    private var modeOn = false

    @Suppress("DEPRECATION")
    private fun audioMode(on: Boolean) {
        val am = app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            if (on && !modeOn) {
                savedMode = am.mode
                savedSpeaker = am.isSpeakerphoneOn
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                am.isSpeakerphoneOn = true
                modeOn = true
            } else if (!on && modeOn) {
                am.mode = savedMode
                am.isSpeakerphoneOn = savedSpeaker
                modeOn = false
            }
        } catch (e: Throwable) {}
    }

    /**
     * v35: after a room the phone's sound is back to normal for sure (videos and voices play with sound): normal
     * mode, the speaker as it was, no call device, and the voice engine closed (it is opened again for the next room).
     */
    @Suppress("DEPRECATION")
    private fun soundBack() {
        val am = app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            if (am.mode == AudioManager.MODE_IN_COMMUNICATION) am.mode = AudioManager.MODE_NORMAL
            if (android.os.Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
            if (am.isSpeakerphoneOn && !savedSpeaker) am.isSpeakerphoneOn = false
        } catch (e: Throwable) {}
        modeOn = false
    }

    /** Closes the voice engine (factory + audio device) after a room; the next room opens it again (prewarm). */
    private fun releaseEngine() {
        if (active) return
        try { factory?.dispose() } catch (e: Throwable) {}
        try { adm?.release() } catch (e: Throwable) {}
        factory = null
        adm = null
        warming = false
    }

    private fun sound(tone: Int) {
        try {
            val g = ToneGenerator(AudioManager.STREAM_MUSIC, 60)
            g.startTone(tone, 180)
            main.postDelayed({ try { g.release() } catch (e: Throwable) {} }, 400)
        } catch (e: Throwable) {}
    }
}

/**
 * SdpObserver: the voice engine (C++) calls these; an error thrown back into it would close the app,
 * so each call is guarded and failures become "this step failed".
 */
open class SdpAdapter : SdpObserver {
    open fun created(d: SessionDescription) {}
    open fun set() {}
    open fun failed(e: String) {}

    final override fun onCreateSuccess(d: SessionDescription) = guard { created(d) }
    final override fun onSetSuccess() = guard { set() }
    final override fun onCreateFailure(e: String) = guard { failed(e) }
    final override fun onSetFailure(e: String) = guard { failed(e) }

    private inline fun guard(f: () -> Unit) {
        try {
            f()
        } catch (t: Throwable) {
            Watch.caught(t, "v17_RoomCore.kt:sdp")
            try { failed(t.javaClass.simpleName) } catch (x: Throwable) {}
        }
    }
}
