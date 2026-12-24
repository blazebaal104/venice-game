// Where people can really walk round a place by the water: the quay, its piers, the alleys that lead off it, between the houses. A net of small
// cells read from the map once, on a worker thread; ways through it with the corners rounded off, round whoever stands there; and for somebody
// who goes home the nearest corner behind which nobody sees them any more. Pure: core/GoAshore walks you, core/SceneExit walks the others.
package com.blazebaal.venice.core

import java.util.PriorityQueue
import kotlin.math.*

class Paving(world: WorldMap, val cx: Float, val cy: Float, val half: Float = 44f) {
    private val n = (2f * half / C).toInt() + 1; private val z = FloatArray(n * n) { Float.NaN }; private val wall = BooleanArray(n * n); /** a foot's room from every wall and from the water */ private val ok = BooleanArray(n * n)
    private fun at(x: Float, y: Float): Int { val i = ((x - cx + half) / C + 0.5f).toInt(); val j = ((y - cy + half) / C + 0.5f).toInt(); return if (i in 0 until n && j in 0 until n) j * n + i else -1 }
    private fun X(a: Int) = cx - half + (a % n) * C; private fun Y(a: Int) = cy - half + (a / n) * C
    init {
        val box = ArrayList<FloatArray>(); val poly = ArrayList<FloatArray>(); world.piers(cx, cy, box, poly, half * 1.5f); val near = BooleanArray(n * n)
        for (a in z.indices) { val x = X(a); val y = Y(a); z[a] = if (box.any { b -> val dx = x - b[0]; val dy = y - b[1]; val c = cos(b[2]); val s = sin(b[2]); abs(dx * c + dy * s) <= b[3] - 0.2f && abs(-dx * s + dy * c) <= b[4] - 0.2f } || poly.any { inside(it, x, y) }) Ground.DECK else if (world.solid(x, y) > 0.5f) Ground.QUAY else Float.NaN }
        val (t0, u0) = world.tileCoords(cx - half, cy - half); val (t1, u1) = world.tileCoords(cx + half, cy + half)
        for (ty in u0 - 1..u1 + 1) for (tx in t0 - 1..t1 + 1) { val t = world.tile(tx, ty) ?: continue
            for (b in t.buildings) { var o = 0; for (m in b.ringSizes) { val r = FloatArray(m * 2) { b.xy[o * 2 + it] + if (it % 2 == 0) t.ox else t.oy }; o += m; ring(r, near) } } }
        for (a in ok.indices) { val i = a % n; val j = a / n; if (z[a].isNaN() || near[a] || i == 0 || j == 0 || i == n - 1 || j == n - 1) continue; ok[a] = !z[a - 1].isNaN() && !z[a + 1].isNaN() && !z[a - n].isNaN() && !z[a + n].isNaN() }
    }
    private fun ring(r: FloatArray, near: BooleanArray) {
        var x0 = 9e9f; var x1 = -9e9f; var y0 = 9e9f; var y1 = -9e9f; for (i in r.indices step 2) { x0 = min(x0, r[i]); x1 = max(x1, r[i]); y0 = min(y0, r[i + 1]); y1 = max(y1, r[i + 1]) }
        val i0 = max(0, floor((x0 - 0.5f - cx + half) / C).toInt()); val i1 = min(n - 1, ceil((x1 + 0.5f - cx + half) / C).toInt()); val j0 = max(0, floor((y0 - 0.5f - cy + half) / C).toInt()); val j1 = min(n - 1, ceil((y1 + 0.5f - cy + half) / C).toInt()); if (i0 > i1 || j0 > j1) return
        val m = r.size / 2; val hit = FloatArray(m)
        // inside: a line at a time; near: along each side
        for (j in j0..j1) { val y = cy - half + j * C; var k = 0; var q = m - 1; for (p in 0 until m) { val yp = r[p * 2 + 1]; val yq = r[q * 2 + 1]; if ((yp > y) != (yq > y)) hit[k++] = r[p * 2] + (y - yp) / (yq - yp) * (r[q * 2] - r[p * 2]); q = p }
            if (k < 2) continue; java.util.Arrays.sort(hit, 0, k); for (e in 0 until k - 1 step 2) for (i in max(i0, ceil((hit[e] - cx + half) / C).toInt())..min(i1, floor((hit[e + 1] - cx + half) / C).toInt())) { wall[j * n + i] = true; near[j * n + i] = true } }
        var q = m - 1; for (p in 0 until m) { val ax = r[q * 2]; val ay = r[q * 2 + 1]; val bx = r[p * 2]; val by = r[p * 2 + 1]; q = p; val l = hypot(bx - ax, by - ay); val s = (l / 0.3f).toInt() + 1; for (e in 0..s) { val x = ax + (bx - ax) * e / s; val y = ay + (by - ay) * e / s; val a = at(x, y); if (a < 0) continue; wall[a] = true
            for (v in -1..1) for (u in -1..1) { val i = a % n + u; val j = a / n + v; if (i in 0 until n && j in 0 until n && hypot(cx - half + i * C - x, cy - half + j * C - y) < 0.45f) near[j * n + i] = true } } }
    }
    private fun inside(p: FloatArray, x: Float, y: Float): Boolean { var inn = false; var j = p.size / 2 - 1; for (i in 0 until p.size / 2) { if ((p[i * 2 + 1] > y) != (p[j * 2 + 1] > y) && x < (p[j * 2] - p[i * 2]) * (y - p[i * 2 + 1]) / (p[j * 2 + 1] - p[i * 2 + 1]) + p[i * 2]) inn = !inn; j = i }; return inn }

    /** the floor there, NaN: water */ fun height(x: Float, y: Float): Float { val a = at(x, y); return if (a < 0) Float.NaN else z[a] }
    /** room for somebody to stand */ fun free(x: Float, y: Float): Boolean { val a = at(x, y); return a >= 0 && ok[a] }
    /** houses between the two */ fun hidden(x: Float, y: Float, ex: Float, ey: Float): Boolean { val d = hypot(x - ex, y - ey); val s = (d / (C * 0.7f)).toInt() + 1; var k = 0; for (i in 0..s) { val a = at(ex + (x - ex) * i / s, ey + (y - ey) * i / s); if (a >= 0 && wall[a]) { if (++k >= 3) return true } else k = 0 }; return false }
    private fun line(ax: Float, ay: Float, bx: Float, by: Float, others: List<FloatArray>, room: Float): Boolean { val d = hypot(bx - ax, by - ay); val s = (d / 0.18f).toInt() + 1; for (i in 0..s) { val x = ax + (bx - ax) * i / s; val y = ay + (by - ay) * i / s; val a = at(x, y); if (a < 0 || !ok[a] || others.any { hypot(it[0] - x, it[1] - y) < r(it, room) && hypot(it[0] - ax, it[1] - ay) > 0.3f }) return false }; return true }
    private fun start(x: Float, y: Float): Int { val a = at(x, y); if (a >= 0 && ok[a]) return a; var b = -1; var bd = 1.6f; val r = (1.6f / C).toInt() + 1; if (a < 0) return -1; for (v in -r..r) for (u in -r..r) { val i = a % n + u; val j = a / n + v; if (i !in 0 until n || j !in 0 until n) continue; val q = j * n + i; val d = hypot(X(q) - x, Y(q) - y); if (ok[q] && d < bd) { bd = d; b = q } }; return b }

    /** the search from ([x], [y]) until [done] says so; the cells of the way, null: none */
    private fun search(x: Float, y: Float, others: List<FloatArray>, far: Float, room: Float, guess: (Int) -> Float, done: (Int, Float) -> Boolean): IntArray? {
        val s = start(x, y); if (s < 0) return null; val cost = FloatArray(n * n) { 9e9f }; val from = IntArray(n * n) { -1 }; val open = PriorityQueue<Pair<Float, Int>>(256, compareBy { it.first }); cost[s] = 0f; open.add(guess(s) to s)
        while (open.isNotEmpty()) { val (f, a) = open.poll()!!; val g = cost[a]; if (f > g + guess(a) + 1e-3f) continue; if (g > far) return null
            if (done(a, g)) { val l = ArrayList<Int>(); var q = a; while (q >= 0) { l.add(q); q = from[q] }; l.reverse(); return l.toIntArray() }
            for ((u, v) in DIRS) { val b = a + v * n + u; if (b !in ok.indices || !ok[b]) continue; if (u != 0 && v != 0 && (!ok[a + u] || !ok[a + v * n])) continue; val bx = X(b); val by = Y(b); if (others.any { hypot(it[0] - bx, it[1] - by) < r(it, room) && hypot(it[0] - x, it[1] - y) > 0.3f }) continue
                // not along the very edge when there is a choice
                var tight = 0; for ((p, q) in DIRS) if (b + q * n * 2 + p * 2 in ok.indices && !ok[b + q * n * 2 + p * 2]) tight++; val c = g + C * (if (u != 0 && v != 0) 1.414f else 1f) * (1f + 0.05f * tight); if (c < cost[b] - 1e-4f) { cost[b] = c; from[b] = a; open.add(c + guess(b) to b) } } }
        return null
    }
    /** how much room this one wants: less if one is to stop right by them */ private fun r(o: FloatArray, room: Float) = if (o.size > 2) o[2] else room
    /** its corners only */
    private fun pull(x: Float, y: Float, w: IntArray, endX: Float, endY: Float, others: List<FloatArray>, room: Float = ROOM): List<FloatArray> {
        val l = ArrayList<FloatArray>(); var px = x; var py = y; var i = 0
        while (i < w.size - 1) { var j = w.size - 1; while (j > i + 1 && !line(px, py, X(w[j]), Y(w[j]), others, room)) j--; px = X(w[j]); py = Y(w[j]); l.add(floatArrayOf(px, py, z[w[j]])); i = j }
        if (!endX.isNaN()) { if (l.isEmpty()) l.add(floatArrayOf(endX, endY, height(endX, endY))) else l[l.size - 1] = floatArrayOf(endX, endY, height(endX, endY).let { if (it.isNaN()) l.last()[2] else it }) }; return l
    }
    /** from ([x], [y]) to ([tx], [ty]), points x y z without the first; [others]: who stands about: round them, closer by if it must be; null: no way. [short]: then as near as one gets */
    fun way(x: Float, y: Float, tx: Float, ty: Float, others: List<FloatArray> = emptyList(), short: Boolean = false): List<FloatArray>? {
        val e = start(tx, ty); if (e < 0) return null; val gx = X(e); val gy = Y(e)
        for (room in floatArrayOf(ROOM, 0.5f)) { var top = hypot(x - gx, y - gy) - 0.5f; var best = -1; val o = others.map { val d = hypot(it[0] - tx, it[1] - ty); if (d > room + 0.1f) it else floatArrayOf(it[0], it[1], min(room, d - 0.12f)) }.filter { it.size < 3 || it[2] > 0.1f }
            search(x, y, o, 220f, room, { hypot(X(it) - gx, Y(it) - gy) }) { a, _ -> val d = hypot(X(a) - gx, Y(a) - gy); if (d < top) { top = d; best = a }; a == e }?.let { return pull(x, y, it, tx, ty, o, room) }
            if (room < ROOM && short && best >= 0) return search(x, y, o, 220f, room, { 0f }) { a, _ -> a == best }?.let { pull(x, y, it, Float.NaN, 0f, o, room) } }
        return null
    }
    /** home: to the nearest place that none of [eyes] sees, at least [least] m of way; else as far off as one can get. The second: is it out of sight */
    fun leave(x: Float, y: Float, eyes: List<FloatArray>, others: List<FloatArray> = emptyList(), least: Float = 5f): Pair<List<FloatArray>, Boolean>? {
        fun gone(a: Int): Boolean { val px = X(a); val py = Y(a); return eyes.all { hidden(px, py, it[0], it[1]) } }
        search(x, y, others, 150f, 0.5f, { 0f }) { a, g -> g > least && gone(a) }?.let { return pull(x, y, it, Float.NaN, 0f, others, 0.5f) to true }
        var top = 0f; var best = -1; search(x, y, others, 150f, 0.5f, { 0f }) { a, g -> val d = eyes.minOfOrNull { hypot(X(a) - it[0], Y(a) - it[1]) } ?: g; if (d > top) { top = d; best = a }; false }; if (best < 0) return null
        val e = best; return search(x, y, others, 300f, 0.5f, { 0f }) { a, _ -> a == e }?.let { pull(x, y, it, Float.NaN, 0f, others, 0.5f) to false }
    }
    companion object { const val C = 0.4f; /** how near one walks past somebody */ const val ROOM = 0.62f; private val DIRS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1) }
}
