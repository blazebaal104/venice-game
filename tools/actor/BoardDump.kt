// The step over to the other boat (core/Boarding) seen without a phone: the launch, one of the traffic's hulls alongside, you and
// whoever has the wheel, walked by the game's own code. Pictures from the front, the side, three quarters and your own eyes.
//   BoardDump ASSETS OUTDIR HULL [SECONDS BETWEEN FRAMES] [CHARACTER]
package tools

import com.blazebaal.venice.core.*
import java.awt.image.BufferedImage
import java.io.*
import kotlin.math.*

object BoardDump {
    class Person(val skins: ArrayList<BodyRig.Companion.Skin>, val body: BodyPose)
    fun person(assets: String, n: String): Person { val s = ArrayList<BodyRig.Companion.Skin>(); val r = BodyRig.read(FileInputStream(File(assets, "characters/$n.chr")), s); return Person(s, BodyPose(r)) }
    /** the skin where the pose puts it: x, y, z, nx, ny, nz a corner, for each piece */
    fun skin(p: Person): List<Pair<BodyRig.Companion.Skin, FloatArray>> { val b = p.body; val cs = cos(b.yaw); val sn = sin(b.yaw); val sk = b.skin
        return p.skins.filter { !(it.kind == 6 && ("beard" in it.tex || "goatee" in it.tex || "mustache" in it.tex)) }.map { s -> val pv = FloatArray(s.nVerts * 6)
            for (q in 0 until s.nVerts) { val o = q * 32; val x = s.verts.getFloat(o); val y = s.verts.getFloat(o + 4); val z = s.verts.getFloat(o + 8); val nx = s.verts.get(o + 12).toFloat(); val ny = s.verts.get(o + 13).toFloat(); val nz = s.verts.get(o + 14).toFloat()
                for (k in 0..3) { val w = (s.verts.get(o + 28 + k).toInt() and 255) / 255f; if (w == 0f) continue; val m = (s.verts.get(o + 24 + k).toInt() and 255) * 12; for (r in 0..2) { pv[q * 6 + r] += w * (sk[m + r * 4] * x + sk[m + r * 4 + 1] * y + sk[m + r * 4 + 2] * z + sk[m + r * 4 + 3]); pv[q * 6 + 3 + r] += w * (sk[m + r * 4] * nx + sk[m + r * 4 + 1] * ny + sk[m + r * 4 + 2] * nz) } }
                val mx = pv[q * 6]; val my = pv[q * 6 + 1]; pv[q * 6] = b.x - my * cs - mx * sn; pv[q * 6 + 1] = b.y - my * sn + mx * cs; pv[q * 6 + 2] += b.z; val ax = pv[q * 6 + 3]; val ay = pv[q * 6 + 4]; pv[q * 6 + 3] = -ay * cs - ax * sn; pv[q * 6 + 4] = -ay * sn + ax * cs }
            s to pv } }
    private val FROM = (System.getenv("FROM") ?: "0").toFloat(); private val TO = (System.getenv("TO") ?: "99").toFloat()
    @JvmStatic fun main(a: Array<String>) {
        val out = File(a[1]).also { it.mkdirs() }; fun mesh(n: String): FloatArray { return FileInputStream(File(a[0], n)).use { FleetBake.readMesh(it) } }
        val hull = mesh("boats/parts/hull_${a[2]}.mesh"); val own = mesh("boats/police/launch_1.mesh") + mesh("boats/police/interior_1.mesh"); val every = a.getOrElse(3) { "0.5" }.toFloat()
        val v = BoatCatalog(File(a[0], "boats/catalog.txt").readLines()).variants.first { it.model == a[2] }; val side = 1f; val dx = 0.4f; val dy = side * (v.beam / 2f + 1.25f + 0.28f); val mine = Decks(mesh("boats/police/launch_1.mesh"), STRIDE); val his = Decks(hull, STRIDE)
        val you = person(a[0], a.getOrElse(4) { "mhp_bruce" }); val they = person(a[0], "mhp_ada"); val seat = floatArrayOf(-v.len * 0.22f, 0f); val floor = his.height(seat[0], seat[1]).let { if (it.isNaN()) 0.4f else it }
        val w = Boarding(); w.reset(-1.95f, side * 0.66f, Boarding.SOLE, side * PI.toFloat() / 2f); var way: List<FloatArray>? = null; for (more in floatArrayOf(0f, 0.6f, 1.3f)) { way = his.way(-side, -2.55f - dx - more, -1.45f - dx + more, seat[0], seat[1], 0.85f, listOf(seat)); if (way != null) break }
        requireNotNull(way) { "can't be walked" }; println("way " + way.joinToString { "%.2f,%.2f,%.2f".format(it[0] + dx, it[1] + dy, it[2]) })
        val act = Act(); val ta = Act().also { it.x = seat[0] + dx; it.y = seat[1] + dy; it.z = floor; it.yaw = 0f }; val hand = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.012f, Grip.Kind.PINCH)
        val gr: (Float, Float) -> Float = { x, y -> w.ground(x, y) { p, q -> his.height(p - dx, q - dy) } }; act.ground = gr
        var t = 0f; var next = 0f; var n = 0; var phase = 0; var since = 0f; val dt = 1f / 60f; val foot = Array(2) { FloatArray(3) }; val was = Array(2) { FloatArray(3) }; val plant = BooleanArray(2); val now = FloatArray(3); val gz = floatArrayOf(0f, 1f, -0.1f); var slip = 0f; var slipAt = 0f; var air = 0f; var airAt = 0f; var jerk = 0f; var jerkAt = 0f; val hp = FloatArray(3); val hv = FloatArray(3)
        fun tris(r: Raster, m: FloatArray, ox: Float, oy: Float, tint: Int) { val p = FloatArray(9); for (f in 0 until m.size / STRIDE / 3) { val o = f * 3 * STRIDE; for (k in 0..2) { p[k * 3] = m[o + k * STRIDE] + ox; p[k * 3 + 1] = m[o + k * STRIDE + 1] + oy; p[k * 3 + 2] = m[o + k * STRIDE + 2] }; r.tri(p, tint, null) } }
        fun who(r: Raster, s: List<Pair<BodyRig.Companion.Skin, FloatArray>>) { val p = FloatArray(9); val nn = FloatArray(9); for ((k, pv) in s) for (q in 0 until k.idx.size / 3) { for (e in 0..2) for (i in 0..2) { p[e * 3 + i] = pv[k.idx[q * 3 + e] * 6 + i]; nn[e * 3 + i] = pv[k.idx[q * 3 + e] * 6 + 3 + i] }; r.tri(p, colour(k.kind), nn) } }
        while (t < 40f) {
            val busy = if (phase == 1 && since in 1f..3.5f) PatrolCheck.Act.DOCUMENTS else if (phase == 1 && since in 4f..6.5f) PatrolCheck.Act.BREATH else null
            if (phase == 0 && t > 0.6f && !w.over) w.visit(Boarding.Place.DRIVER, way.map { floatArrayOf(it[0] + dx, it[1] + dy, it[2]) }, side, mine)
            if (phase == 0 && w.over && !w.walking) { phase = 1; since = 0f }; if (phase == 1 && since > 7f) { phase = 2; w.back(side) }; if (phase == 2 && !w.over) { phase = 3; since = 0f }; if (phase == 3 && since > 0.8f) break; since += dt
            w.update(dt, ta.x, ta.y); w.pose(act, busy, hand); act.ground = gr; you.body.update(act, dt, 1f); val to = atan2(w.y - ta.y, w.x - ta.x); ta.lookYaw = to.coerceIn(-1.2f, 1.2f); they.body.update(ta, dt, 1f)
            // what the eye would forgive and the numbers don't: a planted foot that moves, one that stands on nothing, a head that jerks
            for (i in 0..1) { you.body.footAt(i, foot[i]); val down = you.body.planted(i); val still = down && plant[i]; plant[i] = down; if (still && t > 0.3f) { val s = sqrt((foot[i][0] - was[i][0]).pow(2) + (foot[i][1] - was[i][1]).pow(2)) / dt; if (s > slip) { slip = s; slipAt = t }; val g = if (w.hopping) 0f else abs(foot[i][2] - gr(foot[i][0], foot[i][1])); if (g > air) { air = g; airAt = t } }; foot[i].copyInto(was[i]) }
            val e = you.body.eye; val cs = cos(you.body.yaw); val sn = sin(you.body.yaw); val ex = floatArrayOf(you.body.x - e[1] * cs - e[0] * sn, you.body.y - e[1] * sn + e[0] * cs, you.body.z + e[2]); if (t > 0.3f) { var q = 0f; for (i in 0..2) { val nv = (ex[i] - hp[i]) / dt; q += (nv - hv[i]).pow(2); hv[i] = nv }; if (t > 0.35f && sqrt(q) > jerk) { jerk = sqrt(q); jerkAt = t }; if (t > 0.35f && sqrt(q) > 0.35f && System.getenv("LOG") != null) println("  jerk %.2f at %.2f hop %b".format(sqrt(q), t, w.hopping)) }; ex.copyInto(hp)
            w.gaze(ta.x, ta.y, floor + 1.5f, ex[2], now); for (i in 0..2) gz[i] += (now[i] - gz[i]) * (1f - exp(-dt * 5f))
            if (t >= next && t >= FROM && t <= TO) { next = max(next, FROM) + every; val ys = skin(you); val ts = skin(they); val c = floatArrayOf(-1.2f, side * 1.4f, 1.0f); val shots = ArrayList<Shot>()
                for (view in listOf(floatArrayOf(4.6f, 0f, 1.1f), floatArrayOf(-0.4f, 4.8f * side, 1.3f), floatArrayOf(-3.4f, 3.2f * side, 1.9f))) { val r = Raster(floatArrayOf(c[0] + view[0], c[1] + view[1], c[2] + view[2]), c, 0.62f); tris(r, own, 0f, 0f, 0xD8DCE2); tris(r, hull, dx, dy, 0xB08A62); who(r, ys); who(r, ts); shots.add(r.shot()) }
                val r = Raster(ex, floatArrayOf(ex[0] + gz[0], ex[1] + gz[1], ex[2] + gz[2]), 1.0f); tris(r, own, 0f, 0f, 0xD8DCE2); tris(r, hull, dx, dy, 0xB08A62); who(r, ts); who(r, ys.filter { it.first.kind in 7..10 }); shots.add(r.shot())
                val img = BufferedImage(W * 4, H, 1); for ((k, s) in shots.withIndex()) img.setRGB(k * W, 0, W, H, s.px, 0, W); img.createGraphics().apply { color = java.awt.Color.BLACK; drawString("%.2f s".format(t), 8, 16) }; javax.imageio.ImageIO.write(img, "jpg", File(out, "f%04d.jpg".format(n++))) }
            t += dt
        }
        println("${a[2]}: %.1f s, $n frames; planted foot moves at most %.2f m/s (at %.1f), stands %.0f mm off the ground (at %.1f), the head jerks %.2f m/s in a frame (at %.1f)".format(t, slip, slipAt, air * 1000, airAt, jerk, jerkAt))
    }
}
