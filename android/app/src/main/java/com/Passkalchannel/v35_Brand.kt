// v35: Passkal's mark, the origami bird. v36: shown still and calm (no gliding, no spring), as a classic logo.
package com.Passkalchannel

import android.content.Context
import android.widget.ImageView

class BirdLogo(ctx: Context, @Suppress("UNUSED_PARAMETER") glide: Boolean = false) : ImageView(ctx) {
    init {
        setImageResource(R.drawable.ic_passkal_logo)
        scaleType = ScaleType.FIT_CENTER
        contentDescription = "Passkal"
    }
}
