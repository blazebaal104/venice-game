// The same scene at 1x and hurried, side by side, without a phone: baker/HurryTests' film of the real shift (core/Ambulance, core/SceneClock, core/BodyPose), drawn.
// HurryShots ASSETS OUTDIR rescue|hand lie|cpr FROM TO EVERY "yaw,pitch,dist,x,y,z"  -> OUTDIR/NNNN.jpg: 1x | before | now, at the same moment of the scene
package tools

import baker.HurryFilm
import com.blazebaal.venice.core.*
import java.awt.image.BufferedImage
import java.io.File
import java.io.FileInputStream
import kotlin.math.*

object HurryShots {
    private fun mesh(f: File) = FleetBake.readMesh(f.inputStream())
    private class P(val rig: BodyRig, val skins: ArrayList<BodyRig.Companion.Skin>, val body: BodyPose)
    @JvmStatic fun main(args: Array<String>) {
        val film = HurryFilm(File(args[0]), WorldMap(MapData(File(args[0], "venice.map").inputStream().buffered(1 shl 16)))); val out = File(args[1]).also { it.mkdirs() }; val rescue = args[2] == "rescue"; val cpr = args[3] == "cpr"
        val from = args[4].toFloat(); val to = args[5].toFloat(); val every = args[6].toFloat(); val view = args[7].split(",").map { it.toFloat() }
        val A = args[0] + "/jobs/ambulance/amb_"; val hull = mesh(File(A + "hull_1.mesh")); val door = mesh(File(A + "door_1.mesh")); val bed = mesh(File(A + "stretcher_1.mesh")); val chair = mesh(File(A + "chair_1.mesh")); val skins = film.cast.associateWith { n -> val s = ArrayList<BodyRig.Companion.Skin>(); BodyRig.read(FileInputStream(File(args[0], "characters/$n.chr")), s); s }
        fun picture(sc: AmbulanceScene, bodies: List<BodyPose>): BufferedImage { val side = sc.side; val e = sc.berthE; val qz = sc.quayZ; val ps = bodies.mapIndexed { i, b -> P(b.rig, skins.getValue(film.cast[i]), b) }; val v = listOf(0f) + view; val d = PI.toFloat() / 180f; val at = floatArrayOf(v[4], v[5] * side, v[6]); val ya = v[1] * d * side; val pi = v[2] * d
                val r = Raster(floatArrayOf(at[0] + v[3] * cos(ya) * cos(pi), at[1] + v[3] * sin(ya) * cos(pi), at[2] + v[3] * sin(pi)), at, 0.75f); val q = FloatArray(9)
                fun put(m: FloatArray, f: (Float, Float, Float) -> FloatArray, cut: Boolean = false) { for (a in 0 until m.size / 36) { var up = -9f; for (c in 0..2) { val o = f(m[a * 36 + c * 12], m[a * 36 + c * 12 + 1], m[a * 36 + c * 12 + 2]); for (w in 0..2) q[c * 3 + w] = o[w]; up = max(up, m[a * 36 + c * 12 + 2]) }
                    if (cut && up > 1.35f) continue
                    fun g(w: Int): Int { val glow = m[a * 36 + 8]; return if (glow > 100f) 170 else (m[a * 36 + 9 + w].coerceIn(0f, 1f).pow(0.45f) * 255).toInt() }; r.tri(q, (g(0) shl 16) or (g(1) shl 8) or g(2), null) } }
                put(hull, { x, y, z -> floatArrayOf(x, y, z) }, v.size > 7)
                if (v.size <= 7) for (s in listOf(1f, -1f)) { val c = cos(-3f * sc.doors); val n = sin(-3f * sc.doors); put(door, { x, y, z -> floatArrayOf(AmbBoat.AFT - 0.03f + c * x - n * y, s * (AmbBoat.DOOR + n * x + c * y), z) }) }
                if (sc.bedShown) { val cy = cos(sc.bedYaw); val sy = sin(sc.bedYaw); val cp = cos(sc.bedPitch); val sp = sin(sc.bedPitch); put(bed, { x, y, z -> val u = x * cp - z * sp; floatArrayOf(sc.bed[0] + cy * u - sy * y, sc.bed[1] + sy * u + cy * y, sc.bed[2] + x * sp + z * cp) }) }
                if (rescue && sc.sitting) { val h = sc.chair; val c = cos(h[3]); val n = sin(h[3]); put(chair, { x, y, z -> floatArrayOf(h[0] + c * x - n * y, h[1] + n * x + c * y, h[2] + z) }) }
                // the quay
                for (gx in -14..8) for (gy in 0..7) { val x = gx * 0.5f; val y = e + gy * 0.5f; val z = qz; val col = if ((gx + gy) % 2 == 0) 0x8C8880 else 0x7E7A72; for (w in 0..1) { val u = if (w == 0) floatArrayOf(x, y, x + .5f, y, x + .5f, y + .5f) else floatArrayOf(x, y, x + .5f, y + .5f, x, y + .5f); for (c in 0..2) { q[c * 3] = u[c * 2]; q[c * 3 + 1] = u[c * 2 + 1] * side; q[c * 3 + 2] = z }; r.tri(q, col, null) } }
                for ((k, p) in sc.all.withIndex()) if (p.shown) {
                    val b = ps[k].body; val sk = b.skin; val cs = cos(b.yaw); val sn = sin(b.yaw)
                    for (s in ps[k].skins) { if (s.kind == 6 && ("beard" in s.tex || "goatee" in s.tex || "mustache" in s.tex)) continue
                        val pv = FloatArray(s.nVerts * 3)
                        for (n in 0 until s.nVerts) { val o = n * 32; val x = s.verts.getFloat(o); val y = s.verts.getFloat(o + 4); val z = s.verts.getFloat(o + 8); var X = 0f; var Y = 0f; var Z = 0f
                            for (h in 0..3) { val w = (s.verts.get(o + 28 + h).toInt() and 255) / 255f; if (w == 0f) continue; val m = (s.verts.get(o + 24 + h).toInt() and 255) * 12; X += w * (sk[m] * x + sk[m + 1] * y + sk[m + 2] * z + sk[m + 3]); Y += w * (sk[m + 4] * x + sk[m + 5] * y + sk[m + 6] * z + sk[m + 7]); Z += w * (sk[m + 8] * x + sk[m + 9] * y + sk[m + 10] * z + sk[m + 11]) }
                            pv[n * 3] = b.x - Y * cs - X * sn; pv[n * 3 + 1] = b.y - Y * sn + X * cs; pv[n * 3 + 2] = Z + b.z }
                        val tint = intArrayOf(0xE06020, 0xE8902A, 0xB8B8C0, 0x40A0A0, 0x6080B0, 0x907050, 0xF0F0F0, 0xF0F0F0)[k]
                        for (n in 0 until s.idx.size / 3) { for (c in 0..2) for (w in 0..2) q[c * 3 + w] = pv[s.idx[n * 3 + c] * 3 + w]; var rx = 0f; var ry = 0f; var rz = 0f; for (c in 0..2) { val o = s.idx[n * 3 + c] * 32; rx += s.verts.getFloat(o) / 3; ry += s.verts.getFloat(o + 4) / 3; rz += s.verts.getFloat(o + 8) / 3 }; r.tri(q, if (k < 2 && (s.kind == 7 || s.kind == 8 || s.kind == 2)) crew(s.kind, rx, ry, rz, ps[k].rig) ?: colour(s.kind) else if (s.kind == 7) tint else colour(s.kind), null) } }
                }
                val im = BufferedImage(W, H, BufferedImage.TYPE_INT_RGB); im.setRGB(0, 0, W, H, r.shot().px, 0, W); return im }
        val n = ((to - from) / every).toInt(); val names = listOf("1x", "3x before", "3x now"); val all = Array(3) { arrayOfNulls<BufferedImage>(n + 1) }
        (0..2).toList().parallelStream().forEach { k -> val f = if (k == 0) film else HurryFilm(File(args[0]), film.world); var i = 0
            f.run(names[k], rescue, false, cpr, 60, { k > 0 }, old = k == 1) { _, sc, b, t -> if (i <= n && t >= from + i * every) { all[k][i] = picture(sc, b); while (i <= n && t >= from + i * every) i++ } } }
        for (i in 0..n) { val im = BufferedImage(W * 3, H, BufferedImage.TYPE_INT_RGB); val g = im.createGraphics(); for (k in 0..2) { var j = i; while (j > 0 && all[k][j] == null) j--; all[k][j]?.let { g.drawImage(it, W * k, 0, null) }; g.color = java.awt.Color(0, 0, 0, 170); g.fillRect(W * k, 0, W, 40); g.color = java.awt.Color.WHITE; g.font = java.awt.Font("SansSerif", 1, 22); g.drawString("${names[k]}   %.1f s".format(from + i * every), W * k + 12, 28) }; javax.imageio.ImageIO.write(im, "jpg", File(out, "%04d.jpg".format(i))) }
        println("${n + 1} pictures")
    }
}
