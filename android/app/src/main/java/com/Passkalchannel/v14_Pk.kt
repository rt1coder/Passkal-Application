// v14: Passkal's own animated emoji (x001 … x263). They live in one encrypted file in assets
// (assets/px/pk.bin, AES-CTR): nothing readable inside the app package. Each one is a small Lottie
// animation + a still preview. To stay smooth:
//  - parsing and decoding happen on a background thread, the screen never waits;
//  - animations are drawn into small pictures on their OWN thread (PkRender); the screen only
//    copies the latest picture (very cheap), so a slow phone shows fewer frames, never a frozen screen;
//  - only emoji that can be seen move (at most 40 at once); the rest show their still picture;
//  - every still picture is prepared right after the app opens, so no empty dots.
package com.Passkalchannel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ReplacementSpan
import android.util.LruCache
import android.view.Choreographer
import android.view.View
import android.widget.TextView
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.max
import kotlin.math.min

/* ======================================================================================
 * The pack: index, previews, animations
 * ====================================================================================== */

object PkStore {
    class Item(val id: String, val type: Int, val off: Int, val len: Int, val pOff: Int, val pLen: Int, val fallback: String)
    class Group(val key: String, val ids: List<String>)

    private val idRx = Regex("^x\\d{3}$")
    fun isId(s: String): Boolean = idRx.matches(s)

    val items = ArrayList<Item>()
    private val byId = HashMap<String, Item>()
    val groups = ArrayList<Group>()
    @Volatile var ready = false
        private set
    private var key: ByteArray? = null
    private const val BASE = 8
    private val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "pk-stills").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val animPool = Executors.newSingleThreadExecutor { r -> Thread(r, "pk-anims").apply { priority = Thread.MIN_PRIORITY + 1 } }
    private val main = Handler(Looper.getMainLooper())

    // v35: 604 emoji. The stills most used stay in memory; the rest come back on demand.
    private val previews = LruCache<String, Bitmap>(420)
    private val comps = LruCache<String, LottieComposition>(80)
    private val loading = HashSet<String>()
    private val broken = java.util.Collections.synchronizedSet(HashSet<String>())

    fun item(id: String): Item? = byId[id]
    fun fallback(id: String): String = byId[id]?.fallback ?: "⭐"

    /** v35: x264 and up (the new set) can be switched off from the dashboard; then they show as normal emoji. */
    const val NEW_FROM = 264
    val NEW_GROUPS = setOf("pkFaces", "pkLove", "pkTravel", "pkObjects")
    fun blocked(id: String): Boolean = !Features.emoji2 && (id.drop(1).toIntOrNull() ?: 0) >= NEW_FROM

    /** Shown in the pickers: everything, or without the new set when it's switched off. */
    fun shownGroups(): List<Group> = if (Features.emoji2) groups else groups.filter { it.key !in NEW_GROUPS }

    /** v35: the sticker group (a sticker alone in a message is shown big). */
    fun isSticker(id: String): Boolean = groups.firstOrNull { id in it.ids }?.key == "pkStickers"

    /** Reads the index once (small: a few KB), off the main thread the first time it's needed. */
    fun warm(ctx: Context) {
        if (ready) return
        val app = ctx.applicationContext
        pool.execute { load(app) }
    }

    @Synchronized
    private fun load(ctx: Context) {
        if (ready) return
        try {
            // v35: the pack (~9 MB) is copied once to the app's own storage and read piece by piece, never held
            // whole in memory. A new app version brings a new copy.
            val f = packFile(ctx)
            val head = ByteArray(BASE)
            java.io.RandomAccessFile(f, "r").use { it.readFully(head) }
            if (String(head, 0, 4, Charsets.US_ASCII) != "PKX1") return
            val len = ((head[4].toInt() and 0xFF) shl 24) or ((head[5].toInt() and 0xFF) shl 16) or
                ((head[6].toInt() and 0xFF) shl 8) or (head[7].toInt() and 0xFF)
            raf = java.io.RandomAccessFile(f, "r")
            size = f.length()
            key = MessageDigest.getInstance("SHA-256").digest(("p" + "k|" + ctx.packageName + "|x7" + "q|v" + "1").toByteArray())
            val idx = JSONObject(String(decrypt(0, len), Charsets.UTF_8).trim())
            val arr = idx.getJSONArray("items")
            val list = ArrayList<Item>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(Item(String.format(java.util.Locale.US, "x%03d", i + 1), o.optInt("t"), o.optInt("o"), o.optInt("n"),
                    o.optInt("po"), o.optInt("pn"), o.optString("f", "⭐")))
            }
            val gs = idx.getJSONArray("groups")
            val groupList = ArrayList<Group>()
            var at = 0
            for (g in 0 until gs.length()) {
                val o = gs.getJSONObject(g)
                val n = o.optInt("n")
                groupList.add(Group(o.optString("k"), list.subList(at, min(list.size, at + n)).map { it.id }))
                at += n
            }
            main.post {
                items.clear()
                items.addAll(list)
                byId.clear()
                list.forEach { byId[it.id] = it }
                groups.clear()
                groups.addAll(groupList)
                ready = true
                PkClock.poke()
                // The first stills now, in the background: lists never show empty dots (the rest on demand).
                list.take(300).forEach { request(it.id, still = true) }
            }
        } catch (e: Throwable) {
            Watch.caught(e, "v14_Pk.kt:load")
        }
    }

    private var raf: java.io.RandomAccessFile? = null
    private var size = 0L

    private fun packFile(ctx: Context): java.io.File {
        val f = java.io.File(ctx.noBackupFilesDir, "pk35.bin")
        val sp = ctx.getSharedPreferences("passkal_v35_pk", Context.MODE_PRIVATE)
        val stamp = try {
            @Suppress("DEPRECATION")
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime
        } catch (e: Throwable) { 0L }
        if (!f.exists() || f.length() < BASE || sp.getLong("stamp", -1L) != stamp) {
            val tmp = java.io.File(ctx.noBackupFilesDir, "pk35.part")
            ctx.assets.open("px/pk.bin").use { inp -> java.io.FileOutputStream(tmp).use { out -> inp.copyTo(out, 64 * 1024) } }
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            sp.edit().putLong("stamp", stamp).apply()
        }
        return f
    }

    /** AES-CTR: any piece of the file can be opened on its own (counter = block number). */
    private fun decrypt(off: Int, len: Int): ByteArray {
        val file = raf ?: return ByteArray(0)
        val k = key ?: return ByteArray(0)
        val block = off / 16
        val skip = off % 16
        val iv = ByteArray(16)
        var b = block.toLong()
        for (i in 15 downTo 8) {
            iv[i] = (b and 0xFF).toByte()
            b = b shr 8
        }
        val c = Cipher.getInstance("AES/CTR/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), IvParameterSpec(iv))
        val start = BASE.toLong() + block * 16L
        val end = min(size, BASE.toLong() + off + len)
        val buf = ByteArray((end - start).toInt().coerceAtLeast(0))
        synchronized(file) {
            file.seek(start)
            file.readFully(buf)
        }
        val out = c.doFinal(buf)
        return out.copyOfRange(skip, min(out.size, skip + len))
    }

    /** The still picture (96px); null while it's being made (it shows a moment later). */
    fun preview(id: String): Bitmap? {
        previews.get(id)?.let { return it }
        request(id, still = true)
        return null
    }

    /** Already read (any thread, never starts a load). */
    fun cached(id: String): LottieComposition? = comps.get(id)

    /** The animation; null while it's being read (the still picture shows meanwhile). */
    fun composition(id: String): LottieComposition? {
        comps.get(id)?.let { return it }
        val it = byId[id] ?: return null
        if (it.type != 0 || it.len == 0) return null
        request(id, still = false)
        return null
    }

    private fun request(id: String, still: Boolean) {
        val k = (if (still) "p:" else "c:") + id
        if (k in broken) return
        synchronized(loading) { if (!loading.add(k)) return }
        (if (still) pool else animPool).execute {
            try {
                val it = byId[id]
                if (it != null) {
                    if (still) {
                        val b = decrypt(it.pOff, it.pLen)
                        val bmp = BitmapFactory.decodeByteArray(b, 0, b.size)
                        if (bmp != null) main.post { previews.put(id, bmp); PkClock.poke() } else broken.add(k)
                    } else {
                        val raw = decrypt(it.off, it.len)
                        val r = LottieCompositionFactory.fromJsonInputStreamSync(GZIPInputStream(ByteArrayInputStream(raw)), "pk_$id")
                        val comp = r.value
                        if (comp != null) main.post { comps.put(id, comp); PkClock.poke() } else broken.add(k)
                    }
                }
            } catch (e: Throwable) {
                broken.add(k)
                Watch.caught(e, "v14_Pk.kt:item")
            } finally {
                synchronized(loading) { loading.remove(k) }
            }
        }
    }
}

/* ======================================================================================
 * One clock for every animation
 * ====================================================================================== */

object PkClock : Choreographer.FrameCallback {
    private val hosts = LinkedHashSet<View>()
    private var running = false
    private var last = 0L
    private val tmp = Rect()

    val now: Long get() = SystemClock.uptimeMillis()

    /** Off when the phone's animations are switched off (accessibility / battery saver). */
    private var on = true
    private var checkedAt = -1L
    fun enabled(ctx: Context): Boolean {
        // Read the phone setting every few seconds, not on every drawing.
        val t = now
        if (checkedAt < 0 || t - checkedAt > 5000) {
            checkedAt = t
            on = try {
                Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
            } catch (e: Throwable) {
                true
            }
        }
        return on
    }

    /** [v] moves while it's on screen; forgotten by itself when it leaves the window. */
    fun watch(v: View) {
        if (v.getTag(R.drawable.ic_mood) == true) return
        v.setTag(R.drawable.ic_mood, true)
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: View) = add(x)
            override fun onViewDetachedFromWindow(x: View) = remove(x)
        })
        if (v.isAttachedToWindow) add(v)
    }

    fun add(v: View) {
        hosts.add(v)
        if (!running) {
            running = true
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun remove(v: View) {
        hosts.remove(v)
    }

    /** Something finished loading: redraw what's on screen once. */
    fun poke() {
        hosts.toList().forEach { it.invalidate() }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (hosts.isEmpty()) {
            running = false
            return
        }
        val t = now
        if (t - last >= 32) {
            last = t
            for (h in hosts.toList()) if (h.isShown && h.getGlobalVisibleRect(tmp)) h.invalidate()
        }
        Choreographer.getInstance().postFrameCallback(this)
    }
}

/* ======================================================================================
 * Drawing one emoji (animated or still)
 * ====================================================================================== */

object PkDraw {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val holder = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = Rect()

    /**
     * [animate]: false while scrolling or for still places. [t0]: when this one started (for "once").
     * [once]: play one time from [t0], then stay on the first frame.
     * The main thread only copies a picture here; the animation itself is drawn on PkRender's thread.
     */
    fun draw(c: Canvas, ctx: Context, id: String, box: RectF, animate: Boolean, t0: Long = 0L, once: Boolean = false) {
        if (!PkStore.ready) PkStore.warm(ctx)
        box.round(r)
        if (PkStore.blocked(id)) {
            // Switched off from the dashboard: the normal emoji it stands for.
            text.textSize = box.height() * 0.82f
            text.textAlign = Paint.Align.CENTER
            val fm = text.fontMetrics
            c.drawText(PkStore.fallback(id), box.centerX(), box.centerY() - (fm.ascent + fm.descent) / 2f, text)
            return
        }
        if (animate && PkClock.enabled(ctx)) {
            val frame = PkRender.frame(id, max(r.width(), r.height()), if (once) t0 else -1L)
            if (frame != null) {
                c.drawBitmap(frame, null, r, paint)
                return
            }
        }
        val bmp = PkStore.preview(id)
        if (bmp != null) {
            c.drawBitmap(bmp, null, r, paint)
        } else {
            // Not ready yet: a faint dot, never an empty gap.
            holder.color = 0x22888888
            c.drawCircle(box.centerX(), box.centerY(), min(box.width(), box.height()) * 0.3f, holder)
        }
    }

    /** Is a played-once animation still running? */
    fun stillPlaying(id: String, t0: Long): Boolean {
        val comp = PkStore.composition(id) ?: return false
        return PkClock.now - t0 < comp.duration
    }
}

/**
 * The animation painter: its own thread draws each moving emoji into a small picture
 * (3 pictures per emoji, turn by turn, so the screen never reads one being painted).
 * About 25 pictures a second; if the phone is slow it simply paints fewer, the screen stays smooth.
 */
object PkRender {
    private class Slot(val id: String, val size: Int, val t0: Long) {
        val bufs = arrayOfNulls<Bitmap>(3)
        @Volatile var front = -1
        var drawable: LottieDrawable? = null
        @Volatile var wanted = 0L
        var painted = -1f
    }

    private const val MAX_SLOTS = 40
    private const val STEP_MS = 40L
    private val slots = java.util.concurrent.ConcurrentHashMap<String, Slot>()
    private val thread = android.os.HandlerThread("pk-render", android.os.Process.THREAD_PRIORITY_DISPLAY + 4).apply { start() }
    private val h = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var looping = false

    /** Size steps: few picture sizes, so one emoji at almost the same size shares one picture. */
    private fun bucket(px: Int): Int = when {
        px <= 40 -> 40
        px <= 56 -> 56
        px <= 72 -> 72
        px <= 96 -> 96
        else -> 128
    }

    /** Main thread: the newest picture of [id], or null (then the still picture shows). [t0] >= 0: play once from t0. */
    fun frame(id: String, px: Int, t0: Long): Bitmap? {
        val size = bucket(px)
        val key = if (t0 >= 0) "$id|$size|$t0" else "$id|$size"
        var s = slots[key]
        if (s == null) {
            if (slots.size >= MAX_SLOTS) return null
            // The animation must be read first (in the background); the still shows meanwhile.
            if (PkStore.composition(id) == null) return null
            s = Slot(id, size, t0)
            slots[key] = s
        }
        s.wanted = PkClock.now
        if (!looping) {
            looping = true
            h.post(tick)
        }
        val f = s.front
        return if (f >= 0) s.bufs[f] else null
    }

    private val tick = object : Runnable {
        override fun run() {
            val start = SystemClock.uptimeMillis()
            var painted = false
            val it = slots.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                val s = e.value
                // Not drawn on screen for a moment: forget it (frees its pictures).
                if (start - s.wanted > 1500) {
                    it.remove()
                    s.drawable = null
                    continue
                }
                if (start - s.wanted > 300) continue
                try {
                    if (paint(s, start)) painted = true
                } catch (t: Throwable) {
                    it.remove()
                    Watch.caught(t, "v14_Pk.kt:render")
                }
            }
            if (painted) main.post { PkClock.poke() }
            if (slots.isEmpty()) {
                looping = false
                return
            }
            val spent = SystemClock.uptimeMillis() - start
            h.postDelayed(this, max(8L, STEP_MS - spent))
        }
    }

    private fun paint(s: Slot, now: Long): Boolean {
        val comp = PkStore.cached(s.id) ?: return false
        val dur = max(1f, comp.duration)
        val p = if (s.t0 >= 0) {
            val el = (now - s.t0).toFloat()
            if (el >= dur) 0f else el / dur
        } else {
            (now % dur.toLong()) / dur
        }
        if (s.front >= 0 && kotlin.math.abs(p - s.painted) < 0.0005f) return false
        val d = s.drawable ?: LottieDrawable().also {
            it.setComposition(comp)
            it.setBounds(0, 0, s.size, s.size)
            s.drawable = it
        }
        // The picture after the one on screen (never the one being shown).
        val next = (s.front + 1).mod(3)
        val bmp = s.bufs[next] ?: Bitmap.createBitmap(s.size, s.size, Bitmap.Config.ARGB_8888).also { s.bufs[next] = it }
        bmp.eraseColor(0)
        d.progress = p.coerceIn(0f, 1f)
        d.draw(Canvas(bmp))
        s.painted = p
        s.front = next
        return true
    }
}

/* ======================================================================================
 * Views and spans
 * ====================================================================================== */

/** One emoji: loops ([loop]) or plays once when shown / when [play] is called. */
class PkView(ctx: Context, val id: String, private val loop: Boolean) : View(ctx) {
    private val box = RectF()
    private var t0 = PkClock.now
    private var animating = true

    init {
        // On the clock only while it moves (a finished "once" costs nothing afterwards).
        addOnAttachStateChangeListener(object : OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                if (animating) PkClock.add(this@PkView)
            }

            override fun onViewDetachedFromWindow(v: View) = PkClock.remove(this@PkView)
        })
    }

    fun play() {
        t0 = PkClock.now
        animating = true
        if (isAttachedToWindow) PkClock.add(this)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        box.set(paddingLeft.toFloat(), paddingTop.toFloat(), (width - paddingRight).toFloat(), (height - paddingBottom).toFloat())
        val loaded = PkStore.composition(id) != null
        val anim = animating && (loop || !loaded || PkDraw.stillPlaying(id, t0))
        PkDraw.draw(canvas, context, id, box, anim, t0, once = !loop)
        if (!loop && loaded && !PkDraw.stillPlaying(id, t0)) {
            animating = false
            PkClock.remove(this)
        }
    }
}

/** An animated emoji inside text (posts and the write box). The text keeps a normal emoji too. */
class PkSpan(val id: String, val fallback: String) : ReplacementSpan() {
    private val box = RectF()
    @Volatile var playing = false
    @Volatile var t0 = 0L

    /** Still by default; a tap makes it move once, then it stops. */
    fun play(host: View) {
        t0 = PkClock.now
        playing = true
        val tick = object : Runnable {
            override fun run() {
                host.invalidate()
                if (playing) host.postOnAnimation(this)
            }
        }
        host.postOnAnimation(tick)
    }

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val size = (paint.textSize * 1.25f).toInt()
        if (fm != null) {
            // The line grows to hold the whole emoji (it is a bit bigger than the letters), so it never
            // draws over the line above, even with tight line spacing (comments).
            val pfm = paint.fontMetricsInt
            val cy = (pfm.ascent + pfm.descent) / 2
            val top = cy - size / 2 - 1
            val bottom = cy + size / 2 + 1
            fm.ascent = minOf(pfm.ascent, top)
            fm.top = minOf(pfm.top, top)
            fm.descent = maxOf(pfm.descent, bottom)
            fm.bottom = maxOf(pfm.bottom, bottom)
        }
        return size
    }

    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val size = paint.textSize * 1.25f
        val cy = y + (paint.fontMetrics.ascent + paint.fontMetrics.descent) / 2f
        box.set(x, cy - size / 2f, x + size, cy + size / 2f)
        // A span has no context of its own: the app's is enough to read the pack.
        val ctx = PkSpanCtx.app ?: return
        if (playing && !PkDraw.stillPlaying(id, t0)) playing = false
        PkDraw.draw(canvas, ctx, id, box, animate = playing, t0 = t0, once = true)
    }
}

object PkSpanCtx {
    @Volatile var app: Context? = null

    fun init(ctx: Context) {
        if (app == null) app = ctx.applicationContext
        PkStore.warm(ctx)
    }

    /** A TextView showing animated emoji: moves while on screen. */
    fun host(tv: TextView) {
        val t = tv.text
        if (t is Spanned && t.getSpans(0, t.length, PkSpan::class.java).isNotEmpty()) {
            tv.setOnTouchListener { v, e ->
                if (e.actionMasked == android.view.MotionEvent.ACTION_UP) {
                    val l = tv.layout
                    val sp = tv.text as? Spanned
                    if (l != null && sp != null) {
                        val x = (e.x - tv.totalPaddingLeft + tv.scrollX).toInt()
                        val y = (e.y - tv.totalPaddingTop + tv.scrollY).toInt()
                        val line = l.getLineForVertical(y)
                        val off = l.getOffsetForHorizontal(line, x.toFloat())
                        val hit = sp.getSpans((off - 1).coerceAtLeast(0), (off + 1).coerceAtMost(sp.length), PkSpan::class.java)
                        hit.firstOrNull()?.play(tv)
                    }
                }
                false
            }
        }
    }

    /**
     * Write box: an animated emoji is one piece. Deleting part of it (one backspace) removes all of it,
     * so no half emoji is left behind.
     */
    fun guard(e: android.widget.EditText) {
        e.addTextChangedListener(object : TextWatcher {
            private var busy = false
            // v35: the moving emoji typed in this box (its normal emoji → which moving one).
            private val known = HashMap<String, String>()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (busy || s == null) return
                busy = true
                try {
                    s.getSpans(0, s.length, PkSpan::class.java).forEach { sp ->
                        val a = s.getSpanStart(sp)
                        val b = s.getSpanEnd(sp)
                        if (a < 0 || b <= a || s.subSequence(a, b).toString() != sp.fallback) {
                            s.removeSpan(sp)
                            if (a in 0 until b) s.delete(a, b)
                        } else {
                            known[sp.fallback] = sp.id
                        }
                    }
                    // v35: fast typing: some keyboards write the word again together with the emoji next to it, and
                    // the moving emoji fell back to the plain one. It is put back at once (same place, same emoji).
                    if (known.isNotEmpty() && s.length <= 6000) heal(s)
                } finally {
                    busy = false
                }
            }

            private fun heal(s: Editable) {
                val spans = s.getSpans(0, s.length, PkSpan::class.java)
                if (spans.size >= 40) return
                val taken = BooleanArray(s.length)
                spans.forEach { sp -> for (i in s.getSpanStart(sp) until s.getSpanEnd(sp).coerceAtMost(s.length)) if (i >= 0) taken[i] = true }
                val text = s.toString()
                var added = spans.size
                for ((fb, id) in known) {
                    if (fb.isEmpty()) continue
                    var from = 0
                    while (added < 40) {
                        val i = text.indexOf(fb, from)
                        if (i < 0) break
                        from = i + fb.length
                        if ((i until i + fb.length).any { taken[it] }) continue
                        s.setSpan(PkSpan(id, fb), i, i + fb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        for (k in i until i + fb.length) taken[k] = true
                        added++
                    }
                }
            }
        })
        PkClock.watch(e)
    }
}

/* ======================================================================================
 * A grid of emoji (normal + animated) in ONE view: keyboard, reactions, settings
 * ====================================================================================== */

class MixGrid(
    ctx: Context,
    private val s: Mg,
    private val cellDp: Int = 46,
    private val onPick: (String) -> Unit,
) : View(ctx) {
    class Section(val title: String, val items: List<String>, val emptyText: String = "")

    /** Selection look (reaction settings): 0 = none, else the number shown in the corner. */
    var badge: ((String) -> Int)? = null
    /** Soft background behind some cells (your reaction). */
    var highlight: ((String) -> Boolean)? = null

    private class Cell(val key: String, val rect: RectF)
    private class Head(val title: String, val y: Float, val empty: String)

    private val cells = ArrayList<Cell>()
    private val heads = ArrayList<Head>()
    private val sectionTops = ArrayList<Int>()
    private var sections: List<Section> = emptyList()
    private val cellPx = ctx.dp(cellDp)
    private val headPx = ctx.dp(32)
    private val emojiPaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = cellPx * 0.6f; textAlign = Paint.Align.CENTER }
    private val headPaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = ctx.dpf(13f); color = s.onSurfaceVariant; isFakeBoldText = true }
    private val softPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = alpha(s.onSurface, 0.10f) }
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = alpha(s.accent, 0.22f) }
    private val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.accent }
    private val badgeText = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = ctx.dpf(10f); color = s.onAccent; textAlign = Paint.Align.CENTER; isFakeBoldText = true
    }
    private val clip = Rect()
    private val inner = RectF()
    private var builtFor = -1
    private var contentH = 0
    private var pressed: Cell? = null
    private var popCell: Cell? = null
    private var popScale = 1f
    private var stillUntil = 0L

    private val gestures = android.view.GestureDetector(ctx, object : android.view.GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: android.view.MotionEvent): Boolean {
            pressed = cellAt(e.x, e.y)
            invalidate()
            return true
        }

        override fun onSingleTapUp(e: android.view.MotionEvent): Boolean {
            val c = cellAt(e.x, e.y) ?: return false
            pressed = null
            pop(c)
            performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
            onPick(c.key)
            return true
        }
    })

    init {
        PkClock.watch(this)
    }

    fun setSections(list: List<Section>) {
        sections = list
        builtFor = -1
        requestLayout()
        invalidate()
    }

    /** Call from the scroll container: while moving, still pictures only (smooth scrolling). */
    fun scrolled() {
        stillUntil = PkClock.now + 120
        // Only the part on screen is drawn, so a scroll must redraw.
        invalidate()
    }

    private fun build(w: Int) {
        if (w <= 0 || builtFor == w) return
        builtFor = w
        cells.clear()
        heads.clear()
        sectionTops.clear()
        val cols = max(6, w / cellPx)
        val cw = w.toFloat() / cols
        var y = 0f
        sections.forEach { sec ->
            sectionTops.add(y.toInt())
            if (sec.title.isNotEmpty()) {
                heads.add(Head(sec.title, y, if (sec.items.isEmpty()) sec.emptyText else ""))
                y += headPx
            }
            if (sec.items.isEmpty()) {
                if (sec.emptyText.isNotEmpty()) y += cellPx
                return@forEach
            }
            sec.items.forEachIndexed { i, k ->
                val c = i % cols
                val r = i / cols
                cells.add(Cell(k, RectF(c * cw, y + r * cellPx, (c + 1) * cw, y + (r + 1) * cellPx)))
            }
            y += ((sec.items.size + cols - 1) / cols) * cellPx
        }
        contentH = y.toInt() + context.dp(8)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        build(w)
        setMeasuredDimension(w, contentH)
    }

    fun sectionTop(i: Int): Int = sectionTops.getOrNull(i) ?: 0

    fun sectionAt(y: Int): Int {
        var k = 0
        sectionTops.forEachIndexed { i, top -> if (y >= top) k = i }
        return k
    }

    private fun cellAt(x: Float, y: Float): Cell? = cells.firstOrNull { it.rect.contains(x, y) }

    private fun pop(c: Cell) {
        popCell = c
        android.animation.ValueAnimator.ofFloat(0.6f, 1f).apply {
            duration = 260
            interpolator = android.view.animation.OvershootInterpolator(3f)
            addUpdateListener {
                popScale = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_CANCEL || event.actionMasked == android.view.MotionEvent.ACTION_UP) {
            if (pressed != null) {
                pressed = null
                invalidate()
            }
        }
        return gestures.onTouchEvent(event) || super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        // The grid is tall (hundreds of emoji): draw only the rows on screen.
        // (With hardware drawing the clip is the whole view, so ask for the visible part instead.)
        if (!getLocalVisibleRect(clip)) return
        val top = clip.top - cellPx / 2
        val bottom = clip.bottom + cellPx / 2
        val fm = emojiPaint.fontMetrics
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val animate = false
        heads.forEach { h ->
            if (h.y < top || h.y > bottom) return@forEach
            val base = h.y + headPx - context.dpf(10f)
            headPaint.textAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
            canvas.drawText(h.title, if (rtl) width - context.dpf(12f) else context.dpf(12f), base, headPaint)
            if (h.empty.isNotEmpty()) {
                headPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(h.empty, width / 2f, h.y + headPx + cellPx / 2f, headPaint)
            }
        }
        for (c in cells) {
            val r = c.rect
            if (r.bottom < top || r.top > bottom) continue
            val cx = r.centerX()
            val cy = r.centerY()
            val rad = min(r.width(), r.height()) * 0.46f
            if (highlight?.invoke(c.key) == true || (badge?.invoke(c.key) ?: 0) > 0) canvas.drawCircle(cx, cy, rad, markPaint)
            if (c === pressed) canvas.drawCircle(cx, cy, rad, softPaint)
            val scale = if (c === popCell) popScale else 1f
            if (scale != 1f) {
                canvas.save()
                canvas.scale(scale, scale, cx, cy)
            }
            val anim = if (PkStore.isId(c.key)) c.key else Rx12.animOf(c.key)
            if (anim != null) {
                val half = r.height() * 0.36f
                inner.set(cx - half, cy - half, cx + half, cy + half)
                PkDraw.draw(canvas, context, anim, inner, c === pressed || c === popCell)
            } else {
                canvas.drawText(Rx12.glyph(c.key), cx, cy - (fm.ascent + fm.descent) / 2f, emojiPaint)
            }
            if (scale != 1f) canvas.restore()
            val n = badge?.invoke(c.key) ?: 0
            if (n > 0) {
                val br = context.dpf(8f)
                val bx = if (rtl) r.left + br + context.dpf(2f) else r.right - br - context.dpf(2f)
                val by = r.top + br + context.dpf(2f)
                canvas.drawCircle(bx, by, br, badgeBg)
                canvas.drawText(n.toString(), bx, by - (badgeText.ascent() + badgeText.descent()) / 2f, badgeText)
            }
        }
    }
}

/** A grid inside a ScrollView that tells the grid when it moves. */
fun Context.mixScroll(grid: MixGrid): android.widget.ScrollView {
    val sv = android.widget.ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
    sv.addView(grid, android.widget.FrameLayout.LayoutParams(MATCH, WRAP))
    sv.viewTreeObserver.addOnScrollChangedListener { grid.scrolled() }
    return sv
}
