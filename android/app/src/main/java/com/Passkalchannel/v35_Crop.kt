// v35 Crop: the free crop frame of the video editor. The whole frame is shown; you drag a corner, a side or the
// middle of the box, and the part inside is kept. No ready-made shapes.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.abs

class FreeCropView(ctx: Context) : View(ctx) {
    private val content = RectF()
    private val r = floatArrayOf(0f, 0f, 1f, 1f)
    private val dim = Paint().apply { color = 0xB8000000.toInt() }
    var onChange: ((FloatArray) -> Unit)? = null
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = ctx.dpf(1.5f)
    }
    private val thirds = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x66FFFFFF
        strokeWidth = ctx.dpf(0.8f)
    }
    private val corner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = ctx.dpf(3.5f)
        strokeCap = Paint.Cap.ROUND
    }
    private var drag = 0
    private var lx = 0f
    private var ly = 0f
    private var anim: ValueAnimator? = null
    private val box = RectF()

    fun setContent(c: RectF) {
        content.set(c)
        invalidate()
    }

    fun rect(): FloatArray = r.copyOf()

    fun setRect(v: FloatArray, animate: Boolean) {
        anim?.cancel()
        if (!animate) {
            for (i in 0..3) r[i] = v[i]
            invalidate()
            return
        }
        val from = r.copyOf()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                for (i in 0..3) r[i] = from[i] + (v[i] - from[i]) * t
                invalidate()
                onChange?.invoke(r)
            }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        if (content.width() <= 0f || content.height() <= 0f) return
        val w = content.width()
        val h = content.height()
        box.set(content.left + r[0] * w, content.top + r[1] * h, content.left + r[2] * w, content.top + r[3] * h)
        // Outside the box: darker.
        c.drawRect(content.left, content.top, content.right, box.top, dim)
        c.drawRect(content.left, box.bottom, content.right, content.bottom, dim)
        c.drawRect(content.left, box.top, box.left, box.bottom, dim)
        c.drawRect(box.right, box.top, content.right, box.bottom, dim)
        // Thirds, the frame, and the four corners.
        for (k in 1..2) {
            val x = box.left + box.width() * k / 3f
            val y = box.top + box.height() * k / 3f
            c.drawLine(x, box.top, x, box.bottom, thirds)
            c.drawLine(box.left, y, box.right, y, thirds)
        }
        c.drawRect(box, edge)
        val len = minOf(context.dpf(22f), box.width() / 3f, box.height() / 3f)
        val o = corner.strokeWidth / 2f
        c.drawLine(box.left - o, box.top - o, box.left + len, box.top - o, corner)
        c.drawLine(box.left - o, box.top - o, box.left - o, box.top + len, corner)
        c.drawLine(box.right + o, box.top - o, box.right - len, box.top - o, corner)
        c.drawLine(box.right + o, box.top - o, box.right + o, box.top + len, corner)
        c.drawLine(box.left - o, box.bottom + o, box.left + len, box.bottom + o, corner)
        c.drawLine(box.left - o, box.bottom + o, box.left - o, box.bottom - len, corner)
        c.drawLine(box.right + o, box.bottom + o, box.right - len, box.bottom + o, corner)
        c.drawLine(box.right + o, box.bottom + o, box.right + o, box.bottom - len, corner)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (content.width() <= 0f) return false
        val w = content.width()
        val h = content.height()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                anim?.cancel()
                val x = e.x
                val y = e.y
                val bl = content.left + r[0] * w
                val bt = content.top + r[1] * h
                val br = content.left + r[2] * w
                val bb = content.top + r[3] * h
                val near = context.dpf(28f)
                val inY = y > bt - near && y < bb + near
                val inX = x > bl - near && x < br + near
                drag = 0
                if (inY && abs(x - bl) < near) drag = drag or LEFT
                if (inY && abs(x - br) < near && abs(x - br) < abs(x - bl)) drag = (drag and LEFT.inv()) or RIGHT
                if (inX && abs(y - bt) < near) drag = drag or TOP
                if (inX && abs(y - bb) < near && abs(y - bb) < abs(y - bt)) drag = (drag and TOP.inv()) or BOTTOM
                if (drag == 0 && x > bl && x < br && y > bt && y < bb) drag = MOVE
                if (drag == 0) return false
                lx = x
                ly = y
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (drag == 0) return false
                val dx = (e.x - lx) / w
                val dy = (e.y - ly) / h
                lx = e.x
                ly = e.y
                val min = 0.12f
                if (drag == MOVE) {
                    val mx = dx.coerceIn(-r[0], 1f - r[2])
                    val my = dy.coerceIn(-r[1], 1f - r[3])
                    r[0] += mx; r[2] += mx; r[1] += my; r[3] += my
                } else {
                    if (drag and LEFT != 0) r[0] = (r[0] + dx).coerceIn(0f, r[2] - min)
                    if (drag and RIGHT != 0) r[2] = (r[2] + dx).coerceIn(r[0] + min, 1f)
                    if (drag and TOP != 0) r[1] = (r[1] + dy).coerceIn(0f, r[3] - min)
                    if (drag and BOTTOM != 0) r[3] = (r[3] + dy).coerceIn(r[1] + min, 1f)
                }
                invalidate()
                onChange?.invoke(r)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                drag = 0
                onChange?.invoke(r)
                return true
            }
        }
        return drag != 0
    }

    private companion object {
        const val LEFT = 1
        const val TOP = 2
        const val RIGHT = 4
        const val BOTTOM = 8
        const val MOVE = 16
    }
}
