// Screen: channel info (Monogram ProfileContent): header with photo, subscribers, Open channel,
// Info card (username or invite link, type, bio, ID). Your channels: Edit (pencil) + Delete channel.
package com.Passkalchannel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class ChannelInfoActivity : AppCompatActivity() {

    private lateinit var s: Mg
    private lateinit var ch: Channel
    private var shownVersion = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        Demo.load(this)
        val found = Demo.find(intent.getLongExtra("id", 0L))
        if (found == null) {
            finish()
            return
        }
        ch = found
        shownVersion = ch.version
        s = Mg.of(this)
        window.setBackgroundDrawable(ColorDrawable(s.surface))
        systemBars(s, s.surface, s.surface)
        setContentView(build())
    }

    override fun onResume() {
        super.onResume()
        if (!::ch.isInitialized) return
        if (ch.version != shownVersion) {
            // Came back from Edit: redraw with the new name / photo / type.
            shownVersion = ch.version
            setContentView(build())
        }
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }

        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Str.back) { finish() })
        val barTitle = text(ch.title, Ty.titleLargeEmph, s.onSurface, 1).apply { alpha = 0f }
        bar.addView(barTitle, lp(0, WRAP, 1f))
        if (ch.owned) {
            bar.addView(iconButton(R.drawable.ic_edit, s.onSurfaceVariant, Str.edit) {
                startActivity(Intent(this, ChannelEditActivity::class.java).putExtra("id", ch.id))
            })
        }
        root.addView(bar)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }

        // Header.
        col.addView(AvatarView(this, ch.title, 112, ch.photoPath))
        val nameRow = row().apply { gravity = Gravity.CENTER }
        nameRow.addView(text(ch.title, Ty.headlineSmallEmph, s.onSurface))
        if (ch.verified) {
            nameRow.addView(icon(R.drawable.ic_check, s.primary, 20).apply {
                (layoutParams as LinearLayout.LayoutParams).marginStart = dp(4)
            })
        }
        col.addView(nameRow, lp(WRAP, WRAP).apply { topMargin = dp(16) })
        val sub = if (ch.subscribers == 1) Str.oneSubscriber else "${ch.subscribers} ${Str.subscribersSuffix}"
        col.addView(text(sub, Ty.bodySmall, s.onSurfaceVariant), lp(WRAP, WRAP).apply { topMargin = dp(4) })

        // Stats.
        val stats = row()
        val stat = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(s.surfaceContainerHigh, dpf(28f))
            setPadding(dp(8), dp(14), dp(8), dp(14))
        }
        stat.addView(text(ch.subscribers.toString(), Ty.titleMedium, s.onSurface).apply {
            style(Ty.titleMedium, s.onSurface, weight = 600)
        })
        stat.addView(text(Str.subscribersLabel, Ty.labelMedium, s.onSurfaceVariant))
        stats.addView(stat, lp(0, WRAP, 1f))
        col.addView(stats, lp(MATCH, WRAP).apply { topMargin = dp(16); bottomMargin = dp(12) })

        // Actions: "Open channel" + copy link.
        val actions = row()
        val open = tonalButton(Str.openChannel, R.drawable.ic_chat, s, 48) { finish() }
        actions.addView(open, lp(0, dp(48), 1f))
        val copy = FrameLayout(this).apply {
            background = rippleRound(s.onSecondaryContainer, dpf(24f), s.secondaryContainer)
            isClickable = true
            setOnClickListener { copy(ch.link) }
        }
        copy.addView(icon(R.drawable.ic_content_copy, s.onSecondaryContainer, 24), flp(dp(24), dp(24), Gravity.CENTER))
        actions.addView(copy, lp(dp(48), dp(48)).apply { marginStart = dp(10) })
        col.addView(actions, lp(MATCH, WRAP).apply { bottomMargin = dp(8) })

        // Info card.
        col.addView(sectionHeader(Str.info, s), lp(MATCH, WRAP))
        val info = card(s)
        val rows = mutableListOf<View>()
        if (ch.isPublic && ch.username.isNotEmpty()) {
            rows += infoRow(s, "@${ch.username}", Str.username, R.drawable.ic_alternate_email, s.primary) { copy("@${ch.username}") }
        } else if (ch.inviteLink.isNotEmpty()) {
            rows += infoRow(s, ch.inviteLink, Str.inviteLink, R.drawable.ic_link, s.primary) { copy(ch.inviteLink) }
        }
        rows += infoRow(
            s, if (ch.isPublic) Str.publicChannel else Str.privateChannel, Str.channelType,
            if (ch.isPublic) R.drawable.ic_public else R.drawable.ic_lock, s.secondary, trailing = null,
        )
        if (ch.about.isNotBlank()) {
            rows += infoRow(s, ch.about, Str.bio, R.drawable.ic_notes, s.tertiary) { copy(ch.about) }
        }
        val id = (-(1_000_000_000_000L + ch.id % 1_000_000_000L)).toString()
        rows += infoRow(s, id, Str.telegramId, R.drawable.ic_tag, s.primary) { copy(id) }
        rows.forEachIndexed { i, v ->
            if (i > 0) info.addView(cardDivider(s))
            info.addView(v)
        }
        col.addView(info, lp(MATCH, WRAP))

        // Delete channel.
        col.addView(View(this), lp(1, dp(16)))
        val danger = card(s)
        danger.addView(infoRow(s, Str.deleteChannelTitle.removeSuffix("?"), "", R.drawable.ic_delete, s.error,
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

    private fun askDelete() {
        val body = if (ch.owned) Str.deleteChannelBody else Str.deleteDemoBody
        MgDialog.show(this, s, Str.deleteChannelTitle, body, Str.delete, Str.cancel) {
            Demo.delete(this, ch)
            finish()
        }
    }

    private fun copy(value: String) {
        if (value.isEmpty()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("text", value))
        Toast.makeText(this, Str.copied, Toast.LENGTH_SHORT).show()
    }
}
