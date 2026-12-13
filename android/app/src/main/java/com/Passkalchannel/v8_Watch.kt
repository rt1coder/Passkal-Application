// v8 Watch: records every problem from the moment the app opens until it closes — crashes,
// frozen screens (ANR), errors that were caught, failed requests, red messages shown to the
// user, low memory — with the phone, the app version, the screen and the last steps before it.
// Kept in a file (survives a crash) and sent to the server in batches (/v1/logs).
package com.Passkalchannel

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

object Watch {
    private const val FILE = "watch_events.jsonl"
    private const val MAX_FILE = 400 * 1024
    private const val MAX_CRUMBS = 30

    @Volatile private var app: Context? = null
    @Volatile private var installed = false
    private val lock = Any()
    private val crumbs = ArrayDeque<String>()
    private val pending = ArrayList<JSONObject>()
    private val repeats = HashMap<String, JSONObject>()
    @Volatile private var screen = ""
    private val session = UUID.randomUUID().toString().take(8)
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var uploading = false

    /** Once per process (called from every screen; only the first call does anything). */
    fun install(ctx: Context) {
        if (installed) return
        synchronized(lock) {
            if (installed) return
            installed = true
        }
        val a = ctx.applicationContext
        app = a
        try {
            // 1) Crashes: the full report is written to the file at once (with the phone's state at that
            //    moment), then the app closes quietly: no "Passkal has stopped" window. The report goes
            //    to the server as soon as the app opens again.
            Thread.setDefaultUncaughtExceptionHandler { t, e ->
                try {
                    val ev = event("crash", e, where(e), t.name).put("extra", deepState(a, t).put("severity", "critical"))
                    appendNow(listOf(ev))
                    alive(false)
                    // Try to send it right now (2.5 s at most); if that fails it goes on the next start.
                    sendBlocking(a, 2500L)
                    // v36: a small card says "something went wrong" with "Restart the app" (in its own process).
                    if (!crashCardShown(a)) a.startActivity(android.content.Intent(a, CrashActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
                } catch (x: Throwable) {
                }
                quietExit()
            }
            // 2) Which screen, and the last steps before a problem.
            (a as? Application)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(act: Activity, b: Bundle?) {
                    open.add(java.lang.ref.WeakReference(act))
                    crumb("open ${act.javaClass.simpleName}")
                }
                override fun onActivityStarted(act: Activity) {
                    if (started++ == 0) alive(true)
                }
                override fun onActivityResumed(act: Activity) {
                    screen = act.javaClass.simpleName
                    crumb("show $screen")
                }
                override fun onActivityPaused(act: Activity) {}
                override fun onActivityStopped(act: Activity) {
                    started = (started - 1).coerceAtLeast(0)
                    if (started == 0) alive(false)
                }
                override fun onActivitySaveInstanceState(act: Activity, b: Bundle) {}
                override fun onActivityDestroyed(act: Activity) {
                    open.removeAll { it.get() == null || it.get() === act }
                    crumb("close ${act.javaClass.simpleName}")
                }
            })
            // 3) Low memory.
            a.registerComponentCallbacks(object : ComponentCallbacks2 {
                override fun onTrimMemory(level: Int) {
                    if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) warn("low_memory", "trim level $level")
                }
                override fun onConfigurationChanged(c: Configuration) {}
                @Deprecated("Deprecated in Java")
                override fun onLowMemory() = warn("low_memory", "onLowMemory")
            })
            // 4) Frozen screen: the UI thread didn't answer for 5 s.
            startAnrWatch()
            diedLastTime(a)
            crumb("app start")
            // 4b) What Android itself says about how the app ended last time: native crashes (C/C++ inside
            //     the call engine or the web engine), frozen-screen kills, low-memory kills. These never
            //     reach the crash handler above, so they are read back here on the next start.
            Thread { try { lastExits(a) } catch (e: Throwable) {} }.start()
            // One "session" per app start: the dashboard counts crash-free sessions with it.
            add(base("info", "session_start", "", "").put("extra", JSONObject().put("cold_start_ms", startMs())), "info|session_start|$session")
            // 5) Send what's waiting (e.g. the crash from last time), then every 2 minutes.
            main.postDelayed(object : Runnable {
                override fun run() {
                    upload()
                    main.postDelayed(this, 120_000L)
                }
            }, 4_000L)
        } catch (e: Throwable) {
        }
    }

    private val open = java.util.concurrent.CopyOnWriteArrayList<java.lang.ref.WeakReference<Activity>>()

    /** Closes every screen and ends the process without Android's crash window. */
    private fun quietExit() {
        try {
            open.forEach { it.get()?.let { act -> try { act.finish() } catch (x: Throwable) {} } }
        } catch (x: Throwable) {
        }
        android.os.Process.killProcess(android.os.Process.myPid())
        kotlin.system.exitProcess(10)
    }

    private fun startMs(): Long = try {
        if (Build.VERSION.SDK_INT >= 24) android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime() else 0L
    } catch (e: Throwable) {
        0L
    }

    /**
     * The phone at the moment of a crash: memory (app + phone), storage, battery, network, screen,
     * language, dark mode, threads, how long the app had been open, signed in or not.
     */
    private fun deepState(ctx: Context, t: Thread): JSONObject {
        val o = JSONObject()
        fun put(k: String, v: () -> Any?) = try {
            v()?.let { o.put(k, it.toString()) }
        } catch (e: Throwable) {
            null
        }
        put("thread") { t.name }
        put("threads") { Thread.activeCount() }
        put("heap_used_mb") { Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1048576 } }
        put("heap_max_mb") { Runtime.getRuntime().maxMemory() / 1048576 }
        put("ram_free_mb") {
            val mi = ActivityManager.MemoryInfo()
            (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
            mi.availMem / 1048576
        }
        put("ram_low") {
            val mi = ActivityManager.MemoryInfo()
            (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
            mi.lowMemory
        }
        put("storage_free_mb") { ctx.filesDir.usableSpace / 1048576 }
        put("battery") {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager
            bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        }
        put("charging") {
            val i = ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            (i?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) > 0
        }
        put("power_save") { (ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isPowerSaveMode }
        put("network") {
            @Suppress("DEPRECATION")
            val ni = (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).activeNetworkInfo
            if (ni == null || !ni.isConnected) "none" else ni.typeName.lowercase(Locale.US)
        }
        put("screen") { ctx.resources.displayMetrics.let { "${it.widthPixels}x${it.heightPixels}@${it.densityDpi}" } }
        put("orientation") { if (ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait" }
        put("font_scale") { ctx.resources.configuration.fontScale }
        put("dark") { (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES }
        put("locale") { Locale.getDefault().toString() }
        put("app_lang") { if (Lang.isArabic(ctx)) "ar" else "en" }
        put("open_for_s") { startMs().takeIf { it > 0 }?.div(1000) }
        put("signed_in") { Session.loggedIn(ctx) }
        put("screens_open") { open.count { it.get() != null } }
        put("fingerprint") { Build.FINGERPRINT.take(120) }
        return o
    }

    /* ---------- what the app calls ---------- */

    /** A caught error (every catch block in the app calls this). [where] = file:line. */
    fun caught(e: Throwable, where: String = "") = record("caught", e, where)

    /** A real error the app noticed (not just a fallback). */
    fun error(e: Throwable, where: String = "") = record("error", e, where)

    /** A request that failed: path + code / reason. */
    fun net(path: String, code: Int, reason: String?) {
        val o = base("net", "http_$code", "${reason ?: ""} $path".trim(), path)
        add(o, "net|$path|$code|$reason")
    }

    /** A red message the user saw. */
    fun shown(message: String) {
        val o = base("warn", "shown_error", message.take(200), screen)
        add(o, "shown|$message|$screen")
    }

    fun warn(type: String, message: String) = add(base("warn", type, message, screen), "warn|$type|$message")

    fun crumb(step: String) = crumb(step, false)

    /**
     * A step. The steps are also kept on disk while the app is in use, so a death that leaves no Java error
     * (native crash, system kill) still shows its last steps on the next start. [now] = written before
     * returning: for steps right before native code that could take the whole app down.
     */
    fun crumb(step: String, now: Boolean) {
        val list = synchronized(lock) {
            crumbs.addLast("${System.currentTimeMillis() % 100_000_000}:$step".take(120))
            while (crumbs.size > MAX_CRUMBS) crumbs.removeFirst()
            crumbs.toList()
        }
        try {
            val e = prefs()?.edit()?.putString("crumbs", JSONArray(list).toString()) ?: return
            if (now) e.commit() else e.apply()
        } catch (x: Throwable) {
        }
    }

    /* ---------- deaths that leave no Java error ---------- */

    @Volatile private var started = 0
    @Volatile private var busyRoom = false

    private fun prefs() = app?.getSharedPreferences("passkal_watch", Context.MODE_PRIVATE)

    /** In use = a screen is open or a call is on. Written at once (a kill gives no second chance). */
    private fun alive(on: Boolean) {
        try {
            prefs()?.edit()?.putBoolean("in_use", on || started > 0 || busyRoom)?.commit()
        } catch (x: Throwable) {
        }
    }

    /** The call engine is running (the app counts as in use even with no screen open). */
    fun room(on: Boolean) {
        busyRoom = on
        alive(on)
    }

    /**
     * The app was in use when its process ended and no crash was written: a native crash, a system kill,
     * or anything else that never reaches Java. Android 11+ also says why (lastExits); older phones
     * only have this. Reported with the steps saved on disk.
     */
    private fun diedLastTime(ctx: Context) {
        val p = ctx.getSharedPreferences("passkal_watch", Context.MODE_PRIVATE)
        val was = p.getBoolean("in_use", false)
        val saved = p.getString("crumbs", "") ?: ""
        p.edit().putBoolean("in_use", false).putString("crumbs", "").commit()
        if (!was) return
        val steps = try { JSONArray(saved) } catch (e: Throwable) { JSONArray() }
        val last = if (steps.length() > 0) steps.optString(steps.length() - 1).substringAfter(':') else ""
        val o = JSONObject().put("t", System.currentTimeMillis()).put("level", "crash").put("type", "exit_while_in_use")
            .put("msg", "The app ended while in use, with no Java error (native crash or killed). Last step: $last".take(500))
            .put("where", last.take(160)).put("screen", "").put("session", "previous").put("crumbs", steps).put("mem", 0)
            .put("extra", JSONObject().put("severity", "critical").put("android", Build.VERSION.SDK_INT))
        add(o, "crash|exit_while_in_use|$last")
    }

    /** v36: no crash card twice within a minute (an error right at start would loop). */
    private fun crashCardShown(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences("passkal_watch", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = p.getLong("crash_card", 0L)
        p.edit().putLong("crash_card", now).commit()
        return now - last < 60_000L
    }

    /** v36: the crash card (its own process) sends whatever the crash left in the file. */
    fun sendPending(ctx: Context) {
        if (app == null) app = ctx.applicationContext
        Thread { sendBlocking(ctx.applicationContext, 8000L) }.start()
    }

    /** Sends what's in the file now, waiting at most [ms] (used by the crash handler before the app closes). */
    private fun sendBlocking(ctx: Context, ms: Long) {
        if (!Backend.REMOTE || !Backend.API_BASE.startsWith("https://")) return
        val th = Thread {
            try {
                val f = file() ?: return@Thread
                val lines = synchronized(lock) { if (f.exists()) f.readLines().filter { it.isNotBlank() } else emptyList() }
                if (lines.isEmpty()) return@Thread
                val part = lines.takeLast(40)
                if (send(ctx, part)) synchronized(lock) {
                    val rest = f.readLines().filter { it.isNotBlank() }.dropLast(part.size)
                    f.writeText(if (rest.isEmpty()) "" else rest.joinToString("\n", postfix = "\n"))
                }
            } catch (e: Throwable) {
            }
        }
        th.start()
        try { th.join(ms) } catch (e: Throwable) {}
    }

    /* ---------- building events ---------- */

    private fun record(level: String, e: Throwable, where: String) {
        try {
            val w = where.ifEmpty { where(e) }
            add(event(level, e, w, Thread.currentThread().name), "$level|${e.javaClass.name}|$w")
        } catch (x: Throwable) {
        }
    }

    private fun where(e: Throwable): String {
        val frame = e.stackTrace.firstOrNull { it.className.startsWith("com.Passkalchannel") } ?: e.stackTrace.firstOrNull()
        return frame?.let { "${it.fileName}:${it.lineNumber}" }.orEmpty()
    }

    private fun base(level: String, type: String, msg: String, where: String): JSONObject = JSONObject()
        .put("t", System.currentTimeMillis()).put("level", level).put("type", type).put("msg", msg.take(500))
        .put("where", where.take(160)).put("screen", screen).put("session", session)
        .put("crumbs", JSONArray(synchronized(lock) { crumbs.toList() }))
        .put("mem", freeMemMb())

    private fun event(level: String, e: Throwable, where: String, thread: String): JSONObject {
        val o = base(level, e.javaClass.name, (e.message ?: "").take(500), where).put("thread", thread)
        val stack = JSONArray()
        var cur: Throwable? = e
        var depth = 0
        while (cur != null && depth < 5 && stack.length() < 60) {
            if (depth > 0) stack.put("Caused by: ${cur.javaClass.name}: ${(cur.message ?: "").take(100)}")
            cur.stackTrace.take(25).forEach { if (stack.length() < 60) stack.put("${it.className}.${it.methodName}(${it.fileName}:${it.lineNumber})") }
            cur = cur.cause
            depth++
        }
        return o.put("stack", stack)
    }

    /** How bad: critical (app closed), high (a feature broke), medium (handled), low (worth knowing). */
    private fun severity(level: String, type: String): String = when {
        level == "crash" || level == "anr" -> "critical"
        type.startsWith("webview_") || type == "low_memory" || type.startsWith("exit_") -> "high"
        level == "error" -> "high"
        level == "caught" || type == "shown_error" -> "medium"
        else -> "low"
    }

    private val uploadSoon = Runnable { upload() }

    private fun lastExits(ctx: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val p = ctx.getSharedPreferences("passkal_watch", Context.MODE_PRIVATE)
        val seen = p.getLong("exit_seen", 0L)
        val list = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 8)
        var newest = seen
        val out = ArrayList<JSONObject>()
        for (x in list) {
            if (x.timestamp <= seen) continue
            newest = maxOf(newest, x.timestamp)
            val r = x.reason
            val kind = when (r) {
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "exit_native_crash"
                android.app.ApplicationExitInfo.REASON_ANR -> "exit_anr"
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "exit_low_memory"
                android.app.ApplicationExitInfo.REASON_SIGNALED -> "exit_signal"
                android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "exit_too_much"
                android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "exit_start_failed"
                android.app.ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "exit_dependency_died"
                android.app.ApplicationExitInfo.REASON_CRASH -> "exit_crash"
                else -> null
            } ?: continue
            // A Java crash is already reported in full by our own handler; only note it if that was lost.
            if (r == android.app.ApplicationExitInfo.REASON_CRASH) continue
            val level = when (r) {
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash"
                android.app.ApplicationExitInfo.REASON_ANR -> "anr"
                else -> "error"
            }
            val o = JSONObject().put("t", x.timestamp).put("level", level).put("type", kind)
                .put("msg", (x.description ?: "").take(500)).put("where", x.processName.take(160)).put("screen", "")
                .put("session", "previous").put("crumbs", JSONArray()).put("mem", 0)
            val ex = JSONObject().put("severity", if (level == "error") "high" else "critical")
                .put("status", x.status).put("importance", x.importance)
                .put("pss_mb", x.pss / 1024).put("rss_mb", x.rss / 1024)
            o.put("extra", ex)
            // The trace (ANR: every thread; native crash: the tombstone): the readable lines, first part.
            val stack = JSONArray()
            try {
                x.traceInputStream?.use { ins ->
                    val buf = ByteArray(48 * 1024)
                    val n = ins.read(buf).coerceAtLeast(0)
                    val text = String(buf, 0, n, Charsets.ISO_8859_1)
                    val lines = if (r == android.app.ApplicationExitInfo.REASON_ANR) text.lines()
                    else Regex("[\\x20-\\x7e]{6,}").findAll(text).map { it.value }.toList()
                    lines.map { it.trim() }.filter { it.isNotEmpty() }.take(60).forEach { stack.put(it.take(200)) }
                }
            } catch (e: Throwable) {
            }
            o.put("stack", stack).put("count", 1)
            out.add(o)
        }
        if (newest > seen) p.edit().putLong("exit_seen", newest).apply()
        if (out.isNotEmpty()) {
            appendNow(out)
            main.post { main.removeCallbacks(uploadSoon); main.postDelayed(uploadSoon, 2_000L) }
        }
    }

    /** Same problem again within a run: counted, not stored again. */
    private fun add(o: JSONObject, key: String) {
        try {
            val lv = o.optString("level")
            val ex = o.optJSONObject("extra") ?: JSONObject().also { o.put("extra", it) }
            if (!ex.has("severity")) ex.put("severity", severity(lv, o.optString("type")))
            // Problems go out within seconds, not with the 2-minute round.
            if (lv != "info" && lv != "net") {
                main.removeCallbacks(uploadSoon)
                main.postDelayed(uploadSoon, 6_000L)
            }
        } catch (e: Throwable) {
        }
        synchronized(lock) {
            val seen = repeats[key]
            if (seen != null) {
                seen.put("count", seen.optInt("count", 1) + 1)
                return
            }
            if (repeats.size > 500) repeats.clear()
            o.put("count", 1)
            repeats[key] = o
            pending.add(o)
        }
        main.removeCallbacks(flush)
        main.postDelayed(flush, 3_000L)
    }

    private val flush = Runnable {
        val list = synchronized(lock) {
            val l = ArrayList(pending)
            pending.clear()
            l
        }
        if (list.isNotEmpty()) Thread { appendNow(list) }.start()
    }

    /* ---------- the file ---------- */

    private fun file(): File? = app?.let { File(it.filesDir, FILE) }

    private fun appendNow(list: List<JSONObject>) {
        try {
            val f = file() ?: return
            synchronized(lock) {
                if (f.length() > MAX_FILE) {
                    // Keep the newest half.
                    val lines = f.readLines()
                    f.writeText(lines.takeLast(lines.size / 2).joinToString("\n", postfix = "\n"))
                }
                f.appendText(list.joinToString("\n", postfix = "\n") { it.toString() })
            }
        } catch (e: Throwable) {
        }
    }

    /* ---------- sending ---------- */

    private fun upload() {
        val ctx = app ?: return
        if (uploading || !Backend.REMOTE || !Backend.API_BASE.startsWith("https://")) return
        main.removeCallbacks(flush)
        flush.run()
        uploading = true
        Thread {
            try {
                Thread.sleep(300)
                val f = file()
                val lines = synchronized(lock) { if (f != null && f.exists()) f.readLines().filter { it.isNotBlank() } else emptyList() }
                lines.chunked(80).forEach { part ->
                    if (!send(ctx, part)) return@Thread
                    synchronized(lock) {
                        val rest = (f?.takeIf { it.exists() }?.readLines().orEmpty()).filter { it.isNotBlank() }.drop(part.size)
                        f?.writeText(if (rest.isEmpty()) "" else rest.joinToString("\n", postfix = "\n"))
                    }
                }
            } catch (e: Throwable) {
            } finally {
                uploading = false
            }
        }.start()
    }

    private fun send(ctx: Context, lines: List<String>): Boolean {
        val events = JSONArray()
        lines.forEach { l ->
            try {
                events.put(JSONObject(l))
            } catch (e: Throwable) {
            }
        }
        if (events.length() == 0) return true
        val body = JSONObject().put("app", appInfo(ctx)).put("device", deviceInfo(ctx)).put("events", events).toString().toByteArray(Charsets.UTF_8)
        if (body.size > 90 * 1024) return sendSmaller(ctx, lines)
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(Backend.API_BASE + "/v1/logs").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.doOutput = true
            Api.stamp(ctx, conn)
            Tokens.access(Session.key(ctx))?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            // 4xx (except too many) = this batch will never be accepted: drop it.
            code in 200..299 || (code in 400..499 && code != 429)
        } catch (e: Throwable) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun sendSmaller(ctx: Context, lines: List<String>): Boolean {
        if (lines.size <= 1) return true
        val half = lines.size / 2
        return send(ctx, lines.take(half)) && send(ctx, lines.drop(half))
    }

    private fun appInfo(ctx: Context): JSONObject = try {
        @Suppress("DEPRECATION")
        val p = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()
        JSONObject().put("version", p.versionName ?: "").put("code", code)
    } catch (e: Throwable) {
        JSONObject()
    }

    private fun deviceInfo(ctx: Context): JSONObject = JSONObject()
        .put("maker", Build.MANUFACTURER).put("model", Build.MODEL).put("android", Build.VERSION.RELEASE)
        .put("sdk", Build.VERSION.SDK_INT).put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "")
        .put("lang", Locale.getDefault().language).put("ram", totalMemMb(ctx))

    private fun freeMemMb(): Long = try {
        val r = Runtime.getRuntime()
        (r.maxMemory() - (r.totalMemory() - r.freeMemory())) / (1024 * 1024)
    } catch (e: Throwable) {
        0L
    }

    private fun totalMemMb(ctx: Context): Long = try {
        val mi = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        mi.totalMem / (1024 * 1024)
    } catch (e: Throwable) {
        0L
    }

    /* ---------- frozen screen (ANR) ---------- */

    private fun startAnrWatch() {
        val t = Thread {
            var reported = false
            while (true) {
                try {
                    var answered = false
                    main.post { answered = true }
                    Thread.sleep(5_000L)
                    if (!answered && !reported) {
                        reported = true
                        val stack = Looper.getMainLooper().thread.stackTrace
                        val o = base("anr", "ui_frozen_5s", "The screen did not answer for 5 seconds", screen)
                        val arr = JSONArray()
                        stack.take(30).forEach { arr.put("${it.className}.${it.methodName}(${it.fileName}:${it.lineNumber})") }
                        o.put("stack", arr).put("thread", "main")
                        add(o, "anr|${stack.firstOrNull { it.className.startsWith("com.Passkalchannel") }}")
                    } else if (answered) {
                        reported = false
                    }
                } catch (e: Throwable) {
                    return@Thread
                }
            }
        }
        t.name = "passkal-anr-watch"
        t.isDaemon = true
        t.start()
    }
}
