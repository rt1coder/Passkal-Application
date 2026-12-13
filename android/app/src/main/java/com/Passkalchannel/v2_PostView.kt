// One channel post, laid out neatly like Telegram: real picture (tap to open), text with links and
// code blocks, reactions inside the bubble, footer with views · edited · time. Long press → menu.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

/** A column that never grows wider than [maxW] (bubbles). */
class CappedColumn(ctx: Context, private val maxW: Int) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val size = MeasureSpec.getSize(widthMeasureSpec)
        val spec = when (mode) {
            MeasureSpec.UNSPECIFIED -> MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST)
            else -> MeasureSpec.makeMeasureSpec(min(size, maxW), mode)
        }
        super.onMeasure(spec, heightMeasureSpec)
    }
}

class PostView(
    private val act: BaseActivity,
    private val s: Mg,
    val ch: Channel,
    val post: Post,
    joinsOlder: Boolean,
    joinsNewer: Boolean,
    private val onMenu: (PostView) -> Unit,
    private val onOpenPhoto: (PostView, View) -> Unit,
    onDelete: (() -> Unit)?,
) : LinearLayout(act) {
    /** The text as shown (demo posts get tidier texts with real code blocks). */
    val text: String = DemoText.of(ch, post)
    val photo: PhotoSource? = DemoMedia.asset(ch, post)?.let { PhotoSource.asset(it) } ?: post.imagePath?.let { PhotoSource.file(it) }
    var photoView: View? = null
        private set
    val bubble: CappedColumn
    private val searchables = ArrayList<Pair<TextView, CharSequence>>()
    private var flashAnim: ValueAnimator? = null

    init {
        orientation = VERTICAL
        setPadding(act.dp(10), if (joinsOlder) 0 else act.dp(6), act.dp(10), 0)
        val rtl = act.rtl
        val big = act.dpf(18f)
        val topStart = if (joinsOlder) act.dpf(4f) else big
        val bottomStart = if (joinsNewer) act.dpf(4f) else act.dpf(2f)
        val tl = if (rtl) big else topStart
        val tr = if (rtl) topStart else big
        val bl = if (rtl) big else bottomStart
        val br = if (rtl) bottomStart else big

        val screen = act.resources.displayMetrics.widthPixels
        val side = if (onDelete != null) act.dp(40) else 0
        val maxW = min(act.dp(324), screen - act.dp(20) - act.dp(48) - side).coerceAtLeast(act.dp(168))
        val textColor = s.onSurface
        val metaColor = alpha(textColor, 0.6f)
        val blocks = RichText.blocks(text)
        val hasCode = blocks.any { it is TextBlock.Code }
        val hasReactions = post.reactions.isNotEmpty()

        bubble = CappedColumn(act, maxW)
        bubble.background = rounded(s.surfaceContainerHigh, tl, tr, br, bl)
        bubble.isLongClickable = true
        bubble.setOnLongClickListener {
            longPress()
            true
        }

        // Picture: Monogram photoDisplaySize (up to 324dp wide, 320dp tall, at least 168dp).
        var fixedW = 0
        val src = photo
        if (src != null) {
            val aspect = ((if (src.asset != null) AssetImages.aspect(act, src.asset) else src.path?.let { Images.aspect(it) }) ?: 1.33f)
                .coerceIn(0.4f, 2.5f)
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
            val onlyPhoto = blocks.isEmpty() && !hasReactions
            if (onlyPhoto) pic.setCorners(tl, tr, br, bl) else pic.setCorners(tl, tr, act.dpf(4f), act.dpf(4f))
            pic.setBitmap(src.load(act, max(pw, ph)))
            frame.addView(pic, flp(MATCH, MATCH))
            frame.foreground = rippleRound(Color.WHITE, act.dpf(4f))
            frame.isClickable = true
            frame.isLongClickable = true
            frame.setOnClickListener { onOpenPhoto(this, pic) }
            frame.setOnLongClickListener {
                longPress()
                true
            }
            if (onlyPhoto) {
                val meta = footer(Color.WHITE).apply {
                    background = rounded(alpha(Color.BLACK, 0.45f), act.dpf(10f))
                    setPadding(act.dp(8), act.dp(3), act.dp(8), act.dp(3))
                }
                frame.addView(meta, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(act.dp(8), act.dp(8), act.dp(8), act.dp(8)) })
            }
            bubble.addView(frame, LayoutParams(pw, ph))
            photoView = pic
        } else if (hasCode) {
            fixedW = maxW
        }

        // Text blocks; the footer sits on the last line of the last paragraph when it fits.
        blocks.forEachIndexed { i, b ->
            val lastBlock = i == blocks.size - 1
            val topPad = if (i == 0) act.dp(if (src != null) 6 else 7) else act.dp(4)
            when (b) {
                is TextBlock.Para -> {
                    val sp = RichText.paragraph(act, s, b.text)
                    val tv = act.text(sp, Ty.bodyLarge, textColor).apply {
                        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                        setOnTouchListener(LinkTouch())
                    }
                    searchables.add(tv to sp)
                    if (lastBlock && !hasReactions) {
                        val content = PaddedTextWithTime(act, TextWithTimeLayout(act, tv, footer(metaColor)))
                        content.setPadding(act.dp(10), topPad, act.dp(10), act.dp(7))
                        content.maxWidthPx = if (fixedW > 0) fixedW else maxW
                        bubble.addView(content, LayoutParams(if (fixedW > 0) fixedW else WRAP, WRAP))
                    } else {
                        tv.setPadding(act.dp(10), topPad, act.dp(10), 0)
                        bubble.addView(tv, LayoutParams(if (fixedW > 0) fixedW else WRAP, WRAP))
                    }
                }
                is TextBlock.Code -> {
                    val cb = CodeBlockView(act, s, b.lang, b.code) { act.copyText(it, Txt.codeCopied) }
                    cb.textView.isLongClickable = true
                    cb.textView.setOnLongClickListener {
                        longPress()
                        true
                    }
                    searchables.add(cb.textView to cb.base)
                    bubble.addView(cb, LayoutParams(MATCH, WRAP).apply {
                        setMargins(act.dp(8), if (i == 0 && src == null) act.dp(8) else act.dp(6), act.dp(8), 0)
                    })
                }
            }
        }

        if (hasReactions) {
            val flow = FlowLayout(act, act.dp(4))
            post.reactions.forEach { flow.addView(ReactionChip(act, s, it)) }
            bubble.addView(flow, LayoutParams(if (fixedW > 0) fixedW else WRAP, WRAP).apply {
                setMargins(act.dp(8), act.dp(8), act.dp(8), 0)
            })
        }
        val endsWithFooter = !(blocks.lastOrNull() is TextBlock.Para && !hasReactions) && !(blocks.isEmpty() && !hasReactions && src != null)
        if (endsWithFooter) {
            val f = footer(metaColor)
            val box = FrameLayout(act)
            box.addView(f, flp(WRAP, WRAP, Gravity.END))
            bubble.addView(box, LayoutParams(if (fixedW > 0) fixedW else MATCH, WRAP).apply {
                setMargins(act.dp(10), act.dp(4), act.dp(10), act.dp(7))
            })
        }

        val line = act.row().apply { gravity = Gravity.BOTTOM }
        line.addView(bubble, LayoutParams(WRAP, WRAP))
        if (onDelete != null) {
            val del = FrameLayout(act).apply {
                background = rippleRound(s.onSurface, act.dpf(16f), alpha(s.surfaceContainerHigh, 0.92f))
                isClickable = true
                contentDescription = Txt.delete
                setOnClickListener { onDelete() }
            }
            del.addView(act.icon(R.drawable.ic_delete, s.onSurfaceVariant, 18), flp(act.dp(18), act.dp(18), Gravity.CENTER))
            line.addView(del, LayoutParams(act.dp(32), act.dp(32)).apply { marginStart = act.dp(8) })
        }
        addView(line, LayoutParams(WRAP, WRAP))
    }

    /** views · edited · time */
    private fun footer(color: Int): LinearLayout {
        val r = act.row()
        val views = DemoMedia.views(ch, post)
        if (!ch.owned) {
            r.addView(act.icon(R.drawable.ic_visibility, color, 14))
            r.addView(act.text(Fmt2.short(views), Ty.labelSmall, color, 1), LayoutParams(WRAP, WRAP).apply {
                marginStart = act.dp(3)
                marginEnd = act.dp(6)
            })
        }
        if (post.edited) {
            r.addView(act.text(Txt.edited, Ty.labelSmall, color, 1), LayoutParams(WRAP, WRAP).apply { marginEnd = act.dp(4) })
        }
        r.addView(act.text(Fmt2.messageTime(act, post.date), Ty.labelSmall, color, 1))
        return r
    }

    private fun longPress() {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        bubble.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).withEndAction {
            bubble.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(OvershootInterpolator(2f)).start()
        }.start()
        onMenu(this)
    }

    /** How many times [key] (already folded by SearchText.key) appears in this post. */
    fun count(key: String): Int = searchables.sumOf { SearchText.find(it.second, key).size }

    /** Marks every match; [current] uses a stronger colour. */
    fun highlight(key: String, current: Boolean) {
        val color = alpha(s.primary, if (current) 0.45f else 0.2f)
        searchables.forEach { (tv, base) ->
            val hits = SearchText.find(base, key)
            if (hits.isEmpty()) {
                tv.text = base
            } else {
                val sb = SpannableStringBuilder(base)
                hits.forEach { sb.setSpan(BackgroundColorSpan(color), it[0], it[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                tv.text = sb
            }
        }
    }

    fun clearHighlight() {
        searchables.forEach { (tv, base) -> tv.text = base }
    }

    /** Short tint over the bubble (after jumping to it). */
    fun flash() {
        if (Build.VERSION.SDK_INT < 23) {
            bubble.animate().scaleX(1.03f).scaleY(1.03f).setDuration(120).withEndAction {
                bubble.animate().scaleX(1f).scaleY(1f).setDuration(200).start()
            }.start()
            return
        }
        val d = rounded(s.primary, act.dpf(18f))
        d.alpha = 0
        bubble.foreground = d
        flashAnim?.cancel()
        flashAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            addUpdateListener {
                val t = it.animatedValue as Float
                d.alpha = (60 * (if (t < 0.25f) t / 0.25f else (1f - t) / 0.75f)).toInt()
            }
            start()
        }
    }
}
