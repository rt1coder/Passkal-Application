// v18: the channel's QR card. A white card with the QR (round "liquid" dots, rounded corner squares,
// the channel picture in the middle) over a colour background with up to 5 emojis drifting behind it.
// It spins in and the dots appear from the middle out. Colours and emojis are yours to change; the
// whole picture saves to the gallery as a tall image. The QR holds the channel's web link.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** One colour choice: the background gradient (a → b) and the QR's ink. */
class QrTheme(val a: Int, val b: Int, val ink: Int, val ink2: Int)

object QrThemes {
    val list = listOf(
        QrTheme(0xFF4FACFE.toInt(), 0xFF00C6FB.toInt(), 0xFF1565C0.toInt(), 0xFF0288D1.toInt()),
        QrTheme(0xFF7F53AC.toInt(), 0xFF647DEE.toInt(), 0xFF4527A0.toInt(), 0xFF3949AB.toInt()),
        QrTheme(0xFFFF6A88.toInt(), 0xFFFF99AC.toInt(), 0xFFC2185B.toInt(), 0xFFE91E63.toInt()),
        QrTheme(0xFF11998E.toInt(), 0xFF38EF7D.toInt(), 0xFF00695C.toInt(), 0xFF2E7D32.toInt()),
        QrTheme(0xFFF7971E.toInt(), 0xFFFFD200.toInt(), 0xFFE65100.toInt(), 0xFFF57C00.toInt()),
        QrTheme(0xFF232526.toInt(), 0xFF414345.toInt(), 0xFF18191B.toInt(), 0xFF37474F.toInt()),
        QrTheme(0xFFF857A6.toInt(), 0xFFFF5858.toInt(), 0xFFAD1457.toInt(), 0xFFD84315.toInt()),
        QrTheme(0xFF2E3192.toInt(), 0xFF1BFFFF.toInt(), 0xFF283593.toInt(), 0xFF00838F.toInt()),
    )
}

/** What each channel's card looks like (colour, emojis), remembered on this phone. */
object QrPrefs {
    const val MAX_EMOJI = 5
    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v18_qr", Context.MODE_PRIVATE)
    fun theme(ctx: Context, id: Long): Int = p(ctx).getInt("t_$id", 0).coerceIn(0, QrThemes.list.size - 1)
    fun emojis(ctx: Context, id: Long): MutableList<String> =
        p(ctx).getString("e_$id", "").orEmpty().split("|").filter { it.isNotEmpty() }.take(MAX_EMOJI).toMutableList()
    fun save(ctx: Context, id: Long, theme: Int, emojis: List<String>) {
        p(ctx).edit().putInt("t_$id", theme).putString("e_$id", emojis.take(MAX_EMOJI).joinToString("|")).apply()
    }
}

/* ======================================================================================
 * Drawing (the same code for the screen and for the saved picture)
 * ====================================================================================== */

object QrDraw {
    /** The middle (in modules) kept free for the channel picture. Level H recovers it easily. */
    fun logoSpan(size: Int): Int {
        var n = (size * 0.22f).toInt()
        if ((size - n) % 2 != 0) n++
        return n
    }

    /**
     * The QR in [box] (a square). [reveal] 0..1: dots grow in from the middle out (1 = all there).
     * Round dots joined to their neighbours ("liquid"), the 3 corner squares rounded.
     */
    fun modules(c: Canvas, m: QrMatrix, box: RectF, ink: Paint, reveal: Float) {
        val n = m.size
        val cell = box.width() / n
        val span = logoSpan(n)
        val lo = (n - span) / 2
        val hi = lo + span
        val maxD = hypot(n / 2f, n / 2f)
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
            val r = cell * 0.5f * s
            c.drawCircle(cx, cy, r, ink)
            if (s >= 1f) {
                if (on(x + 1, y) && k(x + 1, y) >= 1f) c.drawRect(cx, cy - r, cx + cell, cy + r, ink)
                if (on(x, y + 1) && k(x, y + 1) >= 1f) c.drawRect(cx - r, cy, cx + r, cy + cell, ink)
            }
        }
        // The three corner squares: a rounded ring and a rounded centre.
        val f = (reveal * 2.2f).coerceIn(0f, 1f)
        if (f <= 0f) return
        val ring = Paint(ink).apply { style = Paint.Style.STROKE; strokeWidth = cell * f }
        for ((fx, fy) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
            val l = box.left + fx * cell
            val t = box.top + fy * cell
            val o = RectF(l + cell / 2f, t + cell / 2f, l + 6.5f * cell, t + 6.5f * cell)
            c.drawRoundRect(o, cell * 2.1f, cell * 2.1f, ring)
            val inner = RectF(l + 2f * cell, t + 2f * cell, l + 5f * cell, t + 5f * cell)
            val sh = (1f - f) * 1.5f * cell
            inner.inset(sh, sh)
            c.drawRoundRect(inner, cell * 1.1f, cell * 1.1f, ink)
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

    /** The background: the gradient and the chosen emojis in drifting rows ([t] in seconds). */
    fun backdrop(c: Canvas, ctx: Context, w: Float, h: Float, theme: QrTheme, emojis: List<String>, t: Float, unit: Float, animate: Boolean) {
        val bg = Paint()
        bg.shader = LinearGradient(0f, 0f, w, h, theme.a, theme.b, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, bg)
        // A soft light in the top corner.
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.shader = android.graphics.RadialGradient(w * 0.15f, h * 0.1f, w * 0.9f, intArrayOf(0x40FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, glow)
        if (emojis.isEmpty()) return
        val step = unit * 3.4f
        val size = unit * 1.25f
        val drift = (t * unit * 0.35f) % (step * 2f)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = size }
        val box = RectF()
        var row = 0
        var y = -step * 2f + drift
        var i = 0
        while (y < h + step) {
            var x = if (row % 2 == 0) step * 0.4f else step * 1.1f
            while (x < w + step) {
                val e = emojis[i % emojis.size]
                val wob = sin((t * 0.9f + i * 0.7f).toDouble()).toFloat()
                c.save()
                c.rotate((if (i % 2 == 0) -14f else 12f) + wob * 6f, x, y)
                if (PkStore.isId(e)) {
                    box.set(x - size / 2f, y - size / 2f, x + size / 2f, y + size / 2f)
                    PkDraw.draw(c, ctx, e, box, animate)
                } else {
                    val fm = tp.fontMetrics
                    c.drawText(e, x, y - (fm.ascent + fm.descent) / 2f, tp)
                }
                c.restore()
                x += step * 1.4f
                i++
            }
            y += step
            row++
        }
    }
}

/* ======================================================================================
 * The card on screen: spins in, dots appear, emojis drift behind
 * ====================================================================================== */

class QrCardView(private val a: V3Activity, private val ch: Channel, val link: String) : View(a) {
    private val qr = QrCode.encode(link, QrCode.H)
    private var photo: Bitmap? = ch.photoPath?.let { Images.load(it, a.dp(96)) }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val name = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ty.face(700) }
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = 0xFF8A8F98.toInt() }
    private val qrBox = RectF()
    private val cardBox = RectF()
    private var reveal = 0f
    private var logoIn = 0f
    var theme: QrTheme = QrThemes.list[0]
        set(v) { field = v; invalidate() }
    var emojis: List<String> = emptyList()
        set(v) { field = v; invalidate() }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    /** Spins in like a coin, then the dots grow from the middle and the picture pops. */
    fun enter() {
        rotationY = -110f
        scaleX = 0.7f
        scaleY = 0.7f
        alpha = 0f
        cameraDistance = 12000f * resources.displayMetrics.density
        animate().rotationY(0f).scaleX(1f).scaleY(1f).alpha(1f).setDuration(820).setInterpolator(OvershootInterpolator(1.1f)).start()
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1100
            startDelay = 260
            interpolator = PathInterpolator(0.25f, 0.1f, 0.2f, 1f)
            addUpdateListener { reveal = it.animatedValue as Float; invalidate() }
            start()
        }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            startDelay = 900
            interpolator = OvershootInterpolator(2.6f)
            addUpdateListener { logoIn = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** A quick spin when the colour changes. */
    fun spin() {
        animate().cancel()
        rotationY = 0f
        animate().rotationY(360f).setDuration(650).setInterpolator(PathInterpolator(0.3f, 0f, 0.1f, 1f)).withEndAction { rotationY = 0f }.start()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        // The emojis behind the card are drawn by the backdrop; here: the card only.
        // As big as fits: width, a cap, and the height of the space it has (small phones).
        val cw = min(min(w * 0.82f, a.dpf(320f)), (h - a.dpf(28f)) / 1.17f)
        val pad = cw * 0.08f
        val side = cw - pad * 2
        val chH = pad + side + cw * 0.2f + pad * 0.6f
        cardBox.set((w - cw) / 2f, (h - chH) / 2f, (w + cw) / 2f, (h + chH) / 2f)
        shadow.color = 0x33000000
        c.drawRoundRect(cardBox.left, cardBox.top + a.dpf(6f), cardBox.right, cardBox.bottom + a.dpf(10f), cw * 0.09f, cw * 0.09f, shadow)
        c.drawRoundRect(cardBox, cw * 0.09f, cw * 0.09f, card)
        qrBox.set(cardBox.left + pad, cardBox.top + pad, cardBox.right - pad, cardBox.top + pad + side)
        ink.shader = LinearGradient(qrBox.left, qrBox.top, qrBox.right, qrBox.bottom, theme.ink, theme.ink2, Shader.TileMode.CLAMP)
        QrDraw.modules(c, qr, qrBox, ink, reveal)
        QrDraw.logo(c, qr, qrBox, photo, ch.title, Color.WHITE, logoIn)
        name.textSize = cw * 0.072f
        name.shader = LinearGradient(cardBox.left, 0f, cardBox.right, 0f, theme.ink, theme.ink2, Shader.TileMode.CLAMP)
        val label = TextUtils.ellipsize(QrSheet.label(ch), name, cw - pad * 2, TextUtils.TruncateAt.END).toString()
        c.drawText(label, cardBox.centerX(), qrBox.bottom + cw * 0.11f, name)
        small.textSize = cw * 0.042f
        c.drawText("Passkal", cardBox.centerX(), qrBox.bottom + cw * 0.165f, small)
    }
}

/** The colour background with the drifting emojis (behind the card). */
class QrBackdrop(private val a: V3Activity) : View(a) {
    private var t0 = System.nanoTime()
    var theme: QrTheme = QrThemes.list[0]
        set(v) { field = v; invalidate() }
    var emojis: List<String> = emptyList()
        set(v) { field = v; invalidate() }

    init {
        PkClock.watch(this)
    }

    override fun onDraw(c: Canvas) {
        val t = (System.nanoTime() - t0) / 1e9f
        QrDraw.backdrop(c, a, width.toFloat(), height.toFloat(), theme, emojis, t, a.dpf(24f), true)
    }
}

/* ======================================================================================
 * The QR sheet: card + colours + emojis + save / share
 * ====================================================================================== */

class QrSheet(private val a: V3Activity, private val ch: Channel) : MgSheet(a, 0.94f) {
    companion object {
        fun label(ch: Channel): String = if (ch.isPublic && ch.username.isNotEmpty()) "@" + ch.username else ch.title
    }

    private val link = PublicLink.web(ch)
    private var themeIx = QrPrefs.theme(a, ch.id)
    private val emojis = QrPrefs.emojis(a, ch.id)
    private val backdrop = QrBackdrop(a)
    private val cardView = QrCardView(a, ch, link)
    private val swatches = ArrayList<View>()
    private val chips = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
    private val toast = a.text("", Ty.labelLarge, Color.WHITE, 1)
    private val main = Handler(Looper.getMainLooper())

    init {
        val rr = a.dpf(28f)
        panel.clipToOutline = true
        val col = a.column()
        // Top: the card over its background.
        val stage = FrameLayout(a)
        stage.addView(backdrop, flp(MATCH, MATCH))
        stage.addView(cardView, flp(MATCH, MATCH))
        toast.apply {
            gravity = Gravity.CENTER
            setPadding(a.dp(16), a.dp(10), a.dp(18), a.dp(10))
            background = rounded(0xE618191B.toInt(), a.dpf(22f))
            visibility = View.GONE
            compoundDrawablePadding = a.dp(8)
        }
        stage.addView(toast, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = a.dp(16) })
        val close = a.iconButton(R.drawable.ic_close, Color.WHITE, Txt.close) { close() }
        close.background = oval(0x33000000)
        stage.addView(close, flp(a.dp(44), a.dp(44), Gravity.TOP or Gravity.END).apply { setMargins(0, a.dp(4), a.dp(12), 0) })
        col.addView(stage, lp(MATCH, 0, 1f))
        // Bottom: colours, emojis, save / share.
        val controls = a.column().apply {
            setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14))
            setBackgroundColor(s.surfaceContainerLow)
        }
        controls.addView(a.text(Tx6.qrColors, Ty.labelLarge, s.onSurfaceVariant, 1))
        val sw = a.row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, a.dp(8), 0, a.dp(4)) }
        QrThemes.list.forEachIndexed { i, th ->
            val v = View(a).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(th.a, th.b)).apply { shape = GradientDrawable.OVAL }
                isClickable = true
                setOnClickListener { pickTheme(i) }
            }
            swatches.add(v)
            sw.addView(v, lp(a.dp(34), a.dp(34)).apply { marginEnd = a.dp(10) })
        }
        controls.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(sw) }, lp(MATCH, WRAP))
        controls.addView(a.text(Tx6.qrEmojis, Ty.labelLarge, s.onSurfaceVariant, 1), lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
        controls.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, lp(MATCH, WRAP).apply { topMargin = a.dp(6) })
        val buttons = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        val save = PrimaryButton(a, s, Tx6.qrSave) { saveImage() }
        buttons.addView(save, lp(0, a.dp(48), 1f))
        buttons.addView(a.tonalButton(Tx6.qrShare, R.drawable.ic_link, s, 48) { shareLink() }, lp(0, a.dp(48), 1f).apply { marginStart = a.dp(10) })
        controls.addView(buttons, lp(MATCH, WRAP).apply { topMargin = a.dp(14) })
        col.addView(controls, lp(MATCH, WRAP))
        content.addView(col, flp(MATCH, MATCH))
        panel.background = rounded(s.surfaceContainerLow, rr, rr, 0f, 0f)
        applyTheme(false)
        drawChips()
        onClosed = { main.removeCallbacksAndMessages(null) }
    }

    override fun show() {
        super.show()
        cardView.post { cardView.enter() }
    }

    private fun applyTheme(spin: Boolean) {
        val th = QrThemes.list[themeIx]
        backdrop.theme = th
        cardView.theme = th
        backdrop.emojis = emojis.toList()
        swatches.forEachIndexed { i, v ->
            val on = i == themeIx
            val t2 = QrThemes.list[i]
            v.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(t2.a, t2.b)).apply {
                shape = GradientDrawable.OVAL
                if (on) setStroke(a.dp(3), s.onSurface)
            }
            v.animate().scaleX(if (on) 1.12f else 1f).scaleY(if (on) 1.12f else 1f).setDuration(160).start()
        }
        if (spin) cardView.spin()
        QrPrefs.save(a, ch.id, themeIx, emojis)
    }

    private fun pickTheme(i: Int) {
        if (i == themeIx) return
        themeIx = i
        applyTheme(true)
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
                    emojis.removeAt(i)
                    QrPrefs.save(a, ch.id, themeIx, emojis)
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
            if (emojis.size >= QrPrefs.MAX_EMOJI) {
                showToast(String.format(java.util.Locale.US, Tx6.qrEmojiMax, QrPrefs.MAX_EMOJI), false)
                return@EmojiPanel sheet.close()
            }
            emojis.add(e)
            QrPrefs.save(a, ch.id, themeIx, emojis)
            backdrop.emojis = emojis.toList()
            drawChips()
            if (emojis.size >= QrPrefs.MAX_EMOJI) sheet.close()
        }, onDelete = {
            if (emojis.isNotEmpty()) {
                emojis.removeAt(emojis.size - 1)
                QrPrefs.save(a, ch.id, themeIx, emojis)
                backdrop.emojis = emojis.toList()
                drawChips()
            }
        })
        sheet.content.addView(panelView, flp(MATCH, MATCH))
        sheet.show()
        panelView.post { panelView.refresh() }
    }

    private fun shareLink() {
        try {
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ch.title + "\n" + link)
            LockGate.expectExternal()
            a.startActivity(Intent.createChooser(i, ch.title))
        } catch (e: Throwable) {
            Watch.caught(e, "v18_Qr.kt:share")
        }
    }

    /** The whole card as a tall picture (1080 × 1920) in the gallery. */
    private fun saveImage() {
        val th = QrThemes.list[themeIx]
        val list = emojis.toList()
        val photoPath = ch.photoPath
        Thread {
            var path: String? = null
            try {
                path = QrImage.render(a, ch, link, th, list, photoPath)
            } catch (e: Throwable) {
                Watch.caught(e, "v18_Qr.kt:render")
            }
            main.post {
                if (path == null) return@post showToast(Txt.saveFailed, false)
                Gallery.save(a, PhotoSource.file(path)) { ok -> showToast(if (ok) Tx6.qrSaved else Txt.saveFailed, ok) }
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
    fun render(ctx: Context, ch: Channel, link: String, th: QrTheme, emojis: List<String>, photoPath: String?): String {
        val w = 1080
        val h = 1920
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        QrDraw.backdrop(c, ctx, w.toFloat(), h.toFloat(), th, emojis, 0f, 58f, false)
        val qr = QrCode.encode(link, QrCode.H)
        val cw = 760f
        val pad = cw * 0.08f
        val side = cw - pad * 2
        val chH = pad + side + cw * 0.2f + pad * 0.6f
        val top = (h - chH) / 2f - 60f
        val card = RectF((w - cw) / 2f, top, (w + cw) / 2f, top + chH)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0x33000000
        c.drawRoundRect(card.left, card.top + 16f, card.right, card.bottom + 26f, cw * 0.09f, cw * 0.09f, p)
        p.color = Color.WHITE
        c.drawRoundRect(card, cw * 0.09f, cw * 0.09f, p)
        val box = RectF(card.left + pad, card.top + pad, card.right - pad, card.top + pad + side)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        ink.shader = LinearGradient(box.left, box.top, box.right, box.bottom, th.ink, th.ink2, Shader.TileMode.CLAMP)
        QrDraw.modules(c, qr, box, ink, 1f)
        val photo = photoPath?.let { Images.load(it, 300) }
        QrDraw.logo(c, qr, box, photo, ch.title, Color.WHITE, 1f)
        val name = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Ty.face(700)
            textSize = cw * 0.072f
            shader = LinearGradient(card.left, 0f, card.right, 0f, th.ink, th.ink2, Shader.TileMode.CLAMP)
        }
        val label = TextUtils.ellipsize(QrSheet.label(ch), name, cw - pad * 2, TextUtils.TruncateAt.END).toString()
        c.drawText(label, card.centerX(), box.bottom + cw * 0.11f, name)
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = 0xFF8A8F98.toInt(); textSize = cw * 0.042f }
        c.drawText("Passkal", card.centerX(), box.bottom + cw * 0.165f, small)
        // Under the card: what to do with it, and the website.
        val line = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER; color = Color.WHITE; textSize = 40f; typeface = Ty.face(600)
            setShadowLayer(8f, 0f, 2f, 0x55000000)
        }
        c.drawText(Tx6.qrScanLine, w / 2f, card.bottom + 110f, line)
        line.textSize = 30f
        line.typeface = Typeface.DEFAULT
        line.alpha = 220
        c.drawText(link.removePrefix("https://"), w / 2f, card.bottom + 160f, line)
        val dir = File(ctx.cacheDir, "qr").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "passkal_qr_${ch.id}_${System.currentTimeMillis()}.jpg")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bmp.recycle()
        return f.absolutePath
    }
}
