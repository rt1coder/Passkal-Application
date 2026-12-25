// v3 building blocks: new texts (Tx3), a base screen with the swipe-away snackbar, the snackbar
// itself, a rolling subscriber counter, the curved message bubble, real view counts and the
// Monogram-style message menu (tap beside a message or long press).
package com.Passkalchannel

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** New texts (assets/lang/en.json and ar.json). English is built in, so a missing key never shows its name. */
object Tx3 {
    private fun t(key: String, en: String): String {
        val v = Lang[key]
        return if (v == key) en else v
    }

    val next: String get() = t("next", "Next")
    val createChannel: String get() = t("createChannel", "Create channel")
    val newChannelStep1: String get() = t("newChannelStep1", "Give your channel a name. You can also add a photo and a description.")
    val newChannelStep2: String get() = t("newChannelStep2", "Choose who can find your channel and join it.")
    val channelNameRequired: String get() = t("channelNameRequired", "Enter a channel name")
    val publicLink: String get() = t("publicLink", "Public link")
    val revokeLink: String get() = t("revokeLink", "Revoke link")
    val revokeLinkTitle: String get() = t("revokeLinkTitle", "Revoke link?")
    val revokeLinkBody: String get() = t("revokeLinkBody", "The current link will stop working and a new link will be created.")
    val revoke: String get() = t("revoke", "Revoke")
    val linkRevoked: String get() = t("linkRevoked", "The old link no longer works. A new link was created.")
    val copyLink: String get() = t("copyLink", "Copy link")
    val linkCopied: String get() = t("linkCopied", "Link copied")
    val messageDeleted: String get() = t("messageDeleted", "Message deleted")
    val subscriberOne: String get() = t("subscriberOne", "subscriber")
    val usernameNeeded: String get() = t("usernameNeeded", "A public channel needs a username")
    val openLinkTitle: String get() = t("openLinkTitle", "Open this link?")
    val open: String get() = t("open", "Open")
    val cantOpenLink: String get() = t("cantOpenLink", "Could not open the link")
    val files: String get() = t("files", "Files")
    val unreadPosts: String get() = t("unreadPosts", "Unread posts")
    val browse: String get() = t("browse", "Browse")
    val noFiles: String get() = t("noFiles", "No files here yet")
    val recentFiles: String get() = t("recentFiles", "Recent files")
    val allowFilesBody: String get() = t("allowFilesBody", "Allow access to show your recent videos and files here, or browse for any file.")
    val media: String get() = t("media", "Media")
    val sharedMedia: String get() = t("sharedMedia", "Media and files")
    val noMedia: String get() = t("noMedia", "No photos or videos yet")
    val noSharedFiles: String get() = t("noSharedFiles", "No files yet")
    val download: String get() = t("download", "Download")
    val downloadSettings: String get() = t("downloadSettings", "Download settings")
    val autoDownload: String get() = t("autoDownload", "Auto-download photos")
    val autoDownloadBody: String get() = t("autoDownloadBody", "When it is off, photos show a download button first.")
    val clearCache: String get() = t("clearCache", "Clear cache")
    val clearCacheBody: String get() = t("clearCacheBody", "Removes downloaded copies. Your own posts stay.")
    val cacheCleared: String get() = t("cacheCleared", "Cache cleared: %s")
    val cacheEmpty: String get() = t("cacheEmpty", "The cache is already empty")
    val noAppForFile: String get() = t("noAppForFile", "No app on this phone can open this file")
    val fileTooBig: String get() = t("fileTooBig", "This file is too big (100 MB max)")
    val sending: String get() = t("sending", "Sending…")
    val video: String get() = t("video", "Video")
    val file: String get() = t("file", "File")
}

/** Text limits used everywhere in v3. */
object Limits {
    // v35: posts and captions up to 4000 letters, comments 1600, the editors' own caption box 300.
    const val MESSAGE = 4000
    const val CAPTION = 4000
    const val EDITOR_CAPTION = 600
    const val MEDIA_CAPTION = 600

    private const val BAD_GLYPHS = "꧁꧂♕♡✓π€"

    /** Photo, video and file captions: 600 letters at most, decorative glyphs that break the text layout are dropped. */
    fun captionFilters(): Array<android.text.InputFilter> = arrayOf(
        android.text.InputFilter { src, st, en, _, _, _ ->
            var bad = false
            for (i in st until en) if (BAD_GLYPHS.indexOf(src[i]) >= 0) { bad = true; break }
            if (!bad) null else buildString { for (i in st until en) if (BAD_GLYPHS.indexOf(src[i]) < 0) append(src[i]) }
        },
        android.text.InputFilter.LengthFilter(MEDIA_CAPTION)
    )
    const val COMMENT = 1600
    const val CHANNEL_NAME = 15
    const val CHANNEL_USERNAME = 15
    const val PERSON_NAME = 15
    const val BIO = 150
}

/** Auto-download setting and which photos were already downloaded (per account). */
object DownloadPrefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("passkal_v3_download_" + Session.key(ctx).take(16), Context.MODE_PRIVATE)
    private fun key(ch: Channel, post: Post) = "d_${ch.id}_${post.id}"

    fun auto(ctx: Context): Boolean = p(ctx).getBoolean("auto", true)

    /** Pictures always come down by themselves; the switch is for videos and voice. */
    const val PHOTOS_ALWAYS = true

    fun setAuto(ctx: Context, on: Boolean) {
        p(ctx).edit().putBoolean("auto", on).apply()
    }

    /** Your own posts are always on the phone; others once downloaded (or seen with auto on). */
    fun isDownloaded(ctx: Context, ch: Channel, post: Post): Boolean = ch.owned || p(ctx).getBoolean(key(ch, post), false)

    fun markDownloaded(ctx: Context, ch: Channel, post: Post) {
        if (!ch.owned && !p(ctx).getBoolean(key(ch, post), false)) p(ctx).edit().putBoolean(key(ch, post), true).apply()
    }

    fun ready(ctx: Context, ch: Channel, post: Post): Boolean = isDownloaded(ctx, ch, post) || auto(ctx)

    /** Forgets every download mark; returns how many there were. */
    fun clear(ctx: Context): Int {
        val prefs = p(ctx)
        val keys = prefs.all.keys.filter { it.startsWith("d_") }
        val e = prefs.edit()
        keys.forEach { e.remove(it) }
        e.apply()
        return keys.size
    }

    fun downloadedKeys(ctx: Context): List<String> = p(ctx).all.keys.filter { it.startsWith("d_") }
}

/**
 * iOS-style switch: 51 x 31 track (green when on), white 27dp knob with a soft shadow that
 * stretches while pressed and slides with a little spring.
 */
class IosSwitch(ctx: Context, private val dark: Boolean) : View(ctx) {
    var checked = false
        private set
    var onChange: ((Boolean) -> Unit)? = null
    private var pos = 0f
    private var press = 0f
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
    private val onColor = 0xFF34C759.toInt()
    private val offColor = if (dark) 0xFF39393D.toInt() else 0xFFE9E9EA.toInt()
    private val ev = ArgbEvaluator()
    private var anim: ValueAnimator? = null

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        knob.color = Color.WHITE
        knob.setShadowLayer(ctx.dpf(2f), 0f, ctx.dpf(1f), 0x40000000)
        isClickable = true
        contentDescription = ""
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(context.dp(55), context.dp(35))
    }

    fun setChecked(value: Boolean, animate: Boolean) {
        if (value == checked && (pos == if (value) 1f else 0f)) return
        checked = value
        anim?.cancel()
        val to = if (value) 1f else 0f
        if (!animate) {
            pos = to
            invalidate()
            return
        }
        anim = ValueAnimator.ofFloat(pos, to).apply {
            duration = 280
            interpolator = OvershootInterpolator(1.1f)
            addUpdateListener {
                pos = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                press = 1f
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                press = 0f
                setChecked(!checked, true)
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onChange?.invoke(checked)
            }
            MotionEvent.ACTION_CANCEL -> {
                press = 0f
                invalidate()
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val padX = context.dpf(2f)
        val padY = context.dpf(2f)
        val w = context.dpf(51f)
        val h = context.dpf(31f)
        val r = h / 2f
        val p = pos.coerceIn(0f, 1f)
        track.color = ev.evaluate(p, offColor, onColor) as Int
        canvas.drawRoundRect(RectF(padX, padY, padX + w, padY + h), r, r, track)
        val inset = context.dpf(2f)
        val kr = r - inset
        val stretch = context.dpf(6f) * press
        val minX = padX + inset
        val maxX = padX + w - inset - kr * 2 - stretch
        val left = minX + (maxX - minX) * pos
        canvas.drawRoundRect(RectF(left, padY + inset, left + kr * 2 + stretch, padY + inset + kr * 2), kr, kr, knob)
    }
}

/**
 * True only when the screens really are mirrored: Arabic AND the app allows right-to-left
 * (android:supportsRtl="true"). Without the flag Android keeps everything left-to-right, so
 * bubbles, menus and slides must not be mirrored either.
 */
fun Context.isRtl3(): Boolean =
    resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL &&
        (applicationInfo.flags and ApplicationInfo.FLAG_SUPPORTS_RTL) != 0

/** Base for v3 screens: the snackbar can be swiped down / sideways or closed with ✕. */
open class V3Activity : BaseActivity() {
    val rtl3: Boolean get() = isRtl3()

    override fun onResume() {
        super.onResume()
        // The room's video keeps playing (hidden) on every other screen; the channel screen decides for itself.
        if (!isFinishing && this !is V3ChannelActivity) { YtHost.onScreen(this, false); YtRoom.nudge() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (YtRoom.back()) return
        super.onBackPressed()
    }

    private fun hostOrNull(): FrameLayout? = try {
        host
    } catch (e: Throwable) { Watch.caught(e, "v3_Ui.kt:251");
        null
    }

    fun note(text: String) {
        val h = hostOrNull()
        if (h != null) SwipeSnack.show(h, s, text) else Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    /** Red message at the bottom, same place and gestures as [note]. */
    fun errorNote(text: String) {
        Watch.shown(text)
        val h = hostOrNull()
        if (h != null) SwipeSnack.show(h, s, text, error = true) else Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    fun copyNote(value: String, message: String = Txt.copied, sensitive: Boolean = false) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("text", value)
        if (sensitive && Build.VERSION.SDK_INT >= 24) {
            clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        }
        cm.setPrimaryClip(clip)
        note(message)
    }
}

/** Times and dates in the chosen language, always with the digits 0-9. */
object Time3 {
    private fun cal(sec: Long) = Calendar.getInstance().apply { timeInMillis = sec * 1000L }

    private fun loc(ctx: Context): Locale = Lang.locale(Lang.code(ctx))

    /** ٠-٩ and ۰-۹ → 0-9 (some phones ignore the "Latin digits" part of the locale). */
    fun latin(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            sb.append(
                when (c) {
                    in '٠'..'٩' -> '0' + (c - '٠')
                    in '۰'..'۹' -> '0' + (c - '۰')
                    '٫' -> '.'
                    '٬' -> ','
                    else -> c
                },
            )
        }
        return sb.toString()
    }

    private fun daysBetween(then: Long, now: Long): Int {
        val a = cal(then).apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }
        val b = cal(now).apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }
        return Math.round((b.timeInMillis - a.timeInMillis) / 86_400_000.0).toInt()
    }

    /** Bubble time: 14:05 or 2:05 PM, following the phone's 24-hour setting. */
    fun message(ctx: Context, sec: Long): String {
        val pattern = if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a"
        return latin(SimpleDateFormat(pattern, loc(ctx)).format(Date(sec * 1000L))).replace(' ', '\u00A0')
    }

    /** Date chip: Today / Yesterday / weekday / 5 March / 5 March 2025. */
    fun day(ctx: Context, sec: Long): String {
        val now = System.currentTimeMillis() / 1000L
        val diff = daysBetween(sec, now)
        val l = loc(ctx)
        return latin(
            when {
                diff == 0 -> Txt.today
                diff == 1 -> Txt.yesterday
                diff in 2..6 -> SimpleDateFormat("EEEE", l).format(Date(sec * 1000L))
                cal(sec).get(Calendar.YEAR) == cal(now).get(Calendar.YEAR) -> SimpleDateFormat("d MMMM", l).format(Date(sec * 1000L))
                else -> SimpleDateFormat("d MMMM yyyy", l).format(Date(sec * 1000L))
            },
        )
    }

    /** Chat list: 14:05 today, Yesterday, else 5 Mar. */
    fun chat(ctx: Context, sec: Long): String {
        val now = System.currentTimeMillis() / 1000L
        val then = cal(sec)
        return when (daysBetween(sec, now)) {
            0 -> String.format(Locale.US, "%02d:%02d", then.get(Calendar.HOUR_OF_DAY), then.get(Calendar.MINUTE))
            1 -> Txt.yesterday
            else -> latin(SimpleDateFormat("d MMM", loc(ctx)).format(Date(sec * 1000L)))
        }
    }
}

/**
 * Links never open silently: you see the full address first (stops disguised / phishing links).
 * Passkal's own links (passkal/name, passkal/+code) open the channel inside the app instead.
 */
object LinkGuard {
    fun open(act: BaseActivity, s: Mg, url: String) {
        if (url.startsWith("#")) {
            if (act is V3Activity) HashtagSheet(act, url.substring(1)).show()
            return
        }
        if (url.startsWith("@")) {
            if (act is V3Activity) InternalLink.open(act, PublicLink.HOST + "/" + url.substring(1))
            return
        }
        if (act is V3Activity && InternalLink.matches(url)) return InternalLink.open(act, url)
        if (act is V3Activity) PostLinks.code(url)?.let { return PostLinks.open(act, it) }
        val full = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        // v35: a secure link opens at once in the app's own browser (its card in the post already shows where it
        // leads, and the browser shows the site on top); an http:// link still gets the window with its warning.
        if (full.startsWith("https://")) return Web33.open(act, full)
        LinkOpenSheet(act, full).show()
    }
}

/** Paragraph spans like RichText.paragraph, but links go through [onLink] (LinkGuard). */
object RichText3 {
    private val tokens = Regex("`[^`\\n]+`|https?://[^\\s]+|www\\.[^\\s]+|t\\.me/[^\\s]+|passkal(?:\\.com)?/\\+?[A-Za-z0-9_]+|#[\\p{L}0-9_]+|(?<![\\w.@])@[A-Za-z][A-Za-z0-9_]{2,31}")
    private val linksOnly = Regex("https?://[^\\s]+|www\\.[^\\s]+|t\\.me/[^\\s]+|passkal(?:\\.com)?/\\+?[A-Za-z0-9_]+|#[\\p{L}\\p{N}_]{2,32}|(?<![\\w.@])@[A-Za-z][A-Za-z0-9_]{2,31}")

    /**
     * Formatted messages: the text stays exactly as written (positions must not move), only the web
     * addresses become links — where [free] says no formatted link already sits.
     */
    fun decorate(s: Mg, sb: SpannableStringBuilder, onLink: (String) -> Unit, free: (Int, Int) -> Boolean) {
        val text = sb.toString()
        linksOnly.findAll(text).forEach { m ->
            val clean = m.value.trimEnd('.', ',', ')', '!', '?', '؟', '،')
            val a = m.range.first
            val b = a + clean.length
            if (b <= a || !free(a, b)) return@forEach
            sb.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) {
                    onLink(clean)
                }

                override fun updateDrawState(ds: TextPaint) {
                    ds.color = s.accent
                    ds.isUnderlineText = false
                }
            }, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    fun paragraph(s: Mg, text: String, onLink: (String) -> Unit): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        var last = 0
        tokens.findAll(text).forEach { m ->
            sb.append(text, last, m.range.first)
            val t = m.value
            val start = sb.length
            if (t.startsWith("`")) {
                sb.append(t.substring(1, t.length - 1))
                sb.setSpan(TypefaceSpan("monospace"), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(BackgroundColorSpan(alpha(s.onSurface, 0.08f)), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(ForegroundColorSpan(s.tertiary), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else {
                val isLink = t.startsWith("http") || t.startsWith("www") || t.startsWith("t.me") || t.startsWith("passkal") || (t.startsWith("#") && t.length in 3..33) || (t.startsWith("@") && t.length in 4..33)
                val clean = if (isLink) t.trimEnd('.', ',', ')', '!', '?', '؟', '،') else t
                sb.append(clean)
                val end = sb.length
                sb.setSpan(ForegroundColorSpan(s.accent), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (isLink) {
                    sb.setSpan(object : ClickableSpan() {
                        override fun onClick(widget: View) {
                            onLink(clean)
                        }

                        override fun updateDrawState(ds: TextPaint) {
                            ds.color = s.accent
                            ds.isUnderlineText = false
                        }
                    }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                if (clean.length < t.length) sb.append(t.substring(clean.length))
            }
            last = m.range.last + 1
        }
        sb.append(text, last, text.length)
        return sb
    }
}

/** Material 3 snackbar that you can drag down (or sideways) to hide, or close with ✕. */
object SwipeSnack {
    private var current: View? = null

    /** [error] = red bar with a warning sign (too big, not allowed, limit reached…). */
    fun show(host: FrameLayout, s: Mg, message: String, error: Boolean = false) {
        val ctx = host.context
        // Red: strong red with white text (light), deep red with light text (dark).
        val bg = if (!error) s.inverseSurface else if (s.dark) s.errorContainer else s.error
        val fg = if (!error) s.inverseOnSurface else if (s.dark) s.onErrorContainer else Color.WHITE
        current?.let { old ->
            old.animate().cancel()
            host.removeView(old)
        }
        // v36: a tidier bar (Telegram style): compact, centred, a small round mark at the start (✓ done, ! problem),
        // no ✕ (it hides by itself, or swipe it away), never wider than a phone's width, above the system bar.
        val bar = ctx.row().apply {
            minimumHeight = ctx.dp(44)
            setPadding(ctx.dp(12), ctx.dp(9), ctx.dp(18), ctx.dp(9))
            background = rounded(bg, ctx.dpf(14f))
            elevation = ctx.dpf(6f)
            isClickable = true
            gravity = Gravity.CENTER_VERTICAL
        }
        val clean = message.removePrefix("✓").trim()
        val mark = FrameLayout(ctx).apply { background = oval(if (error) alpha(fg, 0.22f) else alpha(fg, 0.16f)) }
        if (error) {
            mark.addView(ctx.icon(R.drawable.ic_warning, fg, 16), flp(ctx.dp(16), ctx.dp(16), Gravity.CENTER))
            bar.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        } else mark.addView(SvgIcon(ctx, "M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z", fg), flp(ctx.dp(16), ctx.dp(16), Gravity.CENTER))
        bar.addView(mark, lp(ctx.dp(26), ctx.dp(26)).apply { marginEnd = ctx.dp(10) })
        bar.addView(ctx.text(clean, Ty.bodyMedium, fg, 2).apply { maxWidth = ctx.dp(400) }, lp(WRAP, WRAP))
        // Only when the screen is drawn under the navigation bar (edge to edge) does the bar need to rise above it.
        @Suppress("DEPRECATION")
        val navInset = host.rootWindowInsets?.systemWindowInsetBottom ?: 0
        val loc = IntArray(2)
        host.getLocationInWindow(loc)
        val under = ((loc[1] + host.height) - (host.rootView.height - navInset)).coerceIn(0, navInset)
        val params = flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { setMargins(ctx.dp(16), 0, ctx.dp(16), ctx.dp(16) + under) }
        host.addView(bar, params)
        current = bar
        bar.alpha = 0f
        bar.post {
            bar.translationY = bar.height + ctx.dpf(12f)
            bar.animate().translationY(0f).alpha(1f).setDuration(300).setInterpolator(PathInterpolator(0.05f, 0.7f, 0.1f, 1f)).start()
        }
        val autoHide = Runnable { hide(host, bar, 0, 1) }
        bar.postDelayed(autoHide, 3500)

        var downX = 0f
        var downY = 0f
        var dragging = false
        val slop = ctx.dp(6)
        bar.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    dragging = false
                    v.removeCallbacks(autoHide)
                    v.animate().cancel()
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (dragging) {
                        if (abs(dx) > abs(dy)) {
                            v.translationX = dx
                            v.translationY = 0f
                            v.alpha = 1f - (abs(dx) / v.width).coerceIn(0f, 1f)
                        } else {
                            // Down follows the finger, up only a little (rubber band).
                            v.translationY = if (dy > 0) dy else dy / 4f
                            v.translationX = 0f
                        }
                    }
                    dragging
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) {
                        v.postDelayed(autoHide, 2500)
                        false
                    } else {
                        when {
                            v.translationY > v.height * 0.35f -> hide(host, v, 0, 1)
                            abs(v.translationX) > v.width * 0.3f -> hide(host, v, if (v.translationX > 0) 1 else -1, 0)
                            else -> {
                                v.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(220)
                                    .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
                                v.postDelayed(autoHide, 2500)
                            }
                        }
                        true
                    }
                }
                else -> false
            }
        }
    }

    /** Slides the bar out: sideways (dirX ±1) or down (dirY 1). */
    private fun hide(host: FrameLayout, bar: View, dirX: Int, dirY: Int) {
        if (bar.parent == null) return
        bar.setOnTouchListener(null)
        val a = bar.animate().alpha(0f).setDuration(180).setInterpolator(PathInterpolator(0.3f, 0f, 1f, 1f))
        if (dirX != 0) a.translationX(dirX * bar.width.toFloat())
        if (dirY != 0) a.translationY(bar.height + bar.context.dpf(12f))
        a.withEndAction {
            host.removeView(bar)
            if (current === bar) current = null
        }.start()
    }
}

/** A number whose changed digits roll (up when it grows, down when it shrinks). Always left-to-right. */
class RollingNumber(ctx: Context, t: MgType, color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, t.size, ctx.resources.displayMetrics)
        typeface = Ty.face(t.weight)
        this.color = color
        if (Build.VERSION.SDK_INT >= 21) fontFeatureSettings = "tnum"
    }
    private var shown = ""
    private var old = ""
    private var progress = 1f
    private var dir = 1
    private var anim: ValueAnimator? = null
    var value = -1
        private set

    init {
        layoutDirection = LAYOUT_DIRECTION_LTR
    }

    fun set(n: Int, animate: Boolean) {
        val text = Fmt2.count(n)
        if (!animate || value < 0 || text == shown) {
            anim?.cancel()
            value = n
            shown = text
            old = text
            progress = 1f
            requestLayout()
            invalidate()
            return
        }
        dir = if (n > value) 1 else -1
        value = n
        old = shown
        shown = text
        progress = 0f
        requestLayout()
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = max(p.measureText(shown), if (progress < 1f) p.measureText(old) else 0f)
        val fm = p.fontMetrics
        setMeasuredDimension(ceil(w).toInt() + 1, ceil(fm.descent - fm.ascent).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val fm = p.fontMetrics
        val base = -fm.ascent
        val h = height.toFloat()
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), h)
        // Line both strings up on the right, so the last digits stay in place.
        var xNew = width.toFloat()
        var xOld = width.toFloat()
        val n = max(shown.length, old.length)
        for (k in 0 until n) {
            val cn = shown.getOrNull(shown.length - 1 - k)
            val co = old.getOrNull(old.length - 1 - k)
            if (cn != null) xNew -= p.measureText(cn.toString())
            if (co != null) xOld -= p.measureText(co.toString())
            if (cn == co || progress >= 1f) {
                if (cn != null) {
                    p.alpha = 255
                    canvas.drawText(cn.toString(), xNew, base, p)
                }
                continue
            }
            if (co != null) {
                p.alpha = (255 * (1f - progress)).toInt()
                canvas.drawText(co.toString(), xOld, base - dir * progress * h, p)
            }
            if (cn != null) {
                p.alpha = (255 * progress).toInt()
                canvas.drawText(cn.toString(), xNew, base + dir * (1f - progress) * h, p)
            }
        }
        p.alpha = 255
        canvas.restore()
    }
}

/** "184,302 subscribers" where the number rolls when someone joins or leaves. */
class SubscribersLine(ctx: Context, t: MgType, color: Int) : LinearLayout(ctx) {
    private val number = RollingNumber(ctx, t, color)
    private val suffix = ctx.text("", t, color, 1)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(number, LayoutParams(WRAP, WRAP))
        addView(suffix, LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dp(4) })
    }

    fun set(n: Int, animate: Boolean) {
        number.set(n, animate)
        suffix.text = if (n == 1) Tx3.subscriberOne else Txt.subscribersSuffix
    }
}

/** The fill of a channel message bubble, shared so your own comments match it exactly. */
object MessageBubble {
    fun fill(s: Mg): Int = if (s.dark) 0xFF2E2F33.toInt() else 0xFFE8E9EC.toInt()
}

/**
 * Message bubble: 17dp rounded corners, 6dp where it joins the next message, and a soft curved
 * tail at the bottom start of the last message in a group (mirrored for Arabic).
 */
class BubbleDrawable(
    private val fill: Int,
    private val big: Float,
    private val small: Float,
    private val tailW: Float,
    private val joinsAbove: Boolean,
    private val joinsBelow: Boolean,
    private val tail: Boolean,
    private val rtl: Boolean,
) : Drawable() {
    // Set outside apply { }: inside it "color" would mean the paint's own colour (black).
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        paint.color = fill
        paint.style = Paint.Style.FILL
    }
    private val path = Path()
    private val arc = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        val x0 = b.left.toFloat()
        val l = x0 + tailW
        val r = b.right.toFloat()
        val t = b.top.toFloat()
        val bo = b.bottom.toFloat()
        val maxR = min((r - l) / 2f, (bo - t) / 2f)
        val tl = min(if (joinsAbove) small else big, maxR)
        val tr = min(big, maxR)
        val br = min(big, maxR)
        val bl = min(if (joinsBelow) small else big, maxR)
        path.reset()
        path.moveTo(l + tl, t)
        path.lineTo(r - tr, t)
        arc.set(r - 2 * tr, t, r, t + 2 * tr)
        path.arcTo(arc, -90f, 90f)
        path.lineTo(r, bo - br)
        arc.set(r - 2 * br, bo - 2 * br, r, bo)
        path.arcTo(arc, 0f, 90f)
        if (tail) {
            // Bottom edge runs out to the tip, then curves up into the side.
            val tailH = min(tailW * 2.2f, (bo - t) / 2f)
            path.lineTo(x0 + tailW * 0.15f, bo)
            path.cubicTo(x0 + tailW * 0.75f, bo - tailW * 0.1f, l, bo - tailH * 0.35f, l, bo - tailH)
            path.lineTo(l, t + tl)
        } else {
            path.lineTo(l + bl, bo)
            arc.set(l, bo - 2 * bl, l + 2 * bl, bo)
            path.arcTo(arc, 90f, 90f)
            path.lineTo(l, t + tl)
        }
        arc.set(l, t, l + 2 * tl, t + 2 * tl)
        path.arcTo(arc, 180f, 90f)
        path.close()
        if (rtl) {
            canvas.save()
            canvas.scale(-1f, 1f, b.exactCenterX(), b.exactCenterY())
            canvas.drawPath(path, paint)
            canvas.restore()
        } else {
            canvas.drawPath(path, paint)
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Real view counts: every account on this phone that opened a post counts once. */
object ViewCounter {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("passkal_v3_views", Context.MODE_PRIVATE)
    private fun key(ch: Channel, post: Post) = "v_${ch.id}_${post.id}"

    /** true = seen for the first time by this account. */
    fun markSeen(ctx: Context, ch: Channel, post: Post): Boolean {
        val me = Session.key(ctx).take(16)
        if (me.isEmpty()) return false
        val p = prefs(ctx)
        val set = p.getStringSet(key(ch, post), null) ?: emptySet()
        if (me in set) return false
        p.edit().putStringSet(key(ch, post), HashSet(set).apply { add(me) }).apply()
        return true
    }

    fun count(ctx: Context, ch: Channel, post: Post): Int {
        val local = prefs(ctx).getStringSet(key(ch, post), null)?.size ?: 0
        if (post.cloud) return max(post.views, local)
        return if (ch.owned) max(1, local) else DemoMedia.views(ch, post) + local
    }

    /** 999 · 1.2K · 12K · 1.2M (like Telegram). */
    fun format(n: Int): String {
        // Cut, never round up (1,250,000 → 1.2M), like Telegram.
        fun tenths(v: Int, unit: Int, suffix: String): String {
            val t = v / (unit / 10)
            return if (t % 10 == 0 || t >= 100) "${t / 10}$suffix" else "${t / 10}.${t % 10}$suffix"
        }
        return when {
            n >= 1_000_000 -> tenths(n, 1_000_000, "M")
            n >= 1_000 -> tenths(n, 1_000, "K")
            else -> n.toString()
        }
    }
}

/**
 * Message menu (Monogram style, compact): 12dp surfaceContainer card, 40dp rows with 20dp icons
 * and 14sp labels, delete in red after a thin line. It opens right where you touched (below the
 * finger, or above it near the bottom), fading + growing from that corner; the row lights up.
 */
object MessageMenu {
    fun show(
        act: V3Activity, s: Mg, row: View, bubble: View, items: List<SheetAction>, touchX: Float, touchY: Float,
        header: ((() -> Unit) -> View?)? = null,
    ) {
        val ctx = act
        val card = ctx.column().apply {
            background = rounded(s.surfaceContainer, ctx.dpf(12f))
            elevation = ctx.dpf(4f)
            setPadding(ctx.dp(4), ctx.dp(4), ctx.dp(4), ctx.dp(4))
            minimumWidth = ctx.dp(136)
        }
        var popupRef: PopupWindow? = null
        val top = header?.invoke { popupRef?.dismiss() }
        if (items.isEmpty() && top == null) return
        if (top != null) {
            card.addView(top, lp(WRAP, WRAP))
            if (items.isNotEmpty()) card.addView(View(ctx).apply { setBackgroundColor(alpha(s.outline, 0.25f)) }, lp(MATCH, 1).apply {
                setMargins(ctx.dp(8), ctx.dp(4), ctx.dp(8), ctx.dp(4))
            })
        }
        val popup = PopupWindow(card, WRAP, WRAP, true)
        popupRef = popup
        items.forEach { a ->
            val fg = if (a.danger) s.error else s.onSurface
            val r = ctx.row().apply {
                setPadding(ctx.dp(12), 0, ctx.dp(16), 0)
                minimumHeight = ctx.dp(40)
                background = rippleRound(fg, ctx.dpf(8f))
                isClickable = true
                setOnClickListener {
                    popup.dismiss()
                    a.onClick()
                }
            }
            r.addView(ctx.icon(a.icon, if (a.danger) s.error else s.onSurfaceVariant, 20))
            r.addView(ctx.text(a.label, Ty.bodyMedium, fg, 1), lp(WRAP, WRAP).apply { marginStart = ctx.dp(12) })
            card.addView(r, lp(MATCH, WRAP))
        }
        card.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val mw = card.measuredWidth
        val mh = card.measuredHeight
        val dm = ctx.resources.displayMetrics
        val margin = ctx.dp(12)
        val gap = ctx.dp(8)
        val rtl = act.rtl3
        // Where the finger was; if unknown, the middle of the bubble.
        var tx = touchX
        var ty = touchY
        if (tx < 0f || ty < 0f) {
            val loc = IntArray(2)
            bubble.getLocationOnScreen(loc)
            tx = loc[0] + bubble.width / 2f
            ty = loc[1] + bubble.height / 2f
        }
        var x = if (rtl) (tx - mw).toInt() else tx.toInt()
        x = x.coerceIn(margin, max(margin, dm.widthPixels - mw - margin))
        val topLimit = ctx.dp(72)
        val bottomLimit = dm.heightPixels - ctx.dp(80)
        val growUp = ty + gap + mh > bottomLimit
        var y = if (growUp) (ty - gap - mh).toInt() else (ty + gap).toInt()
        y = y.coerceIn(topLimit, max(topLimit, bottomLimit - mh))
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        popup.isOutsideTouchable = true
        popup.elevation = ctx.dpf(4f)

        // The message row lights up while the menu is open.
        val glow = ColorDrawable(alpha(s.primary, 0.12f))
        glow.alpha = 0
        val oldBg = row.background
        row.background = glow
        ValueAnimator.ofInt(0, 255).apply {
            duration = 160
            addUpdateListener { glow.alpha = it.animatedValue as Int }
            start()
        }
        popup.setOnDismissListener {
            ValueAnimator.ofInt(glow.alpha, 0).apply {
                duration = 160
                addUpdateListener { glow.alpha = it.animatedValue as Int }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: Animator) {
                        row.background = oldBg
                    }
                })
                start()
            }
        }
        card.alpha = 0f
        card.scaleX = 0.9f
        card.scaleY = 0.9f
        popup.showAtLocation(row, Gravity.NO_GRAVITY, x, y)
        Overlays.track(popup)
        card.post {
            card.pivotX = if (rtl) card.width.toFloat() else 0f
            card.pivotY = if (growUp) card.height.toFloat() else 0f
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(PathInterpolator(0.05f, 0.7f, 0.1f, 1f)).start()
        }
        row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}
