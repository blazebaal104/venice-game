// The pistol at the wheel (core/HelmGun) seen without a phone: HelmGunDump ASSETS OUT.png CHARACTER yaw,pitch,up[,reload[,turn]] ...   Each case: through his own eyes, from the front, from the right, the hand close.
package tools

import com.blazebaal.venice.core.*
import java.awt.image.BufferedImage
import java.io.*
import kotlin.math.*

object HelmGunDump {
    fun mesh(a: String, n: String) = FileInputStream(File(a, n)).use { FleetBake.readMesh(it) }
    @JvmStatic fun main(a: Array<String>) {
        FileInputStream(File(a[0], "jobs/police/fight.bin")).use { Mocap.load(it) }; val H = Helms.PILOTINA; val own = mesh(a[0], "boats/police/launch_1.mesh") + mesh(a[0], "boats/police/interior_1.mesh"); val gun = listOf("pistol", "pistol_slide").map { mesh(a[0], "jobs/gun/$it.mesh") }; val mag = mesh(a[0], "jobs/gun/pistol_mag.mesh")
        val who = BoardDump.person(a[0], a[2]); val rows = ArrayList<List<Shot>>()
        for (c in a.drop(3)) { val v = c.split(',').map { it.toFloat() }; val g = HelmGun(BodyPose(who.body.rig)); val n = who.body.rig.n; val skin = FloatArray(n * 12); val h = (System.getenv("HEIGHT") ?: "1").toFloat(); val seat = H.seat; val wh = H.wheel!!
            var t = 0f; while (t < 1.6f) { t += 1f / 60f; g.yaw = v[0]; g.pitch = v[1]; g.up = min(v[2], t * 2.5f); g.reload = v.getOrElse(3) { -1f }; g.update(1f / 60f, h, seat, H.feet[1] - 0.09f, wh, H.up, H.toward, v.getOrElse(4) { 0f }, skin) }
            val m = g.hold.gun; val r = g.body.wrist[1]; val D = 57.3f; println("%s %s: eyes off the sights %.1f mm, barrel %.2f %.2f asked %.2f %.2f, wrist %.0f %.0f %.0f, hand off %.1f mm, wheel hand off %.1f mm".format(a[2], c, g.miss * 1000, atan2(m[1], m[0]), asin(m[2].coerceIn(-1f, 1f)), v[0], v[1], r[0] * D, r[1] * D, r[2] * D,
                dist(g.act.right!!.p, g.body.hands[1]) * 1000, dist(g.act.left!!.p, g.body.hands[0]) * 1000))
            // the skin as Driver draws it: its own matrices, the root at the seat
            val pv = who.skins.filter { !(it.kind == 6 && ("beard" in it.tex || "goatee" in it.tex || "mustache" in it.tex)) }.map { s -> val q = FloatArray(s.nVerts * 6); for (i in 0 until s.nVerts) { val o = i * 32; val x = s.verts.getFloat(o); val y = s.verts.getFloat(o + 4); val z = s.verts.getFloat(o + 8); val nx = s.verts.get(o + 12).toFloat(); val ny = s.verts.get(o + 13).toFloat(); val nz = s.verts.get(o + 14).toFloat(); val e = FloatArray(6)
                for (k in 0..3) { val w = (s.verts.get(o + 28 + k).toInt() and 255) / 255f; if (w == 0f) continue; val j = (s.verts.get(o + 24 + k).toInt() and 255) * 12; for (u in 0..2) { e[u] += w * (skin[j + u * 4] * x + skin[j + u * 4 + 1] * y + skin[j + u * 4 + 2] * z + skin[j + u * 4 + 3]); e[3 + u] += w * (skin[j + u * 4] * nx + skin[j + u * 4 + 1] * ny + skin[j + u * 4 + 2] * nz) } }
                q[i * 6] = seat[0] - h * e[1]; q[i * 6 + 1] = seat[1] + h * e[0]; q[i * 6 + 2] = seat[2] + h * e[2]; q[i * 6 + 3] = -e[4]; q[i * 6 + 4] = e[3]; q[i * 6 + 5] = e[5] }; s to q }
            val shots = ArrayList<Shot>(); val e = g.eye; val hh = floatArrayOf(m[12], m[13], m[14])
            for (view in 0..4) { val ra = when (view) { 0 -> Raster(e, floatArrayOf(e[0] + cos(v[0]) * cos(v[1]), e[1] + sin(v[0]) * cos(v[1]), e[2] + sin(v[1])), 1.0f); 1 -> Raster(floatArrayOf(seat[0] + 2.3f * cos(v[0] + 0.35f), seat[1] + 2.3f * sin(v[0] + 0.35f), seat[2] + 0.9f), floatArrayOf(seat[0] + 0.25f, seat[1], seat[2] + 0.35f), 0.62f)
                2 -> Raster(floatArrayOf(seat[0] + 0.4f, seat[1] - 2.2f, seat[2] + 0.8f), floatArrayOf(seat[0] + 0.3f, seat[1], seat[2] + 0.35f), 0.62f); 3 -> Raster(floatArrayOf(hh[0] + 0.45f, hh[1] - 0.30f, hh[2] + 0.02f), hh, 0.40f); else -> Raster(floatArrayOf(hh[0] + 0.1f, hh[1] + 0.55f, hh[2] + 0.12f), hh, 0.45f) }
                val p = FloatArray(9); val nn = FloatArray(9)
                fun put(d: FloatArray, f: (Float, Float, Float) -> FloatArray, col: Int) { for (i in 0 until d.size / STRIDE / 3) { val o = i * 3 * STRIDE; for (k in 0..2) f(d[o + k * STRIDE], d[o + k * STRIDE + 1], d[o + k * STRIDE + 2]).copyInto(p, k * 3); ra.tri(p, col, null) } }
                if (view == 0 || view == 2) put(own, { x, y, z -> floatArrayOf(x, y, z) }, 0xD8DCE2) else if (view == 1) run { // the wheel alone, or the cabin hides him
                    for (i in 0 until 48) { val q = i * 0.1309f; for (k in 0..1) { val b = q + 0.1309f; val w = { an: Float, r0: Float -> floatArrayOf(wh[0] + r0 * cos(an) * H.up[0], wh[1] + r0 * sin(an), wh[2] + r0 * cos(an) * H.up[1]) }; val x0 = w(q, wh[3] - 0.012f); val x1 = w(b, wh[3] - 0.012f); val x2 = w(b, wh[3] + 0.012f); val x3 = w(q, wh[3] + 0.012f); for (tr in arrayOf(arrayOf(x0, x1, x2), arrayOf(x0, x2, x3))) { for (z in 0..2) tr[z].copyInto(p, z * 3); ra.tri(p, 0x303030, null) } } } }
                fun gm(q: FloatArray): (Float, Float, Float) -> FloatArray = { x, y, z -> FloatArray(3) { q[it] * x + q[4 + it] * y + q[8 + it] * z + q[12 + it] } }
                for ((i, d) in gun.withIndex()) put(d, gm(m), if (i == 0) 0x55606C else 0x38424E); if (g.hold.magIn) put(mag, gm(g.hold.mag), 0x707880)
                for ((s, q) in pv) { if (view == 0 && s.kind in listOf(3, 4, 5, 6, 13)) continue
                    if (view == 0 && s.kind == 1) { var lo = 9f; for (i in 0 until s.nVerts) lo = min(lo, q[i * 6 + 2]); if (lo > seat[2] + 0.4f) continue }
                    for (i in 0 until s.idx.size / 3) { for (k in 0..2) for (u in 0..2) { p[k * 3 + u] = q[s.idx[i * 3 + k] * 6 + u]; nn[k * 3 + u] = q[s.idx[i * 3 + k] * 6 + 3 + u] }; ra.tri(p, colour(s.kind), nn) } }
                shots.add(ra.shot()) }
            rows.add(shots) }
        val img = BufferedImage(W * 5, H1 * rows.size, 1); for ((j, r) in rows.withIndex()) for ((i, s) in r.withIndex()) img.setRGB(i * W, j * H1, W, H1, s.px, 0, W); javax.imageio.ImageIO.write(img, "png", File(a[1]))
    }
    private const val H1 = 620
    private fun dist(a: FloatArray, b: FloatArray) = sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2))
}
