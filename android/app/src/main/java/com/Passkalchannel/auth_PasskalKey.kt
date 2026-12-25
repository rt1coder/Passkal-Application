// The 64-character Passkal key: where it comes from, how accounts are found by key, how it is shown.
package com.Passkalchannel

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.security.SecureRandom
import java.util.Locale
import org.json.JSONObject

class PasskalAccount(val firstName: String, val lastName: String, val key: String)

/** Where keys come from and where accounts are looked up. Local now, Firebase later. */
interface PasskalKeySource {
    /** New account: must call [done] on the main thread with a 64-char lowercase hex key, or an error. */
    fun create(firstName: String, lastName: String, done: (key: String?, error: String?) -> Unit)

    /** "Log in with Passkal": calls [done] with the account that owns [key], or null if none. */
    fun find(key: String, done: (account: PasskalAccount?, error: String?) -> Unit)
}

/**
 * Demo source (until the server is live): makes the key on the phone (32 random bytes = 64 hex
 * characters) and files the account under a one-way hash of the key, never the key itself, the same
 * way the server does. At most [Rules6.ACCOUNTS_PER_DEVICE] new accounts per phone.
 */
class LocalKeySource(private val ctx: Context) : PasskalKeySource {
    private val prefs get() = ctx.getSharedPreferences("passkal_accounts", Context.MODE_PRIVATE)
    private val device get() = ctx.getSharedPreferences("passkal_device", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    override fun create(firstName: String, lastName: String, done: (key: String?, error: String?) -> Unit) {
        // Accounts made before this counter existed count too.
        val made = maxOf(device.getInt("created", 0), prefs.all.size)
        if (made >= Rules6.ACCOUNTS_PER_DEVICE) {
            main.postDelayed({ done(null, Tx6.deviceAccountLimit) }, 600)
            return
        }
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val key = bytes.joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
        val json = JSONObject().put("first_name", firstName).put("last_name", lastName)
        prefs.edit().putString(Session.idForKey(key), json.toString()).apply()
        device.edit().putInt("created", made + 1).apply()
        main.postDelayed({ done(key, null) }, 900)
    }

    override fun find(key: String, done: (account: PasskalAccount?, error: String?) -> Unit) {
        val raw = prefs.getString(Session.idForKey(key), null)
        val account = raw?.let {
            try {
                val o = JSONObject(it)
                PasskalAccount(o.optString("first_name"), o.optString("last_name"), key)
            } catch (e: Throwable) { Watch.caught(e, "auth_PasskalKey.kt:54");
                null
            }
        }
        main.postDelayed({ done(account, null) }, 1100)
    }
}

/**
 * Server source: the Worker makes the key, keeps only its keyed hash (HMAC) in Firestore, counts
 * accounts per phone signature and hands back short-lived tokens. The key travels once, over https.
 */
class RemoteKeySource(private val ctx: Context) : PasskalKeySource {
    private fun device() = JSONObject().put("hash", DeviceSig.hash(ctx)).put("name", DeviceSig.name())

    private fun keep(d: JSONObject) {
        val uid = d.optString("uid")
        // The account has a 2F key lock: the lock screen comes first, with a red note saying why.
        if (d.optBoolean("locked") && uid.isNotEmpty()) LockState.loginLocked(ctx, uid)
        Tokens.setPendingUid(uid)
        Tokens.set(ctx, uid, d.optString("access"), d.optLong("ttl", 600), d.optString("refresh").ifEmpty { null })
    }

    override fun create(firstName: String, lastName: String, done: (key: String?, error: String?) -> Unit) {
        val body = JSONObject().put("first_name", firstName).put("last_name", lastName).put("device", device())
        // v44: the ticket from the e-mailed code (one Gmail = one account).
        if (SignupMail.ticket.isNotEmpty()) body.put("email_ticket", SignupMail.ticket)
        // v45: what the phone says about itself (the server refuses virtual phones with "virtual_device").
        DeviceProbe45.get(ctx) { dev ->
            body.put("dev", dev)
            Api.call(ctx, "POST", "/v1/accounts", body, auth = false) { r ->
                val d = r.data
                if (r.ok && d != null && PasskalKey.isValid(d.optString("key"))) {
                    keep(d)
                    done(d.optString("key"), null)
                } else {
                    // A banned phone can't start over: the server says "banned_device".
                    done(null, if (r.error == "email_required" || r.error == "email_used") Tx44.error(r.error) else Tx6.serverError(r.error))
                }
            }
        }
    }

    override fun find(key: String, done: (account: PasskalAccount?, error: String?) -> Unit) {
        val body = JSONObject().put("key", key).put("device", device())
        Api.call(ctx, "POST", "/v1/auth/key", body, auth = false) { r ->
            val d = r.data
            when {
                r.ok && d != null -> {
                    keep(d)
                    done(PasskalAccount(d.optString("first_name"), d.optString("last_name"), key), null)
                }
                r.code == 404 -> done(null, null)
                // The key belongs to a banned account (or this phone is banned): the box turns red.
                r.code == 403 && (r.error == "banned" || r.error == "banned_device") -> done(null, BANNED_PREFIX + Tx6.serverError(r.error))
                else -> done(null, Tx6.serverError(r.error))
            }
        }
    }
}

/** An error that starts with this = a ban (shown in red under the key box, not as a passing note). */
const val BANNED_PREFIX = "\u0001ban:"

object PasskalKey {
    const val LENGTH = 64

    private var current: PasskalKeySource? = null

    /** Picks where keys come from; [Backend.REMOTE] switches from this phone to the server. */
    fun use(source: PasskalKeySource) {
        current = source
    }

    fun source(ctx: Context): PasskalKeySource = current ?: (
        if (Backend.REMOTE) RemoteKeySource(ctx.applicationContext) else LocalKeySource(ctx.applicationContext)
    ).also { current = it }

    private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    /** Keeps only hex characters, lowercased (drops spaces / new lines from a paste). */
    fun clean(text: CharSequence): String = text.filter { isHex(it) }.toString().lowercase(Locale.US)

    fun isValid(key: String): Boolean = key.length == LENGTH && key.all { isHex(it) }

    /** 4 lines x 4 groups of 4, e.g. "a3f9 0c1e 7b2d 4e8a". */
    fun grouped(key: String): String =
        key.chunked(16).joinToString("\n") { line -> line.chunked(4).joinToString(" ") }

    /** Short form for the profile: "a3f9 0c1e ••• 7b2d 4e8a". */
    fun masked(key: String): String =
        if (key.length < 16) key else "${key.take(4)} ${key.substring(4, 8)} ••• ${key.takeLast(8).take(4)} ${key.takeLast(4)}"
}

// The server side (Cloudflare Worker + Firestore) is described in PASSKAL_SERVER_PLAN_AR.md.
