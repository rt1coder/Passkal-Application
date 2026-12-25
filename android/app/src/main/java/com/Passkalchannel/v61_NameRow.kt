package com.Passkalchannel

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A name followed by its marks (verified badge, moving emoji): the marks keep their size and sit right after the name,
 * and the name takes whatever width is left and wraps onto more lines instead of pushing the marks off the screen.
 */
class NameRow(ctx: Context) : LinearLayout(ctx) {
    init {
        orientation = HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val name = if (childCount > 0) getChildAt(0) as? TextView else null
        if (name != null && mode != MeasureSpec.UNSPECIFIED) {
            val total = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            var marks = 0
            val loose = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            for (i in 1 until childCount) {
                val c = getChildAt(i)
                if (c.visibility == View.GONE) continue
                val lp = c.layoutParams as MarginLayoutParams
                val w = if (lp.width > 0) lp.width else run {
                    c.measure(loose, loose)
                    c.measuredWidth
                }
                marks += w + lp.marginStart + lp.marginEnd
            }
            val nlp = name.layoutParams as MarginLayoutParams
            val room = (total - marks - nlp.marginStart - nlp.marginEnd).coerceAtLeast(context.dp(48))
            if (name.maxWidth != room) name.maxWidth = room
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
