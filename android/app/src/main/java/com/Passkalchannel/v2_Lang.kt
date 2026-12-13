// Languages: English / Arabic from assets/lang/en.json and assets/lang/ar.json.
// Lang picks the language, Txt gives every text (same names as before), Fmt2 formats dates in that language.
package com.Passkalchannel

import android.content.Context
import android.content.res.Configuration
import java.io.InputStream
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import org.json.JSONObject

object Lang {
    private const val PREFS = "passkal_lang"
    private var loadedCode: String? = null
    private var table: Map<String, String> = emptyMap()
    private var fallback: Map<String, String> = emptyMap()

    /** "en" or "ar". First run follows the phone language. */
    fun code(ctx: Context): String {
        val saved = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lang", null)
        if (saved != null) return saved
        return if (Locale.getDefault().language == "ar") "ar" else "en"
    }

    fun set(ctx: Context, code: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("lang", code).apply()
        loadedCode = null
        ensure(ctx)
    }

    fun isArabic(ctx: Context): Boolean = code(ctx) == "ar"

    /** Arabic with Latin digits (123), English otherwise. */
    fun locale(code: String): Locale =
        if (code == "ar") Locale.forLanguageTag("ar-u-nu-latn") else Locale.forLanguageTag("en")

    fun ensure(ctx: Context) {
        val c = code(ctx)
        if (c == loadedCode) return
        // English built in, so the app still has words if the json files are missing.
        fallback = BuiltInEnglish.map + read(ctx, "en")
        table = if (c == "en") fallback else read(ctx, c)
        loadedCode = c
        Locale.setDefault(locale(c))
    }

    private fun read(ctx: Context, c: String): Map<String, String> = try {
        val text = LangPack.text(ctx, c) ?: AssetFiles.open(ctx, "lang/$c.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val o = JSONObject(text)
        val keys = o.keys()
        val map = HashMap<String, String>()
        while (keys.hasNext()) {
            val k = keys.next()
            map[k] = o.optString(k)
        }
        map
    } catch (e: Throwable) { Watch.caught(e, "v2_Lang.kt:60");
        emptyMap()
    }

    operator fun get(key: String): String = table[key] ?: fallback[key] ?: key

    /** Puts the chosen language (and its direction) on [ctx]'s resources, keeping everything else. */
    @Suppress("DEPRECATION")
    fun apply(ctx: Context) {
        ensure(ctx)
        val loc = locale(code(ctx))
        val res = ctx.resources
        val conf = Configuration(res.configuration)
        conf.setLocale(loc)
        conf.setLayoutDirection(loc)
        res.updateConfiguration(conf, res.displayMetrics)
    }

    /** A context whose locale + layout direction follow the chosen language (RTL for Arabic). */
    fun wrap(base: Context): Context {
        ensure(base)
        val loc = locale(code(base))
        val conf = Configuration(base.resources.configuration)
        conf.setLocale(loc)
        conf.setLayoutDirection(loc)
        return base.createConfigurationContext(conf)
    }
}

/** Copy of assets/lang/en.json inside the code (used only when a text is missing). */
object BuiltInEnglish {
    val map: Map<String, String> by lazy {
        hashMapOf(
        "passkalTitle" to "Passkal",
        "passkalSubtitle" to "Log in without a phone number. Your name and a private key are all you need.",
        "enterYourName" to "Enter your name",
        "loginPasskal" to "Log in with Passkal",
        "loginKeyTitle" to "Log in with Passkal",
        "loginKeySubtitle" to "Paste your 64-character Passkal key to log in.",
        "keyNotFound" to "No account uses this key",
        "keyBadFormat" to "A Passkal key has 64 characters",
        "keyLooksRight" to "Looks like a Passkal key",
        "loggingIn" to "Logging in…",
        "nameTitle" to "What's your name?",
        "nameSubtitle" to "Enter your first and last name",
        "firstName" to "First name",
        "lastName" to "Last name",
        "logIn" to "Log in",
        "keyTitle" to "Your Passkal key",
        "keySubtitle" to "This private key is your login. Copy it and keep it somewhere safe.",
        "keyGenerating" to "Creating your key…",
        "copyKey" to "Copy key",
        "keyCopied" to "Key copied",
        "confirmTitle" to "Confirm your key",
        "confirmSubtitle" to "Paste the key you just copied to make sure it's saved.",
        "yourKey" to "Your key",
        "pasteKey" to "Paste key",
        "keyMatches" to "Key confirmed",
        "keyMismatch" to "This key doesn't match",
        "confirmDialogTitle" to "Log in to Passkal?",
        "confirmDialogBody" to "Make sure your key is saved. Without it you can't log in again.",
        "confirm" to "Confirm",
        "cancel" to "Cancel",
        "back" to "Back",
        "brand" to "Monogram",
        "allChats" to "All Chats",
        "searchChats" to "Search chats",
        "search" to "Search",
        "close" to "Close",
        "emptyTitle" to "No channels yet",
        "emptyBody" to "Channels you create or join will show up here",
        "searchEmptyTitle" to "No results",
        "searchEmptyBody" to "Nothing matches your search",
        "newChannel" to "New channel",
        "comingSoon" to "Coming soon",
        "selectedCount" to "%d selected",
        "delete" to "Delete",
        "deleteChannelsTitle" to "Delete %d channels?",
        "deleteChannelTitle" to "Delete channel?",
        "deleteChannelBody" to "The channel and all its posts will be removed from this phone.",
        "deleteDemoBody" to "This demo channel will be removed from your list.",
        "logOut" to "Log out",
        "logOutBody" to "You will need your Passkal key to log in again.",
        "yesterday" to "Yesterday",
        "today" to "Today",
        "photo" to "Photo",
        "mute" to "Mute",
        "unmute" to "Unmute",
        "channel" to "Channel",
        "subscribersSuffix" to "subscribers",
        "subscribersLabel" to "Subscribers",
        "openChannel" to "Open channel",
        "info" to "Info",
        "username" to "Username",
        "bio" to "Bio",
        "telegramId" to "Telegram ID",
        "edited" to "edited",
        "copied" to "Copied",
        "channelCreated" to "Channel created",
        "message" to "Message",
        "send" to "Send",
        "attachPhoto" to "Photo",
        "removeAttachment" to "Remove",
        "deletePostTitle" to "Delete post?",
        "deletePostBody" to "This post will be deleted for everyone.",
        "edit" to "Edit",
        "inviteLink" to "Invite link",
        "publicChannel" to "Public channel",
        "privateChannel" to "Private channel",
        "oneSubscriber" to "1 subscriber",
        "newChannelTitle" to "New channel",
        "editChannelTitle" to "Edit channel",
        "save" to "Save",
        "channelName" to "Channel name",
        "description" to "Description (optional)",
        "setPhoto" to "Set photo",
        "changePhoto" to "Change photo",
        "removePhoto" to "Remove photo",
        "channelType" to "Channel type",
        "typePublic" to "Public",
        "typePublicBody" to "Anyone can find the channel in search and join",
        "typePrivate" to "Private",
        "typePrivateBody" to "Only people with an invite link can join",
        "usernameHint" to "Username",
        "usernameShort" to "Usernames must have at least 5 characters",
        "usernameChars" to "Use only a-z, 0-9 and underscores",
        "usernameStart" to "Usernames must start with a letter",
        "usernameTaken" to "This username is already taken",
        "usernameFree" to "t.me/%s is available",
        "privateLinkNote" to "People can join with this link. You can share it after creating the channel.",
        "profileTitle" to "Profile",
        "passkalAccount" to "Passkal account",
        "name" to "Name",
        "passkalKey" to "Passkal key",
        "myChannels" to "My channels",
        "account" to "Account",
        "logOutQuestion" to "Log out?",
        "settings" to "Settings",
        "language" to "Language",
        "languageEnglish" to "English",
        "languageArabic" to "العربية",
        "languageNote" to "The app restarts in the new language.",
        "languageChanged" to "Language changed",
        "appearance" to "Appearance",
        "editProfile" to "Edit profile",
        "firstNameMax" to "Name",
        "bioLabel" to "Bio",
        "bioHint" to "A few words about you",
        "profileUsername" to "Username",
        "usernameRuleV2" to "4 to 8 English letters or numbers",
        "usernameTooShortV2" to "At least 4 characters",
        "usernameTooLongV2" to "No more than 8 characters",
        "usernameBadCharsV2" to "Only English letters a-z and numbers 0-9",
        "usernameTakenV2" to "This username is already taken",
        "usernameFreeV2" to "@%s is available",
        "nameRequired" to "Name can't be empty",
        "saved" to "Saved",
        "noUsername" to "No username",
        "noBio" to "No bio yet",
        "changePhotoProfile" to "Change photo",
        "joinChannel" to "Join channel",
        "joined" to "You joined %s",
        "leaveChannel" to "Leave channel",
        "leaveChannelBody" to "You will stop seeing new posts from this channel.",
        "left" to "You left %s",
        "pin" to "Pin",
        "unpin" to "Unpin",
        "pinned" to "Pinned",
        "unpinned" to "Unpinned",
        "copy" to "Copy",
        "copyCode" to "Copy code",
        "copyText" to "Copy text",
        "messageCopied" to "Message copied",
        "codeCopied" to "Code copied",
        "views" to "views",
        "openPhoto" to "Open photo",
        "searchInChannel" to "Search in channel",
        "searchResults" to "%1\$d of %2\$d",
        "noResults" to "No results",
        "photos" to "Photos",
        "gallery" to "Gallery",
        "allowPhotos" to "Allow access to photos",
        "allowPhotosBody" to "Passkal needs access to your photos to show them here.",
        "allow" to "Allow",
        "openGallery" to "Open gallery",
        "addCaption" to "Add a caption…",
        "selectedPhotos" to "%d selected",
        "noPhotos" to "No photos on this phone",
        "saveToGallery" to "Save to gallery",
        "photoSaved" to "Photo downloaded",
        "saveFailed" to "Could not save the photo",
        "more" to "More",
        "crop" to "Crop",
        "adjust" to "Adjust",
        "rotate" to "Rotate",
        "aspectRatio" to "Aspect ratio",
        "reset" to "Reset",
        "done" to "Done",
        "free" to "Free",
        "original" to "Original",
        "square" to "Square",
        "brightness" to "Brightness",
        "contrast" to "Contrast",
        "saturation" to "Saturation",
        "warmth" to "Warmth",
        "editorBusy" to "Saving…",
        "cantOpenPhoto" to "Could not open the picture",
        )
    }
}

/** Opens a file from assets; if it was added without its folder (e.g. "en.json" instead of "lang/en.json"), finds it anyway. */
object AssetFiles {
    fun open(ctx: Context, path: String): InputStream = try {
        ctx.assets.open(path)
    } catch (e: Throwable) { Watch.caught(e, "v2_Lang.kt:275");
        ctx.assets.open(path.substringAfterLast('/'))
    }
}

/** Every text in the app (the keys of assets/lang/en.json and ar.json). */
object Txt {
    val passkalTitle: String get() = Lang["passkalTitle"]
    val passkalSubtitle: String get() = Lang["passkalSubtitle"]
    val enterYourName: String get() = Lang["enterYourName"]
    val loginPasskal: String get() = Lang["loginPasskal"]
    val loginKeyTitle: String get() = Lang["loginKeyTitle"]
    val loginKeySubtitle: String get() = Lang["loginKeySubtitle"]
    val keyNotFound: String get() = Lang["keyNotFound"]
    val keyBadFormat: String get() = Lang["keyBadFormat"]
    val keyLooksRight: String get() = Lang["keyLooksRight"]
    val loggingIn: String get() = Lang["loggingIn"]
    val nameTitle: String get() = Lang["nameTitle"]
    val nameSubtitle: String get() = Lang["nameSubtitle"]
    val firstName: String get() = Lang["firstName"]
    val lastName: String get() = Lang["lastName"]
    val logIn: String get() = Lang["logIn"]
    val keyTitle: String get() = Lang["keyTitle"]
    val keySubtitle: String get() = Lang["keySubtitle"]
    val keyGenerating: String get() = Lang["keyGenerating"]
    val copyKey: String get() = Lang["copyKey"]
    val keyCopied: String get() = Lang["keyCopied"]
    val confirmTitle: String get() = Lang["confirmTitle"]
    val confirmSubtitle: String get() = Lang["confirmSubtitle"]
    val yourKey: String get() = Lang["yourKey"]
    val pasteKey: String get() = Lang["pasteKey"]
    val keyMatches: String get() = Lang["keyMatches"]
    val keyMismatch: String get() = Lang["keyMismatch"]
    val confirmDialogTitle: String get() = Lang["confirmDialogTitle"]
    val confirmDialogBody: String get() = Lang["confirmDialogBody"]
    val confirm: String get() = Lang["confirm"]
    val cancel: String get() = Lang["cancel"]
    val back: String get() = Lang["back"]
    val brand: String get() = Lang["brand"]
    val allChats: String get() = Lang["allChats"]
    val searchChats: String get() = Lang["searchChats"]
    val search: String get() = Lang["search"]
    val close: String get() = Lang["close"]
    val emptyTitle: String get() = Lang["emptyTitle"]
    val emptyBody: String get() = Lang["emptyBody"]
    val searchEmptyTitle: String get() = Lang["searchEmptyTitle"]
    val searchEmptyBody: String get() = Lang["searchEmptyBody"]
    val newChannel: String get() = Lang["newChannel"]
    val comingSoon: String get() = Lang["comingSoon"]
    val selectedCount: String get() = Lang["selectedCount"]
    val delete: String get() = Lang["delete"]
    val deleteChannelsTitle: String get() = Lang["deleteChannelsTitle"]
    val deleteChannelTitle: String get() = Lang["deleteChannelTitle"]
    val deleteChannelBody: String get() = Lang["deleteChannelBody"]
    val deleteDemoBody: String get() = Lang["deleteDemoBody"]
    val logOut: String get() = Lang["logOut"]
    val logOutBody: String get() = Lang["logOutBody"]
    val yesterday: String get() = Lang["yesterday"]
    val today: String get() = Lang["today"]
    val photo: String get() = Lang["photo"]
    val mute: String get() = Lang["mute"]
    val unmute: String get() = Lang["unmute"]
    val channel: String get() = Lang["channel"]
    val subscribersSuffix: String get() = Lang["subscribersSuffix"]
    val subscribersLabel: String get() = Lang["subscribersLabel"]
    val openChannel: String get() = Lang["openChannel"]
    val info: String get() = Lang["info"]
    val username: String get() = Lang["username"]
    val bio: String get() = Lang["bio"]
    val telegramId: String get() = Lang["telegramId"]
    val edited: String get() = Lang["edited"]
    val copied: String get() = Lang["copied"]
    val channelCreated: String get() = Lang["channelCreated"]
    val message: String get() = Lang["message"]
    val send: String get() = Lang["send"]
    val attachPhoto: String get() = Lang["attachPhoto"]
    val removeAttachment: String get() = Lang["removeAttachment"]
    val deletePostTitle: String get() = Lang["deletePostTitle"]
    val deletePostBody: String get() = Lang["deletePostBody"]
    val edit: String get() = Lang["edit"]
    val inviteLink: String get() = Lang["inviteLink"]
    val publicChannel: String get() = Lang["publicChannel"]
    val privateChannel: String get() = Lang["privateChannel"]
    val oneSubscriber: String get() = Lang["oneSubscriber"]
    val newChannelTitle: String get() = Lang["newChannelTitle"]
    val editChannelTitle: String get() = Lang["editChannelTitle"]
    val save: String get() = Lang["save"]
    val channelName: String get() = Lang["channelName"]
    val description: String get() = Lang["description"]
    val setPhoto: String get() = Lang["setPhoto"]
    val changePhoto: String get() = Lang["changePhoto"]
    val removePhoto: String get() = Lang["removePhoto"]
    val channelType: String get() = Lang["channelType"]
    val typePublic: String get() = Lang["typePublic"]
    val typePublicBody: String get() = Lang["typePublicBody"]
    val typePrivate: String get() = Lang["typePrivate"]
    val typePrivateBody: String get() = Lang["typePrivateBody"]
    val usernameHint: String get() = Lang["usernameHint"]
    val usernameShort: String get() = Lang["usernameShort"]
    val usernameChars: String get() = Lang["usernameChars"]
    val usernameStart: String get() = Lang["usernameStart"]
    val usernameTaken: String get() = Lang["usernameTaken"]
    val usernameFree: String get() = Lang["usernameFree"]
    val privateLinkNote: String get() = Lang["privateLinkNote"]
    val profileTitle: String get() = Lang["profileTitle"]
    val passkalAccount: String get() = Lang["passkalAccount"]
    val name: String get() = Lang["name"]
    val passkalKey: String get() = Lang["passkalKey"]
    val myChannels: String get() = Lang["myChannels"]
    val account: String get() = Lang["account"]
    val logOutQuestion: String get() = Lang["logOutQuestion"]
    val settings: String get() = Lang["settings"]
    val language: String get() = Lang["language"]
    val languageEnglish: String get() = Lang["languageEnglish"]
    val languageArabic: String get() = Lang["languageArabic"]
    val languageNote: String get() = Lang["languageNote"]
    val languageChanged: String get() = Lang["languageChanged"]
    val appearance: String get() = Lang["appearance"]
    val editProfile: String get() = Lang["editProfile"]
    val firstNameMax: String get() = Lang["firstNameMax"]
    val bioLabel: String get() = Lang["bioLabel"]
    val bioHint: String get() = Lang["bioHint"]
    val profileUsername: String get() = Lang["profileUsername"]
    val usernameRuleV2: String get() = Lang["usernameRuleV2"]
    val usernameTooShortV2: String get() = Lang["usernameTooShortV2"]
    val usernameTooLongV2: String get() = Lang["usernameTooLongV2"]
    val usernameBadCharsV2: String get() = Lang["usernameBadCharsV2"]
    val usernameTakenV2: String get() = Lang["usernameTakenV2"]
    val usernameFreeV2: String get() = Lang["usernameFreeV2"]
    val nameRequired: String get() = Lang["nameRequired"]
    val saved: String get() = Lang["saved"]
    val noUsername: String get() = Lang["noUsername"]
    val noBio: String get() = Lang["noBio"]
    val changePhotoProfile: String get() = Lang["changePhotoProfile"]
    val joinChannel: String get() = Lang["joinChannel"]
    val joined: String get() = Lang["joined"]
    val leaveChannel: String get() = Lang["leaveChannel"]
    val leaveChannelBody: String get() = Lang["leaveChannelBody"]
    val left: String get() = Lang["left"]
    val pin: String get() = Lang["pin"]
    val unpin: String get() = Lang["unpin"]
    val pinned: String get() = Lang["pinned"]
    val unpinned: String get() = Lang["unpinned"]
    val copy: String get() = Lang["copy"]
    val copyCode: String get() = Lang["copyCode"]
    val copyText: String get() = Lang["copyText"]
    val messageCopied: String get() = Lang["messageCopied"]
    val codeCopied: String get() = Lang["codeCopied"]
    val views: String get() = Lang["views"]
    val openPhoto: String get() = Lang["openPhoto"]
    val searchInChannel: String get() = Lang["searchInChannel"]
    val searchResults: String get() = Lang["searchResults"]
    val noResults: String get() = Lang["noResults"]
    val photos: String get() = Lang["photos"]
    val gallery: String get() = Lang["gallery"]
    val allowPhotos: String get() = Lang["allowPhotos"]
    val allowPhotosBody: String get() = Lang["allowPhotosBody"]
    val allow: String get() = Lang["allow"]
    val openGallery: String get() = Lang["openGallery"]
    val addCaption: String get() = Lang["addCaption"]
    val selectedPhotos: String get() = Lang["selectedPhotos"]
    val noPhotos: String get() = Lang["noPhotos"]
    val saveToGallery: String get() = Lang["saveToGallery"]
    val photoSaved: String get() = Lang["photoSaved"]
    val saveFailed: String get() = Lang["saveFailed"]
    val more: String get() = Lang["more"]
    val crop: String get() = Lang["crop"]
    val adjust: String get() = Lang["adjust"]
    val rotate: String get() = Lang["rotate"]
    val aspectRatio: String get() = Lang["aspectRatio"]
    val reset: String get() = Lang["reset"]
    val done: String get() = Lang["done"]
    val free: String get() = Lang["free"]
    val original: String get() = Lang["original"]
    val square: String get() = Lang["square"]
    val brightness: String get() = Lang["brightness"]
    val contrast: String get() = Lang["contrast"]
    val saturation: String get() = Lang["saturation"]
    val warmth: String get() = Lang["warmth"]
    val editorBusy: String get() = Lang["editorBusy"]
    val cantOpenPhoto: String get() = Lang["cantOpenPhoto"]
}

/** Dates and numbers like Monogram, in the chosen language (Latin digits). */
object Fmt2 {
    private fun cal(sec: Long) = Calendar.getInstance().apply { timeInMillis = sec * 1000L }

    private fun daysBetween(then: Long, now: Long): Int {
        val a = cal(then).apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }
        val b = cal(now).apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }
        return Math.round((b.timeInMillis - a.timeInMillis) / 86_400_000.0).toInt()
    }

    private fun loc(): Locale = Locale.getDefault()

    fun chatTime(sec: Long): String {
        val now = System.currentTimeMillis() / 1000L
        val then = cal(sec)
        return when (daysBetween(sec, now)) {
            0 -> String.format(Locale.US, "%02d:%02d", then.get(Calendar.HOUR_OF_DAY), then.get(Calendar.MINUTE))
            1 -> Txt.yesterday
            else -> SimpleDateFormat("d MMM", loc()).format(Date(sec * 1000L))
        }
    }

    fun messageTime(ctx: Context, sec: Long): String {
        val pattern = if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a"
        return SimpleDateFormat(pattern, loc()).format(Date(sec * 1000L)).replace(' ', '\u00A0')
    }

    fun dayLabel(sec: Long): String {
        val now = System.currentTimeMillis() / 1000L
        val diff = daysBetween(sec, now)
        return when {
            diff == 0 -> Txt.today
            diff == 1 -> Txt.yesterday
            diff in 2..6 -> SimpleDateFormat("EEEE", loc()).format(Date(sec * 1000L))
            cal(sec).get(Calendar.YEAR) == cal(now).get(Calendar.YEAR) -> SimpleDateFormat("d MMMM", loc()).format(Date(sec * 1000L))
            else -> SimpleDateFormat("d MMMM yyyy", loc()).format(Date(sec * 1000L))
        }
    }

    fun sameDay(a: Long, b: Long): Boolean {
        val x = cal(a)
        val y = cal(b)
        return x.get(Calendar.YEAR) == y.get(Calendar.YEAR) && x.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR)
    }

    fun count(n: Int): String = NumberFormat.getIntegerInstance(Locale.US).format(n)

    /** 1.2K / 3.4M like Telegram view counters. */
    fun short(n: Int): String = when {
        n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000f).replace(".0M", "M")
        n >= 1_000 -> String.format(Locale.US, "%.1fK", n / 1_000f).replace(".0K", "K")
        else -> n.toString()
    }

    fun subscribers(n: Int): String = if (n == 1) Txt.oneSubscriber else "${count(n)} ${Txt.subscribersSuffix}"

    fun format(template: String, vararg args: Any): String = String.format(Locale.US, template, *args)
}
