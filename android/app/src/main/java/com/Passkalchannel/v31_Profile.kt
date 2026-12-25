// Profiles like Telegram: several pictures (the main one + up to 9 more, one after another with a
// line on top), a short bio, and one channel of your own shown under the bio. Your profile and
// anyone's profile (opened from a comment) look the same; the server decides what others see.
package com.Passkalchannel

import android.content.Context
import android.graphics.Color
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONObject
import java.util.Locale

/** Your extra pictures and your channel on this phone (the bio lives in ProfileStore). */
object ProfileMore {
    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v31_profile_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)

    fun photos(ctx: Context): List<String> = p(ctx).getString("photos", "").orEmpty().split(',').filter { it.isNotEmpty() }.take(9)

    fun setPhotos(ctx: Context, keys: List<String>) {
        p(ctx).edit().putString("photos", keys.joinToString(",")).apply()
    }

    /** Your channel on the profile: {id, title, username, photo, subscribers} or null. */
    fun channel(ctx: Context): JSONObject? = p(ctx).getString("channel", "").orEmpty().takeIf { it.startsWith("{") }?.let {
        try { JSONObject(it) } catch (e: Exception) { null }
    }

    fun setChannel(ctx: Context, o: JSONObject?) {
        p(ctx).edit().putString("channel", o?.toString() ?: "").apply()
    }

    fun verified(ctx: Context): Boolean = p(ctx).getBoolean("verified", false)

    /** From /v1/me/get. */
    /** v35: your emoji status (a moving Passkal emoji after your name; channel owners). */
    fun es(ctx: Context): String = p(ctx).getString("es", "").orEmpty()

    fun setEs(ctx: Context, v: String) {
        p(ctx).edit().putString("es", v).apply()
    }

    fun fromServer(ctx: Context, me: JSONObject) {
        p(ctx).edit().putBoolean("verified", me.optBoolean("verified")).putString("es", me.optString("es")).apply()
        setPhotos(ctx, Cloud.keysOf(me.optJSONArray("photos")))
        setChannel(ctx, me.optJSONObject("channel"))
        // v46: your date of birth and who sees it (servers before v46 send nothing: kept as it is).
        if (me.has("birthday")) Birthday46.fromServer(ctx, me.optJSONObject("birthday"))
    }

    fun savePhotos(ctx: Context, keys: List<String>, done: (String?) -> Unit) {
        Api.call(ctx, "POST", "/v1/me/photos", JSONObject().put("photos", org.json.JSONArray(keys))) { r ->
            if (!r.ok) return@call done(r.error ?: "network")
            setPhotos(ctx, Cloud.keysOf(r.data?.optJSONArray("photos")))
            done(null)
        }
    }

    fun saveChannel(ctx: Context, id: Long, done: (String?) -> Unit) {
        Api.call(ctx, "POST", "/v1/me/channel", JSONObject().put("channel", id)) { r ->
            if (!r.ok) return@call done(r.error ?: "network")
            setChannel(ctx, r.data?.optJSONObject("channel"))
            done(null)
        }
    }
}

object ProfileParts {
    fun subs(n: Int): String = String.format(Locale.US, "%,d ", n) + if (n == 1) Tx3.subscriberOne else Txt.subscribersSuffix

    /** The bio as a card row (like Telegram's "Bio"). */
    fun bioCard(a: V3Activity, s: Mg, bio: String): View {
        val c = a.card(s)
        c.addView(a.infoRow(s, bio, Tx6.profBio, R.drawable.ic_notes, s.tertiary, links = true) { a.copyNote(bio) })
        return c
    }

    /** The person's channel, under the bio: picture, name, subscribers; tap opens it. */
    fun channelCard(a: V3Activity, s: Mg, o: JSONObject): View {
        val c = a.card(s)
        val row = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener {
                val u = o.optString("username")
                if (u.isNotEmpty()) InternalLink.openPart(a, u)
            }
        }
        val title = o.optString("title")
        val face = AvatarView(a, title, 48)
        val key = o.optString("photo")
        if (key.isNotEmpty()) RoomPics.into(a, key, face)
        row.addView(face, LinearLayout.LayoutParams(a.dp(48), a.dp(48)))
        val t = a.column()
        val nameRow = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        nameRow.addView(a.text(title, Ty.titleSmall, s.onSurface, 1))
        // v47: a verified channel's link shows Passkal's own gold badge (as next to its name everywhere), not a blue check.
        if (o.optBoolean("verified")) nameRow.addView(OfficialBadge(a), LinearLayout.LayoutParams(a.dp(16), a.dp(16)).apply { marginStart = a.dp(4) })
        t.addView(nameRow)
        t.addView(a.text(subs(o.optInt("subscribers")) + "  ·  @" + o.optString("username"), Ty.bodySmall, s.onSurfaceVariant, 1))
        row.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = a.dp(14); marginEnd = a.dp(8) })
        row.addView(a.icon(R.drawable.ic_chevron_right, s.onSurfaceVariant, 20))
        c.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        return c
    }

    /** The ID with a copy button. */
    fun idRow(a: V3Activity, s: Mg, pid: String): View {
        val row = a.row().apply {
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(a.dp(14), a.dp(6), a.dp(8), a.dp(6))
            background = ripple(s.onSurface, rounded(s.surfaceContainerHigh, a.dpf(16f)), rounded(Color.WHITE, a.dpf(16f)))
            isClickable = true
            setOnClickListener { a.copyNote(pid, "✓ " + Tx6.pidCopied) }
        }
        row.addView(a.text("ID", Ty.labelMedium, s.primary, 1))
        row.addView(a.text(pid, Ty.bodyMedium, s.onSurfaceVariant, 1).apply {
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.NORMAL)
            textDirection = View.TEXT_DIRECTION_LTR
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = a.dp(6) })
        row.addView(SvgIcon(a, Icons20.COPY, s.primary), LinearLayout.LayoutParams(a.dp(16), a.dp(16)).apply { marginStart = a.dp(8) })
        return row
    }
}

/**
 * Someone's profile (from a comment): it comes up from the bottom over the whole screen, X closes it.
 * Their round picture (pull down: it opens full size, tap the sides for the others), name, ID (copy),
 * bio and channel; ⋮ → report.
 */
class UserCardSheet(
    private val a: V3Activity,
    private val ch: Channel,
    private val uid: String,
    private val name: String,
    private val photo: String,
    private val pid: String,
    private val self: Boolean,
) : MgSheet(a, 1f) {
    private val body = a.column()
    private val sc = PullScroll(a).apply { isVerticalScrollBarEnabled = false }

    init {
        val col = a.column()
        val top = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(4), 0, a.dp(4), a.dp(4))
        }
        top.addView(a.iconButton(R.drawable.ic_close, s.onSurface, Txt.close) { close() })
        top.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
        lateinit var more: View
        more = a.iconButton(R.drawable.ic_more_vert, s.onSurface, Txt.more) {
            MgMenu.show(more, s, listOf(
                SheetAction(Tx6.cmtReport, R.drawable.ic_flag) { report(a, ch, uid) },
                SheetAction(Txt.copy + " ID", R.drawable.ic_content_copy) { if (pid.isNotEmpty()) a.copyNote(pid, Tx6.pidCopied) },
            ))
        }
        if (!self) top.addView(more)
        col.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(body, LinearLayout.LayoutParams(MATCH, WRAP))
        sc.addView(col)
        content.addView(sc, FrameLayout.LayoutParams(MATCH, MATCH))
        draw(listOf(photo).filter { it.isNotEmpty() }, name, pid, "", null)
        val q = JSONObject().apply { if (uid.isNotEmpty()) put("uid", uid) else put("pid", pid) }
        Api.call(a, "POST", "/v1/users/profile", q) { r ->
            val d = r.data
            if (a.isFinishing || !r.ok || d == null) return@call
            val keys = (listOf(d.optString("photo")) + Cloud.keysOf(d.optJSONArray("photos"))).filter { it.isNotEmpty() }
            draw(keys, d.optString("name").ifEmpty { name }, d.optString("pid").ifEmpty { pid }, d.optString("bio"), d.optJSONObject("channel"), d.optBoolean("verified"),
                Bday46.from(d.optJSONObject("birthday")))
        }
    }

    private fun draw(keys: List<String>, name: String, pid: String, bio: String, channel: JSONObject?, verified: Boolean = false, birthday: Bday46? = null) {
        body.removeAllViews()
        val inner = a.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(a.dp(16), 0, a.dp(16), a.dp(24))
        }
        Pics.files(a, keys) { k, files ->
            if (a.isFinishing) return@files
            lateinit var head: PullHeader
            head = PullHeader(a, name, files.firstOrNull(), 112, onTap = {
                Pics.viewer(a, head)
            }) { anchor ->
                MgMenu.show(anchor, s, listOf(SheetAction(Tx6.cmtReport, R.drawable.ic_flag) { report(a, ch, uid) }), dark = true)
            }
            head.setPages(k, files)
            sc.header = head
            inner.addView(head, 0, LinearLayout.LayoutParams(MATCH, WRAP).apply { marginStart = -a.dp(16); marginEnd = -a.dp(16) })
        }
        val nameRow = a.row().apply { gravity = Gravity.CENTER }
        nameRow.addView(a.text(name, Ty.headlineSmallEmph, s.onSurface, 2).apply {
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        })
        if (verified) VerifiedMark.add(nameRow, a, 22)
        inner.addView(nameRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(14) })
        if (verified) inner.addView(VerifyInfo.line(a, s, account = true), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = a.dp(4) })
        if (pid.isNotEmpty()) inner.addView(ProfileParts.idRow(a, s, pid), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = a.dp(8) })
        if (bio.isNotBlank()) inner.addView(ProfileParts.bioCard(a, s, bio), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(16) })
        // v46: the date of birth, only when the server let it through (its owner's privacy setting).
        if (birthday != null) {
            inner.addView(BirthdayUi46.card(a, s, birthday, self, "u:" + uid.ifEmpty { pid }, { content }, null),
                LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(if (bio.isNotBlank()) 12 else 16) })
        }
        if (channel != null && channel.optString("username").isNotEmpty()) {
            inner.addView(a.sectionHeader(Tx6.profChannel, s), LinearLayout.LayoutParams(MATCH, WRAP))
            inner.addView(ProfileParts.channelCard(a, s, channel), LinearLayout.LayoutParams(MATCH, WRAP))
        }
        body.addView(inner, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    companion object {
        /** Report a person (from a comment): a reason, sent with the channel; the dashboard sees who. */
        fun report(a: V3Activity, ch: Channel, uid: String) {
            val reasons = listOf("acc_abuse" to Tx6.cmtRepAbuse, "acc_spam" to Tx6.cmtRepSpam, "acc_threat" to Tx6.cmtRepThreat, "acc_fake" to Tx6.cmtRepFake, "acc_inapp" to Tx6.cmtRepOther)
            ActionSheet(a, Tx6.cmtReport, reasons.map { (k, label) ->
                SheetAction(label, R.drawable.ic_flag) {
                    Api.call(a, "POST", "/v1/reports", JSONObject().put("channel", ch.id).put("group", "comment").put("reason", k).put("note", "").put("user", uid)) { r ->
                        if (a.isFinishing) return@call
                        if (r.ok || r.error == "already") a.note(Tx6.cmtReported) else a.errorNote(Cloud.message(r.error ?: "network"))
                    }
                }
            }).show()
        }
    }
}

/**
 * Pictures like Telegram: "change picture" adds a new main one and keeps the old ones; any of them
 * can be made the main one again or deleted (⋮ on the opened picture). The server does each change.
 */
object Pics {
    fun mine(ctx: Context): List<String> = listOfNotNull(ProfileStore.photoKey(ctx).takeIf { it.isNotEmpty() }) + ProfileMore.photos(ctx)

    fun of(ch: Channel): List<String> = listOfNotNull(ch.photoKey.takeIf { it.isNotEmpty() }) + ch.photoKeys

    /** The files of [keys] (downloaded when needed), in order; the ones that fail are left out. */
    fun files(a: V3Activity, keys: List<String>, done: (List<String>, List<String>) -> Unit) {
        if (keys.isEmpty()) return done(emptyList(), emptyList())
        val got = arrayOfNulls<String>(keys.size)
        var left = keys.size
        keys.forEachIndexed { i, k ->
            RoomPics.get(a, k) { p ->
                got[i] = p
                left--
                if (left == 0) {
                    val ks = ArrayList<String>()
                    val ps = ArrayList<String>()
                    keys.forEachIndexed { j, kk -> got[j]?.let { ks.add(kk); ps.add(it) } }
                    done(ks, ps)
                }
            }
        }
    }

    /** Full screen, from the picture shown now (swipe through them all). */
    fun viewer(a: V3Activity, head: PullHeader) {
        val list = head.allPaths
        val here = head.currentPath ?: return
        val v = PhotoViewer(a, PhotoSource.file(here), head)
        v.pages = list.map { PhotoSource.file(it) }
        v.index = list.indexOf(here).coerceAtLeast(0)
        v.show()
    }

    fun me(a: V3Activity, op: String, key: String, done: (String?) -> Unit) {
        Api.call(a, "POST", "/v1/me/pic", JSONObject().put("op", op).put("key", key)) { r ->
            val d = r.data
            if (!r.ok || d == null) return@call done(r.error ?: "network")
            ProfileMore.setPhotos(a, Cloud.keysOf(d.optJSONArray("photos")))
            val main = d.optString("photo")
            when {
                main.isEmpty() -> {
                    ProfileStore.setPhotoFromServer(a, "", null)
                    done(null)
                }
                main == ProfileStore.photoKey(a) -> done(null)
                else -> RoomPics.get(a, main) { p ->
                    ProfileStore.setPhotoFromServer(a, main, p)
                    done(null)
                }
            }
        }
    }

    fun channel(a: V3Activity, ch: Channel, op: String, key: String, done: (String?) -> Unit) {
        Api.call(a, "POST", "/v1/channels/pic", JSONObject().put("id", ch.id).put("op", op).put("key", key)) { r ->
            val o = r.data?.optJSONObject("channel")
            if (!r.ok || o == null) return@call done(r.error ?: "network")
            ch.photoKeys = Cloud.keysOf(o.optJSONArray("photos"))
            val main = o.optString("photo")
            val after = {
                ch.version++
                Demo.save(a)
                done(null)
            }
            when {
                main.isEmpty() -> {
                    ch.photoKey = ""
                    ch.photoPath = null
                    after()
                }
                main == ch.photoKey -> after()
                else -> RoomPics.get(a, main) { p ->
                    ch.photoKey = main
                    if (p != null) ch.photoPath = p
                    after()
                }
            }
        }
    }

    /** The ⋮ of an opened picture you may change: make it the main one, delete it, save it. */
    fun menu(a: V3Activity, s: Mg, anchor: View, head: PullHeader, change: ((String, String) -> Unit)?, extra: List<SheetAction> = emptyList()) {
        val items = ArrayList<SheetAction>()
        val key = head.currentKey
        if (change != null && key.isNotEmpty()) {
            if (head.currentIndex > 0) items.add(SheetAction(Tx6.picMakeMain, R.drawable.ic_image) { change("main", key) })
            items.add(SheetAction(Tx6.picDelete, R.drawable.ic_delete, danger = true) {
                MgDialog.show(a, s, Tx6.picDelete, Tx6.picDeleteBody, Txt.delete, Txt.cancel) { change("del", key) }
            })
        }
        items.addAll(extra)
        if (items.isNotEmpty()) MgMenu.show(anchor, s, items, dark = true)
    }

    /** "Change picture": a new picture (sent first), added as the main one; the old ones stay. */
    fun add(a: V3Activity, path: String, send: (String, (String?) -> Unit) -> Unit, done: (Boolean) -> Unit) {
        a.note(Tx6.chPhotoSending)
        Cloud.uploadPicture(a, path) { id, err ->
            if (id == null) {
                a.errorNote(Cloud.message(err ?: "network"))
                return@uploadPicture done(false)
            }
            send(id) { e ->
                if (a.isFinishing) return@send
                if (e != null) a.errorNote(Cloud.message(e))
                done(e == null)
            }
        }
    }
}

/** Edit profile: the bio and which of your channels shows on your profile (one profile picture, v35). */
object ProfileEditParts {
    fun bioField(a: V3Activity, s: Mg): MgTextField {
        val f = MgTextField(a, s, Tx6.profBio, multiLine = true)
        f.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        f.input.filters = arrayOf(InvisibleFilter(), InputFilter.LengthFilter(120))
        f.input.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        f.setText(ProfileStore.bio(a))
        return f
    }

    /**
     * v35: your public channels with their round picture and name; the one shown on your profile has a ✓ and
     * can't be picked again (nothing is sent for it). Remove takes it off.
     */
    private fun pickChannel(a: V3Activity, s: Mg, mine: List<Channel>, curId: Long, onChange: () -> Unit) {
        val sheet = MgSheet(a)
        val col = a.column().apply { setPadding(0, 0, 0, a.dp(12)) }
        col.addView(a.text(Tx6.profAddChannel, Ty.titleMedium, s.onSurface, 1).apply {
            setPadding(a.dp(24), 0, a.dp(24), a.dp(8))
        }, lp(MATCH, WRAP))
        val list = a.column()
        mine.forEach { ch ->
            val on = ch.id == curId
            val r = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(8))
                minimumHeight = a.dp(60)
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener {
                    if (on) return@setOnClickListener
                    sheet.close()
                    ProfileMore.saveChannel(a, ch.id) { err -> if (!a.isFinishing) { if (err != null) a.errorNote(Cloud.message(err)) else { a.note(Tx6.profChannelSaved); onChange() } } }
                }
            }
            r.addView(AvatarView(a, ch.title, 42, ch.photoPath), lp(a.dp(42), a.dp(42)))
            val t = a.column()
            t.addView(a.text(ch.title, Ty.bodyLarge, s.onSurface, 1))
            if (ch.username.isNotEmpty()) t.addView(a.text("@" + ch.username, Ty.bodySmall, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
            r.addView(t, lp(0, WRAP, 1f).apply { marginStart = a.dp(14); marginEnd = a.dp(8) })
            if (on) {
                r.addView(FrameLayout(a).apply {
                    background = oval(s.primary)
                    addView(SvgIcon(a, Icons35.CHECK, s.onPrimary), flp(a.dp(16), a.dp(16), Gravity.CENTER))
                }, lp(a.dp(26), a.dp(26)))
            }
            list.addView(r, lp(MATCH, WRAP))
        }
        col.addView(ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(list) }, lp(MATCH, WRAP))
        if (curId != 0L) {
            val rm = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(8))
                minimumHeight = a.dp(56)
                background = rippleRect(s.error)
                isClickable = true
                setOnClickListener {
                    sheet.close()
                    ProfileMore.saveChannel(a, 0L) { err -> if (!a.isFinishing) { if (err != null) a.errorNote(Cloud.message(err)) else onChange() } }
                }
            }
            rm.addView(IconBox.make(a, s, R.drawable.ic_delete, s.error, IconBox.ROW, IconBox.ICON))
            rm.addView(a.text(Tx6.profRemoveChannel, Ty.bodyLarge, s.error, 1), lp(0, WRAP, 1f).apply { marginStart = a.dp(14) })
            col.addView(rm, lp(MATCH, WRAP).apply { topMargin = a.dp(4) })
        }
        sheet.content.addView(col, flp(MATCH, WRAP))
        sheet.show()
    }

    /** "Add a channel": pick one of your public channels (or none). */
    fun channelRow(a: V3Activity, s: Mg, onChange: () -> Unit): View {
        val c = a.card(s)
        val cur = ProfileMore.channel(a)
        c.addView(a.infoRow(s, cur?.optString("title")?.ifEmpty { null } ?: Tx6.profAddChannel,
            if (cur != null) Tx6.profChannel else Tx6.profAddChannelSub, R.drawable.ic_campaign, s.primary, trailing = R.drawable.ic_chevron_right) {
            val mine = Demo.channels.filter { it.owned && it.cloud && it.isPublic && it.removed.isEmpty() && !it.official }
            if (mine.isEmpty()) return@infoRow a.errorNote(Tx6.profNoPublic)
            pickChannel(a, s, mine, cur?.optLong("id") ?: 0L, onChange)
        })
        return c
    }
}
