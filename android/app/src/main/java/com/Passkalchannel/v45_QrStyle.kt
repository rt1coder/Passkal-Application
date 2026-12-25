// v45: the QR card's style pieces: a wider colour palette (the channel's own colour, any colour of your own),
// three backgrounds (soft, glow, aurora), four code shapes, and the small controls of the QR sheet (swatches,
// a colour bar, tabs, style chips). Everything is drawn here, no images. The code itself always stays dark on
// the white card (strong contrast, 4 empty modules around it), whatever is chosen.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** How the code's modules are drawn. */
object QrShape {
    const val LIQUID = 0
    const val DOTS = 1
    const val ROUNDED = 2
    const val SQUARE = 3
    const val COUNT = 4
}

/** The background behind the card. */
object QrBg {
    const val SOFT = 0
    const val GLOW = 1
    const val AURORA = 2
    const val COUNT = 3
}

/** A light tick under the finger (the phone's own setting decides if it is felt). */
fun View.qrTick() {
    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
}

object QrColor {
    /** Saved choice: the channel's own colour (Appearance). */
    const val CHANNEL = -2

    /** Saved choice: a colour of your own (the colour bar). */
    const val CUSTOM = -1

    /**
     * [c] darkened step by step until it stands out on the white card at least [ratio] : 1 (WCAG AA is 4.5).
     * A darker ink only makes the code easier to scan, so every ink goes through this.
     */
    fun inkOnWhite(c: Int, ratio: Double = 4.5): Int {
        var x = c or 0xFF000000.toInt()
        var i = 0
        while (i < 24 && ColorUtils.calculateContrast(x, Color.WHITE) < ratio) {
            x = blend8(x, Color.BLACK, 0.1f) or 0xFF000000.toInt()
            i++
        }
        return x
    }

    fun hsv(h: Float, s: Float, v: Float): Int {
        var hh = h % 360f
        if (hh < 0f) hh += 360f
        return Color.HSVToColor(floatArrayOf(hh, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))
    }

    /** The same colour turned around the colour wheel by [deg]. */
    fun shiftHue(c: Int, deg: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        return hsv(hsv[0] + deg, hsv[1], hsv[2])
    }

    /** A whole theme from one hue (the colour bar): a bright top, a deeper neighbour hue, dark inks. */
    fun fromHue(h: Float): QrTheme = QrTheme(
        hsv(h, 0.48f, 0.98f),
        hsv(h + 26f, 0.82f, 0.74f),
        hsv(h, 0.9f, 0.5f),
        hsv(h + 26f, 0.9f, 0.46f),
    )

    /** The channel's colour (one colour or two) as a theme. */
    fun fromChannel(c: IntArray): QrTheme {
        val a0 = c[0]
        val b0 = if (c.size > 1) c[1] else blend8(c[0], Color.BLACK, 0.35f)
        return QrTheme(blend8(a0, Color.WHITE, 0.1f) or 0xFF000000.toInt(), b0, blend8(a0, Color.BLACK, 0.2f), blend8(b0, Color.BLACK, 0.2f))
    }
}

/** The order the swatches show in: calm greys first (Passkal's graphite), then around the colour wheel. */
object QrPalette {
    val order: IntArray = intArrayOf(
        8, 10, 11, 5, 9,
        12, 6, 13, 4, 14,
        15, 3, 16, 27, 17,
        0, 18, 7, 26, 19,
        1, 20, 21, 2, 25,
        22, 23, 24,
    )
}

/**
 * Draws one background (gradient and its soft lights). Shaders are made once per size / theme / style and the
 * moving lights only get a new matrix each frame, so the animation costs no allocation.
 */
class QrBackPainter {
    private val base = Paint(Paint.ANTI_ALIAS_FLAG)
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)
    private val light2 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val m1 = Matrix()
    private val m2 = Matrix()
    private var kw = -1f
    private var kh = -1f
    private var kTheme: QrTheme? = null
    private var kStyle = -1

    private fun build(w: Float, h: Float, th: QrTheme, style: Int) {
        if (w == kw && h == kh && th === kTheme && style == kStyle) return
        kw = w
        kh = h
        kTheme = th
        kStyle = style
        val big = max(max(w, h), 1f)
        when (style) {
            QrBg.GLOW -> {
                base.shader = RadialGradient(w * 0.5f, h * 0.42f, big * 0.8f,
                    intArrayOf(blend8(th.a, Color.WHITE, 0.18f), th.a, th.b), floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP)
                light.shader = RadialGradient(0f, 0f, big * 0.45f, intArrayOf(0x30FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
                light2.shader = null
            }
            QrBg.AURORA -> {
                base.shader = LinearGradient(0f, 0f, w * 0.3f, h, th.b, blend8(th.a, th.b, 0.35f), Shader.TileMode.CLAMP)
                val l1 = blend8(th.a, Color.WHITE, 0.35f)
                val l2 = QrColor.shiftHue(th.a, -38f)
                light.shader = RadialGradient(0f, 0f, big * 0.62f, intArrayOf(ColorUtils.setAlphaComponent(l1, 150), ColorUtils.setAlphaComponent(l1, 0)), null, Shader.TileMode.CLAMP)
                light2.shader = RadialGradient(0f, 0f, big * 0.55f, intArrayOf(ColorUtils.setAlphaComponent(l2, 130), ColorUtils.setAlphaComponent(l2, 0)), null, Shader.TileMode.CLAMP)
            }
            else -> {
                base.shader = LinearGradient(0f, 0f, w, h, th.a, th.b, Shader.TileMode.CLAMP)
                light.shader = RadialGradient(w * 0.15f, h * 0.1f, max(w, 1f) * 0.9f, intArrayOf(0x40FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
                light2.shader = null
            }
        }
    }

    /** [t] in seconds moves the lights (0 = their resting place, as in the saved picture). */
    fun draw(c: Canvas, w: Float, h: Float, th: QrTheme, style: Int, t: Float) {
        build(w, h, th, style)
        c.drawRect(0f, 0f, w, h, base)
        when (style) {
            QrBg.GLOW -> {
                m1.setTranslate(w * (0.5f + 0.22f * sin(t * 0.21f)), h * (0.16f + 0.05f * cos(t * 0.17f)))
                light.shader?.setLocalMatrix(m1)
                c.drawRect(0f, 0f, w, h, light)
            }
            QrBg.AURORA -> {
                m1.setTranslate(w * (0.25f + 0.18f * sin(t * 0.23f)), h * (0.2f + 0.08f * cos(t * 0.19f)))
                light.shader?.setLocalMatrix(m1)
                c.drawRect(0f, 0f, w, h, light)
                m2.setTranslate(w * (0.78f + 0.14f * cos(t * 0.17f)), h * (0.74f + 0.08f * sin(t * 0.21f)))
                light2.shader?.setLocalMatrix(m2)
                c.drawRect(0f, 0f, w, h, light2)
            }
            else -> c.drawRect(0f, 0f, w, h, light)
        }
    }
}

/** One round colour choice; picked = a ring around it (animated). [rainbow] = the "your own colour" swatch. */
class QrSwatch(ctx: Context, private val ringColor: Int) : View(ctx) {
    var colors: IntArray = intArrayOf(Color.GRAY, Color.GRAY)
        set(v) { field = v; shaderSize = -1f; invalidate() }
    var rainbow = false
        set(v) { field = v; shaderSize = -1f; invalidate() }
    private var sel = 0f
    private var on = false
    private var anim: ValueAnimator? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var shaderSize = -1f

    fun mark(picked: Boolean, animate: Boolean) {
        if (picked == on && (sel == 0f || sel == 1f)) return
        on = picked
        anim?.cancel()
        val to = if (picked) 1f else 0f
        if (!animate) {
            sel = to
            invalidate()
            return
        }
        anim = ValueAnimator.ofFloat(sel, to).apply {
            duration = 200
            interpolator = PathInterpolator(0.3f, 0f, 0.2f, 1f)
            addUpdateListener { sel = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val r = min(width, height) / 2f
        if (r <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        if (shaderSize != r) {
            shaderSize = r
            fill.shader = if (rainbow) {
                SweepGradient(cx, cy, intArrayOf(0xFFFF4D4D.toInt(), 0xFFFFC24D.toInt(), 0xFF7CE36B.toInt(), 0xFF3FD5E8.toInt(), 0xFF5B7CFA.toInt(), 0xFFD66BF2.toInt(), 0xFFFF4D4D.toInt()), null)
            } else {
                val a = colors.getOrElse(0) { Color.GRAY }
                val b = colors.getOrElse(1) { a }
                LinearGradient(cx - r, cy - r, cx + r, cy + r, a, b, Shader.TileMode.CLAMP)
            }
        }
        val stroke = r * 0.13f
        if (sel > 0f) {
            ring.strokeWidth = stroke
            ring.color = ringColor
            ring.alpha = (255 * sel).toInt()
            c.drawCircle(cx, cy, r - stroke / 2f, ring)
        }
        val inner = r - (stroke * 2.1f) * sel
        c.drawCircle(cx, cy, inner, fill)
        if (rainbow) {
            // The colour you made sits in the middle of the rainbow.
            dot.color = Color.WHITE
            c.drawCircle(cx, cy, inner * 0.52f, dot)
            dot.color = colors.getOrElse(0) { Color.GRAY }
            c.drawCircle(cx, cy, inner * 0.4f, dot)
        }
    }
}

/** A bar with every colour: drag along it to make a colour of your own. */
class QrHueBar(ctx: Context, private val onHue: (Float, Boolean) -> Unit) : View(ctx) {
    var hue = 210f
        set(v) { field = v; invalidate() }
    var active = false
        set(v) { field = v; invalidate() }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var pressed2 = 0f

    private fun pad(): Float = height / 2f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val p = h / 2f
        val cols = IntArray(7) { QrColor.hsv(it * 60f, 0.78f, 0.95f) }
        bar.shader = LinearGradient(p, 0f, w - p, 0f, cols, null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f) return
        val p = pad()
        val bh = h * 0.42f
        rect.set(p * 0.6f, h / 2f - bh / 2f, w - p * 0.6f, h / 2f + bh / 2f)
        c.drawRoundRect(rect, bh / 2f, bh / 2f, bar)
        val x = p + (w - 2 * p) * (hue / 360f)
        val r = h * (0.34f + 0.06f * pressed2)
        shade.color = 0x33000000
        c.drawCircle(x, h / 2f + h * 0.04f, r + h * 0.03f, shade)
        knob.color = Color.WHITE
        c.drawCircle(x, h / 2f, r, knob)
        knob.color = QrColor.hsv(hue, 0.78f, 0.95f)
        c.drawCircle(x, h / 2f, r * (if (active) 0.72f else 0.5f), knob)
    }

    private fun take(e: MotionEvent, done: Boolean) {
        val p = pad()
        val f = ((e.x - p) / max(1f, width - 2 * p)).coerceIn(0f, 1f)
        hue = f * 359.9f
        onHue(hue, done)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                animate().cancel()
                pressed2 = 1f
                qrTick()
                take(e, false)
            }
            MotionEvent.ACTION_MOVE -> take(e, false)
            MotionEvent.ACTION_UP -> {
                pressed2 = 0f
                take(e, true)
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed2 = 0f
                onHue(hue, true)
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

/** Tabs in a rounded track; the picked one sits on a pill that slides to it. */
class QrTabs(ctx: Context, s: Mg, labels: List<String>, private val onPick: (Int) -> Unit) : FrameLayout(ctx) {
    private val pill = View(ctx)
    private val row = LinearLayout(ctx)
    private val views = ArrayList<TextView>()
    private val on = s.onPrimary
    private val off = s.onSurfaceVariant
    var current = 0
        private set

    init {
        background = rounded(s.surfaceContainerHigh, ctx.dpf(20f))
        setPadding(ctx.dp(4), ctx.dp(4), ctx.dp(4), ctx.dp(4))
        pill.background = rounded(s.primary, ctx.dpf(16f))
        addView(pill, flp(0, MATCH, Gravity.LEFT or Gravity.TOP))
        row.orientation = LinearLayout.HORIZONTAL
        labels.forEachIndexed { i, label ->
            val tv = ctx.text(label, Ty.labelLarge, if (i == 0) on else off, 1).apply {
                gravity = Gravity.CENTER
                isClickable = true
                contentDescription = label
                setOnClickListener { pick(i, true) }
            }
            views.add(tv)
            row.addView(tv, lp(0, MATCH, 1f))
        }
        addView(row, flp(MATCH, MATCH))
        row.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place(false) }
    }

    fun pick(i: Int, user: Boolean) {
        if (i !in views.indices) return
        if (i == current && user) return
        current = i
        views.forEachIndexed { k, v -> v.setTextColor(if (k == i) on else off) }
        place(true)
        if (user) {
            qrTick()
            onPick(i)
        }
    }

    private fun place(animate: Boolean) {
        val v = views.getOrNull(current) ?: return
        if (v.width <= 0) return
        val lpv = pill.layoutParams
        if (lpv.width != v.width) {
            lpv.width = v.width
            pill.layoutParams = lpv
        }
        val x = v.left.toFloat()
        if (animate) pill.animate().translationX(x).setDuration(240).setInterpolator(PathInterpolator(0.3f, 0f, 0.1f, 1f)).start()
        else pill.translationX = x
    }
}

/** A tiny picture of a choice: a piece of the background ([bg] true) or of the code in that shape. */
class QrMiniPreview(ctx: Context, private val bg: Boolean, private val value: Int) : View(ctx) {
    var theme: QrTheme = QrThemes.list[0]
        set(v) { field = v; invalidate() }
    private val painter = QrBackPainter()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val box = RectF()
    private val tmp = RectF()
    private val bits = arrayOf(
        intArrayOf(1, 1, 0, 1, 1),
        intArrayOf(1, 0, 1, 1, 0),
        intArrayOf(0, 1, 1, 0, 1),
        intArrayOf(1, 1, 0, 0, 1),
        intArrayOf(1, 0, 1, 1, 1),
    )

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = min(w, h) * 0.3f
        box.set(0f, 0f, w, h)
        if (bg) {
            clip.reset()
            clip.addRoundRect(box, r, r, Path.Direction.CW)
            c.save()
            c.clipPath(clip)
            painter.draw(c, w, h, theme, value, 0f)
            c.restore()
            return
        }
        val side = min(w, h)
        val cell = side / 5f
        val ox = (w - side) / 2f
        val oy = (h - side) / 2f
        ink.color = theme.inkA
        for (y in 0 until 5) for (x in 0 until 5) {
            if (bits[y][x] == 0) continue
            val right = x < 4 && bits[y][x + 1] == 1
            val down = y < 4 && bits[y + 1][x] == 1
            QrDraw.module(c, ox + (x + 0.5f) * cell, oy + (y + 0.5f) * cell, cell, value, 1f, right, down, ink, tmp)
        }
    }
}

/** A choice chip: its little picture and its name; the picked one is filled. */
class QrStyleChip(ctx: Context, private val s: Mg, label: String, bg: Boolean, value: Int, onClick: () -> Unit) : LinearLayout(ctx) {
    val preview = QrMiniPreview(ctx, bg, value)
    private val name: TextView = ctx.text(label, Ty.labelLarge, s.onSurface, 1)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(ctx.dp(8), 0, ctx.dp(14), 0)
        isClickable = true
        contentDescription = label
        setOnClickListener {
            qrTick()
            onClick()
        }
        addView(preview, lp(ctx.dp(22), ctx.dp(22)))
        addView(name, lp(WRAP, WRAP).apply { marginStart = ctx.dp(8) })
        mark(false)
    }

    fun mark(on: Boolean) {
        val r = context.dpf(18f)
        background = if (on) ripple(s.onSurface, rounded(ColorUtils.setAlphaComponent(s.primary, 36), r), rounded(Color.WHITE, r))
        else ripple(s.onSurface, stroke(r, context.dp(1), s.outlineVariant), rounded(Color.WHITE, r))
        name.setTextColor(if (on) s.onSurface else s.onSurfaceVariant)
        animate().scaleX(if (on) 1.04f else 1f).scaleY(if (on) 1.04f else 1f).setDuration(160).start()
    }
}
