// Photo sheet v3: same gallery grid, blue numbered selection, caption + send and photo preview,
// but editing opens the new in-place editor (PhotoEditor3), so crop and colours always work.
package com.Passkalchannel

import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import java.io.File
import java.util.Locale

class PhotoSheet3(
    act: BaseActivity,
    private val single: Boolean,
    private val circle: Boolean = single,
    private val onPicked: ((String) -> Unit)? = null,
    private val onSend: ((List<Uri>, String) -> Unit)? = null,
    private val onVideo: (() -> Unit)? = null,
    private val onCamera: (() -> Unit)? = null,
    private val onFile: (() -> Unit)? = null,
    /** v35: "Story" beside Gallery | File (the channel's staff). */
    private val onStory: (() -> Unit)? = null,
    /** v35: videos sit with the photos. One video alone → its editor; picked with others → one album. */
    private val onVideoPick: ((Uri) -> Unit)? = null,
    private val onMixed: ((List<Uri>, List<Uri>, String) -> Unit)? = null,
    /** v35: one photo or video straight to its editor (a story): no ticks, no caption here, camera first. */
    private val pickOne: ((Uri, Boolean) -> Unit)? = null,
    private val heading: String? = null,
    /** v48: a long press on Send: the pictures go out later (day / time wheels). */
    private val onSchedule: ((List<Uri>, String, Long) -> Unit)? = null,
) : MgSheet(act, 0.72f) {
    // v34: the live camera as the first square (Telegram-like), and Gallery | File at the bottom.
    private val off = if (!single && onCamera != null) 1 else 0
    private val camTile: CameraTile? = if (off == 1) CameraTile(act).apply {
        isClickable = true
        setOnClickListener {
            stop()
            close()
            onCamera?.invoke()
        }
    } else null
    private val attachBar = act.row()
    private val items = ArrayList<GalleryItem>()
    private val selected = ArrayList<GalleryItem>()
    private val edited = HashMap<Long, String>()
    private val grid = GridView(act)
    private val title = act.text(heading ?: Txt.photos, Ty.titleLarge, s.onSurface, 1)
    private val body = FrameLayout(act)
    private val placeholder = act.column()
    private val sendBar = act.column()
    private val sendRow = act.row()
    private val caption = EditText(act)
    private var kit: CaptionKit? = null
    private val countBadge = act.text("", Ty.labelSmall, s.onPrimary, 1)
    private var sendShown = false
    private val maxPick = 8
    private val maxVideos = 2
    private val withVideos = !single && (onVideoPick != null || pickOne != null)
    private var askedVideos = false
    private var preview: PickPreview3? = null

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = items.size + off
        override fun getItem(position: Int): Any = if (position < off) "camera" else items[position - off]
        override fun getItemId(position: Int): Long = if (position < off) -1L else items[position - off].id
        override fun getViewTypeCount(): Int = 2
        override fun getItemViewType(position: Int): Int = if (position < off) 1 else 0

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            if (position < off) return camTile!!.also { it.start() }
            val cell = (convertView as? PhotoCell) ?: PhotoCell(act, s, single)
            val item = items[position - off]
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

        if (!single && pickOne == null) buildSendBar()
        col.addView(body, lp(MATCH, 0, 1f))
        content.addView(col, flp(MATCH, MATCH))
        if (!single && (onFile != null || onStory != null)) {
            buildAttachBar()
            content.addView(attachBar, flp(MATCH, WRAP, Gravity.BOTTOM))
        }
        if (!single) content.addView(sendBar, flp(MATCH, WRAP, Gravity.BOTTOM))

        if (act.hasPhotoPermission()) loadPhotos() else showAsk()
    }

    /** Gallery (here) | File (opens the file sheet): drawn icons, the chosen one in the accent colour. */
    private fun buildAttachBar() {
        attachBar.gravity = Gravity.CENTER
        attachBar.setPadding(act.dp(12), act.dp(6), act.dp(12), act.dp(10))
        attachBar.background = rounded(s.surfaceContainerLow, 0f)
        attachBar.elevation = act.dpf(2f)
        fun tab(d: String, label: String, on: Boolean, click: () -> Unit) {
            val t = act.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(act.dp(18), act.dp(4), act.dp(18), act.dp(4))
                background = rippleRound(s.onSurface, act.dpf(16f))
                isClickable = true
                contentDescription = label
                setOnClickListener { click() }
            }
            val circleBg = FrameLayout(act).apply { background = rounded(if (on) s.primary else s.surfaceContainerHighest, act.dpf(22f)) }
            circleBg.addView(SvgIcon(act, d, if (on) s.onPrimary else s.onSurfaceVariant), flp(act.dp(22), act.dp(22), Gravity.CENTER))
            t.addView(circleBg, lp(act.dp(44), act.dp(44)))
            t.addView(act.text(label, Ty.labelMedium, if (on) s.primary else s.onSurfaceVariant, 1), lp(WRAP, WRAP).apply { topMargin = act.dp(4) })
            attachBar.addView(t, lp(WRAP, WRAP).apply { marginStart = act.dp(10); marginEnd = act.dp(10) })
        }
        tab(Icons34.GALLERY, Tx6.attachGallery, true) {}
        if (onFile != null) tab(Icons34.FILE, Tx6.attachFile, false) {
            camTile?.stop()
            close()
            onFile.invoke()
        }
        if (onStory != null) tab(Icons35.STORY, Tx35.storyTab, false) {
            camTile?.stop()
            close()
            onStory.invoke()
        }
    }

    private fun buildSendBar() {
        sendRow.gravity = Gravity.BOTTOM
        sendRow.setPadding(act.dp(12), act.dp(10), act.dp(12), act.dp(12))
        sendBar.background = rounded(s.surfaceContainerLow, 0f)
        sendBar.elevation = act.dpf(3f)
        // v35: one box with our emoji and formatting (bold, quote, code…) for the whole album.
        val field = act.row().apply {
            gravity = Gravity.BOTTOM
            background = rounded(s.surfaceContainerHigh, act.dpf(24f))
            minimumHeight = act.dp(48)
        }
        caption.hint = Txt.addCaption
        caption.style(Ty.bodyLarge, s.onSurface)
        caption.setHintTextColor(s.onSurfaceVariant)
        caption.background = null
        caption.setPadding(act.dp(20), act.dp(12), act.dp(4), act.dp(12))
        caption.minHeight = act.dp(48)
        caption.maxLines = 4
        caption.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        caption.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        caption.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        caption.filters = Limits.captionFilters()
        field.addView(caption, lp(0, WRAP, 1f))
        (act as? V3Activity)?.let { v3 ->
            val k = CaptionKit(v3, s, caption, sendBar, Limits.MEDIA_CAPTION, s.onSurfaceVariant)
            kit = k
            field.addView(k.button, lp(act.dp(44), act.dp(48)))
        }
        sendRow.addView(field, lp(0, WRAP, 1f))
        val fab = FrameLayout(act)
        val circleBtn = FrameLayout(act).apply {
            background = rippleRound(s.onPrimary, act.dpf(28f), s.primary)
            isClickable = true
            contentDescription = Txt.send
            setOnClickListener { send() }
            if (onSchedule != null) setOnLongClickListener {
                val v3 = act as? V3Activity
                if (v3 != null && selected.isNotEmpty() && selected.none { it.video }) {
                    Sched.pickTime(v3, s) { at ->
                        val text = RichCap.of(caption)
                        val list = selected.map { uriOf(it) }
                        preview?.close()
                        close()
                        onSchedule.invoke(list, text, at)
                    }
                }
                true
            }
            addView(act.icon(R.drawable.ic_send, s.onPrimary, 24), flp(act.dp(24), act.dp(24), Gravity.CENTER))
        }
        fab.addView(circleBtn, flp(act.dp(56), act.dp(56), Gravity.CENTER))
        countBadge.gravity = Gravity.CENTER
        countBadge.minWidth = act.dp(22)
        countBadge.setPadding(act.dp(6), 0, act.dp(6), 0)
        countBadge.background = stroke(act.dpf(11f), act.dp(2), s.surfaceContainerLow, s.primary)
        fab.addView(countBadge, flp(WRAP, act.dp(22), Gravity.TOP or Gravity.END))
        sendRow.addView(fab, lp(act.dp(62), act.dp(62)).apply { marginStart = act.dp(8) })
        sendBar.addView(sendRow, lp(MATCH, WRAP))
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
        // v35: Android 13+ asks for videos on their own; asked once, then the grid fills again.
        if (withVideos && Build.VERSION.SDK_INT >= 33 && !askedVideos &&
            act.checkSelfPermission("android.permission.READ_MEDIA_VIDEO") != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            act.checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED") != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            askedVideos = true
            act.withPermission("android.permission.READ_MEDIA_VIDEO") { if (it) loadPhotos() }
        }
        val videos = withVideos
        Thread {
            // Everything on the phone (not only the latest): pictures and videos, newest first.
            val pics = query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false)
            val vids = if (videos) query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true) else emptyList()
            val list = ArrayList<GalleryItem>(pics.size + vids.size)
            var i = 0
            var k = 0
            while (i < pics.size || k < vids.size) {
                if (k >= vids.size || (i < pics.size && pics[i].date >= vids[k].date)) list.add(pics[i++]) else list.add(vids[k++])
            }
            act.runOnUiThread {
                body.findViewWithTag<View>("loader")?.visibility = View.GONE
                items.clear()
                items.addAll(list)
                // Filled again (e.g. videos allowed now): the choices stay chosen.
                if (selected.isNotEmpty()) {
                    val byId = list.associateBy { it.id }
                    val again = selected.mapNotNull { byId[it.id] }
                    selected.clear()
                    selected.addAll(again)
                    refreshHeader()
                }
                adapter.notifyDataSetChanged()
                if (items.isEmpty()) {
                    showEmpty()
                } else if (grid.visibility != View.VISIBLE) {
                    grid.visibility = View.VISIBLE
                    grid.alpha = 0f
                    grid.translationY = act.dpf(16f)
                    grid.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
                }
            }
        }.start()
    }

    private fun query(base: Uri, video: Boolean): List<GalleryItem> {
        val out = ArrayList<GalleryItem>()
        try {
            val cols = if (video) arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.DURATION)
            else arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED)
            act.contentResolver.query(base, cols, null, null, MediaStore.MediaColumns.DATE_ADDED + " DESC")?.use { c ->
                val idx = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val di = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val du = if (video) c.getColumnIndex(MediaStore.Video.Media.DURATION) else -1
                while (c.moveToNext()) {
                    val id = c.getLong(idx)
                    out.add(GalleryItem(id, ContentUris.withAppendedId(base, id), video, if (du >= 0) c.getLong(du) else 0L, c.getLong(di)))
                }
            }
        } catch (e: Throwable) {
            Watch.caught(e, "v3_PhotoSheet.kt:query")
        }
        return out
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
        cell.setVideo(if (item.video) item.durMs else -1L)
        cell.setLocked(locked(item))
        cell.badgeTouch.visibility = if (pickOne != null) View.GONE else View.VISIBLE
        cell.setOnClickListener {
            when {
                single -> pickSingle(item.uri)
                pickOne != null -> {
                    camTile?.stop()
                    close()
                    pickOne.invoke(item.uri, item.video)
                }
                // The album is full for this kind: it can't be picked, edited or opened.
                locked(item) -> fullNote(item)
                item.video && selected.isEmpty() -> {
                    camTile?.stop()
                    close()
                    onVideoPick?.invoke(item.uri)
                }
                // v35: in an album a video opens its editor too (trim, crop…); ✓ keeps it picked with its edits.
                item.video -> editVideo(item)
                else -> openPreview(item, cell)
            }
        }
        cell.badgeTouch.setOnClickListener { toggle(item) }
    }

    private fun editVideo(item: GalleryItem) {
        val v3 = act as? V3Activity ?: return toggle(item)
        if (!Once.ok("album_video_" + item.id, 900)) return
        v3.note(Tx6.videoOpening)
        val app = act.applicationContext
        Thread {
            val path = VideoPick.copy(app, item.uri)
            val info = path?.let { VideoInfo.read(it) }
            act.runOnUiThread {
                if (act.isFinishing) return@runOnUiThread
                if (path == null || info == null) return@runOnUiThread v3.errorNote(Tx6.videoBad)
                MediaEditor.video(v3, path, info, album = true) { edits, _ ->
                    AlbumVideoEdits.put(item.uri, Triple(path, info, edits))
                    if (!selected.contains(item)) toggle(item)
                }
            }
        }.start()
    }

    private fun photosPicked() = selected.count { !it.video }

    private fun videosPicked() = selected.count { it.video }

    /** Up to 8 photos and 2 videos in one album; the rest of a full kind is shown but closed. */
    private fun locked(item: GalleryItem): Boolean =
        !single && pickOne == null && !selected.contains(item) && (if (item.video) videosPicked() >= maxVideos else photosPicked() >= maxPick)

    private fun fullNote(item: GalleryItem) {
        act.snack(if (item.video) Tx35.albumVideosFull else Tx35.albumPhotosFull)
    }

    fun selectedCount(): Int = selected.size

    private fun refreshCells() {
        for (i in 0 until grid.childCount) {
            val cell = grid.getChildAt(i) as? PhotoCell ?: continue
            val pos = grid.firstVisiblePosition + i - off
            if (pos < 0 || pos >= items.size) continue
            cell.mark(selected.indexOf(items[pos]) + 1, true)
            cell.setLocked(locked(items[pos]))
        }
    }

    private fun toggle(item: GalleryItem) {
        if (selected.contains(item)) {
            selected.remove(item)
        } else {
            if (locked(item)) return fullNote(item)
            selected.add(item)
        }
        refreshCells()
        refreshHeader()
        preview?.refreshBadge()
    }

    private fun refreshHeader() {
        val n = selected.size
        val t = if (n == 0) (heading ?: Txt.photos) else String.format(Locale.US, Txt.selectedPhotos, n)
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
        attachBar.animate().alpha(if (on) 0f else 1f).setDuration(160).start()
        val hidden = sendBar.height.toFloat() + act.dp(16)
        sendBar.animate().translationY(if (on) 0f else hidden).setDuration(if (on) 280 else 200)
            .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        if (!on) {
            kit?.hidePanel()
            act.hideKeyboard()
        }
    }

    /* ---------- actions ---------- */

    private fun uriOf(item: GalleryItem): Uri = edited[item.id]?.let { Uri.fromFile(File(it)) } ?: item.uri

    private fun send(extra: GalleryItem? = null) {
        if (extra != null && !selected.contains(extra) && !locked(extra)) selected.add(extra)
        if (selected.isEmpty()) return
        val text = RichCap.of(caption)
        preview?.close()
        close()
        val vids = selected.filter { it.video }
        if (vids.isNotEmpty() && onMixed != null) {
            onMixed.invoke(selected.filter { !it.video }.map { uriOf(it) }, vids.map { it.uri }, text)
        } else {
            onSend?.invoke(selected.filter { !it.video }.map { uriOf(it) }, text)
        }
    }

    /** Single mode: the sheet slides away and the editor opens with the circle frame. */
    private fun pickSingle(uri: Uri) {
        close()
        PhotoEditor3.open(act, uri, circle) { onPicked?.invoke(it) }
    }

    private fun openPreview(item: GalleryItem, cell: PhotoCell) {
        val src = edited[item.id]?.let { PhotoSource.file(it) } ?: PhotoSource.uri(item.uri)
        val p = PickPreview3(this, item, src, cell.image)
        preview = p
        p.onClosed = { if (preview === p) preview = null }
        p.show()
    }

    fun number(item: GalleryItem): Int = selected.indexOf(item) + 1
    fun toggleFromPreview(item: GalleryItem) = toggle(item)
    fun sendFromPreview(item: GalleryItem) = send(item)

    /** The caption is shared with the photo preview (what you type there shows here too). */
    var captionText: String
        get() = caption.text.toString()
        set(value) {
            if (caption.text.toString() != value) caption.setText(value)
        }

    /** v35: the preview's caption goes back to the sheet with its formatting. */
    fun captionFrom(box: EditText) {
        RichCap.into(s, caption, RichCap.of(box))
    }

    fun captionInto(box: EditText) {
        RichCap.into(s, box, RichCap.of(caption))
    }

    fun editFromPreview(item: GalleryItem, p: PickPreview3, tab: Int) {
        val uri = uriOf(item)
        val done: (String) -> Unit = { path ->
            edited[item.id]?.let { Images.delete(it) }
            edited[item.id] = path
            if (!selected.contains(item) && !locked(item)) selected.add(item)
            p.reload(PhotoSource.file(path))
            p.refreshBadge()
            adapter.notifyDataSetChanged()
            refreshHeader()
        }
        if (tab == 0) PhotoEditor3.open(act, uri, false, startTab = 0, onDone = done)
        else MediaEditor.photo(act, uri, if (tab == 2) "draw" else "adjust", done)
    }

    /** System photo picker (also used when access to the gallery is not allowed). */
    private fun openSystemPicker() {
        val i = if (Build.VERSION.SDK_INT >= 33) {
            Intent("android.provider.action.PICK_IMAGES").apply {
                if (single || !withVideos) type = "image/*"
                if (!single) putExtra("android.provider.extra.PICK_IMAGES_MAX", maxPick + if (withVideos) maxVideos else 0)
            }
        } else {
            Intent(Intent.ACTION_GET_CONTENT).apply {
                type = if (single || !withVideos) "image/*" else "*/*"
                if (!single && withVideos) putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
                addCategory(Intent.CATEGORY_OPENABLE)
                if (!single) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
        }
        val text = RichCap.of(caption)
        act.launch(i) { code, data ->
            if (code != Activity.RESULT_OK || data == null) return@launch
            val uris = ArrayList<Uri>()
            data.clipData?.let { clip -> for (k in 0 until clip.itemCount) clip.getItemAt(k).uri?.let { uris.add(it) } }
            if (uris.isEmpty()) data.data?.let { uris.add(it) }
            if (uris.isEmpty()) return@launch
            if (single) {
                PhotoEditor3.open(act, uris[0], circle) { onPicked?.invoke(it) }
                return@launch
            }
            val isVideo = { u: Uri -> (act.contentResolver.getType(u) ?: "").startsWith("video/") }
            val vids = uris.filter(isVideo)
            val pics = uris.filter { !isVideo(it) }
            when {
                vids.isEmpty() -> onSend?.invoke(pics.take(maxPick), text)
                vids.size == 1 && pics.isEmpty() -> onVideoPick?.invoke(vids[0])
                else -> {
                    if (vids.size > maxVideos || pics.size > maxPick) act.snack(Tx6.albumLimit)
                    onMixed?.invoke(pics.take(maxPick), vids.take(maxVideos), text)
                }
            }
        }
        close()
    }
}

/** Opening a photo from the sheet: zoom it, select it (numbered badge), edit it or send it. */
class PickPreview3(private val sheet: PhotoSheet3, private val item: GalleryItem, src: PhotoSource, from: View) :
    PhotoViewer(sheet.act, src, from) {
    private val badge = SelectBadge(act, s)
    private val captionBox = EditText(act)
    private var kit: CaptionKit? = null
    private var captionField: View? = null
    private var sendIcon: SvgIcon? = null
    private var sendBtn: View? = null
    private var syncing = false

    init {
        // Top: back · · · selection badge.
        top.addView(View(act), lp(0, 1, 1f))
        val box = FrameLayout(act).apply {
            isClickable = true
            background = ripple(Color.WHITE, null, oval(Color.WHITE))
            setOnClickListener { sheet.toggleFromPreview(item) }
        }
        box.addView(badge, flp(act.dp(28), act.dp(28), Gravity.CENTER))
        top.addView(box, lp(act.dp(48), act.dp(48)).apply { marginEnd = act.dp(4) })

        // Bottom (where you can see it): crop · colours, then the caption box and send.
        val tools = act.row().apply { setPadding(act.dp(8), 0, act.dp(8), act.dp(4)) }
        tools.addView(toolChip(R.drawable.ic_crop, Txt.crop) { sheet.editFromPreview(item, this, 0) })
        tools.addView(toolChip(R.drawable.ic_tune, Txt.adjust) { sheet.editFromPreview(item, this, 1) }, lp(WRAP, WRAP).apply {
            marginStart = act.dp(8)
        })
        tools.addView(toolChip(R.drawable.ic_brush, Tx6.edDraw) { sheet.editFromPreview(item, this, 2) }, lp(WRAP, WRAP).apply {
            marginStart = act.dp(8)
        })
        bottom.addView(tools, lp(MATCH, WRAP))

        val line = act.row().apply {
            gravity = Gravity.BOTTOM
            setPadding(act.dp(12), act.dp(4), act.dp(12), act.dp(8))
        }
        // v35: the box sits right above the keyboard, with our emoji and the formatting menu.
        val field = act.row().apply {
            gravity = Gravity.BOTTOM
            background = rounded(0x1AFFFFFF, act.dpf(24f))
            minimumHeight = act.dp(48)
        }
        captionBox.hint = Txt.addCaption
        captionBox.style(Ty.bodyLarge, Color.WHITE)
        captionBox.setHintTextColor(0x99FFFFFF.toInt())
        captionBox.background = null
        captionBox.setPadding(act.dp(18), act.dp(12), act.dp(4), act.dp(12))
        captionBox.minHeight = act.dp(48)
        captionBox.maxLines = 4
        captionBox.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        captionBox.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        captionBox.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        captionBox.filters = Limits.captionFilters()
        field.addView(captionBox, lp(0, WRAP, 1f))
        (act as? V3Activity)?.let { v3 ->
            val k = CaptionKit(v3, s, captionBox, bottom, Limits.MEDIA_CAPTION, 0xCCFFFFFF.toInt())
            kit = k
            field.addView(k.button, lp(act.dp(44), act.dp(48)))
        }
        sheet.captionInto(captionBox)
        captionBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) {
                if (!syncing) sheet.captionFrom(captionBox)
            }
        })
        captionField = field
        line.addView(field, lp(0, WRAP, 1f))
        sendIcon = SvgIcon(act, Icons35.SEND, s.onPrimary).apply { if (act.isRtl3()) scaleX = -1f }
        val send = FrameLayout(act).apply {
            background = rippleRound(s.onPrimary, act.dpf(24f), s.primary)
            isClickable = true
            contentDescription = Txt.send
            setOnClickListener {
                if (albumMode) {
                    // Several picked: back to the album with every choice kept (sending is from there).
                    kit?.hidePanel()
                    act.hideKeyboard()
                    close()
                } else {
                    sheet.captionFrom(captionBox)
                    sheet.sendFromPreview(item)
                }
            }
            addView(sendIcon, flp(act.dp(24), act.dp(24), Gravity.CENTER))
        }
        sendBtn = send
        line.addView(send, lp(act.dp(48), act.dp(48)).apply { marginStart = act.dp(8) })
        bottom.addView(line, lp(MATCH, WRAP))
        keepBarsInside()
        refreshBadge(false)
    }

    /**
     * v35: with other photos picked, the preview is part of the album: no caption here (the album's box is used)
     * and ✓ goes back. Only this one picked (or none): its own caption and the send button.
     */
    private val albumMode: Boolean get() = sheet.selectedCount() - (if (sheet.number(item) > 0) 1 else 0) > 0

    private fun refreshMode() {
        val album = albumMode
        captionField?.visibility = if (album) View.GONE else View.VISIBLE
        if (album) {
            kit?.hidePanel()
            if (captionBox.hasFocus()) act.hideKeyboard()
        }
        sendIcon?.set(if (album) Icons35.CHECK else Icons35.SEND)
        sendIcon?.scaleX = if (!album && act.isRtl3()) -1f else 1f
        sendBtn?.contentDescription = if (album) Tx35.backToAlbum else Txt.send
    }

    /** Small see-through pill: icon + label (Crop / Adjust). */
    private fun toolChip(iconRes: Int, label: String, onClick: () -> Unit): View {
        val r = act.row().apply {
            background = rippleRound(Color.WHITE, act.dpf(18f), 0x26FFFFFF)
            setPadding(act.dp(12), 0, act.dp(14), 0)
            minimumHeight = act.dp(36)
            isClickable = true
            setOnClickListener { onClick() }
        }
        r.addView(act.icon(iconRes, Color.WHITE, 18))
        r.addView(act.text(label, Ty.labelLarge, Color.WHITE, 1), lp(WRAP, WRAP).apply { marginStart = act.dp(6) })
        return r
    }

    override fun show() {
        super.show()
        // Typing a caption: not full screen, so the keyboard pushes the bar up instead of covering it.
        dialog.window?.let { w ->
            w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            w.statusBarColor = Color.BLACK
            // v35: Android 11+: the keyboard's own inset lifts the caption (it never hides under the keyboard).
            if (Build.VERSION.SDK_INT >= 30) w.setDecorFitsSystemWindows(false)
        }
        root.requestApplyInsets()
    }

    fun refreshBadge(animate: Boolean = true) {
        badge.set(sheet.number(item), animate)
        refreshMode()
    }
}

/** Viewer for a channel post: channel name + date on top, ⋮ → Save to gallery, the caption below. */
class ChannelPhotoViewer3(
    act: BaseActivity,
    source: PhotoSource,
    from: View?,
    title: String,
    subtitle: String,
    caption: String?,
    private val canSave: Boolean = true,
) : PhotoViewer(act, source, from) {
    private var subView: android.widget.TextView? = null
    private var capView: android.widget.TextView? = null

    init {
        val texts = act.column()
        texts.addView(act.text(title, Ty.titleMedium, Color.WHITE, 1))
        texts.addView(act.text(subtitle, Ty.bodySmall, 0xB3FFFFFF.toInt(), 1))
        top.addView(texts, lp(0, WRAP, 1f).apply { marginStart = act.dp(8) })
        lateinit var moreBtn: View
        moreBtn = act.iconButton(R.drawable.ic_more_vert, Color.WHITE, Txt.more) {
            MgMenu.show(moreBtn, s, listOf(
                SheetAction(Txt.saveToGallery, R.drawable.ic_download) { saveToGallery() },
            ), dark = true)
        }
        if (canSave) top.addView(moreBtn)
        keepBarsInside()
        subView = texts.getChildAt(1) as? android.widget.TextView
        capView = act.text(caption?.trim().orEmpty(), Ty.bodyMedium, Color.WHITE, 4).apply {
            setPadding(act.dp(16), 0, act.dp(16), act.dp(8))
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            visibility = if (caption.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        bottom.addView(capView, lp(MATCH, WRAP))
    }

    /** The date and caption of the picture now shown (when swiping between pictures). */
    fun setInfo(sub: String, caption: String?) {
        subView?.setText(sub)
        capView?.setText(caption?.trim().orEmpty())
        capView?.setVisibility(if (caption.isNullOrBlank()) View.GONE else View.VISIBLE)
    }

    /** v35: the caption as it is in the post: formatting and the moving Passkal emoji (not plain letters). */
    fun setRich(sub: String?, post: Post) {
        val cv = capView ?: return
        sub?.let { subView?.setText(it) }
        val text = post.text
        if (text.isBlank()) { cv.visibility = View.GONE; return }
        cv.visibility = View.VISIBLE
        cv.text = if (post.ents.length > 2) Ents.render(s, text, post.ents) { url -> LinkGuard.open(act, s, url) } else RichText.plain(text)
        cv.movementMethod = android.text.method.LinkMovementMethod.getInstance()
        PkSpanCtx.host(cv)
    }

    private fun saveToGallery() {
        Gallery.save(act, source) { ok -> SwipeSnack.show(root, s, if (ok) Txt.photoSaved else Txt.saveFailed) }
    }
}

/** Keeps a viewer's top and bottom bars out from under the status / navigation bars. */
fun PhotoViewer.keepBarsInside() {
    val t0 = top.paddingTop
    val b0 = bottom.paddingBottom
    root.setOnApplyWindowInsetsListener { _, insets ->
        var ti: Int
        var bi: Int
        if (Build.VERSION.SDK_INT >= 30) {
            // The bars, or the keyboard when it is up (whichever is taller): the caption stays above it.
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(android.view.WindowInsets.Type.ime())
            ti = bars.top
            bi = kotlin.math.max(bars.bottom, ime.bottom)
        } else {
            @Suppress("DEPRECATION")
            ti = insets.systemWindowInsetTop
            @Suppress("DEPRECATION")
            bi = insets.systemWindowInsetBottom
        }
        top.setPadding(top.paddingLeft, t0 + ti, top.paddingRight, top.paddingBottom)
        bottom.setPadding(bottom.paddingLeft, bottom.paddingTop, bottom.paddingRight, b0 + bi)
        insets
    }
}

/** v35: videos edited from the album grid before sending (their copy, details and edits), by their gallery address. */
object AlbumVideoEdits {
    private val map = HashMap<String, Triple<String, VideoInfo, VideoEdits>>()

    fun put(u: Uri, v: Triple<String, VideoInfo, VideoEdits>) {
        map[u.toString()] = v
    }

    fun take(u: Uri): Triple<String, VideoInfo, VideoEdits>? = map.remove(u.toString())

    fun clear() = map.clear()
}
