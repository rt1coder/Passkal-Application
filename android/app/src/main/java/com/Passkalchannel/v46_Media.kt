// v46: small visual pieces for the media screens (design round).
//  - SeekFlash46: the feedback for a double tap on the video (a soft light on that side, moving arrows
//    and how far it jumped; taps that keep coming add up).
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * Drawn over the whole video, never takes a touch (taps go on to the video underneath).
 * [show] lights the left or right side; called again on the same side while it shows, the
 * seconds add up and the light stays.
 */
class SeekFlash46(ctx: Context) : View(ctx) {
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Ty.face(600)
        textSize = ctx.dpf(14f)
        setShadowLayer(ctx.dpf(4f), 0f, 0f, 0x66000000)
    }
    private val tri = Path()
    private var right = false
    private var total = 0
    private var text = ""
    private var fade = 0f
    private var t = 0f
    private var anim: ValueAnimator? = null
    private var holdUntil = 0L

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** [right]: the side that was tapped (the arrows point that way), [seconds]: how far this tap jumped. */
    fun show(right: Boolean, seconds: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        val streak = anim != null && this.right == right && now < holdUntil
        this.right = right
        total = if (streak) total + seconds else seconds
        // The arrows already say which way; the words say how far (no sign, so it reads well in Arabic too).
        text = Tx46d.seconds(total)
        holdUntil = now + 800
        announceForAccessibility(text)
        if (anim == null) {
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 900
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { step(it.animatedValue as Float) }
                start()
            }
        }
        invalidate()
    }

    private fun step(v: Float) {
        t = v
        val now = android.os.SystemClock.uptimeMillis()
        fade = if (now < holdUntil) minOf(1f, fade + 0.2f) else fade - 0.08f
        if (fade <= 0f) {
            fade = 0f
            anim?.cancel()
            anim = null
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        fade = 0f
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        if (fade <= 0f || width == 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        // A wide, soft half-circle coming out of that edge.
        val r = maxOf(w * 0.42f, h * 0.55f)
        val cx = if (right) w + r * 0.35f else -r * 0.35f
        glow.color = Color.argb((46 * fade).toInt(), 255, 255, 255)
        c.drawCircle(cx, h / 2f, r, glow)
        // Three arrows lighting up one after another, pointing the way it jumped.
        val mid = if (right) w - r * 0.32f else r * 0.32f
        val s = context.dpf(7f)
        val gap = s * 1.5f
        val dir = if (right) 1f else -1f
        for (i in 0 until 3) {
            val lit = ((t * 3f - i + 3f) % 3f).let { if (it < 1f) 1f - it else 0f }
            arrow.alpha = (255 * fade * (0.35f + 0.65f * lit)).toInt()
            val x = mid + (i - 1) * gap * dir
            val y = h / 2f - s * 1.2f
            tri.reset()
            tri.moveTo(x - s / 2f * dir, y - s / 2f)
            tri.lineTo(x + s / 2f * dir, y)
            tri.lineTo(x - s / 2f * dir, y + s / 2f)
            tri.close()
            c.drawPath(tri, arrow)
        }
        label.alpha = (255 * fade).toInt()
        c.drawText(text, mid, h / 2f + s * 1.6f + label.textSize * 0.5f, label)
    }
}
