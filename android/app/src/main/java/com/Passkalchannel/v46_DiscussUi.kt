// v46: the look of discussions (comments), drawn after the way Telegram Android shows a channel post's comments:
// the comments bar under a post (faces 24 dp, 17 dp apart, ringed with the bubble colour; the count; an arrow),
// the original post on top of its comments, small floating chips ("Discussion started", dates, loading), the empty
// state, and the floating box at the bottom. Only the look lives here: loading, sending and every action stay in
// v30_Discuss.kt as they were.
package com.Passkalchannel

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils

object Discuss46 {
    /** A reply arrow (Material "reply", Apache 2.0): points back, mirrored for right-to-left languages. */
    private const val REPLY = "M10,9V5l-7,7 7,7v-4.1c5,0 8.5,1.6 11,5.1 -1,-5 -4,-10 -11,-11z"

    /** Bubble corners, as the channel's own bubbles. */
    const val BIG = 17f
    const val SMALL = 6f
    const val TAIL = 7

    /** The comment box's colour: the same as the channel's own box at the bottom. */
    fun pill(s: Mg): Int = if (s.dark) s.surfaceContainerHigh else s.surface

    /** Your own comments: the same fill as a channel message bubble. */
    fun ownFill(s: Mg): Int = MessageBubble.fill(s)

    /** A person's name colour: the same colour every time, a little deeper on light bubbles so it can be read. */
    fun nameColor(s: Mg, uid: String): Int {
        val c = NameColors.of(uid)
        return if (s.dark) c else ColorUtils.blendARGB(c, Color.BLACK, 0.30f)
    }

    fun replyIcon(ctx: Context, color: Int): SvgIcon = SvgIcon(ctx, REPLY, color).apply {
        if (ctx.isRtl3()) scaleX = -1f
    }

    /** A ripple that stays inside the bottom corners of a post's bubble (the comments bar is its last row). */
    fun bottomRipple(ctx: Context, s: Mg): android.graphics.drawable.RippleDrawable {
        val end = ctx.dpf(18f)
        val start = ctx.dpf(SMALL)
        val rtl = ctx.isRtl3()
        val mask = rounded(Color.WHITE, 0f, 0f, if (rtl) start else end, if (rtl) end else start)
        return ripple(s.accent, null, mask)
    }

    /** The last faces that commented: 24 dp each, 17 dp apart, each ringed with the bubble colour; the first on top. */
    fun faces(a: V3Activity, s: Mg, keys: List<String>): FrameLayout {
        val box = FrameLayout(a).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        for (i in keys.indices.reversed()) {
            val ring = FrameLayout(a).apply {
                background = oval(s.surfaceContainerHigh)
                val p = a.dp(1.5f)
                setPadding(p, p, p, p)
            }
            val f = AvatarView(a, "?", 24)
            if (keys[i].isNotEmpty()) RoomPics.into(a, keys[i], f)
            ring.addView(f, FrameLayout.LayoutParams(MATCH, MATCH))
            box.addView(ring, FrameLayout.LayoutParams(a.dp(27), a.dp(27)).apply { marginStart = a.dp(17) * i })
        }
        return box
    }

    /** Width of [faces] for [n] faces. */
    fun facesWidth(a: Context, n: Int): Int = a.dp(27 + 17 * (n - 1).coerceAtLeast(0))

    /** A small floating chip in the middle (dates, "Discussion started"), as the channel's date chips. */
    fun chip(a: V3Activity, s: Mg, label: String): View {
        val box = FrameLayout(a).apply { setPadding(0, a.dp(8), 0, a.dp(8)) }
        val chip = a.text(label, Ty.labelMedium, s.onSurfaceVariant, 1).apply {
            gravity = Gravity.CENTER
            background = rounded(alpha(s.surfaceContainerHigh, 0.88f), a.dpf(16f))
            setPadding(a.dp(14), a.dp(4), a.dp(14), a.dp(4))
        }
        box.addView(chip, flp(WRAP, WRAP, Gravity.CENTER))
        return box
    }

    /** Before the first answer: a chip that turns while the comments come (or says it will try again). */
    fun loading(a: V3Activity, s: Mg, failed: Boolean): View {
        val box = FrameLayout(a).apply { setPadding(a.dp(16), a.dp(20), a.dp(16), a.dp(8)) }
        val chip = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(alpha(s.surfaceContainerHigh, 0.88f), a.dpf(18f))
            setPadding(a.dp(12), a.dp(7), a.dp(16), a.dp(7))
        }
        if (failed) {
            chip.addView(a.icon(R.drawable.ic_refresh, s.onSurfaceVariant, 18))
        } else {
            chip.addView(LoadingIndicator(a, s.primary), lp(a.dp(20), a.dp(20)))
        }
        chip.addView(a.text(if (failed) Tx46u.loadError else Tx46u.loading, Ty.labelMedium, s.onSurfaceVariant, 2), lp(WRAP, WRAP).apply { marginStart = a.dp(8) })
        box.addView(chip, flp(WRAP, WRAP, Gravity.CENTER))
        return box
    }

    /** No comments yet: a soft card in the middle with the chat mark. */
    fun empty(a: V3Activity, s: Mg): View {
        val box = FrameLayout(a).apply { setPadding(a.dp(24), a.dp(24), a.dp(24), a.dp(8)) }
        val card = a.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(alpha(s.surfaceContainerHigh, 0.92f), a.dpf(22f))
            setPadding(a.dp(24), a.dp(20), a.dp(24), a.dp(20))
        }
        val disc = FrameLayout(a).apply { background = oval(alpha(s.accent, 0.14f)) }
        disc.addView(SvgIcon(a, Icons20.CHAT, s.accent), flp(a.dp(28), a.dp(28), Gravity.CENTER))
        card.addView(disc, lp(a.dp(60), a.dp(60)))
        card.addView(a.text(Tx6.cmtEmpty, Ty.bodyMedium, s.onSurface, 3).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }, lp(WRAP, WRAP).apply { topMargin = a.dp(12) })
        box.addView(card, flp(WRAP, WRAP, Gravity.CENTER))
        return box
    }

    /**
     * The post itself, on top of its comments: the channel's picture and name, when it was posted, a small
     * picture when the post has one, and its words (a few lines; a tap shows all of them).
     */
    fun postCard(a: V3Activity, s: Mg, ch: Channel, post: Post?, fallback: String, open: Boolean, onToggle: (Boolean) -> Unit): View {
        val card = a.column().apply {
            background = rounded(s.surfaceContainerHigh, a.dpf(BIG))
            setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10))
        }
        val head = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        // Size 40 as in the channel's own header: its picture is usually ready in memory already.
        head.addView(AvatarView(a, ch.title, 40, ch.photoPath), lp(a.dp(38), a.dp(38)))
        val names = a.column()
        val nameRow = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        nameRow.addView(a.text(ch.title, Ty.titleSmall, s.accent, 1).apply { style(Ty.titleSmall, s.accent, 600) }, lp(WRAP, WRAP))
        if (ch.official || ch.verified) nameRow.addView(OfficialBadge(a), lp(a.dp(15), a.dp(15)).apply { marginStart = a.dp(4) })
        EmojiStatus.into(a, ch, EmojiStatus.host(a, nameRow), 16, tap = false)
        names.addView(nameRow)
        if (post != null && post.date > 0L) {
            val whenText = Time3.day(a, post.date) + " · " + Time3.message(a, post.date)
            names.addView(a.text(whenText, Ty.labelSmall, s.onSurfaceVariant, 1), lp(WRAP, WRAP).apply { topMargin = a.dp(1) })
        }
        head.addView(names, lp(0, WRAP, 1f).apply { marginStart = a.dp(10) })
        thumb(a, post)?.let { head.addView(it, lp(a.dp(44), a.dp(44)).apply { marginStart = a.dp(10) }) }
        card.addView(head, lp(MATCH, WRAP))

        val words = post?.let { RichText.plain(it.text).trim() }.orEmpty()
        val collapsed = 6
        // The caption keeps the post's own formatting and moving emoji, as in the channel.
        val rich = post != null && post.ents.isNotEmpty() && post.text.isNotBlank()
        val shownSp: CharSequence = when {
            rich -> Ents.render(s, post!!.text, post.ents) { url -> LinkGuard.open(a, s, url) }
            words.isNotEmpty() -> RichText3.paragraph(s, words) { url -> LinkGuard.open(a, s, url) }
            else -> fallback
        }
        val bodyColor = if (words.isEmpty() && !rich) s.onSurfaceVariant else s.onSurface
        val body = (if (rich && Ents.hasSpoiler(post!!.ents)) a.spoilerText(shownSp, Ty.post, bodyColor)
            else a.text(shownSp, Ty.post, bodyColor, collapsed)).apply {
            maxLines = collapsed
            ellipsize = android.text.TextUtils.TruncateAt.END
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            setOnTouchListener(LinkTouch())
        }
        if (rich) PkSpanCtx.host(body)
        // Opened before (the page is drawn again when comments come): stays open.
        if (open) body.maxLines = Int.MAX_VALUE
        card.addView(body, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        val more = a.text(Tx46u.showMore, Ty.labelLarge, s.accent, 1).apply {
            visibility = View.GONE
            setPadding(0, a.dp(6), 0, 0)
        }
        card.addView(more, lp(WRAP, WRAP))
        // Long words: "Show more" opens them here (and closes them again).
        body.post {
            val l = body.layout ?: return@post
            if (open || (l.lineCount >= collapsed && l.getEllipsisCount(l.lineCount - 1) > 0)) {
                more.visibility = View.VISIBLE
                more.text = if (open) Tx46u.showLess else Tx46u.showMore
                val toggle = View.OnClickListener {
                    val opening = body.maxLines == collapsed
                    body.maxLines = if (opening) Int.MAX_VALUE else collapsed
                    more.text = if (opening) Tx46u.showLess else Tx46u.showMore
                    onToggle(opening)
                }
                more.setOnClickListener(toggle)
                card.background = ripple(s.onSurface, rounded(s.surfaceContainerHigh, a.dpf(BIG)), rounded(Color.WHITE, a.dpf(BIG)))
                card.setOnClickListener(toggle)
            }
        }
        val box = FrameLayout(a).apply { setPadding(a.dp(8), a.dp(8), a.dp(8), 0) }
        box.addView(card, flp(MATCH, WRAP))
        return box
    }

    /** The post's picture, small, beside its name (only what the phone already has: its preview, then the file). */
    private fun thumb(a: V3Activity, post: Post?): View? {
        if (post == null) return null
        val m = post.media?.takeIf { (it.isPhoto || it.isVideo) && it.thumb.isNotEmpty() }
        val local = post.imagePath?.takeIf { it.isNotEmpty() }
        if (m == null && local == null) return null
        val pic = RoundedImageView(a)
        val r = a.dpf(10f)
        pic.setCorners(r, r, r, r)
        m?.let { Thumbs6.decode(it.thumb)?.let { b -> pic.setBitmap(b) } }
        val req = a.dp(88)
        val ctx = a.applicationContext
        if (local != null) {
            ImageJobs.into(pic, "$local@$req") { Images.load(local, req) }
        } else if (m != null && m.isPhoto) {
            ImageJobs.into(pic, m.id + "@" + req) { MediaFiles.cached(ctx, m)?.let { Images.load(it, req) } }
        }
        return pic
    }

    /** A view coming in: fades and rises a little. */
    fun rise(v: View, dyDp: Float, delay: Long = 0L) {
        v.alpha = 0f
        v.translationY = v.context.dpf(dyDp)
        v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(220).setInterpolator(DecelerateInterpolator(1.6f)).start()
    }

    /** The "Reply to …" row in the box: slides in when shown, goes at once when closed. */
    fun showReply(v: View, show: Boolean) {
        v.animate().cancel()
        if (!show) {
            v.visibility = View.GONE
            v.alpha = 1f
            v.translationY = 0f
            return
        }
        if (v.visibility == View.VISIBLE) return
        v.visibility = View.VISIBLE
        v.alpha = 0f
        v.translationY = v.context.dpf(8f)
        v.animate().alpha(1f).translationY(0f).setDuration(170).setInterpolator(DecelerateInterpolator()).start()
    }

    /** The send button: the accent colour once there is something to send, quiet otherwise. */
    fun paintSend(btn: FrameLayout, icon: android.widget.ImageView, s: Mg, ready: Boolean, animate: Boolean) {
        val bg = if (ready) s.accent else pill(s)
        btn.background = rippleRound(if (ready) s.onAccent else s.onSurface, btn.context.dpf(24f), bg)
        icon.imageTintList = android.content.res.ColorStateList.valueOf(if (ready) s.onAccent else s.onSurfaceVariant)
        if (animate) {
            icon.scaleX = 0.7f
            icon.scaleY = 0.7f
            icon.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
        }
    }

    /** A floating rounded card for the box area (the box itself, "comments are off", "restricted"). */
    fun floating(v: View, s: Mg) {
        v.background = rounded(pill(s), v.context.dpf(24f))
        v.elevation = v.context.dpf(2f)
    }

    /** One line of a comment's time (or the clock while it is still on its way). */
    fun timeText(a: V3Activity, s: Mg, c: Cmt, own: Boolean): TextView {
        val color = alpha(s.onSurface, if (own) 0.6f else 0.52f)
        return a.text(if (c.failed) "" else Time3.message(a, c.at / 1000L), Ty.labelSmall, color, 1).apply {
            textDirection = View.TEXT_DIRECTION_LTR
            style(Ty.labelSmall, color, 400)
            if (c.failed) {
                val d = a.resources.getDrawable(R.drawable.ic_warning, a.theme)?.mutate()
                if (d != null) {
                    d.setTint(s.error)
                    val z = a.dp(15)
                    d.setBounds(0, 0, z, z)
                    setCompoundDrawables(d, null, null, null)
                    minWidth = z
                    minHeight = z
                }
                setOnClickListener { c.drop?.invoke() }
            }
        }
    }

    /** A quoted comment inside a reply: the accent stripe, the name and one line of its words. */
    fun quote(a: V3Activity, s: Mg, name: String, words: String, onTap: () -> Unit): LinearLayout {
        val r = a.dpf(6f)
        val q = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ripple(s.accent, rounded(alpha(s.accent, 0.10f), r), rounded(Color.WHITE, r))
            setPaddingRelative(0, 0, a.dp(10), 0)
            minimumHeight = a.dp(38)
            isClickable = true
            setOnClickListener { onTap() }
        }
        // The stripe on the starting side, rounded where the quote is rounded.
        val stripe = if (a.isRtl3()) rounded(s.accent, 0f, r, r, 0f) else rounded(s.accent, r, 0f, 0f, r)
        q.addView(View(a).apply { background = stripe }, lp(a.dp(3), MATCH))
        val qc = a.column().apply { setPadding(0, a.dp(4), 0, a.dp(4)) }
        qc.addView(a.text(name, Ty.labelMedium, s.accent, 1).apply { style(Ty.labelMedium, s.accent, 600) })
        qc.addView(a.text(words, Ty.bodySmall, alpha(s.onSurface, 0.78f), 1).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
        q.addView(qc, lp(WRAP, WRAP).apply { marginStart = a.dp(8) })
        return q
    }
}
