// The races (core/RaceRoutes, RaceClient): every course sailed from the grid to the finish by a pilot at the wheel of the player's own boat physics, through
// every gate as the referee counts them; clear water all along; the bridges; the money; the traffic's ways round.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*
import kotlin.math.hypot

private class RaceFail(m: String) : Exception(m)
private fun ck(ok: Boolean, m: () -> String) { if (!ok) throw RaceFail(m()) }

class RaceSail(private val w: Waters) {
    private val tied = FleetBake.moored(w.catalog); private val cache = HashMap<Long, List<FloatArray>>()
    private fun moored(x: Float, y: Float): List<FloatArray> { val (tx, ty) = w.world.tileCoords(x, y); val o = ArrayList<FloatArray>(); for (i in tx - 1..tx + 1) for (j in ty - 1..ty + 1) o.addAll(cache.getOrPut(i.toLong() * 100000 + j) { w.world.tile(i, j)?.let { tied(it) } ?: emptyList() }); return o.filter { abs(it[0] - x) < 120f && abs(it[1] - y) < 120f }.map { floatArrayOf(it[0], it[1], it[2], it[3], it[4], 2f) } }
    class Run(val time: Float, val backs: Int, val hits: Int, val done: Int, val why: String)
    /** sails [r] with a boat [fast] times the first one's speed; [slot]: from which place on the grid */
    fun sail(r: RaceRoute, fast: Float, slot: Int = 0, nerve: Float = 1f): Run {
        var t = 0.0; val g = r.grid[slot]; val b = Boat(g[0], g[1], g[2]); b.topK = fast; b.thrustK = fast; b.waveAmp = 0.05f; b.trim = 0.35f; var backs = 0; var hits = 0; var place: FloatArray? = null; var out = ""
        val ledger = RaceLedger(null, object : RaceLedger.Wallet { override fun cents() = 0L; override fun take(c: Long) = true; override fun give(c: Long) {}; override fun fine(c: Long) {} }) {}
        var ref: SoloReferee? = null; val c = RaceClient("0123456789abcdef", ledger) { ref?.hear(it) }; ref = SoloReferee(r, "0123456789abcdef", "Prova", "starter", 140, emptyList(), { t }) { c.hear(it) }; ref.begin(); var told = false
        val p = Pilot(w.world); val laps = ArrayList<Float>(); laps.add(b.x); laps.add(b.y); repeat(r.laps) { k -> for (i in (if (k == 0) 0 else 1) until r.path.size / 2) { laps.add(r.path[i * 2]); laps.add(r.path[i * 2 + 1]) } }; val e = r.point(r.lap, FloatArray(3)); laps.add(e[0] + cos(e[2]) * 14f); laps.add(e[1] + sin(e[2]) * 14f)
        p.follow(laps.toFloatArray()); val dt = 1f / 60f; var n = 0; var still = 0f; var lastDone = 0; var sinceGate = 0f; Obstacles.npc = emptyList(); Obstacles.boats = emptyList()
        while (!ref.over && t < 30000.0 + r.par * 4000.0 + 60000.0) {
            t += dt * 1000.0; if (n++ % 40 == 0) Obstacles.moored = moored(b.x, b.y); val go = ref.startAt > 0.0 && t > ref.startAt; if (!told && t > SoloReferee.SHOW_MS + 700) { told = true; c.gas() }
            if (go) p.drive(dt, b, 80f * nerve); b.update(dt, if (go) p.throttle else 0f, if (go) p.steer else 0f, w.world); if (!go) { b.x = g[0]; b.y = g[1]; b.heading = g[2]; b.surge = 0f; b.sway = 0f }; if (b.impact > 2.5f) hits++
            ref.step(b.x, b.y, b.surge); val d = c.me?.done ?: 0; if (d != lastDone) { lastDone = d; sinceGate = 0f } else if (go) sinceGate += dt
            still = if (go && abs(b.surge) < 0.7f) still + dt else 0f
            // like a player: stuck, or a gate missed, he takes the button
            if (c.missed > 0 || still > 9f || sinceGate > 60f) { c.missed = 0; still = 0f; sinceGate = 0f; backs++; c.say("back"); if (backs > 12) { out = "too often back"; break } }
            c.placeAt?.let { q -> c.placeAt = null; b.x = q[0]; b.y = q[1]; b.heading = q[2]; b.surge = 0f; b.sway = 0f; b.yawRate = 0f; val k = c.me?.done ?: 0; val near = r.along(q[0], q[1], Float.NaN, FloatArray(2))[0]; val lap = if (r.loop) k / r.gates.size else 0; val rest = ArrayList<Float>(); rest.add(b.x); rest.add(b.y); var off = 0f; for (l in lap until r.laps) for (i in 0 until r.path.size / 2) { if (l == lap && r.at[i] < near + 4f && !(near > r.lap - 5f)) continue; rest.add(r.path[i * 2]); rest.add(r.path[i * 2 + 1]) }; rest.add(e[0] + cos(e[2]) * 14f + off); rest.add(e[1] + sin(e[2]) * 14f); p.follow(rest.toFloatArray()) }
        }
        val q = c.results.lastOrNull(); return Run((q?.ms ?: 0) / 1000f, backs, hits, c.me?.done ?: r.total, if (q != null) "" else out.ifEmpty { "ran out of time at gate ${c.me?.done} of ${r.total} near ${b.x.toInt()}, ${b.y.toInt()}" })
    }
}

fun raceTests(assets: File, run: (String, () -> String) -> Unit) {
    // the water these tests make is theirs: what was there before is put back for the ones that follow
    val o = Obstacles; fun now() = listOf(o.stops, o.reserved, o.bridges, o.landmarkBridges, o.headroom, o.boats, o.moored, o.npc)
    fun set(l: List<List<FloatArray>>) { o.stops = l[0]; o.reserved = l[1]; o.bridges = l[2]; o.landmarkBridges = l[3]; o.headroom = l[4]; o.boats = l[5]; o.moored = l[6]; o.npc = l[7] }
    var ours: List<List<FloatArray>>? = null
    fun test(n: String, f: () -> String) = run(n) { val was = now(); ours?.let { set(it) }; try { f() } finally { ours = now(); set(was) } }
    val routes = RaceRoute.parse(File(assets, "race/routes.txt").readLines()); val w by lazy { Waters(assets) }
    test("races: the courses are what was made for them, twenty at least, of every kind") {
        ck(routes.size >= 20) { "${routes.size} courses" }; ck(routes.map { it.id }.toSet().size == routes.size) { "two of the same name" }; for (k in RaceRoute.Kind.values()) ck(routes.count { it.kind == k && !it.night } >= 2) { "few of ${k.label}" }; ck(routes.count { it.night } >= 4) { "few by night" }; ck(routes.map { it.hard }.toSet().size == 5) { "not every difficulty" }
        for (r in routes) { val q = RaceRoute.parse(r.write().lines())[0]; ck(q.write() == r.write()) { "${r.id} isn't read as written" }; ck(r.gates.size >= 6 && r.grid.size == r.seats && r.seats >= 4) { "${r.id}: ${r.gates.size} gates, ${r.grid.size} places" }; for (i in r.grid.indices) for (j in 0 until i) { val a = r.grid[i]; val b = r.grid[j]; val dx = b[0] - a[0]; val dy = b[1] - a[1]; val u = abs(dx * cos(a[2]) + dy * sin(a[2])); val v = abs(-dx * sin(a[2]) + dy * cos(a[2])); ck(u > 8.4f || v > 2.7f) { "${r.id}: two boats overlap on the grid" } }
            ck((0 until r.gates.size - 1).all { hypot(r.gates[it][0] - r.gates[it + 1][0], r.gates[it][1] - r.gates[it + 1][1]) > 20f }) { "${r.id}: gates on top of each other" }; ck(r.where.isNotEmpty() && r.name.length <= 28) { r.id } }
        "${routes.size} courses, ${"%.1f".format(routes.sumOf { it.length.toDouble() } / 1000)} km, ${routes.sumOf { it.gates.size }} gates, ${routes.sumOf { it.grid.size }} places"
    }
    test("races: clear water every two metres, the grid, the marks and the people watching too; bridges as low as they say") {
        var least = 99f; var where = ""; for (r in routes) { var s = 0f; val q = FloatArray(3); while (s < r.lap) { r.point(s, q); val m = w.room(q[0], q[1]); if (m < least) { least = m; where = r.id }; ck(m >= 1.35f) { "${r.id}: ${"%.1f".format(m)} m of water at ${q[0].toInt()}, ${q[1].toInt()}" }; s += 2f }
            for (g in r.grid) ck(w.hull(g[0], g[1], g[2], 4.25f, 1.32f) > 0.3f) { "${r.id}: the grid touches something at ${g[0].toInt()}, ${g[1].toInt()}" }; for (g in r.gates) ck(w.room(g[0], g[1]) > 1.2f) { "${r.id}: a gate on something" }
            for (c in r.crowd) { ck(w.room(c[0], c[1]) > 4.8f) { "${r.id}: watching from a wall" }; ck(!r.onCourse(c[0], c[1], 12f)) { "${r.id}: watching from the course" } }; ck(w.room(r.mark[0], r.mark[1]) > 2.2f) { "${r.id}: the mark is on something" }
            val low = Obstacles.headroom.filter { b -> val c = cos(b[2]); val e = sin(b[2]); var hit = false; var z = 0f; while (z < r.lap && !hit) { r.point(z, q); val dx = q[0] - b[0]; val dy = q[1] - b[1]; hit = abs(dx * c + dy * e) < b[3] && abs(-dx * e + dy * c) < b[4] + 1f; z += 3f }; hit }.minOfOrNull { it[5] } ?: 99f; ck(low > r.air - 0.06f) { "${r.id} says ${r.air} m, a bridge has $low" } }
        for (i in routes.indices) for (j in 0 until i) ck(hypot(routes[i].mark[0] - routes[j].mark[0], routes[i].mark[1] - routes[j].mark[1]) > 20f) { "two marks in one place: ${routes[i].id}, ${routes[j].id}" }
        "least ${"%.1f".format(least)} m all round ($where)"
    }
    test("races: every course can be finished, with the game's own physics, by a slow boat, the first one and the fastest") {
        val s = RaceSail(w); val out = ArrayList<String>(); var worst = 0f; var backs = 0; val slowOnes = StringBuilder()
        for (r in routes) for (f in floatArrayOf(1f, 0.6f, 1.5f)) { if (f != 1f && System.getenv("RACES") != "all" && (r.id.hashCode() and 3) != (if (f < 1f) 0 else 1)) continue; val q = s.sail(r, f, r.seats - 1); ck(q.why.isEmpty()) { "${r.id} at ${f}x: ${q.why}, ${q.backs} times back" }; backs += q.backs; if (f == 1f) { worst = max(worst, q.time / r.par); out.add("${r.id} ${q.time.toInt()}/${r.par.toInt()}${if (q.backs > 0) "!${q.backs}" else ""}") } else if (System.getenv("RACES") == "all") slowOnes.append(" ${r.id}@$f ${q.time.toInt()}!${q.backs}") }
        "times/par: ${out.joinToString(", ")}; $backs resets$slowOnes"
    }
    test("races: the computer's boats take every course through all its gates, on clear water, apart from each other, near the par") {
        val boats = listOf("starter" to 140, "topa" to 90, "adriatic" to 170, "shadow" to 185, "asmarine" to 190, "montauk" to 120); val say = ArrayList<String>(); var least = 99f; var where = ""; var close = 99f; var closeAt = ""; var jump = 0f; var jumpAt = ""
        for (r in routes) { var t = 0.0; val l = RaceRival.of(r, r.seats - 1, 140, boats, r.id.hashCode() and 0xfff); val said = ArrayList<String>(); val ref = SoloReferee(r, "0123456789abcdef", "Prova", "starter", 140, l, { t }) { said.add(it) }; val led = RaceLedger(null, object : RaceLedger.Wallet { override fun cents() = 0L; override fun take(c: Long) = true; override fun give(c: Long) {}; override fun fine(c: Long) {} }) {}; val c = RaceClient("0123456789abcdef", led) { ref.hear(it) }; ref.begin(); c.gas()
            var n = 0; val was = l.map { it.state.copyOf() }; val me = r.grid[ref.slot]; fun hear() { for (q in said) c.hear(q); said.clear() }; hear(); val men = c.race!!.men; ck(men.map { it.slot }.toSet().size == r.seats) { "${r.id}: two on one place" }; ck(c.race!!.showAt > 0.0) { "no film" }
            while (t < 30_000.0 + r.par * 2000.0 && l.any { it.s < r.length }) { t += 50.0; ref.step(me[0], me[1], 0f); if (t == 9900.0) c.gas(); hear(); if (n++ % 4 != 0) continue
                for ((i, q) in l.withIndex()) { val p = q.state; if (q.s in -30f..r.length) { val m = w.room(p[0], p[1]); if (m < least) { least = m; where = "${r.id} ${p[0].toInt()},${p[1].toInt()} side ${"%.1f".format(q.side)} s ${q.s.toInt()} of ${r.length.toInt()} free ${r.freeAt(max(0f, q.s) % r.lap)}" } }; val jp = hypot(p[0] - was[i][0], p[1] - was[i][1]) - 0.2f * max(q.v, 4f); if (jp > jump) { jump = jp; jumpAt = "${r.id} ${q.s} of ${r.length} side ${q.side} v ${q.v}" }; p.copyInto(was[i])
                    if (q.v > 3f && q.s < r.length) for (j in 0 until i) { val o = l[j]; if (abs(o.s - q.s) < 5f && o.s < r.length) { val d = abs(o.side - q.side); if (d < close) { close = d; closeAt = "${r.id} ${q.s.toInt()}" } } } } }
            val home = c.race!!.men.filter { it.name != "Prova" }; ck(home.all { it.end > 0 }) { "${r.id}: ${home.filter { it.end == 0 }.map { "${it.name} ${it.done}/${r.total}" }}" }; say.add("${r.id} ${"%.2f".format(home.minOf { it.end } / 1000f / r.par)}-${"%.2f".format(home.maxOf { it.end } / 1000f / r.par)}") }
        ck(least > 0.9f) { "too near something: $least at $where" }; ck(jump < 1.5f) { "a jump of $jump m: $jumpAt" }; "time/par ${say.joinToString(", ")}; nearest thing ${"%.1f".format(least)} m ($where), side by side at least ${"%.1f".format(close)} m ($closeAt)"
    }
    test("races: the fee is taken once, the prize given once, whatever the link does; called off gives it back") {
        var cents = 100_000L; var saved: String? = null; val wal = object : RaceLedger.Wallet { override fun cents() = cents; override fun take(c: Long): Boolean { if (cents < c) return false; cents -= c; return true }; override fun give(c: Long) { cents += c }; override fun fine(c: Long) { cents = max(0L, cents - c) } }
        val r = routes.first { it.id == "giudecca" }; RaceRoute.all = routes; val fee = RacePrize.fee(r.par, r.hard, false);
        fun led() = RaceLedger(saved, wal) { saved = it }
        val said = ArrayList<String>(); val key = "00aa11bb22cc33dd"
        fun line(id: String, st: Int, out: String = "-", end: Int = 0) = "race\t$id\tgiudecca\t$fee\t0\t$st\t1000\t2\t0\t\t1\t1|Io|starter|140|1|0|0|0|0|$out|$end|0|${key.take(6)}\t2|Lui|topa|60|1|1|0|0|0|-|0|0|ffffff"
        var c = RaceClient(key, led()) { said.add(it) }; c.hello("laguna-1", "", "Io", "starter", 1.5f, 140); c.hear("hi\t2"); c.hear(line("a", 0)); ck(cents == 100_000L) { "a lobby costs nothing" }; repeat(3) { c.hear(line("a", 1)) }; ck(cents == 100_000L - fee) { "the fee, once: $cents" }
        // the phone dies, comes back, asks
        c = RaceClient(key, led()) { said.add(it) }; c.hello("laguna-1", "", "Io", "starter", 1.5f, 140); said.clear(); c.hear("hi\t1"); ck(!c.ready && c.old) { "an older server is no server for races" }; c.hear("hi\t2"); ck("ask\ta" in said) { "it asks what became of it" }; c.hear(line("a", 2)); ck(cents == 100_000L - fee) { "back in the same race: not paid again" }
        repeat(3) { c.hear("result\ta\t1\t50000\t0\t99000\t0") }; ck(cents == 100_000L - fee + 50_000L) { "the prize, once: $cents" }; ck(said.count { it == "got\ta" } == 3) { "it says so each time" }; c.hear(line("a", 1)); ck(cents == 100_000L - fee + 50_000L) { "not paid for again" }; ck(c.results.size == 1) { "told once" }
        c = RaceClient(key, led()) { said.add(it) }; c.hear("result\ta\t1\t50000\t0\t99000\t0"); ck(cents == 150_000L - fee) { "nor after starting the game again" }
        val before = cents; c.hear(line("b", 1)); c.hear("result\tb\t0\t0\t0\t0\t1"); c.hear("result\tb\t0\t0\t0\t0\t1"); ck(cents == before) { "called off: the fee back, once" }
        c.hear("result\tzz\t1\t999999\t0\t1\t0"); ck(cents == before) { "a prize for a race never entered is no prize" }; c.hear("result\tq-2\t0\t4000\t0\t0\t0"); ck(cents == before + 4000L) { "the officer's share" }
        cents = 10L; said.clear(); c.hear(line("d", 1)); ck(cents == 10L && "leave" in said && c.refused == "soldi") { "not enough money: out, nothing taken" }; c.hear(line("e", 0)); cents = 5L; c.hear("result\ta\t0\t0\t9000\t0\t0"); ck(cents == 5L) { "" }
        cents = 100_000L; c.hear(line("f", 1)); cents = 700L; c.hear("result\tf\t0\t0\t9000\t0\t0"); ck(cents == 0L) { "a fine never goes below nothing: $cents" }
        c.hear("race\tbroken"); c.hear("pos\tnobody\t1:2:3"); c.hear("whatever\t1"); c.hear("pass\tf\tx\ty"); "fee ${fee / 100} euro"
    }
    test("races: prizes grow with the difficulty, the place and the boats; a fee is worth it for the first three") {
        for (r in routes) { val f = r.quota; for (n in 1..r.seats) { for (p in 1 until n) ck(r.prize(f, p, n) >= r.prize(f, p + 1, n)) { "${r.id}: place $p of $n" }; ck(r.prize(f, 1, n) > r.prize(0, 1, n)) { "${r.id}: paying pays" }; if (n > 1) ck(r.prize(f, 1, n) > f) { "${r.id}: winning costs money" } }
            // what the fees bring in goes to the first three, not a cent more
            for (n in 1..8) { val pot = (1..n).sumOf { r.prize(f, it, n) - r.prize(0, it, n) }; ck(pot <= f * n) { "${r.id}: more than the pot, $pot of ${f * n}" } } }
        for (h in 1..4) ck(RacePrize.prize(100f, h + 1, false, 0, 1, 4) > RacePrize.prize(100f, h, false, 0, 1, 4)) { "harder pays more" }
        val hr = routes.filter { !it.night && it.champ == 0 }.map { RacePrize.prize(it.par, it.hard, false, 0, 1, 4) / 100f / (it.par + 60f) * 3600f }; "winning a free one: ${hr.min().toInt()} to ${hr.max().toInt()} euro an hour"
    }
    test("races: the traffic's ways keep off the course, and whoever is on it finds the way out") {
        RaceRoute.all = routes; RaceWater.courses = listOf(routes.first { it.id == "canalgrande" })
        try { val r = RaceWater.courses[0]; val m = r.point(r.lap * 0.5f, FloatArray(3)); ck(RaceWater.closed(m[0], m[1], 14f)) { "the Canal Grande isn't closed" }; ck(!RaceWater.allows(floatArrayOf(m[0] - 200f, m[1] - 200f, m[0] + 200f, m[1] + 200f))) { "across it is allowed" }; val n = RaceWater.allows(floatArrayOf(m[0], m[1], m[0] - sin(m[2]) * 60f, m[1] + cos(m[2]) * 60f)); ck(n) { "out of it isn't" }; ck(!RaceWater.allows(floatArrayOf(m[0], m[1], r.point(r.lap * 0.55f, FloatArray(3))[0], r.point(r.lap * 0.55f, FloatArray(3))[1]))) { "along it is" }
        } finally { RaceWater.courses = emptyList() }; ck(RaceWater.allows(floatArrayOf(0f, 0f, 100f, 0f))) { "no race, no rule" }; "ok"
    }
}
