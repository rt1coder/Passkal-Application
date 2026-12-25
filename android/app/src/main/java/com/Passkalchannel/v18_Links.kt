// v18: links from outside the app, and channels whose owner banned you.
//  - passkal://c/<name> and https://passkalcom.web.app/c/<name> (or /c/+<code>) open that channel
//    in the app (V18LinkActivity hands the link to the home screen; it works after signing in too).
//  - A channel's owner can ban you: the channel shows "You were removed from <name>" with a wagging
//    finger, and you can't read or join it again until they lift it (the server checks every time).
package com.Passkalchannel

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import java.util.Locale
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/* ======================================================================================
 * Opening the app from a link
 * ====================================================================================== */

/** A channel link waiting for the home screen (kept until it opens, also through sign-in). */
object PendingLink {
    private var part: String? = null

    /** The channel part of a link: "name" or "+code" (null when it isn't a Passkal channel link); v37: a post link is "p:<code>". */
    fun partOf(uri: android.net.Uri?): String? {
        if (uri == null) return null
        PostLinks.code(uri.toString())?.let { return "p:$it" }
        val raw = when (uri.scheme?.lowercase(Locale.US)) {
            "passkal" -> if (uri.host.equals("c", true)) uri.path.orEmpty().trim('/') else null
            "https", "http" -> if ((uri.host.equals("passkal.cc.cd", true) || uri.host.equals("passkalcom.web.app", true)) && uri.path.orEmpty().startsWith("/c/")) uri.path!!.removePrefix("/c/").trim('/') else null
            else -> null
        } ?: return null
        val p = android.net.Uri.decode(raw).removePrefix("@")
        return if (Regex("^(\\+[A-Za-z0-9]{8,32}|[A-Za-z][A-Za-z0-9_]{4,14})$").matches(p)) p else null
    }

    fun set(p: String) {
        part = p
    }

    /** The home screen (signed in, unlocked) opens it once. */
    fun take(): String? {
        val p = part
        part = null
        return p
    }
}

/**
 * Declared in the manifest with the link filters (see MANIFEST_ADD.xml). Opens nothing itself:
 * hands the link over and goes to the app's normal start (home when signed in, else sign-in).
 */
class V18LinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            PendingLink.partOf(intent?.data)?.let { PendingLink.set(it) }
            val next = if (Session.loggedIn(this)) Intent(this, V3HomeActivity::class.java) else Intent(this, PasskalActivity::class.java)
            next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            startActivity(next)
        } catch (e: Throwable) {
            Watch.caught(e, "v18_Links.kt:link")
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}

/* ======================================================================================
 * Banned from a channel by its owner (what this phone remembers; the server decides)
 * ====================================================================================== */

object ChBan {
    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v18_chban_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)
    var lastTitle = ""

    fun has(ctx: Context, id: Long): Boolean = p(ctx).contains("c$id")
    fun title(ctx: Context, id: Long): String = p(ctx).getString("c$id", "").orEmpty()

    /** The server said "channel_banned": out of your list, and its posts leave this phone. */
    fun mark(ctx: Context, ch: Channel, title: String) {
        val app = ctx.applicationContext
        p(app).edit().putString("c${ch.id}", title.ifEmpty { ch.title }).apply()
        ChannelPrefs.setJoinedHere(app, ch, false)
        ch.preview = true
        ch.posts.clear()
        ch.lastText = ""
        ch.unread = 0
        ch.version++
        Demo.save(app)
    }

    /** The server let you read it again (the owner lifted the ban). */
    fun clear(ctx: Context, id: Long) {
        if (has(ctx, id)) p(ctx).edit().remove("c$id").apply()
    }
}

/** A hand with the index finger up, wagging left and right ("no, no"). Drawn, no image. */
class WagFinger(ctx: Context, private val color: Int, private val skin: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val r = RectF()
    private var angle = 0f
    private var anim: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1100
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                angle = (sin(t * 2.0 * PI) * 16.0).toFloat()
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        val cx = width / 2f
        val base = height * 0.9f
        // The hand turns around the wrist.
        c.save()
        c.rotate(angle, cx, base)
        val u = s / 100f
        p.color = skin
        line.color = color
        line.strokeWidth = 3.2f * u
        // Fist.
        r.set(cx - 22f * u, base - 46f * u, cx + 22f * u, base - 6f * u)
        c.drawRoundRect(r, 14f * u, 14f * u, p)
        c.drawRoundRect(r, 14f * u, 14f * u, line)
        // Index finger, up.
        r.set(cx - 9f * u, base - 92f * u, cx + 9f * u, base - 38f * u)
        c.drawRoundRect(r, 9f * u, 9f * u, p)
        c.drawRoundRect(r, 9f * u, 9f * u, line)
        // Folded fingers and the thumb.
        for (i in 0..2) {
            val y = base - 38f * u + i * 10f * u
            c.drawLine(cx + 2f * u, y, cx + 20f * u, y, line)
        }
        path.reset()
        path.moveTo(cx - 22f * u, base - 30f * u)
        path.quadTo(cx - 6f * u, base - 30f * u, cx - 2f * u, base - 22f * u)
        c.drawPath(path, line)
        // Nail.
        p.color = Color.WHITE
        p.alpha = 150
        r.set(cx - 5f * u, base - 88f * u, cx + 5f * u, base - 78f * u)
        c.drawRoundRect(r, 4f * u, 4f * u, p)
        p.alpha = 255
        c.restore()
    }
}

/** "You were removed from <name>": the wagging finger in a red circle, and why. */
class BannedView(ctx: Context, s: Mg, title: String) : FrameLayout(ctx) {
    init {
        val col = ctx.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ctx.dp(32), 0, ctx.dp(32), 0)
        }
        val disc = FrameLayout(ctx).apply { background = oval(alpha(s.error, 0.14f)) }
        val ring = View(ctx).apply { background = stroke(ctx.dpf(70f), ctx.dp(2), alpha(s.error, 0.45f)) }
        disc.addView(ring, flp(MATCH, MATCH))
        disc.addView(HandNo(ctx, s.primary), flp(ctx.dp(100), ctx.dp(100), Gravity.CENTER))
        col.addView(disc, lp(ctx.dp(140), ctx.dp(140)))
        col.addView(ctx.text(String.format(Locale.US, Tx6.chBannedTitle, title), Ty.titleLarge, s.onSurface).apply { gravity = Gravity.CENTER },
            lp(MATCH, WRAP).apply { topMargin = ctx.dp(18) })
        col.addView(ctx.text(Tx6.chBannedBody, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER },
            lp(MATCH, WRAP).apply { topMargin = ctx.dp(8) })
        addView(col, flp(MATCH, WRAP, Gravity.CENTER))
        // Comes in: the disc pops, the words rise.
        disc.scaleX = 0.5f
        disc.scaleY = 0.5f
        disc.alpha = 0f
        disc.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(520).setInterpolator(OvershootInterpolator(1.8f)).start()
        for (i in 1 until col.childCount) {
            val v = col.getChildAt(i)
            v.alpha = 0f
            v.translationY = ctx.dpf(14f)
            v.animate().alpha(1f).translationY(0f).setStartDelay(220L + i * 90L).setDuration(320).start()
        }
    }
}

/** The same message as a sheet (a link or a search led to a channel you're banned from). */
class BannedSheet(a: V3Activity, title: String) : MgSheet(a) {
    init {
        val col = a.column().apply { setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(20)) }
        col.addView(BannedView(a, s, title), lp(MATCH, a.dp(300)))
        col.addView(a.filledButton(Txt.close, s, 48) { close() }, lp(MATCH, a.dp(48)))
        content.addView(col, flp(MATCH, WRAP))
    }
}
