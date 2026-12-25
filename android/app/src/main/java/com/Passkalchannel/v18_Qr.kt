// v18: the channel's QR card. A white card with the QR (the channel picture in the middle) over a colour
// background with up to 5 emojis drifting behind it. It spins in and the dots appear from the middle out.
// The whole picture saves to the gallery as a tall image. The QR holds the channel's web link.
// v45: a wider palette (the channel's own colour, any colour of your own from a colour bar), three backgrounds
// (soft, glow, aurora) that spread in a circle from the card when changed, four code shapes (liquid, dots,
// rounded, classic), a link pill under the card (tap = copy, hold = share), sharing the QR as a picture, and
// tabs for the choices. The code always keeps 4 empty modules around it on the white card and dark inks
// (contrast 4.5 : 1 at least); emojis shrink away before they reach the card, so nothing covers the code.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** One colour choice: the background gradient (a → b) and the QR's ink. */
class QrTheme(val a: Int, val b: Int, val ink: Int, val ink2: Int) {
    /** v45: the inks as drawn on the white card (darkened when needed, so the code always scans well). */
    val inkA: Int = QrColor.inkOnWhite(ink)
    val inkB: Int = QrColor.inkOnWhite(ink2)
}

object QrThemes {
    // The first 8 keep their places (saved choices point at them); v45 added the rest. QrPalette sets the order shown.
    val list = listOf(
        QrTheme(0xFF4FACFE.toInt(), 0xFF00C6FB.toInt(), 0xFF1565C0.toInt(), 0xFF0288D1.toInt()),
        QrTheme(0xFF7F53AC.toInt(), 0xFF647DEE.toInt(), 0xFF4527A0.toInt(), 0xFF3949AB.toInt()),
        QrTheme(0xFFFF6A88.toInt(), 0xFFFF99AC.toInt(), 0xFFC2185B.toInt(), 0xFFE91E63.toInt()),
        QrTheme(0xFF11998E.toInt(), 0xFF38EF7D.toInt(), 0xFF00695C.toInt(), 0xFF2E7D32.toInt()),
        QrTheme(0xFFF7971E.toInt(), 0xFFFFD200.toInt(), 0xFFE65100.toInt(), 0xFFF57C00.toInt()),
        QrTheme(0xFF232526.toInt(), 0xFF414345.toInt(), 0xFF18191B.toInt(), 0xFF37474F.toInt()),
        QrTheme(0xFFF857A6.toInt(), 0xFFFF5858.toInt(), 0xFFAD1457.toInt(), 0xFFD84315.toInt()),
        QrTheme(0xFF2E3192.toInt(), 0xFF1BFFFF.toInt(), 0xFF283593.toInt(), 0xFF00838F.toInt()),
        // v45
        QrTheme(0xFF45484E.toInt(), 0xFF16171A.toInt(), 0xFF1A1B1E.toInt(), 0xFF3E6FA3.toInt()), // 8 graphite (Passkal)
        QrTheme(0xFF7FA3CC.toInt(), 0xFF2E4F78.toInt(), 0xFF24476E.toInt(), 0xFF3E6FA3.toInt()), // 9 steel blue
        QrTheme(0xFFECEEF1.toInt(), 0xFFAEB4BC.toInt(), 0xFF2B2D31.toInt(), 0xFF5F6368.toInt()), // 10 silver
        QrTheme(0xFF27355E.toInt(), 0xFF0B1022.toInt(), 0xFF1E2A4A.toInt(), 0xFF3A4E8C.toInt()), // 11 midnight
        QrTheme(0xFFEF5350.toInt(), 0xFF8E0E00.toInt(), 0xFFB71C1C.toInt(), 0xFF8E0E00.toInt()), // 12 crimson
        QrTheme(0xFFFF9E80.toInt(), 0xFFE64A19.toInt(), 0xFFBF360C.toInt(), 0xFFD84315.toInt()), // 13 coral
        QrTheme(0xFFF6D365.toInt(), 0xFFC79A1E.toInt(), 0xFF7A5A00.toInt(), 0xFF8D6E00.toInt()), // 14 gold
        QrTheme(0xFFC2E86E.toInt(), 0xFF5A9A1B.toInt(), 0xFF33691E.toInt(), 0xFF2E7D32.toInt()), // 15 lime
        QrTheme(0xFF4ADE9F.toInt(), 0xFF047857.toInt(), 0xFF065F46.toInt(), 0xFF047857.toInt()), // 16 emerald
        QrTheme(0xFF2DD4BF.toInt(), 0xFF0F766E.toInt(), 0xFF115E59.toInt(), 0xFF0F766E.toInt()), // 17 teal
        QrTheme(0xFF8EDBFF.toInt(), 0xFF0284C7.toInt(), 0xFF075985.toInt(), 0xFF0369A1.toInt()), // 18 sky
        QrTheme(0xFF8B95FA.toInt(), 0xFF3730A3.toInt(), 0xFF312E81.toInt(), 0xFF4338CA.toInt()), // 19 indigo
        QrTheme(0xFFC98EFC.toInt(), 0xFF7E22CE.toInt(), 0xFF6B21A8.toInt(), 0xFF7E22CE.toInt()), // 20 violet
        QrTheme(0xFFF67FBE.toInt(), 0xFFBE185D.toInt(), 0xFF9D174D.toInt(), 0xFFBE185D.toInt()), // 21 magenta
        QrTheme(0xFFF7CDBF.toInt(), 0xFFC98B7A.toInt(), 0xFF7A3E2E.toInt(), 0xFF9C5845.toInt()), // 22 rose gold
        QrTheme(0xFFAD8670.toInt(), 0xFF5D4037.toInt(), 0xFF4E342E.toInt(), 0xFF6D4C41.toInt()), // 23 mocha
        QrTheme(0xFFC2C27A.toInt(), 0xFF6B6B2A.toInt(), 0xFF4B4B1E.toInt(), 0xFF5F5F22.toInt()), // 24 olive
        QrTheme(0xFFFFA48F.toInt(), 0xFF6A3093.toInt(), 0xFF6A3093.toInt(), 0xFFC2185B.toInt()), // 25 sunset
        QrTheme(0xFF2FD3FF.toInt(), 0xFF1A2980.toInt(), 0xFF1A2980.toInt(), 0xFF0277BD.toInt()), // 26 ocean
        QrTheme(0xFF5BEA8E.toInt(), 0xFF22B8C8.toInt(), 0xFF00695C.toInt(), 0xFF00838F.toInt()), // 27 lagoon
    )
}

/** What each channel's card looks like (colour, background, code shape, emojis), remembered on this phone. */
object QrPrefs {
    const val MAX_EMOJI = 5
    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v18_qr", Context.MODE_PRIVATE)

    /**
     * The colour: a palette index, [QrColor.CUSTOM] or [QrColor.CHANNEL]. Never chosen yet: the channel's own
     * colour when it has one ([channelColour]), else the first theme.
     */
    fun theme(ctx: Context, id: Long, channelColour: Boolean = false): Int {
        val sp = p(ctx)
        if (!sp.contains("t_$id")) return if (channelColour) QrColor.CHANNEL else 0
        val v = sp.getInt("t_$id", 0).coerceIn(QrColor.CHANNEL, QrThemes.list.size - 1)
        return if (v == QrColor.CHANNEL && !channelColour) 0 else v
    }

    fun hue(ctx: Context, id: Long): Float = p(ctx).getFloat("h_$id", 210f).coerceIn(0f, 360f)
    fun bg(ctx: Context, id: Long): Int = p(ctx).getInt("g_$id", QrBg.SOFT).coerceIn(0, QrBg.COUNT - 1)
    fun shape(ctx: Context, id: Long): Int = p(ctx).getInt("s_$id", QrShape.LIQUID).coerceIn(0, QrShape.COUNT - 1)

    fun emojis(ctx: Context, id: Long): MutableList<String> =
        p(ctx).getString("e_$id", "").orEmpty().split("|").filter { it.isNotEmpty() }.take(MAX_EMOJI).toMutableList()

    fun save(ctx: Context, id: Long, theme: Int, emojis: List<String>) {
        p(ctx).edit().putInt("t_$id", theme).putString("e_$id", emojis.take(MAX_EMOJI).joinToString("|")).apply()
    }

    /** v45: everything at once. */
    fun saveAll(ctx: Context, id: Long, theme: Int, hue: Float, bg: Int, shape: Int, emojis: List<String>) {
        p(ctx).edit()
            .putInt("t_$id", theme)
            .putFloat("h_$id", hue)
            .putInt("g_$id", bg)
            .putInt("s_$id", shape)
            .putString("e_$id", emojis.take(MAX_EMOJI).joinToString("|"))
            .apply()
    }

    /** v46: a design kept on this phone for channel [id] (from before the design moved to the channel). */
    fun has(ctx: Context, id: Long): Boolean {
        val sp = p(ctx)
        return listOf("t_", "h_", "g_", "s_", "e_").any { sp.contains(it + id) }
    }

    /** v46: forgets it (the channel's own design is used now). */
    fun clear(ctx: Context, id: Long) {
        val ed = p(ctx).edit()
        listOf("t_", "h_", "g_", "s_", "e_").forEach { ed.remove(it + id) }
        ed.apply()
    }
}

/* ======================================================================================
 * Drawing (the same code for the screen and for the saved picture)
 * ====================================================================================== */

object QrDraw {
    /** v45: the card is this many times as tall as it is wide (the code with its margin is square, then the name). */
    const val CARD_K = 1.19f

    /** The middle (in modules) kept free for the channel picture. Level H recovers it easily. */
    fun logoSpan(size: Int): Int {
        var n = (size * 0.22f).toInt()
        if ((size - n) % 2 != 0) n++
        return n
    }

    /**
     * v45: one module centred at ([cx], [cy]) in [shape]. [s] 0..1 is its size while it appears; [right] / [down]
     * join it to the module on its right / below (liquid and rounded shapes).
     */
    fun module(c: Canvas, cx: Float, cy: Float, cell: Float, shape: Int, s: Float, right: Boolean, down: Boolean, ink: Paint, tmp: RectF) {
        when (shape) {
            QrShape.DOTS -> c.drawCircle(cx, cy, cell * 0.42f * s, ink)
            QrShape.SQUARE -> {
                // Half a pixel more when whole, so neighbours touch without a hairline between them.
                val h = cell * 0.5f * s + (if (s >= 1f) 0.5f else 0f)
                c.drawRect(cx - h, cy - h, cx + h, cy + h, ink)
            }
            QrShape.ROUNDED -> {
                val h = cell * 0.5f * s
                tmp.set(cx - h, cy - h, cx + h, cy + h)
                c.drawRoundRect(tmp, h * 0.5f, h * 0.5f, ink)
                if (s >= 1f) {
                    if (right) c.drawRect(cx, cy - h, cx + cell, cy + h, ink)
                    if (down) c.drawRect(cx - h, cy, cx + h, cy + cell, ink)
                }
            }
            else -> {
                val r = cell * 0.5f * s
                c.drawCircle(cx, cy, r, ink)
                if (s >= 1f) {
                    if (right) c.drawRect(cx, cy - r, cx + cell, cy + r, ink)
                    if (down) c.drawRect(cx - r, cy, cx + r, cy + cell, ink)
                }
            }
        }
    }

    /**
     * The QR in [box] (a square). [reveal] 0..1: dots grow in from the middle out (1 = all there).
     * The modules in [shape] (v45; liquid = round dots joined to their neighbours), the 3 corner squares to match.
     */
    fun modules(c: Canvas, m: QrMatrix, box: RectF, ink: Paint, reveal: Float, shape: Int = QrShape.LIQUID) {
        val n = m.size
        val cell = box.width() / n
        val span = logoSpan(n)
        val lo = (n - span) / 2
        val hi = lo + span
        val maxD = hypot(n / 2f, n / 2f)
        val tmp = RectF()
        fun on(x: Int, y: Int) = m.at(x, y) && !m.inFinder(x, y) && !(x in lo until hi && y in lo until hi)
        fun k(x: Int, y: Int): Float {
            if (reveal >= 1f) return 1f
            val d = hypot(x - n / 2f, y - n / 2f) / maxD
            return ((reveal * 1.6f - d * 0.6f) / 0.4f).coerceIn(0f, 1f)
        }
        for (y in 0 until n) for (x in 0 until n) {
            if (!on(x, y)) continue
            val s = k(x, y)
            if (s <= 0f) continue
            val cx = box.left + (x + 0.5f) * cell
            val cy = box.top + (y + 0.5f) * cell
            val right = s >= 1f && on(x + 1, y) && k(x + 1, y) >= 1f
            val down = s >= 1f && on(x, y + 1) && k(x, y + 1) >= 1f
            module(c, cx, cy, cell, shape, s, right, down, ink, tmp)
        }
        // The three corner squares: a ring and a centre (round, rounded or square with the shape).
        val f = (reveal * 2.2f).coerceIn(0f, 1f)
        if (f <= 0f) return
        val ro = when (shape) {
            QrShape.DOTS -> 3f
            QrShape.ROUNDED -> 1.6f
            QrShape.SQUARE -> 0f
            else -> 2.1f
        }
        val ri = when (shape) {
            QrShape.DOTS -> 1.5f
            QrShape.ROUNDED -> 0.75f
            QrShape.SQUARE -> 0f
            else -> 1.1f
        }
        val ring = Paint(ink).apply { style = Paint.Style.STROKE; strokeWidth = cell * f; strokeJoin = Paint.Join.MITER }
        for ((fx, fy) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
            val l = box.left + fx * cell
            val t = box.top + fy * cell
            val o = RectF(l + cell / 2f, t + cell / 2f, l + 6.5f * cell, t + 6.5f * cell)
            c.drawRoundRect(o, cell * ro, cell * ro, ring)
            val inner = RectF(l + 2f * cell, t + 2f * cell, l + 5f * cell, t + 5f * cell)
            val sh = (1f - f) * 1.5f * cell
            inner.inset(sh, sh)
            c.drawRoundRect(inner, cell * ri, cell * ri, ink)
        }
    }

    /** The channel picture (or its first letter on its colour) in the middle, with a white ring. */
    fun logo(c: Canvas, m: QrMatrix, box: RectF, photo: Bitmap?, title: String, ringColor: Int, scale: Float) {
        val n = m.size
        val cell = box.width() / n
        val r = logoSpan(n) * cell / 2f * 0.92f * scale
        if (r <= 0f) return
        val cx = box.centerX()
        val cy = box.centerY()
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.color = ringColor
        c.drawCircle(cx, cy, r + cell * 0.45f, p)
        if (photo != null) {
            val sh = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val sc = max(2 * r / photo.width, 2 * r / photo.height)
            val mx = Matrix()
            mx.setScale(sc, sc)
            mx.postTranslate(cx - photo.width * sc / 2f, cy - photo.height * sc / 2f)
            sh.setLocalMatrix(mx)
            p.shader = sh
            c.drawCircle(cx, cy, r, p)
        } else {
            val col = Avatars.color(title)
            p.shader = LinearGradient(0f, cy - r, 0f, cy + r, blend8(col, Color.WHITE, 0.15f), blend8(col, Color.BLACK, 0.25f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r, p)
            p.shader = null
            p.color = Color.WHITE
            p.textAlign = Paint.Align.CENTER
            p.typeface = Ty.face(700)
            p.textSize = r * 0.95f
            val fm = p.fontMetrics
            c.drawText(Avatars.initials(title).take(1), cx, cy - (fm.ascent + fm.descent) / 2f, p)
        }
    }

    /** v45: the paints of one card (made once per view or picture). */
    class CardPaints {
        val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        val name = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ty.face(700) }
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = 0xFF8A8F98.toInt() }
        val box = RectF()
        val r = RectF()
    }

    /**
     * v45: the white card in [card] (as tall as [CARD_K] × its width): a soft shadow ([unit] = 1 dp), the code with
     * 4 empty modules on every side, the picture in the middle, then the name and "Passkal" under the margin.
     */
    fun card(c: Canvas, card: RectF, m: QrMatrix, th: QrTheme, shape: Int, reveal: Float, logoIn: Float, photo: Bitmap?, title: String, label: String, p: CardPaints, unit: Float) {
        val cw = card.width()
        if (cw <= 0f) return
        val n = m.size
        val cell = cw / (n + 8)
        val rr = min(cw * 0.075f, cell * 3f)
        // A soft shadow: a few faint layers, lower and wider each time (cheap on every phone).
        for (i in 1..3) {
            val d = unit * i * 2.5f
            p.shadow.color = Color.argb(22 - i * 4, 0, 0, 0)
            p.r.set(card.left - d * 0.5f, card.top + d * 0.8f, card.right + d * 0.5f, card.bottom + d * 1.4f)
            c.drawRoundRect(p.r, rr + d, rr + d, p.shadow)
        }
        c.drawRoundRect(card, rr, rr, p.card)
        val left = card.left + 4 * cell
        val top = card.top + 4 * cell
        p.box.set(left, top, left + n * cell, top + n * cell)
        p.ink.shader = LinearGradient(p.box.left, p.box.top, p.box.right, p.box.bottom, th.inkA, th.inkB, Shader.TileMode.CLAMP)
        modules(c, m, p.box, p.ink, reveal, shape)
        logo(c, m, p.box, photo, title, Color.WHITE, logoIn)
        // Under the code and its empty margin: the name, then "Passkal".
        val labelTop = p.box.bottom + 4 * cell
        p.name.textSize = cw * 0.068f
        p.name.shader = LinearGradient(card.left, 0f, card.right, 0f, th.inkA, th.inkB, Shader.TileMode.CLAMP)
        val text = TextUtils.ellipsize(label, p.name, cw - 8 * cell, TextUtils.TruncateAt.END).toString()
        val nameBase = labelTop + p.name.textSize * 1.02f
        c.drawText(text, card.centerX(), nameBase, p.name)
        p.small.textSize = cw * 0.04f
        c.drawText("Passkal", card.centerX(), nameBase + p.small.textSize * 1.75f, p.small)
    }

    /**
     * The chosen emojis in drifting rows ([t] in seconds), big and small rows in turn. v45: near [clear] and
     * [clear2] (the card, the link) they shrink and fade away, so they never reach the code.
     */
    fun emojiLayer(c: Canvas, ctx: Context, w: Float, h: Float, emojis: List<String>, t: Float, unit: Float, animate: Boolean,
                   clear: RectF?, clear2: RectF?, tp: TextPaint, box: RectF) {
        if (emojis.isEmpty()) return
        val step = unit * 3.4f
        val drift = (t * unit * 0.35f) % (step * 2f)
        tp.textAlign = Paint.Align.CENTER
        var row = 0
        var y = -step * 2f + drift
        var i = 0
        while (y < h + step) {
            val big = row % 2 == 0
            val base = unit * (if (big) 1.4f else 1.05f)
            var x = if (big) step * 0.4f else step * 1.1f
            while (x < w + step) {
                val idx = i
                i++
                val k = min(away(clear, x, y, base, unit), away(clear2, x, y, base, unit))
                if (k > 0.05f) {
                    val e = emojis[idx % emojis.size]
                    val size = base * (0.45f + 0.55f * k)
                    val wob = sin((t * 0.9f + idx * 0.7f).toDouble()).toFloat()
                    c.save()
                    c.rotate((if (idx % 2 == 0) -14f else 12f) + wob * 6f, x, y)
                    if (PkStore.isId(e)) {
                        box.set(x - size / 2f, y - size / 2f, x + size / 2f, y + size / 2f)
                        PkDraw.draw(c, ctx, e, box, animate)
                    } else {
                        tp.textSize = size
                        tp.alpha = (255 * k).toInt().coerceIn(0, 255)
                        val fm = tp.fontMetrics
                        c.drawText(e, x, y - (fm.ascent + fm.descent) / 2f, tp)
                    }
                    c.restore()
                }
                x += step * 1.4f
            }
            y += step
            row++
        }
    }

    /** 1 far from [r], falling to 0 as an emoji of [size] at (x, y) comes within reach of it. */
    private fun away(r: RectF?, x: Float, y: Float, size: Float, unit: Float): Float {
        if (r == null || r.isEmpty) return 1f
        val dx = max(max(r.left - x, x - r.right), 0f)
        val dy = max(max(r.top - y, y - r.bottom), 0f)
        val d = hypot(dx, dy) - size * 0.6f
        return (d / (unit * 1.6f)).coerceIn(0f, 1f)
    }
}

/* ======================================================================================
 * The card on screen: spins in, dots appear; bounces when its colour changes
 * ====================================================================================== */

class QrCardView(private val a: V3Activity, private val ch: Channel, val link: String) : View(a) {
    private val qr = QrCode.encode(link, QrCode.H)
    private var photo: Bitmap? = ch.photoPath?.let { Images.load(it, a.dp(96)) }
    private val paints = QrDraw.CardPaints()
    private var reveal = 0f
    private var logoIn = 0f
    private var revealAnim: ValueAnimator? = null
    private var bounceAnim: ValueAnimator? = null

    /** v45: where the card is (the link goes under it, the emojis keep away from it). */
    val cardBox = RectF()
    var onCard: ((RectF) -> Unit)? = null
    var theme: QrTheme = QrThemes.list[0]
        set(v) { field = v; invalidate() }
    var shape: Int = QrShape.LIQUID
        set(v) { field = v; invalidate() }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        contentDescription = Tx6.qrTitle + ": " + QrSheet.label(ch)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        place(w.toFloat(), h.toFloat())
    }

    /** As big as fits: the width, a cap, and the height left above the link (small phones). */
    private fun place(w: Float, h: Float) {
        val topBand = a.dpf(44f)
        val below = a.dpf(58f)
        val cw = min(min(w * 0.84f, a.dpf(330f)), (h - topBand - below - a.dpf(12f)) / QrDraw.CARD_K).coerceAtLeast(a.dpf(120f))
        val chH = cw * QrDraw.CARD_K
        val top = max(a.dpf(8f), topBand + (h - topBand - below - chH) / 2f)
        cardBox.set((w - cw) / 2f, top, (w + cw) / 2f, top + chH)
        pivotX = cardBox.centerX()
        pivotY = cardBox.centerY()
        val box = RectF(cardBox)
        post { onCard?.invoke(box) }
    }

    /** Spins in like a coin, then the dots grow from the middle and the picture pops. */
    fun enter() {
        rotationY = -110f
        scaleX = 0.7f
        scaleY = 0.7f
        alpha = 0f
        cameraDistance = 12000f * resources.displayMetrics.density
        animate().rotationY(0f).scaleX(1f).scaleY(1f).alpha(1f).setDuration(820).setInterpolator(OvershootInterpolator(1.1f)).start()
        grow(1100, 260)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            startDelay = 900
            interpolator = OvershootInterpolator(2.6f)
            addUpdateListener { logoIn = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** v45: the dots grow again from the middle (a new code shape). */
    fun replay() {
        grow(620, 0)
    }

    private fun grow(ms: Long, delay: Long) {
        revealAnim?.cancel()
        revealAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            startDelay = delay
            interpolator = PathInterpolator(0.25f, 0.1f, 0.2f, 1f)
            addUpdateListener { reveal = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** v45: a small bounce when the colour changes: up a little, a touch under, and settle. */
    fun bounce() {
        bounceAnim?.cancel()
        bounceAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 340
            interpolator = LinearInterpolator()
            addUpdateListener {
                val k = bounceAt(it.animatedValue as Float)
                scaleX = k
                scaleY = k
            }
            start()
        }
    }

    private fun smooth(k: Float): Float = k * k * (3f - 2f * k)

    private fun bounceAt(u: Float): Float = when {
        u < 0.28f -> 1f + 0.035f * sin(u / 0.28f * (PI.toFloat() / 2f))
        u < 0.62f -> 1.035f + (0.993f - 1.035f) * smooth((u - 0.28f) / 0.34f)
        else -> 0.993f + 0.007f * smooth(((u - 0.62f) / 0.38f).coerceIn(0f, 1f))
    }

    override fun onDraw(c: Canvas) {
        if (cardBox.isEmpty) return
        QrDraw.card(c, cardBox, qr, theme, shape, reveal, logoIn, photo, ch.title, QrSheet.label(ch), paints, a.dpf(1f))
    }
}

/** The colour background with the drifting emojis (behind the card). v45: a new one spreads in a circle. */
class QrBackdrop(private val a: V3Activity) : View(a) {
    private val t0 = System.nanoTime()
    private var front = QrBackPainter()
    private var back = QrBackPainter()
    private var oldTheme: QrTheme? = null
    private var oldStyle = QrBg.SOFT
    private var wave = 1f
    private var wx = 0f
    private var wy = 0f
    private var anim: ValueAnimator? = null
    private val hole = Path()
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val ebox = RectF()

    var theme: QrTheme = QrThemes.list[0]
        private set
    var bgStyle: Int = QrBg.SOFT
        private set
    var emojis: List<String> = emptyList()
        set(v) { field = v; invalidate() }

    /** The card and the link under it: emojis keep away from both. */
    val clear = RectF()
    val clear2 = RectF()

    init {
        PkClock.watch(this)
    }

    /** At once (a wave that is running carries on with it). */
    fun show(th: QrTheme, style: Int) {
        theme = th
        bgStyle = style
        invalidate()
    }

    /** A new background spreading from (x, y) in a circle, with a soft light along its edge. */
    fun change(th: QrTheme, style: Int, x: Float, y: Float) {
        if (th === theme && style == bgStyle) return
        if (width == 0 || height == 0) return show(th, style)
        val swap = back
        back = front
        front = swap
        oldTheme = theme
        oldStyle = bgStyle
        theme = th
        bgStyle = style
        wx = x
        wy = y
        wave = 0f
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 560
            interpolator = PathInterpolator(0.33f, 0f, 0.15f, 1f)
            addUpdateListener { wave = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val t = (System.nanoTime() - t0) / 1e9f
        val ot = oldTheme
        if (wave < 1f && ot != null) {
            back.draw(c, w, h, ot, oldStyle, t)
            val far = max(max(hypot(wx, wy), hypot(w - wx, wy)), max(hypot(wx, h - wy), hypot(w - wx, h - wy)))
            val r = far * wave
            hole.reset()
            hole.addCircle(wx, wy, r, Path.Direction.CW)
            c.save()
            c.clipPath(hole)
            front.draw(c, w, h, theme, bgStyle, t)
            c.restore()
            ring.strokeWidth = a.dpf(3f) + a.dpf(14f) * (1f - wave)
            ring.color = Color.argb((110 * (1f - wave)).toInt().coerceIn(0, 255), 255, 255, 255)
            c.drawCircle(wx, wy, r, ring)
        } else {
            front.draw(c, w, h, theme, bgStyle, t)
        }
        QrDraw.emojiLayer(c, a, w, h, emojis, t, a.dpf(24f), true, clear, clear2, tp, ebox)
    }
}

/* ======================================================================================
 * The QR sheet: card + link + colours / style / emojis + share / save
 * ====================================================================================== */

class QrSheet(private val a: V3Activity, private val ch: Channel) : MgSheet(a, 0.94f) {
    companion object {
        fun label(ch: Channel): String = if (ch.isPublic && ch.username.isNotEmpty()) "@" + ch.username else ch.title

        /** Quick picks for the emoji tab. */
        private val SUGGEST = listOf("✨", "💙", "🔥", "⭐", "🌙", "🎉", "📚", "🎵", "☕", "🌿", "💎", "🚀")
    }

    private val link = PublicLink.web(ch)
    private val chColours: IntArray? = ChColors.of(ChExtra.color(a, ch.id))
    private val chTheme: QrTheme? = chColours?.let { QrColor.fromChannel(it) }
    // v46: the channel's own design (chosen by its owner); only they (and admins who may edit its info) change it.
    private val canEdit = QrDesign46.canEdit(ch)
    private val startLook = QrDesign46.start(a, ch, chColours != null)
    private var choice = startLook.first.theme
    private var hue = startLook.first.hue
    private var bgStyle = startLook.first.bg
    private var shape = startLook.first.shape
    private val emojis = startLook.first.emojis
    private val saver = Handler(Looper.getMainLooper())
    private var ready = false
    private var dirty = startLook.second && canEdit
    private var customTheme: QrTheme? = null
    private var customHue = -1f
    private val backdrop = QrBackdrop(a)
    private val cardView = QrCardView(a, ch, link)
    private val swatches = ArrayList<Pair<Int, QrSwatch>>()
    private val bgChips = ArrayList<QrStyleChip>()
    private val shapeChips = ArrayList<QrStyleChip>()
    private val hueBar = QrHueBar(a) { h, done -> pickHue(h, done) }
    private val chips = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
    private val toast = a.text("", Ty.labelLarge, Color.WHITE, 1)
    private val main = Handler(Looper.getMainLooper())
    private val linkPill = a.row()
    private val linkText: TextView = a.text(link.removePrefix("https://"), Ty.labelLarge, Color.WHITE, 1)
    private val copyIcon = SvgIcon(a, Icons20.COPY, Color.WHITE)
    private val copyBox = FrameLayout(a)
    private val panels = ArrayList<View>()
    private var tab = 0
    private var busy = false

    init {
        val rr = a.dpf(28f)
        panel.clipToOutline = true
        val col = a.column()
        // Top: the card over its background, the link under the card.
        val stage = FrameLayout(a)
        stage.addView(backdrop, flp(MATCH, MATCH))
        stage.addView(cardView, flp(MATCH, MATCH))
        buildLinkPill()
        stage.addView(linkPill, flp(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        cardView.onCard = { box -> placeLink(box) }
        toast.apply {
            gravity = Gravity.CENTER
            setPadding(a.dp(16), a.dp(10), a.dp(18), a.dp(10))
            background = rounded(0xE618191B.toInt(), a.dpf(22f))
            visibility = View.GONE
            compoundDrawablePadding = a.dp(8)
        }
        stage.addView(toast, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = a.dp(16) })
        val close = a.iconButton(R.drawable.ic_close, Color.WHITE, Txt.close) { close() }
        close.background = oval(0x55000000)
        stage.addView(close, flp(a.dp(44), a.dp(44), Gravity.TOP or Gravity.END).apply { setMargins(0, a.dp(4), a.dp(12), 0) })
        // v48: scan someone else's QR code (a channel, a post or the app) with the camera.
        val scan = FrameLayout(a).apply {
            background = oval(0x55000000)
            contentDescription = Tx48.qrScan
            isClickable = true
            addView(SvgIcon(a, Icons34.CAMERA, Color.WHITE), flp(a.dp(22), a.dp(22), Gravity.CENTER))
            setOnClickListener { QrScanSheet(a).show() }
        }
        stage.addView(scan, flp(a.dp(44), a.dp(44), Gravity.TOP or Gravity.START).apply { setMargins(a.dp(12), a.dp(4), 0, 0) })
        col.addView(stage, lp(MATCH, 0, 1f))
        // Bottom: for the channel's owner, tabs (colour · style · emoji) and their choices; then share / download.
        // Everyone else sees the owner's design as it is, with no choices.
        val controls = a.column().apply {
            setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
            setBackgroundColor(s.surfaceContainerLow)
        }
        if (canEdit) {
            controls.addView(QrTabs(a, s, listOf(TxQr45.tabColour, TxQr45.tabStyle, TxQr45.tabEmoji)) { showTab(it) }, lp(MATCH, a.dp(40)))
            val box = FrameLayout(a)
            panels.add(colourPanel())
            panels.add(stylePanel())
            panels.add(emojiPanel())
            panels.forEachIndexed { i, v ->
                v.visibility = if (i == 0) View.VISIBLE else View.GONE
                box.addView(v, flp(MATCH, MATCH))
            }
            controls.addView(box, lp(MATCH, a.dp(132)).apply { topMargin = a.dp(12) })
            if (QrDesign46.onServer(ch)) {
                controls.addView(a.text(Tx46.qrEveryone, Ty.bodySmall, s.onSurfaceVariant, 2), lp(MATCH, WRAP).apply { topMargin = a.dp(6) })
            }
        }
        val actions = a.row()
        val tiles = listOf(
            SvgTile(a, s, Icons35.SHARE, Tx46.qrShare, true) { shareImage() },
            SvgTile(a, s, Icons35.DOWNLOAD, Tx46.qrDownload, false) { saveImage() },
        )
        tiles.forEachIndexed { i, v -> actions.addView(v, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = a.dp(8) }) }
        controls.addView(actions, lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
        col.addView(controls, lp(MATCH, WRAP))
        content.addView(col, flp(MATCH, MATCH))
        panel.background = rounded(s.surfaceContainerLow, rr, rr, 0f, 0f)
        applyChoice(false)
        if (canEdit) drawChips()
        ready = true
        // An owner's design from before v46 (kept on this phone) becomes the channel's design.
        if (dirty) saver.postDelayed({ flushSave() }, 600)
        onClosed = {
            main.removeCallbacksAndMessages(null)
            saver.removeCallbacksAndMessages(null)
            flushSave()
        }
    }

    override fun show() {
        super.show()
        cardView.post { cardView.enter() }
        linkPill.animate().alpha(1f).setStartDelay(650).setDuration(320).start()
    }

    /* ---------- the choices ---------- */

    private fun customFor(h: Float): QrTheme {
        val ct = customTheme
        if (ct != null && customHue == h) return ct
        val made = QrColor.fromHue(h)
        customTheme = made
        customHue = h
        return made
    }

    private fun current(): QrTheme = when (choice) {
        QrColor.CHANNEL -> chTheme ?: QrThemes.list[0]
        QrColor.CUSTOM -> customFor(hue)
        else -> QrThemes.list.getOrElse(choice) { QrThemes.list[0] }
    }

    private fun applyChoice(animate: Boolean) {
        val th = current()
        if (animate) backdrop.change(th, bgStyle, cardView.cardBox.centerX(), cardView.cardBox.centerY())
        else backdrop.show(th, bgStyle)
        cardView.theme = th
        cardView.shape = shape
        if (animate) cardView.bounce()
        backdrop.emojis = emojis.toList()
        refreshControls(th, animate)
        tintLink(th)
        saveAll()
    }

    private fun refreshControls(th: QrTheme, animate: Boolean) {
        swatches.forEach { (id, sw) -> sw.mark(id == choice, animate) }
        val ct = customFor(hue)
        swatches.firstOrNull { it.first == QrColor.CUSTOM }?.second?.colors = intArrayOf(ct.a, ct.b)
        bgChips.forEachIndexed { i, chip ->
            chip.preview.theme = th
            chip.mark(i == bgStyle)
        }
        shapeChips.forEachIndexed { i, chip ->
            chip.preview.theme = th
            chip.mark(i == shape)
        }
        hueBar.active = choice == QrColor.CUSTOM
    }

    /** v46: the owner's change is sent to the channel a moment after they stop choosing (and when the sheet closes). */
    private fun saveAll() {
        if (!canEdit || !ready) return
        dirty = true
        saver.removeCallbacksAndMessages(null)
        saver.postDelayed({ flushSave() }, 1200)
    }

    private fun flushSave() {
        if (!canEdit || !dirty) return
        dirty = false
        QrDesign46.save(a, ch, QrLook46(choice, hue, bgStyle, shape, ArrayList(emojis))) { }
    }

    private fun pickChoice(id: Int) {
        if (id == choice) return
        choice = id
        applyChoice(true)
    }

    private fun pickBg(v: Int) {
        if (v == bgStyle) return
        bgStyle = v
        applyChoice(true)
    }

    private fun pickShape(v: Int) {
        if (v == shape) return
        shape = v
        applyChoice(true)
        cardView.replay()
    }

    /** The colour bar: the first touch switches to your own colour; then it follows the finger. */
    private fun pickHue(h: Float, done: Boolean) {
        hue = h
        if (choice != QrColor.CUSTOM) {
            choice = QrColor.CUSTOM
            applyChoice(true)
            return
        }
        val th = current()
        backdrop.show(th, bgStyle)
        cardView.theme = th
        refreshControls(th, false)
        tintLink(th)
        if (done) saveAll()
    }

    /* ---------- the panels ---------- */

    private fun scroller(child: View): HorizontalScrollView = HorizontalScrollView(a).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(child)
    }

    private fun colourPanel(): View {
        val col = a.column()
        val row = a.row().apply { setPadding(a.dp(2), a.dp(4), a.dp(2), a.dp(4)) }
        val ids = ArrayList<Int>()
        if (chTheme != null) ids.add(QrColor.CHANNEL)
        ids.add(QrColor.CUSTOM)
        QrPalette.order.forEach { if (it in QrThemes.list.indices && it !in ids) ids.add(it) }
        QrThemes.list.indices.forEach { if (it !in ids) ids.add(it) }
        var n = 0
        ids.forEachIndexed { k, id ->
            val sw = QrSwatch(a, s.onSurface).apply {
                isClickable = true
                background = ripple(s.onSurface, null, oval(Color.WHITE))
                setOnClickListener {
                    qrTick()
                    pickChoice(id)
                }
            }
            when (id) {
                QrColor.CHANNEL -> {
                    val t = chTheme ?: QrThemes.list[0]
                    sw.colors = intArrayOf(t.a, t.b)
                    sw.contentDescription = TxQr45.channelColour
                }
                QrColor.CUSTOM -> {
                    val t = customFor(hue)
                    sw.rainbow = true
                    sw.colors = intArrayOf(t.a, t.b)
                    sw.contentDescription = TxQr45.custom
                }
                else -> {
                    val t = QrThemes.list[id]
                    sw.colors = intArrayOf(t.a, t.b)
                    n++
                    sw.contentDescription = String.format(Locale.US, TxQr45.colourN, n)
                }
            }
            swatches.add(id to sw)
            row.addView(sw, lp(a.dp(40), a.dp(40)).apply { marginEnd = a.dp(8) })
            // They pop in one after another.
            sw.scaleX = 0.6f
            sw.scaleY = 0.6f
            sw.alpha = 0f
            sw.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(160L + k * 14L).setDuration(240).setInterpolator(OvershootInterpolator(1.6f)).start()
        }
        col.addView(scroller(row), lp(MATCH, WRAP))
        col.addView(a.text(TxQr45.hueHint, Ty.labelMedium, s.onSurfaceVariant, 1), lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
        hueBar.hue = hue
        hueBar.contentDescription = TxQr45.hueHint
        col.addView(hueBar, lp(MATCH, a.dp(34)).apply { topMargin = a.dp(4) })
        return col
    }

    private fun stylePanel(): View {
        val col = a.column()
        col.addView(a.text(TxQr45.background, Ty.labelMedium, s.onSurfaceVariant, 1))
        val r1 = a.row().apply { setPadding(a.dp(2), a.dp(2), a.dp(2), a.dp(2)) }
        listOf(QrBg.SOFT to TxQr45.bgSoft, QrBg.GLOW to TxQr45.bgGlow, QrBg.AURORA to TxQr45.bgAurora).forEach { (v, label) ->
            val chip = QrStyleChip(a, s, label, true, v) { pickBg(v) }
            bgChips.add(chip)
            r1.addView(chip, lp(WRAP, a.dp(36)).apply { marginEnd = a.dp(8) })
        }
        col.addView(scroller(r1), lp(MATCH, WRAP).apply { topMargin = a.dp(4) })
        col.addView(a.text(TxQr45.codeShape, Ty.labelMedium, s.onSurfaceVariant, 1), lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        val r2 = a.row().apply { setPadding(a.dp(2), a.dp(2), a.dp(2), a.dp(2)) }
        listOf(QrShape.LIQUID to TxQr45.shapeLiquid, QrShape.DOTS to TxQr45.shapeDots, QrShape.ROUNDED to TxQr45.shapeRounded, QrShape.SQUARE to TxQr45.shapeClassic).forEach { (v, label) ->
            val chip = QrStyleChip(a, s, label, false, v) { pickShape(v) }
            shapeChips.add(chip)
            r2.addView(chip, lp(WRAP, a.dp(36)).apply { marginEnd = a.dp(8) })
        }
        col.addView(scroller(r2), lp(MATCH, WRAP).apply { topMargin = a.dp(4) })
        return col
    }

    private fun emojiPanel(): View {
        val col = a.column()
        col.addView(scroller(chips), lp(MATCH, WRAP))
        val picks = a.row()
        SUGGEST.forEach { e ->
            picks.addView(a.text(e, Ty.titleLarge, s.onSurface, 1).apply {
                gravity = Gravity.CENTER
                background = rippleRound(s.onSurface, a.dpf(19f), s.surfaceContainerHigh)
                isClickable = true
                contentDescription = TxQr45.quickPicks + " " + e
                setOnClickListener {
                    qrTick()
                    addEmoji(e)
                }
            }, lp(a.dp(38), a.dp(38)).apply { marginEnd = a.dp(6) })
        }
        col.addView(scroller(picks), lp(MATCH, WRAP).apply { topMargin = a.dp(2) })
        col.addView(a.text(TxQr45.emojiNote, Ty.bodySmall, s.onSurfaceVariant, 2), lp(MATCH, WRAP).apply { topMargin = a.dp(4) })
        return col
    }

    /** The panel of tab [i] slides in from its side, the old one fades away. */
    private fun showTab(i: Int) {
        if (i == tab) return
        val nw = panels.getOrNull(i) ?: return
        val old = panels.getOrNull(tab)
        val dir = (if (i > tab) 1f else -1f) * (if (a.rtl3) -1f else 1f)
        tab = i
        if (old != null) {
            old.animate().cancel()
            old.animate().alpha(0f).translationX(-dir * a.dpf(20f)).setDuration(140).withEndAction { old.visibility = View.GONE }.start()
        }
        nw.animate().cancel()
        nw.visibility = View.VISIBLE
        nw.alpha = 0f
        nw.translationX = dir * a.dpf(20f)
        nw.animate().alpha(1f).translationX(0f).setDuration(220).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
    }

    /* ---------- the link under the card ---------- */

    private fun buildLinkPill() {
        val r = a.dpf(20f)
        linkPill.gravity = Gravity.CENTER_VERTICAL
        linkPill.setPaddingRelative(a.dp(16), a.dp(6), a.dp(6), a.dp(6))
        linkPill.background = ripple(Color.WHITE, rounded(0x40000000, r), rounded(Color.WHITE, r))
        linkPill.isClickable = true
        linkPill.isLongClickable = true
        linkPill.contentDescription = TxQr45.copyHint
        linkPill.setOnClickListener { copyLink() }
        linkPill.setOnLongClickListener {
            linkPill.qrTick()
            shareLink()
            true
        }
        linkPill.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(110).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
            }
            false
        }
        // A web address reads left to right, also in Arabic.
        linkText.textDirection = View.TEXT_DIRECTION_LTR
        linkPill.addView(linkText, lp(WRAP, WRAP))
        copyBox.background = oval(0x33FFFFFF)
        copyBox.addView(copyIcon, flp(a.dp(16), a.dp(16), Gravity.CENTER))
        linkPill.addView(copyBox, lp(a.dp(28), a.dp(28)).apply { marginStart = a.dp(10) })
        linkPill.alpha = 0f
    }

    private fun placeLink(box: RectF) {
        linkText.maxWidth = (box.width() - a.dp(56)).toInt().coerceAtLeast(a.dp(80))
        linkPill.translationY = box.bottom + a.dpf(14f)
        backdrop.clear.set(box)
        backdrop.clear2.set(box.left + a.dpf(12f), box.bottom + a.dpf(10f), box.right - a.dpf(12f), box.bottom + a.dpf(58f))
    }

    /** Light backgrounds get a light pill with dark letters; the others a dark glass with white ones. */
    private fun tintLink(th: QrTheme) {
        val light = ColorUtils.calculateLuminance(blend8(th.a, th.b, 0.5f) or 0xFF000000.toInt()) > 0.5
        val r = a.dpf(20f)
        val fg = if (light) 0xFF1A1B1E.toInt() else Color.WHITE
        linkPill.background = ripple(fg, rounded(if (light) 0xCCFFFFFF.toInt() else 0x40000000, r), rounded(Color.WHITE, r))
        linkText.setTextColor(fg)
        copyIcon.color = fg
        copyBox.background = oval(if (light) 0x1A000000 else 0x33FFFFFF)
    }

    private fun copyLink() {
        try {
            val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("link", link))
        } catch (e: Throwable) {
            Watch.caught(e, "v18_Qr.kt:copy")
            return
        }
        linkPill.qrTick()
        copyIcon.set(Icons20.CHECK)
        copyIcon.scaleX = 0.4f
        copyIcon.scaleY = 0.4f
        copyIcon.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(2.4f)).start()
        copyIcon.postDelayed({ copyIcon.set(Icons20.COPY) }, 1600)
        showToast(Tx3.linkCopied, true)
    }

    /* ---------- emojis ---------- */

    /** Adds [e] behind the code (false when 5 are there already). */
    private fun addEmoji(e: String): Boolean {
        if (emojis.contains(e)) return true
        if (emojis.size >= QrPrefs.MAX_EMOJI) {
            showToast(String.format(Locale.US, Tx6.qrEmojiMax, QrPrefs.MAX_EMOJI), false)
            return false
        }
        emojis.add(e)
        saveAll()
        backdrop.emojis = emojis.toList()
        drawChips()
        return true
    }

    /** The chosen emojis (each with ✕ to take it off) and "+" to add (5 at most). */
    private fun drawChips() {
        chips.removeAllViews()
        emojis.forEachIndexed { i, e ->
            val chip = FrameLayout(a)
            val face = FrameLayout(a).apply { background = oval(s.surfaceContainerHigh) }
            if (PkStore.isId(e)) face.addView(PkView(a, e, loop = true), flp(a.dp(28), a.dp(28), Gravity.CENTER))
            else face.addView(a.text(e, Ty.titleLarge, s.onSurface, 1).apply { gravity = Gravity.CENTER }, flp(MATCH, MATCH, Gravity.CENTER))
            chip.addView(face, flp(a.dp(46), a.dp(46), Gravity.CENTER))
            val x = a.text("✕", Ty.labelSmall, Color.WHITE, 1).apply {
                gravity = Gravity.CENTER
                background = oval(s.error)
                isClickable = true
                setOnClickListener {
                    qrTick()
                    emojis.removeAt(i)
                    saveAll()
                    backdrop.emojis = emojis.toList()
                    drawChips()
                }
            }
            chip.addView(x, flp(a.dp(20), a.dp(20), Gravity.TOP or Gravity.END))
            chips.addView(chip, lp(a.dp(54), a.dp(54)).apply { marginEnd = a.dp(6) })
        }
        if (emojis.size < QrPrefs.MAX_EMOJI) {
            val add = a.text("+", Ty.headlineSmall, s.accent, 1).apply {
                gravity = Gravity.CENTER
                background = ripple(s.onSurface, rounded(alpha(s.accent, 0.12f), a.dpf(23f)), rounded(Color.WHITE, a.dpf(23f)))
                isClickable = true
                contentDescription = Tx6.qrEmojis
                setOnClickListener { pickEmoji() }
            }
            chips.addView(add, lp(a.dp(46), a.dp(46)))
            if (emojis.isEmpty()) chips.addView(a.text(Tx6.qrEmojiHint, Ty.bodySmall, s.onSurfaceVariant, 2), lp(WRAP, WRAP).apply { marginStart = a.dp(10) })
        }
    }

    private fun pickEmoji() {
        val sheet = object : MgSheet(a, 0.5f) {}
        val panelView = EmojiPanel(a, s, onEmoji = { e ->
            if (emojis.contains(e)) return@EmojiPanel
            if (!addEmoji(e)) return@EmojiPanel sheet.close()
            if (emojis.size >= QrPrefs.MAX_EMOJI) sheet.close()
        }, onDelete = {
            if (emojis.isNotEmpty()) {
                emojis.removeAt(emojis.size - 1)
                saveAll()
                backdrop.emojis = emojis.toList()
                drawChips()
            }
        })
        sheet.content.addView(panelView, flp(MATCH, MATCH))
        sheet.show()
        panelView.post { panelView.refresh() }
    }

    /* ---------- sharing and saving ---------- */

    private fun shareLink() {
        try {
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ch.title + "\n" + link)
            LockGate.expectExternal()
            a.startActivity(Intent.createChooser(i, ch.title))
        } catch (e: Throwable) {
            Watch.caught(e, "v18_Qr.kt:share")
        }
    }

    /** v45: the card as a picture (the same one as saved), with the link as its text. */
    private fun shareImage() {
        if (busy || !Once.ok("qr45_share", 900)) return
        busy = true
        val th = current()
        val list = emojis.toList()
        val photoPath = ch.photoPath
        val st = bgStyle
        val sh = shape
        val app = a.applicationContext
        Thread {
            var made: File? = null
            try {
                val dir = File(app.filesDir, "files").apply { mkdirs() }
                val out = File(dir, "qr45_passkal-qr.jpg")
                QrImage.render(app, ch, link, th, list, photoPath, st, sh, out)
                made = out
            } catch (e: Throwable) {
                Watch.caught(e, "v18_Qr.kt:shareRender")
            }
            main.post {
                busy = false
                if (a.isFinishing) return@post
                val f = made ?: return@post showToast(TxQr45.shareFailed, false)
                try {
                    val uri = Uri.parse("content://" + a.packageName + ".passkal.files/" + f.name)
                    val i = Intent(Intent.ACTION_SEND).setType("image/jpeg")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .putExtra(Intent.EXTRA_TEXT, ch.title + "\n" + link)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    i.clipData = ClipData.newRawUri("", uri)
                    LockGate.expectExternal()
                    a.startActivity(Intent.createChooser(i, ch.title))
                } catch (e: Throwable) {
                    Watch.caught(e, "v18_Qr.kt:shareImage")
                    showToast(TxQr45.shareFailed, false)
                }
            }
        }.start()
    }

    /** The whole card as a tall picture (1080 × 1920) in the gallery. */
    private fun saveImage() {
        if (busy || !Once.ok("qr45_save", 900)) return
        busy = true
        val th = current()
        val list = emojis.toList()
        val photoPath = ch.photoPath
        val st = bgStyle
        val sh = shape
        Thread {
            var path: String? = null
            try {
                path = QrImage.render(a, ch, link, th, list, photoPath, st, sh, null)
            } catch (e: Throwable) {
                Watch.caught(e, "v18_Qr.kt:render")
            }
            main.post {
                busy = false
                val p = path ?: return@post showToast(Txt.saveFailed, false)
                Gallery.save(a, PhotoSource.file(p)) { ok -> showToast(if (ok) Tx6.qrSaved else Txt.saveFailed, ok) }
            }
        }.start()
    }

    /** A message at the bottom of the card area ("Saved to the album"). */
    private fun showToast(text: String, good: Boolean) {
        toast.text = (if (good) "✓  " else "") + text
        toast.setTextColor(if (good) 0xFF7CF29C.toInt() else Color.WHITE)
        toast.visibility = View.VISIBLE
        toast.alpha = 0f
        toast.translationY = a.dpf(20f)
        toast.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(OvershootInterpolator(1.6f)).start()
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ toast.animate().alpha(0f).translationY(a.dpf(10f)).setDuration(220).withEndAction { toast.visibility = View.GONE }.start() }, 2600)
    }
}

/** The saved picture: background with emojis, the card, a line under it, the website. */
object QrImage {
    /** Draws it into [out] (or a new file in the cache) and gives its path. */
    fun render(ctx: Context, ch: Channel, link: String, th: QrTheme, emojis: List<String>, photoPath: String?,
               bgStyle: Int = QrBg.SOFT, shape: Int = QrShape.LIQUID, out: File? = null): String {
        val w = 1080
        val h = 1920
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val qr = QrCode.encode(link, QrCode.H)
        val cw = 780f
        val chH = cw * QrDraw.CARD_K
        val textH = 190f
        val top = (h - chH - textH) / 2f
        val card = RectF((w - cw) / 2f, top, (w + cw) / 2f, top + chH)
        QrBackPainter().draw(c, w.toFloat(), h.toFloat(), th, bgStyle, 0f)
        val words = RectF(w * 0.08f, card.bottom + 40f, w * 0.92f, card.bottom + textH)
        QrDraw.emojiLayer(c, ctx, w.toFloat(), h.toFloat(), emojis, 0f, 58f, false, card, words, TextPaint(Paint.ANTI_ALIAS_FLAG), RectF())
        val photo = photoPath?.let { Images.load(it, 300) }
        QrDraw.card(c, card, qr, th, shape, 1f, 1f, photo, ch.title, QrSheet.label(ch), QrDraw.CardPaints(), 2.6f)
        // Under the card: what to do with it, and the website (dark letters on a light background).
        val light = ColorUtils.calculateLuminance(blend8(th.a, th.b, 0.5f) or 0xFF000000.toInt()) > 0.5
        val line = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER; color = if (light) 0xFF1A1B1E.toInt() else Color.WHITE; textSize = 40f; typeface = Ty.face(600)
            setShadowLayer(8f, 0f, 2f, if (light) 0x33FFFFFF else 0x55000000)
        }
        c.drawText(Tx6.qrScanLine, w / 2f, card.bottom + 110f, line)
        line.textSize = 30f
        line.typeface = Typeface.DEFAULT
        line.alpha = 220
        c.drawText(link.removePrefix("https://"), w / 2f, card.bottom + 160f, line)
        val f = out ?: run {
            val dir = File(ctx.cacheDir, "qr").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            File(dir, "passkal_qr_${ch.id}_${System.currentTimeMillis()}.jpg")
        }
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bmp.recycle()
        return f.absolutePath
    }
}
