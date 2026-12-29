package baker

import com.blazebaal.venice.core.*
import java.io.File
import java.util.Random
import kotlin.math.*
import kotlin.math.hypot

/** the room's rules about the traffic, as in tools/play/room.js, and the line to each phone: late, uneven, now and then stuck for a while (what a lost packet does to a TCP line) */
private class Room(val world: WorldMap, val cat: BoatCatalog, val lag: Double, val jitter: Double, val stall: Double, val seed: Long, hour: Float = 10f) {
    inner class Peer(val id: Int, val run: NpcRunner, val off: Double) { var x = 0f; var y = 0f; var h = 0f; var v = 0f; var on = true; var awake = true; val up = ArrayList<Pair<Double, List<TrafficNote>>>(); val down = ArrayList<Pair<Double, List<TrafficNote>>>(); var upAt = 0.0; var downAt = 0.0; var bytes = 0L; val hist = ArrayList<FloatArray>()
        val o = ArrayList<FloatArray>(); val i = ArrayList<Int>(); val s = ArrayList<FloatArray>(); fun see(): Map<Int, FloatArray> { run.sample(o, i, s, Long.MAX_VALUE / 2); return i.indices.associate { i[it] to floatArrayOf(o[it][0], o[it][1], o[it][2], o[it][4], s[it][0], s[it][1] / 2f, o[it][3]) } } }
    class Has(var owner: Int, var n: TrafficNote, var at: Double, var until: Double = 0.0)
    var now = 1.7980e12; val hr = hour; val peers = ArrayList<Peer>(); val out = HashMap<Int, Has>(); val rnd = Random(seed); var refusedN = 0
    private fun late(prev: Double) = max(prev, now + lag + rnd.nextDouble() * jitter + (if (rnd.nextDouble() < stall) 900.0 else 0.0))
    fun join(x: Float, y: Float, net: Boolean = true): Peer { val r = NpcRunner(world, cat, emptyList(), seed * 31 + peers.size); r.atOnce = true; r.hour = hr; val p = Peer(peers.size + 1, r, (rnd.nextDouble() - .5) * 50); p.x = x; p.y = y; r.clock = { now + p.off }; if (net) { r.myId = p.id; r.tell = { l -> p.bytes += 2 + 27 * l.size; p.upAt = late(p.upAt); p.up.add(p.upAt to l) } }
        peers.add(p); if (net) send(p, out.values.map { own(it) }); return p }
    private fun own(h: Has) = TrafficNote(h.n.id, h.n.op, h.n.stamp, h.n.a, h.n.b, h.n.c, h.n.d, h.owner)
    private fun send(p: Peer, l: List<TrafficNote>) { if (!p.on || l.isEmpty()) return; p.bytes += 2 + 28 * l.size; p.downAt = late(p.downAt); p.down.add(p.downAt to l) }
    private fun all(l: List<TrafficNote>, but: Int) { for (p in peers) if (p.id != but) send(p, l) }
    private fun letGo(h: Has) { h.n = TrafficNote(h.n.id, TrafficNote.BACK, now, 0f, 1f, 0f, 0f); h.owner = 0; h.until = now + 12_000; all(listOf(own(h)), -1) }
    fun leave(p: Peer) { p.on = false; p.up.clear(); for (h in out.values) if (h.owner == p.id) letGo(h) }
    fun tick(dt: Double) { now += dt
        for (p in peers) { while (p.up.isNotEmpty() && p.up[0].first <= now) { val (_, l) = p.up.removeAt(0); val on = ArrayList<TrafficNote>(); for (n in l) { val h = out[n.id]
            if (n.op == TrafficNote.HIT) { if (h != null && h.owner > 0 && h.owner != p.id) send(peers[h.owner - 1], listOf(TrafficNote(n.id, n.op, n.stamp, n.a, n.b, n.c, n.d, h.owner))); continue }
            if (n.op != TrafficNote.BACK) { if (h != null && h.owner > 0 && h.owner != p.id && !(n.op == TrafficNote.FREE && h.n.op == TrafficNote.HOLD)) { refusedN++; send(p, listOf(own(h))); continue }; val e = Has(p.id, n, now); out[n.id] = e; on.add(own(e)) }
            else if (h != null && h.owner == p.id) { h.owner = 0; h.n = n; h.until = now + 12_000; on.add(own(h)) } }; if (on.isNotEmpty()) all(on, p.id) }
            while (p.down.isNotEmpty() && p.down[0].first <= now) p.run.hear(p.down.removeAt(0).second) }
        for (h in out.values.toList()) if (h.owner > 0 && now - h.at > 3000) letGo(h) else if (h.owner == 0 && now > h.until) out.remove(h.n.id)
        for (p in peers) { p.hist.add(floatArrayOf(p.x, p.y, p.h, p.v)); if (p.hist.size > 5) p.hist.removeAt(0) }
        for (p in peers) if (p.on && p.awake) { p.run.input(p.x, p.y, p.h, p.v, if (p.run.tell == null) emptyList() else peers.filter { it !== p && it.on && it.run.tell != null }.map { val q = it.hist[0]; floatArrayOf(q[0], q[1], q[2], cos(q[2]) * q[3], sin(q[2]) * q[3]) }); p.run.step(now + p.off) } }
}

/** The traffic round the players (core/NpcRunner, NpcHelm): that there is some everywhere, that it moves like boats, minds people, and that several phones see the same. */
private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }
internal fun trafficTests(assets: File, put: (String, () -> String) -> Unit) {
    // what lies in the water is everybody's: ours while a test of ours runs, then as it was
    val O = Obstacles
    fun things() = listOf(O.stops, O.bridges, O.landmarkBridges, O.headroom, O.reserved, O.moored, O.boats)
    fun set(l: List<List<FloatArray>>) { O.stops = l[0]; O.bridges = l[1]; O.landmarkBridges = l[2]; O.headroom = l[3]; O.reserved = l[4]; O.moored = l[5]; O.boats = l[6] }
    var ours: List<List<FloatArray>>? = null; val water by lazy { Waters(assets) }
    fun test(name: String, f: () -> String) = put(name) { val was = things(); try { water; ours?.let { set(it) } ?: run { ours = things() }; f() } finally { set(was) } }
    val cat by lazy { water.catalog }; val world by lazy { water.world }; val tied by lazy { FleetBake.moored(cat) }
    fun moor(x: Float, y: Float) { val l = ArrayList<FloatArray>(); val (tx, ty) = world.tileCoords(x, y); for (i in tx - 1..tx + 1) for (j in ty - 1..ty + 1) world.tile(i, j)?.let { l.addAll(tied(it)) }; Obstacles.moored = l }
    class Spot(val name: String, val x: Float, val y: Float, val city: Boolean)
    val spots = listOf(Spot("Rialto", -330f, 380f, true), Spot("Bacino", 400f, -300f, true), Spot("Cannaregio", -600f, 1000f, true), Spot("Giudecca", -900f, -560f, true), Spot("Murano", 1300f, 2300f, true), Spot("laguna nord", 2200f, 3400f, false), Spot("laguna sud", -1500f, -1800f, false), Spot("verso il Lido", 2300f, -900f, false), Spot("Certosa", 2500f, 700f, false))
    fun wet(x: Float, y: Float): FloatArray { var r = 0f; while (r < 400f) { for (k in 0 until 24) { val a = k * .2618f; val q = floatArrayOf(x + cos(a) * r, y + sin(a) * r); if ((0 until 8).all { world.solid(q[0] + cos(it * .785f) * 9f, q[1] + sin(it * .785f) * 9f) < .1f }) return q }; r += 6f }; return floatArrayOf(x, y) }

    test("traffic: there is some wherever one is, in the city and far out in the lagoon, soon after arriving and always") {
        val o = StringBuilder(); var low = 99.0
        for ((k, s) in spots.withIndex()) { val r = Room(world, cat, 0.0, 0.0, 0.0, 40L + k); val q = wet(s.x, s.y); moor(q[0], q[1]); val p = r.join(q[0], q[1], false); var a = 0; var b = 0; var n = 0; var none = 0; var at10 = 0; var open = 0
            for (i in 0 until 30 * 300) { r.tick(33.3); if (i == 300) at10 = p.see().size; if (i > 900 && i % 30 == 0) { val m = p.see().values.filter { it[3] > .4f }; n++; val c = m.count { hypot(it[0] - p.x, it[1] - p.y) < 300f }; a += c; b += m.size; if (c == 0) none++; open += m.count { var l = 0f; val d = hypot(it[0] - p.x, it[1] - p.y); for (e in 1 until (d / 4f).toInt()) if (world.solid(p.x + (it[0] - p.x) * e * 4f / d, p.y + (it[1] - p.y) * e * 4f / d) > .6f) l += 4f; l < 9f } } }
            o.append("${s.name} %.1f/%.1f/%.1f (after 10 s $at10, nobody near %d%%); ".format(a / n.toFloat(), b / n.toFloat(), open / n.toFloat(), 100 * none / n)); low = min(low, b / n.toDouble()); need(b / n >= (if (s.city) 6 else 7)) { "$o" }; need(at10 >= 4) { "$o" }; need(none * 100 / n < 12) { "$o" } }
        "boats under way within 300 m / within 520 m / with nothing in between, at 10 in the morning: $o" }

    test("traffic: they move like boats: where the bow points, wide turns, no jump, never through a wall or each other, nobody stuck, nobody comes or goes in sight") {
        var turn = 0f; var side = 0f; var jump = 0f; var over = 0; var pairs = 0; var land = 0; var n = 0L; var pivots = 0; var backs = 0; var still = 0; var popped = 0; var gone = 0; var u = 0; var sharp = 0; val why = HashMap<String, Int>(); var jams = 0; var cost = 0L; var steps = 0; var born = 0; var secs = 0.0
        for ((k, s) in spots.withIndex()) { val r = Room(world, cat, 0.0, 0.0, 0.0, 70L + k); val q = wet(s.x, s.y); moor(q[0], q[1]); val p = r.join(q[0], q[1], false); var was = emptyMap<Int, FloatArray>(); val turned = HashMap<Int, ArrayDeque<Float>>(); val slow = HashMap<Int, Int>(); val known = HashSet<Int>()
            for (i in 0 until 30 * 240) { val t0 = System.nanoTime(); r.tick(33.3); if (i > 600) { cost += System.nanoTime() - t0; steps++ }; val m = p.see(); if (i > 240) for ((id, b) in m) { val o = was[id]; val d = hypot(b[0] - p.x, b[1] - p.y)
                    if (o == null) { if (known.add(id)) born++; if (d < 470f) { var l = 0f; for (e in 1 until (d / 5f).toInt()) { val f = e * 5f / d; if (world.solid(p.x + (b[0] - p.x) * f, p.y + (b[1] - p.y) * f) > .6f) l += 5f }; if (l < 30f) popped++ }; continue }
                    known.add(id); n++; secs += .0333; val dx = b[0] - o[0]; val dy = b[1] - o[1]; val go = hypot(dx, dy) / .0333f; jump = max(jump, go); val c = cos(b[2]); val sn = sin(b[2]); val across = abs(dx * sn - dy * c) / .0333f; if (go > .5f) side = max(side, across / go)
                    val w = Traffic.wrap(b[2] - o[2]) / .0333f; turn = max(turn, abs(w)); if (abs(w) > .35f) sharp++; if (go > .8f && go / max(abs(w), 1e-3f) < b[4] * 1.1f) pivots++; if (b[3] < -.2f) backs++
                    val l = turned.getOrPut(id) { ArrayDeque() }; l.addLast(w * .0333f); if (l.size > 240) l.removeFirst(); if (l.size == 240 && abs(l.sum()) > 2.4f) { u++; l.clear() }
                    if (abs(b[3]) < .15f) { val z = slow.merge(id, 1, Int::plus)!!; if (z == 30 * 25) still++ } else slow[id] = 0
                    if (i % 5 == 0) { if (world.solid(b[0], b[1]) > .6f) land++; for ((e, z) in m) if (e > id && hypot(z[0] - b[0], z[1] - b[1]) < 16f) { pairs++; if (Traffic.gap(b[0], b[1], b[2], b[4], b[5], z[0], z[1], z[2], z[4], z[5]) < -.15f) over++ } } }
                for ((id, o) in was) if (id !in m && i > 240) { val d = hypot(o[0] - p.x, o[1] - p.y); if (d < 500f) gone++ }; was = m }
            jams += p.run.ours().sumOf { it.jams } }
        val said = "%.0f boat-minutes, $born boats came: fastest %.1f m/s, sideways at most %.0f%%, turning at most %.0f deg/s (over 20: %.2f%%), tighter than their length %.2f%%, about-turns $u (one every %.0f min), astern %.1f%%, 25 s without moving $still, on land $land, overlapping $over of $pairs, came in sight $popped, went in sight $gone; a step %.2f ms".format(secs / 60, jump, side * 100, turn * 57.3f, sharp * 100f / n, pivots * 100f / n, secs / 60 / max(1, u), backs * 100f / n, cost / 1e6 / steps)
        need(jump < 24f && side < .12f && turn < .6f && land == 0 && over == 0 && popped == 0 && gone == 0 && still <= 3 && u * 20 < secs / 60 && backs * 100 < 4 * n) { said }; said }

    test("traffic: a player in the way, lying there, coming the other way or crossing: they go round him or wait, and never over him") {
        val o = IntArray(3); var hit = 0; var past = 0; var wait = 0; var tried = 0; val rnd = Random(4); var least = 99f; val bad = StringBuilder()
        for (sc in 0 until 45) { val s = spots[sc % spots.size]; val r = Room(world, cat, 0.0, 0.0, 0.0, 200L + sc); val q = wet(s.x, s.y); moor(q[0], q[1]); val p = r.join(q[0], q[1], false); for (i in 0 until 30 * 14) r.tick(33.3)
            // in front of one that is under way
            val b = p.see().entries.filter { it.value[3] > 1.2f }.map { e -> val f = 45f + e.value[3] * 4f; Triple(e.key, floatArrayOf(e.value[0] + cos(e.value[2]) * f, e.value[1] + sin(e.value[2]) * f, e.value[2]), e.value) }.filter { (_, g, _) -> (0 until 8).all { world.solid(g[0] + cos(it * .785f) * 5f, g[1] + sin(it * .785f) * 5f) < .1f } }.randomOrNull(kotlin.random.Random(rnd.nextInt())) ?: continue
            tried++; val kind = sc % 3; val id = b.first; p.x = b.second[0]; p.y = b.second[1]; p.h = b.second[2] + (if (kind == 0) 1.4f else if (kind == 1) PI.toFloat() else -1.57f); if (kind == 2) { p.x -= cos(p.h) * 40f; p.y -= sin(p.h) * 40f }; p.v = if (kind == 0) 0f else 2f; if (p.see().values.any { Traffic.gap(p.x, p.y, p.h, 3.24f, 1.32f, it[0], it[1], it[2], it[4], it[5]) < 6f }) { tried--; continue }; val hx = cos(b.second[2]); val hy = sin(b.second[2]); var ok = false; var t = 0
            for (i in 0 until 30 * 60) { if (p.v > 0f) { val nx = p.x + cos(p.h) * p.v * .0333f; val ny = p.y + sin(p.h) * p.v * .0333f; if (world.solid(nx + cos(p.h) * 5f, ny + sin(p.h) * 5f) < .2f && p.see().values.none { Traffic.gap(nx, ny, p.h, 3.24f, 1.32f, it[0], it[1], it[2], it[4], it[5]) < .3f }) { p.x = nx; p.y = ny } }
                r.tick(33.3); val m = p.see(); for (z in m.values) { if (hypot(z[0] - p.x, z[1] - p.y) > 20f) continue; val g = Traffic.gap(p.x, p.y, p.h, 3.24f, 1.32f, z[0], z[1], z[2], z[4], z[5]); least = min(least, g); if (g < -.1f) { hit++; if (bad.length < 300) bad.append(" $sc/$kind $g") } }
                val z = m[id] ?: run { ok = true; null } ?: break; if ((z[0] - p.x) * hx + (z[1] - p.y) * hy > z[4] + 3f) { ok = true; break }; t = i }
            if (ok) { past++; o[kind]++ } else wait++ }
        need(hit == 0) { "$hit moments of a hull over his:$bad" }; need(past * 10 >= tried * 9) { "$past of $tried got past" }; "$tried meetings, $past past him within a minute (lying ${o[0]}, head on ${o[1]}, crossing ${o[2]}), $wait still waiting; least %.1f m between the hulls".format(least) }

    test("traffic: fast across the lagoon there are always some ahead, and nobody turns up under one's nose") {
        val o = StringBuilder(); for ((k, l) in listOf(floatArrayOf(-1500f, -1500f, 2600f, -1300f), floatArrayOf(1500f, 1500f, 2600f, 3600f), floatArrayOf(1200f, -500f, 3000f, 900f)).withIndex()) { val r = Room(world, cat, 0.0, 0.0, 0.0, 300L + k); val p = r.join(l[0], l[1], false); Obstacles.moored = emptyList(); p.h = atan2(l[3] - l[1], l[2] - l[0]); p.v = 15f; var n = 0; var sum = 0; var none = 0; var pop = 0; var was = emptySet<Int>(); val T = (hypot(l[2] - l[0], l[3] - l[1]) / 15f * 30).toInt()
            for (i in 0 until T) { p.x += cos(p.h) * .5f; p.y += sin(p.h) * .5f; r.tick(33.3); val m = p.see(); if (i > 300) for ((id, b) in m) if (id !in was && hypot(b[0] - p.x, b[1] - p.y) < 440f) { var g = 0f; val d = hypot(b[0] - p.x, b[1] - p.y); for (e in 1 until (d / 5f).toInt()) if (world.solid(p.x + (b[0] - p.x) * e * 5f / d, p.y + (b[1] - p.y) * e * 5f / d) > .6f) g += 5f; if (g < 30f) pop++ }; was = m.keys; if (i > 600 && i % 30 == 0) { n++; val c = m.values.count { cos(atan2(it[1] - p.y, it[0] - p.x) - p.h) > .2f }; sum += c; if (c == 0) none++ } }
            o.append("%.1f ahead (none %d%%), ".format(sum / n.toFloat(), 100 * none / n)); need(pop == 0) { "$pop out of nothing" }; need(sum >= n * 2 && none * 5 < n) { "$o" } }
        "at 54 km/h: $o" }

    test("traffic: four phones on bad lines: the same boats in the same places, each run by one phone, handed over, and going on when somebody leaves or falls asleep") {
        val o = StringBuilder(); var worst = 0f; var mean = 0.0; var cmp = 0L; var miss = 0L; var twice = 0; var jump = 0f; var bytes = 0L; var secs = 0.0; var hand = 0; var lostN = 0; var jumps = 0
        for (sc in 0 until 4) { val s = spots[listOf(1, 0, 5, 3)[sc]]; val r = Room(world, cat, 40.0 + sc * 30, 60.0 + 30 * sc, .003 * sc, 500L + sc); val q = wet(s.x, s.y); moor(q[0], q[1]); val a = r.join(q[0], q[1]); val rnd = Random(sc.toLong()); val far = List(3) { val w = wet(q[0] + (rnd.nextFloat() - .5f) * 500f, q[1] + (rnd.nextFloat() - .5f) * 500f); r.join(w[0], w[1]) }; val was = Array(4) { HashMap<Int, FloatArray>() }; val owner = HashMap<Int, Int>()
            for (i in 0 until 30 * 150) { if (i == 30 * 80) { val kept = a.see().keys; r.leave(far[0]); o.append("one left (${kept.size} in sight), ") }; if (i == 30 * 110) far[1].awake = false
                r.tick(33.3); secs += .0333; val live = r.peers.filter { it.on && it.awake }; val run = HashMap<Int, Int>(); for (p in live) for (b in p.run.ours()) { run.merge(b.id, 1, Int::plus); val w = owner.put(b.id, p.id); if (w != null && w != p.id) hand++ }; if (i > 300) twice += run.values.count { it > 1 }
                if (i < 450 || i in 30 * 80..30 * 90 || i in 30 * 110..30 * 120) { for (p in live) was[p.id - 1].clear(); continue }
                val m = live.map { it to it.see() }; for ((p, l) in m) { val w = was[p.id - 1]; for ((id, b) in l) { w[id]?.let { z -> val g = hypot(b[0] - z[0], b[1] - z[1]) - max(abs(b[3]), abs(z[3])) * .0333f; if (g > .5f) jumps++; jump = max(jump, g) }; w[id] = b } }
                if (i % 6 == 0) for ((id, b) in m[0].second) if (hypot(b[0] - a.x, b[1] - a.y) < 400f) for ((p, l) in m.drop(1)) { if (hypot(b[0] - p.x, b[1] - p.y) > 430f) continue; val z = l[id]; if (z == null) { miss++; continue }; val d = hypot(z[0] - b[0], z[1] - b[1]); worst = max(worst, d); mean += d; cmp++ } }
            bytes += r.peers.sumOf { it.bytes } / 4 }
        val said = "$cmp places compared: %.2f m apart on average, %.1f at most; not there on the other phone %.2f%%; two phones with the same boat for $twice steps in all; handed over $hand times; %d jumps over half a metre (most %.1f m); %.1f KB/s a phone, both ways".format(mean / cmp, worst, miss * 100f / (cmp + miss), jumps, jump, bytes / 1024.0 / secs)
        need(cmp > 20000 && mean / cmp < .6 && miss * 100 < 2 * (cmp + miss) && jumps < 5 && hand > 5) { said }; said }

    test("traffic: the police stop a boat another phone runs, nobody else gets it, and it sails on afterwards; one that is seized is gone for everybody") {
        val r = Room(world, cat, 60.0, 60.0, 0.0, 900L); moor(400f, -300f); val a = r.join(400f, -300f); val b = r.join(520f, -330f); for (i in 0 until 30 * 25) r.tick(33.3); val id = b.run.ours().firstOrNull { it.v > 1f && hypot(it.x - a.x, it.y - a.y) < 420f && (-4..14).all { k -> world.solid(it.x + k, it.y) < .3f } }?.id ?: a.see().entries.first { (_, z) -> (-4..14).all { k -> world.solid(z[0] + k, z[1]) < .3f } }.key; val q = a.see()[id]!!
        a.run.take(id); for (i in 0 until 30 * 8) { val t = i / 30f; a.run.place(id, q[0] + t, q[1], 0f, 1f); r.tick(33.3) }; need(b.run.ours().none { it.id == id }) { "still his" }; need(a.see()[id] == null) { "drawn twice for the police" }; val z = b.see()[id]; need(z != null && hypot(z[0] - q[0] - 8f, z[1] - q[1]) < 1.5f) { "the other sees it elsewhere: ${z?.toList()}" }
        // somebody else of the police wants it too
        b.run.take(id); for (i in 0 until 60) { a.run.place(id, q[0] + 8f, q[1], 0f, 0f); b.run.place(id, 0f, 0f, 0f, 0f); r.tick(33.3) }; need(b.run.refused == id) { "two patrols have it" }; need(a.run.ours().any { it.id == id && it.taken }) { "taken from the one who had it" }
        a.run.give(id, q[0] + 8f, q[1], 0f, 0f); var n: FloatArray? = null; for (i in 0 until 30 * 45) { r.tick(33.3); n = a.see()[id] ?: b.see()[id]; if (n != null && hypot(n[0] - q[0] - 8f, n[1] - q[1]) > 6f) break }          // (it may have to back and turn first)
        need(n != null && hypot(n[0] - q[0] - 8f, n[1] - q[1]) > 6f) { "it stays where it was let go" }
        a.run.take(id); for (i in 0 until 30) r.tick(33.3); a.run.drop(id); for (i in 0 until 45) r.tick(33.3); need(a.see()[id] == null && b.see()[id] == null) { "seized and still there" }; "taken from the other phone, refused to a second patrol, let go and on its way, seized and gone" }

    test("traffic: fewer at night, more at the rush hours; the same number is the same boat everywhere; every kind sails") {
        val o = StringBuilder(); val c = ArrayList<Float>(); for (h in listOf(3f, 8f, 21.5f)) { val r = Room(world, cat, 0.0, 0.0, 0.0, 33L, h); moor(400f, -300f); val p = r.join(400f, -300f, false); var n = 0; var s = 0; for (i in 0 until 30 * 200) { r.tick(33.3); if (i > 1200 && i % 30 == 0) { n++; s += p.see().size } }; c.add(s / n.toFloat()); o.append("at %.0f: %.1f; ".format(h, s / n.toFloat())) }
        need(c[0] < c[1] * .75f) { "$o" }; val k = HashMap<String, Int>(); for (id in 1..4000) { val a = NpcLook.make(cat, id); val b = NpcLook.make(cat, id); need(a.pose.contentEquals(b.pose) && a.style == b.style && a.pace == b.pace) { "$id" }; k.merge(a.variant.base, 1, Int::plus) }; "$o${k.entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value * 100 / 4000}%" }}" }
}
