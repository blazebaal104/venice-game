// The police job sailed on the real map by a stand-in for the player: the police boat with its own tuning (jobs.txt) and a
// core/Pilot at the wheel, following the suspect. Nobody teleports, nobody goes through anything.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.atan2
import kotlin.math.sqrt
import kotlin.math.pow
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

/** what one call came to */
class PoliceRunResult(val phase: Pursuit.Phase, val clock: Float, val total: Float, val eur: Float, val land: Int, val top: Float, val average: Float, val metres: Float, val stars: Int, val crashes: Int)

class PoliceBot(private val world: WorldMap, private val pts: List<CallPoint>) {
    val planner = RoutePlanner(world)
    fun fit(ax: Float, ay: Float, bx: Float, by: Float, beam: Float = 2.3f, air: Float = 1.9f) = planner.routeFit(ax, ay, bx, by, beam, air)
    /** [follow] false: the police never move. [level]: every ladder at it */
    fun play(call: PoliceCall, sx: Float, sy: Float, follow: Boolean = true, level: Int = 0, seed: Long = 1L, skill: Float = 1f): PoliceRunResult {
        val rule = JobRules.boats.getValue("polizia"); val me = Boat(sx, sy, 0f); me.topK = rule.topK(level); me.thrustK = rule.thrustK(level); me.turnK = rule.turn
        val at = Pursuit.place(world, sx, sy, java.util.Random(seed)) { a, b, c, d -> fit(a, b, c, d) } ?: throw Exception("no place for a call near $sx, $sy")
        val p = Pursuit(world, call, pts); p.gear = level; p.levels = level * 3; p.begin(at[0], at[1], at[2], at[3])
        val pilot = Pilot(world); var plan = 0f; val ev = ArrayList<Pursuit.Ev>(); val dt = 1f / 30f; var t = 0f; var eur = 0f; var stars = 0; var land = 0; var top = 0f; var sum = 0f; var n = 0; var metres = 0f; var wait = 0f; var crashes = 0; var tail = 0f
        while (t < 700f) {
            t += dt; ev.clear()
            p.want?.let { w -> p.route(fit(w[0], w[1], w[2], w[3])) }
            me.others = p.boxes(); pilot.extra = if (p.phase == Pursuit.Phase.FLEE && p.dist < 30f) emptyList() else me.others
            if (follow && p.auto == null) {
                plan -= dt
                val ahead = p.boat.surge * 0.5f; val gx = p.boat.x + cos(p.boat.heading) * ahead; val gy = p.boat.y + sin(p.boat.heading) * ahead
                if (plan <= 0f) {
                    plan = if (p.dist > 150f) 2.5f else 0.8f
                    pilot.follow(if (p.dist < 90f && Pilot.sees(world, me.x, me.y, gx, gy)) floatArrayOf(me.x, me.y, gx, gy) else fit(me.x, me.y, p.boat.x, p.boat.y) ?: floatArrayOf(me.x, me.y, gx, gy))
                }
                val want = when { p.phase >= Pursuit.Phase.YIELD -> if (p.dist < 16f) 0.6f else min(20f, p.dist * 0.4f); p.dist < 24f -> abs(p.boat.surge) + (p.dist - 14f) * 0.4f; else -> 60f * skill }
                pilot.drive(dt, me, want); for (k in 0 until 2) me.update(dt / 2, pilot.throttle, pilot.steer, world)
                if (me.impact > 5f) crashes++; me.impact = 0f
            }
            p.auto?.let { me.x = it.x; me.y = it.y; me.heading = it.h; me.surge = 0f }
            val ox = p.boat.x; val oy = p.boat.y
            p.update(dt, me.x, me.y, me.heading, me.surge, ev)
            val step = hypot(p.boat.x - ox, p.boat.y - oy); need(p.phase >= Pursuit.Phase.STOPPED || step < 3f) { "the suspect jumped $step m" }
            if (world.solid(p.boat.x, p.boat.y) > 0.6f) land++
            if (p.phase == Pursuit.Phase.FLEE) { top = max(top, p.boat.surge * 3.6f); sum += p.boat.surge * 3.6f; n++; metres += step }
            if (follow && p.canOrder) p.order(ev)
            if (p.canBoard(me.surge)) p.board(me.x, me.y, me.heading, me.surge, ev)
            if (p.phase == Pursuit.Phase.CHECK) { wait += dt; if (wait > 9f) p.decide(call.papers.right, ev) }
            for (e in ev) if (e is Pursuit.Ev.Paid) { eur = e.eur; stars = e.stars }
            if (p.phase == Pursuit.Phase.LOST) break
            if (p.phase == Pursuit.Phase.DONE) { tail += dt; if (tail > 3f) break }
        }
        return PoliceRunResult(p.phase, p.clock, t, eur, land, top, if (n > 0) sum / n else 0f, metres, stars, crashes)
    }
}

fun policeTests(assets: File, world: WorldMap, test: (String, () -> String) -> Unit) {
    fun setUp(): List<CallPoint> {
        JobRules.parse(File(assets, "jobs/jobs.txt").readText())
        return CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world)
    }
    fun call(kind: PoliceCall.Kind, skill: PoliceCall.Skill, flees: Boolean, from: Long = 1L): PoliceCall {
        for (s in from..from + 9000) { val c = PoliceCalls.next(s, 40, 110f, 2026, 12); if (c.kind == kind && c.skill == skill && c.flees == flees) return c }
        throw Exception("no such call: $kind $skill $flees")
    }
    test("police calls: every kind comes up, 90 to 130 km/h and never faster than your boat, the papers say what is wrong") {
        setUp(); val kinds = HashSet<PoliceCall.Kind>(); val skills = HashSet<PoliceCall.Skill>()
        for (lv in 0..5) for (s in 1L..300L) {
            val mine = JobRules.boats.getValue("polizia").topKmh(lv); val c = PoliceCalls.next(s, (s % 40).toInt(), mine, 2026, 12, night = true)
            kinds.add(c.kind); skills.add(c.skill)
            need(c.topKmh in 90f..130f && c.topKmh < mine) { "${c.topKmh} km/h against $mine" }
            need(BoatModels.byId(c.boat) != null && Helms.forBoat(c.boat, 0f) != null) { "${c.boat}: no such boat, or nobody can be seen driving it" }
            val p = c.papers; val F = Papers.Fault.values()
            need((p.hullPlate != p.bookPlate) == (F.first { it.name == "PLATE" } in p.faults)) { "the plates don't show it" }
            need((p.aboard > p.allowed) == (Papers.Fault.CROWD in p.faults) && (p.jackets < p.aboard) == (Papers.Fault.JACKETS in p.faults)) { "people and jackets don't show it" }
            need(!c.flees || p.right == Papers.Verdict.ARREST) { "ran, and gets off with a fine" }
        }
        need(kinds.size == PoliceCall.Kind.values().size && skills.size == 3) { "$kinds $skills" }
        need((1L..400L).none { PoliceCalls.next(it, 5, 110f, 2026, 12).kind == PoliceCall.Kind.LIGHTS }) { "no lights, by day" }
        "${kinds.size} kinds, 3 skills"
    }
    test("police boats: hundreds of different ones, each with paint and fittings its hull takes") {
        WorkshopCatalog.load { n -> File(assets, "workshop/$n").readText() }
        val seen = HashSet<String>(); val hulls = HashSet<String>()
        for (s in 1L..600L) { val c = PoliceCalls.next(s, 20, 110f, 2026, 12, night = true); seen.add(c.boat + c.fit.encode()); hulls.add(c.boat); need(PoliceCalls.next(s, 20, 110f, 2026, 12, night = true).fit.encode() == c.fit.encode()) { "the same call, another boat" } }
        need(seen.size > 560 && hulls.size >= 11) { "${seen.size} boats on ${hulls.size} hulls" }
        "${seen.size} different boats in 600 calls, on ${hulls.size} hulls"
    }
    test("police tow: the boat follows on its line, never over land, to the quay; pulled too hard the line parts") {
        val pts = setUp(); val bot = PoliceBot(world, pts); val o = StringBuilder()
        fun tow(seed: Long, fast: Boolean): Triple<Pursuit.Phase, Float, Int> {
            val c = (seed..seed + 4000).asSequence().map { PoliceCalls.next(it, 20, 110f, 2026, 12) }.first { it.kind == PoliceCall.Kind.TOW }
            val at = Pursuit.place(world, 233f, -441f, java.util.Random(seed)) { a, b, x, y -> bot.fit(a, b, x, y) }!!
            val p = Pursuit(world, c, pts); p.begin(at[0], at[1], at[2], at[3], Pursuit.towPlace(pts, at[0], at[1], java.util.Random(seed)) { a, b, x, y -> bot.fit(a, b, x, y) } ?: throw Exception("no quay to tow to")); val ev = ArrayList<Pursuit.Ev>(); val dt = 1f / 30f; var t = 0f; var eur = 0f; var snaps = 0
            var x = at[0] + 6f; var y = at[1]; var h = at[2]; var v = 0f; var path: FloatArray? = null; var seg = 0
            while (t < 420f && p.phase != Pursuit.Phase.DONE) {
                t += dt; ev.clear(); val q = p.tow!!
                if (p.canBoard(v)) p.board(x, y, h, v, ev)
                val a = p.auto
                if (a != null) { x = a.x; y = a.y; h = a.h; v = 0f }
                else if (p.phase == Pursuit.Phase.TOW) {
                    val r = path ?: (bot.fit(x, y, q.cx, q.cy) ?: throw Exception("no way to ${q.name}")).also { path = it; seg = 0 }
                    while (seg < r.size / 2 - 2 && hypot(r[seg * 2 + 2] - x, r[seg * 2 + 3] - y) < 5f) seg++
                    val d = hypot(q.cx - x, q.cy - y); v += ((if (d < 9f) 0f else if (fast) 14f else 6f) - v) * dt; h += Pilot.wrap(kotlin.math.atan2(r[seg * 2 + 3] - y, r[seg * 2 + 2] - x) - h) * min(1f, dt * 2f); x += cos(h) * v * dt; y += sin(h) * v * dt
                }
                val ox = p.boat.x; val oy = p.boat.y; p.update(dt, x, y, h, v, ev)
                need(hypot(p.boat.x - ox, p.boat.y - oy) < 1.2f) { "it jumped" }; need(world.solid(p.boat.x, p.boat.y) < 0.5f) { "over land" }
                for (e in ev) { if (e is Pursuit.Ev.Paid) eur = e.eur; if (e is Pursuit.Ev.Info && e.text == "CIMA SPEZZATA") snaps++ }
                if (snaps > 0 && fast) return Triple(p.phase, eur, snaps)
            }
            o.append(" ${c.boat} ${t.toInt()} s EUR ${eur.toInt()};"); return Triple(p.phase, eur, snaps)
        }
        for (s in listOf(1L, 900L, 2200L)) { val (ph, eur, n) = tow(s, false); need(ph == Pursuit.Phase.DONE && eur > 30f && n == 0) { "towed gently: $ph, EUR $eur, $n lines gone" } }
        need(tow(5L, true).third > 0) { "50 km/h and the line holds" }
        o.toString()
    }
    test("police scanner: comes down in four seconds, measures, reads the register, photographs a speeder once, says nothing it can't know") {
        val s = Telelaser; s.reset(); val ev = ArrayList<Telelaser.Ev>(); val dt = 1f / 60f
        fun run(sec: Float, q: Telelaser.Target?) { var k = 0f; while (k < sec) { s.update(dt, q, "18:42"); ev.addAll(s.events); s.events.clear(); k += dt } }
        fun boat(id: Int, kmh: Float, plate: String?, stolen: Boolean = false, dist: Float = 86f, seen: Boolean = true) = Telelaser.Target(id, "Barchino", "barchino", kmh, 11, "Canale principale", dist, seen, plate, 40, 5.8f, stolen, "02/12/2026", true, 0f)
        need(!s.shown) { "out before it is asked" }; s.press(); run(1.0f, null); need(s.deploy == 0f) { "moves before the button" }; run(1.3f, null); need(s.deploy == 1f && !s.ready) { "not down at 2.3 s" }; run(1.8f, null); need(s.ready && s.state == Telelaser.State.SEARCH) { "not ready at 4.1 s" }
        need(ev == listOf(Telelaser.Ev.BUTTON, Telelaser.Ev.MOTOR, Telelaser.Ev.LOCKED, Telelaser.Ev.READY)) { "$ev" }
        run(0.5f, boat(1, 28.4f, "LV 48293")); need(s.state == Telelaser.State.ACQUIRE && s.over == 0f) { "certain too soon" }; run(3f, boat(1, 28.4f, "LV 48293")); need(s.state == Telelaser.State.SPEEDING && s.shots.size == 1 && s.shots[0].plate == "LV 48293" && abs(s.reading(1f) - 28.4f) < 0.01f) { "speeder: ${s.state} ${s.shots.size}" }
        run(6f, boat(1, 28.4f, "LV 48293")); need(s.shots.size == 1) { "photographed twice" }; s.check(); run(2f, boat(1, 28.4f, "LV 48293")); need(s.verified) { "the check never ends" }
        run(4f, boat(2, 9f, "LV 10001")); need(s.state == Telelaser.State.CLEAN && !s.verified && s.shots.size == 1) { "clean: ${s.state}" }
        run(4f, boat(3, 9f, "LV 10002", true)); need(s.state == Telelaser.State.STOLEN && ev.count { it == Telelaser.Ev.ALARM } == 1) { "stolen: ${s.state}" }
        run(4f, boat(4, 9f, null, true)); need(s.state != Telelaser.State.STOLEN) { "knows it is stolen without its plate" }
        run(4f, boat(5, 40f, "LV 1", dist = 86f, seen = false)); need(s.held == 0f && s.shots.size == 2) { "measures through a wall" }; run(1.6f, null); need(s.state == Telelaser.State.SEARCH && s.target == null) { "holds on to nothing" }
        s.press(); run(1.5f, null); need(!s.shown) { "doesn't fold away" }
        // the way down: never through the ceiling, never in the driver's face, and at the end the glass looks at their eyes
        val m = FloatArray(12); val p = FloatArray(3); val e = Dashes.eyeOf(Helms.PILOTINA.seat); var near = 9f; fun far(a: FloatArray, b: FloatArray) = kotlin.math.hypot(kotlin.math.hypot(a[0] - b[0], a[1] - b[1]), a[2] - b[2])
        for (i in 0..50) { s.pose(true, m, i / 50f); for (u in listOf(-0.1f, 0.5f, 1.13f)) for (v in listOf(-0.1f, 0.5f, 1.14f)) { s.point(u, v, m, p); need(p[2] < 1.888f) { "through the ceiling at ${i / 50f}: ${p.toList()}" }; near = min(near, far(p, e)) } }
        need(near > 0.20f) { "$near m from the eyes" }; s.pose(true, m, 1f); s.point(0.5f, 0.5f, m, p); val d = far(p, e); val c = -(m[0] * (e[0] - p[0]) + m[1] * (e[1] - p[1]) + m[2] * (e[2] - p[2])) / d; need(c > 0.97f) { "looks past the driver: $c" }
        s.point(0.5f, 1.14f, m, p); need(p[2] > e[2] - 0.03f) { "hides the water ahead: its foot at ${p[2]}, the eyes at ${e[2]}" }
        val dd = Dashes.forHelm("polizia_pilotina", Helms.PILOTINA, 0f)!!; val bad = Dashes.problems(dd); need(bad.isEmpty()) { "$bad" }; s.reset(); "$near m from the face at the nearest, $d m deployed"
    }
    test("police scope: into the screen, a square eight times a second, one held for its lock, its file written, after it or let be, and the wheel again") {
        val s = Scope; val dt = 1f / 60f; val ev = ArrayList<Scope.Ev>(); var ang = 0.30f; var plain = false; var seen = true; var there = true; val asp = 20f / 9f
        fun run(sec: Float, back: Boolean = true) { var k = 0f; while (k < sec) { s.update(dt, 0f, if (there) listOf(Scope.Seen(7, ang, -0.03f, 70f, 6f, seen, plain)) else emptyList(), asp, back); ev.addAll(s.events); s.events.clear(); k += dt } }
        s.abort(); need(!s.active) { "on by itself" }; s.begin(0f); need(s.active && !s.outside && !s.driving) { "outside at once" }; run(0.4f); need(s.lean in 0.2f..0.8f) { "the way in: ${s.lean}" }; run(0.7f); need(s.step == Scope.Step.SEEK && s.lean == 1f) { "${s.step}" }
        run(2f); need(s.step == Scope.Step.SEEK && s.id == -1) { "takes a boat out of its sight" }
        // the finger brings the sight on it; a gondola isn't taken, nor a boat behind a house
        fun onto() { var n = 0; while (s.step == Scope.Step.SEEK && n++ < 200) { s.drag(if (s.wrap(ang - s.yaw) > 0f) -0.02f else 0.02f, 0f); run(dt) } }
        plain = true; for (i in 0..20) { s.drag(-0.017f, 0f); run(dt * 3) }; need(s.step == Scope.Step.SEEK && abs(s.yaw - 0.30f) < 0.1f) { "takes a gondola: ${s.step} at ${s.yaw}" }; plain = false; seen = false; run(0.5f); need(s.step == Scope.Step.SEEK) { "through a wall" }; seen = true
        onto(); need(s.step == Scope.Step.LOCK && s.id == 7) { "${s.step} looking ${s.yaw}" }; run(1f); need(s.step == Scope.Step.LOCK && s.hold in 0.3f..0.6f) { "in no time" }
        // it follows it, and comes closer
        var k = 0; while (s.step == Scope.Step.LOCK && k++ < 200) { ang += 0.05f * dt; run(dt) }; need(s.step == Scope.Step.SCAN && s.fov < Scope.WIDE * 0.5f) { "${s.step}, ${s.fov} deg" }
        s.lines = 8; s.stolen = true; val end = Scope.verdictAt(8); need(end in 4.5f..7.5f) { "a file of $end s" }; k = 0; while (s.step == Scope.Step.SCAN && k++ < 900) { ang += 0.05f * dt; run(dt) }
        val half = kotlin.math.atan(kotlin.math.tan(s.fov * 0.0087266f) * asp); val at = kotlin.math.tan(s.wrap(s.yaw - ang)) / kotlin.math.tan(half); need(at in -0.55f..-0.25f) { "the boat stands at $at of the half width: under its file" }
        need(s.step == Scope.Step.FILE && ev.count { it == Scope.Ev.LINE } == 8 && Scope.Ev.ALARM in ev && Scope.Ev.OK !in ev) { "$ev" }; val f0 = s.file; run(1f); need(s.file > f0 + 0.9f) { "the file stands still" }
        // let be: it isn't taken again at once
        s.letGo = true; run(1.2f); need(s.step == Scope.Step.SEEK && s.id == -1) { "${s.step}" }; run(4f); onto(); run(12f); need(s.step == Scope.Step.FILE) { "${s.step}" }
        // after it: out of the picture, the hand on three switches, the boat already moving, the wheel
        ev.clear(); s.out(true); need(!s.outside && s.pursue) { "still outside" }; run(0.5f, false); need(s.lean in 0.05f..0.95f && !s.driving) { "${s.lean}" }; run(2f, false); need(s.step == Scope.Step.FOLD && s.driving && s.glance > 0.5f) { "${s.step}" }; run(2.4f, false); need(s.step == Scope.Step.GRIP && s.driving) { "lets go of the wheel's work: ${s.step}" }; run(0.1f, true); need(s.step == Scope.Step.NONE || s.t < Scope.GRIP_S) { "${s.step}" }; run(1f); need(!s.active && !s.driving) { "never gives the wheel back" }
        need(ev == listOf(Scope.Ev.OUT, Scope.Ev.FOLD, Scope.Ev.SWITCH, Scope.Ev.SWITCH, Scope.Ev.SWITCH, Scope.Ev.DONE)) { "$ev" }
        // only out: nothing driven; a boat lost while it is being taken is let go
        s.begin(0f); run(1.2f); s.out(false); run(1.3f); need(!s.driving) { "drives by itself" }; run(3.5f); need(!s.active) { "${s.step}" }; s.begin(ang); run(1.4f); need(s.step == Scope.Step.LOCK) { "${s.step}" }; there = false; run(1.5f); need(s.step == Scope.Step.SEEK) { "holds on to nothing" }; s.abort()
        // the switches: within the left arm's reach of the seat, on this side of the windscreen, clear of the wheel
        val h = Helms.PILOTINA; for (q in Scope.SWITCHES) { val r = kotlin.math.hypot(kotlin.math.hypot(q[0] - h.seat[0] - 0.17f, q[1] - h.seat[1] - 0.20f), q[2] - h.seat[2] - 0.46f); need(r < 0.72f && q[1] > h.wheel!![1] + 0.25f) { "out of reach: $r m" } }
        // every boat has a solid, whole and in its paint
        var few = 9999; var many = 0; for (f in File(assets, "boats/parts").listFiles()!!.filter { it.name.startsWith("hull_") && !it.name.contains("_lod") }) { val w = Scope.facets(f.inputStream().use { FleetBake.readMesh(it) }, STRIDE, null); few = min(few, w.size / 13); many = max(many, w.size / 13); need(w.all { it.isFinite() }) { f.name }
            val xy = FloatArray(6600); val c = IntArray(3300); val net = FloatArray(13200); val a = Scope.solid(w, 1f, 0.28f, 1f, 620f, 210f, xy, c, net); need(a[0] == w.size / 13 && Scope.solid(w, 1f, 0.28f, 0f, 620f, 210f, xy, c, net)[0] == 0) { "${f.name}: ${a.toList()} of ${w.size / 13}" }; Scope.solid(w, 1f, 0.28f, 1f, 620f, 210f, xy, c, net); need((0 until a[0] * 3).all { xy[it * 2] in 0f..620f && xy[it * 2 + 1] in -8f..218f }) { "${f.name} runs off its picture" } }
        need(few > 60) { "a boat of $few facets" }; "the file is complete ${"%.1f".format(end)} s after the lock; $few to $many facets a boat"
    }
    test("police boarding: the decks of the traffic can be walked, you get to the wheel without going through anybody, and back") {
        val v = BoatCatalog(File(assets, "boats/catalog.txt").readLines()).variants.filter { it.base != "gondola" }.distinctBy { it.model }; var ok = 0; val no = ArrayList<String>(); var ms = 0L
        for (q in v) {
            val f = File(assets, "boats/parts/hull_${q.model}.mesh"); if (!f.isFile) continue; val m = f.inputStream().use { FleetBake.readMesh(it) }; val t0 = System.nanoTime(); val d = Decks(m, STRIDE); ms = max(ms, (System.nanoTime() - t0) / 1000000L)
            val at = floatArrayOf(-q.len * 0.22f, 0f); var w: List<FloatArray>? = null; for (more in floatArrayOf(0f, 0.6f, 1.3f)) { w = d.way(1f, -2.6f - more, -1.2f + more, at[0], at[1], 0.85f, listOf(at)); if (w != null) break }
            if (w == null) { no.add(q.model); continue }; ok++; val e = w.last(); need(w.all { p -> p.all { it.isFinite() } && kotlin.math.hypot(p[0] - at[0], p[1] - at[1]) > 0.40f }) { "${q.model}: through the driver" }; for (i in 1 until w.size) need(abs(w[i][2] - w[i - 1][2]) < (if (i == 1) 1.0f else 0.75f)) { "${q.model}: a jump of ${w[i][2] - w[i - 1][2]} m" }
            // there and back, at a person's pace, never a leap
            val b = Boarding(); b.reset(-1.95f, 0.66f, 0.36f, 1.57f); b.walk(Boarding.Place.DRIVER, w); var t = 0f; var x = b.x; var y = b.y; while (b.walking && t < 30f) { b.update(1f / 30f, at[0], at[1]); t += 1f / 30f; need(kotlin.math.hypot(b.x - x, b.y - y) < 0.05f) { "leaps" }; x = b.x; y = b.y }
            need(!b.walking && b.over && kotlin.math.hypot(b.x - e[0], b.y - e[1]) < 0.01f && t < 14f) { "${q.model}: $t s on the way" }; b.walk(Boarding.Place.OWN, w.reversed()); t = 0f; while (b.over && t < 30f) { b.update(1f / 30f, Float.NaN, Float.NaN); t += 1f / 30f }; need(!b.over) { "never back" }
        }
        need(ok >= (ok + no.size) * 7 / 10) { "only $ok, not $no" }; need(ms < 900) { "$ms ms for one deck" }; "$ok hulls walked, not ${no.size} ($no), $ms ms the slowest"
    }
    test("police instinct: it speaks in the talk, says what to do, is right about the guilty and sometimes wrong about the frightened, and can be followed or not") {
        PatrolLines.parse(File(assets, "jobs/police_lines.txt").readText()); var stops = 0; var said = 0; var hit = 0; var miss = 0; var silent = 0; var good = 0; var bad = 0
        for (s in 1L..400L) {
            val c = Citizens.of(s * 7919L, 40, 5.8f, 2026, 12, false); val k = PatrolCheck(c, 2026, 12); val g = Instinct(k, c.seed); k.open(); var t = 0f; stops++
            while (t < 90f) { k.update(0.1f); g.update(0.1f); t += 0.1f; if (k.ask != null) { k.answer(0); continue }; if (k.doing == null) { val w = g.now; if (w != null) { val a = g.follow()!!; need(k.start(a)) { "asks for what can't be done: $a" } } else if (t > 4f && (t * 10).toInt() % 60 == 0) k.start(if (PatrolCheck.Act.WHERE !in k.done) PatrolCheck.Act.WHERE else if (PatrolCheck.Act.DOCUMENTS !in k.done) PatrolCheck.Act.DOCUMENTS else PatrolCheck.Act.WHOSE) } }
            val l = g.thoughts; said += l.size; if (l.isEmpty()) silent++; need(l.size <= 10 && l.map { it.text }.distinct().size == l.size) { "says it twice: ${l.map { it.text }}" }; need(l.all { k.log[it.index].who == Instinct.WHO && k.log[it.index].text == it.text }) { "out of its place in the talk" }
            for (w in l) if (w.about != null) { hit++; need(w.about in c.troubles) { "accuses of ${w.about} somebody who hasn't" } } else if (w.act == PatrolCheck.Act.SEARCH) miss++
            if (c.worst >= 3) { if (l.any { it.about != null && it.about.weight >= 2 }) good++ else bad++ }
        }
        need(silent < stops / 10 && miss > 5 && good > bad * 2) { "silent $silent, wrong $miss, serious ones felt $good missed $bad" }
        val k = PatrolCheck(Citizens.of(3L, 40, 5.8f, 2026, 12, false), 2026, 12); val g = Instinct(k, 3L); k.open(); var t = 0f; while (g.now == null && t < 200f) { g.update(0.1f); k.update(0.1f); t += 0.1f; if (k.doing == null && t > 10f) PatrolCheck.Act.values().firstOrNull { k.can(it) }?.let { k.start(it) } }; if (g.now != null) { g.drop(); need(g.now == null) { "keeps asking" } }
        "$stops stops, $said thoughts, $hit on something real, $miss false alarms, the serious ones felt $good of ${good + bad}"
    }
    test("police swim: over the side, up again, round to the stern, out and back on the aft deck, without going through a hull or jumping") {
        com.blazebaal.venice.core.Mocap.load(File(assets, "jobs/police/mocap.bin").inputStream()); for (n in listOf("w_fall", "w_tread", "w_swim", "w_edge", "w_climb")) check(com.blazebaal.venice.core.Mocap.clip(n) != null) { "no $n" }
        val s = Swim(); val act = Act(); val l = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0f, Grip.Kind.FLAT); val r = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0f, Grip.Kind.FLAT); val dt = 1f / 60f; val say = StringBuilder()
        for (side in floatArrayOf(1f, -1f)) for (len in floatArrayOf(5.5f, 7.5f, 11f)) {
            val hulls = listOf(floatArrayOf(0.1f, 0f, 4.55f, 1.25f), floatArrayOf(0f, side * 2.6f, len / 2, 1.0f)); val free: (Float, Float) -> Boolean = { x, y -> Swim.clear(x, y, hulls) }
            s.fall(0f, side * 3.1f, 0.4f, side * 1.5708f, side, 0.2f); act.x = 0f; act.y = side * 3.1f; var t = 0f; val seen = HashSet<Swim.Ev>(); var px = s.x; var py = s.y; var ph = s.hips; var tag = s.step
            while (s.active && t < 90f) {
                val out = side * 5.2f; val back = -len / 2 - 1.4f
                val g = if (s.x > min(back, -5.2f) + 0.4f && abs(s.y) > 3.2f) floatArrayOf(min(back, -5.4f), out) else if (abs(s.y) > 0.5f) floatArrayOf(min(back, -5.4f), 0f) else floatArrayOf(-4.9f, 0f)
                val e = Pilot.wrap(atan2(g[1] - s.y, g[0] - s.x) - s.yaw); s.update(dt, e * 1.7f, abs(e) < 1.2f, free); if (s.near) s.grab(); s.climb(); seen.addAll(s.events); s.events.clear(); if (!s.active) break
                s.pose(act, l, r); val v = sqrt((s.x - px).pow(2) + (s.y - py).pow(2) + (s.hips - ph).pow(2)) / dt
                need(v < 6f) { "${s.step} (from $tag) at ${s.x} ${s.y} ${s.hips}: $v m/s" }; need(!s.x.isNaN() && !act.z.isNaN()) { "lost at ${s.step}" }
                if (s.step == Swim.Step.WATER) need(free(s.x, s.y) || free(px, py).not()) { "swims into a hull at ${s.x} ${s.y}" }
                if (s.step == Swim.Step.WATER) need(s.hips in -0.75f..0.1f) { "hips at ${s.hips} in the water" }
                px = s.x; py = s.y; ph = s.hips; tag = s.step; t += dt
            }
            need(!s.active) { "still ${s.step} at ${s.x} ${s.y} after $t s (len $len side $side)" }; need(seen.containsAll(listOf(Swim.Ev.SPLASH, Swim.Ev.STROKE, Swim.Ev.GRAB, Swim.Ev.OUT, Swim.Ev.DONE))) { "only $seen" }
            need(abs(px - Swim.HOME) < 0.1f && abs(py - side * 0.6f) < 0.1f && abs(ph - Swim.HIP - Boarding.SOLE) < 0.06f) { "ends at $px $py ${ph - Swim.HIP}" }; say.append(" %.0f".format(t)) }
        // who pushes: seldom, never somebody friendly, once at most
        var shoves = 0; var slips = 0; val n = 4000; for (i in 0 until n) { val c = Citizens.of(i.toLong(), 40, 6f, 2026, 12, false); val o = Overboard(c, if (i % 2 == 0) 1f else 0f, i.toLong()); var k = 0; var q = 0f; while (q < 40f) { val w = o.due(0.1f, 1f - q / 30f, false); if (w != null) { k++; if (w == Overboard.Why.SHOVE) { shoves++; need(c.mood != Citizen.Mood.FRIENDLY && !c.minor) { "$c pushes" } } else { slips++; need(i % 2 == 0) { "slips on a dry deck" } } }; q += 0.1f }; need(k <= 1) { "$k times in one stop" } }
        need(shoves in n / 25..n / 4 && slips in n / 50..n / 12) { "$shoves pushed, $slips slipped of $n who lost all patience" }
        for ((w, h, d) in listOf(Triple(2340f, 1080f, 2.8f), Triple(1280f, 720f, 2f), Triple(2560f, 1600f, 2f))) { val b = SwimBoxes(HudSafe.Layout(w, h, d, emptyList())); for (q in listOf(b.sign, b.pull, b.out)) need(q[0] >= 0f && q[1] >= 0f && q[2] <= w && q[3] <= h) { "off the screen: ${q.toList()}" }; need(b.out[2] < b.pull[0] && b.sign[3] < b.out[1]) { "one over the other" } }
        "back aboard in$say s; of $n out of patience $shoves pushed you, $slips slips"
    }
    test("police custody: turned round, two clicks, you over the rail first, then they, and down on the bench, whatever the boat") {
        val mine = Decks(File(assets, "boats/police/launch_1.mesh").inputStream().use { FleetBake.readMesh(it) }, STRIDE); val dt = 1f / 60f; val say = StringBuilder(); var n = 0
        for (h in listOf("barchino", "topa", "mototopo", "cruiser", "gommone_45", "barge", "bowrider_60")) for (side in floatArrayOf(1f, -1f)) {
            val f = File(assets, "boats/parts/hull_$h.mesh"); if (!f.isFile) continue; val d = Decks(f.inputStream().use { FleetBake.readMesh(it) }, STRIDE); val off = side * (1.5f + d.box[3]); val who = floatArrayOf(d.box[0] - 0.8f, 0f); val z = d.height(who[0], who[1]); if (z.isNaN()) continue
            val w = d.way(-side, -2.6f, -1.2f, who[0], who[1], 0.85f, listOf(who)) ?: continue; val b = Boarding(); b.reset(-1.95f, side * 0.66f, Boarding.SOLE, side * 1.5708f); b.visit(Boarding.Place.DRIVER, w.map { floatArrayOf(it[0], it[1] + off, it[2]) }, side, mine); var t = 0f; while (b.walking && t < 40f) { b.update(dt, who[0], off); t += dt }
            val c = Custody(b, side, who[0], off, z, atan2(b.y - off, b.x - who[0])); t = 0f; var clicks = 0; var px = c.him.x; var py = c.him.y; val a = Act(); var near = 9f
            while (c.step != Custody.Step.DONE && t < 70f) { c.update(dt); b.update(dt, c.him.x, c.him.y); clicks += c.events.count { it == Custody.Ev.CLICK }; c.events.clear(); c.pose(a, null); c.hands(a); val v = kotlin.math.hypot(c.him.x - px, c.him.y - py) / dt; need(v < 2.6f) { "$h: they move at $v m/s in ${c.step}" }; if (t > 0.2f) near = min(near, kotlin.math.hypot(c.him.x - b.x, c.him.y - b.y)); px = c.him.x; py = c.him.y; t += dt }
            need(clicks == 2 && t < 45f) { "$h side $side: $clicks clicks, ${c.step} after $t s" }; need(near > 0.38f) { "$h: through each other, $near m" }; need(a.body == Act.Body.SIT && abs(c.him.x - Custody.STOP) < 0.1f && abs(c.him.z - Boarding.SOLE) < 0.02f && !b.over) { "$h: ends at ${c.him.x} ${c.him.y} ${c.him.z}" }; n++; say.append(" $h %.0f".format(t)) }
        need(n >= 8) { "only $n boats" }; need(PoliceKit.cuffs().all { it.isFinite() }) { "cuffs" }; "$n arrests, s:$say"
    }
    test("police handle: papers, breath tester and cowling go from hand to hand, nothing jumps, everything ends where it began") {
        val dt = 1f / 60f; val b = Boarding(); val ob = File(assets, "dealer/outboard.mesh").inputStream().use { FleetBake.readMesh(it) }; val (low, top) = Handle.split(ob, STRIDE); need(low.size + top.size == ob.size && low.size > ob.size / 5 && top.size > ob.size / 8) { "the outboard doesn't come apart: ${low.size} ${top.size}" }
        for (m in listOf(PoliceKit.tester(), PoliceKit.digits(0.87f, true), PoliceKit.digits(0f, false), PoliceKit.engine(true), PoliceKit.engine(false))) need(m.isNotEmpty() && m.size % (3 * STRIDE) == 0 && m.all { it.isFinite() }) { "a mesh" }
        var i = 0; while (i < 3000) { val e = PoliceKit.engine(true); for (k in 0 until e.size / STRIDE) need(e[k * STRIDE] in -0.80f..-0.08f && abs(e[k * STRIDE + 1]) < 0.24f && e[k * STRIDE + 2] in 0.38f..0.80f) { "the engine sticks out of its cowling at ${e[k * STRIDE]} ${e[k * STRIDE + 1]} ${e[k * STRIDE + 2]}" }; i = 3000 }
        for (a in listOf(PatrolCheck.Act.DOCUMENTS, PatrolCheck.Act.BREATH, PatrolCheck.Act.ENGINE)) {
            val h = Handle(); b.reset(0f, 0f, 0.1f, 0f); if (a == PatrolCheck.Act.ENGINE) h.engine(0.9f, 0f, 0.4f, 3.1416f, 0.72f, 0.2f, 0.9f, -0.2f); val act = Act(); var t = 0f; var p: FloatArray? = null; var g: FloatArray? = null; val seen = HashSet<Handle.Where>(); var off = 0
            while (t < a.takes + 4f) { h.update(dt, if (t < a.takes) a else null, t, 0.87f); b.pose(act, null, Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0f)); h.yours(act, b, 0.9f, 0f, 0.1f); seen.add(h.papers); seen.add(h.tester); val c = h.cowl?.copyOf(); if (c != null) { off++; p?.let { q -> val v = sqrt((c[0] - q[0]).pow(2) + (c[1] - q[1]).pow(2) + (c[2] - q[2]).pow(2)) / dt; need(v < 3.2f) { "the cowling at $v m/s, $t s" } } }; p = c
                val r = act.right?.p?.copyOf(); if (r != null) { need(r.all { it.isFinite() }) { "$a: a hand nowhere" }; g?.let { q -> val v = sqrt((r[0] - q[0]).pow(2) + (r[1] - q[1]).pow(2) + (r[2] - q[2]).pow(2)); need(v < 0.12f || a == PatrolCheck.Act.ENGINE) { "$a: the hand jumps $v m at $t" } } }; g = r; t += dt }
            need(!h.busy && h.papers == Handle.Where.NONE && h.tester == Handle.Where.NONE && h.cowl == null) { "$a isn't over" }; need(if (a == PatrolCheck.Act.ENGINE) off > 200 else seen.size == 3) { "$a: $seen $off" } }
        // how many of the traffic's outboards you can really open
        var ok = 0; var n = 0; for (q in BoatCatalog(File(assets, "boats/catalog.txt").readLines()).variants.distinctBy { it.model }) { val f = File(assets, "boats/parts/hull_${q.model}.mesh"); if (!f.isFile || q.base == "gondola") continue; val m = f.inputStream().use { FleetBake.readMesh(it) }; val d = Decks(m, STRIDE); val at = floatArrayOf(d.box[0] - q.len * 0.1f, 0f); var lo = 9f; for (k in 0 until m.size / STRIDE) lo = min(lo, m[k * STRIDE])
            val w = d.way(1f, -2.6f, -1.2f, lo - 0.24f, 0f, 0.62f, listOf(at)) ?: continue; n++; val e = w.last(); b.reset(e[0], e[1], e[2], 3.14f)
            var z = 0.3f; for (k in 0 until m.size / STRIDE) if (m[k * STRIDE] < lo + 0.15f && abs(m[k * STRIDE + 1]) < 0.3f) z = max(z, m[k * STRIDE + 2]); if (Handle.within(b, lo + 0.02f, 0f, min(z, 1.1f), 0f, 0.8f) && Handle.beside(b, lo - 0.25f, 0f) { x, y -> d.height(x, y) } != null) ok++ else if (System.getenv("SAY") != null) println("${q.model} at ${e.toList()} transom $lo $z beside ${Handle.beside(b, lo - 0.25f, 0f) { x, y -> d.height(x, y) }?.toList()}") }
        "$ok of $n sterns let you at the engine"
    }
    test("police door: off the seat, through an open door to the rail and back to the wheel, without a jump, whoever it is") {
        val o = StringBuilder(); for ((who, side) in listOf("mhp_bruce" to 1f, "mhp_ada" to -1f)) {
            File(assets, "jobs/walk.bin").inputStream().use { Mocap.load(it) }; val body = BodyPose(BodyRig.read(File(assets, "characters/$who.chr").inputStream(), null)); val w = HelmWalk(); val a = Act(); val dt = 1f / 60f; var t = 0f; var out = 0f; var rail = 0f; val seen = ArrayList<HelmWalk.Step>(); var px = 0f; var py = 0f; var shut = 0; var arm = 0f; val chest = FloatArray(3)
            a.body = Act.Body.SIT; a.x = HelmWalk.SEAT[0]; a.y = HelmWalk.SEAT[1]; a.z = HelmWalk.SEAT[2]; a.seat = a.z - HelmWalk.SOLE; for (i in 0..60) body.update(a, dt, 1f); w.tall = body.headUp; w.out(side); px = body.x; py = body.y
            while (t < 25f && w.away) {
                if (seen.lastOrNull() != w.step) seen.add(w.step); if (w.step == HelmWalk.Step.RAIL) { if (out == 0f) out = t; rail += dt; if (rail > 0.5f) w.home(body.x, body.y, body.yaw) }
                w.update(dt, a); if (!w.away) break; body.update(a, dt, 1f); if (w.sound == 2) shut++; w.sound = 0
                val v = kotlin.math.hypot(body.x - px, body.y - py) / dt; need(v < 1.9f) { "$who slides at $v m/s at $t" }
                if ((px + 0.77f) * (body.x + 0.77f) <= 0f) need(w.door > 0.9f && body.y in 0.30f..0.50f) { "$who goes through the door at $t: open ${w.door}, y ${body.y}" }
                if (w.step == HelmWalk.Step.THROUGH && body.x < -1.2f) { body.hands[0].copyInto(chest); arm = max(arm, abs((chest[0] - body.x) * cos(body.yaw) + (chest[1] - body.y) * sin(body.yaw))) }
                px = body.x; py = body.y; t += dt }
            need(seen == HelmWalk.Step.values().drop(1)) { "$who: $seen" }; need(out in 5f..HelmWalk.OUT_S + 0.1f && t < 15f && shut == 2) { "$who: out in $out s, $t in all, shut $shut times" }; need(arm > 0.12f) { "$who walks without moving the arms ($arm m)" }
            o.append("$who out ${"%.1f".format(out)} s, all ${"%.1f".format(t)} s, arm ${"%.2f".format(arm)} m; ") }; o.toString()
    }
    test("police hud: the buttons, the card and the papers fit every screen and cover nothing of the hud's") {
        var n = 0
        for ((w, h, d) in listOf(Triple(2340f, 1080f, 3f), Triple(2400f, 1080f, 2.625f), Triple(1600f, 720f, 2f), Triple(1480f, 720f, 2f), Triple(3120f, 1440f, 3.5f), Triple(1280f, 720f, 2f))) for (cut in listOf(emptyList(), listOf(floatArrayOf(0f, h * 0.45f, 90f, h * 0.55f)))) {
            for (aside in floatArrayOf(0f, 104f)) { PoliceBoxes.aside = aside; val lay = HudSafe.Layout(w, h, d, cut); val b = PoliceBoxes(lay); val banner = lay.banner(true, true, true).box
            val mine = mapOf("scan" to b.scan, "main" to b.main, "end" to b.end, "siren" to b.siren, "lamp" to b.lamp, "escape" to b.escape(banner[3]), "offer" to b.offer(banner[3]), "radio" to b.radio(banner[3])); val hud = lay.boxes(true) + ("banner" to banner)
            for ((k, q) in mine) { need(q[2] - q[0] > (if (k == "scan" || k == "siren" || k == "lamp") 44 else 60) * d && q[3] - q[1] > 15 * d && q[0] >= 0f && q[2] <= w && q[3] <= h) { "$k is ${q.toList()} on $w x $h" }; for ((o, z) in hud) if (!((k == "offer" || k == "radio") && (o == "fuel" || o == "cans" /* (a service boat shows none) */ || o == "damage" && aside == 0f))) need(!HudSafe.overlaps(q, z)) { "$k covers $o on $w x $h (${w / d} x ${h / d} dp)" }; n++ }
            // the notices: under the map, over the steering, the short line under the card, all of it in the left third
            b.slot.let { z -> need(z[2] < w * (if (w / d < 700f) 0.57f else 0.49f) && z[3] - z[1] >= 118 * d && b.offer(0f)[3] + 24 * d <= z[3] + 1f) { "the notices' place ${z.toList()} on $w x $h" } }; need(!HudSafe.overlaps(b.talk, b.scan) && !HudSafe.overlaps(b.talk, banner)) { "PARLA on another, $w x $h" }
            need(!HudSafe.overlaps(b.scan, b.siren) && !HudSafe.overlaps(b.scan, b.lamp) && !HudSafe.overlaps(b.scan, b.radio(banner[3]))) { "the scanner's button on another, $w x $h" }
            val sb = StopBoxes(lay); need(sb.act[0] - sb.talk[2] > w * 0.16f && sb.talk[0] >= 0f && sb.act[2] <= w && sb.act[2] - sb.act[0] > 240 * d) { "no room for the person between the talk and the choices: ${sb.talk.toList()} ${sb.act.toList()} on $w x $h" }
            // out of the way ahead: the three keys in the corner on the right, over the throttle's column
            for ((k, q) in listOf("scan" to b.scan, "siren" to b.siren, "lamp" to b.lamp)) need(q[0] >= lay.w - lay.margin - 164 * d && q[3] <= h * 0.42f && q[3] - q[1] >= 32 * d) { "$k in the picture on $w x $h: ${q.toList()}" }
            for ((k, q) in listOf("scan" to b.scan, "siren" to b.siren, "lamp" to b.lamp, "main" to b.main)) need(q[0] > w * 0.515f) { "$k in the middle of $w x $h: ${q[0] / w}" }
            val z = ScopeBoxes(lay); val y = listOf(z.file, z.pursue, z.leave, z.exit); for (i in y.indices) { need(y[i][0] >= 0f && y[i][2] <= w && y[i][1] >= 0f && y[i][3] <= h && y[i][3] - y[i][1] >= 40 * d) { "scope box $i ${y[i].toList()} on $w x $h" }; for (j in 0 until i) need(!HudSafe.overlaps(y[i], y[j])) { "scope boxes $i and $j, $w x $h" }; for (q in cut) need(!HudSafe.overlaps(y[i], q)) { "scope box $i in the camera's hole" } }; need(z.file[0] > w * 0.55f && !HudSafe.overlaps(z.archive, z.exit)) { "the file covers the boat" }
            for (k in listOf("siren", "lamp")) need(!HudSafe.overlaps(mine.getValue(k), b.main)) { "$k on the main button" }
            need(!HudSafe.overlaps(b.siren, b.lamp) && b.offer(banner[3])[3] <= h) { "the card runs off" } }; PoliceBoxes.aside = 0f
        }
        "$n boxes"
    }
    /** the pontoons and the bridges where the game has them, for the length of [f] */
    fun <T> built(f: () -> T): T {
        val a = Obstacles.stops; val b = Obstacles.bridges; val c = Obstacles.landmarkBridges
        try {
            Obstacles.stops = StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).boxes
            fun mesh(dir: String, name: String) = File(assets, "$dir/$name.mesh").takeIf { it.isFile }?.inputStream()?.let { FleetBake.readMesh(it) }
            Obstacles.bridges = FleetBake.bridgeBlocks(File(assets, "bridges/bridges.txt").readLines(), { mesh("bridges", it) }, world)
            return f()
        } finally { Obstacles.stops = a; Obstacles.bridges = b; Obstacles.landmarkBridges = c }
    }
    test("police chase: a stock boat catches them by real driving, nobody crosses land, left alone they get away, the skill shows, the pay is the taxi's") {
        val pts = setUp(); val bot = PoliceBot(world, pts); val o = StringBuilder(); val t = HashMap<PoliceCall.Skill, ArrayList<Float>>(); var caught = 0; var all = 0; var eur = 0f; var secs = 0f
        val base = JobRules.start("polizia", pts, 0f, 0f)!!
        built {
            val from = listOf(floatArrayOf(-330f, 380f), floatArrayOf(233f, -441f), floatArrayOf(1100f, 1500f), floatArrayOf(base.x, base.y))
            for (sk in PoliceCall.Skill.values()) for ((i, at) in from.withIndex()) {
                val c = call(listOf(PoliceCall.Kind.RUNAWAY, PoliceCall.Kind.STOLEN, PoliceCall.Kind.SMUGGLE, PoliceCall.Kind.SPEED)[i], sk, true, 1L + i * 50)
                val r = bot.play(c, at[0], at[1], seed = 3L + i); all++
                o.append("\n        ${sk.name} ${c.kind} ${c.boat} ${c.topKmh.toInt()}: ${r.phase} chase ${r.clock.toInt()} s ${r.metres.toInt()} m, top ${r.top.toInt()} mean ${r.average.toInt()} km/h, all ${r.total.toInt()} s, EUR ${r.eur.toInt()}, police crashes ${r.crashes}")
                need(r.land == 0) { "the suspect was on land for ${r.land} steps$o" }
                if (r.phase == Pursuit.Phase.DONE) { caught++; t.getOrPut(sk) { ArrayList() }.add(r.clock); need(r.clock >= sk.least * 0.98f) { "over too soon: ${r.clock} s$o" } }
                need(r.metres < 1f || r.average > 55f) { "it crawls$o" }
                eur += r.eur; secs += r.total + 18f        // the card on the screen, and the wait for the next call
            }
            for (k in listOf(PoliceCall.Kind.PAPERS, PoliceCall.Kind.SPEED)) {
                val r = bot.play(call(k, PoliceCall.Skill.EXPERT, false), 233f, -441f, seed = 8L); eur += r.eur; secs += r.total + 18f
                o.append("\n        $k that stops: ${r.phase} all ${r.total.toInt()} s, EUR ${r.eur.toInt()}")
                need(r.phase == Pursuit.Phase.DONE && r.clock == 0f) { "someone who stops when told was not dealt with$o" }
            }
            val fast = bot.play(call(PoliceCall.Kind.RUNAWAY, PoliceCall.Skill.PRO, true), 233f, -441f, level = 5, seed = 4L)
            o.append("\n        fully upgraded: ${fast.phase} chase ${fast.clock.toInt()} s")
            val still = bot.play(call(PoliceCall.Kind.RUNAWAY, PoliceCall.Skill.EXPERT, true), 233f, -441f, follow = false)
            need(still.phase != Pursuit.Phase.DONE) { "caught without moving" }
        }
        need(caught >= all * 2 / 3) { "caught $caught of $all$o" }
        fun mean(s: PoliceCall.Skill) = t[s]?.average()?.toFloat() ?: 999f
        need(mean(PoliceCall.Skill.NOVICE) < mean(PoliceCall.Skill.PRO)) { "the novice holds out longer than the professional$o" }
        val hour = eur / secs * 3600f
        need(hour in 2598f * 0.8f..2598f * 1.2f) { "EUR ${hour.toInt()} an hour against the taxi's 2598$o" }
        "$caught of $all caught, EUR ${hour.toInt()} an hour$o"
    }
}
