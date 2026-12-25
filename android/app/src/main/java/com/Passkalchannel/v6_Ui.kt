// v6 screen helpers: the ⋮ menu at the top, screenshot blocking for private channels, closing a
// channel with a slide to the right, and a message handed to the next screen.
package com.Passkalchannel

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.PopupWindow
import kotlin.math.max

/** The ⋮ menu: same look as the message menu (12dp card, 40dp rows, 20dp icons), opens from the corner. */
object TopMenu {
    fun show(act: BaseActivity, s: Mg, anchor: View, items: List<SheetAction>) {
        if (items.isEmpty()) return
        val card = act.column().apply {
            background = rounded(s.surfaceContainer, act.dpf(12f))
            elevation = act.dpf(4f)
            setPadding(act.dp(6), act.dp(6), act.dp(6), act.dp(6))
            // v35: a tall, narrow list (not wide): bigger rows, at most 232 dp wide.
            minimumWidth = act.dp(196)
        }
        val popup = PopupWindow(card, WRAP, WRAP, true)
        items.forEachIndexed { i, a ->
            if (a.danger && i > 0) {
                card.addView(View(act).apply { setBackgroundColor(s.outlineVariant) }, lp(MATCH, act.dp(1)).apply {
                    setMargins(act.dp(12), act.dp(4), act.dp(12), act.dp(4))
                })
            }
            val fg = if (a.danger) s.error else s.onSurface
            val r = act.row().apply {
                setPadding(act.dp(14), act.dp(4), act.dp(20), act.dp(4))
                minimumHeight = act.dp(52)
                gravity = Gravity.CENTER_VERTICAL
                background = rippleRound(fg, act.dpf(8f))
                isClickable = true
                setOnClickListener {
                    popup.dismiss()
                    a.onClick()
                }
            }
            r.addView(act.icon(a.icon, if (a.danger) s.error else s.onSurfaceVariant, 20))
            r.addView(act.text(a.label, Ty.bodyLarge, fg, 2).apply { maxWidth = act.dp(176) }, lp(WRAP, WRAP).apply { marginStart = act.dp(14) })
            card.addView(r, lp(MATCH, WRAP))
        }
        card.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val mw = card.measuredWidth
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val dm = act.resources.displayMetrics
        val rtl = act.isRtl3()
        val margin = act.dp(8)
        var x = if (rtl) loc[0] else loc[0] + anchor.width - mw
        x = x.coerceIn(margin, max(margin, dm.widthPixels - mw - margin))
        val y = loc[1] + act.dp(4)
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        popup.isOutsideTouchable = true
        popup.elevation = act.dpf(4f)
        card.alpha = 0f
        card.scaleX = 0.85f
        card.scaleY = 0.85f
        popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
        Overlays.track(popup)
        card.post {
            card.pivotX = if (rtl) 0f else card.width.toFloat()
            card.pivotY = 0f
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(PathInterpolator(0.05f, 0.7f, 0.1f, 1f)).start()
        }
        anchor.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }
}

/** Private channels: no screenshots, no screen recording, hidden in the recent-apps preview. */
object Secure6 {
    /** Screens that must block (private channels), whatever the "Block screenshots" setting says. */
    private val must = java.util.WeakHashMap<Activity, Boolean>()

    fun set(act: Activity, on: Boolean) {
        must[act] = on
        apply(act)
    }

    /** v44: blocked when this screen needs it, or when "Block screenshots" is on for the whole app. */
    fun apply(act: Activity) {
        val on = must[act] == true || ShotGuard.all(act)
        val has = act.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        if (on == has) return
        if (on) act.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else act.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    /** A dialog (photo viewer, video player) opened over a protected screen is protected too. */
    fun inherit(act: Activity, w: Window?) {
        if (w == null) return
        if (act.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

/** A short message for the next screen (e.g. "You left …" shown on the chat list). */
object PendingNote {
    private var text: String? = null

    fun set(t: String) {
        text = t
    }

    fun take(): String? {
        val t = text
        text = null
        return t
    }
}

/** Leaving a channel: back to the chat list, the screen slides out to the right. */
object LeaveFlow {
    @Suppress("DEPRECATION")
    fun closeToHome(act: Activity, note: String?) {
        if (note != null) PendingNote.set(note)
        act.startActivity(Intent(act, V3HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        act.finish()
        act.overridePendingTransition(0, android.R.anim.slide_out_right)
    }
}

/**
 * Passkal links: passkal/name for a public channel, passkal/+code for a private one (no ".com").
 * They open inside the app. Older saved links (passkal.com/…, https://passkal.com/…, t.me/…)
 * are turned into the new form.
 */
object PublicLink {
    const val HOST = "passkal"
    /** The link people outside the app can open (a page with "Open in Passkal" / download). */
    const val WEB = "https://passkal.cc.cd/c/"

    fun of(username: String): String = WEB + username

    /** A channel's link for sharing: /c/name (public) or /c/+code (private). */
    fun web(ch: Channel): String = if (ch.isPublic && ch.username.isNotEmpty()) WEB + ch.username else webOf(ch.inviteLink)

    fun webOf(link: String): String {
        val code = Regex("\\+([A-Za-z0-9]{8,32})\\s*$").find(link)?.groupValues?.get(1) ?: return link
        return "$WEB+$code"
    }

    /** How a private link is kept and sent to the server (unchanged). */
    fun invite(code: String): String = "$HOST/+$code"

    /** A private link as people see and share it: a real web address (opens the app, or the download page). */
    fun inviteWeb(code: String): String = "$WEB+$code"

    fun fix(link: String): String {
        val l = link.trim()
        val rest = Regex("^(?:https?://)?(?:www\\.)?(?:passkal\\.com|t\\.me|passkal)/(.+)$", RegexOption.IGNORE_CASE).matchEntire(l)?.groupValues?.get(1)
        return if (rest != null) "$HOST/$rest" else l
    }
}
