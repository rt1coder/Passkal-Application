// v8 Delete account (Settings): two steps. 1) Why? (one reason, required — kept on the server
// with the country, to learn why people leave). 2) A red warning, "I understand", then delete.
package com.Passkalchannel

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class V8DeleteAccountActivity : V3Activity() {
    private val reasons = listOf(
        "no_need" to Tx6.del_no_need, "tech_issues" to Tx6.del_tech_issues, "expectations" to Tx6.del_expectations,
        "hard_to_use" to Tx6.del_hard_to_use, "uncomfortable" to Tx6.del_uncomfortable, "privacy" to Tx6.del_privacy,
        "bad_experience" to Tx6.del_bad_experience, "better_app" to Tx6.del_better_app, "no_benefit" to Tx6.del_no_benefit,
        "notifications" to Tx6.del_notifications, "account_issues" to Tx6.del_account_issues, "personal" to Tx6.del_personal,
    )
    private var reason = ""
    private var step = 1
    private var understood = false
    private var deleting = false
    private lateinit var pages: FrameLayout
    private lateinit var stepText: TextView
    private var page: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Session.loggedIn(this)) {
            finish()
            return
        }
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { goBack() })
        val titles = column()
        titles.addView(text(Tx6.deleteAccount, Ty.titleLarge, s.onSurface, 1))
        stepText = text("", Ty.bodySmall, s.onSurfaceVariant, 1)
        titles.addView(stepText)
        bar.addView(titles, lp(0, WRAP, 1f))
        root.addView(bar)
        pages = FrameLayout(this)
        root.addView(pages, lp(MATCH, 0, 1f))
        setScreen(root)
        show(reasonsPage(), forward = true, animate = false)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBack()

    private fun goBack() {
        if (deleting) return
        if (step == 2) {
            step = 1
            show(reasonsPage(), forward = false, animate = true)
        } else {
            finish()
        }
    }

    private fun show(next: View, forward: Boolean, animate: Boolean) {
        stepText.text = String.format(java.util.Locale.US, Tx6.delStep, step)
        val old = page
        page = next
        pages.addView(next, flp(MATCH, MATCH))
        if (!animate || old == null) {
            old?.let { pages.removeView(it) }
            return
        }
        val w = pages.width.toFloat().coerceAtLeast(dpf(300f))
        val dir = (if (forward) 1f else -1f) * (if (isRtl3()) -1f else 1f)
        next.translationX = w * 0.3f * dir
        next.alpha = 0f
        next.animate().translationX(0f).alpha(1f).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        old.animate().translationX(-w * 0.3f * dir).alpha(0f).setDuration(200).withEndAction { pages.removeView(old) }.start()
    }

    /* ---------- step 1: why ---------- */

    private fun reasonsPage(): View {
        val frame = column()
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(dp(16), dp(8), dp(16), dp(16)) }
        col.addView(text(Tx6.delWhy, Ty.titleMedium, s.onSurface).apply {
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setPadding(dp(8), 0, dp(8), dp(12))
        }, lp(MATCH, WRAP))
        val c = card(s)
        val dots = ArrayList<Pair<String, RadioDot>>()
        reasons.forEachIndexed { i, (id, label) ->
            if (i > 0) c.addView(View(this).apply { setBackgroundColor(alpha(s.outlineVariant, 0.4f)) }, lp(MATCH, dp(1)).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
            })
            val dot = RadioDot(this, s)
            dot.set(id == reason, false)
            dots.add(id to dot)
            val r = row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                minimumHeight = dp(52)
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener {
                    reason = id
                    dots.forEach { (rid, d) -> d.set(rid == id, true) }
                }
            }
            r.addView(text(label, Ty.bodyLarge, s.onSurface).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }, lp(0, WRAP, 1f))
            r.addView(dot, lp(dp(20), dp(20)).apply { marginStart = dp(16) })
            c.addView(r, lp(MATCH, WRAP))
        }
        col.addView(c, lp(MATCH, WRAP))
        scroll.addView(col)
        frame.addView(scroll, lp(MATCH, 0, 1f))
        val go = PrimaryButton(this, s, Tx6.delContinue) {
            if (reason.isEmpty()) {
                errorNote(Tx6.delChoose)
                return@PrimaryButton
            }
            step = 2
            understood = false
            show(warningPage(), forward = true, animate = true)
        }
        frame.addView(go, lp(MATCH, dp(52)).apply { setMargins(dp(16), dp(8), dp(16), dp(16)) })
        return frame
    }

    /* ---------- step 2: are you sure? ---------- */

    private fun warningPage(): View {
        val frame = column()
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(dp(16), dp(8), dp(16), dp(16)) }
        val warn = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(s.errorContainer, dpf(24f))
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        val badge = FrameLayout(this).apply { background = rounded(alpha(s.error, 0.18f), dpf(19f)) }
        badge.addView(icon(R.drawable.ic_warning, s.error, 32), flp(dp(32), dp(32), Gravity.CENTER))
        warn.addView(badge, lp(dp(64), dp(64)))
        warn.addView(text(Tx6.delSure, Ty.titleMedium, s.onErrorContainer).apply {
            style(Ty.titleMedium, s.onErrorContainer, weight = 600)
            gravity = Gravity.CENTER
        }, lp(MATCH, WRAP).apply { topMargin = dp(16) })
        warn.addView(text(Tx6.delWarn, Ty.bodyMedium, s.onErrorContainer).apply {
            gravity = Gravity.CENTER
            setLineSpacing(dpf(2f), 1f)
        }, lp(MATCH, WRAP).apply { topMargin = dp(8) })
        col.addView(warn, lp(MATCH, WRAP))
        // The badge pops in.
        badge.scaleX = 0.4f
        badge.scaleY = 0.4f
        badge.alpha = 0f
        badge.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(120).setDuration(380)
            .setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()

        val dot = RadioDot(this, s)
        val confirm = DangerButton(this, s, Tx6.deleteForever) { deleteNow(it) }
        confirm.setActive(false)
        val agree = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(8), dp(12))
            background = rippleRound(s.onSurface, dpf(12f))
            isClickable = true
            setOnClickListener {
                understood = !understood
                dot.set(understood, true)
                confirm.setActive(understood)
            }
        }
        agree.addView(dot, lp(dp(20), dp(20)))
        agree.addView(text(Tx6.delUnderstand, Ty.bodyLarge, s.onSurface).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG },
            lp(0, WRAP, 1f).apply { marginStart = dp(12) })
        col.addView(agree, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        scroll.addView(col)
        frame.addView(scroll, lp(MATCH, 0, 1f))
        frame.addView(confirm, lp(MATCH, dp(52)).apply { setMargins(dp(16), dp(8), dp(16), dp(16)) })
        return frame
    }

    private fun deleteNow(btn: DangerButton) {
        if (!understood || reason.isEmpty() || deleting) return
        deleting = true
        btn.setBusy(true)
        Cloud.deleteAccount(this, reason) { err ->
            if (err != null) {
                deleting = false
                btn.setBusy(false)
                errorNote(Cloud.message(err))
                return@deleteAccount
            }
            Session.logOut(this)
            Demo.reset()
            startActivity(Intent(this, V3LoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
    }
}

/** Red full-width button (deleting things). Dim and inactive until [setActive] true. */
class DangerButton(ctx: Context, private val s: Mg, label: String, private val onClick: (DangerButton) -> Unit) : FrameLayout(ctx) {
    // Strong red with white text (light), deep red with light text (dark).
    private val fg = if (s.dark) s.onErrorContainer else android.graphics.Color.WHITE
    private val bg = if (s.dark) s.errorContainer else s.error
    private val labelView = ctx.text(label, Ty.labelLarge, fg)
    private val spinner = LoadingIndicator(ctx, fg)
    private var active = true
    private var busy = false

    init {
        background = rounded(bg, ctx.dpf(26f))
        foreground = rippleRound(fg, ctx.dpf(26f))
        labelView.gravity = Gravity.CENTER
        addView(labelView, flp(MATCH, MATCH))
        spinner.visibility = View.GONE
        addView(spinner, flp(ctx.dp(20), ctx.dp(20), Gravity.CENTER))
        setOnClickListener { if (active && !busy) onClick(this) }
    }

    fun setActive(v: Boolean) {
        active = v
        animate().alpha(if (v) 1f else 0.38f).setDuration(160).start()
    }

    fun setBusy(v: Boolean) {
        busy = v
        labelView.visibility = if (v) View.INVISIBLE else View.VISIBLE
        spinner.visibility = if (v) View.VISIBLE else View.GONE
    }
}
