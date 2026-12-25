// v34: files up to 3 GB (apps up to 1 GB). Sent in 8 MB pieces straight from the phone's file (no copy),
// going on after a cut or a restart; checked twice (server and phone) that the bytes match the name;
// opened only after a warning for apps (APK) and for every type that isn't a plain document or media.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.webkit.MimeTypeMap
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.sin
import org.json.JSONArray
import org.json.JSONObject

/** What a file is, what its name may show, and how it opens safely. */
object FileSafety {
    const val MAX = 3L * 1024 * 1024 * 1024
    const val APK_MAX = 1024L * 1024 * 1024
    const val PART = 8L * 1024 * 1024
    /** A sender keeps their own copy of files up to this size (bigger ones are fetched again). */
    const val KEEP = 50L * 1024 * 1024

    val APK = setOf("apk", "apks", "xapk", "apkm", "aab")

    // Opened without a warning: plain documents, pictures, sound, video and archives. Everything else
    // (scripts, pages, programs, unknown types) asks first: a short safe list instead of a list of bad
    // types, so a type nobody thought of (".pyzw") still warns.
    private val SAFE = setOf(
        "pdf", "txt", "md", "csv", "tsv", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf", "epub",
        "png", "jpg", "jpeg", "gif", "webp", "heic", "heif", "bmp", "avif",
        "mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav", "mid", "midi",
        "mp4", "m4v", "mkv", "webm", "mov", "3gp", "avi",
        "zip", "rar", "7z", "gz", "tgz", "tar", "srt", "vtt", "lrc", "ttf", "otf",
    )

    private val MIME = mapOf(
        "pdf" to "application/pdf", "txt" to "text/plain", "md" to "text/markdown", "csv" to "text/csv",
        "apk" to "application/vnd.android.package-archive", "zip" to "application/zip", "rar" to "application/vnd.rar",
        "7z" to "application/x-7z-compressed", "epub" to "application/epub+zip", "json" to "application/json",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    )

    private val hidden = Regex("[\\u0000-\\u001F\\u007F-\\u009F\\u00AD\\u034F\\u061C\\u115F\\u1160\\u17B4\\u17B5\\u180B-\\u180E\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u206F\\u3164\\uFE00-\\uFE0F\\uFEFF\\uFFA0\\uFFF9-\\uFFFB]")
    private val oddSpace = Regex("[\\u2000-\\u200A\\u202F\\u205F\\u3000\\u00A0]")

    /** The same cleaning as the server: no hidden direction marks (RLO), no control characters, no paths. */
    fun clean(n: String): String {
        var s = n.replace(hidden, "").replace(oddSpace, " ")
        s = s.replace(Regex("[/\\\\:*?\"<>|]"), "_").replace(Regex("\\s+"), " ").trim()
        s = s.replace(Regex("^[.\\s_]+"), "").replace(Regex("[.\\s]+$"), "")
        if (s.length > 120) {
            val e = ext(s)
            val keep = if (e.isEmpty()) "" else ".$e"
            s = s.take(120 - keep.length).trim() + keep
        }
        return s.ifEmpty { "file" }
    }

    fun ext(n: String): String = Regex("\\.([A-Za-z0-9]{1,10})$").find(n)?.groupValues?.get(1)?.lowercase(Locale.US).orEmpty()

    fun isApk(n: String): Boolean = ext(n) in APK

    fun risky(n: String): Boolean = ext(n) !in SAFE

    fun limit(n: String): Long = if (isApk(n)) APK_MAX else MAX

    fun mimeFor(n: String): String {
        val e = ext(n)
        return MIME[e] ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(e) ?: "application/octet-stream"
    }

    private fun starts(b: ByteArray, vararg x: Int, at: Int = 0): Boolean {
        if (b.size < at + x.size) return false
        for (i in x.indices) if ((b[at + i].toInt() and 0xFF) != x[i]) return false
        return true
    }

    /** Second check on the phone (the server checked first): the first bytes must match the name. */
    fun matches(f: File, name: String): Boolean {
        val head = ByteArray(16)
        val n = try { FileInputStream(f).use { it.read(head) } } catch (e: Throwable) { -1 }
        if (n < 4) return n >= 0 && ext(name) !in setOf("pdf", "png", "jpg", "jpeg", "gif", "zip", "apk")
        val zip = starts(head, 0x50, 0x4B, 0x03, 0x04) || starts(head, 0x50, 0x4B, 0x05, 0x06)
        return when (ext(name)) {
            "pdf" -> starts(head, 0x25, 0x50, 0x44, 0x46)
            "png" -> starts(head, 0x89, 0x50, 0x4E, 0x47)
            "jpg", "jpeg" -> starts(head, 0xFF, 0xD8, 0xFF)
            "gif" -> starts(head, 0x47, 0x49, 0x46, 0x38)
            "rar" -> starts(head, 0x52, 0x61, 0x72, 0x21)
            "7z" -> starts(head, 0x37, 0x7A, 0xBC, 0xAF)
            "zip", "docx", "xlsx", "pptx", "odt", "ods", "odp", "epub", "jar", in APK -> zip
            "mp4", "m4v", "mov", "m4a", "3gp" -> starts(head, 0x66, 0x74, 0x79, 0x70, at = 4) || !zip
            "txt", "md", "csv", "json", "html", "htm", "svg", "xml", "js" -> !zip && !starts(head, 0x4D, 0x5A) && !starts(head, 0x7F, 0x45, 0x4C, 0x46)
            else -> true
        }
    }

    /** Opens a downloaded file: checked, then a warning first where one is due. */
    fun open(act: V3Activity, a: Attachment) {
        val f = File(a.path)
        if (!f.exists()) return act.errorNote(Tx6.downloadFailed)
        val name = clean(a.name)
        Thread {
            val ok = matches(f, name)
            act.runOnUiThread {
                if (act.isFinishing) return@runOnUiThread
                when {
                    !ok -> act.errorNote(Tx6.fileMismatch)
                    isApk(name) -> ApkWarnSheet(act, name, a.size) { launch(act, a, name) }.show()
                    risky(name) -> MgDialog.show(act, act.s, Tx6.riskTitle, String.format(Locale.US, Tx6.riskBody, ext(name).uppercase(Locale.US).ifEmpty { "?" }), Tx6.riskOpen, Txt.cancel) { launch(act, a, name) }
                    else -> launch(act, a, name)
                }
            }
        }.start()
    }

    private fun launch(act: V3Activity, a: Attachment, name: String) {
        try {
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(FileStore.uriFor(act, a), mimeFor(name))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            act.startActivity(Intent.createChooser(i, name))
        } catch (e: Throwable) {
            Watch.caught(e, "v34_Files.kt:launch")
            act.note(Tx3.noAppForFile)
        }
    }
}

/** A warning sign with rings going out from it; it shakes once when it appears. */
class WarnPulse(ctx: Context, private val color: Int, private val soft: Int) : View(ctx) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tri = Paint(Paint.ANTI_ALIAS_FLAG).apply { pathEffect = CornerPathEffect(ctx.dpf(6f)) }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeCap = Paint.Cap.ROUND }
    private val path = Path()
    private var t = 0f
    private var shake = 0f
    private var grow = 0f
    private var loop: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            interpolator = OvershootInterpolator(2.2f)
            addUpdateListener { grow = it.animatedValue as Float; invalidate() }
            start()
        }
        ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = 420
            duration = 700
            addUpdateListener { v -> val f = v.animatedValue as Float; shake = sin(f * Math.PI * 6).toFloat() * (1f - f) * 9f; invalidate() }
            start()
        }
        loop = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2200
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        loop?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val r0 = min(w, h) * 0.30f
        val r1 = min(w, h) * 0.5f
        ring.strokeWidth = context.dpf(2f)
        for (k in 0 until 3) {
            val p = (t + k / 3f) % 1f
            ring.color = color
            ring.alpha = ((1f - p) * 110).toInt()
            c.drawCircle(cx, cy, r0 + (r1 - r0) * p, ring)
        }
        fill.color = soft
        c.drawCircle(cx, cy, r0 * grow, fill)
        c.save()
        c.rotate(shake, cx, cy + r0 * 0.5f)
        c.scale(grow, grow, cx, cy)
        val s = r0 * 1.15f
        path.reset()
        path.moveTo(cx, cy - s * 0.62f)
        path.lineTo(cx + s * 0.66f, cy + s * 0.5f)
        path.lineTo(cx - s * 0.66f, cy + s * 0.5f)
        path.close()
        tri.color = color
        c.drawPath(path, tri)
        mark.strokeWidth = s * 0.13f
        c.drawLine(cx, cy - s * 0.22f, cx, cy + s * 0.14f, mark)
        c.drawPoint(cx, cy + s * 0.33f, mark)
        c.restore()
    }
}

/**
 * Opening an app file (APK): a clear, moving warning. "Open" works only after ticking that you
 * understand Passkal doesn't check these files and isn't responsible for them.
 */
class ApkWarnSheet(act: BaseActivity, name: String, size: Long, private val onOpen: () -> Unit) : MgSheet(act) {
    init {
        val col = act.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(act.dp(24), act.dp(4), act.dp(24), act.dp(20))
        }
        col.addView(WarnPulse(act, s.error, s.errorContainer), lp(act.dp(132), act.dp(132)))
        col.addView(act.text(Tx6.apkWarnTitle, Ty.headlineSmall, s.onSurface).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = act.dp(6) })
        val file = act.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(s.surfaceContainerHigh, act.dpf(16f))
            setPadding(act.dp(12), act.dp(10), act.dp(14), act.dp(10))
        }
        file.addView(FileIcon(act, name, 40))
        val names = act.column()
        names.addView(act.text(name, Ty.titleSmall, s.onSurface, 2).apply {
            ellipsize = TextUtils.TruncateAt.MIDDLE
            textDirection = View.TEXT_DIRECTION_LTR
        })
        names.addView(act.text(FileStore.sizeText(size), Ty.bodySmall, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LTR })
        file.addView(names, lp(0, WRAP, 1f).apply { marginStart = act.dp(12) })
        col.addView(file, lp(MATCH, WRAP).apply { topMargin = act.dp(16) })
        col.addView(act.text(Tx6.apkWarnBody, Ty.bodyMedium, s.onSurfaceVariant), lp(MATCH, WRAP).apply { topMargin = act.dp(14) })
        val open = act.textButton(Tx6.apkWarnOpen, s) {
            close()
            onOpen()
        }.apply {
            setTextColor(s.error)
            isEnabled = false
            alpha = 0.38f
        }
        val box = View(act)
        var on = false
        fun paintBox() {
            box.background = if (on) rounded(s.error, act.dpf(4f)) else stroke(act.dpf(4f), act.dp(2), s.onSurfaceVariant)
        }
        paintBox()
        val agree = act.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rippleRound(s.onSurface, act.dpf(12f))
            setPadding(act.dp(8), act.dp(10), act.dp(8), act.dp(10))
            isClickable = true
            setOnClickListener {
                on = !on
                paintBox()
                open.isEnabled = on
                open.animate().alpha(if (on) 1f else 0.38f).setDuration(160).start()
            }
        }
        agree.addView(box, lp(act.dp(20), act.dp(20)))
        agree.addView(act.text(Tx6.apkWarnCheck, Ty.bodyMedium, s.onSurface), lp(0, WRAP, 1f).apply { marginStart = act.dp(12) })
        col.addView(agree, lp(MATCH, WRAP).apply { topMargin = act.dp(10) })
        val buttons = act.row().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        buttons.addView(open)
        buttons.addView(act.filledButton(Txt.cancel, s, 40) { close() }, lp(WRAP, WRAP).apply { marginStart = act.dp(8) })
        col.addView(buttons, lp(MATCH, WRAP).apply { topMargin = act.dp(12) })
        content.addView(col, flp(MATCH, WRAP))
    }
}

/** One file on its way up (kept on the phone, so it goes on after the app closes). */
class FileJob(val key: String, val channel: Long, val uri: String, val name: String, val size: Long, val caption: String) {
    var id = ""
    /** v48: posted by the server at this time (millis); 0 = now. */
    var sched = 0L
    var parts = JSONArray()
    var stage = 0

    fun toJson(): JSONObject = JSONObject().put("key", key).put("ch", channel).put("uri", uri).put("name", name).put("size", size)
        .put("cap", caption).put("id", id).put("parts", parts).put("stage", stage).put("sc", sched)

    companion object {
        fun from(o: JSONObject): FileJob = FileJob(o.optString("key"), o.optLong("ch"), o.optString("uri"), o.optString("name"), o.optLong("size"), o.optString("cap")).apply {
            id = o.optString("id")
            parts = o.optJSONArray("parts") ?: JSONArray()
            stage = o.optInt("stage")
            sched = o.optLong("sc")
        }
    }
}

/** Files are sent one after another, in 8 MB pieces read straight from the picked file. */
object FileQueue {
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val jobs = ArrayList<FileJob>()
    private var loaded = false
    @Volatile private var running = false
    private val progress = HashMap<String, Pair<Float, String>>()
    private val dead = java.util.Collections.synchronizedSet(HashSet<String>())
    private val listeners = ArrayList<java.lang.ref.WeakReference<(String) -> Unit>>()
    var onPosted: ((FileJob, Post) -> Unit)? = null
    var onFailed: ((FileJob, String) -> Unit)? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("passkal_v34_files_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)

    fun listen(f: (String) -> Unit) {
        listeners.removeAll { it.get() == null }
        listeners.add(java.lang.ref.WeakReference(f))
    }

    private fun emit(k: String) = main.post { listeners.toList().forEach { it.get()?.invoke(k) } }

    fun state(k: String): Pair<Float, String>? = progress[k]

    fun pendingFor(ctx: Context, channel: Long): List<FileJob> {
        load(ctx)
        return synchronized(jobs) { jobs.filter { it.channel == channel } }
    }

    private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val arr = JSONArray(prefs(ctx).getString("q", "[]") ?: "[]")
            for (i in 0 until arr.length()) jobs.add(FileJob.from(arr.getJSONObject(i)))
        } catch (e: Throwable) {
            Watch.caught(e, "v34_Files.kt:load")
        }
    }

    private fun save(ctx: Context) {
        val arr = JSONArray()
        synchronized(jobs) { jobs.forEach { arr.put(it.toJson()) } }
        prefs(ctx).edit().putString("q", arr.toString()).apply()
    }

    /** The size the phone gives for the file (or the real one, read from the file itself). */
    fun sizeOf(ctx: Context, item: FileItem): Long {
        if (item.size > 0) return item.size
        return try { ctx.contentResolver.openFileDescriptor(item.uri, "r")?.use { it.statSize } ?: -1L } catch (e: Throwable) { -1L }
    }

    fun add(ctx: Context, channel: Long, item: FileItem, caption: String, at: Long = 0L): String? {
        val app = ctx.applicationContext
        load(app)
        val name = FileSafety.clean(item.name)
        val size = sizeOf(app, item)
        if (size <= 0) return "empty"
        if (size > FileSafety.limit(name)) return if (FileSafety.isApk(name)) "apk_too_big" else "too_big"
        synchronized(jobs) { jobs.add(FileJob("f" + System.nanoTime(), channel, item.uri.toString(), name, size, caption).also { it.sched = at }) }
        save(app)
        kick(app)
        return null
    }

    fun resume(ctx: Context) {
        val app = ctx.applicationContext
        load(app)
        if (synchronized(jobs) { jobs.isNotEmpty() }) kick(app)
    }

    fun cancel(ctx: Context, key: String) {
        val app = ctx.applicationContext
        val j = synchronized(jobs) { jobs.firstOrNull { it.key == key } } ?: return
        dead.add(key)
        synchronized(jobs) { jobs.remove(j) }
        save(app)
        if (j.id.isNotEmpty()) Api.call(app, "POST", "/v1/file/abort", JSONObject().put("id", j.id)) { }
        progress.remove(key)
        emit(key)
    }

    private fun kick(app: Context) {
        if (running) return
        val next = synchronized(jobs) { jobs.firstOrNull() } ?: return
        running = true
        pool.execute {
            val r = try { work(app, next) } catch (e: Throwable) { Watch.caught(e, "v34_Files.kt:work"); "retry" }
            main.post {
                running = false
                when (r) {
                    null -> {}
                    "cancelled" -> {
                        synchronized(jobs) { jobs.remove(next) }
                        progress.remove(next.key)
                        emit(next.key)
                    }
                    "retry" -> {
                        running = true
                        main.postDelayed({ running = false; kick(app) }, 15_000)
                    }
                    else -> {
                        synchronized(jobs) { jobs.remove(next) }
                        save(app)
                        progress.remove(next.key)
                        emit(next.key)
                        if (next.id.isNotEmpty()) Api.call(app, "POST", "/v1/file/abort", JSONObject().put("id", next.id)) { }
                        onFailed?.invoke(next, r)
                    }
                }
                if (r != "retry") kick(app)
            }
        }
    }

    private fun set(k: String, f: Float, label: String) {
        if (k in dead) return
        progress[k] = Pair(f, label)
        emit(k)
    }

    /** A piece of the picked file: read at its place (or, for files that can't jump, read up to it). */
    private fun readPart(app: Context, uri: Uri, off: Long, len: Int): ByteArray? {
        val buf = ByteArray(len)
        try {
            app.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val ch = fis.channel
                    ch.position(off)
                    val bb = java.nio.ByteBuffer.wrap(buf)
                    while (bb.hasRemaining()) if (ch.read(bb) < 0) break
                    if (!bb.hasRemaining()) return buf
                }
            }
        } catch (e: Throwable) {
            Watch.caught(e, "v34_Files.kt:readPart")
        }
        try {
            app.contentResolver.openInputStream(uri)?.use { ins ->
                var skip = off
                while (skip > 0) {
                    val s = ins.skip(skip)
                    if (s > 0) skip -= s else if (ins.read() < 0) return null else skip--
                }
                var got = 0
                while (got < len) {
                    val n = ins.read(buf, got, len - got)
                    if (n < 0) break
                    got += n
                }
                if (got == len) return buf
            }
        } catch (e: Throwable) {
            Watch.caught(e, "v34_Files.kt:readPart2")
        }
        return null
    }

    private fun mb(b: Long): String = FileStore.sizeText(b)

    private fun work(app: Context, j: FileJob): String? {
        val uri = Uri.parse(j.uri)
        if (j.stage == 0) {
            set(j.key, 0f, Tx6.fileWaiting)
            val r = Api.callSync(app, "/v1/file/start", JSONObject().put("size", j.size).put("name", j.name))
            if (r.second == "file_busy" || r.second == "network") return "retry"
            val d = r.first ?: return r.second ?: "network"
            j.id = d.optString("id")
            j.parts = JSONArray()
            j.stage = 1
            save(app)
        }
        if (j.key in dead) return "cancelled"
        if (j.stage == 1) {
            val count = ((j.size + FileSafety.PART - 1) / FileSafety.PART).toInt()
            val done = HashSet<Int>()
            for (i in 0 until j.parts.length()) done.add(j.parts.getJSONObject(i).optInt("n"))
            for (n in 1..count) {
                if (j.key in dead) return "cancelled"
                if (n in done) continue
                val off = (n - 1) * FileSafety.PART
                val len = min(FileSafety.PART, j.size - off).toInt()
                val bytes = readPart(app, uri, off, len) ?: return "file_gone"
                var etag: String? = null
                var tries = 0
                while (etag == null && tries < 6) {
                    if (j.key in dead) return "cancelled"
                    etag = Api.uploadPart(app, j.id, n, bytes, "/v1/file/part") { sent ->
                        set(j.key, (off + sent).toFloat() / j.size, mb(off + sent) + " / " + mb(j.size))
                    }
                    if (etag == null) {
                        tries++
                        Thread.sleep(min(30_000L, 2000L * tries * tries))
                    }
                }
                if (etag == null) return "retry"
                j.parts.put(JSONObject().put("n", n).put("etag", etag))
                save(app)
            }
            val r = Api.callSync(app, "/v1/file/finish", JSONObject().put("id", j.id).put("parts", j.parts))
            if (r.first == null && r.second == "network") return "retry"
            if (r.first == null && r.second != "already_done") return r.second ?: "network"
            j.stage = 2
            save(app)
        }
        if (j.key in dead) return "cancelled"
        if (j.stage == 2 && j.sched > 0L) {
            val lock = Object()
            var res: Pair<Boolean, String?>? = null
            main.post {
                Sched.post(app, j.channel, j.caption, JSONObject().put("id", j.id), j.sched) { ok, err ->
                    synchronized(lock) { res = Pair(ok, err); lock.notifyAll() }
                }
            }
            synchronized(lock) { while (res == null) lock.wait(500) }
            if (res!!.first != true) return if (res!!.second == "network") "retry" else res!!.second
            synchronized(jobs) { jobs.remove(j) }
            save(app)
            progress.remove(j.key)
            emit(j.key)
            return null
        }
        if (j.stage == 2) {
            val ch = Demo.find(j.channel) ?: return "not_found"
            val lock = Object()
            var res: Pair<Post?, String?>? = null
            main.post {
                Cloud.postUploaded(app, ch, j.id, j.caption) { p, err ->
                    synchronized(lock) {
                        res = Pair(p, err)
                        lock.notifyAll()
                    }
                }
            }
            synchronized(lock) { while (res == null) lock.wait(500) }
            val p = res!!.first ?: return if (res!!.second == "network") "retry" else res!!.second
            // The sender keeps their own copy of smaller files (opens at once, no download).
            if (j.size <= FileSafety.KEEP) {
                try {
                    val target = MediaFiles.target(app, j.id, "file", j.name)
                    app.contentResolver.openInputStream(uri)?.use { ins -> target.outputStream().use { ins.copyTo(it) } }
                    if (target.length() != j.size) target.delete()
                } catch (e: Throwable) {
                    Watch.caught(e, "v34_Files.kt:keep")
                }
            }
            synchronized(jobs) { jobs.remove(j) }
            save(app)
            progress.remove(j.key)
            emit(j.key)
            main.post { onPosted?.invoke(j, p) }
        }
        return null
    }
}

/** A file on its way up, in the channel: icon, name, how much is sent, and ✕ to stop. */
class FileUpCard(private val a: V3Activity, private val s: Mg, val job: FileJob) : LinearLayout(a) {
    private val meta: TextView
    private val bar = View(a)
    private val track = FrameLayout(a)
    private val listener: (String) -> Unit = { k -> if (k == job.key) sync() }

    init {
        orientation = VERTICAL
        background = rounded(s.surfaceContainerHigh, a.dpf(18f))
        setPadding(a.dp(12), a.dp(10), a.dp(8), a.dp(12))
        val top = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(FileIcon(a, job.name, 44))
        val texts = a.column()
        texts.addView(a.text(job.name, Ty.titleSmall, s.onSurface, 2).apply {
            ellipsize = TextUtils.TruncateAt.MIDDLE
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        })
        meta = a.text(Tx6.fileWaiting, Ty.bodySmall, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
        texts.addView(meta)
        top.addView(texts, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        top.addView(a.iconButton(R.drawable.ic_close, s.onSurfaceVariant, Txt.cancel) {
            MgDialog.show(a, s, Tx6.fileCancelTitle, Tx6.fileCancelBody, Txt.delete, Txt.cancel) { FileQueue.cancel(a, job.key) }
        })
        addView(top, lp(MATCH, WRAP))
        track.background = rounded(alpha(s.primary, 0.16f), a.dpf(2f))
        bar.background = rounded(s.primary, a.dpf(2f))
        track.addView(bar, FrameLayout.LayoutParams(0, MATCH, if (a.rtl3) Gravity.END else Gravity.START))
        addView(track, lp(MATCH, a.dp(4)).apply { topMargin = a.dp(10); marginStart = a.dp(56); marginEnd = a.dp(8) })
        sync()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        FileQueue.listen(listener)
        sync()
    }

    private fun sync() {
        val st = FileQueue.state(job.key)
        meta.text = st?.second ?: (Tx6.fileWaiting + " · " + FileStore.sizeText(job.size))
        val f = (st?.first ?: 0f).coerceIn(0f, 1f)
        track.post {
            val w = (track.width * f).toInt()
            val p = bar.layoutParams
            if (p.width != w) {
                p.width = w
                bar.layoutParams = p
            }
        }
    }
}
