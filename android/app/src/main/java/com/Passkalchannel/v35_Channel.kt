// v35 inside a channel:
//  - the round arrow that takes you down to the newest post, with how many new ones came while you read above;
//  - 🔔 / 🔕 for the channel's staff: a silent post reaches everyone without ringing their phones;
//  - boosts: a bar on top (closed with ✕ it comes back after 3 hours), a sheet with the count and the button,
//    and ⚡ next to the channel's name;
//  - after joining: the welcome message (only for you, for 3 minutes, never posted) and up to 6 similar channels;
//  - the channel's extras from the server (colour, room picture, messages, boosts, story) kept on the phone.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.util.Locale

/** Per-channel extras from the server (kept on the phone so they show at once). */
object ChExtra {
    private const val P = "passkal_v35_chextra"
    private val mem = HashMap<Long, JSONObject>()
    private var loaded = false

    private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val all = JSONObject(ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getString("all", "{}") ?: "{}")
            all.keys().forEach { k -> k.toLongOrNull()?.let { mem[it] = all.optJSONObject(k) ?: JSONObject() } }
        } catch (e: Throwable) {}
    }

    private fun save(ctx: Context) {
        val all = JSONObject()
        mem.forEach { (k, v) -> all.put(k.toString(), v) }
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putString("all", all.toString()).apply()
    }

    fun read(ctx: Context, id: Long, o: JSONObject) {
        load(ctx)
        val e = JSONObject()
        e.put("color", o.optInt("color", -1))
        e.put("rbg", o.optString("rbg"))
        e.put("dm", o.optInt("dm", 0))
        e.put("boosts", o.optInt("boosts", 0))
        e.put("story", o.optLong("story", 0L))
        e.put("es", o.optString("es"))
        // v36: the owner's profile ID (kept if the server's copy doesn't have it yet but we asked for it before).
        val known = mem[id]?.optString("opid").orEmpty()
        e.put("opid", o.optString("owner_pid").ifEmpty { known })
        if (o.has("welcome")) e.put("welcome", o.optString("welcome"))
        if (o.has("autodel")) e.put("autodel", o.optLong("autodel", 0L))
        // v46: the channel's QR design (everyone) and its auto-delete days (the owner only gets it).
        o.optJSONObject("qr")?.let { e.put("qr", it) }
        if (o.has("vanish")) e.put("vanish", o.optInt("vanish", 0))
        mem[id] = e
        save(ctx)
    }

    fun get(ctx: Context, id: Long): JSONObject {
        load(ctx)
        return mem[id] ?: JSONObject()
    }

    fun put(ctx: Context, id: Long, key: String, v: Any) {
        load(ctx)
        val e = mem[id] ?: JSONObject().also { mem[id] = it }
        e.put(key, v)
        save(ctx)
    }

    fun color(ctx: Context, id: Long): Int = get(ctx, id).optInt("color", -1)
    fun boosts(ctx: Context, id: Long): Int = get(ctx, id).optInt("boosts", 0)
    fun dm(ctx: Context, id: Long): Int = get(ctx, id).optInt("dm", 0)
    fun story(ctx: Context, id: Long): Long = get(ctx, id).optLong("story", 0L)
    fun es(ctx: Context, id: Long): String = get(ctx, id).optString("es")
    fun opid(ctx: Context, id: Long): String = get(ctx, id).optString("opid")
}

/* ---------- the arrow down (with the new posts' count) ---------- */

class ScrollFab(private val a: V3Activity, private val s: Mg) : FrameLayout(a) {
    private val badge = a.text("", Ty.labelSmall, s.onPrimary, 1).apply {
        gravity = Gravity.CENTER
        setPadding(a.dp(5), 0, a.dp(5), 0)
        minWidth = a.dp(20)
        background = rounded(s.primary, a.dpf(10f))
        visibility = View.GONE
    }
    private var count = 0
    private var on = false
    var onTap: (() -> Unit)? = null

    init {
        val disc = FrameLayout(a).apply {
            background = ripple(s.onSurface, oval(s.surfaceContainerHigh), oval(Color.WHITE))
            elevation = a.dpf(4f)
            isClickable = true
            setOnClickListener {
                count = 0
                drawBadge()
                onTap?.invoke()
            }
            addView(SvgIcon(a, Icons35.ARROW_DOWN, s.onSurface), flp(a.dp(26), a.dp(26), Gravity.CENTER))
        }
        addView(disc, flp(a.dp(46), a.dp(46), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        addView(badge, flp(WRAP, a.dp(20), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        clipChildren = false
        visibility = View.GONE
        alpha = 0f
    }

    /** Far from the newest posts: the arrow shows; at the bottom it goes (and the count resets). */
    fun update(farFromBottom: Boolean) {
        if (farFromBottom == on) return
        on = farFromBottom
        if (on) {
            visibility = View.VISIBLE
            scaleX = 0.6f
            scaleY = 0.6f
            animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
        } else {
            count = 0
            drawBadge()
            animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(160).withEndAction { if (!on) visibility = View.GONE }.start()
        }
    }

    /** New posts arrived while you were reading above. */
    fun bump(n: Int) {
        if (!on || n <= 0) return
        count += n
        drawBadge()
        badge.scaleX = 0.4f
        badge.scaleY = 0.4f
        badge.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
    }

    private fun drawBadge() {
        badge.visibility = if (count > 0) View.VISIBLE else View.GONE
        badge.text = if (count > 99) "99+" else count.toString()
    }
}

/* ---------- 🔔 / 🔕 silent posts (channel staff) ---------- */

/** The channel's 🔕 switch (on this phone): every post sent from here is silent while it's on. */
fun silentOn(ctx: Context, chId: Long): Boolean = ctx.getSharedPreferences("passkal_v35_silent", Context.MODE_PRIVATE).getBoolean(chId.toString(), false)

class SilentBell(private val a: BaseActivity, private val s: Mg, private val chId: Long) : FrameLayout(a) {
    private val icon = SvgIcon(a, Icons35.BELL, s.onSurfaceVariant)
    var silent: Boolean = a.getSharedPreferences("passkal_v35_silent", Context.MODE_PRIVATE).getBoolean(chId.toString(), false)
        private set

    init {
        background = ripple(s.onSurface, null, oval(Color.WHITE))
        isClickable = true
        contentDescription = Tx35.silentOff
        addView(icon, flp(a.dp(18), a.dp(18), Gravity.CENTER))
        draw(false)
        setOnClickListener {
            silent = !silent
            a.getSharedPreferences("passkal_v35_silent", Context.MODE_PRIVATE).edit().putBoolean(chId.toString(), silent).apply()
            draw(true)
        }
    }

    private fun draw(animate: Boolean) {
        val set = {
            icon.set(if (silent) Icons35.BELL_OFF else Icons35.BELL)
            icon.color = if (silent) s.primary else s.onSurfaceVariant
            contentDescription = if (silent) Tx35.silentOn else Tx35.silentOff
        }
        if (!animate) return set()
        // A little ring of the bell, then the new state.
        icon.animate().rotation(18f).setDuration(70).withEndAction {
            icon.animate().rotation(-14f).setDuration(80).withEndAction {
                set()
                icon.animate().rotation(0f).setDuration(120).start()
            }.start()
        }.start()
        icon.scaleX = 0.8f
        icon.scaleY = 0.8f
        icon.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(2.5f)).start()
    }
}

/* ---------- boosts ---------- */

object Boosts {
    private const val P = "passkal_v35_boosts"

    fun barHiddenUntil(ctx: Context, id: Long): Long = ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getLong("h$id", 0L)

    fun hideBar(ctx: Context, id: Long) {
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putLong("h$id", System.currentTimeMillis() + 3 * 3600_000L).apply()
    }

    fun mine(ctx: Context, id: Long): Boolean = ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getBoolean("m$id", false)

    fun setMine(ctx: Context, id: Long) {
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putBoolean("m$id", true).apply()
    }

    /** v45: the boost didn't count (refused or no internet): the button comes back. */
    fun clearMine(ctx: Context, id: Long) {
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().remove("m$id").apply()
    }

    /** v45: your own channel (you own it or are one of its admins): it can't be boosted by you. */
    fun own(ctx: Context, ch: Channel): Boolean =
        ch.owned || ch.perms.isNotEmpty() || ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getBoolean("o${ch.id}", false)

    fun setOwn(ctx: Context, id: Long, on: Boolean) {
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putBoolean("o$id", on).apply()
    }

    /** The bar on top of the channel: "Boost this channel ⚡" with ✕ (comes back after 3 hours). */
    fun bar(a: V3Activity, s: Mg, ch: Channel, host: FrameLayout) {
        host.removeAllViews()
        if (!ch.cloud || ch.official || own(a, ch) || mine(a, ch.id) || System.currentTimeMillis() < barHiddenUntil(a, ch.id)) return
        val r = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(s.surfaceContainer)
            setPadding(a.dp(14), a.dp(6), a.dp(4), a.dp(6))
            minimumHeight = a.dp(52)
            isClickable = true
            background = ripple(s.onSurface, android.graphics.drawable.ColorDrawable(s.surfaceContainer), null)
            setOnClickListener { BoostSheet(a, ch) { bar(a, s, ch, host) }.show() }
        }
        r.addView(IconBox.svg(a, s, Icons35.BOLT, s.primary, 34, 20))
        val t = a.column()
        t.addView(a.text(Tx35.boostBarTitle, Ty.titleSmall, s.primary, 1))
        t.addView(a.text(Tx35.boostBarSub, Ty.bodySmall, s.onSurfaceVariant, 1))
        r.addView(t, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        r.addView(a.iconButton(R.drawable.ic_close, s.onSurfaceVariant, Txt.close) {
            hideBar(a, ch.id)
            r.animate().alpha(0f).translationY(-a.dpf(10f)).setDuration(180).withEndAction { host.removeAllViews() }.start()
        })
        host.addView(r, FrameLayout.LayoutParams(MATCH, WRAP))
        r.alpha = 0f
        r.animate().alpha(1f).setDuration(220).start()
    }
}

/** The boost sheet: a bolt that draws itself, the count, the button; thanks on behalf of the owner. */
class BoostSheet(private val a: V3Activity, private val ch: Channel, private val done: () -> Unit) : MgSheet(a) {
    private val count = a.text("", Ty.headlineSmall, s.onSurface, 1).apply { gravity = Gravity.CENTER }
    private val btn = a.text(Tx35.boostButton, Ty.labelLarge, s.onPrimary, 1)

    init {
        val col = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(a.dp(24), 0, a.dp(24), a.dp(20)) }
        val bolt = BoltDraw(a, s)
        col.addView(bolt, lp(a.dp(96), a.dp(96)))
        col.addView(a.text(Tx35.boostTitle, Ty.headlineSmall, s.onSurface, 2).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        col.addView(a.text(Tx35.boostBody, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        col.addView(count, lp(MATCH, WRAP).apply { topMargin = a.dp(14) })
        col.addView(a.text(Tx35.boostCount, Ty.labelMedium, s.onSurfaceVariant, 1).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
        btn.apply {
            gravity = Gravity.CENTER
            background = ripple(s.onPrimary, rounded(s.primary, a.dpf(26f)), rounded(s.primary, a.dpf(26f)))
            isClickable = true
            setOnClickListener { boost() }
        }
        col.addView(btn, lp(MATCH, a.dp(52)).apply { topMargin = a.dp(18) })
        content.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        val n = ChExtra.boosts(a, ch.id)
        showCount(n, false)
        if (Boosts.own(a, ch)) ownDone() else if (Boosts.mine(a, ch.id)) mineDone()
        bolt.post { bolt.play() }
        Api.call(a, "POST", "/v1/boosts/get", JSONObject().put("channel", ch.id)) { r ->
            val d = r.data ?: return@call
            if (!r.ok) return@call
            ChExtra.put(a, ch.id, "boosts", d.optInt("count"))
            showCount(d.optInt("count"), true)
            // v45: the server says whether it's your own channel (owner or admin): then there's no Boost button.
            if (d.has("own")) Boosts.setOwn(a, ch.id, d.optBoolean("own"))
            if (d.optBoolean("own")) ownDone()
            else if (d.optBoolean("mine")) { Boosts.setMine(a, ch.id); mineDone() }
        }
    }

    /** v45: your own channel: the button is off and says why. */
    private fun ownDone() {
        btn.text = Tx45.ownChannel
        btn.isClickable = false
        btn.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = a.dpf(26f)
            setColor(alpha(s.onSurface, 0.06f))
        }
        btn.setTextColor(s.onSurfaceVariant)
    }

    private fun showCount(n: Int, animate: Boolean) {
        if (!animate) { count.text = Fmt.count(n); return }
        val from = count.text.toString().filter { it.isDigit() }.toIntOrNull() ?: 0
        ValueAnimator.ofInt(from, n).apply {
            duration = 500
            addUpdateListener { count.text = Fmt.count(it.animatedValue as Int) }
            start()
        }
    }

    private fun mineDone() {
        btn.text = "✓  " + Tx35.boostDone
        btn.isClickable = false
        // v37: clearly visible when already boosted: an outlined button, not a dark block.
        btn.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = a.dpf(26f)
            setColor(alpha(s.onSurface, 0.06f))
            setStroke(a.dp(2), alpha(s.onSurface, 0.45f))
        }
        btn.setTextColor(s.onSurface)
    }

    private fun boost() {
        if (!Once.ok("boost_" + ch.id)) return
        // v45: your own channel is boosted by other people only.
        if (Boosts.own(a, ch)) {
            ownDone()
            return a.errorNote(Tx45.ownChannel)
        }
        // At once: counted on screen; the server confirms.
        Boosts.setMine(a, ch.id)
        val before = ChExtra.boosts(a, ch.id)
        showCount(before + 1, true)
        mineDone()
        a.note(String.format(Locale.US, Tx35.boostThanks, ch.title))
        Api.call(a, "POST", "/v1/boosts/add", JSONObject().put("channel", ch.id)) { r ->
            val d = r.data
            if (r.ok && d != null) {
                ChExtra.put(a, ch.id, "boosts", d.optInt("count"))
                showCount(d.optInt("count"), true)
            } else if (!r.ok && r.error != "already") {
                // v45: not counted (your own channel, too fast, no internet): the count and the button come back.
                Boosts.clearMine(a, ch.id)
                showCount(before, true)
                if (r.error == "own_channel") {
                    Boosts.setOwn(a, ch.id, true)
                    ownDone()
                } else {
                    resetButton()
                }
                a.errorNote(Cloud.message(r.error ?: "network"))
            }
            done()
        }
    }

    /** v45: the Boost button as it was before the tap (the boost didn't count). */
    private fun resetButton() {
        btn.text = Tx35.boostButton
        btn.isClickable = true
        btn.background = ripple(s.onPrimary, rounded(s.primary, a.dpf(26f)), rounded(s.primary, a.dpf(26f)))
        btn.setTextColor(s.onPrimary)
    }
}

/** ⚡ drawn stroke by stroke, then filled (the sheet's opening animation). */
class BoltDraw(ctx: Context, private val s: Mg) : View(ctx) {
    private val path = SvgPath.parse(Icons35.BOLT)
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val m = android.graphics.Matrix()
    private val drawn = android.graphics.Path()
    private val pm = android.graphics.PathMeasure()

    fun play() {
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: android.graphics.Canvas) {
        val k = minOf(width, height) / 24f
        m.setScale(k, k)
        val p = android.graphics.Path(path)
        p.transform(m)
        val cx = width / 2f
        val cy = height / 2f
        paint.style = android.graphics.Paint.Style.FILL
        paint.color = alpha(s.primary, 0.14f)
        c.drawCircle(cx, cy, minOf(width, height) / 2f * (0.6f + 0.4f * t), paint)
        pm.setPath(p, false)
        drawn.reset()
        var len = 0f
        do { len += pm.length } while (pm.nextContour())
        pm.setPath(p, false)
        var left = len * minOf(1f, t * 1.4f)
        do {
            val l = pm.length
            pm.getSegment(0f, minOf(l, left), drawn, true)
            left -= l
        } while (left > 0 && pm.nextContour())
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = k * 1.2f
        paint.strokeJoin = android.graphics.Paint.Join.ROUND
        paint.color = s.primary
        c.drawPath(drawn, paint)
        if (t > 0.6f) {
            paint.style = android.graphics.Paint.Style.FILL
            paint.alpha = ((t - 0.6f) / 0.4f * 255).toInt().coerceIn(0, 255)
            c.drawPath(p, paint)
            paint.alpha = 255
        }
    }
}

/**
 * v35: the boost card on the channel's page, for everyone: a ⚡ in a soft circle, what a boost is, how many boosts
 * the channel has (a number only: no names, no pictures), and the Boost button for visitors who haven't.
 */
object BoostCard {
    fun make(a: V3Activity, s: Mg, ch: Channel): View? {
        if (!ch.cloud || ch.official || !Backend.REMOTE) return null
        val card = a.column().apply {
            background = rounded(s.surfaceContainer, a.dpf(16f))
            setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8))
            isClickable = true
            foreground = rippleRound(s.onSurface, a.dpf(16f))
            setOnClickListener { BoostSheet(a, ch) { }.show() }
        }
        val head = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(IconBox.svg(a, s, Icons35.BOLT, s.primary, IconBox.ROW, IconBox.ICON))
        val t = a.column()
        t.addView(a.text(Tx35.boostTitle, Ty.titleSmall, s.onSurface, 1))
        val n = a.text(String.format(Locale.US, Tx35.boostCardCount, Fmt.count(ChExtra.boosts(a, ch.id))), Ty.labelLarge, s.primary, 1)
        t.addView(n)
        head.addView(t, lp(WRAP, WRAP).apply { marginStart = a.dp(10) })
        var boostBtn: View? = null
        if (!Boosts.own(a, ch)) {
            val done = Boosts.mine(a, ch.id)
            val b = a.text(if (done) "✓ " + Tx35.boostedShort else Tx35.boostButton, Ty.labelLarge, if (done) s.onSurface else s.onPrimary, 1).apply {
                gravity = Gravity.CENTER
                setPadding(a.dp(16), 0, a.dp(16), 0)
                background = if (done) android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = a.dpf(18f)
                    setStroke(a.dp(2), alpha(s.onSurface, 0.45f))
                } else rounded(s.primary, a.dpf(18f))
            }
            head.addView(b, lp(WRAP, a.dp(32)).apply { marginStart = a.dp(12) })
            boostBtn = b
        }
        card.addView(head, lp(MATCH, WRAP))
        // The latest count (one small ask).
        Api.call(a, "POST", "/v1/boosts/get", JSONObject().put("channel", ch.id)) { r ->
            val d = r.data ?: return@call
            if (!r.ok || a.isFinishing) return@call
            ChExtra.put(a, ch.id, "boosts", d.optInt("count"))
            if (d.optBoolean("mine")) Boosts.setMine(a, ch.id)
            // v45: your own channel (owner or admin): no Boost button on its card.
            if (d.has("own")) Boosts.setOwn(a, ch.id, d.optBoolean("own"))
            if (d.optBoolean("own")) boostBtn?.visibility = View.GONE
            n.text = String.format(Locale.US, Tx35.boostCardCount, Fmt.count(d.optInt("count")))
        }
        return card
    }
}

/** ⚡ next to the channel's name (any boost): a tap explains what it means. */
object BoltBadge {
    fun make(a: V3Activity, s: Mg, ch: Channel): View {
        val f = FrameLayout(a).apply {
            background = ripple(s.onSurface, null, oval(Color.WHITE))
            isClickable = true
            addView(SvgIcon(a, Icons35.BOLT, s.primary), flp(a.dp(16), a.dp(16), Gravity.CENTER))
            setOnClickListener {
                Confirm35.show(a, s, Tx35.boltTitle, String.format(Locale.US, Tx35.boltBody, Fmt.count(ChExtra.boosts(a, ch.id))), Tx35.boostButton, Txt.close, danger = false) {
                    BoostSheet(a, ch) {}.show()
                }
            }
        }
        f.scaleX = 0f
        f.scaleY = 0f
        f.post { f.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start() }
        return f
    }
}

/* ---------- after joining: welcome message (only you, 3 minutes) + similar channels ---------- */

object AfterJoin {
    private val welcome = HashMap<Long, Pair<String, Long>>()

    fun welcomed(chId: Long, text: String) {
        if (text.isNotBlank()) welcome[chId] = text to System.currentTimeMillis()
    }

    /** The welcome note, while its 3 minutes last (never in the posts, no notification, nobody else sees it). */
    fun note(a: V3Activity, s: Mg, ch: Channel): View? {
        val (text, at) = welcome[ch.id] ?: return null
        val left = 180_000L - (System.currentTimeMillis() - at)
        if (left <= 0) { welcome.remove(ch.id); return null }
        val wrap = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        wrap.addView(a.text(Tx48.joinedPill, Ty.labelLarge, s.onSurface, 1).apply {
            gravity = Gravity.CENTER
            background = rounded(alpha(s.surfaceContainerHighest, 0.92f), a.dpf(16f))
            setPadding(a.dp(14), a.dp(6), a.dp(14), a.dp(6))
        }, lp(WRAP, WRAP).apply { bottomMargin = a.dp(8) })
        val card = a.column().apply {
            background = rounded(alpha(s.surfaceContainerHigh, 0.97f), a.dpf(18f))
            setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(8))
        }
        val head = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(a.text(Tx35.welcomeFrom + " " + ch.title, Ty.titleSmall, s.primary, 1), lp(0, WRAP, 1f))
        head.addView(a.icon(R.drawable.ic_visibility, s.onSurfaceVariant, 14), lp(a.dp(14), a.dp(14)).apply { marginStart = a.dp(6) })
        head.addView(a.text(Tx35.welcomeOnlyYou, Ty.labelSmall, s.onSurfaceVariant, 1), lp(WRAP, WRAP).apply { marginStart = a.dp(4) })
        card.addView(head)
        card.addView(a.text(text, Ty.bodyLarge, s.onSurface), lp(MATCH, WRAP).apply { topMargin = a.dp(6) })
        wrap.addView(card, lp(WRAP, WRAP))
        val fade = Runnable {
            wrap.animate().alpha(0f).translationY(-a.dpf(8f)).setDuration(300).withEndAction { (wrap.parent as? ViewGroup)?.removeView(wrap) }.start()
            welcome.remove(ch.id)
        }
        wrap.postDelayed(fade, left)
        return wrap
    }

    /** Up to 6 channels like this one (50 members or more), under the chat after you join. */
    fun similar(a: V3Activity, s: Mg, ch: Channel, host: FrameLayout) {
        Api.call(a, "POST", "/v1/channels/similar", JSONObject().put("id", ch.id)) { r ->
            val arr = r.data?.optJSONArray("channels") ?: return@call
            if (!r.ok || arr.length() == 0 || a.isFinishing) return@call
            host.removeAllViews()
            val box = a.column().apply {
                setBackgroundColor(s.surfaceContainer)
                setPadding(0, a.dp(8), 0, a.dp(8))
            }
            val head = a.row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(16), 0, a.dp(4), 0) }
            head.addView(a.text(Tx35.similarTitle, Ty.titleSmall, s.onSurface, 1), lp(0, WRAP, 1f))
            head.addView(a.iconButton(R.drawable.ic_close, s.onSurfaceVariant, Txt.close) {
                box.animate().alpha(0f).setDuration(160).withEndAction { host.removeAllViews() }.start()
            })
            box.addView(head)
            val row = a.row().apply { setPadding(a.dp(8), 0, a.dp(8), 0) }
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val c = Cloud.fromJson(o, owned = false)
                c.photoKey = o.optString("photo")
                val cell = a.column().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = rippleRound(s.onSurface, a.dpf(16f))
                    isClickable = true
                    setPadding(a.dp(6), a.dp(6), a.dp(6), a.dp(6))
                    setOnClickListener { if (Once.ok("open_similar")) a.open(V3ChannelActivity::class.java, Cloud.openable(a, c).id) }
                }
                val av = AvatarView(a, c.title, 52, null)
                cell.addView(av)
                if (c.photoKey.isNotEmpty()) RoomPics.into(a, c.photoKey, av)
                cell.addView(a.text(c.title, Ty.labelMedium, s.onSurface, 1).apply { gravity = Gravity.CENTER; maxWidth = a.dp(76) }, lp(WRAP, WRAP).apply { topMargin = a.dp(4) })
                cell.addView(a.text(Fmt.count(o.optInt("subscribers")), Ty.labelSmall, s.onSurfaceVariant, 1), lp(WRAP, WRAP))
                row.addView(cell, lp(a.dp(84), WRAP))
            }
            val hs = HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false }
            hs.addView(row)
            box.addView(hs, lp(MATCH, WRAP))
            host.addView(box, FrameLayout.LayoutParams(MATCH, WRAP))
            box.translationY = a.dpf(40f)
            box.alpha = 0f
            box.animate().translationY(0f).alpha(1f).setDuration(260).start()
        }
    }
}

/** v35: who is restricted in a channel (known from the server; changed at once, the server follows). */
object Restricts {
    private val known = HashMap<Long, HashMap<String, Boolean>>()
    private val mine = HashMap<Long, Boolean>()

    /** v35: am I restricted here? (asked once per channel while the app is open; the server decides anyway). */
    fun me(ctx: Context, ch: Channel, done: (Boolean) -> Unit) {
        mine[ch.id]?.let { return done(it) }
        if (!ch.cloud || !Backend.REMOTE || ch.owned || ch.can("post")) return done(false)
        Api.call(ctx, "POST", "/v1/channels/restricted", JSONObject().put("id", ch.id)) { r ->
            if (!r.ok) return@call
            val on = r.data?.optBoolean("on") == true
            mine[ch.id] = on
            done(on)
        }
    }

    fun markMe(chId: Long, on: Boolean) {
        mine[chId] = on
    }

    /**
     * The bar that takes the place of the message box (like a muted chat): "The channel's admins or its owner
     * restricted you", with a small shield — instead of a red error each time.
     */
    fun bar(a: V3Activity, s: Mg): View {
        val r = a.row().apply {
            gravity = Gravity.CENTER
            setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14))
            minimumHeight = a.dp(56)
        }
        r.addView(SvgIcon(a, Icons35.SHIELD, s.onSurfaceVariant), lp(a.dp(18), a.dp(18)))
        r.addView(a.text(Tx35.restrictedBar, Ty.bodyMedium, s.onSurfaceVariant, 3).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { marginStart = a.dp(8) })
        return r
    }

    fun has(ch: Long, uid: String): Boolean = known[ch]?.get(uid) == true

    fun check(ctx: Context, ch: Long, uid: String) {
        if (known[ch]?.containsKey(uid) == true) return
        Api.call(ctx, "POST", "/v1/channels/restricted", JSONObject().put("id", ch).put("uid", uid)) { r ->
            if (r.ok) known.getOrPut(ch) { HashMap() }[uid] = r.data?.optBoolean("on") == true
        }
    }

    fun toggle(a: V3Activity, ch: Channel, uid: String, name: String, on: Boolean) {
        known.getOrPut(ch.id) { HashMap() }[uid] = on
        a.note(String.format(java.util.Locale.US, if (on) Tx35.restrictDone else Tx35.unrestrictDone, name))
        Api.call(a, "POST", "/v1/channels/restrict", JSONObject().put("id", ch.id).put("uid", uid).put("on", on)) { r ->
            if (!r.ok) {
                known[ch.id]?.put(uid, !on)
                if (!a.isFinishing) a.errorNote(Cloud.message(r.error ?: "network"))
            }
        }
    }
}
