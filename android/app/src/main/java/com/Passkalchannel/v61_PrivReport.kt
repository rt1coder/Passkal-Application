package com.Passkalchannel

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object Tx63 {
    val e2eeNoKey: String get() = tx("v63E2eeNoKey", "This member must open the app once first, then try again")
    val e2eeFail: String get() = tx("v63E2eeFail", "Could not add the member, try again")
    val e2eeMedia: String get() = tx("v63E2eeMedia", "Only text is supported in encrypted channels for now")
    val e2eeWait: String get() = tx("v63E2eeWait", "Waiting for activation")
    private fun tx(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }
}

object Tx61 {
    val verifiedTile: String get() = t("v63VerifyTile", "Verified")
    private fun t(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }

    val title: String get() = t("v61PrTitle", "Report a private channel")
    val channelId: String get() = t("v61PrChannelId", "Channel ID")
    val warnTitle: String get() = t("v61PrWarnTitle", "Before recording")
    val warn: String get() = t("v61PrWarn", "Record a video of at most 2 minutes explaining the channel, the content and the reason for the report. Editing, trimming or misleading the video is forbidden. Deliberate manipulation may lead to restricting the account after verification. Not enough proof does not mean lying, but false reports may restrict your future reporting under a proportionate policy. The video is evidence you provide and needs review; it is not conclusive.")
    val descHint: String get() = t("v61PrDesc", "Short description (up to 300 characters)")
    val record: String get() = t("v61PrRecord", "Record video")
    val rerecord: String get() = t("v61PrRerecord", "Record again")
    val recorded: String get() = t("v61PrRecorded", "Video recorded (%1\$d s)")
    val send: String get() = t("v61PrSend", "Send report")
    val needVideo: String get() = t("v61PrNeedVideo", "Record the video first")
    val needDesc: String get() = t("v61PrNeedDesc", "Write a description")
    val badChars: String get() = t("v61PrBadChars", "The description accepts letters, numbers and spaces only")
    val uploading: String get() = t("v61PrUploading", "Uploading the video…")
    val sent: String get() = t("v61PrSent", "The report was sent for review")
    val cont: String get() = t("v61PrContinue", "Continue")
    val already: String get() = t("v61PrAlready", "You already have an open report on this channel")
    val blocked: String get() = t("v61PrBlocked", "You can't send reports right now")
    val tooShort: String get() = t("v61PrTooShort", "The video must be at least 20 seconds")
    val descShort: String get() = t("v61PrDescShort", "The description must be at least 20 characters")
    val needVideoHere: String get() = t("v61PrNeedVideoHere", "A video is required before sending")
    val needDescHere: String get() = t("v61PrNeedDescHere", "A description is required")
    val uploadingPct: String get() = t("v61PrUploadingPct", "Uploading the video… %1\$d%%")
    val alreadyLocal: String get() = t("v61PrAlready", "You already have an open report on this channel")
    val tooLong: String get() = t("v61PrTooLong", "The video is longer than 2 minutes")
    val createWarnTitle: String get() = t("v61CreateWarnTitle", "Before creating a private channel")
    val createWarn: String get() = t("v61CreateWarn", "Only you can post and manage a private channel. If you lose your device or change your phone, you may lose access to it. A private channel is deleted automatically after 6 months without activity from you; members' activity does not count.")
    val createWarnYes: String get() = t("v61CreateWarnYes", "I understand")
    val idleSettings: String get() = t("v61IdleSettings", "Deleted automatically after 6 months without activity from the owner. Posting or managing the channel restarts the period.")
    val idleSettingsLabel: String get() = t("v61IdleSettingsLabel", "Automatic deletion")
    val linkDelete: String get() = t("v61LinkDelete", "Delete expired link")
    val idleNear: String get() = t("v61IdleNear", "This channel will be deleted automatically in %1\$d day(s) because its owner is inactive.")
}

object PrivReport {
    private val allowed = Regex("^[\\p{L}\\p{M}\\p{N} \\n.,،]*$")

    fun descOk(s: String): Boolean = s.codePointCount(0, s.length) >= 20 && s.codePointCount(0, s.length) <= 300 && allowed.matches(s)

    fun explain(code: String?): String = when (code) {
        "already" -> Tx61.already
        "report_blocked" -> Tx61.blocked
        "video_too_long" -> Tx61.tooLong
        else -> Cloud.message(code)
    }

    /** The video of the camera: uploaded in 8 MB pieces; the answer is the upload id or an error code. */
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("passkal_v61_reports", Context.MODE_PRIVATE)

    fun reportedHere(ctx: Context, ch: Long): Boolean = prefs(ctx).getBoolean("c$ch", false)

    fun markReported(ctx: Context, ch: Long) {
        prefs(ctx).edit().putBoolean("c$ch", true).apply()
    }

    fun upload(ctx: Context, uri: Uri, durSec: Int, w: Int, h: Int, progress: (Int) -> Unit = {}): Pair<String?, String?> {
        val app = ctx.applicationContext
        val size = app.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: return Pair(null, "bad_media")
        if (size < 1024) return Pair(null, "bad_media")
        val st = Api.callSync(app, "/v1/video/start", JSONObject().put("size", size).put("dur", durSec).put("w", w).put("h", h))
        val d = st.first ?: return Pair(null, st.second ?: "network")
        val id = d.optString("id")
        val part = 8L * 1024 * 1024
        val count = ((size + part - 1) / part).toInt()
        val parts = JSONArray()
        app.contentResolver.openInputStream(uri)?.use { input ->
            for (n in 1..count) {
                val len = minOf(part, size - (n - 1) * part).toInt()
                val bytes = ByteArray(len)
                var off = 0
                while (off < len) {
                    val r = input.read(bytes, off, len - off)
                    if (r < 0) return Pair(null, "bad_media")
                    off += r
                }
                var etag: String? = null
                var tries = 0
                while (etag == null && tries < 4) {
                    etag = Api.uploadPart(app, id, n, bytes) { }
                    if (etag == null) {
                        tries++
                        Thread.sleep(1500L * tries)
                    }
                }
                if (etag == null) return Pair(null, "network")
                parts.put(JSONObject().put("n", n).put("etag", etag))
                progress(n * 100 / count)
            }
        } ?: return Pair(null, "bad_media")
        val fin = Api.callSync(app, "/v1/video/finish", JSONObject().put("id", id).put("parts", parts))
        if (fin.first == null && fin.second != "already_done") return Pair(null, fin.second ?: "network")
        return Pair(id, null)
    }
}

class PrivateReportSheet(private val a: V3Activity, private val ch: Channel) : MgSheet(a, 0.9f) {
    private var file: java.io.File? = null
    private var dur = 0
    private var vw = 0
    private var vh = 0
    private var sending = false
    private val state: TextView
    private val recordBtn: PrimaryButton
    private val desc: EditText
    private val videoErr: TextView
    private val descErr: TextView
    private val sendBtn: PrimaryButton

    init {
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        val col = a.column().apply { setPadding(a.dp(24), a.dp(4), a.dp(24), a.dp(24)) }
        col.addView(a.text(Tx61.title, Ty.titleLarge, s.onSurface, 2), lp(MATCH, WRAP))
        col.addView(a.text(ch.title, Ty.bodyMedium, s.onSurfaceVariant, 1), lp(MATCH, WRAP))
        col.addView(a.text(Tx65.learnMore, Ty.labelLarge, s.accent, 1).apply {
            setPadding(0, a.dp(8), 0, a.dp(8))
            isClickable = true
            setOnClickListener { PrivacyLearnSheet(a).show() }
        }, lp(WRAP, WRAP))
        val idBox = a.column().apply {
            background = rounded(s.surfaceContainerHigh, a.dpf(16f))
            setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
        }
        idBox.addView(a.text(Tx61.channelId, Ty.bodySmall, s.onSurfaceVariant, 1), lp(MATCH, WRAP))
        idBox.addView(a.text(ch.id.toString(), Ty.titleMedium, s.onSurface, 1).apply {
            setTextIsSelectable(true)
            textDirection = View.TEXT_DIRECTION_LTR
        }, lp(MATCH, WRAP))
        col.addView(idBox, lp(MATCH, WRAP).apply { topMargin = a.dp(16) })
        desc = EditText(a).apply {
            hint = Tx61.descHint
            style(Ty.bodyLarge, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            background = rounded(s.surfaceContainerHigh, a.dpf(20f))
            setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
            minHeight = a.dp(96)
            gravity = Gravity.TOP
            maxLines = 6
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            filters = arrayOf(
                InputFilter { src, st, en, _, _, _ ->
                    val keep = StringBuilder()
                    for (i in st until en) {
                        val c = src[i]
                        val ty = Character.getType(c)
                        if (Character.isLetterOrDigit(c) || c == ' ' || c == '\n' || c == '.' || c == ',' || c == '،' || ty == Character.NON_SPACING_MARK.toInt() || ty == Character.COMBINING_SPACING_MARK.toInt()) keep.append(c)
                    }
                    if (keep.length == en - st) null else keep
                },
                InputFilter.LengthFilter(300),
            )
        }
        col.addView(desc, lp(MATCH, WRAP).apply { topMargin = a.dp(16) })
        descErr = a.text("", Ty.bodySmall, s.error, 2).apply { visibility = View.GONE }
        col.addView(descErr, lp(MATCH, WRAP).apply { topMargin = a.dp(4); marginStart = a.dp(8) })
        state = a.text("", Ty.bodyMedium, s.primary, 2)
        state.visibility = View.GONE
        col.addView(state, lp(MATCH, WRAP).apply { topMargin = a.dp(16) })
        recordBtn = PrimaryButton(a, s, Tx61.record) { warnThenRecord() }
        col.addView(recordBtn, lp(MATCH, a.dp(52)).apply { topMargin = a.dp(12) })
        videoErr = a.text("", Ty.bodySmall, s.error, 2).apply { visibility = View.GONE }
        col.addView(videoErr, lp(MATCH, WRAP).apply { topMargin = a.dp(4); marginStart = a.dp(8) })
        sendBtn = PrimaryButton(a, s, Tx61.send) { submit() }
        col.addView(sendBtn, lp(MATCH, a.dp(52)).apply { topMargin = a.dp(16) })
        scroll.addView(col)
        content.addView(scroll, flp(MATCH, MATCH))
        if (PrivReport.reportedHere(a, ch.id)) {
            sendBtn.setActive(false)
            videoErr.text = Tx61.already
            videoErr.visibility = View.VISIBLE
        } else {
            Api.call(a.applicationContext, "POST", "/v1/preports/check", JSONObject().put("channel", ch.id)) { r ->
                if (r.ok && r.data?.optBoolean("reported") == true) {
                    PrivReport.markReported(a, ch.id)
                    if (!a.isFinishing) {
                        sendBtn.setActive(false)
                        videoErr.text = Tx61.already
                        videoErr.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    private fun warnThenRecord() {
        if (sending) return
        a.hideKeyboard()
        Confirm35.show(a, s, Tx61.warnTitle, Tx61.warn, Tx61.cont, Txt.cancel, danger = false) {
            V34CameraActivity.open(a, report = true) { kind, path, ms ->
                if (kind != "video") return@open
                val sec = ((ms + 999) / 1000).toInt()
                if (sec < 20) {
                    java.io.File(path).delete()
                    videoErr.text = Tx61.tooShort
                    videoErr.visibility = View.VISIBLE
                    return@open
                }
                val f = java.io.File(path)
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(path)
                    vw = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    vh = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                } catch (e: Throwable) {
                    Watch.caught(e, "v61_PrivReport.kt:record")
                } finally {
                    try { r.release() } catch (e: Throwable) { }
                }
                file?.delete()
                file = f
                dur = minOf(120, sec)
                videoErr.visibility = View.GONE
                state.text = String.format(Locale.US, Tx61.recorded, dur)
                state.visibility = View.VISIBLE
                recordBtn.setLabel(Tx61.rerecord)
            }
        }
    }

    private fun submit() {
        if (sending) return
        val text = desc.text.toString().trim()
        val f = file
        var bad = false
        descErr.visibility = View.GONE
        videoErr.visibility = View.GONE
        if (text.isEmpty()) { descErr.text = Tx61.needDescHere; descErr.visibility = View.VISIBLE; bad = true }
        else if (!PrivReport.descOk(text)) {
            descErr.text = if (text.codePointCount(0, text.length) < 20) Tx61.descShort else Tx61.badChars
            descErr.visibility = View.VISIBLE
            bad = true
        }
        if (f == null || !f.exists()) { videoErr.text = Tx61.needVideoHere; videoErr.visibility = View.VISIBLE; bad = true }
        if (bad) return
        sending = true
        a.hideKeyboard()
        sendBtn.setBusy(true)
        recordBtn.setActive(false)
        state.visibility = View.VISIBLE
        state.text = Tx61.uploading
        val app = a.applicationContext
        val u = Uri.fromFile(f)
        Thread {
            val up = PrivReport.upload(app, u, dur, vw, vh) { p ->
                a.runOnUiThread { if (!a.isFinishing) state.text = String.format(Locale.US, Tx61.uploadingPct, p) }
            }
            a.runOnUiThread {
                val id = up.first
                fun fail(code: String?) {
                    sending = false
                    sendBtn.setBusy(false)
                    recordBtn.setActive(true)
                    state.visibility = View.GONE
                    val msg = PrivReport.explain(code)
                    if (code == "bad_text") { descErr.text = Tx61.badChars; descErr.visibility = View.VISIBLE } else { videoErr.text = msg; videoErr.visibility = View.VISIBLE }
                }
                if (id == null) return@runOnUiThread fail(up.second)
                Api.call(app, "POST", "/v1/preports", JSONObject().put("channel", ch.id).put("desc", text).put("video", id)) { r ->
                    if (!r.ok) {
                        if (r.error == "already") PrivReport.markReported(app, ch.id)
                        return@call fail(r.error)
                    }
                    PrivReport.markReported(app, ch.id)
                    f?.delete()
                    sending = false
                    a.note(Tx61.sent)
                    close()
                }
            }
        }.start()
    }
}
