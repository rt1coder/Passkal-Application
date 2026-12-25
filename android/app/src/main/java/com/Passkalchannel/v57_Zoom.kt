package com.Passkalchannel

import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs

class Zoomer(ctx: Context, private val target: View, private val maxZoom: Float = 4f) {
    var z = 1f
        private set
    private var tx = 0f
    private var ty = 0f
    private var lx = 0f
    private var ly = 0f
    private var pinching = false
    val active: Boolean get() = z > 1.02f

    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            pinching = true
            return true
        }
        override fun onScale(d: ScaleGestureDetector): Boolean {
            z = (z * d.scaleFactor).coerceIn(1f, maxZoom)
            apply()
            return true
        }
        override fun onScaleEnd(d: ScaleGestureDetector) {
            pinching = false
            if (z < 1.05f) reset()
        }
    })

    private val taps = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (active) reset() else if (doubleTapZoom) {
                z = 2.5f
                tx = 0f
                ty = 0f
                apply(true)
            }
            return true
        }
    })

    var doubleTapZoom = false

    private fun apply(animate: Boolean = false) {
        val mx = target.width * (z - 1f) / 2f
        val my = target.height * (z - 1f) / 2f
        tx = tx.coerceIn(-mx, mx)
        ty = ty.coerceIn(-my, my)
        if (animate) target.animate().scaleX(z).scaleY(z).translationX(tx).translationY(ty).setDuration(180).start()
        else {
            target.scaleX = z
            target.scaleY = z
            target.translationX = tx
            target.translationY = ty
        }
    }

    fun reset() {
        z = 1f
        tx = 0f
        ty = 0f
        target.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f).setDuration(160).start()
    }

    /** True when this touch belongs to zooming (a pinch, or moving a zoomed picture): the caller then does nothing else with it. */
    fun touch(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        val wasActive = active
        if (active || doubleTapZoom) taps.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lx = e.x; ly = e.y }
            MotionEvent.ACTION_POINTER_UP -> {
                val i = if (e.actionIndex == 0) 1 else 0
                lx = e.getX(i)
                ly = e.getY(i)
            }
            MotionEvent.ACTION_MOVE -> if (e.pointerCount == 1 && active && !pinching) {
                tx += e.x - lx
                ty += e.y - ly
                lx = e.x
                ly = e.y
                apply()
            }
        }
        return pinching || e.pointerCount > 1 || wasActive || active
    }
}
