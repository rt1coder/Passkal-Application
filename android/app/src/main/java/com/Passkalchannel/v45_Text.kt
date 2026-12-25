// v45 texts (notices inside the Passkal channel, speed limits, own-channel boosts, virtual phones at sign-up).
// Read from assets/lang/<language>.json, English as fallback.
package com.Passkalchannel

import org.json.JSONObject

object Tx45 {
    private fun t(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }

    val noticeOnlyYou: String get() = t("v45NoticeOnlyYou", "Only you can see this")
    val noticeDelete: String get() = t("v45NoticeDelete", "Delete notice")
    val noticeDeleteTitle: String get() = t("v45NoticeDeleteTitle", "Delete this notice?")
    val noticeDeleteBody: String get() = t("v45NoticeDeleteBody", "It will be deleted for you. This can't be undone.")
    val noticeDeleted: String get() = t("v45NoticeDeleted", "Notice deleted")

    val slowDown: String get() = t("v45SlowDown", "You're doing this too fast. Please wait a little and try again.")
    val slowDownSec: String get() = t("v45SlowDownSec", "You're doing this too fast. Try again in %d seconds.")
    val slowDownMin: String get() = t("v45SlowDownMin", "You're doing this too fast. Try again in %d minutes.")

    val ownChannel: String get() = t("v45OwnChannel", "You can't boost your own channel.")

    val virtualDevice: String get() = t("v45VirtualDevice", "Passkal accounts can't be made on emulators or virtual phones. Please use a real phone.")
    val deviceCheck: String get() = t("v45DeviceCheck", "Please update Passkal to the latest version to continue.")

    /** "Too fast": with the seconds (or minutes) to wait when the server said how long. */
    fun slowDownText(): String {
        val left = SlowDown45.secondsLeft()
        return when {
            left <= 0 -> slowDown
            left >= 90 -> slowDownMin.replace("%d", ((left + 59) / 60).toString())
            else -> slowDownSec.replace("%d", left.toString())
        }
    }
}

/** v45: the server's last "slow_down" answer: how long to wait (its "retry" seconds), for the message. */
object SlowDown45 {
    @Volatile private var until = 0L

    fun note(data: JSONObject?) {
        val retry = data?.optLong("retry", 0L) ?: 0L
        until = if (retry > 0L) System.currentTimeMillis() + retry * 1000L else 0L
    }

    fun secondsLeft(): Int {
        val ms = until - System.currentTimeMillis()
        return if (ms <= 0L) 0 else ((ms + 999L) / 1000L).toInt()
    }
}
