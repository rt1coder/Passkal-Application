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

/** The round shutter: white ring; a tap shoots, a long press records (it turns into a graphite square). */
class ShutterButton(ctx: Context) : View(ctx) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val prog = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeCap = Paint.Cap.ROUND }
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
        fill.color = if (rec > 0.5f) 0xFF202022.toInt() else Color.WHITE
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
        fun open(act: BaseActivity, report: Boolean = false, done: (kind: String, path: String, durMs: Long) -> Unit) {
            if (!Cam.has(act)) return act.snack(Tx6.camNone)
            act.withPermission(android.Manifest.permission.CAMERA) { ok ->
                if (!ok) return@withPermission act.snack(Tx6.camDenied)
                LockGate.expectExternal()
                act.launch(Intent(act, V34CameraActivity::class.java).putExtra("report", report)) { code, data ->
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
    private val reportMode by lazy { intent.getBooleanExtra("report", false) }
    private val maxMs get() = if (reportMode) 120_000L else MAX_MS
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
        timer.background = rounded(alpha(0xFF202022.toInt(), 0.85f), dpf(12f))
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
                    recording == null && !longStarted -> if (reportMode) startVideo() else takePhoto()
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
        shutter.progress = ms.toFloat() / maxMs
        if (ms >= maxMs) return stopVideo()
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
 * Round video message (from the mic button's place, like Telegram): a circle, up to 60 seconds with sound.
 * Hold to record; slide left to throw away, slide up to keep recording hands free. The camera can be
 * switched at any moment (the recording goes on), the flash is the lamp at the back and a white screen
 * at the front. Pause stops the clip and shows it to play and trim; the camera button records more onto it.
 */
class RoundRecorder(private val a: V3Activity, private val s: Mg, private val onDone: (File, Long, Long) -> Unit, private val onClose: () -> Unit) : FrameLayout(a) {
    companion object {
        const val MAX_MS = 60_000L
        private const val GREEN = 0xFF2FB344.toInt()
        private const val REC = 1
        private const val STOPPING = 2
        private const val REVIEW = 3
        private const val TO_REVIEW = 1
        private const val TO_SEND = 2
        private const val TO_DROP = 3
    }

    private val size = (a.resources.displayMetrics.widthPixels * 0.72f).toInt().coerceAtMost(a.dp(320))
    private val barH = a.dp(56)
    private val circle = FrameLayout(a)
    private val preview = PreviewView(a)
    private val player = android.view.TextureView(a)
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
            p.color = Color.WHITE
            c.drawArc(r, -90f, 360f * f.coerceIn(0f, 1f), false, p)
        }
    }
    private val dot = View(a).apply { background = rounded(Color.WHITE, a.dpf(5f)) }
    private val timeText = a.text("0:00,0", Ty.titleSmall, s.onSurface, 1)
    private val hintText = a.text(Tx6.roundHint, Ty.labelMedium, s.onSurfaceVariant, 1).apply {
        gravity = Gravity.CENTER
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    private val bar = a.row()
    private val reviewBar = a.row()
    private val trimHost = FrameLayout(a)
    private val tools = a.row()
    private val flashIcon = SvgIcon(a, Icons20.FLASH_OFF, Color.WHITE)
    private val pauseBtn: FrameLayout
    private val sendBtn: FrameLayout
    private val main = Handler(Looper.getMainLooper())
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var videoCap: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var current: File? = null
    private val parts = ArrayList<File>()
    private val partMs = ArrayList<Long>()
    private var segStart = 0L
    private var firstFront: Boolean? = null
    private var switchTo: Boolean? = null
    private var front = true
    private var flash = false
    private var locked = false
    private var state = 0
    private var after = 0
    private var closed = false
    private var handed = false
    private var trim: TrimBar? = null
    private var mp: android.media.MediaPlayer? = null
    private var surface: android.view.Surface? = null
    private var reviewFile: File? = null
    private val oldBrightness = a.window.attributes.screenBrightness

    init {
        setBackgroundColor(alpha(Color.BLACK, 0.82f))
        isClickable = true
        val oval = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setOval(0, 0, v.width, v.height)
        }
        circle.outlineProvider = oval
        circle.clipToOutline = true
        circle.setBackgroundColor(Color.BLACK)
        preview.setScaleType(PreviewView.ScaleType.FILL_CENTER)
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE)
        circle.addView(preview, flp(MATCH, MATCH))
        player.visibility = View.GONE
        circle.addView(player, flp(MATCH, MATCH))
        circle.setOnClickListener { if (state == REVIEW) togglePlay() }
        val ringSize = size + a.dp(14)
        addView(ringView, flp(ringSize, ringSize, Gravity.CENTER).apply { bottomMargin = a.dp(80) })
        addView(circle, flp(size, size, Gravity.CENTER).apply { bottomMargin = a.dp(80) })

        // Switch camera + flash: a small pill at the bottom corner.
        tools.gravity = Gravity.CENTER_VERTICAL
        tools.background = rounded(0x73000000, a.dpf(22f))
        tools.setPadding(a.dp(4), a.dp(2), a.dp(4), a.dp(2))
        tools.addView(toolBtn(SvgIcon(a, Icons20.FLIP, Color.WHITE), Tx6.camFlip) { flip() })
        tools.addView(toolBtn(flashIcon, Tx6.camFlash) { toggleFlash() })
        addView(tools, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { bottomMargin = barH + a.dp(16); marginStart = a.dp(16) })

        pauseBtn = FrameLayout(a).apply {
            background = rippleRound(Color.WHITE, a.dpf(24f), GREEN)
            elevation = a.dpf(3f)
            contentDescription = Tx35.roundPause
            isClickable = true
            setOnClickListener { stopTo(TO_REVIEW) }
            // v39: a green pill with its word (pause, then trim or record more), like the send button.
            val r = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(14), 0, a.dp(18), 0)
            }
            r.addView(SvgIcon(a, Icons20.PAUSE, Color.WHITE), android.widget.LinearLayout.LayoutParams(a.dp(22), a.dp(22)))
            r.addView(a.text(Tx35.roundPause, Ty.labelLarge, Color.WHITE, 1), android.widget.LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = a.dp(6) })
            addView(r, flp(WRAP, MATCH, Gravity.CENTER))
            visibility = View.INVISIBLE
        }
        addView(pauseBtn, flp(WRAP, a.dp(48), Gravity.BOTTOM or Gravity.END).apply { bottomMargin = barH + a.dp(16); marginEnd = a.dp(16) })

        // The bar at the bottom: red dot + time, "Cancel" (or how to cancel / lock), send.
        sendBtn = roundBtn(Icons20.SEND, GREEN, Txt.send) { if (state == REVIEW) sendReview() else stopTo(TO_SEND) }
        sendBtn.visibility = View.INVISIBLE
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(s.surface)
        bar.setPadding(a.dp(16), 0, a.dp(8), 0)
        bar.isClickable = true
        bar.addView(dot, lp(a.dp(10), a.dp(10)))
        bar.addView(timeText, lp(a.dp(72), WRAP).apply { marginStart = a.dp(8) })
        hintText.setOnClickListener { if (locked && state == REC) finish(false) }
        bar.addView(hintText, lp(0, WRAP, 1f))
        bar.addView(sendBtn)
        addView(bar, flp(MATCH, barH, Gravity.BOTTOM))

        // After pause: throw away, record more, the clip's strip to trim, send.
        reviewBar.gravity = Gravity.CENTER_VERTICAL
        reviewBar.setBackgroundColor(s.surface)
        reviewBar.setPadding(a.dp(4), 0, a.dp(8), 0)
        reviewBar.isClickable = true
        reviewBar.addView(a.iconButton(R.drawable.ic_delete, s.onSurfaceVariant, Txt.delete) { finish(false) })
        reviewBar.addView(toolBtn(SvgIcon(a, Icons20.CAMERA, s.onSurfaceVariant), Tx35.roundMore) { more() })
        trimHost.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, a.dpf(8f))
        }
        trimHost.clipToOutline = true
        reviewBar.addView(trimHost, lp(0, a.dp(40), 1f).apply { marginStart = a.dp(4); marginEnd = a.dp(8) })
        reviewBar.addView(roundBtn(Icons20.SEND, GREEN, Txt.send) { sendReview() })
        reviewBar.visibility = View.GONE
        addView(reviewBar, flp(MATCH, barH, Gravity.BOTTOM))

        player.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                surface = android.view.Surface(st)
                reviewFile?.let { playReview(it) }
            }
            override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                stopPlay()
                surface?.release()
                surface = null
                return true
            }
            override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
        }
        alpha = 0f
        animate().alpha(1f).setDuration(160).start()
        circle.scaleX = 0.6f
        circle.scaleY = 0.6f
        circle.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(1.6f)).start()
    }

    private fun toolBtn(icon: View, desc: String, click: () -> Unit): FrameLayout = FrameLayout(a).apply {
        background = rippleRound(Color.WHITE, a.dpf(20f))
        contentDescription = desc
        isClickable = true
        setOnClickListener { if (Once.ok("round_tool", 400)) click() }
        addView(icon, flp(a.dp(22), a.dp(22), Gravity.CENTER))
        layoutParams = lp(a.dp(40), a.dp(40))
    }

    private fun roundBtn(d: String, bg: Int, desc: String, click: () -> Unit): FrameLayout = FrameLayout(a).apply {
        background = rippleRound(Color.WHITE, a.dpf(20f), bg)
        contentDescription = desc
        isClickable = true
        setOnClickListener { if (Once.ok("round_send", 600)) click() }
        addView(SvgIcon(a, d, Color.WHITE), flp(a.dp(20), a.dp(20), Gravity.CENTER))
        layoutParams = lp(a.dp(40), a.dp(40))
    }

    /** Starts the camera and the recording at once. */
    fun begin() {
        Cam.provider(a) { p ->
            if (closed) return@provider
            if (p == null) return@provider fail()
            provider = p
            if (!bind() || !startPart()) fail()
        }
    }

    private fun bind(): Boolean {
        val p = provider ?: return false
        return try {
            p.unbindAll()
            val pv = Preview.Builder().build()
            pv.setSurfaceProvider(preview.surfaceProvider)
            val vc = videoCap ?: VideoCapture.Builder(Cam.recorder(true)).setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY).build().also { videoCap = it }
            camera = p.bindToLifecycle(a, if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, pv, vc)
            applyFlash()
            true
        } catch (e: Throwable) {
            Watch.caught(e, "v34_Camera.kt:roundBind")
            false
        }
    }

    /**
     * A new part of the clip. A later part starts on the camera of the first one (so the parts can be
     * glued without re-encoding), then moves to the chosen camera at once.
     */
    @androidx.annotation.OptIn(markerClass = [androidx.camera.video.ExperimentalPersistentRecording::class])
    private fun startPart(): Boolean {
        val vc = videoCap ?: return false
        val want = front
        val first = firstFront
        if (first != null && first != front) {
            front = first
            if (!bind()) {
                front = want
                bind()
            }
        }
        return try {
            val f = File(File(a.filesDir, "outbox").apply { mkdirs() }, "round_" + System.currentTimeMillis() + "_" + parts.size + ".mp4")
            current = f
            var pending = vc.output.prepareRecording(a, FileOutputOptions.Builder(f).build()).asPersistentRecording()
            if (Cam.granted(a, android.Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
            switchTo = if (front != want) want else null
            recording = pending.start(Cam.main) { ev -> onRecord(ev, f) }
            if (firstFront == null) firstFront = front
            segStart = SystemClock.elapsedRealtime()
            state = REC
            showRecording()
            tick()
            true
        } catch (e: Throwable) {
            Watch.caught(e, "v34_Camera.kt:round")
            current = null
            false
        }
    }

    private val ticker = Runnable { tick() }

    private fun recordedMs(): Long = partMs.sum() + if (state == REC) SystemClock.elapsedRealtime() - segStart else 0L

    private fun tick() {
        if (state != REC || closed) return
        val ms = recordedMs()
        timeText.text = clock10(ms)
        dot.alpha = if ((ms / 500) % 2 == 0L) 1f else 0.25f
        ringView.f = ms.toFloat() / MAX_MS
        ringView.invalidate()
        if (ms >= MAX_MS) return stopTo(if (locked) TO_REVIEW else TO_SEND)
        main.postDelayed(ticker, 100)
    }

    private fun clock10(ms: Long): String = String.format(Locale.US, "%d:%02d,%d", ms / 60000, (ms / 1000) % 60, (ms / 100) % 10)

    /** Finger moved while holding: far left throws it away, up locks it (hands free). */
    fun drag(dx: Float, dy: Float) {
        if (locked || closed || state != REC) return
        val toLeft = if (a.rtl3) dx else -dx
        hintText.alpha = (1f - toLeft / a.dpf(140f)).coerceIn(0.2f, 1f)
        if (toLeft > a.dpf(140f)) return finish(false)
        if (-dy > a.dpf(96f)) lock()
    }

    fun lock() {
        if (locked || closed) return
        locked = true
        hintText.text = Txt.cancel
        hintText.setTextColor(s.primary)
        hintText.alpha = 1f
        hintText.isClickable = true
        sendBtn.visibility = View.VISIBLE
        pauseBtn.visibility = View.VISIBLE
        pauseBtn.alpha = 0f
        pauseBtn.animate().alpha(1f).setDuration(180).start()
    }

    /** Finger lifted: sends, unless it was locked (then the buttons decide). */
    fun release() {
        if (!locked && state == REC) stopTo(TO_SEND)
    }

    /** The screen went away (call, home): the clip stops and waits to be played, trimmed or sent. */
    fun background() {
        when (state) {
            REC -> stopTo(TO_REVIEW)
            REVIEW -> try { mp?.pause() } catch (e: Throwable) {}
        }
    }

    private fun flip() {
        if (closed || state == STOPPING) return
        front = !front
        if (!bind()) {
            front = !front
            bind()
            a.errorNote(Tx6.camFailed)
        }
    }

    private fun toggleFlash() {
        flash = !flash
        flashIcon.set(if (flash) Icons20.FLASH else Icons20.FLASH_OFF)
        applyFlash()
    }

    /** The back camera lights its lamp; the front one turns the screen white and bright around the circle. */
    private fun applyFlash() {
        val cam = camera
        val screen = flash && front && state != REVIEW
        try {
            if (cam != null && cam.cameraInfo.hasFlashUnit()) cam.cameraControl.enableTorch(flash && !front && state != REVIEW)
        } catch (e: Throwable) {}
        setBackgroundColor(if (screen) Color.WHITE else alpha(Color.BLACK, 0.82f))
        try {
            val lp = a.window.attributes
            lp.screenBrightness = if (screen) 1f else oldBrightness
            a.window.attributes = lp
        } catch (e: Throwable) {}
    }

    private fun showRecording() {
        stopPlay()
        reviewFile = null
        player.visibility = View.GONE
        reviewBar.visibility = View.GONE
        bar.visibility = View.VISIBLE
        tools.visibility = View.VISIBLE
        if (locked) pauseBtn.visibility = View.VISIBLE
        trimHost.removeAllViews()
        trim = null
        applyFlash()
    }

    private fun stopTo(next: Int) {
        if (state != REC || closed) return
        after = next
        state = STOPPING
        main.removeCallbacks(ticker)
        pauseBtn.visibility = View.INVISIBLE
        if (next == TO_SEND) hintText.text = Tx6.roundSaving
        val r = recording ?: return settle()
        try { r.stop() } catch (e: Throwable) { recording = null; current = null; settle() }
    }

    private fun onRecord(ev: VideoRecordEvent, f: File) {
        if (f !== current) {
            if (ev is VideoRecordEvent.Finalize) f.delete()
            return
        }
        if (ev is VideoRecordEvent.Start) {
            // A later part began on the first part's camera: now to the one chosen.
            val to = switchTo ?: return
            switchTo = null
            val r = recording
            try { r?.pause() } catch (e: Throwable) {}
            front = to
            if (!bind()) {
                front = !to
                bind()
            }
            try { r?.resume() } catch (e: Throwable) {}
            return
        }
        if (ev !is VideoRecordEvent.Finalize) return
        val dur = (ev.recordingStats.recordedDurationNanos / 1_000_000L)
        recording = null
        current = null
        if (Cam.usable(ev, f) && dur >= 300) {
            parts.add(f)
            partMs.add(dur)
        } else f.delete()
        if (closed) return dropAll()
        if (state == REC) {
            // Stopped by itself (no space, camera lost): keep what there is.
            main.removeCallbacks(ticker)
            state = STOPPING
            after = TO_REVIEW
        }
        settle()
    }

    /** The clip stopped: to the player, out, or into the bin. */
    private fun settle() {
        if (closed) return
        val next = after
        after = 0
        if (next == TO_DROP || parts.isEmpty()) {
            dropAll()
            return close()
        }
        if (next == TO_SEND && partMs.sum() < 800) {
            dropAll()
            return close()
        }
        glue { file ->
            if (closed) return@glue
            if (next == TO_SEND) sendParts(0L, -1L) else review(file)
        }
    }

    /** Several parts become one file (same camera settings: no re-encoding). */
    private fun glue(done: (File) -> Unit) {
        if (parts.size == 1) return done(parts[0])
        val list = ArrayList(parts)
        val out = File(File(a.filesDir, "outbox"), "round_" + System.currentTimeMillis() + "_all.mp4")
        Thread {
            val ok = Mp4Join.join(list, out)
            main.post {
                if (closed) {
                    out.delete()
                    return@post
                }
                if (ok) {
                    val total = partMs.sum()
                    list.forEach { it.delete() }
                    parts.clear()
                    partMs.clear()
                    parts.add(out)
                    partMs.add(total)
                }
                done(parts.last())
            }
        }.start()
    }

    private fun review(f: File) {
        state = REVIEW
        reviewFile = f
        // v38: the camera lets go while the clip plays and its strip is made (camera + player + frame reader at
        // once crashed some phones' video hardware, natively).
        applyFlash()
        try { provider?.unbindAll() } catch (e: Throwable) {}
        camera = null
        bar.visibility = View.GONE
        tools.visibility = View.INVISIBLE
        pauseBtn.visibility = View.INVISIBLE
        reviewBar.visibility = View.VISIBLE
        applyFlash()
        val ms = partMs.last()
        val t = TrimBar(a, s, f.absolutePath, ms)
        // v39: moving the strip pauses the clip and jumps only to nearby key frames, a few times a second
        // (a seek on every finger move jammed the player and garbled the picture); letting go plays from the start.
        t.onDrag = { at -> scrub(at) }
        t.onChange = { st, _ ->
            scrubbing = false
            try {
                mp?.let {
                    if (android.os.Build.VERSION.SDK_INT >= 26) it.seekTo(st, android.media.MediaPlayer.SEEK_CLOSEST) else it.seekTo(st.toInt())
                    it.start()
                }
            } catch (e: Throwable) {}
        }
        trimHost.removeAllViews()
        trimHost.addView(t, flp(MATCH, MATCH))
        trim = t
        player.visibility = View.VISIBLE
        if (surface != null) playReview(f)
    }

    private fun playReview(f: File) {
        stopPlay()
        val sf = surface ?: return
        try {
            val p = android.media.MediaPlayer()
            p.setDataSource(f.absolutePath)
            p.setSurface(sf)
            p.setOnVideoSizeChangedListener { _, w, h -> fill(w, h) }
            p.setOnPreparedListener {
                if (mp !== it) return@setOnPreparedListener
                it.seekTo((trim?.start ?: 0L).toInt())
                it.start()
                loop()
            }
            p.setOnCompletionListener { if (mp === it) { it.seekTo((trim?.start ?: 0L).toInt()); it.start() } }
            p.setOnErrorListener { _, _, _ -> true }
            p.prepareAsync()
            mp = p
        } catch (e: Throwable) {
            Watch.caught(e, "v34_Camera.kt:roundPlay")
        }
    }

    /** Fills the circle with the middle of the picture (no stretching). */
    private fun fill(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val m = android.graphics.Matrix()
        val r = w.toFloat() / h
        if (r < 1f) m.setScale(1f, 1f / r, size / 2f, size / 2f) else m.setScale(r, 1f, size / 2f, size / 2f)
        player.setTransform(m)
    }

    private val looper = Runnable { loop() }
    private var scrubbing = false
    private var lastSeek = 0L

    private fun scrub(at: Long) {
        val p = mp ?: return
        scrubbing = true
        try {
            if (p.isPlaying) p.pause()
            val now = SystemClock.uptimeMillis()
            if (now - lastSeek < 90) return
            lastSeek = now
            if (android.os.Build.VERSION.SDK_INT >= 26) p.seekTo(at, android.media.MediaPlayer.SEEK_PREVIOUS_SYNC) else p.seekTo(at.toInt())
        } catch (e: Throwable) {}
    }

    private fun loop() {
        main.removeCallbacks(looper)
        val p = mp ?: return
        val t = trim
        try {
            val pos = p.currentPosition.toLong()
            if (t != null && !scrubbing) {
                if (pos >= t.end || pos < t.start - 300) p.seekTo(t.start.toInt())
                t.playhead = pos
                ringView.f = (pos - t.start).toFloat() / maxOf(1L, t.end - t.start)
                ringView.invalidate()
            }
        } catch (e: Throwable) {}
        if (state == REVIEW) main.postDelayed(looper, 40)
    }

    private fun togglePlay() {
        val p = mp ?: return
        try { if (p.isPlaying) p.pause() else p.start() } catch (e: Throwable) {}
    }

    private fun stopPlay() {
        main.removeCallbacks(looper)
        val p = mp ?: return
        mp = null
        try { p.release() } catch (e: Throwable) {}
    }

    /** The camera button after pause: records more onto the same clip. */
    private fun more() {
        if (state != REVIEW || closed) return
        if (partMs.sum() >= MAX_MS - 500) return a.note(Tx35.roundFull)
        state = 0
        stopPlay()
        if (!bind() || !startPart()) {
            state = REVIEW
            a.errorNote(Tx6.camFailed)
        }
    }

    private fun sendReview() {
        if (state != REVIEW) return
        val t = trim
        sendParts(t?.start ?: 0L, t?.end ?: -1L)
    }

    /** Out to the channel (when the parts couldn't be glued, they go one after the other). */
    private fun sendParts(st: Long, en: Long) {
        if (handed) return
        handed = true
        stopPlay()
        val n = parts.size
        for (i in 0 until n) {
            val last = i == n - 1
            val len = partMs[i]
            onDone(parts[i], if (last) st.coerceIn(0L, len) else 0L, if (last && en > 0) en.coerceAtMost(len) else len)
        }
        parts.clear()
        partMs.clear()
        close()
    }

    private fun dropAll() {
        parts.forEach { it.delete() }
        parts.clear()
        partMs.clear()
        current?.delete()
    }

    private fun fail() {
        a.errorNote(Tx6.camFailed)
        close()
    }

    fun finish(keep: Boolean) {
        if (closed) return
        when (state) {
            REC -> stopTo(if (keep) TO_SEND else TO_DROP)
            REVIEW -> if (keep) sendReview() else { dropAll(); close() }
            STOPPING -> if (!keep) after = TO_DROP
            else -> close()
        }
    }

    fun close() {
        if (closed) return
        closed = true
        main.removeCallbacksAndMessages(null)
        stopPlay()
        try { recording?.close() } catch (e: Throwable) {}
        recording = null
        try { if (camera?.cameraInfo?.hasFlashUnit() == true) camera?.cameraControl?.enableTorch(false) } catch (e: Throwable) {}
        try { provider?.unbindAll() } catch (e: Throwable) {}
        try {
            val lp = a.window.attributes
            lp.screenBrightness = oldBrightness
            a.window.attributes = lp
        } catch (e: Throwable) {}
        if (!handed) dropAll()
        animate().alpha(0f).setDuration(160).withEndAction {
            (parent as? ViewGroup)?.removeView(this)
            onClose()
        }.start()
    }

    val isLocked: Boolean get() = locked
}

/** Glues parts of one round video recorded with the same camera settings (no re-encoding). */
object Mp4Join {
    private fun track(e: android.media.MediaExtractor, prefix: String): Int {
        for (i in 0 until e.trackCount) if (e.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME)?.startsWith(prefix) == true) return i
        return -1
    }

    private fun bytes(f: android.media.MediaFormat, k: String): java.nio.ByteBuffer? =
        if (f.containsKey(k)) f.getByteBuffer(k)?.duplicate()?.apply { rewind() } else null

    private fun int(f: android.media.MediaFormat, k: String): Int = if (f.containsKey(k)) f.getInteger(k) else -1

    private fun same(x: android.media.MediaFormat, y: android.media.MediaFormat): Boolean {
        val mf = android.media.MediaFormat.KEY_MIME
        if (x.getString(mf) != y.getString(mf)) return false
        for (k in listOf(android.media.MediaFormat.KEY_WIDTH, android.media.MediaFormat.KEY_HEIGHT, android.media.MediaFormat.KEY_SAMPLE_RATE, android.media.MediaFormat.KEY_CHANNEL_COUNT)) {
            if (int(x, k) != int(y, k)) return false
        }
        for (k in listOf("csd-0", "csd-1")) if (bytes(x, k) != bytes(y, k)) return false
        return true
    }

    private fun rotation(f: File): Int {
        val r = android.media.MediaMetadataRetriever()
        return try {
            r.setDataSource(f.absolutePath)
            r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        } catch (e: Throwable) {
            0
        } finally {
            try { r.release() } catch (e: Throwable) {}
        }
    }

    fun join(parts: List<File>, out: File): Boolean {
        val exs = ArrayList<android.media.MediaExtractor>()
        var mux: android.media.MediaMuxer? = null
        try {
            for (f in parts) exs.add(android.media.MediaExtractor().apply { setDataSource(f.absolutePath) })
            val v0 = track(exs[0], "video/")
            if (v0 < 0) return false
            val fv = exs[0].getTrackFormat(v0)
            val withAudio = exs.all { track(it, "audio/") >= 0 }
            val fa = if (withAudio) exs[0].getTrackFormat(track(exs[0], "audio/")) else null
            val rot = rotation(parts[0])
            for (k in 1 until exs.size) {
                val e = exs[k]
                val v = track(e, "video/")
                if (v < 0 || !same(fv, e.getTrackFormat(v)) || rotation(parts[k]) != rot) return false
                if (fa != null && !same(fa, e.getTrackFormat(track(e, "audio/")))) return false
            }
            val m = android.media.MediaMuxer(out.absolutePath, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            mux = m
            m.setOrientationHint(rot)
            val tv = m.addTrack(fv)
            val ta = if (fa != null) m.addTrack(fa) else -1
            m.start()
            val buf = java.nio.ByteBuffer.allocate(4 shl 20)
            val info = android.media.MediaCodec.BufferInfo()
            var base = 0L
            for (e in exs) {
                val pairs = ArrayList<Pair<Int, Int>>()
                pairs.add(track(e, "video/") to tv)
                if (ta >= 0) pairs.add(track(e, "audio/") to ta)
                // The part's own clock starts at its earliest sample (keeps sound and picture together).
                var first = Long.MAX_VALUE
                for ((src, _) in pairs) {
                    e.selectTrack(src)
                    e.seekTo(0L, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    if (e.sampleTime >= 0) first = minOf(first, e.sampleTime)
                    e.unselectTrack(src)
                }
                if (first == Long.MAX_VALUE) continue
                var end = base
                for ((src, dst) in pairs) {
                    e.selectTrack(src)
                    e.seekTo(0L, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    while (true) {
                        val n = e.readSampleData(buf, 0)
                        if (n < 0) break
                        val t = base + (e.sampleTime - first).coerceAtLeast(0L)
                        val key = (e.sampleFlags and android.media.MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        info.set(0, n, t, if (key) android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        m.writeSampleData(dst, buf, info)
                        if (t > end) end = t
                        e.advance()
                    }
                    e.unselectTrack(src)
                }
                base = end + 33_333L
            }
            m.stop()
            return out.length() > 2048
        } catch (t: Throwable) {
            Watch.caught(t, "v34_Camera.kt:join")
            return false
        } finally {
            try { mux?.release() } catch (e: Throwable) {}
            exs.forEach { try { it.release() } catch (e: Throwable) {} }
            if (out.exists() && out.length() <= 2048) out.delete()
        }
    }
}

/** The first square of the picture sheet: the live camera (when allowed), tap to open the full camera. */
class CameraTile(private val a: BaseActivity) : FrameLayout(a) {
    private val preview = PreviewView(a)
    private var pv: Preview? = null
    private var provider: ProcessCameraProvider? = null

    private companion object {
        var liveProv: ProcessCameraProvider? = null
        var livePrev: Preview? = null
        fun drop() {
            val pr = livePrev
            livePrev = null
            try { if (pr != null) liveProv?.unbind(pr) } catch (e: Throwable) {}
        }
    }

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
                drop()
                val prev = Preview.Builder().build()
                prev.setSurfaceProvider(preview.surfaceProvider)
                p.bindToLifecycle(a, CameraSelector.DEFAULT_BACK_CAMERA, prev)
                pv = prev
                liveProv = p
                livePrev = prev
            } catch (e: Throwable) {
                Watch.caught(e, "v34_Camera.kt:tile")
            }
        }
    }

    fun stop() {
        val prev = pv ?: return
        pv = null
        try { provider?.unbind(prev) } catch (e: Throwable) {}
        if (livePrev === prev) livePrev = null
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
