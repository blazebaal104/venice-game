// The boats of tools/boats, looked over at every build: triangles, holes and faces turned the wrong way, the shade baked in, the layout line of
// every model with all it needs, everybody's place on a cushion or on a floor inside the hull, all the parts the catalogue names.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*
import kotlin.math.hypot

/** boats of the jobs, not made by tools/boats: their places are checked by the jobs' own tests */ private val OLD = setOf("taxi", "idroambulanza", "mototopo", "trasporti")
fun boatTests(assets: File, test: (String, () -> String) -> Unit) {
    fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }
    val parts = File(assets, "boats/parts"); fun mesh(n: String) = File(parts, "$n.mesh").takeIf { it.isFile }?.inputStream()?.use { FleetBake.readMesh(it) }
    val cat = BoatCatalog(File(assets, "boats/catalog.txt").readLines())
    val lay = File(assets, "boats/layout.txt").readLines().filter { it.isNotBlank() && it[0] != '#' }.associate { l -> val w = l.split(" "); w[0] to w.drop(1).filter { "=" in it }.map { it.split("=") }.groupBy({ it[0] }, { it[1].split(",") }) }
    test("boats: far rows: every boat of a stretch of quay once, where it lies, in its own colours; fewer calls to the GPU") {
        val map = MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16)); val world = WorldMap(map); val placed = ArrayList<Pair<Long, List<FloatArray>>>()
        for (k in map.tileKeys()) { val l = try { world.tile(k % map.tilesX, k / map.tilesX)?.let { Moorings.place(it, cat) } } catch (e: Exception) { null }; if (!l.isNullOrEmpty()) placed.add(k.toLong() to l) }
        val all = placed.flatMap { it.second }; need(all.size > 500) { "only ${all.size} boats tied up " }; val rows = placed.flatMap { (k, l) -> FarRow.of(k, l, cat.variants) }
        val own = rows.flatMap { it.boats }; need(own.size == java.util.Collections.newSetFromMap(java.util.IdentityHashMap<FloatArray, Boolean>()).also { it.addAll(own) }.size) { "a boat in two rows" }
        val far = HashMap<String, FloatArray?>(); val part = { n: String -> far.getOrPut(n) { mesh(n) } }; val big = rows.maxByOrNull { it.boats.size }!!; val d = big.mesh(cat.variants, part); var tri = 0
        need(big.boats.all { b -> val m = cat.variants[b[3].toInt()].model; tri += (part("hull_${m}_far") ?: part("hull_${m}_lod"))!!.size / 36; (0 until d.size / 12).any { hypot(d[it * 12] + big.x - b[0], d[it * 12 + 1] + big.y - b[1]) < 3f } }) { "a boat is missing from its row" }
        need(d.all { it.isFinite() } && tri * 36 <= d.size) { "the row's mesh" }
        // from the busiest places: how many calls it takes with the rows and without
        val say = StringBuilder(); val busy = rows.sortedByDescending { it.boats.size }.take(200).map { q -> val b = all.count { hypot(it[0] - q.x, it[1] - q.y) < 230f }; val on = rows.filter { val w = hypot(it.x - q.x, it.y - q.y) - it.r; w in 82f..230f }; Triple(b, b - on.sumOf { r -> r.boats.count { hypot(it[0] - q.x, it[1] - q.y) < 230f } } + on.size, q) }.sortedByDescending { it.first }
        for (t in listOf(busy.first(), busy[busy.size / 2], busy.last())) say.append(" ${t.first} -> ${t.second}"); need(busy.first().second < busy.first().first * 0.75f) { "the rows save nothing:$say" }
        "${all.size} boats, ${rows.size} rows, the longest ${big.boats.size} boats and ${d.size / 36} triangles; calls within 230 m:$say"
    }
    test("boats: the new ones: triangles near and far, no holes, no face turned round, their shade, the parts they name") {
        var n = 0; var most = 0; var low = 0; var sum = 0L; val bad = ArrayList<String>()
        for (m in lay.keys) { if (!File(parts, "glass_$m.mesh").isFile && (mesh("hull_$m") ?: continue).let { v -> (0 until v.size / 12).count { v[it * 12 + 6] < -6.5f } } < 300) continue      // (the older ones, not of tools/boats)
            val h = mesh("hull_$m") ; if (h == null) { bad.add("$m: no hull"); continue }; val l = mesh("hull_${m}_lod") ; if (l == null) { bad.add("$m: no light hull"); continue }; val a = h.size / 36; val b = l.size / 36; n++; most = max(most, a); low = max(low, b); sum += b
            if (a > 14000) bad.add("$m: $a triangles"); if (b > 2100) bad.add("$m: $b triangles far away"); if (b * 3 > a) bad.add("$m: the light one isn't lighter ($b of $a)")
            // the same boat from far: as long, as wide, as high (thin masts and aerials apart)
            fun box(v: FloatArray): FloatArray { val o = floatArrayOf(9f, -9f, 9f, -9f); for (i in 0 until v.size / 12) { val z = v[i * 12 + 2]; if (z < 0f || z > 1.2f) continue; o[0] = min(o[0], v[i * 12]); o[1] = max(o[1], v[i * 12]); o[2] = min(o[2], v[i * 12 + 1]); o[3] = max(o[3], v[i * 12 + 1]) }; return o }
            val p = box(h); for (o in listOf("rudder", "tiller")) mesh("${o}_$m")?.let { e -> val c = box(e); for (i in 0..3) if (c[i] < 8.9f && c[i] > -8.9f) p[i] = if (i % 2 == 0) min(p[i], c[i]) else max(p[i], c[i]) }
            val q = box(l); for (i in 0..3) if (abs(p[i] - q[i]) > 0.28f) bad.add("$m: near and far differ by ${"%.2f".format(abs(p[i] - q[i]))} m (side $i)")
            val r = Rays(h); val g = java.util.Random(7L); var hit = 0; var back = 0; val s = FloatArray(3); val d = FloatArray(3)
            for (look in 0 until 900) { for (k in 0..2) { s[k] = r.lo[k] + (r.hi[k] - r.lo[k]) * g.nextFloat(); d[k] = g.nextGaussian().toFloat() }; d[2] = -abs(d[2]); val w = 1f / sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]); for (k in 0..2) { d[k] *= w; s[k] -= d[k] * 30f }; val f = r.first(s, d); if (f != 0) hit++; if (f < 0) back++ }
            if (back > hit * 0.012f) bad.add("$m: $back of $hit looks meet the back of a face")
            if ((0 until h.size / 12).count { h[it * 12 + 6] < -6.5f } < h.size / 12 * 0.9f) bad.add("$m: no shade baked in") }
        for (v in cat.variants) for (p in v.parts) if (!File(parts, p.name + ".mesh").isFile) bad.add("boat ${v.id} (${v.model}): no ${p.name}")
        need(n >= 70) { "only $n new models" }; need(bad.isEmpty()) { "${bad.size}: ${bad.distinct().take(20)}" }
        "$n models, at most $most triangles near and $low far (${sum / max(1, n)} on average), ${cat.variants.size} boats in the catalogue" }
    test("boats: every model's layout: a helm, how it is steered, where one boards, everybody on something, nobody through a roof or outside") {
        val bad = ArrayList<String>(); var people = 0
        for (v in cat.variants.distinctBy { it.model }) { val l = lay[v.model] ?: continue; if (PoliceFleet.isPolice(v.model) || v.model in OLD) continue; val h = mesh("hull_${v.model}") ?: continue; val r = Rays(h); fun f(a: List<String>, i: Int): Float { return a[i].toFloat() }; val m = v.model
            for (k in listOf("max", "helm", "board")) if (k !in l) bad.add("$m: no $k"); if (listOf("oar", "tiller", "wheel", "motor").none { it in l }) bad.add("$m: nothing to steer with"); if ("oar" !in l && "tiller" !in l && "prop" !in l && "motor" !in l) bad.add("$m: no propeller")
            val who = ArrayList<FloatArray>(); for (a in l["helm"].orEmpty()) who.add(floatArrayOf(if (a[0] == "stand") 1f else 0f, f(a, 1), f(a, 2), f(a, 3))); for (a in l["seat"].orEmpty()) who.add(floatArrayOf(0f, f(a, 0), f(a, 1), f(a, 2))); for (a in l["stand"].orEmpty()) who.add(floatArrayOf(1f, f(a, 0), f(a, 1), f(a, 2)))
            if (who.size > l.getValue("max")[0][0].toInt()) bad.add("$m: ${who.size} places for ${l["max"]}"); people += who.size
            for ((i, w) in who.withIndex()) { val st = w[0] > 0.5f; val on = listOf(0f to 0f, 0f to 0.06f, 0f to -0.06f, 0.05f to 0f).minOf { (a, b) -> r.far(floatArrayOf(w[1] + a, w[2] + b, w[3] + 0.35f), floatArrayOf(0f, 0f, -1f)) } - 0.35f; if (abs(on) > 0.08f) bad.add("$m #$i: what carries them is ${"%.2f".format(on)} m lower"); val top = r.far(floatArrayOf(w[1], w[2], w[3] + 0.2f), floatArrayOf(0f, 0f, 1f)) + 0.2f; if (top < (if (st) 1.70f else 0.90f)) bad.add("$m #$i: head room ${"%.2f".format(top)}")
                if (abs(w[1]) > v.len / 2f || abs(w[2]) > v.beam / 2f) bad.add("$m #$i: outside the boat") } }
        need(bad.isEmpty()) { "${bad.size}: ${bad.take(20)}" }
        "$people places in ${lay.size} models" }
}
/** first hits of a ray on a mesh: a grid of the triangles seen from above is all it needs */
private class Rays(private val v: FloatArray) {
    val lo = FloatArray(3) { 9e9f }; val hi = FloatArray(3) { -9e9f }; private val n = v.size / 36; private val C = 0.35f; private val nx: Int; private val ny: Int; private val cell: Array<IntArray>
    init { for (i in 0 until n * 3) for (k in 0..2) { lo[k] = min(lo[k], v[i * 12 + k]); hi[k] = max(hi[k], v[i * 12 + k]) }; nx = ((hi[0] - lo[0]) / C).toInt() + 1; ny = ((hi[1] - lo[1]) / C).toInt() + 1; val l = Array(nx * ny) { ArrayList<Int>() }
        for (t in 0 until n) { var a = 9e9f; var b = -9e9f; var c = 9e9f; var d = -9e9f; for (j in 0..2) { val x = v[t * 36 + j * 12]; val y = v[t * 36 + j * 12 + 1]; a = min(a, x); b = max(b, x); c = min(c, y); d = max(d, y) }; for (i in ix(a)..ix(b)) for (j in iy(c)..iy(d)) l[j * nx + i].add(t) }; cell = Array(nx * ny) { l[it].toIntArray() } }
    private fun ix(x: Float) = ((x - lo[0]) / C).toInt().coerceIn(0, nx - 1); private fun iy(y: Float) = ((y - lo[1]) / C).toInt().coerceIn(0, ny - 1)
    private var dist = 0f
    fun far(s: FloatArray, d: FloatArray): Float { dist = 60f; first(s, d); return dist }
    /** the first triangle met + 1, below 0 from behind, 0 none */
    fun first(s: FloatArray, d: FloatArray): Int { dist = 60f; var o = 0; val a0 = if (abs(d[0]) < 1e-6f && abs(d[1]) < 1e-6f) 0f else 0f; val steps = 400; var last = -1
        // the part of the ray over the boat, a cell at a time
        var t0 = a0; var t1 = 60f; for (k in 0..1) { if (abs(d[k]) < 1e-7f) { if (s[k] < lo[k] || s[k] > hi[k]) return 0 } else { val a = (lo[k] - s[k]) / d[k]; val b = (hi[k] - s[k]) / d[k]; t0 = max(t0, min(a, b)); t1 = min(t1, max(a, b)) } }; if (t0 > t1) return 0
        val h = hypot(d[0], d[1]); val m = min(steps, (h * (t1 - t0) / (C * 0.25f)).toInt() + 1)
        for (i in 0..m) { val t = t0 + (t1 - t0) * i / m; val c = iy(s[1] + d[1] * t) * nx + ix(s[0] + d[0] * t); if (c == last) continue; last = c; for (q in cell[c]) { val r = hit(q, s, d); if (r != 0) o = r } }
        return o }
    private fun hit(t: Int, s: FloatArray, d: FloatArray): Int { val o = t * 36; val ex = v[o + 12] - v[o]; val ey = v[o + 13] - v[o + 1]; val ez = v[o + 14] - v[o + 2]; val fx = v[o + 24] - v[o]; val fy = v[o + 25] - v[o + 1]; val fz = v[o + 26] - v[o + 2]; val px = d[1] * fz - d[2] * fy; val py = d[2] * fx - d[0] * fz; val pz = d[0] * fy - d[1] * fx; val e = ex * px + ey * py + ez * pz; if (abs(e) < 1e-10f) return 0
        val k = 1f / e; val sx = s[0] - v[o]; val sy = s[1] - v[o + 1]; val sz = s[2] - v[o + 2]; val u = (sx * px + sy * py + sz * pz) * k; if (u < 0f || u > 1f) return 0; val qx = sy * ez - sz * ey; val qy = sz * ex - sx * ez; val qz = sx * ey - sy * ex; val w = (d[0] * qx + d[1] * qy + d[2] * qz) * k; if (w < 0f || u + w > 1f) return 0; val r = (fx * qx + fy * qy + fz * qz) * k; if (r < 1e-4f || r >= dist) return 0; dist = r; return if (e > 0f) t + 1 else -(t + 1) }
}
