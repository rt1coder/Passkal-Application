// Login inputs: Material 3 outlined text field (floating label, 20dp corners) and the key card.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Outlined text field like Monogram's OutlinedTextField (shapes.large = 20dp). */
class MgTextField(
    ctx: Context,
    private val s: Mg,
    labelText: String,
    multiLine: Boolean = false,
    monospace: Boolean = false,
) : FrameLayout(ctx) {
    val input = EditText(ctx)
    private val box = FrameLayout(ctx)
    private val label = TextView(ctx)
    private var floated = 0f
    private var error = false
    var onChange: ((String) -> Unit)? = null
    var onDone: (() -> Unit)? = null

    val value: String get() = input.text.toString()

    init {
        clipChildren = false
        // The box starts 8dp down so the floating label can sit on its top edge.
        addView(box, flp(MATCH, WRAP).apply { topMargin = ctx.dp(8) })
        box.minimumHeight = ctx.dp(56)

        input.style(Ty.bodyLarge, s.onSurface)
        if (monospace) {
            input.typeface = Typeface.MONOSPACE
            input.setLineSpacing(0f, 1.18f)
        }
        input.background = null
        input.setPadding(ctx.dp(16), ctx.dp(16), ctx.dp(16), ctx.dp(16))
        input.minHeight = ctx.dp(56)
        input.highlightColor = alpha(s.primary, 0.4f)
        if (multiLine) {
            input.isSingleLine = false
            input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            input.maxLines = 5
        } else {
            input.isSingleLine = true
            input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            input.imeOptions = EditorInfo.IME_ACTION_NEXT
        }
        if (Build.VERSION.SDK_INT >= 29) {
            input.textCursorDrawable = rounded(s.primary, 0f).apply { setSize(ctx.dp(2), ctx.dp(24)) }
        }
        box.addView(input, flp(MATCH, WRAP))

        label.text = labelText
        label.style(Ty.bodyLarge, s.onSurfaceVariant)
        label.setBackgroundColor(s.surface)
        label.setPadding(ctx.dp(4), 0, ctx.dp(4), 0)
        label.pivotX = 0f
        addView(label, flp(WRAP, WRAP))

        input.setOnFocusChangeListener { _, _ -> refresh(true) }
        input.setOnEditorActionListener { _, _, _ ->
            val handler = onDone
            if (handler != null) { handler(); true } else false
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) {
                refresh(true)
                onChange?.invoke(e?.toString().orEmpty())
            }
        })
        post { refresh(false) }
    }

    fun setText(value: String) {
        input.setText(value)
        input.setSelection(input.text.length)
    }

    fun setError(value: Boolean) {
        if (error == value) return
        error = value
        refresh(false)
    }

    fun setImeDone() {
        input.imeOptions = EditorInfo.IME_ACTION_DONE
    }

    fun focus() {
        input.requestFocus()
        postDelayed({
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }, 200)
    }

    private fun refresh(animate: Boolean) {
        val focused = input.hasFocus()
        val empty = input.text.isEmpty()
        val accent = if (error) s.error else s.primary
        box.background = when {
            focused || error -> stroke(context.dpf(20f), context.dp(2), accent)
            else -> stroke(context.dpf(20f), context.dp(1), s.outline)
        }
        label.setTextColor(if (focused || error) accent else s.onSurfaceVariant)
        val target = if (focused || !empty) 1f else 0f
        if (!animate || width == 0) {
            floated = target
            placeLabel()
        } else if (target != floated) {
            ValueAnimator.ofFloat(floated, target).apply {
                duration = 150
                addUpdateListener { floated = it.animatedValue as Float; placeLabel() }
                start()
            }
        }
    }

    /** 0 = resting inside the field, 1 = floating on the top border (16sp -> 12sp). */
    private fun placeLabel() {
        val scale = 1f - 0.25f * floated
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        label.pivotX = if (rtl) label.width.toFloat() else 0f
        label.pivotY = label.height / 2f
        label.scaleX = scale
        label.scaleY = scale
        val x = context.dpf(16f) - context.dpf(4f)
        label.translationX = if (rtl) -x else x
        val restCenter = context.dpf(8f + 28f)
        val floatCenter = context.dpf(8f)
        label.translationY = restCenter + (floatCenter - restCenter) * floated - label.height / 2f
    }
}

/** The key in a 20dp card (surfaceContainerHighest), monospace, 4 lines. Tap = copy. */
class KeyCard(ctx: Context, private val s: Mg, onTap: () -> Unit) : LinearLayout(ctx) {
    private val keyText = TextView(ctx)

    init {
        orientation = VERTICAL
        background = rippleRound(s.onSurface, ctx.dpf(20f), s.surfaceContainerHighest)
        setPadding(ctx.dp(20), ctx.dp(16), ctx.dp(20), ctx.dp(18))
        isClickable = true
        setOnClickListener { onTap() }

        val head = ctx.row()
        head.addView(ctx.icon(R.drawable.ic_vpn_key, s.primary, 18))
        head.addView(ctx.text(Str.yourKey, Ty.labelLarge, s.onSurfaceVariant), lp(0, WRAP, 1f).apply {
            marginStart = ctx.dp(8)
        })
        head.addView(ctx.icon(R.drawable.ic_content_copy, s.onSurfaceVariant, 18))
        addView(head, lp(MATCH, WRAP))

        keyText.style(MgType(16f, 26f, 500, 0f), s.onSurface)
        keyText.typeface = Typeface.MONOSPACE
        keyText.setLineSpacing(0f, 1.18f)
        keyText.gravity = Gravity.CENTER
        keyText.layoutDirection = View.LAYOUT_DIRECTION_LTR
        keyText.textDirection = View.TEXT_DIRECTION_LTR
        addView(keyText, lp(MATCH, WRAP).apply { topMargin = ctx.dp(12) })
    }

    fun setKey(key: String) {
        keyText.text = PasskalKey.grouped(key)
    }
}
