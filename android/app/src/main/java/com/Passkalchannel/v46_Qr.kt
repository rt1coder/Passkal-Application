// v46: a channel's QR design belongs to the channel. Its owner (or an admin who may edit the channel's info) chooses
// it and it is kept on the server (channels/{id}.qr, sent with the channel); everyone else sees exactly that design.
package com.Passkalchannel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One QR design: colour ([QrColor] or a palette place), own hue, background ([QrBg]), code shape ([QrShape]), emojis. */
class QrLook46(val theme: Int, val hue: Float, val bg: Int, val shape: Int, val emojis: MutableList<String>)

object QrDesign46 {
    /** The longest emoji the server takes (UTF-16 units). */
    private const val EMOJI_LEN = 32

    /** Who may change the design: the owner, or an admin with the "info" (edit channel info) permission. */
    fun canEdit(ch: Channel): Boolean = !ch.official && ch.removed.isEmpty() && ch.can("info")

    /** Kept on the server (else, for a channel only on this phone, in this phone's settings as before). */
    fun onServer(ch: Channel): Boolean = ch.cloud && Backend.REMOTE

    fun default(channelColour: Boolean): QrLook46 =
        QrLook46(if (channelColour) QrColor.CHANNEL else 0, 210f, QrBg.SOFT, QrShape.LIQUID, ArrayList())

    private fun clean(theme: Int, hue: Float, bg: Int, shape: Int, emojis: List<String>, channelColour: Boolean): QrLook46 {
        var t = theme
        if (t < QrColor.CHANNEL || t >= QrThemes.list.size) t = 0
        if (t == QrColor.CHANNEL && !channelColour) t = 0
        val h = if (hue.isNaN()) 210f else hue.coerceIn(0f, 360f)
        val list = ArrayList<String>()
        emojis.forEach { e -> if (e.isNotEmpty() && e.length <= EMOJI_LEN && !list.contains(e) && list.size < QrPrefs.MAX_EMOJI) list.add(e) }
        return QrLook46(t, h, bg.coerceIn(0, QrBg.COUNT - 1), shape.coerceIn(0, QrShape.COUNT - 1), list)
    }

    /** The design the server sent with the channel (null: none chosen). */
    fun saved(ctx: Context, ch: Channel, channelColour: Boolean): QrLook46? {
        val o = ChExtra.get(ctx, ch.id).optJSONObject("qr") ?: return null
        val arr = o.optJSONArray("e")
        val list = ArrayList<String>()
        if (arr != null) for (i in 0 until arr.length()) list.add(arr.optString(i))
        return clean(o.optInt("t", 0), o.optDouble("h", 210.0).toFloat(), o.optInt("g", 0), o.optInt("s", 0), list, channelColour)
    }

    private fun local(ctx: Context, ch: Channel, channelColour: Boolean): QrLook46 =
        clean(QrPrefs.theme(ctx, ch.id, channelColour), QrPrefs.hue(ctx, ch.id), QrPrefs.bg(ctx, ch.id), QrPrefs.shape(ctx, ch.id), QrPrefs.emojis(ctx, ch.id), channelColour)

    /**
     * What the sheet starts with, and whether it should be sent to the server right away (an owner's own design
     * from before v46, kept on this phone only, becomes the channel's design the first time they open it).
     * A viewer's own local design from before v46 is forgotten: they now see the channel's.
     */
    fun start(ctx: Context, ch: Channel, channelColour: Boolean): Pair<QrLook46, Boolean> {
        val edit = canEdit(ch)
        if (!onServer(ch)) {
            return if (edit) Pair(local(ctx, ch, channelColour), false) else Pair(default(channelColour), false)
        }
        val server = saved(ctx, ch, channelColour)
        val had = QrPrefs.has(ctx, ch.id)
        if (server != null) {
            if (had) QrPrefs.clear(ctx, ch.id)
            return Pair(server, false)
        }
        if (had && edit && ch.owned) return Pair(local(ctx, ch, channelColour), true)
        if (had) QrPrefs.clear(ctx, ch.id)
        return Pair(default(channelColour), false)
    }

    fun toJson(l: QrLook46): JSONObject {
        val e = JSONArray()
        l.emojis.forEach { e.put(it) }
        return JSONObject()
            .put("t", l.theme)
            .put("h", Math.round(l.hue * 10f) / 10.0)
            .put("g", l.bg)
            .put("s", l.shape)
            .put("e", e)
    }

    /** Saves [l] as the channel's design: on the server, or (a channel only on this phone) locally. */
    fun save(a: V3Activity, ch: Channel, l: QrLook46, done: (Boolean) -> Unit) {
        if (!onServer(ch)) {
            QrPrefs.saveAll(a, ch.id, l.theme, l.hue, l.bg, l.shape, l.emojis)
            return done(true)
        }
        val body = JSONObject().put("id", ch.id).put("qr", toJson(l))
        Api.call(a, "POST", "/v1/channels/qr", body) { r ->
            val o = r.data?.optJSONObject("channel")
            if (r.ok && o != null) {
                ChExtra.read(a, ch.id, o)
                QrPrefs.clear(a, ch.id)
                ch.version++
                done(true)
            } else {
                if (!a.isFinishing) a.errorNote(Tx46.qrSaveFailed + " " + Cloud.message(r.error ?: "network"))
                done(false)
            }
        }
    }
}
