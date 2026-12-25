// v45: small parts of the stories (our own code; Telegram's Android app was only studied for the behaviour and the
// measures): the segmented progress lines of the viewer, the "story is going up" state shared by the rings, the
// hearts kept on this phone, relative times and the plus badge of the "add story" circle.
package com.Passkalchannel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Material "favorite" / "favorite_border" / "reply" (Apache License 2.0, the same family as Icons35). */
object StoryIcons45 {
    const val HEART = "M12,21.35l-1.45,-1.32C5.4,15.36 2,12.28 2,8.5 2,5.42 4.42,3 7.5,3c1.74,0 3.41,0.81 4.5,2.09C13.09,3.81 14.76,3 16.5,3 19.58,3 22,5.42 22,8.5c0,3.78 -3.4,6.86 -8.55,11.54L12,21.35z"
    const val HEART_LINE = "M16.5,3c-1.74,0 -3.41,0.81 -4.5,2.09C10.91,3.81 9.24,3 7.5,3 4.42,3 2,5.42 2,8.5c0,3.78 3.4,6.86 8.55,11.54L12,21.35l1.45,-1.32C18.6,15.36 22,12.28 22,8.5 22,5.42 19.58,3 16.5,3zM12.1,18.55l-0.1,0.1 -0.1,-0.1C7.14,14.24 4,11.39 4,8.5 4,6.5 5.5,5 7.5,5c1.54,0 3.04,0.99 3.57,2.36h1.87C13.46,5.99 14.96,5 16.5,5c2,0 3.5,1.5 3.5,3.5 0,2.89 -3.14,5.74 -7.9,10.05z"
    const val REPLY = "M10,9V5l-7,7 7,7v-4.1c5,0 8.5,1.6 11,5.1 -1,-5 -4,-10 -11,-11z"

    /** The heart's red (fixed, the same in every theme). */
    const val HEART_RED = 0xFFFF4D67.toInt()
}

/**
 * The lines at the top of the viewer, one per story: the ones already watched full, the one on screen filling up,
 * the next ones faint. While a video waits for data the current line breathes. Right-to-left in Arabic.
 */
class StoryLines45(ctx: Context) : View(ctx) {
    private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val r = RectF()
    private var count = 1
    private var index = 0
    private var progress = 0f
    private var pulseFrom = 0L

    var buffering = false
        set(v) {
            if (field == v) return
            field = v
            pulseFrom = SystemClock.uptimeMillis()
            invalidate()
        }

    fun setCount(n: Int) {
        val c = max(1, n)
        if (c != count) {
            count = c
            invalidate()
        }
    }

    fun set(i: Int, p: Float) {
        val f = p.coerceIn(0f, 1f)
        if (i == index && f == progress) return
        index = i
        progress = f
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val gap = when {
            count > 60 -> max(1f, d * 0.5f)
            count >= 30 -> d
            else -> 2f * d
        }
        val seg = max(1f, (w - gap * (count - 1)) / count)
        val rad = min(seg / 2f, h / 2f)
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        var breath = 0f
        if (buffering) {
            val t = ((SystemClock.uptimeMillis() - pulseFrom) % 1200L) / 1200f
            breath = (sin(t * 2.0 * Math.PI).toFloat() + 1f) / 2f
            postInvalidateOnAnimation()
        }
        for (k in 0 until count) {
            val x0 = k * (seg + gap)
            val left = if (rtl) w - x0 - seg else x0
            r.set(left, 0f, left + seg, h)
            val f = when {
                k < index -> 1f
                k == index -> progress
                else -> 0f
            }
            if (f < 1f) {
                back.alpha = if (k == index && buffering) (0x50 + 0x40 * breath).toInt() else 0x55
                c.drawRoundRect(r, rad, rad, back)
            }
            if (f > 0f) {
                if (rtl) r.left = r.right - seg * f else r.right = r.left + seg * f
                c.drawRoundRect(r, rad, rad, fill)
            }
        }
    }
}

/** "just now", "5 min ago", "3 h ago" (stories live 24 hours), always with the digits 0-9. */
object StoryTime {
    fun ago(atMs: Long): String {
        val sec = max(0L, (System.currentTimeMillis() - atMs) / 1000L)
        return when {
            sec < 60L -> TxStory45.justNow
            sec < 3600L -> String.format(Locale.US, TxStory45.minAgo, sec / 60L)
            else -> String.format(Locale.US, TxStory45.hoursAgo, sec / 3600L)
        }
    }
}

/** The hearts this phone gave (the server keeps the real one; this only draws the button at once). */
object StoryLikes {
    private const val P = "passkal_v45_storylikes"

    private fun all(ctx: Context): MutableSet<String> =
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getStringSet("ids", emptySet())?.toMutableSet() ?: mutableSetOf()

    fun liked(ctx: Context, sid: String): Boolean = sid in all(ctx)

    fun code(ctx: Context, sid: String): String =
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getString("rx_$sid", "").orEmpty()

    private fun keep(ctx: Context, sid: String, on: Boolean) {
        val s = all(ctx)
        if (on) s.add(sid) else s.remove(sid)
        val cut = if (s.size > 300) s.toList().takeLast(200).toMutableSet() else s
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putStringSet("ids", cut).apply()
    }

    /** Saves it here at once, then tells the server; [done] hears false when the server refused (it is undone here). */
    fun send(ctx: Context, sid: String, on: Boolean, rx: String = "", done: (Boolean, String?) -> Unit) {
        val app = ctx.applicationContext
        keep(app, sid, on)
        val pr = app.getSharedPreferences(P, Context.MODE_PRIVATE)
        if (on && rx.isNotEmpty()) pr.edit().putString("rx_$sid", rx).apply() else if (!on) pr.edit().remove("rx_$sid").apply()
        Api.call(app, "POST", "/v1/stories/like", JSONObject().put("id", sid).put("on", on).put("rx", rx)) { r ->
            if (!r.ok) keep(app, sid, !on)
            done(r.ok, r.error)
        }
    }
}

/**
 * A story being published (its picture or video still going up, or the request still on its way), per channel.
 * The rings listen and turn while it goes up, red when it failed; a failed one keeps how to try again.
 * Main thread only.
 */
object StoryUploads {
    class Item(val channel: Long) {
        /** 0..1, or below 0 while the size of the work isn't known. */
        var progress = -1f
        var failed: String? = null
        var retry: (() -> Unit)? = null
    }

    private val items = HashMap<Long, Item>()
    private val hear = ArrayList<WeakReference<(Long) -> Unit>>()

    /** [f] is kept weakly: the caller holds it (a view keeps it in a field). */
    fun listen(f: (Long) -> Unit) {
        hear.removeAll { it.get() == null }
        if (hear.any { it.get() === f }) return
        hear.add(WeakReference(f))
    }

    private fun tell(id: Long) = hear.toList().forEach { it.get()?.invoke(id) }

    fun of(id: Long): Item? = items[id]

    /** The first one of [ids] that is going up or failed. */
    fun anyOf(ids: LongArray): Item? {
        for (id in ids) items[id]?.let { return it }
        return null
    }

    fun start(id: Long) {
        items[id] = Item(id)
        tell(id)
    }

    fun progress(id: Long, f: Float) {
        val x = items[id] ?: return
        x.progress = f
        x.failed = null
        tell(id)
    }

    fun failed(id: Long, message: String, retry: (() -> Unit)?) {
        val x = items[id] ?: Item(id).also { n -> items[id] = n }
        x.failed = message
        x.retry = retry
        tell(id)
    }

    fun done(id: Long) {
        if (items.remove(id) != null) tell(id)
    }
}

/** A very small copy of a picture: shown stretched behind it, it reads as a soft blur (costs nothing to draw). */
object StoryBackdrop {
    fun tiny(b: Bitmap): Bitmap? = try {
        val w = 16
        val h = max(1, (16f * b.height / max(1, b.width)).toInt()).coerceAtMost(64)
        Bitmap.createScaledBitmap(b, w, h, true)
    } catch (e: Throwable) {
        null
    }
}

/** The "+" on the "add story" circle: a story-blue dot ringed in the row's background. */
class StoryPlusBadge(ctx: Context, private val ringColor: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val rad = min(width, height) / 2f
        val d = resources.displayMetrics.density
        p.color = ringColor
        c.drawCircle(cx, cy, rad, p)
        p.color = StoryColors.ALL_A
        c.drawCircle(cx, cy, rad - 2f * d, p)
        p.color = Color.WHITE
        val arm = rad * 0.42f
        val thick = max(1.5f * d, rad * 0.16f)
        r.set(cx - arm, cy - thick / 2f, cx + arm, cy + thick / 2f)
        c.drawRoundRect(r, thick / 2f, thick / 2f, p)
        r.set(cx - thick / 2f, cy - arm, cx + thick / 2f, cy + arm)
        c.drawRoundRect(r, thick / 2f, thick / 2f, p)
    }
}
