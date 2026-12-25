package com.Passkalchannel

import android.animation.ObjectAnimator
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/** v65: what a report on a private channel means, with small moving icons. */
class PrivacyLearnSheet(private val a: BaseActivity) : MgSheet(a, 0.85f) {
    init {
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        val col = a.column().apply { setPadding(a.dp(24), a.dp(8), a.dp(24), a.dp(28)) }
        val hero = FrameLayout(a)
        val ring = FrameLayout(a).apply { background = oval(alpha(s.accent, 0.14f)) }
        hero.addView(ring, flp(a.dp(120), a.dp(120), Gravity.CENTER))
        val shield = SvgIcon(a, Icons35.SHIELD, s.accent)
        hero.addView(shield, flp(a.dp(60), a.dp(60), Gravity.CENTER))
        val lockDot = FrameLayout(a).apply { background = oval(s.surface) }
        lockDot.addView(SvgIcon(a, Icons20.LOCK, s.primary), flp(a.dp(18), a.dp(18), Gravity.CENTER))
        hero.addView(lockDot, flp(a.dp(34), a.dp(34), Gravity.CENTER).apply { topMargin = a.dp(34); marginStart = a.dp(46) })
        col.addView(hero, lp(MATCH, a.dp(130)))
        col.addView(a.text(Tx65.learnTitle, Ty.titleLarge, s.onSurface, 3).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })

        val points = listOf(
            Triple(Icons20.LOCK, Tx65.learnP1Title, Tx65.learnP1),
            Triple(Icons20.EYE, Tx65.learnP2Title, Tx65.learnP2),
            Triple(Icons20.VIDEO, Tx65.learnP3Title, Tx65.learnP3),
            Triple(Icons35.SHIELD, Tx65.learnP4Title, Tx65.learnP4),
        )
        val rows = ArrayList<View>()
        points.forEach { (svg, title, body) ->
            val r = a.row().apply {
                background = rounded(s.surfaceContainerHigh, a.dpf(18f))
                setPadding(a.dp(14), a.dp(14), a.dp(14), a.dp(14))
                alpha = 0f
                translationY = a.dpf(18f)
            }
            val dot = FrameLayout(a).apply { background = oval(alpha(s.accent, 0.16f)) }
            dot.addView(SvgIcon(a, svg, s.accent), flp(a.dp(20), a.dp(20), Gravity.CENTER))
            r.addView(dot, lp(a.dp(40), a.dp(40)))
            val t = a.column()
            t.addView(a.text(title, Ty.titleSmall, s.onSurface))
            t.addView(a.text(body, Ty.bodyMedium, s.onSurfaceVariant), lp(MATCH, WRAP).apply { topMargin = a.dp(2) })
            r.addView(t, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
            col.addView(r, lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
            rows.add(r)
        }
        col.addView(PrimaryButton(a, s, Tx65.learnClose) { close() }, lp(MATCH, WRAP).apply { topMargin = a.dp(18) })
        scroll.addView(col)
        content.addView(scroll)

        hero.post {
            ObjectAnimator.ofFloat(shield, "scaleX", 0.6f, 1f).apply { duration = 500; interpolator = OvershootInterpolator(2f); start() }
            ObjectAnimator.ofFloat(shield, "scaleY", 0.6f, 1f).apply { duration = 500; interpolator = OvershootInterpolator(2f); start() }
            ObjectAnimator.ofFloat(ring, "scaleX", 0.9f, 1.12f).apply { duration = 1400; repeatMode = ObjectAnimator.REVERSE; repeatCount = ObjectAnimator.INFINITE; start() }
            ObjectAnimator.ofFloat(ring, "scaleY", 0.9f, 1.12f).apply { duration = 1400; repeatMode = ObjectAnimator.REVERSE; repeatCount = ObjectAnimator.INFINITE; start() }
            lockDot.alpha = 0f
            lockDot.animate().alpha(1f).setStartDelay(350).setDuration(300).start()
            rows.forEachIndexed { i, v -> v.animate().alpha(1f).translationY(0f).setStartDelay(250L + i * 140L).setDuration(380).start() }
        }
    }
}
