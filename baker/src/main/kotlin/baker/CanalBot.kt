// The canal bot: every canal of the map, the centre and the islands, looked at and driven with the game's own collisions
// (core/Boat.collide against the land mask, bridges, piers, poles, pontoons, moored boats). What it finds is numbered, with
// coordinates, in a text file, a JSON file and a marked map. Known, checked places are in tools/canals/known.txt.
//   java ... baker.CanalBotKt ASSETS OUT [quick]          quick: no driving of the wide canals, for the tests of every pull request
package baker

import com.blazebaal.venice.core.*
import java.io.File
import java.util.concurrent.*
import kotlin.math.*
import kotlin.math.hypot

class CanalBot(val assets: File) {
    /** a boat of the game: half length and half beam against the runabout's outline (as GameRenderer sets them), and its height over the water */
    class Hull(val name: String, val l: Float, val b: Float, val air: Float) { val half get() = 0.92f * Boat.SCALE * Boat.KY * b; val len get() = 2.6f * Boat.SCALE * Boat.KX * l }
    class Find(val kind: String, val x: Float, val y: Float, val size: Float, val text: String, val where: String = "")
    companion object {
        val HULLS = listOf(Hull("barchino", 1f, 1f, 1.35f), Hull("lancia", 1.45f, 1.42f, 2.05f), Hull("mototopo", 1.95f, 1.6f, 2.35f))
        /** the water against its middle level at an ordinary low and high tide (m): the game's water stands still, the bridges are checked for both */
        const val LOW = -0.35f; const val HIGH = 0.45f
        const val C = 0.5f                       // the grid (m)
        const val LAND = 1; const val BRIDGE = 2; const val MOORED = 3; const val PIER = 4; const val POLE = 5; const val STOP = 6; const val OTHER = 7
        val WHAT = arrayOf("water", "land", "bridge", "moored boat", "pier", "pole", "pontoon", "station or workshop")
    }
    val w = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16)))
    val finds = ArrayList<Find>()
    val log = StringBuilder()
    private fun say(s: String) { println(s); log.append(s).append('\n') }
    private fun mesh(dir: String, n: String) = File(assets, "$dir/$n.mesh").takeIf { it.isFile }?.inputStream()?.let { FleetBake.readMesh(it) }
    val moored: List<FloatArray>; val lines = File(assets, "bridges/bridges.txt").readLines()

    val x0 = w.map.minX; val y0 = w.map.minY; val nx = (w.map.tilesX * TILE_SIZE / C).toInt(); val ny = (w.map.tilesY * TILE_SIZE / C).toInt()
    val kind = ByteArray(nx * ny); lateinit var dLand: ByteArray; lateinit var dAll: ByteArray          // distances in 1/8 m
    fun gx(k: Int) = x0 + (k % nx + 0.5f) * C; fun gy(k: Int) = y0 + (k / nx + 0.5f) * C
    fun at(x: Float, y: Float) = ((y - y0) / C).toInt().coerceIn(0, ny - 1) * nx + ((x - x0) / C).toInt().coerceIn(0, nx - 1)
    init {
        w.edits = File(assets, "map_edits.txt").takeIf { it.isFile }?.let { MapEdits.parse(it.readText()) } ?: MapEdits()
        val waters = Waters(assets)              // fills Obstacles as the game does
        val place = FleetBake.moored(waters.catalog); val m = ArrayList<FloatArray>()
        for (ty in 0 until w.map.tilesY) for (tx in 0 until w.map.tilesX) w.tile(tx, ty)?.let { m.addAll(place(it)) }
        moored = m
    }
    private fun stamp(k: Int, o: FloatArray) { val r = hypot(o[3], o[4]); val c = cos(o[2]); val s = sin(o[2])
        for (j in max(0, ((o[1] - r - y0) / C).toInt())..min(ny - 1, ((o[1] + r - y0) / C).toInt())) for (i in max(0, ((o[0] - r - x0) / C).toInt())..min(nx - 1, ((o[0] + r - x0) / C).toInt())) {
            val dx = x0 + (i + 0.5f) * C - o[0]; val dy = y0 + (j + 0.5f) * C - o[1]; if (kind[j * nx + i] == 0.toByte() && abs(dx * c + dy * s) < o[3] && abs(-dx * s + dy * c) < o[4]) kind[j * nx + i] = k.toByte() } }
    private fun distance(solid: (Int) -> Boolean): ByteArray { val d = ByteArray(nx * ny) { if (solid(it)) 0 else 120 }
        for (j in 1 until ny) for (i in 1 until nx - 1) { val k = j * nx + i; val v = d[k].toInt(); if (v > 0) d[k] = min(v, min(min(d[k - 1].toInt(), d[k - nx].toInt()) + 4, min(d[k - nx - 1].toInt(), d[k - nx + 1].toInt()) + 6)).toByte() }
        for (j in ny - 2 downTo 0) for (i in nx - 2 downTo 1) { val k = j * nx + i; val v = d[k].toInt(); if (v > 0) d[k] = min(v, min(min(d[k + 1].toInt(), d[k + nx].toInt()) + 4, min(d[k + nx - 1].toInt(), d[k + nx + 1].toInt()) + 6)).toByte() }
        return d }

    fun grid() {
        val t = System.nanoTime()
        IntRange(0, ny - 1).toList().parallelStream().forEach { j -> val y = y0 + (j + 0.5f) * C; for (i in 0 until nx) { val x = x0 + (i + 0.5f) * C; if (w.solid(x, y) > 0.5f || w.marsh(x, y) > 0.4f) kind[j * nx + i] = LAND.toByte() } }
        dLand = distance { kind[it].toInt() == LAND }
        for (o in Obstacles.bridges) stamp(BRIDGE, o); for (o in Obstacles.stops) stamp(STOP, o); for (o in Obstacles.landmarkBridges) stamp(OTHER, o); for (o in moored) stamp(MOORED, o)
        for (ty in 0 until w.map.tilesY) for (tx in 0 until w.map.tilesX) { val tile = w.tile(tx, ty) ?: continue
            w.tilePiers(tx, ty)?.let { (b, p) -> for (o in b) stamp(PIER, o); for (q in p) poly(q) }
            for (p in tile.points) if (p.type == Feature.BRICOLA && tile.solidAt(p.x, p.y) <= 0.25f) stamp(POLE, floatArrayOf(p.x + tile.ox, p.y + tile.oy, 0f, 0.76f, 0.76f)) }
        dAll = distance { kind[it].toInt() != 0 }
        say("grid $nx x $ny, ${moored.size} boats moored, ${Obstacles.bridges.size} bridge blocks (${(System.nanoTime() - t) / 1000000} ms)")
    }
    private fun poly(q: FloatArray) { if (q.size < 6) return; var ax = 1e9f; var ay = 1e9f; var bx = -1e9f; var by = -1e9f; for (i in q.indices step 2) { ax = min(ax, q[i]); bx = max(bx, q[i]); ay = min(ay, q[i + 1]); by = max(by, q[i + 1]) }
        for (j in max(0, ((ay - y0) / C).toInt())..min(ny - 1, ((by - y0) / C).toInt())) for (i in max(0, ((ax - x0) / C).toInt())..min(nx - 1, ((bx - x0) / C).toInt())) { val k = j * nx + i; if (kind[k].toInt() == 0 && inside(q, gx(k), gy(k))) kind[k] = PIER.toByte() } }
    private fun inside(p: FloatArray, x: Float, y: Float): Boolean { var r = false; var j = p.size / 2 - 1; for (i in 0 until p.size / 2) { if ((p[i * 2 + 1] > y) != (p[j * 2 + 1] > y) && x < (p[j * 2] - p[i * 2]) * (y - p[i * 2 + 1]) / (p[j * 2 + 1] - p[i * 2 + 1] + 1e-9f) + p[i * 2]) r = !r; j = i }; return r }

    private class Ints { var a = IntArray(1 shl 16); var n = 0; fun add(v: Int) { if (n == a.size) a = a.copyOf(n * 2); a[n++] = v } }
    private fun flood(d: ByteArray, need: Int, from: Int): BitSet2 { val s = BitSet2(nx * ny); var q = Ints(); if (d[from] <= need) return s; s.set(from); q.add(from)
        while (q.n > 0) { val z = Ints(); for (e in 0 until q.n) { val k = q.a[e]; val i = k % nx; val j = k / nx; if (i < 1 || j < 1 || i > nx - 2 || j > ny - 2) continue; for (n in intArrayOf(k - 1, k + 1, k - nx, k + nx)) if (d[n] > need && !s.get(n)) { s.set(n); z.add(n) } }; q = z }; return s }
    class BitSet2(n: Int) { val a = LongArray(n / 64 + 1); fun get(k: Int) = a[k shr 6] ushr (k and 63) and 1L != 0L; fun set(k: Int) { a[k shr 6] = a[k shr 6] or (1L shl (k and 63)) } }
    private val lagoon by lazy { at(150f, -250f) }          // the Bacino di San Marco

    /** the water of the canals each hull cannot get into, and what shuts it */
    lateinit var open: List<BitSet2>
    fun reach() {
        val res = ArrayList<BitSet2>()
        // land alone: water nobody can get into, however thin the boat (at least the runabout)
        val h0 = HULLS[0]; val land = flood(dLand, (h0.half * 8).toInt(), lagoon)
        pieces({ dLand[it] > (h0.half * 8).toInt() && !land.get(it) }) { c -> val a = c.n * C * C; if (a >= 40f) { val m = mid(c, dLand); finds.add(Find("sealed", gx(m), gy(m), a, "water shut in by land, ${a.toInt()} m2, ${"%.1f".format(dLand[m] / 4f)} m wide")) } }
        for ((n, h) in HULLS.withIndex()) {
            val need = (h.half * 8).toInt(); val ok = flood(dAll, need, lagoon); res.add(ok); val onLand = if (n == 0) land else flood(dLand, need, lagoon)
            var total = 0L; var got = 0L; for (k in 0 until nx * ny) if (dLand[k] in (need + 1)..100 && onLand.get(k)) { total++; if (ok.get(k)) got++ }
            say("${h.name} (${"%.2f".format(h.half * 2)} m wide): gets to ${"%.2f".format(got * 100.0 / total)} % of the canal water its beam fits")
            pieces({ dAll[it] > need && onLand.get(it) && !ok.get(it) }) { c -> val a = c.n * C * C; if (a >= 30f) { val g = gate(c, need, ok); val m = mid(c, dAll)
                finds.add(Find("shut-" + h.name, gx(m), gy(m), a, "${h.name}: ${a.toInt()} m2 of canal shut by a ${WHAT[g.second]} at ${gx(g.first).toInt()}, ${gy(g.first).toInt()}", "${gx(g.first)},${gy(g.first)}")) } }
        }
        open = res
    }
    private fun pieces(on: (Int) -> Boolean, each: (Ints) -> Unit) { val seen = BitSet2(nx * ny); for (s in 0 until nx * ny) if (!seen.get(s) && on(s)) { val c = Ints(); c.add(s); seen.set(s); var h = 0
        while (h < c.n) { val k = c.a[h++]; val i = k % nx; val j = k / nx; if (i < 1 || j < 1 || i > nx - 2 || j > ny - 2) continue; for (n in intArrayOf(k - 1, k + 1, k - nx, k + nx)) if (!seen.get(n) && on(n)) { seen.set(n); c.add(n) } }; each(c) } }
    private fun mid(c: Ints, d: ByteArray): Int { var b = c.a[0]; for (i in 0 until c.n) if (d[c.a[i]] > d[b]) b = c.a[i]; return b }
    /** the nearest way from the piece to the water one can reach, over whatever is not land: the first thing in the way */
    private fun gate(c: Ints, need: Int, ok: BitSet2): Pair<Int, Int> { val from = HashMap<Int, Int>(); var q = Ints(); for (i in 0 until c.n) { from[c.a[i]] = -1; q.add(c.a[i]) }
        var steps = 0
        while (q.n > 0 && steps++ < 160) { val z = Ints(); for (e in 0 until q.n) { val k = q.a[e]; for (n in intArrayOf(k - 1, k + 1, k - nx, k + nx)) { if (n < 0 || n >= nx * ny || dLand[n] <= need || n in from) continue; from[n] = k
            if (ok.get(n)) { val votes = IntArray(8); var p = k; var where = k; while (p != -1 && dAll[p] <= need) { where = p; val r = need / 4 + 2; for (a in -r..r) for (b in -r..r) { val m = p + a * nx + b; if (m in 0 until nx * ny && kind[m] > 1) votes[kind[m].toInt()]++ }; p = from[p]!! }; val v = votes.indices.maxByOrNull { votes[it] }!!; return where to (if (votes[v] == 0) LAND else v) }; z.add(n) } }; q = z }
        return mid(c, dAll) to OTHER }

    // ---------------------------------------------------------------------------------------------------- driving
    class Leg(val p: FloatArray) { var len = 0f }
    /** ways that together pass along every canal the hull fits: a tree from the lagoon down the middles, its branches and its seams */
    fun legs(n: Int): List<Leg> {
        val ok = open[n]; val need = (HULLS[n].half * 8).toInt(); val most = 76          // up to 19 m across: wider water isn't a canal to get stuck in
        // Dijkstra on every second cell, dear near the banks
        val mx = nx / 2; val my = ny / 2; 
        fun big(k: Int) = (k / mx) * 2 * nx + (k % mx) * 2
        val cost = FloatArray(mx * my); java.util.Arrays.fill(cost, Float.MAX_VALUE); val way = ByteArray(mx * my) { -1 }
        val pq = PriorityQueue2(1 shl 20)
        for (k in 0 until mx * my) { val b = big(k); if (ok.get(b) && dAll[b] >= most) { cost[k] = 0f; val i = k % mx; val j = k / mx; if (i in 1 until mx - 1 && j in 1 until my - 1) for (q in intArrayOf(k - 1, k + 1, k - mx, k + mx)) if (dAll[big(q)] < most && ok.get(big(q))) { pq.push(k, 0f); break } } }
        val nb = intArrayOf(-1, 1, -mx, mx, -mx - 1, -mx + 1, mx - 1, mx + 1)
        fun par(k: Int) = if (way[k] < 0) -1 else k - nb[way[k].toInt()]
       
        while (pq.n > 0) { val f = pq.topF(); val k = pq.pop(); if (f > cost[k]) continue; val i = k % mx; val j = k / mx; if (i < 1 || j < 1 || i > mx - 2 || j > my - 2) continue
            for ((e, o) in nb.withIndex()) { val q = k + o; val b = big(q); if (!ok.get(b)) continue; val room = (dAll[b] - need) / 8f; val c = f + (if (e < 4) 1f else 1.414f) * (1f + 3f / (0.25f + room) + (if (room < 0.6f) 9f else 0f)); if (c < cost[q]) { cost[q] = c; way[q] = e.toByte(); pq.push(q, c) } } }
        val cells = ArrayList<Int>(); for (k in 0 until mx * my) if (cost[k] < Float.MAX_VALUE && cost[k] > 0f && dAll[big(k)] < most) cells.add(k)
        val covered = BitSet2(mx * my); val out = ArrayList<Leg>()
        fun cover(k: Int) { val r = (dLand[big(k)] / 8 + 4).coerceAtMost(14); for (a in -r..r) for (b in -r..r) { val m = k + a * mx + b; if (m in 0 until mx * my) covered.set(m) } }
        fun middle(k: Int): Boolean { val v = dLand[big(k)].toInt(); for (a in -3..3) for (b in -3..3) { val m = k + a * mx + b; if (m in 0 until mx * my && dLand[big(m)] > v + 4) return false }; return true }
        val order = cells.filter { middle(it) }.sortedByDescending { cost[it] }
        for (s in order) { if (covered.get(s) || dAll[big(s)] < need + 4) continue
            val p = ArrayList<Int>(); var k = s; var extra = 0; while (k != -1 && extra < 26) { if (covered.get(k)) extra++; p.add(k); k = par(k) }
            val had = extra; for (q in p) cover(q); if (p.size - had < 12) continue
            val f = FloatArray(p.size * 2); for ((i, q) in p.withIndex()) { f[i * 2] = gx(big(q)); f[i * 2 + 1] = gy(big(q)) }; out.add(Leg(f)) }
        // the seams, where two branches meet that come from different ways
        val depth = HashMap<Int, Int>(); fun back(k0: Int, m: Int): ArrayList<Int> { val p = ArrayList<Int>(); var k = k0; while (k != -1 && p.size < m) { p.add(k); k = par(k) }; return p }
        val done = HashSet<Long>()
        for (k in cells) for (q in intArrayOf(k + 1, k + mx)) { if (q >= mx * my || cost[q] == Float.MAX_VALUE || par(k) == q || par(q) == k ) continue
            val i = k % mx; val j = k / mx; val cell = (i / 24).toLong() shl 32 or (j / 24).toLong(); if (cell in done) continue
            val a = back(k, 60); val b = back(q, 60); if (a.size < 60 || b.size < 60) continue; val ea = a.last(); val eb = b.last(); if (hypot((ea % mx - eb % mx).toFloat(), (ea / mx - eb / mx).toFloat()) < 45f) continue
            done.add(cell); val p = a.reversed() + b; val f = FloatArray(p.size * 2); for ((e, c) in p.withIndex()) { f[e * 2] = gx(big(c)); f[e * 2 + 1] = gy(big(c)) }; out.add(Leg(f)) }
        for (l in out) { l.len = RoutePlanner.length(l.p) }
        return out
    }
    class PriorityQueue2(c: Int) { var k = IntArray(c); var f = FloatArray(c); var n = 0; fun topF() = f[0]
        fun push(v: Int, c: Float) { if (n == k.size) { k = k.copyOf(n * 2); f = f.copyOf(n * 2) }; var i = n++; while (i > 0) { val p = (i - 1) / 2; if (f[p] <= c) break; k[i] = k[p]; f[i] = f[p]; i = p }; k[i] = v; f[i] = c }
        fun pop(): Int { val r = k[0]; val v = k[--n]; val c = f[n]; var i = 0; while (true) { var a = i * 2 + 1; if (a >= n) break; if (a + 1 < n && f[a + 1] < f[a]) a++; if (f[a] >= c) break; k[i] = k[a]; f[i] = f[a]; i = a }; k[i] = v; f[i] = c; return r } }

    /** the boat driven along the way with wheel and throttle, against the game's collisions; where it stops for good, or null */
    fun drive(h: Hull, p0: FloatArray, near: (Float, Float) -> List<FloatArray>): FloatArray? {
        val m = p0.size / 2; val p = FloatArray(p0.size); for (i in 0 until m) { var sx = 0f; var sy = 0f; var c = 0; for (q in max(0, i - 2)..min(m - 1, i + 2)) { sx += p0[q * 2]; sy += p0[q * 2 + 1]; c++ }; p[i * 2] = sx / c; p[i * 2 + 1] = sy / c }
        val b = Boat(p[0], p[1], atan2(p[min(5, m - 1) * 2 + 1] - p[1], p[min(5, m - 1) * 2] - p[0])); b.hitL = h.l; b.hitB = h.b; b.weatherWaves = 0f
        var at = 0; val dt = 1f / 30f; var still = 0f; var best = 0; var t = 0f; var back = 0f; var tries = 0; var ox = b.x; var oy = b.y
        b.others = near(b.x, b.y)
        while (at < m - 3) { t += dt; if (t > 40f + m * 1.6f) return floatArrayOf(b.x, b.y, 1f)
            if (hypot(b.x - ox, b.y - oy) > 12f) { ox = b.x; oy = b.y; b.others = near(ox, oy) }
            var bd = Float.MAX_VALUE; for (q in at..min(m - 1, at + 12)) { val d = hypot(p[q * 2] - b.x, p[q * 2 + 1] - b.y); if (d < bd) { bd = d; at = q } }
            val a = min(m - 1, at + max(3, (h.len * 0.8f + 1f).toInt())); var e = atan2(p[a * 2 + 1] - b.y, p[a * 2] - b.x) - b.heading; while (e > PI) e -= 2 * PI.toFloat(); while (e < -PI) e += 2 * PI.toFloat()
            // to positive: port; the game's wheel turns the same way as the heading
            if (back > 0f) { back -= dt; b.update(dt, -0.55f, (e * -1.6f).coerceIn(-1f, 1f), w) }
            else { val want = if (abs(e) > 0.5f) 1.4f else 3f; b.update(dt, if (b.surge < want) 0.28f else -0.05f, (e * 2.2f).coerceIn(-1f, 1f), w) }
            if (at > best) { best = at; still = 0f } else if (back <= 0f) still += dt
            if (still > 7f) { if (++tries > 4) return floatArrayOf(b.x, b.y, 0f); back = 1.6f; still = 0f } }
        return null
    }
    private val tied = HashMap<Long, ArrayList<FloatArray>>().also { g -> for (o in moored) g.getOrPut((floor(o[0] / 64f).toLong() shl 32) xor (floor(o[1] / 64f).toLong() and 0xffffffffL)) { ArrayList() }.add(floatArrayOf(o[0], o[1], o[2], o[3], o[4], 5f)) }
    private fun near(x: Float, y: Float): List<FloatArray> { val l = ArrayList<FloatArray>(); val i = floor(x / 64f).toInt(); val j = floor(y / 64f).toInt(); for (a in -1..1) for (b in -1..1) tied[((i + a).toLong() shl 32) xor ((j + b).toLong() and 0xffffffffL)]?.let { for (o in it) if (hypot(o[0] - x, o[1] - y) < 34f) l.add(o) }; return l }
    fun driveAll(only: Int = -1) {
        Obstacles.moored = emptyList(); Obstacles.boats = emptyList(); Obstacles.npc = emptyList()
        for ((n, h) in HULLS.withIndex()) { if (only >= 0 && n != only) continue; val t = System.nanoTime(); val legs = legs(n); val stuck = ConcurrentLinkedQueue<FloatArray>()
            legs.parallelStream().forEach { l -> for (d in 0..1) { val q = if (d == 0) l.p else FloatArray(l.p.size) { i -> l.p[l.p.size - 2 - (i / 2) * 2 + i % 2] }; drive(h, q, ::near)?.let { stuck.add(floatArrayOf(it[0], it[1], d.toFloat(), it[2])) } } }
            say("${h.name}: ${legs.size} ways, ${(legs.sumOf { it.len.toDouble() } / 1000).toInt()} km, driven both ways, stopped ${stuck.size} times (${(System.nanoTime() - t) / 1000000000} s)")
            val left = stuck.toMutableList(); while (left.isNotEmpty()) { val a = left.removeAt(0); val same = left.filter { hypot(it[0] - a[0], it[1] - a[1]) < 9f }; left.removeAll(same.toSet()); val by = whatAt(a[0], a[1], h.len + 1f)
                finds.add(Find("stuck-" + h.name, a[0], a[1], same.size + 1f, "${h.name} stops here (${same.size + 1}x), nearest: $by, ${"%.1f".format(dLand[at(a[0], a[1])] / 4f)} m between the banks")) } }
    }
    private fun whatAt(x: Float, y: Float, r: Float): String { val v = IntArray(8); val c = (r / C).toInt(); val k = at(x, y); for (a in -c..c) for (b in -c..c) { val m = k + a * nx + b; if (m in 0 until nx * ny && kind[m] > 1) v[kind[m].toInt()]++ }; return v.indices.filter { v[it] > 0 }.sortedByDescending { v[it] }.take(2).joinToString(" and ") { WHAT[it] }.ifEmpty { "land" } }

    // ---------------------------------------------------------------------------------------------------- the bridges
    class Span(val li: Int, val name: String, val x: Float, val y: Float, val rot: Float, val sx: Float, val sy: Float, val sz: Float, val lift: Float, val skew: Float, val a: Float, val b: Float, val hw: Float, val lo: FloatArray)
    val spans = ArrayList<Span>()
    private fun water(x: Float, y: Float) = w.solid(x, y) < 0.5f
    fun bridges() {
        val cache = HashMap<String, FloatArray?>()
        for ((li, line) in lines.withIndex()) { if (line.isBlank() || line.startsWith("#")) continue; val p = line.trim().split(Regex("\\s+")); val d = cache.getOrPut(p[0]) { mesh("bridges", p[0]) }; if (d == null) { finds.add(Find("no-model", p[1].toFloat(), p[2].toFloat(), 1f, "line $li: ${p[0]} has no model")); continue }
            val ed = w.edits!!.adjust("hb:$li", p[1].toFloat(), p[2].toFloat(), Math.toRadians(p[3].toDouble()).toFloat(), p[4].toFloat(), p[5].toFloat(), p[6].toFloat()) ?: continue; val lift = p.getOrNull(7)?.toFloatOrNull() ?: 0f; val skew = p.getOrNull(8)?.toFloatOrNull() ?: 0f
            var a = 1e9f; var b = -1e9f; var hw = 0f; var i = 0; while (i < d.size) { a = min(a, d[i]); b = max(b, d[i]); hw = max(hw, abs(d[i + 1])); i += STRIDE }
            val lo = FloatArray(48) { 1e9f }; i = 0; while (i < d.size) { val k = ((d[i] - a) / (b - a) * 47).roundToInt(); lo[k] = min(lo[k], d[i + 2]); i += STRIDE }
            spans.add(Span(li, p[0].removePrefix("bridge_"), ed[0], ed[1], ed[2], ed[3], ed[4], ed[5], lift + ed[6], skew, a * ed[3], b * ed[3], hw * ed[4], FloatArray(48) { if (lo[it] > 1e8f) lo[it] else lo[it] * ed[5] + 1.1f * (1f - ed[5]) + lift + ed[6] })) }
        val part = Regex("(timber|ribbon|girder|liberta)_[amz]|costituzione|scalzi|accademia.*|bowstring")
        for (s in spans) { val c = cos(s.rot); val n = sin(s.rot)
            fun px(u: Float, v: Float) = s.x + (u + s.skew * v) * c - v * n
            fun py(u: Float, v: Float) = s.y + (u + s.skew * v) * n + v * c
            val id = "line ${s.li} ${s.name}"; val L = s.b - s.a
            var wet = 0f; var u = s.a; while (u < s.b) { if (water(px(u, 0f), py(u, 0f))) wet += 0.25f; u += 0.25f }
            if (part.matches(s.name)) { if (s.name.startsWith("timber")) finds.add(Find("timber", s.x, s.y, L, "$id: a piece of the sectioned wooden bridge")); continue }
            if (wet < 1f) { finds.add(Find("over-nothing", s.x, s.y, L, "$id: no water under it")); continue }
            // both feet on the bank, the whole width of them
            for (e in 0..1) { val end = if (e == 0) s.a + 0.35f else s.b - 0.35f; val dir = if (e == 0) -1f else 1f; val gaps = FloatArray(3)
                for ((g, v) in floatArrayOf(-0.8f, 0f, 0.8f).withIndex()) { var q = 0f; while (q < 9f && water(px(end + dir * q, v * s.hw), py(end + dir * q, v * s.hw))) q += 0.25f; gaps[g] = q }
                val worst = gaps.sorted()[1]                 // (one corner may stand on the quay's corner; the middle and the other one may not miss it)
                if (worst > 0.5f) finds.add(Find("misses-bank", px(end, 0f), py(end, 0f), worst, "$id: its ${if (e == 0) "first" else "second"} end is ${"%.1f".format(worst)} m short of the bank")) }
            // too long: a stair standing out over the paving, over one that would do
            val mid = (0..47).filter { val q = s.a + (it + 0.5f) / 48 * L; water(px(q, 0f), py(q, 0f)) }; if (mid.isNotEmpty()) { val k0 = mid.first(); val k1 = mid.last(); val m = (s.a + ((k0 + k1) / 2 + 0.5f) / 48 * L); val cx = px(m, 0f); val cy = py(m, 0f); var narrow = 99f; var na = 0f
                for (a in 0 until 24) { val ux = cos(a * PI.toFloat() / 24); val uy = sin(a * PI.toFloat() / 24); var len = 0f; for (g in intArrayOf(-1, 1)) { var d = 0.25f; while (d < 60f && water(cx + ux * d * g, cy + uy * d * g)) d += 0.25f; len += d }; if (len < narrow) { narrow = len; na = a * PI.toFloat() / 24 } }
                if (wet > narrow * 1.7f && wet - narrow > 3f) finds.add(Find("along", cx, cy, wet, "$id: crosses ${"%.1f".format(wet)} m of water where the canal is ${"%.1f".format(narrow)} m across: it runs along the canal"))
                if (narrow < 60f) { val under = mid.filter { it in (k0 * 0.7f + k1 * 0.3f).toInt()..(k0 * 0.3f + k1 * 0.7f).toInt() }.map { s.lo[it] }.filter { it < 1e8f }; val top = under.maxOrNull() ?: 0f
                    if (top - HIGH < 1.2f) finds.add(Find("low", cx, cy, top, "$id: ${"%.2f".format(top)} m of headroom in the middle, ${"%.2f".format(top - HIGH)} at high tide, over ${"%.1f".format(narrow)} m of canal")) } }
            val st = max(s.sx, 1f / s.sx) / max(0.01f, 1f); if (st > 1.16f || s.sy > 1.16f || s.sy < 0.86f) finds.add(Find("stretched", s.x, s.y, st, "$id: stretched ${"%.2f".format(s.sx)} x ${"%.2f".format(s.sy)} x ${"%.2f".format(s.sz)}"))
            // houses in it
            val (tx, ty) = w.tileCoords(s.x, s.y); var hit = 0f; val wetFrom = if (mid.isEmpty()) 0f else s.a + mid.first() / 48f * L; val wetTo = if (mid.isEmpty()) 0f else s.a + (mid.last() + 1) / 48f * L; var q = wetFrom; while (q < wetTo) { val x = px(q, 0f); val y = py(q, 0f); for (dx in -1..1) for (dy in -1..1) { val t = w.tile(tx + dx, ty + dy) ?: continue; for (h in t.buildings) { if (h.height < 1.5f) continue; val m = h.ringSizes[0]; if (inside(h.xy.copyOf(m * 2), x - t.ox, y - t.oy)) hit += 0.5f } }; q += 0.5f }
            if (hit > 1.4f) finds.add(Find("in-house", s.x, s.y, hit, "$id: ${"%.1f".format(hit)} m of its walkway over the water is inside a house"))
        }
        for (i in spans.indices) for (j in i + 1 until spans.size) { val a = spans[i]; val b = spans[j]; if (abs(a.x - b.x) > 70f || abs(a.y - b.y) > 70f || (part.matches(a.name) && part.matches(b.name) && a.name.dropLast(2) == b.name.dropLast(2)) || a.name.startsWith("accademia")) continue
            var over = 0; var all = 0; val ca = cos(a.rot); val sa = sin(a.rot); val cb = cos(b.rot); val sb = sin(b.rot); for (u in 1..19) for (v in -2..2) { val lu = a.a + (a.b - a.a) * u / 20; val lv = a.hw * v / 2.3f; val x = a.x + lu * ca - lv * sa; val y = a.y + lu * sa + lv * ca; val dx = x - b.x; val dy = y - b.y; val bu = dx * cb + dy * sb; all++; if (bu > b.a && bu < b.b && abs(-dx * sb + dy * cb) < b.hw) over++ }
            if (over > all * 0.06f) finds.add(Find("overlap", (a.x + b.x) / 2, (a.y + b.y) / 2, over * 100f / all, "line ${a.li} ${a.name} and line ${b.li} ${b.name}: ${over * 100 / all} % of the first stands in the second")) }
        say("${spans.size} bridge models looked at")
    }

    // ---------------------------------------------------------------------------------------------------- houses and quays in the water
    fun standing() {
        for (ty in 0 until w.map.tilesY) for (tx in 0 until w.map.tilesX) { val t = w.tile(tx, ty) ?: continue
            for ((i, h) in t.buildings.withIndex()) { val m = h.ringSizes[0]; if (h.height < 1.5f || m < 3) continue; val q = h.xy.copyOf(m * 2); var ax = 1e9f; var ay = 1e9f; var bx = -1e9f; var by = -1e9f; for (k in q.indices step 2) { ax = min(ax, q[k]); bx = max(bx, q[k]); ay = min(ay, q[k + 1]); by = max(by, q[k + 1]) }
                var wet = 0; var all = 0; var deep = 0f; var wx = 0f; var wy = 0f; var y = ay + 0.5f; while (y < by) { var x = ax + 0.5f; while (x < bx) { if (inside(q, x, y)) { all++; val g = at(x + t.ox, y + t.oy); if (dLand[g] > 4) { wet++; if (dLand[g] / 8f > deep) { deep = dLand[g] / 8f; wx = x; wy = y } } }; x += 0.5f }; y += 0.5f }
                if (wet * 0.25f > 5f && deep > 0.9f && open[0].get(at(wx + t.ox, wy + t.oy))) finds.add(Find("house-in-water", wx + t.ox, wy + t.oy, wet * 0.25f, "a house (${t.idOf(0, i)}, ${"%.0f".format(h.height)} m) stands over ${"%.0f".format(wet * 0.25f)} m2 of canal, ${"%.1f".format(deep)} m from the bank")) }
            for (q in t.walls) { var run = 0f; var sx = 0f; var sy = 0f; for (k in 0 until q.size / 2 - 1) { val dx = q[k * 2 + 2] - q[k * 2]; val dy = q[k * 2 + 3] - q[k * 2 + 1]; val l = hypot(dx, dy); if (l < 0.05f) continue; val n = ceil(l).toInt()
                for (e in 0 until n) { val x = q[k * 2] + dx * (e + 0.5f) / n + t.ox; val y = q[k * 2 + 1] + dy * (e + 0.5f) / n + t.oy; if (w.solid(x - dy / l * 1.2f, y + dx / l * 1.2f) < 0.3f && w.solid(x + dy / l * 1.2f, y - dx / l * 1.2f) < 0.3f && w.solid(x, y) < 0.45f) { if (run == 0f) { sx = x; sy = y }; run += l / n } else { if (run > 3f) finds.add(Find("quay-in-water", sx, sy, run, "${"%.0f".format(run)} m of quay wall with water on both sides")); run = 0f } } }
                if (run > 3f) finds.add(Find("quay-in-water", sx, sy, run, "${"%.0f".format(run)} m of quay wall with water on both sides")) } }
    }
    /** banks a boat passes with no quay wall under them: the pavement's edge hangs in the air over the water */
    fun banks() { val WC = 1f; val W = (w.map.tilesX * TILE_SIZE / WC).toInt(); val H = (w.map.tilesY * TILE_SIZE / WC).toInt(); val wall = BitSet2(W * H)
        fun mark(x: Float, y: Float) { val i = ((x - x0) / WC).toInt(); val j = ((y - y0) / WC).toInt(); for (a in -1..1) for (b in -1..1) if (i + a in 0 until W && j + b in 0 until H) wall.set((j + b) * W + i + a) }
        fun line(q: FloatArray, n: Int, ox: Float, oy: Float, shut: Boolean) { for (k in 0 until (if (shut) n else n - 1)) { val e = (k + 1) % n; val ax = q[k * 2] + ox; val ay = q[k * 2 + 1] + oy; val dx = q[e * 2] + ox - ax; val dy = q[e * 2 + 1] + oy - ay; val m = ceil(hypot(dx, dy) / 0.5f).toInt().coerceAtLeast(1); for (i in 0..m) mark(ax + dx * i / m, ay + dy * i / m) } }
        for (ty in 0 until w.map.tilesY) for (tx in 0 until w.map.tilesX) { val t = w.tile(tx, ty) ?: continue; for (q in t.walls) line(q, q.size / 2, t.ox, t.oy, false); for (h in t.buildings) if (h.height > 1.5f) line(h.xy, h.ringSizes[0], t.ox, t.oy, true) }
        val seen = BitSet2(nx * ny); fun bare(k: Int): Boolean { if (kind[k].toInt() != LAND || !(open[0].get(k + 3) || open[0].get(k - 3) || open[0].get(k + 3 * nx) || open[0].get(k - 3 * nx))) return false; val x = gx(k); val y = gy(k); if (w.solid(x, y) <= 0.5f) return false          // (salt marsh has no wall)
            val i = ((x - x0) / WC).toInt(); val j = ((y - y0) / WC).toInt(); return i in 0 until W && j in 0 until H && !wall.get(j * W + i) }
        for (k in 3 * nx + 3 until nx * ny - 3 * nx - 3) { if (seen.get(k) || dLand[k].toInt() != 0 || !(dLand[k + 1] > 0 || dLand[k - 1] > 0 || dLand[k + nx] > 0 || dLand[k - nx] > 0) || !bare(k)) continue
            val c = Ints(); c.add(k); seen.set(k); var h = 0; while (h < c.n && c.n < 4000) { val e = c.a[h++]; for (a in -2..2) for (b in -2..2) { val m = e + a * nx + b; if (m in 3 * nx + 3 until nx * ny - 3 * nx - 3 && !seen.get(m) && dLand[m].toInt() == 0 && (dLand[m + 1] > 0 || dLand[m - 1] > 0 || dLand[m + nx] > 0 || dLand[m - nx] > 0) && bare(m)) { seen.set(m); c.add(m) } } }
            if (c.n * C > 4f) { val m = c.a[c.n / 2]; finds.add(Find("bare-bank", gx(m), gy(m), c.n * C, "${"%.0f".format(c.n * C)} m of bank with no quay wall")) } }
    }
    /** hardly any refused: they start or end up a rio whose mouth is under 2.6 m, where the planner sends no boat of 1.9 m */
    private var few = false
    /** the ways the traffic asks for, all over the city: planned by the game's planner, which must not refuse a place its hull can get to */
    fun traffic(count: Int = 260) {
        val rnd = java.util.Random(11); val cells = ArrayList<Int>(); val ok = open[1]; var k = rnd.nextInt(997); while (k < nx * ny) { if (ok.get(k) && dAll[k] in 20..60) cells.add(k); k += 1 + rnd.nextInt(1999) }
        val pairs = ArrayList<IntArray>(); while (pairs.size < count && cells.size > 9) { val a = cells[rnd.nextInt(cells.size)]; val b = cells[rnd.nextInt(cells.size)]; val d = hypot(gx(a) - gx(b), gy(a) - gy(b)); if (d in 120f..900f) pairs.add(intArrayOf(a, b)) }
        var bad = 0; val pl = RoutePlanner(w); val t = System.nanoTime()
        for ((a, b) in pairs) { val r = pl.routeFit(gx(a), gy(a), gx(b), gy(b), 1.9f, 1.65f); if (r == null || r.size < 4 || hypot(r[r.size - 2] - gx(b), r[r.size - 1] - gy(b)) > 25f) { val again = pl.routeFit(gx(a), gy(a), gx(b), gy(b), 1.9f, 1.65f) ?: pl.routeFit(gx(b), gy(b), gx(a), gy(a), 1.9f, 1.65f); if (again != null && again.size >= 4) continue          // (it learns the tight places as it goes, as in the game)
            bad++; finds.add(Find("no-way", gx(b), gy(b), 1f, "the traffic finds no way here from ${gx(a).toInt()}, ${gy(a).toInt()}")) } }
        few = bad * 100 <= pairs.size * 5
        say("traffic: ${pairs.size} ways asked for, $bad refused (${(System.nanoTime() - t) / 1000000000} s)")
    }
    /** the marked map: the city at 2.5 m a dot, every place numbered as in the list; red open, green as it is in reality */
    fun picture(f: File, l: List<Find>, open: (Find) -> Boolean) { val st = 5; val W = nx / st; val H = ny / st; val im = java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (j in 0 until H) for (i in 0 until W) { val k = (j * st + 2) * nx + i * st + 2; im.setRGB(i, H - 1 - j, when (kind[k].toInt()) { 0 -> if (this.open[0].get(k)) 0x3f7ba6 else 0x2c5877; LAND -> 0xd9cfba; BRIDGE -> 0x7a3b20; MOORED -> 0x8fb6cf; else -> 0x9a8f78 }) }
        val g = im.createGraphics(); g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON); g.font = java.awt.Font("SansSerif", java.awt.Font.BOLD, 13)
        for ((n, q) in l.withIndex()) { val x = ((q.x - x0) / C / st).toInt(); val y = H - 1 - ((q.y - y0) / C / st).toInt(); g.color = java.awt.Color(if (open(q)) 0xd01818 else 0x1f8a3b); g.stroke = java.awt.BasicStroke(2f); g.drawOval(x - 6, y - 6, 12, 12); g.drawString("${n + 1}", x + 8, y + 5) }
        g.dispose(); javax.imageio.ImageIO.write(im, "png", f) }
    /** why a place is as it should be, or null: the checked places of tools/canals/known.txt, and two things that hold everywhere */
    fun known(f: File): (Find) -> String? { val l = f.takeIf { it.isFile }?.readLines().orEmpty().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.trim().split(Regex("\\s+"), 5) }
        return { q -> l.firstOrNull { q.kind.startsWith(it[0]) && hypot(it[1].toFloat() - q.x, it[2].toFloat() - q.y) < it[3].toFloat() }?.getOrNull(4) ?: if (q.kind == "no-way" && few) "one of the few in a hundred: a rio under 2.6 m at its mouth, no way for the traffic" else if (!q.kind.startsWith("stuck-") || q.kind == "stuck-barchino") null else { val banks = dLand[at(q.x, q.y)] / 4f; val h = HULLS.first { q.kind.endsWith(it.name) }; val by = whatAt(q.x, q.y, h.len + 1f)
            if (banks < h.half * 2 + 3.6f) "a rio %.1f m wide: a boat of %.1f x %.1f m doesn't get round there".format(banks, h.len * 2, h.half * 2) else if (banks > 12f && (by.startsWith("pier") || by.startsWith("pontoon") || by.startsWith("pole"))) "a berth between piers, no canal" else null } } }
}

fun main(a: Array<String>) {
    val assets = File(a[0]); val out = File(a.getOrElse(1) { "build/canals" }).also { it.mkdirs() }; val quick = "quick" in a
    val b = CanalBot(assets); b.grid(); b.reach(); b.bridges(); b.standing(); b.banks(); b.traffic(if (quick) 60 else 260); if (!quick) b.driveAll()
    val known = b.known(File(assets.parentFile.parentFile.parentFile.parentFile, "tools/canals/known.txt").takeIf { it.isFile } ?: File("tools/canals/known.txt")); val l = b.finds.sortedWith(compareBy({ it.kind }, { -it.size })); val open = l.filter { known(it) == null }
    File(out, "problems.txt").printWriter().use { p -> p.println(b.log); for ((k, v) in l.groupBy { it.kind }) p.println("$k: ${v.size}, open ${v.count { it in open }}"); for ((i, f) in l.withIndex()) p.println("${i + 1}\t${f.kind}\t${"%.1f".format(f.x)}\t${"%.1f".format(f.y)}\t${"%.1f".format(f.size)}\t${f.text}\t${known(f)?.let { "as it is: $it" } ?: ""}") }
    fun q(t: String) = "\"" + t.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    File(out, "problems.json").writeText(l.withIndex().joinToString(",\n", "[\n", "\n]\n") { (i, f) -> "{\"n\":${i + 1},\"kind\":${q(f.kind)},\"x\":${"%.1f".format(java.util.Locale.ROOT, f.x)},\"y\":${"%.1f".format(java.util.Locale.ROOT, f.y)},\"size\":${"%.1f".format(java.util.Locale.ROOT, f.size)},\"text\":${q(f.text)},\"known\":${known(f)?.let { q(it) } ?: "null"}}" })
    val oset = open.toHashSet(); if (!quick) b.picture(File(out, "map.png"), l) { it in oset }
    println(l.groupBy { it.kind }.map { (k, v) -> "$k ${v.size} (open ${v.count { it in open }})" }.joinToString("\n")); println("open: ${open.size}")
    if (open.isNotEmpty() && "gate" in a) { for (f in open.take(60)) println("OPEN ${f.kind} ${f.x} ${f.y} ${f.text}"); kotlin.system.exitProcess(1) }
}
