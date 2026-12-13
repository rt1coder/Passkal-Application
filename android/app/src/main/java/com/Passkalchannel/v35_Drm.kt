// v35: the phone's Widevine DRM id (it survives a reinstall and, on most phones, a factory reset), so a banned
// phone can't simply start over. The app only collects it: the raw id never leaves the phone, only a salted
// SHA-256 of it travels (header X-Dev-W, over HTTPS), and every decision (blocked or not, how many accounts) is
// made by the Passkal server. Read once, in the background; phones without Widevine just send nothing.
package com.Passkalchannel

import android.content.Context
import android.media.MediaDrm
import android.os.Build
import java.util.UUID

object DrmId {
    private val WIDEVINE = UUID(-0x121074568629b532L, -0x5c37d8232ae2de13L)
    private const val P = "passkal_v35_w"
    @Volatile private var cached: String? = null
    @Volatile private var started = false

    /** The hash for the header, or null while it isn't ready yet (never waits). */
    fun header(ctx: Context): String? {
        cached?.let { return it.ifEmpty { null } }
        val kept = ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getString("w", null)
        if (kept != null && kept.length == 64) { cached = kept; return kept }
        warm(ctx)
        return null
    }

    fun warm(ctx: Context) {
        if (started || cached != null) return
        started = true
        val app = ctx.applicationContext
        Thread {
            val v = read() ?: ""
            cached = v
            if (v.isNotEmpty()) app.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putString("w", v).apply()
        }.apply { isDaemon = true; name = "pk-w" }.start()
    }

    private fun read(): String? {
        var drm: MediaDrm? = null
        return try {
            if (!MediaDrm.isCryptoSchemeSupported(WIDEVINE)) return null
            drm = MediaDrm(WIDEVINE)
            val id = drm.getPropertyByteArray(MediaDrm.PROPERTY_DEVICE_UNIQUE_ID)
            if (id == null || id.size < 8) null else Hash6.sha256("passkal-w-v1|" + id.joinToString("") { "%02x".format(it) })
        } catch (e: Throwable) {
            null
        } finally {
            try {
                if (Build.VERSION.SDK_INT >= 28) drm?.close() else @Suppress("DEPRECATION") drm?.release()
            } catch (e: Throwable) {}
        }
    }
}
