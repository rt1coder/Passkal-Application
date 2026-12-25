// Shared media of a channel: two tabs, Media (photos + videos in a 3-column grid) and Files
// (list). Tap a photo → viewer, a video → player, a file → open. Same style, sliding tab line.
package com.Passkalchannel

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ScrollView
import android.widget.TextView

class MediaEntry(val post: Post, val photo: PhotoSource?, val att: Attachment?)

object SharedMedia {
    class Result(val media: List<MediaEntry>, val files: List<MediaEntry>)

    /** Newest first. */
    fun collect(ctx: Context, ch: Channel): Result {
        val media = ArrayList<MediaEntry>()
        val files = ArrayList<MediaEntry>()
        ch.posts.reversed().forEach { p ->
            val photo = DemoMedia.asset(ch, p)?.let { PhotoSource.asset(it) } ?: p.imagePath?.let { PhotoSource.file(it) }
            val att = AttachStore.get(ctx, ch, p)
            when {
                photo != null -> media.add(MediaEntry(p, photo, null))
                att != null && att.isVideo -> media.add(MediaEntry(p, null, att))
                att != null -> files.add(MediaEntry(p, null, att))
            }
        }
        return Result(media, files)
    }
}

class V3SharedMediaActivity : V3Activity() {
    private lateinit var ch: Channel
    private lateinit var result: SharedMedia.Result
    private val tabLabels = ArrayList<TextView>()
    private lateinit var indicator: View
    private lateinit var pageHost: FrameLayout
    private var tab = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Demo.load(this)
        val found = Demo.find(intent.getLongExtra("id", 0L))
        if (found == null) {
            finish()
            return
        }
        ch = found
        Secure6.set(this, ch.protect)
        result = SharedMedia.collect(this, ch)
        tab = if (Rules6.FILES_ON) intent.getIntExtra("tab", 0).coerceIn(0, 1) else 0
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

        // Tabs with a sliding line under the chosen one.
        val tabs = FrameLayout(this)
        val tabRow = row()
        listOf(Tx3.media + "  " + result.media.size, Tx3.files + "  " + result.files.size).forEachIndexed { i, label ->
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
        // Files are off for now: only the Media page, no tab bar.
        if (!Rules6.FILES_ON) tabs.visibility = View.GONE
        root.addView(View(this).apply { setBackgroundColor(alpha(s.outlineVariant, 0.5f)) }, lp(MATCH, dp(1)))

        pageHost = FrameLayout(this)
        root.addView(pageHost, lp(MATCH, 0, 1f))
        return root
    }

    private fun select(i: Int, animate: Boolean) {
        val oldTab = tab
        tab = i
        tabLabels.forEachIndexed { k, t -> t.setTextColor(if (k == i) s.primary else s.onSurfaceVariant) }
        val label = tabLabels[i]
        val w = label.width
        if (w > 0) {
            val lineW = (w * 0.5f).toInt()
            val p = indicator.layoutParams
            p.width = lineW
            indicator.layoutParams = p
            val x = label.left + (w - lineW) / 2f
            if (animate) {
                indicator.animate().translationX(x).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            } else {
                indicator.translationX = x
            }
        }
        val page = if (i == 0) mediaPage() else filesPage()
        pageHost.removeAllViews()
        pageHost.addView(page, flp(MATCH, MATCH))
        if (animate) {
            val dir = if ((i > oldTab) != rtl3) 1 else -1
            page.alpha = 0f
            page.translationX = dpf(24f) * dir
            page.animate().alpha(1f).translationX(0f).setDuration(240).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }
    }

    private fun emptyPage(iconRes: Int, label: String): View {
        val col = column().apply {
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        val badge = FrameLayout(this).apply { background = rounded(s.secondaryContainer, dpf(28f)) }
        badge.addView(icon(iconRes, s.onSecondaryContainer, 32), flp(dp(32), dp(32), Gravity.CENTER))
        col.addView(badge, lp(dp(80), dp(80)))
        col.addView(text(label, Ty.titleMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = dp(16) })
        val box = FrameLayout(this)
        box.addView(col, flp(MATCH, WRAP, Gravity.CENTER))
        return box
    }

    /* ---------- Media: grid ---------- */

    private fun mediaPage(): View {
        if (result.media.isEmpty()) return emptyPage(R.drawable.ic_photo_library, Tx3.noMedia)
        val grid = GridView(this).apply {
            numColumns = 3
            horizontalSpacing = dp(2)
            verticalSpacing = dp(2)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
            setPadding(dp(2), dp(2), dp(2), dp(2))
            clipToPadding = false
        }
        val px = dp(140)
        grid.adapter = object : BaseAdapter() {
            override fun getCount(): Int = result.media.size
            override fun getItem(position: Int): Any = result.media[position]
            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val e = result.media[position]
                val cell = PhotoCell(this@V3SharedMediaActivity, s, true)
                val r = 0f
                cell.image.setCorners(r, r, r, r)
                cell.background = ColorDrawable(s.surfaceContainerHigh)
                val ph = e.photo
                val att = e.att
                if (ph != null) {
                    val ready = DownloadPrefs.ready(this@V3SharedMediaActivity, ch, e.post)
                    val key = "m:" + ph.key + (if (ready) "" else ":s")
                    cell.tag = key
                    Thumbs.load(this@V3SharedMediaActivity, key, px, { ph.load(this@V3SharedMediaActivity, if (ready) px else 24) }) { b ->
                        if (cell.tag == key) cell.setBitmap(b, true)
                    }
                    if (!ready) {
                        val d = FrameLayout(this@V3SharedMediaActivity).apply { background = oval(0x80000000.toInt()) }
                        d.addView(icon(R.drawable.ic_download, Color.WHITE, 20), flp(dp(20), dp(20), Gravity.CENTER))
                        cell.addView(d, flp(dp(36), dp(36), Gravity.CENTER))
                    }
                    cell.setOnClickListener {
                        DownloadPrefs.markDownloaded(this@V3SharedMediaActivity, ch, e.post)
                        val sub = Time3.day(this@V3SharedMediaActivity, e.post.date) + " · " + Time3.message(this@V3SharedMediaActivity, e.post.date)
                        ChannelPhotoViewer3(this@V3SharedMediaActivity, ph, cell.image, ch.title, sub, RichText.plain(DemoText3.of(ch, e.post)), !ch.protect).show()
                    }
                } else if (att != null) {
                    cell.tag = att.path
                    VideoThumbs.cached(att.path)?.let { cell.setBitmap(it, false) } ?: Thread {
                        val b = VideoThumbs.load(att.path, px)
                        runOnUiThread { if (cell.tag == att.path) cell.setBitmap(b, true) }
                    }.start()
                    val play = FrameLayout(this@V3SharedMediaActivity).apply { background = oval(0x73000000) }
                    play.addView(icon(R.drawable.ic_play, Color.WHITE, 22), flp(dp(22), dp(22), Gravity.CENTER))
                    cell.addView(play, flp(dp(40), dp(40), Gravity.CENTER))
                    if (att.durationMs > 0) {
                        cell.addView(text(VideoThumbs.duration(att.durationMs), Ty.labelSmall, Color.WHITE, 1).apply {
                            background = rounded(0x73000000, dpf(8f))
                            setPadding(dp(6), dp(1), dp(6), dp(1))
                        }, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
                    }
                    cell.setOnClickListener { FileStore.open(this@V3SharedMediaActivity, att) }
                }
                return cell
            }
        }
        return grid
    }

    /* ---------- Files: list ---------- */

    private fun filesPage(): View {
        if (result.files.isEmpty()) return emptyPage(R.drawable.ic_file, Tx3.noSharedFiles)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(0, dp(4), 0, dp(16)) }
        result.files.forEach { e ->
            val a = e.att ?: return@forEach
            val r = row().apply {
                setPadding(dp(16), dp(10), dp(16), dp(10))
                minimumHeight = dp(68)
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener { FileStore.open(this@V3SharedMediaActivity, a) }
            }
            r.addView(FileIcon(this, a.name, 46))
            val texts = column()
            texts.addView(text(a.name, Ty.bodyLarge, s.onSurface, 1).apply {
                ellipsize = TextUtils.TruncateAt.MIDDLE
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            })
            texts.addView(text(FileStore.sizeText(a.size) + " · " + Time3.day(this, e.post.date), Ty.bodySmall, s.onSurfaceVariant, 1))
            r.addView(texts, lp(0, WRAP, 1f).apply { marginStart = dp(14) })
            col.addView(r, lp(MATCH, WRAP))
        }
        scroll.addView(col)
        return scroll
    }
}
