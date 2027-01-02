package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** the workshop's trim tabs (core/TrimTabs): on every hull they are screwed to the transom, touch nothing in their whole travel, stay clear of every motor however it is steered, trimmed and tilted, and do what they should */
fun tabTests(assets: File, world: WorldMap, test: (String, () -> String) -> Unit) {
    val S = 12
    fun mesh(n: String) = File(assets, n).inputStream().use { FleetBake.readMesh(it) }
    /** the hull in its metres, the starter's own motor taken off */
    fun hull(m: BoatModels.Model): FloatArray {
        if (m.id != "starter") return mesh("dealer/boats/${m.mesh}.mesh")
        val d = mesh("boat.mesh"); val o = ArrayList<Float>(d.size); var t = 0
        while (t + 3 * S <= d.size) { var motor = false; for (k in 0..2) { val x = d[t + k * S]; val y = d[t + k * S + 1]; if (x < 0.02f && (abs(y) < 0.24f || x < -0.02f && abs(y) < 0.36f)) motor = true }
            if (!motor) for (k in 0..2) for (i in 0 until S) { val v = d[t + k * S + i]; o.add(when (i) { 0 -> (if (v > 0f) v * Boat.KX else v) * Boat.SCALE; 1 -> v * Boat.KY * Boat.SCALE; 2 -> v * Boat.SCALE; else -> v }) }; t += 3 * S }
        return o.toFloatArray()
    }
    val hulls = HashMap<String, FloatArray>(); fun of(m: BoatModels.Model) = hulls.getOrPut(m.id) { hull(m) }
    /** points on the triangles, one every [g] m, of those that come within the box */
    fun dots(d: FloatArray, g: Float, keep: (Float, Float, Float) -> Boolean): FloatArray { var o = FloatArray(30000); var n = 0; var t = 0
        while (t + 3 * S <= d.size) { val a = t; val b = t + S; val c = t + 2 * S; t += 3 * S
            val m = max(hypot(hypot(d[b] - d[a], d[b + 1] - d[a + 1]), d[b + 2] - d[a + 2]), max(hypot(hypot(d[c] - d[a], d[c + 1] - d[a + 1]), d[c + 2] - d[a + 2]), hypot(hypot(d[c] - d[b], d[c + 1] - d[b + 1]), d[c + 2] - d[b + 2]))); val k = ceil(m / g).toInt().coerceIn(1, 400)
            for (i in 0..k) for (j in 0..(k - i)) { val u = i.toFloat() / k; val v = j.toFloat() / k; val w = 1f - u - v; val x = d[a] * w + d[b] * u + d[c] * v; val y = d[a + 1] * w + d[b + 1] * u + d[c + 1] * v; val z = d[a + 2] * w + d[b + 2] * u + d[c + 2] * v; if (!keep(x, y, z)) continue; if (n + 3 > o.size) o = o.copyOf(o.size * 2); o[n++] = x; o[n++] = y; o[n++] = z } }
        return o.copyOf(n) }
    /** the moving parts as boxes in their own frames: matrix, and the box x0 x1 y0 y1 z0 z1 */
    fun parts(f: TrimTabs.Fit, side: Float, t: Float): List<Pair<FloatArray, FloatArray>> { val w = hypot(f.y1 - f.y0, f.z1 - f.z0) / 2f; val p = FloatArray(16); val b = FloatArray(16); val r = FloatArray(16); TrimTabs.plate(f, side, t, p); TrimTabs.barrel(f, side, t, b); TrimTabs.rod(f, side, t, r)
        return listOf(p to floatArrayOf(0f, f.chord, -w, w, -0.003f, 0.016f), b to floatArrayOf(-0.0215f, 0.0215f, -0.0215f, 0.0215f, -0.012f, TrimTabs.BARREL), r to floatArrayOf(-0.012f, 0.012f, -0.012f, 0.012f, -0.012f, TrimTabs.rod(f))) }
    fun gap(q: Pair<FloatArray, FloatArray>, x: Float, y: Float, z: Float): Float { val m = q.first; val b = q.second; val dx = x - m[12]; val dy = y - m[13]; val dz = z - m[14]; fun o(v: Float, a: Float, c: Float) = max(max(a - v, v - c), 0f)
        val u = o(dx * m[0] + dy * m[1] + dz * m[2], b[0], b[1]); val v = o(dx * m[4] + dy * m[5] + dz * m[6], b[2], b[3]); val w = o(dx * m[8] + dy * m[9] + dz * m[10], b[4], b[5]); return sqrt(u * u + v * v + w * w) }

    test("trim tabs: a place on every hull, hinge and brackets on the transom, nothing touched in the whole travel") {
        val out = ArrayList<String>(); val bad = ArrayList<String>()
        for (m in BoatModels.ALL) { val f = TrimTabs.of(m.id) ?: run { bad += "${m.id}: none"; null } ?: continue; val d = of(m)
            val pts = dots(d, 0.008f) { x, y, z -> x < f.x + 0.06f && x > f.x - 0.75f && abs(y) > f.y0 - 0.08f && abs(y) < f.y1 + 0.08f && z < f.top + 0.13f && z > min(f.z0, f.z1) - 0.2f }
            // the transom behind a point of the kit: the nearest skin to it
            fun skin(x: Float, y: Float, z: Float): Float { var b = 9f; var i = 0; while (i < pts.size) { b = min(b, (pts[i] - x).pow(2) + (pts[i + 1] - y).pow(2) + (pts[i + 2] - z).pow(2)); i += 3 }; return sqrt(b) }
            var loose = 0f; for (side in floatArrayOf(-1f, 1f)) { for (i in 0..8) { val u = i / 8f; loose = max(loose, skin(f.x, side * (f.y0 + (f.y1 - f.y0) * u), f.z0 + (f.z1 - f.z0) * u + 0.012f)) }
                val y = f.y0 + (f.y1 - f.y0) * f.out; for (a in floatArrayOf(-0.03f, 0.03f)) for (b in floatArrayOf(-0.034f, 0.034f)) loose = max(loose, skin(f.topX, side * (y + a), f.top + b)) }
            var near = 9f; var what = ""; for (side in floatArrayOf(-1f, 1f)) for (k in 0..10) { val t = k / 10f; val ps = parts(f, side, t)
                for ((n, q) in ps.withIndex()) { var i = 0; while (i < pts.size) { val x = pts[i]; val y = pts[i + 1]; val z = pts[i + 2]; i += 3
                    // (the hinge itself is on the transom; only what is behind it counts)
                    if (x > f.x - 0.012f && n == 0 || x > f.topX - 0.006f) continue; val g = gap(q, x, y, z); if (g < near) { near = g; what = "${listOf("plate", "barrel", "rod")[n]} side $side at $t: %.3f %.3f %.3f".format(x, y, z) } } } }
            val lo = TrimTabs.reach(f, 0f); val hi = TrimTabs.reach(f, 1f); val rod = TrimTabs.rod(f); val stroke = hi - lo
            if (loose > 0.016f) bad += "${m.id}: %.0f mm off the transom".format(loose * 1000); if (near < 0.012f) bad += "${m.id}: %.0f mm from the hull (%s)".format(near * 1000, what)
            if (rod > lo - 0.012f || lo < TrimTabs.BARREL + 0.012f || stroke < 0.03f) bad += "${m.id}: ram %.3f..%.3f rod %.3f".format(lo, hi, rod)
            if (f.y0 < 0.20f) bad += "${m.id}: ${f.y0} from the motor's middle"
            out += "${m.id} %.0f/%.0f/%.0f".format(loose * 1000, near * 1000, stroke * 1000) }
        check(bad.isEmpty()) { bad.joinToString("; ") }; "mm off the transom / from the hull / stroke: " + out.joinToString(", ") }

    test("trim tabs: no motor touches them: one and two, 20 to 450 hp, steered, trimmed, tilted, lifted") {
        val ob = dots(mesh("dealer/outboard.mesh"), 0.02f) { _, _, z -> z < 0.45f }; val own = dots(mesh("boat.mesh").let { d -> val o = ArrayList<Float>(); var t = 0; while (t + 3 * S <= d.size) { var e = true; for (k in 0..2) { val x = d[t + k * S]; val y = d[t + k * S + 1]; if (!(x < 0.02f && (abs(y) < 0.24f || x < -0.02f && abs(y) < 0.36f))) e = false }; if (e) for (k in 0 until 3 * S) o.add(if (k % S < 3) d[t + k] * Boat.SCALE else d[t + k]); t += 3 * S }; o.toFloatArray() }, 0.02f) { x, _, z -> z < 0.4f && x < -0.03f }
        val bad = ArrayList<String>(); val out = ArrayList<String>()
        for (m in BoatModels.ALL) { val f = TrimTabs.of(m.id)!!; val d = of(m); var lo = 9e9f; var zt = 0.3f; var i = 0; while (i < d.size) { lo = min(lo, d[i]); i += S }; i = 0; while (i < d.size) { if (d[i] < lo + 0.15f && abs(d[i + 1]) < 0.3f) zt = max(zt, d[i + 2]); i += S }; zt = min(zt, 1.1f)
            val starter = m.id == "starter"; val ex = if (starter) 0.02f * Boat.SCALE else lo + 0.02f; val ez = if (starter) 0.55f * Boat.SCALE else zt; val apart = if (starter) 0.42f * Boat.SCALE else 0.42f
            var near = 9f; var what = ""
            val sizes = WorkshopCatalog.setupsFor(m).filter { !it.first.inboard }.map { (it.first.hp / 115f).pow(1f / 3f).coerceIn(0.62f, 1.3f) to it.second } + ((m.maxHp / max(1, m.engines) / 115f).pow(1f / 3f).coerceIn(0.62f, 1.25f) to m.engines)
            val tabs = listOf(0f, 0.5f, 1f).map { parts(f, 1f, it) }
            fun sweep(pts: FloatArray, k: Float, ys: FloatArray, px: Float, pz: Float, sx: Float, x0: Float, z0: Float, n: Int) { for (jack in floatArrayOf(0f, 0.14f)) for (yaw in floatArrayOf(-Outboard.STEER, -0.28f, 0f, 0.28f, Outboard.STEER)) for (a in floatArrayOf(-0.05f, 0.15f, 0.35f, 0.7f, 1.15f)) { val c = cos(a); val s = sin(a); val cy = cos(yaw); val sy = sin(yaw); for (ey in ys) { var j = 0
                while (j < pts.size) { val rx = sx + (pts[j] - sx) * cy - pts[j + 1] * sy; val ry = (pts[j] - sx) * sy + pts[j + 1] * cy; val rz = pts[j + 2]; j += 3; val x = x0 + k * (px + (rx - px) * c + (rz - pz) * s); val y = ey + k * ry; val z = z0 + jack + k * (pz - (rx - px) * s + (rz - pz) * c)
                    if (x > f.x || x < f.x - 0.5f || y < f.y0 - 0.15f || y > f.y1 + 0.15f || z > f.top + 0.1f || z < min(f.z0, f.z1) - 0.25f) continue
                    for (ps in tabs) for ((q, part) in ps.withIndex()) { val g = gap(part, x, y, z); if (g < near) { near = g; what = "k %.2f x%d yaw %.2f leg %.2f jack %.2f part %d at %.2f %.2f %.2f".format(k, n, yaw, a, jack, q, x - f.x, y, z) } } } } } }
            for ((k, n) in sizes.distinct()) sweep(ob, k, if (n > 1) floatArrayOf(-apart, apart) else floatArrayOf(0f), 0.08f, 0.45f, 0.02f, ex, ez, n)
            if (starter) sweep(own, 1f, floatArrayOf(0f), -0.08f * Boat.SCALE, 0.55f * Boat.SCALE, -0.08f * Boat.SCALE, 0f, 0f, 1)
            if (near < 0.03f) bad += "${m.id}: %.0f mm (%s)".format(near * 1000, what); out += if (near > 1f) "${m.id} far" else "${m.id} %.0f".format(near * 1000) }
        check(bad.isEmpty()) { bad.joinToString("; ") }; "closest, mm: " + out.joinToString(", ") }

    // ---- what they do
    /** open water, room for a run of half a kilometre any way */
    val open by lazy { var p: FloatArray? = null; var r = 1000f; while (p == null && r < 6000f) { for (i in 0 until 48) { val x = cos(i * 0.131f) * r; val y = sin(i * 0.131f) * r; var ok = true; var q = 0f; while (ok && q < 620f) { for (k in 0 until 16) if (world.solid(x + cos(k * 0.3927f) * q, y + sin(k * 0.3927f) * q) > 0.3f) ok = false; q += 20f }; if (ok) { p = floatArrayOf(x, y); break } }; r += 250f }; p ?: error("no open water") }
    test("trim tabs: flush at rest and astern, down with the bow down, in with the bow up; the rams run soft and never jump") {
        fun settle(trim: Float, v: Float, thr: Float, low: Float = 0f): Float { val s = floatArrayOf(0.5f, 0f); repeat(600) { TrimTabs.ram(s, 0, TrimTabs.want(trim, v, thr, low), 1f / 60f) }; return s[0] }
        for (t in floatArrayOf(-1f, 0f, 1f)) check(abs(settle(t, 0f, 0f) - TrimTabs.FLUSH) < 0.01f) { "at rest, trim $t: ${settle(t, 0f, 0f)}" }
        check(abs(TrimTabs.angle(TrimTabs.FLUSH)) < 1e-4f); check(settle(-1f, -3f, -1f) < 0.01f) { "astern ${settle(-1f, -3f, -1f)}" }
        check(settle(-1f, 12f, 1f) > 0.97f); check(settle(1f, 12f, 1f) < 0.02f); var was = 2f; for (i in 0..20) { val a = settle(-1f + i * 0.1f, 12f, 1f); check(a <= was + 1e-3f) { "not down all the way: $i" }; was = a }
        // the low side goes down, the other comes in; each by itself
        check(settle(-0.3f, 12f, 1f, 0.1f) > settle(-0.3f, 12f, 1f) + 0.1f && settle(-0.3f, 12f, 1f, -0.1f) < settle(-0.3f, 12f, 1f) - 0.1f); check(settle(1f, 12f, 1f, 0.1f) > 0.1f && settle(1f, 12f, 1f, -0.1f) < 0.01f)
        val s = floatArrayOf(0f, 0f); var t = 0f; var vMax = 0f; var jerk = 0f; var v0 = 0f; while (s[0] < 0.97f && t < 5f) { TrimTabs.ram(s, 0, 1f, 1f / 60f); t += 1f / 60f; vMax = max(vMax, s[1]); jerk = max(jerk, abs(s[1] - v0)); v0 = s[1] }
        check(t in 0.8f..2f) { "all the way in $t s" }; check(vMax <= 1f); "all the way in %.1f s".format(t) }
    test("trim tabs: on the plane sooner, the bow lower, flatter in a turn and with people on one side, and nothing else changed") {
        val w = world; class R(var plane: Float = 0f, var bow: Float = 0f, var roll: Float = 0f, var top: Float = 0f, var yaw: Float = 0f)
        fun run(kit: Int, trim: Float, steer: Float = 0f, list: Float = 0f, secs: Float = 14f): R { val b = Boat(open[0], open[1], 0f); b.tabKit = kit; b.trim = trim; if (list != 0f) b.load(1f, 0f, list, 0f); val r = R(); var t = 0f; var n = 0; while (t < secs) { b.update(1f / 120f, 1f, if (t > 7f) steer else 0f, w); t += 1f / 120f; if (r.plane == 0f && b.surge > 12f) r.plane = t; if (t > secs - 3f) { r.bow += b.pitch; r.roll += b.roll; r.top += b.surge; r.yaw += b.yawRate; n++ }; check(b.z.isFinite() && abs(b.roll) < 0.39f) { "rolled over" } }; r.bow /= n; r.roll /= n; r.top /= n; r.yaw /= n; return r }
        val a = run(0, -1f); val b = run(2, -1f); check(b.plane < a.plane * 0.95f) { "on the plane in ${b.plane} s, without ${a.plane}" }; check(b.bow < a.bow - 0.015f) { "bow ${b.bow} without ${a.bow}" }
        val c = run(0, 0.05f); val d = run(2, 0.05f); check(abs(c.top - d.top) < 0.25f) { "top ${d.top} without ${c.top}" }
        val e = run(0, 0f, 0.8f); val f = run(2, 0f, 0.8f); check(abs(f.roll) < abs(e.roll) * 0.85f && abs(f.roll) > abs(e.roll) * 0.25f) { "turn: leans ${f.roll}, without ${e.roll}" }; check(abs(f.yaw) > abs(e.yaw) * 0.97f) { "turns less" }
        val g = run(0, 0f, 0f, 0.05f); val h = run(2, 0f, 0f, 0.05f); check(abs(h.roll) < abs(g.roll) * 0.6f) { "people aside: ${h.roll}, without ${g.roll}" }
        "to the plane %.2f s (%.2f without); bow %.1f° (%.1f°); in a turn %.1f° (%.1f°); people aside %.1f° (%.1f°)".format(b.plane, a.plane, b.bow * 57.3f, a.bow * 57.3f, f.roll * 57.3f, e.roll * 57.3f, h.roll * 57.3f, g.roll * 57.3f) }

    test("police notes: three in sight, the fourth brings the list down to it, the finger drags it, another stop starts empty") {
        val r = NoteRoll(); fun run(n: Int, s: Float = 2f) { repeat((s * 60).toInt()) { r.tick(n, 1f / 60f) } }
        run(0); run(1); run(2); run(3); check(r.at == 0f && !r.scrolls); run(4); check(r.at == 1f && r.scrolls) { "2, 3, 4 should be seen: ${r.at}" }; run(5); check(r.at == 2f)
        r.grab(); repeat(10) { r.drag(-0.2f, 1f / 60f); r.tick(5, 1f / 60f) }; check(r.at < 0.01f) { "${r.at}" }; r.drag(-3f, 1f / 60f); check(r.at == 0f); r.drag(9f, 1f / 60f); check(r.at == 2f); r.drag(-2f, 1f); r.let(); run(5); check(r.at in 0f..2f); val at = r.at; run(5); check(r.at == at) { "it goes on by itself" }
        r.grab(); r.drag(-2f, 0.1f); r.tick(6, 1f / 60f); run(6); check(r.at == 3f) { "a new one while the finger is on it: ${r.at}" }; check(abs(r.barTop + r.barLong - 1f) < 1e-3f)
        r.clear(); run(0); check(r.at == 0f); run(7); check(r.at == 4f); r.clear(); run(2); check(r.at == 0f); "ok" }
}
