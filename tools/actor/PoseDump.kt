// Pictures of the poses of core/BodyPose without a phone: runs an Act for a while on a real character file, skins its mesh
// as the shader does and draws it with a small rasteriser (flat colours per part, props as bars and boxes).
//   PoseDump ASSETS OUT.png CHARACTER SCENE[@seconds] VIEW [SCENE VIEW ...]     VIEW: yaw,pitch,distance,targetX,targetY,targetZ or "l" / "r" (a hand, close)
package tools

import com.blazebaal.venice.core.*
import java.awt.image.BufferedImage
import java.io.File
import java.io.FileInputStream
import kotlin.math.*

fun g(x: Float, y: Float, z: Float, ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, r: Float, k: Grip.Kind = Grip.Kind.WRAP): Grip {
    val l = sqrt(ax * ax + ay * ay + az * az); val m = sqrt(bx * bx + by * by + bz * bz)
    return Grip(floatArrayOf(x, y, z), floatArrayOf(ax / l, ay / l, az / l), floatArrayOf(bx / m, by / m, bz / m), r, k)
}
/** a bar (a, b, radius) or a box (middle, half sizes, radius -1) */
class Prop(val a: FloatArray, val b: FloatArray, val r: Float)

/** the act of scene [name] at [t] seconds; the things held go into [props] */
fun scene(name: String, t: Float, a: Act, props: ArrayList<Prop>) {
    props.clear(); a.left = null; a.right = null
    fun bar(x: Float, y: Float, z: Float, dx: Float, dy: Float, dz: Float, l0: Float, l1: Float, r: Float) { val l = sqrt(dx * dx + dy * dy + dz * dz); props.add(Prop(floatArrayOf(x - dx / l * l0, y - dy / l * l0, z - dz / l * l0), floatArrayOf(x + dx / l * l1, y + dy / l * l1, z + dz / l * l1), r)) }
    fun box(x: Float, y: Float, z: Float, hx: Float, hy: Float, hz: Float) { props.add(Prop(floatArrayOf(x, y, z), floatArrayOf(hx, hy, hz), -1f)) }
    when (name) {
        "stand" -> {}
        "walk" -> a.x = max(0f, t - 0.3f) * 1.3f
        "slow" -> a.x = max(0f, t - 0.3f) * 0.5f
        "side" -> a.y = max(0f, t - 0.3f) * 0.6f
        "turn" -> a.yaw = max(0f, t - 0.3f) * 1.5f
        "bend" -> a.bend = 1f
        "pick" -> { a.bend = 0.9f; a.lookPitch = 0.6f; bar(0.42f, 0f, 0.05f, 0f, 1f, 0f, 0.5f, 0.9f, 0.012f); a.left = g(0.42f, 0.16f, 0.05f, 0f, -1f, 0f, 0.35f, 0f, 1f, 0.012f); a.right = g(0.42f, -0.16f, 0.05f, 0f, 1f, 0f, 0.35f, 0f, 1f, 0.012f) }
        "rod" -> { a.stride = 0.22f; a.stance = 0.32f
            val dx = 0.86f; val dy = 0.05f; val dz = 0.5f; bar(0.33f, -0.10f, 1.08f, dx, dy, dz, 0.32f, 2.2f, 0.013f)
            a.right = g(0.33f, -0.10f, 1.08f, dx, dy, dz, 0.1f, -0.9f, -0.35f, 0.013f); a.left = g(0.33f - dx * 0.25f, -0.10f - dy * 0.25f, 1.08f - dz * 0.25f, dx, dy, dz, 0.1f, 0.9f, -0.35f, 0.013f) }
        "crank" -> { a.stride = 0.22f; a.stance = 0.32f; a.lean = -0.06f
            val dx = 0.80f; val dy = 0.05f; val dz = 0.6f; bar(0.33f, -0.10f, 1.05f, dx, dy, dz, 0.32f, 2.2f, 0.013f)
            a.right = g(0.33f, -0.10f, 1.05f, dx, dy, dz, 0.1f, -0.9f, -0.35f, 0.013f)
            val w = t * 9f; val cx = 0.37f + cos(w) * 0.055f; val cz = 0.98f + sin(w) * 0.055f
            bar(0.37f, 0.0f, 0.98f, cos(w), 0f, sin(w), 0f, 0.055f, 0.004f); bar(cx, 0.02f, cz, 0f, 1f, 0f, 0.018f, 0.018f, 0.011f)
            a.left = g(cx, 0.02f, cz, 0f, -1f, 0f, -0.55f, 0.1f, 0.8f, 0.011f, Grip.Kind.PINCH) }
        "row" -> { val w = t * 2.6f; val s = sin(w); a.stride = 0.5f; a.stance = 0.3f; a.lean = 0.10f + 0.16f * s; a.twist = -0.25f - 0.1f * s; a.yaw = 0f
            // a long oar across the front, pushed forward: its blade out to starboard and behind
            val px = 0.42f + 0.16f * s; val pz = 1.12f - 0.05f * cos(w); val dx = 0.35f; val dy = -0.9f; val dz = -0.28f
            bar(px, 0.18f, pz, dx, dy, dz, 0.12f, 3.0f, 0.021f); val l = sqrt(dx * dx + dy * dy + dz * dz)
            a.left = g(px, 0.18f, pz, dx, dy, dz, -0.5f, 0f, 0.8f, 0.021f); val u = 0.42f / l; a.right = g(px + dx * u, 0.18f + dy * u, pz + dz * u, -dx, -dy, -dz, -0.5f, 0f, 0.8f, 0.021f) }
        "crate" -> { a.lean = -0.05f; box(0.36f, 0f, 0.80f, 0.17f, 0.24f, 0.15f)
            a.left = g(0.36f, 0.255f, 0.88f, 1f, 0f, 0f, 0f, 1f, 0.35f, 0.012f, Grip.Kind.HOOK); a.right = g(0.36f, -0.255f, 0.88f, 1f, 0f, 0f, 0f, -1f, 0.35f, 0.012f, Grip.Kind.HOOK); bar(0.36f, 0.255f, 0.88f, 1f, 0f, 0f, 0.07f, 0.07f, 0.012f); bar(0.36f, -0.255f, 0.88f, 1f, 0f, 0f, 0.07f, 0.07f, 0.012f) }
        "crateunder" -> { a.lean = -0.08f; box(0.34f, 0f, 1.02f, 0.17f, 0.22f, 0.14f); a.left = g(0.34f, 0.17f, 0.872f, 1f, 0f, 0f, 0f, 0.45f, -0.9f, 0.008f, Grip.Kind.HOOK); a.right = g(0.34f, -0.17f, 0.872f, 1f, 0f, 0f, 0f, -0.45f, -0.9f, 0.008f, Grip.Kind.HOOK) }
        "stretcher" -> { for (y in floatArrayOf(0.27f, -0.27f)) bar(0.02f, y, 0.74f, 1f, 0f, 0f, 0.08f, 1.9f, 0.016f)
            a.left = g(0.02f, 0.27f, 0.74f, 1f, 0f, 0f, 0f, 1f, 0f, 0.016f); a.right = g(0.02f, -0.27f, 0.74f, 1f, 0f, 0f, 0f, -1f, 0f, 0.016f) }
        "carry" -> { val x = max(0f, t - 0.3f) * 0.9f; a.x = x; for (y in floatArrayOf(0.27f, -0.27f)) bar(x + 0.02f, y, 0.74f, 1f, 0f, 0f, 0.08f, 1.9f, 0.016f)
            a.left = g(x + 0.02f, 0.27f, 0.74f, 1f, 0f, 0f, 0f, 1f, 0f, 0.016f); a.right = g(x + 0.02f, -0.27f, 0.74f, 1f, 0f, 0f, 0f, -1f, 0f, 0.016f) }
        "kneel" -> { a.body = Act.Body.KNEEL; a.lookPitch = 0.3f }
        "kneelwork" -> { a.body = Act.Body.KNEEL; a.bend = 0.6f; a.lookPitch = 0.6f; box(0.75f, 0f, 0.1f, 0.2f, 0.4f, 0.1f); a.left = g(0.72f, 0.10f, 0.2f, 0f, -1f, 0f, 0f, 0f, 1f, 0f, Grip.Kind.FLAT); a.right = g(0.72f, -0.12f, 0.2f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, Grip.Kind.FLAT) }
        "sit" -> { a.body = Act.Body.SIT; a.z = 0.45f; box(-0.05f, 0f, 0.225f, 0.22f, 0.25f, 0.225f) }
        "lie" -> { a.body = Act.Body.LIE; a.z = 0.5f; box(0f, 0f, 0.45f, 0.95f, 0.3f, 0.05f) }
        "sitdown" -> { if (t > 0.3f) { a.body = Act.Body.SIT; a.x = -0.42f; a.z = 0.45f }; box(-0.47f, 0f, 0.225f, 0.22f, 0.25f, 0.225f) }
        "kneeldown" -> if (t > 0.3f) a.body = Act.Body.KNEEL
        "wrap10", "wrap20", "wrap30" -> { val r = name.substring(4).toFloat() / 1000f; bar(0.35f, 0.15f, 1.1f, 0f, 0f, 1f, 0.3f, 0.3f, r); bar(0.35f, -0.15f, 1.1f, 0f, 0f, 1f, 0.3f, 0.3f, r); a.left = g(0.35f, 0.15f, 1.1f, 0f, 0f, 1f, 0.3f, 1f, 0f, r); a.right = g(0.35f, -0.15f, 1.1f, 0f, 0f, 1f, 0.3f, -1f, 0f, r) }
    }
}

const val W = 460; const val H = 620; const val AA = 2
class Shot(val px: IntArray)
/** triangles (9 floats + colour) into a picture */
class Raster(val eye: FloatArray, at: FloatArray, val fov: Float) {
    val z = FloatArray(W * H * AA * AA) { 1e9f }; val c = IntArray(W * H * AA * AA) { 0xB9C4CC }
    val f = FloatArray(3) { at[it] - eye[it] }.also { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); for (i in 0..2) v[i] /= l }
    val r = floatArrayOf(f[1], -f[0], 0f).also { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1]); v[0] /= l; v[1] /= l }
    val u = floatArrayOf(r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0])
    private val s = FloatArray(9)
    fun tri(p: FloatArray, col: Int, n: FloatArray?) {
        val k = H * AA * 0.5f / tan(fov * 0.5f)
        for (i in 0..2) { val x = p[i * 3] - eye[0]; val y = p[i * 3 + 1] - eye[1]; val w = p[i * 3 + 2] - eye[2]; val d = x * f[0] + y * f[1] + w * f[2]; if (d < 0.05f) return
            s[i * 3] = W * AA * 0.5f + (x * r[0] + y * r[1] + w * r[2]) / d * k; s[i * 3 + 1] = H * AA * 0.5f - (x * u[0] + y * u[1] + w * u[2]) / d * k; s[i * 3 + 2] = d }
        val ar = (s[3] - s[0]) * (s[7] - s[1]) - (s[6] - s[0]) * (s[4] - s[1]); if (abs(ar) < 1e-6f) return
        val x0 = max(0, floor(min(s[0], min(s[3], s[6]))).toInt()); val x1 = min(W * AA - 1, ceil(max(s[0], max(s[3], s[6]))).toInt()); val y0 = max(0, floor(min(s[1], min(s[4], s[7]))).toInt()); val y1 = min(H * AA - 1, ceil(max(s[1], max(s[4], s[7]))).toInt())
        // the flat normal, when the corners have none
        val fx = (p[4] - p[1]) * (p[8] - p[2]) - (p[5] - p[2]) * (p[7] - p[1]); val fy = (p[5] - p[2]) * (p[6] - p[0]) - (p[3] - p[0]) * (p[8] - p[2]); val fz = (p[3] - p[0]) * (p[7] - p[1]) - (p[4] - p[1]) * (p[6] - p[0])
        for (y in y0..y1) for (x in x0..x1) {
            val a = ((s[3] - x) * (s[7] - y) - (s[6] - x) * (s[4] - y)) / ar; val b = ((s[6] - x) * (s[1] - y) - (s[0] - x) * (s[7] - y)) / ar; val g = 1f - a - b
            if (a < 0f || b < 0f || g < 0f) continue
            val d = 1f / (a / s[2] + b / s[5] + g / s[8]); val o = y * W * AA + x; if (d >= z[o]) continue
            z[o] = d
            var nx = fx; var ny = fy; var nz = fz
            if (n != null) { nx = n[0] * a + n[3] * b + n[6] * g; ny = n[1] * a + n[4] * b + n[7] * g; nz = n[2] * a + n[5] * b + n[8] * g }
            var l = max(1e-9f, sqrt(nx * nx + ny * ny + nz * nz)); if (nx * f[0] + ny * f[1] + nz * f[2] > 0f && n == null) l = -l; nx /= l; ny /= l; nz /= l
            val v = (0.30f + 0.62f * max(0f, nx * 0.45f + ny * 0.35f + nz * 0.82f) + 0.22f * max(0f, -(nx * f[0] + ny * f[1] + nz * f[2])) + 0.08f * nz)
            fun q(sh: Int) = min(255, ((col shr sh and 255) * v).toInt()) shl sh
            c[o] = q(16) or q(8) or q(0)
        }
    }
    fun shot(): Shot { val o = IntArray(W * H); for (y in 0 until H) for (x in 0 until W) { var r0 = 0; var g0 = 0; var b0 = 0; for (j in 0 until AA) for (i in 0 until AA) { val v = c[(y * AA + j) * W * AA + x * AA + i]; r0 += v shr 16 and 255; g0 += v shr 8 and 255; b0 += v and 255 }; val n = AA * AA; o[y * W + x] = (r0 / n shl 16) or (g0 / n shl 8) or (b0 / n) }; return Shot(o) }
}

fun colour(k: Int) = when (k) { 1, 2 -> 0xE0AC8C; 3 -> 0xEEEEEE; 4 -> 0xF4F4F4; 5, 6, 13 -> 0x3A2A20; 7, 10 -> 0x4E7FA8; 8 -> 0x55586A; 9 -> 0x2C2C2C; else -> 0xD8B090 }

fun main(args: Array<String>) {
    val skins = ArrayList<BodyRig.Companion.Skin>(); val rig = BodyRig.read(FileInputStream(File(args[0], "characters/${args[2]}.chr")), skins)
    val shots = ArrayList<Shot>(); val p = FloatArray(9); val nn = FloatArray(9)
    var i = 3
    while (i + 1 < args.size) {
        val nm = args[i].substringBefore('@'); val until = args[i].substringAfter('@', "2.0").toFloat(); val body = BodyPose(rig); val a = Act(); val props = ArrayList<Prop>()
        var t = 0f; while (t <= until) { scene(nm, t, a, props); body.update(a, 1f / 60f, 1f); t += 1f / 60f }
        val deg = 180f / PI.toFloat()
        println("$nm root %.2f %.2f %.2f wrists L %.0f %.0f %.0f R %.0f %.0f %.0f deg; hands off by L %.1f R %.1f mm".format(body.x, body.y, body.z, body.wrist[0][0] * deg, body.wrist[0][1] * deg, body.wrist[0][2] * deg, body.wrist[1][0] * deg, body.wrist[1][1] * deg, body.wrist[1][2] * deg,
            a.left?.let { dist(it.p, body.hands[0]) * 1000f } ?: 0f, a.right?.let { dist(it.p, body.hands[1]) * 1000f } ?: 0f))
        val view = args[i + 1]; val at: FloatArray; val eye: FloatArray; var fov = 0.6f
        val v = if (view[0] in "lr") { // a hand: "l", or "l,yaw,pitch"
            val w = view.split(','); val hh = body.hands[if (view[0] == 'l') 0 else 1]; floatArrayOf(w.getOrElse(1) { "40" }.toFloat(), w.getOrElse(2) { "20" }.toFloat(), 0.62f, hh[0], hh[1], hh[2]).also { fov = 0.42f } }
        else { val w = view.split(',').map { it.toFloat() }; floatArrayOf(w[0], w[1], w[2], body.x + w.getOrElse(3) { 0.1f }, body.y + w.getOrElse(4) { 0f }, w.getOrElse(5) { 0.92f }) }
        at = floatArrayOf(v[3], v[4], v[5]); val ya = v[0] / deg; val pi = v[1] / deg
        eye = floatArrayOf(at[0] + v[2] * cos(ya) * cos(pi), at[1] + v[2] * sin(ya) * cos(pi), at[2] + v[2] * sin(pi))
        val ras = Raster(eye, at, fov); val cs = cos(body.yaw); val sn = sin(body.yaw); val sk = body.skin
        for (s0 in skins) { val s = if (System.getenv("FAR") == null) s0 else BodyRig.Companion.Skin(s0.kind, s0.tex, s0.nVerts, s0.verts, BodyLod.thin(s0.verts, s0.nVerts, s0.idx, 0.028f))   // FAR=1: what is drawn beyond 18 m
            if (s.kind == 6 && ("beard" in s.tex || "goatee" in s.tex || "mustache" in s.tex)) continue
            val pv = FloatArray(s.nVerts * 6)
            for (q in 0 until s.nVerts) { val o = q * 32; val x = s.verts.getFloat(o); val y = s.verts.getFloat(o + 4); val z = s.verts.getFloat(o + 8); val nx = s.verts.get(o + 12).toFloat(); val ny = s.verts.get(o + 13).toFloat(); val nz = s.verts.get(o + 14).toFloat()
                for (k in 0..3) { val w = (s.verts.get(o + 28 + k).toInt() and 255) / 255f; if (w == 0f) continue; val m = (s.verts.get(o + 24 + k).toInt() and 255) * 12
                    for (r in 0..2) { pv[q * 6 + r] += w * (sk[m + r * 4] * x + sk[m + r * 4 + 1] * y + sk[m + r * 4 + 2] * z + sk[m + r * 4 + 3]); pv[q * 6 + 3 + r] += w * (sk[m + r * 4] * nx + sk[m + r * 4 + 1] * ny + sk[m + r * 4 + 2] * nz) } }
                val mx = pv[q * 6]; val my = pv[q * 6 + 1]; pv[q * 6] = body.x - my * cs - mx * sn; pv[q * 6 + 1] = body.y - my * sn + mx * cs; pv[q * 6 + 2] += body.z
                val ax = pv[q * 6 + 3]; val ay = pv[q * 6 + 4]; pv[q * 6 + 3] = -ay * cs - ax * sn; pv[q * 6 + 4] = -ay * sn + ax * cs }
            for (q in 0 until s.idx.size / 3) { for (k in 0..2) for (r in 0..2) { p[k * 3 + r] = pv[s.idx[q * 3 + k] * 6 + r]; nn[k * 3 + r] = pv[s.idx[q * 3 + k] * 6 + 3 + r] }; ras.tri(p, colour(s.kind), nn) }
        }
        fun quad(a0: FloatArray, a1: FloatArray, a2: FloatArray, a3: FloatArray, col: Int) { for (w in arrayOf(arrayOf(a0, a1, a2), arrayOf(a0, a2, a3))) { for (k in 0..2) for (r in 0..2) p[k * 3 + r] = w[k][r]; ras.tri(p, col, null) } }
        for (whole in props) if (whole.r > 0f) for (cut in 0..15) {
            // in short pieces, so that one behind the camera doesn't take the bar with it
            val pr = Prop(FloatArray(3) { whole.a[it] + (whole.b[it] - whole.a[it]) * cut / 16f }, FloatArray(3) { whole.a[it] + (whole.b[it] - whole.a[it]) * (cut + 1) / 16f }, whole.r)
            val d = FloatArray(3) { pr.b[it] - pr.a[it] }; val l = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]); for (k in 0..2) d[k] /= l; val fr = FloatArray(9); BodyMath.frame(d[0], d[1], d[2], 0.3f, 0.2f, 0.9f, fr, 0)
            fun ring(o: FloatArray, w: Int): FloatArray { val an = w * PI.toFloat() / 8f; return FloatArray(3) { o[it] + pr.r * (fr[3 + it] * cos(an) + fr[6 + it] * sin(an)) } }
            for (w in 0..15) { quad(ring(pr.a, w), ring(pr.b, w), ring(pr.b, w + 1), ring(pr.a, w + 1), 0xC07030); quad(pr.a, ring(pr.a, w), ring(pr.a, w + 1), pr.a, 0x905020); quad(pr.b, ring(pr.b, w), ring(pr.b, w + 1), pr.b, 0x905020) }
        } else for (ax in 0..2) { val pr = whole; for (sg in intArrayOf(-1, 1)) { fun c(u: Int, w: Int) = FloatArray(3).also { it[ax] = pr.a[ax] + sg * pr.b[ax]; val b = (ax + 1) % 3; val e = (ax + 2) % 3; it[b] = pr.a[b] + u * pr.b[b]; it[e] = pr.a[e] + w * pr.b[e] }
            quad(c(-1, -1), c(1, -1), c(1, 1), c(-1, 1), 0xB89060) } }
        // the floor, squares of 25 cm
        for (gx in -6..6) for (gy in -6..6) { val x = floor(body.x / 0.5f) * 0.5f + gx * 0.25f; val y = gy * 0.25f; quad(floatArrayOf(x, y, 0f), floatArrayOf(x + 0.25f, y, 0f), floatArrayOf(x + 0.25f, y + 0.25f, 0f), floatArrayOf(x, y + 0.25f, 0f), if ((gx + gy) and 1 == 0) 0x8A9A8A else 0x9AAA9A) }
        shots.add(ras.shot()); i += 2
    }
    val cols = min(4, shots.size); val rows = (shots.size + cols - 1) / cols; val img = BufferedImage(W * cols, H * rows, BufferedImage.TYPE_INT_RGB)
    for ((k, s) in shots.withIndex()) img.setRGB(k % cols * W, k / cols * H, W, H, s.px, 0, W)
    javax.imageio.ImageIO.write(img, "png", File(args[1]))
}
private fun dist(a: FloatArray, b: FloatArray) = sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2))
