// v48: a voice note, a round video or a moving preview stops when its post is deleted (it used to go on playing unseen).
package com.Passkalchannel

object Playback {
    /** [list] are posts that have just left [ch] (deleted here, or gone on the server). */
    fun gone(ch: Channel, list: Collection<Post>) {
        for (p in list) {
            try {
                val m = p.media
                val voice = "v:" + ch.id + ":" + (m?.id ?: ("local" + p.id))
                if (VoicePlayer.key == voice) VoicePlayer.stop()
                if (m != null && RoundPlayer.key == m.id) RoundPlayer.stop()
                if (InlineVideo.current()?.showsPost(p.id) == true) InlineVideo.stop()
                p.album.forEach { a -> if (RoundPlayer.key == a.id) RoundPlayer.stop() }
            } catch (e: Throwable) {
                Watch.caught(e, "v48_Playback.kt:gone")
            }
        }
    }
}
