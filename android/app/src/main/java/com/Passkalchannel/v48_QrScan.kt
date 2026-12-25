// v48: scanning a Passkal QR code with the camera (or from a picture): a channel, a post or the app's own link opens at once.
// The decoding is ZXing's QR reader (com.google.zxing:core 3.5.4, Apache-2.0, github.com/zxing/zxing). Nothing leaves the phone.
package com.Passkalchannel

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.EnumMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.min

/** Reads one QR code from a camera frame or a picture; null when there is none. */
object QrRead {
    private fun reader(): MultiFormatReader = MultiFormatReader().apply {
        val h = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java)
        h[DecodeHintType.POSSIBLE_FORMATS] = listOf(BarcodeFormat.QR_CODE)
        h[DecodeHintType.TRY_HARDER] = true
        setHints(h)
    }

    private fun decode(r: MultiFormatReader, src: LuminanceSource): String? {
        // A light code on a dark card is read as well (the inverted picture second).
        for (v in 0..1) {
            try {
                return r.decodeWithState(BinaryBitmap(HybridBinarizer(if (v == 0) src else src.invert()))).text
            } catch (e: Throwable) {
            } finally {
                r.reset()
            }
        }
        return null
    }

    /** A camera frame's brightness plane (data = width x height bytes), looking at the square [left, top, side]. */
    fun frame(r: MultiFormatReader, data: ByteArray, w: Int, h: Int, left: Int, top: Int, side: Int): String? =
        decode(r, PlanarYUVLuminanceSource(data, w, h, left, top, side, side, false))

    fun newReader(): MultiFormatReader = reader()

    fun picture(b: Bitmap): String? {
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        return decode(reader(), RGBLuminanceSource(w, h, px))
    }

    /** A picture from the gallery, read at a sensible size (a big photo is never held whole). */
    fun picture(a: Activity, uri: android.net.Uri): String? {
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            a.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / sample > 1600) sample *= 2
            val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
            val b = a.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) } ?: return null
            try { picture(b) } finally { b.recycle() }
        } catch (e: Throwable) {
            Watch.caught(e, "v48_QrScan.kt:picture")
            null
        }
    }
}

/** The dimmed camera view with a rounded square window and corner marks, and a line moving through it. */
class QrScanFrame(private val a: V3Activity, private val accent: Int) : View(a) {
    private val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val corner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = a.dpf(4f); strokeCap = Paint.Cap.ROUND
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; strokeWidth = a.dpf(3f); strokeCap = Paint.Cap.ROUND }
    private val box = RectF()
    private val path = Path()
    private var t = 0f
    private var anim: android.animation.ValueAnimator? = null

    /** The window's square, in this view's own pixels. */
    fun window(): RectF = RectF(box)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val side = min(w, h) * 0.68f
        val cx = w / 2f
        val cy = h * 0.42f
        box.set(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1800
            repeatCount = android.animation.ValueAnimator.INFINITE
            repeatMode = android.animation.ValueAnimator.REVERSE
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val r = a.dpf(28f)
        path.reset()
        path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        path.addRoundRect(box, r, r, Path.Direction.CCW)
        c.drawPath(path, dim)
        val m = a.dpf(2f)
        val l = a.dpf(34f)
        val b = RectF(box.left + m, box.top + m, box.right - m, box.bottom - m)
        // Four corner marks that follow the window's rounded corners.
        val arc = RectF()
        fun mark(cx: Float, cy: Float, sx: Int, sy: Int, start: Float) {
            arc.set(if (sx < 0) cx else cx - 2 * r, if (sy < 0) cy else cy - 2 * r, if (sx < 0) cx + 2 * r else cx, if (sy < 0) cy + 2 * r else cy)
            val p = Path()
            p.moveTo(cx + sx * 0f, cy + sy * (r + l))
            p.lineTo(cx, cy + sy * r)
            p.arcTo(arc, start, 90f * (if (sx * sy < 0) 1 else -1) * -1f, false)
            p.lineTo(cx + sx * (r + l), cy)
            c.drawPath(p, corner)
        }
        val k = Path()
        val len = r + l
        // top-left
        k.moveTo(b.left, b.top + len); k.lineTo(b.left, b.top + r); k.arcTo(RectF(b.left, b.top, b.left + 2 * r, b.top + 2 * r), 180f, 90f); k.lineTo(b.left + len, b.top)
        // top-right
        k.moveTo(b.right - len, b.top); k.lineTo(b.right - r, b.top); k.arcTo(RectF(b.right - 2 * r, b.top, b.right, b.top + 2 * r), 270f, 90f); k.lineTo(b.right, b.top + len)
        // bottom-right
        k.moveTo(b.right, b.bottom - len); k.lineTo(b.right, b.bottom - r); k.arcTo(RectF(b.right - 2 * r, b.bottom - 2 * r, b.right, b.bottom), 0f, 90f); k.lineTo(b.right - len, b.bottom)
        // bottom-left
        k.moveTo(b.left + len, b.bottom); k.lineTo(b.left + r, b.bottom); k.arcTo(RectF(b.left, b.bottom - 2 * r, b.left + 2 * r, b.bottom), 90f, 90f); k.lineTo(b.left, b.bottom - len)
        c.drawPath(k, corner)
        val y = box.top + a.dpf(18f) + (box.height() - a.dpf(36f)) * t
        c.drawLine(box.left + a.dpf(22f), y, box.right - a.dpf(22f), y, line)
    }
}

class QrScanSheet(private val a: V3Activity) : MgSheet(a, 1f) {
    private val main = Handler(Looper.getMainLooper())
    private val preview = PreviewView(a)
    private val frame = QrScanFrame(a, s.accent)
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var pv: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var exec: ExecutorService? = null
    private var done = false
    private var torch = false
    private val hint = a.text(Tx48.qrHint, Ty.labelLarge, Color.WHITE, 2)
    private val flashIcon = SvgIcon(a, Icons34.FLASH_OFF, Color.WHITE)
    private val flashBtn = FrameLayout(a)

    init {
        content.setBackgroundColor(Color.BLACK)
        val stage = FrameLayout(a)
        preview.setScaleType(PreviewView.ScaleType.FILL_CENTER)
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE)
        stage.addView(preview, flp(MATCH, MATCH))
        stage.addView(frame, flp(MATCH, MATCH))
        val close = a.iconButton(R.drawable.ic_close, Color.WHITE, Txt.close) { close() }
        close.background = oval(0x55000000)
        stage.addView(close, flp(a.dp(44), a.dp(44), Gravity.TOP or Gravity.END).apply { setMargins(0, a.dp(8), a.dp(12), 0) })
        val title = a.text(Tx48.qrScan, Ty.titleMedium, Color.WHITE, 1)
        stage.addView(title, flp(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(a.dp(20), a.dp(18), 0, 0) })
        hint.gravity = Gravity.CENTER
        hint.setPadding(a.dp(18), a.dp(10), a.dp(18), a.dp(10))
        hint.background = rounded(0x99000000.toInt(), a.dpf(20f))
        stage.addView(hint, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = a.dp(132); leftMargin = a.dp(24); rightMargin = a.dp(24) })
        val bar = a.row().apply { gravity = Gravity.CENTER }
        flashBtn.background = oval(0x44FFFFFF)
        flashBtn.contentDescription = Tx48.qrFlash
        flashBtn.isClickable = true
        flashBtn.addView(flashIcon, flp(a.dp(26), a.dp(26), Gravity.CENTER))
        flashBtn.setOnClickListener { toggleTorch() }
        val gal = FrameLayout(a).apply {
            background = oval(0x44FFFFFF)
            contentDescription = Tx48.qrGallery
            isClickable = true
            addView(SvgIcon(a, Icons34.GALLERY, Color.WHITE), flp(a.dp(26), a.dp(26), Gravity.CENTER))
            setOnClickListener { fromGallery() }
        }
        bar.addView(gal, lp(a.dp(56), a.dp(56)))
        bar.addView(flashBtn, lp(a.dp(56), a.dp(56)).apply { marginStart = a.dp(28) })
        stage.addView(bar, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = a.dp(48) })
        content.addView(stage, flp(MATCH, MATCH))
        onClosed = { stop() }
    }

    override fun show() {
        super.show()
        if (!Cam.has(a)) {
            a.errorNote(Tx48.qrNoCamera)
            return
        }
        a.withPermission(android.Manifest.permission.CAMERA) { ok ->
            if (!ok) a.errorNote(Tx48.qrNeedCamera) else if (!done) start()
        }
    }

    private fun start() {
        Cam.provider(a) { p ->
            if (p == null || done) return@provider
            provider = p
            try {
                val pr = Preview.Builder().build()
                pr.setSurfaceProvider(preview.surfaceProvider)
                val an = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                val ex = Executors.newSingleThreadExecutor()
                val rd = QrRead.newReader()
                an.setAnalyzer(ex) { img ->
                    try {
                        if (!done) {
                            val pl = img.planes[0]
                            val buf = pl.buffer
                            val rs = pl.rowStride
                            val w = img.width
                            val h = img.height
                            val data = ByteArray(w * h)
                            if (rs == w) buf.get(data, 0, min(buf.remaining(), data.size))
                            else for (row in 0 until h) { buf.position(row * rs); buf.get(data, row * w, w) }
                            val side = (min(w, h) * 0.92f).toInt()
                            val text = QrRead.frame(rd, data, w, h, (w - side) / 2, (h - side) / 2, side)
                            if (text != null) main.post { found(text) }
                        }
                    } catch (e: Throwable) {
                    } finally {
                        img.close()
                    }
                }
                camera = p.bindToLifecycle(a, CameraSelector.DEFAULT_BACK_CAMERA, pr, an)
                pv = pr
                analysis = an
                exec = ex
                val flash = try { camera?.cameraInfo?.hasFlashUnit() == true } catch (e: Throwable) { false }
                flashBtn.visibility = if (flash) View.VISIBLE else View.GONE
            } catch (e: Throwable) {
                Watch.caught(e, "v48_QrScan.kt:start")
            }
        }
    }

    private fun toggleTorch() {
        torch = !torch
        try { camera?.cameraControl?.enableTorch(torch) } catch (e: Throwable) { torch = false }
        flashBtn.removeAllViews()
        flashBtn.addView(SvgIcon(a, if (torch) Icons34.FLASH_ON else Icons34.FLASH_OFF, Color.WHITE), flp(a.dp(26), a.dp(26), Gravity.CENTER))
        flashBtn.background = oval(if (torch) 0x88FFFFFF.toInt() else 0x44FFFFFF)
    }

    private fun fromGallery() {
        val i = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        a.launch(i) { code, data ->
            val uri = data?.data
            if (code != Activity.RESULT_OK || uri == null) return@launch
            Thread {
                val text = QrRead.picture(a, uri)
                a.runOnUiThread { if (text != null) found(text) else a.errorNote(Tx48.qrNone) }
            }.start()
        }
    }

    private fun stop() {
        done = true
        try { camera?.cameraControl?.enableTorch(false) } catch (e: Throwable) {}
        try { analysis?.clearAnalyzer() } catch (e: Throwable) {}
        try { pv?.let { provider?.unbind(it) } } catch (e: Throwable) {}
        try { analysis?.let { provider?.unbind(it) } } catch (e: Throwable) {}
        exec?.shutdown()
        exec = null
    }

    private fun found(text: String) {
        if (done) return
        done = true
        preview.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        close()
        QrRoute.open(a, text)
    }
}

/** What a scanned code does: Passkal's own links open inside the app; any other web link asks first; the rest is refused. */
object QrRoute {
    fun open(a: V3Activity, raw: String) {
        val t = raw.trim()
        val own = InternalLink.matches(t) || PostLinks.code(t) != null || Regex("^https://passkalcom\\.web\\.app(/.*)?$", RegexOption.IGNORE_CASE).matches(t)
        when {
            own -> LinkGuard.open(a, a.s, t)
            t.startsWith("https://") && Ents.linkOk(t) ->
                MgDialog.show(a, a.s, Tx48.qrOpenTitle, t, Tx48.open, Txt.cancel) { LinkGuard.open(a, a.s, t) }
            else -> a.errorNote(Tx48.qrUnknown)
        }
    }
}
