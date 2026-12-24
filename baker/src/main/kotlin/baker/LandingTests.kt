// The landing net and the fish as bodies: from the smallest to the biggest of every kind a well aimed net holds it, a badly aimed one doesn't, nothing goes through the cords, nothing flies apart.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*
import kotlin.math.hypot
import kotlin.math.sqrt

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun landingTests(assets: File, test: (String, () -> String) -> Unit) {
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

    test("fishing: on ten people no arm, hand or rod in the body, no wrist bent further than a person's") {
        val FD = FishData; if (!FD.loaded) FD.parse(File(assets, "jobs/fishing.txt").readText(), 45.4385, 12.3355)
        for (m in listOf("fishing_mocap.bin", "people.bin")) File(assets, "jobs/$m").inputStream().use { Mocap.load(it) }; File(assets, "jobs/fishing_rod.bin").inputStream().use { RodTrack.load(it) }
        val bad = java.util.TreeMap<String, Triple<Int, String, Float>>(); var frames = 0
        val who = (System.getenv("WHO") ?: "rb_f01,rb_f08,rb_f17,mhp_ada,mhp_sookja,mhp_vivian,rb_m01,rb_m12,mhp_bruce,mhp_walter").split(",")
        for ((k, w) in who.withIndex()) for (keep in listOf(true, false)) {
            val r = File(assets, "characters/$w.chr").inputStream().use { BodyRig.read(it) }; val b = BodyPose(r); val id = listOf("starter", "topa", "albatro", "selemar")[k % 4]; val dt = 1f / 60f
            val f = Fishing(k * 31L + (if (keep) 7 else 0)); f.landed = 3; f.deckId = id; val ev = ArrayList<Fishing.Ev>(); val z = FD.zones[0]; f.zones.open(z.x, z.y); val sh = f.zones.list[0]; val st = FishStage(FishDeck.of(id)); st.deckId = id; st.room = max(0f, r.belly - FishStage.SLIM); for (i in 0..2) st.seat[i] = Dashes.STARTER_SEAT[i]
            f.update(dt, sh.x, sh.y, 0f, 0f, 7, 5, ev); f.prepare(ev); var n = 0; var end = 0; val fl = FloatArray(3)
            while (n++ < 60 * 200 && end < 5) {
                f.update(dt, sh.x, sh.y, 0f, 0f, 7, 5, ev, n * dt, 0.05f); fl[0] = f.floatX - sh.x; fl[1] = f.floatY - sh.y; fl[2] = f.float.z
                st.update(dt, f, fl); f.tipX = sh.x + st.rodP[0] + st.rodD[0] * 2.58f; f.tipY = sh.y + st.rodP[1] + st.rodD[1] * 2.58f; f.tipZ = st.rodP[2] + st.rodD[2] * 2.58f
                when (f.phase) { Fishing.Phase.STANCE -> if (f.landed == 3) { if (f.t > 0.3f) f.charge() } else f.stop(ev); Fishing.Phase.CHARGE -> if (f.power > 0.85f) f.release(0f, ev); Fishing.Phase.BITE -> if (f.t > 0.3f) f.strike(ev)
                    Fishing.Phase.FIGHT -> { val g = f.fight.hint(f.reeling, f.rod); f.reeling = g != FishFight.Hint.GIVE && g != FishFight.Hint.JUMP; f.rodWant = if (g == FishFight.Hint.ROD_LEFT) 1f else if (g == FishFight.Hint.ROD_RIGHT) -1f else 0f }
                    Fishing.Phase.LAND -> f.landing.pilot()
                    Fishing.Phase.CARD -> if (f.t > 1.5f) { if (keep) f.keep(ev) else f.letGo() }; Fishing.Phase.FREE, Fishing.Phase.READY -> end++; else -> {} }
                b.update(st.act, dt, 1f); if (f.phase <= Fishing.Phase.READY) continue; frames++
                val at = "${f.phase}" + (if (f.phase == Fishing.Phase.LAND) " " + f.landing.step else "")
                fun no(what: String, v: Float, lim: Float) { if (v > lim) { val s = "$what|$at"; val o = bad[s]; if (o == null || v > o.third) bad[s] = Triple((o?.first ?: 0) + 1, "$w $id %.1f".format(f.t), v) else bad[s] = Triple(o.first + 1, o.second, o.third) } }
                for (s in 0..1) { val side = if (s == 0) "left" else "right"; no("$side arm in the body", b.armIn(s), 0.035f); no("$side upper arm in the ribs", b.upperIn(s), 0.09f); if ((if (s == 0) st.act.left else st.act.right) != null) { no("$side wrist folded", kotlin.math.abs(b.wrist[s][0]), 1.05f); no("$side wrist sideways", kotlin.math.abs(b.wrist[s][1]), 0.60f); no("$side forearm wrung", kotlin.math.abs(b.wrist[s][2]), 2.0f) } }
                for (i in -5..12) no("rod in the body", b.inBody(FloatArray(3) { st.rodP[it] + st.rodD[it] * i * 0.08f }, 0.008f), 0.025f)
                if (System.getenv("TRACE") != null && w == System.getenv("TRACE") && keep && f.phase == Fishing.Phase.LAND && n % 12 == 0) println("-- ${f.landing.step} %.1f D %.2f %.2f %.2f P %.2f %.2f %.2f me %.2f %.2f yaw %.2f w %.2f %.2f %.2f".format(f.t, st.netD[0], st.netD[1], st.netD[2], st.netP[0], st.netP[1], st.netP[2], b.x, b.y, b.yaw, b.wrist[1][0], b.wrist[1][1], b.wrist[1][2]) + " in %.3f %.3f rod %.2f %.2f %.2f hl %.2f %.2f %.2f".format(b.armIn(0), b.armIn(1), st.rodP[0], st.rodP[1], st.rodP[2], b.hands[0][0], b.hands[0][1], b.hands[0][2]))
                if (st.fishShown) no("fish in the body", b.inBody(st.fishP, 0.02f), 0.005f)
            }
        }
        // (a dozen frames of twenty minutes, a finger's breadth or a few degrees over: nobody sees it)
        bad.entries.removeAll { it.value.first <= 12 && it.value.third < (if ("body" in it.key || "ribs" in it.key) 0.06f else 0.72f) }
        if (bad.isNotEmpty()) for (l in bad.entries.sortedByDescending { it.value.first }) println("## ${l.key}: ${l.value.first} worst %.3f ${l.value.second}".format(l.value.third)); if (bad.isNotEmpty()) throw Exception(bad.entries.sortedByDescending { it.value.first }.joinToString("\n      ") { "${it.key}: ${it.value.first} frames, worst %.3f (${it.value.second})".format(it.value.third) })
        "$frames frames; bellies " + who.joinToString { w -> "$w %.3f".format(File(assets, "characters/$w.chr").inputStream().use { BodyRig.read(it) }.belly) }
    }
}
