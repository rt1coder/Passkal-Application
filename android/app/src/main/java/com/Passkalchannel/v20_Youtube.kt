package com.Passkalchannel

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object YtRules {
    private val allowed = listOf("youtube.com", "youtu.be", "ytimg.com", "googlevideo.com", "ggpht.com", "gstatic.com", "youtube-nocookie.com")

    fun blocked(u: Uri?): Boolean {
        if (u == null) return true
        val scheme = u.scheme.orEmpty()
        if (scheme == "about" || scheme == "data" || scheme == "blob") return false
        if (scheme != "https") return true
        val host = u.host.orEmpty().lowercase()
        val path = (u.path.orEmpty() + "?" + u.query.orEmpty()).lowercase()
        if (host.startsWith("accounts.") || host.contains("accounts.google")) return true
        if (path.contains("servicelogin") || path.contains("signin") || path.contains("/account") || path.contains("action_handle_signin")) return true
        if (path.startsWith("/upload") || path.contains("/channel_switcher")) return true
        return allowed.none { host == it || host.endsWith(".$it") }
    }

    fun idOf(url: String?): String {
        if (url == null) return ""
        val m = Regex("(?:[?&]v=|/shorts/|youtu\\.be/|/embed/|/live/)([A-Za-z0-9_-]{11})").find(url) ?: return ""
        return m.groupValues[1]
    }
}

private class YtCard(ctx: Context) : FrameLayout(ctx) {
    var onDrag: ((Float) -> Unit)? = null
    var onRelease: ((Float, Float) -> Unit)? = null
    var onTapDocked: (() -> Unit)? = null
    var docked = false
    var hit: View? = null
    /** Parked out of sight on another screen: playing, never touched. */
    var ghost = false
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var vt: VelocityTracker? = null

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (ghost) return false
        val h = hit
        if (docked && h != null && e.actionMasked == MotionEvent.ACTION_DOWN) {
            var x = 0f
            var y = 0f
            var v: View? = h
            while (v != null && v !== this) {
                x += v.left
                y += v.top
                v = v.parent as? View
            }
            if (e.x < x || e.y < y || e.x > x + h.width || e.y > y + h.height) return false
        }
        return super.dispatchTouchEvent(e)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                dragging = false
                vt?.recycle()
                vt = VelocityTracker.obtain()
                vt?.addMovement(e)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                if (startsDrag(e)) return true
            }
        }
        return docked
    }

    private fun startsDrag(e: MotionEvent): Boolean {
        if (docked || dragging) return dragging
        val dx = e.rawX - downX
        val dy = e.rawY - downY
        if (dy > slop * 1.5f && abs(dy) > abs(dx) * 1.4f) {
            dragging = true
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return dragging
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        vt?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (startsDrag(e)) onDrag?.invoke(max(0f, e.rawY - downY))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    vt?.computeCurrentVelocity(1000)
                    onRelease?.invoke(max(0f, e.rawY - downY), vt?.yVelocity ?: 0f)
                } else if (docked && e.actionMasked == MotionEvent.ACTION_UP && abs(e.rawY - downY) < slop * 2) {
                    onTapDocked?.invoke()
                }
                dragging = false
                vt?.recycle()
                vt = null
            }
        }
        return true
    }
}

/**
 * The room's player. Android tells a WebView it is hidden when the app goes to the background, and
 * the video then stops; the room keeps going in the background, so the player is never told.
 */
class YtWeb(ctx: Context) : WebView(ctx) {
    override fun onWindowVisibilityChanged(visibility: Int) {
        if (visibility != View.GONE) super.onWindowVisibilityChanged(View.VISIBLE)
    }
}

class YtPlayerBridge(private val gen: Int) {
    @JavascriptInterface
    fun err(code: String) {
        YtRoom.post { YtRoom.playerError(gen, code) }
    }

    @JavascriptInterface
    fun tap(need: String) {
        YtRoom.post { YtRoom.needTap(gen, need == "1") }
    }

    @JavascriptInterface
    fun st(json: String) {
        YtRoom.post { YtRoom.playerState(gen, json) }
    }

    @JavascriptInterface
    fun ready() {
        YtRoom.post { YtRoom.playerReady(gen) }
    }
}

class YtPickBridge {
    @JavascriptInterface
    fun pick(id: String, title: String) {
        YtRoom.post { YtRoom.pick(id, title) }
    }
}

@SuppressLint("SetJavaScriptEnabled")
object YtRoom {
    private val main = Handler(Looper.getMainLooper())
    private val idRe = Regex("^[A-Za-z0-9_-]{11}$")
    private const val PAD = 6
    private var act: V3Activity? = null
    private var place: FrameLayout? = null
    /** In the room the player sits in the room's own layout (where the mics were); on the channel screen it floats. */
    private var stage: FrameLayout? = null
    private var handle: View? = null
    private var host = false
    private var gen = 0

    private var card: YtCard? = null
    private var frame: GradientDrawable? = null
    private var video: FrameLayout? = null
    private var shield: View? = null
    private var web: WebView? = null
    private var title: TextView? = null
    private var playIcon: SvgIcon? = null
    private var seek: SeekBar? = null
    private var timeText: TextView? = null
    private var volRow: View? = null
    private var seekRow: View? = null
    private var barRow: View? = null
    private var minBtn: View? = null
    private var webCtx: android.content.MutableContextWrapper? = null
    /** Where the video is (seconds), from the player's last report: the ±10 s buttons start from here. */
    private var lastT = 0.0
    /** The card is parked, out of sight, on a screen that isn't the room's channel or the room itself. */
    private var ghosted = false
    private var chrome: List<View> = emptyList()
    private var tab: FrameLayout? = null
    private var minimized = false
    private var pending: JSONObject? = null
    private var errShown = ""

    private var scrim: View? = null
    private var sheet: FrameLayout? = null
    private var results: WebView? = null
    private var field: EditText? = null
    private var empty: View? = null
    private var loading: View? = null
    private var nowRow: View? = null
    private var slot: View? = null
    private var nowTitle: TextView? = null
    private var expanded = false
    private var dockY = 0f
    private var lastResults = ""

    private var lastSent = JSONObject()
    private var curId = ""
    private var curTitle = ""
    val titleNow: String get() = curTitle
    private var state = -1
    private var userSeeking = false
    private var volume = 100
    private var savedMusic = -1
    private var setMusic = -1
    private var lastPick = ""
    private var lastPickAt = 0L

    val open: Boolean get() = card != null || expanded
    val hasCard: Boolean get() = card != null

    fun post(r: () -> Unit) {
        main.post { r() }
    }

    fun decor(a: Activity): FrameLayout? = a.window?.decorView as? FrameLayout

    /* ---------- entry points ---------- */

    fun toggle(a: V3Activity, parent: FrameLayout) {
        act = a
        if (expanded) {
            collapse()
            return
        }
        if (place !== parent || stage !== YtHost.stageNow()) attach(a, parent, YtHost.stageNow())
        place = parent
        stage = YtHost.stageNow()
        host = true
        if (minimized) minimize(false)
        expand()
    }

    fun back(): Boolean {
        if (!expanded) return false
        val r = results
        if (r != null && r.canGoBack()) r.goBack() else collapse()
        return true
    }

    fun onState(a: V3Activity, parent: FrameLayout?, m: JSONObject?) {
        // v35: the video's message can arrive before the phone knows it is the room's host (or after the host role
        // moved): a card built for the other role is rebuilt, so the owner always gets the controls bar.
        val can = RoomEngine.ytControls
        if (expanded && host && !can) collapse()
        if (card != null && host && !can && !expanded && (m == null || !m.optBoolean("on"))) destroy()
        if (card != null && !expanded && parent != null && m != null && m.optBoolean("on") && host != can) {
            val keepAct = a
            destroy()
            act = keepAct
            place = parent
        }
        if (can) {
            if (m != null && m.optBoolean("on") && card == null && !expanded && parent != null && idRe.matches(m.optString("v"))) {
                act = a
                place = parent
                stage = YtHost.stageNow()
                curId = m.optString("v")
                curTitle = m.optString("title")
                val playing = m.optBoolean("playing")
                val at = livePos(m)
                lastSent = JSONObject().put("v", curId).put("at", at).put("ts", System.currentTimeMillis()).put("paused", !playing)
                buildCard(a, parent, true)
                load(JSONObject(m.toString()).put("at", at).put("now", System.currentTimeMillis()).put("rx", android.os.SystemClock.elapsedRealtime()))
            }
            return
        }
        if (m == null || !m.optBoolean("on") || !idRe.matches(m.optString("v"))) {
            if (card != null && !host) destroy()
            return
        }
        if (card == null) {
            if (parent == null) return
            act = a
            place = parent
            stage = YtHost.stageNow()
            curId = m.optString("v")
            curTitle = m.optString("title")
            buildCard(a, parent, false)
            load(m)
            return
        }
        if (host) return
        apply(m)
    }

    fun stop() {
        if (host && curId.isNotEmpty()) RoomEngine.ytSend("stop", "", 0.0, "")
        destroy()
    }

    /* ---------- player card ---------- */

    private fun cardWidth(a: Activity): Int = min(a.resources.displayMetrics.widthPixels - a.dp(28), a.dp(400))

    private fun inset(p: View): Int = if (Build.VERSION.SDK_INT >= 23) p.rootWindowInsets?.stableInsetBottom ?: 0 else 0

    private fun cardLp(a: Activity, p: FrameLayout) = FrameLayout.LayoutParams(cardWidth(a), WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
        bottomMargin = inset(p) + a.dp(136)
    }

    private fun tabLp(a: Activity) = FrameLayout.LayoutParams(a.dp(64), a.dp(44), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = -a.dp(10) }

    private fun btn(a: V3Activity, d: String, desc: String, click: () -> Unit): FrameLayout = FrameLayout(a).apply {
        background = ripple(Color.WHITE, null, oval(Color.WHITE))
        isClickable = true
        contentDescription = desc
        addView(SvgIcon(a, d, Color.WHITE), flp(a.dp(20), a.dp(20), Gravity.CENTER))
        setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(a.dp(34), a.dp(34))
    }

    private fun buildCard(a: V3Activity, p: FrameLayout, asHost: Boolean) {
        host = asHost
        state = -1
        errShown = ""
        val cw = cardWidth(a)
        val pad = a.dp(PAD)
        val vw = cw - pad * 2
        val vh = vw * 9 / 16
        val c = YtCard(a)
        val fr = GradientDrawable().apply {
            cornerRadius = a.dpf(22f)
            setColor(0xF2161616.toInt())
            setStroke(a.dp(1), 0x2EFFFFFF)
        }
        frame = fr
        c.background = fr
        c.elevation = a.dpf(14f)
        val col = a.column().apply { setPadding(pad, 0, pad, a.dp(2)) }
        val hb = FrameLayout(a)
        hb.addView(View(a).apply { background = rounded(0x66FFFFFF, a.dpf(2f)) }, flp(a.dp(34), a.dp(4), Gravity.CENTER))
        col.addView(hb, lp(MATCH, a.dp(14)))
        handle = hb
        val vb = FrameLayout(a).apply {
            background = rounded(Color.BLACK, a.dpf(15f))
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        val wctx = android.content.MutableContextWrapper(a)
        webCtx = wctx
        val wv = YtWeb(wctx)
        playerSettings(wv)
        web = wv
        vb.addView(wv, flp(MATCH, MATCH))
        val sh = View(a).apply { isClickable = true }
        shield = sh
        vb.addView(sh, flp(MATCH, MATCH))
        video = vb
        col.addView(vb, lp(vw, vh))
        val parts = ArrayList<View>()
        parts.add(hb)
        if (asHost) {
            val sr = a.row().apply { setPadding(a.dp(4), a.dp(4), a.dp(4), 0) }
            val tt = a.text("0:00", Ty.labelSmall, 0xB3FFFFFF.toInt(), 1)
            timeText = tt
            val sb = SeekBar(a).apply {
                max = 1
                progressTintList = ColorStateList.valueOf(0xFFFF0033.toInt())
                thumbTintList = ColorStateList.valueOf(Color.WHITE)
                progressBackgroundTintList = ColorStateList.valueOf(0x40FFFFFF)
                setPadding(a.dp(10), 0, a.dp(10), 0)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(b: SeekBar?, p: Int, user: Boolean) {
                        if (user) timeText?.text = clock(p.toDouble())
                    }
                    override fun onStartTrackingTouch(b: SeekBar?) { userSeeking = true }
                    override fun onStopTrackingTouch(b: SeekBar?) {
                        userSeeking = false
                        seekTo((b?.progress ?: 0).toDouble())
                    }
                })
            }
            seek = sb
            seekRow = sr
            sr.addView(tt, lp(WRAP, WRAP))
            sr.addView(sb, lp(0, a.dp(26), 1f))
            col.addView(sr, lp(MATCH, WRAP))
            parts.add(sr)
        }
        val bar = a.row().apply { setPadding(a.dp(4), a.dp(2), a.dp(4), a.dp(2)) }
        bar.addView(YtIcon(a), lp(a.dp(22), a.dp(22)))
        val t = a.text(curTitle.ifEmpty { Tx6.ytTitle }, Ty.titleSmall, Color.WHITE, 1)
        title = t
        bar.addView(t, lp(0, WRAP, 1f).apply { marginStart = a.dp(8); marginEnd = a.dp(4) })
        if (asHost) {
            // v35: play the same video again from the start (a long press keeps repeating it).
            val rb = btn(a, Icons35.REPLAY, Tx35.ytReplay) { replay() }
            rb.setOnLongClickListener {
                loopOn = !loopOn
                web?.evaluateJavascript("pkLoop($loopOn)", null)
                (rb.getChildAt(0) as? SvgIcon)?.color = if (loopOn) 0xFFFF3355.toInt() else Color.WHITE
                act?.note(if (loopOn) Tx35.ytLoopOn else Tx35.ytLoopOff)
                true
            }
            replayBtn = rb
            bar.addView(rb)
            bar.addView(skipBtn(a, false))
            val pb = btn(a, Icons20.PAUSE, Tx6.ytTitle) { togglePlay() }
            playIcon = pb.getChildAt(0) as? SvgIcon
            bar.addView(pb)
            bar.addView(skipBtn(a, true))
        }
        bar.addView(btn(a, Icons20.VOLUME, Tx6.ytTitle) { toggleVolume() })
        val mb = btn(a, Icons20.CLOSE, Tx48.ytHide) { minimize(true) }
        minBtn = mb
        bar.addView(mb)
        if (asHost) bar.addView(btn(a, Icons20.STOP, Tx6.ytStop) { stop() })
        col.addView(bar, lp(MATCH, a.dp(42)))
        barRow = bar
        parts.add(bar)
        val vr = a.row().apply {
            setPadding(a.dp(10), 0, a.dp(10), a.dp(4))
            visibility = View.GONE
        }
        vr.addView(SvgIcon(a, Icons20.VOLUME, 0xB3FFFFFF.toInt()), lp(a.dp(18), a.dp(18)))
        vr.addView(SeekBar(a).apply {
            max = 100
            progress = volume
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(0x40FFFFFF)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar?, p: Int, user: Boolean) { if (user) setVolume(p) }
                override fun onStartTrackingTouch(b: SeekBar?) {}
                override fun onStopTrackingTouch(b: SeekBar?) {}
            })
        }, lp(0, a.dp(32), 1f).apply { marginStart = a.dp(6) })
        volRow = vr
        col.addView(vr, lp(MATCH, WRAP))
        parts.add(vr)
        chrome = parts
        c.addView(col, flp(MATCH, WRAP))
        c.hit = vb
        c.onDrag = { dy ->
            c.translationY = dy * 0.55f
            c.alpha = 1f - min(0.35f, dy / a.dpf(600f))
        }
        c.onRelease = { dy, vy ->
            if (dy > a.dpf(56f) || vy > 1400f) {
                if (host) {
                    c.animate().translationY(0f).alpha(1f).setDuration(200).start()
                    expand()
                } else minimize(true)
            } else {
                c.animate().translationY(0f).alpha(1f).setDuration(220).setInterpolator(OvershootInterpolator(1.2f)).start()
            }
        }
        c.onTapDocked = { collapse() }
        card = c
        val tb = FrameLayout(a).apply {
            background = rounded(0xEE161616.toInt(), a.dpf(18f))
            elevation = a.dpf(10f)
            isClickable = true
            visibility = View.GONE
            setOnClickListener { minimize(false) }
        }
        val inner = a.row().apply { setPadding(a.dp(8), 0, a.dp(8), 0) }
        inner.addView(SvgIcon(a, if (a.rtl3) Icons20.CHEVRON_RIGHT else Icons20.CHEVRON_LEFT, Color.WHITE), lp(a.dp(18), a.dp(18)))
        inner.addView(YtIcon(a), lp(a.dp(24), a.dp(24)).apply { marginStart = a.dp(2) })
        tb.addView(inner, flp(WRAP, MATCH))
        tab = tb
        mount(a, p)
        p.addView(tb, tabLp(a))
        minimized = false
        audible(a)
        if (ghosted) {
            c.alpha = 0f
            return
        }
        c.pivotX = cw / 2f
        c.pivotY = a.dpf(120f)
        c.alpha = 0f
        c.scaleX = 0.9f
        c.scaleY = 0.9f
        c.translationY = a.dpf(36f)
        c.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(300).setInterpolator(OvershootInterpolator(1.2f)).start()
    }

    /** ±10 seconds (host): the circular arrow with "10" in the middle. */
    private fun skipBtn(a: V3Activity, fwd: Boolean): FrameLayout {
        val b = btn(a, if (fwd) Icons20.FWD else Icons20.BACK, if (fwd) Tx6.ytFwd10 else Tx6.ytBack10) { skip(if (fwd) 10.0 else -10.0) }
        b.addView(TextView(a).apply {
            text = "10"
            setTextColor(Color.WHITE)
            textSize = 6.5f
            typeface = Ty.face(700)
            includeFontPadding = false
            gravity = Gravity.CENTER
        }, flp(a.dp(20), a.dp(20), Gravity.CENTER).apply { topMargin = a.dp(2) })
        return b
    }

    private fun skip(d: Double) {
        if (curId.isEmpty()) return
        val dur = seek?.max?.toDouble() ?: 0.0
        var t = (lastT + d).coerceAtLeast(0.0)
        if (dur > 1) t = t.coerceAtMost(dur - 1)
        lastT = t
        seek?.progress = t.toInt()
        timeText?.text = clock(t)
        seekTo(t)
    }

    /** Puts the card where it belongs (the room's stage, or floating on the channel screen) at the right size. */
    private fun mount(a: V3Activity, p: FrameLayout) {
        val c = card ?: return
        (c.parent as? ViewGroup)?.removeView(c)
        val pad = a.dp(PAD)
        val st = stage
        val sw = a.resources.displayMetrics.widthPixels
        var vw: Int
        var vh: Int
        ghosted = st == null && YtHost.ghostNow()
        c.ghost = ghosted
        webCtx?.baseContext = a
        if (ghosted) {
            // Another screen: the video keeps playing (and its sound), out of sight behind everything.
            vw = cardWidth(a) - pad * 2
            vh = vw * 9 / 16
            handle?.visibility = View.GONE
            chrome.forEach { it.visibility = View.GONE }
            c.background = null
            c.elevation = 0f
            c.animate().cancel()
            c.alpha = 0f
            c.translationX = 0f
            c.translationY = 0f
            p.addView(c, 0, FrameLayout.LayoutParams(vw + pad * 2, WRAP, Gravity.TOP or Gravity.START))
            video?.layoutParams = LinearLayout.LayoutParams(vw, vh)
            tab?.visibility = View.GONE
            return
        }
        if (st != null) {
            vw = sw - a.dp(32) - pad * 2
            vh = vw * 9 / 16
            // Smaller for the owner (their buttons sit under it), so the end / mic bar always stays on screen.
            val cap = (a.resources.displayMetrics.heightPixels * (if (host) 0.19f else 0.24f)).toInt()
            if (vh > cap) { vh = cap; vw = vh * 16 / 9 }
            handle?.visibility = View.GONE
            // In the room: the video without a frame. The room's owner also gets the progress line and
            // the buttons (back / forward 10 s, play, sound, stop); everyone else sees only the video.
            chrome.forEach { it.visibility = View.GONE }
            if (host) {
                seekRow?.visibility = View.VISIBLE
                barRow?.visibility = View.VISIBLE
                minBtn?.visibility = View.GONE
                barRow?.layoutParams?.height = a.dp(36)
            }
            c.background = null
            c.elevation = 0f
            video?.background = rounded(Color.BLACK, a.dpf(12f))
            st.addView(c, FrameLayout.LayoutParams(vw + pad * 2, WRAP, Gravity.CENTER_HORIZONTAL))
            st.visibility = if (minimized) View.GONE else View.VISIBLE
        } else {
            vw = cardWidth(a) - pad * 2
            vh = vw * 9 / 16
            chrome.forEach { it.visibility = View.VISIBLE }
            volRow?.visibility = View.GONE
            minBtn?.visibility = View.VISIBLE
            barRow?.layoutParams?.height = a.dp(42)
            c.background = frame
            c.elevation = a.dpf(14f)
            video?.background = rounded(Color.BLACK, a.dpf(15f))
            handle?.visibility = View.VISIBLE
            p.addView(c, cardLp(a, p))
        }
        video?.layoutParams = LinearLayout.LayoutParams(vw, vh)
        tab?.bringToFront()
    }

    /** Where the video is right now: the server's position plus the time since this phone got it (monotonic clock). */
    private fun livePos(m: JSONObject): Double {
        val at = m.optDouble("at", 0.0)
        if (!m.optBoolean("playing")) return at
        val rx = m.optLong("rx", 0L)
        val since = if (rx > 0) android.os.SystemClock.elapsedRealtime() - rx else (System.currentTimeMillis() - m.optLong("now", System.currentTimeMillis())).coerceIn(0, 5000)
        return at + since.coerceAtLeast(0) / 1000.0
    }

    private fun playerSettings(w: WebView) {
        val st = w.settings
        st.javaScriptEnabled = true
        st.domStorageEnabled = true
        st.mediaPlaybackRequiresUserGesture = false
        st.setSupportMultipleWindows(false)
        st.javaScriptCanOpenWindowsAutomatically = false
        st.allowFileAccess = false
        st.allowContentAccess = false
        st.cacheMode = WebSettings.LOAD_DEFAULT
        try { CookieManager.getInstance().setAcceptThirdPartyCookies(w, false) } catch (e: Throwable) {}
        w.setBackgroundColor(Color.BLACK)
        w.isVerticalScrollBarEnabled = false
        w.isHorizontalScrollBarEnabled = false
        w.webChromeClient = WebChromeClient()
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean =
                req.isForMainFrame || YtRules.blocked(req.url)

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail?): Boolean = engineGone(view, detail)

            override fun onPageFinished(view: WebView, url: String?) {
                if (view !== web) return
                val m = pending ?: return
                pending = null
                apply(m)
            }
        }
    }

    private fun playerHtml(asHost: Boolean): String = PLAYER.replace("HOSTFLAG", if (asHost) "true" else "false")

    private const val PLAYER = "<!doctype html><html><head><meta name=viewport content='width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no'>" +
        "<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p,iframe{position:absolute;left:0;top:0;width:100%;height:100%;border:0}" +
        "#t{position:absolute;left:0;top:0;right:0;bottom:0;display:none;align-items:center;justify-content:center;background:rgba(0,0,0,.45);z-index:2}" +
        "#t b{width:58px;height:58px;border-radius:50%;background:rgba(255,255,255,.94);display:flex;align-items:center;justify-content:center;font:26px sans-serif}" +
        "#c{position:absolute;left:0;top:0;right:0;bottom:0;background:#000;z-index:3;transition:opacity .35s;pointer-events:none}</style></head>" +
        "<body><div id=p></div><div id=t><b>&#128266;</b></div><div id=c></div><script>" +
        "var pl=null,ok=false,q=null,vol=100,want=false,host=HOSTFLAG,loop=false,T=document.getElementById('t'),C=document.getElementById('c'),B=null,shown=false;" +
        "function cover(on){if(on){shown=false;C.style.transition='none';C.style.opacity='1';return}if(shown){return}shown=true;setTimeout(function(){C.style.transition='opacity .35s';C.style.opacity='0'},650)}" +
        "function pkLoop(v){loop=!!v}" +
        "function exp(){if(!B){return -1}return B.p?B.at+(Date.now()-B.t0)/1000:B.at}" +
        "function fix(){if(host||!ok||!B||!B.p){return}try{if(pl.getPlayerState()!==1){return}var e=exp();if(Math.abs(pl.getCurrentTime()-e)>1.2){pl.seekTo(e,true)}}catch(x){}}" +
        "function onYouTubeIframeAPIReady(){pl=new YT.Player('p',{host:'https://www.youtube-nocookie.com',width:'100%',height:'100%',playerVars:{playsinline:1,mute:1,controls:0,disablekb:1,rel:0,fs:0,iv_load_policy:3,cc_load_policy:0,origin:location.origin}," +
        "events:{onReady:function(){ok=true;try{PK.ready()}catch(x){}if(q){pkGo(q);q=null}},onStateChange:function(e){if(e.data===1){snd();fix();cover(false)}if(e.data===0&&host&&loop){pl.seekTo(0,true);pl.playVideo()}if(e.data===2&&want){setTimeout(pkKeep,400)}rep()},onError:function(e){PK.err(String(e.data))}}})}" +
        "function snd(){try{pl.unMute();pl.setVolume(vol)}catch(x){}setTimeout(chk,800)}" +
        "function chk(){try{var s=pl.getPlayerState();if(want&&(pl.isMuted()||s===-1||s===5)){T.style.display='flex';PK.tap('1')}else if(T.style.display!=='none'){T.style.display='none';PK.tap('0')}}catch(x){}}" +
        "T.onclick=function(){T.style.display='none';PK.tap('0');try{pl.unMute();pl.setVolume(vol);if(want)pl.playVideo()}catch(x){}};" +
        "function pkGo(o){want=!!o.playing;if(!o.t0){o.t0=Date.now()}B={at:o.at,t0:o.t0,p:!!o.playing};if(!ok){q=o;return}var at=exp();var cur='';try{cur=pl.getVideoData().video_id}catch(x){}" +
        "if(cur!==o.v){cover(true);if(o.playing){pl.loadVideoById(o.v,at)}else{pl.cueVideoById(o.v,at)}setTimeout(chk,3000);return}" +
        "if(Math.abs(pl.getCurrentTime()-at)>1.2){pl.seekTo(at,true)}if(o.playing){pl.playVideo()}else{pl.pauseVideo()}setTimeout(chk,3000)}" +
        "function pkVol(v){vol=v;if(ok){pl.setVolume(v);if(v>0){pl.unMute()}}}" +
        "function pkPlay(p){want=!!p;if(!ok){return}if(p){pl.playVideo()}else{pl.pauseVideo()}setTimeout(rep,300)}" +
        "function pkKeep(){if(!ok||!want){return}try{if(pl.getPlayerState()===2){pl.playVideo()}}catch(x){}}" +
        "function pkSeek(t){if(ok){pl.seekTo(t,true);setTimeout(rep,300)}}" +
        "function pkReplay(){if(ok){pl.seekTo(0,true);pl.playVideo();want=true;setTimeout(rep,300)}}" +
        "function rep(){if(!ok||!host){return}try{var d=pl.getVideoData()||{};PK.st(JSON.stringify({v:d.video_id||'',n:d.title||'',t:pl.getCurrentTime()||0,d:pl.getDuration()||0,s:pl.getPlayerState()}))}catch(x){}}" +
        "setInterval(rep,1000);setInterval(fix,3000);</script><script src='https://www.youtube.com/iframe_api'></script></body></html>"

    private fun load(m: JSONObject) {
        val w = web ?: return
        gen++
        w.addJavascriptInterface(YtPlayerBridge(gen), "PK")
        pending = m
        readyGen = 0
        w.loadDataWithBaseURL("https://passkalcom.web.app/", playerHtml(host), "text/html", "utf-8", null)
        // Old phones (Android 7–9 with a never-updated "Android System WebView"): YouTube's player never
        // starts there. After 20 s without it: say so once, with the fix, and tell the dashboard.
        val g = gen
        main.postDelayed({ if (gen == g && readyGen != g && web != null) playerNeverReady() }, 20_000)
    }

    private var readyGen = 0
    private var oldShown = false

    fun playerReady(g: Int) {
        if (g == gen) readyGen = g
    }

    private fun playerNeverReady() {
        val a = act ?: return
        val pkg = webViewVersion()
        Watch.warn("youtube_never_ready", "The YouTube player did not start in 20 s. WebView: $pkg, Android ${android.os.Build.VERSION.SDK_INT}")
        if (oldShown) return
        oldShown = true
        MgDialog.show(a, a.s, Tx6.ytOldTitle, String.format(java.util.Locale.US, Tx6.ytOldBody, pkg), Tx6.ytOldFix, Txt.close) {
            val id = "com.google.android.webview"
            try {
                a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=$id")))
            } catch (e: Throwable) {
                LinkGuard.open(a, a.s, "https://play.google.com/store/apps/details?id=$id")
            }
        }
    }

    /** Which web engine (and version) this phone has. */
    private fun webViewVersion(): String = try {
        if (android.os.Build.VERSION.SDK_INT >= 26) WebView.getCurrentWebViewPackage()?.let { "${it.packageName} ${it.versionName}" } ?: "?"
        else "?"
    } catch (e: Throwable) {
        "?"
    }

    private fun apply(m: JSONObject) {
        val w = web ?: return
        if (pending != null) {
            pending = m
            return
        }
        val playing = m.optBoolean("playing")
        val at = livePos(m)
        val o = JSONObject().put("v", m.optString("v")).put("at", at).put("playing", playing)
        if (!host) {
            curId = m.optString("v")
            curTitle = m.optString("title")
            title?.text = curTitle.ifEmpty { Tx6.ytTitle }
        }
        w.evaluateJavascript("pkGo($o)", null)
    }

    fun needTap(g: Int, need: Boolean) {
        if (g != gen) return
        shield?.visibility = if (need) View.GONE else View.VISIBLE
    }

    fun playerError(g: Int, code: String) {
        if (g != gen) return
        val a = act ?: return
        val msg = if (code == "100" || code == "101" || code == "150") Tx6.ytCantEmbed else Tx6.ytBlocked
        if (host) {
            a.errorNote(msg)
            if (curId.isNotEmpty()) RoomEngine.ytSend("stop", "", 0.0, "")
            curId = ""
            curTitle = ""
            lastSent = JSONObject()
            dropCard()
            expand()
        } else if (errShown != curId) {
            errShown = curId
            a.errorNote(msg)
        }
    }

    fun playerState(g: Int, json: String) {
        if (g != gen || !host) return
        val o = try { JSONObject(json) } catch (e: Throwable) { return }
        val v = o.optString("v")
        val t = o.optDouble("t", 0.0)
        val d = o.optDouble("d", 0.0)
        val s = o.optInt("s", -1)
        val n = o.optString("n").take(80)
        if (v.isEmpty() || v != curId) return
        state = s
        lastT = t
        playIcon?.set(if (s == 1 || s == 3) Icons20.PAUSE else Icons20.PLAY)
        seek?.let { sb ->
            sb.isEnabled = d > 0
            if (d > 0 && sb.max != d.toInt()) sb.max = d.toInt()
            if (!userSeeking) sb.progress = t.toInt()
        }
        if (!userSeeking) timeText?.text = clock(t)
        if (n.isNotEmpty() && n != curTitle) {
            curTitle = n
            title?.text = n
            nowTitle?.text = n
            if (s == 1 || s == 2) send(if (s == 2) "pause" else "seek", v, t)
        }
        tick(v, t, s)
    }

    private fun tick(v: String, t: Double, s: Int) {
        if (lastSent.optString("v") != v) return
        val wasPaused = lastSent.optBoolean("paused")
        val expect = if (wasPaused) lastSent.optDouble("at") else lastSent.optDouble("at") + (System.currentTimeMillis() - lastSent.optLong("ts")) / 1000.0
        when (s) {
            2, 0 -> if (!wasPaused || abs(t - expect) > 3.0) send("pause", v, t)
            1 -> if (wasPaused) send("resume", v, t) else if (abs(t - expect) > 3.0) send("seek", v, t)
        }
    }

    private fun send(op: String, id: String, at: Double) {
        lastSent = JSONObject().put("v", id).put("at", at).put("ts", System.currentTimeMillis()).put("paused", op == "pause")
        RoomEngine.ytSend(op, id, at, curTitle)
    }

    private var loopOn = false
    private var replayBtn: FrameLayout? = null

    /** v35: the same video again from the start, for everyone in the room. */
    private fun replay() {
        val w = web ?: return
        if (curId.isEmpty()) return
        w.evaluateJavascript("pkReplay()", null)
        playIcon?.set(Icons20.PAUSE)
        lastT = 0.0
        seek?.progress = 0
        timeText?.text = clock(0.0)
        send("resume", curId, 0.0)
    }

    private fun togglePlay() {
        val w = web ?: return
        val play = !(state == 1 || state == 3)
        w.evaluateJavascript("pkPlay($play)", null)
        playIcon?.set(if (play) Icons20.PAUSE else Icons20.PLAY)
    }

    private fun seekTo(t: Double) {
        val w = web ?: return
        w.evaluateJavascript("pkSeek($t)", null)
        if (curId.isNotEmpty()) send(if (state == 2 || state == 0) "pause" else "seek", curId, t)
    }

    private fun clock(t: Double): String {
        val x = t.toLong().coerceAtLeast(0)
        val h = x / 3600
        val m = (x % 3600) / 60
        val s = x % 60
        return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s) else String.format(java.util.Locale.US, "%d:%02d", m, s)
    }

    private fun toggleVolume() {
        val v = volRow ?: return
        val show = v.visibility != View.VISIBLE
        v.visibility = if (show) View.VISIBLE else View.GONE
        // In the room the sound line takes the progress line's place (no extra height).
        if (stage != null && host) seekRow?.visibility = if (show) View.GONE else View.VISIBLE
    }

    private fun setVolume(p: Int) {
        volume = p
        web?.evaluateJavascript("pkVol($p)", null)
    }

    /** In a voice room Android caps media sound near the call volume; a media volume at zero means silence. */
    private fun audible(ctx: Context) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val want = (max * 0.5f).toInt().coerceAtLeast(1)
            if (cur < want) {
                if (savedMusic < 0) savedMusic = cur
                am.setStreamVolume(AudioManager.STREAM_MUSIC, want, 0)
                setMusic = want
            }
        } catch (e: Throwable) {}
    }

    private fun restoreAudio() {
        val ctx = act ?: return
        if (savedMusic < 0) return
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        try { if (am?.getStreamVolume(AudioManager.STREAM_MUSIC) == setMusic) am.setStreamVolume(AudioManager.STREAM_MUSIC, savedMusic, 0) } catch (e: Throwable) {}
        savedMusic = -1
        setMusic = -1
    }

    /** Called after every screen change: if the video should be playing, it plays on (twice, the second a moment later). */
    fun nudge() {
        main.post { keepPlaying() }
        main.postDelayed({ keepPlaying() }, 700)
    }

    /** After moving between screens: if the video should be playing, it plays on. */
    private fun keepPlaying() {
        web?.evaluateJavascript("pkKeep()", null)
    }

    private fun minimize(on: Boolean) {
        if (ghosted) return
        val c = card ?: return
        val t = tab ?: return
        val a = act ?: return
        if (on == minimized) return
        minimized = on
        val dir = if (a.rtl3) -1f else 1f
        val sw = a.resources.displayMetrics.widthPixels.toFloat() * dir
        val st = stage
        if (st != null) {
            if (on) {
                c.animate().alpha(0f).setStartDelay(0).setDuration(180).withEndAction { if (minimized) st.visibility = View.GONE }.start()
                t.visibility = View.VISIBLE
                t.translationX = a.dpf(60f) * dir
                t.animate().translationX(0f).setStartDelay(120).setDuration(240).setInterpolator(OvershootInterpolator(1.6f)).start()
            } else {
                st.visibility = View.VISIBLE
                c.translationX = 0f
                c.translationY = 0f
                c.animate().alpha(1f).setStartDelay(0).setDuration(220).start()
                t.animate().translationX(a.dpf(60f) * dir).setStartDelay(0).setDuration(160).withEndAction { t.visibility = View.GONE }.start()
            }
            return
        }
        if (on) {
            c.animate().translationX(sw).translationY(0f).alpha(0f).setStartDelay(0).setDuration(260).setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f)).start()
            t.visibility = View.VISIBLE
            t.translationX = a.dpf(60f) * dir
            t.animate().translationX(0f).setStartDelay(160).setDuration(240).setInterpolator(OvershootInterpolator(1.6f)).start()
        } else {
            c.translationY = 0f
            c.animate().translationX(0f).alpha(1f).setStartDelay(0).setDuration(280).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            t.animate().translationX(a.dpf(60f) * dir).setStartDelay(0).setDuration(160).withEndAction { t.visibility = View.GONE }.start()
        }
    }

    /* ---------- search sheet (host) ---------- */

    private fun resultsSettings(w: WebView) {
        val st = w.settings
        st.javaScriptEnabled = true
        st.domStorageEnabled = true
        st.mediaPlaybackRequiresUserGesture = true
        st.setSupportMultipleWindows(false)
        st.javaScriptCanOpenWindowsAutomatically = false
        st.allowFileAccess = false
        st.allowContentAccess = false
        st.textZoom = 100
        try { CookieManager.getInstance().setAcceptThirdPartyCookies(w, false) } catch (e: Throwable) {}
        w.addJavascriptInterface(YtPickBridge(), "PKY")
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) {
                loading?.visibility = if (p in 1..99) View.VISIBLE else View.INVISIBLE
                if (p >= 30) dress(view)
            }
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                if (!req.isForMainFrame) return YtRules.blocked(u)
                val id = YtRules.idOf(u.toString())
                if (id.isNotEmpty()) {
                    pick(id, "")
                    return true
                }
                if (YtRules.blocked(u)) {
                    if (u.scheme == "https") act?.note(Tx6.ytNoSignIn)
                    return true
                }
                return false
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail?): Boolean = engineGone(view, detail)

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (watched(view, url)) return
                if (YtRules.idOf(url).isEmpty() && !url.isNullOrEmpty()) lastResults = url
                dress(view)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (watched(view, url)) return
                if (YtRules.blocked(Uri.parse(url ?: ""))) {
                    view.stopLoading()
                    if (lastResults.isNotEmpty()) view.loadUrl(lastResults)
                    return
                }
                dress(view)
            }
        }
    }

    private fun watched(view: WebView, url: String?): Boolean {
        val id = YtRules.idOf(url)
        if (id.isEmpty()) return false
        view.evaluateJavascript("(function(){var v=document.querySelectorAll('video');for(var i=0;i<v.length;i++){v[i].muted=true;v[i].pause()}})()", null)
        if (view.canGoBack()) view.goBack() else if (lastResults.isNotEmpty()) view.loadUrl(lastResults)
        pick(id, "")
        return true
    }

    private const val DRESS = "(function(){if(!document.getElementById('pk-css')){var s=document.createElement('style');s.id='pk-css';(document.head||document.documentElement).appendChild(s);" +
        "s.textContent='ytm-pivot-bar-renderer,ytm-promoted-sparkles-web-renderer,ytm-promoted-video-renderer,ytm-companion-ad-renderer,ytm-ad-slot-renderer,ad-slot-renderer,ytm-statement-banner-renderer,ytm-sign-in-renderer,.mobile-topbar-header-sign-in-button,a[href*=\"ServiceLogin\"],a[href*=\"signin\"],ytm-topbar-menu-button-renderer,ytm-notification-topbar-button-renderer,ytm-mealbar-promo-renderer,ytm-consent-bump-v2-renderer,ytm-inline-survey-renderer,ytm-feed-nudge-renderer,ytm-app-promo-renderer{display:none!important}'}" +
        "if(!window.__pk){window.__pk=1;document.addEventListener('click',function(e){var a=e.target&&e.target.closest?e.target.closest('a[href]'):null;if(!a){return}" +
        "var h=a.getAttribute('href')||'';var m=h.match(/(?:[?&]v=|\\/shorts\\/)([A-Za-z0-9_-]{11})/);if(!m){return}e.preventDefault();e.stopPropagation();e.stopImmediatePropagation();" +
        "var c=a.closest('ytm-video-with-context-renderer,ytm-compact-video-renderer,ytm-video-card-renderer,ytm-shorts-lockup-view-model,ytm-reel-item-renderer,ytm-rich-item-renderer')||a;" +
        "var t=c.querySelector('h3,h4,.media-item-headline,[class*=\"headline\"]');var n=((t&&t.textContent)||a.getAttribute('aria-label')||'').replace(/\\s+/g,' ').trim();PKY.pick(m[1],n.slice(0,120))},true)}})()"

    private fun dress(w: WebView) {
        w.evaluateJavascript(DRESS, null)
    }

    private fun buildSheet(a: V3Activity, p: FrameLayout) {
        val s = a.s
        val ph = if (p.height > 0) p.height else a.resources.displayMetrics.heightPixels
        val pw = if (p.width > 0) p.width else a.resources.displayMetrics.widthPixels
        val r = a.dpf(26f)
        val sh = FrameLayout(a).apply {
            background = rounded(s.surfaceContainerLow, r, r, 0f, 0f)
            elevation = a.dpf(20f)
            isClickable = true
            visibility = View.GONE
        }
        val col = a.column().apply { setPadding(0, 0, 0, inset(p)) }
        val hb = FrameLayout(a)
        hb.addView(View(a).apply { background = rounded(alpha(s.onSurfaceVariant, 0.4f), a.dpf(2f)) }, flp(a.dp(32), a.dp(4), Gravity.CENTER))
        col.addView(hb, lp(MATCH, a.dp(26)))
        dragSheet(hb)
        val nr = a.row().apply {
            setPadding(a.dp(16), a.dp(2), a.dp(12), a.dp(14))
            visibility = View.GONE
        }
        val sw = min((pw * 0.40f).toInt(), a.dp(176))
        val sl = View(a)
        slot = sl
        nr.addView(sl, lp(sw, sw * 9 / 16))
        val info = a.column()
        info.addView(a.text(Tx6.ytNow, Ty.labelMedium, 0xFFFF0033.toInt(), 1))
        val nt = a.text(curTitle, Ty.titleSmall, s.onSurface, 2)
        nowTitle = nt
        info.addView(nt, lp(MATCH, WRAP).apply { topMargin = a.dp(2) })
        nr.addView(info, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        val stopB = FrameLayout(a).apply {
            background = ripple(s.error, oval(alpha(s.error, 0.12f)), oval(Color.WHITE))
            isClickable = true
            contentDescription = Tx6.ytStop
            addView(SvgIcon(a, Icons20.STOP, s.error), flp(a.dp(18), a.dp(18), Gravity.CENTER))
            setOnClickListener { stop() }
        }
        nr.addView(stopB, lp(a.dp(40), a.dp(40)).apply { marginStart = a.dp(8) })
        nowRow = nr
        col.addView(nr, lp(MATCH, WRAP))
        val sr = a.row().apply { setPadding(a.dp(14), 0, a.dp(8), a.dp(10)) }
        val box = a.row().apply {
            background = rounded(s.surfaceContainerHighest, a.dpf(24f))
            setPadding(a.dp(14), 0, a.dp(4), 0)
        }
        box.addView(SvgIcon(a, Icons20.SEARCH, s.onSurfaceVariant), lp(a.dp(20), a.dp(20)))
        val et = EditText(a).apply {
            background = null
            hint = Tx6.ytSearchHint
            setTextColor(s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            textSize = 16f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(a.dp(10), 0, a.dp(4), 0)
            setOnEditorActionListener { v, id, ev ->
                if (id == EditorInfo.IME_ACTION_SEARCH || (ev?.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) {
                    search(v.text.toString())
                    true
                } else false
            }
        }
        field = et
        box.addView(et, lp(0, MATCH, 1f))
        val clear = FrameLayout(a).apply {
            background = ripple(s.onSurface, null, oval(Color.WHITE))
            isClickable = true
            visibility = View.GONE
            addView(SvgIcon(a, Icons20.CLOSE, s.onSurfaceVariant), flp(a.dp(18), a.dp(18), Gravity.CENTER))
            setOnClickListener {
                et.setText("")
                keyboard(et, true)
            }
        }
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(x: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(x: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) { clear.visibility = if (e.isNullOrEmpty()) View.GONE else View.VISIBLE }
        })
        box.addView(clear, lp(a.dp(36), a.dp(36)))
        sr.addView(YtIcon(a), lp(a.dp(26), a.dp(26)))
        sr.addView(a.text("YouTube", Ty.titleMedium, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = a.dp(10) })
        val close = FrameLayout(a).apply {
            background = ripple(s.onSurface, null, oval(Color.WHITE))
            isClickable = true
            contentDescription = Tx6.ytTitle
            addView(SvgIcon(a, Icons20.CLOSE, s.onSurfaceVariant), flp(a.dp(22), a.dp(22), Gravity.CENTER))
            setOnClickListener { collapse() }
        }
        sr.addView(close, lp(a.dp(44), a.dp(44)).apply { marginStart = a.dp(4) })
        col.addView(sr, lp(MATCH, WRAP))
        val pb = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(0xFFFF0033.toInt())
            visibility = View.INVISIBLE
        }
        loading = pb
        col.addView(pb, lp(MATCH, a.dp(3)))
        val rb = FrameLayout(a)
        val rw = WebView(a)
        resultsSettings(rw)
        rw.visibility = View.VISIBLE
        results = rw
        rb.addView(rw, flp(MATCH, MATCH))
        val em = a.column().apply {
            gravity = Gravity.CENTER
            setPadding(a.dp(32), 0, a.dp(32), a.dp(48))
        }
        em.addView(YtIcon(a), lp(a.dp(56), a.dp(56)))
        em.addView(a.text(Tx6.ytSearchEmpty, Ty.bodyMedium, s.onSurfaceVariant, 3).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = a.dp(12) })
        empty = em
        em.visibility = View.GONE
        rb.addView(em, flp(MATCH, MATCH))
        col.addView(rb, lp(MATCH, 0, 1f))
        sh.addView(col, flp(MATCH, MATCH))
        val sc = View(a).apply {
            setBackgroundColor(0x66000000)
            visibility = View.GONE
            isClickable = true
            setOnClickListener { collapse() }
        }
        val at = card?.let { p.indexOfChild(it) } ?: -1
        if (at >= 0) {
            p.addView(sc, at, FrameLayout.LayoutParams(MATCH, MATCH))
            p.addView(sh, at + 1, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.BOTTOM).apply { topMargin = (ph * 0.22f).toInt() })
        } else {
            p.addView(sc, FrameLayout.LayoutParams(MATCH, MATCH))
            p.addView(sh, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.BOTTOM).apply { topMargin = (ph * 0.22f).toInt() })
        }
        scrim = sc
        sheet = sh
    }

    private fun dragSheet(target: View) {
        var startY = 0f
        target.setOnTouchListener { _, e ->
            val sh = sheet ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> startY = e.rawY
                MotionEvent.ACTION_MOVE -> {
                    sh.translationY = (e.rawY - startY).coerceAtLeast(0f)
                    card?.takeIf { it.docked }?.translationY = dockY + sh.translationY
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (sh.translationY > sh.height * 0.2f) collapse()
                    else {
                        sh.animate().translationY(0f).setDuration(200).start()
                        card?.takeIf { it.docked }?.animate()?.translationY(dockY)?.setDuration(200)?.start()
                    }
                }
            }
            true
        }
    }

    private fun keyboard(v: View, show: Boolean) {
        val imm = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        if (show) {
            v.requestFocus()
            imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
        } else imm.hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun search(q: String) {
        val text = q.trim()
        if (text.isEmpty()) return
        field?.let { keyboard(it, false); it.clearFocus() }
        val w = results ?: return
        w.visibility = View.VISIBLE
        empty?.visibility = View.GONE
        lastResults = "https://m.youtube.com/results?search_query=" + URLEncoder.encode(text, "UTF-8") + "&sp=EgIQAQ%253D%253D"
        w.loadUrl(lastResults)
    }

    fun pick(id: String, t: String) {
        if (!idRe.matches(id) || !host) return
        val now = SystemClock.uptimeMillis()
        if (id == lastPick && now - lastPickAt < 1500) return
        lastPick = id
        lastPickAt = now
        val a = act ?: return
        val p = place ?: return
        curId = id
        curTitle = t.replace(Regex("\\s+"), " ").trim().take(80)
        val o = JSONObject().put("v", id).put("at", 0.0).put("playing", true).put("now", System.currentTimeMillis())
        if (card == null) {
            buildCard(a, p, true)
            load(o)
        } else {
            if (minimized) minimize(false)
            apply(o)
        }
        title?.text = curTitle.ifEmpty { Tx6.ytTitle }
        nowTitle?.text = curTitle
        state = 3
        playIcon?.set(Icons20.PAUSE)
        send("play", id, 0.0)
        collapse()
    }

    private fun expand() {
        if (ghosted) return
        val a = act ?: return
        val p = place ?: return
        if (sheet == null) buildSheet(a, p)
        val sh = sheet ?: return
        val sc = scrim ?: return
        expanded = true
        if (minimized) minimize(false)
        results?.let { r ->
            r.onResume()
            if (r.url.isNullOrEmpty() || r.url == "about:blank") r.loadUrl("https://m.youtube.com/")
        }
        val st = stage
        nowRow?.visibility = if (card != null && curId.isNotEmpty()) View.VISIBLE else View.GONE
        slot?.visibility = if (st == null) View.VISIBLE else View.GONE
        nowTitle?.text = curTitle
        val ph = if (p.height > 0) p.height else a.resources.displayMetrics.heightPixels
        // In the room YouTube opens over the whole screen; picking a video (or X) closes it and leaves only the video.
        val top = if (st != null) 0 else (ph * 0.22f).toInt()
        // Fills down from [top] and follows the keyboard (a fixed height pushed the search box off the top).
        val lpS = sh.layoutParams as FrameLayout.LayoutParams
        if (lpS.height != MATCH || lpS.topMargin != top) sh.layoutParams = lpS.apply { height = MATCH; topMargin = top; gravity = Gravity.BOTTOM }
        if (st == null) {
            sc.visibility = View.VISIBLE
            sc.alpha = 0f
            sc.animate().alpha(1f).setDuration(240).start()
        }
        sh.translationY = p.height.toFloat()
        sh.visibility = View.VISIBLE
        card?.bringToFront()
        tab?.bringToFront()
        sh.requestLayout()
        beforeDraw(sh) {
            sh.translationY = sh.height.toFloat()
            sh.animate().translationY(0f).setDuration(320).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            if (card != null && stage == null) dock(true)
        }
    }

    private fun beforeDraw(v: View, f: () -> Unit) {
        val vto = v.viewTreeObserver
        vto.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (vto.isAlive) vto.removeOnPreDrawListener(this) else v.viewTreeObserver.removeOnPreDrawListener(this)
                f()
                return true
            }
        })
    }

    private fun collapse() {
        if (!expanded) return
        expanded = false
        field?.let { keyboard(it, false); it.clearFocus() }
        val sh = sheet
        val sc = scrim
        sh?.animate()?.translationY(sh.height.toFloat())?.setDuration(240)?.setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f))?.withEndAction {
            if (!expanded) {
                sh.visibility = View.GONE
                results?.onPause()
            }
        }?.start()
        sc?.animate()?.alpha(0f)?.setDuration(220)?.withEndAction { if (!expanded) sc.visibility = View.GONE }?.start()
        if (card == null) {
            main.postDelayed({ if (!expanded && card == null) destroy() }, 260)
            return
        }
        dock(false)
    }

    private fun dock(on: Boolean) {
        val c = card ?: return
        val a = act ?: return
        val vb = video ?: return
        val sl = slot
        val p = place ?: return
        val fr = frame
        if (on && sl != null && sl.width > 0 && vb.width > 0) {
            val pl = IntArray(2)
            val ss = IntArray(2)
            p.getLocationInWindow(pl)
            sl.getLocationInWindow(ss)
            val sx = ss[0] - pl[0] - (sheet?.translationX ?: 0f)
            val sy = ss[1] - pl[1] - (sheet?.translationY ?: 0f)
            var ox = 0f
            var oy = 0f
            var v: View? = vb
            while (v != null && v !== c) {
                ox += v.left
                oy += v.top
                v = v.parent as? View
            }
            val k = sl.width / vb.width.toFloat()
            c.docked = true
            c.pivotX = 0f
            c.pivotY = 0f
            dockY = sy - c.top - oy * k
            c.animate().translationX(sx - c.left - ox * k).translationY(dockY).scaleX(k).scaleY(k).alpha(1f)
                .setDuration(320).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            chrome.forEach { it.animate().alpha(0f).setStartDelay(0).setDuration(160).start() }
            fade(c, fr, 255, 0, a.dpf(14f), 0f)
        } else if (c.docked) {
            c.docked = false
            c.pivotX = 0f
            c.pivotY = 0f
            c.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(320).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            chrome.forEach { it.animate().alpha(1f).setStartDelay(120).setDuration(200).start() }
            fade(c, fr, 0, 255, 0f, a.dpf(14f))
        }
    }

    private fun fade(c: View, fr: GradientDrawable?, from: Int, to: Int, e0: Float, e1: Float) {
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            addUpdateListener {
                val f = it.animatedValue as Float
                fr?.alpha = (from + (to - from) * f).toInt()
                c.elevation = e0 + (e1 - e0) * f
            }
            start()
        }
    }

    /* ---------- moving between the room and the channel screen ---------- */

    fun attach(a0: V3Activity?, parent: FrameLayout, newStage: FrameLayout? = null) {
        if (a0 != null) act = a0
        val a = act ?: return
        val wantGhost = newStage == null && YtHost.ghostNow()
        if (place === parent && stage === newStage && ghosted == wantGhost && (sheet == null || sheet?.parent === parent)) {
            val c = card
            if (c == null || c.parent === (newStage ?: parent)) return
        }
        if (expanded) {
            expanded = false
            field?.let { keyboard(it, false) }
            sheet?.visibility = View.GONE
            scrim?.visibility = View.GONE
            results?.onPause()
            card?.let {
                it.docked = false
                it.animate().cancel()
                it.translationX = 0f
                it.translationY = 0f
                it.scaleX = 1f
                it.scaleY = 1f
                it.elevation = a.dpf(14f)
            }
            frame?.alpha = 255
            chrome.forEach { it.alpha = 1f }
        }
        stage?.takeIf { it !== newStage }?.visibility = View.GONE
        place = parent
        stage = newStage
        listOf(scrim, sheet, tab).forEach { v -> v?.let { (it.parent as? ViewGroup)?.removeView(it) } }
        val ph = if (parent.height > 0) parent.height else a.resources.displayMetrics.heightPixels
        scrim?.let { parent.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
        sheet?.let { parent.addView(it, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.BOTTOM).apply { topMargin = (ph * 0.22f).toInt() }) }
        tab?.let { parent.addView(it, tabLp(a)) }
        val c = card ?: return
        val t = tab ?: return
        mount(a, parent)
        keepPlaying()
        if (ghosted) return
        val dir = if (a.rtl3) -1f else 1f
        c.translationX = if (minimized && newStage == null) a.resources.displayMetrics.widthPixels * dir else 0f
        c.alpha = if (minimized) 0f else 1f
        t.visibility = if (minimized) View.VISIBLE else View.GONE
        t.translationX = 0f
    }

    /* ---------- closing ---------- */

    /** True after the web engine behind the players died: the old WebViews may only be removed and destroyed. */
    @Volatile private var engineDead = false

    private fun kill(w: WebView?) {
        if (w == null) return
        (w.parent as? ViewGroup)?.removeView(w)
        try {
            if (!engineDead) {
                w.stopLoading()
                w.loadUrl("about:blank")
            }
            w.destroy()
        } catch (e: Throwable) {
        }
    }

    /**
     * Android's web engine runs in its own process. If the phone kills it (low memory during a call) or it
     * crashes, every WebView we hold is dead; without this the whole app is killed with it, silently.
     * Now: YouTube closes, the room stays, the event is reported, and opening YouTube again starts clean.
     */
    private fun engineGone(view: WebView, d: android.webkit.RenderProcessGoneDetail?): Boolean {
        val crashed = if (android.os.Build.VERSION.SDK_INT >= 26) d?.didCrash() == true else true
        val prio = if (android.os.Build.VERSION.SDK_INT >= 26) d?.rendererPriorityAtExit() ?: -1 else -1
        Watch.warn(if (crashed) "webview_crash" else "webview_killed", "YouTube web engine gone (priority $prio, playing=${card != null})")
        engineDead = true
        val a0 = act
        main.post {
            destroy()
            engineDead = false
            a0?.errorNote(Tx6.ytEngineGone)
        }
        return true
    }

    private fun dropCard() {
        gen++
        pending = null
        val c = card
        val t = tab
        val w = web
        card = null
        tab = null
        web = null
        video = null
        shield = null
        title = null
        playIcon = null
        seek = null
        timeText = null
        volRow = null
        seekRow = null
        barRow = null
        minBtn = null
        webCtx = null
        ghosted = false
        lastT = 0.0
        chrome = emptyList()
        frame = null
        minimized = false
        state = -1
        (t?.parent as? ViewGroup)?.removeView(t)
        val st = stage
        if (c != null && st != null && c.parent === st) {
            c.animate().cancel()
            st.removeView(c)
            st.visibility = View.GONE
            kill(w)
        } else if (c != null) {
            c.animate().cancel()
            c.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(180).withEndAction {
                (c.parent as? ViewGroup)?.removeView(c)
                kill(w)
            }.start()
        } else kill(w)
        restoreAudio()
    }

    fun destroy() {
        dropCard()
        main.removeCallbacksAndMessages(null)
        val sh = sheet
        val sc = scrim
        val r = results
        sheet = null
        scrim = null
        results = null
        field?.let { keyboard(it, false) }
        field = null
        empty = null
        loading = null
        nowRow = null
        slot = null
        nowTitle = null
        (sc?.parent as? ViewGroup)?.removeView(sc)
        (sh?.parent as? ViewGroup)?.removeView(sh)
        kill(r)
        expanded = false
        host = false
        curId = ""
        curTitle = ""
        lastSent = JSONObject()
        lastResults = ""
        stage?.visibility = View.GONE
        stage = null
        place = null
    }
}

/** The room's slot for the player: tells the room when it shows or hides, so the mics can move down. */
class YtStage(ctx: Context) : FrameLayout(ctx) {
    var onShown: ((Boolean) -> Unit)? = null

    override fun setVisibility(visibility: Int) {
        val was = getVisibility()
        super.setVisibility(visibility)
        if (was != visibility) onShown?.invoke(visibility == View.VISIBLE)
    }
}

object YtHost {
    private var sheet: java.lang.ref.WeakReference<FrameLayout>? = null
    private var stage: java.lang.ref.WeakReference<FrameLayout>? = null
    private var screen: java.lang.ref.WeakReference<FrameLayout>? = null
    private var act: java.lang.ref.WeakReference<V3Activity>? = null
    /** The screen in front isn't the room's channel: the video plays on there, hidden. */
    private var ghost = false

    fun ghostNow(): Boolean = !inRoom() && ghost && !forced

    /** The user asked (round call button) to see the video on the screen in front, away from the channel. */
    private var forced = false
    val forcedShow: Boolean get() = forced

    fun forceShow(a: V3Activity, on: Boolean) {
        forced = on
        onScreen(a, false)
        YtRoom.nudge()
    }

    private var sheetOwner: java.lang.ref.WeakReference<V3Activity>? = null

    /** The room is open in front (its screen isn't closing). */
    private fun inRoom(): Boolean = sheet?.get()?.isAttachedToWindow == true && sheetOwner?.get()?.isFinishing != true

    fun place(): FrameLayout? = sheet?.get()?.takeIf { it.isAttachedToWindow } ?: screen?.get()?.takeIf { it.isAttachedToWindow }

    fun stageNow(): FrameLayout? = if (inRoom()) stage?.get() else null

    /**
     * A screen came to the front. The room's channel shows the video; any other screen keeps it
     * playing out of sight, so leaving the chat (or the app) doesn't stop the room's song.
     */
    fun onScreen(a: V3Activity, show: Boolean) {
        if (!RoomEngine.active && act == null) return
        act = java.lang.ref.WeakReference(a)
        screen = java.lang.ref.WeakReference(YtRoom.decor(a) ?: return)
        if (show) forced = false
        ghost = !show
        if (!inRoom()) place()?.let { YtRoom.attach(a, it, null) }
        refresh()
    }

    fun onSheet(a: V3Activity, f: FrameLayout?, slot: FrameLayout? = null) {
        val alive = !a.isFinishing
        if (alive) act = java.lang.ref.WeakReference(a)
        sheet = f?.let { java.lang.ref.WeakReference(it) }
        sheetOwner = if (f != null) java.lang.ref.WeakReference(a) else null
        stage = slot?.let { java.lang.ref.WeakReference(it) }
        place()?.let { YtRoom.attach(if (alive) a else null, it, stageNow()) }
        refresh()
    }

    /**
     * After any room update: a video is on but this phone has no player yet (or it sits on the wrong
     * screen): put it right. Listeners used to miss the video when the first message came too early.
     */
    fun ensure() {
        val m = RoomEngine.yt ?: return
        if (!m.optBoolean("on")) return
        val a = act?.get() ?: return
        val p = place() ?: return
        YtRoom.attach(a, p, stageNow())
        if (!YtRoom.hasCard) refresh()
    }

    fun refresh() {
        val a = act?.get() ?: return
        if (!RoomEngine.active) {
            forced = false
            YtRoom.destroy()
            act = null
            return
        }
        YtRoom.onState(a, place(), RoomEngine.yt)
    }
}
