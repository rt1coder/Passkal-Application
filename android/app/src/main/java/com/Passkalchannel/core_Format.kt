// Dates and numbers formatted like Monogram (chat list time, bubble time, day chips).
package com.Passkalchannel

import android.content.Context
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Date / number formatting ported from Monogram (ChatTime.kt, DialogTime.kt). */
object Fmt {
    private fun cal(sec: Long) = Calendar.getInstance().apply { timeInMillis = sec * 1000L }

    private fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    private fun daysBetween(then: Long, now: Long): Int {
        val a = cal(then).apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }
        val b = cal(now).apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }
        return Math.round((b.timeInMillis - a.timeInMillis) / 86_400_000.0).toInt()
    }

    /** Chat list time: "HH:mm" today, "Yesterday", else "d MMM". */
    fun chatTime(sec: Long): String {
        val now = System.currentTimeMillis() / 1000L
        val then = cal(sec)
        return when (daysBetween(sec, now)) {
            0 -> String.format(Locale.getDefault(), "%02d:%02d", then.get(Calendar.HOUR_OF_DAY), then.get(Calendar.MINUTE))
            1 -> Str.yesterday
            else -> String.format(
                Locale.getDefault(), "%d %s",
                then.get(Calendar.DAY_OF_MONTH),
                then.getDisplayName(Calendar.MONTH, Calendar.SHORT, Locale.getDefault()).orEmpty(),
            )
        }
    }

    /** Bubble time: follows the phone's 24-hour setting. */
    fun messageTime(ctx: Context, sec: Long): String {
        val pattern = if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(sec * 1000L)).replace(' ', ' ')
    }

    /** Date separator text. */
    fun dayLabel(sec: Long): String {
        val now = System.currentTimeMillis() / 1000L
        val diff = daysBetween(sec, now)
        val loc = Locale.getDefault()
        return when {
            diff == 0 -> Str.today
            diff == 1 -> Str.yesterday
            diff in 2..6 -> SimpleDateFormat("EEEE", loc).format(Date(sec * 1000L))
            cal(sec).get(Calendar.YEAR) == cal(now).get(Calendar.YEAR) ->
                SimpleDateFormat("MMM d", loc).format(Date(sec * 1000L))
            else -> SimpleDateFormat("MMM d, yyyy", loc).format(Date(sec * 1000L))
        }
    }

    fun sameDay(a: Long, b: Long): Boolean = sameDay(cal(a), cal(b))

    fun count(n: Int): String = NumberFormat.getIntegerInstance().format(n)

    fun subscribers(n: Int): String = "${count(n)} ${Str.subscribersSuffix}"
}
