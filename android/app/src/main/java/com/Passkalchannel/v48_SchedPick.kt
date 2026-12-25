package com.Passkalchannel

import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The time for a message sent later, in the look of the birthday picker: wheels for the day, the hour, the minutes
 * (and AM / PM on a 12-hour phone), a line that says when it will go, and one button.
 */
class SchedPick48(private val a: V3Activity, private val done: (Long) -> Unit) : MgSheet(a) {
    private val now: Calendar = Calendar.getInstance()
    private val h24 = android.text.format.DateFormat.is24HourFormat(a)
    private val dayW = Wheel46(a, s)
    private val hourW = Wheel46(a, s)
    private val minW = Wheel46(a, s)
    private val ampmW = Wheel46(a, s)
    private val preview: TextView
    private val errorLine: TextView
    private val days = ArrayList<Calendar>()

    init {
        val col = a.column().apply { setPadding(a.dp(20), 0, a.dp(20), a.dp(20)) }
        val head = a.row()
        val box = FrameLayout(a).apply { background = oval(alpha(s.accent, 0.16f)) }
        box.addView(SvgIcon(a, Icons35.CLOCK, s.accent), flp(a.dp(24), a.dp(24), Gravity.CENTER))
        head.addView(box, LinearLayout.LayoutParams(a.dp(44), a.dp(44)))
        val ht = a.column()
        ht.addView(a.text(Tx35.schedSend, Ty.titleLarge, s.onSurface, 1))
        ht.addView(a.text(Tx48.schedSub, Ty.bodySmall, s.onSurfaceVariant, 3), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(2) })
        head.addView(ht, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = a.dp(14) })
        col.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))

        preview = a.text("", Ty.titleSmall, s.accent, 1).apply {
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(8))
            background = rounded(alpha(s.accent, 0.12f), a.dpf(18f))
        }
        col.addView(preview, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = a.dp(18) })

        val wheels = if (h24) listOf(dayW, hourW, minW) else listOf(dayW, hourW, minW, ampmW)
        val visible = if (a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 3 else 5
        wheels.forEach { it.visibleCount = visible }
        val itemH = dayW.itemHeight.roundToInt()
        val wheelsH = itemH * visible
        val frame = FrameLayout(a)
        frame.addView(View(a).apply { background = rounded(s.surfaceContainerHigh, a.dpf(14f)) }, FrameLayout.LayoutParams(MATCH, itemH, Gravity.CENTER_VERTICAL))
        val wr = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val weights = if (h24) mapOf(dayW to 0.46f, hourW to 0.27f, minW to 0.27f) else mapOf(dayW to 0.4f, hourW to 0.2f, minW to 0.2f, ampmW to 0.2f)
        val order = if (Lang.isArabic(a)) wheels.reversed() else wheels
        order.forEach { w -> wr.addView(w, LinearLayout.LayoutParams(0, wheelsH, weights[w] ?: 0.25f)) }
        frame.addView(wr, FrameLayout.LayoutParams(MATCH, wheelsH))
        val fadeH = (itemH * 1.3f).roundToInt()
        frame.addView(View(a).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(s.surfaceContainerLow, alpha(s.surfaceContainerLow, 0f))) }, FrameLayout.LayoutParams(MATCH, fadeH, Gravity.TOP))
        frame.addView(View(a).apply { background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(s.surfaceContainerLow, alpha(s.surfaceContainerLow, 0f))) }, FrameLayout.LayoutParams(MATCH, fadeH, Gravity.BOTTOM))
        col.addView(frame, LinearLayout.LayoutParams(MATCH, wheelsH).apply { topMargin = a.dp(12) })

        errorLine = a.text("", Ty.bodyMedium, s.error).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        col.addView(errorLine, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(12) })
        col.addView(PrimaryButton(a, s, Tx48.schedGo) { go() }, LinearLayout.LayoutParams(MATCH, a.dp(56)).apply { topMargin = a.dp(14) })
        content.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))

        val dayFmt = SimpleDateFormat("EEE d MMM", Locale.getDefault())
        for (i in 0..30) {
            val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, i) }
            days.add(c)
        }
        dayW.setItems(days.mapIndexed { i, c -> if (i == 0) Tx48.today else if (i == 1) Tx48.tomorrow else dayFmt.format(c.time) }, 0)
        val start = Calendar.getInstance().apply {
            add(Calendar.MINUTE, 10)
            val m = get(Calendar.MINUTE)
            add(Calendar.MINUTE, (5 - m % 5) % 5)
        }
        val dayIndex = days.indexOfFirst { it.get(Calendar.DAY_OF_YEAR) == start.get(Calendar.DAY_OF_YEAR) && it.get(Calendar.YEAR) == start.get(Calendar.YEAR) }.coerceAtLeast(0)
        dayW.setItems(dayW.items, dayIndex)
        if (h24) hourW.setItems((0..23).map { two(it) }, start.get(Calendar.HOUR_OF_DAY))
        else {
            hourW.setItems((1..12).map { it.toString() }, (start.get(Calendar.HOUR) + 11) % 12)
            val ap = DateFormatSymbols.getInstance(Locale.getDefault()).amPmStrings
            ampmW.setItems(listOf(ap[0], ap[1]), start.get(Calendar.AM_PM))
        }
        minW.setItems((0..59).map { two(it) }, start.get(Calendar.MINUTE))
        wheels.forEach { w -> w.onChange = { sync() } }
        sync()
    }

    private fun two(n: Int) = String.format(Locale.US, "%02d", n)

    private fun chosen(): Calendar {
        val c = Calendar.getInstance()
        val d = days.getOrElse(dayW.index) { days[0] }
        c.set(d.get(Calendar.YEAR), d.get(Calendar.MONTH), d.get(Calendar.DAY_OF_MONTH))
        val h = if (h24) hourW.index else (hourW.index + 1) % 12 + 12 * ampmW.index
        c.set(Calendar.HOUR_OF_DAY, h)
        c.set(Calendar.MINUTE, minW.index)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c
    }

    private fun sync() {
        val c = chosen()
        preview.text = Sched.whenText(a, c.timeInMillis)
        errorLine.visibility = View.GONE
    }

    private fun go() {
        val at = chosen().timeInMillis
        if (at < System.currentTimeMillis() + 60_000L) {
            errorLine.text = Tx35.schedTooSoon
            errorLine.visibility = View.VISIBLE
            return
        }
        close()
        done(at)
    }
}
