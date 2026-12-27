// The rivals of whoever races without a room: they take the course the way a boat can (slower where it bends, braking before it), each at his own pace, keep out of
// each other's way and out of the player's, and never go through anything: they stay on the course, which is clear water. Pure; core/RaceClient's SoloReferee runs them.
package com.blazebaal.venice.core

import kotlin.math.*

class RaceRival(val route: RaceRoute, val name: String, val boat: String, val top: Int, /** his time against the course's par: 0.9 fast, 1.2 slow */ private val pace: Float, seed: Int) {
    /** metres from the start (below 0 behind the line), left of the course, m/s */ var s = 0f; private set; var side = 0f; private set; var v = 0f; private set
    /** x, y, z, heading, pitch, roll, m/s, the leg, the throttle, 0: as another player's boat comes from the room */ val state = FloatArray(10); var gas = false; /** ms he takes to give full throttle */ val late = 400.0 + (seed * 7919 and 0x3ff)
    private val plan = plans.getOrPut(route.id) { Plan(route) }; private val k = plan.time / (route.par * pace); private var lane = ((seed * 31 and 7) - 3.5f) / 3.5f; private var bump = 0f; private var away = 0f; private var phase = seed * 1.7f; private var t = 0f; private val o = FloatArray(3); private var h = 0f; private var rate = 0f; private var gx = 0f; private var gy = 0f; private var gh = 0f; private var grid = true
    fun stand(slot: Int) { val g = route.grid[min(slot, route.grid.size - 1)]; val a = route.start; gx = g[0]; gy = g[1]; gh = g[2]; route.point(0f, o); s = (g[0] - o[0]) * cos(a[2]) + (g[1] - o[1]) * sin(a[2]); side = -(g[0] - o[0]) * sin(a[2]) + (g[1] - o[1]) * cos(a[2]); lane = (side / route.grid.maxOf { q -> abs(-(q[0] - o[0]) * sin(a[2]) + (q[1] - o[1]) * cos(a[2])) }.coerceAtLeast(1f)).coerceIn(-1f, 1f); h = g[2]; v = 0f; pose(0f) }
    /** seconds he still needs */ fun rest(): Float = max(0.5f, (plan.left(max(0f, s)) + max(0f, -s) / 20f) / k)
    /** [mine]: metres the player has come (NaN: he is home); (x, y) and how fast he is */
    fun step(dt: Float, mine: Float, x: Float, y: Float, pv: Float, all: List<RaceRival>) {
        t += dt; val end = route.length; if (!route.loop && s > end + 55f) { v = max(0f, v - 9f * dt) }
        // a little faster when he is behind the player, a little slower when he is well ahead: near enough to be seen
        val near = if (mine.isNaN()) 1f else 1f - ((s - mine) / 260f).coerceIn(-1f, 1f) * 0.07f
        var want = min(plan.speed(max(0f, s)) * k * near, top / 3.6f); if (s > end) want = if (route.loop) 9f else 0f
        // his lane: what room there is, less where the gates are narrow; and past whoever is in front of him
        val ahead = max(0f, s); val room = max(0f, min(plan.room(ahead), min(plan.room(ahead + 14f), min(plan.room(ahead + 32f) + 0.3f, plan.room(ahead + 62f) + 0.8f))) - 2.9f); var push = 0f
        // where two don't fit side by side the one behind lets the other go first
        if (room < 3f) for (q in all) if (q !== this && abs(q.side - side) < 3.8f) { val ds = q.s - s; if (ds < 11f && (ds > 0.8f || ds > -0.8f && q.name < name)) want = min(want, max(3f, q.v * (0.55f + 0.04f * ds))) }
        // and nobody sits on another one's transom
        for (q in all) if (q !== this && abs(q.side - side) < 2.6f) { val ds = q.s - s; if (ds in 0.8f..9f) want = min(want, max(2.5f, q.v - (9f - ds) * 0.8f)) }
        want *= 1f - 0.35f * bump; bump = max(0f, bump - dt * 0.6f); v += (want - v).coerceIn(-11f * dt, (if (v < 9f) 5.5f else 4.2f) * dt); s += v * dt
        for (q in all) if (q !== this) { val ds = q.s - s; val dl = q.side - side; if (abs(ds) < 13f && abs(dl) < 3.6f) push -= (if (dl == 0f) (if (q.name < name) -1f else 1f) else sign(dl)) * (1f - abs(dl) / 3.6f) * 5f * min(1f, room / 2.5f) }
        val c = cos(h); val n = sin(h); val dx = x - state[0]; val dy = y - state[1]; val f = dx * c + dy * n; val l = -dx * n + dy * c
        if (abs(f) < 12f && abs(l) < 3.6f) { push -= (if (l >= 0f) 1f else -1f) * (1f - abs(l) / 3.6f) * 5f; if (f > 0f && f < 8f && abs(l) < 2.4f && v > pv) { v = max(max(pv - 0.5f, 4f), v - 14f * dt) }; if (abs(f) < 6f && abs(l) < 2f) bump = min(1f, bump + dt * 2f) }
        away += (push - away) * min(1f, dt * 5f); val to = (lane * room * 0.8f).coerceIn(-room, room); side += ((to - side) * 0.35f).coerceIn(-1.6f, 1.6f) * dt * min(1f, v / 12f) + away * dt * min(1f, v / 6f); if (abs(side) > room + 0.3f && s > -7f) side -= sign(side) * min(abs(side) - room - 0.3f, min(6.5f, 1f + v * 0.35f) * dt); pose(dt)
    }
    private fun pose(dt: Float) {
        // off the grid's straight line onto the course
        if (s < 0f) { val a = route.start; route.point(0f, o); state[0] = o[0] + cos(a[2]) * s - sin(a[2]) * side; state[1] = o[1] + sin(a[2]) * s + cos(a[2]) * side; o[2] = a[2] }
        else { route.point(if (route.loop) s else min(s, route.length), o); if (!route.loop && s > route.length) { o[0] += cos(o[2]) * (s - route.length); o[1] += sin(o[2]) * (s - route.length) }; val q = plan.way(if (route.loop) s else min(s, route.length)); o[2] = q; state[0] = o[0] - sin(q) * side; state[1] = o[1] + cos(q) * side }
        val was = h; if (dt > 0f) { var d = o[2] - h; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); h += d * min(1f, dt * 6f); rate += ((h - was) / dt - rate) * min(1f, dt * 4f) }
        val p = min(1f, v / 14f); val bow = (v / 9f - 1f).let { exp(-it * it * 2f) }; state[2] = 0.05f * sin(t * 1.9f + phase) + 0.16f * p; state[3] = h; state[4] = 0.09f * bow + 0.045f * p + 0.02f * sin(t * 2.6f + phase); state[5] = (rate * v * 0.028f).coerceIn(-0.42f, 0.42f) + 0.025f * sin(t * 1.5f + phase); state[6] = v; state[7] = 0.12f; state[8] = if (v > 0.5f) 0.85f else if (gas) 0.6f else 0.1f; state[9] = 0f
    }
    /** how fast each metre of a course can be taken by a good boat, and what that comes to */
    private class Plan(val r: RaceRoute) {
        private val step = 6f; private val n = max(4, (r.lap / step).toInt()); private val sp = FloatArray(n + 1); private val hd = FloatArray(n + 1); private val rm = FloatArray(n + 1); private val to = FloatArray(n + 1); val time: Float
        init { val a = FloatArray(3); val b = FloatArray(3)
            for (i in 0..n) { val s = r.lap * i / n; r.point(s - 9f, a); if (!r.loop && s < 9f) r.point(0f, a); r.point(s + 9f, b); val h0 = atan2(b[1] - a[1], b[0] - a[0]); hd[i] = h0 }
            for (i in 0..n) { val p = hd[if (i == 0) (if (r.loop) n - 1 else 0) else i - 1]; val q = hd[if (i == n) (if (r.loop) 1 else n) else i + 1]; var d = q - p; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); val bend = abs(d) / (2f * r.lap / n); sp[i] = min(36f, sqrt(6.5f / max(1e-4f, bend))).coerceAtLeast(7f) }
            // slower in the canals; braking in time, both ways round for a circuit
            for (i in 0..n) { val s = r.lap * i / n; if (r.canals.any { s > it[0] && s < it[1] }) sp[i] = min(sp[i], 29f) }
            val d = r.lap / n; for (k in 0 until (if (r.loop) 2 else 1)) for (i in n downTo 0) { val j = if (i == n) (if (r.loop) 1 else n) else i + 1; sp[i] = min(sp[i], sqrt(sp[j] * sp[j] + 2f * 6f * d)) }
            for (k in 0 until (if (r.loop) 2 else 1)) for (i in 0..n) { val j = if (i == 0) (if (r.loop) n - 1 else 0) else i - 1; sp[i] = min(sp[i], sqrt(sp[j] * sp[j] + 2f * 3.6f * d)) }
            for (i in 0..n) { val s = r.lap * i / n; var g = r.gates.size - 1; while (g > 0 && r.gateAt[g] > s) g--; val m = if (g + 1 < r.gates.size) g + 1 else if (r.loop) 0 else g; rm[i] = min(min(r.gates[g][3], r.gates[m][3]), min(r.freeAt(max(0f, s - 12f)), r.freeAt(s)) + 0.4f) }
            var q = 0f; for (i in 0 until n) { q += d / ((sp[i] + sp[i + 1]) / 2f); to[i + 1] = q }; time = q * r.laps + 5f }
        private fun at(a: FloatArray, s: Float): Float { val f = (if (r.loop) s % r.lap else min(s, r.lap)) / r.lap * n; val i = min(n - 1, f.toInt()); return a[i] + (a[i + 1] - a[i]) * (f - i) }
        fun speed(s: Float) = at(sp, s); fun room(s: Float) = at(rm, s); fun left(s: Float): Float { val lap = floor(s / r.lap); return max(0f, to[n] * r.laps - to[n] * lap - at(to, s)) }
        fun way(s: Float): Float { val f = (if (r.loop) s % r.lap else min(s, r.lap)) / r.lap * n; val i = min(n - 1, f.toInt()); var d = hd[i + 1] - hd[i]; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); return hd[i] + d * (f - i) }
    }
    companion object {
        /** their number among the boats of the room, from here on */ const val SEAT = 201; private val plans = java.util.concurrent.ConcurrentHashMap<String, Plan>()
        private val NAMES = listOf("Alvise", "Bepi", "Marta", "Nane", "Giulia", "Toni", "Piero", "Zanze", "Elena", "Momi", "Sandro", "Irene")
        /** [n] of them for somebody whose boat does [top] km/h; [boats]: id to km/h, those that fit under the course's bridges */
        fun of(r: RaceRoute, n: Int, top: Int, boats: List<Pair<String, Int>>, seed: Int): List<RaceRival> { val l = boats.sortedBy { abs(it.second - top) }.take(6).ifEmpty { listOf("starter" to 140) }; val names = NAMES.shuffled(java.util.Random(seed.toLong()))
            // the slower the player's boat, the slower the whole field (par is for the first one, 140 km/h)
            val k = (140f / top.coerceIn(60, 200)).pow(0.7f); return List(n) { i -> val b = l[(seed + i * 5 and 0xffff) % l.size]; RaceRival(r, names[i % names.size], b.first, max(b.second, top * 9 / 10), k * (0.93f + 0.20f * i / max(1, n - 1)), seed * 13 + i * 7 and 0xffff) } }
    }
}
