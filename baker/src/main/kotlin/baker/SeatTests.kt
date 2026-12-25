// Where people can really be aboard of the traffic's hulls, off the meshes themselves: a flat place that carries them, room for the whole body
// and the head, legs over a lower floor when they sit. Makes the table core/NpcSeats (DBG=seats prints it) and is what checks it.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*
import kotlin.math.hypot

class HullRoom(m: FloatArray, private val C: Float = 0.1f) {
    private var x0 = 9e9f; private var x1 = -9e9f; private var y0 = 9e9f; private var y1 = -9e9f; private val nx: Int; private val ny: Int; private val h: Array<FloatArray>
    init { val n = m.size / 12; for (i in 0 until n) { x0 = min(x0, m[i * 12]); x1 = max(x1, m[i * 12]); y0 = min(y0, m[i * 12 + 1]); y1 = max(y1, m[i * 12 + 1]) }; nx = ((x1 - x0) / C).toInt() + 1; ny = ((y1 - y0) / C).toInt() + 1; val l = arrayOfNulls<ArrayList<Float>>(nx * ny)
        for (f in 0 until n / 3) { val o = f * 36; val ax = m[o]; val ay = m[o + 1]; val az = m[o + 2]; val bx = m[o + 12]; val by = m[o + 13]; val bz = m[o + 14]; val cx = m[o + 24]; val cy = m[o + 25]; val cz = m[o + 26]; val d = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy); if (abs(d) < 1e-9f) continue
            for (i in max(0, ((min(ax, min(bx, cx)) - x0) / C).toInt())..min(nx - 1, ((max(ax, max(bx, cx)) - x0) / C).toInt() + 1)) for (j in max(0, ((min(ay, min(by, cy)) - y0) / C).toInt())..min(ny - 1, ((max(ay, max(by, cy)) - y0) / C).toInt() + 1)) { val x = x0 + i * C; val y = y0 + j * C; val u = ((by - cy) * (x - cx) + (cx - bx) * (y - cy)) / d; val w = ((cy - ay) * (x - cx) + (ax - cx) * (y - cy)) / d
                if (u < -1e-4f || w < -1e-4f || u + w > 1.0001f) continue; (l[j * nx + i] ?: ArrayList<Float>().also { l[j * nx + i] = it }).add(u * az + w * bz + (1f - u - w) * cz) } }
        h = Array(nx * ny) { l[it]?.sorted()?.toFloatArray() ?: FloatArray(0) } }
    private fun cell(x: Float, y: Float): FloatArray? { val i = ((x - x0) / C).roundToInt(); val j = ((y - y0) / C).roundToInt(); return if (i in 0 until nx && j in 0 until ny) h[j * nx + i] else null }
    /** every surface there, low to high */ fun at(x: Float, y: Float): FloatArray = cell(x, y) ?: FloatArray(0)
    /** nothing between two heights round (x, y) */ fun clear(x: Float, y: Float, a: Float, b: Float, r: Float): Boolean { for ((u, v) in RING) { val c = cell(x + u * r, y + v * r) ?: continue; if (c.any { it in a..b }) return false }; return true }
    /** something there to be on */ fun carries(x: Float, y: Float, z: Float): Boolean = RING.count { (u, v) -> cell(x + u * 0.1f, y + v * 0.1f)?.any { abs(it - z) < 0.06f } == true } >= 6
    fun head(q: NpcBoats.Rider) = if (q.stand) clear(q.x, q.y, q.z + 1.0f, q.z + 1.74f, 0.08f) else clear(q.x, q.y, q.z + 0.30f, q.z + 0.88f, 0.06f)
    fun held(q: NpcBoats.Rider) = RING.count { (u, v) -> cell(q.x + u * 0.12f, q.y + v * 0.12f)?.any { abs(it - q.z) < 0.14f } == true } >= 3
    /** all the places there are: stand 1 / sit 0, x, y, z, how good */
    fun places(): List<FloatArray> { val o = ArrayList<FloatArray>(); for (j in 0 until ny) for (i in 0 until nx) { val x = x0 + i * C; val y = y0 + j * C; for (z in h[j * nx + i]) { if (z < -0.35f || z > 1.15f || !carries(x, y, z)) continue; val edge = min(y - (y0), y1 - y)
        if (edge < 0.28f) continue; if (clear(x, y, z + 0.35f, z + 1.76f, 0.16f)) o.add(floatArrayOf(1f, x, y, z, 0f))
        if (clear(x, y, z + 0.14f, z + 0.90f, 0.16f)) { val f = cell(x + 0.42f, y)?.filter { it < z - 0.12f && it > z - 0.62f }?.maxOrNull(); val leg = f != null && clear(x + 0.42f, y, f + 0.1f, z + 0.4f, 0.08f); if (leg) o.add(floatArrayOf(0f, x, y, z, 1f)) else if (clear(x + 0.4f, y, z + 0.14f, z + 0.5f, 0.1f)) o.add(floatArrayOf(0f, x, y, z, 0f)) } } }; return o }
    companion object { private val RING = listOf(0f to 0f, 1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f, 0.7f to 0.7f, -0.7f to 0.7f, 0.7f to -0.7f, -0.7f to -0.7f) }
}

fun seatTests(assets: File, test: (String, () -> String) -> Unit) {
    val cat = BoatCatalog(File(assets, "boats/catalog.txt").readLines()); val rooms = HashMap<String, HullRoom?>(); fun room(n: String) = rooms.getOrPut(n) { File(assets, "boats/parts/hull_$n.mesh").takeIf { it.isFile }?.inputStream()?.let { HullRoom(FleetBake.readMesh(it)) } }
    if (System.getenv("DBG") == "seats") {
        val done = HashSet<String>(); val r = java.util.Random(1L)
        for (v in cat.variants) { if (v.covered || !done.add(v.model) || PoliceFleet.crew(v, listOf(NpcCatalog.pick(12, r))) != null) continue; val hr = room(v.model) ?: continue; val was = NpcBoats.seat0(v, NpcCatalog.pick(12, r), r); val g = was[0]; val all = hr.places(); val low = all.minOfOrNull { it[3] } ?: 0f; val out = ArrayList<FloatArray>(); val ok = hr.head(g) && hr.held(g); val every = (0 until 40).flatMap { NpcBoats.seat0(v, NpcCatalog.pick(12, r), r) }; if (every.all { hr.head(it) && hr.held(it) }) continue; val oar = v.propulsion == "row" && v.model != "kayak"
            if (ok) out.add(floatArrayOf(if (g.stand) 1f else 0f, g.x, g.y, g.z, 0f)) else all.minByOrNull { hypot(it[1] - g.x, it[2] - g.y) + (if (g.stand == (it[0] > 0.5f)) 0f else if (oar) 9f else 0.35f) + max(0f, -0.05f - it[3]) * 1.2f + (if (it[0] < 0.5f && it[4] < 0.5f) 0.5f else 0f) + (if (it[0] > 0.5f) max(0f, it[3] - max(low, 0.1f) - 0.3f) * 1.5f else 0f) }?.let { out.add(it) }
            val x0 = out.firstOrNull()?.get(1) ?: 0f
            for (k in 0..1) all.filter { q -> q[0] < 0.5f && out.all { hypot(it[1] - q[1], it[2] - q[2]) > 0.62f } }.minByOrNull { (if (it[4] > 0.5f) 0f else 1.2f) + abs(it[1] - x0) * 0.22f + max(0f, it[3] - 0.7f) * 1.5f + max(0f, 0.1f - it[3]) * 1.5f + (if (it[1] > x0 + 0.2f && g.stand) 0.3f else 0f) }?.let { out.add(it) }
            val mine = every.filter { hr.head(it) && hr.held(it) }.map { "${it.x} ${it.y} ${it.z}" }.distinct(); println("SEAT \"${v.model}\" to floatArrayOf(" + out.joinToString(", ") { q -> "${q[0].toInt()}f, ${"%.2f".format(q[1])}f, ${"%.2f".format(q[2])}f, ${"%.2f".format(q[3])}f" } + "),   // ${if (ok) "as it was" else "was ${g.x} ${g.y} ${g.z}, moved %.2f".format(hypot(g.x - x0, g.y - (out.firstOrNull()?.get(2) ?: 0f)))}") }
    }
    test("aboard: a rider walks about the launch from either place, never over the side or through somebody, and finds the way back") {
        val d = Decks(File(assets, "boats/police/launch_1.mesh").inputStream().use { FleetBake.readMesh(it) }, 12); val b = d.box; val say = StringBuilder()
        for ((sx, sy) in listOf(-1.95f to 0.58f, -1.95f to -0.58f, 0.1f to 0.1f)) { val cells = HashSet<Int>(); var longest = 0f; for (seed in 1L..12L) { val w = DeckWalk(d, sx, sy); need1(w.on) { "nowhere to stand up at $sx $sy" }; val r = java.util.Random(seed); val him = floatArrayOf(-2.4f, -0.2f); var a = 0f; var u = 0f; val dt = if (seed % 2 == 0L) 1f / 60f else 1f / 24f
            for (k in 0 until (40f / dt).toInt()) { if (k % (2f / dt).toInt() == 0) { a = r.nextFloat() * 6.28f; u = if (r.nextInt(5) == 0) 0f else 1f }; val x = w.x; val y = w.y; val z = w.z; val far = hypot(x - him[0], y - him[1]); w.step(dt, u, 0f, a, listOf(him)); cells.add((w.x * 3).roundToInt() * 100 + (w.y * 3).roundToInt()); val s = hypot(w.x - x, w.y - y); need1(s <= DeckWalk.PACE * dt * 1.02f && abs(w.z - z) <= 1.6f * dt) { "a leap of $s" }; need1(d.stands(w.x, w.y) && abs(w.y - b[1]) < b[3] && (hypot(w.x - him[0], w.y - him[1]) > 0.4f || far <= hypot(w.x - him[0], w.y - him[1]) + 1e-4f)) { "at ${w.x} ${w.y}" } }
            w.home(); var t = 0f; while (w.on && t < 40f) { w.step(dt, 0f, 0f, 0f, emptyList()); t += dt }; need1(!w.on) { "never back at $sx $sy" }; longest = max(longest, t) }
            say.append("from %.1f %.1f: %d places of 33 cm, back in %.0f s at most; ".format(sx, sy, cells.size, longest)) }; say.toString() }
    test("police: whoever is stopped is seen by the officer who talks to them: beside them, or out on their deck") {
        val seen = HashSet<String>(); var by = 0; var reach = 0; val out = ArrayList<String>(); val no = ArrayList<String>()
        for (v in cat.variants) { if (v.covered || v.base == "gondola" || !seen.add(v.model)) continue; val f = File(assets, "boats/parts/hull_${v.model}.mesh"); if (!f.isFile) continue; val d = Decks(f.inputStream().use { FleetBake.readMesh(it) }, 12)
            val q = NpcBoats.seat(v, NpcCatalog.pick(12, java.util.Random(3)), java.util.Random(3)).first(); val eye = q.z + (if (q.stand) 1.58f else 0.72f)
            for (side in floatArrayOf(1f, -1f)) { var w: List<FloatArray>? = null; for (more in floatArrayOf(0f, 0.6f, 1.3f)) { w = d.way(side, -2.55f - more, -1.45f + more, q.x, q.y, 0.85f, listOf(floatArrayOf(q.x, q.y)), eye); if (w != null) break }
                if (w != null) { by++; val e = w.last(); need1(d.sight(e[0], e[1], e[2] + 1.62f, q.x, q.y, eye)) { "${v.model}: a wall between them" } } else { val o = d.outside(side); val b = d.box; if (o == null || !d.sight(-1.95f, b[1] + side * (b[3] + 0.9f), 1.98f, o[0], o[1], o[2] + 1.58f)) no.add(v.model) else { out.add(v.model); if (listOf(0f, 0.6f, 1.3f).any { m -> d.way(side, -2.55f - m, -1.45f + m, o[0], o[1], 0.85f, listOf(floatArrayOf(o[0], o[1])), o[2] + 1.58f) != null }) reach++ } } } }
        need1(no.size <= seen.size / 12) { "nobody to be seen: $no" }; "$by times beside them, ${out.size} come out, $reach of them can be walked up to (${out.distinct()}), hidden $no" }
    test("people: nobody aboard of any boat of the traffic has their head through a roof or stands on nothing") {
        val bad = java.util.TreeSet<String>(); var n = 0; val r = java.util.Random(3L)
        for (v in cat.variants) { if (v.covered) continue; val hr = room(v.model) ?: continue; for (t in 0 until 8) { val type = NpcCatalog.pick(12, r); for ((i, q) in (PoliceFleet.crew(v, listOf(type)) ?: NpcBoats.seat(v, type, r)).withIndex()) { n++; if (!hr.head(q)) bad.add("${v.model} #$i ${if (q.stand) "stands" else "sits"} at ${q.x} ${q.y} ${q.z}: no room for the head"); if (!hr.held(q)) bad.add("${v.model} #$i at ${q.x} ${q.y} ${q.z}: nothing under them") } } }
        if (System.getenv("DBG") != null) for (b in bad) println("BAD $b"); need1(bad.isEmpty()) { "${bad.size}: ${bad.take(30)}" }; "$n people in ${rooms.size} hulls" }
}
private fun need1(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }
