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
import android.graphics.drawable.ColorDrawable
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
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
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
import kotlin.math.max
import kotlin.math.min

/** Story colours: fixed, the same in every theme. */
object StoryColors {
    const val ALL_A = 0xFF2AABEE.toInt()
    const val ALL_B = 0xFF1E88E5.toInt()
    const val SEL_A = 0xFFFFC46B.toInt()
    const val SEL_B = 0xFFFFA94D.toInt()
    const val SEEN = 0xFF9AA0A6.toInt()
}

/** The stories a channel has now (as this person may see them), kept for a minute. */
object ViewersCache {
    val map = HashMap<String, JSONObject>()
    fun prefetch(ctx: Context, sid: String) {
        if (sid.isEmpty() || map.containsKey(sid)) return
        Api.call(ctx, "POST", "/v1/stories/viewers", JSONObject().put("id", sid)) { r -> if (r.ok && r.data != null) map[sid] = r.data }
    }
}

object Stories {
    private val cache = HashMap<Long, Pair<Long, JSONArray>>()
    private const val P = "passkal_v35_storyseen"

    private const val DISK = "passkal_v57_stories"
    @Volatile private var diskCtx: Context? = null

    /** v57: the lists live on the phone too, so after closing the app a story opens at once (no loading). */
    fun attach(ctx: Context) {
        if (diskCtx != null) return
        diskCtx = ctx.applicationContext
        try {
            val sp = ctx.applicationContext.getSharedPreferences(DISK, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            for ((k, v) in sp.all) {
                val id = k.toLongOrNull() ?: continue
                val str = v as? String ?: continue
                val cut = str.indexOf('|')
                if (cut < 0) continue
                val at = str.substring(0, cut).toLongOrNull() ?: continue
                if (now - at > 86_400_000L) continue
                if (!cache.containsKey(id)) cache[id] = at to JSONArray(str.substring(cut + 1))
            }
        } catch (e: Throwable) {}
    }

    private fun persist(id: Long, arr: JSONArray) {
        val c = diskCtx ?: return
        try { c.getSharedPreferences(DISK, Context.MODE_PRIVATE).edit().putString(id.toString(), System.currentTimeMillis().toString() + "|" + arr.toString()).apply() } catch (e: Throwable) {}
    }

    fun cached(id: Long): JSONArray? = cache[id]?.second

    fun drop(id: Long) {
        cache.remove(id)
    }

    /** v46: another account signed in: what the last one could see goes. */
    fun clearAll() {
        cache.clear()
        diskCtx?.getSharedPreferences(DISK, Context.MODE_PRIVATE)?.edit()?.clear()?.apply()
    }

    /** v36: stories fetched for the row at the top (many channels in one request). */
    fun put(id: Long, arr: JSONArray) {
        cache[id] = System.currentTimeMillis() to arr
        persist(id, arr)
    }

    fun load(ctx: Context, id: Long, force: Boolean = false, done: (JSONArray) -> Unit) {
        attach(ctx)
        val now = System.currentTimeMillis()
        if (!force && ChExtra.story(ctx, id) <= now) return done(JSONArray())
        // v38: what the phone already has opens at once; an older list is refreshed quietly behind it.
        if (!force) cache[id]?.let {
            done(it.second)
            if (now - it.first >= 60_000L) Api.call(ctx, "POST", "/v1/stories/list", JSONObject().put("channel", id)) { r ->
                r.data?.optJSONArray("stories")?.let { arr -> if (r.ok) put(id, arr) }
            }
            return
        }
        Api.call(ctx, "POST", "/v1/stories/list", JSONObject().put("channel", id)) { r ->
            val arr = r.data?.optJSONArray("stories")
            if (r.ok && arr != null) {
                put(id, arr)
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

/**
 * The ring around a channel's picture while it has a story. v45: unseen stories get the story colours (blue, or
 * light orange for chosen members), seen ones a thin grey line; the picture shrinks to leave a small gap inside
 * the ring. While a story of one of [watch]'s channels is going up the ring turns (and fills with the progress),
 * and it shows red when that failed.
 */
class StoryRing(ctx: Context) : FrameLayout(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val r = RectF()
    private var shown = 0f
    private var shownAnim: ValueAnimator? = null
    private var mix = 1f
    private var before = 0
    private var shaderAll: Shader? = null
    private var shaderSel: Shader? = null
    private var shaderW = 0
    private var shaderH = 0
    private var up: StoryUploads.Item? = null
    private val spinFrom = android.os.SystemClock.uptimeMillis()

    /** v45: the channels whose story upload this ring shows. */
    var watch: LongArray = LongArray(0)
        set(v) {
            field = v
            readUpload()
        }

    private val heard: (Long) -> Unit = { id -> if (watch.contains(id)) readUpload() }

    /** v45: false where the ring is rebuilt often (the row at the top): it shows its state at once. */
    var smooth = true

    var kind = 0
        set(v) {
            if (v == field) return
            val was = field
            field = v
            if (was != 0 && v != 0 && smooth) {
                // From new to seen (or back): the colours cross-fade.
                before = was
                ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 320
                    addUpdateListener { a -> mix = a.animatedValue as Float; invalidate() }
                }.start()
            }
            retarget()
        }

    init {
        setWillNotDraw(false)
    }

    private fun visibleNow(): Boolean = kind != 0 || up != null

    private fun retarget() {
        val target = if (visibleNow()) 1f else 0f
        if (shown == target && shownAnim == null) {
            invalidate()
            return
        }
        shownAnim?.cancel()
        if (!smooth) {
            shownAnim = null
            shown = target
            applyScale()
            invalidate()
            return
        }
        shownAnim = ValueAnimator.ofFloat(shown, target).apply {
            duration = 260
            addUpdateListener { a ->
                shown = a.animatedValue as Float
                applyScale()
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (shownAnim === animation) shownAnim = null
                }
            })
        }
        shownAnim?.start()
    }

    private fun readUpload() {
        val now = if (watch.isEmpty()) null else StoryUploads.anyOf(watch)
        val changed = (now == null) != (up == null)
        up = now
        if (changed) retarget() else invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        StoryUploads.listen(heard)
        readUpload()
    }

    private fun ringWidth(): Float {
        val d = resources.displayMetrics.density
        return if (min(width, height) >= 52f * d) 2.4f * d else 2f * d
    }

    private fun gap(): Float {
        val d = resources.displayMetrics.density
        return if (min(width, height) >= 52f * d) 2.6f * d else 1.8f * d
    }

    /** The picture inside shrinks with [shown] so a gap stays between it and the ring. */
    private fun applyScale() {
        val child = if (childCount > 0) getChildAt(0) else return
        val cw = child.width.toFloat()
        if (cw <= 0f) return
        val inner = min(width, height) - 2f * (ringWidth() + gap())
        val target = (inner / cw).coerceIn(0.5f, 1f)
        val sc = 1f - (1f - target) * shown
        for (i in 0 until childCount) getChildAt(i).apply { scaleX = sc; scaleY = sc }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        applyScale()
    }

    private fun shaders(w: Int, h: Int) {
        if (w == shaderW && h == shaderH && shaderAll != null) return
        shaderW = w
        shaderH = h
        val cx = w / 2f
        val cy = h / 2f
        shaderAll = SweepGradient(cx, cy, intArrayOf(StoryColors.ALL_A, 0xFF5AD1FF.toInt(), StoryColors.ALL_B, StoryColors.ALL_A), null)
        shaderSel = SweepGradient(cx, cy, intArrayOf(StoryColors.SEL_A, 0xFFFFD58A.toInt(), StoryColors.SEL_B, StoryColors.SEL_A), null)
    }

    private fun ring(c: Canvas, k: Int, a: Float, cx: Float, cy: Float, rad: Float, sw: Float) {
        if (a <= 0f || k == 0) return
        when (k) {
            1, 2 -> {
                p.shader = if (k == 1) shaderAll else shaderSel
                p.strokeWidth = sw
                p.color = Color.WHITE
                p.alpha = (255 * a).toInt()
            }
            else -> {
                p.shader = null
                p.strokeWidth = max(1f, sw * 0.55f)
                p.color = StoryColors.SEEN
                p.alpha = (190 * a).toInt()
            }
        }
        c.drawCircle(cx, cy, rad, p)
    }

    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c)
        if (shown <= 0f) return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        shaders(w, h)
        val sw = ringWidth()
        val cx = w / 2f
        val cy = h / 2f
        val rad = min(w, h) / 2f - sw / 2f
        val u = up
        if (u != null) {
            if (u.failed != null) {
                p.shader = null
                p.strokeWidth = sw
                p.color = 0xFFE5484D.toInt()
                p.alpha = (255 * shown).toInt()
                c.drawCircle(cx, cy, rad, p)
                return
            }
            // A faint track, then the part already sent (or a turning arc while the size isn't known).
            p.shader = null
            p.strokeWidth = sw
            p.color = StoryColors.SEEN
            p.alpha = (80 * shown).toInt()
            c.drawCircle(cx, cy, rad, p)
            r.set(cx - rad, cy - rad, cx + rad, cy + rad)
            val turn = ((android.os.SystemClock.uptimeMillis() - spinFrom) % 1400L) / 1400f * 360f
            p.shader = shaderAll
            p.color = Color.WHITE
            p.alpha = (255 * shown).toInt()
            val sweep = if (u.progress >= 0f) (360f * u.progress).coerceIn(24f, 360f) else 100f
            c.drawArc(r, turn - 90f, sweep, false, p)
            if (isAttachedToWindow) postInvalidateOnAnimation()
            return
        }
        if (mix < 1f) ring(c, before, shown * (1f - mix), cx, cy, rad, sw)
        ring(c, kind, shown * mix, cx, cy, rad, sw)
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
    private var dl = true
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
        // v45: the preview has the story's own shape (9:16), with a play mark for a video.
        val pvBox = FrameLayout(a)
        pvBox.addView(pv, flp(MATCH, MATCH))
        if (kind != "photo") {
            val play = FrameLayout(a).apply { background = oval(0x66000000) }
            play.addView(SvgIcon(a, Icons20.PLAY, Color.WHITE), flp(a.dp(18), a.dp(18), Gravity.CENTER))
            pvBox.addView(play, flp(a.dp(30), a.dp(30), Gravity.CENTER))
        }
        top.addView(pvBox, lp(a.dp(78), a.dp(138)))
        Thread {
            val b = try {
                if (kind == "photo") Images.load(path, a.dp(138))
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
        input.setOnFocusChangeListener { _, f -> if (f) sv.postDelayed({ try { sv.smoothScrollTo(0, top.top) } catch (e: Throwable) {} }, 280) }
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

        val dlRow = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(16), a.dp(12), a.dp(12), a.dp(12))
            background = rounded(s.surfaceContainerHigh, a.dpf(20f))
        }
        dlRow.addView(IconBox.svg(a, s, Icons35.DOWNLOAD, s.primary, 40, 22))
        val dt = a.column()
        dt.addView(a.text(Tx65.storyDl, Ty.bodyLarge, s.onSurface, 1))
        dt.addView(a.text(Tx65.storyDlSub, Ty.bodySmall, s.onSurfaceVariant, 2))
        dlRow.addView(dt, lp(0, WRAP, 1f).apply { marginStart = a.dp(12); marginEnd = a.dp(8) })
        val dsw = IosSwitch(a, s.dark)
        dsw.setChecked(true, false)
        dsw.onChange = { on -> dl = on }
        dlRow.addView(dsw)
        dlRow.isClickable = true
        dlRow.setOnClickListener { dsw.setChecked(!dsw.checked, true); dl = dsw.checked }
        col.addView(dlRow, lp(MATCH, WRAP).apply { topMargin = a.dp(12) })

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
        val body = JSONObject().put("channel", ch.id).put("text", text).put("aud", aud).put("shots", shots).put("dl", dl)
        if (ents.startsWith("[")) body.put("ents", JSONArray(ents))
        val uids = when (aud) { "except" -> except.keys; "only" -> only.keys; else -> emptySet() }
        if (uids.isNotEmpty()) body.put("uids", JSONArray(uids.toList()))
        close()
        val app = a.applicationContext
        // v45: the story goes up in the background; the channel's ring (and the "add story" circle at the top of
        // the list) turns while it does, and shows red with "try again" when it failed.
        StoryUploads.start(ch.id)
        if (kind == "photo") {
            a.note(Tx35.storySending)
            sendPhoto(app, body)
        } else {
            val key = "x:st:" + ch.id + ":" + System.currentTimeMillis()
            val job = "v" + System.currentTimeMillis()
            watchVideo(job)
            MediaTargets.register(app, key, "/v1/stories/add", body) { r ->
                videoHear.remove(job)
                done(r, null)
            }
            VideoQueue.add(a, VideoJob(job, ch.id, path, "", edits ?: VideoEdits(0L, 0L), album = key))
            a.note(Tx35.storyVideoSending)
        }
    }

    private fun sendPhoto(app: android.content.Context, body: JSONObject) {
        StoryUploads.start(ch.id)
        val f = File(path)
        if (!f.exists()) {
            StoryUploads.done(ch.id)
            return a.errorNote(Tx35.dmPhotoBad)
        }
        Thread {
            val thumb = Thumbs6.make(path)
            a.runOnUiThread {
                Transfer.upload(app, f, "photo", "story.jpg", "image/jpeg") { up ->
                    if (!up.ok) {
                        val msg = StoryFlow.errorText(up.error)
                        StoryUploads.failed(ch.id, msg) { sendPhoto(app, body) }
                        if (!a.isFinishing) a.errorNote(msg)
                        return@upload
                    }
                    body.put("media", JSONObject().put("id", up.id).put("thumb", thumb))
                    StoryUploads.progress(ch.id, 0.92f)
                    addStory(app, body)
                }
            }
        }.start()
    }

    private fun addStory(app: android.content.Context, body: JSONObject) {
        StoryUploads.start(ch.id)
        StoryUploads.progress(ch.id, 0.92f)
        Api.call(app, "POST", "/v1/stories/add", body) { r -> done(r) { addStory(app, body) } }
    }

    /** The video's own queue says how far it is; when it leaves the queue without the story being added, it failed. */
    private fun watchVideo(job: String) {
        val id = ch.id
        var seen = false
        val f: (String) -> Unit = { k ->
            if (k == job) {
                val st = VideoQueue.state(job)
                if (st != null) {
                    seen = true
                    StoryUploads.progress(id, st.first.coerceIn(0f, 1f))
                } else if (seen) {
                    // Out of the queue: the story request comes next (or never, when the video failed).
                    StoryUploads.progress(id, 0.97f)
                    main.postDelayed({
                        if (videoHear.containsKey(job)) {
                            videoHear.remove(job)
                            StoryUploads.failed(id, Tx6.videoBad, null)
                        }
                    }, 60_000L)
                }
            }
        }
        videoHear[job] = f
        VideoQueue.listen(f)
    }

    private fun done(r: ApiResult, retry: (() -> Unit)?) {
        if (!r.ok) {
            val msg = StoryFlow.errorText(r.error)
            // A network or server hiccup can be tried again; a refusal (the day's limit, a too long video) can't.
            val again = retry != null && (r.code == 0 || r.code >= 500 || r.code == 409 || r.error == "slow_down")
            if (again) StoryUploads.failed(ch.id, msg, retry) else StoryUploads.done(ch.id)
            if (!a.isFinishing) { if (r.error == "story_day_limit") StoryLimitSheet(a).show() else a.errorNote(msg) }
            return
        }
        StoryUploads.done(ch.id)
        val exp = r.data?.optJSONObject("story")?.optLong("exp") ?: (System.currentTimeMillis() + 86_400_000L)
        ChExtra.put(a, ch.id, "story", exp)
        Stories.drop(ch.id)
        StoryNotes.posted(ch.id)
        StoriesBar.warm(a, force = true)
        if (!a.isFinishing) a.note(Tx35.storyPosted)
    }

    companion object {
        private val main = Handler(Looper.getMainLooper())

        /** The video listeners (the queue keeps them weakly), until the story is added. */
        private val videoHear = HashMap<String, (String) -> Unit>()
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

/**
 * v45: the viewer. One page per channel: a 9:16 card with rounded corners when the screen is taller than that (the
 * bar for views, replies and hearts sits under it), the whole screen otherwise. Thin lines at the top, one per
 * story. Tap the start side to go back and the rest to go on; hold to pause (the interface fades away); swipe
 * sideways to the next or previous channel (the pages turn like a cube); swipe down to close; swipe up for who
 * watched (staff) or to reply (members). A video waits for its data (its line breathes meanwhile). Telegram's app
 * was studied for the behaviour and the measures; the code is our own.
 */
class V35StoryActivity : V3Activity() {
    private lateinit var cur: Page
    private val ch: Channel get() = cur.ch
    private val list: JSONArray get() = cur.list
    private var index = 0
    private val main = Handler(Looper.getMainLooper())
    private lateinit var deck: Deck
    private var player: androidx.media3.exoplayer.ExoPlayer? = null
    private var started = 0L
    private var lengthMs = 6000L
    private var elapsedBefore = 0L
    private var paused = true
    private var mediaReady = false
    private var staff = false
    /** Why the story is paused now (a finger on it, a sheet over it, the app in the background…). */
    private val holds = HashSet<String>()
    private var seq = 0
    // v36: the row at the top opens a chain of channels; the viewer goes on to the next channel by itself.
    private var chain = LongArray(0)
    private var chainPos = 0
    private var insetTop = 0
    private var insetBottom = 0
    private var built = false
    private var closing = false
    // Touch: 0 none, 1 down (close), 2 up (viewers / reply), 3 sideways (next / previous channel).
    private var gesture = 0
    private var downX = 0f
    private var downY = 0f
    private var childHas = false
    private var longDone = false
    private var tracking = false
    private var vt: android.view.VelocityTracker? = null
    private var other: Page? = null
    private var otherStep = 0
    private var otherPos = -1
    private var otherSide = 1
    private var switching = false

    private val tick = object : Runnable {
        override fun run() {
            if (isFinishing || closing) return
            val p = progress()
            cur.lines.set(index, p)
            // A photo ends on its timer; a video when the player says it ended.
            if (p >= 1f && player == null) return next()
            main.postDelayed(this, 16)
        }
    }
    private val longRun = Runnable {
        if (gesture == 0) {
            longDone = true
            chrome(true)
        }
    }

    private val roundOutline = object : android.view.ViewOutlineProvider() {
        override fun getOutline(view: View, outline: android.graphics.Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, dpf(14f))
        }
    }

    /** The whole screen: sees every touch first, gives taps to the buttons and keeps the drags for itself. */
    private inner class Deck(ctx: Context) : FrameLayout(ctx) {
        fun base(e: MotionEvent): Boolean = super.dispatchTouchEvent(e)
        override fun dispatchTouchEvent(e: MotionEvent): Boolean = deckTouch(e)
    }

    /** One channel's stories on screen. */
    private inner class Page(val ch: Channel, var list: JSONArray) {
        var index = 0
        val root = FrameLayout(this@V35StoryActivity)
        val card = FrameLayout(this@V35StoryActivity)
        val backdrop = ImageView(this@V35StoryActivity)
        val stage = FrameLayout(this@V35StoryActivity)
        val shadeTop = View(this@V35StoryActivity)
        val shadeBottom = View(this@V35StoryActivity)
        val top = column()
        val lines = StoryLines45(this@V35StoryActivity)
        val avatarBox = FrameLayout(this@V35StoryActivity)
        val name = text(ch.title, Ty.titleSmall, Color.WHITE, 1)
        val badges = row().apply { gravity = Gravity.CENTER_VERTICAL }
        val sub = text("", Ty.labelMedium, 0xD9FFFFFF.toInt(), 1)
        val aud = text("", Ty.labelSmall, Color.WHITE, 1)
        val mute = FrameLayout(this@V35StoryActivity)
        val muteIcon = SvgIcon(this@V35StoryActivity, Icons20.VOLUME, Color.WHITE)
        lateinit var more: View
        val caption = text("", Ty.bodyLarge, Color.WHITE)
        val bar = row()
        val viewsPill = row()
        val views = text("", Ty.labelLarge, Color.WHITE, 1)
        val likesIcon = SvgIcon(this@V35StoryActivity, StoryIcons45.HEART, StoryIcons45.HEART_RED)
        val likes = text("", Ty.labelLarge, Color.WHITE, 1)
        val reply = text(TxStory45.replyHint, Ty.bodyMedium, 0xB3FFFFFF.toInt(), 1)
        val spacer = View(this@V35StoryActivity)
        val heart = FrameLayout(this@V35StoryActivity)
        val heartIcon = SvgIcon(this@V35StoryActivity, StoryIcons45.HEART_LINE, Color.WHITE)
        val rxHolder = FrameLayout(this@V35StoryActivity)
        var rxShown = ""
        var tall = false
        /** A sharp picture this page already shows (from the turn), so opening it doesn't blink. */
        var sharp: android.graphics.Bitmap? = null
        var sharpFor = ""

        init {
            card.setBackgroundColor(Color.BLACK)
            backdrop.scaleType = ImageView.ScaleType.CENTER_CROP
            backdrop.setColorFilter(0x66000000)
            backdrop.visibility = View.GONE
            card.addView(backdrop, flp(MATCH, MATCH))
            card.addView(stage, flp(MATCH, MATCH))
            shadeTop.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x73000000, 0))
            card.addView(shadeTop, flp(MATCH, dp(140), Gravity.TOP))
            shadeBottom.background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0x99000000.toInt(), 0))
            card.addView(shadeBottom, flp(MATCH, dp(220), Gravity.BOTTOM))

            // The lines (8 dp from the card's top and sides), then the channel's picture, name and time.
            top.addView(lines, lp(MATCH, dp(2.5f)).apply { setMargins(dp(8), 0, dp(8), 0) })
            val head = row()
            head.setPadding(dp(4), dp(6), dp(2), 0)
            val who = row()
            who.isClickable = true
            who.background = rippleRound(Color.WHITE, dpf(24f))
            who.setPadding(dp(6), dp(4), dp(12), dp(4))
            who.setOnClickListener { open(V3ChannelInfoActivity::class.java, ch.id) }
            who.addView(avatarBox, lp(dp(36), dp(36)))
            val texts = column()
            name.style(Ty.titleSmall, Color.WHITE, 600)
            val nameRow = row().apply { gravity = Gravity.CENTER_VERTICAL }
            nameRow.addView(name, lp(WRAP, WRAP))
            nameRow.addView(badges, lp(WRAP, WRAP))
            texts.addView(nameRow, lp(WRAP, WRAP))
            val subRow = row()
            subRow.addView(sub, lp(WRAP, WRAP))
            aud.setPadding(dp(6), dp(1), dp(6), dp(1))
            subRow.addView(aud, lp(WRAP, WRAP).apply { marginStart = dp(6) })
            texts.addView(subRow, lp(WRAP, WRAP).apply { topMargin = dp(1) })
            who.addView(texts, lp(WRAP, WRAP).apply { marginStart = dp(10) })
            head.addView(who, lp(WRAP, WRAP))
            head.addView(View(this@V35StoryActivity), lp(0, 1, 1f))
            mute.isClickable = true
            mute.background = rippleRound(Color.WHITE, dpf(20f))
            mute.addView(muteIcon, flp(dp(22), dp(22), Gravity.CENTER))
            mute.setOnClickListener { toggleMute() }
            head.addView(mute, lp(dp(44), dp(44)))
            // v47: ⋮ for everyone: the staff's menu, or "Report" for the people watching.
            more = iconButton(R.drawable.ic_more_vert, Color.WHITE, Txt.more) { if (staff) staffMenu(more) else viewerMenu(more) }
            head.addView(more)
            head.addView(iconButton(R.drawable.ic_close, Color.WHITE, Txt.close) { finish() })
            top.addView(head, lp(MATCH, WRAP))
            card.addView(top, flp(MATCH, WRAP, Gravity.TOP))

            caption.setPadding(dp(18), dp(10), dp(18), dp(12))
            caption.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            caption.maxLines = 8
            caption.ellipsize = android.text.TextUtils.TruncateAt.END
            caption.setShadowLayer(dpf(3f), 0f, dpf(1f), 0x88000000.toInt())
            PkSpanCtx.host(caption)
            card.addView(caption, flp(MATCH, WRAP, Gravity.BOTTOM))
            root.addView(card, flp(MATCH, MATCH))

            // The bar: views (and hearts, for the staff), reply, heart.
            bar.setPadding(dp(10), 0, dp(8), 0)
            viewsPill.setPadding(dp(12), dp(8), dp(14), dp(8))
            viewsPill.background = rippleRound(Color.WHITE, dpf(20f), 0x26FFFFFF)
            viewsPill.addView(SvgIcon(this@V35StoryActivity, Icons35.EYE, Color.WHITE), lp(dp(18), dp(18)))
            viewsPill.addView(views, lp(WRAP, WRAP).apply { marginStart = dp(6) })
            viewsPill.addView(likesIcon, lp(dp(16), dp(16)).apply { marginStart = dp(10) })
            viewsPill.addView(likes, lp(WRAP, WRAP).apply { marginStart = dp(4) })
            viewsPill.setOnClickListener { if (staff) viewersSheet() }
            bar.addView(viewsPill, lp(WRAP, WRAP))
            reply.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            reply.setPadding(dp(16), 0, dp(16), 0)
            reply.background = stroke(dpf(22f), dp(1), 0x59FFFFFF)
            reply.isClickable = true
            reply.setOnClickListener { replySheet() }
            bar.addView(reply, lp(0, dp(44), 1f).apply { marginStart = dp(8); marginEnd = dp(4) })
            bar.addView(spacer, lp(0, 1, 1f))
            heart.isClickable = true
            heart.background = rippleRound(Color.WHITE, dpf(22f))
            heart.contentDescription = TxStory45.like
            heart.addView(heartIcon, flp(dp(26), dp(26), Gravity.CENTER))
            rxHolder.visibility = View.GONE
            heart.addView(rxHolder, flp(dp(30), dp(30), Gravity.CENTER))
            heart.setOnClickListener { heartTap() }
            bar.addView(heart, lp(dp(44), dp(44)))
            root.addView(bar, flp(MATCH, dp(60), Gravity.BOTTOM))
            bindHead(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        chain = intent.getLongArrayExtra("chain") ?: LongArray(0)
        chainPos = intent.getIntExtra("pos", 0)
        val first = Demo.find(intent.getLongExtra("id", 0L)) ?: return finish()
        val arr = Stories.cached(first.id) ?: JSONArray()
        if (arr.length() == 0) return finish()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        deck = Deck(this)
        root.addView(deck, flp(MATCH, MATCH))
        cur = Page(first, arr)
        // Starts at the first one not seen yet.
        cur.index = firstUnseen(arr)
        staff = first.can("post")
        deck.addView(cur.root, flp(MATCH, MATCH))
        setContentView(root)
        systemBars(darkScheme(), Color.BLACK, Color.BLACK)
        root.setOnApplyWindowInsetsListener { _, ins ->
            @Suppress("DEPRECATION")
            val t = ins.systemWindowInsetTop
            @Suppress("DEPRECATION")
            val b = ins.systemWindowInsetBottom
            if (t != insetTop || b != insetBottom) {
                insetTop = t
                insetBottom = b
                deck.post { relayoutAll() }
            }
            ins
        }
        deck.addOnLayoutChangeListener { _, l, t, r, b, oL, oT, oR, oB ->
            if (r - l != oR - oL || b - t != oB - oT) deck.post { relayoutAll() }
        }
        built = true
        // Opens growing a little from the middle (the screen also fades in).
        deck.alpha = 0f
        deck.scaleX = 0.94f
        deck.scaleY = 0.94f
        deck.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(PathInterpolator(0.25f, 0.1f, 0.25f, 1f)).start()
        show(cur.index)
    }

    private fun firstUnseen(arr: JSONArray): Int =
        (0 until arr.length()).firstOrNull { !Stories.seen(this, arr.optJSONObject(it)?.optString("id").orEmpty()) } ?: 0

    private fun relayoutAll() {
        if (!built) return
        layoutPage(cur)
        other?.let { layoutPage(it) }
    }

    /** A 9:16 card when the screen is taller than that (the bar goes under it), else the whole screen. */
    private fun layoutPage(p: Page) {
        val w = deck.width
        val h = deck.height
        if (w <= 0 || h <= 0) return
        val avail = h - insetTop - insetBottom
        val want = (w * 16f / 9f).toInt()
        p.tall = avail - want >= dp(64)
        val cl = p.card.layoutParams as FrameLayout.LayoutParams
        val bl = p.bar.layoutParams as FrameLayout.LayoutParams
        val capl = p.caption.layoutParams as FrameLayout.LayoutParams
        if (p.tall) {
            cl.width = MATCH
            cl.height = want
            cl.gravity = Gravity.TOP
            cl.topMargin = insetTop
            val rest = avail - want
            bl.height = min(rest, dp(72))
            bl.gravity = Gravity.TOP
            bl.topMargin = insetTop + want + (rest - bl.height) / 2
            bl.bottomMargin = 0
            capl.bottomMargin = dp(4)
            p.card.outlineProvider = roundOutline
            p.card.clipToOutline = true
            p.top.setPadding(0, dp(8), 0, 0)
        } else {
            cl.width = MATCH
            cl.height = MATCH
            cl.gravity = Gravity.TOP
            cl.topMargin = 0
            bl.height = dp(60)
            bl.gravity = Gravity.BOTTOM
            bl.topMargin = 0
            bl.bottomMargin = insetBottom + dp(4)
            capl.bottomMargin = insetBottom + dp(64)
            p.card.clipToOutline = false
            p.top.setPadding(0, insetTop + dp(8), 0, 0)
        }
        p.card.layoutParams = cl
        p.bar.layoutParams = bl
        p.caption.layoutParams = capl
    }

    /**
     * The head and the bar follow the channel (staff see how many and who watched and their ⋮ menu; members reply,
     * like, and can report the story from ⋮). v47: the views are the staff's only (the server sends them nobody else).
     */
    private fun bindHead(p: Page) {
        p.avatarBox.removeAllViews()
        p.avatarBox.addView(AvatarView(this, p.ch.title, 36, p.ch.photoPath), flp(dp(36), dp(36)))
        p.name.text = p.ch.title
        p.badges.removeAllViews()
        if (p.ch.official || p.ch.verified) p.badges.addView(OfficialBadge(this), lp(dp(15), dp(15)).apply { marginStart = dp(4) })
        ChExtra.es(this, p.ch.id).let { es ->
            if (es.isNotEmpty() && PkStore.isId(es) && !PkStore.blocked(es)) p.badges.addView(PkView(this, es, loop = false), lp(dp(17), dp(17)).apply { marginStart = dp(4) })
        }
        val st = p.ch.can("post")
        p.more.visibility = if (st || (p.ch.cloud && !p.ch.official)) View.VISIBLE else View.GONE
        p.viewsPill.isClickable = st
        p.viewsPill.visibility = if (st) View.VISIBLE else View.GONE
        val canReply = false
        p.reply.visibility = if (canReply) View.VISIBLE else View.GONE
        p.spacer.visibility = if (canReply) View.GONE else View.VISIBLE
        p.heart.visibility = if (st) View.GONE else View.VISIBLE
    }

    /** Time, audience (staff), views and hearts, caption, sound and heart of story [o]. */
    private fun bindStory(p: Page, o: JSONObject) {
        val st = p.ch.can("post")
        if (st) ViewersCache.prefetch(this, o.optString("id"))
        p.sub.text = StoryTime.ago(o.optLong("at"))
        if (st) {
            val a = o.optString("aud")
            p.aud.text = when (a) { "only" -> Tx35.storyAudOnly; "except" -> Tx35.storyAudExcept; else -> Tx35.storyAudAll }
            p.aud.background = rounded(if (a == "only") StoryColors.SEL_B else StoryColors.ALL_A, dpf(8f))
            p.aud.visibility = View.VISIBLE
        } else p.aud.visibility = View.GONE
        val n = o.optInt("views")
        p.views.text = if (n == 0) Tx35.storyNoViews else String.format(Locale.US, Tx35.storyViews, n)
        val lk = o.optInt("likes")
        p.likesIcon.visibility = if (st && lk > 0) View.VISIBLE else View.GONE
        p.likes.visibility = p.likesIcon.visibility
        p.likes.text = lk.toString()
        val text = o.optString("text")
        val ents = o.optJSONArray("ents")?.toString().orEmpty()
        p.caption.text = if (ents.length > 2) Ents.render(s, text, ents) { url -> LinkGuard.open(this, s, url) } else text
        p.caption.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        // Only a caption with links takes taps; elsewhere a tap goes on to the next story.
        val shown = p.caption.text
        val links = shown is android.text.Spanned && shown.getSpans(0, shown.length, android.text.style.ClickableSpan::class.java).isNotEmpty()
        p.caption.movementMethod = if (links) android.text.method.LinkMovementMethod.getInstance() else null
        p.caption.isClickable = links
        p.caption.isLongClickable = false
        val m = CloudMedia.from(o.optJSONObject("media") ?: JSONObject())
        p.mute.visibility = if (m != null && !m.isPhoto) View.VISIBLE else View.GONE
        bindMute(p)
        bindHeart(p, StoryLikes.liked(this, o.optString("id")), StoryLikes.code(this, o.optString("id")))
    }

    private fun bindMute(p: Page) {
        p.muteIcon.set(if (muted) Icons20.MUTE else Icons20.VOLUME)
        p.mute.contentDescription = if (muted) TxStory45.soundOn else TxStory45.soundOff
    }

    private fun bindHeart(p: Page, on: Boolean, code: String = "", animate: Boolean = false) {
        p.heartIcon.set(if (on) StoryIcons45.HEART else StoryIcons45.HEART_LINE)
        p.heartIcon.color = if (on) StoryIcons45.HEART_RED else Color.WHITE
        val show = on && code.isNotEmpty() && (Rx12.animOf(code) != null || Rx12.emoji(code).isNotEmpty())
        if (!show) {
            p.rxShown = ""
            p.rxHolder.removeAllViews()
            p.rxHolder.visibility = View.GONE
            p.heartIcon.visibility = View.VISIBLE
            return
        }
        p.heartIcon.visibility = View.INVISIBLE
        p.rxHolder.visibility = View.VISIBLE
        if (p.rxShown == code && !animate) return
        p.rxShown = code
        p.rxHolder.removeAllViews()
        val anim = Rx12.animOf(code)
        if (anim != null) p.rxHolder.addView(PkView(this, anim, loop = false), flp(dp(30), dp(30), Gravity.CENTER))
        else p.rxHolder.addView(android.widget.TextView(this).apply { text = Rx12.emoji(code); textSize = 22f; gravity = Gravity.CENTER; includeFontPadding = false }, flp(WRAP, WRAP, Gravity.CENTER))
    }

    private fun toggleMute() {
        muted = !muted
        player?.volume = if (muted) 0f else 1f
        bindMute(cur)
    }

    /** v56: the heart opens the channel's own reactions; any pick is a like, tapping a liked heart takes it back. */
    private fun heartTap() {
        val o = story() ?: return
        val c = cur.ch
        if (StoryLikes.liked(this, o.optString("id")) || !Rx12.on(c)) { toggleLike(); return }
        val codes = Rx12.allowed(c).take(Rx12.QUICK)
        if (codes.isEmpty()) { toggleLike(); return }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = rounded(0xF0202124.toInt(), dpf(26f))
        }
        val pop = android.widget.PopupWindow(row, WRAP, WRAP, true)
        pop.isOutsideTouchable = true
        pop.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        codes.forEach { code ->
            val box = FrameLayout(this).apply {
                isClickable = true
                background = rippleRound(Color.WHITE, dpf(20f))
                setOnClickListener { pop.dismiss(); toggleLike(code) }
            }
            val anim = Rx12.animOf(code)
            if (anim != null) box.addView(PkView(this, anim, loop = true), flp(dp(30), dp(30), Gravity.CENTER))
            else box.addView(android.widget.TextView(this).apply { text = Rx12.emoji(code); textSize = 24f; gravity = Gravity.CENTER; includeFontPadding = false }, flp(WRAP, WRAP, Gravity.CENTER))
            row.addView(box, lp(dp(40), dp(40)))
        }
        val more = FrameLayout(this).apply {
            isClickable = true
            background = rippleRound(Color.WHITE, dpf(20f))
            setOnClickListener { pop.dismiss(); allReactions(c) }
        }
        more.addView(android.widget.TextView(this).apply { text = "+"; textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; includeFontPadding = false }, flp(WRAP, WRAP, Gravity.CENTER))
        row.addView(more, lp(dp(40), dp(40)))
        row.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val h = cur.heart
        pop.showAsDropDown(h, h.width - row.measuredWidth, -(h.height + row.measuredHeight + dp(6)))
    }

    private fun allReactions(c: Channel) {
        val sheet = MgSheet(this, 0.62f)
        val col = column()
        col.addView(text(Tx6.rxTitle, Ty.titleMedium, s.onSurface, 1).apply { setPadding(dp(24), 0, dp(24), dp(8)) })
        val grid = MixGrid(this, s, 48) { picked ->
            sheet.close()
            if (!StoryLikes.liked(this, story()?.optString("id").orEmpty())) toggleLike(picked.toString())
        }
        grid.setSections(RxSections.of(c))
        col.addView(mixScroll(grid), lp(MATCH, 0, 1f).apply { setMargins(dp(8), 0, dp(8), dp(8)) })
        sheet.content.addView(col, flp(MATCH, MATCH))
        sheet.show()
    }

    private fun toggleLike(code: String = "") {
        val o = story() ?: return
        val sid = o.optString("id")
        val on = !StoryLikes.liked(this, sid)
        val p = cur
        bindHeart(p, on, code, true)
        val pop = if (on && code.isNotEmpty()) p.rxHolder else p.heartIcon
        pop.scaleX = 0.6f
        pop.scaleY = 0.6f
        pop.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(OvershootInterpolator(3f)).start()
        StoryLikes.send(this, sid, on, code) { ok, err ->
            if (isFinishing) return@send
            if (!ok) {
                if (story() === o) bindHeart(cur, !on, StoryLikes.code(this, sid))
                errorNote(Cloud.message(err ?: "network"))
            }
        }
    }

    /** Hides (hold) or shows again the lines, head, caption and bar. */
    private fun chrome(hide: Boolean) {
        val p = cur
        val a = if (hide) 0f else 1f
        for (v in arrayOf(p.top, p.caption, p.bar, p.shadeTop, p.shadeBottom)) v.animate().alpha(a).setDuration(if (hide) 200L else 150L).start()
    }

    /* ----- touch ----- */

    private val zoomers = java.util.WeakHashMap<Page, Zoomer>()

    private fun deckTouch(e: MotionEvent): Boolean {
        if (switching || closing) {
            if (tracking) {
                tracking = false
                main.removeCallbacks(longRun)
                release("touch")
            }
            return true
        }
        val zm = zoomers.getOrPut(cur) { Zoomer(this, cur.stage, 4f) }
        if (zm.touch(e)) {
            if (tracking) {
                main.removeCallbacks(longRun)
                if (gesture != 0) {
                    gesture = 0
                    deck.translationY = 0f
                    deck.scaleX = 1f
                    deck.scaleY = 1f
                }
                if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                    tracking = false
                    childHas = false
                    longDone = false
                    release("touch")
                }
            }
            return true
        }
        if (e.actionMasked != MotionEvent.ACTION_DOWN && !tracking) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracking = true
                downX = e.rawX
                downY = e.rawY
                gesture = 0
                longDone = false
                vt?.recycle()
                val t = android.view.VelocityTracker.obtain()
                t.addMovement(e)
                vt = t
                childHas = deck.base(e)
                hold("touch")
                main.removeCallbacks(longRun)
                if (!childHas) main.postDelayed(longRun, 400L)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                if (gesture == 0) {
                    val slop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
                    gesture = when {
                        abs(dy) > slop && abs(dy) > abs(dx) * 1.2f -> if (dy > 0f) 1 else 2
                        abs(dx) > slop && abs(dx) > abs(dy) -> 3
                        else -> 0
                    }
                    if (gesture != 0) {
                        main.removeCallbacks(longRun)
                        if (childHas) {
                            val c = MotionEvent.obtain(e)
                            c.action = MotionEvent.ACTION_CANCEL
                            deck.base(c)
                            c.recycle()
                            childHas = false
                        }
                        hold("drag")
                    }
                }
                if (gesture != 0) dragTo(dx, dy) else if (childHas) deck.base(e)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                main.removeCallbacks(longRun)
                var vx = 0f
                var vy = 0f
                val t = vt
                if (t != null) {
                    t.addMovement(e)
                    t.computeCurrentVelocity(1000)
                    vx = t.xVelocity
                    vy = t.yVelocity
                    t.recycle()
                }
                vt = null
                val cancel = e.actionMasked == MotionEvent.ACTION_CANCEL
                if (gesture != 0) {
                    val g = gesture
                    gesture = 0
                    endDrag(g, e.rawX - downX, e.rawY - downY, vx, vy, cancel)
                    if (longDone) chrome(false)
                } else {
                    if (childHas) deck.base(e)
                    if (longDone) chrome(false)
                    else if (!childHas && !cancel) tap(e.x, deck.width)
                }
                longDone = false
                childHas = false
                tracking = false
                release("touch")
            }
            else -> if (childHas) deck.base(e)
        }
        return true
    }

    private fun tap(x: Float, w: Int) {
        val third = w / 3f
        val back = if (rtl3) x > w - third else x < third
        if (back) prev() else next()
    }

    private fun dragTo(dx: Float, dy: Float) {
        val w = max(1, deck.width).toFloat()
        val h = max(1, deck.height).toFloat()
        when (gesture) {
            1 -> {
                val ty = max(0f, dy) * 0.8f
                deck.translationY = ty
                val sc = 1f - 0.12f * min(1f, ty / h)
                deck.scaleX = sc
                deck.scaleY = sc
            }
            2 -> deck.translationY = max(-dpf(90f), min(0f, dy) * 0.35f)
            3 -> {
                val f = dx / w
                val side = if (rtl3) -1 else 1
                // Moving towards the far side brings the next channel in; towards the near side, the previous one.
                val step = if (f * side < 0f) 1 else -1
                if (other == null || otherStep != step) {
                    dropOther()
                    cur.root.translationX = 0f
                    val pos = neighbour(step)
                    if (pos >= 0) {
                        val o = makePage(pos, step)
                        if (o != null) {
                            other = o
                            otherStep = step
                            otherPos = pos
                            otherSide = if (step > 0) side else -side
                        }
                    }
                }
                val o = other
                if (o == null) {
                    // Nothing on that side: the page only gives a little.
                    cur.root.translationX = dx * 0.18f
                    return
                }
                place(cur, f)
                place(o, otherSide + f)
            }
        }
    }

    private fun endDrag(g: Int, dx: Float, dy: Float, vx: Float, vy: Float, cancel: Boolean) {
        when (g) {
            1 -> if (!cancel && (deck.translationY > dpf(110f) || vy > 1400f)) closeAnimated() else springBack()
            2 -> {
                springBack()
                if (!cancel && (dy < -dpf(70f) || vy < -1200f)) upAction()
            }
            3 -> {
                val o = other
                if (o == null) {
                    cur.root.animate().translationX(0f).setDuration(180).start()
                    release("drag")
                    return
                }
                val f = dx / max(1, deck.width).toFloat()
                val towards = -otherSide.toFloat()
                val fling = abs(vx) > 900f && (vx > 0f) == (towards > 0f)
                val go = !cancel && (abs(f) > 0.28f || fling)
                runSwitch(f, if (go) towards else 0f, go)
            }
        }
    }

    private fun springBack() {
        deck.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(DecelerateInterpolator(1.6f)).start()
        release("drag")
    }

    /** Swipe up: who watched (staff), or a reply (members, when the channel takes messages). */
    private fun upAction() {
        if (staff) viewersSheet()
    }

    /** The cube: a page at [pos] (0 = on screen, -1 / 1 = beside it) turns around its edge that touches the other. */
    private fun place(p: Page, pos: Float) {
        val w = deck.width.toFloat()
        p.root.translationX = pos * w
        if (pos == 0f) {
            p.root.rotationY = 0f
            return
        }
        p.root.cameraDistance = w * 15f
        p.root.pivotX = if (pos < 0f) w else 0f
        p.root.pivotY = p.root.height / 2f
        p.root.rotationY = 90f * pos
    }

    /** The next (1) or previous (-1) channel of the chain that has stories here, or -1. */
    private fun neighbour(step: Int): Int {
        var p = chainPos + step
        while (p in chain.indices) {
            val c = Demo.find(chain[p])
            val arr = c?.let { Stories.cached(it.id) }
            if (c != null && arr != null && arr.length() > 0) return p
            p += step
        }
        return -1
    }

    private fun makePage(pos: Int, step: Int): Page? {
        val c = Demo.find(chain[pos]) ?: return null
        val arr = Stories.cached(c.id) ?: return null
        if (arr.length() == 0) return null
        val pg = Page(c, arr)
        pg.index = if (step > 0) firstUnseen(arr) else arr.length() - 1
        deck.addView(pg.root, 0, flp(MATCH, MATCH))
        layoutPage(pg)
        poster(pg)
        return pg
    }

    private fun dropOther() {
        other?.let { deck.removeView(it.root) }
        other = null
        otherStep = 0
    }

    /** A page seen while it turns: its story's picture (from the phone when it's there), not playing yet. */
    private fun poster(p: Page) {
        val o = p.list.optJSONObject(p.index) ?: return
        p.lines.setCount(p.list.length())
        p.lines.set(p.index, 0f)
        bindStory(p, o)
        val m = CloudMedia.from(o.optJSONObject("media") ?: JSONObject()) ?: return
        val iv = ImageView(this)
        Thumbs6.decode(m.thumb)?.let { fit(p, iv, it, true) }
        p.stage.addView(iv, flp(MATCH, MATCH))
        if (!m.isPhoto) return
        val f = MediaFiles.target(this, m.id, "photo", "")
        if (!f.exists() || f.length() == 0L) return
        val w = resources.displayMetrics.widthPixels
        val sid = o.optString("id")
        Thread {
            val b = Images.load(f.absolutePath, w)
            runOnUiThread {
                if (b == null || isFinishing || p.root.parent == null || p === cur) return@runOnUiThread
                fit(p, iv, b, false)
                p.sharp = b
                p.sharpFor = sid
            }
        }.start()
    }

    private fun runSwitch(from: Float, to: Float, commit: Boolean) {
        val o = other ?: return
        switching = true
        val va = ValueAnimator.ofFloat(from, to)
        va.duration = (abs(to - from) * 360f).toLong().coerceIn(140L, 360L)
        va.interpolator = DecelerateInterpolator(1.4f)
        va.addUpdateListener { a ->
            val f = a.animatedValue as Float
            place(cur, f)
            place(o, otherSide + f)
        }
        va.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                switching = false
                if (isFinishing) return
                if (commit) commitSwitch(o, otherPos)
                else {
                    place(cur, 0f)
                    dropOther()
                }
                release("drag")
            }
        })
        va.start()
    }

    private fun commitSwitch(o: Page, pos: Int) {
        val old = cur
        main.removeCallbacks(tick)
        releasePlayer()
        deck.removeView(old.root)
        other = null
        otherStep = 0
        cur = o
        chainPos = pos
        staff = o.ch.can("post")
        place(o, 0f)
        show(o.index)
    }

    /** At a channel's end (or start), the next (previous) channel turns in; false when there is none. */
    private fun animateSwitch(step: Int): Boolean {
        if (switching) return true
        val pos = neighbour(step)
        if (pos < 0 || deck.width <= 0) return false
        dropOther()
        val o = makePage(pos, step) ?: return false
        val side = if (rtl3) -1 else 1
        other = o
        otherStep = step
        otherPos = pos
        otherSide = if (step > 0) side else -side
        place(o, otherSide.toFloat())
        hold("drag")
        runSwitch(0f, -otherSide.toFloat(), true)
        return true
    }

    /* ----- playing ----- */

    private fun hold(k: String) {
        holds.add(k)
        sync()
    }

    private fun release(k: String) {
        holds.remove(k)
        sync()
    }

    private fun sync() {
        if (mediaReady && holds.isEmpty() && !closing) resume() else pause()
    }

    private fun progress(): Float {
        player?.let { p -> if (p.duration > 0) return (p.currentPosition.toFloat() / p.duration).coerceIn(0f, 1f) }
        val now = if (paused) elapsedBefore else elapsedBefore + (System.currentTimeMillis() - started)
        return (now.toFloat() / lengthMs).coerceIn(0f, 1f)
    }

    private fun story(): JSONObject? = list.optJSONObject(index)

    /** The picture fills the card when its shape is close to the card's; else it fits, on a soft blur of itself. */
    private fun fit(p: Page, iv: ImageView, b: android.graphics.Bitmap, small: Boolean) {
        val cw = p.card.width
        val chh = p.card.height
        val rc = if (cw > 0 && chh > 0) cw.toFloat() / chh else 9f / 16f
        val ri = b.width.toFloat() / max(1, b.height)
        val crop = abs(ri - rc) / rc < 0.16f
        iv.scaleType = if (crop) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        iv.setImageBitmap(b)
        if (crop) {
            p.backdrop.visibility = View.GONE
            return
        }
        val soft = if (small) b else StoryBackdrop.tiny(b)
        if (soft != null) {
            p.backdrop.setImageBitmap(soft)
            p.backdrop.visibility = View.VISIBLE
        }
    }

    private fun show(i: Int) {
        seq++
        val mySeq = seq
        main.removeCallbacks(tick)
        releasePlayer()
        val p = cur
        val o = list.optJSONObject(i) ?: return finish()
        val sid = o.optString("id")
        val pre = if (p.sharpFor == sid) p.sharp else null
        p.sharp = null
        p.sharpFor = ""
        p.stage.removeAllViews()
        p.backdrop.visibility = View.GONE
        index = i
        p.index = i
        p.lines.setCount(list.length())
        p.lines.set(i, 0f)
        p.lines.buffering = true
        // Screenshots: the staff choose per story (their own team may always take them).
        Secure6.set(this, !o.optBoolean("shots", true) && !staff || !ch.isPublic)
        bindStory(p, o)
        if (!Stories.seen(this, sid)) {
            Stories.markSeen(this, sid)
            Api.call(this, "POST", "/v1/stories/view", JSONObject().put("id", sid)) { }
        }
        mediaReady = false
        paused = true
        elapsedBefore = 0L
        val m = CloudMedia.from(o.optJSONObject("media") ?: JSONObject()) ?: return next()
        val thumb = ImageView(this)
        val first = pre ?: Thumbs6.decode(m.thumb)
        if (first != null) fit(p, thumb, first, pre == null)
        p.stage.addView(thumb, flp(MATCH, MATCH))
        // The spinner only when it takes a while (no flash for what is already on the phone).
        val spin = LoadingIndicator(this, Color.WHITE)
        spin.visibility = View.INVISIBLE
        p.stage.addView(spin, flp(dp(44), dp(44), Gravity.CENTER))
        main.postDelayed({ if (seq == mySeq && !mediaReady) spin.visibility = View.VISIBLE }, 350L)
        if (m.isPhoto) {
            lengthMs = 6000L
            val target = MediaFiles.target(this, m.id, "photo", "")
            val shown = { f: File ->
                // v38: the picture is read off the main thread (opening a story again is instant and smooth).
                val w = resources.displayMetrics.widthPixels
                Thread {
                    val b = Images.load(f.absolutePath, w)
                    runOnUiThread {
                        if (isFinishing || seq != mySeq) return@runOnUiThread
                        if (b != null) fit(p, thumb, b, false)
                        p.stage.removeView(spin)
                        ready()
                    }
                }.start()
            }
            if (target.exists() && target.length() > 0) shown(target)
            else Transfer.download(this, m.id, target, m.size, {}) { ok ->
                if (isFinishing || seq != mySeq) return@download
                if (ok) shown(target) else {
                    p.stage.removeView(spin)
                    p.lines.buffering = false
                    errorNote(Tx6.downloadFailed)
                }
            }
        } else {
            lengthMs = (m.dur.coerceAtLeast(1) * 1000L).coerceAtMost(StoryFlow.VIDEO_MAX_MS)
            val box = AspectBox(this)
            if (m.w > 0 && m.h > 0) box.ratio = m.w.toFloat() / m.h
            val tv = TextureView(this)
            box.addView(tv, flp(MATCH, MATCH))
            p.stage.addView(box, 1, flp(MATCH, MATCH, Gravity.CENTER))
            val pl = androidx.media3.exoplayer.ExoPlayer.Builder(this).build()
            player = pl
            pl.setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(), true)
            pl.setHandleAudioBecomingNoisy(true)
            pl.volume = if (muted) 0f else 1f
            pl.setVideoTextureView(tv)
            pl.addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (seq != mySeq || player !== pl) return
                    when (state) {
                        androidx.media3.common.Player.STATE_BUFFERING -> {
                            // Waiting for data: the line breathes, the spinner shows if it lasts.
                            p.lines.buffering = true
                            main.postDelayed({
                                if (seq == mySeq && player === pl && pl.playbackState == androidx.media3.common.Player.STATE_BUFFERING) spin.visibility = View.VISIBLE
                            }, 400L)
                        }
                        androidx.media3.common.Player.STATE_READY -> {
                            p.lines.buffering = false
                            spin.visibility = View.INVISIBLE
                            if (!mediaReady) {
                                thumb.animate().alpha(0f).setDuration(180).start()
                                ready()
                            }
                        }
                        androidx.media3.common.Player.STATE_ENDED -> next()
                    }
                }

                override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) {
                    if (v.width > 0 && v.height > 0) box.ratio = v.width * v.pixelWidthHeightRatio / v.height
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    Watch.warn("story_play", error.errorCodeName)
                    if (seq == mySeq) {
                        p.lines.buffering = false
                        spin.visibility = View.INVISIBLE
                    }
                    errorNote(Tx6.videoPlayError)
                }
            })
            val local = VideoGet.ready(this, m)
            if (local != null) {
                pl.setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(local)))
                pl.prepare()
                pl.playWhenReady = false
            } else VideoUrls.get(this, m.id) { u ->
                // v38: kept on the phone while it plays, so the next time it opens from the file at once.
                if (u != null && m.size in 1..(40L * 1024 * 1024)) VideoGet.start(applicationContext, m)
                if (isFinishing || player !== pl) return@get
                if (u == null) {
                    p.stage.removeView(spin)
                    p.lines.buffering = false
                    return@get errorNote(Tx6.downloadFailed)
                }
                pl.setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.parse(u)))
                pl.prepare()
                pl.playWhenReady = false
            }
        }
    }

    private fun ready() {
        mediaReady = true
        cur.lines.buffering = false
        sync()
        // v38: the next story comes down while this one shows (v45: at a channel's end, the next channel's first).
        if (index + 1 < list.length()) prefetch(list, index + 1)
        else {
            val pos = neighbour(1)
            if (pos >= 0) Stories.cached(chain[pos])?.let { arr -> prefetch(arr, firstUnseen(arr)) }
        }
    }

    private fun prefetch(arr: JSONArray, i: Int) {
        val o = if (i in 0 until arr.length()) arr.optJSONObject(i) else null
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
        if (switching || closing) return
        if (index + 1 < list.length()) show(index + 1) else if (!animateSwitch(1)) finish()
    }

    private fun prev() {
        if (switching || closing) return
        if (index > 0) show(index - 1) else if (!animateSwitch(-1)) show(0)
    }

    /* ----- sheets ----- */

    /** Who watched this story (the staff): picture, name, ID and when, hearts first; a tap opens their profile. */
    private fun viewersSheet() {
        val o = story() ?: return
        if (!staff) return
        val c = ch
        val sheet = MgSheet(this, 0.72f)
        val col = column()
        val headRow = row()
        headRow.setPadding(dp(24), dp(4), dp(20), dp(10))
        headRow.addView(text(Tx35.storyViewers, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        val sum = text("", Ty.labelLarge, s.onSurfaceVariant, 1)
        headRow.addView(sum, lp(WRAP, WRAP))
        col.addView(headRow, lp(MATCH, WRAP))
        val search = EditText(this)
        search.hint = Txt.search
        search.style(Ty.bodyLarge, s.onSurface)
        search.setHintTextColor(s.onSurfaceVariant)
        search.background = rounded(s.surfaceContainerHigh, dpf(22f))
        search.setPadding(dp(18), dp(10), dp(18), dp(10))
        search.isSingleLine = true
        search.visibility = View.GONE
        col.addView(search, lp(MATCH, dp(44)).apply { setMargins(dp(16), 0, dp(16), dp(8)) })
        val listBox = column()
        val sc = ScrollView(this)
        sc.isVerticalScrollBarEnabled = false
        sc.addView(listBox)
        col.addView(sc, lp(MATCH, 0, 1f))
        listBox.addView(LoadingIndicator(this, s.primary), lp(dp(40), dp(40)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(24) })
        sheet.content.addView(col, flp(MATCH, MATCH))
        sheet.show()
        val sidV = o.optString("id")
        val handler: (ApiResult) -> Unit = handler@{ r ->
            if (isFinishing) return@handler
            listBox.removeAllViews()
            val d = r.data
            val arr = d?.optJSONArray("viewers")
            if (!r.ok || d == null || arr == null) {
                listBox.addView(text(Cloud.message(r.error ?: "network"), Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(24)) }, lp(MATCH, WRAP))
                return@handler
            }
            val views = d.optInt("views", arr.length())
            val likes = d.optInt("likes", 0)
            sum.text = if (likes > 0) String.format(Locale.US, TxStory45.viewsAndLikes, views, likes) else String.format(Locale.US, Tx35.storyViews, views)
            o.put("views", views)
            o.put("likes", likes)
            if (story() === o) bindStory(cur, o)
            if (arr.length() == 0) {
                sum.text = ""
                val e = column()
                e.gravity = Gravity.CENTER_HORIZONTAL
                e.setPadding(dp(32), dp(36), dp(32), dp(36))
                e.addView(IconBox.svg(this, s, Icons35.EYE, s.primary, 76, 38))
                e.addView(text(Tx35.storyNoViewsTitle, Ty.titleMedium, s.onSurface).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = dp(16) })
                e.addView(text(Tx35.storyNoViewsBody, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = dp(6) })
                listBox.addView(e, lp(MATCH, WRAP))
                return@handler
            }
            val all = ArrayList<JSONObject>()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { all.add(it) }
            // Hearts first, then the newest (the server's order).
            val sorted = all.filter { it.optBoolean("like") } + all.filter { !it.optBoolean("like") }
            val rows = ArrayList<Pair<String, View>>()
            val me = Session.key(this)
            for (v in sorted) {
                val uid = v.optString("uid")
                val name = v.optString("name").ifEmpty { "Passkal" }
                val photo = v.optString("photo")
                val pid = v.optString("pid")
                val line = row()
                line.setPadding(dp(20), dp(8), dp(20), dp(8))
                line.background = rippleRect(s.onSurface)
                line.isClickable = true
                line.setOnClickListener { UserCardSheet(this, c, uid, name, photo, pid, uid == me).show() }
                val av = AvatarView(this, name, 44, null)
                if (photo.isNotEmpty()) RoomPics.into(this, photo, av)
                line.addView(av, lp(dp(44), dp(44)))
                val t = column()
                t.addView(text(name, Ty.titleSmall, s.onSurface, 1))
                val subText = (if (pid.isNotEmpty()) "ID $pid · " else "") + StoryTime.ago(v.optLong("at"))
                t.addView(text(subText, Ty.labelMedium, s.onSurfaceVariant, 1))
                line.addView(t, lp(0, WRAP, 1f).apply { marginStart = dp(14) })
                if (v.optBoolean("like")) {
                    val rc = v.optString("rx")
                    val ra = if (rc.isNotEmpty()) Rx12.animOf(rc) else null
                    when {
                        ra != null -> line.addView(PkView(this, ra, loop = false), lp(dp(24), dp(24)).apply { marginStart = dp(8) })
                        rc.isNotEmpty() && Rx12.emoji(rc).isNotEmpty() -> line.addView(android.widget.TextView(this).apply { text = Rx12.emoji(rc); textSize = 18f; includeFontPadding = false }, lp(WRAP, WRAP).apply { marginStart = dp(8) })
                        else -> line.addView(SvgIcon(this, StoryIcons45.HEART, StoryIcons45.HEART_RED), lp(dp(20), dp(20)).apply { marginStart = dp(8) })
                    }
                }
                listBox.addView(line, lp(MATCH, WRAP))
                rows.add(name.lowercase(Locale.ROOT) to line)
            }
            if (rows.size > 8) {
                search.visibility = View.VISIBLE
                search.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(t: CharSequence?, x: Int, y: Int, z: Int) {}
                    override fun onTextChanged(t: CharSequence?, x: Int, y: Int, z: Int) {}
                    override fun afterTextChanged(e: android.text.Editable?) {
                        val q = e?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                        for (pair in rows) pair.second.visibility = if (q.isEmpty() || pair.first.contains(q)) View.VISIBLE else View.GONE
                    }
                })
            }
        }
        ViewersCache.map[sidV]?.let { handler(ApiResult(true, 200, it, null)) }
        Api.call(this, "POST", "/v1/stories/viewers", JSONObject().put("id", sidV)) { r ->
            if (r.ok && r.data != null) ViewersCache.map[sidV] = r.data
            if (!isFinishing) handler(r)
        }
    }

    /** A private reply: it goes to the channel's messages (the staff answer there). */
    private fun replySheet() {
        if (story() == null) return
        val c = ch
        val sheet = MgSheet(this)
        val col = column()
        col.setPadding(dp(20), 0, dp(20), dp(16))
        col.addView(text(TxStory45.replyTitle, Ty.titleLarge, s.onSurface, 1), lp(MATCH, WRAP))
        col.addView(text(TxStory45.replyBody, Ty.bodyMedium, s.onSurfaceVariant, 3), lp(MATCH, WRAP).apply { topMargin = dp(4) })
        val line = row()
        line.gravity = Gravity.BOTTOM
        val input = EditText(this)
        input.hint = TxStory45.replyHint
        input.style(Ty.bodyLarge, s.onSurface)
        input.setHintTextColor(s.onSurfaceVariant)
        input.background = rounded(s.surfaceContainerHigh, dpf(22f))
        input.setPadding(dp(16), dp(11), dp(16), dp(11))
        input.minHeight = dp(44)
        input.maxLines = 5
        input.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.filters = arrayOf(InputFilter.LengthFilter(1000))
        line.addView(input, lp(0, WRAP, 1f))
        val send = FrameLayout(this)
        send.background = oval(StoryColors.ALL_A)
        send.isClickable = true
        send.contentDescription = Txt.send
        send.addView(SvgIcon(this, Icons35.SEND, Color.WHITE), flp(dp(20), dp(20), Gravity.CENTER))
        line.addView(send, lp(dp(44), dp(44)).apply { marginStart = dp(8) })
        col.addView(line, lp(MATCH, WRAP).apply { topMargin = dp(14) })
        sheet.content.addView(col, flp(MATCH, WRAP))
        var busy = false
        send.setOnClickListener {
            val t = input.text?.toString()?.trim().orEmpty()
            if (t.isEmpty() || busy) return@setOnClickListener
            busy = true
            send.alpha = 0.5f
            val body = JSONObject().put("channel", c.id).put("text", TxStory45.replyTag + "\n" + t)
            Api.call(this, "POST", "/v1/dm/send", body) { r ->
                busy = false
                send.alpha = 1f
                if (isFinishing) return@call
                if (r.ok) {
                    sheet.close()
                    note(TxStory45.replySent)
                } else errorNote(when (r.error) {
                    "dm_blocked" -> Tx35.dmBlockedYou
                    "restricted" -> Tx35.restrictedYou
                    "dm_off" -> Tx35.dmOff
                    "members_only" -> Tx35.dmMembersOnly
                    else -> Cloud.message(r.error ?: "network")
                })
            }
        }
        sheet.show()
        sheet.dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        input.requestFocus()
    }

    /** v47: ⋮ for the people watching: report this story (the usual report sheet, sent as kind "story"). */
    private fun viewerMenu(anchor: View) {
        val o = story() ?: return
        val sid = o.optString("id")
        if (sid.isEmpty()) return
        val c = ch
        val acts = ArrayList<SheetAction>()
        val vm = CloudMedia.from(o.optJSONObject("media") ?: JSONObject())
        if (vm != null && vm.isPhoto && o.optBoolean("dl", true)) acts.add(SheetAction(Tx35.storySave, R.drawable.ic_download) {
            val f = MediaFiles.target(this, vm.id, "photo", "")
            if (f.exists() && PasskalFolder.saveNow(this, f, false)) note(Tx35.storySaved) else errorNote(Tx6.downloadFailed)
        })
        acts.add(SheetAction(Tx6.report, R.drawable.ic_flag) { ReportSheet(this, c, story = sid).show() })
        TopMenu.show(this, s, anchor, acts)
    }

    private fun staffMenu(anchor: View) {
        val o = story() ?: return
        val acts = ArrayList<SheetAction>()
        val aud = when (o.optString("aud")) { "only" -> Tx35.storyAudOnly; "except" -> Tx35.storyAudExcept; else -> Tx35.storyAudAll }
        acts.add(SheetAction(Tx35.storyWho + " · " + aud, R.drawable.ic_visibility) { })
        acts.add(SheetAction(Tx35.storyViewers, R.drawable.ic_person) { viewersSheet() })
        val m = CloudMedia.from(o.optJSONObject("media") ?: JSONObject())
        if (m != null && m.isPhoto) acts.add(SheetAction(Tx35.storySave, R.drawable.ic_download) {
            val f = MediaFiles.target(this, m.id, "photo", "")
            if (f.exists() && PasskalFolder.saveNow(this, f, false)) note(Tx35.storySaved) else errorNote(Tx6.downloadFailed)
        })
        val sidR = o.optString("id")
        if (!cur.ch.owned && cur.ch.cloud && !cur.ch.official) acts.add(SheetAction(Tx6.report, R.drawable.ic_flag) { ReportSheet(this, cur.ch, story = sidR).show() })
        TopMenu.show(this, s, anchor, acts + listOf(
            SheetAction(Tx35.storyDelete, R.drawable.ic_delete, danger = true) {
                Confirm35.show(this, s, Tx35.storyDelete, Tx35.storyDeleteBody, Txt.delete, Txt.cancel) {
                    val sid = o.optString("id")
                    val keep = JSONArray()
                    for (k in 0 until list.length()) list.optJSONObject(k)?.let { if (it.optString("id") != sid) keep.put(it) }
                    cur.list = keep
                    Api.call(this, "POST", "/v1/stories/delete", JSONObject().put("id", sid)) { r -> if (!r.ok) errorNote(Cloud.message(r.error ?: "network")) }
                    if (keep.length() == 0) {
                        Stories.drop(ch.id)
                        ChExtra.put(this, ch.id, "story", 0L)
                        StoryNotes.posted(ch.id)
                        StoriesBar.warm(this, force = true)
                        return@show finish()
                    }
                    Stories.put(ch.id, keep)
                    StoryNotes.posted(ch.id)
                    show(index.coerceAtMost(keep.length() - 1))
                }
            },
        ))
    }

    /* ----- the screen ----- */

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        closing = true
        main.removeCallbacks(tick)
        pause()
        deck.animate().cancel()
        super.finish()
        overridePendingTransition(0, 0)
    }

    override fun onPause() {
        super.onPause()
        hold("app")
    }

    override fun onResume() {
        super.onResume()
        release("app")
    }

    /** A menu, a sheet or a dialog over the story (or the notification shade) pauses it. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) release("focus") else hold("focus")
    }

    private fun releasePlayer() {
        player?.let { try { it.release() } catch (e: Throwable) {} }
        player = null
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        releasePlayer()
        vt?.recycle()
        vt = null
        super.onDestroy()
    }

    /** Closes shrinking and fading (the close button, back, the end of the last story, a swipe down). */
    override fun finish() {
        if (built && !closing && !isFinishing) {
            closeAnimated()
            return
        }
        reallyFinish()
    }

    private fun reallyFinish() {
        super.finish()
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    private fun closeAnimated() {
        if (closing) return
        closing = true
        main.removeCallbacks(tick)
        pause()
        deck.animate().cancel()
        deck.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).translationY(deck.translationY + dpf(48f))
            .setDuration(200).setInterpolator(AccelerateInterpolator(1.5f))
            .withEndAction { reallyFinish() }.start()
    }

    companion object {
        /** v45: the sound of story videos (on until turned off, for the rest of the app's life). */
        private var muted = false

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
