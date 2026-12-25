// v37: a post's own link (passkalcom.web.app/p/<code>): "Copy post link" in the post's menu asks the server
// for the post's random code (made once, the same afterwards). Opening one asks the server which channel and
// post it is (only if you may read it), then the channel opens on that post.
package com.Passkalchannel

import org.json.JSONObject

object PostLinks {
    const val WEB = "https://passkal.cc.cd/p/"
    private val codeRx = Regex("^[A-Za-z0-9]{12}$")
    private val rx = Regex("^(?:https?://(?:passkal\\.cc\\.cd|passkalcom\\.web\\.app)/p/|passkal://p/)([A-Za-z0-9]{12})/?$", RegexOption.IGNORE_CASE)

    fun code(url: String): String? = rx.matchEntire(url.trim())?.groupValues?.get(1)

    fun matches(url: String): Boolean = code(url) != null

    private val codes = HashMap<String, String>()

    /** Asks for the link while the menu is open, so the copy itself is instant. */
    fun warm(a: V3Activity, ch: Channel, post: Post) {
        val key = "${ch.id}_${post.id}"
        if (codes.containsKey(key) || !ch.cloud || !post.cloud || post.pending != 0) return
        Api.call(a, "POST", "/v1/posts/link", JSONObject().put("channel", ch.id).put("id", post.id)) { r ->
            val c = r.data?.optString("code").orEmpty()
            if (r.ok && codeRx.matches(c)) codes[key] = c
        }
    }

    fun copy(a: V3Activity, ch: Channel, post: Post) {
        if (!ch.cloud || !post.cloud || post.pending != 0 || !Once.ok("post_link", 800)) return
        codes["${ch.id}_${post.id}"]?.let { return a.copyNote(WEB + it, Tx35.postLinkCopied) }
        Api.call(a, "POST", "/v1/posts/link", JSONObject().put("channel", ch.id).put("id", post.id)) { r ->
            if (a.isFinishing) return@call
            val c = r.data?.optString("code").orEmpty()
            if (!r.ok || !codeRx.matches(c)) return@call a.errorNote(Cloud.message(r.error ?: "network"))
            codes["${ch.id}_${post.id}"] = c
            a.copyNote(WEB + c, Tx35.postLinkCopied)
        }
    }

    fun open(a: V3Activity, code: String) {
        if (!codeRx.matches(code) || !Once.ok("post_link_open", 1200)) return
        Api.call(a, "POST", "/v1/posts/link_open", JSONObject().put("code", code)) { r ->
            if (a.isFinishing) return@call
            val d = r.data
            if (!r.ok || d == null) return@call a.errorNote(if (r.code == 404) Tx35.postLinkNone else Cloud.message(r.error ?: "network"))
            if (d.optBoolean("private")) return@call a.errorNote(Tx35.postLinkPrivate)
            val chId = d.optLong("channel")
            val pid = d.optInt("post")
            val user = d.optString("username")
            if (chId <= 0L || pid <= 0) return@call a.errorNote(Tx35.postLinkNone)
            val local = Demo.find(chId)
            if (local != null && local.removed.isEmpty()) return@call fetch(a, local, pid)
            if (user.isEmpty()) return@call a.errorNote(Tx35.postLinkPrivate)
            Cloud.search(a, user) { list ->
                if (a.isFinishing) return@search
                val found = list.firstOrNull { it.id == chId } ?: return@search a.errorNote(Tx35.postLinkNone)
                fetch(a, Cloud.openable(a, found), pid)
            }
        }
    }

    /** The post itself (it may be older than what the phone has), then the channel on it. */
    private fun fetch(a: V3Activity, ch: Channel, pid: Int) {
        Api.call(a, "POST", "/v1/posts/list", JSONObject().put("channel", ch.id).put("before", pid + 1)) { r ->
            if (a.isFinishing) return@call
            val arr = r.data?.optJSONArray("posts")
            var p: Post? = null
            if (r.ok && arr != null) for (k in 0 until arr.length()) {
                val o = arr.optJSONObject(k) ?: continue
                if (o.optInt("id") == pid) {
                    p = Cloud.postFromServer(a, o)
                    break
                }
            }
            val post = p ?: return@call a.errorNote(if (r.ok) Tx35.postLinkNone else Cloud.message(r.error ?: "network"))
            if (a is V3ChannelActivity && a.channelId == ch.id) return@call a.jumpHere(post)
            JumpTo.set(ch.id, post)
            ChannelGate.open(a, ch)
        }
    }
}
