// v35 building blocks shared by the new screens: a themed confirm card (the old white Android dialogs are gone),
// icons in rounded containers (one style for every button picture), the "no waiting" guard against double taps,
// and small helpers.
package com.Passkalchannel

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import kotlin.math.min

/** A confirm card in the theme's colours; [danger] paints the yes in red. */
object Confirm35 {
    fun show(ctx: Context, s: Mg, title: String, body: String, yes: String, no: String, danger: Boolean = true, onNo: (() -> Unit)? = null, cancelable: Boolean = true, onYes: () -> Unit): Dialog {
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(cancelable)
        val box = ctx.column().apply {
            background = rounded(s.surfaceContainerHigh, ctx.dpf(28f))
            setPadding(ctx.dp(24), ctx.dp(24), ctx.dp(24), ctx.dp(16))
        }
        box.addView(ctx.text(title, Ty.headlineSmall, s.onSurface), lp(MATCH, WRAP))
        if (body.isNotBlank()) box.addView(ctx.text(body, Ty.bodyMedium, s.onSurfaceVariant), lp(MATCH, WRAP).apply { topMargin = ctx.dp(14) })
        val buttons = ctx.row().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        buttons.addView(ctx.textButton(no, s) { dialog.dismiss(); onNo?.invoke() })
        val y = ctx.text(yes, Ty.labelLarge, if (danger) Color.WHITE else s.onPrimary, 1).apply {
            gravity = Gravity.CENTER
            setPadding(ctx.dp(20), 0, ctx.dp(20), 0)
            minHeight = ctx.dp(40)
            background = ripple(Color.WHITE, null, rounded(if (danger) s.error else s.primary, ctx.dpf(20f)))
            isClickable = true
            setOnClickListener {
                dialog.dismiss()
                onYes()
            }
        }
        buttons.addView(y, lp(WRAP, ctx.dp(40)).apply { marginStart = ctx.dp(8) })
        box.addView(buttons, lp(MATCH, WRAP).apply { topMargin = ctx.dp(22) })
        dialog.setContentView(box)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val screen = ctx.resources.displayMetrics.widthPixels
            w.setLayout(min(ctx.dp(440), screen - ctx.dp(48)).coerceAtLeast(ctx.dp(280)), WRAP)
        }
        box.alpha = 0f
        box.scaleX = 0.92f
        box.scaleY = 0.92f
        dialog.show()
        Overlays.track(dialog)
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        return dialog
    }
}

/**
 * One style for every button picture: the icon centred in a rounded square container, in the theme's own colours
 * (no new colours): a soft tint of [color] behind, the icon in [color]. Same size, radius and spacing everywhere.
 */
/**
 * v35: the one look for button icons across the app: a simple icon inside a rounded square (corners 30% of its
 * size), filled with a soft tint of a theme colour and the icon in that colour. Same size, same corners, no shadow.
 */
object IconBox {
    const val ROW = 36
    const val ICON = 20

    // v35: coloured like Telegram's settings: a solid colour per kind of action, the picture in white.
    private const val BLUE = 0xFF3E88F7.toInt()
    private const val SKY = 0xFF5AABEE.toInt()
    private const val GREEN = 0xFF4FBE4F.toInt()
    private const val ORANGE = 0xFFF28C48.toInt()
    private const val RED = 0xFFEB5545.toInt()
    private const val PURPLE = 0xFFA86CF3.toInt()
    private const val CYAN = 0xFF4CB4CF.toInt()
    private const val PINK = 0xFFEF6AA1.toInt()
    private const val YELLOW = 0xFFF3B13C.toInt()
    private const val GRAY = 0xFF8E8E93.toInt()
    private val PALETTE = intArrayOf(BLUE, GREEN, ORANGE, PURPLE, CYAN, PINK, YELLOW, SKY)

    private val WORDS = listOf(
        listOf("github") to 0xFF4A4F57.toInt(),
        listOf("delete", "trash", "remove", "logout", "exit", "block", "flag", "report", "ban") to RED,
        listOf("notif", "bell", "alarm") to RED,
        listOf("lock", "key", "privacy", "shield", "security", "fingerprint", "settings", "tune", "gear", "device") to GRAY,
        listOf("person", "account", "people", "group", "member", "admin", "contact", "face") to ORANGE,
        listOf("chat", "comment", "message", "forum", "reply", "mic", "call", "voice", "phone", "sms") to GREEN,
        listOf("image", "photo", "camera", "gallery", "wallpaper", "picture", "copy", "content") to BLUE,
        listOf("video", "play", "movie", "film", "bolt", "boost", "language", "translate", "globe", "public") to PURPLE,
        listOf("file", "folder", "attach", "download", "upload", "data", "storage", "save", "info", "help", "question") to CYAN,
        listOf("link", "share", "forward", "send", "open", "search") to SKY,
        listOf("star", "verified", "mood", "emoji", "sticker", "gift", "crown") to YELLOW,
        listOf("edit", "pencil", "create", "time", "clock", "schedule", "history", "timer") to ORANGE,
        listOf("palette", "color", "theme", "brightness", "dark", "light", "brush", "format") to PINK,
    )

    private fun pick(key: String): Int {
        val k = key.lowercase(java.util.Locale.US)
        WORDS.forEach { (words, c) -> if (words.any { k.contains(it) }) return c }
        return PALETTE[(k.hashCode() and 0x7fffffff) % PALETTE.size]
    }

    /** The fill for an icon asked in [color]: theme blue → a colour by kind; the error colour → red; anything else stays soft. */
    private fun fill(s: Mg, color: Int, key: () -> String): Int? = when (color) {
        s.primary, s.accent, s.secondary, s.tertiary -> pick(key())
        s.error -> RED
        else -> null
    }

    fun make(ctx: Context, s: Mg, icon: Int, color: Int = s.primary, size: Int = 40, iconSize: Int = 22): FrameLayout {
        val f = FrameLayout(ctx)
        val solid = fill(s, color) { try { ctx.resources.getResourceEntryName(icon) } catch (e: Throwable) { icon.toString() } }
        f.background = rounded(solid ?: alpha(color, 0.16f), ctx.dpf(size * 0.3f))
        f.addView(ctx.icon(icon, if (solid != null) Color.WHITE else color, iconSize), flp(ctx.dp(iconSize), ctx.dp(iconSize), Gravity.CENTER))
        f.layoutParams = lp(ctx.dp(size), ctx.dp(size))
        return f
    }

    fun svg(ctx: Context, s: Mg, path: String, color: Int = s.primary, size: Int = 40, iconSize: Int = 22): FrameLayout {
        val f = FrameLayout(ctx)
        val solid = fill(s, color) { Icons35.nameOf(path) }
        f.background = rounded(solid ?: alpha(color, 0.16f), ctx.dpf(size * 0.3f))
        f.addView(SvgIcon(ctx, path, if (solid != null) Color.WHITE else color), flp(ctx.dp(iconSize), ctx.dp(iconSize), Gravity.CENTER))
        f.layoutParams = lp(ctx.dp(size), ctx.dp(size))
        return f
    }
}

/**
 * Taps that open a screen or send something count once: a second tap within [ms] (or while the first is still
 * opening) is ignored. Stops "two comment pages" and double sends (race conditions) without slowing anything.
 */
object Once {
    private val last = HashMap<String, Long>()

    fun ok(key: String, ms: Long = 700L): Boolean {
        val now = SystemClock.elapsedRealtime()
        val t = last[key] ?: 0L
        if (now - t < ms) return false
        last[key] = now
        if (last.size > 200) last.entries.removeAll { now - it.value > 10_000L }
        return true
    }

    fun clear(key: String) {
        last.remove(key)
    }
}

fun Activity.alive(): Boolean = !isFinishing && !isDestroyed

/** Time like 1:05:09 or 5:09 (no clock emoji). */
fun timeText(sec: Long): String {
    val s = sec.coerceAtLeast(0)
    return if (s >= 3600) String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
    else String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60)
}

/** "Label: 2" that reads right in Arabic and English (the number never jumps to the other side). */
fun labelCount(label: String, n: Int): String = "⁨$label⁩: ⁦$n⁩"

/**
 * v35: actions for one message, in the middle of the screen (not at the bottom edge): the message itself on top
 * (so you see what you are acting on), then the actions in one card. Tap outside or Back closes it.
 */
object CenterMenu {
    fun show(ctx: Context, s: Mg, preview: View?, items: List<SheetAction>): Dialog {
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)
        val col = ctx.column()
        if (preview != null) {
            col.addView(preview, lp(MATCH, WRAP).apply { bottomMargin = ctx.dp(10) })
        }
        val card = ctx.column().apply {
            background = rounded(s.surfaceContainerHigh, ctx.dpf(18f))
            setPadding(0, ctx.dp(6), 0, ctx.dp(6))
            clipToOutline = true
        }
        items.forEach { a ->
            val r = ctx.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(14), ctx.dp(4), ctx.dp(20), ctx.dp(4))
                minimumHeight = ctx.dp(50)
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener {
                    dialog.dismiss()
                    a.onClick()
                }
            }
            r.addView(IconBox.make(ctx, s, a.icon, if (a.danger) s.error else s.primary, IconBox.ROW, IconBox.ICON))
            r.addView(ctx.text(a.label, Ty.bodyLarge, if (a.danger) s.error else s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = ctx.dp(14) })
            card.addView(r, lp(MATCH, WRAP))
        }
        col.addView(card, lp(MATCH, WRAP))
        dialog.setContentView(col)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setDimAmount(0.55f)
            val screen = ctx.resources.displayMetrics.widthPixels
            w.setLayout(min(ctx.dp(360), screen - ctx.dp(56)).coerceAtLeast(ctx.dp(260)), android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.CENTER)
        }
        col.alpha = 0f
        col.scaleX = 0.9f
        col.scaleY = 0.9f
        dialog.show()
        Overlays.track(dialog)
        col.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170).setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        return dialog
    }
}

/** v36: "ID 1234…" with a copy button, the same small line under the name for profiles and channels. */
object IdLine {
    fun make(ctx: Context, s: Mg, id: String, copied: String, onCopy: (String) -> Unit): View {
        val row = ctx.row().apply {
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        row.addView(ctx.text("ID", Ty.labelMedium, s.primary, 1))
        row.addView(ctx.text(id, Ty.bodyMedium, s.onSurfaceVariant, 1).apply {
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.NORMAL)
            letterSpacing = 0.03f
            textDirection = View.TEXT_DIRECTION_LTR
        }, lp(WRAP, WRAP).apply { marginStart = ctx.dp(6) })
        val copy = FrameLayout(ctx).apply {
            background = ripple(s.primary, null, oval(Color.WHITE))
            isClickable = true
            contentDescription = Txt.copy
            addView(SvgIcon(ctx, Icons20.COPY, s.primary), flp(ctx.dp(16), ctx.dp(16), Gravity.CENTER))
        }
        copy.setOnClickListener {
            onCopy(copied)
            copy.animate().scaleX(0.75f).scaleY(0.75f).setDuration(70).withEndAction { copy.animate().scaleX(1f).scaleY(1f).setDuration(220).start() }.start()
        }
        row.addView(copy, lp(ctx.dp(32), ctx.dp(32)).apply { marginStart = ctx.dp(2) })
        return row
    }
}
