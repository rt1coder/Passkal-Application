// Extra saved state for v2 (kept apart from the old files): joined / pinned / muted channels,
// your profile (username, bio, photo), demo pictures and view counters.
package com.Passkalchannel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.util.Locale
import kotlin.math.max

object ChannelPrefs {
    /** Demo channels you have not joined yet (they show the blue "Join channel" button). */
    private val notJoinedByDefault = setOf(2004L, 2006L)

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("passkal_v2_channels_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)

    fun joined(ctx: Context, ch: Channel): Boolean =
        ch.owned || prefs(ctx).getBoolean("joined_${ch.id}", if (ch.cloud) !ch.preview else ch.id !in notJoinedByDefault)

    fun setJoined(ctx: Context, ch: Channel, value: Boolean) {
        setJoinedHere(ctx, ch, value)
        if (Backend.REMOTE && ch.cloud && !ch.owned) Cloud.setJoined(ctx, ch, value)
    }

    /** Only this phone's note (used when the server already knows). */
    fun setJoinedHere(ctx: Context, ch: Channel, value: Boolean) {
        prefs(ctx).edit().putBoolean("joined_${ch.id}", value).apply()
    }

    /** Subscribers, counting you in or out after Join / Leave. */
    fun subscribers(ctx: Context, ch: Channel): Int {
        if (ch.owned || ch.cloud) return ch.subscribers
        val byDefault = ch.id !in notJoinedByDefault
        val now = joined(ctx, ch)
        return ch.subscribers + when {
            now && !byDefault -> 1
            !now && byDefault -> -1
            else -> 0
        }
    }

    fun pinned(ctx: Context, ch: Channel): Boolean = prefs(ctx).getBoolean("pin_${ch.id}", ch.pinned)

    /** Pinned order: the newest pin goes to the top (like Telegram). */
    fun pinTime(ctx: Context, ch: Channel): Long = prefs(ctx).getLong("pinat_${ch.id}", if (ch.pinned) 1L else 0L)

    fun setPinned(ctx: Context, ch: Channel, value: Boolean) {
        prefs(ctx).edit()
            .putBoolean("pin_${ch.id}", value)
            .putLong("pinat_${ch.id}", if (value) System.currentTimeMillis() else 0L)
            .apply()
    }

    /** How many chats are pinned now (at most [Rules6.PINS_MAX]). */
    fun pinnedCount(ctx: Context): Int = Demo.channels.count { pinned(ctx, it) }

    /** Mute stays on this phone only: switching it on and off never reaches the server. */
    fun muted(ctx: Context, ch: Channel): Boolean = prefs(ctx).getBoolean("mute_${ch.id}", ch.muted)

    fun setMuted(ctx: Context, ch: Channel, value: Boolean) {
        setMutedHere(ctx, ch, value)
        // Notifications: the server takes this phone off (or back on) the channel's list.
        if (Backend.REMOTE && ch.cloud) Push12.mute(ctx, ch.id, value)
    }

    /** Only this phone's note (used when the server already knows). */
    fun setMutedHere(ctx: Context, ch: Channel, value: Boolean) {
        ch.muted = value
        prefs(ctx).edit().putBoolean("mute_${ch.id}", value).apply()
    }

    /** Puts the saved mute state on the loaded channels (call after Demo.load). */
    fun sync(ctx: Context) {
        Demo.channels.forEach { it.muted = muted(ctx, it) }
    }

    /** Home order: the Passkal channel, then pinned (newest pin on top), then the newest post first. */
    fun sorted(ctx: Context): List<Channel> =
        Demo.channels.filter { !it.preview }.sortedWith(
            compareByDescending<Channel> { it.official }
                .thenByDescending { pinned(ctx, it) }
                .thenByDescending { if (pinned(ctx, it)) pinTime(ctx, it) else 0L }
                .thenByDescending { it.lastDate },
        )
}

/** Your profile on this phone: username (4-8 a-z 0-9), bio (150), photo. Name lives in Session. */
object ProfileStore {
    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("passkal_v2_profile_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)

    /** username -> account key, for every account on this phone (so usernames stay unique). */
    private fun registry(ctx: Context) = ctx.getSharedPreferences("passkal_v2_usernames", Context.MODE_PRIVATE)

    fun username(ctx: Context): String = prefs(ctx).getString("username", "").orEmpty()
    fun bio(ctx: Context): String = prefs(ctx).getString("bio", "").orEmpty()
    fun photo(ctx: Context): String? = prefs(ctx).getString("photo", null)?.ifEmpty { null }

    fun isTaken(ctx: Context, name: String): Boolean {
        val owner = registry(ctx).getString(name.lowercase(Locale.US), null) ?: return false
        return owner != Session.key(ctx)
    }

    fun save(ctx: Context, name: String, username: String, bio: String, photo: String?) {
        val old = username(ctx)
        val reg = registry(ctx).edit()
        if (old.isNotEmpty()) reg.remove(old.lowercase(Locale.US))
        if (username.isNotEmpty()) reg.putString(username.lowercase(Locale.US), Session.key(ctx))
        reg.apply()
        val oldPhoto = photo(ctx)
        if (oldPhoto != null && oldPhoto != photo) Images.delete(oldPhoto)
        prefs(ctx).edit().putString("username", username).putString("bio", bio).putString("photo", photo ?: "").apply()
        Session.save(ctx, name, "", Session.key(ctx))
    }

    fun photoKey(ctx: Context): String = prefs(ctx).getString("photo_key", "").orEmpty()

    /** Your 12-digit Passkal ID (made by the server). */
    fun pid(ctx: Context): String = prefs(ctx).getString("pid", "").orEmpty()

    fun setPid(ctx: Context, pid: String) {
        if (Regex("^2\\d{11}$").matches(pid) && pid != pid(ctx)) prefs(ctx).edit().putString("pid", pid).apply()
    }

    fun setPhotoKey(ctx: Context, key: String) {
        prefs(ctx).edit().putString("photo_key", key).apply()
    }

    /** The picture the server has (downloaded to [path]), or none. */
    fun setPhotoFromServer(ctx: Context, key: String, path: String?) {
        prefs(ctx).edit().putString("photo_key", key).putString("photo", path ?: "").apply()
    }

    /** Your profile as the server has it (another phone may have changed it). The picture stays. */
    fun fromServer(ctx: Context, name: String, username: String, bio: String) {
        val old = username(ctx)
        val reg = registry(ctx).edit()
        if (old.isNotEmpty() && !old.equals(username, ignoreCase = true)) reg.remove(old.lowercase(Locale.US))
        if (username.isNotEmpty()) reg.putString(username.lowercase(Locale.US), Session.key(ctx))
        reg.apply()
        prefs(ctx).edit().putString("username", username).putString("bio", bio).apply()
        if (name.isNotBlank() && name != Session.displayName(ctx)) Session.save(ctx, name, "", Session.key(ctx))
    }

    /** Username rule (people and channels alike): see [UsernameRules]. */
    const val USER_MIN = UsernameRules.MIN
    const val USER_MAX = UsernameRules.MAX
    const val NAME_MAX = 30
    const val BIO_MAX = 150

    fun isUserChar(c: Char): Boolean = UsernameRules.isChar(c)
}

/** View counters for posts. (The old demo pictures in assets/demo are gone: no demo content ships in the app.) */
object DemoMedia {
    @Suppress("UNUSED_PARAMETER")
    fun asset(ch: Channel, post: Post): String? = null

    /** Believable view count: a share of the subscribers, a little higher for older posts. */
    fun views(ch: Channel, post: Post): Int {
        if (ch.owned) return 1
        val ageH = ((System.currentTimeMillis() / 1000L - post.date) / 3600L).coerceAtLeast(0L)
        val share = 0.18 + 0.32 * (1 - Math.exp(-ageH / 30.0)) + ((post.id * 37 + ch.id) % 7) / 100.0
        return (ch.subscribers * share).toInt().coerceAtLeast(1)
    }
}

/** Decodes pictures from assets, scaled down and cached. */
object AssetImages {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun load(ctx: Context, path: String, reqPx: Int): Bitmap? {
        val key = "$path@$reqPx"
        cache.get(key)?.let { return it }
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            AssetFiles.open(ctx, path).use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (max(o.outWidth, o.outHeight) / (sample * 2) >= reqPx) sample *= 2
            val bmp = AssetFiles.open(ctx, path).use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
            if (bmp != null) cache.put(key, bmp)
            bmp
        } catch (e: Throwable) { Watch.caught(e, "v2_State.kt:180");
            null
        }
    }

    fun aspect(ctx: Context, path: String): Float? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        AssetFiles.open(ctx, path).use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth > 0 && o.outHeight > 0) o.outWidth.toFloat() / o.outHeight else null
    } catch (e: Throwable) { Watch.caught(e, "v2_State.kt:189");
        null
    }
}
