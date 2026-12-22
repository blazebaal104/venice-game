// Overboard and back (core/Swim) seen without a phone: SwimDump ASSETS OUTDIR SECONDS_BETWEEN_FRAMES. Views: side, three quarters, astern, the game's camera.
package tools

import com.blazebaal.venice.core.*
import java.awt.image.BufferedImage
import java.io.*
import kotlin.math.*

private fun tint(c: Int): Int { val g = intArrayOf(100, 104, 60); var o = 0; for (i in 0..2) o = o or (((c shr (8 * i) and 255) * 0.38f + g[i] * 0.62f).toInt() shl (8 * i)); return o }
object SwimDump { @JvmStatic fun main(a: Array<String>) {
    val out = File(a[1]).also { it.mkdirs() }; Mocap.load(FileInputStream(File(a[0], "jobs/ambulance/mocap.bin"))); Mocap.load(FileInputStream(File(a[0], "jobs/police/mocap.bin")))
    val own = FileInputStream(File(a[0], "boats/police/launch_1.mesh")).use { FleetBake.readMesh(it) }; val you = BoardDump.person(a[0], "mhp_bruce"); val s = Swim(); val act = Act(); val l = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0f, Grip.Kind.FLAT); val r = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0f, Grip.Kind.FLAT)
    val every = a[2].toFloat(); val from = (System.getenv("FROM") ?: "0").toFloat(); val to = (System.getenv("TO") ?: "99").toFloat(); val hn = System.getenv("HULL"); val his = hn?.let { FileInputStream(File(a[0], "boats/parts/hull_$it.mesh")).use { q -> FleetBake.readMesh(q) } }; val dk = his?.let { Decks(it, STRIDE) }; val off0 = dk?.let { 1.25f + it.box[3] + 0.25f } ?: 0f; 
    if (his != null) for (i in 0 until his.size / STRIDE) his[i * STRIDE + 1] += off0
    val boats = ArrayList(listOf(floatArrayOf(0.1f, 0f, 4.55f, 1.25f)))
    if (dk != null) { val b = dk.box; boats.add(floatArrayOf(b[0], b[1] + off0, b[2], b[3])) }
    var x0 = -3.2f; var y0 = 1.0f; var z0 = 0.83f; var rail = 0f; var yw = PI.toFloat() / 2f
    if (dk != null) { val w = dk.way(-1f, -2.6f, -1.2f, dk.box[0] - 0.8f, 0f, 0.4f, emptyList())!!.last()
        val hh: (Float, Float) -> Float = { x, y -> dk.height(x, y - off0) }
        val ff: (Float, Float) -> Boolean = { x, y -> Swim.clear(x, y, boats) }
        val e = Overboard.side(w[0], w[1] + off0, w[2], 1f, hh, ff) ?: error("no side")
        println("side ${e.toList()}")
        val go = max(0f, e[1] - 0.42f); x0 = w[0] + cos(e[0]) * go; y0 = w[1] + off0 + sin(e[0]) * go; z0 = w[2]; rail = e[2]; yw = e[0] }
    var t = 0f; var next = from; var n = 0; val dt = 1f / 60f; var fast = 0f; var at = 0f; var what = -1; val jw = HashMap<Int, FloatArray>(); val q = FloatArray(3); var off = 0f; val steps = StringBuilder(); var was = Swim.Step.NONE; val done = arrayOf(false)
    act.x = x0; act.y = y0; act.z = z0; act.yaw = yw; repeat(40) { you.body.update(act, dt, 1f) }; s.fall(x0, y0, z0, yw, 1f, rail)
    while (t < 60f && s.active) {
        // a player who knows the way: round the stern, then for the platform
        val gx = if (s.x > -5.0f && abs(s.y) > 0.9f) -5.5f else -4.9f; val gy = if (s.x > -5.0f && abs(s.y) > 0.9f) s.y.coerceAtLeast(if (dk != null) off0 + dk.box[3] + 0.8f else 1.9f) else 0f; val e = Pilot.wrap(atan2(gy - s.y, gx - s.x) - s.yaw)
        s.update(dt, (e * 1.6f).coerceIn(-1f, 1f), abs(e) < 1.4f) { x, y -> Swim.clear(x, y, boats) }; if (s.near) s.grab(); s.climb(); s.events.clear(); s.pose(act, l, r); you.body.update(act, dt, 1f)
        if (s.step != was) { steps.append(" ${s.step}@%.2f".format(t)); was = s.step }
        for (j in 0 until you.body.rigJoints) { you.body.joint(j, q); val o = jw.getOrPut(j) { q.copyOf() }; val v = sqrt((q[0] - o[0]).pow(2) + (q[1] - o[1]).pow(2) + (q[2] - o[2]).pow(2)) / dt; if (t > 0.05f && v > fast) { fast = v; at = t; what = j }; q.copyInto(o) }
        if (s.step == Swim.Step.HANG) for (h in 0..1) { val g = if (h == 0) l else r; val w = you.body.hands[h]; off = max(off, sqrt((w[0] - g.p[0]).pow(2) + (w[1] - g.p[1]).pow(2) + (w[2] - g.p[2]).pow(2))) }
        if (t >= next && t in from..to) { next += every; val ys = BoardDump.skin(you); val shots = ArrayList<Shot>(); val c = floatArrayOf(s.x, s.y, max(0.1f, s.hips + 0.25f)); val cy = cos(s.yaw); val sy = sin(s.yaw)
            for (v in listOf(floatArrayOf(-2.9f, 1.6f, 0.7f), floatArrayOf(1.6f * cy + 2.6f * sy, 1.6f * sy - 2.6f * cy, 1.2f), floatArrayOf(-2.4f, -2.2f, 1.6f), floatArrayOf(-2.7f * cy, -2.7f * sy, 1.25f))) { val ra = Raster(floatArrayOf(c[0] + v[0], c[1] + v[1], c[2] + v[2]), c, 0.75f)
                val p = FloatArray(9); for (f in 0 until own.size / STRIDE / 3) { val o = f * 3 * STRIDE; for (k in 0..2) for (i in 0..2) p[k * 3 + i] = own[o + k * STRIDE + i]; ra.tri(p, 0xD8DCE2, null) }
                if (his != null) for (f in 0 until his.size / STRIDE / 3) { val o = f * 3 * STRIDE; for (k in 0..2) for (i in 0..2) p[k * 3 + i] = his[o + k * STRIDE + i]; ra.tri(p, 0xC8B090, null) }
                val nn = FloatArray(9); for ((k, pv) in ys) for (f in 0 until k.idx.size / 3) { var under = 0f; for (e0 in 0..2) for (i in 0..2) { p[e0 * 3 + i] = pv[k.idx[f * 3 + e0] * 6 + i]; nn[e0 * 3 + i] = pv[k.idx[f * 3 + e0] * 6 + 3 + i]; if (i == 2) under += p[e0 * 3 + 2] / 3f }; var co = colour(k.kind); if (under < 0f) { co = tint(co) }; ra.tri(p, co, nn) }
                // the water, a line where it is
                for (g in -6..6) { fun strip(x0: Float, y0: Float, x1: Float, y1: Float) { val w = 0.006f; for (tr in listOf(floatArrayOf(x0, y0, 0f, x1, y1, 0f, x1 + w, y1 + w, 0f), floatArrayOf(x0, y0, 0f, x1 + w, y1 + w, 0f, x0 + w, y0 + w, 0f))) ra.tri(tr, 0x2E6F78, null) }
                    strip(c[0] - 3f, c[1] + g * 0.5f, c[0] + 3f, c[1] + g * 0.5f); strip(c[0] + g * 0.5f, c[1] - 3f, c[0] + g * 0.5f, c[1] + 3f) }
                shots.add(ra.shot()) }
            val img = BufferedImage(W * 4, H, 1); for ((k, x) in shots.withIndex()) img.setRGB(k * W, 0, W, H, x.px, 0, W); img.createGraphics().apply { color = java.awt.Color.BLACK; drawString("%.2f ${s.step}".format(t), 8, 16) }; javax.imageio.ImageIO.write(img, "jpg", File(out, "f%04d.jpg".format(n++))) }
        t += dt }
    println("lasts %.1f s:$steps; fastest joint %.1f m/s (joint $what at %.2f), hands off the edge %.0f mm".format(t, fast, at, off * 1000)) } }
