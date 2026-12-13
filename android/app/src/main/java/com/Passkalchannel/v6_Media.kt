// v6 picture intake: every picture is checked, re-drawn from its pixels and saved under a hash name
// with the Passkal stamp. Anything too big or not a real picture is skipped silently.
package com.Passkalchannel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.math.max
import kotlin.math.min

object SafeImages {
    private val allowed = setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/heif", "image/heic", "image/bmp")

    private fun dir(ctx: Context): File = File(ctx.filesDir, "images").apply { mkdirs() }

    /**
     * Returns the saved file, or null when the picture is refused: bigger than
     * [Rules6.IMAGE_MAX_BYTES], more than [Rules6.IMAGE_MAX_SIDE] px on a side or
     * [Rules6.IMAGE_MAX_PIXELS] in all, not a picture type, or broken. Callers skip a null
     * without telling anyone. Run off the UI thread.
     *
     * Why re-draw: the new file holds only pixels Passkal drew itself, so hidden data, odd
     * headers or a crafted file can't travel on (the decoder only ever sees size-checked input).
     */
    fun import(ctx: Context, uri: Uri, maxSide: Int = Rules6.IMAGE_OUT_SIDE): String? = try {
        val bytes = sizeOf(ctx, uri)
        if (bytes == null || bytes <= 0L || bytes > Rules6.IMAGE_MAX_BYTES) {
            null
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val w = bounds.outWidth
            val h = bounds.outHeight
            val type = bounds.outMimeType?.lowercase().orEmpty()
            if (w <= 0 || h <= 0 || type !in allowed || w > Rules6.IMAGE_MAX_SIDE || h > Rules6.IMAGE_MAX_SIDE ||
                w.toLong() * h.toLong() > Rules6.IMAGE_MAX_PIXELS
            ) {
                null
            } else {
                val decoded = decodeSmall(ctx, uri, w, h, maxSide)
                if (decoded == null) null else save(ctx, decoded.first, if (decoded.second) 0 else rotationOf(ctx, uri), maxSide)
            }
        }
    } catch (e: Throwable) { Watch.caught(e, "v6_Media.kt:62");
        null
    }

    /**
     * Decodes straight to about [maxSide] (Android 9+: ImageDecoder with a target size; older: power-of-two
     * sampling), so a huge picture never sits in memory at full size.
     */
    private fun decodeSmall(ctx: Context, uri: Uri, w: Int, h: Int, maxSide: Int): Pair<Bitmap, Boolean>? {
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            try {
                // ImageDecoder already turns the picture upright (EXIF), so no second turn afterwards.
                val b = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
                    val sw = info.size.width
                    val sh = info.size.height
                    val kk = min(1f, maxSide.toFloat() / max(1, max(sw, sh)))
                    d.setTargetSize(max(1, (sw * kk).toInt()), max(1, (sh * kk).toInt()))
                    d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                }
                return Pair(b, true)
            } catch (e: Throwable) {
                Watch.caught(e, "v6_Media.kt:decodeSmall")
            }
        }
        var sample = 1
        while (w / (sample * 2) >= maxSide || h / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val b = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        return Pair(b, false)
    }

    /** Re-draws [src] upright on a clean canvas, saves it as JPEG named by its SHA-256 and stamps it. */
    private fun save(ctx: Context, src: Bitmap, degrees: Int, maxSide: Int): String? {
        val scale = min(1f, maxSide.toFloat() / max(src.width, src.height))
        val turned = degrees == 90 || degrees == 270
        val outW = max(1, ((if (turned) src.height else src.width) * scale).toInt())
        val outH = max(1, ((if (turned) src.width else src.height) * scale).toInt())
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        val m = Matrix()
        m.postTranslate(-src.width / 2f, -src.height / 2f)
        m.postRotate(degrees.toFloat())
        m.postScale(scale, scale)
        m.postTranslate(outW / 2f, outH / 2f)
        c.drawBitmap(src, m, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        val buf = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, 88, buf)
        out.recycle()
        val data = buf.toByteArray()
        val hash = Hash6.sha256(data)
        val file = File(dir(ctx), "$hash.jpg")
        if (!file.exists()) {
            FileOutputStream(file).use { it.write(data) }
            stamp(file, hash)
        }
        return file.absolutePath
    }

    /** The Passkal stamp: who made the file and its fingerprint, inside the picture's own details. */
    private fun stamp(file: File, hash: String) {
        try {
            val exif = ExifInterface(file.absolutePath)
            exif.setAttribute("Software", "Passkal")
            exif.setAttribute("ImageUniqueID", hash.take(32))
            exif.saveAttributes()
        } catch (e: Throwable) { Watch.caught(e, "v6_Media.kt:102");
        }
    }

    private fun sizeOf(ctx: Context, uri: Uri): Long? {
        if (uri.scheme == "file") return uri.path?.let { File(it).length() }
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) {
                    val n = c.getLong(0)
                    if (n > 0) return n
                }
            }
        } catch (e: Throwable) { Watch.caught(e, "v6_Media.kt:115");
        }
        // Unknown size: count, but stop just after the limit.
        return ctx.contentResolver.openInputStream(uri)?.use { count(it) }
    }

    private fun count(input: InputStream): Long {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > Rules6.IMAGE_MAX_BYTES) break
        }
        return total
    }

    private fun rotationOf(ctx: Context, uri: Uri): Int {
        if (Build.VERSION.SDK_INT < 24 && uri.scheme != "file") return 0
        return try {
            val exif = if (uri.scheme == "file") {
                ExifInterface(uri.path ?: return 0)
            } else {
                ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it) } ?: return 0
            }
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (e: Throwable) { Watch.caught(e, "v6_Media.kt:147");
            0
        }
    }
}
