// Material 3 dialog and snackbar drawn with Monogram colours.
package com.Passkalchannel

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import kotlin.math.min

/** Basic Material 3 dialog: 28dp corners, headline, body, text buttons on the end. */
object MgDialog {
    fun show(
        ctx: Context,
        s: Mg,
        title: String,
        body: String,
        confirmLabel: String,
        dismissLabel: String,
        onConfirm: () -> Unit,
    ) {
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = ctx.column().apply {
            background = rounded(s.surfaceContainerHigh, ctx.dpf(28f))
            setPadding(ctx.dp(24), ctx.dp(24), ctx.dp(24), ctx.dp(18))
        }
        box.addView(ctx.text(title, Ty.headlineSmall, s.onSurface), lp(MATCH, WRAP))
        box.addView(ctx.text(body, Ty.bodyMedium, s.onSurfaceVariant), lp(MATCH, WRAP).apply {
            topMargin = ctx.dp(16)
        })
        val buttons = ctx.row().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        buttons.addView(ctx.textButton(dismissLabel, s) { dialog.dismiss() })
        buttons.addView(ctx.textButton(confirmLabel, s) {
            dialog.dismiss()
            onConfirm()
        }, lp(WRAP, WRAP).apply { marginStart = ctx.dp(8) })
        box.addView(buttons, lp(MATCH, WRAP).apply { topMargin = ctx.dp(24) })
        dialog.setContentView(box)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val screen = ctx.resources.displayMetrics.widthPixels
            w.setLayout(min(ctx.dp(560), screen - ctx.dp(48)).coerceAtLeast(ctx.dp(280)), WRAP)
        }
        dialog.show()
        Overlays.track(dialog)
    }
}

/** Material 3 snackbar (inverse surface, 8dp corners) shown at the bottom of [host]. */
object MgSnackbar {
    private var current: View? = null

    /** [onMove] gets how far floating buttons should move up (px), then 0 when it hides. */
    fun show(host: FrameLayout, s: Mg, message: String, onMove: ((Int) -> Unit)? = null) {
        val ctx = host.context
        current?.let { host.removeView(it) }
        val bar = ctx.text(message, Ty.bodyMedium, s.inverseOnSurface).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = ctx.dp(48)
            setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(14))
            background = rounded(s.inverseSurface, ctx.dpf(8f))
            elevation = ctx.dpf(6f)
        }
        val params = flp(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(ctx.dp(12), 0, ctx.dp(12), ctx.dp(12)) }
        host.addView(bar, params)
        current = bar
        bar.alpha = 0f
        bar.scaleX = 0.8f
        bar.scaleY = 0.8f
        bar.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150).start()
        bar.post { onMove?.invoke(bar.height + ctx.dp(12)) }
        bar.postDelayed({
            bar.animate().alpha(0f).setDuration(75).withEndAction {
                host.removeView(bar)
                if (current === bar) {
                    current = null
                    onMove?.invoke(0)
                }
            }.start()
        }, 4000)
    }
}
