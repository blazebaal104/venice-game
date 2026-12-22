// Pictures of the ambulance's scenes without a phone: core/AmbulanceScene run with core/BodyPose for everybody, the boat's
// own meshes round them. AmbulanceDump ASSETS OUT.png rescue|hand SIDE sit|lie "t,yaw,pitch,dist,x,y,z" ...
package tools

import com.blazebaal.venice.core.*
import java.awt.image.BufferedImage
import java.io.File
import java.io.FileInputStream
import kotlin.math.*

object AmbulanceDump {
    private fun mesh(f: File) = FleetBake.readMesh(f.inputStream())
    @JvmStatic fun main(args: Array<String>) {
        if (System.getenv("NOMOCAP") == null) Mocap.load(FileInputStream(File(args[0], "jobs/ambulance/mocap.bin")))
        val chars = listOf("mhp_bruce", "mhp_cameron", "mhp_ada", "mhp_grace", "mhp_dominic", "mhp_celeste", "mhp_bruce", "mhp_ada")
        class P(val rig: BodyRig, val skins: ArrayList<BodyRig.Companion.Skin>) { val body = BodyPose(rig) }
        val cache = HashMap<String, Pair<BodyRig, ArrayList<BodyRig.Companion.Skin>>>()
        fun load(n: String) = cache.getOrPut(n) { val s = ArrayList<BodyRig.Companion.Skin>(); BodyRig.read(FileInputStream(File(args[0], "characters/$n.chr")), s) to s }
        val rescue = args[2] == "rescue"; val side = args[3].toFloat(); val e = if (rescue) 1.5f else 1.6f; val qz = if (rescue) 1.1f else 0.85f
        val sc = AmbulanceScene(rescue, side, e, qz, args[4] == "sit", 2, true, args[4] == "cpr"); println("lasts ${sc.duration}")
        val ps = List(8) { val (r, s) = load(chars[it]); P(r, s) }
        val A = args[0] + "/jobs/ambulance/amb_"; val hull = mesh(File(A + "hull_1.mesh")); val door = mesh(File(A + "door_1.mesh")); val bed = mesh(File(A + "stretcher_1.mesh")); val chair = mesh(File(A + "chair_1.mesh"))
        val shots = args.drop(5).map { it.split(',').map { q -> q.toFloat() } }.sortedBy { it[0] }; val pics = ArrayList<Shot>(); var t = -1.5f; val dt = 1f / 60f; var i = 0
        while (i < shots.size) {
            if (t < 0f) sc.waiting(t) else sc.at(t, t)
            for ((k, p) in sc.all.withIndex()) if (p.shown) ps[k].body.update(p.act, dt, 1f)
            sc.chest = ps[2].body.chestUp()
            if (t >= shots[i][0]) {
                if (args[4] == "cpr") { val c = FloatArray(3); ps[2].body.joint(ps[2].rig.chest, c); val h = ps[1].body.hands; println("t %.2f hands %.2f %.2f %.2f chest joint %.2f %.2f %.2f".format(t, (h[0][0] + h[1][0]) / 2, (h[0][1] + h[1][1]) / 2, (h[0][2] + h[1][2]) / 2, c[0], c[1], c[2])) }
                val v = shots[i++]; val d = PI.toFloat() / 180f; val at = floatArrayOf(v[4], v[5] * side, v[6]); val ya = v[1] * d * side; val pi = v[2] * d
                val r = Raster(floatArrayOf(at[0] + v[3] * cos(ya) * cos(pi), at[1] + v[3] * sin(ya) * cos(pi), at[2] + v[3] * sin(pi)), at, 0.75f); val q = FloatArray(9)
                fun put(m: FloatArray, f: (Float, Float, Float) -> FloatArray, cut: Boolean = false) { for (a in 0 until m.size / 36) { var up = -9f; for (c in 0..2) { val o = f(m[a * 36 + c * 12], m[a * 36 + c * 12 + 1], m[a * 36 + c * 12 + 2]); for (w in 0..2) q[c * 3 + w] = o[w]; up = max(up, m[a * 36 + c * 12 + 2]) }
                    if (cut && up > 1.35f) continue
                    fun g(w: Int): Int { val glow = m[a * 36 + 8]; return if (glow > 100f) 170 else (m[a * 36 + 9 + w].coerceIn(0f, 1f).pow(0.45f) * 255).toInt() }; r.tri(q, (g(0) shl 16) or (g(1) shl 8) or g(2), null) } }
                put(hull, { x, y, z -> floatArrayOf(x, y, z) }, v.size > 7)
                if (v.size <= 7) for (s in listOf(1f, -1f)) { val c = cos(-3f * sc.doors); val n = sin(-3f * sc.doors); put(door, { x, y, z -> floatArrayOf(AmbBoat.AFT - 0.03f + c * x - n * y, s * (AmbBoat.DOOR + n * x + c * y), z) }) }
                if (sc.bedShown) { val cy = cos(sc.bedYaw); val sy = sin(sc.bedYaw); val cp = cos(sc.bedPitch); val sp = sin(sc.bedPitch); put(bed, { x, y, z -> val u = x * cp - z * sp; floatArrayOf(sc.bed[0] + cy * u - sy * y, sc.bed[1] + sy * u + cy * y, sc.bed[2] + x * sp + z * cp) }) }
                if (rescue && args[4] == "sit") { val h = sc.chair; val c = cos(h[3]); val n = sin(h[3]); put(chair, { x, y, z -> floatArrayOf(h[0] + c * x - n * y, h[1] + n * x + c * y, h[2] + z) }) }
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
                    val err = floatArrayOf(0f, 0f); p.act.left?.let { g -> err[0] = sqrt((0..2).sumOf { ((g.p[it] - b.hands[0][it]) * (g.p[it] - b.hands[0][it])).toDouble() }).toFloat() }; p.act.right?.let { g -> err[1] = sqrt((0..2).sumOf { ((g.p[it] - b.hands[1][it]) * (g.p[it] - b.hands[1][it])).toDouble() }).toFloat() }
                    if (err[0] > 0.02f || err[1] > 0.02f) println("t %.2f person $k hands off by %.0f / %.0f mm".format(t, err[0] * 1000, err[1] * 1000))
                }
                pics.add(r.shot())
            }
            t += dt
        }
        val cols = min(5, pics.size); val rows = (pics.size + cols - 1) / cols; val img = BufferedImage(W * cols, H * rows, BufferedImage.TYPE_INT_RGB); for ((k, s) in pics.withIndex()) img.setRGB(k % cols * W, k / cols * H, W, H, s.px, 0, W)
        javax.imageio.ImageIO.write(img, "png", File(args[1]))
    }
}

fun crew(kind: Int, x: Float, y: Float, z: Float, g: com.blazebaal.venice.core.BodyRig): Int? {
    val sx = kotlin.math.abs(g.rest[g.upper[0] * 3]); val H = g.rest[g.upper[0] * 3 + 2] / 0.815f; val sz = H * 0.815f; val k = H / 1.8f; val hip = g.rest[g.thigh[0] * 3 + 2]; val knee = hip * 0.54f; val ax = kotlin.math.abs(x)
    val O = 0xF26A1E; val Y = 0xD8E822; val S = 0xC8CCD0; val N = 0x1A2238; val W = 0xF4F4F4
    if (kind == 8 || kind == 2 && z < hip) { if (z < 0.13f) return null; val d = (knee - z) / k; val b = minOf(kotlin.math.abs(d - 0.07f), kotlin.math.abs(d - 0.17f)); return if (b < 0.024f) S else if (b < 0.034f) Y else O }
    if (kind == 2 || ax > sx + 0.02f) { val a = kotlin.math.hypot(ax - sx, z - sz) / k; if (z > sz + 0.03f || a > 0.50f) return null; val b = minOf(kotlin.math.abs(a - 0.24f), kotlin.math.abs(a - 0.38f)); return if (b < 0.022f) S else if (a < 0.17f) Y else if (a < 0.178f) N else O }
    val dz = (sz - z) / k; val b = minOf(kotlin.math.abs(dz - 0.25f), kotlin.math.abs(dz - 0.36f)); var c = if (b < 0.025f) S else if (dz < 0.075f) Y else if (dz < 0.083f) N else O
    val qx = kotlin.math.abs(if (y < 0f) x / k - 0.085f else x / k); val qy = kotlin.math.abs(dz - (if (y < 0f) 0.145f else 0.155f)); val r = if (y < 0f) 0.034f else 0.072f; if (maxOf(qx, qy) < r && minOf(qx, qy) < r * 0.36f) c = W; return c }
