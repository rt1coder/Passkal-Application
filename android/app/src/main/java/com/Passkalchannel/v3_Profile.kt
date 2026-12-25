// Profile v3: just your photo and name on top (no @username, no bio), then one card with "Edit profile"
// and the language setting, then Log out. The Name / Username / Key rows are gone (edit them with
// the pencil). Edit profile v3 uses the new photo editor.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.LocaleList
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.sin

class V3ProfileActivity : V3Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Session.loggedIn(this)) {
            finish()
            return
        }
        Demo.load(this)
        setScreen(build())
        // No ID on this phone yet: ask the server (it makes one for older accounts).
        if (ProfileStore.pid(this).isEmpty()) Cloud.sync(this, true) { if (!isFinishing && ProfileStore.pid(this).isNotEmpty()) setScreen(build()) }
    }

    override fun onRestart() {
        super.onRestart()
        // Back from Edit profile / Settings: show the new values.
        if (Session.loggedIn(this)) setScreen(build())
    }

    private fun build(): View {
        val name = Session.displayName(this)
        val username = ProfileStore.username(this)
        val photo = ProfileStore.photo(this)
        val root = column().apply { setBackgroundColor(s.surface) }

        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        val barTitle = text(name, Ty.titleLargeEmph, s.onSurface, 1).apply { alpha = 0f }
        bar.addView(barTitle, lp(0, WRAP, 1f))
        bar.addView(iconButton(R.drawable.ic_settings, s.onSurfaceVariant, Txt.settings) { open(V3SettingsActivity::class.java) })
        bar.addView(iconButton(R.drawable.ic_edit, s.onSurfaceVariant, Txt.editProfile) { open(V3ProfileEditActivity::class.java) })
        root.addView(bar)

        val scroll = PullScroll(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        // Pull the page down: the picture opens into a full-width square ("⋮": save / change).
        lateinit var avatar: PullHeader
        avatar = PullHeader(this, name, photo, 112, onTap = {
            if (photo != null) Pics.viewer(this, avatar) else open(V3ProfileEditActivity::class.java)
        }) { anchor ->
            // Like Telegram: make the picture shown the main one, delete it, save it.
            Pics.menu(this, s, anchor, avatar, change = { op, key ->
                Pics.me(this, op, key) { err -> if (!isFinishing) { if (err != null) errorNote(Cloud.message(err)) else setScreen(build()) } }
            }, extra = listOf(
                SheetAction(Txt.saveToGallery, R.drawable.ic_download) {
                    avatar.currentPath?.let { p -> Gallery.save(this, PhotoSource.file(p)) { ok -> if (ok) note(Txt.photoSaved) else errorNote(Txt.saveFailed) } }
                },
                SheetAction(Txt.editProfile, R.drawable.ic_edit) { open(V3ProfileEditActivity::class.java) },
            ))
        }
        if (Pics.mine(this).size > 1) Pics.files(this, Pics.mine(this)) { k, f -> if (!isFinishing) avatar.setPages(k, f) }
        scroll.header = avatar
        col.addView(avatar, lp(MATCH, WRAP).apply { marginStart = -dp(16); marginEnd = -dp(16) })
        val nameRow = row().apply { gravity = Gravity.CENTER }
        nameRow.addView(text(name, Ty.headlineSmallEmph, s.onSurface).apply {
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        })
        // Verified by Passkal: the gold badge after your name.
        if (ProfileMore.verified(this)) VerifiedMark.add(nameRow, this, 22)
        // v35: the emoji status (channel owners, free).
        col.addView(nameRow, lp(WRAP, WRAP).apply { topMargin = dp(16) })
        if (ProfileMore.verified(this)) col.addView(VerifyInfo.line(this, s, account = true), lp(WRAP, WRAP).apply { topMargin = dp(2) })
        // Profiles have no @username. The ID, then the bio and your channel (like Telegram).
        col.addView(idBox(), lp(WRAP, WRAP).apply { topMargin = dp(2) })
        val bio = ProfileStore.bio(this)
        if (bio.isNotBlank()) col.addView(ProfileParts.bioCard(this, s, bio), lp(MATCH, WRAP).apply { topMargin = dp(16) })
        // v46: your date of birth (tap: change it; on the day: confetti).
        Birthday46.mine(this)?.let { b ->
            col.addView(BirthdayUi46.card(this, s, b, true, "me", { findViewById<View>(android.R.id.content) as? FrameLayout }) {
                BirthdaySheet46(this) { if (!isFinishing) setScreen(build()) }.show()
            }, lp(MATCH, WRAP).apply { topMargin = dp(if (bio.isNotBlank()) 12 else 16) })
        }
        ProfileMore.channel(this)?.let { o ->
            col.addView(sectionHeader(Tx6.profChannel, s), lp(MATCH, WRAP))
            col.addView(ProfileParts.channelCard(this, s, o), lp(MATCH, WRAP))
        }

        // Your channels: one short, wide strip — icon, "Your channels:", the number.
        val mine = Demo.channels.count { it.owned }
        val stat = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(s.surfaceContainerHigh, dpf(22f))
            setPadding(dp(16), 0, dp(16), 0)
            minimumHeight = dp(44)
        }
        stat.addView(icon(R.drawable.ic_campaign, s.primary, 20))
        // v35: one line in reading order ("Your channels: 2" / "عدد قنواتك: 2"), the number in the accent colour.
        val full = labelCount(Tx6.yourChannels.trimEnd(':', ' ', '：'), mine)
        val sp = android.text.SpannableString(full)
        val at = full.lastIndexOf(mine.toString())
        if (at >= 0) {
            sp.setSpan(android.text.style.ForegroundColorSpan(s.primary), at, at + mine.toString().length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), at, at + mine.toString().length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        stat.addView(text(sp, Ty.bodyMedium, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LOCALE }, lp(0, WRAP, 1f).apply { marginStart = dp(12) })
        col.addView(stat, lp(MATCH, WRAP).apply {
            topMargin = dp(20)
            bottomMargin = dp(4)
            marginStart = dp(16)
            marginEnd = dp(16)
        })

        col.addView(sectionHeader(Txt.settings, s), lp(MATCH, WRAP))
        val set = card(s)
        set.addView(infoRow(s, Txt.editProfile, "", R.drawable.ic_edit, s.primary, trailing = R.drawable.ic_chevron_right) {
            open(V3ProfileEditActivity::class.java)
        })
        set.addView(cardDivider(s))
        set.addView(infoRow(s, Txt.settings, Tx3.downloadSettings + " · " + Txt.language, R.drawable.ic_settings, s.secondary,
            trailing = R.drawable.ic_chevron_right) { open(V3SettingsActivity::class.java) })
        col.addView(set, lp(MATCH, WRAP))

        col.addView(View(this), lp(1, dp(16)))
        val acc = card(s)
        acc.addView(infoRow(s, Txt.logOut, "", R.drawable.ic_logout, s.error, trailing = null, valueColor = s.error) {
            MgDialog.show(this, s, Txt.logOutQuestion, Txt.logOutBody, Txt.logOut, Txt.cancel) { logOut() }
        })
        col.addView(acc, lp(MATCH, WRAP))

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

    /** The ID right under the name: small, complete, no box, with a copy icon next to it. */
    private fun idBox(): View {
        val pid = ProfileStore.pid(this)
        val row = row().apply {
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        row.addView(text("ID", Ty.labelMedium, s.primary, 1))
        row.addView(text(pid.ifEmpty { "—" }, Ty.bodyMedium, s.onSurfaceVariant, 1).apply {
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.NORMAL)
            letterSpacing = 0.03f
            textDirection = View.TEXT_DIRECTION_LTR
        }, lp(WRAP, WRAP).apply { marginStart = dp(6) })
        if (pid.isNotEmpty()) {
            val copy = FrameLayout(this).apply {
                background = ripple(s.primary, null, oval(android.graphics.Color.WHITE))
                isClickable = true
                contentDescription = Txt.copy
                addView(SvgIcon(this@V3ProfileActivity, Icons20.COPY, s.primary), flp(dp(16), dp(16), Gravity.CENTER))
            }
            copy.setOnClickListener {
                copyNote(pid, "✓ " + Tx6.pidCopied)
                copy.animate().scaleX(0.75f).scaleY(0.75f).setDuration(70).withEndAction { copy.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(OvershootInterpolator(2f)).start() }.start()
            }
            row.addView(copy, lp(dp(32), dp(32)).apply { marginStart = dp(2) })
        }
        return row
    }

    private fun logOut() {
        Session.logOut(this)
        Demo.reset()
        // The other account (if there is one) takes over; otherwise back to the welcome screen.
        val next = if (Session.loggedIn(this)) {
            PendingNote.set(Fmt2.format(Tx6.switchedTo, Session.displayName(this)))
            V3HomeActivity::class.java
        } else {
            V3LoginActivity::class.java
        }
        val i = Intent(this, next)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(i)
        finish()
    }
}

class V3ProfileEditActivity : V3Activity() {
    private lateinit var save: FilledIconButton
    private lateinit var avatar: AvatarView
    private lateinit var photoButton: TextView
    private lateinit var removeButton: TextView
    private lateinit var nameField: MgTextField
    private lateinit var nameCount: TextView
    private lateinit var userField: MgTextField
    private lateinit var userHelp: TextView
    private lateinit var bioField: MgTextField
    private var photoPath: String? = null
    private var originalPhoto: String? = null
    private var saved = false
    private val handler = Handler(Looper.getMainLooper())
    private var flashMessage: String? = null
    private val clearFlash = Runnable {
        flashMessage = null
        validate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Session.loggedIn(this)) {
            finish()
            return
        }
        Demo.load(this)
        originalPhoto = ProfileStore.photo(this)
        photoPath = originalPhoto
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setScreen(build())
        validate()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(clearFlash)
        // A photo picked here but never saved is not needed.
        if (!saved && photoPath != null && photoPath != originalPhoto) Images.delete(photoPath)
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(Txt.editProfile, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        save = FilledIconButton(this, s, R.drawable.ic_check, Txt.save) { saveProfile() }
        bar.addView(save)
        root.addView(bar)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(32))
        }
        val name = Session.displayName(this)
        val photoFrame = FrameLayout(this).apply {
            isClickable = true
            setOnClickListener { pickPhoto() }
        }
        avatar = AvatarView(this, name, 112, photoPath)
        photoFrame.addView(avatar, flp(dp(112), dp(112)))
        val badge = FrameLayout(this).apply {
            background = oval(s.primary)
            elevation = dpf(2f)
        }
        badge.addView(icon(R.drawable.ic_add_a_photo, s.onPrimary, 20), flp(dp(20), dp(20), Gravity.CENTER))
        photoFrame.addView(badge, flp(dp(36), dp(36), Gravity.BOTTOM or Gravity.END))
        col.addView(photoFrame, lp(dp(112), dp(112)))
        val photoActions = row().apply { gravity = Gravity.CENTER }
        photoButton = textButton(Txt.changePhotoProfile, s) { pickPhoto() }
        removeButton = textButton(Txt.removePhoto, s) { setPhoto(null) }.apply { setTextColor(s.error) }
        photoActions.addView(photoButton)
        photoActions.addView(removeButton, lp(WRAP, WRAP).apply { marginStart = dp(4) })
        col.addView(photoActions, lp(WRAP, WRAP).apply { topMargin = dp(8) })
        refreshPhotoButtons()

        // Name (max 30).
        nameField = MgTextField(this, s, Txt.firstNameMax)
        nameField.input.filters = arrayOf(InvisibleFilter(), InputFilter.LengthFilter((Limits.PERSON_NAME * 2 + 1)))
        nameField.input.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        nameField.setText(name)
        nameField.onChange = { t ->
            avatar.setTitle(t.ifBlank { "Passkal" })
            validate()
        }
        col.addView(nameField, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        nameCount = counter()
        col.addView(nameCount, lp(MATCH, WRAP).apply { marginStart = dp(16); marginEnd = dp(16); topMargin = dp(4) })

        // Bio (120), more pictures, and your channel on the profile.
        bioField = ProfileEditParts.bioField(this, s)
        col.addView(bioField, lp(MATCH, WRAP).apply { topMargin = dp(8) })
        val bioCount = counter()
        setCount(bioCount, bioField.value.length, 120)
        bioField.onChange = { t -> setCount(bioCount, t.length, 120) }
        col.addView(bioCount, lp(MATCH, WRAP).apply { marginStart = dp(16); marginEnd = dp(16); topMargin = dp(4) })
        col.addView(text(Tx6.profBioNote, Ty.bodySmall, s.onSurfaceVariant), lp(MATCH, WRAP).apply { marginStart = dp(16); marginEnd = dp(16) })
        // v46: date of birth (its own sheet; saved there, not with ✓).
        if (Backend.REMOTE) {
            val bdBox = FrameLayout(this)
            fun drawBd() {
                bdBox.removeAllViews()
                bdBox.addView(BirthdayUi46.editRow(this, s) {
                    hideKeyboard()
                    BirthdaySheet46(this) { if (!isFinishing) drawBd() }.show()
                }, flp(MATCH, WRAP))
            }
            drawBd()
            col.addView(sectionHeader(Tx46d.birthday, s), lp(MATCH, WRAP))
            col.addView(bdBox, lp(MATCH, WRAP))
        }
        if (Backend.REMOTE) {
            val chBox = FrameLayout(this)
            fun drawCh() {
                chBox.removeAllViews()
                chBox.addView(ProfileEditParts.channelRow(this, s) { drawCh() }, flp(MATCH, WRAP))
            }
            drawCh()
            col.addView(sectionHeader(Tx6.profChannel, s), lp(MATCH, WRAP))
            col.addView(chBox, lp(MATCH, WRAP))
            col.addView(text(Tx6.profChannelNote, Ty.bodySmall, s.onSurfaceVariant), lp(MATCH, WRAP).apply { topMargin = dp(8); marginStart = dp(16); marginEnd = dp(16) })
        }

        // No @username for profiles any more: the field exists (empty) but isn't shown.
        userField = MgTextField(this, s, Txt.profileUsername)
        userField.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        userField.input.filters = arrayOf(UsernameFilter(
            onBadChar = { flash(Txt.usernameBadCharsV2) },
            onTooLong = { flash(Txt.usernameTooLongV2) },
        ))
        if (Build.VERSION.SDK_INT >= 24) userField.input.imeHintLocales = LocaleList(Locale.ENGLISH)
        userField.input.layoutDirection = View.LAYOUT_DIRECTION_LTR
        userField.input.textDirection = View.TEXT_DIRECTION_LTR
        userField.setImeDone()
        userField.onDone = { if (validate()) saveProfile() else hideKeyboard() }
        userField.setText("")
        userField.onChange = { validate() }
        userHelp = text("", Ty.bodySmall, s.onSurfaceVariant)

        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        return root
    }

    private fun counter(): TextView = text("", Ty.labelSmall, s.onSurfaceVariant, 1).apply {
        gravity = Gravity.END
        textDirection = View.TEXT_DIRECTION_LTR
        textAlignment = View.TEXT_ALIGNMENT_VIEW_END
    }

    /** Short warning under the username (bad character / too long), plus a little shake. */
    private fun flash(message: String) {
        flashMessage = message
        handler.removeCallbacks(clearFlash)
        handler.postDelayed(clearFlash, 2500)
        userField.animate().cancel()
        val d = dpf(6f)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300
            addUpdateListener {
                val t = it.animatedValue as Float
                userField.translationX = (sin(t * Math.PI * 4) * d * (1f - t)).toFloat()
            }
            start()
        }
        userField.input.post { validate() }
    }

    /** Shape only (5-15, a-z 0-9 _, starts with a letter); free or not is asked from outside. */
    private fun usernameProblem(u: String): String? = if (u.isEmpty()) null else UsernameRules.shapeProblem(u)

    private val userAsk by lazy { UsernameAsk(this, forProfile = true) { validate() } }
    private var sending = false
    // v35: a new picture still going up: ✓ waits for it (no race, no red error, no freeze), then saves.
    private var photoBusy = false
    private var saveAfterPhoto = false
    private var serverOk = false

    private fun validate(): Boolean {
        if (!::userField.isInitialized) return false
        val name = nameField.value.trim()
        val u = userField.value
        setCount(nameCount, nameField.value.length, (Limits.PERSON_NAME * 2 + 1))
        nameField.setError(name.isEmpty())
        val problem = usernameProblem(u)
        val own = u.equals(ProfileStore.username(this), ignoreCase = true)
        val state = when {
            u.isEmpty() || problem != null -> null
            own -> UsernameAsk.State.FREE
            else -> userAsk.state(u).also { if (it == UsernameAsk.State.CHECKING) userAsk.request(u, null) }
        }
        val bad = state == UsernameAsk.State.TAKEN || state == UsernameAsk.State.FAILED
        userField.setError(problem != null || flashMessage != null || bad)
        when {
            flashMessage != null -> help(flashMessage!!, s.error)
            problem != null -> help(problem, s.error)
            u.isEmpty() || own -> help(Txt.usernameRuleV2, s.onSurfaceVariant)
            state == UsernameAsk.State.CHECKING -> help(Tx6.usernameChecking, s.onSurfaceVariant)
            state == UsernameAsk.State.TAKEN -> help(Tx6.usernameUnavailable, s.error)
            state == UsernameAsk.State.FAILED -> help(Tx6.usernameCheckFailed, s.error)
            else -> help(String.format(Locale.US, Txt.usernameFreeV2, u), s.primary)
        }
        val ok = name.isNotEmpty() && problem == null && (u.isEmpty() || state == UsernameAsk.State.FREE)
        save.setActive(ok)
        return ok
    }

    private fun help(text: String, color: Int) {
        userHelp.text = text
        userHelp.setTextColor(color)
    }

    private fun setCount(v: TextView, n: Int, maxN: Int) {
        v.text = "$n/$maxN"
        v.setTextColor(if (n >= maxN) s.error else s.onSurfaceVariant)
    }

    private fun pickPhoto() {
        hideKeyboard()
        PhotoSheet3(this, single = true, circle = true, onPicked = { setPhoto(it) }).show()
    }

    /**
     * v35: a profile has one picture: a new one takes its place at once (the server deletes the old one);
     * "Remove" leaves none. (Channels keep several pictures.)
     */
    private fun setPhoto(path: String?) {
        if (Backend.REMOTE) {
            val after = { ok: Boolean ->
                photoBusy = false
                if (ok && !isFinishing) {
                    originalPhoto = ProfileStore.photo(this)
                    photoPath = originalPhoto
                    avatar.setPhoto(photoPath)
                    refreshPhotoButtons()
                    note(Txt.photoSaved)
                }
                if (saveAfterPhoto && !isFinishing) {
                    saveAfterPhoto = false
                    save.setActive(true)
                    if (ok) saveProfile()
                }
            }
            if (path == null) {
                val k = ProfileStore.photoKey(this)
                if (k.isEmpty()) return
                MgDialog.show(this, s, Tx6.picDelete, Tx6.picDeleteBody, Txt.delete, Txt.cancel) {
                    photoBusy = true
                    Pics.me(this, "del", k) { e -> if (e != null) errorNote(Cloud.message(e)); after(e == null) }
                }
                return
            }
            photoBusy = true
            Pics.add(this, path, { id, cb -> Pics.me(this, "add", id, cb) }, after)
            return
        }
        val old = photoPath
        if (old != null && old != originalPhoto && old != path) Images.delete(old)
        photoPath = path
        avatar.setPhoto(path)
        avatar.scaleX = 0.9f
        avatar.scaleY = 0.9f
        avatar.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(2f)).start()
        refreshPhotoButtons()
    }

    private fun refreshPhotoButtons() {
        removeButton.visibility = if (photoPath.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun saveProfile() {
        if (photoBusy) {
            // The picture is still going up: save right after it (the ✓ shows it is waiting).
            saveAfterPhoto = true
            save.setActive(false)
            hideKeyboard()
            return
        }
        if (!validate()) {
            val u = userField.value
            if (u.isNotEmpty() && userAsk.state(u) == UsernameAsk.State.FAILED) userAsk.request(u, null, retry = true)
            if (nameField.value.isBlank()) errorNote(Txt.nameRequired)
            else if (userHelp.currentTextColor == s.error) errorNote(userHelp.text.toString())
            return
        }
        hideKeyboard()
        if (Backend.REMOTE && !serverOk) {
            // v57: it shows at once; the picture and the server follow in the background.
            val app = applicationContext
            val name = nameField.value.trim()
            val bio = bioField.value.trim()
            val p = photoPath
            val keyBefore = ProfileStore.photoKey(this)
            val send = { key: String ->
                Cloud.saveProfile(app, name, key, bio) { err ->
                    if (err != null) Toast.makeText(app, Cloud.message(err), Toast.LENGTH_LONG).show()
                    else ProfileStore.setPhotoKey(app, key)
                }
            }
            ProfileStore.save(this, name, "", bio, p)
            saved = true
            if (originalPhoto != null && originalPhoto != p) Images.delete(originalPhoto)
            when {
                p == null -> send("")
                p == originalPhoto -> send(keyBefore)
                else -> Cloud.uploadPicture(app, p) { id, err ->
                    if (id == null) Toast.makeText(app, Cloud.message(err), Toast.LENGTH_LONG).show() else send(id)
                }
            }
            finish()
            return
        }
        ProfileStore.save(this, nameField.value.trim(), "", bioField.value.trim(), photoPath)
        saved = true
        if (originalPhoto != null && originalPhoto != photoPath) Images.delete(originalPhoto)
        Toast.makeText(this, Txt.saved, Toast.LENGTH_SHORT).show()
        finish()
    }
}

