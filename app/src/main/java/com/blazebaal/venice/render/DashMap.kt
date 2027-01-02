// The sat-nav's picture of the city round the boat (north up): the land, the houses, the way. Painted off the game's thread, one picture at a
// time, each with its own place in the world: what the screen shows is turned and moved under the boat by the dash's shader on every frame
// (render/DashRender), and a new picture and where it is are taken in the same moment. (They used to be told one after the other: every 80 m the
// old picture stood for a moment where the new one belonged, 80 m off.)
package com.blazebaal.venice.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.blazebaal.venice.core.MapPage
import com.blazebaal.venice.core.WorldMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicReference

class DashMap(private val world: WorldMap) {
    /** a picture and its middle in the world: one thing */
    class Pic(val bitmap: Bitmap, val x0: Float, val y0: Float)
    private val next = AtomicReference<Pic?>(null); private val spare = ConcurrentLinkedQueue<Bitmap>()
    /** the newest picture, once; [done] gives it back when it is on the GPU */
    fun take(): Pic? = next.getAndSet(null)
    fun done(p: Pic) { spare.add(p.bitmap) }
    private val page = MapPage(); private var job: Future<*>? = null; private var way: FloatArray? = null
    private var land: Bitmap? = null; private var landX = Float.NaN; private var landY = 0f
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "dash-map").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    /** the boat is here, [route] her way (x, y pairs, null none): a new picture is started in good time before this one ends, and when the way is another */
    fun want(x: Float, y: Float, route: FloatArray?, now: Double) {
        if (job?.isDone == false) return
        val far = page.far(x, y); if (!far && !page.redraw(route, now)) return
        if (far) page.at(x, y); page.drawn(route, now); val cx = page.x; val cy = page.y; val r = route?.copyOf()
        job = worker.submit { try { paint(cx, cy, r) } catch (e: Throwable) { android.util.Log.e("Venice", "dash map", e); page.failed() } }
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private fun ground(cx: Float, cy: Float): Bitmap {
        land?.let { if (landX == cx && landY == cy) return it }
        val n = MapPage.N; val k = n / MapPage.SPAN; val b = land ?: Bitmap.createBitmap(n, n, Bitmap.Config.RGB_565); val c = Canvas(b); c.drawColor(WATER)
        // the land by the boat's own collision map, its steps smoothed as it is enlarged, then the houses on it
        val m = MapPage.CELLS; val cell = MapPage.SPAN / m; val g = ByteArray(m * m); world.sampleLand(g, m, cx - MapPage.SPAN / 2, cy - MapPage.SPAN / 2, cell, 0, m, 0, m)
        val px = IntArray(m * m); for (j in 0 until m) for (i in 0 until m) px[(m - 1 - j) * m + i] = if (g[j * m + i].toInt() != 0) LAND else LAND and 0xFFFFFF
        val s = Bitmap.createBitmap(px, m, m, Bitmap.Config.ARGB_8888); p.style = Paint.Style.FILL; p.color = -1; c.drawBitmap(s, null, RectF(0f, 0f, n.toFloat(), n.toFloat()), p); s.recycle()
        p.color = HOUSE; val path = Path(); val seen = HashSet<Long>(); val h0 = MapPage.SPAN / 2; var ty = -h0
        while (ty <= h0) { var tx = -h0; while (tx <= h0) { val (i, j) = world.tileCoords(cx + tx, cy + ty)
            if (seen.add(i.toLong() shl 32 or (j.toLong() and 0xffffffffL))) world.tile(i, j)?.let { t -> for (h in t.buildings) { val q0 = h.ringSizes.firstOrNull() ?: continue
                for (q in 0 until q0) { val x = n / 2 + (h.xy[q * 2] + t.ox - cx) * k; val y = n / 2 - (h.xy[q * 2 + 1] + t.oy - cy) * k; if (q == 0) path.moveTo(x, y) else path.lineTo(x, y) }; path.close() } }
            tx += 40f }; ty += 40f }
        c.drawPath(path, p); land = b; landX = cx; landY = cy; return b
    }
    private fun paint(cx: Float, cy: Float, route: FloatArray?) {
        val g = ground(cx, cy); val n = MapPage.N; val k = n / MapPage.SPAN; val b = spare.poll() ?: Bitmap.createBitmap(n, n, Bitmap.Config.RGB_565); val c = Canvas(b); c.drawBitmap(g, 0f, 0f, null)
        if (route != null && route.size >= 4) { val w = Path(); var i = 0; while (i + 1 < route.size) { val x = n / 2 + (route[i] - cx) * k; val y = n / 2 - (route[i + 1] - cy) * k; if (i == 0) w.moveTo(x, y) else w.lineTo(x, y); i += 2 }
            p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND; p.color = 0xFF08222E.toInt(); p.strokeWidth = 13f; c.drawPath(w, p); p.color = 0xFFFFB030.toInt(); p.strokeWidth = 7f; c.drawPath(w, p); p.style = Paint.Style.FILL }
        next.getAndSet(Pic(b, cx, cy))?.let { spare.add(it.bitmap) }
    }
    /** the GPU has lost everything: the picture is painted again */ fun again() { page.failed() }
    fun release() { worker.shutdownNow() }
    companion object { const val WATER = 0xFF12324A.toInt(); private const val LAND = 0xFF6F7F88.toInt(); private const val HOUSE = 0xFFC9B79A.toInt() }
}
