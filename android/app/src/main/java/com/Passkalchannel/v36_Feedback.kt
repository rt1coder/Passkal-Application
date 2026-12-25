// v36: "Send feedback": up to 600 characters and at most one picture, once every 3 days per account (the server
// decides; the screen only says "you sent feedback today"). And the crash card: when the app stops on an error,
// a small window says so and offers to start it again; the error's full report is sent to Passkal at once.
package com.Passkalchannel

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import org.json.JSONObject
import java.io.File
import java.util.Locale

class V36FeedbackActivity : V3Activity() {
    private lateinit var input: EditText
    private lateinit var count: android.widget.TextView
    private lateinit var picBox: FrameLayout
    private lateinit var sendBtn: android.widget.TextView
    private var picPath: String? = null
    private var sending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v45: feedback is sent from a signed-in account only (the server needs the account's sign-in).
        if (!Session.loggedIn(this)) {
            finish()
            return
        }
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(Tx35.fbTitle, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        root.addView(bar)
        val sc = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(dp(16), dp(8), dp(16), dp(24)) }
        col.addView(text(Tx35.fbIntro, Ty.bodyMedium, s.onSurfaceVariant), lp(MATCH, WRAP).apply { bottomMargin = dp(14) })
        val box = column().apply {
            background = rounded(s.surfaceContainerHigh, dpf(18f))
            setPadding(dp(14), dp(10), dp(14), dp(8))
        }
        input = EditText(this).apply {
            hint = Tx35.fbHint
            setHintTextColor(s.onSurfaceVariant)
            setTextColor(s.onSurface)
            textSize = 16f
            background = null
            minLines = 5
            gravity = Gravity.TOP or Gravity.START
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            filters = arrayOf(InputFilter.LengthFilter(600))
        }
        box.addView(input, lp(MATCH, WRAP))
        count = text("0 / 600", Ty.labelSmall, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
        box.addView(count, lp(WRAP, WRAP).apply { gravity = Gravity.END })
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) {
                count.text = String.format(Locale.US, "%d / 600", e?.length ?: 0)
                paintSend()
            }
        })
        col.addView(box, lp(MATCH, WRAP))
        // One picture at most (a screenshot of the problem, for example).
        picBox = FrameLayout(this)
        col.addView(picBox, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        drawPic()
        sendBtn = text(Tx35.fbSend, Ty.labelLarge, s.onPrimary, 1).apply {
            gravity = Gravity.CENTER
            minHeight = dp(52)
            background = ripple(Color.WHITE, rounded(s.primary, dpf(26f)), rounded(s.primary, dpf(26f)))
            isClickable = true
            setOnClickListener { send() }
        }
        col.addView(sendBtn, lp(MATCH, WRAP).apply { topMargin = dp(20) })
        sc.addView(col)
        root.addView(sc, lp(MATCH, 0, 1f))
        setScreen(root)
        paintSend()
        if (System.currentTimeMillis() - prefs().getLong("at", 0L) < 3 * 86400_000L) showSent()
    }

    private fun prefs() = getSharedPreferences("passkal_v36_fb_" + Session.key(this).take(16), MODE_PRIVATE)

    private fun paintSend() {
        if (!::sendBtn.isInitialized) return
        // v37: always clearly visible (white in the dark mode); an empty text just shows a short note.
        sendBtn.alpha = if (sending) 0.7f else 1f
    }

    private fun drawPic() {
        picBox.removeAllViews()
        val p = picPath
        if (p == null) {
            val add = row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(16), dp(10))
                background = ripple(s.onSurface, null, rounded(s.surfaceContainerHigh, dpf(16f)))
                isClickable = true
                setOnClickListener { pick() }
            }
            add.addView(IconBox.make(this, s, R.drawable.ic_image, s.primary, IconBox.ROW, IconBox.ICON))
            add.addView(text(Tx35.fbAddPic, Ty.bodyLarge, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = dp(12) })
            picBox.addView(add, FrameLayout.LayoutParams(MATCH, WRAP))
            return
        }
        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(Color.BLACK, dpf(16f))
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        Images.load(p, dp(240))?.let { iv.setImageBitmap(it) }
        picBox.addView(iv, FrameLayout.LayoutParams(dp(150), dp(150)))
        picBox.addView(FrameLayout(this).apply {
            background = oval(0x99000000.toInt())
            isClickable = true
            setOnClickListener { picPath = null; drawPic() }
            addView(icon(R.drawable.ic_close, Color.WHITE, 18), flp(dp(18), dp(18), Gravity.CENTER))
        }, FrameLayout.LayoutParams(dp(30), dp(30)).apply { leftMargin = dp(114); topMargin = dp(6) })
    }

    private fun pick() {
        LockGate.expectExternal()
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        launch(i) { code, data ->
            val u: Uri = data?.data ?: return@launch
            if (code != Activity.RESULT_OK) return@launch
            val app = applicationContext
            Thread {
                val path = SafeImages.import(app, u)
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    if (path == null) return@runOnUiThread errorNote(Tx35.dmPhotoBad)
                    picPath = path
                    drawPic()
                }
            }.start()
        }
    }

    private fun showSent() {
        sending = true
        input.isEnabled = false
        sendBtn.text = Tx35.fbAlready
        sendBtn.alpha = 0.45f
    }

    private fun send() {
        val text = input.text.toString().trim()
        if (sending) return
        if (text.isEmpty()) return errorNote(Tx35.fbEmpty)
        sending = true
        paintSend()
        hideKeyboard()
        val go = { photo: String? ->
            val b = JSONObject().put("text", text).put("ver", appVersion()).put("device", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
            if (photo != null) b.put("photo", photo)
            Api.call(this, "POST", "/v1/feedback/send", b) { r ->
                if (isFinishing) return@call
                sending = false
                if (r.ok) {
                    prefs().edit().putLong("at", System.currentTimeMillis()).apply()
                    note(Tx35.fbThanks)
                    finish()
                } else if (r.error == "feedback_wait") {
                    prefs().edit().putLong("at", System.currentTimeMillis()).apply()
                    errorNote(Tx35.fbAlready)
                    showSent()
                } else {
                    paintSend()
                    errorNote(Cloud.message(r.error ?: "network"))
                }
            }
        }
        val p = picPath
        if (p == null) return go(null)
        Transfer.upload(applicationContext, File(p), "photo", "photo.jpg", "image/jpeg") { up ->
            if (isFinishing) return@upload
            if (!up.ok) {
                sending = false
                paintSend()
                return@upload errorNote(Cloud.message(up.error))
            }
            go(up.id)
        }
    }

    private fun appVersion(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Throwable) {
        ""
    }
}

/**
 * Shown in its own small process right after the app stopped on an error: "something went wrong", with
 * "Restart the app". The report was already written and is sent now (and again on the next start if needed).
 */
class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Watch.sendPending(this)
        val s = Mg.of(this)
        val root = FrameLayout(this).apply { setBackgroundColor(0x99000000.toInt()) }
        val card = column().apply {
            background = rounded(s.surfaceContainerHigh, dpf(28f))
            setPadding(dp(24), dp(24), dp(24), dp(16))
        }
        card.addView(IconBox.make(this, s, R.drawable.ic_build, s.error, 52, 28))
        card.addView(text(Tx35.crashTitle, Ty.headlineSmall, s.onSurface), lp(MATCH, WRAP).apply { topMargin = dp(16) })
        card.addView(text(Tx35.crashBody, Ty.bodyMedium, s.onSurfaceVariant), lp(MATCH, WRAP).apply { topMargin = dp(10) })
        val buttons = row().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        buttons.addView(textButton(Tx35.crashClose, s) { finishAndRemoveTask() })
        buttons.addView(text(Tx35.crashRestart, Ty.labelLarge, s.onPrimary, 1).apply {
            gravity = Gravity.CENTER
            setPadding(dp(20), 0, dp(20), 0)
            minHeight = dp(40)
            background = ripple(Color.WHITE, rounded(s.primary, dpf(20f)), rounded(s.primary, dpf(20f)))
            isClickable = true
            setOnClickListener {
                startActivity(Intent(this@CrashActivity, StartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }, lp(WRAP, dp(40)).apply { marginStart = dp(8) })
        card.addView(buttons, lp(MATCH, WRAP).apply { topMargin = dp(22) })
        root.addView(card, FrameLayout.LayoutParams(minOf(dp(420), resources.displayMetrics.widthPixels - dp(48)), WRAP, Gravity.CENTER))
        setContentView(root)
    }
}
