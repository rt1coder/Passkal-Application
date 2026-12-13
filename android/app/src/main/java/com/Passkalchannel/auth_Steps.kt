// The four Passkal login steps. LoginActivity shows one at a time with the shared header.
package com.Passkalchannel

import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/** Step 1: "Enter your name" (new account) and, under it, "Log in with Passkal" (existing key). */
class WelcomeStep(ctx: Context, s: Mg, onNext: () -> Unit, onLogin: () -> Unit) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        addView(PrimaryButton(ctx, s, Str.enterYourName, onNext), lp(MATCH, ctx.dp(56)).apply {
            topMargin = ctx.dp(12)
        })
        val login = ctx.tonalButton(Str.loginPasskal, R.drawable.ic_vpn_key, s, 48, onLogin)
        // Monogram puts 12dp between the icon and the label on these buttons.
        if (login.childCount >= 2) login.getChildAt(1).layoutParams = lp(ctx.dp(12), 1)
        addView(login, lp(MATCH, WRAP).apply { topMargin = ctx.dp(20) })
    }
}

/** Step 2: first + last name, then "Log in" (busy while the key is being created). */
class NameStep(ctx: Context, s: Mg, private val onSubmit: (first: String, last: String) -> Unit) : LinearLayout(ctx) {
    val first = MgTextField(ctx, s, Str.firstName)
    val last = MgTextField(ctx, s, Str.lastName)
    val button = PrimaryButton(ctx, s, Str.logIn) { submit() }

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
class KeyStep(ctx: Context, s: Mg, onCopy: () -> Unit) : LinearLayout(ctx) {
    private val card = KeyCard(ctx, s, onCopy)

    init {
        orientation = VERTICAL
        addView(card, lp(MATCH, WRAP).apply { topMargin = ctx.dp(12) })
        addView(PrimaryButton(ctx, s, Str.copyKey, onCopy), lp(MATCH, ctx.dp(56)).apply {
            topMargin = ctx.dp(12)
        })
    }

    fun setKey(key: String) = card.setKey(key)
}

/** Step 4: paste the copied key back to prove it was saved. */
class ConfirmStep(ctx: Context, private val s: Mg, private val onValid: (Boolean) -> Unit) : LinearLayout(ctx) {
    private val field = MgTextField(ctx, s, Str.yourKey, multiLine = true, monospace = true)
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
        addView(ctx.textButton(Str.pasteKey, s) { paste() }, lp(WRAP, WRAP).apply { topMargin = ctx.dp(8) })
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
            ok -> showStatus(R.drawable.ic_check, Str.keyMatches, s.primary)
            wrong -> showStatus(R.drawable.ic_close, Str.keyMismatch, s.error)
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

/** "Log in with Passkal": paste an existing 64-character key. LoginActivity checks it. */
class KeyLoginStep(ctx: Context, private val s: Mg, private val onValid: (Boolean) -> Unit) : LinearLayout(ctx) {
    private val keyField = MgTextField(ctx, s, Str.yourKey, multiLine = true, monospace = true)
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
        addView(ctx.textButton(Str.pasteKey, s) { paste() }, lp(WRAP, WRAP).apply { topMargin = ctx.dp(8) })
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

    /** Called by LoginActivity when no account uses the key. */
    fun showNotFound() {
        keyField.setError(true)
        showStatus(R.drawable.ic_close, Str.keyNotFound, s.error)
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
            ok -> showStatus(R.drawable.ic_check, Str.keyLooksRight, s.primary)
            wrong -> showStatus(R.drawable.ic_close, Str.keyBadFormat, s.error)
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
