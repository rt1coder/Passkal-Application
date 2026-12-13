package com.Passkalchannel

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.concurrent.Executors

object AppAttest {
    private val pool = Executors.newSingleThreadExecutor()
    private val lock = Any()
    @Volatile private var doneFor = ""
    @Volatile private var lastTry = 0L

    fun soon(ctx: Context) {
        val app = ctx.applicationContext
        if (!Session.loggedIn(app) || doneFor == Session.key(app)) return
        pool.execute { runSync(app) }
    }

    fun runSync(ctx: Context): Boolean = synchronized(lock) {
        val app = ctx.applicationContext
        val uid = Session.key(app)
        if (uid.isEmpty() || Build.VERSION.SDK_INT < 24) return@synchronized false
        if (doneFor == uid) return@synchronized true
        if (System.currentTimeMillis() - lastTry < 5_000L) return@synchronized false
        lastTry = System.currentTimeMillis()
        val n = Api.callSync(app, "/v1/attest/nonce", JSONObject()).first?.optString("nonce").orEmpty()
        if (n.length != 64) return@synchronized false
        val alias = "passkal_att_" + System.currentTimeMillis()
        val chain = try {
            val nonce = ByteArray(32) { i -> n.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
            val g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            g.initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setAttestationChallenge(nonce)
                .build())
            g.generateKeyPair()
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val certs = ks.getCertificateChain(alias)
            val arr = JSONArray()
            certs?.forEach { arr.put(Base64.encodeToString(it.encoded, Base64.NO_WRAP)) }
            try { ks.deleteEntry(alias) } catch (e: Throwable) {}
            arr
        } catch (e: Throwable) {
            Watch.caught(e, "v20_Attest.kt:key")
            null
        } ?: return@synchronized false
        if (chain.length() < 2) return@synchronized false
        val r = Api.callSync(app, "/v1/attest/verify", JSONObject().put("chain", chain))
        val d = r.first ?: return@synchronized false
        val access = d.optString("access")
        if (access.isNotEmpty()) Tokens.set(app, uid, access, d.optLong("ttl", 600), null)
        doneFor = uid
        true
    }

    fun reset() {
        doneFor = ""
    }

    fun fresh(ctx: Context): Boolean {
        doneFor = ""
        return runSync(ctx)
    }
}
