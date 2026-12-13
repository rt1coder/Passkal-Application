// Screen: one channel (v2). Search inside the channel (Arabic + English, "2 of 5" with up / down),
// blue "Join channel" that turns into a plain "Mute" once you join, long press a post → Copy / Open
// photo / Save / Delete, tap a picture → viewer. Your channels: write bar + photo sheet.
package com.Passkalchannel

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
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

/** Write bar for your channels: photo button opens the photo sheet, send turns blue when ready. */
class Composer(
    private val act: BaseActivity,
    private val s: Mg,
    private val onAttach: () -> Unit,
    private val onSend: (String) -> Unit,
) : LinearLayout(act) {
    private val input = EditText(act)
    private val send = FrameLayout(act)
    private val sendIcon = ImageView(act)
    private var sendColor = 0
    private var ready = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.BOTTOM
        setBackgroundColor(s.surfaceContainer)
        setPadding(act.dp(8), act.dp(6), act.dp(8), act.dp(8))
        val field = act.row().apply {
            gravity = Gravity.BOTTOM
            background = rounded(s.surfaceContainerHighest, act.dpf(24f))
            minimumHeight = act.dp(48)
        }
        field.addView(act.iconButton(R.drawable.ic_photo_library, s.onSurfaceVariant, Txt.attachPhoto) { onAttach() })
        input.hint = Txt.message
        input.style(Ty.bodyLarge, s.onSurface)
        input.setHintTextColor(s.onSurfaceVariant)
        input.background = null
        input.setPadding(act.dp(2), act.dp(12), act.dp(16), act.dp(12))
        input.maxLines = 6
        input.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        input.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.highlightColor = alpha(s.primary, 0.4f)
        if (Build.VERSION.SDK_INT >= 29) input.textCursorDrawable = rounded(s.primary, 0f).apply { setSize(act.dp(2), act.dp(24)) }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) = refresh()
        })
        field.addView(input, lp(0, WRAP, 1f))
        addView(field, lp(0, WRAP, 1f))
        send.contentDescription = Txt.send
        sendIcon.setImageResource(R.drawable.ic_send)
        send.addView(sendIcon, flp(act.dp(24), act.dp(24), Gravity.CENTER))
        send.setOnClickListener { if (ready) submit() }
        addView(send, lp(act.dp(48), act.dp(48)).apply { marginStart = act.dp(6) })
        sendColor = s.surfaceContainerHighest
        paintSend()
    }

    private fun submit() {
        val t = input.text.toString().trim()
        input.setText("")
        onSend(t)
    }

    private fun refresh() {
        val now = input.text.toString().isNotBlank()
        if (now == ready) return
        ready = now
        ValueAnimator.ofObject(ArgbEvaluator(), sendColor, if (now) s.primary else s.surfaceContainerHighest).apply {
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

/** Bottom bar of channels you read: blue filled "Join channel" → after joining only the text "Mute" / "Unmute". */
class JoinBar(private val act: BaseActivity, private val s: Mg, private val onJoin: () -> Unit, private val onMute: () -> Unit) :
    FrameLayout(act) {
    private val button = FrameLayout(act)
    private val label = act.text("", Ty.labelLarge, s.onPrimary, 1)
    private val fill = GradientDrawable()
    private var joined = false
    private var fillColor = 0

    init {
        setBackgroundColor(s.surfaceContainer)
        fill.cornerRadius = act.dpf(20f)
        button.background = RippleDrawable(ColorStateList.valueOf(alpha(s.onSurface, 0.1f)), fill, rounded(Color.WHITE, act.dpf(20f)))
        label.gravity = Gravity.CENTER
        button.addView(label, flp(WRAP, WRAP, Gravity.CENTER))
        button.isClickable = true
        button.setOnClickListener { if (joined) onMute() else onJoin() }
        addView(button, flp(MATCH, act.dp(44)).apply { setMargins(act.dp(12), act.dp(8), act.dp(12), act.dp(8)) })
    }

    private var waiting = false

    /** A join request is waiting for the owner: grey, not clickable. */
    fun requested() {
        waiting = true
        joined = true
        fillColor = s.surfaceContainerHighest
        fill.setColor(fillColor)
        label.setTextColor(s.onSurfaceVariant)
        label.text = Tx6.joinRequested
        button.isClickable = false
    }

    fun set(isJoined: Boolean, muted: Boolean, animate: Boolean) {
        if (waiting) {
            waiting = false
            button.isClickable = true
        }
        val text = if (!isJoined) Txt.joinChannel else if (muted) Txt.unmute else Txt.mute
        val toFill = if (isJoined) alpha(s.primary, 0f) else s.primary
        val toText = if (isJoined) s.primary else s.onPrimary
        val changedKind = isJoined != joined
        joined = isJoined
        if (!animate) {
            fillColor = toFill
            fill.setColor(toFill)
            label.setTextColor(toText)
            label.text = text
            return
        }
        if (changedKind) {
            // The blue goes away, the label slides to the new one.
            val fromText = label.currentTextColor
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 320
                interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
                val ev = ArgbEvaluator()
                val from = fillColor
                addUpdateListener {
                    val t = it.animatedValue as Float
                    fillColor = ev.evaluate(t, from, toFill) as Int
                    fill.setColor(fillColor)
                    label.setTextColor(ev.evaluate(t, fromText, toText) as Int)
                }
                start()
            }
        }
        if (label.text.toString() != text) {
            label.animate().alpha(0f).translationY(-act.dpf(8f)).setDuration(110).withEndAction {
                label.text = text
                label.translationY = act.dpf(8f)
                label.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            }.start()
        }
    }
}

class V2ChannelActivity : BaseActivity() {
    private lateinit var ch: Channel
    private lateinit var headAvatar: AvatarView
    private lateinit var headTitle: TextView
    private lateinit var headSub: TextView
    private lateinit var normalBar: LinearLayout
    private lateinit var searchBar: LinearLayout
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
    private var composer: Composer? = null
    private val posts = ArrayList<PostView>()
    private var shownVersion = 0
    private var searching = false
    private var searchKey = ""
    private var results: List<PostView> = emptyList()
    private var resultIndex = 0
    private val handler = Handler(Looper.getMainLooper())
    private var pendingSearch: Runnable? = null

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
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setScreen(build(), s.surfaceContainer, s.surfaceContainer)
    }

    override fun onResume() {
        super.onResume()
        if (!::ch.isInitialized) return
        if (Demo.find(ch.id) == null) {
            finish()
            return
        }
        ch.muted = ChannelPrefs.muted(this, ch)
        joinBar?.set(ChannelPrefs.joined(this, ch), ch.muted, false)
        refreshHeader()
        if (ch.version != shownVersion) {
            shownVersion = ch.version
            renderPosts()
        }
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }

        // Top bar: normal (back, avatar, title, search / edit) and search (back, field, clear) in one place.
        val barHost = FrameLayout(this).apply { setBackgroundColor(s.surfaceContainer) }
        normalBar = topBar(s.surfaceContainer)
        normalBar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        val head = row().apply {
            background = rippleRound(s.onSurface, dpf(20f))
            isClickable = true
            setPadding(dp(4), dp(4), dp(8), dp(4))
            setOnClickListener { open(V2ChannelInfoActivity::class.java, ch.id) }
        }
        headAvatar = AvatarView(this, ch.title, 40, ch.photoPath)
        head.addView(headAvatar)
        val texts = column()
        headTitle = text(ch.title, Ty.titleMedium, s.onSurface, 1)
        headSub = text("", Ty.labelMedium, s.onSurfaceVariant, 1)
        texts.addView(headTitle)
        texts.addView(headSub)
        head.addView(texts, lp(0, WRAP, 1f).apply { marginStart = dp(10) })
        normalBar.addView(head, lp(0, WRAP, 1f))
        normalBar.addView(iconButton(R.drawable.ic_search, s.onSurfaceVariant, Txt.searchInChannel) { openSearch() })
        if (ch.owned) {
            normalBar.addView(iconButton(R.drawable.ic_edit, s.onSurfaceVariant, Txt.edit) { open(V2ChannelEditActivity::class.java, ch.id) })
        }
        barHost.addView(normalBar, flp(MATCH, dp(64)))

        searchBar = topBar(s.surfaceContainer).apply { visibility = View.GONE }
        searchBar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.close) { closeSearch() })
        searchInput = EditText(this).apply {
            hint = Txt.searchInChannel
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
        root.addView(barHost, lp(MATCH, dp(64)))
        refreshHeader()

        // History over the wallpaper.
        val history = FrameLayout(this)
        history.addView(WallpaperView(this, s), flp(MATCH, MATCH))
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
        }
        col = column().apply {
            gravity = Gravity.BOTTOM
            setPadding(0, dp(8), 0, dp(10))
        }
        renderPosts()
        scroll.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        history.addView(scroll, flp(MATCH, MATCH))
        root.addView(history, lp(MATCH, 0, 1f))
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }

        // Bottom: composer / join bar, and the search navigator in the same place.
        bottomHost = FrameLayout(this).apply { setBackgroundColor(s.surfaceContainer) }
        if (ch.owned) {
            val c = Composer(this, s, onAttach = { openPhotoSheet() }, onSend = { postText(it) })
            composer = c
            bottomHost.addView(c, flp(MATCH, WRAP))
        } else {
            val j = JoinBar(this, s, onJoin = { join() }, onMute = { toggleMute() })
            j.set(ChannelPrefs.joined(this, ch), ch.muted, false)
            joinBar = j
            bottomHost.addView(j, flp(MATCH, WRAP))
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
        root.addView(bottomHost, lp(MATCH, WRAP))
        return root
    }

    private fun refreshHeader() {
        headTitle.text = ch.title
        headAvatar.setTitle(ch.title)
        headAvatar.setPhoto(ch.photoPath)
        headSub.text = Fmt2.subscribers(ChannelPrefs.subscribers(this, ch))
    }

    /* ---------- posts ---------- */

    private fun renderPosts() {
        col.removeAllViews()
        posts.clear()
        if (ch.owned) col.addView(dateChip(Txt.channelCreated))
        val list = ch.posts
        list.forEachIndexed { i, post ->
            val older = list.getOrNull(i - 1)
            val newer = list.getOrNull(i + 1)
            if (older == null || !Fmt2.sameDay(post.date, older.date)) col.addView(dateChip(Fmt2.dayLabel(post.date)))
            val v = PostView(
                this, s, ch, post, sameBlock(post, older), sameBlock(post, newer),
                onMenu = { postMenu(it) },
                onOpenPhoto = { pv, from -> openPhoto(pv, from) },
                onDelete = if (ch.owned) ({ askDelete(post) }) else null,
            )
            posts.add(v)
            col.addView(v, lp(MATCH, WRAP).apply { topMargin = dp(2) })
        }
        if (searching && searchKey.isNotEmpty()) runSearch(searchInput.text.toString(), keepIndex = true)
    }

    private fun sameBlock(a: Post, b: Post?): Boolean =
        b != null && Fmt2.sameDay(a.date, b.date) && abs(a.date - b.date) <= 5 * 60L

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

    private fun postMenu(v: PostView) {
        val actions = ArrayList<SheetAction>()
        val plain = RichText.plain(v.text)
        if (plain.isNotBlank()) actions.add(SheetAction(Txt.copyText, R.drawable.ic_content_copy) { copyText(plain, Txt.messageCopied) })
        RichText.codes(v.text).firstOrNull()?.let { code ->
            actions.add(SheetAction(Txt.copyCode, R.drawable.ic_code) { copyText(code, Txt.codeCopied) })
        }
        v.photo?.let { src ->
            actions.add(SheetAction(Txt.openPhoto, R.drawable.ic_image) { openPhoto(v, v.photoView) })
            actions.add(SheetAction(Txt.saveToGallery, R.drawable.ic_download) {
                Gallery.save(this, src) { ok -> snack(if (ok) Txt.photoSaved else Txt.saveFailed) }
            })
        }
        if (ch.owned) actions.add(SheetAction(Txt.delete, R.drawable.ic_delete, danger = true) { askDelete(v.post) })
        if (actions.isNotEmpty()) ActionSheet(this, null, actions).show()
    }

    private fun openPhoto(v: PostView, from: View?) {
        val src = v.photo ?: return
        hideKeyboard()
        val sub = Fmt2.dayLabel(v.post.date) + " · " + Fmt2.messageTime(this, v.post.date)
        ChannelPhotoViewer(this, src, from, ch.title, sub, RichText.plain(v.text)).show()
    }

    /* ---------- join / mute ---------- */

    private fun join() {
        ChannelPrefs.setJoined(this, ch, true)
        joinBar?.set(true, ch.muted, true)
        refreshHeader()
        snack(Fmt2.format(Txt.joined, ch.title))
    }

    private fun toggleMute() {
        ChannelPrefs.setMuted(this, ch, !ch.muted)
        joinBar?.set(true, ch.muted, true)
    }

    /* ---------- your channel: write, photos, delete ---------- */

    private fun postText(text: String) {
        if (text.isEmpty()) return
        ch.posts.add(Post(ch.nextPostId(), System.currentTimeMillis() / 1000L, text))
        afterPosting(1)
    }

    private fun openPhotoSheet() {
        hideKeyboard()
        PhotoSheet(this, single = false, onSend = { uris, caption -> postPhotos(uris, caption) }).show()
    }

    private fun postPhotos(uris: List<Uri>, caption: String) {
        if (uris.isEmpty()) return
        snack(Txt.editorBusy)
        val app = applicationContext
        Thread {
            val paths = uris.mapNotNull { u ->
                val p = Images.importImage(app, u)
                // Edited copies were only temporary.
                if (u.scheme == "file") u.path?.let { if (it.startsWith(File(app.filesDir, "images").absolutePath)) Images.delete(it) }
                p
            }
            runOnUiThread {
                if (paths.isEmpty()) {
                    snack(Txt.cantOpenPhoto)
                    return@runOnUiThread
                }
                val now = System.currentTimeMillis() / 1000L
                paths.forEachIndexed { i, p ->
                    val text = if (i == paths.size - 1) caption else ""
                    ch.posts.add(Post(ch.nextPostId(), now, text, imagePath = p))
                }
                afterPosting(paths.size)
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
            val row = posts.firstOrNull { it.post === post }
            val done = {
                ch.posts.remove(post)
                Images.delete(post.imagePath)
                Demo.save(this)
                ch.version++
                shownVersion = ch.version
                renderPosts()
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

    private fun openSearch() {
        if (searching) return
        searching = true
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
        show.translationX = dpf(if (rtl) -12f else 12f) * (if (show === searchBar) 1f else -1f)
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
        if (searching) closeSearch() else super.onBackPressed()
    }
}
