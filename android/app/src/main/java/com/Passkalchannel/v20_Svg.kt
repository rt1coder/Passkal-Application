package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min

object SvgPath {
    private val cache = HashMap<String, Path>()

    fun parse(d: String): Path {
        cache[d]?.let { return Path(it) }
        val p = Path()
        val nums = ArrayList<Float>()
        var i = 0
        var cmd = ' '
        var cx = 0f
        var cy = 0f
        var sx = 0f
        var sy = 0f
        var lcx = 0f
        var lcy = 0f
        var lastCubic = false
        fun flush() {
            var k = 0
            fun n(): Float = nums[k++]
            fun left(c: Int) = nums.size - k >= c
            when (cmd) {
                'M', 'm' -> {
                    var first = true
                    while (left(2)) {
                        var x = n(); var y = n()
                        if (cmd == 'm') { x += cx; y += cy }
                        if (first) { p.moveTo(x, y); sx = x; sy = y; first = false } else p.lineTo(x, y)
                        cx = x; cy = y
                    }
                    lastCubic = false
                }
                'L', 'l' -> {
                    while (left(2)) {
                        var x = n(); var y = n()
                        if (cmd == 'l') { x += cx; y += cy }
                        p.lineTo(x, y); cx = x; cy = y
                    }
                    lastCubic = false
                }
                'H', 'h' -> {
                    while (left(1)) { var x = n(); if (cmd == 'h') x += cx; p.lineTo(x, cy); cx = x }
                    lastCubic = false
                }
                'V', 'v' -> {
                    while (left(1)) { var y = n(); if (cmd == 'v') y += cy; p.lineTo(cx, y); cy = y }
                    lastCubic = false
                }
                'C', 'c' -> {
                    while (left(6)) {
                        var x1 = n(); var y1 = n(); var x2 = n(); var y2 = n(); var x = n(); var y = n()
                        if (cmd == 'c') { x1 += cx; y1 += cy; x2 += cx; y2 += cy; x += cx; y += cy }
                        p.cubicTo(x1, y1, x2, y2, x, y)
                        lcx = x2; lcy = y2; cx = x; cy = y
                    }
                    lastCubic = true
                }
                'S', 's' -> {
                    while (left(4)) {
                        var x2 = n(); var y2 = n(); var x = n(); var y = n()
                        if (cmd == 's') { x2 += cx; y2 += cy; x += cx; y += cy }
                        val x1 = if (lastCubic) 2 * cx - lcx else cx
                        val y1 = if (lastCubic) 2 * cy - lcy else cy
                        p.cubicTo(x1, y1, x2, y2, x, y)
                        lcx = x2; lcy = y2; cx = x; cy = y
                        lastCubic = true
                    }
                }
                'Q', 'q' -> {
                    while (left(4)) {
                        var x1 = n(); var y1 = n(); var x = n(); var y = n()
                        if (cmd == 'q') { x1 += cx; y1 += cy; x += cx; y += cy }
                        p.quadTo(x1, y1, x, y); cx = x; cy = y
                    }
                    lastCubic = false
                }
                'Z', 'z' -> { p.close(); cx = sx; cy = sy; lastCubic = false }
            }
            nums.clear()
        }
        while (i < d.length) {
            val c = d[i]
            when {
                c.isLetter() -> {
                    flush()
                    cmd = c
                    if (c == 'Z' || c == 'z') flush()
                    i++
                }
                c == '-' || c == '.' || c.isDigit() -> {
                    val start = i
                    i++
                    var dot = c == '.'
                    while (i < d.length) {
                        val ch = d[i]
                        if (ch.isDigit()) i++
                        else if (ch == '.' && !dot) { dot = true; i++ }
                        else if ((ch == 'e' || ch == 'E')) { i++; if (i < d.length && (d[i] == '-' || d[i] == '+')) i++ }
                        else break
                    }
                    nums.add(d.substring(start, i).toFloatOrNull() ?: 0f)
                }
                else -> i++
            }
        }
        flush()
        cache[d] = Path(p)
        return p
    }
}

/** An SVG icon as a Drawable, so it can sit inside a line of text (instead of an emoji). */
class SvgDrawable(d: String, private val color: Int, private val box: Float = 24f) : android.graphics.drawable.Drawable() {
    private val src = SvgPath.parse(d)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }
    private val m = Matrix()
    private val out = Path()
    override fun draw(c: Canvas) {
        val b = bounds
        m.setScale(b.width() / box, b.height() / box)
        m.postTranslate(b.left.toFloat(), b.top.toFloat())
        src.transform(m, out)
        c.drawPath(out, paint)
    }
    override fun setAlpha(a: Int) { paint.alpha = a }
    override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}

object SvgText {
    /** [text] with an icon before (or after) it, sized like the text. */
    fun with(tv: android.widget.TextView, d: String, text: CharSequence, color: Int = tv.currentTextColor, after: Boolean = false): CharSequence {
        val size = (tv.textSize * 1.05f).toInt()
        val dr = SvgDrawable(d, color).apply { setBounds(0, 0, size, size) }
        val icon = android.text.SpannableString("\uFFFC").apply {
            setSpan(android.text.style.ImageSpan(dr, if (android.os.Build.VERSION.SDK_INT >= 29) android.text.style.DynamicDrawableSpan.ALIGN_CENTER else android.text.style.DynamicDrawableSpan.ALIGN_BASELINE), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val b = android.text.SpannableStringBuilder()
        if (after) b.append(text).append("  ").append(icon) else b.append(icon).append(" ").append(text)
        return b
    }
}

object Icons20 {
    const val HAND = "M23,5.5V20c0,2.2 -1.8,4 -4,4h-7.3c-1.08,0 -2.1,-0.43 -2.85,-1.19L1,14.83c0,0 1.26,-1.23 1.3,-1.25c0.22,-0.19 0.49,-0.29 0.79,-0.29c0.22,0 0.42,0.06 0.6,0.16C3.73,13.46 8,15.91 8,15.91V4c0,-0.83 0.67,-1.5 1.5,-1.5S11,3.17 11,4v7h1V1.5C12,0.67 12.67,0 13.5,0S15,0.67 15,1.5V11h1V2.5C16,1.67 16.67,1 17.5,1S19,1.67 19,2.5V11h1V5.5C20,4.67 20.67,4 21.5,4S23,4.67 23,5.5z"
    const val CHAT = "M20,2H4c-1.1,0 -1.99,0.9 -1.99,2L2,22l4,-4h14c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM6,9h12v2H6V9zm8,5H6v-2h8v2zm4,-6H6V6h12v2z"
    const val PEOPLE = "M16,11c1.66,0 2.99,-1.34 2.99,-3S17.66,5 16,5c-1.66,0 -3,1.34 -3,3s1.34,3 3,3zm-8,0c1.66,0 2.99,-1.34 2.99,-3S9.66,5 8,5C6.34,5 5,6.34 5,8s1.34,3 3,3zm0,2c-2.33,0 -7,1.17 -7,3.5V19h14v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5zm8,0c-0.29,0 -0.62,0.02 -0.97,0.05 1.16,0.84 1.97,1.97 1.97,3.45V19h6v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5z"
    const val CALL = "M20.01,15.38c-1.23,0 -2.42,-0.2 -3.53,-0.56 -0.35,-0.12 -0.74,-0.03 -1.01,0.24l-1.57,1.97c-2.83,-1.35 -5.48,-3.9 -6.89,-6.83l1.95,-1.66c0.27,-0.28 0.35,-0.67 0.24,-1.02 -0.37,-1.11 -0.56,-2.3 -0.56,-3.53 0,-0.54 -0.45,-0.99 -0.99,-0.99L4.19,3C3.65,3 3,3.24 3,3.99 3,13.28 10.73,21 20.01,21c0.71,0 0.99,-0.63 0.99,-1.18v-3.45c0,-0.54 -0.45,-0.99 -0.99,-0.99z"
    const val YT_FRAME = "M23.5,6.19a3.02,3.02 0,0 0,-2.12 -2.14C19.5,3.55 12,3.55 12,3.55s-7.5,0 -9.38,0.5A3.02,3.02 0,0 0,0.5 6.19C0,8.07 0,12 0,12s0,3.93 0.5,5.81a3.02,3.02 0,0 0,2.12 2.14c1.88,0.5 9.38,0.5 9.38,0.5s7.5,0 9.38,-0.5a3.02,3.02 0,0 0,2.12 -2.14C24,15.93 24,12 24,12s0,-3.93 -0.5,-5.81z"
    const val YT_PLAY = "M9.55,15.57 L15.82,12 9.55,8.43z"
    const val CHEVRON_LEFT = "M15.41,7.41L14,6l-6,6 6,6 1.41,-1.41L10.83,12z"
    const val CHEVRON_RIGHT = "M8.59,16.59L10,18l6,-6 -6,-6 -1.41,1.41L13.17,12z"
    const val VOLUME = "M3,9v6h4l5,5L12,4L7,9L3,9zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z"
    const val CLOSE = "M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z"
    const val PLAY = "M8,5v14l11,-7z"
    const val MUTE = "M16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v2.21l2.45,2.45c0.03,-0.2 0.05,-0.41 0.05,-0.63zM19,12c0,0.94 -0.2,1.82 -0.54,2.64l1.51,1.51C20.63,14.91 21,13.5 21,12c0,-4.28 -2.99,-7.86 -7,-8.77v2.06c2.89,0.86 5,3.54 5,6.71zM4.27,3L3,4.27 7.73,9H3v6h4l5,5v-6.73l4.25,4.25c-0.67,0.52 -1.42,0.93 -2.25,1.18v2.06c1.38,-0.31 2.63,-0.95 3.69,-1.81L19.73,21 21,19.73l-9,-9L4.27,3zM12,4L9.91,6.09 12,8.18V4z"
    const val FLASH = "M7,2v11h3v9l7,-12h-4l4,-8z"
    const val FLASH_OFF = "M3.27,3L2,4.27l5,5V13h3v9l3.58,-6.14L17.73,20 19,18.73 3.27,3zM17,10h-4l4,-8H7v2.18l8.46,8.46L17,10z"
    const val FLIP = "M20,5h-3.17L15,3H9L7.17,5H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2zM15,15.5V13H9v2.5L5.5,12 9,8.5V11h6V8.5l3.5,3.5 -3.5,3.5z"
    const val CAMERA = "M12,15.2c1.77,0 3.2,-1.43 3.2,-3.2S13.77,8.8 12,8.8 8.8,10.23 8.8,12s1.43,3.2 3.2,3.2zM9,2L7.17,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2h-3.17L15,2H9z"
    const val PAUSE = "M6,19h4L10,5L6,5v14zM14,5v14h4L18,5h-4z"
    const val MIC = "M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3zM17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11L5,11c0,3.41 2.72,6.23 6,6.72L11,21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z"
    const val SEND = "M2.01,21L23,12 2.01,3 2,10l15,2 -15,2z"
    const val DELETE = "M6,19c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2L18,7L6,7v12zM19,4h-3.5l-1,-1h-5l-1,1L5,4v2h14L19,4z"
    const val LOCK = "M18,8h-1L17,6c0,-2.76 -2.24,-5 -5,-5S7,3.24 7,6v2L6,8c-1.1,0 -2,0.9 -2,2v10c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2L20,10c0,-1.1 -0.9,-2 -2,-2zM9,6c0,-1.66 1.34,-3 3,-3s3,1.34 3,3v2L9,8L9,6z"
    const val DOWNLOAD = "M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z"
    const val SAVE = "M19,12v7H5v-7H3v7c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2v-7h-2zM13,12.67l2.59,-2.58L17,11.5l-5,5 -5,-5 1.41,-1.41L11,12.67V3h2z"
    const val VIDEO = "M17,10.5V7c0,-0.55 -0.45,-1 -1,-1H4c-0.55,0 -1,0.45 -1,1v10c0,0.55 0.45,1 1,1h12c0.55,0 1,-0.45 1,-1v-3.5l4,4v-11l-4,4z"
    const val CHECK = "M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z"
    const val SEARCH = "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z"
    const val STOP = "M6,6h12v12H6z"
    const val BACK = "M12,5V1L7,6l5,5V7c3.31,0 6,2.69 6,6s-2.69,6 -6,6 -6,-2.69 -6,-6H4c0,4.42 3.58,8 8,8s8,-3.58 8,-8 -3.58,-8 -8,-8z"
    const val FWD = "M12,5V1l5,5 -5,5V7c-3.31,0 -6,2.69 -6,6s2.69,6 6,6 6,-2.69 6,-6h2c0,4.42 -3.58,8 -8,8s-8,-3.58 -8,-8 3.58,-8 8,-8z"
    const val EYE = "M12,4.5C7,4.5 2.73,7.61 1,12c1.73,4.39 6,7.5 11,7.5s9.27,-3.11 11,-7.5c-1.73,-4.39 -6,-7.5 -11,-7.5zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5zM12,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3 3,-1.34 3,-3 -1.34,-3 -3,-3z"
    const val COPY = "M16,1H4C2.9,1 2,1.9 2,3v14h2V3h12V1zM19,5H8C6.9,5 6,5.9 6,7v14c0,1.1 0.9,2 2,2h11c1.1,0 2,-0.9 2,-2V7C21,5.9 20.1,5 19,5zM19,21H8V7h11V21z"
}

class SvgIcon(ctx: Context, d: String, color: Int, private val box: Float = 24f) : View(ctx) {
    private var path = SvgPath.parse(d)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }
    private val m = Matrix()
    private val drawn = Path()
    var color: Int
        get() = paint.color
        set(v) { paint.color = v; invalidate() }

    fun set(d: String) {
        path = SvgPath.parse(d)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val s = min(width, height) / box
        m.reset()
        m.setScale(s, s)
        m.postTranslate((width - box * s) / 2f, (height - box * s) / 2f)
        drawn.reset()
        path.transform(m, drawn)
        c.drawPath(drawn, paint)
    }
}

/** The video-room badge: a soft red tile with a rounded play mark (our own drawing, not a brand logo). */
class YtIcon(ctx: Context) : View(ctx) {
    private val tile = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        pathEffect = android.graphics.CornerPathEffect(1f)
    }
    private val r = android.graphics.RectF()
    private val tri = Path()
    var mono: Int? = null
        set(v) { field = v; invalidate() }

    override fun onDraw(c: Canvas) {
        val side = min(width, height).toFloat()
        val w = side
        val h = side * 0.74f
        val x0 = (width - w) / 2f
        val y0 = (height - h) / 2f
        r.set(x0, y0, x0 + w, y0 + h)
        val m = mono
        tile.shader = if (m != null) null else android.graphics.LinearGradient(0f, y0, 0f, y0 + h, 0xFFFF4D5E.toInt(), 0xFFE0122F.toInt(), android.graphics.Shader.TileMode.CLAMP)
        if (m != null) tile.color = m
        val rad = h * 0.34f
        c.drawRoundRect(r, rad, rad, tile)
        if (m == null) {
            shine.shader = android.graphics.LinearGradient(0f, y0, 0f, y0 + h * 0.55f, 0x40FFFFFF, 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
            c.drawRoundRect(r, rad, rad, shine)
        }
        val cx = x0 + w * 0.52f
        val cy = y0 + h / 2f
        val t = h * 0.26f
        mark.pathEffect = android.graphics.CornerPathEffect(t * 0.28f)
        tri.reset()
        tri.moveTo(cx - t * 0.78f, cy - t)
        tri.lineTo(cx + t * 0.95f, cy)
        tri.lineTo(cx - t * 0.78f, cy + t)
        tri.close()
        c.drawPath(tri, mark)
    }
}

class PulseRing(ctx: Context, color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; this.color = color }
    private var t = 0f
    var on = false
        set(v) {
            field = v
            if (v && isAttachedToWindow) anim.start() else anim.cancel()
            invalidate()
        }
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1400
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (on) anim.start()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        if (!on) return
        val r0 = min(width, height) / 2f
        for (k in 0..1) {
            val f = (t + k * 0.5f) % 1f
            p.alpha = ((1f - f) * 160).toInt()
            p.strokeWidth = r0 * 0.08f
            c.drawCircle(width / 2f, height / 2f, r0 * (0.62f + 0.36f * f), p)
        }
    }
}
