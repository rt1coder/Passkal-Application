// v46: date of birth on profiles. Settings → Edit profile → Date of birth opens a sheet with three wheels
// (day, month, year or "no year"), who can see it (everyone / subscribers of my channels / nobody) and
// whether the year shows. The server keeps it, checks it and decides what others get (/v1/me/birthday,
// /v1/users/profile); the app only shows what came back. On the day itself the profile row turns festive
// and a short burst of confetti plays (tap the row to play it again).
package com.Passkalchannel

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Scroller
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Material "cake" (Apache License 2.0, same family as Icons35). */
object Icons46 {
    const val CAKE = "M12,6c1.11,0 2,-0.9 2,-2 0,-0.38 -0.1,-0.73 -0.29,-1.03L12,0l-1.71,2.97c-0.19,0.3 -0.29,0.65 -0.29,1.03 0,1.1 0.9,2 2,2zM16.6,15.99l-1.07,-1.07 -1.08,1.07c-1.3,1.3 -3.58,1.31 -4.89,0l-1.07,-1.07 -1.09,1.07C6.75,16.64 5.88,17 4.96,17c-0.73,0 -1.4,-0.23 -1.96,-0.61L3,21c0,0.55 0.45,1 1,1h16c0.55,0 1,-0.45 1,-1v-4.61c-0.56,0.38 -1.23,0.61 -1.96,0.61 -0.92,0 -1.79,-0.36 -2.44,-1.01zM18,9h-5L13,7h-2v2L6,9c-1.66,0 -3,1.34 -3,3v1.54c0,1.08 0.88,1.96 1.96,1.96 0.52,0 1.02,-0.2 1.38,-0.57l2.14,-2.13 2.13,2.13c0.74,0.74 2.03,0.74 2.77,0l2.14,-2.13 2.13,2.13c0.37,0.37 0.86,0.57 1.38,0.57 1.08,0 1.96,-0.88 1.96,-1.96L21,12c0,-1.66 -1.34,-3 -3,-3z"
}

/** A date of birth: day 1..31, month 1..12, year 0 = not given (or hidden from you). */
class Bday46(val day: Int, val month: Int, val year: Int) {
    fun hasYear(): Boolean = year > 0

    /** Today is the day (29 February is kept on 28 February in other years). */
    fun isToday(now: Calendar = Calendar.getInstance()): Boolean {
        val d = now.get(Calendar.DAY_OF_MONTH)
        val m = now.get(Calendar.MONTH) + 1
        if (d == day && m == month) return true
        return day == 29 && month == 2 && m == 2 && d == 28 && !leap(now.get(Calendar.YEAR))
    }

    /** Whole years today, or -1 without a year. */
    fun age(now: Calendar = Calendar.getInstance()): Int {
        if (!hasYear()) return -1
        val m = now.get(Calendar.MONTH) + 1
        val d = now.get(Calendar.DAY_OF_MONTH)
        var a = now.get(Calendar.YEAR) - year
        if (m < month || (m == month && d < day)) a--
        return max(0, a)
    }

    /** "12 March 1995" / "12 آذار 1995", digits 0-9 in both languages. */
    fun text(): String = buildString {
        append(day)
        append(' ')
        append(Tx46d.month(month))
        if (hasYear()) {
            append(' ')
            append(year)
        }
    }

    /** The date and, with a year, the age: "12 March 1995 · 31 years old". */
    fun line(): String {
        val a = age()
        return if (a >= 0) text() + "  ·  " + Tx46d.years(a) else text()
    }

    companion object {
        fun leap(y: Int): Boolean = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0

        fun daysIn(month: Int, year: Int): Int = when (month) {
            2 -> if (leap(year)) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }

        /** From the server's {day, month[, year]}; anything that isn't a real date is ignored. */
        fun from(o: JSONObject?): Bday46? {
            if (o == null) return null
            val d = o.optInt("day")
            val m = o.optInt("month")
            val y = o.optInt("year").let { if (it in 1900..9999) it else 0 }
            if (m !in 1..12 || d !in 1..daysIn(m, if (y > 0) y else 2000)) return null
            return Bday46(d, m, y)
        }
    }
}

/** Your own date of birth and its settings on this phone (the server is the source; this is its copy). */
object Birthday46 {
    const val ALL = "all"
    const val MEMBERS = "members"
    const val NONE = "none"
    /** Terms of Use §1 (the server refuses younger dates too). */
    const val MIN_AGE = 13

    private val played = HashSet<String>()

    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v46_bday_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)

    fun mine(ctx: Context): Bday46? = p(ctx).getString("b", "").orEmpty().takeIf { it.startsWith("{") }?.let {
        try {
            Bday46.from(JSONObject(it))
        } catch (e: Exception) {
            null
        }
    }

    /** Who sees it; "all" is only the picker's first suggestion until the server says otherwise. */
    fun show(ctx: Context): String = p(ctx).getString("show", ALL).takeIf { it == ALL || it == MEMBERS || it == NONE } ?: ALL

    fun showYear(ctx: Context): Boolean = p(ctx).getBoolean("year", true)

    /** From /v1/me/get or /v1/me/birthday: {day, month, year, show, show_year} or null (none). */
    fun fromServer(ctx: Context, o: JSONObject?) {
        val e = p(ctx).edit()
        val b = Bday46.from(o)
        if (o == null || b == null) {
            e.putString("b", "")
        } else {
            e.putString("b", JSONObject().put("day", b.day).put("month", b.month).put("year", b.year).toString())
            e.putString("show", o.optString("show", NONE))
            e.putBoolean("year", o.optBoolean("show_year", true))
        }
        e.apply()
    }

    fun save(ctx: Context, body: JSONObject, done: (String?) -> Unit) {
        Api.call(ctx, "POST", "/v1/me/birthday", body) { r ->
            if (!r.ok) return@call done(r.error ?: "network")
            r.data?.let { fromServer(ctx, it.optJSONObject("birthday")) }
            done(null)
        }
    }

    fun showLabel(v: String): String = when (v) {
        MEMBERS -> Tx46d.seeMembers
        NONE -> Tx46d.hiddenFromAll
        else -> Tx46d.seeAll
    }

    /** The confetti plays by itself once per person per app run. */
    fun firstTime(key: String): Boolean = played.add(key)
}

/**
 * A scroll wheel (one column of the date picker): the chosen item sits in the middle band, the others
 * get smaller and fainter towards the edges. Drag, fling (it always stops on an item), tap an item to
 * go to it, arrow keys and TalkBack's scroll actions move it one step. A light tick on every new item.
 */
class Wheel46(ctx: Context, private val s: Mg) : View(ctx) {
    var items: List<String> = emptyList()
        private set
    var index = 0
        private set
    var onChange: ((Int) -> Unit)? = null
    val itemHeight: Float = ctx.dpf(44f)
    var visibleCount = 5
        set(v) {
            field = max(3, v or 1)
            requestLayout()
        }

    private var offset = 0f
    private val scroller = Scroller(ctx, DecelerateInterpolator(1.5f))
    private var tracker: VelocityTracker? = null
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val minFling = ViewConfiguration.get(ctx).scaledMinimumFlingVelocity
    private val maxFling = ViewConfiguration.get(ctx).scaledMaximumFlingVelocity
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var shown: Array<String> = emptyArray()
    private var baseShift = 0f

    init {
        isFocusable = true
        val sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 19f, resources.displayMetrics)
        paint.textSize = min(sp, itemHeight * 0.52f)
        paint.typeface = Ty.face(500)
        val fm = paint.fontMetrics
        baseShift = -(fm.ascent + fm.descent) / 2f
    }

    private fun maxOffset(): Float = max(0, items.size - 1) * itemHeight

    /** New items without a callback; the chosen one stays (or the nearest that still exists). */
    fun setItems(list: List<String>, keep: Int = index) {
        items = list
        scroller.forceFinished(true)
        index = keep.coerceIn(0, max(0, list.size - 1))
        offset = index * itemHeight
        ellipsize()
        contentDescription = list.getOrNull(index)
        invalidate()
    }

    private fun ellipsize() {
        val room = (width - context.dp(8)).toFloat()
        shown = if (room <= 0f) items.toTypedArray()
        else Array(items.size) { TextUtils.ellipsize(items[it], paint, room, TextUtils.TruncateAt.END).toString() }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = (itemHeight * visibleCount).roundToInt()
        setMeasuredDimension(resolveSize(context.dp(64), widthMeasureSpec), resolveSize(h, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        ellipsize()
    }

    override fun onDraw(canvas: Canvas) {
        if (items.isEmpty() || shown.size != items.size) return
        val cy = height / 2f
        val cx = width / 2f
        val reach = itemHeight * (visibleCount / 2f + 0.5f)
        val center = offset / itemHeight
        val half = visibleCount / 2 + 1
        val from = max(0, floor(center).toInt() - half)
        val to = min(items.size - 1, ceil(center).toInt() + half)
        for (i in from..to) {
            val y = cy + i * itemHeight - offset
            val dist = abs(y - cy)
            val d = (dist / reach).coerceIn(0f, 1f)
            val sc = 1f - 0.22f * d
            paint.color = if (dist < itemHeight * 0.5f) s.onSurface else s.onSurfaceVariant
            paint.alpha = ((1f - d * 0.9f) * 255).roundToInt().coerceIn(0, 255)
            canvas.save()
            canvas.scale(sc, sc, cx, y)
            canvas.drawText(shown[i], cx, y + baseShift, paint)
            canvas.restore()
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled || items.isEmpty()) return false
        val vt = tracker ?: VelocityTracker.obtain().also { tracker = it }
        vt.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = !scroller.isFinished
                scroller.forceFinished(true)
                downY = e.y
                lastY = e.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.y - downY) > slop) {
                    dragging = true
                    lastY = e.y
                }
                if (dragging) {
                    val dy = e.y - lastY
                    lastY = e.y
                    offset = (offset - dy).coerceIn(-itemHeight * 0.6f, maxOffset() + itemHeight * 0.6f)
                    track()
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    vt.computeCurrentVelocity(1000, maxFling.toFloat())
                    val v = -vt.yVelocity
                    if (abs(v) > minFling) fling(v) else snap()
                } else {
                    val steps = ((e.y - height / 2f) / itemHeight).roundToInt()
                    if (steps != 0) animateTo(index + steps) else performClick()
                }
                dragging = false
                vt.recycle()
                tracker = null
            }
            MotionEvent.ACTION_CANCEL -> {
                snap()
                dragging = false
                vt.recycle()
                tracker = null
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun fling(v: Float) {
        scroller.forceFinished(true)
        scroller.fling(0, offset.roundToInt(), 0, v.roundToInt(), 0, 0, 0, maxOffset().roundToInt())
        val target = (scroller.finalY / itemHeight).roundToInt().coerceIn(0, max(0, items.size - 1))
        scroller.finalY = (target * itemHeight).roundToInt()
        postInvalidateOnAnimation()
    }

    private fun snap() {
        animateTo((offset / itemHeight).roundToInt())
    }

    /** Glides to item [i] (clamped). */
    fun animateTo(i: Int) {
        if (items.isEmpty()) return
        val t = i.coerceIn(0, items.size - 1)
        scroller.forceFinished(true)
        val from = offset.roundToInt()
        val to = (t * itemHeight).roundToInt()
        if (from == to) {
            offset = to.toFloat()
            track()
            invalidate()
            return
        }
        scroller.startScroll(0, from, 0, to - from, min(420, 180 + abs(to - from) / 3))
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            offset = scroller.currY.toFloat()
            track()
            postInvalidateOnAnimation()
        }
    }

    private fun track() {
        if (items.isEmpty()) return
        val i = (offset / itemHeight).roundToInt().coerceIn(0, items.size - 1)
        if (i == index) return
        index = i
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        contentDescription = items[i]
        onChange?.invoke(i)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> { animateTo(index - 1); true }
        KeyEvent.KEYCODE_DPAD_DOWN -> { animateTo(index + 1); true }
        else -> super.onKeyDown(keyCode, event)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isScrollable = true
        if (index > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        if (index < items.size - 1) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { animateTo(index + 1); return true }
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { animateTo(index - 1); return true }
        }
        return super.performAccessibilityAction(action, arguments)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        tracker?.recycle()
        tracker = null
    }
}

/** A short burst of paper confetti from a point, falling with air drag; removes itself when done. */
class Confetti46View(ctx: Context) : View(ctx) {
    private val n = 84
    private val x0 = FloatArray(n)
    private val y0 = FloatArray(n)
    private val vx = FloatArray(n)
    private val vy = FloatArray(n)
    private val spin = FloatArray(n)
    private val turn = FloatArray(n)
    private val size = FloatArray(n)
    private val phase = FloatArray(n)
    private val col = IntArray(n)
    private val round = BooleanArray(n)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var start = 0L
    private var gone = false
    private val life = 2600L
    private val drag = 1.5f
    private val gravity = ctx.dpf(900f)
    private val colors = intArrayOf(
        0xFFFF5A79.toInt(), 0xFFFFC53D.toInt(), 0xFF4FBE4F.toInt(), 0xFF3E88F7.toInt(),
        0xFFA86CF3.toInt(), 0xFF4CB4CF.toInt(), 0xFFF28C48.toInt(),
    )

    fun start(ox: Float, oy: Float) {
        val r = Random(SystemClock.uptimeMillis())
        for (i in 0 until n) {
            x0[i] = ox
            y0[i] = oy
            // Mostly upwards, fanned out to both sides.
            val ang = Math.toRadians(-90.0 + (r.nextFloat() - 0.5f) * 150.0)
            val speed = context.dpf(420f + r.nextFloat() * 620f)
            vx[i] = (cos(ang) * speed).toFloat()
            vy[i] = (sin(ang) * speed).toFloat()
            spin[i] = r.nextFloat() * 360f
            turn[i] = (r.nextFloat() - 0.5f) * 720f
            size[i] = context.dpf(5f + r.nextFloat() * 5f)
            phase[i] = r.nextFloat() * 6.28f
            col[i] = colors[r.nextInt(colors.size)]
            round[i] = r.nextInt(5) == 0
        }
        start = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val ms = SystemClock.uptimeMillis() - start
        if (ms >= life) {
            if (!gone) {
                gone = true
                post { (parent as? ViewGroup)?.removeView(this) }
            }
            return
        }
        val t = ms / 1000f
        val decay = (1f - exp(-drag * t)) / drag
        val term = gravity / drag
        val fade = if (ms > life * 0.7f) 1f - (ms - life * 0.7f) / (life * 0.3f) else 1f
        for (i in 0 until n) {
            val px = x0[i] + vx[i] * decay
            val py = y0[i] + term * t + (vy[i] - term) * decay
            if (py > height + size[i] * 2) continue
            paint.color = col[i]
            paint.alpha = (fade * 255).roundToInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(px, py)
            canvas.rotate(spin[i] + turn[i] * t)
            canvas.scale(cos(phase[i] + t * 7f), 1f)
            val w = size[i]
            if (round[i]) {
                canvas.drawCircle(0f, 0f, w * 0.4f, paint)
            } else {
                rect.set(-w / 2f, -w * 0.22f, w / 2f, w * 0.22f)
                canvas.drawRect(rect, paint)
            }
            canvas.restore()
        }
        postInvalidateOnAnimation()
    }
}

object Confetti46 {
    /** Confetti over [host], from the middle of [from] (or the top third of [host]). Off when animations are off. */
    fun burst(host: FrameLayout, from: View?) {
        if (host.width == 0 || host.height == 0) return
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return
        val v = Confetti46View(host.context)
        host.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        var ox = host.width / 2f
        var oy = host.height / 3f
        if (from != null && from.isAttachedToWindow) {
            val a = IntArray(2)
            val b = IntArray(2)
            from.getLocationInWindow(a)
            host.getLocationInWindow(b)
            ox = (a[0] - b[0] + from.width / 2f).coerceIn(0f, host.width.toFloat())
            oy = (a[1] - b[1] + from.height / 2f).coerceIn(0f, host.height.toFloat())
        }
        v.start(ox, oy)
        host.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}

/** The date of birth on profiles and in Edit profile. */
object BirthdayUi46 {
    const val PINK = 0xFFEF6AA1.toInt()
    private const val VIOLET = 0xFFA86CF3.toInt()
    private const val GREEN = 0xFF4FBE4F.toInt()
    private const val BLUE = 0xFF3E88F7.toInt()
    private const val GRAY = 0xFF8E8E93.toInt()

    /** The cake in a pink rounded square (same shape as IconBox). */
    fun cakeBox(ctx: Context, sizeDp: Int): FrameLayout = glyphBox(ctx, Icons46.CAKE, PINK, sizeDp)

    fun glyphBox(ctx: Context, path: String, color: Int, sizeDp: Int): FrameLayout = FrameLayout(ctx).apply {
        background = rounded(color, ctx.dpf(sizeDp * 0.3f))
        val g = ctx.dp(sizeDp * 0.56f)
        addView(SvgIcon(ctx, path, Color.WHITE), FrameLayout.LayoutParams(g, g, Gravity.CENTER))
    }

    private fun pop(v: View) {
        v.animate().cancel()
        v.scaleX = 0.82f
        v.scaleY = 0.82f
        v.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(OvershootInterpolator(3f)).start()
    }

    /**
     * A profile's date of birth. Tap: confetti on the day, otherwise [onEdit] on your own profile.
     * Long press copies it. [fx] gives the frame the confetti falls over; [key] = whose profile it is.
     */
    fun card(a: V3Activity, s: Mg, b: Bday46, self: Boolean, key: String, fx: () -> FrameLayout?, onEdit: (() -> Unit)?): View {
        val today = b.isToday()
        val c = a.card(s)
        if (today) {
            c.background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(ColorUtils.blendARGB(s.surfaceContainerLow, PINK, 0.18f), ColorUtils.blendARGB(s.surfaceContainerLow, VIOLET, 0.18f)),
            ).apply { cornerRadius = a.dpf(28f) }
        }
        val row = a.row().apply {
            setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14))
            background = rippleRect(s.onSurface)
            isClickable = true
        }
        val box = cakeBox(a, IconBox.ROW)
        row.addView(box, LinearLayout.LayoutParams(a.dp(IconBox.ROW), a.dp(IconBox.ROW)))
        val texts = a.column()
        texts.addView(a.text(b.line(), Ty.bodyLarge, s.onSurface).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
        val label = if (today) (if (self) Tx46d.todaySelf else Tx46d.today) else Tx46d.birthday
        texts.addView(a.text(label, Ty.bodySmall, if (today) PINK else s.onSurfaceVariant))
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = a.dp(16); marginEnd = a.dp(16) })
        if (onEdit != null) row.addView(a.icon(R.drawable.ic_chevron_right, s.onSurfaceVariant, 18))
        row.setOnClickListener {
            pop(box)
            if (today) fx()?.let { Confetti46.burst(it, box) } else onEdit?.invoke()
        }
        row.setOnLongClickListener {
            a.copyNote(b.text(), Tx46d.copied)
            true
        }
        c.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        if (today && Birthday46.firstTime(key)) {
            row.postDelayed({
                if (!a.isFinishing && row.isAttachedToWindow) fx()?.let { Confetti46.burst(it, box) }
            }, 450)
        }
        return c
    }

    /** Edit profile: your date of birth (or "Add your date of birth") and who sees it; tap opens the picker. */
    fun editRow(a: V3Activity, s: Mg, onTap: () -> Unit): View {
        val c = a.card(s)
        val b = Birthday46.mine(a)
        val row = a.row().apply {
            setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { onTap() }
        }
        row.addView(cakeBox(a, IconBox.ROW), LinearLayout.LayoutParams(a.dp(IconBox.ROW), a.dp(IconBox.ROW)))
        val texts = a.column()
        texts.addView(a.text(b?.line() ?: Tx46d.birthdayAdd, Ty.bodyLarge, if (b != null) s.onSurface else s.primary).apply {
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        })
        texts.addView(a.text(if (b != null) Birthday46.showLabel(Birthday46.show(a)) else Tx46d.birthdayAddSub, Ty.bodySmall, s.onSurfaceVariant))
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = a.dp(16); marginEnd = a.dp(16) })
        row.addView(a.icon(R.drawable.ic_chevron_right, s.onSurfaceVariant, 18))
        c.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        return c
    }

    fun privacyGlyph(v: String): Pair<String, Int> = when (v) {
        Birthday46.MEMBERS -> Icons35.MEGAPHONE to BLUE
        Birthday46.NONE -> Icons35.SHIELD to GRAY
        else -> Icons35.PEOPLE to GREEN
    }
}

/**
 * The picker: three wheels (in reading order: day · month · year, mirrored for Arabic), a live preview of
 * the date and age, who can see it, the year switch, Save, and Remove when there is one. The newest year
 * on the wheel is 13 years ago, and in that year the months and days stop at today.
 */
class BirthdaySheet46(private val a: V3Activity, private val done: () -> Unit) : MgSheet(a) {
    private val cur = Birthday46.mine(a)
    private val now: Calendar = Calendar.getInstance()
    private val nowMonth = now.get(Calendar.MONTH) + 1
    private val nowDay = now.get(Calendar.DAY_OF_MONTH)
    private val maxYear = now.get(Calendar.YEAR) - Birthday46.MIN_AGE
    private val years: List<Int> = (maxYear downTo 1900).toList()
    private val monthNames: List<String> = (1..12).map { Tx46d.month(it) }
    private val dayW = Wheel46(a, s)
    private val monthW = Wheel46(a, s)
    private val yearW = Wheel46(a, s)
    private var vis = Birthday46.show(a)
    private var showYear = Birthday46.showYear(a)
    private val preview: TextView
    private val errorLine: TextView
    private val yearRow: LinearLayout
    private val yearSwitch = IosSwitch(a, s.dark)
    private val radios = LinkedHashMap<String, RadioView>()
    private val saveBtn: PrimaryButton
    private var busy = false

    init {
        val sc = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        val col = a.column().apply { setPadding(a.dp(20), 0, a.dp(20), a.dp(20)) }

        val head = a.row()
        head.addView(BirthdayUi46.cakeBox(a, 44), LinearLayout.LayoutParams(a.dp(44), a.dp(44)))
        val ht = a.column()
        ht.addView(a.text(Tx46d.birthday, Ty.titleLarge, s.onSurface, 1))
        ht.addView(a.text(Tx46d.birthdaySheetSub, Ty.bodySmall, s.onSurfaceVariant, 3), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(2) })
        head.addView(ht, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = a.dp(14) })
        col.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))

        preview = a.text("", Ty.titleSmall, s.accent, 1).apply {
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(8))
            background = rounded(alpha(s.accent, 0.12f), a.dpf(18f))
        }
        col.addView(preview, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = a.dp(18) })

        // The wheels: a band behind the chosen row, the edges fading into the sheet.
        val visible = if (a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 3 else 5
        listOf(dayW, monthW, yearW).forEach { it.visibleCount = visible }
        val itemH = dayW.itemHeight.roundToInt()
        val wheelsH = itemH * visible
        val frame = FrameLayout(a)
        frame.addView(View(a).apply { background = rounded(s.surfaceContainerHigh, a.dpf(14f)) },
            FrameLayout.LayoutParams(MATCH, itemH, Gravity.CENTER_VERTICAL))
        val wr = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val order = if (Lang.isArabic(a)) listOf(yearW to 0.3f, monthW to 0.45f, dayW to 0.25f)
        else listOf(dayW to 0.25f, monthW to 0.45f, yearW to 0.3f)
        order.forEach { (w, weight) -> wr.addView(w, LinearLayout.LayoutParams(0, wheelsH, weight)) }
        frame.addView(wr, FrameLayout.LayoutParams(MATCH, wheelsH))
        val fadeH = (itemH * 1.3f).roundToInt()
        frame.addView(View(a).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(s.surfaceContainerLow, alpha(s.surfaceContainerLow, 0f)))
        }, FrameLayout.LayoutParams(MATCH, fadeH, Gravity.TOP))
        frame.addView(View(a).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(s.surfaceContainerLow, alpha(s.surfaceContainerLow, 0f)))
        }, FrameLayout.LayoutParams(MATCH, fadeH, Gravity.BOTTOM))
        col.addView(frame, LinearLayout.LayoutParams(MATCH, wheelsH).apply { topMargin = a.dp(12) })

        // Who can see it.
        col.addView(a.sectionHeader(Tx46d.whoSees, s), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(4) })
        val pc = a.card(s).apply { background = rounded(s.surfaceContainer, a.dpf(24f)) }
        listOf(
            Triple(Birthday46.ALL, Tx46d.seeAll, Tx46d.seeAllSub),
            Triple(Birthday46.MEMBERS, Tx46d.seeMembers, Tx46d.seeMembersSub),
            Triple(Birthday46.NONE, Tx46d.seeNone, Tx46d.seeNoneSub),
        ).forEachIndexed { i, (key, title, sub) ->
            if (i > 0) pc.addView(a.cardDivider(s))
            pc.addView(choice(key, title, sub), LinearLayout.LayoutParams(MATCH, WRAP))
        }
        col.addView(pc, LinearLayout.LayoutParams(MATCH, WRAP))

        // Show the year.
        val yc = a.card(s).apply { background = rounded(s.surfaceContainer, a.dpf(24f)) }
        yearRow = a.row().apply {
            setPadding(a.dp(16), a.dp(12), a.dp(12), a.dp(12))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener {
                if (!isEnabled) return@setOnClickListener
                yearSwitch.setChecked(!yearSwitch.checked, true)
                showYear = yearSwitch.checked
                sync()
            }
        }
        yearRow.addView(BirthdayUi46.glyphBox(a, Icons35.EYE, BirthdayUi46.PINK, IconBox.ROW), LinearLayout.LayoutParams(a.dp(IconBox.ROW), a.dp(IconBox.ROW)))
        val yt = a.column()
        yt.addView(a.text(Tx46d.showYear, Ty.bodyLarge, s.onSurface, 1))
        yt.addView(a.text(Tx46d.showYearSub, Ty.bodySmall, s.onSurfaceVariant, 2))
        yearRow.addView(yt, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = a.dp(16); marginEnd = a.dp(12) })
        yearSwitch.setChecked(showYear, false)
        yearSwitch.onChange = { on ->
            showYear = on
            sync()
        }
        yearRow.addView(yearSwitch)
        yc.addView(yearRow, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(yc, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(12) })

        errorLine = a.text("", Ty.bodyMedium, s.error).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        col.addView(errorLine, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(14) })
        saveBtn = PrimaryButton(a, s, Txt.save) { save() }
        col.addView(saveBtn, LinearLayout.LayoutParams(MATCH, a.dp(56)).apply { topMargin = a.dp(16) })
        if (cur != null) {
            val rm = a.textButton(Tx46d.remove, s) { confirmRemove() }.apply { setTextColor(s.error) }
            col.addView(rm, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = a.dp(8) })
        }
        sc.addView(col)
        content.addView(sc, FrameLayout.LayoutParams(MATCH, WRAP))

        // Start: the saved date, or today with no year.
        val y0 = cur?.year ?: 0
        yearW.setItems(listOf(Tx46d.noYear) + years.map { it.toString() }, if (y0 in 1900..maxYear) years.indexOf(y0) + 1 else 0)
        monthW.setItems(monthNames, (cur?.month ?: nowMonth) - 1)
        dayW.setItems((1..31).map { it.toString() }, (cur?.day ?: nowDay) - 1)
        listOf(dayW, monthW, yearW).forEach { w -> w.onChange = { sync() } }
        pick(vis, false)
        sync()
    }

    private fun choice(key: String, title: String, sub: String): View {
        val r = a.row().apply {
            setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { pick(key, true) }
        }
        val (glyph, color) = BirthdayUi46.privacyGlyph(key)
        r.addView(BirthdayUi46.glyphBox(a, glyph, color, IconBox.ROW), LinearLayout.LayoutParams(a.dp(IconBox.ROW), a.dp(IconBox.ROW)))
        val t = a.column()
        t.addView(a.text(title, Ty.bodyLarge, s.onSurface, 1))
        t.addView(a.text(sub, Ty.bodySmall, s.onSurfaceVariant, 2))
        r.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = a.dp(16); marginEnd = a.dp(12) })
        val radio = RadioView(a, s)
        radios[key] = radio
        r.addView(radio)
        return r
    }

    private fun pick(key: String, animate: Boolean) {
        vis = key
        radios.forEach { (k, v) -> v.setChecked(k == key, animate) }
    }

    private fun selYear(): Int = if (yearW.index <= 0) 0 else years.getOrElse(yearW.index - 1) { 0 }

    /** Keeps the wheels on real dates (and not after today in the newest year), then the preview. */
    private fun sync() {
        val y = selYear()
        val mMax = if (y == maxYear) nowMonth else 12
        if (monthW.items.size != mMax) monthW.setItems(monthNames.take(mMax), monthW.index)
        val m = monthW.index + 1
        var dMax = Bday46.daysIn(m, if (y > 0) y else 2000)
        if (y == maxYear && m == nowMonth) dMax = min(dMax, nowDay)
        if (dayW.items.size != dMax) dayW.setItems((1..dMax).map { it.toString() }, dayW.index)
        val b = Bday46(dayW.index + 1, m, y)
        preview.text = if (y > 0 && !showYear) b.text() else b.line()
        yearRow.isEnabled = y > 0
        yearRow.alpha = if (y > 0) 1f else 0.45f
        yearSwitch.isEnabled = y > 0
        if (errorLine.visibility == View.VISIBLE) errorLine.visibility = View.GONE
    }

    private fun fail(code: String?) {
        errorLine.text = Tx46d.error(code)
        errorLine.visibility = View.VISIBLE
        errorLine.translationX = 0f
        val d = a.dpf(6f)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320
            addUpdateListener {
                val t = it.animatedValue as Float
                errorLine.translationX = (sin(t * Math.PI * 4) * d * (1f - t)).toFloat()
            }
            start()
        }
    }

    private fun save() {
        if (busy) return
        busy = true
        saveBtn.setBusy(true)
        val y = selYear()
        val body = JSONObject()
            .put("day", dayW.index + 1)
            .put("month", monthW.index + 1)
            .put("year", y)
            .put("show", vis)
            .put("show_year", showYear)
        Birthday46.save(a, body) { err -> finished(err, Tx46d.saved) }
    }

    /** The server's answer: an error stays in the sheet (above Save), success closes it. */
    private fun finished(err: String?, message: String) {
        busy = false
        if (a.isFinishing) return
        saveBtn.setBusy(false)
        if (err != null) {
            fail(err)
        } else {
            a.note(message)
            close()
            done()
        }
    }

    private fun confirmRemove() {
        if (busy) return
        MgDialog.show(a, s, Tx46d.removeTitle, Tx46d.removeBody, Txt.delete, Txt.cancel) {
            busy = true
            saveBtn.setBusy(true)
            Birthday46.save(a, JSONObject().put("remove", true)) { err -> finished(err, Tx46d.removed) }
        }
    }
}
