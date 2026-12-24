// The events of the city (core/SceneEvent, SceneDirector): hundreds of them on the real map. Each is somewhere one can moor and people can stand, has somebody or
// something there, can be understood, can be solved, and ends whatever the player does; and two phones that know the same see the same.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import java.util.Random
import kotlin.math.*
import kotlin.math.hypot

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun sceneTests(assets: File, world: WorldMap, points: List<CallPoint>, test: (String, () -> String) -> Unit) {
    val spots = HashMap<CallPoint, List<FloatArray>?>(); fun at(p: CallPoint) = spots.getOrPut(p) { SceneGround.find(world, p) }
    fun make(n: Int, seed: Long): List<SceneEvent> { val r = Random(seed); val d = SceneDirector(points, ::at, r); val l = ArrayList<SceneEvent>(); val s = Station.sites; for (i in 0 until n) { val q = s[i % s.size]; val e = d.next(q.x, q.y, i % 3 == 0, 1 + i % 4, (i % 10) / 10f) ?: throw Exception("no event at $i"); if (e.saga != null) d.close(e, 5); l.add(e) }; return l }
    /** plays [e] in a way of its own until it ends; true: it did */
    fun play(e: SceneEvent, how: Int, r: Random): Float { var t = 0f; val dt = 0.25f; var next = 3f
        while (!e.ended && t < 2000f) { t += dt; val here = how != 3 || t < 60f; for (a in e.tick(dt, here, 0)) e.apply(a); if (e.ended) break
            if (!e.arrived) { if (how != 4 && t > 20f) e.apply("arrive"); continue }; if (t < next + 20f) continue; next += if (how == 0) 1.5f else 4f
            when (how) {
                0 -> { // somebody who does the job as it should be done
                    val sick = e.people.firstOrNull { e.ill(it) }; val a = if (sick != null) "help:${sick.n}" else if (!e.did("look")) "look" else if (!e.did("backup")) "backup" else e.people.firstNotNullOfOrNull { p -> val m = e.may(p); when { "talk" in m -> "talk:${p.n}"; "scan" in m -> "scan:${p.n}"; "search" in m && !p.hurt -> "search:${p.n}"; else -> null } }
                        ?: e.people.firstNotNullOfOrNull { p -> if (e.hand(p) == null && "arrest" in e.may(p) && !(p.guilty && !e.did("ask:${p.n}"))) (if (p.guilty) (if (e.wrong.right == Hand.ARREST) "arrest" else "fine") else "go") + ":${p.n}" else if (p.guilty && "ask" in e.may(p) && !e.did("ask:${p.n}")) "ask:${p.n}" else null }
                        ?: e.people.firstOrNull { e.fled(it) }?.let { "caught:${it.n}" } ?: "end:done"; e.apply(a) }
                1 -> {}
                2 -> { val p = e.people[r.nextInt(e.people.size)]; val m = e.may(p); if (m.isNotEmpty()) e.apply(m[r.nextInt(m.size)] + ":${p.n}"); if (r.nextFloat() < 0.1f) e.apply("look") } } }
        return if (e.ended) t else -1f }
    test("scenes: hundreds of events, each where one can moor and stand, with people one can tell apart, and in plain words") {
        val l = make(600, 5L); val kinds = HashSet<SceneKind>(); val twists = HashSet<Twist>(); val named = HashSet<String>(); var last: SceneKind? = null; var least = 9
        for (e in l) { kinds.add(e.kind); twists.add(e.twist); named.add(e.place); need(e.kind != last) { "${e.kind} twice in a row" }; last = e.kind
            need(e.people.isNotEmpty() && e.trace.isNotBlank()) { "${e.kind} ${e.twist}: nobody and nothing there" }; least = min(least, e.people.size)
            need(e.people.map { it.looks }.toSet().size == e.people.size) { "${e.kind}: two look alike" }
            need(world.solid(e.at.cx, e.at.cy) < 0.5f) { "${e.place}: no water to moor in" }
            for ((i, p) in e.people.withIndex()) { need(p.z in 0.5f..1.6f && hypot(p.x - e.at.x, p.y - e.at.y) < 9f) { "${e.place}: ${p.looks} stands at ${p.z}" }; for (q in e.people.drop(i + 1)) need(hypot(p.x - q.x, p.y - q.y) > 0.7f) { "${e.place}: ${p.looks} in ${q.looks}" } }
            val words = listOf(e.text, e.trace) + e.people.flatMap { it.says + it.asked + it.has + it.name }; for (w in words) need('{' !in w && "%s" !in w && "  " !in w && '@' !in w && !Regex("\\bnull\\b|\\b(a|di|da|su) (il|la|lo) ").containsMatchIn(w)) { "${e.kind}: «$w»" }; for (p in e.people) need(p.says.isNotEmpty() && p.says.all { it.first().isUpperCase() || !it.first().isLetter() }) { "${e.kind} ${p.role} says ${p.says}" }
            val c = e.culprits; need(e.wrong == Wrong.NONE || c.isNotEmpty()) { "${e.kind} ${e.twist}: a crime nobody did" }; need(e.twist != Twist.SECOND || c.size == 2) { "${e.kind}: not two" } }
        if (System.getenv("DBG") != null) for (e in l.take(60)) println("${e.kind} ${e.twist}: ${e.text} | ${e.trace} | " + e.people.joinToString(" / ") { "${it.role} ${it.looks}: ${it.says.first()} ${it.asked} [${it.has}]" })
        need(kinds.size >= 30) { "only ${kinds.size} kinds" }; "${l.size} events, ${kinds.size} of ${SceneKind.values().size} kinds, ${twists.size} twists, ${named.size} places, at least $least people" }
    test("scenes: a boat can get to them: a way from a station that a launch fits through") {
        val l = points.filterIndexed { i, p -> (i % 4 == (System.getenv("OFF")?.toInt() ?: 0) || System.getenv("DBG") != null) && at(p) != null }; val lost = ArrayList<String>(); val pl = RoutePlanner(world); var far = 0f
        for (e in l) { val s = Station.nearest(e.cx, e.cy); val q = s.world(s.launch); var w = pl.routeFit(q[0], q[1], e.cx, e.cy, 2.65f, 2.45f); for (z in 0..1) if (w == null) w = pl.routeFit(q[0], q[1], e.cx, e.cy, 2.65f, 2.45f)   // (it learns the tight places as it goes)
            if (w == null || w.size < 4 || hypot(w[w.size - 2] - e.cx, w[w.size - 1] - e.cy) >= SceneEvent.NEAR - 6f) { lost.add("${e.name} ${e.x} ${e.y}"); continue }; far = max(far, RoutePlanner.length(w)) }; need(lost.isEmpty()) { "no way to $lost" }
        "${l.size} places, the longest way %.0f m".format(far) }
    test("scenes: every event ends, solved or not, with the police there, away, idle or never come; played well it is worth it") {
        val r = Random(3L); val all = make(500, 21L); var good = 0; var idle = 0f; val stars = IntArray(6); val said = StringBuilder()
        for ((i, e0) in all.withIndex()) for (how in 0..4) { val e = SceneEvent.unpack(e0.pack(), points, ::at) ?: throw Exception("${e0.kind} can't be sent"); val t = play(e, how, r); need(t >= 0f) { "${e.kind} ${e.twist} never ends, played $how: ${e.log}" }; val q = e.result(); need(q.line.isNotBlank() && q.truth.isNotBlank() && q.points in 0..100) { "no result" }
            if (how == 0) { stars[q.stars]++; if (q.stars >= 4) good++ else if (said.length < 600) said.append("${e.kind} ${e.twist} ${q.points} ${q.bad} ${e.log}\n") }; if (how == 1) idle = max(idle, t); if (how == 4) need(e.how == "late" && q.stars == 0) { "nobody came and it is ${e.how}" }; if (how == 1) need(q.stars <= 3) { "${e.kind}: doing nothing is worth ${q.stars} stars" } }
        need(good >= all.size * 95 / 100) { "played well only $good of ${all.size} are worth four stars: $said" }; "${all.size} events, five ways each; played well: ${stars.toList()}; the longest idle one %.0f s".format(idle) }
    test("scenes: two phones that heard the same in another order see the same; the stories go on, chapter by chapter") {
        val l = make(200, 33L); val r = Random(1L)
        for (e in l) { val a = SceneEvent.unpack(e.pack(), points, ::at)!!; play(a, 2, r); val b = SceneEvent.unpack(e.pack(), points, ::at)!!; val o = a.log.filter { !it.startsWith("end:") }.shuffled(r) + a.log.filter { it.startsWith("end:") }; for (x in o) b.apply(x); b.t = a.t
            need(a.people.map { "${it.looks}${it.name}${it.says}${it.has}${a.hand(it)}${a.mood(it)}${a.proof(it)}" } == b.people.map { "${it.looks}${it.name}${it.says}${it.has}${b.hand(it)}${b.mood(it)}${b.proof(it)}" }) { "${e.kind}: not the same" }; need(a.result().points == b.result().points) { "${e.kind}: ${a.result().points} and ${b.result().points}" } }
        val d = SceneDirector(points, ::at, Random(8L)); val q = Station.sites[0]; val seen = ArrayList<String>(); for (i in 0 until 80) { val e = d.next(q.x, q.y, false, 2, 0.5f)!!; if (e.saga != null) { seen.add("${e.saga!!.id}${e.chapter}"); need(e.trace == e.saga!!.chapters[e.chapter].find) { "the find" }; d.close(e, 5) } }
        need(seen.toSet().size == Saga.ALL.sumOf { it.chapters.size } && seen.size == seen.toSet().size) { "stories: $seen" }; "${l.size} events; ${seen.size} chapters of ${Saga.ALL.size} stories in 80 calls" }
    test("desks: every question has one best answer that can be told from the others, time runs out, good work pays more than bad") {
        val r = Random(5L); val ev = make(120, 77L); var n = 0; val got = HashMap<Desk, IntArray>()
        for (d in Desk.values()) { val good = DeskShift(d, 1L); val bad = DeskShift(d, 1L); for (k in 0 until 40) for ((w, s) in listOf(good, bad).withIndex()) { val e = ev[(k * 3) % ev.size]; val u = List(5) { DeskWork.Unit("u$it", "Pattuglia $it", r.nextFloat() * 2000f - 1000f, r.nextFloat() * 1500f - 700f, it != 2, it == 0) }
                val t = when (d) { Desk.DISPATCH -> when (k % 3) { 0 -> DeskWork.urgency(s, e.text, e.kind.urgency, e.id); 1 -> DeskWork.send(s, e.text, e.at.cx, e.at.cy, u, e.id); else -> DeskWork.block(s, "Il sospettato", 100f, 200f, k * 0.7f, points, "x") }; Desk.BODYCAM -> if (k % 2 == 0) DeskWork.watch(s, e, "Alvise") else DeskWork.brief(s, e, "Pattuglia due"); Desk.RECORDS -> if (k % 2 == 0) DeskWork.records(s) else DeskWork.suspects(s, e); else -> s.put("Cerca", "una topa", emptyList(), listOf(DeskTask.Opt("a"), DeskTask.Opt("b")), k % 2, emptySet(), 30f, "", "Era lì.") } ?: continue
                n++; need(t.options.size in 2..4 && t.best in t.options.indices && t.options.map { it.label }.toSet().size == t.options.size) { "$d: ${t.options.map { it.label }}" }; for (x in t.lines + t.text + t.title + t.options.map { it.label + it.sub }) need('{' !in x && "null" !in x.split(' ')) { "$d: $x" }
                s.tick(4f); if (w == 0) need(s.answer(t.best) == 2) { "the best isn't" } else if (k % 5 == 0) need(s.tick(99f) && s.task == null) { "time doesn't run out" } else s.answer((t.best + 1) % t.options.size); s.tick(30f) }
            need(good.pay(2100f) > bad.pay(2100f) * 1.8f && good.stars == 5 && bad.stars <= 2) { "$d: ${good.pay(2100f)} and ${bad.pay(2100f)}, ${good.stars} ${bad.stars}" }; got[d] = intArrayOf(good.score, good.pay(2100f).toInt(), bad.pay(2100f).toInt()) }
        "$n questions; " + got.entries.joinToString { "${it.key.id} ${it.value.toList()}" } }
    test("stations: two players in one see each other walk without a jump, never on one seat, and a gesture is seen once") {
        val plan = stationPlan(assets, "hq"); val m = StationMates { plan }; val r = Random(2L); var t = 0f; var next = 0f; var x = 1f; var y = 0f; var worst = 0f; var px = Float.NaN; var py = 0f; var signs = 0; var was = 9f; val dt = 1f / 60f
        for (i in 0 until 60 * 40) { t += dt; val a = t * 0.5f; x = 5f + 3f * cos(a); y = 2.5f * sin(a); if (t >= next) { next = t + 0.12f + 0.05f * r.nextFloat(); val b = StationMates.pack(0, StationMates.Now(x, y, a, 0.1f, -1, 0, (t / 10f).toInt() + 1, false)); val (s, n) = StationMates.unpack(b)!!; need(s == 0 && abs(n.x - x) < 0.01f && abs(n.y - y) < 0.01f) { "not what was sent: ${n.x} $x" }; if (r.nextFloat() > 0.1f) m.hear(7, n) }; m.update(dt); val q = m.all.firstOrNull() ?: continue
            if (!px.isNaN()) worst = max(worst, hypot(q.x - px, q.y - py) / dt); px = q.x; py = q.y; if (q.signT < was) signs++; was = q.signT; need(hypot(q.x - x, q.y - y) < 1.1f) { "${hypot(q.x - x, q.y - y)} m behind" } }
        need(worst < 6f) { "walks at $worst m/s" }; need(signs in 3..4) { "$signs gestures" }; val seat = plan.spots.indexOfFirst { it.kind == "seat" }; m.hear(7, StationMates.Now(1f, 1f, 0f, 0f, seat, 0, 9, false)); m.update(dt); val s = plan.spots[seat]; need(m.taken(s, 3, false) && !m.taken(s, 3, true) && m.taken(s, 9, true)) { "one seat for two" }; m.update(7f); need(m.all.isEmpty()) { "somebody who went is still there" }; "at most %.1f m/s, $signs gestures".format(worst) }
}
