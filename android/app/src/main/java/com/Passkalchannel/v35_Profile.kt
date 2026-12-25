// v35: the channel's profile and settings. Profile: Mute · Leave · Share tiles (no pin), "⋮" with Create shortcut
// and Auto-delete. Settings: Appearance (8 solid + 8 gradient colours, like Telegram), room background, welcome
// message (with a live preview), messages to the channel (off / everyone / members only), auto-delete, and
// "Delete channel" (only here now).
package com.Passkalchannel

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** A profile tile with a drawn icon (same look as the others). */
class SvgTile(ctx: Context, s: Mg, path: String, label: String, filled: Boolean, danger: Boolean = false, onClick: () -> Unit) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(ctx.dp(4), ctx.dp(12), ctx.dp(4), ctx.dp(10))
        val bg = if (filled) s.primary else s.surfaceContainerHigh
        val fg = when { filled -> s.onPrimary; danger -> s.error; else -> s.primary }
        background = rippleRound(if (filled) s.onPrimary else s.onSurface, ctx.dpf(20f), bg)
        isClickable = true
        contentDescription = label
        setOnClickListener { onClick() }
        addView(SvgIcon(ctx, path, fg), lp(ctx.dp(24), ctx.dp(24)))
        addView(ctx.text(label, Ty.labelMedium, if (filled) s.onPrimary else if (danger) s.error else s.onSurface, 2).apply { gravity = Gravity.CENTER },
            lp(WRAP, WRAP).apply { topMargin = ctx.dp(6) })
    }
}

/** The channel colours: 8 solid, then 8 two-tone gradients (index 0..15; -1 = the theme's own). */
object ChColors {
    val ALL = arrayOf(
        intArrayOf(0xFFE5484D.toInt()), intArrayOf(0xFFF76B15.toInt()), intArrayOf(0xFFA77B1D.toInt()), intArrayOf(0xFF2EA043.toInt()),
        intArrayOf(0xFF12A594.toInt()), intArrayOf(0xFF2F81F7.toInt()), intArrayOf(0xFF8E4EC6.toInt()), intArrayOf(0xFFD6409F.toInt()),
        intArrayOf(0xFFE5484D.toInt(), 0xFFF76B15.toInt()), intArrayOf(0xFFF76B15.toInt(), 0xFFFFC53D.toInt()), intArrayOf(0xFF8E4EC6.toInt(), 0xFFD6409F.toInt()),
        intArrayOf(0xFF2EA043.toInt(), 0xFF12A594.toInt()), intArrayOf(0xFF12A594.toInt(), 0xFF2F81F7.toInt()), intArrayOf(0xFF2F81F7.toInt(), 0xFF8E4EC6.toInt()),
        intArrayOf(0xFFD6409F.toInt(), 0xFFF76B15.toInt()), intArrayOf(0xFF0D1B2A.toInt(), 0xFF2F81F7.toInt()),
    )

    fun of(i: Int): IntArray? = ALL.getOrNull(i)

    fun drawable(i: Int, radius: Float, orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.TL_BR): GradientDrawable? {
        val c = of(i) ?: return null
        return GradientDrawable(orientation, if (c.size == 1) intArrayOf(c[0], c[0]) else c).apply { cornerRadius = radius }
    }

    /** The main colour (for text on the theme's background). */
    fun main(i: Int): Int? = of(i)?.get(0)
}

/** Saves one setting; the channel's extras come back and are kept on the phone. */
object ChSet {
    fun save(a: V3Activity, ch: Channel, body: JSONObject, done: (Boolean) -> Unit) {
        body.put("id", ch.id)
        Api.call(a, "POST", "/v1/channels/settings", body) { r ->
            val o = r.data?.optJSONObject("channel")
            if (r.ok && o != null) {
                ChExtra.read(a, ch.id, o)
                ch.version++
                done(true)
            } else {
                if (!a.isFinishing) a.errorNote(Cloud.message(r.error ?: "network"))
                done(false)
            }
        }
    }
}

/** A launcher shortcut straight into the channel. */
object ChShortcut {
    fun create(a: V3Activity, ch: Channel) {
        if (Build.VERSION.SDK_INT < 26) return a.errorNote(Tx35.shortcutOld)
        val sm = a.getSystemService(android.content.pm.ShortcutManager::class.java) ?: return a.errorNote(Tx35.shortcutOld)
        if (!sm.isRequestPinShortcutSupported) return a.errorNote(Tx35.shortcutOld)
        val size = a.dp(108)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val av = AvatarView(a, ch.title, 108, ch.photoPath)
        av.measure(View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY))
        av.layout(0, 0, size, size)
        av.draw(Canvas(bmp))
        val open = Intent(a, StartActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(Push12.EXTRA_OPEN, ch.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val info = android.content.pm.ShortcutInfo.Builder(a, "ch_" + ch.id)
            .setShortLabel(ch.title.take(24).ifEmpty { "Passkal" })
            .setLongLabel(ch.title.take(60).ifEmpty { "Passkal" })
            .setIcon(android.graphics.drawable.Icon.createWithBitmap(bmp))
            .setIntent(open)
            .build()
        try {
            sm.requestPinShortcut(info, null)
            a.note(Tx35.shortcutDone)
        } catch (e: Throwable) {
            Watch.caught(e, "v35_Profile.kt:shortcut")
            a.errorNote(Tx35.shortcutOld)
        }
    }
}

/* ---------- auto-delete ---------- */

object AutoDel {
    private const val D = 86400L
    val DAYS = (1..6).map { it * D }
    val WEEKS = (1..3).map { it * 7 * D }
    val MONTHS = (1..6).map { it * 30 * D }
    val YEAR = 365 * D

    fun label(sec: Long): String = when {
        sec <= 0 -> Tx35.autodelOff
        sec == YEAR -> Tx35.autodelYear
        sec % (30 * D) == 0L -> String.format(Locale.US, Tx35.autodelMonths, sec / (30 * D))
        sec % (7 * D) == 0L -> String.format(Locale.US, Tx35.autodelWeeks, sec / (7 * D))
        else -> String.format(Locale.US, Tx35.autodelDays, sec / D)
    }
}

/** "1 D" / "1 W" / "1 M" drawn inside a timer ring. */
class TimerBadge(ctx: Context, private val num: String, private val unit: String, private val color: Int) : View(ctx) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val d = resources.displayMetrics.density
        ring.strokeWidth = 2.4f * d
        ring.color = color
        r.set(ring.strokeWidth, ring.strokeWidth, w - ring.strokeWidth, h - ring.strokeWidth)
        c.drawArc(r, -60f, 300f, false, ring)
        // The little knob on top, like a timer.
        c.drawLine(w / 2, 0f, w / 2, ring.strokeWidth * 1.6f, ring)
        big.color = color
        big.textSize = h * 0.36f
        small.color = color
        small.textSize = h * 0.2f
        c.drawText(num, w / 2, h * 0.56f, big)
        c.drawText(unit, w / 2, h * 0.79f, small)
    }
}

class AutoDelSheet(private val a: V3Activity, private val ch: Channel, private val done: () -> Unit) : MgSheet(a, 0.82f) {
    private var cur = ChExtra.get(a, ch.id).optLong("autodel", 0L)

    init {
        val sv = ScrollView(a)
        val col = a.column().apply { setPadding(a.dp(20), 0, a.dp(20), a.dp(24)) }
        val head = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(IconBox.svg(a, s, Icons35.TIMER, s.primary, 44, 24))
        val ht = a.column()
        ht.addView(a.text(Tx35.autodelTitle, Ty.titleLarge, s.onSurface, 1))
        ht.addView(a.text(Tx35.autodelSub, Ty.bodySmall, s.onSurfaceVariant, 3))
        head.addView(ht, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        col.addView(head, lp(MATCH, WRAP))
        // Quick choices: 1 day · 1 week · 1 month (and Off).
        val quick = a.row().apply { gravity = Gravity.CENTER }
        fun chip(sec: Long, num: String, unit: String, label: String) {
            val on = cur == sec
            val c = a.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(a.dp(4), a.dp(12), a.dp(4), a.dp(10))
                background = rippleRound(s.onSurface, a.dpf(20f), if (on) alpha(s.primary, 0.14f) else s.surfaceContainerHigh)
                isClickable = true
                setOnClickListener { pick(sec) }
            }
            if (sec == 0L) c.addView(IconBox.svg(a, s, Icons35.CLOSE, s.onSurfaceVariant, 44, 22).apply { background = null })
            else c.addView(TimerBadge(a, num, unit, if (on) s.primary else s.onSurfaceVariant), lp(a.dp(44), a.dp(44)))
            c.addView(a.text(label, Ty.labelMedium, if (on) s.primary else s.onSurface, 1), lp(WRAP, WRAP).apply { topMargin = a.dp(6) })
            quick.addView(c, lp(0, WRAP, 1f).apply { marginStart = a.dp(4); marginEnd = a.dp(4) })
        }
        chip(0L, "", "", Tx35.autodelOff)
        chip(AutoDel.DAYS[0], "1", "D", Tx35.autodelDay1)
        chip(AutoDel.WEEKS[0], "1", "W", Tx35.autodelWeek1)
        chip(AutoDel.MONTHS[0], "1", "M", Tx35.autodelMonth1)
        col.addView(quick, lp(MATCH, WRAP).apply { topMargin = a.dp(18) })
        // Custom.
        col.addView(a.text(Tx35.autodelCustom, Ty.titleSmall, s.primary, 1), lp(MATCH, WRAP).apply { topMargin = a.dp(22); bottomMargin = a.dp(6) })
        val card = a.card(s)
        val all = AutoDel.DAYS + AutoDel.WEEKS + AutoDel.MONTHS + AutoDel.YEAR
        all.forEachIndexed { i, sec ->
            if (i > 0) card.addView(View(a).apply { setBackgroundColor(alpha(s.outlineVariant, 0.4f)) }, lp(MATCH, 1).apply { marginStart = a.dp(56) })
            val r = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener { pick(sec) }
            }
            val unit = when { sec == AutoDel.YEAR -> "Y"; sec % (30 * 86400L) == 0L -> "M"; sec % (7 * 86400L) == 0L -> "W"; else -> "D" }
            val n = when (unit) { "Y" -> 1L; "M" -> sec / (30 * 86400L); "W" -> sec / (7 * 86400L); else -> sec / 86400L }
            r.addView(TimerBadge(a, n.toString(), unit, if (cur == sec) s.primary else s.onSurfaceVariant), lp(a.dp(28), a.dp(28)))
            r.addView(a.text(AutoDel.label(sec), Ty.bodyLarge, s.onSurface, 1), lp(0, WRAP, 1f).apply { marginStart = a.dp(14) })
            if (cur == sec) r.addView(SvgIcon(a, Icons35.CHECK, s.primary), lp(a.dp(20), a.dp(20)))
            card.addView(r, lp(MATCH, WRAP))
        }
        col.addView(card, lp(MATCH, WRAP))
        sv.addView(col)
        content.addView(sv, flp(MATCH, MATCH))
    }

    private fun pick(sec: Long) {
        if (sec == cur) return close()
        val apply = {
            close()
            ChSet.save(a, ch, JSONObject().put("autodel", sec)) { ok ->
                if (ok) {
                    a.note(if (sec > 0) String.format(Locale.US, Tx35.autodelOn, AutoDel.label(sec)) else Tx35.autodelDone0)
                    done()
                }
            }
        }
        if (sec == 0L) return apply()
        Confirm35.show(a, s, Tx35.autodelTitle, String.format(Locale.US, Tx35.autodelWarn, AutoDel.label(sec)), Tx35.autodelYes, Txt.cancel) { apply() }
    }
}

/* ---------- messages to the channel ---------- */

class DmModeSheet(private val a: V3Activity, private val ch: Channel, private val done: () -> Unit) : MgSheet(a) {
    init {
        val cur = ChExtra.dm(a, ch.id)
        val col = a.column().apply { setPadding(a.dp(20), 0, a.dp(20), a.dp(20)) }
        val head = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(IconBox.svg(a, s, Icons35.MESSAGE, s.primary, 44, 24))
        val ht = a.column()
        ht.addView(a.text(Tx35.dmSetTitle, Ty.titleLarge, s.onSurface, 1))
        ht.addView(a.text(Tx35.dmSetSub, Ty.bodySmall, s.onSurfaceVariant, 3))
        head.addView(ht, lp(0, WRAP, 1f).apply { marginStart = a.dp(12) })
        col.addView(head, lp(MATCH, WRAP).apply { bottomMargin = a.dp(14) })
        val card = a.card(s)
        listOf(
            Triple(0, Tx35.dmSetOff, Tx35.dmSetOffSub),
            Triple(1, Tx35.dmSetAll, Tx35.dmSetAllSub),
            Triple(2, Tx35.dmSetMembers, Tx35.dmSetMembersSub),
        ).forEachIndexed { i, (v, t, sub) ->
            if (i > 0) card.addView(View(a).apply { setBackgroundColor(alpha(s.outlineVariant, 0.4f)) }, lp(MATCH, 1).apply { marginStart = a.dp(56) })
            val r = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener {
                    close()
                    if (v == cur) return@setOnClickListener
                    ChSet.save(a, ch, JSONObject().put("dm", v)) { ok -> if (ok) { a.note(Tx35.saved35); done() } }
                }
            }
            val radio = Radio35(a, s).apply { on = v == cur }
            r.addView(radio, lp(a.dp(24), a.dp(24)))
            val tt = a.column()
            tt.addView(a.text(t, Ty.bodyLarge, s.onSurface, 1))
            tt.addView(a.text(sub, Ty.bodySmall, s.onSurfaceVariant, 2))
            r.addView(tt, lp(0, WRAP, 1f).apply { marginStart = a.dp(16) })
            card.addView(r, lp(MATCH, WRAP))
        }
        col.addView(card, lp(MATCH, WRAP))
        content.addView(col, flp(MATCH, WRAP))
    }
}

/* ---------- appearance ---------- */

class AppearanceSheet(private val a: V3Activity, private val ch: Channel, private val done: () -> Unit) : MgSheet(a, 0.8f) {
    private var cur = ChExtra.color(a, ch.id)
    private val band = FrameLayout(a)
    private val title = a.text(ch.title, Ty.titleLarge, Color.WHITE, 1)
    private val sub = a.text(Tx35.appearPreviewSub, Ty.bodySmall, 0xDDFFFFFF.toInt(), 1)
    private val dots = ArrayList<View>()

    init {
        val col = a.column().apply { setPadding(a.dp(20), 0, a.dp(20), a.dp(20)) }
        col.addView(a.text(Tx35.appearTitle, Ty.titleLarge, s.onSurface, 1), lp(MATCH, WRAP))
        col.addView(a.text(Tx35.appearSub, Ty.bodySmall, s.onSurfaceVariant, 3), lp(MATCH, WRAP).apply { topMargin = a.dp(4) })
        // Preview: the channel's header in the chosen colour.
        val inner = a.column().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(a.dp(16), a.dp(20), a.dp(16), a.dp(18)) }
        inner.addView(AvatarView(a, ch.title, 64, ch.photoPath), lp(a.dp(64), a.dp(64)))
        title.gravity = Gravity.CENTER
        inner.addView(title, lp(WRAP, WRAP).apply { topMargin = a.dp(10) })
        inner.addView(sub, lp(WRAP, WRAP))
        band.addView(inner, flp(MATCH, WRAP))
        col.addView(band, lp(MATCH, WRAP).apply { topMargin = a.dp(16) })
        col.addView(a.text(Tx35.appearSolid, Ty.titleSmall, s.onSurfaceVariant, 1), lp(MATCH, WRAP).apply { topMargin = a.dp(18) })
        col.addView(rowOf(0 until 8), lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        col.addView(a.text(Tx35.appearGradient, Ty.titleSmall, s.onSurfaceVariant, 1), lp(MATCH, WRAP).apply { topMargin = a.dp(14) })
        col.addView(rowOf(8 until 16), lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        val btns = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        btns.addView(a.textButton(Tx35.appearReset, s) { cur = -1; paint() }, lp(WRAP, a.dp(48)))
        btns.addView(View(a), lp(0, 1, 1f))
        btns.addView(a.filledButton(Txt.save, s, 48) {
            close()
            ChSet.save(a, ch, JSONObject().put("color", cur)) { ok -> if (ok) { a.note(Tx35.saved35); done() } }
        }, lp(WRAP, a.dp(48)))
        col.addView(btns, lp(MATCH, WRAP).apply { topMargin = a.dp(18) })
        val sv = ScrollView(a)
        sv.addView(col)
        content.addView(sv, flp(MATCH, MATCH))
        paint()
    }

    private fun rowOf(range: IntRange): View {
        val r = a.row().apply { gravity = Gravity.CENTER }
        range.forEach { i ->
            val holder = FrameLayout(a).apply { isClickable = true; setOnClickListener { cur = i; paint(); bounce(this) } }
            val d = View(a).apply { background = ChColors.drawable(i, a.dpf(18f)) }
            holder.addView(d, flp(a.dp(34), a.dp(34), Gravity.CENTER))
            val check = SvgIcon(a, Icons35.CHECK, Color.WHITE).apply { tag = "check" }
            holder.addView(check, flp(a.dp(18), a.dp(18), Gravity.CENTER))
            holder.tag = i
            dots.add(holder)
            r.addView(holder, lp(0, a.dp(44), 1f))
        }
        return r
    }

    private fun bounce(v: View) {
        v.scaleX = 0.82f; v.scaleY = 0.82f
        v.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(OvershootInterpolator(3f)).start()
    }

    private fun paint() {
        val r = a.dpf(24f)
        band.background = ChColors.drawable(cur, r) ?: GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(s.primary, s.primary)).apply { cornerRadius = r }
        dots.forEach { h ->
            val on = h.tag == cur
            (h as FrameLayout).findViewWithTag<View>("check")?.visibility = if (on) View.VISIBLE else View.GONE
            h.getChildAt(0).apply {
                val bg = background as? GradientDrawable
                bg?.setStroke(if (on) a.dp(3) else 0, alpha(s.onSurface, 0.85f))
            }
        }
    }
}

/* ---------- room background ---------- */

object RoomBg {
    fun pick(a: V3Activity, ch: Channel, done: () -> Unit) {
        val has = ChExtra.get(a, ch.id).optString("rbg").isNotEmpty()
        val acts = ArrayList<SheetAction>()
        acts.add(SheetAction(Tx35.roomBgPick, R.drawable.ic_image) { choose(a, ch, done) })
        if (has) acts.add(SheetAction(Tx35.roomBgRemove, R.drawable.ic_delete, danger = true) {
            ChSet.save(a, ch, JSONObject().put("rbg", "")) { ok -> if (ok) { a.note(Tx35.saved35); done() } }
        })
        ActionSheet(a, Tx35.roomBgTitle, acts).show()
    }

    private fun choose(a: V3Activity, ch: Channel, done: () -> Unit) {
        LockGate.expectExternal()
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        a.launch(i) { code, data ->
            val u = data?.data ?: return@launch
            if (code != android.app.Activity.RESULT_OK) return@launch
            // Our own cropper (size, crop, rotate), then normal / dim / light / blur (as for the chat background), then ✓.
            PhotoEditor3.open(a, u, false, maxSide = 1280, startTab = 0) { cropped ->
              BgAdjustSheet(a, cropped, forRoom = true) { out ->
                a.note(Tx35.roomBgSending)
                val app = a.applicationContext
                Thread {
                    val clean = SafeImages.import(app, Uri.fromFile(File(out)), 1280)
                    if (clean != out) File(out).delete()
                    a.runOnUiThread {
                        if (clean == null) return@runOnUiThread a.errorNote(Tx35.dmPhotoBad)
                        Cloud.uploadPicture(a, clean) { key, err ->
                            if (key == null) return@uploadPicture a.errorNote(Cloud.message(err ?: "network"))
                            ChSet.save(a, ch, JSONObject().put("rbg", key)) { ok -> if (ok) { a.note(Tx35.roomBgDone); done() } }
                        }
                    }
                }.start()
              }.show()
            }
        }
    }

    /** In the room: the picture behind everything, dimmed so the text stays readable. */
    fun into(a: V3Activity, ch: Channel, host: FrameLayout, dark: Boolean) {
        val key = ChExtra.get(a, ch.id).optString("rbg")
        if (key.isEmpty()) return
        val iv = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        val dim = View(a).apply { setBackgroundColor(if (dark) 0x80000000.toInt() else 0x55FFFFFF) }
        host.addView(iv, 0, flp(MATCH, MATCH))
        host.addView(dim, 1, flp(MATCH, MATCH))
        RoomPics.get(a, key) { p ->
            if (p == null) return@get
            Thread {
                val b = Images.load(p, a.resources.displayMetrics.heightPixels)
                a.runOnUiThread { if (b != null) { iv.setImageBitmap(b); iv.animate().alpha(1f).setDuration(260).start() } }
            }.start()
        }
    }
}

/* ---------- welcome message (a page of its own, with a preview) ---------- */

class V35WelcomeActivity : V3Activity() {
    private lateinit var ch: Channel
    private lateinit var input: EditText
    private lateinit var preview: TextView
    private lateinit var count: TextView
    private lateinit var saveBtn: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ch = Demo.find(intent.getLongExtra("id", 0L)) ?: return finish()
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(Tx35.welcomeTitle, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        saveBtn = FilledIconButton(this, s, R.drawable.ic_check, Txt.save) { save() }
        bar.addView(saveBtn)
        root.addView(bar)
        val sv = ScrollView(this)
        val col = column().apply { setPadding(dp(16), dp(8), dp(16), dp(32)) }
        col.addView(text(Tx35.welcomeSub, Ty.bodyMedium, s.onSurfaceVariant), lp(MATCH, WRAP))
        input = EditText(this).apply {
            hint = Tx35.welcomeHint
            style(Ty.bodyLarge, s.onSurface)
            setHintTextColor(s.onSurfaceVariant)
            background = rounded(s.surfaceContainerHigh, dpf(20f))
            setPadding(dp(16), dp(14), dp(16), dp(14))
            minHeight = dp(96)
            gravity = Gravity.TOP or Gravity.START
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(100))
            setText(ChExtra.get(this@V35WelcomeActivity, ch.id).optString("welcome"))
        }
        col.addView(input, lp(MATCH, WRAP).apply { topMargin = dp(14) })
        count = text("", Ty.labelSmall, s.onSurfaceVariant, 1).apply { gravity = Gravity.END }
        col.addView(count, lp(MATCH, WRAP).apply { topMargin = dp(4) })
        // Preview: exactly what a person who just joined sees.
        col.addView(sectionHeader(Tx35.welcomePreview, s), lp(MATCH, WRAP))
        val box = FrameLayout(this).apply {
            background = rounded(s.surfaceContainerLow, dpf(24f))
            setPadding(dp(14), dp(18), dp(14), dp(18))
        }
        val card = column().apply {
            background = rounded(alpha(s.primary, 0.1f), dpf(18f))
            setPadding(dp(14), dp(10), dp(14), dp(12))
        }
        val head = row().apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(AvatarView(this, ch.title, 28, ch.photoPath), lp(dp(28), dp(28)))
        head.addView(text(Tx35.welcomeFrom + " " + ch.title, Ty.labelLarge, s.primary, 1), lp(0, WRAP, 1f).apply { marginStart = dp(8) })
        card.addView(head)
        preview = text("", Ty.bodyLarge, s.onSurface).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
        card.addView(preview, lp(MATCH, WRAP).apply { topMargin = dp(6) })
        card.addView(text(Tx35.welcomeOnlyYou, Ty.labelSmall, s.onSurfaceVariant, 2), lp(MATCH, WRAP).apply { topMargin = dp(8) })
        box.addView(card, flp(MATCH, WRAP))
        col.addView(box, lp(MATCH, WRAP))
        sv.addView(col)
        root.addView(sv, lp(MATCH, 0, 1f))
        setScreen(root)
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, x: Int, y: Int, z: Int) {}
            override fun onTextChanged(t: CharSequence?, x: Int, y: Int, z: Int) {}
            override fun afterTextChanged(e: Editable?) { sync() }
        })
        sync()
    }

    private fun sync() {
        val t = input.text?.toString().orEmpty()
        count.text = String.format(Locale.US, "%d / 100", t.length)
        preview.text = t.trim().ifEmpty { Tx35.welcomeEmpty }
        preview.alpha = if (t.isBlank()) 0.5f else 1f
    }

    private fun save() {
        if (!Once.ok("welcome_save", 1200)) return
        val v = input.text?.toString()?.trim().orEmpty().replace(Regex("\n{2,}"), "\n")
        ChSet.save(this, ch, JSONObject().put("welcome", v)) { ok -> if (ok) { note(Tx35.saved35); finish() } }
    }
}

/** The settings rows added to the channel's settings page. */
object ChSettings {
    fun addTo(a: V3Activity, s: Mg, col: LinearLayout, ch: Channel, redraw: () -> Unit) {
        if (!ch.cloud || !Backend.REMOTE || ch.official) return
        val owner = ch.owned
        fun row(icon: String, title: String, sub: String, tint: Int, danger: Boolean = false, click: () -> Unit): View {
            val r = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener { if (Once.ok("chset_$title")) click() }
            }
            r.addView(IconBox.svg(a, s, icon, tint, 36, 20))
            val t = a.column()
            t.addView(a.text(title, Ty.bodyLarge, if (danger) s.error else s.onSurface, 1))
            if (sub.isNotEmpty()) t.addView(a.text(sub, Ty.bodySmall, s.onSurfaceVariant, 2).apply { tag = "sub" })
            r.addView(t, lp(0, WRAP, 1f).apply { marginStart = a.dp(14); marginEnd = a.dp(8) })
            if (!danger) r.addView(a.icon(R.drawable.ic_chevron_right, s.onSurfaceVariant, 18).apply { if (a.rtl3) scaleX = -1f })
            return r
        }
        fun cardOf(vararg rows: View?): View {
            val c = a.card(s)
            rows.filterNotNull().forEachIndexed { i, v ->
                if (i > 0) c.addView(View(a).apply { setBackgroundColor(alpha(s.outlineVariant, 0.4f)) }, lp(MATCH, 1).apply { marginStart = a.dp(66) })
                c.addView(v, lp(MATCH, WRAP))
            }
            return c
        }
        val ex = ChExtra.get(a, ch.id)
        val colorName = if (ex.optInt("color", -1) >= 0) Tx35.appearCustom else Tx35.appearDefault
        col.addView(a.sectionHeader(Tx35.appearTitle, s), lp(MATCH, WRAP))
        col.addView(cardOf(
            row(Icons35.PALETTE, Tx35.appearTitle, colorName, s.primary) { AppearanceSheet(a, ch, redraw).show() },
            row(Icons35.IMAGE, Tx35.roomBgTitle, if (ex.optString("rbg").isNotEmpty()) Tx35.roomBgOn else Tx35.roomBgOff, s.tertiary) { RoomBg.pick(a, ch, redraw) },
        ), lp(MATCH, WRAP))
        col.addView(a.sectionHeader(Tx35.setPeople, s), lp(MATCH, WRAP))
        val w = ex.optString("welcome")
        val dm = ex.optInt("dm", 0)
        col.addView(cardOf(
            row(Icons35.BULB, Tx35.welcomeTitle, w.ifEmpty { Tx35.welcomeNone }, s.primary) { a.open(V35WelcomeActivity::class.java, ch.id) },
            if (owner) row(Icons35.MESSAGE, Tx35.dmSetTitle, when (dm) { 1 -> Tx35.dmSetAll; 2 -> Tx35.dmSetMembers; else -> Tx35.dmSetOff }, s.secondary) { DmModeSheet(a, ch, redraw).show() } else null,
            if (owner) row(Icons35.TIMER, Tx35.autodelTitle, AutoDel.label(ex.optLong("autodel", 0L)), s.tertiary) { AutoDelSheet(a, ch, redraw).show() } else null,
        ), lp(MATCH, WRAP))
        if (owner) {
            if (ch.isPublic) {
            col.addView(a.sectionHeader(Tx48.protTitle, s), lp(MATCH, WRAP))
            col.addView(cardOf(
                run {
                    var pr: View? = null
                    pr = row(Icons35.SHIELD, Tx48.protTitle, if (ch.prot) Tx48.protOn else Tx48.protOff, s.tertiary) {
                        val want = !ch.prot
                        val subV = pr?.findViewWithTag<View>("sub") as? TextView
                        ch.prot = want
                        subV?.text = if (want) Tx48.protOn else Tx48.protOff
                        a.note(if (want) Tx48.protOnNote else Tx48.protOffNote)
                        try {
                            Api.call(a, "POST", "/v1/channels/settings", org.json.JSONObject().put("id", ch.id).put("prot", want)) { r ->
                                try {
                                    if (r.ok) {
                                        ch.version++
                                        Demo.save(a.applicationContext)
                                    } else {
                                        ch.prot = !want
                                        if (!a.isFinishing && !a.isDestroyed) {
                                            subV?.text = if (!want) Tx48.protOn else Tx48.protOff
                                            a.errorNote(Cloud.message(r.error ?: "network"))
                                        }
                                    }
                                } catch (e: Throwable) { Watch.caught(e, "v35_Profile.kt:prot") }
                            }
                        } catch (e: Throwable) { Watch.caught(e, "v35_Profile.kt:prot") }
                    }
                    pr
                },
            ), lp(MATCH, WRAP))
            col.addView(a.text(Tx48.protNote, Ty.bodySmall, s.onSurfaceVariant), lp(MATCH, WRAP).apply { setMargins(a.dp(16), a.dp(8), a.dp(16), 0) })
            }
            // v46: auto-disappear protection (owner only).
            col.addView(a.sectionHeader(Tx46.vanishSection, s), lp(MATCH, WRAP))
            col.addView(cardOf(Vanish46.row(a, s, ch, redraw)), lp(MATCH, WRAP))
            col.addView(View(a), lp(MATCH, a.dp(16)))
            col.addView(cardOf(
                row(Icons35.DELETE, Tx6.deleteForever, "", s.error, danger = true) {
                    ChannelRemoval.ask(a, s, ch) { LeaveFlow.closeToHome(a, Tx6.channelDeletedDone) }
                },
            ), lp(MATCH, WRAP))
        }
    }
}

/* ---------- emoji status (channel owners, free): a moving emoji after your name ---------- */

/**
 * v35: the channel's own moving emoji, right after its name (in the chat, its page and the list) — like a mark.
 * Only the owner sets it (a small emoji button next to the name until one is chosen; then a tap on it changes or
 * removes it). Moving Passkal emoji only, never the check-mark ones (they would look like verification).
 */
object EmojiStatus {
    fun ok(id: String): Boolean {
        if (!PkStore.isId(id)) return false
        val n = id.drop(1).toIntOrNull() ?: return false
        return n !in 1..24 && n !in 259..263
    }

    private fun owner(ch: Channel) = ch.owned && ch.cloud && !ch.official && Backend.REMOTE

    fun pick(a: V3Activity, ch: Channel, done: () -> Unit) {
        val s = a.s
        val sheet = MgSheet(a, 0.72f)
        val col = a.column()
        val head = a.row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(20), 0, a.dp(12), a.dp(8)) }
        val ht = a.column()
        ht.addView(a.text(Tx35.esTitle, Ty.titleLarge, s.onSurface, 1))
        ht.addView(a.text(Tx35.esSub, Ty.bodySmall, s.onSurfaceVariant, 2))
        head.addView(ht, lp(0, WRAP, 1f))
        if (ChExtra.es(a, ch.id).isNotEmpty()) head.addView(a.textButton(Tx35.esRemove, s) { sheet.close(); set(a, ch, "", done) })
        col.addView(head, lp(MATCH, WRAP))
        val panel = EmojiPanel(a, s, onEmoji = { e -> sheet.close(); set(a, ch, e, done) }, onDelete = {}, only = { ok(it) })
        col.addView(panel, lp(MATCH, 0, 1f))
        sheet.content.addView(col, flp(MATCH, MATCH))
        panel.post { panel.refresh() }
        sheet.show()
    }

    private fun set(a: V3Activity, ch: Channel, id: String, done: () -> Unit) {
        val old = ChExtra.es(a, ch.id)
        // At once on screen; the server confirms (and puts the old one back if it says no).
        ChExtra.put(a, ch.id, "es", id)
        done()
        ChSet.save(a, ch, JSONObject().put("es", id)) { ok ->
            if (!ok) {
                ChExtra.put(a, ch.id, "es", old)
                if (!a.isFinishing) done()
            }
        }
    }

    /**
     * After the channel's name: its emoji (the owner taps it to change it), or the owner's small "choose" button.
     * [host] sits in the name's row; it is filled again after a change. [tap] false = only shown (the list).
     */
    fun into(a: V3Activity, ch: Channel, host: FrameLayout, sizeDp: Int, tap: Boolean = true) {
        host.removeAllViews()
        val es = ChExtra.es(a, ch.id)
        val mine = owner(ch) && tap
        val v: View = when {
            es.isNotEmpty() && PkStore.isId(es) && !PkStore.blocked(es) -> PkView(a, es, loop = true)
            mine -> FrameLayout(a).apply {
                background = rippleRound(a.s.primary, a.dpf(sizeDp / 2f), alpha(a.s.primary, 0.12f))
                addView(SvgIcon(a, Icons35.EMOJI, a.s.primary), flp(a.dp(sizeDp * 2 / 3), a.dp(sizeDp * 2 / 3), Gravity.CENTER))
            }
            else -> {
                host.visibility = View.GONE
                return
            }
        }
        host.visibility = View.VISIBLE
        v.contentDescription = Tx35.esTitle
        if (mine) {
            v.isClickable = true
            v.setOnClickListener { if (Once.ok("es_pick")) pick(a, ch) { if (!a.isFinishing) into(a, ch, host, sizeDp, tap) } }
        }
        host.addView(v, flp(a.dp(sizeDp), a.dp(sizeDp), Gravity.CENTER))
    }

    /** A host for [into], already placed after the name. */
    fun host(a: V3Activity, nameRow: LinearLayout): FrameLayout = FrameLayout(a).also {
        nameRow.addView(it, lp(WRAP, WRAP).apply { marginStart = a.dp(5) })
    }
}
