// Screens: channel info (v2: Join / Leave, Mute, Pin tiles, tap the photo to open it) and
// create / edit channel (v2: the photo comes from the photo sheet and the crop tool, circle).
package com.Passkalchannel

import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.security.SecureRandom
import java.util.Locale

/** Square-ish action tile (icon over label) like Telegram / Monogram profile actions. */
class ActionTile(ctx: Context, private val s: Mg, iconRes: Int, label: String, filled: Boolean, onClick: () -> Unit) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(ctx.dp(4), ctx.dp(12), ctx.dp(4), ctx.dp(10))
        val bg = if (filled) s.primary else s.surfaceContainerHigh
        val fg = if (filled) s.onPrimary else s.primary
        background = rippleRound(if (filled) s.onPrimary else s.onSurface, ctx.dpf(20f), bg)
        isClickable = true
        setOnClickListener { onClick() }
        addView(ctx.icon(iconRes, fg, 24))
        addView(ctx.text(label, Ty.labelMedium, if (filled) s.onPrimary else s.onSurface, 1).apply { gravity = Gravity.CENTER },
            lp(WRAP, WRAP).apply { topMargin = ctx.dp(6) })
    }
}

class V2ChannelInfoActivity : BaseActivity() {
    private lateinit var ch: Channel
    private var shownVersion = 0
    private lateinit var tiles: LinearLayout
    private lateinit var subText: TextView
    private lateinit var avatar: AvatarView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Demo.load(this)
        ChannelPrefs.sync(this)
        val found = Demo.find(intent.getLongExtra("id", 0L))
        if (found == null) {
            finish()
            return
        }
        ch = found
        shownVersion = ch.version
        setScreen(build())
    }

    override fun onResume() {
        super.onResume()
        if (!::ch.isInitialized) return
        if (Demo.find(ch.id) == null) {
            finish()
            return
        }
        if (ch.version != shownVersion) {
            shownVersion = ch.version
            setScreen(build())
        }
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        val barTitle = text(ch.title, Ty.titleLargeEmph, s.onSurface, 1).apply { alpha = 0f }
        bar.addView(barTitle, lp(0, WRAP, 1f))
        if (ch.owned) bar.addView(iconButton(R.drawable.ic_edit, s.onSurfaceVariant, Txt.edit) { open(V2ChannelEditActivity::class.java, ch.id) })
        root.addView(bar)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        avatar = AvatarView(this, ch.title, 112, ch.photoPath)
        avatar.setOnClickListener { ch.photoPath?.let { p -> PhotoViewer(this, PhotoSource.file(p), avatar).show() } }
        col.addView(avatar)
        val nameRow = row().apply { gravity = Gravity.CENTER }
        nameRow.addView(text(ch.title, Ty.headlineSmallEmph, s.onSurface).apply { gravity = Gravity.CENTER })
        if (ch.verified) nameRow.addView(icon(R.drawable.ic_check, s.primary, 20).apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(4) })
        col.addView(nameRow, lp(WRAP, WRAP).apply { topMargin = dp(16) })
        subText = text("", Ty.bodySmall, s.onSurfaceVariant)
        col.addView(subText, lp(WRAP, WRAP).apply { topMargin = dp(4) })

        tiles = row()
        col.addView(tiles, lp(MATCH, WRAP).apply { topMargin = dp(20); bottomMargin = dp(8) })
        refresh(false)

        col.addView(sectionHeader(Txt.info, s), lp(MATCH, WRAP))
        val info = card(s)
        val rows = ArrayList<View>()
        if (ch.isPublic && ch.username.isNotEmpty()) {
            rows.add(infoRow(s, "@${ch.username}", Txt.username, R.drawable.ic_alternate_email, s.primary) { copyText("@${ch.username}") })
        } else if (ch.inviteLink.isNotEmpty()) {
            rows.add(infoRow(s, ch.inviteLink, Txt.inviteLink, R.drawable.ic_link, s.primary) { copyText(ch.inviteLink) })
        }
        rows.add(infoRow(s, if (ch.isPublic) Txt.publicChannel else Txt.privateChannel, Txt.channelType,
            if (ch.isPublic) R.drawable.ic_public else R.drawable.ic_lock, s.secondary, trailing = null))
        if (ch.about.isNotBlank()) rows.add(infoRow(s, ch.about, Txt.bio, R.drawable.ic_notes, s.tertiary) { copyText(ch.about) })
        val id = (-(1_000_000_000_000L + ch.id % 1_000_000_000L)).toString()
        rows.add(infoRow(s, id, "ID", R.drawable.ic_tag, s.primary) { copyText(id) })
        rows.forEachIndexed { i, v ->
            if (i > 0) info.addView(cardDivider(s))
            info.addView(v)
        }
        col.addView(info, lp(MATCH, WRAP))

        col.addView(View(this), lp(1, dp(16)))
        val danger = card(s)
        if (!ch.owned && ChannelPrefs.joined(this, ch)) {
            danger.addView(infoRow(s, Txt.leaveChannel, "", R.drawable.ic_exit, s.error, trailing = null, valueColor = s.error) { askLeave() })
            danger.addView(cardDivider(s))
        }
        danger.addView(infoRow(s, Txt.deleteChannelTitle.removeSuffix("?").removeSuffix("؟"), "", R.drawable.ic_delete, s.error,
            trailing = null, valueColor = s.error) { askDelete() })
        col.addView(danger, lp(MATCH, WRAP))

        scroll.addView(col)
        scroll.viewTreeObserver.addOnScrollChangedListener {
            val target = if (scroll.scrollY > dp(140)) 1f else 0f
            if (barTitle.tag != target) {
                barTitle.tag = target
                barTitle.animate().alpha(target).setDuration(180).start()
            }
        }
        root.addView(scroll, lp(MATCH, 0, 1f))
        return root
    }

    /** Tiles: Open · Join (or Mute) · Pin. */
    private fun refresh(animate: Boolean) {
        subText.text = Fmt2.subscribers(ChannelPrefs.subscribers(this, ch))
        tiles.removeAllViews()
        val joined = ChannelPrefs.joined(this, ch)
        val pinned = ChannelPrefs.pinned(this, ch)
        val list = ArrayList<View>()
        list.add(ActionTile(this, s, R.drawable.ic_chat, Txt.openChannel, false) { finish() })
        if (!joined) {
            list.add(ActionTile(this, s, R.drawable.ic_person_add, Txt.joinChannel, true) {
                ChannelPrefs.setJoined(this, ch, true)
                snack(Fmt2.format(Txt.joined, ch.title))
                setScreen(build())
            })
        } else {
            list.add(ActionTile(this, s, if (ch.muted) R.drawable.ic_notifications else R.drawable.ic_notifications_off,
                if (ch.muted) Txt.unmute else Txt.mute, false) {
                ChannelPrefs.setMuted(this, ch, !ch.muted)
                refresh(true)
            })
        }
        list.add(ActionTile(this, s, if (pinned) R.drawable.ic_unpin else R.drawable.ic_push_pin, if (pinned) Txt.unpin else Txt.pin, false) {
            ChannelPrefs.setPinned(this, ch, !pinned)
            snack(if (pinned) Txt.unpinned else Txt.pinned)
            refresh(true)
        })
        list.forEachIndexed { i, v ->
            tiles.addView(v, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = dp(8) })
            if (animate) {
                v.alpha = 0f
                v.scaleX = 0.94f
                v.scaleY = 0.94f
                v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setStartDelay(i * 30L).start()
            }
        }
    }

    private fun askLeave() {
        MgDialog.show(this, s, Txt.leaveChannel, Txt.leaveChannelBody, Txt.leaveChannel, Txt.cancel) {
            ChannelPrefs.setJoined(this, ch, false)
            snack(Fmt2.format(Txt.left, ch.title))
            setScreen(build())
        }
    }

    private fun askDelete() {
        val body = if (ch.owned) Txt.deleteChannelBody else Txt.deleteDemoBody
        MgDialog.show(this, s, Txt.deleteChannelTitle, body, Txt.delete, Txt.cancel) {
            Demo.delete(this, ch)
            finish()
        }
    }
}

class V2ChannelEditActivity : BaseActivity() {
    private var editing: Channel? = null
    private var photoPath: String? = null
    private var photoChanged = false
    private var isPublic = true
    private var inviteLink = ""
    private lateinit var save: FilledIconButton
    private lateinit var avatar: AvatarView
    private lateinit var photoButton: TextView
    private lateinit var removeButton: TextView
    private lateinit var nameField: MgTextField
    private lateinit var aboutField: MgTextField
    private lateinit var publicRadio: RadioView
    private lateinit var privateRadio: RadioView
    private lateinit var usernameBox: LinearLayout
    private lateinit var usernameField: MgTextField
    private lateinit var usernameHelp: TextView
    private lateinit var linkBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Demo.load(this)
        val id = intent.getLongExtra("id", 0L)
        editing = if (id != 0L) Demo.find(id)?.takeIf { it.owned } else null
        editing?.let {
            photoPath = it.photoPath
            isPublic = it.isPublic
            inviteLink = it.inviteLink
        }
        if (inviteLink.isEmpty()) inviteLink = newInviteLink()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setScreen(build())
        refreshType(animate = false)
        validate()
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(if (editing == null) Txt.newChannelTitle else Txt.editChannelTitle, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        save = FilledIconButton(this, s, R.drawable.ic_check, Txt.save) { saveChannel() }
        bar.addView(save)
        root.addView(bar)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(32))
        }
        val photoFrame = FrameLayout(this).apply {
            isClickable = true
            setOnClickListener { pickPhoto() }
        }
        avatar = AvatarView(this, editing?.title ?: "", 112, photoPath)
        photoFrame.addView(avatar, flp(dp(112), dp(112)))
        val badge = FrameLayout(this).apply {
            background = oval(s.primary)
            elevation = dpf(2f)
        }
        badge.addView(icon(R.drawable.ic_add_a_photo, s.onPrimary, 20), flp(dp(20), dp(20), Gravity.CENTER))
        photoFrame.addView(badge, flp(dp(36), dp(36), Gravity.BOTTOM or Gravity.END))
        col.addView(photoFrame, lp(dp(112), dp(112)))
        val photoActions = row().apply { gravity = Gravity.CENTER }
        photoButton = textButton(Txt.setPhoto, s) { pickPhoto() }
        removeButton = textButton(Txt.removePhoto, s) { setPhoto(null) }.apply { setTextColor(s.error) }
        photoActions.addView(photoButton)
        photoActions.addView(removeButton, lp(WRAP, WRAP).apply { marginStart = dp(4) })
        col.addView(photoActions, lp(WRAP, WRAP).apply { topMargin = dp(8) })
        refreshPhotoButtons()

        nameField = MgTextField(this, s, Txt.channelName)
        col.addView(nameField, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        aboutField = MgTextField(this, s, Txt.description, multiLine = true)
        aboutField.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        col.addView(aboutField, lp(MATCH, WRAP).apply { topMargin = dp(4) })
        editing?.let {
            nameField.setText(it.title)
            aboutField.setText(it.about)
        }
        nameField.onChange = { t ->
            avatar.setTitle(t)
            validate()
        }

        col.addView(sectionHeader(Txt.channelType, s), lp(MATCH, WRAP))
        val typeCard = card(s)
        publicRadio = RadioView(this, s)
        privateRadio = RadioView(this, s)
        typeCard.addView(typeRow(Txt.typePublic, Txt.typePublicBody, R.drawable.ic_public, publicRadio) { setType(true) })
        typeCard.addView(cardDivider(s))
        typeCard.addView(typeRow(Txt.typePrivate, Txt.typePrivateBody, R.drawable.ic_lock, privateRadio) { setType(false) })
        col.addView(typeCard, lp(MATCH, WRAP))

        usernameBox = column()
        usernameField = MgTextField(this, s, Txt.usernameHint)
        usernameField.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        usernameField.setImeDone()
        usernameField.input.layoutDirection = View.LAYOUT_DIRECTION_LTR
        usernameField.input.textDirection = View.TEXT_DIRECTION_LTR
        usernameBox.addView(usernameField, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        usernameHelp = text("", Ty.bodySmall, s.onSurfaceVariant)
        usernameBox.addView(usernameHelp, lp(MATCH, WRAP).apply {
            topMargin = dp(4)
            marginStart = dp(16)
            marginEnd = dp(16)
        })
        editing?.let { usernameField.setText(it.username) }
        usernameField.onChange = { validate() }
        col.addView(usernameBox, lp(MATCH, WRAP))

        linkBox = column()
        val linkCard = card(s)
        linkCard.addView(infoRow(s, inviteLink, Txt.inviteLink, R.drawable.ic_link, s.primary, onClick = { copyText(inviteLink) }))
        linkBox.addView(linkCard, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        linkBox.addView(text(Txt.privateLinkNote, Ty.bodySmall, s.onSurfaceVariant), lp(MATCH, WRAP).apply {
            topMargin = dp(8)
            marginStart = dp(16)
            marginEnd = dp(16)
        })
        col.addView(linkBox, lp(MATCH, WRAP))

        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        if (editing == null) nameField.focus()
        return root
    }

    private fun typeRow(title: String, body: String, iconRes: Int, radio: RadioView, onClick: () -> Unit): View {
        val r = row().apply {
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { onClick() }
        }
        r.addView(IconBox.make(this, s, iconRes, s.primary, IconBox.ROW, IconBox.ICON))
        val texts = column()
        texts.addView(text(title, Ty.bodyLarge, s.onSurface))
        texts.addView(text(body, Ty.bodySmall, s.onSurfaceVariant))
        r.addView(texts, lp(0, WRAP, 1f).apply { marginStart = dp(16); marginEnd = dp(16) })
        r.addView(radio)
        return r
    }

    private fun setType(pub: Boolean) {
        if (isPublic == pub) return
        isPublic = pub
        refreshType(animate = true)
        validate()
    }

    private fun refreshType(animate: Boolean) {
        publicRadio.setChecked(isPublic, animate)
        privateRadio.setChecked(!isPublic, animate)
        val show = if (isPublic) usernameBox else linkBox
        val hide = if (isPublic) linkBox else usernameBox
        hide.visibility = View.GONE
        show.visibility = View.VISIBLE
        if (animate) {
            show.alpha = 0f
            show.translationY = dpf(-8f)
            show.animate().translationY(0f).setDuration(220).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            show.fadeTo(1f, 180)
        }
    }

    private fun usernameProblem(name: String): String? = when {
        name.length < 5 -> Txt.usernameShort
        !name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' } -> Txt.usernameChars
        !(name[0] in 'a'..'z' || name[0] in 'A'..'Z') -> Txt.usernameStart
        name.length > 32 -> Txt.usernameChars
        Demo.usernameTaken(name, editing) -> Txt.usernameTaken
        else -> null
    }

    private fun validate(): Boolean {
        val nameOk = nameField.value.isNotBlank()
        var userOk = true
        if (isPublic) {
            val u = usernameField.value.trim()
            val problem = if (u.isEmpty()) null else usernameProblem(u)
            userOk = u.isNotEmpty() && problem == null
            usernameField.setError(u.isNotEmpty() && problem != null)
            when {
                u.isEmpty() -> {
                    usernameHelp.text = Txt.typePublicBody
                    usernameHelp.setTextColor(s.onSurfaceVariant)
                }
                problem != null -> {
                    usernameHelp.text = problem
                    usernameHelp.setTextColor(s.error)
                }
                else -> {
                    usernameHelp.text = String.format(Locale.US, Txt.usernameFree, u)
                    usernameHelp.setTextColor(s.primary)
                }
            }
        }
        val ok = nameOk && userOk
        save.setActive(ok)
        return ok
    }

    /** Photo sheet (single) → crop tool in circle mode → the cropped picture. */
    private fun pickPhoto() {
        hideKeyboard()
        PhotoSheet(this, single = true, circle = true, onPicked = { setPhoto(it) }).show()
    }

    private fun setPhoto(path: String?) {
        if (photoChanged && photoPath != path) Images.delete(photoPath)
        photoPath = path
        photoChanged = true
        avatar.setPhoto(path)
        avatar.scaleX = 0.9f
        avatar.scaleY = 0.9f
        avatar.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(2f)).start()
        refreshPhotoButtons()
    }

    private fun refreshPhotoButtons() {
        val has = !photoPath.isNullOrEmpty()
        photoButton.text = if (has) Txt.changePhoto else Txt.setPhoto
        removeButton.visibility = if (has) View.VISIBLE else View.GONE
    }

    private fun saveChannel() {
        if (!validate()) return
        val title = nameField.value.trim()
        val about = aboutField.value.trim()
        val username = if (isPublic) usernameField.value.trim() else ""
        val ch = editing
        if (ch == null) {
            val created = Channel(
                id = System.currentTimeMillis(), title = title, username = username, about = about,
                subscribers = 1, posts = mutableListOf(), photoPath = photoPath, isPublic = isPublic,
                inviteLink = inviteLink, owned = true,
            )
            Demo.add(this, created)
            open(V2ChannelActivity::class.java, created.id)
        } else {
            if (ch.photoPath != photoPath) Images.delete(ch.photoPath)
            ch.title = title
            ch.about = about
            ch.username = username
            ch.isPublic = isPublic
            ch.inviteLink = inviteLink
            ch.photoPath = photoPath
            ch.version++
            Demo.save(this)
        }
        finish()
    }

    private fun newInviteLink(): String {
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val r = SecureRandom()
        return PublicLink.invite((1..16).map { chars[r.nextInt(chars.length)] }.joinToString(""))
    }
}
