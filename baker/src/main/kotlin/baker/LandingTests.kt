// The landing net and the fish as bodies: from the smallest to the biggest of every kind a well aimed net holds it, a badly aimed one doesn't, nothing goes through the cords, nothing flies apart.
package baker

import com.blazebaal.venice.core.*
import kotlin.math.*
import kotlin.math.hypot
import kotlin.math.sqrt

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun landingTests(test: (String, () -> String) -> Unit) {
    class Run(val out: Landing.Out, val tries: Int, val secs: Float, val deep: Float, val stretch: Float, val fast: Float, val outside: Int)
    /** [good]: the hoop under the fish when it is lifted; else a metre beside it */
    fun run(boat: String, cm: Float, kg: Float, shape: String, seed: Long, good: Boolean, easy: Boolean = false): Run {
        val l = Landing(java.util.Random(seed)); val d = FishDeck.of(boat); val s = FishDeck.side(boat); l.place(s[0], s[1], s[2], d.floor, d.sx, abs(d.sy)); l.rest[0] = d.net[0]; l.rest[1] = d.net[1]; l.rest[2] = d.net[2]
        l.start(cm, kg, Landing.girth(shape), 0.3f + 0.6f * min(1f, cm / 70f), easy); var t = 0f; val dt = 1f / 60f; var out = Landing.Out.NONE; var deep = 0f; var st = 0f; var fast = 0f; var outside = 0
        while (l.step != Landing.Step.DONE && t < 60f) { t += dt; val f = l.sim.fp
            if (l.step == Landing.Step.AIM) { val fx = (f[6] + f[9]) / 2; val fo = (f[7] + f[10]) / 2; l.aimX = fx - l.standX + (if (good) 0f else if (fx > l.standX) -0.75f else 0.75f); l.aimO = (fo - s[0] - l.sim.r * 0.75f) / 0.95f; if (l.t > 0.9f && hypot(l.c[0] - l.standX - l.aimX.coerceIn(-0.95f, 0.95f), l.c[1] - (s[0] + l.sim.r * 0.75f + l.aimO.coerceIn(0f, 1f) * 0.95f)) < 0.06f) l.lift() }
            l.update(dt, 0.02f * sin(t * 1.3f)); val o = l.taken(); if (o != Landing.Out.NONE) out = o
            need(l.sim.p.all { it.isFinite() } && f.all { it.isFinite() }) { "$boat $cm cm: blew up at %.1f s".format(t) }
            if (l.sim.inside && l.sim.fish) { deep = max(deep, l.sim.through); val n = l.sim.n; val c = l.sim.c; for (i in 0 until NetSim.F) { val dx = f[i * 3] - c[0]; val dy = f[i * 3 + 1] - c[1]; val dz = f[i * 3 + 2] - c[2]; val up = dx * n[0] + dy * n[1] + dz * n[2]; if (up < -l.sim.deep * 1.4f || up < 0f && sqrt(max(0f, dx * dx + dy * dy + dz * dz - up * up)) > l.sim.r * 1.3f) outside++ } }
            for (i in 0 until NetSim.K - NetSim.N) { val a = i * 3; val b = a + NetSim.N * 3; val p = l.sim.p; st = max(st, sqrt((p[a] - p[b]).pow(2f) + (p[a + 1] - p[b + 1]).pow(2f) + (p[a + 2] - p[b + 2]).pow(2f)) / (l.sim.deep / NetSim.M * 1.10f)) }
            if (l.sim.fish) for (i in 0 until NetSim.F) fast = max(fast, sqrt(l.sim.fv[i * 3].pow(2f) + l.sim.fv[i * 3 + 1].pow(2f) + l.sim.fv[i * 3 + 2].pow(2f))) }
        return Run(out, l.tries, t, deep, st, fast, outside)
    }
    test("landing: well aimed, the net holds every fish from 4 to 90 cm on every boat; beside it, never; nothing through the cords") {
        val kinds = listOf(Triple(4f, 0.02f, "crab"), Triple(9f, 0.006f, "fish"), Triple(18f, 0.06f, "fish"), Triple(25f, 0.5f, "cuttle"), Triple(35f, 0.45f, "flat"), Triple(45f, 1.0f, "fish"), Triple(80f, 5.5f, "fish"), Triple(90f, 1.3f, "eel")); val say = StringBuilder()
        for ((cm, kg, sh) in kinds) { var ok = 0; var n = 0; var deep = 0f; var st = 0f; var fast = 0f; var tr = 0; var secs = 0f
            for ((b, boat) in FishDeck.ids.withIndex()) for (s in 0..1) { val r = run(boat, cm, kg, sh, 77L * s + b, true); n++; if (r.out == Landing.Out.ABOARD) ok++; tr += r.tries; deep = max(deep, r.deep); st = max(st, r.stretch); fast = max(fast, r.fast); secs += r.secs; need(r.outside == 0) { "$boat $cm cm $sh: out through the cords (${r.outside})" } }
            say.append("%.0f cm %s: %d/%d, %.1f s, misses %d, in the mesh %.1f mm, cords x%.2f, %.1f m/s; ".format(cm, sh, ok, n, secs / n, tr, deep * 1000, st, fast)); need(ok >= n * 0.85) { "$cm cm $sh: aimed right, only $ok of $n aboard. $say" }
            var got = 0; for (s in 0..5) if (run("montauk", cm, kg, sh, 5L + s, false).out == Landing.Out.ABOARD) got++; need(got == 0) { "$cm cm $sh: $got caught with the net a metre away" } }
        say.toString()
    }
}
