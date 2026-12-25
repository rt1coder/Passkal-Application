// Login v3: the same screens as before, with first name and family name limited to 15 letters.
// The old name V2LoginActivity points here through the manifest (activity-alias).
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.max

class V3LoginActivity : BaseActivity() {

    private companion object {
        const val WELCOME = 0
        const val NAME = 1
        const val KEY = 2
        const val CONFIRM = 3
        const val KEY_LOGIN = 4
        // v44: the Gmail check, between the name and the new key.
        const val EMAIL = 5
        const val CODE = 6
    }

    private var step = WELCOME
    private var key = ""
    private var firstName = ""
    private var lastName = ""

    private lateinit var backButton: View
    private lateinit var dotsRow: LinearLayout
    private var dots: List<View> = emptyList()
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var form: View
    private lateinit var bottomBar: LinearLayout
    private lateinit var bottomButton: PrimaryButton
    private lateinit var loading: LinearLayout

    private lateinit var steps: List<View>
    private lateinit var welcome: V2WelcomeStep
    private lateinit var name: V2NameStep
    private lateinit var keyStep: V2KeyStep
    private lateinit var confirm: V2ConfirmStep
    private lateinit var keyLogin: V2KeyLoginStep
    private lateinit var appealBox: V44AppealBox
    private var appealKey = ""
    private lateinit var emailStep: V44EmailStep
    private lateinit var codeStep: V44CodeStep
    private lateinit var emailCard: V44EmailCard

    /** Opened from the profile's "Add account": a second account joins the first one. */
    private var adding = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        adding = intent.getBooleanExtra("add_account", false)
        if (adding && !Session.canAdd(this)) {
            Toast.makeText(this, Tx6.accountLimit, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (Session.loggedIn(this) && !adding) {
            openHome()
            return
        }
        s = Mg.of(this)
        window.setBackgroundDrawable(ColorDrawable(s.surface))
        systemBars(s, s.surface, s.surface)
        setScreen(build())
        showStep(WELCOME, animate = false)
    }

    private fun build(): View {
        val frame = FrameLayout(this).apply { setBackgroundColor(s.surface) }
        val root = column()
        frame.addView(root, flp(MATCH, MATCH))

        // Top app bar: back arrow from the second step on.
        val bar = topBar(s.surface)
        backButton = iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { goBack() }
        bar.addView(backButton)
        bar.addView(View(this), lp(0, 1, 1f))
        // Language switch right on the login screen: English <-> العربية.
        val other = if (Lang.isArabic(this)) "en" else "ar"
        val langButton = row().apply {
            background = rippleRound(s.onSurface, dpf(20f))
            setPadding(dp(12), 0, dp(16), 0)
            isClickable = true
            setOnClickListener {
                Lang.set(this@V3LoginActivity, other)
                recreate()
            }
        }
        langButton.addView(icon(R.drawable.ic_language, s.onSurfaceVariant, 20))
        langButton.addView(text(if (other == "ar") Txt.languageArabic else Txt.languageEnglish, Ty.labelLarge, s.onSurfaceVariant, 1),
            lp(WRAP, WRAP).apply { marginStart = dp(8) })
        bar.addView(langButton, lp(WRAP, dp(40)).apply { marginEnd = dp(8) })
        root.addView(bar)

        // Centered, scrollable form, max 440dp wide.
        val scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        val center = FrameLayout(this)
        val formCol = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        form = formCol
        formCol.addView(View(this), lp(1, dp(24)))
        dotsRow = row()
        formCol.addView(dotsRow, lp(WRAP, WRAP))
        formCol.addView(View(this), lp(1, dp(28)))

        // v35: the new mark (the origami bird) above the name.
        formCol.addView(BirdLogo(this), lp(dp(92), dp(92)).apply { bottomMargin = dp(16) })
        title = text(Txt.passkalTitle, Ty.headlineMediumEmph, s.onSurface).apply { gravity = Gravity.CENTER }
        subtitle = text(Txt.passkalSubtitle, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }
        formCol.addView(title, lp(MATCH, WRAP))
        formCol.addView(subtitle, lp(MATCH, WRAP).apply { topMargin = dp(6) })

        welcome = V2WelcomeStep(this, s, onNext = { showStep(NAME, true) }, onLogin = { showStep(KEY_LOGIN, true) })
        name = V2NameStep(this, s) { first, last -> nameDone(first, last) }
        // First name and family name: 15 letters each, no hidden characters.
        name.first.input.filters = arrayOf(InvisibleFilter(), InputFilter.LengthFilter(Limits.PERSON_NAME))
        name.last.input.filters = arrayOf(InvisibleFilter(), InputFilter.LengthFilter(Limits.PERSON_NAME))
        keyStep = V2KeyStep(this, s) { copyKey() }
        // The key is shown only now: a red warning right under it.
        keyStep.addView(KeyWarning(this, s), 1, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        // v44: the hidden e-mail that proved this isn't a robot (only its fingerprint is kept).
        emailCard = V44EmailCard(this, s)
        keyStep.addView(emailCard, 2, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        emailStep = V44EmailStep(this, s) { email -> sendCode(email) }
        codeStep = V44CodeStep(this, s, onVerify = { code -> verifyCode(code) }, onResend = { resendCode() })
        confirm = V2ConfirmStep(this, s) { ok -> bottomButton.setActive(ok) }
        keyLogin = V2KeyLoginStep(this, s) { ok ->
            bottomButton.setActive(ok)
            if (::appealBox.isInitialized && keyLogin.key != appealKey) appealBox.hide()
        }
        // v44: "Appeal" under a banned key.
        appealBox = V44AppealBox(this, s)
        keyLogin.addView(appealBox, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        steps = listOf(welcome, name, keyStep, confirm, keyLogin, emailStep, codeStep)
        val host = FrameLayout(this)
        steps.forEach { host.addView(it, flp(MATCH, WRAP)) }
        formCol.addView(host, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        // Under the sign-in: the terms of use and the privacy policy (from the server, in the app's language).
        formCol.addView(privacyLine(s) { kind -> openLegal(kind) },
            lp(MATCH, WRAP).apply { topMargin = dp(20) })
        formCol.addView(View(this), lp(1, dp(24)))

        val max = dp(440)
        val screen = resources.displayMetrics.widthPixels
        center.addView(formCol, flp(if (screen > max) max else MATCH, WRAP, Gravity.CENTER))
        scroll.addView(center, ViewGroup.LayoutParams(MATCH, WRAP))
        root.addView(scroll, lp(MATCH, 0, 1f))

        // Bottom bar (confirm / key login): "Log in".
        bottomBar = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(s.surface)
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        bottomButton = PrimaryButton(this, s, Txt.logIn) { onBottomButton() }
        bottomButton.setActive(false)
        bottomBar.addView(bottomButton, lp(MATCH, dp(56)))
        root.addView(bottomBar, lp(MATCH, WRAP))

        // Full-screen loading (MonogramLoadingContained, 48dp) shown while logging in.
        loading = column().apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            isClickable = true
        }
        loading.addView(LoadingIndicator(this, s.onPrimaryContainer, s.primaryContainer), lp(dp(48), dp(48)))
        loading.addView(text(Txt.loggingIn, Ty.bodyMedium, s.onSurfaceVariant), lp(WRAP, WRAP).apply {
            topMargin = dp(16)
        })
        frame.addView(loading, flp(MATCH, MATCH))
        return frame
    }

    /** Dots: 6 for a new account (name, e-mail, code, key, confirm), 2 for "Log in with Passkal". */
    private fun dotCount() = if (step == KEY_LOGIN) 2 else 6

    private fun dotIndex() = if (step == KEY_LOGIN) 1 else order(step)

    private fun updateDots(animate: Boolean) {
        if (dots.size != dotCount()) {
            dotsRow.removeAllViews()
            val list = mutableListOf<View>()
            repeat(dotCount()) { i ->
                val dot = View(this)
                val wasActive = i == 0
                dot.background = rounded(if (wasActive) s.primary else s.outlineVariant, dpf(4f))
                dotsRow.addView(dot, lp(dp(if (wasActive) 24 else 8), dp(8)).apply { if (i > 0) marginStart = dp(6) })
                list += dot
            }
            dots = list
        }
        dots.forEachIndexed { i, dot ->
            val active = i == dotIndex()
            dot.background = rounded(if (active) s.primary else s.outlineVariant, dpf(4f))
            val target = dp(if (active) 24 else 8)
            val params = dot.layoutParams
            if (!animate || params.width == target) {
                params.width = target
                dot.layoutParams = params
            } else {
                ValueAnimator.ofInt(params.width, target).apply {
                    duration = 260
                    addUpdateListener {
                        params.width = it.animatedValue as Int
                        dot.layoutParams = params
                    }
                    start()
                }
            }
        }
    }

    private fun order(i: Int) = when (i) {
        KEY_LOGIN -> 1
        EMAIL -> 2
        CODE -> 3
        KEY -> 4
        CONFIRM -> 5
        else -> i
    }

    private fun showStep(target: Int, animate: Boolean) {
        val forward = order(target) > order(step) || (target == KEY_LOGIN && step == WELCOME)
        step = target
        backButton.visibility = if (step != WELCOME) View.VISIBLE else View.INVISIBLE
        bottomBar.visibility = if (step == CONFIRM || step == KEY_LOGIN) View.VISIBLE else View.GONE
        title.text = when (step) {
            WELCOME -> Txt.passkalTitle
            NAME -> Txt.nameTitle
            KEY -> Txt.keyTitle
            CONFIRM -> Txt.confirmTitle
            EMAIL -> Tx44.emailTitle
            CODE -> Tx44.codeTitle
            else -> Txt.loginKeyTitle
        }
        subtitle.text = when (step) {
            WELCOME -> Txt.passkalSubtitle
            NAME -> Txt.nameSubtitle
            KEY -> Txt.keySubtitle
            CONFIRM -> Txt.confirmSubtitle
            EMAIL -> Tx44.emailSubtitle
            CODE -> Tx44.codeSubtitle.replace("%s", "\u2066${SignupMail.masked}\u2069")
            else -> Txt.loginKeySubtitle
        }
        updateDots(animate)
        val show = steps[step]
        steps.forEach { it.visibility = if (it === show) View.VISIBLE else View.GONE }
        if (animate) {
            val dir = if (forward) 1 else -1
            show.alpha = 0f
            show.translationX = resources.displayMetrics.widthPixels / 6f * dir
            show.animate().alpha(1f).translationX(0f).setDuration(320)
                .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }
        hideKeyboard()
        if (step != CODE) codeStep.stop()
        when (step) {
            NAME -> name.first.focus()
            EMAIL -> {
                // v46: back from the code step (or after a new language): the same address, not a new start.
                if (emailStep.field.value.isEmpty() && SignupMail.email.isNotEmpty()) emailStep.field.setText(SignupMail.email)
                emailStep.start()
                emailStep.field.focus()
            }
            CODE -> codeStep.field.focus()
            CONFIRM -> {
                bottomButton.setActive(false)
                confirm.start(key)
            }
            KEY_LOGIN -> {
                bottomButton.setActive(false)
                keyLogin.start()
            }
        }
    }

    /** Name entered: the key already made for this name, or the Gmail check first (v44). */
    private fun nameDone(first: String, last: String) {
        if (key.isNotEmpty() && first == firstName && last == lastName) {
            showStep(KEY, true)
            return
        }
        firstName = first
        lastName = last
        if (!Backend.REMOTE || SignupMail.ticket.isNotEmpty()) createKey(first, last, name.button) else showStep(EMAIL, true)
    }

    /** v44: the e-mail is checked by the server, which sends the 12-digit code. */
    private fun sendCode(email: String) {
        // v46: a code already sent to this address on this phone: back to it, with the time it has left.
        // Only "Send a new code" sends another e-mail (the server checks this too).
        val left = SignupMail.liveFor(email)
        if (left > 0L) {
            showStep(CODE, true)
            codeStep.start(left)
            return
        }
        emailStep.button.setBusy(true)
        SignupMail.start(this, email) { r ->
            emailStep.button.setBusy(false)
            if (r.ok) {
                showStep(CODE, true)
                codeStep.start(r.data?.optLong("ttl", 120L) ?: 120L)
            } else {
                emailStep.showError(signupError(r))
            }
        }
    }

    private fun resendCode() {
        codeStep.button.setBusy(true)
        SignupMail.resend(this) { r ->
            codeStep.button.setBusy(false)
            when {
                r.ok -> codeStep.start(r.data?.optLong("ttl", 120L) ?: 120L)
                r.error == "signup_blocked" -> codeStep.blocked(signupError(r))
                r.error == "too_soon" -> codeStep.note(signupError(r))
                r.error == "code_expired" || r.error == "bad_session" -> {
                    showStep(EMAIL, true)
                    emailStep.showError(Tx44.emailRequired)
                }
                else -> snack(signupError(r))
            }
        }
    }

    private fun verifyCode(code: String) {
        hideKeyboard()
        codeStep.button.setBusy(true)
        SignupMail.verify(this, code) { r ->
            codeStep.button.setBusy(false)
            when {
                r.ok && SignupMail.ticket.isNotEmpty() -> {
                    codeStep.stop()
                    createKey(firstName, lastName, codeStep.button)
                }
                r.error == "bad_code" -> codeStep.wrong(Tx44.wrongCode)
                r.error == "signup_blocked" -> codeStep.blocked(signupError(r))
                r.error == "email_used" -> codeStep.blocked(Tx44.emailUsed)
                r.error == "code_expired" -> codeStep.wrong(Tx44.codeEnded)
                else -> snack(signupError(r))
            }
        }
    }

    private fun signupError(r: ApiResult): String {
        val until = r.data?.optLong("until", 0L) ?: 0L
        if (r.error == "signup_blocked" && until > 0L) return Tx44.blockedUntil(until)
        val wait = r.data?.optLong("wait", 0L) ?: 0L
        if (r.error == "too_soon" && wait > 0L) return Tx44.tooSoonIn.replace("%s", String.format(java.util.Locale.US, "%d:%02d", wait / 60, wait % 60))
        return Tx44.error(r.error)
    }

    /** Ask the key source (the server) for a new key: with the ticket from the right code. */
    private fun createKey(first: String, last: String, busy: PrimaryButton) {
        busy.setBusy(true)
        PasskalKey.source(this).create(first, last) { newKey, error ->
            busy.setBusy(false)
            if (newKey == null || !PasskalKey.isValid(newKey)) {
                if (error == Tx44.emailRequired || error == Tx44.emailUsed) {
                    SignupMail.ticket = ""
                    showStep(EMAIL, true)
                    emailStep.showError(error ?: Tx44.emailRequired)
                } else {
                    snack(error ?: Txt.saveFailed)
                }
                return@create
            }
            firstName = first
            lastName = last
            key = newKey
            keyStep.setKey(newKey)
            emailCard.show(SignupMail.masked)
            SignupMail.ticket = ""
            SignupMail.email = ""
            showStep(KEY, true)
        }
    }

    /** Copy, then go straight to the confirm step. */
    private fun copyKey() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Passkal key", key)
        if (Build.VERSION.SDK_INT >= 24) {
            // Hides the key from the Android 13+ clipboard preview.
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        cm.setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < 33) snack(Txt.keyCopied)
        window.decorView.postDelayed({ if (step == KEY) showStep(CONFIRM, true) }, 250)
    }

    private fun onBottomButton() {
        if (step == CONFIRM) {
            MgDialog.show(this, s, Txt.confirmDialogTitle, Txt.confirmDialogBody, Txt.confirm, Txt.cancel) {
                finishLogin(firstName, lastName, key)
            }
        } else if (step == KEY_LOGIN) {
            val typed = keyLogin.key
            hideKeyboard()
            bottomButton.setBusy(true)
            PasskalKey.source(this).find(typed) { account, error ->
                bottomButton.setBusy(false)
                if (account == null) {
                    when {
                        error == null -> keyLogin.showNotFound()
                        error.startsWith(BANNED_PREFIX) -> {
                            val msg = error.removePrefix(BANNED_PREFIX)
                            keyLogin.showBanned(msg)
                            // A banned key (not a banned phone) can appeal while the account waits its 3 days.
                            if (msg == Tx6.serverError("banned")) {
                                appealKey = typed
                                appealBox.show(typed)
                            }
                        }
                        else -> snack(error)
                    }
                } else {
                    finishLogin(account.firstName, account.lastName, account.key)
                }
            }
        }
    }

    /** Fades the form out, shows the contained loading shape, then opens the home screen. */
    private fun finishLogin(first: String, last: String, accountKey: String) {
        Session.save(this, first, last, accountKey)
        forgetKeyFromClipboard(accountKey)
        key = ""
        if (adding) PendingNote.set(Fmt2.format(Tx6.switchedTo, Session.displayName(this)))
        hideKeyboard()
        form.animate().alpha(0f).setDuration(150).start()
        bottomBar.animate().alpha(0f).setDuration(150).start()
        backButton.visibility = View.INVISIBLE
        loading.alpha = 0f
        loading.visibility = View.VISIBLE
        loading.fadeTo(1f, 200, 100)
        // v35: your channels come down while the loading shape shows: the list is ready the moment it opens
        // (opens as soon as they are here, and after 2.5 s at most on a slow network).
        var opened = false
        val go = Runnable { if (!opened && !isFinishing) { opened = true; openHome() } }
        if (Backend.REMOTE) {
            val t0 = android.os.SystemClock.uptimeMillis()
            Cloud.sync(this, force = true) { _ ->
                loading.postDelayed(go, (380L - (android.os.SystemClock.uptimeMillis() - t0)).coerceAtLeast(0L))
            }
            loading.postDelayed(go, 2500)
        } else {
            loading.postDelayed(go, 900)
        }
    }

    private fun goBack() {
        when (step) {
            WELCOME -> {}
            KEY_LOGIN -> showStep(WELCOME, true)
            EMAIL -> showStep(NAME, true)
            CODE -> showStep(EMAIL, true)
            KEY -> showStep(NAME, true)
            CONFIRM -> showStep(KEY, true)
            else -> showStep(step - 1, true)
        }
    }

    private fun openHome() {
        val i = Intent(this, V3HomeActivity::class.java)
        // A new account starts clean: the other account's screens close.
        if (adding) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(i)
        finish()
    }

    /** Once you're in, the key leaves the clipboard (other apps can read the clipboard). */
    private fun forgetKeyFromClipboard(accountKey: String) {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val now = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
            if (now != null && PasskalKey.clean(now) == accountKey) {
                if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        } catch (e: Throwable) { Watch.caught(e, "v3_Login.kt:352");
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::loading.isInitialized && loading.visibility == View.VISIBLE) return
        if (step != WELCOME) goBack() else super.onBackPressed()
    }
}

/** Step 1: "Enter your name" (new account) and, under it, "Log in with Passkal" (existing key). */


/** Red card under the new key: shown once, nobody can recover it, not even the Passkal team. */
class KeyWarning(ctx: Context, s: Mg) : LinearLayout(ctx) {
    init {
        orientation = HORIZONTAL
        background = rounded(s.errorContainer, ctx.dpf(16f))
        setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(14))
        addView(ctx.icon(R.drawable.ic_warning, s.onErrorContainer, 22), lp(ctx.dp(22), ctx.dp(22)))
        val texts = ctx.column()
        texts.addView(ctx.text(Tx6.keyWarningTitle, Ty.titleSmall, s.onErrorContainer).apply { style(Ty.titleSmall, s.onErrorContainer, weight = 600) })
        texts.addView(ctx.text(Tx6.keyWarningBody, Ty.bodyMedium, s.onErrorContainer).apply {
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setLineSpacing(ctx.dpf(2f), 1f)
        }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(4) })
        addView(texts, lp(0, WRAP, 1f).apply { marginStart = ctx.dp(12) })
    }
}
