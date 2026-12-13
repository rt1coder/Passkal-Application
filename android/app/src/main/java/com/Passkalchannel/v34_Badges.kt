// v34: the gold badge for verified accounts too (next to the name in comments and on profiles), a
// channel that removed you answers with the "no-no" finger without being opened, and the finger
// itself drawn like a real ☝🏻 (light skin, shading, nail, knuckles) wagging left and right.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** ☝🏻 drawn by hand (no emoji font): it shakes "no" around the wrist, the sleeve in the app's colour. */
class HandNo(ctx: Context, private val sleeve: Int) : View(ctx) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFFB97A4E.toInt()
    }
    private val soft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0x66B97A4E
    }
    private val path = Path()
    private val r = RectF()
    private var angle = 0f
    private var shift = 0f
    private var anim: ValueAnimator? = null
    private var shaderFor = -1

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                val w = sin(t * 2.0 * PI).toFloat()
                angle = w * 17f
                shift = w * 0.04f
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
        if (s <= 0f) return
        val u = s / 100f
        val ox = (width - s) / 2f + shift * s
        val oy = (height - s) / 2f
        if (shaderFor != width) {
            shaderFor = width
            fill.shader = null
        }
        edge.strokeWidth = 2.6f * u
        soft.strokeWidth = 1.8f * u
        c.save()
        c.translate(ox, oy)
        c.rotate(angle, 50f * u, 96f * u)

        // Sleeve.
        fill.shader = null
        fill.color = sleeve
        r.set(31f * u, 86f * u, 69f * u, 100f * u)
        c.drawRoundRect(r, 4f * u, 4f * u, fill)
        fill.color = 0x33000000
        c.drawRect(31f * u, 86f * u, 69f * u, 89f * u, fill)

        val skin = LinearGradient(0f, 8f * u, 0f, 90f * u, 0xFFFFE3C4.toInt(), 0xFFF2C298.toInt(), Shader.TileMode.CLAMP)

        // The fist (palm and the three folded fingers).
        fill.shader = skin
        path.reset()
        path.moveTo(30f * u, 58f * u)
        path.cubicTo(30f * u, 50f * u, 36f * u, 46f * u, 44f * u, 46f * u)
        path.lineTo(64f * u, 46f * u)
        path.cubicTo(73f * u, 46f * u, 76f * u, 52f * u, 75f * u, 58f * u)
        path.cubicTo(78f * u, 62f * u, 78f * u, 68f * u, 75f * u, 71f * u)
        path.cubicTo(78f * u, 75f * u, 77f * u, 81f * u, 72f * u, 84f * u)
        path.cubicTo(70f * u, 88f * u, 64f * u, 90f * u, 58f * u, 90f * u)
        path.lineTo(42f * u, 90f * u)
        path.cubicTo(34f * u, 90f * u, 30f * u, 84f * u, 30f * u, 76f * u)
        path.close()
        c.drawPath(path, fill)
        c.drawPath(path, edge)
        // The creases between the folded fingers.
        c.drawLine(58f * u, 58f * u, 74f * u, 58f * u, soft)
        c.drawLine(58f * u, 70f * u, 75f * u, 70f * u, soft)
        c.drawLine(58f * u, 81f * u, 72f * u, 81f * u, soft)

        // The index finger, up.
        path.reset()
        path.moveTo(38f * u, 52f * u)
        path.lineTo(38f * u, 16f * u)
        path.cubicTo(38f * u, 8f * u, 52f * u, 8f * u, 52f * u, 16f * u)
        path.lineTo(52f * u, 52f * u)
        path.close()
        c.drawPath(path, fill)
        c.drawPath(path, edge)
        // Its knuckle lines and the nail.
        c.drawLine(41f * u, 30f * u, 49f * u, 30f * u, soft)
        c.drawLine(41f * u, 33f * u, 48f * u, 33f * u, soft)
        fill.shader = null
        fill.color = 0xFFFFF1E4.toInt()
        r.set(40.5f * u, 11.5f * u, 49.5f * u, 22f * u)
        c.drawRoundRect(r, 4.5f * u, 4.5f * u, fill)
        soft.color = 0x55B97A4E
        c.drawRoundRect(r, 4.5f * u, 4.5f * u, soft)
        soft.color = 0x66B97A4E

        // The thumb, across the front.
        fill.shader = skin
        path.reset()
        path.moveTo(31f * u, 64f * u)
        path.cubicTo(34f * u, 58f * u, 48f * u, 56f * u, 58f * u, 59f * u)
        path.cubicTo(64f * u, 61f * u, 64f * u, 68f * u, 58f * u, 69f * u)
        path.cubicTo(50f * u, 70f * u, 40f * u, 71f * u, 33f * u, 73f * u)
        path.close()
        c.drawPath(path, fill)
        c.drawPath(path, edge)
        // A little light on the fist.
        fill.shader = null
        fill.color = 0x40FFFFFF
        r.set(34f * u, 76f * u, 52f * u, 86f * u)
        c.drawOval(r, fill)
        c.restore()
    }
}

/** Opening a channel: one that removed you answers right away (the finger), without opening. */
object ChannelGate {
    fun open(a: V3Activity, ch: Channel) {
        if (ChBan.has(a, ch.id)) {
            BannedSheet(a, ChBan.title(a, ch.id).ifEmpty { ch.title }).show()
            return
        }
        a.open(V3ChannelActivity::class.java, ch.id)
    }
}

/** The gold badge after a verified person's name (comments, profiles). */
object VerifiedMark {
    fun add(row: LinearLayout, ctx: Context, sizeDp: Int) {
        val b = OfficialBadge(ctx)
        row.addView(b, LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp)).apply {
            marginStart = ctx.dp(4)
            gravity = Gravity.CENTER_VERTICAL
        })
    }
}
