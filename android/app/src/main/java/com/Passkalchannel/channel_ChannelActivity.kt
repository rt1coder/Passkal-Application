// Screen: one channel. Demo channels: read + Mute bar. Your channels: write bar (text + photos),
// delete button next to each post, tap the header for info / edit.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs

class ChannelActivity : AppCompatActivity() {

    private companion object {
        const val PICK_PHOTO = 42
    }

    private lateinit var s: Mg
    private lateinit var ch: Channel
    private var muteButton: TextView? = null
    private var composer: ChannelComposer? = null
    private lateinit var headAvatar: AvatarView
    private lateinit var headTitle: TextView
    private lateinit var headSub: TextView
    private lateinit var scroll: ScrollView
    private lateinit var col: LinearLayout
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
        systemBars(s, s.surfaceContainer, s.surfaceContainer)
        setContentView(build())
    }

    override fun onResume() {
        super.onResume()
        if (!::ch.isInitialized) return
        // Deleted from the info screen -> leave too.
        if (Demo.find(ch.id) == null) {
            finish()
            return
        }
        muteButton?.text = if (ch.muted) Str.unmute else Str.mute
        if (ch.version != shownVersion) {
            shownVersion = ch.version
            refreshHeader()
        }
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }

        // Top bar (surfaceContainer): back, avatar 38dp + title / subscribers, search.
        val bar = topBar(s.surfaceContainer)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Str.back) { finish() })
        val head = row().apply {
            isClickable = true
            setOnClickListener { openInfo() }
        }
        headAvatar = AvatarView(this, ch.title, 38, ch.photoPath)
        head.addView(headAvatar)
        val texts = column()
        headTitle = text(ch.title, Ty.titleMedium, s.onSurface, 1)
        headSub = text("", Ty.labelMedium, s.onSurfaceVariant, 1)
        texts.addView(headTitle)
        texts.addView(headSub)
        head.addView(texts, lp(0, WRAP, 1f).apply { marginStart = dp(10) })
        bar.addView(head, lp(0, MATCH, 1f))
        if (ch.owned) {
            bar.addView(iconButton(R.drawable.ic_edit, s.onSurfaceVariant, Str.edit) {
                startActivity(Intent(this, ChannelEditActivity::class.java).putExtra("id", ch.id))
            })
        } else {
            bar.addView(iconButton(R.drawable.ic_search, s.onSurfaceVariant, Str.search) {
                Toast.makeText(this, Str.comingSoon, Toast.LENGTH_SHORT).show()
            })
        }
        root.addView(bar)
        refreshHeader()

        // History over the Monogram wallpaper.
        val history = FrameLayout(this)
        history.addView(WallpaperView(this, s), flp(MATCH, MATCH))
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true }
        col = column().apply {
            gravity = Gravity.BOTTOM
            setPadding(0, dp(8), 0, dp(8))
        }
        renderPosts()
        scroll.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        history.addView(scroll, flp(MATCH, MATCH))
        root.addView(history, lp(MATCH, 0, 1f))
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }

        if (ch.owned) {
            // Your channel: write bar.
            val c = ChannelComposer(this, s, onPickPhoto = { pickPhoto() }, onSend = { text, path -> post(text, path) })
            composer = c
            root.addView(c, lp(MATCH, WRAP))
        } else {
            // Read-only bar: filled pill button "Mute" / "Unmute" on surfaceContainer.
            val bottom = FrameLayout(this).apply { setBackgroundColor(s.surfaceContainer) }
            val mb = filledButton(if (ch.muted) Str.unmute else Str.mute, s, 40) {
                ch.muted = !ch.muted
                muteButton?.text = if (ch.muted) Str.unmute else Str.mute
            }
            mb.style(Ty.labelLarge, s.onPrimary)
            muteButton = mb
            bottom.addView(mb, flp(MATCH, WRAP).apply { setMargins(dp(12), dp(8), dp(12), dp(8)) })
            root.addView(bottom, lp(MATCH, WRAP))
        }
        return root
    }

    private fun refreshHeader() {
        headTitle.text = ch.title
        headAvatar.setTitle(ch.title)
        headAvatar.setPhoto(ch.photoPath)
        headSub.text = if (ch.subscribers == 1) Str.oneSubscriber else Fmt.subscribers(ch.subscribers)
    }

    /** Draws every post again (date chips, bubble grouping). */
    private fun renderPosts() {
        col.removeAllViews()
        if (ch.owned) col.addView(dateChip(Str.channelCreated))
        val posts = ch.posts
        posts.forEachIndexed { i, post ->
            val older = posts.getOrNull(i - 1)
            val newer = posts.getOrNull(i + 1)
            if (older == null || !Fmt.sameDay(post.date, older.date)) col.addView(dateChip(Fmt.dayLabel(post.date)))
            col.addView(rowFor(post, sameBlock(post, older), sameBlock(post, newer)), lp(MATCH, WRAP).apply {
                topMargin = dp(2)
            })
        }
    }

    private fun rowFor(post: Post, joinsOlder: Boolean, joinsNewer: Boolean): PostRow =
        PostRow(this, s, post, joinsOlder, joinsNewer, onDelete = if (ch.owned) ({ askDelete(post) }) else null)

    private fun sameBlock(a: Post, b: Post?): Boolean =
        b != null && Fmt.sameDay(a.date, b.date) && abs(a.date - b.date) <= 5 * 60L

    private fun dateChip(label: String): View {
        val box = FrameLayout(this).apply { setPadding(0, dp(10), 0, dp(10)) }
        val chip = text(label, Ty.labelMedium, s.onSurfaceVariant).apply {
            gravity = Gravity.CENTER
            background = rounded(alpha(s.surfaceContainerHigh, 0.8f), dpf(16f))
            setPadding(dp(14), dp(4), dp(14), dp(4))
        }
        box.addView(chip, flp(WRAP, WRAP, Gravity.CENTER))
        return box
    }

    /* ---------- your channel: post, photo, delete ---------- */

    private fun post(text: String, imagePath: String?) {
        if (text.isEmpty() && imagePath == null) return
        val p = Post(ch.nextPostId(), System.currentTimeMillis() / 1000L, text, imagePath = imagePath)
        ch.posts.add(p)
        Demo.save(this)
        renderPosts()
        // The new bubble rises in from the bottom.
        val newRow = (0 until col.childCount).map { col.getChildAt(it) }.lastOrNull { it is PostRow }
        newRow?.let { v ->
            v.alpha = 0f
            v.translationY = dpf(24f)
            v.animate().translationY(0f).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            v.fadeTo(1f, 180)
        }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun askDelete(post: Post) {
        MgDialog.show(this, s, Str.deletePostTitle, Str.deletePostBody, Str.delete, Str.cancel) {
            val row = (0 until col.childCount).map { col.getChildAt(it) }.firstOrNull { it is PostRow && it.post === post }
            val finish = {
                ch.posts.remove(post)
                Images.delete(post.imagePath)
                Demo.save(this)
                renderPosts()
            }
            if (row == null) {
                finish()
            } else {
                // Fade + shrink, then collapse the gap.
                row.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(160).start()
                val h = row.height
                ValueAnimator.ofInt(h, 0).apply {
                    startDelay = 120
                    duration = 180
                    addUpdateListener {
                        row.layoutParams = row.layoutParams.apply { height = it.animatedValue as Int }
                    }
                    start()
                }
                row.postDelayed({ finish() }, 320)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun pickPhoto() {
        val i = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            startActivityForResult(Intent.createChooser(i, Str.attachPhoto), PICK_PHOTO)
        } catch (e: Throwable) { Watch.caught(e, "channel_ChannelActivity.kt:229");
            Toast.makeText(this, e.message ?: "", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != PICK_PHOTO || resultCode != Activity.RESULT_OK || uri == null) return
        Thread {
            val path = Images.importImage(applicationContext, uri)
            runOnUiThread {
                if (path == null) Toast.makeText(this, "Could not open the picture", Toast.LENGTH_SHORT).show()
                else composer?.setAttachment(path)
            }
        }.start()
    }

    private fun openInfo() {
        startActivity(Intent(this, ChannelInfoActivity::class.java).putExtra("id", ch.id))
    }
}
