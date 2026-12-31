// The boats that are being towed to a station after a robbery (core/Convoy), the same for everybody in the room: whose phone ran the
// robbery works the journeys out once and puts them on the shelf; from then on every phone follows the server's clock.
//   tow/<id>/r        the robbery as it was then: the boats, the people (Raid.write)
//   tow/<id>/b<n>     the journey of patrol n (Convoy.write)
//   tow/<id>/x<n>     prisoner n has got off whichever boat he sat in
package com.blazebaal.venice.core.net

import com.blazebaal.venice.core.Convoy
import com.blazebaal.venice.core.Pilot
import com.blazebaal.venice.core.Raid
import com.blazebaal.venice.core.RoutePlanner
import com.blazebaal.venice.core.Station
import com.blazebaal.venice.core.StationLife
import com.blazebaal.venice.core.Waves
import com.blazebaal.venice.core.WorldMap
import com.blazebaal.venice.core.hypot
import kotlin.math.*

class Tows(val world: WorldMap, private val post: Post, private val now: () -> Double) {
    class Job(val id: Int, val raid: Raid) { val ways = ArrayList<Convoy>(); /** prisoners who are off */ val off = HashSet<Int>(); /** gone from the shelf: it stays until nobody looks */ var dropped = false; var unseen = 0f; val ends get() = ways.maxOfOrNull { it.t0 + it.ends * 1000.0 } ?: 0.0
        /** the journey a boat of the robbery is on, and its place in it (0 the tug) */ fun of(n: Int): Pair<Convoy, Int>? { for (w in ways) { if (w.tug == n) return w to 0; val k = w.prizes.indexOfFirst { it.n == n }; if (k >= 0) return w to k + 1 }; return null } }
    val jobs = ArrayList<Job>(); /** those that are over and out of sight, for whoever paints the seized boat at the station */ val done = ArrayList<Job>()
    private val stop = post.on("tow/") { take(it) }; private val early = HashMap<Int, ArrayList<Mail>>(); private val o = FloatArray(4)
    fun close() = stop()
    fun job(id: Int) = jobs.firstOrNull { it.id == id }
    private fun take(m: Mail) {
        val p = m.topic.split('/'); val id = p.getOrNull(1)?.toIntOrNull() ?: return; val k = p.getOrNull(2) ?: return; val j = job(id)
        if (m.op == Post.DEL || m.data.isEmpty()) { if (k == "r") j?.dropped = true; return }
        if (k == "r") { if (j != null) return; val r = Raid(world, id, 0, 0f, 0f); if (!r.hear(m.data, first = true)) return; r.towed(); val n = Job(id, r); jobs.add(n); early.remove(id)?.forEach { take(it) }; return }
        if (j == null) { early.getOrPut(id) { ArrayList() }.add(m); return }
        when (k[0]) { 'b' -> Convoy.read(m.data)?.let { w -> if (j.ways.none { it.tug == w.tug }) { j.ways.add(w); j.ways.filter { it.prizes.isNotEmpty() }.minByOrNull { it.there * 100f + it.tug }?.let { q -> j.raid.pair = intArrayOf(q.tug, q.prizes[0].n) } } }; 'x' -> k.drop(1).toIntOrNull()?.let { j.off.add(it) } }
    }
    /** he is off the boat he sat in, for everybody */
    fun leaves(id: Int, man: Int) { job(id)?.off?.add(man); post.set("tow/$id/x$man", ByteArray(1), ttl = 900) }

    /** once a frame. [x], [y]: your eye; [clock], [amp]: the sea's; [clerk]: this phone keeps the shelf tidy */
    fun tick(dt: Float, x: Float, y: Float, clock: Float, amp: Float, clerk: Boolean) {
        val t = now(); val i = jobs.iterator()
        while (i.hasNext()) { val j = i.next(); val r = j.raid; r.since(dt); var seen = false
            for (c in r.craft) { if (c.empty) continue; val b = c.boat; val q = j.of(c.n)
                if (q != null) { q.first.pose(q.second, q.first.time(t), o); val h = b.heading; b.x = o[0]; b.y = o[1]; b.heading = o[2]; b.surge = o[3]; if (dt > 0f) b.yawRate = Pilot.wrap(o[2] - h) / dt }
                else b.surge = 0f
                b.time += dt; val v = b.surge; val s = clock + c.n * 1.7f; b.roll = 0.022f * sin(s * 1.1f) - (b.yawRate * v * 0.02f).coerceIn(-0.08f, 0.08f); b.pitch = 0.014f * sin(s * 0.8f) + 0.004f * v; b.z = 0.6f * Waves.height(b.x, b.y, clock, amp)
                val d = hypot(b.x - x, b.y - y); if (d < 90f || d < 380f && Pilot.sees(world, x, y, b.x, b.y)) seen = true }
            j.unseen = if (seen) 0f else j.unseen + dt; val over = j.ways.isNotEmpty() && t > j.ends + 3000 || j.dropped
            // whoever came back on patrol, whoever is moored: only when nobody can see it. Everybody's own eye decides what he still draws
            if (over && j.unseen > 2f) { i.remove(); done.add(j) }
            if (clerk && !j.dropped && j.ways.isNotEmpty() && t > j.ends + KEEP_MS) { j.dropped = true; for (s in post.under("tow/${j.id}/")) post.drop(s.topic) } }
    }

    /** the journeys of a robbery that is over: every patrol takes one of their boats, or goes back to work. [rd] as it is now, on a copy; off the GL thread. [free]: may a tug lie in this station's berth */
    fun plan(rd: Raid, planner: RoutePlanner, free: (Int) -> Boolean): List<Convoy> {
        val tugs = rd.craft.filter { it.police && !it.medic && !it.empty }.sortedBy { it.n }; if (tugs.isEmpty()) return emptyList(); val all = rd.craft.filter { !it.police && !it.empty }; val first = (all.firstOrNull { !it.spare } ?: all.firstOrNull())?.boat ?: tugs[0].boat; val theirs = all.filter { !it.spare || hypot(it.boat.x - first.x, it.boat.y - first.y) < 40f }
        val order = Station.sites.indices.filter { k -> free(k) && jobs.none { j -> j.ways.any { it.site == k } } }.sortedBy { hypot(Station.sites[it].x - first.x, Station.sites[it].y - first.y) }; val out = ArrayList<Convoy>(); val t0 = now() + 700.0
        // one each as far as they go
        val each = HashMap<Int, ArrayList<Raid.Craft>>(); val left = ArrayList(theirs); for (g in tugs) { val p = left.minByOrNull { hypot(it.boat.x - g.boat.x, it.boat.y - g.boat.y) } ?: break; left.remove(p); each[g.n] = arrayListOf(p) }; for (p in left) each.values.minByOrNull { it.size }?.add(p)
        val plan = { x: Float, y: Float, u: Float, v: Float -> planner.routeFit(x, y, u, v, 2.6f, 2.1f) ?: planner.routeFit(x, y, u, v, 2.0f, 1.9f) }; var used = 0
        for (g in tugs) { val mine = each[g.n] ?: emptyList<Raid.Craft>(); val b = g.boat; val from = floatArrayOf(b.x, b.y, b.heading)
            // not beside it yet: it comes first, and lies a line's length before its bow
            var come = FloatArray(0); var at = from; mine.firstOrNull()?.boat?.let { z -> val zl = mine[0].len; if (hypot(z.x - b.x, z.y - b.y) > 18f) { for (q in 0 until 16) { val a = z.heading + (if (q % 2 == 0) 1f else -1f) * ((q + 1) / 2) * 0.35f; val d = zl / 2f + 7.5f; val x = z.x + cos(a) * d; val y = z.y + sin(a) * d; if ((-2..2).any { world.solid(x + cos(a) * it * 2f, y + sin(a) * it * 2f) > 0.2f }) continue; val w = Convoy.route(from, listOf(Convoy.Prize(0, floatArrayOf(z.x, z.y, z.heading), floatArrayOf(0f, 0f, 0f), zl, mine[0].beam)), floatArrayOf(x, y), plan, world) { u, v -> world.solid(u, v) } ?: continue; come = w; val m = w.size / 2; at = floatArrayOf(w[m * 2 - 2], w[m * 2 - 1], atan2(w[m * 2 - 1] - w[m * 2 - 3], w[m * 2 - 2] - w[m * 2 - 4])); break } } }
            val men = rd.men.filter { it.does == Raid.Does.CUFFED && (rd.patrolOf(it.by) === g || it.by == Raid.NPC && mine.any { c -> c.n == it.craft }) }
            val bring = mine.isNotEmpty() || men.isNotEmpty(); var c: Convoy? = null
            if (bring) for (si in order.drop(used) + order.take(used)) { val s = Station.sites[si]; val end = Convoy.before(si, world) ?: continue
                val pr = mine.mapIndexed { k, p -> val len = p.len; val to = if (k == 0) s.world(StationLife.seizedAt(s, Station.spare(si), len, p.beam)) else s.world(Station.berths(s, world).getOrElse(3 + k) { s.launch }); Convoy.Prize(p.n, floatArrayOf(p.boat.x, p.boat.y, p.boat.heading), to, len, p.beam) }
                val w = Convoy.route(at, pr, end, plan, world) { x, y -> world.solid(x, y) } ?: continue
                c = Convoy(rd.id, t0, si, g.n, from, w, s.world(s.launch), pr, men.sortedBy { it.bench }.map { m -> intArrayOf(m.n, if (rd.patrolOf(m.by) === g) 0 else mine.indexOfFirst { it.n == m.craft } + 1) }, rd.seed + g.n, come = come)
                // and out again afterwards, the way it then points
                val o = FloatArray(4); c!!.pose(0, c!!.moored, o); val rr = java.util.Random(rd.seed * 13L + g.n); for (q in 0 until 40) { val a = o[2] + (rr.nextFloat() - 0.5f) * (1.2f + q * 0.08f); val d = 330f + 260f * rr.nextFloat(); val x = end[0] + cos(a) * d; val y = end[1] + sin(a) * d; if ((0 until 8).any { world.solid(x + cos(it * 0.785f) * 6f, y + sin(it * 0.785f) * 6f) > 0.1f }) continue; val z = plan(end[0], end[1], x, y) ?: continue; if (z.size < 6) continue; var k = 1; while (k < z.size / 2 - 1 && hypot(z[k * 2] - end[0], z[k * 2 + 1] - end[1]) < 8f) k++; if (abs(Pilot.wrap(atan2(z[k * 2 + 1] - end[1], z[k * 2] - end[0]) - o[2])) > 1.3f && q < 34) continue; c = Convoy(rd.id, t0, si, g.n, from, w, s.world(s.launch), pr, c!!.men, rd.seed + g.n, Convoy.thin(floatArrayOf(end[0], end[1]) + z), come); break }
                used++; break }
            // back on patrol, or no station to go to: away, round some corners
            if (c == null) { val pr = mine.map { p -> Convoy.Prize(p.n, floatArrayOf(p.boat.x, p.boat.y, p.boat.heading), floatArrayOf(0f, 0f, 0f), p.len, p.beam) }; val r = java.util.Random(rd.seed * 7L + g.n)
                for (k in 0 until 70) { val a = r.nextFloat() * 6.283f; val d = if (k < 24) 450f + 300f * r.nextFloat() else 110f + 260f * r.nextFloat() /* a corner it hardly gets out of: not so far, then */; val x = b.x + cos(a) * d; val y = b.y + sin(a) * d; if ((0 until 8).any { world.solid(x + cos(it * 0.785f) * 7f, y + sin(it * 0.785f) * 7f) > 0.1f }) continue; val w = Convoy.route(at, pr, floatArrayOf(x, y), plan, world) { u, v -> world.solid(u, v) } ?: continue; c = Convoy(rd.id, t0, -1, g.n, from, w, floatArrayOf(x, y, 0f), pr, men.map { intArrayOf(it.n, 0) }, rd.seed + g.n, come = come); break } }
            // in a corner no way leads out of: a little straight on, wherever it is free, until nobody sees it
            if (c == null && mine.isNotEmpty()) tugs.firstOrNull { it.n > g.n }?.let { o -> each.getOrPut(o.n) { ArrayList() }.addAll(mine) }          // (another patrol sees to the boat it was to tow)
            if (c == null) { fun free1(a: Float): Float { var d = 0f; while (d < 60f && world.solid(b.x + cos(a) * (d + 5f), b.y + sin(a) * (d + 5f)) < 0.2f) d += 1.5f; return d }; val a = (0 until 24).map { b.heading + it * 0.2618f }.maxByOrNull { free1(it) - abs(Pilot.wrap(it - b.heading)) * 4f }!!; val d = max(4f, free1(a)); val n = max(3, (d / 3f).toInt()); val w = FloatArray(n * 2) { i -> val k = d * (i / 2) / (n - 1); if (i % 2 == 0) b.x + cos(a) * k else b.y + sin(a) * k }; c = Convoy(rd.id, t0, -1, g.n, from, w, floatArrayOf(w[n * 2 - 2], w[n * 2 - 1], a), emptyList(), men.map { intArrayOf(it.n, 0) }, rd.seed + g.n) }
            c?.let { out.add(it) } }
        return out
    }
    /** a patrol comes for somebody in handcuffs on a quay ([stop]: core/Fetch.pack), takes them to a station; off the GL thread. Who they are is in the robbery that isn't one: a launch and a man */
    /** why the last one asked for isn't coming */ @Volatile var why = ""; private set
    fun fetch(id: Int, seed: Int, look: String, stop: FloatArray, planner: RoutePlanner, free: (Int) -> Boolean): Pair<Raid, Convoy>? {
        val plan = { x: Float, y: Float, u: Float, v: Float -> planner.routeFit(x, y, u, v, 2.6f, 2.1f) ?: planner.routeFit(x, y, u, v, 2.0f, 1.9f) }; val wait = com.blazebaal.venice.core.Fetch.length(world, stop); if (wait <= 0f) { why = "they can't be brought aboard"; return null }
        val h = stop[2]; val nx = stop[3]; val ny = stop[4]; var by: FloatArray? = null; for (o in floatArrayOf(5f, 3.5f, 2.6f)) for (a in floatArrayOf(8f, 5f, 2f)) { val x = stop[0] + nx * o - cos(h) * a; val y = stop[1] + ny * o - sin(h) * a; if (by == null && (0 until 8).all { world.solid(x + cos(it * 0.785f) * 2.2f, y + sin(it * 0.785f) * 2.2f) < 0.3f }) by = floatArrayOf(x, y) }; val end = by ?: run { why = "no water before the quay"; return null }
        // from round some corner, not too far
        val r = java.util.Random(seed * 31L + 5); var from: FloatArray? = null; var come: FloatArray? = null
        for (k in 0 until 40) { val a = r.nextFloat() * 6.283f; val d = 160f + 5f * k + 120f * r.nextFloat(); val x = end[0] + cos(a) * d; val y = end[1] + sin(a) * d; if ((0 until 8).any { world.solid(x + cos(it * 0.785f) * 6f, y + sin(it * 0.785f) * 6f) > 0.1f } || k < 25 && Pilot.sees(world, x, y, end[0], end[1])) continue; val z = plan(x, y, end[0], end[1]) ?: continue; if (z.size < 6 || RoutePlanner.length(z) > 900f || hypot(z[z.size - 2] - end[0], z[z.size - 1] - end[1]) > 2.5f) continue; from = floatArrayOf(x, y, atan2(z[3] - y, z[2] - x)); come = Convoy.thin(Convoy.band(if (hypot(z[0] - x, z[1] - y) < 0.6f) z.copyOf().also { it[0] = x; it[1] = y } else floatArrayOf(x, y) + z, world), 130); break }
        if (from == null || come == null) { why = "no way to the quay"; return null }; val at = floatArrayOf(stop[0] + nx * 2.6f, stop[1] + ny * 2.6f, h)
        val order = Station.sites.indices.sortedBy { hypot(Station.sites[it].x - at[0], Station.sites[it].y - at[1]) }.let { l -> l.filter { free(it) && jobs.none { j -> j.ways.any { w -> w.site == it } } } }
        for (si in order) { val s = Station.sites[si]; val e = Convoy.before(si, world) ?: continue; val w = Convoy.route(at, emptyList(), e, plan, world) { x, y -> world.solid(x, y) } ?: continue
            val c = Convoy(id, now() + 700.0, si, 0, from, w, s.world(s.launch), emptyList(), listOf(intArrayOf(0, 0)), seed, come = come, stop = stop, wait = wait)
            val rd = Raid(world, id, seed, from[0], from[1]); val p = Raid.Craft(0, "polizia", true, from[0], from[1], from[2], world); rd.tune(p); p.slot = from.copyOf(); p.set = true; rd.craft.add(p)
            val m = Raid.Man(0, seed, 0, false, Raid.Nature.SURRENDER); m.look = look; m.does = Raid.Does.CUFFED; m.by = rd.patrolId(0); m.bench = 0; rd.men.add(m); return rd to c }
        why = "no station has room, or no way there: $order"; return null
    }
    /** for everybody, from [rd] as it is */
    fun send(rd: Raid, l: List<Convoy>) { post.set("tow/${rd.id}/r", rd.write(), ttl = 900); for (c in l) post.set("tow/${rd.id}/b${c.tug}", c.write(), ttl = 900) }
    companion object { const val KEEP_MS = 60_000.0 }
}
