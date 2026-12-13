// v38: Passkal's stickers (in the app's assets): a sheet from the bottom with the packs on top and their
// stickers below; a tap sends the sticker as a normal picture (not an emoji).
package com.Passkalchannel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.io.File

object Stickers {
    const val ICON = "M19,3H5C3.9,3 3,3.9 3,5v14c0,1.1 0.9,2 2,2h10l6,-6V5C21,3.9 20.1,3 19,3zM14,19.5V16c0,-1.1 0.9,-2 2,-2h3.5L14,19.5zM8.5,10.5C9.33,10.5 10,9.83 10,9S9.33,7.5 8.5,7.5 7,8.17 7,9 7.67,10.5 8.5,10.5zM15.5,10.5c0.83,0 1.5,-0.67 1.5,-1.5s-0.67,-1.5 -1.5,-1.5S14,8.17 14,9s0.67,1.5 1.5,1.5zM12,13.5c-1.48,0 -2.77,-0.81 -3.46,-2h-1.6c0.79,2.03 2.76,3.5 5.06,3.5 0.36,0 0.71,-0.04 1.05,-0.1l1.03,-1.6c-0.66,0.13 -1.33,0.2 -2.08,0.2z"
    private val cache = android.util.LruCache<String, Bitmap>(48)

    fun packs(a: BaseActivity): List<String> = try {
        a.assets.list("stickers")?.filter { Regex("^p\\d{2}$").matches(it) }?.sorted().orEmpty()
    } catch (e: Throwable) {
        emptyList()
    }

    fun items(a: BaseActivity, pack: String): List<String> = try {
        a.assets.list("stickers/$pack")?.filter { it.endsWith(".webp") }?.sorted()?.map { "stickers/$pack/$it" }.orEmpty()
    } catch (e: Throwable) {
        emptyList()
    }

    fun load(a: BaseActivity, path: String, side: Int): Bitmap? {
        cache.get(path)?.let { return it }
        return try {
            a.assets.open(path).use { BitmapFactory.decodeStream(it) }?.let { b ->
                val k = side.toFloat() / maxOf(b.width, b.height)
                val out = if (k < 1f) Bitmap.createScaledBitmap(b, maxOf(1, (b.width * k).toInt()), maxOf(1, (b.height * k).toInt()), true) else b
                cache.put(path, out)
                out
            }
        } catch (e: Throwable) {
            Watch.caught(e, "v38_Stickers.kt:load")
            null
        }
    }

    /** The sticker as a JPEG picture (white behind its see-through parts), ready to send like any picture. */
    fun toFile(a: BaseActivity, path: String): File? = try {
        val b = a.assets.open(path).use { BitmapFactory.decodeStream(it) } ?: throw IllegalStateException("sticker")
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.drawBitmap(b, 0f, 0f, null)
        val dir = File(a.cacheDir, "stickers").apply { mkdirs() }
        val f = File(dir, "sticker_" + System.currentTimeMillis() + ".jpg")
        f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        f
    } catch (e: Throwable) {
        Watch.caught(e, "v38_Stickers.kt:file")
        null
    }
}

class StickerSheet(private val a: V3Activity, private val onPick: (String) -> Unit) : MgSheet(a, 0.62f) {
    private val tabs = a.row()
    private val grid = GridLayout(a)
    private var current = ""

    init {
        val col = a.column()
        val hs = HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false }
        tabs.setPadding(a.dp(10), 0, a.dp(10), a.dp(6))
        hs.addView(tabs)
        col.addView(hs, lp(MATCH, WRAP))
        col.addView(View(a).apply { setBackgroundColor(alpha(s.outline, 0.25f)) }, lp(MATCH, 1))
        val sc = ScrollView(a)
        grid.columnCount = 4
        grid.setPadding(a.dp(8), a.dp(8), a.dp(8), a.dp(8))
        sc.addView(grid, FrameLayout.LayoutParams(MATCH, WRAP))
        col.addView(sc, lp(MATCH, 0, 1f))
        content.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        val packs = Stickers.packs(a)
        packs.forEach { p ->
            val first = Stickers.items(a, p).firstOrNull() ?: return@forEach
            val t = FrameLayout(a).apply {
                tag = p
                isClickable = true
                setOnClickListener { open(p) }
                setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4))
            }
            val iv = ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            t.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
            tabs.addView(t, LinearLayout.LayoutParams(a.dp(46), a.dp(46)).apply { marginEnd = a.dp(4) })
            Thread { val b = Stickers.load(a, first, a.dp(46)); a.runOnUiThread { iv.setImageBitmap(b) } }.start()
        }
        packs.firstOrNull()?.let { open(it) }
    }

    private fun open(pack: String) {
        if (pack == current) return
        current = pack
        for (i in 0 until tabs.childCount) {
            val v = tabs.getChildAt(i)
            v.background = if (v.tag == pack) rounded(alpha(s.primary, 0.16f), a.dpf(12f)) else null
        }
        grid.removeAllViews()
        val cell = (a.resources.displayMetrics.widthPixels - a.dp(16)) / 4
        Stickers.items(a, pack).forEach { path ->
            val iv = ImageView(a).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(a.dp(6), a.dp(6), a.dp(6), a.dp(6))
                background = rippleRound(s.onSurface, a.dpf(14f))
                isClickable = true
                setOnClickListener {
                    if (!Once.ok("sticker_send", 900)) return@setOnClickListener
                    close()
                    onPick(path)
                }
            }
            grid.addView(iv, GridLayout.LayoutParams().apply { width = cell; height = cell })
            Thread {
                val b = Stickers.load(a, path, cell)
                a.runOnUiThread { if (current == pack) iv.setImageBitmap(b) }
            }.start()
        }
    }
}
