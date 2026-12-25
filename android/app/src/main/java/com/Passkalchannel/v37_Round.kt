// v37: round video messages like Telegram: a circle in the channel that plays muted by itself once downloaded;
// a tap plays it with sound inside the circle (a white ring shows where it is, a finger on the ring moves it),
// another tap pauses. A bar on top of the channel (pause / speed / close) follows the one playing.
package com.Passkalchannel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import java.io.File
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.atan2

/** The one round video playing with sound (it keeps playing while the list is redrawn). */
object RoundPlayer {
    private val main = Handler(Looper.getMainLooper())
    private var mp: MediaPlayer? = null
    var key: String = ""
        private set
    var title: String = ""
        private set
    var speed = 1f
        private set
    private var prepared = false
    private val listeners = ArrayList<WeakReference<() -> Unit>>()

    fun listen(f: () -> Unit) {
        listeners.removeAll { it.get() == null }
        listeners.add(WeakReference(f))
    }

    private fun emit() = listeners.toList().forEach { it.get()?.invoke() }

    val playing: Boolean get() = try { prepared && mp?.isPlaying == true } catch (e: Throwable) { false }
    fun position(): Int = try { if (prepared) mp?.currentPosition ?: 0 else 0 } catch (e: Throwable) { 0 }
    fun duration(): Int = try { if (prepared) mp?.duration ?: 0 else 0 } catch (e: Throwable) { 0 }

    fun play(file: File, k: String, title: String, surface: Surface?) {
        stop()
        VoicePlayer.stop()
        key = k
        this.title = title
        prepared = false
        val p = MediaPlayer()
        mp = p
        try {
            p.setDataSource(file.absolutePath)
            if (surface != null) p.setSurface(surface)
            p.setOnPreparedListener {
                if (mp !== it) return@setOnPreparedListener
                prepared = true
                applySpeed()
                it.start()
                tick()
                emit()
            }
            p.setOnCompletionListener {
                if (mp === it) stop()
            }
            p.setOnErrorListener { _, w, x ->
                Watch.warn("round_play", "$w/$x")
                stop()
                true
            }
            p.prepareAsync()
        } catch (e: Throwable) {
            Watch.caught(e, "v37_Round.kt:play")
            stop()
        }
        emit()
    }

    fun surface(k: String, s: Surface?) {
        if (k != key) return
        try { mp?.setSurface(s) } catch (e: Throwable) {}
    }

    fun toggle() {
        val p = mp ?: return
        try {
            if (p.isPlaying) p.pause() else p.start()
        } catch (e: Throwable) {}
        tick()
        emit()
    }

    private var lastSeek = 0L

    /** v39: while the finger moves, a few nearby-key-frame jumps a second; the exact place when it lets go. */
    fun seek(fraction: Float, exact: Boolean = false) {
        val p = mp ?: return
        if (!prepared) return
        val now = android.os.SystemClock.uptimeMillis()
        if (!exact && now - lastSeek < 90) return
        lastSeek = now
        try {
            val ms = (p.duration * fraction.coerceIn(0f, 1f)).toLong()
            if (android.os.Build.VERSION.SDK_INT >= 26) p.seekTo(ms, if (exact) MediaPlayer.SEEK_CLOSEST else MediaPlayer.SEEK_PREVIOUS_SYNC) else p.seekTo(ms.toInt())
        } catch (e: Throwable) {}
        emit()
    }

    fun cycleSpeed(): Float {
        speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
        applySpeed()
        emit()
        return speed
    }

    private fun applySpeed() {
        if (android.os.Build.VERSION.SDK_INT < 23) return
        val p = mp ?: return
        try {
            val was = p.isPlaying
            p.playbackParams = p.playbackParams.setSpeed(speed)
            if (!was) p.pause()
        } catch (e: Throwable) {}
    }

    private val ticker = Runnable { tick() }

    private fun tick() {
        main.removeCallbacks(ticker)
        if (mp == null) return
        emit()
        if (playing) main.postDelayed(ticker, 50)
    }

    fun stop() {
        main.removeCallbacks(ticker)
        val p = mp
        mp = null
        prepared = false
        val had = key.isNotEmpty()
        key = ""
        if (p != null) try { p.release() } catch (e: Throwable) {}
        if (had) emit()
    }
}

/** A round video in the channel. */
@SuppressLint("ViewConstructor")
class RoundVideoView(
    private val a: V3Activity,
    private val s: Mg,
    private val ch: Channel,
    private val post: Post,
    private val m: CloudMedia,
    private val side: Int,
    private val onLong: () -> Unit,
) : FrameLayout(a) {
    private val pic = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val tv = TextureView(a)
    private var surface: Surface? = null
    private var preview: MediaPlayer? = null
    private val ring = Ring()
    private val pill = a.row().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(a.dp(8), a.dp(2), a.dp(8), a.dp(2))
        background = rounded(0x73000000, a.dpf(10f))
    }
    private val timeText = a.text("", Ty.labelMedium, Color.WHITE, 1)
    private val sound = SvgIcon(a, Icons20.MUTE, Color.WHITE)
    private val hear: () -> Unit = { refresh() }
    private val heardGet: (String) -> Unit = { id -> if (id == m.id) refresh() }

    private inner class Ring : View(a) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val r = RectF()
        var f = -1f
        override fun onDraw(c: Canvas) {
            if (f < 0f) return
            val sw = a.dpf(3f)
            p.strokeWidth = sw
            r.set(sw * 2, sw * 2, width - sw * 2, height - sw * 2)
            p.color = 0x40FFFFFF
            c.drawArc(r, 0f, 360f, false, p)
            p.color = Color.WHITE
            c.drawArc(r, -90f, 360f * f.coerceIn(0f, 1f), false, p)
        }
    }

    init {
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setOval(0, 0, v.width, v.height)
        }
        clipToOutline = true
        setBackgroundColor(0x33808890)
        Thumbs6.decode(m.thumb)?.let { pic.setImageBitmap(it) }
        addView(pic, LayoutParams(MATCH, MATCH))
        tv.alpha = 0f
        addView(tv, LayoutParams(MATCH, MATCH))
        addView(ring, LayoutParams(MATCH, MATCH))
        pill.addView(timeText)
        pill.addView(sound, LinearLayout.LayoutParams(a.dp(14), a.dp(14)).apply { marginStart = a.dp(5) })
        addView(pill, LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = a.dp(14) })
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                surface = Surface(st)
                attachVideo()
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                RoundPlayer.surface(m.id, null)
                stopPreview()
                surface?.release()
                surface = null
                return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                if (tv.alpha < 1f) {
                    tv.animate().alpha(1f).setDuration(120).start()
                    pic.animate().alpha(0f).setDuration(160).start()
                    setBackgroundColor(Color.TRANSPARENT)
                }
            }
        }
        isClickable = true
        isLongClickable = true
        setOnLongClickListener { onLong(); true }
        refresh()
    }

    private fun file(): File? = VideoGet.ready(a, m)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoundPlayer.listen(hear)
        VideoGet.listen(heardGet)
        // Small (a minute at most): it comes down by itself.
        if (file() == null && Backend.REMOTE && !VideoGet.isPaused(m.id)) VideoGet.start(a, m) { f -> if (f != null && isAttachedToWindow) attachVideo() }
    }

    override fun onDetachedFromWindow() {
        stopPreview()
        RoundPlayer.surface(m.id, null)
        super.onDetachedFromWindow()
    }

    /** The surface is ready: the playing one takes it; otherwise a silent loop. */
    private fun attachVideo() {
        val sf = surface ?: return
        if (RoundPlayer.key == m.id) {
            stopPreview()
            RoundPlayer.surface(m.id, sf)
            refresh()
            return
        }
        val f = file() ?: return refresh()
        if (preview != null) return
        try {
            val p = MediaPlayer()
            p.setDataSource(f.absolutePath)
            p.setSurface(sf)
            p.setVolume(0f, 0f)
            p.isLooping = true
            p.setOnPreparedListener { if (preview === it) it.start() }
            p.setOnErrorListener { _, _, _ -> true }
            p.prepareAsync()
            preview = p
        } catch (e: Throwable) {
            Watch.caught(e, "v37_Round.kt:preview")
        }
        refresh()
    }

    private fun stopPreview() {
        val p = preview ?: return
        preview = null
        try { p.release() } catch (e: Throwable) {}
    }

    private fun refresh() {
        val active = RoundPlayer.key == m.id
        val got = VideoGet.progress(m.id)
        ring.f = when {
            active && RoundPlayer.duration() > 0 -> RoundPlayer.position().toFloat() / RoundPlayer.duration()
            got != null && file() == null -> got
            else -> -1f
        }
        ring.invalidate()
        val ms = if (active && RoundPlayer.duration() > 0) RoundPlayer.position().toLong() else m.dur * 1000L
        timeText.text = String.format(Locale.US, "%02d:%02d", ms / 60000, (ms / 1000) % 60)
        sound.set(if (active) Icons20.VOLUME else Icons20.MUTE)
        if (!active && preview == null && surface != null && file() != null) attachVideo()
    }

    private var downX = 0f
    private var downY = 0f
    private var seeking = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val active = RoundPlayer.key == m.id
        val cx = width / 2f
        val cy = height / 2f
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                // A finger on the ring of the one playing: move through the video.
                val d = Math.hypot((e.x - cx).toDouble(), (e.y - cy).toDouble())
                seeking = active && d > width / 2f - a.dpf(30f)
                if (seeking) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    seekTo(e)
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> if (seeking) {
                seekTo(e)
                return true
            }
            MotionEvent.ACTION_UP -> if (seeking) {
                seeking = false
                seekTo(e, true)
                return true
            }
            MotionEvent.ACTION_CANCEL -> if (seeking) {
                seeking = false
                seekTo(e, true)
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    private fun seekTo(e: MotionEvent, exact: Boolean = false) {
        val ang = Math.toDegrees(atan2((e.y - height / 2f).toDouble(), (e.x - width / 2f).toDouble())) + 90.0
        RoundPlayer.seek((((ang + 360.0) % 360.0) / 360.0).toFloat(), exact)
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (RoundPlayer.key == m.id) {
            RoundPlayer.toggle()
            return true
        }
        val f = file()
        if (f == null) {
            if (VideoGet.progress(m.id) == null) VideoGet.start(a, m) { got -> if (got != null && isAttachedToWindow) performClick() }
            return true
        }
        stopPreview()
        RoundPlayer.play(f, m.id, ch.title + " · " + Time3.message(a, post.date), surface)
        return true
    }
}

/** The bar on top of the channel while a round video plays with sound: pause / play, speed, close. */
@SuppressLint("ViewConstructor")
class RoundBar(private val a: V3Activity, private val s: Mg) : FrameLayout(a) {
    private val play = SvgIcon(a, Icons20.PAUSE, s.primary)
    private val title = a.text("", Ty.labelLarge, s.onSurface, 1)
    private val speed = a.text("1X", Ty.labelMedium, s.onSurfaceVariant, 1)
    private val line = View(a)
    private val hear: () -> Unit = { refresh() }

    init {
        setBackgroundColor(s.surfaceContainer)
        val row = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(14), 0, a.dp(6), 0)
        }
        val pb = FrameLayout(a).apply {
            isClickable = true
            background = rippleRound(s.onSurface, a.dpf(18f))
            setOnClickListener { RoundPlayer.toggle() }
            addView(play, LayoutParams(a.dp(22), a.dp(22), Gravity.CENTER))
        }
        row.addView(pb, LinearLayout.LayoutParams(a.dp(36), a.dp(36)))
        row.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = a.dp(10) })
        speed.apply {
            gravity = Gravity.CENTER
            setPadding(a.dp(8), a.dp(2), a.dp(8), a.dp(2))
            background = stroke(a.dpf(6f), a.dp(1), alpha(s.onSurfaceVariant, 0.6f))
            isClickable = true
            setOnClickListener { RoundPlayer.cycleSpeed() }
        }
        row.addView(speed, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = a.dp(4) })
        row.addView(a.iconButton(R.drawable.ic_close, s.onSurfaceVariant, Txt.close) { RoundPlayer.stop() })
        addView(row, LayoutParams(MATCH, a.dp(44)))
        line.setBackgroundColor(s.primary)
        addView(line, LayoutParams(0, a.dp(2), Gravity.BOTTOM or Gravity.START))
        visibility = View.GONE
        RoundPlayer.listen(hear)
        refresh()
    }

    private fun refresh() {
        val on = RoundPlayer.key.isNotEmpty()
        visibility = if (on) View.VISIBLE else View.GONE
        if (!on) return
        play.set(if (RoundPlayer.playing) Icons20.PAUSE else Icons20.PLAY)
        title.text = RoundPlayer.title
        speed.text = when (RoundPlayer.speed) { 1.5f -> "1.5X"; 2f -> "2X"; else -> "1X" }
        val d = RoundPlayer.duration()
        val f = if (d > 0) RoundPlayer.position().toFloat() / d else 0f
        line.layoutParams = (line.layoutParams as LayoutParams).apply { width = (this@RoundBar.width * f).toInt() }
        line.requestLayout()
    }
}

/** A round video on its way: the same circle, a white ring for how far it got, a tap on the cross takes it back. */
@SuppressLint("ViewConstructor")
class RoundPending(private val a: V3Activity, private val s: Mg, private val job: VideoJob, side: Int) : FrameLayout(a) {
    private val pic = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val ring = object : View(a) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val r = RectF()
        var f = 0f
        var spin = 0f
        override fun onDraw(c: Canvas) {
            val sw = a.dpf(3f)
            p.strokeWidth = sw
            val inset = width / 2f - a.dpf(24f)
            r.set(inset, inset, width - inset, height - inset)
            p.color = 0x40FFFFFF
            c.drawArc(r, 0f, 360f, false, p)
            p.color = Color.WHITE
            c.drawArc(r, spin - 90f, 360f * f.coerceIn(0.04f, 1f), false, p)
            spin = (spin + 6f) % 360f
            if (isAttachedToWindow) postInvalidateOnAnimation()
        }
    }
    private val hear: (String) -> Unit = { k -> if (k == job.key) refresh() }

    init {
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setOval(0, 0, v.width, v.height)
        }
        clipToOutline = true
        setBackgroundColor(0xFF101418.toInt())
        addView(pic, LayoutParams(MATCH, MATCH))
        addView(View(a).apply { setBackgroundColor(0x59000000) }, LayoutParams(MATCH, MATCH))
        val disc = FrameLayout(a).apply { background = rounded(0x66000000, a.dpf(26f)) }
        disc.addView(SvgIcon(a, Icons20.CLOSE, Color.WHITE), LayoutParams(a.dp(22), a.dp(22), Gravity.CENTER))
        addView(disc, LayoutParams(a.dp(52), a.dp(52), Gravity.CENTER))
        addView(ring, LayoutParams(MATCH, MATCH))
        disc.isClickable = true
        disc.setOnClickListener {
            MgDialog.show(a, s, Tx6.videoCancelTitle, Tx6.videoCancelBody, Txt.delete, Txt.cancel) {
                VideoQueue.cancel(a, job.key)
                (parent as? View)?.visibility = View.GONE
            }
        }
        val th = job.thumb.takeIf { it.isNotEmpty() }?.let { Thumbs6.decode(it) }
        if (th != null) pic.setImageBitmap(th)
        else Thread {
            val b = try { VideoInfo.frame(job.src, 0, side) } catch (e: Throwable) { null }
            if (b != null) a.runOnUiThread { pic.setImageBitmap(b) }
        }.start()
        VideoQueue.listen(hear)
        refresh()
    }

    private fun refresh() {
        ring.f = VideoQueue.state(job.key)?.first ?: 0f
    }
}
