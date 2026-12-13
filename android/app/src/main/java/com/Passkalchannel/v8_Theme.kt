// v8 Theme: our colour themes (or the system's), and the chat background. v35: everything is still (no moving
// backgrounds): the default pattern, three Passkal wallpapers (love, tech, education) that follow light / dark by
// themselves, or your own picture (cropped, then dim, light or blurred). The choice is kept on this phone only.
package com.Passkalchannel

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.graphics.ColorUtils
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/* ---------------- what's chosen ---------------- */

object Wallpapers {
    /** v35: the three Passkal wallpapers; each has a dark and a light version (the theme picks). */
    val names = listOf("love", "tech", "edu")

    fun valid(kind: String) = kind.startsWith("wp:") && kind.substring(3) in names

    fun load(ctx: Context, name: String, dark: Boolean, w: Int, h: Int): Bitmap? {
        if (name !in names) return null
        val v = if (dark) "dark" else "light"
        val file = if (w in 1..480 && h in 1..860) "wallpapers/${name}_${v}_t.webp" else "wallpapers/${name}_$v.webp"
        return try {
            ctx.assets.open(file).use { BitmapFactory.decodeStream(it) }
        } catch (e: Throwable) {
            Watch.caught(e, "v8_Theme.kt:wall")
            null
        }
    }
}

object ThemeStore {
    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("passkal_theme", Context.MODE_PRIVATE)

    /**
     * v35: two looks only: "dark" or "light" ("system" until one is chosen). The older colour themes become the
     * dark or the light look they were closest to.
     */
    fun colors(ctx: Context): String = when (val v = p(ctx).getString("colors", "system") ?: "system") {
        "dark", "light", "system" -> v
        in Themes.lightIds -> "light"
        else -> "dark"
    }

    /** "default" | "image" | "wp:<name>". (Older moving backgrounds and wallpapers fall back to the default.) */
    fun background(ctx: Context): String {
        val v = p(ctx).getString("bg", "default") ?: "default"
        return if (v == "image" || Wallpapers.valid(v)) v else "default"
    }

    fun imagePath(ctx: Context): String? = p(ctx).getString("bg_image", null)?.takeIf { File(it).exists() }

    fun setColors(ctx: Context, id: String) {
        p(ctx).edit().putString("colors", id).apply()
        cached = null
    }

    fun setBackground(ctx: Context, kind: String, image: String? = null) {
        val e = p(ctx).edit().putString("bg", kind)
        if (image != null) e.putString("bg_image", image)
        e.apply()
    }

    private var cached: Pair<String, Mg>? = null

    /** The chosen colours, or null = follow the system (Mg.of does the rest). */
    fun palette(ctx: Context): Mg? {
        val id = colors(ctx)
        if (id == "system") return null
        cached?.let { if (it.first == id) return it.second }
        val m = Mg.static(id == "dark")
        cached = Pair(id, m)
        return m
    }
}

/** Five dark themes of our own: one surface colour + one accent each; the rest is derived. */
object Themes {
    val ids = listOf("onyx", "nebula", "ember", "forest", "ocean", "midnight", "rose", "sunset", "aurora", "royal", "grape", "snow", "sand", "mint", "sky")
    private val light = setOf("snow", "sand", "mint", "sky")
    val lightIds: Set<String> get() = light

    fun name(id: String): String = when (id) {
        "onyx" -> Tx6.th_onyx
        "nebula" -> Tx6.th_nebula
        "ember" -> Tx6.th_ember
        "forest" -> Tx6.th_forest
        "ocean" -> Tx6.th_ocean
        "midnight" -> Tx6.th_midnight
        "rose" -> Tx6.th_rose
        "sunset" -> Tx6.th_sunset
        "aurora" -> Tx6.th_aurora
        "royal" -> Tx6.th_royal
        "grape" -> Tx6.th_grape
        "snow" -> Tx6.th_snow
        "sand" -> Tx6.th_sand
        "mint" -> Tx6.th_mint
        "sky" -> Tx6.th_sky
        else -> Tx6.themeSystem
    }

    private fun seed(id: String): Pair<Int, Int>? = when (id) {
        "onyx" -> Pair(0xFF050607.toInt(), 0xFF4FD1C5.toInt())
        "nebula" -> Pair(0xFF120F1F.toInt(), 0xFFB69CFF.toInt())
        "ember" -> Pair(0xFF16110F.toInt(), 0xFFFFB077.toInt())
        "forest" -> Pair(0xFF0E1512.toInt(), 0xFF79DBA4.toInt())
        "ocean" -> Pair(0xFF0B1220.toInt(), 0xFF7CC0FF.toInt())
        "midnight" -> Pair(0xFF000000.toInt(), 0xFF8AB4FF.toInt())
        "rose" -> Pair(0xFF1A0E14.toInt(), 0xFFFF8FB8.toInt())
        "sunset" -> Pair(0xFF1B0F12.toInt(), 0xFFFF9466.toInt())
        "aurora" -> Pair(0xFF07151A.toInt(), 0xFF5FF0C8.toInt())
        "royal" -> Pair(0xFF0C1022.toInt(), 0xFFF2C14E.toInt())
        "grape" -> Pair(0xFF170C22.toInt(), 0xFFD58CFF.toInt())
        "snow" -> Pair(0xFFF7F8FB.toInt(), 0xFF2F6FED.toInt())
        "sand" -> Pair(0xFFFBF5EC.toInt(), 0xFFB5652B.toInt())
        "mint" -> Pair(0xFFF2FBF6.toInt(), 0xFF138A5E.toInt())
        "sky" -> Pair(0xFFF1F7FF.toInt(), 0xFF0B7FD4.toInt())
        else -> null
    }

    private fun buildLight(surface: Int, accent: Int): Mg {
        val white = Color.WHITE
        val black = Color.BLACK
        val tint = { t: Float -> mix(mix(surface, accent, t * 0.35f), black, t * 0.25f) }
        val onSurface = mix(surface, black, 0.88f)
        return Mg(
            dark = false,
            primary = accent, onPrimary = white,
            primaryContainer = mix(surface, accent, 0.18f), onPrimaryContainer = mix(accent, black, 0.55f),
            secondary = mix(accent, onSurface, 0.45f),
            secondaryContainer = mix(surface, accent, 0.12f), onSecondaryContainer = mix(onSurface, accent, 0.2f),
            tertiary = hueShift(accent, 50f),
            error = 0xFFBA1A1A.toInt(), errorContainer = 0xFFFFDAD6.toInt(), onErrorContainer = 0xFF410002.toInt(),
            surface = surface, onSurface = onSurface, onSurfaceVariant = mix(surface, black, 0.62f),
            outline = mix(surface, black, 0.45f), outlineVariant = mix(surface, black, 0.16f), surfaceVariant = tint(0.12f),
            surfaceContainerLowest = white, surfaceContainerLow = tint(0.03f),
            surfaceContainer = tint(0.06f), surfaceContainerHigh = tint(0.1f), surfaceContainerHighest = tint(0.14f),
            inverseSurface = mix(surface, black, 0.85f), inverseOnSurface = surface,
            accent = accent, onAccent = white,
        )
    }

    private fun mix(a: Int, b: Int, t: Float) = blend8(a, b, t)

    private fun hueShift(c: Int, deg: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        hsv[0] = (hsv[0] + deg + 360f) % 360f
        return Color.HSVToColor(hsv)
    }

    fun build(id: String): Mg? {
        val (surface, accent) = seed(id) ?: return null
        if (id in light) return buildLight(surface, accent)
        val white = Color.WHITE
        val black = Color.BLACK
        val tint = { t: Float -> mix(mix(surface, white, t), accent, 0.035f) }
        val onSurface = mix(surface, white, 0.9f)
        return Mg(
            dark = true,
            primary = accent, onPrimary = mix(accent, black, 0.78f),
            primaryContainer = mix(surface, accent, 0.32f), onPrimaryContainer = mix(accent, white, 0.78f),
            secondary = mix(accent, onSurface, 0.55f),
            secondaryContainer = mix(surface, accent, 0.16f), onSecondaryContainer = mix(onSurface, accent, 0.12f),
            tertiary = hueShift(accent, 50f),
            error = 0xFFFFB4AB.toInt(), errorContainer = 0xFF93000A.toInt(), onErrorContainer = 0xFFFFDAD6.toInt(),
            surface = surface, onSurface = onSurface, onSurfaceVariant = mix(surface, white, 0.7f),
            outline = mix(surface, white, 0.46f), outlineVariant = mix(surface, white, 0.2f), surfaceVariant = tint(0.1f),
            surfaceContainerLowest = mix(surface, black, 0.4f), surfaceContainerLow = tint(0.03f),
            surfaceContainer = tint(0.055f), surfaceContainerHigh = tint(0.09f), surfaceContainerHighest = tint(0.13f),
            inverseSurface = onSurface, inverseOnSurface = mix(surface, white, 0.12f),
            accent = accent, onAccent = mix(accent, black, 0.78f),
        )
    }
}

/* ---------------- chat backgrounds (still) ---------------- */

/** The chat background: a Passkal wallpaper (dark or light, by the theme) or your own picture. Nothing moves. */
class BackdropView(ctx: Context, private val s: Mg, private val kind: String, private val imagePath: String?) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var bmp: Bitmap? = null

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        bmp = null
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val wall = kind.startsWith("wp:")
        val b = bmp ?: (if (wall) Wallpapers.load(context, kind.substring(3), s.dark, w.toInt(), h.toInt()) else imagePath?.let { load(it, w.toInt(), h.toInt()) }).also { bmp = it }
        if (b == null) {
            c.drawColor(s.surface)
            return
        }
        // Fill the screen (centre crop). Your picture already has its own dim / light / blur baked in.
        val scale = max(w / b.width, h / b.height)
        val sw = w / scale
        val sh = h / scale
        val left = ((b.width - sw) / 2f).toInt()
        val top = ((b.height - sh) / 2f).toInt()
        c.drawBitmap(b, Rect(left, top, left + sw.toInt(), top + sh.toInt()), RectF(0f, 0f, w, h), paint)
    }

    private fun load(path: String, w: Int, h: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (e: Throwable) {
        Watch.caught(e, "v8_Theme.kt:load")
        null
    }
}

object ChatBackdrop {
    /** The chosen background for the chat, or null = the default pattern. */
    fun view(ctx: Context, s: Mg): View? {
        val kind = ThemeStore.background(ctx)
        if (kind == "default") return null
        if (kind == "image" && ThemeStore.imagePath(ctx) == null) return null
        if (kind.startsWith("wp:") && !Wallpapers.valid(kind)) return null
        return BackdropView(ctx, s, kind, ThemeStore.imagePath(ctx))
    }
}

/* ---------------- the Theme screen ---------------- */

class V8ThemeActivity : V3Activity() {
    private lateinit var preview: FrameLayout
    private val colorTiles = ArrayList<Pair<String, View>>()
    private val bgTiles = ArrayList<Pair<String, View>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreen(build())
    }

    private fun build(): View {
        colorTiles.clear()
        bgTiles.clear()
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(Tx6.theme, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        root.addView(bar)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(0, dp(4), 0, dp(32)) }

        // Live preview: the background + two messages, in the current colours.
        preview = FrameLayout(this).apply {
            background = rounded(s.surfaceContainer, dpf(24f))
            clipToOutline = true
        }
        col.addView(preview, lp(MATCH, dp(190)).apply { setMargins(dp(16), dp(8), dp(16), dp(8)) })
        refreshPreview()

        // v35: two looks only: dark and light.
        col.addView(sectionHeader(Tx35.modeTitle, s), lp(MATCH, WRAP))
        val strip = row().apply { setPadding(dp(12), 0, dp(12), 0) }
        listOf("dark", "light").forEach { id ->
            val tile = colorTile(id)
            colorTiles.add(id to tile)
            strip.addView(tile, lp(0, dp(170), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
        col.addView(strip, lp(MATCH, WRAP))

        // v35: one place for backgrounds: default, the three Passkal wallpapers, your picture.
        col.addView(sectionHeader(Tx6.chatBg, s), lp(MATCH, WRAP))
        val grid = column().apply { setPadding(dp(12), 0, dp(12), 0) }
        (listOf("default") + Wallpapers.names.map { "wp:$it" } + "gallery").chunked(3).forEach { rowKinds ->
            val r = row()
            rowKinds.forEach { k ->
                val tile = bgTile(k)
                bgTiles.add(k to tile)
                r.addView(tile, lp(0, dp(176), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            repeat(3 - rowKinds.size) { r.addView(View(this), lp(0, dp(176), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) }
            grid.addView(r, lp(MATCH, WRAP))
        }
        col.addView(grid, lp(MATCH, WRAP))
        col.addView(text(Tx35.bgPrivate, Ty.bodySmall, s.onSurfaceVariant), lp(MATCH, WRAP).apply { setMargins(dp(20), dp(8), dp(20), 0) })
        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        markSelected(animate = false)
        return root
    }

    private fun refreshPreview() {
        preview.removeAllViews()
        preview.addView(ChatBackdrop.view(this, s) ?: WallpaperView(this, s), flp(MATCH, MATCH))
        val msgs = column().apply {
            gravity = Gravity.BOTTOM
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        listOf(Tx6.th_preview1, Tx6.th_preview2).forEachIndexed { i, t ->
            val b = text(t, Ty.bodyMedium, s.onSurface).apply {
                background = rounded(s.surfaceContainerHigh, dpf(16f))
                setPadding(dp(12), dp(8), dp(12), dp(8))
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            }
            msgs.addView(b, lp(WRAP, WRAP).apply { topMargin = if (i > 0) dp(6) else 0 })
        }
        preview.addView(msgs, flp(MATCH, MATCH))
    }

    /** One colour theme: its own surface, two messages and the accent, the name under it. */
    private fun colorTile(id: String): View {
        val m = Mg.static(id == "dark")
        val box = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val card = FrameLayout(this).apply {
            background = rounded(m.surface, dpf(18f))
            clipToOutline = true
        }
        val inner = column().apply { setPadding(dp(12), dp(14), dp(12), dp(12)) }
        inner.addView(View(this).apply { background = rounded(m.surfaceContainerHigh, dpf(8f)) }, lp(dp(84), dp(16)))
        inner.addView(View(this).apply { background = rounded(m.primaryContainer, dpf(8f)) }, lp(dp(64), dp(16)).apply {
            topMargin = dp(6)
            gravity = Gravity.END
        })
        inner.addView(View(this).apply { background = rounded(m.surfaceContainerHigh, dpf(8f)) }, lp(dp(96), dp(16)).apply { topMargin = dp(6) })
        inner.addView(View(this), lp(1, 0, 1f))
        inner.addView(View(this).apply { background = oval(m.primary) }, lp(dp(16), dp(16)).apply { gravity = Gravity.END })
        card.addView(inner, flp(MATCH, MATCH))
        box.addView(card, lp(MATCH, dp(130)))
        box.addView(text(if (id == "dark") Tx35.modeDark else Tx35.modeLight, Ty.labelLarge, s.onSurface, 1).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = dp(8) })
        box.isClickable = true
        box.background = rippleRound(s.onSurface, dpf(18f))
        box.setOnClickListener { pickColors(id) }
        return box
    }

    /** One background tile (a still picture; the wallpapers show the version for the current theme). */
    private fun bgTile(kind: String): View {
        val box = FrameLayout(this).apply {
            background = rounded(s.surfaceContainerHigh, dpf(18f))
            clipToOutline = true
            isClickable = true
            foreground = rippleRound(s.onSurface, dpf(18f))
            setOnClickListener { pickBackground(kind) }
        }
        when {
            kind == "default" -> box.addView(WallpaperView(this, s), flp(MATCH, MATCH))
            kind == "gallery" -> {
                val img = ThemeStore.imagePath(this)
                if (img != null) box.addView(BackdropView(this, s, "image", img), flp(MATCH, MATCH))
                box.addView(FrameLayout(this).apply {
                    background = oval(alpha(Color.BLACK, 0.45f))
                    addView(SvgIcon(this@V8ThemeActivity, Icons35.IMAGE, Color.WHITE), flp(dp(24), dp(24), Gravity.CENTER))
                }, flp(dp(46), dp(46), Gravity.CENTER))
            }
            Wallpapers.valid(kind) -> box.addView(BackdropView(this, s, kind, null), flp(MATCH, MATCH))
        }
        val label = when (kind) {
            "default" -> Tx6.bgNone
            "gallery" -> Tx6.bgGallery
            "wp:love" -> Tx35.wpLove
            "wp:tech" -> Tx35.wpTech
            else -> Tx35.wpEdu
        }
        box.addView(text(label, Ty.labelMedium, Color.WHITE, 1).apply {
            background = rounded(0x66000000, dpf(10f))
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(8) })
        return box
    }

    /** Exactly one background has the ring: the one in use (fixes the ring staying on an old choice). */
    private fun markSelected(animate: Boolean) {
        val colors = ThemeStore.colors(this)
        val on = if (colors == "system") (if (s.dark) "dark" else "light") else colors
        colorTiles.forEach { (id, v) -> ring((v as LinearLayout).getChildAt(0), id == on, animate) }
        val bg = ThemeStore.background(this).let { if (it == "image") "gallery" else it }
        bgTiles.forEach { (k, v) -> ring(v, k == bg, animate) }
    }

    private fun ring(v: View, on: Boolean, animate: Boolean) {
        val f = v as? FrameLayout ?: return
        val olds = ArrayList<View>()
        for (i in 0 until f.childCount) if (f.getChildAt(i).tag == "ring") olds.add(f.getChildAt(i))
        if (!on) {
            olds.forEach { f.removeView(it) }
            return
        }
        if (olds.isNotEmpty()) return
        val r = View(this).apply {
            tag = "ring"
            background = stroke(dpf(18f), dp(3), s.primary)
        }
        f.addView(r, flp(MATCH, MATCH))
        val check = FrameLayout(this).apply {
            tag = "ring"
            background = oval(s.primary)
        }
        check.addView(SvgIcon(this, Icons35.CHECK, s.onPrimary), flp(dp(14), dp(14), Gravity.CENTER))
        f.addView(check, flp(dp(22), dp(22), Gravity.TOP or Gravity.END).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) })
        if (animate) {
            check.scaleX = 0f
            check.scaleY = 0f
            check.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(2.4f)).start()
        }
    }

    /* ---------- choosing ---------- */

    /** New colours: every screen is rebuilt in them (a soft fade), back on this page. The background stays. */
    private fun pickColors(id: String) {
        if (id == ThemeStore.colors(this)) return
        // v37: switching rebuilds every screen; one switch per 0.9 s at most (fast taps used to pile up restarts).
        if (!Once.ok("theme_switch", 900)) return
        ThemeStore.setColors(this, id)
        val home = Intent(this, V3HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivities(arrayOf(home, Intent(this, V3SettingsActivity::class.java), Intent(this, V8ThemeActivity::class.java)))
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    private fun pickBackground(kind: String) {
        when (kind) {
            "gallery" -> pickFromGallery()
            else -> {
                ThemeStore.setBackground(this, kind)
                refreshPreview()
                markSelected(animate = true)
            }
        }
    }

    private fun pickFromGallery() {
        LockGate.expectExternal()
        val i = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        launch(Intent.createChooser(i, Tx6.bgGallery)) { code, data ->
            val uri = data?.data
            if (code == RESULT_OK && uri != null) useImage(uri)
        }
    }

    /** v35: the picture opens in our cropper first, then you choose normal / dim / light / blur, then ✓. */
    private fun useImage(uri: Uri) {
        PhotoEditor3.open(this, uri, false, maxSide = 1600, startTab = 0) { out ->
            BgAdjustSheet(this, out) { saved ->
                ThemeStore.setBackground(this, "image", saved)
                setScreen(build())
            }.show()
        }
    }
}

/** v35: your picture as the chat background, with a live preview: normal, dim, light or blur (and how much). */
class BgAdjustSheet(
    private val a: V3Activity,
    private val path: String,
    private val forRoom: Boolean = false,
    private val done: (String) -> Unit,
) : MgSheet(a, 0.94f) {
    private var mode = "dim"
    private var amount = 35
    private var small: Bitmap? = null
    private val img = android.widget.ImageView(a).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP }
    private val chips = ArrayList<Pair<String, android.widget.TextView>>()
    private val seek = android.widget.SeekBar(a).apply { max = 100; progress = 35 }
    private var busy = false
    private var saved = false

    init {
        // Closed without ✓: the cropped copy is not needed.
        onClosed = { if (!saved) File(path).delete() }
        val col = a.column()
        val head = a.row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(16), 0, a.dp(12), a.dp(8)) }
        head.addView(a.text(if (forRoom) Tx35.roomBgTitle else Tx35.bgAdjust, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        head.addView(FrameLayout(a).apply {
            background = ripple(s.onPrimary, oval(s.primary), oval(Color.WHITE))
            isClickable = true
            contentDescription = Txt.save
            addView(SvgIcon(a, Icons35.CHECK, s.onPrimary), flp(a.dp(24), a.dp(24), Gravity.CENTER))
            setOnClickListener { save() }
        }, lp(a.dp(48), a.dp(48)))
        col.addView(head, lp(MATCH, WRAP))
        val stage = FrameLayout(a).apply {
            background = rounded(Color.BLACK, a.dpf(22f))
            clipToOutline = true
        }
        stage.addView(img, flp(MATCH, MATCH))
        val msgs = a.column().apply { gravity = Gravity.BOTTOM; setPadding(a.dp(14), a.dp(14), a.dp(14), a.dp(14)) }
        listOf(Tx6.th_preview1, Tx6.th_preview2).forEachIndexed { i, t ->
            msgs.addView(a.text(t, Ty.bodyMedium, s.onSurface).apply {
                background = rounded(s.surfaceContainerHigh, a.dpf(16f))
                setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8))
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            }, lp(WRAP, WRAP).apply { topMargin = if (i > 0) a.dp(6) else 0; gravity = if (i == 1) Gravity.END else Gravity.START })
        }
        if (!forRoom) stage.addView(msgs, flp(MATCH, MATCH))
        col.addView(stage, lp(MATCH, 0, 1f).apply { setMargins(a.dp(16), 0, a.dp(16), a.dp(12)) })
        val modes = a.row().apply { gravity = Gravity.CENTER }
        listOf("none" to Tx35.bgNormal, "dim" to Tx35.bgDim, "light" to Tx35.bgLight, "blur" to Tx35.bgBlur).forEach { (k, label) ->
            val c = a.text(label, Ty.labelLarge, s.onSurface, 1).apply {
                gravity = Gravity.CENTER
                setPadding(a.dp(14), a.dp(9), a.dp(14), a.dp(9))
                isClickable = true
                setOnClickListener { mode = k; paintChips(); render() }
            }
            chips.add(k to c)
            modes.addView(c, lp(0, WRAP, 1f).apply { marginStart = a.dp(4); marginEnd = a.dp(4) })
        }
        col.addView(modes, lp(MATCH, WRAP).apply { setMargins(a.dp(12), 0, a.dp(12), a.dp(6)) })
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: android.widget.SeekBar?, v: Int, user: Boolean) { if (user) { amount = v; render() } }
            override fun onStartTrackingTouch(b: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(b: android.widget.SeekBar?) {}
        })
        col.addView(seek, lp(MATCH, a.dp(44)).apply { setMargins(a.dp(16), 0, a.dp(16), a.dp(16)) })
        content.addView(col, flp(MATCH, MATCH))
        paintChips()
        Thread {
            val b = try {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, o)
                var sample = 1
                while (o.outWidth / (sample * 2) >= 540 && o.outHeight / (sample * 2) >= 540) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            } catch (e: Throwable) { null }
            a.runOnUiThread { small = b; render() }
        }.start()
    }

    private fun paintChips() {
        chips.forEach { (k, c) ->
            val on = k == mode
            c.background = rounded(if (on) s.primary else s.surfaceContainerHigh, a.dpf(18f))
            c.setTextColor(if (on) s.onPrimary else s.onSurface)
        }
        seek.visibility = if (mode == "none") View.INVISIBLE else View.VISIBLE
    }

    private fun render() {
        val b = small ?: return
        img.setImageBitmap(BgEffect.apply(b, mode, amount, preview = true))
    }

    private fun save() {
        if (busy) return
        busy = true
        a.note(Tx35.bgSaving)
        val app = a.applicationContext
        val m = mode
        val k = amount
        Thread {
            var kept: String? = null
            try {
                val full = BitmapFactory.decodeFile(path)
                if (full != null) {
                    val out = BgEffect.apply(full, m, k, preview = false)
                    // Your chat background stays on this phone (files); a room background is sent to the channel.
                    val dir = File(if (forRoom) app.cacheDir else app.filesDir, if (forRoom) "rbg" else "theme").apply { mkdirs() }
                    val dest = File(dir, "bg_${System.currentTimeMillis()}.jpg")
                    java.io.FileOutputStream(dest).use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    kept = dest.absolutePath
                    // Older background pictures go.
                    dir.listFiles()?.forEach { if (it.absolutePath != kept) it.delete() }
                }
            } catch (e: Throwable) {
                Watch.caught(e, "v8_Theme.kt:bgSave")
            }
            a.runOnUiThread {
                busy = false
                if (kept == null) return@runOnUiThread a.errorNote(Txt.saveFailed)
                saved = true
                File(path).delete()
                close()
                done(kept!!)
            }
        }.start()
    }
}

/** Dim (a dark veil), light (a white veil) or blur (a soft box blur at low size, then scaled back up). */
object BgEffect {
    fun apply(src: Bitmap, mode: String, amount: Int, preview: Boolean): Bitmap {
        val k = amount.coerceIn(0, 100) / 100f
        return when (mode) {
            "dim" -> veil(src, Color.BLACK, 0.12f + 0.6f * k)
            "light" -> veil(src, Color.WHITE, 0.1f + 0.55f * k)
            "blur" -> blur(src, k, preview)
            else -> src
        }
    }

    private fun veil(src: Bitmap, color: Int, a: Float): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(out).drawColor(ColorUtils.setAlphaComponent(color, (255 * a).toInt().coerceIn(0, 255)))
        return out
    }

    private fun blur(src: Bitmap, k: Float, preview: Boolean): Bitmap {
        val div = if (preview) 4 else 6
        val sw = (src.width / div).coerceAtLeast(8)
        val sh = (src.height / div).coerceAtLeast(8)
        val small = Bitmap.createScaledBitmap(src, sw, sh, true).copy(Bitmap.Config.ARGB_8888, true)
        val r = (1 + 7 * k).toInt()
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        repeat(3) { boxH(px, sw, sh, r); boxV(px, sw, sh, r) }
        small.setPixels(px, 0, sw, 0, 0, sw, sh)
        return Bitmap.createScaledBitmap(small, src.width, src.height, true)
    }

    private fun boxH(p: IntArray, w: Int, h: Int, r: Int) {
        val row = IntArray(w)
        for (y in 0 until h) {
            var ra = 0; var rr = 0; var rg = 0; var rb = 0
            val o = y * w
            for (i in -r..r) { val c = p[o + i.coerceIn(0, w - 1)]; ra += c ushr 24; rr += (c shr 16) and 255; rg += (c shr 8) and 255; rb += c and 255 }
            val n = 2 * r + 1
            for (x in 0 until w) {
                row[x] = ((ra / n) shl 24) or ((rr / n) shl 16) or ((rg / n) shl 8) or (rb / n)
                val out = p[o + (x - r).coerceIn(0, w - 1)]
                val inn = p[o + (x + r + 1).coerceIn(0, w - 1)]
                ra += (inn ushr 24) - (out ushr 24); rr += ((inn shr 16) and 255) - ((out shr 16) and 255)
                rg += ((inn shr 8) and 255) - ((out shr 8) and 255); rb += (inn and 255) - (out and 255)
            }
            System.arraycopy(row, 0, p, o, w)
        }
    }

    private fun boxV(p: IntArray, w: Int, h: Int, r: Int) {
        val col = IntArray(h)
        for (x in 0 until w) {
            var ra = 0; var rr = 0; var rg = 0; var rb = 0
            for (i in -r..r) { val c = p[i.coerceIn(0, h - 1) * w + x]; ra += c ushr 24; rr += (c shr 16) and 255; rg += (c shr 8) and 255; rb += c and 255 }
            val n = 2 * r + 1
            for (y in 0 until h) {
                col[y] = ((ra / n) shl 24) or ((rr / n) shl 16) or ((rg / n) shl 8) or (rb / n)
                val out = p[(y - r).coerceIn(0, h - 1) * w + x]
                val inn = p[(y + r + 1).coerceIn(0, h - 1) * w + x]
                ra += (inn ushr 24) - (out ushr 24); rr += ((inn shr 16) and 255) - ((out shr 16) and 255)
                rg += ((inn shr 8) and 255) - ((out shr 8) and 255); rb += (inn and 255) - (out and 255)
            }
            for (y in 0 until h) p[y * w + x] = col[y]
        }
    }
}

/** a → b by [t] (0..1), each channel (same as ColorUtils.blendARGB). */
fun blend8(a: Int, b: Int, t: Float): Int {
    val u = 1f - t
    return Color.argb(
        (Color.alpha(a) * u + Color.alpha(b) * t).toInt(),
        (Color.red(a) * u + Color.red(b) * t).toInt(),
        (Color.green(a) * u + Color.green(b) * t).toInt(),
        (Color.blue(a) * u + Color.blue(b) * t).toInt(),
    )
}
