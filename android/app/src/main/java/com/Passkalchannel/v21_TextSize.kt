// v21: text size and font (for weak eyes and taste). The fonts ship in assets/fonts (SIL Open Font License,
// from the official Google Fonts repository). Every TextView styled through style() follows the choice.
package com.Passkalchannel

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.roundToInt

object TextPrefs {
    class Font(val id: String, val name: String, val regular: String, val medium: String?, val bold: String?, val variable: Boolean = false)

    val fonts = listOf(
        // The default (v34): Noto Sans Arabic, the modern Arabic face of Android itself (what Telegram
        // shows on most phones), shipped so it looks the same on every phone. Google Fonts, v2.012, OFL.
        Font("notosans", "Noto Sans Arabic", "NotoSansArabic-VF.ttf", null, null, variable = true),
        Font("tajawal", "Tajawal", "Tajawal-Regular.ttf", "Tajawal-Medium.ttf", "Tajawal-Bold.ttf"),
        Font("almarai", "Almarai", "Almarai-Regular.ttf", null, "Almarai-Bold.ttf"),
        Font("plex", "IBM Plex Sans Arabic", "IBMPlexSansArabic-Regular.ttf", "IBMPlexSansArabic-Medium.ttf", "IBMPlexSansArabic-Bold.ttf"),
        Font("naskh", "Noto Naskh Arabic", "NotoNaskhArabic-VF.ttf", null, null, variable = true),
    )
    const val DEFAULT = "notosans"
    const val MIN = 0.85f
    const val MAX = 1.45f

    @Volatile var scale = 1f
        private set
    @Volatile var font = DEFAULT
        private set
    @Volatile var version = 0
        private set
    private var app: Context? = null
    private val faces = HashMap<String, Typeface>()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("passkal_v21_text", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (app != null) return
        app = ctx.applicationContext
        val p = prefs(ctx)
        scale = p.getFloat("scale", 1f).coerceIn(MIN, MAX)
        font = p.getString("font", DEFAULT)?.takeIf { f -> f == "system" || fonts.any { it.id == f } } ?: DEFAULT
    }

    fun save(ctx: Context, newScale: Float, newFont: String) {
        scale = newScale.coerceIn(MIN, MAX)
        font = newFont
        version++
        prefs(ctx).edit().putFloat("scale", scale).putString("font", font).apply()
    }

    /** The chosen font at this weight, or null for the phone's own font. */
    fun face(weight: Int, fontId: String = font): Typeface? {
        if (fontId == "system") return null
        val f = fonts.firstOrNull { it.id == fontId } ?: return null
        val ctx = app ?: return null
        val key = "$fontId@$weight"
        synchronized(faces) {
            faces[key]?.let { return it }
            val t = try {
                if (f.variable && Build.VERSION.SDK_INT >= 26) {
                    Typeface.Builder(ctx.assets, "fonts/" + f.regular).setFontVariationSettings("'wght' " + weight.coerceIn(400, 700)).build()
                } else if (f.variable) {
                    // Android 6–7: one weight in the file; bold is drawn bolder by the phone.
                    val base = Typeface.createFromAsset(ctx.assets, "fonts/" + f.regular)
                    if (weight >= 600) Typeface.create(base, Typeface.BOLD) else base
                } else {
                    val file = when {
                        weight >= 600 -> f.bold ?: f.medium ?: f.regular
                        weight >= 500 -> f.medium ?: f.regular
                        else -> f.regular
                    }
                    Typeface.createFromAsset(ctx.assets, "fonts/$file")
                }
            } catch (e: Throwable) {
                Watch.caught(e, "v21_TextSize.kt:face")
                null
            } ?: return null
            faces[key] = t
            return t
        }
    }
}

/** A small picture for the preview (sky, sun, hills): drawn, so no image file is needed. */
class PreviewPicture(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.shader = LinearGradient(0f, 0f, 0f, h, 0xFF6EC6FF.toInt(), 0xFFFFE0B2.toInt(), Shader.TileMode.CLAMP)
        r.set(0f, 0f, w, h)
        c.drawRect(r, p)
        p.shader = null
        p.color = 0xFFFFD54F.toInt()
        c.drawCircle(w * 0.75f, h * 0.32f, h * 0.13f, p)
        p.color = 0xFF66BB6A.toInt()
        path.reset()
        path.moveTo(0f, h * 0.72f)
        path.quadTo(w * 0.25f, h * 0.45f, w * 0.5f, h * 0.7f)
        path.quadTo(w * 0.75f, h * 0.9f, w, h * 0.62f)
        path.lineTo(w, h)
        path.lineTo(0f, h)
        path.close()
        c.drawPath(path, p)
        p.color = 0xFF388E3C.toInt()
        path.reset()
        path.moveTo(0f, h * 0.86f)
        path.quadTo(w * 0.4f, h * 0.7f, w, h * 0.88f)
        path.lineTo(w, h)
        path.lineTo(0f, h)
        path.close()
        c.drawPath(path, p)
    }
}

class V21TextSizeActivity : V3Activity() {
    private var pickScale = 1f
    private var pickFont = "system"
    private lateinit var preview: LinearLayout
    private lateinit var msg: TextView
    private lateinit var who: TextView
    private lateinit var time: TextView
    private lateinit var sub: TextView
    private lateinit var pct: TextView
    private val fontRows = ArrayList<Pair<String, RadioDot>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pickScale = TextPrefs.scale
        pickFont = TextPrefs.font
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(Tx6.textRow, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        root.addView(bar)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(dp(16), dp(8), dp(16), dp(24)) }

        // Preview: a channel message with a picture and "مرحبا" / "Hello" (follows the app language).
        val stage = FrameLayout(this).apply {
            background = rounded(s.surfaceContainerLow, dpf(24f))
            setPadding(dp(14), dp(16), dp(14), dp(16))
        }
        preview = column().apply {
            background = rounded(s.surfaceContainerHighest, dpf(18f))
            setPadding(dp(6), dp(6), dp(6), dp(8))
        }
        val pic = PreviewPicture(this).apply {
            background = rounded(Color.WHITE, dpf(14f))
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        who = TextView(this)
        msg = TextView(this)
        sub = TextView(this)
        time = TextView(this)
        preview.addView(who, lp(WRAP, WRAP).apply { setMargins(dp(8), dp(2), dp(8), dp(6)) })
        preview.addView(pic, lp(MATCH, dp(150)))
        preview.addView(msg, lp(MATCH, WRAP).apply { setMargins(dp(8), dp(8), dp(8), 0) })
        preview.addView(sub, lp(MATCH, WRAP).apply { setMargins(dp(8), dp(2), dp(8), 0) })
        preview.addView(time, lp(WRAP, WRAP).apply { gravity = Gravity.END; setMargins(dp(8), dp(4), dp(8), 0) })
        stage.addView(preview, FrameLayout.LayoutParams(dp(270), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        col.addView(stage, lp(MATCH, WRAP))

        // Size: a slider between a small and a big "A".
        col.addView(sectionHeader(Tx6.textSize, s), lp(MATCH, WRAP))
        val sizeCard = card(s)
        val sizeRow = row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10)) }
        sizeRow.addView(text("A", Ty.labelMedium, s.onSurfaceVariant, 1))
        val seek = SeekBar(this).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(s.primary)
            thumbTintList = android.content.res.ColorStateList.valueOf(s.primary)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(s.onSurfaceVariant)
            progress = (((pickScale - TextPrefs.MIN) / (TextPrefs.MAX - TextPrefs.MIN)) * 100).roundToInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar?, p: Int, user: Boolean) {
                    if (!user) return
                    pickScale = TextPrefs.MIN + (TextPrefs.MAX - TextPrefs.MIN) * p / 100f
                    drawPreview()
                }
                override fun onStartTrackingTouch(b: SeekBar?) {}
                override fun onStopTrackingTouch(b: SeekBar?) { apply() }
            })
        }
        sizeRow.addView(seek, lp(0, WRAP, 1f).apply { marginStart = dp(8); marginEnd = dp(8) })
        sizeRow.addView(text("A", Ty.titleLarge, s.onSurfaceVariant, 1))
        sizeCard.addView(sizeRow)
        pct = text("", Ty.labelLarge, s.primary, 1).apply { gravity = Gravity.CENTER }
        sizeCard.addView(pct, lp(MATCH, WRAP).apply { bottomMargin = dp(10) })
        col.addView(sizeCard, lp(MATCH, WRAP))

        // Font: each name written in its own font.
        col.addView(sectionHeader(Tx6.textFont, s), lp(MATCH, WRAP))
        val fontCard = card(s)
        val ids = listOf("system") + TextPrefs.fonts.map { it.id }
        ids.forEachIndexed { i, id ->
            if (i > 0) fontCard.addView(cardDivider(s))
            val r = row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = ripple(s.onSurface, null, null)
                isClickable = true
            }
            val dot = RadioDot(this, s)
            r.addView(dot, lp(dp(22), dp(22)))
            val name = if (id == "system") Tx6.textFontSystem else TextPrefs.fonts.first { it.id == id }.name
            val texts = column()
            texts.addView(text(name, Ty.titleMedium, s.onSurface, 1).apply { TextPrefs.face(500, id)?.let { typeface = it } })
            texts.addView(text("أبجد هوز · Aa Bb 123", Ty.bodyMedium, s.onSurfaceVariant, 1).apply { TextPrefs.face(400, id)?.let { typeface = it } })
            r.addView(texts, lp(0, WRAP, 1f).apply { marginStart = dp(14) })
            r.setOnClickListener {
                pickFont = id
                drawFonts()
                drawPreview()
                apply()
            }
            fontRows.add(id to dot)
            fontCard.addView(r)
        }
        col.addView(fontCard, lp(MATCH, WRAP))
        col.addView(textButton(Tx6.textReset, s) {
            pickScale = 1f
            pickFont = TextPrefs.DEFAULT
            seek.progress = (((1f - TextPrefs.MIN) / (TextPrefs.MAX - TextPrefs.MIN)) * 100).roundToInt()
            drawFonts()
            drawPreview()
            apply()
        }, lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(12) })
        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        setScreen(root)
        drawFonts()
        drawPreview()
    }

    private fun drawFonts() {
        fontRows.forEach { (id, dot) -> dot.set(id == pickFont, true) }
    }

    private fun sized(tv: TextView, t: MgType, color: Int, weight: Int = t.weight) {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.size * pickScale)
        tv.typeface = TextPrefs.face(weight, pickFont) ?: Ty.systemFace(weight)
        tv.setTextColor(color)
        tv.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    }

    private fun drawPreview() {
        who.text = "Passkal"
        sized(who, Ty.titleSmall, s.primary, 600)
        msg.text = Tx6.textPreviewMsg
        sized(msg, Ty.bodyLarge, s.onSurface)
        sub.text = Tx6.textPreviewSub
        sized(sub, Ty.bodyMedium, s.onSurfaceVariant)
        time.text = "12:30"
        sized(time, Ty.labelSmall, s.onSurfaceVariant)
        pct.text = (pickScale * 100).roundToInt().toString() + "%"
    }

    private fun apply() {
        if (pickScale == TextPrefs.scale && pickFont == TextPrefs.font) return
        TextPrefs.save(this, pickScale, pickFont)
        textSeen = TextPrefs.version
    }
}
