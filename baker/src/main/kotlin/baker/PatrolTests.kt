// The free patrol's foundations: the people in the boats, the limits, the control room's radio.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.abs

private fun must(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun patrolTests(assets: File, world: WorldMap, test: (String, () -> String) -> Unit) {
    test("patrol people: 20,000 of them, none contradicts themselves, as many to find as designed, the same seed the same person") {
        val hp = intArrayOf(4, 15, 25, 40, 40, 40, 60, 115, 200, 300); val n = HashMap<Citizen.Level, Int>(); val names = HashSet<String>(); val N = 20000; var nervousClean = 0; var calmBad = 0; var uncapped = 0; var flee = 0
        for (s in 1L..N) {
            val h = hp[(s % 10).toInt()]; val c = Citizens.of(s, h, 5f + (s % 7), 2026, 12, night = s % 3 == 0L); val bad = c.contradictions(2026, 12)
            must(bad.isEmpty()) { "seed $s, ${c.fullName}, ${c.level}, ${c.troubles}: $bad" }
            val d = Citizens.of(s, h, 5f + (s % 7), 2026, 12, night = s % 3 == 0L); must(d.fullName == c.fullName && d.plate == c.plate && d.troubles == c.troubles && d.alcohol == c.alcohol && d.reaction == c.reaction) { "seed $s is two people" }
            n.merge(c.level, 1, Int::plus); names.add(c.fullName + c.born); if (c.level == Citizen.Level.CLEAN && c.mood == Citizen.Mood.NERVOUS) nervousClean++; if (c.worst >= 3 && c.mood == Citizen.Mood.CALM) calmBad++
            if (c.motor == Citizen.Motor.UNCAPPED) { uncapped++; must(c.realHp in 52..64 || h < 40) { "a $h uncapped to ${c.realHp}" } }; if (c.reaction == Citizen.Reaction.FLEES) flee++
        }
        for (l in Citizen.Level.values()) must(abs(n[l]!! * 100f / N - l.share) < 1.2f) { "$l comes up ${n[l]!! * 100f / N} % instead of ${l.share}" }
        must(nervousClean > 500 && calmBad > 100) { "you could tell by looking: $nervousClean nervous and clean, $calmBad calm and guilty" }
        must(names.size > 17000) { "only ${names.size} different people" }; must(flee * 100f / N < 6f) { "${flee * 100f / N} % flee" }
        "${names.size} different people, $uncapped uncapped motors, ${flee * 100 / N} % flee"
    }
    test("patrol check: 6,000 stops played: everything there is can be proved, nobody innocent can be convicted, no line said twice in a row") {
        PatrolLines.parse(File(assets, "jobs/police_lines.txt").readText()); must(PatrolLines.size >= 250) { "${PatrolLines.size} lines" }
        val hp = intArrayOf(15, 40, 40, 60, 115, 200); var said = 0; val verdicts = HashMap<PatrolCheck.Verdict, Int>(); var longest = 0f
        for (s in 1L..6000L) {
            val c = Citizens.of(s, hp[(s % 6).toInt()], 5f + s % 5, 2026, 12, night = s % 2 == 0L); val k = PatrolCheck(c, 2026, 12, overBy = if (s % 4 == 0L) 12f else 0f, night = s % 2 == 0L, again = s % 9 == 0L); k.open(); var t = 0f
            for (a in listOf(PatrolCheck.Act.DOCUMENTS) + PatrolCheck.Act.values().filter { it != PatrolCheck.Act.DOCUMENTS && it != PatrolCheck.Act.SEARCH }.shuffled(kotlin.random.Random(s))) { if (!k.can(a)) continue; k.start(a); while (k.doing != null) { k.update(0.25f); t += 0.25f } }
            for (a in listOf(PatrolCheck.Act.PLATE, PatrolCheck.Act.EXAM, PatrolCheck.Act.BOAT, PatrolCheck.Act.SEARCH)) if (k.can(a) && (a != PatrolCheck.Act.SEARCH || k.cause)) { k.start(a); while (k.doing != null) { k.update(0.25f); t += 0.25f } }
            for (l in k.log) { must(l.text != "..." && '{' !in l.text && l.text.isNotBlank()) { "seed $s: '${l.text}' from ${l.who}" }; said++ }
            must(k.log.zipWithNext().none { (a, b) -> a.text == b.text }) { "seed $s says it twice" }
            for (p in k.proofs) must(p in c.troubles) { "seed $s: $p proved against ${c.fullName}, who has ${c.troubles}" }
            val left = c.troubles.filter { it !in k.proofs }; must(left.isEmpty() || left == listOf(Citizen.Trouble.ARMED).filter { false }) { "seed $s: $left can never be proved (${c.troubles}), docs ${c.papersAboard}, readable ${c.readable}" }
            must(k.allowed(PatrolCheck.Verdict.ARREST) == (c.worst >= 3)) { "seed $s: arrest allowed with ${c.troubles}" }
            val best = PatrolCheck.Verdict.values().maxByOrNull { v -> PatrolCheck(c, 2026, 12, k.overBy).let { q -> q.findings.addAll(k.findings); q.decide(v).score } }!!; verdicts.merge(best, 1, Int::plus)
            val o = k.decide(best); must(o.score > 0f && o.stars >= 4) { "seed $s: no right answer, $best gives ${o.score}: ${o.why}" }; must(best == PatrolCheck.Verdict.RELEASE || c.worst > 0 || k.overBy > 0f) { "clean and $best" }; longest = maxOf(longest, t)
        }
        must(PatrolCheck(Citizens.of(3L, 40, 6f, 2026, 12, force = Citizen.Level.CLEAN), 2026, 12).decide(PatrolCheck.Verdict.ARREST).score < -0.5f) { "arrest the innocent, and nobody minds" }
        "${PatrolLines.size} lines, $said said, everything asked takes ${longest.toInt()} s, right decisions $verdicts"
    }
    test("patrol speed gun: a second on one boat gives its real speed; it never jumps to another, sees nothing behind a house, forgets when it slips") {
        val g = SpeedGun(); val a = SpeedGun.Mark(1, 0f, -0.02f, 90f, 9f, true, 3f); val b = SpeedGun.Mark(2, 0.03f, -0.02f, 60f, 3f, true, 3f); g.aim(0f); var n = 0
        while (g.lock < 1f && n < 200) { g.update(1f / 60, 0f, 0f, 0.2f, listOf(a), 160f); n++ }; must(n in 30..90 && abs(g.kmh - 32.4f) < 1.5f) { "locked after $n frames, ${g.kmh} km/h" }
        b.yaw = 0f; for (k in 0 until 60) g.update(1f / 60, 0f, 0f, 0.2f, listOf(a, b), 160f); must(g.on != 2) { "it jumped to the boat that came between" }
        must(!g.trigger() || g.heldId == 1) { "the wrong boat on the display" }
        a.clear = false; for (k in 0 until 90) g.update(1f / 60, 0f, 0f, 0.2f, listOf(a), 160f); must(g.on < 0 && !g.trigger()) { "reads through walls" }
        val far = SpeedGun.Mark(3, 0f, -0.02f, 300f, 9f, true, 3f); for (k in 0 until 90) g.update(1f / 60, 0f, 0f, 0f, listOf(far), 160f); must(g.on < 0) { "reads at 300 m" }; "locks in $n frames"
    }
    test("patrol limits: a rio 5, the Grand Canal 7, the lagoon 20; the gauge's tolerance is taken off") {
        val W = Waterways; val o = ArrayList<String>()
        for ((n, x, y, want) in listOf(listOf("Canal Grande a Rialto", 45.43815, 12.33565, setOf(7)), listOf("Canale della Giudecca", 45.4275, 12.3260, setOf(11, 20)), listOf("laguna sud", 45.4120, 12.3300, setOf(20)))) {
            val p = Places.project(x as Double, y as Double, world.map.lat0, world.map.lon0); val w = (-8..8).flatMap { a -> (-8..8).map { b -> W.across(world, p[0] + a * 5f, p[1] + b * 5f) } }.max(); val l = W.of(w); o.add("$n: ${w.toInt()} m, ${l.limit}")
            @Suppress("UNCHECKED_CAST") must(l.limit in (want as Set<Int>)) { "$n is ${w} m wide: ${l.limit} km/h" }
        }
        must(W.over(8f, 7) == 0f && W.over(21.9f, 20) == 0f && W.over(30f, 20) in 7.5f..8.5f) { "tolerance" }; o.joinToString()
    }
    test("patrol radio: everything is taken by somebody, the others really sail there, being asked and not answering costs, off is silent") {
        val pts = CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world).filter { CallPoint.usable(it, world) }
        val plan = RoutePlanner(world); val say = HashSet<String>()
        fun day(seconds: Int, set: PatrolRadio.() -> Unit): Triple<PatrolRadio, List<PatrolRadio.Ev>, Int> {
            val r = PatrolRadio(pts, 7L); r.begin(-330f, 380f); r.set(); val all = ArrayList<PatrolRadio.Ev>(); val ev = ArrayList<PatrolRadio.Ev>(); var land = 0
            for (k in 0 until seconds * 10) {
                ev.clear(); val b = r.patrols.map { floatArrayOf(it.x, it.y) }; r.update(0.1f, -330f, 380f, ev); all.addAll(ev); r.want?.let { w -> r.route(plan.routeFit(w[0], w[1], w[2], w[3], 2.65f, 2.45f)) }
                for ((i, p) in r.patrols.withIndex()) { must(hypot(p.x - b[i][0], p.y - b[i][1]) < 2f) { "${p.name} jumped" }; if (world.solid(p.x, p.y) > 0.6f) land++ }
            }
            return Triple(r, all, land)
        }
        val (r, all, land) = day(900) { }; must(land < 40) { "patrols on land for $land tenths" }
        val talk = all.filterIsInstance<PatrolRadio.Ev.Say>(); val put = talk.filter { it.who == PatrolRadio.ROOM }.mapNotNull { it.incident }.toSet(); val gone = all.filterIsInstance<PatrolRadio.Ev.Gone>().map { it.incident }.toSet()
        must(put.size >= 7) { "${put.size} things in a quarter of an hour" }; must(put.count { it in gone } >= put.size - 5) { "${put.size} put out, ${gone.size} closed" }; must(talk.any { "sul posto" in it.text }) { "nobody ever got there" }
        val ig = ArrayList<PatrolRadio.Ev>(); val me = r.happen(-330f, 380f, PatrolRadio.Kind.NOISE, true)!!; for (k in 0 until 600) r.update(0.1f, -330f, 380f, ig)
        must(ig.any { it is PatrolRadio.Ev.Standing && it.by < 0f } && ig.any { it is PatrolRadio.Ev.Say && it.incident === me && "mi ricevete" in it.text }) { "asked for by name, never answered, and it is all the same" }
        val (_, off, _) = day(420) { on = false }; must(off.none { it is PatrolRadio.Ev.Say || it is PatrolRadio.Ev.Standing } && off.any { it is PatrolRadio.Ev.Gone }) { "the set is off and it talks, or the city has stopped" }
        for (k in PatrolRadio.Kind.values()) for (s in k.say) { must("%s" in s) { s }; say.add(s) }
        val ev = ArrayList<PatrolRadio.Ev>(); val q = r.happen(-330f, 380f, PatrolRadio.Kind.ROBBERY, true)!!; must(r.take(q, ev) && q.state == PatrolRadio.State.YOURS) { "can't take it" }; r.done(q, true, ev); must(q.state == PatrolRadio.State.CLOSED) { "never closes" }
        "${put.size} things in a quarter of an hour, ${PatrolRadio.Kind.values().size} kinds put ${say.size} ways"
    }
}
