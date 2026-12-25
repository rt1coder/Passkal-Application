// Channel screen v3: curved message bubbles, tap / long press a message for the Monogram menu
// (no trash button), the subscriber number rolls when you join, swipe-away snackbars, photo sheet
// with the new editor. Search inside the channel (Arabic + English) works as before.
package com.Passkalchannel

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputFilter
import android.text.Spanned
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class V3ChannelActivity : V3Activity() {
    private lateinit var ch: Channel
    private lateinit var headAvatar: AvatarView
    private var storyRing: StoryRing? = null
    private val storyHere: (Long) -> Unit = { id -> if (::ch.isInitialized && id == ch.id && !isFinishing) refreshStories(true) }
    private lateinit var headTitle: TextView
    private lateinit var headSub: SubscribersLine
    private lateinit var normalBar: LinearLayout
    private lateinit var searchBar: LinearLayout
    private var selBar: LinearLayout? = null
    private var selCount: TextView? = null
    // Selection mode: a clear bar at the bottom (copy · delete N) in place of the composer.
    private var selBottom: LinearLayout? = null
    private var selDelete: TextView? = null
    private var selecting = false

    /** Opened from Edit channel → Discussions: the channel as it is, tick the posts that take comments. */
    private var cmtPick = false
    private val cmtWasOn = HashSet<Int>()
    private var pickTouched = false
    private var interestOpen = false
    private var refreshTick = 0
    private var shownVerified = false
    private var shownEs = ""
    private fun look(): String = ChExtra.es(this, ch.id) + "|" + ChExtra.color(this, ch.id) + "|" + ChExtra.get(this, ch.id).optString("rbg") + "|" + ch.title + "|" + ch.photoPath
    private val picked = LinkedHashSet<Post>()
    private lateinit var searchInput: EditText
    private lateinit var searchClear: View
    private lateinit var scroll: ScrollView
    private lateinit var col: LinearLayout
    private lateinit var bottomHost: FrameLayout
    private lateinit var searchNav: LinearLayout
    private lateinit var navText: TextView
    private lateinit var navUp: FrameLayout
    private lateinit var navDown: FrameLayout
    private var joinBar: JoinBar? = null
    private var composer: Composer3? = null
    private val posts = ArrayList<MessageView>()
    private var shownVersion = 0
    private var searching = false
    private var searchKey = ""
    private var results: List<MessageView> = emptyList()
    private var resultIndex = 0
    private val handler = Handler(Looper.getMainLooper())
    private var pendingSearch: Runnable? = null
    /** The screen was built for a deleted channel (its own layout). */
    private var removedMode = false
    private var adHost: FrameLayout? = null
    private var roomBar: RoomBar? = null
    private var scrollFab: ScrollFab? = null
    private var welcomeHost: FrameLayout? = null
    private var similarHost: FrameLayout? = null
    private var lastCount = -1
    private var adShown = ""
    /** v45: what the list shows: the posts, and in the Passkal channel this person's notices among them. */
    private var shownList: List<Post> = emptyList()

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
        cmtPick = intent.getBooleanExtra("cmtPick", false) && ch.owned && ch.cloud && Backend.REMOTE
        Secure6.set(this, ch.protect)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setScreen(build(), s.surfaceContainer, s.surfaceContainer)
        if (cmtPick) scroll.post { startPick() }
    }

    /** Discussions: every post with comments on starts ticked; tick / untick, then Save. */
    private fun startPick() {
        if (searching) closeSearch()
        selecting = true
        picked.clear()
        cmtWasOn.clear()
        ch.posts.filter { it.cloud && it.pending == 0 && it.cmt >= 0 }.forEach {
            picked.add(it)
            cmtWasOn.add(it.id)
        }
        posts.forEach { mv ->
            mv.selectTap = { togglePick(it) }
            mv.picked = mv.post in picked
        }
        selBar?.visibility = View.VISIBLE
        normalBar.visibility = View.INVISIBLE
        selBottom?.visibility = View.VISIBLE
        hideKeyboard()
        updateSel()
    }

    private fun savePick() {
        val on = picked.filter { it.cloud && it.id !in cmtWasOn }
        val off = ch.posts.filter { it.cloud && it.id in cmtWasOn && it !in picked }
        if (on.isEmpty() && off.isEmpty()) return finish()
        val go = {
            val app = applicationContext
            val jobs = on.map { Pair(it, true) } + off.map { Pair(it, false) }
            val before = jobs.map { (p, _) -> Triple(p, p.cmt, p.faces) }
            jobs.forEach { (p, v) ->
                p.cmt = if (v) maxOf(0, p.cmt) else -1
                if (!v) p.faces = emptyList()
            }
            ch.version++
            Demo.save(this)
            note(Tx6.discussSaved)
            jobs.forEach { (p, v) ->
                Api.call(app, "POST", "/v1/discuss/post", org.json.JSONObject().put("channel", ch.id).put("post", p.id).put("on", v)) { r ->
                    if (!r.ok) {
                        before.firstOrNull { it.first === p }?.let { p.cmt = it.second; p.faces = it.third }
                        ch.version++
                    }
                }
            }
            finish()
        }
        if (off.isNotEmpty()) MgDialog.show(this, s, Tx6.discussOffTitle, String.format(Locale.US, Tx6.discussOffMany, off.size), Tx6.discussOffOk, Txt.cancel) { go() }
        else go()
    }

    override fun onResume() {
        super.onResume()
        if (!::ch.isInitialized) return
        if (Demo.find(ch.id) == null) {
            finish()
            return
        }
        Secure6.set(this, ch.protect)
        refreshStories(false)
        JumpTo.take(ch.id)?.let { p -> scroll.post { jumpToPost(p) } }
        // Verified (or not any more) meanwhile: the header shows it.
        if (!removedMode && (ch.verified != shownVerified || look() != shownEs) && !selecting) msgCache.clear()
        if (!removedMode && (ch.verified != shownVerified || look() != shownEs) && !selecting) setScreen(build(), s.surfaceContainer, s.surfaceContainer)
        // v35: the channel's interest is chosen once (when it's made); it no longer pops up inside the channel.
        VideoQueue.onPosted = { job, p ->
            if (!isFinishing && job.channel == ch.id) {
                val at = ch.posts.indexOfFirst { it.id == p.id }
                if (at < 0) ch.posts.add(p) else if (job.replace != 0L) { ch.posts[at] = p; note(Tx48.replaceDone) }
                ch.posts.sortBy { it.id }
                Demo.save(this)
                ch.version++
                shownVersion = ch.version
                renderPosts()
            }
        }
        VideoQueue.onFailed = { job, err -> if (!isFinishing) { errorNote(Cloud.message(err)); if (job.channel == ch.id) renderPosts() } }
        Cloud.onJoinResult = { c, what ->
            if (!isFinishing && c.id == ch.id) {
                headSub.set(ChannelPrefs.subscribers(this, ch), true)
                if (what == "requested") {
                    joinBar?.requested()
                    note(Tx6.joinRequestSent)
                } else {
                    joinBar?.set(false, ch.muted, true)
                    errorNote(Tx6.linkNothing)
                }
            }
        }
        if (!videoListening) {
            videoListening = true
            VideoQueue.listen(videoGone)
        }
        VideoQueue.resume(this)
        FileQueue.onPosted = { job, p ->
            if (!isFinishing && job.channel == ch.id) {
                if (ch.posts.none { it.id == p.id }) ch.posts.add(p)
                ch.posts.sortBy { it.id }
                Demo.save(this)
                ch.version++
                shownVersion = ch.version
                renderPosts()
            }
        }
        FileQueue.onFailed = { job, err -> if (!isFinishing) { errorNote(Cloud.message(err)); if (job.channel == ch.id) renderPosts() } }
        if (!filesListening) {
            filesListening = true
            FileQueue.listen(fileGone)
        }
        FileQueue.resume(this)
        AlbumQueue.onPosted = { chId, _ ->
            if (!isFinishing && chId == ch.id) {
                shownVersion = ch.version
                renderPosts()
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            }
        }
        AlbumQueue.onPending = { chId -> if (!isFinishing && chId == ch.id) renderPosts() }
        AlbumQueue.resume(this)
        YtHost.onScreen(this, RoomEngine.active && RoomEngine.ch == ch.id)
        VoiceAuto.queue = { k ->
            val voices = ch.posts.filter { p -> p.media?.isVoice == true }
            val i = voices.indexOfFirst { p -> "v:" + ch.id + ":" + p.media?.id == k }
            voices.getOrNull(i + 1)?.let { n -> n.media?.let { m -> VoiceFiles.ready(this, m)?.let { path -> Pair("v:" + ch.id + ":" + m.id, path) } } }
        }
        ch.muted = ChannelPrefs.muted(this, ch)
        joinBar?.set(ChannelPrefs.joined(this, ch), ch.muted, false)
        refreshHeader(true)
        if (ch.version != shownVersion) {
            shownVersion = ch.version
            renderPosts()
        }
        if (ch.cloud) { if (firstUnreadId == 0) firstUnreadId = ReadMarks.firstUnread(this, ch); ReadMarks.seen(this, ch) }
        // Server channel: fresh posts now; then the live line (pulse) brings each new post at once.
        Cloud.onChange = { if (!isFinishing && ch.version != shownVersion) redraw() }
        handler.removeCallbacks(refreshLoop)
        handler.post(refreshLoop)
        Pulse.currentOpen = ch.id
        Pulse.listen(pulseHere)
        StoryNotes.listen(storyHere)
        roomBar?.resume()
        if (intent.getBooleanExtra("room", false)) {
            intent.removeExtra("room")
            roomBar?.openIfInRoom()
        }
    }

    override fun onNewIntent(i: android.content.Intent) {
        super.onNewIntent(i)
        if (i.getBooleanExtra("room", false)) roomBar?.openIfInRoom()
    }

    override fun onPause() {
        super.onPause()
        if (composer?.recording == true) {
            voicePanel?.cancelQuietly()
            voicePanel = null
            composer?.hideRecorder()
        }
        VoicePlayer.stop()
        RoundPlayer.stop()
        roundRec?.background()
        roomBar?.pause()
        handler.removeCallbacks(refreshLoop)
        if (Pulse.currentOpen == ch.id) Pulse.currentOpen = 0L
        Cloud.onChange = null
    }

    /** v35: the server pinged: this channel changed, fetch it now (no waiting for the next round). */
    private val pulseHere: (Long, String) -> Unit = { id, k ->
        if (::ch.isInitialized && id == ch.id && !isFinishing && k in setOf("post", "edit", "del", "pin", "rx")) {
            if (Pulse.consumeEv(id, k)) redraw() // already applied from the live line: no fetch
            else {
                handler.removeCallbacks(refreshLoop)
                handler.post(refreshLoop)
            }
        }
        if (::ch.isInitialized && id == ch.id && !isFinishing && k == "dm") DmButton.bump(ch.id)
        if (::ch.isInitialized && id == ch.id && !isFinishing && k == "story") {
            ChExtra.put(this, ch.id, "story", System.currentTimeMillis() + 86_400_000L)
            refreshStories(true)
        }
    }

    /** v35: the ring's colour: blue (new), light orange (new, for chosen members), grey (seen), none. */
    private fun refreshStories(force: Boolean) {
        if (!::ch.isInitialized || !ch.cloud || !Backend.REMOTE) return
        Stories.load(this, ch.id, force) { arr -> if (!isFinishing) storyRing?.kind = Stories.ringKind(this, arr) }
    }

    private val refreshLoop = object : Runnable {
        override fun run() {
            if (!::ch.isInitialized || !ch.cloud || !Backend.REMOTE || ch.removed.isNotEmpty()) return
            showAd()
            // Every 15 s a quick "anything new?"; every minute the whole page (views, reactions).
            refreshTick++
            Cloud.loadPosts(this@V3ChannelActivity, ch, quick = postsLoaded && refreshTick % 4 != 0) { changed ->
                if (isFinishing) return@loadPosts
                ReadMarks.seen(this@V3ChannelActivity, ch)
                val wasFirst = !postsLoaded
                postsLoaded = true
                if (changed || wasFirst) redraw()
                // The newest comments, ready before they're opened (pictures load with each post).
                if (changed || wasFirst) Prefetch.comments(this@V3ChannelActivity, ch)
                // Discussions: which posts have comments is known now (fresh from the server).
                if (cmtPick && wasFirst && !pickTouched) startPick()
            }
            // With the live line open, a slow round is enough (it only catches views and reactions).
            handler.postDelayed(this, if (Pulse.connected) 45_000L else 15_000L)
        }
    }

    /** Redraw after the server changed something; stay at the bottom if you were there. */
    private fun redraw() {
        if ((ch.removed.isNotEmpty() || ChBan.has(this, ch.id)) != removedMode) {
            // Deleted while you were reading it: the "deleted channel" screen takes over.
            setScreen(build(), s.surfaceContainer, s.surfaceContainer)
            return
        }
        if (removedMode) return
        val atBottom = scroll.scrollY + scroll.height >= col.height - dp(48)
        shownVersion = ch.version
        val newCount = ch.posts.size
        if (!atBottom && lastCount >= 0 && newCount > lastCount) scrollFab?.bump(newCount - lastCount)
        lastCount = newCount
        renderPosts()
        refreshHeader(true)
        if (atBottom) scroll.post { scroll.smoothScrollTo(0, col.height) }
    }

    private fun build(): View {
        if (ch.removed.isNotEmpty()) return buildRemoved()
        if (ChBan.has(this, ch.id)) return buildBanned()
        removedMode = false
        shownVerified = ch.verified
        shownEs = look()
        val root = column().apply { setBackgroundColor(s.surface) }

        // Top bar: normal (back, avatar, title, search / edit) and search (back, field, clear) in one place.
        val barHost = FrameLayout(this).apply { setBackgroundColor(s.surfaceContainer) }
        normalBar = topBar(s.surfaceContainer)
        normalBar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        val head = row().apply {
            background = rippleRound(s.onSurface, dpf(20f))
            isClickable = true
            setPadding(dp(4), dp(4), dp(8), dp(4))
            setOnClickListener { open(V3ChannelInfoActivity::class.java, ch.id) }
        }
        headAvatar = AvatarView(this, ch.title, 42, ch.photoPath).apply { moving = true }
        // v35: a ring around the picture while the channel has a story (tap = watch it).
        val ring = StoryRing(this)
        ring.addView(headAvatar, flp(dp(42), dp(42), Gravity.CENTER))
        ring.watch = longArrayOf(ch.id) // v45: turns while this channel's story goes up, red if it failed.
        storyRing = ring
        head.addView(ring, lp(dp(44), dp(44)))
        val texts = column()
        // v35: the name keeps the normal text colour (Appearance colours the picture's background, not the name).
        headTitle = text(ch.title, Ty.titleMedium, s.onSurface, 1).apply { ellipsize = android.text.TextUtils.TruncateAt.END; setSingleLine(true) }
        headSub = SubscribersLine(this, Ty.labelMedium, s.onSurfaceVariant)
        // The name, with the gold badge (Passkal channel) or the check (verified) right after it.
        val titleRow = NameRow(this)
        titleRow.addView(headTitle, lp(WRAP, WRAP))
        if (ch.official) {
            val badge = OfficialBadge(this)
            titleRow.addView(badge, lp(dp(18), dp(18)).apply { marginStart = dp(5) })
            badge.post { badge.play() }
        } else if (ch.verified) {
            // Verified by Passkal: the same gold badge.
            titleRow.addView(OfficialBadge(this), lp(dp(18), dp(18)).apply { marginStart = dp(5) })
        }
        // v35: ⚡ boosted by its audience.
        // v36: no ⚡ next to the name; boosts show only in their own card on the channel page.
        // v35: the channel's own moving emoji after its name (the owner taps the small button to choose one).
        EmojiStatus.into(this, ch, EmojiStatus.host(this, titleRow), 20)
        texts.addView(titleRow, lp(MATCH, WRAP))
        texts.addView(headSub)
        if (ch.official) {
            val line = text(Tx6.officialChannel, Ty.labelMedium, s.accent, 1).apply { visibility = View.GONE }
            officialLine = line
            texts.addView(line)
        }
        head.addView(texts, lp(0, WRAP, 1f).apply { marginStart = dp(10) })
        normalBar.addView(head, lp(0, WRAP, 1f))
        // No search / pencil buttons here: search, report and leave live in the ⋮ menu, and your
        // own channel opens for editing when you tap its picture.
        headAvatar.setOnClickListener {
            if ((storyRing?.kind ?: 0) != 0) return@setOnClickListener V35StoryActivity.open(this, ch)
            if (ch.owned) open(V3ChannelEditActivity::class.java, ch.id) else open(V3ChannelInfoActivity::class.java, ch.id)
        }
        refreshStories(false)
        if (ch.cloud && Backend.REMOTE) {
            val rb = RoomBar(this, ch)
            roomBar = rb
            normalBar.addView(rb, lp(dp(48), dp(48)))
        }
        lateinit var moreBtn: View
        moreBtn = iconButton(R.drawable.ic_more_vert, s.onSurfaceVariant, Txt.more) { openMenu(moreBtn) }
        normalBar.addView(moreBtn)
        barHost.addView(normalBar, flp(MATCH, dp(64)))

        searchBar = topBar(s.surfaceContainer).apply { visibility = View.GONE }
        searchBar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.close) { closeSearch() })
        searchInput = EditText(this).apply {
            hint = Txt.searchInChannel
            filters = arrayOf(InputFilter.LengthFilter(Rules6.SEARCH_MAX))
            style(Ty.bodyLarge, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            isSingleLine = true
            background = null
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(4), 0, dp(4), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: Editable?) {
                    searchClear.visibility = if (e.isNullOrEmpty()) View.INVISIBLE else View.VISIBLE
                    pendingSearch?.let { handler.removeCallbacks(it) }
                    val r = Runnable { runSearch(e?.toString().orEmpty()) }
                    pendingSearch = r
                    handler.postDelayed(r, 180)
                }
            })
            setOnEditorActionListener { _, _, _ ->
                hideKeyboard()
                true
            }
        }
        searchBar.addView(searchInput, lp(0, MATCH, 1f))
        searchClear = iconButton(R.drawable.ic_close, s.onSurfaceVariant, Txt.close) { searchInput.setText("") }
        searchClear.visibility = View.INVISIBLE
        searchBar.addView(searchClear)
        barHost.addView(searchBar, flp(MATCH, dp(64)))
        val sb = topBar(s.surfaceContainer).apply { visibility = View.GONE }
        sb.addView(iconButton(R.drawable.ic_close, s.onSurface, Txt.close) { if (cmtPick) finish() else endSelect() })
        val sc = text("", Ty.titleLarge, s.onSurface, 1)
        sb.addView(sc, lp(0, WRAP, 1f))
        if (!cmtPick && ch.can("del")) {
            // v35: only Delete (a drawn bin, like the other buttons up here).
            sb.addView(FrameLayout(this).apply {
                isClickable = true
                contentDescription = Txt.delete
                background = rippleRound(s.error, dpf(24f))
                addView(SvgIcon(this@V3ChannelActivity, Icons20.DELETE, s.error), flp(dp(24), dp(24), Gravity.CENTER))
                setOnClickListener { askDeletePicked() }
            }, lp(dp(48), dp(48)).apply { marginEnd = dp(4) })
        }
        barHost.addView(sb, flp(MATCH, dp(64)))
        selBar = sb
        selCount = sc
        root.addView(barHost, lp(MATCH, dp(64)))
        refreshHeader()
        // v35: "Add members" is gone everywhere (the channel's link does that).


        // The ad (if there is one): pinned under the top bar, the same in every channel.
        val ads = FrameLayout(this)
        adHost = ads
        adShown = ""
        root.addView(ads, lp(MATCH, WRAP))
        showAd()
        // v35: boosting is in ⋮ and on the channel's page (cards), no bar on top.
        // v47: your channel on the server without its categories (made with an older app, or the sheet was
        // closed): the whole-screen choice, which can't be skipped (back leaves the channel).
        if (Interests.missing(ch)) {
            root.postDelayed({ if (!isFinishing && Interests.missing(ch)) InterestScreen.require(this, ch) }, 500)
        }

        // Pinned messages (up to 3): one shows at a time; a tap jumps to it and shows the next.
        val pb = FrameLayout(this)
        pinBar = pb
        root.addView(pb, lp(MATCH, WRAP))
        drawPins()
        root.addView(RoundBar(this, s), lp(MATCH, WRAP))

        // History over the wallpaper; v37: the wallpaper also runs behind the box at the bottom (a floating pill, as in Telegram).
        val stage = FrameLayout(this)
        stage.addView(ChatBackdrop.view(this, s) ?: WallpaperView(this, s), flp(MATCH, MATCH))
        val body = column()
        stage.addView(body, flp(MATCH, MATCH))
        val history = FrameLayout(this)
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            setOnScrollChangeListener { _, _, y, _, _ ->
                if (y < dp(400)) growWindow()
                // v35: the round arrow down shows when you're well above the newest posts.
                scrollFab?.update(col.height - (y + height) > dp(240))
            }
        }
        col = column().apply {
            gravity = Gravity.BOTTOM
            setPadding(0, dp(8), 0, dp(10))
        }
        renderPosts()
        scroll.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        history.addView(scroll, flp(MATCH, MATCH))
        val fab = ScrollFab(this, s)
        fab.onTap = { scroll.smoothScrollTo(0, col.height) }
        scrollFab = fab
        history.addView(fab, flp(dp(56), dp(70), android.view.Gravity.BOTTOM or android.view.Gravity.END).apply { marginEnd = dp(10); bottomMargin = dp(8) })
        // v35: the welcome message (only you, 3 minutes) floats at the top of the chat.
        val wh = FrameLayout(this)
        welcomeHost = wh
        history.addView(wh, flp(MATCH, WRAP, android.view.Gravity.TOP).apply { setMargins(dp(12), dp(8), dp(12), 0) })
        AfterJoin.note(this, s, ch)?.let { wh.addView(it) }
        body.addView(history, lp(MATCH, 0, 1f))
        // v35: similar channels, under the chat right after you join.
        val sh = FrameLayout(this)
        similarHost = sh
        body.addView(sh, lp(MATCH, WRAP))
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }

        // Bottom: composer / join bar, and the search navigator in the same place.
        bottomHost = FrameLayout(this)
        if (ch.can("post")) {
            val c = Composer3(this, s, onPhotos = { openPhotoSheet() }, onFiles = { openFileSheet() }, onSend = { t, e -> postText(t, e) }, onVoice = { startVoice() })
            composer = c
            c.voiceTouch = { e -> voiceTouch(e) }
            if (ch.cloud) c.setBell(SilentBell(this, s, ch.id))
            if (ch.cloud && Backend.REMOTE) {
                c.onSchedule = { t, e ->
                    Sched.pickTime(this, s) { at ->
                        Sched.add(this, ch, t, e, at) { ok ->
                            if (ok) {
                                c.clearText()
                                Sched.chip(this, s, ch, c.schedHost)
                            }
                        }
                    }
                }
                Sched.chip(this, s, ch, c.schedHost)
                Sched.listOnce(this, ch) { if (!isFinishing) Sched.chip(this, s, ch, c.schedHost) }
            }
            bottomHost.addView(c, flp(MATCH, WRAP))
        } else {
            val j = JoinBar(this, s, onJoin = { join() }, onMute = { toggleMute() })
            j.set(ChannelPrefs.joined(this, ch), ch.muted, false)
            joinBar = j
            if (!ChannelPrefs.joined(this, ch) && JoinRequests.has(this, ch.id)) j.requested()
            // v35: "Message the channel" sits right beside Join / Mute (when the owner allows it).
            val jr = row().apply { gravity = android.view.Gravity.CENTER_VERTICAL; setBackgroundColor(s.surfaceContainer) }
            jr.addView(j, lp(0, WRAP, 1f))
            if (ch.cloud) jr.addView(DmButton.make(this, s, ch), lp(WRAP, WRAP))
            bottomHost.addView(jr, flp(MATCH, WRAP))
        }
        searchNav = row().apply {
            setBackgroundColor(s.surfaceContainer)
            setPadding(dp(20), 0, dp(8), 0)
            minimumHeight = dp(60)
            visibility = View.GONE
        }
        navText = text("", Ty.titleSmall, s.onSurface, 1)
        searchNav.addView(navText, lp(0, WRAP, 1f))
        navUp = iconButton(R.drawable.ic_keyboard_arrow_up, s.onSurfaceVariant, Txt.search) { step(1) }
        navDown = iconButton(R.drawable.ic_keyboard_arrow_down, s.onSurfaceVariant, Txt.search) { step(-1) }
        searchNav.addView(navUp)
        searchNav.addView(navDown)
        bottomHost.addView(searchNav, flp(MATCH, dp(60)))
        val selB = row().apply {
            setBackgroundColor(s.surfaceContainer)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            minimumHeight = dp(64)
            visibility = View.GONE
            isClickable = true
        }
        if (cmtPick) {
            // Discussions: one wide "Save" instead of Copy / Delete.
            val save = row().apply {
                gravity = Gravity.CENTER
                background = ripple(android.graphics.Color.WHITE, rounded(s.primary, dpf(22f)), rounded(android.graphics.Color.WHITE, dpf(22f)))
                isClickable = true
                setOnClickListener { savePick() }
            }
            save.addView(icon(R.drawable.ic_chat, s.onPrimary, 20))
            save.addView(text(Tx6.discussSave, Ty.labelLarge, s.onPrimary, 1), lp(WRAP, WRAP).apply { marginStart = dp(8) })
            selB.addView(save, lp(0, dp(46), 1f))
        }
        if (ch.can("del") && !cmtPick) {
            val del = row().apply {
                gravity = Gravity.CENTER
                background = ripple(android.graphics.Color.WHITE, rounded(s.error, dpf(22f)), rounded(android.graphics.Color.WHITE, dpf(22f)))
                isClickable = true
                setOnClickListener { askDeletePicked() }
            }
            del.addView(SvgIcon(this, Icons20.DELETE, android.graphics.Color.WHITE), lp(dp(20), dp(20)))
            val dt = text(Txt.delete, Ty.labelLarge, android.graphics.Color.WHITE, 1)
            selDelete = dt
            del.addView(dt, lp(WRAP, WRAP).apply { marginStart = dp(8) })
            selB.addView(del, lp(0, dp(46), 1f))
        }
        selBottom = selB
        bottomHost.addView(selB, flp(MATCH, WRAP))
        body.addView(bottomHost, lp(MATCH, WRAP))
        root.addView(stage, lp(MATCH, 0, 1f))
        return root
    }

    private fun refreshHeader() {
        refreshHeader(false)
    }

    private fun refreshHeader(animate: Boolean) {
        if (removedMode) return
        headTitle.text = ch.title
        headAvatar.setTitle(ch.title)
        headAvatar.setPhoto(ch.photoPath)
        if (ch.official) {
            // The Passkal channel: no subscriber number, just what it is.
            headSub.visibility = View.GONE
            officialLine?.visibility = View.VISIBLE
        } else {
            headSub.set(ChannelPrefs.subscribers(this, ch), animate)
        }
    }

    private var officialLine: TextView? = null

    private var adNow: Ads11.Ad? = null
    private var adCard: View? = null

    /** The ad (if there is one): a sponsored message at the end of the chat, in every channel. */
    private fun showAd() {
        Ads11.current(this, ch.id) { ad ->
            if (isFinishing || removedMode) return@current
            // The same ad is already there: left as it is (no flicker); its turn ended: the next one.
            if (ad != null && ad.id == adNow?.id && adCard?.parent != null) return@current
            adNow = ad
            placeAd()
        }
    }

    /** Puts the ad card at the bottom of the chat (again after the messages are rebuilt). */
    private fun placeAd() {
        if (!::col.isInitialized) return
        adCard?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        adCard = null
        val ad = adNow ?: return
        if (searching || removedMode || ad.until <= System.currentTimeMillis() || AdHide.hidden(this, ad.id)) return
        // Hidden (X or a report): the next ad of the same kind takes its place.
        val c = SponsoredCard(this, s, ad) {
            adCard = null
            if (!isFinishing) showAd()
        }
        adCard = c
        col.addView(c, lp(MATCH, WRAP).apply { topMargin = dp(6) })
    }

    /** A deleted channel: its name is gone, nothing inside, and one button to drop it from your list. */
    private fun buildRemoved(): View {
        removedMode = true
        adHost = null
        searching = false
        joinBar = null
        composer = null
        val root = column().apply { setBackgroundColor(s.surfaceContainer) }
        val bar = topBar(s.surfaceContainer)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(removedAvatar(s, ch.removed, 40), lp(dp(40), dp(40)).apply { marginStart = dp(4) })
        bar.addView(text(Tx6.deletedChannel, Ty.titleMedium, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = dp(12) })
        root.addView(bar, lp(MATCH, dp(64)))
        val history = FrameLayout(this)
        history.addView(ChatBackdrop.view(this, s) ?: WallpaperView(this, s), flp(MATCH, MATCH))
        history.addView(RemovedChannelView(this, s, ch.removed), flp(MATCH, MATCH))
        root.addView(history, lp(MATCH, 0, 1f))
        val bottom = FrameLayout(this).apply { setBackgroundColor(s.surfaceContainer) }
        val button = text(Tx6.removeFromList, Ty.labelLarge, s.error, 1).apply {
            gravity = Gravity.CENTER
            background = rippleRound(s.error, dpf(20f), alpha(s.error, 0.10f))
            isClickable = true
            setOnClickListener {
                Cloud.removeFromList(this@V3ChannelActivity, ch)
                LeaveFlow.closeToHome(this@V3ChannelActivity, Tx6.removedFromList)
            }
        }
        bottom.addView(button, flp(MATCH, dp(44)).apply { setMargins(dp(12), dp(8), dp(12), dp(8)) })
        root.addView(bottom, lp(MATCH, WRAP))
        return root
    }

    /** Its owner removed you: who, a wagging finger, and the way back to your list. */
    private fun buildBanned(): View {
        removedMode = true
        adHost = null
        searching = false
        joinBar = null
        composer = null
        val title = ChBan.title(this, ch.id).ifEmpty { ch.title }
        val root = column().apply { setBackgroundColor(s.surfaceContainer) }
        val bar = topBar(s.surfaceContainer)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(AvatarView(this, title, 40, ch.photoPath), lp(dp(40), dp(40)).apply { marginStart = dp(4) })
        bar.addView(text(title, Ty.titleMedium, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = dp(12) })
        root.addView(bar, lp(MATCH, dp(64)))
        val history = FrameLayout(this)
        history.addView(ChatBackdrop.view(this, s) ?: WallpaperView(this, s), flp(MATCH, MATCH))
        history.addView(BannedView(this, s, title), flp(MATCH, MATCH))
        root.addView(history, lp(MATCH, 0, 1f))
        val bottom = FrameLayout(this).apply { setBackgroundColor(s.surfaceContainer) }
        val button = text(Txt.back, Ty.labelLarge, s.onSurface, 1).apply {
            gravity = Gravity.CENTER
            background = rippleRound(s.onSurface, dpf(20f), s.surfaceContainerHigh)
            isClickable = true
            setOnClickListener { finish() }
        }
        bottom.addView(button, flp(MATCH, dp(44)).apply { setMargins(dp(12), dp(8), dp(12), dp(8)) })
        root.addView(bottom, lp(MATCH, WRAP))
        return root
    }

    /* ---------- posts ---------- */

    private var postsLoaded = false

    /** Only the newest messages are built when the chat opens (fast); older ones come in as you scroll up. */
    private var shownMax = 40
    private var firstUnreadId = 0 // first post newer than the read mark when the channel was opened (0 = none)
    private var windowStart = 0
    private var growing = false

    private fun growWindow() {
        if (growing || windowStart <= 0 || searching) return
        growing = true
        val oldH = col.height
        val oldY = scroll.scrollY
        shownMax += 40
        renderPosts()
        col.post {
            scroll.scrollTo(0, oldY + (col.height - oldH))
            growing = false
        }
    }

    private val msgCache = HashMap<Int, Pair<String, MessageView>>()

    private fun msgSig(p: Post, o: Post?, n: Post?): String = buildString {
        append(p.id).append('|').append(p.text).append('|').append(p.ents).append('|').append(p.edited).append('|').append(p.pending)
        append('|').append(p.views).append('|').append(p.cmt).append('|').append(p.faces.joinToString(",")).append('|').append(p.media?.id)
        append('|').append(p.imagePath).append('|').append(p.album.size).append('|').append(p.localAlbum.size).append('|').append(p.call)
        append('|').append(p.rx).append('|').append(p.myRx).append('|').append(p.reactions.joinToString(",") { it.emoji + it.count + it.chosen })
        append('|').append(o?.id).append('|').append(n?.id).append('|').append(p.notice).append('|').append(ch.prot).append('|').append(ch.verified)
        append('|').append(ch.owned).append('|').append(ch.posts.firstOrNull() === p).append('|').append(ChExtra.es(this@V3ChannelActivity, ch.id)).append('|').append(selecting).append('|').append(p in picked).append('|').append(ch.pins.any { it.id == p.id })
    }

    private fun renderPosts() {
        if (removedMode || !::col.isInitialized) return
        msgCache.keys.retainAll(ch.posts.map { it.id }.toSet())
        col.removeAllViews()
        posts.clear()
        val list = Notices45.merged(this, ch)
        shownList = list
        val start = if (searching) 0 else max(0, list.size - shownMax)
        windowStart = start
        if (ch.owned && start == 0) col.addView(dateChip(Txt.channelCreated))
        if (list.isEmpty() && (ch.lastPid > 0 || ch.topPid > 0) && ch.cloud && !postsLoaded && Backend.REMOTE && VideoQueue.pendingFor(this, ch.id).isEmpty()) col.addView(Skeleton.bubbles(this, s), lp(MATCH, WRAP))
        list.forEachIndexed { i, post ->
            if (i < start) return@forEachIndexed
            val older = list.getOrNull(i - 1)
            if (older == null || !Fmt2.sameDay(post.date, older.date)) col.addView(dateChip(Time3.day(this, post.date)))
            if (post.cloud && post.id == firstUnreadId) col.addView(unreadChip())
            val sig = msgSig(post, older, list.getOrNull(i + 1))
            val hit = msgCache[post.id]
            val v = if (hit != null && hit.first == sig && hit.second.post === post) hit.second else makeMessage(post, "").also { msgCache[post.id] = Pair(sig, it) }
            posts.add(v)
            col.addView(v, lp(MATCH, WRAP).apply { topMargin = dp(2) })
        }
        pendingAlbums()
        pendingVideos()
        pendingFiles()
        if (searching && searchKey.isNotEmpty()) runSearch(searchInput.text.toString(), keepIndex = true)
        drawPins()
        placeAd()
    }

    /* ---------- pinned messages ---------- */

    private var pinBar: FrameLayout? = null
    private var pinIndex = 0

    private fun pinLabel(p: Post): String {
        val t = RichText.plain(p.text).replace('\n', ' ').trim()
        if (t.isNotEmpty()) return t
        val m = p.media
        return when {
            AlbumData.count(p) >= 2 -> Tx6.pinAlbum
            m == null -> if (p.imagePath != null) Tx6.pinPhoto else ""
            m.isPhoto -> Tx6.pinPhoto
            m.isVideo -> Tx6.pinVideo
            m.isVoice -> Tx6.pinVoice
            else -> m.name.ifEmpty { Tx6.pinFile }
        }
    }

    private fun drawPins() {
        val host = pinBar ?: return
        host.removeAllViews()
        val pins = ch.pins
        if (pins.isEmpty() || removedMode) {
            host.visibility = View.GONE
            return
        }
        host.visibility = View.VISIBLE
        pinIndex = pinIndex.coerceIn(0, pins.size - 1)
        val p = pins[pinIndex]
        val row = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(12), dp(6), dp(4), dp(6))
            background = ripple(s.onSurface, rounded(s.surfaceContainer, 0f), rounded(android.graphics.Color.WHITE, 0f))
            isClickable = true
            setOnClickListener { jumpToPin(p) }
        }
        // One line per pin, the shown one in the accent colour.
        val marks = column()
        pins.indices.forEach { i ->
            marks.addView(View(this).apply { background = rounded(if (i == pinIndex) s.accent else alpha(s.accent, 0.3f), dpf(1.5f)) },
                lp(dp(3), 0, 1f).apply { if (i > 0) topMargin = dp(2) })
        }
        row.addView(marks, lp(dp(3), dp(36)))
        val m = p.media ?: p.album.firstOrNull()
        val thumbPath = p.imagePath?.takeIf { File(it).exists() } ?: m?.takeIf { it.isPhoto }?.let { MediaFiles.cached(this, it) }
        val thumb = m?.thumb.orEmpty()
        if (thumbPath != null || thumb.isNotEmpty()) {
            val iv = RoundedImageView(this)
            val r = dpf(6f)
            iv.setCorners(r, r, r, r)
            iv.setBitmap(thumbPath?.let { Images.load(it, dp(80)) } ?: Thumbs6.raw(thumb) ?: Thumbs6.decode(thumb))
            // A pinned video that is on the phone: its real first picture (sharp), not the tiny preview.
            val vf = m?.takeIf { it.isVideo }?.let { VideoGet.ready(this, it) }
            if (vf != null) Thread {
                val b = PasskalFolder.cover(vf, dp(96))
                if (b != null) runOnUiThread { iv.setBitmap(b) }
            }.start()
            row.addView(iv, lp(dp(36), dp(36)).apply { marginStart = dp(10) })
        }
        val texts = column()
        texts.addView(text(Tx6.pinned + if (pins.size > 1) "  ${pinIndex + 1}/${pins.size}" else "", Ty.labelMedium, s.accent, 1))
        texts.addView(text(pinLabel(p), Ty.bodyMedium, s.onSurface, 1))
        row.addView(texts, lp(0, WRAP, 1f).apply { marginStart = dp(10) })
        if (ch.can("pin")) row.addView(iconButton(R.drawable.ic_unpin, s.onSurfaceVariant, Tx6.unpinMsg) { pin(p, false) })
        host.addView(row, flp(MATCH, WRAP))
        host.addView(View(this).apply { setBackgroundColor(alpha(s.onSurface, 0.08f)) }, flp(MATCH, 1, Gravity.BOTTOM))
    }

    /** v37: the channel this screen shows (a post link to it jumps here instead of opening it again). */
    val channelId: Long get() = if (::ch.isInitialized) ch.id else 0L

    fun jumpHere(p: Post) = jumpToPost(p)

    /** v35: "Show in channel" from the media page: goes to the post (older ones are brought in too) and flashes it. */
    private fun jumpToPost(p: Post) {
        if (searching) closeSearch()
        var target = ch.posts.firstOrNull { it.cloud && it.id == p.id }
        if (target == null) {
            val at = ch.posts.indexOfFirst { it.cloud && it.id > p.id }
            if (at < 0) ch.posts.add(p) else ch.posts.add(at, p)
            target = p
        }
        val need = ch.posts.size - ch.posts.indexOf(target)
        if (need > shownMax || target === p) {
            shownMax = max(shownMax, need + 5)
            renderPosts()
        }
        val t = target
        col.postDelayed({
            val v = posts.firstOrNull { it.post === t } ?: return@postDelayed
            val y = (v.top + col.top - (scroll.height - v.height) / 2).coerceAtLeast(0)
            scroll.smoothScrollTo(0, y)
            v.postDelayed({ v.flash() }, 220)
        }, 60)
    }

    /** Goes to the pinned message (older ones are brought in too), flashes it, then shows the next pin. */
    private fun jumpToPin(p: Post) {
        if (searching) closeSearch()
        var target = ch.posts.firstOrNull { it.cloud && it.id == p.id }
        if (target == null) {
            val at = ch.posts.indexOfFirst { it.cloud && it.id > p.id }
            if (at < 0) ch.posts.add(p) else ch.posts.add(at, p)
            target = p
        }
        val i = ch.posts.indexOf(target)
        val need = ch.posts.size - i
        if (need > shownMax || target === p) {
            shownMax = max(shownMax, need + 5)
            renderPosts()
        }
        val t = target
        col.post {
            val v = posts.firstOrNull { it.post === t } ?: return@post
            val y = (v.top + col.top - (scroll.height - v.height) / 2).coerceAtLeast(0)
            scroll.smoothScrollTo(0, y)
            v.postDelayed({ v.flash() }, 200)
        }
        if (ch.pins.size > 1) {
            pinIndex = (ch.pins.indexOfFirst { it.id == p.id } + 1) % ch.pins.size
            drawPins()
        }
    }

    private fun pin(p: Post, on: Boolean) {
        Cloud.pinPost(this, ch, p, on) { err ->
            if (isFinishing) return@pinPost
            if (err == "pins_full") return@pinPost errorNote(Tx6.pinsFull)
            if (err != null) return@pinPost errorNote(Cloud.message(err))
            pinIndex = 0
            drawPins()
        }
    }

    private fun makeMessage(post: Post, pop: String): MessageView {
        val list = if (shownList.isEmpty()) ch.posts else shownList
        val i = list.indexOf(post)
        val older = list.getOrNull(i - 1)
        val newer = list.getOrNull(i + 1)
        return MessageView(
            this, s, ch, post, sameBlock(post, older), sameBlock(post, newer),
            onMenu = { messageMenu(it) },
            onOpenPhoto = { mv, from -> openPhoto(mv, from) },
            onRebuild = { old, p -> replaceMessage(old, p) },
            popRx = pop,
            onReact = { mv, code -> reactFromMenu(mv, code) },
            showHead = ch.cloud && ch.posts.firstOrNull() === post,
        ).also { mv ->
            if (selecting) {
                mv.selectTap = { togglePick(it) }
                mv.picked = post in picked
            }
        }
    }

    private fun startSelect(first: Post) {
        if (searching) closeSearch()
        selecting = true
        picked.clear()
        picked.add(first)
        posts.forEach { mv ->
            mv.selectTap = { togglePick(it) }
            mv.picked = mv.post in picked
        }
        val bar = selBar ?: return
        bar.visibility = View.VISIBLE
        bar.alpha = 0f
        bar.animate().alpha(1f).setDuration(160).start()
        normalBar.animate().alpha(0f).setDuration(120).withEndAction { normalBar.visibility = View.INVISIBLE }.start()
        hideKeyboard()
        selBottom?.let { b ->
            b.visibility = View.VISIBLE
            b.translationY = dpf(64f)
            b.animate().translationY(0f).setDuration(200).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
        updateSel()
    }

    private fun togglePick(mv: MessageView) {
        // v45: a notice from the Passkal team is never chosen (it has its own menu).
        if (mv.post.notice.isNotEmpty()) return
        if (cmtPick && (!mv.post.cloud || mv.post.pending != 0)) return
        if (cmtPick) pickTouched = true
        if (!picked.remove(mv.post)) picked.add(mv.post)
        mv.picked = mv.post in picked
        mv.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        if (picked.isEmpty() && !cmtPick) endSelect() else updateSel()
    }

    private fun updateSel() {
        if (cmtPick) {
            selCount?.text = String.format(Locale.US, Tx6.discussPicked, picked.size)
            return
        }
        selCount?.text = String.format(Locale.US, Txt.selectedCount, picked.size)
        selDelete?.text = Txt.delete + " (" + picked.size + ")"
    }

    private fun endSelect() {
        if (!selecting) return
        selecting = false
        picked.clear()
        posts.forEach { mv ->
            mv.selectTap = null
            mv.picked = false
        }
        selBar?.animate()?.alpha(0f)?.setDuration(120)?.withEndAction { selBar?.visibility = View.GONE }?.start()
        selBottom?.animate()?.translationY(dpf(64f))?.setDuration(160)?.withEndAction { selBottom?.visibility = View.GONE }?.start()
        normalBar.visibility = View.VISIBLE
        normalBar.animate().alpha(1f).setDuration(160).start()
    }

    private fun copyPicked() {
        val texts = picked.sortedBy { it.date * 100000L + it.id }.mapNotNull { p ->
            posts.firstOrNull { it.post === p }?.let { RichText.plain(it.text) }?.takeIf { it.isNotBlank() }
        }
        if (texts.isEmpty()) return endSelect()
        copyNote(texts.joinToString("\n\n"), Txt.messageCopied)
        endSelect()
    }

    private fun askDeletePicked() {
        if (!ch.can("del") || picked.isEmpty()) return
        val list = picked.toList()
        val title = if (list.size == 1) Tx35.delPickedOne else Tx35.delPickedQ
        Confirm35.show(this, s, title, Txt.deletePostBody, Tx35.yes35, Txt.cancel, danger = true) {
            val cloud = list.filter { it.cloud && Backend.REMOTE }
            val local = list.filter { !(it.cloud && Backend.REMOTE) }
            // Gone from the screen at once; the server is told after. If it refuses, they come back.
            val finish = {
                Playback.gone(ch, list)
                list.forEach { p ->
                    ch.posts.remove(p)
                    if (p !in cloud) {
                        Images.delete(p.imagePath)
                        AttachStore.remove(this, ch, p)
                    }
                }
                Demo.save(this)
                ch.version++
                shownVersion = ch.version
                endSelect()
                renderPosts()
                note(String.format(Locale.US, Tx6.deletedMany, list.size))
            }
            // v35: the chosen messages fold away first (a short fade and shrink), then the list is drawn again.
            val going = posts.filter { it.post in list }
            if (going.isEmpty()) finish() else {
                going.forEach { mv ->
                    mv.pivotY = mv.height / 2f
                    mv.animate().alpha(0f).scaleX(0.92f).scaleY(0.6f).setDuration(220)
                        .setInterpolator(android.view.animation.AccelerateInterpolator()).start()
                }
                col.postDelayed({ if (!isFinishing) finish() }, 230)
            }
            if (cloud.isEmpty()) return@show
            Cloud.deletePosts(this, ch, cloud) { err ->
                if (err != null) {
                    restorePosts(cloud)
                    errorNote(Cloud.message(err))
                } else {
                    cloud.forEach { p ->
                        Images.delete(p.imagePath)
                        AttachStore.remove(this, ch, p)
                    }
                }
            }
            if (local.isEmpty()) return@show
        }
    }

    /** One message drawn again (its reactions changed shape); the rest of the chat stays as it is. */
    private fun replaceMessage(old: MessageView, pop: String) {
        if (isFinishing || !::col.isInitialized) return
        val at = col.indexOfChild(old)
        if (at < 0) return
        val fresh = makeMessage(old.post, pop)
        val lpOld = old.layoutParams
        col.removeViewAt(at)
        col.addView(fresh, at, lpOld)
        val k = posts.indexOf(old)
        if (k >= 0) posts[k] = fresh
        shownVersion = ch.version
    }

    /** A reaction from the menu / the full list. */
    private fun reactFromMenu(v: MessageView, code: String) {
        val post = v.post
        Rx12.react(this, ch, post, code) {
            val now = posts.firstOrNull { it.post === post } ?: return@react
            now.refreshReactions(if (post.myRx == code) code else "")
            shownVersion = ch.version
        }
    }

    private fun sameBlock(a: Post, b: Post?): Boolean =
        b != null && Fmt2.sameDay(a.date, b.date) && abs(a.date - b.date) <= 5 * 60L

    /** Divider above the first post that was unread when the channel opened. */
    private fun unreadChip(): View {
        val box = FrameLayout(this).apply { setPadding(dp(12), dp(10), dp(12), dp(10)) }
        val line = View(this).apply { setBackgroundColor(alpha(s.accent, 0.35f)) }
        box.addView(line, flp(MATCH, dp(1), Gravity.CENTER))
        val chip = text(Tx3.unreadPosts, Ty.labelMedium, s.accent).apply {
            gravity = Gravity.CENTER
            background = rounded(s.surface, dpf(16f))
            setPadding(dp(14), dp(4), dp(14), dp(4))
        }
        box.addView(chip, flp(WRAP, WRAP, Gravity.CENTER))
        return box
    }

    private fun dateChip(label: String): View {
        val box = FrameLayout(this).apply { setPadding(0, dp(10), 0, dp(10)) }
        val chip = text(label, Ty.labelMedium, s.onSurfaceVariant).apply {
            gravity = Gravity.CENTER
            background = rounded(alpha(s.surfaceContainerHigh, 0.85f), dpf(16f))
            setPadding(dp(14), dp(4), dp(14), dp(4))
        }
        box.addView(chip, flp(WRAP, WRAP, Gravity.CENTER))
        return box
    }

    /** Tap beside a message or long press it: just Copy and (your channel) Delete. */
    private fun messageMenu(v: MessageView) {
        if (cmtPick) return togglePick(v)
        // v35: nothing to copy or delete while it's still going up (only "send again" once it failed).
        if (v.post.pending == 1) return
        // v45: a notice to you only: copy or delete it, nothing else.
        if (v.post.notice.isNotEmpty()) return noticeMenu(v)
        if (searching) hideKeyboard()
        val actions = ArrayList<SheetAction>()
        val plain = RichText.plain(v.text)
        if (plain.isNotBlank() && !ch.protect) actions.add(SheetAction(Txt.copy, R.drawable.ic_content_copy) { copyNote(plain, Txt.messageCopied) })
        if (v.post.pending == 2) actions.add(SheetAction(Tx6.sendAgain, R.drawable.ic_refresh) { sendAgain(v.post) })
        if (ch.isPublic && ch.cloud && !ch.e2ee && v.post.pending == 0 && (plain.isNotBlank() || v.photo != null) && Demo.channels.any { it.cloud && it.isPublic && it.can("post") && !it.official }) {
            val shareText = plain
            val sharePhoto = v.photo
            actions.add(SheetAction(Tx65.share, R.drawable.ic_send) { ShareToStorySheet(this, shareText, sharePhoto, ch).show() })
        }
        if (ch.isPublic) PostLinks.warm(this, ch, v.post)
        if (ch.isPublic && ch.cloud && v.post.cloud && v.post.pending == 0 && Backend.REMOTE) actions.add(SheetAction(Tx35.copyPostLink, R.drawable.ic_link) { PostLinks.copy(this, ch, v.post) })
        // v48: a sent video can also be given words, or replaced by another video (cut, with its own caption).
        val sentVideo = ch.cloud && v.post.cloud && Backend.REMOTE && v.post.media?.kind == "video" && v.post.album.isEmpty() && v.post.media?.round != true
        if ((ch.can("edit") || ch.can("post")) && (plain.isNotBlank() || sentVideo) && v.post.pending == 0) actions.add(SheetAction(Tx6.editPost, R.drawable.ic_edit) { editPost(v.post) })
        // v35: selecting is for deleting several at once (only those who may delete).
        if (v.post.pending == 0 && ch.can("del")) actions.add(SheetAction(Tx6.selectMsg, R.drawable.ic_check) { startSelect(v.post) })
        if (ch.can("pin") && ch.cloud && v.post.cloud && v.post.pending == 0) {
            val on = ch.pins.any { it.id == v.post.id }
            actions.add(SheetAction(if (on) Tx6.unpinMsg else Tx6.pinMsg, if (on) R.drawable.ic_unpin else R.drawable.ic_push_pin) { pin(v.post, !on) })
        }
        if (ch.can("del") || ch.can("post")) actions.add(SheetAction(Txt.delete, R.drawable.ic_delete, danger = true) { askDelete(v.post) })
        // Six quick reactions on top (and "more"), when the channel allows them.
        val header: ((() -> Unit) -> View?)? = if (Rx12.on(ch) && v.post.cloud && v.post.pending == 0) { dismiss ->
            RxBar.make(this, s, ch, v.post, dismiss) { code -> reactFromMenu(v, code) }
        } else null
        if (actions.isEmpty() && header == null) return
        MessageMenu.show(this, s, v, v.bubble, actions, v.touchX, v.touchY, header)
    }

    /** v45: a notice from the Passkal team (only you see it): Copy, and Delete after asking. */
    private fun noticeMenu(v: MessageView) {
        if (searching) hideKeyboard()
        val actions = ArrayList<SheetAction>()
        val plain = RichText.plain(v.text)
        if (plain.isNotBlank() && !ch.protect) actions.add(SheetAction(Txt.copy, R.drawable.ic_content_copy) { copyNote(plain, Txt.messageCopied) })
        if (Backend.REMOTE) actions.add(SheetAction(Tx45.noticeDelete, R.drawable.ic_delete, danger = true) { askDeleteNotice(v.post) })
        if (actions.isEmpty()) return
        MessageMenu.show(this, s, v, v.bubble, actions, v.touchX, v.touchY, null)
    }

    private fun askDeleteNotice(p: Post) {
        Confirm35.show(this, s, Tx45.noticeDeleteTitle, Tx45.noticeDeleteBody, Txt.delete, Txt.cancel, danger = true) {
            Notices45.delete(this, p) { err ->
                if (isFinishing) return@delete
                if (err != null) return@delete errorNote(Cloud.message(err))
                note(Tx45.noticeDeleted)
                renderPosts()
            }
        }
    }

    private fun openPhoto(v: MessageView, from: View?) {
        val src = v.photo ?: return
        hideKeyboard()
        val sub = Time3.day(this, v.post.date) + " · " + Time3.message(this, v.post.date)
        val viewer = ChannelPhotoViewer3(this, src, from, ch.title, sub, RichText.plain(v.text), !ch.protect)
        viewer.setRich(null, v.post)
        // Every picture of the channel that is on this phone, in order: swipe left / right through them.
        val pages = ArrayList<PhotoSource>()
        val owners = ArrayList<Post>()
        ch.posts.forEach { p ->
            val files = ArrayList<String>()
            if (AlbumData.count(p) >= 2) {
                val n = AlbumData.count(p)
                for (i in 0 until n) {
                    val local = p.localAlbum.getOrNull(i)?.takeIf { File(it).exists() }
                        ?: p.album.getOrNull(i)?.takeIf { it.isPhoto }?.let { MediaFiles.cached(this, it) }
                    if (local != null) files.add(local)
                }
            } else {
                val path = p.imagePath?.takeIf { File(it).exists() } ?: p.media?.takeIf { it.isPhoto }?.let { MediaFiles.cached(this, it) }
                if (path != null && (p.media == null || p.media?.isPhoto == true)) files.add(path)
            }
            files.forEach { f ->
                pages.add(PhotoSource.file(f))
                owners.add(p)
            }
        }
        val at = pages.indexOfFirst { it.path != null && it.path == src.path }
        if (at >= 0 && pages.size > 1) {
            viewer.index = at
            viewer.pages = pages
            viewer.onPage = { i ->
                val p = owners[i]
                viewer.setRich(Time3.day(this, p.date) + " · " + Time3.message(this, p.date), p)
            }
        }
        viewer.show()
    }

    /* ---------- join / mute ---------- */

    private fun join() {
        Cloud.onWelcome = { c -> if (c.id == ch.id && !isFinishing) welcomeHost?.let { h -> h.removeAllViews(); AfterJoin.note(this, s, ch)?.let { h.addView(it) } } }
        Cloud.onJoined = { c -> if (c.id == ch.id && !isFinishing) similarHost?.let { AfterJoin.similar(this, s, ch, it) } }
        ChannelPrefs.setJoined(this, ch, true)
        joinBar?.set(true, ch.muted, true)
        headSub.set(ChannelPrefs.subscribers(this, ch), true)
        note(Fmt2.format(Txt.joined, ch.title))
        if (ch.cloud) handler.postDelayed({ Cloud.loadPosts(this, ch) { changed -> if (changed && !isFinishing) redraw() } }, 900L)
    }

    private fun toggleMute() {
        ChannelPrefs.setMuted(this, ch, !ch.muted)
        joinBar?.set(true, ch.muted, true)
    }

    /* ---------- your channel: write, photos, delete ---------- */

    private fun postText(text: String, ents: String = "") {
        if (text.isEmpty()) return
        if (Backend.REMOTE && ch.cloud) {
            // On screen at once (clock), sent right after; no waiting for the server.
            val temp = Post(tempId(), System.currentTimeMillis() / 1000L, text).also {
                it.pending = 1
                it.ents = ents
            }
            ch.posts.add(temp)
            afterPosting(1)
            enqueue(temp) { done -> Cloud.postText(this, ch, text, ents = ents, done = done) }
            return
        }
        ch.posts.add(Post(ch.nextPostId(), System.currentTimeMillis() / 1000L, text).also { it.ents = ents })
        afterPosting(1)
    }

    /** Edit a post's text (600 at most); a server post changes for everyone. */
    private fun editPost(post: Post) {
        EditPostSheet(this, post.text, post.ents) { newText, newEnts ->
            val apply = {
                post.text = newText
                post.ents = newEnts
                post.edited = true
                Demo.save(this)
                ch.version++
                shownVersion = ch.version
                renderPosts()
            }
            if (Backend.REMOTE && post.cloud) {
                Cloud.editPost(this, ch, post, newText, newEnts) { err -> if (err != null) errorNote(Cloud.message(err)) else apply() }
            } else {
                apply()
            }
        }.show()
    }

    /* ---------- sending: shown at once, sent one after another ---------- */

    private var tempSeq = 0

    /** Temporary numbers (far above the server's) until the server gives the real one. */
    private fun tempId(): Int = 1_900_000_000 + (++tempSeq)

    private val outbox = ArrayDeque<Pair<Post, ((Post?, String?) -> Unit) -> Unit>>()
    private var sendingNow = false

    private fun enqueue(temp: Post, send: ((Post?, String?) -> Unit) -> Unit) {
        outbox.addLast(Pair(temp, send))
        pump()
    }

    private fun pump() {
        if (sendingNow) return
        val next = outbox.removeFirstOrNull() ?: return
        val temp = next.first
        sendingNow = true
        next.second { p, err ->
            sendingNow = false
            if (p != null) {
                temp.id = p.id
                temp.cloud = true
                temp.views = p.views
                temp.media = p.media
                temp.album = p.album
                if (p.ents.isNotEmpty()) temp.ents = p.ents
                temp.pending = 0
                if (temp.imagePath == null) temp.imagePath = p.imagePath
                if (p.album.size > 1) DailyPhotos.add(this, p.album.count { it.isPhoto })
                else if (p.media?.isPhoto == true) DailyPhotos.add(this, 1)
                ch.posts.sortBy { it.id }
                Demo.save(this)
                posts.firstOrNull { it.post === temp }?.refreshState()
            } else if (err == "not_a_picture") {
                // Refused picture: gone without a word.
                ch.posts.remove(temp)
                Demo.save(this)
                ch.version++
                shownVersion = ch.version
                renderPosts()
            } else {
                temp.pending = 2
                Demo.save(this)
                posts.firstOrNull { it.post === temp }?.refreshState()
                errorNote(Cloud.message(err))
            }
            pump()
        }
    }

    private var voicePanel: RecordPanel? = null
    private var roundRec: RoundRecorder? = null
    private var seqRound = 0
    private var holdAt = 0L
    private var holdX = 0f
    private var holdY = 0f
    private var holdStarted = false
    private val holdHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val holdStart = Runnable {
        holdStarted = true
        if (composer?.roundMode == true) startRound() else startVoice(held = true)
    }

    /**
     * v34 (as in Telegram): a tap switches the button between voice and round video; holding records
     * in the chosen mode (slide to the side to throw away, up to keep recording hands free).
     */
    private fun voiceTouch(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                holdAt = android.os.SystemClock.uptimeMillis()
                holdX = e.rawX
                holdY = e.rawY
                holdStarted = voicePanel != null || roundRec != null
                if (!holdStarted) holdHandler.postDelayed(holdStart, 220)
            }
            android.view.MotionEvent.ACTION_MOVE -> if (holdStarted) {
                voicePanel?.drag(e.rawX - holdX, e.rawY - holdY)
                roundRec?.drag(e.rawX - holdX, e.rawY - holdY)
            }
            android.view.MotionEvent.ACTION_UP -> {
                holdHandler.removeCallbacks(holdStart)
                if (!holdStarted) {
                    composer?.toggleRound()
                    RoundTip.maybe(this, composer?.roundMode == true)
                } else {
                    voicePanel?.release()
                    roundRec?.release()
                }
                holdStarted = false
            }
            android.view.MotionEvent.ACTION_CANCEL -> {
                holdHandler.removeCallbacks(holdStart)
                if (holdStarted) {
                    voicePanel?.release()
                    roundRec?.release()
                }
                holdStarted = false
            }
        }
        return true
    }

    /** Round video message: front camera in a circle (camera + mic are asked for the first time). */
    private fun startRound() {
        if (RoomMicGuard.busy()) return BusyCard(this, Tx48.voiceBusyTitle, Tx48.voiceInCallText).show()
        if (!(Backend.REMOTE && ch.cloud)) return errorNote(Cloud.message("network"))
        if (!Cam.has(this)) return errorNote(Tx6.camNone)
        if (roundRec != null) return
        val cam = android.Manifest.permission.CAMERA
        val mic = android.Manifest.permission.RECORD_AUDIO
        if (!Cam.granted(this, cam) || !Cam.granted(this, mic)) {
            withPermission(cam) { ok ->
                if (!ok) return@withPermission errorNote(Tx6.camDenied)
                withPermission(mic) { _ -> if (!isFinishing) note(Tx6.roundAgain) }
            }
            return
        }
        VoicePlayer.stop()
        val r = RoundRecorder(this, s, onDone = { f, st, en -> postRound(f, st, en) }, onClose = { roundRec = null; RecState48.round = false })
        host.addView(r, flp(MATCH, MATCH))
        roundRec = r
        RecState48.round = true
        r.begin()
    }

    private fun postRound(f: java.io.File, st: Long = 0L, en: Long = -1L) {
        val app = applicationContext
        Thread {
            val info = VideoInfo.read(f.absolutePath)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (info == null) return@runOnUiThread errorNote(Tx6.videoBad)
                val from = st.coerceIn(0L, maxOf(0L, info.durMs - 500L))
                val to = if (en > from) minOf(en, info.durMs) else info.durMs
                VideoQueue.add(this, VideoJob("v" + System.currentTimeMillis() + "_" + (seqRound++), ch.id, f.absolutePath, "", VideoEdits(from, to, "1:1"), round = true))
                renderPosts()
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            }
        }.start()
    }

    /** Camera: a photo goes to the photo editor, then out; a video goes to the video editor, then up. */
    fun canSchedule(): Boolean = Backend.REMOTE && ch.cloud && ch.can("post")

    private fun openCamera() {
        Sched.nextAt = 0L
        V34CameraActivity.open(this) { kind, path, _ ->
            if (isFinishing) return@open
            if (kind == "photo") {
                MediaEditor.photo(this, Uri.fromFile(java.io.File(path))) { out ->
                    postPhotos(listOf(Uri.fromFile(java.io.File(out))), "")
                    java.io.File(path).delete()
                }
                return@open
            }
            note(Tx6.videoOpening)
            Thread {
                val info = VideoInfo.read(path)
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    if (info == null) return@runOnUiThread errorNote(Tx6.videoBad)
                    MediaEditor.video(this, path, info) { edits, caption ->
                        VideoQueue.add(this, VideoJob("v" + System.currentTimeMillis(), ch.id, path, caption, edits, sched = Sched.takeNext()))
                        renderPosts()
                        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                    }
                }
            }.start()
        }
    }

    private fun startVoice(held: Boolean = false) {
        val c = composer ?: return
        if (RoomMicGuard.busy()) return BusyCard(this, Tx48.voiceBusyTitle, Tx48.voiceInCallText).show()
        if (!(Backend.REMOTE && ch.cloud)) return errorNote(Cloud.message("network"))
        withPermission(android.Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok || isFinishing) return@withPermission
            if (RoomMicGuard.busy()) return@withPermission BusyCard(this, Tx48.voiceBusyTitle, Tx48.voiceInCallText).show()
            VoicePlayer.stop()
            val panel = RecordPanel(this, s, onClose = {
                voicePanel = null
                composer?.hideRecorder()
            }, onSend = { file, dur, wave -> postVoice(file, dur, wave) }, held = held,
                onSchedule = if (ch.can("post")) ({ file, dur, wave, at -> scheduleVoice(file, dur, wave, at) }) else null)
            c.showRecorder(panel)
            if (!panel.begin()) {
                c.hideRecorder()
                errorNote(Tx6.voiceFailed)
                return@withPermission
            }
            voicePanel = panel
        }
    }

    private fun scheduleVoice(file: java.io.File, dur: Int, wave: String, at: Long) {
        val app = applicationContext
        note(Tx3.sending)
        Transfer.upload(app, file, "voice", "voice.m4a", "audio/mp4", mapOf("X-Dur" to dur.toString(), "X-Wave" to wave)) { u ->
            try { file.delete() } catch (e: Throwable) {}
            if (isFinishing) return@upload
            if (!u.ok) return@upload errorNote(Cloud.message(u.error))
            Sched.addMedia(this, ch, "", org.json.JSONObject().put("id", u.id), null, at) {}
        }
    }

    private fun postVoice(file: java.io.File, dur: Int, wave: String) {
        val keep = java.io.File(java.io.File(filesDir, "outbox").apply { mkdirs() }, file.name)
        val path = if (file.renameTo(keep)) keep.absolutePath else file.absolutePath
        val temp = Post(tempId(), System.currentTimeMillis() / 1000L, "").also { it.pending = 1 }
        VoiceLocal.put(temp, path, dur, wave)
        ch.posts.add(temp)
        afterPosting(1)
        enqueue(temp) { done -> Cloud.postVoice(this, ch, path, dur, wave, done) }
    }

    private fun pickVideo() {
        Sched.nextAt = 0L
        // One video as before, or several pieces at once: up to 2 videos with up to 8 pictures = one album.
        val i = android.content.Intent(android.content.Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            putExtra(android.content.Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "image/*"))
            putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true)
            addCategory(android.content.Intent.CATEGORY_OPENABLE)
        }
        LockGate.expectExternal()
        launch(android.content.Intent.createChooser(i, Tx6.videoButton)) { code, data ->
            if (code != RESULT_OK || data == null) return@launch
            val all = ArrayList<Uri>()
            data.clipData?.let { clip -> for (k in 0 until clip.itemCount) clip.getItemAt(k).uri?.let { all.add(it) } }
            if (all.isEmpty()) data.data?.let { all.add(it) }
            if (all.isEmpty()) return@launch
            val isVideo = { u: Uri -> (contentResolver.getType(u) ?: "").startsWith("video/") }
            if (all.size > 1) return@launch mixedAlbum(all.filter { !isVideo(it) }, all.filter(isVideo))
            val uri = all[0]
            if (!isVideo(uri)) return@launch postPhotos(listOf(uri), "")
            openVideo(uri, "")
        }
    }

    /** One video: copied, then its editor (trim, crop, caption…), then it goes up in the queue. */
    private fun openVideo(uri: Uri, caption: String) {
        Sched.nextAt = 0L
        run {
            note(Tx6.videoOpening)
            val app = applicationContext
            Thread {
                val path = VideoPick.copy(app, uri)
                val info = path?.let { VideoInfo.read(it) }
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    if (path == null || info == null) return@runOnUiThread errorNote(Tx6.videoBad)
                    MediaEditor.video(this, path, info, caption = caption) { edits, cap ->
                        VideoQueue.add(this, VideoJob("v" + System.currentTimeMillis(), ch.id, path, cap, edits, sched = Sched.takeNext()))
                        renderPosts()
                        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                    }
                }
            }.start()
        }
    }

    /** Pictures + videos chosen together: each video is edited (one after the other), then one album goes out. */
    private fun mixedAlbum(photoUris: List<Uri>, videoUris: List<Uri>, firstCaption: String = "") {
        if (videoUris.isEmpty()) return postPhotos(photoUris, firstCaption)
        // One video alone: its own editor with the caption box.
        if (photoUris.isEmpty() && videoUris.size == 1) return openVideo(videoUris[0], firstCaption)
        if (videoUris.size > 2 || photoUris.size > 8) errorNote(Tx6.albumLimit)
        val pUris = photoUris.take(8)
        val vUris = videoUris.take(2)
        if (pUris.isNotEmpty() && DailyPhotos.left(this) < pUris.size) return errorNote(Tx6.photoDayLimit)
        note(Tx6.videoOpening)
        val app = applicationContext
        Thread {
            val photos = pUris.mapNotNull { SafeImages.import(app, it) }
            // Videos already edited from the album grid keep their edits (no editor again).
            val pre = HashMap<String, VideoEdits>()
            val vids = vUris.mapNotNull { u ->
                AlbumVideoEdits.take(u)?.let { (p, inf, ed) -> pre[p] = ed; Pair(p, inf) }
                    ?: VideoPick.copy(app, u)?.let { p -> VideoInfo.read(p)?.let { Pair(p, it) } }
            }
            AlbumVideoEdits.clear()
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (vids.isEmpty()) return@runOnUiThread errorNote(Tx6.videoBad)
                val done = ArrayList<Triple<String, VideoInfo, VideoEdits>>()
                var caption = firstCaption
                // Part of an album: the editor has no caption or send (the album's caption is used) and ✓ goes on.
                val album = photos.size + vids.size >= 2
                fun next(i: Int) {
                    if (i >= vids.size) {
                        if (photos.size + done.size < 2) {
                            val (p, _, ed) = done.first()
                            VideoQueue.add(this, VideoJob("v" + System.currentTimeMillis(), ch.id, p, caption, ed, sched = Sched.takeNext()))
                        } else {
                            AlbumQueue.start(this, ch, photos, done, caption)
                            if (photos.isNotEmpty()) DailyPhotos.add(this, photos.size)
                            note(Tx6.albumSending)
                        }
                        renderPosts()
                        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                        return
                    }
                    val (path, info) = vids[i]
                    pre[path]?.let { ed ->
                        done.add(Triple(path, info, ed))
                        return next(i + 1)
                    }
                    MediaEditor.video(this, path, info, album = album, caption = if (album) "" else caption) { edits, cap ->
                        if (cap.isNotBlank()) caption = cap
                        done.add(Triple(path, info, edits))
                        next(i + 1)
                    }
                }
                next(0)
            }
        }.start()
    }

    private var videoListening = false
    private val shownJobs = HashSet<String>()
    /** A cancelled or finished upload leaves the list at once instead of staying as "waiting". */
    private val videoGone: (String) -> Unit = { k ->
        if (!isFinishing && k in shownJobs && VideoQueue.pendingFor(this, ch.id).none { it.key == k }) {
            shownJobs.remove(k)
            renderPosts()
        }
    }

    private val shownFiles = HashSet<String>()
    private var filesListening = false
    private val fileGone: (String) -> Unit = { k ->
        if (!isFinishing && k in shownFiles && FileQueue.pendingFor(this, ch.id).none { it.key == k }) {
            shownFiles.remove(k)
            renderPosts()
        }
    }

    /** Files on their way up: a card each, with how much is sent and ✕. */
    private fun pendingFiles() {
        if (!(Backend.REMOTE && ch.cloud)) return
        FileQueue.pendingFor(this, ch.id).forEach { j ->
            shownFiles.add(j.key)
            val holder = FrameLayout(this).apply { setPadding(dp(12), dp(4), dp(12), dp(4)) }
            holder.addView(FileUpCard(this, s, j), FrameLayout.LayoutParams(dp(280), WRAP, if (rtl3) Gravity.END else Gravity.START))
            col.addView(holder, lp(MATCH, WRAP))
        }
    }

    /** v36: an album on its way is ONE box (its photos and the videos' still pictures), not a card per video. */
    private fun pendingAlbums() {
        if (!(Backend.REMOTE && ch.cloud)) return
        AlbumQueue.pendingFor(this, ch.id).forEach { (paths, vids) ->
            val temp = Post(0, System.currentTimeMillis() / 1000L, "").also {
                it.localAlbum = paths
                it.localVideos = vids
                it.pending = 1
            }
            val w = dp(260)
            val grid = AlbumGrid(this, temp, w, dpf(14f), { _, _ -> }, { }, { })
            val box = FrameLayout(this).apply {
                background = rounded(s.surfaceContainerHigh, dpf(16f))
                setPadding(dp(3), dp(3), dp(3), dp(3))
            }
            box.addView(grid, FrameLayout.LayoutParams(w, grid.heightPx))
            val holder = FrameLayout(this).apply { setPadding(dp(12), dp(4), dp(12), dp(4)) }
            holder.addView(box, FrameLayout.LayoutParams(WRAP, WRAP, if (rtl3) Gravity.END else Gravity.START))
            col.addView(holder, lp(MATCH, WRAP))
        }
    }

    private fun pendingVideos() {
        if (!(Backend.REMOTE && ch.cloud)) return
        // Videos of an album are shown inside the album's box (pendingAlbums), not on their own.
        VideoQueue.pendingFor(this, ch.id).filter { it.album.isEmpty() }.forEach { j ->
            shownJobs.add(j.key)
            val holder = FrameLayout(this).apply { setPadding(dp(12), dp(4), dp(12), dp(4)) }
            if (j.round) {
                val side = dp(240)
                holder.addView(RoundPending(this, s, j, side), FrameLayout.LayoutParams(side, side, if (rtl3) Gravity.END else Gravity.START))
                col.addView(holder, lp(MATCH, WRAP))
                return@forEach
            }
            val info = if (j.w > 0 && j.h > 0) j.w.toFloat() / j.h else 16f / 9f
            val w = dp(240)
            val h = (w / info.coerceIn(0.5f, 2f)).toInt().coerceIn(dp(140), dp(320))
            val vf = VideoFrame(this, s, ch, Post(0, System.currentTimeMillis() / 1000L, RichCap.text(j.caption)), null, j, w, h, null) { }
            holder.addView(vf, FrameLayout.LayoutParams(w, h, if (rtl3) Gravity.END else Gravity.START))
            col.addView(holder, lp(MATCH, WRAP))
        }
    }

    /** A post that failed: try again (text or picture). */
    private fun sendAgain(post: Post) {
        if (post.pending != 2) return
        post.pending = 1
        posts.firstOrNull { it.post === post }?.refreshState()
        if (VoiceLocal.has(post)) {
            val vp = VoiceLocal.path(post) ?: return
            enqueue(post) { done -> Cloud.postVoice(this, ch, vp, VoiceLocal.dur(post), VoiceLocal.wave(post), done) }
            return
        }
        val path = post.imagePath
        if (path != null) enqueue(post) { done -> Cloud.postPhoto(this, ch, path, post.text, done = done) }
        else enqueue(post) { done -> Cloud.postText(this, ch, post.text, ents = post.ents, done = done) }
    }

    /** Sends pictures / files to the server one after another (keeps their order). */
    private fun sendQueue(jobs: List<(done: (Post?, String?) -> Unit) -> Unit>, onPosted: (Post) -> Unit = {}) {
        if (jobs.isEmpty()) return
        jobs[0].invoke { p: Post?, err: String? ->
            if (p != null) {
                ch.posts.add(p)
                onPosted(p)
                afterPosting(1)
            } else if (err != "not_a_picture") {
                errorNote(Cloud.message(err))
            }
            if (p != null || err == "not_a_picture") sendQueue(jobs.drop(1), onPosted)
        }
    }

    private fun openPhotoSheet() {
        hideKeyboard()
        val cloud = Backend.REMOTE && ch.cloud
        // v40: what was already typed goes with the picture or the video (as its caption), like Telegram.
        val draft = composer?.draftText().orEmpty().take(Limits.CAPTION)
        val used = { composer?.clearText(); Unit }
        val sheet = PhotoSheet3(
            this, single = false, onSend = { uris, caption -> used(); postPhotos(uris, caption) }, onVideo = if (cloud) ({ pickVideo() }) else null,
            onCamera = if (cloud) ({ openCamera() }) else null, onFile = if (Rules6.FILES_ON && Features.files) ({ openFileSheet() }) else null,
            onVideoPick = if (cloud) ({ u -> used(); openVideo(u, draft) }) else null,
            onMixed = if (cloud) ({ p, v, cap -> used(); mixedAlbum(p, v, cap) }) else null,
            onSchedule = if (cloud && ch.can("post")) ({ uris, cap, at -> used(); schedulePhotos(uris, cap, at) }) else null,
        )
        if (draft.isNotEmpty()) sheet.captionText = draft
        sheet.show()
    }

    /** v48: pictures uploaded now, posted by the server at [at] (up to 8 in one album). */
    private fun schedulePhotos(uris: List<Uri>, caption: String, at: Long) {
        if (uris.isEmpty()) return
        val app = applicationContext
        note(Tx3.sending)
        Thread {
            val paths = uris.take(8).mapNotNull { SafeImages.import(app, it) }
            runOnUiThread {
                if (paths.isEmpty()) return@runOnUiThread
                val ups = paths.map { Cloud.EarlyUp(this, it) }
                val items = arrayOfNulls<org.json.JSONObject>(ups.size)
                var left = ups.size
                var bad: String? = null
                ups.forEachIndexed { i, up ->
                    up.then { id, err ->
                        if (id == null) bad = err ?: "network" else items[i] = org.json.JSONObject().put("id", id).put("thumb", up.thumb)
                        left--
                        if (left == 0) {
                            if (bad != null) return@then errorNote(Cloud.message(bad))
                            if (items.size == 1) Sched.addMedia(this, ch, caption, items[0], null, at) {}
                            else Sched.addMedia(this, ch, caption, null, org.json.JSONArray().also { a -> items.forEach { a.put(it) } }, at) {}
                        }
                    }
                }
            }
        }.start()
    }

    private fun postPhotos(uris: List<Uri>, caption: String) {
        if (uris.isEmpty()) return
        // 20 photos a day per account (the server keeps the real count).
        val left = DailyPhotos.left(this)
        if (left <= 0) {
            errorNote(Tx6.photoDayLimit)
            return
        }
        val take = uris.take(left)
        val app = applicationContext
        Thread {
            val paths = take.mapNotNull { u ->
                val p = SafeImages.import(app, u)
                // Edited copies were only temporary.
                if (u.scheme == "file") u.path?.let { if (it.startsWith(File(app.filesDir, "images").absolutePath) && it != p) Images.delete(it) }
                p
            }
            runOnUiThread {
                // Refused pictures (too big / not a picture) are skipped without a word.
                if (paths.isEmpty()) return@runOnUiThread
                if (Backend.REMOTE && ch.cloud) {
                    // Several pictures: one post with all of them (albums of up to 8); a single one stays a photo.
                    val now = System.currentTimeMillis() / 1000L
                    val groups = paths.chunked(8)
                    groups.forEachIndexed { gi, g ->
                        val text = if (gi == groups.size - 1) caption else ""
                        val temp = Post(tempId(), now, RichCap.text(text), imagePath = g.first()).also { it.pending = 1 }
                        if (g.size >= 2) {
                            temp.localAlbum = g
                            ch.posts.add(temp)
                            // Every picture starts going up now; the post follows in its turn.
                            val ups = g.map { Cloud.EarlyUp(this, it) }
                            enqueue(temp) { done -> Cloud.postAlbumEarly(this, ch, ups, text, done = done) }
                        } else {
                            ch.posts.add(temp)
                            val up = Cloud.EarlyUp(this, g.first())
                            enqueue(temp) { done -> Cloud.postPhotoEarly(this, ch, up, text, done = done) }
                        }
                    }
                    afterPosting(groups.size)
                    if (uris.size > take.size) errorNote(String.format(Locale.US, Tx6.photoDayLeft, take.size))
                    return@runOnUiThread
                }
                val now = System.currentTimeMillis() / 1000L
                paths.forEachIndexed { i, p ->
                    val text = if (i == paths.size - 1) caption else ""
                    ch.posts.add(Post(ch.nextPostId(), now, RichCap.text(text), imagePath = p))
                }
                DailyPhotos.add(this, paths.size)
                afterPosting(paths.size)
                if (uris.size > take.size) errorNote(String.format(Locale.US, Tx6.photoDayLeft, take.size))
            }
        }.start()
    }

    private fun openFileSheet() {
        hideKeyboard()
        FileSheet(this) { items, caption -> postFiles(items, caption) }.show()
    }

    /**
     * Pictures become photo posts (checked, re-drawn, counted in the 20 a day), other files become
     * file posts (max 20 MB, copied into the app under a hash name). Videos are refused.
     */
    private fun postFiles(items: List<FileItem>, caption: String) {
        if (items.isEmpty()) return
        // Server channels (v34): every file that isn't a picture goes up in pieces, straight from the
        // phone's file (up to 3 GB, apps up to 1 GB); the caption goes with the last one.
        if (Backend.REMOTE && ch.cloud) {
            val pics = items.filter { it.mime.startsWith("image/") && !it.mime.contains("svg") && FileSafety.ext(it.name) in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp") }
            val files = items.filter { it !in pics }
            var err: String? = null
            val at = Sched.takeNext()
            files.forEachIndexed { i, f ->
                val e = FileQueue.add(this, ch.id, f, if (i == files.size - 1 && pics.isEmpty()) caption else "", at)
                if (e != null) err = e
            }
            err?.let { errorNote(Cloud.message(it)) }
            if (files.isNotEmpty()) renderPosts()
            if (pics.isEmpty()) return
            return postPhotos(pics.map { it.uri }, caption)
        }
        postFilesOld(items, caption)
    }

    private fun postFilesOld(items: List<FileItem>, caption: String) {
        val videos = items.count { FileStore.isVideo(it) }
        val usable = items.filter { !FileStore.isVideo(it) }
        if (usable.isEmpty()) {
            errorNote(Tx6.videoNotAllowed)
            return
        }
        var photoRoom = DailyPhotos.left(this)
        note(Tx3.sending)
        val app = applicationContext
        Thread {
            var tooBig = false
            var overDaily = false
            var photos = 0
            val results = usable.mapNotNull { f ->
                if (f.mime.startsWith("image/") && !f.mime.contains("svg")) {
                    if (photoRoom <= 0) {
                        overDaily = true
                        null
                    } else {
                        SafeImages.import(app, f.uri)?.let {
                            photoRoom--
                            photos++
                            Pair<String?, Attachment?>(it, null)
                        }
                    }
                } else {
                    val a = FileStore.copyIn(app, f)
                    if (a == null && f.size > FileStore.MAX_BYTES) tooBig = true
                    a?.let { Pair<String?, Attachment?>(null, it) }
                }
            }
            runOnUiThread {
                when {
                    videos > 0 -> errorNote(Tx6.videoNotAllowed)
                    tooBig -> errorNote(Tx6.fileTooBig20)
                    overDaily -> errorNote(Tx6.photoDayLimit)
                }
                if (results.isEmpty()) return@runOnUiThread
                if (Backend.REMOTE && ch.cloud) {
                    sendQueue(results.mapIndexed { i, r ->
                        val text = if (i == results.size - 1) caption else ""
                        val job: (done: (Post?, String?) -> Unit) -> Unit = { done ->
                            val path = r.first
                            val a = r.second
                            when {
                                path != null -> Cloud.postPhoto(this, ch, path, text, done = done)
                                a != null -> Cloud.postFile(this, ch, a, text) { p, err ->
                                    if (p != null) AttachStore.put(this, ch, p, a)
                                    done(p, err)
                                }
                                else -> done(null, "not_a_picture")
                            }
                        }
                        job
                    }, onPosted = { p -> if (p.media?.isPhoto == true) DailyPhotos.add(this, 1) })
                    return@runOnUiThread
                }
                val now = System.currentTimeMillis() / 1000L
                results.forEachIndexed { i, r ->
                    val text = if (i == results.size - 1) caption else ""
                    val post = Post(ch.nextPostId(), now, text, imagePath = r.first)
                    ch.posts.add(post)
                    r.second?.let { AttachStore.put(this, ch, post, it) }
                }
                DailyPhotos.add(this, photos)
                afterPosting(results.size)
            }
        }.start()
    }

    private fun afterPosting(count: Int) {
        Demo.save(this)
        ch.version++
        shownVersion = ch.version
        renderPosts()
        // The new bubbles rise in from the bottom, one after another.
        posts.takeLast(count).forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = dpf(24f)
            v.animate().translationY(0f).setStartDelay(i * 50L).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            v.fadeTo(1f, 180, i * 50L)
        }
        scroll.post { scroll.smoothScrollTo(0, col.height) }
    }

    private fun askDelete(post: Post) {
        MgDialog.show(this, s, Txt.deletePostTitle, Txt.deletePostBody, Txt.delete, Txt.cancel) {
            if (Backend.REMOTE && post.cloud) {
                removePost(post, keepFiles = true)
                Cloud.deletePost(this, ch, post) { err ->
                    if (err != null) {
                        restorePosts(listOf(post))
                        errorNote(Cloud.message(err))
                    } else {
                        Images.delete(post.imagePath)
                        AttachStore.remove(this, ch, post)
                    }
                }
            } else {
                removePost(post)
            }
        }
    }

    /** Puts back messages the server refused to delete. */
    private fun restorePosts(list: List<Post>) {
        list.forEach { Tombs.drop(it.id) }
        list.forEach { p -> if (ch.posts.none { it === p || (p.id != 0 && it.id == p.id) }) ch.posts.add(p) }
        ch.posts.sortBy { it.id }
        Demo.save(this)
        ch.version++
        shownVersion = ch.version
        if (!isFinishing) renderPosts()
    }

    private fun removePost(post: Post, keepFiles: Boolean = false) {
        run {
            val row = posts.firstOrNull { it.post === post }
            val done = {
                ch.posts.remove(post)
                Playback.gone(ch, listOf(post))
                if (!keepFiles) {
                    Images.delete(post.imagePath)
                    AttachStore.remove(this, ch, post)
                }
                Demo.save(this)
                ch.version++
                shownVersion = ch.version
                renderPosts()
                note(Tx3.messageDeleted)
            }
            if (row == null) {
                done()
            } else {
                row.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(160).start()
                ValueAnimator.ofInt(row.height, 0).apply {
                    startDelay = 120
                    duration = 180
                    addUpdateListener { row.layoutParams = row.layoutParams.apply { height = it.animatedValue as Int } }
                    start()
                }
                row.postDelayed({ done() }, 320)
            }
        }
    }

    /* ---------- search ---------- */

    /** ⋮ : Search · Report (channels that aren't yours) · Leave channel (red, when you've joined). */
    private fun openMenu(anchor: View) {
        val items = ArrayList<SheetAction>()
        items.add(SheetAction(Tx6.searchChannel, R.drawable.ic_search) { openSearch() })
        // v35: messages to the channel (the staff's inbox) and the channel's story.
        if (ch.cloud && ch.can("post") && ChExtra.dm(this, ch.id) > 0) items.add(SheetAction(Tx35.dmInbox, R.drawable.ic_chat) { open(V35DmThreadsActivity::class.java, ch.id) })
        // v35: the Passkal channel can be reported like any other. Leaving is on the channel's page,
        // deleting in its settings ("Add members" is gone: the link does that).
        // v35: boost (a card with what it is and how many), for channels that aren't yours.
        if (ch.cloud && !Boosts.own(this, ch) && !ch.official) items.add(SheetAction(Tx35.boostTitle, R.drawable.ic_bolt) { BoostSheet(this, ch) { }.show() })
        if (!ch.owned) items.add(SheetAction(Tx6.report, R.drawable.ic_flag) { if (!ch.isPublic && ch.cloud && !ch.official) PrivateReportSheet(this, ch).show() else ReportSheet(this, ch).show() })
        TopMenu.show(this, s, anchor, items)
    }

    private fun askLeave() {
        MgDialog.show(this, s, Txt.leaveChannel, Txt.leaveChannelBody, Txt.leaveChannel, Txt.cancel) {
            ChannelPrefs.setJoined(this, ch, false)
            Cloud.forget(this, ch)
            hideKeyboard()
            LeaveFlow.closeToHome(this, Fmt2.format(Txt.left, ch.title))
        }
    }

    private fun openSearch() {
        if (searching) return
        searching = true
        if (windowStart > 0) renderPosts()
        swapViews(normalBar, searchBar)
        val bottomNow: View? = composer ?: joinBar
        bottomNow?.let { b -> b.animate().alpha(0f).setDuration(120).withEndAction { b.visibility = View.INVISIBLE }.start() }
        searchNav.visibility = View.VISIBLE
        searchNav.alpha = 0f
        searchNav.translationY = dpf(16f)
        searchNav.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        updateNav()
        searchInput.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closeSearch() {
        if (!searching) return
        searching = false
        pendingSearch?.let { handler.removeCallbacks(it) }
        hideKeyboard()
        searchInput.setText("")
        handler.removeCallbacksAndMessages(null)
        searchKey = ""
        results = emptyList()
        posts.forEach { it.clearHighlight() }
        swapViews(searchBar, normalBar)
        searchNav.animate().alpha(0f).setDuration(120).withEndAction { searchNav.visibility = View.GONE }.start()
        val bottomNow: View? = composer ?: joinBar
        bottomNow?.let { b ->
            b.visibility = View.VISIBLE
            b.animate().alpha(1f).setDuration(200).start()
        }
    }

    private fun swapViews(hide: View, show: View) {
        hide.animate().alpha(0f).setDuration(120).withEndAction { hide.visibility = View.GONE }.start()
        show.visibility = View.VISIBLE
        show.alpha = 0f
        show.translationX = dpf(if (rtl3) -12f else 12f) * (if (show === searchBar) 1f else -1f)
        show.animate().alpha(1f).translationX(0f).setDuration(220).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
    }

    private fun runSearch(query: String, keepIndex: Boolean = false) {
        if (!searching) return
        val key = SearchText.key(query)
        searchKey = key
        posts.forEach { it.clearHighlight() }
        if (key.isEmpty()) {
            results = emptyList()
            updateNav()
            return
        }
        // Newest first, like Telegram.
        results = posts.filter { it.count(key) > 0 }.reversed()
        if (!keepIndex) resultIndex = 0
        resultIndex = resultIndex.coerceIn(0, max(0, results.size - 1))
        results.forEach { it.highlight(key, false) }
        updateNav()
        if (results.isNotEmpty()) focusResult(!keepIndex)
    }

    /** +1 = older, -1 = newer. */
    private fun step(dir: Int) {
        if (results.isEmpty()) return
        val next = resultIndex + dir
        if (next < 0 || next >= results.size) return
        results[resultIndex].highlight(searchKey, false)
        resultIndex = next
        updateNav()
        focusResult(true)
    }

    private fun focusResult(jump: Boolean) {
        val v = results.getOrNull(resultIndex) ?: return
        v.highlight(searchKey, true)
        if (!jump) return
        scroll.post {
            val y = (v.top + col.top - (scroll.height - v.height) / 2).coerceAtLeast(0)
            scroll.smoothScrollTo(0, y)
            v.postDelayed({ v.flash() }, 180)
        }
    }

    private fun updateNav() {
        val n = results.size
        navText.text = when {
            searchKey.isEmpty() -> ""
            n == 0 -> Txt.noResults
            else -> String.format(Locale.US, Txt.searchResults, resultIndex + 1, n)
        }
        setNavEnabled(navUp, n > 0 && resultIndex < n - 1)
        setNavEnabled(navDown, n > 0 && resultIndex > 0)
    }

    private fun setNavEnabled(b: FrameLayout, on: Boolean) {
        b.isEnabled = on
        b.isClickable = on
        b.alpha = if (on) 1f else 0.38f
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        roundRec?.let { it.finish(false); return }
        if (composer?.closePanel() == true) return
        if (composer?.recording == true) {
            voicePanel?.cancelQuietly()
            voicePanel = null
            composer?.hideRecorder()
            return
        }
        if (cmtPick) return finish()
        if (selecting) return endSelect()
        if (searching) closeSearch() else super.onBackPressed()
    }
}

/**
 * Write bar v3: photos and files buttons, the text box (600 letters max, a counter appears near
 * the end), send turns blue when there is something to send.
 */
class Composer3(
    private val act: V3Activity,
    private val s: Mg,
    private val onPhotos: () -> Unit,
    private val onFiles: () -> Unit,
    private val onSend: (String, String) -> Unit,
    private val onVoice: (() -> Unit)? = null,
) : LinearLayout(act) {
    private val bar = act.row()
    private val micIcon = SvgIcon(act, Icons20.MIC, s.onSurface)
    private val roundIcon = SvgIcon(act, Icons34.ROUND_VIDEO, s.onSurface)
    /** v34: the button records round videos instead of voice (a tap switches). */
    var roundMode = false
        private set
    private var recorder: View? = null
    private val emojiBtn = android.widget.ImageView(act)
    private var panel: EmojiPanel? = null
    private val input = EditText(act)
    private val send = FrameLayout(act)
    private val sendIcon = ImageView(act)
    private val counter = act.text("", Ty.labelSmall, s.onSurfaceVariant, 1)
    private var sendColor = 0
    private val pill = if (s.dark) s.surfaceContainerHigh else s.surface
    private var ready = false
    private val preview = LinkPreviewBar(act, s)
    private val bellHost = FrameLayout(act)
    /** v35: the "scheduled" chip sits above the box. */
    val schedHost = FrameLayout(act).apply { visibility = View.GONE }
    /** v35: hold send → "Schedule message" (channel staff). */
    var onSchedule: ((String, String) -> Unit)? = null
    private var photoBtn: View? = null
    private var fileBtn: View? = null
    private val featuresChanged: () -> Unit = { applyFeatures() }

    /** v35: 🔔/🔕 in the box (channel staff). */
    fun setBell(v: View) {
        bellHost.removeAllViews()
        bellHost.addView(v, FrameLayout.LayoutParams(act.dp(40), act.dp(48)))
    }

    /** The dashboard's switches: photos & videos, files, voices, round videos. */
    fun applyFeatures() {
        photoBtn?.visibility = if (Features.media) View.VISIBLE else View.GONE
        fileBtn?.visibility = if (Features.files) View.VISIBLE else View.GONE
        if (!Features.round && roundMode) toggleRound()
        if (!Features.voice && !ready) {
            micIcon.visibility = View.INVISIBLE
            roundIcon.visibility = View.INVISIBLE
            sendIcon.visibility = View.VISIBLE
        }
    }

    init {
        orientation = VERTICAL
        Features.listen(featuresChanged)
        // v37: no strip at the bottom: a floating pill over the wallpaper and a round button beside it (as in Telegram).
        clipChildren = false
        clipToPadding = false
        addView(schedHost, lp(MATCH, WRAP))
        preview.background = rounded(pill, act.dpf(16f))
        addView(preview, lp(MATCH, WRAP).apply { setMargins(act.dp(8), act.dp(4), act.dp(8), 0) })
        bar.gravity = Gravity.BOTTOM
        bar.clipChildren = false
        bar.clipToPadding = false
        bar.setPadding(act.dp(8), act.dp(6), act.dp(8), act.dp(8))
        addView(bar, lp(MATCH, WRAP))
        val field = act.row().apply {
            gravity = Gravity.BOTTOM
            background = rounded(pill, act.dpf(24f))
            elevation = act.dpf(2f)
            minimumHeight = act.dp(48)
            setPadding(act.dp(2), 0, act.dp(4), 0)
        }
        // Photos and, right beside them, files (each hidden while the dashboard switches it off): at the end of the pill.
        photoBtn = act.iconButton(R.drawable.ic_photo_library, s.onSurfaceVariant, Txt.attachPhoto) { onPhotos() }
        if (Rules6.FILES_ON) fileBtn = act.iconButton(R.drawable.ic_file, s.onSurfaceVariant, Tx3.files) { onFiles() }.apply {
            layoutParams = lp(act.dp(40), act.dp(48))
        }
        input.hint = Txt.message
        input.style(Ty.bodyLarge, s.onSurface)
        input.setHintTextColor(s.onSurfaceVariant)
        input.background = null
        input.setPadding(act.dp(4), act.dp(12), act.dp(4), act.dp(12))
        input.maxLines = 6
        input.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        input.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.filters = arrayOf(InputFilter.LengthFilter(Limits.MESSAGE))
        input.highlightColor = alpha(s.accent, 0.35f)
        if (Build.VERSION.SDK_INT >= 29) input.textCursorDrawable = rounded(s.primary, 0f).apply { setSize(act.dp(2), act.dp(24)) }
        // Select words → Bold / Spoiler / Link / Plain.
        FormatMenu.attach(act, s, input)
        // Animated emoji: one piece each (a backspace takes the whole emoji).
        PkSpanCtx.guard(input)
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) = refresh()
        })
        field.addView(input, lp(0, WRAP, 1f))
        counter.visibility = View.GONE
        counter.textDirection = View.TEXT_DIRECTION_LTR
        field.addView(counter, lp(WRAP, WRAP).apply { bottomMargin = act.dp(15) })
        // v35: 🔔/🔕 for the channel's staff (set by the channel screen).
        field.addView(bellHost, lp(WRAP, act.dp(48)))
        // Emoji ↔ keyboard.
        emojiBtn.setImageResource(R.drawable.ic_mood)
        emojiBtn.imageTintList = ColorStateList.valueOf(s.onSurfaceVariant)
        emojiBtn.scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        emojiBtn.setPadding(act.dp(10), act.dp(12), act.dp(10), act.dp(12))
        emojiBtn.background = rippleRound(s.onSurface, act.dpf(20f))
        emojiBtn.contentDescription = Tx6.emojiButton
        emojiBtn.setOnClickListener { togglePanel() }
        field.addView(emojiBtn, 0, lp(act.dp(44), act.dp(48)))
        // v38: one button for pictures (files are chosen from the same place).
        field.addView(photoBtn)
        // Typing again (tap in the box): back to the keyboard.
        input.setOnTouchListener { _, e ->
            if (e.actionMasked == android.view.MotionEvent.ACTION_UP && panel?.visibility == View.VISIBLE) showKeyboard()
            false
        }
        bar.addView(field, lp(0, WRAP, 1f))
        send.contentDescription = Txt.send
        sendIcon.setImageResource(R.drawable.ic_send)
        send.addView(sendIcon, flp(act.dp(24), act.dp(24), Gravity.CENTER))
        send.addView(micIcon, flp(act.dp(24), act.dp(24), Gravity.CENTER))
        send.addView(roundIcon, flp(act.dp(24), act.dp(24), Gravity.CENTER))
        roundIcon.visibility = View.INVISIBLE
        micIcon.visibility = if (onVoice != null) View.VISIBLE else View.GONE
        sendIcon.visibility = if (onVoice != null) View.INVISIBLE else View.VISIBLE
        send.setOnClickListener { if (ready) submit() else if (Features.voice) onVoice?.invoke() }
        send.setOnLongClickListener {
            val sc = onSchedule
            if (!ready || sc == null) return@setOnLongClickListener false
            send.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            try {
                val raw = input.text.toString()
                val t = raw.trim()
                if (t.isNotEmpty()) sc(t, Ents.fromEditable(input.text, raw.indexOf(t).coerceAtLeast(0), t.length))
            } catch (e: Throwable) {
                Watch.caught(e, "v3_Channel.kt:schedLong")
            }
            true
        }
        // Hold the mic to record (slide to the trash to delete, up to lock); a quick tap records hands-free.
        send.setOnTouchListener { _, e -> if (!ready && onVoice != null && Features.voice) voiceTouch?.invoke(e) ?: false else false }
        send.elevation = act.dpf(2f)
        bar.addView(send, lp(act.dp(48), act.dp(48)).apply { marginStart = act.dp(6) })
        sendColor = pill
        paintSend()
        applyFeatures()
    }

    /** Voice ↔ round video: the icon turns over like a card. */
    fun toggleRound() {
        if (onVoice == null || ready) return
        roundMode = !roundMode
        val show = if (roundMode) roundIcon else micIcon
        val hide = if (roundMode) micIcon else roundIcon
        hide.animate().rotationY(90f).alpha(0f).setDuration(120).withEndAction {
            hide.visibility = View.INVISIBLE
            hide.rotationY = 0f
            show.rotationY = -90f
            show.alpha = 0f
            show.visibility = View.VISIBLE
            show.animate().rotationY(0f).alpha(1f).setDuration(160).start()
        }.start()
        send.contentDescription = if (roundMode) Tx6.roundButton else Txt.send
    }

    private fun idleIcon(): View = if (!Features.voice) sendIcon else if (roundMode) roundIcon else micIcon

    private fun imm() = act.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager

    private fun togglePanel() {
        if (panel?.visibility == View.VISIBLE) showKeyboard() else showPanel()
    }

    private fun showPanel() {
        val p = panel ?: EmojiPanel(act, s, onEmoji = { insert(it) }, onDelete = { backspace() }).also {
            panel = it
            addView(it, lp(MATCH, act.dp(280)))
        }
        input.requestFocus()
        imm().hideSoftInputFromWindow(input.windowToken, 0)
        // After the keyboard has gone (no jump): the panel takes its place.
        postDelayed({
            p.refresh()
            p.visibility = View.VISIBLE
            p.alpha = 0f
            p.translationY = act.dpf(24f)
            p.animate().alpha(1f).translationY(0f).setDuration(180).start()
        }, 90L)
        emojiBtn.setImageResource(R.drawable.ic_keyboard)
        emojiBtn.contentDescription = Tx6.keyboardButton
    }

    private fun showKeyboard() {
        panel?.visibility = View.GONE
        emojiBtn.setImageResource(R.drawable.ic_mood)
        emojiBtn.contentDescription = Tx6.emojiButton
        input.requestFocus()
        imm().showSoftInput(input, 0)
    }

    fun showRecorder(v: View) {
        hideRecorder()
        closePanel()
        imm().hideSoftInputFromWindow(input.windowToken, 0)
        recorder = v
        bar.visibility = View.INVISIBLE
        addView(v, 0, lp(MATCH, WRAP))
        bar.visibility = View.GONE
    }

    fun hideRecorder() {
        recorder?.let { removeView(it) }
        recorder = null
        bar.visibility = View.VISIBLE
    }

    val recording: Boolean get() = recorder != null

    var voiceTouch: ((android.view.MotionEvent) -> Boolean)? = null

    /** Back button with the emoji panel open: it closes first. */
    fun closePanel(): Boolean {
        val p = panel ?: return false
        if (p.visibility != View.VISIBLE) return false
        p.visibility = View.GONE
        emojiBtn.setImageResource(R.drawable.ic_mood)
        emojiBtn.contentDescription = Tx6.emojiButton
        return true
    }

    private fun insert(e: String) {
        val t = input.text ?: return
        val a = min(input.selectionStart.coerceAtLeast(0), input.selectionEnd.coerceAtLeast(0))
        val b = max(input.selectionStart.coerceAtLeast(0), input.selectionEnd.coerceAtLeast(0))
        // Passkal's animated emoji: a normal emoji in the text + the animation on top of it.
        val piece = if (PkStore.isId(e)) PkStore.fallback(e) else e
        if (t.length - (b - a) + piece.length > Limits.MESSAGE) return
        t.replace(a, b, piece)
        if (PkStore.isId(e) && t.getSpans(0, t.length, PkSpan::class.java).size < 40) {
            t.setSpan(PkSpan(e, piece), a, a + piece.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun backspace() {
        input.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DEL))
        input.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DEL))
    }

    /** v35: a scheduled message was kept by the server: the box empties. */
    fun clearText() {
        input.setText("")
    }

    /** v40: the text typed so far (it becomes the caption of a picture or video picked next). */
    fun draftText(): String = input.text.toString().trim()

    private fun submit() {
        val raw = input.text.toString()
        val t = raw.trim()
        val lead = raw.indexOf(t).coerceAtLeast(0)
        val ents = if (t.isEmpty()) "" else Ents.fromEditable(input.text, lead, t.length)
        input.setText("")
        onSend(t, ents)
    }

    private fun refresh() {
        preview.update(input.text.toString())
        val len = input.text.length
        if (len > Limits.MESSAGE - 100) {
            counter.visibility = View.VISIBLE
            counter.text = (Limits.MESSAGE - len).toString()
            counter.setTextColor(if (len >= Limits.MESSAGE) s.error else s.onSurfaceVariant)
        } else {
            counter.visibility = View.GONE
        }
        val now = input.text.toString().isNotBlank()
        if (now == ready) return
        ready = now
        if (onVoice != null) {
            val show = if (now) sendIcon else idleIcon()
            val hide = if (now) idleIcon() else sendIcon
            hide.animate().scaleX(0.4f).scaleY(0.4f).alpha(0f).setDuration(110).withEndAction { hide.visibility = View.INVISIBLE }.start()
            show.visibility = View.VISIBLE
            show.scaleX = 0.4f
            show.scaleY = 0.4f
            show.alpha = 0f
            show.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(200).setInterpolator(OvershootInterpolator(2.2f)).start()
        }
        ValueAnimator.ofObject(ArgbEvaluator(), sendColor, if (now) s.primary else pill).apply {
            duration = 180
            addUpdateListener {
                sendColor = it.animatedValue as Int
                paintSend()
            }
            start()
        }
        sendIcon.imageTintList = ColorStateList.valueOf(if (now) s.onPrimary else s.onSurfaceVariant)
        if (now) {
            send.scaleX = 0.8f
            send.scaleY = 0.8f
            send.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(OvershootInterpolator(2.5f)).start()
        }
    }

    private fun paintSend() {
        send.background = rippleRound(s.onPrimary, act.dpf(24f), sendColor)
        if (!ready) sendIcon.imageTintList = ColorStateList.valueOf(s.onSurfaceVariant)
    }
}

/** Bottom sheet to change a post's text: same style as the others, 600 characters at most. */
class EditPostSheet(a: V3Activity, text: String, ents: String, private val onSave: (String, String) -> Unit) : MgSheet(a) {
    init {
        val col = a.column().apply { setPadding(a.dp(16), 0, a.dp(16), a.dp(16)) }
        col.addView(a.text(Tx6.editMessage, Ty.titleMedium, s.onSurface, 1).apply { setPadding(a.dp(8), 0, a.dp(8), a.dp(12)) })
        val input = android.widget.EditText(a).apply {
            setText(text)
            style(Ty.bodyLarge, s.onSurface)
            background = rounded(s.surfaceContainerHigh, a.dpf(20f))
            setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
            minHeight = a.dp(56)
            maxLines = 8
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(Limits.MESSAGE))
            Ents.applyToEditable(s, this.text, ents)
            PkSpanCtx.guard(this)
            setSelection(this.text.length)
        }
        FormatMenu.attach(a, s, input)
        // The input + an emoji button (opens the emoji panel with Passkal's animated emoji).
        val field = a.row().apply { gravity = Gravity.BOTTOM }
        field.addView(input, lp(0, WRAP, 1f))
        var panel: EmojiPanel? = null
        val emojiBtn = android.widget.ImageView(a).apply {
            setImageResource(R.drawable.ic_mood)
            imageTintList = ColorStateList.valueOf(s.onSurfaceVariant)
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(a.dp(10), a.dp(12), a.dp(10), a.dp(12))
            background = rippleRound(s.onSurface, a.dpf(20f))
            contentDescription = Tx6.emojiButton
        }
        field.addView(emojiBtn, lp(a.dp(44), a.dp(48)))
        col.addView(field, lp(MATCH, WRAP))
        val panelHost = FrameLayout(a)
        col.addView(panelHost, lp(MATCH, WRAP))
        emojiBtn.setOnClickListener {
            val p = panel ?: EmojiPanel(a, s, onEmoji = { e -> EmojiInsert.into(input, e) }, onDelete = {
                input.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DEL))
                input.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DEL))
            }).also {
                panel = it
                panelHost.addView(it, flp(MATCH, a.dp(260)))
            }
            if (p.visibility == View.VISIBLE) {
                p.visibility = View.GONE
                emojiBtn.setImageResource(R.drawable.ic_mood)
                input.requestFocus()
                (a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(input, 0)
            } else {
                a.hideKeyboard()
                input.postDelayed({
                    p.refresh()
                    p.visibility = View.VISIBLE
                }, 90L)
                emojiBtn.setImageResource(R.drawable.ic_keyboard)
            }
        }
        col.addView(PrimaryButton(a, s, Tx6.save) {
            val raw = input.text.toString()
            val t = raw.trim()
            if (t.isEmpty()) return@PrimaryButton
            val newEnts = Ents.fromEditable(input.text, raw.indexOf(t).coerceAtLeast(0), t.length)
            a.hideKeyboard()
            close()
            if (t != text || newEnts != ents) onSave(t, newEnts)
        }, lp(MATCH, a.dp(52)).apply { topMargin = a.dp(12) })
        content.addView(col, flp(MATCH, WRAP))
    }
}
