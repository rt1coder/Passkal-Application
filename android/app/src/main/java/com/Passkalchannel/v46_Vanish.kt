// v46: "auto-disappear protection": the owner may have the whole channel deleted by itself when they haven't
// opened or used it for 1, 7 or 30 days. Owner only; the server keeps the time and deletes it (POST /v1/channels/vanish).
package com.Passkalchannel

import android.view.Gravity
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.util.Locale

object Vanish46 {
    val CHOICES = intArrayOf(0, 1, 7, 30)
    private const val DAY = 86_400_000L
    private const val HOUR = 3_600_000L

    fun days(a: V3Activity, ch: Channel): Int = ChExtra.get(a, ch.id).optInt("vanish", 0)

    private fun count(n: Long, one: String, two: String, few: String, many: String): String = when {
        n == 1L -> one
        n == 2L -> two
        n in 3L..10L -> String.format(Locale.US, few, n)
        else -> String.format(Locale.US, many, n)
    }

    /** "7 days". */
    fun daysText(n: Int): String = count(n.toLong(), Tx46.day1, Tx46.day2, Tx46.daysFew, Tx46.daysMany)

    /** The time left, in whole days (or hours on the last day). */
    fun leftText(ms: Long): String = when {
        ms >= DAY -> count(ms / DAY, Tx46.day1, Tx46.day2, Tx46.daysFew, Tx46.daysMany)
        ms >= HOUR -> count(ms / HOUR, Tx46.hour1, Tx46.hour2, Tx46.hoursFew, Tx46.hoursMany)
        else -> Tx46.underHour
    }

    /** The line under the setting: off, on, or how long is left. */
    fun label(days: Int, left: Long): String = when {
        days <= 0 -> Tx46.vanishOff
        left > 0L -> String.format(Locale.US, Tx46.vanishLeft, leftText(left))
        else -> String.format(Locale.US, Tx46.vanishOn, daysText(days))
    }

    /** Asks the server for the setting and the time left (the owner opening the settings also counts as using it). */
    fun fetch(a: V3Activity, ch: Channel, done: (Int, Long) -> Unit) {
        Api.call(a, "POST", "/v1/channels/vanish", JSONObject().put("id", ch.id)) { r ->
            val d = r.data
            if (!r.ok || d == null || a.isFinishing) return@call
            val days = d.optInt("days", 0)
            val at = d.optLong("at", 0L)
            val now = d.optLong("now", 0L)
            ChExtra.put(a, ch.id, "vanish", days)
            done(days, if (days > 0 && at > 0L && now > 0L) at - now else 0L)
        }
    }

    /** The row in the channel's settings (owner only). */
    fun row(a: V3Activity, s: Mg, ch: Channel, redraw: () -> Unit): View {
        val days = days(a, ch)
        val r = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { if (Once.ok("vanish46_row")) VanishSheet46(a, ch, redraw).show() }
        }
        r.addView(IconBox.svg(a, s, Icons35.SHIELD, if (days > 0) s.error else s.tertiary, 36, 20))
        val t = a.column()
        t.addView(a.text(Tx46.vanishTitle, Ty.bodyLarge, s.onSurface, 1))
        val sub: TextView = a.text(label(days, 0L), Ty.bodySmall, if (days > 0) s.error else s.onSurfaceVariant, 2)
        t.addView(sub)
        r.addView(t, lp(0, WRAP, 1f).apply { marginStart = a.dp(14); marginEnd = a.dp(8) })
        r.addView(a.icon(R.drawable.ic_chevron_right, s.onSurfaceVariant, 18).apply { if (a.rtl3) scaleX = -1f })
        if (days > 0) fetch(a, ch) { d, left ->
            sub.text = label(d, left)
            if (d <= 0) sub.setTextColor(s.onSurfaceVariant)
        }
        return r
    }
}

/** The choices (Off · 1 day · 7 days · 30 days), what it does, and a confirmation before it is turned on. */
class VanishSheet46(private val a: V3Activity, private val ch: Channel, private val done: () -> Unit) : MgSheet(a, 0.86f) {
    private val cur = Vanish46.days(a, ch)
    private var busy = false

    init {
        val sv = ScrollView(a)
        val col = a.column().apply { setPadding(a.dp(20), 0, a.dp(20), a.dp(24)) }
        val head = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(IconBox.svg(a, s, Icons35.SHIELD, s.error, 44, 24))
        val ht = a.column()
        ht.addView(a.text(Tx46.vanishTitle, Ty.titleLarge, s.onSurface, 2))
        ht.addView(a.text(Tx46.vanishSub, Ty.bodySmall, s.onSurfaceVariant, 3))
        head.addView(ht, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        col.addView(head, lp(MATCH, WRAP))
        // What it does, in plain words (red: it can't be undone).
        val warn = a.column().apply {
            setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14))
            background = rounded(alpha(s.error, 0.10f), a.dpf(18f))
        }
        warn.addView(a.text(Tx46.vanishExplain, Ty.bodyMedium, s.onSurface, 12))
        warn.addView(a.text(Tx46.vanishActivity, Ty.bodySmall, s.onSurfaceVariant, 8), lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        col.addView(warn, lp(MATCH, WRAP).apply { topMargin = a.dp(16) })
        // How long is left (when it is on).
        val left = a.text("", Ty.titleSmall, s.error, 2).apply { visibility = View.GONE }
        col.addView(left, lp(MATCH, WRAP).apply { topMargin = a.dp(14) })
        if (cur > 0) {
            left.text = Vanish46.label(cur, 0L)
            left.visibility = View.VISIBLE
            Vanish46.fetch(a, ch) { d, ms ->
                left.text = Vanish46.label(d, ms)
                left.visibility = if (d > 0) View.VISIBLE else View.GONE
            }
        }
        val card = a.card(s)
        Vanish46.CHOICES.forEachIndexed { i, d ->
            if (i > 0) card.addView(View(a).apply { setBackgroundColor(alpha(s.outlineVariant, 0.4f)) }, lp(MATCH, 1).apply { marginStart = a.dp(16) })
            val r = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14))
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener { pick(d) }
            }
            val name = if (d == 0) Tx46.vanishOff else Vanish46.daysText(d)
            r.addView(a.text(name, Ty.bodyLarge, if (cur == d) s.primary else s.onSurface, 1), lp(0, WRAP, 1f))
            if (cur == d) r.addView(SvgIcon(a, Icons35.CHECK, s.primary), lp(a.dp(20), a.dp(20)))
            card.addView(r, lp(MATCH, WRAP))
        }
        col.addView(card, lp(MATCH, WRAP).apply { topMargin = a.dp(14) })
        sv.addView(col)
        content.addView(sv, flp(MATCH, MATCH))
    }

    private fun pick(days: Int) {
        if (days == cur) return close()
        if (days == 0) return send(0)
        Confirm35.show(a, s, Tx46.vanishConfirmTitle, String.format(Locale.US, Tx46.vanishConfirmBody, Vanish46.daysText(days)), Tx46.vanishConfirmYes, Txt.cancel) { send(days) }
    }

    private fun send(days: Int) {
        if (busy) return
        busy = true
        close()
        val body = JSONObject().put("id", ch.id).put("days", days).put("lang", Lang.code(a))
        Api.call(a, "POST", "/v1/channels/vanish", body) { r ->
            busy = false
            if (a.isFinishing) return@call
            if (r.ok) {
                r.data?.optJSONObject("channel")?.let { ChExtra.read(a, ch.id, it) }
                ChExtra.put(a, ch.id, "vanish", days)
                ch.version++
                a.note(if (days > 0) String.format(Locale.US, Tx46.vanishDoneOn, Vanish46.daysText(days)) else Tx46.vanishDoneOff)
                done()
            } else {
                a.errorNote(Cloud.message(r.error ?: "network"))
            }
        }
    }
}
