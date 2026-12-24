// How people walk (core/BodyPose) seen without a phone: WalkDump ASSETS OUTDIR WHO: start, walk, turn, stop, up and down three steps; from the side and three quarters.
package tools

import com.blazebaal.venice.core.*
import java.awt.image.BufferedImage
import java.io.*
import kotlin.math.*

object WalkDump {
    /** how far a knee is bent (degrees) */
    fun bend(b: BodyPose, i: Int): Float {
        val r = b.rig; val m = b.skin
        fun j(k: Int) = FloatArray(3) { q -> val o = k * 12 + q * 4; m[o] * r.rest[k * 3] + m[o + 1] * r.rest[k * 3 + 1] + m[o + 2] * r.rest[k * 3 + 2] + m[o + 3] }
        fun len(a: FloatArray) = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
        val h = j(r.thigh[i]); val k = j(r.calf[i]); val f = j(r.foot[i]); val u = FloatArray(3) { k[it] - h[it] }; val v = FloatArray(3) { f[it] - k[it] }
        return acos(((u[0] * v[0] + u[1] * v[1] + u[2] * v[2]) / len(u) / len(v)).coerceIn(-1f, 1f)) * 57.3f
    }
    @JvmStatic fun main(a: Array<String>) {
    val out = File(a[1]).also { it.mkdirs() }; for (m in listOf("walk.bin", "people.bin")) File(a[0], "jobs/$m").inputStream().use { Mocap.load(it) }
    val you = BoardDump.person(a[0], a[2]); val b = you.body; val act = Act(); val dt = 1f / 60f; val stairs = a.size > 3; var x = 0f; var y = 0f; var yaw = 0f; var v = 0f; var n = 0
    fun ground(px: Float, py: Float) = if (!stairs) 0f else { val s = floor((px - 1.6f) / 0.30f) + 1f; if (px < 1.6f) 0f else if (px < 3.1f) min(5f, s) * 0.17f else if (px < 4.6f) 0.85f else max(0f, 5f - floor((px - 4.6f) / 0.30f) - 1f) * 0.17f }
    act.ground = if (stairs) { px, py -> ground(px, py) } else null
    val every = (System.getenv("EVERY") ?: "0.12").toFloat(); var next = 0f
    while (n++ < 60 * 9) { val t = n * dt
        val want = if (t < 0.6f) 0f else if (t < 6.2f) if (stairs && x in 1.0f..5.8f) 0.75f else (System.getenv("V") ?: "1.25").toFloat() else 0f; v += (want - v).coerceIn(-2.2f * dt, 1.8f * dt); if (!stairs && t in 3.2f..4.4f) yaw += 1.3f * dt
        x += cos(yaw) * v * dt; y += sin(yaw) * v * dt; act.x = x; act.y = y; act.yaw = yaw; act.z = ground(x, y); b.update(act, dt, 1f)
        if (n % 6 == 0 && System.getenv("KNEES") != null) println("%.1f knees %.0f %.0f".format(t, bend(b, 0), bend(b, 1)))
        if (t >= next && t in (System.getenv("FROM") ?: "0").toFloat()..(System.getenv("TO") ?: "9").toFloat()) { next = t + every; val ys = BoardDump.skin(you); val img = BufferedImage(W * 2, H, 1)
            for (k in 0..1) { val an = yaw + (if (k == 0) -1.57f else -0.6f); val c = floatArrayOf(b.x, b.y, b.z + 0.9f); val ra = Raster(floatArrayOf(c[0] + cos(an) * 3.9f, c[1] + sin(an) * 3.9f, c[2] + 0.25f), c, 0.56f); val p = FloatArray(9); val nn = FloatArray(9)
                for ((kk, pv) in ys) for (e in 0 until kk.idx.size / 3) { for (w in 0..2) for (i in 0..2) { p[w * 3 + i] = pv[kk.idx[e * 3 + w] * 6 + i]; nn[w * 3 + i] = pv[kk.idx[e * 3 + w] * 6 + 3 + i] }; ra.tri(p, if (kk.kind == 7) 0x3A78B8 else if (kk.kind == 8) 0x505468 else 0xD8A878, nn) }
                for (i in -40..60) { val gx = i * 0.1f + floor(b.x * 10f) / 10f; for (j in -4..4) { val gy = b.y + j * 0.25f; val q = floatArrayOf(gx, gy, ground(gx, gy), gx + 0.1f, gy, ground(gx, gy), gx + 0.1f, gy + 0.25f, ground(gx, gy)); ra.tri(q, if ((i + 400 + floor(b.x * 10f).toInt()) % 5 == 0) 0x90A0A8 else 0xB8C4CA, null) } }
                img.setRGB(k * W, 0, W, H, ra.shot().px, 0, W) }
            img.createGraphics().apply { color = java.awt.Color.BLACK; drawString("%.2f".format(t), 6, 14) }; javax.imageio.ImageIO.write(img, "png", File(out, "%04d.png".format(n))) } } } }
