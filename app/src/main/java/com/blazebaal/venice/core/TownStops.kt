// The vaporetto stops of the quays that have people: some wait on the pontoon, new ones come from the streets, and when a boat lies alongside those on board get off
// first and those who waited get on, through the gate the boat really has. The boats keep their timetable (render/LiveBoats), so this can't be a plan made at home as
// core/TownPlan is: it follows them. Pure.
package com.blazebaal.venice.core

import kotlin.math.*

class TownStops(private val life: TownLife, stops: List<StopLayout.Stop>, world: WorldMap) {
    /** a pontoon: the gangway, how far the quay is, the way to the streets */
    private inner class Stop(val i: Int, val s: StopLayout.Stop, val reach: Float, val way: TownPlan.Way) { val c = cos(s.rot); val n = sin(s.rot); val gx = gate(s.len); val folk = ArrayList<P>(); var next = 3f; var fresh = true; var hadBoat = false; var off = 0; var offT = 0f
        fun x(lx: Float, ly: Float) = s.x + c * lx - n * ly; fun y(lx: Float, ly: Float) = s.y + n * lx + c * ly; fun at(lx: Float, ly: Float, z: Float) = floatArrayOf(x(lx, ly), y(lx, ly), z)
        val spots = arrayOf(floatArrayOf(gx - 0.95f, 0.55f), floatArrayOf(gx + 0.8f, 0.95f), floatArrayOf(gx - 0.95f, -0.5f), floatArrayOf(gx + 0.8f, 0.05f))
        /** from the quay's edge to inside the pontoon, on the right-hand side of whoever walks it */ fun gangway(out: Boolean): List<FloatArray> { val o = if (out) 0.32f else -0.32f; val l = arrayListOf(at(gx - o, 2.4f, DECK), at(gx - o, 7.6f, 1.24f)); if (reach > 8.4f) l.add(at(gx - o, reach + 1.4f, 1.25f)); return if (out) l else l.reversed() }
        val street = ArrayList<FloatArray>(way.n).also { l -> for (k in 0 until way.n) l.add(floatArrayOf(way.x[k], way.y[k], way.z[k])) } }
    private enum class S { COME, WAIT, BOARD, LEAVE, GONE }
    private class P(val who: TownLife.Who, var st: S, val slot: Int) { var pts: List<FloatArray> = emptyList(); var k = 0; var x = 0f; var y = 0f; var z = 0f; var yaw = 0f; var face = 0f; var v = 0f; var ph = 0f; var hold = 0f; var delay = 0f; var idle = 0; var idleT = 0f; var was = 0; var mix = 1f; var up = 0; var bay = 99 }
    private val all = ArrayList<Stop>(); private val r = java.util.Random(12)
    init { for ((i, s) in stops.withIndex()) { val w = life.plan.exits[i] ?: continue; val q = quay(s, world); if (hypot(w.x[0] - q[0], w.y[0] - q[1]) < 6.5f) all.add(Stop(i, s, q[2], w)) } }
    val count get() = all.size; fun has(i: Int) = all.any { it.i == i }; /** for the tests: who is where */ fun each(f: (Float, Float, Float, String, Float) -> Unit) { for (s in all) for (p in s.folk) f(p.x, p.y, p.z, p.st.name, p.v) }
    /** the boats alongside: eight numbers each: which stop, which kind, x, y, heading, 1 if it lies there, for how long, 0 */
    fun update(dt: Float, x: Float, y: Float, reach: Float, boats: FloatArray, n: Int, seen: (Float, Float, Float) -> Boolean, take: (TownLife.Who) -> TownLife.Shown) {
        val want = life.density(0)
        for (s in all) { val d = hypot(s.s.x - x, s.s.y - y); if (d > min(reach, 130f)) { if (s.folk.isNotEmpty() && d > min(reach, 130f) + 25f) { s.folk.clear(); s.fresh = true }; if (s.folk.isEmpty()) continue }
            val most = (4.4f * want).roundToInt().coerceIn(0, 4); if (s.fresh) { s.fresh = false; for (k in 0 until most) if (r.nextInt(5) > 0) { val p = P(life.newcomer(r.nextInt()), S.WAIT, k); p.x = s.x(s.spots[k][0], s.spots[k][1]); p.y = s.y(s.spots[k][0], s.spots[k][1]); p.z = DECK; p.face = s.s.rot - 1.57f + (r.nextFloat() - 0.5f) * 1.6f; p.yaw = p.face; s.folk.add(p) } }
            // somebody new, now and then
            s.next -= dt; if (s.next <= 0f) { s.next = 5f + 12f * r.nextFloat(); val k = (0 until most).firstOrNull { q -> s.folk.none { it.slot == q && (it.st == S.COME || it.st == S.WAIT) } }; if (k != null) { val p = P(life.newcomer(r.nextInt()), S.COME, k); p.pts = shift(s.street, false).reversed() + s.gangway(false) + listOf(s.at(s.spots[k][0], s.spots[k][1], DECK)); start(p); p.face = s.s.rot - 1.57f + (r.nextFloat() - 0.5f) * 1.6f; s.folk.add(p) } }
            var b = -1; for (q in 0 until n) if (boats[q * 8].toInt() == s.i && boats[q * 8 + 5] > 0.5f) b = q * 8
            if (b >= 0) { val t = boats[b + 6]; val kind = boats[b + 1].toInt().coerceIn(0, 3); val bh = boats[b + 4]; val bx = boats[b + 2] + cos(bh) * BAY[kind]; val by = boats[b + 3] + sin(bh) * BAY[kind]; val fl = FLOOR[kind]
                val lx = ((bx - s.s.x) * s.c + (by - s.s.y) * s.n).coerceIn(-s.s.len / 2f + 0.8f, s.s.len / 2f - 0.8f); val on = listOf(s.at(lx, STRIP, DECK), s.at(lx, -2.6f, DECK - 0.03f), floatArrayOf(bx, by, fl), floatArrayOf(bx - cos(bh) * 2.3f, by - sin(bh) * 2.3f, fl))
                if (!s.hadBoat) { s.hadBoat = true; s.off = if (t < 2f) (r.nextFloat() * 3.4f * want).roundToInt() else 0; s.offT = 1.2f }
                if (s.off > 0) { s.offT -= dt; if (s.offT <= 0f) { s.off--; s.offT = 1.5f + r.nextFloat() * 0.6f; val p = P(life.newcomer(r.nextInt()), S.LEAVE, -1); p.pts = on.reversed() + listOf(s.at(s.gx, STRIP, DECK), s.at(s.gx - 0.1f, -0.9f, DECK)) + s.gangway(true) + shift(s.street, true); start(p); s.folk.add(p) } }
                else if (t > 2.5f && t < 10f && s.folk.none { it.st == S.LEAVE && it.k < 6 && it.bay == 99 }) { var q = 0f; for (p in s.folk) if (p.st == S.WAIT) { p.st = S.BOARD; p.delay = q; q += 1.5f; p.pts = listOf(floatArrayOf(p.x, p.y, p.z), s.at(s.gx, -0.9f, DECK), s.at(s.gx, STRIP, DECK)) + on; p.k = 1; p.bay = 4 } } }
            else { if (s.hadBoat) { s.hadBoat = false; s.off = 0; for (p in s.folk) if (p.st == S.BOARD) { if (p.k > p.bay) p.st = S.GONE else { p.st = S.COME; p.pts = listOf(floatArrayOf(p.x, p.y, p.z)) + (if (p.k > 2) listOf(s.at(s.gx, STRIP, DECK)) else emptyList()) + (if (p.k > 1) listOf(s.at(s.gx, -0.9f, DECK)) else emptyList()) + listOf(s.at(s.spots[p.slot][0], s.spots[p.slot][1], DECK)); p.k = 1; p.delay = 0f } } } }
            var i = 0; while (i < s.folk.size) { val p = s.folk[i]; go(s, p, dt); if (p.st == S.GONE) { s.folk.removeAt(i); continue }; i++; val pd = hypot(p.x - x, p.y - y); if (pd < reach) show(p, pd, dt, take(p.who)) } } }
    private fun start(p: P) { val a = p.pts[0]; val b = p.pts[1]; p.x = a[0]; p.y = a[1]; p.z = a[2]; p.k = 1; p.yaw = atan2(b[1] - a[1], b[0] - a[0]); p.v = 1f }
    /** the street's way, a little to the right-hand side of who goes out ([out]) or, turned round, of who comes in */
    private fun shift(l: List<FloatArray>, out: Boolean): List<FloatArray> { val o = if (out) -0.25f else 0.25f; return l.mapIndexed { k, q -> val a = l[max(0, k - 1)]; val b = l[min(l.size - 1, k + 1)]; val m = max(1e-4f, hypot(b[0] - a[0], b[1] - a[1])); floatArrayOf(q[0] - (b[1] - a[1]) / m * o, q[1] + (b[0] - a[0]) / m * o, q[2]) } }
    private fun go(s: Stop, p: P, dt: Float) { if (p.st == S.WAIT || p.st == S.GONE) { p.v = 0f; p.yaw += TownPlan.wrap(p.face - p.yaw) * min(1f, dt * 3f); return }; if (p.delay > 0f) { p.delay -= dt; return }
        // somebody right in front: wait for them, not for ever
        var free = true; val hx = cos(p.yaw); val hy = sin(p.yaw); for (o in s.folk) if (o !== p) { val dx = o.x - p.x; val dy = o.y - p.y; val f = dx * hx + dy * hy; if (f > 0.05f && f < 0.85f && abs(dx * hy - dy * hx) < 0.34f && !(o.st == S.WAIT)) free = false }
        if (free) p.hold = max(0f, p.hold - dt * 0.5f) else p.hold += dt; val q = p.pts[p.k]; val a = p.pts[p.k - 1]; val run = max(0.05f, hypot(q[0] - a[0], q[1] - a[1])); val slope = (q[2] - a[2]) / run; p.up = if (slope > 0.2f) 1 else if (slope < -0.2f && run > 0.6f) 2 else 0
        val last = p.k == p.pts.size - 1; val left = hypot(q[0] - p.x, q[1] - p.y); var goal = if (p.up == 0) 1.22f else 0.62f; if (!free && p.hold < 3.5f) goal = 0f; if (last && p.st == S.COME) goal = min(goal, 0.25f + left * 1.6f); p.v += (goal - p.v).coerceIn(-2.6f * dt, 1.7f * dt)
        val step = p.v * dt; if (left <= max(0.06f, step)) { p.k++; if (p.k >= p.pts.size) { p.k = p.pts.size - 1; if (p.st == S.COME) { p.st = S.WAIT; p.v = 0f; p.idleT = 0f } else p.st = S.GONE; return } }
        val g = p.pts[p.k]; val dx = g[0] - p.x; val dy = g[1] - p.y; val m = hypot(dx, dy); if (m > 1e-4f) { val u = min(step, m) / m; p.x += dx * u; p.y += dy * u; p.z += (g[2] - p.z) * u; val w = atan2(dy, dx); p.yaw += TownPlan.wrap(w - p.yaw).coerceIn(-5.5f * dt, 5.5f * dt) }; p.ph = (p.ph + step / (if (p.up == 0) TownPlan.STRIDE else 0.574f)) % 1f }
    private fun show(p: P, d: Float, dt: Float, s: TownLife.Shown) { val w = p.who; s.x = p.x; s.y = p.y; s.z = p.z; s.yaw = p.yaw; s.d = d; s.holds = 0; val wet = life.raining && w.brings && p.st != S.WAIT && p.st != S.BOARD; val k = life.gaits(if (wet) 1 else if (w.man) 0 else 6); w.umb = if (wet) 1f else 0f; if (wet) s.holds = TownLife.UMBRELLA
        // standing: one small thing after another; walking: as fast as the feet
        p.idleT -= dt; if (p.idleT <= 0f) { p.idleT = 7f + 8f * r.nextFloat(); p.was = p.idle; p.idle = r.nextInt(99); p.mix = 0f }; p.mix = min(1f, p.mix + dt / 0.6f); val still = 1f - (p.v / 0.9f).coerceIn(0f, 1f); s.beat = if (still < 0.5f) TownPlan.MOVE else TownPlan.HOLD
        if (still > 0.99f) { life.waits(s, p.idle, wet); s.w = 0f; if (p.mix < 1f && !wet) life.waits2(s, p.was, 1f - p.mix) } else { s.a = k[p.up]; s.fa = p.ph; if (still > 0.01f) { s.b = k[5]; s.fb = 0f; s.w = still } else s.w = 0f } }
    companion object { const val DECK = 0.96f; private const val STRIP = -1.72f; /** the gate, metres before the boat's middle, and the floor there: motobattello, motoscafo, motonave, lancione */ private val BAY = floatArrayOf(4f, 1f, 5.5f, 1f); private val FLOOR = floatArrayOf(0.68f, 0.56f, 1.0f, 0.56f)
        fun gate(len: Int) = len / 2f - min(5f, len * 0.3f) + 1.4f
        /** where the gangway of [s] comes ashore, and how far that is */
        fun quay(s: StopLayout.Stop, w: WorldMap): FloatArray { val c = cos(s.rot); val n = sin(s.rot); val gx = gate(s.len); var reach = 7.9f; while (reach < 40f && w.solid(s.x + c * gx - n * reach, s.y + n * gx + c * reach) < 0.5f) reach += 0.5f; val y = max(reach, 7.9f) + (if (reach > 8.4f) 2.6f else 1.0f); return floatArrayOf(s.x + c * gx - n * y, s.y + n * gx + c * y, reach) } }
}
