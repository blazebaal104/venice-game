// The events of the city (core/SceneEvent, SceneDirector): hundreds of them on the real map. Each is somewhere one can moor and people can stand, has somebody or
// something there, can be understood, can be solved, and ends whatever the player does; and two phones that know the same see the same.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import java.util.Random
import kotlin.math.*
import kotlin.math.hypot

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun sceneTests(world: WorldMap, points: List<CallPoint>, test: (String, () -> String) -> Unit) {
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
        val l = make(120, 9L).distinctBy { it.place }.take(24); val pl = RoutePlanner(world); var far = 0f
        for (e in l) { val s = Station.nearest(e.at.cx, e.at.cy); val q = s.world(s.launch); val w = pl.routeFit(q[0], q[1], e.at.cx, e.at.cy, 2.65f, 2.45f); need(w != null && w.size >= 4 && hypot(w[w.size - 2] - e.at.cx, w[w.size - 1] - e.at.cy) < SceneEvent.NEAR - 6f) { "no way to ${e.place}" }; far = max(far, RoutePlanner.length(w!!)) }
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
}
