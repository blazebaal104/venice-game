// Water routing for the vaporetti: finds a path that stays in water with some clearance from the quays, so a boat
// moving between two positions follows the canals instead of cutting across land. Straight line when it is clear,
// otherwise A* on a 3 m grid around the two points, then the path is pulled tight (line-of-sight smoothing).
// Thread-safe; meant to run on a background thread.
package com.blazebaal.venice.core

import java.util.PriorityQueue
import kotlin.math.*

class Navigator(private val world: WorldMap, private val includeMoored: Boolean = true) {
    companion object {
        const val PIER_INFL = 1.4f
        /** the moored boats of a tile as boxes (x, y, rotation, half length, half beam); set once the catalog is loaded */
        @Volatile var moored: ((TileData) -> List<FloatArray>)? = null
    }
    private val cache = object : LinkedHashMap<Long, FloatArray>(128, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, FloatArray>) = size > 400
    }

    // vaporetto pontoons: boats go round them, never through (oriented boxes, bucketed on a 32 m grid)
    private var boxes = FloatArray(0)            // x, y, cos, sin, half length, half width (inflated)
    private var grid = HashMap<Long, IntArray>()
    fun setBlockers(list: List<FloatArray>, inflate: Float = 0.4f) {
        val b = FloatArray(list.size * 6); val g = HashMap<Long, ArrayList<Int>>()
        for ((i, o) in list.withIndex()) {
            b[i * 6] = o[0]; b[i * 6 + 1] = o[1]; b[i * 6 + 2] = cos(o[2]); b[i * 6 + 3] = sin(o[2]); b[i * 6 + 4] = o[3] + inflate; b[i * 6 + 5] = o[4] + inflate
            val r = hypot(o[3], o[4]) + inflate
            for (gx in floor((o[0] - r) / 32f).toInt()..floor((o[0] + r) / 32f).toInt())
                for (gy in floor((o[1] - r) / 32f).toInt()..floor((o[1] + r) / 32f).toInt())
                    g.getOrPut((gx.toLong() shl 32) or (gy.toLong() and 0xffffffffL)) { ArrayList() }.add(i)
        }
        val gg = HashMap<Long, IntArray>(); for ((k, v) in g) gg[k] = v.toIntArray()
        synchronized(this) { boxes = b; grid = gg }
        synchronized(cache) { cache.clear() }
    }
    private fun blocked(x: Float, y: Float): Boolean {
        val ids = grid[(floor(x / 32f).toLong() shl 32) or (floor(y / 32f).toLong() and 0xffffffffL)] ?: return false
        val b = boxes
        for (i in ids) {
            val dx = x - b[i * 6]; val dy = y - b[i * 6 + 1]
            if (abs(dx * b[i * 6 + 2] + dy * b[i * 6 + 3]) < b[i * 6 + 4] && abs(-dx * b[i * 6 + 3] + dy * b[i * 6 + 2]) < b[i * 6 + 5]) return true
        }
        return false
    }
    // the map's own piers and wooden landing stages (private approdi along the Grand Canal...): loaded tile by tile
    // the first time a route comes near them, inflated so even a thin gangway can't fall between two samples
    private val pierShapes = java.util.concurrent.ConcurrentHashMap<Long, MutableList<FloatArray>>()
    private val pierTile = BooleanArray(world.map.tilesX * world.map.tilesY)
    private val ignorePiers = ThreadLocal<Boolean>()
    private fun loadPiers(tx: Int, ty: Int) {
        synchronized(pierTile) {
            for (dy in -1..1) for (dx in -1..1) {
                val ix = tx + dx; val iy = ty + dy
                if (ix < 0 || iy < 0 || ix >= world.map.tilesX || iy >= world.map.tilesY) continue
                val k = iy * world.map.tilesX + ix
                if (pierTile[k]) continue
                pierTile[k] = true
                // moored boats along the quays of this tile: solid like the landing stages
                if (includeMoored) world.tile(ix, iy)?.let { t -> moored?.invoke(t)?.forEach { o ->
                    val c = cos(o[2]); val s = sin(o[2]); val hl = o[3] + 0.8f; val hw = o[4] + 0.8f; val r = hypot(hl, hw)
                    addShape(floatArrayOf(0f, o[0], o[1], c, s, hl, hw), o[0] - r, o[1] - r, o[0] + r, o[1] + r) } }
                val (bx, polys) = world.tilePiers(ix, iy) ?: continue
                for (o in bx) {
                    val c = cos(o[2]); val s = sin(o[2]); val hl = o[3] + PIER_INFL; val hw = o[4] + PIER_INFL
                    val shape = floatArrayOf(0f, o[0], o[1], c, s, hl, hw)
                    val r = hypot(hl, hw)
                    addShape(shape, o[0] - r, o[1] - r, o[0] + r, o[1] + r)
                }
                for (p in polys) {
                    var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
                    for (i in 0 until p.size / 2) { x0 = min(x0, p[i * 2]); x1 = max(x1, p[i * 2]); y0 = min(y0, p[i * 2 + 1]); y1 = max(y1, p[i * 2 + 1]) }
                    addShape(floatArrayOf(1f) + p, x0, y0, x1, y1)
                }
            }
            // the 3x3 block is done: mark the centre so the fast path never comes back here
            pierDone[ty * world.map.tilesX + tx] = true
        }
    }
    private val pierDone = BooleanArray(world.map.tilesX * world.map.tilesY)
    private fun addShape(sh: FloatArray, x0: Float, y0: Float, x1: Float, y1: Float) {
        for (gx in floor(x0 / 16f).toInt()..floor(x1 / 16f).toInt()) for (gy in floor(y0 / 16f).toInt()..floor(y1 / 16f).toInt())
            pierShapes.getOrPut((gx.toLong() shl 32) or (gy.toLong() and 0xffffffffL)) { java.util.Collections.synchronizedList(ArrayList()) }.add(sh)
    }
    private fun onPier(x: Float, y: Float): Boolean {
        if (ignorePiers.get() == true) return false
        val (tx, ty) = world.tileCoords(x, y)
        if (tx < 0 || ty < 0 || tx >= world.map.tilesX || ty >= world.map.tilesY) return false
        if (!pierDone[ty * world.map.tilesX + tx]) loadPiers(tx, ty)
        val list = pierShapes[(floor(x / 16f).toLong() shl 32) or (floor(y / 16f).toLong() and 0xffffffffL)] ?: return false
        synchronized(list) {
            for (sh in list) {
                if (sh[0] == 0f) {
                    val dx = x - sh[1]; val dy = y - sh[2]
                    if (abs(dx * sh[3] + dy * sh[4]) < sh[5] && abs(-dx * sh[4] + dy * sh[3]) < sh[6]) return true
                } else {
                    var inside = false; val n = (sh.size - 1) / 2; var j = n - 1
                    for (i in 0 until n) {
                        val xi = sh[1 + i * 2]; val yi = sh[2 + i * 2]; val xj = sh[1 + j * 2]; val yj = sh[2 + j * 2]
                        if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
                        j = i
                    }
                    if (inside) return true
                }
            }
        }
        return false
    }
    /** Solid map piers, pontoons and explicit static blockers, independent of land coverage. */
    fun obstacleAt(x: Float, y: Float) = blocked(x, y) || onPier(x, y)

    private fun water(x: Float, y: Float) = world.solid(x, y) < 0.3f && world.marsh(x, y) < 0.4f && !blocked(x, y) && !onPier(x, y)    // vaporetti keep out of the barene
    private fun free(x: Float, y: Float, cl: Float) =
        water(x, y) && water(x + cl, y) && water(x - cl, y) && water(x, y + cl) && water(x, y - cl)

    /** Straight segment stays in water with `cl` metres of clearance. */
    fun clearLine(ax: Float, ay: Float, bx: Float, by: Float, cl: Float = 2.5f): Boolean {
        val d = hypot(bx - ax, by - ay); val n = max(1, (d / 2f).toInt())
        for (i in 0..n) { val t = i.toFloat() / n; if (!free(ax + (bx - ax) * t, ay + (by - ay) * t, cl)) return false }
        return true
    }

    /** Nearest point with water and clearance, searching outwards up to `r` metres; the point itself if none. */
    fun nearestWater(x: Float, y: Float, cl: Float = 2.5f, r: Float = 40f): FloatArray {
        if (free(x, y, cl)) return floatArrayOf(x, y)
        var d = 2f
        while (d <= r) {
            for (k in 0 until 24) { val a = k * PI.toFloat() / 12; val px = x + cos(a) * d; val py = y + sin(a) * d; if (free(px, py, cl)) return floatArrayOf(px, py) }
            d += 2f
        }
        return floatArrayOf(x, y)
    }

    /** Metres of the polyline that run over solid land. The search cells are water, but the exact ends are
     *  appended unsnapped, so a search box that clips a basin's only mouth can hand back a last segment straight
     *  over the quay; that is not a route and must be searched again wider, never sailed or drawn as one. */
    private fun landCrossing(p: FloatArray): Float {
        var land = 0f
        for (i in 0 until p.size / 2 - 1) {
            val dx = p[i * 2 + 2] - p[i * 2]; val dy = p[i * 2 + 3] - p[i * 2 + 1]; val l = hypot(dx, dy)
            var m = 0f
            while (m < l) { if (world.solid(p[i * 2] + dx * m / l, p[i * 2 + 1] + dy * m / l) > 0.6f) land += 2f; m += 2f }
            if (land > 30f) return land
        }
        return land
    }

    /** Polyline (x0, y0, x1, y1, ...) from a to b through water, keeping to the middle of the canals and clear of
     *  quays, landing stages, moored boats and bridge abutments. Only when every search fails does it fall back
     *  to the straight line, so a vaporetto leg past the edge of the map's water still exists (FleetPlan checks
     *  for that case); a plan that crosses land is rejected and searched again wider, like a failed search. */
    fun path(ax: Float, ay: Float, bx: Float, by: Float): FloatArray {
        if (clearLine(ax, ay, bx, by, 8f)) return floatArrayOf(ax, ay, bx, by)
        val key = (((ax / 6).roundToInt().toLong() and 0xffff) shl 48) or (((ay / 6).roundToInt().toLong() and 0xffff) shl 32) or
            (((bx / 6).roundToInt().toLong() and 0xffff) shl 16) or ((by / 6).roundToInt().toLong() and 0xffff)
        synchronized(cache) { cache[key]?.let { p -> return floatArrayOf(ax, ay) + p.copyOfRange(2, p.size - 2) + floatArrayOf(bx, by) } }
        // a rio so lined with landing stages that nothing fits: the same search ignoring them, before a straight line
        // (and a wider search area first: the way round an island can run well outside the box around the two ends)
        fun honest(p: FloatArray?) = p?.takeIf { landCrossing(it) <= 30f }
        val p = honest(plan(ax, ay, bx, by)) ?: honest(plan(ax, ay, bx, by, 1500f))
            ?: honest(try { ignorePiers.set(true); plan(ax, ay, bx, by, 1500f) } finally { ignorePiers.set(false) })
            ?: return floatArrayOf(ax, ay, bx, by)
        synchronized(cache) { cache[key] = p }
        return p
    }

    /** A* over a grid where entering a cell costs more the closer it is to anything solid (so the route runs down the
     *  middle of a canal and gives quays and moored boats a wide berth where there is room), then pulled straight
     *  only where the straight line stays as far from obstacles as its two ends. */
    private fun plan(ax: Float, ay: Float, bx: Float, by: Float, minMargin: Float = 0f): FloatArray? {
        val dist = hypot(bx - ax, by - ay)
        val margin = max(minMargin, min(120f + dist * 0.3f, 900f))
        val x0 = min(ax, bx) - margin; val y0 = min(ay, by) - margin
        val ext = max(abs(bx - ax), abs(by - ay)) + 2 * margin
        val cell = max(2.5f, ext / 900f)
        val w = ((abs(bx - ax) + 2 * margin) / cell).toInt() + 1; val h = ((abs(by - ay) + 2 * margin) / cell).toInt() + 1
        val n = w * h
        // distance to the nearest obstacle, in cells (chamfer 3-4, so x/3 cells), capped
        val CAP = 40 * 3
        val d = IntArray(n)
        for (j in 0 until h) for (i in 0 until w) d[j * w + i] = if (water(x0 + (i + 0.5f) * cell, y0 + (j + 0.5f) * cell)) CAP else 0
        for (j in 0 until h) for (i in 0 until w) {
            val k = j * w + i; var v = d[k]; if (v == 0) continue
            if (i > 0) v = min(v, d[k - 1] + 3)
            if (j > 0) { v = min(v, d[k - w] + 3); if (i > 0) v = min(v, d[k - w - 1] + 4); if (i < w - 1) v = min(v, d[k - w + 1] + 4) }
            d[k] = v
        }
        for (j in h - 1 downTo 0) for (i in w - 1 downTo 0) {
            val k = j * w + i; var v = d[k]; if (v == 0) continue
            if (i < w - 1) v = min(v, d[k + 1] + 3)
            if (j < h - 1) { v = min(v, d[k + w] + 3); if (i < w - 1) v = min(v, d[k + w + 1] + 4); if (i > 0) v = min(v, d[k + w - 1] + 4) }
            d[k] = v
        }
        fun clearM(k: Int) = d[k] / 3f * cell
        fun snap(x: Float, y: Float): Int {
            val ci = ((x - x0) / cell).toInt().coerceIn(0, w - 1); val cj = ((y - y0) / cell).toInt().coerceIn(0, h - 1)
            for (r in 0..30) for (dj in -r..r) for (di in -r..r) {
                if (max(abs(di), abs(dj)) != r) continue
                val ii = ci + di; val jj = cj + dj
                if (ii in 0 until w && jj in 0 until h && d[jj * w + ii] > 0) return jj * w + ii
            }
            return -1
        }
        val s = snap(ax, ay); val g = snap(bx, by)
        if (s < 0 || g < 0) return null
        // cost of entering a cell: 1 in open water, more near anything solid, a lot within 3 m of it
        // and a lot more in the narrow rii, which the vaporetti only take when there is no way round: like ACTV's
        // lines they keep to the wide canals and the lagoon channels
        fun cost(k: Int): Float { val c = clearM(k); return 1f + 9f / (c + 0.8f) + (if (c < 3f) 5f else 0f) + (if (c < 7.5f) 7f else 0f) }
        val gi = g % w; val gj = g / w
        val gc = FloatArray(n) { Float.MAX_VALUE }; val from = IntArray(n) { -1 }; val closed = BooleanArray(n)
        val open = PriorityQueue<Long>(1024)
        fun hc(k: Int): Float { val dx = abs(k % w - gi).toFloat(); val dy = abs(k / w - gj).toFloat(); return max(dx, dy) + 0.4142f * min(dx, dy) }
        fun push(k: Int, f: Float) { open.add((java.lang.Float.floatToIntBits(f).toLong() shl 32) or k.toLong()) }
        gc[s] = 0f; push(s, hc(s))
        var found = false
        while (open.isNotEmpty()) {
            val k = (open.poll()!! and 0xffffffffL).toInt()
            if (closed[k]) continue
            if (k == g) { found = true; break }
            closed[k] = true
            val i = k % w; val j = k / w
            for (dj in -1..1) for (di in -1..1) {
                if (di == 0 && dj == 0) continue
                val ii = i + di; val jj = j + dj
                if (ii < 0 || jj < 0 || ii >= w || jj >= h) continue
                val kk = jj * w + ii
                if (d[kk] == 0 || closed[kk]) continue
                if (di != 0 && dj != 0 && (d[j * w + ii] == 0 || d[jj * w + i] == 0)) continue
                val ng = gc[k] + (if (di != 0 && dj != 0) 1.4142f else 1f) * cost(kk)
                if (ng < gc[kk]) { gc[kk] = ng; from[kk] = k; push(kk, ng + hc(kk)) }
            }
        }
        if (!found) return null
        val cells = ArrayList<Int>(); var k = g
        while (k >= 0) { cells.add(k); if (k == s) break; k = from[k] }
        cells.reverse()
        // pull straight: a shortcut may not pass closer to an obstacle than its own ends are (nor than 10 m, where
        // the ends have more), so it never cuts the inside of a bend towards the quay
        val want = (10f / cell * 3f).toInt()
        fun sight(a: Int, b: Int): Boolean {
            val need = min(min(d[a], d[b]), want)
            val ax2 = a % w + 0.5f; val ay2 = a / w + 0.5f; val bx2 = b % w + 0.5f; val by2 = b / w + 0.5f
            val steps = (max(abs(bx2 - ax2), abs(by2 - ay2)) * 2).toInt() + 1
            for (st in 0..steps) {
                val f = st.toFloat() / steps
                val c = (ay2 + (by2 - ay2) * f).toInt() * w + (ax2 + (bx2 - ax2) * f).toInt()
                if (d[c] < need - 1) return false
            }
            return true
        }
        val keep = ArrayList<Int>(); keep.add(cells[0]); var a = 0
        while (a < cells.size - 1) {
            var b = min(cells.size - 1, a + 400)
            while (b > a + 1 && !sight(cells[a], cells[b])) b = if (b - a > 40) a + (b - a) / 2 else b - 1
            keep.add(cells[b]); a = b
        }
        val out = FloatArray(keep.size * 2)
        for ((m, c) in keep.withIndex()) { out[m * 2] = x0 + (c % w + 0.5f) * cell; out[m * 2 + 1] = y0 + (c / w + 0.5f) * cell }
        out[0] = ax; out[1] = ay; out[out.size - 2] = bx; out[out.size - 1] = by
        return out
    }

    /** distance (m, up to `max`) from a point to the nearest obstacle, probed on rings */
    fun clearance(x: Float, y: Float, max: Float = 12f): Float {
        if (!water(x, y)) return 0f
        var r = 1.5f
        while (r <= max) {
            for (k in 0 until 12) { val a = k * PI.toFloat() / 6; if (!water(x + cos(a) * r, y + sin(a) * r)) return r }
            r += 1.5f
        }
        return max
    }
}
