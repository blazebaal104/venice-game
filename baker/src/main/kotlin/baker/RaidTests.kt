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
        val post = Post(secret); val up = ArrayDeque<Pair<Double, ByteArray>>(); val down = ArrayDeque<Pair<Double, ByteArray>>(); var id = 0; var back = 0.0; var gone = false; var dead = false
        val raids = Raids(world, post) { now }; var paid = 0; val cop = Raid.Cop(post.me); val trail = ArrayDeque<FloatArray>(); var fire = 1f; var bosses = 0; var wasBoss = false; val planner = RoutePlanner(world); val outs = ArrayList<Raid.Ev>()
        fun open() { id = ++seats; val mine = id; up.clear(); down.clear(); post.linked { b -> if (id == mine) up.addLast(late(up) to b) }; room.join(id, post.secret, post.epoch, post.heard) { b -> if (id == mine) down.addLast(late(down) to b) } }
        fun cut(ms: Double) { if (id == 0) return; room.leave(id); id = 0; post.linked(null); up.clear(); back = now + ms }
        /** sails where they sailed a moment ago, shoots at the engine, arrests who gives up */
        fun play(dt: Float) {
            val c = raids.mine; val r = c?.raid
            if (r != null && r.craft.isNotEmpty()) {
                val t = r.craft.filter { q -> !q.police && !q.empty && r.men.any { it.craft == q.n && !it.out } }.let { l -> l.getOrNull(n % max(1, l.size)) }
                if (t != null) { val b = t.boat; if (trail.isEmpty() || hypot(trail.last()[0] - b.x, trail.last()[1] - b.y) > 60f) trail.clear(); trail.addLast(floatArrayOf(b.x, b.y)); if (trail.size > 90 + n * 25) trail.removeFirst()
                    val a = trail.first(); val d = hypot(a[0] - cop.x, a[1] - cop.y); val v = min(d / dt, 27f); cop.v = v; if (d > 0.01f) { cop.h = atan2(a[1] - cop.y, a[0] - cop.x); cop.x += (a[0] - cop.x) / d * v * dt; cop.y += (a[1] - cop.y) / d * v * dt }
                    fire -= dt; if (fire <= 0f && r.stage >= Raid.Stage.SHOOTOUT && hypot(b.x - cop.x, b.y - cop.y) < 90f && t.burst < 0f) { fire = 1.6f; if (rnd.nextFloat() < 0.7f) raids.hitMotor(c, t.n, 0.12f) } }
                r.arrestable(cop.x, cop.y, 0f)?.let { if (fire <= 0f) { fire = 1f; raids.cuff(c, it.n) } }
            }
            raids.tick(dt, { w -> all.firstOrNull { it.post.me == w && !it.gone && it.id != 0 }?.cop }) { paid++ }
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
            p.post.pump(); p.play(0.033f) }
        room.tick() }
}

fun raidTests(world: WorldMap, points: List<CallPoint>, test: (String, () -> String) -> Unit, need: (Boolean, () -> String) -> Unit) {
    val quays = points.filter { p -> (0 until 12).all { world.solid(p.cx + cos(it * 0.52f) * 7f, p.cy + sin(it * 0.52f) * 7f) < 0.15f } }
    fun beat(seed: Long, n: Int, cuts: Double) = Beat(world, seed, n, cuts).also { b -> for (p in quays) b.points.add(floatArrayOf(p.cx, p.cy)); val q = quays[Random(seed).nextInt(quays.size)]; repeat(n) { b.Phone(it, seed * 100 + it).also { p -> p.cop.x = q.cx + 160f; p.cop.y = q.cy; p.raids.clerk = it == 0 } }
        while (b.all.any { !it.post.ready }) b.step(); b.all[0].raids.report(7, q.name, q.cx, q.cy, seed.toInt()); var k = 0; while (k++ < 200 && b.all.any { it.raids.offers.isEmpty() }) b.step() }
    test("raid: alone it is one robber and one boat, it always ends, and it is paid once") {
        val how = HashMap<String, Int>(); var longest = 0f
        for (seed in 1L..14L) { val b = beat(seed, 1, 0.0); val p = b.all[0]; need(p.raids.offers.size == 1) { "$seed: not offered" }; p.raids.answer(p.raids.offers[0]); var i = 0; while (i < 30 * 900 && p.raids.cases.firstOrNull()?.raid?.stage != Raid.Stage.CLOSED) { b.step(); i++ }
            val r = p.raids.cases.firstOrNull()?.raid; need(r != null && r.stage == Raid.Stage.CLOSED) { "$seed: still ${r?.stage} after ${i / 30} s: ${r?.men?.map { "${it.nature} ${it.does} ${it.nerve}" }}" }; need(r!!.men.size == 1 && r.craft.count { !it.police } == 1) { "$seed: ${r.men.size} men" }
            repeat(40) { b.step() }; val esc = r.men.all { it.does == Raid.Does.GONE }; need(p.paid == (if (esc) 0 else 1)) { "$seed: paid ${p.paid}, ${r.men.map { it.does }}" }; how.merge("${r.men[0].nature} ${r.men[0].does}", 1, Int::plus); longest = max(longest, i / 30f) }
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
