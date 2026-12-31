package baker

import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.net.*
import com.blazebaal.venice.core.hypot
import java.util.Random
import kotlin.math.*

/** a robbery with several phones (core/Raid, core/net/Raids): a line that is late and is cut, phones that go away in the middle of it */
private class Beat(val world: WorldMap, val seed: Long, val phones: Int, val cuts: Double) {
    var now = 0.0; val room = PostRoom({ now }, 77); val rnd = Random(seed); var seats = 0; val all = ArrayList<Phone>()
    val points = ArrayList<FloatArray>()
    inner class Phone(val n: Int, secret: Long) {
        val post = Post(secret); val up = ArrayDeque<Pair<Double, ByteArray>>(); val down = ArrayDeque<Pair<Double, ByteArray>>(); var id = 0; var back = 0.0; var gone = false; var dead = false; /** a phone call: still on the line, but nobody plays */ var still = false
        val raids = Raids(world, post) { now }; val tows = Tows(world, post) { now }; var paid = 0; val cop = Raid.Cop(post.me); val trail = ArrayDeque<FloatArray>(); var fire = 1f; var bosses = 0; var wasBoss = false; val planner = RoutePlanner(world); val outs = ArrayList<Raid.Ev>()
        fun open() { id = ++seats; val mine = id; up.clear(); down.clear(); post.linked { b -> if (id == mine) up.addLast(late(up) to b) }; room.join(id, post.secret, post.epoch, post.heard) { b -> if (id == mine) down.addLast(late(down) to b) } }
        fun cut(ms: Double) { if (id == 0) return; room.leave(id); id = 0; post.linked(null); up.clear(); back = now + ms }
        /** arrests as in the game: alongside, one goes over (core/Arrest) */ var full = false; private var hold: FloatArray? = null; private var of = -1; private var sentT = 0f; var drift = false; private var away = 0f
        private fun board(dt: Float, c: Raids.Case, r: Raid) {
            val m = r.men.getOrNull(of); val h = hold; if (m == null || h == null) { r.arrestable(cop.x, cop.y, 0f)?.let { q -> val k = r.craft[q.craft]; r.beside(k, r.spot(q)[0], 4.1f, 1.25f, 0.24f, -1.95f, cop.x, cop.y, cop.h, keep = all.filter { it !== this && !it.gone }.map { floatArrayOf(it.cop.x, it.cop.y, it.cop.h) })?.let { hold = it; of = q.n; sentT = -1f } }; return }
            if (m.out || sentT > 3f && !(m.does == Raid.Does.TAKEN && m.by == post.me)) { hold = null; of = -1; return }
            val d = hypot(h[0] - cop.x, h[1] - cop.y); val g = min(d, 3f * dt); if (drift && m.does == Raid.Does.TAKEN && m.t > 9f) { cop.x += 4f * dt; away += dt; if (away > 3.5f) drift = false; return }; if (d > 0.01f) { cop.x += (h[0] - cop.x) / d * g; cop.y += (h[1] - cop.y) / d * g }; cop.h = h[2]; cop.v = 0f
            if (sentT >= 0f) sentT += dt else if (d < 0.1f) { sentT = 0f; raids.arrest(c, m.n, post.me, false, h[3], h[4] > 0f) }
        }
        val busy get() = hold != null
        /** sails where they sailed a moment ago, shoots at the engine, arrests who gives up */
        fun play(dt: Float) {
            val c = raids.mine; val r = c?.raid
            if (r != null && r.craft.isNotEmpty()) {
                val t = r.craft.filter { q -> !q.police && !q.empty && !q.spare && r.men.any { it.craft == q.n && !it.out } }.let { l -> l.getOrNull(n % max(1, l.size)) }
                if (t != null && !busy) { val b = t.boat; if (trail.isEmpty() || hypot(trail.last()[0] - b.x, trail.last()[1] - b.y) > 60f) trail.clear(); trail.addLast(floatArrayOf(b.x, b.y)); if (trail.size > 90 + n * 25) trail.removeFirst()
                    val a = trail.first(); val d = hypot(a[0] - cop.x, a[1] - cop.y); val v = min(d / dt, 27f); cop.v = v; if (d > 0.01f) { cop.h = atan2(a[1] - cop.y, a[0] - cop.x); cop.x += (a[0] - cop.x) / d * v * dt; cop.y += (a[1] - cop.y) / d * v * dt }
                    fire -= dt; if (fire <= 0f && r.stage >= Raid.Stage.SHOOTOUT && hypot(b.x - cop.x, b.y - cop.y) < 90f && t.burst < 0f) { fire = 1.6f; if (rnd.nextFloat() < 0.7f) raids.hitMotor(c, t.n, 0.12f) } }
                if (full) board(dt, c, r) else r.arrestable(cop.x, cop.y, 0f)?.let { if (fire <= 0f) { fire = 1f; raids.cuff(c, it.n) } }
            }
            raids.tick(dt, { w -> all.firstOrNull { it.post.me == w && !it.gone && it.id != 0 }?.cop }) { paid++ }
            tows.tick(dt, cop.x, cop.y, 0f, 0.05f, raids.clerk); for (k in raids.cases) { val q = k.raid; if (k.boss && q != null && q.stage == Raid.Stage.TOW && !q.sent) { q.sent = true; val l = tows.plan(q, planner) { true }; if (l.isNotEmpty()) tows.send(q, l) } }
            for (k in raids.cases) { if (k.boss && !wasBoss) bosses++; wasBoss = k.boss; val q = k.raid ?: continue; outs.addAll(k.out); k.out.clear()
                if (k.boss) { for (o in q.craft) o.want?.let { w -> o.route(planner.routeFit(w[0], w[1], w[2], w[3], 2.3f, 1.9f)) }
                    if (q.help > 0) { val p = q.craft.first { !it.police }.boat; val s = points.minByOrNull { abs(hypot(it[0] - p.x, it[1] - p.y) - 130f) }!!; q.patrol(s[0], s[1], 0f, outs) } } }
        }
        init { all.add(this) }
    }
    private fun late(q: ArrayDeque<Pair<Double, ByteArray>>) = max(q.lastOrNull()?.first ?: 0.0, now + 40 + rnd.nextDouble() * 80 + (if (rnd.nextInt(80) == 0) 600.0 else 0.0))
    fun step() { now += 33.0
        for (p in all) { if (p.gone) continue; if (p.id == 0 && now >= p.back) p.open(); if (p.id != 0 && rnd.nextDouble() < cuts) p.cut(300 + rnd.nextDouble() * 4000)
            if (p.id != 0) { while (p.up.isNotEmpty() && p.up.first().first <= now) room.message(p.id, p.up.removeFirst().second); while (p.down.isNotEmpty() && p.down.first().first <= now) p.post.receive(p.down.removeFirst().second) }
            if (p.still) continue; p.post.pump(); p.play(0.033f) }
        room.tick() }
}

fun raidTests(world: WorldMap, points: List<CallPoint>, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) {
    val quays = points.filter { p -> (0 until 12).all { world.solid(p.cx + cos(it * 0.52f) * 7f, p.cy + sin(it * 0.52f) * 7f) < 0.15f } }
    fun beat(seed: Long, n: Int, cuts: Double) = Beat(world, seed, n, cuts).also { b -> for (p in quays) b.points.add(floatArrayOf(p.cx, p.cy)); val q = quays[Random(seed).nextInt(quays.size)]; repeat(n) { b.Phone(it, seed * 100 + it).also { p -> p.cop.x = q.cx + 160f; p.cop.y = q.cy; p.raids.clerk = it == 0 } }
        while (b.all.any { !it.post.ready }) b.step(); b.all[0].raids.report(7, q.name, q.cx, q.cy, seed.toInt()); var k = 0; while (k++ < 200 && b.all.any { it.raids.offers.isEmpty() }) b.step() }
    test("raid: alone it is one robber and one boat, it always ends, and it is paid once") {
        val how = HashMap<String, Int>(); var longest = 0f
        for (seed in 1L..20L) { val b = beat(seed, 1, 0.0); val p = b.all[0]; need(p.raids.offers.size == 1) { "$seed: not offered" }; p.raids.answer(p.raids.offers[0]); var i = 0; while (i < 30 * 900 && p.raids.cases.firstOrNull()?.raid?.stage != Raid.Stage.CLOSED) { b.step(); i++ }
            val r = p.raids.cases.firstOrNull()?.raid; need(r != null && r.stage == Raid.Stage.CLOSED) { "$seed: still ${r?.stage} after ${i / 30} s: ${r?.men?.map { "${it.nature} ${it.does} ${it.nerve}" }}" }; need(r!!.men.size == 1 && r.craft.count { !it.police && !it.spare } == 1) { "$seed: ${r.men.size} men" }
            repeat(40) { b.step() }; val esc = r.men.all { it.does == Raid.Does.GONE }; need(p.paid == (if (esc) 0 else 1)) { "$seed: paid ${p.paid}, ${r.men.map { it.does }}" }; how.merge("${r.men[0].nature} ${r.men[0].does}" + (if (r.craft.any { it.spare }) (if (r.men[0].craft != 0) " in another boat" else " with one waiting") else ""), 1, Int::plus); longest = max(longest, i / 30f) }
        "$how, longest ${longest.toInt()} s"
    }
    test("raid: three phones on a bad line, the one that runs it goes away: the same end for the others, each arrest once, paid once each") {
        var hand = 0; var shots = 0; val men = ArrayList<Int>(); var far = 0f; var sum = 0f; var cnt = 0
        for (seed in 1L..7L) { val b = beat(seed + 40, 3, 0.0009); for (p in b.all) { need(p.raids.offers.size == 1) { "$seed: phone ${p.n} not told" } }; b.all[0].raids.answer(b.all[0].raids.offers[0]); repeat(45) { b.step() }; for (p in b.all.drop(1)) p.raids.answer(p.raids.offers[0]); var i = 0; var left = false
            while (i < 30 * 900 && b.all.any { !it.gone && it.raids.cases.firstOrNull()?.raid?.stage != Raid.Stage.CLOSED }) { b.step(); i++
                val boss = b.all.firstOrNull { !it.gone && it.raids.cases.any { c -> c.boss } }; if (!left && boss != null && i > 900 && boss.raids.cases[0].raid!!.stage >= Raid.Stage.CHASE) { left = true; if (seed % 2 == 0L) { boss.gone = true; b.room.leave(boss.id) } else boss.cut(7000.0) }
                // where the others see them
                val br = boss?.raids?.cases?.firstOrNull()?.raid; if (br != null && boss.id != 0 && b.now - boss.back > 4000 && i % 30 == 0) for (p in b.all) if (p !== boss && !p.gone && p.id != 0 && b.now - p.back > 4000) { val r = p.raids.cases.firstOrNull()?.raid ?: continue; for (c in r.craft) br.craft.getOrNull(c.n)?.let { o -> if (o.boat.surge > 5f) { val e = hypot(o.boat.x - c.boat.x, o.boat.y - c.boat.y); sum += e; cnt++; far = max(far, e) } } } }
            repeat(60) { b.step() }; val on = b.all.filter { !it.gone }; val rs = on.map { it.raids.cases.firstOrNull()?.raid }; need(rs.all { it != null && it.stage == Raid.Stage.CLOSED }) { "$seed: ${rs.map { it?.stage }} after ${i / 30} s, ${rs[0]?.men?.map { "${it.nature} ${it.does}" }}" }
            val ends = rs.map { r -> r!!.men.map { "${it.does}${it.by}" } }; need(ends.toSet().size == 1) { "$seed: they ended differently $ends" }; for (p in on) need(p.paid <= 1) { "$seed: phone ${p.n} paid ${p.paid} times" }
            if (rs[0]!!.men.any { it.does != Raid.Does.GONE }) need(on.any { it.paid == 1 }) { "$seed: nobody paid" }; hand += b.all.sumOf { it.bosses } - 1; shots += on[0].outs.count { it is Raid.Ev.Shot }; men.add(rs[0]!!.men.size); need(rs[0]!!.craft.count { !it.police } >= 2) { "$seed: too few boats" } }
        "men $men, handed over $hand times, $shots shots heard, seen on average ${"%.1f".format(sum / max(1, cnt))} m, at most ${far.toInt()} m from where the boss had them"
    }
}

/** the last picture as a phone sees it: both boats close, on the water, nothing between them and the eye; what is wrong with it, or null */
private fun filmed(world: WorldMap, r: Raid, o: FloatArray, me: Raid.Cop): String? { val p = r.prize?.boat ?: return "no boat"; val t = r.tug?.boat ?: return "nobody to tow it"; if (!r.picture(((r.stageT % 13f - 0.7f) / 12f).coerceIn(0f, 1f), o, me.x, me.y)) return "no picture, ${hypot(p.x - t.x, p.y - t.y).toInt()} m apart"; if (world.solid(o[0], o[1]) > 0.5f && o[2] < 5f) return "the eye in a wall"
    if (world.solid(p.x, p.y) > 0.5f || world.solid(t.x, t.y) > 0.5f) return "a boat ashore ${if (world.solid(p.x, p.y) > 0.5f) "prize" else "tug"} ${t.x.toInt()},${t.y.toInt()} ${(r.stageT).toInt()} there"; if (hypot(p.x - o[0], p.y - o[1]) > 30f || hypot(t.x - o[0], t.y - o[1]) > 30f) return "too far"; if (o[2] < 5f && hypot(o[0] - me.x, o[1] - me.y) < 8f) return "the eye in my own boat"; return if (o[2] > 5f) "" else null }
fun towTest(world: WorldMap, points: List<CallPoint>, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) = test("raid: the last picture has the patrol towing their boat in it, on every phone, and the journey goes on the same for everybody") {
    val quays = points.filter { p -> (0 until 12).all { world.solid(p.cx + cos(it * 0.52f) * 7f, p.cy + sin(it * 0.52f) * 7f) < 0.15f } }; var seen = 0; var bad = 0; var high = 0; var cuts = 0; var last: Raid? = null; var lx = 0f; var ly = 0f; val o = FloatArray(6); val why = LinkedHashMap<String, Int>(); var scenes = 0; var ways = 0; var stations = 0; var men = 0; var apart = 0f
    for (seed in 1L..24L) { val n = if (seed % 3 == 0L) 2 else 1; val b = Beat(world, seed + 300, n, 0.0); for (p in quays) b.points.add(floatArrayOf(p.cx, p.cy)); val q = quays[Random(seed * 11).nextInt(quays.size)]; repeat(n) { b.Phone(it, seed * 900 + it).also { p -> p.cop.x = q.cx + 160f; p.cop.y = q.cy; p.raids.clerk = it == 0 } }
        while (b.all.any { !it.post.ready }) b.step(); b.all[0].raids.report(7, q.name, q.cx, q.cy, seed.toInt()); var k = 0; while (k++ < 200 && b.all.any { it.raids.offers.isEmpty() }) b.step(); for (p in b.all) p.raids.answer(p.raids.offers[0]); var i = 0; var one = false
        while (i++ < 30 * 700 && b.all.any { (it.raids.cases.firstOrNull() ?: if (it.tows.jobs.isEmpty() && i < 900) it.raids.cases.firstOrNull().let { _ -> return@any true } else null).let { c -> c != null && c.raid?.stage != Raid.Stage.CLOSED } || it.tows.jobs.firstOrNull()?.let { j -> j.raid.stageT < 14f + (j.ways.firstOrNull { w -> w.prizes.isNotEmpty() }?.there ?: 0f) } == true }) { b.step(); if (b.all.any { it.tows.jobs.isNotEmpty() } && System.getenv("DBG") != null && i % 900 == 0) println("AT $seed ${i / 30} ${b.all[0].tows.jobs.map { "${it.ways.map { w -> "${w.site} ${w.ends.toInt()}" }} st ${it.raid.stageT.toInt()}" }} case ${b.all[0].raids.cases.map { it.raid?.stage }}")
            for (p in b.all) { val jb = p.tows.jobs.firstOrNull { it.ways.isNotEmpty() } ?: continue; val r = jb.raid; val w0 = jb.ways.firstOrNull { it.tug == r.pair?.get(0) } ?: continue; if (r.stageT < 1.0f + w0.there || r.stageT > 12f + w0.there) continue; one = true; seen++; val w = filmed(world, r, o, p.cop); val dx = o[0] - lx; if (last === r && abs(dx) + abs(o[1] - ly) > 3f) cuts++; last = r; lx = o[0]; ly = o[1]; if (w == "") high++ else if (w != null) { bad++; why.merge("$seed: $w", 1, Int::plus) } } }
        // the journey: the same place on every phone at the same moment, everybody who was arrested by a patrol in a boat, and it goes on when nobody is there
        val jobs = b.all.mapNotNull { it.tows.jobs.firstOrNull() }; if (jobs.isNotEmpty()) { need(jobs.size == b.all.size) { "$seed: ${jobs.size} of ${b.all.size} phones know of it" }; val j = jobs[0]; ways += j.ways.size; if (j.ways.any { it.site >= 0 }) stations++; for (m in j.raid.men) if (m.does == Raid.Does.CUFFED && (m.by == Raid.NPC || j.raid.patrolOf(m.by) != null)) { men++; need(j.ways.count { w -> w.men.any { it[0] == m.n } } == 1) { "$seed: man ${m.n} by ${m.by} is in no boat, or in two" } }
            for (c in j.raid.craft) if (c.police) need(j.of(c.n) != null) { "$seed: patrol ${c.n} stays behind set ${c.set} at ${c.boat.x} ${c.boat.y} solid ${world.solid(c.boat.x, c.boat.y)} empty ${c.empty} ways ${j.ways.map { w -> w.tug }} of ${j.raid.craft.map { q -> q.police }} men ${j.raid.men.map { m -> "${m.does}${m.by}" }}" }
            for (p in b.all) { p.cop.x += 3000f }; var g = 0; while (g++ < 30 * 60) { b.step(); val a = b.all.mapNotNull { it.tows.jobs.firstOrNull() }; if (a.size == 2) for (c in a[0].raid.craft) apart = max(apart, hypot(c.boat.x - a[1].raid.craft[c.n].boat.x, c.boat.y - a[1].raid.craft[c.n].boat.y)) } }
        if (one) scenes++; if (System.getenv("DBG") != null) println("SEED $seed ${jobs.firstOrNull()?.ways?.map { "${it.site} p${it.prizes.size} m${it.men.size}" }} men ${jobs.firstOrNull()?.raid?.men?.map { "${it.does} ${it.by}" }} stage ${b.all[0].raids.cases.firstOrNull()?.raid?.stage}") }
    need(apart < 0.6f) { "$apart m apart on two phones" }; need(stations * 10 >= scenes * 9) { "$stations of $scenes go to a station" }
    need(scenes >= 17) { "only $scenes scenes" }; need(bad * 200 <= seen) { "$bad of $seen pictures wrong: $why" }; "$scenes scenes, $ways journeys, $stations with a station at the end, $men prisoners aboard, two phones at most ${"%.3f".format(apart)} m apart; $bad of $seen pictures wrong $why, $high from above, $cuts cuts"
}

fun callTest(world: WorldMap, points: List<CallPoint>, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) = test("raid: a phone call on the phone that runs it: another goes on within five seconds, and when he is back there is one still, and the same end") {
    val quays = points.filter { p -> (0 until 12).all { world.solid(p.cx + cos(it * 0.52f) * 7f, p.cy + sin(it * 0.52f) * 7f) < 0.15f } }; var worst = 0f; var calls = 0; var two = 0
    for (seed in 1L..6L) { val b = Beat(world, seed + 90, 3, 0.0); for (p in quays) b.points.add(floatArrayOf(p.cx, p.cy)); val q = quays[Random(seed).nextInt(quays.size)]; repeat(3) { b.Phone(it, seed * 700 + it).also { p -> p.cop.x = q.cx + 160f; p.cop.y = q.cy; p.raids.clerk = it == 0 } }
        while (b.all.any { !it.post.ready }) b.step(); b.all[0].raids.report(7, q.name, q.cx, q.cy, seed.toInt()); var k = 0; while (k++ < 200 && b.all.any { it.raids.offers.isEmpty() }) b.step(); for (p in b.all) p.raids.answer(p.raids.offers[0])
        fun awake() = b.all.filter { !it.still }
        fun boss() = awake().firstOrNull { it.raids.cases.any { c -> c.boss } }
        k = 0; while (k++ < 3000 && (boss()?.raids?.cases?.get(0)?.raid?.stage ?: Raid.Stage.LOADING) < Raid.Stage.CHASE) b.step(); repeat(150) { b.step() }
        val old = boss(); need(old != null) { "$seed: nobody runs it" }; if (old!!.raids.cases[0].raid!!.stage >= Raid.Stage.CUSTODY) continue; old.still = true; calls++; var i = 0; while (i < 600 && boss() == null) { b.step(); i++ }
        need(i < 30 * 5.2f) { "$seed: ${i / 30f} s without anybody" }; worst = max(worst, i / 30f); repeat(240) { b.step() }; old.still = false; repeat(60) { b.step() }
        i = 0; while (i < 30 * 900 && b.all.any { it.raids.cases.firstOrNull()?.raid?.stage != Raid.Stage.CLOSED }) { b.step(); i++; if (b.all.count { it.raids.cases.any { c -> c.boss } } > 1) two++ }
        repeat(60) { b.step() }; val rs = b.all.map { it.raids.cases.firstOrNull()?.raid }; need(rs.all { it?.stage == Raid.Stage.CLOSED }) { "$seed: ${rs.map { it?.stage }}" }; need(rs.map { r -> r!!.men.map { "${it.does}${it.by}" } }.toSet().size == 1) { "$seed: they ended differently" }; for (p in b.all) need(p.paid <= 1) { "$seed: paid ${p.paid}" } }
    need(calls >= 4) { "only $calls calls" }; need(two < 30) { "two of them ran it for $two frames" }; "$calls calls, at most ${"%.1f".format(worst)} s without anybody, two at once for $two frames"
}

private class Mates(seed: Long, n: Int, val cuts: Double, val wheel: Boolean = true) {
    var now = 0.0; val room = PostRoom({ now }, 78); val rnd = Random(seed); var seats = 0; val all = ArrayList<P>()
    inner class P(val n: Int, secret: Long) { val post = Post(secret); val up = ArrayDeque<Pair<Double, ByteArray>>(); val down = ArrayDeque<Pair<Double, ByteArray>>(); var id = 0; var back = 0.0; var gone = false; val crews = Crews(post, wheel) { now }; val berths = Berths(post) { now }; val evs = ArrayList<Crews.Ev>(); val me get() = post.me
        fun open() { id = ++seats; val k = id; post.linked { b -> if (id == k) up.addLast(max(up.lastOrNull()?.first ?: 0.0, now + 40 + rnd.nextDouble() * 80) to b) }; room.join(id, post.secret, post.epoch, post.heard) { b -> if (id == k) down.addLast(max(down.lastOrNull()?.first ?: 0.0, now + 40 + rnd.nextDouble() * 80) to b) } }
        fun cut(ms: Double) { if (id == 0) return; room.leave(id); id = 0; post.linked(null); up.clear(); down.clear(); back = now + ms } }
    init { repeat(n) { all.add(P(it, seed * 50 + it)) } }
    fun step(k: Int = 1) { repeat(k) { now += 33.0; for (p in all) { if (p.gone) continue; if (p.id == 0 && now >= p.back) p.open(); if (rnd.nextDouble() < cuts) p.cut(200 + rnd.nextDouble() * 1500); if (p.id != 0) { while (p.up.isNotEmpty() && p.up.first().first <= now) room.message(p.id, p.up.removeFirst().second); while (p.down.isNotEmpty() && p.down.first().first <= now) p.post.receive(p.down.removeFirst().second) }
        p.post.pump(); p.evs.addAll(p.crews.tick(0.033f) { w -> all.any { it.me == w && !it.gone } }) }; room.tick() } }
}
fun crewTests(test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) {
    test("crew: ask, yes, no; two at once never get one seat, a third is told it is full, and the wheel goes on when the driver is gone") {
        var wheels = 0
        for (seed in 1L..20L) { val m = Mates(seed, 4, 0.0008); while (m.all.any { !it.post.ready }) m.step(); val d = m.all[0]; val a = m.all[1]; val b = m.all[2]; val c = m.all[3]; a.crews.ask(d.me); b.crews.ask(d.me); var i = 0; while (d.crews.asks.size < 2 && i++ < 300) m.step(); need(d.crews.asks.size == 2) { "$seed: ${d.crews.asks.size} asked" }
            for (q in d.crews.asks.toList()) d.crews.reply(q, true, "uno", "polizia"); i = 0; while ((a.crews.state != Crews.State.SEATED || b.crews.state != Crews.State.SEATED) && i++ < 300) m.step(); need(a.crews.state == Crews.State.SEATED && b.crews.state == Crews.State.SEATED && a.crews.seat != b.crews.seat && a.crews.id == b.crews.id) { "$seed: ${a.crews.state} ${a.crews.seat}, ${b.crews.state} ${b.crews.seat}" }
            c.crews.ask(d.me); i = 0; while (d.crews.asks.isEmpty() && i++ < 300) m.step(); d.crews.reply(d.crews.asks[0], true, "", ""); m.step(120); need(c.crews.state == Crews.State.ALONE && c.evs.any { it is Crews.Ev.Refused }) { "$seed: the third is ${c.crews.state}" }
            d.gone = true; d.cut(1e12); i = 0; while (listOf(a, b).none { it.crews.own.isNotEmpty() } && i++ < 900) m.step(); m.step(60); val w = listOf(a, b).filter { it.crews.own.isNotEmpty() }; need(w.size == 1) { "$seed: ${w.size} at the wheel" }; val o = if (w[0] === a) b else a; wheels++; m.step(200); need(o.crews.state == Crews.State.SEATED && o.crews.crew()?.driver == w[0].me) { "$seed: the other is ${o.crews.state}, driven by ${o.crews.crew()?.driver}" }
            o.crews.leave(); m.step(60); need(w[0].crews.free(w[0].crews.own.ifEmpty { "x" }) == 2) { "$seed: a seat still taken" } }
        "20 boats, the wheel handed on $wheels times"
    }
    test("crew: a refusal, silence, a change of mind and the end of the shift leave nobody waiting") {
        val m = Mates(5, 3, 0.0); while (m.all.any { !it.post.ready }) m.step(); val (d, a, b) = m.all; a.crews.ask(d.me); m.step(20); d.crews.reply(d.crews.asks[0], false, "", ""); m.step(20); need(a.crews.state == Crews.State.ALONE) { "refused, yet ${a.crews.state}" }
        a.crews.ask(d.me); m.step(20); a.crews.back(); m.step(20); need(d.crews.asks.isEmpty()) { "still asked" }; b.crews.ask(d.me); m.step(1000); need(b.crews.state == Crews.State.ALONE && d.crews.asks.isEmpty()) { "silence: ${b.crews.state}" }
        a.crews.ask(d.me); m.step(20); d.crews.reply(d.crews.asks[0], true, "", ""); m.step(40); need(a.crews.state == Crews.State.SEATED) { "${a.crews.state}" }; d.crews.leave(); m.step(200); need(a.crews.own.isNotEmpty()) { "the wheel stayed empty: ${a.crews.state}" }; "all of them end" }
}
fun barrierTest(world: WorldMap, points: List<CallPoint>, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) = test("raid: a roadblock is a real boat that gets there and lies across; the flight goes on, nothing throws, bows never rear") {
    val quays = points.filter { p -> (0 until 12).all { world.solid(p.cx + cos(it * 0.52f) * 7f, p.cy + sin(it * 0.52f) * 7f) < 0.15f } }; val planner = RoutePlanner(world); var set = 0; var tried = 0; var bow = 0f
    for (seed in 1..8) { val q = quays[Random(seed * 3L).nextInt(quays.size)]; val r = Raid(world, seed, seed * 77, q.cx, q.cy); val cop = Raid.Cop(1); cop.x = q.cx + 100f; cop.y = q.cy; val ev = ArrayList<Raid.Ev>(); r.prepare(1); var asked: FloatArray? = null
        for (i in 0 until 30 * 90) { ev.clear(); val t = r.craft[0].boat; cop.x = t.x - cos(t.heading) * 60f; cop.y = t.y - sin(t.heading) * 60f; cop.v = t.surge; r.update(0.033f, listOf(cop), ev); for (o in r.craft) { o.want?.let { w -> o.route(planner.routeFit(w[0], w[1], w[2], w[3], 2.3f, 1.9f)) }; bow = max(bow, abs(o.boat.pitch)) }; r.noPatrol()
            if (i > 200 && asked == null && r.stage < Raid.Stage.STOPPED) { val w = t.let { b -> r.craft[0].pilot.route }; if (w != null && w.size > 8) { val k = w.size / 4 * 2; if (r.block(w[k], w[k + 1])) { asked = floatArrayOf(w[k], w[k + 1]); tried++; val s = quays.minByOrNull { abs(hypot(it.cx - w[k], it.cy - w[k + 1]) - 90f) }!!; r.close(s.cx, s.cy, 0f, ev) } } } }
        val b = r.craft.firstOrNull { it.police }; if (asked != null && b != null && (hypot(b.boat.x - asked[0], b.boat.y - asked[1]) < 5f || r.craft[0].burst >= 0f || r.stage >= Raid.Stage.STOPPED)) set++ }
    need(tried >= 5) { "only $tried asked for" }; need(set >= tried * 0.7f) { "$set of $tried in place" }; need(bow < 0.2f) { "a bow at $bow" }; "$set of $tried in place, the highest bow ${"%.0f".format(bow * 57.3f)} degrees"
}

fun changeTest(world: WorldMap, points: List<CallPoint>, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) = test("raid: those who have a second boat waiting get into it when nobody is close, once, and go on") {
    val quays = points.filter { p -> (0 until 12).all { world.solid(p.cx + cos(it * 0.52f) * 7f, p.cy + sin(it * 0.52f) * 7f) < 0.15f } }; val planner = RoutePlanner(world); var tried = 0; var over = 0; var on = 0; val why = StringBuilder()
    for (seed in 1..60) { val q = quays[Random(seed * 5L).nextInt(quays.size)]; val r = Raid(world, seed, seed * 131, q.cx, q.cy); r.prepare(1); if (r.men[0].nature != Raid.Nature.CHANGE) continue; tried++; val cop = Raid.Cop(1); val ev = ArrayList<Raid.Ev>(); val trail = ArrayDeque<FloatArray>(); cop.x = q.cx + 120f; cop.y = q.cy; var at = -1; var near = 1e9f; var gap = 0f
        for (i in 0 until 30 * 150) { ev.clear(); val t = r.craft[r.men[0].craft].boat; if (i % 6 == 0) trail.addLast(floatArrayOf(t.x, t.y)); if (r.stage > Raid.Stage.LOADING && trail.size > 30) { val a = trail.removeFirst(); cop.x = a[0]; cop.y = a[1] }; r.update(0.033f, listOf(cop), ev); r.noPatrol(); for (o in r.craft) o.want?.let { w -> o.route(planner.routeFit(w[0], w[1], w[2], w[3], 2.3f, 1.9f)) }
            r.craft.firstOrNull { it.spare }?.let { o -> val g = hypot(o.boat.x - t.x, o.boat.y - t.y); if (g < near) { near = g; gap = hypot(cop.x - t.x, cop.y - t.y) } }
            if (r.men[0].craft != 0 && at < 0) { at = i; over++ }; if (at >= 0 && i == at + 300 && abs(r.craft[r.men[0].craft].boat.surge) > 4f) on++; if (at >= 0 && i > at + 310) break }; why.append(" [$seed ${r.men[0].craft} spare ${near.toInt()} m, cop ${gap.toInt()} m, ${r.stage}]"); need(r.men[0].craft == 0 || r.men[0].craft == 1) { "$seed: in boat ${r.men[0].craft}" } }
    need(tried >= 3) { "only $tried of them" }; need(over * 2 >= tried) { "$over of $tried changed$why" }; "$over of $tried changed boat, $on of them away at speed ten seconds later"
}

/** a gun is in the hand and the other hand on the gun: every body of the game, both guns, standing, on a knee, lowered, turning, firing */
fun rifleTest(assets: java.io.File, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) = test("raid: guns are held: every body, both guns, up, level and down, on a knee, lowered, turning and firing") {
    for (f in listOf("jobs/ambulance/mocap.bin", "jobs/police_mocap.bin", "jobs/walk.bin", "jobs/people.bin", "jobs/police/mocap.bin", "jobs/police/fight.bin")) java.io.File(assets, f).takeIf { it.exists() }?.inputStream()?.use { Mocap.load(it) }
    var second = 0f; var aim = 0f; var n = 0; var gap = 0f
    for (cf in java.io.File(assets, "characters").listFiles()!!.filter { it.name.endsWith(".chr") }.sortedBy { it.name }) { val rig = cf.inputStream().use { BodyRig.read(it) }; if (!rig.ok) continue
        for (arm in Arm.values()) for (mode in 0..4) for (pit in listOf(-0.35f, 0f, 0.3f)) { n++; val b = BodyPose(rig); val f = Fighter(3); val h = GunHold(); val eye = FloatArray(3); val z = FloatArray(3); val y = FloatArray(3); val at = FloatArray(3)
            for (i in 0 until 230) { val yaw = if (mode == 3) sin(i * 0.03f) else 0.6f; f.deck(1 / 60f, -1.95f, 0.58f, 0.36f, yaw, mode == 1, false); if (i > 0) { val e = b.eye; val c = cos(b.yaw); val s = sin(b.yaw); eye[0] = b.x - e[1] * c - e[0] * s; eye[1] = b.y - e[1] * s + e[0] * c; eye[2] = b.z + e[2] }
                if (i > 30) { h.aim(eye, yaw, pit, if (mode == 2) 0f else 1f, if (mode == 4) 0.12f * max(0f, 1f - (i % 12) / 8f) else 0f, -1f, 1f, arm, true, mode == 1, 1 / 60f); h.into(f.act) }; b.update(f.act, 1 / 60f, 1f)
                if (i > 30) { val w = floatArrayOf(h.gun[0], h.gun[1], h.gun[2]); b.handTurn(1, z, y); h.hang(b.hands[1], z, y, 1 / 60f); val p = b.hands[1]; if (i > 160) { h.fore(at); val d = hypot(hypot(b.hands[0][0] - at[0], b.hands[0][1] - at[1]), b.hands[0][2] - at[2]); if ((d > second || mode == 1 && arm == Arm.RIFLE && pit == -0.35f && "jorge" in cf.name && i % 10 == 0) && System.getenv("SAY") != null) println("$arm mode $mode pit $pit i $i ${cf.name} d $d settle ${b.settling}"); second = max(second, d); val aw = acos((w[0] * h.gun[0] + w[1] * h.gun[1] + w[2] * h.gun[2]).coerceIn(-1f, 1f)); if (aw > 0.16f && System.getenv("SAY") != null) println("AIM $arm mode $mode pit $pit i $i ${cf.name} ${aw * 57.3f} settle ${b.settling}"); aim = max(aim, acos((w[0] * h.gun[0] + w[1] * h.gun[1] + w[2] * h.gun[2]).coerceIn(-1f, 1f)))
                    gap = max(gap, abs(hypot(hypot(h.gun[12] - p[0], h.gun[13] - p[1]), h.gun[14] - p[2]) - hypot(GunHold.PALM_Z, GunHold.PALM_X))) } } } } }
    need(gap < 0.001f) { "the gun is ${gap * 100} cm out of the hand" }; need(second < 0.06f) { "the second hand is ${second * 100} cm off" }; need(aim < 0.16f) { "the barrel is ${aim * 57.3f} degrees off" }
    "$n holds: the gun never out of the hand, the second hand at most ${"%.1f".format(second * 100)} cm from its place, the barrel ${"%.0f".format(aim * 57.3f)} degrees from the aim"
}

/** a friend's launch tied at either station: along the planks, round whoever stands there, over the rail, into your place */
fun gangwayTest(test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) = test("raid: a friend tied at a station is boarded on foot: on the planks to the rail, round whoever is there, no faster than a walk") {
    var top = 0f; var long = 0f; var near = 9f; var n0 = 0
    for (s in Station.sites) for (back in listOf(false, true)) for (who in -1..8) { val q = s.world(s.launch); val h = q[2] + (if (back) PI.toFloat() else 0f); val w = Gangway.at(q[0], q[1], h, 0f); need(w != null) { "${s.id}: no way aboard" }; need(Gangway.at(q[0], q[1], h, 3f) == null && Gangway.at(q[0] + 30f, q[1], h, 0f) == null) { "${s.id}: a way onto a boat that isn't there" }
        val to = floatArrayOf(q[0] - cos(h) * 1.95f, q[1] - sin(h) * 1.95f, 0.36f + 1.62f); val o = FloatArray(3); w!!.eye(to, o); val x0 = o[0]; val y0 = o[1]; val ex = s.wx(s.step[0] - 1.95f * cos(h - q[2]), s.step[1]); val ey = s.wy(s.step[0] - 1.95f * cos(h - q[2]), s.step[1])
        // somebody on the straight way, or beside it
        val f = 0.25f + 0.2f * (who % 3); val sd = (who / 3 - 1) * 0.35f; val l = hypot(ex - x0, ey - y0); val men = if (who < 0) emptyList() else listOf(floatArrayOf(x0 + (ex - x0) * f - (ey - y0) / l * sd, y0 + (ey - y0) * f + (ex - x0) / l * sd)); var p: FloatArray? = null; var n = 0; n0++
        while (!w.done && n++ < 1500) { w.step(1 / 60f, men); w.eye(to, o); if (!w.over) need(w.ashore(o)) { "${s.id}: off the planks at ${w.t}" }; for (m in men) near = min(near, hypot(o[0] - m[0], o[1] - m[1])); p?.let { val v = hypot(hypot(o[0] - it[0], o[1] - it[1]), o[2] - it[2]) * 60f; top = max(top, v) }; p = o.copyOf() }
        need(w.done && hypot(o[0] - to[0], o[1] - to[1]) < 0.05f && abs(o[2] - to[2]) < 0.02f) { "${s.id}: not in place" }; long = max(long, n / 60f) }
    need(top < 4f) { "$top m/s" }; need(near > 0.55f) { "through somebody: $near m" }; "$n0 ways, at most ${"%.1f".format(long)} s and ${"%.1f".format(top)} m/s, never nearer than ${"%.2f".format(near)} m to anybody"
}

/** a berth for each: everybody starts in the same second, on bad lines; and the berths themselves */
fun berthTests(world: WorldMap, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) {
    fun box(q: FloatArray, r: FloatArray) = (-4..4).any { i -> (-1..1).any { j -> val x = r[0] + cos(r[2]) * i * 1.02f - sin(r[2]) * j * 1.28f - q[0]; val y = r[1] + sin(r[2]) * i * 1.02f + cos(r[2]) * j * 1.28f - q[1]; abs(x * cos(q[2]) + y * sin(q[2])) < 4.1f && abs(-x * sin(q[2]) + y * cos(q[2])) < 1.28f } }
    test("berths: each station has several for the launches: in the water, off the pontoon, clear of each other, of the seized boats and of the neighbours on the way out") {
        val said = ArrayList<String>()
        for (s in Station.sites) { val l = Station.berths(s, world).map { s.world(it) }; need(l.size >= 12) { "${s.id}: ${l.size}" }; val held = s.seized.map { s.world(it) }
            for ((n, q) in l.withIndex()) { for (i in -4..4) for (j in -1..1) { val x = q[0] + cos(q[2]) * i - sin(q[2]) * j * 1.2f; val y = q[1] + sin(q[2]) * i + cos(q[2]) * j * 1.2f; need(world.solid(x, y) < 0.3f) { "${s.id} $n ashore" }; if (n > 0) need(s.blocks().none { b -> val dx = x - b[0]; val dy = y - b[1]; abs(dx * cos(b[2]) + dy * sin(b[2])) < b[3] && abs(-dx * sin(b[2]) + dy * cos(b[2])) < b[4] }) { "${s.id} $n in the pontoon" } }
                for ((m, r) in l.withIndex()) if (m != n) need(!box(q, r) && !box(r, q)) { "${s.id}: $n in $m" }; for (h in held) need(!box(q, h) && !box(h, q)) { "${s.id}: $n in a seized boat" }
                // out sideways, as Mooring.pushOff does, with everybody else in their berths
                if (n < 5) for (k in 0..10) { val o = Mooring.pushOff(k / 10f); val p = floatArrayOf(q[0] - sin(s.rot) * o[0], q[1] + cos(s.rot) * o[0], q[2] + o[1]); for (m in 0 until 5) if (m != n) need(!box(p, l[m]) && !box(l[m], p)) { "${s.id}: leaving $n touches $m" }; for (h in held) need(!box(p, h)) { "${s.id}: leaving $n touches a seized boat" } } }
            said.add("${s.id} ${l.size}") }
        said.joinToString() }
    test("berths: up to eight officers starting in the same second each get their own, bad lines or not; one who leaves or drops out gives his back") {
        var most = 0
        for (seed in 1L..40L) { val n = 2 + (seed % 7).toInt(); val m = Mates(seed + 500, n, if (seed % 2 == 0L) 0.002 else 0.0); while (m.all.any { !it.post.ready }) m.step(); val got = HashMap<Int, Int>(); val s = (seed % 2).toInt()
            for ((i, p) in m.all.withIndex()) p.berths.want(s, (0 until 12).toList(), { false }) { b -> got[i] = b?.n ?: -1 }; var k = 0; while (got.size < n && k++ < 400) { m.step(); for (p in m.all) p.berths.tick() }
            need(got.size == n && got.values.toSet().size == n && got.values.none { it < 0 }) { "$seed: $got" }; most = max(most, k); m.step(60); val hold = m.all[0].post.under("berth/").associate { it.topic to it.owner }; need(hold.size == n) { "$seed: ${hold.size} held by $n" }
            val g = m.all[0]; val was = g.berths.mine!!; g.berths.drop(); m.step(if (seed % 2 == 0L) 200 else 20); need(m.all[1].berths.holder(s, was.n) == 0) { "$seed: still held" }; if (n > 2) { val d = m.all[2]; val w = d.berths.mine!!; d.gone = true; d.cut(1e12); m.step(200); need(m.all[1].berths.holder(s, w.n) == 0) { "$seed: held by one who is gone" } } }
        "40 stations full of people, the slowest had to wait ${"%.1f".format(most * 0.033f)} s" }
    test("crew: in the game: from the yes on nobody sees a boat of whoever is carried; when the driver leaves or drops out they are told, once, and no one is left aboard") {
        for (seed in 1L..20L) { val m = Mates(seed + 900, 3, if (seed % 3 == 0L) 0.001 else 0.0, false); while (m.all.any { !it.post.ready }) m.step(); val (d, a, b) = m.all; fun cards(of: Mates.P) = m.all.filter { it !== of }.map { Card(it.me, it.n + 1, "", Role.OFFICER, if (it.crews.state == Crews.State.SEATED) it.crews.id else "", "", "", 1f, 0f, 0f) }
            a.crews.ask(d.me); var i = 0; while (d.crews.asks.isEmpty() && i++ < 300) m.step(); repeat(900) { d.crews.hold(); m.step() }; need(a.crews.state == Crews.State.ASKED && d.crews.asks.size == 1) { "$seed: a question that had to wait half a minute is gone: ${a.crews.state}" }; d.crews.reply(d.crews.asks[0], true, "", ""); i = 0
            while (a.crews.state != Crews.State.SEATED && i++ < 300) m.step(); need(a.crews.state == Crews.State.SEATED) { "$seed: ${a.crews.state}" }; m.step(8); for (p in listOf(d, b)) need(2 in Crews.carried(p.post, cards(p).map { c -> Card(c.who, c.seat, "", c.role, "", "", "", 1f, 0f, 0f) })) { "$seed: seen as a boat by ${p.n}" }
            if (seed % 2 == 0L) d.crews.leave() else { d.gone = true; d.cut(1e12) }; i = 0; while (a.crews.state != Crews.State.ALONE && i++ < 600) m.step(); need(a.crews.state == Crews.State.ALONE && a.evs.count { it is Crews.Ev.Over } == 1 && a.crews.own.isEmpty()) { "$seed: ${a.crews.state}, ${a.evs.size}" }; m.step(150); need(b.post.under("crew/").isEmpty()) { "$seed: something left: ${b.post.under("crew/").map { it.topic }}" } }
        "20 rides" }
}

/** the arrest itself with several phones: one officer for each man, one at a time on a boat, the same on every phone, never for ever - also when whoever does it goes away, or the boats come apart */
fun arrestTest(world: WorldMap, points: List<CallPoint>, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) = test("raid: the arrest aboard their boat: one officer for each, one at a time, the same on every phone, and it always ends") {
    val quays = points.filter { p -> (0 until 12).all { world.solid(p.cx + cos(it * 0.52f) * 7f, p.cy + sin(it * 0.52f) * 7f) < 0.15f } }; var done = 0; var npc = 0; var pat = 0; var again = 0; var longest = 0; var late = 0f; var apart = 0; var gone = 0; val whyA = StringBuilder()
    for (seed in 1L..12L) { val n = 1 + (seed % 3).toInt(); val b = Beat(world, seed + 700, n, if (seed % 4 == 0L) 0.0009 else 0.0); for (p in quays) b.points.add(floatArrayOf(p.cx, p.cy)); val q = quays[Random(seed * 17).nextInt(quays.size)]; repeat(n) { b.Phone(it, seed * 700 + it).also { p -> p.cop.x = q.cx + 160f + it * 12f; p.cop.y = q.cy; p.raids.clerk = it == 0; p.full = seed != 12L; p.drift = seed % 5 == 0L } }
        while (b.all.any { !it.post.ready }) b.step(); b.all[0].raids.report(7, q.name, q.cx, q.cy, seed.toInt()); var k = 0; while (k++ < 300 && b.all.any { it.raids.offers.isEmpty() }) b.step(); for (p in b.all) p.raids.answer(p.raids.offers[0]); var i = 0; var left = false; val was = HashMap<Int, Raid.Does>()
        while (i++ < 30 * 900 && b.all.any { !it.gone && it.raids.cases.firstOrNull()?.raid?.stage != Raid.Stage.CLOSED }) { b.step(); val boss = b.all.firstOrNull { !it.gone && it.raids.cases.any { c -> c.boss } }?.raids?.cases?.firstOrNull()?.raid ?: continue; val on = boss.men.filter { it.does == Raid.Does.TAKEN }
            need(on.map { it.by }.toSet().size == on.size) { "$seed: one officer for two" }; need(on.map { it.craft }.toSet().size == on.size) { "$seed: two at once on a boat" }
            for (m in boss.men) { if (was[m.n] == Raid.Does.TAKEN && m.does == Raid.Does.HANDS) { again++; whyA.append(" $seed") }; if (m.does == Raid.Does.TAKEN) need(m.t < m.course + 1f) { "$seed: stuck at ${m.t}" }; was[m.n] = m.does }
            for (p in b.all) if (!p.gone && p.id != 0 && b.now - p.back > 5000) p.raids.cases.firstOrNull()?.raid?.men?.forEach { m -> val o = boss.men[m.n]; if (m.does == Raid.Does.TAKEN && o.does == Raid.Does.TAKEN && o.t > 2f) late = max(late, abs(o.t - m.t)) }
            if (!left && n > 1 && seed % 2 == 0L) on.firstOrNull { it.t > 12f }?.let { m -> b.all.firstOrNull { it.post.me == m.by && b.all.count { x -> !x.gone } > 1 }?.let { left = true; gone++; it.gone = true; b.room.leave(it.id) } } }
        longest = max(longest, i / 30); val r = b.all.first { !it.gone }.raids.cases.firstOrNull()?.raid; need(r != null && r.stage == Raid.Stage.CLOSED) { "$seed: ${r?.stage} after ${i / 30} s ${r?.men?.map { "${it.does} ${it.by} ${it.t.toInt()}" }}" }
        for (m in r!!.men) if (m.does == Raid.Does.CUFFED) { if (m.by == Raid.NPC) npc++ else if (r.patrolOf(m.by) != null) pat++ else done++ } }
    need(done > 6) { "only $done by an officer, $pat by patrols, $npc without" }; "$done by officers, $pat by a patrol that came alongside, $npc in the dark; $gone officers gone in the middle, $again started again (night$whyA); the phones ${"%.2f".format(late)} s apart at most; the longest night $longest s"
}
/** over to the other boat: only from beside her, slowly, never far from both boats; every way of crossing */
fun hopTest(world: WorldMap, points: List<CallPoint>, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) = test("raid: they change boat on foot: only side by side and nearly still, nobody leaves the two boats, a short jump ends in the water") {
    val quays = points.filter { p -> (0 until 12).all { world.solid(p.cx + cos(it * 0.52f) * 7f, p.cy + sin(it * 0.52f) * 7f) < 0.15f } }; val planner = RoutePlanner(world); val how = IntArray(4); var fast = 0f; var wide = 0f; var jump = 0f
    for (seed in 1..90) { val q = quays[Random(seed * 5L).nextInt(quays.size)]; val r = Raid(world, seed, seed * 131, q.cx, q.cy); r.prepare(1); if (r.men[0].nature != Raid.Nature.CHANGE) continue; val cop = Raid.Cop(1); val ev = ArrayList<Raid.Ev>(); val trail = ArrayDeque<FloatArray>(); cop.x = q.cx + 120f; cop.y = q.cy; val last = HashMap<Int, FloatArray>(); var end = -1
        for (i in 0 until 30 * 200) { ev.clear(); val t = r.craft[r.men[0].craft].boat; if (i % 6 == 0) trail.addLast(floatArrayOf(t.x, t.y)); if (r.stage > Raid.Stage.LOADING && trail.size > 30) { val a = trail.removeFirst(); cop.x = a[0]; cop.y = a[1] }
            val x0 = r.craft.map { floatArrayOf(it.boat.x, it.boat.y) }; r.update(0.033f, listOf(cop), ev); r.noPatrol(); for (o in r.craft) o.want?.let { w -> o.route(planner.routeFit(w[0], w[1], w[2], w[3], 2.3f, 1.9f)) }
            for (m in r.men) if (m.does == Raid.Does.HOP) { val a = r.craft[m.craft]; val o = r.craft[m.to]; if (m.t < 0.05f) { how[m.how]++; last.remove(m.n) }; for (c in listOf(a, o)) { fast = max(fast, hypot(c.boat.x - x0[c.n][0], c.boat.y - x0[c.n][1]) / 0.033f) }
                val dx = o.boat.x - a.boat.x; val dy = o.boat.y - a.boat.y; val ap = abs(-dx * sin(a.boat.heading) + dy * cos(a.boat.heading)) - a.beam / 2f - o.beam / 2f; wide = max(wide, ap); val h = Hop(m.how); val sp = r.spot(m); val ca = cos(a.boat.heading); val sa = sin(a.boat.heading); val fl = max(0.18f, o.seat[2] - 0.46f)
                val pl = Hop.Place(sp[0], sp[1], sp[2], a.beam / 2f, a.rail, m.side, Pilot.wrap(o.boat.heading - a.boat.heading), o.beam / 2f, o.rail, fl, o.seat, true) { x, y, z -> val w = r.world(o, x, y, z); val ex = w[0] - a.boat.x; val ey = w[1] - a.boat.y; floatArrayOf(ex * ca + ey * sa, -ex * sa + ey * ca, z) }
                h.pose(m.t, pl, 0f); val p = floatArrayOf(h.act.x, h.act.y); last[m.n]?.let { l -> if (m.t > 0.1f) jump = max(jump, hypot(p[0] - l[0], p[1] - l[1]) / 0.033f) }; last[m.n] = p }
            if (r.men[0].craft != 0 && end < 0) end = i; if (end >= 0 && i > end + 60) break } }
    need(how.sum() > 3) { "only ${how.sum()} went over" }; need(fast < 0.8f) { "a boat at $fast m/s while they cross" }; need(wide < 1.7f) { "$wide m of water between them" }; need(jump < 7f) { "he moves at $jump m/s" }
    "${how[0]} step over, ${how[1]} jump, ${how[2]} climb, ${how[3]} fall in; the boats at most ${"%.2f".format(fast)} m/s and ${"%.2f".format(wide)} m apart, nobody faster than ${"%.1f".format(jump)} m/s"
}

/** the seized boat's journey (core/Convoy): from all over the city to both stations, as the game plans it */
fun convoyTests(world: WorldMap, points: List<CallPoint>, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) {
    test("convoy: it gets there, on the water, and nothing jumps") {
        val planner = RoutePlanner(world); val r = Random(11); val l = points.filter { p -> (0 until 10).all { k -> world.solid(p.cx + cos(k * 0.628f) * 8f, p.cy + sin(k * 0.628f) * 8f) < 0.1f } }.shuffled(r).take(12); var n = 0; var wet = 0; var all = 0; var turnMost = 0f; var stepMost = 0f; var near = 99f; var long = 0f; val slow = ArrayList<String>(); var bytes = 0; var ms = 0L; var touch = 0; var ways = 0f; var hits = 0f; val spots = LinkedHashSet<String>(); val cause = java.util.TreeMap<String, Int>()
        for ((i, p) in l.withIndex()) { val h = Raid.bow(world, p.cx, p.cy); val spec = BoatModels.ALL.first { it.id == Raid.BOATS[i % Raid.BOATS.size] }; val si = i % 2; val s = Station.sites[si]; val a = h + 2.2f + i; val from = floatArrayOf(p.cx + cos(a) * 9f, p.cy + sin(a) * 9f, a + PI.toFloat()); if (world.solid(from[0], from[1]) > 0.1f) continue
            val to = s.world(StationLife.seizedAt(s, if (si == 0) 1 else 2, spec.lengthM, spec.beamM)); val pr = listOf(Convoy.Prize(0, floatArrayOf(p.cx, p.cy, h), to, spec.lengthM, spec.beamM)); val end = Convoy.before(si, world); need(end != null) { "no water before ${s.name}" }
            val w = Convoy.route(from, pr, end!!, { x, y, u, v -> planner.routeFit(x, y, u, v, 2.6f, 2.1f) }, if (System.getenv("BAND") == "0") null else world) { x, y -> world.solid(x, y) } ?: continue; val t0 = System.nanoTime(); val c0 = Convoy(7, 1000.0, si, 1, from, w, s.world(s.launch), pr, listOf(intArrayOf(0, 0), intArrayOf(1, 0)), 5); ms = max(ms, (System.nanoTime() - t0) / 1000000); val b = c0.write(); bytes = max(bytes, b.size); val c = Convoy.read(b)!!; val c1 = Convoy.read(c.write())!!; need(abs(c.ends - c1.ends) < 0.001f) { "${c.ends} ${c1.ends}" }
            n++; long = max(long, c.arrives); val o = FloatArray(4); val q = FloatArray(4); val was = Array(2) { FloatArray(4) }; var t = 0f; var first = true; var hit = 0
            while (t < c.ends) { for (k in 0..1) { c.pose(k, t, o); if (!first) { val v0 = hypot(o[0] - was[k][0], o[1] - was[k][1]) / 0.1f; if (v0 > 9f) cause.merge("fast$k ${c.phase(t)}", 1, Int::plus); stepMost = max(stepMost, hypot(o[0] - was[k][0], o[1] - was[k][1]) / 0.1f); turnMost = max(turnMost, abs(Pilot.wrap(o[2] - was[k][2])) / 0.1f) }; o.copyInto(was[k]); val hl = (if (k == 0) 4.1f else spec.lengthM / 2f) * 0.9f; val hb = (if (k == 0) 1.25f else spec.beamM / 2f) * 0.8f; if (t < c.arrives) for (u in -2..2) for (v in intArrayOf(-1, 1)) { all++; val x = o[0] + cos(o[2]) * hl * u / 2f - sin(o[2]) * hb * v; val y = o[1] + sin(o[2]) * hl * u / 2f + cos(o[2]) * hb * v; if (world.solid(x, y) > 0.6f) { wet++; hit++; if (hit % 60 == 1) spots.add("$si$k:${x.toInt()},${y.toInt()}") } } }
                // the two never lie in each other
                c.pose(0, t, o); c.pose(1, t, q); var d = 99f; for (u in -3..3) for (v in -3..3) d = min(d, hypot(o[0] + cos(o[2]) * 1.0f * u - q[0] - cos(q[2]) * spec.lengthM / 6.6f * v, o[1] + sin(o[2]) * 1.0f * u - q[1] - sin(q[2]) * spec.lengthM / 6.6f * v)); if (d < near) near = d; if (d < 1.9f && t > 0f) { touch++; cause.merge("${c.phase(t)} ${if (c.phase(t) == Convoy.Phase.WAY) (if (t < c.pulls + 25f) "start" else "on") else ""} $si", 1, Int::plus) }; first = false; t += 0.1f }
            if (hit > 40) slow.add("${p.name.take(18)}>${s.id} $hit"); run { val f = Navigator.moored; if (f != null) { val seen = HashSet<Int>(); val bs = ArrayList<FloatArray>(); var u = 0f; while (u < c.arrives) { c.pose(0, u, o); val (a1, b1) = world.tileCoords(o[0], o[1]); for (v in -1..1) for (w1 in -1..1) if (seen.add((b1 + v) * 4096 + a1 + w1)) world.tile(a1 + w1, b1 + v)?.let { bs.addAll(f(it)) }; u += 2f }; u = 0f; while (u < c.arrives) { c.pose(0, u, o); val sp = max(0.3f, o[3]); ways += sp * 0.5f; if (bs.any { b1 -> hypot(b1[0] - o[0], b1[1] - o[1]) < b1[3] + 5f && (-3..3).any { k -> val x = o[0] + cos(o[2]) * k * 1.25f - b1[0]; val y = o[1] + sin(o[2]) * k * 1.25f - b1[1]; abs(x * cos(b1[2]) + y * sin(b1[2])) < b1[3] + 0.9f && abs(-x * sin(b1[2]) + y * cos(b1[2])) < b1[4] + 0.9f } }) hits += sp * 0.5f; u += 0.5f } } }
            c.pose(0, c.moored, o); val e = s.world(s.launch); need(hypot(o[0] - e[0], o[1] - e[1]) < 0.1f && abs(sin(o[2] - e[2])) < 0.05f) { "not in the berth" }; c.pose(1, c.moored, o); need(hypot(o[0] - to[0], o[1] - to[1]) < 0.1f) { "the boat not in its berth" } }
        val say = "$n journeys, the longest ${long.toInt()} s, ${wet * 100f / max(1, all)}% of the hull's points in a wall, at most ${"%.1f".format(stepMost)} m/s, ${"%.2f".format(turnMost)} rad/s, through moored boats ${hits.toInt()} of ${ways.toInt()} m, nearest hulls ${"%.2f".format(near)} m ($touch frames under 1.9: $cause), $bytes bytes, $ms ms $slow $spots"; need(n >= 8 && wet < all / 200 && stepMost < 9f && turnMost < 1.6f) { say }; say }
}
