// How high the city stands and what roofs the water over: for what flies above it. Cells of 8 m filled a tile at a time from the
// map's own buildings; the two bell towers and the like that are models of their own are added by hand.
package com.blazebaal.venice.core

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

class Skyline(private val world: WorldMap) {
    private class Cells(val n: Int) { val top = FloatArray(n * n) }
    private val tiles = ConcurrentHashMap<Int, Cells>()
    /** towers that aren't buildings of the map: x, y, radius, height */
    @Volatile var towers: List<FloatArray> = TOWERS.map { t -> val p = Places.project(t[0], t[1], world.map.lat0, world.map.lon0); floatArrayOf(p[0], p[1], t[2].toFloat(), t[3].toFloat()) }
    private fun cells(tx: Int, ty: Int): Cells? {
        val m = world.map; if (tx < 0 || ty < 0 || tx >= m.tilesX || ty >= m.tilesY) return null
        val k = ty * m.tilesX + tx; tiles[k]?.let { return it }
        val n = ceil(TILE_SIZE / CELL).toInt(); val c = Cells(n); val t = world.tile(tx, ty)
        if (t != null) for (b in t.buildings) {
            var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE; val e = if (b.ringSizes.isEmpty()) b.xy.size / 2 else b.ringSizes[0]
            for (i in 0 until e) { val x = b.xy[i * 2]; val y = b.xy[i * 2 + 1]; x0 = min(x0, x); y0 = min(y0, y); x1 = max(x1, x); y1 = max(y1, y) }
            for (j in floor(y0 / CELL).toInt().coerceIn(0, n - 1)..floor(y1 / CELL).toInt().coerceIn(0, n - 1)) for (i in floor(x0 / CELL).toInt().coerceIn(0, n - 1)..floor(x1 / CELL).toInt().coerceIn(0, n - 1)) {
                val h = b.height + 2.2f; if (h <= c.top[j * n + i]) continue
                // the cell counts if its middle or one of the house's corners is in it
                val cx = (i + 0.5f) * CELL; val cy = (j + 0.5f) * CELL; var inside = false; var q = e - 1
                for (p in 0 until e) { val ax = b.xy[p * 2]; val ay = b.xy[p * 2 + 1]; val bx = b.xy[q * 2]; val by = b.xy[q * 2 + 1]; if ((ay > cy) != (by > cy) && cx < (bx - ax) * (cy - ay) / (by - ay) + ax) inside = !inside; q = p }
                if (!inside) for (p in 0 until e) if (floor(b.xy[p * 2] / CELL).toInt() == i && floor(b.xy[p * 2 + 1] / CELL).toInt() == j) { inside = true; break }
                if (inside) c.top[j * n + i] = h
            }
        }
        tiles[k] = c; return c
    }
    /** the highest thing at (x, y), over the water; 0: nothing stands there. [bell]: with the towers, which are flown round, not over */
    fun top(x: Float, y: Float, bell: Boolean = false): Float {
        var h = 0f; if (bell) for (t in towers) if ((x - t[0]) * (x - t[0]) + (y - t[1]) * (y - t[1]) < t[2] * t[2]) h = max(h, t[3])
        val m = world.map; val tx = floor((x - m.minX) / TILE_SIZE).toInt(); val ty = floor((y - m.minY) / TILE_SIZE).toInt(); val c = cells(tx, ty) ?: return h
        val i = ((x - m.minX - tx * TILE_SIZE) / CELL).toInt().coerceIn(0, c.n - 1); val j = ((y - m.minY - ty * TILE_SIZE) / CELL).toInt().coerceIn(0, c.n - 1); return max(h, c.top[j * c.n + i])
    }
    /** the highest within [r] metres */
    fun around(x: Float, y: Float, r: Float): Float { var h = top(x, y); for (q in floatArrayOf(0.5f, 1f)) for (k in 0 until 8) { val a = k * PI.toFloat() / 4f; h = max(h, top(x + cos(a) * r * q, y + sin(a) * r * q)) }; return h }
    /** a bridge is over the water at (x, y) */
    fun covered(x: Float, y: Float): Boolean {
        val m = world.map; val tx = floor((x - m.minX) / TILE_SIZE).toInt(); val ty = floor((y - m.minY) / TILE_SIZE).toInt()
        for (oy in -1..1) for (ox in -1..1) { val t = world.tile(tx + ox, ty + oy) ?: continue; val px = x - t.ox; val py = y - t.oy
            for (b in t.bridges) { val w = b.width / 2f + 0.8f; for (i in 0 until b.xy.size / 2 - 1) { val ax = b.xy[i * 2]; val ay = b.xy[i * 2 + 1]; val dx = b.xy[i * 2 + 2] - ax; val dy = b.xy[i * 2 + 3] - ay; val l = dx * dx + dy * dy; if (l < 0.01f) continue; val s = (((px - ax) * dx + (py - ay) * dy) / l).coerceIn(0f, 1f); val ex = ax + dx * s - px; val ey = ay + dy * s - py; if (ex * ex + ey * ey < w * w) return true } } }
        return false
    }
    companion object { const val CELL = 8f
        /** bell towers and domes higher than it flies: latitude, longitude, radius, height */
        private val TOWERS = listOf(doubleArrayOf(45.43402, 12.33897, 8.0, 99.0), doubleArrayOf(45.42930, 12.34355, 7.0, 75.0), doubleArrayOf(45.43072, 12.33476, 16.0, 64.0), doubleArrayOf(45.43700, 12.32660, 7.0, 70.0), doubleArrayOf(45.43867, 12.35230, 7.0, 69.0), doubleArrayOf(45.43925, 12.34205, 14.0, 56.0), doubleArrayOf(45.42476, 12.33253, 14.0, 60.0), doubleArrayOf(45.43440, 12.33960, 18.0, 45.0), doubleArrayOf(45.43360, 12.33170, 6.0, 60.0), doubleArrayOf(45.43460, 12.35985, 7.0, 54.0)) }
}
