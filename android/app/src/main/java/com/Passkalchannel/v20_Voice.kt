package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object Waves {
    const val BARS = 48

    fun pack(levels: List<Int>): String {
        if (levels.isEmpty()) return ""
        val out = ByteArray(BARS)
        for (i in 0 until BARS) {
            val a = i * levels.size / BARS
            val b = max(a + 1, (i + 1) * levels.size / BARS)
            var peak = 0
            for (k in a until min(b, levels.size)) peak = max(peak, levels[k])
            out[i] = (peak.coerceIn(0, 31)).toByte()
        }
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun unpack(s: String): IntArray {
        if (s.isEmpty()) return IntArray(BARS) { 6 + (it * 7 % 11) }
        return try {
            Base64.decode(s, Base64.NO_WRAP).map { (it.toInt() and 31) }.toIntArray()
        } catch (e: Throwable) {
            IntArray(BARS) { 8 }
        }
    }

    fun level(amp: Int): Int {
        if (amp <= 0) return 1
        val db = 20.0 * kotlin.math.log10(amp / 32767.0)
        return (((db + 50.0) / 50.0) * 31.0).toInt().coerceIn(1, 31)
    }

    fun time(sec: Int): String = String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
}

class VoiceRec(private val ctx: Context) {
    companion object {
        const val MAX_SEC = 180
    }

    private var rec: MediaRecorder? = null
    val file: File = File(File(ctx.cacheDir, "voice").apply { mkdirs() }, "rec_${System.currentTimeMillis()}.m4a")
    val levels = ArrayList<Int>()
    private var startedAt = 0L
    private var pausedTotal = 0L
    private var pausedAt = 0L
    var paused = false
        private set
    var running = false
        private set

    fun start(): Boolean = try {
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioChannels(1)
        r.setAudioSamplingRate(32000)
        r.setAudioEncodingBitRate(48000)
        r.setMaxDuration(MAX_SEC * 1000 + 500)
        r.setOutputFile(file.absolutePath)
        r.prepare()
        r.start()
        rec = r
        startedAt = System.currentTimeMillis()
        running = true
        RecState48.voice = true
        true
    } catch (e: Throwable) {
        Watch.caught(e, "v20_Voice.kt:start")
        release()
        false
    }

    val canPause: Boolean get() = Build.VERSION.SDK_INT >= 24

    fun pause() {
        if (!running || paused || !canPause) return
        try {
            rec?.pause()
            paused = true
            pausedAt = System.currentTimeMillis()
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Voice.kt:pause")
        }
    }

    fun resume() {
        if (!running || !paused || !canPause) return
        try {
            rec?.resume()
            paused = false
            pausedTotal += System.currentTimeMillis() - pausedAt
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Voice.kt:resume")
        }
    }

    fun elapsedMs(): Long {
        if (startedAt == 0L) return 0
        val now = if (paused) pausedAt else System.currentTimeMillis()
        return (now - startedAt - pausedTotal).coerceAtLeast(0)
    }

    fun sample() {
        if (!running || paused) return
        val a = try { rec?.maxAmplitude ?: 0 } catch (e: Throwable) { 0 }
        levels.add(Waves.level(a))
    }

    fun stop(): Boolean {
        val r = rec ?: return false
        var ok = true
        try {
            if (paused && canPause) r.resume()
            r.stop()
        } catch (e: Throwable) {
            ok = false
        }
        release()
        return ok && file.exists() && file.length() > 0
    }

    fun cancel() {
        val r = rec
        rec = null
        running = false
        RecState48.voice = false
        val f = file
        Thread {
            try { r?.stop() } catch (e: Throwable) {}
            try { r?.release() } catch (e: Throwable) {}
            f.delete()
        }.start()
    }

    private fun release() {
        try { rec?.release() } catch (e: Throwable) {}
        rec = null
        running = false
        RecState48.voice = false
    }
}

class LiveWave(ctx: Context, private val color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; strokeCap = Paint.Cap.ROUND }
    var levels: List<Int> = emptyList()
        set(v) { field = v; invalidate() }

    override fun onDraw(c: Canvas) {
        val bw = context.dpf(3f)
        val gap = context.dpf(2f)
        val n = ((width + gap) / (bw + gap)).toInt()
        val start = max(0, levels.size - n)
        p.strokeWidth = bw
        val mid = height / 2f
        for (i in start until levels.size) {
            val x = (i - start) * (bw + gap) + bw / 2f
            val h = max(bw, height * (levels[i] / 31f) * 0.9f)
            c.drawLine(x, mid - h / 2f, x, mid + h / 2f, p)
        }
    }
}

class RecDot(ctx: Context, color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val anim = ValueAnimator.ofFloat(1f, 0.25f).apply {
        duration = 700
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { alpha = it.animatedValue as Float }
    }
    var blinking = true
        set(v) {
            field = v
            if (v) anim.start() else { anim.cancel(); alpha = 1f }
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (blinking) anim.start()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        c.drawCircle(width / 2f, height / 2f, min(width, height) / 2f, p)
    }
}

class RecordPanel(
    private val a: V3Activity,
    private val s: Mg,
    private val onClose: () -> Unit,
    private val onSend: (File, Int, String) -> Unit,
    held: Boolean = false,
    /** v48: a long press on Send: the voice message is posted later. */
    private val onSchedule: ((File, Int, String, Long) -> Unit)? = null,
) : LinearLayout(a) {
    /** Started by holding the mic: slide toward the trash to delete, slide up to lock (then pause/resume/send by tap). */
    private var holding = held
    private val hint = a.text("", Ty.labelLarge, s.onSurfaceVariant, 1)
    private var pill: FrameLayout? = null
    private var pillArrow: View? = null
    private val rec = VoiceRec(a)
    private val main = Handler(Looper.getMainLooper())
    private val dot = RecDot(a, android.graphics.Color.WHITE)
    private val timer = a.text("0:00", Ty.titleSmall, s.onSurface, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
    private val wave = LiveWave(a, s.primary)
    private val pauseIcon = SvgIcon(a, Icons20.PAUSE, s.onSurfaceVariant)
    private val pauseBtn = FrameLayout(a)
    private val sendBtn = FrameLayout(a)
    private var schedAt = 0L
    private val trash = SvgIcon(a, Icons20.DELETE, s.onSurfaceVariant)
    private var done = false
    private var limitShown = false
    private var keep = 1f
    private val trimBar = TrimWave(a, s.primary, s.onSurfaceVariant, { rec.levels.toList() }).apply {
        visibility = View.GONE
        onUser = { p ->
            keep = (p / 1000f).coerceAtLeast(0.02f)
            timer.text = Waves.time(((rec.elapsedMs() * keep) / 1000).toInt())
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (done) return
            rec.sample()
            val sec = (rec.elapsedMs() / 1000).toInt()
            timer.text = Waves.time(sec)
            wave.levels = rec.levels
            if (sec >= VoiceRec.MAX_SEC && !rec.paused) {
                if (rec.canPause) rec.pause() else return finish(true)
                drawPause()
                if (!limitShown) {
                    limitShown = true
                    a.note(Tx6.voiceLimit)
                }
            }
            main.postDelayed(this, 60)
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(a.dp(8), a.dp(6), a.dp(8), a.dp(8))
        setBackgroundColor(s.surfaceContainer)
        val del = FrameLayout(a).apply {
            background = ripple(s.onSurface, null, oval(android.graphics.Color.WHITE))
            isClickable = true
            contentDescription = Txt.delete
            addView(trash, flp(a.dp(24), a.dp(24), Gravity.CENTER))
            setOnClickListener { discard() }
        }
        addView(del, lp(a.dp(48), a.dp(48)))
        val field = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(s.surfaceContainerHighest, a.dpf(24f))
            minimumHeight = a.dp(48)
            setPadding(a.dp(14), 0, a.dp(14), 0)
        }
        field.addView(dot, lp(a.dp(10), a.dp(10)))
        field.addView(timer, lp(WRAP, WRAP).apply { marginStart = a.dp(8); marginEnd = a.dp(10) })
        field.addView(wave, lp(0, a.dp(30), 1f))
        field.addView(trimBar, lp(0, a.dp(30), 1f))
        hint.text = (if (a.rtl3) "›  " else "‹  ") + Tx6.voiceSlideCancel
        hint.gravity = Gravity.CENTER
        field.addView(hint, lp(0, WRAP, 1f))
        addView(field, lp(0, a.dp(48), 1f).apply { marginStart = a.dp(4) })
        pauseBtn.background = ripple(s.onSurface, null, oval(android.graphics.Color.WHITE))
        pauseBtn.isClickable = true
        pauseBtn.addView(pauseIcon, flp(a.dp(24), a.dp(24), Gravity.CENTER))
        pauseBtn.setOnClickListener { togglePause() }
        if (rec.canPause) addView(pauseBtn, lp(a.dp(48), a.dp(48)).apply { marginStart = a.dp(4) })
        sendBtn.background = rippleRound(s.onPrimary, a.dpf(24f), s.primary)
        sendBtn.isClickable = true
        sendBtn.contentDescription = Txt.send
        sendBtn.addView(SvgIcon(a, Icons20.SEND, s.onPrimary), flp(a.dp(22), a.dp(22), Gravity.CENTER))
        sendBtn.setOnClickListener { finish(true) }
        if (onSchedule != null) sendBtn.setOnLongClickListener {
            if (!holding && !done) Sched.pickTime(a, s) { at -> schedAt = at; finish(true) }
            true
        }
        addView(sendBtn, lp(a.dp(48), a.dp(48)).apply { marginStart = a.dp(6) })
        drawMode()
    }

    private fun drawMode() {
        wave.visibility = if (holding) View.GONE else View.VISIBLE
        hint.visibility = if (holding) View.VISIBLE else View.GONE
        pauseBtn.visibility = if (holding) View.GONE else View.VISIBLE
        sendBtn.getChildAt(0)?.let { (it as? SvgIcon)?.set(if (holding) Icons20.MIC else Icons20.SEND) }
    }

    /** The finger moved while holding: [dx]/[dy] from where it went down (screen pixels). */
    fun drag(dx: Float, dy: Float) {
        if (!holding || done) return
        val toTrash = (if (a.rtl3) dx else -dx).coerceAtLeast(0f)
        val up = (-dy).coerceAtLeast(0f)
        val cancelAt = maxOf(width * 0.32f, a.dpf(80f))
        val lockAt = a.dpf(96f)
        val dir = if (a.rtl3) 1f else -1f
        hint.translationX = dir * toTrash * 0.6f
        hint.alpha = (1f - toTrash / cancelAt).coerceIn(0f, 1f)
        val k = 1f + (toTrash / cancelAt).coerceIn(0f, 1f) * 0.45f
        trash.scaleX = k
        trash.scaleY = k
        sendBtn.translationX = dir * min(toTrash, cancelAt) * 0.35f
        sendBtn.translationY = -min(up, lockAt) * 0.35f
        pill?.let { p ->
            p.translationY = -min(up, lockAt) * 0.45f
            pillArrow?.alpha = (1f - up / lockAt).coerceIn(0f, 1f)
        }
        if (toTrash > cancelAt) return discard()
        if (up > lockAt) lock()
    }

    /** Lifted the finger: sends, unless it was locked (then the buttons take over). */
    fun release() {
        if (done) return
        if (holding) finish(true)
    }

    /** Hands-free: recording goes on; the trash, pause/resume and send buttons work by tap. */
    fun lock() {
        if (!holding || done) return
        holding = false
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        hidePill()
        sendBtn.animate().translationX(0f).translationY(0f).setDuration(180).start()
        trash.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
        hint.animate().cancel()
        drawMode()
        wave.alpha = 0f
        wave.animate().alpha(1f).setDuration(200).start()
        pauseBtn.scaleX = 0.6f
        pauseBtn.scaleY = 0.6f
        pauseBtn.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(2.4f)).start()
    }

    private fun showPill() {
        val d = a.window?.decorView as? FrameLayout ?: return
        val p = FrameLayout(a).apply {
            background = rounded(s.surfaceContainerHighest, a.dpf(22f))
            elevation = a.dpf(6f)
        }
        val col = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, a.dp(10), 0, a.dp(10)) }
        col.addView(SvgIcon(a, Icons20.LOCK, s.onSurfaceVariant), lp(a.dp(20), a.dp(20)))
        val arrow = a.text("⌃", Ty.titleMedium, s.onSurfaceVariant, 1).apply { gravity = Gravity.CENTER }
        col.addView(arrow, lp(WRAP, WRAP).apply { topMargin = a.dp(2) })
        p.addView(col, flp(MATCH, MATCH))
        val loc = IntArray(2)
        sendBtn.getLocationInWindow(loc)
        val lp = FrameLayout.LayoutParams(a.dp(44), a.dp(78), Gravity.TOP or Gravity.START)
        lp.leftMargin = loc[0] + (sendBtn.width - a.dp(44)) / 2
        lp.topMargin = loc[1] - a.dp(92)
        d.addView(p, lp)
        p.alpha = 0f
        p.translationY = a.dpf(16f)
        p.animate().alpha(1f).translationY(0f).setDuration(200).start()
        arrow.animate().translationY(-a.dpf(4f)).setDuration(500).withEndAction { arrow.animate().translationY(0f).setDuration(500).start() }.start()
        pill = p
        pillArrow = arrow
    }

    private fun hidePill() {
        val p = pill ?: return
        pill = null
        p.animate().alpha(0f).translationY(-a.dpf(10f)).setDuration(160).withEndAction { (p.parent as? ViewGroup)?.removeView(p) }.start()
    }

    fun begin(): Boolean {
        if (!rec.start()) return false
        a.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        alpha = 0f
        translationY = a.dpf(24f)
        animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        sendBtn.scaleX = 0.6f
        sendBtn.scaleY = 0.6f
        sendBtn.animate().scaleX(if (holding) 1.18f else 1f).scaleY(if (holding) 1.18f else 1f).setDuration(320).setInterpolator(OvershootInterpolator(2.6f)).start()
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        main.post(tick)
        if (holding) post { if (holding && !done) showPill() }
        return true
    }

    private fun togglePause() {
        if (rec.paused) {
            if ((rec.elapsedMs() / 1000) >= VoiceRec.MAX_SEC) return a.note(Tx6.voiceLimit)
            keep = 1f
            trimBar.visibility = View.GONE
            wave.visibility = View.VISIBLE
            rec.resume()
        } else {
            rec.pause()
            keep = 1f
            trimBar.progress = 1000
            trimBar.visibility = View.VISIBLE
            wave.visibility = View.GONE
        }
        drawPause()
    }

    private fun drawPause() {
        pauseIcon.set(if (rec.paused) Icons20.MIC else Icons20.PAUSE)
        pauseIcon.color = if (rec.paused) s.primary else s.onSurfaceVariant
        dot.blinking = !rec.paused
        pauseBtn.animate().scaleX(0.85f).scaleY(0.85f).setDuration(80).withEndAction {
            pauseBtn.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(OvershootInterpolator(3f)).start()
        }.start()
    }

    private fun discard() {
        if (done) return
        done = true
        hidePill()
        performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        main.removeCallbacks(tick)
        rec.cancel()
        a.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        trash.animate().rotation(-18f).setDuration(50).withEndAction {
            trash.animate().rotation(18f).setDuration(60).withEndAction { trash.animate().rotation(0f).setDuration(50).start() }.start()
        }.start()
        animate().alpha(0f).translationY(a.dpf(20f)).setStartDelay(60).setDuration(120).withEndAction { onClose() }.start()
    }

    fun cancelQuietly() {
        if (done) return
        done = true
        hidePill()
        main.removeCallbacks(tick)
        rec.cancel()
        a.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun finish(send: Boolean) {
        if (done) return
        done = true
        hidePill()
        main.removeCallbacks(tick)
        val fullMs = rec.elapsedMs()
        val cutKeep = if (rec.paused) keep else 1f
        val sec0 = ((fullMs + 500) / 1000).toInt().coerceAtMost(VoiceRec.MAX_SEC)
        var ok = rec.stop()
        var sec = sec0
        if (ok && send && cutKeep < 0.97f) {
            val endMs = (fullMs * cutKeep).toLong()
            if (AudioTrim.cut(rec.file, endMs)) {
                sec = ((endMs + 500) / 1000).toInt().coerceAtMost(VoiceRec.MAX_SEC)
                val n = (rec.levels.size * cutKeep).toInt().coerceAtLeast(1)
                while (rec.levels.size > n) rec.levels.removeAt(rec.levels.size - 1)
            }
        }
        a.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (!send || !ok || sec < 1) {
            rec.file.delete()
            if (send && sec < 1) a.errorNote(Tx6.voiceShort)
            animate().alpha(0f).setDuration(160).withEndAction { onClose() }.start()
            return
        }
        val packed = Waves.pack(rec.levels)
        sendBtn.animate().translationY(-a.dpf(36f)).alpha(0f).setDuration(220).setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f)).start()
        wave.animate().translationY(-a.dpf(14f)).alpha(0f).setDuration(220).start()
        animate().alpha(0f).setStartDelay(160).setDuration(160).withEndAction {
            onClose()
            if (schedAt > 0L && onSchedule != null) onSchedule.invoke(rec.file, sec, packed, schedAt) else onSend(rec.file, sec, packed)
        }.start()
    }
}

object VoicePlayer {
    private val main = Handler(Looper.getMainLooper())
    private var mp: MediaPlayer? = null
    var key: String = ""
        private set
    var speed = 1f
        private set
    private val listeners = ArrayList<java.lang.ref.WeakReference<(String) -> Unit>>()

    fun listen(f: (String) -> Unit) {
        listeners.removeAll { it.get() == null }
        listeners.add(java.lang.ref.WeakReference(f))
    }

    private fun emit() {
        listeners.removeAll { it.get() == null }
        listeners.toList().forEach { it.get()?.invoke(key) }
    }

    fun playing(k: String): Boolean = key == k && (try { mp?.isPlaying == true } catch (e: Throwable) { false })

    fun position(k: String): Int = if (key == k) (try { mp?.currentPosition ?: 0 } catch (e: Throwable) { 0 }) else 0

    fun length(k: String): Int = if (key == k) (try { mp?.duration ?: 0 } catch (e: Throwable) { 0 }) else 0

    fun toggle(ctx: Context, k: String, path: String, startFraction: Float = -1f) {
        if (key == k && mp != null) {
            val p = mp!!
            try {
                if (p.isPlaying) p.pause() else {
                    if (startFraction >= 0f) p.seekTo((p.duration * startFraction).toInt())
                    p.start()
                    applySpeed()
                }
            } catch (e: Throwable) {
                Watch.caught(e, "v20_Voice.kt:toggle")
            }
            emit()
            loop()
            return
        }
        stop()
        RoundPlayer.stop()
        try {
            val p = MediaPlayer()
            p.setDataSource(path)
            if (Build.VERSION.SDK_INT >= 21) p.setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
            p.prepare()
            if (startFraction > 0f) p.seekTo((p.duration * startFraction).toInt())
            p.setOnCompletionListener {
                val done = key
                stop()
                VoiceAuto.next(ctx, done)
            }
            p.start()
            mp = p
            key = k
            applySpeed()
            emit()
            loop()
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Voice.kt:play")
            stop()
        }
    }

    fun seek(k: String, fraction: Float) {
        if (key != k) return
        try {
            val p = mp ?: return
            p.seekTo((p.duration * fraction.coerceIn(0f, 1f)).toInt())
        } catch (e: Throwable) {
        }
        emit()
    }

    fun cycleSpeed(): Float {
        speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
        applySpeed()
        emit()
        return speed
    }

    private fun applySpeed() {
        if (Build.VERSION.SDK_INT < 23) return
        try {
            val p = mp ?: return
            if (!p.isPlaying) return
            p.playbackParams = p.playbackParams.setSpeed(speed)
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Voice.kt:speed")
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            emit()
            if (mp != null && (try { mp?.isPlaying == true } catch (e: Throwable) { false })) main.postDelayed(this, 50)
        }
    }

    private fun loop() {
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    fun stop() {
        main.removeCallbacks(ticker)
        try { mp?.stop() } catch (e: Throwable) {}
        try { mp?.release() } catch (e: Throwable) {}
        mp = null
        val was = key
        key = ""
        if (was.isNotEmpty()) listeners.toList().forEach { it.get()?.invoke(was) }
    }
}

object VoiceAuto {
    var queue: (String) -> Pair<String, String>? = { null }

    fun next(ctx: Context, finished: String) {
        val n = queue(finished) ?: return
        VoicePlayer.toggle(ctx, n.first, n.second)
    }
}

class WaveBar(ctx: Context, private val s: Mg, private val bars: IntArray) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    var progress = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var onSeek: ((Float) -> Unit)? = null
    var onScrub: ((Boolean) -> Unit)? = null
    var onScrubMove: ((Float) -> Unit)? = null
    private var dragging = false
    private var playBase = 0f
    private var playAt = 0L
    private var playRate = 0f
    fun setPlayback(f: Float, playing: Boolean, speed: Float, durSec: Int) {
        playBase = f; playAt = android.os.SystemClock.uptimeMillis()
        playRate = if (playing && durSec > 0) speed / durSec else 0f
        if (!dragging) progress = f
        if (playRate > 0f) postInvalidateOnAnimation()
    }

    override fun onDraw(c: Canvas) {
        val n = bars.size
        if (n == 0) return
        val gap = context.dpf(1.6f)
        val bw = max(context.dpf(2f), (width - gap * (n - 1)) / n)
        p.strokeWidth = bw
        val mid = height / 2f
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        // v46: the played part fills smoothly up to the play head (the bar under it is split in two),
        // instead of whole bars switching colour one by one.
        val shown = if (playRate > 0f && !dragging) (playBase + playRate * (android.os.SystemClock.uptimeMillis() - playAt) / 1000f).coerceIn(0f, 1f) else progress
        if (playRate > 0f && shown < 1f) postInvalidateOnAnimation()
        drawBars(c, n, gap, bw, mid, rtl, alpha(0xFF202022.toInt(), 0.28f))
        if (shown > 0f) {
            val edge = width * shown
            c.save()
            if (rtl) c.clipRect(width - edge, 0f, width.toFloat(), height.toFloat())
            else c.clipRect(0f, 0f, edge, height.toFloat())
            drawBars(c, n, gap, bw, mid, rtl, 0xFF3E6FA3.toInt())
            c.restore()
        }
    }

    private fun drawBars(c: Canvas, n: Int, gap: Float, bw: Float, mid: Float, rtl: Boolean, color: Int) {
        p.color = color
        for (i in 0 until n) {
            val x0 = i * (bw + gap) + bw / 2f
            val x = if (rtl) width - x0 else x0
            val h = max(bw, height * (bars[i] / 31f))
            c.drawLine(x, mid - h / 2f, x, mid + h / 2f, p)
        }
    }

    private fun frac(x: Float): Float {
        val f = (x / width).coerceIn(0f, 1f)
        return if (layoutDirection == View.LAYOUT_DIRECTION_RTL) 1f - f else f
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val f = onSeek ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                onScrub?.invoke(true)
                progress = frac(e.x)
                onScrubMove?.invoke(progress)
            }
            MotionEvent.ACTION_MOVE -> if (dragging) { progress = frac(e.x); onScrubMove?.invoke(progress) }
            MotionEvent.ACTION_UP -> {
                if (dragging) f(frac(e.x))
                dragging = false
                onScrub?.invoke(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                onScrub?.invoke(false)
            }
        }
        return true
    }
}

class PlayRing(ctx: Context, private val s: Mg) : View(ctx) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val play = SvgPath.parse(Icons35.HEADPHONES)
    private val pause = SvgPath.parse(Icons20.PAUSE)
    private val down = SvgPath.parse(Icons20.DOWNLOAD)
    private val m = android.graphics.Matrix()
    private val tmp = android.graphics.Path()
    // v46: play ↔ pause ↔ download change with a short cross-scale instead of a hard swap.
    var state = 0
        set(v) {
            if (v == field) return
            val old = iconFor(field)
            field = v
            if (old !== iconFor(v) && isAttachedToWindow) {
                fromIcon = old
                morphAnim?.cancel()
                morphAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 200
                    interpolator = android.view.animation.DecelerateInterpolator()
                    addUpdateListener { morph = it.animatedValue as Float; invalidate() }
                    start()
                }
            } else {
                morph = 1f
            }
            invalidate()
        }
    private var fromIcon: android.graphics.Path? = null
    private var morph = 1f
    private var morphAnim: ValueAnimator? = null

    private fun iconFor(st: Int): android.graphics.Path = when (st) { 1, 3 -> pause; 2 -> down; else -> play }

    var load = 0f
        set(v) { field = v; invalidate() }
    private var spin = 0f
    private val spinner = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 900
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { spin = it.animatedValue as Float; if (state == 3) invalidate() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        spinner.start()
    }

    override fun onDetachedFromWindow() {
        spinner.cancel()
        morphAnim?.cancel()
        morph = 1f
        super.onDetachedFromWindow()
    }

    private fun drawIcon(c: Canvas, path: android.graphics.Path, sc: Float, scale: Float, a: Float) {
        m.reset()
        m.setScale(sc, sc)
        m.postTranslate(width / 2f - 12f * sc, height / 2f - 12f * sc)
        m.postScale(scale, scale, width / 2f, height / 2f)
        tmp.reset()
        path.transform(m, tmp)
        icon.color = android.graphics.Color.WHITE
        icon.alpha = (a * 255).toInt().coerceIn(0, 255)
        c.drawPath(tmp, icon)
        icon.alpha = 255
    }

    override fun onDraw(c: Canvas) {
        val r = min(width, height) / 2f
        bg.color = 0xFF202022.toInt()
        c.drawCircle(width / 2f, height / 2f, r, bg)
        // v35: while it comes down: ‖ (tap to pause); paused or not started: ↓ (it goes on from where it stopped).
        val path = iconFor(state)
        val sc = r * 1.1f / 24f
        val old = fromIcon
        if (morph < 1f && old != null) {
            drawIcon(c, old, sc, 1f - 0.5f * morph, 1f - morph)
            drawIcon(c, path, sc, 0.5f + 0.5f * morph, morph)
        } else {
            drawIcon(c, path, sc, 1f, 1f)
        }
        if (state == 3 || (state == 2 && load > 0f)) {
            arc.color = android.graphics.Color.WHITE
            arc.strokeWidth = r * 0.1f
            val rr = RectF(width / 2f - r * 0.82f, height / 2f - r * 0.82f, width / 2f + r * 0.82f, height / 2f + r * 0.82f)
            if (state == 3) c.drawArc(rr, -90f + spin, max(20f, 360f * load), false, arc)
            else c.drawArc(rr, -90f, 360f * load, false, arc.apply { alpha = 150 })
            arc.alpha = 255
        }
    }
}

object VoiceFiles {
    fun local(ctx: Context, m: CloudMedia): File = MediaFiles.target(ctx, m.id, "voice", "voice.m4a")

    fun ready(ctx: Context, m: CloudMedia): String? {
        val f = local(ctx, m)
        return if (f.exists() && f.length() > 0) f.absolutePath else null
    }
}

class VoiceBubble(
    private val a: V3Activity,
    private val s: Mg,
    private val ch: Channel,
    private val post: Post,
    private val m: CloudMedia?,
    private val localPath: String?,
    private val footer: View?,
    private val onLong: () -> Unit,
) : LinearLayout(a) {
    private val key = "v:" + ch.id + ":" + (m?.id ?: ("local" + post.id))
    private val ring = PlayRing(a, s)
    private val bars = WaveBar(a, s, Waves.unpack(m?.wave ?: VoiceLocal.wave(post)))
    private val time = a.text("", Ty.labelMedium, 0xFF5A5E66.toInt(), 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
    private val speedChip = a.text("1x", Ty.labelSmall, 0xFF202022.toInt(), 1).apply {
        gravity = Gravity.CENTER
        setPadding(a.dp(7), a.dp(1), a.dp(7), a.dp(1))
        textDirection = View.TEXT_DIRECTION_LTR
    }
    private val dur = m?.dur ?: VoiceLocal.dur(post)
    private var scrubbing = false
    private var loading = false
    private val listener: (String) -> Unit = { k -> if (k == key || k.isEmpty() || VoicePlayer.key != key) sync() }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(a.dp(10), a.dp(10), a.dp(12), a.dp(6))
        background = rounded(android.graphics.Color.WHITE, a.dpf(18f))
        minimumWidth = a.dp(240)
        ring.isClickable = true
        ring.setOnClickListener { tap() }
        ring.setOnLongClickListener { onLong(); true }
        // v46: the button gives under the finger, then springs back.
        ring.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(OvershootInterpolator(2.5f)).start()
            }
            false
        }
        addView(ring, lp(a.dp(44), a.dp(44)))
        val col = a.column()
        bars.onSeek = { f ->
            if (VoicePlayer.key == key) VoicePlayer.seek(key, f) else path()?.let { VoicePlayer.toggle(a, key, it, f) }
        }
        bars.onScrub = { on -> scrubbing = on; if (!on) sync() }
        bars.onScrubMove = { f -> time.text = Waves.time((f * dur).toInt()) + " / " + Waves.time(dur) }
        col.addView(bars, lp(MATCH, a.dp(30)))
        val meta = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        meta.addView(time, lp(WRAP, WRAP))
        speedChip.background = rounded(alpha(0xFF202022.toInt(), 0.08f), a.dpf(9f))
        speedChip.isClickable = true
        speedChip.setOnClickListener {
            val sp = VoicePlayer.cycleSpeed()
            speedChip.text = speedLabel(sp)
            speedChip.animate().scaleX(1.25f).scaleY(1.25f).setDuration(90).withEndAction {
                speedChip.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(OvershootInterpolator(3f)).start()
            }.start()
        }
        meta.addView(speedChip, lp(WRAP, WRAP).apply { marginStart = a.dp(8) })
        meta.addView(View(a), lp(0, 1, 1f))
        if (footer != null) { tintFooter(footer); meta.addView(footer, lp(WRAP, WRAP)) }
        col.addView(meta, lp(MATCH, WRAP).apply { topMargin = a.dp(2) })
        addView(col, lp(0, WRAP, 1f).apply { marginStart = a.dp(10) })
        sync()
    }

    private fun tintFooter(v: View) {
        if (v is TextView) v.setTextColor(alpha(0xFF202022.toInt(), 0.55f))
        if (v is ViewGroup) for (i in 0 until v.childCount) tintFooter(v.getChildAt(i))
    }

    private fun speedLabel(sp: Float) = when (sp) { 1.5f -> "1.5x"; 2f -> "2x"; else -> "1x" }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        VoicePlayer.listen(listener)
        sync()
        if (m != null && path() == null && DownloadPrefs.auto(a)) fetch(play = false)
    }

    private fun path(): String? = localPath?.takeIf { File(it).exists() } ?: m?.let { VoiceFiles.ready(a, it) }

    private fun fetch(play: Boolean) {
        val media = m ?: return
        if (loading) return
        loading = true
        ring.state = 3
        val f = VoiceFiles.local(a, media)
        Transfer.download(a, media.id, f, media.size, { ring.load = it }) { ok ->
            loading = false
            if (!ok) {
                ring.state = 2
                return@download
            }
            sync()
            if (play) VoicePlayer.toggle(a, key, f.absolutePath)
        }
    }

    private fun tap() {
        val p = path()
        if (p == null) return fetch(play = true)
        VoicePlayer.toggle(a, key, p)
    }

    fun sync() {
        val here = VoicePlayer.key == key
        val on = VoicePlayer.playing(key)
        if (!loading) ring.state = when {
            on -> 1
            path() == null -> 2
            else -> 0
        }
        ring.contentDescription = if (on) Tx46d.voicePause else Tx46d.voicePlay
        if (!scrubbing) {
            val len = VoicePlayer.length(key)
            bars.setPlayback(if (here && len > 0) VoicePlayer.position(key).toFloat() / len else 0f, on, VoicePlayer.speed, dur)
        }
        val pos = if (here) VoicePlayer.position(key) / 1000 else 0
        if (!scrubbing) time.text = if (here) Waves.time(pos) + " / " + Waves.time(dur) else Waves.time(dur) + (if (path() == null && m != null) " · " + FileStore.sizeText(m.size) else "")
        speedChip.text = speedLabel(VoicePlayer.speed)
        speedChip.visibility = if (here) View.VISIBLE else View.GONE
    }
}

object VoiceLocal {
    private val paths = HashMap<Post, Triple<String, Int, String>>()

    fun put(p: Post, path: String, dur: Int, wave: String) {
        paths[p] = Triple(path, dur, wave)
    }

    fun path(p: Post): String? = paths[p]?.first
    fun dur(p: Post): Int = paths[p]?.second ?: 0
    fun wave(p: Post): String = paths[p]?.third ?: ""
    fun has(p: Post): Boolean = paths.containsKey(p)
}

object RoomMicGuard {
    fun busy(): Boolean = try {
        RoomEngine.active
    } catch (e: Throwable) {
        false
    }
}

object RecState48 {
    @Volatile var voice = false
    @Volatile var round = false
    fun on(): Boolean = voice || round
}


object AudioTrim {
    fun cut(f: File, endMs: Long): Boolean {
        val out = File(f.parentFile, f.name + ".t.m4a")
        var ex: android.media.MediaExtractor? = null
        var mx: android.media.MediaMuxer? = null
        return try {
            ex = android.media.MediaExtractor()
            ex.setDataSource(f.absolutePath)
            var tr = -1
            for (i in 0 until ex.trackCount) if (ex.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { tr = i; break }
            if (tr < 0) return false
            ex.selectTrack(tr)
            mx = android.media.MediaMuxer(out.absolutePath, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dst = mx.addTrack(ex.getTrackFormat(tr))
            mx.start()
            val buf = java.nio.ByteBuffer.allocate(256 * 1024)
            val info = android.media.MediaCodec.BufferInfo()
            val endUs = endMs * 1000
            while (true) {
                val n = ex.readSampleData(buf, 0)
                val t = ex.sampleTime
                if (n < 0 || t < 0 || t > endUs) break
                info.set(0, n, t, if (ex.sampleFlags and android.media.MediaExtractor.SAMPLE_FLAG_SYNC != 0) android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                mx.writeSampleData(dst, buf, info)
                ex.advance()
            }
            mx.stop()
            mx.release()
            mx = null
            ex.release()
            ex = null
            f.delete()
            out.renameTo(f)
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Voice.kt:trim")
            try { mx?.release() } catch (x: Throwable) {}
            try { ex?.release() } catch (x: Throwable) {}
            out.delete()
            false
        }
    }
}


/** The paused recording as bars (tall and short by the sound); drag anywhere to move the cut, what is after it dims. */
class TrimWave(ctx: Context, private val hot: Int, private val dim: Int, private val levels: () -> List<Int>) : View(ctx) {
    var progress = 1000
        set(v) { field = v.coerceIn(0, 1000); invalidate() }
    var onUser: ((Int) -> Unit)? = null
    private val pa = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var snap: List<Int> = emptyList()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        snap = levels()
    }

    override fun setVisibility(v: Int) {
        super.setVisibility(v)
        if (v == VISIBLE) { snap = levels(); invalidate() }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f) return
        val gap = context.dpf(2f)
        val bw = context.dpf(2.4f)
        val n = max(8, (w / (bw + gap)).toInt())
        val cut = progress / 1000f
        pa.strokeWidth = bw
        for (i in 0 until n) {
            val lv = if (snap.isEmpty()) 4 else {
                val a0 = i * snap.size / n
                val b0 = max(a0 + 1, (i + 1) * snap.size / n)
                var pk = 1
                for (k in a0 until min(b0, snap.size)) pk = max(pk, snap[k])
                pk
            }
            val bh = max(context.dpf(3f), h * (0.12f + 0.88f * lv / 31f))
            val x = bw / 2 + i * (bw + gap)
            pa.color = if ((i + 0.5f) / n <= cut) hot else dim
            pa.alpha = if ((i + 0.5f) / n <= cut) 255 else 110
            c.drawLine(x, (h - bh) / 2, x, (h + bh) / 2, pa)
        }
        pa.color = hot
        pa.alpha = 255
        pa.strokeWidth = context.dpf(2.5f)
        val hx = (w * cut).coerceIn(2f, w - 2f)
        c.drawLine(hx, 0f, hx, h, pa)
        c.drawCircle(hx, h / 2, context.dpf(5f), pa)
    }

    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> parent?.requestDisallowInterceptTouchEvent(true)
            android.view.MotionEvent.ACTION_MOVE, android.view.MotionEvent.ACTION_UP -> {}
            else -> return true
        }
        progress = (e.x / max(1f, width.toFloat()) * 1000f).toInt()
        onUser?.invoke(progress)
        return true
    }
}
