// v47 texts (the channel's categories screen, reporting a story).
// Read from assets/lang/<language>.json, English as fallback.
package com.Passkalchannel

object Tx47 {
    private fun t(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }

    val catTitle: String get() = t("v47CatTitle", "What is your channel about?")
    val catSub: String get() = t("v47CatSub", "Choose 1 to 3 categories. This step is required: only ads that fit your channel will show in it.")
    val catCount: String get() = t("v47CatCount", "%d of 3 chosen")
    val catMax: String get() = t("v47CatMax", "You can choose up to 3 categories.")
    val catContinue: String get() = t("v47CatContinue", "Continue")
    val catNeed: String get() = t("v47CatNeed", "Choose 1 to 3 categories for your channel.")
    val catMain: String get() = t("v47CatMain", "Main")
    val storyReportTitle: String get() = t("v47StoryReportTitle", "Report story")
    val storyReportAlready: String get() = t("v47StoryReportAlready", "You already reported this story today.")
    val storyFrom: String get() = t("v47StoryFrom", "Story · %s")
}
