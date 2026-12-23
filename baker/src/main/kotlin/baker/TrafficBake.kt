package baker

import com.blazebaal.venice.core.*
import java.io.DataOutputStream
import java.io.File
import java.util.Random
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.*
import kotlin.math.hypot

/** The water a boat may use, as the game has it: the map with its hand edits, the barene, piers, pontoons, bridges, landmarks and moored boats. */
class Waters(val assets: File) {
    val world = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16))); val catalog = BoatCatalog(File(assets, "boats/catalog.txt").readLines())
    /** oriented boxes: x, y, rotation, half length, half width */ private val grid = HashMap<Long, ArrayList<FloatArray>>(); private val tied = FleetBake.moored(catalog)
    val lines: List<String>; val stops: StopLayout.Result
    private fun key(i: Int, j: Int) = (i.toLong() shl 32) xor (j.toLong() and 0xffffffffL)
    private fun put(o: FloatArray) { val r = hypot(o[3], o[4]); for (i in floor((o[0] - r) / 64f).toInt()..floor((o[0] + r) / 64f).toInt()) for (j in floor((o[1] - r) / 64f).toInt()..floor((o[1] + r) / 64f).toInt()) grid.getOrPut(key(i, j)) { ArrayList() }.add(o) }
    private val seen = HashSet<Long>()
    init {
        val edits = File(assets, "map_edits.txt").takeIf { it.isFile }?.let { MapEdits.parse(it.readText()) } ?: MapEdits(); world.edits = edits
        lines = edits.stopLines(File(assets, "landmarks/actv.txt").readLines()); stops = StopLayout.build(lines, world)
        fun mesh(dir: String, name: String) = File(assets, "$dir/$name.mesh").takeIf { it.isFile }?.inputStream()?.let { FleetBake.readMesh(it) }
        val bridges = FleetBake.bridgeBlocks(File(assets, "bridges/bridges.txt").readLines(), { mesh("bridges", it) }, world).toMutableList(); ArsenaleGateCollision.blocks(bridges)
        Fuel.loadConfig { File(assets, "fuel/$it").readText() }
        Obstacles.stops = stops.boxes + Pescheria.box(); Obstacles.bridges = bridges
        Obstacles.landmarkBridges = FleetBake.westHeroBlocks(File(assets, "landmarks/west_blocks.txt").readLines()) + FleetBake.landmarkBridgeBlocks(File(assets, "landmarks/landmarks.txt").readLines(), { mesh("landmarks", it) }, world) +
            Dealer.blocks() + Station.blocks() + Workshop.SITES.flatMap { it.blocks() } + Fuel.stations.flatMap { it.blocks() }
        for (o in Obstacles.stops + Obstacles.bridges + Obstacles.landmarkBridges + (Station.moored(catalog, false) + Station.moored(catalog, true)).map { val v = catalog.variants[it[3].toInt()]; floatArrayOf(it[0], it[1], it[2], v.len / 2, v.beam / 2) }) put(o)
    }
    /** the moored boats of the tiles round here, read once */
    private fun fetch(x: Float, y: Float) { val (tx, ty) = world.tileCoords(x, y); synchronized(seen) { for (i in tx - 1..tx + 1) for (j in ty - 1..ty + 1) if (seen.add(key(i, j))) world.tile(i, j)?.let { t -> for (b in tied(t)) put(b) } } }
    private fun free(x: Float, y: Float): Boolean {
        if (world.solid(x, y) > 0.4f || world.marsh(x, y) > 0.4f) return false
        for (o in synchronized(seen) { grid[key(floor(x / 64f).toInt(), floor(y / 64f).toInt())]?.toTypedArray() } ?: emptyArray()) { val c = cos(o[2]); val s = sin(o[2]); val dx = x - o[0]; val dy = y - o[1]; if (abs(dx * c + dy * s) < o[3] && abs(-dx * s + dy * c) < o[4]) return false }
        val (tx, ty) = world.tileCoords(x, y); world.tilePiers(tx, ty)?.let { (b, p) -> for (o in b) { val c = cos(o[2]); val s = sin(o[2]); val dx = x - o[0]; val dy = y - o[1]; if (abs(dx * c + dy * s) < o[3] && abs(-dx * s + dy * c) < o[4]) return false }; for (q in p) if (q.size >= 6 && inside(q, x, y)) return false }
        return true
    }
    private fun inside(p: FloatArray, x: Float, y: Float): Boolean { var r = false; var j = p.size / 2 - 1; for (i in 0 until p.size / 2) { if ((p[i * 2 + 1] > y) != (p[j * 2 + 1] > y) && x < (p[j * 2] - p[i * 2]) * (y - p[i * 2 + 1]) / (p[j * 2 + 1] - p[i * 2 + 1] + 1e-9f) + p[i * 2]) r = !r; j = i }; return r }
    // ---- how far the nearest thing is, metre by metre, worked out a square at a time
    private val N = 128; private val M = 34; private val far = java.util.concurrent.ConcurrentHashMap<Long, ByteArray>()
    private fun square(i: Int, j: Int) = far.getOrPut(key(i, j)) {
        val n = N + 2 * M; val x0 = i * N - M; val y0 = j * N - M; for (a in 0..2) for (b in 0..2) fetch(x0 + n * a / 2f, y0 + n * b / 2f)
        val inf = 1e6f; val g = FloatArray(n * n) { k -> if (free(x0 + k % n + 0.5f, y0 + k / n + 0.5f)) inf else 0f }; val f = FloatArray(n); val d = FloatArray(n); val v = IntArray(n); val z = FloatArray(n + 1)
        // (Felzenszwalb's exact distance transform, rows then columns)
        fun line() { var k = 0; v[0] = 0; z[0] = -inf; z[1] = inf; for (q in 1 until n) { var s: Float; while (true) { s = ((f[q] + q * q) - (f[v[k]] + v[k] * v[k])) / (2 * q - 2 * v[k]); if (s <= z[k] && k > 0) k-- else break }; if (s <= z[k]) { v[0] = q; z[0] = -inf; z[1] = inf; k = 0 } else { k++; v[k] = q; z[k] = s; z[k + 1] = inf } }; k = 0; for (q in 0 until n) { while (z[k + 1] < q) k++; d[q] = (q - v[k]) * (q - v[k]).toFloat() + f[v[k]] } }
        for (r in 0 until n) { for (q in 0 until n) f[q] = g[r * n + q]; line(); for (q in 0 until n) g[r * n + q] = d[q] }; for (q in 0 until n) { for (r in 0 until n) f[r] = g[r * n + q]; line(); for (r in 0 until n) g[r * n + q] = d[r] }
        ByteArray(N * N) { k -> (sqrt(g[(k / N + M) * n + k % N + M]) * 4f).toInt().coerceAtMost(127).toByte() }
    }
    /** a boat that lies there from now on (its berth) */
    fun moor(o: FloatArray) { synchronized(seen) { put(o) }; val i = floor(o[0] / N).toInt(); val j = floor(o[1] / N).toInt(); for (a in -1..1) for (b in -1..1) far.remove(key(i + a, j + b)) }
    /** metres of free water all round (x, y), up to 31 (to the metre) */
    fun room(x: Float, y: Float): Float { val i = floor(x / N).toInt(); val j = floor(y / N).toInt(); return max(0f, square(i, j)[(floor(y).toInt() - j * N) * N + floor(x).toInt() - i * N] / 4f - 0.5f) }
    /** free water from (x, y) along (ux, uy) up to [most] */
    fun ray(x: Float, y: Float, ux: Float, uy: Float, most: Float): Float { var d = 0f; while (d < most) { val r = room(x + ux * d, y + uy * d); if (r < 0.6f) return d; d += max(0.6f, r * 0.9f) }; return most }
    /** least water beside a hull lying at (x, y, h) */
    fun hull(x: Float, y: Float, h: Float, l: Float, b: Float): Float { val p = max(0f, l - b); var m = 99f; val n = max(1, ceil(p / 1.5f).toInt()); for (k in -n..n) m = min(m, room(x + cos(h) * p * k / n, y + sin(h) * p * k / n) - b); return m }
}

/** Makes the city's traffic (core/Traffic): boats sail loops from their berth through the city and back on the real water, and each is given the
 *  minute at which it meets nobody. Run again whenever the water changes (LogicTests "traffic" says so). args: assets dir, output file, [how many], [how many misses to tell about], [a timetable to go on from] */
object TrafficBake {
    const val VERSION = 1; const val STEP = 0.1f
    class Track(val variant: BoatCatalog.Variant, val hx: Float, val hy: Float, val hh: Float, val s: ArrayList<FloatArray>, val speeder: Boolean)   // s: x y h v left right, every STEP
    val why = java.util.concurrent.ConcurrentHashMap<String, Int>(); @Volatile var dbg = 0
    private val PERIODS = intArrayOf(240, 300, 360, 400, 450, 600, 720, 900, 1200, 1800)

    fun smooth(r: FloatArray): FloatArray { var p = r; repeat(2) { val n = p.size / 2; if (n < 3) return p; val o = ArrayList<Float>(); o.add(p[0]); o.add(p[1]); for (i in 0 until n - 1) { val ax = p[i * 2]; val ay = p[i * 2 + 1]; val bx = p[i * 2 + 2]; val by = p[i * 2 + 3]; o.add(ax * .75f + bx * .25f); o.add(ay * .75f + by * .25f); o.add(ax * .25f + bx * .75f); o.add(ay * .25f + by * .75f) }; o.add(p[p.size - 2]); o.add(p[p.size - 1]); p = o.toFloatArray() }; return p }
    private fun wrap(a: Float) = Traffic.wrap(a)
    private fun pace(v: BoatCatalog.Variant, w: Float, style: Int, own: Float, flat: Boolean): Float {
        val sp = NpcBoats.SPEED[v.base]!!; if (v.propulsion == "row" && v.hp <= 0f) return 1.25f * own
        val lag = if (flat) sp.lagoon else sp.lagoon * .55f + sp.canal * .45f; val rio = if (style == 2) 1.9f else 1.6f; val canal = sp.canal * (if (style == 0) .85f else if (style == 2) 1.5f else 1f)
        return own * when { w < 14f -> rio; w < 24f -> rio + (canal - rio) * (w - 14f) / 10f; w < 62f -> canal; w < 90f -> canal + (lag - canal) * (w - 62f) / 28f; else -> lag }
    }

    /** sails [route] (first and last point the berth, lying along [h]) as a careful boatman: to the right in the canals, slow in the rii and in the bends. Null where it doesn't fit */
    fun sail(w: Waters, v: BoatCatalog.Variant, route: FloatArray, h: Float, rnd: Random, keep: Float): Track? {
        val hl = v.len / 2; val hb = v.beam / 2; val style = rnd.nextFloat().let { if (it < .25f) 0 else if (it < .75f) 1 else 2 }; val own = .93f + .12f * rnd.nextFloat(); val flat = rnd.nextFloat() < .7f; val side = .12f + .2f * rnd.nextFloat()
        // the way, every 3 metres: how wide the water is, how fast one may go there
        val px = ArrayList<Float>(); val py = ArrayList<Float>(); run { var cx = route[0]; var cy = route[1]; px.add(cx); py.add(cy); for (i in 1 until route.size / 2) { while (true) { val dx = route[i * 2] - cx; val dy = route[i * 2 + 1] - cy; val d = hypot(dx, dy); if (d < 3f) break; cx += dx / d * 3f; cy += dy / d * 3f; px.add(cx); py.add(cy) } } }
        val n = px.size; if (n < 40) return null
        val dir = FloatArray(n) { i -> val a = max(0, i - 2); val b = min(n - 1, i + 2); atan2(py[b] - py[a], px[b] - px[a]) }
        val wl = FloatArray(n) { w.ray(px[it], py[it], -sin(dir[it]), cos(dir[it]), 60f) }; val wr = FloatArray(n) { w.ray(px[it], py[it], sin(dir[it]), -cos(dir[it]), 60f) }
        val lane = FloatArray(n) { i -> val a = wl[i]; val b = wr[i]; val t = a + b; val c = (b - a) / 2f; val q = if (t < 13f) c else if (t < 48f) c + min(t * side, 7f) else 4f + side * 30f; q.coerceIn(min(0f, -a + hb + 1.6f), max(0f, b - hb - 1.6f)) * keep }
        // out from the berth and in to it on the line itself
        for (i in 0 until n) { val e = min(i, n - 1 - i) * 3f; lane[i] *= ((e - 24f) / 30f).coerceIn(0f, 1f) }
        repeat(6) { for (i in 1 until n) lane[i] = lane[i].coerceIn(lane[i - 1] - .45f, lane[i - 1] + .45f); for (i in n - 2 downTo 0) lane[i] = lane[i].coerceIn(lane[i + 1] - .45f, lane[i + 1] + .45f) }
        for (i in 0 until n) { px[i] = px[i] + sin(dir[i]) * lane[i]; py[i] = py[i] - cos(dir[i]) * lane[i] }
        // off the corners and the poles: a step away from whatever is near, then the kinks out, again and again. Where the hull still touches
        // (it cuts the corner, or swings its stern out) that stretch is moved off further, and it sails once more
        val more = FloatArray(n); var goes = 0
        while (true) {
        repeat(if (goes == 0) 14 else 6) { for (i in 4 until n - 4) { val need = hb + 1.7f + more[i] - w.room(px[i], py[i]); if (need > 0f) { val gx = w.room(px[i] + 1.5f, py[i]) - w.room(px[i] - 1.5f, py[i]); val gy = w.room(px[i], py[i] + 1.5f) - w.room(px[i], py[i] - 1.5f); val g = hypot(gx, gy); if (g > .2f) { val m = min(.6f, need); px[i] = px[i] + gx / g * m; py[i] = py[i] + gy / g * m } } }
            for (i in 4 until n - 4) { px[i] = px[i] * .6f + (px[i - 1] + px[i + 1]) * .2f; py[i] = py[i] * .6f + (py[i - 1] + py[i + 1]) * .2f } }
        val top = FloatArray(n) { i -> var m = 200f; for (k in max(0, i - 3)..min(n - 1, i + 3)) m = min(m, wl[k] + wr[k]); val b = max(0, i - 4); val e = min(n - 1, i + 4); val turn = abs(wrap(dir[e] - dir[b])); val r = (e - b) * 3f / max(turn, 1e-3f); min(pace(v, m, style, own, flat), max(1.1f, sqrt(.9f * r))) }
        top[n - 1] = .25f; for (i in n - 2 downTo 0) top[i] = min(top[i], sqrt(top[i + 1] * top[i + 1] + 2f * .45f * 3f))
        var est = 0f; for (q in 0 until n) est += 3f / max(top[q], .5f); if (est > 1600f) { why.merge("would take too long", 1, Int::plus); return null }
        val out = ArrayList<FloatArray>(); var x = route[0]; var y = route[1]; var a = h; var sp = 0f; var yaw = 0f; var i = 0; val ex = route[route.size - 2]; val ey = route[route.size - 1]; var left = 0f
        val maxYaw0 = (1.0f - v.len * .055f).coerceIn(.22f, .8f); val yacc = 1.6f
        while (true) {
            var bd = hypot(px[i] - x, py[i] - y); for (z in i + 1..min(n - 1, i + 9)) { val e = hypot(px[z] - x, py[z] - y); if (e <= bd + .01f) { bd = e; i = z } }; if (bd > 32f) { why.merge("lost its way", 1, Int::plus); if (dbg-- > 0) println("LOST %s at point $i of $n after %.0f s, %.1f m/s, off %.1f, heading %.2f, way %.2f %.2f %.2f %.2f, top %.1f lanes %.1f %.1f".format(v.model, out.size * STEP, sp, bd, a, dir[max(0, i - 3)], dir[i], dir[min(n - 1, i + 3)], dir[min(n - 1, i + 6)], top[i], lane[i], lane[min(n - 1, i + 6)])); return null }
            left = (n - 1 - i) * 3f
            val look = (2.1f * sp + v.len * .75f).coerceIn(7f, 60f); val k = min(n - 1, i + (look / 3f).roundToInt()); var tx = px[k]; var ty = py[k]; if (k == n - 1) { val m = look - left; tx = ex + cos(h) * max(1f, m); ty = ey + sin(h) * max(1f, m) }
            val err = wrap(atan2(ty - y, tx - x) - a); val d = max(4f, hypot(tx - x, ty - y)); val my = maxYaw0 * (.3f + .7f * min(1f, sp / 2.5f)) / (1f + sp / 12f)
            val want = (2f * max(sp, .6f) * (if (abs(err) > 1.5f) sign(err) else sin(err)) / d).coerceIn(-my, my); yaw += (want - yaw).coerceIn(-yacc * STEP, yacc * STEP); a = wrap(a + yaw * STEP)
            val e2 = (ex - x) * cos(h) + (ey - y) * sin(h); var vw = min(top[i], top[min(n - 1, i + 1)]); if (abs(err) > .5f) vw = min(vw, 1.5f); if (left < 25f) vw = min(vw, sqrt(max(0f, 2f * .4f * e2)) + .05f)
            sp += (vw - sp).coerceIn(-1.1f * STEP, (.45f + NpcBoats.top(v.base) * .05f) * STEP); x += cos(a) * sp * STEP; y += sin(a) * sp * STEP
            out.add(floatArrayOf(x, y, a, sp, 0f, 0f))
            if (left < 14f && e2 < .12f) break; if (i >= n - 2 && e2 < -1f) break; if (out.size > 17500) { why.merge("too long", 1, Int::plus); return null }
        }
        // home exactly: what is left over is spread over the last stretch
        val dx = ex - x; val dy = ey - y; val da = wrap(h - a); if (hypot(dx, dy) > 2.6f || abs(da) > .34f) { why.merge("home off by " + (if (hypot(dx, dy) > 2.6f) "metres" else "degrees"), 1, Int::plus); return null }
        val m = min(out.size - 1, (38f / STEP).toInt()); for (q in 0..m) { val k = q.toFloat() / m; val f = k * k * (3 - 2 * k); val o = out[out.size - 1 - m + q]; o[0] += dx * f; o[1] += dy * f; o[2] = wrap(o[2] + da * f) }; for (q in max(1, out.size - 1 - m) until out.size - 1) out[q][3] = hypot(out[q + 1][0] - out[q - 1][0], out[q + 1][1] - out[q - 1][1]) / (2 * STEP); out.last()[3] = 0f
        var hit = -1; for ((q, o) in out.withIndex()) if (q % 3 == 0) { val near = min(q, out.size - 1 - q) * STEP < 14f; if (w.hull(o[0], o[1], o[2], hl, hb) < (if (near) -.3f else .15f)) { hit = q; break } }
        if (hit >= 0) { val o = out[hit]
            if (goes++ < 9) { var any = false; for (q in 4 until n - 4) if (hypot(px[q] - o[0], py[q] - o[1]) < hl + 9f) { more[q] += .7f; any = true }; if (any) continue }
            why.merge(if (min(hit, out.size - 1 - hit) * STEP < 14f) "touches near the berth" else "touches, lane $keep", 1, Int::plus); if (keep < 1f && dbg-- > 0) println("touch at %.0f %.0f, %.0f s of %.0f, room %.1f, %s %.1f x %.1f, water %.0f".format(o[0], o[1], hit * STEP, out.size * STEP, w.hull(o[0], o[1], o[2], hl, hb), v.model, v.len, v.beam, w.ray(o[0], o[1], -sin(o[2]), cos(o[2]), 40f) + w.ray(o[0], o[1], sin(o[2]), -cos(o[2]), 40f))); return null }
        // the water beside the hull, for whoever has to move over
        for (q in out.indices step 4) { val o = out[q]; var l = 25f; var r = 25f; for (e in -1..1) { val cx = o[0] + cos(o[2]) * hl * e; val cy = o[1] + sin(o[2]) * hl * e; l = min(l, w.ray(cx, cy, -sin(o[2]), cos(o[2]), 25f)); r = min(r, w.ray(cx, cy, sin(o[2]), -cos(o[2]), 25f)) }; for (z in q until min(out.size, q + 4)) { out[z][4] = l; out[z][5] = r } }
        return Track(v, route[0], route[1], h, out, style == 2)
        }
    }

    /** the track as few knots as it takes to be within a hand's breadth of it */
    fun knots(k: Track, period: Int, dwell: Float, phase: Float, rank: Float): Traffic.Loop {
        val s = k.s; val pick = ArrayList<Int>(); pick.add(-1); val home = floatArrayOf(k.hx, k.hy, k.hh, 0f, s[0][4], s[0][5]); fun at(i: Int) = if (i < 0) home else s[i]
        fun ok(a: Int, b: Int): Boolean { val p = at(a); val q = at(b); val T = (b - a) * STEP; for (i in a + 1 until b step max(1, (b - a) / 7)) { val f = (i - a) * STEP / T; val f2 = f * f; val f3 = f2 * f; val h0 = 2 * f3 - 3 * f2 + 1; val h1 = (f3 - 2 * f2 + f) * T; val h2 = -2 * f3 + 3 * f2; val h3 = (f3 - f2) * T
            val x = h0 * p[0] + h1 * p[3] * cos(p[2]) + h2 * q[0] + h3 * q[3] * cos(q[2]); val y = h0 * p[1] + h1 * p[3] * sin(p[2]) + h2 * q[1] + h3 * q[3] * sin(q[2]); val o = s[i]; if (hypot(x - o[0], y - o[1]) > .12f || abs(wrap(p[2] + wrap(q[2] - p[2]) * f - o[2])) > .045f) return false }; return true }
        var i = -1; while (i < s.size - 1) { var step = 160; while (step > 1 && (i + step > s.size - 1 || !ok(i, i + step))) step = if (step > 20) step - 10 else step - 2; val j = min(s.size - 1, i + max(1, step)); pick.add(j); i = j }
        val n = pick.size; fun least(q: Int, c: Int): Float { val a = max(0, pick[max(0, q - 1)]); val b = pick[min(n - 1, q + 1)]; var m = 25f; for (z in a..max(a, b)) m = min(m, s[min(z, s.size - 1)][c]); return m }
        return Traffic.Loop(k.variant.id, period, dwell, phase, rank, k.speeder, FloatArray(n) { (pick[it] + 1) * STEP }, FloatArray(n) { at(pick[it])[0] }, FloatArray(n) { at(pick[it])[1] }, FloatArray(n) { at(pick[it])[2] }, FloatArray(n) { at(pick[it])[3] }, FloatArray(n) { least(it, 4) }, FloatArray(n) { least(it, 5) })
    }

    /** the whole hour of a boat in quarter seconds: x, y, heading */
    class Hour(val l: Traffic.Loop, val hl: Float, val hb: Float, tr: Traffic) { val n = l.period * 4; val x = FloatArray(n); val y = FloatArray(n); val h = FloatArray(n); val v = FloatArray(n)
        init { val p = Traffic.Pose(); val q = Traffic.Loop(l.variant, l.period, l.dwell, 0f, -1f, l.speeder, l.t, l.x, l.y, l.h, l.v, l.left, l.right); for (i in 0 until n) { tr.pose(q, i * 250.0, 0.0, 0f, p); x[i] = p.x; y[i] = p.y; h[i] = p.h; v[i] = p.v } } }
    /** what two boats keep between them: more the faster they pass */
    fun need(va: Float, vb: Float) = .9f + .07f * (va + vb)
    /** the first quarter second at which [a], [shift] quarters later, and [b] come too close, or -1 */
    fun meet(a: Hour, shift: Int, b: Hour): Int {
        val reach = a.hl + b.hl + 6f; val all = Traffic.HOUR * 4; val lcm = run { var g = a.n; var z = b.n; while (z != 0) { val t = g % z; g = z; z = t }; min(all, a.n / g * b.n) }; var i = 0
        while (i < lcm) { val p = Math.floorMod(i - shift, a.n); val q = i % b.n; val dx = a.x[p] - b.x[q]; val dy = a.y[p] - b.y[q]; val d = hypot(dx, dy); if (d > reach) { i += max(1, ((d - reach) / 9f).toInt()); continue }
            if (Traffic.gap(a.x[p], a.y[p], a.h[p], a.hl, a.hb, b.x[q], b.y[q], b.h[q], b.hl, b.hb) < need(a.v[p], b.v[q])) return i; i++ }
        return -1
    }

    @JvmStatic fun main(args: Array<String>) {
        val w = Waters(File(args[0])); val want = args.getOrNull(2)?.toInt() ?: 420; val t0 = System.currentTimeMillis(); val places = Destinations.build(Places.named(w.world.map.lat0, w.world.map.lon0), w.lines)
        val points = CallPoint.parse(File(w.assets, "taxi_points.txt").readLines()); val keepOff = ArrayList<FloatArray>()
        for (p in points) keepOff.add(floatArrayOf(p.x, p.y, 13f)); for (s in w.stops.stops) keepOff.add(floatArrayOf(s.x, s.y, 26f)); for (s in Station.sites) keepOff.add(floatArrayOf(s.x, s.y, 45f)); for (s in Workshop.SITES) keepOff.add(floatArrayOf(s.x, s.y, 45f)); for (s in Fuel.stations) keepOff.add(floatArrayOf(s.x, s.y, 45f))
        val hulls = w.catalog.variants.filter { !it.covered && it.base in NpcBoats.MIX && it.model !in setOf("polizia", "carabinieri", "guardia_finanza", "vigili_fuoco", "kayak", "gondolino", "caorlina_regata", "pupparino_regata") }.groupBy { it.base }
        dbg = args.getOrNull(3)?.toInt() ?: 0; val none = Traffic(VERSION, emptyArray()); val done = ArrayList<Traffic.Loop>(); val hours = ArrayList<Hour>(); val cell = HashMap<Long, IntArray>()          // how many boats in each 250 m square, every 30 s
        val cores = Runtime.getRuntime().availableProcessors(); val pool = Executors.newFixedThreadPool(cores); val planners = java.util.concurrent.ConcurrentLinkedQueue<RoutePlanner>(); repeat(cores) { planners.add(RoutePlanner(w.world)) }
        // the water somebody passes over: no berth there
        val wake = HashSet<Long>(); fun spots(x: Float, y: Float, h: Float, hl: Float, hb: Float, f: (Long) -> Unit) { val n = ceil(hl / 1.4f).toInt(); for (a in -n..n) for (b in -1..1) { val px = x + cos(h) * hl * a / n - sin(h) * (hb + .5f) * b; val py = y + sin(h) * hl * a / n + cos(h) * (hb + .5f) * b; f((floor(px / 1.5f).toLong() shl 32) xor (floor(py / 1.5f).toLong() and 0xffffffffL)) } }
        var tried = 0; var sailed = 0; var late = 0; var full = 0; var taken = 0; var seed = 1L; val lost = java.util.concurrent.ConcurrentHashMap<String, Int>(); fun no(s: String): Track? { lost.merge(s, 1, Int::plus); return null }
        val counts = java.util.concurrent.ConcurrentHashMap<String, Int>()
        fun make(sd: Long): Track? {
            val rnd = Random(sd * 1000003L); // (some kinds fit almost anywhere, some seldom: whoever is short of its share is tried more)
            val total = max(20, done.size).toFloat(); val share = NpcBoats.MIX.mapValues { (b, q) -> q * (q * total / (counts[b]?.toFloat() ?: 0f).plus(1f)).coerceIn(.05f, 8f) }; var z = rnd.nextFloat() * share.values.sum(); var base = "taxi"; for ((b, q) in share) { if (z < q) { base = b; break }; z -= q }
            val v = hulls[base]!!.let { it[rnd.nextInt(it.size)] }; val hl = v.len / 2; val hb = v.beam / 2; val pl = planners.poll() ?: RoutePlanner(w.world)
            try {
                // a berth: along a bank, out of everybody's way
                fun some(): FloatArray { if (rnd.nextFloat() < .35f) { val q = places[rnd.nextInt(places.size)]; return floatArrayOf(q.x, q.y) }; val q = points[rnd.nextInt(points.size)]; return floatArrayOf(q.x, q.y) }
                val home = some(); var bx = 0f; var by = 0f; var bh = 0f; var ok = false
                for (k in 0 until 260) { val a = rnd.nextFloat() * 6.2832f; val d = 18f + rnd.nextFloat() * rnd.nextFloat() * 520f; var x = home[0] + cos(a) * d; var y = home[1] + sin(a) * d; val r = w.room(x, y); if (r < hb + 1.2f || r > 26f) continue
                    // which way is the bank: down the slope of the room there is
                    val gx = w.room(x + 2f, y) - w.room(x - 2f, y); val gy = w.room(x, y + 2f) - w.room(x, y - 2f); val g = hypot(gx, gy); if (g < 1.5f) continue; val nx = -gx / g; val ny = -gy / g; val m = r - hb - .85f - hl * .06f; x += nx * m; y += ny * m
                    val h = atan2(nx, -ny) + if (rnd.nextBoolean()) PI.toFloat() else 0f; if (w.hull(x, y, h, hl, hb) < .3f || w.ray(x, y, -nx, -ny, 30f) < 4.6f + hb) continue
                    if (w.world.solid(x + nx * (hb + 2.8f), y + ny * (hb + 2.8f)) < .5f) continue; if (keepOff.any { hypot(it[0] - x, it[1] - y) < it[2] }) continue
                    var over = false; spots(x, y, h, hl, hb) { if (it in wake) over = true }; if (over) continue; bx = x; by = y; bh = wrap(h); ok = true; break }
                if (!ok) return no("no berth")
                // off the bank first (it lies on one side), then two places to go to, and home from behind
                val lx = -sin(bh); val ly = cos(bh); val open = if (w.ray(bx, by, lx, ly, 20f) > w.ray(bx, by, -lx, -ly, 20f)) 1f else -1f; val c = cos(bh); val s = sin(bh)
                fun spot(along: Float, off: Float): FloatArray? { for (o in floatArrayOf(off, off * .7f, off * 1.5f, off * .4f)) { val x = bx + c * along + lx * open * o; val y = by + s * along + ly * open * o; if (w.room(x, y) > hb + .45f) return floatArrayOf(x, y) }; return null }
                val out = spot(26f, 3.2f) ?: spot(17f, 2.6f) ?: return no("no way out"); val inn = spot(-48f, 3.2f) ?: spot(-34f, 3f) ?: spot(-24f, 2.4f) ?: return no("no way in"); val near = spot(-15f, .9f) ?: spot(-12f, .6f) ?: return no("no way in")
                val type = NpcCatalog.pick(6 + rnd.nextInt(16), rnd); val fast = NpcBoats.SPEED[v.base]!!.lagoon > 9f; val reach = if (v.propulsion == "row" && v.hp <= 0f) 260f else if (fast && rnd.nextFloat() < .55f) 2300f else 470f
                fun goal(x: Float, y: Float): FloatArray? { if (rnd.nextFloat() < .6f) for (k in 0 until 200) { val q = some(); val d = hypot(q[0] - x, q[1] - y); if (d < reach * .2f || d > reach) continue; for (e in 0 until 12) { val a = rnd.nextFloat() * 6.2832f; val m = rnd.nextFloat() * 70f; val gx = q[0] + cos(a) * m; val gy = q[1] + sin(a) * m; if (w.room(gx, gy) > max(9f, hl * 1.7f)) return floatArrayOf(gx, gy) } }
                    for (k in 0 until 14) { val q = Destinations.choose(places, x, y, reach * .25f, reach, type.role.dest, rnd) ?: return null; for (e in 0 until 24) { val a = rnd.nextFloat() * 6.2832f; val d = rnd.nextFloat() * 110f; val gx = q.x + cos(a) * d; val gy = q.y + sin(a) * d; if (w.room(gx, gy) > max(12f, hl * 2.1f + 3f)) return floatArrayOf(gx, gy) } }; return null }
                val air = if (v.base == "taxi" || v.base == "mototopo" || v.base == "barge") 2.6f else 2.1f; val way = ArrayList<Float>()
                fun plan(p: FloatArray, q: FloatArray): FloatArray? { return pl.routeFit(p[0], p[1], q[0], q[1], v.beam, air) }
                fun add(r: FloatArray) { for (q in (if (way.isEmpty()) 0 else 2) until r.size) way.add(r[q]) }
                /** which way [r] goes at its end, or at its start */
                fun course(r: FloatArray, end: Boolean): Float { val n = r.size / 2; var d = 0f; if (end) { var k = n - 1; while (k > 0 && d < 9f) { d += hypot(r[k * 2] - r[k * 2 - 2], r[k * 2 + 1] - r[k * 2 - 1]); k-- }; return atan2(r[n * 2 - 1] - r[k * 2 + 1], r[n * 2 - 2] - r[k * 2]) }; var k = 0; while (k < n - 1 && d < 9f) { d += hypot(r[k * 2 + 2] - r[k * 2], r[k * 2 + 3] - r[k * 2 + 1]); k++ }; return atan2(r[k * 2 + 1] - r[1], r[k * 2] - r[0]) }
                var at = out
                if (rnd.nextFloat() < .72f) {
                    // through the rii: in at one end, out at the other, since there is no room to turn in there
                    var ok2 = false; var tries = 0; while (!ok2 && tries++ < 5) { var g: FloatArray? = null; for (k in 0 until 400) { val q = points[rnd.nextInt(points.size)]; val d = hypot(q.x - at[0], q.y - at[1]); if (d < 60f || d > reach.coerceIn(420f, 700f)) continue; val a = rnd.nextFloat() * 6.2832f; val m = 4f + rnd.nextFloat() * 14f; val gx = q.x + cos(a) * m; val gy = q.y + sin(a) * m; val r = w.room(gx, gy); if (r > hb + .8f && r < 7f && w.ray(gx, gy, 1f, 0f, 60f) + w.ray(gx, gy, -1f, 0f, 60f) < 118f) { g = floatArrayOf(gx, gy); break } }
                        val r1 = plan(at, g ?: break) ?: continue; for (k in 0 until 7) { val q = goal(g[0], g[1]) ?: break; val r2 = plan(g, q) ?: continue; if (abs(wrap(course(r2, false) - course(r1, true))) > 1.2f) continue; add(r1); add(r2); at = q; ok2 = true; break } }
                    if (!ok2) return no("no way through")
                } else { val g = goal(bx, by) ?: return no("nowhere to go"); add(plan(at, g) ?: return no("no route")); at = g; if (rnd.nextFloat() < .5f) goal(g[0], g[1])?.let { q -> plan(at, q)?.let { r -> add(r); at = q } } }
                add(plan(at, inn) ?: return no("no route"))
                run { var len = 0f; for (q in 1 until way.size / 2) len += hypot(way[q * 2] - way[q * 2 - 2], way[q * 2 + 1] - way[q * 2 - 1]); if (len / (if (v.propulsion == "row" && v.hp <= 0f) 1.3f else if (fast) 5.5f else 2.9f) > 1500f) return no("too far") }
                val mid = smooth(way.toFloatArray()); val r = floatArrayOf(bx, by, bx + c * 5f + lx * open * .1f, by + s * 5f + ly * open * .1f, bx + c * 12f + lx * open * .9f, by + s * 12f + ly * open * .9f) + mid + floatArrayOf(near[0], near[1], bx - c * 7f + lx * open * .15f, by - s * 7f + ly * open * .15f, bx, by)
                return sail(w, v, r, bh, rnd, 1f) ?: sail(w, v, r, bh, rnd, .4f) ?: no("doesn't fit")
            } finally { planners.add(pl) }
        }
        fun crowd(h: Hour, shift: Int, add: Boolean): Boolean { val slots = 120; for (e in 0 until slots) { val p = Math.floorMod(e * 120 - shift, h.n); val i = floor(h.x[p] / 250f).toInt(); val j = floor(h.y[p] / 250f).toInt(); if (add) cell.getOrPut((i.toLong() shl 32) xor (j.toLong() and 0xffffffffL)) { IntArray(slots) }[e]++ else { var c = 0; for (a in -1..1) for (b in -1..1) c += cell[((i + a).toLong() shl 32) xor ((j + b).toLong() and 0xffffffffL)]?.get(e) ?: 0; if (c >= 11) return false } }; return true }
        fun keep(l: Traffic.Loop, h: Hour, shift: Int, v: BoatCatalog.Variant) {
            done.add(l); hours.add(Hour(l, h.hl, h.hb, none).also { q -> for (i in 0 until q.n) { val p = Math.floorMod(i - shift, h.n); q.x[i] = h.x[p]; q.y[i] = h.y[p]; q.h[i] = h.h[p]; q.v[i] = h.v[p] } })
            crowd(h, shift, true); w.moor(floatArrayOf(h.x[0], h.y[0], h.h[0], h.hl, h.hb)); for (i in 0 until h.n step 2) spots(h.x[i], h.y[i], h.h[i], h.hl, h.hb) { wake.add(it) }; counts.merge(v.base, 1, Int::plus)
        }
        // go on from a timetable made before
        args.getOrNull(4)?.let { f -> java.io.DataInputStream(File(f).inputStream().buffered()).use { Traffic.read(it)!! }.loops.forEach { l -> val v = w.catalog.variants[l.variant]; keep(l, Hour(l, v.len / 2, v.beam / 2, none), (l.phase * 4).roundToInt(), v) }; seed = 500_000L + done.size * 1000L; println("traffic: going on from ${done.size} boats") }
        fun save() { val t = Traffic(VERSION, done.toTypedArray()); File(args[1]).also { it.absoluteFile.parentFile?.mkdirs() }.outputStream().buffered().let { DataOutputStream(it) }.use { t.write(it) } }
        var last = System.currentTimeMillis()
        while (done.size < want && tried < want * 60) {
            val batch = pool.invokeAll(List(cores * 24) { val sd = seed++; Callable { make(sd) } }); tried += batch.size
            for (f in batch) { val k = f.get() ?: continue; sailed++; if (done.size >= want) break
                val T = k.s.size * STEP; val per = PERIODS.firstOrNull { it >= T + 16f && it - T < 260f } ?: continue; val dwell = per - T; val v = k.variant; val rank = Random(sailed * 31L + 5).nextFloat(); val raw = knots(k, per, dwell, 0f, rank); val h = Hour(raw, v.len / 2, v.beam / 2, none)
                // at its berth it lies the whole night if it stays in: nobody may pass through there, nor it through another's
                val mine = hours.none { o -> if (h.l.minX > o.l.maxX + 20f || h.l.maxX < o.l.minX - 20f || h.l.minY > o.l.maxY + 20f || h.l.maxY < o.l.minY - 20f) false else (0 until o.n step 2).any { Traffic.gap(o.x[it], o.y[it], o.h[it], o.hl, o.hb, h.x[0], h.y[0], h.h[0], h.hl, h.hb) < .8f } || (0 until h.n step 2).any { Traffic.gap(h.x[it], h.y[it], h.h[it], h.hl, h.hb, o.x[0], o.y[0], o.h[0], o.hl, o.hb) < .8f } }
                if (!mine) { taken++; continue }
                val by = hours.filter { o -> !(h.l.minX > o.l.maxX + 20f || h.l.maxX < o.l.minX - 20f || h.l.minY > o.l.maxY + 20f || h.l.maxY < o.l.minY - 20f) }.toMutableList(); var shift = -1; val r = Random(sailed * 77L); val first = r.nextInt(per) * 4; var e = 0; var room = false
                while (e < per / 2) { val sh = (first + e * 8) % h.n; if (crowd(h, sh, false)) { room = true; val hit = by.indexOfFirst { o -> meet(h, sh, o) >= 0 }; if (hit < 0) { shift = sh; break }; if (hit > 0) { val o = by.removeAt(hit); by.add(0, o) } }; e++ }
                if (shift < 0) { if (room) late++ else full++; continue }
                keep(Traffic.Loop(raw.variant, per, dwell, shift / 4f, rank, k.speeder, raw.t, raw.x, raw.y, raw.h, raw.v, raw.left, raw.right), h, shift, v)
            }
            if (System.currentTimeMillis() - last > 15000) { last = System.currentTimeMillis(); save(); println("traffic: ${done.size} boats ($tried tried, $sailed sailed, $late found no free minute, $taken lie in the way, $full where it is full) $lost, ${(last - t0) / 1000} s"); System.out.flush() }
        }
        pool.shutdown(); save()
        println("traffic: ${done.size} boats, ${done.sumOf { it.t.size }} knots, ${File(args[1]).length() / 1024} KB, $counts, rounds ${done.groupingBy { it.period }.eachCount().toSortedMap()}, $lost $why, in ${(System.currentTimeMillis() - t0) / 1000} s")
    }
}
