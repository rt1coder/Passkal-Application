// v11: bans (signed out at once), Passkal links that open inside the app, text formatting
// (bold / animated spoiler / https link), the ad at the top of every channel, the privacy policy
// page, and the "deleted channel" screens. Everything here is decided by the server; the phone
// only shows it (nothing on the phone is trusted).
package com.Passkalchannel

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.view.ActionMode
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.Window
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.sin
import org.json.JSONArray
import org.json.JSONObject

/* ======================================================================================
 * Bans
 * ====================================================================================== */

/**
 * The server said "banned": this account is signed out at once and the app goes back to the
 * start screen. Typing the key in again shows the red box with the ban message.
 */
object BanEnd {
    @Volatile private var handling = false

    fun banned(ctx: Context) {
        val app = ctx.applicationContext
        Handler(Looper.getMainLooper()).post {
            if (handling || !Session.loggedIn(app)) return@post
            handling = true
            Watch.warn("banned", "the server signed this account out")
            val uid = Session.key(app)
            Tokens.clear(app, uid)
            Session.logOut(app)
            Demo.reset()
            app.startActivity(Intent(app, V3LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            handling = false
        }
    }
}

/* ======================================================================================
 * passkal/name and passkal/+code links (open inside the app)
 * ====================================================================================== */

object InternalLink {
    private val rx = Regex(
        "^(?:(?:https?://)?(?:www\\.)?passkal(?:\\.com)?/|https?://passkal\\.cc\\.cd/c/|https?://passkalcom\\.web\\.app/c/|passkal://c/)@?(\\+[A-Za-z0-9]{8,32}|[A-Za-z][A-Za-z0-9_]{4,14})/?$",
        RegexOption.IGNORE_CASE,
    )

    /** A link's channel part ("name" / "+code") from outside the app (V18LinkActivity). */
    fun openPart(act: V3Activity, part: String) = open(act, PublicLink.HOST + "/" + part)

    private val joiningNow = HashSet<String>()

    fun matches(url: String): Boolean = rx.matches(url.trim())

    /** passkal/name → that public channel; passkal/+code → that private channel (preview, then Join). */
    fun open(act: V3Activity, url: String) {
        val part = rx.matchEntire(url.trim())?.groupValues?.get(1) ?: return
        val show = { found: Channel? ->
            if (found == null) {
                act.errorNote(Tx6.linkNothing)
            } else {
                val ch = Cloud.openable(act, found)
                ChannelGate.open(act, ch)
            }
        }
        if (part.startsWith("+")) {
            if (!joiningNow.add(part)) return
            val sh = PrivateJoinSheet(act, null, false, part) { found -> show(found) }
            sh.onClosed = { joiningNow.remove(part) }
            sh.show()
        } else {
            // v38: the official channel is in everyone's list (the web search never shows it): opened from there.
            if (part.equals("Passkal", true) || part.equals("ThePsskal", true) || part.equals("ThePasskal", true)) {
                Demo.channels.firstOrNull { it.official }?.let {
                    act.open(V3ChannelActivity::class.java, it.id)
                    return
                }
            }
            Demo.channels.firstOrNull { it.username.equals(part, ignoreCase = true) && it.removed.isEmpty() }?.let {
                act.open(V3ChannelActivity::class.java, it.id)
                return
            }
            Cloud.search(act, part) { list ->
                if (!act.isFinishing) show(list.firstOrNull { it.username.equals(part, ignoreCase = true) })
            }
        }
    }
}

/* ======================================================================================
 * Formatting: bold, spoiler (animated), link (https only, 30 characters at most)
 * ====================================================================================== */

/**
 * The formatting of one message, as the server keeps it: [{t:"b"|"s"|"l", o, n, u}].
 * o / n count UTF-16 characters, the same on the phone and on the server.
 */
object Ents {
    const val LINK_MAX = 150

    /**
     * t: b bold, i italic, u underline, x crossed out, c code, p code block (g = language), q quote,
     * s spoiler, l link (u), e Passkal animated emoji (i = x001…).
     */
    class E(val t: String, val o: Int, val n: Int, val u: String = "", val i: String = "", val g: String = "")

    private val TYPES = setOf("b", "i", "u", "x", "c", "p", "q", "s", "l", "e")

    fun parse(json: String): List<E> {
        if (!json.startsWith("[")) return emptyList()
        return try {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val t = o.optString("t")
                if (t !in TYPES) null else E(t, o.optInt("o", -1), o.optInt("n", 0), o.optString("u"), o.optString("i"), o.optString("g"))
            }
        } catch (e: Throwable) { Watch.caught(e, "v11_Core.kt:ents");
            emptyList()
        }
    }

    fun toJson(list: List<E>): String {
        if (list.isEmpty()) return ""
        val a = JSONArray()
        list.forEach { e ->
            val o = JSONObject().put("t", e.t).put("o", e.o).put("n", e.n)
            if (e.t == "l") o.put("u", e.u)
            if (e.t == "e") o.put("i", e.i)
            if (e.t == "p" && Regex("^[a-z0-9+#.-]{1,16}$").matches(e.g)) o.put("g", e.g)
            a.put(o)
        }
        return a.toString()
    }

    /** https://… only, 30 characters at most, a real host with a dot, no spaces or quotes. */
    fun linkOk(u: String): Boolean {
        if (u.length > LINK_MAX || !u.startsWith("https://")) return false
        if (u.any { it.isWhitespace() || it in "<>\"'`\\" }) return false
        val host = u.removePrefix("https://").substringBefore('/').substringBefore('?').substringBefore('#')
        return host.contains('.') && !host.contains('@') && host.length >= 3
    }

    /**
     * v48: the text and its formatting exactly as the server will keep them. The server takes out "\r" and trims the
     * text, so every offset moves with it; whatever the server would refuse (outside the text, a link that is not
     * allowed, links or emoji over each other, more than 50) is dropped here, and the words are sent as plain text
     * instead of the whole message failing with "links only" for a stray mark.
     */
    fun fit(text: String, json: String): Pair<String, String> {
        val map = IntArray(text.length + 1)
        val sb = StringBuilder(text.length)
        for (i in text.indices) {
            map[i] = sb.length
            if (text[i] != '\r') sb.append(text[i])
        }
        map[text.length] = sb.length
        val clean = sb.toString()
        val t = clean.trim()
        val lead = if (t.isEmpty()) 0 else clean.indexOf(t)
        val kept = ArrayList<E>()
        for (e in parse(json)) {
            if (e.o < 0 || e.n < 1 || e.o >= text.length) continue
            val a = map[e.o] - lead
            val b = map[minOf(e.o + e.n, text.length)] - lead
            if (a < 0 || b <= a || b > t.length) continue
            if (e.t == "l" && !linkOk(e.u)) continue
            if (e.t == "e" && (!PkStore.isId(e.i) || b - a > 16)) continue
            if ((e.t == "l" || e.t == "e") && kept.any { it.t == e.t && a < it.o + it.n && it.o < b }) continue
            kept.add(E(e.t, a, b - a, e.u, e.i, e.g))
            if (kept.size >= 50) break
        }
        return Pair(t, toJson(kept))
    }

    /** A message with formatting, ready for a TextView (links go through [onLink] = LinkGuard). */
    fun render(s: Mg, text: String, json: String, onLink: (String) -> Unit): SpannableStringBuilder {
        val sb = SpannableStringBuilder(text)
        val list = parse(json).filter { it.o >= 0 && it.n > 0 && it.o + it.n <= text.length }
        val linked = list.filter { it.t == "l" }
        // Plain web addresses in the text still work, where no formatted link sits.
        RichText3.decorate(s, sb, onLink) { a, b -> linked.none { a < it.o + it.n && it.o < b } }
        list.forEach { e ->
            val a = e.o
            val b = e.o + e.n
            when (e.t) {
                "b" -> sb.setSpan(StyleSpan(Typeface.BOLD), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "l" -> if (linkOk(e.u)) sb.setSpan(GuardLinkSpan(e.u, s.accent, onLink), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "s" -> sb.setSpan(SpoilerSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "e" -> if (PkStore.isId(e.i)) sb.setSpan(PkSpan(e.i, text.substring(a, b)), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "i" -> sb.setSpan(StyleSpan(Typeface.ITALIC), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "u" -> sb.setSpan(UnderlineSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "x" -> sb.setSpan(StrikethroughSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                "c" -> {
                    sb.setSpan(MonoSpan(alpha(s.onSurface, 0.08f)), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(CopyCodeSpan(text.substring(a, b), s.tertiary), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                // A quote covers whole lines.
                "q" -> {
                    val qa = text.lastIndexOf('\n', (a - 1).coerceAtLeast(0)).let { if (it < 0 || a == 0) 0 else it + 1 }
                    val qb = text.indexOf('\n', (b - 1).coerceAtLeast(0)).let { if (it < 0) text.length else it }
                    if (qb > qa) sb.setSpan(QuoteBarSpan(s.accent, alpha(s.accent, 0.10f)), qa, qb, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                // A code block inside a paragraph (only when it couldn't be split out): monospace.
                "p" -> sb.setSpan(MonoSpan(alpha(s.onSurface, 0.08f)), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return sb
    }

    /**
     * A formatted message → paragraphs (each with its own formatting) and code blocks. Parts with no
     * formatting at all still get ``` blocks and the code found on its own.
     */
    fun blocks(text: String, json: String): List<TextBlock> {
        val all = parse(json).filter { it.o >= 0 && it.n > 0 && it.o + it.n <= text.length }
        val rest = all.filter { it.t != "p" }
        val out = ArrayList<TextBlock>()
        fun para(a: Int, b: Int) {
            var x = a
            var y = b
            while (x < y && text[x] == '\n') x++
            while (y > x && text[y - 1] == '\n') y--
            if (y <= x || text.substring(x, y).isBlank()) return
            val inside = rest.mapNotNull { e ->
                val s0 = maxOf(e.o, x)
                val e0 = minOf(e.o + e.n, y)
                when {
                    e0 <= s0 -> null
                    (e.t == "l" || e.t == "e") && (e.o < x || e.o + e.n > y) -> null
                    else -> E(e.t, s0 - x, e0 - s0, e.u, e.i, e.g)
                }
            }
            val seg = text.substring(x, y)
            if (inside.isEmpty()) out.addAll(RichText.blocks(seg)) else out.add(TextBlock.Para(seg, toJson(inside)))
        }
        var last = 0
        all.filter { it.t == "p" }.sortedBy { it.o }.forEach { p ->
            if (p.o < last) return@forEach
            para(last, p.o)
            val code = text.substring(p.o, p.o + p.n).trim('\n')
            if (code.isNotBlank()) out.add(TextBlock.Code(p.g.ifEmpty { CodeSniff.guess(code) }, code))
            last = p.o + p.n
        }
        para(last, text.length)
        return out
    }

    /** Formatting from the message box (its spans), for text that was trimmed by [lead] at the start. */
    fun fromEditable(e: Editable, lead: Int, length: Int): String {
        val out = ArrayList<E>()
        fun add(t: String, span: Any, u: String = "") {
            val a = (e.getSpanStart(span) - lead).coerceIn(0, length)
            val b = (e.getSpanEnd(span) - lead).coerceIn(0, length)
            if (b > a) out.add(E(t, a, b - a, u))
        }
        e.getSpans(0, e.length, EditBoldSpan::class.java).forEach { add("b", it) }
        e.getSpans(0, e.length, EditSpoilerSpan::class.java).forEach { add("s", it) }
        e.getSpans(0, e.length, EditLinkSpan::class.java).forEach { if (linkOk(it.url)) add("l", it, it.url) }
        e.getSpans(0, e.length, EditItalicSpan::class.java).forEach { add("i", it) }
        e.getSpans(0, e.length, EditUnderSpan::class.java).forEach { add("u", it) }
        e.getSpans(0, e.length, EditStrikeSpan::class.java).forEach { add("x", it) }
        e.getSpans(0, e.length, EditCodeSpan::class.java).forEach { add("c", it) }
        e.getSpans(0, e.length, EditQuoteSpan::class.java).forEach { add("q", it) }
        e.getSpans(0, e.length, EditBlockSpan::class.java).forEach { sp ->
            val a = (e.getSpanStart(sp) - lead).coerceIn(0, length)
            val b = (e.getSpanEnd(sp) - lead).coerceIn(0, length)
            if (b > a) out.add(E("p", a, b - a, g = CodeSniff.guess(e.subSequence(e.getSpanStart(sp), e.getSpanEnd(sp)).toString())))
        }
        e.getSpans(0, e.length, PkSpan::class.java).forEach { sp ->
            val a = (e.getSpanStart(sp) - lead).coerceIn(0, length)
            val b = (e.getSpanEnd(sp) - lead).coerceIn(0, length)
            if (b > a) out.add(E("e", a, b - a, i = sp.id))
        }
        return toJson(out.sortedBy { it.o }.take(50))
    }

    /** Puts a message's formatting back into the edit box (editing a post). */
    fun applyToEditable(s: Mg, e: Editable, json: String) {
        parse(json).forEach { x ->
            val a = x.o
            val b = x.o + x.n
            if (a < 0 || b > e.length || b <= a) return@forEach
            val span: Any = when (x.t) {
                "b" -> EditBoldSpan()
                "s" -> EditSpoilerSpan(alpha(s.onSurface, 0.16f))
                "e" -> if (PkStore.isId(x.i)) PkSpan(x.i, e.subSequence(a, b).toString()) else return@forEach
                "i" -> EditItalicSpan()
                "u" -> EditUnderSpan()
                "x" -> EditStrikeSpan()
                "c" -> EditCodeSpan(alpha(s.onSurface, 0.08f), s.tertiary)
                "p" -> EditBlockSpan(alpha(s.onSurface, 0.06f), s.onSurface)
                "q" -> EditQuoteSpan(s.accent, alpha(s.accent, 0.10f))
                "l" -> EditLinkSpan(x.u, s.accent)
                else -> return@forEach
            }
            e.setSpan(span, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    fun hasSpoiler(json: String): Boolean = json.contains("\"s\"")

    /** For the chat list: hidden words stay hidden (shown as ▒). */
    fun preview(text: String, json: String): String {
        if (!hasSpoiler(json)) return text
        val c = text.toCharArray()
        parse(json).filter { it.t == "s" }.forEach { e ->
            for (i in e.o until minOf(text.length, e.o + e.n)) if (!c[i].isWhitespace()) c[i] = '▒'
        }
        return String(c)
    }
}

/** A link inside formatted text: accent colour, opens only after you've seen the full address. */
class GuardLinkSpan(val url: String, private val color: Int, private val onLink: (String) -> Unit) : ClickableSpan() {
    override fun onClick(widget: View) = onLink(url)

    override fun updateDrawState(ds: TextPaint) {
        ds.color = color
        ds.isUnderlineText = true
    }
}

/**
 * Hidden text: the letters are invisible and moving dots cover them; a tap fades the dots out and
 * the text in. [SpoilerTextView] draws the dots.
 */
class SpoilerSpan : ClickableSpan() {
    var revealed = false
    var fade = 0f
    var seed = (Math.random() * 100000).toInt()

    override fun onClick(widget: View) {
        if (revealed) return
        revealed = true
        (widget as? SpoilerTextView)?.reveal(this)
    }

    override fun updateDrawState(ds: TextPaint) {
        ds.isUnderlineText = false
        if (fade < 1f) ds.color = alpha(ds.color, (Color.alpha(ds.color) / 255f) * fade)
    }
}

/** A TextView that draws the moving dots over [SpoilerSpan]s (about 25 frames a second, only while hidden ones are on screen). */
class SpoilerTextView(ctx: Context) : TextView(ctx) {
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val area = Path()
    private val box = RectF()
    private val step = ctx.dpf(3.4f)
    private val r1 = ctx.dpf(0.75f)
    private val swing = ctx.dpf(1.6f)

    fun reveal(span: SpoilerSpan) {
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener {
                span.fade = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sp = text as? Spanned ?: return
        val lay = layout ?: return
        val hidden = sp.getSpans(0, sp.length, SpoilerSpan::class.java).filter { it.fade < 1f }
        if (hidden.isEmpty()) return
        val t = SystemClock.uptimeMillis() / 1000f
        canvas.save()
        canvas.translate(totalPaddingLeft.toFloat(), totalPaddingTop.toFloat())
        val base = currentTextColor
        for (span in hidden) {
            val a = sp.getSpanStart(span)
            val b = sp.getSpanEnd(span)
            if (a < 0 || b <= a) continue
            area.reset()
            lay.getSelectionPath(a, b, area)
            area.computeBounds(box, true)
            if (box.width() <= 0f || box.height() <= 0f) continue
            canvas.save()
            canvas.clipPath(area)
            val cols = (box.width() / step).toInt() + 1
            val rows = (box.height() / step).toInt() + 1
            val max = min(cols * rows, 2400)
            for (i in 0 until max) {
                // Fixed pseudo-random home for each dot, a small drift around it, a slow twinkle.
                val h = (i * 2654435761L + span.seed).toInt()
                val hx = ((h ushr 3) and 1023) / 1023f
                val hy = ((h ushr 13) and 1023) / 1023f
                val ph = ((h ushr 23) and 255) / 40f
                val x = box.left + (i % cols) * step + hx * step + sin(t * 1.7f + ph) * swing
                val y = box.top + (i / cols) * step + hy * step + sin(t * 1.3f + ph * 1.7f) * swing
                val tw = 0.45f + 0.55f * ((sin(t * 2.4f + ph * 2f) + 1f) / 2f)
                dot.color = alpha(base, (Color.alpha(base) / 255f) * tw * (1f - span.fade))
                canvas.drawCircle(x, y, r1 * (0.8f + hx * 0.6f), dot)
            }
            canvas.restore()
        }
        canvas.restore()
        if (isAttachedToWindow && isShown) postInvalidateDelayed(40)
    }
}

fun Context.spoilerText(value: CharSequence, t: MgType, color: Int): TextView =
    SpoilerTextView(this).apply {
        text = value
        style(t, color)
    }

/* --- the same three styles inside the message box (so they can be seen while writing) --- */

class EditBoldSpan : StyleSpan(Typeface.BOLD)

class EditSpoilerSpan(color: Int) : BackgroundColorSpan(color)

class EditLinkSpan(val url: String, color: Int) : ForegroundColorSpan(color) {
    override fun updateDrawState(ds: TextPaint) {
        super.updateDrawState(ds)
        ds.isUnderlineText = true
    }
}

/**
 * Select some words in the message box: next to Copy / Paste you get Bold, Spoiler, Link and
 * Plain. Link asks for an https:// address of 30 characters at most.
 */
object FormatMenu {
    private const val BOLD = 0x5011
    private const val SPOILER = 0x5012
    private const val LINK = 0x5013
    private const val PLAIN = 0x5014
    private const val ITALIC = 0x5015
    private const val UNDER = 0x5016
    private const val STRIKE = 0x5017
    private const val CODE = 0x5018
    private const val QUOTE = 0x5019
    private val ALL = listOf(
        EditBoldSpan::class.java, EditSpoilerSpan::class.java, EditLinkSpan::class.java, EditItalicSpan::class.java,
        EditUnderSpan::class.java, EditStrikeSpan::class.java, EditCodeSpan::class.java, EditBlockSpan::class.java, EditQuoteSpan::class.java,
    )

    fun attach(act: BaseActivity, s: Mg, input: EditText) {
        input.customSelectionActionModeCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                menu.add(Menu.NONE, BOLD, 1, Tx6.fmtBold)
                menu.add(Menu.NONE, ITALIC, 2, Tx6.fmtItalic)
                menu.add(Menu.NONE, UNDER, 3, Tx6.fmtUnder)
                menu.add(Menu.NONE, STRIKE, 4, Tx6.fmtStrike)
                menu.add(Menu.NONE, CODE, 5, Tx6.fmtCode)
                menu.add(Menu.NONE, QUOTE, 6, Tx6.fmtQuote)
                menu.add(Menu.NONE, SPOILER, 7, Tx6.fmtSpoiler)
                menu.add(Menu.NONE, LINK, 8, Tx6.fmtLink)
                menu.add(Menu.NONE, PLAIN, 9, Tx6.fmtPlain)
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                val a = min(input.selectionStart, input.selectionEnd)
                val b = maxOf(input.selectionStart, input.selectionEnd)
                if (a < 0 || b <= a) return false
                val e = input.text
                when (item.itemId) {
                    BOLD -> toggle(e, a, b, EditBoldSpan::class.java) { EditBoldSpan() }
                    SPOILER -> toggle(e, a, b, EditSpoilerSpan::class.java) { EditSpoilerSpan(alpha(s.onSurface, 0.16f)) }
                    LINK -> LinkAsk.show(act, s) { url ->
                        e.getSpans(a, b, EditLinkSpan::class.java).forEach { e.removeSpan(it) }
                        e.setSpan(EditLinkSpan(url, s.accent), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    ITALIC -> toggle(e, a, b, EditItalicSpan::class.java) { EditItalicSpan() }
                    UNDER -> toggle(e, a, b, EditUnderSpan::class.java) { EditUnderSpan() }
                    STRIKE -> toggle(e, a, b, EditStrikeSpan::class.java) { EditStrikeSpan() }
                    // Several lines → a code block (colours by its language); a few words → inline code.
                    CODE -> if (e.subSequence(a, b).contains('\n')) {
                        val (la, lb) = lines(e, a, b)
                        toggle(e, la, lb, EditBlockSpan::class.java) { EditBlockSpan(alpha(s.onSurface, 0.06f), s.onSurface) }
                    } else {
                        toggle(e, a, b, EditCodeSpan::class.java) { EditCodeSpan(alpha(s.onSurface, 0.08f), s.tertiary) }
                    }
                    QUOTE -> {
                        val (la, lb) = lines(e, a, b)
                        toggle(e, la, lb, EditQuoteSpan::class.java) { EditQuoteSpan(s.accent, alpha(s.accent, 0.10f)) }
                    }
                    PLAIN -> ALL.forEach { c ->
                        e.getSpans(a, b, c).forEach { cut(e, it, a, b) }
                    }
                    else -> return false
                }
                mode.finish()
                return true
            }

            override fun onDestroyActionMode(mode: ActionMode) {}
        }
    }

    /** The selection widened to whole lines (quotes and code blocks are made of lines). */
    private fun lines(e: Editable, a: Int, b: Int): Pair<Int, Int> {
        val text = e.toString()
        val la = if (a == 0) 0 else text.lastIndexOf('\n', a - 1) + 1
        val lb = text.indexOf('\n', if (b > 0 && text[b - 1] == '\n') b - 1 else b).let { if (it < 0) text.length else it }
        return la to maxOf(lb, la + 1).coerceAtMost(text.length)
    }

    /** All of [a]..[b] already has this style → it's taken off; otherwise it's put on. */
    private fun <T : Any> toggle(e: Editable, a: Int, b: Int, cls: Class<T>, make: () -> T) {
        val have = e.getSpans(a, b, cls)
        val covered = have.any { e.getSpanStart(it) <= a && e.getSpanEnd(it) >= b }
        if (covered) {
            have.forEach { cut(e, it, a, b) }
        } else {
            var start = a
            var end = b
            have.forEach {
                start = min(start, e.getSpanStart(it))
                end = maxOf(end, e.getSpanEnd(it))
                e.removeSpan(it)
            }
            e.setSpan(make(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Removes [span] from a..b only (the parts outside stay styled). */
    private fun cut(e: Editable, span: Any, a: Int, b: Int) {
        val s0 = e.getSpanStart(span)
        val e0 = e.getSpanEnd(span)
        e.removeSpan(span)
        val copy: () -> Any = {
            when (span) {
                is EditBoldSpan -> EditBoldSpan()
                is EditSpoilerSpan -> EditSpoilerSpan(span.backgroundColor)
                is EditLinkSpan -> EditLinkSpan(span.url, span.foregroundColor)
                is EditItalicSpan -> EditItalicSpan()
                is EditUnderSpan -> EditUnderSpan()
                is EditStrikeSpan -> EditStrikeSpan()
                is EditCodeSpan -> EditCodeSpan(span.bg, span.fg)
                is EditBlockSpan -> EditBlockSpan(span.bg, span.fg)
                is EditQuoteSpan -> EditQuoteSpan(span.bar, span.bg)
                else -> span
            }
        }
        if (s0 < a) e.setSpan(copy(), s0, a, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (e0 > b) e.setSpan(copy(), b, e0, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

/** Small window: type the https:// address (30 characters at most) for the selected words. */
object LinkAsk {
    fun show(act: BaseActivity, s: Mg, onOk: (String) -> Unit) {
        val dialog = Dialog(act)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = act.column().apply {
            background = rounded(s.surfaceContainerHigh, act.dpf(28f))
            setPadding(act.dp(24), act.dp(24), act.dp(24), act.dp(16))
        }
        box.addView(act.text(Tx6.linkTitle, Ty.headlineSmall, s.onSurface), lp(MATCH, WRAP))
        val field = EditText(act).apply {
            setText("https://")
            style(Ty.bodyLarge, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            filters = arrayOf(InputFilter.LengthFilter(Ents.LINK_MAX))
            textDirection = View.TEXT_DIRECTION_LTR
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = rounded(s.surfaceContainerHighest, act.dpf(16f))
            setPadding(act.dp(16), act.dp(12), act.dp(16), act.dp(12))
            setSelection(text.length)
        }
        box.addView(field, lp(MATCH, WRAP).apply { topMargin = act.dp(16) })
        val rule = act.text(Tx6.linkRule, Ty.bodySmall, s.onSurfaceVariant)
        box.addView(rule, lp(MATCH, WRAP).apply { topMargin = act.dp(6); marginStart = act.dp(4) })
        val buttons = act.row().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        buttons.addView(act.textButton(Txt.cancel, s) { dialog.dismiss() })
        buttons.addView(act.textButton(Tx6.linkAdd, s) {
            val u = field.text.toString().trim()
            if (!Ents.linkOk(u)) {
                rule.text = Tx6.linkBad
                rule.setTextColor(s.error)
                field.background = stroke(act.dpf(16f), act.dp(2), s.error, s.surfaceContainerHighest)
                return@textButton
            }
            dialog.dismiss()
            onOk(u)
        }, lp(WRAP, WRAP).apply { marginStart = act.dp(8) })
        box.addView(buttons, lp(MATCH, WRAP).apply { topMargin = act.dp(16) })
        dialog.setContentView(box)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val screen = act.resources.displayMetrics.widthPixels
            w.setLayout(min(act.dp(560), screen - act.dp(48)).coerceAtLeast(act.dp(280)), WRAP)
        }
        dialog.show()
        Overlays.track(dialog)
        field.requestFocus()
    }
}

/* ======================================================================================
 * Ads: one ad at the top of every channel, like a pinned message
 * ====================================================================================== */

object Ads11 {
    class Ad(val id: String, val title: String, val body: String, val link: String, val photo: String, val until: Long)

    /** Per channel: the ad matches the channel's interest (only the channel is sent, nothing about you). */
    private class Slot(var ads: List<Ad> = emptyList(), var at: Long = 0L, var loading: Boolean = false, val waiting: ArrayList<(Ad?) -> Unit> = ArrayList())

    private val slots = HashMap<Long, Slot>()

    /** Ads of the same kind take turns every 10 minutes; one you hid is skipped (the next shows). */
    const val TURN_MS = 10 * 60_000L

    private var lastCtx: Context? = null

    private fun live(sl: Slot): Ad? {
        val now = System.currentTimeMillis()
        val ctx = lastCtx
        val ok = sl.ads.filter { it.until > now && (ctx == null || !AdHide.hidden(ctx, it.id)) }
        if (ok.isEmpty()) return null
        return ok[((now / TURN_MS) % ok.size).toInt()]
    }

    private fun parse(o: JSONObject): Ad? = Ad(o.optString("id"), o.optString("title"), o.optString("body"), o.optString("link"), o.optString("photo"), o.optLong("until"))
        .takeIf { it.title.isNotBlank() && it.photo.isNotEmpty() }

    /** The ad for this channel now (asked from the server at most every 5 minutes per channel). */
    fun current(ctx: Context, channel: Long, done: (Ad?) -> Unit) {
        if (!Backend.REMOTE || !Session.loggedIn(ctx)) return done(null)
        lastCtx = ctx.applicationContext
        val sl = slots.getOrPut(channel) { Slot() }
        if (System.currentTimeMillis() - sl.at < 300_000L) return done(live(sl))
        sl.waiting.add(done)
        if (sl.loading) return
        sl.loading = true
        Api.call(ctx, "POST", "/v1/ads/current", JSONObject().put("channel", channel)) { r ->
            sl.loading = false
            if (r.ok) {
                sl.at = System.currentTimeMillis()
                val arr = r.data?.optJSONArray("ads")
                sl.ads = if (arr != null) (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { parse(it) } }
                else listOfNotNull(r.data?.optJSONObject("ad")?.let { parse(it) })
            } else {
                sl.at = System.currentTimeMillis() - 240_000L // try again in a minute
            }
            val list = ArrayList(sl.waiting)
            sl.waiting.clear()
            list.forEach { it(live(sl)) }
        }
    }

    /** The ad's picture on this phone (downloaded once). */
    fun picture(ctx: Context, ad: Ad, done: (String?) -> Unit) {
        val f = MediaFiles.target(ctx, ad.photo, "photo", "")
        if (f.exists() && f.length() > 0) return done(f.absolutePath)
        Transfer.download(ctx, ad.photo, f, 0, {}) { ok -> done(if (ok) f.absolutePath else null) }
    }
}

/** The ad bar under the channel's top bar: small square picture, "Ad · title", one line of text. */
class AdBar(private val act: V3Activity, private val s: Mg, private val ad: Ads11.Ad) : LinearLayout(act) {
    private val pic = RoundedImageView(act)
    private var path: String? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(s.surfaceContainer)
        setPadding(act.dp(12), act.dp(6), act.dp(12), act.dp(6))
        minimumHeight = act.dp(52)
        background = rippleRect(s.onSurface, s.surfaceContainer)
        isClickable = true
        addView(View(act).apply { background = rounded(s.accent, act.dpf(2f)) }, lp(act.dp(3), act.dp(36)))
        val r = act.dpf(6f)
        pic.setCorners(r, r, r, r)
        pic.background = rounded(s.surfaceContainerHighest, r)
        addView(pic, lp(act.dp(36), act.dp(36)).apply { marginStart = act.dp(10) })
        val texts = act.column()
        val head = act.row()
        head.addView(act.text(Tx6.adLabel, Ty.labelMedium, s.accent, 1))
        head.addView(act.text(" · " + ad.title, Ty.labelLarge, s.onSurface, 1).apply { typeface = Ty.face(700) }, lp(0, WRAP, 1f))
        texts.addView(head, lp(MATCH, WRAP))
        texts.addView(act.text(ad.body.replace('\n', ' '), Ty.bodySmall, s.onSurfaceVariant, 1).apply {
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }, lp(MATCH, WRAP))
        addView(texts, lp(0, WRAP, 1f).apply { marginStart = act.dp(10) })
        setOnClickListener { AdSheet(act, ad, path).show() }
        Ads11.picture(act, ad) { p ->
            path = p
            if (p != null) pic.setBitmap(Images.load(p, act.dp(72)))
        }
    }
}

/**
 * The ad, opened: the small square picture grows to the width of the sheet, then the bold title,
 * the details, the link (shown in full before it opens) and (!) "Passkal ads don't collect…".
 */
class AdSheet(a: V3Activity, private val ad: Ads11.Ad, private var path: String?) : MgSheet(a) {
    private val pic = RoundedImageView(a)

    init {
        val col = a.column().apply { setPadding(a.dp(20), 0, a.dp(20), a.dp(20)) }
        val head = a.row()
        head.addView(a.text(Tx6.adLabel, Ty.labelLarge, s.accent, 1).apply {
            background = rounded(alpha(s.accent, 0.14f), a.dpf(10f))
            setPadding(a.dp(10), a.dp(3), a.dp(10), a.dp(3))
        })
        head.addView(View(a), lp(0, 1, 1f))
        head.addView(a.iconButton(R.drawable.ic_info, s.onSurfaceVariant, Tx6.adInfoTitle) { InfoDialog11.show(a, s, Tx6.adInfoTitle, Tx6.adInfoBody) { dismiss -> AdsInfo33.extra(a, s) { dismiss(); Web33.open(a, Web33.ADS_PAGE) } } })
        head.addView(a.iconButton(R.drawable.ic_close, s.onSurfaceVariant, Txt.close) { close() })
        col.addView(head, lp(MATCH, WRAP))
        val r = a.dpf(20f)
        pic.setCorners(r, r, r, r)
        pic.background = rounded(s.surfaceContainerHighest, r)
        val side = min(a.resources.displayMetrics.widthPixels - a.dp(40), a.dp(440))
        col.addView(pic, lp(side, side).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = a.dp(8) })
        col.addView(a.text(ad.title, Ty.titleLarge, s.onSurface).apply {
            typeface = Ty.face(800)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }, lp(MATCH, WRAP).apply { topMargin = a.dp(16) })
        if (ad.body.isNotBlank()) col.addView(a.text(ad.body, Ty.bodyLarge, s.onSurfaceVariant).apply {
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setTextIsSelectable(true)
        }, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        if (ad.link.isNotEmpty()) {
            col.addView(PrimaryButton(a, s, Tx6.adOpenLink) { LinkGuard.open(a, s, ad.link) }, lp(MATCH, a.dp(52)).apply { topMargin = a.dp(18) })
        }
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        scroll.addView(col)
        content.addView(scroll, flp(MATCH, WRAP))
        val p = path
        if (p != null) pic.setBitmap(Images.load(p, side)) else Ads11.picture(a, ad) { got ->
            path = got
            if (got != null) pic.setBitmap(Images.load(got, side))
        }
    }

    override fun show() {
        super.show()
        // The small square from the bar grows into the big one.
        val rtl = act.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        pic.pivotX = if (rtl) pic.layoutParams.width.toFloat() else 0f
        pic.pivotY = 0f
        pic.scaleX = 0.16f
        pic.scaleY = 0.16f
        pic.alpha = 0.6f
        pic.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(120).setDuration(420)
            .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
    }
}

/** A small window with one Close button (and a round (!) on top). */
object InfoDialog11 {
    fun show(ctx: Context, s: Mg, title: String, body: String, extra: ((() -> Unit) -> View)? = null) {
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = ctx.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(s.surfaceContainerHigh, ctx.dpf(28f))
            setPadding(ctx.dp(24), ctx.dp(24), ctx.dp(24), ctx.dp(16))
        }
        val badge = FrameLayout(ctx).apply { background = rounded(alpha(s.accent, 0.16f), ctx.dpf(16f)) }
        badge.addView(ctx.icon(R.drawable.ic_info, s.accent, 26), flp(ctx.dp(26), ctx.dp(26), Gravity.CENTER))
        box.addView(badge, lp(ctx.dp(52), ctx.dp(52)))
        box.addView(ctx.text(title, Ty.headlineSmall, s.onSurface).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(16) })
        box.addView(ctx.text(body, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(12) })
        extra?.invoke { dialog.dismiss() }?.let { box.addView(it, lp(MATCH, WRAP).apply { topMargin = ctx.dp(16) }) }
        val buttons = ctx.row().apply { gravity = Gravity.END }
        buttons.addView(ctx.textButton(Txt.close, s) { dialog.dismiss() })
        box.addView(buttons, lp(MATCH, WRAP).apply { topMargin = ctx.dp(20) })
        dialog.setContentView(box)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val screen = ctx.resources.displayMetrics.widthPixels
            w.setLayout(min(ctx.dp(480), screen - ctx.dp(48)).coerceAtLeast(ctx.dp(280)), WRAP)
        }
        dialog.show()
        Overlays.track(dialog)
    }
}

/* ======================================================================================
 * Privacy policy (written in the dashboard, shown in the app's language)
 * ====================================================================================== */

/** One store for both documents: "privacy" (the privacy policy) and "terms" (the terms of use). */
object PrivacyStore {
    const val PRIVACY = "privacy"
    const val TERMS = "terms"

    private fun prefs(ctx: Context, kind: String) =
        ctx.getSharedPreferences(if (kind == TERMS) "passkal_v11_terms" else "passkal_v11_privacy", Context.MODE_PRIVATE)

    class Policy(val ar: String, val en: String, val updated: Long) {
        fun text(arabic: Boolean): String = if (arabic) ar.ifBlank { en } else en.ifBlank { ar }
    }

    fun cached(ctx: Context, kind: String = PRIVACY): Policy? = try {
        prefs(ctx, kind).getString("json", null)?.let { JSONObject(it) }?.let { Policy(it.optString("ar"), it.optString("en"), it.optLong("updated")) }
    } catch (e: Throwable) { Watch.caught(e, "v11_Core.kt:privacy");
        null
    }

    /** From the server (no sign-in needed); the last copy stays on the phone for offline. */
    fun load(ctx: Context, kind: String = PRIVACY, done: (Policy?) -> Unit) {
        val app = ctx.applicationContext
        val path = if (kind == TERMS) "/v1/terms" else "/v1/privacy"
        Api.call(app, "POST", path, JSONObject(), auth = false) { r ->
            val d = r.data
            if (r.ok && d != null) {
                prefs(app, kind).edit().putString("json", d.toString()).apply()
                done(Policy(d.optString("ar"), d.optString("en"), d.optLong("updated")))
            } else {
                done(cached(app, kind))
            }
        }
    }
}

/** Shows the privacy policy, or the terms of use when started with EXTRA_DOC = "terms". */
class V11PrivacyActivity : V3Activity() {
    companion object {
        const val EXTRA_DOC = "passkal_doc"
        /** v35: open at a section ("verification", "bans", "retention", "opensource"). */
        const val EXTRA_SECTION = "passkal_section"
    }
    private var kind = PrivacyStore.PRIVACY
    private lateinit var content: LinearLayout
    private lateinit var toc: FlowLayout
    private lateinit var tocBox: LinearLayout
    private lateinit var updated: TextView
    private lateinit var loading: View
    private lateinit var retry: View
    private lateinit var scroll: ScrollView
    private val anchors = LinkedHashMap<String, View>()
    private var wantSection = ""
    private var shownText = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kind = if (intent?.getStringExtra(EXTRA_DOC) == PrivacyStore.TERMS) PrivacyStore.TERMS else PrivacyStore.PRIVACY
        wantSection = intent?.getStringExtra(EXTRA_SECTION).orEmpty()
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(if (kind == PrivacyStore.TERMS) Tx6.termsTitle else Tx6.privacyTitle, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        root.addView(bar)
        val frame = FrameLayout(this)
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(dp(16), dp(4), dp(16), dp(32)) }
        updated = text("", Ty.labelMedium, s.onSurfaceVariant)
        col.addView(updated, lp(MATCH, WRAP).apply { marginStart = dp(4) })
        // v35: quick links to every section.
        tocBox = column().apply {
            visibility = View.GONE
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = rounded(s.surfaceContainerLow, dpf(20f))
        }
        tocBox.addView(text(Tx35.legalContents, Ty.titleSmall, s.onSurfaceVariant, 1), lp(MATCH, WRAP).apply { bottomMargin = dp(8); marginStart = dp(4) })
        toc = FlowLayout(this, dp(8))
        tocBox.addView(toc, lp(MATCH, WRAP))
        col.addView(tocBox, lp(MATCH, WRAP).apply { topMargin = dp(10) })
        content = column().apply {
            setPadding(dp(18), dp(16), dp(18), dp(18))
            background = rounded(s.surfaceContainerLowest, dpf(24f))
        }
        col.addView(content, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        scroll.addView(col)
        frame.addView(scroll, flp(MATCH, MATCH))
        loading = column().apply {
            setPadding(dp(20), dp(16), dp(20), dp(16))
            addView(Skeleton.bar(this@V11PrivacyActivity, s, dp(120), dp(12)))
            listOf(MATCH, MATCH, dp(260), MATCH, dp(220), MATCH, MATCH, dp(180), MATCH, dp(240)).forEach { w ->
                addView(Skeleton.bar(this@V11PrivacyActivity, s, w, dp(14)), lp(w, dp(14)).apply { topMargin = dp(14) })
            }
        }
        frame.addView(loading, flp(MATCH, WRAP, Gravity.TOP))
        retry = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            setPadding(dp(32), 0, dp(32), 0)
        }
        (retry as LinearLayout).addView(text(if (kind == PrivacyStore.TERMS) Tx6.termsEmpty else Tx6.privacyEmpty, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER })
        (retry as LinearLayout).addView(textButton(Tx6.tryAgain, s) { fetch() }, lp(WRAP, WRAP).apply { topMargin = dp(12) })
        frame.addView(retry, flp(MATCH, WRAP, Gravity.CENTER))
        root.addView(frame, lp(MATCH, 0, 1f))
        setScreen(root)
        PrivacyStore.cached(this, kind)?.let { show(it) }
        fetch()
    }

    private fun fetch() {
        retry.visibility = View.GONE
        if (shownText.isEmpty()) loading.visibility = View.VISIBLE
        PrivacyStore.load(this, kind) { p ->
            if (isFinishing) return@load
            loading.visibility = View.GONE
            if (p == null || p.text(Lang.isArabic(this)).isBlank()) {
                if (shownText.isEmpty()) retry.visibility = View.VISIBLE
            } else {
                show(p)
            }
        }
    }

    private val linkRx = Regex("(https?://[^\\s<>\"')،]+|[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})")

    /** The text with its web addresses and e-mails tappable (Passkal's own open inside the app). */
    private fun linked(t: String, boldTo: Int = 0): CharSequence {
        val sb = SpannableStringBuilder(t)
        if (boldTo > 0) sb.setSpan(StyleSpan(Typeface.BOLD), 0, boldTo, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        linkRx.findAll(t).forEach { m ->
            val v = m.value
            sb.setSpan(object : ClickableSpan() {
                override fun onClick(w: View) {
                    if ("@" in v && "://" !in v) {
                        copyNote(v, Txt.copied)
                    } else LinkGuard.open(this@V11PrivacyActivity, s, v)
                }
                override fun updateDrawState(ds: TextPaint) {
                    ds.color = s.primary
                    ds.isUnderlineText = false
                }
            }, m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }

    private fun slugFor(title: String): String = when {
        Regex("توثيق|verification", RegexOption.IGNORE_CASE).containsMatchIn(title) -> "verification"
        Regex("الحظر|Bans", RegexOption.IGNORE_CASE).containsMatchIn(title) -> "bans"
        Regex("الاحتفاظ|Retention", RegexOption.IGNORE_CASE).containsMatchIn(title) -> "retention"
        Regex("مفتوح المصدر|Open source", RegexOption.IGNORE_CASE).containsMatchIn(title) -> "opensource"
        else -> ""
    }

    private fun show(p: PrivacyStore.Policy) {
        val t = p.text(Lang.isArabic(this))
        if (t.isBlank() || t == shownText) return
        shownText = t
        loading.visibility = View.GONE
        content.removeAllViews()
        toc.removeAllViews()
        anchors.clear()
        var dateLine = ""
        var sections = 0
        val numRx = Regex("^(\\d+)\\)\\s*(.+)$")
        t.replace("\r", "").split("\n").forEachIndexed { i, raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEachIndexed
            if (i == 0 && line.endsWith(" — Passkal")) {
                content.addView(text(line.removeSuffix(" — Passkal"), Ty.headlineSmall, s.onSurface, 2).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }, lp(MATCH, WRAP))
                return@forEachIndexed
            }
            if (line.startsWith("آخر تحديث") || line.startsWith("Last updated")) { dateLine = line; return@forEachIndexed }
            val m = numRx.find(line)
            if (m != null) {
                sections++
                val num = m.groupValues[1]
                val title = m.groupValues[2]
                val h = row().apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(if (content.childCount > 0) 22 else 6), 0, dp(6))
                }
                h.addView(text(num, Ty.labelLarge, s.onPrimary, 1).apply {
                    gravity = Gravity.CENTER
                    background = oval(s.primary)
                }, lp(dp(26), dp(26)))
                h.addView(text(title, Ty.titleMedium, s.onSurface, 3).apply {
                    style(Ty.titleMedium, s.onSurface, weight = 700)
                    textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                }, lp(0, WRAP, 1f).apply { marginStart = dp(10) })
                content.addView(h, lp(MATCH, WRAP))
                val key = slugFor(title).ifEmpty { "s$num" }
                anchors[key] = h
                toc.addView(text("$num · $title", Ty.labelLarge, s.onSurface, 1).apply {
                    setPadding(dp(12), dp(7), dp(12), dp(7))
                    background = rippleRound(s.onSurface, dpf(16f), s.surfaceContainerHigh)
                    isClickable = true
                    setOnClickListener { scroll.smoothScrollTo(0, (h.top + content.top - dp(8)).coerceAtLeast(0)) }
                })
                return@forEachIndexed
            }
            val tv: TextView
            if (sections == 0) {
                tv = text("", Ty.bodyLarge, s.onSurfaceVariant)
                tv.text = linked(line)
                content.addView(tv, lp(MATCH, WRAP).apply { topMargin = dp(8) })
            } else if (line.endsWith("؟") || line.endsWith("?")) {
                tv = text(line, Ty.bodyLarge, s.onSurface)
                tv.style(Ty.bodyLarge, s.onSurface, weight = 700)
                content.addView(tv, lp(MATCH, WRAP).apply { topMargin = dp(12) })
            } else {
                val r = row().apply { gravity = Gravity.TOP }
                r.addView(View(this).apply { background = oval(alpha(s.onSurfaceVariant, 0.55f)) }, lp(dp(6), dp(6)).apply { topMargin = dp(11); marginEnd = dp(10) })
                val colon = line.indexOf(':')
                tv = text("", Ty.bodyLarge, s.onSurface)
                tv.text = linked(line, if (colon in 1..47 && !line.substring(0, colon).endsWith("http") && !line.substring(0, colon).endsWith("https")) colon + 1 else 0)
                r.addView(tv, lp(0, WRAP, 1f))
                content.addView(r, lp(MATCH, WRAP).apply { topMargin = dp(6) })
            }
            tv.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            tv.setLineSpacing(dpf(3f), 1f)
            tv.movementMethod = LinkMovementMethod.getInstance()
            tv.setTextIsSelectable(false)
        }
        tocBox.visibility = if (sections > 2) View.VISIBLE else View.GONE
        updated.text = dateLine.ifEmpty {
            if (p.updated > 0) String.format(Locale.US, Tx6.privacyUpdated,
                SimpleDateFormat("d MMMM yyyy", if (Lang.isArabic(this)) Locale("ar") else Locale.US).format(Date(p.updated)).let { Time3.latin(it) }) else ""
        }
        if (wantSection.isNotEmpty()) {
            val target = anchors[wantSection]
            wantSection = ""
            if (target != null) scroll.postDelayed({ scroll.smoothScrollTo(0, (target.top + content.top - dp(8)).coerceAtLeast(0)) }, 120)
        }
    }
}

/** Opens the privacy policy or the terms of use. */
fun Context.openLegal(kind: String, section: String = "") {
    startActivity(android.content.Intent(this, V11PrivacyActivity::class.java).putExtra(V11PrivacyActivity.EXTRA_DOC, kind).putExtra(V11PrivacyActivity.EXTRA_SECTION, section))
}

/** "By continuing, you agree to the Terms of use and the Privacy policy" — each title opens its page. */
fun Context.privacyLine(s: Mg, onOpen: (String) -> Unit): TextView {
    val sb = SpannableStringBuilder(Tx6.privacyAgree + " ")
    fun link(title: String, kind: String) {
        val a = sb.length
        sb.append(title)
        sb.setSpan(object : ClickableSpan() {
            override fun onClick(widget: View) = onOpen(kind)

            override fun updateDrawState(ds: TextPaint) {
                ds.color = s.accent
                ds.isUnderlineText = false
            }
        }, a, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    link(Tx6.termsTitle, PrivacyStore.TERMS)
    sb.append(" " + Tx6.termsAnd + if (Lang.isArabic(this)) "" else " ")
    link(Tx6.privacyTitle, PrivacyStore.PRIVACY)
    return text(sb, Ty.bodySmall, s.onSurfaceVariant).apply {
        gravity = Gravity.CENTER
        movementMethod = LinkMovementMethod.getInstance()
        highlightColor = Color.TRANSPARENT
    }
}

/* ======================================================================================
 * Deleted channels
 * ====================================================================================== */

/**
 * Inside a deleted channel. "deleted": one quiet see-through line. "violation": the Passkal mark in
 * a circle that settles in with a soft ring around it, and why the channel was removed.
 */
class RemovedChannelView(ctx: Context, s: Mg, kind: String) : FrameLayout(ctx) {
    private val anims = ArrayList<ValueAnimator>()

    init {
        val col = ctx.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ctx.dp(32), 0, ctx.dp(32), 0)
        }
        if (kind == "violation") {
            val holder = FrameLayout(ctx)
            val ring = View(ctx).apply { background = stroke(ctx.dpf(70f), ctx.dp(2), alpha(s.error, 0.5f)) }
            holder.addView(ring, flp(ctx.dp(132), ctx.dp(132), Gravity.CENTER))
            val disc = FrameLayout(ctx).apply { background = oval(s.surfaceContainerHigh) }
            disc.addView(ctx.icon(R.drawable.ic_passkal, s.onSurface, 54), flp(ctx.dp(54), ctx.dp(54), Gravity.CENTER))
            val mark = FrameLayout(ctx).apply { background = oval(s.error) }
            mark.addView(ctx.icon(R.drawable.ic_block, Color.WHITE, 16), flp(ctx.dp(16), ctx.dp(16), Gravity.CENTER))
            disc.addView(mark, flp(ctx.dp(30), ctx.dp(30), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, ctx.dp(4), ctx.dp(4)) })
            holder.addView(disc, flp(ctx.dp(112), ctx.dp(112), Gravity.CENTER))
            col.addView(holder, lp(ctx.dp(140), ctx.dp(140)))
            col.addView(ctx.text(Tx6.violationTitle, Ty.titleLarge, s.onSurface).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(12) })
            col.addView(ctx.text(Tx6.violationBody, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(6) })
            // Comes in: the disc pops, the text rises; then the ring breathes slowly.
            disc.scaleX = 0.6f
            disc.scaleY = 0.6f
            disc.alpha = 0f
            disc.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(520).setInterpolator(OvershootInterpolator(1.6f)).start()
            mark.scaleX = 0f
            mark.scaleY = 0f
            mark.animate().scaleX(1f).scaleY(1f).setStartDelay(420).setDuration(300).setInterpolator(OvershootInterpolator(2.2f)).start()
            for (i in 1 until col.childCount) {
                val v = col.getChildAt(i)
                v.alpha = 0f
                v.translationY = ctx.dpf(10f)
                v.animate().alpha(1f).translationY(0f).setStartDelay(260L + i * 90L).setDuration(360).start()
            }
            anims.add(ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2400
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener {
                    val t = it.animatedValue as Float
                    ring.scaleX = 0.85f + 0.3f * t
                    ring.scaleY = 0.85f + 0.3f * t
                    ring.alpha = 1f - t
                }
                startDelay = 700
                start()
            })
        } else {
            val pill = ctx.text(Tx6.channelDeletedNote, Ty.labelLarge, s.onSurfaceVariant).apply {
                gravity = Gravity.CENTER
                background = rounded(alpha(s.surfaceContainerHighest, 0.72f), ctx.dpf(18f))
                setPadding(ctx.dp(18), ctx.dp(8), ctx.dp(18), ctx.dp(8))
            }
            col.addView(pill, lp(WRAP, WRAP))
            pill.alpha = 0f
            pill.scaleX = 0.94f
            pill.scaleY = 0.94f
            pill.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320).start()
        }
        addView(col, flp(MATCH, WRAP, Gravity.CENTER))
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        anims.forEach { it.cancel() }
    }
}

/** A round grey picture with a sign, for a deleted channel (list, top bar). */
fun Context.removedAvatar(s: Mg, kind: String, sizeDp: Int): FrameLayout = FrameLayout(this).apply {
    background = oval(s.surfaceContainerHighest)
    val icon = if (kind == "violation") R.drawable.ic_block else R.drawable.ic_delete
    val i = sizeDp * 44 / 100
    addView(icon(icon, s.onSurfaceVariant, i), flp(dp(i), dp(i), Gravity.CENTER))
}

/* ======================================================================================
 * Deleting / leaving, the same way from every screen
 * ====================================================================================== */

object ChannelRemoval {
    /**
     * Your channel: a strong warning, then deleted for good on the server (and for everyone).
     * Someone else's: you just leave it (you can never delete another person's channel).
     * The Passkal channel can't be removed.
     */
    fun ask(act: V3Activity, s: Mg, ch: Channel, onDone: () -> Unit) {
        if (ch.official) return
        if (ch.removed.isNotEmpty()) {
            Cloud.removeFromList(act, ch)
            onDone()
            return
        }
        if (ch.owned) {
            MgDialog.show(act, s, Tx6.deleteOwnTitle, Tx6.deleteOwnBody, Tx6.deleteForever, Txt.cancel) {
                if (Backend.REMOTE && ch.cloud) {
                    Cloud.delete(act, ch) { err ->
                        if (err != null) act.errorNote(Cloud.message(err)) else {
                            Demo.delete(act, ch)
                            onDone()
                        }
                    }
                } else {
                    Demo.delete(act, ch)
                    onDone()
                }
            }
        } else {
            MgDialog.show(act, s, Txt.leaveChannel, Txt.leaveChannelBody, Txt.leaveChannel, Txt.cancel) {
                ChannelPrefs.setJoined(act, ch, false)
                Cloud.forget(act, ch)
                if (!ch.cloud) Demo.delete(act, ch)
                onDone()
            }
        }
    }
}

/* ======================================================================================
 * The ad inside a channel (public or private), at the end of the chat, like Telegram's
 * sponsored message: picture, "Ad" + "What's this?", a countdown to its end, title, text,
 * the link button. Beside it: X (hide it) and ⋮ (about, report, remove ads, save the picture).
 * ====================================================================================== */

object AdHide {
    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v29_ads_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)

    /** Hidden: this ad was closed (X) or reported, or all ads were removed for 24 hours. */
    fun hidden(ctx: Context, id: String): Boolean =
        p(ctx).getBoolean("h_$id", false) || p(ctx).getLong("all", 0L) > System.currentTimeMillis()

    fun hide(ctx: Context, id: String) = p(ctx).edit().putBoolean("h_$id", true).apply()

    fun hideAll(ctx: Context) = p(ctx).edit().putLong("all", System.currentTimeMillis() + 24 * 3600_000L).apply()
}

class SponsoredCard(private val act: V3Activity, private val s: Mg, private val ad: Ads11.Ad, private val onGone: () -> Unit) : LinearLayout(act) {
    private val gold = 0xFFE0A030.toInt()
    private val pic = RoundedImageView(act)
    private val timer = act.text("", Ty.labelSmall, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var path: String? = null
    private var gone = false
    private val tick = object : Runnable {
        override fun run() {
            val left = ad.until - System.currentTimeMillis()
            if (left <= 0) return collapse()
            val sec = left / 1000
            timer.text = if (sec >= 86400) String.format(Locale.US, "%dd %02d:%02d:%02d", sec / 86400, sec % 86400 / 3600, sec % 3600 / 60, sec % 60)
            else String.format(Locale.US, "%d:%02d:%02d", sec / 3600, sec % 3600 / 60, sec % 60)
            main.postDelayed(this, 1000)
        }
    }

    init {
        orientation = HORIZONTAL
        setPadding(act.dp(12), act.dp(4), act.dp(8), act.dp(6))
        val bubble = FrameLayout(act).apply { background = rounded(s.surfaceContainerHigh, act.dpf(16f)) }
        val inner = act.column().apply {
            background = rounded(alpha(gold, 0.10f), act.dpf(10f))
            setPadding(act.dp(10), act.dp(6), act.dp(10), act.dp(4))
        }
        // The gold line on the start side.
        val stripe = View(act).apply { background = rounded(gold, act.dpf(2f)) }
        val r = act.dpf(10f)
        pic.setCorners(r, r, r, r)
        pic.background = rounded(s.surfaceContainerHighest, r)
        // Small (like Telegram): the picture is a little square beside the words, not a banner.
        val head = act.row().apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(act.text(Tx6.adLabel, Ty.labelLarge, gold, 1).apply { typeface = Ty.face(800) })
        head.addView(act.text(Tx6.adWhat, Ty.labelMedium, gold, 1).apply {
            background = rounded(alpha(gold, 0.16f), act.dpf(12f))
            setPadding(act.dp(8), act.dp(1), act.dp(8), act.dp(1))
            isClickable = true
            setOnClickListener { InfoDialog11.show(act, s, Tx6.adInfoTitle, Tx6.adInfoBody) { dismiss -> AdsInfo33.extra(act, s) { dismiss(); Web33.open(act, Web33.ADS_PAGE) } } }
        }, lp(WRAP, WRAP).apply { marginStart = act.dp(8) })
        head.addView(View(act), lp(0, 1, 1f))
        head.addView(SvgIcon(act, LinkIcons.TIMER, s.onSurfaceVariant), lp(act.dp(14), act.dp(14)).apply { marginEnd = act.dp(4) })
        // No countdown on the card any more (it only ends quietly when its time is up).
        inner.addView(head, lp(MATCH, WRAP))
        val mid = act.row().apply { gravity = Gravity.TOP }
        val words = act.column()
        words.addView(act.text(ad.title, Ty.titleSmall, s.onSurface, 1).apply {
            typeface = Ty.face(800)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }, lp(MATCH, WRAP))
        if (ad.body.isNotBlank()) words.addView(act.text(ad.body, Ty.bodySmall, s.onSurface, 2).apply {
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }, lp(MATCH, WRAP).apply { topMargin = act.dp(1) })
        mid.addView(words, lp(0, WRAP, 1f))
        mid.addView(pic, lp(act.dp(52), act.dp(52)).apply { marginStart = act.dp(8) })
        inner.addView(mid, lp(MATCH, WRAP).apply { topMargin = act.dp(4) })
        if (ad.link.isNotEmpty()) {
            inner.addView(View(act).apply { setBackgroundColor(alpha(gold, 0.25f)) }, lp(MATCH, 1).apply { topMargin = act.dp(6) })
            inner.addView(act.text(Tx6.adOpenLink, Ty.labelLarge, gold, 1).apply {
                gravity = Gravity.CENTER
                typeface = Ty.face(700)
                background = rippleRound(gold, act.dpf(10f))
                isClickable = true
                setOnClickListener { LinkGuard.open(act, s, ad.link) }
            }, lp(MATCH, act.dp(34)))
        }
        val box = act.row()
        box.addView(stripe, lp(act.dp(3), MATCH))
        box.addView(inner, lp(0, WRAP, 1f))
        bubble.addView(box, flp(MATCH, WRAP).apply { setMargins(act.dp(6), act.dp(6), act.dp(6), act.dp(6)) })
        addView(bubble, lp(0, WRAP, 1f))
        // X and ⋮ beside the ad.
        val side = act.column().apply {
            background = rounded(s.surfaceContainerHigh, act.dpf(20f))
            setPadding(0, act.dp(4), 0, act.dp(4))
        }
        side.addView(act.iconButton(R.drawable.ic_close, s.onSurface, Txt.close) {
            AdHide.hide(act, ad.id)
            collapse()
        })
        lateinit var more: View
        more = act.iconButton(R.drawable.ic_more_vert, s.onSurface, Txt.more) { menu(more) }
        side.addView(more)
        addView(side, lp(WRAP, WRAP).apply { marginStart = act.dp(6) })
        Ads11.picture(act, ad) { p ->
            path = p
            if (p != null) {
                val b = Images.load(p, act.dp(120))
                if (b != null) pic.setBitmap(b)
            } else {
                pic.visibility = View.GONE
            }
        }
    }

    private fun menu(anchor: View) {
        MgMenu.show(anchor, s, listOf(
            SheetAction(Tx6.adAbout, R.drawable.ic_info) { InfoDialog11.show(act, s, Tx6.adInfoTitle, Tx6.adInfoBody) { dismiss -> AdsInfo33.extra(act, s) { dismiss(); Web33.open(act, Web33.ADS_PAGE) } } },
            SheetAction(Tx6.adReport, R.drawable.ic_flag) { report() },
            SheetAction(Tx6.adRemoveAll, R.drawable.ic_close) {
                MgDialog.show(act, s, Tx6.adRemoveAll, Tx6.adRemoveBody, Tx6.adRemoveOk, Txt.cancel) {
                    AdHide.hideAll(act)
                    collapse()
                }
            },
            SheetAction(Tx6.adSave, R.drawable.ic_download) {
                val p = path ?: return@SheetAction act.errorNote(Txt.saveFailed)
                Gallery.save(act, PhotoSource.file(p)) { ok -> if (ok) act.note(Txt.photoSaved) else act.errorNote(Txt.saveFailed) }
            },
        ))
    }

    /** Report: a reason; the ad disappears for you at once. */
    private fun report() {
        val reasons = listOf("repeat" to Tx6.adRepRepeat, "spam" to Tx6.adRepSpam, "scam" to Tx6.adRepScam,
            "adult" to Tx6.adRepAdult, "misleading" to Tx6.adRepMisleading, "other" to Tx6.adRepOther)
        ActionSheet(act, Tx6.adReport, reasons.map { (k, label) ->
            SheetAction(label, R.drawable.ic_flag) {
                AdHide.hide(act, ad.id)
                collapse()
                Api.call(act, "POST", "/v1/ads/report", JSONObject().put("id", ad.id).put("reason", k)) { r ->
                    if (!act.isFinishing) { if (r.ok) act.note(Tx6.adReported) else act.errorNote(Cloud.message(r.error ?: "network")) }
                }
            }
        }).show()
    }

    private fun collapse() {
        if (gone) return
        gone = true
        main.removeCallbacks(tick)
        val h = height
        animate().alpha(0f).setDuration(160).withEndAction {
            val va = android.animation.ValueAnimator.ofInt(h, 0).setDuration(220)
            va.addUpdateListener { layoutParams = layoutParams?.apply { height = it.animatedValue as Int }; requestLayout() }
            va.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    (parent as? android.view.ViewGroup)?.removeView(this@SponsoredCard)
                    onGone()
                }
            })
            va.start()
        }.start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        main.removeCallbacks(tick)
        main.post(tick)
    }

    override fun onDetachedFromWindow() {
        main.removeCallbacks(tick)
        super.onDetachedFromWindow()
    }
}
