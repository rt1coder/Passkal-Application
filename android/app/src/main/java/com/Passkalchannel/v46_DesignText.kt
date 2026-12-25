// v46 texts (design round: date of birth, settings sections, media viewer, voice room, voice messages).
// Read from assets/lang/<language>.json, English as fallback.
package com.Passkalchannel

import java.util.Locale

object Tx46d {
    private fun t(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }

    /* ---------- date of birth ---------- */
    val birthday: String get() = t("v46dBirthday", "Date of birth")
    val birthdayAdd: String get() = t("v46dBirthdayAdd", "Add your date of birth")
    val birthdayAddSub: String get() = t("v46dBirthdayAddSub", "You choose who can see it")
    val birthdaySheetSub: String get() = t("v46dBirthdaySheetSub", "It shows on your profile only for the people you choose.")
    val noYear: String get() = t("v46dNoYear", "No year")
    val whoSees: String get() = t("v46dWhoSees", "Who can see it")
    val seeAll: String get() = t("v46dSeeAll", "Everyone")
    val seeAllSub: String get() = t("v46dSeeAllSub", "Anyone who opens your profile")
    val seeMembers: String get() = t("v46dSeeMembers", "Subscribers of my channels")
    val seeMembersSub: String get() = t("v46dSeeMembersSub", "Only people subscribed to one of your channels")
    val seeNone: String get() = t("v46dSeeNone", "Nobody")
    val seeNoneSub: String get() = t("v46dSeeNoneSub", "Only you")
    val showYear: String get() = t("v46dShowYear", "Show the year")
    val showYearSub: String get() = t("v46dShowYearSub", "When it's shown, others can see your age")
    val remove: String get() = t("v46dRemove", "Remove date of birth")
    val removeTitle: String get() = t("v46dRemoveTitle", "Remove your date of birth?")
    val removeBody: String get() = t("v46dRemoveBody", "It will no longer show on your profile.")
    val saved: String get() = t("v46dSaved", "Date of birth saved")
    val removed: String get() = t("v46dRemoved", "Date of birth removed")
    val tooYoung: String get() = t("v46dTooYoung", "You must be 13 or older to use Passkal.")
    val badDate: String get() = t("v46dBadDate", "This date isn't valid.")
    val today: String get() = t("v46dToday", "Birthday today 🎂")
    val todaySelf: String get() = t("v46dTodaySelf", "Happy birthday! 🎂")
    val copied: String get() = t("v46dCopied", "Date of birth copied")
    val change: String get() = t("v46dChange", "Change")
    val hiddenFromAll: String get() = t("v46dHiddenFromAll", "Only you can see it")

    private val monthsEn = arrayOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    /** The month's name (1..12) in the app's language. */
    fun month(m: Int): String {
        val i = (m - 1).coerceIn(0, 11)
        return t("v46dMonth" + (i + 1), monthsEn[i])
    }

    /** "%d years" with the right plural form (Arabic has six). */
    fun years(n: Int): String {
        val key = when (Plural46.of(n)) {
            Plural46.ONE -> "v46dAgeOne"
            Plural46.TWO -> "v46dAgeTwo"
            Plural46.FEW -> "v46dAgeFew"
            Plural46.MANY -> "v46dAgeMany"
            else -> "v46dAgeOther"
        }
        val fallback = if (n == 1) "%d year old" else "%d years old"
        return String.format(Locale.US, t(key, fallback), n)
    }

    /** A server error about the date of birth → the message for the red bar. */
    fun error(code: String?): String = when (code) {
        "too_young" -> tooYoung
        "bad_birthday", "bad_privacy" -> badDate
        else -> Cloud.message(code)
    }

    /* ---------- settings ---------- */
    val secGeneral: String get() = t("v46dSecGeneral", "General")
    val secPrivacy: String get() = t("v46dSecPrivacy", "Privacy and security")
    val secCommunity: String get() = t("v46dSecCommunity", "Help and community")
    val secLegal: String get() = t("v46dSecLegal", "Terms and policies")
    val secAccount: String get() = t("v46dSecAccount", "Account")
    val version: String get() = t("v46dVersion", "Passkal for Android %s")
    val langInterface: String get() = t("v46dLangInterface", "App language")

    /* ---------- photo / video viewer ---------- */
    val ofCount: String get() = t("v46dOfCount", "%1\$d of %2\$d")
    val loadFailed: String get() = t("v46dLoadFailed", "Couldn't load")
    val tapRetry: String get() = t("v46dTapRetry", "Tap to try again")

    /** "%d seconds" with the right plural form (the video player's double-tap jump). */
    fun seconds(n: Int): String {
        val key = when (Plural46.of(n)) {
            Plural46.ONE -> "v46dSecOne"
            Plural46.TWO -> "v46dSecTwo"
            Plural46.FEW -> "v46dSecFew"
            Plural46.MANY -> "v46dSecMany"
            else -> "v46dSecOther"
        }
        val fallback = if (n == 1) "%d second" else "%d seconds"
        return String.format(Locale.US, t(key, fallback), n)
    }

    /* ---------- voice room ---------- */
    val speaking: String get() = t("v46dSpeaking", "speaking")
    val listening: String get() = t("v46dListening", "listening")
    val micOff: String get() = t("v46dMicOff", "Mic off")
    val micOn: String get() = t("v46dMicOn", "Mic on")

    /* ---------- voice messages ---------- */
    val voicePlay: String get() = t("v46dVoicePlay", "Play voice message")
    val voicePause: String get() = t("v46dVoicePause", "Pause voice message")
}

/** Plural categories as CLDR gives them (English: one / other; Arabic: zero, one, two, few, many, other). */
object Plural46 {
    const val ZERO = 0
    const val ONE = 1
    const val TWO = 2
    const val FEW = 3
    const val MANY = 4
    const val OTHER = 5

    fun of(n: Int, arabic: Boolean = Locale.getDefault().language == "ar"): Int {
        if (!arabic) return if (n == 1) ONE else OTHER
        val r = n % 100
        return when {
            n == 0 -> ZERO
            n == 1 -> ONE
            n == 2 -> TWO
            r in 3..10 -> FEW
            r in 11..99 -> MANY
            else -> OTHER
        }
    }
}
