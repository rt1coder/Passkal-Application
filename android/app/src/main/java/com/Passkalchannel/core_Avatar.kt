// Round avatar (Monogram PeerAvatar): local photo if there is one, otherwise coloured initials.
// Can show a selection check badge (home screen selection mode).
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.TypedValue
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object Avatars {
    private val colors = intArrayOf(
        0xFFE57373.toInt(), 0xFFF06292.toInt(), 0xFFBA68C8.toInt(),
        0xFF9575CD.toInt(), 0xFF7986CB.toInt(), 0xFF64B5F6.toInt(),
        0xFF4FC3F7.toInt(), 0xFF4DD0E1.toInt(), 0xFF4DB6AC.toInt(),
        0xFF81C784.toInt(), 0xFFAED581.toInt(), 0xFFFFD54F.toInt(),
        0xFFFFB74D.toInt(), 0xFFFF8A65.toInt(),
    )

    fun color(name: String): Int = colors[abs(name.hashCode() % colors.size)]

    fun initials(title: String): String {
        val letters = title.trim().split(' ', '\t', '\n', '_', '-', ',', '.')
            .mapNotNull { w -> w.firstOrNull { it.isLetterOrDigit() } }
        return when {
            letters.size >= 2 -> "${letters[0].uppercaseChar()}${letters[1].uppercaseChar()}"
            letters.size == 1 -> letters[0].uppercaseChar().toString()
            else -> "?"
        }
    }
}

class AvatarView(ctx: Context, private var title: String, private val sizeDp: Int, photoPath: String? = null) : View(ctx) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val m = Matrix()
    private var photo: Bitmap? = null
    private var checkProgress = 0f
    private var badgeColor = 0
    private var badgeRing = 0
    // A channel's moving picture (GIF) plays only where [moving] is turned on (its page and its header).
    private var photoFile: String? = null
    private var player: GifPlayer? = null
    var moving = false
        set(v) {
            field = v
            if (v && isAttachedToWindow) startGif() else if (!v) { player?.stop(); player = null }
        }

    init {
        layoutParams = LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
        val sp = if (sizeDp >= 80) 34f else sizeDp * 0.36f
        textPaint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, ctx.resources.displayMetrics)
        textPaint.typeface = Ty.face(600)
        textPaint.textAlign = Paint.Align.CENTER
        setPhoto(photoPath)
        setTitle(title)
    }

    fun setTitle(value: String) {
        title = value
        val c = Avatars.color(value)
        bg.color = alpha(c, 0.22f)
        textPaint.color = c
        invalidate()
    }

    fun setPhoto(path: String?) {
        photoFile = path
        player?.stop()
        player = null
        photo = if (path.isNullOrEmpty()) null else Images.load(path, context.dp(sizeDp) * 2)
        photoPaint.shader = photo?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        invalidate()
        if (moving && isAttachedToWindow) startGif()
    }


    private fun startGif() {
        val p = photoFile ?: return
        if (player != null || !GifCodec.isGifFile(p)) return
        player = GifPlayer(p) { b ->
            photo = b
            photoPaint.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            invalidate()
        }.also { it.start() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (moving) startGif()
    }

    override fun onDetachedFromWindow() {
        player?.stop()
        player = null
        super.onDetachedFromWindow()
    }

    /** Selection badge: primary circle with a check, ringed with [ring] (the row background). */
    fun setChecked(checked: Boolean, primary: Int, ring: Int, animate: Boolean) {
        badgeColor = primary
        badgeRing = ring
        val target = if (checked) 1f else 0f
        if (!animate) {
            checkProgress = target
            invalidate()
            return
        }
        ValueAnimator.ofFloat(checkProgress, target).apply {
            duration = 220
            interpolator = OvershootInterpolator(2f)
            addUpdateListener { checkProgress = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = min(w, h) / 2f
        val bmp = photo
        if (bmp != null) {
            val scale = max(w / bmp.width, h / bmp.height)
            m.reset()
            m.setScale(scale, scale)
            m.postTranslate((w - bmp.width * scale) / 2f, (h - bmp.height * scale) / 2f)
            photoPaint.shader?.setLocalMatrix(m)
            canvas.drawCircle(w / 2f, h / 2f, r, photoPaint)
        } else {
            canvas.drawCircle(w / 2f, h / 2f, r, bg)
            val fm = textPaint.fontMetrics
            canvas.drawText(Avatars.initials(title), w / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, textPaint)
        }
        if (checkProgress > 0.01f) {
            val br = context.dpf(11f) * checkProgress
            val bx = if (layoutDirection == LAYOUT_DIRECTION_RTL) br else w - br
            val by = h - br
            badgePaint.style = Paint.Style.FILL
            badgePaint.color = badgeRing
            canvas.drawCircle(bx, by, br + context.dpf(2f) * checkProgress, badgePaint)
            badgePaint.color = badgeColor
            canvas.drawCircle(bx, by, br, badgePaint)
            badgePaint.style = Paint.Style.STROKE
            badgePaint.strokeWidth = context.dpf(2f) * checkProgress
            badgePaint.strokeCap = Paint.Cap.ROUND
            badgePaint.strokeJoin = Paint.Join.ROUND
            badgePaint.color = Color.WHITE
            val k = br / 11f
            val p = Path()
            p.moveTo(bx - 4.5f * k, by)
            p.lineTo(bx - 1.2f * k, by + 3.3f * k)
            p.lineTo(bx + 4.8f * k, by - 3.3f * k)
            canvas.drawPath(p, badgePaint)
        }
    }
}
