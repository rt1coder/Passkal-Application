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

/** "12 comments" at the bottom of a post, with the last three faces. */
@SuppressLint("ViewConstructor")
class CommentsRow(private val act: V3Activity, s: Mg, ch: Channel, post: Post) : LinearLayout(act) {
    init {
        orientation = VERTICAL
        addView(View(act).apply { setBackgroundColor(alpha(s.onSurface, 0.10f)) }, LayoutParams(MATCH, 1))
        val row = act.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(12), act.dp(8), act.dp(8), act.dp(8))
            background = rippleRound(s.onSurface, 0f)
            isClickable = true
            setOnClickListener {
                act.startActivity(android.content.Intent(act, V30CommentsActivity::class.java).putExtra("id", ch.id).putExtra("post", post.id))
            }
        }
        if (post.faces.isNotEmpty()) {
            val faces = FrameLayout(act)
            post.faces.forEachIndexed { i, k ->
                val f = AvatarView(act, "?", 24)
                f.background = oval(s.surfaceContainerHigh)
                f.setPadding(act.dp(1), act.dp(1), act.dp(1), act.dp(1))
                if (k.isNotEmpty()) RoomPics.into(act, k, f)
                faces.addView(f, FrameLayout.LayoutParams(act.dp(26), act.dp(26)).apply { marginStart = act.dp(16) * i })
            }
            row.addView(faces, LayoutParams(act.dp(26 + 16 * (post.faces.size - 1)), act.dp(26)).apply { marginEnd = act.dp(8) })
        } else {
            row.addView(SvgIcon(act, Icons20.CHAT, s.accent), LayoutParams(act.dp(20), act.dp(20)).apply { marginEnd = act.dp(8) })
        }
        val label = if (post.cmt <= 0) Tx6.cmtWrite else String.format(Locale.US, Tx6.cmtCount, post.cmt)
        row.addView(act.text(label, Ty.labelLarge, s.accent, 1), LayoutParams(0, WRAP, 1f))
        row.addView(act.icon(R.drawable.ic_chevron_right, s.accent, 20))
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

    /** Shown at once, before the server answered (a clock instead of the time). */
    var pending = false
}

/**
 * The last answer for each post's comments (kept while the app runs): the page opens with them at
 * once, then only asks "anything new?". Filled in the background when a channel is opened.
 */
object CommentsCache {
    private val map = HashMap<String, JSONObject>()
    private val loading = HashSet<String>()

    private fun key(ch: Long, post: Int) = "$ch:$post"

    fun get(ch: Long, post: Int): JSONObject? = map[key(ch, post)]

    fun put(ch: Long, post: Int, d: JSONObject) {
        if (map.size > 300) map.clear()
        map[key(ch, post)] = d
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
    private var amOwner = false
    private var isOwner = false
    private var oid = ""
    private var me = ""
    private var sending = false
    private val main = Handler(Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            load(false)
            main.postDelayed(this, 4000)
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
        setScreen(build())
        // Opened before (or warmed when the channel was opened): shown at once.
        CommentsCache.get(ch.id, postId)?.let { apply(it) }
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        val titles = column()
        titles.addView(text(Tx6.cmtTitle, Ty.titleLarge, s.onSurface, 1))
        sub = text(ch.title, Ty.bodySmall, s.onSurfaceVariant, 1)
        titles.addView(sub)
        bar.addView(titles, lp(0, WRAP, 1f).apply { marginStart = dp(8) })
        lateinit var more: View
        more = iconButton(R.drawable.ic_more_vert, s.onSurface, Txt.more) { ownerMenu(more) }
        more.visibility = if (ch.can("cmt")) View.VISIBLE else View.GONE
        bar.addView(more)
        root.addView(bar, lp(MATCH, WRAP))

        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true }
        list = column().apply { setPadding(dp(8), dp(8), dp(8), dp(12)) }
        scroll.addView(list)
        root.addView(scroll, lp(MATCH, 0, 1f))

        // Who you're answering (above the box).
        replyBar = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(12), dp(6), dp(4), dp(6))
            setBackgroundColor(s.surfaceContainer)
        }
        replyBar.addView(SvgIcon(this, Icons20.CHAT, s.accent), lp(dp(20), dp(20)))
        val rcol = column()
        replyName = text("", Ty.labelMedium, s.accent, 1)
        replyText = text("", Ty.bodySmall, s.onSurfaceVariant, 1)
        rcol.addView(replyName)
        rcol.addView(replyText)
        replyBar.addView(rcol, lp(0, WRAP, 1f).apply { marginStart = dp(10) })
        replyBar.addView(iconButton(R.drawable.ic_close, s.onSurfaceVariant, Txt.close) { setReply(null) })
        root.addView(replyBar, lp(MATCH, WRAP))

        bottomBox = FrameLayout(this).apply { setBackgroundColor(s.surfaceContainer) }
        inputBar = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        inputBar.addView(iconButton(R.drawable.ic_mood, s.onSurfaceVariant, Tx6.cmtEmoji) { emojiSheet() })
        input = EditText(this).apply {
            hint = Tx6.cmtHint
            setHintTextColor(s.onSurfaceVariant)
            setTextColor(s.onSurface)
            textSize = 16f
            background = null
            maxLines = 5
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            filters = arrayOf(InputFilter.LengthFilter(Limits.COMMENT))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        PkSpanCtx.guard(input)
        inputBar.addView(input, lp(0, WRAP, 1f))
        // Select words: bold, italic, underline, strike, code, quote, spoiler, link (as in posts).
        FormatMenu.attach(this, s, input)
        pkBox.isClickable = true
        pkBox.setOnClickListener { setPk("") }
        inputBar.addView(pkBox, lp(dp(32), dp(32)).apply { marginEnd = dp(4) })
        inputBar.addView(iconButton(R.drawable.ic_send, s.accent, Tx6.cmtSend) { send() })
        bottomBox.addView(inputBar, flp(MATCH, WRAP))
        closedNote = text(Tx6.cmtClosed, Ty.bodyMedium, s.onSurfaceVariant, 2).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            visibility = View.GONE
        }
        bottomBox.addView(closedNote, flp(MATCH, WRAP))
        val rb = Restricts.bar(this, s).apply { visibility = View.GONE }
        restrictBar = rb
        bottomBox.addView(rb, flp(MATCH, WRAP))
        root.addView(bottomBox, lp(MATCH, WRAP))
        Restricts.me(this, ch) { on -> if (on != restrictedMe && !isFinishing) { restrictedMe = on; drawBottom() } }
        draw()
        return root
    }

    override fun onResume() {
        super.onResume()
        main.removeCallbacks(poll)
        main.post(poll)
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
                return@call
            }
            if (!d.optBoolean("same")) CommentsCache.put(ch.id, postId, d)
            apply(d)
        }
    }

    /** An answer from the server (or the one kept from before): shown. */
    private fun apply(d: JSONObject) {
        run {
            val wasClosed = closed
            closed = d.optBoolean("closed")
            slow = d.optInt("slow")
            amOwner = d.optBoolean("owner")
            isOwner = d.optBoolean("own")
            oid = d.optString("oid")
            me = d.optString("me")
            rev = d.optInt("rev")
            if (d.optBoolean("same")) {
                if (wasClosed != closed) drawBottom()
                return
            }
            val a = d.optJSONArray("items") ?: return
            // Yours still on its way stays on the screen until the server has it.
            val waiting = items.filter { it.pending }
            items = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> Cmt(o) } } + waiting
            draw()
        }
    }

    private fun atBottom(): Boolean = scroll.getChildAt(0)?.let { it.bottom - (scroll.height + scroll.scrollY) < dp(80) } ?: true

    private fun draw() {
        val stick = atBottom()
        list.removeAllViews()
        // The post itself, on top (short).
        val post = ch.posts.firstOrNull { it.cloud && it.id == postId }
        val head = column().apply {
            background = rounded(s.surfaceContainerHigh, dpf(14f))
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        head.addView(text(ch.title, Ty.labelLarge, s.accent, 1))
        val ptext = post?.let { RichText.plain(it.text).trim() }.orEmpty().ifEmpty { Tx6.pinPhoto }
        head.addView(text(ptext, Ty.bodyMedium, s.onSurface, 4).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
        list.addView(head, lp(MATCH, WRAP).apply { bottomMargin = dp(12) })
        if (items.isEmpty()) {
            list.addView(text(Tx6.cmtEmpty, Ty.bodyMedium, s.onSurfaceVariant, 2).apply {
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(32), dp(16), dp(32))
            }, lp(MATCH, WRAP))
        }
        items.forEach { list.addView(CommentView(it), lp(MATCH, WRAP).apply { topMargin = dp(4) }) }
        sub.text = if (items.isEmpty()) ch.title else String.format(Locale.US, Tx6.cmtCount, items.size)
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
    private inner class CommentView(val c: Cmt) : FrameLayout(this@V30CommentsActivity) {
        private val swipeIcon = SvgIcon(context, Icons20.CHAT, s.accent).apply { alpha = 0f }
        private val body = row()
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop

        init {
            addView(swipeIcon, LayoutParams(dp(24), dp(24), Gravity.CENTER_VERTICAL or Gravity.START).apply { marginStart = dp(8) })
            body.gravity = Gravity.BOTTOM
            val face = AvatarView(context, c.name, 32)
            if (c.photo.isNotEmpty()) RoomPics.into(this@V30CommentsActivity, c.photo, face)
            face.isClickable = true
            face.setOnClickListener { UserCardSheet(this@V30CommentsActivity, ch, c.uid, c.name, c.photo, c.pid, c.uid == me).show() }
            body.addView(face, lp(dp(32), dp(32)))
            // Compact like Telegram: small paddings, the time inside the last line (or after the reactions).
            // v35: a tidy bubble: never narrower than ~42% of the screen (a short "مرحبا" no longer looks squeezed),
            // rounded corners with a small "tail" corner next to the picture.
            val bubble = column().apply {
                background = tailBubble(s.surfaceContainerHigh)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                minimumWidth = (resources.displayMetrics.widthPixels * 0.42f).toInt()
            }
            val nameRow = row().apply { gravity = Gravity.CENTER_VERTICAL }
            nameRow.addView(text(c.name, Ty.labelLarge, NameColors.of(c.uid), 1).apply {
                isClickable = true
                setOnClickListener { UserCardSheet(this@V30CommentsActivity, ch, c.uid, c.name, c.photo, c.pid, c.uid == me).show() }
            })
            if (c.verified) VerifiedMark.add(nameRow, context, 14)
            if (c.uid.isNotEmpty() && c.uid == oid) {
                nameRow.addView(text(Tx6.cmtOwnerTag, Ty.labelSmall, s.accent, 1), lp(WRAP, WRAP).apply { marginStart = dp(6) })
            }
            // v35: the name only (no ID here; the profile shows it), with the emoji status if there is one.
            bubble.addView(nameRow)
            if (c.rpId.isNotEmpty()) {
                val q = row().apply {
                    background = rounded(alpha(s.accent, 0.12f), dpf(6f))
                    setPadding(0, dp(2), dp(8), dp(2))
                    isClickable = true
                    setOnClickListener { jumpTo(c.rpId) }
                }
                q.addView(View(context).apply { background = rounded(s.accent, dpf(1.5f)) }, lp(dp(3), MATCH))
                val qc = column()
                qc.addView(text(c.rpName, Ty.labelMedium, s.accent, 1))
                qc.addView(text(c.rpText, Ty.bodySmall, s.onSurfaceVariant, 1))
                q.addView(qc, lp(WRAP, WRAP).apply { marginStart = dp(6) })
                bubble.addView(q, lp(WRAP, WRAP).apply { topMargin = dp(3) })
            }
            val onlyEmoji = c.text.isEmpty() && c.e.isNotEmpty()
            // Older comments kept one moving emoji apart from the text: alone it is big; with text it
            // sits after the text (never above it). New comments carry it inside the text itself.
            val legacyPk = !onlyEmoji && c.e.isNotEmpty() && PkStore.isId(c.e)
            if (onlyEmoji && PkStore.isId(c.e)) {
                bubble.addView(PkView(context, c.e, loop = true), lp(dp(64), dp(64)).apply { topMargin = dp(3) })
            }
            val clock = text(if (c.pending) "◷" else android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(c.at)), Ty.labelSmall, s.onSurfaceVariant, 1).apply {
                textDirection = View.TEXT_DIRECTION_LTR
                textSize = 11f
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
                        val tv = (if (rich && Ents.hasSpoiler(b.ents)) spoilerText(sp, Ty.bodyLarge, s.onSurface) else text(sp, Ty.bodyLarge, s.onSurface)).apply {
                            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                            setLineSpacing(0f, 1f)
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
            if (c.rx.isNotEmpty() || c.text.isEmpty() || endsWithCode || legacyPk) {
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
                bubble.addView(end, lp(WRAP, WRAP).apply { topMargin = dp(4) })
            }
            body.addView(bubble, lp(WRAP, WRAP).apply { marginStart = dp(6); marginEnd = dp(56) })
            addView(body, LayoutParams(MATCH, WRAP))
            bubble.isClickable = true
            bubble.isLongClickable = true
            bubble.setOnLongClickListener { menu(c, bubble); true }
            bubble.setOnClickListener { menu(c, bubble) }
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
                    swipeIcon.alpha = (dx / dpf(60f)).coerceIn(0f, 1f)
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
                v.setBackgroundColor(alpha(s.accent, 0.18f))
                v.postDelayed({ v.setBackgroundColor(Color.TRANSPARENT) }, 900)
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

    /** A rounded bubble whose bottom corner beside the picture is small (where the bubble "comes from"). */
    private fun tailBubble(color: Int): android.graphics.drawable.GradientDrawable {
        val r = dpf(18f)
        val t = dpf(6f)
        val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        // Corners: top-left, top-right, bottom-right, bottom-left (two numbers each). The picture is at the start side.
        val bl = if (rtl) r else t
        val br = if (rtl) t else r
        return android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadii = floatArrayOf(r, r, r, r, br, br, bl, bl)
        }
    }

    /** The comment itself, shown above its actions in the middle of the screen. */
    private fun menuPreview(c: Cmt): View {
        val box = column().apply {
            background = rounded(s.surfaceContainerHigh, dpf(18f))
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        box.addView(text(c.name, Ty.labelLarge, NameColors.of(c.uid), 1))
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

    private fun delete(c: Cmt) {
        MgDialog.show(this, s, Tx6.cmtDeleteTitle, Tx6.cmtDeleteBody, Txt.delete, Txt.cancel) {
            items = items.filter { it.id != c.id }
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
        replyBar.visibility = if (c == null) View.GONE else View.VISIBLE
        if (c != null) {
            replyName.text = c.name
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
        input.setText("")
        setPk("")
        setReply(null)
        draw()
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        sending = false
        Api.call(this, "POST", "/v1/comments/add", body) { r ->
            if (isFinishing) return@call
            if (!r.ok) {
                items = items.filter { it !== temp }
                draw()
                if (input.text.isEmpty()) {
                    input.setText(keepText)
                    input.setSelection(input.text.length)
                    setPk(keepPk)
                }
                if (r.error == "restricted") {
                    Restricts.markMe(ch.id, true)
                    restrictedMe = true
                    return@call drawBottom()
                }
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
        acts.add(SheetAction(Tx6.cmtSlowTitle + " · " + slowLabel(slow), R.drawable.ic_clock) {
                ActionSheet(this, Tx6.cmtSlowTitle, listOf(0, 3, 5, 10800).map { v ->
                    SheetAction((if (v == slow) "✓  " else "") + slowLabel(v), R.drawable.ic_clock) {
                        Api.call(this, "POST", "/v1/discuss/slow", JSONObject().put("channel", ch.id).put("secs", v)) { r ->
                            if (!isFinishing) { if (r.ok) { slow = v; note(Tx6.cmtSaved) } else errorNote(Cloud.message(r.error ?: "network")) }
                        }
                    }
                }).show()
            })
        acts.add(SheetAction(Tx6.cmtClearAll, R.drawable.ic_delete, danger = true) {
                MgDialog.show(this, s, Tx6.cmtClearAll, Tx6.cmtClearBody, Txt.delete, Txt.cancel) {
                    Api.call(this, "POST", "/v1/comments/clear", JSONObject().put("channel", ch.id).put("post", postId)) { r ->
                        if (!isFinishing) { if (r.ok) { items = emptyList(); draw() } else errorNote(Cloud.message(r.error ?: "network")) }
                    }
                }
            })
        MgMenu.show(anchor, s, acts)
    }
}

