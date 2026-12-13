// v35: channel stories. The staff add a photo or a video (up to 3 minutes, 3 a day) through the usual editor or the
// camera, write a caption with formatting and moving emoji, choose who sees it (every member - with exceptions - in
// blue, or chosen members in light orange; the two colours never change with the theme) and whether screenshots are
// allowed. A story is never a channel post: it lives 24 hours behind a ring around the channel's picture.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.abs

/** Story colours: fixed, the same in every theme. */
object StoryColors {
    const val ALL_A = 0xFF2AABEE.toInt()
    const val ALL_B = 0xFF1E88E5.toInt()
    const val SEL_A = 0xFFFFC46B.toInt()
    const val SEL_B = 0xFFFFA94D.toInt()
    const val SEEN = 0xFF9AA0A6.toInt()
}

/** The stories a channel has now (as this person may see them), kept for a minute. */
object Stories {
    private val cache = HashMap<Long, Pair<Long, JSONArray>>()
    private const val P = "passkal_v35_storyseen"

    fun cached(id: Long): JSONArray? = cache[id]?.second

    fun drop(id: Long) {
        cache.remove(id)
    }

    /** v36: stories fetched for the row at the top (many channels in one request). */
    fun put(id: Long, arr: JSONArray) {
        cache[id] = System.currentTimeMillis() to arr
    }

    fun load(ctx: Context, id: Long, force: Boolean = false, done: (JSONArray) -> Unit) {
        val now = System.currentTimeMillis()
        if (!force) cache[id]?.let { if (now - it.first < 60_000L) return done(it.second) }
        if (!force && ChExtra.story(ctx, id) <= now) return done(JSONArray())
        Api.call(ctx, "POST", "/v1/stories/list", JSONObject().put("channel", id)) { r ->
            val arr = r.data?.optJSONArray("stories")
            if (r.ok && arr != null) {
                cache[id] = System.currentTimeMillis() to arr
                if (arr.length() == 0) ChExtra.put(ctx, id, "story", 0L)
                done(arr)
            } else done(cache[id]?.second ?: JSONArray())
        }
    }

    private fun seenSet(ctx: Context): MutableSet<String> =
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getStringSet("ids", emptySet())?.toMutableSet() ?: mutableSetOf()

    fun seen(ctx: Context, sid: String): Boolean = sid in seenSet(ctx)

    fun markSeen(ctx: Context, sid: String) {
        val s = seenSet(ctx)
        if (!s.add(sid)) return
        val keep = if (s.size > 400) s.toList().takeLast(300).toMutableSet() else s
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putStringSet("ids", keep).apply()
        StoriesBar.seenChanged(ctx)
    }

    /** 0 = no story, 1 = new (blue), 2 = new for chosen members (light orange), 3 = all seen (grey). */
    fun ringKind(ctx: Context, arr: JSONArray): Int {
        if (arr.length() == 0) return 0
        var unseen = false
        var sel = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (!seen(ctx, o.optString("id"))) {
                unseen = true
                if (o.optBoolean("sel")) sel = true
            }
        }
        return when {
            !unseen -> 3
            sel -> 2
            else -> 1
        }
    }
}

/** The ring around a channel's picture while it has a story. */
class StoryRing(ctx: Context) : FrameLayout(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val r = RectF()
    private var shown = 0f
    var kind = 0
        set(v) {
            if (v == field) return
            val was = field
            field = v
            val target = if (v == 0) 0f else 1f
            if ((was == 0) != (v == 0)) {
                ValueAnimator.ofFloat(shown, target).apply {
                    duration = 260
                    addUpdateListener { a ->
                        shown = a.animatedValue as Float
                        val sc = 1f - 0.16f * shown
                        for (i in 0 until childCount) getChildAt(i).apply { scaleX = sc; scaleY = sc }
                        invalidate()
                    }
                }.start()
            } else invalidate()
        }

    init {
        setWillNotDraw(false)
    }

    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c)
        if (shown <= 0f || kind == 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val sw = resources.displayMetrics.density * 2.2f
        r.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2)
        p.strokeWidth = sw
        p.alpha = (255 * shown).toInt()
        p.shader = when (kind) {
            1 -> SweepGradient(w / 2, h / 2, intArrayOf(StoryColors.ALL_A, 0xFF5AD1FF.toInt(), StoryColors.ALL_B, StoryColors.ALL_A), null)
            2 -> SweepGradient(w / 2, h / 2, intArrayOf(StoryColors.SEL_A, 0xFFFFD58A.toInt(), StoryColors.SEL_B, StoryColors.SEL_A), null)
            else -> null
        }
        if (kind == 3) p.color = StoryColors.SEEN
        c.drawOval(r, p)
    }
}

/* ---------- adding a story ---------- */

object StoryFlow {
    const val VIDEO_MAX_MS = 180_000L

    /**
     * v35: a story starts in our own gallery (photos and videos together, the camera first), then the same editors
     * as posts (crop, adjust, draw, trim…), then who may see it.
     */
    fun add(a: V3Activity, ch: Channel) {
        if (!Once.ok("story_add_" + ch.id, 900)) return
        if (!Features.media) return a.note(Tx35.featureOff)
        PhotoSheet3(a, single = false, circle = false,
            onCamera = { camera(a, ch) },
            pickOne = { u, isVideo -> if (isVideo) videoFrom(a, ch, u) else photo(a, ch, u) },
            heading = Tx35.storyAdd,
        ).show()
    }

    private fun videoFrom(a: V3Activity, ch: Channel, u: Uri) {
        a.note(Tx6.videoOpening)
        val app = a.applicationContext
        Thread {
            val path = VideoPick.copy(app, u)
            val info = path?.let { VideoInfo.read(it) }
            a.runOnUiThread {
                if (a.isFinishing) return@runOnUiThread
                if (path == null || info == null) return@runOnUiThread a.errorNote(Tx6.videoBad)
                video(a, ch, path, info)
            }
        }.start()
    }

    private fun photo(a: V3Activity, ch: Channel, u: Uri) {
        val app = a.applicationContext
        Thread {
            val path = SafeImages.import(app, u)
            a.runOnUiThread {
                if (a.isFinishing) return@runOnUiThread
                if (path == null) return@runOnUiThread a.errorNote(Tx35.dmPhotoBad)
                MediaEditor.photo(a, Uri.fromFile(File(path))) { out ->
                    StoryPublish(a, ch, "photo", out, null, "").show()
                }
            }
        }.start()
    }

    private fun video(a: V3Activity, ch: Channel, path: String, info: VideoInfo) {
        // The editor without its own caption and send (the story's caption is written on the next step), ✓ goes on.
        MediaEditor.video(a, path, info, album = true) { edits, caption ->
            val end = if (edits.endMs > 0) edits.endMs else info.durMs
            if (end - edits.startMs > VIDEO_MAX_MS) {
                edits.endMs = edits.startMs + VIDEO_MAX_MS
                a.note(Tx35.storyTrimmed)
            }
            StoryPublish(a, ch, "video", path, edits, caption).show()
        }
    }

    private fun camera(a: V3Activity, ch: Channel) {
        V34CameraActivity.open(a) { kind, path, _ ->
            if (a.isFinishing) return@open
            if (kind == "photo") {
                MediaEditor.photo(a, Uri.fromFile(File(path))) { out ->
                    StoryPublish(a, ch, "photo", out, null, "").show()
                    if (out != path) File(path).delete()
                }
                return@open
            }
            Thread {
                val info = VideoInfo.read(path)
                a.runOnUiThread {
                    if (a.isFinishing) return@runOnUiThread
                    if (info == null) return@runOnUiThread a.errorNote(Tx6.videoBad)
                    video(a, ch, path, info)
                }
            }.start()
        }
    }

    fun errorText(e: String?): String = when (e) {
        "story_day_limit" -> Tx35.storyDayLimit
        "video_too_long" -> Tx35.storyTooLong
        else -> Cloud.message(e ?: "network")
    }
}

/** Last step: caption, who may see it, screenshots, then Publish. */
class StoryPublish(
    private val a: V3Activity,
    private val ch: Channel,
    private val kind: String,
    private val path: String,
    private val edits: VideoEdits?,
    caption: String,
) : MgSheet(a, 0.86f) {
    private var aud = "all"
    private var except = LinkedHashMap<String, String>()
    private var only = LinkedHashMap<String, String>()
    private var shots = true
    private val input = EditText(a)
    private lateinit var allRow: View
    private lateinit var selRow: View
    private lateinit var allSub: android.widget.TextView
    private lateinit var selSub: android.widget.TextView
    private lateinit var allCheck: View
    private lateinit var selCheck: View

    init {
        val sv = ScrollView(a).apply { isFillViewport = true }
        val col = a.column().apply { setPadding(a.dp(20), 0, a.dp(20), a.dp(20)) }
        col.addView(a.text(Tx35.storyWho, Ty.titleLarge, s.onSurface, 2), lp(MATCH, WRAP))

        // A small preview with the caption beside it.
        val top = a.row().apply { gravity = Gravity.TOP }
        val pv = ImageView(a).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(Color.BLACK, a.dpf(14f))
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        top.addView(pv, lp(a.dp(72), a.dp(110)))
        Thread {
            val b = try {
                if (kind == "photo") Images.load(path, a.dp(110))
                else android.media.MediaMetadataRetriever().let { r ->
                    try { r.setDataSource(path); r.getFrameAtTime((edits?.startMs ?: 0L) * 1000L) } finally { try { r.release() } catch (e: Throwable) {} }
                }
            } catch (e: Throwable) { null }
            a.runOnUiThread { if (b != null) pv.setImageBitmap(b) }
        }.start()
        input.apply {
            hint = Txt.addCaption
            style(Ty.bodyLarge, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            background = rounded(s.surfaceContainerHigh, a.dpf(18f))
            setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
            minHeight = a.dp(110)
            gravity = Gravity.TOP or Gravity.START
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(300))
            setText(caption.take(300))
        }
        FormatMenu.attach(a, s, input)
        PkSpanCtx.guard(input)
        val capBox = FrameLayout(a)
        capBox.addView(input, flp(MATCH, WRAP))
        val emo = a.iconButton(R.drawable.ic_mood, s.onSurfaceVariant, Tx6.emojiButton) { emojiSheet() }
        capBox.addView(emo, flp(a.dp(44), a.dp(44), Gravity.BOTTOM or Gravity.END))
        top.addView(capBox, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        col.addView(top, lp(MATCH, WRAP).apply { topMargin = a.dp(14) })

        // Who may see it: two fixed colours.
        val card = a.column().apply { background = rounded(s.surfaceContainerHigh, a.dpf(20f)) }
        allSub = a.text("", Ty.bodySmall, s.onSurfaceVariant, 2)
        allCheck = check()
        allRow = audRow(Icons35.MEGAPHONE, StoryColors.ALL_A, StoryColors.ALL_B, Tx35.storyAll, allSub, allCheck) { choose("all") }
        card.addView(allRow, lp(MATCH, WRAP))
        val exc = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(72), a.dp(2), a.dp(16), a.dp(12))
        }
        exc.addView(a.textButton(Tx35.storyExceptions, s) {
            MemberPick(a, ch, Tx35.storyExceptTitle, except) { picked -> except = picked; if (picked.isNotEmpty()) choose("except") else choose("all") }.show()
        })
        card.addView(exc, lp(MATCH, WRAP))
        card.addView(View(a).apply { setBackgroundColor(s.outlineVariant) }, lp(MATCH, 1).apply { marginStart = a.dp(72) })
        selSub = a.text("", Ty.bodySmall, s.onSurfaceVariant, 2)
        selCheck = check()
        selRow = audRow(Icons35.PEOPLE, StoryColors.SEL_A, StoryColors.SEL_B, Tx35.storySelected, selSub, selCheck) {
            MemberPick(a, ch, Tx35.storyOnlyTitle, only) { picked -> only = picked; if (picked.isNotEmpty()) choose("only") else choose("all") }.show()
        }
        card.addView(selRow, lp(MATCH, WRAP))
        col.addView(card, lp(MATCH, WRAP).apply { topMargin = a.dp(18) })

        // Screenshots.
        val shotRow = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(16), a.dp(12), a.dp(12), a.dp(12))
            background = rounded(s.surfaceContainerHigh, a.dpf(20f))
        }
        shotRow.addView(IconBox.svg(a, s, Icons35.SCREENSHOT, s.primary, 40, 22))
        val st = a.column()
        st.addView(a.text(Tx35.storyShots, Ty.bodyLarge, s.onSurface, 1))
        st.addView(a.text(Tx35.storyShotsSub, Ty.bodySmall, s.onSurfaceVariant, 2))
        shotRow.addView(st, lp(0, WRAP, 1f).apply { marginStart = a.dp(12); marginEnd = a.dp(8) })
        val sw = IosSwitch(a, s.dark)
        sw.setChecked(true, false)
        sw.onChange = { on -> shots = on }
        shotRow.addView(sw)
        shotRow.isClickable = true
        shotRow.setOnClickListener { sw.setChecked(!sw.checked, true); shots = sw.checked }
        col.addView(shotRow, lp(MATCH, WRAP).apply { topMargin = a.dp(12) })

        col.addView(a.filledButton(Tx35.storyPublish, s, 52) { publish() }, lp(MATCH, a.dp(52)).apply { topMargin = a.dp(18) })
        sv.addView(col)
        content.addView(sv, flp(MATCH, MATCH))
        choose("all")
    }

    private fun check(): View = FrameLayout(a).apply {
        background = oval(s.primary)
        addView(SvgIcon(a, Icons35.CHECK, s.onPrimary), flp(a.dp(16), a.dp(16), Gravity.CENTER))
    }

    private fun audRow(icon: String, c1: Int, c2: Int, title: String, sub: android.widget.TextView, mark: View, click: () -> Unit): View {
        val r = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { click() }
        }
        val circle = FrameLayout(a).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2)).apply { shape = GradientDrawable.OVAL }
            addView(SvgIcon(a, icon, Color.WHITE), flp(a.dp(24), a.dp(24), Gravity.CENTER))
        }
        r.addView(circle, lp(a.dp(44), a.dp(44)))
        val t = a.column()
        t.addView(a.text(title, Ty.bodyLarge, s.onSurface, 1))
        t.addView(sub)
        r.addView(t, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        r.addView(mark, lp(a.dp(26), a.dp(26)))
        return r
    }

    private fun names(m: Map<String, String>): String {
        val list = m.values.toList()
        return when {
            list.isEmpty() -> ""
            list.size <= 2 -> list.joinToString("، ")
            else -> String.format(Locale.US, Tx35.storyAndMore, list.take(2).joinToString("، "), list.size - 2)
        }
    }

    private fun choose(v: String) {
        aud = v
        allSub.text = if (except.isEmpty()) Tx35.storyAllSub else String.format(Locale.US, Tx35.storyExceptSub, names(except))
        selSub.text = if (only.isEmpty()) Tx35.storySelectedSub else names(only)
        val allOn = v == "all" || v == "except"
        allCheck.visibility = if (allOn) View.VISIBLE else View.INVISIBLE
        selCheck.visibility = if (v == "only") View.VISIBLE else View.INVISIBLE
    }

    private fun emojiSheet() {
        val sheet = MgSheet(a)
        val panel = EmojiPanel(a, s, onEmoji = { e ->
            val t = input.text
            val st = input.selectionStart.coerceAtLeast(0)
            val piece = if (PkStore.isId(e)) PkStore.fallback(e) else e
            if (t.length + piece.length <= 300) {
                t.insert(st, piece)
                if (PkStore.isId(e)) t.setSpan(PkSpan(e, piece), st, st + piece.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            sheet.close()
        }, onDelete = {})
        sheet.content.addView(panel, flp(MATCH, a.dp(320)).apply { setMargins(a.dp(12), 0, a.dp(12), a.dp(12)) })
        panel.post { panel.refresh() }
        sheet.show()
    }

    private fun publish() {
        if (!Once.ok("story_pub", 1500)) return
        if (aud == "only" && only.isEmpty()) return a.errorNote(Tx35.storyPickSomeone)
        val e = input.text
        val raw = e.toString()
        val text = raw.trim()
        val ents = if (text.isEmpty()) "" else Ents.fromEditable(e, raw.indexOf(text).coerceAtLeast(0), text.length)
        val body = JSONObject().put("channel", ch.id).put("text", text).put("aud", aud).put("shots", shots)
        if (ents.startsWith("[")) body.put("ents", JSONArray(ents))
        val uids = when (aud) { "except" -> except.keys; "only" -> only.keys; else -> emptySet() }
        if (uids.isNotEmpty()) body.put("uids", JSONArray(uids.toList()))
        close()
        val app = a.applicationContext
        if (kind == "photo") {
            a.note(Tx35.storySending)
            val thumb = Thumbs6.make(path)
            Transfer.upload(app, File(path), "photo", "story.jpg", "image/jpeg") { up ->
                if (!up.ok) return@upload a.errorNote(StoryFlow.errorText(up.error))
                body.put("media", JSONObject().put("id", up.id).put("thumb", thumb))
                Api.call(app, "POST", "/v1/stories/add", body) { r -> done(r) }
            }
        } else {
            val key = "x:st:" + ch.id + ":" + System.currentTimeMillis()
            MediaTargets.register(app, key, "/v1/stories/add", body) { r -> done(r) }
            VideoQueue.add(a, VideoJob("v" + System.currentTimeMillis(), ch.id, path, "", edits ?: VideoEdits(0L, 0L), album = key))
            a.note(Tx35.storyVideoSending)
        }
    }

    private fun done(r: ApiResult) {
        if (!r.ok) return a.errorNote(StoryFlow.errorText(r.error))
        val exp = r.data?.optJSONObject("story")?.optLong("exp") ?: (System.currentTimeMillis() + 86_400_000L)
        ChExtra.put(a, ch.id, "story", exp)
        Stories.drop(ch.id)
        StoryNotes.posted(ch.id)
        if (!a.isFinishing) a.note(Tx35.storyPosted)
    }
}

/** The channel screen listens for "a story was just posted" to show its ring at once. */
object StoryNotes {
    private val hear = ArrayList<java.lang.ref.WeakReference<(Long) -> Unit>>()
    fun listen(f: (Long) -> Unit) {
        hear.removeAll { it.get() == null }
        if (hear.any { it.get() === f }) return
        hear.add(java.lang.ref.WeakReference(f))
    }
    fun posted(id: Long) = hear.toList().forEach { it.get()?.invoke(id) }
}

/** Choosing members of the channel (exceptions, or the chosen few). */
class MemberPick(
    private val a: V3Activity,
    private val ch: Channel,
    title: String,
    start: Map<String, String>,
    private val done: (LinkedHashMap<String, String>) -> Unit,
) : MgSheet(a, 0.9f) {
    private val picked = LinkedHashMap(start)
    private val list = a.column()
    private val status = a.text("", Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER; setPadding(a.dp(24), a.dp(32), a.dp(24), a.dp(32)) }
    private val rows = ArrayList<Pair<JSONObject, View>>()
    private var next = 0L
    private var loading = false
    private val doneBtn: android.widget.TextView
    private val me = Session.key(a)
    private var query = ""

    init {
        val col = a.column()
        val head = a.row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(20), 0, a.dp(12), a.dp(8)) }
        head.addView(a.text(title, Ty.titleLarge, s.onSurface, 2), lp(0, WRAP, 1f))
        doneBtn = a.filledButton(Tx35.storyDone, s, 40) { close(); done(picked) }
        head.addView(doneBtn, lp(WRAP, a.dp(40)))
        col.addView(head, lp(MATCH, WRAP))
        val search = EditText(a).apply {
            hint = Txt.search
            style(Ty.bodyLarge, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            background = rounded(s.surfaceContainerHigh, a.dpf(22f))
            setPadding(a.dp(18), a.dp(10), a.dp(18), a.dp(10))
            isSingleLine = true
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, x: Int, y: Int, z: Int) {}
                override fun onTextChanged(t: CharSequence?, x: Int, y: Int, z: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) { query = e?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty(); filter() }
            })
        }
        col.addView(search, lp(MATCH, a.dp(44)).apply { setMargins(a.dp(16), 0, a.dp(16), a.dp(8)) })
        val sv = ScrollView(a)
        val inner = a.column()
        inner.addView(list, lp(MATCH, WRAP))
        inner.addView(status, lp(MATCH, WRAP))
        sv.addView(inner)
        sv.viewTreeObserver.addOnScrollChangedListener {
            if (!loading && next > 0 && sv.scrollY + sv.height > inner.height - a.dp(300)) load()
        }
        col.addView(sv, lp(MATCH, 0, 1f))
        content.addView(col, flp(MATCH, MATCH))
        count()
        load()
    }

    private fun count() {
        doneBtn.text = if (picked.isEmpty()) Tx35.storyDone else Tx35.storyDone + " (" + picked.size + ")"
    }

    private fun filter() {
        rows.forEach { (o, v) -> v.visibility = if (query.isEmpty() || o.optString("name").lowercase(Locale.ROOT).contains(query)) View.VISIBLE else View.GONE }
    }

    private fun load() {
        loading = true
        status.text = Tx35.storyLoading
        status.visibility = View.VISIBLE
        val body = JSONObject().put("channel", ch.id)
        if (next > 0) body.put("after", next)
        Api.call(a, "POST", "/v1/channels/members", body) { r ->
            loading = false
            val arr = r.data?.optJSONArray("members")
            if (!r.ok || arr == null) {
                status.text = Cloud.message(r.error ?: "network")
                return@call
            }
            next = r.data.optLong("next", 0L)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val uid = o.optString("uid")
                if (uid == me || o.optBoolean("owner")) continue
                val v = row(o)
                rows.add(o to v)
                list.addView(v, lp(MATCH, WRAP))
            }
            status.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
            if (rows.isEmpty()) status.text = Tx6.membersEmpty
            filter()
        }
    }

    private fun row(o: JSONObject): View {
        val uid = o.optString("uid")
        val name = o.optString("name").ifEmpty { Tx6.membersNoName }
        val r = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(8))
            background = rippleRect(s.onSurface)
            isClickable = true
        }
        val av = AvatarView(a, name, 44)
        RoomPics.into(a, o.optString("photo"), av)
        r.addView(av, lp(a.dp(44), a.dp(44)))
        r.addView(a.text(name, Ty.bodyLarge, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        val box = FrameLayout(a)
        fun paint() {
            val on = picked.containsKey(uid)
            box.background = if (on) oval(s.primary) else stroke(a.dpf(12f), a.dp(2), s.outline)
            box.removeAllViews()
            if (on) box.addView(SvgIcon(a, Icons35.CHECK, s.onPrimary), flp(a.dp(16), a.dp(16), Gravity.CENTER))
        }
        paint()
        r.addView(box, lp(a.dp(24), a.dp(24)))
        r.setOnClickListener {
            if (picked.containsKey(uid)) picked.remove(uid) else picked[uid] = name
            paint()
            box.scaleX = 0.8f; box.scaleY = 0.8f
            box.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            count()
        }
        return r
    }
}

/* ---------- watching ---------- */

class V35StoryActivity : V3Activity() {
    private lateinit var ch: Channel
    private var list = JSONArray()
    private var index = 0
    private val main = Handler(Looper.getMainLooper())
    private lateinit var stage: FrameLayout
    private lateinit var bars: LinearLayout
    private lateinit var timeView: android.widget.TextView
    private lateinit var caption: android.widget.TextView
    private lateinit var views: android.widget.TextView
    private var player: androidx.media3.exoplayer.ExoPlayer? = null
    private var started = 0L
    private var lengthMs = 6000L
    private var elapsedBefore = 0L
    private var paused = true
    private var mediaReady = false
    private var staff = false
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var held = false
    private var dragging = false
    // v36: the row at the top opens a chain of channels; the viewer goes on to the next channel by itself.
    private var chain = LongArray(0)
    private var chainPos = 0
    private lateinit var headAvatarBox: FrameLayout
    private lateinit var headName: android.widget.TextView
    private lateinit var moreBtn: View
    private lateinit var bottomBar: LinearLayout

    private val tick = object : Runnable {
        override fun run() {
            if (isFinishing) return
            val p = progress()
            setBar(index, p)
            if (p >= 1f) return next()
            main.postDelayed(this, 16)
        }
    }
    private val holdRun = Runnable { held = true; pause() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        chain = intent.getLongArrayExtra("chain") ?: LongArray(0)
        chainPos = intent.getIntExtra("pos", 0)
        ch = Demo.find(intent.getLongExtra("id", 0L)) ?: return finish()
        list = Stories.cached(ch.id) ?: JSONArray()
        if (list.length() == 0) return finish()
        staff = ch.can("post")
        // Starts at the first one not seen yet.
        index = firstUnseen()
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        stage = FrameLayout(this)
        root.addView(stage, flp(MATCH, MATCH))
        // Shades top and bottom so the white text always reads.
        root.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x99000000.toInt(), 0)) }, flp(MATCH, dp(150), Gravity.TOP))
        root.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xAA000000.toInt(), 0)) }, flp(MATCH, dp(220), Gravity.BOTTOM))
        val top = column().apply { setPadding(dp(10), dp(8), dp(6), 0) }
        bars = row()
        for (i in 0 until list.length()) bars.addView(Seg(this), lp(0, dp(3), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        top.addView(bars, lp(MATCH, WRAP))
        val head = row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, 0) }
        // The channel's picture and name open its page (its official profile).
        val who = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            background = rippleRound(Color.WHITE, dpf(20f))
            setOnClickListener { open(V3ChannelInfoActivity::class.java, ch.id) }
        }
        headAvatarBox = FrameLayout(this)
        who.addView(headAvatarBox, lp(dp(38), dp(38)))
        val tt = column()
        headName = text(ch.title, Ty.titleSmall, Color.WHITE, 1)
        tt.addView(headName)
        timeView = text("", Ty.labelSmall, 0xCCFFFFFF.toInt(), 1)
        tt.addView(timeView)
        who.addView(tt, lp(WRAP, WRAP).apply { marginStart = dp(10); marginEnd = dp(8) })
        head.addView(who, lp(0, WRAP, 1f))
        moreBtn = iconButton(R.drawable.ic_more_vert, Color.WHITE, Txt.more) { staffMenu(moreBtn) }
        head.addView(moreBtn)
        head.addView(iconButton(R.drawable.ic_close, Color.WHITE, Txt.close) { finish() })
        top.addView(head, lp(MATCH, WRAP))
        root.addView(top, flp(MATCH, WRAP, Gravity.TOP))
        // v36: at the bottom: the eye and how many watched (everyone); the staff tap it to see who.
        views = text("", Ty.labelLarge, Color.WHITE, 1)
        bottomBar = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            isClickable = true
            background = rippleRound(Color.WHITE, dpf(20f))
            setOnClickListener { if (staff) viewersSheet() }
        }
        bottomBar.addView(SvgIcon(this, Icons35.EYE, Color.WHITE), lp(dp(20), dp(20)))
        bottomBar.addView(views, lp(WRAP, WRAP).apply { marginStart = dp(8) })
        caption = text("", Ty.bodyLarge, Color.WHITE).apply {
            setPadding(dp(18), dp(12), dp(18), dp(28))
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            maxLines = 8
            setShadowLayer(dpf(3f), 0f, dpf(1f), 0x88000000.toInt())
            movementMethod = android.text.method.LinkMovementMethod.getInstance()
        }
        PkSpanCtx.host(caption)
        val foot = column()
        foot.addView(caption, lp(MATCH, WRAP))
        foot.addView(bottomBar, lp(WRAP, WRAP).apply { marginStart = dp(8); bottomMargin = dp(4) })
        root.addView(foot, flp(MATCH, WRAP, Gravity.BOTTOM))
        setContentView(root)
        systemBars(darkScheme(), Color.BLACK, Color.BLACK)
        root.setOnApplyWindowInsetsListener { _, ins ->
            @Suppress("DEPRECATION")
            top.setPadding(dp(10), ins.systemWindowInsetTop + dp(8), dp(6), 0)
            @Suppress("DEPRECATION")
            foot.setPadding(0, 0, 0, ins.systemWindowInsetBottom + dp(10))
            ins
        }
        caption.setPadding(dp(18), dp(12), dp(18), dp(8))
        stage.setOnTouchListener { _, e -> touch(e); true }
        channelChanged()
        show(index)
    }

    private fun firstUnseen(): Int = (0 until list.length()).firstOrNull { !Stories.seen(this, list.optJSONObject(it)?.optString("id").orEmpty()) } ?: 0

    /** The head (picture, name), the bars and the ⋮ follow the channel now shown. */
    private fun channelChanged() {
        staff = ch.can("post")
        headAvatarBox.removeAllViews()
        headAvatarBox.addView(AvatarView(this, ch.title, 38, ch.photoPath), flp(dp(38), dp(38)))
        headName.text = ch.title
        moreBtn.visibility = if (staff) View.VISIBLE else View.GONE
        bars.removeAllViews()
        for (k in 0 until list.length()) bars.addView(Seg(this), lp(0, dp(3), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
    }

    /** Next / previous channel of the row; false when there is none. */
    private fun switchChannel(step: Int): Boolean {
        var p = chainPos + step
        while (p in chain.indices) {
            val c = Demo.find(chain[p])
            val arr = c?.let { Stories.cached(it.id) }
            if (c != null && arr != null && arr.length() > 0) {
                ch = c
                list = arr
                chainPos = p
                channelChanged()
                show(if (step > 0) firstUnseen() else list.length() - 1)
                return true
            }
            p += step
        }
        return false
    }

    private fun viewsLine(o: JSONObject) {
        val n = o.optInt("views")
        views.text = if (n == 0) Tx35.storyNoViews else String.format(Locale.US, Tx35.storyViews, n)
    }

    /** Who watched this story (the staff): picture, name, ID and when; a tap opens their profile. */
    private fun viewersSheet() {
        val o = story() ?: return
        pause()
        val sheet = MgSheet(this, 0.72f)
        sheet.onClosed = { resume() }
        val col = column()
        col.addView(text(Tx35.storyViewers, Ty.titleLarge, s.onSurface, 1).apply { setPadding(dp(24), dp(4), dp(24), dp(10)) })
        val listBox = column()
        val sc = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        sc.addView(listBox)
        col.addView(sc, lp(MATCH, 0, 1f))
        listBox.addView(LoadingIndicator(this, s.primary), lp(dp(40), dp(40)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(24) })
        sheet.content.addView(col, flp(MATCH, MATCH))
        sheet.show()
        Api.call(this, "POST", "/v1/stories/viewers", JSONObject().put("id", o.optString("id"))) { r ->
            if (isFinishing) return@call
            listBox.removeAllViews()
            val arr = r.data?.optJSONArray("viewers")
            if (!r.ok || arr == null) {
                listBox.addView(text(Cloud.message(r.error ?: "network"), Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(24)) }, lp(MATCH, WRAP))
                return@call
            }
            if (arr.length() == 0) {
                val e = column().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(32), dp(36), dp(32), dp(36)) }
                e.addView(IconBox.svg(this, s, Icons35.EYE, s.primary, 76, 38))
                e.addView(text(Tx35.storyNoViewsTitle, Ty.titleMedium, s.onSurface).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = dp(16) })
                e.addView(text(Tx35.storyNoViewsBody, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = dp(6) })
                listBox.addView(e, lp(MATCH, WRAP))
                return@call
            }
            for (i in 0 until arr.length()) {
                val v = arr.optJSONObject(i) ?: continue
                val uid = v.optString("uid")
                val name = v.optString("name").ifEmpty { "Passkal" }
                val photo = v.optString("photo")
                val pid = v.optString("pid")
                val row = row().apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(8), dp(20), dp(8))
                    background = rippleRect(s.onSurface)
                    isClickable = true
                    setOnClickListener { UserCardSheet(this@V35StoryActivity, ch, uid, name, photo, pid, uid == Session.key(this@V35StoryActivity)).show() }
                }
                val av = AvatarView(this, name, 44, null)
                if (photo.isNotEmpty()) RoomPics.into(this, photo, av)
                row.addView(av, lp(dp(44), dp(44)))
                val t = column()
                t.addView(text(name, Ty.titleSmall, s.onSurface, 1))
                val sub = (if (pid.isNotEmpty()) "ID $pid · " else "") + Time3.message(this, v.optLong("at") / 1000)
                t.addView(text(sub, Ty.labelMedium, s.onSurfaceVariant, 1))
                row.addView(t, lp(0, WRAP, 1f).apply { marginStart = dp(14) })
                listBox.addView(row, lp(MATCH, WRAP))
            }
        }
    }

    private fun progress(): Float {
        val now = if (paused) elapsedBefore else elapsedBefore + (System.currentTimeMillis() - started)
        player?.let { p -> if (p.duration > 0) return (p.currentPosition.toFloat() / p.duration).coerceIn(0f, 1f) }
        return (now.toFloat() / lengthMs).coerceIn(0f, 1f)
    }

    private fun setBar(i: Int, f: Float) {
        (bars.getChildAt(i) as? Seg)?.set(f)
    }

    private fun story(): JSONObject? = list.optJSONObject(index)

    private fun show(i: Int) {
        main.removeCallbacks(tick)
        releasePlayer()
        stage.removeAllViews()
        index = i
        for (k in 0 until list.length()) setBar(k, if (k < i) 1f else 0f)
        val o = story() ?: return finish()
        val sid = o.optString("id")
        // Screenshots: the staff choose per story (their own team may always take them).
        Secure6.set(this, !o.optBoolean("shots", true) && !staff || !ch.isPublic)
        timeView.text = Time3.message(this, o.optLong("at") / 1000)
        viewsLine(o)
        val text = o.optString("text")
        val ents = o.optJSONArray("ents")?.toString().orEmpty()
        caption.text = if (ents.length > 2) Ents.render(s, text, ents) { url -> LinkGuard.open(this, s, url) } else text
        caption.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        if (!Stories.seen(this, sid)) {
            Stories.markSeen(this, sid)
            Api.call(this, "POST", "/v1/stories/view", JSONObject().put("id", sid)) { }
        }
        mediaReady = false
        paused = true
        elapsedBefore = 0L
        val m = CloudMedia.from(o.optJSONObject("media") ?: JSONObject()) ?: return next()
        val thumb = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        Thumbs6.decode(m.thumb)?.let { thumb.setImageBitmap(it) }
        stage.addView(thumb, flp(MATCH, MATCH))
        val loader = LoadingIndicator(this, Color.WHITE)
        stage.addView(loader, flp(dp(44), dp(44), Gravity.CENTER))
        if (m.isPhoto) {
            lengthMs = 6000L
            val target = MediaFiles.target(this, m.id, "photo", "")
            val shown = { f: File ->
                // v38: the picture is read off the main thread (opening a story again is instant and smooth).
                val w = resources.displayMetrics.widthPixels
                Thread {
                    val b = Images.load(f.absolutePath, w)
                    runOnUiThread {
                        if (isFinishing || story() !== o) return@runOnUiThread
                        b?.let { thumb.setImageBitmap(it) }
                        stage.removeView(loader)
                        ready()
                    }
                }.start()
            }
            if (target.exists() && target.length() > 0) shown(target)
            else Transfer.download(this, m.id, target, m.size, {}) { ok ->
                if (isFinishing || story() !== o) return@download
                if (ok) shown(target) else { stage.removeView(loader); errorNote(Tx6.downloadFailed) }
            }
        } else {
            lengthMs = (m.dur.coerceAtLeast(1) * 1000L).coerceAtMost(StoryFlow.VIDEO_MAX_MS)
            val box = AspectBox(this)
            if (m.w > 0 && m.h > 0) box.ratio = m.w.toFloat() / m.h
            val tv = TextureView(this)
            box.addView(tv, flp(MATCH, MATCH))
            stage.addView(box, 1, flp(MATCH, MATCH, Gravity.CENTER))
            val p = androidx.media3.exoplayer.ExoPlayer.Builder(this).build()
            player = p
            p.setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(), true)
            p.setHandleAudioBecomingNoisy(true)
            p.setVideoTextureView(tv)
            p.addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == androidx.media3.common.Player.STATE_READY && !mediaReady) {
                        stage.removeView(loader)
                        thumb.animate().alpha(0f).setDuration(180).start()
                        ready()
                    }
                    if (state == androidx.media3.common.Player.STATE_ENDED) next()
                }

                override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) {
                    if (v.width > 0 && v.height > 0) box.ratio = v.width * v.pixelWidthHeightRatio / v.height
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    Watch.warn("story_play", error.errorCodeName)
                    errorNote(Tx6.videoPlayError)
                }
            })
            val local = VideoGet.ready(this, m)
            if (local != null) {
                p.setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(local)))
                p.prepare()
                p.playWhenReady = true
            } else VideoUrls.get(this, m.id) { u ->
                // v38: kept on the phone while it plays, so the next time it opens from the file at once.
                if (u != null && m.size in 1..(40L * 1024 * 1024)) VideoGet.start(applicationContext, m)
                if (isFinishing || player !== p) return@get
                if (u == null) { stage.removeView(loader); return@get errorNote(Tx6.downloadFailed) }
                p.setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.parse(u)))
                p.prepare()
                p.playWhenReady = true
            }
        }
    }

    private fun ready() {
        mediaReady = true
        resume()
        prefetch(index + 1)
    }

    /** v38: the next story comes down while this one shows. */
    private fun prefetch(i: Int) {
        val o = if (i in 0 until list.length()) list.optJSONObject(i) else null
        val m = CloudMedia.from(o?.optJSONObject("media") ?: return) ?: return
        val app = applicationContext
        if (m.isPhoto) {
            val target = MediaFiles.target(app, m.id, "photo", "")
            if (!target.exists() || target.length() == 0L) Transfer.download(app, m.id, target, m.size, {}) { }
        } else if (m.size in 1..(40L * 1024 * 1024) && VideoGet.ready(app, m) == null) VideoGet.start(app, m)
    }

    private fun pause() {
        if (paused) return
        elapsedBefore += System.currentTimeMillis() - started
        paused = true
        player?.playWhenReady = false
        main.removeCallbacks(tick)
    }

    private fun resume() {
        if (!mediaReady || !paused) return
        started = System.currentTimeMillis()
        paused = false
        player?.playWhenReady = true
        main.removeCallbacks(tick)
        main.post(tick)
    }

    private fun next() {
        if (index + 1 < list.length()) show(index + 1) else if (!switchChannel(1)) finish()
    }

    private fun prev() {
        if (index > 0) show(index - 1) else if (!switchChannel(-1)) show(0)
    }

    private fun touch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; downAt = System.currentTimeMillis(); held = false; dragging = false
                main.postDelayed(holdRun, 220)
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.y - downY
                if (!dragging && dy > ViewConfiguration.get(this).scaledTouchSlop * 2 && abs(dy) > abs(e.x - downX)) {
                    dragging = true
                    main.removeCallbacks(holdRun)
                    pause()
                }
                if (dragging) {
                    stage.translationY = dy.coerceAtLeast(0f)
                    stage.alpha = 1f - (dy / stage.height).coerceIn(0f, 0.6f)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                main.removeCallbacks(holdRun)
                if (dragging) {
                    if (stage.translationY > dp(120)) finish()
                    else { stage.animate().translationY(0f).alpha(1f).setDuration(160).start(); resume() }
                    return
                }
                if (held) { held = false; resume(); return }
                if (e.actionMasked == MotionEvent.ACTION_CANCEL) return
                val leftSide = e.x < stage.width / 3f
                val back = if (rtl3) !leftSide && e.x > stage.width * 2f / 3f else leftSide
                if (back) prev() else next()
            }
        }
    }

    private fun staffMenu(anchor: View) {
        pause()
        val o = story() ?: return
        val acts = ArrayList<SheetAction>()
        val aud = when (o.optString("aud")) { "only" -> Tx35.storyAudOnly; "except" -> Tx35.storyAudExcept; else -> Tx35.storyAudAll }
        acts.add(SheetAction(Tx35.storyWho + " · " + aud, R.drawable.ic_visibility) { resume() })
        acts.add(SheetAction(Tx35.storyViewers, R.drawable.ic_person) { viewersSheet() })
        val m = CloudMedia.from(o.optJSONObject("media") ?: JSONObject())
        if (m != null && m.isPhoto) acts.add(SheetAction(Tx35.storySave, R.drawable.ic_download) {
            val f = MediaFiles.target(this, m.id, "photo", "")
            if (f.exists() && PasskalFolder.saveNow(this, f, false)) note(Tx35.storySaved) else errorNote(Tx6.downloadFailed)
            resume()
        })
        TopMenu.show(this, s, anchor, acts + listOf(
            SheetAction(Tx35.storyDelete, R.drawable.ic_delete, danger = true) {
                Confirm35.show(this, s, Tx35.storyDelete, Tx35.storyDeleteBody, Txt.delete, Txt.cancel, onNo = { resume() }) {
                    val sid = o.optString("id")
                    val keep = JSONArray()
                    for (k in 0 until list.length()) list.optJSONObject(k)?.let { if (it.optString("id") != sid) keep.put(it) }
                    list = keep
                    Stories.drop(ch.id)
                    Api.call(this, "POST", "/v1/stories/delete", JSONObject().put("id", sid)) { r -> if (!r.ok) errorNote(Cloud.message(r.error ?: "network")) }
                    if (list.length() == 0) { ChExtra.put(this, ch.id, "story", 0L); StoryNotes.posted(ch.id); return@show finish() }
                    bars.removeAllViews()
                    for (k in 0 until list.length()) bars.addView(Seg(this), lp(0, dp(3), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
                    StoryNotes.posted(ch.id)
                    show(index.coerceAtMost(list.length() - 1))
                }
            },
        ))
    }

    override fun onPause() {
        super.onPause()
        pause()
    }

    override fun onResume() {
        super.onResume()
        resume()
    }

    private fun releasePlayer() {
        player?.let { try { it.release() } catch (e: Throwable) {} }
        player = null
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        releasePlayer()
        super.onDestroy()
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    /** One bar at the top per story. */
    private class Seg(ctx: Context) : View(ctx) {
        private var f = 0f
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF }
        private val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val r = RectF()
        fun set(v: Float) { if (v != f) { f = v; invalidate() } }
        override fun onDraw(c: Canvas) {
            val h = height.toFloat()
            r.set(0f, 0f, width.toFloat(), h)
            c.drawRoundRect(r, h / 2, h / 2, bg)
            if (f > 0f) {
                val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
                if (rtl) r.set(width * (1f - f), 0f, width.toFloat(), h) else r.set(0f, 0f, width * f, h)
                c.drawRoundRect(r, h / 2, h / 2, fg)
            }
        }
    }

    companion object {
        /** v36: from the row at the top: these channels' stories one after another, starting at [pos]. */
        fun openChain(a: V3Activity, ids: List<Long>, pos: Int) {
            val id = ids.getOrNull(pos) ?: return
            if (!Once.ok("story_open_$id", 900)) return
            val go = {
                a.startActivity(Intent(a, V35StoryActivity::class.java).putExtra("id", id).putExtra("chain", ids.toLongArray()).putExtra("pos", pos))
                a.overridePendingTransition(android.R.anim.fade_in, 0)
            }
            if ((Stories.cached(id)?.length() ?: 0) > 0) go()
            else Stories.load(a, id) { arr -> if (!a.isFinishing && arr.length() > 0) go() else if (!a.isFinishing) a.note(Tx35.storyNone) }
        }

        fun open(a: V3Activity, ch: Channel) {
            if (!Once.ok("story_open_" + ch.id, 900)) return
            Stories.load(a, ch.id) { arr ->
                if (a.isFinishing) return@load
                if (arr.length() == 0) return@load a.note(Tx35.storyNone)
                a.startActivity(Intent(a, V35StoryActivity::class.java).putExtra("id", ch.id))
                a.overridePendingTransition(android.R.anim.fade_in, 0)
            }
        }
    }
}
