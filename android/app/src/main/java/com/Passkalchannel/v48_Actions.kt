package com.Passkalchannel

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The channel's last 48 hours: who joined or left, admins made or removed, picture changes, bans. */
class V48ActionsActivity : V3Activity() {
    private lateinit var ch: Channel
    private lateinit var list: LinearLayout
    private lateinit var scrollView: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Demo.load(this)
        val found = Demo.find(intent.getLongExtra("id", 0L))
        if (found == null || !found.cloud) {
            finish()
            return
        }
        ch = found
        setScreen(build())
        load()
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(Tx48.actTitle, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        root.addView(bar)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        scrollView = scroll
        val col = column().apply { setPadding(dp(16), dp(8), dp(16), dp(32)) }
        list = column()
        list.addView(text("…", Ty.bodyMedium, s.onSurfaceVariant).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) })
        col.addView(list, lp(MATCH, WRAP))
        col.addView(text(Tx48.actNote, Ty.bodySmall, s.onSurfaceVariant), lp(MATCH, WRAP).apply {
            topMargin = dp(8)
            marginStart = dp(16)
            marginEnd = dp(16)
        })
        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        return root
    }

    private fun load() {
        Api.call(this, "POST", "/v1/channels/activity", JSONObject().put("channel", ch.id)) { r ->
            if (isFinishing) return@call
            val d = r.data
            if (!r.ok || d == null) {
                errorNote(Cloud.message(r.error ?: "network"))
                if (r.code == 403) finish()
                return@call
            }
            show(d.optJSONArray("items") ?: org.json.JSONArray())
        }
    }

    private fun show(a: org.json.JSONArray) {
        list.removeAllViews()
        if (a.length() == 0) {
            list.addView(text(Tx48.actNone, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = android.view.Gravity.CENTER; setPadding(dp(16), dp(32), dp(16), dp(16)) }, lp(MATCH, WRAP))
            return
        }
        val dayFmt = SimpleDateFormat("d MMM", Locale.getDefault())
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        var lastDay = ""
        // Like the chat: oldest on top, newest at the bottom; each action is a small centred message, with the day between.
        for (i in a.length() - 1 downTo 0) {
            val o = a.optJSONObject(i) ?: continue
            val kind = o.optString("k")
            val by = o.optJSONObject("by")?.optString("name").orEmpty().ifEmpty { Tx48.actSomeone }
            val to = o.optJSONObject("to")?.optString("name").orEmpty().ifEmpty { if (o.optString("x").isNotEmpty()) Tx48.actX(kind, o.optString("x")) else Tx48.actSomeone }
            val at = Date(o.optLong("at") * 1000)
            val day = dayFmt.format(at)
            if (day != lastDay) {
                lastDay = day
                list.addView(text(day, Ty.labelMedium, s.onSurfaceVariant, 1).apply { gravity = android.view.Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = dp(12); bottomMargin = dp(6) })
            }
            val pill = row().apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                background = rounded(s.surfaceContainerHigh, dpf(18f))
                setPadding(dp(14), dp(8), dp(14), dp(8))
            }
            val icon = when (kind) {
                "join" -> R.drawable.ic_person_add
                "leave" -> R.drawable.ic_exit
                "admin_add", "admin_edit", "admin_remove", "admin_left" -> R.drawable.ic_shield
                "pic", "ch_photos" -> R.drawable.ic_image
                "ban", "unban" -> R.drawable.ic_block
                "post_del" -> R.drawable.ic_delete
                "post_edit", "ch_edit" -> R.drawable.ic_edit
                "post_pin" -> R.drawable.ic_push_pin
                "ch_set" -> R.drawable.ic_check
                else -> R.drawable.ic_check
            }
            pill.addView(icon(icon, s.onSurfaceVariant, 16))
            val msg = text(Tx48.act(kind, by, to), Ty.bodyMedium, s.onSurface, 4).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
            pill.addView(msg, lp(WRAP, WRAP).apply { marginStart = dp(8) })
            pill.addView(text(timeFmt.format(at), Ty.labelSmall, s.onSurfaceVariant, 1), lp(WRAP, WRAP).apply { marginStart = dp(10) })
            list.addView(pill, lp(WRAP, WRAP).apply { gravity = android.view.Gravity.CENTER_HORIZONTAL; topMargin = dp(4) })
        }
        scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
    }
}
