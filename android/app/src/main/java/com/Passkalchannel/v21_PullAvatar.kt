// v21: profile / channel page picture that grows when the page is pulled down (like Telegram): the circle turns
// into a full-width square; pulling up (or scrolling) shrinks it back. When open, "⋮" offers report / save.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ScrollView
import kotlin.math.abs
import kotlin.math.max

/** A ScrollView that hands a pull at the very top to [header] (grow / shrink the picture) before scrolling. */
class PullScroll(ctx: Context) : ScrollView(ctx) {
    var header: PullHeader? = null
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downY = 0f
    private var lastY = 0f
    private var pulling = false

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        val h = header
        if (h != null && h.pullable) when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = e.rawY
                lastY = e.rawY
                pulling = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.rawY - downY
                if (scrollY == 0 && abs(dy) > slop && h.wants(dy)) {
                    pulling = true
                    lastY = e.rawY
                    return true
                }
            }
        }
        return super.onInterceptTouchEvent(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val h = header
        if (h != null && h.pullable) when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = e.rawY
                lastY = e.rawY
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.rawY - lastY
                if (pulling || (scrollY == 0 && h.wants(dy))) {
                    pulling = true
                    lastY = e.rawY
                    h.drag(dy)
                    return true
                }
                lastY = e.rawY
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (pulling) {
                pulling = false
                h.release()
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}

/**
 * The picture at the top of a page. Without a photo it is the normal round avatar (no pulling).
 * [menu] gets the "⋮" button when the picture is open (report, save…).
 */
class PullHeader(
    private val a: V3Activity,
    title: String,
    private val photo: String?,
    private val baseDp: Int = 112,
    private val onTap: () -> Unit,
    private val menu: ((View) -> Unit)? = null,
) : FrameLayout(a) {
    private val round = AvatarView(a, title, baseDp, photo)
    private var bmp: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val m = Matrix()
    private val r = RectF()
    private val more: FrameLayout
    private var anim: ValueAnimator? = null
    private var gif: GifPlayer? = null
    private var lastDir = 0f
    var progress = 0f
        private set
    var onProgress: ((Float) -> Unit)? = null

    /** Every picture (main first): when open, tap the sides to go through them (a line for each on top). */
    private var keys: List<String> = emptyList()
    private var paths: List<String> = listOfNotNull(photo)
    private var idx = 0
    private var downX = 0f
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)

    /** The picture shown now (its server key, "" when unknown) and its file. */
    val currentKey: String get() = keys.getOrNull(idx).orEmpty()
    val currentIndex: Int get() = idx
    val currentPath: String? get() = paths.getOrNull(idx) ?: photo
    val allPaths: List<String> get() = paths

    fun setPages(k: List<String>, p: List<String>) {
        if (p.isEmpty() || k.size != p.size) return
        keys = k
        paths = p
        idx = 0
        invalidate()
    }

    private fun showPage(i: Int) {
        if (paths.size < 2) return
        idx = ((i % paths.size) + paths.size) % paths.size
        val path = paths[idx]
        Thread {
            val w = a.resources.displayMetrics.widthPixels
            val b = try { Images.load(path, w) } catch (e: Throwable) { null }
            post {
                if (b == null) return@post
                gif?.stop()
                gif = null
                bmp = b
                paint.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                invalidate()
            }
        }.start()
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) downX = e.x
        return super.dispatchTouchEvent(e)
    }

    val pullable: Boolean get() = bmp != null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        gif?.start()
    }

    override fun onDetachedFromWindow() {
        gif?.stop()
        super.onDetachedFromWindow()
    }

    init {
        setWillNotDraw(false)
        addView(round, LayoutParams(a.dp(baseDp), a.dp(baseDp), Gravity.CENTER_HORIZONTAL or Gravity.TOP))
        round.setOnClickListener { onTap() }
        more = FrameLayout(a).apply {
            background = oval(0x59000000)
            isClickable = true
            contentDescription = Txt.more
            addView(a.text("⋮", Ty.titleLarge, Color.WHITE, 1).apply { gravity = Gravity.CENTER }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            visibility = View.GONE
            alpha = 0f
            setOnClickListener { v -> menu?.invoke(v) }
        }
        addView(more, LayoutParams(a.dp(40), a.dp(40), Gravity.TOP or Gravity.END).apply { setMargins(a.dp(10), a.dp(10), a.dp(10), a.dp(10)) })
        if (photo != null) Thread {
            val w = a.resources.displayMetrics.widthPixels
            val b = try { Images.load(photo, w) } catch (e: Throwable) { null }
            post {
                bmp = b
                if (b != null) paint.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                invalidate()
            }
        }.start()
        round.moving = true
        if (photo != null && GifCodec.isGifFile(photo)) gif = GifPlayer(photo) { b ->
            bmp = b
            paint.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            if (progress > 0f) invalidate()
        }
        setOnClickListener {
            if (progress <= 0.5f) return@setOnClickListener
            when {
                paths.size > 1 && downX < width / 3f -> showPage(if (layoutDirection == View.LAYOUT_DIRECTION_RTL) idx + 1 else idx - 1)
                paths.size > 1 && downX > width * 2f / 3f -> showPage(if (layoutDirection == View.LAYOUT_DIRECTION_RTL) idx - 1 else idx + 1)
                else -> onTap()
            }
        }
    }

    fun wants(dy: Float): Boolean = pullable && ((dy > 0 && progress < 1f) || (dy < 0 && progress > 0f))

    private fun range(): Float = max(1f, width - a.dpf(baseDp.toFloat()))

    fun drag(dy: Float) {
        anim?.cancel()
        lastDir = dy
        set(progress + dy / range())
    }

    fun release() {
        val target = if (lastDir >= 0f) (if (progress > 0.28f) 1f else 0f) else (if (progress < 0.72f) 0f else 1f)
        animateTo(target)
    }

    fun collapse() {
        if (progress > 0f) animateTo(0f)
    }

    private fun animateTo(target: Float) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(progress, target).apply {
            duration = 260
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener { set(it.animatedValue as Float) }
            start()
        }
        if (target == 1f) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun set(p: Float) {
        val v = p.coerceIn(0f, 1f)
        if (v == progress) return
        progress = v
        onProgress?.invoke(v)
        round.visibility = if (v > 0f && bmp != null) View.INVISIBLE else View.VISIBLE
        more.visibility = if (v > 0.6f && menu != null) View.VISIBLE else View.GONE
        more.alpha = ((v - 0.6f) / 0.4f).coerceIn(0f, 1f)
        requestLayout()
        invalidate()
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        val base = a.dp(baseDp)
        val h = (base + (w - base) * progress).toInt()
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    }

    override fun onDraw(c: Canvas) {
        val b = bmp ?: return
        if (progress <= 0f) return
        val base = a.dpf(baseDp.toFloat())
        val size = base + (width - base) * progress
        val left = (width - size) / 2f
        r.set(left, 0f, left + size, size)
        val k = max(size / b.width, size / b.height)
        m.reset()
        m.setScale(k, k)
        m.postTranslate(left + (size - b.width * k) / 2f, (size - b.height * k) / 2f)
        paint.shader?.setLocalMatrix(m)
        val rad = (base / 2f) * (1f - progress)
        c.drawRoundRect(r, rad, rad, paint)
        if (progress > 0.5f) {
            shade.shader = LinearGradient(0f, 0f, 0f, size * 0.25f, 0x66000000, 0, Shader.TileMode.CLAMP)
            shade.alpha = (((progress - 0.5f) / 0.5f) * 255).toInt().coerceIn(0, 255)
            c.drawRect(left, 0f, left + size, size * 0.25f, shade)
        }
        // A line for each picture (the one shown is white), like Telegram.
        if (progress > 0.6f && paths.size > 1) {
            val n = paths.size
            val gap = a.dpf(4f)
            val side = a.dpf(10f)
            val w = (size - side * 2 - gap * (n - 1)) / n
            val top = a.dpf(8f)
            val h = a.dpf(3f)
            val alphaK = ((progress - 0.6f) / 0.4f).coerceIn(0f, 1f)
            for (i in 0 until n) {
                val x = left + side + i * (w + gap)
                bar.color = if (i == idx) Color.WHITE else 0x66FFFFFF
                bar.alpha = ((if (i == idx) 255 else 102) * alphaK).toInt()
                c.drawRoundRect(x, top, x + w, top + h, h / 2f, h / 2f, bar)
            }
        }
    }
}
