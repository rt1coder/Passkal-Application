package com.Passkalchannel

import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONObject

/** The people this channel stopped from writing to it: search by name or ID, and a button to let them write again. */
class BlockedSheet(private val a: V3Activity, private val ch: Channel) : MgSheet(a, 0.88f) {
    private val list = a.column()
    private val main = Handler(Looper.getMainLooper())
    private var seq = 0
    private var typed = ""
    private var loading = false
    private var again = false
    private val go = Runnable { fetch() }

    init {
        val col = a.column()
        col.addView(a.text(Tx48.blockedRow, Ty.titleLarge, s.onSurface, 1).apply { setPadding(a.dp(24), a.dp(4), a.dp(24), a.dp(10)) })
        val box = EditText(a).apply {
            hint = Tx48.blockedSearch
            setHintTextColor(s.onSurfaceVariant)
            setTextColor(s.onSurface)
            textSize = 15f
            maxLines = 1
            isSingleLine = true
            background = rounded(s.surfaceContainerHigh, a.dpf(14f))
            setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, x: Int, y: Int, z: Int) {}
                override fun onTextChanged(t: CharSequence?, x: Int, y: Int, z: Int) {}
                override fun afterTextChanged(e: Editable?) {
                    typed = e?.toString().orEmpty().trim()
                    // One request after the typing stops (never one per letter).
                    main.removeCallbacks(go)
                    main.postDelayed(go, 600)
                }
            })
        }
        col.addView(box, lp(MATCH, WRAP).apply { setMargins(a.dp(16), 0, a.dp(16), a.dp(8)) })
        val sv = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        sv.addView(list, lp(MATCH, WRAP))
        col.addView(sv, lp(MATCH, 0, 1f).apply { setMargins(a.dp(12), 0, a.dp(12), a.dp(8)) })
        content.addView(col, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
        onClosed = { main.removeCallbacks(go) }
        skeleton()
        fetch()
    }

    private fun skeleton() {
        list.removeAllViews()
        repeat(6) { list.addView(Skeleton.row(a, s)) }
    }

    private fun fetch() {
        if (loading) { again = true; return }
        loading = true
        val my = ++seq
        val q = typed
        Api.call(a, "POST", "/v1/dm/blocks", JSONObject().put("channel", ch.id).put("q", q)) { r ->
            loading = false
            if (again) { again = false; if (typed != q) { main.removeCallbacks(go); main.post(go) } }
            if (my != seq || a.isFinishing) return@call
            val arr = r.data?.optJSONArray("blocks")
            if (!r.ok || arr == null) return@call a.errorNote(Cloud.message(r.error ?: "network"))
            list.removeAllViews()
            if (arr.length() == 0) {
                list.addView(a.text(Tx48.blockedEmpty, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER; setPadding(a.dp(16), a.dp(40), a.dp(16), a.dp(16)) }, lp(MATCH, WRAP))
            }
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.addView(row(it)) }
        }
    }

    private fun row(o: JSONObject): View {
        val uid = o.optString("uid")
        val gone = o.optBoolean("gone")
        val name = if (gone) Tx6.membersGone else o.optString("name").ifEmpty { Tx6.membersNoName }
        val row = a.row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(4), a.dp(8), 0, a.dp(8)) }
        val av = AvatarView(a, name, 46)
        RoomPics.into(a, o.optString("photo"), av)
        row.addView(av, lp(a.dp(46), a.dp(46)))
        val texts = a.column()
        texts.addView(a.text(name, Ty.bodyLarge, s.onSurface, 1))
        o.optString("pid").takeIf { it.isNotEmpty() }?.let { texts.addView(a.text("ID $it", Ty.bodySmall, s.onSurfaceVariant, 1)) }
        row.addView(texts, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        row.addView(a.tonalButton(Tx48.unblock, null, s, 36) {
            (row.parent as? LinearLayout)?.removeView(row)
            Api.call(a, "POST", "/v1/dm/unblock", JSONObject().put("channel", ch.id).put("uid", uid)) { r ->
                if (!r.ok) { a.errorNote(Cloud.message(r.error ?: "network")); fetch() }
            }
        }, lp(WRAP, a.dp(36)))
        return row
    }
}
