// v6 Help: frequently asked questions + problems and their fixes. Each card opens in place with a
// smooth height change and a turning arrow; the cards rise in one after another.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

class V6HelpActivity : V3Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreen(build())
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(Tx6.helpRow, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        root.addView(bar)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(dp(16), dp(4), dp(16), dp(32)) }
        val blocks = ArrayList<View>()

        val faq = listOf(
            Tx6.faq1q to Tx6.faq1a, Tx6.faq2q to Tx6.faq2a, Tx6.faq3q to Tx6.faq3a, Tx6.faq4q to Tx6.faq4a,
            Tx6.faq5q to Tx6.faq5a, Tx6.faq6q to Tx6.faq6a, Tx6.faq7q to Tx6.faq7a, Tx6.faq8q to Tx6.faq8a,
            Tx6.faq9q to Tx6.faq9a, Tx6.faq10q to Tx6.faq10a, Tx6.faq11q to Tx6.faq11a, Tx6.faq12q to Tx6.faq12a, Tx6.faq13q to Tx6.faq13a,
            // v35: the same answers as the privacy policy and the terms.
            Tx35.faq14q to Tx35.faq14a, Tx35.faq15q to Tx35.faq15a, Tx35.faq16q to Tx35.faq16a, Tx35.faq17q to Tx35.faq17a, Tx35.faq18q to Tx35.faq18a, Tx35.faq19q to Tx35.faq19a,
        )
        val problems = listOf(
            Tx6.p1q to Tx6.p1a, Tx6.p2q to Tx6.p2a, Tx6.p3q to Tx6.p3a, Tx6.p4q to Tx6.p4a,
            Tx6.p5q to Tx6.p5a, Tx6.p6q to Tx6.p6a, Tx6.p7q to Tx6.p7a, Tx6.p8q to Tx6.p8a,
        )
        listOf(Triple(Tx6.faq, R.drawable.ic_help, faq), Triple(Tx6.problems, R.drawable.ic_build, problems)).forEach { (head, icon, items) ->
            val h = row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(20), dp(8), dp(10))
            }
            h.addView(icon(icon, s.primary, 20))
            h.addView(text(head, Ty.titleSmall, s.primary, 1), lp(WRAP, WRAP).apply { marginStart = dp(10) })
            col.addView(h, lp(MATCH, WRAP))
            blocks.add(h)
            val c = card(s)
            items.forEachIndexed { i, (q, a) ->
                if (i > 0) c.addView(View(this).apply { setBackgroundColor(alpha(s.outlineVariant, 0.4f)) }, lp(MATCH, dp(1)).apply {
                    marginStart = dp(16)
                    marginEnd = dp(16)
                })
                c.addView(HelpItem(this, s, q, a), lp(MATCH, WRAP))
            }
            col.addView(c, lp(MATCH, WRAP))
            blocks.add(c)
        }
        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        blocks.forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = dpf(16f)
            v.animate().alpha(1f).translationY(0f).setStartDelay(i * 60L).setDuration(300).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }
        return root
    }
}

/** Question row; tap to open the answer below it (height grows, arrow turns), tap again to close. */
class HelpItem(ctx: Context, private val s: Mg, question: String, answer: String) : LinearLayout(ctx) {
    private val arrow = ctx.icon(R.drawable.ic_keyboard_arrow_down, s.onSurfaceVariant, 22)
    private val body = FrameLayout(ctx)
    private val answerText = ctx.text(answer, Ty.bodyMedium, s.onSurfaceVariant)
    private var open = false
    private var anim: ValueAnimator? = null

    init {
        orientation = VERTICAL
        val head = ctx.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(12), ctx.dp(14))
            minimumHeight = ctx.dp(56)
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { toggle() }
        }
        head.addView(ctx.text(question, Ty.bodyLarge, s.onSurface), lp(0, WRAP, 1f))
        head.addView(arrow, lp(ctx.dp(22), ctx.dp(22)).apply { marginStart = ctx.dp(12) })
        addView(head, lp(MATCH, WRAP))
        answerText.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        answerText.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        answerText.setLineSpacing(ctx.dpf(2f), 1f)
        body.addView(answerText, flp(MATCH, WRAP).apply { setMargins(ctx.dp(16), 0, ctx.dp(16), ctx.dp(16)) })
        body.visibility = View.GONE
        addView(body, lp(MATCH, WRAP))
    }

    private fun toggle() {
        open = !open
        anim?.cancel()
        arrow.animate().rotation(if (open) 180f else 0f).setDuration(240).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        val w = width.coerceAtLeast(1)
        body.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val full = body.measuredHeight
        val from = if (body.visibility == View.VISIBLE) body.height else 0
        val to = if (open) full else 0
        body.visibility = View.VISIBLE
        if (open && from == 0) answerText.alpha = 0f
        answerText.animate().alpha(if (open) 1f else 0f).setDuration(if (open) 260 else 140).start()
        anim = ValueAnimator.ofInt(from, to).apply {
            duration = 260
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener {
                body.layoutParams = body.layoutParams.apply { height = it.animatedValue as Int }
                body.requestLayout()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    if (!open) body.visibility = View.GONE
                    body.layoutParams = body.layoutParams.apply { height = if (open) WRAP else 0 }
                }
            })
            start()
        }
    }
}
