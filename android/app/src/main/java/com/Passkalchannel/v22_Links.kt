// v22: private channels. Temporary invite links (how many people, for how long; off at once; who came in),
// "approve new members" with a requests list (accept / refuse / refuse + 7 days), and the fireworks a link
// shows when it has run out. Everything is decided by the server; this screen only asks and shows.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** Channels where this phone has a join request waiting. */
object JoinRequests {
    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v22_req_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)
    fun has(ctx: Context, id: Long): Boolean = p(ctx).getBoolean("r$id", false)
    fun set(ctx: Context, id: Long, on: Boolean) {
        if (on) p(ctx).edit().putBoolean("r$id", true).apply() else p(ctx).edit().remove("r$id").apply()
    }
}

object LinkIcons {
    const val LINK = "M3.9,12c0,-1.71 1.39,-3.1 3.1,-3.1h4V7H7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5h4v-1.9H7c-1.71,0 -3.1,-1.39 -3.1,-3.1zM8,13h8v-2H8v2zm9,-6h-4v1.9h4c1.71,0 3.1,1.39 3.1,3.1s-1.39,3.1 -3.1,3.1h-4V17h4c2.76,0 5,-2.24 5,-5s-2.24,-5 -5,-5z"
    const val TIMER = "M15,1H9v2h6V1zM11,14h2V8h-2v6zM19.03,7.39l1.42,-1.42c-0.43,-0.51 -0.9,-0.99 -1.41,-1.41l-1.42,1.42C16.07,4.74 14.12,4 12,4c-4.97,0 -9,4.03 -9,9s4.02,9 9,9 9,-4.03 9,-9c0,-2.12 -0.74,-4.07 -1.97,-5.61zM12,20c-3.87,0 -7,-3.13 -7,-7s3.13,-7 7,-7 7,3.13 7,7 -3.13,7 -7,7z"
    const val PERSON_ADD = "M15,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4zM6,10V7H4v3H1v2h3v3h2v-3h3v-2H6zM15,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z"
    const val MORE = "M12,8c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2zM12,16c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z"
}

/** The link icon; when the link has run out it goes off like fireworks once, then stays dimmed. */
class LinkBadge(ctx: Context, private val color: Int, private var dead: Boolean) : View(ctx) {
    private val src = SvgPath.parse(LinkIcons.LINK)
    private val path = Path()
    private val m = android.graphics.Matrix()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = -1f
    private val sparks = Array(18) { i -> floatArrayOf((i * 20f + (i % 3) * 7f) * (Math.PI / 180f).toFloat(), 0.55f + (i % 4) * 0.15f) }
    private val colors = intArrayOf(0xFFFF5252.toInt(), 0xFFFFD740.toInt(), 0xFF69F0AE.toInt(), 0xFF40C4FF.toInt(), 0xFFE040FB.toInt(), 0xFFFF6E40.toInt())

    fun burst() {
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1300
            interpolator = LinearInterpolator()
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { t = -1f; invalidate() }
            })
            start()
        }
    }

    fun setDead(on: Boolean) {
        dead = on
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val icon = w * 0.5f
        p.style = Paint.Style.FILL
        p.color = if (dead) alpha(color, 0.35f) else color
        m.setScale(icon / 24f, icon / 24f)
        m.postTranslate(cx - icon / 2f, cy - icon / 2f)
        src.transform(m, path)
        c.drawPath(path, p)
        if (t < 0f) return
        // Two bursts, a little apart: sparks fly out, fall a little and fade.
        for (k in 0..1) {
            val local = ((t - k * 0.25f) / 0.75f).coerceIn(0f, 1f)
            if (local <= 0f) continue
            val fade = 1f - local
            sparks.forEachIndexed { i, s ->
                val r = w * 0.5f * s[1] * (1f - (1f - local) * (1f - local))
                val x = cx + cos(s[0] + k * 0.3f) * r
                val y = cy + sin(s[0] + k * 0.3f) * r + local * local * h * 0.12f
                p.color = alpha(colors[(i + k * 2) % colors.size], fade)
                c.drawCircle(x, y, w * 0.035f * (1f - local * 0.5f), p)
            }
        }
        if (t < 0.3f) {
            p.color = alpha(Color.WHITE, 1f - t / 0.3f)
            c.drawCircle(cx, cy, w * 0.08f, p)
        }
    }
}

private fun timeLeft(ms: Long): String {
    val m = ms / 60000L
    return when {
        m >= 1440 -> String.format(Locale.US, "%dd %dh", m / 1440, (m % 1440) / 60)
        m >= 60 -> String.format(Locale.US, "%dh %dm", m / 60, m % 60)
        else -> String.format(Locale.US, "%dm", maxOf(1L, m))
    }
}

private fun linkState(o: JSONObject): String = when {
    o.optBoolean("off") -> Tx6.linkOffNow
    o.optInt("max") > 0 && o.optInt("used") >= o.optInt("max") -> Tx6.linkFull
    o.optBoolean("dead") -> Tx6.linkEnded
    else -> ""
}

/** Your private channel: approve-before-join, requests, temporary links. */
class LinksSheet(private val a: V3Activity, private val ch: Channel) : MgSheet(a, 0.9f) {
    private val list = a.column()
    private val status = a.text("", Ty.bodyMedium, s.onSurfaceVariant, 3).apply { gravity = Gravity.CENTER }
    private val approveSw = IosSwitch(a, s.dark)
    private val reqCount = a.text("", Ty.labelLarge, s.onPrimary, 1).apply {
        gravity = Gravity.CENTER
        setPadding(a.dp(8), 0, a.dp(8), 0)
        visibility = View.GONE
    }
    private val burstAfter = HashSet<String>()

    init {
        val col = a.column().apply { setPadding(a.dp(16), 0, a.dp(16), a.dp(12)) }
        col.addView(a.text(Tx6.linksRow, Ty.titleLarge, s.onSurface, 1), lp(MATCH, WRAP).apply { bottomMargin = a.dp(10) })
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        val inner = a.column()

        val top = a.card(s)
        val rr = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
            isClickable = true
            background = rippleRect(s.onSurface)
            setOnClickListener { RequestsSheet(a, ch) { n -> drawReq(n) }.show() }
        }
        rr.addView(bubble(Icons20.PEOPLE, s.tertiary))
        val rt = a.column()
        rt.addView(a.text(Tx6.reqRow, Ty.bodyLarge, s.onSurface, 1))
        rt.addView(a.text(Tx6.reqRowSub, Ty.bodySmall, s.onSurfaceVariant, 1))
        rr.addView(rt, lp(0, WRAP, 1f).apply { marginStart = a.dp(14) })
        reqCount.background = rounded(s.primary, a.dpf(12f))
        rr.addView(reqCount, lp(WRAP, a.dp(24)))
        top.addView(rr)
        inner.addView(top, lp(MATCH, WRAP))

        val newBtn = a.row().apply {
            gravity = Gravity.CENTER
            background = rippleRound(s.onPrimary, a.dpf(24f), s.primary)
            isClickable = true
            setOnClickListener { LinkCreateSheet(a, ch) { p, m -> create(p, m) }.show() }
            minimumHeight = a.dp(48)
        }
        newBtn.addView(SvgIcon(a, LinkIcons.LINK, s.onPrimary), lp(a.dp(20), a.dp(20)))
        newBtn.addView(a.text(Tx6.linkNew, Ty.labelLarge, s.onPrimary, 1), lp(WRAP, WRAP).apply { marginStart = a.dp(8) })
        inner.addView(newBtn, lp(MATCH, WRAP).apply { topMargin = a.dp(16); bottomMargin = a.dp(8) })
        inner.addView(list, lp(MATCH, WRAP))
        inner.addView(status, lp(MATCH, WRAP).apply { topMargin = a.dp(20); bottomMargin = a.dp(20) })
        scroll.addView(inner)
        col.addView(scroll, lp(MATCH, 0, 1f))
        content.addView(col, flp(MATCH, MATCH))
        load()
        Api.call(a, "POST", "/v1/requests/list", JSONObject().put("channel", ch.id)) { r ->
            if (r.ok) drawReq(r.data?.optJSONArray("requests")?.length() ?: 0)
        }
    }

    private fun bubble(d: String, color: Int): View = FrameLayout(a).apply {
        background = rounded(alpha(color, 0.16f), a.dpf(11f))
        addView(SvgIcon(a, d, color), flp(a.dp(20), a.dp(20), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(a.dp(36), a.dp(36))
    }

    private fun drawReq(n: Int) {
        reqCount.text = n.toString()
        reqCount.visibility = if (n > 0) View.VISIBLE else View.GONE
    }

    private fun setApprove(on: Boolean) {
        approveSw.setChecked(on, true)
        Api.call(a, "POST", "/v1/requests/approve", JSONObject().put("channel", ch.id).put("on", on)) { r ->
            if (!r.ok) {
                approveSw.setChecked(!on, true)
                a.errorNote(Cloud.message(r.error ?: "network"))
            }
        }
    }

    private fun load() {
        list.removeAllViews()
        repeat(3) { list.addView(Skeleton.row(a, s).apply { tag = "sk" }, lp(MATCH, WRAP)) }
        Api.call(a, "POST", "/v1/links/list", JSONObject().put("channel", ch.id)) { r ->
            list.removeAllViews()
            val d = r.data
            if (!r.ok || d == null) {
                status.text = if (r.error == "not_private") Tx6.linkPrivateOnly else Cloud.message(r.error ?: "network")
                status.visibility = View.VISIBLE
                return@call
            }
            approveSw.setChecked(d.optBoolean("approve"), false)
            val arr = d.optJSONArray("links")
            for (i in 0 until (arr?.length() ?: 0)) arr!!.optJSONObject(i)?.let { list.addView(row(it), lp(MATCH, WRAP)) }
            status.text = Tx6.linkNone
            status.visibility = if ((arr?.length() ?: 0) <= 1) View.VISIBLE else View.GONE
        }
    }

    private fun create(p: Int, m: Int) {
        status.visibility = View.GONE
        val ph = Skeleton.row(a, s)
        val at = if (list.childCount > 0 && (list.getChildAt(0).tag as? String) == "main") 1 else 0
        list.addView(ph, at, lp(MATCH, WRAP))
        Api.call(a, "POST", "/v1/links/create", JSONObject().put("channel", ch.id).put("max", p).put("minutes", m)) { r ->
            list.removeView(ph)
            val l = r.data?.optJSONObject("link")
            if (!r.ok || l == null) return@call a.errorNote(if (r.error == "link_limit") Tx6.linkLimit else Cloud.message(r.error ?: "network"))
            added(l)
        }
    }

    private fun clearDead(code: String, holder: View) {
        holder.animate().alpha(0f).setDuration(160).withEndAction { list.removeView(holder) }.start()
        Api.call(a, "POST", "/v1/links/clear", JSONObject().put("channel", ch.id).put("code", code)) { r ->
            if (!r.ok) {
                a.errorNote(Cloud.message(r.error ?: "network"))
                load()
            }
        }
    }

    private fun added(o: JSONObject) {
        status.visibility = View.GONE
        val v = row(o)
        val at = if (list.childCount > 0 && (list.getChildAt(0).tag as? String) == "main") 1 else 0
        list.addView(v, at, lp(MATCH, WRAP))
        v.alpha = 0f
        v.translationY = -a.dpf(12f)
        v.animate().alpha(1f).translationY(0f).setDuration(260).start()
        a.copyNote(PublicLink.inviteWeb(o.optString("code")), Tx3.linkCopied)
    }

    private fun row(o: JSONObject): View {
        val code = o.optString("code")
        val main = o.optBoolean("main")
        val link = PublicLink.inviteWeb(code)
        val box = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(12), a.dp(10), a.dp(4), a.dp(10))
            background = rounded(s.surfaceContainerHigh, a.dpf(18f))
            tag = if (main) "main" else code
        }
        val dead = o.optBoolean("dead")
        val badge = LinkBadge(a, if (main) s.primary else s.tertiary, dead)
        box.addView(badge, lp(a.dp(44), a.dp(44)))
        val texts = a.column()
        texts.addView(a.text(if (main) Tx6.linkMain else link, Ty.bodyLarge, if (dead) s.onSurfaceVariant else s.onSurface, 1).apply {
            textDirection = View.TEXT_DIRECTION_LTR
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        })
        val info = a.text("", Ty.bodySmall, s.onSurfaceVariant, 1)
        texts.addView(info)
        fun drawInfo(x: JSONObject) {
            val used = x.optInt("used")
            val max = x.optInt("max")
            val parts = ArrayList<String>()
            parts.add(if (max > 0) String.format(Locale.US, Tx6.linkJoinedOf, used, max) else String.format(Locale.US, Tx6.linkJoined, used))
            val st = linkState(x)
            if (st.isNotEmpty()) parts.add(st)
            else if (x.optLong("until") > 0) parts.add(String.format(Locale.US, Tx6.linkEndsIn, timeLeft(x.optLong("until") - System.currentTimeMillis())))
            else if (!main) parts.add(Tx6.linkNoTime)
            info.text = parts.joinToString(" · ")
            info.setTextColor(if (st.isNotEmpty()) s.error else s.onSurfaceVariant)
        }
        drawInfo(o)
        box.addView(texts, lp(0, WRAP, 1f).apply { marginStart = a.dp(10) })
        lateinit var more: View
        more = FrameLayout(a).apply {
            background = ripple(s.onSurface, null, oval(Color.WHITE))
            isClickable = true
            contentDescription = Txt.more
            addView(SvgIcon(a, LinkIcons.MORE, s.onSurfaceVariant), flp(a.dp(22), a.dp(22), Gravity.CENTER))
            setOnClickListener {
                val acts = ArrayList<SheetAction>()
                if (!o.optBoolean("dead")) acts.add(SheetAction(Tx6.linkCopyRow, R.drawable.ic_content_copy) { a.copyNote(link, Tx3.linkCopied) })
                acts.add(SheetAction(Tx6.linkWho, R.drawable.ic_person) { LinkJoinsSheet(a, ch, code).show() })
                if (!main && !o.optBoolean("dead")) acts.add(SheetAction(Tx6.linkDisable, R.drawable.ic_block, danger = true) { disable(code, badge) { x -> o.put("dead", true).put("off", true); drawInfo(x) } })
                MgMenu.show(more, s, acts)
            }
        }
        if (dead && !main) {
            val trash = FrameLayout(a).apply {
                background = ripple(s.onSurface, null, oval(Color.WHITE))
                isClickable = true
                contentDescription = Tx61.linkDelete
                addView(SvgIcon(a, Icons35.DELETE, s.onSurfaceVariant), flp(a.dp(22), a.dp(22), Gravity.CENTER))
                setOnClickListener { clearDead(code, box.parent as View) }
            }
            box.addView(trash, lp(a.dp(44), a.dp(44)))
        } else box.addView(more, lp(a.dp(44), a.dp(44)))
        box.isClickable = true
        box.setOnClickListener { if (!o.optBoolean("dead")) a.copyNote(link, Tx3.linkCopied) else LinkJoinsSheet(a, ch, code).show() }
        val holder = FrameLayout(a).apply { setPadding(0, a.dp(4), 0, a.dp(4)) }
        holder.addView(box, flp(MATCH, WRAP))
        // A link that ran out while you weren't looking: fireworks once.
        if (dead && !main && !o.optBoolean("off") && code !in burstAfter) {
            burstAfter.add(code)
            badge.postDelayed({ badge.burst() }, 350)
        }
        // A link that runs out while this list is open: fireworks then.
        val until = o.optLong("until")
        if (!dead && until > 0) {
            val wait = until - System.currentTimeMillis()
            if (wait in 1..(30 * 60_000L)) badge.postDelayed({
                if (!badge.isAttachedToWindow) return@postDelayed
                o.put("dead", true)
                badge.setDead(true)
                badge.burst()
                drawInfo(o)
            }, wait)
        }
        return holder
    }

    private fun disable(code: String, badge: LinkBadge, done: (JSONObject) -> Unit) {
        Confirm35.show(a, s, Tx6.linkDisable, Tx6.linkDisableBody, Tx6.linkDisable, Txt.close) {
                badge.setDead(true)
                badge.burst()
                done(JSONObject().put("dead", true).put("off", true))
                Api.call(a, "POST", "/v1/links/revoke", JSONObject().put("channel", ch.id).put("code", code)) { r ->
                    if (!r.ok) {
                        a.errorNote(Cloud.message(r.error ?: "network"))
                        load()
                    }
                }
            }
    }
}

/** A new temporary link: three quick choices + "custom" for people, and for time. */
class LinkCreateSheet(private val a: V3Activity, private val ch: Channel, private val start: (Int, Int) -> Unit) : MgSheet(a) {
    private var people = 1
    private var minutes = 10
    private val peopleChips = ArrayList<Pair<Int, TextView>>()
    private val timeChips = ArrayList<Pair<Int, TextView>>()
    private val peopleField = field("1 – 100000", 6)
    private val timeField = field("1 – 5000", 4)
    // v35: the rule stays visible under the field (the hint inside disappears when you type).
    private val peopleBox = a.column()
    private val timeBox = a.column()
    private val go = PrimaryButton(a, s, Tx6.linkCreate) { create() }

    init {
        val col = a.column().apply { setPadding(a.dp(20), 0, a.dp(20), a.dp(16)) }
        col.addView(a.text(Tx6.linkNew, Ty.titleLarge, s.onSurface, 1), lp(MATCH, WRAP))
        col.addView(a.text(Tx6.linkPeople, Ty.titleSmall, s.onSurfaceVariant, 1), lp(MATCH, WRAP).apply { topMargin = a.dp(16) })
        col.addView(chips(listOf(1, 5, 10, -1), peopleChips, { if (it < 0) Tx6.linkCustom else it.toString() }) { v ->
            people = v
            peopleBox.visibility = if (v < 0) View.VISIBLE else View.GONE
            if (v < 0) peopleField.requestFocus()
        }, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        peopleBox.addView(peopleField, lp(MATCH, a.dp(48)))
        peopleBox.addView(a.text(Tx6.linkPeopleHint, Ty.bodySmall, s.onSurfaceVariant, 2), lp(MATCH, WRAP).apply { topMargin = a.dp(4); marginStart = a.dp(6) })
        col.addView(peopleBox, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        col.addView(a.text(Tx6.linkTime, Ty.titleSmall, s.onSurfaceVariant, 1), lp(MATCH, WRAP).apply { topMargin = a.dp(16) })
        col.addView(chips(listOf(10, 20, 30, -1), timeChips, { if (it < 0) Tx6.linkCustom else String.format(Locale.US, Tx6.linkMin, it) }) { v ->
            minutes = v
            timeBox.visibility = if (v < 0) View.VISIBLE else View.GONE
            if (v < 0) timeField.requestFocus()
        }, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        timeBox.addView(timeField, lp(MATCH, a.dp(48)))
        timeBox.addView(a.text(Tx6.linkMinHint, Ty.bodySmall, s.onSurfaceVariant, 2), lp(MATCH, WRAP).apply { topMargin = a.dp(4); marginStart = a.dp(6) })
        col.addView(timeBox, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        peopleBox.visibility = View.GONE
        timeBox.visibility = View.GONE
        col.addView(go, lp(MATCH, a.dp(52)).apply { topMargin = a.dp(20) })
        content.addView(col, flp(MATCH, WRAP))
        paint()
    }

    private fun field(hint: String, max: Int): EditText = EditText(a).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_NUMBER
        filters = arrayOf(android.text.InputFilter.LengthFilter(max))
        setTextColor(s.onSurface)
        setHintTextColor(s.onSurfaceVariant)
        textSize = 16f
        background = rounded(s.surfaceContainerHigh, a.dpf(14f))
        setPadding(a.dp(16), 0, a.dp(16), 0)
        textDirection = View.TEXT_DIRECTION_LTR
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
    }

    private fun chips(values: List<Int>, store: ArrayList<Pair<Int, TextView>>, label: (Int) -> String, pick: (Int) -> Unit): View {
        val row = a.row()
        values.forEach { v ->
            val t = a.text(label(v), Ty.labelLarge, s.onSurface, 1).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setOnClickListener {
                    pick(v)
                    paint()
                }
            }
            store.add(v to t)
            row.addView(t, lp(0, a.dp(44), 1f).apply { marginEnd = a.dp(6) })
        }
        return row
    }

    private fun paint() {
        fun one(list: List<Pair<Int, TextView>>, cur: Int) = list.forEach { (v, t) ->
            val on = v == cur
            t.background = if (on) rounded(s.primary, a.dpf(14f)) else stroke(a.dpf(14f), a.dp(1), s.outlineVariant)
            t.setTextColor(if (on) s.onPrimary else s.onSurface)
        }
        one(peopleChips, people)
        one(timeChips, minutes)
    }

    private fun create() {
        val p = if (people < 0) peopleField.text.toString().toIntOrNull() ?: 0 else people
        val m = if (minutes < 0) timeField.text.toString().toIntOrNull() ?: 0 else minutes
        if (p !in 1..100000) return a.errorNote(Tx6.linkPeopleHint)
        if (m !in 1..5000) return a.errorNote(Tx6.linkMinHint)
        close()
        start(p, m)
    }
}

/** Who came in by one link. */
class LinkJoinsSheet(private val a: V3Activity, private val ch: Channel, code: String) : MgSheet(a, 0.8f) {
    init {
        val col = a.column().apply { setPadding(a.dp(16), 0, a.dp(16), 0) }
        col.addView(a.text(Tx6.linkWho, Ty.titleLarge, s.onSurface, 1), lp(MATCH, WRAP).apply { bottomMargin = a.dp(8) })
        val list = a.column()
        val status = a.text("", Ty.bodyMedium, s.onSurfaceVariant, 2).apply { gravity = Gravity.CENTER }
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        val inner = a.column()
        inner.addView(list, lp(MATCH, WRAP))
        inner.addView(status, lp(MATCH, WRAP).apply { topMargin = a.dp(24) })
        scroll.addView(inner)
        col.addView(scroll, lp(MATCH, 0, 1f))
        content.addView(col, flp(MATCH, MATCH))
        repeat(4) { list.addView(Skeleton.row(a, s), lp(MATCH, WRAP)) }
        val df = android.text.format.DateFormat.getMediumDateFormat(a)
        val tf = android.text.format.DateFormat.getTimeFormat(a)
        Api.call(a, "POST", "/v1/links/joins", JSONObject().put("channel", ch.id).put("code", code)) { r ->
            list.removeAllViews()
            val arr = r.data?.optJSONArray("people")
            if (!r.ok || arr == null) {
                status.text = Cloud.message(r.error ?: "network")
                return@call
            }
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val row = a.row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(4), a.dp(8), 0, a.dp(8)) }
                val face = AvatarView(a, o.optString("name").ifEmpty { "?" }, 44)
                RoomPics.into(a, o.optString("photo"), face)
                row.addView(face)
                val t = a.column()
                t.addView(a.text(o.optString("name").ifEmpty { Tx6.membersNoName }, Ty.bodyLarge, s.onSurface, 1))
                val d = java.util.Date(o.optLong("at"))
                t.addView(a.text(df.format(d) + " · " + tf.format(d), Ty.bodySmall, s.onSurfaceVariant, 1))
                row.addView(t, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
                list.addView(row, lp(MATCH, WRAP))
            }
            status.text = if (arr.length() == 0) Tx6.linkWhoEmpty else ""
        }
    }
}

/** People asking to join: Accept (filled) / Refuse (outlined), ⋮ → refuse and block for 7 days. */
class RequestsSheet(private val a: V3Activity, private val ch: Channel, private val changed: (Int) -> Unit) : MgSheet(a, 0.88f) {
    private val list = a.column()
    private val status = a.text("", Ty.bodyMedium, s.onSurfaceVariant, 2).apply { gravity = Gravity.CENTER }
    private var count = 0

    init {
        val col = a.column().apply { setPadding(a.dp(16), 0, a.dp(16), 0) }
        col.addView(a.text(Tx6.reqRow, Ty.titleLarge, s.onSurface, 1), lp(MATCH, WRAP).apply { bottomMargin = a.dp(8) })
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        val inner = a.column()
        inner.addView(list, lp(MATCH, WRAP))
        inner.addView(status, lp(MATCH, WRAP).apply { topMargin = a.dp(24) })
        scroll.addView(inner)
        col.addView(scroll, lp(MATCH, 0, 1f))
        content.addView(col, flp(MATCH, MATCH))
        repeat(4) { list.addView(Skeleton.row(a, s), lp(MATCH, WRAP)) }
        Api.call(a, "POST", "/v1/requests/list", JSONObject().put("channel", ch.id)) { r ->
            list.removeAllViews()
            val arr = r.data?.optJSONArray("requests")
            if (!r.ok || arr == null) {
                status.text = Cloud.message(r.error ?: "network")
                return@call
            }
            count = arr.length()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.addView(row(it), lp(MATCH, WRAP)) }
            drawEmpty()
        }
    }

    private fun drawEmpty() {
        status.text = if (count == 0) Tx6.reqEmpty else ""
        changed(count)
    }

    private fun row(o: JSONObject): View {
        val uid = o.optString("uid")
        val name = o.optString("name").ifEmpty { Tx6.membersNoName }
        val box = a.column().apply {
            setPadding(a.dp(12), a.dp(12), a.dp(4), a.dp(12))
            background = rounded(s.surfaceContainerHigh, a.dpf(18f))
        }
        val top = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        val face = AvatarView(a, name, 46)
        RoomPics.into(a, o.optString("photo"), face)
        top.addView(face)
        val t = a.column()
        t.addView(a.text(name, Ty.bodyLarge, s.onSurface, 1))
        val d = java.util.Date(o.optLong("at"))
        t.addView(a.text(String.format(Locale.US, Tx6.reqAsked, android.text.format.DateFormat.getMediumDateFormat(a).format(d) + " · " +
            android.text.format.DateFormat.getTimeFormat(a).format(d)), Ty.bodySmall, s.onSurfaceVariant, 1))
        top.addView(t, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        lateinit var more: View
        more = FrameLayout(a).apply {
            background = ripple(s.onSurface, null, oval(Color.WHITE))
            isClickable = true
            contentDescription = Txt.more
            addView(SvgIcon(a, LinkIcons.MORE, s.onSurfaceVariant), flp(a.dp(22), a.dp(22), Gravity.CENTER))
            setOnClickListener {
                MgMenu.show(more, s, listOf(SheetAction(Tx6.reqBan7, R.drawable.ic_block, danger = true) {
                    Confirm35.show(a, s, Tx6.reqBan7, String.format(Locale.US, Tx6.reqBanBody, name), Tx6.reqBan7, Txt.close) { decide(uid, "ban", name, box) }
                }))
            }
        }
        top.addView(more, lp(a.dp(44), a.dp(44)))
        box.addView(top)
        val buttons = a.row().apply { setPadding(a.dp(58), a.dp(10), a.dp(8), 0) }
        val yes = a.text(Tx6.reqAccept, Ty.labelLarge, s.onPrimary, 1).apply {
            gravity = Gravity.CENTER
            background = rippleRound(s.onPrimary, a.dpf(18f), s.primary)
            isClickable = true
            setOnClickListener { decide(uid, "accept", name, box) }
        }
        val no = a.text(Tx6.reqReject, Ty.labelLarge, s.onSurface, 1).apply {
            gravity = Gravity.CENTER
            background = stroke(a.dpf(18f), a.dp(1), s.outline)
            isClickable = true
            setOnClickListener { decide(uid, "reject", name, box) }
        }
        buttons.addView(yes, lp(0, a.dp(38), 1f).apply { marginEnd = a.dp(8) })
        buttons.addView(no, lp(0, a.dp(38), 1f))
        box.addView(buttons)
        val holder = FrameLayout(a).apply { setPadding(0, a.dp(4), 0, a.dp(4)) }
        holder.addView(box, flp(MATCH, WRAP))
        return holder
    }

    private fun decide(uid: String, act: String, name: String, box: View) {
        if (box.tag == "busy") return
        box.tag = "busy"
        val holder = box.parent as? View ?: return
        if (act == "accept") {
            ch.subscribers += 1
            ch.version++
            a.note(String.format(Locale.US, Tx6.reqAccepted, name))
        } else a.note(Tx6.reqRefused)
        holder.animate().alpha(0f).translationX(if (act == "accept") a.dpf(40f) else -a.dpf(40f)).setDuration(180).withEndAction {
            list.removeView(holder)
            count = (count - 1).coerceAtLeast(0)
            drawEmpty()
        }.start()
        val send = {
        Api.call(a, "POST", "/v1/requests/decide", JSONObject().put("channel", ch.id).put("uid", uid).put("act", act)) { r ->
            if (r.ok) {
                if (act == "accept") {
                    ch.subscribers = r.data?.optInt("subscribers", ch.subscribers) ?: ch.subscribers
                    Demo.save(a)
                }
                return@call
            }
            if (act == "accept") ch.subscribers = (ch.subscribers - 1).coerceAtLeast(0)
            a.errorNote(Cloud.message(r.error ?: "network"))
        }
        }
        if (act == "accept" && ch.e2ee) {
            E2ee.add(a, ch, uid) { err ->
                if (err == null) send() else {
                    ch.subscribers = (ch.subscribers - 1).coerceAtLeast(0)
                    a.errorNote(if (err == "no_key") Tx63.e2eeNoKey else Tx63.e2eeFail)
                }
            }
        } else send()
    }
}

/** A hashtag: every public channel that used it (newest first). */
class HashtagSheet(private val a: V3Activity, tag: String) : MgSheet(a, 0.85f) {
    init {
        val col = a.column().apply { setPadding(a.dp(8), 0, a.dp(8), 0) }
        col.addView(a.text("#$tag", Ty.titleLarge, s.accent, 1).apply { setPadding(a.dp(8), 0, a.dp(8), 0) }, lp(MATCH, WRAP))
        col.addView(a.text(Tx6.tagSub, Ty.bodySmall, s.onSurfaceVariant, 2).apply { setPadding(a.dp(8), a.dp(2), a.dp(8), a.dp(8)) }, lp(MATCH, WRAP))
        val list = a.column()
        val status = a.text("", Ty.bodyMedium, s.onSurfaceVariant, 2).apply { gravity = Gravity.CENTER }
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        val inner = a.column()
        inner.addView(list, lp(MATCH, WRAP))
        inner.addView(status, lp(MATCH, WRAP).apply { topMargin = a.dp(24) })
        scroll.addView(inner)
        col.addView(scroll, lp(MATCH, 0, 1f))
        content.addView(col, flp(MATCH, MATCH))
        repeat(5) { list.addView(Skeleton.row(a, s), lp(MATCH, WRAP)) }
        Api.call(a, "POST", "/v1/hashtag", JSONObject().put("tag", tag)) { r ->
            list.removeAllViews()
            val arr = r.data?.optJSONArray("channels")
            if (!r.ok || arr == null) {
                status.text = Cloud.message(r.error ?: "network")
                return@call
            }
            val founds = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { Cloud.fromJson(it) } }
            fun draw(animate: Boolean) {
                list.removeAllViews()
                founds.forEachIndexed { i, found ->
                    val row = V3ChannelRow(a, s, found, onClick = {
                        close()
                        val ch = Cloud.openable(a, found)
                        ChannelGate.open(a, ch)
                    }, onLongClick = {})
                    list.addView(row, lp(MATCH, WRAP))
                    if (animate) {
                        row.alpha = 0f
                        row.animate().alpha(1f).setStartDelay(i * 35L).setDuration(200).start()
                    }
                }
            }
            SearchCache.attachPhotos(a, founds) { if (!a.isFinishing) draw(false) }
            draw(true)
            Prefetch.results(a, founds)
            status.text = if (arr.length() == 0) Tx6.tagEmpty else ""
        }
    }
}

/**
 * Above the message box: what a link in the message leads to (title, a line about it, the site), before
 * sending. The page is read by the server, never by the phone (your address stays private); text only.
 */
class LinkPreviewBar(private val a: V3Activity, private val s: Mg) : LinearLayout(a) {
    private val rx = Regex("https?://[^\\s]{3,300}", RegexOption.IGNORE_CASE)
    private val title = a.text("", Ty.labelLarge, s.primary, 1)
    private val desc = a.text("", Ty.bodySmall, s.onSurfaceVariant, 2)
    private val site = a.text("", Ty.labelSmall, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var url = ""
    private var dismissed = ""
    private var token = 0
    private val cache = HashMap<String, JSONObject?>()

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(a.dp(14), a.dp(8), a.dp(4), a.dp(4))
        visibility = View.GONE
        val bar = View(a).apply { background = rounded(s.primary, a.dpf(2f)) }
        addView(bar, lp(a.dp(3), a.dp(44)))
        val icon = FrameLayout(a).apply { background = rounded(alpha(s.primary, 0.16f), a.dpf(11f)) }
        icon.addView(SvgIcon(a, LinkIcons.LINK, s.primary), flp(a.dp(18), a.dp(18), Gravity.CENTER))
        addView(icon, lp(a.dp(36), a.dp(36)).apply { marginStart = a.dp(10) })
        val texts = a.column()
        texts.addView(title)
        texts.addView(desc)
        texts.addView(site)
        addView(texts, lp(0, WRAP, 1f).apply { marginStart = a.dp(10) })
        addView(FrameLayout(a).apply {
            background = ripple(s.onSurface, null, oval(Color.WHITE))
            isClickable = true
            contentDescription = Txt.close
            addView(SvgIcon(a, Icons20.CLOSE, s.onSurfaceVariant), flp(a.dp(18), a.dp(18), Gravity.CENTER))
            setOnClickListener {
                dismissed = url
                hide()
            }
        }, lp(a.dp(40), a.dp(40)))
    }

    fun update(text: String) {
        val u = rx.find(text)?.value?.trimEnd('.', ',', ')', '!', '?', '؟', '،').orEmpty()
        if (u == url) return
        url = u
        main.removeCallbacksAndMessages(null)
        if (u.isEmpty() || u == dismissed || !Backend.REMOTE) return hide()
        val my = ++token
        if (cache.containsKey(u)) return show(cache[u])
        main.postDelayed({
            Api.call(a, "POST", "/v1/link/preview", JSONObject().put("url", u)) { r ->
                val d = if (r.ok) r.data else null
                cache[u] = d
                if (my == token && url == u) show(d)
            }
        }, 700)
    }

    private fun show(d: JSONObject?) {
        val t = d?.optString("title").orEmpty()
        if (d == null || t.isBlank()) return hide()
        title.text = t
        desc.text = d.optString("desc")
        desc.visibility = if (desc.text.isNullOrBlank()) View.GONE else View.VISIBLE
        site.text = d.optString("site").ifBlank { d.optString("host") }
        if (visibility != View.VISIBLE) {
            visibility = View.VISIBLE
            alpha = 0f
            translationY = a.dpf(8f)
            animate().alpha(1f).translationY(0f).setDuration(200).start()
        }
    }

    private fun hide() {
        visibility = View.GONE
    }
}

/** A clock drawn in code: the long hand spins fast, the short one slowly (waiting, no set time). */
class SpinClock(ctx: Context, private val color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val start = android.os.SystemClock.uptimeMillis()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = minOf(w, h) / 2f - minOf(w, h) * 0.06f
        val cx = w / 2f
        val cy = h / 2f
        val t = (android.os.SystemClock.uptimeMillis() - start) / 1000f
        p.color = color
        p.strokeWidth = r * 0.12f
        c.drawCircle(cx, cy, r, p)
        // Twelve small marks, the top one bigger.
        p.strokeWidth = r * 0.06f
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            val inner = if (i % 3 == 0) r * 0.72f else r * 0.8f
            c.drawLine(cx + (inner * Math.sin(a)).toFloat(), cy - (inner * Math.cos(a)).toFloat(),
                cx + (r * 0.88f * Math.sin(a)).toFloat(), cy - (r * 0.88f * Math.cos(a)).toFloat(), p)
        }
        val minute = Math.toRadians((t * 360.0) % 360.0)
        val hour = Math.toRadians((t * 30.0) % 360.0)
        p.strokeWidth = r * 0.11f
        c.drawLine(cx, cy, cx + (r * 0.45f * Math.sin(hour)).toFloat(), cy - (r * 0.45f * Math.cos(hour)).toFloat(), p)
        p.strokeWidth = r * 0.08f
        c.drawLine(cx, cy, cx + (r * 0.68f * Math.sin(minute)).toFloat(), cy - (r * 0.68f * Math.cos(minute)).toFloat(), p)
        p.style = Paint.Style.FILL
        c.drawCircle(cx, cy, r * 0.09f, p)
        p.style = Paint.Style.STROKE
        if (isAttachedToWindow) postInvalidateOnAnimation()
    }
}

/**
 * Someone opens a private channel's link (the channel asks the owner to approve new members):
 * a small sheet with only the channel's picture and name and "Ask to join". After asking (or if
 * they already asked), a spinning clock: waiting for the owner.
 */
class PrivateJoinSheet(private val a: V3Activity, ch0: Channel?, asked: Boolean, private val part: String = "", private val other: ((Channel?) -> Unit)? = null) : MgSheet(a) {
    private lateinit var ch: Channel
    private val box = a.column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(a.dp(24), a.dp(8), a.dp(24), a.dp(28))
    }

    init {
        content.addView(box, flp(MATCH, WRAP))
        if (ch0 != null) fill(ch0, asked) else {
            box.addView(Skeleton.circle(a, s, a.dp(96)), lp(a.dp(96), a.dp(96)))
            box.addView(Skeleton.bar(a, s, a.dp(160), a.dp(20)), lp(a.dp(160), a.dp(20)).apply { topMargin = a.dp(14) })
            box.addView(Skeleton.bar(a, s, a.dp(100), a.dp(14)), lp(a.dp(100), a.dp(14)).apply { topMargin = a.dp(8) })
            box.addView(Skeleton.bar(a, s, a.dp(280), a.dp(52), a.dpf(26f)), lp(MATCH, a.dp(52)).apply { topMargin = a.dp(22) })
            Cloud.openInvite(a, PublicLink.HOST + "/" + part) { found, err ->
                if (a.isFinishing) return@openInvite
                when {
                    err == "channel_banned" -> { close(); BannedSheet(a, ChBan.lastTitle).show() }
                    found != null && !Cloud.inviteMember && Cloud.inviteApprove && Demo.channels.none { it.id == found.id && (it.owned || !it.preview) } -> fill(found, Cloud.inviteAsked)
                    else -> { close(); other?.invoke(found) }
                }
            }
        }
    }

    private fun fill(c: Channel, asked: Boolean) {
        ch = c
        box.removeAllViews()
        val face = AvatarView(a, ch.title.ifEmpty { "?" }, 96)
        if (ch.photoKey.isNotEmpty()) RoomPics.into(a, ch.photoKey, face)
        box.addView(face, lp(a.dp(96), a.dp(96)))
        box.addView(a.text(ch.title, Ty.titleLarge, s.onSurface, 2).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = a.dp(14) })
        box.addView(a.text(Tx6.pjPrivate, Ty.bodyMedium, s.onSurfaceVariant, 1).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = a.dp(2) })
        if (asked) waiting(true) else askButton()
    }

    private var bottom: View? = null

    private fun askButton() {
        lateinit var b: android.widget.TextView
        b = a.filledButton(Tx6.pjAsk, s, 52) {
            b.isEnabled = false
            b.alpha = 0.6f
            E2ee.topUp(a)
            Api.call(a, "POST", "/v1/channels/join", JSONObject().put("id", ch.id).put("invite", ch.inviteLink)) { r ->
                if (a.isFinishing) return@call
                when {
                    r.ok && r.data?.optBoolean("requested") == true -> {
                        JoinRequests.set(a, ch.id, true)
                        waiting(false)
                    }
                    r.ok -> {
                        // Let in at once (approval was turned off meanwhile): open the channel.
                        JoinRequests.set(a, ch.id, false)
                        close()
                        val c = Cloud.openable(a, ch)
                        ChannelPrefs.setJoinedHere(a, c, true)
                        Demo.save(a)
                        a.open(V3ChannelActivity::class.java, c.id)
                    }
                    r.error == "link_dead" || r.code == 404 -> {
                        close()
                        a.errorNote(Tx6.linkNothing)
                    }
                    else -> {
                        b.isEnabled = true
                        b.alpha = 1f
                        a.errorNote(Cloud.message(r.error ?: "network"))
                    }
                }
            }
        }
        bottom = b
        box.addView(b, lp(MATCH, a.dp(52)).apply { topMargin = a.dp(22) })
    }

    /** The clock and a line: just sent, or sent before. */
    private fun waiting(before: Boolean) {
        bottom?.let { box.removeView(it) }
        val w = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        w.addView(SpinClock(a, s.accent), lp(a.dp(56), a.dp(56)))
        w.addView(a.text(if (before) Tx6.pjAlready else Tx6.pjSent, Ty.titleMedium, s.onSurface, 2).apply { gravity = Gravity.CENTER },
            lp(WRAP, WRAP).apply { topMargin = a.dp(12) })
        w.addView(a.text(Tx6.pjWait, Ty.bodyMedium, s.onSurfaceVariant, 3).apply { gravity = Gravity.CENTER },
            lp(WRAP, WRAP).apply { topMargin = a.dp(4) })
        bottom = w
        box.addView(w, lp(MATCH, WRAP).apply { topMargin = a.dp(22) })
        w.alpha = 0f
        w.scaleX = 0.9f
        w.scaleY = 0.9f
        w.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).start()
    }
}
