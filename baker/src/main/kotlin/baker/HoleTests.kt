package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*

/** the bullets' holes: every one lies on a real surface of the boat, whole or cut at its edge, and none hangs in the air */
fun holeTests(assets: String, check: (String, () -> String) -> Unit) {
    fun mesh(f: String) = File(assets, f).inputStream().use { FleetBake.readMesh(it) }
    val id = FloatArray(16) { if (it % 5 == 0) 1f else 0f }
    // how far a point is from the nearest triangle of a mesh
    fun off(d: FloatArray, st: Int, x: Float, y: Float, z: Float): Float { var best = 9f; var i = 0; while (i + st * 3 <= d.size) { val o = i; i += st * 3
        fun c(v: Int, k: Int) = d[o + v * st + k]
        var out = false; for ((k, w) in floatArrayOf(x, y, z).withIndex()) { val lo = min(c(0, k), min(c(1, k), c(2, k))); val hi = max(c(0, k), max(c(1, k), c(2, k))); if (w < lo - best || w > hi + best) out = true }; if (out) continue
        best = min(best, near(floatArrayOf(x, y, z), FloatArray(3) { c(0, it) }, FloatArray(3) { c(1, it) }, FloatArray(3) { c(2, it) })) }; return best }
    check("bullet holes: all of them on the boat's own surface, on the launch and on every boat that runs, never in the air") {
        val r = java.util.Random(7); var shots = 0; var into = 0; var retried = 0; var worst = 0f; var most = 0; var slow = 0L; var empty = 0
        val dump = System.getenv("HOLES")?.let { "boats/police/launch_0.mesh" to ArrayList<FloatArray>() }      // (for looking at them: tools/holes/look.py)
        val list = listOf("boats/police/launch_0.mesh" to true, "boats/police/launch_1.mesh" to true) + File(assets, "dealer/boats").listFiles()!!.filter { it.name.endsWith(".mesh") && !it.name.contains("_glass") }.sortedBy { it.name }.take(12).map { "dealer/boats/${it.name}" to false } + listOf("dealer/outboard.mesh" to false)
        for ((f, mine) in list) { val d = Decal.lean(mesh(f)); var lo = 9f; var hi = -9f; var wide = 0f; var i = 0; while (i < d.size) { lo = min(lo, d[i]); hi = max(hi, d[i]); wide = max(wide, abs(d[i + 1])); i += 6 }
            for (n in 0 until (if (mine) 60 else 25)) { shots++; val an = r.nextFloat() * 6.283f; val far = 12f + 60f * r.nextFloat(); val o = floatArrayOf((lo + hi) / 2 + cos(an) * far, sin(an) * far, 1.2f + 0.8f * r.nextFloat())
                var aim = if (mine) floatArrayOf(-2.6f + 5.2f * r.nextFloat(), (r.nextFloat() - 0.5f) * 2f, 0.4f + 1.5f * r.nextFloat()) else floatArrayOf(lo + (hi - lo) * r.nextFloat(), (r.nextFloat() - 0.5f) * wide, 0.6f * r.nextFloat()); val v = FloatArray(3)
                fun cast(): FloatArray? { for (k in 0..2) v[k] = aim[k] - o[k]; val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); for (k in 0..2) v[k] /= l; return RayMesh.hit(d, id, o, v, l + 9f, 6) }
                val t0 = System.nanoTime(); var h = cast(); if (h == null && mine) { retried++; aim = floatArrayOf(aim[0] * 0.8f, 0f, 0.45f); h = cast() }; if (h == null) { if (mine) error("$f: a round meant for the launch met nothing"); continue }
                val p = FloatArray(3) { o[it] + v[it] * h[0] }; val nn = floatArrayOf(h[1], h[2], h[3]); val a = FloatArray(3); val long = Decal.along(nn, v, a); val t = Decal.on(d, p, nn, a, 0.06f, long, 6); slow = max(slow, System.nanoTime() - t0); if (t == null) { empty++; continue }; into++; most = max(most, t.size / Decal.OUT / 3)
                if (f == dump?.first) dump!!.second.add(floatArrayOf(long, v[0], v[1], v[2]) + p + nn + a + t)
                require(t.all { it.isFinite() }) { "$f: a hole that isn't a number" }
                var q = 0; while (q < t.size) { require(abs(t[q + 3]) < 1.001f && abs(t[q + 4]) < 1.001f) { "outside its square" }; if (r.nextInt(6) == 0) worst = max(worst, off(d, 6, t[q], t[q + 1], t[q + 2])); q += Decal.OUT } } }
        dump?.let { q -> File(System.getenv("HOLES")).writeText(q.second.joinToString("\n") { l -> l.joinToString(" ") }) }
        require(worst < 0.0015f) { "a hole stands ${worst * 1000} mm off the surface" }; require(empty <= shots / 50) { "$empty of $shots left no mark" }; "$into holes of $shots rounds, at most ${"%.2f".format(worst * 1000)} mm from the surface, $most triangles at most, $retried aimed again, ${slow / 1000000} ms the slowest" }
    check("bullet holes: on an edge the mark ends with the surface, round a bend it follows it") {
        // half a plate: the mark is only on the half that is there
        fun v(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z, 0f, 0f, 1f)
        val plate = v(0f, -1f, 0f) + v(1f, -1f, 0f) + v(1f, 1f, 0f) + v(0f, -1f, 0f) + v(1f, 1f, 0f) + v(0f, 1f, 0f)
        val t = Decal.on(plate, floatArrayOf(0.01f, 0f, 0f), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), 0.05f, 1f, 6)!!; var lo = 9f; var hi = -9f; var i = 0; while (i < t.size) { lo = min(lo, t[i]); hi = max(hi, t[i]); i += Decal.OUT }; require(lo > -1e-4f && hi < 0.0601f && hi > 0.0599f) { "$lo $hi" }
        require(Decal.on(plate, floatArrayOf(-0.2f, 0f, 0f), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), 0.05f, 1f, 6) == null) { "a mark where nothing is" }; "yes" }
}
private fun near(p: FloatArray, a: FloatArray, b: FloatArray, c: FloatArray): Float {
    fun s(u: FloatArray, w: FloatArray) = FloatArray(3) { u[it] - w[it] }
    fun dot(u: FloatArray, w: FloatArray) = u[0] * w[0] + u[1] * w[1] + u[2] * w[2]
    val ab = s(b, a); val ac = s(c, a); val ap = s(p, a); val d1 = dot(ab, ap); val d2 = dot(ac, ap)
    fun far(q: FloatArray) = s(p, q).let { sqrt(dot(it, it)) }
    if (d1 <= 0 && d2 <= 0) return far(a); val bp = s(p, b); val d3 = dot(ab, bp); val d4 = dot(ac, bp); if (d3 >= 0 && d4 <= d3) return far(b); val vc = d1 * d4 - d3 * d2; if (vc <= 0 && d1 >= 0 && d3 <= 0) { val k = d1 / (d1 - d3); return far(FloatArray(3) { a[it] + ab[it] * k }) }
    val cp = s(p, c); val d5 = dot(ab, cp); val d6 = dot(ac, cp); if (d6 >= 0 && d5 <= d6) return far(c); val vb = d5 * d2 - d1 * d6; if (vb <= 0 && d2 >= 0 && d6 <= 0) { val k = d2 / (d2 - d6); return far(FloatArray(3) { a[it] + ac[it] * k }) }
    val va = d3 * d6 - d5 * d4; if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) { val k = (d4 - d3) / ((d4 - d3) + (d5 - d6)); return far(FloatArray(3) { b[it] + (c[it] - b[it]) * k }) }
    val m = 1f / (va + vb + vc); return far(FloatArray(3) { a[it] + ab[it] * vb * m + ac[it] * vc * m })
}
