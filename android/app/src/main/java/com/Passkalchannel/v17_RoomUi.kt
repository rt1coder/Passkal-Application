// v17: channel rooms, the screens. The strip in the channel ("Room channel"), opening a room (open /
// with a password), the password sheet, the room itself (10 mics, listeners, hands, reactions, ready
// phrases, host tools) and the foreground service that keeps the voice going with the screen off.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/* ======================================================================================
 * The foreground service: Android keeps the voice alive while the screen is off
 * ====================================================================================== */

object RoomService {
    private var ok: Boolean? = null

    /** Declared in the manifest, with its permissions? (else: no service, the room works while the app is open) */
    private fun declared(ctx: Context): Boolean {
        ok?.let { return it }
        val v = try {
            ctx.packageManager.getServiceInfo(android.content.ComponentName(ctx, V17RoomService::class.java), 0)
            val perms = ctx.packageManager.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions?.toSet() ?: emptySet()
            "android.permission.FOREGROUND_SERVICE" in perms &&
                (Build.VERSION.SDK_INT < 34 || "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" in perms)
        } catch (e: Throwable) {
            false
        }
        ok = v
        return v
    }

    fun start(ctx: Context, mic: Boolean) {
        if (!declared(ctx)) return
        try {
            // A plain start while the app is on screen; the service then shows its notification.
            // (A "foreground start" that fails to show it would make Android close the app.)
            ctx.startService(Intent(ctx, V17RoomService::class.java).putExtra("mic", mic))
        } catch (e: Throwable) {
            // Not declared yet (or not allowed now): the room still works while the app is open.
            Watch.caught(e, "v17_RoomUi.kt:service")
        }
    }

    fun stop(ctx: Context) {
        try { ctx.stopService(Intent(ctx, V17RoomService::class.java)) } catch (e: Throwable) {}
    }
}

class V17RoomService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        var mic = intent?.getBooleanExtra("mic", false) == true && RoomEngine.micAllowed()
        if (mic && Build.VERSION.SDK_INT >= 34) {
            val perms = try { packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions?.toSet() } catch (e: Throwable) { null }
            if (perms == null || "android.permission.FOREGROUND_SERVICE_MICROPHONE" !in perms) mic = false
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("rooms", Tx6.roomButton, NotificationManager.IMPORTANCE_LOW))
        val open = Intent(this, V3ChannelActivity::class.java).putExtra("id", RoomEngine.ch).putExtra("room", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(this, 17, open, PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0))
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "rooms") else Notification.Builder(this)
        val n = b.setContentTitle(Tx6.roomNotify).setContentText(RoomEngine.chTitle)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).setOngoing(true).setContentIntent(pi).build()
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or (if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
                startForeground(1717, n, type)
            } else startForeground(1717, n)
        } catch (e: Throwable) {
            // Not allowed now: keep going without the notification (the room works while the app is open).
            Watch.caught(e, "v17_RoomUi.kt:fg")
            try {
                if (mic && Build.VERSION.SDK_INT >= 30) startForeground(1717, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } catch (x: Throwable) {}
        }
        if (!RoomEngine.active) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // The notification goes with the service (nothing "in a call" is left behind).
        try {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 24) stopForeground(Service.STOP_FOREGROUND_REMOVE) else stopForeground(true)
        } catch (e: Throwable) {}
        super.onDestroy()
    }

    /** Swiped away from recent apps: you leave (the host's room ends). */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (RoomEngine.isHost) RoomEngine.end() else RoomEngine.leave()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }
}

/* ======================================================================================
 * The room's look: frosted glass, soft lights, waves (all drawn here, no images)
 * ====================================================================================== */

/** Frosted glass: a see-through fill with a hairline edge (works on light and dark). */
fun roomGlass(ctx: Context, s: Mg, radiusDp: Float, strong: Boolean = false): GradientDrawable = GradientDrawable().apply {
    cornerRadius = ctx.dpf(radiusDp)
    setColor(if (s.dark) alpha(Color.WHITE, if (strong) 0.10f else 0.06f) else alpha(Color.WHITE, if (strong) 0.78f else 0.55f))
    setStroke(ctx.dp(1), if (s.dark) alpha(Color.WHITE, 0.12f) else alpha(s.onSurface, 0.08f))
}

/** A second colour that goes with [c] (its hue turned a little), for the room's lights. */
fun roomHue(c: Int, turn: Float): Int {
    val hsv = FloatArray(3)
    Color.colorToHSV(c, hsv)
    hsv[0] = (hsv[0] + turn + 360f) % 360f
    hsv[1] = maxOf(hsv[1], 0.45f)
    hsv[2] = maxOf(hsv[2], 0.75f)
    return Color.HSVToColor(hsv)
}

/** Three small bars that bounce while a room is live (the strip in the channel). */
class RoomEq(ctx: Context, color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private var t = 0f
    private var anim: ValueAnimator? = null
    var on = false
        set(v) {
            if (field == v) return
            field = v
            if (v) start() else stop()
        }

    private fun start() {
        if (anim != null || !isAttachedToWindow || !on) return
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun stop() {
        anim?.cancel()
        anim = null
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val bw = w / 5f
        val f = intArrayOf(2, 3, 2)
        val ph = floatArrayOf(0f, 1.3f, 2.6f)
        for (i in 0 until 3) {
            val k = if (on && anim != null) 0.3f + 0.7f * (0.5f + 0.5f * sin(2.0 * PI * t * f[i] + ph[i]).toFloat()) else 0.4f
            val bh = h * k
            val x = bw * (i * 2)
            c.drawRoundRect(x, (h - bh) / 2f, x + bw, (h + bh) / 2f, bw / 2f, bw / 2f, p)
        }
    }
}

/** The room's background: two soft lights that drift slowly and glow brighter while people talk. */
class RoomGlow(ctx: Context, private val c1: Int, private val c2: Int, private val dark: Boolean) : View(ctx) {
    private val p1 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val p2 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val m = Matrix()
    private var t = 0f
    private var boost = 0f
    private var target = 0f
    private var running = false
    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            t = (t + 0.033f / 18f) % 1f
            boost += (target - boost) * 0.08f
            invalidate()
            // 30 frames a second is plenty for a slow drift (and easy on the battery).
            postDelayed(this, 33)
        }
    }

    fun level(v: Float) {
        target = minOf(1f, v * 2.5f)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w <= 0) return
        val r = w * 0.8f
        p1.shader = RadialGradient(0f, 0f, r, intArrayOf(c1, alpha(c1, 0f)), null, Shader.TileMode.CLAMP)
        p2.shader = RadialGradient(0f, 0f, r * 0.85f, intArrayOf(c2, alpha(c2, 0f)), null, Shader.TileMode.CLAMP)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        removeCallbacks(tick)
        post(tick)
    }

    override fun onDetachedFromWindow() {
        running = false
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || p1.shader == null) return
        val a = (t * 2.0 * PI).toFloat()
        val base = if (dark) 0.30f else 0.22f
        blob(c, p1, w * (0.22f + 0.14f * cos(a)), h * (0.14f + 0.06f * sin(a)), w * 0.8f, base + 0.18f * boost)
        blob(c, p2, w * (0.82f + 0.10f * sin(a + 1.7f)), h * (0.40f + 0.08f * cos(a + 0.6f)), w * 0.68f, base * 0.8f + 0.16f * boost)
    }

    private fun blob(c: Canvas, p: Paint, x: Float, y: Float, r: Float, k: Float) {
        m.reset()
        m.setTranslate(x, y)
        p.shader?.setLocalMatrix(m)
        p.alpha = (255 * k.coerceIn(0f, 1f)).toInt()
        c.drawCircle(x, y, r, p)
    }
}

/** Soft waves around the big mic button while your own voice goes out. */
class RoomHalo(ctx: Context, private val color: Int) : View(ctx) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var level = 0f
    private var target = 0f
    private var phase = 0f
    private var last = 0L
    private var anim: ValueAnimator? = null
    var inner = 0f

    fun level(v: Float) {
        target = if (v > 0.03f) minOf(1f, v * 3f) else 0f
        if (target > 0f) run()
    }

    private fun run() {
        if (anim != null) return
        last = System.nanoTime()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { step() }
            start()
        }
    }

    private fun step() {
        val now = System.nanoTime()
        val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f)
        last = now
        level += (target - level) * if (target > level) 0.45f else 0.08f
        phase = (phase + dt * 0.8f) % 1f
        if (target == 0f && level < 0.01f) {
            level = 0f
            anim?.cancel()
            anim = null
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        if (level <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val span = minOf(width, height) / 2f - inner
        glow.color = alpha(color, 0.20f * level)
        c.drawCircle(cx, cy, inner + span * 0.4f * level, glow)
        ring.strokeWidth = context.dpf(2f)
        for (k in 0 until 3) {
            val ph = (phase + k / 3f) % 1f
            ring.color = alpha(color, (1f - ph) * 0.65f * level)
            c.drawCircle(cx, cy, inner + span * ph, ring)
        }
    }
}

/* ======================================================================================
 * Pictures of people in the room (their profile photo, downloaded once)
 * ====================================================================================== */

object RoomPics {
    private val waiting = HashMap<String, ArrayList<(String?) -> Unit>>()

    /** The photo for [key]: from the phone if it's there, else downloaded once for everyone asking. Main thread. */
    fun get(ctx: Context, key: String, done: (String?) -> Unit) {
        if (key.isEmpty()) return done(null)
        val f = MediaFiles.target(ctx, key, "avatar", "")
        if (f.exists() && f.length() > 0) return done(f.absolutePath)
        waiting[key]?.let { it.add(done); return }
        waiting[key] = arrayListOf(done)
        Transfer.download(ctx, key, f, 0, {}) { ok ->
            val list = waiting.remove(key) ?: return@download
            val path = if (ok && f.exists() && f.length() > 0) f.absolutePath else null
            list.forEach { cb -> try { cb(path) } catch (e: Throwable) { Watch.caught(e, "v17_RoomUi.kt:pic") } }
        }
    }

    fun into(ctx: Context, key: String, view: AvatarView) = get(ctx, key) { p -> if (p != null) view.setPhoto(p) }
}

object RoomText {
    fun phrases(): List<String> = listOf(Tx6.roomP0, Tx6.roomP1, Tx6.roomP2, Tx6.roomP3, Tx6.roomP4, Tx6.roomP5)
    val EMOJI = listOf("❤️", "😂", "👏", "🔥", "😮", "😢", "👍", "🎉", "😍", "🙏", "💯", "🤣")

    fun dur(sec: Long): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun error(code: String?, data: JSONObject?): String = when (code) {
        "wrong_pass" -> String.format(Locale.US, Tx6.roomWrongPass, data?.optInt("left") ?: 0)
        "pass_blocked" -> String.format(Locale.US, Tx6.roomPassBlocked, timeOf(data?.optLong("until") ?: 0L))
        "room_kicked" -> String.format(Locale.US, Tx6.roomKickedUntil, timeOf(data?.optLong("until") ?: 0L))
        "in_call" -> Tx48.callBusyText
        "recording" -> Tx48.recBusyText
        "room_full" -> Tx6.roomFull
        "rooms_off" -> Tx6.roomOff
        "rooms_quota" -> Tx6.roomQuota
        "no_room" -> Tx6.roomNone
        "room_live" -> Tx6.roomNone
        "seats_full" -> Tx6.roomSeatsFull
        "muted_by_host" -> Tx6.roomYouMuted
        "voice_failed" -> Tx6.roomVoiceFailed
        "replaced" -> Tx6.roomReplaced
        "slow_down" -> Tx6.roomSlow
        else -> Cloud.message(code ?: "network")
    }

    private fun timeOf(ms: Long): String {
        val ctx = PkSpanCtx.app
        return if (ctx != null) android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(ms))
        else java.text.SimpleDateFormat("HH:mm", Locale.US).format(java.util.Date(ms))
    }
}

/* ======================================================================================
 * The strip in the channel: "Room channel" (+ live, + how many)
 * ====================================================================================== */

class RoomBar(private val act: V3Activity, private val ch: Channel) : FrameLayout(act) {
    private val s = act.s
    /** A call is on here: pure blue (the same in light and dark). */
    private val callBlue = 0xFF1E6FFF.toInt()
    private val eq = RoomEq(act, callBlue)
    private val glyph = SvgIcon(act, Icons20.CALL, s.onSurfaceVariant)
    private val ring = PulseRing(act, callBlue)
    private val disc = FrameLayout(act)
    private val badge = act.text("", Ty.labelSmall, Color.WHITE, 1).apply { gravity = Gravity.CENTER; setPadding(act.dp(4), 0, act.dp(4), 0) }
    private val label = act.text(Tx6.roomButton, Ty.labelLarge, s.onSurface, 1)
    private val sub = act.text("", Ty.labelMedium, s.onSurfaceVariant, 1)
    private val main = Handler(Looper.getMainLooper())
    private var enabled = false
    private var live = false
    private var host = false
    private var liveType = "open"
    private var busy = false
    private val soon = Runnable { refresh() }
    private val onEvent: (String, JSONObject) -> Unit = { ev, m ->
        when (ev) {
            // The room ended: no "live" left on the strip (the server is asked again right after).
            "ended" -> {
                if (m.optString("reason") != "lost") live = false
                draw()
                refreshSoon()
            }
            "kicked", "gone" -> {
                draw()
                refreshSoon()
            }
            "snap" -> {
                if (RoomEngine.ch == ch.id) live = true
                draw()
            }
            "people", "state" -> draw()
        }
    }

    init {
        visibility = View.GONE
        addView(ring, flp(act.dp(48), act.dp(48), Gravity.CENTER))
        disc.background = ripple(s.onSurface, null, oval(Color.WHITE))
        disc.isClickable = true
        disc.setOnClickListener { tap() }
        disc.addView(glyph, flp(act.dp(22), act.dp(22), Gravity.CENTER))
        disc.addView(eq, flp(act.dp(16), act.dp(15), Gravity.CENTER))
        addView(disc, flp(act.dp(40), act.dp(40), Gravity.CENTER))
        badge.background = rounded(callBlue, act.dpf(8f))
        badge.minWidth = act.dp(16)
        badge.visibility = View.GONE
        addView(badge, flp(WRAP, act.dp(16), Gravity.TOP or Gravity.END).apply { topMargin = act.dp(2); marginEnd = act.dp(1) })
        RoomEngine.listen(onEvent)
        // The list already asked: the button is drawn from that copy, the real answer follows.
        RoomWarm.get(ch.id)?.let { w ->
            enabled = w.enabled
            live = w.live
            host = w.host
            liveType = w.type
            draw(w.count)
        }
    }

    private fun refreshSoon() {
        main.removeCallbacks(soon)
        main.postDelayed(soon, 700)
    }

    /** Ask the server (channel opened, every minute while it's open, and right after a room ends). */
    fun refresh() {
        if (!ch.cloud || !Backend.REMOTE) return
        Api.call(act, "POST", "/v1/rooms/status", JSONObject().put("channel", ch.id)) { r ->
            val d = r.data ?: return@call
            if (!r.ok) return@call
            RoomWarm.put(ch.id, d)
            enabled = d.optBoolean("enabled")
            live = d.optBoolean("live")
            host = d.optBoolean("host")
            liveType = d.optString("type", "open")
            if (!enabled && RoomEngine.active && RoomEngine.ch == ch.id) RoomEngine.leave()
            // Someone is talking here: the voice engine loads now, so joining is quick.
            if (enabled && live) {
                RoomEngine.prewarm(act)
                RoomEngine.preTicket(act, ch, liveType)
            }
            draw(d.optInt("count"))
        }
    }

    private val loop = object : Runnable {
        override fun run() {
            refresh()
            main.postDelayed(this, 60_000)
        }
    }

    /** v35: second by second while the channel is open: a call that ends (or starts) shows at once. */
    private val pulse = object : Runnable {
        override fun run() {
            if (!ch.cloud || !Backend.REMOTE || !enabled) return run { main.postDelayed(this, 4000) }
            Api.call(act, "POST", "/v1/rooms/live", JSONObject().put("channel", ch.id)) { r ->
                val d = r.data
                if (r.ok && d != null) {
                    val was = live
                    live = d.optBoolean("live")
                    liveType = d.optString("type", liveType)
                    if (was != live || live) draw(d.optInt("count", -1))
                    if (live && !was) {
                        RoomEngine.prewarm(act)
                        RoomEngine.preTicket(act, ch, liveType)
                    }
                }
            }
            main.postDelayed(this, if (live) 3000 else 5000)
        }
    }

    fun resume() {
        main.removeCallbacks(loop)
        main.post(loop)
        main.removeCallbacks(pulse)
        main.postDelayed(pulse, 3000)
        // v35: the server says the moment a call starts or ends (live line): asked again right away.
        Pulse.listen(roomHeard)
    }

    private val roomHeard: (Long, String) -> Unit = { chId, k ->
        if (k == "room" && chId == ch.id) {
            main.removeCallbacks(pulse)
            main.post(pulse)
        }
    }

    fun pause() {
        main.removeCallbacks(loop)
        main.removeCallbacks(pulse)
        main.removeCallbacks(soon)
        eq.on = false
    }

    private fun draw(serverCount: Int = -1) {
        val inHere = RoomEngine.active && RoomEngine.ch == ch.id
        // Always there for the channel's owner (and for everyone while a call is on), whether calls are
        // switched on or off; with calls off a tap simply does nothing.
        val show = ch.cloud && (host || ch.can("live") || live || inHere)
        val was = visibility == View.VISIBLE
        visibility = if (show) View.VISIBLE else View.GONE
        if (show && !was) {
            alpha = 0f
            scaleX = 0.6f
            scaleY = 0.6f
            animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
        }
        val on = live || inHere
        eq.on = on && show
        eq.visibility = if (on) View.VISIBLE else View.GONE
        glyph.visibility = if (on) View.GONE else View.VISIBLE
        glyph.color = s.onSurfaceVariant
        ring.on = on && show
        disc.background = ripple(s.onSurface, if (on) oval(alpha(callBlue, 0.14f)) else null, oval(Color.WHITE))
        val n = if (inHere) RoomEngine.count else serverCount
        badge.visibility = if (on && n > 0) View.VISIBLE else View.GONE
        badge.text = if (n > 99) "99+" else n.toString()
        sub.setTextColor(if (on) callBlue else s.onSurfaceVariant)
        sub.text = when {
            inHere -> String.format(Locale.US, Tx6.roomPeople, n) + " · " + Tx6.roomInside
            live && n >= 0 && liveType == "pass" -> SvgText.with(sub, Icons20.LOCK, Tx6.roomLive + " · " + String.format(Locale.US, Tx6.roomPeople, n), after = true)
            live && n >= 0 -> Tx6.roomLive + " · " + String.format(Locale.US, Tx6.roomPeople, n)
            live -> Tx6.roomLive
            else -> Tx6.roomTapToStart
        }
    }

    fun tap() {
        if (busy) return
        val inHere = RoomEngine.active && RoomEngine.ch == ch.id
        if (inHere) return RoomSheet(act, ch).show()
        if (!enabled) return
        if (CallGuard.blocked(act, ch.id)) return
        RoomEngine.prewarm(act)
        if (live) {
            if (liveType == "pass" && !host) return RoomPassSheet(act, ch) { RoomSheet(act, ch).show() }.show()
            // The room opens at once ("connecting…"); the server answers meanwhile.
            busy = true
            val sheet = RoomSheet(act, ch)
            sheet.show()
            RoomEngine.join(act, ch, null) { err, data ->
                busy = false
                if (err != null) {
                    sheet.close()
                    if (err == "wrong_pass") return@join RoomPassSheet(act, ch) { RoomSheet(act, ch).show() }.show()
                    if (err == "no_room") {
                        // The call just ended: the strip says so at once, no red error.
                        live = false
                        draw()
                        refreshSoon()
                        return@join act.note(Tx35.roomEnded)
                    }
                    draw()
                    refreshSoon()
                    return@join act.errorNote(RoomText.error(err, data))
                }
            }
            return
        }
        if (host) RoomCreateSheet(act, ch) { RoomSheet(act, ch).show() }.show()
    }

    fun openIfInRoom() {
        if (RoomEngine.active && RoomEngine.ch == ch.id) RoomSheet(act, ch).show()
    }
}

/* ======================================================================================
 * Opening a room (owner): one button in two parts, a normal call or a private call with a password
 * ====================================================================================== */

class RoomCreateSheet(private val a: V3Activity, private val ch: Channel, private val opened: () -> Unit) : MgSheet(a, 1f) {
    private var pass = false
    private var asChannel = false

    init {
        RoomEngine.prewarm(a)
        val col = a.column().apply { setPadding(a.dp(20), 0, a.dp(20), a.dp(20)) }
        col.addView(a.text(Tx6.roomButton, Ty.titleLarge, s.onSurface, 1))
        col.addView(a.text(ch.title, Ty.bodyMedium, s.onSurfaceVariant, 1), lp(WRAP, WRAP).apply { bottomMargin = a.dp(14) })
        val titleIn = field(Tx6.roomTitleHint, InputType.TYPE_CLASS_TEXT, 60)
        col.addView(titleIn, lp(MATCH, a.dp(52)))
        col.addView(a.text(Tx48.callAsTitle, Ty.titleSmall, s.onSurface, 1), lp(MATCH, WRAP).apply { topMargin = a.dp(16) })
        val chCard = idCard(Tx48.callAsChannel, ch.title, ch.photoPath, ch.photoKey)
        val meCard = idCard(Tx48.callAsMe, Session.displayName(a), ProfileStore.photo(a), ProfileStore.photoKey(a))
        val idRow = a.row()
        idRow.addView(chCard, lp(0, WRAP, 1f))
        idRow.addView(meCard, lp(0, WRAP, 1f).apply { marginStart = a.dp(8) })
        col.addView(idRow, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        fun pickId(c: Boolean) {
            asChannel = c
            markId(chCard, c)
            markId(meCard, !c)
        }
        chCard.setOnClickListener { pickId(true) }
        meCard.setOnClickListener { pickId(false) }
        pickId(false)
        // One button, two parts: a normal call, or a private call with a password.
        val seg = a.row().apply {
            background = rounded(s.surfaceContainerHigh, a.dpf(24f))
            setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4))
        }
        val openPart = part(Icons20.CALL, Tx6.roomOpenType, Tx6.roomOpenShort)
        val passPart = part(Icons20.LOCK, Tx6.roomPassType, Tx6.roomPassShort)
        // v37: each half grows to fit its title and line (nothing cut on small or large text).
        seg.addView(openPart, lp(0, WRAP, 1f))
        seg.addView(passPart, lp(0, WRAP, 1f).apply { marginStart = a.dp(4) })
        col.addView(seg, lp(MATCH, WRAP).apply { topMargin = a.dp(14) })
        val about = a.text("", Ty.bodyMedium, s.onSurfaceVariant, 2).apply { gravity = Gravity.CENTER }
        col.addView(about, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        // The password: tidy boxes (digits 1-9), shown or hidden.
        val passBox = a.column().apply { visibility = View.GONE }
        val passHead = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        passHead.addView(a.text(Tx6.roomPassLabel, Ty.titleSmall, s.onSurface, 1), lp(0, WRAP, 1f))
        val boxes = PinBoxes(a, s)
        val eyeText = a.text(Tx6.roomShow, Ty.labelLarge, s.primary, 1)
        val eye = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(10), a.dp(6), a.dp(10), a.dp(6))
            background = ripple(s.primary, null, rounded(Color.WHITE, a.dpf(14f)))
            isClickable = true
            addView(SvgIcon(a, Icons20.EYE, s.primary), lp(a.dp(18), a.dp(18)))
            addView(eyeText, lp(WRAP, WRAP).apply { marginStart = a.dp(6) })
            setOnClickListener {
                boxes.reveal = !boxes.reveal
                eyeText.text = if (boxes.reveal) Tx6.roomHide else Tx6.roomShow
            }
        }
        passHead.addView(eye)
        passBox.addView(passHead, lp(MATCH, WRAP).apply { topMargin = a.dp(14) })
        passBox.addView(boxes, lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
        passBox.addView(a.text(Tx6.roomPassRule, Ty.labelMedium, s.onSurfaceVariant, 1).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        col.addView(passBox, lp(MATCH, WRAP))
        val err = a.text("", Ty.bodyMedium, s.error, 3).apply { gravity = Gravity.CENTER }
        col.addView(err, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        lateinit var go: PrimaryButton
        fun pick(p: Boolean) {
            pass = p
            mark(openPart, !p)
            mark(passPart, p)
            about.text = if (p) Tx6.roomPassSub else Tx6.roomOpenSub
            err.text = ""
            if (p && passBox.visibility != View.VISIBLE) {
                passBox.visibility = View.VISIBLE
                passBox.alpha = 0f
                passBox.translationY = a.dpf(-8f)
                passBox.animate().alpha(1f).translationY(0f).setDuration(200).start()
                boxes.post { boxes.focus() }
            } else if (!p) {
                passBox.visibility = View.GONE
                a.hideKeyboard()
            }
            go.setLabel(if (p) Tx6.roomStartPrivate else Tx6.roomStart)
        }
        go = PrimaryButton(a, s, Tx6.roomStart) {
            val body = JSONObject().put("type", if (pass) "pass" else "open").put("title", titleIn.text.toString().trim())
                .put("as", if (asChannel) "channel" else "me")
            if (pass) {
                val p = boxes.text
                if (!Regex("^[1-9]{4,8}$").matches(p)) {
                    err.text = Tx6.roomPassRule
                    boxes.shake()
                    return@PrimaryButton
                }
                // How many may join isn't asked any more: the server's own limit for private calls applies.
                body.put("pass", p).put("cap", 49)
            }
            if (CallGuard.blocked(a, ch.id)) return@PrimaryButton
            go.isEnabled = false
            a.withPermission(android.Manifest.permission.RECORD_AUDIO) { _ ->
                RoomEngine.create(a, ch, body) { e, d ->
                    go.isEnabled = true
                    if (e == "room_live") {
                        close()
                        RoomEngine.join(a, ch, null) { e2, d2 -> if (e2 == null) opened() else a.errorNote(RoomText.error(e2, d2)) }
                        return@create
                    }
                    if (e != null) { err.text = RoomText.error(e, d); return@create }
                    a.hideKeyboard()
                    close()
                    opened()
                }
            }
        }
        openPart.setOnClickListener { pick(false) }
        passPart.setOnClickListener { pick(true) }
        col.addView(go, lp(MATCH, a.dp(52)).apply { topMargin = a.dp(14) })
        // v42: the whole screen, scrolling (the keyboard or a big font never cuts it).
        content.addView(android.widget.ScrollView(a).apply { isFillViewport = true; addView(col, android.widget.FrameLayout.LayoutParams(MATCH, WRAP)) }, flp(MATCH, MATCH))
        pick(false)
    }

    private fun part(icon: String, title: String, sub: String) = a.column().apply {
        gravity = Gravity.CENTER
        isClickable = true
        setPadding(a.dp(8), a.dp(10), a.dp(8), a.dp(10))
        minimumHeight = a.dp(76)
        addView(SvgIcon(a, icon, s.onSurfaceVariant), lp(a.dp(22), a.dp(22)))
        addView(a.text(title, Ty.labelLarge, s.onSurface, 1).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(4) })
        addView(a.text(sub, Ty.labelSmall, s.onSurfaceVariant, 2).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(2) })
    }

    private fun idCard(label: String, name: String, path: String?, key: String): LinearLayout = a.column().apply {
        gravity = Gravity.CENTER
        isClickable = true
        setPadding(a.dp(8), a.dp(12), a.dp(8), a.dp(12))
        val pic = AvatarView(a, name.ifEmpty { "?" }, 44, path)
        addView(pic, lp(a.dp(44), a.dp(44)))
        if (key.isNotEmpty()) RoomPics.into(a, key, pic)
        addView(a.text(label, Ty.labelSmall, s.onSurfaceVariant, 1).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(6) })
        addView(a.text(name, Ty.labelLarge, s.onSurface, 1).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(2) })
    }

    private fun markId(v: LinearLayout, on: Boolean) {
        v.background = if (on) rounded(alpha(s.accent, 0.18f), a.dpf(20f)) else ripple(s.onSurface, rounded(s.surfaceContainerHigh, a.dpf(20f)), rounded(Color.WHITE, a.dpf(20f)))
        (v.getChildAt(2) as? TextView)?.setTextColor(if (on) s.accent else s.onSurface)
    }

    private fun mark(v: LinearLayout, on: Boolean) {
        v.background = if (on) rounded(alpha(s.accent, 0.18f), a.dpf(20f)) else ripple(s.onSurface, null, rounded(Color.WHITE, a.dpf(20f)))
        (v.getChildAt(0) as? SvgIcon)?.color = if (on) s.accent else s.onSurfaceVariant
        (v.getChildAt(1) as? TextView)?.setTextColor(if (on) s.accent else s.onSurface)
        v.animate().scaleX(if (on) 1f else 0.97f).scaleY(if (on) 1f else 0.97f).setDuration(160).start()
    }

    private fun field(hint: String, type: Int, max: Int) = EditText(a).apply {
        this.hint = hint
        inputType = type
        style(Ty.bodyLarge, s.onSurface)
        setHintTextColor(s.onSurfaceVariant)
        background = rounded(s.surfaceContainerHigh, a.dpf(16f))
        setPadding(a.dp(16), 0, a.dp(16), 0)
        filters = arrayOf(InputFilter.LengthFilter(max))
        isSingleLine = true
    }
}

/** A tidy password entry: up to 8 boxes that fill with dots (or digits when shown); digits 1 to 9 only. */
class PinBoxes(private val a: V3Activity, private val s: Mg, private val maxLen: Int = 8, private val minLen: Int = 4) : FrameLayout(a) {
    private val input = EditText(a).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        filters = arrayOf(InputFilter.LengthFilter(maxLen), InputFilter { src, st, en, _, _, _ -> src.subSequence(st, en).filter { it in '1'..'9' } })
        background = null
        isCursorVisible = false
        alpha = 0f
        if (Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }
    private val cells = ArrayList<TextView>()
    var reveal = false
        set(v) { field = v; draw() }
    val text: String get() = input.text.toString()

    init {
        addView(input, FrameLayout.LayoutParams(1, 1))
        val row = a.row().apply {
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        for (i in 0 until maxLen) {
            val c = a.text("", Ty.titleLarge, s.onSurface, 1).apply { gravity = Gravity.CENTER }
            cells.add(c)
            row.addView(c, lp(0, a.dp(50), 1f).apply { if (i > 0) marginStart = a.dp(5) })
        }
        addView(row, FrameLayout.LayoutParams(MATCH, WRAP))
        isClickable = true
        setOnClickListener { focus() }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(x: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(x: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) { draw() }
        })
        input.setOnFocusChangeListener { _, _ -> draw() }
        draw()
    }

    fun focus() {
        input.requestFocus()
        (a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.showSoftInput(input, 0)
    }

    fun clear() = input.setText("")

    fun shake() {
        animate().translationX(a.dpf(10f)).setDuration(50).withEndAction {
            animate().translationX(-a.dpf(8f)).setDuration(60).withEndAction {
                animate().translationX(a.dpf(4f)).setDuration(60).withEndAction { animate().translationX(0f).setDuration(60).start() }.start()
            }.start()
        }.start()
    }

    private fun draw() {
        val t = text
        val focused = input.hasFocus()
        cells.forEachIndexed { i, c ->
            val filled = i < t.length
            c.text = if (filled) (if (reveal) t[i].toString() else "●") else ""
            c.setTextColor(s.onSurface)
            val here = focused && i == t.length.coerceAtMost(maxLen - 1) && t.length < maxLen
            c.background = when {
                here -> stroke(a.dpf(14f), a.dp(2), s.accent, s.surfaceContainerHigh)
                filled -> rounded(alpha(s.accent, 0.14f), a.dpf(14f))
                // v37: the optional boxes (after the 4 needed) are the same full box, only lighter (no thin outline
                // that looked cut off).
                i >= minLen -> rounded(alpha(s.surfaceContainerHigh, 0.55f), a.dpf(14f))
                else -> rounded(s.surfaceContainerHigh, a.dpf(14f))
            }
        }
    }
}

/* ======================================================================================
 * The password, before joining (simple; not the app lock's screen)
 * ====================================================================================== */

class RoomPassSheet(private val a: V3Activity, private val ch: Channel, private val joined: () -> Unit) : MgSheet(a, 1f) {
    init {
        RoomEngine.prewarm(a)
        val col = a.column().apply {
            gravity = Gravity.CENTER
            setPadding(a.dp(20), 0, a.dp(20), a.dp(20))
        }
        val badge = FrameLayout(a).apply { background = rounded(alpha(s.accent, 0.16f), a.dpf(17f)) }
        badge.addView(SvgIcon(a, Icons20.LOCK, s.accent), flp(a.dp(26), a.dp(26), Gravity.CENTER))
        col.addView(badge, lp(a.dp(56), a.dp(56)))
        col.addView(a.text(Tx6.roomPassTitle, Ty.titleLarge, s.onSurface, 2).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
        col.addView(a.text(Tx6.roomPassBody, Ty.bodyMedium, s.onSurfaceVariant, 3).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(4); bottomMargin = a.dp(16) })
        val boxes = PinBoxes(a, s)
        col.addView(boxes, lp(MATCH, WRAP))
        val err = a.text("", Ty.bodyMedium, s.error, 3).apply { gravity = Gravity.CENTER }
        col.addView(err, lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
        lateinit var go: PrimaryButton
        go = PrimaryButton(a, s, Tx6.roomJoin) {
            val p = boxes.text
            if (p.length < 4) { err.text = Tx6.roomPassRule; boxes.shake(); return@PrimaryButton }
            go.isEnabled = false
            RoomEngine.join(a, ch, p) { e, d ->
                go.isEnabled = true
                if (e != null) {
                    boxes.clear()
                    boxes.shake()
                    err.text = RoomText.error(e, d)
                    return@join
                }
                a.hideKeyboard()
                close()
                joined()
            }
        }
        col.addView(go, lp(MATCH, a.dp(52)).apply { topMargin = a.dp(14) })
        // v42: the whole screen, scrolling (the keyboard or a big font never cuts it).
        content.addView(android.widget.ScrollView(a).apply { isFillViewport = true; addView(col, android.widget.FrameLayout.LayoutParams(MATCH, WRAP)) }, flp(MATCH, MATCH))
        boxes.post { boxes.focus() }
    }
}

/* ======================================================================================
 * A person or a mic in the room
 * ====================================================================================== */

/**
 * Empty mic: frosted glass with a mic (or a lock) — the number sits under it.
 * Taken: the photo, sharp and in full colour inside a circle (or bright initials), a crown for the
 * host, a small badge (mic off / muted by the host / hand up / reconnecting), waves while they talk,
 * a pop when someone sits down, and the reaction emoji for a second.
 */
class RoomFace(private val a: V3Activity, sizeDp: Int) : FrameLayout(a) {
    companion object {
        const val NONE = 0
        const val MIC_OFF = 1
        const val MUTED = 2
        const val HAND = 3
        const val AWAY = 4
    }

    private val s = a.s
    private val d = a.resources.displayMetrics.density
    private val size = a.dp(sizeDp)
    private val radius = size / 2f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val initials = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Ty.face(700)
        color = Color.WHITE
        textSize = size * 0.36f
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val handSrc = SvgPath.parse(Icons20.HAND)
    private val handM = android.graphics.Matrix()
    private val handOut = android.graphics.Path()
    private val path = Path()
    private val blobPath = Path()
    private val pts = FloatArray(18)
    private val m = Matrix()
    private val sm = Matrix()
    // The reaction fills the whole circle (sharp, nothing dimmed behind it); Passkal's own emojis move.
    private val emoji = FrameLayout(a).apply { visibility = View.GONE }
    private var music = false
    private var spin = 0f
    private var bmp: android.graphics.Bitmap? = null
    private var photoKey = ""
    private var name = ""
    private var faceKey = ""
    private var glossKey = -1
    private var vacant = true
    private var locked = false
    private var host = false
    private var badge = NONE
    private var reacting = false
    private var level = 0f
    private var target = 0f
    private var phase = 0f
    private var pop = 1f
    private var shimmer = -1f
    private var last = 0L
    private var anim: ValueAnimator? = null
    /** Pop when someone sits down (off for the first drawing, so opening the room is calm). */
    var popOnArrive = false
    var uid: String? = null
        private set

    init {
        setWillNotDraw(false)
        addView(emoji, flp(size, size, Gravity.CENTER))
    }

    /** Someone is here. */
    fun bind(uid: String?, name: String, photo: String, badge: Int = NONE, host: Boolean = false, music: Boolean = false) {
        if (uid == null) return empty(false)
        if (music != this.music) {
            this.music = music
            if (music) run()
        }
        val arrived = this.uid != uid
        val wasEmpty = vacant
        this.uid = uid
        this.name = name.ifEmpty { "?" }
        vacant = false
        locked = false
        this.host = host
        this.badge = badge
        if (arrived || photo != photoKey) loadPhoto(photo)
        if (arrived && wasEmpty && popOnArrive) popIn()
        invalidate()
    }

    /** No one here: glass (with a lock when the host closed this mic). */
    fun empty(locked: Boolean) {
        val wasTaken = !vacant
        uid = null
        vacant = true
        this.locked = locked
        host = false
        badge = NONE
        music = false
        bmp = null
        photoPaint.shader = null
        photoKey = ""
        target = 0f
        if (wasTaken) {
            alpha = 0.3f
            animate().alpha(1f).setDuration(240).start()
        }
        invalidate()
    }

    /** A light sweeps over the glass while the room connects. */
    fun connecting(on: Boolean) {
        if (on) {
            if (shimmer < 0f) {
                shimmer = 0f
                run()
            }
        } else if (shimmer >= 0f) {
            shimmer = -1f
            invalidate()
        }
    }

    /** How loud this person is right now (0..1): waves go out while they talk. */
    fun level(v: Float) {
        target = if (!vacant && v > 0.03f) minOf(1f, v * 3f) else 0f
        if (target > 0f) run()
    }

    /** Their reaction replaces the face for a second. */
    fun react(e: String) {
        emoji.removeAllViews()
        if (PkStore.isId(e)) {
            emoji.addView(PkView(a, e, loop = true), flp(MATCH, MATCH))
        } else {
            emoji.addView(TextView(a).apply {
                text = e
                // Opaque: an emoji is drawn with the text colour's transparency (the default one made it dull).
                setTextColor(Color.BLACK)
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * 0.8f)
            }, flp(MATCH, MATCH, Gravity.CENTER))
        }
        emoji.alpha = 1f
        emoji.visibility = View.VISIBLE
        reacting = true
        invalidate()
        emoji.scaleX = 0.3f
        emoji.scaleY = 0.3f
        // v35: a moving Passkal emoji plays whole (not cut after 1.5 s), a little bigger than the circle, never clipped.
        val pk = PkStore.isId(e)
        clipChildren = false
        (parent as? android.view.ViewGroup)?.clipChildren = false
        emoji.animate().scaleX(if (pk) 1.25f else 1f).scaleY(if (pk) 1.25f else 1f).setDuration(280).setInterpolator(OvershootInterpolator(3f)).start()
        removeCallbacks(back)
        postDelayed(back, if (pk) 2800L else 1500L)
    }

    private val back = Runnable {
        emoji.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(160).withEndAction {
            emoji.visibility = View.GONE
            reacting = false
            invalidate()
        }.start()
    }

    private fun popIn() {
        scaleX = 0.6f
        scaleY = 0.6f
        animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(OvershootInterpolator(2.4f)).start()
        pop = 0f
        run()
    }

    private fun loadPhoto(key: String) {
        photoKey = key
        bmp = null
        photoPaint.shader = null
        if (key.isEmpty()) return
        val want = uid
        RoomPics.get(a, key) { p ->
            if (p == null || uid != want || photoKey != key) return@get
            val b = Images.load(p, size * 2) ?: return@get
            bmp = b
            photoPaint.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            invalidate()
        }
    }

    private fun run() {
        if (anim != null) return
        last = System.nanoTime()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { step() }
            start()
        }
    }

    private fun step() {
        val now = System.nanoTime()
        val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f)
        last = now
        level += (target - level) * if (target > level) 0.5f else 0.1f
        if (target == 0f && level < 0.01f) level = 0f
        phase = (phase + dt * 0.85f) % 1f
        if (pop < 1f) pop = minOf(1f, pop + dt / 0.7f)
        if (shimmer >= 0f) shimmer = (shimmer + dt / 1.5f) % 1f
        // Nothing moving: the animation stops (no work while the room is quiet).
        if (music) spin = (spin + dt * 120f) % 360f
        if (level == 0f && pop >= 1f && shimmer < 0f && !music) {
            anim?.cancel()
            anim = null
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        removeCallbacks(back)
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val cx = width / 2f
        val cy = height / 2f
        val r = radius
        if (vacant) return glass(c, cx, cy, r, true)
        if (reacting) return
        // Talking (v46): a soft living shape that swells with the voice, and one wave going out.
        if (level > 0f) {
            val k = minOf(1f, r / (27f * d))
            wobble(c, cx, cy, r + (2.5f + 3.5f * level) * d * k, (1.2f + 2.6f * level) * d * k, 0f, alpha(s.accent, 0.10f + 0.12f * level))
            wobble(c, cx, cy, r + (1f + 2f * level) * d * k, (0.8f + 1.8f * level) * d * k, 1.9f, alpha(s.accent, 0.16f + 0.18f * level))
            line.strokeWidth = 1.6f * d
            line.color = alpha(s.accent, (1f - phase) * 0.6f * level)
            c.drawCircle(cx, cy, r + 2f * d + phase * 8f * d * k, line)
        }
        // Just sat down: one ring bursts out.
        if (pop < 1f) {
            line.strokeWidth = 2.5f * d * (1f - pop)
            line.color = alpha(s.accent, (1f - pop) * 0.9f)
            c.drawCircle(cx, cy, r + pop * 12f * d, line)
        }
        // The face: the photo, or bright initials — never dimmed.
        val b = bmp
        if (b != null && photoPaint.shader != null) {
            val sc = maxOf(2 * r / b.width, 2 * r / b.height)
            m.reset()
            m.setScale(sc, sc)
            m.postTranslate(cx - b.width * sc / 2f, cy - b.height * sc / 2f)
            photoPaint.shader?.setLocalMatrix(m)
            c.drawCircle(cx, cy, r, photoPaint)
        } else {
            val key = name + "|" + height
            if (faceKey != key) {
                faceKey = key
                val col = Avatars.color(name)
                face.shader = LinearGradient(0f, cy - r, 0f, cy + r, blend8(col, Color.WHITE, 0.15f), blend8(col, Color.BLACK, 0.25f), Shader.TileMode.CLAMP)
            }
            c.drawCircle(cx, cy, r, face)
            val fm = initials.fontMetrics
            c.drawText(Avatars.initials(name), cx, cy - (fm.ascent + fm.descent) / 2f, initials)
        }
        // A clean edge (accent while talking).
        line.strokeWidth = (if (level > 0.05f) 2.5f else 1.5f) * d
        line.color = if (level > 0.05f) alpha(s.accent, 0.6f + 0.4f * level) else alpha(Color.WHITE, if (s.dark) 0.20f else 0.85f)
        c.drawCircle(cx, cy, r - line.strokeWidth / 2f, line)
        if (music) record(c, cx, cy, r)
        if (badge != NONE) drawBadge(c, cx, cy, r)
    }

    /**
     * A closed, gently moving outline around the face (v46). Nine points sit on a circle of [base] and
     * each one breathes out by up to [amp] at its own pace; smooth curves join their midpoints. The
     * paces are whole turns of [phase], so the loop never jumps.
     */
    private fun wobble(c: Canvas, cx: Float, cy: Float, base: Float, amp: Float, seed: Float, color: Int) {
        val n = 9
        val tp = phase * 2f * PI.toFloat()
        for (i in 0 until n) {
            val ang = i * 2f * PI.toFloat() / n + seed
            val rr = base + amp * (0.5f + 0.5f * sin(tp * (1 + i % 3) + i * 1.7f + seed))
            pts[i * 2] = cx + rr * cos(ang)
            pts[i * 2 + 1] = cy + rr * sin(ang)
        }
        blobPath.reset()
        blobPath.moveTo((pts[(n - 1) * 2] + pts[0]) / 2f, (pts[(n - 1) * 2 + 1] + pts[1]) / 2f)
        for (i in 0 until n) {
            val j = (i + 1) % n
            blobPath.quadTo(pts[i * 2], pts[i * 2 + 1], (pts[i * 2] + pts[j * 2]) / 2f, (pts[i * 2 + 1] + pts[j * 2 + 1]) / 2f)
        }
        blobPath.close()
        fill.color = color
        c.drawPath(blobPath, fill)
    }

    /** Frosted glass: see-through fill, a glossy top, a hairline edge, and the mic or lock. */
    private fun glass(c: Canvas, cx: Float, cy: Float, r: Float, glyph: Boolean) {
        fill.color = if (s.dark) alpha(Color.WHITE, 0.07f) else alpha(s.onSurface, 0.05f)
        c.drawCircle(cx, cy, r, fill)
        if (glossKey != height) {
            glossKey = height
            gloss.shader = LinearGradient(0f, cy - r, 0f, cy + r * 0.3f,
                alpha(Color.WHITE, if (s.dark) 0.16f else 0.75f), alpha(Color.WHITE, 0f), Shader.TileMode.CLAMP)
            shine.shader = LinearGradient(-r, 0f, r, 0f,
                intArrayOf(alpha(Color.WHITE, 0f), alpha(Color.WHITE, if (s.dark) 0.22f else 0.9f), alpha(Color.WHITE, 0f)), null, Shader.TileMode.CLAMP)
        }
        c.drawCircle(cx, cy, r, gloss)
        if (shimmer >= 0f) {
            sm.reset()
            sm.setRotate(20f)
            sm.postTranslate(cx - 2.2f * r + shimmer * 4.4f * r, cy)
            shine.shader?.setLocalMatrix(sm)
            c.drawCircle(cx, cy, r, shine)
        }
        line.strokeWidth = 1.2f * d
        line.color = if (s.dark) alpha(Color.WHITE, 0.24f) else alpha(s.onSurface, 0.16f)
        c.drawCircle(cx, cy, r - 0.6f * d, line)
        if (!glyph) return
        val g = r * 0.62f
        pen.color = alpha(s.onSurfaceVariant, if (locked) 0.85f else 0.6f)
        if (locked) lock(c, cx, cy, g) else mic(c, cx, cy, g, false)
    }

    private fun mic(c: Canvas, cx: Float, cy: Float, g: Float, slash: Boolean) {
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = maxOf(1.4f * d, g * 0.11f)
        val w = g * 0.34f
        c.drawRoundRect(cx - w / 2f, cy - g * 0.5f, cx + w / 2f, cy + g * 0.08f, w / 2f, w / 2f, pen)
        val ay = cy - g * 0.12f
        val ar = g * 0.34f
        c.drawArc(cx - ar, ay - ar, cx + ar, ay + ar, 0f, 180f, false, pen)
        c.drawLine(cx, ay + ar, cx, cy + g * 0.46f, pen)
        if (slash) c.drawLine(cx - g * 0.42f, cy - g * 0.46f, cx + g * 0.42f, cy + g * 0.42f, pen)
    }

    private fun lock(c: Canvas, cx: Float, cy: Float, g: Float) {
        pen.style = Paint.Style.FILL
        val bw = g * 0.66f
        val top = cy - g * 0.04f
        c.drawRoundRect(cx - bw / 2f, top, cx + bw / 2f, top + g * 0.48f, g * 0.1f, g * 0.1f, pen)
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = maxOf(1.6f * d, g * 0.12f)
        val sw = g * 0.22f
        c.drawArc(cx - sw, top - g * 0.38f, cx + sw, top + g * 0.06f, 180f, 180f, false, pen)
        c.drawLine(cx - sw, top - g * 0.16f, cx - sw, top, pen)
        c.drawLine(cx + sw, top - g * 0.16f, cx + sw, top, pen)
    }

    /** Playing music: a small black record turning at the top corner. */
    private fun record(c: Canvas, cx: Float, cy: Float, r: Float) {
        val br = maxOf(8.5f * d, r * 0.32f)
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        val bx = if (rtl) cx + r * 0.74f else cx - r * 0.74f
        val by = cy - r * 0.74f
        fill.color = s.surfaceContainerLow
        c.drawCircle(bx, by, br + 1.5f * d, fill)
        fill.color = 0xFF111214.toInt()
        c.drawCircle(bx, by, br, fill)
        line.strokeWidth = 0.8f * d
        line.color = 0x33FFFFFF
        c.drawCircle(bx, by, br * 0.72f, line)
        c.drawCircle(bx, by, br * 0.5f, line)
        fill.color = s.accent
        c.drawCircle(bx, by, br * 0.32f, fill)
        val a2 = Math.toRadians(spin.toDouble())
        fill.color = 0x88FFFFFF.toInt()
        c.drawCircle(bx + (br * 0.62f * Math.cos(a2)).toFloat(), by + (br * 0.62f * Math.sin(a2)).toFloat(), br * 0.1f, fill)
    }

    /** The host's crown, gold, sitting on top of the circle. */
    private fun crown(c: Canvas, cx: Float, top: Float) {
        val w = 18f * d
        val h = 12f * d
        val y = top - h * 0.62f
        path.reset()
        path.moveTo(cx - w / 2f, y + h)
        path.lineTo(cx - w / 2f, y + h * 0.28f)
        path.lineTo(cx - w / 4f, y + h * 0.6f)
        path.lineTo(cx, y)
        path.lineTo(cx + w / 4f, y + h * 0.6f)
        path.lineTo(cx + w / 2f, y + h * 0.28f)
        path.lineTo(cx + w / 2f, y + h)
        path.close()
        fill.color = 0xFFFFC83D.toInt()
        c.drawPath(path, fill)
        line.strokeWidth = 1.2f * d
        line.color = 0xAA8A5A00.toInt()
        c.drawPath(path, line)
    }

    /** Small badge at the bottom corner: mic off, muted by the host (red), hand up, reconnecting. */
    private fun drawBadge(c: Canvas, cx: Float, cy: Float, r: Float) {
        val br = maxOf(8f * d, r * 0.3f)
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        val bx = if (rtl) cx - r * 0.74f else cx + r * 0.74f
        val by = cy + r * 0.74f
        fill.color = s.surfaceContainerLow
        c.drawCircle(bx, by, br + 2f * d, fill)
        fill.color = if (badge == MUTED) s.error else s.surfaceContainerHighest
        c.drawCircle(bx, by, br, fill)
        when (badge) {
            MIC_OFF, MUTED -> {
                pen.color = if (badge == MUTED) Color.WHITE else s.onSurfaceVariant
                mic(c, bx, by, br * 1.15f, true)
            }
            HAND -> {
                val k = br * 1.2f / 24f
                handM.setScale(k, k)
                handM.postTranslate(bx - 12f * k, by - 12f * k)
                handSrc.transform(handM, handOut)
                fill.color = s.accent
                c.drawPath(handOut, fill)
            }
            AWAY -> {
                fill.color = s.onSurfaceVariant
                for (k in -1..1) c.drawCircle(bx + k * br * 0.5f, by, br * 0.16f, fill)
            }
        }
    }
}

/* ======================================================================================
 * The room
 * ====================================================================================== */

class RoomSheet(private val a: V3Activity, private val ch: Channel) : MgSheet(a, 1f) {
    private val seatViews = ArrayList<RoomFace>()
    private val seatLabels = ArrayList<TextView>()
    private val listenerRow = a.row()
    private val listenerTitle = a.text("", Ty.labelLarge, s.onSurfaceVariant, 1)
    private val handsBox = a.column()
    private val titleText = a.text("", Ty.titleLarge, s.onSurface, 1)
    private val countText = a.text("", Ty.labelLarge, s.onSurface, 1)
    private val timeText = a.text("", Ty.labelLarge, s.onSurface, 1)
    private val status = a.text(Tx6.roomConnecting, Ty.labelMedium, s.onSurfaceVariant, 1)
    private val bubbles = a.column().apply { gravity = Gravity.BOTTOM }

    // YouTube sits here, where the mics start; the mics move down a little and get smaller.
    private val ytStage = YtStage(a).apply { visibility = View.GONE }
    private var seatGrid: View? = null
    private var skeleton: View? = null
    private val checkBar = a.row()
    private val checkText = a.text("", Ty.bodyMedium, s.onSurface, 2)
    private val big = FrameLayout(a)
    private val halo = RoomHalo(a, s.accent)
    private val bigLabel = a.text("", Ty.labelLarge, s.onSurface, 1).apply { gravity = Gravity.CENTER }
    private val bigGlyph = MicGlyph(a, s.onPrimary)
    private val hand = SvgIcon(a, Icons20.HAND, s.onSurface).apply { visibility = View.GONE }
    private val endBtn = a.text("", Ty.labelLarge, Color.WHITE, 1)
    private val glow = RoomGlow(a, s.accent, roomHue(s.accent, 48f), s.dark)
    private val liveDot = View(a)
    private val listenerCells = HashMap<String, Pair<LinearLayout, RoomFace>>()
    private val peopleBtn = a.row()
    private val peopleFaces = FrameLayout(a)
    private val peopleLabel = a.text("", Ty.labelLarge, s.onSurface, 1)
    private val main = Handler(Looper.getMainLooper())
    private var checkLeft = 0
    private var armed = false
    private var lastBig = ""
    private val onEvent: (String, JSONObject) -> Unit = { ev, m -> event(ev, m) }
    private val clock = object : Runnable {
        override fun run() {
            if (RoomEngine.started > 0) timeText.text = timeText((System.currentTimeMillis() - RoomEngine.started) / 1000)
            if (checkLeft > 0) {
                checkLeft--
                checkText.text = Tx6.roomCheckTitle + "\n" + String.format(Locale.US, Tx6.roomCheckBody, checkLeft)
                if (checkLeft == 0) checkBar.visibility = View.GONE
            }
            main.postDelayed(this, 1000)
        }
    }

    private val ready: Boolean get() = RoomEngine.active && RoomEngine.ch == ch.id && RoomEngine.connected && RoomEngine.me.isNotEmpty()
    private val ytBtn = FrameLayout(a)
    private val ytLock = SvgIcon(a, Icons20.LOCK, s.onSurface)

    /** With a video on the stage the 10 mics shrink a little (same look) so the whole room still fits. */
    private fun compactSeats(on: Boolean) {
        val g = seatGrid ?: return
        val k = if (on) (if (RoomEngine.isHost) 0.72f else 0.8f) else 1f
        g.pivotX = g.width / 2f
        g.pivotY = 0f
        g.animate().scaleX(k).scaleY(k).setDuration(220).start()
        val lpG = g.layoutParams as? LinearLayout.LayoutParams ?: return
        lpG.bottomMargin = if (on) -(g.height * (1f - k)).toInt() else 0
        g.layoutParams = lpG
    }

    private fun drawYt() {
        ytBtn.visibility = if (ready && RoomEngine.ytButton) View.VISIBLE else View.GONE
        val locked = RoomEngine.ytLocked
        ytLock.visibility = if (locked) View.VISIBLE else View.GONE
        ytBtn.alpha = if (locked) 0.4f else if (YtRoom.open) 1f else 0.85f
        ytBtn.scaleX = if (YtRoom.open) 1.08f else 1f
        ytBtn.scaleY = ytBtn.scaleX
    }

    override fun show() {
        Watch.crumb("room screen", true)
        super.show()
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
                if (!YtRoom.back()) close()
                true
            } else false
        }
        dialog.window?.decorView?.post { YtHost.onSheet(a, dialog.window?.decorView as? FrameLayout, ytStage) }
    }

    init {
        // A gentle colour wash on the sheet, with the drifting lights behind everything.
        val rr = a.dpf(28f)
        panel.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(blend8(s.surfaceContainerLow, s.accent, if (s.dark) 0.10f else 0.06f), s.surfaceContainerLow)).apply {
            cornerRadii = floatArrayOf(rr, rr, rr, rr, 0f, 0f, 0f, 0f)
        }
        content.addView(glow, flp(MATCH, MATCH))
        // v35: the channel's own room background (chosen in its settings), dimmed behind everything.
        RoomBg.into(a, ch, content, s.dark)
        val col = a.column().apply { setPadding(a.dp(16), 0, a.dp(16), a.dp(12)) }
        // Header: live dot · title / channel · people and time
        val head = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        // X: closes this screen (the room goes on; same as pulling it down).
        head.addView(FrameLayout(a).apply {
            background = ripple(s.onSurface, roomGlass(a, s, 20f), oval(Color.WHITE))
            isClickable = true
            contentDescription = Txt.close
            addView(SvgIcon(a, Icons20.CLOSE, s.onSurface), flp(a.dp(20), a.dp(20), Gravity.CENTER))
            setOnClickListener { close() }
        }, lp(a.dp(40), a.dp(40)).apply { marginEnd = a.dp(6) })
        liveDot.background = oval(s.error)
        liveDot.visibility = View.GONE
        head.addView(liveDot, lp(a.dp(10), a.dp(10)))
        val titles = a.column()
        titles.addView(titleText)
        titles.addView(a.text(ch.title, Ty.bodyMedium, s.onSurfaceVariant, 1))
        head.addView(titles, lp(0, WRAP, 1f).apply { marginStart = a.dp(10) })
        val stats = a.column().apply { gravity = Gravity.END }
        listOf(countText, timeText).forEachIndexed { i, t ->
            t.setPadding(a.dp(10), a.dp(3), a.dp(10), a.dp(3))
            t.background = roomGlass(a, s, 12f)
            stats.addView(t, lp(WRAP, WRAP).apply { if (i == 1) topMargin = a.dp(4) })
        }
        head.addView(stats)
        col.addView(head)
        // v35: "Members" at the top: the first 3 photos; a tap opens everyone in the room at once.
        peopleBtn.apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ripple(s.onSurface, roomGlass(a, s, 20f), rounded(Color.WHITE, a.dpf(20f)))
            setPadding(a.dp(6), 0, a.dp(14), 0)
            isClickable = true
            setOnClickListener { if (Once.ok("room_people")) openPeople() }
            addView(peopleFaces, lp(WRAP, a.dp(30)))
            addView(peopleLabel, lp(WRAP, WRAP).apply { marginStart = a.dp(8) })
        }
        col.addView(peopleBtn, lp(WRAP, a.dp(40)).apply { topMargin = a.dp(10) })
        // "Connecting…" until the room answers.
        status.setPadding(a.dp(12), a.dp(4), a.dp(12), a.dp(4))
        status.background = roomGlass(a, s, 12f)
        col.addView(status, lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = a.dp(10) })
        // "Still here?" (host)
        checkBar.apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(14), a.dp(10), a.dp(10), a.dp(10))
            background = rounded(alpha(s.error, 0.14f), a.dpf(16f))
            visibility = View.GONE
            addView(checkText, lp(0, WRAP, 1f))
            addView(a.filledButton(Tx6.roomHere, s, 40) {
                RoomEngine.alive()
                checkBar.visibility = View.GONE
                checkLeft = 0
            }, lp(WRAP, a.dp(40)))
        }
        col.addView(checkBar, lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
        // 10 mics: 2 rows of 5 — glass when empty, the number under it.
        col.addView(ytStage, lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
        val grid = a.column().apply { setPadding(0, a.dp(12), 0, a.dp(4)) }
        seatGrid = grid
        ytStage.onShown = { on -> compactSeats(on) }
        for (r in 0 until 2) {
            val row = a.row().apply { gravity = Gravity.CENTER }
            for (k in 0 until 5) {
                val n = r * 5 + k
                val cell = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
                val f = RoomFace(a, 54)
                f.setOnClickListener { tapSeat(n) }
                val lab = a.text("", Ty.labelMedium, s.onSurfaceVariant, 1).apply { gravity = Gravity.CENTER }
                cell.addView(f, lp(a.dp(74), a.dp(74)))
                cell.addView(lab, lp(WRAP, WRAP).apply { topMargin = -a.dp(2) })
                seatViews.add(f)
                seatLabels.add(lab)
                row.addView(cell, lp(0, WRAP, 1f))
            }
            grid.addView(row, lp(MATCH, WRAP).apply { topMargin = if (r == 1) a.dp(8) else 0 })
        }
        val skel = a.column().apply { setPadding(0, a.dp(12), 0, a.dp(4)) }
        for (r in 0 until 2) {
            val sr = a.row().apply { gravity = Gravity.CENTER }
            for (k in 0 until 5) {
                val cell = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
                cell.addView(Skeleton.circle(a, s, a.dp(54)))
                sr.addView(cell, lp(0, a.dp(74), 1f))
            }
            skel.addView(sr, lp(MATCH, WRAP).apply { topMargin = if (r == 1) a.dp(8) else 0 })
        }
        skeleton = skel
        col.addView(skel)
        col.addView(grid)
        // Hands (host) and listeners (on glass)
        col.addView(handsBox, lp(MATCH, WRAP))
        col.addView(listenerTitle, lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
        val hs = HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled = false
            background = roomGlass(a, s, 20f)
            setPadding(a.dp(6), a.dp(8), a.dp(6), a.dp(6))
            clipToPadding = false
        }
        hs.addView(listenerRow)
        col.addView(hs, lp(MATCH, WRAP).apply { topMargin = a.dp(6) })
        // v35: listeners now live behind the "Members" button at the top.
        listenerTitle.visibility = View.GONE
        hs.visibility = View.GONE
        // Phrases float here
        // Free space; the messages ("let's talk" …) float above the bottom bar, so a video never hides them.
        col.addView(View(a), lp(MATCH, 0, 1f))
        // Bottom bar (glass): end / leave · the big mic · phrases & reactions
        val bottom = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8))
            background = roomGlass(a, s, 32f, strong = true)
        }
        endBtn.apply {
            gravity = Gravity.CENTER
            // Deep, solid red (not the theme's light one) with white text.
            background = ripple(Color.WHITE, rounded(0xFFC62828.toInt(), a.dpf(24f)), rounded(Color.WHITE, a.dpf(24f)))
            isClickable = true
            setOnClickListener { endOrLeave() }
        }
        bottom.addView(endBtn, lp(0, a.dp(46), 1f))
        val bigCol = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val bigBox = FrameLayout(a).apply { clipChildren = false; clipToPadding = false }
        halo.inner = a.dpf(34f)
        bigBox.addView(halo, flp(MATCH, MATCH))
        big.background = oval(s.primary)
        big.isClickable = true
        big.elevation = a.dpf(4f)
        big.addView(bigGlyph, flp(a.dp(28), a.dp(28), Gravity.CENTER))
        big.addView(hand, flp(a.dp(30), a.dp(30), Gravity.CENTER))
        big.setOnClickListener { bigTap() }
        bigBox.addView(big, flp(a.dp(68), a.dp(68), Gravity.CENTER))
        bigCol.addView(bigBox, lp(a.dp(100), a.dp(90)))
        bigCol.addView(bigLabel, lp(WRAP, WRAP).apply { topMargin = -a.dp(6) })
        bottom.addView(bigCol, lp(0, WRAP, 1.2f))
        val more = FrameLayout(a).apply {
            background = ripple(s.onSurface, roomGlass(a, s, 24f), rounded(Color.WHITE, a.dpf(24f)))
            isClickable = true
            contentDescription = Tx6.roomButton
            setOnClickListener { phrases() }
            addView(SvgIcon(a, Icons20.CHAT, s.onSurface), flp(a.dp(22), a.dp(22), Gravity.CENTER))
        }
        bottom.addView(more, lp(0, a.dp(46), 1f))
        ytBtn.background = ripple(s.onSurface, roomGlass(a, s, 23f), oval(Color.WHITE))
        ytBtn.isClickable = true
        ytBtn.contentDescription = Tx6.ytTitle
        ytBtn.addView(YtIcon(a), flp(a.dp(26), a.dp(26), Gravity.CENTER))
        ytBtn.addView(ytLock, flp(a.dp(14), a.dp(14), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, a.dp(4), a.dp(4)) })
        ytBtn.setOnClickListener {
            if (RoomEngine.ytLocked) {
                a.note(Tx48.ytLockedNote)
                return@setOnClickListener
            }
            val place = YtRoom.decor(a)
            val f = dialog.window?.decorView as? FrameLayout ?: place ?: return@setOnClickListener
            YtRoom.toggle(a, f)
            drawYt()
        }
        ytBtn.visibility = View.GONE
        bottom.addView(ytBtn, lp(a.dp(46), a.dp(46)).apply { marginStart = a.dp(6) })
        col.addView(bottom, lp(MATCH, WRAP))
        content.addView(col, flp(MATCH, MATCH))
        // Above the bottom bar: the short notes ("let's talk" …).
        val chatBox = a.column()
        chatBox.addView(bubbles, lp(MATCH, WRAP))
        content.addView(chatBox, flp(MATCH, WRAP, Gravity.BOTTOM).apply { leftMargin = a.dp(12); rightMargin = a.dp(12); bottomMargin = a.dp(130) })
        bottom.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val want = content.height - v.top + a.dp(8)
            val lpB = chatBox.layoutParams as FrameLayout.LayoutParams
            if (want > 0 && lpB.bottomMargin != want) chatBox.post { lpB.bottomMargin = want; chatBox.layoutParams = lpB }
        }

        RoomEngine.listen(onEvent)
        onClosed = {
            RoomEngine.unlisten(onEvent)
            main.removeCallbacksAndMessages(null)
            liveDot.animate().cancel()
            YtHost.onSheet(a, null)
        }
        drawAll()
        main.post(clock)
    }

    /** The red "live" dot breathes. */
    private fun pulseDot() {
        liveDot.animate().scaleX(1.35f).scaleY(1.35f).alpha(0.55f).setDuration(700).withEndAction {
            liveDot.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(700).withEndAction { if (dialog.isShowing) pulseDot() }.start()
        }.start()
    }

    private fun event(ev: String, m: JSONObject) {
        when (ev) {
            "snap", "state" -> drawAll()
            "ytctl" -> drawYt()
            "ytbusy" -> MgDialog.show(a, s, Tx48.ytBusyTitle, Tx48.ytBusyBody, Tx48.ytContinue, Txt.cancel) { RoomEngine.ytForce() }
            "people" -> { drawListeners(); drawCount() }
            "levels" -> drawLevels()
            "mic" -> drawBig()
            "react" -> faceOf(m.optString("to"))?.react(m.optString("e"))
            "say" -> {
                val uid = m.optString("uid")
                val mine = uid == RoomEngine.me
                // Own phrase: shown at once when tapped; the server's copy a moment later is not shown again.
                if (!(mine && !m.optBoolean("local") && RoomEngine.lastLocalSay == m.optInt("i") && System.currentTimeMillis() - RoomEngine.lastLocalSayAt < 8000)) {
                    sayCard(uid, m.optString("name").ifEmpty { RoomEngine.nameOf(uid) }, RoomText.phrases().getOrElse(m.optInt("i")) { "" })
                }
            }
            "note" -> bubble(when (m.optString("k")) {
                "mic_suspended" -> m.optLong("until").takeIf { it > 0 }?.let {
                    String.format(Locale.US, Tx6.roomMicSuspendedUntil, android.text.format.DateFormat.getMediumDateFormat(a).format(java.util.Date(it)) + " " +
                        android.text.format.DateFormat.getTimeFormat(a).format(java.util.Date(it)))
                } ?: Tx6.roomMicSuspended
                "seat_locked" -> String.format(Locale.US, Tx6.roomSeatLocked, m.optInt("n"))
                else -> String.format(Locale.US, Tx6.roomSeatOpen, m.optInt("n"))
            })
            "check" -> {
                checkLeft = (m.optLong("wait", 60_000) / 1000).toInt()
                checkText.text = Tx6.roomCheckTitle + "\n" + String.format(Locale.US, Tx6.roomCheckBody, checkLeft)
                checkBar.visibility = View.VISIBLE
            }
            "you_speak" -> {
                a.note(Tx6.roomYouSpeak)
                askMicThenSpeak()
            }
            "need_mic" -> askMicThenSpeak()
            "you_muted" -> a.note(Tx6.roomYouMuted)
            "you_unmuted" -> a.note(Tx6.roomYouUnmuted)
            "you_down" -> a.note(Tx6.roomYouDown)
            "kicked" -> {
                a.note(Tx6.roomKicked)
                close()
            }
            "ended" -> {
                val r = m.optString("reason")
                a.note(if (r == "off") Tx6.roomEndedOff else String.format(Locale.US, Tx6.roomEnded, RoomText.dur(m.optLong("dur"))))
                close()
            }
            "error" -> {
                val e = m.optString("e")
                if (e.isNotEmpty() && e != "bad_op") a.errorNote(RoomText.error(e, m))
                if (e == "replaced") close()
            }
        }
    }

    private fun askMicThenSpeak() {
        a.withPermission(android.Manifest.permission.RECORD_AUDIO) { ok ->
            if (ok) RoomEngine.startMic() else a.errorNote(Tx6.roomNeedMic)
        }
    }

    private fun drawAll() {
        drawYt()
        val tt = (if (ready) RoomEngine.title else "").ifEmpty { Tx6.roomButton }
        titleText.text = if (ready && RoomEngine.type == "pass") SvgText.with(titleText, Icons20.LOCK, tt, after = true) else tt
        endBtn.text = if (ready && RoomEngine.isHost) Tx6.roomEnd else Tx6.roomLeave
        status.visibility = if (ready) View.GONE else View.VISIBLE
        skeleton?.visibility = if (ready) View.GONE else View.VISIBLE
        seatGrid?.visibility = if (ready) View.VISIBLE else View.GONE
        drawSeats()
        drawHands()
        drawListeners()
        drawCount()
        drawBig()
    }

    private fun drawCount() {
        countText.text = SvgText.with(countText, Icons20.PEOPLE, (if (ready) RoomEngine.count else 0).toString())
    }

    private fun drawSeats() {
        val on = ready
        val seats = if (on) RoomEngine.seats else emptyList()
        for (i in 0 until 10) {
            val v = seatViews[i]
            val lab = seatLabels[i]
            val st = seats.getOrNull(i)
            v.popOnArrive = armed
            v.connecting(!on)
            if (st?.uid != null) {
                val badge = when {
                    st.away -> RoomFace.AWAY
                    st.fm -> RoomFace.MUTED
                    !st.mic -> RoomFace.MIC_OFF
                    else -> RoomFace.NONE
                }
                v.bind(st.uid, st.name, st.photo, badge, host = st.uid == RoomEngine.owner)
                lab.text = if (st.uid == RoomEngine.me) Tx6.roomYou else st.name.ifEmpty { "…" }
                lab.background = null
                lab.setPadding(a.dp(2), 0, a.dp(2), 0)
                lab.maxWidth = a.dp(72)
                lab.setTextColor(s.onSurface)
            } else {
                v.empty(st?.lock == true)
                lab.text = (i + 1).toString()
                lab.background = roomGlass(a, s, 9f)
                lab.setPadding(a.dp(8), 0, a.dp(8), 0)
                lab.setTextColor(s.onSurfaceVariant)
            }
        }
        if (on) armed = true
    }

    private fun drawHands() {
        handsBox.removeAllViews()
        if (!ready || !RoomEngine.isHost || RoomEngine.hands.isEmpty()) return
        val card = a.column().apply {
            background = roomGlass(a, s, 20f)
            setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(6))
        }
        card.addView(a.text("", Ty.labelLarge, s.accent, 1).also { it.text = SvgText.with(it, Icons20.HAND, Tx6.roomHands + " (" + RoomEngine.hands.size + ")") })
        RoomEngine.hands.take(5).forEach { p ->
            val row = a.row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, a.dp(4), 0, a.dp(4)) }
            val f = RoomFace(a, 36)
            f.bind(p.uid, p.name, p.photo)
            row.addView(f, lp(a.dp(46), a.dp(46)))
            row.addView(a.text(p.name, Ty.bodyLarge, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = a.dp(8) })
            row.addView(a.filledButton(Tx6.roomAllow, s, 36) { RoomEngine.approve(p.uid) }, lp(WRAP, a.dp(36)))
            card.addView(row)
        }
        handsBox.addView(card, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
    }

    /** The "Members" pill: up to 3 photos overlapping, then the count. */
    private fun drawPeopleBtn() {
        val on = ready
        val all = if (on) RoomEngine.seats.filter { it.uid != null }.map { it.uid!! to (it.name to it.photo) } + RoomEngine.people.values.map { it.uid to (it.name to it.photo) } else emptyList()
        peopleLabel.text = Tx35.roomMembers + " (" + (if (on) RoomEngine.count else 0) + ")"
        peopleFaces.removeAllViews()
        all.take(3).forEachIndexed { i, (uid, np) ->
            val f = RoomFace(a, 24)
            f.bind(uid, np.first, np.second, RoomFace.NONE)
            val lpF = FrameLayout.LayoutParams(a.dp(30), a.dp(30))
            lpF.marginStart = a.dp(18) * i
            peopleFaces.addView(f, lpF)
        }
        peopleFaces.layoutParams = (peopleFaces.layoutParams ?: lp(WRAP, a.dp(30))).apply { width = if (all.isEmpty()) 0 else a.dp(30) + a.dp(18) * (minOf(3, all.size) - 1) }
    }

    /** Everyone in the room: the mics first, then the listeners; a tap opens the person's actions. */
    private fun openPeople() {
        val sheet = MgSheet(a, 0.85f)
        val list = a.column().apply { setPadding(a.dp(8), 0, a.dp(8), a.dp(16)) }
        list.addView(a.text(Tx35.roomMembers + " (" + RoomEngine.count + ")", Ty.titleLarge, s.onSurface, 1).apply { setPadding(a.dp(16), 0, a.dp(16), a.dp(8)) })
        val rows = RoomEngine.seats.filter { it.uid != null }.map { Triple(it.uid!!, it.name, it.photo) to true } +
            RoomEngine.people.values.map { Triple(it.uid, it.name, it.photo) to false }
        rows.forEach { (p, mic) ->
            val (uid, name, photo) = p
            val row = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(12), a.dp(6), a.dp(12), a.dp(6))
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener { sheet.close(); person(uid, name) }
            }
            val f = RoomFace(a, 38)
            f.bind(uid, name, photo, if (RoomEngine.hands.any { it.uid == uid }) RoomFace.HAND else RoomFace.NONE)
            row.addView(f, lp(a.dp(48), a.dp(48)))
            val t = a.column()
            t.addView(a.text(if (uid == RoomEngine.me) Tx6.roomYou else name, Ty.bodyLarge, s.onSurface, 1))
            t.addView(a.text(if (mic) Tx35.roomOnMic else Tx35.roomListening, Ty.bodySmall, if (mic) s.accent else s.onSurfaceVariant, 1))
            row.addView(t, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
            list.addView(row, lp(MATCH, WRAP))
        }
        val sv = android.widget.ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        sv.addView(list)
        sheet.content.addView(sv, FrameLayout.LayoutParams(MATCH, WRAP))
        sheet.show()
    }

    private fun drawListeners() {
        drawPeopleBtn()
        val on = ready
        val list = if (on) RoomEngine.people.values.toList() else emptyList()
        listenerTitle.text = Tx6.roomListeners + " (" + (if (on) maxOf(0, RoomEngine.count - RoomEngine.seats.count { it.uid != null }) else 0) + ")"
        val shown = list.take(60)
        val keep = shown.map { it.uid }.toSet()
        // Gone: shrink away. New: grow in.
        listenerCells.keys.filter { it !in keep }.forEach { uid ->
            val cell = listenerCells.remove(uid)?.first ?: return@forEach
            cell.animate().scaleX(0f).scaleY(0f).alpha(0f).setDuration(180).withEndAction { listenerRow.removeView(cell) }.start()
        }
        shown.forEach { p ->
            val badge = if (RoomEngine.hands.any { it.uid == p.uid }) RoomFace.HAND else RoomFace.NONE
            val have = listenerCells[p.uid]
            if (have != null) return@forEach have.second.bind(p.uid, p.name, p.photo, badge)
            val cell = a.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setOnClickListener { person(p.uid, p.name) }
            }
            val f = RoomFace(a, 42)
            f.bind(p.uid, p.name, p.photo, badge)
            cell.addView(f, lp(a.dp(54), a.dp(54)))
            cell.addView(a.text(if (p.uid == RoomEngine.me) Tx6.roomYou else p.name, Ty.labelSmall, s.onSurfaceVariant, 1).apply {
                gravity = Gravity.CENTER
                maxWidth = a.dp(60)
            }, lp(WRAP, WRAP))
            listenerCells[p.uid] = cell to f
            listenerRow.addView(cell, lp(a.dp(64), WRAP))
            cell.scaleX = 0f
            cell.scaleY = 0f
            cell.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(OvershootInterpolator(2f)).start()
        }
    }

    private fun drawLevels() {
        val lv = RoomEngine.levels
        var loudest = 0f
        RoomEngine.seats.forEachIndexed { i, st ->
            val v = if (st.uid != null) lv[st.uid] ?: 0f else 0f
            loudest = maxOf(loudest, v)
            seatViews.getOrNull(i)?.level(v)
            seatLabels.getOrNull(i)?.let { lab -> if (st.uid != null) lab.setTextColor(if (v > 0.04f) s.accent else s.onSurface) }
            // v46: screen readers hear who sits here and whether they talk (changed only when it flips).
            seatViews.getOrNull(i)?.let { f ->
                val desc = if (st.uid == null) null else {
                    val who = seatLabels.getOrNull(i)?.text?.toString().orEmpty()
                    who + ", " + when {
                        st.fm || !st.mic -> Tx46d.micOff
                        v > 0.04f -> Tx46d.speaking
                        else -> Tx46d.micOn
                    }
                }
                if (f.contentDescription?.toString() != desc) f.contentDescription = desc
            }
        }
        glow.level(loudest)
        // The big button glows and breathes with your own voice.
        val mine = if (RoomEngine.micOn) lv[RoomEngine.me] ?: 0f else 0f
        halo.level(mine)
        val sc = 1f + minOf(0.12f, mine * 0.5f)
        big.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
    }

    private fun drawBig() {
        val seat = if (ready) RoomEngine.mySeat else null
        val key: String
        if (seat != null) {
            hand.visibility = View.GONE
            bigGlyph.visibility = View.VISIBLE
            val on = RoomEngine.micOn && !seat.fm
            bigGlyph.off = !on
            // v46: live = a lit gradient; off = glass; silenced by the host = glass with a red edge and red mic.
            big.background = when {
                on -> bigFill(s.primary)
                seat.fm -> roomGlass(a, s, 34f, strong = true).apply { setStroke(a.dp(2), alpha(s.error, 0.75f)) }
                else -> roomGlass(a, s, 34f, strong = true)
            }
            bigGlyph.color = if (on) s.onPrimary else if (seat.fm) s.error else s.onSurface
            bigLabel.text = if (seat.fm) Tx6.roomYouMuted else if (on) Tx6.roomMicOn else Tx6.roomMicOff
            bigLabel.setTextColor(if (seat.fm) s.error else s.onSurface)
            key = "seat$on${seat.fm}"
        } else {
            bigGlyph.visibility = View.GONE
            hand.visibility = View.VISIBLE
            big.background = if (RoomEngine.handUp) bigFill(s.accent, 0.35f) else roomGlass(a, s, 34f, strong = true)
            bigLabel.text = if (RoomEngine.handUp) Tx6.roomHandDown else Tx6.roomSpeak
            bigLabel.setTextColor(s.onSurface)
            key = "hand${RoomEngine.handUp}"
        }
        big.contentDescription = bigLabel.text
        // A little bounce when it changes (mic on / off, hand up / down).
        if (lastBig.isNotEmpty() && key != lastBig) {
            big.scaleX = 0.85f
            big.scaleY = 0.85f
            big.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(3f)).start()
        }
        lastBig = key
    }

    /** The big button's lit face (v46): the colour turning slightly toward its neighbour hue, top-left to bottom-right. */
    private fun bigFill(col: Int, k: Float = 1f): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(alpha(blend8(col, Color.WHITE, 0.12f), k), alpha(roomHue(col, 26f), k))
    ).apply { shape = GradientDrawable.OVAL }

    private fun bigTap() {
        if (!ready) return
        if (RoomEngine.mySeat != null) {
            if (!RoomEngine.micAllowed()) return askMicThenSpeak()
            RoomEngine.toggleMic()
        } else RoomEngine.raiseHand(!RoomEngine.handUp)
        drawBig()
    }

    private fun faceOf(uid: String): RoomFace? {
        val i = RoomEngine.seats.indexOfFirst { it.uid == uid }
        if (i >= 0) return seatViews.getOrNull(i)
        return listenerCells[uid]?.second
    }

    private fun tapSeat(n: Int) {
        if (!ready) return
        val st = RoomEngine.seats.getOrNull(n) ?: return
        val uid = st.uid
        if (uid != null) return person(uid, st.name)
        if (!RoomEngine.isHost) {
            if (RoomEngine.me in RoomEngine.nomic) return a.note(Tx6.roomMicSuspended)
            // A listener taps a free mic: that's a request to speak.
            if (st.lock || RoomEngine.mySeat != null || RoomEngine.handUp) return
            RoomEngine.raiseHand(true)
            drawBig()
            return a.note(Tx6.roomTapSeat)
        }
        // Empty mic: the host can move to it, or lock / open it.
        val acts = ArrayList<SheetAction>()
        if (!st.lock) acts.add(SheetAction(String.format(Locale.US, Tx6.roomMoveHere, n + 1), R.drawable.ic_swap) { RoomEngine.moveSeat(n) })
        val label = String.format(Locale.US, if (st.lock) Tx6.roomUnlockSeat else Tx6.roomLockSeat, n + 1)
        acts.add(SheetAction(label, R.drawable.ic_shield) { RoomEngine.lockSeat(n, !st.lock) })
        ActionSheet(a, null, acts).show()
    }

    /** Someone's picture: their profile, or a reaction (with the host's tools). */
    private fun person(uid: String, name: String) {
        val acts = arrayListOf(
            SheetAction(Tx6.roomProfile, R.drawable.ic_person) { RoomProfileSheet(a, ch, uid, name).show() },
        )
        // v35: reactions go on the photos of the people on the mics only.
        if (RoomEngine.onMic(uid)) acts.add(SheetAction(Tx6.roomReact, R.drawable.ic_chat) { RoomPersonSheet(a, uid, name).show() })
        // Host: take someone off the mics (they stay in the room and listen), or let them back.
        if (RoomEngine.isHost && uid != RoomEngine.me) {
            val off = uid in RoomEngine.nomic
            acts.add(SheetAction(if (off) Tx6.roomUnsuspend else Tx6.roomSuspend, R.drawable.ic_notifications_off, danger = !off) {
                if (off) RoomEngine.suspendMic(uid, false)
                else ActionSheet(a, Tx6.roomSuspend, listOf(
                    SheetAction(Tx6.roomSuspend30, R.drawable.ic_clock) { RoomEngine.suspendMic(uid, true, 30) },
                    SheetAction(Tx6.roomSuspend2h, R.drawable.ic_clock) { RoomEngine.suspendMic(uid, true, 120) },
                    SheetAction(Tx6.roomSuspendWeek, R.drawable.ic_clock) { RoomEngine.suspendMic(uid, true, 10080) },
                )).show()
            })
        }
        ActionSheet(a, null, acts).show()
    }

    private fun phrases() {
        if (!ready) return
        val items = ArrayList<SheetAction>()
        RoomText.phrases().forEachIndexed { i, p -> items.add(SheetAction(p, R.drawable.ic_chat) { RoomEngine.say(i) }) }
        if (RoomEngine.mySeat != null && !RoomEngine.isHost) items.add(SheetAction(Tx6.roomBackToListen, R.drawable.ic_arrow_back) { RoomEngine.leaveSeat() })
        ActionSheet(a, null, items).show()
    }

    /** v35: a phrase as a neat card on the right: small photo, the name, then the words. */
    private fun sayCard(uid: String, name: String, words: String) {
        val card = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
            background = roomGlass(a, s, 16f, strong = true)
            setPadding(a.dp(6), a.dp(6), a.dp(12), a.dp(6))
            alpha = 0f
            translationX = a.dpf(24f)
        }
        val face = RoomFace(a, 28)
        face.bind(uid, name, RoomEngine.photoOf(uid), RoomFace.NONE)
        card.addView(face, lp(a.dp(34), a.dp(34)))
        val txt = a.column()
        txt.addView(a.text(if (uid == RoomEngine.me) Tx6.roomYou else name, Ty.labelMedium, s.accent, 1))
        txt.addView(a.text(words, Ty.bodyMedium, s.onSurface, 2))
        card.addView(txt, lp(WRAP, WRAP).apply { marginStart = a.dp(8) })
        bubbles.addView(card, lp(WRAP, WRAP).apply { topMargin = a.dp(6); gravity = Gravity.RIGHT })
        while (bubbles.childCount > 4) bubbles.removeViewAt(0)
        card.animate().alpha(1f).translationX(0f).setDuration(240).setInterpolator(OvershootInterpolator(1.4f)).start()
        main.postDelayed({ card.animate().alpha(0f).translationY(-a.dpf(8f)).setDuration(300).withEndAction { bubbles.removeView(card) }.start() }, 4500)
    }

    private fun bubble(t: String) {
        val v = a.text(t, Ty.bodyMedium, s.onSurface, 2).apply {
            background = roomGlass(a, s, 14f, strong = true)
            setPadding(a.dp(12), a.dp(6), a.dp(12), a.dp(6))
            alpha = 0f
            translationY = a.dpf(14f)
        }
        bubbles.addView(v, lp(WRAP, WRAP).apply { topMargin = a.dp(4) })
        while (bubbles.childCount > 4) bubbles.removeViewAt(0)
        v.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(OvershootInterpolator(1.5f)).start()
        main.postDelayed({ v.animate().alpha(0f).translationY(-a.dpf(8f)).setDuration(300).withEndAction { bubbles.removeView(v) }.start() }, 4000)
    }

    private fun endOrLeave() {
        if (!RoomEngine.active || RoomEngine.ch != ch.id) return close()
        if (RoomEngine.isHost) {
            Confirm35.show(a, a.s, Tx6.roomEnd, Tx6.roomEndConfirm, Tx6.roomEnd, Txt.close) { RoomEngine.end(); close() }
        } else {
            RoomEngine.leave()
            close()
        }
    }
}

/** A person's sheet in the room: 12 reactions, and (host) speak / mute / back / kick 1 h / 24 h. */
class RoomPersonSheet(private val a: V3Activity, private val uid: String, private val name: String) : MgSheet(a) {
    init {
        val col = a.column().apply { setPadding(a.dp(16), 0, a.dp(16), a.dp(16)) }
        col.addView(a.text(if (uid == RoomEngine.me) Tx6.roomYou else name, Ty.titleLarge, s.onSurface, 1), lp(MATCH, WRAP).apply { bottomMargin = a.dp(10) })
        // Every emoji (Passkal's moving ones too): the reaction fills their circle for a moment.
        val panel = EmojiPanel(a, s, onEmoji = { e ->
            RoomEngine.react(uid, e)
            close()
        }, onDelete = {})
        col.addView(panel, lp(MATCH, a.dp(300)))
        panel.post { panel.refresh() }
        if (RoomEngine.isHost && uid != RoomEngine.me) {
            val seat = RoomEngine.seats.firstOrNull { it.uid == uid }
            val acts = ArrayList<SheetAction>()
            if (seat == null) acts.add(SheetAction(Tx6.roomAllow, R.drawable.ic_check) { RoomEngine.approve(uid) })
            else {
                acts.add(SheetAction(if (seat.fm) Tx6.roomUnmute else Tx6.roomMute, R.drawable.ic_notifications_off) { RoomEngine.forceMute(uid, !seat.fm) })
                acts.add(SheetAction(Tx6.roomDown, R.drawable.ic_arrow_back) { RoomEngine.down(uid) })
            }
            if (RoomEngine.ytCtlUid == uid) acts.add(SheetAction(String.format(Locale.US, Tx48.ytWithdraw, name), R.drawable.ic_arrow_back) { RoomEngine.ytRevoke() })
            else acts.add(SheetAction(String.format(Locale.US, Tx48.ytAllow, name), R.drawable.ic_check) { RoomEngine.ytGrant(uid) })
            // No removing from the room any more: a suspension from the mics (they can still listen).
            acts.add(SheetAction(Tx6.roomSuspend30, R.drawable.ic_block, danger = true) { RoomEngine.suspendMic(uid, true, 30) })
            acts.add(SheetAction(Tx6.roomSuspend2h, R.drawable.ic_block, danger = true) { RoomEngine.suspendMic(uid, true, 120) })
            acts.add(SheetAction(Tx6.roomSuspendWeek, R.drawable.ic_block, danger = true) { RoomEngine.suspendMic(uid, true, 10080) })
            acts.forEach { act ->
                val color = if (act.danger) s.error else s.onSurface
                val r = a.row().apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(a.dp(8), a.dp(14), a.dp(8), a.dp(14))
                    background = ripple(s.onSurface, null, rounded(Color.WHITE, a.dpf(14f)))
                    isClickable = true
                    setOnClickListener {
                        act.onClick()
                        close()
                    }
                }
                r.addView(a.icon(act.icon, color, 22))
                r.addView(a.text(act.label, Ty.bodyLarge, color, 1), lp(0, WRAP, 1f).apply { marginStart = a.dp(14) })
                col.addView(r, lp(MATCH, WRAP))
            }
        }
        content.addView(col, flp(MATCH, WRAP))
    }
}

/**
 * A small profile from the bottom: the picture in the middle, the name, and for the room's owner
 * the channel's picture, name and description.
 */
class RoomProfileSheet(private val a: V3Activity, ch: Channel, uid: String, name: String) : MgSheet(a) {
    init {
        val owner = uid == RoomEngine.owner && RoomEngine.hostAsChannel
        val col = a.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(a.dp(24), a.dp(4), a.dp(24), a.dp(28))
        }
        val shown = if (owner) ch.title else name
        // The owner: the channel's current picture (by its key, so a changed picture is never the old copy).
        val key = if (owner) ch.photoKey else (RoomEngine.seats.firstOrNull { it.uid == uid }?.photo ?: RoomEngine.people[uid]?.photo ?: "")
        val pic = AvatarView(a, shown.ifEmpty { "?" }, 104, if (owner && key.isEmpty()) ch.photoPath else null)
        col.addView(pic, lp(a.dp(104), a.dp(104)))
        if (key.isNotEmpty()) RoomPics.into(a, key, pic)
        col.addView(a.text(if (uid == RoomEngine.me && !owner) Tx6.roomYou else shown, Ty.titleLarge, s.onSurface, 2).apply { gravity = Gravity.CENTER },
            lp(WRAP, WRAP).apply { topMargin = a.dp(14) })
        if (owner) {
            col.addView(a.text(Tx6.roomHostTag, Ty.labelLarge, s.accent, 1).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = a.dp(4) })
            val about = ch.about.trim()
            col.addView(a.text(about.ifEmpty { Tx6.roomNoBio }, Ty.bodyMedium, s.onSurfaceVariant, 8).apply { gravity = Gravity.CENTER },
                lp(MATCH, WRAP).apply { topMargin = a.dp(12) })
        }
        // The account's ID (its number), small at the bottom, with copy.
        val pid = RoomEngine.pids[uid].orEmpty()
        if (pid.isNotEmpty()) {
            val idRow = a.row().apply {
                gravity = Gravity.CENTER
                setPadding(a.dp(12), a.dp(6), a.dp(8), a.dp(6))
                background = ripple(s.onSurface, rounded(s.surfaceContainerHigh, a.dpf(14f)), rounded(Color.WHITE, a.dpf(14f)))
                isClickable = true
                setOnClickListener { a.copyNote(pid, Tx6.pidCopied) }
            }
            idRow.addView(a.text("ID  $pid", Ty.labelMedium, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LTR })
            idRow.addView(SvgIcon(a, Icons20.COPY, s.onSurfaceVariant), lp(a.dp(16), a.dp(16)).apply { marginStart = a.dp(8) })
            col.addView(idRow, lp(WRAP, WRAP).apply { topMargin = a.dp(18) })
        }
        content.addView(col, flp(MATCH, WRAP))
    }
}

/** A microphone, drawn (with a slash when off). */
class MicGlyph(ctx: Context, color: Int) : View(ctx) {
    var color = color
        set(v) { field = v; invalidate() }
    var off = false
        set(v) {
            if (field == v) return
            field = v
            slashAnim?.cancel()
            slashAnim = null
            val to = if (v) 1f else 0f
            // v46: the line across the mic draws itself in (and wipes away) instead of jumping.
            if (!isAttachedToWindow || width == 0) {
                slash = to
                invalidate()
                return
            }
            slashAnim = ValueAnimator.ofFloat(slash, to).apply {
                duration = 220
                interpolator = android.view.animation.DecelerateInterpolator(1.6f)
                addUpdateListener { slash = it.animatedValue as Float; invalidate() }
                start()
            }
        }
    private var slash = 0f
    private var slashAnim: ValueAnimator? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun onDetachedFromWindow() {
        slashAnim?.cancel()
        slashAnim = null
        slash = if (off) 1f else 0f
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val sz = minOf(w, h)
        val ox = (w - sz) / 2f
        val oy = (h - sz) / 2f
        p.color = color
        p.style = Paint.Style.FILL
        c.drawRoundRect(ox + sz * 0.36f, oy + sz * 0.08f, ox + sz * 0.64f, oy + sz * 0.6f, sz * 0.14f, sz * 0.14f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = sz * 0.08f
        c.drawArc(ox + sz * 0.22f, oy + sz * 0.26f, ox + sz * 0.78f, oy + sz * 0.72f, 0f, 180f, false, p)
        c.drawLine(ox + sz * 0.5f, oy + sz * 0.72f, ox + sz * 0.5f, oy + sz * 0.88f, p)
        c.drawLine(ox + sz * 0.36f, oy + sz * 0.9f, ox + sz * 0.64f, oy + sz * 0.9f, p)
        if (slash > 0.01f) {
            val x0 = ox + sz * 0.16f
            val y0 = oy + sz * 0.12f
            c.drawLine(x0, y0, x0 + sz * 0.68f * slash, y0 + sz * 0.76f * slash, p)
        }
    }
}

/* ======================================================================================
 * The channel message left when a room ends (same bubble as the other messages)
 * ====================================================================================== */

object CallText {
    fun of(ctx: Context, json: String): String {
        val o = try { JSONObject(json) } catch (e: Throwable) { return Tx6.callEnded }
        val start = java.util.Date(o.optLong("start") * 1000L)
        val end = java.util.Date(o.optLong("end") * 1000L)
        val df = android.text.format.DateFormat.getMediumDateFormat(ctx)
        val tf = android.text.format.DateFormat.getTimeFormat(ctx)
        return Tx6.callEnded + (if (o.optString("type") == "pass") " · " + Tx6.roomPassShort else "") + "\n" +
            String.format(Locale.US, Tx6.callInfo, RoomText.dur(o.optLong("dur")), o.optInt("peak")) + "\n" +
            String.format(Locale.US, Tx6.callWhen, df.format(start), tf.format(start), tf.format(end))
    }
}

/** Puts an emoji (normal, or Passkal's animated one) at the cursor of a write box. */
object EmojiInsert {
    fun into(input: EditText, e: String) {
        val t = input.text ?: return
        val a = minOf(input.selectionStart.coerceAtLeast(0), input.selectionEnd.coerceAtLeast(0))
        val b = maxOf(input.selectionStart.coerceAtLeast(0), input.selectionEnd.coerceAtLeast(0))
        val piece = if (PkStore.isId(e)) PkStore.fallback(e) else e
        if (t.length - (b - a) + piece.length > Limits.MESSAGE) return
        t.replace(a, b, piece)
        if (PkStore.isId(e) && t.getSpans(0, t.length, PkSpan::class.java).size < 40) {
            t.setSpan(PkSpan(e, piece), a, a + piece.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}

