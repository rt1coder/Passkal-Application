// v36: the stories row at the top of the channel list (as in Telegram): one circle per joined channel (private ones
// included) that has a story now, unseen first. Filled when the app opens (one request for all channels); a tap
// opens the viewer, which goes on to the next channel's stories by itself.
package com.Passkalchannel

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference

object StoriesBar {
    private val main = Handler(Looper.getMainLooper())
    /** Channels with stories, in the row's order. */
    var ids: List<Long> = emptyList()
        private set
    private var lastAt = 0L
    private val hear = ArrayList<WeakReference<() -> Unit>>()

    fun listen(f: () -> Unit) {
        hear.removeAll { it.get() == null }
        hear.add(WeakReference(f))
    }

    private fun changed() = hear.toList().forEach { it.get()?.invoke() }

    /** Asks the server for the stories of every joined channel that has one now (20 at most, one request). */
    fun warm(ctx: Context, force: Boolean = false) {
        if (!Backend.REMOTE || !Session.loggedIn(ctx)) return
        val now = System.currentTimeMillis()
        if (!force && now - lastAt < 45_000L) return
        lastAt = now
        val app = ctx.applicationContext
        Demo.load(app)
        val want = Demo.channels.filter { it.cloud && !it.preview && it.removed.isEmpty() && !ChBan.has(app, it.id) && ChExtra.story(app, it.id) > now }
            .sortedByDescending { it.lastAt }.take(20)
        if (want.isEmpty()) {
            if (ids.isNotEmpty()) {
                ids = emptyList()
                changed()
            }
            return
        }
        val body = JSONObject().put("channels", JSONArray().also { a -> want.forEach { a.put(it.id) } })
        Api.call(app, "POST", "/v1/stories/feed", body) { r ->
            val items = r.data?.optJSONArray("items")
            if (!r.ok || items == null) return@call
            val got = ArrayList<Long>()
            for (i in 0 until items.length()) {
                val o = items.optJSONObject(i) ?: continue
                val id = o.optLong("channel")
                val arr = o.optJSONArray("stories") ?: continue
                if (arr.length() == 0) continue
                Stories.put(id, arr)
                got.add(id)
            }
            want.filter { it.id !in got }.forEach { ChExtra.put(app, it.id, "story", 0L) }
            ids = order(app, got)
            changed()
            preload(app)
        }
    }

    /** Unseen first (newest story first), then the ones already watched. */
    private fun order(ctx: Context, list: List<Long>): List<Long> = list.sortedWith(compareBy<Long> {
        val arr = Stories.cached(it) ?: JSONArray()
        if (Stories.ringKind(ctx, arr) == 3) 1 else 0
    }.thenByDescending {
        val arr = Stories.cached(it) ?: JSONArray()
        arr.optJSONObject(arr.length() - 1)?.optLong("at") ?: 0L
    })

    /** The first picture of each channel's next story comes down now, so it opens at once. */
    private fun preload(app: Context) {
        ids.take(8).forEach { id ->
            val arr = Stories.cached(id) ?: return@forEach
            val o = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.firstOrNull { !Stories.seen(app, it.optString("id")) } ?: arr.optJSONObject(0) ?: return@forEach
            val m = CloudMedia.from(o.optJSONObject("media") ?: JSONObject()) ?: return@forEach
            if (!m.isPhoto) return@forEach
            val target = MediaFiles.target(app, m.id, "photo", "")
            if (!target.exists()) Transfer.download(app, m.id, target, m.size, {}) { }
        }
    }

    /** The row itself (null when no joined channel has a story). */
    fun view(a: V3Activity, s: Mg): View? {
        val list = ids.mapNotNull { Demo.find(it) }
        if (list.isEmpty()) return null
        val hs = HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(a.dp(8), a.dp(8), a.dp(8), a.dp(6))
        }
        val row = a.row()
        list.forEachIndexed { i, ch ->
            val cell = a.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(a.dp(6), 0, a.dp(6), 0)
                background = rippleRound(s.onSurface, a.dpf(14f))
                isClickable = true
                setOnClickListener { V35StoryActivity.openChain(a, list.map { it.id }, i) }
            }
            val ring = StoryRing(a)
            ring.addView(AvatarView(a, ch.title, 56, ch.photoPath), flp(a.dp(56), a.dp(56), Gravity.CENTER))
            cell.addView(ring, lp(a.dp(66), a.dp(66)))
            ring.kind = Stories.ringKind(a, Stories.cached(ch.id) ?: JSONArray())
            cell.addView(a.text(ch.title, Ty.labelSmall, s.onSurface, 1).apply {
                gravity = Gravity.CENTER
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = a.dp(70)
            }, lp(a.dp(70), LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = a.dp(4) })
            row.addView(cell)
        }
        hs.addView(row)
        val box = a.column()
        box.addView(hs, lp(MATCH, WRAP))
        box.addView(View(a).apply { setBackgroundColor(alpha(s.outlineVariant, 0.5f)) }, lp(MATCH, 1))
        return box
    }

    /** A story was watched: the row re-orders (watched ones move to the end, grey ring). */
    fun seenChanged(ctx: Context) {
        main.post {
            ids = order(ctx.applicationContext, ids)
            changed()
        }
    }
}
