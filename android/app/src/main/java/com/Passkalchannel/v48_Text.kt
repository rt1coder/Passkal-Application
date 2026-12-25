// v48 texts (a video that did not go up, scanning a QR code, replacing a sent video).
// Read from assets/lang/<language>.json, English as fallback.
package com.Passkalchannel

object Tx48 {
    private fun t(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }

    val videoFailed: String get() = t("v48VideoFailed", "Not sent · tap the circle to try again")
    val qrScan: String get() = t("v48QrScan", "Scan QR code")
    val qrHint: String get() = t("v48QrHint", "Point the camera at a Passkal QR code")
    val qrFlash: String get() = t("v48QrFlash", "Flash")
    val qrGallery: String get() = t("v48QrGallery", "From gallery")
    val qrNone: String get() = t("v48QrNone", "No QR code found in this picture.")
    val qrNeedCamera: String get() = t("v48QrNeedCamera", "Allow the camera to scan a QR code.")
    val qrUnknown: String get() = t("v48QrUnknown", "This QR code is not a Passkal link.")
    val qrNoCamera: String get() = t("v48QrNoCamera", "This phone has no camera to scan with.")
    val qrOpenTitle: String get() = t("v48QrOpenTitle", "Open this link?")
    val open: String get() = Lang["open"]
    val replaceVideo: String get() = t("v48ReplaceVideo", "Replace video")
    val ytAllow: String get() = t("v48YtAllow", "Allow %s to play YouTube videos?")
    val ytHolds: String get() = t("v48YtHolds", "%s has YouTube")
    val ytWithdraw: String get() = t("v48YtWithdraw", "Remove YouTube permission for %s")
    val callAsTitle: String get() = t("v48CallAsTitle", "Appear in the call as")
    val callAsChannel: String get() = t("v48CallAsChannel", "The channel")
    val callAsMe: String get() = t("v48CallAsMe", "Your profile")
    val voiceBusyTitle: String get() = t("v48VoiceBusyTitle", "You are in a call")
    val voiceInCallText: String get() = t("v48VoiceInCallText", "You are currently in a call, so you can't use voice chat.")
    val recBusyTitle: String get() = t("v48RecBusyTitle", "Recording a voice message")
    val recBusyText: String get() = t("v48RecBusyText", "You are recording a voice message. Finish it first, then join a call.")
    val recBusyOk: String get() = t("v48RecBusyOk", "OK")
    val callBusyTitle: String get() = t("v48CallBusyTitle", "You are in a call")
    val callBusyText: String get() = t("v48CallBusyText", "You are already in a call. Leave it first, then start or join another.")
    val callBusyBack: String get() = t("v48CallBusyBack", "Back to the call")
    val callBusyClose: String get() = t("v48CallBusyClose", "Close")
    val schedKindPhoto: String get() = t("v48SchedKPhoto", "Photo")
    val schedKindAlbum: String get() = t("v48SchedKAlbum", "Album")
    val schedKindVoice: String get() = t("v48SchedKVoice", "Voice message")
    val schedKindVideo: String get() = t("v48SchedKVideo", "Video")
    val schedKindFile: String get() = t("v48SchedKFile", "File")
    val cmtSelect: String get() = t("v48CmtSelect", "Select")
    val cmtSelectAll: String get() = t("v48CmtSelectAll", "Select all")
    fun cmtDeleteMany(n: Int): String = String.format(java.util.Locale.US, t("v48CmtDeleteMany", "Delete %1\$d comments?"), n)
    val ytLockedNote: String get() = t("v48YtLocked", "Only the owner can allow you to play YouTube")
    val ytBusyTitle: String get() = t("v48YtBusyTitle", "A clip is playing")
    val ytBusyBody: String get() = t("v48YtBusyBody", "A clip is playing. Stop it and continue?")
    val ytContinue: String get() = t("v48YtContinue", "Continue")
    val cmtMediaOff: String get() = t("v48CmtMediaOff", "Voice messages are off in this channel's comments")
    val cmtSettings: String get() = t("v48CmtSettings", "Comment settings")
    val cmtMediaToggleOn: String get() = t("v48CmtMediaOn", "Stop voice messages in comments")
    val cmtMediaToggleOff: String get() = t("v48CmtMediaAllow", "Allow voice messages in comments")
    val cmtClearChannel: String get() = t("v48CmtClearChannel", "Delete all comments in the channel")
    val cmtClearChannelBody: String get() = t("v48CmtClearChannelBody", "Every comment on every post will be deleted for everyone. This cannot be undone.")
    val blockedRow: String get() = t("v57BlockedRow", "Blocked from messaging")
    val blockedEmpty: String get() = t("v57BlockedEmpty", "No one is blocked from messaging")
    val unblock: String get() = t("v57Unblock", "Unblock")
    val blockedSearch: String get() = t("v57BlockedSearch", "Search by name or ID")
    val restrictedRow: String get() = t("v48RestrictedRow", "Restricted from discussions")
    val restrictedRowSub: String get() = t("v48RestrictedRowSub", "People who cannot comment; lift the restriction")
    val restrictedTab: String get() = t("v48RestrictedTab", "Restricted")
    val restrictedEmpty: String get() = t("v48RestrictedEmpty", "No one is restricted")
    val unrestrict: String get() = t("v48Unrestrict", "Unrestrict")
    fun restrictedAt(d: String): String = String.format(java.util.Locale.US, t("v48RestrictedAt", "Restricted %1\$s"), d)
    val ytHide: String get() = t("v48YtHide", "Hide the video")
    val ytPlayingNow: String get() = t("v48YtPlaying", "Video playing in the call")
    val callStripTitle: String get() = t("v48CallStripTitle", "You are in a call")
    val callStripSub: String get() = t("v48CallStripSub", "Tap to return")
    val callShowYt: String get() = t("v48CallShowYt", "Show YouTube")
    val callHideYt: String get() = t("v48CallHideYt", "Hide YouTube")
    val callReturn: String get() = t("v48CallReturn", "Back to the call")
    val schedSub: String get() = t("v48SchedSub", "Choose the day and the time the message will be sent.")
    val schedGo: String get() = t("v48SchedGo", "Schedule")
    val today: String get() = t("v48Today", "Today")
    val tomorrow: String get() = t("v48Tomorrow", "Tomorrow")
    val callBack: String get() = t("v48CallBack", "Call")
    fun callBar(name: String): String = String.format(java.util.Locale.US, t("v48CallBar", "In a call: %s · tap to return"), name)
    val actTitle: String get() = t("v48ActTitle", "Recent actions")
    val actNote: String get() = t("v48ActNote", "Actions are kept for 48 hours, then deleted.")
    val actNone: String get() = t("v48ActNone", "No actions in the last 48 hours.")
    val actSomeone: String get() = t("v48ActSomeone", "Someone")
    val actSub: String get() = t("v48ActSub", "Joins, leaves, admins, picture changes")
    fun act(kind: String, by: String, to: String): String {
        val k = when (kind) {
            "join" -> t("v48ActJoin", "%1\$s joined the channel")
            "leave" -> t("v48ActLeave", "%1\$s left the channel")
            "admin_add" -> t("v48ActAdminAdd", "%1\$s made %2\$s an admin")
            "admin_edit" -> t("v48ActAdminEdit", "%1\$s changed the rights of %2\$s")
            "admin_remove" -> t("v48ActAdminRemove", "%1\$s removed %2\$s as admin")
            "admin_left" -> t("v48ActAdminLeft", "%1\$s stepped down as admin")
            "pic" -> t("v48ActPic", "%1\$s changed the channel picture")
            "ban" -> t("v48ActBan", "%1\$s banned %2\$s")
            "unban" -> t("v48ActUnban", "%1\$s unbanned %2\$s")
            "post_edit" -> t("v48ActPostEdit", "%1\$s edited a post")
            "post_del" -> t("v48ActPostDel", "%1\$s deleted %2\$s")
            "post_pin" -> t("v48ActPostPin", "%1\$s %2\$s")
            "ch_edit" -> t("v48ActChEdit", "%1\$s changed the channel's name, description or link")
            "ch_set" -> t("v48ActChSet", "%1\$s changed the channel settings: %2\$s")
            "ch_photos" -> t("v48ActChPhotos", "%1\$s changed the channel's photos")
            else -> return by
        }
        return String.format(java.util.Locale.US, k, by, to)
    }

    fun actX(kind: String, x: String): String = when (kind) {
        "post_del" -> if (x == "1" || x.isEmpty()) t("v48ActOnePost", "a post") else String.format(java.util.Locale.US, t("v48ActManyPosts", "%1\$s posts"), x)
        "post_pin" -> if (x == "1") t("v48ActPinned", "pinned a post") else t("v48ActUnpinned", "unpinned a post")
        "ch_set" -> x.split(",").filter { it.isNotEmpty() }.joinToString("، ") { k ->
            when (k) {
                "welcome" -> t("v48SetWelcome", "welcome message")
                "color" -> t("v48SetColor", "colour")
                "rbg" -> t("v48SetRbg", "call background")
                "dm" -> t("v48SetDm", "messages")
                "es" -> t("v48SetEs", "name emoji")
                "autodel" -> t("v48SetAutodel", "auto-delete")
                "prot" -> t("v48SetProt", "content protection")
                else -> k
            }
        }
        else -> ""
    }
    val protTitle: String get() = t("v48ProtTitle", "Content protection")
    val protOn: String get() = t("v48ProtOn", "On")
    val protOff: String get() = t("v48ProtOff", "Off")
    val protOnNote: String get() = t("v48ProtOnNote", "Content protection is on")
    val protOffNote: String get() = t("v48ProtOffNote", "Content protection is off")
    val protNote: String get() = t("v48ProtNote", "When on, members can't copy text, save photos or videos, or take screenshots in this channel, and a shared link shows \"Protected content\" instead of the post.")
    val joinedPill: String get() = t("v48Joined", "You joined this channel")
    val upChannel: String get() = t("v48UpChannel", "Uploads")
    val upTitle: String get() = t("v48UpTitle", "Sending your video")
    val upText: String get() = t("v48UpText", "It keeps going while you use other apps.")
    val replaceDone: String get() = t("v48ReplaceDone", "The video was replaced.")
}
