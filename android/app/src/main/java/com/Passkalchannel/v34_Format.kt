// v34: richer text. Quotes, inline code, strike / underline / italic, code blocks with colours for
// about twenty languages, code found on its own in plain messages, and a tap on any code copies it.
package com.Passkalchannel

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.LineBackgroundSpan
import android.text.style.MetricAffectingSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.view.View
import java.util.Locale

/** A quote: a bar on the reading side and a light background, over whole lines (as in Telegram). */
open class QuoteBarSpan(private val bar: Int, private val bg: Int) : LeadingMarginSpan, LineBackgroundSpan {
    private val d = Resources.getSystem().displayMetrics.density
    private val barW = 3f * d
    private val gap = (12f * d).toInt()

    override fun getLeadingMargin(first: Boolean): Int = gap

    override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int, text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) {
        val color = p.color
        val style = p.style
        p.color = bar
        p.style = Paint.Style.FILL
        val l = if (dir > 0) x.toFloat() else x - barW
        c.drawRect(l, top.toFloat(), l + barW, bottom.toFloat(), p)
        p.color = color
        p.style = style
    }

    override fun drawBackground(c: Canvas, p: Paint, left: Int, right: Int, top: Int, baseline: Int, bottom: Int, text: CharSequence, start: Int, end: Int, lineNumber: Int) {
        val color = p.color
        p.color = bg
        c.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), p)
        p.color = color
    }
}

/** Monospace with a soft background (inline code, and code while it is being written). */
open class MonoSpan(private val bg: Int, private val fg: Int = 0) : MetricAffectingSpan() {
    override fun updateMeasureState(tp: TextPaint) {
        tp.typeface = Typeface.MONOSPACE
    }

    override fun updateDrawState(tp: TextPaint) {
        tp.typeface = Typeface.MONOSPACE
        tp.bgColor = bg
        if (fg != 0) tp.color = fg
    }
}

/** Inline code in a message: a tap copies it. */
class CopyCodeSpan(private val code: String, private val color: Int) : ClickableSpan() {
    override fun onClick(widget: View) {
        (widget.context as? V3Activity)?.copyNote(code, Txt.codeCopied)
    }

    override fun updateDrawState(ds: TextPaint) {
        ds.color = color
        ds.isUnderlineText = false
    }
}

/* --- the new styles inside the message box (so they can be seen while writing) --- */

class EditItalicSpan : StyleSpan(Typeface.ITALIC)

class EditUnderSpan : UnderlineSpan()

class EditStrikeSpan : StrikethroughSpan()

class EditCodeSpan(val bg: Int, val fg: Int) : MonoSpan(bg, fg)

class EditBlockSpan(val bg: Int, val fg: Int) : MonoSpan(bg, fg)

class EditQuoteSpan(val bar: Int, val bg: Int) : QuoteBarSpan(bar, bg)

/** Finds code in plain messages and guesses its language. Only clear code: three lines or more. */
object CodeSniff {
    private val arabic = Regex("[\\u0600-\\u06FF\\u0750-\\u077F]")
    private val strings = Regex("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|`[^`]*`")
    private val tailComment = Regex("(^|\\s)(//|#(?![!\\w{])|--\\s).*$")
    private val starts = Regex(
        "^\\s*(import\\s|from\\s+[\\w.]+\\s+import|package\\s|def\\s|fun\\s|val\\s|var\\s|let\\s|const\\s|class\\s|function[\\s(]|func\\s|fn\\s|public\\s|private\\s|protected\\s|static\\s|return\\b|if\\s*\\(|for\\s*\\(|while\\s*\\(|else\\b|elif\\s|try\\s*[:{]|catch\\s*\\(|switch\\s*\\(|case\\s.*:|#include|#define|using\\s|namespace\\s|struct\\s|enum\\s|interface\\s|async\\s|await\\s|print\\(|println|console\\.|System\\.|echo\\s|sudo\\s|npm\\s|npx\\s|pip3?\\s|git\\s|cd\\s|apt(-get)?\\s|docker\\s|curl\\s|chmod\\s|export\\s|<\\?php|//|/\\*|\\*/|\\$\\s)",
    )
    private val sql = Regex("^\\s*(SELECT|INSERT\\s+INTO|UPDATE|DELETE\\s+FROM|CREATE\\s+(TABLE|INDEX|VIEW)|DROP\\s+TABLE|ALTER\\s+TABLE)\\b", RegexOption.IGNORE_CASE)
    private val sqlMore = Regex("^\\s*(FROM|WHERE|JOIN|LEFT JOIN|RIGHT JOIN|INNER JOIN|ORDER BY|GROUP BY|HAVING|LIMIT|VALUES|SET|AND|OR|ON)\\b")
    private val jsonKey = Regex("^\\s*\"[^\"]{1,64}\"\\s*:\\s*\\S")
    private val annotation = Regex("^\\s*@[A-Z]\\w*(\\(.*\\))?\\s*$")
    private val call = Regex("[A-Za-z_][\\w.]*\\(.*\\)")
    private val ops = Regex("\\s(=|==|!=|===|\\+=|-=|\\*=|=>|->|:=|&&|\\|\\||<=|>=)\\s")
    private val tag = Regex("^</?[a-zA-Z][\\w-]*(\\s[^>]*)?/?>")
    private val closers = setOf("}", "};", ")", ");", "]", "];", "})", "});", "end", "fi", "done", "esac")
    private val prose = Regex("[.!?؟]$")

    /** How much a line looks like code: 2 or more = clearly, 1 = maybe, 0 or less = words. */
    fun score(line: String): Int {
        val t = line.trim()
        if (t.isEmpty()) return 0
        val core = strings.replace(t, "\"\"").replace(tailComment, "").trim()
        if (arabic.containsMatchIn(core)) return -3
        var sc = 0
        if (starts.containsMatchIn(line) || sql.containsMatchIn(line) || sqlMore.containsMatchIn(line) || annotation.containsMatchIn(line) || jsonKey.containsMatchIn(t)) sc += 2
        if (tag.containsMatchIn(core)) sc += 2
        when {
            core in closers || core.endsWith(";") || core.endsWith("{") || core.endsWith("=>") -> sc += 2
            core.endsWith(")") || core.endsWith("(") || core.endsWith("[") || (core.endsWith(":") && sc > 0) -> sc += 1
        }
        if (call.containsMatchIn(core)) sc += 1
        if (ops.containsMatchIn(" $core ")) sc += 1
        if (line.startsWith("    ") || line.startsWith("\t")) sc += 1
        val words = core.split(Regex("\\s+")).count { w -> w.any { it.isLetter() } }
        if (words >= 6 && prose.containsMatchIn(core) && !core.endsWith(");")) sc -= 2
        return sc
    }

    /** Plain text → paragraphs and code blocks (code runs of at least three clear lines). */
    fun split(text: String): List<TextBlock> {
        val lines = text.split('\n')
        if (lines.size < 2 || text.length > 20000) return listOf(TextBlock.Para(text))
        val sc = lines.map { score(it) }
        val out = ArrayList<TextBlock>()
        val para = StringBuilder()
        fun flushPara() {
            val p = para.toString().trim('\n')
            if (p.isNotBlank()) out.add(TextBlock.Para(p))
            para.setLength(0)
        }
        var i = 0
        while (i < lines.size) {
            if (sc[i] <= 0 && !(lines[i].isBlank())) {
                para.append(lines[i]).append('\n')
                i++
                continue
            }
            // A run: lines that look like code (empty lines inside are kept).
            var j = i
            var strong = 0
            var all = 0
            var lastCode = i - 1
            while (j < lines.size && (sc[j] > 0 || lines[j].isBlank())) {
                if (sc[j] > 0) {
                    all++
                    if (sc[j] >= 2) strong++
                    lastCode = j
                }
                j++
            }
            val end = lastCode + 1
            val isCode = all >= 2 && (strong >= 2 || (strong >= 1 && all >= 3)) && (all >= 3 || lines.count { it.isNotBlank() } == all)
            if (isCode && end > i) {
                flushPara()
                val code = lines.subList(i, end).joinToString("\n").trim('\n')
                out.add(TextBlock.Code(guess(code), code))
                i = end
            } else {
                for (k in i until maxOf(end, i + 1)) para.append(lines[k]).append('\n')
                i = maxOf(end, i + 1)
            }
        }
        flushPara()
        return if (out.isEmpty()) listOf(TextBlock.Para(text)) else out
    }

    private fun has(code: String, re: String, ignore: Boolean = false): Boolean =
        Regex(re, if (ignore) setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE) else setOf(RegexOption.MULTILINE)).containsMatchIn(code)

    /** The language of a piece of code ("" when it can't be told). */
    fun guess(code: String): String = when {
        code.contains("<?php") -> "php"
        has(code, "^\\s*#include\\s*[<\"]") -> "cpp"
        has(code, "^\\s*package\\s+main\\b") || (has(code, "\\bfunc\\s+\\w+\\(") && code.contains(":=")) -> "go"
        has(code, "\\bfn\\s+\\w+\\s*\\(") && (code.contains("let mut") || code.contains("->") || code.contains("!(")) -> "rust"
        has(code, "^\\s*(using\\s+System|namespace\\s+\\w+)") || code.contains("Console.Write") -> "cs"
        has(code, "\\bfun\\s+\\w+\\s*\\(") || has(code, "^\\s*(val|var)\\s+\\w+\\s*(:\\s*\\w+)?\\s*=") && !code.contains(";") -> "kotlin"
        has(code, "\\bpublic\\s+(static\\s+)?(class|void|final)\\b") || code.contains("System.out.") -> "java"
        has(code, "^import\\s+'package:") || has(code, "Widget\\s+build\\(") -> "dart"
        has(code, "^\\s*import\\s+(SwiftUI|UIKit|Foundation)") || has(code, "\\bguard\\s+let\\b") -> "swift"
        has(code, "^\\s*def\\s+\\w+\\s*\\(.*\\)\\s*:") || has(code, "^\\s*(from\\s+[\\w.]+\\s+)?import\\s+[\\w.]+(\\s+as\\s+\\w+)?\\s*$") || has(code, "^\\s*(elif|except)\\b") || has(code, "^\\s*print\\(") -> "python"
        has(code, "^\\s*(SELECT|INSERT\\s+INTO|UPDATE|DELETE\\s+FROM|CREATE\\s+TABLE)\\b", true) -> "sql"
        has(code, "<(!DOCTYPE|html|head|body|div|span|script|style|a|p|img|ul|li|button|form|input)[\\s>/]", true) -> "html"
        has(code, "^\\s*<\\?xml|^\\s*<[\\w:-]+(\\s+[\\w:-]+=\"[^\"]*\")*\\s*/?>\\s*$") -> "xml"
        has(code, "^\\s*[.#]?[\\w-]+(\\s*[,>+~]?\\s*[.#]?[\\w-]+)*\\s*\\{\\s*$") && has(code, "^\\s*[\\w-]+\\s*:\\s*[^;]+;\\s*$") -> "css"
        has(code, "\\b(const|let)\\s+\\w+\\s*=|=>|\\bfunction\\s*\\w*\\s*\\(|console\\.log|document\\.|require\\(") -> "js"
        (code.trimStart().startsWith("{") || code.trimStart().startsWith("[")) && has(code, "\"[^\"]+\"\\s*:") -> "json"
        has(code, "^\\s*(\\$\\s+)?(sudo|apt(-get)?|npm|npx|pip3?|git|cd|ls|echo|curl|wget|chmod|export|docker|brew|yarn)\\b") || code.startsWith("#!") -> "bash"
        has(code, "^\\s*[\\w-]+:\\s*\\S") && !code.contains("{") && !code.contains(";") -> "yaml"
        else -> ""
    }
}

/** Code colours: keywords, text in quotes, numbers, comments, functions, types, tags. Light and dark. */
object Highlight {
    private class Pal(val kw: Int, val str: Int, val num: Int, val com: Int, val fn: Int, val type: Int, val tag: Int, val attr: Int)

    private val light = Pal(0xFFCF222E.toInt(), 0xFF0A3069.toInt(), 0xFF0550AE.toInt(), 0xFF6E7781.toInt(), 0xFF8250DF.toInt(), 0xFF953800.toInt(), 0xFF116329.toInt(), 0xFF0550AE.toInt())
    private val dark = Pal(0xFFFF7B72.toInt(), 0xFFA5D6FF.toInt(), 0xFF79C0FF.toInt(), 0xFF8B949E.toInt(), 0xFFD2A8FF.toInt(), 0xFFFFA657.toInt(), 0xFF7EE787.toInt(), 0xFF79C0FF.toInt())

    private class L(
        val kw: Set<String>,
        val line: List<String> = listOf("//"),
        val block: Boolean = true,
        val hash: Boolean = false,
        val backtick: Boolean = false,
        val annot: Boolean = false,
        val pre: Boolean = false,
        val ignoreCase: Boolean = false,
        val dollar: Boolean = false,
        val kind: Int = 0,
    )

    private fun w(s: String): Set<String> = s.split(' ').filter { it.isNotEmpty() }.toSet()

    private val kotlin = L(w("fun val var if else when for while do return break continue class object interface data sealed enum open override private public protected internal abstract companion import package is as in by null true false this super try catch finally throw typealias suspend lateinit inline const init vararg"), annot = true)
    private val java = L(w("public private protected static final class interface extends implements new return if else for while do switch case break continue default try catch finally throw throws import package void int long double float boolean char byte short null true false this super abstract synchronized volatile instanceof enum var record"), annot = true)
    private val js = L(w("const let var function return if else for while do switch case break continue new class extends import export from default async await try catch finally throw typeof instanceof in of null undefined true false this super yield interface type enum implements readonly public private protected static as"), backtick = true, annot = true)
    private val python = L(w("def class return if elif else for while in not and or is import from as with try except finally raise lambda yield global nonlocal pass break continue None True False async await self"), line = emptyList(), block = false, hash = true, annot = true)
    private val bash = L(w("if then else elif fi for in do done while until case esac function return export local echo sudo cd ls rm mv cp mkdir chmod chown cat grep sed awk curl wget git npm npx pip pip3 apt apt-get yarn docker source exit set unset read"), line = emptyList(), block = false, hash = true, dollar = true)
    private val go = L(w("package import func var const type struct interface map chan go defer select return if else for range switch case default break continue fallthrough nil true false make new len append error string int bool"), backtick = true)
    private val rust = L(w("fn let mut const static struct enum impl trait pub use mod crate self Self super match if else loop while for in return break continue as ref move where async await dyn true false Some None Ok Err unsafe"))
    private val cpp = L(w("int char float double void long short unsigned signed struct union enum typedef const static extern return if else for while do switch case break continue default sizeof class public private protected virtual namespace using new delete template typename auto nullptr true false this bool"), pre = true)
    private val cs = L(w("using namespace class public private protected internal static void int string bool var new return if else for foreach in while do switch case break continue default try catch finally throw null true false this base async await readonly override virtual"))
    private val php = L(w("function return if else elseif foreach as for while echo print class public private protected static new null true false array use namespace require include"), hash = true, dollar = true)
    private val swift = L(w("func let var if else guard for in while return class struct enum protocol extension import self nil true false switch case default break continue init private public static override"))
    private val dart = L(w("void var final const class extends implements import return if else for while new null true false this super async await late required"), annot = true)
    private val sql = L(w("select from where insert into values update set delete create table drop alter add join left right inner outer on as and or not null is in like order by group having limit offset distinct primary key foreign references index unique default count sum avg min max"), line = listOf("--"), ignoreCase = true)
    private val json = L(w("true false null"), line = emptyList(), block = false, kind = 3)
    private val yaml = L(w("true false null yes no"), line = emptyList(), block = false, hash = true, kind = 4)
    private val lua = L(w("local function end if then else elseif for in do while repeat until return nil true false and or not"), line = listOf("--"), block = false)
    private val ruby = L(w("def end class module if elsif else unless while do return yield nil true false self require puts"), line = emptyList(), block = false, hash = true)
    private val generic = L(w("val var fun def const let return if else for while class import true false null function"), hash = false)
    private val markup = L(emptySet(), kind = 1)
    private val css = L(emptySet(), line = emptyList(), kind = 2)

    private fun langOf(lang: String): L = when (lang.lowercase(Locale.US)) {
        "kotlin", "kt", "kts" -> kotlin
        "java" -> java
        "js", "javascript", "jsx", "ts", "typescript", "tsx", "mjs", "node" -> js
        "python", "py", "python3" -> python
        "bash", "sh", "shell", "zsh", "console", "terminal" -> bash
        "go", "golang" -> go
        "rust", "rs" -> rust
        "c", "cpp", "c++", "h", "hpp", "cc" -> cpp
        "cs", "csharp", "c#" -> cs
        "php" -> php
        "swift" -> swift
        "dart", "flutter" -> dart
        "sql", "mysql", "postgres", "sqlite" -> sql
        "json" -> json
        "yaml", "yml" -> yaml
        "lua" -> lua
        "ruby", "rb" -> ruby
        "html", "xml", "svg", "htm", "vue" -> markup
        "css", "scss", "less" -> css
        else -> generic
    }

    /** The name shown on top of a code block. */
    fun label(lang: String): String = when (lang.lowercase(Locale.US)) {
        "" -> "Code"
        "kotlin", "kt", "kts" -> "Kotlin"
        "java" -> "Java"
        "js", "javascript", "jsx", "mjs", "node" -> "JavaScript"
        "ts", "typescript", "tsx" -> "TypeScript"
        "python", "py", "python3" -> "Python"
        "bash", "sh", "shell", "zsh", "console", "terminal" -> "Bash"
        "go", "golang" -> "Go"
        "rust", "rs" -> "Rust"
        "c", "h" -> "C"
        "cpp", "c++", "hpp", "cc" -> "C++"
        "cs", "csharp", "c#" -> "C#"
        "php" -> "PHP"
        "swift" -> "Swift"
        "dart", "flutter" -> "Dart"
        "sql", "mysql", "postgres", "sqlite" -> "SQL"
        "json" -> "JSON"
        "yaml", "yml" -> "YAML"
        "lua" -> "Lua"
        "ruby", "rb" -> "Ruby"
        "html", "htm" -> "HTML"
        "xml" -> "XML"
        "svg" -> "SVG"
        "css" -> "CSS"
        "scss" -> "SCSS"
        else -> lang.take(16)
    }

    private fun identStart(c: Char) = c.isLetter() || c == '_' || c == '$'
    private fun ident(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$'

    fun paint(s: Mg, lang: String, code: String): SpannableStringBuilder {
        val sb = SpannableStringBuilder(code)
        if (code.length > 30000) return sb
        val p = if (s.dark) dark else light
        val l = langOf(lang)
        fun set(a: Int, b: Int, c: Int, bold: Boolean = false, italic: Boolean = false) {
            if (b <= a) return
            sb.setSpan(ForegroundColorSpan(c), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (bold) sb.setSpan(StyleSpan(Typeface.BOLD), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (italic) sb.setSpan(StyleSpan(Typeface.ITALIC), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        when (l.kind) {
            1 -> markup(code, p, ::set)
            2 -> css(code, p, ::set)
            else -> generic(code, l, p, ::set)
        }
        return sb
    }

    private fun lineEnd(code: String, from: Int): Int = code.indexOf('\n', from).let { if (it < 0) code.length else it }

    private fun quoted(code: String, i: Int, q: Char, multi: Boolean): Int {
        var j = i + 1
        while (j < code.length) {
            val c = code[j]
            if (c == '\\') {
                j += 2
                continue
            }
            if (c == q) return j + 1
            if (c == '\n' && !multi) return j
            j++
        }
        return code.length
    }

    private fun generic(code: String, l: L, p: Pal, set: (Int, Int, Int, Boolean, Boolean) -> Unit) {
        val n = code.length
        var i = 0
        while (i < n) {
            val c = code[i]
            if (l.block && c == '/' && i + 1 < n && code[i + 1] == '*') {
                val e = code.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                set(i, e, p.com, false, true)
                i = e
                continue
            }
            if (l.line.any { code.startsWith(it, i) }) {
                val e = lineEnd(code, i)
                set(i, e, p.com, false, true)
                i = e
                continue
            }
            if (c == '#') {
                if (l.pre && (i == 0 || code[i - 1] == '\n' || code.substring(code.lastIndexOf('\n', i - 1) + 1, i).isBlank())) {
                    var e = i + 1
                    while (e < n && ident(code[e])) e++
                    set(i, e, p.kw, true, false)
                    i = e
                    continue
                }
                if (l.hash && (i == 0 || code[i - 1].isWhitespace() || l === python || l.kind == 4)) {
                    val e = lineEnd(code, i)
                    set(i, e, p.com, false, true)
                    i = e
                    continue
                }
            }
            if (code.startsWith("\"\"\"", i) || code.startsWith("'''", i)) {
                val q = code.substring(i, i + 3)
                val e = code.indexOf(q, i + 3).let { if (it < 0) n else it + 3 }
                set(i, e, p.str, false, false)
                i = e
                continue
            }
            if (c == '"' || c == '\'' || (c == '`' && l.backtick)) {
                // A lone ' between letters is English, not a string (it's, don't).
                if (c == '\'' && l !== python && l !== js && i > 0 && code[i - 1].isLetter() && l.kind != 3) {
                    i++
                    continue
                }
                val e = quoted(code, i, c, c == '`')
                var key = false
                if (l.kind == 3 || l.kind == 4) {
                    var k = e
                    while (k < n && (code[k] == ' ' || code[k] == '\t')) k++
                    key = k < n && code[k] == ':'
                }
                set(i, e, if (key) p.attr else p.str, false, false)
                i = e
                continue
            }
            if (c.isDigit() && (i == 0 || !ident(code[i - 1]))) {
                var e = i + 1
                if (c == '0' && e < n && (code[e] == 'x' || code[e] == 'X')) {
                    e++
                    while (e < n && (code[e].isLetterOrDigit() || code[e] == '_')) e++
                } else {
                    while (e < n && (code[e].isDigit() || code[e] == '.' || code[e] == '_')) e++
                    if (e < n && (code[e] == 'e' || code[e] == 'E') && e + 1 < n && (code[e + 1].isDigit() || code[e + 1] == '-' || code[e + 1] == '+')) {
                        e += 2
                        while (e < n && code[e].isDigit()) e++
                    }
                    while (e < n && code[e] in "fFlLuUdD") e++
                }
                set(i, e, p.num, false, false)
                i = e
                continue
            }
            if (c == '@' && l.annot && i + 1 < n && identStart(code[i + 1])) {
                var e = i + 1
                while (e < n && (ident(code[e]) || code[e] == '.')) e++
                set(i, e, p.type, false, false)
                i = e
                continue
            }
            if (c == '$' && l.dollar && i + 1 < n && (identStart(code[i + 1]) || code[i + 1] == '{')) {
                var e = i + 1
                if (code[e] == '{') e = code.indexOf('}', e).let { if (it < 0) n else it + 1 } else while (e < n && ident(code[e])) e++
                set(i, e, p.attr, false, false)
                i = e
                continue
            }
            if (identStart(c) && c != '$') {
                var e = i + 1
                while (e < n && (ident(code[e]) || (l === bash && code[e] == '-' && e + 1 < n && code[e + 1].isLetter()))) e++
                val word = code.substring(i, e)
                val key = if (l.ignoreCase) word.lowercase(Locale.US) else word
                if (l.kind == 4 && run { var k = e; while (k < n && code[k] == ' ') k++; k < n && code[k] == ':' && (k + 1 >= n || code[k + 1] == ' ' || code[k + 1] == '\n') }) {
                    set(i, e, p.attr, false, false)
                } else if (key in l.kw) {
                    set(i, e, p.kw, true, false)
                } else {
                    var k = e
                    while (k < n && code[k] == ' ') k++
                    if (k < n && code[k] == '(') set(i, e, p.fn, false, false)
                    else if (word.length > 1 && word[0].isUpperCase() && word.any { it.isLowerCase() }) set(i, e, p.type, false, false)
                }
                i = e
                continue
            }
            i++
        }
    }

    private fun markup(code: String, p: Pal, set: (Int, Int, Int, Boolean, Boolean) -> Unit) {
        val n = code.length
        var i = 0
        while (i < n) {
            if (code.startsWith("<!--", i)) {
                val e = code.indexOf("-->", i + 4).let { if (it < 0) n else it + 3 }
                set(i, e, p.com, false, true)
                i = e
                continue
            }
            if (code[i] == '<' && i + 1 < n && (code[i + 1].isLetter() || code[i + 1] == '/' || code[i + 1] == '!' || code[i + 1] == '?')) {
                var e = i + 1
                while (e < n && (code[e].isLetterOrDigit() || code[e] in "/!?:-_")) e++
                set(i, e, p.tag, false, false)
                // Inside the tag: names of attributes, their values, and the closing >.
                while (e < n && code[e] != '>') {
                    val c = code[e]
                    if (c == '"' || c == '\'') {
                        val q = quoted(code, e, c, true)
                        set(e, q, p.str, false, false)
                        e = q
                        continue
                    }
                    if (c.isLetter()) {
                        var k = e
                        while (k < n && (code[k].isLetterOrDigit() || code[k] in ":-_")) k++
                        set(e, k, p.attr, false, false)
                        e = k
                        continue
                    }
                    e++
                }
                if (e < n) {
                    set(if (code[e - 1] == '/' || code[e - 1] == '?') e - 1 else e, e + 1, p.tag, false, false)
                    e++
                }
                i = e
                continue
            }
            i++
        }
    }

    private fun css(code: String, p: Pal, set: (Int, Int, Int, Boolean, Boolean) -> Unit) {
        val n = code.length
        var i = 0
        var depth = 0
        while (i < n) {
            val c = code[i]
            when {
                c == '/' && i + 1 < n && code[i + 1] == '*' -> {
                    val e = code.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                    set(i, e, p.com, false, true)
                    i = e
                }
                c == '"' || c == '\'' -> {
                    val e = quoted(code, i, c, false)
                    set(i, e, p.str, false, false)
                    i = e
                }
                c == '{' -> { depth++; i++ }
                c == '}' -> { depth = (depth - 1).coerceAtLeast(0); i++ }
                c == '@' || c == '!' -> {
                    var e = i + 1
                    while (e < n && (code[e].isLetterOrDigit() || code[e] == '-')) e++
                    set(i, e, p.kw, true, false)
                    i = e
                }
                c == '#' && depth > 0 -> {
                    var e = i + 1
                    while (e < n && code[e].isLetterOrDigit()) e++
                    set(i, e, p.num, false, false)
                    i = e
                }
                c.isDigit() || (c == '.' && depth > 0 && i + 1 < n && code[i + 1].isDigit()) -> {
                    var e = i + 1
                    while (e < n && (code[e].isLetterOrDigit() || code[e] == '.' || code[e] == '%')) e++
                    set(i, e, p.num, false, false)
                    i = e
                }
                c.isLetter() || c == '-' || c == '.' || c == '#' || c == ':' -> {
                    var e = i + 1
                    val more = if (depth == 0) "-_.#:" else "-_"
                    while (e < n && (code[e].isLetterOrDigit() || code[e] in more)) e++
                    if (depth == 0) {
                        set(i, e, p.tag, false, false)
                    } else {
                        var k = e
                        while (k < n && code[k] == ' ') k++
                        if (k < n && code[k] == ':') set(i, e, p.attr, false, false)
                        else if (k < n && code[k] == '(') set(i, e, p.fn, false, false)
                    }
                    i = e
                }
                else -> i++
            }
        }
    }
}
