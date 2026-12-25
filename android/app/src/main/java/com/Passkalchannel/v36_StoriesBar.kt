// v36: the stories row at the top of the channel list (as in Telegram): one circle per joined channel (private ones
// included) that has a story now, unseen first. Filled when the app opens (one request for all channels); a tap
// opens the viewer, which goes on to the next channel's stories by itself.
package com.Passkalchannel

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference

object StoriesBar {
    private val main = Handler(Looper.getMainLooper())
    /** Channels with stories, in the row's order. */
    var ids: List<Long> = emptyList()
        private set
    /** v46: when the server last answered (ok), and with what list of channels (see [sigOf]). */
    private var lastAt = 0L
    private var lastSig = ""
    private var triedAt = 0L
    private var failed = false
    private var asking = false
    /** A warm asked for while a request was out: 0 none, 1 if something changed, 2 forced. */
    private var again = 0
    /** The account the row (and the stories kept in memory) belong to. */
    private var forUid = ""
    /** Channels whose stories (at that expiry) this account may not see: the server said so already. */
    private val none = HashMap<Long, Long>()
    private val hear = ArrayList<WeakReference<() -> Unit>>()

    fun listen(f: () -> Unit) {
        hear.removeAll { it.get() == null }
        if (hear.none { it.get() === f }) hear.add(WeakReference(f))
    }

    private fun changed() = hear.toList().forEach { it.get()?.invoke() }

    /**
     * v46: another account signed in: the row and the stories kept in memory were the other account's (some may be
     * for chosen members only), so they go, and this account's are asked for. The same account signing in again
     * keeps them on screen while they refresh.
     */
    private fun sameAccount(ctx: Context) {
        val who = Session.key(ctx)
        if (who == forUid) return
        forUid = who
        if (ids.isNotEmpty()) ids = emptyList()
        lastAt = 0L
        lastSig = ""
        triedAt = 0L
        failed = false
        none.clear()
        Stories.clearAll()
    }

    /** Joined channels that have a story now (as this phone knows it), newest first. */
    private fun wanted(app: Context, now: Long): List<Channel> =
        Demo.channels.filter { it.cloud && !it.preview && it.removed.isEmpty() && !ChBan.has(app, it.id) && ChExtra.story(app, it.id) > now }
            .sortedByDescending { it.lastAt }.take(20)

    /** What the row was asked for: each channel and its story time (a new story moves it), in a fixed order. */
    private fun sigOf(app: Context, list: List<Channel>): String =
        list.map { it.id to ChExtra.story(app, it.id) }.filter { none[it.first] != it.second }
            .sortedBy { it.first }.joinToString(",") { "${it.first}:${it.second}" }

    /**
     * Asks the server for the stories of every joined channel that has one now (20 at most, one request).
     * v46: on a screen coming back at most every 30 s; with [ifChanged] (after the channel list came down) only when
     * a channel got a story, a story ended or the last try failed; [force] always. The row keeps what it has while
     * it asks, and a failed try (no network, locked) doesn't stop the next one.
     */
    fun warm(ctx: Context, force: Boolean = false, ifChanged: Boolean = false) {
        Stories.attach(ctx)
        if (!Backend.REMOTE || !Session.loggedIn(ctx)) return
        val app = ctx.applicationContext
        sameAccount(app)
        if (asking) {
            again = maxOf(again, if (force) 2 else 1)
            return
        }
        val now = System.currentTimeMillis()
        Demo.load(app)
        val want = wanted(app, now)
        val sig = sigOf(app, want)
        if (!force) {
            val fresh = lastAt > 0L && !failed && sig == lastSig
            if (fresh && (ifChanged || now - lastAt < 30_000L)) return
            if (failed && now - triedAt < 5_000L) return
        }
        if (want.isEmpty()) {
            lastAt = now
            lastSig = sig
            failed = false
            if (ids.isNotEmpty()) {
                ids = emptyList()
                changed()
            }
            return
        }
        asking = true
        triedAt = now
        val uid = forUid
        val body = JSONObject().put("channels", JSONArray().also { a -> want.forEach { a.put(it.id) } })
        Api.call(app, "POST", "/v1/stories/feed", body) { r ->
            asking = false
            val items = r.data?.optJSONArray("items")
            if (Session.key(app) != uid) {
                // Signed out (or another account) meanwhile: this answer isn't for the row any more.
            } else if (!r.ok || items == null) {
                failed = true
            } else {
                val got = ArrayList<Long>()
                for (i in 0 until items.length()) {
                    val o = items.optJSONObject(i) ?: continue
                    val id = o.optLong("channel")
                    val arr = o.optJSONArray("stories") ?: continue
                    if (arr.length() == 0) continue
                    Stories.put(id, arr)
                    got.add(id)
                    none.remove(id)
                }
                want.filter { it.id !in got }.forEach {
                    none[it.id] = ChExtra.story(app, it.id)
                    ChExtra.put(app, it.id, "story", 0L)
                }
                failed = false
                lastAt = System.currentTimeMillis()
                lastSig = sigOf(app, wanted(app, lastAt))
                ids = order(app, got)
                changed()
                preload(app)
            }
            val next = again
            again = 0
            if (next > 0) warm(app, force = next == 2, ifChanged = next == 1)
        }
    }

    /** Unseen first (newest story first), then the ones already watched. */
    private fun order(ctx: Context, list: List<Long>): List<Long> = list.sortedWith(compareBy<Long> {
        val arr = Stories.cached(it) ?: JSONArray()
        if (Stories.ringKind(ctx, arr) == 3) 1 else 0
    }.thenByDescending {
        val arr = Stories.cached(it) ?: JSONArray()
        arr.optJSONObject(arr.length() - 1)?.optLong("at") ?: 0L
    })

    /** The first picture of each channel's next story comes down now, so it opens at once. */
    private fun preload(app: Context) {
        // v38: every story of the row comes down in the background (pictures, and videos up to 40 MB), so it
        // opens from the phone at once, the first time and every time after.
        ids.take(12).forEach { id ->
            val arr = Stories.cached(id) ?: return@forEach
            for (k in 0 until arr.length()) {
                val m = CloudMedia.from(arr.optJSONObject(k)?.optJSONObject("media") ?: continue) ?: continue
                if (m.isPhoto) {
                    val target = MediaFiles.target(app, m.id, "photo", "")
                    if (!target.exists() || target.length() == 0L) Transfer.download(app, m.id, target, m.size, {}) { }
                } else if (m.size in 1..(40L * 1024 * 1024) && VideoGet.ready(app, m) == null && VideoGet.progress(m.id) == null) VideoGet.start(app, m)
            }
        }
    }

    /** v45: the channels where this account may add a story (the "add story" circle at the start of the row). */
    private fun mine(): List<Channel> =
        if (!Backend.REMOTE) emptyList()
        else Demo.channels.filter { it.cloud && it.can("post") && !it.official && it.removed.isEmpty() && !it.preview }

    /** The row itself (null when no joined channel has a story and this account can't add one). */
    fun view(a: V3Activity, s: Mg): View? {
        sameAccount(a)
        val list = ids.mapNotNull { Demo.find(it) }
        val own = mine()
        if (list.isEmpty() && own.isEmpty()) return null
        val hs = HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(a.dp(8), a.dp(10), a.dp(8), a.dp(8))
        }
        val row = a.row()
        if (own.isNotEmpty()) row.addView(addCell(a, s, own))
        list.forEachIndexed { i, ch ->
            val cell = cell(a, s)
            cell.setOnClickListener { V35StoryActivity.openChain(a, list.map { it.id }, i) }
            val ring = StoryRing(a)
            ring.smooth = false
            ring.addView(AvatarView(a, ch.title, 56, ch.photoPath), flp(a.dp(56), a.dp(56), Gravity.CENTER))
            ring.kind = Stories.ringKind(a, Stories.cached(ch.id) ?: JSONArray())
            ring.watch = longArrayOf(ch.id)
            cell.addView(ring, lp(a.dp(66), a.dp(66)))
            val seen = ring.kind == 3
            cell.addView(label(a, ch.title, if (seen) s.onSurfaceVariant else s.onSurface), labelLp(a))
            row.addView(cell)
        }
        hs.addView(row)
        val box = a.column()
        box.addView(hs, lp(MATCH, WRAP))
        box.addView(View(a).apply { setBackgroundColor(alpha(s.outlineVariant, 0.5f)) }, lp(MATCH, 1))
        return box
    }

    /** One circle of the row: it sinks a little under the finger. */
    private fun cell(a: V3Activity, s: Mg): LinearLayout {
        val cell = a.column()
        cell.gravity = Gravity.CENTER_HORIZONTAL
        cell.setPadding(a.dp(5), 0, a.dp(5), 0)
        cell.background = rippleRound(s.onSurface, a.dpf(14f))
        cell.isClickable = true
        cell.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(120).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }
            false
        }
        return cell
    }

    private fun label(a: V3Activity, t: String, color: Int): TextView {
        val tv = a.text(t, Ty.labelSmall, color, 1)
        tv.gravity = Gravity.CENTER
        tv.ellipsize = TextUtils.TruncateAt.END
        tv.maxWidth = a.dp(70)
        return tv
    }

    private fun labelLp(a: V3Activity): LinearLayout.LayoutParams =
        lp(a.dp(70), LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = a.dp(5) }

    /**
     * v45: "Add story": the channel's picture with a blue plus (or a plain circle when there are several channels).
     * While a story goes up its ring turns and the label says so; when it failed the ring is red and a tap offers to
     * try again.
     */
    private fun addCell(a: V3Activity, s: Mg, own: List<Channel>): View {
        val ids = own.map { it.id }.toLongArray()
        val cell = cell(a, s)
        val holder = FrameLayout(a)
        val ring = StoryRing(a)
        ring.smooth = false
        if (own.size == 1) {
            val ch = own[0]
            ring.addView(AvatarView(a, ch.title, 56, ch.photoPath), flp(a.dp(56), a.dp(56), Gravity.CENTER))
        } else {
            val circle = FrameLayout(a)
            circle.background = oval(s.surfaceContainerHigh)
            circle.addView(SvgIcon(a, Icons35.STORY, s.primary), flp(a.dp(28), a.dp(28), Gravity.CENTER))
            ring.addView(circle, flp(a.dp(56), a.dp(56), Gravity.CENTER))
        }
        ring.watch = ids
        holder.addView(ring, flp(MATCH, MATCH))
        if (own.size == 1) holder.addView(StoryPlusBadge(a, s.surface), flp(a.dp(22), a.dp(22), Gravity.BOTTOM or Gravity.END))
        cell.addView(holder, lp(a.dp(66), a.dp(66)))
        val text = label(a, TxStory45.addShort, s.onSurface)
        cell.addView(text, labelLp(a))
        val paint = {
            val up = StoryUploads.anyOf(ids)
            when {
                up == null -> {
                    text.text = TxStory45.addShort
                    text.setTextColor(s.onSurface)
                }
                up.failed != null -> {
                    text.text = TxStory45.notSent
                    text.setTextColor(s.error)
                }
                else -> {
                    text.text = TxStory45.publishing
                    text.setTextColor(s.primary)
                }
            }
        }
        paint()
        // The uploads keep their listeners weakly: the cell holds this one as long as it is on screen.
        val heard: (Long) -> Unit = { id -> if (ids.contains(id)) paint() }
        cell.tag = heard
        StoryUploads.listen(heard)
        cell.contentDescription = TxStory45.addShort
        cell.setOnClickListener {
            val up = StoryUploads.anyOf(ids)
            when {
                up != null && up.failed != null -> {
                    val acts = ArrayList<SheetAction>()
                    val again = up.retry
                    if (again != null) acts.add(SheetAction(TxStory45.retry, R.drawable.ic_refresh) { again() })
                    acts.add(SheetAction(TxStory45.discard, R.drawable.ic_delete, danger = true) { StoryUploads.done(up.channel) })
                    ActionSheet(a, TxStory45.failedTitle, acts).show()
                }
                up != null -> a.note(TxStory45.publishing)
                own.size == 1 -> StoryFlow.add(a, own[0])
                else -> pickChannel(a, s, own)
            }
        }
        return cell
    }

    /** Several channels: which one the story is for. */
    private fun pickChannel(a: V3Activity, s: Mg, own: List<Channel>) {
        val sheet = MgSheet(a)
        val col = a.column()
        col.setPadding(0, 0, 0, a.dp(12))
        col.addView(a.text(TxStory45.pickChannel, Ty.titleLarge, s.onSurface, 1).apply { setPadding(a.dp(24), a.dp(4), a.dp(24), a.dp(10)) }, lp(MATCH, WRAP))
        val inner = a.column()
        for (ch in own) {
            val r = a.row()
            r.setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(8))
            r.background = rippleRect(s.onSurface)
            r.isClickable = true
            r.addView(AvatarView(a, ch.title, 44, ch.photoPath), lp(a.dp(44), a.dp(44)))
            r.addView(a.text(ch.title, Ty.bodyLarge, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = a.dp(14) })
            r.setOnClickListener {
                sheet.close()
                StoryFlow.add(a, ch)
            }
            inner.addView(r, lp(MATCH, WRAP))
        }
        val sc = ScrollView(a)
        sc.isVerticalScrollBarEnabled = false
        sc.addView(inner)
        col.addView(sc, lp(MATCH, WRAP))
        sheet.content.addView(col, flp(MATCH, WRAP))
        sheet.show()
    }

    /** A story was watched: the row re-orders (watched ones move to the end, grey ring). */
    fun seenChanged(ctx: Context) {
        main.post {
            ids = order(ctx.applicationContext, ids)
            changed()
        }
    }
}
