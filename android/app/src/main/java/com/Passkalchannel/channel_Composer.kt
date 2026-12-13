// Write bar for your own channels (Monogram ChatComposerLayout, Material style):
// surfaceContainer bar, 16dp field with a photo button, 48dp send button (primary when ready).
package com.Passkalchannel

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

class ChannelComposer(
    ctx: Context,
    private val s: Mg,
    private val onPickPhoto: () -> Unit,
    private val onSend: (text: String, imagePath: String?) -> Unit,
) : LinearLayout(ctx) {
    private val attachment = ctx.row()
    private val thumb = RoundedImageView(ctx)
    private val input = EditText(ctx)
    private val send = FrameLayout(ctx)
    private val sendIcon = ImageView(ctx)
    private var imagePath: String? = null
    private var sendColor = 0
    private var ready = false

    init {
        orientation = VERTICAL
        setBackgroundColor(s.surfaceContainer)
        setPadding(ctx.dp(8), ctx.dp(4), ctx.dp(8), ctx.dp(6))

        // Attachment context (like WriteBarContext): thumbnail, "Photo", remove.
        attachment.visibility = View.GONE
        attachment.setPadding(ctx.dp(8), 0, 0, 0)
        thumb.setCorners(ctx.dpf(8f), ctx.dpf(8f), ctx.dpf(8f), ctx.dpf(8f))
        attachment.addView(thumb, lp(ctx.dp(32), ctx.dp(32)))
        attachment.addView(ctx.text(Str.attachPhoto, Ty.labelLarge, s.primary), lp(0, WRAP, 1f).apply {
            marginStart = ctx.dp(12)
        })
        val remove = ctx.iconButton(R.drawable.ic_close, s.onSurfaceVariant, Str.removeAttachment) { setAttachment(null) }
        remove.layoutParams = lp(ctx.dp(40), ctx.dp(40))
        attachment.addView(remove)
        addView(attachment, lp(MATCH, WRAP).apply { bottomMargin = ctx.dp(4) })

        val line = ctx.row().apply { gravity = Gravity.BOTTOM }
        val field = ctx.row().apply {
            gravity = Gravity.BOTTOM
            background = rounded(s.surfaceContainerHighest, ctx.dpf(16f))
            minimumHeight = ctx.dp(48)
        }
        field.addView(ctx.iconButton(R.drawable.ic_photo_library, s.onSurfaceVariant, Str.attachPhoto) { onPickPhoto() })
        input.hint = Str.message
        input.style(Ty.bodyLarge, s.onSurface)
        input.setHintTextColor(s.onSurfaceVariant)
        input.background = null
        input.setPadding(ctx.dp(2), ctx.dp(12), ctx.dp(12), ctx.dp(12))
        input.maxLines = 6
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.highlightColor = alpha(s.primary, 0.4f)
        if (Build.VERSION.SDK_INT >= 29) {
            input.textCursorDrawable = rounded(s.primary, 0f).apply { setSize(ctx.dp(2), ctx.dp(24)) }
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) = refresh()
        })
        field.addView(input, lp(0, WRAP, 1f))
        line.addView(field, lp(0, WRAP, 1f))

        send.contentDescription = Str.send
        sendIcon.setImageResource(R.drawable.ic_send)
        send.addView(sendIcon, flp(ctx.dp(24), ctx.dp(24), Gravity.CENTER))
        send.setOnClickListener { if (ready) submit() }
        line.addView(send, lp(ctx.dp(48), ctx.dp(48)).apply { marginStart = ctx.dp(2) })
        addView(line, lp(MATCH, WRAP))
        sendColor = s.surfaceContainerHighest
        paintSend()
        refresh()
    }

    fun setAttachment(path: String?) {
        val old = imagePath
        if (old != null && old != path) Images.delete(old)
        imagePath = path
        if (path == null) {
            attachment.visibility = View.GONE
        } else {
            thumb.setBitmap(Images.load(path, context.dp(64)))
            attachment.alpha = 0f
            attachment.visibility = View.VISIBLE
            attachment.fadeTo(1f, 180)
        }
        refresh()
    }

    private fun submit() {
        val text = input.text.toString().trim()
        val path = imagePath
        imagePath = null
        attachment.visibility = View.GONE
        input.setText("")
        onSend(text, path)
    }

    private fun refresh() {
        val now = input.text.toString().isNotBlank() || imagePath != null
        if (now == ready) return
        ready = now
        val from = sendColor
        val to = if (now) s.primary else s.surfaceContainerHighest
        ValueAnimator.ofObject(ArgbEvaluator(), from, to).apply {
            duration = 180
            addUpdateListener {
                sendColor = it.animatedValue as Int
                paintSend()
            }
            start()
        }
        sendIcon.imageTintList = ColorStateList.valueOf(if (now) s.onPrimary else s.onSurfaceVariant)
        send.isClickable = now
    }

    private fun paintSend() {
        send.background = rippleRound(s.onPrimary, context.dpf(16f), sendColor)
        if (!ready) sendIcon.imageTintList = ColorStateList.valueOf(s.onSurfaceVariant)
    }
}
