// The officer's way from the wheel to the rail and back (core/HelmWalk) seen without a phone: from outboard with the cabin's
// side taken off, from astern, from above without the roof, and through your own eyes; and what the eye forgives and numbers don't.
//   DoorDump ASSETS OUTDIR [SECONDS BETWEEN FRAMES] [CHARACTER] [SIDE 1/-1]     (env FROM, TO)
package tools

import com.blazebaal.venice.core.*
import java.awt.image.BufferedImage
import java.io.*
import kotlin.math.*
import kotlin.math.hypot

object DoorDump {
    @JvmStatic fun main(a: Array<String>) {
        fun mesh(n: String) = FileInputStream(File(a[0], n)).use { FleetBake.readMesh(it) }
        val out = File(a[1]).also { it.mkdirs() }; val every = a.getOrElse(2) { "0.25" }.toFloat(); val side = a.getOrElse(4) { "1" }.toFloat(); val from = (System.getenv("FROM") ?: "0").toFloat(); val to = (System.getenv("TO") ?: "99").toFloat()
        for (n in listOf("jobs/walk.bin")) FileInputStream(File(a[0], n)).use { Mocap.load(it) }
        val own = mesh("boats/police/launch_1.mesh") + mesh("boats/police/interior_1.mesh") + mesh("boats/police/wheel.mesh").also { if (false) it.size }; val leaf = mesh("boats/police/door_1.mesh")
        fun pick(m: FloatArray, keep: (Float, Float, Float) -> Boolean): FloatArray { val o = ArrayList<Float>(); val s = STRIDE * 3; for (f in 0 until m.size / s) { var x = 0f; var y = 0f; var z = 0f; for (k in 0..2) { x += m[f * s + k * STRIDE] / 3; y += m[f * s + k * STRIDE + 1] / 3; z += m[f * s + k * STRIDE + 2] / 3 }; if (keep(x, y, z)) for (i in 0 until s) o.add(m[f * s + i]) }; return o.toFloatArray() }
        val hull = mesh("boats/police/launch_1.mesh") + mesh("boats/police/interior_1.mesh"); val open = pick(hull) { x, y, z -> !(z > 0.80f && y > 0.72f && x > -0.74f) && !(z > 1.80f && x > -0.74f) }; val top = pick(hull) { x, y, z -> !(z > 1.60f && x > -0.74f) }
        val you = BoardDump.person(a[0], a.getOrElse(3) { "mhp_bruce" }); val w = HelmWalk(); val act = Act(); val hand = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.012f); val walk = 0
        val driver = Act().also { it.body = Act.Body.SIT; it.x = HelmWalk.SEAT[0]; it.y = HelmWalk.SEAT[1]; it.z = HelmWalk.SEAT[2]; it.seat = HelmWalk.SEAT[2] - HelmWalk.SOLE }
        var t = 0f; var next = from; var n = 0; val dt = 1f / 60f; val gz = floatArrayOf(1f, 0f, 0f); val now = FloatArray(3); var rail = 0f; val was = Array(4) { FloatArray(3) }; val at = FloatArray(3); val plant = BooleanArray(2)
        var slip = 0f; var slipAt = 0f; var jerk = 0f; var jerkAt = 0f; var roof = 0f; var roofAt = 0f; var lost = 0f; var lostAt = 0f; var hj = 0f; var hjAt = 0f; var outS = 0f; var backS = 0f; var inFrame = 0f; var frameAt = 0f; var last = HelmWalk.Step.HELM
        fun tris(r: Raster, m: FloatArray, dx: Float, dy: Float, c: Int) { val p = FloatArray(9); for (f in 0 until m.size / STRIDE / 3) { val o = f * 3 * STRIDE; for (k in 0..2) { p[k * 3] = m[o + k * STRIDE] + dx; p[k * 3 + 1] = m[o + k * STRIDE + 1] + dy; p[k * 3 + 2] = m[o + k * STRIDE + 2] }; r.tri(p, c, null) } }
        fun who(r: Raster, s: List<Pair<BodyRig.Companion.Skin, FloatArray>>) { val p = FloatArray(9); val nn = FloatArray(9); for ((k, pv) in s) for (q in 0 until k.idx.size / 3) { for (e in 0..2) for (i in 0..2) { p[e * 3 + i] = pv[k.idx[q * 3 + e] * 6 + i]; nn[e * 3 + i] = pv[k.idx[q * 3 + e] * 6 + 3 + i] }; r.tri(p, colour(k.kind), nn) } }
        for (i in 0..60) { driver.let { d -> d.left = null }; w.reset(); you.body.update(driver, dt, 1f) }
        w.tall = you.body.headUp; println("head joint at %.3f".format(w.tall)); w.out(side)
        while (t < 30f) {
            if (w.step != last) { println("%.2f %s".format(t, w.step)); if (w.step == HelmWalk.Step.RAIL) outS = t; if (w.step == HelmWalk.Step.BACK) backS = t; last = w.step }
            if (w.step == HelmWalk.Step.RAIL) { rail += dt; act.body = Act.Body.STAND; act.x = HelmWalk.RAIL_X; act.y = side * HelmWalk.RAIL_Y; act.z = HelmWalk.SOLE; act.yaw = side * PI.toFloat() / 2f; act.bend = 0.03f; act.left = null; act.right = null; act.lookYaw = 0f; act.lookPitch = 0.1f; act.twist = 0f; act.side = 0f; act.stance = 0.34f; if (rail > 0.8f) w.home(act.x, act.y, act.yaw) }
            if (w.step == HelmWalk.Step.HELM) { println("back at the wheel at %.2f".format(t)); break }
            w.update(dt, act); you.body.update(act, dt, 1f); val b = you.body
            for (i in 0..1) { b.footAt(i, at); val d = b.planted(i); if (d && plant[i] && t > 0.1f) { val s = hypot(at[0] - was[i][0], at[1] - was[i][1]) / dt; if (s > slip) { slip = s; slipAt = t } }; plant[i] = d; at.copyInto(was[i]) }
            val cs = cos(b.yaw); val sn = sin(b.yaw); val e = b.eye; val ex = floatArrayOf(b.x - e[1] * cs - e[0] * sn, b.y - e[1] * sn + e[0] * cs, b.z + e[2]); val sp = sqrt((ex[0] - was[2][0]).pow(2) + (ex[1] - was[2][1]).pow(2) + (ex[2] - was[2][2]).pow(2)) / dt; if (t > 0.1f && sp > jerk) { jerk = sp; jerkAt = t }; if (System.getenv("EYE") != null && sp > 1.5f) println("  %.2f eyes %.1f m/s at %.2f %.2f %.2f, hips %.2f %.2f yaw %.2f".format(t, sp, ex[0], ex[1], ex[2], b.x, b.y, b.yaw)); ex.copyInto(was[2])
            val g = if (w.step == HelmWalk.Step.OPEN) act.right else if (w.step == HelmWalk.Step.PULL) act.right else null; if (g != null && w.door > 0.02f) { val h = b.hands[1]; val q = sqrt((h[0] - g.p[0]).pow(2) + (h[1] - g.p[1]).pow(2) + (h[2] - g.p[2]).pow(2)); if (q > lost) { lost = q; lostAt = t } }
            for (s in 0..1) { val h = b.hands[s]; val q = if (s == 0) was[3] else keep; val v = sqrt((h[0] - q[0]).pow(2) + (h[1] - q[1]).pow(2) + (h[2] - q[2]).pow(2)) / dt; if (t > 0.1f && v > hj) { hj = v; hjAt = t }; h.copyInto(q) }
            w.gaze(act, now); for (i in 0..2) gz[i] += (now[i] - gz[i]) * (1f - exp(-dt * 5f))
            // the head under the roof, and in the doorway
            if ((t * 60).toInt() % 4 == 0) { val sk = BoardDump.skin(you); var hr = -9f; for ((_, pv) in sk) for (q in 0 until pv.size / 6) { val x = pv[q * 6]; val y = pv[q * 6 + 1]; val z = pv[q * 6 + 2]; if (x > -0.70f && x < 1.1f) hr = max(hr, z - 1.885f); if (x > -0.70f && x < 1.1f && z - 1.885f > roof) { roof = z - 1.885f; roofAt = t }; if (x < -0.76f && x > -0.80f) { val o = max(max(0.115f - y, y - 0.685f), z - 1.90f); if (o > inFrame) { inFrame = o; frameAt = t } } }
            if (System.getenv("LOG") != null && (t * 60).toInt() % 12 == 0) println("%.2f %s x %.2f head %.0f mm over".format(t, w.step, act.x, hr * 1000))
            if (t >= next && t <= to) { next += every; val c = floatArrayOf(-0.75f, 0.1f, 1.05f); val shots = ArrayList<Shot>(); val dx = -w.shift; val dy = -HelmWalk.DOOR_W * w.door
                fun view(r: Raster, m: FloatArray, p: List<Pair<BodyRig.Companion.Skin, FloatArray>>) { tris(r, m, 0f, 0f, 0xD8DCE2); tris(r, leaf, dx, dy, 0x6FA0D8); who(r, p); shots.add(r.shot()) }
                view(Raster(floatArrayOf(-0.75f, 4.4f, 1.5f), c, 0.62f), open, sk); view(Raster(floatArrayOf(-4.4f, 1.0f, 1.9f), c, 0.60f), hull, sk); view(Raster(floatArrayOf(-2.6f, 2.4f, 4.2f), c, 0.62f), top, sk); view(Raster(ex, floatArrayOf(ex[0] + gz[0], ex[1] + gz[1], ex[2] + gz[2]), 1.0f), hull, sk.filter { it.first.kind in 7..10 })
                val img = BufferedImage(W * 4, H, 1); for ((k, s) in shots.withIndex()) img.setRGB(k * W, 0, W, H, s.px, 0, W); img.createGraphics().apply { color = java.awt.Color.BLACK; font = font.deriveFont(26f); drawString("%.2f %s".format(t, w.step), 8, 30) }; javax.imageio.ImageIO.write(img, "jpg", File(out, "f%04d.jpg".format(n++))) } }
            t += dt
        }
        println("out in %.1f s, back in %.1f s. planted foot %.2f m/s (%.1f), eyes %.2f m/s (%.1f), hands %.1f m/s (%.1f), hand off the handle %.0f mm (%.1f), over the ceiling %.0f mm (%.1f), into the door frame %.0f mm (%.1f)".format(outS, t - backS, slip, slipAt, jerk, jerkAt, hj, hjAt, lost * 1000, lostAt, roof * 1000, roofAt, inFrame * 1000, frameAt))
    }
    private val keep = FloatArray(3)
}
