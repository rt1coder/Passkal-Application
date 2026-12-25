// v44: before a new key, a Gmail check against robots. The server e-mails a 12-digit code (2 minutes);
// a wrong code or a new code each use one of 2 chances; the second one stops sign-up for 24 hours.
// The address is never kept: the server keeps only a keyed SHA-256 of it, after the right code.
package com.Passkalchannel

import android.content.Context
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

/** The sign-up check in progress (one at a time, kept only in memory). */
object SignupMail {
    var email = ""
    var sid = ""
    var masked = ""
    /** From the right code: sent once with /v1/accounts. */
    var ticket = ""
    /** v46: when the code sent for [sid] ends (going back or a new language keeps it). */
    var endsAt = 0L

    fun reset() {
        email = ""; sid = ""; masked = ""; ticket = ""; endsAt = 0L
    }

    /** v46: seconds left on the code already sent to [email] on this phone, or -1 if none is open. */
    fun liveFor(email: String): Long {
        if (sid.isEmpty() || email != this.email || ticket.isNotEmpty()) return -1L
        return ((endsAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
    }

    /** Gmail only, written plainly: anything hidden, any space or another alphabet is refused. */
    fun clean(raw: String): String? {
        if (raw.isEmpty() || raw.length > 80) return null
        if (raw.any { it.code < 0x21 || it.code > 0x7E }) return null
        val s = raw.lowercase(java.util.Locale.US)
        val m = Regex("^([a-z0-9](?:[a-z0-9.]{0,62}[a-z0-9])?)(\\+[a-z0-9._-]{1,30})?@gmail\\.com$").find(s) ?: return null
        val local = m.groupValues[1]
        if (local.contains("..")) return null
        val plain = local.replace(".", "")
        if (plain.length < 6 || plain.length > 30) return null
        return s
    }

    private fun device(ctx: Context) = JSONObject().put("hash", DeviceSig.hash(ctx)).put("name", DeviceSig.name())

    fun start(ctx: Context, email: String, done: (ApiResult) -> Unit) {
        val body = JSONObject().put("email", email).put("lang", if (Lang.isArabic(ctx)) "ar" else "en").put("device", device(ctx))
        // v45: what the phone says about itself (the server refuses virtual phones with "virtual_device").
        DeviceProbe45.get(ctx) { dev ->
            body.put("dev", dev)
            Api.call(ctx, "POST", "/v1/signup/email/start", body, auth = false) { r ->
                if (r.ok && r.data != null) {
                    this.email = email
                    sid = r.data.optString("sid")
                    masked = r.data.optString("masked")
                    ticket = ""
                    endsAt = System.currentTimeMillis() + r.data.optLong("ttl", 120L) * 1000L
                }
                done(r)
            }
        }
    }

    fun resend(ctx: Context, done: (ApiResult) -> Unit) {
        val body = JSONObject().put("sid", sid).put("email", email).put("device", device(ctx))
        Api.call(ctx, "POST", "/v1/signup/email/resend", body, auth = false) { r ->
            if (r.ok && r.data != null) endsAt = System.currentTimeMillis() + r.data.optLong("ttl", 120L) * 1000L
            done(r)
        }
    }

    fun verify(ctx: Context, code: String, done: (ApiResult) -> Unit) {
        val body = JSONObject().put("sid", sid).put("code", code).put("device", device(ctx))
        Api.call(ctx, "POST", "/v1/signup/email/verify", body, auth = false) { r ->
            if (r.ok && r.data != null) {
                ticket = r.data.optString("ticket")
                masked = r.data.optString("masked", masked)
            }
            done(r)
        }
    }
}

/** A status line under a field: icon + text, coloured. */
private class V44Status(ctx: Context) : LinearLayout(ctx) {
    val icon = ctx.icon(R.drawable.ic_info, 0, 18)
    val label: TextView

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(icon)
        label = TextView(ctx)
        addView(label, lp(0, WRAP, 1f).apply { marginStart = ctx.dp(6) })
        visibility = View.GONE
    }

    fun show(res: Int, text: String, color: Int) {
        icon.setImageResource(res)
        icon.imageTintList = ColorStateList.valueOf(color)
        label.text = text
        label.style(Ty.bodySmall, color)
        label.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        visibility = View.VISIBLE
    }

    fun hide() { visibility = View.GONE }
}

/** A quiet note with an icon (the "why we ask" line). */
private fun Context.v44Note(s: Mg, res: Int, value: String): LinearLayout {
    val r = row().apply { gravity = Gravity.TOP }
    r.addView(icon(res, s.onSurfaceVariant, 18), lp(dp(18), dp(18)).apply { topMargin = dp(2) })
    r.addView(text(value, Ty.bodySmall, s.onSurfaceVariant).apply {
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        setLineSpacing(dpf(2f), 1f)
    }, lp(0, WRAP, 1f).apply { marginStart = dp(8) })
    return r
}

/** Step: "Verify your e-mail" (Gmail only), then "Send code". */
class V44EmailStep(ctx: Context, private val s: Mg, private val onSubmit: (email: String) -> Unit) : LinearLayout(ctx) {
    val field = MgTextField(ctx, s, Tx44.emailField)
    val button = PrimaryButton(ctx, s, Tx44.sendCode) { submit() }
    private val status = V44Status(ctx)

    init {
        orientation = VERTICAL
        field.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        field.input.layoutDirection = View.LAYOUT_DIRECTION_LTR
        field.input.textDirection = View.TEXT_DIRECTION_LTR
        field.input.filters = arrayOf(InputFilter.LengthFilter(80))
        field.setImeDone()
        field.onDone = { submit() }
        field.onChange = { refresh() }
        addView(field, lp(MATCH, WRAP))
        addView(status, lp(MATCH, WRAP).apply { topMargin = ctx.dp(6); marginStart = ctx.dp(16) })
        addView(button, lp(MATCH, ctx.dp(56)).apply { topMargin = ctx.dp(12) })
        addView(ctx.v44Note(s, R.drawable.ic_shield, Tx44.emailNote), lp(MATCH, WRAP).apply { topMargin = ctx.dp(16) })
        refresh()
    }

    private fun refresh() {
        val typed = field.value
        val ok = SignupMail.clean(typed) != null
        val wrong = typed.isNotEmpty() && !ok && (typed.contains("@") && typed.substringAfter("@").length >= 9 || typed.any { it.code < 0x21 || it.code > 0x7E })
        field.setError(wrong)
        if (wrong) status.show(R.drawable.ic_close, Tx44.emailOnlyGmail, s.error) else status.hide()
        button.setActive(ok)
    }

    fun showError(text: String) {
        field.setError(true)
        status.show(R.drawable.ic_block, text, s.error)
    }

    fun start() {
        refresh()
    }

    private fun submit() {
        val email = SignupMail.clean(field.value) ?: run { showError(Tx44.emailOnlyGmail); return }
        if (!button.busy) onSubmit(email)
    }
}

/** Step: the 12-digit code, a 2-minute countdown, "Send a new code", and the 2-chances note. */
class V44CodeStep(
    ctx: Context, private val s: Mg,
    private val onVerify: (code: String) -> Unit,
    private val onResend: () -> Unit,
) : LinearLayout(ctx) {
    val field = MgTextField(ctx, s, Tx44.codeField, monospace = true)
    val button = PrimaryButton(ctx, s, Tx44.verify) { submit() }
    private val status = V44Status(ctx)
    private val timer = ctx.text("", Ty.bodySmall, s.onSurfaceVariant)
    private val resend: TextView
    private val main = Handler(Looper.getMainLooper())
    private var endsAt = 0L
    private var stopped = false

    private val tick = object : Runnable {
        override fun run() {
            val left = ((endsAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            timer.text = if (left > 0) Tx44.codeEndsIn.replace("%s", String.format(java.util.Locale.US, "%d:%02d", left / 60, left % 60)) else Tx44.codeEnded
            // v46: "Send a new code" only once this code has ended (the server waits 2 minutes too).
            if (!stopped) resendReady(left <= 0)
            if (left > 0 && !stopped) main.postDelayed(this, 1000L)
        }
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        field.input.inputType = InputType.TYPE_CLASS_NUMBER
        field.input.filters = arrayOf(InputFilter.LengthFilter(12))
        field.input.layoutDirection = View.LAYOUT_DIRECTION_LTR
        field.input.textDirection = View.TEXT_DIRECTION_LTR
        field.input.letterSpacing = 0.12f
        field.setImeDone()
        field.onDone = { submit() }
        field.onChange = { refresh() }
        addView(field, lp(MATCH, WRAP))
        addView(status, lp(MATCH, WRAP).apply { topMargin = ctx.dp(6); marginStart = ctx.dp(16) })
        addView(timer.apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(8) })
        addView(button, lp(MATCH, ctx.dp(56)).apply { topMargin = ctx.dp(12) })
        resend = ctx.textButton(Tx44.resend, s) { if (!stopped && !button.busy && resend.isEnabled) onResend() }
        addView(resend, lp(WRAP, WRAP).apply { topMargin = ctx.dp(8) })
        addView(ctx.v44Note(s, R.drawable.ic_info, Tx44.chancesNote), lp(MATCH, WRAP).apply { topMargin = ctx.dp(12) })
        addView(ctx.v44Note(s, R.drawable.ic_alternate_email, Tx44.emailNote), lp(MATCH, WRAP).apply { topMargin = ctx.dp(8) })
    }

    /** A code was (re)sent: clean box, the 2 minutes start again. */
    fun start(ttlSeconds: Long) {
        stopped = false
        field.setText("")
        field.input.isEnabled = true
        resendReady(ttlSeconds <= 0)
        status.hide()
        endsAt = System.currentTimeMillis() + ttlSeconds * 1000L
        main.removeCallbacks(tick)
        main.post(tick)
        refresh()
    }

    private fun resendReady(ready: Boolean) {
        resend.isEnabled = ready
        resend.alpha = if (ready) 1f else 0.38f
    }

    /** v46: the server asks to wait before another e-mail. */
    fun note(text: String) {
        status.show(R.drawable.ic_clock, text, s.onSurfaceVariant)
    }

    fun wrong(text: String) {
        field.setError(true)
        field.setText("")
        status.show(R.drawable.ic_close, text, s.error)
        refresh()
    }

    /** Both chances used: everything stops, with the date it opens again. */
    fun blocked(text: String) {
        stopped = true
        main.removeCallbacks(tick)
        timer.text = ""
        field.setError(true)
        field.input.isEnabled = false
        resend.isEnabled = false
        resend.alpha = 0.38f
        button.setActive(false)
        status.show(R.drawable.ic_block, text, s.error)
    }

    fun stop() {
        main.removeCallbacks(tick)
    }

    private fun code() = field.value.filter { it in '0'..'9' }

    private fun refresh() {
        if (!stopped) button.setActive(code().length == 12)
    }

    private fun submit() {
        val c = code()
        if (!stopped && c.length == 12 && !button.busy) onVerify(c)
    }
}

/** Under the new key: the hidden e-mail, and that only its fingerprint is kept. */
class V44EmailCard(ctx: Context, s: Mg) : LinearLayout(ctx) {
    private val title: TextView

    init {
        orientation = HORIZONTAL
        background = rounded(s.secondaryContainer, ctx.dpf(16f))
        setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(14))
        addView(ctx.icon(R.drawable.ic_shield, s.onSecondaryContainer, 22), lp(ctx.dp(22), ctx.dp(22)))
        val texts = ctx.column()
        title = ctx.text("", Ty.titleSmall, s.onSecondaryContainer).apply {
            style(Ty.titleSmall, s.onSecondaryContainer, weight = 600)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
        texts.addView(title)
        texts.addView(ctx.text(Tx44.cardBody, Ty.bodyMedium, s.onSecondaryContainer).apply {
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setLineSpacing(ctx.dpf(2f), 1f)
        }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(4) })
        addView(texts, lp(0, WRAP, 1f).apply { marginStart = ctx.dp(12) })
        visibility = View.GONE
    }

    fun show(masked: String) {
        title.text = Tx44.cardTitle.replace("%s", "⁦$masked⁩")
        visibility = if (masked.isEmpty()) View.GONE else View.VISIBLE
    }
}

/**
 * v44: under a banned key, "Appeal": a short text to the Passkal team, once per ban, while the
 * account is still in its 3 days. The key proves whose account it is (the server keeps only its hash).
 */
class V44AppealBox(ctx: Context, private val s: Mg) : LinearLayout(ctx) {
    private val open = ctx.tonalButton(Tx44.appeal, R.drawable.ic_send, s, 48) { expand() }
    private val form = ctx.column()
    private val field = MgTextField(ctx, s, Tx44.appealHint, multiLine = true)
    private val send = PrimaryButton(ctx, s, Tx44.appealSend) { submit() }
    private val status = V44Status(ctx)
    private var key = ""

    init {
        orientation = VERTICAL
        addView(open, lp(MATCH, WRAP))
        form.addView(ctx.text(Tx44.appealBody, Ty.bodyMedium, s.onSurfaceVariant).apply {
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setLineSpacing(ctx.dpf(2f), 1f)
        }, lp(MATCH, WRAP))
        field.input.filters = arrayOf(InvisibleFilter(), InputFilter.LengthFilter(1000))
        field.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        field.onChange = { send.setActive(it.trim().length >= 10) }
        form.addView(field, lp(MATCH, WRAP).apply { topMargin = ctx.dp(8) })
        form.addView(send, lp(MATCH, ctx.dp(56)).apply { topMargin = ctx.dp(12) })
        form.visibility = View.GONE
        addView(form, lp(MATCH, WRAP).apply { topMargin = ctx.dp(8) })
        addView(status, lp(MATCH, WRAP).apply { topMargin = ctx.dp(8); marginStart = ctx.dp(16) })
        send.setActive(false)
        visibility = View.GONE
    }

    /** The key was refused as banned: show "Appeal", or where the appeal already stands. */
    fun show(key: String) {
        this.key = key
        visibility = View.VISIBLE
        open.visibility = View.GONE
        form.visibility = View.GONE
        status.hide()
        call("") { r ->
            if (this.key != key) return@call
            val st = r.data?.optString("status").orEmpty()
            when {
                r.ok && st == "none" -> { open.visibility = View.VISIBLE }
                r.ok -> showState(st)
                r.error == "too_late" -> status.show(R.drawable.ic_block, Tx44.appealTooLate, s.error)
                // not banned by key (a banned phone) or no answer: nothing to appeal here.
                else -> { visibility = View.GONE }
            }
            Unit
        }
    }

    fun hide() {
        key = ""
        visibility = View.GONE
    }

    private fun showState(st: String) {
        when (st) {
            "pending" -> status.show(R.drawable.ic_clock, Tx44.appealPending, s.primary)
            "rejected" -> status.show(R.drawable.ic_block, Tx44.appealRejected, s.error)
            "accepted" -> status.show(R.drawable.ic_check, Tx44.appealAccepted, s.primary)
        }
    }

    private fun expand() {
        open.visibility = View.GONE
        form.visibility = View.VISIBLE
        field.focus()
    }

    private fun submit() {
        val text = field.value.trim()
        if (text.length < 10) { status.show(R.drawable.ic_info, Tx44.appealShort, s.error); return }
        if (send.busy) return
        send.setBusy(true)
        call(text) { r ->
            send.setBusy(false)
            when {
                r.ok || r.error == "already_sent" -> {
                    form.visibility = View.GONE
                    if (r.ok) status.show(R.drawable.ic_check, Tx44.appealSent, s.primary) else showState(r.data?.optString("status").orEmpty())
                }
                r.error == "too_late" -> { form.visibility = View.GONE; status.show(R.drawable.ic_block, Tx44.appealTooLate, s.error) }
                r.error == "bad_text" -> status.show(R.drawable.ic_info, Tx44.appealShort, s.error)
                else -> status.show(R.drawable.ic_close, Tx6.serverError(r.error), s.error)
            }
        }
    }

    private fun call(text: String, done: (ApiResult) -> Unit) {
        val body = JSONObject().put("key", key).put("text", text)
            .put("device", JSONObject().put("hash", DeviceSig.hash(context)).put("name", DeviceSig.name()))
        Api.call(context, "POST", "/v1/appeal", body, auth = false, done = done)
    }
}
