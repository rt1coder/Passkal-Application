// Discussions: the owner turns comments on for a channel (Settings → Discussions); every post then
// has "N comments" at its bottom and its own comments page. Comments show the writer's own account
// (picture, name, ID), never their channel. 300 characters, no repeats, swipe right to reply,
// reactions and moving emoji. The owner deletes any comment, sets a wait between comments, or stops
// the comments of a post. Turning discussions off deletes every comment (on the server too).
package com.Passkalchannel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

/** Colours for names (the same person always gets the same one). */
object NameColors {
    private val list = intArrayOf(0xFFE57373.toInt(), 0xFFF06292.toInt(), 0xFFBA68C8.toInt(), 0xFF9575CD.toInt(), 0xFF64B5F6.toInt(),
        0xFF4DD0E1.toInt(), 0xFF4DB6AC.toInt(), 0xFF81C784.toInt(), 0xFFFFB74D.toInt(), 0xFFFF8A65.toInt())

    fun of(uid: String): Int = list[(uid.hashCode() and 0x7fffffff) % list.size]
}

/**
 * "12 comments" at the bottom of a post, with the last three faces. v46: drawn as Telegram draws it under a
 * channel post: a thin line inset from the bubble's sides, the faces overlapping (24 dp, ringed with the
 * bubble colour), the count in the accent colour and an arrow at the end; the press stays inside the bubble.
 */
@SuppressLint("ViewConstructor")
class CommentsRow(private val act: V3Activity, s: Mg, ch: Channel, post: Post) : LinearLayout(act) {
    init {
        orientation = VERTICAL
        addView(View(act).apply { setBackgroundColor(alpha(s.onSurface, 0.10f)) }, LayoutParams(MATCH, 1).apply {
            marginStart = act.dp(12)
            marginEnd = act.dp(12)
        })
        val label = if (post.cmt <= 0) Tx6.cmtWrite else Tx46u.count(post.cmt)
        val row = act.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = act.dp(44)
            setPaddingRelative(act.dp(12), act.dp(6), act.dp(10), act.dp(6))
            background = Discuss46.bottomRipple(act, s)
            isClickable = true
            contentDescription = label
            setOnClickListener {
                act.startActivity(android.content.Intent(act, V30CommentsActivity::class.java).putExtra("id", ch.id).putExtra("post", post.id))
            }
        }
        if (post.cmt > 0 && post.faces.isNotEmpty()) {
            row.addView(Discuss46.faces(act, s, post.faces), LayoutParams(Discuss46.facesWidth(act, post.faces.size), act.dp(27)).apply { marginEnd = act.dp(10) })
        } else {
            row.addView(SvgIcon(act, Icons20.CHAT, s.accent), LayoutParams(act.dp(22), act.dp(22)).apply { marginEnd = act.dp(12) })
        }
        row.addView(act.text(label, Ty.labelLarge, s.accent, 1).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, LayoutParams(0, WRAP, 1f))
        row.addView(act.icon(R.drawable.ic_chevron_right, alpha(s.accent, 0.85f), 20).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
        addView(row, LayoutParams(MATCH, WRAP))
    }
}

/** One comment from the server. */
class Cmt(o: JSONObject) {
    val id: String = o.optString("id")
    val uid: String = o.optString("uid")
    val name: String = o.optString("name").ifEmpty { "Passkal" }
    val photo: String = o.optString("photo")
    val pid: String = o.optString("pid")
    val text: String = o.optString("text")
    val e: String = o.optString("e")
    val rpId: String = o.optJSONObject("rp")?.optString("id").orEmpty()
    val rpName: String = o.optJSONObject("rp")?.optString("name").orEmpty()
    val rpText: String = o.optJSONObject("rp")?.optString("text").orEmpty()
    val at: Long = o.optLong("at")
    val rx = LinkedHashMap<String, Int>().also { m -> o.optJSONObject("rx")?.let { r -> r.keys().forEach { k -> m[k] = r.optInt(k) } } }
    var mine: String = o.optString("mine")
    val verified: Boolean = o.optBoolean("v")
    val ents: String = o.optJSONArray("ents")?.toString().orEmpty()
    /** v35: the author's emoji status (channel owners), a moving Passkal emoji after the name. */
    val es: String = o.optString("es").takeIf { PkStore.isId(it) }.orEmpty()

    val voiceId: String = o.optJSONObject("voice")?.optString("id").orEmpty()
    val voiceDur: Int = o.optJSONObject("voice")?.optInt("dur") ?: 0
    val voiceSize: Long = o.optJSONObject("voice")?.optLong("size") ?: 0L
    val voiceWave: String = o.optJSONObject("voice")?.optString("w").orEmpty()
    var voicePath: String? = null

    /** Shown at once, before the server answered (a clock instead of the time). */
    var pending = false
    /** v48: the server refused it: it stays, with a red mark; a tap removes it. */
    var failed = false
    var drop: (() -> Unit)? = null
}

/**
 * The last answer for each post's comments (kept while the app runs): the page opens with them at
 * once, then only asks "anything new?". Filled in the background when a channel is opened.
 */
object CommentsCache {
    private val map = HashMap<String, JSONObject>()
    private val loading = HashSet<String>()

    private fun key(ch: Long, post: Int) = "$ch:$post"

    private val gone = HashMap<String, HashSet<String>>()

    fun get(ch: Long, post: Int): JSONObject? = map[key(ch, post)]?.let { strip(key(ch, post), it) }

    /** Comments you deleted stay out of every list shown until the server's own list no longer has them. */
    fun forget(ch: Long, post: Int, ids: Collection<String>) {
        val k = key(ch, post)
        gone.getOrPut(k) { HashSet() }.addAll(ids)
        map[k]?.let { map[k] = strip(k, it) }
    }

    fun clearChannel(ch: Long) {
        map.keys.filter { it.startsWith("$ch:") }.forEach { k ->
            val post = k.substringAfter(':').toIntOrNull() ?: return@forEach
            forgetAll(ch, post)
        }
    }

    fun forgetAll(ch: Long, post: Int) {
        val k = key(ch, post)
        val ids = map[k]?.optJSONArray("items")?.let { a -> (0 until a.length()).map { a.optJSONObject(it)?.optString("id").orEmpty() } }.orEmpty()
        forget(ch, post, ids)
    }

    fun strip(k: String, d: JSONObject): JSONObject {
        val g = gone[k] ?: return d
        val a = d.optJSONArray("items") ?: return d
        val keep = org.json.JSONArray()
        val present = HashSet<String>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val id = o.optString("id")
            present.add(id)
            if (id !in g) keep.put(o)
        }
        g.retainAll(present)
        if (g.isEmpty()) gone.remove(k)
        return if (keep.length() == a.length()) d else JSONObject(d.toString()).put("items", keep)
    }

    fun add(ch: Long, post: Int, o: JSONObject, replaceId: String = "") {
        val k = key(ch, post)
        val d = map[k] ?: return
        val a = d.optJSONArray("items") ?: org.json.JSONArray()
        val out = org.json.JSONArray()
        var have = false
        for (i in 0 until a.length()) {
            val x = a.optJSONObject(i) ?: continue
            val id = x.optString("id")
            if (replaceId.isNotEmpty() && id == replaceId) continue
            if (id == o.optString("id")) have = true
            out.put(x)
        }
        if (!have) out.put(o)
        map[k] = JSONObject(d.toString()).put("items", out)
    }

    fun put(ch: Long, post: Int, d: JSONObject) {
        if (map.size > 900) map.clear()
        map[key(ch, post)] = strip(key(ch, post), d)
    }

    /** In the background: the comments of this post, ready before you open them. */
    fun warm(ctx: android.content.Context, ch: Long, post: Int) {
        val k = key(ch, post)
        if (!loading.add(k)) return
        val body = JSONObject().put("channel", ch).put("post", post)
        map[k]?.let { body.put("rev", it.optInt("rev")) }
        Api.call(ctx.applicationContext, "POST", "/v1/comments/list", body) { r ->
            loading.remove(k)
            val d = r.data ?: return@call
            if (r.ok && !d.optBoolean("same")) put(ch, post, d)
        }
    }
}

class V30CommentsActivity : V3Activity() {
    private lateinit var ch: Channel
    private var postId = 0
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var sub: TextView
    // v46: the look only (the header's count, the arrow down, the send button, the first-load chip).
    private lateinit var headTitle: TextView
    private var fab: ScrollFab? = null
    private lateinit var sendBtn: FrameLayout
    private lateinit var sendIcon: android.widget.ImageView
    private var sendReady = false
    private var loaded = false
    private var loadFailed = false
    private var postOpen = false
    private lateinit var input: EditText
    private lateinit var bottomBox: FrameLayout
    private lateinit var inputBar: LinearLayout
    private lateinit var closedNote: TextView
    private lateinit var replyBar: LinearLayout
    private lateinit var replyName: TextView
    private lateinit var replyText: TextView
    private val pkBox by lazy { FrameLayout(this).apply { visibility = View.GONE } }
    private var pk = ""
    private var replyTo: Cmt? = null
    private var items: List<Cmt> = emptyList()
    private var rev = -1
    private var closed = false
    // v35: restricted by the channel's staff: a bar in place of the box (not a red error each time).
    private var restrictedMe = false
    private var restrictBar: View? = null
    private var slow = 0
    private var mediaOn = true
    private val cvCache = HashMap<String, Pair<String, CommentView>>()
    private var recPanel: View? = null
    private lateinit var micIcon: SvgIcon
    private var amOwner = false
    private val sel = LinkedHashSet<String>()
    private var selecting = false
    private lateinit var normalBar: View
    private lateinit var selBar: View
    private lateinit var selCount: TextView
    private var isOwner = false
    private var oid = ""
    private var me = ""
    private var sending = false
    private val main = Handler(Looper.getMainLooper())
    // v57: the server pings this screen the moment someone comments (no waiting for the next check).
    private val pulseHere: (Long, String) -> Unit = { c, k -> if (c == ch.id && k == "cmt" && !isFinishing) load(false) }
    private val poll = object : Runnable {
        override fun run() {
            load(false)
            main.postDelayed(this, if (Pulse.connected) 20000 else 4000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Demo.load(this)
        val found = Demo.find(intent.getLongExtra("id", 0L))
        postId = intent.getIntExtra("post", 0)
        if (found == null || postId <= 0) {
            finish()
            return
        }
        ch = found
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setScreen(build(), s.surfaceContainer, s.surfaceContainer)
        // Opened before (or warmed when the channel was opened): shown at once.
        CommentsCache.get(ch.id, postId)?.let { apply(it) }
    }

    private fun build(): View {
        // v46: as the channel itself: its bar on top, the chat wallpaper behind the comments, and a floating box
        // (with a round send button) over the wallpaper at the bottom, as Telegram shows a post's comments.
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surfaceContainer)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(AvatarView(this, ch.title, 40, ch.photoPath).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, lp(dp(40), dp(40)).apply { marginStart = dp(4) })
        val titles = column()
        headTitle = text(Tx6.cmtTitle, Ty.titleMedium, s.onSurface, 1)
        titles.addView(headTitle)
        sub = text(ch.title, Ty.labelMedium, s.onSurfaceVariant, 1)
        titles.addView(sub)
        bar.addView(titles, lp(0, WRAP, 1f).apply { marginStart = dp(12) })
        lateinit var more: View
        more = iconButton(R.drawable.ic_more_vert, s.onSurface, Txt.more) { ownerMenu(more) }
        more.visibility = if (ch.can("cmt")) View.VISIBLE else View.GONE
        bar.addView(more)
        root.addView(bar, lp(MATCH, dp(64)))
        normalBar = bar
        val sb = topBar(s.surfaceContainer)
        sb.addView(iconButton(R.drawable.ic_close, s.onSurface, Txt.cancel) { endSelect() })
        selCount = text("", Ty.titleMedium, s.onSurface, 1)
        sb.addView(selCount, lp(0, WRAP, 1f).apply { marginStart = dp(12) })
        sb.addView(text(Tx48.cmtSelectAll, Ty.labelLarge, s.accent, 1).apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rippleRound(s.accent, dpf(18f))
            isClickable = true
            setOnClickListener { selectAll() }
        })
        sb.addView(iconButton(R.drawable.ic_delete, s.error, Txt.delete) { deleteSelected() })
        sb.visibility = View.GONE
        selBar = sb
        root.addView(sb, lp(MATCH, dp(64)))

        val stage = FrameLayout(this)
        stage.addView(ChatBackdrop.view(this, s) ?: WallpaperView(this, s), flp(MATCH, MATCH))
        val body = column()
        stage.addView(body, flp(MATCH, MATCH))
        val history = FrameLayout(this)
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true }
        list = column().apply { setPadding(0, 0, 0, dp(10)) }
        scroll.addView(list)
        history.addView(scroll, flp(MATCH, MATCH))
        // The round arrow down: shows when you're well above the newest comments.
        val f = ScrollFab(this, s)
        f.getChildAt(0)?.contentDescription = Tx46u.toLatest
        f.onTap = { scroll.smoothScrollTo(0, list.height) }
        fab = f
        history.addView(f, flp(dp(56), dp(70), Gravity.BOTTOM or Gravity.END).apply { marginEnd = dp(10); bottomMargin = dp(4) })
        scroll.setOnScrollChangeListener { _, _, y, _, _ -> fab?.update(list.height - (y + scroll.height) > dp(240)) }
        // The keyboard opens (the screen gets shorter): the newest comments stay in sight, as in Telegram.
        scroll.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            val shrink = (oldBottom - oldTop) - (bottom - top)
            if (shrink > 0 && oldBottom > oldTop && list.height - (scroll.scrollY + (oldBottom - oldTop)) < dp(80)) {
                scroll.post { scroll.scrollBy(0, shrink) }
            }
        }
        body.addView(history, lp(MATCH, 0, 1f))

        // The box: one floating card (who you're answering on top, then the words) and the round send button.
        bottomBox = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        inputBar = row().apply {
            gravity = Gravity.BOTTOM
            clipChildren = false
            clipToPadding = false
            setPadding(dp(8), dp(6), dp(8), dp(8))
        }
        val field = column()
        Discuss46.floating(field, s)
        field.minimumHeight = dp(48)

        // Who you're answering (inside the box, above the words).
        replyBar = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPaddingRelative(dp(14), dp(6), dp(2), 0)
        }
        replyBar.addView(Discuss46.replyIcon(this, s.accent), lp(dp(22), dp(22)))
        val rline = View(this).apply { background = rounded(s.accent, dpf(1f)) }
        replyBar.addView(rline, lp(dp(2), dp(32)).apply { marginStart = dp(12) })
        val rcol = column()
        replyName = text("", Ty.labelLarge, s.accent, 1).apply { style(Ty.labelLarge, s.accent, 600) }
        replyText = text("", Ty.bodyMedium, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
        rcol.addView(replyName)
        rcol.addView(replyText)
        replyBar.addView(rcol, lp(0, WRAP, 1f).apply { marginStart = dp(8) })
        replyBar.addView(iconButton(R.drawable.ic_close, s.onSurfaceVariant, Txt.close) { setReply(null) }, lp(dp(44), dp(44)))
        field.addView(replyBar, lp(MATCH, WRAP))

        val words = row().apply {
            gravity = Gravity.BOTTOM
            setPaddingRelative(dp(2), 0, dp(6), 0)
        }
        words.addView(iconButton(R.drawable.ic_mood, s.onSurfaceVariant, Tx6.cmtEmoji) { emojiSheet() }, lp(dp(44), dp(48)))
        input = EditText(this).apply {
            hint = Tx6.cmtHint
            style(Ty.bodyLarge, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            background = null
            setPadding(dp(4), dp(12), dp(4), dp(12))
            minHeight = dp(48)
            maxLines = 5
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            highlightColor = alpha(s.accent, 0.35f)
            if (android.os.Build.VERSION.SDK_INT >= 29) textCursorDrawable = rounded(s.accent, 0f).apply { setSize(dp(2), dp(22)) }
            filters = arrayOf(InputFilter.LengthFilter(Limits.COMMENT))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        PkSpanCtx.guard(input)
        words.addView(input, lp(0, WRAP, 1f))
        // Select words: bold, italic, underline, strike, code, quote, spoiler, link (as in posts).
        FormatMenu.attach(this, s, input)
        pkBox.isClickable = true
        pkBox.setOnClickListener { setPk("") }
        words.addView(pkBox, lp(dp(32), dp(32)).apply { marginStart = dp(4); bottomMargin = dp(8) })
        field.addView(words, lp(MATCH, WRAP))
        inputBar.addView(field, lp(0, WRAP, 1f))

        // Send: a round button beside the box, in the accent colour once there is something to send.
        sendIcon = android.widget.ImageView(this).apply { setImageResource(R.drawable.ic_send) }
        sendBtn = FrameLayout(this).apply {
            contentDescription = Tx6.cmtSend
            isClickable = true
            isFocusable = true
            elevation = dpf(2f)
            setOnClickListener { if (sendReady || !(mediaOn || amOwner || isOwner)) send() else startVoice() }
            addView(sendIcon, flp(dp(22), dp(22), Gravity.CENTER))
            micIcon = SvgIcon(this@V30CommentsActivity, Icons20.MIC, s.onSurface)
            addView(micIcon, flp(dp(24), dp(24), Gravity.CENTER))
        }
        inputBar.addView(sendBtn, lp(dp(48), dp(48)).apply { marginStart = dp(6) })
        Discuss46.paintSend(sendBtn, sendIcon, s, false, false)
        updateSendIcon()
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) {
                val ready = e.toString().isNotBlank() || pk.isNotEmpty()
                if (ready != sendReady) {
                    sendReady = ready
                    Discuss46.paintSend(sendBtn, sendIcon, s, ready, true)
                    updateSendIcon()
                }
            }
        })
        bottomBox.addView(inputBar, flp(MATCH, WRAP))
        closedNote = text(Tx6.cmtClosed, Ty.bodyMedium, s.onSurfaceVariant, 2).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(14), dp(16), dp(14))
            visibility = View.GONE
        }
        Discuss46.floating(closedNote, s)
        bottomBox.addView(closedNote, flp(MATCH, WRAP).apply { setMargins(dp(8), dp(6), dp(8), dp(8)) })
        val rb = Restricts.bar(this, s).apply { visibility = View.GONE }
        Discuss46.floating(rb, s)
        restrictBar = rb
        bottomBox.addView(rb, flp(MATCH, WRAP).apply { setMargins(dp(8), dp(6), dp(8), dp(8)) })
        body.addView(bottomBox, lp(MATCH, WRAP))
        root.addView(stage, lp(MATCH, 0, 1f))
        Restricts.me(this, ch) { on -> if (on != restrictedMe && !isFinishing) { restrictedMe = on; drawBottom() } }
        draw()
        // Opening: the comments and the box come in softly.
        Discuss46.rise(list, 14f)
        Discuss46.rise(bottomBox, 18f, 60L)
        return root
    }

    override fun onResume() {
        super.onResume()
        main.removeCallbacks(poll)
        main.post(poll)
        Pulse.listen(pulseHere)
        Pulse.currentOpen = ch.id
    }

    override fun onPause() {
        main.removeCallbacks(poll)
        super.onPause()
    }

    /* ---------- loading ---------- */

    private fun load(force: Boolean) {
        val body = JSONObject().put("channel", ch.id).put("post", postId)
        if (!force && rev >= 0) body.put("rev", rev)
        Api.call(this, "POST", "/v1/comments/list", body) { r ->
            if (isFinishing) return@call
            val d = r.data
            if (!r.ok || d == null) {
                if (r.error == "discuss_off") {
                    errorNote(Tx6.cmtOff)
                    finish()
                }
                // v46 (look only): nothing shown yet: the first chip says it will try again (the poll does).
                if (!loaded && !loadFailed && !isFinishing) {
                    loadFailed = true
                    draw()
                }
                return@call
            }
            if (!d.optBoolean("same")) CommentsCache.put(ch.id, postId, d)
            apply(d)
        }
    }

    /** An answer from the server (or the one kept from before): shown. */
    private fun apply(d: JSONObject) {
        loaded = true
        run {
            val wasClosed = closed
            closed = d.optBoolean("closed")
            slow = d.optInt("slow")
            if (d.has("media")) { mediaOn = d.optBoolean("media", true); if (::micIcon.isInitialized) updateSendIcon() }
            amOwner = d.optBoolean("owner")
            isOwner = d.optBoolean("own")
            oid = d.optString("oid")
            me = d.optString("me")
            rev = d.optInt("rev")
            if (d.optBoolean("same")) {
                if (wasClosed != closed) drawBottom()
                return
            }
            val a = CommentsCache.strip("${ch.id}:$postId", d).optJSONArray("items") ?: return
            // Yours still on its way stays on the screen until the server has it.
            val waiting = items.filter { it.pending }
            items = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> Cmt(o) } } + waiting
            draw()
        }
    }

    private fun atBottom(): Boolean = scroll.getChildAt(0)?.let { it.bottom - (scroll.height + scroll.scrollY) < dp(80) } ?: true

    private fun draw() {
        val stick = atBottom()
        cvCache.keys.retainAll(items.map { it.id }.toSet())
        list.removeAllViews()
        // The post itself, on top (a few lines; a tap shows the rest).
        val post = ch.posts.firstOrNull { it.cloud && it.id == postId }
        list.addView(Discuss46.postCard(this, s, ch, post, Tx6.pinPhoto, postOpen) { postOpen = it }, lp(MATCH, WRAP))
        when {
            items.isEmpty() && !loaded -> list.addView(Discuss46.loading(this, s, loadFailed), lp(MATCH, WRAP))
            items.isEmpty() -> list.addView(Discuss46.empty(this, s), lp(MATCH, WRAP))
            else -> list.addView(Discuss46.chip(this, s, Tx46u.started), lp(MATCH, WRAP))
        }
        // v46: comments in a row from one person within a few minutes sit close together (one picture, one
        // name, one tail), a date chip where the day changes, as in Telegram.
        val gap = 5 * 60_000L
        items.forEachIndexed { i, c ->
            val prev = items.getOrNull(i - 1)
            val next = items.getOrNull(i + 1)
            val daySec = c.at / 1000L
            val prevSec = prev?.let { it.at / 1000L } ?: (post?.date ?: daySec)
            val newDay = c.at > 0L && prevSec > 0L && !Fmt2.sameDay(prevSec, daySec)
            if (newDay) list.addView(Discuss46.chip(this, s, Time3.day(this, daySec)), lp(MATCH, WRAP))
            val joinsOlder = !newDay && prev != null && prev.uid == c.uid && c.at - prev.at in 0..gap
            val joinsNewer = next != null && next.uid == c.uid && next.at - c.at in 0..gap && Fmt2.sameDay(next.at / 1000L, daySec)
            val sig = c.id + "|" + joinsOlder + joinsNewer + "|" + c.rx + c.mine + c.pending + c.failed + selecting + sel.contains(c.id) + c.text + c.e + c.voiceId
            val old = cvCache[c.id]
            val cv = if (old != null && old.first == sig) old.second else CommentView(c, joinsOlder, joinsNewer).also { cvCache[c.id] = Pair(sig, it) }
            (cv.parent as? android.view.ViewGroup)?.removeView(cv)
            list.addView(cv, lp(MATCH, WRAP).apply { topMargin = dp(if (joinsOlder) 2 else if (i == 0 || newDay) 2 else 8) })
        }
        headTitle.text = if (items.isEmpty()) Tx6.cmtTitle else Tx46u.count(items.size)
        sub.text = ch.title
        drawBottom()
        if (stick) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun drawBottom() {
        val restricted = restrictedMe && !closed
        inputBar.visibility = if (closed || restricted) View.GONE else View.VISIBLE
        closedNote.visibility = if (closed) View.VISIBLE else View.GONE
        restrictBar?.visibility = if (restricted) View.VISIBLE else View.GONE
        if (closed || restricted) {
            setReply(null)
            hideKeyboard()
        }
    }

    /* ---------- one comment ---------- */

    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    private inner class CommentView(val c: Cmt, joinsOlder: Boolean = false, joinsNewer: Boolean = false) : FrameLayout(this@V30CommentsActivity) {
        // v46: the reply arrow in a small round disc that grows as you swipe (as in Telegram).
        private val swipeIcon = FrameLayout(context).apply {
            background = oval(alpha(s.surfaceContainerHigh, 0.95f))
            alpha = 0f
            addView(Discuss46.replyIcon(context, s.accent), flp(dp(18), dp(18), Gravity.CENTER))
        }
        private val body = row()
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop

        init {
            // The swipe always goes to the right, so the arrow waits on the left (in Arabic too).
            addView(swipeIcon, LayoutParams(dp(32), dp(32), Gravity.CENTER_VERTICAL or Gravity.LEFT).apply { leftMargin = dp(10) })
            // v46: as in Telegram: others' comments on the starting side with their picture beside the last one
            // of a run; yours on the other side in a softly tinted bubble, without your picture or name.
            val own = me.isNotEmpty() && c.uid == me
            val rtl = rtl3
            val tail = !joinsNewer
            val tailW = dp(Discuss46.TAIL)
            body.gravity = if (own) Gravity.BOTTOM or Gravity.END else Gravity.BOTTOM
            body.setPaddingRelative(dp(8), 0, dp(8), 0)
            if (!own) {
                if (joinsNewer) {
                    body.addView(View(context), lp(dp(34), 1))
                } else {
                    val face = AvatarView(context, c.name, 34)
                    if (c.photo.isNotEmpty()) RoomPics.into(this@V30CommentsActivity, c.photo, face)
                    face.isClickable = true
                    face.contentDescription = c.name
                    face.setOnClickListener { UserCardSheet(this@V30CommentsActivity, ch, c.uid, c.name, c.photo, c.pid, c.uid == me).show() }
                    body.addView(face, lp(dp(34), dp(34)))
                }
            }
            // The bubble: Passkal's own bubble shape (round corners, a small one where a run joins, the tail
            // beside the picture on the last one). The time sits inside the last line.
            val fill = if (own) Discuss46.ownFill(s) else s.surfaceContainerHigh
            val big = dpf(if (own) 18f else Discuss46.BIG)
            val tailRtl = if (own) !rtl else rtl
            val bubble = column().apply {
                background = BubbleDrawable(fill, big, dpf(Discuss46.SMALL), tailW.toFloat(), joinsOlder, joinsNewer, tail, tailRtl)
                foreground = ripple(s.onSurface, null, BubbleDrawable(Color.WHITE, big, dpf(Discuss46.SMALL), tailW.toFloat(), joinsOlder, joinsNewer, tail, tailRtl))
                if (own) setPaddingRelative(dp(11), dp(4), tailW + dp(10), dp(4))
                else setPaddingRelative(tailW + dp(10), dp(4), dp(11), dp(4))
                minimumWidth = minOf(dp(120), (resources.displayMetrics.widthPixels * 0.3f).toInt())
            }
            if (!own && !joinsOlder) {
                val nameRow = row().apply { gravity = Gravity.CENTER_VERTICAL }
                nameRow.addView(text(c.name, Ty.labelLarge, Discuss46.nameColor(s, c.uid), 1).apply {
                    style(Ty.labelLarge, Discuss46.nameColor(s, c.uid), 600)
                    isClickable = true
                    setOnClickListener { UserCardSheet(this@V30CommentsActivity, ch, c.uid, c.name, c.photo, c.pid, c.uid == me).show() }
                })
                if (c.verified || (c.uid.isNotEmpty() && c.uid == oid && (ch.official || ch.verified))) VerifiedMark.add(nameRow, context, 14)
                if (c.uid.isNotEmpty() && c.uid == oid) {
                    nameRow.addView(text(Tx6.cmtOwnerTag, Ty.labelSmall, s.onSurfaceVariant, 1).apply {
                        background = rounded(alpha(s.accent, 0.12f), dpf(8f))
                        setTextColor(s.accent)
                        setPadding(dp(6), dp(1), dp(6), dp(1))
                    }, lp(WRAP, WRAP).apply { marginStart = dp(6) })
                }
                // v35: the name only (no ID here; the profile shows it), with the emoji status if there is one.
                bubble.addView(nameRow, lp(WRAP, WRAP).apply { bottomMargin = dp(1) })
            }
            if (c.rpId.isNotEmpty()) {
                val q = Discuss46.quote(this@V30CommentsActivity, s, c.rpName, c.rpText) { jumpTo(c.rpId) }
                bubble.addView(q, lp(MATCH, WRAP).apply { topMargin = dp(3); bottomMargin = dp(1) })
            }
            val onlyEmoji = c.text.isEmpty() && c.e.isNotEmpty()
            // Older comments kept one moving emoji apart from the text: alone it is big; with text it
            // sits after the text (never above it). New comments carry it inside the text itself.
            val legacyPk = !onlyEmoji && c.e.isNotEmpty() && PkStore.isId(c.e)
            if (onlyEmoji && PkStore.isId(c.e)) {
                bubble.addView(PkView(context, c.e, loop = true), lp(dp(64), dp(64)).apply { topMargin = dp(3) })
            }
            val clock = Discuss46.timeText(this@V30CommentsActivity, s, c, own)
            val voiceAlone = c.voiceId.isNotEmpty() && c.text.isEmpty() && c.rx.isEmpty()
            if (c.voiceId.isNotEmpty()) {
                val media = CloudMedia(c.voiceId, "voice", "voice.m4a", c.voiceSize, "audio/mp4", 0, 0, "", c.voiceDur, c.voiceWave)
                val fake = Post(c.id.hashCode(), c.at / 1000L, "")
                bubble.addView(VoiceBubble(this@V30CommentsActivity, s, ch, fake, media, c.voicePath, if (voiceAlone) clock else null) { if (selecting) toggleSel(c) else menu(c, bubble) },
                    lp(WRAP, WRAP).apply { topMargin = dp(2) })
            }
            // Formatting, quotes and code (a tap on code copies it); links open through the safe preview.
            val blocks = if (c.text.isEmpty()) emptyList() else if (c.ents.isNotEmpty()) Ents.blocks(c.text, c.ents) else RichText.blocks(c.text)
            val endsWithCode = blocks.lastOrNull() is TextBlock.Code
            blocks.forEachIndexed { bi, b ->
                when (b) {
                    is TextBlock.Para -> {
                        val rich = b.ents.isNotEmpty()
                        val sp = if (rich) Ents.render(s, b.text, b.ents) { url -> LinkGuard.open(this@V30CommentsActivity, s, url) }
                        else RichText3.paragraph(s, b.text) { url -> LinkGuard.open(this@V30CommentsActivity, s, url) }
                        val tv = (if (rich && Ents.hasSpoiler(b.ents)) spoilerText(sp, Ty.post, s.onSurface) else text(sp, Ty.post, s.onSurface)).apply {
                            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                            includeFontPadding = false
                            setOnTouchListener(LinkTouch())
                        }
                        if (rich) PkSpanCtx.host(tv)
                        if (bi == blocks.size - 1 && c.rx.isEmpty() && !legacyPk) bubble.addView(TextWithTimeLayout(context, tv, clock), lp(WRAP, WRAP).apply { topMargin = dp(2) })
                        else bubble.addView(tv, lp(WRAP, WRAP).apply { topMargin = dp(2) })
                    }
                    is TextBlock.Code -> {
                        val cb = CodeBlockView(this@V30CommentsActivity, s, b.lang, b.code) { copyNote(it, Txt.codeCopied) }
                        cb.textView.setOnClickListener { copyNote(b.code, Txt.codeCopied) }
                        cb.textView.setOnLongClickListener { menu(c, bubble); true }
                        bubble.addView(cb, lp(MATCH, WRAP).apply { topMargin = dp(4) })
                    }
                }
            }
            if (c.rx.isNotEmpty() || (c.text.isEmpty() && !voiceAlone) || endsWithCode || legacyPk) {
                val end = row().apply { gravity = Gravity.CENTER_VERTICAL }
                if (legacyPk) end.addView(PkView(context, c.e, loop = true), lp(dp(22), dp(22)).apply { marginEnd = dp(6) })
                if (c.rx.isNotEmpty()) {
                    val flow = FlowLayout(this@V30CommentsActivity, dp(4))
                    c.rx.entries.sortedByDescending { it.value }.forEach { (k, n) ->
                        flow.addView(RxChip(this@V30CommentsActivity, s, Rx12.Chip(k, n, c.mine == k), false) { react(c, k) })
                    }
                    end.addView(flow, lp(WRAP, WRAP).apply { marginEnd = dp(8) })
                }
                end.addView(clock)
                bubble.addView(end, lp(WRAP, WRAP).apply { topMargin = dp(4); gravity = Gravity.END })
            }
            val blp = lp(WRAP, WRAP)
            if (own) blp.marginStart = dp(56) else { blp.marginStart = dp(4); blp.marginEnd = dp(48) }
            body.addView(bubble, blp)
            addView(body, LayoutParams(MATCH, WRAP))
            bubble.isClickable = true
            bubble.isLongClickable = true
            bubble.setOnLongClickListener { if (selecting) toggleSel(c) else menu(c, bubble); true }
            bubble.setOnClickListener { if (selecting) toggleSel(c) else menu(c, bubble) }
            if (selecting && sel.contains(c.id)) setBackgroundColor(alpha(s.accent, 0.22f))
        }

        // Swipe right: answer this comment.
        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x
                    downY = e.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - downX
                    if (!closed && dx > slop * 2 && abs(dx) > abs(e.y - downY) * 1.5f) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
            }
            return false
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (!dragging) return super.onTouchEvent(e)
            val dx = (e.x - downX).coerceIn(0f, dpf(90f))
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    body.translationX = dx
                    val p = (dx / dpf(60f)).coerceIn(0f, 1f)
                    swipeIcon.alpha = p
                    swipeIcon.scaleX = 0.5f + 0.5f * p
                    swipeIcon.scaleY = 0.5f + 0.5f * p
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dx >= dpf(60f)) {
                        performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                        setReply(c)
                    }
                    body.animate().translationX(0f).setDuration(180).start()
                    swipeIcon.animate().alpha(0f).setDuration(180).start()
                    dragging = false
                }
            }
            return true
        }
    }

    private fun jumpTo(id: String) {
        for (i in 0 until list.childCount) {
            val v = list.getChildAt(i)
            if (v is CommentView && v.c.id == id) {
                scroll.smoothScrollTo(0, (v.top - dp(80)).coerceAtLeast(0))
                // v46: the comment glows a moment, then fades back (instead of switching off at once).
                val glow = android.graphics.drawable.ColorDrawable(alpha(s.accent, 0.18f))
                v.background = glow
                android.animation.ValueAnimator.ofInt(255, 0).apply {
                    startDelay = 650
                    duration = 450
                    addUpdateListener { glow.alpha = it.animatedValue as Int }
                    start()
                }
                return
            }
        }
    }

    /* ---------- actions ---------- */

    private fun menu(c: Cmt, anchor: View) {
        if (c.pending) return
        val acts = ArrayList<SheetAction>()
        if (!closed) acts.add(SheetAction(Tx6.cmtReply, R.drawable.ic_chat) { setReply(c) })
        if (Rx12.on(ch)) acts.add(SheetAction(Tx6.cmtReact, R.drawable.ic_mood) { reactSheet(c) })
        if (c.text.isNotEmpty()) acts.add(SheetAction(Txt.copy, R.drawable.ic_content_copy) { copyNote(c.text, Txt.copied) })
        val mine = c.uid == me
        if (ch.owned || amOwner || mine) acts.add(SheetAction(Tx48.cmtSelect, R.drawable.ic_check) { startSelect(c) })
        if (ch.owned || amOwner || mine) acts.add(SheetAction(Txt.delete, R.drawable.ic_delete, danger = true) { delete(c) })
        // v35: the owner (or an admin who may ban) restricts a person here: no comments, reactions or messages.
        if (!mine && ch.cloud && ch.can("ban")) {
            val on = Restricts.has(ch.id, c.uid)
            acts.add(SheetAction(if (on) Tx35.unrestrict else Tx35.restrict, R.drawable.ic_block, danger = !on) { Restricts.toggle(this, ch, c.uid, c.name, !on) })
            Restricts.check(this, ch.id, c.uid)
        }
        if (!mine) acts.add(SheetAction(Tx6.cmtReport, R.drawable.ic_flag) { UserCardSheet.report(this, ch, c.uid) })
        CenterMenu.show(this, s, menuPreview(c), acts)
    }

    /** The comment itself, shown above its actions in the middle of the screen. */
    private fun menuPreview(c: Cmt): View {
        val box = column().apply {
            background = rounded(if (me.isNotEmpty() && c.uid == me) Discuss46.ownFill(s) else s.surfaceContainerHigh, dpf(Discuss46.BIG))
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        box.addView(text(c.name, Ty.labelLarge, Discuss46.nameColor(s, c.uid), 1).apply { style(Ty.labelLarge, Discuss46.nameColor(s, c.uid), 600) })
        val shown = c.text.ifEmpty { "✨" }
        val sp: CharSequence = if (c.ents.length > 2) Ents.render(s, shown, c.ents) { } else shown
        box.addView(text("", Ty.bodyLarge, s.onSurface, 4).apply {
            this.text = sp
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            ellipsize = android.text.TextUtils.TruncateAt.END
            PkSpanCtx.host(this)
        }, lp(WRAP, WRAP).apply { topMargin = dp(2) })
        return box
    }

    /** The channel's reactions: the quick ones, then all of them. */
    private fun reactSheet(c: Cmt) {
        val sheet = MgSheet(this, 0.62f)
        val col = column()
        col.addView(text(Tx6.rxTitle, Ty.titleMedium, s.onSurface, 1).apply { setPadding(dp(24), 0, dp(24), dp(8)) })
        val grid = MixGrid(this, s, 48) { code ->
            sheet.close()
            react(c, code)
        }
        grid.highlight = { it == c.mine }
        grid.setSections(RxSections.of(ch))
        col.addView(mixScroll(grid), lp(MATCH, 0, 1f).apply { setMargins(dp(8), 0, dp(8), dp(8)) })
        sheet.content.addView(col, flp(MATCH, MATCH))
        sheet.show()
    }

    private fun react(c: Cmt, code: String) {
        val e = if (c.mine == code) "" else code
        Api.call(this, "POST", "/v1/comments/react", JSONObject().put("channel", ch.id).put("post", postId).put("id", c.id).put("e", e)) { r ->
            if (isFinishing) return@call
            if (!r.ok) return@call errorNote(Cloud.message(r.error ?: "network"))
            load(true)
        }
    }

    @Deprecated("back")
    override fun onBackPressed() {
        if (selecting) endSelect() else super.onBackPressed()
    }

    private fun canDel(c: Cmt) = !c.pending && !c.failed && (ch.owned || amOwner || (me.isNotEmpty() && c.uid == me))

    private fun startSelect(c: Cmt) {
        selecting = true
        sel.clear()
        sel.add(c.id)
        normalBar.visibility = View.GONE
        selBar.visibility = View.VISIBLE
        selUpdate()
    }

    private fun endSelect() {
        selecting = false
        sel.clear()
        selBar.visibility = View.GONE
        normalBar.visibility = View.VISIBLE
        draw()
    }

    private fun toggleSel(c: Cmt) {
        if (!canDel(c)) return
        if (!sel.add(c.id)) sel.remove(c.id)
        if (sel.isEmpty()) endSelect() else selUpdate()
    }

    private fun selectAll() {
        val all = items.filter { canDel(it) }.map { it.id }
        if (sel.size >= all.size) sel.clear() else sel.addAll(all)
        if (sel.isEmpty()) endSelect() else selUpdate()
    }

    private fun selUpdate() {
        selCount.text = sel.size.toString()
        draw()
    }

    private fun deleteSelected() {
        val ids = sel.toList()
        if (ids.isEmpty()) return
        MgDialog.show(this, s, Tx6.cmtDeleteTitle, Tx48.cmtDeleteMany(ids.size), Txt.delete, Txt.cancel) {
            items = items.filter { !ids.contains(it.id) }
            CommentsCache.forget(ch.id, postId, ids)
            selecting = false
            sel.clear()
            selBar.visibility = View.GONE
            normalBar.visibility = View.VISIBLE
            draw()
            var left = ids.size
            ids.forEach { id ->
                Api.call(this, "POST", "/v1/comments/delete", JSONObject().put("channel", ch.id).put("post", postId).put("id", id)) { r ->
                    if (isFinishing) return@call
                    if (!r.ok) errorNote(Cloud.message(r.error ?: "network"))
                    left--
                    if (left == 0) load(true)
                }
            }
        }
    }

    private fun delete(c: Cmt) {
        MgDialog.show(this, s, Tx6.cmtDeleteTitle, Tx6.cmtDeleteBody, Txt.delete, Txt.cancel) {
            items = items.filter { it.id != c.id }
            CommentsCache.forget(ch.id, postId, listOf(c.id))
            draw()
            Api.call(this, "POST", "/v1/comments/delete", JSONObject().put("channel", ch.id).put("post", postId).put("id", c.id)) { r ->
                if (isFinishing) return@call
                if (!r.ok) errorNote(Cloud.message(r.error ?: "network"))
                load(true)
            }
        }
    }

    private fun setReply(c: Cmt?) {
        replyTo = c
        Discuss46.showReply(replyBar, c != null)
        if (c != null) {
            replyName.text = String.format(Locale.US, Tx46u.replyTo, c.name)
            replyText.text = c.text.ifEmpty { "✨" }
            input.requestFocus()
            (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(input, 0)
        }
    }

    private fun setPk(e: String) {
        pk = e
        pkBox.removeAllViews()
        pkBox.visibility = if (e.isEmpty()) View.GONE else View.VISIBLE
        if (e.isNotEmpty()) pkBox.addView(PkView(this, e, loop = true), flp(MATCH, MATCH))
    }

    /** v35: every emoji goes into the text where the cursor is; a moving one moves right there, beside the words. */
    private fun insertEmoji(e: String) {
        val t = input.text ?: return
        val a = minOf(input.selectionStart.coerceAtLeast(0), input.selectionEnd.coerceAtLeast(0))
        val b = maxOf(input.selectionStart.coerceAtLeast(0), input.selectionEnd.coerceAtLeast(0))
        val piece = if (PkStore.isId(e)) PkStore.fallback(e) else e
        if (t.length - (b - a) + piece.length > Limits.COMMENT) return
        t.replace(a, b, piece)
        if (PkStore.isId(e) && t.getSpans(0, t.length, PkSpan::class.java).size < 40) {
            t.setSpan(PkSpan(e, piece), a, a + piece.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            PkSpanCtx.host(input)
        }
        input.setSelection((a + piece.length).coerceAtMost(t.length))
    }

    private fun emojiSheet() {
        val sheet = MgSheet(this)
        val panel = EmojiPanel(this, s, onEmoji = { e ->
            insertEmoji(e)
            sheet.close()
        }, onDelete = {})
        sheet.content.addView(panel, flp(MATCH, dp(320)).apply { setMargins(dp(12), 0, dp(12), dp(12)) })
        panel.post { panel.refresh() }
        sheet.show()
    }

    private fun updateSendIcon() {
        val mic = !sendReady && (mediaOn || amOwner || isOwner)
        micIcon.visibility = if (mic) View.VISIBLE else View.GONE
        sendIcon.visibility = if (mic) View.GONE else View.VISIBLE
    }

    private fun startVoice() {
        if (recPanel != null || sending || closed) return
        if (RoomMicGuard.busy()) return BusyCard(this, Tx48.voiceBusyTitle, Tx48.voiceInCallText).show()
        withPermission(android.Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok || isFinishing) return@withPermission
            if (RoomMicGuard.busy()) return@withPermission BusyCard(this, Tx48.voiceBusyTitle, Tx48.voiceInCallText).show()
            VoicePlayer.stop()
            val panel = RecordPanel(this, s, onClose = {
                recPanel?.let { bottomBox.removeView(it) }
                recPanel = null
                inputBar.visibility = View.VISIBLE
            }, onSend = { file, dur, wave -> sendVoice(file, dur, wave) })
            hideKeyboard()
            inputBar.visibility = View.GONE
            bottomBox.addView(panel, 0, flp(MATCH, WRAP))
            recPanel = panel
            if (!panel.begin()) {
                bottomBox.removeView(panel)
                recPanel = null
                inputBar.visibility = View.VISIBLE
                errorNote(Tx6.voiceFailed)
            }
        }
    }

    private fun sendVoice(file: java.io.File, dur: Int, wave: String) {
        val keep = java.io.File(java.io.File(filesDir, "outbox").apply { mkdirs() }, file.name)
        val path = if (file.renameTo(keep)) keep.absolutePath else file.absolutePath
        val local = JSONObject().put("id", "local_" + System.nanoTime()).put("uid", me).put("name", Session.displayName(this))
            .put("photo", ProfileStore.photoKey(this)).put("pid", ProfileStore.pid(this)).put("text", "").put("e", "")
            .put("at", System.currentTimeMillis())
            .put("voice", JSONObject().put("id", "local").put("dur", dur).put("w", wave).put("size", 0))
        replyTo?.let { local.put("rp", JSONObject().put("id", it.id).put("name", it.name).put("text", it.text.take(80))) }
        val temp = Cmt(local).also { it.pending = true; it.voicePath = path }
        val reply = replyTo
        items = items + temp
        setReply(null)
        draw()
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        val app = applicationContext
        val fail = { err: String? ->
            temp.pending = false
            temp.failed = true
            temp.drop = { items = items.filter { it !== temp }; draw() }
            draw()
            errorNote(when (err) {
                "slow_mode" -> String.format(Locale.US, Tx6.cmtSlowMode, slowLabel(slow))
                "slow_down" -> Tx6.cmtSlowDown
                "comments_closed" -> Tx6.cmtClosed
                "media_off" -> Tx48.cmtMediaOff
                else -> Cloud.message(err ?: "network")
            })
        }
        Transfer.upload(app, java.io.File(path), "voice", "voice.m4a", "audio/mp4", mapOf("X-Dur" to dur.toString(), "X-Wave" to wave)) { u ->
            if (isFinishing) return@upload
            if (!u.ok) return@upload fail(u.error)
            val body = JSONObject().put("channel", ch.id).put("post", postId).put("text", "").put("e", "")
                .put("voice", JSONObject().put("id", u.id).put("dur", dur))
            reply?.let { body.put("reply", it.id) }
            Api.call(this, "POST", "/v1/comments/add", body) { r ->
                if (isFinishing) return@call
                if (!r.ok) return@call fail(r.error)
                try {
                    val media = CloudMedia(u.id, "voice", "voice.m4a", 0L, "audio/mp4", 0, 0, "", dur, wave)
                    java.io.File(path).copyTo(VoiceFiles.local(app, media), overwrite = true)
                } catch (e: Throwable) {}
                r.data?.optJSONObject("comment")?.let { o -> items = items.map { if (it === temp) Cmt(o) else it } }
                draw()
                load(true)
            }
        }
    }

    private fun send() {
        if (sending || closed) return
        val raw = input.text.toString()
        val text = raw.trim()
        if (text.isEmpty() && pk.isEmpty()) return
        val ents = if (text.isEmpty()) "" else Ents.fromEditable(input.text, raw.indexOf(text).coerceAtLeast(0), text.length)
        // The same comment twice: refused here too (the server checks as well).
        if (items.any { it.uid == me && it.text.equals(text, ignoreCase = true) && it.e == pk }) return errorNote(Tx6.cmtDup)
        sending = true
        val body = JSONObject().put("channel", ch.id).put("post", postId).put("text", text).put("e", pk)
        replyTo?.let { body.put("reply", it.id) }
        if (ents.startsWith("[")) body.put("ents", JSONArray(ents))
        // Shown at once (with a clock), the box is cleared at once; the server confirms after.
        val local = JSONObject().put("id", "local_" + System.nanoTime()).put("uid", me).put("name", Session.displayName(this))
            .put("photo", ProfileStore.photoKey(this)).put("pid", ProfileStore.pid(this)).put("text", text).put("e", pk)
            .put("at", System.currentTimeMillis())
        if (ents.startsWith("[")) local.put("ents", JSONArray(ents))
        replyTo?.let { local.put("rp", JSONObject().put("id", it.id).put("name", it.name).put("text", it.text.take(80))) }
        val temp = Cmt(local).also { it.pending = true }
        val keepText = text
        val keepPk = pk
        items = items + temp
        CommentsCache.add(ch.id, postId, local)
        input.setText("")
        setPk("")
        setReply(null)
        draw()
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        sending = false
        val localId = local.optString("id")
        Api.call(applicationContext, "POST", "/v1/comments/add", body) { r ->
            if (r.ok) r.data?.optJSONObject("comment")?.let { CommentsCache.add(ch.id, postId, it, localId) }
            else CommentsCache.forget(ch.id, postId, listOf(localId))
            if (isFinishing) return@call
            if (!r.ok) {
                if (r.error == "restricted") {
                    items = items.filter { it !== temp }
                    draw()
                    Restricts.markMe(ch.id, true)
                    restrictedMe = true
                    return@call drawBottom()
                }
                temp.pending = false
                temp.failed = true
                temp.drop = {
                    items = items.filter { it !== temp }
                    draw()
                    if (input.text.isEmpty()) {
                        input.setText(keepText)
                        input.setSelection(input.text.length)
                        setPk(keepPk)
                    }
                }
                draw()
                return@call errorNote(when (r.error) {
                    "duplicate" -> Tx6.cmtDup
                    "slow_mode" -> String.format(Locale.US, Tx6.cmtSlowMode, slowLabel(slow))
                    "slow_down" -> Tx6.cmtSlowDown
                    "comments_closed" -> Tx6.cmtClosed
                    "too_long" -> Tx6.cmtLong
                    "thread_full" -> Tx6.cmtFull
                    else -> Cloud.message(r.error ?: "network")
                })
            }
            // The server's copy takes the place of the one on the screen.
            r.data?.optJSONObject("comment")?.let { o -> items = items.map { if (it === temp) Cmt(o) else it } }
            draw()
            load(true)
        }
    }

    private fun slowLabel(secs: Int): String = when (secs) {
        3 -> Tx6.cmtSlow3
        5 -> Tx6.cmtSlow5
        10800 -> Tx6.cmtSlow3h
        else -> Tx6.cmtSlowOff
    }

    /** Owner (top ⋮): stop / allow the comments, the wait between comments, delete them all. */
    private fun ownerMenu(anchor: View) {
        val acts = ArrayList<SheetAction>()
        // Stopping / allowing this post's comments: the channel owner only (never an admin).
        if (isOwner || ch.owned) acts.add(
            SheetAction(if (closed) Tx6.cmtOpen else Tx6.cmtStop, R.drawable.ic_block) {
                Api.call(this, "POST", "/v1/comments/close", JSONObject().put("channel", ch.id).put("post", postId).put("on", !closed)) { r ->
                    if (!isFinishing) { if (r.ok) load(true) else errorNote(Cloud.message(r.error ?: "network")) }
                }
            })
        acts.add(SheetAction(Tx48.cmtSettings, R.drawable.ic_clock) { commentSettings() })
        MgMenu.show(anchor, s, acts)
    }

    /** Owner: this channel's comment settings (each channel has its own): voices, wait time, delete them all. */
    private fun commentSettings() {
        val acts = ArrayList<SheetAction>()
        acts.add(SheetAction(if (mediaOn) Tx48.cmtMediaToggleOn else Tx48.cmtMediaToggleOff, R.drawable.ic_block) {
            val v = !mediaOn
            mediaOn = v
            updateSendIcon()
            note(Tx6.cmtSaved)
            Api.call(this, "POST", "/v1/discuss/media", JSONObject().put("channel", ch.id).put("on", v)) { r ->
                if (!isFinishing && !r.ok) { mediaOn = !v; updateSendIcon(); errorNote(Cloud.message(r.error ?: "network")) }
            }
        })
        acts.add(SheetAction(Tx6.cmtSlowTitle + " · " + slowLabel(slow), R.drawable.ic_clock) {
            ActionSheet(this, Tx6.cmtSlowTitle, listOf(0, 3, 5, 10800).map { v ->
                SheetAction((if (v == slow) "✓  " else "") + slowLabel(v), R.drawable.ic_clock) {
                    val old = slow
                    slow = v
                    note(Tx6.cmtSaved)
                    Api.call(this, "POST", "/v1/discuss/slow", JSONObject().put("channel", ch.id).put("secs", v)) { r ->
                        if (!isFinishing && !r.ok) { slow = old; errorNote(Cloud.message(r.error ?: "network")) }
                    }
                }
            }).show()
        })
        acts.add(SheetAction(Tx6.cmtClearAll, R.drawable.ic_delete, danger = true) {
            MgDialog.show(this, s, Tx6.cmtClearAll, Tx6.cmtClearBody, Txt.delete, Txt.cancel) {
                CommentsCache.forgetAll(ch.id, postId)
                items = emptyList()
                draw()
                Api.call(this, "POST", "/v1/comments/clear", JSONObject().put("channel", ch.id).put("post", postId)) { r ->
                    if (!isFinishing && !r.ok) { errorNote(Cloud.message(r.error ?: "network")); load(true) }
                }
            }
        })
        acts.add(SheetAction(Tx48.cmtClearChannel, R.drawable.ic_delete, danger = true) {
            MgDialog.show(this, s, Tx48.cmtClearChannel, Tx48.cmtClearChannelBody, Txt.delete, Txt.cancel) {
                CommentsCache.clearChannel(ch.id)
                items = emptyList()
                draw()
                Api.call(this, "POST", "/v1/comments/clearall", JSONObject().put("channel", ch.id)) { r ->
                    if (!isFinishing && !r.ok) { errorNote(Cloud.message(r.error ?: "network")); load(true) }
                }
            }
        })
        ActionSheet(this, Tx48.cmtSettings, acts).show()
    }
}
