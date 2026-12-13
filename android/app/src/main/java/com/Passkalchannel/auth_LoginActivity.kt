// Screen: Passkal login, same layout and motion as Monogram's AuthScreen.
// New account: welcome -> name -> key -> confirm.   Existing key: welcome -> "Log in with Passkal".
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
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.max

class LoginActivity : AppCompatActivity() {

    private companion object {
        const val WELCOME = 0
        const val NAME = 1
        const val KEY = 2
        const val CONFIRM = 3
        const val KEY_LOGIN = 4
    }

    private lateinit var s: Mg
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
    private lateinit var welcome: WelcomeStep
    private lateinit var name: NameStep
    private lateinit var keyStep: KeyStep
    private lateinit var confirm: ConfirmStep
    private lateinit var keyLogin: KeyLoginStep

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        if (Session.loggedIn(this)) {
            openHome()
            return
        }
        s = Mg.of(this)
        window.setBackgroundDrawable(ColorDrawable(s.surface))
        systemBars(s, s.surface, s.surface)
        setContentView(build())
        showStep(WELCOME, animate = false)
    }

    private fun build(): View {
        val frame = FrameLayout(this).apply { setBackgroundColor(s.surface) }
        val root = column()
        frame.addView(root, flp(MATCH, MATCH))

        // Top app bar: back arrow from the second step on.
        val bar = topBar(s.surface)
        backButton = iconButton(R.drawable.ic_arrow_back, s.onSurface, Str.back) { goBack() }
        bar.addView(backButton)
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

        title = text(Str.passkalTitle, Ty.headlineMediumEmph, s.onSurface).apply { gravity = Gravity.CENTER }
        subtitle = text(Str.passkalSubtitle, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }
        formCol.addView(title, lp(MATCH, WRAP))
        formCol.addView(subtitle, lp(MATCH, WRAP).apply { topMargin = dp(6) })

        welcome = WelcomeStep(this, s, onNext = { showStep(NAME, true) }, onLogin = { showStep(KEY_LOGIN, true) })
        name = NameStep(this, s) { first, last -> createKey(first, last) }
        keyStep = KeyStep(this, s) { copyKey() }
        confirm = ConfirmStep(this, s) { ok -> bottomButton.setActive(ok) }
        keyLogin = KeyLoginStep(this, s) { ok -> bottomButton.setActive(ok) }
        steps = listOf(welcome, name, keyStep, confirm, keyLogin)
        val host = FrameLayout(this)
        steps.forEach { host.addView(it, flp(MATCH, WRAP)) }
        formCol.addView(host, lp(MATCH, WRAP).apply { topMargin = dp(12) })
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
        bottomButton = PrimaryButton(this, s, Str.logIn) { onBottomButton() }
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
        loading.addView(text(Str.loggingIn, Ty.bodyMedium, s.onSurfaceVariant), lp(WRAP, WRAP).apply {
            topMargin = dp(16)
        })
        frame.addView(loading, flp(MATCH, MATCH))
        return frame
    }

    /** Dots: 4 for a new account, 2 for "Log in with Passkal". */
    private fun dotCount() = if (step == KEY_LOGIN) 2 else 4

    private fun dotIndex() = if (step == KEY_LOGIN) 1 else step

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

    private fun order(i: Int) = if (i == KEY_LOGIN) 1 else i

    private fun showStep(target: Int, animate: Boolean) {
        val forward = order(target) > order(step) || (target == KEY_LOGIN && step == WELCOME)
        step = target
        backButton.visibility = if (step != WELCOME) View.VISIBLE else View.INVISIBLE
        bottomBar.visibility = if (step == CONFIRM || step == KEY_LOGIN) View.VISIBLE else View.GONE
        title.text = when (step) {
            WELCOME -> Str.passkalTitle
            NAME -> Str.nameTitle
            KEY -> Str.keyTitle
            CONFIRM -> Str.confirmTitle
            else -> Str.loginKeyTitle
        }
        subtitle.text = when (step) {
            WELCOME -> Str.passkalSubtitle
            NAME -> Str.nameSubtitle
            KEY -> Str.keySubtitle
            CONFIRM -> Str.confirmSubtitle
            else -> Str.loginKeySubtitle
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
        when (step) {
            NAME -> name.first.focus()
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

    /** Name entered: ask the key source (local now, Firebase later) for a new key. */
    private fun createKey(first: String, last: String) {
        if (key.isNotEmpty() && first == firstName && last == lastName) {
            showStep(KEY, true)
            return
        }
        name.button.setBusy(true)
        PasskalKey.source(this).create(first, last) { newKey, error ->
            name.button.setBusy(false)
            if (newKey == null || !PasskalKey.isValid(newKey)) {
                Toast.makeText(this, error ?: "Could not create a key", Toast.LENGTH_SHORT).show()
                return@create
            }
            firstName = first
            lastName = last
            key = newKey
            keyStep.setKey(newKey)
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
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, Str.keyCopied, Toast.LENGTH_SHORT).show()
        window.decorView.postDelayed({ if (step == KEY) showStep(CONFIRM, true) }, 250)
    }

    private fun onBottomButton() {
        if (step == CONFIRM) {
            MgDialog.show(this, s, Str.confirmDialogTitle, Str.confirmDialogBody, Str.confirm, Str.cancel) {
                finishLogin(firstName, lastName, key)
            }
        } else if (step == KEY_LOGIN) {
            val typed = keyLogin.key
            hideKeyboard()
            bottomButton.setBusy(true)
            PasskalKey.source(this).find(typed) { account, _ ->
                bottomButton.setBusy(false)
                if (account == null) {
                    keyLogin.showNotFound()
                } else {
                    finishLogin(account.firstName, account.lastName, account.key)
                }
            }
        }
    }

    /** Fades the form out, shows the contained loading shape, then opens the home screen. */
    private fun finishLogin(first: String, last: String, accountKey: String) {
        Session.save(this, first, last, accountKey)
        hideKeyboard()
        form.animate().alpha(0f).setDuration(150).start()
        bottomBar.animate().alpha(0f).setDuration(150).start()
        backButton.visibility = View.INVISIBLE
        loading.alpha = 0f
        loading.visibility = View.VISIBLE
        loading.fadeTo(1f, 200, 100)
        loading.postDelayed({ openHome() }, 900)
    }

    private fun goBack() {
        when (step) {
            WELCOME -> {}
            KEY_LOGIN -> showStep(WELCOME, true)
            else -> showStep(step - 1, true)
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        currentFocus?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
    }

    private fun openHome() {
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::loading.isInitialized && loading.visibility == View.VISIBLE) return
        if (step != WELCOME) goBack() else super.onBackPressed()
    }
}
