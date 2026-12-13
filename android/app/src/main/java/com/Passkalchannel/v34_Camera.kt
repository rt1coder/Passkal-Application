// v34: the camera (CameraX 1.6.0, Google's official camera library). Tap = photo, long press = video up
// to 20 minutes, flash, front / back, the smoothest frame rate the phone offers (up to 120). Round video
// messages are recorded with the front camera from the mic button's place. Everything is kept in the
// app's own storage until it's sent; nothing goes to the gallery.
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Range
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import java.io.File
import java.util.Locale
import java.util.concurrent.Executor

/** Icons drawn from SVG paths (Material icons, Apache 2.0). */
object Icons34 {
    const val FILE = "M6,2c-1.1,0 -1.99,0.9 -1.99,2L4,20c0,1.1 0.89,2 1.99,2H18c1.1,0 2,-0.9 2,-2V8l-6,-6H6zM13,9V3.5L18.5,9H13z"
    const val GALLERY = "M22,16V4c0,-1.1 -0.9,-2 -2,-2H8c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2zM11,12l2.03,2.71L16,11l4,5H8l3,-4zM2,6v14c0,1.1 0.9,2 2,2h14v-2H4V6H2z"
    const val CAMERA = "M9,2L7.17,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2h-3.17L15,2H9zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5zM12,15.2c1.77,0 3.2,-1.43 3.2,-3.2S13.77,8.8 12,8.8 8.8,10.23 8.8,12s1.43,3.2 3.2,3.2z"
    const val FLASH_ON = "M7,2v11h3v9l7,-12h-4l4,-8z"
    const val FLASH_OFF = "M3.27,3L2,4.27l5,5V13h3v9l3.58,-6.14L17.73,20 19,18.73 3.27,3zM17,10h-4l4,-8H7v2.18l8.46,8.46L17,10z"
    const val FLASH_AUTO = "M3,2v12h3v9l7,-12H9l4,-9H3zM19,2h-2l-3.2,9h1.9l0.7,-2h3.2l0.7,2h1.9L19,2zM16.85,7.65L18,4l1.15,3.65h-2.3z"
    const val FLIP = "M16,7h-1l-1,-1h-4L9,7H8c-1.1,0 -2,0.9 -2,2v6c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2V9C18,7.9 17.1,7 16,7zM12,14c-1.1,0 -2,-0.9 -2,-2c0,-1.1 0.9,-2 2,-2s2,0.9 2,2C14,13.1 13.1,14 12,14zM8.57,0.51l4.48,4.48V2.04c4.72,0.47 8.48,4.23 8.95,8.95c0.05,0.52 0.48,0.92 1,0.92c0.59,0 1.06,-0.51 1,-1.09C23.34,3.02 15.57,-0.41 8.57,0.51zM10.95,21.96C6.23,21.49 2.47,17.73 2,13.01c-0.05,-0.52 -0.48,-0.92 -1,-0.92c-0.59,0 -1.06,0.51 -1,1.09c0.66,7.8 8.43,11.23 15.43,10.31l-4.48,-4.48V21.96z"
    const val CLOSE = "M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z"
    const val ROUND_VIDEO = "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8 8,3.59 8,8 -3.59,8 -8,8zM9.5,8.5v7l6,-3.5z"
    const val CHECK = "M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z"
}

/** CameraX helpers shared by the camera screen, the round video recorder and the tile in the picture sheet. */
object Cam {
    val main: Executor = Executor { Handler(Looper.getMainLooper()).post(it) }

    fun has(ctx: Context): Boolean = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    fun granted(ctx: Context, p: String): Boolean = Build.VERSION.SDK_INT < 23 || ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun provider(ctx: Context, done: (ProcessCameraProvider?) -> Unit) {
        try {
            val f = ProcessCameraProvider.getInstance(ctx)
            f.addListener({ done(try { f.get() } catch (e: Throwable) { Watch.caught(e, "v34_Camera.kt:provider"); null }) }, main)
        } catch (e: Throwable) {
            Watch.caught(e, "v34_Camera.kt:provider2")
            done(null)
        }
    }

    /** The smoothest steady frame rate the camera offers (up to 120); null when it's only 30. */
    fun bestFps(c: Camera?): Range<Int>? {
        val all = try { c?.cameraInfo?.supportedFrameRateRanges } catch (e: Throwable) { null } ?: return null
        val best = all.filter { it.upper <= 120 && it.lower >= 15 }.maxByOrNull { it.upper * 1000 + it.lower } ?: return null
        return if (best.upper > 30) best else null
    }

    fun recorder(round: Boolean): Recorder = Recorder.Builder()
        .setQualitySelector(
            if (round) QualitySelector.fromOrderedList(listOf(Quality.HD, Quality.SD), FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
            else QualitySelector.fromOrderedList(listOf(Quality.FHD, Quality.HD, Quality.SD), FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)),
        ).build()

    /** A clip is kept when it was saved, even if it stopped early (time / space / screen left). */
    fun usable(e: VideoRecordEvent.Finalize, f: File): Boolean =
        f.length() > 2048 && (!e.hasError() || e.error in setOf(2, 3, 4, 9))

    fun clock(ms: Long): String {
        val s = ms / 1000
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }
}

/** The round shutter: white ring; a tap shoots, a long press records (it turns into a red square). */
class ShutterButton(ctx: Context) : View(ctx) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val prog = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFF3B30.toInt(); strokeCap = Paint.Cap.ROUND }
    private val box = RectF()
    private var rec = 0f
    var progress = 0f
        set(v) { field = v; invalidate() }

    fun recording(on: Boolean) {
        ValueAnimator.ofFloat(rec, if (on) 1f else 0f).apply {
            duration = 260
            addUpdateListener { rec = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val cx = w / 2f
        val cy = height / 2f
        val r = w / 2f - context.dpf(3f)
        ring.strokeWidth = context.dpf(4f)
        c.drawCircle(cx, cy, r, ring)
        if (progress > 0f) {
            prog.strokeWidth = context.dpf(4f)
            box.set(cx - r, cy - r, cx + r, cy + r)
            c.drawArc(box, -90f, 360f * progress.coerceIn(0f, 1f), false, prog)
        }
        val inner = r - context.dpf(7f)
        fill.color = if (rec > 0.5f) 0xFFFF3B30.toInt() else Color.WHITE
        val half = inner * (1f - 0.45f * rec)
        val corner = half * (1f - 0.7f * rec)
        box.set(cx - half, cy - half, cx + half, cy + half)
        c.drawRoundRect(box, corner, corner, fill)
    }
}

/**
 * Full-screen camera. Returns "kind" = photo | video, "path" (in the app's storage) and "dur" (ms).
 * A tap takes a photo; holding starts a video that keeps going after the finger lifts (tap to stop),
 * up to 20 minutes.
 */
class V34CameraActivity : V3Activity() {
    companion object {
        const val MAX_MS = 20 * 60 * 1000L
        fun open(act: BaseActivity, done: (kind: String, path: String, durMs: Long) -> Unit) {
            if (!Cam.has(act)) return act.snack(Tx6.camNone)
            act.withPermission(android.Manifest.permission.CAMERA) { ok ->
                if (!ok) return@withPermission act.snack(Tx6.camDenied)
                LockGate.expectExternal()
                act.launch(Intent(act, V34CameraActivity::class.java)) { code, data ->
                    if (code != RESULT_OK || data == null) return@launch
                    val path = data.getStringExtra("path") ?: return@launch
                    if (!File(path).exists()) return@launch
                    done(data.getStringExtra("kind") ?: "photo", path, data.getLongExtra("dur", 0L))
                }
            }
        }
    }

    private lateinit var view: PreviewView
    private val shutter by lazy { ShutterButton(this) }
    private val flashBtn by lazy { SvgIcon(this, Icons34.FLASH_AUTO, Color.WHITE) }
    private val flipBtn by lazy { SvgIcon(this, Icons34.FLIP, Color.WHITE) }
    private val timer by lazy { text("", Ty.labelLarge, Color.WHITE, 1) }
    private val hint by lazy { text(Tx6.camHint, Ty.bodySmall, alpha(Color.WHITE, 0.85f), 2) }
    private val white by lazy { View(this) }
    private val main = Handler(Looper.getMainLooper())
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCap: ImageCapture? = null
    private var videoCap: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var videoFile: File? = null
    private var recStart = 0L
    private var front = false
    private var flash = ImageCapture.FLASH_MODE_AUTO
    private var torch = false
    private var fps: Range<Int>? = null
    private var fpsTried = false
    private var busy = false
    private var downAt = 0L
    private var longStarted = false
    private val longPress = Runnable { longStarted = true; startVideo() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        view = PreviewView(this).apply {
            setScaleType(PreviewView.ScaleType.FILL_CENTER)
            setImplementationMode(PreviewView.ImplementationMode.PERFORMANCE)
        }
        root.addView(view, flp(MATCH, MATCH))
        white.setBackgroundColor(Color.WHITE)
        white.alpha = 0f
        white.isClickable = false
        root.addView(white, flp(MATCH, MATCH))
        // Top: close, time while recording, flash.
        val top = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        top.addView(round(SvgIcon(this, Icons34.CLOSE, Color.WHITE), Txt.close) { onBackPressedCompat() })
        timer.gravity = Gravity.CENTER
        timer.visibility = View.INVISIBLE
        timer.background = rounded(alpha(0xFFFF3B30.toInt(), 0.9f), dpf(12f))
        timer.setPadding(dp(10), dp(3), dp(10), dp(3))
        val mid = FrameLayout(this)
        mid.addView(timer, flp(WRAP, WRAP, Gravity.CENTER))
        top.addView(mid, lp(0, WRAP, 1f))
        top.addView(round(flashBtn, Tx6.camFlash) { cycleFlash() })
        root.addView(top, flp(MATCH, WRAP, Gravity.TOP))
        // Bottom: hint, shutter, switch camera.
        val bottom = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(28))
        }
        hint.gravity = Gravity.CENTER
        bottom.addView(hint, lp(MATCH, WRAP).apply { bottomMargin = dp(14) })
        val controls = FrameLayout(this)
        controls.addView(shutter, flp(dp(84), dp(84), Gravity.CENTER))
        controls.addView(round(flipBtn, Tx6.camFlip) { flip() }, flp(dp(52), dp(52), Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = dp(12) })
        bottom.addView(controls, lp(MATCH, dp(96)))
        root.addView(bottom, flp(MATCH, WRAP, Gravity.BOTTOM))
        shutter.contentDescription = Tx6.camHint
        shutter.setOnTouchListener { _, e -> shutterTouch(e) }
        setScreen(root, Color.BLACK, Color.BLACK)
        Cam.provider(this) { p ->
            if (isFinishing) return@provider
            if (p == null) return@provider fail()
            provider = p
            bind()
        }
    }

    private fun round(icon: View, desc: String, click: () -> Unit): FrameLayout = FrameLayout(this).apply {
        background = rippleRound(Color.WHITE, dpf(24f), alpha(Color.BLACK, 0.28f))
        contentDescription = desc
        isClickable = true
        setOnClickListener { click() }
        addView(icon, flp(dp(24), dp(24), Gravity.CENTER))
        layoutParams = ViewGroup.LayoutParams(dp(48), dp(48))
    }

    private fun fail() {
        errorNote(Tx6.camFailed)
        main.postDelayed({ if (!isFinishing) finish() }, 900)
    }

    /** Preview + photo + video together; phones that can't do all three get preview + photo, and video when it's asked for. */
    private fun bind(videoOnly: Boolean = false): Boolean {
        val p = provider ?: return false
        val sel = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        fun attempt(withPhoto: Boolean, withVideo: Boolean, rate: Range<Int>?): Camera? = try {
            p.unbindAll()
            val pb = Preview.Builder()
            if (rate != null) pb.setTargetFrameRate(rate)
            val pv = pb.build()
            pv.setSurfaceProvider(view.surfaceProvider)
            val ic = if (withPhoto) ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).setFlashMode(flash).build() else null
            val vc = if (withVideo) {
                val vb = VideoCapture.Builder(Cam.recorder(false)).setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY)
                if (rate != null) vb.setTargetFrameRate(rate)
                vb.build()
            } else null
            val list = listOfNotNull(pv, ic, vc)
            val c = p.bindToLifecycle(this, sel, *list.toTypedArray())
            imageCap = ic
            videoCap = vc
            c
        } catch (e: Throwable) {
            null
        }
        var c = if (videoOnly) attempt(false, true, fps) else attempt(true, true, fps) ?: attempt(true, false, fps)
        if (c == null && fps != null) {
            fps = null
            c = if (videoOnly) attempt(false, true, null) else attempt(true, true, null) ?: attempt(true, false, null)
        }
        camera = c
        if (c == null) {
            fail()
            return false
        }
        // Once per camera: the smoothest steady rate it offers (60 / 90 / 120 where the phone can).
        if (!fpsTried) {
            fpsTried = true
            val best = Cam.bestFps(c)
            if (best != null) {
                fps = best
                return bind(videoOnly)
            }
        }
        paintFlash()
        return true
    }

    private fun shutterTouch(e: MotionEvent): Boolean {
        if (busy) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                shutter.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start()
                downAt = SystemClock.uptimeMillis()
                longStarted = false
                if (recording == null) main.postDelayed(longPress, 320)
            }
            MotionEvent.ACTION_UP -> {
                shutter.animate().scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(OvershootInterpolator(2f)).start()
                main.removeCallbacks(longPress)
                when {
                    recording != null && !longStarted -> stopVideo()
                    recording == null && !longStarted -> takePhoto()
                    // Held to start: it keeps going (hands free); a tap stops it.
                    else -> hint.text = Tx6.camTapStop
                }
                longStarted = false
            }
            MotionEvent.ACTION_CANCEL -> {
                shutter.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                main.removeCallbacks(longPress)
            }
        }
        return true
    }

    private fun takePhoto() {
        val ic = imageCap ?: run { if (bind()) imageCap else null } ?: return
        busy = true
        val dir = File(cacheDir, "camera").apply { mkdirs() }
        val f = File(dir, "IMG_" + System.currentTimeMillis() + ".jpg")
        val shoot = {
            ic.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(), Cam.main, object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                    white.animate().alpha(0f).setDuration(160).start()
                    busy = false
                    done("photo", f, 0L)
                }

                override fun onError(e: ImageCaptureException) {
                    white.animate().alpha(0f).setDuration(160).start()
                    busy = false
                    Watch.caught(e, "v34_Camera.kt:photo")
                    errorNote(Tx6.camFailed)
                }
            })
        }
        // A short white flash on screen (the front camera has no lamp; it lights the face).
        if (front && flash == ImageCapture.FLASH_MODE_ON) {
            val lp = window.attributes
            lp.screenBrightness = 1f
            window.attributes = lp
            white.animate().alpha(1f).setDuration(120).withEndAction { main.postDelayed({ shoot() }, 220) }.start()
        } else {
            white.alpha = 0.6f
            white.animate().alpha(0f).setDuration(220).start()
            shoot()
        }
    }

    private fun startVideo() {
        if (recording != null) return
        val go = go@{ audio: Boolean ->
            if (isFinishing) return@go
            if (videoCap == null && !bind(videoOnly = true)) return@go
            val vc = videoCap ?: return@go
            val dir = File(filesDir, "outbox").apply { mkdirs() }
            val f = File(dir, "cam_" + System.currentTimeMillis() + ".mp4")
            videoFile = f
            try {
                var pending = vc.output.prepareRecording(this, FileOutputOptions.Builder(f).build())
                if (audio && Cam.granted(this, android.Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
                recording = pending.start(Cam.main) { ev -> onRecord(ev) }
            } catch (e: Throwable) {
                Watch.caught(e, "v34_Camera.kt:start")
                recording = null
                return@go errorNote(Tx6.camFailed)
            }
            recStart = SystemClock.elapsedRealtime()
            shutter.recording(true)
            flipBtn.alpha = 0.35f
            timer.visibility = View.VISIBLE
            timer.text = Cam.clock(0)
            hint.text = Tx6.camTapStop
            if (torch) camera?.cameraControl?.enableTorch(true)
            tick()
        }
        if (Cam.granted(this, android.Manifest.permission.RECORD_AUDIO)) go(true)
        else withPermission(android.Manifest.permission.RECORD_AUDIO) { ok -> go(ok) }
    }

    private val ticker = Runnable { tick() }

    private fun tick() {
        if (recording == null) return
        val ms = SystemClock.elapsedRealtime() - recStart
        timer.text = Cam.clock(ms)
        shutter.progress = ms.toFloat() / MAX_MS
        if (ms >= MAX_MS) return stopVideo()
        main.postDelayed(ticker, 250)
    }

    private fun onRecord(ev: VideoRecordEvent) {
        if (ev !is VideoRecordEvent.Finalize) return
        val f = videoFile ?: return
        val dur = ev.recordingStats.recordedDurationNanos / 1_000_000L
        recording = null
        shutter.recording(false)
        shutter.progress = 0f
        timer.visibility = View.INVISIBLE
        flipBtn.alpha = 1f
        hint.text = Tx6.camHint
        if (isFinishing) return
        if (Cam.usable(ev, f) && dur >= 500) done("video", f, dur)
        else {
            f.delete()
            if (dur >= 500) errorNote(Tx6.camFailed)
        }
    }

    private fun stopVideo() {
        main.removeCallbacks(ticker)
        try { recording?.stop() } catch (e: Throwable) { Watch.caught(e, "v34_Camera.kt:stop") }
    }

    private fun flip() {
        if (recording != null) return
        front = !front
        fpsTried = false
        fps = null
        flipBtn.animate().rotationBy(180f).setDuration(260).start()
        bind()
    }

    private fun cycleFlash() {
        if (recording != null || torch && imageCap == null) {
            torch = !torch
            camera?.cameraControl?.enableTorch(torch)
            flashBtn.set(if (torch) Icons34.FLASH_ON else Icons34.FLASH_OFF)
            return
        }
        flash = when (flash) {
            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
            ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
            else -> ImageCapture.FLASH_MODE_AUTO
        }
        torch = flash == ImageCapture.FLASH_MODE_ON
        imageCap?.setFlashMode(flash)
        paintFlash()
    }

    private fun paintFlash() {
        flashBtn.set(
            when (flash) {
                ImageCapture.FLASH_MODE_ON -> Icons34.FLASH_ON
                ImageCapture.FLASH_MODE_OFF -> Icons34.FLASH_OFF
                else -> Icons34.FLASH_AUTO
            },
        )
        val lamp = try { camera?.cameraInfo?.hasFlashUnit() == true } catch (e: Throwable) { false }
        flashBtn.alpha = if (lamp || front) 1f else 0.45f
    }

    private fun done(kind: String, f: File, dur: Long) {
        setResult(RESULT_OK, Intent().putExtra("kind", kind).putExtra("path", f.absolutePath).putExtra("dur", dur))
        finish()
    }

    private fun onBackPressedCompat() {
        if (recording != null) {
            // Leaving while recording: the clip is thrown away.
            val f = videoFile
            videoFile = null
            stopVideo()
            f?.delete()
        }
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        onBackPressedCompat()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        try { recording?.close() } catch (e: Throwable) {}
        try { provider?.unbindAll() } catch (e: Throwable) {}
        super.onDestroy()
    }
}

/**
 * Round video message (from the mic button's place, like Telegram): front camera in a circle, up to
 * 60 seconds with sound. Hold to record; slide left to throw away, slide up to keep recording hands
 * free (then ✓ sends and ✕ throws away). It's cut square and sent as a round video.
 */
class RoundRecorder(private val a: V3Activity, private val s: Mg, private val onDone: (File, Long) -> Unit, private val onClose: () -> Unit) : FrameLayout(a) {
    companion object { const val MAX_MS = 60_000L }

    private val preview = PreviewView(a)
    private val ringView = object : View(a) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val r = RectF()
        var f = 0f
        override fun onDraw(c: Canvas) {
            val sw = a.dpf(4f)
            p.strokeWidth = sw
            r.set(sw, sw, width - sw, height - sw)
            p.color = alpha(Color.WHITE, 0.25f)
            c.drawArc(r, 0f, 360f, false, p)
            p.color = s.primary
            c.drawArc(r, -90f, 360f * f, false, p)
        }
    }
    private val timeText = a.text("0:00", Ty.titleMedium, Color.WHITE, 1)
    private val hintText = a.text(Tx6.roundHint, Ty.bodyMedium, alpha(Color.WHITE, 0.9f), 2)
    private val buttons = a.row()
    private val main = Handler(Looper.getMainLooper())
    private var provider: ProcessCameraProvider? = null
    private var videoCap: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var file: File? = null
    private var start = 0L
    private var front = true
    private var locked = false
    private var send = true
    private var closed = false

    init {
        setBackgroundColor(alpha(Color.BLACK, 0.82f))
        isClickable = true
        val size = (a.resources.displayMetrics.widthPixels * 0.72f).toInt().coerceAtMost(a.dp(320))
        preview.setScaleType(PreviewView.ScaleType.FILL_CENTER)
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE)
        preview.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setOval(0, 0, v.width, v.height)
        }
        preview.clipToOutline = true
        val ringSize = size + a.dp(14)
        addView(ringView, flp(ringSize, ringSize, Gravity.CENTER))
        addView(preview, flp(size, size, Gravity.CENTER))
        val col = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        timeText.gravity = Gravity.CENTER
        col.addView(timeText)
        hintText.gravity = Gravity.CENTER
        col.addView(hintText, lp(WRAP, WRAP).apply { topMargin = a.dp(6) })
        addView(col, flp(MATCH, WRAP, Gravity.BOTTOM).apply { bottomMargin = a.dp(150) })
        buttons.gravity = Gravity.CENTER
        buttons.visibility = View.INVISIBLE
        buttons.addView(circleBtn(Icons34.CLOSE, alpha(Color.WHITE, 0.18f), Txt.delete) { finish(false) })
        buttons.addView(circleBtn(Icons34.FLIP, alpha(Color.WHITE, 0.18f), Tx6.camFlip) { flip() }, lp(WRAP, WRAP).apply { marginStart = a.dp(28); marginEnd = a.dp(28) })
        buttons.addView(circleBtn(Icons34.CHECK, s.primary, Txt.send) { finish(true) })
        addView(buttons, flp(MATCH, WRAP, Gravity.BOTTOM).apply { bottomMargin = a.dp(64) })
        alpha = 0f
        animate().alpha(1f).setDuration(160).start()
        preview.scaleX = 0.6f
        preview.scaleY = 0.6f
        preview.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(1.6f)).start()
    }

    private fun circleBtn(d: String, bg: Int, desc: String, click: () -> Unit): FrameLayout = FrameLayout(a).apply {
        background = rippleRound(Color.WHITE, a.dpf(28f), bg)
        contentDescription = desc
        isClickable = true
        setOnClickListener { click() }
        addView(SvgIcon(a, d, Color.WHITE), flp(a.dp(26), a.dp(26), Gravity.CENTER))
        layoutParams = lp(a.dp(56), a.dp(56))
    }

    /** Starts the camera and the recording at once. */
    fun begin() {
        Cam.provider(a) { p ->
            if (closed) return@provider
            if (p == null) return@provider fail()
            provider = p
            if (!bindAndRecord()) fail()
        }
    }

    private fun bindAndRecord(): Boolean {
        val p = provider ?: return false
        return try {
            p.unbindAll()
            val pv = Preview.Builder().build()
            pv.setSurfaceProvider(preview.surfaceProvider)
            val vc = VideoCapture.Builder(Cam.recorder(true)).setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY).build()
            p.bindToLifecycle(a, if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, pv, vc)
            videoCap = vc
            val f = File(File(a.filesDir, "outbox").apply { mkdirs() }, "round_" + System.currentTimeMillis() + ".mp4")
            file = f
            var pending = vc.output.prepareRecording(a, FileOutputOptions.Builder(f).build())
            if (Cam.granted(a, android.Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
            recording = pending.start(Cam.main) { ev -> onRecord(ev, f) }
            start = SystemClock.elapsedRealtime()
            tick()
            true
        } catch (e: Throwable) {
            Watch.caught(e, "v34_Camera.kt:round")
            false
        }
    }

    private val ticker = Runnable { tick() }

    private fun tick() {
        if (recording == null || closed) return
        val ms = SystemClock.elapsedRealtime() - start
        timeText.text = Cam.clock(ms)
        ringView.f = (ms.toFloat() / MAX_MS).coerceIn(0f, 1f)
        ringView.invalidate()
        if (ms >= MAX_MS) return finish(true)
        main.postDelayed(ticker, 100)
    }

    /** Finger moved while holding: far left throws it away, up locks it (hands free). */
    fun drag(dx: Float, dy: Float) {
        if (locked || closed) return
        val toLeft = if (a.rtl3) dx else -dx
        hintText.alpha = (1f - toLeft / a.dpf(140f)).coerceIn(0.2f, 1f)
        if (toLeft > a.dpf(140f)) return finish(false)
        if (-dy > a.dpf(96f)) lock()
    }

    fun lock() {
        if (locked || closed) return
        locked = true
        hintText.text = Tx6.roundLocked
        hintText.alpha = 1f
        buttons.visibility = View.VISIBLE
        buttons.alpha = 0f
        buttons.animate().alpha(1f).setDuration(180).start()
    }

    /** Finger lifted: sends, unless it was locked (then ✓ / ✕ decide). */
    fun release() {
        if (!locked) finish(true)
    }

    private fun flip() {
        // Switching cameras while recording would cut the clip: only before it really starts (first second).
        if (SystemClock.elapsedRealtime() - start > 1000 || recording == null) return
        front = !front
        val old = file
        file = null
        try { recording?.close() } catch (e: Throwable) {}
        recording = null
        old?.delete()
        bindAndRecord()
    }

    private fun fail() {
        a.errorNote(Tx6.camFailed)
        close()
    }

    fun finish(keep: Boolean) {
        if (closed) return
        if (recording == null && file == null) return close()
        send = keep && SystemClock.elapsedRealtime() - start >= 800
        main.removeCallbacks(ticker)
        val r = recording
        if (r == null) return close()
        try { r.stop() } catch (e: Throwable) { close() }
        hintText.text = if (send) Tx6.roundSaving else ""
    }

    private fun onRecord(ev: VideoRecordEvent, f: File) {
        if (ev !is VideoRecordEvent.Finalize) return
        // The clip of a camera that was switched away from: thrown away, recording goes on.
        if (f !== file) {
            f.delete()
            return
        }
        val dur = ev.recordingStats.recordedDurationNanos / 1_000_000L
        recording = null
        if (send && Cam.usable(ev, f) && dur >= 800) onDone(f, dur) else f.delete()
        close()
    }

    fun close() {
        if (closed) return
        closed = true
        main.removeCallbacksAndMessages(null)
        try { recording?.close() } catch (e: Throwable) {}
        try { provider?.unbindAll() } catch (e: Throwable) {}
        animate().alpha(0f).setDuration(160).withEndAction {
            (parent as? ViewGroup)?.removeView(this)
            onClose()
        }.start()
    }

    val isLocked: Boolean get() = locked
}

/** The first square of the picture sheet: the live camera (when allowed), tap to open the full camera. */
class CameraTile(private val a: BaseActivity) : FrameLayout(a) {
    private val preview = PreviewView(a)
    private var pv: Preview? = null
    private var provider: ProcessCameraProvider? = null

    init {
        setBackgroundColor(0xFF1C1C1E.toInt())
        preview.setScaleType(PreviewView.ScaleType.FILL_CENTER)
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE)
        addView(preview, flp(MATCH, MATCH))
        addView(SvgIcon(a, Icons34.CAMERA, Color.WHITE), flp(a.dp(30), a.dp(30), Gravity.CENTER))
        contentDescription = Tx6.camOpen
    }

    /** Only when the camera is already allowed (no permission pop-up just for a tile). */
    fun start() {
        if (pv != null || !Cam.granted(a, android.Manifest.permission.CAMERA) || !Cam.has(a)) return
        Cam.provider(a) { p ->
            if (p == null || !isAttachedToWindow) return@provider
            provider = p
            try {
                val prev = Preview.Builder().build()
                prev.setSurfaceProvider(preview.surfaceProvider)
                p.bindToLifecycle(a, CameraSelector.DEFAULT_BACK_CAMERA, prev)
                pv = prev
            } catch (e: Throwable) {
                Watch.caught(e, "v34_Camera.kt:tile")
            }
        }
    }

    fun stop() {
        val prev = pv ?: return
        pv = null
        try { provider?.unbind(prev) } catch (e: Throwable) {}
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}

/** The first few times the voice / round button is switched: a short line on what it now does. */
object RoundTip {
    fun maybe(a: V3Activity, round: Boolean) {
        val p = a.getSharedPreferences("passkal_v34", Context.MODE_PRIVATE)
        val n = p.getInt("round_tip", 0)
        if (n >= 4) return
        p.edit().putInt("round_tip", n + 1).apply()
        a.note(if (round) Tx6.roundModeOn else Tx6.voiceModeOn)
    }
}
