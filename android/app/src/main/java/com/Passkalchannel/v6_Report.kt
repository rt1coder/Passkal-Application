// v6 report: a bottom sheet in the same style as the others. Page 1 = four groups, page 2 = the
// reasons of that group, then an optional note and Send; a check mark confirms it was sent.
package com.Passkalchannel

import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class ReportGroup(val id: String, val label: String, val icon: Int, val reasons: List<Pair<String, String>>)

object ReportReasons {
    fun groups(): List<ReportGroup> = listOf(
        ReportGroup("account", Tx6.grpAccount, R.drawable.ic_person, listOf(
            "acc_fake" to Tx6.r_acc_fake, "acc_abuse" to Tx6.r_acc_abuse, "acc_threat" to Tx6.r_acc_threat,
            "acc_harass" to Tx6.r_acc_harass, "acc_doxx" to Tx6.r_acc_doxx, "acc_spam" to Tx6.r_acc_spam,
            "acc_fraud" to Tx6.r_acc_fraud, "acc_inapp" to Tx6.r_acc_inapp, "acc_unethical" to Tx6.r_acc_unethical,
        )),
        ReportGroup("content", Tx6.grpContent, R.drawable.ic_image, listOf(
            "con_violating" to Tx6.r_con_violating, "con_media" to Tx6.r_con_media, "con_violence" to Tx6.r_con_violence,
            "con_hate" to Tx6.r_con_hate, "con_fake" to Tx6.r_con_fake, "con_ads" to Tx6.r_con_ads,
            "con_stolen" to Tx6.r_con_stolen, "con_illegal" to Tx6.r_con_illegal,
        )),
        ReportGroup("messages", Tx6.grpMessages, R.drawable.ic_chat, listOf(
            "msg_threat" to Tx6.r_msg_threat, "msg_harass" to Tx6.r_msg_harass, "msg_links" to Tx6.r_msg_links,
            "msg_scam" to Tx6.r_msg_scam, "msg_flood" to Tx6.r_msg_flood, "msg_info" to Tx6.r_msg_info,
        )),
        ReportGroup("other", Tx6.grpOther, R.drawable.ic_help, listOf(
            "oth_terms" to Tx6.r_oth_terms, "oth_suspicious" to Tx6.r_oth_suspicious, "oth_misuse" to Tx6.r_oth_misuse,
            "oth_privacy" to Tx6.r_oth_privacy, "oth_other" to Tx6.r_oth_other,
        )),
    )
}

/**
 * Reports: one per channel per day from this account (v47: and one per story, [story] = its id). Sent to the
 * server, kept here until then.
 */
object ReportStore {
    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v6_reports_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)
    private fun today(): Long = System.currentTimeMillis() / 86_400_000L
    private fun key(ch: Channel, story: String): String = if (story.isEmpty()) "r_${ch.id}" else "rs_$story"

    fun reportedToday(ctx: Context, ch: Channel, story: String = ""): Boolean = p(ctx).getLong(key(ch, story), -1L) == today()

    fun send(ctx: Context, ch: Channel, group: String, reason: String, note: String, story: String = "", done: (Boolean, String?) -> Unit) {
        val body = JSONObject().put("channel", ch.id).put("group", group).put("reason", reason).put("note", note)
        // v47: a story: the same report, kind "story" with the story's id (the server checks it).
        if (story.isNotEmpty()) body.put("kind", "story").put("story", story)
        val k = key(ch, story)
        if (Backend.REMOTE_REPORTS && ch.cloud) {
            Api.call(ctx, "POST", "/v1/reports", body) { r ->
                if (r.ok || r.error == "already") p(ctx).edit().putLong(k, today()).apply()
                done(r.ok, if (r.ok) null else Cloud.message(r.error))
            }
            return
        }
        val prefs = p(ctx)
        val queue = try {
            JSONArray(prefs.getString("queue", "[]"))
        } catch (e: Throwable) { Watch.caught(e, "v6_Report.kt:64");
            JSONArray()
        }
        queue.put(body.put("at", System.currentTimeMillis() / 1000L))
        while (queue.length() > 50) queue.remove(0)
        prefs.edit().putString("queue", queue.toString()).putLong(k, today()).apply()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ done(true, null) }, 700)
    }
}

/** The report sheet for a channel, or (v47) for one of its stories ([story] = the story's id). */
class ReportSheet(private val a: V3Activity, private val ch: Channel, private val story: String = "") : MgSheet(a, 0.78f) {
    private val mainTitle = if (story.isEmpty()) Tx6.reportTitle else Tx47.storyReportTitle
    private val pages = FrameLayout(a)
    private val back: View
    private val title: TextView
    private var page: View
    private var groupId = ""
    private var reasonId = ""
    private var sending = false

    init {
        val col = a.column()
        val head = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(8), 0, a.dp(24), a.dp(8))
        }
        back = a.iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { showGroups(true) }
        back.visibility = View.GONE
        head.addView(back)
        val texts = a.column()
        title = a.text(mainTitle, Ty.titleLarge, s.onSurface, 1)
        texts.addView(title)
        val sub = if (story.isEmpty()) ch.title else String.format(Locale.US, Tx47.storyFrom, ch.title)
        texts.addView(a.text(sub, Ty.bodyMedium, s.onSurfaceVariant, 1))
        head.addView(texts, lp(0, WRAP, 1f).apply { marginStart = a.dp(16) })
        col.addView(head, lp(MATCH, WRAP))
        col.addView(pages, lp(MATCH, 0, 1f))
        content.addView(col, flp(MATCH, MATCH))
        page = groupsPage()
        pages.addView(page, flp(MATCH, MATCH))
    }

    override fun show() {
        if (ReportStore.reportedToday(a, ch, story)) {
            a.errorNote(if (story.isEmpty()) Tx6.reportAlready else Tx47.storyReportAlready)
            return
        }
        super.show()
    }

    /* ---------- pages ---------- */

    private fun groupsPage(): View {
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        val list = a.column().apply { setPadding(0, 0, 0, a.dp(16)) }
        list.addView(a.text(Tx6.reportWhy, Ty.titleSmall, s.primary, 2).apply {
            setPadding(a.dp(24), a.dp(4), a.dp(24), a.dp(8))
        }, lp(MATCH, WRAP))
        // v47: a story has no messages to report: those reasons are left out for it.
        ReportReasons.groups().filter { story.isEmpty() || it.id != "messages" }.forEach { g ->
            val r = rowBase { openGroup(g) }
            r.addView(a.icon(g.icon, s.onSurfaceVariant, 24))
            r.addView(a.text(g.label, Ty.bodyLarge, s.onSurface, 2), lp(0, WRAP, 1f).apply { marginStart = a.dp(16) })
            r.addView(a.icon(R.drawable.ic_chevron_right, s.onSurfaceVariant, 20))
            list.addView(r, lp(MATCH, WRAP))
        }
        scroll.addView(list)
        return scroll
    }

    private fun reasonsPage(g: ReportGroup): View {
        val frame = a.column()
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        val list = a.column().apply { setPadding(0, 0, 0, a.dp(8)) }
        val radios = ArrayList<Pair<String, RadioDot>>()
        val bottom = a.column().apply {
            setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(16))
            visibility = View.GONE
        }
        g.reasons.forEach { (id, label) ->
            val dot = RadioDot(a, s)
            radios.add(id to dot)
            val r = rowBase {
                reasonId = id
                radios.forEach { (rid, d) -> d.set(rid == id, true) }
                if (bottom.visibility != View.VISIBLE) {
                    bottom.visibility = View.VISIBLE
                    bottom.alpha = 0f
                    bottom.translationY = a.dpf(24f)
                    bottom.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
                }
            }
            r.addView(a.text(label, Ty.bodyLarge, s.onSurface, 3), lp(0, WRAP, 1f))
            r.addView(dot, lp(a.dp(20), a.dp(20)).apply { marginStart = a.dp(16) })
            list.addView(r, lp(MATCH, WRAP))
        }
        scroll.addView(list)
        frame.addView(scroll, lp(MATCH, 0, 1f))

        val note = EditText(a).apply {
            hint = Tx6.reportDetails
            style(Ty.bodyLarge, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            background = rounded(s.surfaceContainerHigh, a.dpf(20f))
            setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
            minHeight = a.dp(48)
            maxLines = 4
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InvisibleFilter(), InputFilter.LengthFilter(Rules6.REPORT_NOTE_MAX))
        }
        bottom.addView(note, lp(MATCH, WRAP))
        lateinit var sendBtn: PrimaryButton
        sendBtn = PrimaryButton(a, s, Tx6.reportSend) { send(note.text.toString().trim(), sendBtn) }
        bottom.addView(sendBtn, lp(MATCH, a.dp(52)).apply { topMargin = a.dp(12) })
        frame.addView(bottom, lp(MATCH, WRAP))
        return frame
    }

    private fun rowBase(onClick: () -> Unit): LinearLayout = a.row().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(a.dp(24), a.dp(8), a.dp(24), a.dp(8))
        minimumHeight = a.dp(56)
        background = rippleRect(s.onSurface)
        isClickable = true
        setOnClickListener { onClick() }
    }

    /* ---------- moves ---------- */

    private fun openGroup(g: ReportGroup) {
        groupId = g.id
        reasonId = ""
        title.text = g.label
        back.visibility = View.VISIBLE
        swap(reasonsPage(g), forward = true)
    }

    private fun showGroups(animate: Boolean) {
        if (groupId.isEmpty() || sending) return
        groupId = ""
        reasonId = ""
        title.text = mainTitle
        back.visibility = View.GONE
        a.hideKeyboard()
        if (animate) swap(groupsPage(), forward = false)
    }

    /** Pages slide sideways (mirrored for Arabic), the old one fades out. */
    private fun swap(next: View, forward: Boolean) {
        val old = page
        page = next
        val w = pages.width.toFloat().coerceAtLeast(a.dpf(300f))
        val dir = (if (forward) 1f else -1f) * (if (a.isRtl3()) -1f else 1f)
        pages.addView(next, flp(MATCH, MATCH))
        next.translationX = w * 0.3f * dir
        next.alpha = 0f
        next.animate().translationX(0f).alpha(1f).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        old.animate().translationX(-w * 0.3f * dir).alpha(0f).setDuration(200).withEndAction { pages.removeView(old) }.start()
    }

    private fun send(note: String, btn: PrimaryButton) {
        if (reasonId.isEmpty() || sending) return
        sending = true
        a.hideKeyboard()
        btn.setBusy(true)
        ReportStore.send(a, ch, groupId, reasonId, note, story) { ok, error ->
            sending = false
            btn.setBusy(false)
            if (!ok) {
                SwipeSnack.show(content, s, error ?: Tx6.errGeneric, error = true)
                return@send
            }
            showDone()
        }
    }

    /** A check mark pops in, the thank-you line fades up, then the sheet closes by itself. */
    private fun showDone() {
        back.visibility = View.GONE
        val box = a.column().apply { gravity = Gravity.CENTER }
        val circle = FrameLayout(a).apply { background = oval(s.primaryContainer) }
        circle.addView(a.icon(R.drawable.ic_check, s.onPrimaryContainer, 40), flp(a.dp(40), a.dp(40), Gravity.CENTER))
        box.addView(circle, lp(a.dp(80), a.dp(80)))
        val line = a.text(Tx6.reportSent, Ty.bodyLarge, s.onSurface).apply { gravity = Gravity.CENTER }
        box.addView(line, lp(MATCH, WRAP).apply {
            topMargin = a.dp(20)
            marginStart = a.dp(32)
            marginEnd = a.dp(32)
        })
        swap(box, forward = true)
        circle.scaleX = 0f
        circle.scaleY = 0f
        circle.animate().scaleX(1f).scaleY(1f).setStartDelay(120).setDuration(420).setInterpolator(OvershootInterpolator(2.2f)).start()
        line.alpha = 0f
        line.translationY = a.dpf(12f)
        line.animate().alpha(1f).translationY(0f).setStartDelay(260).setDuration(260).start()
        box.postDelayed({ close() }, 1800)
    }
}

/** A round radio mark that fills in with a small pop. */
class RadioDot(ctx: Context, private val s: Mg) : FrameLayout(ctx) {
    private val ring = View(ctx)
    private val dot = View(ctx)
    private var on = false

    init {
        addView(ring, flp(MATCH, MATCH))
        dot.background = oval(s.primary)
        addView(dot, flp(ctx.dp(10), ctx.dp(10), Gravity.CENTER))
        dot.scaleX = 0f
        dot.scaleY = 0f
        paint()
    }

    private fun paint() {
        ring.background = stroke(context.dpf(10f), context.dp(2), if (on) s.primary else s.onSurfaceVariant)
    }

    fun set(value: Boolean, animate: Boolean) {
        if (value == on) return
        on = value
        paint()
        val t = if (on) 1f else 0f
        if (animate) dot.animate().scaleX(t).scaleY(t).setDuration(200).setInterpolator(OvershootInterpolator(2f)).start()
        else {
            dot.scaleX = t
            dot.scaleY = t
        }
    }
}
