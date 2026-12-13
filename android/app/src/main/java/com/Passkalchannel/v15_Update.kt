// v15: only official, current copies of Passkal work. Every request says the app's version (X-App-Ver);
// when the server answers "update_required" (an old copy, or one that isn't from the official site),
// this shows one screen that can't be skipped: download the newest version from the official website.
package com.Passkalchannel

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper

object UpdateGate {
    const val SITE = "https://passkalcom.web.app/download"

    @Volatile private var code = -1L
    @Volatile var required = false
        private set
    private var top: java.lang.ref.WeakReference<Activity>? = null
    private var shown: AlertDialog? = null
    private val main = Handler(Looper.getMainLooper())

    /** This app's version number (versionCode), read once. */
    @Suppress("DEPRECATION")
    fun version(ctx: Context): Long {
        if (code >= 0) return code
        code = try {
            val p = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()
        } catch (e: Throwable) {
            0L
        }
        return code
    }

    /** A screen came to the front: remember it, and show the update screen if one is needed. */
    fun resumed(a: Activity) {
        top = java.lang.ref.WeakReference(a)
        if (a is BaseActivity) UpdateFlow.resumed(a)
        if (required) main.post { UpdateFlow.force(a) }
    }

    /** The server said this copy must be updated (any thread). */
    fun hit() {
        required = true
        main.post { UpdateFlow.force(top?.get()) }
    }

    private fun show(a: Activity) {
        if (a.isFinishing || (Build.VERSION.SDK_INT >= 17 && a.isDestroyed)) return
        if (shown?.isShowing == true && shown?.ownerActivity === a) return
        try {
            shown?.dismiss()
        } catch (e: Throwable) {
        }
        val d = AlertDialog.Builder(a)
            .setTitle(Tx6.updTitle)
            .setMessage(Tx6.updBody)
            .setCancelable(false)
            .setPositiveButton(Tx6.updDownload, null)
            .setNegativeButton(Tx6.updClose) { _, _ -> a.finishAffinity() }
            .create()
        d.setOwnerActivity(a)
        d.setOnShowListener {
            // Keep the screen open after "Download" (the app stays locked until it's updated).
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SITE)))
                } catch (e: Throwable) {
                    Watch.caught(e, "v15_Update.kt:open")
                }
            }
        }
        shown = d
        try {
            d.show()
        } catch (e: Throwable) {
            Watch.caught(e, "v15_Update.kt:show")
        }
    }
}
