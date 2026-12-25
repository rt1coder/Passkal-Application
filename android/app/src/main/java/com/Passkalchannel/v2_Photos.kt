// Full-screen photo viewer (Telegram-style): grows out of the tapped picture, pinch / double-tap zoom,
// swipe up or down to close, tap to hide the bars, ⋮ → Save to gallery (snackbar "Photo saved").
package com.Passkalchannel

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.ContentValues
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Where a picture comes from: a file of the app, a demo asset or a gallery Uri. */
class PhotoSource private constructor(val path: String?, val asset: String?, val uri: Uri?) {
    companion object {
        fun file(path: String) = PhotoSource(path, null, null)
        fun asset(name: String) = PhotoSource(null, name, null)
        fun uri(value: Uri) = PhotoSource(null, null, value)
    }

    val key: String get() = path ?: asset ?: uri.toString()

    /** Decoded at about [reqPx] on the long side. Call off the UI thread. */
    fun load(ctx: Context, reqPx: Int): Bitmap? = when {
        path != null -> Images.load(path, reqPx)
        asset != null -> AssetImages.load(ctx, asset, reqPx)
        else -> try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri!!)?.use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (max(o.outWidth, o.outHeight) / (sample * 2) >= reqPx) sample *= 2
            ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        } catch (e: Throwable) { Watch.caught(e, "v2_Photos.kt:70");
            null
        }
    }

    fun open(ctx: Context): InputStream? = try {
        when {
            path != null -> FileInputStream(File(path))
            asset != null -> AssetFiles.open(ctx, asset)
            else -> ctx.contentResolver.openInputStream(uri!!)
        }
    } catch (e: Throwable) { Watch.caught(e, "v2_Photos.kt:81");
        null
    }

    /** A Uri the photo editor can open. */
    fun editUri(): Uri? = when {
        path != null -> Uri.fromFile(File(path))
        uri != null -> uri
        else -> null
    }
}

/** The dark version of the app colours (photo viewer and editor are always dark). */
fun Context.darkScheme(): Mg {
    val cfg = Configuration(resources.configuration)
    cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
    val dark = Mg.of(createConfigurationContext(cfg))
    Mg.of(this) // keep the app's own scheme cached for the other screens
    return dark
}

/** Saves a picture to the phone's gallery (Pictures/Passkal). */
object Gallery {
    fun save(act: BaseActivity, src: PhotoSource, done: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < 29) {
            act.withPermission("android.permission.WRITE_EXTERNAL_STORAGE") { ok ->
                if (ok) run(act, src, done) else done(false)
            }
        } else {
            run(act, src, done)
        }
    }

    private fun run(act: BaseActivity, src: PhotoSource, done: (Boolean) -> Unit) {
        Thread {
            val ok = write(act, src)
            act.runOnUiThread { done(ok) }
        }.start()
    }

    private fun write(ctx: Context, src: PhotoSource): Boolean {
        try {
            val name = "Passkal_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
            val input = src.open(ctx) ?: return false
            input.use { inp ->
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues()
                    values.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                    values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Passkal")
                    values.put(MediaStore.MediaColumns.IS_PENDING, 1)
                    val cr = ctx.contentResolver
                    val uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
                    val out = cr.openOutputStream(uri)
                    if (out == null) {
                        cr.delete(uri, null, null)
                        return false
                    }
                    out.use { inp.copyTo(it) }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    cr.update(uri, values, null, null)
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Passkal")
                    dir.mkdirs()
                    val f = File(dir, name)
                    FileOutputStream(f).use { inp.copyTo(it) }
                    MediaScannerConnection.scanFile(ctx, arrayOf(f.absolutePath), arrayOf("image/jpeg"), null)
                }
            }
            return true
        } catch (e: Throwable) { Watch.caught(e, "v2_Photos.kt:153");
            return false
        }
    }
}

/** Shows a bitmap fitted to the screen; pinch, double tap and pan to zoom, drag vertically to close. */
class ZoomImageView(ctx: Context) : View(ctx) {
    private var bmp: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val m = Matrix()
    var zoom = 1f
        private set
    private var px = 0f
    private var py = 0f
    private var dragY = 0f
    private var clip: RectF? = null
    private var anim: ValueAnimator? = null
    private var dismissing = false
    private var scaling = false
    private var flung = false

    var onTap: (() -> Unit)? = null
    /** 0..1 while dragging to close. */
    var onDrag: ((Float) -> Unit)? = null
    var onSwipeClose: (() -> Unit)? = null

    /** Paging: the neighbour picture (-1 before, +1 after), or null if there is none (yet). */
    var neighbour: ((Int) -> Bitmap?)? = null
    var onPaged: ((Int) -> Unit)? = null
    private var dragX = 0f
    private var paging = false
    private var flingDir = 0
    private var side: Bitmap? = null
    private var sideDir = 0
    private val m2 = Matrix()
    // v46: a flick while zoomed in keeps the picture gliding (px/s), then it slows to a stop at the edges.
    private var panVx = 0f
    private var panVy = 0f
    private var panFling = false

    val hasBitmap: Boolean get() = bmp != null

    fun setBitmap(b: Bitmap?) {
        bmp = b
        zoom = 1f
        px = 0f
        py = 0f
        invalidate()
    }

    private fun gap(): Float = context.dpf(16f)

    private fun fit(): Float {
        val b = bmp ?: return 1f
        if (width == 0 || height == 0) return 1f
        return min(width.toFloat() / b.width, height.toFloat() / b.height)
    }

    private fun limitX(z: Float): Float = bmp?.let { max(0f, (it.width * fit() * z - width) / 2f) } ?: 0f
    private fun limitY(z: Float): Float = bmp?.let { max(0f, (it.height * fit() * z - height) / 2f) } ?: 0f

    /** v46: while you drag the picture down to close it, it shrinks a little (down to 86%). */
    private fun dragScale(): Float =
        if (dragY == 0f || height == 0) 1f else 1f - 0.14f * (abs(dragY) / (height * 0.6f)).coerceIn(0f, 1f)

    override fun onDraw(canvas: Canvas) {
        val b = bmp ?: return
        val sc = fit() * zoom * dragScale()
        m.reset()
        m.postTranslate(-b.width / 2f, -b.height / 2f)
        m.postScale(sc, sc)
        m.postTranslate(width / 2f + px + dragX, height / 2f + py + dragY)
        side?.let { sb ->
            if (dragX != 0f) {
                val f2 = min(width.toFloat() / sb.width, height.toFloat() / sb.height)
                m2.reset()
                m2.postTranslate(-sb.width / 2f, -sb.height / 2f)
                m2.postScale(f2, f2)
                m2.postTranslate(width / 2f + dragX + sideDir * (width + gap()), height / 2f)
                canvas.drawBitmap(sb, m2, paint)
            }
        }
        val c = clip
        if (c != null) {
            canvas.save()
            canvas.clipRect(c)
            canvas.drawBitmap(b, m, paint)
            canvas.restore()
        } else {
            canvas.drawBitmap(b, m, paint)
        }
    }

    private fun run(duration: Long, interp: TimeInterpolator, step: (Float) -> Unit, end: (() -> Unit)? = null) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = interp
            addUpdateListener {
                step(it.animatedValue as Float)
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    end?.invoke()
                }
            })
            start()
        }
    }

    private fun animateTo(z: Float, x: Float, y: Float) {
        val z0 = zoom
        val x0 = px
        val y0 = py
        val d0 = dragY
        run(260, PathInterpolator(0.2f, 0f, 0f, 1f), { t ->
            zoom = z0 + (z - z0) * t
            px = x0 + (x - x0) * t
            py = y0 + (y - y0) * t
            dragY = d0 * (1f - t)
        })
    }

    /** Grows the picture out of [src] (in this view's coordinates); [progress] goes 0 → 1. */
    fun enterFrom(src: RectF?, progress: (Float) -> Unit, end: () -> Unit) {
        val b = bmp
        if (b == null || src == null || width == 0) {
            alpha = 0f
            scaleX = 0.92f
            scaleY = 0.92f
            animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start()
            run(220, PathInterpolator(0.2f, 0f, 0f, 1f), { progress(it) }, end)
            return
        }
        val f = fit()
        val z0 = max(src.width() / b.width, src.height() / b.height) / f
        val x0 = src.centerX() - width / 2f
        val y0 = src.centerY() - height / 2f
        val c0 = RectF(src)
        val full = RectF(0f, 0f, width.toFloat(), height.toFloat())
        clip = RectF(c0)
        run(300, PathInterpolator(0.2f, 0f, 0f, 1f), { t ->
            zoom = z0 + (1f - z0) * t
            px = x0 * (1f - t)
            py = y0 * (1f - t)
            clip = lerpRect(c0, full, t)
            progress(t)
        }) {
            clip = null
            invalidate()
            end()
        }
    }

    /** Shrinks back into [src]; without one it fades out. [progress] goes 1 → 0. */
    fun exitTo(src: RectF?, progress: (Float) -> Unit, end: () -> Unit) {
        val b = bmp
        if (b == null || src == null || width == 0) {
            animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(180).start()
            run(180, LinearInterpolator(), { progress(1f - it) }, end)
            return
        }
        zoom *= dragScale()
        py += dragY
        dragY = 0f
        val f = fit()
        val z0 = zoom
        val x0 = px
        val y0 = py
        val z1 = max(src.width() / b.width, src.height() / b.height) / f
        val x1 = src.centerX() - width / 2f
        val y1 = src.centerY() - height / 2f
        // Start clipping from what is visible now.
        val sc = f * z0
        val visible = RectF(
            width / 2f + x0 - b.width * sc / 2f, height / 2f + y0 - b.height * sc / 2f,
            width / 2f + x0 + b.width * sc / 2f, height / 2f + y0 + b.height * sc / 2f,
        )
        visible.intersect(0f, 0f, width.toFloat(), height.toFloat())
        val c1 = RectF(src)
        run(260, PathInterpolator(0.2f, 0f, 0f, 1f), { t ->
            zoom = z0 + (z1 - z0) * t
            px = x0 + (x1 - x0) * t
            py = y0 + (y1 - y0) * t
            clip = lerpRect(visible, c1, t)
            progress(1f - t)
        }, end)
    }

    /** After a swipe: keep moving the same way and fade. */
    fun flyAway(progress: (Float) -> Unit, end: () -> Unit) {
        val d0 = dragY
        val target = if (d0 >= 0f) height.toFloat() else -height.toFloat()
        val p0 = 1f - (abs(d0) / (height * 0.5f)).coerceIn(0f, 1f) * 0.9f
        run(200, LinearInterpolator(), { t ->
            dragY = d0 + (target - d0) * t
            alpha = 1f - t
            progress(p0 * (1f - t))
        }, end)
    }

    private fun lerpRect(a: RectF, b: RectF, t: Float) = RectF(
        a.left + (b.left - a.left) * t, a.top + (b.top - a.top) * t,
        a.right + (b.right - a.right) * t, a.bottom + (b.bottom - a.bottom) * t,
    )

    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            if (dismissing) return false
            scaling = true
            anim?.cancel()
            return true
        }

        override fun onScale(d: ScaleGestureDetector): Boolean {
            val nz = (zoom * d.scaleFactor).coerceIn(0.7f, 6f)
            val k = nz / zoom
            val fx = d.focusX - width / 2f
            val fy = d.focusY - height / 2f
            px = fx - (fx - px) * k
            py = fy - (fy - py) * k
            zoom = nz
            invalidate()
            return true
        }

        override fun onScaleEnd(d: ScaleGestureDetector) {
            scaling = false
            settle()
        }
    })

    private val taps = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            onTap?.invoke()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (zoom > 1.05f) {
                animateTo(1f, 0f, 0f)
            } else {
                // v46: a long or wide picture zooms until it fills the screen the other way (2x-4x);
                // an ordinary one goes to 2.5x.
                val b = bmp
                val fill = if (b != null && width > 0 && height > 0)
                    max(width.toFloat() / b.width, height.toFloat() / b.height) / fit() else 1f
                val z = if (fill > 1.6f) fill.coerceIn(2f, 4f) else 2.5f
                val fx = e.x - width / 2f
                val fy = e.y - height / 2f
                val k = z / zoom
                val nx = (fx - (fx - px) * k).coerceIn(-limitX(z), limitX(z))
                val ny = (fy - (fy - py) * k).coerceIn(-limitY(z), limitY(z))
                animateTo(z, nx, ny)
            }
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scaling || e2.pointerCount > 1) return false
            // Sideways at normal size: the next / previous picture slides in.
            if (!paging && !dismissing && zoom <= 1.01f && neighbour != null && abs(dx) > abs(dy)) paging = true
            if (paging) {
                dragX -= dx
                val dir = if (dragX < 0f) 1 else -1
                if (dir != sideDir) {
                    sideDir = dir
                    side = neighbour?.invoke(dir)
                }
                if (side == null) dragX = dragX.coerceIn(-width * 0.12f, width * 0.12f)
                invalidate()
                return true
            }
            if (zoom > 1.01f && !dismissing) {
                px = (px - dx).coerceIn(-limitX(zoom), limitX(zoom))
                py = (py - dy).coerceIn(-limitY(zoom), limitY(zoom))
                invalidate()
                return true
            }
            if (!dismissing && abs(dy) > abs(dx)) dismissing = true
            if (dismissing) {
                dragY -= dy
                onDrag?.invoke((abs(dragY) / (height * 0.5f)).coerceIn(0f, 1f))
                invalidate()
            }
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (!paging && !dismissing && !scaling && zoom > 1.01f) {
                panVx = vx
                panVy = vy
                panFling = true
            }
            if (paging && abs(vx) > context.dpf(700f)) flingDir = if (vx < 0f) 1 else -1
            if (dismissing && abs(vy) > context.dpf(900f)) flung = true
            return false
        }
    })

    /** v46: keeps gliding after a flick while zoomed in, slowing down, never past the picture's edges. */
    private fun glide() {
        val x0 = px
        val y0 = py
        // About a third of a second's worth of travel, eased out.
        val dx = panVx * 0.32f
        val dy = panVy * 0.32f
        val lx = limitX(zoom)
        val ly = limitY(zoom)
        run(520, DecelerateInterpolator(2f), { t ->
            px = (x0 + dx * t).coerceIn(-lx, lx)
            py = (y0 + dy * t).coerceIn(-ly, ly)
        })
    }

    private fun settle() {
        if (zoom < 1f) {
            animateTo(1f, 0f, 0f)
        } else {
            val x = px.coerceIn(-limitX(zoom), limitX(zoom))
            val y = py.coerceIn(-limitY(zoom), limitY(zoom))
            if (x != px || y != py) animateTo(zoom, x, y)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (bmp == null || clip != null) return true
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            anim?.cancel()
            flung = false
            flingDir = 0
            panFling = false
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        scaler.onTouchEvent(e)
        taps.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (paging) {
                paging = false
                val dir = sideDir
                val next = side
                val go = next != null && (abs(dragX) > width * 0.22f || flingDir == dir)
                val d0 = dragX
                val to = if (go) -dir * (width + gap()) else 0f
                run(240, PathInterpolator(0.2f, 0f, 0f, 1f), { t -> dragX = d0 + (to - d0) * t }) {
                    if (go && next != null) {
                        bmp = next
                        zoom = 1f
                        px = 0f
                        py = 0f
                        onPaged?.invoke(dir)
                    }
                    dragX = 0f
                    side = null
                    sideDir = 0
                    invalidate()
                }
                return true
            }
            if (dismissing) {
                dismissing = false
                if (flung || abs(dragY) > context.dpf(120f)) {
                    onSwipeClose?.invoke()
                } else {
                    val d0 = dragY
                    run(220, PathInterpolator(0.2f, 0f, 0f, 1f), { t ->
                        dragY = d0 * (1f - t)
                        onDrag?.invoke((abs(dragY) / (height * 0.5f)).coerceIn(0f, 1f))
                    })
                }
            } else if (!scaling) {
                if (panFling && e.actionMasked == MotionEvent.ACTION_UP) {
                    panFling = false
                    glide()
                } else {
                    settle()
                }
            }
        }
        return true
    }
}

/**
 * Full-screen viewer in a see-through window over the current screen, so the screen shows
 * through while you swipe the picture away. Subclasses fill [top] and [bottom].
 */
open class PhotoViewer(val act: BaseActivity, var source: PhotoSource, private val from: View?) {
    val s: Mg = act.darkScheme()
    val dialog = Dialog(act, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
    val root = FrameLayout(act)
    private val backdrop = View(act)
    val image = ZoomImageView(act)
    val top: LinearLayout = act.row()
    val bottom: LinearLayout = act.column()
    private var uiShown = true
    private var closing = false
    var onClosed: (() -> Unit)? = null

    /** Swipe left / right through these (the opened one is [index]); empty = one picture only. */
    var pages: List<PhotoSource> = emptyList()
        set(v) { field = v; if (v.size > 1) wirePages() }
    var index = 0
    var onPage: ((Int) -> Unit)? = null
    private val near = HashMap<Int, android.graphics.Bitmap>()
    private var movedAway = false
    // v46: "3 of 12" over the caption when there are several pictures, and a ring while a big one loads.
    private val counter = act.text("", Ty.labelLarge, Color.WHITE, 1).apply {
        gravity = Gravity.CENTER
        setPadding(act.dp(12), act.dp(4), act.dp(12), act.dp(4))
        background = rounded(0x33FFFFFF, act.dpf(14f))
        visibility = View.GONE
    }
    private val loading = LoadingIndicator(act, Color.WHITE, 0x66000000)

    private fun wirePages() {
        image.neighbour = { dir -> near[index + dir] }
        image.onPaged = { dir ->
            index += dir
            source = pages[index]
            from?.visibility = View.VISIBLE
            movedAway = true
            onPage?.invoke(index)
            showCount(true)
            preload()
        }
        showCount(false)
    }

    private fun showCount(animate: Boolean) {
        if (pages.size < 2) {
            counter.visibility = View.GONE
            return
        }
        counter.text = Fmt2.format(Tx46d.ofCount, index + 1, pages.size)
        counter.visibility = View.VISIBLE
        if (animate) {
            counter.scaleX = 0.9f
            counter.scaleY = 0.9f
            counter.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
        }
    }

    private fun preload() {
        if (pages.size < 2) return
        val dm = act.resources.displayMetrics
        val req = max(dm.widthPixels, dm.heightPixels)
        near.keys.filter { kotlin.math.abs(it - index) > 1 }.forEach { near.remove(it) }
        listOf(index - 1, index + 1).filter { it in pages.indices && !near.containsKey(it) }.forEach { i ->
            Thread {
                val b = try { pages[i].load(act, req) } catch (e: Throwable) { null }
                if (b != null) act.runOnUiThread { if (kotlin.math.abs(i - index) <= 1) near[i] = b }
            }.start()
        }
    }

    init {
        backdrop.setBackgroundColor(Color.BLACK)
        backdrop.alpha = 0f
        root.addView(backdrop, flp(MATCH, MATCH))
        root.addView(image, flp(MATCH, MATCH))
        top.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x8C000000.toInt(), 0))
        top.setPadding(act.dp(4), act.dp(8), act.dp(4), act.dp(20))
        top.addView(act.iconButton(R.drawable.ic_arrow_back, Color.WHITE, Txt.back) { close() })
        root.addView(top, flp(MATCH, WRAP, Gravity.TOP))
        bottom.background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0x99000000.toInt(), 0))
        bottom.setPadding(0, act.dp(28), 0, act.dp(12))
        bottom.addView(counter, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = act.dp(10) })
        root.addView(bottom, flp(MATCH, WRAP, Gravity.BOTTOM))
        loading.alpha = 0f
        loading.visibility = View.GONE
        root.addView(loading, flp(act.dp(48), act.dp(48), Gravity.CENTER))
        image.onTap = { toggleUi() }
        image.onDrag = { p ->
            backdrop.alpha = 1f - p * 0.9f
            if (uiShown) {
                val a = (1f - p * 3f).coerceIn(0f, 1f)
                top.alpha = a
                bottom.alpha = a
            }
        }
        image.onSwipeClose = { closeBySwipe() }
        dialog.setContentView(root)
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                close()
                true
            } else {
                false
            }
        }
    }

    open fun show() {
        dialog.show()
        Overlays.track(dialog)
        Secure6.inherit(act, dialog.window)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(MATCH, MATCH)
            w.navigationBarColor = Color.BLACK
        }
        top.alpha = 0f
        bottom.alpha = 0f
        val dm = act.resources.displayMetrics
        val req = max(dm.widthPixels, dm.heightPixels)
        // A big picture can take a moment: the ring comes in only if it isn't there after 180 ms.
        root.postDelayed({
            if (!image.hasBitmap && !closing) {
                loading.visibility = View.VISIBLE
                loading.fadeTo(1f, 160)
                backdrop.animate().alpha(0.85f).setDuration(200).start()
            }
        }, 180)
        Thread {
            val b = source.load(act, req)
            act.runOnUiThread {
                loading.animate().cancel()
                loading.visibility = View.GONE
                if (b == null) {
                    act.snack(Txt.cantOpenPhoto)
                    try {
                        dialog.dismiss()
                    } catch (e: Throwable) { Watch.caught(e, "v2_Photos.kt:509");
                    }
                    return@runOnUiThread
                }
                image.setBitmap(b)
                near[index] = b
                preload()
                image.post {
                    val r = sourceRect()
                    if (r != null) from?.visibility = View.INVISIBLE
                    val a0 = backdrop.alpha
                    image.enterFrom(r, { t -> backdrop.alpha = max(a0, t) }) {}
                    top.fadeTo(1f, 200, 120)
                    bottom.fadeTo(1f, 200, 120)
                }
            }
        }.start()
    }

    /** Replaces the picture (e.g. after editing it). */
    fun reload(src: PhotoSource) {
        source = src
        val dm = act.resources.displayMetrics
        Thread {
            val b = src.load(act, max(dm.widthPixels, dm.heightPixels))
            act.runOnUiThread { if (b != null) image.setBitmap(b) }
        }.start()
    }

    private fun sourceRect(): RectF? {
        if (movedAway) return null
        val v = from ?: return null
        if (!v.isAttachedToWindow || v.width == 0 || !v.isShown && v.visibility != View.INVISIBLE) return null
        val a = IntArray(2)
        v.getLocationOnScreen(a)
        val b = IntArray(2)
        image.getLocationOnScreen(b)
        val r = RectF((a[0] - b[0]).toFloat(), (a[1] - b[1]).toFloat(), (a[0] - b[0] + v.width).toFloat(), (a[1] - b[1] + v.height).toFloat())
        if (r.bottom < 0f || r.top > image.height) return null
        return r
    }

    private fun toggleUi() {
        uiShown = !uiShown
        val a = if (uiShown) 1f else 0f
        top.animate().alpha(a).setDuration(180).start()
        bottom.animate().alpha(a).setDuration(180).start()
    }

    fun close() {
        if (closing) return
        closing = true
        top.animate().alpha(0f).setDuration(120).start()
        bottom.animate().alpha(0f).setDuration(120).start()
        val a0 = backdrop.alpha
        image.exitTo(sourceRect(), { t -> backdrop.alpha = a0 * t }) { finish() }
    }

    private fun closeBySwipe() {
        if (closing) return
        closing = true
        image.flyAway({ backdrop.alpha = it }) { finish() }
    }

    private fun finish() {
        from?.visibility = View.VISIBLE
        try {
            dialog.dismiss()
        } catch (e: Throwable) { Watch.caught(e, "v2_Photos.kt:573");
        }
        onClosed?.invoke()
    }

    /** Snackbar inside the viewer. */
    fun snack(text: String) {
        MgSnackbar.show(root, s, text)
    }
}

/** Viewer for a channel post: channel name + date on top, ⋮ → Save to gallery, the caption below. */
class ChannelPhotoViewer(
    act: BaseActivity,
    source: PhotoSource,
    from: View?,
    title: String,
    subtitle: String,
    caption: String?,
) : PhotoViewer(act, source, from) {
    init {
        val texts = act.column()
        texts.addView(act.text(title, Ty.titleMedium, Color.WHITE, 1))
        texts.addView(act.text(subtitle, Ty.bodySmall, 0xB3FFFFFF.toInt(), 1))
        top.addView(texts, lp(0, WRAP, 1f).apply { marginStart = act.dp(8) })
        lateinit var moreBtn: View
        moreBtn = act.iconButton(R.drawable.ic_more_vert, Color.WHITE, Txt.more) {
            MgMenu.show(moreBtn, s, listOf(
                SheetAction(Txt.saveToGallery, R.drawable.ic_download) { saveToGallery() },
            ), dark = true)
        }
        top.addView(moreBtn)
        if (!caption.isNullOrBlank()) {
            val t = act.text(caption.trim(), Ty.bodyMedium, Color.WHITE, 4).apply {
                setPadding(act.dp(16), 0, act.dp(16), act.dp(8))
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            }
            bottom.addView(t, lp(MATCH, WRAP))
        }
    }

    private fun saveToGallery() {
        Gallery.save(act, source) { ok -> snack(if (ok) Txt.photoSaved else Txt.saveFailed) }
    }
}
