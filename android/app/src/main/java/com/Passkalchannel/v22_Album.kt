// v22: albums. Several pictures (and up to 2 videos) in one post, laid out in one box like the big
// messengers: 2 side by side, 3 = one tall + two, 4 = 2x2, more = rows of 2 and 3.
package com.Passkalchannel

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import org.json.JSONArray
import java.io.File

object AlbumData {
    fun parse(a: JSONArray?): List<CloudMedia> {
        if (a == null) return emptyList()
        val out = ArrayList<CloudMedia>()
        for (i in 0 until minOf(a.length(), 10)) a.optJSONObject(i)?.let { CloudMedia.from(it) }?.let { out.add(it) }
        return if (out.size >= 2) out else emptyList()
    }

    fun paths(a: JSONArray?): List<String> {
        if (a == null) return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until minOf(a.length(), 10)) a.optString(i).takeIf { it.isNotEmpty() }?.let { out.add(it) }
        return if (out.size >= 2) out else emptyList()
    }

    fun count(p: Post): Int = maxOf(p.album.size, p.localAlbum.size)

    /** Rows of the grid: how many tiles in each row. */
    fun rows(n: Int): List<Int> = when (n) {
        2 -> listOf(2)
        3 -> listOf(1, 2)
        4 -> listOf(2, 2)
        5 -> listOf(2, 3)
        6 -> listOf(3, 3)
        7 -> listOf(2, 2, 3)
        8 -> listOf(2, 3, 3)
        9 -> listOf(3, 3, 3)
        else -> listOf(2, 2, 3, 3).let { r -> if (n >= 10) r else listOf(n) }
    }
}

/** The album's box. [onOpen] opens a picture full screen (its file on this phone). */
class AlbumGrid(
    private val act: V3Activity,
    private val post: Post,
    private val width: Int,
    private val radius: Float,
    private val onOpen: (PhotoSource, View) -> Unit,
    private val onVideo: (CloudMedia) -> Unit,
    private val onLong: () -> Unit,
) : FrameLayout(act) {
    val heightPx: Int
    private val gap = act.dp(2)

    init {
        val n = AlbumData.count(post).coerceAtMost(10)
        val rows = AlbumData.rows(n)
        // A 3-picture album: one tall picture on the start side, two stacked on the other.
        if (n == 3) {
            val h = (width * 0.75f).toInt()
            heightPx = h
            val big = (width - gap) * 0.6f
            tile(0, 0, 0, big.toInt(), h)
            val sx = big.toInt() + gap
            val sw = width - sx
            val sh = (h - gap) / 2
            tile(1, sx, 0, sw, sh)
            tile(2, sx, sh + gap, sw, h - sh - gap)
        } else {
            var y = 0
            var i = 0
            rows.forEachIndexed { ri, k ->
                val rowH = if (k == 1) (width * 0.6f).toInt() else if (k == 2) (width / 2f * 0.85f).toInt() else (width / 3f).toInt()
                var x = 0
                val each = (width - gap * (k - 1)) / k
                for (c in 0 until k) {
                    val w = if (c == k - 1) width - x else each
                    if (i < n) tile(i, x, y, w, rowH)
                    x += w + gap
                    i++
                }
                y += rowH + if (ri < rows.size - 1) gap else 0
            }
            heightPx = y
        }
    }

    private fun item(i: Int): CloudMedia? = post.album.getOrNull(i)

    private fun local(i: Int): String? {
        post.localAlbum.getOrNull(i)?.takeIf { File(it).exists() }?.let { return it }
        val m = item(i) ?: return null
        return if (m.isPhoto) MediaFiles.cached(act, m) else null
    }

    private fun tile(i: Int, x: Int, y: Int, w: Int, h: Int) {
        val frame = FrameLayout(act)
        val pic = RoundedImageView(act)
        pic.setCorners(radius, radius, radius, radius)
        frame.addView(pic, flp(MATCH, MATCH))
        val m = item(i)
        val path = local(i)
        val req = maxOf(w, h)
        m?.thumb?.takeIf { it.isNotEmpty() }?.let { t -> Thumbs6.decode(t)?.let { pic.setBitmap(it) } }
        frame.isLongClickable = true
        frame.setOnLongClickListener { onLong(); true }
        if (m == null && i in post.localVideos) {
            path?.let { p -> ImageJobs.into(pic, "$p@$req") { Images.load(p, req) } }
            val play = FrameLayout(act).apply { background = oval(0x73000000) }
            play.addView(act.icon(R.drawable.ic_play, Color.WHITE, 24), flp(act.dp(24), act.dp(24), Gravity.CENTER))
            frame.addView(play, flp(act.dp(44), act.dp(44), Gravity.CENTER))
        } else if (m != null && m.isVideo) {
            val play = FrameLayout(act).apply { background = oval(0x73000000) }
            play.addView(act.icon(R.drawable.ic_play, Color.WHITE, 24), flp(act.dp(24), act.dp(24), Gravity.CENTER))
            frame.addView(play, flp(act.dp(44), act.dp(44), Gravity.CENTER))
            frame.setOnClickListener { onVideo(m) }
        } else if (path != null) {
            ImageJobs.into(pic, "$path@$req") { Images.load(path, req) }
            frame.setOnClickListener { onOpen(PhotoSource.file(path), pic) }
        } else if (m != null) {
            val overlay = DownloadOverlay(act, FileStore.sizeText(m.size))
            frame.addView(overlay, flp(MATCH, MATCH))
            val target = MediaFiles.target(act, m.id, m.kind, m.name)
            val fetch = {
                if (!overlay.running) {
                    overlay.begin()
                    Transfer.download(act, m.id, target, m.size, { overlay.setProgress(it) }) { ok ->
                        if (!ok) overlay.fail() else {
                            val p = target.absolutePath
                            ImageJobs.into(pic, "$p@$req") { Images.load(p, req) }
                            overlay.animate().alpha(0f).setDuration(200).withEndAction { frame.removeView(overlay) }.start()
                            frame.setOnClickListener { onOpen(PhotoSource.file(p), pic) }
                        }
                    }
                }
            }
            frame.setOnClickListener { fetch() }
            post { fetch() }
        }
        addView(frame, LayoutParams(w, h).apply {
            leftMargin = x
            topMargin = y
        })
    }
}

/**
 * The "Passkal" folder in the phone's gallery (Pictures/Passkal, Movies/Passkal): pictures and videos
 * downloaded from public channels are copied there. Private channels are never copied (they stay inside
 * the app). Android 10+ only, no permission needed; each file once.
 */
object PasskalFolder {
    private fun p(ctx: android.content.Context) = ctx.getSharedPreferences("passkal_v22_gallery_" + Session.key(ctx).take(16), android.content.Context.MODE_PRIVATE)

    fun on(ctx: android.content.Context): Boolean = p(ctx).getBoolean("on", true)
    fun setOn(ctx: android.content.Context, v: Boolean) = p(ctx).edit().putBoolean("on", v).apply()

    fun maybe(ctx: android.content.Context, ch: Channel, id: String, file: File, video: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < 29 || !ch.isPublic || !on(ctx) || !file.exists()) return
        val app = ctx.applicationContext
        val pr = p(app)
        if (pr.getBoolean("s_$id", false)) return
        pr.edit().putBoolean("s_$id", true).apply()
        Thread {
            try {
                val cr = app.contentResolver
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "Passkal_" + id.takeLast(12).filter { it.isLetterOrDigit() } + if (video) ".mp4" else ".jpg")
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, if (video) "Movies/Passkal" else "Pictures/Passkal")
                    put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val coll = if (video) android.provider.MediaStore.Video.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else android.provider.MediaStore.Images.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val uri = cr.insert(coll, values) ?: return@Thread
                cr.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                cr.update(uri, android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Throwable) {
                pr.edit().remove("s_$id").apply()
                Watch.caught(e, "v22_Album.kt:gallery")
            }
        }.start()
    }

    /** v36: "save" chosen by hand (e.g. your own story's picture): copied to Pictures/Passkal now. */
    fun saveNow(ctx: android.content.Context, file: File, video: Boolean): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 29 || !file.exists()) return false
        val app = ctx.applicationContext
        Thread {
            try {
                val cr = app.contentResolver
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "Passkal_" + System.currentTimeMillis() + if (video) ".mp4" else ".jpg")
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, if (video) "Movies/Passkal" else "Pictures/Passkal")
                    put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val coll = if (video) android.provider.MediaStore.Video.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else android.provider.MediaStore.Images.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val uri = cr.insert(coll, values) ?: return@Thread
                cr.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                cr.update(uri, android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Throwable) {
                Watch.caught(e, "v22_Album.kt:saveNow")
            }
        }.start()
        return true
    }

    /** A clear first picture of a downloaded video (made once, kept next to it). */
    fun cover(video: File, side: Int): android.graphics.Bitmap? {
        val jpg = File(video.parentFile, video.name + ".cover.jpg")
        if (jpg.exists() && jpg.length() > 0) return android.graphics.BitmapFactory.decodeFile(jpg.absolutePath)
        val b = VideoInfo.frame(video.absolutePath, 0L, side) ?: return null
        try { jpg.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) } } catch (e: Throwable) {}
        return b
    }
}

/**
 * Albums with videos: the pictures are sent, each video goes through the video queue (made smaller,
 * sent in parts), and when every piece is on the server one post is made with all of them, in the
 * order they were chosen. Kept on disk, so it carries on after the app is closed.
 */
object AlbumQueue {
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var list: org.json.JSONArray? = null
    var onPosted: ((Long, Post) -> Unit)? = null
    private val busy = HashSet<String>()

    private fun prefs(ctx: android.content.Context) = ctx.getSharedPreferences("passkal_v22_albums_" + Session.key(ctx).take(16), android.content.Context.MODE_PRIVATE)

    private fun all(ctx: android.content.Context): org.json.JSONArray {
        list?.let { return it }
        val a = try { org.json.JSONArray(prefs(ctx).getString("list", "[]")) } catch (e: Throwable) { org.json.JSONArray() }
        list = a
        return a
    }

    private fun save(ctx: android.content.Context) {
        prefs(ctx).edit().putString("list", all(ctx).toString()).apply()
    }

    private fun find(ctx: android.content.Context, key: String): org.json.JSONObject? {
        val a = all(ctx)
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { if (it.optString("k") == key) return it }
        return null
    }

    private fun drop(ctx: android.content.Context, key: String) {
        val a = all(ctx)
        val out = org.json.JSONArray()
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { if (it.optString("k") != key) out.put(it) }
        list = out
        save(ctx)
    }

    fun pending(ctx: android.content.Context, channel: Long): Int {
        val a = all(ctx)
        var n = 0
        for (i in 0 until a.length()) if (a.optJSONObject(i)?.optLong("c") == channel) n++
        return n
    }

    /** [photos]: checked picture files; [videos]: file + its info + the edits. */
    fun start(a: V3Activity, ch: Channel, photos: List<String>, videos: List<Triple<String, VideoInfo, VideoEdits>>, caption: String) {
        val app = a.applicationContext
        val key = "al" + System.currentTimeMillis()
        val items = org.json.JSONArray()
        photos.forEach { items.put(org.json.JSONObject().put("t", "p").put("path", it)) }
        val jobs = videos.mapIndexed { i, (path, _, ed) -> VideoJob("v" + System.currentTimeMillis() + "_" + i, ch.id, path, "", ed, album = key) }
        jobs.forEachIndexed { i, j -> items.put(org.json.JSONObject().put("t", "v").put("job", j.key).put("src", videos[i].first)) }
        all(app).put(org.json.JSONObject().put("k", key).put("c", ch.id).put("cap", caption).put("items", items))
        save(app)
        jobs.forEach { VideoQueue.add(a, it) }
        photosUp(app, key)
        // v36: a still picture of each video, so the album shows as one box (photos + videos) while it goes up.
        Thread {
            var made = false
            for (i in 0 until items.length()) {
                val it = items.optJSONObject(i) ?: continue
                if (it.optString("t") != "v") continue
                val src = it.optString("src")
                val out = File(app.cacheDir, "album_poster_" + key + "_" + i + ".jpg")
                try {
                    VideoInfo.frame(src, 0, 720)?.let { b -> out.outputStream().use { o -> b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, o) } }
                    if (out.exists()) {
                        it.put("poster", out.absolutePath)
                        made = true
                    }
                } catch (e: Throwable) {
                    Watch.caught(e, "v22_Album.kt:poster")
                }
            }
            if (made) main.post {
                save(app)
                onPending?.invoke(ch.id)
            }
        }.start()
        onPending?.invoke(ch.id)
    }

    /** v36: the channel screen redraws its "album on its way" box. */
    var onPending: ((Long) -> Unit)? = null

    /** v36: albums of [channel] still going up: their pictures in order (a video's still picture) and which are videos. */
    fun pendingFor(ctx: android.content.Context, channel: Long): List<Pair<List<String>, Set<Int>>> {
        val out = ArrayList<Pair<List<String>, Set<Int>>>()
        val a = all(ctx.applicationContext)
        for (i in 0 until a.length()) {
            val al = a.optJSONObject(i) ?: continue
            if (al.optLong("c") != channel) continue
            val items = al.optJSONArray("items") ?: continue
            val paths = ArrayList<String>()
            val vids = HashSet<Int>()
            for (k in 0 until items.length()) {
                val it = items.optJSONObject(k) ?: continue
                if (it.optBoolean("gone")) continue
                if (it.optString("t") == "v") {
                    vids.add(paths.size)
                    paths.add(it.optString("poster"))
                } else paths.add(it.optString("path"))
            }
            if (paths.isNotEmpty()) out.add(Pair(paths, vids))
        }
        return out
    }

    /** After the app opens again: unfinished pictures are sent again; complete albums are posted. */
    fun resume(ctx: android.content.Context) {
        val app = ctx.applicationContext
        val a = all(app)
        for (i in 0 until a.length()) a.optJSONObject(i)?.optString("k")?.let { photosUp(app, it) }
    }

    private fun photosUp(app: android.content.Context, key: String) {
        if (key in busy) return
        val al = find(app, key) ?: return
        val items = al.optJSONArray("items") ?: return
        var next: org.json.JSONObject? = null
        for (i in 0 until items.length()) {
            val it = items.optJSONObject(i) ?: continue
            if (it.optString("t") == "p" && it.optString("id").isEmpty()) { next = it; break }
        }
        if (next == null) return check(app, key)
        val path = next.optString("path")
        if (!File(path).exists()) {
            next.put("gone", true).put("id", "-")
            save(app)
            return photosUp(app, key)
        }
        busy.add(key)
        val thumb = Thumbs6.make(path)
        Transfer.upload(app, File(path), "photo", "photo.jpg", "image/jpeg") { u ->
            busy.remove(key)
            if (!u.ok) {
                Watch.warn("album_photo", u.error ?: "network")
                main.postDelayed({ photosUp(app, key) }, 15_000)
                return@upload
            }
            try { File(path).copyTo(MediaFiles.target(app, u.id, "photo", "photo.jpg"), overwrite = true) } catch (e: Throwable) {}
            next.put("id", u.id).put("thumb", thumb)
            save(app)
            photosUp(app, key)
        }
    }

    fun videoReady(app: android.content.Context, key: String, job: String, id: String, thumb: String) {
        val al = find(app, key) ?: return
        val items = al.optJSONArray("items") ?: return
        for (i in 0 until items.length()) items.optJSONObject(i)?.let { if (it.optString("job") == job) it.put("id", id).put("thumb", thumb) }
        save(app)
        check(app, key)
    }

    /** A video of the album was cancelled: the album goes out without it. */
    fun videoGone(app: android.content.Context, key: String, job: String) {
        val al = find(app, key) ?: return
        val items = al.optJSONArray("items") ?: return
        for (i in 0 until items.length()) items.optJSONObject(i)?.let { if (it.optString("job") == job) it.put("gone", true).put("id", "-") }
        save(app)
        check(app, key)
    }

    private fun check(app: android.content.Context, key: String) {
        val al = find(app, key) ?: return
        val items = al.optJSONArray("items") ?: return
        val ready = org.json.JSONArray()
        for (i in 0 until items.length()) {
            val it = items.optJSONObject(i) ?: continue
            if (it.optString("id").isEmpty()) return
            if (!it.optBoolean("gone")) ready.put(org.json.JSONObject().put("id", it.optString("id")).put("thumb", it.optString("thumb")))
        }
        val ch = Demo.find(al.optLong("c")) ?: return drop(app, key)
        val cap = al.optString("cap")
        if (ready.length() == 0) return drop(app, key)
        if (key in busy) return
        busy.add(key)
        val after: (Post?, String?) -> Unit = { p, err ->
            busy.remove(key)
            when {
                p != null -> {
                    drop(app, key)
                    if (ch.posts.none { it.id == p.id }) ch.posts.add(p)
                    ch.posts.sortBy { it.id }
                    ch.version++
                    Demo.save(app)
                    onPosted?.invoke(ch.id, p)
                }
                err == "network" || err == "busy" -> main.postDelayed({ check(app, key) }, 15_000)
                else -> {
                    Watch.warn("album_post", err ?: "")
                    drop(app, key)
                }
            }
        }
        if (ready.length() == 1) {
            // Only one piece left: a normal post with it.
            val one = ready.getJSONObject(0)
            Api.call(app, "POST", "/v1/posts/create", org.json.JSONObject().put("channel", ch.id).put("text", cap).also { if (silentOn(app, ch.id)) it.put("silent", true) }
                .put("media", org.json.JSONObject().put("id", one.optString("id")).put("thumb", one.optString("thumb")))) { r ->
                val o = r.data?.optJSONObject("post")
                after(if (r.ok && o != null) Cloud.postFromServer(app, o) else null, if (r.ok) null else r.error ?: "network")
            }
        } else {
            Cloud.createAlbum(app, ch, cap, ready, 0, after)
        }
    }
}
