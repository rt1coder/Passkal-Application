// v45: notices from the Passkal team to one person only. They come with the first page of the Passkal channel
// (/v1/posts/list → "notices": [{nid, text, date}], newest first) and show inside that channel like its posts,
// in date order with them, marked "only you can see this". They are never real posts: a negative number that no
// post can have, no views, reactions, comments, links, pins or edits. The person can delete one (/v1/notices/delete).
package com.Passkalchannel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object Notices45 {
    const val CHANNEL = 999999999999L
    private const val P = "passkal_v45_notices"

    /** The notices of each account on this phone (oldest first), as shown. */
    private val shown = HashMap<String, List<Post>>()

    fun isFor(ch: Channel): Boolean = ch.official || ch.id == CHANNEL

    private fun valid(nid: String): Boolean = Regex("^n[A-Za-z0-9]{19}$").matches(nid)

    /** A number below zero (posts are numbered from 1), the same for the same notice. */
    private fun idOf(nid: String): Int = -1 - (nid.hashCode() and 0x3FFFFFFF)

    private fun make(nid: String, text: String, date: Long): Post =
        Post(id = idOf(nid), date = date, text = text).also { it.notice = nid }

    private fun who(ctx: Context): String = Session.key(ctx).take(16)

    /** This account's notices, oldest first (kept on the phone, so they show before the server answers). */
    fun of(ctx: Context): List<Post> {
        val me = who(ctx)
        if (me.isEmpty()) return emptyList()
        shown[me]?.let { return it }
        val list = ArrayList<Post>()
        try {
            val raw = ctx.applicationContext.getSharedPreferences(P, Context.MODE_PRIVATE).getString("n_$me", null)
            if (raw != null) {
                val a = JSONArray(raw)
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    val nid = o.optString("nid")
                    if (valid(nid)) list.add(make(nid, o.optString("text"), o.optLong("date")))
                }
            }
        } catch (e: Throwable) {
            Watch.caught(e, "v45_Notices.kt:of")
        }
        list.sortBy { it.date }
        shown[me] = list
        return list
    }

    private fun keep(ctx: Context, list: List<Post>) {
        val me = who(ctx)
        if (me.isEmpty()) return
        shown[me] = list
        try {
            val a = JSONArray()
            list.forEach { a.put(JSONObject().put("nid", it.notice).put("text", it.text).put("date", it.date)) }
            ctx.applicationContext.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putString("n_$me", a.toString()).apply()
        } catch (e: Throwable) {
            Watch.caught(e, "v45_Notices.kt:keep")
        }
    }

    /** The server's list (the whole list, newest first). true = something to draw again. */
    fun apply(ctx: Context, arr: JSONArray): Boolean {
        val old = of(ctx)
        val known = HashMap<String, Post>()
        old.forEach { known[it.notice] = it }
        val fresh = ArrayList<Post>()
        for (i in 0 until minOf(arr.length(), 100)) {
            val o = arr.optJSONObject(i) ?: continue
            val nid = o.optString("nid")
            if (!valid(nid) || fresh.any { it.notice == nid }) continue
            val text = o.optString("text")
            val date = o.optLong("date")
            val here = known[nid]
            fresh.add(if (here != null && here.text == text && here.date == date) here else make(nid, text, date))
        }
        fresh.sortBy { it.date }
        val same = fresh.size == old.size && fresh.indices.all { fresh[it] === old[it] }
        if (same) return false
        keep(ctx, fresh)
        return true
    }

    /** The channel's posts with this person's notices placed among them by date (only the Passkal channel). */
    fun merged(ctx: Context, ch: Channel): List<Post> {
        if (!isFor(ch)) return ch.posts
        val ns = of(ctx)
        if (ns.isEmpty()) return ch.posts
        val out = ArrayList<Post>(ch.posts.size + ns.size)
        var k = 0
        ch.posts.forEach { p ->
            while (k < ns.size && ns[k].date < p.date) {
                out.add(ns[k])
                k++
            }
            out.add(p)
        }
        while (k < ns.size) {
            out.add(ns[k])
            k++
        }
        return out
    }

    /** Deletes one notice (on the server, then here). done(null) = deleted. */
    fun delete(ctx: Context, post: Post, done: (String?) -> Unit) {
        val nid = post.notice
        if (!valid(nid)) return done(null)
        Api.call(ctx, "POST", "/v1/notices/delete", JSONObject().put("id", nid)) { r ->
            if (r.ok || r.error == "not_found") {
                keep(ctx, of(ctx).filter { it.notice != nid })
                done(null)
            } else {
                done(r.error ?: "network")
            }
        }
    }
}
