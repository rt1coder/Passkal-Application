// One channel row in the home list (Monogram ChatRows) + the name/marks row.
package com.Passkalchannel

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max

/**
 * One dialog row: ChatRowMetrics (72dp, 56dp avatar, 16dp rounded press area).
 * Long press starts selection; a selected row is a surfaceContainerHighest 16dp card with a check badge.
 */
class ChannelRow(
    ctx: Context,
    private val s: Mg,
    val channel: Channel,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) : LinearLayout(ctx) {
    private val avatar = AvatarView(ctx, channel.title, 56, channel.photoPath)
    private var selectedNow = false

    init {
        val ch = channel
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply {
            setMargins(ctx.dp(8), ctx.dp(2), ctx.dp(8), ctx.dp(2))
        }
        minimumHeight = ctx.dp(72 - 4)
        background = rippleRound(s.onSurface, ctx.dpf(16f))
        setPadding(ctx.dp(8), ctx.dp(6), ctx.dp(8), ctx.dp(6))
        isClickable = true
        setOnClickListener { onClick() }
        setOnLongClickListener { onLongClick(); true }

        addView(avatar)
        addView(View(ctx), LinearLayout.LayoutParams(ctx.dp(12), 1))

        val loud = ch.unread > 0 && !ch.muted
        val middle = ctx.column()

        // Title line: name, verified check, muted bell (16dp marks, lifted 3dp, 4dp gap).
        val title = ctx.text(ch.title, if (loud) Ty.titleMediumEmph else Ty.titleMedium, s.onSurface, 1)
        val marks = mutableListOf<View>()
        if (ch.verified) marks += OfficialBadge(ctx).apply { layoutParams = LinearLayout.LayoutParams(ctx.dp(16), ctx.dp(16)); translationY = -ctx.dpf(3f) }
        if (ch.muted) marks += ctx.icon(R.drawable.ic_notifications_off, s.onSurfaceVariant, 16).apply { translationY = -ctx.dpf(3f) }
        val titleLine = TitleRow(ctx, title, marks, ctx.dp(4)).apply { minimumHeight = ctx.dp(24) }
        middle.addView(titleLine, LinearLayout.LayoutParams(MATCH, WRAP))

        // Preview line.
        val body = if (loud) s.onSurface else s.onSurfaceVariant
        val preview = ctx.row().apply { minimumHeight = ctx.dp(20) }
        val post = ch.last
        val hasPicture = post != null && (post.photo != null || post.imagePath != null)
        if (hasPicture) {
            preview.addView(ctx.icon(R.drawable.ic_image, body, 16).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = ctx.dp(6)
            })
        }
        val previewText = when {
            post == null -> Str.channelCreated
            post.text.isNotBlank() -> post.text
            hasPicture -> Str.photo
            else -> ""
        }.replace('\n', ' ')
        preview.addView(ctx.text(previewText, Ty.bodyMedium, body, 1), LinearLayout.LayoutParams(0, WRAP, 1f))
        middle.addView(preview, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = ctx.dp(2) })
        addView(middle, LinearLayout.LayoutParams(0, WRAP, 1f))

        addView(View(ctx), LinearLayout.LayoutParams(ctx.dp(8), 1))

        // Trailing column: time (or pinned chip) and unread badge.
        val trailing = ctx.column().apply { gravity = Gravity.END }
        val timeLine = ctx.row().apply { minimumHeight = ctx.dp(24); gravity = Gravity.CENTER_VERTICAL or Gravity.END }
        val time = Fmt.chatTime(ch.lastDate)
        if (ch.pinned) {
            val chip = ctx.row().apply {
                background = rounded(s.secondaryContainer, ctx.dpf(8f))
                setPadding(ctx.dp(6), ctx.dp(2), ctx.dp(6), ctx.dp(2))
            }
            chip.addView(ctx.icon(R.drawable.ic_push_pin, s.onSecondaryContainer, 12))
            chip.addView(ctx.text(time, Ty.labelSmall, s.onSecondaryContainer, 1),
                LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dp(3) })
            timeLine.addView(chip)
        } else {
            timeLine.addView(ctx.text(time, Ty.labelSmall, s.onSurfaceVariant, 1))
        }
        trailing.addView(timeLine, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.END })
        if (ch.unread > 0) {
            val label = if (ch.unread > 999) "999+" else ch.unread.toString()
            val badge = ctx.text(label, Ty.labelMedium, if (ch.muted) s.onSurfaceVariant else s.onPrimary).apply {
                gravity = Gravity.CENTER
                background = rounded(if (ch.muted) s.surfaceVariant else s.primary, ctx.dpf(100f))
                setPadding(ctx.dp(7), ctx.dp(2), ctx.dp(7), ctx.dp(2))
                minWidth = ctx.dp(20)
            }
            trailing.addView(badge, LinearLayout.LayoutParams(WRAP, WRAP).apply {
                gravity = Gravity.END
                topMargin = ctx.dp(6)
            })
        }
        addView(trailing, LinearLayout.LayoutParams(WRAP, WRAP))
    }

    /** Selection look: card background + check badge on the avatar. */
    fun setSelectedRow(value: Boolean, animate: Boolean) {
        if (value == selectedNow && animate) return
        selectedNow = value
        val r = context.dpf(16f)
        background = if (value) {
            rippleRound(s.onSurface, r, s.surfaceContainerHighest)
        } else {
            rippleRound(s.onSurface, r)
        }
        avatar.setChecked(value, s.primary, if (value) s.surfaceContainerHighest else s.surface, animate)
    }
}

/**
 * Name followed by small marks (verified, muted). The name ellipsizes but the marks always stay
 * right after it, like Compose's weight(1f, fill = false).
 */
class TitleRow(ctx: Context, private val title: TextView, private val marks: List<View>, private val gapPx: Int) :
    ViewGroup(ctx) {
    init {
        addView(title, LayoutParams(WRAP, WRAP))
        marks.forEach { addView(it, LayoutParams(it.layoutParams.width, it.layoutParams.height)) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val avail = MeasureSpec.getSize(widthMeasureSpec)
        var marksW = 0
        var h = suggestedMinimumHeight
        marks.forEach {
            it.measure(
                MeasureSpec.makeMeasureSpec(it.layoutParams.width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(it.layoutParams.height, MeasureSpec.EXACTLY),
            )
            marksW += it.measuredWidth + gapPx
            h = max(h, it.measuredHeight)
        }
        title.measure(
            MeasureSpec.makeMeasureSpec((avail - marksW).coerceAtLeast(0), MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        h = max(h, title.measuredHeight)
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) avail else title.measuredWidth + marksW
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val width = r - l
        val height = b - t
        var x = 0
        fun put(v: View, w: Int) {
            val top = (height - v.measuredHeight) / 2
            val left = if (rtl) width - x - w else x
            v.layout(left, top, left + w, top + v.measuredHeight)
        }
        put(title, title.measuredWidth)
        x += title.measuredWidth
        marks.forEach {
            x += gapPx
            put(it, it.measuredWidth)
            x += it.measuredWidth
        }
    }
}
