// The free patrol's foundations: the people in the boats, the limits, the control room's radio.
package baker

import com.blazebaal.venice.core.*
import kotlin.math.atan2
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
            k.tone = PatrolCheck.Tone.values()[(s % 3).toInt()]
            for (a in listOf(PatrolCheck.Act.DOCUMENTS) + PatrolCheck.Act.values().filter { it != PatrolCheck.Act.DOCUMENTS && it != PatrolCheck.Act.SEARCH }.shuffled(kotlin.random.Random(s))) { if (!k.can(a)) continue; k.start(a); while (k.doing != null) { k.update(0.25f); t += 0.25f }; k.ask?.let { k.answer(0) } }
            for (a in listOf(PatrolCheck.Act.PLATE, PatrolCheck.Act.EXAM, PatrolCheck.Act.BOAT, PatrolCheck.Act.SEARCH)) if (k.can(a) && (a != PatrolCheck.Act.SEARCH || k.cause)) { k.start(a); while (k.doing != null) { k.update(0.25f); t += 0.25f }; k.ask?.let { k.answer(0) } }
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
    test("patrol talk: whatever they come out with can be answered every way; insisting makes the guilty talk and clears the honest; money taken ruins you") {
        val seen = HashMap<PatrolCheck.Turn, Int>(); var confess = IntArray(3); var tried = IntArray(3); var cleared = 0; var wrong = 0
        for (s in 1L..9000L) { val c = Citizens.of(s, intArrayOf(40, 60, 115)[(s % 3).toInt()], 6f, 2026, 12); val k = PatrolCheck(c, 2026, 12, overBy = if (s % 3 == 0L) 9f else 0f, before = PatrolCheck.Verdict.values()[(s % 6).toInt()], again = s % 5 == 0L); val r = java.util.Random(s); k.tone = PatrolCheck.Tone.values()[(s % 3).toInt()]; k.open(); var n = 0
            while (n++ < 60) { val l = PatrolCheck.Act.values().filter { k.can(it) }; if (l.isEmpty()) break; val a = if (k.can(PatrolCheck.Act.PRESS)) PatrolCheck.Act.PRESS else l[r.nextInt(l.size)]; val had = k.proofs.size; val cl = k.findings.count { it.cleared }; must(k.start(a)) { "$a offered and refused" }; while (k.doing != null) k.update(0.25f)
                if (a == PatrolCheck.Act.PRESS) { val ti = k.tone.ordinal; if (k.findings.count { it.cleared } > cl) cleared++ else { tried[ti]++; if (k.proofs.size > had) confess[ti]++ } }
                k.ask?.let { q -> seen.merge(q.turn, 1, Int::plus); must(PatrolCheck.Act.values().none { k.can(it) }) { "work goes on while ${q.turn} waits" }; must(k.answer(r.nextInt(q.options.size)) && k.ask == null) { "${q.turn} can't be answered" } } }
            must(n < 60) { "seed $s: insisting never ends" }; for (l in k.log) must(l.text != "..." && '{' !in l.text) { "'${l.text}'" }
            must(k.proofs.all { it in c.troubles || it == Citizen.Trouble.BRIBERY }) { "seed $s: ${k.proofs} against ${c.troubles}" }; if (k.corrupt) must(k.decide(PatrolCheck.Verdict.RELEASE).score <= -1f) { "money taken, nobody minds" }
            if (c.level == Citizen.Level.CLEAN && k.proofs.isNotEmpty()) wrong++ }
        must(seen.size == PatrolCheck.Turn.values().size) { "never happens: ${PatrolCheck.Turn.values().filter { it !in seen }}" }; must(wrong == 0) { "$wrong innocents confessed" }; val p = List(3) { confess[it] * 100 / maxOf(1, tried[it]) }; must(p.all { it in 15..85 }) { "confessions by tone $p %" }
        "${PatrolLines.size} lines; turns $seen; confessions gentle/plain/hard $p %, $cleared suspicions explained away"
    }
    test("patrol looks: 4,000 people dressed for their age and work, no bearded women, the same person always the same") {
        val looks = HashSet<String>(); val d = HashMap<Casting.Dress, Int>()
        for (s in 1L..4000L) { val c = Citizens.of(s, 40, 6f, 2026, 12); d.merge(Casting.dress(c, 2026), 1, Int::plus); for (i in 0..2) { val l = Casting.look(c, i, 2026, 12); must(l == Casting.look(c, i, 2026, 12)) { "changes clothes" }; must(Look.decode(l.encode()) == l) { "lost in the code: $l" }; must(l.encode().length <= 120) { "too long" }; looks.add(l.encode())
            if (i == 0 && c.woman) must(l.beardStyle == 0 && l.mustacheStyle == 0 && Presets.byId(l.preset).female) { "${c.fullName} has a beard" }; must(Casting.look(c, i, 2026, 12, simple = true).let { it.topGarment == 0 && it.shoeGarment == 0 && it.bottomGarment == 0 }) { "real garments on a small phone" } } }
        must(looks.size > 11000) { "${looks.size} different looks" }; "${looks.size} different looks of 12,000; $d"
    }
    test("patrol gestures: everybody moves, nobody jumps: hands within reach through a whole stop") {
        PatrolLines.parse(File(assets, "jobs/police_lines.txt").readText()); val a = Act(); val seen = HashSet<Demeanour.G>()
        for (s in 1L..160L) { val c = Citizens.of(s, 60, 6f, 2026, 12); val k = PatrolCheck(c, 2026, 12); val m = Demeanour(c, 0); var was: FloatArray? = null; val r = java.util.Random(s); k.open(); a.body = if (s % 2 == 0L) Act.Body.SIT else Act.Body.STAND
            for (n in 0 until 900) { if (k.doing == null && n % 60 == 0) { k.ask?.let { k.answer(0) }; PatrolCheck.Act.values().filter { k.can(it) }.let { if (it.isNotEmpty()) k.start(it[r.nextInt(it.size)]) } }; k.update(1f / 30); m.update(1f / 30, k, false); a.bend = 0.04f; a.lean = 0f; m.pose(a, 0.4f, 3.1f); seen.add(m.now)
                a.right?.let { g -> was?.let { w -> val step = kotlin.math.sqrt((0..2).map { (g.p[it] - w[it]) * (g.p[it] - w[it]) }.sum()); must(step < 0.13f) { "${m.now}: the hand jumps ${step * 100} cm in a frame" } }; was = g.p.copyOf() } ?: run { was = null }
                for (g in listOfNotNull(a.left, a.right)) must(kotlin.math.hypot(g.p[0], g.p[1]) < 0.75f && g.p.all { it.isFinite() }) { "${m.now}: hand at ${g.p.toList()}" } } }
        must(seen.size >= 18) { "only $seen" }; "${seen.size} gestures seen"
    }
    test("patrol missions: each of the eight can be won by somebody who tries, lost by somebody who doesn't, on the real water") {
        val pts = CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world).filter { CallPoint.usable(it, world) && it.name.isNotBlank() }
        JobRules.parse(File(assets, "jobs/jobs.txt").readText()); val plan = RoutePlanner(world); val note = ArrayList<String>()
        /** somebody at the wheel: along the planned way, flat out where there is room, gently at the end; [idle]: sits there */
        fun play(k: PoliceMission.Kind, seed: Long, idle: Boolean): Triple<PoliceMission, Float, HashSet<PoliceMission.Step>> {
            val m = PoliceMission(k, world, pts, seed, -330f, 380f, true); var x = -330f; var y = 380f; var h = 0f; var v = 0f; var way: FloatArray? = null; var seg = 0; var wx = 0f; var wy = 0f; val ev = ArrayList<PoliceMission.Ev>(); var t = 0f; val steps = HashSet<PoliceMission.Step>(); var again = 0f
            while (!m.over && t < 1500f) { t += 0.1f; ev.clear(); steps.add(m.step); val loud = k != PoliceMission.Kind.STAKEOUT || m.step == PoliceMission.Step.CHASE
                m.update(0.1f, x, y, h, v, loud, true, ev); m.wants.firstOrNull()?.let { (_, w) -> m.route(plan.routeFit(w[0], w[1], w[2], w[3], 2.2f, 1.9f)) }
                for (e in ev) if (e is PoliceMission.Ev.Chase) { must(world.solid(e.x, e.y) < 0.4f) { "$k: the chase begins on land" }; for (z in 0 until 300) { ev.isEmpty(); t += 0.1f }; m.chased(!idle, 2, 3) }
                for (b in m.boats) if (!b.gone) must(world.solid(b.x, b.y) < 0.95f) { "$k $seed: a boat inland at ${b.x}, ${b.y}" }; for (q in m.swimmers) if (q.up == 0f) must(world.solid(q.x, q.y) < 0.6f) { "$k $seed: swims on land" }
                if (idle || m.over) continue
                // where to go now
                var gx = m.tx; var gy = m.ty; val hot = m.boats.filter { it.hot && !it.turned && !it.gone }.minByOrNull { hypot(it.x - m.tx, it.y - m.ty) }
                if ((m.step == PoliceMission.Step.GUARD || m.step == PoliceMission.Step.SAIL) && hot != null && (m.step == PoliceMission.Step.GUARD || hypot(hot.x - m.tx, hot.y - m.ty) < 48f)) { gx = hot.x; gy = hot.y } else if (m.step == PoliceMission.Step.SEARCH) { val q = m.swimmers[0]; if (hypot(q.x - x, q.y - y) < 210f) { gx = q.x; gy = q.y } } else if (m.step == PoliceMission.Step.HIDE) { v = 0f; continue }
                if (gx.isNaN()) continue
                val d = hypot(gx - x, gy - y); again -= 0.1f
                if (way == null || again <= 0f || hypot(gx - wx, gy - wy) > 25f) { again = 6f; wx = gx; wy = gy; way = plan.routeFit(x, y, gx, gy, 2.6f, 2.4f) ?: floatArrayOf(x, y, gx, gy); seg = 0; m.way(RoutePlanner.length(way!!)) }
                val w = way!!; val n = w.size / 2; while (seg < n - 2 && hypot(w[seg * 2 + 2] - x, w[seg * 2 + 3] - y) < 3f) seg++
                val near = m.step == PoliceMission.Step.RESCUE; val ax = if (seg + 1 < n) w[seg * 2 + 2] else gx; val ay = if (seg + 1 < n) w[seg * 2 + 3] else gy; val stop = if (near) 2.5f else if (m.step == PoliceMission.Step.GUARD || m.step == PoliceMission.Step.SAIL) 12f else 8f
                val want = if (d < stop) 0f else if (near && d < 22f) 1.4f else minOf(if (k == PoliceMission.Kind.LOST && m.step == PoliceMission.Step.SEARCH) 7f else 15f, 0.6f + (d - stop) * 0.35f); v += (want - v).coerceIn(-0.6f, 0.35f); val e = atan2(ay - y, ax - x); h = e; val s = minOf(v * 0.1f, hypot(ax - x, ay - y)); x += kotlin.math.cos(e) * s; y += kotlin.math.sin(e) * s }
            return Triple(m, t, steps)
        }
        for (k in PoliceMission.Kind.values()) { var won = 0; var time = 0f; var eur = 0f; var stars = 0; val ends = ArrayList<String>()
            for (s in 1L..6L) { val (m, t, _) = play(k, s, false); must(m.over) { "$k $s never ends: ${m.step} '${m.todo}'" }; if (m.step == PoliceMission.Step.WON) { won++; time += t; eur += m.pay(0); stars += m.stars; must(m.pay(0) > 0f && m.stars in 2..5) { "won for nothing" } } else ends.add("$s: ${m.end}") }
            must(won >= 4) { "$k: won $won of 6, $ends" }; note.add("$k $won/6 ${(time / won).toInt()} s €${(eur / won).toInt()} (${(eur / time * 3600).toInt()}/h) ${"%.1f".format(stars / won.toFloat())}*")
            val (m, _, _) = play(k, 3L, true); must(m.over && m.step == PoliceMission.Step.FAILED && m.pay(0) == 0f) { "$k: doing nothing ends in ${m.step}" } }
        note.joinToString("; ")
    }
    test("patrol movement: the recorded clips are all there, loops close, and over 40 stops no foot slides and no hand snaps") {
        PatrolLines.parse(File(assets, "jobs/police_lines.txt").readText()); File(assets, "jobs/police_mocap.bin").inputStream().use { Mocap.load(it) }
        val a0 = FloatArray(Mocap.SIZE); val b0 = FloatArray(Mocap.SIZE); for (n in listOf("idle", "drunk", "sit", "tread")) { val c = Mocap.clip(n)!!; must(c.loop) { "$n doesn't loop" }; c.at(0f, false, a0); c.at(c.seconds - 1e-3f, false, b0); for (q in 9 until Mocap.SIZE step 4) must(kotlin.math.abs((0..3).map { a0[q + it] * b0[q + it] }.sum()) > 0.995f) { "$n jumps where it closes" } }
        for (n in listOf("bored", "shrug", "pockets", "ask", "argue", "argue2", "angry", "dismiss", "nod", "no", "think", "thanks", "reject", "wave", "sitwait")) must(Mocap.clip(n) != null) { "no clip $n" }
        val rig = BodyRig.read(File(assets, "characters/mhp_victor.chr").inputStream(), ArrayList()); var foot = 0f; var hand = 0f; var who = ""
        for (s in 1L..40L) { val c = Citizens.of(s * 11, 60, 6f, 2026, 12); val k = PatrolCheck(c, 2026, 12); val m = Demeanour(c, 0); val a = Act(); val body = BodyPose(rig); val r = java.util.Random(s); val p = FloatArray(3); val was = Array(4) { FloatArray(3) }; k.open()
            for (n in 0 until 1200) { if (k.doing == null && n % 150 == 0) { k.ask?.let { k.answer(0) }; PatrolCheck.Act.values().filter { k.can(it) }.let { if (it.isNotEmpty()) k.start(it[r.nextInt(it.size)]) } }
                k.update(1f / 60); m.update(1f / 60, k, false); a.bend = 0.04f; a.lean = 0f; a.stance = 0.32f; m.pose(a, 0.3f, 3.1f); body.update(a, 1f / 60, 1f)
                for (h in 0..3) { body.joint(if (h < 2) rig.toe[h] else rig.hand[h - 2], p); if (n > 60) { val v = kotlin.math.sqrt((0..2).map { (p[it] - was[h][it]) * (p[it] - was[h][it]) }.sum()) * 60f; if (h < 2 && p[2] < 0.03f && v > foot && c.alcohol <= 0.8f) foot = v;   /* (a drunk does shuffle: it is in the recording) */ if (h >= 2 && v > hand) { hand = v; who = "${m.now} seed $s" } }; for (z in 0..2) was[h][z] = p[z] } } }
        must(foot < 0.45f) { "a foot slides at $foot m/s" }; must(hand < 5.2f) { "a hand at $hand m/s in $who" }; "fastest planted foot %.2f m/s, fastest hand %.1f m/s (%s)".format(foot, hand, who)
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
        // the slow part is the planner, and both days ask for much the same routes: each is worked out once
        val known = HashMap<List<Float>, FloatArray?>(); var asked = 0; var spent = 0L; fun way(w: FloatArray): FloatArray? { asked++; return known.getOrPut(w.take(4)) { val t0 = System.nanoTime(); plan.routeFit(w[0], w[1], w[2], w[3], 2.65f, 2.45f).also { spent += System.nanoTime() - t0 } } }
        fun day(seconds: Int, set: PatrolRadio.() -> Unit): Triple<PatrolRadio, List<PatrolRadio.Ev>, Int> {
            val r = PatrolRadio(pts, 7L); r.begin(-330f, 380f); r.set(); val all = ArrayList<PatrolRadio.Ev>(); val ev = ArrayList<PatrolRadio.Ev>(); var land = 0
            for (k in 0 until seconds * 10) {
                ev.clear(); val b = r.patrols.map { floatArrayOf(it.x, it.y) }; r.update(0.1f, -330f, 380f, ev); all.addAll(ev); r.want?.let { w -> r.route(way(w)) }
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
        must(asked < 160) { "$asked ways looked for in 22 minutes: it never stops asking" }
        "${put.size} things in a quarter of an hour, ${PatrolRadio.Kind.values().size} kinds put ${say.size} ways; $asked routes asked for, ${known.size} worked out in ${spent / 1000000000} s"
    }
}
