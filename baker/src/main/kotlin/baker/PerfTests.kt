// The performance test's rails and sums, and the dynamic resolution's decisions, against made-up phones.
package baker

import com.blazebaal.venice.core.*
import kotlin.math.*

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun perfTests(assets: java.io.File, world: WorldMap, test: (String, () -> String) -> Unit) {
    test("performance test: every track stays on the water for as long as it is measured, without a jerk") {
        val o = FloatArray(3); val out = StringBuilder()
        for (s in BenchPlan.SCENES + BenchPlan.SHORT) {
            val run = s.kmh / 3.6f * (s.seconds + 4f); need(run < s.rail.length) { "${s.id}: the track is ${s.rail.length} m, the run $run m" }
            var d = 0f; var ph = Float.NaN; var turn = 0f
            while (d < run) { s.rail.pose(d, o); need(world.solid(o[0], o[1]) < 0.4f) { "${s.id}: on land at $d m (${o[0]}, ${o[1]})" }
                if (!ph.isNaN()) { var t = abs(o[2] - ph); if (t > PI) t = (2 * PI).toFloat() - t; turn = max(turn, t) }; ph = o[2]; d += 1f }
            need(turn < 0.2f) { "${s.id}: turns by $turn rad in a metre" }; out.append("${s.id} ${run.roundToInt()} m, ")
        }
        need(BenchPlan.SHORT.sumOf { it.seconds.toDouble() + 5 } <= 120) { "the short test is not two minutes" }; need(listOf("lucia", "liberta", "market", "basin", "canal", "night").all { n -> BenchPlan.SHORT.any { it.id == n } }) { "a heavy place is missing" }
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
    test("rain: the city soaks in half a minute, dries in minutes, and dry is dry") {
        fun run(w0: Float, rain: Float, sec: Int): Float { var w = w0; for (i in 0 until sec * 30) w = Shelter.wetness(w, rain, 1f / 30f); return w }
        val up = run(0f, 1f, 30); need(up > 0.88f) { "after 30 s of downpour $up" }; val light = run(0f, 0.3f, 600); need(light in 0.7f..0.85f) { "a drizzle soaks to $light" }
        need(run(1f, 0f, 30) > 0.6f) { "dries too fast" }; need(run(1f, 0f, 300) == 0f) { "still ${run(1f, 0f, 300)} wet after five minutes: the shaders must see 0" }; need(run(0f, 0f, 10) == 0f) { "wet without rain" }
        val eased = run(1f, 0.3f, 120); need(eased in light - 0.02f..0.95f) { "a downpour that turns to drizzle: $eased" }
        "30 s: ${"%.2f".format(up)}, drizzle ${"%.2f".format(light)}"
    }
    test("rain: dry under a bridge, wet on it and beside it") {
        // an arch of 12 m, 3 m wide, 3.2 m over the water in the middle and down to the quay at its ends, turned by 40 degrees
        val lo = FloatArray(24) { val t = 2f * it / 23f - 1f; 3.2f - 2.6f * t * t }; val f = Shelter.arch(lo); need(abs(f[0] - 3.1f) < 0.15f && abs(f[1] - 2.5f) < 0.35f) { "arch ${f.toList()}" }
        val c = cos(0.7f); val s = sin(0.7f); val a = floatArrayOf(100f, 50f, c, s); val b = floatArrayOf(6f, 1.5f, f[0], f[1])
        fun at(x: Float, y: Float, z: Float) = Shelter.under(a, b, 100f + x * c - y * s, 50f + x * s + y * c, z)
        need(at(0f, 0f, 0f) && at(3f, 1f, 0f) && at(-3f, -1f, 0f)) { "rain under the arch" }; need(!at(0f, 2f, 0f) && !at(7f, 0f, 0f)) { "dry beside it" }
        for (i in -11..11) { val x = i * 0.5f; val t = x / 6f; need(!at(x, 0f, 3.2f - 2.6f * t * t + 0.45f)) { "the deck is dry at $x m" } }
        need(!Shelter.under(a, FloatArray(4), 100f, 50f, 0f)) { "no bridge, yet dry" }; "ok"
    }
    test("rain: a roof over the fish market, the dealer's hall and the workshops") {
        val out = ArrayList<String>()
        for ((n, z) in listOf("rialto_pescheria" to 7.5f, "dealer_santelena" to 7.5f, "ws_squero" to 6f, "fuel_lido" to 3.5f)) { val r = Shelter.roof(FleetBake.readMesh(java.io.FileInputStream(java.io.File(assets, "landmarks/$n.mesh"))), STRIDE) ?: throw Exception("no roof on $n")
            need(abs(r[4] - z) < 0.6f && r[2] > 8f && r[3] > 4f) { "$n: ${r.toList()}" }; out.add("$n ${r[4]} m") }
        need(Shelter.roof(FloatArray(36), STRIDE) == null) { "a roof on nothing" }; out.joinToString()
    }
    test("rain: a lamp's place read back from the light it leaves on the ground (the streaks on wet stone)") {
        val r = java.util.Random(4); var worst = 0f
        repeat(4000) { val lx = 40f + r.nextFloat(); val ly = 60f + r.nextFloat()
            fun texel(i: Int, j: Int): Float { val dx = i - 0.5f - lx; val dy = j - 0.5f - ly; val g = max(0f, 1f - (dx * dx + dy * dy) / 30f); return (255f * g * g).toInt() / 255f }      // CityMesher.pool
            fun read(x: Float, y: Float): Float { val i = floor(x.toDouble()).toInt(); val j = floor(y.toDouble()).toInt(); val u = x - i; val v = y - j; return (texel(i, j) * (1 - u) + texel(i + 1, j) * u) * (1 - v) + (texel(i, j + 1) * (1 - u) + texel(i + 1, j + 1) * u) * v }      // as the GPU filters
            val a = r.nextFloat() * 6.2832f; val d = r.nextFloat() * 3.2f; val x = lx + 0.5f + cos(a) * d; val y = ly + 0.5f + sin(a) * d
            fun r2(b: Float): Float { return 30f - 30f * sqrt(b) }; val m = r2(read(x, y)); val ex = x - 0.5f * (r2(read(x + 1f, y)) - m - 1f) - 0.5f - lx; val ey = y - 0.5f * (r2(read(x, y + 1f)) - m - 1f) - 0.5f - ly
            worst = max(worst, sqrt(ex * ex + ey * ey)) }
        need(worst < 0.6f) { "off by $worst m" }; "within ${"%.2f".format(worst)} m"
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
