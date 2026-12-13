// Pieces of the channel history: wallpaper, post bubble, text+time layout, reactions.
package com.Passkalchannel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/* ---------- chat wallpaper (core/ui/components/MonogramWallpaper.kt) ---------- */

class WallpaperView(ctx: Context, private val s: Mg) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (paint.shader == null) paint.shader = BitmapShader(tile(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(s.surface)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    private fun tile(): Bitmap {
        val t = context.dp(96).coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(t, t * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val ink = alpha(s.onSurface, 0.045f)
        row(c, ink, 0f, 0f)
        row(c, ink, t.toFloat(), 0f)
        row(c, ink, t.toFloat(), t * 0.35f)
        row(c, ink, t.toFloat(), t * 0.35f - t)
        return bmp
    }

    private fun row(c: Canvas, ink: Int, y: Float, x: Float) {
        fun d(v: Float) = context.dpf(v)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; style = Paint.Style.FILL }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; style = Paint.Style.STROKE; strokeWidth = d(2f)
        }
        c.drawCircle(x + d(20f), y + d(24f), d(9f), fill)
        c.drawLine(x + d(48f), y + d(12f), x + d(68f), y + d(32f), line)
        c.drawLine(x + d(68f), y + d(12f), x + d(48f), y + d(32f), line)
        val r = RectF(x + d(12f), y + d(58f), x + d(42f), y + d(74f))
        c.drawRoundRect(r, d(8f), d(8f), line)
        c.drawCircle(x + d(70f), y + d(70f), d(3f), fill)
    }
}

/* ---------- message text + time (feature/dialog TextWithTimestampLayout) ---------- */

class TextWithTimeLayout(
    ctx: Context,
    val textView: TextView,
    val timeView: View,
) : ViewGroup(ctx) {
    private val gap = ctx.dp(8)
    private val stackedTop = ctx.dp(2)
    private var footerX = 0
    private var footerY = 0

    init {
        addView(textView, LayoutParams(WRAP, WRAP))
        addView(timeView, LayoutParams(WRAP, WRAP))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val maxW = if (mode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(widthMeasureSpec)
        val minW = if (mode == MeasureSpec.EXACTLY) maxW else 0
        timeView.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val tw = timeView.measuredWidth
        val th = timeView.measuredHeight
        textView.measure(
            if (maxW == Int.MAX_VALUE) MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            else MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val textW = textView.measuredWidth
        val textH = textView.measuredHeight
        val layout = textView.layout
        if (layout != null && layout.lineCount > 0) {
            val last = layout.lineCount - 1
            val lastBottom = ceil(layout.getLineBottom(last).toFloat()).toInt() + textView.paddingTop
            val fy = (lastBottom - th).coerceIn(0, max(textH - th, 0))
            val rtl = layout.getParagraphDirection(last) == android.text.Layout.DIR_RIGHT_TO_LEFT
            if (rtl) {
                val fx = floor(layout.getLineLeft(last)).toInt() + textView.paddingLeft - gap - tw
                if (fx >= 0) {
                    place(max(max(textW, fx + tw), minW), max(textH, fy + th), fx, fy, maxW, heightMeasureSpec)
                    return
                }
            } else {
                val minX = ceil(layout.getLineRight(last)).toInt() + textView.paddingLeft + gap
                val w = max(max(textW, minX + tw), minW)
                val fx = max(minX, w - tw)
                if (fx + tw <= maxW) {
                    place(max(w, fx + tw), max(textH, fy + th), fx, fy, maxW, heightMeasureSpec)
                    return
                }
            }
        }
        val w = max(max(textW, tw), minW)
        place(w, textH + stackedTop + th, w - tw, textH + stackedTop, maxW, heightMeasureSpec)
    }

    private fun place(w: Int, h: Int, fx: Int, fy: Int, maxW: Int, hSpec: Int) {
        footerX = fx
        footerY = fy
        setMeasuredDimension(min(w, maxW), resolveSize(h, hSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        textView.layout(0, 0, textView.measuredWidth, textView.measuredHeight)
        timeView.layout(footerX, footerY, footerX + timeView.measuredWidth, footerY + timeView.measuredHeight)
    }
}

/** One incoming channel post: MessageBubble (18dp corners, 324dp max) + ReactionBar. */
class PostRow(
    ctx: Context,
    s: Mg,
    val post: Post,
    joinsOlder: Boolean,
    joinsNewer: Boolean,
    /** Your own channel: a delete button sits next to the bubble. */
    onDelete: (() -> Unit)? = null,
) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        setPadding(ctx.dp(10), if (joinsOlder) 0 else ctx.dp(6), ctx.dp(10), 0)
        val rtl = ctx.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL

        val big = ctx.dpf(18f)
        // Incoming: topStart joins above, bottomStart is the tail (2dp) or joins below (4dp).
        val topStart = if (joinsOlder) ctx.dpf(4f) else big
        val bottomStart = if (joinsNewer) ctx.dpf(4f) else ctx.dpf(2f)
        val tl = if (rtl) big else topStart
        val tr = if (rtl) topStart else big
        val bl = if (rtl) big else bottomStart
        val br = if (rtl) bottomStart else big

        val screen = ctx.resources.displayMetrics.widthPixels
        val side = if (onDelete != null) ctx.dp(40) else 0
        val maxW = min(ctx.dp(324), screen - ctx.dp(20) - ctx.dp(48) - side).coerceAtLeast(ctx.dp(168))
        val textColor = s.onSurface
        val metaColor = alpha(textColor, 0.72f)
        val hasText = post.text.isNotBlank()
        val image = post.imagePath?.let { path -> Images.aspect(path)?.let { path to it } }
        val photo = post.photo ?: if (post.imagePath != null && image == null) {
            intArrayOf(s.surfaceContainerHighest, s.surfaceContainerHigh)
        } else {
            null
        }
        val line = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.BOTTOM
        }

        val bubble = LinearLayout(ctx).apply { orientation = VERTICAL }
        bubble.background = rounded(s.surfaceContainerHigh, tl, tr, br, bl)

        if (photo != null || image != null) {
            // Photo frame (Monogram photoDisplaySize): up to 324dp wide, 320dp tall, never under 168dp.
            // maxDp is guarded so a narrow window can never produce an empty range.
            val density = ctx.resources.displayMetrics.density
            val maxDp = (maxW / density).coerceAtLeast(168f)
            val aspect = (image?.second ?: post.photoAspect).coerceIn(0.4f, 2.5f)
            var w = maxDp
            var h = w / aspect
            if (h > 320f) { h = 320f; w = h * aspect }
            if (w < 168f) { w = 168f; h = min(w / aspect, 320f) }
            if (h < 168f) { h = 168f; w = (h * aspect).coerceAtLeast(168f).coerceAtMost(maxDp) }
            val pw = ctx.dp(w)
            val ph = ctx.dp(h)
            val frame = FrameLayout(ctx)
            if (image != null) {
                // A real picture from the phone, clipped to the bubble's corners.
                val pic = RoundedImageView(ctx)
                if (hasText) pic.setCorners(tl, tr, 0f, 0f) else pic.setCorners(tl, tr, br, bl)
                pic.setBitmap(Images.load(image.first, max(pw, ph)))
                frame.addView(pic, flp(MATCH, MATCH))
            } else {
                frame.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, photo ?: intArrayOf(s.surfaceContainerHigh, s.surfaceContainerHigh)).apply {
                    cornerRadii = if (hasText) {
                        floatArrayOf(tl, tl, tr, tr, 0f, 0f, 0f, 0f)
                    } else {
                        floatArrayOf(tl, tl, tr, tr, br, br, bl, bl)
                    }
                }
            }
            if (!hasText) {
                // Media without caption: time on a dark chip over the picture.
                val meta = meta(ctx, post, Color.WHITE).apply {
                    background = rounded(alpha(Color.BLACK, 0.5f), ctx.dpf(6f))
                    setPadding(ctx.dp(6), ctx.dp(2), ctx.dp(6), ctx.dp(2))
                }
                frame.addView(meta, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply {
                    setMargins(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
                })
            }
            bubble.addView(frame, LayoutParams(pw, ph))
            if (hasText) {
                val content = textWithTime(ctx, post, textColor, metaColor)
                bubble.addView(content, LayoutParams(pw, WRAP))
                content.setPadding(ctx.dp(10), ctx.dp(4), ctx.dp(10), ctx.dp(7))
            }
            line.addView(bubble, LayoutParams(pw, WRAP))
        } else {
            val content = textWithTime(ctx, post, textColor, metaColor)
            content.setPadding(ctx.dp(10), ctx.dp(7), ctx.dp(10), ctx.dp(7))
            content.maxWidthPx = maxW
            bubble.addView(content, LayoutParams(WRAP, WRAP))
            line.addView(bubble, LayoutParams(WRAP, WRAP))
        }
        if (onDelete != null) {
            // Round button next to the bubble (where Telegram puts share): delete this post.
            val del = FrameLayout(ctx).apply {
                background = rippleRound(s.onSurface, ctx.dpf(16f), alpha(s.surfaceContainerHigh, 0.92f))
                isClickable = true
                contentDescription = Str.delete
                setOnClickListener { onDelete() }
            }
            del.addView(ctx.icon(R.drawable.ic_delete, s.onSurfaceVariant, 18), flp(ctx.dp(18), ctx.dp(18), Gravity.CENTER))
            line.addView(del, LayoutParams(ctx.dp(32), ctx.dp(32)).apply { marginStart = ctx.dp(8) })
        }
        addView(line, LayoutParams(WRAP, WRAP))

        if (post.reactions.isNotEmpty()) {
            val bar = LinearLayout(ctx).apply { orientation = HORIZONTAL }
            post.reactions.forEachIndexed { i, r ->
                bar.addView(ReactionChip(ctx, s, r), LayoutParams(WRAP, WRAP).apply {
                    if (i > 0) marginStart = ctx.dp(4)
                })
            }
            addView(bar, LayoutParams(WRAP, WRAP).apply {
                marginStart = ctx.dp(2)
                marginEnd = ctx.dp(2)
                topMargin = ctx.dp(2)
            })
        }
    }

    private fun meta(ctx: Context, post: Post, color: Int): LinearLayout {
        val r = ctx.row()
        if (post.edited) {
            r.addView(ctx.text(Str.edited, Ty.labelSmall, color))
            r.addView(View(ctx), LayoutParams(ctx.dp(3), 1))
        }
        r.addView(ctx.text(Fmt.messageTime(ctx, post.date), Ty.labelSmall, color))
        return r
    }

    private fun textWithTime(ctx: Context, post: Post, textColor: Int, metaColor: Int): PaddedTextWithTime {
        val body = ctx.text(post.text, Ty.bodyLarge, textColor)
        return PaddedTextWithTime(ctx, TextWithTimeLayout(ctx, body, meta(ctx, post, metaColor)))
    }
}

/** Puts bubble padding around TextWithTimeLayout and caps its width. */
class PaddedTextWithTime(ctx: Context, private val inner: TextWithTimeLayout) : FrameLayout(ctx) {
    var maxWidthPx = Int.MAX_VALUE

    init {
        addView(inner, LayoutParams(WRAP, WRAP))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val size = MeasureSpec.getSize(widthMeasureSpec)
        val cap = if (mode == MeasureSpec.UNSPECIFIED) maxWidthPx else min(size, maxWidthPx)
        val innerMax = (cap - paddingLeft - paddingRight).coerceAtLeast(0)
        val innerSpec = if (mode == MeasureSpec.EXACTLY) {
            MeasureSpec.makeMeasureSpec(innerMax, MeasureSpec.EXACTLY)
        } else {
            MeasureSpec.makeMeasureSpec(innerMax, MeasureSpec.AT_MOST)
        }
        inner.measure(innerSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val w = inner.measuredWidth + paddingLeft + paddingRight
        val h = inner.measuredHeight + paddingTop + paddingBottom
        setMeasuredDimension(if (mode == MeasureSpec.EXACTLY) size else w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        inner.layout(paddingLeft, paddingTop, paddingLeft + inner.measuredWidth, paddingTop + inner.measuredHeight)
    }
}

/** feature/dialog ReactionBar chip: 16dp corners, 10x5 padding, 18sp emoji + count. */
class ReactionChip(ctx: Context, private val s: Mg, private val r: Reaction) : LinearLayout(ctx) {
    private val count: TextView

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ctx.dp(10), ctx.dp(5), ctx.dp(10), ctx.dp(5))
        val emoji = TextView(ctx).apply {
            text = r.emoji
            style(MgType(18f, 18f, 400, 0f), s.onSurface)
        }
        addView(emoji)
        count = ctx.text("", Ty.labelMedium, s.onSurfaceVariant)
        addView(count, LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dp(4) })
        isClickable = true
        setOnClickListener {
            r.chosen = !r.chosen
            r.count += if (r.chosen) 1 else -1
            refresh()
        }
        refresh()
    }

    private fun refresh() {
        count.text = r.count.toString()
        count.visibility = if (r.count > 0) View.VISIBLE else View.GONE
        val bg = if (r.chosen) alpha(s.primary, 0.18f) else s.surfaceContainerHighest
        background = rippleRound(s.onSurface, context.dpf(16f), bg)
    }
}
