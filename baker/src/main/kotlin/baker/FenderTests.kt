package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*

/** what hangs on a boat hangs on the boat: hulls get remodelled, and the taxi's fenders once stayed where the old one's sides were */
fun fenderTests(assets: File, test: (String, () -> String) -> Unit) {
    val hulls = HashMap<String, FloatArray>(); val S = 12
    fun mesh(n: String) = File(assets, "boats/parts/$n.mesh").inputStream().use { FleetBake.readMesh(it) }
    /** the nearest the hull's skin comes to a point (triangles near it only) */
    fun near(d: FloatArray, x: Float, y: Float, z: Float): Float {
        var best = 9f; var t = 0
        while (t + 3 * S <= d.size) {
            var lo = 9e9f; var hi = -9e9f; for (k in 0..2) { lo = min(lo, d[t + k * S]); hi = max(hi, d[t + k * S]) }
            if (lo - 0.15f < x && x < hi + 0.15f) best = min(best, tri(d, t, S, x, y, z)); t += 3 * S
        }
        return best
    }
    test("fenders: every one hangs from its boat's rail, and every line starts on the boat") {
        val cat = BoatCatalog(File(assets, "boats/catalog.txt").readLines()); val seen = HashSet<String>(); val bad = ArrayList<String>(); var n = 0
        for (v in cat.variants) for (p in v.parts) {
            val f = p.name.startsWith("fender_"); if (!f && !p.name.startsWith("line_")) continue
            if (!seen.add("${v.model} $f ${p.x} ${p.y} ${p.z}")) continue
            val h = hulls.getOrPut(v.model) { mesh("hull_${v.model}") }; n++
            // the end of a fender's rope, 18 cm inboard of it (tools/boats/fenders.py); a line's own beginning
            val c = cos(p.yaw); val s = sin(p.yaw); val r = if (!f) near(h, p.x, p.y, p.z) else (2..6).minOf { i -> val q = -0.03f * i; near(h, p.x - q * s, p.y + q * c, p.z + 0.02f) }
            if (r > (if (f) 0.05f else 0.12f)) bad += "%s %s at %.2f %.2f %.2f: %.2f m off".format(v.model, p.name, p.x, p.y, p.z, r)
        }
        check(bad.isEmpty()) { "${bad.size} in the air: ${bad.take(6)}" }; check(n > 200) { "only $n" }
        for (c in listOf("w", "b")) { val d = mesh("fender_$c"); var top = -9f; for (i in d.indices step S) top = max(top, d[i + 2]); check(top < 0.06f) { "the rope stands $top m up" } }
        "$n places"
    }
}
private fun tri(d: FloatArray, t: Int, S: Int, x: Float, y: Float, z: Float): Float {
    // the closest point of a triangle, by sampling its plane's projection and its three edges
    fun p(k: Int, i: Int) = d[t + k * S + i]
    val q = floatArrayOf(x, y, z); var best = 9f
    for (k in 0..2) { val j = (k + 1) % 3; var dd = 0f; var l = 0f; for (i in 0..2) { val e = p(j, i) - p(k, i); dd += (q[i] - p(k, i)) * e; l += e * e }; val u = if (l < 1e-12f) 0f else (dd / l).coerceIn(0f, 1f); var s = 0f; for (i in 0..2) { val e = p(k, i) + (p(j, i) - p(k, i)) * u - q[i]; s += e * e }; best = min(best, sqrt(s)) }
    val a = FloatArray(3) { p(1, it) - p(0, it) }; val b = FloatArray(3) { p(2, it) - p(0, it) }; val w = FloatArray(3) { q[it] - p(0, it) }
    val aa = a[0] * a[0] + a[1] * a[1] + a[2] * a[2]; val bb = b[0] * b[0] + b[1] * b[1] + b[2] * b[2]; val ab = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    val wa = w[0] * a[0] + w[1] * a[1] + w[2] * a[2]; val wb = w[0] * b[0] + w[1] * b[1] + w[2] * b[2]; val den = aa * bb - ab * ab
    if (den > 1e-12f) { val u = (bb * wa - ab * wb) / den; val v = (aa * wb - ab * wa) / den; if (u >= 0f && v >= 0f && u + v <= 1f) { var s = 0f; for (i in 0..2) { val e = w[i] - a[i] * u - b[i] * v; s += e * e }; best = min(best, sqrt(s)) } }
    return best
}
