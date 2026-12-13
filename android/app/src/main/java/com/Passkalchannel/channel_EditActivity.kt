// Screen: create or edit a channel. Photo (from the phone), name, description, Public / Private,
// username (public) or invite link (private), and the ✅ button to save.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.security.SecureRandom
import java.util.Locale

class ChannelEditActivity : AppCompatActivity() {

    private companion object {
        const val PICK_PHOTO = 41
    }

    private lateinit var s: Mg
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
        supportActionBar?.hide()
        Demo.load(this)
        s = Mg.of(this)
        val id = intent.getLongExtra("id", 0L)
        editing = if (id != 0L) Demo.find(id)?.takeIf { it.owned } else null
        editing?.let {
            photoPath = it.photoPath
            isPublic = it.isPublic
            inviteLink = it.inviteLink
        }
        if (inviteLink.isEmpty()) inviteLink = newInviteLink()
        window.setBackgroundDrawable(ColorDrawable(s.surface))
        systemBars(s, s.surface, s.surface)
        setContentView(build())
        refreshType(animate = false)
        validate()
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }

        // Top bar: back, title, ✅ (filled icon button, enabled when the form is valid).
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Str.back) { finish() })
        bar.addView(text(if (editing == null) Str.newChannelTitle else Str.editChannelTitle, Ty.titleLarge, s.onSurface, 1),
            lp(0, WRAP, 1f))
        save = FilledIconButton(this, s, R.drawable.ic_check, Str.save) { saveChannel() }
        bar.addView(save)
        root.addView(bar)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(32))
        }

        // Photo: 112dp avatar with a camera badge; tap to pick from the phone.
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
        photoButton = textButton(Str.setPhoto, s) { pickPhoto() }
        removeButton = textButton(Str.removePhoto, s) { setPhoto(null) }.apply { setTextColor(s.error) }
        photoActions.addView(photoButton)
        photoActions.addView(removeButton, lp(WRAP, WRAP).apply { marginStart = dp(4) })
        col.addView(photoActions, lp(WRAP, WRAP).apply { topMargin = dp(8) })
        refreshPhotoButtons()

        // Name + description.
        nameField = MgTextField(this, s, Str.channelName)
        col.addView(nameField, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        aboutField = MgTextField(this, s, Str.description, multiLine = true)
        aboutField.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        col.addView(aboutField, lp(MATCH, WRAP).apply { topMargin = dp(4) })
        editing?.let {
            nameField.setText(it.title)
            aboutField.setText(it.about)
        }
        nameField.onChange = { text ->
            avatar.setTitle(text)
            validate()
        }

        // Channel type card: Public / Private.
        col.addView(sectionHeader(Str.channelType, s), lp(MATCH, WRAP))
        val typeCard = card(s)
        publicRadio = RadioView(this, s)
        privateRadio = RadioView(this, s)
        typeCard.addView(typeRow(Str.typePublic, Str.typePublicBody, R.drawable.ic_public, publicRadio) { setType(true) })
        typeCard.addView(cardDivider(s))
        typeCard.addView(typeRow(Str.typePrivate, Str.typePrivateBody, R.drawable.ic_lock, privateRadio) { setType(false) })
        col.addView(typeCard, lp(MATCH, WRAP))

        // Public: username + live check.  Private: invite link.
        usernameBox = column()
        usernameField = MgTextField(this, s, Str.usernameHint)
        usernameField.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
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
        linkCard.addView(infoRow(s, inviteLink, Str.inviteLink, R.drawable.ic_link, s.primary, onClick = { copy(inviteLink) }))
        linkBox.addView(linkCard, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        linkBox.addView(text(Str.privateLinkNote, Ty.bodySmall, s.onSurfaceVariant), lp(MATCH, WRAP).apply {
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

    /** Telegram username rules: 5-32 characters, a-z 0-9 _, starts with a letter, not taken. */
    private fun usernameProblem(name: String): String? = when {
        name.length < 5 -> Str.usernameShort
        !name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' } -> Str.usernameChars
        !(name[0] in 'a'..'z' || name[0] in 'A'..'Z') -> Str.usernameStart
        name.length > 32 -> Str.usernameChars
        Demo.usernameTaken(name, editing) -> Str.usernameTaken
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
                    usernameHelp.text = Str.typePublicBody
                    usernameHelp.setTextColor(s.onSurfaceVariant)
                }
                problem != null -> {
                    usernameHelp.text = problem
                    usernameHelp.setTextColor(s.error)
                }
                else -> {
                    usernameHelp.text = String.format(Locale.US, Str.usernameFree, u)
                    usernameHelp.setTextColor(s.primary)
                }
            }
        }
        val ok = nameOk && userOk
        save.setActive(ok)
        return ok
    }

    @Suppress("DEPRECATION")
    private fun pickPhoto() {
        val i = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            startActivityForResult(Intent.createChooser(i, Str.setPhoto), PICK_PHOTO)
        } catch (e: Throwable) { Watch.caught(e, "channel_EditActivity.kt:263");
            Toast.makeText(this, e.message ?: "", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != PICK_PHOTO || resultCode != Activity.RESULT_OK || uri == null) return
        Thread {
            val path = Images.importImage(applicationContext, uri, 1024)
            runOnUiThread {
                if (path == null) Toast.makeText(this, "Could not open the picture", Toast.LENGTH_SHORT).show()
                else setPhoto(path)
            }
        }.start()
    }

    private fun setPhoto(path: String?) {
        // Pictures picked in this screen and then replaced are not needed any more.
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
        photoButton.text = if (has) Str.changePhoto else Str.setPhoto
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
                id = System.currentTimeMillis(),
                title = title,
                username = username,
                about = about,
                subscribers = 1,
                posts = mutableListOf(),
                photoPath = photoPath,
                isPublic = isPublic,
                inviteLink = inviteLink,
                owned = true,
            )
            Demo.add(this, created)
            startActivity(Intent(this, ChannelActivity::class.java).putExtra("id", created.id))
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
        return "t.me/+" + (1..16).map { chars[r.nextInt(chars.length)] }.joinToString("")
    }

    private fun copy(value: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("text", value))
        Toast.makeText(this, Str.copied, Toast.LENGTH_SHORT).show()
    }
}

/** Material 3 radio button: 20dp ring (2dp), 10dp dot when checked, springy. */
class RadioView(ctx: Context, private val s: Mg) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var progress = 0f

    init {
        layoutParams = LinearLayout.LayoutParams(ctx.dp(20), ctx.dp(20))
    }

    fun setChecked(value: Boolean, animate: Boolean) {
        val target = if (value) 1f else 0f
        if (!animate) {
            progress = target
            invalidate()
            return
        }
        ValueAnimator.ofFloat(progress, target).apply {
            duration = 240
            interpolator = OvershootInterpolator(2f)
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val ringW = context.dpf(2f)
        val checked = progress > 0.5f
        p.style = Paint.Style.STROKE
        p.strokeWidth = ringW
        p.color = if (checked) s.primary else s.onSurfaceVariant
        canvas.drawCircle(cx, cy, context.dpf(10f) - ringW / 2f, p)
        if (progress > 0.01f) {
            p.style = Paint.Style.FILL
            p.color = s.primary
            canvas.drawCircle(cx, cy, context.dpf(5f) * progress.coerceAtMost(1.2f), p)
        }
    }
}
