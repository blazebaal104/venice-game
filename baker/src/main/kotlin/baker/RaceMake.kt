// The races' courses out of the hand-written way points (tools/race/courses.txt): finds the way through the water as the game has it (piers, moored
// boats, bridges, barene), rounds it, keeps it clear of everything, puts the gates and the grid, says which stretches are canals.
// java ... baker.RaceMakeKt ASSETS tools/race/courses.txt tools/play/courses.js [only]     writes assets/race/routes.txt and the referee's copy
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*
import kotlin.math.hypot

class RaceMaker(val w: Waters) {
    private val planner = RoutePlanner(w.world); val notes = ArrayList<String>(); private val marks = ArrayList<FloatArray>()
    fun left(x: Float, y: Float, h: Float, most: Float = 70f) = w.ray(x, y, -sin(h), cos(h), most)
    fun right(x: Float, y: Float, h: Float, most: Float = 70f) = w.ray(x, y, sin(h), -cos(h), most)
    private fun way(p: FloatArray, loop: Boolean, id: String): ArrayList<FloatArray> {
        val o = ArrayList<FloatArray>(); val n = p.size / 2
        // the way points on free water first
        val q = Array(n) { k -> var x = p[k * 2]; var y = p[k * 2 + 1]; if (w.room(x, y) < 3f) { var b = w.room(x, y); var bx = x; var by = y; for (r in 2..60 step 2) { for (a in 0 until 24) { val u = x + cos(a * .2618f) * r; val v = y + sin(a * .2618f) * r; val z = w.room(u, v); if (z > b + .3f) { b = z; bx = u; by = v } }; if (b >= 3f) break }; if (hypot(bx - x, by - y) > 25f) notes.add("$id: way point ${x.toInt()},${y.toInt()} moved ${hypot(bx - x, by - y).toInt()} m"); x = bx; y = by }; floatArrayOf(x, y) }
        for (k in 0 until (if (loop) n else n - 1)) { val a = q[k]; val b = q[(k + 1) % n]; val l = hypot(b[0] - a[0], b[1] - a[1])
            val r = if ((0..(l / 3f).toInt()).all { val f = it * 3f / l; w.room(a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f) > 5f }) floatArrayOf(a[0], a[1], b[0], b[1]) else planner.routeFit(a[0], a[1], b[0], b[1], 2.7f, 2.0f) ?: throw IllegalStateException("$id: no way from ${a[0].toInt()},${a[1].toInt()} to ${b[0].toInt()},${b[1].toInt()}")
            if (RoutePlanner.length(r) > l * 1.9f + 60f) notes.add("$id: ${a[0].toInt()},${a[1].toInt()} -> ${b[0].toInt()},${b[1].toInt()} goes a long way round (${RoutePlanner.length(r).toInt()} m for ${l.toInt()})")
            for (i in 0 until r.size / 2) if (o.isEmpty() || hypot(o.last()[0] - r[i * 2], o.last()[1] - r[i * 2 + 1]) > .5f) o.add(floatArrayOf(r[i * 2], r[i * 2 + 1])) }
        return o
    }
    private fun even(o: List<FloatArray>, step: Float, loop: Boolean): ArrayList<FloatArray> { val r = ArrayList<FloatArray>(); val l = if (loop && hypot(o[0][0] - o.last()[0], o[0][1] - o.last()[1]) > .5f) o + listOf(o[0]) else o; var tot = 0f; for (i in 1 until l.size) tot += hypot(l[i][0] - l[i - 1][0], l[i][1] - l[i - 1][1]); val n = max(4, (tot / step).roundToInt()); var i = 0; var at = 0f
        for (k in 0..n) { val d = tot * k / n; while (i < l.size - 2 && at + hypot(l[i + 1][0] - l[i][0], l[i + 1][1] - l[i][1]) < d) { at += hypot(l[i + 1][0] - l[i][0], l[i + 1][1] - l[i][1]); i++ }; val e = max(1e-3f, hypot(l[i + 1][0] - l[i][0], l[i + 1][1] - l[i][1])); val f = ((d - at) / e).coerceIn(0f, 1f); r.add(floatArrayOf(l[i][0] + (l[i + 1][0] - l[i][0]) * f, l[i][1] + (l[i + 1][1] - l[i][1]) * f)) }
        if (loop) r.removeAt(r.size - 1); return r }
    /** rounded, and away from the banks */
    private fun relax(o0: List<FloatArray>, loop: Boolean, times: Int): List<FloatArray> {
        var o = even(o0, 4f, loop); repeat(times) { t -> val n = o.size; val q = ArrayList<FloatArray>(n)
            for (i in 0 until n) { if (!loop && (i == 0 || i == n - 1)) { q.add(o[i]); continue }; val a = o[(i + n - 1) % n]; val b = o[(i + 1) % n]; var x = o[i][0]; var y = o[i][1]; x += ((a[0] + b[0]) / 2 - x) * .5f; y += ((a[1] + b[1]) / 2 - y) * .5f
                val rm = w.room(x, y); if (rm < 11f) { val gx = w.room(x + 1.6f, y) - w.room(x - 1.6f, y); val gy = w.room(x, y + 1.6f) - w.room(x, y - 1.6f); val g = hypot(gx, gy); if (g > .05f) { val push = min(1.2f, (11f - rm) * .12f) * (if (rm < 4f) 1.6f else 1f); x += gx / g * push; y += gy / g * push } }
                q.add(if (w.room(x, y) > .8f || w.room(x, y) >= w.room(o[i][0], o[i][1])) floatArrayOf(x, y) else o[i]) }
            o = if (t % 12 == 11) even(q, 4f, loop) else q }
        return even(o, 4f, loop) }
    fun make(line: String): RaceRoute {
        val f = line.split('|'); val id = f[0]; val kind = RaceRoute.Kind.valueOf(f[4]); val hard = f[5].toInt(); val laps = f[6].toInt(); var seats = f[7].toInt(); val loop = 'o' in f[8]; val night = 'n' in f[8]; val champ = Regex("c(\\d)").find(f[8])?.groupValues?.get(1)?.toInt() ?: 0; val hour = Regex("@([\\d.]+)").find(f[8])?.groupValues?.get(1)?.toFloat() ?: Float.NaN; val p = f[9].trim().split(' ').flatMap { it.split(',') }.map { it.toFloat() }.toFloatArray(); val slalom = id == "slalom" || id == "trifoglio"
        var o = relax(way(p, loop, id), loop, if (slalom) 60 else 150)
        // the start: on a stretch that is straight and has room for the grid behind it. A circuit begins at its first way point, or a little later; a run has its grid first
        val rowsM = 10.5f; fun head(l: List<FloatArray>, i: Int): Float { val n = l.size; val a = l[if (loop) (i + n - 2) % n else max(0, i - 2)]; val b = l[if (loop) (i + 2) % n else min(n - 1, i + 2)]; return atan2(b[1] - a[1], b[0] - a[0]) }
        fun bridge(x: Float, y: Float, pad: Float) = Obstacles.headroom.any { hypot(it[0] - x, it[1] - y) < pad + min(it[3], 12f) * .3f }
        /** side by side behind the line at point i, [cols] in a row (more rows only where the water is too narrow): the boats, how far the row's middle is off the course (left +), half its width */
        fun gridAt(i: Int, seats: Int, cols: Int): Pair<List<FloatArray>, FloatArray>? { val h = head(o, i); val ch = cos(h); val sh = sin(h); val rows = (seats + cols - 1) / cols
            // (straight behind the line: that far back the course has to be straight)
            var d = 0f; var j = i; while (d < 10f + rows * rowsM) { if (!loop && j <= 0) return null; val a = o[(j + o.size) % o.size]; val b = o[(j - 1 + o.size) % o.size]; d += hypot(a[0] - b[0], a[1] - b[1]); j--; if (abs(Traffic.wrap(head(o, (j + o.size) % o.size) - h)) > .45f) return null }
            for (gap in floatArrayOf(4.6f, 4.1f, 3.6f)) for (off in floatArrayOf(0f, 3f, -3f, 6f, -6f, 10f, -10f)) { val g = ArrayList<FloatArray>()
                for (k in 0 until seats) { val row = k / cols; val inRow = min(cols, seats - row * cols); val q = k % cols; val lat = (if (inRow % 2 == 1) (if (q % 2 == 1) (q + 1) / 2 else -(q / 2)).toFloat() else (if (q % 2 == 0) q / 2 + .5f else -(q / 2 + .5f))) * gap + off; val back = 9f + row * rowsM
                    val x = o[i][0] - ch * back - sh * lat; val y = o[i][1] - sh * back + ch * lat; if (w.hull(x, y, h, 4.9f, 1.4f) < .4f || bridge(x, y, 8f)) break; g.add(floatArrayOf(x, y, h)) }
                if (g.size == seats) return g to floatArrayOf(off, (cols - 1) / 2f * gap + 2.2f) }
            return null }
        var at = -1; var grid: List<FloatArray>? = null
        var row = floatArrayOf(0f, 0f); val from = if (loop) 0 else 8
        // where most of them stand side by side; of equal places the first
        while (at < 0) { for (cols in seats downTo 1) { for (i in from until (if (id == "nottemurano") 40 else if (loop) o.size else o.size / 3)) { if (bridge(o[i][0], o[i][1], 14f) || w.room(o[i][0], o[i][1]) < 3f) continue; if (abs(Traffic.wrap(head(o, i) - head(o, (i + 14) % o.size))) > .6f) continue; val g = gridAt(i, seats, cols) ?: continue; at = i; grid = g.first; row = g.second; break }; if (at >= 0) { if (cols < seats) notes.add("$id: $cols of $seats in a row"); break } }
            if (at < 0) { seats--; if (seats < 3) throw IllegalStateException("$id: nowhere to put the grid"); notes.add("$id: only $seats fit on the grid") } }
        o = if (loop) o.subList(at, o.size) + o.subList(0, at) + listOf(o[at]) else o.subList(at, o.size); val n = o.size; val s = FloatArray(n); for (i in 1 until n) s[i] = s[i - 1] + hypot(o[i][0] - o[i - 1][0], o[i][1] - o[i - 1][1]); val h = FloatArray(n) { i -> val a = o[if (loop && i == 0) n - 2 else max(0, i - 1)]; val b = o[if (loop && i == n - 1) 1 else min(n - 1, i + 1)]; atan2(b[1] - a[1], b[0] - a[0]) }
        // narrow or not
        val wid = FloatArray(n) { left(o[it][0], o[it][1], h[it]) + right(o[it][0], o[it][1], h[it]) }; val canal = BooleanArray(n) { wid[it] < 96f }; fun fill(v: Boolean, m: Int) { var i = 0; while (i < n) { if (canal[i] != v) { i++; continue }; var j = i; while (j < n && canal[j] == v) j++; if (j - i < m && i > 0 && j < n) for (k in i until j) canal[k] = !v; i = j } }; fill(false, 22); fill(true, 12)
        val canals = ArrayList<FloatArray>(); run { var i = 0; while (i < n) { if (!canal[i]) { i++; continue }; var j = i; while (j < n && canal[j]) j++; canals.add(floatArrayOf(floor(s[i]), ceil(s[min(j, n - 1)]))); i = j } }
        // the gates: often in the canals, further apart outside, one after every bend; never under a bridge
        val gates = ArrayList<FloatArray>(); fun gate(i: Int): FloatArray { val x = o[i][0]; val y = o[i][1]; val l = left(x, y, h[i], 40f); val r = right(x, y, h[i], 40f); val most = if (slalom) 8f else if (canal[i]) 16f else 13f; val half = min(most, (l + r) / 2f - .9f); val shift = if (l + r < 2 * most + 2f) (l - r) / 2f else ((max(0f, half + 1f - r)) - max(0f, half + 1f - l)); return floatArrayOf(x - sin(h[i]) * shift, y + cos(h[i]) * shift, h[i], max(2.2f, half)) }
        run { val g = gate(0); val a = left(o[0][0], o[0][1], h[0], 60f); val b = right(o[0][0], o[0][1], h[0], 60f); val lo = max(-b + .9f, min(row[0] - row[1], -g[3] + (g[0] - o[0][0]) * -sin(h[0]) + (g[1] - o[0][1]) * cos(h[0]))); val hi = min(a - .9f, max(row[0] + row[1], g[3] + (g[0] - o[0][0]) * -sin(h[0]) + (g[1] - o[0][1]) * cos(h[0]))); val c = (lo + hi) / 2; gates.add(floatArrayOf(o[0][0] - sin(h[0]) * c, o[0][1] + cos(h[0]) * c, h[0], max(2.2f, (hi - lo) / 2))) }; var last = 0; var turn = 0f; val end = if (loop) s[n - 1] - 60f else s[n - 1] - 40f
        for (i in 1 until n) { turn += abs(Traffic.wrap(h[i] - h[i - 1])); if (s[i] > end) break; val d = s[i] - s[last]; val far = if (slalom) 110f else if (canal[i]) 125f else 270f; if ((d >= far || turn > .85f && d > (if (canal[i]) 45f else 60f)) && !bridge(o[i][0], o[i][1], 9f) && w.room(o[i][0], o[i][1]) > 2f) { gates.add(gate(i)); last = i; turn = 0f } }
        if (!loop) gates.add(gate(n - 1))
        // fewer points where it is straight
        val keep = BooleanArray(n); keep[0] = true; keep[n - 1] = true; fun thin(a: Int, b: Int) { if (b - a < 2) return; val ax = o[a][0]; val ay = o[a][1]; val ex = o[b][0] - ax; val ey = o[b][1] - ay; val e = max(1e-3f, hypot(ex, ey)); var m = -1f; var k = a; for (i in a + 1 until b) { val d = if (e < 1f) hypot(o[i][0] - ax, o[i][1] - ay) else abs((o[i][0] - ax) * ey - (o[i][1] - ay) * ex) / e; if (d > m) { m = d; k = i } }; if (m > .45f) { keep[k] = true; thin(a, k); thin(k, b) } }; thin(0, n - 1)
        val path = o.indices.filter { keep[it] }.flatMap { listOf(o[it][0], o[it][1]) }.toFloatArray()
        // the lowest bridge it goes under
        var air = 99f; for (b in Obstacles.headroom) { val c = cos(b[2]); val e = sin(b[2]); if (b[5] < air && o.any { val dx = it[0] - b[0]; val dy = it[1] - b[1]; abs(dx * c + dy * e) < b[3] && abs(-dx * e + dy * c) < b[4] + 2.5f }) air = b[5] }
        // where one signs up, and the people who watch: beside the course, on free water, clear of the grid and of each other
        fun off(x: Float, y: Float): Float { var d = 1e9f; for (i in 0 until o.size - 1) { val ax = o[i][0]; val ay = o[i][1]; val ex = o[i + 1][0] - ax; val ey = o[i + 1][1] - ay; val e2 = ex * ex + ey * ey; val k = if (e2 < 1e-3f) 0f else (((x - ax) * ex + (y - ay) * ey) / e2).coerceIn(0f, 1f); d = min(d, hypot(x - ax - ex * k, y - ay - ey * k)) }; return min(d, grid!!.minOf { hypot(it[0] - x, it[1] - y) }) }
        val taken = ArrayList<FloatArray>(); val s0 = gates[0]; val e0 = if (loop) null else gates.last()
        var mark = floatArrayOf(s0[0], s0[1], s0[2]); var best = -1e9f; for (r in 16..90 step 3) for (a in 0 until 36) { val x = s0[0] + cos(a * .1745f) * r; val y = s0[1] + sin(a * .1745f) * r; val rm = w.room(x, y); if (rm < 2.8f) continue; val d = off(x, y); if (d < min(9f, s0[3] + 2f)) continue; if (marks.any { hypot(it[0] - x, it[1] - y) < 26f }) continue; val q = min(rm, 9f) * 1.2f + min(d, 20f) * .8f - r * .28f; if (q > best) { best = q; mark = floatArrayOf(x, y, atan2(s0[1] - y, s0[0] - x)) } }
        if (best < -1e8f) notes.add("$id: no room for the mark"); marks.add(mark); taken.add(mark)
        val crowd = ArrayList<FloatArray>(); for (z in listOfNotNull(s0, e0)) { val most = if (loop) 7 else 4; var n1 = 0; val rnd = java.util.Random(id.hashCode().toLong()); val spots = ArrayList<FloatArray>(); for (r in 18..75 step 4) for (a in 0 until 40) spots.add(floatArrayOf(z[0] + cos(a * .157f + r) * r, z[1] + sin(a * .157f + r) * r, r + rnd.nextFloat() * 18f)); spots.sortBy { it[2] }
            for (q in spots) { if (n1 >= most) break; val d = off(q[0], q[1]); if (d < 14f || d > 48f) continue; if (taken.any { hypot(it[0] - q[0], it[1] - q[1]) < 11f }) continue; val h1 = atan2(z[1] - q[1], z[0] - q[0]) + (rnd.nextFloat() - .5f) * 1.6f; if (w.room(q[0], q[1]) < 5.5f) continue; val c = floatArrayOf(q[0], q[1], h1); crowd.add(c); taken.add(c); n1++ } }
        return RaceRoute(id, f[1], f[2], f[3], kind, hard, laps, seats, night, air, min(99f, wid.min()), path, gates, grid!!, canals, mark, crowd, champ, hour).let { r -> val q = FloatArray(3); RaceRoute(id, f[1], f[2], f[3], kind, hard, laps, seats, night, air, min(99f, wid.min()), path, gates, grid!!, canals, mark, crowd, champ, hour, (0..(r.lap / 12f).toInt()).joinToString("") { i -> (0..5).minOf { k -> r.point(min(r.lap, i * 12f + k * 2f), q); w.room(q[0], q[1]) }.toInt().coerceIn(0, 9).toString() }) }
    }
}
/** the referee's copy: gates, grid, lengths, nothing else */
fun raceJs(l: List<RaceRoute>) = buildString {
    fun n(v: Float, d: Int = 1) = "%.${d}f".format(java.util.Locale.US, v).trimEnd('0').trimEnd('.')
    append("// The races' courses as the referee knows them. Written by baker/RaceMake from tools/race/courses.txt: don't edit, run it again.\nexport const COURSES = {\n")
    for (r in l) append("  ${r.id}: { laps: ${r.laps}, seats: ${r.seats}, night: ${r.night}, ${if (r.champ > 0) "champ: ${r.champ}, " else ""}hard: ${r.hard}, len: ${n(r.length)}, par: ${n(r.par, 2)}, loop: ${r.loop}, canal: ${r.canals.isNotEmpty()}, air: ${n(r.air)},\n    pay: [${r.quota},${(1..4).joinToString(",") { r.prize(r.quota, it, 5).toString() }},${r.prize(0, 1, 1)},${RacePrize.fine(r.par, r.hard)}],\n    gates: [${r.gates.joinToString(",") { "[${n(it[0])},${n(it[1])},${n(it[2], 3)},${n(it[3])}]" }}],\n    grid: [${r.grid.joinToString(",") { "[${n(it[0])},${n(it[1])},${n(it[2], 3)}]" }}] },\n"); append("};\n") }

fun main(a: Array<String>) {
    val w = Waters(File(a[0])); val m = RaceMaker(w); val out = ArrayList<RaceRoute>(); val only = a.getOrNull(3)
    for (l in File(a[1]).readLines()) { if (l.isBlank() || l[0] == '#' || only != null && !l.startsWith(only)) continue
        try { val r = m.make(l); out.add(r); val lo = (0 until (r.lap / 2f).toInt()).minOf { val q = r.point(it * 2f, FloatArray(3)); w.room(q[0], q[1]) }
            println("%-16s %-7s %d  %5.0f m x%d  gates %2d  boats %d  air %4.1f  width %4.1f  room %4.1f  canal %3.0f%%  crowd ${r.crowd.size}  par %4.0f s  fee %d  1st %d/%d".format(r.id, r.kind, r.hard, r.lap, r.laps, r.gates.size, r.seats, r.air, r.wide, lo, r.canals.sumOf { (it[1] - it[0]).toDouble() } / r.lap * 100, r.par, r.quota / 100, r.prize(0, 1, 4) / 100, r.prize(r.quota, 1, 4) / 100)) }
        catch (e: Exception) { println("!! ${e.message ?: e}") } }
    m.notes.forEach { println("   $it") }
    if (only == null) { File(a[0], "race/routes.txt").writeText("# The races' courses. Made by baker/RaceMake from tools/race/courses.txt (read core/RaceRoutes.kt); don't edit by hand.\n" + out.joinToString("") { it.write() }); File(a[2]).writeText(raceJs(out)) }
}
