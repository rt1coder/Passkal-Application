// v35 Caption: one caption box for photos, albums and videos. It sits right above the keyboard, has our emoji
// (moving ones too) and a keyboard key to go back, and the same formatting as messages (bold, quote, code…).
// The formatting travels with the caption as one string (RichCap) through the photo / album / video queues.
package com.Passkalchannel

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.text.InputFilter
import android.text.Spanned
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.max

/** A caption and its formatting as one string: the text, then (if any) a NUL and the formatting (JSON). */
object RichCap {
    private const val SEP = '\u0000'

    fun pack(text: String, ents: String): String = if (ents.startsWith("[") && ents.length > 2) text + SEP + ents else text

    fun text(cap: String): String = cap.substringBefore(SEP)

    fun ents(cap: String): String = if (cap.indexOf(SEP) >= 0) cap.substringAfter(SEP) else ""

    /** What the box holds now: trimmed text + its formatting. */
    fun of(input: EditText): String {
        val raw = input.text?.toString().orEmpty()
        val t = raw.trim()
        if (t.isEmpty()) return ""
        val lead = raw.indexOf(t).coerceAtLeast(0)
        return pack(t, Ents.fromEditable(input.text, lead, t.length))
    }

    /** Puts a packed caption back into a box (with its formatting). */
    fun into(s: Mg, input: EditText, cap: String) {
        input.setText(text(cap))
        val e = ents(cap)
        if (e.isNotEmpty()) input.text?.let { Ents.applyToEditable(s, it, e) }
        input.setSelection(input.text?.length ?: 0)
    }
}

/**
 * Keeps the bottom of a full-screen window above the keyboard. Android 11+: the window draws edge to edge and
 * [root] is padded by the bars or the keyboard (whichever is taller). Older: the window resizes (adjustResize)
 * and only the bars are padded. [onIme] says when the keyboard comes and goes.
 */
object ImeAware {
    fun install(window: Window?, root: View, onIme: ((Boolean) -> Unit)? = null) {
        if (Build.VERSION.SDK_INT >= 30 && window != null) {
            window.setDecorFitsSystemWindows(false)
            var last = false
            root.setOnApplyWindowInsetsListener { v, ins ->
                val bars = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = ins.getInsets(WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, max(bars.bottom, ime.bottom))
                val shown = ins.isVisible(WindowInsets.Type.ime())
                if (shown != last) {
                    last = shown
                    onIme?.invoke(shown)
                }
                WindowInsets.CONSUMED
            }
        } else {
            var sysB = 0
            var sysL = 0
            var sysT = 0
            var sysR = 0
            var kb = 0
            fun pad() {
                root.setPadding(sysL, sysT, sysR, max(sysB, kb))
            }
            root.setOnApplyWindowInsetsListener { v, ins ->
                @Suppress("DEPRECATION")
                run {
                    sysL = ins.systemWindowInsetLeft
                    sysT = ins.systemWindowInsetTop
                    sysR = ins.systemWindowInsetRight
                    sysB = ins.systemWindowInsetBottom
                }
                pad()
                ins
            }
            var last = false
            val r = Rect()
            val loc = IntArray(2)
            root.viewTreeObserver.addOnGlobalLayoutListener {
                root.getWindowVisibleDisplayFrame(r)
                val full = root.rootView.height
                val shown = full > 0 && full - r.bottom > full * 0.15f
                root.getLocationOnScreen(loc)
                val over = if (shown) max(0, loc[1] + root.height - r.bottom) else 0
                if (over != kb) {
                    kb = over
                    pad()
                }
                if (onIme != null && shown != last) {
                    last = shown
                    onIme(shown)
                }
            }
        }
        root.requestApplyInsets()
    }
}

/**
 * The caption tools: formatting on selection, moving emoji kept whole, a length limit, and a smiley key that
 * swaps the keyboard for our emoji panel (then shows a keyboard key to go back). The panel is added at the end
 * of [panelHost] (a column right under the caption line), where the keyboard was.
 */
class CaptionKit(
    private val act: V3Activity,
    private val s: Mg,
    val input: EditText,
    private val panelHost: LinearLayout,
    private val max: Int,
    iconColor: Int,
) {
    private var panel: EmojiPanel? = null
    private val glyph = SvgIcon(act, EdIcons.SMILE, iconColor)
    private val imm get() = act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    /** Called with true while the person is writing (keyboard or emoji panel up). */
    var onWriting: ((Boolean) -> Unit)? = null

    val button: FrameLayout = FrameLayout(act).apply {
        isClickable = true
        contentDescription = Tx6.emojiButton
        background = ripple(iconColor, null, oval(iconColor))
        addView(glyph, flp(act.dp(24), act.dp(24), Gravity.CENTER))
        setOnClickListener { toggle() }
    }

    init {
        FormatMenu.attach(act, s, input)
        PkSpanCtx.guard(input)
        input.filters = arrayOf(InputFilter.LengthFilter(max))
        // Tapping the text while the emoji are open brings the keyboard back.
        input.setOnClickListener { if (panelShown()) showKeyboard() }
    }

    fun panelShown(): Boolean = panel?.visibility == View.VISIBLE

    fun toggle() = if (panelShown()) showKeyboard() else showPanel()

    private fun showPanel() {
        val p = panel ?: EmojiPanel(act, s, onEmoji = { insert(it) }, onDelete = { backspace() }).also {
            panel = it
            it.visibility = View.GONE
            panelHost.addView(it, LinearLayout.LayoutParams(MATCH, act.dp(280)))
        }
        input.requestFocus()
        imm.hideSoftInputFromWindow(input.windowToken, 0)
        glyph.set(Icons35.KEYBOARD)
        button.contentDescription = Tx35.capKeyboard
        input.postDelayed({
            p.refresh()
            p.visibility = View.VISIBLE
            onWriting?.invoke(true)
        }, 90)
    }

    fun showKeyboard() {
        panel?.visibility = View.GONE
        glyph.set(EdIcons.SMILE)
        button.contentDescription = Tx6.emojiButton
        input.requestFocus()
        imm.showSoftInput(input, 0)
    }

    /** Back / done: the panel goes (true if it was open). */
    fun hidePanel(): Boolean {
        if (!panelShown()) return false
        panel?.visibility = View.GONE
        glyph.set(EdIcons.SMILE)
        button.contentDescription = Tx6.emojiButton
        onWriting?.invoke(false)
        return true
    }

    private fun insert(e: String) {
        val t = input.text ?: return
        val a = minOf(input.selectionStart.coerceAtLeast(0), input.selectionEnd.coerceAtLeast(0))
        val b = maxOf(input.selectionStart.coerceAtLeast(0), input.selectionEnd.coerceAtLeast(0))
        val piece = if (PkStore.isId(e)) PkStore.fallback(e) else e
        if (t.length - (b - a) + piece.length > max) return
        t.replace(a, b, piece)
        if (PkStore.isId(e) && t.getSpans(0, t.length, PkSpan::class.java).size < 40) {
            t.setSpan(PkSpan(e, piece), a, a + piece.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun backspace() {
        input.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DEL))
        input.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DEL))
    }
}
