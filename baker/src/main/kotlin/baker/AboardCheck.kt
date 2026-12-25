// Is somebody aboard really where they seem to be: the bones of the posed body (core/BodyPose) against the triangles of the hull and its parts. A bone's middle line
// that goes through a plank is a leg through a bench; the seat of the trousers is on the cushion, the soles on the floor, the hands on the wheel, no joint past
// what a person can. Used to choose the places (LayoutMake) and to check every one of them (LayoutTests).
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*

class HullTris(val m: FloatArray) {
    private val cells = HashMap<Int, IntArray>(); private fun k(i: Int, j: Int) = (i + 500) * 1000 + j + 500; val n = m.size / 36
    init { val t = HashMap<Int, ArrayList<Int>>(); for (f in 0 until n) { val o = f * 36; val x0 = min(m[o], min(m[o + 12], m[o + 24])); val x1 = max(m[o], max(m[o + 12], m[o + 24])); val y0 = min(m[o + 1], min(m[o + 13], m[o + 25])); val y1 = max(m[o + 1], max(m[o + 13], m[o + 25])); for (i in floor(x0 / C).toInt()..floor(x1 / C).toInt()) for (j in floor(y0 / C).toInt()..floor(y1 / C).toInt()) t.getOrPut(k(i, j)) { ArrayList() }.add(f) }; for ((q, l) in t) cells[q] = l.toIntArray() }
    /** where along a..b (0..1) the first triangle is crossed; 2: none */
    fun cross(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float): Float { var best = 2f; val dx = bx - ax; val dy = by - ay; val dz = bz - az
        for (i in floor(min(ax, bx) / C).toInt()..floor(max(ax, bx) / C).toInt()) for (j in floor(min(ay, by) / C).toInt()..floor(max(ay, by) / C).toInt()) for (f in cells[k(i, j)] ?: continue) { val o = f * 36
            val e1x = m[o + 12] - m[o]; val e1y = m[o + 13] - m[o + 1]; val e1z = m[o + 14] - m[o + 2]; val e2x = m[o + 24] - m[o]; val e2y = m[o + 25] - m[o + 1]; val e2z = m[o + 26] - m[o + 2]
            val px = dy * e2z - dz * e2y; val py = dz * e2x - dx * e2z; val pz = dx * e2y - dy * e2x; val det = e1x * px + e1y * py + e1z * pz; if (abs(det) < 1e-9f) continue; val iv = 1f / det; val tx = ax - m[o]; val ty = ay - m[o + 1]; val tz = az - m[o + 2]
            val u = (tx * px + ty * py + tz * pz) * iv; if (u < 0f || u > 1f) continue; val qx = ty * e1z - tz * e1y; val qy = tz * e1x - tx * e1z; val qz = tx * e1y - ty * e1x; val v = (dx * qx + dy * qy + dz * qz) * iv; if (v < 0f || u + v > 1f) continue
            val t = (e2x * qx + e2y * qy + e2z * qz) * iv; if (t in 0f..1f && t < best) best = t }
        return best }
    companion object { const val C = 0.25f }
}

class AboardCheck(assets: File) {
    val lay get() = layouts; var layouts: Map<String, BoatLayout> = File(assets, "boats/layout.txt").takeIf { it.isFile }?.let { BoatLayout.read(it.readLines()) } ?: emptyMap()
    val cat = BoatCatalog(File(assets, "boats/catalog.txt").readLines()); private val parts = HashMap<String, FloatArray?>(); private val assets0 = assets; private val rigs = HashMap<String, BodyRig>(); private val hulls = HashMap<String, HullTris>()
    init { for (m in listOf("people.bin", "walk.bin", "police_mocap.bin", "police/mocap.bin", "police/fight.bin")) File(assets, "jobs/$m").takeIf { it.isFile }?.inputStream()?.use { Mocap.load(it) } }
    fun mesh(n: String) = parts.getOrPut(n) { File(assets0, "boats/parts/$n.mesh").takeIf { it.isFile }?.inputStream()?.use { FleetBake.readMesh(it) } }
    fun rig(n: String) = rigs.getOrPut(n) { File(assets0, "characters/$n.chr").inputStream().use { BodyRig.read(it) } }
    /** the hull with what stands in it of this variant (a console, no motors, no covers, no lines) */
    fun solid(v: BoatCatalog.Variant): HullTris { val c = v.parts.any { it.name == "console" }; return hulls.getOrPut(v.model + c) { val h = mesh("hull_${v.model}") ?: FloatArray(0); val q = BoatCatalog.mergeParts(BoatCatalog.Variant(v.id, v.base, v.len, v.beam, v.material, v.propulsion, v.hp, v.paint, v.parts.filter { it.name == "console" }, v.model), { mesh(it) }); HullTris(h + q) } }
    private val p = FloatArray(3); private val q = FloatArray(3)
    /** what is wrong with [b] posed as [a] at [s] in [h]; [grips]: the hands have to be there */
    fun faults(h: HullTris, s: BoatLayout.Spot, a: Act, b: BodyPose, tall: Float = 1f, grips: Boolean = false): List<String> { val o = ArrayList<String>(); val r = b.rig; fun J(j: Int, t: FloatArray) = b.joint(j, t)
        fun bone(n: String, i: Int, j: Int, from: Float = 0f, to: Float = 1f, up: Float = 0f) { J(i, p); J(j, q); p[2] += up; q[2] += up; val t = h.cross(p[0] + (q[0] - p[0]) * from, p[1] + (q[1] - p[1]) * from, p[2] + (q[2] - p[2]) * from, p[0] + (q[0] - p[0]) * to, p[1] + (q[1] - p[1]) * to, p[2] + (q[2] - p[2]) * to); if (t <= 1f) o.add("$n through something") }
        J(r.head, p); val top = 0.19f * tall; if (h.cross(p[0], p[1], p[2] - 0.25f, p[0], p[1], p[2] + top) <= 1f) o.add("head through something"); val hx = p[0]; val hy = p[1]; val hz = p[2]; val pel = r.parent[r.thigh[0]]; J(pel, p); if (h.cross(p[0], p[1], p[2] + 0.06f, hx, hy, hz) <= 1f) o.add("back through something")
        for (k in 0..1) { val n = if (k == 0) "left" else "right"; bone("$n thigh", r.thigh[k], r.calf[k], 0.15f, 0.92f, 0.035f); bone("$n shin", r.calf[k], r.foot[k], 0f, 0.9f); bone("$n upper arm", r.upper[k], r.fore[k]); bone("$n forearm", r.fore[k], r.hand[k], 0f, if (grips) 0.8f else 1f)
            J(r.toe[k], p); val gap = p[2] - s.floor; if (gap > 0.13f) o.add("$n foot %.0f cm over the floor".format(gap * 100)) else if (gap < -0.06f) o.add("$n foot %.0f cm in the floor".format(-gap * 100)) }
        if (!s.stand) { J(r.thigh[0], p); J(r.thigh[1], q); val z = (p[2] + q[2]) / 2 - s.z; if (z > 0.17f * tall + 0.03f) o.add("sits %.0f cm over the seat".format((z - 0.10f) * 100)) else if (z < 0.02f) o.add("sits %.0f cm in the seat".format((0.08f - z) * 100)) }
        if (grips) for (k in 0..1) { val g = (if (k == 0) a.left else a.right) ?: continue; val w = b.hands[k]; val d = sqrt((w[0] - g.p[0]).pow(2) + (w[1] - g.p[1]).pow(2) + (w[2] - g.p[2]).pow(2)); if (d > 0.05f) o.add("${if (k == 0) "left" else "right"} hand %.0f cm off".format(d * 100)) }
        for (k in 0..1) { val w = b.wrist[k]; if (abs(w[0]) > 1.45f || abs(w[1]) > 0.85f) o.add("${if (k == 0) "left" else "right"} wrist bent %.0f %.0f".format(w[0] * 57.3f, w[1] * 57.3f)) }
        return o }
    /** everybody of [v] at their places for three seconds: "place: what is wrong" */
    fun check(v: BoatCatalog.Variant, l: BoatLayout, who: List<String>, steer: Float = 0f, throttle: Float = 0.4f, horn: Boolean = false, only: Int = -1): List<String> { val f = AboardFolk(v, l); val h = solid(v); val now = AboardFolk.Now().also { it.speed = 1.2f }; val o = ArrayList<String>()
        for (i in 0 until f.count) { if (only >= 0 && i != only) continue; val b = BodyPose(rig(who[i % who.size])); val a = Act(); var t = 0f; var act = a; while (t < 2f) { now.steer = steer * min(1f, t); now.throttle = throttle; now.horn = horn && t > 1f; if (i == 0) act = f.driver(now, 1f / 20f, t, 1f) else f.other(i, a, now, 1f / 20f, t); b.update(act, 1f / 20f, 1f); t += 1f / 20f }
            for (e in faults(h, f.spot(i), act, b, 1f, i == 0)) o.add("#$i $e") }
        return o }
}
