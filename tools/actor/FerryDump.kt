// The gondola ferry (core/Traghetto) seen without a phone: FerryDump ASSETS OUTDIR SECONDS_BETWEEN. An ordinary player rows. Views: from the side, over the stern, close on the ferryman. FROM, TO seconds.
package tools

import com.blazebaal.venice.core.*
import java.awt.image.BufferedImage
import java.io.*
import kotlin.math.*
import kotlin.math.hypot

object FerryDump { @JvmStatic fun main(a: Array<String>) {
    val out = File(a[1]).also { it.mkdirs() }; val got = HashMap<String, FloatArray>(); fun mesh(n: String) = got.getOrPut(n) { FileInputStream(File(a[0], "jobs/ferry/$n.mesh")).use { FleetBake.readMesh(it) } }
    val world = WorldMap(MapData(File(a[0], "venice.map").inputStream().buffered(1 shl 16))); JobRules.parse(File(a[0], "jobs/jobs.txt").readText()); val c = FerryStops.all[(System.getenv("CROSS") ?: "0").toInt()]; for (s in listOf(c.a, c.b)) FerryStops.find(s, world)
    val tr = Traghetto(c, c.a, 14, 5L); for (p in tr.people.people) p.ready = true; val w = Traghetto.World({ _, _, _ -> 0f }, { _, _, _ -> 0f }, { emptyList() })
    var x = c.a.berthX; var y = c.a.berthY; var h = c.a.berthH; var t = 0f; val dt = 1f / 60f; val every = a[2].toFloat(); var next = (System.getenv("FROM") ?: "0").toFloat(); val to = (System.getenv("TO") ?: "150").toFloat(); var k0 = 0
    val faces = File(a[0], "characters").list()!!.filter { it.startsWith("mhp_") }.map { it.removeSuffix(".chr") }.sorted(); val man = BoardDump.person(a[0], "mhp_bruce"); val crowd = tr.people.people.map { BoardDump.person(a[0], faces[it.id % faces.size]) }
    var fast = 0f; var fa = ""; val q = FloatArray(3); val was = HashMap<Int, FloatArray>()
    while (t < to) { t += dt; val r = tr.rowing
        if (tr.phase == Traghetto.Phase.ROW) { val b = tr.there; val o = b.u(x, y); val aim = if (o > 24f) 21f else max(FerryStops.BERTH_U, o - 7f); val dx = b.wx(aim, FerryStops.BERTH_W) - x; val dy = b.wy(aim, FerryStops.BERTH_W) - y; val near = hypot(b.ringX - x, b.ringY - y) < 9f; var e = atan2(dy, dx) - h; while (e > PI) e -= 2f * PI.toFloat(); while (e < -PI) e += 2f * PI.toFloat()
            r.lateral = (-e * 2.2f + r.yaw * 3f).coerceIn(-1f, 1f); if (!r.held && r.since >= r.beat && !(near && r.v > 0.8f && abs(e) < 0.35f)) { r.held = true; r.drag = 0.05f } else if (r.held) { r.drag += dt / 0.85f; if (r.drag > 1.05f) { r.held = false; r.drag = 0f } }; if (tr.canLand) tr.land() }
        tr.update(dt, x, y, h, w); tr.auto?.let { x = it.x; y = it.y; h = it.h } ?: run { x = tr.outX; y = tr.outY; h = tr.outH }
        man.body.update(tr.rower.act, dt, 1f); for (p in tr.people.people) if (p.doing != FerryPeople.Doing.AWAY) crowd[p.id].body.update(p.act, dt, 1f)
        fun rush(i: Int, b: BoardDump.Person, say: String) { for (j in 0 until b.body.rigJoints) { b.body.joint(j, q); val o = was.getOrPut(i * 1000 + j) { q.copyOf() }; val v = sqrt((q[0] - o[0]).pow(2) + (q[1] - o[1]).pow(2) + (q[2] - o[2]).pow(2)) / dt; if (t > 1f && v > fast) { fast = v; fa = "$say joint $j at %.1f".format(t) }; if (t > 1f && v > 14f && System.getenv("LOG") != null) println("  %.2f $say joint $j %.0f".format(t, v)); q.copyInto(o) } }
        rush(0, man, "ferryman ${tr.rower.job}"); for (p in tr.people.people) if (p.doing != FerryPeople.Doing.AWAY) rush(p.id + 1, crowd[p.id], "${p.id} ${p.doing}") else was.keys.removeAll { it / 1000 == p.id + 1 }
        if (t < next) continue; next += every
        val cs = cos(h); val sn = sin(h); val hm = FloatArray(16); hm[0] = cs; hm[1] = sn; hm[4] = -sn; hm[5] = cs; hm[10] = 1f; hm[15] = 1f; val tl = tr.rowing.tilt; hm[4] = -sn * cos(tl); hm[5] = cs * cos(tl); hm[6] = sin(tl); hm[8] = sn * sin(tl); hm[9] = -cs * sin(tl); hm[10] = cos(tl)
        fun berth(s: FerryStops.Stop): FloatArray { val m = FloatArray(16); m[0] = cos(s.berthH); m[1] = sin(s.berthH); m[4] = -m[1]; m[5] = m[0]; m[10] = 1f; m[15] = 1f; m[12] = s.berthX - x; m[13] = s.berthY - y; return m }
        fun at(lx: Float, ly: Float, z: Float) = floatArrayOf(cs * lx - sn * ly, sn * lx + cs * ly, z)
        val shots = ArrayList<Shot>()
        for (v in 0..2) { val ra = when (v) { 0 -> Raster(at(1f, 8.5f, 3.2f), at(0f, 0f, 1.0f), 0.95f); 1 -> Raster(at(-8f, 2.2f, 3.4f), at(0f, 0f, 1.1f), 0.8f); else -> { val e = man.body; val am = if (tr.rower.ashore) berth(tr.here) else hm; val gx = am[0] * e.x + am[4] * e.y + am[12]; val gy = am[1] * e.x + am[5] * e.y + am[13]; Raster(floatArrayOf(gx + cs * 1.4f + sn * -2.2f * -1f, gy + sn * 1.4f + cs * 2.2f * -1f, e.z + 1.9f), floatArrayOf(gx, gy, e.z + 0.9f), 0.8f) } }
            val p = FloatArray(9); fun put(d: FloatArray, tint: Int, m: FloatArray) { for (e in 0 until d.size / STRIDE / 3) { val o = e * 3 * STRIDE; for (i in 0..2) { val X = d[o + i * STRIDE]; val Y = d[o + i * STRIDE + 1]; val Z = d[o + i * STRIDE + 2]; for (g in 0..2) p[i * 3 + g] = m[g] * X + m[4 + g] * Y + m[8 + g] * Z + m[12 + g] }; ra.tri(p, tint, null) } }
            put(mesh("hull_1"), 0x404448, hm); val pv = FerryRower.PIVOT; val tm = FloatArray(16); tm[0] = 1f; tm[5] = 1f; tm[10] = 1f; tm[15] = 1f; for (i in 0..2) tm[12 + i] = pv[i]; put(mesh("forcola_b"), 0x9A6A3A, Mat4.mul(hm, tm, FloatArray(16)))
            val o = tr.rower.oarP; val d = tr.rower.oarD; var ax = -d[1]; var ay = d[0]; val l = max(1e-4f, hypot(ax, ay)); ax /= l; ay /= l; tm.fill(0f); tm[0] = d[0]; tm[1] = d[1]; tm[2] = d[2]; tm[4] = -d[2] * ay; tm[5] = d[2] * ax; tm[6] = d[0] * ay - d[1] * ax; tm[8] = d[1] * tm[6] - d[2] * tm[5]; tm[9] = d[2] * tm[4] - d[0] * tm[6]; tm[10] = d[0] * tm[5] - d[1] * tm[4]; tm[12] = o[0]; tm[13] = o[1]; tm[14] = o[2]; tm[15] = 1f; put(mesh("oar_b"), 0xC89A60, Mat4.mul(hm, tm, FloatArray(16)))
            for (s in listOf(c.a, c.b)) if (hypot(s.x - x, s.y - y) < 30f) { val m = FloatArray(16); m[0] = cos(s.rot); m[1] = sin(s.rot); m[4] = -m[1]; m[5] = m[0]; m[10] = 1f; m[15] = 1f; m[12] = s.x - x; m[13] = s.y - y; put(mesh("stage_1"), 0xA08868, m) }
            val nn = FloatArray(9); fun who(b: BoardDump.Person, m: FloatArray) { for ((k, pv2) in BoardDump.skin(b)) for (e in 0 until k.idx.size / 3) { for (g in 0..2) { val i0 = k.idx[e * 3 + g] * 6; for (i in 0..2) { p[g * 3 + i] = m[i] * pv2[i0] + m[4 + i] * pv2[i0 + 1] + m[8 + i] * pv2[i0 + 2] + m[12 + i]; nn[g * 3 + i] = m[i] * pv2[i0 + 3] + m[4 + i] * pv2[i0 + 4] + m[8 + i] * pv2[i0 + 5] } }; ra.tri(p, colour(k.kind), nn) } }
            who(man, if (tr.rower.ashore) berth(tr.here) else hm); for (g in tr.people.people) if (g.doing != FerryPeople.Doing.AWAY) { val s = g.stop; if (g.aboard) who(crowd[g.id], hm) else if (s != null && hypot(s.x - x, s.y - y) < 30f) who(crowd[g.id], berth(s)) }
            shots.add(ra.shot()) }
        val img = BufferedImage(W * 3, H, 1); for ((i, s) in shots.withIndex()) img.setRGB(i * W, 0, W, H, s.px, 0, W); img.createGraphics().apply { color = java.awt.Color.BLACK; drawString("%.1f ${tr.phase} ${tr.rower.job} aboard ${tr.aboard} s %.2f".format(t, tr.rowing.s), 8, 16) }; javax.imageio.ImageIO.write(img, "jpg", File(out, "f%04d.jpg".format(k0++))) }
    println("fastest %.1f m/s: $fa".format(fast)) } }
