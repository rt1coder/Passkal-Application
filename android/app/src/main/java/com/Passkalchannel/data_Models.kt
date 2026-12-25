// Data: post / channel models, the channel list the app shows, and the programming demo channels.
package com.Passkalchannel

import android.content.Context

class Reaction(val emoji: String, var count: Int, var chosen: Boolean = false)

class Post(
    var id: Int,
    /** Seconds since epoch. */
    val date: Long,
    var text: String,
    /** Demo "photo": a colour gradient. */
    val photo: IntArray? = null,
    val photoAspect: Float = 1.33f,
    var edited: Boolean = false,
    val reactions: MutableList<Reaction> = mutableListOf(),
    /** A real picture saved on this phone (posts you write, or downloaded). */
    var imagePath: String? = null,
) {
    /** On the Passkal server (everyone who may read the channel sees it). */
    var cloud = false

    /** Views counted by the server (each account once). */
    var views = 0

    /** The picture / file on the server (R2). */
    var media: CloudMedia? = null

    /** An album: several pictures / videos in one post (media is then the first of them). */
    var album: List<CloudMedia> = emptyList()

    /** Pictures of an album sent from this phone (shown at once, before and after sending). */
    var localAlbum: List<String> = emptyList()

    /** v36: which of [localAlbum] are videos (shown with a play mark while the album is on its way). */
    var localVideos: Set<Int> = emptySet()

    /** 0 = sent, 1 = on its way (shown at once, clock icon), 2 = failed (red mark, tap to send again). */
    var pending = 0
    /** Discussions on: how many comments (-1 = no discussions), and the last three faces (picture keys). */
    var cmt = -1
    var faces: List<String> = emptyList()

    /** Bold / spoiler / link inside the text, as the server keeps them (JSON array, "" = none). */
    var ents = ""

    /** A finished channel room (JSON: start, end, dur, peak), shown as its own message. */
    var call = ""

    /** Reactions on the server: code (r01…) → how many accounts, in the order they arrived. */
    var rx: LinkedHashMap<String, Int> = LinkedHashMap()

    /** Your own reaction on this post ("" = none). */
    var myRx = ""

    /** v45: a notice from the Passkal team to you only (its id, "n" + 19 letters); "" = a real post. Never saved with the posts. */
    var notice = ""
}

class Channel(
    val id: Long,
    var title: String,
    var username: String,
    var about: String,
    var subscribers: Int,
    var verified: Boolean = false,
    var muted: Boolean = false,
    val pinned: Boolean = false,
    var unread: Int = 0,
    val posts: MutableList<Post>,
    /** Channel picture saved on this phone. */
    var photoPath: String? = null,
    var isPublic: Boolean = true,
    var prot: Boolean = false,
    var inviteLink: String = "",
    /** True for channels you created: you can post, edit and delete. */
    val owned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis() / 1000L,
) {
    /** Nothing leaves this channel: no copy, no saving, no screenshots (private channels, or the owner turned it on). */
    val protect: Boolean get() = !isPublic || prot

    /** The channel's other pictures (server keys, up to 9), shown one after another on its page. */
    var photoKeys: List<String> = emptyList()

    /** Days left before an inactive private channel is deleted (only from the last 7 days; 0 = none). */
    var idleLeft = 0

    /** v63: a sealed private channel (end-to-end encrypted: the server cannot read it). */
    var e2ee = false

    /** v63: a sealed channel you joined but whose welcome has not come yet. */
    var e2eeWait = false

    /** Discussions are on: every post has comments (from the server). */
    var discuss = false

    /** The channel's interest (owner only; required once): which ads may show in it. */
    var interest = ""

    /** v47: all its interests (owner only; 1 to 3, the first = [interest]). */
    var interests: List<String> = emptyList()

    /** You're an admin here: what you may do (from the server, which checks every action itself). */
    var perms: List<String> = emptyList()

    /** The owner may do everything; an admin only what the owner allowed. */
    fun can(p: String): Boolean = owned || perms.contains(p)

    /** Pinned posts (3 at most, newest pin first), from the server. */
    var pins: List<Post> = emptyList()

    /** Bumped on every edit so open screens know to redraw. */
    var version = 0

    /** Lives on the Passkal server (not only on this phone). */
    var cloud = false

    /** Opened from search without joining: shown, never saved, not in the chat list. */
    var preview = false

    /** The server's picture of this channel ("" = none). */
    var photoKey = ""

    /** Last post as the server knows it (for the chat list before the posts are loaded). */
    var lastText = ""
    var lastAt = 0L

    /** Number of the newest post on the server (for the unread count). */
    var lastPid = 0

    /** v47: the highest post number the server ever gave here (deleted posts too), for the read mark. */
    var topPid = 0

    /** The Passkal channel: everyone has it, only the Passkal team posts, it can't be left. */
    var official = false

    /** "" = normal; "deleted" (by its owner or Passkal) or "violation" (its owner was banned). */
    var removed = ""

    /** Change number on the server, and the one the posts on this phone were loaded at. */
    var serverRev = 0L
    var rev = 0L

    /** Reactions the owner allows: "all", "some" ([rxList], in order) or "off". */
    var rxMode = "all"
    var rxList: List<String> = emptyList()

    val last: Post? get() = posts.lastOrNull()
    val lastDate: Long get() = maxOf(last?.date ?: createdAt, lastAt)
    fun nextPostId(): Int = (posts.maxOfOrNull { it.id } ?: 0) + 1
    val link: String get() = PublicLink.web(this)
}

/** Every channel the app shows: yours (saved on the phone) + the demo channels. */
object Demo {
    val channels: MutableList<Channel> = mutableListOf()
    private var loadedFor: String? = null

    /** Call in every screen's onCreate (also restores after Android closes the app). Per account. */
    fun load(ctx: Context) {
        val who = Session.key(ctx)
        if (loadedFor == who) return
        channels.clear()
        channels.addAll(Store.loadOwned(ctx))
        channels.addAll(Store.loadJoined(ctx))
        // With the server on, only real channels: no demo channels.
        if (!Backend.REMOTE) {
            val hidden = Store.hiddenDemo(ctx)
            channels.addAll(SampleChannels.list.filter { it.id !in hidden })
        }
        loadedFor = who
    }

    /** Forget the loaded list (log out). */
    fun reset() {
        channels.clear()
        loadedFor = null
    }

    fun find(id: Long): Channel? = channels.firstOrNull { it.id == id }

    /** Pinned first, then newest first, like the Telegram chat list. */
    fun sorted(): List<Channel> =
        channels.sortedWith(compareByDescending<Channel> { it.pinned }.thenByDescending { it.lastDate })

    fun add(ctx: Context, ch: Channel) {
        channels.add(0, ch)
        save(ctx)
    }

    /** Saves your channels (and their posts) and the server channels you joined. */
    fun save(ctx: Context) {
        Store.saveOwned(ctx, channels.filter { it.owned })
        Store.saveJoined(ctx, channels.filter { !it.owned && it.cloud && !it.preview })
    }

    fun delete(ctx: Context, ch: Channel) {
        channels.remove(ch)
        if (ch.cloud && !ch.owned) {
            save(ctx)
            return
        }
        if (ch.owned) {
            Images.delete(ch.photoPath)
            ch.posts.forEach { Images.delete(it.imagePath) }
            save(ctx)
        } else {
            Store.hideDemo(ctx, ch.id)
        }
    }

    fun usernameTaken(name: String, except: Channel?): Boolean =
        channels.any { it !== except && it.username.equals(name, ignoreCase = true) }
}

/** Programming demo channels (read-only: you can read, mute, react, delete them from your list). */
object SampleChannels {
    private val now = System.currentTimeMillis() / 1000L
    private fun ago(minutes: Int): Long = now - minutes * 60L
    private const val DAY = 24 * 60
    private fun c(hex: Long) = hex.toInt()

    val list: List<Channel> = listOf(
        Channel(
            id = 2001, title = "Kotlin Weekly", username = "kotlin_weekly_demo",
            about = "Kotlin news, tips and code every week.",
            subscribers = 184300, verified = true, pinned = true, unread = 2, createdAt = ago(400 * DAY),
            posts = mutableListOf(
                Post(1, ago(DAY + 320), "Tip: use `buildList { }` when you need to fill a list step by step.\n\nval odd = buildList { for (i in 1..9) if (i % 2 == 1) add(i) }",
                    reactions = mutableListOf(Reaction("🔥", 1240), Reaction("👍", 410))),
                Post(2, ago(95), "Kotlin 2.x: the K2 compiler is now the default. Faster builds, smarter smart casts 🚀",
                    photo = intArrayOf(c(0xFF7F52FF), c(0xFFE24462)), photoAspect = 1.7f,
                    reactions = mutableListOf(Reaction("🚀", 980), Reaction("❤️", 312))),
                Post(3, ago(92), "Read more in the release notes 👇", edited = true),
            ),
        ),
        Channel(
            id = 2002, title = "Android Dev", username = "android_dev_demo",
            about = "Jetpack Compose, Material 3 and Android tips.",
            subscribers = 256900, verified = true, unread = 5, createdAt = ago(600 * DAY),
            posts = mutableListOf(
                Post(1, ago(2 * DAY + 60), "Material 3 Expressive is here: new shapes, springy motion and bigger buttons.",
                    photo = intArrayOf(c(0xFF3DDC84), c(0xFF073042)), photoAspect = 1.5f,
                    reactions = mutableListOf(Reaction("😍", 2100), Reaction("👏", 640))),
                Post(2, ago(240), "Compose tip: remember { } keeps a value across recompositions, rememberSaveable { } also survives rotation.",
                    reactions = mutableListOf(Reaction("💡", 830))),
                Post(3, ago(30), "Which do you use for new apps? 🤔\n1️⃣ Compose\n2️⃣ XML Views",
                    reactions = mutableListOf(Reaction("1️⃣", 3400, true), Reaction("2️⃣", 720))),
            ),
        ),
        Channel(
            id = 2003, title = "عالم البرمجة", username = "code_world_demo",
            about = "دروس ونصائح برمجة: Kotlin و Python وتطوير الويب.",
            subscribers = 87450, unread = 1, createdAt = ago(300 * DAY),
            posts = mutableListOf(
                Post(1, ago(2 * DAY + 100), "نصيحة اليوم: اكتب الشيفرة كأن من سيصونها يعرف عنوانك 😄",
                    reactions = mutableListOf(Reaction("😂", 940), Reaction("💯", 120))),
                Post(2, ago(65), "درس جديد: أساسيات Git في عشر دقائق — commit و branch و merge 👇",
                    photo = intArrayOf(c(0xFF11998E), c(0xFF38EF7D)),
                    reactions = mutableListOf(Reaction("❤️", 356))),
            ),
        ),
        Channel(
            id = 2004, title = "Python Tips", username = "python_tips_demo",
            about = "One small Python trick a day 🐍",
            subscribers = 143200, muted = true, unread = 14, createdAt = ago(500 * DAY),
            posts = mutableListOf(
                Post(1, ago(DAY + 30), "Swap two variables without a temp:\n\na, b = b, a",
                    reactions = mutableListOf(Reaction("🐍", 1500))),
                Post(2, ago(180), "f-strings can do math and formatting:\n\nf\"{price * 1.15:.2f}\"",
                    reactions = mutableListOf(Reaction("👍", 760), Reaction("🔥", 280))),
            ),
        ),
        Channel(
            id = 2005, title = "Git & GitHub", username = "git_tips_demo",
            about = "Git commands you will actually use.",
            subscribers = 64100, createdAt = ago(200 * DAY),
            posts = mutableListOf(
                Post(1, ago(3 * DAY), "Undo the last commit but keep the changes:\n\ngit reset --soft HEAD~1",
                    photo = intArrayOf(c(0xFF24292E), c(0xFF6E5494)), photoAspect = 1.6f,
                    reactions = mutableListOf(Reaction("🙏", 2300))),
            ),
        ),
        Channel(
            id = 2006, title = "تطوير الويب", username = "webdev_ar_demo",
            about = "HTML و CSS و JavaScript بالعربية 🌐",
            subscribers = 39800, muted = true, createdAt = ago(150 * DAY),
            posts = mutableListOf(
                Post(1, ago(5 * DAY), "CSS: لتوسيط عنصر بسهولة استخدم\n\ndisplay: grid; place-items: center;",
                    reactions = mutableListOf(Reaction("😍", 610), Reaction("❤️", 230))),
            ),
        ),
    )
}
