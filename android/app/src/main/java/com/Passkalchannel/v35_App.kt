// v35: switches from the dashboard (files, photos & videos, voices, round videos) and maintenance.
// The server is the judge (it refuses switched-off uploads); the app only hides the buttons so nobody taps
// something that can't work. Maintenance: one calm page over the whole app with a button to the website; it goes
// away by itself as soon as the server is back.
package com.Passkalchannel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object Features {
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newSingleThreadExecutor()
    @Volatile private var flags = JSONObject()
    private var at = 0L
    private val listeners = ArrayList<java.lang.ref.WeakReference<() -> Unit>>()

    fun on(key: String): Boolean = flags.optBoolean(key, true)
    val files: Boolean get() = on("files")
    val media: Boolean get() = on("media")
    val voice: Boolean get() = on("voice")
    val round: Boolean get() = on("round")
    /** The new moving emoji (x264 and up): can be switched off from the dashboard. */
    val emoji2: Boolean get() = on("emoji2")

    fun listen(f: () -> Unit) {
        listeners.removeAll { it.get() == null }
        listeners.add(java.lang.ref.WeakReference(f))
    }

    private fun set(o: JSONObject, ctx: Context?) {
        val changed = o.toString() != flags.toString()
        flags = o
        ctx?.let { c -> c.getSharedPreferences("passkal_v35_features", Context.MODE_PRIVATE).edit().putString("f", o.toString()).apply() }
        if (changed) main.post { listeners.toList().forEach { it.get()?.invoke() } }
        if (!o.optBoolean("app", true)) main.post { Maintenance.on(o) } else main.post { Maintenance.off() }
    }

    /** At start (from the last answer kept on the phone), then from the server at most every 60 seconds. */
    fun refresh(ctx: Context, force: Boolean = false) {
        val app = ctx.applicationContext
        if (flags.length() == 0) {
            try { flags = JSONObject(app.getSharedPreferences("passkal_v35_features", Context.MODE_PRIVATE).getString("f", "{}") ?: "{}") } catch (e: Throwable) {}
        }
        if (!force && System.currentTimeMillis() - at < 60_000L) return
        at = System.currentTimeMillis()
        pool.execute {
            var c: HttpURLConnection? = null
            try {
                c = URL(Backend.API_BASE + "/v1/public/features").openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 10000
                c.useCaches = false
                if (c.responseCode == 200) {
                    val o = JSONObject(c.inputStream.use { it.readBytes().take(16 * 1024).toByteArray().toString(Charsets.UTF_8) })
                    set(o, app)
                }
            } catch (e: Throwable) {
            } finally {
                c?.disconnect()
            }
        }
    }

    /** An answer from any request: "feature_off" (a switch changed) or "maintenance". */
    fun fromError(ctx: Context, error: String?, json: JSONObject?) {
        when (error) {
            "feature_off" -> {
                val k = json?.optString("feature").orEmpty()
                if (k.isNotEmpty()) set(JSONObject(flags.toString()).put(k, false), ctx)
            }
            "maintenance" -> set(JSONObject(flags.toString()).put("app", false).put("note_ar", json?.optString("note_ar").orEmpty())
                .put("note_en", json?.optString("note_en").orEmpty()).put("site", json?.optString("site").orEmpty()), ctx)
        }
    }
}

object Maintenance {
    private val main = Handler(Looper.getMainLooper())
    private var info = JSONObject()
    @Volatile var active = false
        private set
    private var top: java.lang.ref.WeakReference<BaseActivity>? = null

    fun resumed(a: BaseActivity) {
        top = java.lang.ref.WeakReference(a)
        if (active) show(a) else hide(a)
        Features.refresh(a)
    }

    fun on(o: JSONObject) {
        info = o
        active = true
        top?.get()?.let { show(it) }
        main.removeCallbacks(poll)
        main.postDelayed(poll, 20_000L)
    }

    fun off() {
        if (!active) return
        active = false
        main.removeCallbacks(poll)
        top?.get()?.let { hide(it); Cloud.sync(it, force = true) }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (!active) return
            top?.get()?.let { Features.refresh(it, force = true) }
            main.postDelayed(this, 20_000L)
        }
    }

    private fun show(a: BaseActivity) {
        if (a.isFinishing) return
        val d = a.window?.decorView as? FrameLayout ?: return
        val old = d.findViewWithTag<View>(MaintenanceScreen.TAG) as? MaintenanceScreen
        if (old != null) { old.redraw(info); old.bringToFront(); return }
        Overlays.hideAll()
        d.addView(MaintenanceScreen(a, info), FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun hide(a: BaseActivity) {
        val d = a.window?.decorView as? FrameLayout ?: return
        val v = d.findViewWithTag<View>(MaintenanceScreen.TAG) ?: return
        v.animate().alpha(0f).setDuration(220).withEndAction { d.removeView(v); Overlays.restoreAll() }.start()
    }
}

class MaintenanceScreen(private val a: BaseActivity, o: JSONObject) : FrameLayout(a) {
    companion object { const val TAG = "passkal_maintenance_screen" }
    private val s = a.s
    private val note = a.text("", Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }
    private var site = "https://passkal.cc.cd"

    init {
        tag = TAG
        isClickable = true
        isFocusable = true
        setBackgroundColor(s.surface)
        val col = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(a.dp(32), a.dp(24), a.dp(32), a.dp(24)) }
        col.addView(BirdLogo(a), lp(a.dp(96), a.dp(96)))
        col.addView(a.text("Passkal", Ty.titleMedium, s.onSurfaceVariant, 1), lp(WRAP, WRAP).apply { topMargin = a.dp(18) })
        col.addView(a.text(Tx35.maintTitle, Ty.headlineSmall, s.onSurface, 3).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        col.addView(a.text(Tx35.maintBody, Ty.bodyLarge, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
        col.addView(note, lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
        val btn = TextView(a).apply {
            text = Tx35.maintOpenSite
            gravity = Gravity.CENTER
            style(Ty.labelLarge, s.onPrimary)
            background = ripple(s.onPrimary, rounded(s.primary, a.dpf(28f)), rounded(s.primary, a.dpf(28f)))
            isClickable = true
            setOnClickListener {
                try {
                    LockGate.expectExternal()
                    a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(site)))
                } catch (e: Throwable) {}
            }
        }
        col.addView(btn, lp(MATCH, a.dp(56)).apply { topMargin = a.dp(28) })
        addView(col, LayoutParams(MATCH, WRAP, Gravity.CENTER))
        // v44: the language switch (English <-> العربية), like on the sign-in screen, so the notice can be read.
        val other = if (Lang.isArabic(a)) "en" else "ar"
        val langButton = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rippleRound(s.onSurface, a.dpf(20f))
            setPadding(a.dp(12), 0, a.dp(16), 0)
            isClickable = true
            setOnClickListener {
                Lang.set(a, other)
                a.recreate()
            }
        }
        langButton.addView(a.icon(R.drawable.ic_language, s.onSurfaceVariant, 20))
        langButton.addView(a.text(if (other == "ar") Txt.languageArabic else Txt.languageEnglish, Ty.labelLarge, s.onSurfaceVariant, 1),
            lp(WRAP, WRAP).apply { marginStart = a.dp(8) })
        addView(langButton, LayoutParams(WRAP, a.dp(40), Gravity.TOP or Gravity.END).apply { topMargin = a.dp(40); marginEnd = a.dp(8) })
        redraw(o)
        alpha = 0f
        animate().alpha(1f).setDuration(260).start()
    }

    fun redraw(o: JSONObject) {
        val n = if (Lang.isArabic(a)) o.optString("note_ar") else o.optString("note_en")
        note.text = n
        note.visibility = if (n.isBlank()) View.GONE else View.VISIBLE
        o.optString("site").takeIf { it.startsWith("https://") }?.let { site = it }
    }
}
