// v63: end-to-end encrypted private channels. The keys never leave this phone (they sit sealed by the Android
// Keystore); the server only carries sealed blobs (see p33_mls.js on the server).
package com.Passkalchannel

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object MlsNative {
    val ok: Boolean by lazy { try { System.loadLibrary("mls_core"); true } catch (e: Throwable) { false } }
    external fun create(name: String): Long
    external fun load(state: ByteArray): Long
    external fun save(h: Long): ByteArray
    external fun keyPackage(h: Long): ByteArray
    external fun createGroup(h: Long): ByteArray
    external fun addMember(h: Long, gid: ByteArray, keyPackage: ByteArray): Array<ByteArray>
    external fun removeMember(h: Long, gid: ByteArray, index: Int): ByteArray
    external fun mergePending(h: Long, gid: ByteArray)
    external fun clearPending(h: Long, gid: ByteArray)
    external fun join(h: Long, welcome: ByteArray): ByteArray
    external fun encrypt(h: Long, gid: ByteArray, plain: ByteArray): ByteArray
    external fun decrypt(h: Long, gid: ByteArray, msg: ByteArray): ByteArray?
    external fun members(h: Long, gid: ByteArray): Int
    external fun close(h: Long)
}

/** The phone's secret state, sealed with a key that lives in the Android Keystore and cannot be taken out of it. */
private object MlsVault {
    private const val ALIAS = "passkal_mls_v1"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return g.generateKey()
    }

    fun seal(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return c.iv + c.doFinal(plain)
    }

    fun open(blob: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob.copyOfRange(0, 12)))
        return c.doFinal(blob, 12, blob.size - 12)
    }

    fun file(ctx: Context, uid: String) = File(ctx.filesDir, "mls_" + Hash6.sha256("mls|$uid").take(20) + ".bin")
}

object E2ee {
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var h = 0L
    private var who = ""

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun un(s: String) = Base64.decode(s, Base64.DEFAULT)

    val available: Boolean get() = MlsNative.ok

    /* ---- this phone's identity and what it keeps per channel ---- */

    private fun client(app: Context): Long {
        if (!MlsNative.ok) throw IllegalStateException("no_lib")
        val uid = Session.key(app)
        if (uid.isEmpty()) throw IllegalStateException("no_account")
        if (h != 0L && who == uid) return h
        if (h != 0L) MlsNative.close(h)
        val f = MlsVault.file(app, uid)
        h = 0L
        if (f.exists()) h = MlsNative.load(MlsVault.open(f.readBytes()))
        if (h == 0L) {
            h = MlsNative.create(uid)
            who = uid
            persist(app)
        }
        who = uid
        return h
    }

    private fun persist(app: Context) {
        val f = MlsVault.file(app, who)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeBytes(MlsVault.seal(MlsNative.save(h)))
        tmp.renameTo(f)
    }

    private fun prefs(app: Context) = app.getSharedPreferences("passkal_v63_mls", Context.MODE_PRIVATE)
    private fun k(ch: Channel, n: String) = "${Session.key(ch.let { appRef!! })}|${ch.id}|$n"
    private var appRef: Context? = null

    private fun gidOf(app: Context, ch: Channel): ByteArray? { appRef = app; return prefs(app).getString(k(ch, "gid"), null)?.let { un(it) } }
    private fun seqOf(app: Context, ch: Channel): Long { appRef = app; return prefs(app).getLong(k(ch, "seq"), 0L) }
    private fun epochOf(app: Context, ch: Channel): Long { appRef = app; return prefs(app).getLong(k(ch, "epoch"), 0L) }
    private fun setMeta(app: Context, ch: Channel, gid: ByteArray? = null, seq: Long? = null, epoch: Long? = null) {
        appRef = app
        val e = prefs(app).edit()
        gid?.let { e.putString(k(ch, "gid"), b64(it)) }
        seq?.let { e.putLong(k(ch, "seq"), it) }
        epoch?.let { e.putLong(k(ch, "epoch"), it) }
        e.apply()
    }

    private fun fail(done: (Any?, String?) -> Unit, e: Throwable, tag: String) {
        Watch.caught(e, "v63_E2ee.kt:$tag")
        val code = e.message.orEmpty()
        main.post { done(null, if (code == "no_lib" || code == "no_account" || code == "no_group" || code == "waiting") code else "network") }
    }

    /* ---- key packages: a few are always waiting on the server for whoever adds us ---- */

    fun topUp(ctx: Context) {
        val app = ctx.applicationContext
        if (!Backend.REMOTE || !MlsNative.ok) return
        exec.execute {
            try {
                val c = client(app)
                val (d, e) = Api.callSync(app, "/v1/mls/kp/count", JSONObject())
                if (e != null) return@execute
                if ((d?.optInt("left") ?: 0) >= 10) return@execute
                val arr = JSONArray()
                repeat(15) { arr.put(b64(MlsNative.keyPackage(c))) }
                persist(app)
                Api.callSync(app, "/v1/mls/kp/put", JSONObject().put("kps", arr))
            } catch (e: Throwable) { Watch.caught(e, "v63_E2ee.kt:topUp") }
        }
    }

    /* ---- a new sealed channel: its group is made here, by its owner ---- */

    fun makeGroup(ctx: Context, ch: Channel) {
        val app = ctx.applicationContext
        exec.execute {
            try {
                val c = client(app)
                if (gidOf(app, ch) != null) return@execute
                setMeta(app, ch, gid = MlsNative.createGroup(c), seq = 0, epoch = 0)
                persist(app)
                sendMetaNow(app, ch)
            } catch (e: Throwable) { Watch.caught(e, "v63_E2ee.kt:makeGroup") }
        }
    }

    /** The sealed name/description: sent on creation, after each member joins (they cannot read older log
     *  entries), and after an edit. The server only stores the generic title. */
    fun sendMeta(ctx: Context, ch: Channel) {
        val app = ctx.applicationContext
        exec.execute {
            try { sendMetaNow(app, ch) } catch (e: Throwable) { Watch.caught(e, "v63_E2ee.kt:sendMeta") }
        }
    }

    private fun sendMetaNow(app: Context, ch: Channel) {
        try {
            val gid = gidOf(app, ch) ?: return
            val c = client(app)
            val plain = JSONObject().put("v", 1).put("kind", "meta").put("title", ch.title).put("about", ch.about)
                .toString().toByteArray(Charsets.UTF_8)
            val sealed = MlsNative.encrypt(c, gid, plain)
            persist(app)
            Api.callSync(app, "/v1/mls/log/put", JSONObject().put("channel", ch.id).put("kind", "meta").put("data", b64(sealed)))
        } catch (e: Throwable) { Watch.caught(e, "v63_E2ee.kt:sendMetaNow") }
    }

    /* ---- the log: join when a welcome is waiting, then read what is new ---- */

    private class Got(val posts: List<Post>, val waiting: Boolean, val identity: Boolean = false)

    private fun catchUp(app: Context, ch: Channel): Got {
        val c = client(app)
        var gid = gidOf(app, ch)
        if (gid == null) {
            val (w, e) = Api.callSync(app, "/v1/mls/welcome/get", JSONObject().put("channel", ch.id))
            val data = w?.optString("data").orEmpty()
            if (e != null) throw IllegalStateException(if (e == "private" || e == "not_found") "waiting" else "network")
            if (data.isEmpty()) return Got(emptyList(), true)
            gid = MlsNative.join(c, un(data))
            setMeta(app, ch, gid = gid, seq = 0, epoch = 0)
            persist(app)
            Api.callSync(app, "/v1/mls/welcome/ack", JSONObject().put("channel", ch.id))
        }
        val out = ArrayList<Post>()
        var identity = false
        var seq = seqOf(app, ch)
        while (true) {
            val (d, e) = Api.callSync(app, "/v1/mls/log/since", JSONObject().put("channel", ch.id).put("after", seq))
            if (e != null || d == null) throw IllegalStateException(if (e == "private") "waiting" else "network")
            val items = d.optJSONArray("items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val o = items.getJSONObject(i)
                val s = o.getLong("seq")
                val mine = o.optString("by") == Session.key(app)
                if (!mine) {
                    try {
                        val plain = MlsNative.decrypt(c, gid, un(o.getString("data")))
                        if (plain != null && o.optString("kind") == "msg") {
                            val j = JSONObject(String(plain, Charsets.UTF_8))
                            out.add(Post(s.toInt(), o.optLong("at") / 1000L, j.optString("t")).also { it.cloud = true })
                        } else if (plain != null && o.optString("kind") == "meta") {
                            val j = JSONObject(String(plain, Charsets.UTF_8))
                            val t = j.optString("title")
                            if (t.isNotEmpty() && (t != ch.title || j.optString("about") != ch.about)) {
                                ch.title = t
                                ch.about = j.optString("about")
                                identity = true
                            }
                        }
                    } catch (e2: Throwable) {
                        // before we joined, or a copy we have already applied: nothing to read here
                    }
                }
                seq = s
            }
            setMeta(app, ch, seq = seq)
            if (items.length() < 100) {
                setMeta(app, ch, epoch = d.optLong("epoch"))
                break
            }
        }
        persist(app)
        return Got(out, false, identity)
    }

    /** Called for a sealed channel in place of the ordinary posts list: done(true) = something new on screen. */
    fun sync(ctx: Context, ch: Channel, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        exec.execute {
            try {
                val g = catchUp(app, ch)
                val rxs = HashMap<Int, Post>()
                if (!g.waiting) {
                    val (pl, pe) = Api.callSync(app, "/v1/posts/list", JSONObject().put("channel", ch.id))
                    val arr = pl?.optJSONArray("posts")
                    if (pe == null && arr != null) for (i in 0 until arr.length()) {
                        val sp = Cloud.postFromServer(app, arr.getJSONObject(i))
                        rxs[sp.id] = sp
                    }
                }
                main.post {
                    ch.e2eeWait = g.waiting
                    var rxChanged = false
                    for (p in ch.posts) rxs[p.id]?.let { sp ->
                        if (p.rx != sp.rx || p.myRx != sp.myRx) { p.rx = sp.rx; p.myRx = sp.myRx; rxChanged = true }
                    }
                    var changed = false
                    for (p in g.posts) if (ch.posts.none { it.id == p.id }) { rxs[p.id]?.let { sp -> p.rx = sp.rx; p.myRx = sp.myRx }; ch.posts.add(p); changed = true }
                    if ((rxChanged || g.identity) && !changed) { ch.version++; Demo.save(app); done(true); return@post }
                    if (changed) {
                        ch.posts.sortBy { it.id }
                        ch.posts.lastOrNull()?.let { l ->
                            ch.lastPid = l.id
                            ch.topPid = maxOf(ch.topPid, l.id)
                            ch.lastAt = l.date * 1000L
                        }
                        ch.version++
                        Demo.save(app)
                    }
                    done(changed)
                }
            } catch (e: Throwable) {
                Watch.caught(e, "v63_E2ee.kt:sync")
                main.post {
                    if (e.message == "waiting") ch.e2eeWait = true
                    done(false)
                }
            }
        }
    }

    /* ---- a sealed post ---- */

    fun send(ctx: Context, ch: Channel, text: String, done: (Post?, String?) -> Unit) {
        val app = ctx.applicationContext
        exec.execute {
            try {
                val g = catchUp(app, ch)
                val gid = gidOf(app, ch)
                if (g.waiting || gid == null) throw IllegalStateException("waiting")
                val c = client(app)
                val plain = JSONObject().put("v", 1).put("t", text).toString().toByteArray(Charsets.UTF_8)
                val sealed = MlsNative.encrypt(c, gid, plain)
                persist(app)
                val (d, e) = Api.callSync(app, "/v1/mls/log/put", JSONObject().put("channel", ch.id).put("kind", "msg").put("data", b64(sealed)))
                if (e != null || d == null) throw IllegalStateException(if (e == "busy") "busy" else "network")
                val p = Post(d.getInt("seq"), System.currentTimeMillis() / 1000L, text).also { it.cloud = true }
                main.post {
                    for (x in g.posts) if (ch.posts.none { it.id == x.id }) ch.posts.add(x)
                    done(p, null)
                }
            } catch (e: Throwable) {
                Watch.caught(e, "v63_E2ee.kt:send")
                val m = e.message.orEmpty()
                main.post { done(null, if (m == "waiting" || m == "busy" || m == "no_lib") m else "network") }
            }
        }
    }

    /* ---- the owner or an admin lets a person in: the change goes on the log, the welcome goes to them ---- */

    fun add(ctx: Context, ch: Channel, uid: String, done: (String?) -> Unit) {
        val app = ctx.applicationContext
        exec.execute {
            var err: String? = null
            try {
                var tries = 0
                while (true) {
                    val g = catchUp(app, ch)
                    val gid = gidOf(app, ch)
                    if (g.waiting || gid == null) throw IllegalStateException("waiting")
                    val c = client(app)
                    val (kd, ke) = Api.callSync(app, "/v1/mls/kp/take", JSONObject().put("channel", ch.id).put("uid", uid))
                    if (ke != null || kd == null) throw IllegalStateException(if (ke == "no_key") "no_key" else "network")
                    val r = MlsNative.addMember(c, gid, un(kd.getString("kp")))
                    val (_, pe) = Api.callSync(app, "/v1/mls/log/put", JSONObject().put("channel", ch.id).put("kind", "commit").put("data", b64(r[0])).put("epoch", epochOf(app, ch)))
                    if (pe != null) {
                        MlsNative.clearPending(c, gid)
                        persist(app)
                        if ((pe == "epoch" || pe == "busy") && tries++ < 2) continue
                        throw IllegalStateException("network")
                    }
                    MlsNative.mergePending(c, gid)
                    setMeta(app, ch, epoch = epochOf(app, ch) + 1)
                    persist(app)
                    var sent = false
                    repeat(3) {
                        if (!sent) sent = Api.callSync(app, "/v1/mls/welcome/put", JSONObject().put("channel", ch.id).put("to", uid).put("data", b64(r[1]))).second == null
                    }
                    if (!sent) throw IllegalStateException("network")
                    sendMetaNow(app, ch)
                    break
                }
            } catch (e: Throwable) {
                Watch.caught(e, "v63_E2ee.kt:add")
                val m = e.message.orEmpty()
                err = if (m == "no_key" || m == "waiting" || m == "no_lib") m else "network"
            }
            main.post { done(err) }
        }
    }
}
