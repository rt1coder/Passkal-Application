// v46 texts (the channel's QR design, auto-disappear protection).
// Read from assets/lang/<language>.json, English as fallback.
package com.Passkalchannel

object Tx46 {
    private fun t(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }

    val qrEveryone: String get() = t("v46cQrEveryone", "Everyone who opens this channel's QR sees the design you choose.")
    val qrShare: String get() = t("v46cQrShare", "Share")
    val qrDownload: String get() = t("v46cQrDownload", "Download")
    val qrSaveFailed: String get() = t("v46cQrSaveFailed", "The QR design wasn't saved.")
    val vanishSection: String get() = t("v46cVanishSection", "Protection")
    val vanishTitle: String get() = t("v46cVanishTitle", "Auto-delete if inactive")
    val vanishSub: String get() = t("v46cVanishSub", "Only you, the owner, can see and change this.")
    val vanishExplain: String get() = t("v46cVanishExplain", "If you don't open this channel or do anything in it within the time you choose, the whole channel is deleted automatically: all its posts, files and comments are removed from the server, and it can't be recovered.")
    val vanishActivity: String get() = t("v46cVanishActivity", "Opening the channel, posting, editing, commenting or changing its settings counts as activity and starts the time again.")
    val vanishOff: String get() = t("v46cVanishOff", "Off")
    val vanishOn: String get() = t("v46cVanishOn", "On · %s")
    val vanishLeft: String get() = t("v46cVanishLeft", "Deletes in %s unless you open it")
    val vanishConfirmTitle: String get() = t("v46cVanishConfirmTitle", "Turn on auto-delete?")
    val vanishConfirmBody: String get() = t("v46cVanishConfirmBody", "If you don't open or use this channel for %s, it will be deleted with all its posts, files and comments. This can't be undone.")
    val vanishConfirmYes: String get() = t("v46cVanishConfirmYes", "Turn on")
    val vanishDoneOn: String get() = t("v46cVanishDoneOn", "Auto-delete is on: %s")
    val vanishDoneOff: String get() = t("v46cVanishDoneOff", "Auto-delete is off")
    val day1: String get() = t("v46cDay1", "1 day")
    val day2: String get() = t("v46cDay2", "2 days")
    val daysFew: String get() = t("v46cDaysFew", "%d days")
    val daysMany: String get() = t("v46cDaysMany", "%d days")
    val hour1: String get() = t("v46cHour1", "1 hour")
    val hour2: String get() = t("v46cHour2", "2 hours")
    val hoursFew: String get() = t("v46cHoursFew", "%d hours")
    val hoursMany: String get() = t("v46cHoursMany", "%d hours")
    val underHour: String get() = t("v46cUnderHour", "less than an hour")
}
