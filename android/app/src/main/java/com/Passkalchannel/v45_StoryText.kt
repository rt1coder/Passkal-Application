// v45 story texts (viewer, row at the top, replies, hearts, publishing). Read from assets/lang/<language>.json,
// English as fallback.
package com.Passkalchannel

object TxStory45 {
    private fun t(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }

    val justNow: String get() = t("v45sJustNow", "just now")
    val minAgo: String get() = t("v45sMinAgo", "%d min ago")
    val hoursAgo: String get() = t("v45sHoursAgo", "%d h ago")
    val addShort: String get() = t("v45sAddShort", "Add story")
    val pickChannel: String get() = t("v45sPickChannel", "Add a story to…")
    val publishing: String get() = t("v45sPublishing", "Publishing…")
    val notSent: String get() = t("v45sNotSent", "Not sent")
    val failedTitle: String get() = t("v45sFailedTitle", "The story wasn't published")
    val retry: String get() = t("v45sRetry", "Try again")
    val discard: String get() = t("v45sDiscard", "Discard")
    val replyHint: String get() = t("v45sReplyHint", "Reply privately…")
    val replyTitle: String get() = t("v45sReplyTitle", "Reply to the story")
    val replyBody: String get() = t("v45sReplyBody", "Only the channel's team will see your reply, in its messages.")
    val replyTag: String get() = t("v45sReplyTag", "↩ Reply to your story:")
    val replySent: String get() = t("v45sReplySent", "Your reply was sent to the channel.")
    val like: String get() = t("v45sLike", "Like")
    val soundOn: String get() = t("v45sSoundOn", "Turn the sound on")
    val soundOff: String get() = t("v45sSoundOff", "Turn the sound off")
    val viewsAndLikes: String get() = t("v45sViewsAndLikes", "%1\$d views · %2\$d hearts")
    val swipeUpViewers: String get() = t("v45sSwipeUpViewers", "Swipe up to see who watched")
    val uploadingVideo: String get() = t("v45sUploadingVideo", "Uploading the story video… %d%%")
}
