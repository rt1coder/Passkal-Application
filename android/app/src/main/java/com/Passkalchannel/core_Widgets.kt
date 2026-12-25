// Shared building blocks: layout shorthands, buttons, top bar, avatar, system bars.
package com.Passkalchannel

import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/* ---------- layout params shorthands ---------- */

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
fun flp(w: Int, h: Int, gravity: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, h, gravity)

fun Context.row(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun Context.column(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.text(value: CharSequence, t: MgType, color: Int, lines: Int = 0): TextView =
    TextView(this).apply {
        text = value
        style(t, color)
        if (lines > 0) {
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
        }
    }

fun Context.icon(res: Int, tint: Int, sizeDp: Int = 24): ImageView = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(tint)
    scaleType = ImageView.ScaleType.FIT_CENTER
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
}

/** Material 3 IconButton: 48dp target, 24dp icon, circular state layer. */
fun Context.iconButton(res: Int, tint: Int, desc: String, onClick: () -> Unit): FrameLayout =
    FrameLayout(this).apply {
        val size = dp(48)
        layoutParams = LinearLayout.LayoutParams(size, size)
        background = ripple(tint, null, oval(Color.WHITE))
        contentDescription = desc
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        addView(ImageView(context).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(tint)
        }, flp(dp(24), dp(24), Gravity.CENTER))
    }

/** Material 3 TopAppBar (small): 64dp tall, 4dp start inset for the nav icon. */
fun Context.topBar(bg: Int): LinearLayout = row().apply {
    setBackgroundColor(bg)
    minimumHeight = dp(64)
    setPadding(dp(4), 0, dp(4), 0)
    layoutParams = lp(MATCH, dp(64))
}

/** Full-pill filled button (Material 3 Expressive). */
fun Context.filledButton(label: String, s: Mg, heightDp: Int, onClick: () -> Unit): TextView =
    TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        style(Ty.labelLarge, s.onPrimary)
        if (heightDp >= 56) style(Ty.titleMedium, s.onPrimary)
        val r = dpf(heightDp / 2f)
        background = rippleRound(s.onPrimary, r, s.primary)
        setPadding(dp(24), 0, dp(24), 0)
        minHeight = dp(heightDp)
        isClickable = true
        setOnClickListener { onClick() }
    }

/** Filled tonal button with optional leading icon. */
fun Context.tonalButton(label: String, iconRes: Int?, s: Mg, heightDp: Int, onClick: () -> Unit): LinearLayout =
    row().apply {
        gravity = Gravity.CENTER
        val r = dpf(heightDp / 2f)
        background = rippleRound(s.onSecondaryContainer, r, s.secondaryContainer)
        setPadding(dp(if (iconRes != null) 16 else 24), 0, dp(24), 0)
        minimumHeight = dp(heightDp)
        isClickable = true
        setOnClickListener { onClick() }
        if (iconRes != null) {
            addView(icon(iconRes, s.onSecondaryContainer, 18))
            addView(View(context), lp(dp(8), 1))
        }
        addView(text(label, Ty.labelLarge, s.onSecondaryContainer))
    }

fun Context.textButton(label: String, s: Mg, onClick: () -> Unit): TextView = TextView(this).apply {
    text = label
    gravity = Gravity.CENTER
    style(Ty.labelLarge, s.primary)
    background = rippleRound(s.primary, dpf(20f))
    setPadding(dp(12), 0, dp(12), 0)
    minHeight = dp(40)
    isClickable = true
    setOnClickListener { onClick() }
}

/** Status / navigation bars coloured like Monogram (light icons on dark theme and vice versa). */
fun Activity.systemBars(s: Mg, statusColor: Int, navColor: Int) {
    window.statusBarColor = statusColor
    window.navigationBarColor = navColor
    if (Build.VERSION.SDK_INT >= 30) {
        val flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (s.dark) 0 else flags, flags)
    } else {
        @Suppress("DEPRECATION")
        var v = window.decorView.systemUiVisibility
        @Suppress("DEPRECATION")
        val light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            (if (Build.VERSION.SDK_INT >= 26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
        v = if (s.dark) v and light.inv() else v or light
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = v
    }
    if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
}

/** Full-width 56dp pill button (MonogramBusyButton): disabled colours, Monogram loading shape while busy. */
class PrimaryButton(ctx: Context, private val s: Mg, label: String, private val onClick: () -> Unit) : FrameLayout(ctx) {
    private val labelView = TextView(ctx)
    private val spinner = LoadingIndicator(ctx, alpha(s.onSurface, 0.38f))
    private var active = true
    var busy = false
        private set

    init {
        labelView.text = label
        labelView.gravity = Gravity.CENTER
        labelView.style(Ty.labelLarge, s.onPrimary)
        addView(labelView, flp(MATCH, MATCH))
        spinner.visibility = View.GONE
        addView(spinner, flp(ctx.dp(20), ctx.dp(20), Gravity.CENTER))
        setOnClickListener { if (active && !busy) onClick() }
        refresh()
    }

    fun setLabel(value: String) {
        labelView.text = value
    }

    fun setActive(value: Boolean) {
        active = value
        refresh()
    }

    fun setBusy(value: Boolean) {
        busy = value
        if (value) {
            labelView.animate().alpha(0f).setDuration(120).start()
            spinner.alpha = 0f
            spinner.visibility = View.VISIBLE
            spinner.fadeTo(1f, 160)
        } else {
            spinner.visibility = View.GONE
            labelView.animate().alpha(1f).setDuration(160).start()
        }
        refresh()
    }

    private fun refresh() {
        val r = context.dpf(28f)
        val enabled = active && !busy
        if (enabled) {
            background = rippleRound(s.onPrimary, r, s.primary)
            labelView.setTextColor(s.onPrimary)
        } else {
            background = rounded(alpha(s.onSurface, 0.12f), r)
            labelView.setTextColor(alpha(s.onSurface, 0.38f))
        }
        isClickable = enabled
    }
}

/** Material 3 filled icon button: 40dp circle in a 48dp target (e.g. the ✅ save button). */
class FilledIconButton(ctx: Context, private val s: Mg, iconRes: Int, desc: String, private val onClick: () -> Unit) :
    FrameLayout(ctx) {
    private val circle = FrameLayout(ctx)
    private val iconView = ImageView(ctx)
    private var active = true

    init {
        layoutParams = LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48))
        contentDescription = desc
        iconView.setImageResource(iconRes)
        circle.addView(iconView, flp(ctx.dp(24), ctx.dp(24), Gravity.CENTER))
        addView(circle, flp(ctx.dp(40), ctx.dp(40), Gravity.CENTER))
        circle.setOnClickListener { if (active) onClick() }
        setActive(true)
    }

    fun setActive(value: Boolean) {
        active = value
        val r = context.dpf(20f)
        circle.background = if (value) rippleRound(s.onPrimary, r, s.primary) else rounded(alpha(s.onSurface, 0.12f), r)
        iconView.imageTintList = ColorStateList.valueOf(if (value) s.onPrimary else alpha(s.onSurface, 0.38f))
        circle.isClickable = value
    }
}

/** Section title above a card, like Monogram's SectionHeader ("Info"). */
fun Context.sectionHeader(label: String, s: Mg): TextView = text(label, Ty.labelLarge, s.onSurfaceVariant).apply {
    setPadding(dp(4), dp(16), dp(4), dp(8))
}

/** Card row used by profile / info screens: the icon square (IconBox), value + label, optional trailing icon. */
fun Context.infoRow(
    s: Mg,
    value: String,
    label: String,
    iconRes: Int,
    tint: Int,
    trailing: Int? = R.drawable.ic_content_copy,
    valueColor: Int = s.onSurface,
    links: Boolean = false,
    onClick: (() -> Unit)? = null,
): LinearLayout {
    val row = row().apply {
        setPadding(dp(16), dp(14), dp(16), dp(14))
        if (onClick != null) {
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { onClick() }
        }
    }
    row.addView(IconBox.make(this, s, iconRes, tint, IconBox.ROW, IconBox.ICON))
    val texts = column()
    val valueView = text(value, Ty.bodyLarge, valueColor)
    val host = this as? BaseActivity
    if (links && host != null) {
        valueView.text = RichText3.paragraph(s, value) { url -> LinkGuard.open(host, s, url) }
        valueView.movementMethod = android.text.method.LinkMovementMethod.getInstance()
        valueView.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    }
    texts.addView(valueView)
    if (label.isNotEmpty()) texts.addView(text(label, Ty.bodySmall, s.onSurfaceVariant))
    row.addView(texts, lp(0, WRAP, 1f).apply { marginStart = dp(16); marginEnd = dp(16) })
    if (trailing != null) row.addView(icon(trailing, s.onSurfaceVariant, 18))
    return row
}

/** Thin divider between card rows (starts after the icon square: 16 + 36 + 16 dp). */
fun Context.cardDivider(s: Mg): View = View(this).apply {
    setBackgroundColor(alpha(s.outlineVariant, 0.4f))
    layoutParams = lp(MATCH, dp(1)).apply { marginStart = dp(68) }
}

/** surfaceContainerLow card with 28dp corners (Monogram profile cards). */
fun Context.card(s: Mg): LinearLayout = column().apply {
    background = rounded(s.surfaceContainerLow, dpf(28f))
    clipToOutline = true
}

/** Platform alert dialog that follows light / dark like the rest of the app. */
fun dialogTheme(s: Mg): Int =
    if (s.dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert

/** Fades alpha on its own animator, so a springy move on the same view never pushes alpha past 1. */
fun View.fadeTo(to: Float, duration: Long, delay: Long = 0) {
    ObjectAnimator.ofFloat(this, "alpha", alpha, to).apply {
        this.duration = duration
        startDelay = delay
        start()
    }
}
