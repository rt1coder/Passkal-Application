// Material 3 bottom sheet (slides up, 28dp top corners, drag handle, swipe down to close),
// a list-of-actions sheet built on it, and a small Material 3 popup menu.
package com.Passkalchannel

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow

open class MgSheet(val act: BaseActivity, private val heightFraction: Float? = null) {
    val s: Mg = act.s
    val dialog = Dialog(act)
    val panel = LinearLayout(act)
    val content = FrameLayout(act)
    private val root = FrameLayout(act)
    private var closing = false
    var onClosed: (() -> Unit)? = null

    init {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        Secure6.inherit(act, dialog.window)
        panel.orientation = LinearLayout.VERTICAL
        val r = act.dpf(28f)
        panel.background = rounded(s.surfaceContainerLow, r, r, 0f, 0f)
        panel.isClickable = true
        // Drag handle (32 x 4dp) - drag it down to close.
        val handleBox = FrameLayout(act)
        val handle = View(act).apply { background = rounded(alpha(s.onSurfaceVariant, 0.4f), act.dpf(2f)) }
        handleBox.addView(handle, flp(act.dp(32), act.dp(4), Gravity.CENTER))
        panel.addView(handleBox, lp(MATCH, act.dp(28)))
        dragToClose(handleBox)
        panel.addView(content, lp(MATCH, if (heightFraction != null) 0 else WRAP, if (heightFraction != null) 1f else 0f))
        // 1 or more = the whole screen (the window's own height, so nothing ends up under the bars).
        val h = heightFraction?.let { if (it >= 1f) MATCH else (act.resources.displayMetrics.heightPixels * it).toInt() } ?: WRAP
        root.addView(panel, flp(MATCH, h, Gravity.BOTTOM))
        root.setOnClickListener { close() }
        dialog.setContentView(root)
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                close()
                true
            } else {
                false
            }
        }
    }

    private fun dragToClose(target: View) {
        var startY = 0f
        target.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> startY = e.rawY
                MotionEvent.ACTION_MOVE -> panel.translationY = (e.rawY - startY).coerceAtLeast(0f)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (panel.translationY > panel.height * 0.25f) close()
                    else panel.animate().translationY(0f).setDuration(200).start()
                }
            }
            true
        }
    }

    open fun show() {
        dialog.show()
        Overlays.track(dialog)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(MATCH, MATCH)
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(0.32f)
            w.navigationBarColor = s.surfaceContainerLow
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        keepAboveKeyboard()
        panel.visibility = View.INVISIBLE
        panel.post {
            panel.translationY = panel.height.toFloat()
            panel.visibility = View.VISIBLE
            panel.animate().translationY(0f).setDuration(320).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }
    }

    private var wantH = 0

    /** The keyboard never covers the sheet's lower part, and a tall sheet never grows out of the top of the screen. */
    private fun keepAboveKeyboard() {
        val lpP = panel.layoutParams as? FrameLayout.LayoutParams ?: return
        wantH = lpP.height
        if (wantH <= 0) return
        val r = android.graphics.Rect()
        val loc = IntArray(2)
        root.viewTreeObserver.addOnGlobalLayoutListener {
            try {
                root.getWindowVisibleDisplayFrame(r)
                root.getLocationOnScreen(loc)
                val over = maxOf(0, loc[1] + root.height - r.bottom - root.paddingBottom)
                val pad = if (over > act.dp(80)) over else 0
                if (pad != root.paddingBottom) root.setPadding(0, 0, 0, pad)
                val avail = root.height - root.paddingBottom - act.dp(24)
                val h = if (avail in 1 until wantH) avail else wantH
                if (lpP.height != h) {
                    lpP.height = h
                    panel.layoutParams = lpP
                }
            } catch (e: Throwable) { Watch.caught(e, "v2_Sheet.kt:kb") }
        }
    }

    fun close() {
        if (closing) return
        closing = true
        panel.animate().translationY(panel.height.toFloat()).setDuration(220)
            .setInterpolator(PathInterpolator(0.3f, 0f, 1f, 1f))
            .withEndAction {
                try {
                    dialog.dismiss()
                } catch (e: Throwable) { Watch.caught(e, "v2_Sheet.kt:96");
                }
                onClosed?.invoke()
            }.start()
    }
}

class SheetAction(val label: String, val icon: Int, val danger: Boolean = false, val onClick: () -> Unit)

/** A bottom sheet with a title and a list of actions (icon + label). */
class ActionSheet(act: BaseActivity, title: String?, actions: List<SheetAction>) : MgSheet(act) {
    init {
        val col = act.column().apply { setPadding(0, 0, 0, act.dp(16)) }
        if (!title.isNullOrEmpty()) {
            col.addView(act.text(title, Ty.titleMedium, s.onSurface, 2).apply {
                setPadding(act.dp(24), 0, act.dp(24), act.dp(8))
            }, lp(MATCH, WRAP))
        }
        actions.forEach { a ->
            val color = if (a.danger) s.error else s.onSurface
            val r = act.row().apply {
                setPadding(act.dp(24), 0, act.dp(24), 0)
                minimumHeight = act.dp(56)
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener {
                    close()
                    a.onClick()
                }
            }
            r.addView(IconBox.make(act, s, a.icon, if (a.danger) s.error else s.primary, IconBox.ROW, IconBox.ICON))
            r.addView(act.text(a.label, Ty.bodyLarge, color, 1), lp(0, WRAP, 1f).apply { marginStart = act.dp(14) })
            col.addView(r, lp(MATCH, WRAP))
        }
        content.addView(col, flp(MATCH, WRAP))
    }
}

/** Material 3 menu anchored to a view (e.g. the ⋮ button): fades and grows from the corner. */
object MgMenu {
    fun show(anchor: View, s: Mg, items: List<SheetAction>, dark: Boolean = false) {
        val ctx = anchor.context
        val bg = if (dark) 0xFF2B2B2B.toInt() else s.surfaceContainer
        val fg = if (dark) Color.WHITE else s.onSurface
        val box = ctx.column().apply {
            background = rounded(bg, ctx.dpf(12f))
            elevation = ctx.dpf(6f)
            setPadding(0, ctx.dp(8), 0, ctx.dp(8))
            minimumWidth = ctx.dp(200)
        }
        val popup = PopupWindow(box, WRAP, WRAP, true)
        items.forEach { a ->
            val r = ctx.row().apply {
                setPadding(ctx.dp(12), ctx.dp(4), ctx.dp(24), ctx.dp(4))
                minimumHeight = ctx.dp(48)
                background = rippleRect(fg)
                isClickable = true
                setOnClickListener {
                    popup.dismiss()
                    a.onClick()
                }
            }
            r.addView(IconBox.make(ctx, s, a.icon, if (a.danger) s.error else if (dark) Color.WHITE else s.primary, IconBox.ROW, IconBox.ICON))
            r.addView(ctx.text(a.label, Ty.bodyLarge, if (a.danger) s.error else fg, 1), lp(WRAP, WRAP).apply {
                marginStart = ctx.dp(12)
            })
            box.addView(r, lp(MATCH, WRAP))
        }
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        popup.elevation = ctx.dpf(6f)
        popup.isOutsideTouchable = true
        box.alpha = 0f
        box.scaleX = 0.85f
        box.scaleY = 0.85f
        popup.showAsDropDown(anchor, 0, -anchor.height / 2, Gravity.END)
        Overlays.track(popup)
        box.post {
            box.pivotX = if (box.layoutDirection == View.LAYOUT_DIRECTION_RTL) 0f else box.width.toFloat()
            box.pivotY = 0f
            box.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            box.fadeTo(1f, 120)
        }
    }
}
