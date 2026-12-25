// v45 texts of the QR card (colours, styles, emojis, link pill, sharing). Read from assets/lang/<language>.json, English as fallback.
package com.Passkalchannel

object TxQr45 {
    private fun t(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }

    val tabColour: String get() = t("v45qTabColour", "Colour")
    val tabStyle: String get() = t("v45qTabStyle", "Style")
    val tabEmoji: String get() = t("v45qTabEmoji", "Emoji")
    val channelColour: String get() = t("v45qChannelColour", "Channel colour")
    val custom: String get() = t("v45qCustom", "Your own colour")
    val hueHint: String get() = t("v45qHueHint", "Drag to pick any colour")
    val colourN: String get() = t("v45qColourN", "Colour %d")
    val background: String get() = t("v45qBackground", "Background")
    val bgSoft: String get() = t("v45qBgSoft", "Soft")
    val bgGlow: String get() = t("v45qBgGlow", "Glow")
    val bgAurora: String get() = t("v45qBgAurora", "Aurora")
    val codeShape: String get() = t("v45qCodeShape", "Code shape")
    val shapeLiquid: String get() = t("v45qShapeLiquid", "Liquid")
    val shapeDots: String get() = t("v45qShapeDots", "Dots")
    val shapeRounded: String get() = t("v45qShapeRounded", "Rounded")
    val shapeClassic: String get() = t("v45qShapeClassic", "Classic")
    val emojiNote: String get() = t("v45qEmojiNote", "Emojis float around the card and never cover the code.")
    val quickPicks: String get() = t("v45qQuickPicks", "Quick picks")
    val shareImage: String get() = t("v45qShareImage", "Share QR")
    val copyHint: String get() = t("v45qCopyHint", "Tap to copy the link, hold to share it")
    val shareFailed: String get() = t("v45qShareFailed", "Couldn't share the image")
}
