// v16: 2F key, the app lock. A 4-digit code (digits 1-9) that only the server knows (as a hash).
// The server decides everything: a locked session gets "423 locked" for every request, and only the
// right code (checked on the server, 3 tries then 30 minutes) opens it, for as long as the app is on
// screen: the server keeps it open 5 minutes after the last sign of life (the app sends one every 2
// minutes while it's open). Away 5 minutes or more = the code again. The phone only draws the
// screens: the lock screen, setting / changing the code, the lock button, and self-destruct.
// No fingerprint, no face: the code only. No way back if it's forgotten, and it can't be removed.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/* ======================================================================================
 * What the phone remembers (only to draw screens; the server checks for real)
 * ====================================================================================== */

object LockState {
    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v16_lock_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)

    fun on(ctx: Context): Boolean = Session.loggedIn(ctx) && p(ctx).getBoolean("on", false)
    fun allowed(ctx: Context): Boolean = p(ctx).getBoolean("f2k", false)

    fun fromServer(ctx: Context, on: Boolean, allowed: Boolean, away: Long = -1L) {
        p(ctx).edit().putBoolean("on", on).putBoolean("f2k", allowed || on).apply()
        if (away >= 0) setAway(ctx, away)
    }

    val AWAY = longArrayOf(5 * 60_000L, 10 * 60_000L, 5 * 3600_000L, 0L)

    /** Auto-lock after this long away (0 = off: only the lock button). The server keeps the same number and decides. */
    fun away(ctx: Context): Long = p(ctx).getLong("away", 5 * 60_000L).takeIf { it in AWAY } ?: 5 * 60_000L

    fun setAway(ctx: Context, ms: Long) {
        if (ms in AWAY) p(ctx).edit().putLong("away", ms).apply()
    }

    fun awayLabel(ms: Long): String = when (ms) {
        10 * 60_000L -> Tx6.lockAway10m
        5 * 3600_000L -> Tx6.lockAway5h
        0L -> Tx6.lockAwayOff
        else -> Tx6.lockAway5m
    }

    fun pickAway(a: V3Activity, done: (Long) -> Unit) {
        val cur = away(a)
        // v35: the app's own sheet, and the choice takes effect at once (the server follows; on a refusal it goes back).
        Pick35.show(a, Tx6.lockAwayRow, AWAY.map { awayLabel(it) }, AWAY.indexOf(cur).coerceAtLeast(0)) { i ->
            val ms = AWAY[i]
            if (ms == cur) return@show
            setAway(a, ms)
            done(ms)
            Api.call(a, "POST", "/v1/lock/away", JSONObject().put("ms", ms)) { r ->
                if (!r.ok) {
                    setAway(a, cur)
                    done(cur)
                    a.errorNote(Cloud.message(r.error ?: "network"))
                }
            }
        }
    }

    fun setOn(ctx: Context) {
        p(ctx).edit().putBoolean("on", true).putBoolean("f2k", true).apply()
    }

    /** Signed in with the key and the server says this account is locked: explain it on the lock screen. */
    fun loginLocked(ctx: Context, uid: String) {
        ctx.getSharedPreferences("passkal_v16_lock_" + uid.take(16), Context.MODE_PRIVATE).edit()
            .putBoolean("on", true).putBoolean("f2k", true).putBoolean("login", true).apply()
    }

    fun loginNotice(ctx: Context): Boolean = Session.loggedIn(ctx) && p(ctx).getBoolean("login", false)

    fun clearLogin(ctx: Context) {
        if (p(ctx).contains("login")) p(ctx).edit().remove("login").apply()
    }
}

/* ======================================================================================
 * The gate: shows the lock screen on top of whatever screen is open
 * ====================================================================================== */

object LockGate {
    /** Locked on this phone right now (starts locked when the app opens, if the lock is on). */
    @Volatile var locked = true
        private set
    private var started = 0
    private var external = false
    private var top: java.lang.ref.WeakReference<BaseActivity>? = null
    private val main = Handler(Looper.getMainLooper())
    private val unlockListeners = ArrayList<java.lang.ref.WeakReference<() -> Unit>>()

    fun onUnlock(f: () -> Unit) {
        unlockListeners.add(java.lang.ref.WeakReference(f))
    }

    /** A screen came to the front. */
    fun resumed(a: BaseActivity) {
        top = java.lang.ref.WeakReference(a)
        if (!LockState.on(a)) return hide(a, false)
        if (!coldChecked) {
            coldChecked = true
            val p = a.getSharedPreferences("passkal_v20_gate", Context.MODE_PRIVATE)
            val away = p.getLong("away", 0L)
            manual = p.getBoolean("manual", false)
            if (!p.getBoolean("manual", false) && away > 0 && !awayOver(a, System.currentTimeMillis() - away)) {
                locked = false
                awayAt = away
            }
        }
        // Back after 5 minutes or more away: locked (the server says the same; it decides).
        if (!locked && awayAt > 0 && awayOver(a, System.currentTimeMillis() - awayAt)) locked = true
        awayAt = 0L
        if (locked) show(a) else {
            hide(a, false)
            beat(a)
        }
    }

    /** Away long enough to lock? (the chosen auto-lock time; "off" never). A clock moved back counts as over. */
    private fun awayOver(ctx: Context, gone: Long): Boolean {
        if (gone < 0) return true
        val ms = LockState.away(ctx)
        return ms > 0 && gone >= ms
    }
    private var awayAt = 0L
    private var coldChecked = false
    @Volatile var manual = false
        private set

    private fun remember(ctx: Context, away: Long) {
        ctx.getSharedPreferences("passkal_v20_gate", Context.MODE_PRIVATE).edit().putLong("away", away).putBoolean("manual", manual).apply()
    }

    /** While the app is on screen and open: "still here" every 2 minutes keeps the server's lease. */
    private fun beat(ctx: Context) {
        main.removeCallbacks(beatLoop)
        beatCtx = ctx.applicationContext
        main.post(beatLoop)
    }

    private var beatCtx: Context? = null
    private val beatLoop: Runnable = object : Runnable {
        override fun run() {
            val c = beatCtx ?: return
            if (locked || started == 0 || !LockState.on(c)) return
            val uid = Session.key(c)
            Api.call(c, "POST", "/v1/lock/alive", JSONObject()) { r ->
                val d = r.data
                if (r.ok && d != null && d.optString("access").isNotEmpty()) Tokens.set(c, uid, d.optString("access"), d.optLong("ttl", 300), null)
                // No answer (network): try again soon, so the 5 minutes never run out while you're in the app.
                if (!r.ok && (r.code == 0 || r.code >= 500)) { main.removeCallbacks(this); main.postDelayed(this, 10_000L) }
            }
            main.postDelayed(this, 60_000L)
        }
    }

    fun started() {
        started++
        external = false
    }

    /** The app left the screen: lock at once (not when we opened the photo picker or similar). */
    fun stopped(a: BaseActivity) {
        started = (started - 1).coerceAtLeast(0)
        if (started == 0 && !external && LockState.on(a)) {
            // Left the app: one last "still here" (the 5 minutes count from now), then nothing.
            awayAt = System.currentTimeMillis()
            remember(a, if (locked) 0L else awayAt)
            main.removeCallbacks(beatLoop)
            if (!locked) {
                val c = a.applicationContext
                val uid = Session.key(c)
                Api.call(c, "POST", "/v1/lock/alive", JSONObject()) { r ->
                    val d = r.data
                    if (r.ok && d != null && d.optString("access").isNotEmpty()) Tokens.set(c, uid, d.optString("access"), d.optLong("ttl", 300), null)
                }
            }
        }
    }

    /** We're opening another app's screen (gallery, camera, files): coming back isn't "leaving". */
    fun expectExternal() {
        external = true
    }

    /** Lock button / leaving: the server closes this session too, then the lock screen. */
    fun lockNow(a: Context, show: Boolean = true) {
        locked = true
        manual = true
        LockSync.cancel()
        remember(a, 0L)
        val app = a.applicationContext
        val uid = Session.key(app)
        Api.call(app, "POST", "/v1/lock/lock", JSONObject()) { r ->
            val d = r.data
            if (locked && r.ok && d != null && d.optString("access").isNotEmpty()) Tokens.set(app, uid, d.optString("access"), d.optLong("ttl", 600), null)
        }
        if (show) top?.get()?.let { show(it) }
    }

    /** The server said "locked" (another phone set the lock, or signing in with the key). */
    fun hit(ctx: Context, startedAt: Long = 0L) {
        if (!locked && LockSync.pending != null) return
        // An answer to a request sent before the lock was opened: old news.
        if (LockClock.stale(startedAt)) return
        LockState.setOn(ctx)
        locked = true
        main.post { top?.get()?.let { show(it) } }
    }

    fun unlockedLocal(code: String) {
        val t = top?.get() ?: return
        LockClock.opened()
        LockSync.start(t, code)
        locked = false
        manual = false
        awayAt = 0L
        remember(t, 0L)
        LockState.clearLogin(t)
        hide(t, true)
        Overlays.restoreAll()
        unlockListeners.removeAll { it.get() == null }
        unlockListeners.toList().forEach { it.get()?.invoke() }
    }

    fun serverOpened() {
        LockClock.opened()
        if (locked) return
        top?.get()?.let {
            beat(it)
            Cloud.sync(it, force = true)
        }
    }

    fun forceLock(ctx: Context) {
        locked = true
        main.post { top?.get()?.let { show(it) } }
    }

    fun unlocked() {
        LockClock.opened()
        locked = false
        manual = false
        awayAt = 0L
        top?.get()?.let { remember(it, 0L) }
        top?.get()?.let { LockState.clearLogin(it) }
        top?.get()?.let { beat(it) }
        top?.get()?.let {
            hide(it, true)
            Cloud.sync(it, force = true)
        }
        Overlays.restoreAll()
        unlockListeners.removeAll { it.get() == null }
        unlockListeners.toList().forEach { it.get()?.invoke() }
    }

    private fun decor(a: Activity): FrameLayout? = a.window?.decorView as? FrameLayout
    private val secureBefore = java.util.WeakHashMap<Activity, Boolean>()
    private val softBefore = java.util.WeakHashMap<Activity, Int>()

    private fun restoreSoft(a: BaseActivity) {
        val m = softBefore.remove(a) ?: return
        a.window?.setSoftInputMode(m)
    }

    private fun show(a: BaseActivity) {
        if (a.isFinishing) return
        // v35: nothing of the app stays usable above the lock (sheets, menus, dialogs, editors).
        Overlays.hideAll()
        val d = decor(a) ?: return
        if (d.findViewWithTag<View>(LockScreen.TAG) != null) return
        // No screenshots or recents preview of the lock screen (put back as it was when it opens).
        val w = a.window
        val had = w != null && (w.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0
        // v44: unless "Block screenshots" is off in settings (then the lock screen is like the rest).
        if (ShotGuard.all(a)) w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        secureBefore[a] = had
        // The keyboard never shows over (or squeezes) the lock: it is hidden, and held hidden until the lock opens.
        if (w != null) {
            if (!softBefore.containsKey(a)) softBefore[a] = w.attributes.softInputMode
            w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        }
        try {
            a.currentFocus?.clearFocus()
            (a.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.hideSoftInputFromWindow(d.windowToken, 0)
        } catch (e: Throwable) {}
        val ls = LockScreen(a)
        d.addView(ls, FrameLayout.LayoutParams(MATCH, MATCH))
        ls.isFocusableInTouchMode = true
        ls.requestFocus()
    }

    private fun hide(a: BaseActivity, animate: Boolean) {
        val d = decor(a) ?: return
        val v = d.findViewWithTag<View>(LockScreen.TAG) ?: return
        if (secureBefore.remove(a) == false) a.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        restoreSoft(a)
        if (!animate) return d.removeView(v)
        val sk = Skeleton.list(a, a.s)
        sk.tag = "passkal_unlock_skeleton"
        d.addView(sk, d.indexOfChild(v), FrameLayout.LayoutParams(MATCH, MATCH))
        // The only animation of the lock: opening, onto a skeleton that melts into the real screen.
        v.animate().alpha(0f).scaleX(1.08f).scaleY(1.08f).setDuration(240)
            .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).withEndAction { d.removeView(v) }.start()
        sk.animate().alpha(0f).setStartDelay(520).setDuration(260).withEndAction { d.removeView(sk) }.start()
    }

    /** Back while locked: the app goes to the background, nothing behind the lock opens. */
    fun back(a: Activity): Boolean {
        val d = decor(a) ?: return false
        if (d.findViewWithTag<View>(LockScreen.TAG) == null) return false
        a.moveTaskToBack(true)
        return true
    }
}

/* ======================================================================================
 * The keypad: 4 round dots, digits 1-9 in circles, delete. Drawn in one view.
 * ====================================================================================== */

class PinPad(ctx: Context, private val s: Mg, private val onDone: (String) -> Unit) : View(ctx) {
    private val digits = StringBuilder()
    var enabled2 = true
        set(v) { field = v; invalidate() }
    private var error = false
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = ctx.dpf(28f); isFakeBoldText = false }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ctx.dpf(2f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    // v36: the keypad shrinks to fit the free height (small phones, big fonts, the red notice card), so "0" is never cut off.
    private val baseKey = ctx.dpf(72f)
    private val baseGap = ctx.dpf(20f)
    private val baseDots = ctx.dpf(56f)
    private var key = baseKey
    private var gap = baseGap
    private var dotsH = baseDots
    private var pressed = -1
    private val r = RectF()

    fun clear(error: Boolean) {
        digits.setLength(0)
        this.error = error
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val natural = baseDots + baseKey * 4 + baseGap * 3
        var sc = 1f
        if (MeasureSpec.getMode(h) != MeasureSpec.UNSPECIFIED) {
            // Free height minus a small breathing gap (the system bars are already left out by the screen holding the pad).
            val avail = MeasureSpec.getSize(h) - context.dpf(12f)
            if (avail > 0f) sc = (avail / natural).coerceIn(0.4f, 1f)
        }
        key = baseKey * sc
        gap = baseGap * sc
        dotsH = baseDots * sc
        numPaint.textSize = context.dpf(28f) * sc
        setMeasuredDimension((key * 3 + gap * 2).toInt(), (dotsH + key * 4 + gap * 3).toInt())
    }

    private fun keyRect(i: Int): RectF {
        // i: 0..8 = digits 1..9, 10 = digit 0 (last row, middle), 11 = delete (last row, right)
        val col = i % 3
        val row = i / 3
        val rtl = false // keypads are never mirrored
        val c = if (rtl) 2 - col else col
        val x = c * (key + gap)
        val y = dotsH + row * (key + gap)
        return RectF(x, y, x + key, y + key)
    }

    override fun onDraw(c: Canvas) {
        // Dots
        val dr = context.dpf(7f)
        val cx0 = width / 2f - 3 * context.dpf(14f)
        for (i in 0 until 4) {
            val cx = cx0 + i * context.dpf(28f)
            val cy = dotsH / 2f - context.dpf(6f)
            if (i < digits.length) {
                dotPaint.style = Paint.Style.FILL
                dotPaint.color = if (error) s.error else s.onSurface
            } else {
                dotPaint.style = Paint.Style.STROKE
                dotPaint.strokeWidth = context.dpf(1.6f)
                dotPaint.color = if (error) s.error else s.outline
            }
            c.drawCircle(cx, cy, dr, dotPaint)
        }
        // Keys
        numPaint.color = if (enabled2) s.onSurface else s.outline
        for (i in 0 until 9) {
            val k = keyRect(i)
            keyPaint.color = if (i == pressed) s.surfaceContainerHighest else s.surfaceContainerHigh
            c.drawCircle(k.centerX(), k.centerY(), key / 2f, keyPaint)
            val y = k.centerY() - (numPaint.ascent() + numPaint.descent()) / 2f
            c.drawText((i + 1).toString(), k.centerX(), y, numPaint)
        }
        val z = keyRect(10)
        keyPaint.color = if (pressed == 10) s.surfaceContainerHighest else s.surfaceContainerHigh
        c.drawCircle(z.centerX(), z.centerY(), key / 2f, keyPaint)
        c.drawText("0", z.centerX(), z.centerY() - (numPaint.ascent() + numPaint.descent()) / 2f, numPaint)
        // Delete
        val d = keyRect(11)
        if (pressed == 11) {
            keyPaint.color = s.surfaceContainerHigh
            c.drawCircle(d.centerX(), d.centerY(), key / 2f, keyPaint)
        }
        linePaint.color = if (enabled2) s.onSurfaceVariant else s.outline
        val w = context.dpf(22f)
        val h = context.dpf(15f)
        val left = d.centerX() - w / 2f
        val top = d.centerY() - h / 2f
        val path = Path().apply {
            moveTo(left, d.centerY())
            lineTo(left + h * 0.55f, top)
            lineTo(left + w, top)
            lineTo(left + w, top + h)
            lineTo(left + h * 0.55f, top + h)
            close()
        }
        c.drawPath(path, linePaint)
        val xc = left + w * 0.62f
        val e = context.dpf(3.5f)
        c.drawLine(xc - e, d.centerY() - e, xc + e, d.centerY() + e, linePaint)
        c.drawLine(xc - e, d.centerY() + e, xc + e, d.centerY() - e, linePaint)
    }

    private fun hit(x: Float, y: Float): Int {
        for (i in 0 until 9) if (keyRect(i).contains(x, y)) return i
        if (keyRect(10).contains(x, y)) return 10
        if (keyRect(11).contains(x, y)) return 11
        return -1
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!enabled2) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = hit(e.x, e.y); invalidate() }
            MotionEvent.ACTION_UP -> {
                val k = hit(e.x, e.y)
                if (k == pressed && k >= 0) press(k)
                pressed = -1
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = -1; invalidate() }
        }
        return true
    }

    private fun press(k: Int) {
        performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        if (k == 11) {
            if (digits.isNotEmpty()) digits.setLength(digits.length - 1)
            error = false
            return
        }
        if (digits.length >= 4) return
        error = false
        digits.append(if (k == 10) 0 else k + 1)
        if (digits.length == 4) {
            val code = digits.toString()
            // Straight in when it's right: no "OK" button.
            postDelayed({ onDone(code) }, 90)
        }
    }
}

/* ======================================================================================
 * The lock screen (covers the whole app)
 * ====================================================================================== */

class LockScreen(private val a: BaseActivity) : FrameLayout(a) {
    companion object {
        const val TAG = "passkal_lock_screen"
        /** Classic padlock (Material "lock", 24x24 fill path), drawn plain on the lock screen. */
        const val PADLOCK = "M18,8h-1V6c0,-2.76 -2.24,-5 -5,-5S7,3.24 7,6v2H6c-1.1,0 -2,0.9 -2,2v10c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V10c0,-1.1 -0.9,-2 -2,-2zM9,6c0,-1.66 1.34,-3 3,-3s3,1.34 3,3v2H9V6zM12,17c-1.1,0 -2,-0.9 -2,-2s0.9,-2 2,-2 2,0.9 2,2 -0.9,2 -2,2z"
    }
    private val s = a.s
    private val title = a.text(Tx6.lockEnter, Ty.titleLarge, s.onSurface, 1).apply { gravity = Gravity.CENTER }
    private val note = a.text("", Ty.bodyMedium, s.onSurfaceVariant, 2).apply { gravity = Gravity.CENTER }
    private val pad = PinPad(a, s) { tryCode(it) }
    private val body = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
    private val offline = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL; visibility = View.GONE }
    private val main = Handler(Looper.getMainLooper())
    private var busy = false

    // v36: this screen is added to the window itself, so it runs under the status bar and the navigation bar.
    // Pad it by exactly the part of those bars that overlaps it, so the logo (top) and the 0 key (bottom) are never hidden.
    private fun keepOutOfBars() {
        if (android.os.Build.VERSION.SDK_INT < 23 || width <= 0 || height <= 0) return
        val w = rootWindowInsets ?: return
        val loc = IntArray(2)
        getLocationInWindow(loc)
        val top = (w.systemWindowInsetTop - loc[1]).coerceAtLeast(0)
        val bottom = (w.systemWindowInsetBottom - (rootView.height - (loc[1] + height))).coerceAtLeast(0)
        if (paddingTop != top || paddingBottom != bottom) setPadding(0, top, 0, bottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (changed) post { keepOutOfBars() }
    }

    init {
        tag = TAG
        setBackgroundColor(s.surface)
        isClickable = true
        isFocusable = true
        // v36: a classic padlock, plain (no tinted box), in the theme's accent colour.
        body.addView(SvgIcon(a, PADLOCK, s.accent), lp(a.dp(44), a.dp(44)))
        body.addView(a.text("2F key", Ty.labelLarge, s.accent, 1), lp(WRAP, WRAP).apply { topMargin = a.dp(12) })
        // Just signed in on this phone: say why there's a code (red, above the keypad).
        if (LockState.loginNotice(a)) {
            val card = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
                background = stroke(a.dpf(18f), a.dp(1), alpha(s.error, 0.45f), alpha(s.error, 0.12f))
            }
            card.addView(FrameLayout(a).apply {
                background = oval(s.error)
                addView(LockGlyph(a, Color.WHITE).apply { closed = 1f }, flp(a.dp(18), a.dp(18), Gravity.CENTER))
            }, lp(a.dp(34), a.dp(34)))
            val texts = a.column()
            texts.addView(a.text(Tx6.lockLoginTitle, Ty.titleSmall, s.error, 1))
            texts.addView(a.text(Tx6.lockLoginBody, Ty.bodySmall, s.onSurface))
            card.addView(texts, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
            body.addView(card, lp(MATCH, WRAP).apply { setMargins(a.dp(24), a.dp(14), a.dp(24), 0) })
            card.alpha = 0f
            card.translationY = -a.dpf(8f)
            card.animate().alpha(1f).translationY(0f).setDuration(320).start()
            // A small shake so it's noticed.
            card.postDelayed({ card.animate().translationX(a.dpf(6f)).setDuration(60).withEndAction {
                card.animate().translationX(-a.dpf(6f)).setDuration(80).withEndAction { card.animate().translationX(0f).setDuration(60).start() }.start()
            }.start() }, 420)
        }
        body.addView(title, lp(WRAP, WRAP).apply { topMargin = a.dp(4) })
        body.addView(note, lp(MATCH, WRAP).apply { topMargin = a.dp(6); setMargins(a.dp(32), a.dp(6), a.dp(32), 0) })
        body.addView(pad, lp(WRAP, WRAP).apply { topMargin = a.dp(24) })
        addView(body, flp(MATCH, WRAP, Gravity.CENTER))
        // No internet: the code can only be checked by the server.
        offline.addView(a.text(Tx6.lockOfflineTitle, Ty.titleLarge, s.onSurface, 2).apply { gravity = Gravity.CENTER })
        offline.addView(a.text(Tx6.lockOfflineBody, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER },
            lp(MATCH, WRAP).apply { setMargins(a.dp(32), a.dp(8), a.dp(32), a.dp(24)) })
        offline.addView(a.filledButton(Tx6.lockOpenSettings, s, 48) {
            try { a.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } catch (e: Throwable) {
                try { a.startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (x: Throwable) {}
            }
        }, lp(WRAP, a.dp(48)))
        offline.addView(a.tonalButton(Tx6.lockRetry, null, s, 48) { check() }, lp(WRAP, a.dp(48)).apply { topMargin = a.dp(12) })
        addView(offline, flp(MATCH, WRAP, Gravity.CENTER))
        check()
    }

    /** Ask the server how things stand (blocked? online?). */
    private fun check() {
        val local = LocalPin.has(a)
        if (local) {
            showOffline(false)
            LocalPin.blockedUntil(a).takeIf { it > 0 }?.let { blocked(it) }
        }
        Api.call(a, "POST", "/v1/lock/status", JSONObject()) { r ->
            if (!isAttachedToWindow && parent == null) return@call
            if (r.code == 0 || r.error == "network") return@call showOffline(!local)
            showOffline(false)
            val d = r.data ?: return@call
            if (r.ok && !d.optBoolean("on", true)) {
                LocalPin.clear(a)
                return@call LockGate.unlocked()
            }
            // The server still has this session open (back within 5 minutes): no code needed, unless the lock button was used.
            if (r.ok && !d.optBoolean("locked", true) && !LockGate.manual) return@call LockGate.unlocked()
            if (d.optBoolean("blocked")) {
                LocalPin.blockUntil(a, d.optLong("until"))
                blocked(d.optLong("until"))
            }
        }
        LockFails.send(a.applicationContext)
    }

    private fun showOffline(on: Boolean) {
        offline.visibility = if (on) View.VISIBLE else View.GONE
        body.visibility = if (on) View.GONE else View.VISIBLE
    }

    private fun tryCode(code: String) {
        if (busy) return
        if (LocalPin.has(a)) {
            when (val res = LocalPin.check(a, code)) {
                is LocalPin.Res.Ok -> {
                    note.text = ""
                    return LockGate.unlockedLocal(code)
                }
                is LocalPin.Res.Wrong -> {
                    pad.clear(true)
                    note.setTextColor(s.error)
                    note.text = String.format(Locale.US, Tx6.lockWrong, res.left)
                    return
                }
                is LocalPin.Res.Blocked -> {
                    pad.clear(true)
                    return blocked(res.until)
                }
                else -> {}
            }
        }
        busy = true
        pad.enabled2 = false
        Api.call(a, "POST", "/v1/lock/unlock", JSONObject().put("pin", code)) { r ->
            busy = false
            pad.enabled2 = true
            val d = r.data
            when {
                r.ok && d != null -> {
                    Tokens.set(a, Session.key(a), d.optString("access"), d.optLong("ttl", 600), null)
                    note.text = ""
                    LocalPin.save(a, code)
                    LockGate.unlocked()
                }
                r.code == 0 || r.error == "network" -> { pad.clear(false); showOffline(true) }
                r.error == "wrong_pin" -> {
                    pad.clear(true)
                    note.setTextColor(s.error)
                    note.text = String.format(Locale.US, Tx6.lockWrong, d?.optInt("left") ?: 0)
                }
                r.error == "lock_blocked" -> { pad.clear(true); blocked(d?.optLong("until") ?: 0L) }
                else -> { pad.clear(true); note.setTextColor(s.error); note.text = Tx6.errGeneric }
            }
        }
    }

    private fun blocked(until: Long) {
        pad.enabled2 = false
        note.setTextColor(s.error)
        val t = android.text.format.DateFormat.getTimeFormat(a).format(java.util.Date(until))
        note.text = String.format(Locale.US, Tx6.lockBlocked, t)
        val wait = until - System.currentTimeMillis()
        main.postDelayed({
            pad.enabled2 = true
            pad.clear(false)
            note.setTextColor(s.onSurfaceVariant)
            note.text = ""
        }, wait.coerceIn(1000L, 31 * 60_000L))
    }
}

/* ======================================================================================
 * Setting / changing the code
 * ====================================================================================== */

class V16LockSetupActivity : V3Activity() {
    private var step = 0 // 0 = current code (change only), 1 = new, 2 = repeat
    private var old = ""
    private var first = ""
    private lateinit var title: TextView
    private lateinit var note: TextView
    private lateinit var pad: PinPad
    private val changing get() = LockState.on(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text("2F key", Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        root.addView(bar)
        val col = column().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(16), dp(24), dp(16), dp(24)) }
        title = text("", Ty.titleLarge, s.onSurface, 1).apply { gravity = Gravity.CENTER }
        note = text("", Ty.bodyMedium, s.onSurfaceVariant, 3).apply { gravity = Gravity.CENTER }
        pad = PinPad(this, s) { entered(it) }
        col.addView(title)
        col.addView(note, lp(MATCH, WRAP).apply { setMargins(dp(24), dp(8), dp(24), 0) })
        col.addView(pad, lp(WRAP, WRAP).apply { topMargin = dp(28) })
        root.addView(col, lp(MATCH, 0, 1f))
        setScreen(root)
        step = if (changing) 0 else 1
        draw()
        if (!changing) warn()
    }

    /** Before the first code: no way back, and it can't be turned off. */
    private fun warn() {
        Confirm35.show(this, s, Tx6.lockWarnTitle, Tx6.lockWarnBody, Tx6.lockWarnOk, Txt.close, danger = false, onNo = { finish() }, cancelable = false) {}
    }

    private fun draw(err: String = "") {
        title.text = when (step) { 0 -> Tx6.lockCurrent; 1 -> Tx6.lockNew; else -> Tx6.lockRepeat }
        note.setTextColor(if (err.isEmpty()) s.onSurfaceVariant else s.error)
        note.text = err.ifEmpty { if (step == 1) Tx6.lockHint else "" }
    }

    private fun entered(code: String) {
        when (step) {
            0 -> verifyOld(code)
            1 -> { first = code; step = 2; pad.clear(false); draw() }
            else -> {
                if (code != first) {
                    step = 1
                    pad.clear(true)
                    return draw(Tx6.lockMismatch)
                }
                save(code)
            }
        }
    }

    /** The current code is checked right away (by the server); the old version only found out at the very end. */
    private fun verifyOld(code: String) {
        pad.enabled2 = false
        Api.call(this, "POST", "/v1/lock/verify", JSONObject().put("pin", code)) { r ->
            if (isFinishing) return@call
            pad.enabled2 = true
            when {
                r.ok -> {
                    old = code
                    step = 1
                    pad.clear(false)
                    draw()
                }
                r.error == "wrong_pin" -> {
                    pad.clear(true)
                    draw(String.format(Locale.US, Tx6.lockWrong, r.data?.optInt("left") ?: 0))
                }
                r.error == "lock_blocked" -> {
                    pad.clear(true)
                    val t = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(r.data?.optLong("until") ?: 0L))
                    draw(String.format(Locale.US, Tx6.lockBlocked, t))
                }
                else -> { pad.clear(true); draw(Cloud.message(r.error ?: "network")) }
            }
        }
    }

    private fun save(code: String) {
        pad.enabled2 = false
        val body = JSONObject().put("pin", code)
        if (changing) body.put("old", old)
        Api.call(this, "POST", "/v1/lock/set", body) { r ->
            if (isFinishing) return@call
            pad.enabled2 = true
            when {
                r.ok -> {
                    LockState.setOn(this)
                    LocalPin.save(this, code)
                    note(Tx6.lockSaved)
                    finish()
                }
                r.error == "wrong_pin" -> {
                    step = 0
                    pad.clear(true)
                    draw(String.format(Locale.US, Tx6.lockWrong, r.data?.optInt("left") ?: 0))
                }
                r.error == "lock_blocked" -> {
                    pad.clear(true)
                    val t = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(r.data?.optLong("until") ?: 0L))
                    draw(String.format(Locale.US, Tx6.lockBlocked, t))
                }
                else -> { pad.clear(true); draw(Cloud.message(r.error ?: "network")) }
            }
        }
    }
}

/* ======================================================================================
 * Self-destruct (settings sheet)
 * ====================================================================================== */

object SelfDestruct {
    val DAYS = intArrayOf(0, 7, 30, 90, 180)

    fun label(days: Int): String = when (days) {
        7 -> Tx6.sdWeek
        30 -> Tx6.sdMonth
        90 -> Tx6.sd3
        180 -> Tx6.sd6
        else -> Tx6.sdOff
    }

    fun load(ctx: Context, done: (Int) -> Unit) {
        Api.call(ctx, "POST", "/v1/me/selfdestruct/get", JSONObject()) { r -> done(if (r.ok) r.data?.optInt("days") ?: 0 else -1) }
    }

    fun pick(a: V3Activity, current: Int, done: (Int) -> Unit) {
        // v35: the app's own sheet; the choice shows at once, and goes back if the server refuses it.
        Pick35.show(a, Tx6.sdTitle, DAYS.map { label(it) }, DAYS.indexOf(current).coerceAtLeast(0)) { i ->
            val days = DAYS[i]
            if (days == current) return@show
            done(days)
            Api.call(a, "POST", "/v1/me/selfdestruct/set", JSONObject().put("days", days)) { r ->
                if (r.ok) a.note(if (days == 0) Tx6.sdStopped else Tx6.sdOnNote)
                else {
                    done(current)
                    a.errorNote(Cloud.message(r.error ?: "network"))
                }
            }
        }
    }
}

/* ======================================================================================
 * The lock (drawn): body + shackle; [closed] 0 = open, 1 = closed
 * ====================================================================================== */

class LockGlyph(ctx: Context, private val color: Int) : View(ctx) {
    var closed = 1f
        set(v) { field = v; invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = min(w, h)
        val ox = (w - s) / 2f
        val oy = (h - s) / 2f
        fill.color = color
        stroke.color = color
        stroke.strokeWidth = s * 0.11f
        // Body
        r.set(ox + s * 0.18f, oy + s * 0.46f, ox + s * 0.82f, oy + s * 0.92f)
        c.drawRoundRect(r, s * 0.1f, s * 0.1f, fill)
        // Shackle: rises and turns open
        val lift = (1f - closed) * s * 0.16f
        c.save()
        c.translate(0f, -lift)
        if (closed < 1f) c.rotate(-(1f - closed) * 18f, ox + s * 0.68f, oy + s * 0.46f)
        r.set(ox + s * 0.32f, oy + s * 0.12f, ox + s * 0.68f, oy + s * 0.5f)
        val path = Path().apply {
            moveTo(ox + s * 0.32f, oy + s * 0.48f)
            lineTo(ox + s * 0.32f, oy + s * 0.31f)
            arcTo(r, 180f, 180f, false)
            lineTo(ox + s * 0.68f, oy + s * 0.48f)
        }
        c.drawPath(path, stroke)
        c.restore()
        // Keyhole
        fill.color = 0x55000000
        c.drawCircle(ox + s * 0.5f, oy + s * 0.66f, s * 0.055f, fill)
    }

    fun animateTo(target: Float, then: () -> Unit = {}) {
        ValueAnimator.ofFloat(closed, target).apply {
            duration = 280
            interpolator = if (target > closed) PathInterpolator(0.4f, 0f, 0.2f, 1f) else OvershootInterpolator(2f)
            addUpdateListener { closed = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) = then()
            })
            start()
        }
    }
}

/** The lock button on the chats screen: tap = the shackle closes, then the app locks. */
fun V3Activity.lockButton(): FrameLayout {
    val glyph = LockGlyph(this, s.onSurfaceVariant).apply { closed = 0f }
    val btn = FrameLayout(this).apply {
        background = ripple(s.onSurface, null, oval(android.graphics.Color.WHITE))
        isClickable = true
        contentDescription = Tx6.lockButton
        addView(glyph, flp(dp(22), dp(22), Gravity.CENTER))
        setOnClickListener {
            isEnabled = false
            glyph.animateTo(1f) {
                LockGate.lockNow(this@lockButton)
                isEnabled = true
            }
        }
    }
    // Opening the app again: the shackle springs open.
    LockGate.onUnlock { glyph.closed = 1f; glyph.animateTo(0f) }
    btn.tag = glyph
    return btn
}

/* ======================================================================================
 * The yellow badge of the official Passkal channel (a round rosette with a check)
 * ====================================================================================== */

class OfficialBadge(ctx: Context) : View(ctx) {
    private val gold = 0xFFF5B301.toInt()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gold }
    private val check = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = 0xFFFFFFFF.toInt()
    }
    private var spin = 0f
    private var tick = 1f
    private val path = Path()

    /** Other colours (over a picture: a white seal with a black check). */
    fun tint(fillColor: Int, checkColor: Int) {
        fill.color = fillColor
        check.color = checkColor
        invalidate()
    }

    /** Turns once and draws its check (the profile); elsewhere it stays still. */
    fun play() {
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener {
                val t = it.animatedValue as Float
                spin = 360f * t
                tick = ((t - 0.45f) / 0.55f).coerceIn(0f, 1f)
                scaleX = 0.7f + 0.3f * min(1f, t * 2f)
                scaleY = scaleX
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        // Rosette: a circle with 12 soft bumps.
        path.reset()
        val n = 12
        val ro = s * 0.5f
        val ri = s * 0.42f
        for (i in 0..n * 2) {
            val a = Math.toRadians((i * 180.0 / n) + spin)
            val rr = if (i % 2 == 0) ro else ri
            val x = cx + (rr * cos(a)).toFloat()
            val y = cy + (rr * sin(a)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        fill.pathEffect = android.graphics.CornerPathEffect(s * 0.08f)
        c.drawPath(path, fill)
        // Check, drawn in.
        if (tick <= 0f) return
        check.strokeWidth = s * 0.1f
        val p1x = cx - s * 0.17f; val p1y = cy + s * 0.01f
        val p2x = cx - s * 0.04f; val p2y = cy + s * 0.14f
        val p3x = cx + s * 0.2f; val p3y = cy - s * 0.12f
        val first = (tick / 0.4f).coerceAtMost(1f)
        c.drawLine(p1x, p1y, p1x + (p2x - p1x) * first, p1y + (p2y - p1y) * first, check)
        if (tick > 0.4f) {
            val second = ((tick - 0.4f) / 0.6f).coerceIn(0f, 1f)
            c.drawLine(p2x, p2y, p2x + (p3x - p2x) * second, p2y + (p3y - p2y) * second, check)
        }
    }
}
