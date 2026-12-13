// Floating button (bottom end) that opens a Material 3 Expressive FAB menu with animated items.
package com.Passkalchannel

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView

class FabItem(val label: String, val icon: Int, val onClick: () -> Unit)

/**
 * Full-screen overlay: a 56dp round FAB (primaryContainer) that turns into a close button
 * (primary, icon rotated 45°) and lifts its menu items above it one after another.
 */
class FabMenu(ctx: Context, private val s: Mg, items: List<FabItem>) : FrameLayout(ctx) {
    private val catcher = View(ctx)
    private val list = ctx.column()
    private val fab = FrameLayout(ctx)
    private val fabIcon = ImageView(ctx)
    private val itemViews = mutableListOf<View>()
    var open = false
        private set

    init {
        clipChildren = false
        // Taps outside the menu close it.
        catcher.setOnClickListener { close() }
        catcher.isClickable = false
        addView(catcher, flp(MATCH, MATCH))

        list.gravity = Gravity.END
        list.clipChildren = false
        items.forEachIndexed { i, item ->
            val v = itemView(item)
            list.addView(v, lp(WRAP, ctx.dp(56)).apply {
                gravity = Gravity.END
                if (i > 0) topMargin = ctx.dp(4)
            })
            v.visibility = View.INVISIBLE
            itemViews += v
        }
        list.visibility = View.INVISIBLE
        addView(list, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = ctx.dp(16)
            bottomMargin = ctx.dp(16 + 56 + 8)
        })

        fab.background = rippleRound(s.onPrimaryContainer, ctx.dpf(28f), s.primaryContainer)
        fab.elevation = ctx.dpf(6f)
        fab.isClickable = true
        fab.contentDescription = Str.newChannel
        fab.setOnClickListener { if (open) close() else expand() }
        fabIcon.setImageResource(R.drawable.ic_add)
        fabIcon.imageTintList = ColorStateList.valueOf(s.onPrimaryContainer)
        fab.addView(fabIcon, flp(ctx.dp(24), ctx.dp(24), Gravity.CENTER))
        addView(fab, flp(ctx.dp(56), ctx.dp(56), Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = ctx.dp(16)
            bottomMargin = ctx.dp(16)
        })
    }

    private fun itemView(item: FabItem): View {
        val ctx = context
        val pill = ctx.row().apply {
            background = rippleRound(s.onPrimaryContainer, ctx.dpf(28f), s.primaryContainer)
            elevation = ctx.dpf(3f)
            setPadding(ctx.dp(16), 0, ctx.dp(20), 0)
            isClickable = true
            setOnClickListener {
                close()
                item.onClick()
            }
        }
        pill.addView(ctx.icon(item.icon, s.onPrimaryContainer, 24))
        pill.addView(ctx.text(item.label, Ty.titleMedium, s.onPrimaryContainer, 1), lp(WRAP, WRAP).apply {
            marginStart = ctx.dp(8)
        })
        return pill
    }

    /** Moves the FAB and its menu up (e.g. above a snackbar). */
    fun lift(px: Int) {
        val y = -px.toFloat()
        fab.animate().translationY(y).setDuration(200).start()
        list.animate().translationY(y).setDuration(200).start()
    }

    fun expand() {
        if (open) return
        open = true
        catcher.isClickable = true
        morph(true)
        list.visibility = View.VISIBLE
        // Items closest to the FAB come in first.
        itemViews.asReversed().forEachIndexed { i, v ->
            v.visibility = View.VISIBLE
            v.pivotX = v.width.toFloat()
            v.pivotY = v.height / 2f
            v.alpha = 0f
            v.scaleX = 0.6f
            v.scaleY = 0.6f
            v.translationY = context.dpf(16f)
            v.animate().scaleX(1f).scaleY(1f).translationY(0f)
                .setStartDelay(40L * i).setDuration(320)
                .setInterpolator(OvershootInterpolator(1.6f)).start()
            v.fadeTo(1f, 160, 40L * i)
        }
    }

    fun close() {
        if (!open) return
        open = false
        catcher.isClickable = false
        morph(false)
        itemViews.forEach { v ->
            v.animate().alpha(0f).scaleX(0.8f).scaleY(0.8f).translationY(context.dpf(8f))
                .setStartDelay(0).setDuration(140).setInterpolator(PathInterpolator(0.3f, 0f, 1f, 1f))
                .withEndAction { if (!open) v.visibility = View.INVISIBLE }
                .start()
        }
        list.postDelayed({ if (!open) list.visibility = View.INVISIBLE }, 150)
    }

    /** FAB colour primaryContainer <-> primary, icon + -> × (45° turn). */
    private fun morph(toOpen: Boolean) {
        val fromBg = if (toOpen) s.primaryContainer else s.primary
        val toBg = if (toOpen) s.primary else s.primaryContainer
        val fromFg = if (toOpen) s.onPrimaryContainer else s.onPrimary
        val toFg = if (toOpen) s.onPrimary else s.onPrimaryContainer
        val evaluator = ArgbEvaluator()
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220
            addUpdateListener {
                val t = it.animatedValue as Float
                val bg = evaluator.evaluate(t, fromBg, toBg) as Int
                val fg = evaluator.evaluate(t, fromFg, toFg) as Int
                fab.background = rippleRound(fg, context.dpf(28f), bg)
                fabIcon.imageTintList = ColorStateList.valueOf(fg)
            }
            start()
        }
        fabIcon.animate().rotation(if (toOpen) 45f else 0f).setDuration(260)
            .setInterpolator(OvershootInterpolator(1.5f)).start()
        fab.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).withEndAction {
            fab.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(OvershootInterpolator(2f)).start()
        }.start()
    }
}
