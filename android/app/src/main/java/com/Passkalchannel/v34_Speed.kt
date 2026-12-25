// Nothing should feel slow: the posts of your channels (and their pictures, and the comments of the
// newest posts) come down in the background — right after you sign in, every time the list syncs,
// and for the channels found by a search before you open them. Pictures always come down (the
// "auto-download" switch is for videos and voice only). Everything is asked with "anything new?"
// first, so a channel that didn't change costs one read on the server.
package com.Passkalchannel

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.ArrayDeque

object Prefetch {
    private val main = Handler(Looper.getMainLooper())
    private val busy = HashSet<Long>()
    private val lastAt = HashMap<Long, Long>()

    /** Channels found by a search, warmed in the background (their posts are kept here until opened). */
    private val found = HashMap<Long, Channel>()

    /** One channel: its posts (quick when we have a copy), then its pictures and the newest comments. */
    fun channel(ctx: Context, ch: Channel, done: ((Boolean) -> Unit)? = null) {
        if (!Backend.REMOTE || !ch.cloud || ch.removed.isNotEmpty() || !Session.loggedIn(ctx)) return
        val app = ctx.applicationContext
        val now = System.currentTimeMillis()
        if (!busy.add(ch.id)) return
        if (done == null && now - (lastAt[ch.id] ?: 0L) < 20_000L) {
            busy.remove(ch.id)
            return
        }
        lastAt[ch.id] = now
        Cloud.loadPosts(app, ch, quick = ch.posts.any { it.cloud }) { changed ->
            busy.remove(ch.id)
            photos(app, ch)
            comments(app, ch)
            if (changed) Cloud.onChange?.invoke()
            done?.invoke(changed)
        }
    }

    /** v36: called once when the next warm-up of every channel has finished (the start screen waits for it). */
    private val afterAll = ArrayList<() -> Unit>()

    fun afterAll(f: () -> Unit) {
        afterAll.add(f)
    }

    private fun allDone() {
        val list = ArrayList(afterAll)
        afterAll.clear()
        list.forEach { it() }
    }

    /**
     * Every channel in your list at once (after signing in, when the app opens, after each sync): v36 asks the
     * server for 15 channels per request, all requests together, so every channel opens with no loading.
     * A channel that didn't change costs one read. Then its pictures and newest comments come down.
     */
    fun all(ctx: Context) {
        if (!Backend.REMOTE || !Session.loggedIn(ctx)) return allDone()
        val app = ctx.applicationContext
        RoomWarm.all(app)
        val now = System.currentTimeMillis()
        val list = Demo.channels.filter { it.cloud && !it.preview && it.removed.isEmpty() && !ChBan.has(app, it.id) }
            .sortedByDescending { it.lastAt }
            .take(60)
            .filter { it.id !in busy && now - (lastAt[it.id] ?: 0L) >= 20_000L }
        val parts = list.chunked(15)
        if (parts.isEmpty()) return allDone()
        var left = parts.size
        var changedAny = false
        val finish = {
            left--
            if (left == 0) {
                if (changedAny) Cloud.onChange?.invoke()
                allDone()
            }
        }
        parts.forEach { part ->
            val items = org.json.JSONArray()
            val sent = ArrayList<Channel>()
            part.forEach { ch ->
                Cloud.quickBody(app, ch)?.let {
                    items.put(it)
                    sent.add(ch)
                    busy.add(ch.id)
                    lastAt[ch.id] = now
                }
            }
            if (sent.isEmpty()) return@forEach finish()
            Api.call(app, "POST", "/v1/posts/batch", org.json.JSONObject().put("items", items)) { r ->
                sent.forEach { busy.remove(it.id) }
                val res = r.data?.optJSONArray("results")
                if (!r.ok || res == null) {
                    // An older server without the batch: one channel after another, as before.
                    if (r.code == 404) sent.forEachIndexed { i, ch ->
                        lastAt.remove(ch.id)
                        main.postDelayed({ channel(app, ch) }, i * 120L)
                    }
                    return@call finish()
                }
                for (i in 0 until res.length()) {
                    val o = res.optJSONObject(i) ?: continue
                    val ch = sent.firstOrNull { it.id == o.optLong("channel") } ?: continue
                    val st = o.optInt("status")
                    val d = o.optJSONObject("data")
                    val one = ApiResult(st in 200..299, st, d, if (st in 200..299) null else d?.optString("error"))
                    Cloud.applyPosts(app, ch, one) { changed ->
                        if (changed) changedAny = true
                        photos(app, ch)
                        comments(app, ch)
                    }
                }
                finish()
            }
        }
    }

    /** Search results: the first few are warmed while you look at the list. */
    fun results(ctx: Context, list: List<Channel>) {
        if (!Backend.REMOTE) return
        val app = ctx.applicationContext
        list.take(5).forEachIndexed { i, c ->
            if (Demo.find(c.id) != null || c.removed.isNotEmpty()) return@forEachIndexed
            val keep = found[c.id]?.takeIf { it.posts.isNotEmpty() }
            if (keep != null) {
                if (c.posts.isEmpty()) c.posts.addAll(keep.posts)
                return@forEachIndexed
            }
            if (found.size > 40) found.clear()
            found[c.id] = c
            main.postDelayed({ channel(app, c) }, i * 150L)
        }
    }

    /** A found channel being opened: the posts already fetched for it go with it. */
    fun take(c: Channel) {
        val warm = found[c.id] ?: return
        if (warm !== c && c.posts.isEmpty() && warm.posts.isNotEmpty()) {
            c.posts.addAll(warm.posts)
            c.rev = warm.rev
            c.pins = warm.pins
        }
    }

    /* ---------- pictures: always, in the background, two at a time ---------- */

    private class Job(val post: Post, val ch: Channel, val m: CloudMedia, val single: Boolean)

    private val queue = ArrayDeque<Job>()
    private val queued = HashSet<String>()
    private var running = 0

    fun photos(ctx: Context, ch: Channel) {
        val app = ctx.applicationContext
        ch.posts.filter { it.cloud && it.pending == 0 }.takeLast(24).asReversed().forEach { p ->
            val single = p.media?.takeIf { it.isPhoto && p.album.isEmpty() }
            if (single != null && MediaFiles.cached(app, single) == null) add(Job(p, ch, single, true))
            p.album.filter { it.isPhoto }.forEach { m -> if (MediaFiles.cached(app, m) == null) add(Job(p, ch, m, false)) }
        }
        pump(app)
    }

    private fun add(j: Job) {
        if (j.m.size > 12L * 1024 * 1024 || !queued.add(j.m.id)) return
        if (queue.size > 400) return
        queue.add(j)
    }

    private fun pump(app: Context) {
        while (running < 2 && queue.isNotEmpty()) {
            val j = queue.poll() ?: return
            val target = MediaFiles.target(app, j.m.id, j.m.kind, j.m.name)
            running++
            Transfer.download(app, j.m.id, target, j.m.size, {}) { ok ->
                running--
                queued.remove(j.m.id)
                if (ok && j.single) {
                    j.post.imagePath = target.absolutePath
                    PasskalFolder.maybe(app, j.ch, j.m.id, target, false)
                }
                if (ok) j.ch.version++
                pump(app)
            }
        }
    }

    /* ---------- comments of the newest posts ---------- */

    fun comments(ctx: Context, ch: Channel) {
        val c = ch.posts.filter { it.cloud && it.cmt >= 0 }
        val want = (c.takeLast(6) + c.filter { it.cmt > 0 }.takeLast(24)).distinctBy { it.id }
        want.forEachIndexed { i, p -> main.postDelayed({ CommentsCache.warm(ctx, ch.id, p.id) }, i * 90L) }
        if (ch.owned) MembersCache.prefetch(ctx, ch.id)
    }
}
