// v45: what the phone says about itself, sent with a new sign-up code (/v1/signup/email/start) and a new account
// (/v1/accounts) as "dev". The server scores it and refuses virtual phones (emulators) with "virtual_device"; the app
// itself never blocks anything (it opens on an emulator as usual). Every part is read on its own and can't crash.
package com.Passkalchannel

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object DeviceProbe45 {
    private val QEMU_FILES = listOf(
        "/dev/socket/qemud", "/dev/qemu_pipe", "/system/lib/libc_malloc_debug_qemu.so",
        "/sys/qemu_trace", "/system/bin/qemu-props", "/dev/goldfish_pipe",
    )
    private val EMU_FILES = listOf(
        "/sdcard/windows/BstSharedFolder", "/data/bluestacks.prop", "/system/bin/nox-prop", "/system/bin/ldinit",
        "/system/bin/microvirtd", "/system/lib/libnoxspeedup.so", "/fstab.nox", "/fstab.ttvm",
    )

    @Volatile private var cached: JSONObject? = null
    private val main = Handler(Looper.getMainLooper())

    private fun anyExists(paths: List<String>): Boolean = paths.any { p ->
        try {
            File(p).exists()
        } catch (e: Throwable) {
            false
        }
    }

    private fun str(v: String?): String = v ?: ""

    /** Reads everything (a few milliseconds; better off the UI thread). Never throws. */
    fun collect(ctx: Context): JSONObject {
        val app = ctx.applicationContext
        val o = JSONObject()
        try {
            val abis = JSONArray()
            Build.SUPPORTED_ABIS?.forEach { abis.put(it ?: "") }
            o.put("abis", abis)
        } catch (e: Throwable) {
            try { o.put("abis", JSONArray()) } catch (e2: Throwable) {}
        }
        try {
            o.put("mfr", str(Build.MANUFACTURER))
            o.put("brand", str(Build.BRAND))
            o.put("model", str(Build.MODEL))
            o.put("product", str(Build.PRODUCT))
            o.put("device", str(Build.DEVICE))
            o.put("hw", str(Build.HARDWARE))
            o.put("board", str(Build.BOARD))
            o.put("fp", str(Build.FINGERPRINT))
            o.put("tags", str(Build.TAGS))
            o.put("sdk", Build.VERSION.SDK_INT)
        } catch (e: Throwable) {
        }
        var sensors = -1
        var accel = false
        try {
            val sm = app.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            if (sm != null) {
                sensors = sm.getSensorList(Sensor.TYPE_ALL)?.size ?: 0
                accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
            }
        } catch (e: Throwable) {
        }
        try {
            o.put("sensors", sensors)
            o.put("accel", accel)
        } catch (e: Throwable) {
        }
        var cams = -1
        try {
            val cm = app.getSystemService(Context.CAMERA_SERVICE) as? android.hardware.camera2.CameraManager
            if (cm != null) cams = cm.cameraIdList.size
        } catch (e: Throwable) {
        }
        try { o.put("cams", cams) } catch (e: Throwable) {}
        try { o.put("qemu", anyExists(QEMU_FILES)) } catch (e: Throwable) {}
        try { o.put("emu", anyExists(EMU_FILES)) } catch (e: Throwable) {}
        var bt = -1
        var bl = -1
        var bp = ""
        try {
            val b: Intent? = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (b != null) {
                bt = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
                val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                bl = if (level >= 0 && scale > 0) level * 100 / scale else -1
                bp = when (b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
                    BatteryManager.BATTERY_PLUGGED_AC -> "ac"
                    BatteryManager.BATTERY_PLUGGED_USB -> "usb"
                    BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
                    else -> ""
                }
            }
        } catch (e: Throwable) {
        }
        try {
            o.put("bt", bt)
            o.put("bl", bl)
            o.put("bp", bp)
        } catch (e: Throwable) {
        }
        try {
            val dm = app.resources.displayMetrics
            o.put("sw", dm.widthPixels)
            o.put("sh", dm.heightPixels)
            o.put("sd", dm.densityDpi)
        } catch (e: Throwable) {
        }
        return o
    }

    /** The phone's answers (read once per run of the app), on the UI thread; read in the background the first time. */
    fun get(ctx: Context, done: (JSONObject) -> Unit) {
        cached?.let { return done(it) }
        val app = ctx.applicationContext
        Thread {
            val o = try {
                collect(app)
            } catch (e: Throwable) {
                JSONObject()
            }
            cached = o
            main.post { done(o) }
        }.start()
    }
}
