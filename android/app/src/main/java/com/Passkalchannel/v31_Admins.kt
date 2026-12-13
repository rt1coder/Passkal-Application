// Channel admins (like Telegram): the owner adds an admin by their account ID, picks what they may do,
// changes it or dismisses them at any time (all at once). Admins can never add admins. The server
// checks every right on every action; this screen only shows and asks.
package com.Passkalchannel

import android.annotation.SuppressLint
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** One right an admin can have. */
class AdmRight(val key: String, val title: String, val sub: String)

object AdmRights {
    /** "Manage messages" holds three of them (like Telegram). */
    val messages = listOf("post", "edit", "del")

    fun all(): List<AdmRight> = listOf(
        AdmRight("info", Tx6.admInfo, Tx6.admInfoSub),
        AdmRight("post", Tx6.admPost, Tx6.admPostSub),
        AdmRight("edit", Tx6.admEdit, Tx6.admEditSub),
        AdmRight("del", Tx6.admDel, Tx6.admDelSub),
        AdmRight("pin", Tx6.admPin, Tx6.admPinSub),
        AdmRight("invite", Tx6.admInvite, Tx6.admInviteSub),
        AdmRight("live", Tx6.admLive, Tx6.admLiveSub),
        AdmRight("ban", Tx6.admBan, Tx6.admBanSub),
        AdmRight("cmt", Tx6.admCmt, Tx6.admCmtSub),
    )

    val defaults = listOf("post", "edit", "del", "pin", "cmt")

    fun count(perms: List<String>): String = String.format(Locale.US, Tx6.admRightsCount, perms.count { k -> all().any { it.key == k } }, all().size)
}

class AdmPerson(val raw: JSONObject) {
    private val o = raw
    val uid: String = o.optString("uid")
    val name: String = o.optString("name").ifEmpty { "Passkal" }
    val photo: String = o.optString("photo")
    val pid: String = o.optString("pid")
    val owner: Boolean = o.optBoolean("owner")
    val member: Boolean = o.optBoolean("member", true)
    val perms: List<String>? = o.optJSONArray("perms")?.let { a -> (0 until a.length()).map { a.optString(it) } }
}

/** The admins of a channel: the owner first; the owner adds, changes and dismisses. */
class V31AdminsActivity : V3Activity() {
    private lateinit var ch: Channel
    private lateinit var list: LinearLayout
    private var amOwner = false
    private var me = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Demo.load(this)
        val found = Demo.find(intent.getLongExtra("id", 0L))
        if (found == null || !found.cloud) {
            finish()
            return
        }
        ch = found
        amOwner = ch.owned
        setScreen(build())
    }

    override fun onResume() {
        super.onResume()
        if (!::ch.isInitialized) return
        AdmCache.onFail = { msg -> if (!isFinishing) { errorNote(msg); load() } }
        AdmCache.saved?.let { note(it) }
        AdmCache.saved = null
        load()
    }

    override fun onPause() {
        super.onPause()
        AdmCache.onFail = null
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(Tx6.admTitle, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        root.addView(bar)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(dp(16), dp(8), dp(16), dp(32)) }
        if (amOwner) {
            val add = card(s)
            add.addView(infoRow(s, Tx6.admAdd, Tx6.admAddSub, R.drawable.ic_person_add, s.primary, trailing = null) {
                AdmFindSheet(this, ch) { p -> openRights(p, true) }.show()
            })
            col.addView(add, lp(MATCH, WRAP))
        }
        col.addView(sectionHeader(Tx6.admTitle, s), lp(MATCH, WRAP))
        list = card(s)
        list.addView(text("…", Ty.bodyMedium, s.onSurfaceVariant).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) })
        col.addView(list, lp(MATCH, WRAP))
        col.addView(text(Tx6.admNote, Ty.bodySmall, s.onSurfaceVariant), lp(MATCH, WRAP).apply {
            topMargin = dp(8)
            marginStart = dp(16)
            marginEnd = dp(16)
        })
        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        return root
    }

    private fun load() {
        // v35: the last list shows at once (and any change you just made); the server's answer follows.
        AdmCache.get(ch.id)?.let { show(it) }
        Api.call(this, "POST", "/v1/admins/list", JSONObject().put("channel", ch.id)) { r ->
            if (isFinishing) return@call
            val d = r.data
            if (!r.ok || d == null) {
                errorNote(Cloud.message(r.error ?: "network"))
                if (r.code == 403) finish()
                return@call
            }
            if (AdmCache.busy(ch.id)) return@call
            AdmCache.put(ch.id, d)
            show(d)
        }
    }

    private fun show(d: JSONObject) {
        run {
            amOwner = d.optBoolean("owner")
            me = d.optString("me")
            val a = d.optJSONArray("admins") ?: JSONArray()
            val people = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> AdmPerson(o) } }
            // My own rights changed (or were taken away): the channel learns it now.
            if (!ch.owned) {
                val mine = people.firstOrNull { it.uid == me }?.perms.orEmpty()
                if (mine != ch.perms) {
                    ch.perms = mine
                    ch.version++
                    Demo.save(this)
                }
            }
            draw(people)
        }
    }

    private fun draw(people: List<AdmPerson>) {
        list.removeAllViews()
        people.forEachIndexed { i, p ->
            if (i > 0) list.addView(cardDivider(s))
            list.addView(personRow(p), lp(MATCH, WRAP))
        }
    }

    private fun personRow(p: AdmPerson): View {
        val row = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(4), dp(10))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener {
                when {
                    p.owner -> {}
                    amOwner -> openRights(p, false)
                    p.uid == me -> openRights(p, false)
                }
            }
        }
        val face = AvatarView(this, p.name, 44)
        if (p.photo.isNotEmpty()) RoomPics.into(this, p.photo, face)
        row.addView(face, lp(dp(44), dp(44)))
        val t = column()
        t.addView(text(p.name + if (p.uid == me) "  ·  " + Tx6.admYou else "", Ty.titleSmall, s.onSurface, 1))
        t.addView(text(if (p.owner) Tx6.admOwner else AdmRights.count(p.perms.orEmpty()), Ty.bodySmall, if (p.owner) s.primary else s.onSurfaceVariant, 1))
        row.addView(t, lp(0, WRAP, 1f).apply { marginStart = dp(14) })
        if (!p.owner && amOwner) {
            lateinit var more: View
            more = iconButton(R.drawable.ic_more_vert, s.onSurfaceVariant, Txt.more) {
                MgMenu.show(more, s, listOf(
                    SheetAction(Tx6.admEditRights, R.drawable.ic_edit) { openRights(p, false) },
                    SheetAction(Tx6.admDismiss, R.drawable.ic_block, danger = true) { dismiss(p) },
                ))
            }
            row.addView(more)
        } else if (p.owner) {
            row.addView(text(Tx6.admOwnerTag, Ty.labelMedium, s.primary, 1), lp(WRAP, WRAP).apply { marginEnd = dp(12) })
        }
        return row
    }

    private fun openRights(p: AdmPerson, fresh: Boolean) {
        AdmRightsStore.pending = p
        startActivity(android.content.Intent(this, V31AdminRightsActivity::class.java).putExtra("id", ch.id).putExtra("fresh", fresh))
    }

    private fun dismiss(p: AdmPerson) {
        Confirm35.show(this, s, Tx6.admDismiss, String.format(Locale.US, Tx6.admDismissBody, p.name), Tx6.admDismissOk, Txt.cancel) {
            // At once on screen; the server follows (and the list comes back if it refused).
            AdmCache.remove(ch.id, p.uid)
            AdmCache.get(ch.id)?.let { show(it) }
            note(Tx6.admDismissed)
            AdmCache.start(ch.id)
            Api.call(this, "POST", "/v1/admins/remove", JSONObject().put("channel", ch.id).put("uid", p.uid)) { r ->
                AdmCache.done(ch.id)
                if (!r.ok) {
                    AdmCache.drop(ch.id)
                    if (!isFinishing) { errorNote(Cloud.message(r.error ?: "network")); load() }
                }
            }
        }
    }
}

/** v35: the admins list as last seen, changed at once by your own edits (no waiting on the screens). */
object AdmCache {
    private val lists = HashMap<Long, JSONObject>()
    private val running = HashMap<Long, Int>()

    /** The admins page sets this while it's open: a save that the server refused is told at once. */
    var onFail: ((String) -> Unit)? = null
    /** "Saved" for the admins page to show when it comes back. */
    var saved: String? = null

    fun fail(msg: String) {
        val f = onFail
        if (f != null) f(msg) else PendingNote.set(msg)
    }

    /** Opening the channel's settings fetches the list already, so the admins page opens ready. */
    fun prefetch(ctx: android.content.Context, id: Long) {
        if (lists.containsKey(id) || busy(id)) return
        Api.call(ctx, "POST", "/v1/admins/list", JSONObject().put("channel", id)) { r -> if (r.ok && r.data != null && !busy(id)) lists[id] = r.data }
    }

    fun get(id: Long): JSONObject? = lists[id]
    fun put(id: Long, d: JSONObject) { lists[id] = d }
    fun drop(id: Long) { lists.remove(id) }
    fun busy(id: Long): Boolean = (running[id] ?: 0) > 0
    fun start(id: Long) { running[id] = (running[id] ?: 0) + 1 }
    fun done(id: Long) { running[id] = ((running[id] ?: 1) - 1).coerceAtLeast(0) }

    fun remove(id: Long, uid: String) {
        val d = lists[id] ?: return
        val a = d.optJSONArray("admins") ?: return
        val keep = JSONArray()
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { if (it.optString("uid") != uid) keep.put(it) }
        d.put("admins", keep)
    }

    fun set(id: Long, p: AdmPerson, perms: List<String>) {
        val d = lists[id] ?: return
        val a = d.optJSONArray("admins") ?: JSONArray().also { d.put("admins", it) }
        val o = JSONObject(p.raw.toString()).put("perms", JSONArray(perms)).put("member", true)
        for (i in 0 until a.length()) if (a.optJSONObject(i)?.optString("uid") == p.uid) { a.put(i, o); return }
        a.put(o)
    }
}

/** Hands the chosen person to the rights page (one at a time, never saved). */
object AdmRightsStore {
    var pending: AdmPerson? = null
}

/** Owner: type the person's account ID → they appear → tap to choose their rights. */
class AdmFindSheet(private val a: V3Activity, private val ch: Channel, private val onPick: (AdmPerson) -> Unit) : MgSheet(a) {
    private val field = MgTextField(a, s, Tx6.admFindHint)
    private val result = a.column()
    private var asked = ""

    init {
        val col = a.column().apply { setPadding(a.dp(20), 0, a.dp(20), a.dp(20)) }
        col.addView(a.text(Tx6.admAdd, Ty.titleLarge, s.onSurface, 1), lp(MATCH, WRAP))
        col.addView(a.text(Tx6.admFindSub, Ty.bodySmall, s.onSurfaceVariant, 3), lp(MATCH, WRAP).apply { topMargin = a.dp(4); bottomMargin = a.dp(12) })
        field.input.inputType = InputType.TYPE_CLASS_NUMBER
        field.input.filters = arrayOf(InputFilter.LengthFilter(16))
        field.input.textDirection = View.TEXT_DIRECTION_LTR
        field.setImeDone()
        field.onDone = { find() }
        field.onChange = { t -> if (t.trim().length == 12 && t.trim() != asked) find() }
        col.addView(field, lp(MATCH, WRAP))
        col.addView(result, lp(MATCH, WRAP).apply { topMargin = a.dp(12) })
        content.addView(col, flp(MATCH, WRAP))
        field.post {
            field.input.requestFocus()
            (a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(field.input, 0)
        }
    }

    private fun inlineError(card: View, msg: String) {
        val old = result.findViewWithTag<View>("err")
        if (old != null) result.removeView(old)
        val t = a.text(msg, Ty.bodyMedium, s.error, 3).apply {
            tag = "err"
            setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
            background = rounded(alpha(s.error, 0.1f), a.dpf(14f))
        }
        result.addView(t, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        t.alpha = 0f
        t.animate().alpha(1f).setDuration(160).start()
        card.animate().translationX(a.dpf(8f)).setDuration(50).withEndAction {
            card.animate().translationX(-a.dpf(8f)).setDuration(70).withEndAction { card.animate().translationX(0f).setDuration(60).start() }.start()
        }.start()
    }

    private fun find() {
        val pid = field.value.filter { it.isDigit() }
        if (pid.length < 4 || pid == asked) return
        asked = pid
        result.removeAllViews()
        result.addView(a.text("…", Ty.bodyMedium, s.onSurfaceVariant), lp(MATCH, WRAP))
        Api.call(a, "POST", "/v1/admins/find", JSONObject().put("channel", ch.id).put("pid", pid)) { r ->
            if (a.isFinishing || pid != asked) return@call
            result.removeAllViews()
            val d = r.data
            if (!r.ok || d == null) {
                result.addView(a.text(if (r.code == 404) Tx6.admNotFound else Cloud.message(r.error ?: "network"), Ty.bodyMedium, s.error, 2), lp(MATCH, WRAP))
                return@call
            }
            val p = AdmPerson(d)
            val card = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10))
                background = ripple(s.onSurface, rounded(s.surfaceContainerHigh, a.dpf(16f)), rounded(android.graphics.Color.WHITE, a.dpf(16f)))
                isClickable = true
                setOnClickListener {
                    when {
                        // v35: the red note shows here, inside this window (not behind it).
                        p.owner -> inlineError(this, Tx6.admIsOwner)
                        !p.member -> inlineError(this, Tx6.admNotMember)
                        else -> {
                            close()
                            onPick(p)
                        }
                    }
                }
            }
            val face = AvatarView(a, p.name, 48)
            if (p.photo.isNotEmpty()) RoomPics.into(a, p.photo, face)
            card.addView(face, lp(a.dp(48), a.dp(48)))
            val t = a.column()
            t.addView(a.text(p.name, Ty.titleMedium, s.onSurface, 1))
            t.addView(a.text("ID ${p.pid}", Ty.bodySmall, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LTR })
            val state = when {
                p.owner -> Tx6.admIsOwner
                !p.member -> Tx6.admNotMember
                p.perms != null -> Tx6.admAlready
                else -> Tx6.admTapToAdd
            }
            t.addView(a.text(state, Ty.labelMedium, if (!p.member && !p.owner) s.error else s.primary, 2))
            card.addView(t, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
            card.addView(a.icon(R.drawable.ic_chevron_right, s.onSurfaceVariant, 20))
            result.addView(card, lp(MATCH, WRAP))
        }
    }
}

/** The admin's rights (like Telegram): each one a switch; "add new admins" is always off. */
class V31AdminRightsActivity : V3Activity() {
    private lateinit var ch: Channel
    private lateinit var p: AdmPerson
    private val chosen = LinkedHashSet<String>()
    private val switches = HashMap<String, IosSwitch>()
    private var msgCount: TextView? = null
    private var msgBox: LinearLayout? = null
    private var fresh = false
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Demo.load(this)
        val found = Demo.find(intent.getLongExtra("id", 0L))
        val person = AdmRightsStore.pending
        if (found == null || person == null) {
            finish()
            return
        }
        ch = found
        p = person
        fresh = intent.getBooleanExtra("fresh", false) && p.perms == null
        chosen.addAll(if (p.perms == null) AdmRights.defaults else p.perms.orEmpty())
        setScreen(build())
    }

    private val readOnly get() = !ch.owned

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(if (readOnly) Tx6.admMyRights else if (fresh) Tx6.admNewTitle else Tx6.admEditRights, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        if (!readOnly) bar.addView(FilledIconButton(this, s, R.drawable.ic_check, Txt.save) { save() })
        root.addView(bar)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(dp(16), dp(8), dp(16), dp(32)) }

        val head = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(s.surfaceContainer, dpf(20f))
        }
        val face = AvatarView(this, p.name, 56)
        if (p.photo.isNotEmpty()) RoomPics.into(this, p.photo, face)
        head.addView(face, lp(dp(56), dp(56)))
        val ht = column()
        ht.addView(text(p.name, Ty.titleMedium, s.onSurface, 1))
        ht.addView(text("ID ${p.pid}", Ty.bodySmall, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LTR })
        head.addView(ht, lp(0, WRAP, 1f).apply { marginStart = dp(14) })
        col.addView(head, lp(MATCH, WRAP))

        col.addView(sectionHeader(Tx6.admWhatCan, s), lp(MATCH, WRAP))
        val c = card(s)
        val rights = AdmRights.all()
        rights.firstOrNull { it.key == "info" }?.let { c.addView(switchRow(it)) }
        // Manage messages: N/3, opens to show the three.
        c.addView(cardDivider(s))
        val group = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(12), dp(12))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { msgBox?.let { b -> b.visibility = if (b.visibility == View.VISIBLE) View.GONE else View.VISIBLE } }
        }
        val gt = column()
        gt.addView(text(Tx6.admMessages, Ty.bodyLarge, s.onSurface, 1))
        msgCount = text("", Ty.bodySmall, s.primary, 1)
        gt.addView(msgCount)
        group.addView(gt, lp(0, WRAP, 1f))
        group.addView(icon(R.drawable.ic_keyboard_arrow_down, s.onSurfaceVariant, 22))
        c.addView(group, lp(MATCH, WRAP))
        val box = column().apply { setBackgroundColor(alpha(s.onSurface, 0.03f)) }
        AdmRights.messages.forEach { k -> rights.firstOrNull { it.key == k }?.let { box.addView(switchRow(it, inset = true)) } }
        msgBox = box
        c.addView(box, lp(MATCH, WRAP))
        rights.filter { it.key != "info" && it.key !in AdmRights.messages }.forEach {
            c.addView(cardDivider(s))
            c.addView(switchRow(it))
        }
        // Add new admins: never for an admin.
        c.addView(cardDivider(s))
        val addRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(12), dp(12))
            isClickable = true
            setOnClickListener { errorNote(Tx6.admAddOff) }
        }
        val at = column()
        at.addView(text(Tx6.admAddAdmins, Ty.bodyLarge, s.error, 1))
        at.addView(text(Tx6.admAddOff, Ty.bodySmall, s.onSurfaceVariant, 2))
        addRow.addView(at, lp(0, WRAP, 1f).apply { marginEnd = dp(12) })
        addRow.addView(icon(R.drawable.ic_lock, s.error, 20), lp(dp(20), dp(20)).apply { marginEnd = dp(8) })
        val off = IosSwitch(this, s.dark).apply { setChecked(false, false); isEnabled = false; alpha = 0.5f; isClickable = false }
        addRow.addView(off)
        c.addView(addRow, lp(MATCH, WRAP))
        col.addView(c, lp(MATCH, WRAP))

        if (!fresh && !readOnly) {
            val d = card(s)
            d.addView(infoRow(s, Tx6.admDismiss, "", R.drawable.ic_block, s.error, trailing = null, valueColor = s.error) { dismiss() })
            col.addView(d, lp(MATCH, WRAP).apply { topMargin = dp(16) })
        }
        if (readOnly) {
            val d = card(s)
            d.addView(infoRow(s, Tx6.admResign, "", R.drawable.ic_exit, s.error, trailing = null, valueColor = s.error) { resign() })
            col.addView(d, lp(MATCH, WRAP).apply { topMargin = dp(16) })
        }
        if (!readOnly) col.addView(text(Tx6.admSaveNote, Ty.bodySmall, s.onSurfaceVariant), lp(MATCH, WRAP).apply {
            topMargin = dp(8)
            marginStart = dp(16)
            marginEnd = dp(16)
        })
        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        refreshCount()
        return root
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun switchRow(r: AdmRight, inset: Boolean = false): View {
        val row = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(if (inset) 32 else 16), dp(10), dp(12), dp(10))
            background = rippleRect(s.onSurface)
            isClickable = true
        }
        val t = column()
        t.addView(text(r.title, Ty.bodyLarge, s.onSurface, 1))
        t.addView(text(r.sub, Ty.bodySmall, s.onSurfaceVariant, 2))
        row.addView(t, lp(0, WRAP, 1f).apply { marginEnd = dp(12) })
        val sw = IosSwitch(this, s.dark)
        sw.setChecked(chosen.contains(r.key), false)
        if (readOnly) {
            sw.isClickable = false
            sw.isEnabled = false
        }
        sw.onChange = { on -> set(r.key, on) }
        switches[r.key] = sw
        row.addView(sw)
        row.setOnClickListener {
            if (readOnly) return@setOnClickListener
            sw.setChecked(!sw.checked, true)
            set(r.key, sw.checked)
        }
        return row
    }

    private fun set(k: String, on: Boolean) {
        if (on) chosen.add(k) else chosen.remove(k)
        refreshCount()
    }

    private fun refreshCount() {
        val n = AdmRights.messages.count { chosen.contains(it) }
        msgCount?.text = String.format(Locale.US, "%d/%d", n, AdmRights.messages.size)
    }

    private fun save() {
        if (saving) return
        saving = true
        val keys = AdmRights.all().map { it.key }.filter { chosen.contains(it) }
        // v35: saved at once (the list shows the new rights now); the server follows. If it refuses, the list
        // goes back and the reason shows.
        AdmCache.set(ch.id, p, keys)
        AdmCache.start(ch.id)
        val app = applicationContext
        val chId = ch.id
        Api.call(app, "POST", "/v1/admins/set", JSONObject().put("channel", ch.id).put("uid", p.uid).put("perms", JSONArray(keys))) { r ->
            AdmCache.done(chId)
            if (!r.ok) {
                AdmCache.drop(chId)
                AdmCache.fail(when (r.error) {
                    "not_member" -> Tx6.admNotMember
                    "admins_full" -> Tx6.admFull
                    else -> Cloud.message(r.error ?: "network")
                })
            }
        }
        AdmCache.saved = if (fresh) String.format(Locale.US, Tx6.admAdded, p.name) else Tx6.admSaved
        AdmRightsStore.pending = null
        finish()
    }

    private fun dismiss() {
        MgDialog.show(this, s, Tx6.admDismiss, String.format(Locale.US, Tx6.admDismissBody, p.name), Tx6.admDismissOk, Txt.cancel) {
            Api.call(this, "POST", "/v1/admins/remove", JSONObject().put("channel", ch.id).put("uid", p.uid)) { r ->
                if (isFinishing) return@call
                if (r.ok) {
                    note(Tx6.admDismissed)
                    finish()
                } else errorNote(Cloud.message(r.error ?: "network"))
            }
        }
    }

    private fun resign() {
        MgDialog.show(this, s, Tx6.admResign, Tx6.admResignBody, Tx6.admResign, Txt.cancel) {
            Api.call(this, "POST", "/v1/admins/remove", JSONObject().put("channel", ch.id).put("uid", p.uid)) { r ->
                if (isFinishing) return@call
                if (r.ok) {
                    ch.perms = emptyList()
                    ch.version++
                    Demo.save(this)
                    finish()
                } else errorNote(Cloud.message(r.error ?: "network"))
            }
        }
    }
}
