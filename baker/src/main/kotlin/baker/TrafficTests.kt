package baker

import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.net.Protocol
import java.io.DataInputStream
import java.io.File
import java.util.Random
import kotlin.math.*
import kotlin.math.hypot

/** the room's rules about the traffic, as in tools/play/room.js, and the line to each phone: late, uneven, now and then stuck for a while (what a lost packet does to a TCP line) */
private class Room(val cat: BoatCatalog, val lag: Double, val jitter: Double, val stall: Double, seed: Long) {
    inner class Peer(val id: Int, val run: NpcRunner, val clockOff: Double, val drift: Double) { var x = 0f; var y = 0f; var h = 0f; var v = 0f; var on = true; var here = true; val up = ArrayList<Pair<Double, List<TrafficNote>>>(); val down = ArrayList<Pair<Double, List<TrafficNote>>>(); var upAt = 0.0; var downAt = 0.0; val hist = ArrayList<FloatArray>(); var bytes = 0L; fun clock() = now + clockOff + drift * (now - t0) }
    class Has(var owner: Int, var n: TrafficNote, var at: Double, var until: Double = 0.0)
    val t0 = 1.7980e12 + 7 * 3600e3; var now = t0; val peers = ArrayList<Peer>(); val out = HashMap<Int, Has>(); val rnd = Random(seed); var stolen = 0
    private fun late(prev: Double) = max(prev, now + lag + rnd.nextDouble() * jitter + (if (rnd.nextDouble() < stall) 900.0 else 0.0))
    fun join(t: Traffic, x: Float, y: Float): Peer { val r = NpcRunner(t, cat); val p = Peer(peers.size + 1, r, (rnd.nextDouble() - .5) * 50, (rnd.nextDouble() - .5) * 4e-5); r.clock = { p.clock() }; r.myId = p.id; r.tell = { l -> p.bytes += 2 + 27 * l.size; p.upAt = late(p.upAt); p.up.add(p.upAt to l) }; p.x = x; p.y = y; peers.add(p); out.values.forEach { h -> send(p, listOf(own(h))) }; return p }
    private fun own(h: Has) = TrafficNote(h.n.id, h.n.op, h.n.stamp, h.n.a, h.n.b, h.n.c, h.n.d, h.owner)
    private fun send(p: Peer, l: List<TrafficNote>) { if (!p.on) return; p.bytes += 2 + 28 * l.size; p.downAt = late(p.downAt); p.down.add(p.downAt to l) }
    private fun all(l: List<TrafficNote>, but: Int) { for (p in peers) if (p.id != but) send(p, l) }
    private fun letGo(h: Has) { val dt = min(1.5, max(0.0, (now - h.n.stamp) / 1000)).toFloat(); h.n = if (h.n.op == TrafficNote.FREE) TrafficNote(h.n.id, TrafficNote.BACK, now, 0f, 1f, 0f, 0f) else TrafficNote(h.n.id, TrafficNote.BACK, now, h.n.a + (1 - h.n.b) * dt, h.n.b, h.n.c, 0f); h.owner = 0; h.until = now + 1000 * Astray.spell(h.n.a, h.n.b); all(listOf(own(h)), 0) }
    fun leave(p: Peer) { p.on = false; p.up.clear(); for (h in out.values) if (h.owner == p.id) letGo(h) }
    fun tick(dt: Double) { now += dt
        for (p in peers) { while (p.up.isNotEmpty() && p.up[0].first <= now) { val (_, l) = p.up.removeAt(0); val on = ArrayList<TrafficNote>(); for (n in l) { val h = out[n.id]
            if (n.op == TrafficNote.HIT) { if (h != null && h.owner > 0 && h.owner != p.id) send(peers[h.owner - 1], listOf(TrafficNote(n.id, n.op, n.stamp, n.a, n.b, n.c, n.d, h.owner))); continue }
            if (n.op != TrafficNote.BACK) { if (h != null && h.owner > 0 && h.owner != p.id && !(n.op == TrafficNote.FREE && h.n.op == TrafficNote.HOLD)) { send(p, listOf(own(h))); continue }; if (h != null && h.owner > 0 && h.owner != p.id) stolen++; val e = Has(p.id, n, now); out[n.id] = e; on.add(own(e)) }
            else if (h != null && h.owner == p.id) { h.owner = 0; h.n = n; h.until = now + 1000 * Astray.spell(n.a, n.b); on.add(own(h)) } }; if (on.isNotEmpty()) all(on, p.id) }
            while (p.down.isNotEmpty() && p.down[0].first <= now) p.run.hear(p.down.removeAt(0).second) }
        for (h in out.values.toList()) if (h.owner > 0 && now - h.at > 3000) letGo(h) else if (h.owner == 0 && now > h.until) out.remove(h.n.id)
        // (the others are seen a tenth of a second late, as on a real line)
        for (p in peers) { p.hist.add(floatArrayOf(p.x, p.y, p.h, p.v)); if (p.hist.size > 5) p.hist.removeAt(0) }
        for (p in peers) if (p.on) { p.run.here = p.here; p.run.input(p.x, p.y, p.h, p.v, peers.filter { it !== p && it.on && it.here }.map { val q = it.hist[0]; floatArrayOf(q[0], q[1], q[2], cos(q[2]) * q[3], sin(q[2]) * q[3]) }); p.run.step(p.clock()) } }
}

private class Look { val o = ArrayList<FloatArray>(); val i = ArrayList<Int>(); val s = ArrayList<FloatArray>() }

/** The shared traffic: the timetable itself, and several phones in one room looking at the same boats, on bad lines and with clocks that disagree. */
private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }
internal fun trafficTests(assets: File, test: (String, () -> String) -> Unit) {
    fun load() = DataInputStream(File(assets, Traffic.ASSET).inputStream().buffered(1 shl 16)).use { Traffic.read(it)!! }
    val cat by lazy { BoatCatalog(File(assets, "boats/catalog.txt").readLines()) }

    fun see(p: Any?, r: NpcRunner, l: Look): Map<Int, FloatArray> { r.sample(l.o, l.i, l.s); return l.i.indices.associate { l.i[it] to l.o[it].copyOf() } }

    test("traffic: the timetable: every boat on open water for the whole hour, none through another, no jump, no standing still under way") {
        val t = load(); val w = Waters(assets); val none = Traffic(1, emptyArray()); need(t.loops.size >= 20) { "only ${t.loops.size} boats" }; var worst = 99f; val hours = t.loops.map { l -> val v = cat.variants[l.variant]; TrafficBake.Hour(l, v.len / 2, v.beam / 2, none) }; val p = Traffic.Pose()
        for ((l, h) in t.loops.zip(hours)) { need(Traffic.HOUR % l.period == 0) { "boat ${l.id}: a round of ${l.period} s" }
            for (i in 0 until h.n) { val j = (i + 1) % h.n; val d = hypot(h.x[j] - h.x[i], h.y[j] - h.y[i]); need(d <= max(h.v[i], h.v[j]) * .25f * 1.25f + .12f) { "boat ${l.id} jumps $d m at ${i / 4f} s going ${h.v[i]}" }; need(abs(Traffic.wrap(h.h[j] - h.h[i])) < .3f) { "boat ${l.id} spins at ${i / 4f} s" }; if (i % 4 == 0) { val r = w.hull(h.x[i], h.y[i], h.h[i], h.hl, h.hb); worst = min(worst, r); need(r > -.75f) { "boat ${l.id} (${cat.variants[l.variant].model}) touches something at ${h.x[i]}, ${h.y[i]}: $r m (the map changed? run baker.TrafficBake again)" } } }
            for (k in 1 until l.t.size - 1) need(l.v[k] > .15f || l.t[k] < 4f || l.t[k] > l.t.last() - 12f) { "boat ${l.id} stands still on its way at ${l.t[k]} s" } }
        var met = 0; for (a in hours.indices) for (b in a + 1 until hours.size) { val A = t.loops[a]; val B = t.loops[b]; if (A.minX > B.maxX + 20 || A.maxX < B.minX - 20 || A.minY > B.maxY + 20 || A.maxY < B.minY - 20) continue; met++; val sa = (A.phase * 4).roundToInt(); val sb = (B.phase * 4).roundToInt()
            // (Hour is the round without its phase)
            val lc = Traffic.HOUR * 4; var i = 0; while (i < lc) { val p1 = Math.floorMod(i - sa, hours[a].n); val p2 = Math.floorMod(i - sb, hours[b].n); val d = hypot(hours[a].x[p1] - hours[b].x[p2], hours[a].y[p1] - hours[b].y[p2]); val reach = hours[a].hl + hours[b].hl + 6f; if (d > reach) { i += max(1, ((d - reach) / 9f).toInt()); continue }
                need(Traffic.gap(hours[a].x[p1], hours[a].y[p1], hours[a].h[p1], hours[a].hl, hours[a].hb, hours[b].x[p2], hours[b].y[p2], hours[b].h[p2], hours[b].hl, hours[b].hb) > .5f) { "boats $a and $b meet at ${i / 4f} s" }; i++ } }
        // how many there are to see, at the busiest hour and in the night
        val rnd = Random(3); val c = IntArray(3); val seen = ArrayList<Int>(); val ms = 1.798e12 + 8 * 3600e3; val pts = CallPoint.parse(File(assets, "taxi_points.txt").readLines()); for (q in pts.filterIndexed { i, _ -> i % 6 == 0 }) { var n = 0; val tm = ms + rnd.nextInt(3600) * 1000.0; for (l in t.loops) { t.pose(l, tm, 0.0, 0f, p); if (p.active && hypot(p.x - q.x, p.y - q.y) < 520f) n++ }; seen.add(n) }; seen.sort()
        "${t.loops.size} boats, ${t.loops.sumOf { it.t.size }} knots, ${File(assets, Traffic.ASSET).length() / 1024} KB; least water beside a hull %.2f m; $met pairs share water; within 520 m of the city's quays in the rush: least ${seen.first()}, half the places ${seen[seen.size / 2]} or more, most ${seen.last()}".format(worst)
    }
    test("traffic: three phones far apart and close by: the same boats in the same places, without a word, lines slow and clocks off") {
        val t = load(); val r = Room(cat, 120.0, 180.0, .02, 5); val z = Traffic.Pose(); val l = t.loops.maxByOrNull { q -> t.pose(q, r.now + 30_000, 0.0, 0f, z); val x = z.x; val y = z.y; t.loops.count { t.pose(it, r.now + 30_000, 0.0, 0f, z); z.active && !z.tied && hypot(z.x - x, z.y - y) < 350f } }!!; t.pose(l, r.now + 30_000, 0.0, 0f, z); val a = r.join(t, z.x, z.y); val b = r.join(t, z.x + 120f, z.y); val c = r.join(t, z.x + 250f, z.y); for (p in r.peers) p.here = false
        val s = List(3) { Look() }; var worst = 0f; var n = 0; var still = 0; var go = 0; var last = emptyMap<Int, FloatArray>(); val miss = HashSet<Int>()
        for (i in 0 until 30 * 60) { r.tick(33.3); if (i % 3 != 0 || i < 30) continue; val m = r.peers.mapIndexed { k, p -> see(p, p.run, s[k]) }; for ((id, q) in m[0]) for (k in 1..2) { val o = m[k][id]; val pk = r.peers[k]; if (o == null) { if (hypot(q[0] - pk.x, q[1] - pk.y) < 480f) miss.add(id); continue }; worst = max(worst, hypot(q[0] - o[0], q[1] - o[1])); if (q[4] > .8f) go++; need(q[3] == o[3] && q.size == o.size && (5 until q.size).all { q[it] == o[it] }) { "boat $id isn't the same boat on both phones" }; n++ }
            for ((id, q) in m[0]) last[id]?.let { o -> if (q[4] > .8f && hypot(q[0] - o[0], q[1] - o[1]) < .02f) still++ }; last = m[0] }
        need(go > 1500) { "$n, $go going" }; need(worst < 1f) { "$worst m apart" }; need(still == 0) { "$still boats that say they go and stand" }; need(miss.size == 0) { "missing on another phone: $miss" }; "$n places compared ($go of boats under way), at most %.2f m apart; ${a.bytes + b.bytes + c.bytes} bytes sent for it".format(worst)
    }
    test("traffic: a player in the way: the boat minds him, everybody sees the same, and it is back in its timetable after") {
        val t = load(); val o = StringBuilder(); var tried = 0; var worst = 0f; var over = 0.0; var bytes = 0L; var secs = 0.0; var touched = 0; var jerk = 0f; var late = 0; val rnd = Random(11); var maxLate = 0.0; var why = ""
        for (sc in 0 until 40) { val l = t.loops[rnd.nextInt(t.loops.size)]; val v = cat.variants[l.variant]; if (l.t.last() < 120f) continue
            val r = Room(cat, 40.0 + rnd.nextInt(120), 80.0, .01, sc.toLong()); val at = 40f + rnd.nextFloat() * (l.t.last() - 90f); val k = Traffic.Pose()
            // he is where the boat will be in 20 s: lying across, lying along the side, or coming the other way
            r.now = r.t0 + ((at + l.dwell - 20f + l.phase) * 1000.0 - r.t0 % (l.period * 1000.0) + l.period * 1000.0) % (l.period * 1000.0); t.pose(l, r.now + 20_000, 0.0, 0f, k); if (!k.active) continue; tried++; val kind = sc % 3; val mx = k.x; val my = k.y; val mh = k.h
            val a = r.join(t, mx, my); val b = r.join(t, mx + 60f, my + 40f); b.here = false; val c = r.join(t, mx - 300f, my); c.here = false; when (kind) { 0 -> a.h = mh + 1.57f; 1 -> { a.h = mh; a.x += sin(mh) * 2.2f; a.y -= cos(mh) * 2.2f }; else -> { a.h = mh + PI.toFloat(); a.v = 2f; a.x += cos(mh) * 24f; a.y += sin(mh) * 24f } }
            val s = List(3) { Look() }; val was = HashMap<Int, FloatArray>(); var gone = false
            for (i in 0 until 30 * 75) { val tm = i / 30f; if (kind == 2) { a.x += cos(a.h) * a.v * .0333f; a.y += sin(a.h) * a.v * .0333f }; if (tm > 45f && !gone) { gone = true; a.here = false }
                r.tick(33.3); secs += .0333; if (i < 20) continue; val m = r.peers.mapIndexed { q, p -> see(p, p.run, s[q]) }
                val mine = m[0][l.id]; if (mine != null && !gone) { val g = Traffic.gap(mine[0], mine[1], mine[2], v.len / 2, v.beam / 2, a.x, a.y, a.h, 3.24f, 1.32f); if (g < 0f) { over = min(over, g.toDouble()); if (g < -.25f) touched++ } }
                for ((id, q) in m[0]) { for (z in 1..2) { val w = m[z][id] ?: continue; val d = hypot(q[0] - w[0], q[1] - w[1]); if (d > worst) worst = d }; val w = was[id]; if (w != null) { val dd = hypot(q[0] - w[0], q[1] - w[1]) / .0333f; if (dd - abs(q[4]) > jerk) { jerk = dd - abs(q[4]); why = "boat $id (the one met: ${l.id}) kind $kind at $tm s, v ${q[4]} moved $dd" } }; was[id] = q } }
            // everybody out of the way: a while later it is where the timetable has it
            for (i in 0 until 30 * 160) r.tick(33.3); val m = r.peers.mapIndexed { q, p -> see(p, p.run, s[q]) }; t.pose(l, a.clock(), 0.0, 0f, k); for (z in 0..2) m[z][l.id]?.let { q -> val d = hypot(q[0] - k.x, q[1] - k.y); maxLate = max(maxLate, d.toDouble()); if (d > 1.2f) late++ }; bytes += r.peers.sumOf { it.bytes } }
        need(tried >= 12) { "$tried" }; need(touched == 0) { "a boat goes into the player ($touched frames, $over m)" }; need(worst < 2.5f) { "phones $worst m apart" }; need(jerk < 3.5f) { "a boat jumps: $jerk m/s more than it goes; $why" }; need(late == 0) { "$late still off their timetable, $maxLate m" }
        "$tried meetings: closest %.2f m, phones at most %.2f m apart, %.1f m/s of jerk, %.0f bytes a second for all three".format(over, worst, jerk, bytes / secs)
    }
    test("traffic: two players hit the same boat at once: one has it, both see the same; he drops out: it goes home by itself; the police take one off its way and give it back") {
        val t = load(); val r = Room(cat, 90.0, 90.0, .01, 3); val k = Traffic.Pose(); val l = t.loops.first { q -> q.t.last() > 200f && run { t.pose(q, r.t0 + ((100f + q.dwell + q.phase) * 1000.0 - r.t0 % (q.period * 1000.0) + q.period * 1000.0) % (q.period * 1000.0), 0.0, 0f, k); k.active } }; r.now = r.t0 + ((100f + l.dwell + l.phase) * 1000.0 - r.t0 % (l.period * 1000.0) + l.period * 1000.0) % (l.period * 1000.0); t.pose(l, r.now, 0.0, 0f, k); val a = r.join(t, k.x + 30f, k.y + 30f); val b = r.join(t, k.x - 30f, k.y - 30f); val s = List(2) { Look() }; a.here = false; b.here = false
        for (i in 0 until 30) r.tick(33.3); t.pose(l, r.now, 0.0, 0f, k); a.run.rammed(k.x + 2f, k.y, 6f); b.run.rammed(k.x - 2f, k.y, 6f); for (i in 0 until 60) r.tick(33.3)
        val h = r.out[l.id]; need(h != null && h.owner in 1..2) { "nobody has it" }; val first = h!!.owner; fun apart(): Float { val m = see(a, a.run, s[0])[l.id]!!; val n = see(b, b.run, s[1])[l.id]!!; return hypot(m[0] - n[0], m[1] - n[1]) }; var d = 0f; for (i in 0 until 60) { r.tick(33.3); d = max(d, apart()) }; need(d < 1f) { "$d m apart" }; need(a.run.minding + b.run.minding >= 1) { "?" }
        val gone = r.peers[first - 1]; val stays = r.peers[2 - first]; r.leave(gone); val ls = s[2 - first]; var w: FloatArray? = null; var jump = 0f; for (i in 0 until 30 * 90) { r.tick(33.3); val q = see(stays, stays.run, ls)[l.id]; if (q != null) { w?.let { jump = max(jump, hypot(q[0] - it[0], q[1] - it[1]) / .0333f - abs(q[4])) }; w = q; stays.x = q[0] + 40f; stays.y = q[1] } }; need(jump < 3f) { "it jumps ($jump m/s) when its player drops out" }; t.pose(l, stays.clock(), 0.0, 0f, k); need(hypot(w!![0] - k.x, w!![1] - k.y) < 1.2f) { "never home again" }
        // the police: it goes where they say, for everybody, and is let go a little further on
        val c = r.join(t, k.x + 50f, k.y); c.here = false; val sc = Look(); for (i in 0 until 30) r.tick(33.3); stays.run.take(l.id); val q = see(c, c.run, sc)[l.id]!!; var x = q[0]; var y = q[1]; for (i in 0 until 150) { x += cos(q[2]) * .03f; y += sin(q[2]) * .03f; stays.run.place(l.id, x, y, q[2], 1f); r.tick(33.3) }
        val there = see(c, c.run, sc)[l.id]!!; need(hypot(there[0] - x, there[1] - y) < 1.2f) { "the others don't see it where the police have it: ${hypot(there[0] - x, there[1] - y)} m" }; need(see(stays, stays.run, ls)[l.id] == null) { "drawn twice" }; stays.run.give(l.id, x, y, q[2], 1f); for (i in 0 until 40) r.tick(33.3); need(see(stays, stays.run, ls)[l.id] != null) { "gone after" }
        for (i in 0 until 30 * 200) { r.tick(33.3); see(c, c.run, sc)[l.id]?.let { c.x = it[0] + 40f; c.y = it[1] }; stays.x = c.x + 20f; stays.y = c.y }; t.pose(l, c.clock(), 0.0, 0f, k); see(c, c.run, sc)[l.id]!!.let { need(hypot(it[0] - k.x, it[1] - k.y) < 1.5f) { "not back in its timetable after the police: ${hypot(it[0] - k.x, it[1] - k.y)} m" } }
        // the wire carries it as it is
        val e = TrafficNote(l.id, TrafficNote.HOLD, 1.798e12, 1.5f, .25f, -2f, .5f); val z = Protocol.traffic(listOf(e)); need(z.size == 29 && z[0].toInt() == Protocol.TRAFFIC) { "${z.size}" }
        val back = Protocol.read(byteArrayOf(Protocol.TRAFFIC_OUT.toByte(), 1, 7) + z.copyOfRange(2, z.size)) as Protocol.Msg.Boats; need(back.l[0].owner == 7 && back.l[0].id == e.id && back.l[0].b == .25f && back.l[0].stamp == e.stamp) { "wire" }; "player $first had it; phones %.2f m apart, %.1f m/s of jerk when he dropped out".format(d, jump)
    }
}
