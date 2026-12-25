// v35: messages to a channel. The owner switches it on (everyone, or members only) in the channel's settings.
// Each person has their own private chat with the channel (never mixed with anyone else's); the staff see one
// chat per person, with their photo, name and id, and answer inside it. Text up to 1600 letters with formatting
// and moving Passkal emoji, photos, videos and files. The staff can delete a chat (for both sides) and block the
// person: they stay a member, only the message button goes away. Nothing waits: a message shows at once.
package com.Passkalchannel

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** The message button beside Join / Mute (members, when the owner allows it). */
object DmButton {
    private val views = HashMap<Long, java.lang.ref.WeakReference<FrameLayout>>()
    private val badges = HashMap<Long, java.lang.ref.WeakReference<android.widget.TextView>>()

    fun make(a: V3Activity, s: Mg, ch: Channel): View {
        val f = FrameLayout(a).apply {
            background = ripple(s.onSurface, null, oval(Color.WHITE))
            isClickable = true
            contentDescription = Tx35.dmButton
            setPadding(a.dp(4), 0, a.dp(8), 0)
            val m = ChExtra.dm(a, ch.id)
            visibility = if (!ch.owned && (m == 1 || (m == 2 && ChannelPrefs.joined(a, ch)))) View.VISIBLE else View.GONE
        }
        f.addView(IconBox.svg(a, s, Icons35.MESSAGE, s.primary, 44, 22), flp(a.dp(44), a.dp(44), Gravity.CENTER))
        val badge = a.text("", Ty.labelSmall, s.onPrimary, 1).apply {
            gravity = Gravity.CENTER
            minWidth = a.dp(18)
            setPadding(a.dp(4), 0, a.dp(4), 0)
            background = rounded(s.error, a.dpf(9f))
            visibility = View.GONE
        }
        f.addView(badge, flp(WRAP, a.dp(18), Gravity.TOP or Gravity.END))
        f.setOnClickListener { if (Once.ok("dm_open_" + ch.id)) DmOpen.asMember(a, ch) }
        views[ch.id] = java.lang.ref.WeakReference(f)
        badges[ch.id] = java.lang.ref.WeakReference(badge)
        refresh(a, ch)
        return f
    }

    /** A new answer just pulsed in: raise the badge now, no dm/state round-trip. */
    fun bump(chId: Long) {
        badges[chId]?.get()?.let { b ->
            val n = (b.text.toString().toIntOrNull() ?: 0) + 1
            b.visibility = View.VISIBLE
            b.text = if (n > 99) "99+" else n.toString()
        }
    }

    /** Asks the server whether this person may write here, and how many answers are waiting. */
    fun refresh(a: V3Activity, ch: Channel) {
        if (!ch.cloud || ch.owned) return
        Api.call(a, "POST", "/v1/dm/state", JSONObject().put("channel", ch.id)) { r ->
            val d = r.data ?: return@call
            if (!r.ok) return@call
            val v = views[ch.id]?.get() ?: return@call
            // v44: notices from the Passkal team arrive here too (read only), so the button shows when there are some.
            val allowed = d.optBoolean("allowed") || d.optBoolean("inbox")
            if (allowed && v.visibility != View.VISIBLE) {
                v.visibility = View.VISIBLE
                v.scaleX = 0.5f; v.scaleY = 0.5f
                v.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(android.view.animation.OvershootInterpolator(2.5f)).start()
            } else if (!allowed) v.visibility = View.GONE
            val n = d.optInt("unread")
            badges[ch.id]?.get()?.let { b ->
                b.visibility = if (n > 0) View.VISIBLE else View.GONE
                b.text = if (n > 99) "99+" else n.toString()
            }
        }
    }
}

object DmOpen {
    fun asMember(a: Activity, ch: Channel) {
        a.startActivity(Intent(a, V35DmChatActivity::class.java).putExtra("id", ch.id))
    }

    fun asStaff(a: Activity, ch: Channel, uid: String, name: String, photo: String, pid: String) {
        a.startActivity(Intent(a, V35DmChatActivity::class.java).putExtra("id", ch.id).putExtra("uid", uid).putExtra("name", name).putExtra("photo", photo).putExtra("pid", pid))
    }
}

/**
 * Where a finished video goes when it isn't a channel post (a message, a story). The request waiting for it is
 * kept on the phone ([key] "x:..."), so it still goes out if the app was closed while the video was uploading.
 */
object MediaTargets {
    private const val P = "passkal_v35_targets"
    private val hear = HashMap<String, (ApiResult) -> Unit>()

    fun register(ctx: Context, key: String, path: String, body: JSONObject, done: ((ApiResult) -> Unit)? = null) {
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putString(key, JSONObject().put("p", path).put("b", body).toString()).apply()
        if (done != null) hear[key] = done
    }

    fun isMine(key: String): Boolean = key.startsWith("x:")

    fun videoReady(app: Context, key: String, id: String, thumb: String) {
        val sp = app.getSharedPreferences(P, Context.MODE_PRIVATE)
        val o = try { JSONObject(sp.getString(key, null) ?: return) } catch (e: Throwable) { return }
        val body = o.optJSONObject("b") ?: return
        body.put("media", JSONObject().put("id", id).put("thumb", thumb))
        Api.call(app, "POST", o.optString("p"), body) { r ->
            if (r.ok || (r.code in 400..499 && r.code != 429)) sp.edit().remove(key).apply()
            hear.remove(key)?.invoke(r)
        }
    }

    fun videoGone(app: Context, key: String) {
        app.getSharedPreferences(P, Context.MODE_PRIVATE).edit().remove(key).apply()
        hear.remove(key)
    }
}

/* ---------- the staff's inbox: one chat per person ---------- */

class V35DmThreadsActivity : V3Activity() {
    private lateinit var ch: Channel
    private lateinit var list: LinearLayout
    private lateinit var empty: View
    private val pulse: (Long, String) -> Unit = { id, k -> if (::ch.isInitialized && id == ch.id && k == "dmin") load() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ch = Demo.find(intent.getLongExtra("id", 0L)) ?: return finish()
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surfaceContainer)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        val t = column()
        t.addView(text(Tx35.dmInbox, Ty.titleLarge, s.onSurface, 1))
        t.addView(text(ch.title, Ty.bodySmall, s.onSurfaceVariant, 1))
        bar.addView(t, lp(0, WRAP, 1f).apply { marginStart = dp(8) })
        bar.addView(iconButton(R.drawable.ic_block, s.onSurfaceVariant, Tx48.blockedRow) { BlockedSheet(this, ch).show() })
        root.addView(bar, lp(MATCH, dp(64)))
        // v36: choosing chats: "N chosen" and a red delete (both sides, from the server).
        val sb = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            setBackgroundColor(s.surfaceContainerHigh)
            visibility = View.GONE
        }
        sb.addView(iconButton(R.drawable.ic_close, s.onSurface, Txt.cancel) { picked.clear(); show(shown) })
        sb.addView(text("", Ty.titleMedium, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = dp(8) })
        sb.addView(iconButton(R.drawable.ic_push_pin, s.onSurface, Tx65.dmPin) { pinPicked() })
        sb.addView(iconButton(R.drawable.ic_delete, s.error, Txt.delete) { deletePicked() })
        selectBar = sb
        root.addView(sb, lp(MATCH, dp(56)))
        list = column()
        val sv = ScrollView(this).apply { isFillViewport = true }
        val holder = FrameLayout(this)
        holder.addView(list, FrameLayout.LayoutParams(MATCH, WRAP))
        empty = column().apply {
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(80), dp(32), dp(32))
            addView(IconBox.svg(this@V35DmThreadsActivity, s, Icons35.MESSAGE, s.primary, 72, 36))
            addView(text(Tx35.dmInboxEmpty, Ty.bodyLarge, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = dp(14) })
            visibility = View.GONE
        }
        holder.addView(empty, FrameLayout.LayoutParams(MATCH, WRAP))
        sv.addView(holder)
        root.addView(sv, lp(MATCH, 0, 1f))
        setScreen(root, s.surfaceContainer, s.surface)
        Pulse.listen(pulse)
    }

    override fun onResume() {
        super.onResume()
        // v36: the list warmed when the app opened shows at once; the server's answer follows.
        DmCache.threads(ch.id)?.let { show(it) }
        load()
    }

    private var shown: JSONArray = JSONArray()
    private val picked = LinkedHashSet<String>()
    private var selectBar: View? = null

    private fun load() {
        Api.call(this, "POST", "/v1/dm/threads", JSONObject().put("channel", ch.id)) { r ->
            if (isFinishing) return@call
            val arr = r.data?.optJSONArray("threads")
            if (!r.ok || arr == null) return@call errorNote(Cloud.message(r.error ?: "network"))
            DmCache.putThreads(ch.id, arr)
            show(arr)
        }
    }

    private fun pins(): MutableList<String> =
        getSharedPreferences("passkal_v65", MODE_PRIVATE).getString("dmpin_${Session.key(this)}_${ch.id}", "").orEmpty().split(",").filter { it.isNotEmpty() }.toMutableList()

    private fun pinPicked() {
        val ps = pins()
        val ids = picked.toList()
        if (ids.all { it in ps }) ps.removeAll(ids.toSet())
        else for (u in ids) if (u !in ps) {
            if (ps.size >= 3) { errorNote(Tx65.dmPinMax); break }
            ps.add(u)
        }
        getSharedPreferences("passkal_v65", MODE_PRIVATE).edit().putString("dmpin_${Session.key(this)}_${ch.id}", ps.joinToString(",")).apply()
        picked.clear()
        show(shown)
    }

    private fun show(src: JSONArray) {
        val ps = pins()
        val all = (0 until src.length()).mapNotNull { src.optJSONObject(it) }
        val sorted = all.filter { it.optString("uid") in ps }.sortedBy { ps.indexOf(it.optString("uid")) } + all.filter { it.optString("uid") !in ps }
        val arr = JSONArray().also { a -> sorted.forEach { a.put(it) } }
        shown = arr
        list.removeAllViews()
        empty.visibility = if (arr.length() == 0) View.VISIBLE else View.GONE
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.addView(row(o))
        }
        picked.retainAll((0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("uid") }.toSet())
        refreshSelect()
    }

    /** v36: hold a chat to start choosing; then tap more; the bar on top deletes them for both sides. */
    private fun toggle(uid: String) {
        if (!picked.remove(uid)) picked.add(uid)
        show(shown)
    }

    private fun refreshSelect() {
        selectBar?.visibility = if (picked.isEmpty()) View.GONE else View.VISIBLE
        (selectBar as? LinearLayout)?.getChildAt(1)?.let { (it as? android.widget.TextView)?.text = String.format(Locale.US, Tx35.dmPicked, picked.size) }
    }

    private fun deletePicked() {
        val uids = picked.toList()
        if (uids.isEmpty()) return
        Confirm35.show(this, s, Tx35.dmClearTitle, Tx35.dmClearBody, Txt.delete, Txt.cancel) {
            val arr = JSONArray()
            for (i in 0 until shown.length()) shown.optJSONObject(i)?.let { if (it.optString("uid") !in uids) arr.put(it) }
            picked.clear()
            DmCache.putThreads(ch.id, arr)
            uids.forEach { DmCache.drop(ch.id, it) }
            show(arr)
            Api.call(this, "POST", "/v1/dm/clear", JSONObject().put("channel", ch.id).put("uids", JSONArray(uids))) { r ->
                if (isFinishing) return@call
                if (r.ok) note(Tx35.dmCleared) else { errorNote(Cloud.message(r.error ?: "network")); load() }
            }
        }
    }

    private fun row(o: JSONObject): View {
        val uid = o.optString("uid")
        val name = o.optString("name").ifEmpty { "Passkal" }
        val photo = o.optString("photo")
        val pid = o.optString("pid")
        val r = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = if (uid in picked) rounded(alpha(s.primary, 0.14f), 0f) else rippleRect(s.onSurface)
            isClickable = true
            isLongClickable = true
            setOnClickListener {
                if (picked.isNotEmpty()) toggle(uid)
                else if (Once.ok("dm_thread_$uid")) DmOpen.asStaff(this@V35DmThreadsActivity, ch, uid, name, photo, pid)
            }
            setOnLongClickListener { toggle(uid); true }
        }
        val av = AvatarView(this, name, 52, null)
        if (photo.isNotEmpty()) RoomPics.into(this, photo, av)
        r.addView(av, lp(dp(52), dp(52)))
        val t = column()
        val top = row().apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(text(name, Ty.titleMedium, s.onSurface, 1), lp(0, WRAP, 1f))
        top.addView(text(Time3.message(this, o.optLong("last_at") / 1000), Ty.labelSmall, s.onSurfaceVariant, 1))
        t.addView(top)
        val bottom = row().apply { gravity = Gravity.CENTER_VERTICAL }
        val prefix = if (o.optString("last_from") == "c") Tx35.dmYou + " " else ""
        bottom.addView(text(prefix + o.optString("last_text"), Ty.bodyMedium, s.onSurfaceVariant, 1), lp(0, WRAP, 1f))
        val n = o.optInt("unread")
        if (n > 0) bottom.addView(text(if (n > 99) "99+" else n.toString(), Ty.labelSmall, s.onPrimary, 1).apply {
            gravity = Gravity.CENTER
            minWidth = dp(22)
            setPadding(dp(6), 0, dp(6), 0)
            background = rounded(s.primary, dpf(11f))
        }, lp(WRAP, dp(22)))
        t.addView(bottom)
        if (pid.isNotEmpty()) t.addView(text("ID $pid", Ty.labelSmall, s.onSurfaceVariant, 1))
        r.addView(t, lp(0, WRAP, 1f).apply { marginStart = dp(12) })
        return r
    }
}

/* ---------- one chat (the person, or the staff answering one person) ---------- */

class V35DmChatActivity : V3Activity() {
    private lateinit var ch: Channel
    private var uid = ""          // set = the staff writing to this person
    private var staffSide = false
    private lateinit var col: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendBtn: FrameLayout
    private var panel: EmojiPanel? = null
    private lateinit var composer: LinearLayout
    private val items = ArrayList<JSONObject>()
    private var last = 0L
    private var clearGen = 0
    private var blocked = false
    private val main = Handler(Looper.getMainLooper())
    private var pickCode = 0
    private val pulse: (Long, String) -> Unit = { id, k -> if (::ch.isInitialized && id == ch.id && (k == "dm" || k == "dmin")) pull() }
    // The message arrives inside the pulse: show it at once (dedupe by id), the pull only confirms.
    private val dmMsg: (Long, String, String, JSONObject) -> Unit = { id, _, du, m ->
        if (::ch.isInitialized && id == ch.id && du == if (staffSide) uid else Session.key(this)) {
            if (items.none { it.optString("id") == m.optString("id") }) {
                items.add(m)
                last = maxOf(last, m.optLong("at"))
                draw()
                DmCache.putChat(ch.id, uid, items)
            }
        }
    }
    private val dmPulse: (Long, String, String, List<String>) -> Unit = { id, k, du, ids -> remoteDm(id, k, du, ids) }

    /** The other side deleted here: apply it at once, no list fetch (the old-kind pulse still pulls). */
    private fun remoteDm(id: Long, k: String, du: String, ids: List<String>) {
        if (!::ch.isInitialized || id != ch.id) return
        if (du != if (staffSide) uid else Session.key(this)) return
        when (k) {
            "dmclear", "dmblock" -> {
                clearGen++
                queue.clear()
                items.clear()
                last = 0L
                draw()
                DmCache.drop(ch.id, uid)
                if (k == "dmblock" && !staffSide) { blocked = true; composerBlocked() }
            }
            "dmdel" -> if (items.removeAll { it.optString("id") in ids }) { draw(); DmCache.putChat(ch.id, uid, items) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ch = Demo.find(intent.getLongExtra("id", 0L)) ?: return finish()
        uid = intent.getStringExtra("uid").orEmpty()
        staffSide = uid.isNotEmpty()
        if (!ch.isPublic) Secure6.set(this, true)
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surfaceContainer)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        val title = if (staffSide) intent.getStringExtra("name").orEmpty() else ch.title
        val av = AvatarView(this, title, 40, if (staffSide) null else ch.photoPath)
        if (staffSide) intent.getStringExtra("photo")?.takeIf { it.isNotEmpty() }?.let { RoomPics.into(this, it, av) }
        else if (ch.photoKey.isNotEmpty()) RoomPics.into(this, ch.photoKey, av)
        // v45: a fixed 40 dp circle. AvatarView has no size of its own, so with WRAP it filled the whole bar:
        // a big picture in the middle and no room left for the name.
        bar.addView(av, lp(dp(40), dp(40)).apply { marginStart = dp(4) })
        val t = column()
        t.addView(text(title, Ty.titleMedium, s.onSurface, 1))
        val sub = if (staffSide) (intent.getStringExtra("pid")?.takeIf { it.isNotEmpty() }?.let { "ID $it" } ?: Tx35.dmPrivate) else Tx35.dmPrivate
        t.addView(text(sub, Ty.labelMedium, s.onSurfaceVariant, 1))
        bar.addView(t, lp(0, WRAP, 1f).apply { marginStart = dp(10) })
        // v36: ⋮ for both sides: the staff (profile, delete for both, delete and block); the person (delete for both).
        lateinit var more: View
        more = iconButton(R.drawable.ic_more_vert, s.onSurfaceVariant, Txt.more) { if (staffSide) staffMenu(more) else memberMenu(more) }
        bar.addView(more)
        root.addView(bar, lp(MATCH, dp(64)))
        val history = FrameLayout(this)
        history.addView(ChatBackdrop.view(this, s) ?: WallpaperView(this, s), FrameLayout.LayoutParams(MATCH, MATCH))
        scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        col = column().apply { gravity = Gravity.BOTTOM; setPadding(dp(8), dp(8), dp(8), dp(10)) }
        scroll.addView(col)
        history.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(history, lp(MATCH, 0, 1f))
        composer = buildComposer()
        root.addView(composer, lp(MATCH, WRAP))
        // v44: the official Passkal channel only sends notices to one person: nothing to write back.
        if (ch.id == 999999999999L && !staffSide) composerReadonly()
        setScreen(root, s.surfaceContainer, s.surfaceContainer)
        Pulse.listen(pulse)
        Pulse.listenDm(dmPulse)
        Pulse.listenDmMsg(dmMsg)
        // v36: the last messages show at once (kept from before); the server's answer follows.
        val cached = DmCache.chat(ch.id, uid)
        cached?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { o -> items.add(o); last = maxOf(last, o.optLong("at")) }
        }
        draw()
        // With a cache on screen only the tail is fetched; a cold open fetches the page.
        pull(full = cached == null)
    }

    // Safety net: if a pulse is ever missed, the open chat still catches up on its own.
    private val safetyPoll = object : Runnable {
        override fun run() {
            if (isFinishing) return
            pull()
            main.postDelayed(this, 45_000L)
        }
    }

    override fun onResume() {
        super.onResume()
        pull()
        main.removeCallbacks(safetyPoll)
        main.postDelayed(safetyPoll, 45_000L)
    }

    override fun onPause() {
        main.removeCallbacks(safetyPoll)
        super.onPause()
    }

    /* ---------- reading ---------- */

    private fun body(): JSONObject = JSONObject().put("channel", ch.id).also { if (staffSide) it.put("uid", uid) }

    private var inFlight = 0
    private val queue = ArrayDeque<Pair<JSONObject, JSONObject?>>()
    private var sending = false

    private var pullAgain = false

    private fun pull(full: Boolean = false) {
        if (queue.isNotEmpty()) return
        if (inFlight > 0) { pullAgain = true; return }
        inFlight++
        val b = body()
        if (!full && last > 0) b.put("after", last).put("sync", true)
        val gen = clearGen
        Api.call(this, "POST", "/v1/dm/list", b) { r ->
            inFlight--
            if (pullAgain) { pullAgain = false; pull() }
            if (isFinishing || gen != clearGen) return@call
            val arr = r.data?.optJSONArray("items")
            if (!r.ok || arr == null) {
                if (r.error == "dm_off" || r.code == 404) errorNote(Tx35.dmOff)
                return@call
            }
            blocked = r.data.optBoolean("blocked")
            if (blocked && !staffSide) composerBlocked()
            var added = false
            val live = r.data.optJSONArray("ids")
            if (live != null) {
                val keep = HashSet<String>()
                for (i in 0 until live.length()) keep.add(live.optString(i))
                val oldest = r.data.optLong("oldest")
                if (items.removeAll { !it.optBoolean("local") && it.optString("id") !in keep && it.optLong("at") >= oldest }) added = true
            }
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (items.any { it.optString("id") == o.optString("id") }) continue
                // My own message shown at once: the server's copy replaces it.
                items.removeAll { it.optBoolean("local") && it.optString("text") == o.optString("text") && it.optString("from") == o.optString("from") }
                items.add(o)
                last = maxOf(last, o.optLong("at"))
                added = true
            }
            if (added || full) draw()
            DmCache.putChat(ch.id, uid, items)
        }
    }

    private fun mine(o: JSONObject): Boolean = (o.optString("from") == "c") == staffSide

    private val bubbleCache = HashMap<String, Pair<String, View>>()

    private fun draw() {
        val atBottom = scroll.scrollY + scroll.height >= col.height - dp(48)
        col.removeAllViews()
        if (items.isEmpty()) {
            col.addView(text(if (staffSide) Tx35.dmEmptyStaff else String.format(Locale.US, Tx35.dmEmptyMember, ch.title), Ty.bodyMedium, s.onSurfaceVariant).apply {
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = rounded(alpha(s.surfaceContainerHigh, 0.92f), dpf(16f))
            }, lp(MATCH, WRAP).apply { setMargins(dp(24), 0, dp(24), dp(8)) })
        }
        val live = HashSet<String>()
        val ordered = items.filter { !it.optBoolean("local") }.sortedBy { it.optLong("at") } + items.filter { it.optBoolean("local") }
        ordered.forEach { o ->
            val k = o.optString("id")
            val sig = o.toString()
            live.add(k)
            val hit = bubbleCache[k]
            val v = if (hit != null && hit.first == sig) hit.second else bubble(o).also { bubbleCache[k] = Pair(sig, it) }
            (v.parent as? android.view.ViewGroup)?.removeView(v)
            col.addView(v)
        }
        bubbleCache.keys.retainAll(live)
        if (atBottom || items.size <= 20) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun bubble(o: JSONObject): View {
        val me = mine(o)
        val wrap = FrameLayout(this)
        val m = o.optJSONObject("media")
        val lpath = o.optString("lpath")
        val visual = (m != null && (m.optString("kind") == "photo" || m.optString("kind") == "video")) || lpath.isNotEmpty()
        val text = o.optString("text")
        val fg = Color.WHITE
        val b = column().apply {
            background = rounded(0xFF202022.toInt(), dpf(18f))
            // A picture fills its bubble (Telegram look): only a thin edge around it.
            if (visual) setPadding(dp(3), dp(3), dp(3), if (text.isEmpty()) dp(3) else dp(6))
            else { setPadding(dp(12), dp(8), dp(12), dp(6)); minimumWidth = dp(88) }
            isLongClickable = true
            setOnLongClickListener { msgMenu(o, me); true }
        }
        val time = Time3.message(this, if (o.optBoolean("local")) System.currentTimeMillis() / 1000 else o.optLong("at") / 1000)
        if (!me && !visual) {
            // v48: the sender's name sits inside the card, on its first line (not above it).
            val who = if (staffSide) intent.getStringExtra("name").orEmpty() else ch.title
            if (who.isNotEmpty()) b.addView(text(who, Ty.labelLarge, s.primary, 1).apply { maxWidth = dp(220) }, lp(WRAP, WRAP).apply { bottomMargin = dp(2) })
        }
        if (visual) {
            val pic = if (lpath.isNotEmpty()) localPic(lpath) else mediaView(m!!, me, o)
            b.addView(pic, lp(WRAP, WRAP))
            if (text.isEmpty()) {
                // The time sits on the picture in a small dark pill.
                (pic as? FrameLayout)?.addView(text(time, Ty.labelSmall, Color.WHITE, 1).apply {
                    setPadding(dp(7), dp(2), dp(7), dp(2))
                    background = rounded(0x73000000, dpf(10f))
                }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(6), dp(6)) })
            }
        } else if (m != null) {
            b.addView(mediaView(m, me, o), lp(WRAP, WRAP).apply { bottomMargin = dp(4) })
        }
        if (text.isNotEmpty()) {
            val ents = o.optJSONArray("ents")?.toString().orEmpty()
            val sp: CharSequence = if (ents.length > 2) Ents.render(s, text, ents) { url -> LinkGuard.open(this, s, url) } else text
            val tv = text("", Ty.bodyLarge, fg).apply {
                this.text = sp
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                movementMethod = android.text.method.LinkMovementMethod.getInstance()
                maxWidth = if (visual) picWidth(m) - dp(12) else resources.displayMetrics.widthPixels * 3 / 4
            }
            PkSpanCtx.host(tv)
            b.addView(tv, lp(WRAP, WRAP).apply { if (visual) { marginStart = dp(9); marginEnd = dp(9); topMargin = dp(4) } })
        }
        if (!visual || text.isNotEmpty()) {
            val meta = row().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
            if (o.optBoolean("failed")) {
                meta.addView(icon(R.drawable.ic_warning, s.error, 15).apply { setOnClickListener { items.remove(o); draw() } }, lp(dp(15), dp(15)))
            } else meta.addView(text(time, Ty.labelSmall, alpha(fg, 0.7f), 1))
            b.addView(meta, lp(MATCH, WRAP).apply { if (visual) { marginEnd = dp(9) } })
        }
        if (me) {
            wrap.addView(b, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.END).apply { marginStart = dp(56); topMargin = dp(4) })
        } else {
            val line = row().apply { gravity = Gravity.BOTTOM }
            val who = if (staffSide) intent.getStringExtra("name").orEmpty() else ch.title
            val av = AvatarView(this, who.ifEmpty { "?" }, 32, if (staffSide) null else ch.photoPath)
            if (staffSide) intent.getStringExtra("photo")?.takeIf { it.isNotEmpty() }?.let { RoomPics.into(this, it, av) }
            else if (ch.photoKey.isNotEmpty()) RoomPics.into(this, ch.photoKey, av)
            line.addView(av, lp(dp(32), dp(32)).apply { marginEnd = dp(6) })
            line.addView(b, lp(WRAP, WRAP))
            wrap.addView(line, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.START).apply { marginEnd = dp(48); topMargin = dp(4) })
        }
        return wrap
    }

    /** Size of a picture in the chat: wide ones 260 dp across, tall ones 320 dp high (never stretched or zoomed in). */
    private fun picSize(w0: Int, h0: Int): Pair<Int, Int> {
        // v45: 260 dp at most, and never more than 3/4 of the screen's width; 320 dp high at most.
        val maxW = minOf(dp(260), resources.displayMetrics.widthPixels * 3 / 4)
        val maxH = dp(320)
        if (w0 <= 0 || h0 <= 0) return Pair(minOf(dp(220), maxW), minOf(dp(220), maxW))
        val r = w0.toFloat() / h0
        var w = maxW
        var h = (w / r).toInt()
        if (h > maxH) {
            h = maxH
            w = (h * r).toInt().coerceAtLeast(dp(150))
        }
        return Pair(w, h.coerceAtLeast(dp(110)))
    }

    private fun picWidth(m: JSONObject?): Int = if (m == null) dp(220) else picSize(m.optInt("w"), m.optInt("h")).first

    private fun picView(w: Int, h: Int): ImageView = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = rounded(0xFF101418.toInt(), dpf(15f))
        clipToOutline = true
        outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        minimumWidth = w
        minimumHeight = h
    }

    /** v45: a picture into its place, decoded off the UI thread (at once when it's in memory already). */
    private fun loadInto(iv: ImageView, path: String, req: Int) {
        val hit = Images.peek(path, req)
        if (hit != null) {
            iv.setImageBitmap(hit)
            return
        }
        iv.tag = path
        Thread {
            val b = try { Images.load(path, req) } catch (e: Throwable) { null }
            runOnUiThread { if (b != null && !isFinishing && iv.tag == path) iv.setImageBitmap(b) }
        }.start()
    }

    /** Our own picture while it goes up: the real photo, dimmed, with a small spinner. */
    private fun localPic(path: String): View {
        val f = FrameLayout(this)
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        val (w, h) = picSize(o.outWidth, o.outHeight)
        val iv = picView(w, h)
        loadInto(iv, path, maxOf(w, h))
        iv.alpha = 0.75f
        f.addView(iv, FrameLayout.LayoutParams(w, h))
        f.addView(LoadingIndicator(this, Color.WHITE), FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
        return f
    }

    private fun mediaView(m: JSONObject, me: Boolean, o: JSONObject): View {
        val kind = m.optString("kind")
        val f = FrameLayout(this)
        if (kind == "voice") {
            val media = CloudMedia(m.optString("id"), "voice", "voice.m4a", m.optLong("size"), "audio/mp4", 0, 0, "", m.optInt("dur"), m.optString("wave"))
            val fake = Post(o.optString("id").hashCode(), o.optLong("at") / 1000L, "")
            val local = o.optString("vpath").takeIf { it.isNotEmpty() }
            f.addView(VoiceBubble(this, s, ch, fake, if (local != null) media else media, local, null) { msgMenu(o, me) }, FrameLayout.LayoutParams(WRAP, WRAP))
            return f
        }
        if (kind == "photo" || kind == "video") {
            var (ww, hh) = picSize(m.optInt("w"), m.optInt("h"))
            val cm = CloudMedia.from(m)
            val target = if (cm != null && kind == "photo") MediaFiles.target(this, cm.id, "photo", "") else null
            // No size from the server (older uploads): take it from the saved file, or from the small preview's shape.
            if (m.optInt("w") <= 0 || m.optInt("h") <= 0) {
                if (target != null && target.exists()) {
                    val bo = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(target.absolutePath, bo)
                    picSize(bo.outWidth, bo.outHeight).let { ww = it.first; hh = it.second }
                } else {
                    Thumbs6.raw(m.optString("thumb"))?.let { tb -> picSize(tb.width, tb.height).let { ww = it.first; hh = it.second } }
                }
            }
            val iv = picView(ww, hh)
            Thumbs6.decode(m.optString("thumb"))?.let { iv.setImageBitmap(it) }
            f.addView(iv, FrameLayout.LayoutParams(ww, hh))
            iv.setOnLongClickListener { msgMenu(o, me); true }
            if (cm != null) {
                if (kind == "photo" && target != null) {
                    // v45: the real picture (decoded off the UI thread, sharp at its long side), the soft preview and
                    // a small spinner until it has come down; if it can't, a tap tries again.
                    val req = maxOf(ww, hh)
                    val spin = LoadingIndicator(this, Color.WHITE, 0x66000000)
                    val fetch = { byTap: Boolean ->
                        if (spin.parent == null) f.addView(spin, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
                        Transfer.download(this, cm.id, target, cm.size, {}) { ok ->
                            if (!isFinishing) {
                                f.removeView(spin)
                                if (ok) loadInto(iv, target.absolutePath, req) else if (byTap) errorNote(Tx6.downloadFailed)
                            }
                        }
                    }
                    if (target.exists()) loadInto(iv, target.absolutePath, req) else fetch(false)
                    iv.setOnClickListener {
                        if (target.exists()) PhotoViewer(this, PhotoSource.file(target.absolutePath), iv).show()
                        else if (spin.parent == null) fetch(true)
                    }
                } else {
                    f.addView(FrameLayout(this).apply {
                        background = oval(0x66000000)
                        addView(SvgIcon(this@V35DmChatActivity, Icons20.PLAY, Color.WHITE), flp(dp(26), dp(26), Gravity.CENTER))
                    }, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER))
                    iv.setOnClickListener {
                        val post = Post(1, System.currentTimeMillis() / 1000, "").also { it.media = cm }
                        VideoOpen.open(this, ch, post, cm)
                    }
                }
            }
        } else {
            val card = row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(4), dp(8), dp(4))
                isLongClickable = true
                setOnLongClickListener { msgMenu(o, me); true }
            }
            card.addView(IconBox.svg(this, s, Icons35.FILE, if (me) s.onPrimaryContainer else s.primary, 44, 24))
            val t = column()
            t.addView(text(m.optString("name").ifEmpty { "file" }, Ty.bodyMedium, if (me) s.onPrimaryContainer else s.onSurface, 1).apply { maxWidth = dp(200) })
            t.addView(text(android.text.format.Formatter.formatShortFileSize(this, m.optLong("size")), Ty.labelSmall, s.onSurfaceVariant, 1))
            card.addView(t, lp(WRAP, WRAP).apply { marginStart = dp(10) })
            val cm = CloudMedia.from(m)
            card.setOnClickListener {
                if (cm == null) return@setOnClickListener
                val target = MediaFiles.target(this, cm.id, cm.kind, cm.name)
                val att = Attachment("file", target.absolutePath, cm.name, cm.size, cm.mime)
                if (target.exists() && target.length() == cm.size) FileSafety.open(this, att)
                else {
                    note(Tx35.dmDownloading)
                    Transfer.download(this, cm.id, target, cm.size, {}, big = true) { ok -> if (ok && !isFinishing) FileSafety.open(this, att) else if (!ok) errorNote(Tx6.downloadFailed) }
                }
            }
            f.addView(card)
        }
        return f
    }

    /* ---------- writing ---------- */

    private fun buildComposer(): LinearLayout {
        val box = column().apply { setBackgroundColor(s.surfaceContainer) }
        val barRow = row().apply { gravity = Gravity.BOTTOM; setPadding(dp(8), dp(6), dp(8), dp(8)) }
        val field = row().apply {
            gravity = Gravity.BOTTOM
            background = rounded(s.surfaceContainerHighest, dpf(24f))
            minimumHeight = dp(48)
        }
        field.addView(iconButton(R.drawable.ic_add, s.onSurfaceVariant, Tx35.dmAttach) { attach() })
        input = EditText(this).apply {
            hint = Txt.message
            style(Ty.bodyLarge, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            background = null
            setPadding(dp(4), dp(12), dp(4), dp(12))
            maxLines = 6
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(Limits.COMMENT))
        }
        FormatMenu.attach(this, s, input)
        PkSpanCtx.guard(input)
        field.addView(input, lp(0, WRAP, 1f))
        val emoji = iconButton(R.drawable.ic_mood, s.onSurfaceVariant, Tx6.emojiButton) { toggleEmoji() }
        emoji.minimumHeight = dp(48)
        field.addView(emoji)
        barRow.addView(field, lp(0, WRAP, 1f))
        sendBtn = FrameLayout(this).apply {
            background = ripple(s.onPrimary, oval(s.primary), oval(Color.WHITE))
            isClickable = true
            contentDescription = Txt.send
            addView(SvgIcon(this@V35DmChatActivity, Icons35.SEND, s.onPrimary).apply { if (rtl3) scaleX = -1f; visibility = View.GONE; tag = "send" }, flp(dp(22), dp(22), Gravity.CENTER))
            addView(SvgIcon(this@V35DmChatActivity, Icons20.MIC, s.onPrimary).apply { tag = "mic" }, flp(dp(24), dp(24), Gravity.CENTER))
            setOnClickListener { if (input.text.isNullOrBlank()) startVoice() else sendText() }
        }
        barRow.addView(sendBtn, lp(dp(48), dp(48)).apply { marginStart = dp(6) })
        box.addView(barRow, lp(MATCH, WRAP))
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) {
                val blank = e.isNullOrBlank()
                sendBtn.findViewWithTag<View>("send")?.visibility = if (blank) View.GONE else View.VISIBLE
                sendBtn.findViewWithTag<View>("mic")?.visibility = if (blank) View.VISIBLE else View.GONE
            }
        })
        return box
    }

    private var recPanel: RecordPanel? = null

    private fun startVoice() {
        if (recPanel != null) return
        if (!Features.voice) return note(Tx35.featureOff)
        if (RoomMicGuard.busy()) return BusyCard(this, Tx48.voiceBusyTitle, Tx48.voiceInCallText).show()
        withPermission(android.Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok || isFinishing) return@withPermission
            VoicePlayer.stop()
            val panel = RecordPanel(this, s, onClose = {
                recPanel?.let { composer.removeView(it) }
                recPanel = null
                composer.getChildAt(0)?.visibility = View.VISIBLE
            }, onSend = { file, dur, wave -> sendVoice(file, dur, wave) })
            hideKeyboard()
            composer.getChildAt(0)?.visibility = View.GONE
            composer.addView(panel, 0, lp(MATCH, WRAP))
            recPanel = panel
            if (!panel.begin()) {
                composer.removeView(panel)
                recPanel = null
                composer.getChildAt(0)?.visibility = View.VISIBLE
                errorNote(Tx6.voiceFailed)
            }
        }
    }

    private fun sendVoice(file: File, dur: Int, wave: String) {
        val keep = File(File(filesDir, "outbox").apply { mkdirs() }, file.name)
        val path = if (file.renameTo(keep)) keep.absolutePath else file.absolutePath
        val app = applicationContext
        val local = JSONObject().put("id", "l" + System.nanoTime()).put("from", if (staffSide) "c" else "u").put("text", "").put("at", System.currentTimeMillis()).put("local", true)
            .put("vpath", path).put("media", JSONObject().put("kind", "voice").put("id", "local").put("dur", dur).put("wave", wave))
        items.add(local)
        draw()
        Transfer.upload(app, File(path), "voice", "voice.m4a", "audio/mp4", mapOf("X-Dur" to dur.toString(), "X-Wave" to wave)) { up ->
            if (!up.ok) { local.put("failed", true); draw(); return@upload errorNote(Cloud.message(up.error)) }
            try {
                val media = CloudMedia(up.id, "voice", "voice.m4a", 0L, "audio/mp4", 0, 0, "", dur, wave)
                File(path).copyTo(VoiceFiles.local(app, media), overwrite = true)
            } catch (e: Throwable) {}
            send(JSONObject().put("text", "").put("media", JSONObject().put("id", up.id)), local)
        }
    }

    private fun toggleEmoji() {
        val p = panel ?: EmojiPanel(this, s, onEmoji = { e -> insert(e) }, onDelete = {
            input.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DEL))
            input.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DEL))
        }).also {
            panel = it
            composer.addView(it, lp(MATCH, dp(280)))
            it.visibility = View.GONE
        }
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        if (p.visibility == View.VISIBLE) {
            p.visibility = View.GONE
            input.requestFocus()
            imm.showSoftInput(input, 0)
        } else {
            imm.hideSoftInputFromWindow(input.windowToken, 0)
            input.postDelayed({ p.refresh(); p.visibility = View.VISIBLE }, 90)
        }
    }

    /** A moving Passkal emoji: a normal emoji in the text with the animation on top (as in the channel). */
    private fun insert(e: String) {
        val t = input.text ?: return
        val a = minOf(input.selectionStart.coerceAtLeast(0), input.selectionEnd.coerceAtLeast(0))
        val b = maxOf(input.selectionStart.coerceAtLeast(0), input.selectionEnd.coerceAtLeast(0))
        val piece = if (PkStore.isId(e)) PkStore.fallback(e) else e
        if (t.length - (b - a) + piece.length > Limits.COMMENT) return
        t.replace(a, b, piece)
        if (PkStore.isId(e) && t.getSpans(0, t.length, PkSpan::class.java).size < 40) {
            t.setSpan(PkSpan(e, piece), a, a + piece.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun composerReadonly() {
        composer.removeAllViews()
        composer.addView(text(Tx44.dmReadonly, Ty.bodyMedium, s.onSurfaceVariant).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(18), dp(16), dp(18))
        }, lp(MATCH, WRAP))
    }

    private fun composerBlocked() {
        composer.removeAllViews()
        composer.addView(text(Tx35.dmBlockedYou, Ty.bodyMedium, s.onSurfaceVariant).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(18), dp(16), dp(18))
        }, lp(MATCH, WRAP))
    }

    private fun sendText() {
        val e = input.text ?: return
        val raw = e.toString()
        val text = raw.trim()
        if (text.isEmpty()) return
        val ents = Ents.fromEditable(e, raw.indexOf(text).coerceAtLeast(0), text.length)
        input.setText("")
        // At once on screen (a clock until the server has it).
        val local = JSONObject().put("id", "l" + System.nanoTime()).put("from", if (staffSide) "c" else "u").put("text", text).put("at", System.currentTimeMillis()).put("local", true)
        if (ents.length > 2) local.put("ents", JSONArray(ents))
        items.add(local)
        draw()
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        send(JSONObject().put("text", text).also { if (ents.length > 2) it.put("ents", JSONArray(ents)) }, local)
    }

    private fun send(b: JSONObject, local: JSONObject?) {
        queue.addLast(Pair(b, local))
        if (!sending) next()
    }

    private fun next() {
        val job = queue.removeFirstOrNull()
        if (job == null) { sending = false; pull(); return }
        sending = true
        sendNow(job.first, job.second)
    }

    private fun sendNow(b: JSONObject, local: JSONObject?) {
        b.put("channel", ch.id)
        if (staffSide) b.put("to", uid)
        Api.call(this, "POST", "/v1/dm/send", b) { r ->
            main.post { next() }
            if (isFinishing) return@call
            val m = r.data?.optJSONObject("message")
            if (r.ok && m != null) {
                local?.let { items.remove(it) }
                if (items.none { it.optString("id") == m.optString("id") }) items.add(m)
                last = maxOf(last, m.optLong("at"))
                draw()
            } else {
                if (r.error != "restricted" && local != null) {
                    local.put("failed", true)
                    draw()
                } else local?.let { items.remove(it); draw() }
                // v35: restricted: the box gives way to the "restricted" bar (no red error).
                if (r.error == "restricted") {
                    Restricts.markMe(ch.id, true)
                    composer.removeAllViews()
                    composer.addView(Restricts.bar(this, s), lp(MATCH, WRAP))
                    return@call
                }
                errorNote(when (r.error) {
                    "dm_blocked" -> Tx35.dmBlockedYou
                    "restricted" -> Tx35.restrictedYou
                    "dm_off" -> Tx35.dmOff
                    "members_only" -> Tx35.dmMembersOnly
                    else -> Cloud.message(r.error ?: "network")
                })
                if (r.error == "dm_blocked") composerBlocked()
            }
        }
    }

    private fun attach() {
        val acts = ArrayList<SheetAction>()
        if (Features.media) acts.add(SheetAction(Tx35.dmPhoto, R.drawable.ic_image) { pick("image/*") })
        if (Features.media) acts.add(SheetAction(Tx35.dmVideo, R.drawable.ic_play) { pick("video/*") })
        if (Features.files) acts.add(SheetAction(Tx35.dmFile, R.drawable.ic_file) { pick("*/*") })
        if (acts.isEmpty()) return note(Tx35.featureOff)
        hideKeyboard()
        ActionSheet(this, null, acts).show()
    }

    private fun pick(type: String) {
        LockGate.expectExternal()
        val i = Intent(Intent.ACTION_GET_CONTENT).setType(type).addCategory(Intent.CATEGORY_OPENABLE)
        pickCode = when (type) { "image/*" -> 1; "video/*" -> 2; else -> 3 }
        launch(i) { code, data ->
            val u = data?.data ?: return@launch
            if (code != Activity.RESULT_OK) return@launch
            when (pickCode) {
                1 -> sendPhoto(u)
                2 -> sendVideo(u)
                else -> sendFile(u)
            }
        }
    }

    private fun localMedia(kind: String, label: String): JSONObject {
        val local = JSONObject().put("id", "l" + System.nanoTime()).put("from", if (staffSide) "c" else "u").put("text", label).put("at", System.currentTimeMillis()).put("local", true)
        items.add(local)
        draw()
        return local
    }

    private fun sendPhoto(u: Uri) {
        val app = applicationContext
        Thread {
            val path = SafeImages.import(app, u)
            runOnUiThread {
                if (path == null) return@runOnUiThread errorNote(Tx35.dmPhotoBad)
                val local = localMedia("photo", "").put("lpath", path)
                draw()
                val thumb = Thumbs6.make(path)
                Transfer.upload(app, File(path), "photo", "photo.jpg", "image/jpeg") { up ->
                    if (!up.ok) { items.remove(local); draw(); return@upload errorNote(Cloud.message(up.error)) }
                    try {
                        File(path).copyTo(MediaFiles.target(app, up.id, "photo", ""), overwrite = true)
                    } catch (e: Throwable) {
                    }
                    send(JSONObject().put("text", "").put("media", JSONObject().put("id", up.id).put("thumb", thumb)), local)
                }
            }
        }.start()
    }

    private fun sendVideo(u: Uri) {
        val app = applicationContext
        note(Tx6.videoOpening)
        Thread {
            val path = VideoPick.copy(app, u)
            val info = path?.let { VideoInfo.read(it) }
            runOnUiThread {
                if (path == null || info == null) return@runOnUiThread errorNote(Tx6.videoBad)
                MediaEditor.video(this, path, info) { edits, caption ->
                    val local = localMedia("video", "🎬")
                    val key = "x:dm:" + ch.id + ":" + System.currentTimeMillis()
                    val body = JSONObject().put("channel", ch.id).put("text", caption.take(Limits.COMMENT))
                    if (staffSide) body.put("to", uid)
                    MediaTargets.register(this, key, "/v1/dm/send", body) { r ->
                        if (isFinishing) return@register
                        items.remove(local)
                        r.data?.optJSONObject("message")?.let { m -> if (items.none { it.optString("id") == m.optString("id") }) items.add(m) }
                        draw()
                        if (!r.ok) errorNote(Cloud.message(r.error ?: "network"))
                    }
                    VideoQueue.add(this, VideoJob("v" + System.currentTimeMillis(), ch.id, path, caption, edits, album = key))
                }
            }
        }.start()
    }

    private fun sendFile(u: Uri) {
        val app = applicationContext
        Thread {
            val item = FileStore.describe(app, u)
            val a = if (item.size in 1..FileStore.MAX_BYTES) FileStore.copyIn(app, item) else null
            runOnUiThread {
                if (a == null) return@runOnUiThread errorNote(Tx35.dmFileTooBig)
                val local = localMedia("file", "📎 " + a.name)
                Transfer.upload(app, File(a.path), "file", a.name, FileSafety.mimeFor(a.name)) { up ->
                    if (!up.ok) { items.remove(local); draw(); return@upload errorNote(Cloud.message(up.error)) }
                    send(JSONObject().put("text", "").put("media", JSONObject().put("id", up.id)), local)
                }
            }
        }.start()
    }

    /* ---------- menus ---------- */

    private fun msgMenu(o: JSONObject, me: Boolean) {
        if (o.optBoolean("local")) return
        val acts = ArrayList<SheetAction>()
        if (o.optString("text").isNotEmpty()) acts.add(SheetAction(Txt.copy, R.drawable.ic_content_copy) { copyNote(o.optString("text"), Txt.copied) })
        if (me || staffSide) acts.add(SheetAction(Tx35.dmDeleteBoth, R.drawable.ic_delete, danger = true) {
            Confirm35.show(this, s, Tx35.dmDeleteBoth, Tx35.dmDeleteBody, Txt.delete, Txt.cancel) {
                items.remove(o)
                draw()
                Api.call(this, "POST", "/v1/dm/delete", body().put("ids", JSONArray().put(o.optString("id")))) { r -> if (!r.ok) errorNote(Cloud.message(r.error ?: "network")) }
            }
        })
        ActionSheet(this, null, acts).show()
    }

    /** Delete the whole chat for both sides: messages and their pictures, videos and files, from Passkal's servers. */
    private fun clearAll() {
        Confirm35.show(this, s, Tx35.dmClearOne, Tx35.dmClearBody, Txt.delete, Txt.cancel) {
            queue.clear()
            items.clear()
            last = 0L
            draw()
            DmCache.drop(ch.id, uid)
            val b = JSONObject().put("channel", ch.id)
            if (staffSide) b.put("uids", JSONArray().put(uid))
            Api.call(this, "POST", "/v1/dm/clear", b) { r ->
                if (isFinishing) return@call
                if (r.ok) note(Tx35.dmCleared) else errorNote(Cloud.message(r.error ?: "network"))
            }
        }
    }

    private fun memberMenu(anchor: View) {
        TopMenu.show(this, s, anchor, listOf(SheetAction(Tx35.dmClearOne, R.drawable.ic_delete, danger = true) { clearAll() }))
    }

    private fun staffMenu(anchor: View) {
        TopMenu.show(this, s, anchor, listOf(
            SheetAction(Tx35.dmProfile, R.drawable.ic_person) { UserCardSheet(this, ch, uid, intent.getStringExtra("name").orEmpty(), intent.getStringExtra("photo").orEmpty(), intent.getStringExtra("pid").orEmpty(), false).show() },
            SheetAction(Tx35.dmClearOne, R.drawable.ic_delete, danger = true) { clearAll() },
            SheetAction(Tx35.dmDeleteBlock, R.drawable.ic_block, danger = true) {
                Confirm35.show(this, s, Tx35.dmDeleteBlock, Tx35.dmDeleteBlockBody, Tx35.dmDeleteBlockYes, Txt.cancel) {
                    items.clear()
                    draw()
                    Api.call(this, "POST", "/v1/dm/block", JSONObject().put("channel", ch.id).put("uid", uid)) { r ->
                        if (r.ok) { note(Tx35.dmBlockedDone); finish() } else errorNote(Cloud.message(r.error ?: "network"))
                    }
                }
            },
        ))
    }
}
