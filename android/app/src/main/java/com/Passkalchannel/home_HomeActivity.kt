// Screen: home (Monogram chat list). Channels, search, selection + delete, FAB -> New channel, avatar -> profile.
package com.Passkalchannel

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale

class HomeActivity : AppCompatActivity() {

    private lateinit var s: Mg
    private lateinit var barHost: FrameLayout
    private lateinit var bar: LinearLayout
    private lateinit var selBar: LinearLayout
    private lateinit var selCount: TextView
    private lateinit var brandTitle: TextView
    private lateinit var folderTitle: TextView
    private lateinit var searchButton: ImageView
    private lateinit var searchBox: FrameLayout
    private lateinit var searchInput: EditText
    private lateinit var clearButton: FrameLayout
    private lateinit var account: FrameLayout
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var content: FrameLayout
    private lateinit var empty: EmptyState
    private lateinit var fab: FabMenu
    private val rows = mutableListOf<ChannelRow>()
    private val selected = mutableSetOf<Long>()
    private var atTop = true
    private var barColor = 0
    private var query = ""
    private var accountShown = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        if (!Session.loggedIn(this)) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        Demo.load(this)
        s = Mg.of(this)
        barColor = s.surface
        window.setBackgroundDrawable(ColorDrawable(s.surface))
        systemBars(s, s.surface, s.surface)
        setContentView(build())
    }

    override fun onResume() {
        super.onResume()
        if (!::list.isInitialized) return
        if (!Session.loggedIn(this)) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        refreshAccount()
        render()
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }

        // Two bars in one place: the normal bar and the selection bar (cross-fade).
        barHost = FrameLayout(this)
        bar = topBar(s.surface)
        val titles = FrameLayout(this)
        brandTitle = text(Str.brand, Ty.titleLargeEmph, s.onSurface, 1)
        folderTitle = text(Str.allChats, Ty.titleLarge, s.onSurface, 1).apply { alpha = 0f }
        titles.addView(brandTitle, flp(WRAP, WRAP, Gravity.CENTER_VERTICAL))
        titles.addView(folderTitle, flp(WRAP, WRAP, Gravity.CENTER_VERTICAL))
        bar.addView(titles, lp(0, WRAP, 1f).apply { marginStart = dp(12) })
        val searchBtn = iconButton(R.drawable.ic_search, s.onSurfaceVariant, Str.search) { toggleSearch() }
        searchButton = searchBtn.getChildAt(0) as ImageView
        bar.addView(searchBtn)
        // Account avatar (32dp inside a 48dp target) -> my profile.
        account = FrameLayout(this).apply {
            background = ripple(s.onSurface, null, oval(Color.WHITE))
            isClickable = true
            contentDescription = Str.profileTitle
            setOnClickListener { startActivity(Intent(this@HomeActivity, ProfileActivity::class.java)) }
        }
        bar.addView(account, lp(dp(48), dp(48)))
        refreshAccount()
        barHost.addView(bar, flp(MATCH, dp(64)))

        selBar = topBar(s.surfaceContainer).apply { visibility = View.GONE }
        selBar.addView(iconButton(R.drawable.ic_close, s.onSurface, Str.close) { clearSelection() })
        selCount = text("", Ty.titleLarge, s.onSurface, 1)
        selBar.addView(selCount, lp(0, WRAP, 1f))
        selBar.addView(iconButton(R.drawable.ic_delete, s.onSurfaceVariant, Str.delete) { askDeleteSelected() })
        barHost.addView(selBar, flp(MATCH, dp(64)))
        root.addView(barHost, lp(MATCH, dp(64)))

        // Search field (core/ui SearchField): filled, 28dp corners, no indicator.
        searchBox = FrameLayout(this).apply { visibility = View.GONE }
        searchInput = EditText(this).apply {
            hint = Str.searchChats
            style(Ty.bodyLarge, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            isSingleLine = true
            background = rounded(s.surfaceContainerHigh, dpf(28f))
            setPadding(dp(16), 0, dp(52), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: Editable?) {
                    query = e?.toString().orEmpty()
                    clearButton.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                    render()
                }
            })
        }
        searchBox.addView(searchInput, flp(MATCH, dp(56)).apply { setMargins(dp(12), dp(4), dp(12), dp(4)) })
        clearButton = iconButton(R.drawable.ic_close, s.onSurfaceVariant, Str.close) { searchInput.setText("") }
        clearButton.visibility = View.GONE
        searchBox.addView(clearButton, flp(dp(48), dp(48), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = dp(16)
        })
        root.addView(searchBox, lp(MATCH, WRAP))

        // Content: list (or empty state) with the FAB menu and snackbars on top.
        content = FrameLayout(this)
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        list = column().apply { setPadding(0, 0, 0, dp(88)) }
        scroll.addView(list)
        scroll.viewTreeObserver.addOnScrollChangedListener { onScrolled(scroll.scrollY == 0) }
        content.addView(scroll, flp(MATCH, MATCH))
        empty = EmptyState(this, s).apply { visibility = View.GONE }
        content.addView(empty, flp(MATCH, WRAP, Gravity.CENTER))
        fab = FabMenu(this, s, listOf(
            FabItem(Str.newChannel, R.drawable.ic_campaign) {
                startActivity(Intent(this, ChannelEditActivity::class.java))
            },
        ))
        content.addView(fab, flp(MATCH, MATCH))
        root.addView(content, lp(MATCH, 0, 1f))
        return root
    }

    private fun refreshAccount() {
        if (!::account.isInitialized) return
        val name = Session.displayName(this)
        if (name == accountShown) return
        accountShown = name
        account.removeAllViews()
        account.addView(AvatarView(this, name, 32), flp(dp(32), dp(32), Gravity.CENTER))
    }

    /** Pinned bar: at the top it shows the brand, once scrolled the folder on surfaceContainer. */
    private fun onScrolled(top: Boolean) {
        if (top == atTop) return
        atTop = top
        val to = if (top) s.surface else s.surfaceContainer
        ValueAnimator.ofObject(ArgbEvaluator(), barColor, to).apply {
            duration = 200
            addUpdateListener {
                barColor = it.animatedValue as Int
                bar.setBackgroundColor(barColor)
                if (selected.isEmpty()) window.statusBarColor = barColor
            }
            start()
        }
        swap(if (top) brandTitle else folderTitle, if (top) folderTitle else brandTitle)
    }

    private fun swap(show: View, hide: View) {
        hide.animate().alpha(0f).scaleX(0.98f).scaleY(0.98f).setDuration(120).start()
        show.scaleX = 0.98f
        show.scaleY = 0.98f
        show.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start()
    }

    private fun toggleSearch() {
        val open = searchBox.visibility != View.VISIBLE
        searchBox.visibility = if (open) View.VISIBLE else View.GONE
        searchButton.setImageResource(if (open) R.drawable.ic_close else R.drawable.ic_search)
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (open) {
            searchInput.requestFocus()
            imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        } else {
            searchInput.setText("")
            imm.hideSoftInputFromWindow(searchInput.windowToken, 0)
        }
    }

    private fun render() {
        if (!::list.isInitialized || !::empty.isInitialized) return
        list.removeAllViews()
        rows.clear()
        val q = query.trim()
        val shown = Demo.sorted()
            .filter { q.isEmpty() || it.title.contains(q, ignoreCase = true) || it.username.contains(q, ignoreCase = true) }
        selected.retainAll(shown.map { it.id }.toSet())
        shown.forEach { ch ->
            val row = ChannelRow(this, s, ch, onClick = { onRowClick(ch) }, onLongClick = { onRowLongClick(ch) })
            row.setSelectedRow(ch.id in selected, animate = false)
            list.addView(row)
            rows += row
        }
        if (shown.isEmpty()) empty.show(searching = q.isNotEmpty()) else empty.hide()
        updateSelectionBar()
    }

    /* ---------- selection (long press) + delete ---------- */

    private fun onRowClick(ch: Channel) {
        if (selected.isNotEmpty()) {
            toggle(ch)
        } else {
            ch.unread = 0
            startActivity(Intent(this, ChannelActivity::class.java).putExtra("id", ch.id))
        }
    }

    private fun onRowLongClick(ch: Channel) {
        if (fab.open) fab.close()
        toggle(ch)
    }

    private fun toggle(ch: Channel) {
        if (!selected.remove(ch.id)) selected.add(ch.id)
        rows.firstOrNull { it.channel === ch }?.setSelectedRow(ch.id in selected, animate = true)
        updateSelectionBar()
    }

    private fun clearSelection() {
        selected.clear()
        rows.forEach { it.setSelectedRow(false, animate = true) }
        updateSelectionBar()
    }

    private fun updateSelectionBar() {
        val on = selected.isNotEmpty()
        selCount.text = String.format(Locale.getDefault(), Str.selectedCount, selected.size)
        if (on == (selBar.visibility == View.VISIBLE)) return
        if (on) {
            selBar.alpha = 0f
            selBar.visibility = View.VISIBLE
            selBar.fadeTo(1f, 150)
            window.statusBarColor = s.surfaceContainer
        } else {
            selBar.animate().alpha(0f).setDuration(120).withEndAction { selBar.visibility = View.GONE }.start()
            window.statusBarColor = barColor
        }
        // The FAB steps aside while selecting.
        if (on) {
            fab.close()
            fab.animate().alpha(0f).setDuration(150).withEndAction { fab.visibility = View.INVISIBLE }.start()
        } else {
            fab.visibility = View.VISIBLE
            fab.animate().alpha(1f).setDuration(150).start()
        }
    }

    private fun askDeleteSelected() {
        val chosen = Demo.channels.filter { it.id in selected }
        if (chosen.isEmpty()) return
        val title = if (chosen.size == 1) Str.deleteChannelTitle
        else String.format(Locale.getDefault(), Str.deleteChannelsTitle, chosen.size)
        val body = if (chosen.all { !it.owned }) Str.deleteDemoBody else Str.deleteChannelBody
        MgDialog.show(this, s, title, body, Str.delete, Str.cancel) {
            val gone = rows.filter { it.channel.id in selected }
            gone.forEach { row ->
                row.animate().alpha(0f).translationX(row.width * 0.15f).setDuration(180).start()
            }
            list.postDelayed({
                chosen.forEach { Demo.delete(this, it) }
                selected.clear()
                render()
            }, 200)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            selected.isNotEmpty() -> clearSelection()
            fab.open -> fab.close()
            searchBox.visibility == View.VISIBLE -> toggleSearch()
            else -> super.onBackPressed()
        }
    }
}
