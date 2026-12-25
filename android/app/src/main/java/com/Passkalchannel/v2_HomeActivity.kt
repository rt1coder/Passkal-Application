// Screen: home (v2). Pin / unpin channels from the selection bar (pinned move to the top with a
// smooth slide, newest pin first), mute / unmute, delete; tidy rows with a small photo preview.
package com.Passkalchannel

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class V2HomeActivity : BaseActivity() {
    private lateinit var barHost: FrameLayout
    private lateinit var bar: LinearLayout
    private lateinit var selBar: LinearLayout
    private lateinit var selCount: TextView
    private lateinit var pinButton: FrameLayout
    private lateinit var muteButton: FrameLayout
    private lateinit var brandTitle: TextView
    private lateinit var folderTitle: TextView
    private lateinit var searchButton: ImageView
    private lateinit var searchBox: FrameLayout
    private lateinit var searchInput: EditText
    private lateinit var clearButton: FrameLayout
    private lateinit var account: FrameLayout
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var empty: V2EmptyState
    private lateinit var fab: FabMenu
    private val rows = ArrayList<V2ChannelRow>()
    private val selected = LinkedHashSet<Long>()
    private var atTop = true
    private var barColor = 0
    private var query = ""
    private var accountShown = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Session.loggedIn(this)) {
            startActivity(Intent(this, V2LoginActivity::class.java))
            finish()
            return
        }
        Demo.load(this)
        ChannelPrefs.sync(this)
        barColor = s.surface
        setScreen(build(), s.surface, s.surface)
    }

    override fun onResume() {
        super.onResume()
        if (!::list.isInitialized) return
        if (!Session.loggedIn(this)) {
            startActivity(Intent(this, V2LoginActivity::class.java))
            finish()
            return
        }
        Demo.load(this)
        ChannelPrefs.sync(this)
        refreshAccount()
        render(animate = false)
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }

        barHost = FrameLayout(this)
        bar = topBar(s.surface)
        val titles = FrameLayout(this)
        brandTitle = text(Txt.passkalTitle, Ty.titleLargeEmph, s.onSurface, 1)
        folderTitle = text(Txt.allChats, Ty.titleLarge, s.onSurface, 1).apply { alpha = 0f }
        titles.addView(brandTitle, flp(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.START))
        titles.addView(folderTitle, flp(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.START))
        bar.addView(titles, lp(0, WRAP, 1f).apply { marginStart = dp(12) })
        val searchBtn = iconButton(R.drawable.ic_search, s.onSurfaceVariant, Txt.search) { toggleSearch() }
        searchButton = searchBtn.getChildAt(0) as ImageView
        bar.addView(searchBtn)
        account = FrameLayout(this).apply {
            background = ripple(s.onSurface, null, oval(Color.WHITE))
            isClickable = true
            contentDescription = Txt.profileTitle
            setOnClickListener { open(V2ProfileActivity::class.java) }
        }
        bar.addView(account, lp(dp(48), dp(48)))
        refreshAccount()
        barHost.addView(bar, flp(MATCH, dp(64)))

        selBar = topBar(s.surfaceContainer).apply { visibility = View.GONE }
        selBar.addView(iconButton(R.drawable.ic_close, s.onSurface, Txt.close) { clearSelection() })
        selCount = text("", Ty.titleLarge, s.onSurface, 1)
        selBar.addView(selCount, lp(0, WRAP, 1f))
        pinButton = iconButton(R.drawable.ic_push_pin, s.onSurfaceVariant, Txt.pin) { pinSelected() }
        muteButton = iconButton(R.drawable.ic_notifications_off, s.onSurfaceVariant, Txt.mute) { muteSelected() }
        selBar.addView(pinButton)
        selBar.addView(muteButton)
        selBar.addView(iconButton(R.drawable.ic_delete, s.onSurfaceVariant, Txt.delete) { askDeleteSelected() })
        barHost.addView(selBar, flp(MATCH, dp(64)))
        root.addView(barHost, lp(MATCH, dp(64)))

        searchBox = FrameLayout(this).apply { visibility = View.GONE }
        searchInput = EditText(this).apply {
            hint = Txt.searchChats
            style(Ty.bodyLarge, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            isSingleLine = true
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            background = rounded(s.surfaceContainerHigh, dpf(28f))
            setPaddingRelative(dp(20), 0, dp(52), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: Editable?) {
                    query = e?.toString().orEmpty()
                    clearButton.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                    render(animate = false)
                }
            })
        }
        searchBox.addView(searchInput, flp(MATCH, dp(56)).apply { setMargins(dp(12), dp(4), dp(12), dp(4)) })
        clearButton = iconButton(R.drawable.ic_close, s.onSurfaceVariant, Txt.close) { searchInput.setText("") }
        clearButton.visibility = View.GONE
        searchBox.addView(clearButton, flp(dp(48), dp(48), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(16) })
        root.addView(searchBox, lp(MATCH, WRAP))

        val content = FrameLayout(this)
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        list = column().apply { setPadding(0, 0, 0, dp(88)) }
        scroll.addView(list)
        scroll.viewTreeObserver.addOnScrollChangedListener { onScrolled(scroll.scrollY == 0) }
        content.addView(scroll, flp(MATCH, MATCH))
        empty = V2EmptyState(this, s).apply { visibility = View.GONE }
        content.addView(empty, flp(MATCH, WRAP, Gravity.CENTER))
        fab = FabMenu(this, s, listOf(FabItem(Txt.newChannel, R.drawable.ic_campaign) { open(V2ChannelEditActivity::class.java) }))
        content.addView(fab, flp(MATCH, MATCH))
        root.addView(content, lp(MATCH, 0, 1f))
        render(animate = false)
        return root
    }

    private fun refreshAccount() {
        if (!::account.isInitialized) return
        val name = Session.displayName(this)
        val photo = ProfileStore.photo(this)
        val keyNow = name + "|" + photo
        if (keyNow == accountShown) return
        accountShown = keyNow
        account.removeAllViews()
        account.addView(AvatarView(this, name, 32, photo), flp(dp(32), dp(32), Gravity.CENTER))
    }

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
        val show = if (top) brandTitle else folderTitle
        val hide = if (top) folderTitle else brandTitle
        hide.animate().alpha(0f).scaleX(0.98f).scaleY(0.98f).setDuration(120).start()
        show.scaleX = 0.98f
        show.scaleY = 0.98f
        show.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start()
    }

    private fun toggleSearch() {
        val open = searchBox.visibility != View.VISIBLE
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        searchButton.setImageResource(if (open) R.drawable.ic_close else R.drawable.ic_search)
        if (open) {
            searchBox.visibility = View.VISIBLE
            searchBox.alpha = 0f
            searchBox.translationY = -dpf(8f)
            searchBox.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            searchInput.requestFocus()
            imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        } else {
            searchInput.setText("")
            imm.hideSoftInputFromWindow(searchInput.windowToken, 0)
            searchBox.visibility = View.GONE
        }
    }

    /** Draws the list; with [animate] every row slides from where it was to its new place. */
    private fun render(animate: Boolean) {
        if (!::list.isInitialized || !::empty.isInitialized) return
        val before = HashMap<Long, Int>()
        if (animate) rows.forEach { before[it.channel.id] = it.top }
        list.removeAllViews()
        rows.clear()
        val key = SearchText.key(query)
        val shown = ChannelPrefs.sorted(this).filter {
            key.isEmpty() || SearchText.find(it.title, key).isNotEmpty() || it.username.lowercase(Locale.US).contains(key)
        }
        selected.retainAll(shown.map { it.id }.toSet())
        shown.forEach { ch ->
            val row = V2ChannelRow(this, s, ch, onClick = { onRowClick(ch) }, onLongClick = { onRowLongClick(ch) })
            row.setSelectedRow(ch.id in selected, animate = false)
            list.addView(row)
            rows.add(row)
        }
        if (shown.isEmpty()) empty.show(searching = key.isNotEmpty()) else empty.hide()
        updateSelectionBar()
        if (!animate) return
        list.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                list.viewTreeObserver.removeOnPreDrawListener(this)
                rows.forEach { r ->
                    val old = before[r.channel.id]
                    if (old == null) {
                        r.alpha = 0f
                        r.animate().alpha(1f).setDuration(200).start()
                        return@forEach
                    }
                    val d = old - r.top
                    if (d == 0) return@forEach
                    r.translationY = d.toFloat()
                    val up = d > 0
                    if (up) r.lift(true)
                    r.animate().translationY(0f).setDuration(380).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f))
                        .withEndAction { if (up) r.lift(false) }.start()
                }
                return true
            }
        })
    }

    /* ---------- selection: pin, mute, delete ---------- */

    private fun onRowClick(ch: Channel) {
        if (selected.isNotEmpty()) {
            toggle(ch)
        } else {
            ch.unread = 0
            open(V2ChannelActivity::class.java, ch.id)
        }
    }

    private fun onRowLongClick(ch: Channel) {
        if (fab.open) fab.close()
        performHaptic()
        toggle(ch)
    }

    private fun performHaptic() {
        window.decorView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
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

    private fun chosen(): List<Channel> = Demo.channels.filter { it.id in selected }

    private fun updateSelectionBar() {
        val on = selected.isNotEmpty()
        selCount.text = String.format(Locale.US, Txt.selectedCount, selected.size)
        val picked = chosen()
        val allPinned = picked.isNotEmpty() && picked.all { ChannelPrefs.pinned(this, it) }
        val allMuted = picked.isNotEmpty() && picked.all { it.muted }
        (pinButton.getChildAt(0) as ImageView).setImageResource(if (allPinned) R.drawable.ic_unpin else R.drawable.ic_push_pin)
        pinButton.contentDescription = if (allPinned) Txt.unpin else Txt.pin
        (muteButton.getChildAt(0) as ImageView).setImageResource(if (allMuted) R.drawable.ic_notifications else R.drawable.ic_notifications_off)
        muteButton.contentDescription = if (allMuted) Txt.unmute else Txt.mute
        if (on == (selBar.visibility == View.VISIBLE)) return
        if (on) {
            selBar.alpha = 0f
            selBar.visibility = View.VISIBLE
            selBar.fadeTo(1f, 150)
            window.statusBarColor = s.surfaceContainer
            fab.close()
            fab.animate().alpha(0f).setDuration(150).withEndAction { fab.visibility = View.INVISIBLE }.start()
        } else {
            selBar.animate().alpha(0f).setDuration(120).withEndAction { selBar.visibility = View.GONE }.start()
            window.statusBarColor = barColor
            fab.visibility = View.VISIBLE
            fab.animate().alpha(1f).setDuration(150).start()
        }
    }

    private fun pinSelected() {
        val picked = chosen()
        if (picked.isEmpty()) return
        val unpin = picked.all { ChannelPrefs.pinned(this, it) }
        // Pin in list order, so the first selected ends on top.
        picked.reversed().forEach { ChannelPrefs.setPinned(this, it, !unpin) }
        selected.clear()
        rows.forEach { it.setSelectedRow(false, animate = true) }
        updateSelectionBar()
        list.postDelayed({ render(animate = true) }, 120)
        snack(if (unpin) Txt.unpinned else Txt.pinned)
    }

    private fun muteSelected() {
        val picked = chosen()
        if (picked.isEmpty()) return
        val unmute = picked.all { it.muted }
        picked.forEach { ChannelPrefs.setMuted(this, it, !unmute) }
        selected.clear()
        render(animate = false)
    }

    private fun askDeleteSelected() {
        val picked = chosen()
        if (picked.isEmpty()) return
        val title = if (picked.size == 1) Txt.deleteChannelTitle else String.format(Locale.US, Txt.deleteChannelsTitle, picked.size)
        val body = if (picked.all { !it.owned }) Txt.deleteDemoBody else Txt.deleteChannelBody
        MgDialog.show(this, s, title, body, Txt.delete, Txt.cancel) {
            rows.filter { it.channel.id in selected }.forEach { row ->
                row.animate().alpha(0f).translationX(row.width * (if (rtl) -0.15f else 0.15f)).setDuration(180).start()
            }
            list.postDelayed({
                picked.forEach { Demo.delete(this, it) }
                selected.clear()
                render(animate = true)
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

/** One channel row: 56dp avatar, name + marks, preview (tiny picture), time, unread badge or pin. */
class V2ChannelRow(
    ctx: BaseActivity,
    private val s: Mg,
    val channel: Channel,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) : LinearLayout(ctx) {
    private val avatar = AvatarView(ctx, channel.title, 56, channel.photoPath)
    private var selectedNow = false
    private var lifted = false

    init {
        val ch = channel
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LayoutParams(MATCH, WRAP).apply { setMargins(ctx.dp(8), ctx.dp(2), ctx.dp(8), ctx.dp(2)) }
        minimumHeight = ctx.dp(72 - 4)
        background = rippleRound(s.onSurface, ctx.dpf(16f))
        setPadding(ctx.dp(8), ctx.dp(6), ctx.dp(8), ctx.dp(6))
        isClickable = true
        setOnClickListener { onClick() }
        setOnLongClickListener {
            onLongClick()
            true
        }
        addView(avatar)
        addView(View(ctx), LayoutParams(ctx.dp(12), 1))

        val pinned = ChannelPrefs.pinned(ctx, ch)
        val loud = ch.unread > 0 && !ch.muted
        val middle = ctx.column()
        val title = ctx.text(ch.title, if (loud) Ty.titleMediumEmph else Ty.titleMedium, s.onSurface, 1)
        val marks = ArrayList<View>()
        if (ch.verified) marks.add(OfficialBadge(ctx).apply { layoutParams = LinearLayout.LayoutParams(ctx.dp(16), ctx.dp(16)); translationY = -ctx.dpf(3f) })
        if (ch.muted) marks.add(ctx.icon(R.drawable.ic_notifications_off, s.onSurfaceVariant, 16).apply { translationY = -ctx.dpf(3f) })
        middle.addView(TitleRow(ctx, title, marks, ctx.dp(4)).apply { minimumHeight = ctx.dp(24) }, LayoutParams(MATCH, WRAP))

        val bodyColor = if (loud) s.onSurface else s.onSurfaceVariant
        val preview = ctx.row().apply { minimumHeight = ctx.dp(20) }
        val post = ch.last
        val pic = post?.let { DemoMedia.asset(ch, it)?.let { a -> PhotoSource.asset(a) } ?: it.imagePath?.let { p -> PhotoSource.file(p) } }
        if (pic != null) {
            val thumb = RoundedImageView(ctx)
            val r = ctx.dpf(4f)
            thumb.setCorners(r, r, r, r)
            thumb.setBitmap(pic.load(ctx, ctx.dp(40)))
            preview.addView(thumb, LayoutParams(ctx.dp(20), ctx.dp(20)).apply { marginEnd = ctx.dp(6) })
        }
        val plain = post?.let { RichText.plain(DemoText.of(ch, it)) }.orEmpty()
        val previewText = when {
            post == null -> Txt.channelCreated
            plain.isNotBlank() -> plain
            pic != null -> Txt.photo
            else -> ""
        }.replace('\n', ' ')
        preview.addView(ctx.text(previewText, Ty.bodyMedium, bodyColor, 1).apply { textDirection = View.TEXT_DIRECTION_LOCALE }, LayoutParams(0, WRAP, 1f))
        middle.addView(preview, LayoutParams(MATCH, WRAP).apply { topMargin = ctx.dp(2) })
        addView(middle, LayoutParams(0, WRAP, 1f))
        addView(View(ctx), LayoutParams(ctx.dp(8), 1))

        val trailing = ctx.column().apply { gravity = Gravity.END }
        trailing.addView(ctx.text(Fmt2.chatTime(ch.lastDate), Ty.labelSmall, if (loud) s.primary else s.onSurfaceVariant, 1),
            LayoutParams(WRAP, WRAP).apply { gravity = Gravity.END })
        if (ch.unread > 0) {
            val label = if (ch.unread > 999) "999+" else ch.unread.toString()
            val badge = ctx.text(label, Ty.labelMedium, if (ch.muted) s.onSurfaceVariant else s.onPrimary).apply {
                gravity = Gravity.CENTER
                background = rounded(if (ch.muted) s.surfaceVariant else s.primary, ctx.dpf(100f))
                setPadding(ctx.dp(7), ctx.dp(2), ctx.dp(7), ctx.dp(2))
                minWidth = ctx.dp(20)
            }
            trailing.addView(badge, LayoutParams(WRAP, WRAP).apply {
                gravity = Gravity.END
                topMargin = ctx.dp(6)
            })
        } else if (pinned) {
            trailing.addView(ctx.icon(R.drawable.ic_push_pin, s.onSurfaceVariant, 18).apply { rotation = 45f },
                LayoutParams(ctx.dp(18), ctx.dp(18)).apply {
                    gravity = Gravity.END
                    topMargin = ctx.dp(6)
                })
        }
        addView(trailing, LayoutParams(WRAP, WRAP))
    }

    fun setSelectedRow(value: Boolean, animate: Boolean) {
        if (value == selectedNow && animate) return
        selectedNow = value
        paint()
        avatar.setChecked(value, s.primary, if (value) s.surfaceContainerHighest else s.surface, animate)
    }

    /** While moving to the top, the row gets a background and floats above the others. */
    fun lift(on: Boolean) {
        lifted = on
        translationZ = if (on) context.dpf(3f) else 0f
        paint()
    }

    private fun paint() {
        val r = context.dpf(16f)
        background = when {
            selectedNow -> rippleRound(s.onSurface, r, s.surfaceContainerHighest)
            lifted -> rippleRound(s.onSurface, r, s.surfaceContainer)
            else -> rippleRound(s.onSurface, r)
        }
    }
}

/** Home empty state: 96dp badge with a springy entrance, title and body. */
class V2EmptyState(ctx: Context, private val s: Mg) : LinearLayout(ctx) {
    private val badge = FrameLayout(ctx)
    private val badgeIcon = ImageView(ctx)
    private val texts = ctx.column()
    private val title = ctx.text("", Ty.titleMedium, s.onSurface)
    private val body = ctx.text("", Ty.bodyMedium, s.onSurfaceVariant)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(ctx.dp(32), ctx.dp(24), ctx.dp(32), ctx.dp(24))
        badge.background = rounded(s.secondaryContainer, ctx.dpf(32f))
        badgeIcon.imageTintList = ColorStateList.valueOf(s.onSecondaryContainer)
        badge.addView(badgeIcon, flp(ctx.dp(40), ctx.dp(40), Gravity.CENTER))
        addView(badge, lp(ctx.dp(96), ctx.dp(96)))
        texts.gravity = Gravity.CENTER_HORIZONTAL
        title.gravity = Gravity.CENTER
        body.gravity = Gravity.CENTER
        texts.addView(title, lp(WRAP, WRAP))
        texts.addView(body, lp(WRAP, WRAP).apply { topMargin = ctx.dp(6) })
        addView(texts, lp(MATCH, WRAP).apply { topMargin = ctx.dp(20) })
    }

    fun show(searching: Boolean) {
        badgeIcon.setImageResource(if (searching) R.drawable.ic_search_off else R.drawable.ic_forum)
        title.text = if (searching) Txt.searchEmptyTitle else Txt.emptyTitle
        body.text = if (searching) Txt.searchEmptyBody else Txt.emptyBody
        val wasVisible = visibility == View.VISIBLE
        visibility = View.VISIBLE
        if (wasVisible) return
        badge.scaleX = 0.82f
        badge.scaleY = 0.82f
        badge.alpha = 0f
        badge.animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(OvershootInterpolator(2.2f)).start()
        badge.fadeTo(1f, 180)
        texts.alpha = 0f
        texts.translationY = context.dpf(14f)
        texts.animate().translationY(0f).setStartDelay(60).setDuration(320).setInterpolator(OvershootInterpolator(1.4f)).start()
        texts.fadeTo(1f, 220, 60)
    }

    fun hide() {
        visibility = View.GONE
    }
}
