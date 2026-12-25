// v35: the full-screen video player is its own screen now (it used to be a dialog):
//  - it turns with the phone (sensor), fills every screen shape: notches and punch-holes (display cutouts),
//    rounded corners, tall 20:9 screens and tablets, using the phone's own safe areas (no per-model list to age);
//  - pull it down to close it, like a photo;
//  - it plays only the copy on the phone (a video is downloaded first, then it opens), so seeking is instant;
//  - while you drag the time line a small picture of that moment shows above your finger;
//  - leaving the app pauses it and coming back shows it again (never a black screen);
//  - the caption keeps its moving Passkal emoji.
package com.Passkalchannel

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Opening a video: only once it is on the phone. Otherwise the tap downloads it (and the cell shows the progress). */
object VideoOpen {
    fun open(a: V3Activity, ch: Channel, post: Post, m: CloudMedia) {
        if (!Once.ok("video_open_" + m.id, 900)) return
        val f = VideoGet.ready(a, m)
        if (f == null) {
            if (VideoGet.progress(m.id) == null) {
                if (!Features.media) return a.note(Tx35.featureOff)
                VideoGet.start(a, m)
                a.note(Tx35.videoDownloadFirst)
            }
            return
        }
        InlineVideo.stop()
        VoicePlayer.stop()
        VideoHand.set(ch, post, m, f)
        try {
            a.startActivity(Intent(a, V35VideoActivity::class.java))
            a.overridePendingTransition(0, 0)
        } catch (e: Throwable) { Watch.caught(e, "v35_Video.kt:start") }
    }
}

/** What the player screen needs (kept in memory: a post, its channel and the file). */
object VideoHand {
    var ch: Channel? = null
    var post: Post? = null
    var media: CloudMedia? = null
    var file: File? = null
    /** Opened from the channel's media page: the menu also has "Show in channel". */
    var fromShared = false

    fun set(c: Channel, p: Post, m: CloudMedia, f: File) {
        ch = c; post = p; media = m; file = f
    }
}

class V35VideoActivity : V3Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private lateinit var stage: FrameLayout
    private lateinit var box: AspectBox
    private lateinit var surface: TextureView
    private var player: androidx.media3.exoplayer.ExoPlayer? = null
    private lateinit var bar: SeekLine
    private lateinit var timeL: TextView
    private lateinit var timeR: TextView
    private lateinit var playIcon: SvgIcon
    private lateinit var controls: LinearLayout
    private lateinit var top: LinearLayout
    private lateinit var preview: FrameLayout
    private lateinit var previewPic: ImageView
    private lateinit var previewTime: TextView
    private lateinit var flash: SeekFlash46
    private var shown = true
    private var prepared = false
    private var wasPlaying = true
    private var speed = 1f
    private var ch: Channel? = null
    private var post: Post? = null
    private var m: CloudMedia? = null
    private var file: File? = null
    private val frames = Executors.newSingleThreadExecutor()
    @Volatile private var retriever: MediaMetadataRetriever? = null
    @Volatile private var wantFrame = -1L
    private var frameBusy = false

    private val tick = object : Runnable {
        override fun run() {
            val p = player
            if (prepared && p != null) {
                val d = p.duration.coerceAtLeast(1)
                bar.progress = p.currentPosition.toFloat() / d
                bar.buffered = 1f
                timeL.text = timeText(p.currentPosition / 1000)
                timeR.text = timeText(d / 1000)
                playIcon.set(if (p.isPlaying) Icons20.PAUSE else Icons20.PLAY)
            }
            main.postDelayed(this, 250)
        }
    }
    private val hideLater = Runnable { showControls(false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = VideoHand.ch
        val p = VideoHand.post
        val mm = VideoHand.media
        val f = VideoHand.file
        // Opened again by the system after the app was closed: nothing to show, back to the chat.
        if (c == null || p == null || mm == null || f == null || !f.exists()) return finish()
        ch = c; post = p; m = mm; file = f
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (c.protect) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // Every screen shape: draw under the notch / punch-hole too; the controls keep to the safe area.
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        build()
        setContentView(root)
        immersive()
        try { open(Uri.fromFile(f)) } catch (e: Throwable) {
            Watch.caught(e, "v35_Video.kt:open")
            errorNote(Tx6.videoPlayError)
        }
        main.post(tick)
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(160).start()
    }

    private fun build() {
        val a = this
        root = FrameLayout(a).apply { setBackgroundColor(Color.BLACK) }
        stage = FrameLayout(a)
        box = AspectBox(a)
        surface = TextureView(a)
        val mm = m!!
        box.ratio = if (mm.w > 0 && mm.h > 0) mm.w.toFloat() / mm.h else 0f
        box.addView(surface, FrameLayout.LayoutParams(MATCH, MATCH))
        stage.addView(box, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        root.addView(stage, FrameLayout.LayoutParams(MATCH, MATCH))
        // v46: the double-tap feedback (draws only; taps go through to the video).
        flash = SeekFlash46(a)
        root.addView(flash, FrameLayout.LayoutParams(MATCH, MATCH))

        top = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(4), a.dp(8), a.dp(4), a.dp(8))
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x99000000.toInt(), 0))
        }
        top.addView(round(if (rtl3) Icons20.CHEVRON_RIGHT else Icons20.CHEVRON_LEFT) { close() })
        top.addView(a.text(ch!!.title, Ty.titleMedium, Color.WHITE, 1), lp(0, WRAP, 1f).apply { marginStart = a.dp(8) })
        top.addView(round(Icons20.SAVE) { save() })
        top.addView(round(Icons35.MORE) { menu() })
        root.addView(top, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))

        controls = a.column().apply {
            setPadding(a.dp(16), a.dp(24), a.dp(16), a.dp(16))
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC000000.toInt(), 0))
        }
        val pp = post!!
        if (pp.text.isNotBlank()) {
            // The caption with its formatting and moving Passkal emoji (as in the chat).
            val sp: CharSequence = if (pp.ents.isNotEmpty()) Ents.render(s, pp.text, pp.ents) { url -> LinkGuard.open(a, s, url) } else pp.text
            val tv = a.text("", Ty.bodyMedium, Color.WHITE, 4).apply {
                text = sp
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                movementMethod = android.text.method.LinkMovementMethod.getInstance()
            }
            PkSpanCtx.host(tv)
            controls.addView(tv, lp(MATCH, WRAP).apply { bottomMargin = a.dp(10) })
        }
        bar = SeekLine(a, s)
        bar.onSeek = { fr -> seekTo(fr, true) }
        bar.onDrag = { fr -> dragAt(fr) }
        bar.onDragEnd = { preview.visibility = View.GONE }
        controls.addView(bar, lp(MATCH, a.dp(28)))
        val times = a.row()
        timeL = a.text("0:00", Ty.labelMedium, Color.WHITE, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
        timeR = a.text(timeText(mm.dur.toLong()), Ty.labelMedium, Color.WHITE, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
        times.addView(timeL)
        times.addView(View(a), lp(0, 1, 1f))
        times.addView(timeR)
        controls.addView(times, lp(MATCH, WRAP))
        val skipButton = { forward: Boolean, tap: () -> Unit ->
            FrameLayout(a).apply {
                isClickable = true
                background = oval(0x22FFFFFF)
                val ic = SvgIcon(a, Icons35.REPLAY, Color.WHITE)
                if (forward) ic.scaleX = -1f
                addView(ic, flp(a.dp(30), a.dp(30), Gravity.CENTER))
                addView(a.text("10", Ty.labelSmall, Color.WHITE, 1).apply { textSize = 9f; includeFontPadding = false; textDirection = View.TEXT_DIRECTION_LTR }, flp(WRAP, WRAP, Gravity.CENTER).apply { topMargin = a.dp(2) })
                setOnClickListener { tap() }
            }
        }
        val buttons = a.row().apply { gravity = Gravity.CENTER }
        buttons.addView(skipButton(false) { skip(-10_000) }, lp(a.dp(56), a.dp(56)))
        playIcon = SvgIcon(a, Icons20.PAUSE, Color.WHITE)
        val play = FrameLayout(a).apply {
            background = oval(0x33FFFFFF)
            isClickable = true
            addView(playIcon, flp(a.dp(32), a.dp(32), Gravity.CENTER))
            setOnClickListener { togglePlay() }
        }
        buttons.addView(play, lp(a.dp(68), a.dp(68)).apply { setMargins(a.dp(24), 0, a.dp(24), 0) })
        buttons.addView(skipButton(true) { skip(10_000) }, lp(a.dp(56), a.dp(56)))
        controls.addView(buttons, lp(MATCH, WRAP).apply { topMargin = a.dp(6) })
        root.addView(controls, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))

        // The small picture of the moment under your finger while you drag the time line.
        preview = FrameLayout(a).apply {
            visibility = View.GONE
            background = rounded(0xEE111111.toInt(), a.dpf(12f))
            setPadding(a.dp(3), a.dp(3), a.dp(3), a.dp(3))
            elevation = a.dpf(8f)
        }
        previewPic = ImageView(a).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(Color.BLACK, a.dpf(10f))
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        preview.addView(previewPic, FrameLayout.LayoutParams(MATCH, MATCH))
        previewTime = a.text("0:00", Ty.labelMedium, Color.WHITE, 1).apply {
            textDirection = View.TEXT_DIRECTION_LTR
            setPadding(a.dp(6), a.dp(1), a.dp(6), a.dp(1))
            background = rounded(0x99000000.toInt(), a.dpf(8f))
        }
        preview.addView(previewTime, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = a.dp(4) })
        root.addView(preview, FrameLayout.LayoutParams(a.dp(160), a.dp(96)))

        root.setOnApplyWindowInsetsListener { _, ins -> safeArea(ins); ins }
        attachGestures()
    }

    /** Keeps the bars and buttons out of notches, punch-holes and the system bars, in any direction. */
    @Suppress("DEPRECATION")
    private fun safeArea(ins: android.view.WindowInsets) {
        var l = ins.systemWindowInsetLeft
        var t = ins.systemWindowInsetTop
        var r = ins.systemWindowInsetRight
        var b = ins.systemWindowInsetBottom
        if (Build.VERSION.SDK_INT >= 28) ins.displayCutout?.let { c ->
            l = max(l, c.safeInsetLeft); t = max(t, c.safeInsetTop); r = max(r, c.safeInsetRight); b = max(b, c.safeInsetBottom)
        }
        if (Build.VERSION.SDK_INT >= 30) {
            val g = ins.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            l = max(l, g.left); t = max(t, g.top); r = max(r, g.right); b = max(b, g.bottom)
        }
        top.setPadding(dp(4) + l, dp(8) + t, dp(4) + r, dp(8))
        controls.setPadding(dp(16) + l, dp(24), dp(16) + r, dp(16) + b)
    }

    @Suppress("DEPRECATION")
    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(android.view.WindowInsets.Type.systemBars())
                it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    /** Turning the phone: the same screen re-lays out (the video goes on, no restart). */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::root.isInitialized) return
        root.requestApplyInsets()
        box.requestLayout()
        preview.visibility = View.GONE
        poke()
    }

    /* ---------- touch: tap = controls, double tap = ±10 s, pull down = close ---------- */

    private fun attachGestures() {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var dragging = false
        var lastTap = 0L
        var streakUntil = 0L
        var streakLeft = false
        var vt: android.view.VelocityTracker? = null
        // A jump by double tap; more taps on the same side soon after keep jumping (no need to double tap again).
        fun jump(left: Boolean) {
            if (!prepared) return
            skip(if (left != rtl3) -10_000 else 10_000)
            flash.show(!left, 10)
            streakUntil = android.os.SystemClock.uptimeMillis() + 700
            streakLeft = left
        }
        val zoomer = Zoomer(stage.context, surface, 4f)
        stage.setOnTouchListener { _, e ->
            if (zoomer.touch(e)) {
                if (dragging) {
                    dragging = false
                    stage.translationY = 0f
                    stage.scaleX = 1f
                    stage.scaleY = 1f
                    root.background = android.graphics.drawable.ColorDrawable(Color.BLACK)
                }
                return@setOnTouchListener true
            }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; dragging = false
                    vt?.recycle(); vt = android.view.VelocityTracker.obtain(); vt?.addMovement(e)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(e)
                    val dy = e.rawY - downY
                    val dx = e.rawX - downX
                    if (!dragging && dy > slop * 1.5f && abs(dy) > abs(dx) * 1.4f) {
                        dragging = true
                        showControls(false)
                    }
                    if (dragging) {
                        val d = max(0f, dy)
                        stage.translationY = d
                        val k = 1f - min(0.25f, d / (root.height.coerceAtLeast(1) * 2f))
                        stage.scaleX = k
                        stage.scaleY = k
                        root.background = android.graphics.drawable.ColorDrawable(Color.argb((255 * (1f - min(1f, d / (root.height * 0.6f).coerceAtLeast(1f)))).toInt(), 0, 0, 0))
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    vt?.addMovement(e)
                    vt?.computeCurrentVelocity(1000)
                    val vy = vt?.yVelocity ?: 0f
                    vt?.recycle(); vt = null
                    if (dragging) {
                        val dy = e.rawY - downY
                        if (dy > root.height * 0.18f || vy > 1800f) close(true)
                        else {
                            stage.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(220).start()
                            root.background = android.graphics.drawable.ColorDrawable(Color.BLACK)
                        }
                    } else if (e.actionMasked == MotionEvent.ACTION_UP && abs(e.rawX - downX) < slop && abs(e.rawY - downY) < slop) {
                        val now = android.os.SystemClock.uptimeMillis()
                        val left = e.x < stage.width / 2f
                        if (now < streakUntil && left == streakLeft) {
                            lastTap = 0
                            main.removeCallbacks(singleTap)
                            jump(left)
                        } else if (now - lastTap < 280) {
                            lastTap = 0
                            main.removeCallbacks(singleTap)
                            jump(left)
                        } else {
                            lastTap = now
                            main.postDelayed(singleTap, 280)
                        }
                    }
                    dragging = false
                    true
                }
                else -> false
            }
        }
    }

    private val singleTap = Runnable { showControls(!shown) }

    /* ---------- playing ---------- */

    private fun open(u: Uri) {
        val p = androidx.media3.exoplayer.ExoPlayer.Builder(this).build()
        player = p
        // Sound: asks for the speaker like any video app, and pauses when headphones are pulled out.
        p.setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
            .setUsage(androidx.media3.common.C.USAGE_MEDIA)
            .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
            .build(), true)
        p.setHandleAudioBecomingNoisy(true)
        p.setVideoTextureView(surface)
        p.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
        p.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    androidx.media3.common.Player.STATE_READY -> if (!prepared) { prepared = true; poke() }
                    androidx.media3.common.Player.STATE_ENDED -> showControls(true)
                }
            }

            override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) {
                if (v.width > 0 && v.height > 0) box.ratio = v.width * v.pixelWidthHeightRatio / v.height
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Watch.warn("video_play", error.errorCodeName + "/file35")
                errorNote(Tx6.videoPlayError)
            }
        })
        p.setMediaItem(androidx.media3.common.MediaItem.fromUri(u))
        p.prepare()
        p.playWhenReady = true
        frames.execute {
            try {
                retriever = MediaMetadataRetriever().apply { setDataSource(file!!.absolutePath) }
            } catch (e: Throwable) {}
        }
    }

    private fun seekTo(fr: Float, exact: Boolean) {
        val p = player ?: return
        if (!prepared) return
        p.setSeekParameters(if (exact) androidx.media3.exoplayer.SeekParameters.EXACT else androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC)
        p.seekTo((p.duration * fr).toLong().coerceIn(0, p.duration.coerceAtLeast(0)))
        preview.visibility = View.GONE
        poke()
    }

    /** While dragging: the picture of that moment above the finger (one frame at a time, newest wins). */
    private fun dragAt(fr: Float) {
        val p = player ?: return
        if (!prepared) return
        main.removeCallbacks(hideLater)
        val ms = (p.duration * fr).toLong().coerceAtLeast(0)
        previewTime.text = timeText(ms / 1000)
        val loc = IntArray(2)
        bar.getLocationInWindow(loc)
        val rootLoc = IntArray(2)
        root.getLocationInWindow(rootLoc)
        val xFrac = if (bar.layoutDirection == View.LAYOUT_DIRECTION_RTL) 1f - fr else fr
        val cx = loc[0] - rootLoc[0] + bar.width * xFrac
        val w = preview.layoutParams.width
        val h = preview.layoutParams.height
        preview.translationX = (cx - w / 2f).coerceIn(dp(8).toFloat(), (root.width - w - dp(8)).toFloat())
        preview.translationY = (loc[1] - rootLoc[1] - h - dp(14)).toFloat()
        if (preview.visibility != View.VISIBLE) preview.visibility = View.VISIBLE
        wantFrame = ms
        if (frameBusy) return
        frameBusy = true
        frames.execute { grabLoop() }
    }

    private fun grabLoop() {
        var done = -2L
        while (wantFrame != done) {
            val ms = wantFrame
            done = ms
            val r = retriever ?: break
            val b: Bitmap? = try {
                if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, dp(160), dp(96))
                else r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (e: Throwable) { null }
            if (b != null) main.post { if (preview.visibility == View.VISIBLE) previewPic.setImageBitmap(b) }
        }
        main.post { frameBusy = false }
    }

    private fun round(icon: String, label: String? = null, click: (FrameLayout) -> Unit): FrameLayout {
        val f = FrameLayout(this)
        f.background = ripple(Color.WHITE, null, oval(Color.WHITE))
        f.isClickable = true
        f.addView(SvgIcon(this, icon, Color.WHITE), flp(dp(24), dp(24), Gravity.CENTER))
        if (label != null) f.addView(text(label, Ty.labelSmall, Color.WHITE, 1).apply { gravity = Gravity.CENTER }, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        f.layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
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
        controls.isEnabled = on
        if (on) {
            main.removeCallbacks(hideLater)
            main.postDelayed(hideLater, 3500)
        }
    }

    private fun togglePlay() {
        val p = player ?: return
        if (!prepared) return
        if (p.playbackState == androidx.media3.common.Player.STATE_ENDED) p.seekTo(0)
        if (p.isPlaying) p.pause() else p.play()
        // v46: the round button gives a small press-and-spring so the tap is felt.
        (playIcon.parent as? View)?.let { b ->
            b.animate().cancel()
            b.scaleX = 0.86f
            b.scaleY = 0.86f
            b.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(android.view.animation.OvershootInterpolator(2.6f)).start()
        }
        poke()
    }

    private fun skip(ms: Int) {
        val p = player ?: return
        if (!prepared) return
        p.setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC)
        p.seekTo((p.currentPosition + ms).coerceIn(0, p.duration.coerceAtLeast(0)))
        poke()
    }

    private fun menu() {
        val speeds = listOf(0.5f, 1f, 1.25f, 1.5f, 2f)
        val shared = VideoHand.fromShared
        val c = ch
        val pp = post
        ActionSheet(this, null, listOfNotNull(
            if (shared && c != null && pp != null && pp.id > 1) SheetAction(Tx35.sharedShow, R.drawable.ic_chat) { VideoHand.fromShared = false; JumpTo.open(this, c.id, pp) } else null,
            SheetAction(Tx6.videoSave, R.drawable.ic_download) { save() },
            SheetAction(Txt.copy, R.drawable.ic_content_copy) { copyNote(RichText.plain(post?.text.orEmpty()).ifBlank { ch?.title.orEmpty() }, Txt.copied) },
            SheetAction(Tx35.videoSpeed + " · " + speedLabel(speed), R.drawable.ic_clock) {
                Pick35.show(this, Tx35.videoSpeed, speeds.map { speedLabel(it) }, speeds.indexOf(speed).coerceAtLeast(1)) { i ->
                    speed = speeds[i]
                    player?.setPlaybackSpeed(speed)
                }
            },
        )).show()
    }

    private fun speedLabel(v: Float): String = (if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()) + "×"

    private fun save() {
        val c = ch ?: return
        val mm = m ?: return
        if (c.protect) return errorNote(Tx6.videoSavePrivate)
        note(Tx6.videoSaving)
        VideoSaver.save(this, mm) { ok -> if (ok) note(Tx6.videoSaved) else errorNote(Tx6.downloadFailed) }
    }

    private fun close(fromDrag: Boolean = false) {
        if (fromDrag) {
            stage.animate().translationY(root.height.toFloat()).alpha(0f).setDuration(200).withEndAction { finish() }.start()
            root.animate().alpha(0f).setDuration(200).start()
        } else finish()
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    /* ---------- the app goes to the background and back: paused, then shown again (never black) ---------- */

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        try { player?.pause() } catch (e: Throwable) {}
        super.finish()
        overridePendingTransition(0, 0)
    }

    override fun onStop() {
        super.onStop()
        val p = player ?: return
        wasPlaying = p.isPlaying
        p.pause()
    }

    override fun onStart() {
        super.onStart()
        val p = player ?: return
        // The picture comes back on the screen (a fresh surface after the app was away).
        p.setVideoTextureView(surface)
        showControls(true)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        try { player?.clearVideoTextureView(surface) } catch (e: Throwable) {}
        try { player?.release() } catch (e: Throwable) {}
        player = null
        frames.execute { try { retriever?.release() } catch (e: Throwable) {}; retriever = null }
        frames.shutdown()
        if (VideoHand.file == file) { VideoHand.ch = null; VideoHand.post = null; VideoHand.media = null; VideoHand.file = null }
        super.onDestroy()
    }
}
