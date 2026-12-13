// v6 usernames: one rule for people and channels (one shared name space, like Telegram). The phone
// only checks the shape for quick hints; whether a name is free is always the server's answer.
package com.Passkalchannel

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.Locale
import org.json.JSONObject

object UsernameRules {
    const val MIN = 5
    const val MAX = 15

    /** Names nobody can take, so no one can pose as Passkal or its staff. The server has the full list. */
    private val reserved = setOf(
        "admin", "administrator", "support", "help", "helpdesk", "official", "system", "settings", "security",
        "root", "staff", "team", "moderator", "owner", "verify", "verified", "telegram", "null", "undefined",
        "about", "contact", "privacy", "terms", "report", "reports", "abuse", "notifications", "service",
    )

    fun isChar(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

    fun isReserved(name: String): Boolean {
        val n = name.lowercase(Locale.US).replace("_", "")
        if (n in reserved) return true
        return listOf("passkal", "admin", "support", "official", "moderator", "security", "telegram").any { n.startsWith(it) || n.endsWith(it) }
    }

    /** Shape problems only (length, characters, first letter); null when the shape is fine. */
    fun shapeProblem(name: String): String? = when {
        name.length < MIN -> Txt.usernameShort
        !name.all { isChar(it) } -> Txt.usernameChars
        !(name[0] in 'a'..'z' || name[0] in 'A'..'Z') -> Txt.usernameStart
        name.length > MAX -> Txt.usernameTooLongV2
        name.endsWith("_") || name.contains("__") -> Txt.usernameChars
        else -> null
    }
}

object UsernameCheck {
    private val main = Handler(Looper.getMainLooper())

    /**
     * Is [name] free? done(true) free, done(false) taken or not allowed, done(null) couldn't ask.
     * [channel]: the channel being edited (its own name counts as free); [forProfile]: your @username.
     */
    fun ask(ctx: Context, name: String, channel: Channel?, forProfile: Boolean, done: (Boolean?) -> Unit) {
        if (UsernameRules.isReserved(name)) {
            main.postDelayed({ done(false) }, 250)
            return
        }
        if (Backend.REMOTE) {
            val body = JSONObject().put("name", name).put("kind", if (forProfile) "user" else "channel").put("channel", channel?.id ?: 0L)
            Api.call(ctx, "POST", "/v1/usernames/check", body) { r ->
                val free = if (r.ok) r.data?.optBoolean("free") else null
                done(if (free == true && takenHere(ctx, name, channel, forProfile)) false else free)
            }
            return
        }
        val taken = takenHere(ctx, name, channel, forProfile)
        main.postDelayed({ done(!taken) }, 350)
    }

    /** Names already used on this phone (its channels and the accounts on it). */
    private fun takenHere(ctx: Context, name: String, channel: Channel?, forProfile: Boolean): Boolean =
        if (forProfile) {
            ProfileStore.isTaken(ctx, name) || Demo.usernameTaken(name, null)
        } else {
            Demo.usernameTaken(name, channel) || ProfileStore.isTaken(ctx, name) || ProfileStore.username(ctx).equals(name, ignoreCase = true)
        }
}

/**
 * Asks [UsernameCheck] while you type: waits 400 ms after the last key, remembers the answer for the
 * exact name, and ignores answers for a name you've already changed. A failed check is not repeated
 * on its own (no request storm); it is asked again when you press save.
 */
class UsernameAsk(private val ctx: Context, private val forProfile: Boolean, private val onAnswer: () -> Unit) {
    enum class State { CHECKING, FREE, TAKEN, FAILED }

    private val main = Handler(Looper.getMainLooper())
    private val answers = HashMap<String, Boolean?>()
    private var waiting: Runnable? = null
    private var asking: String? = null

    fun state(name: String): State {
        val key = name.lowercase(Locale.US)
        if (asking == key || !answers.containsKey(key)) return State.CHECKING
        return when (answers[key]) {
            true -> State.FREE
            false -> State.TAKEN
            else -> State.FAILED
        }
    }

    fun request(name: String, channel: Channel?, retry: Boolean = false) {
        val key = name.lowercase(Locale.US)
        if (asking == key) return
        if (answers.containsKey(key) && !(retry && answers[key] == null)) return
        answers.remove(key)
        waiting?.let { main.removeCallbacks(it) }
        val r = Runnable {
            UsernameCheck.ask(ctx, name, channel, forProfile) { free ->
                answers[key] = free
                if (asking == key) asking = null
                onAnswer()
            }
        }
        waiting = r
        asking = key
        main.postDelayed(r, if (retry) 0L else 400L)
    }
}
