// The channel's pictures (the main one + up to 9 more): on its page they follow one another by
// themselves with a line on top for each picture (the current one fills up), or by swiping /
// tapping the sides. The owner adds, replaces, moves and deletes them from "Edit channel".
package com.Passkalchannel

import android.annotation.SuppressLint
import android.graphics.Color
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class PhotoCarousel(private val act: V3Activity, private val s: Mg, private val keys: List<String>, cornerDp: Float = 20f) : FrameLayout(act) {
    private val img = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val next = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
    private val bars = LinearLayout(act)
    private val fills = ArrayList<View>()
    private val paths = arrayOfNulls<String>(keys.size)
    private var index = 0
    private var started = 0L
    private var held = false
    private val stepMs = 4000L

    private val tick = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            if (!held) {
                val k = ((System.currentTimeMillis() - started).toFloat() / stepMs).coerceIn(0f, 1f)
                fills.getOrNull(index)?.let { f -> f.scaleX = k }
                if (k >= 1f) go(index + 1)
            } else started = System.currentTimeMillis() - (fills.getOrNull(index)?.scaleX ?: 0f).times(stepMs).toLong()
            postOnAnimation(this)
        }
    }

    init {
        background = rounded(s.surfaceContainerHighest, act.dpf(cornerDp))
        outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        clipToOutline = true
        addView(img, LayoutParams(MATCH, MATCH))
        addView(next, LayoutParams(MATCH, MATCH))
        // A soft dark band behind the lines, so they show on light pictures too.
        addView(View(act).apply {
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x66000000, 0x00000000))
        }, LayoutParams(MATCH, act.dp(40), Gravity.TOP))
        bars.orientation = LinearLayout.HORIZONTAL
        keys.indices.forEach { i ->
            val track = FrameLayout(act).apply { background = rounded(0x59FFFFFF, act.dpf(1.5f)) }
            val fill = View(act).apply {
                background = rounded(Color.WHITE, act.dpf(1.5f))
                pivotX = 0f
                scaleX = 0f
            }
            fills.add(fill)
            track.addView(fill, LayoutParams(MATCH, MATCH))
            bars.addView(track, LinearLayout.LayoutParams(0, act.dp(3), 1f).apply { if (i > 0) marginStart = act.dp(4) })
        }
        bars.layoutDirection = View.LAYOUT_DIRECTION_LTR
        if (keys.size < 2) bars.visibility = View.GONE
        addView(bars, LayoutParams(MATCH, act.dp(3), Gravity.TOP).apply { setMargins(act.dp(12), act.dp(10), act.dp(12), 0) })
        keys.forEachIndexed { i, k ->
            RoomPics.get(act, k) { p ->
                paths[i] = p
                if (i == index && p != null) img.setImageBitmap(Images.load(p, act.resources.displayMetrics.widthPixels))
            }
        }
        val gd = GestureDetector(act, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (kotlin.math.abs(vx) < kotlin.math.abs(vy)) return false
                go(if (vx < 0) index + 1 else index - 1)
                return true
            }

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val third = width / 3f
                when {
                    e.x < third -> go(index - 1)
                    e.x > width - third -> go(index + 1)
                    else -> open()
                }
                return true
            }
        })
        setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> held = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> held = false
            }
            gd.onTouchEvent(e)
            true
        }
    }

    private fun go(to: Int) {
        if (keys.isEmpty()) return
        val n = keys.size
        val i = ((to % n) + n) % n
        fills.forEachIndexed { k, f -> f.scaleX = if (k < i) 1f else 0f }
        if (i == 0) fills.forEach { it.scaleX = 0f }
        index = i
        started = System.currentTimeMillis()
        val p = paths[i] ?: return
        next.setImageBitmap(Images.load(p, act.resources.displayMetrics.widthPixels))
        next.alpha = 0f
        next.animate().alpha(1f).setDuration(260).withEndAction {
            img.setImageDrawable(next.drawable)
            next.alpha = 0f
        }.start()
    }

    /** The middle: all pictures full screen (swipe through them). */
    private fun open() {
        val list = paths.filterNotNull()
        if (list.isEmpty()) return
        val here = paths[index] ?: list[0]
        val v = PhotoViewer(act, PhotoSource.file(here), this)
        v.pages = list.map { PhotoSource.file(it) }
        v.index = list.indexOf(here).coerceAtLeast(0)
        v.show()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        started = System.currentTimeMillis()
        postOnAnimation(tick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }
}

