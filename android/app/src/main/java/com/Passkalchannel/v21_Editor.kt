// v21: one editor for photos and videos (our own code; Telegram's editor was only looked at for the idea).
// Tools: adjust (11 sliders + two colour tints), curves, draw (pen, marker, neon, arrow, eraser, shapes),
// text (bundled fonts, colours, three styles, alignment), stickers (Passkal's own emoji and normal ones),
// and for videos trim, mute and crop. The picture is shown live through the same OpenGL shader the video
// export uses (v21_Fx), so what you see is what is sent. The drawn layer is kept as shapes, not pixels, so
// it is redrawn sharp at the final size: photos get it burned in, videos get it as a PNG the encoder lays on top.
package com.Passkalchannel

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.media.MediaPlayer
import android.os.Build
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.airbnb.lottie.LottieDrawable
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

object EdIcons {
    const val TUNE = "M3,17v2h6v-2L3,17zM3,5v2h10L13,5L3,5zM13,21v-2h8v-2h-8v-2h-2v6h2zM7,9v2L3,11v2h4v2h2L9,9L7,9zM21,13v-2L11,11v2h10zM15,9h2L17,7h4L21,5h-4L17,3h-2v6z"
    const val CURVES = "M3,3h2v16h16v2H3z M7,16.5c3.5,-0.5 4,-4 6,-6.5s3.5,-3.5 6.5,-3.5v2c-2.3,0 -3.4,0.9 -5,2.8 -2,2.5 -2.7,6.5 -7.5,7.2z"
    const val BRUSH = "M7,14c-1.66,0 -3,1.34 -3,3 0,1.31 -1.16,2 -2,2 0.92,1.22 2.49,2 4,2 2.21,0 4,-1.79 4,-4 0,-1.66 -1.34,-3 -3,-3zM20.71,4.63l-1.34,-1.34c-0.39,-0.39 -1.02,-0.39 -1.41,0L9,12.25 11.75,15l8.96,-8.96c0.39,-0.39 0.39,-1.02 0,-1.41z"
    const val TEXT = "M2.5,4v3h5v12h3V7h5V4H2.5zM21.5,9h-9v3h3v7h3v-7h3V9z"
    const val SMILE = "M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8zM15.5,11c0.83,0 1.5,-0.67 1.5,-1.5S16.33,8 15.5,8 14,8.67 14,9.5s0.67,1.5 1.5,1.5zM8.5,11c0.83,0 1.5,-0.67 1.5,-1.5S9.33,8 8.5,8 7,8.67 7,9.5 7.67,11 8.5,11zM12,17.5c2.33,0 4.31,-1.46 5.11,-3.5L6.89,14c0.8,2.04 2.78,3.5 5.11,3.5z"
    const val CUT = "M9.64,7.64c0.23,-0.5 0.36,-1.05 0.36,-1.64 0,-2.21 -1.79,-4 -4,-4S2,3.79 2,6s1.79,4 4,4c0.59,0 1.14,-0.13 1.64,-0.36L10,12l-2.36,2.36C7.14,14.13 6.59,14 6,14c-2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4c0,-0.59 -0.13,-1.14 -0.36,-1.64L12,14l7,7h3v-1L9.64,7.64zM6,8c-1.1,0 -2,-0.89 -2,-2s0.9,-2 2,-2 2,0.89 2,2 -0.9,2 -2,2zM6,20c-1.1,0 -2,-0.89 -2,-2s0.9,-2 2,-2 2,0.89 2,2 -0.9,2 -2,2zM19,3l-6,6 2,2 7,-7L22,3z"
    const val CROP = "M17,15h2V7c0,-1.1 -0.9,-2 -2,-2H9v2h8v8zM7,17V1H5v4H1v2h4v10c0,1.1 0.9,2 2,2h10v4h2v-4h4v-2H7z"
    const val UNDO = "M12.5,8c-2.65,0 -5.05,0.99 -6.9,2.6L2,7v9h9l-3.62,-3.62c1.39,-1.16 3.16,-1.88 5.12,-1.88 3.54,0 6.55,2.31 7.6,5.5l2.37,-0.78C21.08,11.03 17.15,8 12.5,8z"
    const val MUTE = "M16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v2.21l2.45,2.45c0.03,-0.2 0.05,-0.41 0.05,-0.63zM19,12c0,0.94 -0.2,1.82 -0.54,2.64l1.51,1.51C20.63,14.91 21,13.5 21,12c0,-4.28 -2.99,-7.86 -7,-8.77v2.06c2.89,0.86 5,3.54 5,6.71zM4.27,3L3,4.27 7.73,9H3v6h4l5,5v-6.73l4.25,4.25c-0.67,0.52 -1.42,0.93 -2.25,1.18v2.06c1.38,-0.31 2.63,-0.95 3.69,-1.81L19.73,21 21,19.73l-9,-9L4.27,3zM12,4L9.91,6.09 12,8.18V4z"
    const val PEN = "M3,17.25V21h3.75L17.81,9.94l-3.75,-3.75L3,17.25zM20.71,7.04c0.39,-0.39 0.39,-1.02 0,-1.41l-2.34,-2.34c-0.39,-0.39 -1.02,-0.39 -1.41,0l-1.83,1.83 3.75,3.75 1.83,-1.83z"
    const val MARKER = "M17.75,7L14,3.25l-10,10V17h3.75l10,-10zM20.71,4.04c0.39,-0.39 0.39,-1.02 0,-1.41L18.37,0.29c-0.39,-0.39 -1.02,-0.39 -1.41,0L15,2.25 18.75,6l1.96,-1.96zM0,20h24v4H0z"
    const val NEON = "M6,14l3,3v5h6v-5l3,-3V9H6v5zM11,2h2v3h-2V2zM3.5,5.88l1.41,-1.41 2.12,2.12L5.62,8 3.5,5.88zM16.96,6.59l2.12,-2.12 1.41,1.41L18.38,8l-1.42,-1.41z"
    const val ARROW = "M9,5v2h6.59L4,18.59 5.41,20 17,8.41V15h2V5z"
    const val ERASER = "M16.24,3.56l4.95,4.94c0.78,0.79 0.78,2.05 0,2.84L12,20.53c-1.56,1.56 -4.09,1.56 -5.66,0L2.81,17c-0.78,-0.79 -0.78,-2.05 0,-2.84l10.6,-10.6c0.79,-0.78 2.05,-0.78 2.83,0zM4.22,15.58l3.54,3.53c0.78,0.79 2.04,0.79 2.83,0l3.53,-3.53 -4.95,-4.95 -4.95,4.95z"
    const val SHAPES = "M11,13.5v8H3v-8h8zM12,2l5.5,9h-11L12,2zM17.5,13c2.5,0 4.5,2 4.5,4.5S20,22 17.5,22 13,20 13,17.5 15,13 17.5,13z"
    const val RECT = "M4,5h16v14H4z M6,7v10h12V7z"
    const val CIRCLE = "M12,4C16.42,4 20,7.58 20,12S16.42,20 12,20 4,16.42 4,12 7.58,4 12,4z M12,6C8.69,6 6,8.69 6,12S8.69,18 12,18 18,15.31 18,12 15.31,6 12,6z"
    const val STAR = "M12,2.5l2.9,6.1 6.6,0.8 -4.9,4.6 1.3,6.6L12,17.3 6.1,20.6 7.4,14l-4.9,-4.6 6.6,-0.8z"
    const val BUBBLE = "M20,2H4c-1.1,0 -2,0.9 -2,2v18l4,-4h14c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM20,16H6l-2,2V4h16v12z"
    const val FILL = "M4,4h16v16H4z"
    const val CLEAR = "M6,19c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2L18,7L6,7v12zM19,4h-3.5l-1,-1h-5l-1,1L5,4v2h14L19,4z"
    const val ADD = "M19,13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z"
    const val ALIGN_START = "M15,15H3v2h12v-2zM15,7H3v2h12V7zM3,13h18v-2H3v2zM3,21h18v-2H3v2zM3,3v2h18V3H3z"
    const val ALIGN_CENTER = "M7,15v2h10v-2H7zM3,21h18v-2H3v2zM3,13h18v-2H3v2zM7,7v2h10V7H7zM3,3v2h18V3H3z"
    const val ALIGN_END = "M3,21h18v-2H3v2zM9,17h12v-2H9v2zM3,13h18v-2H3v2zM9,9h12V7H9v2zM3,3v2h18V3H3z"
}

/* ======================================================================================
 * The drawn layer: strokes, shapes, texts, stickers. Positions are 0..1 of the picture.
 * ====================================================================================== */

class EdItem(val kind: Int) {
    companion object {
        const val STROKE = 0
        const val SHAPE = 1
        const val TEXT = 2
        const val STICKER = 3
        const val MAX_POINTS = 6000
    }

    var tool = 0
    var color = Color.WHITE
    var size = 0.012f
    var fill = false
    var pts = FloatArray(64)
    var n = 0
    var text = ""
    var font = "tajawal"
    var style = 0
    var align = 1
    var cx = 0.5f
    var cy = 0.5f
    var scale = 1f
    var rot = 0f
    var cache: StaticLayout? = null
    var cacheKey = ""

    fun add(x: Float, y: Float) {
        if (n >= MAX_POINTS * 2) return
        if (n + 2 > pts.size) pts = pts.copyOf(pts.size * 2)
        pts[n++] = x
        pts[n++] = y
    }

    fun copy(): EdItem = EdItem(kind).also {
        it.tool = tool; it.color = color; it.size = size; it.fill = fill; it.pts = pts.copyOf(); it.n = n
        it.text = text; it.font = font; it.style = style; it.align = align
        it.cx = cx; it.cy = cy; it.scale = scale; it.rot = rot
    }
}

object EdDraw {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clear = PorterDuffXfermode(PorterDuff.Mode.CLEAR)

    /** Everything, in a [w] x [h] picture. [export]: the final picture (stickers at full quality). */
    fun all(c: Canvas, ctx: Context, items: List<EdItem>, w: Float, h: Float, export: Boolean) {
        if (items.isEmpty() || w <= 0f || h <= 0f) return
        if (items.any { it.kind == EdItem.STROKE || it.kind == EdItem.SHAPE }) {
            val save = c.saveLayer(0f, 0f, w, h, null)
            items.forEach { if (it.kind == EdItem.STROKE) stroke(c, it, w, h) else if (it.kind == EdItem.SHAPE) shape(c, it, w, h) }
            c.restoreToCount(save)
        }
        items.forEach {
            if (it.kind == EdItem.TEXT) text(c, it, w, h)
            else if (it.kind == EdItem.STICKER) sticker(c, ctx, it, w, h, export)
        }
    }

    fun inkOnly(c: Canvas, items: List<EdItem>, w: Float, h: Float) {
        items.forEach { if (it.kind == EdItem.STROKE) stroke(c, it, w, h) else if (it.kind == EdItem.SHAPE) shape(c, it, w, h) }
    }

    fun one(c: Canvas, it: EdItem, w: Float, h: Float) {
        if (it.kind == EdItem.STROKE) stroke(c, it, w, h) else if (it.kind == EdItem.SHAPE) shape(c, it, w, h)
    }

    fun topOnly(c: Canvas, ctx: Context, items: List<EdItem>, w: Float, h: Float) {
        items.forEach {
            if (it.kind == EdItem.TEXT) text(c, it, w, h)
            else if (it.kind == EdItem.STICKER) sticker(c, ctx, it, w, h, false)
        }
    }

    private fun base(it: EdItem, w: Float): Paint = ink.apply {
        reset()
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = max(1f, it.size * w)
        color = it.color
    }

    private fun path(it: EdItem, w: Float, h: Float): Path {
        val p = Path()
        if (it.n < 2) return p
        var px = it.pts[0] * w
        var py = it.pts[1] * h
        p.moveTo(px, py)
        if (it.n == 2) {
            p.lineTo(px + 0.1f, py)
            return p
        }
        var i = 2
        while (i < it.n) {
            val x = it.pts[i] * w
            val y = it.pts[i + 1] * h
            p.quadTo(px, py, (px + x) / 2f, (py + y) / 2f)
            px = x
            py = y
            i += 2
        }
        p.lineTo(px, py)
        return p
    }

    private fun stroke(c: Canvas, it: EdItem, w: Float, h: Float) {
        val pa = base(it, w)
        val p = path(it, w, h)
        when (it.tool) {
            1 -> {
                pa.strokeWidth *= 2.4f
                pa.strokeCap = Paint.Cap.SQUARE
                pa.alpha = 140
                c.drawPath(p, pa)
            }
            2 -> {
                val wd = pa.strokeWidth
                pa.strokeWidth = wd * 1.8f
                pa.maskFilter = BlurMaskFilter(wd * 1.3f, BlurMaskFilter.Blur.NORMAL)
                c.drawPath(p, pa)
                pa.maskFilter = null
                pa.strokeWidth = wd * 0.55f
                pa.color = blend8(it.color, Color.WHITE, 0.75f)
                c.drawPath(p, pa)
            }
            3 -> {
                c.drawPath(p, pa)
                if (it.n >= 4) {
                    val ex = it.pts[it.n - 2] * w
                    val ey = it.pts[it.n - 1] * h
                    var k = it.n - 4
                    val need = pa.strokeWidth * 3f
                    while (k > 0 && hypot(it.pts[k] * w - ex, it.pts[k + 1] * h - ey) < need) k -= 2
                    head(c, pa, it.pts[k] * w, it.pts[k + 1] * h, ex, ey, w)
                }
            }
            4 -> {
                pa.xfermode = clear
                pa.strokeWidth *= 2.5f
                c.drawPath(p, pa)
                pa.xfermode = null
            }
            else -> c.drawPath(p, pa)
        }
    }

    private fun head(c: Canvas, pa: Paint, fx: Float, fy: Float, ex: Float, ey: Float, w: Float) {
        val a = atan2(ey - fy, ex - fx)
        val len = max(pa.strokeWidth * 3.5f, w * 0.035f)
        val sp = 0.5f
        val p = Path()
        p.moveTo(ex - len * cos(a - sp), ey - len * sin(a - sp))
        p.lineTo(ex, ey)
        p.lineTo(ex - len * cos(a + sp), ey - len * sin(a + sp))
        c.drawPath(p, pa)
    }

    private fun shape(c: Canvas, it: EdItem, w: Float, h: Float) {
        if (it.n < 4) return
        val pa = base(it, w)
        val x0 = it.pts[0] * w
        val y0 = it.pts[1] * h
        val x1 = it.pts[2] * w
        val y1 = it.pts[3] * h
        if (it.tool == 4) {
            c.drawLine(x0, y0, x1, y1, pa)
            head(c, pa, x0, y0, x1, y1, w)
            return
        }
        if (it.fill) pa.style = Paint.Style.FILL
        val r = RectF(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1))
        when (it.tool) {
            1 -> c.drawOval(r, pa)
            2 -> {
                val p = Path()
                val cxp = r.centerX()
                val cyp = r.centerY()
                for (k in 0 until 10) {
                    val ang = -Math.PI / 2 + k * Math.PI / 5
                    val rr = if (k % 2 == 0) 1f else 0.42f
                    val px = cxp + (r.width() / 2f) * rr * cos(ang).toFloat()
                    val py = cyp + (r.height() / 2f) * rr * sin(ang).toFloat()
                    if (k == 0) p.moveTo(px, py) else p.lineTo(px, py)
                }
                p.close()
                c.drawPath(p, pa)
            }
            3 -> {
                val body = RectF(r.left, r.top, r.right, r.top + r.height() * 0.8f)
                val rad = min(body.width(), body.height()) * 0.28f
                val p = Path()
                p.addRoundRect(body, rad, rad, Path.Direction.CW)
                val tail = Path()
                tail.moveTo(body.left + body.width() * 0.18f, body.bottom - 1f)
                tail.lineTo(body.left + body.width() * 0.12f, r.bottom)
                tail.lineTo(body.left + body.width() * 0.36f, body.bottom - 1f)
                if (it.fill) {
                    tail.close()
                    p.op(tail, Path.Op.UNION)
                    c.drawPath(p, pa)
                } else {
                    c.drawPath(p, pa)
                    c.drawPath(tail, pa)
                }
            }
            else -> {
                val rad = pa.strokeWidth * 1.4f
                c.drawRoundRect(r, rad, rad, pa)
            }
        }
    }

    /** The text's layout at this picture width (cached; wraps the same way at any size). */
    fun layout(it: EdItem, w: Float): StaticLayout {
        val sizePx = max(4f, w * 0.075f * it.scale)
        val key = "${it.text}|${it.font}|${it.align}|${sizePx.roundToInt()}|${it.style}"
        it.cache?.let { l -> if (it.cacheKey == key) return l }
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.textSize = sizePx
        tp.typeface = TextPrefs.face(700, it.font) ?: Typeface.DEFAULT_BOLD
        val maxW = max(10, (w * 0.86f * it.scale).toInt())
        val al = when (it.align) {
            0 -> Layout.Alignment.ALIGN_NORMAL
            2 -> Layout.Alignment.ALIGN_OPPOSITE
            else -> Layout.Alignment.ALIGN_CENTER
        }
        fun build(width: Int) = StaticLayout.Builder.obtain(it.text, 0, it.text.length, tp, width)
            .setAlignment(al).setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR).setIncludePad(false).build()
        val first = build(maxW)
        var widest = 1f
        for (k in 0 until first.lineCount) widest = max(widest, first.getLineWidth(k))
        val l = build(min(maxW, kotlin.math.ceil(widest).toInt() + 2))
        it.cache = l
        it.cacheKey = key
        return l
    }

    /** Half width / half height of a text or sticker, before rotation, in pixels. */
    fun half(it: EdItem, w: Float): Pair<Float, Float> {
        if (it.kind == EdItem.STICKER) {
            val s = w * 0.24f * it.scale / 2f
            return Pair(s, s)
        }
        val l = layout(it, w)
        val pad = l.paint.textSize * 0.3f
        return Pair(l.width / 2f + pad, l.height / 2f + pad)
    }

    private fun onColor(c: Int): Int {
        val lum = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
        return if (lum > 160f) Color.BLACK else Color.WHITE
    }

    private fun text(c: Canvas, it: EdItem, w: Float, h: Float) {
        if (it.text.isBlank()) return
        val l = layout(it, w)
        val tp = l.paint
        val size = tp.textSize
        c.save()
        c.translate(it.cx * w, it.cy * h)
        c.rotate(it.rot)
        c.translate(-l.width / 2f, -l.height / 2f)
        tp.style = Paint.Style.FILL
        tp.clearShadowLayer()
        when (it.style) {
            1 -> {
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = it.color }
                val pad = size * 0.28f
                for (k in 0 until l.lineCount) {
                    if (l.getLineWidth(k) < 1f) continue
                    val r = RectF(l.getLineLeft(k) - pad, l.getLineTop(k) - pad * 0.35f, l.getLineRight(k) + pad, l.getLineBottom(k) + pad * 0.35f)
                    c.drawRoundRect(r, pad, pad, bg)
                }
                tp.color = onColor(it.color)
                l.draw(c)
            }
            2 -> {
                tp.style = Paint.Style.STROKE
                tp.strokeJoin = Paint.Join.ROUND
                tp.strokeWidth = size * 0.14f
                tp.color = onColor(it.color)
                l.draw(c)
                tp.style = Paint.Style.FILL
                tp.color = it.color
                l.draw(c)
            }
            else -> {
                tp.color = it.color
                tp.setShadowLayer(size * 0.09f, 0f, size * 0.03f, 0x73000000)
                l.draw(c)
                tp.clearShadowLayer()
            }
        }
        c.restore()
    }

    private fun sticker(c: Canvas, ctx: Context, it: EdItem, w: Float, h: Float, export: Boolean) {
        val s = w * 0.24f * it.scale
        c.save()
        c.translate(it.cx * w, it.cy * h)
        c.rotate(it.rot)
        val box = RectF(-s / 2f, -s / 2f, s / 2f, s / 2f)
        if (PkStore.isId(it.text)) {
            val comp = if (export) PkStore.cached(it.text) else null
            if (comp != null) {
                val d = LottieDrawable()
                d.setComposition(comp)
                d.progress = 0f
                val bw = max(1, comp.bounds.width())
                val bh = max(1, comp.bounds.height())
                d.setBounds(0, 0, bw, bh)
                c.translate(box.left, box.top)
                c.scale(s / bw, s / bh)
                d.draw(c)
            } else {
                PkDraw.draw(c, ctx, it.text, box, false)
            }
        } else {
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = s * 0.8f; textAlign = Paint.Align.CENTER }
            val fm = tp.fontMetrics
            c.drawText(it.text, 0f, -(fm.ascent + fm.descent) / 2f, tp)
        }
        c.restore()
    }
}

/** The layer over the picture: draws, and lets texts and stickers be moved, turned and resized. */
class EdLayer(ctx: Context, private val accent: Int) : View(ctx) {
    companion object {
        const val OFF = -1
        const val MOVE = 0
        const val DRAW = 1
        const val SHAPE = 2
    }

    val items = ArrayList<EdItem>()
    val content = RectF()
    var mode = OFF
    var tool = 0
    var color = Color.WHITE
    var size = 0.012f
    var shape = 0
    var fill = false
    var selected: EdItem? = null
        set(v) { field = v; invalidate(); onSelect?.invoke(v) }
    var onBeforeChange: (() -> Unit)? = null
    var onChanged: (() -> Unit)? = null
    var onEditText: ((EdItem) -> Unit)? = null
    var onSelect: ((EdItem?) -> Unit)? = null

    private var current: EdItem? = null
    private var grabbed: EdItem? = null
    private var wasSelected = false
    private var moved = false
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var span0 = 0f
    private var ang0 = 0f
    private var scale0 = 1f
    private var rot0 = 0f
    private var mid0x = 0f
    private var mid0y = 0f
    private var cx0 = 0f
    private var cy0 = 0f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = ctx.dpf(1.5f)
        pathEffect = DashPathEffect(floatArrayOf(ctx.dpf(6f), ctx.dpf(4f)), 0f)
    }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun setContent(r: RectF) {
        content.set(r)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        if (content.width() <= 0f) return
        c.save()
        c.clipRect(content)
        c.translate(content.left, content.top)
        drawCached(c)
        c.restore()
        val sel = selected ?: return
        if (sel !in items) return
        val (hw, hh) = EdDraw.half(sel, content.width())
        c.save()
        c.translate(content.left + sel.cx * content.width(), content.top + sel.cy * content.height())
        c.rotate(sel.rot)
        c.drawRect(-hw, -hh, hw, hh, frame)
        val r = context.dpf(11f)
        handle.color = accent
        c.drawCircle(-hw, -hh, r, handle)
        handle.color = Color.WHITE
        handle.strokeWidth = context.dpf(2f)
        val k = r * 0.42f
        c.drawLine(-hw - k, -hh - k, -hw + k, -hh + k, handle)
        c.drawLine(-hw - k, -hh + k, -hw + k, -hh - k, handle)
        c.restore()
    }

    private var baked: Bitmap? = null
    private var bakedSig = 0L

    private fun inkSig(list: List<EdItem>, w: Int, h: Int): Long {
        var g = (w * 31L + h) * 31L + list.size
        for (it in list) {
            if (it.kind != EdItem.STROKE && it.kind != EdItem.SHAPE) continue
            g = g * 31L + System.identityHashCode(it)
            g = g * 31L + it.n
            g = g * 31L + it.tool
            g = g * 31L + it.color
            g = g * 31L + it.size.toBits()
            g = g * 31L + (if (it.fill) 1 else 0)
        }
        return g
    }

    private fun drawCached(c: Canvas) {
        val w = content.width().toInt().coerceAtLeast(1)
        val h = content.height().toInt().coerceAtLeast(1)
        val cur = current
        val rest = if (cur != null && items.isNotEmpty() && items[items.size - 1] === cur) items.subList(0, items.size - 1) else items
        val ink = rest.count { it.kind == EdItem.STROKE || it.kind == EdItem.SHAPE }
        val live = cur != null && (cur.kind == EdItem.STROKE || cur.kind == EdItem.SHAPE)
        if (ink + (if (live) 1 else 0) < 12 || w * h > 12_000_000) {
            EdDraw.all(c, context, items, content.width(), content.height(), false)
            return
        }
        val sig = inkSig(rest, w, h)
        var b = baked
        if (b == null || b.width != w || b.height != h || sig != bakedSig) {
            try {
                if (b == null || b.width != w || b.height != h) {
                    b?.recycle()
                    b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    baked = b
                } else b.eraseColor(Color.TRANSPARENT)
                EdDraw.inkOnly(Canvas(b), rest, w.toFloat(), h.toFloat())
                bakedSig = sig
            } catch (e: OutOfMemoryError) {
                baked = null
                EdDraw.all(c, context, items, content.width(), content.height(), false)
                return
            }
        }
        if (live) {
            val save = c.saveLayer(0f, 0f, content.width(), content.height(), null)
            c.drawBitmap(b!!, 0f, 0f, null)
            EdDraw.one(c, cur!!, content.width(), content.height())
            c.restoreToCount(save)
        } else c.drawBitmap(b!!, 0f, 0f, null)
        EdDraw.topOnly(c, context, items, content.width(), content.height())
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        baked?.recycle()
        baked = null
    }

    private fun local(it: EdItem, x: Float, y: Float): Pair<Float, Float> {
        val dx = x - (content.left + it.cx * content.width())
        val dy = y - (content.top + it.cy * content.height())
        val a = Math.toRadians(-it.rot.toDouble())
        return Pair((dx * cos(a) - dy * sin(a)).toFloat(), (dx * sin(a) + dy * cos(a)).toFloat())
    }

    private fun hit(x: Float, y: Float): EdItem? {
        for (k in items.indices.reversed()) {
            val it = items[k]
            if (it.kind != EdItem.TEXT && it.kind != EdItem.STICKER) continue
            val (hw, hh) = EdDraw.half(it, content.width())
            val (lx, ly) = local(it, x, y)
            val extra = context.dpf(8f)
            if (abs(lx) <= hw + extra && abs(ly) <= hh + extra) return it
        }
        return null
    }

    private fun onDelete(x: Float, y: Float): Boolean {
        val sel = selected ?: return false
        val (hw, hh) = EdDraw.half(sel, content.width())
        val (lx, ly) = local(sel, x, y)
        return hypot(lx + hw, ly + hh) < context.dpf(20f)
    }

    private fun nx(x: Float) = ((x - content.left) / max(1f, content.width()))
    private fun ny(y: Float) = ((y - content.top) / max(1f, content.height()))

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (mode == OFF || content.width() <= 0f) return false
        parent?.requestDisallowInterceptTouchEvent(true)
        when (mode) {
            DRAW -> drawTouch(e)
            SHAPE -> shapeTouch(e)
            else -> moveTouch(e)
        }
        return true
    }

    private fun drawTouch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onBeforeChange?.invoke()
                val it = EdItem(EdItem.STROKE).also { s -> s.tool = tool; s.color = color; s.size = size }
                it.add(nx(e.x), ny(e.y))
                items.add(it)
                current = it
                lastX = e.x
                lastY = e.y
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val it = current ?: return
                for (k in 0 until e.historySize) addPoint(it, e.getHistoricalX(k), e.getHistoricalY(k))
                addPoint(it, e.x, e.y)
                invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {}
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (current != null) {
                    current = null
                    onChanged?.invoke()
                }
            }
        }
    }

    private fun addPoint(it: EdItem, x: Float, y: Float) {
        if (hypot(x - lastX, y - lastY) < context.dpf(1.5f)) return
        lastX = x
        lastY = y
        it.add(nx(x), ny(y))
    }

    private fun shapeTouch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onBeforeChange?.invoke()
                val it = EdItem(EdItem.SHAPE).also { s -> s.tool = shape; s.color = color; s.size = size; s.fill = fill }
                it.add(nx(e.x), ny(e.y))
                it.add(nx(e.x), ny(e.y))
                items.add(it)
                current = it
                downX = e.x
                downY = e.y
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val it = current ?: return
                it.pts[2] = nx(e.x)
                it.pts[3] = ny(e.y)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val it = current ?: return
                current = null
                if (hypot(e.x - downX, e.y - downY) < context.dpf(10f)) {
                    items.remove(it)
                    invalidate()
                }
                onChanged?.invoke()
            }
        }
    }

    private fun moveTouch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                moved = false
                downX = e.x
                downY = e.y
                if (onDelete(e.x, e.y)) {
                    val sel = selected
                    if (sel != null) {
                        onBeforeChange?.invoke()
                        items.remove(sel)
                        selected = null
                        onChanged?.invoke()
                    }
                    grabbed = null
                    return
                }
                val it = hit(e.x, e.y)
                wasSelected = it != null && it === selected
                grabbed = it
                if (it != null) {
                    if (it !== selected) selected = it
                    cx0 = it.cx
                    cy0 = it.cy
                } else if (selected != null) {
                    selected = null
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val it = grabbed ?: selected ?: return
                grabbed = it
                if (e.pointerCount >= 2) startPinch(e, it)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val it = grabbed ?: return
                val keep = if (e.actionIndex == 0) 1 else 0
                downX = e.getX(keep)
                downY = e.getY(keep)
                cx0 = it.cx
                cy0 = it.cy
                if (e.pointerCount - 1 >= 2) startPinch(e, it)
            }
            MotionEvent.ACTION_MOVE -> {
                val it = grabbed ?: return
                if (!moved) {
                    if (e.pointerCount < 2 && hypot(e.x - downX, e.y - downY) < slop) return
                    moved = true
                    onBeforeChange?.invoke()
                }
                if (e.pointerCount >= 2) {
                    val span = hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0))
                    val ang = Math.toDegrees(atan2((e.getY(1) - e.getY(0)).toDouble(), (e.getX(1) - e.getX(0)).toDouble())).toFloat()
                    it.scale = (scale0 * span / max(1f, span0)).coerceIn(0.25f, 8f)
                    it.rot = rot0 + (ang - ang0)
                    val mx = (e.getX(0) + e.getX(1)) / 2f
                    val my = (e.getY(0) + e.getY(1)) / 2f
                    it.cx = (cx0 + (mx - mid0x) / content.width()).coerceIn(-0.2f, 1.2f)
                    it.cy = (cy0 + (my - mid0y) / content.height()).coerceIn(-0.2f, 1.2f)
                } else {
                    it.cx = (cx0 + (e.x - downX) / content.width()).coerceIn(-0.2f, 1.2f)
                    it.cy = (cy0 + (e.y - downY) / content.height()).coerceIn(-0.2f, 1.2f)
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val it = grabbed
                grabbed = null
                if (moved) {
                    onChanged?.invoke()
                } else if (e.actionMasked == MotionEvent.ACTION_UP && it != null && wasSelected && it.kind == EdItem.TEXT) {
                    onEditText?.invoke(it)
                }
            }
        }
    }

    private fun startPinch(e: MotionEvent, it: EdItem) {
        span0 = hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0))
        ang0 = Math.toDegrees(atan2((e.getY(1) - e.getY(0)).toDouble(), (e.getX(1) - e.getX(0)).toDouble())).toFloat()
        scale0 = it.scale
        rot0 = it.rot
        mid0x = (e.getX(0) + e.getX(1)) / 2f
        mid0y = (e.getY(0) + e.getY(1)) / 2f
        cx0 = it.cx
        cy0 = it.cy
    }
}

/* ======================================================================================
 * Live preview: the picture (photo or playing video) through the adjustment shader.
 * ====================================================================================== */

class FxGlView(ctx: Context) : TextureView(ctx), TextureView.SurfaceTextureListener {
    @Volatile var fx: FxState = FxState()
        set(v) { field = v; kick() }
    /** (u, v) of the 4 corners (bottom-left, bottom-right, top-left, top-right) as the picture is seen. */
    @Volatile var corners: FloatArray = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
        set(v) { field = v; kick() }
    var photo: Bitmap? = null
    var videoRotation = 0
    var videoW = 1
    var videoH = 1
    var onVideoSurface: ((Surface) -> Unit)? = null
    var onGone: (() -> Unit)? = null

    private var thread: HandlerThread? = null
    @Volatile private var gl: Handler? = null
    private var dpy: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var ectx: EGLContext = EGL14.EGL_NO_CONTEXT
    private var esurf: EGLSurface = EGL14.EGL_NO_SURFACE
    private var prog = 0
    private var tex = 0
    private var lut = 0
    private var lutFor: FxState? = null
    private var inner: SurfaceTexture? = null
    private var innerSurface: Surface? = null
    private val stM = FloatArray(16)
    @Volatile private var fresh = false
    private var gotFrame = false
    private var vw = 1
    private var vh = 1
    private var texW = 1
    private var texH = 1
    private val drawNow = Runnable { render() }
    private val quad = buf(floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 0f, 1f, -1f, 1f, 0f, 1f, 1f, 1f, 0f, 1f))

    init {
        surfaceTextureListener = this
    }

    private fun buf(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

    private fun kick() {
        gl?.let {
            it.removeCallbacks(drawNow)
            it.post(drawNow)
        }
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
        val t = HandlerThread("fx-gl").apply { start() }
        thread = t
        val handler = Handler(t.looper)
        gl = handler
        val bmp = photo
        handler.post {
            vw = max(1, w)
            vh = max(1, h)
            if (!setup(st, bmp, handler)) return@post
            if (bmp == null) {
                val sf = innerSurface ?: return@post
                post { onVideoSurface?.invoke(sf) }
            } else {
                render()
            }
        }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
        gl?.post {
            vw = max(1, w)
            vh = max(1, h)
            render()
        }
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        try { onGone?.invoke() } catch (e: Throwable) { Watch.caught(e, "v21_Editor.kt:gone") }
        val h = gl
        gl = null
        val t = thread
        thread = null
        if (h != null) {
            h.post {
                teardown()
                st.release()
            }
            t?.quitSafely()
            // v37: wait for the old drawing thread to finish. Before, when the app came back from the home screen,
            // the new surface was set up first and the late clean-up of the old one then destroyed the NEW
            // surface: the picture or video was gone (black).
            try {
                t?.join(800)
            } catch (e: InterruptedException) {
            }
        } else {
            st.release()
        }
        return false
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) Watch.warn("ed_gl_shader", GLES20.glGetShaderInfoLog(s).take(160))
        return s
    }

    private fun link(v: String, f: String): Int {
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, v))
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, f))
        GLES20.glLinkProgram(p)
        return p
    }

    private fun setup(st: SurfaceTexture, bmp: Bitmap?, handler: Handler): Boolean = try {
        dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        EGL14.eglInitialize(dpy, ver, 0, ver, 1)
        val attrs = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE)
        val configs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        EGL14.eglChooseConfig(dpy, attrs, 0, configs, 0, 1, num, 0)
        ectx = EGL14.eglCreateContext(dpy, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        esurf = EGL14.eglCreateWindowSurface(dpy, configs[0], st, intArrayOf(EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(dpy, esurf, esurf, ectx)
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        tex = t[0]
        val target = if (bmp != null) GLES20.GL_TEXTURE_2D else GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(target, tex)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        if (bmp != null) {
            prog = link(FxShader.VERTEX, FxShader.FRAG_2D)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            texW = bmp.width
            texH = bmp.height
            android.opengl.Matrix.setIdentityM(stM, 0)
            stM[5] = -1f
            stM[13] = 1f
            gotFrame = true
        } else {
            prog = link(FxShader.VERTEX, FxShader.FRAG_OES)
            texW = max(1, videoW)
            texH = max(1, videoH)
            val sti = SurfaceTexture(tex)
            sti.setOnFrameAvailableListener({
                fresh = true
                render()
            }, handler)
            inner = sti
            innerSurface = Surface(sti)
        }
        true
    } catch (e: Throwable) {
        Watch.caught(e, "v21_Editor.kt:glSetup")
        false
    }

    private fun render() {
        if (esurf == EGL14.EGL_NO_SURFACE) return
        try {
            val st = inner
            if (st != null && fresh) {
                fresh = false
                st.updateTexImage()
                st.getTransformMatrix(stM)
                gotFrame = true
            }
            if (!gotFrame) return
            val f = fx
            if (lutFor !== f) {
                if (lut != 0) GLES20.glDeleteTextures(1, intArrayOf(lut), 0)
                lut = FxShader.lutTexture(f)
                lutFor = f
            }
            val c = corners
            val rot = (videoRotation % 360 + 360) % 360
            val applied = if (abs(stM[0]) < 0.5f) 90 else if (stM[0] < 0f) 180 else 0
            val turn = st != null && rot != 0 && applied == 0
            val tc = FloatArray(16)
            for (i in 0 until 4) {
                val u = c[i * 2]
                val v = c[i * 2 + 1]
                val (s, t) = if (!turn) Pair(u, v) else when (rot) {
                    90 -> Pair(1f - v, u)
                    180 -> Pair(1f - u, 1f - v)
                    270 -> Pair(v, 1f - u)
                    else -> Pair(u, v)
                }
                tc[i * 4] = s
                tc[i * 4 + 1] = t
                tc[i * 4 + 3] = 1f
            }
            GLES20.glViewport(0, 0, vw, vh)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(prog)
            val aPos = GLES20.glGetAttribLocation(prog, "aPos")
            val aTex = GLES20.glGetAttribLocation(prog, "aTex")
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 4, GLES20.GL_FLOAT, false, 16, quad)
            GLES20.glEnableVertexAttribArray(aTex)
            GLES20.glVertexAttribPointer(aTex, 4, GLES20.GL_FLOAT, false, 16, buf(tc))
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "uST"), 1, false, stM, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(if (st != null) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D, tex)
            FxShader.bind(prog, FxUniforms(f), lut, 1f / texW, 1f / texH, 0.37f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGL14.eglSwapBuffers(dpy, esurf)
        } catch (e: Throwable) {
            Watch.caught(e, "v21_Editor.kt:glDraw")
        }
    }

    private fun teardown() {
        try {
            innerSurface?.release()
            inner?.release()
        } catch (e: Throwable) {
        }
        innerSurface = null
        inner = null
        if (dpy == EGL14.EGL_NO_DISPLAY) return
        try {
            if (tex != 0) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
            if (lut != 0) GLES20.glDeleteTextures(1, intArrayOf(lut), 0)
            if (prog != 0) GLES20.glDeleteProgram(prog)
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(dpy, esurf)
            EGL14.eglDestroyContext(dpy, ectx)
            EGL14.eglReleaseThread()
        } catch (e: Throwable) {
            Watch.caught(e, "v21_Editor.kt:glEnd")
        }
        esurf = EGL14.EGL_NO_SURFACE
        dpy = EGL14.EGL_NO_DISPLAY
    }
}

/* ======================================================================================
 * Small controls
 * ====================================================================================== */

/** One adjustment: name and value on top, a thin line under it. Drag anywhere on the row; double tap resets. */
class FxSlider(
    ctx: Context,
    private val accent: Int,
    private val label: String,
    private val twoSided: Boolean,
    private val get: () -> Float,
    private val set: (Float) -> Unit,
) : View(ctx) {
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = ctx.dpf(14f)
        color = Color.WHITE
        typeface = Ty.face(500)
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var x0 = 0f
    private var y0 = 0f
    private var v0 = 0f
    private var dragging = false
    private var lastTap = 0L
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(wSpec), context.dp(54))
    }

    private val rtl get() = layoutDirection == LAYOUT_DIRECTION_RTL
    private fun pad() = context.dpf(18f)
    private fun trackW() = max(1f, width - pad() * 2)

    override fun onDraw(c: Canvas) {
        val v = get()
        val pad = pad()
        val n = (v * 100).roundToInt()
        val value = if (twoSided && n > 0) "+$n" else "$n"
        tp.color = Color.WHITE
        tp.textAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        val ty = context.dpf(22f)
        c.drawText(label, if (rtl) width - pad else pad, ty, tp)
        tp.color = if (n != 0) accent else 0x99FFFFFF.toInt()
        tp.textAlign = if (rtl) Paint.Align.LEFT else Paint.Align.RIGHT
        c.drawText(value, if (rtl) pad else width - pad, ty, tp)
        val y = context.dpf(40f)
        fun x(f: Float): Float = if (rtl) width - pad - f * trackW() else pad + f * trackW()
        p.strokeWidth = context.dpf(3f)
        p.color = 0x33FFFFFF
        c.drawLine(x(0f), y, x(1f), y, p)
        val zero = if (twoSided) 0.5f else 0f
        val at = if (twoSided) (v + 1f) / 2f else v
        p.color = accent
        c.drawLine(x(zero), y, x(at.coerceIn(0f, 1f)), y, p)
        if (twoSided) {
            p.color = 0x66FFFFFF
            c.drawCircle(x(0.5f), y, context.dpf(2.5f), p)
        }
        p.color = Color.WHITE
        c.drawCircle(x(at.coerceIn(0f, 1f)), y, context.dpf(if (dragging) 9f else 7f), p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x
                y0 = e.y
                v0 = get()
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    if (abs(e.x - x0) > slop && abs(e.x - x0) > abs(e.y - y0)) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        x0 = e.x
                    } else if (abs(e.y - y0) > slop) {
                        return false
                    }
                }
                if (dragging) {
                    val d = (e.x - x0) / trackW() * (if (twoSided) 2f else 1f) * (if (rtl) -1f else 1f)
                    set((v0 + d).coerceIn(if (twoSided) -1f else 0f, 1f))
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastTap < 320) {
                        set(0f)
                        lastTap = 0L
                    } else {
                        lastTap = now
                    }
                }
                dragging = false
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                invalidate()
            }
        }
        return true
    }
}

/** Tone curves: five dots per channel that move up and down (like the big photo apps). */
class CurvesView(ctx: Context, private val curves: Curves, private val onChange: () -> Unit) : View(ctx) {
    companion object {
        val XS = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        val COLORS = intArrayOf(Color.WHITE, 0xFFFF5A5A.toInt(), 0xFF4CD964.toInt(), 0xFF4DA3FF.toInt())
    }

    var channel = 0
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var grab = -1
    private var lastTap = 0L

    init {
        ensure()
    }

    /** v38: the curves can be reset (undo, crop, clear) to 2 points while this view expects 5: always 5 again. */
    private fun ensure() {
        for (ch in 0..3) {
            val l = curves.pts[ch]
            val ok = l.size == 5 && l.indices.all { abs(l[it][0] - XS[it]) < 0.001f }
            if (!ok) {
                val ys = XS.map { curves.eval(ch, it) }
                l.clear()
                XS.forEachIndexed { i, x -> l.add(floatArrayOf(x, ys[i])) }
            }
        }
    }

    private fun box(): RectF {
        val m = context.dpf(14f)
        return RectF(m, m, width - m, height - m)
    }

    override fun onDraw(c: Canvas) {
        ensure()
        val b = box()
        if (b.width() < 2f || b.height() < 2f || channel !in curves.pts.indices) return
        p.style = Paint.Style.FILL
        p.color = 0x14FFFFFF
        c.drawRoundRect(b, context.dpf(10f), context.dpf(10f), p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = context.dpf(1f)
        p.color = 0x22FFFFFF
        for (k in 1..3) {
            val x = b.left + b.width() * k / 4f
            val y = b.top + b.height() * k / 4f
            c.drawLine(x, b.top, x, b.bottom, p)
            c.drawLine(b.left, y, b.right, y, p)
        }
        for (ch in listOf(0, 1, 2, 3).sortedBy { if (it == channel) 1 else 0 }) {
            val on = ch == channel
            p.color = if (on) COLORS[ch] else alpha(COLORS[ch], 0.3f)
            p.strokeWidth = context.dpf(if (on) 2.5f else 1.5f)
            val path = Path()
            for (k in 0..64) {
                val x = k / 64f
                val y = curves.eval(ch, x)
                val px = b.left + x * b.width()
                val py = b.bottom - y * b.height()
                if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            c.drawPath(path, p)
        }
        p.style = Paint.Style.FILL
        curves.pts[channel].forEachIndexed { i, pt ->
            val px = b.left + pt[0] * b.width()
            val py = b.bottom - pt[1] * b.height()
            p.color = Color.BLACK
            c.drawCircle(px, py, context.dpf(if (i == grab) 9f else 7f), p)
            p.color = COLORS[channel]
            c.drawCircle(px, py, context.dpf(if (i == grab) 7f else 5f), p)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        ensure()
        val b = box()
        // v37: no drawing area yet (keyboard open, panel still sizing): nothing to grab.
        if (b.width() < 2f || b.height() < 2f || channel !in curves.pts.indices) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val fx = ((e.x - b.left) / b.width()).coerceIn(0f, 1f)
                grab = XS.indices.minByOrNull { abs(XS[it] - fx) } ?: -1
                val now = SystemClock.uptimeMillis()
                if (now - lastTap < 320) {
                    curves.pts[channel].forEachIndexed { i, pt -> pt[1] = XS.getOrElse(i) { pt[0] } }
                    grab = -1
                    onChange()
                }
                lastTap = now
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (grab !in curves.pts[channel].indices) return true
                curves.pts[channel][grab][1] = ((b.bottom - e.y) / b.height()).coerceIn(0f, 1f)
                onChange()
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                grab = -1
                invalidate()
            }
        }
        return true
    }
}

/* ======================================================================================
 * The editor
 * ====================================================================================== */

class MediaEditor private constructor(
    private val act: BaseActivity,
    private val photoUri: Uri?,
    private val videoPath: String?,
    private val info: VideoInfo?,
    private val startTool: String,
    private val onPhoto: ((String) -> Unit)?,
    private val onVideo: ((VideoEdits, String) -> Unit)?,
    /** v35: a video that is part of an album: no caption or send here, ✓ goes on (the album's caption is used). */
    private val album: Boolean = false,
    private val firstCaption: String = "",
) {
    companion object {
        val COLORS = intArrayOf(Color.WHITE, Color.BLACK, 0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFCC00.toInt(), 0xFF34C759.toInt(),
            0xFF30D5C8.toInt(), 0xFF007AFF.toInt(), 0xFF5856D6.toInt(), 0xFFAF52DE.toInt(), 0xFFFF2D92.toInt(), 0xFFA2845E.toInt(), 0xFF8E8E93.toInt())
        val TINTS = intArrayOf(0, 0xFFFF6B6B.toInt(), 0xFFFFA94D.toInt(), 0xFFFFE066.toInt(), 0xFF69DB7C.toInt(), 0xFF4DABF7.toInt(), 0xFF9775FA.toInt(), 0xFFF783AC.toInt())

        /** Photo: [start] = "adjust" | "draw" | "text". [done] gets the saved picture. */
        fun photo(act: BaseActivity, uri: Uri, start: String = "adjust", done: (String) -> Unit) = open(act) {
            MediaEditor(act, uri, null, null, start, done, null)
        }

        fun video(act: BaseActivity, path: String, info: VideoInfo, album: Boolean = false, caption: String = "", done: (VideoEdits, String) -> Unit) = open(act) {
            MediaEditor(act, null, path, info, "trim", null, done, album, caption)
        }

        private fun open(act: BaseActivity, make: () -> MediaEditor) {
            try {
                make().show()
            } catch (e: Throwable) {
                Watch.caught(e, "v21_Editor.kt:open")
                Toast.makeText(act, Txt.cantOpenPhoto, Toast.LENGTH_LONG).show()
            }
        }
    }

    private val isVideo = videoPath != null
    private val s: Mg = act.darkScheme()
    private val dialog = Dialog(act, android.R.style.Theme_Black_NoTitleBar)
    private val root = FrameLayout(act)
    /** The column with the bar, the picture and the tools (everything under the text box). */
    private val body = act.column()
    private val stage = FrameLayout(act)
    private var glView = FxGlView(act)
    private val layer = EdLayer(act, s.primary)
    private val loading = LoadingIndicator(act, s.primary)
    private val panel = FrameLayout(act)
    private val tabRow = act.row()
    private val tabs = ArrayList<Pair<String, LinearLayout>>()
    private val panels = HashMap<String, View>()
    private val fx = FxState()
    private val ed = VideoEdits(0L, if (info != null) min(info.durMs, VideoPlan.MAX_SEC * 1000L) else 0L)
    private val history = ArrayList<List<EdItem>>()
    private val main = Handler(Looper.getMainLooper())
    private val undoBtn: FrameLayout
    private val doneBtn: FrameLayout
    private val saveBtn: FrameLayout
    private var lastTap = 0L
    private var saving = false
    private val caption = EditText(act)
    private val capPanel = act.column()
    private var kit: CaptionKit? = null
    private var cropView: FreeCropView? = null
    private var cropRead: TextView? = null
    private val textBox = FrameLayout(act)
    private val textInput = EditText(act)
    private var editingText: EdItem? = null
    private var imeUp = false
    private var player: MediaPlayer? = null
    private var playing = false
    private var basePath: String? = null
    private var ownBase = false
    private var aspect = 1f
    private var tool = ""
    private var busy = false
    private var closed = false
    private var trim: TrimBar? = null
    private var trimInfo: TextView? = null
    private var playIcon: SvgIcon? = null
    private var textFont = "tajawal"
    private var textColor = Color.WHITE
    private var textStyle = 0
    private var textAlign = 1
    private val refreshers = ArrayList<() -> Unit>()

    // One seek at a time: a new one waits for the last to finish (many queued seeks froze the picture,
    // above all when going back), and the loop never re-seeks while a seek is still running.
    private var seeking = false
    private var nextSeek = -1L
    private var nextExact = false
    private var dragging = false
    private var playAfterDrag = false

    private fun seekPlayer(ms: Long, exact: Boolean) {
        val mp = player ?: return
        if (seeking) {
            nextSeek = ms
            nextExact = exact
            return
        }
        seeking = true
        try {
            if (Build.VERSION.SDK_INT >= 26) mp.seekTo(ms, if (exact) MediaPlayer.SEEK_CLOSEST else MediaPlayer.SEEK_CLOSEST_SYNC)
            else mp.seekTo(ms.toInt())
        } catch (e: Throwable) {
            seeking = false
        }
    }

    private fun seekDone() {
        seeking = false
        if (nextSeek >= 0) {
            val ms = nextSeek
            nextSeek = -1L
            seekPlayer(ms, nextExact)
        }
    }

    private val loop = object : Runnable {
        override fun run() {
            val mp = player
            if (mp != null && playing && !seeking && !dragging) {
                try {
                    val pos = mp.currentPosition.toLong()
                    if (pos >= ed.endMs || (Build.VERSION.SDK_INT >= 26 && pos < ed.startMs - 400)) seekPlayer(ed.startMs, true)
                    trim?.playhead = pos
                } catch (e: Throwable) {
                }
            }
            if (!closed) main.postDelayed(this, 80)
        }
    }

    init {
        root.setBackgroundColor(Color.BLACK)
        val col = body
        val top = act.topBar(Color.BLACK)
        top.addView(act.iconButton(R.drawable.ic_close, Color.WHITE, Txt.cancel) { cancel() })
        top.addView(View(act), lp(0, 1, 1f))
        undoBtn = svgButton(EdIcons.UNDO, Tx6.edUndo) { undo() }
        undoBtn.alpha = 0.35f
        top.addView(undoBtn, lp(act.dp(48), act.dp(48)))
        doneBtn = FrameLayout(act).apply {
            isClickable = true
            contentDescription = Txt.done
            setOnClickListener { finish() }
        }
        val doneCircle = FrameLayout(act).apply {
            background = rippleRound(s.onPrimary, act.dpf(23f), s.primary)
            isDuplicateParentStateEnabled = true
        }
        // v35: a drawn ✓, a little bigger.
        doneCircle.addView(SvgIcon(act, Icons35.CHECK, s.onPrimary), flp(act.dp(28), act.dp(28), Gravity.CENTER))
        doneBtn.addView(doneCircle, flp(act.dp(46), act.dp(46), Gravity.CENTER))
        saveBtn = svgButton(Icons35.DOWNLOAD, Txt.saveToGallery) { saveCopy() }
        saveBtn.visibility = if (isVideo) View.GONE else View.VISIBLE
        top.addView(saveBtn, lp(act.dp(48), act.dp(48)))
        top.addView(doneBtn, lp(act.dp(52), act.dp(52)).apply { marginEnd = act.dp(4) })
        if (isVideo && !album) doneBtn.visibility = View.GONE
        col.addView(top)

        stage.addView(layer, flp(MATCH, MATCH))
        stage.addView(loading, flp(act.dp(48), act.dp(48), Gravity.CENTER))
        stage.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob -> if (r - l != orr - ol || b - t != ob - ot) stage.post { fit() } }
        stage.setOnClickListener { if (isVideo) togglePlay() }
        col.addView(stage, lp(MATCH, 0, 1f))
        col.addView(panel, lp(MATCH, act.dp(212)))

        if (isVideo && !album) {
            val line = act.row().apply {
                gravity = Gravity.BOTTOM
                setPadding(act.dp(12), act.dp(4), act.dp(12), act.dp(4))
            }
            // v35: the box sits right above the keyboard, with our emoji (and a keyboard key) and the formatting menu.
            val field = act.row().apply {
                gravity = Gravity.BOTTOM
                background = rounded(0x1AFFFFFF, act.dpf(24f))
                minimumHeight = act.dp(44)
            }
            caption.hint = Tx6.videoCaption
            caption.style(Ty.bodyLarge, Color.WHITE)
            caption.setHintTextColor(0x99FFFFFF.toInt())
            caption.background = null
            caption.setPadding(act.dp(18), act.dp(10), act.dp(4), act.dp(10))
            caption.minHeight = act.dp(44)
            caption.maxLines = 3
            caption.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            caption.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            caption.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            caption.filters = Limits.captionFilters()
            field.addView(caption, lp(0, WRAP, 1f))
            (act as? V3Activity)?.let { v3 ->
                val k = CaptionKit(v3, s, caption, capPanel, Limits.EDITOR_CAPTION, 0xCCFFFFFF.toInt())
                k.onWriting = { writing(it) }
                kit = k
                field.addView(k.button, lp(act.dp(44), act.dp(44)))
            }
            if (firstCaption.isNotEmpty()) RichCap.into(s, caption, firstCaption)
            line.addView(field, lp(0, WRAP, 1f))
            val send = FrameLayout(act).apply {
                background = rippleRound(s.onPrimary, act.dpf(22f), s.primary)
                isClickable = true
                contentDescription = Txt.send
                setOnClickListener { finish() }
                val v3 = act as? V3Activity
                if (v3 != null && isVideo && onVideo != null && v3 is V3ChannelActivity) setOnLongClickListener {
                    Sched.pickTime(v3, s) { at -> Sched.nextAt = at; finish() }
                    true
                }
                addView(act.icon(R.drawable.ic_send, s.onPrimary, 22), flp(act.dp(22), act.dp(22), Gravity.CENTER))
            }
            line.addView(send, lp(act.dp(44), act.dp(44)).apply { marginStart = act.dp(8) })
            col.addView(line, lp(MATCH, WRAP))
            col.addView(capPanel, lp(MATCH, WRAP))
        }

        tabRow.gravity = Gravity.CENTER
        tabRow.setPadding(act.dp(4), act.dp(2), act.dp(4), act.dp(6))
        val list = ArrayList<Triple<String, String, String>>()
        if (isVideo) list.add(Triple("trim", EdIcons.CUT, Tx6.edTrim))
        list.add(Triple("crop", EdIcons.CROP, Txt.crop))
        list.add(Triple("adjust", EdIcons.TUNE, Txt.adjust))
        list.add(Triple("curves", EdIcons.CURVES, Tx6.edCurves))
        list.add(Triple("draw", EdIcons.BRUSH, Tx6.edDraw))
        list.add(Triple("text", EdIcons.TEXT, Tx6.edText))
        list.forEach { (id, icon, label) ->
            val t = act.column().apply {
                gravity = Gravity.CENTER
                isClickable = true
                background = rippleRound(Color.WHITE, act.dpf(14f))
                contentDescription = label
                setOnClickListener { pick(id) }
                setPadding(0, act.dp(6), 0, act.dp(4))
            }
            t.addView(SvgIcon(act, icon, 0x99FFFFFF.toInt()), lp(act.dp(22), act.dp(22)))
            t.addView(act.text(label, Ty.labelSmall, 0x99FFFFFF.toInt(), 1).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = act.dp(2) })
            tabs.add(id to t)
            tabRow.addView(t, lp(0, WRAP, 1f))
        }
        col.addView(tabRow, lp(MATCH, WRAP))
        root.addView(col, flp(MATCH, MATCH))
        buildTextBox()
        root.addView(textBox, flp(MATCH, MATCH))

        layer.onBeforeChange = { snapshot() }
        layer.onChanged = { refreshUndo() }
        layer.onEditText = { openText(it) }
        layer.onSelect = { sel -> if (sel != null && sel.kind == EdItem.TEXT) adoptText(sel) }

        dialog.setContentView(root)
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                when {
                    textBox.visibility == View.VISIBLE -> closeText(true)
                    kit?.hidePanel() == true -> {}
                    !busy -> cancel()
                }
                true
            } else {
                false
            }
        }
    }

    /** While writing the caption (keyboard or emoji up): the tools step aside so the box sits right above them. */
    private fun writing(on: Boolean) {
        // v47: not while a text is being written on the picture: the picture keeps its size (see holdBody).
        if (on && textBox.visibility == View.VISIBLE) return
        val v = if (on) View.GONE else View.VISIBLE
        if (panel.visibility == v) return
        panel.visibility = v
        tabRow.visibility = v
        stage.post { fit() }
    }

    private fun svgButton(d: String, desc: String, onClick: () -> Unit): FrameLayout = FrameLayout(act).apply {
        isClickable = true
        contentDescription = desc
        background = rippleRound(Color.WHITE, act.dpf(22f))
        setOnClickListener { onClick() }
        addView(SvgIcon(act, d, Color.WHITE), flp(act.dp(24), act.dp(24), Gravity.CENTER))
    }

    private fun show() {
        dialog.show()
        Overlays.track(dialog)
        dialog.window?.let { w ->
            w.setLayout(MATCH, MATCH)
            w.setBackgroundDrawable(ColorDrawable(Color.BLACK))
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            w.statusBarColor = Color.BLACK
            w.navigationBarColor = Color.BLACK
            @Suppress("DEPRECATION")
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        }
        // v35: the caption stays right above the keyboard (Android 11+ by the keyboard's own inset).
        ImeAware.install(dialog.window, root) { up ->
            imeUp = up
            if (!up && textBox.visibility != View.VISIBLE) holdBody(false)
            if (up) writing(true) else root.postDelayed({ if (kit?.panelShown() != true) writing(false) }, 160)
        }
        main.post(loop)
        if (isVideo) startVideo() else loadPhoto()
        pick(if (isVideo) "trim" else startTool, first = true)
    }

    /* ---------- the picture ---------- */

    private fun loadPhoto() {
        val app = act.applicationContext
        val uri = photoUri ?: return cancel()
        Thread {
            val path = SafeImages.import(app, uri, maxSide = 2560)
            val prev = path?.let { decodeFile(it, 1600) }
            act.runOnUiThread {
                if (closed) return@runOnUiThread
                if (path == null || prev == null) {
                    SwipeSnack.show(root, s, Txt.cantOpenPhoto)
                    root.postDelayed({ cancel() }, 1400)
                    return@runOnUiThread
                }
                basePath = path
                showPhoto(prev)
            }
        }.start()
    }

    private fun decodeFile(path: String, side: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= side) sample *= 2
        val b = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 })
        if (b != null && max(b.width, b.height) > side) {
            val k = side.toFloat() / max(b.width, b.height)
            Bitmap.createScaledBitmap(b, max(1, (b.width * k).toInt()), max(1, (b.height * k).toInt()), true)
        } else b
    } catch (e: Throwable) {
        Watch.caught(e, "v21_Editor.kt:decode")
        null
    }

    private fun showPhoto(b: Bitmap) {
        stage.removeView(glView)
        glView = FxGlView(act).apply { photo = b }
        glView.fx = fx.copy()
        aspect = b.width.toFloat() / max(1, b.height)
        stage.addView(glView, 0, flp(1, 1, Gravity.CENTER))
        loading.visibility = View.GONE
        glView.alpha = 0f
        glView.animate().alpha(1f).setDuration(220).start()
        fit()
    }

    private fun startVideo() {
        val inf = info ?: return
        glView.videoRotation = inf.rotation
        glView.videoW = inf.w
        glView.videoH = inf.h
        glView.fx = fx.copy()
        glView.onVideoSurface = { sf -> openPlayer(sf) }
        glView.onGone = { releasePlayer() }
        refreshVideoShape()
        stage.addView(glView, 0, flp(1, 1, Gravity.CENTER))
        fit()
    }

    private fun openPlayer(sf: Surface) {
        if (closed) return
        try {
            val mp = MediaPlayer()
            mp.setSurface(sf)
            mp.setDataSource(videoPath)
            mp.setOnPreparedListener {
                if (closed) return@setOnPreparedListener
                loading.visibility = View.GONE
                applyMute()
                try {
                    seekPlayer(ed.startMs, true)
                    it.start()
                    playing = true
                } catch (e: Throwable) {
                }
            }
            mp.setOnSeekCompleteListener { seekDone() }
            mp.setOnErrorListener { _, what, extra ->
                Watch.warn("ed_player", "$what/$extra")
                true
            }
            mp.prepareAsync()
            player = mp
        } catch (e: Throwable) {
            Watch.caught(e, "v21_Editor.kt:player")
        }
    }

    private fun releasePlayer() {
        val mp = player ?: return
        player = null
        playing = false
        try {
            mp.stop()
        } catch (e: Throwable) {
        }
        try {
            mp.release()
        } catch (e: Throwable) {
        }
    }

    private fun togglePlay() {
        val mp = player ?: return
        try {
            if (playing) {
                mp.pause()
                playing = false
            } else {
                mp.start()
                playing = true
            }
        } catch (e: Throwable) {
        }
        playIcon?.set(if (playing) Icons20.PAUSE else Icons20.PLAY)
    }

    private fun applyMute() {
        val v = if (ed.mute) 0f else 1f
        try {
            player?.setVolume(v, v)
        } catch (e: Throwable) {
        }
    }

    /** Video crop (a free box, or an older ready shape + zoom), as the corners of the part that is kept. */
    private fun refreshVideoShape() {
        val inf = info ?: return
        val b = VCrop.box(ed.crop, ed.zoom, inf.shownW.toFloat(), inf.shownH.toFloat())
        aspect = b[4] / max(1f, b[5])
        glView.corners = floatArrayOf(b[0], b[1], b[2], b[1], b[0], b[3], b[2], b[3])
        fit()
    }

    /** The picture as big as fits in the stage, centred; the drawn layer sits exactly on it. */
    private fun fit() {
        val W = stage.width - act.dp(16)
        val H = stage.height - act.dp(16)
        if (W <= 0 || H <= 0) return
        var w = W
        var h = (W / aspect).roundToInt()
        if (h > H) {
            h = H
            w = (H * aspect).roundToInt()
        }
        val lpv = glView.layoutParams as? FrameLayout.LayoutParams
        if (lpv != null && (lpv.width != w || lpv.height != h)) {
            lpv.width = w
            lpv.height = h
            lpv.gravity = Gravity.CENTER
            glView.layoutParams = lpv
        }
        val left = (stage.width - w) / 2f
        val top = (stage.height - h) / 2f
        layer.setContent(RectF(left, top, left + w, top + h))
        cropView?.setContent(RectF(left, top, left + w, top + h))
    }

    private fun pushFx() {
        glView.fx = fx.copy()
    }

    /* ---------- tools ---------- */

    private fun pick(id: String, first: Boolean = false) {
        if (id == "crop" && !isVideo) {
            cropPhoto()
            return
        }
        if (id == tool) return
        if (tool == "crop" && isVideo) endFreeCrop()
        tool = id
        if (id == "crop" && isVideo) startFreeCrop()
        tabs.forEach { (k, v) ->
            val on = k == id
            val c = if (on) s.primary else 0x99FFFFFF.toInt()
            (v.getChildAt(0) as SvgIcon).color = c
            (v.getChildAt(1) as TextView).setTextColor(c)
        }
        // v37: the caption's emoji panel / keyboard close when another tool opens (moving emoji + video + a
        // new tool together used to run out of memory on some phones), and a tool that fails to build is skipped
        // instead of closing the app.
        kit?.hidePanel()
        act.hideKeyboard()
        val view = panels[id] ?: try {
            buildPanel(id).also { panels[id] = it }
        } catch (e: Throwable) {
            Watch.caught(e, "v21_Editor.kt:panel_$id")
            View(act)
        }
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        panel.removeAllViews()
        panel.addView(view, flp(MATCH, MATCH))
        if (!first) {
            view.alpha = 0f
            view.translationY = act.dpf(10f)
            view.animate().alpha(1f).translationY(0f).setDuration(200).start()
        }
        layer.mode = when (id) {
            "draw" -> if (layer.tool == 5) EdLayer.SHAPE else EdLayer.DRAW
            "text", "sticker" -> EdLayer.MOVE
            else -> EdLayer.OFF
        }
        if (id != "text" && id != "sticker") layer.selected = null
        refreshers.forEach { it() }
    }

    private fun buildPanel(id: String): View = when (id) {
        "trim" -> trimPanel()
        "crop" -> videoCropPanel()
        "adjust" -> adjustPanel()
        "curves" -> curvesPanel()
        "draw" -> drawPanel()
        "text" -> textPanel()
        else -> stickerPanel()
    }

    private fun trimPanel(): View {
        val inf = info ?: return View(act)
        val col = act.column().apply { setPadding(act.dp(16), act.dp(10), act.dp(16), act.dp(8)) }
        val tb = TrimBar(act, s, videoPath ?: "", inf.durMs)
        trim = tb
        tb.onDrag = { ms ->
            if (!dragging) {
                dragging = true
                playAfterDrag = playing
                if (playing) try {
                    player?.pause()
                } catch (e: Throwable) {
                }
            }
            tb.playhead = ms
            seekPlayer(ms, false)
        }
        tb.onChange = { st, en ->
            ed.startMs = st
            ed.endMs = en
            dragging = false
            seekPlayer(st, true)
            tb.playhead = st
            if (playAfterDrag) try {
                player?.start()
            } catch (e: Throwable) {
            }
            playAfterDrag = false
            refreshTrimInfo()
        }
        tb.background = rounded(0x14FFFFFF, act.dpf(8f))
        tb.clipToOutline = true
        col.addView(tb, lp(MATCH, act.dp(56)))
        val row = act.row().apply { gravity = Gravity.CENTER_VERTICAL }
        val play = svgButton(Icons20.PAUSE, Tx6.edPlay) { togglePlay() }
        playIcon = play.getChildAt(0) as SvgIcon
        row.addView(play, lp(act.dp(44), act.dp(44)))
        val t = act.text("", Ty.labelLarge, Color.WHITE, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
        trimInfo = t
        row.addView(t, lp(0, WRAP, 1f).apply { marginStart = act.dp(8) })
        val mute = act.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            setPadding(act.dp(12), 0, act.dp(14), 0)
            minimumHeight = act.dp(36)
        }
        val mi = SvgIcon(act, EdIcons.MUTE, Color.WHITE)
        mute.addView(mi, lp(act.dp(18), act.dp(18)))
        mute.addView(act.text(Tx6.videoMute, Ty.labelLarge, Color.WHITE, 1), lp(WRAP, WRAP).apply { marginStart = act.dp(6) })
        fun paintMute() {
            mute.background = rippleRound(Color.WHITE, act.dpf(18f), if (ed.mute) s.error else 0x26FFFFFF)
        }
        paintMute()
        mute.setOnClickListener {
            ed.mute = !ed.mute
            applyMute()
            paintMute()
            refreshTrimInfo()
        }
        if (inf.hasAudio) row.addView(mute)
        col.addView(row, lp(MATCH, WRAP).apply { topMargin = act.dp(10) })
        refreshTrimInfo()
        return col
    }

    private fun refreshTrimInfo() {
        val inf = info ?: return
        val t = trimInfo ?: return
        val sec = (ed.lenMs() / 1000).toInt()
        val plan = VideoPlan.plan(inf, ed)
        val mb = ((plan.vbit + plan.abit).toLong() * max(1, sec) / 8) / 1048576f
        t.text = Waves.time(sec) + " · " + String.format(Locale.US, "≈ %.1f MB", mb)
        t.setTextColor(if (sec > VideoPlan.MAX_SEC) s.error else Color.WHITE)
    }

    /** v35: free crop: the whole frame with a box you drag (corners, sides or the middle). No ready-made shapes. */
    private fun videoCropPanel(): View {
        val col = act.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(act.dp(16), act.dp(18), act.dp(16), act.dp(8))
        }
        col.addView(act.text(Tx35.edCropHint, Ty.bodyMedium, 0xCCFFFFFF.toInt(), 2).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
        col.addView(resetChip { cropView?.setRect(floatArrayOf(0f, 0f, 1f, 1f), true) }, lp(WRAP, act.dp(36)).apply { topMargin = act.dp(16) })
        return col
    }

    private fun startFreeCrop() {
        val inf = info ?: return
        // The whole frame is shown while cropping; the kept part is the box.
        glView.corners = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
        aspect = inf.shownW.toFloat() / max(1, inf.shownH)
        val cv = cropView ?: FreeCropView(act).also {
            cropView = it
            stage.addView(it, flp(MATCH, MATCH))
            val rd = act.text("", Ty.labelLarge, Color.WHITE, 1).apply {
                gravity = Gravity.CENTER
                setPadding(act.dp(14), act.dp(6), act.dp(14), act.dp(6))
                background = rounded(0xB3000000.toInt(), act.dpf(16f))
                textDirection = View.TEXT_DIRECTION_LTR
            }
            cropRead = rd
            stage.addView(rd, flp(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = act.dp(10) })
            it.onChange = { r ->
                val iw = (r[2] - r[0]) * inf.shownW
                val ih = (r[3] - r[1]) * inf.shownH
                rd.text = "${iw.roundToInt()} × ${ih.roundToInt()}"
                ed.crop = if (r[0] <= 0.002f && r[1] <= 0.002f && r[2] >= 0.998f && r[3] >= 0.998f) "orig" else VCrop.str(r)
            }
        }
        cv.setRect(VCrop.rect(ed.crop, ed.zoom, inf.shownW.toFloat(), inf.shownH.toFloat()), false)
        cv.visibility = View.VISIBLE
        cropRead?.visibility = View.VISIBLE
        cv.onChange?.invoke(cv.rect())
        // v37: texts, stickers and drawings stay on screen while cropping (they looked lost before).
        layer.visibility = View.VISIBLE
        fit()
    }

    private fun endFreeCrop() {
        val cv = cropView ?: return
        val r = cv.rect()
        ed.crop = if (r[0] <= 0.002f && r[1] <= 0.002f && r[2] >= 0.998f && r[3] >= 0.998f) "orig" else VCrop.str(r)
        ed.zoom = 1f
        cv.visibility = View.GONE
        cropRead?.visibility = View.GONE
        layer.visibility = View.VISIBLE
        refreshVideoShape()
        refreshTrimInfo()
    }

    /** A small see-through pill: ↺ Reset. */
    private fun resetChip(onClick: () -> Unit): View {
        val r = act.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rippleRound(Color.WHITE, act.dpf(18f), 0x26FFFFFF)
            setPadding(act.dp(12), 0, act.dp(14), 0)
            isClickable = true
            setOnClickListener { onClick() }
        }
        r.addView(SvgIcon(act, Icons35.RESET, Color.WHITE), lp(act.dp(18), act.dp(18)))
        r.addView(act.text(Tx35.edReset, Ty.labelLarge, Color.WHITE, 1), lp(WRAP, WRAP).apply { marginStart = act.dp(6) })
        return r
    }

    private fun adjustPanel(): View {
        val col = act.column().apply { setPadding(0, act.dp(4), 0, act.dp(12)) }
        fun add(label: String, two: Boolean, get: () -> Float, set: (Float) -> Unit) {
            val sl = FxSlider(act, s.primary, label, two, get) { v -> set(v); pushFx() }
            refreshers.add { sl.invalidate() }
            col.addView(sl, lp(MATCH, WRAP))
        }
        add(Tx6.fxEnhance, false, { fx.enhance }) { fx.enhance = it }
        add(Tx6.fxExposure, true, { fx.exposure }) { fx.exposure = it }
        add(Tx6.fxContrast, true, { fx.contrast }) { fx.contrast = it }
        add(Tx6.fxSaturation, true, { fx.saturation }) { fx.saturation = it }
        add(Tx6.fxWarmth, true, { fx.warmth }) { fx.warmth = it }
        add(Tx6.fxFade, false, { fx.fade }) { fx.fade = it }
        add(Tx6.fxHighlights, true, { fx.highlights }) { fx.highlights = it }
        add(Tx6.fxShadows, true, { fx.shadows }) { fx.shadows = it }
        add(Tx6.fxVignette, false, { fx.vignette }) { fx.vignette = it }
        add(Tx6.fxGrain, false, { fx.grain }) { fx.grain = it }
        add(Tx6.fxSharpen, false, { fx.sharpen }) { fx.sharpen = it }
        col.addView(tintRow(Tx6.fxTintShadows, { fx.tintShadow }) { fx.tintShadow = it })
        col.addView(tintRow(Tx6.fxTintHighlights, { fx.tintHighlight }) { fx.tintHighlight = it })
        // v35: one tap back to the start.
        col.addView(resetChip {
            fx.enhance = 0f; fx.exposure = 0f; fx.contrast = 0f; fx.saturation = 0f; fx.warmth = 0f; fx.fade = 0f
            fx.highlights = 0f; fx.shadows = 0f; fx.vignette = 0f; fx.grain = 0f; fx.sharpen = 0f
            fx.tintShadow = 0; fx.tintHighlight = 0
            refreshers.forEach { it() }
            pushFx()
        }, lp(WRAP, act.dp(36)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = act.dp(12) })
        return ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            addView(col)
        }
    }

    private fun tintRow(label: String, get: () -> Int, set: (Int) -> Unit): View {
        val col = act.column().apply { setPadding(act.dp(18), act.dp(8), act.dp(18), act.dp(4)) }
        col.addView(act.text(label, Ty.labelLarge, Color.WHITE, 1))
        val row = act.row().apply { gravity = Gravity.CENTER_VERTICAL }
        val dots = ArrayList<Pair<Int, View>>()
        fun paint() = dots.forEach { (c, v) ->
            val on = get() == c
            v.background = if (c == 0) stroke(act.dpf(14f), act.dp(if (on) 3 else 2), if (on) Color.WHITE else 0x66FFFFFF)
            else stroke(act.dpf(14f), act.dp(if (on) 3 else 0), Color.WHITE, c)
        }
        TINTS.forEach { c ->
            val v = View(act).apply {
                isClickable = true
                setOnClickListener {
                    set(c)
                    paint()
                    pushFx()
                }
            }
            dots.add(c to v)
            row.addView(v, lp(act.dp(28), act.dp(28)).apply { marginEnd = act.dp(10) })
        }
        paint()
        refreshers.add { paint() }
        col.addView(row, lp(MATCH, WRAP).apply { topMargin = act.dp(6) })
        return col
    }

    private fun curvesPanel(): View {
        val col = act.column().apply { setPadding(act.dp(12), act.dp(6), act.dp(12), act.dp(4)) }
        val cv = CurvesView(act, fx.curves) { pushFx() }
        val row = act.row().apply { gravity = Gravity.CENTER }
        val chips = ArrayList<TextView>()
        listOf(Tx6.cvAll, Tx6.cvRed, Tx6.cvGreen, Tx6.cvBlue).forEachIndexed { i, label ->
            val t = act.text(label, Ty.labelLarge, Color.WHITE, 1).apply {
                gravity = Gravity.CENTER
                setPadding(act.dp(14), 0, act.dp(14), 0)
                isClickable = true
            }
            fun paint() = chips.forEachIndexed { k, v ->
                v.background = rounded(if (k == cv.channel) alpha(CurvesView.COLORS[k], 0.28f) else 0x1AFFFFFF, act.dpf(15f))
                v.setTextColor(if (k == cv.channel) CurvesView.COLORS[k] else Color.WHITE)
            }
            t.setOnClickListener {
                cv.channel = i
                paint()
            }
            chips.add(t)
            row.addView(t, lp(WRAP, act.dp(30)).apply { marginEnd = act.dp(6) })
            if (i == 3) paint()
        }
        row.addView(resetChip {
            fx.curves.reset()
            cv.invalidate()
            pushFx()
        }, lp(WRAP, act.dp(30)))
        col.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(row) }, lp(MATCH, WRAP))
        col.addView(cv, lp(MATCH, 0, 1f).apply { topMargin = act.dp(4) })
        col.addView(act.text(Tx6.cvHint, Ty.labelSmall, 0x99FFFFFF.toInt(), 1).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
        return col
    }

    private fun colorRow(get: () -> Int, set: (Int) -> Unit): View {
        val row = act.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(12), 0, act.dp(12), 0)
        }
        val dots = ArrayList<Pair<Int, View>>()
        fun paint() = dots.forEach { (c, v) ->
            val on = get() == c
            v.background = stroke(act.dpf(16f), act.dp(if (on) 3 else 1), if (on) s.primary else 0x55FFFFFF, c)
            v.scaleX = if (on) 1.12f else 1f
            v.scaleY = if (on) 1.12f else 1f
        }
        COLORS.forEach { c ->
            val v = View(act).apply {
                isClickable = true
                setOnClickListener {
                    set(c)
                    paint()
                }
            }
            dots.add(c to v)
            row.addView(v, lp(act.dp(30), act.dp(30)).apply { marginEnd = act.dp(10) })
        }
        paint()
        refreshers.add { paint() }
        return HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun toolButton(d: String, desc: String, onClick: () -> Unit): FrameLayout = FrameLayout(act).apply {
        isClickable = true
        contentDescription = desc
        setOnClickListener { onClick() }
        addView(SvgIcon(act, d, Color.WHITE), flp(act.dp(22), act.dp(22), Gravity.CENTER))
    }

    private fun drawPanel(): View {
        val col = act.column().apply { setPadding(0, act.dp(8), 0, act.dp(4)) }
        val tools = act.row().apply { gravity = Gravity.CENTER }
        val shapesRow = act.row().apply { gravity = Gravity.CENTER }
        val toolViews = ArrayList<FrameLayout>()
        val shapeViews = ArrayList<FrameLayout>()
        fun paint() {
            toolViews.forEachIndexed { i, v -> v.background = rippleRound(Color.WHITE, act.dpf(20f), if (i == layer.tool) alpha(s.primary, 0.35f) else 0) }
            shapeViews.forEachIndexed { i, v ->
                val on = if (i < 5) i == layer.shape else layer.fill
                v.background = rippleRound(Color.WHITE, act.dpf(18f), if (on) alpha(s.primary, 0.35f) else 0x14FFFFFF)
            }
            shapesRow.visibility = if (layer.tool == 5) View.VISIBLE else View.GONE
            if (tool == "draw") layer.mode = if (layer.tool == 5) EdLayer.SHAPE else EdLayer.DRAW
        }
        listOf(EdIcons.PEN to Tx6.drPen, EdIcons.MARKER to Tx6.drMarker, EdIcons.NEON to Tx6.drNeon, EdIcons.ARROW to Tx6.drArrow,
            EdIcons.ERASER to Tx6.drEraser, EdIcons.SHAPES to Tx6.drShapes).forEachIndexed { i, (d, label) ->
            val b = toolButton(d, label) {
                layer.tool = i
                paint()
            }
            toolViews.add(b)
            tools.addView(b, lp(act.dp(44), act.dp(40)).apply { marginEnd = act.dp(2) })
        }
        val clear = toolButton(EdIcons.CLEAR, Tx6.drClear) {
            if (layer.items.none { it.kind == EdItem.STROKE || it.kind == EdItem.SHAPE }) return@toolButton
            snapshot()
            layer.items.removeAll { it.kind == EdItem.STROKE || it.kind == EdItem.SHAPE }
            layer.invalidate()
            refreshUndo()
        }
        tools.addView(clear, lp(act.dp(44), act.dp(40)))
        col.addView(tools, lp(MATCH, WRAP))
        listOf(EdIcons.RECT, EdIcons.CIRCLE, EdIcons.STAR, EdIcons.BUBBLE, EdIcons.ARROW, EdIcons.FILL).forEachIndexed { i, d ->
            val b = toolButton(d, if (i == 5) Tx6.drFill else Tx6.drShapes) {
                if (i < 5) layer.shape = i else layer.fill = !layer.fill
                paint()
            }
            shapeViews.add(b)
            shapesRow.addView(b, lp(act.dp(40), act.dp(36)).apply { marginEnd = act.dp(6) })
        }
        col.addView(shapesRow, lp(MATCH, WRAP).apply { topMargin = act.dp(4) })
        col.addView(colorRow({ layer.color }) { layer.color = it }, lp(MATCH, WRAP).apply { topMargin = act.dp(8) })
        col.addView(FxSlider(act, s.primary, Tx6.drSize, false, { (layer.size - 0.004f) / 0.046f }) { v ->
            layer.size = 0.004f + v * 0.046f
        }, lp(MATCH, WRAP).apply { topMargin = act.dp(2) })
        paint()
        return ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            addView(col)
        }
    }

    private fun textPanel(): View {
        val col = act.column().apply { setPadding(0, act.dp(8), 0, act.dp(4)) }
        val top = act.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(12), 0, act.dp(12), 0)
        }
        val add = act.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            background = rippleRound(s.onPrimary, act.dpf(18f), s.primary)
            setPadding(act.dp(12), 0, act.dp(16), 0)
            minimumHeight = act.dp(36)
            setOnClickListener { openText(null) }
        }
        add.addView(SvgIcon(act, EdIcons.ADD, s.onPrimary), lp(act.dp(18), act.dp(18)))
        add.addView(act.text(Tx6.txAdd, Ty.labelLarge, s.onPrimary, 1), lp(WRAP, WRAP).apply { marginStart = act.dp(6) })
        top.addView(add)
        top.addView(View(act), lp(0, 1, 1f))
        val styleBtn = act.text("A", MgType(18f, 22f, 700, 0f), Color.WHITE, 1).apply {
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = Tx6.txStyle
        }
        fun paintStyle() {
            when (textStyle) {
                1 -> { styleBtn.background = rounded(Color.WHITE, act.dpf(10f)); styleBtn.setTextColor(Color.BLACK); styleBtn.setShadowLayer(0f, 0f, 0f, 0) }
                2 -> { styleBtn.background = stroke(act.dpf(10f), act.dp(2), Color.WHITE); styleBtn.setTextColor(Color.WHITE); styleBtn.setShadowLayer(0f, 0f, 0f, 0) }
                else -> { styleBtn.background = null; styleBtn.setTextColor(Color.WHITE); styleBtn.setShadowLayer(act.dpf(3f), 0f, act.dpf(1f), 0x99000000.toInt()) }
            }
        }
        styleBtn.setOnClickListener {
            textStyle = (textStyle + 1) % 3
            paintStyle()
            applyTextLook()
        }
        top.addView(styleBtn, lp(act.dp(36), act.dp(36)).apply { marginEnd = act.dp(8) })
        val alignBtn = toolButton(EdIcons.ALIGN_CENTER, Tx6.txAlign) {}
        alignBtn.setOnClickListener {
            textAlign = (textAlign + 1) % 3
            (alignBtn.getChildAt(0) as SvgIcon).set(when (textAlign) { 0 -> EdIcons.ALIGN_START; 2 -> EdIcons.ALIGN_END; else -> EdIcons.ALIGN_CENTER })
            applyTextLook()
        }
        top.addView(alignBtn, lp(act.dp(40), act.dp(40)))
        col.addView(top, lp(MATCH, WRAP))
        val fonts = act.row().apply { setPadding(act.dp(12), 0, act.dp(12), 0) }
        val fontViews = ArrayList<Pair<String, TextView>>()
        fun paintFonts() = fontViews.forEach { (id, v) ->
            v.background = rounded(if (id == textFont) alpha(s.primary, 0.35f) else 0x1AFFFFFF, act.dpf(16f))
        }
        (listOf("system") + TextPrefs.fonts.map { it.id }).forEach { id ->
            val v = TextView(act).apply {
                text = "Aa أب"
                textSize = 15f
                setTextColor(Color.WHITE)
                typeface = TextPrefs.face(700, id) ?: Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(act.dp(14), 0, act.dp(14), 0)
                isClickable = true
                setOnClickListener {
                    textFont = id
                    paintFonts()
                    applyTextLook()
                }
            }
            fontViews.add(id to v)
            fonts.addView(v, lp(WRAP, act.dp(34)).apply { marginEnd = act.dp(6) })
        }
        col.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(fonts) }, lp(MATCH, WRAP).apply { topMargin = act.dp(10) })
        col.addView(colorRow({ textColor }) { c ->
            textColor = c
            applyTextLook()
        }, lp(MATCH, WRAP).apply { topMargin = act.dp(12) })
        refreshers.add {
            paintStyle()
            paintFonts()
            (alignBtn.getChildAt(0) as SvgIcon).set(when (textAlign) { 0 -> EdIcons.ALIGN_START; 2 -> EdIcons.ALIGN_END; else -> EdIcons.ALIGN_CENTER })
        }
        paintStyle()
        paintFonts()
        return col
    }

    private fun stickerPanel(): View {
        val a = act as? V3Activity ?: return View(act)
        return EmojiPanel(a, s, onEmoji = { e -> addSticker(e) }, onDelete = {
            val sel = layer.selected ?: return@EmojiPanel
            snapshot()
            layer.items.remove(sel)
            layer.selected = null
            refreshUndo()
        })
    }

    private fun addSticker(e: String) {
        if (layer.items.size >= 200) return
        snapshot()
        val it = EdItem(EdItem.STICKER).apply {
            text = e
            cx = 0.5f + (Math.random().toFloat() - 0.5f) * 0.12f
            cy = 0.45f + (Math.random().toFloat() - 0.5f) * 0.12f
        }
        if (PkStore.isId(e)) PkStore.composition(e)
        layer.items.add(it)
        layer.selected = it
        layer.invalidate()
        refreshUndo()
    }

    /* ---------- text ---------- */

    private fun adoptText(it: EdItem) {
        textFont = it.font
        textColor = it.color
        textStyle = it.style
        textAlign = it.align
        refreshers.forEach { r -> r() }
    }

    private fun applyTextLook() {
        val sel = layer.selected
        if (sel != null && sel.kind == EdItem.TEXT && sel in layer.items) {
            snapshot()
            sel.font = textFont
            sel.color = textColor
            sel.style = textStyle
            sel.align = textAlign
            sel.cache = null
            layer.invalidate()
            refreshUndo()
        }
        styleInput()
    }

    private fun buildTextBox() {
        textBox.visibility = View.GONE
        textBox.setBackgroundColor(0xB3000000.toInt())
        textBox.isClickable = true
        val bar = act.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(8), act.dp(4), act.dp(8), act.dp(4))
        }
        bar.addView(act.iconButton(R.drawable.ic_close, Color.WHITE, Txt.cancel) { closeText(false) })
        bar.addView(View(act), lp(0, 1, 1f))
        // v47: a drawn ✓ in place of the word, like the editor's own ✓ at the top.
        val ok = FrameLayout(act).apply {
            isClickable = true
            isFocusable = true
            contentDescription = Txt.done
            setOnClickListener { closeText(true) }
        }
        val okCircle = FrameLayout(act).apply {
            background = rippleRound(s.onPrimary, act.dpf(20f), s.primary)
            isDuplicateParentStateEnabled = true
        }
        okCircle.addView(SvgIcon(act, Icons35.CHECK, s.onPrimary), flp(act.dp(24), act.dp(24), Gravity.CENTER))
        ok.addView(okCircle, flp(act.dp(40), act.dp(40), Gravity.CENTER))
        bar.addView(ok, lp(act.dp(48), act.dp(48)))
        textBox.addView(bar, flp(MATCH, WRAP, Gravity.TOP))
        textInput.background = null
        textInput.hint = Tx6.txHint
        textInput.setHintTextColor(0x66FFFFFF)
        textInput.gravity = Gravity.CENTER
        textInput.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        textInput.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        textInput.filters = arrayOf(InputFilter.LengthFilter(300))
        textInput.maxLines = 8
        textBox.addView(textInput, flp(MATCH, WRAP, Gravity.CENTER).apply { setMargins(act.dp(24), act.dp(56), act.dp(24), act.dp(24)) })
    }

    private fun styleInput() {
        textInput.typeface = TextPrefs.face(700, textFont) ?: Typeface.DEFAULT_BOLD
        textInput.textSize = 30f
        textInput.gravity = when (textAlign) {
            0 -> Gravity.START or Gravity.CENTER_VERTICAL
            2 -> Gravity.END or Gravity.CENTER_VERTICAL
            else -> Gravity.CENTER
        }
        if (textStyle == 1) {
            textInput.setTextColor(if (0.299f * Color.red(textColor) + 0.587f * Color.green(textColor) + 0.114f * Color.blue(textColor) > 160f) Color.BLACK else Color.WHITE)
            textInput.background = rounded(textColor, act.dpf(14f))
            textInput.setPadding(act.dp(14), act.dp(8), act.dp(14), act.dp(8))
        } else {
            textInput.setTextColor(textColor)
            textInput.background = null
            textInput.setPadding(0, 0, 0, 0)
        }
    }

    /**
     * v47: while a text is written, the column under the text box keeps the height it had, so the keyboard comes
     * over the tools and the picture keeps its size and place (before, the window shrank by the keyboard and
     * [fit] made the picture smaller). The text box itself still ends right above the keyboard. Let go once the
     * text box is closed and the keyboard is down.
     */
    private fun holdBody(on: Boolean) {
        val p = body.layoutParams as? FrameLayout.LayoutParams ?: return
        val h = if (on) body.height else MATCH
        // Only from the plain layout (not while the video caption's keyboard has the tools stepped aside).
        if (on && (h <= 0 || panel.visibility != View.VISIBLE)) return
        if (p.height == h) return
        p.height = h
        p.gravity = Gravity.TOP
        body.layoutParams = p
    }

    private fun openText(it: EdItem?) {
        if (tool != "text") pick("text")
        if (textBox.visibility != View.VISIBLE) holdBody(true)
        editingText = it
        if (it != null) adoptText(it)
        styleInput()
        textInput.setText(it?.text ?: "")
        textInput.setSelection(textInput.text.length)
        textBox.visibility = View.VISIBLE
        textBox.alpha = 0f
        textBox.animate().alpha(1f).setDuration(160).start()
        textInput.requestFocus()
        textInput.post {
            (act.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(textInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun closeText(keep: Boolean) {
        (act.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(textInput.windowToken, 0)
        textBox.animate().alpha(0f).setDuration(140).withEndAction {
            textBox.visibility = View.GONE
            if (!imeUp) holdBody(false)
        }.start()
        val it = editingText
        editingText = null
        if (!keep) return
        val t = textInput.text.toString().trimEnd()
        if (it == null) {
            if (t.isBlank() || layer.items.size >= 200) return
            snapshot()
            val n = EdItem(EdItem.TEXT).apply {
                text = t
                font = textFont
                color = textColor
                style = textStyle
                align = textAlign
                cy = 0.42f
            }
            layer.items.add(n)
            layer.selected = n
        } else {
            snapshot()
            if (t.isBlank()) {
                layer.items.remove(it)
                layer.selected = null
            } else {
                it.text = t
                it.font = textFont
                it.color = textColor
                it.style = textStyle
                it.align = textAlign
                it.cache = null
            }
        }
        layer.invalidate()
        refreshUndo()
    }

    /** v37: the edits were burned into the picture: start again from plain settings (no double effects). */
    private fun clearEdits() {
        val d = FxState()
        fx.enhance = d.enhance; fx.exposure = d.exposure; fx.contrast = d.contrast; fx.saturation = d.saturation
        fx.warmth = d.warmth; fx.fade = d.fade; fx.highlights = d.highlights; fx.shadows = d.shadows
        fx.vignette = d.vignette; fx.grain = d.grain; fx.sharpen = d.sharpen
        fx.tintShadow = 0; fx.tintHighlight = 0
        fx.curves.reset()
        layer.items.clear()
        layer.selected = null
        history.clear()
        layer.invalidate()
        refreshUndo()
        pushFx()
        // Sliders and panels show the plain values again.
        panels.clear()
        val t = tool
        tool = ""
        pick(if (t == "crop" || t.isEmpty()) "adjust" else t, first = true)
    }

    /* ---------- undo ---------- */

    private fun snapshot() {
        history.add(layer.items.map { it.copy() })
        if (history.size > 40) history.removeAt(0)
        refreshUndo()
    }

    private fun undo() {
        if (history.isEmpty()) return
        val last = history.removeAt(history.size - 1)
        layer.items.clear()
        layer.items.addAll(last)
        layer.selected = null
        layer.invalidate()
        refreshUndo()
    }

    private fun refreshUndo() {
        undoBtn.animate().alpha(if (history.isEmpty()) 0.35f else 1f).setDuration(120).start()
    }

    /* ---------- photo crop (the existing crop tool) ---------- */

    private fun cropPhoto() {
        val p = basePath ?: return
        // v37: the crop shows the picture WITH the edits so far (colours, curves, texts, stickers, drawings): they
        // are burned in first, then the crop opens on that picture.
        if (textBox.visibility == View.VISIBLE) closeText(true)
        if (!fx.plain() || layer.items.isNotEmpty()) {
            if (busy) return
            busy = true
            loading.visibility = View.VISIBLE
            val items = layer.items.map { it.copy() }
            val state = fx.copy()
            val app = act.applicationContext
            Thread {
                waitStickers()
                val baked = try {
                    burn(app, p, 2560, items, state)
                } catch (e: Throwable) {
                    Watch.caught(e, "v21_Editor.kt:bake")
                    null
                }
                act.runOnUiThread {
                    busy = false
                    loading.visibility = View.GONE
                    if (closed) {
                        baked?.let { File(it).delete() }
                        return@runOnUiThread
                    }
                    if (baked == null) return@runOnUiThread SwipeSnack.show(root, s, Txt.saveFailed, error = true)
                    if (ownBase) File(p).delete()
                    basePath = baked
                    ownBase = true
                    clearEdits()
                    cropPhoto()
                }
            }.start()
            return
        }
        PhotoEditor3.open(act, Uri.fromFile(File(p)), false, maxSide = 2560, startTab = 0) { out ->
            if (closed) {
                File(out).delete()
                return@open
            }
            if (ownBase) File(p).delete()
            basePath = out
            ownBase = true
            val prev = decodeFile(out, 1600) ?: return@open
            showPhoto(prev)
        }
    }

    /* ---------- finishing ---------- */

    private fun waitStickers() {
        val ids = layer.items.filter { it.kind == EdItem.STICKER && PkStore.isId(it.text) }.map { it.text }.distinct()
        if (ids.isEmpty()) return
        val until = SystemClock.uptimeMillis() + 2500
        while (SystemClock.uptimeMillis() < until && ids.any { PkStore.cached(it) == null }) {
            try {
                Thread.sleep(50)
            } catch (e: InterruptedException) {
                return
            }
        }
    }

    private fun saveCopy() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastTap < 700 || saving || busy || closed || isVideo) return
        lastTap = now
        val p = basePath ?: return
        if (textBox.visibility == View.VISIBLE) closeText(true)
        saving = true
        saveBtn.alpha = 0.4f
        val items = layer.items.map { it.copy() }
        val state = fx.copy()
        val app = act.applicationContext
        Thread {
            var ok = false
            try {
                val path = try { burn(app, p, 2560, items, state) } catch (e: OutOfMemoryError) { burn(app, p, 1600, items, state) }
                if (path != null) {
                    val name = "Passkal_" + System.currentTimeMillis() + ".jpg"
                    val cv = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                        put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        if (android.os.Build.VERSION.SDK_INT >= 29) put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Passkal")
                    }
                    val uri = app.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
                    if (uri != null) {
                        app.contentResolver.openOutputStream(uri)?.use { o -> File(path).inputStream().use { it.copyTo(o) } }
                        ok = true
                    }
                    File(path).delete()
                }
            } catch (e: Throwable) {
                Watch.caught(e, "v21_Editor.kt:saveCopy")
            }
            act.runOnUiThread {
                saving = false
                saveBtn.alpha = 1f
                SwipeSnack.show(root, s, if (ok) Tx6.videoSaved else Txt.saveFailed, error = !ok)
            }
        }.start()
    }

    private fun finish() {
        val tapNow = android.os.SystemClock.elapsedRealtime()
        if (tapNow - lastTap < 700) return
        lastTap = tapNow
        if (busy || closed) return
        if (textBox.visibility == View.VISIBLE) closeText(true)
        if (isVideo) {
            if (ed.lenMs() < 1000) return SwipeSnack.show(root, s, Tx6.videoTooShort, error = true)
            if (ed.lenMs() > VideoPlan.MAX_SEC * 1000L) return SwipeSnack.show(root, s, Tx6.videoTooLong, error = true)
        } else if (basePath == null) {
            return
        }
        busy = true
        layer.selected = null
        loading.visibility = View.VISIBLE
        loading.alpha = 0f
        loading.fadeTo(1f, 150)
        val items = layer.items.map { it.copy() }
        val state = fx.copy()
        val app = act.applicationContext
        kit?.hidePanel()
        // A crop box still open counts (sent straight from the crop tool).
        if (tool == "crop" && isVideo) endFreeCrop()
        val text = RichCap.of(caption)
        Thread {
            waitStickers()
            val out: Any? = try {
                if (isVideo) exportVideo(app, items, state) else exportPhoto(app, items, state)
            } catch (e: Throwable) {
                Watch.caught(e, "v21_Editor.kt:export")
                null
            }
            act.runOnUiThread {
                busy = false
                loading.visibility = View.GONE
                if (out == null) {
                    SwipeSnack.show(root, s, Txt.saveFailed, error = true)
                    return@runOnUiThread
                }
                if (isVideo) {
                    val e = out as VideoEdits
                    close { onVideo?.invoke(e, text) }
                } else {
                    val path = out as String
                    dropBase()
                    close { onPhoto?.invoke(path) }
                }
            }
        }.start()
    }

    private fun exportPhoto(app: Context, items: List<EdItem>, state: FxState): String? {
        val p = basePath ?: return null
        return try {
            burn(app, p, 2560, items, state)
        } catch (e: OutOfMemoryError) {
            Watch.warn("ed_oom", "photo")
            burn(app, p, 1600, items, state)
        }
    }

    private fun burn(app: Context, p: String, side: Int, items: List<EdItem>, state: FxState): String? {
        val src = decodeFile(p, side) ?: return null
        var bmp = FxCpu.apply(src, state)
        if (bmp === src) bmp = src.copy(Bitmap.Config.ARGB_8888, true) else src.recycle()
        if (!bmp.isMutable) bmp = bmp.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(bmp)
        EdDraw.all(c, app, items, bmp.width.toFloat(), bmp.height.toFloat(), true)
        val dir = File(app.filesDir, "images").apply { mkdirs() }
        val file = File(dir, UUID.randomUUID().toString() + ".jpg")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        return file.absolutePath
    }

    private fun exportVideo(app: Context, items: List<EdItem>, state: FxState): VideoEdits? {
        val inf = info ?: return null
        val e = VideoEdits(ed.startMs, ed.endMs, ed.crop, ed.mute, 0f, 1f, 1f, ed.zoom, state, "")
        if (items.isNotEmpty()) {
            val plan = VideoPlan.plan(inf, e)
            val bmp = Bitmap.createBitmap(max(16, plan.w), max(16, plan.h), Bitmap.Config.ARGB_8888)
            EdDraw.all(Canvas(bmp), app, items, bmp.width.toFloat(), bmp.height.toFloat(), true)
            val dir = File(app.filesDir, "video_ov").apply { mkdirs() }
            dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 7L * 24 * 3600_000L }?.forEach { it.delete() }
            val file = File(dir, "ov_" + System.currentTimeMillis() + ".png")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            e.overlay = file.absolutePath
        }
        return e
    }

    /** Only our own crop results are deleted; the checked copy may be shared with other screens (same picture, same name). */
    private fun dropBase() {
        val p = basePath ?: return
        if (ownBase) File(p).delete()
        basePath = null
    }

    private fun cancel() = close { dropBase() }

    private fun close(then: (() -> Unit)?) {
        if (closed) return
        closed = true
        main.removeCallbacks(loop)
        releasePlayer()
        (act.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(root.windowToken, 0)
        root.animate().alpha(0f).setDuration(180).withEndAction {
            try {
                dialog.dismiss()
            } catch (e: Throwable) {
            }
            then?.invoke()
        }.start()
    }
}
