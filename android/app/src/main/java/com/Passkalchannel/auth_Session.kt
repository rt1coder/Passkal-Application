// Accounts on this phone: up to 2, switch between them from the profile. The Passkal key is never
// kept: only an account id (a one-way hash of the key here, the server's id later) and the name.
package com.Passkalchannel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object Session {
    private const val PREFS = "passkal_session"
    /** One account signed in at a time (a phone may still create up to 2 in total, checked by the server). */
    const val MAX_ACCOUNTS = 1

    class Account(val id: String, val firstName: String, val lastName: String, val server: Boolean = false) {
        val displayName: String get() = "$firstName $lastName".trim().ifEmpty { "Passkal" }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** One-way: the id can't be turned back into the key. */
    fun idForKey(key: String): String = Hash6.sha256("passkal-account|" + key.trim().lowercase())

    fun accounts(ctx: Context): List<Account> {
        migrate(ctx)
        val arr = try {
            JSONArray(prefs(ctx).getString("accounts", "[]"))
        } catch (e: Throwable) { Watch.caught(e, "auth_Session.kt:26");
            JSONArray()
        }
        val out = ArrayList<Account>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isNotEmpty()) out.add(Account(id, o.optString("first"), o.optString("last"), o.optBoolean("srv")))
        }
        // Server on: test accounts that only ever lived on this phone can't sign in to it.
        // One account at a time: if two were signed in before, the current one stays.
        val active = prefs(ctx).getString("active", "").orEmpty()
        var kept = if (Backend.REMOTE) out.filter { it.server } else out
        if (kept.size > MAX_ACCOUNTS) {
            val keep = kept.firstOrNull { it.id == active } ?: kept.first()
            kept.filter { it.id != keep.id }.forEach { Tokens.clear(ctx, it.id) }
            kept = listOf(keep)
        }
        if (kept.size != out.size) {
            write(ctx, kept, kept.firstOrNull()?.id)
            return kept
        }
        return out
    }

    private fun write(ctx: Context, list: List<Account>, active: String?) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("first", it.firstName).put("last", it.lastName).put("srv", it.server)) }
        prefs(ctx).edit().putString("accounts", arr.toString()).putString("active", active ?: "").apply()
    }

    private fun active(ctx: Context): Account? {
        val list = accounts(ctx)
        val id = prefs(ctx).getString("active", "").orEmpty()
        return list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }

    fun loggedIn(ctx: Context): Boolean = active(ctx) != null

    /** The signed-in account's id (not a secret). Every per-account store is named after it. */
    fun key(ctx: Context): String = active(ctx)?.id.orEmpty()

    fun firstName(ctx: Context): String = active(ctx)?.firstName.orEmpty()
    fun lastName(ctx: Context): String = active(ctx)?.lastName.orEmpty()
    fun displayName(ctx: Context): String = active(ctx)?.displayName ?: "Passkal"

    /** Room for one more account on this phone? */
    fun canAdd(ctx: Context): Boolean = accounts(ctx).size < MAX_ACCOUNTS

    /**
     * Sign in (new account or "log in with key"): [keyOrId] is the Passkal key, which is turned into
     * the id and then forgotten. Called with the current id, it only changes the name.
     */
    fun save(ctx: Context, firstName: String, lastName: String, keyOrId: String) {
        val list = accounts(ctx).toMutableList()
        val current = active(ctx)
        if (current != null && keyOrId == current.id) {
            val i = list.indexOfFirst { it.id == current.id }
            if (i >= 0) list[i] = Account(current.id, firstName, lastName, current.server)
            write(ctx, list, current.id)
            return
        }
        val serverId = Tokens.takePendingUid()
        val id = serverId ?: idForKey(keyOrId)
        list.removeAll { it.id == id }
        if (list.size >= MAX_ACCOUNTS) list.removeAt(0)
        list.add(Account(id, firstName, lastName, server = serverId != null))
        write(ctx, list, id)
    }

    fun switchTo(ctx: Context, id: String) {
        val list = accounts(ctx)
        if (list.any { it.id == id }) write(ctx, list, id)
    }

    /** Logs out the current account; the other one (if any) becomes the current one. */
    fun logOut(ctx: Context) {
        val cur = active(ctx) ?: return
        Push12.forget(ctx) // the next account (if any) registers this phone again
        // Close the session on the server too (if this fails, it still expires on its own).
        if (Backend.REMOTE && cur.server) {
            val id = cur.id
            Api.call(ctx, "POST", "/v1/auth/logout", null, asUid = id) { Tokens.clear(ctx.applicationContext, id) }
        } else {
            Tokens.clear(ctx, cur.id)
        }
        val rest = accounts(ctx).filter { it.id != cur.id }
        write(ctx, rest, rest.firstOrNull()?.id)
    }

    /* ---------- one-time move from the old single account (raw key kept on the phone) ---------- */

    private val partitions = listOf(
        "passkal_store_", "passkal_v2_channels_", "passkal_v2_profile_", "passkal_v3_download_", "passkal_v3_attach_"
    )

    private fun migrate(ctx: Context) {
        val p = prefs(ctx)
        if (p.contains("accounts")) return
        val oldKey = p.getString("key", "").orEmpty()
        if (!p.getBoolean("logged_in", false) || oldKey.isEmpty()) {
            p.edit().clear().putString("accounts", "[]").apply()
            moveKeyBook(ctx)
            return
        }
        val id = idForKey(oldKey)
        val oldPid = oldKey.take(16)
        val newPid = id.take(16)
        partitions.forEach { copyPrefs(ctx, it + oldPid, it + newPid) }
        // Seen-by sets and the username book held the raw key (or its start): swap in the id.
        val views = ctx.getSharedPreferences("passkal_v3_views", Context.MODE_PRIVATE)
        val ve = views.edit()
        views.all.forEach { (k, v) ->
            if (v is Set<*> && oldPid in v) ve.putStringSet(k, v.map { if (it == oldPid) newPid else it.toString() }.toHashSet())
        }
        ve.apply()
        val book = ctx.getSharedPreferences("passkal_v2_usernames", Context.MODE_PRIVATE)
        val be = book.edit()
        book.all.forEach { (k, v) -> if (v == oldKey) be.putString(k, id) }
        be.apply()
        moveKeyBook(ctx)
        val first = p.getString("first_name", "").orEmpty()
        val last = p.getString("last_name", "").orEmpty()
        p.edit().clear().apply()
        write(ctx, listOf(Account(id, first, last)), id)
    }

    /** Demo accounts were filed under the raw key: file them under its hash instead. */
    private fun moveKeyBook(ctx: Context) {
        val book = ctx.getSharedPreferences("passkal_accounts", Context.MODE_PRIVATE)
        val e = book.edit()
        book.all.forEach { (k, v) ->
            if (k.length == PasskalKey.LENGTH && v is String) {
                e.remove(k)
                e.putString(idForKey(k), v)
            }
        }
        e.apply()
    }

    private fun copyPrefs(ctx: Context, from: String, to: String) {
        val src = ctx.getSharedPreferences(from, Context.MODE_PRIVATE)
        val all = src.all
        if (all.isEmpty()) return
        val e = ctx.getSharedPreferences(to, Context.MODE_PRIVATE).edit()
        all.forEach { (k, v) ->
            when (v) {
                is String -> e.putString(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v)
                is Boolean -> e.putBoolean(k, v)
                is Set<*> -> e.putStringSet(k, v.map { it.toString() }.toHashSet())
            }
        }
        e.apply()
        src.edit().clear().apply()
    }
}
