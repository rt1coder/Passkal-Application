package com.Passkalchannel

import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * While a call is running and the screen in front is not the call's channel:
 *  - a small card at the top (the call's name and "tap to return"), or
 *  - when the room's YouTube video is on, a fixed round call button at the right edge whose menu has two buttons:
 *    show / hide the video (the sound never stops) and go back to the call.
 * Opening a second call is refused by [CallGuard].
 */
object CallStrip {
    private const val TAG = "callstrip"
    private const val TAG_BALL = "callball"

    private var cur: java.lang.ref.WeakReference<BaseActivity>? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val onEvent: (String, org.json.JSONObject) -> Unit = { ev, _ ->
        if (ev == "ended" || ev == "kicked" || ev == "gone") {
            RoomWarm.clear()
            main.post { cur?.get()?.let { try { sync(it) } catch (e: Throwable) { Watch.caught(e, "callstrip.end") } } }
        }
    }

    /** The channel on screen (0 when the screen is not a channel). */
    private fun shownChannel(a: BaseActivity): Long = if (a is V3ChannelActivity) a.intent.getLongExtra("id", 0L) else 0L

    fun goBack(a: BaseActivity) {
        if (!RoomEngine.active) return
        val onOther = a is V3ChannelActivity && shownChannel(a) != RoomEngine.ch
        val i = Intent(a, V3ChannelActivity::class.java).putExtra("id", RoomEngine.ch).putExtra("room", true)
        if (!onOther) i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        a.startActivity(i)
    }

    fun sync(a: BaseActivity) {
        cur = java.lang.ref.WeakReference(a)
        RoomEngine.listen(onEvent)
        val h = a.hostIfReady() ?: return
        val oldStrip = h.findViewWithTag<View>(TAG)
        val oldBall = h.findViewWithTag<View>(TAG_BALL)
        val show = RoomEngine.active && RoomEngine.connected && (a !is V3ChannelActivity || shownChannel(a) != RoomEngine.ch)
        val ytOn = RoomEngine.yt?.optBoolean("on") == true
        if (!show) {
            if (oldStrip != null) h.removeView(oldStrip)
            if (oldBall != null) h.removeView(oldBall)
            return
        }
        if (oldBall != null) h.removeView(oldBall)
        if (!ytOn) ytClosed = false
        val wantYt = ytOn && !ytClosed
        if (oldStrip != null) {
            if (stripYt == wantYt) return
            h.removeView(oldStrip)
        }
        h.addView(strip(a, wantYt), FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, a.dp(44), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = a.dp(40) })
    }

    private var ytClosed = false
    private var stripYt = false

    private fun label(): String = RoomEngine.chTitle.ifEmpty { Tx48.callBack }

    private fun strip(a: BaseActivity, yt: Boolean): View {
        val s = a.s
        val row = a.row().apply {
            tag = TAG
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(6), a.dp(6), a.dp(16), a.dp(6))
            background = rounded(0xFF202022.toInt(), a.dpf(22f))
            elevation = a.dpf(4f)
            isClickable = true
            stripYt = yt
            setOnClickListener { if (yt) CallMenu(a).show() else goBack(a) }
            alpha = 0f
            translationY = -a.dpf(24f)
            animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }
        val dot = FrameLayout(a).apply { background = oval(if (yt) 0xFFE5252A.toInt() else 0xFF2E7D32.toInt()) }
        if (yt) {
            dot.addView(YtIcon(a), flp(a.dp(18), a.dp(18), Gravity.CENTER))
        } else {
            dot.addView(SvgIcon(a, Icons20.CALL, Color.WHITE), flp(a.dp(18), a.dp(18), Gravity.CENTER))
        }
        row.addView(dot, lp(a.dp(32), a.dp(32)))
        val col = a.column()
        val head = if (yt) YtRoom.titleNow.ifEmpty { Tx48.ytPlayingNow } else label()
        col.addView(a.text(head, Ty.labelLarge, Color.WHITE, 1).apply { maxWidth = a.dp(200); ellipsize = android.text.TextUtils.TruncateAt.END })
        val sub = a.text(if (yt) label() else Tx48.callStripSub, Ty.labelSmall, 0xFFB5B5BA.toInt(), 1)
        col.addView(sub)
        if (!yt) {
            val tick = object : Runnable {
                override fun run() {
                    if (!sub.isAttachedToWindow) return
                    val st = RoomEngine.started
                    if (st > 0) {
                        val sec = ((System.currentTimeMillis() - st) / 1000).coerceAtLeast(0)
                        val h = sec / 3600
                        val t = if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, (sec / 60) % 60, sec % 60) else String.format(java.util.Locale.US, "%02d:%02d", sec / 60, sec % 60)
                        sub.text = t
                    }
                    sub.postDelayed(this, 1000)
                }
            }
            sub.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { v.post(tick) }
                override fun onViewDetachedFromWindow(v: View) {}
            })
        }
        row.addView(col, lp(WRAP, WRAP).apply { marginStart = a.dp(10) })
        if (yt) {
            val eq = RoomEq(a, s.accent)
            row.addView(eq, lp(a.dp(16), a.dp(15)).apply { marginStart = a.dp(10) })
            eq.post { eq.on = true }
            val x = FrameLayout(a).apply {
                background = ripple(s.onSurface, null, oval(Color.WHITE))
                isClickable = true
                contentDescription = Tx48.ytHide
                setOnClickListener {
                    ytClosed = true
                    row.animate().alpha(0f).translationY(-a.dpf(24f)).setDuration(200).withEndAction { (row.parent as? android.view.ViewGroup)?.removeView(row) }.start()
                }
            }
            x.addView(SvgIcon(a, Icons20.CLOSE, s.onSurfaceVariant), flp(a.dp(18), a.dp(18), Gravity.CENTER))
            row.addView(x, lp(a.dp(30), a.dp(30)).apply { marginStart = a.dp(6) })
        }
        return row
    }

    private fun ball(a: BaseActivity): View {
        val s = a.s
        val f = FrameLayout(a).apply {
            tag = TAG_BALL
            background = oval(0xFF2E7D32.toInt())
            elevation = a.dpf(8f)
            isClickable = true
            contentDescription = label()
            setOnClickListener { CallMenu(a).show() }
        }
        f.addView(SvgIcon(a, Icons20.CALL, Color.WHITE), flp(a.dp(26), a.dp(26), Gravity.CENTER))
        return f
    }
}

/** The small menu of the round call button: show / hide the video, and back to the call. */
class CallMenu(private val a: BaseActivity) : MgSheet(a) {
    init {
        val col = a.column().apply { setPadding(a.dp(20), a.dp(4), a.dp(20), a.dp(22)) }
        col.addView(a.text(RoomEngine.chTitle.ifEmpty { Tx48.callBack }, Ty.titleLarge, s.onSurface, 1))
        col.addView(a.text(Tx48.callStripTitle, Ty.bodyMedium, s.onSurfaceVariant, 1), lp(WRAP, WRAP).apply { bottomMargin = a.dp(14) })
        val shownNow = YtHost.forcedShow
        col.addView(
            item(Tx48.callShowYt.takeIf { !shownNow } ?: Tx48.callHideYt, { YtIcon(a) }) {
                close()
                val v3 = a as? V3Activity
                if (v3 != null) YtHost.forceShow(v3, !YtHost.forcedShow)
            },
            lp(MATCH, WRAP),
        )
        col.addView(
            item(Tx48.callReturn, { SvgIcon(a, Icons20.CALL, s.accent) }) {
                close()
                CallStrip.goBack(a)
            },
            lp(MATCH, WRAP).apply { topMargin = a.dp(8) },
        )
        content.addView(col, flp(MATCH, WRAP))
    }

    private fun item(text: String, icon: () -> View, click: () -> Unit): View {
        val r = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
            background = ripple(s.onSurface, rounded(s.surfaceContainerHigh, a.dpf(18f)), rounded(Color.WHITE, a.dpf(18f)))
            isClickable = true
            setOnClickListener { click() }
        }
        r.addView(icon(), lp(a.dp(26), a.dp(26)))
        r.addView(a.text(text, Ty.bodyLarge, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = a.dp(14) })
        return r
    }
}

/** One call at a time: a second call (opened or joined) is refused with a tidy card. */
object CallGuard {
    fun blocked(a: V3Activity, channelId: Long): Boolean {
        if (RecState48.on()) {
            BusyCard(a, Tx48.recBusyTitle, Tx48.recBusyText, false).show()
            return true
        }
        if (!RoomEngine.active || RoomEngine.ch == channelId || RoomEngine.ch == 0L) return false
        BusyCard(a).show()
        return true
    }
}

class BusyCard(private val a: V3Activity, private val title: String = Tx48.callBusyTitle, private val body: String = Tx48.callBusyText, private val back: Boolean = true) : MgSheet(a) {
    init {
        val col = a.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(a.dp(24), a.dp(8), a.dp(24), a.dp(24))
        }
        val disc = FrameLayout(a).apply { background = oval(alpha(s.accent, 0.16f)) }
        disc.addView(SvgIcon(a, Icons20.CALL, s.accent), flp(a.dp(28), a.dp(28), Gravity.CENTER))
        col.addView(disc, lp(a.dp(60), a.dp(60)))
        col.addView(a.text(title, Ty.titleLarge, s.onSurface, 2).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(14) })
        col.addView(a.text(body, Ty.bodyMedium, s.onSurfaceVariant, 4).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        col.addView(
            PrimaryButton(a, s, if (back) Tx48.callBusyBack else Tx48.recBusyOk) {
                close()
                if (!back) return@PrimaryButton
                a.startActivity(
                    Intent(a, V3ChannelActivity::class.java).putExtra("id", RoomEngine.ch).putExtra("room", true)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            },
            lp(MATCH, a.dp(52)).apply { topMargin = a.dp(18) },
        )
        content.addView(col, flp(MATCH, WRAP))
    }
}
