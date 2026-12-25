package com.Passkalchannel

object Tx65 {
    private fun t(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }

    val dmPin: String get() = t("v65DmPin", "Pin")
    val dmPinMax: String get() = t("v65DmPinMax", "You can pin up to 3 chats")

    val channelsLimit: String get() = t("v65ChLimit", "You have reached the limit of 100 channels. Leave one to join another")
    val memberChannelsLimit: String get() = t("v65MemberChLimit", "This member has reached the limit of 100 channels")

    val learnMore: String get() = t("v65LearnMore", "Learn more")
    val learnClose: String get() = t("v65LearnClose", "Got it")
    val learnTitle: String get() = t("v65LearnTitle", "How reports work in private channels")
    val learnP1Title: String get() = t("v65LearnP1T", "Sealed messages")
    val learnP1: String get() = t("v65LearnP1", "Private channels are end-to-end encrypted. Only the members' own devices can read the posts.")
    val learnP2Title: String get() = t("v65LearnP2T", "We cannot see posts")
    val learnP2: String get() = t("v65LearnP2", "Passkal has no permission to view posts inside private channels, so we cannot review them ourselves.")
    val learnP3Title: String get() = t("v65LearnP3T", "Your evidence")
    val learnP3: String get() = t("v65LearnP3", "A report relies only on a video that you record yourself showing the violating messages inside the channel.")
    val learnP4Title: String get() = t("v65LearnP4T", "What is a violation")
    val learnP4: String get() = t("v65LearnP4", "Messages that break the Terms of Use: child exploitation, violence, fraud, harassment and similar content.")

    val storyDl: String get() = t("v65StoryDl", "Allow downloading")
    val storyDlSub: String get() = t("v65StoryDlSub", "Viewers can save the photo to their phone")

    val share: String get() = t("v65Share", "Share")
    val shareTitle: String get() = t("v65ShareTitle", "Share the post")
    val shareAdd: String get() = t("v65ShareAdd", "Add to story")
    val shareNone: String get() = t("v65ShareNone", "You have no channel to post a story in")
    val sharePick: String get() = t("v65SharePick", "Choose a channel")
    val limitTitle: String get() = t("v65LimitTitle", "You have reached today's limit")
    val limitBody: String get() = t("v65LimitBody", "Each channel can post 3 stories a day. Try again tomorrow")
}
