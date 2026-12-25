package com.Passkalchannel

import android.content.Context
import org.json.JSONObject

/**
 * The call button of a channel, known before the channel opens: the list warms every channel's call state
 * in the background (one short question each), and the button draws at once from that copy.
 */
object RoomWarm {
    class Entry(val at: Long, val enabled: Boolean, val live: Boolean, val host: Boolean, val type: String, val count: Int)

    private val map = HashMap<Long, Entry>()
    private val asking = HashSet<Long>()
    private const val FRESH = 90_000L

    fun get(ch: Long): Entry? = synchronized(map) { map[ch]?.takeIf { System.currentTimeMillis() - it.at < FRESH } }

    fun put(ch: Long, d: JSONObject) {
        synchronized(map) {
            if (map.size > 200) map.clear()
            map[ch] = Entry(System.currentTimeMillis(), d.optBoolean("enabled"), d.optBoolean("live"), d.optBoolean("host"), d.optString("type", "open"), d.optInt("count"))
        }
    }

    fun clear() {
        synchronized(map) { map.clear() }
    }

    fun warm(ctx: Context, ch: Channel) {
        if (!Backend.REMOTE || !ch.cloud || ch.removed.isNotEmpty() || get(ch.id) != null) return
        synchronized(asking) { if (!asking.add(ch.id)) return }
        Api.call(ctx.applicationContext, "POST", "/v1/rooms/status", JSONObject().put("channel", ch.id)) { r ->
            synchronized(asking) { asking.remove(ch.id) }
            val d = r.data
            if (r.ok && d != null) put(ch.id, d)
        }
    }

    fun all(ctx: Context) {
        if (!Backend.REMOTE || !Session.loggedIn(ctx)) return
        Demo.channels.filter { it.cloud && !it.preview && it.removed.isEmpty() }
            .sortedByDescending { it.lastAt }
            .take(15)
            .forEach { warm(ctx, it) }
    }
}
