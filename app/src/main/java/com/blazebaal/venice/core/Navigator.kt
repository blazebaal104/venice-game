// Water routing for the vaporetti: finds a path that stays in water with some clearance from the quays, so a boat
// moving between two positions follows the canals instead of cutting across land. Straight line when it is clear,
// otherwise A* on a 3 m grid around the two points, then the path is pulled tight (line-of-sight smoothing).
// Thread-safe; meant to run on a background thread.
package com.blazebaal.venice.core

import java.util.PriorityQueue
import kotlin.math.*

class Navigator(private val world: WorldMap) {
    companion object { const val PIER_INFL = 1.4f }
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

    /** Polyline (x0, y0, x1, y1, ...) from a to b through water. Falls back to the straight line. */
    fun path(ax: Float, ay: Float, bx: Float, by: Float): FloatArray {
        if (clearLine(ax, ay, bx, by)) return floatArrayOf(ax, ay, bx, by)
        val key = (((ax / 6).roundToInt().toLong() and 0xffff) shl 48) or (((ay / 6).roundToInt().toLong() and 0xffff) shl 32) or
            (((bx / 6).roundToInt().toLong() and 0xffff) shl 16) or ((by / 6).roundToInt().toLong() and 0xffff)
        synchronized(cache) { cache[key]?.let { p -> return floatArrayOf(ax, ay) + p.copyOfRange(2, p.size - 2) + floatArrayOf(bx, by) } }
        // long lagoon legs don't fit a 3 m grid: coarser grids before giving up on a water route
        // a rio so lined with landing stages that nothing fits: the same search ignoring them, before a straight line
        val p = search(ax, ay, bx, by) ?: try { ignorePiers.set(true); search(ax, ay, bx, by) } finally { ignorePiers.set(false) } ?: return floatArrayOf(ax, ay, bx, by)
        synchronized(cache) { cache[key] = p }
        return p
    }

    private fun search(ax: Float, ay: Float, bx: Float, by: Float): FloatArray? =
        astar(ax, ay, bx, by, 3f, 150f) ?: astar(ax, ay, bx, by, 6f, 600f)?.let { refine(it) } ?: astar(ax, ay, bx, by, 12f, 1500f)?.let { refine(it) } ?: astar(ax, ay, bx, by, 20f, 3500f)?.let { refine(it) }

    /** a route found on a coarse grid can cut a corner across a quay: every stretch that isn't clear water is
     *  routed again on the fine grid between its ends */
    private fun refine(p: FloatArray): FloatArray {
        val out = ArrayList<Float>(); out.add(p[0]); out.add(p[1])
        for (i in 0 until p.size / 2 - 1) {
            val ax = p[i * 2]; val ay = p[i * 2 + 1]; val bx = p[i * 2 + 2]; val by = p[i * 2 + 3]
            if (!clearLine(ax, ay, bx, by, 1.5f)) {
                val sub = astar(ax, ay, bx, by, 3f, 90f) ?: astar(ax, ay, bx, by, 3f, 250f)
                if (sub != null) for (k in 1 until sub.size / 2 - 1) { out.add(sub[k * 2]); out.add(sub[k * 2 + 1]) }
            }
            out.add(bx); out.add(by)
        }
        return out.toFloatArray()
    }

    private fun astar(ax: Float, ay: Float, bx: Float, by: Float, cell: Float, margin: Float): FloatArray? {
        val x0 = min(ax, bx) - margin; val y0 = min(ay, by) - margin
        val w = ((abs(bx - ax) + 2 * margin) / cell).toInt() + 1; val h = ((abs(by - ay) + 2 * margin) / cell).toInt() + 1
        if (w.toLong() * h > 1_200_000L) return null
        val state = ByteArray(w * h)       // 0 unknown, 1 free, 2 blocked
        fun ok(i: Int, j: Int): Boolean {
            if (i < 0 || j < 0 || i >= w || j >= h) return false
            val k = j * w + i
            if (state[k] == 0.toByte()) state[k] = if (free(x0 + (i + 0.5f) * cell, y0 + (j + 0.5f) * cell, 2.5f)) 1 else 2
            return state[k] == 1.toByte()
        }
        fun snap(x: Float, y: Float): Int {
            val ci = ((x - x0) / cell).toInt(); val cj = ((y - y0) / cell).toInt()
            for (r in 0..12) for (dj in -r..r) for (di in -r..r) { if (max(abs(di), abs(dj)) != r) continue; if (ok(ci + di, cj + dj)) return (cj + dj) * w + ci + di }
            return -1
        }
        val s = snap(ax, ay); val g = snap(bx, by)
        if (s < 0 || g < 0) return null
        val gi = g % w; val gj = g / w
        val cost = FloatArray(w * h) { Float.MAX_VALUE }; val from = IntArray(w * h) { -1 }
        val open = PriorityQueue<Long>(1024)
        fun hcost(k: Int): Float { val dx = abs(k % w - gi).toFloat(); val dy = abs(k / w - gj).toFloat(); return (dx + dy) + (1.4142f - 2f) * min(dx, dy) }
        fun push(k: Int, f: Float) { open.add((java.lang.Float.floatToIntBits(f).toLong() shl 32) or k.toLong()) }
        cost[s] = 0f; push(s, hcost(s))
        var found = false; var steps = 0
        while (open.isNotEmpty()) {
            val top = open.poll()!!; val k = (top and 0xffffffffL).toInt()
            if (k == g) { found = true; break }
            if (++steps > 600_000) break
            val i = k % w; val j = k / w
            for (dj in -1..1) for (di in -1..1) {
                if (di == 0 && dj == 0) continue
                val ni = i + di; val nj = j + dj
                if (!ok(ni, nj)) continue
                if (di != 0 && dj != 0 && (!ok(i + di, j) || !ok(i, j + dj))) continue
                val nk = nj * w + ni
                val nc = cost[k] + if (di != 0 && dj != 0) 1.4142f else 1f
                if (nc < cost[nk]) { cost[nk] = nc; from[nk] = k; push(nk, nc + hcost(nk)) }
            }
        }
        if (!found) return null
        // back-track, then pull the path tight
        val pts = ArrayList<Float>()
        var k = g
        while (k >= 0) { pts.add(x0 + (k % w + 0.5f) * cell); pts.add(y0 + (k / w + 0.5f) * cell); if (k == s) break; k = from[k] }
        val raw = ArrayList<FloatArray>()
        raw.add(floatArrayOf(ax, ay))
        for (q in pts.size / 2 - 1 downTo 0) raw.add(floatArrayOf(pts[q * 2], pts[q * 2 + 1]))
        raw.add(floatArrayOf(bx, by))
        val out = ArrayList<FloatArray>(); out.add(raw[0])
        var a = 0
        while (a < raw.size - 1) {
            var b = raw.size - 1
            while (b > a + 1 && !clearLine(raw[a][0], raw[a][1], raw[b][0], raw[b][1], 2.0f)) b--
            out.add(raw[b]); a = b
        }
        val f = FloatArray(out.size * 2); for ((i, p) in out.withIndex()) { f[i * 2] = p[0]; f[i * 2 + 1] = p[1] }
        return f
    }
}
