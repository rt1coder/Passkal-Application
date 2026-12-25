// v46: a notification that arrives while the app is open (FCM calls onMessageReceived only then) also brings that
// channel up to date at once, so a notice from the Passkal team shows inside the Passkal channel without waiting
// for the live line (it may be closed or reconnecting).
package com.Passkalchannel

import android.content.Context
import android.os.Handler
import android.os.Looper

object PushRefresh46 {
    private val main = Handler(Looper.getMainLooper())

    fun arrived(ctx: Context, chId: Long) {
        if (chId <= 0L) return
        val app = ctx.applicationContext
        main.post {
            try {
                if (!Backend.REMOTE || !Session.loggedIn(app)) return@post
                val ch = Demo.find(chId) ?: return@post
                Cloud.loadPosts(app, ch, quick = true) { changed ->
                    if (changed) {
                        ReadMarks.count(app, ch)
                        Demo.save(app)
                        Cloud.onChange?.invoke()
                    }
                }
            } catch (e: Throwable) {
                Watch.caught(e, "v46_Push.kt:arrived")
            }
        }
    }
}
