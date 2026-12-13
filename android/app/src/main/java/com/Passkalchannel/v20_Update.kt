package com.Passkalchannel

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors

class AppRelease(
    val code: Long,
    val name: String,
    val size: Long,
    val sha256: String,
    val sig: String,
    val notes: String,
    val min: Long,
    val url: String,
    val siteOn: Boolean,
    val gp: String,
    val ag: String,
    val agree: Boolean?,
) {
    companion object {
        fun from(o: JSONObject): AppRelease? {
            if (o.optBoolean("none")) return null
            val code = o.optLong("code")
            if (code <= 0) return null
            val links = o.optJSONObject("links") ?: JSONObject()
            return AppRelease(code, o.optString("name"), o.optLong("size"), o.optString("sha256").lowercase(Locale.US), o.optString("sig").lowercase(Locale.US),
                o.optString("notes"), o.optLong("min"), o.optString("url"), o.optBoolean("site_on", true), links.optString("gp"), links.optString("ag"),
                if (o.has("agree") && !o.isNull("agree")) o.optBoolean("agree") else null)
        }
    }
}

object AppSeal {
    @Volatile var broken = false
        private set

    fun check(ctx: Context) {
        val sig = DeviceSig.appSignature(ctx).lowercase(Locale.US)
        val code = UpdateGate.version(ctx)
        if (sig.isEmpty()) return
        val raw = Vault.get(ctx, "app_seal")
        if (raw == null) {
            Vault.put(ctx, "app_seal", JSONObject().put("s", sig).put("c", code).toString())
            return
        }
        val o = try { JSONObject(raw) } catch (e: Throwable) { JSONObject() }
        val was = o.optString("s")
        if (was.isNotEmpty() && was != sig) {
            broken = true
            return
        }
        if (o.optLong("c") != code) Vault.put(ctx, "app_seal", JSONObject().put("s", sig).put("c", code).toString())
    }

    fun againstServer(ctx: Context, rel: AppRelease) {
        val sig = DeviceSig.appSignature(ctx).lowercase(Locale.US)
        if (rel.sig.isNotEmpty() && sig.isNotEmpty() && rel.sig != sig && rel.code <= UpdateGate.version(ctx)) broken = true
    }
}

object UpdateFlow {
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newSingleThreadExecutor()
    @Volatile var rel: AppRelease? = null
        private set
    private var checkedAt = 0L
    private var forced = false
    private var dismissedCode = 0L
    private var top: java.lang.ref.WeakReference<BaseActivity>? = null
    @Volatile var downloading = false
        private set
    @Volatile var progress = 0f
        private set
    @Volatile var got = 0L
        private set
    private val listeners = ArrayList<java.lang.ref.WeakReference<() -> Unit>>()
    private var sealed = false

    fun listen(f: () -> Unit) {
        listeners.removeAll { it.get() == null }
        listeners.add(java.lang.ref.WeakReference(f))
    }

    private fun emit() = main.post { listeners.toList().forEach { it.get()?.invoke() } }

    fun resumed(a: BaseActivity) {
        top = java.lang.ref.WeakReference(a)
        if (!sealed) {
            sealed = true
            AppSeal.check(a.applicationContext)
        }
        if (AppSeal.broken) forced = true
        if (forced) show(a)
        AppAttest.soon(a)
        if (System.currentTimeMillis() - checkedAt > 30 * 60_000L) check(a)
        else maybeShow(a)
        main.post { a.window?.decorView?.findViewWithTag<View>(UpdateScreen.TAG)?.bringToFront() }
    }

    @Volatile private var seenLatest = 0L

    /** The server says a newer version exists (every answer carries it): check now, once per version. */
    fun newer(code: Long) {
        if (code <= seenLatest) return
        seenLatest = code
        main.post { top?.get()?.let { check(it) } }
    }

    fun force(a: Activity? = null) {
        forced = true
        val t = (a as? BaseActivity) ?: top?.get() ?: return
        main.post { show(t) }
        check(t)
    }

    private fun maybeShow(a: BaseActivity) {
        val r = rel ?: return
        if (r.code <= UpdateGate.version(a)) return
        if (forced || UpdateGate.version(a) < r.min) return show(a)
        if (dismissedCode == r.code) return
        show(a)
    }

    fun mandatory(ctx: Context): Boolean {
        val r = rel
        // Every newer version is required (no "later").
        return forced || AppSeal.broken || (r != null && UpdateGate.version(ctx) < r.code)
    }

    fun check(a: BaseActivity) {
        checkedAt = System.currentTimeMillis()
        val app = a.applicationContext
        pool.execute {
            val r = fetch()
            main.post {
                if (r != null) {
                    rel = r
                    AppSeal.againstServer(app, r)
                    if (AppSeal.broken) forced = true
                    if (isReady(app, r)) progress = 1f
                    emit()
                }
                top?.get()?.let { maybeShow(it) }
            }
        }
    }

    private fun fetch(): AppRelease? {
        var c: HttpURLConnection? = null
        return try {
            c = URL(Backend.API_BASE + "/v1/public/app").openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.useCaches = false
            if (c.responseCode != 200) return null
            AppRelease.from(JSONObject(c.inputStream.use { it.readBytes().take(64 * 1024).toByteArray().toString(Charsets.UTF_8) }))
        } catch (e: Throwable) {
            null
        } finally {
            c?.disconnect()
        }
    }

    private fun show(a: BaseActivity) {
        if (a.isFinishing) return
        val d = a.window?.decorView as? FrameLayout ?: return
        val old = d.findViewWithTag<View>(UpdateScreen.TAG)
        if (old != null) {
            (old as? UpdateScreen)?.redraw()
            old.bringToFront()
            return
        }
        d.addView(UpdateScreen(a), FrameLayout.LayoutParams(MATCH, MATCH))
    }

    fun later(a: BaseActivity) {
        // Updates are always required now; nothing to put off.
        return
        dismissedCode = rel?.code ?: 0L
        val d = a.window?.decorView as? FrameLayout ?: return
        val v = d.findViewWithTag<View>(UpdateScreen.TAG) ?: return
        v.animate().alpha(0f).translationY(a.dpf(30f)).setDuration(220).withEndAction { d.removeView(v) }.start()
    }

    @Volatile private var cleaned = false

    /**
     * Once per app start: update files (finished or half-downloaded) for this version or older are
     * deleted. After an update installs, its ~30 MB file is no longer needed.
     */
    fun cleanInstalled(ctx: Context) {
        if (cleaned) return
        cleaned = true
        val app = ctx.applicationContext
        Thread {
            try {
                val have = UpdateGate.version(app)
                File(app.filesDir, "files").listFiles()?.forEach { f ->
                    val code = Regex("^passkal_update_(\\d+)\\.apk(\\.part)?$").find(f.name)?.groupValues?.get(1)?.toIntOrNull() ?: return@forEach
                    if (code <= have) f.delete()
                }
            } catch (e: Throwable) {
            }
        }.start()
    }

    fun file(ctx: Context, r: AppRelease): File = File(File(ctx.filesDir, "files").apply { mkdirs() }, "passkal_update_${r.code}.apk")

    fun isReady(ctx: Context, r: AppRelease): Boolean {
        val f = file(ctx, r)
        if (!f.exists() || f.length() != r.size) return false
        val ok = ctx.getSharedPreferences("passkal_v20_update", Context.MODE_PRIVATE).getString("ok", "") == r.sha256
        return ok
    }

    enum class Store { SITE, GP, AG, NONE }

    fun target(ctx: Context, r: AppRelease): Store {
        val installer = try {
            if (Build.VERSION.SDK_INT >= 30) ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName
            else @Suppress("DEPRECATION") ctx.packageManager.getInstallerPackageName(ctx.packageName)
        } catch (e: Throwable) { null }
        if (installer == "com.android.vending" && r.gp.isNotEmpty()) return Store.GP
        if (installer == "com.huawei.appmarket" && r.ag.isNotEmpty()) return Store.AG
        if (r.siteOn && r.url.isNotEmpty()) return Store.SITE
        if (r.gp.isNotEmpty()) return Store.GP
        if (r.ag.isNotEmpty()) return Store.AG
        return Store.NONE
    }

    fun openStore(a: BaseActivity, link: String) {
        try {
            a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Throwable) {
            a.toastNote(Tx6.errGeneric, true)
        }
    }

    fun download(ctx: Context, done: (String?) -> Unit) {
        val r = rel ?: return done("none")
        if (downloading) return
        if (isReady(ctx, r)) {
            progress = 1f
            emit()
            return done(null)
        }
        if (r.agree == false) return done("mismatch")
        downloading = true
        val app = ctx.applicationContext
        pool.execute {
            var err: String? = null
            var tries = 0
            while (true) {
                err = once(app, r)
                if (err == null || err == "verify" || tries >= 8) break
                tries++
                emit()
                Thread.sleep(minOf(30_000L, 1500L * tries * tries))
            }
            downloading = false
            main.post {
                emit()
                done(err)
            }
        }
    }

    private fun once(app: Context, r: AppRelease): String? {
        val f = file(app, r)
        val part = File(f.parentFile, f.name + ".part")
        f.parentFile?.listFiles()?.forEach { if (it.name.startsWith("passkal_update_") && it.name != f.name && it.name != part.name) it.delete() }
        if (f.exists() && f.length() == r.size && verify(app, f, r)) return null
        f.delete()
        var c: HttpURLConnection? = null
        return try {
            val from = if (part.exists()) part.length() else 0L
            if (from > r.size) part.delete()
            c = URL(Backend.API_BASE + "/dl/passkal.apk").openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.useCaches = false
            if (from in 1 until r.size) {
                c.setRequestProperty("Range", "bytes=$from-")
                c.setRequestProperty("If-Range", "\"${r.sha256}\"")
            }
            val code = c.responseCode
            if (code == 410) return "site_off"
            val append = code == 206
            if (code != 200 && code != 206) return "network"
            var have = if (append) from else 0L
            FileOutputStream(part, append).use { out ->
                c.inputStream.use { inp ->
                    val buf = ByteArray(64 * 1024)
                    var last = 0L
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        have += n
                        if (have > r.size) throw IllegalStateException("too big")
                        val now = System.currentTimeMillis()
                        if (now - last > 120) {
                            last = now
                            got = have
                            progress = (have.toFloat() / r.size).coerceIn(0f, 0.99f)
                            emit()
                        }
                    }
                }
            }
            if (part.length() != r.size) return "network"
            progress = 0.995f
            emit()
            if (!verify(app, part, r)) {
                part.delete()
                got = 0L
                progress = 0f
                return "verify"
            }
            if (!part.renameTo(f)) return "network"
            app.getSharedPreferences("passkal_v20_update", Context.MODE_PRIVATE).edit().putString("ok", r.sha256).apply()
            got = r.size
            progress = 1f
            null
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Update.kt:download")
            "network"
        } finally {
            c?.disconnect()
        }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(f, "r").use { raf ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = raf.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun verify(ctx: Context, f: File, r: AppRelease): Boolean {
        if (sha256(f) != r.sha256) return false
        val pm = ctx.packageManager
        val info: PackageInfo = (if (Build.VERSION.SDK_INT >= 28) pm.getPackageArchiveInfo(f.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
        else pm.getPackageArchiveInfo(f.absolutePath, PackageManager.GET_SIGNATURES)) ?: return false
        if (info.packageName != ctx.packageName) return false
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (code != r.code) return false
        // Some Android versions give no signer for a file that isn't installed yet. Then the old way is asked;
        // if that is empty too, the SHA-256 from the server (checked above) is the proof, and Android itself
        // refuses to install over this app anything not signed with the same key.
        var certs = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners?.map { it.toByteArray() } else info.signatures?.map { it.toByteArray() }
        if (certs.isNullOrEmpty() && Build.VERSION.SDK_INT >= 28) {
            certs = pm.getPackageArchiveInfo(f.absolutePath, PackageManager.GET_SIGNATURES)?.signatures?.map { it.toByteArray() }
        }
        val sig = certs?.firstOrNull()?.let { Hash6.sha256(it) }?.lowercase(Locale.US)
        if (sig == null) {
            Watch.warn("update_no_signer", "sdk ${Build.VERSION.SDK_INT}: archive gave no signer, sha256 matched")
            return true
        }
        if (r.sig.isNotEmpty() && sig != r.sig) return false
        return true
    }

    fun install(a: BaseActivity) {
        val r = rel ?: return
        val f = file(a, r)
        if (!isReady(a, r)) return
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            a.toastNote(Tx6.updAllow)
            LockGate.expectExternal()
            try {
                a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName)))
            } catch (e: Throwable) {
                a.toastNote(Tx6.errGeneric, true)
            }
            return
        }
        try {
            LockGate.expectExternal()
            val uri = Uri.parse("content://" + a.packageName + ".passkal.files/" + f.name)
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            a.startActivity(i)
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Update.kt:install")
            a.toastNote(Tx6.errGeneric, true)
        }
    }
}

class UpdateGlow(ctx: Context, private val s: Mg) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        p.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), alpha(s.primary, 0.32f), alpha(s.tertiary, 0.18f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
    }
}

class UpdateBar(ctx: Context, private val s: Mg) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    var value = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        r.set(0f, 0f, width.toFloat(), h)
        p.shader = null
        p.color = alpha(s.onSurface, 0.12f)
        c.drawRoundRect(r, h / 2, h / 2, p)
        if (value <= 0f) return
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        val w = width * value
        if (rtl) r.set(width - w, 0f, width.toFloat(), h) else r.set(0f, 0f, w, h)
        p.shader = LinearGradient(r.left, 0f, r.right, 0f, s.primary, s.tertiary, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, h / 2, h / 2, p)
    }
}

class UpdateScreen(private val a: BaseActivity) : FrameLayout(a) {
    companion object { const val TAG = "passkal_update_screen" }
    private val s = a.s
    private val title = a.text("", Ty.headlineSmall, s.onSurface, 2).apply { gravity = Gravity.CENTER }
    private val ver = a.text("", Ty.labelLarge, s.primary, 1).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR }
    private val notes = a.text("", Ty.bodyMedium, s.onSurface).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
    private val notesCard = a.column()
    private val bar = UpdateBar(a, s)
    private val info = a.text("", Ty.labelMedium, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
    private val red = a.text("", Ty.bodyMedium, s.error, 3).apply { gravity = Gravity.CENTER; visibility = View.GONE }
    private val mainBtn = TextView(a)
    private val laterBtn = a.text(Tx6.updLater, Ty.labelLarge, s.onSurfaceVariant, 1).apply { gravity = Gravity.CENTER }
    private val listener: () -> Unit = { redraw() }

    init {
        tag = TAG
        isClickable = true
        isFocusable = true
        setBackgroundColor(s.surface)
        addView(UpdateGlow(a, s), LayoutParams(MATCH, a.dp(320)))
        val col = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(a.dp(28), a.dp(24), a.dp(28), a.dp(24)) }
        val badge = FrameLayout(a).apply { background = oval(s.primary); elevation = a.dpf(8f) }
        badge.addView(SvgIcon(a, Icons20.DOWNLOAD, s.onPrimary), LayoutParams(a.dp(40), a.dp(40), Gravity.CENTER))
        col.addView(badge, lp(a.dp(84), a.dp(84)))
        col.addView(a.text("Passkal", Ty.titleMedium, s.onSurfaceVariant, 1), lp(WRAP, WRAP).apply { topMargin = a.dp(16) })
        col.addView(title, lp(MATCH, WRAP).apply { topMargin = a.dp(6) })
        col.addView(ver, lp(MATCH, WRAP).apply { topMargin = a.dp(6) })
        notesCard.background = rounded(s.surfaceContainerHigh, a.dpf(20f))
        notesCard.setPadding(a.dp(18), a.dp(14), a.dp(18), a.dp(14))
        notesCard.addView(a.text(Tx6.updNotes, Ty.titleSmall, s.onSurface, 1))
        notesCard.addView(notes, lp(MATCH, WRAP).apply { topMargin = a.dp(6) })
        col.addView(notesCard, lp(MATCH, WRAP).apply { topMargin = a.dp(22) })
        col.addView(bar, lp(MATCH, a.dp(8)).apply { topMargin = a.dp(26) })
        col.addView(info, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        col.addView(red, lp(MATCH, WRAP).apply { topMargin = a.dp(10) })
        mainBtn.gravity = Gravity.CENTER
        mainBtn.style(Ty.labelLarge, s.onPrimary)
        mainBtn.isClickable = true
        mainBtn.setOnClickListener { act() }
        col.addView(mainBtn, lp(MATCH, a.dp(56)).apply { topMargin = a.dp(18) })
        laterBtn.isClickable = true
        laterBtn.background = rippleRound(s.onSurface, a.dpf(20f))
        laterBtn.setOnClickListener { UpdateFlow.later(a) }
        col.addView(laterBtn, lp(MATCH, a.dp(48)).apply { topMargin = a.dp(6) })
        val sc = android.widget.ScrollView(a).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        val holder = FrameLayout(a)
        holder.addView(col, LayoutParams(MATCH, WRAP, Gravity.CENTER))
        sc.addView(holder, LayoutParams(MATCH, MATCH))
        addView(sc, LayoutParams(MATCH, MATCH))
        alpha = 0f
        translationY = a.dpf(24f)
        animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        badge.scaleX = 0.5f
        badge.scaleY = 0.5f
        badge.animate().scaleX(1f).scaleY(1f).setStartDelay(120).setDuration(420).setInterpolator(OvershootInterpolator(2.2f)).start()
        redraw()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        UpdateFlow.listen(listener)
    }

    fun redraw() {
        val r = UpdateFlow.rel
        val mandatory = UpdateFlow.mandatory(a)
        title.text = Tx6.updHeadline
        ver.text = if (r != null) "v" + r.name else ""
        val n = r?.notes.orEmpty()
        notes.text = n.ifEmpty { Tx6.updNotesNone }
        // No "later" at all: every update must be installed to keep using the app.
        laterBtn.visibility = View.GONE
        red.visibility = if (AppSeal.broken) View.VISIBLE else View.GONE
        red.text = Tx6.updSomething
        if (r == null) {
            bar.visibility = View.GONE
            info.text = ""
            paintButton(Tx6.updChecking, false)
            return
        }
        val ready = UpdateFlow.isReady(a, r)
        val store = UpdateFlow.target(a, r)
        bar.visibility = if (store == UpdateFlow.Store.SITE) View.VISIBLE else View.GONE
        bar.value = if (ready) 1f else UpdateFlow.progress
        info.text = if (store != UpdateFlow.Store.SITE) "" else String.format(Locale.US, "%.1f / %.1f MB", (if (ready) r.size else UpdateFlow.got) / 1048576f, r.size / 1048576f)
        when {
            store == UpdateFlow.Store.GP -> paintButton(Tx6.updOpenGp, true)
            store == UpdateFlow.Store.AG -> paintButton(Tx6.updOpenAg, true)
            store == UpdateFlow.Store.NONE -> paintButton(Tx6.updChecking, false)
            ready -> paintButton(Tx6.updInstall, true)
            UpdateFlow.downloading && UpdateFlow.progress >= 0.99f -> paintButton(Tx6.updVerifying, false)
            UpdateFlow.downloading -> paintButton(Tx6.updDownloading + "  " + (UpdateFlow.progress * 100).toInt() + "%", false)
            // Stopped part way (network, or the file failed the check): the button works again.
            else -> paintButton(Tx6.updDownload2, true)
        }
    }

    private fun paintButton(t: String, on: Boolean) {
        mainBtn.text = t
        mainBtn.background = rippleRound(s.onPrimary, a.dpf(28f), if (on) s.primary else alpha(s.primary, 0.45f))
        mainBtn.isEnabled = on
    }

    private fun act() {
        val r = UpdateFlow.rel ?: return
        when (UpdateFlow.target(a, r)) {
            UpdateFlow.Store.GP -> return UpdateFlow.openStore(a, r.gp)
            UpdateFlow.Store.AG -> return UpdateFlow.openStore(a, r.ag)
            UpdateFlow.Store.NONE -> return
            UpdateFlow.Store.SITE -> {}
        }
        if (UpdateFlow.isReady(a, r)) {
            mainBtn.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).withEndAction { mainBtn.animate().scaleX(1f).scaleY(1f).setDuration(140).start() }.start()
            return UpdateFlow.install(a)
        }
        UpdateFlow.download(a) { err ->
            redraw()
            when (err) {
                null -> UpdateFlow.install(a)
                "site_off" -> UpdateFlow.check(a)
                else -> {
                    red.visibility = View.VISIBLE
                    red.text = Tx6.updSomething
                }
            }
        }
        redraw()
    }
}

fun BaseActivity.toastNote(text: String, error: Boolean = false) {
    val v3 = this as? V3Activity
    if (v3 != null) {
        if (error) v3.errorNote(text) else v3.note(text)
    } else android.widget.Toast.makeText(this, text, if (error) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT).show()
}
