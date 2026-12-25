// v2 login (same screens and motion as before) with the language switch on top, so every text
// follows English / العربية. Steps and the key card are copies that read the new texts.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.max

class V2LoginActivity : BaseActivity() {

    private companion object {
        const val WELCOME = 0
        const val NAME = 1
        const val KEY = 2
        const val CONFIRM = 3
        const val KEY_LOGIN = 4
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Session.loggedIn(this)) {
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
                Lang.set(this@V2LoginActivity, other)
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

        title = text(Txt.passkalTitle, Ty.headlineMediumEmph, s.onSurface).apply { gravity = Gravity.CENTER }
        subtitle = text(Txt.passkalSubtitle, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }
        formCol.addView(title, lp(MATCH, WRAP))
        formCol.addView(subtitle, lp(MATCH, WRAP).apply { topMargin = dp(6) })

        welcome = V2WelcomeStep(this, s, onNext = { showStep(NAME, true) }, onLogin = { showStep(KEY_LOGIN, true) })
        name = V2NameStep(this, s) { first, last -> createKey(first, last) }
        keyStep = V2KeyStep(this, s) { copyKey() }
        confirm = V2ConfirmStep(this, s) { ok -> bottomButton.setActive(ok) }
        keyLogin = V2KeyLoginStep(this, s) { ok -> bottomButton.setActive(ok) }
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
            WELCOME -> Txt.passkalTitle
            NAME -> Txt.nameTitle
            KEY -> Txt.keyTitle
            CONFIRM -> Txt.confirmTitle
            else -> Txt.loginKeyTitle
        }
        subtitle.text = when (step) {
            WELCOME -> Txt.passkalSubtitle
            NAME -> Txt.nameSubtitle
            KEY -> Txt.keySubtitle
            CONFIRM -> Txt.confirmSubtitle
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
                snack(error ?: Txt.saveFailed)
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

    private fun openHome() {
        startActivity(Intent(this, V2HomeActivity::class.java))
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::loading.isInitialized && loading.visibility == View.VISIBLE) return
        if (step != WELCOME) goBack() else super.onBackPressed()
    }
}

/** Step 1: "Enter your name" (new account) and, under it, "Log in with Passkal" (existing key). */
class V2WelcomeStep(ctx: Context, s: Mg, onNext: () -> Unit, onLogin: () -> Unit) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        addView(PrimaryButton(ctx, s, Txt.enterYourName, onNext), lp(MATCH, ctx.dp(56)).apply {
            topMargin = ctx.dp(12)
        })
        val login = ctx.tonalButton(Txt.loginPasskal, R.drawable.ic_vpn_key, s, 48, onLogin)
        // Monogram puts 12dp between the icon and the label on these buttons.
        if (login.childCount >= 2) login.getChildAt(1).layoutParams = lp(ctx.dp(12), 1)
        addView(login, lp(MATCH, WRAP).apply { topMargin = ctx.dp(20) })
    }
}

/** Step 2: first + last name, then "Log in" (busy while the key is being created). */
class V2NameStep(ctx: Context, s: Mg, private val onSubmit: (first: String, last: String) -> Unit) : LinearLayout(ctx) {
    val first = MgTextField(ctx, s, Txt.firstName)
    val last = MgTextField(ctx, s, Txt.lastName)
    val button = PrimaryButton(ctx, s, Txt.logIn) { submit() }

    init {
        orientation = VERTICAL
        addView(first, lp(MATCH, WRAP))
        addView(last, lp(MATCH, WRAP).apply { topMargin = ctx.dp(4) })
        addView(button, lp(MATCH, ctx.dp(56)).apply { topMargin = ctx.dp(12) })
        last.setImeDone()
        first.onDone = { last.focus() }
        last.onDone = { submit() }
        first.onChange = { refresh() }
        last.onChange = { refresh() }
        refresh()
    }

    private fun ready() = first.value.isNotBlank() && last.value.isNotBlank()

    private fun refresh() = button.setActive(ready())

    private fun submit() {
        if (ready() && !button.busy) onSubmit(first.value.trim(), last.value.trim())
    }
}

/** Step 3: the new key and "Copy key". Copying moves straight on to the confirm step. */
class V2KeyStep(ctx: Context, s: Mg, onCopy: () -> Unit) : LinearLayout(ctx) {
    private val card = V2KeyCard(ctx, s, onCopy)

    init {
        orientation = VERTICAL
        addView(card, lp(MATCH, WRAP).apply { topMargin = ctx.dp(12) })
        addView(PrimaryButton(ctx, s, Txt.copyKey, onCopy), lp(MATCH, ctx.dp(56)).apply {
            topMargin = ctx.dp(12)
        })
    }

    fun setKey(key: String) = card.setKey(key)
}

/** Step 4: paste the copied key back to prove it was saved. */
class V2ConfirmStep(ctx: Context, private val s: Mg, private val onValid: (Boolean) -> Unit) : LinearLayout(ctx) {
    private val field = MgTextField(ctx, s, Txt.yourKey, multiLine = true, monospace = true)
    private val status = ctx.row()
    private val statusIcon = ctx.icon(R.drawable.ic_check, s.primary, 18)
    private val statusText = ctx.text("", Ty.bodySmall, s.primary)
    private var expected = ""

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(field, lp(MATCH, WRAP))
        status.addView(statusIcon)
        status.addView(statusText, lp(0, WRAP, 1f).apply { marginStart = ctx.dp(6) })
        status.visibility = View.INVISIBLE
        addView(status, lp(MATCH, WRAP).apply {
            topMargin = ctx.dp(6)
            marginStart = ctx.dp(16)
        })
        addView(ctx.textButton(Txt.pasteKey, s) { paste() }, lp(WRAP, WRAP).apply { topMargin = ctx.dp(8) })
        field.input.layoutDirection = View.LAYOUT_DIRECTION_LTR
        field.input.textDirection = View.TEXT_DIRECTION_LTR
        field.onChange = { check() }
    }

    fun start(key: String) {
        expected = key
        field.setText("")
        check()
    }

    fun focus() = field.focus()

    private fun paste() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
        if (clip.isNotEmpty()) field.setText(PasskalKey.grouped(PasskalKey.clean(clip)))
    }

    private fun check() {
        val typed = PasskalKey.clean(field.value)
        val ok = typed.isNotEmpty() && typed == expected
        val wrong = typed.isNotEmpty() && !ok && (typed.length >= PasskalKey.LENGTH || !expected.startsWith(typed))
        field.setError(wrong)
        when {
            ok -> showStatus(R.drawable.ic_check, Txt.keyMatches, s.primary)
            wrong -> showStatus(R.drawable.ic_close, Txt.keyMismatch, s.error)
            else -> status.visibility = View.INVISIBLE
        }
        onValid(ok)
    }

    private fun showStatus(icon: Int, text: String, color: Int) {
        statusIcon.setImageResource(icon)
        statusIcon.imageTintList = ColorStateList.valueOf(color)
        statusText.text = text
        statusText.setTextColor(color)
        fitStatus(status, statusIcon, statusText)
        status.visibility = View.VISIBLE
    }
}

/** "Log in with Passkal": paste an existing 64-character key. V2LoginActivity checks it. */
class V2KeyLoginStep(ctx: Context, private val s: Mg, private val onValid: (Boolean) -> Unit) : LinearLayout(ctx) {
    private val keyField = MgTextField(ctx, s, Txt.yourKey, multiLine = true, monospace = true)
    private val status = ctx.row()
    private val statusIcon = ctx.icon(R.drawable.ic_check, s.primary, 18)
    private val statusText = ctx.text("", Ty.bodySmall, s.primary)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(keyField, lp(MATCH, WRAP))
        status.addView(statusIcon)
        status.addView(statusText, lp(0, WRAP, 1f).apply { marginStart = ctx.dp(6) })
        status.visibility = View.INVISIBLE
        addView(status, lp(MATCH, WRAP).apply {
            topMargin = ctx.dp(6)
            marginStart = ctx.dp(16)
        })
        addView(ctx.textButton(Txt.pasteKey, s) { paste() }, lp(WRAP, WRAP).apply { topMargin = ctx.dp(8) })
        keyField.input.layoutDirection = View.LAYOUT_DIRECTION_LTR
        keyField.input.textDirection = View.TEXT_DIRECTION_LTR
        keyField.onChange = { check() }
    }

    val key: String get() = PasskalKey.clean(keyField.value)

    fun start() {
        keyField.setText("")
        check()
    }

    fun focus() = keyField.focus()

    /** Called by V2LoginActivity when no account uses the key. */
    fun showNotFound() {
        keyField.setError(true)
        showStatus(R.drawable.ic_close, Txt.keyNotFound, s.error)
    }

    /** The key belongs to a banned account: red box, the ban message right under it. */
    fun showBanned(message: String) {
        keyField.setError(true)
        showStatus(R.drawable.ic_block, message, s.error)
        keyField.animate().translationX(context.dpf(8f)).setDuration(60).withEndAction {
            keyField.animate().translationX(-context.dpf(6f)).setDuration(60).withEndAction {
                keyField.animate().translationX(0f).setDuration(80).start()
            }.start()
        }.start()
    }

    private fun paste() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
        if (clip.isNotEmpty()) keyField.setText(PasskalKey.grouped(PasskalKey.clean(clip)))
    }

    private fun check() {
        val typed = key
        val ok = PasskalKey.isValid(typed)
        val wrong = typed.length > PasskalKey.LENGTH
        keyField.setError(wrong)
        when {
            ok -> showStatus(R.drawable.ic_check, Txt.keyLooksRight, s.primary)
            wrong -> showStatus(R.drawable.ic_close, Txt.keyBadFormat, s.error)
            typed.isNotEmpty() -> showStatus(R.drawable.ic_vpn_key, "${typed.length} / ${PasskalKey.LENGTH}", s.onSurfaceVariant)
            else -> status.visibility = View.INVISIBLE
        }
        onValid(ok)
    }

    private fun showStatus(icon: Int, text: String, color: Int) {
        statusIcon.setImageResource(icon)
        statusIcon.imageTintList = ColorStateList.valueOf(color)
        statusText.text = text
        statusText.setTextColor(color)
        fitStatus(status, statusIcon, statusText)
        status.visibility = View.VISIBLE
    }
}

/** The key in a 20dp card (surfaceContainerHighest), monospace, 4 lines. Tap = copy. */
class V2KeyCard(ctx: Context, private val s: Mg, onTap: () -> Unit) : LinearLayout(ctx) {
    private val keyText = TextView(ctx)

    init {
        orientation = VERTICAL
        background = rippleRound(s.onSurface, ctx.dpf(20f), s.surfaceContainerHighest)
        setPadding(ctx.dp(20), ctx.dp(16), ctx.dp(20), ctx.dp(18))
        isClickable = true
        setOnClickListener { onTap() }

        val head = ctx.row()
        head.addView(ctx.icon(R.drawable.ic_vpn_key, s.primary, 18))
        head.addView(ctx.text(Txt.yourKey, Ty.labelLarge, s.onSurfaceVariant), lp(0, WRAP, 1f).apply {
            marginStart = ctx.dp(8)
        })
        head.addView(ctx.icon(R.drawable.ic_content_copy, s.onSurfaceVariant, 18))
        addView(head, lp(MATCH, WRAP))

        keyText.style(MgType(16f, 26f, 500, 0f), s.onSurface)
        keyText.typeface = Typeface.MONOSPACE
        keyText.setLineSpacing(0f, 1.18f)
        keyText.gravity = Gravity.CENTER
        keyText.layoutDirection = View.LAYOUT_DIRECTION_LTR
        keyText.textDirection = View.TEXT_DIRECTION_LTR
        addView(keyText, lp(MATCH, WRAP).apply { topMargin = ctx.dp(12) })
    }

    fun setKey(key: String) {
        keyText.text = PasskalKey.grouped(key)
    }
}

/**
 * The line under the key box (✓ / ban / error): never wider than the screen, so long messages wrap
 * instead of being cut at the edge. Arabic: the icon sits on the right and the text reads from it.
 */
fun fitStatus(row: LinearLayout, icon: View, text: TextView) {
    val msg = text.text?.toString().orEmpty()
    val rtl = msg.isNotEmpty() && !java.text.Bidi(msg, java.text.Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()
    val gap = row.context.dp(8)
    row.removeAllViews()
    text.gravity = (if (rtl) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
    text.textAlignment = View.TEXT_ALIGNMENT_GRAVITY
    if (rtl) {
        row.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = gap })
        row.addView(icon)
    } else {
        row.addView(icon)
        row.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = gap })
    }
    (row.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let { it.marginStart = row.context.dp(16); it.marginEnd = row.context.dp(16) }
}
