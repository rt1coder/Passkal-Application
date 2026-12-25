// Channel message v3: curved bubble (round corners + soft tail on the last message of a group),
// real picture (tap to open), text with links and code blocks, reactions inside the bubble and a
// tidy footer: 👁 views · edited · time. No trash button any more: tap the message (or beside it)
// or long press it → the Monogram-style menu (copy, open photo, save, delete).
package com.Passkalchannel

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.BackgroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Demo texts in standard Arabic (the rest come from DemoText). */
object DemoText3 {
    private val texts = mapOf(
        Pair(2003L, 1) to "نصيحة اليوم: اكتب الشيفرة كأن من سيصونها يعرف عنوانك 😄\n#نصيحة",
        Pair(2003L, 2) to "درس جديد: أساسيات Git في عشر دقائق — commit و branch و merge 👇",
    )

    fun of(ch: Channel, post: Post): String = if (ch.owned || ch.cloud) post.text else texts[Pair(ch.id, post.id)] ?: DemoText.of(ch, post)
}

class MessageView(
    private val act: V3Activity,
    private val s: Mg,
    val ch: Channel,
    val post: Post,
    joinsOlder: Boolean,
    joinsNewer: Boolean,
    private val onMenu: (MessageView) -> Unit,
    private val onOpenPhoto: (MessageView, View) -> Unit,
    /** Reactions changed so much that the whole message must be drawn again (first one / last one gone). */
    private val onRebuild: ((MessageView, String) -> Unit)? = null,
    /** The reaction just added (its chip pops once). */
    private val popRx: String = "",
    /** Tapping a chip: the screen sends it (and finds this message again even if it was redrawn). */
    private val onReact: ((MessageView, String) -> Unit)? = null,
    /** v56: the first post of the channel carries the channel's name (with its badge / moving emoji) on top. */
    private val showHead: Boolean = false,
) : LinearLayout(act) {
    /** The text as shown (demo posts get tidier texts with real code blocks). */
    val text: String = if (post.call.isNotEmpty()) CallText.of(act, post.call) else DemoText3.of(ch, post)
    /** The picture on this phone (a server picture counts once it's downloaded). */
    var photo: PhotoSource? = (if (ch.cloud) null else DemoMedia.asset(ch, post)?.let { PhotoSource.asset(it) })
        ?: post.imagePath?.takeIf { File(it).exists() }?.let { PhotoSource.file(it) }
        private set
    var photoView: View? = null
        private set
    /** File or video of this post (your channels). */
    var attachment: Attachment? = null
        private set
    val bubble: CappedColumn
    private val searchables = ArrayList<Pair<TextView, CharSequence>>()
    private var flashAnim: ValueAnimator? = null

    /** The reaction chips (server channels), refreshed in place when you tap one. */
    private var rxFlow: FlowLayout? = null

    /** Clock / red marks in this message's footers (made while the bubble is built, so declared first). */
    private val stateMarks = ArrayList<Pair<android.widget.ImageView, Int>>()
    private var fetching = false
    private var fileMeta: TextView? = null

    /** Downloading: how much came, and ✕ (tap again) to stop; the next tap goes on from there. */
    private fun showFileProgress(m: CloudMedia, f: Float) {
        val tv = fileMeta ?: return
        tv.text = FileStore.sizeText((m.size * f).toLong()) + " / " + FileStore.sizeText(m.size) + "  ✕"
    }

    /** Where the finger last touched this message (screen px), so the menu opens right there. */
    var touchX = -1f
        private set
    var touchY = -1f
        private set

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            touchX = ev.rawX
            touchY = ev.rawY
        }
        return super.dispatchTouchEvent(ev)
    }

    var selectTap: ((MessageView) -> Unit)? = null
        set(v) { field = v; setWillNotDraw(false); invalidate() }
    var picked = false
        set(v) {
            if (field == v) return
            field = v
            setBackgroundColor(if (v) alpha(s.primary, 0.13f) else android.graphics.Color.TRANSPARENT)
            invalidate()
        }
    private val pickPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val pickCheck = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = selectTap != null || super.onInterceptTouchEvent(ev)

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val f = selectTap ?: return super.onTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP) f(this)
        return true
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (selectTap == null) return
        val r = act.dpf(11f)
        val endSide = !act.rtl3
        val cx = if (endSide) width - act.dpf(22f) else act.dpf(22f)
        val cy = height / 2f
        if (picked) {
            pickPaint.style = android.graphics.Paint.Style.FILL
            pickPaint.color = s.primary
            canvas.drawCircle(cx, cy, r, pickPaint)
            pickCheck.color = s.onPrimary
            pickCheck.strokeWidth = act.dpf(2f)
            canvas.drawLine(cx - r * 0.45f, cy, cx - r * 0.1f, cy + r * 0.35f, pickCheck)
            canvas.drawLine(cx - r * 0.1f, cy + r * 0.35f, cx + r * 0.5f, cy - r * 0.35f, pickCheck)
        } else {
            pickPaint.style = android.graphics.Paint.Style.STROKE
            pickPaint.strokeWidth = act.dpf(1.8f)
            pickPaint.color = alpha(s.onSurface, 0.55f)
            canvas.drawCircle(cx, cy, r, pickPaint)
        }
    }

    init {
        orientation = VERTICAL
        setPaddingRelative(act.dp(6), if (joinsOlder) act.dp(1) else act.dp(6), act.dp(10), act.dp(1))
        isClickable = true
        isLongClickable = true
        setOnClickListener { onMenu(this) }
        setOnLongClickListener {
            pressed()
            true
        }
        // v45: a notice to you only is not a post: no view is counted.
        if (post.notice.isEmpty() && ViewCounter.markSeen(act, ch, post)) Cloud.queueView(act, ch, post)

        val rtl = act.rtl3
        val big = act.dpf(17f)
        val small = act.dpf(6f)
        val tailW = act.dp(7)
        val screen = act.resources.displayMetrics.widthPixels
        val baseW = min(act.dp(324), screen - act.dp(16) - tailW - act.dp(48)).coerceAtLeast(act.dp(168))
        val wideW = min(act.dp(560), screen - act.dp(16) - tailW - act.dp(8)).coerceAtLeast(baseW)
        val textColor = s.onSurface
        val metaColor = alpha(textColor, 0.6f)
        // A message with formatting: paragraphs with their own styles, code blocks drawn apart.
        val formatted = post.ents.isNotEmpty() && text.isNotBlank()
        val blocks = if (formatted) Ents.blocks(text, post.ents) else RichText.blocks(text)
        val hasCode = blocks.any { it is TextBlock.Code }
        val rxChips = Rx12.chips(ch, post)
        val hasReactions = if (ch.cloud) rxChips.isNotEmpty() else post.reactions.isNotEmpty()
        val src = photo
        // A server picture not downloaded yet: its small preview until then.
        val remote = post.media?.takeIf { it.isPhoto && src == null }
        val voiceM = post.media?.takeIf { it.isVoice }
        val isVoice = voiceM != null || VoiceLocal.has(post)
        val videoM = post.media?.takeIf { it.isVideo }
        val att = AttachStore.get(act, ch, post) ?: post.media?.takeIf { !it.isPhoto && !it.isVoice && !it.isVideo }?.let { m ->
            Attachment("file", MediaFiles.cached(act, m).orEmpty(), m.name, m.size, m.mime)
        }
        val video = att?.takeIf { it.isVideo }
        val fileAtt = att?.takeIf { !it.isVideo }
        val hasMedia = src != null || video != null || remote != null
        // Pictures keep their own size; text bubbles adapt to how long the text is.
        val maxW = if (hasMedia) baseW
        else BubbleWidth.of(act, text, hasCode, baseW, wideW, act.text("", Ty.post, textColor).paint)
        val onlyPhoto = hasMedia && fileAtt == null && blocks.isEmpty() && !hasReactions
        val withTail = !joinsNewer && !onlyPhoto
        attachment = att

        bubble = CappedColumn(act, maxW + tailW)
        bubble.background = BubbleDrawable(MessageBubble.fill(s), big, small, tailW.toFloat(), joinsOlder, joinsNewer, withTail, rtl)
        bubble.setPaddingRelative(tailW, 0, 0, 0)
        bubble.isClickable = true
        bubble.isLongClickable = true
        bubble.setOnClickListener { onMenu(this) }
        bubble.setOnLongClickListener {
            pressed()
            true
        }

        // Picture or video: up to 324dp wide, 320dp tall, at least 168dp (Monogram photoDisplaySize).
        var fixedW = 0
        val albumN = AlbumData.count(post)
        if (hasMedia && albumN >= 2) {
            // An album: every picture in one box.
            val density = act.resources.displayMetrics.density
            val gw = act.dp((maxW / density).coerceIn(220f, 324f))
            val grid = AlbumGrid(act, post, gw, act.dpf(6f), onOpen = { src2, from ->
                photo = src2
                onOpenPhoto(this, from)
            }, onVideo = { m ->
                // v35: downloaded first, then it opens (the album cell shows the download).
                VideoOpen.open(act, ch, post, m)
            }, onLong = { pressed() })
            if (onlyPhoto) {
                val meta = footer(Color.WHITE).apply {
                    background = rounded(alpha(Color.BLACK, 0.45f), act.dpf(10f))
                    setPadding(act.dp(8), act.dp(3), act.dp(8), act.dp(3))
                }
                grid.addView(meta, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(act.dp(8), act.dp(8), act.dp(8), act.dp(8)) })
            }
            bubble.addView(grid, LayoutParams(gw, grid.heightPx))
            fixedW = gw
            photoView = grid
        } else if (hasMedia) {
            val raw = when {
                video != null -> if (video.w > 0 && video.h > 0) video.w.toFloat() / video.h else 16f / 9f
                src?.asset != null -> AssetImages.aspect(act, src.asset)
                remote != null -> if (remote.w > 0 && remote.h > 0) remote.w.toFloat() / remote.h else null
                else -> src?.path?.let { Images.aspect(it) }
            }
            val aspect = (raw ?: 1.33f).coerceIn(0.4f, 2.5f)
            val density = act.resources.displayMetrics.density
            val maxDp = (maxW / density).coerceAtLeast(168f)
            var w = maxDp
            var h = w / aspect
            if (h > 320f) {
                h = 320f
                w = h * aspect
            }
            if (w < 168f) {
                w = 168f
                h = min(w / aspect, 320f)
            }
            if (h < 168f) {
                h = 168f
                w = (h * aspect).coerceAtLeast(168f).coerceAtMost(maxDp)
            }
            val pw = act.dp(w)
            val ph = act.dp(h)
            fixedW = pw
            val frame = FrameLayout(act)
            val pic = RoundedImageView(act)
            // Corners follow the bubble: start / end, top / bottom.
            val topStart = if (joinsOlder) small else big
            val bottomStart = if (onlyPhoto) (if (joinsNewer) small else big) else act.dpf(4f)
            val bottomEnd = if (onlyPhoto) big else act.dpf(4f)
            if (rtl) pic.setCorners(big, topStart, bottomStart, bottomEnd) else pic.setCorners(topStart, big, bottomEnd, bottomStart)
            frame.addView(pic, flp(MATCH, MATCH))
            frame.isClickable = true
            frame.isLongClickable = true
            frame.setOnLongClickListener {
                pressed()
                true
            }
            if (video != null) {
                // Video: first frame, play button, length.
                val req = max(pw, ph)
                VideoThumbs.cached(video.path)?.let { pic.setBitmap(it) } ?: Thread {
                    val bmp = VideoThumbs.load(video.path, req)
                    act.runOnUiThread { pic.setBitmap(bmp) }
                }.start()
                val play = FrameLayout(act).apply { background = oval(0x73000000) }
                play.addView(act.icon(R.drawable.ic_play, Color.WHITE, 30), flp(act.dp(30), act.dp(30), Gravity.CENTER))
                frame.addView(play, flp(act.dp(56), act.dp(56), Gravity.CENTER))
                if (video.durationMs > 0) {
                    frame.addView(act.text(VideoThumbs.duration(video.durationMs), Ty.labelSmall, Color.WHITE, 1).apply {
                        background = rounded(0x73000000, act.dpf(10f))
                        setPadding(act.dp(8), act.dp(2), act.dp(8), act.dp(2))
                    }, flp(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(act.dp(8), act.dp(8), act.dp(8), act.dp(8)) })
                }
                frame.setOnClickListener { FileStore.open(act, video) }
            } else if (remote != null) {
                // Blurred preview, then the real picture: by itself (auto-download on) or when tapped.
                pic.setBitmap(Thumbs6.decode(remote.thumb))
                val overlay = DownloadOverlay(act, Tx3.download + " · " + FileStore.sizeText(remote.size))
                frame.addView(overlay, flp(MATCH, MATCH))
                val target = MediaFiles.target(act, remote.id, remote.kind, remote.name)
                // v35: a picture coming down by itself shows only its soft preview; the ring appears only if it
                // takes long (so a picture never looks like a video for a moment).
                overlay.alpha = 0f
                overlay.postDelayed({ if (overlay.parent != null) overlay.animate().alpha(1f).setDuration(160).start() }, 700)
                val fetch = {
                    if (!overlay.running) {
                        overlay.begin()
                        Transfer.download(act, remote.id, target, remote.size, { overlay.setProgress(it) }) { ok ->
                            if (!ok) {
                                overlay.alpha = 1f
                                overlay.fail()
                            } else {
                                post.imagePath = target.absolutePath
                                photo = PhotoSource.file(target.absolutePath)
                                Demo.save(act)
                                PasskalFolder.maybe(act, ch, remote.id, target, false)
                                photo?.let { showPhoto(pic, it, max(pw, ph)) }
                                overlay.animate().alpha(0f).setDuration(220).withEndAction { frame.removeView(overlay) }.start()
                            }
                        }
                    }
                }
                frame.setOnClickListener { if (overlay.parent == null) onOpenPhoto(this, pic) else fetch() }
                // Pictures always come down by themselves (the switch is for videos and voice).
                post { fetch() }
            } else if (src != null) {
                if (DownloadPrefs.PHOTOS_ALWAYS || DownloadPrefs.ready(act, ch, post)) {
                    showPhoto(pic, src, max(pw, ph))
                    DownloadPrefs.markDownloaded(act, ch, post)
                    frame.setOnClickListener { onOpenPhoto(this, pic) }
                } else {
                    // Auto-download is off: a soft preview with a download button; tap to download.
                    pic.setBitmap(src.load(act, 24))
                    val overlay = DownloadOverlay(act, Tx3.download + " · " + FileStore.sizeText(photoBytes(src)))
                    frame.addView(overlay, flp(MATCH, MATCH))
                    frame.setOnClickListener {
                        if (overlay.parent == null) {
                            onOpenPhoto(this, pic)
                        } else if (!overlay.running) {
                            overlay.start {
                                DownloadPrefs.markDownloaded(act, ch, post)
                                showPhoto(pic, src, max(pw, ph))
                                overlay.animate().alpha(0f).setDuration(220).withEndAction { frame.removeView(overlay) }.start()
                            }
                        }
                    }
                }
            }
            if (onlyPhoto) {
                val meta = footer(Color.WHITE).apply {
                    background = rounded(alpha(Color.BLACK, 0.45f), act.dpf(10f))
                    setPadding(act.dp(8), act.dp(3), act.dp(8), act.dp(3))
                }
                frame.addView(meta, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(act.dp(8), act.dp(8), act.dp(8), act.dp(8)) })
            }
            // v35: going up: a turning ring in the middle of the picture (no "saving…" text).
            bubble.addView(frame, LayoutParams(pw, ph))
            photoView = pic
        } else if (hasCode) {
            fixedW = maxW
        }
        var footerInside = false
        if (videoM != null && videoM.round) {
            // v34: a round video message: a circle with no bubble around it (time under it).
            val side = act.dp(min(240f, (baseW / act.resources.displayMetrics.density).coerceAtLeast(168f)))
            val vf = RoundVideoView(act, s, ch, post, videoM, side) { pressed() }
            if (blocks.isEmpty() && !hasReactions) bubble.background = null
            bubble.addView(vf, LayoutParams(side, side))
            fixedW = side
            photoView = vf
        } else if (videoM != null) {
            val aspect = (if (videoM.w > 0 && videoM.h > 0) videoM.w.toFloat() / videoM.h else 16f / 9f).coerceIn(0.4f, 2.5f)
            val density = act.resources.displayMetrics.density
            val maxDp = (baseW / density).coerceAtLeast(168f)
            var w = maxDp
            var h = w / aspect
            if (h > 320f) { h = 320f; w = h * aspect }
            if (w < 168f) { w = 168f; h = min(w / aspect, 320f) }
            val pw = act.dp(w)
            val ph = act.dp(h)
            val alone = blocks.isEmpty() && !hasReactions
            footerInside = alone
            val vf = VideoFrame(act, s, ch, post, videoM, null, pw, ph, if (alone) footer(Color.WHITE) else null) { pressed() }
            bubble.addView(vf, LayoutParams(pw, ph))
            fixedW = pw
            photoView = vf
        }
        if (isVoice) {
            val alone = blocks.isEmpty() && !hasReactions
            footerInside = footerInside || alone
            val vb = VoiceBubble(act, s, ch, post, voiceM, VoiceLocal.path(post), if (alone) footer(metaColor) else null) { pressed() }
            bubble.addView(vb, LayoutParams(if (fixedW > 0) MATCH else WRAP, WRAP))
        }

        // File: coloured icon, name, size · type. Tap to open it.
        if (fileAtt != null) {
            val card = act.row().apply {
                setPadding(act.dp(12), act.dp(10), act.dp(14), if (blocks.isEmpty()) act.dp(2) else act.dp(4))
                minimumWidth = act.dp(220)
                background = rippleRound(s.onSurface, act.dpf(14f))
                isClickable = true
                isLongClickable = true
                setOnClickListener { openFile(fileAtt) }
                setOnLongClickListener {
                    pressed()
                    true
                }
            }
            val shownName = FileSafety.clean(fileAtt.name)
            card.addView(FileIcon(act, shownName, 46))
            val texts = act.column()
            texts.addView(act.text(shownName, Ty.titleSmall, s.onSurface, 2).apply {
                ellipsize = TextUtils.TruncateAt.MIDDLE
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            })
            val apkNote = if (FileSafety.isApk(shownName)) " · ⚠" else ""
            fileMeta = act.text(FileStore.sizeText(fileAtt.size) + " · " + FileStore.ext(shownName) + apkNote, Ty.bodySmall, s.onSurfaceVariant, 1).apply {
                textDirection = View.TEXT_DIRECTION_LTR
            }
            texts.addView(fileMeta)
            post.media?.let { m -> Transfer.progressOf(m.id)?.let { showFileProgress(m, it) } }
            card.addView(texts, lp(0, WRAP, 1f).apply { marginStart = act.dp(12) })
            bubble.addView(card, LayoutParams(if (fixedW > 0) MATCH else WRAP, WRAP))
        }

        // v35: a message that is just one emoji (a moving Passkal one, a sticker, or a phone emoji): big, no bubble.
        val bigOne = if (!hasMedia && fileAtt == null && !isVoice && videoM == null && post.call.isEmpty()) BigEmoji.of(post, text) else null
        if (bigOne != null) {
            bubble.background = null
            bubble.setPaddingRelative(0, 0, 0, 0)
            val box = act.column().apply { gravity = Gravity.END }
            val sizeDp = if (bigOne.first.isNotEmpty() && BigEmoji.sticker(bigOne.first)) 180 else 150
            val face: View = if (bigOne.first.isNotEmpty()) PkView(act, bigOne.first, loop = true)
            else act.text(bigOne.second, MgType(76f, 92f, 400, 0f), textColor, 1).apply { gravity = Gravity.CENTER; includeFontPadding = false }
            face.isClickable = true
            face.isLongClickable = true
            face.setOnLongClickListener { pressed(); true }
            face.setOnClickListener { onMenu(this) }
            box.addView(face, LayoutParams(act.dp(sizeDp), act.dp(if (bigOne.first.isNotEmpty()) sizeDp else 110)))
            val meta = footer(metaColor).apply {
                background = rounded(alpha(s.surfaceContainerHigh, 0.92f), act.dpf(10f))
                setPadding(act.dp(8), act.dp(2), act.dp(8), act.dp(2))
            }
            if (!hasReactions) box.addView(meta, LayoutParams(WRAP, WRAP).apply { topMargin = act.dp(2) })
            bubble.addView(box, LayoutParams(WRAP, WRAP))
        }
        if (bigOne == null) blocks.forEachIndexed { i, b ->
            val lastBlock = i == blocks.size - 1
            val topPad = if (i == 0) act.dp(if (hasMedia || fileAtt != null) 6 else 8) else act.dp(4)
            when (b) {
                is TextBlock.Para -> {
                    val rich = b.ents.isNotEmpty()
                    val sp = if (rich) Ents.render(s, b.text, b.ents) { url -> LinkGuard.open(act, s, url) }
                    else RichText3.paragraph(s, b.text) { url -> LinkGuard.open(act, s, url) }
                    val box = if (rich && Ents.hasSpoiler(b.ents)) act.spoilerText(sp, Ty.post, textColor) else act.text(sp, Ty.post, textColor)
                    if (rich) PkSpanCtx.host(box)
                    val tv = box.apply {
                        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                        setOnTouchListener(LinkTouch())
                    }
                    searchables.add(Pair(tv, sp))
                    if (lastBlock && !hasReactions) {
                        val content = PaddedTextWithTime(act, TextWithTimeLayout(act, tv, footer(metaColor)))
                        content.setPadding(act.dp(12), topPad, act.dp(12), act.dp(8))
                        content.maxWidthPx = if (fixedW > 0) fixedW else maxW
                        bubble.addView(content, LayoutParams(if (fixedW > 0) fixedW else WRAP, WRAP))
                    } else {
                        tv.setPadding(act.dp(12), topPad, act.dp(12), 0)
                        bubble.addView(tv, LayoutParams(if (fixedW > 0) fixedW else WRAP, WRAP))
                    }
                }
                is TextBlock.Code -> {
                    val cb = CodeBlockView(act, s, b.lang, b.code) { act.copyNote(it, Txt.codeCopied) }
                    cb.textView.isClickable = true
                    cb.textView.isLongClickable = true
                    // A tap on code copies all of it (long press: the message menu).
                    cb.textView.setOnClickListener { act.copyNote(b.code, Txt.codeCopied) }
                    cb.textView.setOnLongClickListener {
                        pressed()
                        true
                    }
                    searchables.add(Pair(cb.textView, cb.base))
                    bubble.addView(cb, LayoutParams(MATCH, WRAP).apply {
                        setMargins(act.dp(8), if (i == 0 && src == null) act.dp(8) else act.dp(6), act.dp(8), 0)
                    })
                }
            }
        }
        // v35: a link shows what it leads to right here (site, title, words, picture), not in a window.
        if (bigOne == null && !hasMedia && fileAtt == null && !isVoice && ch.cloud) {
            LinkCards.urlOf(text)?.let { u ->
                bubble.addView(LinkCards.card(act, s, u, maxW - act.dp(40)), LayoutParams(MATCH, WRAP).apply {
                    setMargins(act.dp(10), act.dp(2), act.dp(10), act.dp(8))
                })
            }
        }

        if (hasReactions) {
            val flow = FlowLayout(act, act.dp(4))
            if (ch.cloud) {
                rxFlow = flow
                fillChips(flow, rxChips, popRx)
            } else {
                post.reactions.forEach { flow.addView(ReactionChip(act, s, it)) }
            }
            // MATCH (not the fixed width): with the margins a fixed width would stick out and be cut.
            bubble.addView(flow, LayoutParams(if (fixedW > 0) MATCH else WRAP, WRAP).apply {
                setMargins(act.dp(8), act.dp(8), act.dp(8), 0)
            })
        }
        val endsWithFooter = !(blocks.lastOrNull() is TextBlock.Para && !hasReactions) && !onlyPhoto && !footerInside
        if (endsWithFooter) {
            val f = footer(metaColor)
            val box = FrameLayout(act)
            box.addView(f, flp(WRAP, WRAP, Gravity.END))
            bubble.addView(box, LayoutParams(MATCH, WRAP).apply {
                setMargins(act.dp(12), act.dp(4), act.dp(12), act.dp(8))
            })
        }
        // Comments on for this post (the owner chose it): "12 comments" (with the last faces) at its bottom.
        if (ch.cloud && post.cloud && post.pending == 0 && post.cmt >= 0) {
            bubble.addView(CommentsRow(act, s, ch, post), LayoutParams(MATCH, WRAP))
        }
        if (showHead && post.pending == 0) {
            val head = act.row().apply { gravity = Gravity.CENTER_VERTICAL }
            val room = (act.resources.displayMetrics.widthPixels * 0.80f).toInt() - act.dp(24 + 4 + 16 + 4 + 18)
            head.addView(act.text(ch.title, Ty.titleSmall, if (s.dark) Color.WHITE else s.onSurface, 2).apply { maxWidth = room; ellipsize = android.text.TextUtils.TruncateAt.END }, LayoutParams(WRAP, WRAP))
            if (ch.official || ch.verified) head.addView(OfficialBadge(act), LayoutParams(act.dp(16), act.dp(16)).apply { marginStart = act.dp(4) })
            val es = ChExtra.es(act, ch.id)
            if (es.isNotEmpty() && PkStore.isId(es) && !PkStore.blocked(es)) head.addView(PkView(act, es, loop = true), LayoutParams(act.dp(18), act.dp(18)).apply { marginStart = act.dp(4) })
            bubble.addView(head, 0, LayoutParams(WRAP, WRAP).apply { setMargins(act.dp(12), act.dp(8), act.dp(12), 0) })
        }
        addView(bubble, LayoutParams(WRAP, WRAP))
    }

    /** The picture at [req] px: at once from memory, otherwise its small preview now and the real one off the UI thread. */
    private fun showPhoto(pic: RoundedImageView, src: PhotoSource, req: Int) {
        val hit = src.path?.let { Images.peek(it, req) }
        if (hit != null) {
            pic.loadKey = null
            pic.setBitmap(hit)
            return
        }
        post.media?.thumb?.takeIf { it.isNotEmpty() }?.let { t -> Thumbs6.decode(t)?.let { pic.setBitmap(it) } }
        ImageJobs.into(pic, src.key + "@" + req) { src.load(act, req) }
    }

    /** Opens a file; a server file is downloaded first (once). */

    private fun openFile(a: Attachment) {
        if (a.path.isNotEmpty() && File(a.path).exists()) return FileStore.open(act, a)
        val m = post.media ?: return
        // A second tap while it comes: stop (what came stays for next time).
        if (fetching || Transfer.progressOf(m.id) != null) {
            Transfer.stop(m.id)
            return
        }
        fetching = true
        val target = MediaFiles.target(act, m.id, m.kind, m.name)
        showFileProgress(m, 0f)
        Transfer.download(act, m.id, target, m.size, { f -> showFileProgress(m, f) }, big = true) { ok ->
            fetching = false
            fileMeta?.text = FileStore.sizeText(m.size) + " · " + FileStore.ext(FileSafety.clean(m.name))
            if (ok) FileStore.open(act, Attachment("file", target.absolutePath, m.name, m.size, m.mime))
            else if (target.parentFile?.let { java.io.File(it, target.name + ".part").exists() } != true) act.errorNote(Tx6.downloadFailed)
        }
    }

    /** 👁 1.2K · edited · 14:05 — one line, everything centred on the same height. */
    private fun fillChips(flow: FlowLayout, chips: List<Rx12.Chip>, pop: String) {
        flow.removeAllViews()
        chips.forEach { c -> flow.addView(RxChip(act, s, c, c.code == pop) { tapChip(c.code) }) }
    }

    private fun tapChip(code: String) {
        val r = onReact
        if (r != null) r(this, code) else Rx12.react(act, ch, post, code) { refreshReactions(if (post.myRx == code) code else "") }
    }

    /** New counts in place; false when the message needs drawing again (no chips before / none now). */
    fun refreshReactions(pop: String = ""): Boolean {
        val flow = rxFlow
        val chips = Rx12.chips(ch, post)
        if (flow == null || chips.isEmpty()) {
            onRebuild?.invoke(this, pop)
            return false
        }
        fillChips(flow, chips, pop)
        return true
    }

    private fun footer(color: Int): LinearLayout {
        val r = act.row()
        r.gravity = Gravity.CENTER_VERTICAL
        r.layoutDirection = layoutDirection
        if (post.notice.isNotEmpty()) {
            // v45: a notice from the Passkal team: "only you can see this" in place of the views.
            r.addView(act.icon(R.drawable.ic_lock, color, 13).apply { translationY = act.dpf(0.5f) })
            r.addView(act.text(Tx45.noticeOnlyYou, Ty.labelSmall, color, 1), LayoutParams(WRAP, WRAP).apply {
                marginStart = act.dp(3)
                marginEnd = act.dp(8)
            })
        } else {
            r.addView(act.icon(R.drawable.ic_visibility, color, 15).apply { translationY = act.dpf(0.5f) })
            r.addView(act.text(ViewCounter.format(ViewCounter.count(act, ch, post)), Ty.labelSmall, color, 1).apply {
                textDirection = View.TEXT_DIRECTION_LTR
            }, LayoutParams(WRAP, WRAP).apply {
                marginStart = act.dp(3)
                marginEnd = act.dp(8)
            })
        }
        if (post.edited) {
            r.addView(act.text(Txt.edited, Ty.labelSmall, color, 1), LayoutParams(WRAP, WRAP).apply { marginEnd = act.dp(5) })
        }
        r.addView(act.text(Time3.message(act, post.date), Ty.labelSmall, color, 1).apply { textDirection = View.TEXT_DIRECTION_LTR })
        val mark = act.icon(R.drawable.ic_clock, color, 13)
        r.addView(mark, LayoutParams(act.dp(13), act.dp(13)).apply { marginStart = act.dp(4) })
        stateMarks.add(Pair(mark, color))
        paintState(mark, color)
        return r
    }

    private fun paintState(mark: android.widget.ImageView, color: Int) {
        when (post.pending) {
            2 -> {
                mark.visibility = View.VISIBLE
                mark.animate().cancel()
                mark.rotation = 0f
                mark.setImageResource(R.drawable.ic_warning)
                mark.setColorFilter(s.error)
            }
            else -> {
                mark.animate().cancel()
                mark.visibility = View.GONE
            }
        }
    }

    /** The post was sent (or failed): the clock turns into nothing / a red mark. */
    fun refreshState() {
        stateMarks.forEach { (m, c) -> paintState(m, c) }
    }

    /** Size of the picture on the phone (for the download button). */
    private fun photoBytes(src: PhotoSource): Long = try {
        when {
            src.path != null -> File(src.path).length()
            src.asset != null -> try {
                act.assets.openFd(src.asset).use { it.length }
            } catch (e: Throwable) { Watch.caught(e, "v3_Message.kt:382");
                act.assets.openFd(src.asset.substringAfterLast('/')).use { it.length }
            }
            else -> -1L
        }
    } catch (e: Throwable) { Watch.caught(e, "v3_Message.kt:387");
        -1L
    }

    private fun pressed() {
        bubble.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).withEndAction {
            bubble.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(OvershootInterpolator(2f)).start()
        }.start()
        onMenu(this)
    }

    /**
     * v35: every word of the search must be in the post (any order, Arabic letter forms and marks folded), so a
     * search finds the post even when the words are apart; the file's name counts too. All on the phone.
     */
    fun count(key: String): Int {
        val words = key.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return 0
        val extra = attachment?.name.orEmpty()
        var total = 0
        for (w in words) {
            val n = searchables.sumOf { SearchText.find(it.second, w).size } + SearchText.find(extra, w).size
            if (n == 0) return 0
            total += n
        }
        return total
    }

    fun highlight(key: String, current: Boolean) {
        val color = alpha(s.primary, if (current) 0.45f else 0.2f)
        val words = key.split(' ').filter { it.isNotEmpty() }
        searchables.forEach { p ->
            val hits = words.flatMap { SearchText.find(p.second, it) }
            if (hits.isEmpty()) {
                p.first.text = p.second
            } else {
                val sb = SpannableStringBuilder(p.second)
                hits.forEach { sb.setSpan(BackgroundColorSpan(color), it[0], it[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                p.first.text = sb
            }
        }
    }

    fun clearHighlight() {
        searchables.forEach { p -> p.first.text = p.second }
    }

    /** Short tint over the whole row (after jumping to it from search). */
    fun flash() {
        val d = ColorDrawable(s.primary)
        d.alpha = 0
        val old = background
        background = d
        flashAnim?.cancel()
        flashAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            addUpdateListener {
                val t = it.animatedValue as Float
                d.alpha = (40 * (if (t < 0.25f) t / 0.25f else (1f - t) / 0.75f)).toInt()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    background = old
                }
            })
            start()
        }
    }
}

/** White progress ring on a dark circle (download button). */
class ProgressRing(ctx: Context) : View(ctx) {
    var progress = 0f
        set(value) {
            field = value
            // v46: the arc glides toward new values (eased on each spin step); going back to 0 is instant.
            if (value <= 0f || value < shown) shown = value
            invalidate()
        }
    private var shown = 0f
    private var spin = 0f
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x40FFFFFF
        strokeWidth = ctx.dpf(3f)
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = ctx.dpf(3f)
        strokeCap = Paint.Cap.ROUND
    }

    fun turn(deg: Float) {
        spin = deg
        shown += (progress - shown) * 0.22f
        if (progress - shown < 0.002f) shown = progress
        invalidate()
    }

    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        if (progress <= 0f) return
        val pad = context.dpf(4f)
        box.set(pad, pad, width - pad, height - pad)
        canvas.drawOval(box, track)
        canvas.drawArc(box, -90f + spin, 360f * shown.coerceIn(0.02f, 1f), false, arcPaint)
    }
}

/**
 * Shown on a photo while auto-download is off: soft dark veil, round download button and a chip
 * "Download · 1.2 MB". Downloading starts slowly and speeds up, the ring fills, then it fades away.
 */
class DownloadOverlay(ctx: Context, label: String) : FrameLayout(ctx) {
    private val ring = ProgressRing(ctx)
    private val iconView = ctx.icon(R.drawable.ic_download, Color.WHITE, 26)
    private val chip = ctx.text(label, Ty.labelMedium, Color.WHITE, 1)
    var running = false
        private set

    init {
        setBackgroundColor(0x33000000)
        val circle = FrameLayout(ctx).apply { background = oval(0x80000000.toInt()) }
        circle.addView(ring, flp(MATCH, MATCH))
        circle.addView(iconView, flp(ctx.dp(26), ctx.dp(26), Gravity.CENTER))
        addView(circle, flp(ctx.dp(56), ctx.dp(56), Gravity.CENTER))
        chip.background = rounded(0x80000000.toInt(), ctx.dpf(12f))
        chip.setPadding(ctx.dp(10), ctx.dp(3), ctx.dp(10), ctx.dp(3))
        chip.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        addView(chip, flp(WRAP, WRAP, Gravity.CENTER).apply { topMargin = ctx.dp(64) })
    }

    private val label0 = label
    private var spinner: ValueAnimator? = null

    /** Real download: the ring spins and fills as the bytes arrive. */
    fun begin() {
        if (running) return
        running = true
        iconView.animate().alpha(0.5f).scaleX(0.8f).scaleY(0.8f).setDuration(160).start()
        ring.progress = 0.03f
        chip.text = "0%"
        spinner = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 1200
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { ring.turn(it.animatedValue as Float) }
            start()
        }
    }

    fun setProgress(f: Float) {
        ring.progress = f.coerceIn(0.03f, 1f)
        chip.text = String.format(Locale.US, "%d%%", (f * 100).roundToInt())
    }

    /** Download failed: back to the button, which now says so (tap to try again) and gives a small shake. */
    fun fail() {
        spinner?.cancel()
        running = false
        ring.progress = 0f
        chip.text = Tx46d.tapRetry
        iconView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start()
        val circle = iconView.parent as? View ?: return
        circle.animate().cancel()
        circle.translationX = 0f
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 360
            addUpdateListener {
                val t = it.animatedFraction
                circle.translationX = context.dpf(6f) * (1f - t) * kotlin.math.sin(t * 4f * Math.PI.toFloat() * 2f)
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        spinner?.cancel()
    }

    fun start(done: () -> Unit) {
        if (running) return
        running = true
        iconView.animate().alpha(0.5f).scaleX(0.8f).scaleY(0.8f).setDuration(160).start()
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1700
            // Slow at first, then fast.
            interpolator = AccelerateInterpolator(2.2f)
            addUpdateListener {
                val t = it.animatedValue as Float
                ring.progress = t
                ring.turn(it.animatedFraction * 300f)
                chip.text = String.format(Locale.US, "%d%%", (t * 100).roundToInt())
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    done()
                }
            })
            start()
        }
    }
}


/**
 * Width of a text bubble. Short text hugs its words (the bubble wraps it). The longer the text,
 * the wider the bubble may grow, so a long post spreads across the screen instead of turning into
 * a tall, narrow column: up to ~3 lines it stays at the normal width, from ~9 lines on it may use
 * the whole width, and in between it grows smoothly. Code always gets the whole width.
 */
object BubbleWidth {
    fun of(ctx: Context, text: String, hasCode: Boolean, baseW: Int, wideW: Int, paint: TextPaint): Int {
        if (wideW <= baseW) return baseW
        if (hasCode) return wideW
        val inner = (baseW - ctx.dp(24)).coerceAtLeast(1)
        var lines = 0f
        for (part in text.split('\n')) {
            val w = paint.measureText(part)
            lines += max(1f, ceil(w / inner))
        }
        val t = ((lines - 3f) / 6f).coerceIn(0f, 1f)
        val eased = t * t * (3f - 2f * t)
        return (baseW + (wideW - baseW) * eased).toInt()
    }
}

/** v35: is this message just one emoji? (Passkal id, or "" with the phone emoji.) */
object BigEmoji {
    fun sticker(id: String): Boolean = PkStore.isSticker(id)

    fun of(post: Post, text: String): Pair<String, String>? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 16) return null
        val ents = Ents.parse(post.ents)
        if (ents.isNotEmpty()) {
            if (ents.size != 1) return null
            val e = ents[0]
            if (e.t != "e" || !PkStore.isId(e.i)) return null
            val lead = text.indexOf(t)
            if (e.o != lead || e.n != t.length) return null
            return e.i to t
        }
        val it = java.text.BreakIterator.getCharacterInstance()
        it.setText(t)
        var n = 0
        while (it.next() != java.text.BreakIterator.DONE) n++
        if (n != 1) return null
        val cp = t.codePointAt(0)
        val emoji = cp >= 0x1F000 || Character.getType(cp) == Character.OTHER_SYMBOL.toInt() || (cp in 0x2190..0x2BFF)
        return if (emoji && !Character.isLetterOrDigit(cp)) "" to t else null
    }
}
