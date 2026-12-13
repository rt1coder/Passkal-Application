// v35 LinkCard: a post with a link shows what it leads to inside the channel (site, title, a few words and the
// page's picture), like Telegram, instead of a window. Pages and pictures are read by the server, never by this
// phone (the reader's address stays private). Each link is asked once and kept for 3 days (memory + disk), and
// the asks are spaced so the server's per-minute limit is never hit.
package com.Passkalchannel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import org.json.JSONObject
import java.io.File

object LinkCards {
    class Data(val title: String, val desc: String, val site: String, val host: String, val image: String)

    private const val TTL = 3L * 24 * 3600 * 1000
    private const val GAP = 3300L
    private val rx = Regex("https?://[^\\s]+")
    private val mem = HashMap<String, Data?>()
    private val waiting = HashMap<String, ArrayList<(Data?) -> Unit>>()
    private val queue = ArrayDeque<String>()
    private var busy = false
    private val main = Handler(Looper.getMainLooper())

    /** The first web address of a text (without the dot or bracket that ends a sentence). */
    fun urlOf(text: String): String? = rx.find(text)?.value?.trimEnd('.', ',', ')', '!', '?', '؟', '،', '»', '"', '\'')?.takeIf { it.length in 12..500 }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("passkal_v35_links", Context.MODE_PRIVATE)

    private fun fromDisk(ctx: Context, url: String): Pair<Boolean, Data?> {
        val raw = prefs(ctx).getString(url, null) ?: return false to null
        return try {
            val o = JSONObject(raw)
            if (System.currentTimeMillis() - o.optLong("at") > TTL) return false to null
            if (o.optBoolean("none")) return true to null
            true to Data(o.optString("t"), o.optString("d"), o.optString("s"), o.optString("h"), o.optString("i"))
        } catch (e: Throwable) {
            false to null
        }
    }

    private fun toDisk(ctx: Context, url: String, d: Data?) {
        val p = prefs(ctx)
        // A small store: the oldest half goes when it grows past 300 links.
        if (p.all.size > 300) {
            val old = p.all.entries.sortedBy { (it.value as? String)?.let { v -> try { JSONObject(v).optLong("at") } catch (e: Throwable) { 0L } } ?: 0L }.take(150)
            p.edit().apply { old.forEach { remove(it.key) } }.apply()
        }
        val o = JSONObject().put("at", System.currentTimeMillis())
        if (d == null) o.put("none", true) else o.put("t", d.title).put("d", d.desc).put("s", d.site).put("h", d.host).put("i", d.image)
        p.edit().putString(url, o.toString()).apply()
    }

    fun get(ctx: Context, url: String, done: (Data?) -> Unit) {
        if (mem.containsKey(url)) return done(mem[url])
        val (known, d) = fromDisk(ctx, url)
        if (known) {
            mem[url] = d
            return done(d)
        }
        if (!Backend.REMOTE || !Session.loggedIn(ctx)) return done(null)
        // Only the newest few views wait (older ones were drawn again and are gone).
        val w = waiting.getOrPut(url) { ArrayList() }
        if (w.size >= 3) w.removeAt(0)
        w.add(done)
        // Newest first: the posts on screen (the latest) get their cards first.
        queue.remove(url)
        queue.addFirst(url)
        if (queue.size > 60) queue.removeLast().let { waiting.remove(it) }
        pump(ctx.applicationContext)
    }

    private fun pump(app: Context) {
        if (busy) return
        val url = queue.removeFirstOrNull() ?: return
        busy = true
        Api.call(app, "POST", "/v1/link/preview", JSONObject().put("url", url)) { r ->
            val o = r.data
            val d = if (r.ok && o != null && o.optString("title").isNotBlank())
                Data(o.optString("title"), o.optString("desc"), o.optString("site"), o.optString("host"), o.optString("image")) else null
            // Only a real answer is kept (a busy server or no network is asked again later).
            if (r.ok || r.error == "no_preview" || r.error == "bad_url") {
                mem[url] = d
                toDisk(app, url, d)
            }
            waiting.remove(url)?.forEach { it(d) }
            main.postDelayed({
                busy = false
                pump(app)
            }, if (r.error == "rate_limited") 20_000L else GAP)
        }
    }

    private fun imgFile(ctx: Context, img: String): File =
        File(File(ctx.cacheDir, "linkimg").apply { mkdirs() }, Integer.toHexString(img.hashCode()) + "_" + img.length + ".img")

    private val imgBusy = HashSet<String>()

    /** The page's picture: from this phone if it came before, otherwise through the server (300 KB at most). */
    fun image(ctx: Context, img: String, maxPx: Int, done: (Bitmap?) -> Unit) {
        val app = ctx.applicationContext
        val f = imgFile(app, img)
        if (f.exists() && f.length() > 0) {
            Thread {
                val b = decode(f.readBytes(), maxPx)
                main.post { done(b) }
            }.start()
            return
        }
        if (!imgBusy.add(img)) return
        Api.call(app, "POST", "/v1/link/image", JSONObject().put("url", img)) { r ->
            imgBusy.remove(img)
            val d = r.data
            if (!r.ok || d == null) return@call done(null)
            Thread {
                val bytes = try { android.util.Base64.decode(d.optString("data"), android.util.Base64.DEFAULT) } catch (e: Throwable) { null }
                val b = bytes?.takeIf { it.size in 1..320 * 1024 }?.let { decode(it, maxPx) }
                if (b != null) try { f.writeBytes(bytes) } catch (e: Throwable) { }
                main.post { done(b) }
            }.start()
        }
    }

    private fun decode(bytes: ByteArray, maxPx: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0 || o.outWidth > 8000 || o.outHeight > 8000) null else {
            var sample = 1
            while (o.outWidth / (sample * 2) >= maxPx) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    } catch (e: Throwable) {
        null
    }

    /**
     * The card under the text: a thin bar in the accent colour, the site, the title, a few words, the full
     * address (small), and the page's picture. Hidden until there is something to show.
     */
    fun card(a: V3Activity, s: Mg, url: String, widthPx: Int): View {
        val box = a.row().apply {
            visibility = View.GONE
            background = rounded(alpha(s.accent, 0.08f), a.dpf(10f))
            clipToOutline = true
            isClickable = true
            foreground = rippleRound(s.accent, a.dpf(10f))
            setOnClickListener { LinkGuard.open(a, s, url) }
        }
        box.addView(View(a).apply { setBackgroundColor(s.accent) }, LinearLayout.LayoutParams(a.dp(3), MATCH))
        val col = a.column().apply { setPadding(a.dp(10), a.dp(8), a.dp(10), a.dp(10)) }
        box.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        get(a, url) { d ->
            if (d == null || a.isFinishing) return@get
            val site = d.site.ifBlank { d.host }
            if (site.isNotBlank()) col.addView(a.text(site, Ty.labelLarge, s.accent, 1).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
            col.addView(a.text(d.title, Ty.titleSmall, s.onSurface, 2).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(2) })
            if (d.desc.isNotBlank()) col.addView(a.text(d.desc, Ty.bodySmall, s.onSurfaceVariant, 3).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(2) })
            col.addView(a.text(url, Ty.labelSmall, alpha(s.onSurfaceVariant, 0.8f), 2).apply {
                textDirection = View.TEXT_DIRECTION_LTR
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(4) })
            box.visibility = View.VISIBLE
            box.alpha = 0f
            box.animate().alpha(1f).setDuration(180).start()
            if (d.image.isNotEmpty()) {
                val iv = ImageView(a).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = rounded(s.surfaceContainerHighest, a.dpf(8f))
                    clipToOutline = true
                    visibility = View.GONE
                }
                col.addView(iv, LinearLayout.LayoutParams(MATCH, a.dp(150)).apply { topMargin = a.dp(8) })
                image(a, d.image, widthPx) { b ->
                    if (b == null || a.isFinishing) return@image
                    iv.setImageBitmap(b)
                    val h = (widthPx * b.height.toFloat() / b.width.coerceAtLeast(1)).toInt().coerceIn(a.dp(90), a.dp(200))
                    iv.layoutParams = (iv.layoutParams as LinearLayout.LayoutParams).apply { height = h }
                    iv.visibility = View.VISIBLE
                    iv.alpha = 0f
                    iv.animate().alpha(1f).setDuration(180).start()
                }
            }
        }
        return box
    }
}
