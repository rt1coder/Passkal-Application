// Monogram's loading indicator (Material 3 Expressive LoadingIndicator): a rotating shape that morphs
// burst -> cookie -> pentagon -> pill -> sunny -> cookie -> oval. 20dp in buttons, 48dp contained.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min

class LoadingIndicator(
    ctx: Context,
    private var color: Int,
    /** Contained = filled [containerColor] circle behind the shape (MonogramLoadingContained). */
    private val containerColor: Int? = null,
) : View(ctx) {
    // lobes, depth of the lobes, stretch (pill / oval)
    private val shapes = arrayOf(
        floatArrayOf(10f, 0.13f, 0f),  // soft burst
        floatArrayOf(9f, 0.08f, 0f),   // cookie 9
        floatArrayOf(5f, 0.10f, 0f),   // pentagon
        floatArrayOf(2f, 0.00f, 0.32f), // pill
        floatArrayOf(8f, 0.06f, 0f),   // sunny
        floatArrayOf(4f, 0.12f, 0f),   // cookie 4
        floatArrayOf(2f, 0.00f, 0.12f), // oval
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private var index = 0
    private var morph = 0f
    private var turn = 0f
    private var animator: ValueAnimator? = null

    fun setColor(value: Int) {
        color = value
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isShown) start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    /** Runs only while it can be seen (also when a parent is shown or hidden). */
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow && isShown) start() else stop()
    }

    private fun stop() {
        animator?.cancel()
        animator = null
    }

    private fun start() {
        if (animator != null) return
        // One step = 650ms: the shape morphs with an overshoot while the whole thing turns.
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 650
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            var last = 0f
            addUpdateListener {
                val t = it.animatedValue as Float
                if (t < last) index = (index + 1) % shapes.size
                last = t
                morph = spring(t)
                turn = (turn + 3.2f + 6f * (1f - t)) % 360f
                invalidate()
            }
            start()
        }
    }

    /** Fast start with a small overshoot, like the expressive spatial spring. */
    private fun spring(t: Float): Float {
        val x = (t / 0.85f).coerceAtMost(1f)
        val s = 1.4f
        val y = x - 1f
        return y * y * ((s + 1) * y + s) + 1f
    }

    private fun radius(shape: FloatArray, a: Double): Double {
        val lobes = shape[0].toDouble()
        val depth = shape[1].toDouble()
        val stretch = shape[2].toDouble()
        val wave = 1.0 + depth * Math.cos(lobes * a)
        val ellipse = 1.0 - stretch * (1.0 - Math.abs(Math.cos(a)))
        return wave * ellipse
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val full = min(w, h) / 2f
        containerColor?.let {
            paint.color = it
            canvas.drawCircle(cx, cy, full, paint)
        }
        // Active indicator: 38/48 of the container, a little smaller again when contained.
        val base = full * (if (containerColor != null) 0.62f else 0.86f) / 1.13f
        val from = shapes[index]
        val to = shapes[(index + 1) % shapes.size]
        path.reset()
        val steps = 96
        for (i in 0..steps) {
            val a = 2.0 * Math.PI * i / steps
            val r = radius(from, a) + (radius(to, a) - radius(from, a)) * morph
            val rr = (base * r).toFloat()
            val x = cx + rr * Math.cos(a).toFloat()
            val y = cy + rr * Math.sin(a).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        paint.color = color
        canvas.save()
        canvas.rotate(turn, cx, cy)
        canvas.drawPath(path, paint)
        canvas.restore()
    }
}
