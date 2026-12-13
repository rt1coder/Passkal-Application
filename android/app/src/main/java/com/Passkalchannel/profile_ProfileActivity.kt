// Screen: my profile (Monogram profile style). Name, Passkal key, my channels count, Log out.
package com.Passkalchannel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.Gravity
import android.view.View
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class ProfileActivity : AppCompatActivity() {

    private lateinit var s: Mg

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        if (!Session.loggedIn(this)) {
            finish()
            return
        }
        Demo.load(this)
        s = Mg.of(this)
        window.setBackgroundDrawable(ColorDrawable(s.surface))
        systemBars(s, s.surface, s.surface)
        setContentView(build())
    }

    private fun build(): View {
        val name = Session.displayName(this)
        val key = Session.key(this)
        val root = column().apply { setBackgroundColor(s.surface) }

        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Str.back) { finish() })
        val barTitle = text(name, Ty.titleLargeEmph, s.onSurface, 1).apply { alpha = 0f }
        bar.addView(barTitle, lp(0, WRAP, 1f))
        root.addView(bar)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }

        // Header: 112dp avatar, name, "Passkal account".
        col.addView(AvatarView(this, name, 112))
        col.addView(text(name, Ty.headlineSmallEmph, s.onSurface).apply { gravity = Gravity.CENTER },
            lp(WRAP, WRAP).apply { topMargin = dp(16) })
        col.addView(text(Str.passkalAccount, Ty.bodySmall, s.onSurfaceVariant), lp(WRAP, WRAP).apply { topMargin = dp(4) })

        // Stats: my channels.
        val mine = Demo.channels.count { it.owned }
        val stat = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(s.surfaceContainerHigh, dpf(28f))
            setPadding(dp(8), dp(14), dp(8), dp(14))
        }
        stat.addView(text(mine.toString(), Ty.titleMedium, s.onSurface).apply { style(Ty.titleMedium, s.onSurface, weight = 600) })
        stat.addView(text(Str.myChannels, Ty.labelMedium, s.onSurfaceVariant))
        val stats = row()
        stats.addView(stat, lp(0, WRAP, 1f))
        col.addView(stats, lp(MATCH, WRAP).apply { topMargin = dp(16); bottomMargin = dp(4) })

        // Info card.
        col.addView(sectionHeader(Str.info, s), lp(MATCH, WRAP))
        val info = card(s)
        info.addView(infoRow(s, name, Str.name, R.drawable.ic_person, s.primary, onClick = { copy(name) }))
        info.addView(cardDivider(s))
        info.addView(infoRow(s, PasskalKey.masked(key), Str.passkalKey, R.drawable.ic_vpn_key, s.tertiary, onClick = { copyKey(key) }))
        col.addView(info, lp(MATCH, WRAP))

        // Account card: log out.
        col.addView(sectionHeader(Str.account, s), lp(MATCH, WRAP))
        val acc = card(s)
        acc.addView(infoRow(s, Str.logOut, "", R.drawable.ic_logout, s.error, trailing = null, valueColor = s.error) {
            MgDialog.show(this, s, Str.logOutQuestion, Str.logOutBody, Str.logOut, Str.cancel) { logOut() }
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

    private fun copy(value: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("text", value))
        Toast.makeText(this, Str.copied, Toast.LENGTH_SHORT).show()
    }

    private fun copyKey(key: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Passkal key", key)
        if (Build.VERSION.SDK_INT >= 24) {
            clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        }
        cm.setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, Str.keyCopied, Toast.LENGTH_SHORT).show()
    }

    private fun logOut() {
        Session.logOut(this)
        Demo.reset()
        val i = Intent(this, LoginActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(i)
        finish()
    }
}
