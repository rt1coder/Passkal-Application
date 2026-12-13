// v35: a channel's media page with four sections: Media (photos and videos together) | Files | Links | Hashtags.
// Everything comes from the channel's posts (older pages are fetched as you scroll, one page at a time), and every
// item has "Show in channel", which goes straight to its post.
package com.Passkalchannel

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

/** "Go to this post" handed to the channel screen (it scrolls there and flashes the post). */
object JumpTo {
    private var ch = 0L
    private var post: Post? = null

    fun set(chId: Long, p: Post) {
        ch = chId
        post = p
    }

    fun take(chId: Long): Post? {
        if (ch != chId) return null
        val p = post
        post = null
        ch = 0L
        return p
    }

    fun open(a: V3Activity, chId: Long, p: Post) {
        set(chId, p)
        a.startActivity(Intent(a, V3ChannelActivity::class.java).putExtra("id", chId)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        a.finish()
    }
}

class V35SharedActivity : V3Activity() {
    private lateinit var ch: Channel
    private val posts = ArrayList<Post>()
    private var oldest = 0
    private var more = true
    private var loading = false
    private var tab = 0
    private val tabLabels = ArrayList<TextView>()
    private lateinit var indicator: View
    private lateinit var pageHost: FrameLayout
    private var pageScroll: ScrollView? = null

    private class Item(val post: Post, val m: CloudMedia)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ch = Demo.find(intent.getLongExtra("id", 0L)) ?: return finish()
        Secure6.set(this, !ch.isPublic)
        tab = intent.getIntExtra("tab", 0).coerceIn(0, 3)
        posts.addAll(ch.posts.filter { it.cloud && it.pending == 0 }.sortedByDescending { it.id })
        oldest = posts.minOfOrNull { it.id } ?: 0
        more = ch.cloud && Backend.REMOTE
        setScreen(build())
        pageHost.post { select(tab, false) }
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        val texts = column()
        texts.addView(text(Tx3.sharedMedia, Ty.titleLarge, s.onSurface, 1))
        texts.addView(text(ch.title, Ty.bodySmall, s.onSurfaceVariant, 1))
        bar.addView(texts, lp(0, WRAP, 1f))
        root.addView(bar)
        val tabs = FrameLayout(this)
        val tabRow = row()
        listOf(Tx3.media, Tx3.files, Tx35.sharedLinks, Tx35.sharedTags).forEachIndexed { i, label ->
            val t = text(label, Ty.titleSmall, s.onSurfaceVariant, 1).apply {
                gravity = Gravity.CENTER
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener { select(i, true) }
            }
            tabLabels.add(t)
            tabRow.addView(t, lp(0, dp(48), 1f))
        }
        tabs.addView(tabRow, flp(MATCH, dp(48)))
        indicator = View(this).apply { background = rounded(s.primary, dpf(3f)) }
        tabs.addView(indicator, flp(dp(48), dp(3), Gravity.BOTTOM or Gravity.LEFT))
        root.addView(tabs, lp(MATCH, dp(48)))
        root.addView(View(this).apply { setBackgroundColor(alpha(s.outlineVariant, 0.5f)) }, lp(MATCH, dp(1)))
        pageHost = FrameLayout(this)
        root.addView(pageHost, lp(MATCH, 0, 1f))
        return root
    }

    private fun select(i: Int, animate: Boolean) {
        val old = tab
        tab = i
        tabLabels.forEachIndexed { k, t -> t.setTextColor(if (k == i) s.primary else s.onSurfaceVariant) }
        val label = tabLabels[i]
        val w = label.width
        if (w > 0) {
            val lineW = (w * 0.5f).toInt()
            indicator.layoutParams = indicator.layoutParams.apply { width = lineW }
            val x = label.left + (w - lineW) / 2f
            if (animate) indicator.animate().translationX(x).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            else indicator.translationX = x
        }
        val page = page(i)
        pageHost.removeAllViews()
        pageHost.addView(page, flp(MATCH, MATCH))
        if (animate) {
            val dir = if ((i > old) != rtl3) 1 else -1
            page.alpha = 0f
            page.translationX = dpf(24f) * dir
            page.animate().alpha(1f).translationX(0f).setDuration(240).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }
        // Few items: look further back at once.
        if (count(i) < 12) loadMore()
    }

    /* ---------- collecting ---------- */

    private fun media(): List<Item> = posts.flatMap { p ->
        val list = if (p.album.isNotEmpty()) p.album else listOfNotNull(p.media)
        list.filter { it.isPhoto || (it.isVideo && !it.round) }.map { Item(p, it) }
    }

    private fun files(): List<Item> = posts.mapNotNull { p -> p.media?.takeIf { it.kind == "file" }?.let { Item(p, it) } }

    private val urlRx = Regex("https?://[^\\s<>\"'`]+", RegexOption.IGNORE_CASE)
    private val tagRx = Regex("(?<![\\p{L}\\p{N}_])#[\\p{L}\\p{N}_]{1,64}")

    private fun links(): List<Pair<Post, String>> {
        val out = ArrayList<Pair<Post, String>>()
        posts.forEach { p ->
            val seen = HashSet<String>()
            Ents.parse(p.ents).filter { it.t == "l" && it.u.isNotEmpty() }.forEach { if (seen.add(it.u)) out.add(p to it.u) }
            urlRx.findAll(p.text).forEach { m -> val u = m.value.trimEnd('.', ',', ')', '!', '?', '،'); if (seen.add(u)) out.add(p to u) }
        }
        return out
    }

    private fun tagged(): List<Pair<Post, List<String>>> = posts.mapNotNull { p ->
        val tags = tagRx.findAll(p.text).map { it.value }.distinct().toList()
        if (tags.isEmpty()) null else p to tags
    }

    private fun count(i: Int): Int = when (i) {
        0 -> media().size
        1 -> files().size
        2 -> links().size
        else -> tagged().size
    }

    private fun loadMore() {
        if (loading || !more || oldest <= 0) return
        loading = true
        Api.call(this, "POST", "/v1/posts/list", JSONObject().put("channel", ch.id).put("before", oldest)) { r ->
            loading = false
            if (isFinishing) return@call
            val arr = r.data?.optJSONArray("posts")
            if (!r.ok || arr == null) { more = false; return@call }
            if (arr.length() == 0) { more = false; refreshPage(); return@call }
            var added = 0
            for (k in 0 until arr.length()) {
                val p = Cloud.postFromServer(this, arr.getJSONObject(k))
                if (p.call.isNotEmpty() || posts.any { it.id == p.id }) continue
                posts.add(p)
                added++
            }
            posts.sortByDescending { it.id }
            oldest = posts.minOfOrNull { it.id } ?: 0
            if (added == 0) more = false
            refreshPage()
        }
    }

    private fun refreshPage() {
        val y = pageScroll?.scrollY ?: 0
        val page = page(tab)
        pageHost.removeAllViews()
        pageHost.addView(page, flp(MATCH, MATCH))
        pageScroll?.post { pageScroll?.scrollTo(0, y) }
        if (count(tab) < 12 && more) loadMore()
    }

    /* ---------- pages ---------- */

    private fun page(i: Int): View {
        val items = count(i)
        if (items == 0 && !more) return empty(i)
        val sv = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        pageScroll = sv
        val col = column().apply { setPadding(0, dp(2), 0, dp(24)) }
        when (i) {
            0 -> col.addView(grid())
            1 -> files().forEach { col.addView(fileRow(it)) }
            2 -> links().forEach { (p, u) -> col.addView(linkRow(p, u)) }
            else -> tagged().forEach { (p, t) -> col.addView(tagRow(p, t)) }
        }
        if (more) col.addView(LoadingIndicator(this, s.primary), lp(dp(36), dp(36)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(16) })
        sv.addView(col)
        sv.viewTreeObserver.addOnScrollChangedListener {
            if (sv.scrollY + sv.height > col.height - dp(600)) loadMore()
        }
        return sv
    }

    private fun empty(i: Int): View {
        val (icon, label) = when (i) {
            0 -> Icons35.IMAGE to Tx3.noMedia
            1 -> Icons35.FILE to Tx3.noSharedFiles
            2 -> Icons35.LINK to Tx35.sharedNoLinks
            else -> Icons35.HASH to Tx35.sharedNoTags
        }
        val col = column().apply { gravity = Gravity.CENTER; setPadding(dp(32), dp(32), dp(32), dp(32)) }
        col.addView(IconBox.svg(this, s, icon, s.primary, 80, 34))
        col.addView(text(label, Ty.titleMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = dp(16) })
        val box = FrameLayout(this)
        box.addView(col, flp(MATCH, WRAP, Gravity.CENTER))
        return box
    }

    private fun grid(): View {
        val list = media()
        val g = GridLayout(this).apply { columnCount = 3 }
        val side = (resources.displayMetrics.widthPixels - dp(8)) / 3
        list.forEach { it -> g.addView(cell(it, side), GridLayout.LayoutParams().apply { width = side; height = side; setMargins(dp(1), dp(1), dp(1), dp(1)) }) }
        return g
    }

    private fun cell(it: Item, side: Int): View {
        val f = FrameLayout(this).apply { setBackgroundColor(s.surfaceContainerHigh) }
        val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        Thumbs6.decode(it.m.thumb)?.let { b -> iv.setImageBitmap(b) }
        f.addView(iv, flp(MATCH, MATCH))
        if (it.m.isPhoto) {
            MediaFiles.cached(this, it.m)?.let { path -> Thread { val b = Images.load(path, side); runOnUiThread { if (b != null) iv.setImageBitmap(b) } }.start() }
        } else {
            VideoGet.ready(this, it.m)?.let { file -> Thread { val b = VideoThumbs.load(file.absolutePath, side); runOnUiThread { if (b != null) iv.setImageBitmap(b) } }.start() }
            f.addView(FrameLayout(this).apply {
                background = oval(0x73000000)
                addView(SvgIcon(this@V35SharedActivity, Icons20.PLAY, Color.WHITE), flp(dp(20), dp(20), Gravity.CENTER))
            }, flp(dp(38), dp(38), Gravity.CENTER))
            if (it.m.dur > 0) f.addView(text(timeText(it.m.dur.toLong()), Ty.labelSmall, Color.WHITE, 1).apply {
                background = rounded(0x73000000, dpf(8f))
                setPadding(dp(6), dp(1), dp(6), dp(1))
            }, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
        // ⋮ on every item: show it in the channel.
        lateinit var dots: View
        dots = FrameLayout(this).apply {
            background = ripple(Color.WHITE, oval(0x59000000), oval(Color.WHITE))
            isClickable = true
            contentDescription = Txt.more
            addView(SvgIcon(this@V35SharedActivity, Icons35.MORE, Color.WHITE), flp(dp(16), dp(16), Gravity.CENTER))
            setOnClickListener { _ -> itemMenu(dots, it.post) }
        }
        f.addView(dots, flp(dp(28), dp(28), Gravity.TOP or Gravity.END).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        f.isClickable = true
        f.foreground = rippleRect(Color.WHITE)
        f.setOnClickListener { _ -> openMedia(it, iv) }
        f.setOnLongClickListener { _ -> itemMenu(dots, it.post); true }
        return f
    }

    private fun openMedia(it: Item, from: ImageView) {
        if (!Once.ok("shared_open_" + it.m.id)) return
        if (it.m.isVideo) {
            VideoHand.fromShared = true
            return VideoOpen.open(this, ch, it.post, it.m)
        }
        val target = MediaFiles.target(this, it.m.id, "photo", "")
        if (target.exists() && target.length() > 0) return PhotoViewer(this, PhotoSource.file(target.absolutePath), from).show()
        note(Tx35.dmDownloading)
        Transfer.download(this, it.m.id, target, it.m.size, {}) { ok ->
            if (isFinishing) return@download
            if (ok) PhotoViewer(this, PhotoSource.file(target.absolutePath), from).show() else errorNote(Tx6.downloadFailed)
        }
    }

    private fun itemMenu(anchor: View, p: Post) {
        TopMenu.show(this, s, anchor, listOf(SheetAction(Tx35.sharedShow, R.drawable.ic_chat) { JumpTo.open(this, ch.id, p) }))
    }

    private fun goButton(p: Post): View = FrameLayout(this).apply {
        background = rippleRound(s.primary, dpf(18f), alpha(s.primary, 0.12f))
        isClickable = true
        contentDescription = Tx35.sharedShow
        addView(SvgIcon(this@V35SharedActivity, Icons35.ARROW_DOWN, s.primary).apply { rotation = if (rtl3) 90f else -90f }, flp(dp(18), dp(18), Gravity.CENTER))
        setOnClickListener { JumpTo.open(this@V35SharedActivity, ch.id, p) }
    }

    private fun fileRow(it: Item): View {
        val r = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(12), dp(10))
            minimumHeight = dp(68)
            background = rippleRect(s.onSurface)
            isClickable = true
        }
        r.addView(FileIcon(this, it.m.name, 46))
        val t = column()
        t.addView(text(it.m.name.ifEmpty { "file" }, Ty.bodyLarge, s.onSurface, 1).apply {
            ellipsize = TextUtils.TruncateAt.MIDDLE
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        })
        t.addView(text(FileStore.sizeText(it.m.size) + " · " + Time3.day(this, it.post.date), Ty.bodySmall, s.onSurfaceVariant, 1))
        r.addView(t, lp(0, WRAP, 1f).apply { marginStart = dp(14); marginEnd = dp(8) })
        r.addView(goButton(it.post), lp(dp(36), dp(36)))
        r.setOnClickListener { _ ->
            val target = MediaFiles.target(this, it.m.id, it.m.kind, it.m.name)
            val att = Attachment("file", target.absolutePath, it.m.name, it.m.size, it.m.mime)
            if (target.exists() && target.length() == it.m.size) FileSafety.open(this, att)
            else {
                note(Tx35.dmDownloading)
                Transfer.download(this, it.m.id, target, it.m.size, {}, big = true) { ok -> if (!isFinishing) { if (ok) FileSafety.open(this, att) else errorNote(Tx6.downloadFailed) } }
            }
        }
        return r
    }

    private fun linkRow(p: Post, u: String): View {
        val r = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(12), dp(10))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { LinkGuard.open(this@V35SharedActivity, s, u) }
            setOnLongClickListener { copyNote(u, Txt.copied); true }
        }
        val host = u.substringAfter("://").substringBefore('/').removePrefix("www.")
        val letter = host.firstOrNull()?.uppercaseChar()?.toString() ?: "#"
        r.addView(text(letter, Ty.titleMedium, s.onPrimaryContainer, 1).apply {
            gravity = Gravity.CENTER
            background = rounded(s.primaryContainer, dpf(14f))
        }, lp(dp(46), dp(46)))
        val t = column()
        t.addView(text(host, Ty.bodyLarge, s.onSurface, 1))
        t.addView(text(u, Ty.bodySmall, s.primary, 1).apply { ellipsize = TextUtils.TruncateAt.MIDDLE; textDirection = View.TEXT_DIRECTION_LTR })
        val snippet = p.text.replace('\n', ' ').trim()
        if (snippet.isNotEmpty() && snippet != u) t.addView(text(snippet, Ty.bodySmall, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
        r.addView(t, lp(0, WRAP, 1f).apply { marginStart = dp(14); marginEnd = dp(8) })
        r.addView(goButton(p), lp(dp(36), dp(36)))
        return r
    }

    private fun tagRow(p: Post, tags: List<String>): View {
        val r = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(12), dp(10))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { JumpTo.open(this@V35SharedActivity, ch.id, p) }
        }
        r.addView(IconBox.svg(this, s, Icons35.HASH, s.tertiary, 46, 22))
        val t = column()
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tags.take(4).forEach { tag ->
            chips.addView(text(tag, Ty.labelLarge, s.primary, 1).apply {
                setPadding(dp(8), dp(2), dp(8), dp(2))
                background = rounded(alpha(s.primary, 0.1f), dpf(10f))
            }, lp(WRAP, WRAP).apply { marginEnd = dp(6) })
        }
        if (tags.size > 4) chips.addView(text("+" + (tags.size - 4), Ty.labelLarge, s.onSurfaceVariant, 1))
        t.addView(chips)
        t.addView(text(p.text.replace('\n', ' ').trim(), Ty.bodySmall, s.onSurfaceVariant, 2).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }, lp(MATCH, WRAP).apply { topMargin = dp(4) })
        t.addView(text(Time3.day(this, p.date), Ty.labelSmall, s.onSurfaceVariant, 1))
        r.addView(t, lp(0, WRAP, 1f).apply { marginStart = dp(14); marginEnd = dp(8) })
        r.addView(goButton(p), lp(dp(36), dp(36)))
        return r
    }

    override fun onResume() {
        super.onResume()
        VideoHand.fromShared = false
    }
}
