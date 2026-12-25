// v6 core: every limit in one place, hashing, the device signature, the token vault and the API
// client. Nothing on this phone is trusted: these limits are only for showing messages quickly,
// the Passkal server (Cloudflare Worker) checks every one of them again and has the last word.
package com.Passkalchannel

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/** All Passkal limits. The server repeats each one; these copies only drive the on-screen messages. */
object Rules6 {
    /** One file, any type except video: 20 MB. */
    const val FILE_MAX_BYTES = 20L * 1024L * 1024L

    /** A picture bigger than this (bytes or pixels) is dropped silently, without a message. */
    // Big pictures are shrunk by the app (never decoded at full size); only absurd ones are refused.
    const val IMAGE_MAX_BYTES = 50L * 1024L * 1024L
    const val IMAGE_MAX_PIXELS = 150_000_000L
    const val IMAGE_MAX_SIDE = 20_000

    /** Pictures are re-drawn and saved at most this many pixels on the long side. */
    const val IMAGE_OUT_SIDE = 2048

    /** Pictures one account may post per day, across all of its channels. */
    const val PHOTOS_PER_DAY = 20

    const val CHANNELS_PER_ACCOUNT = 10
    const val ACCOUNTS_PER_DEVICE = 2
    const val PINS_MAX = 3
    const val SEARCH_MAX = 60
    const val USERNAME_MIN = 5
    const val REPORT_NOTE_MAX = 300

    /** Files (not pictures): off for now. The server refuses them too. */
    const val FILES_ON = true
}

object Hash6 {
    fun sha256(bytes: ByteArray): String {
        val d = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(d.size * 2)
        for (b in d) sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        return sb.toString()
    }

    fun sha256(text: String): String = sha256(text.toByteArray(Charsets.UTF_8))
}

/**
 * The phone's signature for the server: a hash only, the parts it is made from never leave the phone.
 * Same phone + same app = same value, also after reinstalling. A factory reset gives a new one, so
 * the server uses it only to limit new accounts per phone; it never locks anyone out on its own.
 */
object DeviceSig {
    @Volatile private var cached: String? = null

    fun hash(ctx: Context): String {
        cached?.let { return it }
        @SuppressLint("HardwareIds")
        val androidId = try {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        } catch (e: Throwable) { Watch.caught(e, "v6_Core.kt:78");
            ""
        }
        val h = Hash6.sha256("passkal-device-v1|$androidId|${appSignature(ctx)}|${Build.MANUFACTURER}|${Build.MODEL}")
        cached = h
        return h
    }

    /** "Samsung SM-A515F" — shown to you later in "your devices". */
    fun name(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(60)

    /** Hash of the certificate this app is signed with. A rebuilt copy has a different one, so the server refuses it. */
    @Suppress("DEPRECATION")
    fun appSignature(ctx: Context): String = try {
        val pm = ctx.packageManager
        val certs = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            info.signingInfo?.apkContentsSigners?.map { it.toByteArray() }
        } else {
            pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures?.map { it.toByteArray() }
        }
        certs?.firstOrNull()?.let { Hash6.sha256(it) }.orEmpty()
    } catch (e: Throwable) { Watch.caught(e, "v6_Core.kt:100");
        ""
    }
}

/**
 * Small secrets (the sign-in refresh token) are locked with a key that lives inside Android's
 * key store and can't be copied off the phone. Android 5-5.1 has no such key store: plain private storage.
 */
object Vault {
    private const val ALIAS = "passkal_vault_v1"
    private const val PREFS = "passkal_vault"

    private fun key(): SecretKey? {
        if (Build.VERSION.SDK_INT < 23) return null
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
                generateKey()
            }
        } catch (e: Throwable) { Watch.caught(e, "v6_Core.kt:127");
            null
        }
    }

    fun put(ctx: Context, name: String, value: String?) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (value == null) {
            p.remove(name).apply()
            return
        }
        val k = key()
        val stored = if (k == null) {
            "p:" + value
        } else {
            try {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.ENCRYPT_MODE, k)
                val out = c.doFinal(value.toByteArray(Charsets.UTF_8))
                "g:" + Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(out, Base64.NO_WRAP)
            } catch (e: Throwable) { Watch.caught(e, "v6_Core.kt:147");
                null
            }
        }
        if (stored == null) p.remove(name) else p.putString(name, stored)
        p.apply()
    }

    fun get(ctx: Context, name: String): String? {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(name, null) ?: return null
        return try {
            when {
                raw.startsWith("p:") -> raw.substring(2)
                raw.startsWith("g:") -> {
                    val parts = raw.split(":")
                    val k = key() ?: return null
                    val c = Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, Base64.decode(parts[1], Base64.NO_WRAP)))
                    String(c.doFinal(Base64.decode(parts[2], Base64.NO_WRAP)), Charsets.UTF_8)
                }
                else -> null
            }
        } catch (e: Throwable) { Watch.caught(e, "v6_Core.kt:169");
            null
        }
    }
}

/** Where the app gets its answers: this phone (demo) or the Passkal server. */
object Backend {
    /** false until the Cloudflare Worker is live; then true, and every decision comes from the server. */
    const val REMOTE = true

    /** Reports go to the server from its "reports" step on; until then they wait on the phone. */
    const val REMOTE_REPORTS = true

    /** The Worker's address, https only. */
    const val API_BASE = "https://passkalapp.passkalapp.workers.dev"
}

/**
 * Sign-in tokens. The access token lives only in memory and expires after minutes; the refresh token
 * (one per account) is locked in the [Vault]. The Passkal key itself is never kept on the phone.
 */
object Tokens {
    @Volatile private var access: String? = null
    @Volatile private var accessUntil = 0L
    @Volatile private var accessUid: String? = null
    @Volatile private var pendingUid: String? = null

    fun access(uid: String): String? =
        if (uid == accessUid && System.currentTimeMillis() < accessUntil - 30_000L) access else null

    fun set(ctx: Context, uid: String, accessToken: String, ttlSec: Long, refresh: String?) {
        access = accessToken
        accessUid = uid
        accessUntil = System.currentTimeMillis() + ttlSec * 1000L
        if (refresh != null) Vault.put(ctx, "refresh_$uid", refresh)
    }

    fun refresh(ctx: Context, uid: String): String? = Vault.get(ctx, "refresh_$uid")

    fun expire(uid: String) {
        if (uid == accessUid) accessUntil = 0L
    }

    fun clear(ctx: Context, uid: String) {
        if (uid == accessUid) {
            access = null
            accessUid = null
            accessUntil = 0L
        }
        Vault.put(ctx, "refresh_$uid", null)
    }

    /** The server's account id from the last sign-in, used once by [Session.save]. */
    fun setPendingUid(uid: String) {
        pendingUid = uid
    }

    fun takePendingUid(): String? {
        val u = pendingUid
        pendingUid = null
        return u
    }
}

class ApiResult(val ok: Boolean, val code: Int, val data: JSONObject?, val error: String?)

/** The server closed the session (expired / closed elsewhere): back to sign-in, once, with a message. */
object SessionEnd {
    @Volatile private var handling = false

    fun ended(ctx: Context, uid: String) {
        val app = ctx.applicationContext
        Handler(Looper.getMainLooper()).post {
            if (handling || Session.key(app) != uid || !Session.loggedIn(app)) return@post
            handling = true
            Watch.warn("session_ended", "refresh refused (401)")
            Session.logOut(app)
            Demo.reset()
            android.widget.Toast.makeText(app, Tx6.sessionEnded, android.widget.Toast.LENGTH_LONG).show()
            app.startActivity(android.content.Intent(app, V3LoginActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
            handling = false
        }
    }
}

/**
 * The only way the app talks to the server. Every request carries a short-lived access token, the
 * phone signature, the app signature and a one-time request id (the server refuses a replayed id).
 * https only, 10 s to connect, 20 s to read, answers over 1 MB are cut off.
 */
object Api {
    private val pool = Executors.newFixedThreadPool(3)

    /** Sending (a post, a comment, a reaction) never waits behind lists and counters being read. */
    private val fast = Executors.newFixedThreadPool(3)
    private val fastPaths = setOf("/v1/posts/create", "/v1/posts/edit", "/v1/posts/delete", "/v1/comments/add", "/v1/comments/react", "/v1/posts/react", "/v1/media/upload")
    private val main = Handler(Looper.getMainLooper())
    private const val MAX_ANSWER = 1024 * 1024

    /** [asUid]: the account the request is for (default: the current one, read now, not later). */
    fun call(
        ctx: Context, method: String, path: String, body: JSONObject?, auth: Boolean = true,
        asUid: String? = null, done: (ApiResult) -> Unit,
    ) {
        val app = ctx.applicationContext
        val uid = asUid ?: Session.key(app)
        (if (path in fastPaths) fast else pool).execute {
            val t0 = android.os.SystemClock.elapsedRealtime()
            var r = once(app, method, path, body, if (auth) uid else null)
            // v35: "locked" for a request sent before the lock was opened: old news, send it again with the new token.
            if (auth && r.code == 423 && r.error == "locked" && LockClock.stale(t0)) r = once(app, method, path, body, uid)
            if (auth && r.code == 401 && refreshNow(app, uid)) r = once(app, method, path, body, uid)
            if (auth && r.code == 403 && r.error == "attest_required" && AppAttest.fresh(app)) r = once(app, method, path, body, uid)
            // Banned: signed out at once (the key then shows the ban in red).
            if (auth && r.code == 403 && r.error == "banned") BanEnd.banned(app)
            // 2F key: this session is locked; the lock screen opens (the server refuses everything else).
            if (auth && r.code == 423 && r.error == "locked") LockGate.hit(app, t0)
            // v45: "too fast": the seconds to wait, for the message that says so.
            if (r.error == "slow_down") SlowDown45.note(r.data)
            main.post { done(r) }
        }
    }

    /** New access token from the refresh token (blocking; call off the UI thread). */
    private val refreshLock = Any()

    /**
     * One renewal at a time: requests that need a new token at the same moment wait for the first
     * one and then use its token (the server would see the same refresh token twice otherwise).
     */
    fun refreshNow(ctx: Context, uid: String): Boolean = synchronized(refreshLock) {
        if (Tokens.access(uid) != null) return@synchronized true
        val refresh = Tokens.refresh(ctx, uid) ?: return@synchronized false
        val r = once(ctx, "POST", "/v1/auth/refresh", JSONObject().put("refresh", refresh), null)
        val d = r.data
        if (!r.ok || d == null) {
            if (r.code == 401) {
                // The server closed this session: sign in again with the key.
                Tokens.clear(ctx, uid)
                SessionEnd.ended(ctx, uid)
            } else if (r.code == 403 && r.error == "banned") {
                Tokens.clear(ctx, uid)
                BanEnd.banned(ctx)
            }
            return@synchronized false
        }
        Tokens.set(ctx, uid, d.optString("access"), d.optLong("ttl", 600), d.optString("refresh").ifEmpty { null })
        true
    }

    /** The same request as [call], waiting for the answer (off the UI thread only): (data, error). */
    fun callSync(ctx: Context, path: String, body: JSONObject): Pair<JSONObject?, String?> {
        val app = ctx.applicationContext
        val uid = Session.key(app)
        var r = once(app, "POST", path, body, uid)
        if (r.code == 401 && refreshNow(app, uid)) r = once(app, "POST", path, body, uid)
        if (r.code == 403 && r.error == "attest_required" && AppAttest.fresh(app)) r = once(app, "POST", path, body, uid)
        if (r.code == 423 && r.error == "locked") LockGate.hit(app)
        if (r.code == 0) return Pair(null, "network")
        return if (r.ok) Pair(r.data ?: JSONObject(), null) else Pair(null, r.error ?: "network")
    }

    /** One piece of a video (8 MB at most); the piece's tag, or null to try again. */
    fun uploadPart(ctx: Context, id: String, n: Int, bytes: ByteArray, path: String = "/v1/video/part", sent: (Long) -> Unit): String? {
        val app = ctx.applicationContext
        val uid = Session.key(app)
        for (attempt in 0..1) {
            val token = Tokens.access(uid) ?: (if (refreshNow(app, uid)) Tokens.access(uid) else null) ?: return null
            var conn: HttpURLConnection? = null
            try {
                conn = URL(Backend.API_BASE + path).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 15_000
                conn.readTimeout = 90_000
                conn.instanceFollowRedirects = false
                conn.doOutput = true
                stamp(app, conn)
                conn.setRequestProperty("Authorization", "Bearer $token")
                conn.setRequestProperty("X-Id", id)
                conn.setRequestProperty("X-Part", n.toString())
                conn.setRequestProperty("Content-Type", "application/octet-stream")
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { o ->
                    var off = 0
                    var last = 0L
                    while (off < bytes.size) {
                        val len = minOf(64 * 1024, bytes.size - off)
                        o.write(bytes, off, len)
                        off += len
                        val now = System.currentTimeMillis()
                        if (now - last > 120) {
                            last = now
                            sent(off.toLong())
                        }
                    }
                }
                val code = conn.responseCode
            // v35: every answer carries the newest version on the site: an update shows within moments, even mid-use.
            conn.getHeaderField("X-App-Latest")?.toLongOrNull()?.let { if (it > UpdateGate.version(ctx)) UpdateFlow.newer(it) }
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                if (code == 401 && attempt == 0) {
                    Tokens.expire(uid)
                    continue
                }
                if (code !in 200..299) return null
                return JSONObject(text).optString("etag").ifEmpty { null }
            } catch (e: Throwable) {
                Watch.caught(e, "v6_Core.kt:uploadPart")
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    /** One request; [uid] = sign it as this account (null = no sign-in needed). */
    /** The headers every request carries (phone, app signature, one-time id, language). */
    fun stamp(ctx: Context, conn: HttpURLConnection) {
        conn.setRequestProperty("X-Device", DeviceSig.hash(ctx))
        // v35: the DRM id's salted hash (see DrmId); the server alone decides what it means.
        DrmId.header(ctx)?.let { conn.setRequestProperty("X-Dev-W", it) }
        conn.setRequestProperty("X-App-Sig", DeviceSig.appSignature(ctx))
        conn.setRequestProperty("X-App-Ver", UpdateGate.version(ctx).toString())
        conn.setRequestProperty("X-Request-Id", UUID.randomUUID().toString())
        conn.setRequestProperty("X-Lang", if (Lang.isArabic(ctx)) "ar" else "en")
    }

    private fun once(ctx: Context, method: String, path: String, body: JSONObject?, uid: String?): ApiResult {
        if (!Backend.API_BASE.startsWith("https://")) return ApiResult(false, 0, null, "no_server")
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(Backend.API_BASE + path).openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            stamp(ctx, conn)
            if (uid != null) {
                val token = Tokens.access(uid) ?: return ApiResult(false, 401, null, "token_expired")
                conn.setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_ANSWER) break
                    out.write(buf, 0, n)
                }
                out.toString("UTF-8")
            }.orEmpty()
            val json = try {
                JSONObject(text)
            } catch (e: Throwable) { Watch.caught(e, "v6_Core.kt:318");
                null
            }
            if (code >= 500 || code == 0) Watch.net(path, code, json?.optString("error"))
            if (code == 426 && json?.optString("error") == "update_required") UpdateGate.hit()
            if (code == 403 && json?.optString("error") == "unofficial_app") UpdateGate.hit()
            if ((code == 503 && json?.optString("error") == "maintenance") || (code == 403 && json?.optString("error") == "feature_off")) Features.fromError(ctx, json?.optString("error"), json)
            ApiResult(code in 200..299, code, json, json?.optString("error")?.ifEmpty { null })
        } catch (e: Throwable) { Watch.caught(e, "v6_Core.kt:322");
            conn?.disconnect()
            ApiResult(false, 0, null, "network")
        }
    }
}

/** Pictures posted today by this account (UTC day). The server keeps the real count. */
object DailyPhotos {
    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v6_daily_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)
    private fun today(): Long = System.currentTimeMillis() / 86_400_000L

    fun used(ctx: Context): Int {
        val p = p(ctx)
        return if (p.getLong("day", -1) == today()) p.getInt("count", 0) else 0
    }

    fun left(ctx: Context): Int = (Rules6.PHOTOS_PER_DAY - used(ctx)).coerceAtLeast(0)

    fun add(ctx: Context, n: Int) {
        if (n <= 0) return
        p(ctx).edit().putLong("day", today()).putInt("count", used(ctx) + n).apply()
    }
}
