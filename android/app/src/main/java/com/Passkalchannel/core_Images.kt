// Local pictures: copy a picked image into the app, load it scaled down, draw it with rounded corners.
package com.Passkalchannel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.view.View
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

object Images {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private fun dir(ctx: Context): File = File(ctx.filesDir, "images").apply { mkdirs() }

    /** Copies a gallery image (content:// Uri) into app storage, max [maxSide] px, upright. Run off the UI thread. */
    fun importImage(ctx: Context, uri: Uri, maxSide: Int = 1600): String? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (bmp == null) {
            null
        } else {
            val degrees = rotationOf(ctx, uri)
            val scale = min(1f, maxSide.toFloat() / max(bmp.width, bmp.height))
            if (degrees != 0 || scale < 1f) {
                val m = Matrix()
                m.postScale(scale, scale)
                m.postRotate(degrees.toFloat())
                val turned = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                if (turned !== bmp) bmp.recycle()
                bmp = turned
            }
            val file = File(dir(ctx), UUID.randomUUID().toString() + ".jpg")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bmp.recycle()
            file.absolutePath
        }
    } catch (e: Throwable) { Watch.caught(e, "core_Images.kt:58");
        null
    }

    private fun rotationOf(ctx: Context, uri: Uri): Int {
        if (Build.VERSION.SDK_INT < 24) return 0
        return try {
            ctx.contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        } catch (e: Throwable) { Watch.caught(e, "core_Images.kt:73");
            0
        }
    }

    /** Width / height of a stored image, or null if it is missing. */
    fun aspect(path: String): Float? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth.toFloat() / o.outHeight else null
    }

    /** Already decoded at this size (memory only, no disk work). */
    fun peek(path: String, reqPx: Int): Bitmap? = cache.get("$path@$reqPx")

    /** Decodes [path] at about [reqPx] on its long side (cached). */
    fun load(path: String, reqPx: Int): Bitmap? {
        val key = "$path@$reqPx"
        cache.get(key)?.let { return it }
        // Moving channel pictures: our own memory-safe decoder, never the system's GIF code.
        if (GifCodec.isGifFile(path)) return GifCodec.firstFrame(path, reqPx)?.also { cache.put(key, it) }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= reqPx) sample *= 2
        val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        cache.put(key, bmp)
        return bmp
    }

    fun delete(path: String?) {
        if (path.isNullOrEmpty()) return
        try {
            File(path).delete()
        } catch (e: Throwable) { Watch.caught(e, "core_Images.kt:103");
        }
    }
}

/** Decodes pictures off the UI thread; the newest request for a view wins. */
object ImageJobs {
    private val pool = java.util.concurrent.Executors.newFixedThreadPool(3) { r -> Thread(r, "img-decode").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    fun into(view: RoundedImageView, key: String, work: () -> Bitmap?) {
        view.loadKey = key
        pool.execute {
            val b = try { work() } catch (e: Throwable) { null }
            main.post { if (view.loadKey == key && b != null) view.setBitmap(b) }
        }
    }
}

/** Draws a bitmap centre-cropped inside rounded corners (any corner radii) or a circle. */
class RoundedImageView(ctx: Context) : View(ctx) {
    var loadKey: String? = null
    private var bitmap: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val m = Matrix()
    private var radii = FloatArray(8)
    var circle = false

    fun setBitmap(value: Bitmap?) {
        bitmap = value
        paint.shader = value?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        invalidate()
    }

    /** Corners in px: topLeft, topRight, bottomRight, bottomLeft. */
    fun setCorners(tl: Float, tr: Float, br: Float, bl: Float) {
        radii = floatArrayOf(tl, tl, tr, tr, br, br, bl, bl)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = bitmap ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val scale = max(w / bmp.width, h / bmp.height)
        m.reset()
        m.setScale(scale, scale)
        m.postTranslate((w - bmp.width * scale) / 2f, (h - bmp.height * scale) / 2f)
        paint.shader?.setLocalMatrix(m)
        path.reset()
        if (circle) {
            path.addCircle(w / 2f, h / 2f, min(w, h) / 2f, Path.Direction.CW)
        } else {
            path.addRoundRect(RectF(0f, 0f, w, h), radii, Path.Direction.CW)
        }
        canvas.drawPath(path, paint)
    }
}
