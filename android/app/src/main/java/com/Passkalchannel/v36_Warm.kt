// v36: what the start screen warms besides the channels' posts: the message lists of channels you run (so the
// inbox opens filled) and the stories of the channels you joined (the row at the top of the list).
// Each chat also keeps its last answer here, so opening it again shows the messages at once.
package com.Passkalchannel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object DmCache {
    private val threads = HashMap<Long, JSONArray>()
    private val chats = HashMap<String, JSONArray>()

    fun threads(ch: Long): JSONArray? = threads[ch]
    fun putThreads(ch: Long, a: JSONArray) {
        threads[ch] = a
    }

    private fun key(ch: Long, uid: String) = "$ch:$uid"
    fun chat(ch: Long, uid: String): JSONArray? = chats[key(ch, uid)]
    fun putChat(ch: Long, uid: String, items: List<JSONObject>) {
        if (chats.size > 60) chats.clear()
        chats[key(ch, uid)] = JSONArray().also { a -> items.filter { !it.optBoolean("local") }.takeLast(60).forEach { a.put(it) } }
    }

    fun drop(ch: Long, uid: String) {
        chats.remove(key(ch, uid))
    }
}

object Warm {
    private var lastAt = 0L

    fun start(ctx: Context) {
        if (!Backend.REMOTE || !Session.loggedIn(ctx)) return
        val now = System.currentTimeMillis()
        if (now - lastAt < 30_000L) return
        lastAt = now
        val app = ctx.applicationContext
        Demo.load(app)
        // Inboxes of the channels you run with messages switched on (a few, newest first).
        Demo.channels.filter { it.cloud && !it.preview && it.removed.isEmpty() && it.can("post") && ChExtra.dm(app, it.id) > 0 }
            .sortedByDescending { it.lastAt }.take(6)
            .forEach { ch ->
                Api.call(app, "POST", "/v1/dm/threads", JSONObject().put("channel", ch.id)) { r ->
                    r.data?.optJSONArray("threads")?.takeIf { r.ok }?.let { DmCache.putThreads(ch.id, it) }
                }
            }
        StoriesBar.warm(app)
    }
}
