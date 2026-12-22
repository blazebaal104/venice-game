// The sat-nav's picture of the houses round the boat (north up), painted off the game's thread and used by the dash's map
// screen (render/DashRender): one small bitmap, painted again when the boat nears its edge.
package com.blazebaal.venice.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.blazebaal.venice.core.WorldMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.abs

class DashMap(private val world: WorldMap) {
    /** metres across; the middle of [bitmap] in the world */
    val span = 480f
    @Volatile var bitmap: Bitmap? = null; private set
    @Volatile var x0 = 0f; private set
    @Volatile var y0 = 0f; private set
    private var job: Future<*>? = null; private var nextTry = 0L
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "dash-map").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    /** the boat is here: a new picture is started if this one doesn't reach far enough */
    fun want(x: Float, y: Float) {
        if (job?.isDone == false || bitmap != null && abs(x - x0) < 80f && abs(y - y0) < 80f) return
        val now = System.nanoTime(); if (now < nextTry) return
        nextTry = now + 1_500_000_000L
        job = worker.submit { try { paint(x, y) } catch (e: Throwable) { android.util.Log.e("Venice", "dash map", e) } }
    }
    private fun paint(cx: Float, cy: Float) {
        val n = 512; val k = n / span; val b = Bitmap.createBitmap(n, n, Bitmap.Config.RGB_565); val c = Canvas(b); c.drawColor(0xFF12324A.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6F7F88.toInt() }
        // the land by the boat's own collision map, then the houses on it
        val s = 3f; var y = -span / 2; while (y < span / 2) { var x = -span / 2; while (x < span / 2) {
            if (world.solid(cx + x + s / 2, cy + y + s / 2) > 0.5f) c.drawRect(n / 2 + x * k, n / 2 - (y + s) * k, n / 2 + (x + s) * k + 0.6f, n / 2 - y * k + 0.6f, p); x += s }; y += s }
        p.color = 0xFFC9B79A.toInt(); val path = Path(); val seen = HashSet<Long>()
        val step = 40f; var ty = -span / 2; while (ty <= span / 2) { var tx = -span / 2; while (tx <= span / 2) {
            val (i, j) = world.tileCoords(cx + tx, cy + ty)
            if (seen.add(i.toLong() shl 32 or (j.toLong() and 0xffffffffL))) world.tile(i, j)?.let { t -> for (h in t.buildings) { val m = h.ringSizes.firstOrNull() ?: continue
                for (q in 0 until m) { val px = n / 2 + (h.xy[q * 2] + t.ox - cx) * k; val py = n / 2 - (h.xy[q * 2 + 1] + t.oy - cy) * k; if (q == 0) path.moveTo(px, py) else path.lineTo(px, py) }; path.close() } }
            tx += step }; ty += step }
        c.drawPath(path, p)
        x0 = cx; y0 = cy; bitmap = b
    }
    fun release() { worker.shutdownNow(); bitmap = null }
}
