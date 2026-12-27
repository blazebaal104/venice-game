// The performance test's rails and sums, and the dynamic resolution's decisions, against made-up phones.
package baker

import com.blazebaal.venice.core.*
import kotlin.math.*

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun perfTests(world: WorldMap, test: (String, () -> String) -> Unit) {
    test("performance test: every track stays on the water for as long as it is measured, without a jerk") {
        val o = FloatArray(3); val out = StringBuilder()
        for (s in BenchPlan.SCENES) {
            val run = s.kmh / 3.6f * (s.seconds + 4f); need(run < s.rail.length) { "${s.id}: the track is ${s.rail.length} m, the run $run m" }
            var d = 0f; var ph = Float.NaN; var turn = 0f
            while (d < run) { s.rail.pose(d, o); need(world.solid(o[0], o[1]) < 0.4f) { "${s.id}: on land at $d m (${o[0]}, ${o[1]})" }
                if (!ph.isNaN()) { var t = abs(o[2] - ph); if (t > PI) t = (2 * PI).toFloat() - t; turn = max(turn, t) }; ph = o[2]; d += 1f }
            need(turn < 0.2f) { "${s.id}: turns by $turn rad in a metre" }; out.append("${s.id} ${run.roundToInt()} m, ")
        }
        out.toString()
    }
    test("performance test: a part's cost comes out right on a phone that heats up and stutters") {
        val parts = listOf("facade", "water", "sky", "nothing"); val real = mapOf("facade" to 9.0, "water" to 4.0, "sky" to 2.0, "nothing" to 0.0); val r = java.util.Random(5)
        val st = BenchPlan.ablation(parts, 3); need(st.size == 24 && st.count { it == "none" } == 12) { "steps $st" }
        val ms = st.mapIndexed { i, p -> 34.0 + i * 0.35 - (real[p] ?: 0.0) + r.nextGaussian() * 0.4 + (if (i == 7) 14.0 else 0.0) }
        val c = BenchPlan.costs(st, ms); for ((p, v) in real) need(abs(c[p]!!.ms - v) < 1.0) { "$p costs $v, measured ${c[p]!!.ms}" }
        need(c["facade"]!!.sure && !c["nothing"]!!.sure) { "sure: ${c.mapValues { it.value.sure }}" }
        val f = BenchPlan.fill(listOf(0.7, 0.4, 0.31, 0.18), listOf(0.7, 0.4, 0.31, 0.18).map { 11 + 20 * it })!!; need(abs(f[0] - 11) < 0.01 && abs(f[1] - 20) < 0.01) { "fit ${f[0]} ${f[1]}" }
        "facade ${"%.1f".format(c["facade"]!!.ms)} of 9.0 ms, with a 14 ms stutter in one step"
    }
    test("performance test: a late frame is put down to what caused it") {
        val n = arrayOf("sim", "city", "streaming"); val u = doubleArrayOf(2.0, 1.0, 0.2)
        fun c(gc: Boolean, rt: Boolean, up: Int, vararg s: Double) = BenchPlan.cause(60.0, gc, rt, up, s, u, n)
        need(c(false, true, 3, 2.0, 1.0, 0.2) == "retarget") { "retarget" }; need(c(false, false, 2, 2.0, 1.0, 30.0) == "cpu:streaming+upload") { "streaming" }
        need(c(true, false, 0, 40.0, 1.0, 0.2) == "cpu:sim+gc") { "gc in the simulation" }; need(c(true, false, 0, 2.0, 1.0, 0.2) == "gc") { "gc" }; need(c(false, false, 0, 2.1, 1.0, 0.2) == "gpu/system") { "gpu" }; "5 causes"
    }
    test("dynamic resolution: finds what the phone can hold and stays there; a fast phone keeps every pixel") {
        class Run(val end: Float, val share: Float, val changes: Int, val late: Float)
        /** a phone whose frame takes [fixed] ms and [pix] ms at full size, on a 60 Hz screen that shows a frame every so many whole refreshes when [vs] */
        fun phone(fixed: Double, pix: Double, vs: Boolean, lo: Float, sec: Float = 240f): Run {
            val q = ResScaler(); var s = 1f; var t = 0f; var ch = 0; var late = 0f; var sum = 0f
            while (t < sec) { var ms = max(16.67, fixed + pix * s * s); if (vs) ms = ceil(ms / 16.67 - 0.02) * 16.67; val dt = (ms / 1000).toFloat(); val n = q.step(dt, 1f / 60, s, lo, 1f); if (abs(n - s) > 1e-4f) ch++; s = n; t += dt; sum += s * dt; if (dt > 0.0185f && t > 20f) late += dt }
            return Run(s, sum / t, ch, late / (sec - 20f)) }
        val fast = phone(6.0, 6.0, true, 0.45f); need(fast.share > 0.999f && fast.changes == 0) { "a fast phone went down to ${fast.share}" }
        val a16 = phone(7.0, 30.0, false, 0.45f); need(a16.end in 0.45f..0.62f && a16.late < 0.12f) { "ends at ${a16.end}, late ${a16.late}" }
        val vs = phone(7.0, 30.0, true, 0.45f); need(vs.late < 0.10f && vs.changes < 26) { "vsync: late ${vs.late}, ${vs.changes} changes" }
        val slow = phone(20.0, 10.0, false, 0.45f); need(slow.end < 0.46f) { "a slow one stops at the floor: ${slow.end}" }
        "60 fps held at ${(vs.share * 100).roundToInt()} %, late ${(vs.late * 100).roundToInt()} % of the time, ${vs.changes} changes in 4 minutes"
    }
    test("city walls: every triangle faces the way its light says it does") {
        // the renderer leaves out what faces away (GL_CULL_FACE): one triangle wound the wrong way would be a hole
        val out = StringBuilder(); val m = CityMesher(); val bad = HashMap<String, Int>(); var all = 0; var wrong = 0; var area = 0.0; var wrongA = 0.0
        for ((px, py) in listOf(-312f to 372f, -892f to 95f, 100f to 50f, 700f to -130f, -2400f to 300f, 52f to 1050f, -851f to 456f, 1500f to 300f, 2226f to -1940f)) { val (tx, ty) = world.tileCoords(px, py); val t = world.tile(tx, ty) ?: continue
            for ((what, a) in listOf("near" to m.build(t).facade, "far" to CityLod.build(t))) { val s = FSTRIDE; for (i in 0 until a.size / (3 * s)) { val b = i * 3 * s
                val ux = a[b + s] - a[b]; val uy = a[b + s + 1] - a[b + 1]; val uz = a[b + s + 2] - a[b + 2]; val vx = a[b + 2 * s] - a[b]; val vy = a[b + 2 * s + 1] - a[b + 1]; val vz = a[b + 2 * s + 2] - a[b + 2]
                val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx; val ar = sqrt(nx * nx + ny * ny + nz * nz); if (ar < 1e-5f) continue
                all++; area += ar; if ((nx * a[b + 3] + ny * a[b + 4] + nz * a[b + 5]) / ar < -0.02f) { wrong++; wrongA += ar; val k = "$what kind ${a[b + 10]}"; bad[k] = (bad[k] ?: 0) + 1 } } } }
        need(wrong == 0) { "$wrong of $all wound backwards (${"%.2f".format(100 * wrongA / area)} % of the area): $bad" }
        need(all > 20000) { "only $all triangles looked at" }; "$all triangles"
    }
    test("city walls: what the fast wall shader takes for constant over a triangle is") {
        val m = CityMesher(); val n = HashMap<String, Int>(); fun c(k: String) { n[k] = (n[k] ?: 0) + 1 }; var maxQ = 0f; var tiles = 0
        val rnd = java.util.Random(3); val all = (0..260).mapNotNull { val (qx, qy) = world.tileCoords(-3600f + rnd.nextFloat() * 6400f, -2300f + rnd.nextFloat() * 4300f); world.tile(qx, qy) }.distinctBy { it.tx to it.ty }.filter { it.buildings.isNotEmpty() }.take(120)
        for (t in all) { tiles++; for ((what, a) in listOf("near" to m.build(t).facade, "far" to CityLod.build(t))) { val s = FSTRIDE; val west = t.ox < -1400f
            for (i in 0 until a.size / (3 * s)) { val b = i * 3 * s; c("$what triangles")
                for (k in 3..5) if (abs(a[b + k] - a[b + s + k]) > 0.02f || abs(a[b + k] - a[b + 2 * s + k]) > 0.02f) { c("$what normal differs"); break }
                for (k in 8..15) if (a[b + k] != a[b + s + k] || a[b + k] != a[b + 2 * s + k]) c("$what attribute ${k - 8} differs, kind ${a[b + 10]}")
                val kind = a[b + 10]; val wall = kind <= 0.5f; if (wall && (a[b + 9] < 0f || a[b + 9] >= 1f)) c("$what house number out of 0..1")
                 val lod = a[b + 14] < -0.5f
                if (wall && (what == "far") != lod) c("$what wall with lod $lod")
                if (!west) { if (wall) { val ind = if (lod && a[b + 12] < -0.5f) 1 else if (!lod) ((a[b + 14] + 0.5f).toInt() shr 18) and 7 else 0; if (ind > 0) c("$what industrial wall in the east") } else if (kind < 1.5f && a[b + 12] < -0.5f) c("$what industrial roof in the east") }
                for (k in 0..2) { val p = b + k * s; val q = b + (k + 1) % 3 * s; maxQ = max(maxQ, sqrt((a[p] - a[q]).pow(2) + (a[p + 1] - a[q + 1]).pow(2) + (a[p + 2] - a[q + 2]).pow(2))) } } } }
        val bad = n.filterKeys { !it.endsWith("triangles") }; need(bad.isEmpty()) { "$bad" }; need((n["near triangles"] ?: 0) > 100000) { "only $n looked at" }
        "$tiles tiles, longest edge $maxQ m: " + n.toSortedMap()
    }
}
