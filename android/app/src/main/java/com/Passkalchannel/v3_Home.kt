// Home v3: same list, pin / mute / delete and smooth moves; it opens the v3 channel, new-channel
// and profile screens, and its snackbars can be swiped away.
package com.Passkalchannel

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class V3HomeActivity : V3Activity() {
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
    /** Channels anywhere on Passkal for the current search (from the server). */
    private var globalFound: List<Channel> = emptyList()
    private var globalFor = ""
    private val globalHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var globalAsk: Runnable? = null
    private lateinit var clearButton: FrameLayout
    private lateinit var account: FrameLayout
    private var lockBtn: View? = null
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var empty: V2EmptyState
    private lateinit var fab: FabMenu
    private val rows = ArrayList<V3ChannelRow>()
    private val selected = LinkedHashSet<Long>()
    private var atTop = true
    private var barColor = 0
    private var query = ""
    private var accountShown = ""

    private val storiesHeard: () -> Unit = { if (!isFinishing && query.isBlank()) render(animate = false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Session.loggedIn(this)) {
            startActivity(Intent(this, V3LoginActivity::class.java))
            finish()
            return
        }
        Demo.load(this)
        ChannelPrefs.sync(this)
        barColor = s.surface
        setScreen(build(), s.surface, s.surface)
        Push12.start(this)
        Push12.askPermission(this)
        openFromNotification(intent)
        LockGate.onUnlock(openLinkHook)
    }

    // A channel link from outside (another app, the website): opens once the app is unlocked.
    private val openLinkHook: () -> Unit = { if (!isFinishing) list.post { openPendingLink() } }

    private fun openPendingLink() {
        if (LockState.on(this) && LockGate.locked) return
        PendingLink.take()?.let { if (it.startsWith("p:")) PostLinks.open(this, it.removePrefix("p:")) else InternalLink.openPart(this, it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFromNotification(intent)
    }

    /** Tapped a notification: straight to that channel (if it is in the list). */
    private fun openFromNotification(i: Intent?) {
        val id = i?.getLongExtra(Push12.EXTRA_OPEN, 0L) ?: 0L
        if (id <= 0) return
        i?.removeExtra(Push12.EXTRA_OPEN)
        if (Demo.channels.any { it.id == id }) open(V3ChannelActivity::class.java, id)
    }

    override fun onResume() {
        super.onResume()
        if (!::list.isInitialized) return
        if (!Session.loggedIn(this)) {
            startActivity(Intent(this, V3LoginActivity::class.java))
            finish()
            return
        }
        Demo.load(this)
        ChannelPrefs.sync(this)
        refreshAccount()
        lockBtn?.visibility = if (LockState.on(this)) View.VISIBLE else View.GONE
        Push12.start(this)
        render(animate = false)
        PendingNote.take()?.let { msg -> list.post { note(msg) } }
        list.post { openPendingLink() }
        Cloud.onChange = { if (!isFinishing) render(animate = false) }
        Cloud.sync(this) { changed -> if (changed && !isFinishing) render(animate = true) }
        StoriesBar.listen(storiesHeard)
        StoriesBar.warm(this)
        // New posts in your channels: the numbers update every 20 s while the list is open.
        homeHandler.removeCallbacks(homeLoop)
        homeHandler.postDelayed(homeLoop, 20_000L)
    }

    override fun onPause() {
        super.onPause()
        homeHandler.removeCallbacks(homeLoop)
    }

    private val homeHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val homeLoop = object : Runnable {
        override fun run() {
            if (isFinishing) return
            Cloud.sync(this@V3HomeActivity, force = true) { changed -> if (changed && !isFinishing && query.isBlank()) render(animate = false) }
            homeHandler.postDelayed(this, 20_000L)
        }
    }

    /** Search on the server too (public channels of everyone), once typing stops (or Enter), never per letter. */
    private var photoRender: Runnable? = null

    private fun askGlobal(now: Boolean = false) {
        globalAsk?.let { globalHandler.removeCallbacks(it) }
        val q = query.trim()
        if (!Backend.REMOTE || !SearchDebounce.ready(q)) {
            if (globalFound.isNotEmpty()) {
                globalFound = emptyList()
                render(animate = false)
            }
            return
        }
        val r = Runnable {
            if (Cloud.looksLikeInvite(q)) {
                // A private channel's invite link pasted into search.
                Cloud.openInvite(this, q) { found, err ->
                    if (isFinishing || query.trim() != q) return@openInvite
                    globalFor = q
                    globalFound = listOfNotNull(found)
                    if (found == null && err == "not_found") errorNote(Tx6.inviteNotFound)
                    if (found == null && err == "channel_banned") BannedSheet(this, ChBan.lastTitle).show()
                    render(animate = false)
                }
            } else {
                // passkal/name (a channel's link) searches for that name.
                val ask = q.replace(Regex("^(?:(?:https?://)?(?:www\\.)?passkal(?:\\.com)?/|(?:https?://)?passkalcom\\.web\\.app/c/|passkal://c/)@?", RegexOption.IGNORE_CASE), "")
                SearchCache.search(this, ask, onPhoto = {
                    if (!isFinishing && query.trim() == q) {
                        photoRender?.let { globalHandler.removeCallbacks(it) }
                        val pr = Runnable { if (!isFinishing && query.trim() == q) render(animate = false) }
                        photoRender = pr
                        globalHandler.postDelayed(pr, 350L)
                    }
                }) { found ->
                    if (isFinishing || query.trim() != q) return@search
                    val same = globalFor == q && globalFound.map { it.id } == found.map { it.id }
                    globalFor = q
                    globalFound = found
                    if (!same) render(animate = false)
                }
            }
        }
        globalAsk = r
        val hit = !Cloud.looksLikeInvite(q) && SearchCache.cached(this, q) != null
        globalHandler.postDelayed(r, if (now || hit) 0L else SearchDebounce.PAUSE_MS)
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
        lockBtn = lockButton().apply { visibility = if (LockState.on(this@V3HomeActivity)) View.VISIBLE else View.GONE }
        bar.addView(lockBtn, lp(dp(48), dp(48)))
        val searchBtn = iconButton(R.drawable.ic_search, s.onSurfaceVariant, Txt.search) { toggleSearch() }
        searchButton = searchBtn.getChildAt(0) as ImageView
        bar.addView(searchBtn)
        account = FrameLayout(this).apply {
            background = ripple(s.onSurface, null, oval(Color.WHITE))
            isClickable = true
            contentDescription = Txt.profileTitle
            setOnClickListener { open(V3ProfileActivity::class.java) }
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
            filters = arrayOf(android.text.InputFilter.LengthFilter(Rules6.SEARCH_MAX))
            style(Ty.bodyLarge, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            isSingleLine = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, id, _ ->
                if (id == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                    askGlobal(now = true)
                    true
                } else false
            }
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
                    askGlobal()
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
        fab = FabMenu(this, s, listOf(FabItem(Txt.newChannel, R.drawable.ic_campaign) {
            if (Demo.channels.count { it.owned } >= Rules6.CHANNELS_PER_ACCOUNT) errorNote(Tx6.channelLimit)
            else open(V3ChannelEditActivity::class.java)
        }))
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
        // Search: Arabic + English names, @usernames and the word book, best match first.
        // v42: the Passkal channel can be deleted from the list; it comes back with its next post
        // (still muted if it was muted: it comes back silently).
        val offGone = OfficialHide.at(this)
        val all = ChannelPrefs.sorted(this).filter { !(it.official && offGone > 0L && it.lastAt <= offGone) }
        val shown = if (query.isBlank()) all else ChannelSearch.rank(this, all, query)
        selected.retainAll(shown.map { it.id }.toSet())
        val searchingNow = query.isNotBlank()
        // v36: the stories row (joined channels with a story now) above the list, as in Telegram.
        if (!searchingNow) StoriesBar.view(this, s)?.let { list.addView(it, lp(MATCH, WRAP)) }
        if (searchingNow && shown.isNotEmpty()) list.addView(sectionHeader(Tx6.searchYours, s).apply { setPadding(dp(16), dp(12), dp(16), dp(6)) }, lp(MATCH, WRAP))
        shown.forEach { ch ->
            val row = V3ChannelRow(this, s, ch, onClick = { onRowClick(ch) }, onLongClick = { onRowLongClick(ch) },
                onPeek = { if (selected.isEmpty()) ChannelPeek.show(this, ch) else onRowLongClick(ch) })
            row.setSelectedRow(ch.id in selected, animate = false)
            if (searchingNow) row.highlight(query, s.primary)
            list.addView(row)
            rows.add(row)
        }
        // Channels found on the server that aren't in your list yet.
        val extra = if (query.isBlank() || globalFor != query.trim()) emptyList() else globalFound.filter { g -> shown.none { it.id == g.id } }
        if (extra.isNotEmpty()) {
            list.addView(sectionHeader(Tx6.searchGlobal, s).apply { setPadding(dp(16), dp(16), dp(16), dp(8)) }, lp(MATCH, WRAP))
            extra.forEachIndexed { i, found ->
                val row = V3ChannelRow(this, s, found, onClick = {
                    val ch = Cloud.openable(this, found)
                    ChannelGate.open(this, ch)
                }, onLongClick = {})
                row.highlight(query, s.primary)
                list.addView(row)
                row.alpha = 0f
                row.translationY = dpf(8f)
                row.animate().alpha(1f).translationY(0f).setStartDelay(i * 40L).setDuration(220).start()
            }
        }
        val waiting = Backend.REMOTE && SearchDebounce.ready(query) && globalFor != query.trim()
        if (waiting) {
            list.addView(sectionHeader(Tx6.searchGlobal, s).apply { setPadding(dp(16), dp(16), dp(16), dp(8)) }, lp(MATCH, WRAP))
            repeat(3) { list.addView(Skeleton.row(this, s), lp(MATCH, WRAP)) }
        }
        val fresh = shown.isEmpty() && query.isBlank() && Backend.REMOTE && !Cloud.listSynced && Session.loggedIn(this)
        if (fresh) repeat(7) { list.addView(Skeleton.row(this, s), lp(MATCH, WRAP)) }
        if (shown.isEmpty() && extra.isEmpty() && !waiting && !fresh) empty.show(searching = query.isNotBlank()) else empty.hide()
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
            open(V3ChannelActivity::class.java, ch.id)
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
        if (!unpin) {
            val adding = picked.count { !ChannelPrefs.pinned(this, it) }
            if (ChannelPrefs.pinnedCount(this) + adding > Rules6.PINS_MAX) {
                errorNote(Tx6.pinLimit)
                return
            }
        }
        // Pin in list order, so the first selected ends on top.
        picked.reversed().forEach { ChannelPrefs.setPinned(this, it, !unpin) }
        selected.clear()
        rows.forEach { it.setSelectedRow(false, animate = true) }
        updateSelectionBar()
        list.postDelayed({ render(animate = true) }, 120)
        note(if (unpin) Txt.unpinned else Txt.pinned)
    }

    private fun muteSelected() {
        val picked = chosen()
        if (picked.isEmpty()) return
        val unmute = picked.all { it.muted }
        picked.forEach { ChannelPrefs.setMuted(this, it, !unmute) }
        selected.clear()
        render(animate = false)
    }

    /**
     * Delete from the list: your channels are deleted for good (on the server, for everyone, after a
     * strong warning); other people's are left; deleted ones are dropped; the Passkal channel stays.
     */
    private fun askDeleteSelected() {
        if (chosen().any { it.official }) chosen().filter { it.official }.forEach { OfficialHide.hide(this, it) }
        val picked = chosen().filter { !it.official }
        if (picked.isEmpty()) {
            render(animate = true)
            clearSelection()
            return
        }
        val mine = picked.filter { it.owned && it.removed.isEmpty() }
        val title = if (picked.size == 1) (if (mine.isNotEmpty()) Tx6.deleteOwnTitle else Txt.deleteChannelTitle)
        else String.format(Locale.US, Txt.deleteChannelsTitle, picked.size)
        val body = if (mine.isNotEmpty()) Tx6.deleteOwnBody else Txt.deleteDemoBody
        MgDialog.show(this, s, title, body, if (mine.isNotEmpty()) Tx6.deleteForever else Txt.delete, Txt.cancel) {
            rows.filter { it.channel.id in selected }.forEach { row ->
                row.animate().alpha(0f).translationX(row.width * (if (rtl3) -0.15f else 0.15f)).setDuration(180).start()
            }
            list.postDelayed({
                picked.forEach { ch ->
                    when {
                        ch.removed.isNotEmpty() -> Cloud.removeFromList(this, ch)
                        ch.owned && ch.cloud && Backend.REMOTE -> Cloud.delete(this, ch) { err ->
                            if (err != null) {
                                errorNote(Cloud.message(err))
                                render(animate = false)
                            } else {
                                Demo.delete(this, ch)
                                render(animate = true)
                            }
                        }
                        ch.cloud && !ch.owned -> {
                            ChannelPrefs.setJoined(this, ch, false)
                            Cloud.forget(this, ch)
                        }
                        else -> Demo.delete(this, ch)
                    }
                }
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

/** One channel row (v3: times with 0-9 digits, standard-Arabic demo texts): 56dp avatar, name + marks, preview (tiny picture), time, unread badge or pin. */
class V3ChannelRow(
    ctx: BaseActivity,
    private val s: Mg,
    val channel: Channel,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /** v35: hold the picture → a look at the channel (Telegram's peek). */
    onPeek: (() -> Unit)? = null,
) : LinearLayout(ctx) {
    private val avatar = AvatarView(ctx, channel.title, 56, channel.photoPath).apply {
        if (onPeek != null) {
            isClickable = true
            setOnClickListener { onClick() }
            setOnLongClickListener { onPeek(); true }
        }
    }
    private var titleView: android.widget.TextView? = null

    /** Search: the typed words light up in the name (أ/إ/آ = ا, ة = ه, ى = ي, any case). */
    fun highlight(query: String, color: Int) {
        val tv = titleView ?: return
        val text = tv.text?.toString() ?: return
        val words = SearchNorm.norm(query).removePrefix("@").split(' ').filter { it.length >= 2 }
        if (words.isEmpty()) return
        val sp = android.text.SpannableString(text)
        var any = false
        for (w in words) {
            val pattern = StringBuilder()
            for (c in w) pattern.append(when (c) {
                'ا' -> "[اأإآٱ]"
                'ه' -> "[هة]"
                'ي' -> "[يىئ]"
                'و' -> "[وؤ]"
                else -> Regex.escape(c.toString())
            }).append("[\\u064B-\\u0652\\u0640]*")
            val m = try { Regex(pattern.toString(), RegexOption.IGNORE_CASE).find(text) } catch (e: Throwable) { null } ?: continue
            sp.setSpan(android.text.style.ForegroundColorSpan(color), m.range.first, m.range.last + 1, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), m.range.first, m.range.last + 1, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            any = true
        }
        if (any) tv.text = sp
    }
    /** A deleted channel: grey round sign over the picture (hidden while the row is selected). */
    private val removedMark: View? = if (channel.removed.isNotEmpty()) ctx.removedAvatar(s, channel.removed, 56) else null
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
        if (removedMark != null) {
            val holder = FrameLayout(ctx)
            holder.addView(avatar, FrameLayout.LayoutParams(ctx.dp(56), ctx.dp(56)))
            holder.addView(removedMark, FrameLayout.LayoutParams(ctx.dp(56), ctx.dp(56)))
            addView(holder, LayoutParams(ctx.dp(56), ctx.dp(56)))
        } else {
            addView(avatar)
        }
        addView(View(ctx), LayoutParams(ctx.dp(12), 1))

        val pinned = ChannelPrefs.pinned(ctx, ch)
        val loud = ch.unread > 0 && !ch.muted
        val middle = ctx.column()
        val gone = ch.removed.isNotEmpty()
        val title = ctx.text(if (gone) Tx6.deletedChannel else ch.title, if (loud) Ty.titleMediumEmph else Ty.titleMedium, if (gone) s.onSurfaceVariant else s.onSurface, 1)
        titleView = title
        val marks = ArrayList<View>()
        if (!gone && ch.official) marks.add(OfficialBadge(ctx).apply { layoutParams = LayoutParams(ctx.dp(16), ctx.dp(16)); translationY = -ctx.dpf(3f) })
        else if (!gone && ch.verified) marks.add(OfficialBadge(ctx).apply { layoutParams = LayoutParams(ctx.dp(16), ctx.dp(16)); translationY = -ctx.dpf(3f) })
        // v35: the channel's own moving emoji (shown only here; the owner changes it in the chat or its page).
        val es = if (gone) "" else ChExtra.es(ctx, ch.id)
        if (es.isNotEmpty() && PkStore.isId(es) && !PkStore.blocked(es)) marks.add(PkView(ctx, es, loop = true).apply { layoutParams = LayoutParams(ctx.dp(18), ctx.dp(18)); translationY = -ctx.dpf(2f) })
        if (ch.muted) marks.add(ctx.icon(R.drawable.ic_notifications_off, s.onSurfaceVariant, 16).apply { translationY = -ctx.dpf(3f) })
        middle.addView(TitleRow(ctx, title, marks, ctx.dp(4)).apply { minimumHeight = ctx.dp(24) }, LayoutParams(MATCH, WRAP))

        val bodyColor = if (loud) s.onSurface else s.onSurfaceVariant
        val preview = ctx.row().apply { minimumHeight = ctx.dp(20) }
        val post = ch.last
        // The newest post here was deleted on the server (by its owner on another phone, or by Passkal):
        // the server's words, not the deleted ones, until the posts are fetched again.
        val goneHere = post != null && post.cloud && ch.cloud && ch.serverRev > 0 && ch.lastPid < post.id
        val serverNewer = goneHere || (ch.lastText.isNotEmpty() && ch.lastAt > (post?.date ?: 0L))
        val pic = if (serverNewer) null else post?.let { DemoMedia.asset(ch, it)?.let { a -> PhotoSource.asset(a) } ?: it.imagePath?.let { p -> PhotoSource.file(p) } }
        if (pic != null) {
            val thumb = RoundedImageView(ctx)
            val r = ctx.dpf(4f)
            thumb.setCorners(r, r, r, r)
            thumb.setBitmap(pic.load(ctx, ctx.dp(40)))
            preview.addView(thumb, LayoutParams(ctx.dp(20), ctx.dp(20)).apply { marginEnd = ctx.dp(6) })
        }
        val plain = post?.let { if (it.ents.isNotEmpty()) Ents.preview(it.text, it.ents) else RichText.plain(DemoText3.of(ch, it)) }.orEmpty()
        val previewText = when {
            gone -> Tx6.channelDeletedNote
            serverNewer -> ch.lastText.ifEmpty { Txt.channelCreated }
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
        if (!gone) trailing.addView(ctx.text(Time3.chat(ctx, ch.lastDate), Ty.labelSmall, if (loud) s.accent else s.onSurfaceVariant, 1),
            LayoutParams(WRAP, WRAP).apply { gravity = Gravity.END })
        if (ch.unread > 0 && !gone) {
            val label = if (ch.unread > 999) "999+" else ch.unread.toString()
            val badge = ctx.text(label, Ty.labelMedium, if (ch.muted) s.surface else s.onAccent).apply {
                gravity = Gravity.CENTER
                // Muted channel: grey number; otherwise Passkal's one accent colour.
                background = rounded(if (ch.muted) s.outline else s.accent, ctx.dpf(100f))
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
        removedMark?.visibility = if (value) View.INVISIBLE else View.VISIBLE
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

/** v42: when the Passkal channel was deleted from the list (only on this phone; the server keeps it for everyone). */
object OfficialHide {
    private fun prefs(ctx: android.content.Context) = ctx.getSharedPreferences("passkal_official", android.content.Context.MODE_PRIVATE)

    fun at(ctx: android.content.Context): Long = prefs(ctx).getLong("hidden_" + Session.key(ctx), 0L)

    fun hide(ctx: android.content.Context, ch: Channel) {
        prefs(ctx).edit().putLong("hidden_" + Session.key(ctx), maxOf(ch.lastAt, 1L)).apply()
    }
}
