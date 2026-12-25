// v13: reactions on posts (one per account, the channel owner decides which ones) and the emoji
// panel in the write bar. Everything here is drawn by Android's own emoji font: no pictures to load,
// and animations run only once, on what was just touched, so long chats stay smooth.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/* ======================================================================================
 * Reactions: codes and the server
 * ====================================================================================== */

object Rx12 {
    /** Same order as the server's list (r01 … r42). The first six are the quick ones. */
    val EMOJI = listOf(
        "👍", "❤️", "🔥", "😂", "😮", "😢", "🎉", "👏", "🙏", "😍", "🤔", "😁", "🥰", "🤩",
        "😎", "🤯", "😱", "😡", "👎", "💯", "⚡", "🏆", "💔", "🤝", "✅", "👀", "🙌", "💪",
        "🤣", "😇", "🥳", "🤗", "😴", "💡", "🌹", "⭐", "🎁", "☕", "🍓", "🕊️", "🌚", "🤓",
    )
    val BASIC: List<String> = EMOJI.indices.map { String.format(Locale.US, "r%02d", it + 1) }
    /** Passkal's animated emoji can be reactions too (x001 … x263, same numbers as the server). */
    const val PACK = 263
    val PACKED: List<String> = (1..PACK).map { String.format(Locale.US, "x%03d", it) }
    val CODES: List<String> = BASIC + PACKED
    const val SOME_MAX = 12
    const val QUICK = 6

    /** Basic reactions that have an animated twin in the pack (❤️ 🔥 🎉 💯 ⚡ ✅ 👀 💡 ⭐). */
    private val ANIM = mapOf(
        "r02" to "x039", "r03" to "x189", "r07" to "x212", "r20" to "x201", "r21" to "x117",
        "r25" to "x022", "r26" to "x258", "r34" to "x191", "r36" to "x257",
    )

    /** The animated emoji to draw for a reaction (null = a normal emoji). */
    fun animOf(code: String): String? = if (PkStore.isId(code)) code else ANIM[code]

    /** A normal emoji for a reaction / a grid key (animated ones: their stand-in emoji). */
    fun glyph(code: String): String {
        val i = BASIC.indexOf(code)
        if (i >= 0) return EMOJI[i]
        if (PkStore.isId(code)) return PkStore.fallback(code)
        return code
    }

    fun emoji(code: String): String = glyph(code)

    /** What readers may use in [ch], in the owner's order. */
    fun allowed(ch: Channel): List<String> = when (ch.rxMode) {
        "off" -> emptyList()
        "some" -> ch.rxList.filter { it in CODES }
        else -> CODES
    }

    fun on(ch: Channel): Boolean = ch.cloud && allowed(ch).isNotEmpty()

    fun readSettings(ch: Channel, o: JSONObject) {
        val mode = o.optString("rx_mode", ch.rxMode)
        ch.rxMode = if (mode == "some" || mode == "off") mode else "all"
        val arr = o.optJSONArray("rx_list")
        ch.rxList = if (arr == null) emptyList() else (0 until arr.length()).map { arr.optString(it) }.filter { it in CODES }.take(SOME_MAX)
        if (ch.rxMode == "some" && ch.rxList.isEmpty()) ch.rxMode = "off"
    }

    fun parse(o: JSONObject?): LinkedHashMap<String, Int> {
        val m = LinkedHashMap<String, Int>()
        if (o == null) return m
        o.keys().forEach { k -> val n = o.optInt(k); if (k in CODES && n > 0) m[k] = n }
        return m
    }

    fun toJson(m: Map<String, Int>): JSONObject = JSONObject().also { o -> m.forEach { (k, v) -> if (v > 0) o.put(k, v) } }

    class Chip(val code: String, val count: Int, val chosen: Boolean)

    /** Chips under a post: the allowed ones with at least one (yours always), most used first. */
    fun chips(ch: Channel, post: Post): List<Chip> {
        if (!ch.cloud) return emptyList()
        val ok = allowed(ch)
        return post.rx.filter { (k, v) -> k in ok && (v > 0 || k == post.myRx) }
            .map { (k, v) -> Chip(k, max(v, if (k == post.myRx) 1 else 0), k == post.myRx) }
            .sortedWith(compareByDescending<Chip> { it.count }.thenBy { ok.indexOf(it.code) })
    }

    fun summary(ch: Channel): String = when (ch.rxMode) {
        "off" -> Tx6.rxSummaryOff
        "some" -> allowed(ch).joinToString(" ") { emoji(it) }
        else -> Tx6.rxSummaryAll
    }

    /* ---------- one tap = one request; quick taps: only the last wish is sent ---------- */

    private val busy = HashSet<String>()
    private val want = HashMap<String, String>()
    private val main = Handler(Looper.getMainLooper())

    fun busy(channelId: Long, postId: Int): Boolean = "$channelId:$postId" in busy

    private fun applyLocal(post: Post, target: String) {
        val prev = post.myRx
        if (prev.isNotEmpty()) {
            val n = (post.rx[prev] ?: 1) - 1
            if (n > 0) post.rx[prev] = n else post.rx.remove(prev)
        }
        if (target.isNotEmpty()) post.rx[target] = (post.rx[target] ?: 0) + 1
        post.myRx = target
    }

    /** Tap a reaction: yours already → taken away; another → replaces yours. On screen at once. */
    fun react(act: V3Activity, ch: Channel, post: Post, code: String, onChange: () -> Unit) {
        if (!ch.cloud || !post.cloud || post.pending != 0) return
        if (code.isNotEmpty() && code !in allowed(ch)) return
        val target = if (post.myRx == code) "" else code
        applyLocal(post, target)
        onChange()
        val key = "${ch.id}:${post.id}"
        want[key] = target
        if (!busy.add(key)) return
        send(act.applicationContext, act, ch, post, key, onChange, 0)
    }

    private fun send(app: Context, act: V3Activity, ch: Channel, post: Post, key: String, onChange: () -> Unit, tries: Int) {
        val target = want[key] ?: ""
        val body = JSONObject().put("channel", ch.id).put("id", post.id).put("e", target)
        Api.call(app, "POST", "/v1/posts/react", body) { r ->
            // Tapped again meanwhile: send the newest wish.
            if ((want[key] ?: "") != target) return@call send(app, act, ch, post, key, onChange, 0)
            if (r.code == 409 && tries < 2) {
                main.postDelayed({ send(app, act, ch, post, key, onChange, tries + 1) }, 350L)
                return@call
            }
            busy.remove(key)
            want.remove(key)
            val d = r.data
            if (r.ok && d != null) {
                val newRx = parse(d.optJSONObject("rx"))
                val newMine = d.optString("mine")
                val same = post.rx == newRx && post.myRx == newMine
                post.rx = newRx
                post.myRx = newMine
                Demo.save(app)
                if (!same) {
                    ch.version++
                    if (!act.isFinishing) onChange()
                }
            } else {
                // Refused (owner switched it off) or no network: the server's real state, and a word why.
                if (!act.isFinishing) act.note(if (r.error == "reaction_off") Tx6.rxNotAllowed else Cloud.message(r.error))
                Cloud.loadPosts(app, ch) { if (!act.isFinishing) onChange() }
            }
        }
    }
}

/* ======================================================================================
 * Reaction chip under a post
 * ====================================================================================== */

class RxChip(ctx: Context, s: Mg, chip: Rx12.Chip, pop: Boolean, onTap: () -> Unit) : LinearLayout(ctx) {
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ctx.dp(7), ctx.dp(3), ctx.dp(10), ctx.dp(3))
        val anim = Rx12.animOf(chip.code)
        val emoji: View = if (anim != null) PkView(ctx, anim, loop = false) else TextView(ctx).apply {
            text = Rx12.emoji(chip.code)
            style(MgType(15f, 18f, 400, 0f), s.onSurface)
            includeFontPadding = false
        }
        addView(emoji, if (anim != null) LayoutParams(ctx.dp(18), ctx.dp(18)) else LayoutParams(WRAP, WRAP))
        val blue = 0xFF3390EC.toInt()
        val count = ctx.text(Fmt6.count(chip.count), MgType(13f, 16f, 600, 0f), if (chip.chosen) android.graphics.Color.WHITE else blue, 1)
        addView(count, LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dp(5) })
        val bg = if (chip.chosen) blue else alpha(blue, 0.18f)
        background = rippleRound(s.onSurface, ctx.dpf(14f), bg)
        isClickable = true
        contentDescription = Rx12.emoji(chip.code) + " " + chip.count
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onTap()
        }
        if (pop) {
            // Only the reaction you just touched moves: a quick pop, then still.
            scaleX = 0.55f
            scaleY = 0.55f
            animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(OvershootInterpolator(3.2f)).start()
            emoji.rotation = -18f
            emoji.animate().rotation(0f).setDuration(420).setInterpolator(OvershootInterpolator(4f)).start()
            (emoji as? PkView)?.play()
        }
    }
}

/** Short counts: 999, 1.2K, 3.4M. */
object Fmt6 {
    fun count(n: Int): String = when {
        n < 1000 -> n.toString()
        n < 1_000_000 -> trim(n / 1000.0) + "K"
        else -> trim(n / 1_000_000.0) + "M"
    }

    private fun trim(v: Double): String {
        val s = String.format(Locale.US, "%.1f", v)
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }
}

/* ======================================================================================
 * The bar on top of a message's menu: six quick reactions + "more"
 * ====================================================================================== */

object RxBar {
    fun make(act: V3Activity, s: Mg, ch: Channel, post: Post, dismiss: () -> Unit, onPick: (String) -> Unit): View? {
        if (!Rx12.on(ch) || !post.cloud || post.pending != 0) return null
        val all = Rx12.allowed(ch)
        val quick = all.take(Rx12.QUICK)
        val bar = act.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(4), act.dp(2), act.dp(4), act.dp(2))
        }
        val items = ArrayList<View>()
        quick.forEach { code ->
            val chosen = post.myRx == code
            val box = FrameLayout(act).apply {
                background = rippleRound(s.onSurface, act.dpf(20f), if (chosen) alpha(s.accent, 0.22f) else 0)
                isClickable = true
                contentDescription = Rx12.emoji(code)
                setOnClickListener {
                    dismiss()
                    onPick(code)
                }
            }
            val anim = Rx12.animOf(code)
            if (anim != null) {
                box.addView(PkView(act, anim, loop = true), flp(act.dp(30), act.dp(30), Gravity.CENTER))
            } else {
                box.addView(TextView(act).apply {
                    text = Rx12.emoji(code)
                    style(MgType(24f, 28f, 400, 0f), s.onSurface)
                    includeFontPadding = false
                    gravity = Gravity.CENTER
                }, flp(WRAP, WRAP, Gravity.CENTER))
            }
            bar.addView(box, lp(act.dp(40), act.dp(40)))
            items.add(box)
        }
        if (all.size > quick.size) {
            val more = act.iconButton(R.drawable.ic_keyboard_arrow_down, s.onSurfaceVariant, Tx6.rxMore) {
                dismiss()
                RxAllSheet(act, ch, post, onPick).show()
            }
            more.background = rippleRound(s.onSurface, act.dpf(16f), s.surfaceContainerHighest)
            bar.addView(more, lp(act.dp(32), act.dp(32)).apply { marginStart = act.dp(4) })
            items.add(more)
        }
        // They arrive one after another (once, when the menu opens).
        items.forEachIndexed { i, v ->
            v.scaleX = 0.3f
            v.scaleY = 0.3f
            v.alpha = 0f
            v.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(30L * i).setDuration(260)
                .setInterpolator(OvershootInterpolator(2.6f)).start()
        }
        return bar
    }
}

/** Every reaction the channel allows, in a grid (animated ones move; still while scrolling). */
class RxAllSheet(a: V3Activity, ch: Channel, post: Post, private val onPick: (String) -> Unit) : MgSheet(a, 0.62f) {
    init {
        val col = a.column()
        col.addView(a.text(Tx6.rxTitle, Ty.titleMedium, s.onSurface, 1).apply { setPadding(a.dp(24), 0, a.dp(24), a.dp(8)) })
        val grid = MixGrid(a, s, 48) { code ->
            close()
            onPick(code)
        }
        grid.highlight = { it == post.myRx }
        grid.setSections(RxSections.of(ch))
        col.addView(a.mixScroll(grid), lp(MATCH, 0, 1f).apply { setMargins(a.dp(8), 0, a.dp(8), a.dp(8)) })
        content.addView(col, flp(MATCH, MATCH))
    }
}

/** Reactions grouped for the grids: the basic ones, then Passkal's animated groups. */
object RxSections {
    fun of(ch: Channel): List<MixGrid.Section> =
        if (ch.rxMode == "some") listOf(MixGrid.Section("", Rx12.allowed(ch))) else of(Rx12.allowed(ch))

    fun of(allowed: List<String>): List<MixGrid.Section> {
        val set = allowed.toSet()
        val out = ArrayList<MixGrid.Section>()
        val basic = allowed.filter { !PkStore.isId(it) }
        if (basic.isNotEmpty()) out.add(MixGrid.Section(Tx6.rxBasic, basic))
        if (PkStore.ready) {
            PkStore.shownGroups().forEach { g ->
                val ids = g.ids.filter { it in set }
                if (ids.isNotEmpty()) out.add(MixGrid.Section(PkTitles.of(g.key), ids))
            }
        } else {
            val packed = allowed.filter { PkStore.isId(it) }
            if (packed.isNotEmpty()) out.add(MixGrid.Section(Tx6.pkStickers, packed))
        }
        return out
    }
}

object PkTitles {
    fun of(key: String): String = when (key) {
        "pkChecks" -> Tx6.pkChecks
        "pkHearts" -> Tx6.pkHearts
        "pkArrows" -> Tx6.pkArrows
        "pkTime" -> Tx6.pkTime
        "pkSigns" -> Tx6.pkSigns
        "pkFaces" -> Tx35.pkFaces
        "pkLove" -> Tx35.pkLove
        "pkTravel" -> Tx35.pkTravel
        "pkObjects" -> Tx35.pkObjects
        else -> Tx6.pkStickers
    }
}

/* ======================================================================================
 * Your channel: which reactions
 * ====================================================================================== */

class RxSettingsSheet(private val a: V3Activity, private val ch: Channel, private val onSaved: () -> Unit) : MgSheet(a, 0.86f) {
    private var mode = ch.rxMode
    private val picked = ArrayList(Rx12.allowed(ch).takeIf { ch.rxMode == "some" } ?: emptyList())
    private val options = a.column()
    private val gridBox = a.column()
    private val countText = a.text("", Ty.labelMedium, s.onSurfaceVariant, 1)
    private val grid = MixGrid(a, s, 46) { toggle(it) }

    init {
        val outer = a.column()
        outer.addView(a.text(Tx6.rxTitle, Ty.titleMedium, s.onSurface, 1).apply { setPadding(a.dp(24), 0, a.dp(24), a.dp(8)) })
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        val col = a.column().apply { setPadding(a.dp(16), 0, a.dp(16), a.dp(16)) }
        col.addView(options, lp(MATCH, WRAP))
        val head = a.row().apply { setPadding(a.dp(8), a.dp(12), a.dp(8), a.dp(8)) }
        head.addView(a.text(Tx6.rxSomeSub, Ty.bodyMedium, s.onSurfaceVariant), lp(0, WRAP, 1f))
        head.addView(countText)
        gridBox.addView(head, lp(MATCH, WRAP))
        grid.badge = { picked.indexOf(it) + 1 }
        grid.setSections(RxSections.of(Rx12.CODES))
        gridBox.addView(grid, lp(MATCH, WRAP))
        paintGrid()
        col.addView(gridBox, lp(MATCH, WRAP))
        scroll.addView(col)
        scroll.viewTreeObserver.addOnScrollChangedListener { grid.scrolled() }
        outer.addView(scroll, lp(MATCH, 0, 1f))
        val save = a.filledButton(Tx6.rxSave, s, 48) { save() }
        outer.addView(save, lp(MATCH, a.dp(48)).apply { setMargins(a.dp(24), a.dp(8), a.dp(24), a.dp(16)) })
        content.addView(outer, flp(MATCH, MATCH))
        drawOptions()
    }

    private fun drawOptions() {
        options.removeAllViews()
        listOf(Triple("all", Tx6.rxAll, Tx6.rxAllSub), Triple("some", Tx6.rxSome, Tx6.rxSomeSub2), Triple("off", Tx6.rxOff, Tx6.rxOffSub)).forEach { (m, title, sub) ->
            val on = mode == m
            val r = a.row().apply {
                setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(12))
                background = rippleRound(s.onSurface, a.dpf(16f), if (on) alpha(s.accent, 0.12f) else 0)
                isClickable = true
                setOnClickListener {
                    mode = m
                    if (m == "some" && picked.isEmpty()) picked.addAll(Rx12.BASIC.take(Rx12.QUICK))
                    drawOptions()
                    paintGrid()
                }
            }
            val dot = FrameLayout(a).apply { background = oval(if (on) s.accent else 0).also { if (!on) it.setStroke(a.dp(2), s.outline) } }
            if (on) dot.addView(View(a).apply { background = oval(s.onAccent) }, flp(a.dp(8), a.dp(8), Gravity.CENTER))
            r.addView(dot, lp(a.dp(20), a.dp(20)))
            val texts = a.column()
            texts.addView(a.text(title, Ty.bodyLarge, s.onSurface, 1))
            texts.addView(a.text(sub, Ty.bodySmall, s.onSurfaceVariant))
            r.addView(texts, lp(0, WRAP, 1f).apply { marginStart = a.dp(16) })
            options.addView(r, lp(MATCH, WRAP).apply { bottomMargin = a.dp(4) })
        }
        gridBox.visibility = if (mode == "some") View.VISIBLE else View.GONE
    }

    private fun toggle(code: String) {
        if (code in picked) picked.remove(code)
        else if (picked.size >= Rx12.SOME_MAX) return a.note(Tx6.rxMax)
        else picked.add(code)
        paintGrid()
    }

    private fun paintGrid() {
        grid.invalidate()
        countText.text = String.format(Locale.US, Tx6.rxSomeCount, picked.size, Rx12.SOME_MAX)
    }

    private fun save() {
        if (mode == "some" && picked.isEmpty()) return a.note(Tx6.rxPickOne)
        val list = if (mode == "some") picked.toList() else emptyList()
        val oldMode = ch.rxMode
        val oldList = ch.rxList
        ch.rxMode = mode
        ch.rxList = list
        ch.version++
        Demo.save(a)
        a.note(Tx6.rxSaved)
        close()
        onSaved()
        val app = a.applicationContext
        Cloud.setReactions(app, ch, mode, list) { err ->
            if (err != null) {
                ch.rxMode = oldMode
                ch.rxList = oldList
                ch.version++
                Demo.save(app)
                a.errorNote(Cloud.message(err))
                onSaved()
            }
        }
    }
}

/* ======================================================================================
 * Emoji panel (write bar): categories, recent ones, drawn in one view
 * ====================================================================================== */

object EmojiData {
    class Group(val title: () -> String, val icon: String, val items: List<String>)

    private fun split(s: String): List<String> = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** v35: the full set (Telegram's categories, flags too), drawn with the phone's own emoji font; any emoji
     *  this phone can't draw is left out (never an empty box). */
    val groups: List<Group> by lazy {
        val paint = android.graphics.Paint()
        fun can(e: String): Boolean = try { paint.hasGlyph(e) } catch (t: Throwable) { true }
        listOf(
            Group({ Tx6.emSmileys }, "😀", split("""
                😀 😃 😄 😁 😆 😅 😂 🤣 🥲 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🥸 🤩
                🥳 😏 😒 😞 😔 😟 😕 🙁 ☹️ 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🤭
                🤫 🤥 😶 😐 😑 😬 🙄 😯 😦 😧 😮 😲 🥱 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕 🤑 🤠 😈 👿 👹 👺 🤡
                💩 👻 💀 ☠️ 👽 👾 🤖 🎃 👋 🤚 🖐️ ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 🖕 👇 ☝️ 👍 👎 ✊ 👊 🤛
                🤜 👏 🙌 👐 🤲 🤝 🙏 ✍️ 💅 🤳 💪 🦾 🦵 🦶 👂 🦻 👃 🧠 🫀 🫁 🦷 🦴 👀 👁️ 👅 👄 💋 🩸 👶 🧒 👦 👧
                🧑 👨 🧔 👩 🧓 👴 👵 🙍 🙎 🙅 🙆 💁 🙋 🧏 🙇 🤦 🤷 👮 🕵️ 💂 👷 🤴 👸 👳 👲 🧕 🤵 👰 🤰 🤱 👼 🎅
                🤶 🦸 🦹 🧙 🧚 🧛 🧜 🧝 🧞 🧟 💆 💇 🚶 🧍 🧎 🏃 💃 🕺 👯 🧖 🧗 🤺 🏇 ⛷️ 🏂 🏌️ 🏄 🚣 🏊 ⛹️ 🏋️ 🚴
                🚵 🤸 🤼 🤽 🤾 🤹 🧘 🛀 🛌 ☺️ 😺 😸 😹 😻 😼 😽 🙀 😿 😾 🙈 🙉 🙊 💌 💘 💝 💖 💗 💓 💞 💕 💟 ❣️
                💔 ❤️ 🧡 💛 💚 💙 💜 🤎 🖤 🤍 💯 💢 💥 💫 💦 💨 💬 💭 💤 👱 👭 👫 👬 👪
            """)),
            Group({ Tx6.emNature }, "🐱", split("""
                🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐻‍❄️ 🐨 🐯 🦁 🐮 🐷 🐽 🐸 🐵 🙈 🙉 🙊 🐒 🐔 🐧 🐦 🐤 🐣 🐥 🦆 🦅 🦉 🦇 🐺
                🐗 🐴 🦄 🐝 🪲 🐛 🦋 🐌 🐞 🐜 🪰 🪱 🦗 🕷️ 🦂 🐢 🐍 🦎 🦖 🦕 🐙 🦑 🦐 🦞 🦀 🐡 🐠 🐟 🐬 🐳 🐋 🦈
                🐊 🐅 🐆 🦓 🦍 🦧 🐘 🦛 🦏 🐪 🐫 🦒 🦘 🐃 🐂 🐄 🐎 🐖 🐏 🐑 🦙 🐐 🦌 🐕 🐩 🦮 🐈 🐓 🦃 🦚 🦜 🦢
                🦩 🕊️ 🐇 🦝 🦨 🦡 🦦 🦥 🐁 🐀 🐿️ 🦔 🌵 🎄 🌲 🌳 🌴 🌱 🌿 ☘️ 🍀 🎍 🎋 🍃 🍂 🍁 🍄 🐚 🌾 💐 🌷 🌹
                🥀 🌺 🌸 🌼 🌻 🌞 🌝 🌛 🌜 🌚 🌕 🌖 🌗 🌘 🌑 🌒 🌓 🌔 🌙 🌎 🌍 🌏 ⭐ 🌟 💫 ✨ ☄️ 🪐 🌌 🌠 🌈 ☀️
                🌤️ ⛅ 🌥️ ☁️ 🌦️ 🌧️ ⛈️ 🌩️ 🌨️ ❄️ ☃️ ⛄ 🌬️ 💨 💧 💦 ☔ 🌊 ⚡ 🔥 🌪️ ☂️ 🌫️
            """)),
            Group({ Tx6.emFood }, "🍔", split("""
                🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍈 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥬 🥒 🌶️ 🫑 🌽 🥕 🫒 🧄 🧅 🥔 🍠
                🥐 🥯 🍞 🥖 🥨 🧀 🥚 🍳 🧈 🥞 🧇 🥓 🥩 🍗 🍖 🌭 🍔 🍟 🍕 🥪 🥙 🧆 🌮 🌯 🫔 🥗 🥘 🫕 🥫 🍝 🍜 🍲
                🍛 🍣 🍱 🥟 🦪 🍤 🍙 🍚 🍘 🍥 🥠 🥮 🍢 🍡 🍧 🍨 🍦 🥧 🧁 🍰 🎂 🍮 🍭 🍬 🍫 🍿 🍩 🍪 🌰 🥜 🍯 🥛
                🍼 🫖 ☕ 🍵 🧃 🥤 🧋 🍶 🍺 🍻 🥂 🍷 🥃 🍸 🍹 🧉 🍾 🥄 🍴 🍽️ 🥣 🥡 🥢 🧂 🧊
            """)),
            Group({ Tx6.emActivity }, "⚽", split("""
                ⚽ 🏀 🏈 ⚾ 🥎 🎾 🏐 🏉 🥏 🎱 🪀 🏓 🏸 🏒 🏑 🥍 🏏 🪃 🥅 ⛳ 🪁 🏹 🎣 🤿 🥊 🥋 🎽 🛹 🛼 🛷 ⛸️ 🥌
                🎿 ⛷️ 🏂 🪂 🏋️ 🤼 🤸 ⛹️ 🤺 🤾 🏌️ 🏇 🧘 🏄 🏊 🤽 🚣 🧗 🚵 🚴 🏆 🥇 🥈 🥉 🏅 🎖️ 🏵️ 🎗️ 🎫 🎟️ 🎪 🤹
                🎭 🩰 🎨 🎬 🎤 🎧 🎼 🎹 🥁 🪘 🎷 🎺 🪗 🎸 🪕 🎻 🎲 ♟️ 🎯 🎳 🎮 🎰 🧩 🕹️ 🧸
            """)),
            Group({ Tx6.emTravel }, "🚗", split("""
                🚗 🚕 🚙 🚌 🚎 🏎️ 🚓 🚑 🚒 🚐 🛻 🚚 🚛 🚜 🦯 🦽 🦼 🛴 🚲 🛵 🏍️ 🛺 🚨 🚔 🚍 🚘 🚖 🚡 🚠 🚟 🚃 🚋
                🚞 🚝 🚄 🚅 🚈 🚂 🚆 🚇 🚊 🚉 ✈️ 🛫 🛬 🛩️ 💺 🛰️ 🚀 🛸 🚁 🛶 ⛵ 🚤 🛥️ 🛳️ ⛴️ 🚢 ⚓ ⛽ 🚧 🚦 🚥 🗺️
                🗿 🗽 🗼 🏰 🏯 🏟️ 🎡 🎢 🎠 ⛲ ⛱️ 🏖️ 🏝️ 🏜️ 🌋 ⛰️ 🏔️ 🗻 🏕️ ⛺ 🏠 🏡 🏘️ 🏚️ 🏗️ 🏭 🏢 🏬 🏣 🏤 🏥 🏦
                🏨 🏪 🏫 🏩 💒 🏛️ ⛪ 🕌 🕍 🛕 🕋 ⛩️ 🌁 🌃 🏙️ 🌄 🌅 🌆 🌇 🌉 ♨️ 🎇 🎆 🌌 🌠
            """)),
            Group({ Tx6.emObjects }, "💡", split("""
                ⌚ 📱 📲 💻 ⌨️ 🖥️ 🖨️ 🖱️ 🖲️ 🕹️ 🗜️ 💽 💾 💿 📀 📼 📷 📸 📹 🎥 📽️ 🎞️ 📞 ☎️ 📟 📠 📺 📻 🎙️ 🎚️ 🎛️ 🧭
                ⏱️ ⏲️ ⏰ 🕰️ ⌛ ⏳ 📡 🔋 🔌 💡 🔦 🕯️ 🪔 🧯 🛢️ 💸 💵 💴 💶 💷 💰 💳 💎 ⚖️ 🪜 🧰 🔧 🔨 ⚒️ 🛠️ ⛏️ 🔩
                ⚙️ 🧱 ⛓️ 🧲 🔫 💣 🧨 🪓 🔪 🗡️ ⚔️ 🛡️ 🚬 ⚰️ ⚱️ 🏺 🔮 📿 🧿 💈 ⚗️ 🔭 🔬 🕳️ 🩹 🩺 💊 💉 🩸 🧬 🦠 🧫
                🧪 🌡️ 🧹 🧺 🧻 🚽 🚰 🚿 🛁 🛀 🧼 🪒 🧽 🧴 🛎️ 🔑 🗝️ 🚪 🪑 🛋️ 🛏️ 🛌 🧸 🖼️ 🛍️ 🛒 🎁 🎈 🎏 🎀 🎊 🎉
                🎎 🏮 🎐 🧧 ✉️ 📩 📨 📧 💌 📥 📤 📦 🏷️ 📪 📫 📬 📭 📮 📯 📜 📃 📄 📑 📊 📈 📉 🗒️ 🗓️ 📆 📅 📇 🗃️
                🗳️ 🗄️ 📋 📁 📂 🗂️ 🗞️ 📰 📓 📔 📒 📕 📗 📘 📙 📚 📖 🔖 🧷 🔗 📎 🖇️ 📐 📏 🧮 📌 📍 ✂️ 🖊️ 🖋️ ✒️ 🖌️
                🖍️ 📝 ✏️ 🔍 🔎 🔏 🔐 🔒 🔓 🧾
            """)),
            Group({ Tx6.emSymbols }, "✅", split("""
                ❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 ☮️ ✝️ ☪️ 🕉️ ☸️ ✡️ 🔯 🕎 ☯️ ☦️ 🛐 ⛎ ♈
                ♉ ♊ ♋ ♌ ♍ ♎ ♏ ♐ ♑ ♒ ♓ 🆔 ⚛️ 🉑 ☢️ ☣️ 📴 📳 🈶 🈚 🈸 🈺 🈷️ ✴️ 🆚 💮 🉐 ㊙️ ㊗️ 🈴 🈵 🈹
                🈲 🅰️ 🅱️ 🆎 🆑 🅾️ 🆘 ❌ ⭕ 🛑 ⛔ 📛 🚫 💯 💢 ♨️ 🚷 🚯 🚳 🚱 🔞 📵 🚭 ❗ ❕ ❓ ❔ ‼️ ⁉️ 🔅 🔆 〽️
                ⚠️ 🚸 🔱 ⚜️ 🔰 ♻️ ✅ 🈯 💹 ❇️ ✳️ ❎ 🌐 💠 Ⓜ️ 🌀 💤 🏧 🚾 ♿ 🅿️ 🈳 🈂️ 🛂 🛃 🛄 🛅 🚹 🚺 🚼 🚻 🚮
                🎦 📶 🈁 🔣 ℹ️ 🔤 🔡 🔠 🆖 🆗 🆙 🆒 🆕 🆓 0️⃣ 1️⃣ 2️⃣ 3️⃣ 4️⃣ 5️⃣ 6️⃣ 7️⃣ 8️⃣ 9️⃣ 🔟 🔢 #️⃣ *️⃣ ⏏️ ▶️ ⏸️ ⏯️
                ⏹️ ⏺️ ⏭️ ⏮️ ⏩ ⏪ 🔀 🔁 🔂 ◀️ 🔼 🔽 ⏫ ⏬ ➡️ ⬅️ ⬆️ ⬇️ ↗️ ↘️ ↙️ ↖️ ↕️ ↔️ ↪️ ↩️ ⤴️ ⤵️ 🔃 🔄 🔚 🔙
                🔛 🔝 🔜 ✔️ ☑️ 🔘 ⚪ ⚫ 🔴 🔵 🟤 🟣 🟢 🟡 🟠 🔺 🔻 🔸 🔹 🔶 🔷 🔳 🔲 ▪️ ▫️ ◾ ◽ ◼️ ◻️ ⬛ ⬜ 🟥
                🟧 🟨 🟩 🟦 🟪 🟫 ➕ ➖ ➗ ✖️ ♾️ 〰️ 💱 💲 ©️ ®️ ™️ 🎵 🎶 🔔 🔕 📣 📢 🏁 🚩 🏳️
            """)),
            Group({ Tx35.emFlags }, "🏁", split("""
                🏳️ 🏴 🏁 🚩 🏳️‍🌈 🏳️‍⚧️ 🏴‍☠️ 🇷🇺 🇰🇿 🇺🇦 🇺🇸 🇬🇧 🇩🇪 🇫🇷 🇪🇸 🇮🇹 🇨🇳 🇯🇵 🇰🇷 🇮🇳 🇧🇷 🇨🇦 🇦🇺 🇳🇱 🇸🇪 🇳🇴 🇫🇮 🇵🇱 🇹🇷 🇬🇷 🇵🇹 🇨🇭
                🇦🇹 🇧🇪 🇮🇪 🇩🇰 🇨🇿 🇭🇺 🇷🇴 🇺🇿 🇧🇾 🇦🇪 🇸🇦 🇮🇱 🇪🇬 🇲🇽 🇦🇷 🇮🇩 🇹🇭 🇻🇳 🇵🇭 🇲🇾 🇸🇬
            """)),
        ).map { g -> Group(g.title, g.icon, g.items.filter { can(it) }) }.filter { it.items.isNotEmpty() }
    }

    /* ---------- recent (per phone, 32 at most) ---------- */

    private const val SEP = "\u0001"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("passkal_v13_emoji", Context.MODE_PRIVATE)

    fun recent(ctx: Context): List<String> =
        prefs(ctx).getString("recent", "").orEmpty().split(SEP).filter { it.isNotEmpty() }.take(32)

    fun used(ctx: Context, e: String) {
        val list = (listOf(e) + recent(ctx).filter { it != e }).take(32)
        prefs(ctx).edit().putString("recent", list.joinToString(SEP)).apply()
    }
}

/**
 * The emoji keyboard: recent ones, Passkal's animated groups, then the normal groups; ⌫ at the end.
 * The grid is ONE view drawing only what's on screen; animations pause while it scrolls.
 */
class EmojiPanel(private val act: V3Activity, private val s: Mg, private val onEmoji: (String) -> Unit, onDelete: () -> Unit,
                 /** v35: only Passkal's moving emoji that pass this test (the emoji-status picker). */
                 private val only: ((String) -> Boolean)? = null) : LinearLayout(act) {
    private val grid = MixGrid(act, s, 44) { k ->
        if (only == null) EmojiData.used(act, k)
        onEmoji(k)
    }
    private val scroll = act.mixScroll(grid)
    private val tabs = act.row()
    private val tabViews = ArrayList<View>()
    private var shownTab = -1
    private var builtWithPack = false
    private val scrollWatch = ViewTreeObserver.OnScrollChangedListener {
        grid.sectionAt(scroll.scrollY + act.dp(8)).let { if (it != shownTab) markTab(it) }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(s.surfaceContainer)
        val bar = act.row()
        val strip = android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER }
        tabs.setPadding(act.dp(4), act.dp(2), act.dp(4), act.dp(2))
        strip.addView(tabs)
        bar.addView(strip, lp(0, WRAP, 1f))
        if (only == null) {
            val back = act.iconButton(R.drawable.ic_backspace, s.onSurfaceVariant, Txt.delete) { }
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            val repeat = object : Runnable {
                var gap = 90L
                override fun run() {
                    onDelete()
                    gap = (gap * 0.92f).toLong().coerceAtLeast(35L)
                    handler.postDelayed(this, gap)
                }
            }
            back.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        v.isPressed = true
                        onDelete()
                        repeat.gap = 90L
                        handler.postDelayed(repeat, 320L)
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        handler.removeCallbacks(repeat)
                    }
                }
                true
            }
            bar.addView(back, lp(act.dp(44), act.dp(40)))
        }
        addView(bar, lp(MATCH, WRAP))
        addView(View(act).apply { setBackgroundColor(alpha(s.outline, 0.3f)) }, lp(MATCH, 1))
        addView(scroll, lp(MATCH, 0, 1f))
        scroll.viewTreeObserver.addOnScrollChangedListener(scrollWatch)
        rebuild()
    }

    /** Fresh recent ones each time it opens (and Passkal's groups once they're read). */
    fun refresh() {
        rebuild()
    }

    private fun rebuild() {
        val sections = ArrayList<MixGrid.Section>()
        val icons = ArrayList<String>()
        val test = only
        if (test != null) {
            if (PkStore.ready) PkStore.shownGroups().forEach { g ->
                val ids = g.ids.filter(test)
                if (ids.isNotEmpty()) {
                    sections.add(MixGrid.Section(PkTitles.of(g.key), ids))
                    icons.add(ids.first())
                }
            }
        } else {
            sections.add(MixGrid.Section(Tx6.emRecent, EmojiData.recent(act), Tx6.emRecentEmpty))
            icons.add("🕘")
            if (PkStore.ready) PkStore.shownGroups().forEach { g ->
                sections.add(MixGrid.Section(PkTitles.of(g.key), g.ids))
                icons.add(g.ids.firstOrNull() ?: "⭐")
            }
            EmojiData.groups.forEach { g ->
                sections.add(MixGrid.Section(g.title(), g.items))
                icons.add(g.icon)
            }
        }
        grid.setSections(sections)
        if (tabViews.size != icons.size || builtWithPack != PkStore.ready) {
            builtWithPack = PkStore.ready
            tabs.removeAllViews()
            tabViews.clear()
            icons.forEachIndexed { i, ic ->
                val v: View = if (PkStore.isId(ic)) {
                    FrameLayout(act).apply { addView(PkView(act, ic, loop = false), flp(act.dp(22), act.dp(22), Gravity.CENTER)) }
                } else {
                    TextView(act).apply {
                        text = ic
                        gravity = Gravity.CENTER
                        style(MgType(18f, 22f, 400, 0f), s.onSurface)
                        includeFontPadding = false
                    }
                }
                v.isClickable = true
                v.contentDescription = sections[i].title
                v.setOnClickListener { jump(i) }
                tabs.addView(v, lp(act.dp(40), act.dp(40)))
                tabViews.add(v)
            }
        }
        markTab(0)
    }

    private fun jump(i: Int) {
        scroll.smoothScrollTo(0, grid.sectionTop(i))
        markTab(i)
    }

    private fun markTab(i: Int) {
        shownTab = i
        tabViews.forEachIndexed { k, t ->
            t.background = rippleRound(s.onSurface, act.dpf(12f), if (k == i) alpha(s.accent, 0.18f) else 0)
            t.alpha = if (k == i) 1f else 0.6f
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (scroll.viewTreeObserver.isAlive) scroll.viewTreeObserver.removeOnScrollChangedListener(scrollWatch)
    }
}
