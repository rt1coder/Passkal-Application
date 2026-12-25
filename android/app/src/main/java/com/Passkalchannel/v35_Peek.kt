// v35 Peek: hold a channel's picture in the list and its latest posts open in a card above the list (like Telegram).
// Only for looking: no playing, no downloading, no comments, no reactions. Tapping a photo, a video or a file
// opens the channel itself at that post.
package com.Passkalchannel

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.io.File

object ChannelPeek {
    fun show(a: V3Activity, ch: Channel) {
        val s = a.s
        val d = Dialog(a)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        if (ch.protect) d.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val card = a.column().apply {
            background = rounded(s.surface, a.dpf(26f))
            clipToOutline = true
            elevation = a.dpf(12f)
        }
        // The head: picture, name, members.
        val head = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
            setBackgroundColor(s.surfaceContainer)
            isClickable = true
            setOnClickListener { d.dismiss(); openAt(a, ch, null) }
        }
        head.addView(AvatarView(a, ch.title, 42, ch.photoPath), LinearLayout.LayoutParams(a.dp(42), a.dp(42)))
        val t = a.column()
        val nameRow = NameRow(a)
        nameRow.addView(a.text(ch.title, Ty.titleMedium, s.onSurface, 1).apply { ellipsize = android.text.TextUtils.TruncateAt.END; setSingleLine(true) }, LinearLayout.LayoutParams(WRAP, WRAP))
        if (ch.official || ch.verified) nameRow.addView(OfficialBadge(a), LinearLayout.LayoutParams(a.dp(16), a.dp(16)).apply { marginStart = a.dp(5) })
        EmojiStatus.into(a, ch, EmojiStatus.host(a, nameRow), 18, tap = false)
        t.addView(nameRow, LinearLayout.LayoutParams(MATCH, WRAP))
        t.addView(a.text(Fmt2.subscribers(ChannelPrefs.subscribers(a, ch)), Ty.bodySmall, s.onSurfaceVariant, 1))
        head.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        card.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))
        // The posts (newest at the bottom), on the channel's own background.
        val stage = FrameLayout(a)
        stage.addView(ChatBackdrop.view(a, s) ?: WallpaperView(a, s), FrameLayout.LayoutParams(MATCH, MATCH))
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
        val list = a.column().apply { setPadding(a.dp(10), a.dp(10), a.dp(10), a.dp(14)) }
        val posts = ch.posts.filter { it.pending == 0 }.sortedBy { it.date * 100000L + it.id }.takeLast(30)
        if (posts.isEmpty()) {
            list.addView(a.text(Tx35.peekEmpty, Ty.bodyMedium, s.onSurfaceVariant).apply {
                gravity = Gravity.CENTER
                setPadding(a.dp(16), a.dp(40), a.dp(16), a.dp(40))
            }, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        val w = (a.resources.displayMetrics.widthPixels * 0.9f).toInt()
        posts.forEach { p -> list.addView(bubble(a, s, ch, p, w - a.dp(60)) { d.dismiss(); openAt(a, ch, p) }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = a.dp(6) }) }
        scroll.addView(list)
        stage.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(stage, LinearLayout.LayoutParams(MATCH, 0, 1f))
        // Open the channel.
        val open = a.row().apply {
            gravity = Gravity.CENTER
            setBackgroundColor(s.surfaceContainer)
            minimumHeight = a.dp(52)
            isClickable = true
            background = rippleRect(s.primary, s.surfaceContainer)
            setOnClickListener { d.dismiss(); openAt(a, ch, null) }
        }
        open.addView(a.text(Tx35.peekOpen, Ty.labelLarge, s.primary, 1))
        card.addView(open, LinearLayout.LayoutParams(MATCH, WRAP))
        d.setContentView(card)
        d.window?.let { win ->
            win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = a.resources.displayMetrics
            win.setLayout(w, (dm.heightPixels * 0.72f).toInt())
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            win.setDimAmount(0.55f)
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                win.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                win.attributes = win.attributes.apply { blurBehindRadius = a.dp(18) }
            }
        }
        card.scaleX = 0.88f
        card.scaleY = 0.88f
        card.alpha = 0f
        d.show()
        Overlays.track(d)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).setInterpolator(android.view.animation.OvershootInterpolator(1.1f)).start()
        a.performHapticFeedback()
    }

    private fun openAt(a: V3Activity, ch: Channel, p: Post?) {
        ch.unread = 0
        if (p != null) JumpTo.set(ch.id, p)
        a.open(V3ChannelActivity::class.java, ch.id)
    }

    private fun V3Activity.performHapticFeedback() {
        window?.decorView?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    }

    /** One post, only to look at: its words (with their formatting), and a still picture of its media. */
    private fun bubble(a: V3Activity, s: Mg, ch: Channel, p: Post, maxW: Int, openIt: () -> Unit): View {
        val b = a.column().apply {
            background = rounded(s.surfaceContainerHigh, a.dpf(16f))
            clipToOutline = true
        }
        val m = p.media
        val pic = p.imagePath?.takeIf { File(it).exists() }
        if (m != null && (m.isPhoto || m.isVideo) || pic != null) {
            val iv = ImageView(a).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(s.surfaceContainerHighest)
                isClickable = true
                setOnClickListener { openIt() }
            }
            val ratio = if (m != null && m.w > 0 && m.h > 0) (m.h.toFloat() / m.w).coerceIn(0.5f, 1.4f) else 0.75f
            val box = FrameLayout(a)
            box.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
            if (m?.isVideo == true || p.album.size > 1) {
                box.addView(FrameLayout(a).apply {
                    background = oval(0x73000000)
                    addView(SvgIcon(a, if (m?.isVideo == true) Icons20.PLAY else Icons35.IMAGE, Color.WHITE), FrameLayout.LayoutParams(a.dp(22), a.dp(22), Gravity.CENTER))
                }, FrameLayout.LayoutParams(a.dp(44), a.dp(44), Gravity.CENTER))
            }
            b.addView(box, LinearLayout.LayoutParams(maxW, (maxW * ratio).toInt()))
            // The picture on this phone if it is here, otherwise its small preview (nothing is downloaded).
            val thumb = m?.thumb?.takeIf { it.isNotEmpty() }?.let { Thumbs6.decode(it) }
            if (thumb != null) iv.setImageBitmap(thumb)
            if (pic != null) Thread {
                val bmp = Images.load(pic, maxW)
                if (bmp != null) a.runOnUiThread { iv.setImageBitmap(bmp) }
            }.start()
        } else if (m != null && !m.isVoice) {
            val r = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(4))
                isClickable = true
                setOnClickListener { openIt() }
            }
            r.addView(IconBox.svg(a, s, Icons35.FILE, s.primary, IconBox.ROW, IconBox.ICON))
            r.addView(a.text(m.name.ifBlank { "file" } + " · " + FileStore.sizeText(m.size), Ty.bodyMedium, s.onSurface, 2), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = a.dp(10) })
            b.addView(r, LinearLayout.LayoutParams(WRAP, WRAP))
        } else if (m != null) {
            val r = a.row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(4)) }
            r.addView(IconBox.svg(a, s, Icons20.MIC, s.primary, IconBox.ROW, IconBox.ICON))
            r.addView(a.text(VideoThumbs.duration(m.dur * 1000L), Ty.bodyMedium, s.onSurface, 1), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = a.dp(10) })
            b.addView(r, LinearLayout.LayoutParams(WRAP, WRAP))
        }
        val text = if (p.call.isNotEmpty()) "" else p.text
        if (text.isNotBlank()) {
            val sp: CharSequence = if (p.ents.isNotEmpty()) Ents.render(s, text, p.ents) { } else text
            val tv = a.text(sp, Ty.bodyMedium, s.onSurface).apply {
                maxWidth = maxW
                maxLines = 12
                ellipsize = android.text.TextUtils.TruncateAt.END
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(2))
            }
            if (p.ents.isNotEmpty()) PkSpanCtx.host(tv)
            b.addView(tv, LinearLayout.LayoutParams(WRAP, WRAP))
        }
        b.addView(a.text(Time3.message(a, p.date), Ty.labelSmall, s.onSurfaceVariant, 1).apply {
            setPadding(a.dp(12), a.dp(2), a.dp(12), a.dp(8))
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.END })
        return b
    }
}
