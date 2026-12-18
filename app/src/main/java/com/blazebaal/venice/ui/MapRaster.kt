// The offline map: a pyramid of pre-drawn 512 px WebP tiles in assets/maptiles (baked by
// tools/west/MapRaster.kt from the same vector data the map used to draw live), 0.5 m/px at the
// sharpest level up to 32 m/px for the whole lagoon. Drawing is a handful of bitmap blits per
// frame - no path rendering at all - and the picture sharpens level by level as you zoom in.
// Coarse levels are always in memory, so there is never a hole: a missing sharp tile is drawn
// from the matching part of the best coarser tile until it has been decoded.
package com.blazebaal.venice.ui

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.RectF
import java.util.concurrent.Executors
import kotlin.math.floor
import kotlin.math.max

object MapRaster {
    @Volatile var ready = false; private set
    private var am: AssetManager? = null
    private var ox = 0f; private var oy = 0f; private var px = 512
    private var mpp = floatArrayOf()
    private var have: Array<HashSet<Long>> = emptyArray()
    /** coarse levels, decoded once and never evicted */
    private val pinned = HashMap<Long, Bitmap>()
    private const val PINNED_FROM = 4          // levels >= 4 (8 m/px and coarser): 16 tiles, 8 MB
    private val cache = object : LinkedHashMap<Long, Bitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, Bitmap>) = size > 40
    }
    private val busy = HashSet<Long>()
    private val pool = Executors.newFixedThreadPool(2) { r -> Thread(r, "map-raster").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val opts get() = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }

    private fun key(lv: Int, tx: Int, ty: Int) = (lv.toLong() shl 40) or (tx.toLong() shl 20) or ty.toLong()

    /** Blocking (call off the UI thread): index + the coarse levels. */
    fun load(ctx: Context) {
        if (ready) return
        try {
            val a = ctx.assets; am = a
            val idx = a.open("maptiles/index.txt").bufferedReader().readText().trim().split(Regex("\\s+")).map { it.toFloat() }
            ox = idx[0]; oy = idx[1]; px = idx[2].toInt(); mpp = idx.drop(3).toFloatArray()
            have = Array(mpp.size) { lv ->
                val s = HashSet<Long>()
                for (n in a.list("maptiles/$lv") ?: emptyArray()) {
                    val p = n.removeSuffix(".webp").split('_'); if (p.size != 2) continue
                    s.add(key(lv, p[0].toInt(), p[1].toInt()))
                }
                s
            }
            for (lv in PINNED_FROM until mpp.size) for (k in have[lv]) {
                val tx = ((k shr 20) and 0xFFFFF).toInt(); val ty = (k and 0xFFFFF).toInt()
                decode(lv, tx, ty)?.let { pinned[k] = it }
            }
            ready = mpp.isNotEmpty()
        } catch (_: Throwable) { ready = false }
    }

    private fun decode(lv: Int, tx: Int, ty: Int): Bitmap? = try {
        am?.open("maptiles/$lv/${tx}_$ty.webp")?.use { BitmapFactory.decodeStream(it, null, opts) }
    } catch (_: Throwable) { null }

    /** sharpest level whose pixels are not much smaller than the screen's */
    private fun levelFor(pxPerM: Float): Int {
        val want = 1f / max(pxPerM, 1e-4f)
        var lv = 0
        while (lv + 1 < mpp.size && mpp[lv + 1] <= want * 1.15f) lv++
        return lv
    }

    private fun get(k: Long): Bitmap? = pinned[k] ?: synchronized(cache) { cache[k] }

    /** Decode the visible tiles of the level this zoom needs (nearest first). */
    fun request(x0: Float, y0: Float, x1: Float, y1: Float, pxPerM: Float, done: () -> Unit) {
        if (!ready) return
        val lv = levelFor(pxPerM); if (lv >= PINNED_FROM) return
        val span = px * mpp[lv]
        val tx0 = floor((x0 - ox) / span).toInt(); val tx1 = floor((x1 - ox) / span).toInt()
        val ty0 = floor((y0 - oy) / span).toInt(); val ty1 = floor((y1 - oy) / span).toInt()
        if ((tx1 - tx0 + 1) * (ty1 - ty0 + 1) > 48) return
        val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
        val list = ArrayList<IntArray>()
        for (ty in ty0..ty1) for (tx in tx0..tx1) {
            val k = key(lv, tx, ty)
            if (k !in have[lv]) continue
            val go = synchronized(cache) { !cache.containsKey(k) && busy.add(k) }
            if (!go) continue
            val dx = ox + (tx + 0.5f) * span - cx; val dy = oy + (ty + 0.5f) * span - cy
            list.add(intArrayOf(tx, ty, (dx * dx + dy * dy).toInt()))
        }
        list.sortBy { it[2] }
        for (t in list) pool.execute {
            val k = key(lv, t[0], t[1])
            try { decode(lv, t[0], t[1])?.let { b -> synchronized(cache) { cache[k] = b } } }
            finally { synchronized(cache) { busy.remove(k) }; done() }
        }
    }

    private val dst = RectF(); private val src = Rect()

    /** Canvas must already map world (x, y) to (x, -y) (scale + translate(-cx, cy)). */
    fun draw(ink: Ink, x0: Float, y0: Float, x1: Float, y1: Float, pxPerM: Float) {
        if (!ready) return
        val lv = levelFor(pxPerM)
        val span = px * mpp[lv]
        val tx0 = floor((x0 - ox) / span).toInt(); val tx1 = floor((x1 - ox) / span).toInt()
        val ty0 = floor((y0 - oy) / span).toInt(); val ty1 = floor((y1 - oy) / span).toInt()
        if ((tx1 - tx0 + 1).toLong() * (ty1 - ty0 + 1) > 400) return
        ink.bmp.isFilterBitmap = true
        for (ty in ty0..ty1) for (tx in tx0..tx1) {
            if (key(lv, tx, ty) !in have[lv]) continue      // open water: the background shows
            val wx0 = ox + tx * span; val wy0 = oy + ty * span
            // overlap by a hair so filtered tile edges never show a seam
            val e = span * 0.0015f
            dst.set(wx0 - e, -(wy0 + span) - e, wx0 + span + e, -wy0 + e)
            var l = lv; var cx = tx; var cy = ty
            while (l < mpp.size) {
                val b = get(key(l, cx, cy))
                if (b != null && !b.isRecycled) {
                    if (l == lv) ink.c.drawBitmap(b, null, dst, ink.bmp)
                    else {
                        val f = 1 shl (l - lv); val sub = px / f
                        val sx = (tx - cx * f) * sub; val sy = (f - 1 - (ty - cy * f)) * sub
                        src.set(sx, sy, sx + sub, sy + sub)
                        ink.c.drawBitmap(b, src, dst, ink.bmp)
                    }
                    break
                }
                l++; cx = Math.floorDiv(cx, 2); cy = Math.floorDiv(cy, 2)
            }
        }
    }
}
