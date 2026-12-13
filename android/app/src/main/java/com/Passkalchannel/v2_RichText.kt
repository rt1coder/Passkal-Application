// Post text, done neatly: paragraphs with links / @mentions / #tags / `inline code`, ```code blocks```
// (monospace, simple colours, horizontal scroll, Copy button), Arabic + English search that ignores
// case, diacritics (tashkeel), tatweel and the different forms of alef / yaa / taa marbuta.
package com.Passkalchannel

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.max

/** Search helper: a normalised copy of a text and, for each of its characters, where it came from. */
object SearchText {
    class Folded(val text: String, val map: IntArray)

    private fun fold(c: Char): Char? = when (c) {
        in '\u064B'..'\u0652', '\u0670', '\u0640', '\u200C', '\u200D', '\u200E', '\u200F' -> null // tashkeel, tatweel, invisible marks
        'أ', 'إ', 'آ', 'ٱ' -> 'ا'
        'ى' -> 'ي'
        'ئ' -> 'ي'
        'ؤ' -> 'و'
        'ة' -> 'ه'
        'ک' -> 'ك'
        'ی' -> 'ي'
        in '٠'..'٩' -> '0' + (c - '٠')
        in '۰'..'۹' -> '0' + (c - '۰')
        else -> c.lowercaseChar()
    }

    fun fold(s: CharSequence): Folded {
        val sb = StringBuilder(s.length)
        val map = IntArray(s.length)
        var n = 0
        for (i in 0 until s.length) {
            val f = fold(s[i]) ?: continue
            sb.append(f)
            map[n++] = i
        }
        return Folded(sb.toString(), map.copyOf(n))
    }

    fun key(query: String): String = fold(query.trim()).text

    /** Ranges (start, end) in the original text that match [key]. */
    fun find(text: CharSequence, key: String): List<IntArray> {
        if (key.isEmpty()) return emptyList()
        val f = fold(text)
        val out = ArrayList<IntArray>()
        var from = 0
        while (true) {
            val i = f.text.indexOf(key, from)
            if (i < 0) break
            val start = f.map[i]
            val end = f.map[i + key.length - 1] + 1
            out.add(intArrayOf(start, end))
            from = i + key.length
        }
        return out
    }
}

/** Better demo texts (code in ``` blocks, a link) and the real text for your own posts. */
object DemoText {
    private val texts = mapOf(
        (2001L to 1) to "Tip: use `buildList { }` when you need to fill a list step by step.\n\n```kotlin\nval odd = buildList {\n    for (i in 1..9) if (i % 2 == 1) add(i)\n}\nprintln(odd) // [1, 3, 5, 7, 9]\n```",
        (2001L to 3) to "Read more in the release notes 👇\nhttps://kotlinlang.org/docs/whatsnew20.html",
        (2002L to 2) to "Compose tip: `remember { }` keeps a value across recompositions, `rememberSaveable { }` also survives rotation.\n\n```kotlin\nvar count by rememberSaveable { mutableStateOf(0) }\nButton(onClick = { count++ }) {\n    Text(\"Clicked \$count times\")\n}\n```",
        (2003L to 1) to "نصيحة اليوم: اكتب الكود كأن الشخص الذي سيصونه يعرف عنوانك 😄\n#نصيحة",
        (2004L to 1) to "Swap two variables without a temp:\n\n```python\na, b = 1, 2\na, b = b, a\nprint(a, b)  # 2 1\n```",
        (2004L to 2) to "f-strings can do math and formatting:\n\n```python\nprice = 19.99\nprint(f\"{price * 1.15:.2f}\")  # 22.99\n```",
        (2005L to 1) to "Undo the last commit but keep the changes:\n\n```bash\ngit reset --soft HEAD~1\n```\n#git",
        (2006L to 1) to "CSS: لتوسيط عنصر بسهولة استخدم\n\n```css\n.box {\n  display: grid;\n  place-items: center;\n}\n```",
    )

    fun of(ch: Channel, post: Post): String = if (ch.owned) post.text else texts[ch.id to post.id] ?: post.text
}

sealed class TextBlock {
    class Para(val text: String, val ents: String = "") : TextBlock()
    class Code(val lang: String, val code: String) : TextBlock()
}

object RichText {
    private val fence = Regex("```([A-Za-z0-9_+#-]*)[ \\t]*\\n?([\\s\\S]*?)```")
    private val tokens = Regex("`[^`\\n]+`|https?://[^\\s]+|www\\.[^\\s]+|t\\.me/[^\\s]+|#[\\p{L}0-9_]+")

    fun blocks(text: String): List<TextBlock> {
        val out = ArrayList<TextBlock>()
        var last = 0
        fence.findAll(text).forEach { m ->
            val before = text.substring(last, m.range.first).trim('\n')
            if (before.isNotBlank()) out.addAll(CodeSniff.split(before))
            val code = m.groupValues[2].trimEnd('\n', ' ')
            out.add(TextBlock.Code(m.groupValues[1].ifEmpty { CodeSniff.guess(code) }, code))
            last = m.range.last + 1
        }
        val rest = text.substring(last).trim('\n')
        // Code written without ``` is found too (clear code only, three lines or more).
        if (rest.isNotBlank()) out.addAll(CodeSniff.split(rest))
        return out
    }

    /** Plain text for copying (no ``` marks). */
    fun plain(text: String): String = blocks(text).joinToString("\n\n") {
        when (it) {
            is TextBlock.Para -> it.text.replace("`", "")
            is TextBlock.Code -> it.code
        }
    }

    fun codes(text: String): List<String> = blocks(text).filterIsInstance<TextBlock.Code>().map { it.code }

    /** Paragraph with coloured links, mentions, tags and monospace `code`. */
    fun paragraph(ctx: Context, s: Mg, text: String): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        var last = 0
        tokens.findAll(text).forEach { m ->
            sb.append(text, last, m.range.first)
            val t = m.value
            val start = sb.length
            if (t.startsWith("`")) {
                sb.append(t.substring(1, t.length - 1))
                sb.setSpan(TypefaceSpan("monospace"), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(BackgroundColorSpan(alpha(s.onSurface, 0.08f)), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(ForegroundColorSpan(s.tertiary), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else {
                // Keep sentence marks after a link out of it.
                val clean = if (t.startsWith("http") || t.startsWith("www") || t.startsWith("t.me")) t.trimEnd('.', ',', ')', '!', '?', '؟', '،') else t
                sb.append(clean)
                val end = sb.length
                sb.setSpan(ForegroundColorSpan(s.primary), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (clean.startsWith("http") || clean.startsWith("www") || clean.startsWith("t.me")) {
                    val url = if (clean.startsWith("http")) clean else "https://$clean"
                    sb.setSpan(object : ClickableSpan() {
                        override fun onClick(widget: View) {
                            try {
                                widget.context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            } catch (e: Throwable) { Watch.caught(e, "v2_RichText.kt:152");
                            }
                        }

                        override fun updateDrawState(ds: TextPaint) {
                            ds.color = s.primary
                            ds.isUnderlineText = false
                        }
                    }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                if (clean.length < t.length) sb.append(t.substring(clean.length))
            }
            last = m.range.last + 1
        }
        sb.append(text, last, text.length)
        return sb
    }

    /** Colours for code (see [Highlight]). */
    fun code(s: Mg, lang: String, code: String): SpannableStringBuilder = Highlight.paint(s, lang, code)

    @Suppress("unused")
    private fun oldCode(s: Mg, lang: String, code: String): SpannableStringBuilder {
        val sb = SpannableStringBuilder(code)
        val kw = when (lang.lowercase(Locale.US)) {
            "kotlin", "kt" -> "val|var|fun|for|in|if|else|when|return|class|object|by|is|as|null|true|false|while|import|package"
            "python", "py" -> "def|for|in|if|elif|else|return|class|import|from|as|None|True|False|while|print|lambda|and|or|not"
            "css" -> "display|grid|flex|center|place-items|justify-content|align-items|margin|padding|color|background"
            "bash", "sh", "shell" -> "git|cd|ls|echo|sudo|rm|mv|cp|npm|pip|reset|commit|push|pull|merge|branch|checkout"
            "js", "javascript", "ts" -> "const|let|var|function|return|if|else|for|of|in|class|new|null|true|false|await|async|import|export"
            else -> "val|var|fun|def|const|let|return|if|else|for|while|class|import|true|false|null"
        }
        fun paint(re: Regex, color: Int, bold: Boolean = false) {
            re.findAll(code).forEach {
                sb.setSpan(ForegroundColorSpan(color), it.range.first, it.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (bold) sb.setSpan(StyleSpan(Typeface.BOLD), it.range.first, it.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        paint(Regex("(?<![\\w-])($kw)(?![\\w-])"), s.primary, true)
        paint(Regex("\\b\\d+(\\.\\d+)?\\b"), s.tertiary)
        paint(Regex("\"[^\"\\n]*\"|'[^'\\n]*'"), alpha(s.tertiary, 0.95f))
        paint(Regex("(//|#)[^\\n]*"), alpha(s.onSurfaceVariant, 0.8f))
        return sb
    }
}

/** Lets taps on links inside a TextView work, while every other touch goes to the bubble (long press). */
class LinkTouch : View.OnTouchListener {
    private var pressed: ClickableSpan? = null

    override fun onTouch(v: View, e: MotionEvent): Boolean {
        val tv = v as? TextView ?: return false
        val text = tv.text as? Spanned ?: return false
        val layout = tv.layout ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = (e.x - tv.totalPaddingLeft + tv.scrollX).toInt()
                val y = (e.y - tv.totalPaddingTop + tv.scrollY).toInt()
                val line = layout.getLineForVertical(y)
                if (x < layout.getLineLeft(line) || x > layout.getLineRight(line)) return false
                val off = layout.getOffsetForHorizontal(line, x.toFloat())
                // A spoiler already shown is plain text again (the tap goes to the bubble).
                pressed = text.getSpans(off, off, ClickableSpan::class.java).firstOrNull { !(it is SpoilerSpan && it.revealed) }
                return pressed != null
            }
            MotionEvent.ACTION_UP -> {
                val p = pressed
                pressed = null
                if (p != null) {
                    p.onClick(tv)
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> pressed = null
        }
        return pressed != null
    }
}

/** ```code``` block: language + Copy on top, monospace text that scrolls sideways, always left-to-right. */
class CodeBlockView(ctx: Context, s: Mg, lang: String, val code: String, onCopy: (String) -> Unit) : LinearLayout(ctx) {
    val textView: TextView
    val base: CharSequence

    init {
        orientation = VERTICAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        background = rounded(alpha(s.onSurface, if (s.dark) 0.10f else 0.06f), ctx.dpf(12f))
        val head = ctx.row().apply { setPadding(ctx.dp(12), 0, ctx.dp(2), 0) }
        head.addView(ctx.text(Highlight.label(lang), Ty.labelMedium, s.primary, 1), lp(0, WRAP, 1f))
        val copy = ctx.row().apply {
            background = rippleRound(s.onSurface, ctx.dpf(14f))
            setPadding(ctx.dp(8), 0, ctx.dp(10), 0)
            isClickable = true
            contentDescription = Txt.copyCode
            setOnClickListener { onCopy(code) }
        }
        copy.addView(ctx.icon(R.drawable.ic_content_copy, s.onSurfaceVariant, 16))
        copy.addView(ctx.text(Txt.copy, Ty.labelMedium, s.onSurfaceVariant, 1), lp(WRAP, WRAP).apply { marginStart = ctx.dp(4) })
        head.addView(copy, lp(WRAP, ctx.dp(32)))
        addView(head, lp(MATCH, ctx.dp(34)))
        addView(View(ctx).apply { setBackgroundColor(alpha(s.onSurface, 0.08f)) }, lp(MATCH, ctx.dp(1)))
        base = RichText.code(s, lang, code)
        textView = TextView(ctx).apply {
            text = base
            style(MgType(13f, 19f, 400, 0f), s.onSurface)
            typeface = Typeface.MONOSPACE
            textDirection = TEXT_DIRECTION_LTR
            setHorizontallyScrolling(true)
            setPadding(ctx.dp(12), ctx.dp(8), ctx.dp(12), ctx.dp(10))
        }
        val hs = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(textView, FrameLayout.LayoutParams(WRAP, WRAP))
        }
        addView(hs, lp(MATCH, WRAP))
    }
}

/** Lines children up and wraps them to the next row (reaction chips). Follows RTL. */
class FlowLayout(ctx: Context, private val gapPx: Int) : ViewGroup(ctx) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxW = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE
        else MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var lineH = 0
        var widest = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            c.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + c.measuredWidth > maxW) {
                y += lineH + gapPx
                x = 0
                lineH = 0
            }
            x += c.measuredWidth + gapPx
            lineH = max(lineH, c.measuredHeight)
            widest = max(widest, x - gapPx)
        }
        setMeasuredDimension(
            resolveSize(widest + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(y + lineH + paddingTop + paddingBottom, heightMeasureSpec),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val maxW = r - l - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var lineH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            if (x > 0 && x + c.measuredWidth > maxW) {
                y += lineH + gapPx
                x = 0
                lineH = 0
            }
            val left = if (rtl) r - l - paddingRight - x - c.measuredWidth else paddingLeft + x
            c.layout(left, paddingTop + y, left + c.measuredWidth, paddingTop + y + c.measuredHeight)
            x += c.measuredWidth + gapPx
            lineH = max(lineH, c.measuredHeight)
        }
    }
}
