// How a boat of the traffic is steered: along the way it has planned, to the right in the canals, slower where the water narrows and before a bend,
// round whoever is in its way or behind him until there is room (it tries out lanes and paces some seconds ahead and takes the best). It goes where its bow points, always: whatever it wants to avoid it avoids with the
// wheel and the throttle, and its turns are as wide as its length and its speed make them. Pure; core/NpcRunner runs it 30 times a second.
package com.blazebaal.venice.core

import kotlin.math.*

/** a boat this phone runs */
class NpcBoat(val look: NpcLook, var x: Float, var y: Float, var h: Float, var v: Float) {
    val id get() = look.id; var yaw = 0f
    /** where it goes: x, y, x, y ... and the leg it is on; null: nothing planned yet, it goes straight on and eases off */ @Volatile var route: FloatArray? = null; var seg = 0; @Volatile var next: FloatArray? = null
    @Volatile var planning = false; var fails = 0; var askT = 0.0; /** the end of the way, still far off: the runner plans the next one */ var ends = false
    // what it feels, not at every step
    internal var senseT = 0f; internal var openT = 0f; var width = 60f; internal var ahead = 60f; internal var wl = 30f; internal var wr = 30f; internal var laneWant = 0f; internal var lane = 0f; /** the lane and the pace chosen, and the water ahead on it (99: all of it) */ internal var plan = 0f; internal var pace = 1f; var room = 99f
    var stuck = 0f; var back = 0f; internal var outV = 0f; internal var outW = 0f; internal var outWas = 0f; var angry = 0f; internal var px = 0f; internal var py = 0f; /** how often it got stuck; for the runner */ var jams = 0; var age = 0f
    /** for the tests */ fun lanes() = Triple(plan, lane, pace)
    // who runs it, what was told
    var taken = false; var told = 0.0; var mine = 0.0; var keepT = 0f; var calm = 0f
}

/** something that moves: x, y, heading, speed, half length, half beam; [who]: -1 this player, -2 another one, -3 a vaporetto, else a boat of the traffic by its number */
class NpcOther(var x: Float, var y: Float, var h: Float, var v: Float, val l: Float, val b: Float, val who: Int)

class NpcHelm(private val world: WorldMap) {
    /** solid things: x, y, rotation, half length, half width; and the piers' outlines */ var solids: List<FloatArray> = emptyList(); var piers: List<FloatArray> = emptyList()
    var law = false; var sirenX = Float.NaN; var sirenY = Float.NaN
    private val a1 = FloatArray(2); private val a2 = FloatArray(2)

    fun step(n: NpcBoat, dt: Float, others: List<NpcOther>) {
        n.age += dt; val look = n.look; val len = look.variant.len; val c = cos(n.h); val s = sin(n.h); val hl = look.halfLen; val hb = look.halfBeam
        val r = n.route; if (r == null) { n.yaw *= exp(-dt * 2f); n.h = Traffic.wrap(n.h + n.yaw * dt); val v = max(0f, n.v - .5f * dt); go(n, v, dt, others); return }
        val legs = r.size / 2 - 1
        while (n.seg < legs - 1) { val i = n.seg * 2; val ex = r[i + 2] - r[i]; val ey = r[i + 3] - r[i + 1]; val e2 = ex * ex + ey * ey; if (e2 < 1e-3f || ((n.x - r[i]) * ex + (n.y - r[i + 1]) * ey) / e2 >= 1f) n.seg++ else break }
        val end = left(r, n.seg, n.x, n.y); n.ends = end < 60f + 14f * abs(n.v)
        if (n.ends) n.next?.let { q -> n.route = join(r, n.seg, q); n.seg = 0; n.next = null; n.ends = false }          // on to the next place, without a stop
        val way = n.route!!
        // ---- how wide the water is here and where it goes next
        n.openT -= dt
        if (n.openT <= 0f) { n.openT = .45f; n.width = free(n.x, n.y, s, -c, 60f) + free(n.x, n.y, -s, c, 60f)
            var w = 200f; for (k in 1..3) { val f = (12f + n.v * n.v / 3f) * k / 2f + len / 2; point(way, n.seg, n.x, n.y, f, a1); point(way, n.seg, n.x, n.y, f + 5f, a2); val t = atan2(a2[1] - a1[1], a2[0] - a1[0]); w = min(w, free(a1[0], a1[1], sin(t), -cos(t), 60f) + free(a1[0], a1[1], -sin(t), cos(t), 60f)) }; n.ahead = w }
        // ---- the way as a line to the helm: a point on it ahead, which way it runs there, and how far beside it the boat is now (+ to the right)
        val sight = max(len * .8f + 2.2f * abs(n.v), if (n.width < 24f) 8f else 13f); point(way, n.seg, n.x, n.y, 0f, a1); point(way, n.seg, n.x, n.y, 4f, a2); val t0 = atan2(a2[1] - a1[1], a2[0] - a1[0]); val cur = (n.x - a1[0]) * sin(t0) - (n.y - a1[1]) * cos(t0)
        point(way, n.seg, n.x, n.y, sight, a1); point(way, n.seg, n.x, n.y, sight * 1.9f, a2); val dir = atan2(a2[1] - a1[1], a2[0] - a1[0]); val near = atan2(a1[1] - n.y, a1[0] - n.x)
        // ---- the pace: the place's, less in time for what narrows ahead and for the bend
        var want = min(look.speed(n.width), sqrt(look.speed(n.ahead).let { it * it } + 2f * 1.6f * (6f + abs(n.v))))
        val bend = max(abs(Traffic.wrap(dir - near)), abs(Traffic.wrap(near - n.h)) * .8f); if (bend > .12f) want = min(want, max(1.1f, sqrt(1.5f * sight / (1.2f * bend))))
        if (n.next == null && end < 40f + n.v * n.v / 2f) want = min(want, max(.7f, sqrt(1.4f * max(0f, end - 4f))))
        if (law) want = min(want, lawful(n)); val siren = !sirenX.isNaN() && hypot(sirenX - n.x, sirenY - n.y) < 75f; if (siren) want = min(want, .8f)
        // ---- eight times a second: the banks, the lane it would like, and the best way past whatever is there
        n.senseT -= dt
        if (n.senseT <= 0f) { n.senseT = .13f; n.wr = free(n.x, n.y, s, -c, 30f); n.wl = free(n.x, n.y, -s, c, 30f); val w = n.wl + n.wr; val lo = cur - n.wl + hb + .7f; val hi = cur + n.wr - hb - .7f
            val like = (if (n.width < 14f) cur + (n.wr - n.wl) / 2f else if (n.width < 100f) cur + ((n.wr - n.wl) / 2f + min(w * .16f, 6f)) * .6f else 4f) + (if (siren) 2.5f else 0f); n.laneWant += ((if (lo < hi) like.coerceIn(lo, hi) else (lo + hi) / 2f) - n.laneWant) * .12f
            choose(n, way, cur, want, lo, hi, others) }
        n.lane += (n.plan - n.lane).coerceIn(-1.4f, 1.4f) * min(1f, dt * 2f); want *= n.pace; if (n.room < 90f) want = min(want, sqrt(2f * 1.1f * max(0f, n.room - 1.2f)))
        for (o in others) if (o.who == -1 || o.who == -2) { val d = hypot(o.x - n.x, o.y - n.y); if (d < 45f && abs(o.v) < 2.5f && cos(atan2(o.y - n.y, o.x - n.x) - n.h) > -.2f) want = min(want, 4.5f + max(0f, d - 8f) * .32f) }       // not at full speed past somebody who lies there
        if (n.angry > 0f) { n.angry -= dt; want = 0f }
        // ---- the wheel: at the point ahead, moved over into the lane
        val course = atan2(a1[1] - cos(dir) * n.lane - n.y, a1[0] + sin(dir) * n.lane - n.x); val err = Traffic.wrap(course - n.h)
        if (abs(err) > .7f) want = min(want, max(1.1f, look.speeds.canal * .5f))
        // ---- caught somewhere, or nose to nose with somebody: whichever way out of it there is, for a few seconds
        val goes = hypot(n.x - n.px, n.y - n.py) > 1.5f; if (goes) { n.px = n.x; n.py = n.y; n.stuck = max(0f, n.stuck - 2f) } else if (n.angry <= 0f && n.back <= 0f) n.stuck += dt
        if (n.stuck > (if (n.room < 90f) 3.5f + n.id % 5 * .8f else 3f)) { n.stuck = 0f; n.jams++; escape(n, others) }
        var turn = 2f * max(abs(n.v), .6f) * sin(err.coerceIn(-1.5f, 1.5f)) / sight
        if (n.back > 0f) { n.back -= dt; want = n.outV; turn = n.outW }
        // no tighter than the hull can, nor than people aboard would like
        val v = abs(n.v); val most = min(v / (len * .85f) + .07f, 1.9f / max(v, 1f)).coerceAtMost(.55f); turn = turn.coerceIn(-most, most); n.yaw += (turn - n.yaw).coerceIn(-.9f * dt, .9f * dt); val h0 = n.h; n.h = Traffic.wrap(n.h + n.yaw * dt)
        val acc = if (want > n.v) .5f + look.speeds.lagoon * .06f else if (n.room < 90f) 2.6f else 1.6f; go(n, n.v + (want - n.v).coerceIn(-acc * dt, acc * dt), dt, others, h0)
    }
    private val close = ArrayList<FloatArray>(); private val shore = ArrayList<FloatArray>(); private val folk = ArrayList<NpcOther>(); private val LANES = floatArrayOf(0f, 1.3f, -1.3f, 2.6f, -2.6f, 4f, -4f, 5.6f, -5.6f, 7.5f, -7.5f, 10f, -10f); private val PACES = floatArrayOf(1f, .4f)
    /** which lane and which pace for the next seconds: each is sailed in the mind, against what is solid and against where the others will be, and the one that costs least is taken */
    private fun choose(n: NpcBoat, way: FloatArray, cur: Float, want: Float, lo: Float, hi: Float, others: List<NpcOther>) {
        val hl = n.look.halfLen; val hb = n.look.halfBeam; val v = max(want, 1.2f).coerceAtMost(abs(n.v) + 3f); val feel = hl + 7f + 2.6f * abs(n.v); val r = feel + 14f
        close.clear(); for (o in solids) if (abs(o[0] - n.x) < r + o[3] && abs(o[1] - n.y) < r + o[3]) close.add(o); shore.clear(); for (p in piers) if (p.size >= 6 && abs(p[0] - n.x) < r + 60f && abs(p[1] - n.y) < r + 60f) shore.add(p)
        folk.clear(); for (o in others) { if (o.who == n.id) continue; val dx = o.x - n.x; val dy = o.y - n.y; val q = hypot(dx, dy); if (q > 40f + 8f * (v + abs(o.v))) continue
            // one that comes up from behind keeps clear by himself; one of the traffic that has us on his right gives way
            val b = Traffic.wrap(atan2(dy, dx) - n.h); if (abs(b) > 2.1f && q > hl + o.l + 1f) continue; if (o.who >= 0 && b > .35f && b < 2.1f && abs(Traffic.wrap(o.h - n.h)) in .5f..2.4f && q > hl + o.l + 10f) continue; folk.add(o) }
        if (close.isEmpty() && shore.isEmpty() && folk.isEmpty() && n.width >= 100f) { n.plan = n.laneWant; n.pace = 1f; n.room = 99f; return }
        var best = 1e9f; var bl = n.laneWant; var bp = 1f; var br = 99f
        for ((k, pace) in PACES.withIndex()) { if (k > 0 && folk.isEmpty()) break
            for (q in -1 until LANES.size) { val lane = if (q < 0) n.plan else n.laneWant + LANES[q]; if (q > 0 && (lane < lo || lane > hi)) continue
                var cost = abs(lane - n.laneWant) * .35f + abs(lane - n.plan) * .45f + k * 2.2f + (if (lane < n.laneWant) .25f else 0f); if (cost >= best) continue
                val dist = clash(n, way, cur, lane, v * pace, v, feel); if (dist < 90f) cost += 9f + (1f - (dist / (feel + 8f * v)).coerceIn(0f, 1f)) * 14f; if (cost < best) { best = cost; bl = lane; bp = pace; br = dist } } }
        n.plan = bl; n.pace = bp; n.room = br
    }
    /** how far it gets (m, for its bow) on [lane] at [v] m/s before it is too near to something; 99: nothing in the way */
    private fun clash(n: NpcBoat, way: FloatArray, cur: Float, lane: Float, v: Float, full: Float, feel: Float): Float {
        val hl = n.look.halfLen; val hb = n.look.halfBeam; val step = max(2f, feel / 11f); var d = 0f; val most = max(feel, if (folk.isEmpty()) 0f else max(8f * full, 22f))
        while (d < most) { point(way, n.seg, n.x, n.y, d, a2); point(way, n.seg, n.x, n.y, d + 3f, a3); val t = atan2(a3[1] - a2[1], a3[0] - a2[0]); val lat = cur + (lane - cur).coerceIn(-d * .42f, d * .42f); val x = a2[0] + sin(t) * lat; val y = a2[1] - cos(t) * lat
            if (d < feel) { if (d > hl * .6f) { val ex = sin(t) * (hb + .2f); val ey = -cos(t) * (hb + .2f); if (world.solid(x, y) > .45f || world.solid(x + ex, y + ey) > .5f || world.solid(x - ex, y - ey) > .5f || world.marsh(x, y) > .6f) return d - hl; for (o in close) if (inside(o, x, y, hb + .45f)) return d - hl; for (p in shore) if (poly(p, x, y)) return d - hl } }
            if (folk.isNotEmpty()) { val s = d / v; run { val h = if (d < 1f) n.h else t + atan2(-(lane - cur).coerceIn(-d * .42f, d * .42f), max(d, 6f)) * (if (abs(lane - cur) > d * .42f) 1f else .3f)
                for (o in folk) { if (s > 9f && abs(o.v) > .5f) continue; val ox = o.x + cos(o.h) * o.v * s; val oy = o.y + sin(o.h) * o.v * s; if (abs(ox - x) > hl + o.l + 4f || abs(oy - y) > hl + o.l + 4f) continue; val keep = (if (o.who < 0) 1.5f else .9f) + .06f * min(v + abs(o.v), 15f) + min(1.6f, .05f * d)
                    val g = Traffic.gap(x, y, h, hl, hb, ox, oy, o.h, o.l, o.b); if (g < keep && (d > 2f || g < .3f) && (g < Traffic.gap(n.x, n.y, n.h, hl, hb, o.x, o.y, o.h, o.l, o.b) - .05f)) return max(0f, if (abs(o.v) < .5f) d else d * .8f) } } }
            d += step }
        return 99f
    }
    /** out of a tight place: ahead or astern, straight or turning, whatever leaves most water */
    private fun escape(n: NpcBoat, others: List<NpcOther>) {
        val hl = n.look.halfLen; val hb = n.look.halfBeam; var best = -1e9f; n.back = 3.6f + 1.2f * min(n.jams, 4); n.outV = -1f; n.outW = 0f
        for (v in floatArrayOf(1f, -1f)) for (w in floatArrayOf(0f, .16f, -.16f)) { var x = n.x; var y = n.y; var h = n.h; var sc = (if (v > 0f) .5f else 0f) - abs(w) + (n.id * 7 + n.jams * 3) % 5 * .12f * (if (w > 0f) 1f else -1f) - (if (n.outWas == v * 10 + w) 1.2f else 0f)
            for (k in 1..9) { x += cos(h) * v * .45f; y += sin(h) * v * .45f; h += w * .45f; val e = if (v > 0f) hl else -hl; var g = 3f; for (q in -1..1) { val bx = x + cos(h) * (hl * q) ; val by = y + sin(h) * (hl * q); if (solid(bx, by) && !solid(n.x + cos(n.h) * hl * q, n.y + sin(n.h) * hl * q)) g = min(g, -1f) }; if (solid(x + cos(h) * (e + v), y + sin(h) * (e + v))) g = min(g, 0f)
                for (o in others) if (o.who != n.id && abs(o.x - x) < 30f && abs(o.y - y) < 30f) g = min(g, Traffic.gap(x, y, h, hl, hb, o.x, o.y, o.h, o.l, o.b)); sc += min(g, 3f) * (if (k > 4) 1f else .5f); if (g < .2f) sc -= 2f }
            if (sc > best) { best = sc; n.outV = v; n.outW = w } }
        n.outWas = n.outV * 10 + n.outW; n.plan = n.laneWant; n.senseT = 1.2f
    }
    private fun lawful(n: NpcBoat): Float { val lim = Waterways.of(if (n.width >= 117f) 200f else n.width).limit; return (if (n.look.style == 2) lim * (1.35f + (n.id % 7) * .13f) else lim * (.72f + (n.id % 5) * .06f)) / 3.6f }

    /** forward by its own speed, unless that brings the hull onto something */
    private fun go(n: NpcBoat, v: Float, dt: Float, others: List<NpcOther>, h0: Float = n.h) {
        n.v = v; val x = n.x + cos(n.h) * v * dt; val y = n.y + sin(n.h) * v * dt; val hl = n.look.halfLen; val e = if (v >= 0f) hl else -hl
        // the end that goes first, and the middle, on no wall; the other end not swung into one
        var hit = solid(x + cos(n.h) * e, y + sin(n.h) * e) || solid(x + cos(n.h) * e * .5f, y + sin(n.h) * e * .5f) || solid(x, y) && !solid(n.x, n.y) || solid(x - cos(n.h) * e, y - sin(n.h) * e) && !solid(n.x - cos(h0) * e, n.y - sin(h0) * e)
        if (!hit) hit = others.any { it.who != n.id && touches(n, h0, x, y, it) }
        if (!hit) { n.x = x; n.y = y; return }
        n.v = 0f; if (others.any { it.who != n.id && touches(n, h0, n.x, n.y, it) } || solid(n.x + cos(n.h) * e, n.y + sin(n.h) * e)) { n.h = h0; n.yaw = 0f }
    }
    private fun touches(n: NpcBoat, h0: Float, x: Float, y: Float, o: NpcOther): Boolean {
        if (abs(o.x - x) > 40f || abs(o.y - y) > 40f) return false; val l = n.look.halfLen; val b = n.look.halfBeam; val g = Traffic.gap(x, y, n.h, l, b, o.x, o.y, o.h, o.l, o.b); val keep = if (o.who < 0) 1.1f else .6f
        return g < keep && g < Traffic.gap(n.x, n.y, h0, l, b, o.x, o.y, o.h, o.l, o.b) - 1e-4f
    }
    fun solid(x: Float, y: Float): Boolean { if (world.solid(x, y) > .45f || world.marsh(x, y) > .6f) return true; for (o in solids) if (inside(o, x, y, .3f)) return true; for (p in piers) if (p.size >= 6 && abs(p[0] - x) < 120f && abs(p[1] - y) < 120f && poly(p, x, y)) return true; return false }
    /** open water all round (x, y) */
    fun roomy(x: Float, y: Float, r: Float): Boolean { if (world.solid(x, y) > .2f || world.marsh(x, y) > .2f) return false; for (k in 0 until 8) { val a = k * PI.toFloat() / 4f; if (world.solid(x + cos(a) * r, y + sin(a) * r) > .3f || world.marsh(x + cos(a) * r, y + sin(a) * r) > .3f) return false }; return true }
    private fun inside(o: FloatArray, x: Float, y: Float, pad: Float): Boolean { val r = o[3] + o[4] + pad; if (abs(o[0] - x) > r || abs(o[1] - y) > r) return false; val c = cos(o[2]); val s = sin(o[2]); return abs((x - o[0]) * c + (y - o[1]) * s) < o[3] + pad && abs(-(x - o[0]) * s + (y - o[1]) * c) < o[4] + pad }
    fun near(x: Float, y: Float, pad: Float) = solids.any { inside(it, x, y, pad) }
    private fun poly(p: FloatArray, x: Float, y: Float): Boolean { var r = false; var j = p.size / 2 - 1; for (i in 0 until p.size / 2) { val yi = p[i * 2 + 1]; val yj = p[j * 2 + 1]; if ((yi > y) != (yj > y) && x < (p[j * 2] - p[i * 2]) * (y - yi) / (yj - yi + 1e-9f) + p[i * 2]) r = !r; j = i }; return r }
    /** open water from (x, y) along (ux, uy), up to [most] metres */
    private fun free(x: Float, y: Float, ux: Float, uy: Float, most: Float): Float { var d = 1f; while (d < most) { val px = x + ux * d; val py = y + uy * d; if (world.solid(px, py) > .5f || world.marsh(px, py) > .6f) return d; d += if (d < 16f) 1f else 2.5f }; return most }
    private val a3 = FloatArray(2)
    companion object {
        /** the way's corners cut twice, so that it can be followed */
        fun smooth(r: FloatArray): FloatArray { var p = r; repeat(2) { val n = p.size / 2; if (n < 3) return p; val o = FloatArray(4 * (n - 1) + 4); var k = 0; o[k++] = p[0]; o[k++] = p[1]
            for (i in 0 until n - 1) { val ax = p[i * 2]; val ay = p[i * 2 + 1]; val bx = p[i * 2 + 2]; val by = p[i * 2 + 3]; val d = hypot(bx - ax, by - ay); val f = if (d < 1e-3f) .25f else min(.25f, 30f / d); o[k++] = ax + (bx - ax) * f; o[k++] = ay + (by - ay) * f; o[k++] = bx - (bx - ax) * f; o[k++] = by - (by - ay) * f }
            o[k++] = p[p.size - 2]; o[k] = p[p.size - 1]; p = o }; return p }
        /** the point [d] metres further along [r], from where (x, y) is on leg [seg] */
        fun point(r: FloatArray, seg: Int, x: Float, y: Float, d: Float, out: FloatArray) {
            var i = seg; var left = d; val n = r.size / 2; val ax = r[i * 2]; val ay = r[i * 2 + 1]; val ex = r[i * 2 + 2] - ax; val ey = r[i * 2 + 3] - ay; val e2 = ex * ex + ey * ey; val k = if (e2 < 1e-3f) 0f else (((x - ax) * ex + (y - ay) * ey) / e2).coerceIn(0f, 1f); var cx = ax + ex * k; var cy = ay + ey * k
            while (i < n - 1) { val bx = r[i * 2 + 2]; val by = r[i * 2 + 3]; val q = hypot(bx - cx, by - cy); if (q >= left && q > 1e-4f) { out[0] = cx + (bx - cx) / q * left; out[1] = cy + (by - cy) / q * left; return }; left -= q; cx = bx; cy = by; i++ }
            // past its end: straight on
            val bx = r[r.size - 2]; val by = r[r.size - 1]; val t = atan2(by - r[r.size - 3], bx - r[r.size - 4]); out[0] = bx + cos(t) * left; out[1] = by + sin(t) * left
        }
        fun left(r: FloatArray, seg: Int, x: Float, y: Float): Float { var l = hypot(r[seg * 2 + 2] - x, r[seg * 2 + 3] - y); for (i in seg + 1 until r.size / 2 - 1) l += hypot(r[i * 2 + 2] - r[i * 2], r[i * 2 + 3] - r[i * 2 + 1]); return l }
        /** what is left of [r] and then [q], which begins where [r] ends, the corner between them cut */
        fun join(r: FloatArray, seg: Int, q: FloatArray): FloatArray = r.copyOfRange(seg * 2, r.size - 2) + q.copyOfRange(2, q.size)
    }
}
