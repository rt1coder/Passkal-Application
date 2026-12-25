package com.Passkalchannel

import android.app.Dialog
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class VideoInfo(val durMs: Long, val w: Int, val h: Int, val rotation: Int, val bitrate: Int, val hasAudio: Boolean) {
    val shownW: Int get() = if (rotation == 90 || rotation == 270) h else w
    val shownH: Int get() = if (rotation == 90 || rotation == 270) w else h

    companion object {
        fun read(path: String): VideoInfo? = try {
            val r = MediaMetadataRetriever()
            r.setDataSource(path)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val br = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            val audio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            r.release()
            if (dur <= 0 || w <= 0 || h <= 0) null else VideoInfo(dur, w, h, rot, br, audio)
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Video.kt:info")
            null
        }

        private val frameLock = Any()

        /**
         * One picture from a video. One at a time in the whole app (the phone's video decoder is shared), and
         * already small on Android 8.1+ (a full 4K frame is ~33 MB).
         */
        fun frame(path: String, atMs: Long, side: Int): Bitmap? = synchronized(frameLock) {
            Watch.crumb("video: picture from file", true)
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(path)
                val b = if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, side, side)
                else r.getFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                b?.let {
                    val k = side.toFloat() / max(it.width, it.height)
                    if (k < 1f) Bitmap.createScaledBitmap(it, max(1, (it.width * k).toInt()), max(1, (it.height * k).toInt()), true) else it
                }
            } catch (e: Throwable) {
                null
            } finally {
                try { r.release() } catch (e: Throwable) {}
            }
        }

        fun thumb64(b: Bitmap?): String {
            if (b == null) return ""
            return try {
                val k = 40f / max(b.width, b.height)
                val small = Bitmap.createScaledBitmap(b, max(1, (b.width * k).toInt()), max(1, (b.height * k).toInt()), true)
                val out = ByteArrayOutputStream()
                small.compress(Bitmap.CompressFormat.JPEG, 50, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP).takeIf { it.length <= 3800 }.orEmpty()
            } catch (e: Throwable) {
                ""
            }
        }
    }
}

/**
 * v35: the kept part of a video. "r:x0,y0,x1,y1" is a free box (0..1, y going down, as the video is seen);
 * "orig", "1:1", "9:16", "16:9", "4:5" (+ zoom) are the older ready shapes, still read for queued videos.
 */
object VCrop {
    fun parse(c: String): FloatArray? {
        if (!c.startsWith("r:")) return null
        val v = c.substring(2).split(",").mapNotNull { it.trim().toFloatOrNull() }
        if (v.size != 4) return null
        val x0 = v[0].coerceIn(0f, 1f)
        val y0 = v[1].coerceIn(0f, 1f)
        val x1 = v[2].coerceIn(0f, 1f)
        val y1 = v[3].coerceIn(0f, 1f)
        if (x1 - x0 < 0.05f || y1 - y0 < 0.05f) return null
        return floatArrayOf(x0, y0, x1, y1)
    }

    fun str(r: FloatArray): String = "r:" + r.joinToString(",") { String.format(java.util.Locale.US, "%.4f", it) }

    /** u0, v0, u1, v1 (texture space, v going up) and the kept size before any zoom (shown pixels). */
    fun box(crop: String, zoom: Float, sw: Float, sh: Float): FloatArray {
        parse(crop)?.let { r -> return floatArrayOf(r[0], 1f - r[3], r[2], 1f - r[1], sw * (r[2] - r[0]), sh * (r[3] - r[1])) }
        var cw = sw
        var chh = sh
        when (crop) {
            "1:1" -> { val m = min(cw, chh); cw = m; chh = m }
            "9:16" -> if (cw * 16 > chh * 9) cw = chh * 9 / 16 else chh = cw * 16 / 9
            "16:9" -> if (cw * 9 > chh * 16) cw = chh * 16 / 9 else chh = cw * 9 / 16
            "4:5" -> if (cw * 5 > chh * 4) cw = chh * 4 / 5 else chh = cw * 5 / 4
        }
        val kw = cw
        val kh = chh
        val z = zoom.coerceIn(1f, 3f)
        cw /= z
        chh /= z
        val u0 = (sw - cw) / 2f / sw
        val v0 = (sh - chh) / 2f / sh
        return floatArrayOf(u0, v0, u0 + cw / sw, v0 + chh / sh, kw, kh)
    }

    /** The kept part as a box (0..1, y going down), for the crop frame. */
    fun rect(crop: String, zoom: Float, sw: Float, sh: Float): FloatArray {
        val b = box(crop, zoom, sw, sh)
        return floatArrayOf(b[0], 1f - b[3], b[2], 1f - b[1])
    }
}

class VideoEdits(
    var startMs: Long = 0L,
    var endMs: Long = 0L,
    var crop: String = "orig",
    var mute: Boolean = false,
    var bright: Float = 0f,
    var contrast: Float = 1f,
    var sat: Float = 1f,
    var zoom: Float = 1f,
    var fx: FxState = FxState(),
    var overlay: String = "",
) {
    fun lenMs() = (endMs - startMs).coerceAtLeast(0)

    fun toJson(): JSONObject = JSONObject().put("s", startMs).put("e", endMs).put("c", crop).put("m", mute)
        .put("b", bright.toDouble()).put("k", contrast.toDouble()).put("t", sat.toDouble()).put("z", zoom.toDouble())
        .put("fx", fx.toJson()).put("ov", overlay)

    companion object {
        fun from(o: JSONObject) = VideoEdits(o.optLong("s"), o.optLong("e"), o.optString("c", "orig"), o.optBoolean("m"),
            o.optDouble("b", 0.0).toFloat(), o.optDouble("k", 1.0).toFloat(), o.optDouble("t", 1.0).toFloat(), o.optDouble("z", 1.0).toFloat(),
            FxState.from(o.optJSONObject("fx")), o.optString("ov"))
    }
}

object VideoPlan {
    const val MAX_SEC = 20 * 60
    const val MAX_BYTES = 240L * 1024 * 1024

    class Out(val w: Int, val h: Int, val vbit: Int, val abit: Int)

    fun plan(info: VideoInfo, e: VideoEdits): Out {
        val box = VCrop.box(e.crop, e.zoom, info.shownW.toFloat(), info.shownH.toFloat())
        val cw = max(16, box[4].roundToInt())
        val ch = max(16, box[5].roundToInt())
        val sec = max(1L, e.lenMs() / 1000)
        val longSide = when {
            sec > 10 * 60 -> 854
            sec > 4 * 60 -> 1080
            else -> 1280
        }
        val k = min(1f, longSide.toFloat() / max(cw, ch))
        val w = align((cw * k).roundToInt())
        val h = align((ch * k).roundToInt())
        val pixels = w.toLong() * h
        val want0 = when {
            pixels >= 900_000 -> 2_400_000
            pixels >= 400_000 -> 1_500_000
            else -> 900_000
        }
        val abit = if (e.mute) 0 else 96_000
        val want = if (sec > 120) min(want0, 1_600_000) else want0
        val budget = ((MAX_BYTES * 8) / sec).toInt() - abit
        val vbit = min(want, max(250_000, budget))
        return Out(w, h, vbit, abit)
    }

    /** Many hardware encoders only work right with sizes that are multiples of 16. */
    private fun align(v: Int) = max(16, ((v + 8) / 16) * 16)
}

/**
 * Re-encodes a picked video: decode -> OpenGL (crop, zoom, adjustments, drawn layer) -> H.264 encoder, with the
 * sound copied in step with the picture. The decoder is told not to rotate (rotation-degrees = 0): the rotation is
 * done here, once, the same way on every Android version. The old version rotated twice and drew upside down.
 */
class GlTranscoder(
    private val src: String,
    private val dst: File,
    private val info: VideoInfo,
    private val e: VideoEdits,
    private val overlay: Bitmap?,
    private val encoderName: String? = null,
) {
    @Volatile var cancelled = false

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var ovProgram = 0
    private var oesTex = 0
    private var ovTex = 0
    private var lutTex = 0
    private val lock = Object()
    private var frameReady = false
    private val uni = FxUniforms(e.fx, e.bright, e.contrast, e.sat)

    private val ovsh = "attribute vec4 aPos;attribute vec2 aTex;varying vec2 vTex;void main(){gl_Position=aPos;vTex=aTex;}"
    private val ofsh = "precision mediump float;varying vec2 vTex;uniform sampler2D sTex;void main(){gl_FragColor=texture2D(sTex,vTex);}"

    fun run(progress: (Float) -> Unit): Boolean {
        val plan = VideoPlan.plan(info, e)
        val ex = MediaExtractor()
        var ax: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var st: SurfaceTexture? = null
        var decSurface: Surface? = null
        var encSurface: Surface? = null
        val ht = HandlerThread("passkal-gl").apply { start() }
        var ok = false
        try {
            ex.setDataSource(src)
            var vIdx = -1
            for (i in 0 until ex.trackCount) if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) { vIdx = i; break }
            if (vIdx < 0) return false
            ex.selectTrack(vIdx)
            val inFmt = ex.getTrackFormat(vIdx)
            inFmt.setInteger("rotation-degrees", 0)
            val fps = (if (inFmt.containsKey(MediaFormat.KEY_FRAME_RATE)) try { inFmt.getInteger(MediaFormat.KEY_FRAME_RATE) } catch (t: Throwable) { 30 } else 30).coerceIn(15, 30)
            val outFmt = MediaFormat.createVideoFormat("video/avc", plan.w, plan.h)
            outFmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            outFmt.setInteger(MediaFormat.KEY_BIT_RATE, plan.vbit)
            outFmt.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            outFmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            encoder = if (encoderName != null) MediaCodec.createByCodecName(encoderName) else MediaCodec.createEncoderByType("video/avc")
            encoder.configure(outFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encSurface = encoder.createInputSurface()
            encoder.start()
            setupEgl(encSurface)
            setupGl()
            st = SurfaceTexture(oesTex)
            st.setOnFrameAvailableListener({
                synchronized(lock) {
                    frameReady = true
                    lock.notifyAll()
                }
            }, Handler(ht.looper))
            decSurface = Surface(st)
            decoder = MediaCodec.createDecoderByType(inFmt.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(inFmt, decSurface, null, 0)
            decoder.start()
            muxer = MediaMuxer(dst.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val startUs = e.startMs * 1000
            var lastSyncUs = Long.MIN_VALUE / 2
            val endUs = (if (e.endMs > 0) e.endMs else info.durMs) * 1000
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val info2 = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decodeDone = false
            var encodeDone = false
            var vTrack = -1
            var muxStarted = false
            var aTrack = -1
            var aDone = true
            val aBuf = ByteBuffer.allocateDirect(512 * 1024)
            val aInfo = MediaCodec.BufferInfo()
            var audioFmt: MediaFormat? = null
            if (!e.mute && info.hasAudio) {
                val x = MediaExtractor()
                x.setDataSource(src)
                for (i in 0 until x.trackCount) {
                    val f = x.getTrackFormat(i)
                    if (f.getString(MediaFormat.KEY_MIME) == "audio/mp4a-latm") { x.selectTrack(i); audioFmt = f; break }
                }
                if (audioFmt != null) {
                    x.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    ax = x
                    aDone = false
                } else x.release()
            }
            fun pumpAudio(untilUs: Long) {
                val x = ax ?: return
                val m = muxer ?: return
                while (!aDone && aTrack >= 0) {
                    val t = x.sampleTime
                    if (t < 0 || t > endUs) { aDone = true; break }
                    if (t - startUs > untilUs) break
                    val n = x.readSampleData(aBuf, 0)
                    if (n < 0) { aDone = true; break }
                    if (t >= startUs) {
                        aInfo.set(0, n, t - startUs, if (x.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        m.writeSampleData(aTrack, aBuf, aInfo)
                    }
                    x.advance()
                }
            }
            val stM = FloatArray(16)
            val tex = texCoords()
            val texelW = 1f / max(1, info.w)
            val texelH = 1f / max(1, info.h)
            while (!encodeDone) {
                if (cancelled) return false
                if (!inputDone) {
                    val ib = decoder.dequeueInputBuffer(5000)
                    if (ib >= 0) {
                        val buf = decoder.getInputBuffer(ib)!!
                        val n = ex.readSampleData(buf, 0)
                        val t = ex.sampleTime
                        if (n < 0 || t > endUs) {
                            decoder.queueInputBuffer(ib, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(ib, 0, n, t, 0)
                            ex.advance()
                        }
                    }
                }
                if (!decodeDone) {
                    val ob = decoder.dequeueOutputBuffer(info2, 5000)
                    if (ob >= 0) {
                        val eos = info2.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        val show = info2.size > 0 && info2.presentationTimeUs >= startUs && info2.presentationTimeUs <= endUs
                        decoder.releaseOutputBuffer(ob, show)
                        if (show) {
                            if (info2.presentationTimeUs - lastSyncUs >= 1_000_000L) {
                                lastSyncUs = info2.presentationTimeUs
                                try { encoder.setParameters(android.os.Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) } catch (t: Throwable) {}
                            }
                            awaitFrame()
                            st.updateTexImage()
                            st.getTransformMatrix(stM)
                            draw(stM, tex, plan.w, plan.h, texelW, texelH, (info2.presentationTimeUs % 10_000_000L) / 1_000_000f)
                            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, (info2.presentationTimeUs - startUs) * 1000)
                            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                            progress(((info2.presentationTimeUs - startUs).toFloat() / max(1L, endUs - startUs)).coerceIn(0f, 0.97f))
                        }
                        if (eos) {
                            decodeDone = true
                            encoder.signalEndOfInputStream()
                        }
                    }
                }
                while (true) {
                    val eb = encoder.dequeueOutputBuffer(encInfo, if (decodeDone) 10000 else 0)
                    if (eb == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (eb == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        vTrack = muxer.addTrack(encoder.outputFormat)
                        if (audioFmt != null) aTrack = muxer.addTrack(audioFmt)
                        muxer.start()
                        muxStarted = true
                        continue
                    }
                    if (eb < 0) continue
                    val data = encoder.getOutputBuffer(eb)!!
                    if (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) encInfo.size = 0
                    if (encInfo.size > 0 && muxStarted) {
                        data.position(encInfo.offset)
                        data.limit(encInfo.offset + encInfo.size)
                        muxer.writeSampleData(vTrack, data, encInfo)
                        pumpAudio(encInfo.presentationTimeUs + 300_000)
                    }
                    encoder.releaseOutputBuffer(eb, false)
                    if (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        encodeDone = true
                        break
                    }
                }
            }
            if (muxStarted) pumpAudio(Long.MAX_VALUE / 4)
            progress(1f)
            ok = muxStarted
        } catch (t: Throwable) {
            Watch.caught(t, "v20_Video.kt:transcode")
            ok = false
        } finally {
            try { decoder?.stop() } catch (t: Throwable) {}
            try { decoder?.release() } catch (t: Throwable) {}
            try { encoder?.stop() } catch (t: Throwable) {}
            try { encoder?.release() } catch (t: Throwable) {}
            try { muxer?.stop() } catch (t: Throwable) { ok = false }
            try { muxer?.release() } catch (t: Throwable) {}
            try { ex.release() } catch (t: Throwable) {}
            try { ax?.release() } catch (t: Throwable) {}
            try { decSurface?.release() } catch (t: Throwable) {}
            try { st?.release() } catch (t: Throwable) {}
            releaseEgl()
            try { encSurface?.release() } catch (t: Throwable) {}
            ht.quitSafely()
        }
        if (!ok) dst.delete()
        return ok && dst.length() > 0
    }

    private fun awaitFrame() {
        synchronized(lock) {
            var waited = 0
            while (!frameReady && waited < 2500) {
                lock.wait(25)
                waited += 25
            }
            frameReady = false
        }
    }

    /**
     * Texture coordinates for the 4 corners of the output (bottom-left, bottom-right, top-left, top-right).
     * (u, v) is a point of the picture as it should be seen (v going up), after crop and zoom; it is turned into
     * a point of the stored frame by undoing the rotation. The SurfaceTexture matrix then handles the rest.
     */
    private fun texCoords(): FloatArray {
        val b = VCrop.box(e.crop, e.zoom, info.shownW.toFloat(), info.shownH.toFloat())
        val u0 = b[0]
        val v0 = b[1]
        val u1 = b[2]
        val v1 = b[3]
        val corners = arrayOf(floatArrayOf(u0, v0), floatArrayOf(u1, v0), floatArrayOf(u0, v1), floatArrayOf(u1, v1))
        val out = FloatArray(16)
        corners.forEachIndexed { i, c ->
            val u = c[0]
            val v = c[1]
            val (s, t) = when ((info.rotation % 360 + 360) % 360) {
                90 -> Pair(1f - v, u)
                180 -> Pair(1f - u, 1f - v)
                270 -> Pair(v, 1f - u)
                else -> Pair(u, v)
            }
            out[i * 4] = s
            out[i * 4 + 1] = t
            out[i * 4 + 2] = 0f
            out[i * 4 + 3] = 1f
        }
        return out
    }

    private fun fb(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

    private fun draw(stM: FloatArray, tex: FloatArray, w: Int, h: Int, texelW: Float, texelH: Float, time: Float) {
        GLES20.glViewport(0, 0, w, h)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        val pos = fb(floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 0f, 1f, -1f, 1f, 0f, 1f, 1f, 1f, 0f, 1f))
        val aPos = GLES20.glGetAttribLocation(program, "aPos")
        val aTex = GLES20.glGetAttribLocation(program, "aTex")
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 4, GLES20.GL_FLOAT, false, 16, pos)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glVertexAttribPointer(aTex, 4, GLES20.GL_FLOAT, false, 16, fb(tex))
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uST"), 1, false, stM, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        FxShader.bind(program, uni, lutTex, texelW, texelH, time)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        if (ovTex != 0) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glUseProgram(ovProgram)
            val p = fb(floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 0f, 1f, -1f, 1f, 0f, 1f, 1f, 1f, 0f, 1f))
            val t = fb(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))
            val wp = GLES20.glGetAttribLocation(ovProgram, "aPos")
            val wt = GLES20.glGetAttribLocation(ovProgram, "aTex")
            GLES20.glEnableVertexAttribArray(wp)
            GLES20.glVertexAttribPointer(wp, 4, GLES20.GL_FLOAT, false, 16, p)
            GLES20.glEnableVertexAttribArray(wt)
            GLES20.glVertexAttribPointer(wt, 2, GLES20.GL_FLOAT, false, 8, t)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ovTex)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(ovProgram, "sTex"), 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    private fun setupEgl(surface: Surface) {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        EGL14.eglInitialize(eglDisplay, ver, 0, ver, 1)
        val attrs = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142, 1, EGL14.EGL_NONE)
        val configs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, attrs, 0, configs, 0, 1, num, 0)
        eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
    }

    private fun releaseEgl() {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(eglDisplay, eglSurface)
        EGL14.eglDestroyContext(eglDisplay, eglContext)
        EGL14.eglReleaseThread()
        EGL14.eglTerminate(eglDisplay)
        eglDisplay = EGL14.EGL_NO_DISPLAY
    }

    private fun shader(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val okc = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, okc, 0)
        if (okc[0] == 0) Watch.warn("gl_shader", GLES20.glGetShaderInfoLog(s).take(160))
        return s
    }

    private fun link(v: String, f: String): Int {
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, v))
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, f))
        GLES20.glLinkProgram(p)
        return p
    }

    private fun setupGl() {
        program = link(FxShader.VERTEX, FxShader.FRAG_OES)
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        oesTex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        lutTex = FxShader.lutTexture(e.fx)
        if (overlay != null) {
            ovProgram = link(ovsh, ofsh)
            GLES20.glGenTextures(1, t, 0)
            ovTex = t[0]
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ovTex)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, overlay, 0)
        }
    }

    companion object {
        /** A software H.264 encoder, used for a second try when the phone's own encoder makes a broken file. */
        fun softwareEncoder(): String? = try {
            android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).codecInfos.firstOrNull { c ->
                c.isEncoder && c.supportedTypes.any { it.equals("video/avc", true) } && (c.name.startsWith("c2.android.") || c.name.startsWith("OMX.google."))
            }?.name
        } catch (t: Throwable) {
            null
        }
    }
}

object Faststart {
    private fun u32(b: ByteArray, o: Int): Long = ((b[o].toLong() and 0xff) shl 24) or ((b[o + 1].toLong() and 0xff) shl 16) or ((b[o + 2].toLong() and 0xff) shl 8) or (b[o + 3].toLong() and 0xff)
    private fun put32(b: ByteArray, o: Int, v: Long) {
        b[o] = (v shr 24).toByte(); b[o + 1] = (v shr 16).toByte(); b[o + 2] = (v shr 8).toByte(); b[o + 3] = v.toByte()
    }

    fun apply(file: File): Boolean {
        val raf = RandomAccessFile(file, "r")
        val atoms = ArrayList<Triple<String, Long, Long>>()
        try {
            var pos = 0L
            val len = raf.length()
            val head = ByteArray(16)
            while (pos + 8 <= len) {
                raf.seek(pos)
                raf.readFully(head, 0, 8)
                var size = u32(head, 0)
                val type = String(head, 4, 4, Charsets.ISO_8859_1)
                if (size == 1L) {
                    raf.readFully(head, 8, 8)
                    size = 0
                    for (i in 8 until 16) size = (size shl 8) or (head[i].toLong() and 0xff)
                } else if (size == 0L) size = len - pos
                if (size < 8) return false
                atoms.add(Triple(type, pos, size))
                pos += size
            }
            val moov = atoms.firstOrNull { it.first == "moov" } ?: return false
            val mdat = atoms.firstOrNull { it.first == "mdat" } ?: return false
            if (moov.second < mdat.second) return true
            if (moov.third > 64L * 1024 * 1024) return false
            val keep = atoms.filter { it.first != "moov" && it.first != "free" && it.first != "skip" }
            var newMdat = moov.third
            for (a in keep) {
                if (a === mdat) break
                newMdat += a.third
            }
            val shift = newMdat - mdat.second
            val m = ByteArray(moov.third.toInt())
            raf.seek(moov.second)
            raf.readFully(m)
            if (!patch(m, 8, m.size, shift)) return false
            val out = File(file.parentFile, file.name + ".fs")
            out.outputStream().buffered(1 shl 16).use { o ->
                val buf = ByteArray(1 shl 16)
                for (a in keep) {
                    if (a === mdat) o.write(m)
                    raf.seek(a.second)
                    var left = a.third
                    while (left > 0) {
                        val n = raf.read(buf, 0, min(buf.size.toLong(), left).toInt())
                        if (n <= 0) break
                        o.write(buf, 0, n)
                        left -= n
                    }
                }
            }
            if (!playable(out)) {
                out.delete()
                Watch.warn("faststart", "check_failed")
                return false
            }
            raf.close()
            if (!out.renameTo(file)) {
                out.delete()
                return false
            }
            return true
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Video.kt:faststart")
            return false
        } finally {
            try { raf.close() } catch (e: Throwable) {}
        }
    }

    private val containers = setOf("moov", "trak", "mdia", "minf", "stbl", "edts", "dinf", "udta", "mvex")

    fun playable(f: File): Boolean {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(f.absolutePath)
            var ok = ex.trackCount > 0
            val buf = ByteBuffer.allocate(4 * 1024 * 1024)
            for (i in 0 until ex.trackCount) {
                ex.selectTrack(i)
                var n = 0
                while (n < 3 && ex.readSampleData(buf, 0) >= 0) { n++; ex.advance() }
                ex.unselectTrack(i)
                if (n == 0) ok = false
            }
            ok
        } catch (e: Throwable) {
            false
        } finally {
            ex.release()
        }
    }

    /** Really decodes pictures at the start, the middle and near the end (reading samples alone isn't enough). */
    fun decodes(f: File, lenMs: Long): Boolean {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(f.absolutePath)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (dur <= 0 || (lenMs > 3000 && dur < lenMs / 2)) return false
            listOf(0L, dur / 2, max(0L, dur - 600)).all { t ->
                val b = r.getFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                (b != null && b.width > 0).also { b?.recycle() }
            }
        } catch (t: Throwable) {
            false
        } finally {
            try { r.release() } catch (t: Throwable) {}
        }
    }

    private fun patch(b: ByteArray, from: Int, to: Int, shift: Long): Boolean {
        var o = from
        while (o + 8 <= to) {
            val size = u32(b, o).toInt()
            if (size < 8 || o + size > to) return false
            val type = String(b, o + 4, 4, Charsets.ISO_8859_1)
            when {
                type in containers -> if (!patch(b, o + 8, o + size, shift)) return false
                type == "stco" -> {
                    val n = u32(b, o + 12).toInt()
                    for (i in 0 until n) {
                        val p = o + 16 + i * 4
                        put32(b, p, u32(b, p) + shift)
                    }
                }
                type == "co64" -> {
                    val n = u32(b, o + 12).toInt()
                    for (i in 0 until n) {
                        val p = o + 16 + i * 8
                        var v = 0L
                        for (k in 0 until 8) v = (v shl 8) or (b[p + k].toLong() and 0xff)
                        v += shift
                        for (k in 7 downTo 0) { b[p + k] = v.toByte(); v = v shr 8 }
                    }
                }
            }
            o += size
        }
        return true
    }
}

class VideoJob(
    val key: String,
    val channel: Long,
    val src: String,
    val caption: String,
    val edits: VideoEdits,
    var out: String = "",
    var thumb: String = "",
    var id: String = "",
    var parts: JSONArray = JSONArray(),
    var stage: Int = 0,
    var size: Long = 0,
    var durSec: Int = 0,
    var w: Int = 0,
    var h: Int = 0,
    /** Part of an album (its key): when ready it is handed to the album instead of posted alone. */
    var album: String = "",
    /** v34: a round video message (cut square, shown in a circle). */
    var round: Boolean = false,
    /** v48: why it stopped (it stays on the phone, ready to send again with one tap), or "" while it is going. */
    var failed: String = "",
    /** v48: send the words without their formatting (after the server refused the formatting). */
    var plain: Boolean = false,
    /** v48: a sent video post that this video replaces (its id), or 0 for a new post. */
    var replace: Long = 0,
    /** v48: posted by the server at this time (millis) instead of now; 0 = now. */
    var sched: Long = 0,
) {
    /** v48: when the sending began (a half-sent video older than a day starts again, as the server forgets it). */
    var upAt: Long = 0L

    fun toJson(): JSONObject = JSONObject().put("k", key).put("c", channel).put("src", src).put("cap", caption).put("ed", edits.toJson())
        .put("out", out).put("th", thumb).put("id", id).put("parts", parts).put("st", stage).put("sz", size).put("d", durSec).put("w", w).put("h", h).put("al", album).put("rd", round).put("fl", failed).put("pl", plain).put("rp", replace).put("ua", upAt).put("sc", sched)

    companion object {
        fun from(o: JSONObject) = VideoJob(o.optString("k"), o.optLong("c"), o.optString("src"), o.optString("cap"), VideoEdits.from(o.optJSONObject("ed") ?: JSONObject()),
            o.optString("out"), o.optString("th"), o.optString("id"), o.optJSONArray("parts") ?: JSONArray(), o.optInt("st"), o.optLong("sz"), o.optInt("d"), o.optInt("w"), o.optInt("h"), o.optString("al"), o.optBoolean("rd"), o.optString("fl"), o.optBoolean("pl"), o.optLong("rp"), o.optLong("sc")).also { it.upAt = o.optLong("ua") }
    }
}

object VideoQueue {
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val jobs = ArrayList<VideoJob>()
    private var loaded = false
    @Volatile private var running = false

    /** A video is being made smaller / sent: the chat's moving previews wait (they share the decoder). */
    val busy: Boolean get() = running
    private val progress = HashMap<String, Pair<Float, String>>()
    private val dead = java.util.Collections.synchronizedSet(HashSet<String>())
    private val listeners = ArrayList<java.lang.ref.WeakReference<(String) -> Unit>>()
    var onPosted: ((VideoJob, Post) -> Unit)? = null
    var onFailed: ((VideoJob, String) -> Unit)? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("passkal_v20_videos_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)

    fun listen(f: (String) -> Unit) {
        listeners.removeAll { it.get() == null }
        listeners.add(java.lang.ref.WeakReference(f))
    }

    private fun emit(k: String) = main.post { listeners.toList().forEach { it.get()?.invoke(k) } }

    fun state(k: String): Pair<Float, String>? = progress[k]

    fun pendingFor(ctx: Context, channel: Long): List<VideoJob> {
        load(ctx)
        // Videos for a message or a story are not channel posts (they never show in the channel's list).
        return jobs.filter { it.channel == channel && !MediaTargets.isMine(it.album) }
    }

    private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val arr = JSONArray(prefs(ctx).getString("q", "[]") ?: "[]")
            for (i in 0 until arr.length()) jobs.add(VideoJob.from(arr.getJSONObject(i)))
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Video.kt:load")
        }
    }

    private fun save(ctx: Context) {
        val arr = JSONArray()
        synchronized(jobs) { jobs.forEach { arr.put(it.toJson()) } }
        prefs(ctx).edit().putString("q", arr.toString()).apply()
    }

    fun add(ctx: Context, job: VideoJob) {
        val app = ctx.applicationContext
        load(app)
        synchronized(jobs) { jobs.add(job) }
        save(app)
        kick(app)
    }

    fun resume(ctx: Context) {
        val app = ctx.applicationContext
        load(app)
        if (jobs.isNotEmpty()) kick(app)
    }

    fun cancel(ctx: Context, key: String) {
        val app = ctx.applicationContext
        val j = synchronized(jobs) { jobs.firstOrNull { it.key == key } } ?: return
        dead.add(key)
        synchronized(jobs) { jobs.remove(j) }
        save(app)
        if (j.id.isNotEmpty()) Api.call(app, "POST", "/v1/video/abort", JSONObject().put("id", j.id)) { }
        File(j.out).takeIf { j.out.isNotEmpty() }?.delete()
        progress.remove(key)
        emit(key)
        if (j.album.isNotEmpty()) { if (MediaTargets.isMine(j.album)) MediaTargets.videoGone(app, j.album) else AlbumQueue.videoGone(app, j.album, key) }
    }

    /** A job that stopped (see [VideoJob.failed]) goes on from where it was; a refused format is sent as plain words. */
    fun retry(ctx: Context, key: String) {
        val app = ctx.applicationContext
        load(app)
        val j = synchronized(jobs) { jobs.firstOrNull { it.key == key } } ?: return
        if (j.failed.isEmpty()) return
        if (j.failed in setOf("bad_link", "bad_format", "bad_text")) j.plain = true
        j.failed = ""
        save(app)
        progress[key] = Pair(0f, Tx6.videoWaiting)
        emit(key)
        kick(app)
    }

    fun busy(): Boolean = running || synchronized(jobs) { jobs.any { it.failed.isEmpty() } }

    private fun kick(app: Context) {
        if (running) return
        // One video at a time, in the order they were sent: the next one starts only when this one is done.
        val next = synchronized(jobs) { jobs.firstOrNull { it.failed.isEmpty() } }
        if (next == null) {
            V48UploadService.sync(app)
            return
        }
        running = true
        V48UploadService.sync(app)
        pool.execute {
            val r = try { work(app, next) } catch (e: Throwable) { Watch.caught(e, "v20_Video.kt:work"); "network" }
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
                        // Still this video's turn while it waits: nothing else starts meanwhile.
                        running = true
                        main.postDelayed({ running = false; kick(app) }, 15_000)
                    }
                    else -> {
                        // v48: the video stays on the phone (made smaller, or already up), so a tap sends it again:
                        // nothing is picked, made or uploaded twice. Only a file that can never work is let go.
                        val here = if (next.stage >= 1) next.out.isNotEmpty() && File(next.out).exists() else File(next.src).exists()
                        val never = r in setOf("bad_media", "video_too_long", "too_big", "video_process", "banned", "channel_banned", "not_found")
                        if (here && !never && next.album.isEmpty()) {
                            next.failed = r
                            save(app)
                            progress.remove(next.key)
                        } else {
                            synchronized(jobs) { jobs.remove(next) }
                            save(app)
                            progress.remove(next.key)
                        }
                        emit(next.key)
                        onFailed?.invoke(next, r)
                    }
                }
                if (r == null || (r != "retry")) kick(app)
            }
        }
    }

    private fun set(k: String, f: Float, label: String) {
        if (k in dead) return
        progress[k] = Pair(f, label)
        emit(k)
    }

    private fun work(app: Context, j: VideoJob): String? {
        if (j.stage == 0) {
            val info = VideoInfo.read(j.src) ?: return "bad_media"
            if (j.edits.endMs <= 0) j.edits.endMs = info.durMs
            if (j.edits.lenMs() / 1000 > VideoPlan.MAX_SEC) return "video_too_long"
            val out = File(File(app.filesDir, "outbox").apply { mkdirs() }, j.key + ".mp4")
            val plan = VideoPlan.plan(info, j.edits)
            set(j.key, 0f, Tx6.videoPreparing)
            val layer = j.edits.overlay.takeIf { it.isNotEmpty() }?.let { p -> try { android.graphics.BitmapFactory.decodeFile(p) } catch (t: Throwable) { null } }
            var made = false
            Watch.crumb("video: making smaller", true)
            InlineVideo.stopSoon()
            for (enc in listOf<String?>(null) + listOfNotNull(GlTranscoder.softwareEncoder())) {
                if (made) break
                out.delete()
                val ok = GlTranscoder(j.src, out, info, j.edits, layer, enc).run { f -> set(j.key, f * 0.3f, Tx6.videoPreparing) }
                if (!ok) { Watch.warn("video_out", "encode_failed/" + (enc ?: "hw")); continue }
                Faststart.apply(out)
                if (Faststart.playable(out) && Faststart.decodes(out, j.edits.lenMs())) made = true
                else Watch.warn("video_out", "unplayable/" + (enc ?: "hw"))
            }
            if (j.key in dead) {
                out.delete()
                return "cancelled"
            }
            if (!made) {
                out.delete()
                return "video_process"
            }
            val shown = VideoInfo.read(out.absolutePath)
            j.out = out.absolutePath
            j.size = out.length()
            j.durSec = max(1, ((shown?.durMs ?: j.edits.lenMs()) / 1000).toInt())
            j.w = shown?.shownW ?: plan.w
            j.h = shown?.shownH ?: plan.h
            j.thumb = VideoInfo.thumb64(VideoInfo.frame(out.absolutePath, 0, 320))
            j.stage = 1
            save(app)
        }
        if (j.key in dead) return "cancelled"
        if (j.stage == 1) {
            if (j.size > VideoPlan.MAX_BYTES + 16L * 1024 * 1024) return "too_big"
            val r = Api.callSync(app, "/v1/video/start", JSONObject().put("size", j.size).put("dur", j.durSec).put("w", j.w).put("h", j.h).put("round", j.round && j.w == j.h))
            if (r.second == "video_busy" || r.second == "network") return "retry"
            val d = r.first ?: return r.second ?: "network"
            Watch.crumb("video: sending")
            j.id = d.optString("id")
            j.parts = JSONArray()
            j.upAt = System.currentTimeMillis()
            j.stage = 2
            save(app)
        }
        if (j.stage == 2 && j.parts.length() > 0 && j.upAt > 0 && System.currentTimeMillis() - j.upAt > 20L * 3600 * 1000) {
            // The server forgets a half-sent video after a day: start the sending over (the made file is kept).
            j.parts = JSONArray()
            j.id = ""
            j.stage = 1
            save(app)
            return "retry"
        }
        if (j.stage == 2) {
            val part = 8L * 1024 * 1024
            val count = ((j.size + part - 1) / part).toInt()
            val f = File(j.out)
            if (!f.exists()) return "bad_media"
            val done = HashSet<Int>()
            for (i in 0 until j.parts.length()) done.add(j.parts.getJSONObject(i).optInt("n"))
            var doneBytes = 0L
            for (n in done) doneBytes += min(part, j.size - (n - 1) * part)
            val sentBy = java.util.concurrent.ConcurrentHashMap<Int, Long>()
            val failedPart = java.util.concurrent.atomic.AtomicBoolean(false)
            val gate = java.util.concurrent.Semaphore(3)
            val workers = java.util.concurrent.Executors.newFixedThreadPool(3)
            val tasks = ArrayList<java.util.concurrent.Future<*>>()
            fun shown() {
                val total = (doneBytes + sentBy.values.sum()).toFloat() / j.size
                set(j.key, 0.3f + 0.7f * total.coerceIn(0f, 1f), String.format(Locale.US, "%.1f / %.1f MB", (doneBytes + sentBy.values.sum()) / 1048576f, j.size / 1048576f))
            }
            try {
                for (n in 1..count) {
                    if (n in done) continue
                    tasks.add(workers.submit {
                        gate.acquire()
                        try {
                            if (j.key in dead || failedPart.get()) return@submit
                            val off = (n - 1) * part
                            val len = min(part, j.size - off).toInt()
                            val bytes = ByteArray(len)
                            RandomAccessFile(f, "r").use { it.seek(off); it.readFully(bytes) }
                            var etag: String? = null
                            var tries = 0
                            while (etag == null && tries < 6 && j.key !in dead && !failedPart.get()) {
                                etag = Api.uploadPart(app, j.id, n, bytes) { sent ->
                                    sentBy[n] = sent
                                    shown()
                                }
                                if (etag == null) {
                                    sentBy[n] = 0L
                                    tries++
                                    Thread.sleep(min(30_000L, 2000L * tries * tries))
                                }
                            }
                            if (etag == null) {
                                failedPart.set(true)
                            } else {
                                synchronized(j.parts) { j.parts.put(JSONObject().put("n", n).put("etag", etag)) }
                                sentBy[n] = len.toLong()
                                synchronized(j.parts) { save(app) }
                            }
                        } finally {
                            gate.release()
                        }
                    })
                }
                for (t in tasks) t.get()
            } finally {
                workers.shutdownNow()
            }
            if (j.key in dead) return "cancelled"
            if (failedPart.get() || j.parts.length() < count) return "retry"
            val r = Api.callSync(app, "/v1/video/finish", JSONObject().put("id", j.id).put("parts", j.parts))
            if (r.first == null && r.second == "network") return "retry"
            if (r.first == null && r.second != "already_done") return r.second ?: "network"
            j.stage = 3
            save(app)
        }
        if (j.key in dead) return "cancelled"
        if (j.stage == 3 && j.album.isNotEmpty()) {
            // Part of an album: the album posts it with the others.
            try { File(j.out).copyTo(MediaFiles.target(app, j.id, "video", "video.mp4"), overwrite = true) } catch (e: Throwable) {}
            File(j.out).delete()
            synchronized(jobs) { jobs.remove(j) }
            save(app)
            progress.remove(j.key)
            emit(j.key)
            main.post { if (MediaTargets.isMine(j.album)) MediaTargets.videoReady(app, j.album, j.id, j.thumb) else AlbumQueue.videoReady(app, j.album, j.key, j.id, j.thumb) }
            return null
        }
        if (j.stage == 3 && j.sched > 0L) {
            val lock = Object()
            var res: Pair<Boolean, String?>? = null
            main.post {
                val cap = if (j.plain) RichCap.text(j.caption) else j.caption
                Sched.post(app, j.channel, cap, JSONObject().put("id", j.id).put("thumb", j.thumb), j.sched) { ok, err ->
                    synchronized(lock) { res = Pair(ok, err); lock.notifyAll() }
                }
            }
            synchronized(lock) { while (res == null) lock.wait(500) }
            if (res!!.first != true) return if (res!!.second == "network") "retry" else res!!.second
            File(j.out).delete()
            synchronized(jobs) { jobs.remove(j) }
            save(app)
            progress.remove(j.key)
            emit(j.key)
            return null
        }
        if (j.stage == 3) {
            val ch = Demo.find(j.channel) ?: return "not_found"
            val lock = Object()
            var res: Pair<Post?, String?>? = null
            main.post {
                val cap = if (j.plain) RichCap.text(j.caption) else j.caption
                val finish = { p: Post?, err: String? ->
                    synchronized(lock) {
                        res = Pair(p, err)
                        lock.notifyAll()
                    }
                }
                // v48: a video sent in place of the one in a sent post (the post keeps its place).
                Cloud.postVideo(app, ch, j.id, j.thumb, cap, finish)
            }
            synchronized(lock) { while (res == null) lock.wait(500) }
            val p = res!!.first ?: return if (res!!.second == "network") "retry" else res!!.second
            try { File(j.out).copyTo(MediaFiles.target(app, j.id, "video", "video.mp4"), overwrite = true) } catch (e: Throwable) {}
            File(j.out).delete()
            synchronized(jobs) { jobs.remove(j) }
            save(app)
            progress.remove(j.key)
            emit(j.key)
            main.post { onPosted?.invoke(j, p) }
        }
        return null
    }
}

object VideoUrls {
    private val cache = HashMap<String, Pair<String, Long>>()

    fun get(ctx: Context, id: String, done: (String?) -> Unit) {
        cache[id]?.let { if (it.second > System.currentTimeMillis() / 1000 + 120) return done(it.first) }
        Api.call(ctx, "POST", "/v1/media/url", JSONObject().put("id", id)) { r ->
            val u = r.data?.optString("url")
            if (r.ok && !u.isNullOrEmpty()) {
                cache[id] = Pair(u, r.data.optLong("exp"))
                done(u)
            } else done(null)
        }
    }
}

/**
 * Downloads a video to its local file (MediaFiles: "<id>/video.mp4"), resuming a cut download with a Range
 * request. Used by the play/download button of the bubble, like Telegram: arrow = not here, ring = coming, play = here.
 */
object VideoGet {
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private val running = HashMap<String, Float>()
    private val stops = java.util.Collections.synchronizedSet(HashSet<String>())
    // v35: paused by the person: automatic download leaves these alone (a tap goes on from where it stopped).
    private val paused = java.util.Collections.synchronizedSet(HashSet<String>())
    private val listeners = ArrayList<java.lang.ref.WeakReference<(String) -> Unit>>()

    fun isPaused(id: String): Boolean = id in paused

    /** How much of a paused download is already here (0..1). */
    fun partOf(ctx: Context, m: CloudMedia): Float {
        if (m.size <= 0) return 0f
        val f = file(ctx, m)
        val part = File(f.parentFile, f.name + ".part")
        return if (part.exists()) (part.length().toFloat() / m.size).coerceIn(0f, 0.99f) else 0f
    }

    fun file(ctx: Context, m: CloudMedia): File = MediaFiles.target(ctx, m.id, "video", "video.mp4")

    fun ready(ctx: Context, m: CloudMedia): File? = file(ctx, m).takeIf { it.exists() && it.length() > 0 && (m.size <= 0 || it.length() == m.size) }

    fun progress(id: String): Float? = running[id]

    fun listen(f: (String) -> Unit) {
        listeners.removeAll { it.get() == null }
        listeners.add(java.lang.ref.WeakReference(f))
    }

    private fun emit(id: String) = main.post { listeners.toList().forEach { it.get()?.invoke(id) } }

    fun stop(id: String) {
        stops.add(id)
        paused.add(id)
        running.remove(id)
        emit(id)
    }

    fun start(ctx: Context, m: CloudMedia, done: ((File?) -> Unit)? = null) {
        val app = ctx.applicationContext
        ready(app, m)?.let { done?.invoke(it); return }
        if (running.containsKey(m.id)) return
        stops.remove(m.id)
        paused.remove(m.id)
        running[m.id] = 0f
        emit(m.id)
        VideoUrls.get(app, m.id) { u ->
            if (u == null || stops.contains(m.id)) {
                running.remove(m.id)
                emit(m.id)
                done?.invoke(null)
                return@get
            }
            pool.execute {
                val f = try { fetch(app, m, u) } catch (e: Throwable) { Watch.caught(e, "v20_Video.kt:get"); null }
                main.post {
                    running.remove(m.id)
                    emit(m.id)
                    done?.invoke(f)
                }
            }
        }
    }

    private fun fetch(ctx: Context, m: CloudMedia, u: String): File? {
        val target = file(ctx, m)
        val part = File(target.parentFile, target.name + ".part")
        var have = if (part.exists()) part.length() else 0L
        if (m.size > 0 && have >= m.size) { part.delete(); have = 0L }
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
        val code = c.responseCode
        if (code != 200 && code != 206) { c.disconnect(); return null }
        if (code == 200) have = 0L
        val total = if (m.size > 0) m.size else have + c.contentLength.toLong().coerceAtLeast(0)
        java.io.FileOutputStream(part, have > 0).use { o ->
            c.inputStream.use { i ->
                val buf = ByteArray(1 shl 16)
                var got = have
                var last = 0L
                while (true) {
                    if (stops.contains(m.id)) return null
                    val n = i.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    got += n
                    if (m.size > 0 && got > m.size) return null
                    val now = System.currentTimeMillis()
                    if (now - last > 150 && total > 0) {
                        last = now
                        running[m.id] = (got.toFloat() / total).coerceIn(0f, 1f)
                        emit(m.id)
                    }
                }
            }
        }
        c.disconnect()
        if (m.size > 0 && part.length() != m.size) return null
        return if (part.renameTo(target)) target else null
    }
}

class VideoFrame(
    private val a: V3Activity,
    private val s: Mg,
    private val ch: Channel,
    private val post: Post,
    private val m: CloudMedia?,
    private val job: VideoJob?,
    w: Int,
    h: Int,
    footer: View?,
    private val onLong: () -> Unit,
) : FrameLayout(a) {
    fun showsPost(id: Int) = post.id == id
    private val pic = RoundedImageView(a)
    private val ring = PlayRing(a, s)
    private val chip = a.text("", Ty.labelSmall, Color.WHITE, 1).apply {
        background = rounded(0x73000000, a.dpf(10f))
        setPadding(a.dp(8), a.dp(2), a.dp(8), a.dp(2))
        textDirection = View.TEXT_DIRECTION_LTR
    }
    private val listener: (String) -> Unit = { k -> if (job != null && k == job.key) sync() }
    private val getListener: (String) -> Unit = { id -> if (m != null && id == m.id) sync() }
    private var sharp = false
    private var autoTried = false
    /** The muted preview plays here (over the picture) while this video is the one in view. */
    // Never INVISIBLE: a TextureView inside a hidden parent is never drawn, so it never gets a surface and the
    // player never shows a picture (that was why the preview didn't move). Nearly transparent until it does.
    val live = FrameLayout(a).apply {
        alpha = 0.01f
        background = rounded(Color.BLACK, a.dpf(14f))
        outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        clipToOutline = true
    }
    private val scrolled = android.view.ViewTreeObserver.OnScrollChangedListener { check() }

    init {
        val r = a.dpf(14f)
        pic.setCorners(r, r, r, r)
        val thumb = m?.thumb?.takeIf { it.isNotEmpty() } ?: job?.thumb.orEmpty()
        pic.setBitmap(Thumbs6.decode(thumb))
        if (job != null && thumb.isEmpty()) Thread {
            val b = VideoInfo.frame(job.src, job.edits.startMs, 480)
            a.runOnUiThread { pic.setBitmap(b) }
        }.start()
        addView(pic, flp(MATCH, MATCH))
        addView(live, flp(MATCH, MATCH))
        addView(ring, flp(a.dp(54), a.dp(54), Gravity.CENTER))
        addView(chip, flp(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(a.dp(8), a.dp(8), a.dp(8), a.dp(8)) })
        if (footer != null) {
            footer.background = rounded(alpha(Color.BLACK, 0.45f), a.dpf(10f))
            footer.setPadding(a.dp(8), a.dp(3), a.dp(8), a.dp(3))
            addView(footer, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(a.dp(8), a.dp(8), a.dp(8), a.dp(8)) })
        }
        isClickable = true
        isLongClickable = true
        setOnClickListener { tap() }
        setOnLongClickListener { onLong(); true }
        ring.isClickable = true
        ring.setOnClickListener { ringTap() }
        sync()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        VideoQueue.listen(listener)
        VideoGet.listen(getListener)
        sync()
        viewTreeObserver.addOnScrollChangedListener(scrolled)
        post { check() }
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnScrollChangedListener(scrolled)
        InlineVideo.stopIf(this)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(v: Int) {
        super.onWindowVisibilityChanged(v)
        if (v != View.VISIBLE) InlineVideo.stopIf(this) else post { check() }
    }

    /** How much of this video is on screen (0..1). */
    fun shown(): Float {
        if (!isShown || height <= 0) return 0f
        val r = android.graphics.Rect()
        if (!getGlobalVisibleRect(r)) return 0f
        return r.height().toFloat() / height
    }

    private var asking = false

    /**
     * Mostly in view: it plays by itself, muted and looping (one video at a time), before anyone opens it.
     * From the phone when downloaded; otherwise streamed, on Wi-Fi or when the video is small (25 MB).
     */
    private fun check() {
        if (job != null) return
        if (VideoQueue.busy) return InlineVideo.stopIf(this)
        val media = m ?: return
        val k = shown()
        if (k < 0.25f) return InlineVideo.stopIf(this)
        if (k < 0.6f || InlineVideo.current() === this) return
        val cur = InlineVideo.current()
        if (cur != null && cur.shown() >= 0.6f) return
        val f = VideoGet.ready(a, media)
        if (f != null) return InlineVideo.play(this, android.net.Uri.fromFile(f))
        if (asking || VideoGet.progress(media.id) != null) return
        if (!InlineVideo.mayStream(a, media.size)) return
        asking = true
        VideoUrls.get(a, media.id) { u ->
            asking = false
            if (u == null || !isAttachedToWindow || shown() < 0.6f || VideoQueue.busy) return@get
            val c = InlineVideo.current()
            if (c == null || c === this || c.shown() < 0.6f) InlineVideo.play(this, android.net.Uri.parse(u))
        }
    }

    /** The preview's first picture is up: show it (and hide the play button), or back to the still picture. */
    fun liveShown(on: Boolean) {
        live.alpha = if (on) 1f else 0.01f
        ring.visibility = if (on) View.GONE else View.VISIBLE
    }

    private fun sync() {
        if (job != null) {
            if (job.failed.isNotEmpty()) {
                ring.state = 2
                ring.load = 0f
                chip.text = Tx48.videoFailed
                return
            }
            val st = VideoQueue.state(job.key)
            ring.state = 3
            ring.load = st?.first ?: 0f
            chip.text = st?.second ?: Tx6.videoWaiting
            return
        }
        val media = m ?: return
        val d = Waves.time(media.dur)
        val size = if (media.size > 0) FileStore.sizeText(media.size) else ""
        val p = VideoGet.progress(media.id)
        when {
            p != null -> {
                ring.state = 3
                ring.load = p
                chip.text = if (media.size > 0) FileStore.sizeText((media.size * p).toLong()) + " / " + size else d
            }
            VideoGet.ready(a, media) != null -> {
                ring.state = 0
                chip.text = d + (if (size.isNotEmpty()) " · $size" else "")
                // Downloaded: its real first picture, sharp (not the soft preview); and a copy in the gallery.
                val f = VideoGet.ready(a, media)
                if (!sharp && f != null) {
                    sharp = true
                    val side = maxOf(width, height, a.dp(320))
                    Thread {
                        try {
                            val b = PasskalFolder.cover(f, side)
                            if (b != null) a.runOnUiThread { pic.setBitmap(b) }
                        } catch (e: Throwable) { Watch.caught(e, "v20_Video.kt:cover") }
                    }.start()
                    PasskalFolder.maybe(a, ch, media.id, f, true)
                    post { check() }
                }
            }
            else -> {
                ring.state = 2
                // Paused part way: how much is here already (a tap goes on from there).
                val part = VideoGet.partOf(a, media)
                ring.load = part
                chip.text = if (part > 0f && media.size > 0) FileStore.sizeText((media.size * part).toLong()) + " / " + size
                else d + (if (size.isNotEmpty()) " · $size" else "")
                // Auto-download (Settings) covers videos too: up to 30 MB (not one the person paused).
                if (!autoTried && DownloadPrefs.auto(a) && !VideoGet.isPaused(media.id) && media.size in 1..30L * 1024 * 1024) {
                    autoTried = true
                    post { if (VideoGet.ready(a, media) == null && VideoGet.progress(media.id) == null) VideoGet.start(a, media) { f -> if (f == null) sync() } }
                }
            }
        }
    }

    private fun ringTap() {
        InlineVideo.stop()
        if (job != null) {
            if (job.failed.isNotEmpty()) { VideoQueue.retry(a, job.key); return }
            return tap()
        }
        val media = m ?: return
        when {
            VideoGet.progress(media.id) != null -> VideoGet.stop(media.id)
            VideoGet.ready(a, media) != null -> VideoOpen.open(a, ch, post, media)
            else -> VideoGet.start(a, media) { f -> if (f == null && VideoGet.progress(media.id) == null) sync() }
        }
    }

    private fun tap() {
        if (job != null) {
            MgDialog.show(a, s, Tx6.videoCancelTitle, Tx6.videoCancelBody, Txt.delete, Txt.cancel) { VideoQueue.cancel(a, job.key) }
            return
        }
        val media = m ?: return
        // v35: a video opens only once it is on the phone; until then a tap downloads it (or pauses the download).
        if (VideoGet.ready(a, media) == null) return ringTap()
        VideoOpen.open(a, ch, post, media)
    }
}

/**
 * Downloaded videos in a channel move by themselves, without sound, looping: only the one most in
 * view, with one player for the whole app. Tapping it opens the normal player with sound.
 */
object InlineVideo {
    private var player: androidx.media3.exoplayer.ExoPlayer? = null
    private var owner: java.lang.ref.WeakReference<VideoFrame>? = null
    private var tex: android.view.TextureView? = null

    fun current(): VideoFrame? = owner?.get()

    /** Streaming a preview: on Wi-Fi (not metered), or a small video (25 MB) on mobile data. */
    fun mayStream(ctx: Context, size: Long): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return false
        return try { !cm.isActiveNetworkMetered || (size in 1..25L * 1024 * 1024) } catch (e: Throwable) { false }
    }

    fun play(f: VideoFrame, uri: android.net.Uri) {
        stop()
        Watch.crumb("video: moving preview", true)
        val p = try {
            androidx.media3.exoplayer.ExoPlayer.Builder(f.context.applicationContext).build()
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Video.kt:inline")
            return
        }
        val t = android.view.TextureView(f.context)
        f.live.addView(t, FrameLayout.LayoutParams(MATCH, MATCH))
        player = p
        tex = t
        owner = java.lang.ref.WeakReference(f)
        try {
            p.volume = 0f
            p.setRepeatMode(androidx.media3.common.Player.REPEAT_MODE_ONE)
            p.setVideoTextureView(t)
            p.addListener(object : androidx.media3.common.Player.Listener {
                override fun onRenderedFirstFrame() {
                    if (player === p) f.liveShown(true)
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    if (player === p) stop()
                }
            })
            p.setMediaItem(androidx.media3.common.MediaItem.fromUri(uri))
            p.prepare()
            p.playWhenReady = true
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Video.kt:inline_play")
            stop()
        }
    }

    /** From any thread. */
    fun stopSoon() {
        android.os.Handler(android.os.Looper.getMainLooper()).post { stop() }
    }

    fun stopIf(f: VideoFrame) {
        if (current() === f) stop()
    }

    fun stop() {
        val p = player
        val f = owner?.get()
        val t = tex
        player = null
        owner = null
        tex = null
        try { p?.clearVideoTextureView(t); p?.stop() } catch (e: Throwable) {}
        try { p?.release() } catch (e: Throwable) {}
        (t?.parent as? ViewGroup)?.removeView(t)
        f?.liveShown(false)
    }
}

/** Keeps the picture's shape inside the screen (fit, centred). */
class AspectBox(ctx: Context) : FrameLayout(ctx) {
    var ratio = 0f
        set(v) { if (v > 0f && abs(v - field) > 0.001f) { field = v; requestLayout() } }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        val h = MeasureSpec.getSize(hSpec)
        if (ratio <= 0f || w == 0 || h == 0) return super.onMeasure(wSpec, hSpec)
        var cw = w
        var chh = (w / ratio).toInt()
        if (chh > h) { chh = h; cw = (h * ratio).toInt() }
        super.onMeasure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(chh, MeasureSpec.EXACTLY))
    }
}

/** Full-screen player (Media3 ExoPlayer): plays the local copy, or streams while it isn't downloaded. */
class VideoPlayerDialog(private val a: V3Activity, private val s: Mg, private val ch: Channel, private val post: Post, private val m: CloudMedia) : Dialog(a) {
    private val main = Handler(Looper.getMainLooper())
    private val root = FrameLayout(a).apply { setBackgroundColor(Color.BLACK) }
    private val box = AspectBox(a)
    private val surface = android.view.TextureView(a)
    private val player: androidx.media3.exoplayer.ExoPlayer = androidx.media3.exoplayer.ExoPlayer.Builder(a).build()
    private val bar = SeekLine(a, s)
    private val timeL = a.text("0:00", Ty.labelMedium, Color.WHITE, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
    private val timeR = a.text(Waves.time(m.dur), Ty.labelMedium, Color.WHITE, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
    private val playIcon = SvgIcon(a, Icons20.PAUSE, Color.WHITE)
    private val loader = LoadingIndicator(a, Color.WHITE)
    private val controls = a.column()
    private val top = a.row()
    private var shown = true
    private var prepared = false
    private var fromFile = false

    private val tick = object : Runnable {
        override fun run() {
            if (prepared) {
                val d = player.duration.coerceAtLeast(1)
                bar.progress = player.currentPosition.toFloat() / d
                bar.buffered = player.bufferedPercentage / 100f
                timeL.text = Waves.time((player.currentPosition / 1000).toInt())
                timeR.text = Waves.time((d / 1000).toInt())
                playIcon.set(if (player.isPlaying) Icons20.PAUSE else Icons20.PLAY)
            }
            main.postDelayed(this, 250)
        }
    }
    private val hideLater = Runnable { showControls(false) }

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        box.ratio = if (m.w > 0 && m.h > 0) m.w.toFloat() / m.h else 0f
        box.addView(surface, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(box, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        root.addView(loader, FrameLayout.LayoutParams(a.dp(48), a.dp(48), Gravity.CENTER))
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(a.dp(4), a.dp(28), a.dp(4), a.dp(8))
        top.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x99000000.toInt(), 0))
        top.addView(round(Icons20.CLOSE) { dismiss() })
        top.addView(a.text(ch.title, Ty.titleMedium, Color.WHITE, 1), lp(0, WRAP, 1f).apply { marginStart = a.dp(8) })
        top.addView(round(Icons20.SAVE) { save() })
        val more = round(Icons20.CHEVRON_LEFT) { menu(it) }
        more.removeAllViews()
        more.addView(a.text("⋮", Ty.titleLarge, Color.WHITE, 1).apply { gravity = Gravity.CENTER }, flp(MATCH, MATCH))
        top.addView(more)
        root.addView(top, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        controls.setPadding(a.dp(16), a.dp(24), a.dp(16), a.dp(28))
        controls.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC000000.toInt(), 0))
        val caption = RichText.plain(post.text)
        if (caption.isNotBlank()) {
            val tv = a.text(caption, Ty.bodyMedium, Color.WHITE, 4).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
            controls.addView(tv, lp(MATCH, WRAP).apply { bottomMargin = a.dp(10) })
        }
        bar.onSeek = { f -> if (prepared) player.seekTo((player.duration * f).toLong()); poke() }
        controls.addView(bar, lp(MATCH, a.dp(28)))
        val times = a.row()
        times.addView(timeL)
        times.addView(View(a), lp(0, 1, 1f))
        times.addView(timeR)
        controls.addView(times, lp(MATCH, WRAP))
        val buttons = a.row().apply { gravity = Gravity.CENTER }
        buttons.addView(round(Icons20.CHEVRON_LEFT, "10") { skip(-10_000) }, lp(a.dp(56), a.dp(56)))
        val play = FrameLayout(a).apply {
            background = oval(0x33FFFFFF)
            isClickable = true
            addView(playIcon, flp(a.dp(32), a.dp(32), Gravity.CENTER))
            setOnClickListener { togglePlay() }
        }
        buttons.addView(play, lp(a.dp(68), a.dp(68)).apply { setMargins(a.dp(24), 0, a.dp(24), 0) })
        buttons.addView(round(Icons20.CHEVRON_RIGHT, "10") { skip(10_000) }, lp(a.dp(56), a.dp(56)))
        controls.addView(buttons, lp(MATCH, WRAP).apply { topMargin = a.dp(6) })
        root.addView(controls, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        root.setOnClickListener { showControls(!shown) }
        setContentView(root)
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (ch.protect) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        player.setVideoTextureView(surface)
        player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC)
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    androidx.media3.common.Player.STATE_BUFFERING -> loader.visibility = View.VISIBLE
                    androidx.media3.common.Player.STATE_READY -> {
                        loader.visibility = View.GONE
                        if (!prepared) { prepared = true; poke() }
                    }
                    androidx.media3.common.Player.STATE_ENDED -> {
                        loader.visibility = View.GONE
                        showControls(true)
                    }
                }
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) box.ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Watch.warn("video_play", error.errorCodeName + "/" + (if (fromFile) "file" else "net"))
                if (fromFile) {
                    fromFile = false
                    prepared = false
                    stream()
                } else {
                    loader.visibility = View.GONE
                    a.errorNote(Tx6.videoPlayError)
                }
            }
        })
        setOnDismissListener {
            main.removeCallbacksAndMessages(null)
            try { player.release() } catch (e: Throwable) {}
        }
        VoicePlayer.stop()
        val local = VideoGet.ready(a, m)
        if (local != null) {
            fromFile = true
            open(Uri.fromFile(local))
        } else stream()
        main.post(tick)
    }

    private fun open(u: Uri) {
        loader.visibility = View.VISIBLE
        player.setMediaItem(androidx.media3.common.MediaItem.fromUri(u))
        player.prepare()
        player.playWhenReady = true
    }

    private fun stream() {
        VideoUrls.get(a, m.id) { u ->
            if (!isShowing) return@get
            if (u == null) {
                loader.visibility = View.GONE
                a.errorNote(Tx6.videoPlayError)
            } else open(Uri.parse(u))
        }
    }

    private fun round(icon: String, label: String? = null, click: (FrameLayout) -> Unit): FrameLayout {
        val f = FrameLayout(a)
        f.background = ripple(Color.WHITE, null, oval(Color.WHITE))
        f.isClickable = true
        f.addView(SvgIcon(a, icon, Color.WHITE), flp(a.dp(24), a.dp(24), Gravity.CENTER))
        if (label != null) f.addView(a.text(label, Ty.labelSmall, Color.WHITE, 1).apply { gravity = Gravity.CENTER }, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        f.layoutParams = LinearLayout.LayoutParams(a.dp(48), a.dp(48))
        f.setOnClickListener { click(f) }
        return f
    }

    private fun poke() {
        showControls(true)
        main.removeCallbacks(hideLater)
        main.postDelayed(hideLater, 3500)
    }

    private fun showControls(on: Boolean) {
        shown = on
        controls.animate().alpha(if (on) 1f else 0f).setDuration(180).start()
        top.animate().alpha(if (on) 1f else 0f).setDuration(180).start()
        if (on) {
            main.removeCallbacks(hideLater)
            main.postDelayed(hideLater, 3500)
        }
    }

    private fun togglePlay() {
        if (!prepared) return
        if (player.playbackState == androidx.media3.common.Player.STATE_ENDED) player.seekTo(0)
        if (player.isPlaying) player.pause() else player.play()
        poke()
    }

    private fun skip(ms: Int) {
        if (!prepared) return
        player.seekTo((player.currentPosition + ms).coerceIn(0, player.duration.coerceAtLeast(0)))
        poke()
    }

    private fun menu(anchor: View) {
        val items = arrayOf(Tx6.videoSave, Txt.copy)
        android.app.AlertDialog.Builder(a).setItems(items) { _, i ->
            when (i) {
                0 -> save()
                1 -> a.copyNote(RichText.plain(post.text).ifBlank { ch.title }, Txt.copied)
            }
        }.show()
    }

    private fun save() {
        if (ch.protect) return a.errorNote(Tx6.videoSavePrivate)
        a.note(Tx6.videoSaving)
        VideoSaver.save(a, m) { ok -> if (ok) a.note(Tx6.videoSaved) else a.errorNote(Tx6.downloadFailed) }
    }
}

class SeekLine(ctx: Context, private val s: Mg) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    var progress = 0f
        set(v) { if (!drag) { field = v.coerceIn(0f, 1f); invalidate() } }
    var buffered = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var onSeek: ((Float) -> Unit)? = null
    var onDrag: ((Float) -> Unit)? = null
    var onDragEnd: (() -> Unit)? = null
    private var drag = false
    private var dragAt = 0f
    // v46: while a finger holds it, the line thickens and the knob grows with a soft halo (eased, not a jump).
    private var grow = 0f
    private var growAnim: android.animation.ValueAnimator? = null

    private fun growTo(v: Float) {
        growAnim?.cancel()
        growAnim = android.animation.ValueAnimator.ofFloat(grow, v).apply {
            duration = 160
            addUpdateListener { grow = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        growAnim?.cancel()
        growAnim = null
        grow = 0f
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val y = height / 2f
        val r = context.dpf(2f)
        p.strokeWidth = r * 2 * (1f + 0.5f * grow)
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        fun x(f: Float) = if (rtl) width - f * width else f * width
        p.color = 0x44FFFFFF
        c.drawLine(x(0f), y, x(1f), y, p)
        p.color = 0xAAFFFFFF.toInt()
        c.drawLine(x(0f), y, x(buffered), y, p)
        val shown = if (drag) dragAt else progress
        p.color = s.primary
        c.drawLine(x(0f), y, x(shown), y, p)
        if (grow > 0f) {
            p.color = alpha(s.primary, 0.28f * grow)
            c.drawCircle(x(shown), y, r * (3f + 4f * grow), p)
            p.color = s.primary
        }
        c.drawCircle(x(shown), y, r * (3f + 1.4f * grow), p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        val f = ((if (rtl) width - e.x else e.x) / width).coerceIn(0f, 1f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { drag = true; dragAt = f; parent?.requestDisallowInterceptTouchEvent(true); growTo(1f); invalidate(); onDrag?.invoke(f) }
            MotionEvent.ACTION_MOVE -> { dragAt = f; invalidate(); onDrag?.invoke(f) }
            MotionEvent.ACTION_UP -> { drag = false; progress = f; growTo(0f); onSeek?.invoke(f); onDragEnd?.invoke() }
            MotionEvent.ACTION_CANCEL -> { drag = false; growTo(0f); invalidate(); onDragEnd?.invoke() }
        }
        return true
    }
}

object VideoSaver {
    private val pool = Executors.newSingleThreadExecutor()

    fun save(a: V3Activity, m: CloudMedia, done: (Boolean) -> Unit) {
        val app = a.applicationContext
        val write = { f: File ->
            pool.execute {
                val ok = try { copyToGallery(app, f) } catch (e: Throwable) { Watch.caught(e, "v20_Video.kt:save"); false }
                Handler(Looper.getMainLooper()).post { done(ok) }
            }
        }
        VideoGet.ready(app, m)?.let { return write(it) }
        VideoGet.start(app, m) { f -> if (f != null) write(f) else done(false) }
    }

    private fun copyToGallery(ctx: Context, f: File): Boolean {
        val name = "Passkal_" + System.currentTimeMillis() + ".mp4"
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Passkal")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v) ?: return false
            ctx.contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o, 1 shl 16) } } ?: return false
            v.clear()
            v.put(MediaStore.Video.Media.IS_PENDING, 0)
            ctx.contentResolver.update(uri, v, null, null)
            return true
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Passkal").apply { mkdirs() }
        f.copyTo(File(dir, name), overwrite = true)
        return true
    }
}

class TrimBar(ctx: Context, private val s: Mg, private val path: String, private val durMs: Long) : View(ctx) {
    private val frames = arrayOfNulls<Bitmap>(8)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var start = 0L
        private set
    var end = min(durMs, VideoPlan.MAX_SEC * 1000L)
        private set
    var playhead = 0L
        set(v) { field = v; invalidate() }
    var onChange: ((Long, Long) -> Unit)? = null
    /** While a handle moves: the time under it (for a live preview frame). */
    var onDrag: ((Long) -> Unit)? = null
    private var grab = 0

    init {
        Thread {
            for (i in 0 until 8) {
                frames[i] = VideoInfo.frame(path, durMs * i / 8 + durMs / 16, 160)
                post { invalidate() }
            }
        }.start()
    }

    private fun xOf(ms: Long) = width * (ms.toFloat() / max(1L, durMs))
    private fun msOf(x: Float) = ((x / width).coerceIn(0f, 1f) * durMs).toLong()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = RectF()
        val fw = w / 8f
        for (i in 0 until 8) {
            r.set(i * fw, 0f, (i + 1) * fw, h)
            val b = frames[i]
            if (b != null) c.drawBitmap(b, null, r, p) else {
                p.color = s.surfaceContainerHigh
                c.drawRect(r, p)
            }
        }
        p.color = 0x99000000.toInt()
        c.drawRect(0f, 0f, xOf(start), h, p)
        c.drawRect(xOf(end), 0f, w, h, p)
        p.color = s.primary
        p.style = Paint.Style.STROKE
        p.strokeWidth = context.dpf(3f)
        c.drawRoundRect(RectF(xOf(start), 1.5f, xOf(end), h - 1.5f), context.dpf(6f), context.dpf(6f), p)
        p.style = Paint.Style.FILL
        val hw = context.dpf(10f)
        c.drawRoundRect(RectF(xOf(start) - hw / 2, 0f, xOf(start) + hw / 2, h), hw / 2, hw / 2, p)
        c.drawRoundRect(RectF(xOf(end) - hw / 2, 0f, xOf(end) + hw / 2, h), hw / 2, hw / 2, p)
        p.color = Color.WHITE
        c.drawRect(xOf(playhead) - 1.5f, 0f, xOf(playhead) + 1.5f, h, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                grab = if (abs(x - xOf(start)) < abs(x - xOf(end))) 1 else 2
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val ms = msOf(x)
                if (grab == 1) start = ms.coerceIn(0L, end - 1000L) else end = ms.coerceIn(start + 1000L, durMs)
                if (end - start > VideoPlan.MAX_SEC * 1000L) {
                    if (grab == 1) end = start + VideoPlan.MAX_SEC * 1000L else start = end - VideoPlan.MAX_SEC * 1000L
                }
                invalidate()
                if (e.actionMasked == MotionEvent.ACTION_UP) onChange?.invoke(start, end) else onDrag?.invoke(if (grab == 1) start else end)
            }
        }
        return true
    }
}

object VideoPick {
    fun copy(ctx: Context, uri: Uri): String? = try {
        val dir = File(ctx.cacheDir, "video_in").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
        val f = File(dir, "in_${System.currentTimeMillis()}.mp4")
        var total = 0L
        ctx.contentResolver.openInputStream(uri)?.use { i ->
            f.outputStream().use { o ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = i.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > 4L * 1024 * 1024 * 1024) throw IllegalStateException("too big")
                    o.write(buf, 0, n)
                }
            }
        }
        if (f.length() > 0) f.absolutePath else null
    } catch (e: Throwable) {
        Watch.caught(e, "v20_Video.kt:copy")
        null
    }
}
