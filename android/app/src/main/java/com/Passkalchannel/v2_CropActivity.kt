// Photo editor screen (Telegram-style): Crop tab (straighten wheel, turn 90°, aspect ratios, resize the
// frame, pinch / double-tap zoom) and Adjust tab (brightness, contrast, saturation, warmth).
// Profile and channel photos open it in circle mode. Returns the saved picture's path.
package com.Passkalchannel

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object PhotoEditor {
    fun intent(ctx: Context, uri: Uri, circle: Boolean = false, maxSide: Int = if (circle) 800 else 1600): Intent =
        Intent(ctx, CropActivity::class.java)
            .putExtra("uri", uri.toString())
            .putExtra("circle", circle)
            .putExtra("max", maxSide)

    fun intent(ctx: Context, path: String, circle: Boolean = false): Intent =
        intent(ctx, Uri.fromFile(File(path)), circle)

    /** The edited picture's path from the result, or null if the editor was closed. */
    fun result(resultCode: Int, data: Intent?): String? =
        if (resultCode == Activity.RESULT_OK) data?.getStringExtra("path") else null
}

class CropActivity : BaseActivity() {
    private lateinit var cropView: CropView
    private lateinit var wheel: RotationWheel
    private lateinit var resetButton: TextView
    private lateinit var cropTools: LinearLayout
    private lateinit var adjustTools: LinearLayout
    private lateinit var loading: LoadingIndicator
    private lateinit var doneButton: LinearLayout
    private lateinit var slider: MgSlider
    private lateinit var valueLabel: TextView
    private val tabs = ArrayList<EditorTab>()
    private val chips = ArrayList<AdjustChip>()
    private var tool = 0
    private var busy = false
    private var circle = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        s = darkScheme()
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        circle = intent.getBooleanExtra("circle", false)
        val root = column()
        root.setBackgroundColor(Color.BLACK)

        // Top: close on the start, Reset on the end (only shows once something changed).
        val top = topBar(Color.BLACK)
        top.addView(iconButton(R.drawable.ic_close, Color.WHITE, Txt.cancel) { cancel() })
        top.addView(View(this), lp(0, 1, 1f))
        resetButton = textButton(Txt.reset, s) { resetAll() }.apply {
            alpha = 0f
            visibility = View.INVISIBLE
        }
        top.addView(resetButton, lp(WRAP, WRAP).apply { marginEnd = dp(8) })
        root.addView(top)

        val stage = FrameLayout(this)
        cropView = CropView(this, s.primary, circle)
        cropView.onChanged = { refreshReset() }
        stage.addView(cropView, flp(MATCH, MATCH))
        loading = LoadingIndicator(this, s.primary)
        stage.addView(loading, flp(dp(48), dp(48), Gravity.CENTER))
        root.addView(stage, lp(MATCH, 0, 1f))

        val toolBox = FrameLayout(this)
        cropTools = buildCropTools()
        adjustTools = buildAdjustTools()
        adjustTools.visibility = View.GONE
        toolBox.addView(cropTools, flp(MATCH, WRAP, Gravity.CENTER))
        toolBox.addView(adjustTools, flp(MATCH, WRAP, Gravity.CENTER))
        root.addView(toolBox, lp(MATCH, dp(132)))

        val bottom = row().apply { setPadding(dp(16), dp(8), dp(16), dp(16)) }
        val tabRow = row().apply {
            background = rounded(0x1FFFFFFF, dpf(24f))
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        tabs.add(EditorTab(this, s, R.drawable.ic_crop, Txt.crop) { selectTab(0) })
        tabs.add(EditorTab(this, s, R.drawable.ic_tune, Txt.adjust) { selectTab(1) })
        tabs.forEach { tabRow.addView(it, lp(WRAP, dp(40))) }
        bottom.addView(tabRow)
        bottom.addView(View(this), lp(0, 1, 1f))
        doneButton = row().apply {
            gravity = Gravity.CENTER
            background = rippleRound(s.onPrimary, dpf(24f), s.primary)
            setPadding(dp(16), 0, dp(20), 0)
            isClickable = true
            contentDescription = Txt.done
            setOnClickListener { finishEditing() }
            addView(icon(R.drawable.ic_check, s.onPrimary, 20))
            addView(text(Txt.done, Ty.labelLarge, s.onPrimary), lp(WRAP, WRAP).apply { marginStart = dp(8) })
        }
        bottom.addView(doneButton, lp(WRAP, dp(48)))
        root.addView(bottom)

        setScreen(root, Color.BLACK, Color.BLACK)
        tabs[0].mark(true, false)

        // Enter: picture zooms in, tools rise one after another.
        cropView.alpha = 0f
        listOf(toolBox, bottom).forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = dpf(24f)
            v.animate().alpha(1f).translationY(0f).setStartDelay(80L + i * 60L).setDuration(320)
                .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }
        loadPicture()
    }

    private fun buildCropTools(): LinearLayout {
        val col = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val r = row().apply { setPadding(dp(8), 0, dp(8), 0) }
        r.addView(iconButton(R.drawable.ic_rotate_90, Color.WHITE, Txt.rotate) {
            cropView.rotate90()
            wheel.setAngle(cropView.straightenAngle)
        })
        wheel = RotationWheel(this, s.primary)
        wheel.onStart = { cropView.beginStraighten() }
        wheel.onChange = { cropView.setStraighten(it) }
        wheel.onEnd = { cropView.endStraighten() }
        r.addView(wheel, lp(0, dp(72), 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        val aspectBtn = iconButton(R.drawable.ic_aspect_ratio, Color.WHITE, Txt.aspectRatio) { showAspects() }
        if (circle) aspectBtn.visibility = View.INVISIBLE
        r.addView(aspectBtn)
        col.addView(r, lp(MATCH, WRAP))
        return col
    }

    private fun buildAdjustTools(): LinearLayout {
        val col = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        valueLabel = text("0", Ty.titleSmall, Color.WHITE).apply { gravity = Gravity.CENTER }
        col.addView(valueLabel, lp(MATCH, WRAP))
        slider = MgSlider(this, s.primary)
        slider.onChange = { v ->
            when (tool) {
                0 -> cropView.adjust.brightness = v
                1 -> cropView.adjust.contrast = v
                2 -> cropView.adjust.saturation = v
                else -> cropView.adjust.warmth = v
            }
            showValue(v)
            chips[tool].setDot(v != 0f)
            cropView.refreshAdjust()
        }
        col.addView(slider, lp(MATCH, dp(44)).apply { marginStart = dp(16); marginEnd = dp(16) })
        val chipRow = row().apply { gravity = Gravity.CENTER }
        listOf(
            R.drawable.ic_brightness to Txt.brightness,
            R.drawable.ic_contrast to Txt.contrast,
            R.drawable.ic_saturation to Txt.saturation,
            R.drawable.ic_warmth to Txt.warmth,
        ).forEachIndexed { i, (ic, label) ->
            val c = AdjustChip(this, s, ic, label) { selectTool(i) }
            chips.add(c)
            chipRow.addView(c, lp(0, WRAP, 1f))
        }
        col.addView(chipRow, lp(MATCH, WRAP).apply { topMargin = dp(4); marginStart = dp(8); marginEnd = dp(8) })
        chips[0].mark(true)
        return col
    }

    private fun showValue(v: Float) {
        val n = (v * 100).roundToInt()
        valueLabel.text = if (n > 0) "+$n" else "$n"
    }

    private fun selectTool(i: Int) {
        tool = i
        chips.forEachIndexed { k, c -> c.mark(k == i) }
        val v = when (i) {
            0 -> cropView.adjust.brightness
            1 -> cropView.adjust.contrast
            2 -> cropView.adjust.saturation
            else -> cropView.adjust.warmth
        }
        slider.setValue(v)
        showValue(v)
    }

    private fun selectTab(i: Int) {
        val show = if (i == 0) cropTools else adjustTools
        val hide = if (i == 0) adjustTools else cropTools
        tabs.forEachIndexed { k, t -> t.mark(k == i, true) }
        if (show.visibility == View.VISIBLE) return
        hide.animate().alpha(0f).translationY(dpf(12f)).setDuration(120).withEndAction {
            hide.visibility = View.GONE
            show.visibility = View.VISIBLE
            show.alpha = 0f
            show.translationY = dpf(12f)
            show.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }.start()
    }

    private fun showAspects() {
        AspectSheet(this, cropView.aspect, cropView.originalAspect()) { cropView.setAspect(it) }.show()
    }

    private fun refreshReset() {
        val on = cropView.isChanged
        if (on == (resetButton.visibility == View.VISIBLE && resetButton.alpha > 0.5f)) return
        if (on) {
            resetButton.visibility = View.VISIBLE
            resetButton.animate().alpha(1f).setDuration(150).start()
        } else {
            resetButton.animate().alpha(0f).setDuration(150).withEndAction { resetButton.visibility = View.INVISIBLE }.start()
        }
    }

    private fun resetAll() {
        cropView.adjust.reset()
        cropView.refreshAdjust()
        chips.forEach { it.setDot(false) }
        selectTool(tool)
        wheel.setAngle(0f)
        cropView.reset()
    }

    private fun loadPicture() {
        val uri = Uri.parse(intent.getStringExtra("uri") ?: "")
        Thread {
            val b = decode(uri, 2560)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                loading.visibility = View.GONE
                if (b == null) {
                    snack(Txt.cantOpenPhoto)
                    cropView.postDelayed({ cancel() }, 1200)
                } else {
                    cropView.setBitmap(b)
                    cropView.scaleX = 0.94f
                    cropView.scaleY = 0.94f
                    cropView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
                        .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
                }
            }
        }.start()
    }

    /** Decodes the picture upright (EXIF), at most [maxSide] px on the long side. */
    private fun decode(uri: Uri, maxSide: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        var bmp = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
        if (bmp != null) {
            val deg = if (Build.VERSION.SDK_INT >= 24) {
                try {
                    contentResolver.openInputStream(uri)?.use {
                        when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                            ExifInterface.ORIENTATION_ROTATE_90 -> 90
                            ExifInterface.ORIENTATION_ROTATE_180 -> 180
                            ExifInterface.ORIENTATION_ROTATE_270 -> 270
                            else -> 0
                        }
                    } ?: 0
                } catch (e: Throwable) { Watch.caught(e, "v2_CropActivity.kt:288");
                    0
                }
            } else {
                0
            }
            val k = min(1f, maxSide.toFloat() / max(bmp.width, bmp.height))
            if (deg != 0 || k < 1f) {
                val m = Matrix()
                m.postScale(k, k)
                m.postRotate(deg.toFloat())
                val turned = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                if (turned !== bmp) bmp.recycle()
                bmp = turned
            }
        }
        bmp
    } catch (e: Throwable) { Watch.caught(e, "v2_CropActivity.kt:305");
        null
    }

    private fun finishEditing() {
        if (busy || loading.visibility == View.VISIBLE) return
        busy = true
        doneButton.isClickable = false
        doneButton.animate().alpha(0.5f).setDuration(120).start()
        loading.visibility = View.VISIBLE
        loading.alpha = 0f
        loading.fadeTo(1f, 150)
        val maxSide = intent.getIntExtra("max", 1600)
        Thread {
            val out = try {
                val bmp = cropView.render(maxSide)
                if (bmp == null) {
                    null
                } else {
                    val dir = File(filesDir, "images").apply { mkdirs() }
                    val file = File(dir, UUID.randomUUID().toString() + ".jpg")
                    FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    bmp.recycle()
                    file.absolutePath
                }
            } catch (e: Throwable) { Watch.caught(e, "v2_CropActivity.kt:330");
                null
            }
            runOnUiThread {
                if (out == null) {
                    busy = false
                    doneButton.isClickable = true
                    doneButton.animate().alpha(1f).setDuration(120).start()
                    loading.visibility = View.GONE
                    snack(Txt.saveFailed)
                } else {
                    setResult(Activity.RESULT_OK, Intent().putExtra("path", out))
                    finish()
                    @Suppress("DEPRECATION")
                    overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                }
            }
        }.start()
    }

    private fun cancel() {
        setResult(Activity.RESULT_CANCELED)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!busy) cancel()
    }
}

/** Pill tab of the editor's bottom bar: the selected one gets a tonal pill behind icon + label. */
class EditorTab(ctx: Context, private val s: Mg, iconRes: Int, label: String, onClick: () -> Unit) : FrameLayout(ctx) {
    private val pill = View(ctx)
    private val iconView = ctx.icon(iconRes, Color.WHITE, 20)
    private val labelView = ctx.text(label, Ty.labelLarge, Color.WHITE, 1)

    init {
        pill.background = rounded(s.secondaryContainer, ctx.dpf(20f))
        pill.alpha = 0f
        addView(pill, flp(MATCH, MATCH))
        val r = ctx.row().apply {
            gravity = Gravity.CENTER
            setPadding(ctx.dp(14), 0, ctx.dp(16), 0)
        }
        r.addView(iconView)
        r.addView(labelView, lp(WRAP, WRAP).apply { marginStart = ctx.dp(8) })
        addView(r, flp(WRAP, MATCH, Gravity.CENTER))
        background = rippleRound(Color.WHITE, ctx.dpf(20f))
        isClickable = true
        setOnClickListener { onClick() }
    }

    fun mark(on: Boolean, animate: Boolean) {
        val fg = if (on) s.onSecondaryContainer else 0xCCFFFFFF.toInt()
        iconView.imageTintList = ColorStateList.valueOf(fg)
        labelView.setTextColor(fg)
        if (!animate) {
            pill.alpha = if (on) 1f else 0f
            return
        }
        pill.animate().cancel()
        if (on) {
            pill.scaleX = 0.7f
            pill.animate().alpha(1f).scaleX(1f).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        } else {
            pill.animate().alpha(0f).setDuration(150).start()
        }
    }
}

/** One of the four adjust tools: icon over label, primary when selected, a dot when it is in use. */
class AdjustChip(ctx: Context, private val s: Mg, iconRes: Int, label: String, onClick: () -> Unit) : LinearLayout(ctx) {
    private val iconBox = FrameLayout(ctx)
    private val iconView = ctx.icon(iconRes, Color.WHITE, 22)
    private val labelView = ctx.text(label, Ty.labelSmall, Color.WHITE, 1)
    private val dot = View(ctx)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, ctx.dp(6), 0, ctx.dp(6))
        background = rippleRound(Color.WHITE, ctx.dpf(16f))
        isClickable = true
        setOnClickListener { onClick() }
        iconBox.addView(iconView, flp(ctx.dp(22), ctx.dp(22), Gravity.CENTER))
        dot.background = oval(s.primary)
        dot.visibility = View.INVISIBLE
        iconBox.addView(dot, flp(ctx.dp(6), ctx.dp(6), Gravity.TOP or Gravity.END))
        addView(iconBox, lp(ctx.dp(30), ctx.dp(26)))
        labelView.gravity = Gravity.CENTER
        addView(labelView, lp(WRAP, WRAP).apply { topMargin = ctx.dp(4) })
    }

    fun mark(on: Boolean) {
        val fg = if (on) s.primary else 0xB3FFFFFF.toInt()
        iconView.imageTintList = ColorStateList.valueOf(fg)
        labelView.setTextColor(fg)
    }

    fun setDot(on: Boolean) {
        dot.visibility = if (on) View.VISIBLE else View.INVISIBLE
    }
}

/** Aspect ratio picker: a grid of small frames (Free, Original, Square, 3:2 ... 9:16). */
class AspectSheet(act: BaseActivity, current: Float?, original: Float, onPick: (Float?) -> Unit) : MgSheet(act) {
    init {
        val items = listOf<Pair<String, Float?>>(
            Txt.free to null, Txt.original to original, Txt.square to 1f,
            "3:2" to 1.5f, "2:3" to 2f / 3f, "4:3" to 4f / 3f, "3:4" to 0.75f,
            "5:4" to 1.25f, "4:5" to 0.8f, "16:9" to 16f / 9f, "9:16" to 9f / 16f,
        )
        val col = act.column().apply { setPadding(act.dp(16), 0, act.dp(16), act.dp(20)) }
        col.addView(act.text(Txt.aspectRatio, Ty.titleMedium, s.onSurface, 1).apply {
            setPadding(act.dp(8), 0, act.dp(8), act.dp(12))
        }, lp(MATCH, WRAP))
        var line: LinearLayout? = null
        // "Original" wins over an equal preset, so only one tile is marked.
        val selectedIndex = items.indexOfFirst { (_, v) ->
            if (current == null) v == null else v != null && abs(v - current) < 0.01f
        }
        items.forEachIndexed { i, (label, value) ->
            if (i % 4 == 0) {
                line = act.row().also { col.addView(it, lp(MATCH, WRAP)) }
            }
            val selected = i == selectedIndex
            val tile = act.column().apply {
                gravity = Gravity.CENTER
                setPadding(0, act.dp(10), 0, act.dp(10))
                background = if (selected) rippleRound(s.onSecondaryContainer, act.dpf(16f), s.secondaryContainer)
                else rippleRound(s.onSurface, act.dpf(16f))
                isClickable = true
                setOnClickListener {
                    close()
                    onPick(value)
                }
            }
            val fg = if (selected) s.onSecondaryContainer else s.onSurfaceVariant
            tile.addView(RatioIcon(act, value, fg), lp(act.dp(36), act.dp(36)))
            tile.addView(act.text(label, Ty.labelMedium, fg, 1).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply {
                topMargin = act.dp(6)
            })
            line?.addView(tile, lp(0, WRAP, 1f).apply { setMargins(act.dp(4), act.dp(4), act.dp(4), act.dp(4)) })
        }
        // Keep the last row's tiles the same width.
        val rest = items.size % 4
        if (rest != 0) repeat(4 - rest) { line?.addView(View(act), lp(0, 1, 1f).apply { setMargins(act.dp(4), 0, act.dp(4), 0) }) }
        content.addView(col, flp(MATCH, WRAP))
    }
}

/** Small frame drawing for a ratio (dashed corners for Free). */
class RatioIcon(ctx: Context, private val ratio: Float?, private val color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = context.dpf(4f)
        p.color = color
        p.strokeWidth = context.dpf(2f)
        val r = ratio
        if (r == null) {
            // Free: four corners only.
            val l = context.dpf(8f)
            val a = pad
            val b = w - pad
            val c = pad
            val d = h - pad
            canvas.drawLine(a, c, a + l, c, p); canvas.drawLine(a, c, a, c + l, p)
            canvas.drawLine(b - l, c, b, c, p); canvas.drawLine(b, c, b, c + l, p)
            canvas.drawLine(a, d, a + l, d, p); canvas.drawLine(a, d - l, a, d, p)
            canvas.drawLine(b - l, d, b, d, p); canvas.drawLine(b, d - l, b, d, p)
            return
        }
        var fw = w - pad * 2
        var fh = fw / r
        if (fh > h - pad * 2) {
            fh = h - pad * 2
            fw = fh * r
        }
        val rect = RectF((w - fw) / 2f, (h - fh) / 2f, (w + fw) / 2f, (h + fh) / 2f)
        canvas.drawRoundRect(rect, context.dpf(3f), context.dpf(3f), p)
    }
}
