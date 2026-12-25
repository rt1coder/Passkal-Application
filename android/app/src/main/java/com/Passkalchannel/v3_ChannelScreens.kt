// Channel info v3 (no ID row, subscriber number rolls on Join / Leave, swipe-away snackbar) and
// New / Edit channel v3: step 1 photo + name + description → arrow → step 2 Public (username) or
// Private (invite link, with "Revoke link": the old link stops working, a new random one is made).
package com.Passkalchannel

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.security.SecureRandom
import java.util.Locale
import kotlin.math.sin

class V3ChannelInfoActivity : V3Activity() {
    private lateinit var ch: Channel
    private var shownVersion = 0
    private lateinit var tiles: LinearLayout
    private lateinit var subLine: SubscribersLine
    private lateinit var overSub: SubscribersLine
    private lateinit var dangerBox: FrameLayout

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
        if (ch.removed.isNotEmpty()) {
            // A deleted channel has no page any more.
            finish()
            return
        }
        shownVersion = ch.version
        Secure6.set(this, ch.protect)
        setScreen(build())
    }

    override fun onResume() {
        super.onResume()
        if (!::ch.isInitialized) return
        if (Demo.find(ch.id) == null || ch.removed.isNotEmpty()) {
            finish()
            return
        }
        Secure6.set(this, ch.protect)
        if (ch.version != shownVersion) {
            shownVersion = ch.version
            setScreen(build())
        } else {
            refresh(false)
        }
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        val barTitle = text(ch.title, Ty.titleLargeEmph, s.onSurface, 1).apply { alpha = 0f }
        bar.addView(barTitle, lp(0, WRAP, 1f))
        if (ch.can("info")) bar.addView(iconButton(R.drawable.ic_edit, s.onSurfaceVariant, Txt.edit) { open(V3ChannelEditActivity::class.java, ch.id) })
        // v35: "⋮": a shortcut on the phone's home screen; auto-delete for the owner.
        lateinit var dots: View
        dots = iconButton(R.drawable.ic_more_vert, s.onSurfaceVariant, Txt.more) {
            val items = ArrayList<SheetAction>()
            items.add(SheetAction(Tx35.shortcutMake, R.drawable.ic_add) { ChShortcut.create(this, ch) })
            if (ch.owned && ch.cloud && Backend.REMOTE && !ch.official) items.add(SheetAction(Tx35.autodelTitle + " · " + AutoDel.label(ChExtra.get(this, ch.id).optLong("autodel", 0L)), R.drawable.ic_clock) {
                AutoDelSheet(this, ch) { }.show()
            })
            TopMenu.show(this, s, dots, items)
        }
        bar.addView(dots)
        root.addView(bar)

        val scroll = PullScroll(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        // Pull the page down: the picture opens into a full-width square (like Telegram); with several
        // pictures, tap the sides to go through them. "⋮": make main / delete (owner), report, save.
        lateinit var avatar: PullHeader
        avatar = PullHeader(this, ch.title, ch.photoPath, 112, onTap = { if (ch.photoPath != null) Pics.viewer(this, avatar) }) { anchor ->
            val items = ArrayList<SheetAction>()
            if (!ch.owned && !ch.official) items.add(SheetAction(Tx6.report, R.drawable.ic_flag) { if (!ch.isPublic && ch.cloud && !ch.official) PrivateReportSheet(this, ch).show() else ReportSheet(this, ch).show() })
            items.add(SheetAction(Txt.saveToGallery, R.drawable.ic_download) {
                val p = avatar.currentPath ?: return@SheetAction
                if (!ch.isPublic && !ch.owned) return@SheetAction errorNote(Tx6.videoSavePrivate)
                Gallery.save(this, PhotoSource.file(p)) { ok -> if (ok) note(Txt.photoSaved) else errorNote(Txt.saveFailed) }
            })
            val change: ((String, String) -> Unit)? = if (ch.can("info") && ch.cloud && !ch.official) { op, key ->
                Pics.channel(this, ch, op, key) { err -> if (!isFinishing) { if (err != null) errorNote(Cloud.message(err)) else setScreen(build()) } }
            } else null
            Pics.menu(this, s, anchor, avatar, change, items)
        }
        if (Pics.of(ch).size > 1 && !ch.official) Pics.files(this, Pics.of(ch)) { k, f -> if (!isFinishing) avatar.setPages(k, f) }
        scroll.header = avatar
        // v35: the channel's colour (Appearance) behind its picture, like Telegram's profile colours.
        val cIdx = ChExtra.color(this, ch.id)
        ChColors.of(cIdx)?.let { c ->
            val r = dpf(28f)
            avatar.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, if (c.size == 1) intArrayOf(c[0], blend8(c[0], Color.BLACK, 0.25f)) else c).apply {
                cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
            }
        }
        col.addView(avatar, lp(MATCH, WRAP).apply { marginStart = -dp(16); marginEnd = -dp(16) })
        val nameRow = NameRow(this).apply { gravity = Gravity.CENTER }
        nameRow.addView(text(ch.title, Ty.headlineSmallEmph, s.onSurface, 4).apply { gravity = Gravity.CENTER; ellipsize = null })
        if (ch.official) {
            val badge = OfficialBadge(this)
            nameRow.addView(badge, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(6) })
            badge.post { badge.play() }
        } else if (ch.verified) {
            val badge = OfficialBadge(this)
            nameRow.addView(badge, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(6) })
            badge.post { badge.play() }
        }
        // v35: the channel's own moving emoji (the owner chooses it here or in the chat).
        EmojiStatus.into(this, ch, EmojiStatus.host(this, nameRow), 26)
        col.addView(nameRow, lp(MATCH, WRAP).apply { topMargin = dp(16) })
        // v57: pulled open, the name sits on the picture in white (with a white badge), like Telegram.
        val over = column().apply { alpha = 0f; visibility = View.GONE }
        val overRow = NameRow(this)
        overRow.addView(text(ch.title, Ty.headlineSmallEmph, Color.WHITE, 3).apply { ellipsize = null })
        if (ch.official || ch.verified) {
            val wb = OfficialBadge(this)
            wb.tint(Color.WHITE, Color.BLACK)
            overRow.addView(wb, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(6) })
        }
        over.addView(overRow)
        overSub = SubscribersLine(this, Ty.bodyMedium, 0xE6FFFFFF.toInt())
        if (!ch.official) over.addView(overSub, lp(WRAP, WRAP).apply { topMargin = dp(2) })
        avatar.addView(over, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(20), 0, dp(20), dp(18)) })
        avatar.onProgress = { p ->
            val t = ((p - 0.15f) / 0.6f).coerceIn(0f, 1f)
            over.visibility = if (t > 0f) View.VISIBLE else View.GONE
            over.alpha = t
            over.translationY = (1f - t) * dpf(20f)
            nameRow.alpha = 1f - t
            nameRow.translationY = -t * dpf(12f)
        }
        // Verified: "Verified by Passkal" with (!) — what it means (and doesn't).
        subLine = SubscribersLine(this, Ty.bodyMedium, s.onSurfaceVariant)
        if (ch.official) {
            // The Passkal channel: its name, picture and description only (no subscriber or admin numbers).
            col.addView(text(Tx6.officialChannel, Ty.bodyMedium, s.accent), lp(WRAP, WRAP).apply { topMargin = dp(4) })
        } else {
            col.addView(subLine, lp(WRAP, WRAP).apply { topMargin = dp(4) })
            // v36: the ID under the channel's name is its owner's own profile ID (the same number as on their
            // profile), shown the same way (tap the icon to copy). Asked once from the server for older channels.
            if (ch.cloud) {
                val idBox = FrameLayout(this)
                col.addView(idBox, lp(WRAP, WRAP).apply { topMargin = dp(2) })
                val show = { pid: String ->
                    idBox.removeAllViews()
                    if (pid.isNotEmpty()) idBox.addView(IdLine.make(this, s, pid, pid) { copyNote(it, "✓ " + Tx6.pidCopied) })
                }
                val known = ChExtra.opid(this, ch.id)
                show(known)
                if (known.isEmpty() && Backend.REMOTE) Api.call(this, "POST", "/v1/channels/owner_id", org.json.JSONObject().put("id", ch.id)) { r ->
                    val pid = r.data?.optString("pid").orEmpty()
                    if (r.ok && pid.isNotEmpty() && !isFinishing) {
                        ChExtra.put(this, ch.id, "opid", pid)
                        show(pid)
                    }
                }
            }
        }

        tiles = row()
        col.addView(tiles, lp(MATCH, WRAP).apply { topMargin = dp(20); bottomMargin = dp(8) })
        // v35: boosts (what they are, how many; no names or pictures).
        BoostCard.make(this, s, ch)?.let { col.addView(it, lp(WRAP, WRAP).apply { topMargin = dp(4); bottomMargin = dp(8) }) }

        val info = card(s)
        val rows = ArrayList<View>()
        if (ch.official) {
            // v36: the Passkal channel shows only its @username (ThePasskal) above the description.
            if (ch.username.isNotEmpty()) rows.add(infoRow(s, "@${ch.username}", Txt.username, R.drawable.ic_alternate_email, s.primary) { copyNote("@${ch.username}") })
        } else if (ch.isPublic && ch.username.isNotEmpty()) {
            rows.add(infoRow(s, "@${ch.username}", Txt.username, R.drawable.ic_alternate_email, s.primary) { copyNote("@${ch.username}") })
            rows.add(linkRow(PublicLink.web(ch), Tx3.publicLink))
        } else if (ch.inviteLink.isNotEmpty()) {
            rows.add(linkRow(PublicLink.web(ch), Txt.inviteLink))
        }
        if (!ch.official) rows.add(infoRow(s, if (ch.isPublic) Txt.publicChannel else Txt.privateChannel, Txt.channelType,
            if (ch.isPublic) R.drawable.ic_public else R.drawable.ic_lock, s.secondary, trailing = null))
        if (!ch.official && !ch.isPublic && ch.owned) rows.add(infoRow(s, Tx61.idleSettings, Tx61.idleSettingsLabel, R.drawable.ic_lock, s.tertiary, trailing = null))
        if (!ch.official && !ch.isPublic && ch.idleLeft > 0) rows.add(infoRow(s, String.format(java.util.Locale.US, Tx61.idleNear, ch.idleLeft), Tx61.idleSettingsLabel, R.drawable.ic_lock, s.error, trailing = null))
        if (ch.about.isNotBlank()) rows.add(infoRow(s, ch.about, Txt.bio, R.drawable.ic_notes, s.tertiary, links = true) { copyNote(ch.about) })
        rows.forEachIndexed { i, v ->
            if (i > 0) info.addView(cardDivider(s))
            info.addView(v)
        }
        if (rows.isNotEmpty()) {
            col.addView(sectionHeader(Txt.info, s), lp(MATCH, WRAP))
            col.addView(info, lp(MATCH, WRAP))
        }

        // v35: Media (photos + videos) | Files | Links | Hashtags; each opens its section (everything, older pages too).
        col.addView(sectionHeader(Tx3.sharedMedia, s), lp(MATCH, WRAP))
        val mediaCard = card(s)
        listOf(
            Triple(Icons35.IMAGE, Tx3.media, s.primary),
            Triple(Icons35.FILE, Tx3.files, s.tertiary),
            Triple(Icons35.LINK, Tx35.sharedLinks, s.secondary),
            Triple(Icons35.HASH, Tx35.sharedTags, s.primary),
        ).forEachIndexed { i, (ic, label, tint) ->
            if (i > 0) mediaCard.addView(cardDivider(s))
            val r = row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener { if (Once.ok("shared_$i")) openShared(i) }
            }
            r.addView(IconBox.svg(this, s, ic, tint, 36, 20))
            r.addView(text(label, Ty.bodyLarge, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = dp(14) })
            r.addView(icon(R.drawable.ic_chevron_right, s.onSurfaceVariant, 18).apply { if (rtl3) scaleX = -1f })
            mediaCard.addView(r, lp(MATCH, WRAP))
        }
        col.addView(mediaCard, lp(MATCH, WRAP))

        // An admin: only the tools the owner gave them (never the admins list or anyone's rights).
        if (!ch.owned && ch.perms.isNotEmpty() && ch.cloud && Backend.REMOTE && (ch.can("ban") || (ch.can("invite") && !ch.isPublic))) {
            col.addView(sectionHeader(Tx6.admYouAre, s), lp(MATCH, WRAP))
            val tools = card(s)
            if (ch.can("invite") && !ch.isPublic) {
                tools.addView(infoRow(s, Tx6.linksRow, Tx6.linksRowSub, R.drawable.ic_link, s.tertiary, trailing = R.drawable.ic_chevron_right) { LinksSheet(this, ch).show() })
                tools.addView(cardDivider(s))
                tools.addView(infoRow(s, Tx6.reqRow, Tx6.approveRow, R.drawable.ic_person, s.primary, trailing = R.drawable.ic_chevron_right) { RequestsSheet(this, ch) { }.show() })
            }
            if (ch.can("ban")) {
                if (tools.childCount > 0) tools.addView(cardDivider(s))
                tools.addView(infoRow(s, Tx6.membersRow, Tx6.membersRowSub, R.drawable.ic_person, s.primary,
                    trailing = R.drawable.ic_chevron_right) { MembersSheet(this, ch, 0) { refresh(true) }.show() })
                tools.addView(cardDivider(s))
                tools.addView(infoRow(s, Tx6.bannedRow, Tx6.bannedRowSub, R.drawable.ic_block, s.error,
                    trailing = R.drawable.ic_chevron_right) { MembersSheet(this, ch, 1) { refresh(true) }.show() })
                tools.addView(cardDivider(s))
                tools.addView(infoRow(s, Tx48.restrictedRow, Tx48.restrictedRowSub, R.drawable.ic_block, s.onSurfaceVariant,
                    trailing = R.drawable.ic_chevron_right) { MembersSheet(this, ch, 2) { refresh(true) }.show() })
            }
            col.addView(tools, lp(MATCH, WRAP))
        }

        // v35: the members list opens ready (its first page is fetched now, in the background).
        if (ch.cloud && Backend.REMOTE && !ch.official && ch.can("ban")) MembersCache.prefetch(this, ch.id)
        // Your channel: who joined (and when), and who you removed.
        if (ch.owned && ch.cloud && !ch.official && Backend.REMOTE) {
            col.addView(sectionHeader(Tx6.membersRow, s), lp(MATCH, WRAP))
            val people = card(s)
            people.addView(infoRow(s, Tx6.membersRow, Tx6.membersRowSub, R.drawable.ic_person, s.primary,
                trailing = R.drawable.ic_chevron_right) { MembersSheet(this, ch, 0) { refresh(true) }.show() })
            people.addView(cardDivider(s))
            people.addView(infoRow(s, Tx6.bannedRow, Tx6.bannedRowSub, R.drawable.ic_block, s.error,
                trailing = R.drawable.ic_chevron_right) { MembersSheet(this, ch, 1) { refresh(true) }.show() })
            people.addView(cardDivider(s))
            people.addView(infoRow(s, Tx48.restrictedRow, Tx48.restrictedRowSub, R.drawable.ic_block, s.onSurfaceVariant,
                trailing = R.drawable.ic_chevron_right) { MembersSheet(this, ch, 2) { refresh(true) }.show() })
            col.addView(people, lp(MATCH, WRAP))
        }

        // Your channel: which reactions readers may use.
        if (ch.can("info") && ch.cloud) {
            col.addView(sectionHeader(Tx6.rxTitle, s), lp(MATCH, WRAP))
            val rxCard = card(s)
            rxCard.addView(infoRow(s, Rx12.summary(ch), Tx6.rxRowSub, R.drawable.ic_add_reaction, s.tertiary,
                trailing = R.drawable.ic_chevron_right) { RxSettingsSheet(this, ch) { recreate() }.show() })
            col.addView(rxCard, lp(MATCH, WRAP))
        }

        dangerBox = FrameLayout(this)
        col.addView(dangerBox, lp(MATCH, WRAP).apply { topMargin = dp(16) })
        // v36: verification, Telegram style: one small dimmed line at the very bottom (no card, no space taken).
        if (ch.owned && ch.cloud && !ch.verified && !ch.official) {
            col.addView(text(Tx35.verifyFooter, Ty.bodySmall, alpha(s.onSurfaceVariant, 0.75f)).apply {
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(14), dp(24), dp(22))
                isClickable = true
                background = rippleRect(s.onSurface)
                setOnClickListener { VerifyInfo.sheet(this@V3ChannelInfoActivity) }
            }, lp(MATCH, WRAP))
        }
        refresh(false)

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

    /** The channel's link (tap = copy) with a QR button that spins in. */
    private fun linkRow(link: String, label: String): View {
        // v45: shown without "https://" (shorter, easier to read); the copy is still the whole link.
        val row = infoRow(s, link.removePrefix("https://"), label, R.drawable.ic_link, s.primary, trailing = null) { copyNote(link, Tx3.linkCopied) }
        if (!ch.cloud || !Backend.REMOTE) return row
        val qr = FrameLayout(this).apply {
            background = rippleRound(s.onSurface, dpf(20f), alpha(s.primary, 0.12f))
            isClickable = true
            contentDescription = Tx6.qrTitle
            setOnClickListener { QrSheet(this@V3ChannelInfoActivity, ch).show() }
            addView(QrGlyph(this@V3ChannelInfoActivity, s.primary), flp(dp(22), dp(22), Gravity.CENTER))
        }
        row.addView(qr, lp(dp(40), dp(40)))
        // Comes in turning, once.
        qr.rotation = -180f
        qr.scaleX = 0f
        qr.scaleY = 0f
        qr.animate().rotation(0f).scaleX(1f).scaleY(1f).setStartDelay(250).setDuration(560).setInterpolator(OvershootInterpolator(1.8f)).start()
        return row
    }

    /** Tiles (Open · Join or Mute · Pin), the rolling subscriber count and the red card. */
    private fun refresh(animate: Boolean) {
        if (!ch.official) { subLine.set(ChannelPrefs.subscribers(this, ch), animate); overSub.set(ChannelPrefs.subscribers(this, ch), false) }
        tiles.removeAllViews()
        val joined = ChannelPrefs.joined(this, ch)
        val list = ArrayList<View>()
        if (!joined) {
            list.add(ActionTile(this, s, R.drawable.ic_person_add, Txt.joinChannel, true) {
                ChannelPrefs.setJoined(this, ch, true)
                note(Fmt2.format(Txt.joined, ch.title))
                refresh(true)
            })
        } else {
            list.add(ActionTile(this, s, if (ch.muted) R.drawable.ic_notifications else R.drawable.ic_notifications_off,
                if (ch.muted) Txt.unmute else Txt.mute, false) {
                ChannelPrefs.setMuted(this, ch, !ch.muted)
                refresh(true)
            })
        }
        // v35: the channel's story: "+ Story" here, on its page (the staff who may post).
        if (ch.cloud && Backend.REMOTE && ch.can("post") && !ch.official) list.add(SvgTile(this, s, Icons35.PLUS, Tx35.storyTile, false) { StoryFlow.add(this, ch) })
        // v35: no pin here; Leave (members) and Share.
        if (joined && !ch.owned && !ch.official) list.add(SvgTile(this, s, Icons35.LEAVE, Txt.leaveChannel, false, danger = true) { askLeave() })
        val link = PublicLink.web(ch)
        if (!ch.official && link.isNotEmpty() && (ch.isPublic || ch.can("invite"))) list.add(SvgTile(this, s, Icons35.SHARE, Tx35.shareChannel, false) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ch.title + "\n" + link)
            LockGate.expectExternal()
            startActivity(Intent.createChooser(send, Tx35.shareChannel))
        })
        if (ch.verified && !ch.official) list.add(SvgTile(this, s, VerifyInfo.INFO, Tx61.verifiedTile, false) { VerifyInfo.sheet(this) })
        list.forEachIndexed { i, v ->
            tiles.addView(v, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = dp(8) })
            if (animate) {
                v.alpha = 0f
                v.scaleX = 0.94f
                v.scaleY = 0.94f
                v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setStartDelay(i * 30L).start()
            }
        }

        // v35: leaving is a tile above; deleting your channel lives in its settings only.
        dangerBox.removeAllViews()
    }

    private fun openShared(tab: Int) {
        startActivity(Intent(this, V35SharedActivity::class.java).putExtra("id", ch.id).putExtra("tab", tab))
    }

    private fun askLeave() {
        MgDialog.show(this, s, Txt.leaveChannel, Txt.leaveChannelBody, Txt.leaveChannel, Txt.cancel) {
            ChannelPrefs.setJoined(this, ch, false)
            Cloud.forget(this, ch)
            // Straight back to the chat list (the channel screen under this one closes too).
            LeaveFlow.closeToHome(this, Fmt2.format(Txt.left, ch.title))
        }
    }

}

class V3ChannelEditActivity : V3Activity() {
    private var editing: Channel? = null
    private var photoPath: String? = null
    private var photoChanged = false
    private var isPublic = true
    private var typeChosen = false
    private var inviteLink = ""
    private var step = 0
    private var saved = false
    /** v47: a new channel's categories (1 to 3), chosen on their own screen before it's made. */
    private var pickedInterests: List<String> = emptyList()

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
    private lateinit var linkValue: TextView

    // New channel (two steps).
    private val pages = ArrayList<View>()
    private lateinit var dotsRow: LinearLayout
    private lateinit var stepTitle: TextView
    private lateinit var stepSub: TextView
    private lateinit var fab: FrameLayout
    private lateinit var fabIcon: ImageView
    private lateinit var scroll: ScrollView

    // Edit channel.
    private var save: FilledIconButton? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Demo.load(this)
        val id = intent.getLongExtra("id", 0L)
        editing = if (id != 0L) Demo.find(id)?.takeIf { it.can("info") } else null
        editing?.let {
            photoPath = it.photoPath
            isPublic = it.isPublic
            inviteLink = PublicLink.fix(it.inviteLink)
        }
        if (inviteLink.isEmpty()) inviteLink = newInviteLink()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (editing == null) {
            setScreen(buildWizard())
            showStep(0, false)
        } else {
            setScreen(buildEdit())
        }
        refreshType(false)
        validate()
    }

    override fun onDestroy() {
        super.onDestroy()
        // A picture picked here but never saved is not needed.
        if (!saved && photoChanged && photoPath != editing?.photoPath) Images.delete(photoPath)
    }

    /* ---------- shared parts ---------- */

    private fun photoPart(): View {
        val col = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val frame = FrameLayout(this).apply {
            isClickable = true
            setOnClickListener { pickPhoto() }
        }
        avatar = AvatarView(this, editing?.title ?: "", 112, photoPath)
        frame.addView(avatar, flp(dp(112), dp(112)))
        val badge = FrameLayout(this).apply {
            background = oval(s.primary)
            elevation = dpf(2f)
        }
        badge.addView(icon(R.drawable.ic_add_a_photo, s.onPrimary, 20), flp(dp(20), dp(20), Gravity.CENTER))
        frame.addView(badge, flp(dp(36), dp(36), Gravity.BOTTOM or Gravity.END))
        col.addView(frame, lp(dp(112), dp(112)))
        val actions = row().apply { gravity = Gravity.CENTER }
        photoButton = textButton(Txt.setPhoto, s) { pickPhoto() }
        removeButton = textButton(Txt.removePhoto, s) { setPhoto(null) }.apply { setTextColor(s.error) }
        actions.addView(photoButton)
        actions.addView(removeButton, lp(WRAP, WRAP).apply { marginStart = dp(4) })
        col.addView(actions, lp(WRAP, WRAP).apply { topMargin = dp(8) })
        refreshPhotoButtons()
        return col
    }

    private fun namePart(): View {
        val col = column()
        nameField = MgTextField(this, s, Txt.channelName)
        nameField.input.filters = arrayOf(InvisibleFilter(), InputFilter.LengthFilter(Limits.CHANNEL_NAME))
        nameField.input.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        col.addView(nameField, lp(MATCH, WRAP))
        val nameCount = counter()
        col.addView(nameCount, lp(MATCH, WRAP).apply { marginStart = dp(16); marginEnd = dp(16); topMargin = dp(2) })
        aboutField = MgTextField(this, s, Txt.description, multiLine = true)
        aboutField.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        aboutField.input.filters = arrayOf(InvisibleFilter(), InputFilter.LengthFilter(Limits.BIO))
        aboutField.input.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        col.addView(aboutField, lp(MATCH, WRAP).apply { topMargin = dp(4) })
        val aboutCount = counter()
        col.addView(aboutCount, lp(MATCH, WRAP).apply { marginStart = dp(16); marginEnd = dp(16); topMargin = dp(2) })
        editing?.let {
            nameField.setText(it.title.take(Limits.CHANNEL_NAME))
            aboutField.setText(it.about.take(Limits.BIO))
        }
        setCount(nameCount, nameField.value.length, Limits.CHANNEL_NAME)
        setCount(aboutCount, aboutField.value.length, Limits.BIO)
        nameField.onChange = { t ->
            avatar.setTitle(t)
            setCount(nameCount, t.length, Limits.CHANNEL_NAME)
            validate()
        }
        aboutField.onChange = { t -> setCount(aboutCount, t.length, Limits.BIO) }
        return col
    }

    private fun typePart(): View {
        val col = column()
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
        usernameField.input.filters = arrayOf(InvisibleFilter(), InputFilter.LengthFilter(Limits.CHANNEL_USERNAME))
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
        editing?.let { usernameField.setText(it.username.take(Limits.CHANNEL_USERNAME)) }
        usernameField.onChange = { validate() }
        col.addView(usernameBox, lp(MATCH, WRAP))

        linkBox = column()
        val linkCard = card(s)
        val linkRow = infoRow(s, PublicLink.webOf(inviteLink), Txt.inviteLink, R.drawable.ic_link, s.primary, onClick = { copyNote(PublicLink.webOf(inviteLink), Tx3.linkCopied) })
        linkValue = findFirstText(linkRow)
        linkValue.layoutDirection = View.LAYOUT_DIRECTION_LTR
        linkValue.textDirection = View.TEXT_DIRECTION_LTR
        linkCard.addView(linkRow)
        linkCard.addView(cardDivider(s))
        linkCard.addView(infoRow(s, Tx3.revokeLink, "", R.drawable.ic_refresh, s.error, trailing = null, valueColor = s.error) { askRevoke() })
        linkBox.addView(linkCard, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        // A private channel that already exists on the server: temporary links, approve-before-join, requests.
        editing?.takeIf { it.cloud && Backend.REMOTE && !it.official }?.let { ch ->
            val more = card(s)
            more.addView(infoRow(s, Tx6.linksRow, Tx6.linksRowSub, R.drawable.ic_link, s.tertiary, trailing = R.drawable.ic_chevron_right) {
                if (!ch.isPublic) LinksSheet(this, ch).show() else errorNote(Tx6.linkPrivateOnly)
            })
            more.addView(cardDivider(s))
            more.addView(infoRow(s, Tx6.reqRow, Tx6.approveRow, R.drawable.ic_person, s.primary, trailing = R.drawable.ic_chevron_right) {
                if (!ch.isPublic) RequestsSheet(this, ch) { }.show() else errorNote(Tx6.linkPrivateOnly)
            })
            linkBox.addView(more, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        }
        linkBox.addView(text(Txt.privateLinkNote, Ty.bodySmall, s.onSurfaceVariant), lp(MATCH, WRAP).apply {
            topMargin = dp(8)
            marginStart = dp(16)
            marginEnd = dp(16)
        })
        col.addView(linkBox, lp(MATCH, WRAP))
        return col
    }

    private fun counter(): TextView = text("", Ty.labelSmall, s.onSurfaceVariant, 1).apply {
        textDirection = View.TEXT_DIRECTION_LTR
        textAlignment = View.TEXT_ALIGNMENT_VIEW_END
    }

    private fun setCount(v: TextView, n: Int, maxN: Int) {
        v.text = "$n/$maxN"
        v.setTextColor(if (n >= maxN) s.error else s.onSurfaceVariant)
    }

    /** The value TextView of an infoRow (first TextView inside it). */
    private fun findFirstText(v: View): TextView {
        if (v is TextView) return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val c = v.getChildAt(i)
                if (c is TextView) return c
                if (c is ViewGroup) {
                    val t = try {
                        findFirstText(c)
                    } catch (e: Throwable) { Watch.caught(e, "v3_ChannelScreens.kt:405");
                        null
                    }
                    if (t != null) return t
                }
            }
        }
        throw IllegalStateException("no text")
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

    /* ---------- new channel: two steps ---------- */

    private fun buildWizard(): View {
        val frame = FrameLayout(this).apply { setBackgroundColor(s.surface) }
        val root = column()
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { goBack() })
        bar.addView(text(Txt.newChannelTitle, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        root.addView(bar)

        scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }
        val col = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(4), dp(16), dp(104))
        }
        dotsRow = row()
        for (i in 0 until 2) {
            dotsRow.addView(View(this), lp(dp(8), dp(8)).apply { if (i > 0) marginStart = dp(6) })
        }
        col.addView(dotsRow, lp(WRAP, WRAP))
        stepTitle = text("", Ty.headlineSmall, s.onSurface).apply { gravity = Gravity.CENTER }
        stepSub = text("", Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }
        col.addView(stepTitle, lp(MATCH, WRAP).apply { topMargin = dp(20) })
        col.addView(stepSub, lp(MATCH, WRAP).apply { topMargin = dp(6); bottomMargin = dp(16); marginStart = dp(8); marginEnd = dp(8) })

        val host = FrameLayout(this)
        val page1 = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        page1.addView(photoPart())
        page1.addView(namePart(), lp(MATCH, WRAP).apply { topMargin = dp(12) })
        val page2 = column()
        page2.addView(typePart(), lp(MATCH, WRAP))
        pages.add(page1)
        pages.add(page2)
        host.addView(page1, flp(MATCH, WRAP))
        host.addView(page2, flp(MATCH, WRAP))
        col.addView(host, lp(MATCH, WRAP))
        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        frame.addView(root, flp(MATCH, MATCH))

        // Material 3 FAB on the bottom end: arrow → (step 2) check.
        fab = FrameLayout(this).apply {
            background = rippleRound(s.onPrimaryContainer, dpf(16f), s.primaryContainer)
            elevation = dpf(6f)
            isClickable = true
            contentDescription = Tx3.next
            setOnClickListener { onFab() }
        }
        fabIcon = icon(R.drawable.ic_arrow_forward, s.onPrimaryContainer, 24)
        fab.addView(fabIcon, flp(dp(24), dp(24), Gravity.CENTER))
        frame.addView(fab, flp(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply { setMargins(dp(16), dp(16), dp(16), dp(24)) })
        return frame
    }

    private fun showStep(target: Int, animate: Boolean) {
        val forward = target > step
        step = target
        stepTitle.text = if (step == 0) Txt.newChannelTitle else Txt.channelType
        stepSub.text = if (step == 0) Tx3.newChannelStep1 else Tx3.newChannelStep2
        for (i in 0 until dotsRow.childCount) {
            val dot = dotsRow.getChildAt(i)
            val active = i == step
            dot.background = rounded(if (active) s.primary else s.outlineVariant, dpf(4f))
            val p = dot.layoutParams
            val to = dp(if (active) 24 else 8)
            if (!animate || p.width == to) {
                p.width = to
                dot.layoutParams = p
            } else {
                ValueAnimator.ofInt(p.width, to).apply {
                    duration = 260
                    addUpdateListener {
                        p.width = it.animatedValue as Int
                        dot.layoutParams = p
                    }
                    start()
                }
            }
        }
        val show = pages[step]
        pages.forEach { it.visibility = if (it === show) View.VISIBLE else View.GONE }
        if (animate) {
            val dir = if (forward) 1 else -1
            val sign = if (rtl3) -1 else 1
            show.alpha = 0f
            show.translationX = resources.displayMetrics.widthPixels / 6f * dir * sign
            show.animate().alpha(1f).translationX(0f).setDuration(320).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            listOf<View>(stepTitle, stepSub).forEach {
                it.alpha = 0f
                it.animate().alpha(1f).setDuration(220).start()
            }
            // Arrow turns into a check on the last step (and back).
            fabIcon.animate().rotation(if (step == 1) -90f else 90f).alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(120).withEndAction {
                fabIcon.setImageResource(if (step == 1) R.drawable.ic_check else R.drawable.ic_arrow_forward)
                fabIcon.rotation = if (step == 1) 90f else -90f
                fabIcon.animate().rotation(0f).alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            }.start()
            scroll.smoothScrollTo(0, 0)
        }
        fab.contentDescription = if (step == 1) Tx3.createChannel else Tx3.next
        hideKeyboard()
        if (step == 0 && !animate) nameField.focus()
        validate()
    }

    private fun onFab() {
        if (step == 0) {
            if (nameField.value.isBlank()) {
                shake(nameField)
                nameField.setError(true)
                note(Tx3.channelNameRequired)
                return
            }
            showStep(1, true)
        } else {
            if (!validate()) {
                val u = usernameField.value.trim()
                if (isPublic && u.isNotEmpty() && userAsk.state(u) == UsernameAsk.State.FAILED) userAsk.request(u, editing, retry = true)
                shake(usernameField)
                errorNote(if (usernameField.value.isBlank()) Tx3.usernameNeeded else usernameHelp.text.toString())
                return
            }
            saveChannel()
        }
    }

    private fun goBack() {
        if (editing == null && step == 1) showStep(0, true) else finish()
    }

    private fun shake(v: View) {
        val d = dpf(6f)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300
            addUpdateListener {
                val t = it.animatedValue as Float
                v.translationX = (sin(t * Math.PI * 4) * d * (1f - t)).toFloat()
            }
            start()
        }
    }

    /* ---------- edit channel: one page ---------- */

    private fun buildEdit(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(Txt.editChannelTitle, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        val b = FilledIconButton(this, s, R.drawable.ic_check, Txt.save) { saveChannel() }
        save = b
        bar.addView(b)
        root.addView(bar)
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(32))
        }
        col.addView(photoPart())
        col.addView(namePart(), lp(MATCH, WRAP).apply { topMargin = dp(12) })
        // An admin changes the name, description and pictures; the type and the link stay the owner's.
        col.addView(typePart().apply { if (editing?.owned != true) visibility = View.GONE }, lp(MATCH, WRAP))
        editing?.takeIf { it.owned && it.cloud && Backend.REMOTE && !it.official }?.let { ch ->
            // v35: the admins page opens ready (its list is fetched now, in the background).
            AdmCache.prefetch(this, ch.id)
            // Discussions: the channel opens as it is, tick the posts that take comments.
            col.addView(sectionHeader(Tx6.discussTitle, s), lp(MATCH, WRAP))
            val dis = card(s)
            dis.addView(infoRow(s, Tx6.discussTitle, Tx6.discussRowSub, R.drawable.ic_chat, s.primary, trailing = R.drawable.ic_chevron_right) {
                startActivity(android.content.Intent(this, V3ChannelActivity::class.java).putExtra("id", ch.id).putExtra("cmtPick", true))
            })
            col.addView(dis, lp(MATCH, WRAP))
            col.addView(sectionHeader(Tx6.admTitle, s), lp(MATCH, WRAP))
            val adm = card(s)
            adm.addView(infoRow(s, Tx6.admTitle, Tx6.admRowSub, R.drawable.ic_shield, s.primary, trailing = R.drawable.ic_chevron_right) {
                open(V31AdminsActivity::class.java, ch.id)
            })
            col.addView(adm, lp(MATCH, WRAP))
            val act = card(s)
            act.addView(infoRow(s, Tx48.actTitle, Tx48.actSub, R.drawable.ic_clock, s.primary, trailing = R.drawable.ic_chevron_right) {
                open(V48ActionsActivity::class.java, ch.id)
            })
            col.addView(act, lp(MATCH, WRAP))
        }
        // v35: appearance, room background, welcome message, messages, auto-delete, and Delete channel (only here).
        editing?.takeIf { it.can("info") }?.let { ch -> ChSettings.addTo(this, s, col, ch) { if (!isFinishing) recreate() } }
        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        return root
    }

    /* ---------- type, username, link ---------- */

    private fun setType(pub: Boolean) {
        if (isPublic == pub) return
        // v35: a public channel with a username, made private: say what happens to the name first.
        val name = editing?.takeIf { it.isPublic && it.username.isNotEmpty() }?.username
        if (!pub && name != null) {
            Confirm35.show(this, s, Tx35.makePrivateTitle, String.format(java.util.Locale.US, Tx35.makePrivateBody, "@$name"), Tx35.makePrivateYes, Txt.cancel) {
                typeChosen = true
                isPublic = false
                refreshType(true)
                validate()
            }
            return
        }
        if (!pub && editing == null) {
            Confirm35.show(this, s, Tx61.createWarnTitle, Tx61.createWarn, Tx61.createWarnYes, Txt.cancel, danger = false) {
                typeChosen = true
                isPublic = false
                refreshType(true)
                validate()
            }
            return
        }
        typeChosen = true
        isPublic = pub
        refreshType(true)
        validate()
        // Only a channel already chosen public may send its picture up early (a sealed one's never leaves).
        val p = photoPath
        if (pub && editing == null && p != null && Backend.REMOTE) preUpload(p)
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

    /** Shape only; whether the name is free comes from [userAsk] (the server, later). */
    private fun usernameProblem(name: String): String? = UsernameRules.shapeProblem(name)

    private val userAsk by lazy { UsernameAsk(this, forProfile = false) { validate() } }

    private fun validate(): Boolean {
        if (!::usernameField.isInitialized || !::nameField.isInitialized) return false
        val nameOk = nameField.value.isNotBlank()
        if (nameOk) nameField.setError(false)
        var userOk = true
        if (isPublic) {
            val u = usernameField.value.trim()
            val problem = if (u.isEmpty()) null else usernameProblem(u)
            // Your channel's current name is yours; any other name is asked from outside.
            val own = editing?.username?.equals(u, ignoreCase = true) == true
            val state = when {
                u.isEmpty() || problem != null -> null
                own -> UsernameAsk.State.FREE
                else -> userAsk.state(u).also { if (it == UsernameAsk.State.CHECKING) userAsk.request(u, editing) }
            }
            userOk = u.isNotEmpty() && problem == null && state == UsernameAsk.State.FREE
            usernameField.setError(problem != null || state == UsernameAsk.State.TAKEN || state == UsernameAsk.State.FAILED)
            val (msg, color) = when {
                u.isEmpty() -> Pair(Txt.typePublicBody, s.onSurfaceVariant)
                problem != null -> Pair(problem, s.error)
                state == UsernameAsk.State.CHECKING -> Pair(Tx6.usernameChecking, s.onSurfaceVariant)
                state == UsernameAsk.State.TAKEN -> Pair(Tx6.usernameUnavailable, s.error)
                state == UsernameAsk.State.FAILED -> Pair(Tx6.usernameCheckFailed, s.error)
                else -> Pair(String.format(Locale.US, Txt.usernameFree, u), s.primary)
            }
            usernameHelp.text = msg
            usernameHelp.setTextColor(color)
        }
        val ok = nameOk && userOk
        save?.setActive(ok)
        if (::fab.isInitialized) {
            val ready = if (step == 0) nameOk else ok
            fab.animate().alpha(if (ready) 1f else 0.6f).setDuration(150).start()
        }
        return ok
    }

    private fun askRevoke() {
        MgDialog.show(this, s, Tx3.revokeLinkTitle, Tx3.revokeLinkBody, Tx3.revoke, Txt.cancel) {
            val fresh = newInviteLink()
            inviteLink = fresh
            // Editing an existing channel: the old link stops working right away.
            editing?.let { ch ->
                ch.inviteLink = fresh
                ch.version++
                Demo.save(this)
            }
            linkValue.animate().alpha(0f).translationY(-dpf(8f)).setDuration(120).withEndAction {
                linkValue.text = PublicLink.webOf(fresh)
                linkValue.translationY = dpf(8f)
                linkValue.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            }.start()
            note(Tx3.linkRevoked)
        }
    }

    /* ---------- photo ---------- */

    private fun pickPhoto() {
        hideKeyboard()
        // A still photo (cropped round) or, for channels only, a moving picture (GIF, checked on the phone and the server).
        ActionSheet(this, null, listOf(
            SheetAction(Tx6.gifPhoto, R.drawable.ic_photo_library) { PhotoSheet3(this, single = true, circle = true, onPicked = { setPhoto(it) }).show() },
            SheetAction(Tx6.gifPick, R.drawable.ic_photo_library) { pickGif() },
        )).show()
    }

    private fun pickGif() {
        val i = android.content.Intent(android.content.Intent.ACTION_GET_CONTENT).setType("image/gif").addCategory(android.content.Intent.CATEGORY_OPENABLE)
        launch(i) { code, data ->
            val uri = data?.data
            if (code != RESULT_OK || uri == null) return@launch
            Thread {
                val (path, err) = GifCodec.import(this, uri)
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    when {
                        path != null -> setPhoto(path)
                        err == "gif_too_big" -> errorNote(Tx6.gifTooBig)
                        else -> errorNote(Tx6.gifBad)
                    }
                }
            }.start()
        }
    }

    /**
     * A channel already on the server: like Telegram, a new picture is added as the main one at once
     * (the old ones stay); "Remove" deletes the main one (the next becomes the main one).
     */
    private fun setPhoto(path: String?) {
        val ch = editing
        if (ch != null && ch.cloud && Backend.REMOTE && !ch.e2ee) {
            val after = { ok: Boolean ->
                if (ok && !isFinishing) {
                    photoPath = ch.photoPath
                    photoChanged = false
                    avatar.setPhoto(photoPath)
                    refreshPhotoButtons()
                    note(Txt.photoSaved)
                }
            }
            if (path == null) {
                if (ch.photoKey.isEmpty()) return
                MgDialog.show(this, s, Tx6.picDelete, Tx6.picDeleteBody, Txt.delete, Txt.cancel) {
                    Pics.channel(this, ch, "del", ch.photoKey) { e -> if (e != null) errorNote(Cloud.message(e)); after(e == null) }
                }
                return
            }
            Pics.add(this, path, { id, cb -> Pics.channel(this, ch, "add", id, cb) }) { ok ->
                if (ok) ch.photoPath = path
                after(ok)
            }
            return
        }
        if (photoChanged && photoPath != path && photoPath != editing?.photoPath) Images.delete(photoPath)
        photoPath = path
        photoChanged = true
        // v35: a new channel's picture starts going up now, so ✓ has nothing left to wait for.
        if (path != null && Backend.REMOTE && editing == null && typeChosen && isPublic) preUpload(path)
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

    /* ---------- save ---------- */

    private var catOpen = false

    private fun saveChannel() {
        if (!validate()) return
        val title = nameField.value.trim()
        val about = aboutField.value.trim()
        val username = if (isPublic) usernameField.value.trim() else ""
        val ch = editing
        if (ch == null && Demo.channels.count { it.owned } >= Rules6.CHANNELS_PER_ACCOUNT) {
            errorNote(Tx6.channelLimit)
            return
        }
        if (saving) return
        // v47: a new channel first gets its categories (1 to 3) on a screen of their own; it can't be skipped,
        // and they're saved on the server together with the channel. Back there returns here (nothing is made).
        if (Backend.REMOTE && ch == null && pickedInterests.isEmpty()) {
            if (catOpen) return
            catOpen = true
            hideKeyboard()
            InterestScreen(this, emptyList(), onBack = { scr -> catOpen = false; scr.close() }) { scr, list ->
                pickedInterests = list
                catOpen = false
                scr.close()
                saveChannel()
            }.show()
            return
        }
        if (Backend.REMOTE) {
            // The server decides first (name free? 10 channels?); only then it's saved here.
            val draft = Channel(
                id = ch?.id ?: Cloud.newChannelId(), title = title, username = username, about = about,
                subscribers = ch?.subscribers ?: 1, posts = mutableListOf(), isPublic = isPublic, inviteLink = inviteLink, owned = true,
            ).also {
                it.cloud = ch?.cloud == true
                it.e2ee = ch?.e2ee == true || (ch == null && !isPublic && E2ee.available)
                it.photoKey = ch?.photoKey.orEmpty()
                it.posts.addAll(ch?.posts.orEmpty())
                if (ch == null && pickedInterests.isNotEmpty()) {
                    it.interests = pickedInterests
                    it.interest = pickedInterests.first()
                }
            }
            val bg = true
            val app = applicationContext
            val old = if (ch != null) arrayOf<Any?>(ch.title, ch.about, ch.username, ch.isPublic, ch.inviteLink, ch.photoPath, ch.photoKey) else null
            if (!bg) {
                saving = true
                fabBusy(true)
            }
            hideKeyboard()
            val after: (String?) -> Unit = { err ->
                if (bg && ch == null) {
                    // v62: a new channel shows at once; the server follows in the background (on a refusal it is taken back).
                    if (err != null) {
                        Demo.channels.removeAll { it.id == draft.id }
                        Demo.save(app)
                        android.widget.Toast.makeText(app, Cloud.message(err), android.widget.Toast.LENGTH_LONG).show()
                    } else {
                        Demo.find(draft.id)?.let {
                            it.photoKey = draft.photoKey
                            it.cloud = true
                            it.e2ee = draft.e2ee
                            it.interest = draft.interest
                            it.interests = draft.interests
                            it.version++
                            Demo.save(app)
                        }
                    }
                } else if (bg && ch != null && old != null) {
                    // v57: an edit shows at once; the server follows in the background (on a refusal it goes back).
                    if (err != null) {
                        ch.title = old[0] as String; ch.about = old[1] as String; ch.username = old[2] as String
                        ch.isPublic = old[3] as Boolean; ch.inviteLink = old[4] as String
                        ch.photoPath = old[5] as String?; ch.photoKey = old[6] as String
                        ch.version++
                        Demo.save(app)
                        android.widget.Toast.makeText(app, Cloud.message(err), android.widget.Toast.LENGTH_LONG).show()
                    } else {
                        ch.photoKey = draft.photoKey
                        ch.cloud = true
                        ch.version++
                        Demo.save(app)
                    }
                } else {
                saving = false
                fabBusy(false)
                if (err != null) {
                    // v47: the categories are asked again only if the server didn't like them.
                    if (err == "bad_interest") pickedInterests = emptyList()
                    errorNote(Cloud.message(err))
                } else {
                    saveHere(ch, draft.id, title, username, about)
                    (ch ?: Demo.find(draft.id))?.let {
                        it.photoKey = draft.photoKey
                        it.cloud = true
                        // v47: as the server saved them (an older server keeps none: the channel then asks).
                        if (ch == null) {
                            it.interest = draft.interest
                            it.interests = draft.interests
                        }
                        Demo.save(this)
                    }
                }
                }
            }
            val go = { if (ch == null) Cloud.create(app, draft, after) else Cloud.update(app, draft, after) }
            if (bg) saveHere(ch, draft.id, title, username, about)
            // A new channel picture goes up first (R2); removed = "".
            val p = photoPath
            when {
                draft.e2ee -> {
                    draft.photoKey = ""
                    go()
                }
                p == null -> {
                    draft.photoKey = ""
                    go()
                }
                p == ch?.photoPath && draft.photoKey.isNotEmpty() -> go()
                else -> {
                    val use: (String?, String?) -> Unit = { id, err ->
                        if (id == null) after(err ?: "network") else {
                            draft.photoKey = id
                            go()
                        }
                    }
                    val up = picUp?.takeIf { it.path == p }
                    when {
                        up == null -> Cloud.uploadPicture(app, p, use)
                        up.done && up.id != null -> use(up.id, null)
                        up.done -> Cloud.uploadPicture(app, p, use)
                        else -> up.waiters.add(use)
                    }
                }
            }
            return
        }
        saveHere(ch, if (ch == null) Cloud.newChannelId() else ch.id, title, username, about)
    }

    private var saving = false

    /** v35: the picture going up early (see setPhoto). */
    private class PicUp(val path: String) {
        var id: String? = null
        var err: String? = null
        var done = false
        val waiters = ArrayList<(String?, String?) -> Unit>()
    }

    private var picUp: PicUp? = null

    private fun preUpload(path: String) {
        val up = PicUp(path)
        picUp = up
        Cloud.uploadPicture(this, path) { id, err ->
            up.id = id
            up.err = err
            up.done = true
            val w = up.waiters.toList()
            up.waiters.clear()
            w.forEach { it(id, err) }
        }
    }

    /** Dims the arrow / check while the server answers. */
    private fun fabBusy(on: Boolean) {
        save?.setActive(!on)
        if (::fab.isInitialized) fab.animate().alpha(if (on) 0.5f else 1f).setDuration(150).start()
    }

    private fun saveHere(ch: Channel?, id: Long, title: String, username: String, about: String) {
        saved = true
        if (ch == null) {
            val created = Channel(
                id = id, title = title, username = username, about = about,
                subscribers = 1, posts = mutableListOf(), photoPath = photoPath, isPublic = isPublic,
                inviteLink = inviteLink, owned = true,
            ).also { it.cloud = Backend.REMOTE }
            Demo.add(this, created)
            // v47: its categories were chosen before it was made (see saveChannel); a channel of yours without
            // any (an older server) is asked when it opens (V3ChannelActivity).
            open(V3ChannelActivity::class.java, created.id)
        } else {
            if (Backend.REMOTE) ch.cloud = true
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

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (editing == null && step == 1) showStep(0, true) else super.onBackPressed()
    }
}
