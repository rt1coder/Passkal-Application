// v35: the lock closes every gap.
//  - Wrong codes typed on the phone's own check (works without internet) are also sent to the server, which keeps
//    the count and the 30-minute block for the account; a reinstall can't reset them any more.
//  - While locked, every window of the app (sheets, menus, dialogs, full-screen editors) is hidden under the lock
//    and nothing in them can be touched; they come back exactly as they were after the right code.
//  - An answer "locked" to a request that started before the lock was opened is old news: ignored (and the request
//    is sent again), so the code is never asked twice.
//  - Choices (auto-lock time, self-destruct) open in the app's own themed sheet and take effect at once.
package com.Passkalchannel

import android.app.Dialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.PopupWindow
import org.json.JSONObject
import java.lang.ref.WeakReference

/** Wrong local codes, counted on the server too (kept until the server has them). */
object LockFails {
    private val main = Handler(Looper.getMainLooper())
    private var busy = false
    private var delay = 3000L

    private fun key(ctx: Context) = "lock_fails_" + Session.key(ctx).take(16)

    fun pending(ctx: Context): Int = Vault.get(ctx, key(ctx))?.toIntOrNull() ?: 0

    fun add(ctx: Context, n: Int = 1) {
        val app = ctx.applicationContext
        Vault.put(app, key(app), (pending(app) + n).coerceAtMost(9).toString())
        delay = 3000L
        send(app)
    }

    /** Sends what is waiting (also when the app opens). */
    fun send(app: Context) {
        val n = pending(app)
        if (n <= 0 || busy || !Session.loggedIn(app)) return
        busy = true
        Api.call(app, "POST", "/v1/lock/fail", JSONObject().put("n", n)) { r ->
            busy = false
            val d = r.data
            if (r.ok && d != null) {
                Vault.put(app, key(app), (pending(app) - n).coerceAtLeast(0).let { if (it == 0) null else it.toString() })
                if (d.optBoolean("blocked")) LocalPin.blockUntil(app, d.optLong("until"))
            } else if (r.code == 0 || r.error == "network" || r.code >= 500) {
                main.postDelayed({ send(app) }, delay)
                delay = (delay * 2).coerceAtMost(60_000L)
            } else {
                Vault.put(app, key(app), null)
            }
        }
    }
}

/**
 * Every window the app opens on top of a screen. While the lock is on they are hidden (full-screen editors keep
 * their work) or closed (small menus), and nothing new can open on top of the lock.
 */
object Overlays {
    private val dialogs = ArrayList<WeakReference<Dialog>>()
    private val hiddenByLock = ArrayList<WeakReference<Dialog>>()
    private val popups = ArrayList<WeakReference<PopupWindow>>()

    private fun lockedNow(ctx: Context): Boolean = LockGate.locked && LockState.on(ctx)

    fun track(d: Dialog?): Dialog? {
        if (d == null) return null
        dialogs.removeAll { it.get() == null }
        if (dialogs.none { it.get() === d }) dialogs.add(WeakReference(d))
        if (d.isShowing && lockedNow(d.context)) hide(d)
        return d
    }

    fun track(p: PopupWindow?): PopupWindow? {
        if (p == null) return null
        popups.removeAll { it.get() == null }
        popups.add(WeakReference(p))
        if (p.isShowing && lockedNow(p.contentView?.context ?: return p)) try { p.dismiss() } catch (e: Throwable) {}
        return p
    }

    private fun hide(d: Dialog) {
        try {
            if (d.isShowing) {
                d.hide()
                if (hiddenByLock.none { it.get() === d }) hiddenByLock.add(WeakReference(d))
            }
        } catch (e: Throwable) {}
    }

    /** The lock opened on top: hide every window, close every menu. */
    fun hideAll() {
        dialogs.removeAll { it.get() == null }
        dialogs.toList().forEach { it.get()?.let { d -> hide(d) } }
        popups.toList().forEach { w -> try { w.get()?.dismiss() } catch (e: Throwable) {} }
        popups.clear()
    }

    /** The right code: the windows come back as they were. */
    fun restoreAll() {
        val list = hiddenByLock.mapNotNull { it.get() }
        hiddenByLock.clear()
        list.forEach { d ->
            try {
                val owner = (d.context as? android.app.Activity) ?: (d.context as? android.content.ContextWrapper)?.baseContext as? android.app.Activity
                if (owner == null || (!owner.isFinishing && !owner.isDestroyed)) d.show()
            } catch (e: Throwable) {}
        }
    }
}

/** When the lock was last opened (on this phone and on the server): older "locked" answers are stale. */
object LockClock {
    @Volatile var openedAt = 0L
        private set

    fun opened() {
        openedAt = SystemClock.elapsedRealtime()
    }

    fun stale(startedAt: Long): Boolean = startedAt in 1 until openedAt
}

/** A single-choice sheet in the app's own style (replaces the old white Android dialogs). */
object Pick35 {
    fun show(a: BaseActivity, title: String, labels: List<String>, current: Int, note: String? = null, onPick: (Int) -> Unit) {
        val sheet = MgSheet(a)
        val s = a.s
        val col = a.column().apply { setPadding(0, 0, 0, a.dp(16)) }
        col.addView(a.text(title, Ty.titleMedium, s.onSurface, 2).apply { setPadding(a.dp(24), 0, a.dp(24), a.dp(4)) }, lp(MATCH, WRAP))
        if (!note.isNullOrBlank()) col.addView(a.text(note, Ty.bodySmall, s.onSurfaceVariant).apply { setPadding(a.dp(24), 0, a.dp(24), a.dp(8)) }, lp(MATCH, WRAP))
        val dots = ArrayList<Radio35>()
        labels.forEachIndexed { i, label ->
            val row = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(24), 0, a.dp(24), 0)
                minimumHeight = a.dp(56)
                background = rippleRect(s.onSurface)
                isClickable = true
            }
            val dot = Radio35(a, s).apply { on = i == current }
            dots.add(dot)
            row.addView(dot, lp(a.dp(22), a.dp(22)))
            row.addView(a.text(label, Ty.bodyLarge, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = a.dp(16) })
            row.setOnClickListener {
                // At once: the choice shows now; the server follows in the background.
                dots.forEachIndexed { j, d -> d.on = j == i }
                row.postDelayed({ sheet.close() }, 140)
                onPick(i)
            }
            col.addView(row, lp(MATCH, WRAP))
        }
        sheet.content.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        sheet.show()
    }
}

/** A round radio mark drawn in the theme's colours. */
class Radio35(ctx: Context, private val s: Mg) : View(ctx) {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    var on = false
        set(v) { if (field != v) { field = v; animate().scaleX(0.85f).scaleY(0.85f).setDuration(70).withEndAction { animate().scaleX(1f).scaleY(1f).setDuration(110).start() }.start(); invalidate() } }

    override fun onDraw(c: android.graphics.Canvas) {
        val r = minOf(width, height) / 2f
        val cx = width / 2f
        val cy = height / 2f
        p.style = android.graphics.Paint.Style.STROKE
        p.strokeWidth = context.dpf(2f)
        p.color = if (on) s.primary else s.onSurfaceVariant
        c.drawCircle(cx, cy, r - p.strokeWidth, p)
        if (on) {
            p.style = android.graphics.Paint.Style.FILL
            c.drawCircle(cx, cy, r * 0.48f, p)
        }
    }
}
