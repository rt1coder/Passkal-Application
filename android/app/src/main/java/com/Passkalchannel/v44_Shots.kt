// v44: "Block screenshots" in settings. On (the default): no screenshots or screen recording anywhere
// in the app, the 2F lock screen included. Off: allowed, except in private channels, which always block them.
package com.Passkalchannel

import android.app.Activity
import android.content.Context

object ShotGuard {
    private const val KEY = "v44_block_shots"
    @Volatile private var cached: Boolean? = null

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("passkal_v44", Context.MODE_PRIVATE)

    fun all(ctx: Context): Boolean = cached ?: prefs(ctx).getBoolean(KEY, true).also { cached = it }

    fun setAll(act: Activity, on: Boolean) {
        cached = on
        prefs(act).edit().putBoolean(KEY, on).apply()
        Secure6.apply(act)
    }
}
