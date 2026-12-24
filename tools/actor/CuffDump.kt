// An arrest (core/Custody) seen without a phone: CuffDump ASSETS OUTDIR HULL SECONDS_BETWEEN [WHO]. Views: side, three quarters, the other side, the officer's eyes.
package tools

import com.blazebaal.venice.core.*
import java.awt.image.BufferedImage
import java.io.*
import kotlin.math.*

object CuffDump { @JvmStatic fun main(a: Array<String>) {
    val out = File(a[1]).also { it.mkdirs() }; val own = FileInputStream(File(a[0], "boats/police/launch_1.mesh")).use { FleetBake.readMesh(it) }; val his = FileInputStream(File(a[0], "boats/parts/hull_${a[2]}.mesh")).use { FleetBake.readMesh(it) }
    val dk = Decks(his, STRIDE); val off = 1.25f + dk.box[3] + 0.25f; for (i in 0 until his.size / STRIDE) his[i * STRIDE + 1] += off
    val who = floatArrayOf(dk.box[0] - 0.8f, 0f); val zf = dk.height(who[0], who[1]); val w = dk.way(-1f, -2.6f, -1.2f, who[0], who[1], 0.85f, listOf(who))!!; val mine = Decks(own, STRIDE)
    val deck: (Float, Float) -> Float = { x, y -> dk.height(x, y - off) }
    val you = BoardDump.person(a[0], "mhp_bruce"); val him = BoardDump.person(a[0], a.getOrElse(4) { "mhp_bruce" }); val real = System.getenv("OLD") == null; var deep = 9f; var deepAt = 0f; val u3 = FloatArray(3); val v3 = FloatArray(3); val b = Boarding(); val ya = Act(); val ha = Act(); val hand = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0f)
    b.reset(-1.95f, 0.66f, Boarding.SOLE, PI.toFloat() / 2f); b.visit(Boarding.Place.DRIVER, w.map { floatArrayOf(it[0], it[1] + off, it[2]) }, 1f, mine); val dt = 1f / 60f
    val hx = who[0]; val hy = off; ha.x = hx; ha.y = hy; ha.z = zf; val gm: (Float, Float) -> Float = { x, y -> b.ground(x, y, deck) }
    while (b.walking) { b.update(dt, hx, hy); b.pose(ya, null, hand); ya.ground = gm; you.body.update(ya, dt, 1f); ha.yaw = atan2(b.y - hy, b.x - hx); him.body.update(ha, dt, 1f) }
    repeat(60) { b.update(dt, hx, hy); b.pose(ya, null, hand); ya.ground = gm; you.body.update(ya, dt, 1f); ha.yaw = atan2(b.y - hy, b.x - hx); him.body.update(ha, dt, 1f) }
    val c = Custody(b, 1f, hx, hy, zf, ha.yaw); val gh: (Float, Float) -> Float = { x, y -> c.him.ground(x, y, deck) }; var t = 0f; var n = 0; val from = (System.getenv("FROM") ?: "0").toFloat(); val to = (System.getenv("TO") ?: "99").toFloat(); var next = from; val every = a[3].toFloat(); val say = StringBuilder(); var was: Custody.Step? = null; val q = FloatArray(3); val jw = HashMap<Int, FloatArray>(); var fast = 0f; var at = 0f; var what = 0; var gap = 0f; var arm = 0f
    while (t < 70f && c.step != Custody.Step.DONE) {
        c.update(dt); if (c.step == Custody.Step.DONE) break; b.update(dt, c.him.x, c.him.y); b.pose(ya, null, hand); ya.ground = gm; c.hands(ya, if (real) him.body else null); you.body.update(ya, dt, 1f); c.pose(ha, him.body); ha.ground = if (ha.body == Act.Body.SIT) null else gh; him.body.update(ha, dt, 1f)
        // how near my palms and knuckles come to the middle of his forearms
        if (c.step == Custody.Step.CUFF) for (m in 0..1) for (h in 0..1) { him.body.joint(him.body.rig.fore[h], u3); him.body.joint(him.body.rig.hand[h], v3); val pts = listOf(you.body.hands[m].let { floatArrayOf(it[0], it[1], it[2]) }, FloatArray(3).also { you.body.joint(you.body.rig.hand[m], it) }); for (p in pts) { val ax = v3[0] - u3[0]; val ay = v3[1] - u3[1]; val az = v3[2] - u3[2]; val k = (((p[0] - u3[0]) * ax + (p[1] - u3[1]) * ay + (p[2] - u3[2]) * az) / (ax * ax + ay * ay + az * az)).coerceIn(0f, 1f); val d = sqrt((u3[0] + ax * k - p[0]).pow(2) + (u3[1] + ay * k - p[1]).pow(2) + (u3[2] + az * k - p[2]).pow(2)); if (d < deep) { deep = d; deepAt = t } } }
        if (c.step != was) { say.append(" ${c.step}@%.1f".format(t)); was = c.step }
        for ((k, p) in listOf(you, him).withIndex()) for (j in 0 until p.body.rigJoints) { p.body.joint(j, q); val o = jw.getOrPut(k * 1000 + j) { q.copyOf() }; val v = sqrt((q[0] - o[0]).pow(2) + (q[1] - o[1]).pow(2) + (q[2] - o[2]).pow(2)) / dt; if (t > 0.1f && v > fast) { fast = v; at = t; what = k * 1000 + j }; if (v > 6f && t > 0.1f) println("  %.3f joint ${k * 1000 + j} %.1f m/s ${c.step} hop ${c.him.hopping}".format(t, v)); q.copyInto(o) }
        if (t > 1.8f) { val h = him.body.hands; gap = max(gap, sqrt((h[0][0] - h[1][0]).pow(2) + (h[0][1] - h[1][1]).pow(2) + (h[0][2] - h[1][2]).pow(2))) }
        if (t >= next && t in from..to) { next += every; val ps = listOf(BoardDump.skin(you), BoardDump.skin(him)); val shots = ArrayList<Shot>(); val mx = (b.x + c.him.x) / 2; val my = (b.y + c.him.y) / 2; val mz = (b.z + c.him.z) / 2 + 0.95f; val e = you.body.eye; val cy = cos(you.body.yaw); val sy = sin(you.body.yaw)
            val ex = you.body.x + cy * e[0] - sy * e[1]; val ey = you.body.y + sy * e[0] + cy * e[1]; val ez = you.body.z + e[2]
            for (v in 0..3) { val ra = if (v < 3) { val o = arrayOf(floatArrayOf(-2.7f, 0.5f, 0.5f), floatArrayOf(-1.9f, 2.2f, 1.1f), floatArrayOf(1.6f, -2.2f, 1.2f))[v]; Raster(floatArrayOf(mx + o[0], my + o[1], mz + o[2]), floatArrayOf(mx, my, mz), 0.80f) } else { val g = floatArrayOf(c.him.x, c.him.y, c.him.z + (if (c.step <= Custody.Step.CUFF) 1.0f else 1.3f)); Raster(floatArrayOf(ex, ey, ez), g, 1.05f) }
                val p = FloatArray(9); for ((m, col) in listOf(own to 0xD8DCE2, his to 0xC8B090)) for (f in 0 until m.size / STRIDE / 3) { val o = f * 3 * STRIDE; for (k in 0..2) for (i in 0..2) p[k * 3 + i] = m[o + k * STRIDE + i]; ra.tri(p, col, null) }
                val nn = FloatArray(9); for ((pi, ys) in ps.withIndex()) for ((k, pv) in ys) { if (v == 3 && pi == 0) { var top = 0f; for (z in 0 until pv.size / 6) top = max(top, pv[z * 6 + 2]); if (top > ez - 0.05f) continue }; for (f in 0 until k.idx.size / 3) { for (z in 0..2) for (i in 0..2) { p[z * 3 + i] = pv[k.idx[f * 3 + z] * 6 + i]; nn[z * 3 + i] = pv[k.idx[f * 3 + z] * 6 + 3 + i] }; ra.tri(p, if (pi == 1 && (colour(k.kind) and 255) > 120 && (colour(k.kind) shr 16) < 100) 0xB04A3A else colour(k.kind), nn) } }
                shots.add(ra.shot()) }
            val img = BufferedImage(W * 4, H, 1); for ((k, x) in shots.withIndex()) img.setRGB(k * W, 0, W, H, x.px, 0, W); img.createGraphics().apply { color = java.awt.Color.BLACK; drawString("%.2f ${c.step}".format(t), 8, 16) }; javax.imageio.ImageIO.write(img, "jpg", File(out, "f%04d.jpg".format(n++))) }
        if (System.getenv("DBG") != null && (t * 10).toInt() % 3 == 0 && t in 6f..12f) { val b = him.body; fun f(j: Int): String { b.joint(j, q); return "%.3f %.3f %.3f".format(q[0], q[1], q[2]) }; println("   root ${c.him.x} ${c.him.y} ${c.him.z} body ${b.x} ${b.y} ${b.z} hold ${ha.hold} %.3f yaw %.2f sh ${f(18)} el ${f(1019-1000)} ha ${f(20)} | wr ${b.wrist[0].toList()} ${b.wrist[1].toList()} grip ${ha.left?.p?.toList()}".format(t, b.yaw)) }
        t += dt }
    println("NEAREST ${a.getOrElse(4) { "bruce" }} %.0f mm at %.2f".format(deep * 1000, deepAt)); println("lasts %.1f s:$say; fastest joint %.1f m/s (joint $what at %.2f); their hands up to %.0f mm apart".format(t, fast, at, gap * 1000)) } }
