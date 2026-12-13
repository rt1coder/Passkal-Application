// v21: moving channel pictures (GIF only, channels only). Decoded here in Kotlin, on the JVM: every read is
// bounds-checked, so a broken or booby-trapped file can only throw, never overrun memory (the classic GIF
// decoder holes are in native C code). The same hard limits as the server: 2 MB, 640 px, 300 frames.
package com.Passkalchannel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import java.io.File
import kotlin.math.max
import kotlin.math.min

object GifCodec {
    const val MAX_BYTES = 2 * 1024 * 1024
    const val MAX_SIDE = 640
    const val MAX_FRAMES = 300

    class Frame(
        val x: Int, val y: Int, val w: Int, val h: Int, val interlace: Boolean,
        val table: Int, val tableSize: Int, val code: Int, val data: Int,
        val delay: Int, val dispose: Int, val trans: Int,
    )

    class Info(val w: Int, val h: Int, val frames: List<Frame>)

    fun isGif(b: ByteArray): Boolean = b.size >= 6 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte() &&
        b[3] == '8'.code.toByte() && (b[4] == '7'.code.toByte() || b[4] == '9'.code.toByte()) && b[5] == 'a'.code.toByte()

    fun isGifFile(path: String): Boolean = try {
        val h = ByteArray(6)
        File(path).inputStream().use { it.read(h) == 6 } && isGif(h)
    } catch (e: Throwable) {
        false
    }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xff
    private fun u16(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8)

    /** Walks the whole file (no pixels yet); null when anything is off or over the limits. */
    fun parse(b: ByteArray): Info? {
        val n = b.size
        if (n < 14 || n > MAX_BYTES || !isGif(b)) return null
        val w = u16(b, 6)
        val h = u16(b, 8)
        if (w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE) return null
        val pk = u8(b, 10)
        var i = 13
        var gct = -1
        var gctSize = 0
        if (pk and 0x80 != 0) {
            gct = i
            gctSize = 1 shl ((pk and 7) + 1)
            i += 3 * gctSize
        }
        if (i > n) return null
        val frames = ArrayList<Frame>()
        var delay = 100
        var dispose = 0
        var trans = -1
        fun skipBlocks(): Boolean {
            while (true) {
                if (i >= n) return false
                val len = u8(b, i++)
                if (len == 0) return true
                i += len
                if (i > n) return false
            }
        }
        while (true) {
            if (i >= n) return null
            when (u8(b, i++)) {
                0x3B -> break
                0x21 -> {
                    if (i >= n) return null
                    val label = u8(b, i++)
                    if (label == 0xF9) {
                        if (i + 6 > n || u8(b, i) != 4 || u8(b, i + 5) != 0) return null
                        val p = u8(b, i + 1)
                        dispose = (p shr 2) and 7
                        val d = u16(b, i + 2) * 10
                        delay = if (d <= 10) 100 else d.coerceAtMost(10_000)
                        trans = if (p and 1 != 0) u8(b, i + 4) else -1
                        i += 6
                    } else if (!skipBlocks()) return null
                }
                0x2C -> {
                    if (i + 9 > n) return null
                    val fx = u16(b, i)
                    val fy = u16(b, i + 2)
                    val fw = u16(b, i + 4)
                    val fh = u16(b, i + 6)
                    val fp = u8(b, i + 8)
                    i += 9
                    if (fw < 1 || fh < 1 || fx + fw > w || fy + fh > h) return null
                    var table = gct
                    var tableSize = gctSize
                    if (fp and 0x80 != 0) {
                        table = i
                        tableSize = 1 shl ((fp and 7) + 1)
                        i += 3 * tableSize
                    }
                    if (table < 0 || i >= n) return null
                    val code = u8(b, i++)
                    if (code < 2 || code > 8) return null
                    val data = i
                    if (!skipBlocks()) return null
                    frames.add(Frame(fx, fy, fw, fh, fp and 0x40 != 0, table, tableSize, code, data, delay, dispose, trans))
                    if (frames.size > MAX_FRAMES) return null
                    delay = 100
                    dispose = 0
                    trans = -1
                }
                else -> return null
            }
        }
        if (frames.isEmpty()) return null
        for (k in i until n) if (b[k].toInt() != 0) return null
        return Info(w, h, frames)
    }

    /** LZW: the frame's colour indexes, row by row (always exactly w*h, missing pixels = -1). */
    private fun indexes(b: ByteArray, f: Frame, out: IntArray) {
        val total = f.w * f.h
        java.util.Arrays.fill(out, 0, total, -1)
        val clear = 1 shl f.code
        val eoi = clear + 1
        var size = f.code + 1
        var mask = (1 shl size) - 1
        var avail = clear + 2
        var old = -1
        var first = 0
        val prefix = IntArray(4096)
        val suffix = IntArray(4096)
        for (k in 0 until clear) suffix[k] = k
        val stack = IntArray(4097)
        var top = 0
        var pos = f.data
        var blockLeft = 0
        var bits = 0
        var datum = 0
        var px = 0
        val n = b.size
        outer@ while (px < total) {
            while (bits < size) {
                if (blockLeft == 0) {
                    if (pos >= n) break@outer
                    blockLeft = u8(b, pos++)
                    if (blockLeft == 0) break@outer
                }
                if (pos >= n) break@outer
                datum = datum or (u8(b, pos++) shl bits)
                bits += 8
                blockLeft--
            }
            var code = datum and mask
            datum = datum ushr size
            bits -= size
            if (code == clear) {
                size = f.code + 1
                mask = (1 shl size) - 1
                avail = clear + 2
                old = -1
                continue
            }
            if (code == eoi) break
            if (old == -1) {
                if (code >= clear) break
                out[px++] = code
                old = code
                first = code
                continue
            }
            val inCode = code
            if (code > avail) break
            if (code == avail) {
                stack[top++] = first
                code = old
            }
            var guard = 0
            while (code >= clear) {
                if (code >= 4096 || top >= 4096 || ++guard > 4096) break@outer
                stack[top++] = suffix[code]
                code = prefix[code]
            }
            first = suffix[code]
            stack[top++] = first
            if (avail < 4096) {
                prefix[avail] = old
                suffix[avail] = first
                avail++
                if (avail and mask == 0 && avail < 4096) {
                    size++
                    mask = (1 shl size) - 1
                }
            }
            old = inCode
            while (top > 0 && px < total) out[px++] = stack[--top]
            top = 0
        }
    }

    class State(info: Info) {
        val canvas = IntArray(info.w * info.h)
        val prev = IntArray(info.w * info.h)
        val idx = IntArray(MAX_SIDE * MAX_SIDE)
    }

    /** Draws frame [i] onto [st].canvas (ARGB), handling the previous frame's disposal. Frames go in order. */
    fun render(b: ByteArray, info: Info, i: Int, st: State) {
        val c = st.canvas
        if (i == 0) java.util.Arrays.fill(c, 0)
        else {
            val p = info.frames[i - 1]
            if (p.dispose == 2) {
                for (y in p.y until p.y + p.h) java.util.Arrays.fill(c, y * info.w + p.x, y * info.w + p.x + p.w, 0)
            } else if (p.dispose == 3) System.arraycopy(st.prev, 0, c, 0, c.size)
        }
        val f = info.frames[i]
        if (f.dispose == 3) System.arraycopy(c, 0, st.prev, 0, c.size)
        indexes(b, f, st.idx)
        var src = 0
        val passes = if (f.interlace) intArrayOf(0, 8, 4, 8, 2, 4, 1, 2) else intArrayOf(0, 1)
        var pass = 0
        while (pass < passes.size) {
            var row = passes[pass]
            val step = passes[pass + 1]
            while (row < f.h) {
                val base = (f.y + row) * info.w + f.x
                for (x in 0 until f.w) {
                    val k = st.idx[src++]
                    if (k < 0 || k == f.trans || k >= f.tableSize) continue
                    val o = f.table + k * 3
                    if (o + 2 >= b.size) continue
                    c[base + x] = (0xff shl 24) or (u8(b, o) shl 16) or (u8(b, o + 1) shl 8) or u8(b, o + 2)
                }
                row += step
            }
            pass += 2
        }
    }

    /** The first frame as a picture of about [reqPx] (for avatars that don't move). */
    fun firstFrame(path: String, reqPx: Int): Bitmap? = try {
        val b = File(path).let { if (it.length() > MAX_BYTES) null else it.readBytes() } ?: null
        val info = b?.let { parse(it) }
        if (b == null || info == null) null else {
            val st = State(info)
            render(b, info, 0, st)
            val full = Bitmap.createBitmap(st.canvas, info.w, info.h, Bitmap.Config.ARGB_8888)
            val k = min(1f, reqPx.toFloat() / max(info.w, info.h))
            if (k < 1f) Bitmap.createScaledBitmap(full, max(1, (info.w * k).toInt()), max(1, (info.h * k).toInt()), true) else full
        }
    } catch (e: Throwable) {
        Watch.caught(e, "v21_Gif.kt:first")
        null
    }

    /** A GIF picked for a channel picture: checked and copied into the app; returns (path, null) or (null, error). */
    fun import(ctx: Context, uri: Uri): Pair<String?, String?> = try {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val k = input.read(buf)
                if (k < 0) break
                total += k
                if (total > MAX_BYTES) return Pair(null, "gif_too_big")
                out.write(buf, 0, k)
            }
            out.toByteArray()
        } ?: return Pair(null, "bad_gif")
        if (parse(bytes) == null) Pair(null, "bad_gif") else {
            val f = File(File(ctx.filesDir, "images").apply { mkdirs() }, java.util.UUID.randomUUID().toString() + ".gif")
            f.writeBytes(bytes)
            Pair(f.absolutePath, null)
        }
    } catch (e: Throwable) {
        Watch.caught(e, "v21_Gif.kt:import")
        Pair(null, "bad_gif")
    }
}

/** Plays a GIF on one shared background thread; [onFrame] gets each frame on the main thread. */
class GifPlayer(private val path: String, private val onFrame: (Bitmap) -> Unit) {
    companion object {
        private val thread = HandlerThread("passkal-gif").apply { start() }
        private val worker = Handler(thread.looper)
        private val main = Handler(Looper.getMainLooper())
    }

    @Volatile private var running = false
    private var bytes: ByteArray? = null
    private var info: GifCodec.Info? = null
    private var st: GifCodec.State? = null
    private var bufs: Array<Bitmap>? = null
    private var flip = 0
    private var index = 0
    private val token = Object()

    private val step: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            val b = bytes ?: return
            val inf = info ?: return
            val s = st ?: return
            val t0 = SystemClock.uptimeMillis()
            try {
                GifCodec.render(b, inf, index, s)
                val bm = bufs!![flip]
                bm.setPixels(s.canvas, 0, inf.w, 0, 0, inf.w, inf.h)
                flip = 1 - flip
                main.post { if (running) onFrame(bm) }
            } catch (e: Throwable) {
                Watch.caught(e, "v21_Gif.kt:play")
                running = false
                return
            }
            val d = inf.frames[index].delay.toLong()
            index = (index + 1) % inf.frames.size
            if (inf.frames.size > 1) worker.postAtTime(this, token, t0 + max(20L, d))
        }
    }

    fun start() {
        if (running) return
        running = true
        worker.post {
            if (bytes == null) {
                val b = try { File(path).takeIf { it.length() <= GifCodec.MAX_BYTES }?.readBytes() } catch (e: Throwable) { null }
                val inf = b?.let { GifCodec.parse(it) }
                if (b == null || inf == null) { running = false; return@post }
                bytes = b
                info = inf
                st = GifCodec.State(inf)
                bufs = arrayOf(Bitmap.createBitmap(inf.w, inf.h, Bitmap.Config.ARGB_8888), Bitmap.createBitmap(inf.w, inf.h, Bitmap.Config.ARGB_8888))
                index = 0
            }
            step.run()
        }
    }

    fun stop() {
        running = false
        worker.removeCallbacksAndMessages(token)
    }
}
