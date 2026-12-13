// Photo editor v3: the same crop + colour tools, opened as a full-screen layer over the current
// screen (no extra Activity, no manifest entry, nothing that can fail to open). Crop tab:
// straighten wheel, turn 90°, ratio strip, pinch / double tap; Adjust tab: brightness, contrast,
// saturation, warmth. Circle frame for profile and channel photos.
package com.Passkalchannel

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.ColorDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class PhotoEditor3 private constructor(
    private val act: BaseActivity,
    private val uri: Uri,
    private val circle: Boolean,
    private val maxSide: Int,
    private val startTab: Int,
    private val onDone: (String) -> Unit,
) {
    companion object {
        /** Opens the editor ([startTab] 0 = Crop, 1 = Adjust); [onDone] gets the saved picture's path. */
        fun open(
            act: BaseActivity,
            uri: Uri,
            circle: Boolean = false,
            maxSide: Int = if (circle) 800 else 1600,
            startTab: Int = 0,
            onDone: (String) -> Unit,
        ) {
            try {
                PhotoEditor3(act, uri, circle, maxSide, startTab, onDone).show()
            } catch (e: Throwable) { Watch.caught(e, "v3_Editor.kt:55");
                // Show the reason too, so a problem can be reported instead of "nothing happens".
                Toast.makeText(act, Txt.cantOpenPhoto + "\n" + e.javaClass.simpleName + ": " + (e.message ?: ""), Toast.LENGTH_LONG).show()
            }
        }
    }

    private val s: Mg = act.darkScheme()
    // Not full screen: the window stays between the status bar and the navigation bar, so the
    // tools and the ✅ button can never end up hidden behind them.
    private val dialog = Dialog(act, android.R.style.Theme_Black_NoTitleBar)
    private val root = FrameLayout(act)
    private val cropView = CropView3(act, s.primary, circle)
    private val wheel = RotationWheel(act, s.primary)
    private val loading = LoadingIndicator(act, s.primary)
    private val resetButton: TextView
    private val cropTools: LinearLayout
    private val wheelBox = FrameLayout(act)
    private val ratioStrip = HorizontalScrollView(act)
    private val ratioRow = act.row()
    private val adjustTools: LinearLayout
    private val valueLabel = act.text("0", Ty.titleSmall, Color.WHITE)
    private val slider = MgSlider(act, s.primary)
    private val doneButton: FrameLayout
    private val tabs = ArrayList<EditorTab>()
    private val chips = ArrayList<AdjustChip>()
    private val toolBox = FrameLayout(act)
    private val bottom: LinearLayout
    private var tool = 0
    private var busy = false
    private var closed = false
    private var showingRatios = false

    init {
        root.setBackgroundColor(Color.BLACK)
        val col = act.column()

        val top = act.topBar(Color.BLACK)
        top.addView(act.iconButton(R.drawable.ic_close, Color.WHITE, Txt.cancel) { cancel() })
        top.addView(View(act), lp(0, 1, 1f))
        resetButton = act.textButton(Txt.reset, s) { resetAll() }.apply {
            alpha = 0f
            visibility = View.INVISIBLE
        }
        top.addView(resetButton, lp(WRAP, WRAP).apply { marginEnd = act.dp(4) })
        // ✅ on the top end, like Telegram / Monogram editors.
        doneButton = FrameLayout(act).apply {
            isClickable = true
            contentDescription = Txt.done
            setOnClickListener { finishEditing() }
        }
        val doneCircle = FrameLayout(act).apply {
            background = rippleRound(s.onPrimary, act.dpf(20f), s.primary)
            isDuplicateParentStateEnabled = true
        }
        doneCircle.addView(act.icon(R.drawable.ic_check, s.onPrimary, 24), flp(act.dp(24), act.dp(24), Gravity.CENTER))
        doneButton.addView(doneCircle, flp(act.dp(40), act.dp(40), Gravity.CENTER))
        top.addView(doneButton, lp(act.dp(48), act.dp(48)).apply { marginEnd = act.dp(4) })
        col.addView(top)

        val stage = FrameLayout(act)
        cropView.onChanged = { refreshReset() }
        stage.addView(cropView, flp(MATCH, MATCH))
        stage.addView(loading, flp(act.dp(48), act.dp(48), Gravity.CENTER))
        col.addView(stage, lp(MATCH, 0, 1f))

        cropTools = buildCropTools()
        adjustTools = buildAdjustTools()
        adjustTools.visibility = View.GONE
        toolBox.addView(cropTools, flp(MATCH, WRAP, Gravity.CENTER))
        toolBox.addView(adjustTools, flp(MATCH, WRAP, Gravity.CENTER))
        col.addView(toolBox, lp(MATCH, act.dp(132)))

        bottom = act.row().apply {
            gravity = Gravity.CENTER
            setPadding(act.dp(16), 0, act.dp(16), act.dp(12))
        }
        // No Crop / Adjust tabs here: the preview's own buttons pick the tool, ✅ on top saves.
        col.addView(bottom)
        root.addView(col, flp(MATCH, MATCH))
        if (startTab == 1) {
            // Opened from "colours": only the colour tools, the picture shown clean (no frame, no shade).
            cropTools.visibility = View.GONE
            adjustTools.visibility = View.VISIBLE
            cropView.previewOnly = true
        }

        dialog.setContentView(root)
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                if (showingRatios) showRatios(false) else if (!busy) cancel()
                true
            } else {
                false
            }
        }
    }

    private fun show() {
        dialog.show()
        Overlays.track(dialog)
        dialog.window?.let { w ->
            w.setLayout(MATCH, MATCH)
            w.setBackgroundDrawable(ColorDrawable(Color.BLACK))
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            w.statusBarColor = Color.BLACK
            w.navigationBarColor = Color.BLACK
        }
        // If a phone still lays the window under the bars, keep everything inside them.
        root.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets
        }
        root.requestApplyInsets()
        // Enter: the picture zooms in, the tools rise one after another.
        cropView.alpha = 0f
        listOf<View>(toolBox, bottom).forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = act.dpf(24f)
            v.animate().alpha(1f).translationY(0f).setStartDelay(80L + i * 60L).setDuration(320)
                .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }
        loadPicture()
    }

    private fun buildCropTools(): LinearLayout {
        val col = act.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val r = act.row().apply { setPadding(act.dp(8), 0, act.dp(8), 0) }
        r.addView(act.iconButton(R.drawable.ic_rotate_90, Color.WHITE, Txt.rotate) {
            cropView.rotate90()
            wheel.setAngle(cropView.straightenAngle)
        })
        wheel.onStart = { cropView.beginStraighten() }
        wheel.onChange = { cropView.setStraighten(it) }
        wheel.onEnd = { cropView.endStraighten() }
        wheelBox.addView(wheel, flp(MATCH, MATCH))
        ratioStrip.isHorizontalScrollBarEnabled = false
        ratioStrip.addView(ratioRow, FrameLayout.LayoutParams(WRAP, MATCH))
        ratioStrip.visibility = View.GONE
        wheelBox.addView(ratioStrip, flp(MATCH, MATCH))
        r.addView(wheelBox, lp(0, act.dp(72), 1f).apply { marginStart = act.dp(4); marginEnd = act.dp(4) })
        val aspectBtn = act.iconButton(R.drawable.ic_aspect_ratio, Color.WHITE, Txt.aspectRatio) { showRatios(!showingRatios) }
        if (circle) aspectBtn.visibility = View.INVISIBLE
        r.addView(aspectBtn)
        col.addView(r, lp(MATCH, WRAP))
        return col
    }

    /** Ratio tiles (Free, Original, Square, 3:2 …) slide in where the wheel is. */
    private fun fillRatios() {
        ratioRow.removeAllViews()
        val items = listOf<Pair<String, Float?>>(
            Pair(Txt.free, null), Pair(Txt.original, cropView.originalAspect()), Pair(Txt.square, 1f),
            Pair("3:2", 1.5f), Pair("2:3", 2f / 3f), Pair("4:3", 4f / 3f), Pair("3:4", 0.75f),
            Pair("5:4", 1.25f), Pair("4:5", 0.8f), Pair("16:9", 16f / 9f), Pair("9:16", 9f / 16f),
        )
        val current = cropView.aspect
        val selected = items.indexOfFirst { p ->
            val v = p.second
            if (current == null) v == null else v != null && abs(v - current) < 0.01f
        }
        items.forEachIndexed { i, p ->
            val on = i == selected
            val fg = if (on) s.onSecondaryContainer else 0xCCFFFFFF.toInt()
            val tile = act.column().apply {
                gravity = Gravity.CENTER
                setPadding(act.dp(10), act.dp(6), act.dp(10), act.dp(6))
                background = if (on) rippleRound(s.onSecondaryContainer, act.dpf(16f), s.secondaryContainer)
                else rippleRound(Color.WHITE, act.dpf(16f))
                isClickable = true
                setOnClickListener {
                    cropView.setAspect(p.second)
                    fillRatios()
                    wheelBox.postDelayed({ showRatios(false) }, 260)
                }
            }
            tile.addView(RatioIcon(act, p.second, fg), lp(act.dp(28), act.dp(28)))
            tile.addView(act.text(p.first, Ty.labelSmall, fg, 1), lp(WRAP, WRAP).apply { topMargin = act.dp(2) })
            ratioRow.addView(tile, lp(WRAP, WRAP).apply { marginEnd = act.dp(4) })
        }
    }

    private fun showRatios(on: Boolean) {
        if (on == showingRatios || circle) return
        showingRatios = on
        if (on) fillRatios()
        val show: View = if (on) ratioStrip else wheel
        val hide: View = if (on) wheel else ratioStrip
        hide.animate().alpha(0f).setDuration(120).withEndAction { hide.visibility = View.GONE }.start()
        show.visibility = View.VISIBLE
        show.alpha = 0f
        show.translationY = act.dpf(10f)
        show.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
    }

    private fun buildAdjustTools(): LinearLayout {
        val col = act.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        valueLabel.gravity = Gravity.CENTER
        col.addView(valueLabel, lp(MATCH, WRAP))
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
        col.addView(slider, lp(MATCH, act.dp(44)).apply { marginStart = act.dp(16); marginEnd = act.dp(16) })
        val chipRow = act.row().apply { gravity = Gravity.CENTER }
        val list = listOf(
            Pair(R.drawable.ic_brightness, Txt.brightness),
            Pair(R.drawable.ic_contrast, Txt.contrast),
            Pair(R.drawable.ic_saturation, Txt.saturation),
            Pair(R.drawable.ic_warmth, Txt.warmth),
        )
        list.forEachIndexed { i, p ->
            val c = AdjustChip(act, s, p.first, p.second) { selectTool(i) }
            chips.add(c)
            chipRow.addView(c, lp(0, WRAP, 1f))
        }
        col.addView(chipRow, lp(MATCH, WRAP).apply { topMargin = act.dp(4); marginStart = act.dp(8); marginEnd = act.dp(8) })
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
        if (i == 1 && showingRatios) showRatios(false)
        val show = if (i == 0) cropTools else adjustTools
        val hide = if (i == 0) adjustTools else cropTools
        tabs.forEachIndexed { k, t -> t.mark(k == i, true) }
        if (show.visibility == View.VISIBLE) return
        hide.animate().alpha(0f).translationY(act.dpf(12f)).setDuration(120).withEndAction {
            hide.visibility = View.GONE
            show.visibility = View.VISIBLE
            show.alpha = 0f
            show.translationY = act.dpf(12f)
            show.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }.start()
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
        if (showingRatios) fillRatios()
    }

    private fun loadPicture() {
        val app = act.applicationContext
        Thread {
            val b = decode(app, uri, 2560)
            act.runOnUiThread {
                if (closed) return@runOnUiThread
                loading.visibility = View.GONE
                if (b == null) {
                    SwipeSnack.show(root, s, Txt.cantOpenPhoto)
                    root.postDelayed({ cancel() }, 1400)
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

    /** Upright (EXIF) and at most [maxPx] on the long side. */
    private fun decode(ctx: Context, uri: Uri, maxPx: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
        var bmp = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
        if (bmp != null) {
            val deg = if (Build.VERSION.SDK_INT >= 24) {
                try {
                    ctx.contentResolver.openInputStream(uri)?.use {
                        when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                            ExifInterface.ORIENTATION_ROTATE_90 -> 90
                            ExifInterface.ORIENTATION_ROTATE_180 -> 180
                            ExifInterface.ORIENTATION_ROTATE_270 -> 270
                            else -> 0
                        }
                    } ?: 0
                } catch (e: Throwable) { Watch.caught(e, "v3_Editor.kt:378");
                    0
                }
            } else {
                0
            }
            val k = min(1f, maxPx.toFloat() / max(bmp.width, bmp.height))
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
    } catch (e: Throwable) { Watch.caught(e, "v3_Editor.kt:395");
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
        val dir = File(act.filesDir, "images").apply { mkdirs() }
        Thread {
            val out = try {
                val bmp = cropView.render(maxSide)
                if (bmp == null) {
                    null
                } else {
                    val file = File(dir, UUID.randomUUID().toString() + ".jpg")
                    FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    bmp.recycle()
                    file.absolutePath
                }
            } catch (e: Throwable) { Watch.caught(e, "v3_Editor.kt:419");
                null
            }
            act.runOnUiThread {
                if (out == null) {
                    busy = false
                    doneButton.isClickable = true
                    doneButton.animate().alpha(1f).setDuration(120).start()
                    loading.visibility = View.GONE
                    SwipeSnack.show(root, s, Txt.saveFailed)
                } else {
                    close { onDone(out) }
                }
            }
        }.start()
    }

    private fun cancel() = close(null)

    private fun close(then: (() -> Unit)?) {
        if (closed) return
        closed = true
        root.animate().alpha(0f).setDuration(180).withEndAction {
            try {
                dialog.dismiss()
            } catch (e: Throwable) { Watch.caught(e, "v3_Editor.kt:444");
            }
            then?.invoke()
        }.start()
    }
}
