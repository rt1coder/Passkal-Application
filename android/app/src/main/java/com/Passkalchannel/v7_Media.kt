// v7 pictures & files on the server (Cloudflare R2): upload, download with progress, the tiny
// blurred preview that travels inside each post, and where downloaded files are kept.
package com.Passkalchannel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import org.json.JSONObject

/** A picture or file stored on the server. [thumb] = a ~40 px JPEG (base64) shown blurred until it's downloaded. */
class CloudMedia(
    val id: String,
    val kind: String,
    val name: String,
    val size: Long,
    val mime: String,
    val w: Int,
    val h: Int,
    val thumb: String,
    val dur: Int = 0,
    val wave: String = "",
    /** v34: a round video message. */
    val round: Boolean = false,
) {
    val isPhoto: Boolean get() = kind == "photo"
    val isVoice: Boolean get() = kind == "voice"
    val isVideo: Boolean get() = kind == "video"

    fun toJson(): JSONObject = JSONObject().put("id", id).put("kind", kind).put("name", name).put("size", size)
        .put("mime", mime).put("w", w).put("h", h).put("thumb", thumb).put("dur", dur).put("wave", wave).put("round", round)

    companion object {
        fun from(o: JSONObject): CloudMedia? {
            val id = o.optString("id")
            if (!Regex("^m[A-Za-z0-9]{31}$").matches(id)) return null
            return CloudMedia(id, o.optString("kind"), o.optString("name"), o.optLong("size"), o.optString("mime"),
                o.optInt("w"), o.optInt("h"), o.optString("thumb"), o.optInt("dur"), o.optString("wave"), o.optBoolean("round") && o.optString("kind") == "video")
        }
    }
}

object MediaFiles {
    private fun dir(ctx: Context) = File(ctx.filesDir, "cloud").apply { mkdirs() }

    /** Where a downloaded copy lives: pictures as <id>.jpg, files in a folder named <id> under their own name. */
    fun target(ctx: Context, id: String, kind: String, name: String): File = when (kind) {
        "photo", "avatar" -> File(dir(ctx), "$id.jpg")
        else -> File(File(dir(ctx), id).apply { mkdirs() }, FileStore.safeName(name).ifEmpty { "file" })
    }

    /** The downloaded copy, if it's complete. */
    /** v35: a picture we sent ourselves becomes its own downloaded copy (copied in the background). */
    fun keepOwn(ctx: Context, id: String, path: String) {
        val app = ctx.applicationContext
        Thread {
            try {
                val src = File(path)
                val dst = target(app, id, "photo", "photo.jpg")
                if (src.exists() && src.length() > 0 && !dst.exists()) {
                    val tmp = File(dst.parentFile, dst.name + ".part")
                    src.inputStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                    if (!tmp.renameTo(dst)) tmp.delete()
                }
            } catch (e: Throwable) {
                Watch.caught(e, "v7_Media.kt:keepOwn")
            }
        }.start()
    }

    fun cached(ctx: Context, m: CloudMedia): String? {
        val f = target(ctx, m.id, m.kind, m.name)
        return if (f.exists() && f.length() > 0 && (m.size <= 0 || f.length() == m.size)) f.absolutePath else null
    }

    fun clear(ctx: Context): Long {
        var n = 0L
        dir(ctx).walkBottomUp().forEach { if (it.isFile) n += it.length(); it.delete() }
        return n
    }

    fun size(ctx: Context): Long = dir(ctx).walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

object Thumbs6 {
    /** ~40 px JPEG of a picture, as base64 (≈1-2 KB). */
    fun make(path: String): String = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= 40 && o.outHeight / (sample * 2) >= 40) sample *= 2
        val b = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: throw IllegalStateException()
        val k = 40f / maxOf(b.width, b.height)
        val small = Bitmap.createScaledBitmap(b, maxOf(1, (b.width * k).toInt()), maxOf(1, (b.height * k).toInt()), true)
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 45, out)
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP).takeIf { it.length <= 3800 }.orEmpty()
    } catch (e: Throwable) { Watch.caught(e, "v7_Media.kt:84");
        ""
    }

    private val smooth = android.util.LruCache<String, Bitmap>(80)

    /** The tiny preview as it is (not softened): for small places like the pinned bar (36 dp). */
    fun raw(b64: String): Bitmap? = try {
        if (b64.isEmpty()) null else Base64.decode(b64, Base64.NO_WRAP).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    } catch (e: Throwable) {
        null
    }

    /**
     * The tiny preview, made soft: the 40 px JPEG is enlarged to ~120 px and blurred three times
     * (a smooth glow of the picture's colours) instead of showing its blocks and JPEG noise.
     */
    fun decode(b64: String): Bitmap? = try {
        if (b64.isEmpty()) null else smooth.get(b64) ?: run {
            val raw = Base64.decode(b64, Base64.NO_WRAP).let { BitmapFactory.decodeByteArray(it, 0, it.size) } ?: return@run null
            val k = 120f / maxOf(raw.width, raw.height)
            val w = maxOf(2, (raw.width * k).toInt())
            val h = maxOf(2, (raw.height * k).toInt())
            val big = Bitmap.createScaledBitmap(raw, w, h, true)
            val px = IntArray(w * h)
            big.getPixels(px, 0, w, 0, 0, w, h)
            repeat(3) { blur(px, w, h, 5) }
            val out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            smooth.put(b64, out)
            out
        }
    } catch (e: Throwable) { Watch.caught(e, "v7_Media.kt:90");
        null
    }

    /** Box blur (rows then columns), edges clamped. */
    private fun blur(px: IntArray, w: Int, h: Int, r: Int) {
        val tmp = IntArray(px.size)
        val div = 2 * r + 1
        fun pass(src: IntArray, dst: IntArray, len: Int, lines: Int, step: Int, lineStep: Int) {
            for (l in 0 until lines) {
                var ra = 0; var rr = 0; var rg = 0; var rb = 0
                val base = l * lineStep
                for (i in -r..r) {
                    val c = src[base + i.coerceIn(0, len - 1) * step]
                    ra += c ushr 24; rr += (c shr 16) and 255; rg += (c shr 8) and 255; rb += c and 255
                }
                for (i in 0 until len) {
                    dst[base + i * step] = ((ra / div) shl 24) or ((rr / div) shl 16) or ((rg / div) shl 8) or (rb / div)
                    val out = src[base + (i - r).coerceIn(0, len - 1) * step]
                    val inn = src[base + (i + r + 1).coerceIn(0, len - 1) * step]
                    ra += (inn ushr 24) - (out ushr 24)
                    rr += ((inn shr 16) and 255) - ((out shr 16) and 255)
                    rg += ((inn shr 8) and 255) - ((out shr 8) and 255)
                    rb += (inn and 255) - (out and 255)
                }
            }
        }
        pass(px, tmp, w, h, 1, w)
        pass(tmp, px, h, w, w, 1)
    }
}

class UploadResult(val ok: Boolean, val id: String, val w: Int, val h: Int, val error: String?)

/** Sends and fetches files; the bytes stream, the answer comes back on the UI thread. */
object Transfer {
    private val pool = Executors.newFixedThreadPool(2)
    private val fast = Executors.newFixedThreadPool(4) { r -> Thread(r, "media-get") }
    private val main = Handler(Looper.getMainLooper())

    /** [kind]: photo | file | avatar. */
    fun upload(ctx: Context, file: File, kind: String, name: String, mime: String, extra: Map<String, String> = emptyMap(), done: (UploadResult) -> Unit) {
        val app = ctx.applicationContext
        val uid = Session.key(app)
        pool.execute {
            var r = uploadOnce(app, uid, file, kind, name, mime, extra)
            if (r.error == "token_expired" && Api.refreshNow(app, uid)) r = uploadOnce(app, uid, file, kind, name, mime, extra)
            if (r.error == "attest_required" && AppAttest.fresh(app)) r = uploadOnce(app, uid, file, kind, name, mime, extra)
            main.post { done(r) }
        }
    }

    private fun uploadOnce(ctx: Context, uid: String, file: File, kind: String, name: String, mime: String, extra: Map<String, String> = emptyMap()): UploadResult {
        if (!Backend.API_BASE.startsWith("https://")) return UploadResult(false, "", 0, 0, "no_server")
        val token = Tokens.access(uid) ?: return UploadResult(false, "", 0, 0, "token_expired")
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(Backend.API_BASE + "/v1/media/upload").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.instanceFollowRedirects = false
            conn.doOutput = true
            Api.stamp(ctx, conn)
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("X-Kind", kind)
            conn.setRequestProperty("X-Name", URLEncoder.encode(name.take(100), "UTF-8"))
            conn.setRequestProperty("Content-Type", mime.ifEmpty { "application/octet-stream" })
            extra.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.setFixedLengthStreamingMode(file.length())
            FileInputStream(file).use { input -> conn.outputStream.use { input.copyTo(it, 64 * 1024) } }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().take(64 * 1024).toByteArray().toString(Charsets.UTF_8) }.orEmpty()
            val o = try { JSONObject(text) } catch (e: Throwable) { Watch.caught(e, "v7_Media.kt:133"); JSONObject() }
            if (code in 200..299) UploadResult(true, o.optString("id"), o.optInt("w"), o.optInt("h"), null)
            else UploadResult(false, "", 0, 0, if (code == 401) "token_expired" else o.optString("error").ifEmpty { "network" })
        } catch (e: Throwable) { Watch.caught(e, "v7_Media.kt:136");
            UploadResult(false, "", 0, 0, "network")
        } finally {
            conn?.disconnect()
        }
    }

    /** Downloads [id] into [target] (via a temporary file); [progress] 0..1 on the UI thread. */
    /** The same file asked twice at once (the screen and the background): one download, both told. */
    private val joining = HashMap<String, ArrayList<(Boolean) -> Unit>>()
    private val stopped = java.util.Collections.synchronizedSet(HashSet<String>())
    private val going = java.util.Collections.synchronizedMap(HashMap<String, Float>())

    /** Stops a big download (what came already stays, the next tap goes on from there). */
    fun stop(id: String) {
        stopped.add(id)
    }

    /** How far a big download is (0..1), or null when none is running. */
    fun progressOf(id: String): Float? = going[id]

    fun download(ctx: Context, id: String, target: File, expected: Long, progress: (Float) -> Unit, big: Boolean = false, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        val uid = Session.key(app)
        val key = id + "|" + target.absolutePath
        joining[key]?.let { waiters ->
            waiters.add(done)
            return
        }
        joining[key] = ArrayList()
        stopped.remove(id)
        if (big) going[id] = 0f
        (if (big) pool else fast).execute {
            var r = downloadOnce(app, uid, id, target, expected, progress, big)
            if (r == 401 && Api.refreshNow(app, uid)) r = downloadOnce(app, uid, id, target, expected, progress, big)
            going.remove(id)
            main.post {
                val others = joining.remove(key).orEmpty()
                done(r == 200)
                others.forEach { it(r == 200) }
            }
        }
    }

    private fun downloadOnce(ctx: Context, uid: String, id: String, target: File, expected: Long, progress: (Float) -> Unit, big: Boolean = false): Int {
        if (!Backend.API_BASE.startsWith("https://")) return 0
        val token = Tokens.access(uid) ?: return 401
        var conn: HttpURLConnection? = null
        val tmp = File(target.parentFile, target.name + ".part")
        // Big files: what came before stays, and the download goes on from there (Range).
        val have = if (big && tmp.exists()) tmp.length() else 0L
        val most = if (big) FileSafety.MAX + 1024 else Rules6.FILE_MAX_BYTES + 1024
        return try {
            conn = URL(Backend.API_BASE + "/v1/media/" + id).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.instanceFollowRedirects = false
            Api.stamp(ctx, conn)
            conn.setRequestProperty("Authorization", "Bearer $token")
            if (have > 0 && (expected <= 0 || have < expected)) conn.setRequestProperty("Range", "bytes=$have-")
            val code = conn.responseCode
            if (code != 200 && code != 206) {
                conn.disconnect()
                return code
            }
            val append = code == 206 && have > 0
            val total = if (expected > 0) expected else conn.contentLength.toLong() + (if (append) have else 0L)
            var got = if (append) have else 0L
            var lastTick = 0L
            conn.inputStream.use { input ->
                FileOutputStream(tmp, append).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (big && id in stopped) throw java.util.concurrent.CancellationException("stopped")
                        val n = input.read(buf)
                        if (n < 0) break
                        got += n
                        if (got > most) throw IllegalStateException("too big")
                        out.write(buf, 0, n)
                        val now = System.currentTimeMillis()
                        if (total > 0 && now - lastTick > 80) {
                            lastTick = now
                            val f = (got.toFloat() / total).coerceIn(0f, 1f)
                            if (big) going[id] = f
                            main.post { progress(f) }
                        }
                    }
                }
            }
            // Exactly the size the post says, or it isn't kept.
            if (expected > 0 && tmp.length() != expected) {
                tmp.delete()
                return 0
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return 0
            }
            main.post { progress(1f) }
            200
        } catch (e: Throwable) {
            if (e !is java.util.concurrent.CancellationException) Watch.caught(e, "v7_Media.kt:195")
            if (!big) tmp.delete()
            conn?.disconnect()
            0
        }
    }
}
