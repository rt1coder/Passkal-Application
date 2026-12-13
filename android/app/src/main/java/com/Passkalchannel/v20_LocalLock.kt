package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.View
import android.view.animation.LinearInterpolator
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

object LocalPin {
    private const val TRIES = 3
    private const val BLOCK_MS = 30 * 60_000L

    sealed class Res {
        object Ok : Res()
        class Wrong(val left: Int) : Res()
        class Blocked(val until: Long) : Res()
        object Missing : Res()
    }

    private fun uid(ctx: Context) = Session.key(ctx)
    private fun tag(ctx: Context) = Hash6.sha256(("pin|" + uid(ctx)).toByteArray()).take(20)
    private fun alias(ctx: Context) = "passkal_pin_" + tag(ctx)
    private fun vName(ctx: Context) = "pin_v_" + tag(ctx)
    private fun sName(ctx: Context) = "pin_s_" + tag(ctx)

    private fun hmacKey(ctx: Context, create: Boolean): SecretKey? {
        if (Build.VERSION.SDK_INT < 23) return null
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(alias(ctx), null) as? SecretKey) ?: if (!create) null else newKey(ctx)
        } catch (e: Throwable) {
            Watch.caught(e, "v20_LocalLock.kt:key")
            null
        }
    }

    /**
     * v35: the key lives in the phone's StrongBox chip when it has one (Android 9+, a separate secure chip),
     * otherwise in the usual hardware keystore. Either way it never leaves the hardware.
     */
    private fun newKey(ctx: Context): SecretKey {
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
                    init(KeyGenParameterSpec.Builder(alias(ctx), KeyProperties.PURPOSE_SIGN).setIsStrongBoxBacked(true).build())
                    generateKey()
                }
            } catch (e: Throwable) {
                // No StrongBox on this phone (or it refused this key type): the normal keystore below.
            }
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias(ctx), KeyProperties.PURPOSE_SIGN).build())
            generateKey()
        }
    }

    private fun mac(ctx: Context, code: String, create: Boolean): String? {
        val k = hmacKey(ctx, create) ?: return null
        return try {
            val m = Mac.getInstance("HmacSHA256")
            m.init(k)
            Base64.encodeToString(m.doFinal(("lock|" + uid(ctx) + "|" + code).toByteArray()), Base64.NO_WRAP)
        } catch (e: Throwable) {
            Watch.caught(e, "v20_LocalLock.kt:mac")
            null
        }
    }

    fun has(ctx: Context): Boolean = Session.loggedIn(ctx) && Vault.get(ctx, vName(ctx)) != null && hmacKey(ctx, false) != null

    fun save(ctx: Context, code: String) {
        val v = mac(ctx, code, true) ?: return
        Vault.put(ctx, vName(ctx), v)
        state(ctx, 0, 0L)
    }

    fun clear(ctx: Context) {
        Vault.put(ctx, vName(ctx), null)
        Vault.put(ctx, sName(ctx), null)
        try {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias(ctx))
        } catch (e: Throwable) {
        }
    }

    private fun state(ctx: Context, fails: Int, until: Long) {
        Vault.put(ctx, sName(ctx), JSONObject().put("f", fails).put("u", until).toString())
    }

    private fun readState(ctx: Context): Pair<Int, Long> {
        val o = try { JSONObject(Vault.get(ctx, sName(ctx)) ?: "{}") } catch (e: Throwable) { JSONObject() }
        return o.optInt("f", 0) to o.optLong("u", 0L)
    }

    /** The server says this account is blocked (wrong codes on any phone, also before a reinstall). */
    fun blockUntil(ctx: Context, until: Long) {
        if (until > System.currentTimeMillis()) state(ctx, 0, until)
    }

    fun blockedUntil(ctx: Context): Long {
        val (_, u) = readState(ctx)
        return if (u > System.currentTimeMillis()) u else 0L
    }

    fun check(ctx: Context, code: String): Res {
        val stored = Vault.get(ctx, vName(ctx)) ?: return Res.Missing
        val (fails0, until) = readState(ctx)
        val now = System.currentTimeMillis()
        if (until > now) return Res.Blocked(until)
        val got = mac(ctx, code, false) ?: return Res.Missing
        if (constEq(got, stored)) {
            if (fails0 != 0 || until != 0L) state(ctx, 0, 0L)
            return Res.Ok
        }
        val fails = (if (until != 0L) 0 else fails0) + 1
        // v35: the server counts this wrong code too (a reinstall can't reset the count).
        LockFails.add(ctx, 1)
        if (fails >= TRIES) {
            val u = now + BLOCK_MS
            state(ctx, 0, u)
            return Res.Blocked(u)
        }
        state(ctx, fails, 0L)
        return Res.Wrong(TRIES - fails)
    }

    private fun constEq(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var r = 0
        for (i in a.indices) r = r or (a[i].code xor b[i].code)
        return r == 0
    }
}

object LockSync {
    private val main = Handler(Looper.getMainLooper())
    @Volatile var pending: String? = null
        private set
    private var delay = 2000L
    private var busy = false

    fun start(ctx: Context, code: String) {
        pending = code
        delay = 2000L
        send(ctx.applicationContext)
    }

    fun cancel() {
        pending = null
        main.removeCallbacksAndMessages(null)
    }

    private fun send(app: Context) {
        val code = pending ?: return
        if (busy) return
        busy = true
        val uid = Session.key(app)
        Api.call(app, "POST", "/v1/lock/unlock", JSONObject().put("pin", code)) { r ->
            busy = false
            if (pending != code) return@call
            val d = r.data
            when {
                r.ok && d != null -> {
                    pending = null
                    Tokens.set(app, uid, d.optString("access"), d.optLong("ttl", 600), null)
                    LockGate.serverOpened()
                }
                r.code == 0 || r.error == "network" || r.code >= 500 -> {
                    main.postDelayed({ send(app) }, delay)
                    delay = (delay * 2).coerceAtMost(30_000L)
                }
                r.error == "wrong_pin" -> {
                    pending = null
                    LocalPin.clear(app)
                    LockGate.forceLock(app)
                }
                r.error == "lock_blocked" -> {
                    pending = null
                    LockGate.forceLock(app)
                }
                else -> {
                    main.postDelayed({ send(app) }, delay)
                    delay = (delay * 2).coerceAtMost(30_000L)
                }
            }
        }
    }
}

class Shimmer(ctx: Context, private val base: Int, private val glow: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var phase = 0f
    var radius = ctx.dpf(8f)
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1150
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim.start()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        r.set(0f, 0f, width.toFloat(), height.toFloat())
        paint.color = base
        c.drawRoundRect(r, radius, radius, paint)
        val w = width.toFloat()
        val x = -w + phase * w * 2.2f
        shine.shader = LinearGradient(x, 0f, x + w * 0.6f, 0f, intArrayOf(0x00FFFFFF and glow, glow, 0x00FFFFFF and glow), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, radius, radius, shine)
    }
}

object Skeleton {
    fun colors(s: Mg): Pair<Int, Int> = s.surfaceContainerHigh to alpha(s.onSurface, 0.07f)

    fun bar(a: BaseActivity, s: Mg, w: Int, h: Int, round: Float = a.dpf(6f)): Shimmer {
        val (b, g) = colors(s)
        return Shimmer(a, b, g).apply { radius = round; layoutParams = lp(w, h) }
    }

    fun circle(a: BaseActivity, s: Mg, size: Int): Shimmer {
        val (b, g) = colors(s)
        return Shimmer(a, b, g).apply { radius = size / 2f; layoutParams = lp(size, size) }
    }

    fun row(a: BaseActivity, s: Mg): View {
        val row = a.row().apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(a.dp(16), a.dp(10), a.dp(16), a.dp(10))
        }
        row.addView(circle(a, s, a.dp(52)))
        val col = a.column()
        col.addView(bar(a, s, a.dp(140), a.dp(14)))
        col.addView(bar(a, s, MATCH, a.dp(12)).apply { (layoutParams as android.widget.LinearLayout.LayoutParams).topMargin = a.dp(10) })
        row.addView(col, lp(0, WRAP, 1f).apply { marginStart = a.dp(14) })
        return row
    }

    fun list(a: BaseActivity, s: Mg, n: Int = 9): View {
        val col = a.column().apply { setBackgroundColor(s.surface); isClickable = true }
        col.addView(View(a), lp(MATCH, a.dp(64)))
        repeat(n) { col.addView(row(a, s)) }
        return col
    }

    fun bubbles(a: BaseActivity, s: Mg, n: Int = 5): View {
        val col = a.column().apply { setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(12)) }
        repeat(n) { i ->
            val wide = if (i % 2 == 0) a.dp(250) else a.dp(190)
            col.addView(bar(a, s, wide, a.dp(if (i % 3 == 0) 120 else 54), a.dpf(14f)), lp(wide, a.dp(if (i % 3 == 0) 120 else 54)).apply { topMargin = a.dp(10) })
        }
        return col
    }
}
