// Photo picker bottom sheet (Telegram-style): all photos of the phone in a grid, numbered selection
// in the app's blue, caption + send at the bottom, tap a photo to open it (zoom, edit with the crop
// tool, select). Single mode (profile / channel photo): tap a photo → crop editor (circle).
package com.Passkalchannel

import android.animation.ValueAnimator
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.min

/** A picture or (v35) a video of the phone's gallery; videos carry their length. */
class GalleryItem(val id: Long, val uri: Uri, val video: Boolean = false, val durMs: Long = 0L, val date: Long = 0L)

/** Gallery thumbnails, loaded on a few background threads and cached. */
object Thumbs {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 12 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun cached(key: String): Bitmap? = cache.get(key)

    fun load(ctx: Context, key: String, px: Int, decode: () -> Bitmap?, done: (Bitmap?) -> Unit) {
        cache.get(key)?.let {
            done(it)
            return
        }
        pool.execute {
            val b = try {
                decode()
            } catch (e: Throwable) { Watch.caught(e, "v2_PhotoSheet.kt:59");
                null
            }
            if (b != null) cache.put(key, b)
            main.post { done(b) }
        }
    }

    /** System thumbnail of a gallery photo. */
    fun gallery(ctx: Context, item: GalleryItem, px: Int): Bitmap? =
        if (Build.VERSION.SDK_INT >= 29) {
            ctx.contentResolver.loadThumbnail(item.uri, Size(px, px), null)
        } else {
            @Suppress("DEPRECATION")
            if (item.video) MediaStore.Video.Thumbnails.getThumbnail(ctx.contentResolver, item.id, MediaStore.Video.Thumbnails.MINI_KIND, null)
            else MediaStore.Images.Thumbnails.getThumbnail(ctx.contentResolver, item.id, MediaStore.Images.Thumbnails.MINI_KIND, null)
        }
}

/** Round selection mark: white ring when free, filled with the primary colour and the order number when picked. */
class SelectBadge(ctx: Context, private val s: Mg) : View(ctx) {
    private var number = 0
    private var progress = 0f
    private var anim: ValueAnimator? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Ty.face(600)
        color = s.onPrimary
    }

    fun set(n: Int, animate: Boolean) {
        val was = number > 0
        number = n
        val target = if (n > 0) 1f else 0f
        if (!animate || (was && n > 0)) {
            anim?.cancel()
            progress = target
            invalidate()
            return
        }
        anim?.cancel()
        anim = ValueAnimator.ofFloat(progress, target).apply {
            duration = if (n > 0) 260 else 160
            interpolator = if (n > 0) OvershootInterpolator(2.2f) else LinearInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - context.dpf(1f)
        p.style = Paint.Style.FILL
        p.color = 0x33000000
        canvas.drawCircle(cx, cy, r, p)
        if (progress > 0f) {
            p.color = s.primary
            canvas.drawCircle(cx, cy, r * min(progress, 1.12f), p)
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = context.dpf(2f)
        p.color = Color.WHITE
        canvas.drawCircle(cx, cy, r - context.dpf(1f), p)
        if (progress > 0f && number > 0) {
            tp.textSize = r * 1.05f
            tp.alpha = (255 * progress.coerceIn(0f, 1f)).toInt()
            canvas.drawText(number.toString(), cx, cy - (tp.descent() + tp.ascent()) / 2f, tp)
        }
    }
}

/** Square grid cell: rounded picture, selection badge in the top corner, blue frame when picked. */
class PhotoCell(ctx: Context, private val s: Mg, single: Boolean) : FrameLayout(ctx) {
    val image = RoundedImageView(ctx)
    val badge = SelectBadge(ctx, s)
    val badgeTouch = FrameLayout(ctx)
    private val frame = View(ctx)
    private var picked = false
    private var videoTag: TextView? = null
    private var lockVeil: View? = null

    init {
        val r = ctx.dpf(12f)
        background = rounded(s.surfaceContainerHigh, r)
        frame.background = rounded(alpha(s.primary, 0.22f), r)
        frame.alpha = 0f
        addView(frame, flp(MATCH, MATCH))
        image.setCorners(r, r, r, r)
        addView(image, flp(MATCH, MATCH))
        badgeTouch.addView(badge, flp(ctx.dp(24), ctx.dp(24), Gravity.CENTER))
        addView(badgeTouch, flp(ctx.dp(44), ctx.dp(44), Gravity.TOP or Gravity.END))
        if (single) badgeTouch.visibility = View.GONE
        foreground = rippleRound(Color.WHITE, r)
        isClickable = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
    }

    fun setBitmap(b: Bitmap?, fade: Boolean) {
        image.setBitmap(b)
        if (fade && b != null) {
            image.alpha = 0f
            image.animate().alpha(1f).setDuration(150).start()
        } else {
            image.alpha = 1f
        }
    }

    /** v35: a video shows its length (▶ 0:42) at the bottom. */
    fun setVideo(durMs: Long) {
        val t = videoTag ?: TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textDirection = View.TEXT_DIRECTION_LTR
            background = rounded(0x8C000000.toInt(), context.dpf(9f))
            setPadding(context.dp(6), context.dp(1), context.dp(7), context.dp(1))
            this@PhotoCell.addView(this, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(context.dp(6), 0, context.dp(6), context.dp(6)) })
            videoTag = this
        }
        if (durMs < 0) {
            t.visibility = View.GONE
            return
        }
        val sec = (durMs / 1000L).toInt()
        t.text = "\u25B6 " + String.format(java.util.Locale.US, "%d:%02d", sec / 60, sec % 60)
        t.visibility = View.VISIBLE
    }

    /** v35: the album is full for this kind: the cell is dimmed and can't be picked or opened. */
    fun setLocked(on: Boolean) {
        val v = lockVeil ?: View(context).apply {
            background = rounded(0x99000000.toInt(), context.dpf(12f))
            visibility = View.GONE
            this@PhotoCell.addView(this, flp(MATCH, MATCH))
            lockVeil = this
        }
        v.visibility = if (on) View.VISIBLE else View.GONE
        badgeTouch.alpha = if (on) 0.4f else 1f
    }

    fun mark(number: Int, animate: Boolean) {
        badge.set(number, animate)
        val on = number > 0
        if (on == picked && animate) return
        picked = on
        val sc = if (on) 0.84f else 1f
        val r = context.dpf(if (on) 10f else 12f)
        image.setCorners(r, r, r, r)
        if (animate) {
            image.animate().scaleX(sc).scaleY(sc).setDuration(220).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            frame.animate().alpha(if (on) 1f else 0f).setDuration(180).start()
        } else {
            image.scaleX = sc
            image.scaleY = sc
            frame.alpha = if (on) 1f else 0f
        }
    }
}

class PhotoSheet(
    act: BaseActivity,
    private val single: Boolean,
    private val circle: Boolean = single,
    private val onPicked: ((String) -> Unit)? = null,
    private val onSend: ((List<Uri>, String) -> Unit)? = null,
) : MgSheet(act, 0.72f) {
    private val items = ArrayList<GalleryItem>()
    private val selected = ArrayList<GalleryItem>()
    private val edited = HashMap<Long, String>()
    private val grid = GridView(act)
    private val title = act.text(Txt.photos, Ty.titleLarge, s.onSurface, 1)
    private val body = FrameLayout(act)
    private val placeholder = act.column()
    private val sendBar = act.row()
    private val caption = EditText(act)
    private val countBadge = act.text("", Ty.labelSmall, s.onPrimary, 1)
    private var sendShown = false
    private val maxPick = 10
    private var preview: PickPreview? = null

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = items[position].id

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val cell = (convertView as? PhotoCell) ?: PhotoCell(act, s, single)
            val item = items[position]
            bind(cell, item)
            return cell
        }
    }

    init {
        val col = act.column()
        val header = act.row().apply { setPadding(act.dp(24), 0, act.dp(12), act.dp(12)) }
        header.addView(title, lp(0, WRAP, 1f))
        header.addView(act.tonalButton(Txt.gallery, R.drawable.ic_photo_library, s, 36) { openSystemPicker() })
        col.addView(header, lp(MATCH, WRAP))

        val px = act.dp(8)
        grid.numColumns = 3
        grid.horizontalSpacing = act.dp(4)
        grid.verticalSpacing = act.dp(4)
        grid.stretchMode = GridView.STRETCH_COLUMN_WIDTH
        grid.setPadding(px, 0, px, act.dp(96))
        grid.clipToPadding = false
        grid.selector = ColorDrawable(Color.TRANSPARENT)
        grid.isVerticalScrollBarEnabled = false
        grid.adapter = adapter
        grid.visibility = View.INVISIBLE
        body.addView(grid, flp(MATCH, MATCH))
        placeholder.gravity = Gravity.CENTER_HORIZONTAL
        placeholder.setPadding(act.dp(32), act.dp(40), act.dp(32), act.dp(24))
        placeholder.visibility = View.GONE
        body.addView(placeholder, flp(MATCH, WRAP, Gravity.CENTER))
        val loader = LoadingIndicator(act, s.primary)
        loader.tag = "loader"
        body.addView(loader, flp(act.dp(40), act.dp(40), Gravity.CENTER))

        if (!single) buildSendBar()
        col.addView(body, lp(MATCH, 0, 1f))
        content.addView(col, flp(MATCH, MATCH))
        if (!single) content.addView(sendBar, flp(MATCH, WRAP, Gravity.BOTTOM))

        if (act.hasPhotoPermission()) loadPhotos() else showAsk()
    }

    private fun buildSendBar() {
        sendBar.setPadding(act.dp(12), act.dp(10), act.dp(12), act.dp(12))
        sendBar.background = rounded(s.surfaceContainerLow, 0f)
        sendBar.elevation = act.dpf(3f)
        caption.hint = Txt.addCaption
        caption.style(Ty.bodyLarge, s.onSurface)
        caption.setHintTextColor(s.onSurfaceVariant)
        caption.background = rounded(s.surfaceContainerHigh, act.dpf(24f))
        caption.setPadding(act.dp(20), act.dp(12), act.dp(20), act.dp(12))
        caption.minHeight = act.dp(48)
        caption.maxLines = 4
        caption.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        caption.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        caption.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        sendBar.addView(caption, lp(0, WRAP, 1f))
        val fab = FrameLayout(act)
        val circleBtn = FrameLayout(act).apply {
            background = rippleRound(s.onPrimary, act.dpf(28f), s.primary)
            isClickable = true
            contentDescription = Txt.send
            setOnClickListener { send() }
            addView(act.icon(R.drawable.ic_send, s.onPrimary, 24), flp(act.dp(24), act.dp(24), Gravity.CENTER))
        }
        fab.addView(circleBtn, flp(act.dp(56), act.dp(56), Gravity.CENTER))
        countBadge.gravity = Gravity.CENTER
        countBadge.minWidth = act.dp(22)
        countBadge.setPadding(act.dp(6), 0, act.dp(6), 0)
        countBadge.background = stroke(act.dpf(11f), act.dp(2), s.surfaceContainerLow, s.primary)
        fab.addView(countBadge, flp(WRAP, act.dp(22), Gravity.TOP or Gravity.END))
        sendBar.addView(fab, lp(act.dp(62), act.dp(62)).apply { marginStart = act.dp(8) })
        sendBar.visibility = View.INVISIBLE
    }

    override fun show() {
        super.show()
        if (!single) sendBar.post { sendBar.translationY = sendBar.height.toFloat() + act.dp(16) }
    }

    /* ---------- data ---------- */

    private fun loadPhotos() {
        placeholder.visibility = View.GONE
        body.findViewWithTag<View>("loader")?.visibility = View.VISIBLE
        Thread {
            val list = ArrayList<GalleryItem>()
            try {
                val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                act.contentResolver.query(
                    base, arrayOf(MediaStore.Images.Media._ID), null, null,
                    MediaStore.Images.Media.DATE_ADDED + " DESC",
                )?.use { c ->
                    val idx = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    while (c.moveToNext() && list.size < 1000) {
                        val id = c.getLong(idx)
                        list.add(GalleryItem(id, ContentUris.withAppendedId(base, id)))
                    }
                }
            } catch (e: Throwable) { Watch.caught(e, "v2_PhotoSheet.kt:316");
            }
            act.runOnUiThread {
                body.findViewWithTag<View>("loader")?.visibility = View.GONE
                items.clear()
                items.addAll(list)
                adapter.notifyDataSetChanged()
                if (items.isEmpty()) {
                    showEmpty()
                } else {
                    grid.visibility = View.VISIBLE
                    grid.alpha = 0f
                    grid.translationY = act.dpf(16f)
                    grid.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
                }
            }
        }.start()
    }

    private fun placeholderBase(iconRes: Int, titleText: String, bodyText: String?) {
        body.findViewWithTag<View>("loader")?.visibility = View.GONE
        placeholder.removeAllViews()
        val badge = FrameLayout(act).apply { background = oval(s.secondaryContainer) }
        badge.addView(act.icon(iconRes, s.onSecondaryContainer, 32), flp(act.dp(32), act.dp(32), Gravity.CENTER))
        placeholder.addView(badge, lp(act.dp(72), act.dp(72)))
        placeholder.addView(act.text(titleText, Ty.titleMedium, s.onSurface).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply {
            topMargin = act.dp(16)
        })
        if (bodyText != null) {
            placeholder.addView(act.text(bodyText, Ty.bodyMedium, s.onSurfaceVariant).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply {
                topMargin = act.dp(8)
            })
        }
        placeholder.visibility = View.VISIBLE
        placeholder.alpha = 0f
        placeholder.animate().alpha(1f).setDuration(200).start()
    }

    private fun showAsk() {
        placeholderBase(R.drawable.ic_photo_library, Txt.allowPhotos, Txt.allowPhotosBody)
        placeholder.addView(act.filledButton(Txt.allow, s, 40) {
            act.withPhotoPermission { ok -> if (ok) loadPhotos() else showAskDenied() }
        }, lp(WRAP, WRAP).apply { topMargin = act.dp(24) })
        placeholder.addView(act.textButton(Txt.openGallery, s) { openSystemPicker() }, lp(WRAP, WRAP).apply {
            topMargin = act.dp(8)
        })
    }

    private fun showAskDenied() {
        placeholderBase(R.drawable.ic_photo_library, Txt.allowPhotos, Txt.allowPhotosBody)
        placeholder.addView(act.filledButton(Txt.openGallery, s, 40) { openSystemPicker() }, lp(WRAP, WRAP).apply {
            topMargin = act.dp(24)
        })
    }

    private fun showEmpty() {
        placeholderBase(R.drawable.ic_image, Txt.noPhotos, null)
        placeholder.addView(act.tonalButton(Txt.openGallery, R.drawable.ic_photo_library, s, 40) { openSystemPicker() }, lp(WRAP, WRAP).apply {
            topMargin = act.dp(24)
        })
    }

    /* ---------- cells ---------- */

    private fun thumbKey(item: GalleryItem): String = edited[item.id]?.let { "e:$it" } ?: "g:${item.id}"

    private fun bind(cell: PhotoCell, item: GalleryItem) {
        val key = thumbKey(item)
        cell.tag = key
        val px = act.dp(140)
        val cached = Thumbs.cached(key)
        if (cached != null) {
            cell.setBitmap(cached, false)
        } else {
            cell.setBitmap(null, false)
            val path = edited[item.id]
            Thumbs.load(act, key, px, {
                if (path != null) Images.load(path, px) else Thumbs.gallery(act, item, px)
            }) { b -> if (cell.tag == key) cell.setBitmap(b, true) }
        }
        cell.mark(selected.indexOf(item) + 1, false)
        cell.setOnClickListener {
            if (single) {
                pickSingle(item.uri)
            } else {
                openPreview(item, cell)
            }
        }
        cell.badgeTouch.setOnClickListener { toggle(item) }
    }

    private fun refreshCells() {
        for (i in 0 until grid.childCount) {
            val cell = grid.getChildAt(i) as? PhotoCell ?: continue
            val pos = grid.firstVisiblePosition + i
            if (pos < 0 || pos >= items.size) continue
            cell.mark(selected.indexOf(items[pos]) + 1, true)
        }
    }

    private fun toggle(item: GalleryItem) {
        if (selected.contains(item)) {
            selected.remove(item)
        } else {
            if (selected.size >= maxPick) return
            selected.add(item)
        }
        refreshCells()
        refreshHeader()
        preview?.refreshBadge()
    }

    private fun refreshHeader() {
        val n = selected.size
        val t = if (n == 0) Txt.photos else String.format(Locale.US, Txt.selectedPhotos, n)
        if (title.text.toString() != t) {
            title.animate().alpha(0f).setDuration(90).withEndAction {
                title.text = t
                title.animate().alpha(1f).setDuration(140).start()
            }.start()
        }
        countBadge.text = n.toString()
        setSendShown(n > 0)
    }

    private fun setSendShown(on: Boolean) {
        if (single || on == sendShown) return
        sendShown = on
        sendBar.visibility = View.VISIBLE
        val hidden = sendBar.height.toFloat() + act.dp(16)
        sendBar.animate().translationY(if (on) 0f else hidden).setDuration(if (on) 280 else 200)
            .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        if (!on) act.hideKeyboard()
    }

    /* ---------- actions ---------- */

    private fun uriOf(item: GalleryItem): Uri = edited[item.id]?.let { Uri.fromFile(File(it)) } ?: item.uri

    private fun send(extra: GalleryItem? = null) {
        if (extra != null && !selected.contains(extra)) selected.add(extra)
        if (selected.isEmpty()) return
        val uris = selected.map { uriOf(it) }
        val text = caption.text.toString().trim()
        preview?.close()
        close()
        onSend?.invoke(uris, text)
    }

    private fun pickSingle(uri: Uri) {
        close()
        act.launch(PhotoEditor.intent(act, uri, circle)) { code, data ->
            PhotoEditor.result(code, data)?.let { onPicked?.invoke(it) }
        }
        @Suppress("DEPRECATION")
        act.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    private fun openPreview(item: GalleryItem, cell: PhotoCell) {
        val src = edited[item.id]?.let { PhotoSource.file(it) } ?: PhotoSource.uri(item.uri)
        val p = PickPreview(this, item, src, cell.image)
        preview = p
        p.onClosed = { if (preview === p) preview = null }
        p.show()
    }

    fun number(item: GalleryItem): Int = selected.indexOf(item) + 1
    fun toggleFromPreview(item: GalleryItem) = toggle(item)
    fun sendFromPreview(item: GalleryItem) = send(item)

    fun editFromPreview(item: GalleryItem, p: PickPreview) {
        val uri = uriOf(item)
        act.launch(PhotoEditor.intent(act, uri, false)) { code, data ->
            val path = PhotoEditor.result(code, data) ?: return@launch
            edited[item.id]?.let { Images.delete(it) }
            edited[item.id] = path
            if (!selected.contains(item)) selected.add(item)
            p.reload(PhotoSource.file(path))
            p.refreshBadge()
            adapter.notifyDataSetChanged()
            refreshHeader()
        }
        @Suppress("DEPRECATION")
        act.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    /** System photo picker (also used when access to the gallery is not allowed). */
    private fun openSystemPicker() {
        val i = if (Build.VERSION.SDK_INT >= 33) {
            Intent("android.provider.action.PICK_IMAGES").apply {
                if (!single) putExtra("android.provider.extra.PICK_IMAGES_MAX", maxPick)
            }
        } else {
            Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                if (!single) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
        }
        val text = caption.text.toString().trim()
        act.launch(i) { code, data ->
            if (code != Activity.RESULT_OK || data == null) return@launch
            val uris = ArrayList<Uri>()
            data.clipData?.let { clip -> for (k in 0 until clip.itemCount) clip.getItemAt(k).uri?.let { uris.add(it) } }
            if (uris.isEmpty()) data.data?.let { uris.add(it) }
            if (uris.isEmpty()) return@launch
            if (single) {
                act.launch(PhotoEditor.intent(act, uris[0], circle)) { c2, d2 ->
                    PhotoEditor.result(c2, d2)?.let { onPicked?.invoke(it) }
                }
            } else {
                onSend?.invoke(uris.take(maxPick), text)
            }
        }
        close()
    }
}

/** Opening a photo from the sheet: zoom it, select it (numbered badge), edit it or send it. */
class PickPreview(private val sheet: PhotoSheet, private val item: GalleryItem, src: PhotoSource, from: View) :
    PhotoViewer(sheet.act, src, from) {
    private val badge = SelectBadge(act, s)

    init {
        top.addView(View(act), lp(0, 1, 1f))
        val box = FrameLayout(act).apply {
            isClickable = true
            background = ripple(Color.WHITE, null, oval(Color.WHITE))
            setOnClickListener { sheet.toggleFromPreview(item) }
        }
        box.addView(badge, flp(act.dp(28), act.dp(28), Gravity.CENTER))
        top.addView(box, lp(act.dp(48), act.dp(48)).apply { marginEnd = act.dp(4) })
        val bar = act.row().apply { setPadding(act.dp(8), 0, act.dp(16), act.dp(8)) }
        bar.addView(act.iconButton(R.drawable.ic_crop, Color.WHITE, Txt.crop) { sheet.editFromPreview(item, this) })
        bar.addView(act.iconButton(R.drawable.ic_tune, Color.WHITE, Txt.adjust) { sheet.editFromPreview(item, this) })
        bar.addView(View(act), lp(0, 1, 1f))
        val send = FrameLayout(act).apply {
            background = rippleRound(s.onPrimary, act.dpf(28f), s.primary)
            isClickable = true
            contentDescription = Txt.send
            setOnClickListener { sheet.sendFromPreview(item) }
            addView(act.icon(R.drawable.ic_send, s.onPrimary, 24), flp(act.dp(24), act.dp(24), Gravity.CENTER))
        }
        bar.addView(send, lp(act.dp(56), act.dp(56)))
        bottom.addView(bar, lp(MATCH, WRAP))
        refreshBadge(false)
    }

    fun refreshBadge(animate: Boolean = true) {
        badge.set(sheet.number(item), animate)
    }
}
