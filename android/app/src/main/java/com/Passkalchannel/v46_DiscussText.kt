// v46 texts for the redesigned discussions (comments) screen and the comments bar under posts.
// Read from assets/lang/<language>.json, English as fallback.
package com.Passkalchannel

import java.util.Locale

object Tx46u {
    private fun t(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }

    val started: String get() = t("v46uStarted", "Discussion started")
    val replyTo: String get() = t("v46uReplyTo", "Reply to %s")
    val loading: String get() = t("v46uLoading", "Loading comments…")
    val loadError: String get() = t("v46uLoadError", "Couldn't load comments. Trying again…")
    val toLatest: String get() = t("v46uToLatest", "Go to the latest comments")
    val showMore: String get() = t("v46uShowMore", "Show more")
    val showLess: String get() = t("v46uShowLess", "Show less")
    private val one: String get() = t("v46uCmtOne", "1 comment")
    private val two: String get() = t("v46uCmtTwo", "2 comments")
    private val many: String get() = t("v46uCmtMany", "%d comments")
    private val other: String get() = t("v46uCmtOther", "%d comments")

    /** "1 comment", "2 comments", "5 comments" (Arabic: تعليق واحد، تعليقان، ٥ تعليقات، ١١ تعليقاً، ١٠٠ تعليق). */
    fun count(n: Int): String {
        val r = n % 100
        val f = when {
            n == 1 -> return one
            n == 2 -> return two
            r in 3..10 -> Tx6.cmtCount
            r in 11..99 -> many
            else -> other
        }
        return String.format(Locale.US, f, n)
    }
}
