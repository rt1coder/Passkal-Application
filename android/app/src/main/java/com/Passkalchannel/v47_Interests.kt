// v47: "What is your channel about?" as a whole screen of its own. Making a channel shows it before the channel
// is created: 1 to 3 categories must be chosen (no skip, nothing to close it with), and they go to the server
// with the new channel. Back only returns to the form (no channel is made without them). A channel of yours that
// still has none (made with an older app) asks the same, and back there leaves the channel until it's chosen.
package com.Passkalchannel

import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class InterestScreen(
    private val a: V3Activity,
    start: List<String>,
    private val onBack: (InterestScreen) -> Unit,
    private val onDone: (InterestScreen, List<String>) -> Unit,
) {
    private val s: Mg = a.s
    private val dialog = Dialog(a, android.R.style.Theme_Black_NoTitleBar)
    private val root = FrameLayout(a)
    private val picked = ArrayList<String>()
    private val checks = HashMap<String, ListCheck>()
    private val mains = HashMap<String, TextView>()
    private val count: TextView
    private val button: PrimaryButton
    private var busy = false
    private var closed = false

    init {
        start.filter { k -> Interests.list.any { it.first == k } }.distinct().take(Interests.MAX).forEach { picked.add(it) }
        root.setBackgroundColor(s.surface)
        val col = a.column()

        // The head: title, why, and how many are chosen. No ✕ and no "skip".
        val head = a.column().apply { setPadding(a.dp(24), a.dp(28), a.dp(24), a.dp(12)) }
        head.addView(a.text(Tx47.catTitle, Ty.headlineSmall, s.onSurface, 2))
        head.addView(a.text(Tx47.catSub, Ty.bodyMedium, s.onSurfaceVariant, 4), lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        count = a.text("", Ty.labelLarge, s.primary, 1)
        head.addView(count, lp(WRAP, WRAP).apply { topMargin = a.dp(14) })
        col.addView(head, lp(MATCH, WRAP))
        col.addView(View(a).apply { setBackgroundColor(s.outlineVariant) }, lp(MATCH, a.dp(1)))

        // The categories: tap to choose (numbered in the order chosen; the first is the main one), tap again to drop.
        val listBox = a.column().apply { setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(16)) }
        val ar = Lang.isArabic(a)
        Interests.list.forEach { (k, arName, enName) ->
            val check = ListCheck(a, s)
            val main = a.text(Tx47.catMain, Ty.labelSmall, s.onPrimaryContainer, 1).apply {
                background = rounded(s.primaryContainer, a.dpf(8f))
                setPadding(a.dp(8), a.dp(2), a.dp(8), a.dp(2))
                visibility = View.GONE
            }
            val row = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
                minimumHeight = a.dp(56)
                background = rippleRound(s.onSurface, a.dpf(16f))
                isClickable = true
                setOnClickListener { toggle(k) }
            }
            row.addView(a.text(if (ar) arName else enName, Ty.bodyLarge, s.onSurface, 2), lp(0, WRAP, 1f))
            row.addView(main, lp(WRAP, WRAP).apply { marginEnd = a.dp(10) })
            row.addView(check, lp(a.dp(24), a.dp(24)))
            checks[k] = check
            mains[k] = main
            listBox.addView(row, lp(MATCH, WRAP))
        }
        val sc = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        sc.addView(listBox)
        col.addView(sc, lp(MATCH, 0, 1f))

        // Continue: only with 1 to 3 chosen.
        val bottom = a.column().apply {
            setPadding(a.dp(16), a.dp(10), a.dp(16), a.dp(16))
            setBackgroundColor(s.surface)
        }
        bottom.addView(View(a).apply { setBackgroundColor(s.outlineVariant) }, lp(MATCH, a.dp(1)).apply { bottomMargin = a.dp(10) })
        button = PrimaryButton(a, s, Tx47.catContinue) { done() }
        bottom.addView(button, lp(MATCH, a.dp(52)))
        col.addView(bottom, lp(MATCH, WRAP))
        root.addView(col, flp(MATCH, MATCH))

        dialog.setContentView(root)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP && !busy) onBack(this)
                true
            } else {
                false
            }
        }
        refresh(false)
    }

    fun show() {
        if (a.isFinishing) return
        dialog.show()
        Overlays.track(dialog)
        dialog.window?.let { w ->
            w.setLayout(MATCH, MATCH)
            w.setBackgroundDrawable(ColorDrawable(s.surface))
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            w.statusBarColor = s.surface
            w.navigationBarColor = s.surface
            // Dark icons on a light screen, light on a dark one (like the app's own screens).
            if (Build.VERSION.SDK_INT >= 30) {
                val flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                w.insetsController?.setSystemBarsAppearance(if (s.dark) 0 else flags, flags)
            } else {
                @Suppress("DEPRECATION")
                val light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or (if (Build.VERSION.SDK_INT >= 26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
                @Suppress("DEPRECATION")
                val v = w.decorView.systemUiVisibility
                @Suppress("DEPRECATION")
                w.decorView.systemUiVisibility = if (s.dark) v and light.inv() else v or light
            }
        }
        // If a phone lays the window under the bars, everything stays inside them.
        root.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets
        }
        root.requestApplyInsets()
        root.alpha = 0f
        root.translationY = a.dpf(24f)
        root.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
    }

    fun close() {
        if (closed) return
        closed = true
        try {
            dialog.dismiss()
        } catch (e: Throwable) {
            Watch.caught(e, "v47_Interests.kt:close")
        }
    }

    /** While the choice is being saved: the button turns and nothing can be changed. */
    fun setBusy(on: Boolean) {
        busy = on
        button.setBusy(on)
    }

    fun error(text: String) {
        SwipeSnack.show(root, s, text, error = true)
    }

    private fun toggle(k: String) {
        if (busy) return
        if (picked.contains(k)) {
            picked.remove(k)
        } else {
            if (picked.size >= Interests.MAX) {
                SwipeSnack.show(root, s, Tx47.catMax, error = true)
                return
            }
            picked.add(k)
        }
        refresh(true)
    }

    private fun refresh(animate: Boolean) {
        checks.forEach { (k, c) -> c.set(picked.indexOf(k) + 1, animate) }
        mains.forEach { (k, m) -> m.visibility = if (picked.size > 1 && picked.firstOrNull() == k) View.VISIBLE else View.GONE }
        count.text = String.format(Locale.US, Tx47.catCount, picked.size)
        count.setTextColor(if (picked.isEmpty()) s.onSurfaceVariant else s.primary)
        button.setActive(picked.size in 1..Interests.MAX)
    }

    private fun done() {
        if (busy || picked.size !in 1..Interests.MAX) return
        onDone(this, picked.toList())
    }

    companion object {
        /**
         * Your own channel on the server that has no category yet (made with an older app): asked now, as a whole
         * screen. Back leaves the channel; it's asked again the next time it's opened.
         */
        fun require(a: V3Activity, ch: Channel) {
            InterestScreen(a, ch.interests, onBack = { scr ->
                scr.close()
                a.finish()
            }) { scr, list ->
                scr.setBusy(true)
                val body = JSONObject().put("id", ch.id).put("interests", JSONArray(list)).put("interest", list.first())
                Api.call(a, "POST", "/v1/channels/interest", body) { r ->
                    scr.setBusy(false)
                    if (a.isFinishing) return@call scr.close()
                    if (!r.ok) return@call scr.error(Cloud.message(r.error ?: "network"))
                    ch.interest = list.first()
                    ch.interests = list
                    Demo.save(a)
                    scr.close()
                    a.note(Tx6.interestSaved)
                }
            }.show()
        }
    }
}
