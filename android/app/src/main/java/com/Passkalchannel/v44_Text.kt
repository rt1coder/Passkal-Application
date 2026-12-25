// v44 texts (Gmail check at sign-up, appeal, screenshots, maintenance). Read from assets/lang/<language>.json, English as fallback.
package com.Passkalchannel

object Tx44 {
    private fun t(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }

    val emailTitle: String get() = t("v44EmailTitle", "Verify your e-mail")
    val emailSubtitle: String get() = t("v44EmailSubtitle", "Enter your Gmail address. We'll send you a 12-digit code.")
    val emailField: String get() = t("v44EmailField", "Gmail address")
    val emailNote: String get() = t("v44EmailNote", "We use your e-mail only to stop robots. The message may land in your spam folder.")
    val emailOnlyGmail: String get() = t("v44EmailOnlyGmail", "Only a Gmail address (@gmail.com), with no spaces.")
    val sendCode: String get() = t("v44SendCode", "Send code")
    val codeTitle: String get() = t("v44CodeTitle", "Enter the code")
    val codeSubtitle: String get() = t("v44CodeSubtitle", "We sent a 12-digit code to %s")
    val codeField: String get() = t("v44CodeField", "12-digit code")
    val verify: String get() = t("v44Verify", "Verify")
    val resend: String get() = t("v44Resend", "Send a new code")
    val codeEndsIn: String get() = t("v44CodeEndsIn", "The code ends in %s")
    val codeEnded: String get() = t("v44CodeEnded", "The code has ended. Ask for a new one.")
    val chancesNote: String get() = t("v44ChancesNote", "You have 2 chances: a wrong code or a new code each uses one. After that, sign-up stops for 24 hours.")
    val wrongCode: String get() = t("v44WrongCode", "Wrong code. One chance left.")
    val blocked: String get() = t("v44Blocked", "Too many tries. You can try again on %s.")
    val tooSoon: String get() = t("v46sTooSoon", "A code was just sent. Wait 2 minutes before asking for another one.")
    val tooSoonIn: String get() = t("v46sTooSoonIn", "A code was just sent. You can ask for another one in %s.")
    val emailUsed: String get() = t("v44EmailUsed", "You already have an account with this e-mail. Log in with your key.")
    val emailRequired: String get() = t("v44EmailRequired", "Please verify your e-mail again.")
    val badEmail: String get() = t("v44BadEmail", "This isn't a Gmail address we can use.")
    val cardTitle: String get() = t("v44CardTitle", "Verified: %s")
    val cardBody: String get() = t("v44CardBody", "This e-mail was used only to check that you're not a robot. We don't keep it, only an encrypted fingerprint of it (SHA-256).")

    val appeal: String get() = t("v44Appeal", "Appeal")
    val appealTitle: String get() = t("v44AppealTitle", "Appeal the ban")
    val appealBody: String get() = t("v44AppealBody", "Tell the Passkal team why the ban should be lifted. The account is deleted after 3 days unless the appeal is accepted.")
    val appealHint: String get() = t("v44AppealHint", "Your appeal (10 to 1000 letters)")
    val appealSend: String get() = t("v44AppealSend", "Send appeal")
    val appealSent: String get() = t("v44AppealSent", "Your appeal was sent. The team will review it.")
    val appealPending: String get() = t("v44AppealPending", "Your appeal is being reviewed.")
    val appealRejected: String get() = t("v44AppealRejected", "Your appeal was rejected.")
    val appealAccepted: String get() = t("v44AppealAccepted", "Your appeal was accepted. Log in again.")
    val appealTooLate: String get() = t("v44AppealTooLate", "It's too late to appeal this ban.")
    val appealShort: String get() = t("v44AppealShort", "Write at least 10 letters.")

    val screenshotsTitle: String get() = t("v44ScreenshotsTitle", "Block screenshots")
    val screenshotsBody: String get() = t("v44ScreenshotsBody", "Stops screenshots and screen recording in the whole app, the 2F lock screen included. Private channels always block them.")

    val dmReadonly: String get() = t("v44DmReadonly", "Notices from the Passkal team. You can't reply here.")

    fun error(code: String?): String = when (code) {
        "bad_email" -> badEmail
        "email_used" -> emailUsed
        "email_required", "code_expired", "bad_session" -> emailRequired
        "too_many" -> Tx6.serverError("rate_limited")
        "too_soon" -> tooSoon
        else -> Tx6.serverError(code)
    }

    /** The end of a day's block, in the phone's own date and time format. */
    fun blockedUntil(ms: Long): String {
        val f = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        return blocked.replace("%s", f.format(java.util.Date(ms)))
    }
}
