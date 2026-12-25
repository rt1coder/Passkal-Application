package com.Passkalchannel

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.FrameLayout

class StartActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var gone = false

    override fun onCreate(savedInstanceState: Bundle?) {
        Watch.install(this)
        super.onCreate(savedInstanceState)
        // v35: the DRM id's hash is read in the background now, ready before an account is made or opened.
        DrmId.warm(this)
        val loggedIn = Session.loggedIn(this)
        val next = if (loggedIn) V3HomeActivity::class.java else V3LoginActivity::class.java
        val go = Intent(this, next)
        // A tapped notification: Home opens that channel.
        val c = Push12.openFrom(intent)
        if (c > 0 && loggedIn) go.putExtra(Push12.EXTRA_OPEN, c)
        if (!loggedIn || c > 0 || !Backend.REMOTE) return open(go)
        // v36: up to 2 seconds on a calm start screen while everything comes down at once in the background
        // (your channels' posts, their pictures and newest comments, messages, stories), so every channel opens
        // at once with no loading. Ready sooner = opens sooner; no internet = opens at once.
        val s = Mg.of(this)
        val root = FrameLayout(this).apply { setBackgroundColor(s.surface) }
        root.addView(BirdLogo(this), FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER))
        setContentView(root)
        val app = applicationContext
        // v46: this screen isn't a BaseActivity, so the app's context wasn't set yet: without it the first sync
        // below couldn't keep each channel's story time (the stories row then stayed empty).
        if (PkSpanCtx.app == null) PkSpanCtx.app = app
        Demo.load(app)
        main.postDelayed({ open(go) }, 2000)
        Prefetch.afterAll { main.post { open(go) } }
        Warm.start(app)
        Cloud.sync(app, force = true) { ok -> if (!ok) main.post { open(go) } }
    }

    private fun open(go: Intent) {
        if (gone || isFinishing) return
        gone = true
        startActivity(go)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
