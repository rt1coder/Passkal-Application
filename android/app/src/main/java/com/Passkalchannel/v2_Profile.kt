// Screens: my profile (v2: photo, @username, bio, Edit, Settings), edit profile (name ≤ 30,
// bio ≤ 150, username 4-8 English letters / numbers only, unique) and Settings (English / العربية).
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
import android.text.Spanned
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.max
import kotlin.math.sin

/** Drops invisible characters (zero-width, direction marks, BOM) that people paste by mistake. */
class InvisibleFilter : InputFilter {
    override fun filter(source: CharSequence, start: Int, end: Int, dest: Spanned, dstart: Int, dend: Int): CharSequence? {
        var bad = false
        for (i in start until end) if (isInvisible(source[i])) bad = true
        if (!bad) return null
        val sb = StringBuilder()
        for (i in start until end) if (!isInvisible(source[i])) sb.append(source[i])
        return sb.toString()
    }

    companion object {
        fun isInvisible(c: Char): Boolean =
            (c in '​'..'‏' && c != '\u200D') || c in '‪'..'‮' || c in '⁠'..'⁩' || c == '﻿' || c == '­' ||
                c == '؜' || c == '᠎' || Character.getType(c) == Character.CONTROL.toInt() && c != '\n'
    }
}

/**
 * Username: only a-z, A-Z, 0-9 and at most 8. Everything else (spaces, symbols like @#$_&-+()/~»«%•♡,
 * Arabic, Russian or any other letters, emoji, hidden characters) is dropped as you type or paste.
 */
class UsernameFilter(private val onBadChar: () -> Unit, private val onTooLong: () -> Unit) : InputFilter {
    override fun filter(source: CharSequence, start: Int, end: Int, dest: Spanned, dstart: Int, dend: Int): CharSequence? {
        val sb = StringBuilder()
        var bad = false
        for (i in start until end) {
            val c = source[i]
            if (ProfileStore.isUserChar(c)) sb.append(c) else bad = true
        }
        val room = ProfileStore.USER_MAX - (dest.length - (dend - dstart))
        var long = false
        if (sb.length > room) {
            sb.setLength(max(0, room))
            long = true
        }
        if (bad) onBadChar() else if (long) onTooLong()
        return if (!bad && !long) null else sb.toString()
    }
}

class V2ProfileActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Session.loggedIn(this)) {
            finish()
            return
        }
        Demo.load(this)
        setScreen(build())
    }

    override fun onRestart() {
        super.onRestart()
        // Back from Edit profile / Settings: show the new values.
        if (Session.loggedIn(this)) setScreen(build())
    }

    private fun build(): View {
        val name = Session.displayName(this)
        val key = Session.key(this)
        val username = ProfileStore.username(this)
        val bio = ProfileStore.bio(this)
        val photo = ProfileStore.photo(this)
        val root = column().apply { setBackgroundColor(s.surface) }

        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        val barTitle = text(name, Ty.titleLargeEmph, s.onSurface, 1).apply { alpha = 0f }
        bar.addView(barTitle, lp(0, WRAP, 1f))
        bar.addView(iconButton(R.drawable.ic_edit, s.onSurfaceVariant, Txt.editProfile) { open(ProfileEditActivity::class.java) })
        root.addView(bar)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        val avatar = AvatarView(this, name, 112, photo)
        avatar.setOnClickListener {
            if (photo != null) PhotoViewer(this, PhotoSource.file(photo), avatar).show() else open(ProfileEditActivity::class.java)
        }
        col.addView(avatar)
        col.addView(text(name, Ty.headlineSmallEmph, s.onSurface).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = dp(16) })
        col.addView(text(if (username.isNotEmpty()) "@$username" else Txt.passkalAccount, Ty.bodyMedium,
            if (username.isNotEmpty()) s.primary else s.onSurfaceVariant).apply { textDirection = View.TEXT_DIRECTION_LTR },
            lp(WRAP, WRAP).apply { topMargin = dp(4) })
        if (bio.isNotEmpty()) {
            col.addView(text(bio, Ty.bodyMedium, s.onSurfaceVariant).apply {
                gravity = Gravity.CENTER
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            }, lp(MATCH, WRAP).apply {
                topMargin = dp(10)
                marginStart = dp(16)
                marginEnd = dp(16)
            })
        }

        val mine = Demo.channels.count { it.owned }
        val stat = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(s.surfaceContainerHigh, dpf(28f))
            setPadding(dp(8), dp(14), dp(8), dp(14))
        }
        stat.addView(text(mine.toString(), Ty.titleMedium, s.onSurface).apply { style(Ty.titleMedium, s.onSurface, weight = 600) })
        stat.addView(text(Txt.myChannels, Ty.labelMedium, s.onSurfaceVariant))
        val stats = row()
        stats.addView(stat, lp(0, WRAP, 1f))
        col.addView(stats, lp(MATCH, WRAP).apply { topMargin = dp(16); bottomMargin = dp(4) })

        col.addView(sectionHeader(Txt.info, s), lp(MATCH, WRAP))
        val info = card(s)
        info.addView(infoRow(s, name, Txt.name, R.drawable.ic_person, s.primary, onClick = { copyText(name) }))
        info.addView(cardDivider(s))
        info.addView(infoRow(s, if (username.isNotEmpty()) "@$username" else Txt.noUsername, Txt.profileUsername,
            R.drawable.ic_alternate_email, s.primary, trailing = if (username.isNotEmpty()) R.drawable.ic_content_copy else R.drawable.ic_chevron_right,
            valueColor = if (username.isNotEmpty()) s.onSurface else s.onSurfaceVariant) {
            if (username.isNotEmpty()) copyText("@$username") else open(ProfileEditActivity::class.java)
        })
        info.addView(cardDivider(s))
        info.addView(infoRow(s, bio.ifEmpty { Txt.noBio }, Txt.bioLabel, R.drawable.ic_notes, s.tertiary,
            trailing = if (bio.isNotEmpty()) R.drawable.ic_content_copy else R.drawable.ic_chevron_right,
            valueColor = if (bio.isNotEmpty()) s.onSurface else s.onSurfaceVariant) {
            if (bio.isNotEmpty()) copyText(bio) else open(ProfileEditActivity::class.java)
        })
        info.addView(cardDivider(s))
        info.addView(infoRow(s, PasskalKey.masked(key), Txt.passkalKey, R.drawable.ic_vpn_key, s.tertiary, onClick = {
            copyText(key, Txt.keyCopied, sensitive = true)
        }))
        col.addView(info, lp(MATCH, WRAP))

        col.addView(sectionHeader(Txt.settings, s), lp(MATCH, WRAP))
        val set = card(s)
        set.addView(infoRow(s, Txt.editProfile, "", R.drawable.ic_edit, s.primary, trailing = R.drawable.ic_chevron_right) {
            open(ProfileEditActivity::class.java)
        })
        set.addView(cardDivider(s))
        set.addView(infoRow(s, Txt.language, if (Lang.isArabic(this)) Txt.languageArabic else Txt.languageEnglish,
            R.drawable.ic_language, s.secondary, trailing = R.drawable.ic_chevron_right) { open(SettingsActivity::class.java) })
        col.addView(set, lp(MATCH, WRAP))

        col.addView(sectionHeader(Txt.account, s), lp(MATCH, WRAP))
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

    private fun logOut() {
        Session.logOut(this)
        Demo.reset()
        val i = Intent(this, V2LoginActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(i)
        finish()
    }
}

class ProfileEditActivity : BaseActivity() {
    private lateinit var save: FilledIconButton
    private lateinit var avatar: AvatarView
    private lateinit var photoButton: TextView
    private lateinit var removeButton: TextView
    private lateinit var nameField: MgTextField
    private lateinit var nameCount: TextView
    private lateinit var bioField: MgTextField
    private lateinit var bioCount: TextView
    private lateinit var userField: MgTextField
    private lateinit var userHelp: TextView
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
        nameField.input.filters = arrayOf(InvisibleFilter(), InputFilter.LengthFilter(ProfileStore.NAME_MAX))
        nameField.input.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        nameField.setText(name)
        nameField.onChange = { t ->
            avatar.setTitle(t.ifBlank { "Passkal" })
            validate()
        }
        col.addView(nameField, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        nameCount = counter()
        col.addView(nameCount, lp(MATCH, WRAP).apply { marginStart = dp(16); marginEnd = dp(16); topMargin = dp(4) })

        // Bio (max 150).
        bioField = MgTextField(this, s, Txt.bioLabel, multiLine = true)
        bioField.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        bioField.input.filters = arrayOf(InvisibleFilter(), InputFilter.LengthFilter(ProfileStore.BIO_MAX))
        bioField.input.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        bioField.setText(ProfileStore.bio(this))
        bioField.onChange = { validate() }
        col.addView(bioField, lp(MATCH, WRAP).apply { topMargin = dp(8) })
        val bioLine = row()
        bioLine.addView(text(Txt.bioHint, Ty.bodySmall, s.onSurfaceVariant, 2), lp(0, WRAP, 1f))
        bioCount = counter()
        bioLine.addView(bioCount, lp(WRAP, WRAP).apply { marginStart = dp(8) })
        col.addView(bioLine, lp(MATCH, WRAP).apply { marginStart = dp(16); marginEnd = dp(16); topMargin = dp(4) })

        // Username (4-8, a-z A-Z 0-9 only).
        col.addView(sectionHeader(Txt.profileUsername, s), lp(MATCH, WRAP))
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
        userField.setText(ProfileStore.username(this))
        userField.onChange = { validate() }
        col.addView(userField, lp(MATCH, WRAP))
        userHelp = text("", Ty.bodySmall, s.onSurfaceVariant)
        col.addView(userHelp, lp(MATCH, WRAP).apply { marginStart = dp(16); marginEnd = dp(16); topMargin = dp(4) })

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

    private fun usernameProblem(u: String): String? = when {
        u.isEmpty() -> null
        u.length < ProfileStore.USER_MIN -> Txt.usernameTooShortV2
        u.length > ProfileStore.USER_MAX -> Txt.usernameTooLongV2
        !u.all { ProfileStore.isUserChar(it) } -> Txt.usernameBadCharsV2
        ProfileStore.isTaken(this, u) || Demo.usernameTaken(u, null) -> Txt.usernameTakenV2
        else -> null
    }

    private fun validate(): Boolean {
        if (!::userField.isInitialized) return false
        val name = nameField.value.trim()
        val bio = bioField.value
        val u = userField.value
        setCount(nameCount, nameField.value.length, ProfileStore.NAME_MAX)
        setCount(bioCount, bio.length, ProfileStore.BIO_MAX)
        nameField.setError(name.isEmpty())
        val problem = usernameProblem(u)
        userField.setError(problem != null || flashMessage != null)
        when {
            flashMessage != null -> help(flashMessage!!, s.error)
            problem != null -> help(problem, s.error)
            u.isEmpty() -> help(Txt.usernameRuleV2, s.onSurfaceVariant)
            u.equals(ProfileStore.username(this), ignoreCase = false) -> help(Txt.usernameRuleV2, s.onSurfaceVariant)
            else -> help(String.format(Locale.US, Txt.usernameFreeV2, u), s.primary)
        }
        val ok = name.isNotEmpty() && problem == null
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
        PhotoSheet(this, single = true, circle = true, onPicked = { setPhoto(it) }).show()
    }

    private fun setPhoto(path: String?) {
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
        if (!validate()) {
            if (nameField.value.isBlank()) snack(Txt.nameRequired)
            return
        }
        hideKeyboard()
        ProfileStore.save(this, nameField.value.trim(), userField.value, bioField.value.trim(), photoPath)
        saved = true
        if (originalPhoto != null && originalPhoto != photoPath) Images.delete(originalPhoto)
        Toast.makeText(this, Txt.saved, Toast.LENGTH_SHORT).show()
        finish()
    }
}

class SettingsActivity : BaseActivity() {
    private lateinit var enRadio: RadioView
    private lateinit var arRadio: RadioView
    private var switching = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreen(build())
        val ar = Lang.isArabic(this)
        enRadio.setChecked(!ar, false)
        arRadio.setChecked(ar, false)
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        // v46: this screen is the language picker, so its title says so (it said "Settings").
        bar.addView(text(Txt.language, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        root.addView(bar)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(dp(16), dp(8), dp(16), dp(24)) }
        col.addView(sectionHeader(Tx46d.langInterface, s), lp(MATCH, WRAP))
        val langCard = card(s)
        enRadio = RadioView(this, s)
        arRadio = RadioView(this, s)
        langCard.addView(langRow("English", Txt.languageEnglish, "En", enRadio) { pick("en") })
        langCard.addView(cardDivider(s))
        langCard.addView(langRow("العربية", Txt.languageArabic, "ع", arRadio) { pick("ar") })
        col.addView(langCard, lp(MATCH, WRAP))
        col.addView(text(Txt.languageNote, Ty.bodySmall, s.onSurfaceVariant), lp(MATCH, WRAP).apply {
            topMargin = dp(8)
            marginStart = dp(16)
            marginEnd = dp(16)
        })
        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        return root
    }

    private fun langRow(native: String, local: String, mark: String, radio: RadioView, onClick: () -> Unit): View {
        val r = row().apply {
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { onClick() }
        }
        // v46: each language gets its own mark (En / ع) instead of the same globe twice.
        r.addView(FrameLayout(this).apply {
            background = rounded(0xFFA86CF3.toInt(), dpf(IconBox.ROW * 0.3f))
            addView(text(mark, Ty.titleSmall, Color.WHITE, 1).apply {
                gravity = Gravity.CENTER
                typeface = Ty.face(700)
            }, flp(MATCH, MATCH))
        }, lp(dp(IconBox.ROW), dp(IconBox.ROW)))
        val texts = column()
        texts.addView(text(native, Ty.bodyLarge, s.onSurface))
        if (local != native) texts.addView(text(local, Ty.bodySmall, s.onSurfaceVariant))
        r.addView(texts, lp(0, WRAP, 1f).apply { marginStart = dp(16); marginEnd = dp(16) })
        r.addView(radio)
        return r
    }

    private fun pick(code: String) {
        if (switching || Lang.code(this) == code) return
        switching = true
        enRadio.setChecked(code == "en", true)
        arRadio.setChecked(code == "ar", true)
        host.postDelayed({
            Lang.set(this, code)
            restartApp(SettingsActivity::class.java)
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }, 260)
    }
}
