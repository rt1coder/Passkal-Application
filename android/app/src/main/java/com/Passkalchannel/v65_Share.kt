package com.Passkalchannel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.CountDownTimer
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/** v65: a channel post turned into a story card (dark #202022 background, the post in a card). */
object PostStoryCard {
    fun render(ctx: Context, channelTitle: String, text: String, photo: Bitmap?): File {
        val w = 1080
        val h = 1920
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF202022.toInt())
        val side = 70f
        val inner = 56f
        val cardW = w - side * 2
        val textW = (cardW - inner * 2).toInt()
        val head = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 46f; typeface = Typeface.DEFAULT_BOLD }
        val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEDEDF0.toInt(); textSize = 50f }
        val headL = StaticLayout.Builder.obtain(channelTitle, 0, channelTitle.length, head, textW)
            .setMaxLines(1).setEllipsize(TextUtils.TruncateAt.END).setTextDirection(android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR).build()
        val photoH = photo?.let { (it.height * (cardW - inner * 2) / it.width).coerceAtMost(900f) } ?: 0f
        val maxText = (1500f - headL.height - photoH - inner * 3).coerceAtLeast(200f)
        val lines = (maxText / (body.textSize * 1.35f)).toInt().coerceAtLeast(3)
        val bodyL = if (text.isBlank()) null else StaticLayout.Builder.obtain(text, 0, text.length, body, textW)
            .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 1.2f)
            .setTextDirection(android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        val cardH = inner + headL.height + 28f + (if (photo != null) photoH + 28f else 0f) + (bodyL?.height ?: 0) + inner
        val top = ((h - cardH) / 2f).coerceAtLeast(120f)
        val card = RectF(side, top, side + cardW, top + cardH)
        c.drawRoundRect(card, 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2E2E31.toInt() })
        var y = top + inner
        c.save(); c.translate(side + inner, y); headL.draw(c); c.restore()
        y += headL.height + 28f
        if (photo != null) {
            val r = RectF(side + inner, y, side + inner + cardW - inner * 2, y + photoH)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val sh = android.graphics.BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val m = android.graphics.Matrix()
            val sc = r.width() / photo.width
            val dy = if (photo.height * sc > photoH) (photo.height * sc - photoH) / 2f else 0f
            m.setScale(sc, sc); m.postTranslate(r.left, r.top - dy)
            sh.setLocalMatrix(m)
            p.shader = sh
            c.drawRoundRect(r, 36f, 36f, p)
            y += photoH + 28f
        }
        if (bodyL != null) { c.save(); c.translate(side + inner, y); bodyL.draw(c); c.restore() }
        val out = File(ctx.cacheDir, "post_story_" + System.currentTimeMillis() + ".jpg")
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        return out
    }
}

/** From the ⋮ menu of a post: "Share" → the round "Add to story" button. */
class ShareToStorySheet(private val a: V3Activity, private val text: String, private val photo: PhotoSource?, private val from: Channel) : MgSheet(a, null) {
    init {
        val col = a.column().apply { setPadding(a.dp(24), a.dp(8), a.dp(24), a.dp(28)); gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(a.text(Tx65.shareTitle, Ty.titleLarge, s.onSurface, 1), lp(WRAP, WRAP).apply { bottomMargin = a.dp(20) })
        val circle = FrameLayout(a).apply {
            background = object : android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF7BE495.toInt(), 0xFFF9E65C.toInt())
            ) { init { shape = OVAL } }
            isClickable = true
            elevation = a.dpf(4f)
            setOnClickListener { if (Once.ok("share_story", 1200)) choose() }
        }
        circle.addView(SvgIcon(a, "M7,7h10v3l4,-4 -4,-4v3H5v6h2V7zM17,17H7v-3l-4,4 4,4v-3h12v-6h-2v4z", 0xFF1F3B22.toInt()), flp(a.dp(34), a.dp(34), Gravity.CENTER))
        col.addView(circle, lp(a.dp(76), a.dp(76)))
        col.addView(a.text(Tx65.shareAdd, Ty.bodyLarge, s.onSurface, 1), lp(WRAP, WRAP).apply { topMargin = a.dp(12) })
        content.addView(col, flp(MATCH, WRAP))
    }

    private fun targets(): List<Channel> = Demo.channels.filter { it.cloud && it.isPublic && !it.e2ee && it.can("post") && !it.official }

    private fun choose() {
        val list = targets()
        if (list.isEmpty()) return a.errorNote(Tx65.shareNone)
        if (list.size == 1) return go(list[0])
        close()
        val sh = MgSheet(a, 0.6f)
        val col = a.column().apply { setPadding(a.dp(20), a.dp(4), a.dp(20), a.dp(20)) }
        col.addView(a.text(Tx65.sharePick, Ty.titleLarge, s.onSurface, 1), lp(MATCH, WRAP).apply { bottomMargin = a.dp(10) })
        list.forEach { c ->
            val r = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(12))
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener { sh.close(); render(c) }
            }
            val av = AvatarView(a, c.title, 40, c.photoPath)
            if (c.photoKey.isNotEmpty()) RoomPics.into(a, c.photoKey, av)
            r.addView(av, lp(a.dp(40), a.dp(40)))
            r.addView(a.text(c.title, Ty.bodyLarge, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
            col.addView(r, lp(MATCH, WRAP))
        }
        val sv = android.widget.ScrollView(a)
        sv.addView(col)
        sh.content.addView(sv, flp(MATCH, MATCH))
        sh.show()
    }

    private fun go(c: Channel) { close(); render(c) }

    private fun render(target: Channel) {
        val app = a.applicationContext
        val title = from.title
        Thread {
            val bmp = photo?.load(app, 1000)
            val f = try { PostStoryCard.render(app, title, text, bmp) } catch (e: Throwable) { Watch.caught(e, "v65_Share.kt:render"); null }
            a.runOnUiThread {
                if (a.isFinishing) return@runOnUiThread
                if (f == null) return@runOnUiThread a.errorNote(Tx6.errGeneric)
                StoryPublish(a, target, "photo", f.absolutePath, null, "").show()
            }
        }.start()
    }
}

/** The day's three stories for this channel are used: a small card with a clock to tomorrow (UTC day, as on the server). */
class StoryLimitSheet(private val a: BaseActivity) : MgSheet(a, 0.34f) {
    private var timer: CountDownTimer? = null

    init {
        val col = a.column().apply { setPadding(a.dp(24), a.dp(8), a.dp(24), a.dp(24)); gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(a.text(Tx65.limitTitle, Ty.titleLarge, s.onSurface, 2).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
        col.addView(a.text(Tx65.limitBody, Ty.bodyMedium, s.onSurfaceVariant, 4).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        val clock = a.text("", Ty.headlineSmall, s.accent, 1).apply { gravity = Gravity.CENTER; typeface = Typeface.MONOSPACE }
        col.addView(clock, lp(MATCH, WRAP).apply { topMargin = a.dp(16) })
        content.addView(col, flp(MATCH, WRAP))
        val now = System.currentTimeMillis()
        val next = (now / 86_400_000L + 1) * 86_400_000L
        timer = object : CountDownTimer(next - now, 1000L) {
            override fun onTick(ms: Long) {
                val t = ms / 1000
                clock.text = String.format(Locale.US, "%02d:%02d:%02d", t / 3600, (t / 60) % 60, t % 60)
            }
            override fun onFinish() { close() }
        }.start()
        onClosed = { timer?.cancel() }
    }
}
