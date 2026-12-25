// Settings (opened with ⚙️ on your profile): Download settings and Language.
// Download settings: "Auto-download photos" with an iOS-style switch, and "Clear cache" with a
// small animation (ring fills, bin turns into a check, the size rolls down to 0).
package com.Passkalchannel

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.Locale
import kotlin.math.max

object CacheInfo {
    private fun dirSize(f: File): Long {
        if (f.isFile) return f.length()
        var total = 0L
        f.listFiles()?.forEach { total += dirSize(it) }
        return total
    }

    private fun photoBytes(ctx: Context, src: PhotoSource): Long = try {
        when {
            src.path != null -> File(src.path).length()
            src.asset != null -> try {
                ctx.assets.openFd(src.asset).use { it.length }
            } catch (e: Throwable) { Watch.caught(e, "v3_Settings.kt:39");
                ctx.assets.openFd(src.asset.substringAfterLast('/')).use { it.length }
            }
            else -> 0L
        }
    } catch (e: Throwable) { Watch.caught(e, "v3_Settings.kt:44");
        0L
    }

    /** Temporary files + photos of other channels that were downloaded. Call off the UI thread. */
    fun size(ctx: Context): Long {
        var total = dirSize(ctx.cacheDir) + MediaFiles.size(ctx)
        Demo.channels.filter { !it.owned }.forEach { ch ->
            ch.posts.forEach { p ->
                if (DownloadPrefs.isDownloaded(ctx, ch, p)) {
                    DemoMedia.asset(ch, p)?.let { total += photoBytes(ctx, PhotoSource.asset(it)) }
                }
            }
        }
        return total
    }

    fun clear(ctx: Context) {
        DownloadPrefs.clear(ctx)
        VideoThumbs.clear()
        ctx.cacheDir.listFiles()?.forEach { deleteAll(it) }
        // Downloaded pictures / files of the server: downloaded again when needed.
        MediaFiles.clear(ctx)
        Demo.channels.forEach { ch -> ch.posts.forEach { p -> if (p.cloud && !ch.owned) p.imagePath = null } }
    }

    private fun deleteAll(f: File) {
        if (f.isDirectory) f.listFiles()?.forEach { deleteAll(it) }
        try {
            f.delete()
        } catch (e: Throwable) { Watch.caught(e, "v3_Settings.kt:74");
        }
    }
}

class V3SettingsActivity : V3Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreen(build())
    }

    override fun onRestart() {
        super.onRestart()
        setScreen(build())
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(Txt.settings, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        root.addView(bar)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(dp(16), dp(8), dp(16), dp(24)) }
        // v35: "Passkal features" 💡 opens the @PasskalFeatures channel (news about new features).
        val feat = card(s)
        val fr = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { if (Once.ok("features_ch")) InternalLink.open(this@V3SettingsActivity, PublicLink.WEB + "PasskalFeatures") }
        }
        fr.addView(FrameLayout(this).apply {
            background = rounded(0xFFFFC53D.toInt(), dpf(12f))
            addView(SvgIcon(this@V3SettingsActivity, Icons35.BULB, 0xFF3D2A00.toInt()), flp(dp(22), dp(22), Gravity.CENTER))
        }, lp(dp(40), dp(40)))
        val ft = column()
        ft.addView(text(Tx35.featuresRow, Ty.bodyLarge, s.onSurface, 1))
        ft.addView(text(Tx35.featuresRowSub, Ty.bodySmall, s.onSurfaceVariant, 2))
        fr.addView(ft, lp(0, WRAP, 1f).apply { marginStart = dp(14); marginEnd = dp(8) })
        // The chevron is auto-mirrored for right-to-left (flipping it again would point it the wrong way).
        fr.addView(icon(R.drawable.ic_chevron_right, s.onSurfaceVariant, 18))
        // v46: a warm amber wash so the features card reads as news, not as one more setting.
        feat.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(androidx.core.graphics.ColorUtils.blendARGB(s.surfaceContainerLow, 0xFFFFC53D.toInt(), if (s.dark) 0.12f else 0.22f), s.surfaceContainerLow),
        ).apply { cornerRadius = dpf(28f) }
        feat.addView(fr, lp(MATCH, WRAP))
        col.addView(feat, lp(MATCH, WRAP).apply { bottomMargin = dp(4) })
        // v46: grouped like a settings screen should be: General, Privacy and security, Help and community,
        // Terms and policies, Account; each with its title, the cards rising in one after another.
        val cards = ArrayList<View>()
        cards.add(feat)
        // v48: scan a channel's / post's / the app's QR code with the camera.
        val scanCard = card(s)
        val qrRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { if (Once.ok("qr_scan")) QrScanSheet(this@V3SettingsActivity).show() }
        }
        qrRow.addView(FrameLayout(this).apply {
            background = rounded(s.primaryContainer, dpf(12f))
            addView(SvgIcon(this@V3SettingsActivity, Icons34.CAMERA, s.onPrimaryContainer), flp(dp(22), dp(22), Gravity.CENTER))
        }, lp(dp(40), dp(40)))
        val qrCol = column()
        qrCol.addView(text(Tx48.qrScan, Ty.bodyLarge, s.onSurface, 1))
        qrCol.addView(text(Tx48.qrHint, Ty.bodySmall, s.onSurfaceVariant, 2))
        qrRow.addView(qrCol, lp(0, WRAP, 1f).apply { marginStart = dp(14); marginEnd = dp(8) })
        qrRow.addView(icon(R.drawable.ic_chevron_right, s.onSurfaceVariant, 18))
        scanCard.addView(qrRow, lp(MATCH, WRAP))
        col.addView(scanCard, lp(MATCH, WRAP).apply { topMargin = dp(8) })
        cards.add(scanCard)
        fun section(title: String, card: View, gap: Int = 8) {
            col.addView(sectionHeader(title, s), lp(MATCH, WRAP).apply { topMargin = dp(gap) })
            col.addView(card, lp(MATCH, WRAP))
            cards.add(card)
        }
        val c = card(s)
        c.addView(infoRow(s, Tx3.downloadSettings, "", R.drawable.ic_download, s.primary, trailing = R.drawable.ic_chevron_right) {
            open(V3DownloadSettingsActivity::class.java)
        })
        c.addView(cardDivider(s))
        c.addView(infoRow(s, Txt.language, if (Lang.isArabic(this)) Txt.languageArabic else Txt.languageEnglish,
            R.drawable.ic_language, s.secondary, trailing = R.drawable.ic_chevron_right) { open(SettingsActivity::class.java) })
        c.addView(cardDivider(s))
        c.addView(infoRow(s, Tx6.themeRow, Tx6.themeRowSub, R.drawable.ic_palette, s.primary, trailing = R.drawable.ic_chevron_right) {
            open(V8ThemeActivity::class.java)
        })
        c.addView(cardDivider(s))
        c.addView(infoRow(s, Tx6.textRow, Tx6.textRowSub, R.drawable.ic_text_fields, s.secondary, trailing = R.drawable.ic_chevron_right) {
            open(V21TextSizeActivity::class.java)
        })
        section(Tx46d.secGeneral, c, 4)

        // Privacy and security: "Block screenshots" (v44, the whole app; private channels always block them),
        // then the 2F key (allowed accounts) and self-destruct.
        val sec = card(s)
        val ssw = IosSwitch(this, s.dark)
        ssw.setChecked(ShotGuard.all(this), false)
        ssw.onChange = { on -> ShotGuard.setAll(this, on) }
        val sr = row().apply {
            setPadding(dp(16), dp(14), dp(12), dp(14))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener {
                ssw.setChecked(!ssw.checked, true)
                ShotGuard.setAll(this@V3SettingsActivity, ssw.checked)
            }
        }
        sr.addView(IconBox.make(this, s, R.drawable.ic_visibility, s.primary, IconBox.ROW, IconBox.ICON))
        val st = column()
        st.addView(text(Tx44.screenshotsTitle, Ty.bodyLarge, s.onSurface))
        st.addView(text(Tx44.screenshotsBody, Ty.bodySmall, s.onSurfaceVariant))
        sr.addView(st, lp(0, WRAP, 1f).apply { marginStart = dp(16); marginEnd = dp(12) })
        sr.addView(ssw)
        sec.addView(sr)
        if (Backend.REMOTE && Session.loggedIn(this)) {
            sec.addView(cardDivider(s))
            if (LockState.allowed(this)) {
                sec.addView(infoRow(s, Tx6.lockRow, if (LockState.on(this)) Tx6.lockRowOn else Tx6.lockRowOff, R.drawable.ic_shield, s.accent,
                    trailing = R.drawable.ic_chevron_right) { open(V16LockSetupActivity::class.java) })
                sec.addView(cardDivider(s))
                if (LockState.on(this)) {
                    lateinit var awayRow: android.widget.LinearLayout
                    fun drawAway() {
                        val i = sec.indexOfChild(awayRow)
                        sec.removeView(awayRow)
                        awayRow = infoRow(s, Tx6.lockAwayRow, LockState.awayLabel(LockState.away(this)), R.drawable.ic_shield, s.accent,
                            trailing = R.drawable.ic_chevron_right) { LockState.pickAway(this) { drawAway() } }
                        sec.addView(awayRow, i)
                    }
                    awayRow = infoRow(s, Tx6.lockAwayRow, LockState.awayLabel(LockState.away(this)), R.drawable.ic_shield, s.accent,
                        trailing = R.drawable.ic_chevron_right) { LockState.pickAway(this) { drawAway() } }
                    sec.addView(awayRow)
                    sec.addView(cardDivider(s))
                }
            }
            var sdDays = 0
            val sdNote = text(Tx6.sdOnNote, Ty.bodyMedium, s.error).apply { setPadding(dp(16), 0, dp(16), dp(14)); visibility = View.GONE }
            lateinit var sdRow: android.widget.LinearLayout
            fun drawSd(days: Int) {
                sdDays = days
                val i = sec.indexOfChild(sdRow)
                sec.removeView(sdRow)
                sdRow = infoRow(s, Tx6.sdRow, SelfDestruct.label(days), R.drawable.ic_delete, if (days > 0) s.error else s.tertiary,
                    trailing = R.drawable.ic_chevron_right) { SelfDestruct.pick(this, sdDays) { drawSd(it) } }
                sec.addView(sdRow, i)
                sdNote.visibility = if (days > 0) View.VISIBLE else View.GONE
            }
            sdRow = infoRow(s, Tx6.sdRow, "…", R.drawable.ic_delete, s.tertiary, trailing = R.drawable.ic_chevron_right) {
                SelfDestruct.pick(this, sdDays) { drawSd(it) }
            }
            sec.addView(sdRow)
            sec.addView(sdNote)
            SelfDestruct.load(this) { d -> if (!isFinishing && d >= 0) drawSd(d) }
        }
        section(Tx46d.secPrivacy, sec)

        // Help and community: help, Passkal's official channel (v38), GitHub Passkal (v37), feedback (v36).
        val help = card(s)
        help.addView(infoRow(s, Tx6.helpRow, Tx6.helpRowSub, R.drawable.ic_help, s.tertiary, trailing = R.drawable.ic_chevron_right) {
            open(V6HelpActivity::class.java)
        })
        help.addView(cardDivider(s))
        help.addView(infoRow(s, Tx35.officialRow, "@Passkal", R.drawable.ic_campaign, s.primary, trailing = R.drawable.ic_chevron_right) {
            if (Once.ok("official_ch")) InternalLink.open(this, PublicLink.WEB + "Passkal")
        })
        help.addView(cardDivider(s))
        help.addView(infoRow(s, Tx35.githubRow, Tx35.githubRowSub, R.drawable.ic_github, s.primary, trailing = R.drawable.ic_chevron_right) {
            InternalLink.open(this, PublicLink.WEB + "Gitpass")
        })
        help.addView(cardDivider(s))
        help.addView(infoRow(s, Tx35.fbTitle, Tx35.fbRowSub, R.drawable.ic_chat, s.primary, trailing = R.drawable.ic_chevron_right) {
            open(V36FeedbackActivity::class.java)
        })
        section(Tx46d.secCommunity, help)

        val legal = card(s)
        legal.addView(infoRow(s, Tx6.termsTitle, "", R.drawable.ic_doc, s.tertiary, trailing = R.drawable.ic_chevron_right) {
            openLegal(PrivacyStore.TERMS)
        })
        legal.addView(cardDivider(s))
        legal.addView(infoRow(s, Tx6.privacyTitle, "", R.drawable.ic_shield, s.tertiary, trailing = R.drawable.ic_chevron_right) {
            openLegal(PrivacyStore.PRIVACY)
        })
        section(Tx46d.secLegal, legal)

        // Deleting the account: its own card, in red, two steps.
        if (Backend.REMOTE && Session.loggedIn(this)) {
            val danger = card(s)
            danger.addView(infoRow(s, Tx6.deleteAccount, "", R.drawable.ic_delete, s.error, trailing = R.drawable.ic_chevron_right, valueColor = s.error) {
                open(V8DeleteAccountActivity::class.java)
            })
            section(Tx46d.secAccount, danger)
        }

        // The version, small and quiet at the very bottom (like Telegram's footer).
        col.addView(text(Fmt2.format(Tx46d.version, appVersion()), Ty.bodySmall, s.onSurfaceVariant, 1).apply {
            gravity = Gravity.CENTER
            alpha = 0.8f
        }, lp(MATCH, WRAP).apply { topMargin = dp(20) })
        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        // Cards rise in one after another.
        cards.forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = dpf(12f)
            v.animate().alpha(1f).translationY(0f).setStartDelay(i * 45L).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }
        return root
    }

    /** "45 (47)": the version name and number of this copy. */
    @Suppress("DEPRECATION")
    private fun appVersion(): String = try {
        val p = packageManager.getPackageInfo(packageName, 0)
        val code = if (android.os.Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()
        (p.versionName ?: "") + " (" + code + ")"
    } catch (e: Throwable) {
        ""
    }
}

/** Round badge for "Clear cache": bin → ring fills → check. */
class ClearBadge(ctx: Context, private val s: Mg) : FrameLayout(ctx) {
    private val iconView = ctx.icon(R.drawable.ic_delete, s.error, 20)
    private var progress = 0f
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.dpf(2.5f)
        strokeCap = Paint.Cap.ROUND
        color = s.error
    }

    init {
        setWillNotDraw(false)
        background = oval(alpha(s.error, 0.15f))
        addView(iconView, flp(ctx.dp(20), ctx.dp(20), Gravity.CENTER))
    }

    fun play(done: () -> Unit) {
        iconView.animate().rotationBy(-20f).setDuration(120).withEndAction {
            iconView.animate().rotationBy(20f).setDuration(120).start()
        }.start()
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 750
            interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    iconView.animate().scaleX(0f).scaleY(0f).setDuration(110).withEndAction {
                        iconView.setImageResource(R.drawable.ic_check)
                        iconView.imageTintList = ColorStateList.valueOf(s.primary)
                        background = oval(alpha(s.primary, 0.15f))
                        ring.color = s.primary
                        iconView.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(OvershootInterpolator(3f)).start()
                        done()
                        postDelayed({ reset() }, 1800)
                    }.start()
                }
            })
            start()
        }
    }

    private fun reset() {
        progress = 0f
        ring.color = s.error
        background = oval(alpha(s.error, 0.15f))
        iconView.animate().alpha(0f).setDuration(120).withEndAction {
            iconView.setImageResource(R.drawable.ic_delete)
            iconView.imageTintList = ColorStateList.valueOf(s.error)
            iconView.animate().alpha(1f).setDuration(160).start()
        }.start()
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (progress <= 0f) return
        val p = context.dpf(2f)
        canvas.drawArc(RectF(p, p, width - p, height - p), -90f, 360f * progress, false, ring)
    }
}

class V3DownloadSettingsActivity : V3Activity() {
    private lateinit var sizeText: TextView
    private lateinit var badge: ClearBadge
    private var bytes = -1L
    private var clearing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Demo.load(this)
        setScreen(build())
        measure()
    }

    private fun build(): View {
        val root = column().apply { setBackgroundColor(s.surface) }
        val bar = topBar(s.surface)
        bar.addView(iconButton(R.drawable.ic_arrow_back, s.onSurface, Txt.back) { finish() })
        bar.addView(text(Tx3.downloadSettings, Ty.titleLarge, s.onSurface, 1), lp(0, WRAP, 1f))
        root.addView(bar)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = column().apply { setPadding(dp(16), dp(8), dp(16), dp(24)) }

        // 1. Auto-download (iOS switch).
        val c1 = card(s)
        val sw = IosSwitch(this, s.dark)
        sw.setChecked(DownloadPrefs.auto(this), false)
        sw.onChange = { on -> DownloadPrefs.setAuto(this, on) }
        val r1 = row().apply {
            setPadding(dp(16), dp(14), dp(12), dp(14))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener {
                sw.setChecked(!sw.checked, true)
                DownloadPrefs.setAuto(this@V3DownloadSettingsActivity, sw.checked)
            }
        }
        r1.addView(IconBox.make(this, s, R.drawable.ic_download, s.primary, IconBox.ROW, IconBox.ICON))
        val t1 = column()
        t1.addView(text(Tx3.autoDownload, Ty.bodyLarge, s.onSurface))
        t1.addView(text(Tx3.autoDownloadBody, Ty.bodySmall, s.onSurfaceVariant))
        r1.addView(t1, lp(0, WRAP, 1f).apply { marginStart = dp(16); marginEnd = dp(12) })
        r1.addView(sw)
        c1.addView(r1)
        col.addView(c1, lp(MATCH, WRAP))

        // 1b. Copy to the gallery's "Passkal" folder (public channels only).
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val cg = card(s)
            val sg = IosSwitch(this, s.dark)
            sg.setChecked(PasskalFolder.on(this), false)
            sg.onChange = { on -> PasskalFolder.setOn(this, on) }
            val rg = row().apply {
                setPadding(dp(16), dp(14), dp(12), dp(14))
                background = rippleRect(s.onSurface)
                isClickable = true
                setOnClickListener {
                    sg.setChecked(!sg.checked, true)
                    PasskalFolder.setOn(this@V3DownloadSettingsActivity, sg.checked)
                }
            }
            rg.addView(IconBox.make(this, s, R.drawable.ic_image, s.tertiary, IconBox.ROW, IconBox.ICON))
            val tg = column()
            tg.addView(text(Tx6.galleryRow, Ty.bodyLarge, s.onSurface))
            tg.addView(text(Tx6.galleryRowSub, Ty.bodySmall, s.onSurfaceVariant))
            rg.addView(tg, lp(0, WRAP, 1f).apply { marginStart = dp(16); marginEnd = dp(12) })
            rg.addView(sg)
            cg.addView(rg)
            col.addView(cg, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        }

        // 2. Clear cache.
        col.addView(View(this), lp(1, dp(16)))
        val c2 = card(s)
        val r2 = row().apply {
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rippleRect(s.onSurface)
            isClickable = true
            setOnClickListener { clear() }
        }
        badge = ClearBadge(this, s)
        r2.addView(badge, lp(dp(40), dp(40)))
        val t2 = column()
        t2.addView(text(Tx3.clearCache, Ty.bodyLarge, s.error))
        t2.addView(text(Tx3.clearCacheBody, Ty.bodySmall, s.onSurfaceVariant))
        r2.addView(t2, lp(0, WRAP, 1f).apply { marginStart = dp(16); marginEnd = dp(12) })
        sizeText = text("…", Ty.labelLarge, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
        r2.addView(sizeText)
        c2.addView(r2)
        col.addView(c2, lp(MATCH, WRAP))

        scroll.addView(col)
        root.addView(scroll, lp(MATCH, 0, 1f))
        listOf<View>(c1, c2).forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = dpf(12f)
            v.animate().alpha(1f).translationY(0f).setStartDelay(i * 70L).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }
        return root
    }

    private fun measure() {
        val app = applicationContext
        Thread {
            val b = CacheInfo.size(app)
            runOnUiThread {
                bytes = b
                sizeText.text = FileStore.sizeText(b)
            }
        }.start()
    }

    private fun clear() {
        if (clearing) return
        if (bytes == 0L) {
            note(Tx3.cacheEmpty)
            return
        }
        clearing = true
        val freed = bytes
        val app = applicationContext
        badge.play {
            // The size slides away and 0 B comes in.
            sizeText.animate().alpha(0f).translationY(-dpf(10f)).setDuration(140).withEndAction {
                sizeText.text = FileStore.sizeText(0)
                sizeText.translationY = dpf(10f)
                sizeText.animate().alpha(1f).translationY(0f).setDuration(220).start()
            }.start()
            note(String.format(Locale.US, Tx3.cacheCleared, FileStore.sizeText(max(0L, freed))))
            bytes = 0L
            clearing = false
        }
        Thread { CacheInfo.clear(app) }.start()
    }
}
