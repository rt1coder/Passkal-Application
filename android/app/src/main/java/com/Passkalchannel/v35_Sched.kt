// v35 Sched: messages for later. Hold the send button → choose the day and time. The server keeps them and, when
// the time comes, checks again that the account and the channel still exist and that you may still post there;
// the silent choice (🔕) of that moment is kept. A chip above the box shows how many are waiting.
package com.Passkalchannel

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

object Sched {
    class Item(val id: String, val text: String, val at: Long, val silent: Boolean, val kind: String = "")

    private val counts = HashMap<Long, Int>()
    private val asked = HashSet<Long>()

    /** Asked once per channel while the app is open (then kept up to date by this phone's own changes). */
    fun listOnce(a: V3Activity, ch: Channel, done: () -> Unit) {
        if (!asked.add(ch.id)) return
        list(a, ch) { if (it == null) asked.remove(ch.id) else done() }
    }

    fun count(chId: Long): Int = counts[chId] ?: 0

    private fun silent(ctx: Context, chId: Long): Boolean =
        ctx.getSharedPreferences("passkal_v35_silent", Context.MODE_PRIVATE).getBoolean(chId.toString(), false)

    /** Day, then time (themed pickers); at least a minute ahead, at most 30 days. */
    fun pickTime(a: V3Activity, s: Mg, done: (Long) -> Unit) {
        SchedPick48(a, done).show()
    }

    private fun kindLabel(kind: String, text: String): String {
        val k = when (kind) {
            "photo" -> Tx48.schedKindPhoto
            "album" -> Tx48.schedKindAlbum
            "voice" -> Tx48.schedKindVoice
            "video" -> Tx48.schedKindVideo
            "file" -> Tx48.schedKindFile
            else -> ""
        }
        return if (k.isEmpty()) text else if (text.isEmpty()) k else "$k · $text"
    }

    /** v48: a time picked just before a video / file is sent (taken by the job that is made next). */
    @Volatile var nextAt = 0L

    fun takeNext(): Long {
        val v = nextAt
        nextAt = 0L
        return v
    }

    /** v48: schedules an uploaded item without a screen (jobs that finish in the background). */
    fun post(app: Context, chId: Long, caption: String, media: JSONObject?, at: Long, done: (Boolean, String?) -> Unit) {
        val fitted = Ents.fit(RichCap.text(caption), RichCap.ents(caption))
        val body = JSONObject().put("channel", chId).put("text", fitted.first).put("at", at).put("silent", silent(app, chId))
        if (fitted.second.startsWith("[")) body.put("ents", JSONArray(fitted.second))
        if (media != null) body.put("media", media)
        Api.call(app, "POST", "/v1/posts/schedule", body) { r ->
            if (r.ok) counts[chId] = count(chId) + 1
            done(r.ok, r.error)
        }
    }

    /** v48: a picture / album / voice / video / file already uploaded (its id), posted by the server at [at]. */
    fun addMedia(a: V3Activity, ch: Channel, caption: String, media: JSONObject?, album: JSONArray?, at: Long, done: (Boolean) -> Unit) {
        val fitted = Ents.fit(RichCap.text(caption), RichCap.ents(caption))
        val body = JSONObject().put("channel", ch.id).put("text", fitted.first).put("at", at).put("silent", silent(a, ch.id))
        if (fitted.second.startsWith("[")) body.put("ents", JSONArray(fitted.second))
        if (media != null) body.put("media", media)
        if (album != null) body.put("album", album)
        Api.call(a.applicationContext, "POST", "/v1/posts/schedule", body) { r ->
            if (!a.isFinishing) {
                if (r.ok) {
                    counts[ch.id] = count(ch.id) + 1
                    a.note(String.format(Locale.US, Tx35.schedDone, whenText(a, at)))
                } else a.errorNote(when (r.error) {
                    "sched_full" -> Tx35.schedFull
                    "bad_time" -> Tx35.schedTooSoon
                    else -> Cloud.message(r.error)
                })
            }
            done(r.ok)
        }
    }

    fun add(a: V3Activity, ch: Channel, text: String, ents: String, at: Long, done: (Boolean) -> Unit) {
        val body = JSONObject().put("channel", ch.id).put("text", text).put("at", at).put("silent", silent(a, ch.id))
        if (ents.startsWith("[")) body.put("ents", JSONArray(ents))
        Api.call(a, "POST", "/v1/posts/schedule", body) { r ->
            if (a.isFinishing) return@call
            if (!r.ok) {
                a.errorNote(when (r.error) {
                    "sched_full" -> Tx35.schedFull
                    "bad_time" -> Tx35.schedTooSoon
                    else -> Cloud.message(r.error)
                })
                return@call done(false)
            }
            counts[ch.id] = count(ch.id) + 1
            a.note(String.format(Locale.US, Tx35.schedDone, whenText(a, at)))
            done(true)
        }
    }

    fun list(a: V3Activity, ch: Channel, done: (List<Item>?) -> Unit) {
        Api.call(a, "POST", "/v1/posts/scheduled", JSONObject().put("channel", ch.id)) { r ->
            val arr = r.data?.optJSONArray("items")
            if (!r.ok || arr == null) return@call done(null)
            val out = (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { Item(it.optString("id"), it.optString("text"), it.optLong("at"), it.optBoolean("silent"), it.optString("kind")) }
            }
            counts[ch.id] = out.size
            done(out)
        }
    }

    private fun del(a: V3Activity, ch: Channel, id: String, done: (Boolean) -> Unit) {
        Api.call(a, "POST", "/v1/posts/unschedule", JSONObject().put("id", id)) { r ->
            if (r.ok) counts[ch.id] = (count(ch.id) - 1).coerceAtLeast(0)
            done(r.ok)
        }
    }

    fun whenText(ctx: Context, at: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = at }
        val today = Calendar.getInstance()
        val same = c.get(Calendar.YEAR) == today.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
        val time = android.text.format.DateFormat.getTimeFormat(ctx).format(c.time)
        return if (same) time else android.text.format.DateFormat.getMediumDateFormat(ctx).format(c.time) + " · " + time
    }

    /** The chip above the message box: 🕓 N scheduled (only when there are some). */
    fun chip(a: V3Activity, s: Mg, ch: Channel, host: FrameLayout) {
        host.removeAllViews()
        val n = count(ch.id)
        if (n <= 0) {
            host.visibility = View.GONE
            return
        }
        val r = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rippleRound(s.onSecondaryContainer, a.dpf(16f), s.secondaryContainer)
            setPadding(a.dp(10), 0, a.dp(12), 0)
            isClickable = true
            setOnClickListener { sheet(a, s, ch) { chip(a, s, ch, host) } }
        }
        r.addView(SvgIcon(a, Icons35.CLOCK, s.onSecondaryContainer), LinearLayout.LayoutParams(a.dp(16), a.dp(16)))
        r.addView(a.text(String.format(Locale.US, Tx35.schedCount, n), Ty.labelLarge, s.onSecondaryContainer, 1), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = a.dp(6) })
        host.addView(r, FrameLayout.LayoutParams(WRAP, a.dp(32), Gravity.CENTER_HORIZONTAL).apply { topMargin = a.dp(6) })
        host.visibility = View.VISIBLE
    }

    /** The waiting messages: their time and words; each can be cancelled. */
    fun sheet(a: V3Activity, s: Mg, ch: Channel, changed: () -> Unit) {
        val sh = MgSheet(a)
        val col = a.column().apply { setPadding(0, 0, 0, a.dp(12)) }
        col.addView(a.text(Tx35.schedTitle, Ty.titleLarge, s.onSurface, 1).apply { setPadding(a.dp(24), 0, a.dp(24), a.dp(4)) }, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(a.text(Tx35.schedNote, Ty.bodySmall, s.onSurfaceVariant, 3).apply { setPadding(a.dp(24), 0, a.dp(24), a.dp(8)) }, LinearLayout.LayoutParams(MATCH, WRAP))
        val list = a.column()
        val loader = LoadingIndicator(a, s.primary)
        list.addView(loader, LinearLayout.LayoutParams(a.dp(36), a.dp(36)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = a.dp(12) })
        col.addView(ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(list) }, LinearLayout.LayoutParams(MATCH, WRAP))
        sh.content.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        sh.show()
        fun draw(items: List<Item>) {
            list.removeAllViews()
            if (items.isEmpty()) {
                list.addView(a.text(Tx35.schedEmpty, Ty.bodyMedium, s.onSurfaceVariant).apply {
                    gravity = Gravity.CENTER
                    setPadding(a.dp(24), a.dp(20), a.dp(24), a.dp(20))
                }, LinearLayout.LayoutParams(MATCH, WRAP))
                return
            }
            items.forEach { it0 ->
                val row = a.row().apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(a.dp(20), a.dp(10), a.dp(12), a.dp(10))
                }
                row.addView(IconBox.svg(a, s, Icons35.CLOCK, s.primary, IconBox.ROW, IconBox.ICON))
                val t = a.column()
                t.addView(a.text(whenText(a, it0.at) + if (it0.silent) "  🔕" else "", Ty.labelLarge, s.primary, 1))
                t.addView(a.text(kindLabel(it0.kind, it0.text), Ty.bodyMedium, s.onSurface, 2).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
                row.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = a.dp(14); marginEnd = a.dp(8) })
                row.addView(FrameLayout(a).apply {
                    isClickable = true
                    contentDescription = Tx35.schedCancel
                    background = rippleRound(s.error, a.dpf(20f))
                    addView(SvgIcon(a, Icons20.DELETE, s.error), FrameLayout.LayoutParams(a.dp(22), a.dp(22), Gravity.CENTER))
                    setOnClickListener {
                        Confirm35.show(a, s, Tx35.schedCancelQ, "", Tx35.yes35, Txt.cancel, danger = true) {
                            del(a, ch, it0.id) { ok ->
                                if (!ok) return@del a.errorNote(Cloud.message("network"))
                                row.animate().alpha(0f).setDuration(180).withEndAction {
                                    list.removeView(row)
                                    if (list.childCount == 0) draw(emptyList())
                                }.start()
                                changed()
                            }
                        }
                    }
                }, LinearLayout.LayoutParams(a.dp(44), a.dp(44)))
                list.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            }
        }
        list(a, ch) { items ->
            if (a.isFinishing) return@list
            if (items == null) {
                list.removeAllViews()
                list.addView(a.text(Cloud.message("network"), Ty.bodyMedium, s.error).apply { gravity = Gravity.CENTER; setPadding(a.dp(24), a.dp(20), a.dp(24), a.dp(20)) }, LinearLayout.LayoutParams(MATCH, WRAP))
                return@list
            }
            draw(items)
            changed()
        }
    }
}
