// The cargo work (core/CargoWork) seen without a phone: CargoDump ASSETS OUTDIR LOAD|all SECONDS_BETWEEN [drop]. Views: from the water, from the quay's end, close on you or the carrier.
package tools

import com.blazebaal.venice.core.*
import java.awt.image.BufferedImage
import java.io.*
import kotlin.math.*

object CargoDump { @JvmStatic fun main(a: Array<String>) {
    val out = File(a[1]).also { it.mkdirs() }; val got = HashMap<String, FloatArray>(); fun mesh(n: String) = got.getOrPut(n) { FileInputStream(File(a[0], "jobs/cargo/$n.mesh")).use { FleetBake.readMesh(it) } }
    Cargo.parse(File(a[0], "jobs/cargo.txt").readText()); val drop = a.getOrNull(4) == "drop"; val ld = Cargo.loads.first { it.id == a[2] }; val h = CargoHold(); h.set(Cargo.pack(ld, Cargo.capacity(3), java.util.Random((System.getenv("SEED") ?: "4").toLong()))!!)
    val w = CargoWork(0f, 0f, 0f, -1f, 1.1f, 3.5f, drop); w.moored(if (System.getenv("TURN") != null) PI.toFloat() else 0f); if (drop) { for (p in h.pieces) p.aboard = true; h.weigh(); w.unload(h, 1f) } else w.load(h, 1f)
    val who = listOf("mhp_dominic", "mhp_kelvin", "mhp_walter", "mhp_bruce").map { n -> BoardDump.person(a[0], if (File(a[0], "characters/$n.chr").exists()) n else "mhp_bruce") }
    val dt = 1f / 60f; var t = 0f; var next = (System.getenv("FROM") ?: "0").toFloat(); val to = (System.getenv("TO") ?: "999").toFloat(); val every = a[3].toFloat(); var k0 = 0; val m = FloatArray(16); val m2 = FloatArray(16); val col = mapOf("p_cement" to 0xB0A898, "p_bricks" to 0xB05A40, "p_water" to 0x90C0E0, "carton" to 0xC09A68, "fruit" to 0xE09030, "veg" to 0x60A050, "sack" to 0xE0D8C0, "beams" to 0xB08850, "wardrobe" to 0x805030, "washer" to 0xF0F0F0, "drum" to 0x3060A0, "cask" to 0x905A30, "artcase" to 0xC8A878, "cypress" to 0x408040, "bottles" to 0x509060, "armchair" to 0xA04040)
    var fast = 0f; var fa = 0f; val q = FloatArray(3); val was = HashMap<Int, FloatArray>()
    while (w.working && t < 400f) { w.step(dt); t += dt
        for ((i, p) in who.withIndex()) { p.body.update(w.people[i].act, dt, 1f); for (j in 0 until p.body.rigJoints) { p.body.joint(j, q); val o = was.getOrPut(i * 1000 + j) { q.copyOf() }; val v = sqrt((q[0] - o[0]).pow(2) + (q[1] - o[1]).pow(2) + (q[2] - o[2]).pow(2)) / dt; if (t > 0.3f && v > fast) { fast = v; fa = t }; if (t > 0.3f && v > 14f && System.getenv("LOG") != null) println("  %.2f person $i joint $j %.0f m/s carry ${w.people[i].carry?.kind?.id} grab %.2f L ${w.people[i].act.left != null} levers ${w.people[i].levers}".format(t, v, w.people[i].grab)); q.copyInto(o) } }
        if (t < next || t > to) continue; next += every; val sk = who.map { BoardDump.skin(it) }; val shots = ArrayList<Shot>(); val f = if (w.craneOn) 3 else ((t / every).toInt() % 2)
        val c = who[f].body
        for (v in 0..2) { val ra = when (v) { 0 -> Raster(floatArrayOf(1.5f, -9.5f, 5.0f), floatArrayOf(0f, -0.8f, 1.4f), 0.85f); 1 -> Raster(floatArrayOf(9f, 4.5f, 3.6f), floatArrayOf(0f, -0.6f, 1.3f), 0.85f); else -> Raster(floatArrayOf(c.x + 1.6f, c.y - 2.6f, c.z + 1.7f), floatArrayOf(c.x, c.y, c.z + 0.9f), 0.8f) }
            val p = FloatArray(9); fun put(d: FloatArray, tint: Int, x: FloatArray) { for (e in 0 until d.size / STRIDE / 3) { val o = e * 3 * STRIDE; for (i in 0..2) { val X = d[o + i * STRIDE]; val Y = d[o + i * STRIDE + 1]; val Z = d[o + i * STRIDE + 2]; for (r in 0..2) p[i * 3 + r] = x[r] * X + x[4 + r] * Y + x[8 + r] * Z + x[12 + r] }; ra.tri(p, tint, null) } }
            fun boat(n: String, tint: Int, x: FloatArray) { w.aboard(x, m2); put(mesh(n), tint, m2) }
            val id = Mat4.identity(); boat("hull_1", 0x7088A0, id); boat("shelter_1", 0xE0E0D8, id); boat("engine_b_1", 0x505860, id)
            val cr = w.crane; val y = 0xE8B020; m.fill(0f); m[0] = 1f; m[5] = 1f; m[10] = 1f; m[15] = 1f; m[12] = CargoCrane.X; m[14] = CargoCrane.Z; boat("craneb_base_1", y, m); cr.column(m); boat("craneb_col_1", y, m); cr.boomM(m); boat("craneb_boom_1", y, m); cr.jibM(m); boat("craneb_jib_1", y, m); cr.beam(0, m); boat("craneb_ext1_1", y, m); cr.beam(1, m); boat("craneb_ext2_1", y, m); cr.hook(m); boat("craneb_hook_1", 0x303030, m)
            for (e in h.pieces) { if (!w.where.containsKey(e)) continue; w.matrix(e, m); put(mesh("${e.kind.id}_1"), col[e.kind.id] ?: 0xA0A0A0, m) }
            w.slung?.let { e -> w.matrix(e, m); val s = w.sling(e); val l = floatArrayOf(e.hl / 0.509f, 0f, 0f, 0f, 0f, e.hw / 0.509f, 0f, 0f, 0f, 0f, s / 1.005f, 0f, 0f, 0f, e.kind.h + s, 1f); put(mesh("sling_1"), 0x303030, Mat4.mul(m, l, m2.copyOf())) }
            for (i in 0..7) { val x0 = -8f + i * 2f; for (r in listOf(floatArrayOf(x0, 0f, x0 + 2f, 0f, x0 + 2f, 4f), floatArrayOf(x0, 0f, x0 + 2f, 4f, x0, 4f))) { for (j in 0..2) { p[j * 3] = r[j * 2]; p[j * 3 + 1] = r[j * 2 + 1]; p[j * 3 + 2] = 1.1f }; ra.tri(p, 0x9A968C, null) } }
            val nn = FloatArray(9); for (s in sk) for ((k, pv) in s) for (e in 0 until k.idx.size / 3) { for (g in 0..2) for (i in 0..2) { p[g * 3 + i] = pv[k.idx[e * 3 + g] * 6 + i]; nn[g * 3 + i] = pv[k.idx[e * 3 + g] * 6 + 3 + i] }; ra.tri(p, colour(k.kind), nn) }
            shots.add(ra.shot()) }
        val img = BufferedImage(W * 3, H, 1); for ((i, x) in shots.withIndex()) img.setRGB(i * W, 0, W, H, x.px, 0, W); img.createGraphics().apply { color = java.awt.Color.BLACK; drawString("%.1f stage ${w.stage} ${w.done}/${h.pieces.size}".format(t), 8, 16) }; javax.imageio.ImageIO.write(img, "jpg", File(out, "f%04d.jpg".format(k0++))) }
    println("${ld.id}: %.0f s, fastest joint %.1f m/s at %.1f".format(t, fast, fa)) } }
