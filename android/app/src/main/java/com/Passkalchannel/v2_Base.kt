// Base for every v2 screen: language (Arabic = right-to-left), Monogram colours, a host layer for
// snackbars, simple result callbacks, the photo permission and small helpers (copy, restart).
package com.Passkalchannel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

open class BaseActivity : AppCompatActivity() {
    lateinit var s: Mg
    lateinit var host: FrameLayout
    private val pending = HashMap<Int, (Int, Intent?) -> Unit>()
    private var nextCode = 1200
    private var permissionDone: ((Boolean) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        Watch.install(this)
        UpdateFlow.cleanInstalled(this)
        PkSpanCtx.init(this)
        // Language + right-to-left for Arabic, set on this screen's own resources. The screen size
        // and density stay exactly as the phone has them (a wrapped context made everything tiny).
        Lang.apply(this)
        TextPrefs.load(this)
        textSeen = TextPrefs.version
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        Lang.ensure(this)
        s = Mg.of(this)
        window.setBackgroundDrawable(ColorDrawable(s.surface))
    }

    /** Text size / font changed in settings since this screen was built: build it again. */
    var textSeen = 0

    override fun onResume() {
        super.onResume()
        if (textSeen != TextPrefs.version) {
            textSeen = TextPrefs.version
            recreate()
            return
        }
        UpdateGate.resumed(this)
        Maintenance.resumed(this)
        LockGate.resumed(this)
    }

    override fun onStart() {
        super.onStart()
        LockGate.started()
        Pulse.screenStarted(this)
    }

    override fun onStop() {
        super.onStop()
        LockGate.stopped(this)
        Pulse.screenStopped()
    }

    /** Back while the lock screen is up: the app goes to the background, nothing opens. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP && LockGate.back(this)) return true
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK && LockGate.locked && LockState.on(this) && window?.decorView?.findViewWithTag<View>(LockScreen.TAG) != null) return true
        return super.dispatchKeyEvent(event)
    }

    /** Shows [content] inside a FrameLayout so snackbars and overlays can sit on top of it. */
    fun setScreen(content: View, status: Int = s.surface, nav: Int = s.surface) {
        host = FrameLayout(this)
        host.addView(content, flp(MATCH, MATCH))
        setContentView(host)
        systemBars(s, status, nav)
    }

    /** Material 3 snackbar from the bottom. */
    fun snack(text: String) {
        if (::host.isInitialized) MgSnackbar.show(host, s, text) else Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    /** startActivityForResult with a lambda. */
    @Suppress("DEPRECATION")
    fun launch(intent: Intent, onResult: (resultCode: Int, data: Intent?) -> Unit) {
        val code = nextCode++
        pending[code] = onResult
        LockGate.expectExternal()
        try {
            startActivityForResult(intent, code)
        } catch (e: Throwable) { Watch.caught(e, "v2_Base.kt:58");
            pending.remove(code)
            snack(e.message ?: Txt.cantOpenPhoto)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        pending.remove(requestCode)?.invoke(resultCode, data)
    }

    /* ---------- photos permission (Android 13+: READ_MEDIA_IMAGES, 14+: also partial access) ---------- */

    private fun photoPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf("android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
        Build.VERSION.SDK_INT >= 33 -> arrayOf("android.permission.READ_MEDIA_IMAGES")
        else -> arrayOf("android.permission.READ_EXTERNAL_STORAGE")
    }

    fun hasPhotoPermission(): Boolean {
        if (Build.VERSION.SDK_INT < 23) return true
        return photoPermissions().any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    fun withPhotoPermission(done: (Boolean) -> Unit) {
        if (hasPhotoPermission()) {
            done(true)
            return
        }
        permissionDone = done
        if (Build.VERSION.SDK_INT >= 23) requestPermissions(photoPermissions(), 1199)
    }

    private var otherDone: ((Boolean) -> Unit)? = null

    /** Any other runtime permission (e.g. saving to the gallery on Android 9 and older). */
    fun withPermission(permission: String, done: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < 23 || checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            done(true)
            return
        }
        otherDone = done
        requestPermissions(arrayOf(permission), 1198)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1198) {
            val cb = otherDone
            otherDone = null
            cb?.invoke(grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED)
        }
        if (requestCode == 1199) {
            val cb = permissionDone
            permissionDone = null
            cb?.invoke(hasPhotoPermission())
        }
    }

    /* ---------- helpers ---------- */

    fun copyText(value: String, message: String = Txt.copied, sensitive: Boolean = false) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("text", value)
        if (sensitive && Build.VERSION.SDK_INT >= 24) {
            clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        }
        cm.setPrimaryClip(clip)
        snack(message)
    }

    /**
     * v35: one screen per tap. The same screen with the same data asked twice within a moment (a double tap,
     * a slow phone) opens once: no two comment pages, no doubled requests to the server.
     */
    override fun startActivity(intent: Intent?, options: Bundle?) {
        val c = intent?.component
        if (c != null) {
            @Suppress("DEPRECATION")
            val extras = intent.extras?.let { b -> b.keySet().sorted().joinToString(",") { k -> k + "=" + b.get(k) } }.orEmpty()
            if (!Once.ok("start:" + c.className + "|" + intent.action + "|" + extras, 700)) return
        }
        super.startActivity(intent, options)
    }

    fun open(cls: Class<*>, id: Long? = null) {
        val i = Intent(this, cls)
        if (id != null) i.putExtra("id", id)
        startActivity(i)
    }

    fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        currentFocus?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
    }

    /** After a language change: rebuild the app from the home screen (optionally reopening [then]). */
    fun restartApp(then: Class<*>? = null) {
        val home = Intent(this, V2HomeActivity::class.java)
        home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (then == null) {
            startActivity(home)
        } else {
            startActivities(arrayOf(home, Intent(this, then)))
        }
        finish()
    }

    val rtl: Boolean get() = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
}
