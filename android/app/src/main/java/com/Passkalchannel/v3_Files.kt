// Files for channels: the files sheet (recent files of the phone + "Browse" for any file, numbered
// selection, caption up to 600 letters, send), files kept inside the app, a private provider so
// other apps can open them, file cards, video thumbnails and a simple in-app video player.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.webkit.MimeTypeMap
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.MediaController
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import org.json.JSONObject

/** A file or video attached to one of your posts. */
class Attachment(
    val kind: String,
    val path: String,
    val name: String,
    val size: Long,
    val mime: String,
    val w: Int = 0,
    val h: Int = 0,
    val durationMs: Long = 0L,
) {
    val isVideo: Boolean get() = kind == "video"

    fun toJson(): String = JSONObject().apply {
        put("kind", kind)
        put("path", path)
        put("name", name)
        put("size", size)
        put("mime", mime)
        put("w", w)
        put("h", h)
        put("dur", durationMs)
    }.toString()

    companion object {
        fun parse(s: String?): Attachment? = try {
            if (s == null) {
                null
            } else {
                val o = JSONObject(s)
                Attachment(
                    o.optString("kind", "file"), o.optString("path"), o.optString("name"), o.optLong("size"),
                    o.optString("mime", "application/octet-stream"), o.optInt("w"), o.optInt("h"), o.optLong("dur"),
                )
            }
        } catch (e: Throwable) { Watch.caught(e, "v3_Files.kt:97");
            null
        }
    }
}

/** Which post has which file (your channels only), per account. */
object AttachStore {
    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v3_attach_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)
    private fun key(ch: Channel, post: Post) = "a_${ch.id}_${post.id}"

    fun get(ctx: Context, ch: Channel, post: Post): Attachment? =
        if (!ch.owned) null else Attachment.parse(p(ctx).getString(key(ch, post), null))?.takeIf { File(it.path).exists() }

    fun put(ctx: Context, ch: Channel, post: Post, a: Attachment) {
        p(ctx).edit().putString(key(ch, post), a.toJson()).apply()
    }

    /** Removes the link and the file itself. */
    fun remove(ctx: Context, ch: Channel, post: Post) {
        val a = Attachment.parse(p(ctx).getString(key(ch, post), null))
        if (a != null) {
            try {
                File(a.path).delete()
            } catch (e: Throwable) { Watch.caught(e, "v3_Files.kt:121");
            }
        }
        p(ctx).edit().remove(key(ch, post)).apply()
    }
}

/** One file you can pick (from the phone or from "Browse"). */
class FileItem(val uri: Uri, val name: String, val size: Long, val mime: String, val date: Long)

object FileStore {
    /** 20 MB per file (the server checks again). */
    const val MAX_BYTES = Rules6.FILE_MAX_BYTES

    private val videoExt = setOf("mp4", "m4v", "mkv", "webm", "3gp", "3g2", "mov", "avi", "wmv", "flv", "mpeg", "mpg", "mts", "m2ts", "vob", "ogv")

    /** Videos can't be sent for now: by type or by file name. */
    fun isVideo(item: FileItem): Boolean =
        item.mime.lowercase(Locale.US).startsWith("video/") || ext(item.name).lowercase(Locale.US) in videoExt

    fun dir(ctx: Context): File = File(ctx.filesDir, "files").apply { mkdirs() }

    fun authority(ctx: Context): String = ctx.packageName + ".passkal.files"

    /** Name, size and type of a picked Uri. */
    fun describe(ctx: Context, uri: Uri): FileItem {
        var name = uri.lastPathSegment ?: "file"
        var size = -1L
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        } catch (e: Throwable) { Watch.caught(e, "v3_Files.kt:158");
        }
        val mime = ctx.contentResolver.getType(uri) ?: mimeOf(name)
        return FileItem(uri, name, size, mime, System.currentTimeMillis())
    }

    fun mimeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    /** Letters (any language), digits, dot, dash and underscore only, at most 80. */
    fun safeName(n: String): String {
        val sb = StringBuilder()
        for (c in n) {
            sb.append(if (Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '_') c else '_')
        }
        var out = sb.toString().trim('_', '.')
        // Long names keep their extension (what the file is matters more than the end of its name).
        if (out.length > 80) {
            val ext = out.substringAfterLast('.', "").take(10)
            out = if (ext.isNotEmpty() && ext.length < out.length) out.take(79 - ext.length) + "." + ext else out.take(80)
        }
        return out.ifEmpty { "file" }
    }

    /** Copies the file into the app (max 100 MB). Run off the UI thread. */
    /**
     * Copies a picked file into the app (max [MAX_BYTES], never a video). The copy is named after the
     * SHA-256 of its bytes, so the stored name says nothing about the file; the real name is kept
     * only in the post's details.
     */
    fun copyIn(ctx: Context, item: FileItem): Attachment? {
        if (item.size > MAX_BYTES || isVideo(item)) return null
        return try {
            val tmp = File(dir(ctx), "in_" + UUID.randomUUID().toString())
            var total = 0L
            val md = MessageDigest.getInstance("SHA-256")
            val input = ctx.contentResolver.openInputStream(item.uri) ?: return null
            try {
                input.use { inp ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_BYTES) throw IllegalStateException("too big")
                            md.update(buf, 0, n)
                            out.write(buf, 0, n)
                        }
                    }
                }
            } catch (e: Throwable) { Watch.caught(e, "v3_Files.kt:206");
                tmp.delete()
                throw e
            }
            val hex = md.digest().joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
            val e = ext(item.name).lowercase(Locale.US).filter { it in 'a'..'z' || it in '0'..'9' }.take(8)
            val target = File(dir(ctx), if (e.isEmpty()) hex else "$hex.$e")
            if (target.exists()) tmp.delete() else if (!tmp.renameTo(target)) {
                tmp.delete()
                return null
            }
            val video = false
            val w = 0
            val h = 0
            val dur = 0L
            Attachment(if (video) "video" else "file", target.absolutePath, item.name, total, item.mime, w, h, dur)
        } catch (e: Throwable) { Watch.caught(e, "v3_Files.kt:222");
            null
        }
    }

    fun sizeText(bytes: Long): String = when {
        bytes < 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024L * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
    }

    fun ext(name: String): String {
        val e = name.substringAfterLast('.', "").uppercase(Locale.US)
        return if (e.isEmpty() || e.length > 4) "FILE" else e
    }

    /** One colour per kind of file. */
    fun colorFor(ext: String): Int = when (ext) {
        "PDF" -> 0xFFE5484D.toInt()
        "DOC", "DOCX", "RTF", "ODT" -> 0xFF3E7BFA.toInt()
        "XLS", "XLSX", "CSV", "ODS" -> 0xFF2EAD5B.toInt()
        "PPT", "PPTX", "KEY" -> 0xFFF08C2E.toInt()
        "ZIP", "RAR", "7Z", "TAR", "GZ" -> 0xFFB7791F.toInt()
        "APK" -> 0xFF3DDC84.toInt()
        "MP3", "WAV", "OGG", "M4A", "AAC", "FLAC" -> 0xFF8E5CF7.toInt()
        "MP4", "MKV", "MOV", "WEBM", "3GP", "AVI" -> 0xFFD6409F.toInt()
        "TXT", "MD", "JSON", "XML", "KT", "JAVA", "PY", "JS", "HTML", "CSS" -> 0xFF6B7280.toInt()
        else -> 0xFF5B6CF0.toInt()
    }

    /** Files you sent: content://…/<name>; downloaded ones: content://…/c/<id>/<name> (read only). */
    fun uriFor(ctx: Context, a: Attachment): Uri {
        val f = File(a.path)
        val cloud = File(ctx.filesDir, "cloud")
        return if (f.parentFile?.parentFile?.absolutePath == cloud.absolutePath) {
            Uri.parse("content://" + authority(ctx) + "/c/" + Uri.encode(f.parentFile!!.name) + "/" + Uri.encode(f.name))
        } else {
            Uri.parse("content://" + authority(ctx) + "/" + Uri.encode(f.name))
        }
    }

    /** Videos play in the app; other files are checked and open in an app of your choice (warnings first). */
    fun open(act: V3Activity, a: Attachment) {
        if (a.isVideo) {
            VideoPlayer3(act, a).show()
            return
        }
        FileSafety.open(act, a)
    }
}

/**
 * Lets other apps open a file you sent (read only, files of the app only, no way out of the folder).
 * Declared in the manifest with the authority "<package>.passkal.files".
 */
class FilesProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun fileFor(uri: Uri): File? {
        val ctx = context ?: return null
        val seg = uri.pathSegments
        val name = uri.lastPathSegment ?: return null
        // Downloaded files: c/<id>/<name> inside the app's "cloud" folder only.
        val dir = if (seg.size == 3 && seg[0] == "c" && Regex("^m[A-Za-z0-9]{31}$").matches(seg[1])) File(File(ctx.filesDir, "cloud"), seg[1]) else if (seg.size == 1) File(ctx.filesDir, "files") else return null
        val f = File(dir, name)
        return try {
            if (f.canonicalPath.startsWith(dir.canonicalPath + File.separator) && f.isFile) f else null
        } catch (e: Throwable) { Watch.caught(e, "v3_Files.kt:289");
            null
        }
    }

    private fun shownName(f: File): String = if (f.parentFile?.parentFile?.name == "cloud") f.name else f.name.substringAfter('_', f.name)

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? {
        val f = fileFor(uri) ?: return null
        val c = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
        c.addRow(arrayOf<Any>(shownName(f), f.length()))
        return c
    }

    override fun getType(uri: Uri): String? = fileFor(uri)?.let { FileSafety.mimeFor(shownName(it)) }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") throw SecurityException("read only")
        val f = fileFor(uri) ?: throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
}

/** Rounded square with the file's extension (PDF, ZIP …) in its colour. */
class FileIcon(ctx: Context, name: String, sizeDp: Int) : View(ctx) {
    private val ext = FileStore.ext(name)
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FileStore.colorFor(ext) }
    private val fold = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Ty.face(700)
        textSize = ctx.dpf(sizeDp * (if (ext.length > 3) 0.22f else 0.26f))
    }

    init {
        layoutParams = LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = w * 0.26f
        canvas.drawRoundRect(RectF(0f, 0f, w, h), r, r, bg)
        val f = w * 0.3f
        val p = Path()
        p.moveTo(w - f, 0f)
        p.lineTo(w, f)
        p.lineTo(w - f, f)
        p.close()
        canvas.drawPath(p, fold)
        canvas.drawText(ext, w / 2f, h / 2f - (tp.descent() + tp.ascent()) / 2f, tp)
    }
}

/** Video thumbnails (one frame), cached. */
object VideoThumbs {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 24 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun cached(path: String): Bitmap? = cache.get(path)

    /** Call off the UI thread. */
    fun load(path: String, reqPx: Int): Bitmap? {
        cache.get(path)?.let { return it }
        return try {
            val r = MediaMetadataRetriever()
            r.setDataSource(path)
            val frame = r.getFrameAtTime(0)
            r.release()
            if (frame == null) {
                null
            } else {
                val k = min(1f, reqPx.toFloat() / max(frame.width, frame.height))
                val b = if (k < 1f) Bitmap.createScaledBitmap(frame, (frame.width * k).toInt().coerceAtLeast(1), (frame.height * k).toInt().coerceAtLeast(1), true) else frame
                cache.put(path, b)
                b
            }
        } catch (e: Throwable) { Watch.caught(e, "v3_Files.kt:374");
            null
        }
    }

    fun clear() {
        cache.evictAll()
    }

    fun duration(ms: Long): String {
        val t = ms / 1000
        return if (t >= 3600) String.format(Locale.US, "%d:%02d:%02d", t / 3600, (t / 60) % 60, t % 60)
        else String.format(Locale.US, "%d:%02d", t / 60, t % 60)
    }
}

/** Simple full-screen video player (play / pause, seek bar, back). */
class VideoPlayer3(private val act: V3Activity, private val a: Attachment) {
    private val dialog = Dialog(act, android.R.style.Theme_Black_NoTitleBar)
    private val root = FrameLayout(act)

    init {
        root.setBackgroundColor(Color.BLACK)
        val video = VideoView(act)
        root.addView(video, flp(MATCH, WRAP, Gravity.CENTER))
        val top = act.row().apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x8C000000.toInt(), 0))
            setPadding(act.dp(4), act.dp(4), act.dp(12), act.dp(16))
        }
        top.addView(act.iconButton(R.drawable.ic_arrow_back, Color.WHITE, Txt.back) { close() })
        top.addView(act.text(a.name, Ty.titleMedium, Color.WHITE, 1), lp(0, WRAP, 1f).apply { marginStart = act.dp(8) })
        root.addView(top, flp(MATCH, WRAP, Gravity.TOP))
        val mc = MediaController(act)
        mc.setAnchorView(video)
        video.setMediaController(mc)
        video.setVideoPath(a.path)
        video.setOnPreparedListener { video.start() }
        video.setOnErrorListener { _, _, _ ->
            Toast.makeText(act, Tx3.noAppForFile, Toast.LENGTH_SHORT).show()
            close()
            true
        }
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

    fun show() {
        dialog.show()
        Overlays.track(dialog)
        Secure6.inherit(act, dialog.window)
        dialog.window?.let { w ->
            w.setLayout(MATCH, MATCH)
            w.setBackgroundDrawable(ColorDrawable(Color.BLACK))
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            w.statusBarColor = Color.BLACK
            w.navigationBarColor = Color.BLACK
        }
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(200).start()
    }

    private fun close() {
        root.animate().alpha(0f).setDuration(150).withEndAction {
            try {
                dialog.dismiss()
            } catch (e: Throwable) { Watch.caught(e, "v3_Files.kt:445");
            }
        }.start()
    }
}

/** Round check for list rows: outlined when free, primary with the order number when picked. */
class ListCheck(ctx: Context, private val s: Mg) : View(ctx) {
    private var number = 0
    private var progress = 0f
    private var anim: ValueAnimator? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Ty.face(600)
        color = s.onPrimary
    }

    fun set(n: Int, animate: Boolean) {
        val was = number > 0
        number = n
        val target = if (n > 0) 1f else 0f
        anim?.cancel()
        if (!animate || (was && n > 0)) {
            progress = target
            invalidate()
            return
        }
        anim = ValueAnimator.ofFloat(progress, target).apply {
            duration = if (n > 0) 240 else 150
            interpolator = if (n > 0) OvershootInterpolator(2f) else LinearInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - context.dpf(1f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = context.dpf(2f)
        p.color = s.outline
        canvas.drawCircle(cx, cy, r - context.dpf(1f), p)
        if (progress > 0f) {
            p.style = Paint.Style.FILL
            p.color = s.primary
            canvas.drawCircle(cx, cy, r * min(progress, 1.1f), p)
            tp.textSize = r * 1.05f
            tp.alpha = (255 * progress.coerceIn(0f, 1f)).toInt()
            canvas.drawText(number.toString(), cx, cy - (tp.descent() + tp.ascent()) / 2f, tp)
        }
    }
}

/**
 * Files sheet (same style as the photo sheet): recent files of the phone, "Browse" for any file,
 * numbered selection, caption (600 max) and send. Picked files stay listed at the top.
 */
class FileSheet(act: BaseActivity, private val onSend: (List<FileItem>, String) -> Unit) : MgSheet(act, 0.72f) {
    private val items = ArrayList<FileItem>()
    private val selected = ArrayList<FileItem>()
    private val list = ListView(act)
    private val title = act.text(Tx3.files, Ty.titleLarge, s.onSurface, 1)
    private val body = FrameLayout(act)
    private val placeholder = act.column()
    private val loader = LoadingIndicator(act, s.primary)
    private val sendBar = act.row()
    private val caption = EditText(act)
    private val countBadge = act.text("", Ty.labelSmall, s.onPrimary, 1)
    private var sendShown = false
    private val maxPick = 10
    private val found = ArrayList<FileItem>()
    private var cat = 0
    private val chips = act.row()

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View = rowFor(items[position])
    }

    init {
        val col = act.column()
        val header = act.row().apply { setPadding(act.dp(24), 0, act.dp(12), act.dp(8)) }
        header.addView(title, lp(0, WRAP, 1f))
        header.addView(act.tonalButton(Tx3.browse, R.drawable.ic_folder, s, 36) { browse() })
        col.addView(header, lp(MATCH, WRAP))
        // Kinds of files: all, documents, archives, apps, sound (the list and "Browse" follow the choice).
        chips.setPadding(act.dp(20), 0, act.dp(20), 0)
        listOf(Tx6.fileAll, Tx6.fileDocs, Tx6.fileArchives, Tx6.fileApps, Tx6.fileAudio).forEachIndexed { i, label ->
            chips.addView(act.text(label, Ty.labelLarge, s.onSurfaceVariant, 1).apply {
                gravity = Gravity.CENTER
                setPadding(act.dp(14), 0, act.dp(14), 0)
                isClickable = true
                setOnClickListener { pickCat(i) }
            }, lp(WRAP, act.dp(34)).apply { marginEnd = act.dp(8) })
        }
        col.addView(android.widget.HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }, lp(MATCH, WRAP))
        col.addView(act.text(Tx6.fileLimitNote, Ty.bodySmall, s.onSurfaceVariant, 2).apply {
            setPadding(act.dp(24), act.dp(8), act.dp(24), 0)
        }, lp(MATCH, WRAP))
        paintChips()
        col.addView(act.text(Tx3.recentFiles, Ty.labelLarge, s.primary, 1).apply {
            setPadding(act.dp(24), act.dp(4), act.dp(24), act.dp(4))
        }, lp(MATCH, WRAP))

        list.divider = null
        list.selector = ColorDrawable(Color.TRANSPARENT)
        list.isVerticalScrollBarEnabled = false
        list.clipToPadding = false
        list.setPadding(0, 0, 0, act.dp(96))
        list.adapter = adapter
        body.addView(list, flp(MATCH, MATCH))
        placeholder.gravity = Gravity.CENTER_HORIZONTAL
        placeholder.setPadding(act.dp(32), act.dp(32), act.dp(32), act.dp(24))
        placeholder.visibility = View.GONE
        body.addView(placeholder, flp(MATCH, WRAP, Gravity.CENTER))
        body.addView(loader, flp(act.dp(40), act.dp(40), Gravity.CENTER))
        col.addView(body, lp(MATCH, 0, 1f))
        content.addView(col, flp(MATCH, MATCH))
        buildSendBar()
        content.addView(sendBar, flp(MATCH, WRAP, Gravity.BOTTOM))

        if (hasAccess()) loadRecent() else if (Build.VERSION.SDK_INT >= 33) showEmpty() else showAsk()
    }

    override fun show() {
        super.show()
        sendBar.post { sendBar.translationY = sendBar.height.toFloat() + act.dp(16) }
    }

    private fun paintChips() {
        for (i in 0 until chips.childCount) {
            val c = chips.getChildAt(i) as TextView
            val on = i == cat
            c.background = if (on) rounded(s.secondaryContainer, act.dpf(10f)) else stroke(act.dpf(10f), act.dp(1), s.outlineVariant)
            c.setTextColor(if (on) s.onSecondaryContainer else s.onSurfaceVariant)
        }
    }

    private val catExt = listOf(
        emptySet(),
        setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "odt", "ods", "odp", "rtf", "epub", "json", "xml"),
        setOf("zip", "rar", "7z", "gz", "tgz", "tar"),
        FileSafety.APK,
        setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav"),
    )

    private fun inCat(f: FileItem): Boolean = cat == 0 || FileSafety.ext(f.name) in catExt[cat]

    private fun pickCat(i: Int) {
        if (i == cat) return
        cat = i
        paintChips()
        applyCat()
    }

    /** The list for the chosen kind (picked files always stay on top). */
    private fun applyCat() {
        val picked = items.filter { selected.contains(it) }
        items.clear()
        items.addAll(picked)
        items.addAll(found.filter { f -> inCat(f) && picked.none { it.uri == f.uri } })
        adapter.notifyDataSetChanged()
        if (items.isEmpty()) showEmpty() else fadeInList()
    }

    // Android 13+ lists no documents of other apps here (and videos aren't allowed), so the
    // sheet goes straight to "Browse", the system picker, which needs no permission at all.
    private fun hasAccess(): Boolean = Build.VERSION.SDK_INT < 33 && act.hasPhotoPermission()

    private fun ask(done: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT >= 33) done(false) else act.withPhotoPermission(done)
    }

    /** Red message inside the sheet (the screen behind it can't be seen). */
    private fun refuse(message: String) = SwipeSnack.show(content, s, message, error = true)

    private fun buildSendBar() {
        sendBar.setPadding(act.dp(12), act.dp(10), act.dp(12), act.dp(12))
        sendBar.background = rounded(s.surfaceContainerLow, 0f)
        sendBar.elevation = act.dpf(3f)
        caption.hint = Txt.addCaption
        caption.style(Ty.bodyLarge, s.onSurface)
        caption.setHintTextColor(s.onSurfaceVariant)
        caption.background = rounded(s.surfaceContainerHigh, act.dpf(24f))
        caption.setPadding(act.dp(20), act.dp(12), act.dp(20), act.dp(12))
        caption.minHeight = act.dp(48)
        caption.maxLines = 4
        caption.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        caption.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        caption.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        caption.filters = Limits.captionFilters()
        sendBar.addView(caption, lp(0, WRAP, 1f))
        val fab = FrameLayout(act)
        val circleBtn = FrameLayout(act).apply {
            background = rippleRound(s.onPrimary, act.dpf(28f), s.primary)
            isClickable = true
            contentDescription = Txt.send
            setOnClickListener { send() }
            val v3 = act as? V3ChannelActivity
            if (v3 != null) setOnLongClickListener {
                if (selected.isNotEmpty() && v3.canSchedule()) Sched.pickTime(v3, s) { at -> Sched.nextAt = at; send() }
                true
            }
            addView(act.icon(R.drawable.ic_send, s.onPrimary, 24), flp(act.dp(24), act.dp(24), Gravity.CENTER))
        }
        fab.addView(circleBtn, flp(act.dp(56), act.dp(56), Gravity.CENTER))
        countBadge.gravity = Gravity.CENTER
        countBadge.minWidth = act.dp(22)
        countBadge.setPadding(act.dp(6), 0, act.dp(6), 0)
        countBadge.background = stroke(act.dpf(11f), act.dp(2), s.surfaceContainerLow, s.primary)
        fab.addView(countBadge, flp(WRAP, act.dp(22), Gravity.TOP or Gravity.END))
        sendBar.addView(fab, lp(act.dp(62), act.dp(62)).apply { marginStart = act.dp(8) })
        sendBar.visibility = View.INVISIBLE
    }

    /* ---------- data ---------- */

    private fun loadRecent() {
        placeholder.visibility = View.GONE
        loader.visibility = View.VISIBLE
        Thread {
            val list = ArrayList<FileItem>()
            try {
                val base = MediaStore.Files.getContentUri("external")
                val cols = arrayOf(
                    MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
                    MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.MIME_TYPE,
                    MediaStore.Files.FileColumns.DATE_MODIFIED,
                )
                val where = MediaStore.Files.FileColumns.MEDIA_TYPE + " != " + MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE +
                    " AND " + MediaStore.Files.FileColumns.MEDIA_TYPE + " != " + MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO +
                    " AND " + MediaStore.Files.FileColumns.SIZE + " > 0 AND " + MediaStore.Files.FileColumns.SIZE + " <= " + FileSafety.MAX
                act.contentResolver.query(base, cols, where, null, MediaStore.Files.FileColumns.DATE_MODIFIED + " DESC")?.use { c ->
                    val iId = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                    val iName = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                    val iSize = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                    val iMime = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                    val iDate = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                    while (c.moveToNext() && list.size < 300) {
                        val name = c.getString(iName) ?: continue
                        if (name.startsWith(".")) continue
                        val id = c.getLong(iId)
                        val fi = FileItem(
                            ContentUris.withAppendedId(base, id), name, c.getLong(iSize),
                            c.getString(iMime) ?: FileStore.mimeOf(name), c.getLong(iDate) * 1000L,
                        )
                        if (fi.size <= FileSafety.limit(fi.name)) list.add(fi)
                    }
                }
            } catch (e: Throwable) { Watch.caught(e, "v3_Files.kt:643");
            }
            act.runOnUiThread {
                loader.visibility = View.GONE
                found.clear()
                found.addAll(list)
                applyCat()
            }
        }.start()
    }

    private fun fadeInList() {
        placeholder.visibility = View.GONE
        list.alpha = 0f
        list.translationY = act.dpf(16f)
        list.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
    }

    private fun placeholderBase(text: String, body: String?) {
        loader.visibility = View.GONE
        placeholder.removeAllViews()
        val badge = FrameLayout(act).apply { background = oval(s.secondaryContainer) }
        badge.addView(act.icon(R.drawable.ic_folder, s.onSecondaryContainer, 32), flp(act.dp(32), act.dp(32), Gravity.CENTER))
        placeholder.addView(badge, lp(act.dp(72), act.dp(72)))
        placeholder.addView(act.text(text, Ty.titleMedium, s.onSurface).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = act.dp(16) })
        if (body != null) {
            placeholder.addView(act.text(body, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply {
                topMargin = act.dp(8)
            })
        }
        placeholder.visibility = View.VISIBLE
        placeholder.alpha = 0f
        placeholder.animate().alpha(1f).setDuration(200).start()
    }

    private fun showAsk() {
        placeholderBase(Tx3.files, Tx3.allowFilesBody)
        placeholder.addView(act.filledButton(Txt.allow, s, 40) { ask { ok -> if (ok) loadRecent() else showEmpty() } }, lp(WRAP, WRAP).apply {
            topMargin = act.dp(20)
        })
        placeholder.addView(act.textButton(Tx3.browse, s) { browse() }, lp(WRAP, WRAP).apply { topMargin = act.dp(8) })
    }

    private fun showEmpty() {
        placeholderBase(Tx3.noFiles, null)
        placeholder.addView(act.tonalButton(Tx3.browse, R.drawable.ic_folder, s, 40) { browse() }, lp(WRAP, WRAP).apply {
            topMargin = act.dp(20)
        })
    }

    /* ---------- rows ---------- */

    private fun rowFor(item: FileItem): View {
        val r = act.row().apply {
            setPadding(act.dp(16), act.dp(8), act.dp(16), act.dp(8))
            minimumHeight = act.dp(64)
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { toggle(item) }
        }
        r.addView(FileIcon(act, item.name, 44))
        val texts = act.column()
        texts.addView(act.text(item.name, Ty.bodyLarge, s.onSurface, 1).apply {
            ellipsize = TextUtils.TruncateAt.MIDDLE
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        })
        val meta = FileStore.sizeText(item.size) + " · " + Time3.chat(act, item.date / 1000L)
        texts.addView(act.text(meta, Ty.bodySmall, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LOCALE })
        r.addView(texts, lp(0, WRAP, 1f).apply { marginStart = act.dp(14); marginEnd = act.dp(12) })
        val check = ListCheck(act, s)
        check.set(selected.indexOf(item) + 1, false)
        r.addView(check, lp(act.dp(24), act.dp(24)))
        r.tag = check
        return r
    }

    private fun toggle(item: FileItem) {
        if (selected.contains(item)) {
            selected.remove(item)
        } else {
            if (selected.size >= maxPick) return
            if (item.size > FileSafety.limit(item.name)) {
                refuse(if (FileSafety.isApk(item.name)) Tx6.apkTooBig else Tx6.fileTooBig3)
                return
            }
            selected.add(item)
        }
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            val pos = list.firstVisiblePosition + i
            if (pos < 0 || pos >= items.size) continue
            (row.tag as? ListCheck)?.set(selected.indexOf(items[pos]) + 1, true)
        }
        refreshHeader()
    }

    private fun refreshHeader() {
        val n = selected.size
        val t = if (n == 0) Tx3.files else String.format(Locale.US, Txt.selectedPhotos, n)
        if (title.text.toString() != t) {
            title.animate().alpha(0f).setDuration(90).withEndAction {
                title.text = t
                title.animate().alpha(1f).setDuration(140).start()
            }.start()
        }
        countBadge.text = n.toString()
        val on = n > 0
        if (on == sendShown) return
        sendShown = on
        sendBar.visibility = View.VISIBLE
        val hidden = sendBar.height.toFloat() + act.dp(16)
        sendBar.animate().translationY(if (on) 0f else hidden).setDuration(if (on) 280 else 200)
            .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        if (!on) act.hideKeyboard()
    }

    /* ---------- actions ---------- */

    /** System file picker: any file the phone can reach (also on Android 13+), no permission needed. */
    private fun browse() {
        val types = when (cat) {
            1 -> arrayOf("application/pdf", "application/msword", "application/vnd.*", "text/*", "application/epub+zip", "application/json", "application/rtf")
            2 -> arrayOf("application/zip", "application/x-zip-compressed", "application/vnd.rar", "application/x-rar-compressed", "application/x-7z-compressed", "application/gzip", "application/x-tar")
            3 -> arrayOf("application/vnd.android.package-archive", "application/octet-stream")
            4 -> arrayOf("audio/*")
            else -> null
        }
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            if (types != null) putExtra(Intent.EXTRA_MIME_TYPES, types)
        }
        act.launch(i) { code, data ->
            if (code != Activity.RESULT_OK || data == null) return@launch
            val uris = ArrayList<Uri>()
            data.clipData?.let { clip -> for (k in 0 until clip.itemCount) clip.getItemAt(k).uri?.let { uris.add(it) } }
            if (uris.isEmpty()) data.data?.let { uris.add(it) }
            if (uris.isEmpty()) return@launch
            // Kept readable after a restart: a big file may take a while to go up.
            uris.forEach { u -> try { act.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Throwable) {} }
            val all = uris.map { FileStore.describe(act, it) }
            val picked = all.filter { it.size <= FileSafety.limit(it.name) }
            if (all.any { it.size > FileSafety.limit(it.name) }) refuse(if (all.any { FileSafety.isApk(it.name) && it.size > FileSafety.APK_MAX }) Tx6.apkTooBig else Tx6.fileTooBig3)
            if (picked.isEmpty()) return@launch
            picked.forEach { f ->
                if (items.none { it.uri == f.uri }) items.add(0, f)
                val same = items.first { it.uri == f.uri }
                if (!selected.contains(same) && selected.size < maxPick) selected.add(same)
            }
            loader.visibility = View.GONE
            adapter.notifyDataSetChanged()
            if (items.isNotEmpty()) placeholder.visibility = View.GONE
            list.setSelection(0)
            refreshHeader()
        }
    }

    private fun send() {
        if (selected.isEmpty()) return
        val picked = ArrayList(selected)
        val text = caption.text.toString().trim()
        close()
        onSend(picked, text)
    }
}
