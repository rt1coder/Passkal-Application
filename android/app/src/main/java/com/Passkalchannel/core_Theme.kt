// Colours (Passkal graphite since v11), type scale, shapes and ripples (Monogram's core/ui/theme).
package com.Passkalchannel

import kotlin.math.roundToInt

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.widget.TextView
import androidx.core.graphics.ColorUtils

/**
 * Colour scheme (the slots of Monogram's core/ui/theme). Since v11 every phone gets Passkal's
 * graphite colours (light / dark follows the system); the 5 themes in Appearance can replace them.
 */
class Mg(
    val dark: Boolean,
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val error: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,
    val surface: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val outline: Int,
    val outlineVariant: Int,
    val surfaceVariant: Int,
    val surfaceContainerLowest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
    val inverseSurface: Int,
    val inverseOnSurface: Int,
    /** The one touch of colour (links, unread numbers, verified marks); the rest is graphite. */
    val accent: Int = primary,
    val onAccent: Int = if (dark) 0xFF18191B.toInt() else 0xFFFFFFFF.toInt(),
) {
    companion object {
        private var cached: Mg? = null
        private var cachedKey: String? = null

        /**
         * Passkal's own graphite colours (light / dark follows the phone). The wallpaper colours of
         * Android 12+ are no longer used, so every phone shows the same Passkal look. A theme picked
         * in Settings → Appearance wins over this.
         */
        fun of(ctx: Context): Mg {
            ThemeStore.palette(ctx)?.let { return it }
            val dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val key = "$dark"
            cached?.let { if (cachedKey == key) return it }
            val scheme = static(dark)
            cached = scheme
            cachedKey = key
            return scheme
        }

        /** Kept for a future "use wallpaper colours" switch. */
        fun wallpaper(ctx: Context, dark: Boolean): Mg? = if (Build.VERSION.SDK_INT >= 31) dynamic(ctx, dark) else null

        private fun c(hex: Long): Int = hex.toInt()

        /** Passkal graphite: near-black / light grey with one quiet steel-blue accent. */
        fun static(dark: Boolean): Mg = if (!dark) Mg(
            dark = false,
            primary = c(0xFF2B2D31), onPrimary = c(0xFFFFFFFF),
            primaryContainer = c(0xFFDFE0E3), onPrimaryContainer = c(0xFF1A1B1E),
            secondary = c(0xFF5F6368),
            secondaryContainer = c(0xFFE9EAEC), onSecondaryContainer = c(0xFF1A1B1E),
            tertiary = c(0xFF3E6FA3),
            error = c(0xFFC62828), errorContainer = c(0xFFFFDAD6), onErrorContainer = c(0xFF410002),
            surface = c(0xFFF4F4F5), onSurface = c(0xFF1A1B1E), onSurfaceVariant = c(0xFF5F6368),
            outline = c(0xFF9A9DA3), outlineVariant = c(0xFFD2D4D8), surfaceVariant = c(0xFFE9EAEC),
            surfaceContainerLowest = c(0xFFFFFFFF), surfaceContainerLow = c(0xFFEFEFF1),
            surfaceContainer = c(0xFFE9EAEC), surfaceContainerHigh = c(0xFFDFE0E3),
            surfaceContainerHighest = c(0xFFD7D8DC),
            inverseSurface = c(0xFF2B2D31), inverseOnSurface = c(0xFFF4F4F5),
            accent = c(0xFF3E6FA3), onAccent = c(0xFFFFFFFF),
        ) else Mg(
            dark = true,
            // v37: buttons are pure white in the dark mode (they looked grey / hidden before).
            primary = c(0xFFFFFFFF), onPrimary = c(0xFF111214),
            primaryContainer = c(0xFF2D2E32), onPrimaryContainer = c(0xFFECECEE),
            secondary = c(0xFFA0A3A9),
            secondaryContainer = c(0xFF2D2E32), onSecondaryContainer = c(0xFFECECEE),
            tertiary = c(0xFF8FB3E0),
            error = c(0xFFFF8A80), errorContainer = c(0xFF8C1D18), onErrorContainer = c(0xFFFFDAD6),
            surface = c(0xFF18191B), onSurface = c(0xFFECECEE), onSurfaceVariant = c(0xFFA0A3A9),
            outline = c(0xFF6E7178), outlineVariant = c(0xFF36373B), surfaceVariant = c(0xFF232427),
            surfaceContainerLowest = c(0xFF121314), surfaceContainerLow = c(0xFF1D1E20),
            surfaceContainer = c(0xFF232427), surfaceContainerHigh = c(0xFF2D2E32),
            surfaceContainerHighest = c(0xFF36373B),
            inverseSurface = c(0xFFE6E6E8), inverseOnSurface = c(0xFF18191B),
            accent = c(0xFF8FB3E0), onAccent = c(0xFF18191B),
        )

        /** Same mapping as Compose's dynamicLightColorScheme / dynamicDarkColorScheme. */
        private fun dynamic(ctx: Context, dark: Boolean): Mg? = try {
            if (Build.VERSION.SDK_INT >= 34 && sys(ctx, "system_primary_light") != null) {
                dynamic34(ctx, dark)
            } else {
                dynamic31(ctx, dark)
            }
        } catch (e: Throwable) { Watch.caught(e, "core_Theme.kt:110");
            null
        }

        private fun sys(ctx: Context, name: String): Int? {
            val id = ctx.resources.getIdentifier(name, "color", "android")
            if (id == 0) return null
            return ctx.getColor(id)
        }

        private fun need(ctx: Context, name: String): Int =
            sys(ctx, name) ?: throw IllegalStateException(name)

        private fun dynamic34(ctx: Context, dark: Boolean): Mg {
            val s = if (dark) "_dark" else "_light"
            fun r(n: String) = need(ctx, "system_$n$s")
            val base = static(dark)
            return Mg(
                dark = dark,
                primary = r("primary"), onPrimary = r("on_primary"),
                primaryContainer = r("primary_container"),
                onPrimaryContainer = r("on_primary_container"),
                secondary = r("secondary"),
                secondaryContainer = r("secondary_container"),
                onSecondaryContainer = r("on_secondary_container"),
                tertiary = r("tertiary"),
                error = base.error, errorContainer = base.errorContainer,
                onErrorContainer = base.onErrorContainer,
                surface = r("surface"), onSurface = r("on_surface"),
                onSurfaceVariant = r("on_surface_variant"),
                outline = r("outline"), outlineVariant = r("outline_variant"),
                surfaceVariant = r("surface_variant"),
                surfaceContainerLowest = r("surface_container_lowest"),
                surfaceContainerLow = r("surface_container_low"),
                surfaceContainer = r("surface_container"),
                surfaceContainerHigh = r("surface_container_high"),
                surfaceContainerHighest = r("surface_container_highest"),
                inverseSurface = lum(r("surface"), if (dark) 90.0 else 20.0),
                inverseOnSurface = lum(r("surface"), if (dark) 20.0 else 95.0),
            )
        }

        private fun lum(color: Int, l: Double): Int {
            val lab = DoubleArray(3)
            ColorUtils.colorToLAB(color, lab)
            return ColorUtils.LABToColor(l, lab[1], lab[2])
        }

        private fun dynamic31(ctx: Context, dark: Boolean): Mg {
            fun a1(t: Int) = need(ctx, "system_accent1_$t")
            fun a2(t: Int) = need(ctx, "system_accent2_$t")
            fun a3(t: Int) = need(ctx, "system_accent3_$t")
            fun n2(t: Int) = need(ctx, "system_neutral2_$t")
            val n1 = need(ctx, "system_neutral1_10")
            val base = static(dark)
            return if (!dark) Mg(
                dark = false,
                primary = a1(600), onPrimary = a1(0),
                primaryContainer = a1(100), onPrimaryContainer = a1(900),
                secondary = a2(600), secondaryContainer = a2(100), onSecondaryContainer = a2(900),
                tertiary = a3(600),
                error = base.error, errorContainer = base.errorContainer,
                onErrorContainer = base.onErrorContainer,
                surface = lum(n1, 98.0), onSurface = need(ctx, "system_neutral1_900"),
                onSurfaceVariant = n2(700), outline = n2(500), outlineVariant = n2(200),
                surfaceVariant = n2(100),
                surfaceContainerLowest = need(ctx, "system_neutral1_0"),
                surfaceContainerLow = lum(n1, 96.0), surfaceContainer = lum(n1, 94.0),
                surfaceContainerHigh = lum(n1, 92.0), surfaceContainerHighest = lum(n1, 90.0),
                inverseSurface = lum(n1, 20.0), inverseOnSurface = lum(n1, 95.0),
            ) else Mg(
                dark = true,
                primary = a1(200), onPrimary = a1(800),
                primaryContainer = a1(700), onPrimaryContainer = a1(100),
                secondary = a2(200), secondaryContainer = a2(700), onSecondaryContainer = a2(100),
                tertiary = a3(200),
                error = base.error, errorContainer = base.errorContainer,
                onErrorContainer = base.onErrorContainer,
                surface = lum(n1, 6.0), onSurface = need(ctx, "system_neutral1_100"),
                onSurfaceVariant = n2(200), outline = n2(400), outlineVariant = n2(700),
                surfaceVariant = n2(700),
                surfaceContainerLowest = lum(n1, 4.0),
                surfaceContainerLow = need(ctx, "system_neutral1_900"),
                surfaceContainer = lum(n1, 12.0), surfaceContainerHigh = lum(n1, 17.0),
                surfaceContainerHighest = lum(n1, 22.0),
                inverseSurface = lum(n1, 90.0), inverseOnSurface = lum(n1, 20.0),
            )
        }
    }
}

/* ---------- units ---------- */

fun Context.dp(v: Float): Int = (v * resources.displayMetrics.density).roundToInt()
fun Context.dp(v: Int): Int = dp(v.toFloat())
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density
fun alpha(color: Int, a: Float): Int = ColorUtils.setAlphaComponent(color, (a * 255).roundToInt())

/* ---------- typography (Monogram core/ui/theme/Type.kt + Material 3 defaults) ---------- */

class MgType(val size: Float, val line: Float, val weight: Int, val spacing: Float)

object Ty {
    val headlineMediumEmph = MgType(28f, 36f, 500, 0f)
    val headlineSmall = MgType(24f, 32f, 400, 0f)
    val headlineSmallEmph = MgType(24f, 32f, 500, 0f)
    val titleLarge = MgType(22f, 28f, 600, 0f)
    val titleLargeEmph = MgType(22f, 28f, 500, 0f)
    val titleMedium = MgType(16f, 24f, 500, 0.15f)
    val titleMediumEmph = MgType(16f, 24f, 600, 0.15f)
    val titleSmall = MgType(14f, 20f, 500, 0.1f)
    val bodyLarge = MgType(16f, 24f, 400, 0.15f)
    /** v40: a post's text, as in Telegram: 16 sp, tight lines (21 sp), no letter spacing. */
    val post = MgType(16f, 21f, 400, 0f)
    val bodyMedium = MgType(14f, 20f, 400, 0.25f)
    val bodySmall = MgType(12f, 16f, 400, 0.4f)
    val labelLarge = MgType(14f, 20f, 500, 0.1f)
    val labelMedium = MgType(12f, 16f, 500, 0.5f)
    val labelSmall = MgType(11f, 16f, 500, 0.5f)

    /** The chosen font (settings → text size and font), or the phone's own. */
    fun face(weight: Int): Typeface = TextPrefs.face(weight) ?: systemFace(weight)

    fun systemFace(weight: Int): Typeface = when {
        Build.VERSION.SDK_INT >= 28 -> Typeface.create(Typeface.DEFAULT, weight, false)
        weight >= 600 -> Typeface.DEFAULT_BOLD
        weight >= 500 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        else -> Typeface.DEFAULT
    }
}

fun TextView.style(t: MgType, color: Int? = null, weight: Int = t.weight) {
    val k = TextPrefs.scale
    setTextSize(TypedValue.COMPLEX_UNIT_SP, t.size * k)
    typeface = Ty.face(weight)
    letterSpacing = if (t.size > 0f) t.spacing / t.size else 0f
    includeFontPadding = false
    // v41: never tighter than the font itself (big phone fonts, monospace keys: lines drew over each other).
    val want = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, t.line * k, resources.displayMetrics)
    val natural = paint.fontMetrics.let { it.descent - it.ascent } * 1.08f
    val px = maxOf(want, natural)
    if (Build.VERSION.SDK_INT >= 28) lineHeight = px.roundToInt()
    else setLineSpacing(maxOf(0f, px - paint.fontMetrics.let { it.descent - it.ascent }), 1f)
    if (color != null) setTextColor(color)
}

/* ---------- shapes ---------- */

fun rounded(color: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radiusPx
}

/** Corners in px: topLeft, topRight, bottomRight, bottomLeft. */
fun rounded(color: Int, tl: Float, tr: Float, br: Float, bl: Float): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadii = floatArrayOf(tl, tl, tr, tr, br, br, bl, bl)
    }

fun oval(color: Int): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
}

fun stroke(radiusPx: Float, widthPx: Int, color: Int, fill: Int = Color.TRANSPARENT): GradientDrawable =
    GradientDrawable().apply {
        cornerRadius = radiusPx
        setColor(fill)
        setStroke(widthPx, color)
    }

/** Material state layer: 10% of the content colour, clipped to [mask]. */
fun ripple(contentColor: Int, content: Drawable?, mask: Drawable?): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(alpha(contentColor, 0.10f)), content, mask)

fun rippleRect(contentColor: Int, bg: Int = Color.TRANSPARENT): RippleDrawable =
    ripple(contentColor, if (bg == Color.TRANSPARENT) null else ColorDrawable(bg), ColorDrawable(Color.WHITE))

fun rippleRound(contentColor: Int, radiusPx: Float, bg: Int = Color.TRANSPARENT): RippleDrawable =
    ripple(
        contentColor,
        if (bg == Color.TRANSPARENT) null else rounded(bg, radiusPx),
        rounded(Color.WHITE, radiusPx),
    )
