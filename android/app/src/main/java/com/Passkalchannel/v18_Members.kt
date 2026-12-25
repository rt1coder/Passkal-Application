// v18: your channel's people. "Subscribers": picture, name, when they joined (newest first), and ⋮ →
// "Ban and remove". "Banned": who and when, with "Unban". The server checks you own the channel and
// does the rest (out of the channel at once, the number goes down; after an unban, coming back is a
// new join with a new date).
package com.Passkalchannel

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.util.Locale

class MembersSheet(private val a: V3Activity, private val ch: Channel, startTab: Int, private val changed: () -> Unit = {}) : MgSheet(a, 0.88f) {
    private var tab = startTab
    private val tabRow = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
    private val tabViews = ArrayList<TextView>()
    private val list = a.column()
    private val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
    private val status = a.text("", Ty.bodyMedium, s.onSurfaceVariant, 3).apply { gravity = Gravity.CENTER }
    private var next = 0L
    private var loading = false
    private var token = 0
    private var subs = ch.subscribers
    private var bans = -1
    private val df = android.text.format.DateFormat.getMediumDateFormat(a)

    init {
        val col = a.column().apply { setPadding(a.dp(16), 0, a.dp(16), 0) }
        col.addView(a.text(ch.title, Ty.titleLarge, s.onSurface, 1), lp(MATCH, WRAP))
        tabRow.setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4))
        tabRow.background = rounded(s.surfaceContainerHigh, a.dpf(22f))
        for (i in 0..2) {
            val t = a.text("", Ty.labelLarge, s.onSurfaceVariant, 1).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setOnClickListener { if (tab != i) { tab = i; load(true) } }
            }
            tabViews.add(t)
            tabRow.addView(t, lp(0, a.dp(38), 1f))
        }
        col.addView(tabRow, lp(MATCH, WRAP).apply { topMargin = a.dp(10); bottomMargin = a.dp(8) })
        val inner = a.column()
        inner.addView(list, lp(MATCH, WRAP))
        inner.addView(status, lp(MATCH, WRAP).apply { topMargin = a.dp(24); bottomMargin = a.dp(24) })
        scroll.addView(inner)
        scroll.viewTreeObserver.addOnScrollChangedListener {
            val child = scroll.getChildAt(0) ?: return@addOnScrollChangedListener
            if (!loading && next > 0 && scroll.scrollY + scroll.height >= child.height - a.dp(200)) load(false)
        }
        col.addView(scroll, lp(MATCH, 0, 1f))
        content.addView(col, flp(MATCH, MATCH))
        load(true)
    }

    private fun drawTabs() {
        val labels = listOf(
            Tx6.membersTab + (if (subs >= 0) "  " + subs else ""),
            Tx6.bannedTab + (if (bans >= 0) "  " + bans else ""),
            Tx48.restrictedTab,
        )
        tabViews.forEachIndexed { i, t ->
            t.text = labels[i]
            val on = i == tab
            t.setTextColor(if (on) s.onPrimary else s.onSurfaceVariant)
            t.background = if (on) rounded(s.primary, a.dpf(19f)) else null
        }
    }

    private fun load(reset: Boolean) {
        // v35: the first page as last seen shows at once; the fresh one replaces it when it arrives.
        val cacheKey = ch.id.toString() + ":" + tab
        val cached = if (reset) MembersCache.get(cacheKey) else null
        if (reset) {
            next = 0
            list.removeAllViews()
            status.visibility = View.GONE
            if (cached == null) repeat(7) { list.addView(Skeleton.row(a, s).apply { tag = "sk" }, lp(MATCH, WRAP)) }
            else fill(cached, animate = false)
        }
        drawTabs()
        loading = true
        val my = ++token
        val body = JSONObject().put("channel", ch.id)
        if (next > 0) body.put("after", next)
        val path = if (tab == 0) "/v1/channels/members" else if (tab == 1) "/v1/channels/bans" else "/v1/channels/restricts"
        val first = next == 0L
        Api.call(a, "POST", path, body) { r ->
            if (my != token) return@call
            loading = false
            (list.childCount - 1 downTo 0).forEach { i -> if (list.getChildAt(i).tag == "sk") list.removeViewAt(i) }
            if (first && r.ok && r.data != null) {
                MembersCache.put(cacheKey, r.data)
                if (cached != null) list.removeAllViews()
            }
            val d = r.data
            if (!r.ok || d == null) {
                status.text = Cloud.message(r.error ?: "network")
                status.visibility = View.VISIBLE
                return@call
            }
            fill(d, animate = cached == null || !first)
        }
    }

    private fun fill(d: JSONObject, animate: Boolean) {
        next = d.optLong("next", 0L)
        if (tab == 0) subs = d.optInt("count", subs) else if (tab == 1) bans = d.optInt("count", 0)
        drawTabs()
        val arr = d.optJSONArray(if (tab == 0) "members" else if (tab == 1) "bans" else "restricts")
        val n = arr?.length() ?: 0
        for (i in 0 until n) {
            val o = arr!!.optJSONObject(i) ?: continue
            val row = if (tab == 0) memberRow(o) else if (tab == 1) banRow(o) else restrictRow(o)
            list.addView(row, lp(MATCH, WRAP))
            if (animate) {
                row.alpha = 0f
                row.translationY = a.dpf(10f)
                row.animate().alpha(1f).translationY(0f).setStartDelay((i % 12) * 25L).setDuration(220).start()
            }
        }
        if (list.childCount == 0) {
            status.text = if (tab == 0) Tx6.membersEmpty else if (tab == 1) Tx6.bannedEmpty else Tx48.restrictedEmpty
            status.visibility = View.VISIBLE
        } else {
            status.visibility = View.GONE
        }
    }

    private fun face(o: JSONObject, size: Int): AvatarView {
        val name = o.optString("name").ifEmpty { "?" }
        val v = AvatarView(a, name, size)
        RoomPics.into(a, o.optString("photo"), v)
        return v
    }

    private fun when3(ms: Long): String = if (ms > 0) df.format(java.util.Date(ms)) else "—"

    private fun memberRow(o: JSONObject): View {
        val uid = o.optString("uid")
        val name = o.optString("name").ifEmpty { Tx6.membersNoName }
        val row = a.row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(4), a.dp(8), 0, a.dp(8)) }
        row.addView(face(o, 46))
        val texts = a.column()
        texts.addView(a.text(if (uid == Session.key(a)) Tx6.roomYou else name, Ty.bodyLarge, s.onSurface, 1))
        texts.addView(a.text(String.format(Locale.US, Tx6.membersJoined, when3(o.optLong("joined_at"))), Ty.bodySmall, s.onSurfaceVariant, 1))
        row.addView(texts, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        if (o.optBoolean("owner")) {
            row.addView(a.text(Tx6.membersOwner, Ty.labelMedium, s.accent, 1).apply {
                setPadding(a.dp(10), a.dp(4), a.dp(10), a.dp(4))
                background = rounded(alpha(s.accent, 0.12f), a.dpf(12f))
            })
        } else {
            lateinit var more: View
            more = a.iconButton(R.drawable.ic_more_vert, s.onSurfaceVariant, Txt.more) {
                MgMenu.show(more, s, listOf(SheetAction(Tx6.banRemove, R.drawable.ic_block, danger = true) { confirmBan(uid, name, row) }))
            }
            row.addView(more)
        }
        return row
    }

    private fun banRow(o: JSONObject): View {
        val uid = o.optString("uid")
        val gone = o.optBoolean("gone")
        val name = if (gone) Tx6.membersGone else o.optString("name").ifEmpty { Tx6.membersNoName }
        val row = a.row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(4), a.dp(8), 0, a.dp(8)) }
        val f = face(o, 46)
        val holder = FrameLayout(a)
        holder.addView(f, flp(a.dp(46), a.dp(46)))
        holder.addView(FrameLayout(a).apply {
            background = oval(s.error)
            addView(a.icon(R.drawable.ic_block, Color.WHITE, 12), flp(a.dp(12), a.dp(12), Gravity.CENTER))
        }, flp(a.dp(20), a.dp(20), Gravity.BOTTOM or Gravity.END))
        row.addView(holder, lp(a.dp(48), a.dp(48)))
        val texts = a.column()
        texts.addView(a.text(name, Ty.bodyLarge, s.onSurface, 1))
        texts.addView(a.text(String.format(Locale.US, Tx6.bannedAt, when3(o.optLong("at"))), Ty.bodySmall, s.onSurfaceVariant, 1))
        row.addView(texts, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        row.addView(a.tonalButton(Tx6.unban, null, s, 36) { unban(uid, name, row) }, lp(WRAP, a.dp(36)))
        return row
    }

    private fun restrictRow(o: JSONObject): View {
        val uid = o.optString("uid")
        val gone = o.optBoolean("gone")
        val name = if (gone) Tx6.membersGone else o.optString("name").ifEmpty { Tx6.membersNoName }
        val row = a.row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(4), a.dp(8), 0, a.dp(8)) }
        row.addView(face(o, 46), lp(a.dp(46), a.dp(46)))
        val texts = a.column()
        texts.addView(a.text(name, Ty.bodyLarge, s.onSurface, 1))
        texts.addView(a.text(Tx48.restrictedAt(when3(o.optLong("at"))), Ty.bodySmall, s.onSurfaceVariant, 1))
        row.addView(texts, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        row.addView(a.tonalButton(Tx48.unrestrict, null, s, 36) {
            removeRow(row)
            MembersCache.drop(ch.id)
            Restricts.toggle(a, ch, uid, name, false)
        }, lp(WRAP, a.dp(36)))
        return row
    }

    private fun confirmBan(uid: String, name: String, row: View) {
        Confirm35.show(a, s, Tx6.banRemove, String.format(Locale.US, Tx6.banConfirm, name), Tx6.banRemove, Txt.close) {
            // At once on screen; the server follows (on a refusal the list is read again).
            subs = (subs - 1).coerceAtLeast(0)
            ch.subscribers = subs
            if (bans >= 0) bans++
            drawTabs()
            removeRow(row)
            MembersCache.drop(ch.id)
            a.note(String.format(Locale.US, Tx6.banDone, name))
            Api.call(a, "POST", "/v1/channels/ban", JSONObject().put("channel", ch.id).put("uid", uid)) { r ->
                if (!r.ok) return@call a.errorNote(Cloud.message(r.error ?: "network"))
                subs = r.data?.optInt("subscribers", subs) ?: subs
                ch.subscribers = subs
                ch.version++
                Demo.save(a)
                drawTabs()
                changed()
            }
        }
    }

    private fun unban(uid: String, name: String, row: View) {
        // v35: at once on screen; the server follows (on a refusal the list is read again).
        bans = (bans - 1).coerceAtLeast(0)
        drawTabs()
        removeRow(row)
        MembersCache.drop(ch.id)
        a.note(String.format(Locale.US, Tx6.unbanDone, name))
        Api.call(a, "POST", "/v1/channels/unban", JSONObject().put("channel", ch.id).put("uid", uid)) { r ->
            if (!r.ok) {
                a.errorNote(Cloud.message(r.error ?: "network"))
                load(true)
            }
        }
    }

    /** The row slides away and the list closes the gap. */
    private fun removeRow(row: View) {
        row.animate().alpha(0f).translationX(if (a.isRtl3()) a.dpf(-60f) else a.dpf(60f)).setDuration(220).withEndAction {
            list.removeView(row)
            if (list.childCount == 0) {
                status.text = if (tab == 0) Tx6.membersEmpty else if (tab == 1) Tx6.bannedEmpty else Tx48.restrictedEmpty
                status.visibility = View.VISIBLE
            }
        }.start()
    }
}

/** A small QR mark (the three corner squares and a few dots), for the link row. */
class QrGlyph(ctx: android.content.Context, private val color: Int) : View(ctx) {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: android.graphics.Canvas) {
        val s = minOf(width, height).toFloat()
        val ox = (width - s) / 2f
        val oy = (height - s) / 2f
        val u = s / 7f
        p.color = color
        fun corner(x: Float, y: Float) {
            p.style = android.graphics.Paint.Style.STROKE
            p.strokeWidth = u * 0.7f
            c.drawRoundRect(x + u * 0.35f, y + u * 0.35f, x + u * 2.65f, y + u * 2.65f, u * 0.7f, u * 0.7f, p)
            p.style = android.graphics.Paint.Style.FILL
            c.drawRoundRect(x + u * 1.05f, y + u * 1.05f, x + u * 1.95f, y + u * 1.95f, u * 0.3f, u * 0.3f, p)
        }
        corner(ox, oy)
        corner(ox + 4 * u, oy)
        corner(ox, oy + 4 * u)
        p.style = android.graphics.Paint.Style.FILL
        for ((dx, dy) in listOf(4.5f to 4.5f, 6f to 4.5f, 4.5f to 6f, 5.6f to 5.6f, 6.3f to 6.3f)) c.drawCircle(ox + dx * u, oy + dy * u, u * 0.45f, p)
    }
}

/** v35: the first page of members / removed people as last seen (the sheet opens filled, then refreshes). */
object MembersCache {
    private val pages = HashMap<String, JSONObject>()
    fun get(k: String): JSONObject? = pages[k]
    fun put(k: String, d: JSONObject) {
        if (pages.size > 40) pages.clear()
        pages[k] = d
    }
    fun drop(chId: Long) {
        pages.keys.filter { it.startsWith("$chId:") }.forEach { pages.remove(it) }
    }

    /** The channel's profile fetches the first page already (owner / admins who may ban), so the list opens ready. */
    fun prefetch(ctx: android.content.Context, chId: Long) {
        if (pages.containsKey("$chId:0")) return
        Api.call(ctx, "POST", "/v1/channels/members", JSONObject().put("channel", chId)) { r -> if (r.ok && r.data != null) put("$chId:0", r.data) }
    }
}
