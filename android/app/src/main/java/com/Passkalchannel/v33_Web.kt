// v33: a link shows what it leads to before it opens (title, words, site, picture: all read by the
// server, so the site never sees the reader), then opens inside the app (or in the browser).
// Also: the "Verified by Passkal" line, the channel's interest (required once), and the ads info.
package com.Passkalchannel

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

object Web33 {
    const val ADS_PAGE = "https://passkalcom.web.app/passkalads"

    /** Inside the app, in the page viewer (https only). */
    fun open(ctx: Context, url: String) {
        ctx.startActivity(Intent(ctx, V33WebActivity::class.java).putExtra("url", url))
    }

    fun external(ctx: Context, url: String) {
        try {
            LockGate.expectExternal()
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Throwable) {
            Watch.caught(e, "v33_Web.kt:external")
        }
    }
}

/**
 * Before a link opens: a sheet with the site, the full address and what the page is (asked from the
 * server). "Open" shows it inside the app; "Browser" hands it to the phone's browser.
 */
class LinkOpenSheet(private val a: BaseActivity, private val url: String) : MgSheet(a) {
    private val box = a.column()
    private val pic = ImageView(a).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        visibility = View.GONE
    }
    private val title = a.text("", Ty.titleMedium, s.onSurface, 2).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
    private val desc = a.text("", Ty.bodyMedium, s.onSurfaceVariant, 3).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG }

    init {
        val host = try { Uri.parse(url).host.orEmpty().removePrefix("www.") } catch (e: Throwable) { "" }
        val col = a.column().apply { setPadding(a.dp(20), 0, a.dp(20), a.dp(20)) }
        col.addView(a.text(Tx6.linkCheckTitle, Ty.titleLarge, s.onSurface, 1), LinearLayout.LayoutParams(MATCH, WRAP))
        val card = a.column().apply {
            background = rounded(s.surfaceContainerHigh, a.dpf(18f))
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        card.addView(pic, LinearLayout.LayoutParams(MATCH, a.dp(150)))
        box.setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
        val siteRow = a.row().apply { gravity = Gravity.CENTER_VERTICAL }
        siteRow.addView(SvgIcon(a, LinkIcons.LINK, s.accent), LinearLayout.LayoutParams(a.dp(16), a.dp(16)))
        siteRow.addView(a.text(host, Ty.labelLarge, s.accent, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = a.dp(6) })
        box.addView(siteRow)
        title.text = Tx6.linkLoading
        box.addView(title, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(6) })
        desc.visibility = View.GONE
        box.addView(desc, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(2) })
        card.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(12) })
        col.addView(a.text(url, Ty.bodySmall, s.onSurfaceVariant, 3).apply {
            textDirection = View.TEXT_DIRECTION_LTR
            setPadding(a.dp(4), 0, a.dp(4), 0)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(10) })
        if (!url.startsWith("https://")) col.addView(a.text(Tx6.linkNotSecure, Ty.labelMedium, s.error, 2), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(6) })
        val btns = a.row().apply { gravity = Gravity.CENTER }
        btns.addView(a.filledButton(Tx6.linkBrowser, s, 48) {
            close()
            Web33.external(a, url)
        }.apply {
            background = rippleRound(s.onSurface, a.dpf(24f), s.surfaceContainerHighest)
            setTextColor(s.onSurface)
        }, LinearLayout.LayoutParams(0, a.dp(48), 1f).apply { marginEnd = a.dp(8) })
        btns.addView(a.filledButton(Tx3.open, s, 48) {
            close()
            if (url.startsWith("https://")) Web33.open(a, url) else Web33.external(a, url)
        }, LinearLayout.LayoutParams(0, a.dp(48), 1f).apply { marginStart = a.dp(8) })
        col.addView(btns, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(16) })
        content.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        load()
    }

    private fun load() {
        if (!Backend.REMOTE || !Session.loggedIn(a)) return noPreview()
        Api.call(a, "POST", "/v1/link/preview", JSONObject().put("url", url)) { r ->
            val d = r.data
            if (a.isFinishing) return@call
            if (!r.ok || d == null || d.optString("title").isBlank()) return@call noPreview()
            title.text = d.optString("title")
            val w = d.optString("desc")
            if (w.isNotBlank()) {
                desc.text = w
                desc.visibility = View.VISIBLE
            }
            val img = d.optString("image")
            if (img.isNotEmpty()) picture(img)
        }
    }

    private fun noPreview() {
        title.text = Tx6.linkNoPreview
        title.setTextColor(s.onSurfaceVariant)
    }

    /** The page's picture, through the server; only a real picture, decoded small. */
    private fun picture(img: String) {
        Api.call(a, "POST", "/v1/link/image", JSONObject().put("url", img)) { r ->
            val d = r.data
            if (a.isFinishing || !r.ok || d == null) return@call
            val bytes = try { android.util.Base64.decode(d.optString("data"), android.util.Base64.DEFAULT) } catch (e: Throwable) { null } ?: return@call
            if (bytes.size > 320 * 1024) return@call
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 8000 || bounds.outHeight > 8000) return@call
            var sample = 1
            while (bounds.outWidth / sample > 1200) sample *= 2
            val bmp: Bitmap = try {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            } catch (e: Throwable) { null } ?: return@call
            pic.setImageBitmap(bmp)
            pic.visibility = View.VISIBLE
        }
    }
}

/**
 * Pages inside the app (https only): no files, no other apps' links, no saved passwords; a bar on
 * top with X, the site, and ⋮ (copy the link, open in the browser).
 */
class V33WebActivity : V3Activity() {
    private lateinit var web: WebView
    private lateinit var site: TextView
    private lateinit var heading: TextView
    private lateinit var bar: ProgressBar

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("url").orEmpty()
        if (!url.startsWith("https://")) {
            finish()
            return
        }
        val root = column().apply { setBackgroundColor(s.surface) }
        val top = topBar(s.surfaceContainer)
        top.addView(iconButton(R.drawable.ic_close, s.onSurface, Txt.close) { finish() })
        val texts = column()
        heading = text("", Ty.titleSmall, s.onSurface, 1)
        site = text(hostOf(url), Ty.labelSmall, s.onSurfaceVariant, 1).apply { textDirection = View.TEXT_DIRECTION_LTR }
        texts.addView(heading)
        texts.addView(site)
        top.addView(texts, lp(0, WRAP, 1f))
        lateinit var more: View
        more = iconButton(R.drawable.ic_more_vert, s.onSurface, Txt.more) {
            MgMenu.show(more, s, listOf(
                SheetAction(Txt.copy, R.drawable.ic_content_copy) { copyNote(web.url ?: url, Tx3.linkCopied) },
                SheetAction(Tx6.linkBrowser, R.drawable.ic_public) { Web33.external(this, web.url ?: url) },
                SheetAction(Tx6.linkReload, R.drawable.ic_refresh) { web.reload() },
            ))
        }
        top.addView(more)
        root.addView(top)
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(s.primary)
        }
        root.addView(bar, lp(MATCH, dp(3)))
        web = WebView(this)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            saveFormData = false
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = true
            if (android.os.Build.VERSION.SDK_INT >= 26) safeBrowsingEnabled = true
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url.toString()
                if (u.startsWith("https://")) return false
                // Other kinds of links (apps, mail, phone) go to the phone, after asking.
                if (u.startsWith("http://") || u.startsWith("intent:") || u.startsWith("file:") || u.startsWith("javascript:")) return true
                MgDialog.show(this@V33WebActivity, s, Tx3.openLinkTitle, u, Tx3.open, Txt.cancel) { Web33.external(this@V33WebActivity, u) }
                return true
            }

            override fun onPageFinished(view: WebView, u: String) {
                site.text = hostOf(u)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) {
                bar.progress = p
                bar.visibility = if (p >= 100) View.INVISIBLE else View.VISIBLE
            }

            override fun onReceivedTitle(view: WebView, t: String?) {
                heading.text = t.orEmpty()
            }
        }
        root.addView(web, lp(MATCH, 0, 1f))
        setScreen(root)
        web.loadUrl(url)
    }

    private fun hostOf(u: String): String = try { Uri.parse(u).host.orEmpty().removePrefix("www.") } catch (e: Throwable) { "" }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::web.isInitialized) {
            (web.parent as? android.view.ViewGroup)?.removeView(web)
            web.destroy()
        }
        super.onDestroy()
    }
}

/** "Verified by Passkal (!)": what the gold badge means, and what it doesn't. */
object VerifyInfo {
    fun line(a: V3Activity, s: Mg, account: Boolean = false): View {
        val row = a.row().apply {
            gravity = Gravity.CENTER
            setPadding(a.dp(12), a.dp(4), a.dp(12), a.dp(4))
            background = rippleRound(s.onSurface, a.dpf(14f))
            isClickable = true
            setOnClickListener { sheet(a, account) }
        }
        row.addView(a.text(Tx6.verifiedBy, Ty.labelLarge, 0xFFF5B301.toInt(), 1))
        row.addView(SvgIcon(a, INFO, s.onSurfaceVariant), LinearLayout.LayoutParams(a.dp(16), a.dp(16)).apply { marginStart = a.dp(6) })
        return row
    }

    const val INFO = "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM13,17h-2v-6h2v6zM13,9h-2V7h2v2z"

    fun sheet(a: V3Activity, account: Boolean = false) {
        val sh = MgSheet(a)
        val s = sh.s
        val col = a.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(a.dp(24), a.dp(4), a.dp(24), a.dp(24))
        }
        val badge = OfficialBadge(a)
        col.addView(badge, LinearLayout.LayoutParams(a.dp(56), a.dp(56)))
        badge.post { badge.play() }
        col.addView(a.text(if (account) Tx6.verifiedUserTitle else Tx6.verifiedTitle, Ty.titleLarge, s.onSurface, 2).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(12) })
        col.addView(a.text(if (account) Tx6.verifiedUserBody else Tx6.verifiedBody, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(8) })
        // v35: "Learn how to get your channel verified" opens the policy right at its verification section.
        val links = a.row().apply { gravity = Gravity.CENTER }
        links.addView(a.textButton(Tx35.verifyTerms, s) { sh.close(); a.openLegal(PrivacyStore.TERMS, "verification") })
        links.addView(a.textButton(Tx35.verifyApply, s) { sh.close(); LinkGuard.open(a, s, PublicLink.WEB.substringBefore("/c/").trimEnd('/') + "/verification") }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = a.dp(8) })
        col.addView(links, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = a.dp(14) })
        // v36: "how to get verified" sits last, as a small dimmed line (Telegram style), not a big button.
        col.addView(a.text(Tx35.verifyHow, Ty.bodySmall, alpha(s.onSurfaceVariant, 0.75f), 2).apply {
            gravity = Gravity.CENTER
            setPadding(a.dp(14), a.dp(8), a.dp(14), a.dp(4))
            isClickable = true
            setOnClickListener { sh.close(); a.openLegal(PrivacyStore.PRIVACY, "verification") }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(6) })
        sh.content.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        sh.show()
    }
}

/** The ads (!) dialog's extra part: "Can I advertise on Passkal?" → the Passkal Ads page. */
object AdsInfo33 {
    fun extra(ctx: Context, s: Mg, onOpen: () -> Unit): View {
        val col = ctx.column().apply {
            setPadding(ctx.dp(14), ctx.dp(12), ctx.dp(14), ctx.dp(12))
            background = rounded(alpha(s.accent, 0.08f), ctx.dpf(16f))
        }
        col.addView(ctx.text(Tx6.adCanI, Ty.titleSmall, s.onSurface, 2).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(ctx.text(Tx6.adCanIYes, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = ctx.dp(4) })
        col.addView(ctx.text(Tx6.adLearnMore, Ty.labelLarge, s.accent, 1).apply {
            gravity = Gravity.CENTER
            setPadding(0, ctx.dp(8), 0, ctx.dp(2))
            background = rippleRound(s.accent, ctx.dpf(12f))
            isClickable = true
            setOnClickListener { onOpen() }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = ctx.dp(6) })
        return col
    }
}

/** The channel's interest: the list (the server has the same keys). */
object Interests {
    val list: List<Triple<String, String, String>> = listOf(
        Triple("tech", "تكنولوجيا", "Technology"), Triple("programming", "برمجة", "Programming"), Triple("security", "الأمن السيبراني", "Cyber security"),
        Triple("design", "تصميم وفوتوشوب", "Design"), Triple("games", "ألعاب", "Games"), Triple("mobile", "هواتف وأجهزة", "Phones & devices"),
        Triple("news", "أخبار", "News"), Triple("politics", "سياسة", "Politics"), Triple("sports", "رياضة", "Sports"),
        Triple("cooking", "طبخ", "Cooking"), Triple("fashion", "أزياء وملابس", "Fashion"), Triple("beauty", "جمال وعناية", "Beauty"),
        Triple("health", "صحة ولياقة", "Health & fitness"), Triple("education", "تعليم (جامعة، كلية، مدرسة، معهد)", "Education"),
        Triple("arts", "فنون جميلة", "Fine arts"), Triple("books", "كتب وثقافة", "Books & culture"), Triple("religion", "ديني", "Religion"),
        Triple("entertainment", "ترفيه", "Entertainment"), Triple("music", "موسيقى", "Music"), Triple("photography", "تصوير", "Photography"),
        Triple("cars", "سيارات", "Cars"), Triple("travel", "سفر وسياحة", "Travel"), Triple("business", "أعمال وتجارة", "Business"),
        Triple("realestate", "عقارات", "Real estate"), Triple("crypto", "عملات رقمية", "Crypto"), Triple("jobs", "وظائف", "Jobs"),
        Triple("kids", "عائلة وأطفال", "Family & kids"), Triple("other", "أخرى", "Other"),
    )

    fun label(ctx: Context, k: String): String = list.firstOrNull { it.first == k }?.let { if (Lang.isArabic(ctx)) it.second else it.third }.orEmpty()

    /** v35: asked once, right after the channel is made (the new channel's id; 0 = nothing to ask). */
    var askFor = 0L

    /** Needed now: your own channel on the server without an interest yet. */
    fun missing(ch: Channel): Boolean = ch.owned && ch.cloud && Backend.REMOTE && !ch.official && ch.removed.isEmpty() && ch.interest.isEmpty()
}

/**
 * "What is your channel about?": one choice, ✓ on top once chosen. When [required] it can't be closed
 * without choosing (a new channel, or one of yours without an interest).
 */
class InterestSheet(private val a: V3Activity, private val ch: Channel, private val required: Boolean, private val done: () -> Unit) : MgSheet(a, 0.9f) {
    private var picked = ch.interest
    private val rows = HashMap<String, Pair<LinearLayout, RadioView>>()
    private lateinit var ok: FilledIconButton
    private var saving = false

    init {
        if (required) {
            dialog.setCancelable(false)
            dialog.setCanceledOnTouchOutside(false)
        }
        val col = a.column()
        val head = a.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(20), 0, a.dp(12), a.dp(4))
        }
        val ht = a.column()
        ht.addView(a.text(Tx6.interestTitle, Ty.titleLarge, s.onSurface, 2))
        ht.addView(a.text(Tx6.interestSub, Ty.bodySmall, s.onSurfaceVariant, 3))
        head.addView(ht, LinearLayout.LayoutParams(0, WRAP, 1f))
        ok = FilledIconButton(a, s, R.drawable.ic_check, Txt.save) { save() }
        head.addView(ok)
        col.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))
        val listBox = a.column().apply { setPadding(a.dp(8), a.dp(4), a.dp(8), a.dp(16)) }
        Interests.list.forEach { (k, ar, en) ->
            val radio = RadioView(a, s)
            val row = a.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
                background = rippleRound(s.onSurface, a.dpf(14f))
                isClickable = true
                setOnClickListener { pick(k) }
            }
            row.addView(a.text(if (Lang.isArabic(a)) ar else en, Ty.bodyLarge, s.onSurface, 2), LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(radio)
            rows[k] = Pair(row, radio)
            listBox.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        val sc = ScrollView(a).apply { isVerticalScrollBarEnabled = false }
        sc.addView(listBox)
        col.addView(sc, LinearLayout.LayoutParams(MATCH, 0, 1f))
        content.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        refresh(false)
    }

    private fun pick(k: String) {
        picked = k
        refresh(true)
    }

    private fun refresh(animate: Boolean) {
        rows.forEach { (k, p) -> p.second.setChecked(k == picked, animate) }
        ok.setActive(picked.isNotEmpty())
    }

    private fun save() {
        if (picked.isEmpty() || saving) return
        if (picked == ch.interest) {
            close()
            return done()
        }
        saving = true
        ok.setActive(false)
        Api.call(a, "POST", "/v1/channels/interest", JSONObject().put("id", ch.id).put("interest", picked)) { r ->
            saving = false
            ok.setActive(true)
            if (a.isFinishing) return@call
            if (!r.ok) {
                // Never stuck: after a failed try it can be closed (it's asked again next time).
                dialog.setCancelable(true)
                dialog.setCanceledOnTouchOutside(true)
                return@call a.errorNote(Cloud.message(r.error ?: "network"))
            }
            ch.interest = picked
            Demo.save(a)
            close()
            a.note(Tx6.interestSaved)
            done()
        }
    }
}
