// Notifications for new posts.
// Huawei phones (HMS): Push Kit, delivered by the system itself (instant even when the app is closed).
// Phones with Google: Firebase Cloud Messaging.
// The phone only hands its token to the Passkal server; the server alone decides which channels'
// news it gets (topics with secret names). The app never holds a key that can send notifications.
package com.Passkalchannel

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

object Push12 {
    const val CHANNEL_ID = "passkal_posts"
    const val EXTRA_OPEN = "pk_open"

    // Push Kit (AppGallery Connect): the app id is public.
    private const val HMS_APP_ID = "120042633"

    // Firebase identifiers (public by design, not secrets) ship packed in assets/cfg/push.bin, not as plain text.
    @Volatile private var fcmCfg: org.json.JSONObject? = null

    private fun fcm(ctx: Context): org.json.JSONObject = fcmCfg ?: (try {
        org.json.JSONObject(Packed.text(ctx.applicationContext, "cfg/push.bin") ?: "{}")
    } catch (e: Throwable) {
        org.json.JSONObject()
    }).also { fcmCfg = it }

    private const val DAY = 24 * 60 * 60 * 1000L
    private val pool = Executors.newSingleThreadExecutor()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("passkal_v12_push", Context.MODE_PRIVATE)

    /** Which service this phone has: "hms", "fcm" or "" (none). */
    fun provider(ctx: Context): String {
        if (hasHms(ctx)) return "hms"
        if (hasGms(ctx) && fcmReady(ctx)) return "fcm"
        return ""
    }

    private fun hasHms(ctx: Context): Boolean = try {
        com.huawei.hms.api.HuaweiApiAvailability.getInstance()
            .isHuaweiMobileServicesAvailable(ctx) == com.huawei.hms.api.ConnectionResult.SUCCESS
    } catch (e: Throwable) {
        false
    }

    private fun hasGms(ctx: Context): Boolean = try {
        com.google.android.gms.common.GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(ctx) == com.google.android.gms.common.ConnectionResult.SUCCESS
    } catch (e: Throwable) {
        false
    }

    private fun fcmReady(ctx: Context) = fcm(ctx).optString("fa").isNotEmpty() && fcm(ctx).optString("fk").isNotEmpty()

    /** Call when a signed-in screen opens: makes sure the server has this phone's token for the open account. */
    @Volatile private var lastUid = ""
    @Volatile private var lastAt = 0L

    fun start(ctx: Context) {
        val app = ctx.applicationContext
        if (!Backend.REMOTE || !Session.loggedIn(app)) return
        // Home opens often: ask the push service again only for another account or after 6 hours.
        val uid = Session.key(app)
        if (uid == lastUid && System.currentTimeMillis() - lastAt < DAY / 4) return
        lastUid = uid
        lastAt = System.currentTimeMillis()
        ensureChannel(app)
        when (provider(app)) {
            "hms" -> pool.execute {
                try {
                    val token = com.huawei.hms.aaid.HmsInstanceId.getInstance(app).getToken(HMS_APP_ID, "HCM")
                    // Empty: Push Kit sends it later to PasskalHmsService.onNewToken.
                    if (!token.isNullOrEmpty()) send(app, "hms", token)
                } catch (e: Throwable) {
                    Watch.caught(e, "v12_Push.kt:hms")
                }
            }
            "fcm" -> try {
                initFirebase(app)
                com.google.firebase.messaging.FirebaseMessaging.getInstance().getToken().addOnCompleteListener { t ->
                    if (t.isSuccessful) {
                        val token = t.getResult()
                        if (!token.isNullOrEmpty()) send(app, "fcm", token)
                    } else {
                        t.getException()?.let { Watch.caught(it, "v12_Push.kt:fcm") }
                    }
                }
            } catch (e: Throwable) {
                Watch.caught(e, "v12_Push.kt:fcm")
            }
        }
    }

    private fun initFirebase(ctx: Context) {
        val apps = com.google.firebase.FirebaseApp.getApps(ctx)
        if (apps != null && apps.isNotEmpty()) return
        val options = com.google.firebase.FirebaseOptions.Builder()
            .setApplicationId(fcm(ctx).optString("fa"))
            .setApiKey(fcm(ctx).optString("fk"))
            .setProjectId(fcm(ctx).optString("fp"))
            .setGcmSenderId(fcm(ctx).optString("fs"))
            .build()
        com.google.firebase.FirebaseApp.initializeApp(ctx, options)
    }

    /** A token (new or refreshed) from Push Kit / FCM. Safe from any thread. */
    fun onToken(ctx: Context, p: String, token: String) {
        val app = ctx.applicationContext
        if (token.isEmpty() || !Session.loggedIn(app)) return
        send(app, p, token)
    }

    /**
     * Tells the server (once a day at most, or at once when the token or the open account changed).
     * The token itself is never stored on the phone, only its hash.
     */
    private fun send(ctx: Context, p: String, token: String) {
        val uid = Session.key(ctx)
        if (uid.isEmpty()) return
        val mark = Hash6.sha256("$p|$token|$uid".toByteArray())
        val pr = prefs(ctx)
        if (pr.getString("mark", "") == mark && System.currentTimeMillis() - pr.getLong("at", 0) < DAY) return
        val muted = JSONArray()
        Demo.channels.filter { it.cloud && ChannelPrefs.muted(ctx, it) }.forEach { muted.put(it.id) }
        val body = JSONObject().put("p", p).put("token", token).put("muted", muted)
        Api.call(ctx, "POST", "/v1/push/register", body, asUid = uid) { r ->
            if (!r.ok) return@call
            pr.edit().putString("mark", mark).putLong("at", System.currentTimeMillis()).apply()
            // The server keeps the muted channels (a new phone gets them too).
            val list = r.data?.optJSONArray("muted") ?: return@call
            val ids = HashSet<Long>()
            for (i in 0 until list.length()) ids.add(list.optLong(i))
            if (Session.key(ctx) == uid) Demo.channels.filter { it.cloud }.forEach { ch ->
                val m = ch.id in ids
                if (ChannelPrefs.muted(ctx, ch) != m) ChannelPrefs.setMutedHere(ctx, ch, m)
            }
        }
    }

    /** After log out / ban / account switch: the next signed-in screen registers again. */
    fun forget(ctx: Context) {
        lastUid = ""
        prefs(ctx.applicationContext).edit().remove("mark").remove("at").apply()
    }

    /** Mute / unmute one channel's notifications on the server too. */
    fun mute(ctx: Context, channelId: Long, muted: Boolean) {
        if (!Backend.REMOTE || !Session.loggedIn(ctx)) return
        Api.call(ctx, "POST", "/v1/push/mute", JSONObject().put("channel", channelId).put("muted", muted)) { }
    }

    /* ---------- showing a notification ourselves (FCM while the app is open) ---------- */

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            val ch = NotificationChannel(CHANNEL_ID, Tx6.pushChannel, NotificationManager.IMPORTANCE_DEFAULT)
            ch.description = Tx6.pushChannelDesc
            nm.createNotificationChannel(ch)
        } catch (e: Throwable) {
            Watch.caught(e, "v12_Push.kt:channel")
        }
    }

    fun show(ctx: Context, title: String, body: String, channelId: Long) {
        try {
            if (Build.VERSION.SDK_INT >= 33 &&
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            ensureChannel(ctx)
            val open = Intent(ctx, StartActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (channelId > 0) open.putExtra(EXTRA_OPEN, channelId)
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            if (Build.VERSION.SDK_INT >= 23) flags = flags or PendingIntent.FLAG_IMMUTABLE
            val pi = PendingIntent.getActivity(ctx, (channelId % Int.MAX_VALUE).toInt(), open, flags)
            @Suppress("DEPRECATION")
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, CHANNEL_ID) else Notification.Builder(ctx)
            b.setSmallIcon(R.drawable.ic_passkal)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(pi)
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify("c$channelId", 1, b.build())
        } catch (e: Throwable) {
            Watch.caught(e, "v12_Push.kt:show")
        }
    }

    /* ---------- Android 13+: ask once for permission to show notifications ---------- */

    fun askPermission(act: Activity) {
        if (Build.VERSION.SDK_INT < 33 || !Backend.REMOTE) return
        if (act.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val pr = prefs(act)
        if (pr.getBoolean("asked", false)) return
        pr.edit().putBoolean("asked", true).apply()
        try {
            act.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7712)
        } catch (e: Throwable) {
            Watch.caught(e, "v12_Push.kt:ask")
        }
    }

    /** The channel a tapped notification points to (FCM puts the message data in the launch intent). */
    fun openFrom(intent: Intent?): Long {
        if (intent == null) return 0L
        val direct = intent.getLongExtra(EXTRA_OPEN, 0L)
        if (direct > 0) return direct
        return intent.getStringExtra("c")?.toLongOrNull() ?: 0L
    }
}

/** Firebase Cloud Messaging (phones with Google services). */
class PasskalFcmService : com.google.firebase.messaging.FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        Push12.onToken(this, "fcm", token)
    }

    /** Only called while the app is open (otherwise Android shows the notification by itself). */
    override fun onMessageReceived(m: com.google.firebase.messaging.RemoteMessage) {
        val n = m.getNotification() ?: return
        val c = m.getData()?.get("c")?.toLongOrNull() ?: 0L
        Push12.show(this, n.getTitle().orEmpty(), n.getBody().orEmpty(), c)
        // v46: and the channel on the phone is brought up to date (a notice shows in the Passkal channel at once).
        PushRefresh46.arrived(this, c)
    }
}

/** HUAWEI Push Kit (phones with HMS). Notification messages are shown by the system itself. */
class PasskalHmsService : com.huawei.hms.push.HmsMessageService() {
    override fun onNewToken(token: String) {
        Push12.onToken(this, "hms", token)
    }

    override fun onNewToken(token: String, bundle: Bundle) {
        Push12.onToken(this, "hms", token)
    }
}
