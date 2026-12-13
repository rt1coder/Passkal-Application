// Photo editor pieces (inspired by Telegram's crop tool and uCrop):
// CropView (pinch, pan, double tap, resize the frame, grid, straighten, 90° turns, aspect ratios,
// circle for profile photos, colour adjustments), RotationWheel (±45°) and MgSlider.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.util.TypedValue
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Colour adjustments, each -1..1 (0 = unchanged). */
class Adjustments {
    var brightness = 0f
    var contrast = 0f
    var saturation = 0f
    var warmth = 0f

    val isDefault: Boolean get() = brightness == 0f && contrast == 0f && saturation == 0f && warmth == 0f

    fun reset() {
        brightness = 0f
        contrast = 0f
        saturation = 0f
        warmth = 0f
    }

    fun filter(): ColorMatrixColorFilter? {
        if (isDefault) return null
        val m = ColorMatrix()
        m.setSaturation(1f + saturation)
        val c = 1f + contrast * 0.6f
        val t = 128f * (1f - c) + brightness * 70f
        m.postConcat(ColorMatrix(floatArrayOf(
            c, 0f, 0f, 0f, t,
            0f, c, 0f, 0f, t,
            0f, 0f, c, 0f, t,
            0f, 0f, 0f, 1f, 0f,
        )))
        val w = warmth * 0.12f
        m.postConcat(ColorMatrix(floatArrayOf(
            1f + w, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f - w, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )))
        return ColorMatrixColorFilter(m)
    }
}

class CropView(ctx: Context, private val accent: Int, val circle: Boolean) : View(ctx) {
    private var bmp: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x7F000000 }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB2FFFFFF.toInt(); style = Paint.Style.STROKE }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val m = Matrix()
    private val dimPath = Path()

    // Image state: centre position (view px), scale, rotation (degrees) = quarter turns + straighten.
    private var scale = 1f
    private var tx = 0f
    private var ty = 0f
    private var quarter = 0
    private var straighten = 0f
    private val turnDeg: Float get() = quarter * 90f + straighten

    /** Crop frame (view px) and the area it may use. */
    val crop = RectF()
    private val area = RectF()
    /** width / height, or null for free. */
    var aspect: Float? = if (circle) 1f else null
        private set

    val adjust = Adjustments()
    private var gridAlpha = 0f
    private var gridAnim: ValueAnimator? = null
    private var ready = false
    var onChanged: (() -> Unit)? = null

    private val bw get() = bmp?.width?.toFloat() ?: 1f
    private val bh get() = bmp?.height?.toFloat() ?: 1f

    fun setBitmap(b: Bitmap) {
        bmp = b
        ready = false
        if (width > 0 && height > 0) {
            val pad = context.dpf(16f)
            area.set(pad, pad, width - pad, height - pad)
            reset(animate = false)
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val pad = context.dpf(16f)
        area.set(pad, pad, w - pad, h - pad)
        if (!ready && bmp != null && w > 0) reset(animate = false)
    }

    /* ---------- geometry ---------- */

    /** The image's width / height as it currently looks (after quarter turns). */
    private fun visibleAspect(): Float = if (quarter % 2 == 0) bw / bh else bh / bw

    private fun fitRect(ratio: Float, into: RectF, out: RectF) {
        var w = into.width()
        var h = w / ratio
        if (h > into.height()) {
            h = into.height()
            w = h * ratio
        }
        out.set(into.centerX() - w / 2f, into.centerY() - h / 2f, into.centerX() + w / 2f, into.centerY() + h / 2f)
    }

    private class State(val scale: Float, val tx: Float, val ty: Float, val crop: RectF)

    /** Smallest change that makes the image cover the crop frame again (scale up, then slide). */
    private fun covered(sc: Float, x: Float, y: Float, c: RectF): State {
        var s1 = sc
        var x1 = x
        var y1 = y
        fun corners(): FloatArray {
            val mm = Matrix()
            mm.postTranslate(-bw / 2f, -bh / 2f)
            mm.postScale(s1, s1)
            mm.postRotate(turnDeg)
            mm.postTranslate(x1, y1)
            val ii = Matrix()
            mm.invert(ii)
            val pts = floatArrayOf(c.left, c.top, c.right, c.top, c.right, c.bottom, c.left, c.bottom)
            ii.mapPoints(pts)
            return pts
        }
        var p = corners()
        var minX = min(min(p[0], p[2]), min(p[4], p[6]))
        var maxX = max(max(p[0], p[2]), max(p[4], p[6]))
        var minY = min(min(p[1], p[3]), min(p[5], p[7]))
        var maxY = max(max(p[1], p[3]), max(p[5], p[7]))
        val need = max(1f, max((maxX - minX) / bw, (maxY - minY) / bh))
        if (need > 1.0001f) {
            val k = need
            x1 = c.centerX() + (x1 - c.centerX()) * k
            y1 = c.centerY() + (y1 - c.centerY()) * k
            s1 *= k
            p = corners()
            minX = min(min(p[0], p[2]), min(p[4], p[6]))
            maxX = max(max(p[0], p[2]), max(p[4], p[6]))
            minY = min(min(p[1], p[3]), min(p[5], p[7]))
            maxY = max(max(p[1], p[3]), max(p[5], p[7]))
        }
        val dx = when {
            minX < 0f -> -minX
            maxX > bw -> bw - maxX
            else -> 0f
        }
        val dy = when {
            minY < 0f -> -minY
            maxY > bh -> bh - maxY
            else -> 0f
        }
        if (dx != 0f || dy != 0f) {
            // Move the image by -L·d in view space (L = rotate · scale).
            val v = floatArrayOf(dx * s1, dy * s1)
            val r = Matrix()
            r.setRotate(turnDeg)
            r.mapVectors(v)
            x1 -= v[0]
            y1 -= v[1]
        }
        return State(s1, x1, y1, RectF(c))
    }

    /** Largest crop frame for the current aspect, centred, and the image scaled to match. */
    private fun filled(from: State): State {
        val target = RectF()
        fitRect(from.crop.width() / from.crop.height(), area, target)
        val k = target.width() / from.crop.width()
        val x = target.centerX() + (from.tx - from.crop.centerX()) * k
        val y = target.centerY() + (from.ty - from.crop.centerY()) * k
        return covered(from.scale * k, x, y, target)
    }

    private var anim: ValueAnimator? = null

    private fun animateTo(target: State, duration: Long = 300) {
        finishAnim()
        val s0 = scale
        val x0 = tx
        val y0 = ty
        val c0 = RectF(crop)
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener {
                val t = it.animatedValue as Float
                scale = s0 + (target.scale - s0) * t
                tx = x0 + (target.tx - x0) * t
                ty = y0 + (target.ty - y0) * t
                crop.set(
                    c0.left + (target.crop.left - c0.left) * t,
                    c0.top + (target.crop.top - c0.top) * t,
                    c0.right + (target.crop.right - c0.right) * t,
                    c0.bottom + (target.crop.bottom - c0.bottom) * t,
                )
                invalidate()
            }
            start()
        }
    }

    private fun current() = State(scale, tx, ty, RectF(crop))

    /** Stops a running move; a running 90° turn jumps to its end so the picture is never left half turned. */
    private fun finishAnim() {
        val a = anim ?: return
        anim = null
        if (overrideRotation != null) a.end() else a.cancel()
        overrideRotation = null
    }

    /* ---------- public actions ---------- */

    fun reset(animate: Boolean = true) {
        if (bmp == null || area.width() <= 0f) return
        quarter = 0
        straighten = 0f
        if (!circle) aspect = null
        val target = RectF()
        fitRect(if (circle) 1f else bw / bh, area, target)
        val sc = max(target.width() / bw, target.height() / bh)
        val st = State(sc, target.centerX(), target.centerY(), target)
        if (animate && ready) {
            animateTo(st)
        } else {
            scale = st.scale
            tx = st.tx
            ty = st.ty
            crop.set(target)
            ready = true
            invalidate()
        }
        onChanged?.invoke()
    }

    val straightenAngle: Float get() = straighten

    val isChanged: Boolean
        get() = quarter % 4 != 0 || straighten != 0f || aspect != (if (circle) 1f else null) || !adjust.isDefault ||
            run {
                val t = RectF()
                fitRect(if (circle) 1f else bw / bh, area, t)
                abs(crop.width() - t.width()) > 2f || abs(scale - max(t.width() / bw, t.height() / bh)) > 0.002f
            }

    /** Turn 90° to the left around the frame centre; the frame turns with the picture. */
    fun rotate90() {
        if (bmp == null) return
        finishAnim()
        overrideRotation = null
        val cx = crop.centerX()
        val cy = crop.centerY()
        val vx = tx - cx
        val vy = ty - cy
        val s0 = scale
        val startRot = turnDeg
        val c0 = RectF(crop)
        quarter = (quarter + 3) % 4
        if (aspect != null && !circle) aspect = 1f / aspect!!
        val swapped = RectF(cx - c0.height() / 2f, cy - c0.width() / 2f, cx + c0.height() / 2f, cy + c0.width() / 2f)
        // (x, y) turned by -90° = (y, -x)
        val target = filled(State(s0, cx + vy, cy - vx, swapped))
        val k1 = target.scale / s0
        val ex = target.tx - (target.crop.centerX() + vy * k1)
        val ey = target.ty - (target.crop.centerY() - vx * k1)
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 340
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener {
                val t = it.animatedValue as Float
                val rad = Math.toRadians((-90f * t).toDouble())
                val cs = cos(rad).toFloat()
                val sn = sin(rad).toFloat()
                scale = s0 + (target.scale - s0) * t
                val k = scale / s0
                val ccx = cx + (target.crop.centerX() - cx) * t
                val ccy = cy + (target.crop.centerY() - cy) * t
                tx = ccx + (vx * cs - vy * sn) * k + ex * t
                ty = ccy + (vx * sn + vy * cs) * k + ey * t
                crop.set(
                    c0.left + (target.crop.left - c0.left) * t, c0.top + (target.crop.top - c0.top) * t,
                    c0.right + (target.crop.right - c0.right) * t, c0.bottom + (target.crop.bottom - c0.bottom) * t,
                )
                overrideRotation = if (t < 1f) startRot - 90f * t else null
                invalidate()
            }
            start()
        }
        onChanged?.invoke()
    }

    private var overrideRotation: Float? = null

    /** null = free, otherwise width / height. "Original" passes the picture's own ratio. */
    fun setAspect(value: Float?) {
        if (circle) return
        aspect = value
        if (value == null) {
            onChanged?.invoke()
            return
        }
        // New frame inside the current one, then grow it to fill the area.
        val inner = RectF()
        fitRect(value, crop, inner)
        crop.set(inner)
        animateTo(filled(current()))
        onChanged?.invoke()
    }

    fun originalAspect(): Float = visibleAspect()

    private var wheelStart: State? = null
    private var wheelAngle0 = 0f

    fun beginStraighten() {
        finishAnim()
        wheelStart = current()
        wheelAngle0 = straighten
        showGrid(true)
    }

    /** Straighten -45..45° around the frame centre, zooming just enough to keep the frame covered. */
    fun setStraighten(angle: Float) {
        val st = wheelStart ?: current().also { wheelStart = it; wheelAngle0 = straighten }
        val delta = angle - wheelAngle0
        val c = PointF(crop.centerX(), crop.centerY())
        val r = Matrix()
        r.setRotate(delta)
        val v = floatArrayOf(st.tx - c.x, st.ty - c.y)
        r.mapVectors(v)
        straighten = angle
        val target = covered(st.scale, c.x + v[0], c.y + v[1], crop)
        scale = target.scale
        tx = target.tx
        ty = target.ty
        invalidate()
        onChanged?.invoke()
    }

    fun endStraighten() {
        wheelStart = null
        showGrid(false)
    }

    fun refreshAdjust() {
        paint.colorFilter = adjust.filter()
        invalidate()
        onChanged?.invoke()
    }

    /* ---------- touch ---------- */

    private enum class Mode { NONE, IMAGE, RESIZE }

    private var mode = Mode.NONE
    private var edgeL = false
    private var edgeT = false
    private var edgeR = false
    private var edgeB = false
    private var lastX = 0f
    private var lastY = 0f
    private var pinching = false
    private var focusX = 0f
    private var focusY = 0f

    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            tx += d.focusX - focusX
            ty += d.focusY - focusY
            focusX = d.focusX
            focusY = d.focusY
            val k = d.scaleFactor
            val maxScale = max(crop.width() / bw, crop.height() / bh) * 30f
            val nk = if (scale * k > maxScale) maxScale / scale else k
            tx = d.focusX + (tx - d.focusX) * nk
            ty = d.focusY + (ty - d.focusY) * nk
            scale *= nk
            invalidate()
            return true
        }

        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            pinching = true
            mode = Mode.IMAGE
            focusX = d.focusX
            focusY = d.focusY
            return true
        }
    })

    private val taps = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            val minScale = covered(0.0001f, tx, ty, crop).scale
            val target = if (scale < minScale * 1.8f) {
                val k = (minScale * 2.5f) / scale
                covered(scale * k, e.x + (tx - e.x) * k, e.y + (ty - e.y) * k, crop)
            } else {
                covered(minScale, crop.centerX(), crop.centerY(), crop)
            }
            animateTo(target, 260)
            onChanged?.invoke()
            return true
        }
    })

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (bmp == null) return false
        scaler.onTouchEvent(e)
        taps.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                finishAnim()
                parent?.requestDisallowInterceptTouchEvent(true)
                lastX = e.x
                lastY = e.y
                pinching = false
                mode = if (!circle && hitEdges(e.x, e.y)) Mode.RESIZE else Mode.IMAGE
                showGrid(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> mode = Mode.IMAGE
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - lastX
                val dy = e.y - lastY
                lastX = e.x
                lastY = e.y
                if (mode == Mode.RESIZE) resizeBy(dx, dy)
                else if (!pinching && e.pointerCount == 1) {
                    tx += dx
                    ty += dy
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                showGrid(false)
                if (mode == Mode.RESIZE) animateTo(filled(current())) else animateTo(covered(scale, tx, ty, crop), 240)
                mode = Mode.NONE
                onChanged?.invoke()
            }
        }
        return true
    }

    private fun hitEdges(x: Float, y: Float): Boolean {
        val t = context.dpf(24f)
        val inX = x > crop.left - t && x < crop.right + t
        val inY = y > crop.top - t && y < crop.bottom + t
        edgeL = inY && abs(x - crop.left) < t
        edgeR = inY && abs(x - crop.right) < t
        edgeT = inX && abs(y - crop.top) < t
        edgeB = inX && abs(y - crop.bottom) < t
        // With a fixed ratio only the corners resize.
        if (aspect != null && !((edgeL || edgeR) && (edgeT || edgeB))) return false
        return edgeL || edgeR || edgeT || edgeB
    }

    private fun resizeBy(dx: Float, dy: Float) {
        val minSize = context.dpf(64f)
        val r = RectF(crop)
        if (edgeL) r.left = (r.left + dx).coerceIn(area.left, r.right - minSize)
        if (edgeR) r.right = (r.right + dx).coerceIn(r.left + minSize, area.right)
        if (edgeT) r.top = (r.top + dy).coerceIn(area.top, r.bottom - minSize)
        if (edgeB) r.bottom = (r.bottom + dy).coerceIn(r.top + minSize, area.bottom)
        val a = aspect
        if (a != null) {
            // Keep the ratio from the width, anchored at the opposite corner.
            val h = r.width() / a
            if (edgeT) r.top = r.bottom - h else r.bottom = r.top + h
            if (r.top < area.top || r.bottom > area.bottom) return
        }
        crop.set(r)
    }

    private fun showGrid(on: Boolean) {
        gridAnim?.cancel()
        gridAnim = ValueAnimator.ofFloat(gridAlpha, if (on) 1f else 0f).apply {
            duration = if (on) 120 else 260
            startDelay = if (on) 0 else 150
            addUpdateListener { gridAlpha = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /* ---------- drawing ---------- */

    override fun onDraw(canvas: Canvas) {
        val b = bmp ?: return
        val shown = overrideRotation
        m.reset()
        m.postTranslate(-bw / 2f, -bh / 2f)
        m.postScale(scale, scale)
        m.postRotate(shown ?: turnDeg)
        m.postTranslate(tx, ty)
        canvas.drawBitmap(b, m, paint)

        // Dim everything outside the frame (or the circle).
        dimPath.reset()
        dimPath.fillType = Path.FillType.EVEN_ODD
        dimPath.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        if (circle) dimPath.addCircle(crop.centerX(), crop.centerY(), crop.width() / 2f, Path.Direction.CW)
        else dimPath.addRect(crop, Path.Direction.CW)
        dimPaint.alpha = (0x7F + (0xCC - 0x7F) * (1f - gridAlpha)).toInt()
        canvas.drawPath(dimPath, dimPaint)

        val line = context.dpf(1f)
        if (gridAlpha > 0.01f) {
            gridPaint.strokeWidth = line
            gridPaint.alpha = (178 * gridAlpha).toInt()
            for (i in 1..2) {
                val x = crop.left + crop.width() * i / 3f
                val y = crop.top + crop.height() * i / 3f
                canvas.drawLine(x, crop.top, x, crop.bottom, gridPaint)
                canvas.drawLine(crop.left, y, crop.right, y, gridPaint)
            }
        }
        framePaint.strokeWidth = line
        if (circle) {
            canvas.drawCircle(crop.centerX(), crop.centerY(), crop.width() / 2f, framePaint)
            return
        }
        canvas.drawRect(crop, framePaint)
        // Corner handles: 3dp thick, 16dp long (Telegram).
        val t = context.dpf(3f)
        val len = context.dpf(16f)
        val l = crop.left - t
        val tp = crop.top - t
        val r = crop.right + t
        val bt = crop.bottom + t
        canvas.drawRect(l, tp, l + len, tp + t, handlePaint)
        canvas.drawRect(l, tp, l + t, tp + len, handlePaint)
        canvas.drawRect(r - len, tp, r, tp + t, handlePaint)
        canvas.drawRect(r - t, tp, r, tp + len, handlePaint)
        canvas.drawRect(l, bt - t, l + len, bt, handlePaint)
        canvas.drawRect(l, bt - len, l + t, bt, handlePaint)
        canvas.drawRect(r - len, bt - t, r, bt, handlePaint)
        canvas.drawRect(r - t, bt - len, r, bt, handlePaint)
    }

    /* ---------- output ---------- */

    /** Renders the frame at up to [maxSide] px (square for circle mode). Call off the UI thread. */
    fun render(maxSide: Int): Bitmap? {
        val b = bmp ?: return null
        // Own matrix: this runs on a background thread while the screen may still draw.
        val mm = Matrix()
        mm.postTranslate(-bw / 2f, -bh / 2f)
        mm.postScale(scale, scale)
        mm.postRotate(turnDeg)
        mm.postTranslate(tx, ty)
        val cr = RectF(crop)
        val pxPerView = 1f / scale
        var outW = (cr.width() * pxPerView).toInt().coerceAtLeast(1)
        var outH = (cr.height() * pxPerView).toInt().coerceAtLeast(1)
        val k = min(1f, maxSide.toFloat() / max(outW, outH))
        outW = (outW * k).toInt().coerceAtLeast(1)
        outH = (outH * k).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.BLACK)
        c.scale(outW / cr.width(), outH / cr.height())
        c.translate(-cr.left, -cr.top)
        c.concat(mm)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.colorFilter = adjust.filter()
        c.drawBitmap(b, 0f, 0f, p)
        return out
    }
}

/** Straighten wheel: ticks every 2.5°, a coloured centre line, the angle above; drag to turn ±45°. */
class RotationWheel(ctx: Context, private val accent: Int) : View(ctx) {
    var angle = 0f
        private set
    var onStart: (() -> Unit)? = null
    var onChange: ((Float) -> Unit)? = null
    var onEnd: (() -> Unit)? = null
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeCap = Paint.Cap.ROUND }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, ctx.resources.displayMetrics)
        typeface = Ty.face(500)
    }
    private var lastX = 0f
    private var snapped = true

    fun setAngle(value: Float) {
        angle = value
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val perDeg = context.dpf(4f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastX = e.x
                onStart?.invoke()
            }
            MotionEvent.ACTION_MOVE -> {
                var a = (angle - (e.x - lastX) / perDeg).coerceIn(-45f, 45f)
                lastX = e.x
                // Snap to 0° with a small tick of the phone.
                if (abs(a) < 0.6f) {
                    if (!snapped) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    snapped = true
                    a = 0f
                } else {
                    snapped = false
                }
                angle = a
                onChange?.invoke(a)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onEnd?.invoke()
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val perDeg = context.dpf(4f)
        val baseY = h - context.dpf(14f)
        val first = floor((angle - cx / perDeg) / 2.5f).toInt()
        val last = ceil((angle + cx / perDeg) / 2.5f).toInt()
        tick.strokeWidth = context.dpf(1.5f)
        for (i in first..last) {
            val deg = i * 2.5f
            if (deg < -45f || deg > 45f) continue
            val x = cx + (deg - angle) * perDeg
            val fade = 1f - (abs(x - cx) / cx).coerceIn(0f, 1f)
            val major = i % 4 == 0
            tick.alpha = ((if (major) 220 else 110) * fade).toInt()
            val len = context.dpf(if (major) 14f else 9f)
            canvas.drawLine(x, baseY - len, x, baseY, tick)
        }
        val r = RectF(cx - context.dpf(1.25f), baseY - context.dpf(22f), cx + context.dpf(1.25f), baseY + context.dpf(2f))
        canvas.drawRoundRect(r, context.dpf(2f), context.dpf(2f), mark)
        canvas.drawText(String.format(Locale.US, "%.1f°", angle), cx, baseY - context.dpf(30f), label)
    }
}

/** Material 3 expressive slider (-1..1, centred): thick track, filled from the centre, slim handle. */
class MgSlider(ctx: Context, private val accent: Int) : View(ctx) {
    var value = 0f
        private set
    var onChange: ((Float) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        layoutParams = LinearLayout.LayoutParams(MATCH, ctx.dp(44))
    }

    fun setValue(v: Float) {
        value = v.coerceIn(-1f, 1f)
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE) {
            val pad = context.dpf(12f)
            var f = ((e.x - pad) / (width - pad * 2)).coerceIn(0f, 1f)
            if (layoutDirection == LAYOUT_DIRECTION_RTL) f = 1f - f
            var v = f * 2f - 1f
            if (abs(v) < 0.04f) v = 0f
            if (v != value) {
                value = v
                onChange?.invoke(v)
                invalidate()
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val pad = context.dpf(12f)
        val h = context.dpf(12f)
        val cy = height / 2f
        val left = pad
        val right = width - pad
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val pos = (value + 1f) / 2f
        val x = if (rtl) right - (right - left) * pos else left + (right - left) * pos
        val mid = (left + right) / 2f
        p.color = 0x33FFFFFF
        canvas.drawRoundRect(RectF(left, cy - h / 2f, right, cy + h / 2f), h / 2f, h / 2f, p)
        p.color = accent
        val a = min(mid, x)
        val b = max(mid, x)
        if (b - a > 1f) canvas.drawRoundRect(RectF(a, cy - h / 2f, b, cy + h / 2f), h / 4f, h / 4f, p)
        p.color = Color.WHITE
        canvas.drawCircle(mid, cy, context.dpf(2f), p)
        val hw = context.dpf(2f)
        canvas.drawRoundRect(RectF(x - hw, cy - context.dpf(16f), x + hw, cy + context.dpf(16f)), hw, hw, p)
    }
}
