package baker

import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import java.io.File
import kotlin.math.*

/** "TIENI PER ACCELERARE": a hurried scene is the calm one played faster, nothing else (core/SceneClock). The real shift (core/Ambulance) is played at 1x and hurried, with the
 *  bodies of render/AmbulanceArt, and the two are laid over each other by the scene's own time */
class HurryFilm(val assets: File, val world: WorldMap) {
    private val rigs = HashMap<String, BodyRig>(); val cast = listOf("mhp_bruce", "mhp_cameron", "mhp_ada", "mhp_grace", "mhp_dominic", "mhp_celeste", "mhp_walter", "mhp_sookja")
    fun rig(n: String) = rigs.getOrPut(n) { File(assets, "characters/$n.chr").inputStream().use { BodyRig.read(it) } }
    private val pts: List<CallPoint>; private val quay: CallPoint; private val hs: CallPoint
    init { for (f in listOf("jobs/ambulance/mocap.bin", "jobs/police_mocap.bin", "jobs/fishing_mocap.bin", "jobs/walk.bin", "jobs/people.bin", "jobs/police/mocap.bin", "jobs/police/fight.bin", "jobs/scene.bin")) File(assets, f).takeIf { it.exists() }?.inputStream()?.use { try { Mocap.load(it) } catch (e: Exception) { } }
        JobRules.parse(File(assets, "jobs/jobs.txt").readText())
        pts = CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world)
        hs = pts.first { it.name == "Ospedale" }; quay = pts.filter { it.kind == 0 && CallPoint.usable(it, world) }.firstNotNullOf { AmbPlaces.fit(it, world) } }

    /** what a run has to show for itself, moment by moment of the scene: 8 people x (t, where the script wants them, where they are, both hands, both feet, planted) */
    class Run(val name: String) { val at = Array(8) { ArrayList<FloatArray>() }; var frames = 0; var steps = 0; var seconds = 0f; var behind = 0f; var behindAt = ""; var slide = 0f; var slideAt = ""; var off = 0f; var offAt = ""; var jump = 0f; var jumpAt = "" }

    /** a shift up to the moment the boat is tied up, where the scene begins */
    fun moored(rescue: Boolean, other: Boolean, cpr: Boolean): Ambulance {
        var seed = 1L
        while (true) { val m = Ambulance(world, seed++); m.careLevel = 4; m.assign(JobTrip(quay, hs, 700f, 1100f, false)); if (m.call!!.cpr != cpr || m.call!!.relatives < 2) { if (seed > 4000) error("no such call") ; continue }
            m.update(0.02f, 0f, 0f, 0f, 0f, 0f, 0f, 0f); m.accept()
            fun moor(p: CallPoint) { val h = atan2(p.nx, -p.ny) + (if (other) PI.toFloat() else 0f); m.update(0.02f, p.cx, p.cy, h, 0.5f, 0f, 0f, 0f); check(m.moor(p.cx, p.cy, h)) { "no mooring: ${m.hint}" } }
            moor(quay); var n = 0; while (m.phase != Ambulance.Phase.RESCUE && n++ < 3000) m.update(0.02f, m.auto[0], m.auto[1], m.auto[2], 0f, 0f, 0f, 0f); if (rescue) return m
            while (m.phase != Ambulance.Phase.TO_HOSPITAL && n++ < 9000) m.update(0.02f, m.auto[0], m.auto[1], m.auto[2], 0f, 0f, 0f, 0f)
            m.hospitalNear(); moor(hs); while (m.phase != Ambulance.Phase.HANDOVER && n++ < 12000) m.update(0.02f, m.auto[0], m.auto[1], m.auto[2], 0f, 0f, 0f, 0f); return m }
    }
    /** [old]: as it was before, the script three times as fast and the bodies at the normal pace. [far]: only every so many steps, as render/Actor does. [see]: after every frame, for pictures */
    fun run(name: String, rescue: Boolean, other: Boolean, cpr: Boolean, fps: Int, hurry: (Float) -> Boolean, old: Boolean = false, far: Int = 1, jitter: Boolean = false, see: ((Ambulance, AmbulanceScene, List<BodyPose>, Float) -> Unit)? = null): Run {
        val m = moored(rescue, other, cpr); val r = Run(name); val b = cast.map { BodyPose(rig(it)) }; val owed = FloatArray(8); val skip = IntArray(8); val rnd = java.util.Random(3); var clock = 0f
        val sc = m.scene!!; val end = if (rescue) sc.duration else sc.duration + sc.tail; val go = m.phase; var lastT = 0f
        // (everybody is in place before the boat ties up)
        repeat(30) { for ((i, p) in sc.all.withIndex()) if (p.shown) b[i].update(p.act, 1f / 30f, 1f) }
        val old3 = SceneClock(3f); val hand = FloatArray(3); val foot = FloatArray(3); val g = Array(8) { FloatArray(4) { Float.NaN } }; val was = Array(8) { FloatArray(0) }; var tailed = 0f
        while (true) {
            val dt = (1f / fps) * (if (jitter) 0.6f + 0.8f * rnd.nextFloat() else 1f)
            if (old) { if (hurry(clock)) lastT += dt * 3f else lastT += dt; if (lastT > end) break; sc.at(lastT, clock) }
            else { m.hurry = hurry(clock); m.update(dt, m.auto[0], m.auto[1], m.auto[2], 0f, 0f, 0f, 0f); if (m.phase != go) { if (rescue || m.phase != Ambulance.Phase.RESULT || sc.duration + tailed > end - 0.3f) break; tailed += m.pace.steps * m.pace.step }; lastT = if (m.phase == go) min(m.t, sc.duration) else sc.duration + tailed }
            clock += dt; r.frames++
            (if (old) old3 else m.pace).play(dt) { sec, back, last -> if (!old && m.pace.running && m.pace.steps > 1) sc.before(back); r.steps++; val t = lastT - back
                for ((i, p) in sc.all.withIndex()) { if (!p.shown) { g[i][0] = Float.NaN; was[i] = FloatArray(0); continue }; owed[i] += sec; if (!(++skip[i] >= far || owed[i] + sec > 0.1f)) continue
                    val q = b[i]; q.update(p.act, owed[i], 1f); val gone = owed[i]; owed[i] = 0f; skip[i] = 0; val a = p.act
                    val lag = hypot(q.x - a.x, q.y - a.y); val k = FloatArray(14); k[0] = t; k[1] = lag; k[2] = q.x; k[3] = q.y; k[4] = q.yaw
                    for (s in 0..1) { val gr = if (s == 0) a.left else a.right; k[5 + s] = if (gr == null || q.arrived(s) < 1f) -1f else { for (c in 0..2) hand[c] = q.hands[s][c] - gr.p[c]; sqrt(hand[0] * hand[0] + hand[1] * hand[1] + hand[2] * hand[2]) } }
                    // a planted foot stays where it is, until the next step
                    for (s in 0..1) { q.footAt(s, foot); if (q.planted(s) && a.body != Act.Body.LIE) { if (!g[i][s * 2].isNaN()) { val d = hypot(foot[0] - g[i][s * 2], foot[1] - g[i][s * 2 + 1]); k[7] = max(k[7], d); if (d > r.slide) { r.slide = d; r.slideAt = "%s person %d at %.2f".format(name, i, t) } }; g[i][s * 2] = foot[0]; g[i][s * 2 + 1] = foot[1] } else g[i][s * 2] = Float.NaN }
                    // nothing of the body goes anywhere at once
                    val js = intArrayOf(q.rig.head, q.rig.chest, q.rig.hand[0], q.rig.hand[1], q.rig.foot[0], q.rig.foot[1]); val now = FloatArray(js.size * 3); for ((n, j) in js.withIndex()) { q.joint(j, foot); for (c in 0..2) now[n * 3 + c] = foot[c] }
                    if (was[i].size == now.size && gone > 1e-5f && q.resets == 0) for (n in js.indices) { val d = sqrt((0..2).sumOf { ((now[n * 3 + it] - was[i][n * 3 + it]) * (now[n * 3 + it] - was[i][n * 3 + it])).toDouble() }).toFloat() / gone; if (d > r.jump) { r.jump = d; r.jumpAt = "%s person %d %s at %.2f".format(name, i, q.rig.names[js[n]], t) } }
                    was[i] = now; if (lag > r.behind) { r.behind = lag; r.behindAt = "%s person %d at %.2f".format(name, i, t) }; r.at[i].add(k) }
                if (sc.patient.shown) sc.chest = b[2].chestUp() }
            see?.invoke(m, sc, b, lastT)
            if (r.frames > 20000) error("$name never ends")
        }
        r.seconds = clock; return r
    }
    /** how far [b] is from [a], the calm one, at the same moments of the scene: the root, more behind the script than it, a hand further off what it holds */
    class Apart(var root: Float = 0f, var rootAt: String = "", var behind: Float = 0f, var behindAt: String = "", var hand: Float = 0f, var handAt: String = "")
    fun apart(a: Run, b: Run): Apart { val o = Apart()
        for (i in 0 until 8) { val l = a.at[i]; if (l.isEmpty()) continue; var j = 0
            for (k in b.at[i]) { while (j < l.size - 2 && l[j + 1][0] < k[0]) j++; val p = l[j]; val q = l[min(j + 1, l.size - 1)]; if (abs(p[0] - k[0]) > 0.2f) continue; val f = ((k[0] - p[0]) / max(1e-4f, q[0] - p[0])).coerceIn(0f, 1f)
                val d = hypot(p[2] + (q[2] - p[2]) * f - k[2], p[3] + (q[3] - p[3]) * f - k[3]); if (d > o.root) { o.root = d; o.rootAt = "person $i at %.2f".format(k[0]) }
                // (within a tenth of a second either way: a script that jumps does it between two pictures)
                var w = 0f; var h = FloatArray(2); var n = max(0, j - 8); while (n < l.size && l[n][0] < k[0] + 0.14f) { if (l[n][0] > k[0] - 0.14f) { w = max(w, l[n][1]); for (s in 0..1) h[s] = max(h[s], if (l[n][5 + s] < 0f) 9f else l[n][5 + s]) }; n++ }
                if (k[1] - w > o.behind) { o.behind = k[1] - w; o.behindAt = "person $i at %.2f".format(k[0]) }
                // (where the hands are on it at 1x they are on it hurried. Just after the stretcher is set down they rise with the hands still on the handles, and lose them by 5 to 18 cm
                // at 1x too, more or less by the frame rate alone: there, no more than that)
                for (s in 0..1) { val d = if (h[s] < 0.03f) k[5 + s] - h[s] else k[5 + s] - 0.20f; if (k[5 + s] >= 0f && h[s] < 9f && d > o.hand) { o.hand = d; o.handAt = "person $i ${if (s == 0) "left" else "right"} at %.2f".format(k[0]) } } } }
        return o }
}

fun hurryTests(assets: File, world: WorldMap, test: (String, () -> String) -> Unit) {
    test("hurry: the clock goes to full speed and back without a jerk, in small steps, and is no clock at all at 1x") {
        for (fps in listOf(20, 30, 60, 120)) { val c = SceneClock(3f); val dt = 1f / fps; var was = 1f; var s = 0f; var long = 0f
            for (i in 0 until fps) { check(c.tick(dt, false) == dt && c.steps == 1 && c.step == dt && !c.running) { "not the frame's own time at 1x" } }
            for (i in 0 until fps * 2) { val sec = c.tick(dt, i < fps); s += sec; check(abs(c.rate - was) <= 2f * dt / SceneClock.EASE + 1e-4f) { "a jerk at $fps" }; was = c.rate; long = max(long, c.step); check(abs(c.step * c.steps - sec) < 1e-5f) { "time lost" } }
            check(c.rate == 1f && !c.running) { "it does not come back to 1x" }; check(s in 3.9f..4.1f) { "$s s of the scene in 2 s at $fps" }; check(long < 0.0501f) { "a step of $long s at $fps" } }
        "4 frame rates"
    }
    val film by lazy { HurryFilm(assets, world) }
    test("hurry: rescue and hand-over at 3x are the ones at 1x, played faster: nobody lags, slides or lets go, at 30 and 60 pictures a second") {
        val o = StringBuilder(); var root = 0f; var slid = 0f; var hand = 0f; var least = 9f
        for ((rescue, cpr) in listOf(true to false, true to true, false to false)) for (other in listOf(false, true)) for (fps in listOf(30, 60)) { val n = "${if (rescue) (if (cpr) "rescue with massage" else "rescue") else "hand-over"}${if (other) ", other side" else ""}, $fps fps"
            val a = film.run("$n 1x", rescue, other, cpr, fps, { false }); val b = film.run("$n 3x", rescue, other, cpr, fps, { true }); val q = film.apart(a, b)
            check(b.seconds < a.seconds * (if (rescue) 0.42f else 0.55f)) { "$n: not faster, ${b.seconds} s against ${a.seconds}" }
            check(q.root < 0.12f) { "$n: %.2f m from where they are at 1x, ${q.rootAt}".format(q.root) }; check(q.behind < 0.06f) { "$n: %.2f m further behind the script than at 1x, ${q.behindAt}".format(q.behind) }
            check(b.slide < 0.004f) { "$n: a planted foot slides %.3f m, ${b.slideAt}".format(b.slide) }; check(q.hand < 0.03f) { "$n: a hand %.3f m further off what it holds, ${q.handAt}".format(q.hand) }
            check(b.jump < max(8f, a.jump * 1.25f)) { "$n: a jump of %.1f m/s, ${b.jumpAt} (1x: %.1f)".format(b.jump, a.jump) }
            check(b.steps <= b.frames * (if (fps == 60) 2 else 3) + 2) { "$n: ${b.steps} poses in ${b.frames} frames" }
            root = max(root, q.root); slid = max(slid, b.slide); hand = max(hand, q.hand)
            // what it was before: the same measure has to see it
            val w = film.apart(a, film.run("$n as it was", rescue, other, cpr, fps, { true }, old = true)); least = min(least, w.behind) }
        check(least > 0.3f) { "the test does not see the old fault: only %.2f m".format(least) }
        o.append("at most %.0f mm from the 1x scene, feet %.1f mm, hands %.0f mm; the old way was at least %.2f m behind".format(root * 1000, slid * 1000, hand * 1000, least)); "$o"
    }
    test("hurry: pressed and let go again and again, on uneven frames and far away: no snap, nobody lost") {
        val o = StringBuilder(); var j = 0f; var root = 0f
        for (rescue in listOf(true, false)) for ((fps, far) in listOf(60 to 1, 24 to 1, 20 to 4, 60 to 4, 120 to 2)) { val n = "${if (rescue) "rescue" else "hand-over"} at $fps${if (far > 1) " from afar" else ""}"
            val a = film.run("$n 1x", rescue, false, false, fps, { false }, far = far); val b = film.run("$n on and off", rescue, false, false, fps, { (it * 1.7f).toInt() % 2 == 1 }, far = far, jitter = true); val q = film.apart(a, b)
            /* (beyond 45 m a body is posed ten times a second: where the script jumps, that is a pose more or less) */ val near = far <= 2; check(q.root < if (near) 0.18f else 0.35f) { "$n: %.2f m from 1x, ${q.rootAt}".format(q.root) }; check(q.behind < if (near) 0.10f else 0.35f) { "$n: %.2f m from 1x ${q.rootAt}, %.2f behind ${q.behindAt}".format(q.root, q.behind) }; check(b.slide < 0.006f) { "$n: a planted foot slides %.3f, ${b.slideAt}".format(b.slide) }
            check(b.jump < max(8f, a.jump * 1.3f)) { "$n: %.1f m/s, ${b.jumpAt} (1x %.1f)".format(b.jump, a.jump) }; j = max(j, b.jump); root = max(root, q.root) }
        "fastest joint %.1f m/s, %.0f mm from 1x".format(j, root * 1000)
    }
    /** the worst of a body: how far behind what it is asked, how fast a joint, how far a planted foot went */
    class Watch(val b: BodyPose) { var lag = 0f; var fast = 0f; var slide = 0f; var hand = 0f; private val was = HashMap<Int, FloatArray>(); private val f = FloatArray(3); private val g = FloatArray(4) { Float.NaN }; private var n = 0
        fun go(a: Act, sec: Float) { b.update(a, sec, 1f); n++; if (n < 20 || sec < 1e-5f) { was.clear(); g.fill(Float.NaN); return }; lag = max(lag, hypot(b.x - a.x, b.y - a.y))
            for (j in intArrayOf(b.rig.head, b.rig.hand[0], b.rig.hand[1], b.rig.foot[0], b.rig.foot[1])) { b.joint(j, f); was[j]?.let { w -> if (b.resets == 0 && hypot(f[0] - w[0], f[1] - w[1]) < 1.5f) fast = max(fast, sqrt((f[0] - w[0]) * (f[0] - w[0]) + (f[1] - w[1]) * (f[1] - w[1]) + (f[2] - w[2]) * (f[2] - w[2])) / sec) }; was[j] = f.copyOf() }
            for (s in 0..1) { b.footAt(s, f); if (b.planted(s)) { if (!g[s * 2].isNaN()) slide = max(slide, hypot(f[0] - g[s * 2], f[1] - g[s * 2 + 1])); g[s * 2] = f[0]; g[s * 2 + 1] = f[1] } else g[s * 2] = Float.NaN } } }
    fun worst(l: List<Watch>) = floatArrayOf(l.maxOf { it.lag }, l.maxOf { it.fast }, l.maxOf { it.slide })
    fun same(what: String, a: FloatArray, b: FloatArray, sa: Float, sb: Float): String { check(sb < sa * 0.6f) { "$what: not faster, $sb s against $sa" }; check(b[0] < a[0] + 0.10f) { "$what: %.2f m behind the script, %.2f at 1x".format(b[0], a[0]) }; check(b[1] < max(8f, a[1] * 1.35f)) { "$what: a joint at %.1f m/s, %.1f at 1x".format(b[1], a[1]) }; check(b[2] < max(0.004f, a[2] * 1.2f)) { "$what: a planted foot slides %.3f m, %.3f at 1x".format(b[2], a[2]) }; return "$what %.0f s / %.0f s".format(sa, sb) }
    test("hurry: the cargo's people walk, carry and work the crane hurried as they do at 1x") {
        Cargo.parse(File(assets, "jobs/cargo.txt").readText()); val room = CargoRoom(world); val pl = RoutePlanner(world); val quays = CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world).filter { it.kind == 1 || CallPoint.usable(it, world) }
        val st = JobRules.start("merci", quays, -2300f, 900f)!!; val d = Cargo.depot(quays, { room.ok(it) }, st.x, st.y, pl, null)!!; val out = ArrayList<String>()
        for (fps in listOf(30, 60)) { fun load(hurry: Boolean): Pair<FloatArray, Float> { val j = CargoJob(world); j.go(d, room); val h = atan2(d.p.nx, -d.p.ny); val dt = 1f / fps; fun tick() { val a = j.auto; j.update(dt, a?.x ?: d.p.cx, a?.y ?: d.p.cy, a?.h ?: h, if (a == null) 0.5f else 0f, 0f, 0f, 0f, 0f, 0f, null) }
                val w = listOf("mhp_dominic", "mhp_kelvin", "mhp_walter", "mhp_bruce").map { Watch(BodyPose(film.rig(it))) }; j.between = { q, sec -> for (i in 0..3) w[i].go(q.people[i].act, sec) }
                fun frame() { tick(); j.work?.let { q -> if (j.phase <= CargoJob.Phase.LOAD) { val sec = if (j.pace.running) j.pace.step else dt; for (i in 0..3) w[i].go(q.people[i].act, sec) } } }
                tick(); check(j.moor(d.p.cx, d.p.cy, h)) { "no mooring: ${j.hint}" }; while (j.phase != CargoJob.Phase.ORDERS) frame(); repeat(fps) { frame() }; j.orders = Cargo.orders(d.p, 0f, quays, { room.ok(it) }, pl, java.util.Random(5), 0, 0); check(j.choose(0, room)) { "cannot choose" }
                var t = 0f; j.hurry = hurry; while (j.phase == CargoJob.Phase.LOAD && t < 300f) { frame(); t += dt }; check(j.phase == CargoJob.Phase.RUN) { "never loaded" }; return worst(w) to t }
            val a = load(false); val b = load(true); out.add(same("loading at $fps", a.first, b.first, a.second, b.second)) }
        out.joinToString(", ")
    }
    test("hurry: fishing, the gear out and away, and the market, hurried as they are at 1x") {
        film; FishData.parse(File(assets, "jobs/fishing.txt").readText(), world.map.lat0, world.map.lon0); File(assets, "jobs/fishing_rod.bin").inputStream().use { RodTrack.load(it) }; val out = ArrayList<String>()
        for (fps in listOf(30, 60)) { val dt = 1f / fps
            fun gear(hurry: Boolean): Pair<FloatArray, Float> { val f = Fishing(5L); f.landed = 3; f.deckId = "starter"; val ev = ArrayList<Fishing.Ev>(); val z = FishData.zones[0]; f.zones.open(z.x, z.y); val sh = f.zones.list[0]; val stage = FishStage(FishDeck.of("starter")); stage.deckId = "starter"; for (i in 0..2) stage.seat[i] = Dashes.STARTER_SEAT[i]; val w = Watch(BodyPose(film.rig("mhp_bruce"))); var t = 0f; var busy = 0f; var stop = 0
                while (t < 120f && stop < 2) { f.update(dt, sh.x, sh.y, 0f, 0f, 7, 5, ev); ev.clear(); if (f.phase == Fishing.Phase.READY && f.prepared < 2) f.prepare(ev); if (hurry) f.hasten(); if (f.phase == Fishing.Phase.STANCE && f.t > 0.8f) { f.stop(ev); stop++ }; if (f.phase == Fishing.Phase.PREPARE && f.prepared == 1 || f.phase == Fishing.Phase.PACK) busy += dt
                    f.pace.play(dt) { sec, back, _ -> stage.update(sec, f, FloatArray(3), back); w.go(stage.act, sec) }; t += dt }
                check(stop == 2) { "stuck in ${f.phase}" }; return worst(listOf(w)) to busy }
            val a = gear(false); val b = gear(true); out.add(same("the gear at $fps", a.first, b.first, a.second, b.second))
            fun market(hurry: Boolean): Pair<FloatArray, Float> { val f = Fishing(3L); f.holdLv = 5; val r = java.util.Random(49L); val now = 1_800_000_000_000L; repeat(9) { val sp = FishData.species[r.nextInt(FishData.species.size)]; val cm = sp.minCm + (sp.maxCm - sp.minCm) * r.nextFloat(); f.hold.add(Fishing.Catch(sp, cm, sp.grams(cm) / 1000f, now, "nord", 3)) }; f.hold.removeAll { it.banned }
                val v = MarketVisit(); val p = Pescheria.point(); check(v.moor(p.x + p.nx * 3f, p.y + p.ny * 3f, Pescheria.rot, 0.5f, "starter", f.weigh(FishData.markets.first(), now))) { "no mooring" }; val me = Watch(BodyPose(film.rig("mhp_bruce"))); val man = Watch(BodyPose(film.rig("mhp_dominic"))); val aboard = Watch(BodyPose(film.rig("mhp_bruce"))); val stage = FishStage(FishDeck.of("starter")); stage.deckId = "starter"; for (i in 0..2) stage.seat[i] = Dashes.STARTER_SEAT[i]; stage.visit = v; val away = Act().apply { x = 90f }; var t = 0f
                while (v.busy && t < 120f) { if (hurry) v.hasten(); v.update(dt) {}; if (v.phase == MarketVisit.Phase.PAID && v.t > 4f) v.leave(); if (v.phase == MarketVisit.Phase.OUT || v.phase == MarketVisit.Phase.PUSH) break
                    v.pace.play(dt) { sec, back, _ -> v.pose(sec, back); man.go(v.monger, sec); if (v.stepped) me.go(v.me, sec) else me.b.update(away, sec, 1f); if (v.aboard) { stage.update(sec, f, FloatArray(3), back); aboard.go(stage.act, sec) } }; t += dt }
                return worst(listOf(me, man, aboard)) to t }
            val c = market(false); val e = market(true); out.add(same("the market at $fps", c.first, e.first, c.second, e.second)) }
        out.joinToString(", ")
    }
}
