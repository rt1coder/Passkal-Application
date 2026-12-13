// Home empty state, like Monogram's FolderEmptyState: 96dp badge (32dp corners), title, body, entrance motion.
package com.Passkalchannel

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

class EmptyState(ctx: Context, private val s: Mg) : LinearLayout(ctx) {
    private val badge = FrameLayout(ctx)
    private val badgeIcon = ImageView(ctx)
    private val texts = ctx.column()
    private val title = ctx.text("", Ty.titleMedium, s.onSurface)
    private val body = ctx.text("", Ty.bodyMedium, s.onSurfaceVariant)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(ctx.dp(32), ctx.dp(24), ctx.dp(32), ctx.dp(24))

        badge.background = rounded(s.secondaryContainer, ctx.dpf(32f))
        badgeIcon.imageTintList = ColorStateList.valueOf(s.onSecondaryContainer)
        badge.addView(badgeIcon, flp(ctx.dp(40), ctx.dp(40), Gravity.CENTER))
        addView(badge, lp(ctx.dp(96), ctx.dp(96)))

        texts.gravity = Gravity.CENTER_HORIZONTAL
        title.gravity = Gravity.CENTER
        body.gravity = Gravity.CENTER
        texts.addView(title, lp(WRAP, WRAP))
        texts.addView(body, lp(WRAP, WRAP).apply { topMargin = ctx.dp(6) })
        addView(texts, lp(MATCH, WRAP).apply { topMargin = ctx.dp(20) })
    }

    /** [searching] switches to the "no results" text and icon. */
    fun show(searching: Boolean) {
        badgeIcon.setImageResource(if (searching) R.drawable.ic_search_off else R.drawable.ic_forum)
        title.text = if (searching) Str.searchEmptyTitle else Str.emptyTitle
        body.text = if (searching) Str.searchEmptyBody else Str.emptyBody
        val wasVisible = visibility == View.VISIBLE
        visibility = View.VISIBLE
        if (wasVisible) return
        // Badge: scale 0.82 -> 1 with a springy overshoot, fade in 180ms.
        badge.scaleX = 0.82f
        badge.scaleY = 0.82f
        badge.alpha = 0f
        badge.animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(OvershootInterpolator(2.2f)).start()
        badge.fadeTo(1f, 180)
        // Text: fade in after 60ms and rise 14dp.
        texts.alpha = 0f
        texts.translationY = context.dpf(14f)
        texts.animate().translationY(0f).setStartDelay(60).setDuration(320)
            .setInterpolator(OvershootInterpolator(1.4f)).start()
        texts.fadeTo(1f, 220, 60)
    }

    fun hide() {
        visibility = View.GONE
    }
}
