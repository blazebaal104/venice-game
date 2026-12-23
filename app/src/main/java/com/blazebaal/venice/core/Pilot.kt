// Somebody at the wheel of a Boat who isn't the player: steers it along a route, looks where the water is free, brakes for
// the bends and backs off when it has run into something. It only ever moves the throttle and the wheel: the boat under it
// is the player's own physics (core/Boat), so walls, piers, poles, bridges and other boats stop it exactly as they stop you.
package com.blazebaal.venice.core

import kotlin.math.*

class Pilot(private val world: WorldMap) {
    var route: FloatArray? = null; private set
    private var seg = 0
    /** what the hands do, for the boat's update and for the picture of the driver */
    var throttle = 0f; private set
    var steer = 0f; private set
    /** 1 brakes in time for the bends; more: too late */
    var nerveK = 1f
    /** metres to the left of the route it wants to be (a feint, a weave) */
    var offset = 0f
    /** boats and boxes that only this one has to mind (the police behind it): the format of Obstacles */
    var extra: List<FloatArray> = emptyList()
    /** metres of open water straight ahead at the last look */
    var ahead = 60f; private set
    var stuckT = 0f; private set
    private var backT = 0f; private var backSteer = 0f
    private var lookT = 0f; private var dodge = 0f; private var way = 99f
    private var gatherT = 0f
    private val near = ArrayList<FloatArray>(); private val boxes = ArrayList<FloatArray>(); private val polys = ArrayList<FloatArray>(); private val posts = ArrayList<FloatArray>()
    private val aim = FloatArray(2)

    fun follow(r: FloatArray?) { route = r; seg = 0 }
    /** the next leg joined on to the one being sailed */
    fun append(r: FloatArray) { val a = route; if (a == null || a.size < 4) follow(r) else { val cut = seg * 2; route = a.copyOfRange(cut, a.size) + r.copyOfRange(2, r.size); seg = 0 } }
    fun endX() = route?.let { it[it.size - 2] } ?: Float.NaN
    fun endY() = route?.let { it[it.size - 1] } ?: Float.NaN

    /** metres still to go on the route from (x, y) */
    fun left(x: Float, y: Float): Float {
        val r = route ?: return 0f
        val n = r.size / 2; if (seg >= n - 1) return 0f
        var l = hypot(r[seg * 2 + 2] - x, r[seg * 2 + 3] - y)
        for (i in seg + 1 until n - 1) l += hypot(r[i * 2 + 2] - r[i * 2], r[i * 2 + 3] - r[i * 2 + 1])
        return l
    }

    private fun gather(b: Boat) {
        near.clear()
        fun add(l: List<FloatArray>) { for (i in l.indices) { val o = l[i]; if (abs(o[0] - b.x) < 75f + o[3] && abs(o[1] - b.y) < 75f + o[3]) near.add(o) } }
        add(Obstacles.stops); add(Obstacles.bridges); add(Obstacles.landmarkBridges); add(Obstacles.boats); add(Obstacles.moored)
        world.piers(b.x, b.y, boxes, polys, 65f); near.addAll(boxes)      // as far as it looks ahead
        world.posts(b.x, b.y, 60f, posts)
    }
    /** [more]: metres of room on top of the usual */
    private fun blocked(x: Float, y: Float, more: Float = 0f): Boolean {
        if (world.solid(x, y) > 0.4f || world.marsh(x, y) > 0.5f) return true
        for (i in posts.indices) { val p = posts[i]; val dx = p[0] - x; val dy = p[1] - y; if (dx * dx + dy * dy < (1.38f + more) * (1.38f + more)) return true }
        for (i in near.indices) if (inBox(near[i], x, y, 1.3f)) return true
        val live = Obstacles.npc
        for (i in live.indices) if (inBox(live[i], x, y, 1.8f)) return true
        for (i in extra.indices) if (inBox(extra[i], x, y, 1.2f)) return true
        for (i in polys.indices) if (inPoly(polys[i], x, y)) return true
        return false
    }
    private fun inBox(o: FloatArray, x: Float, y: Float, r: Float): Boolean {
        val dx = x - o[0]; val dy = y - o[1]; val m = o[3] + o[4] + r
        if (dx > m || dx < -m || dy > m || dy < -m) return false
        val c = cos(o[2]); val s = sin(o[2])
        return abs(dx * c + dy * s) < o[3] + r && abs(-dx * s + dy * c) < o[4] + r
    }
    private fun inPoly(p: FloatArray, x: Float, y: Float): Boolean {
        var hit = false; val n = p.size / 2; var j = n - 1
        for (i in 0 until n) {
            val xi = p[i * 2]; val yi = p[i * 2 + 1]; val xj = p[j * 2]; val yj = p[j * 2 + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi + 1e-9f) + xi) hit = !hit
            j = i
        }
        return hit
    }
    /** metres free from the boat's middle along [h], looking no further than [most]; its beam is tried on both sides */
    fun free(b: Boat, h: Float, most: Float): Float {
        val c = cos(h); val s = sin(h); var d = 3.5f
        while (d < most) {
            val x = b.x + c * d; val y = b.y + s * d
            if (blocked(x, y) || world.solid(x - s * 1.3f, y + c * 1.3f) > 0.45f || world.solid(x + s * 1.3f, y - c * 1.3f) > 0.45f) return d
            d += if (d < 20f) 1.5f else 2.5f
        }
        return most
    }

    /** metres free along the bend the boat is really in, whatever it would like: the hull swings from where its bow points now to [to] */
    private fun path(b: Boat, to: Float, most: Float): Float {
        val v = max(4f, abs(b.surge)); var a = b.heading; var x = b.x; var y = b.y; var w = b.yawRate; var drift = b.sway; var d = 0f; val rate = max(0.45f, abs(w)); val st = 1.5f
        while (d < most) {
            val e = wrap(to - a); val dt = st / v; val goal = (e * 2f).coerceIn(-rate, rate); w += (goal - w) * min(1f, dt * 2.5f); a += w * dt; val c = cos(a); val s = sin(a); x += c * st - s * drift * dt; y += s * st + c * drift * dt; drift *= 1f - min(1f, dt * 0.5f); d += st
            if (d > 2.5f) { val nx = x + c * 2.5f; val ny = y + s * 2.5f; if (blocked(nx, ny, 0.45f) || world.solid(nx - s * 1.6f, ny + c * 1.6f) > 0.45f || world.solid(nx + s * 1.6f, ny - c * 1.6f) > 0.45f) return d }
        }
        return most
    }

    private fun point(b: Boat, dist: Float) {
        val r = route!!; val n = r.size / 2
        // from the boat's foot on the leg, not from the boat: it comes back to the line when it has strayed
        val ax = r[seg * 2]; val ay = r[seg * 2 + 1]; val ex = r[seg * 2 + 2] - ax; val ey = r[seg * 2 + 3] - ay
        val t = (((b.x - ax) * ex + (b.y - ay) * ey) / max(1e-3f, ex * ex + ey * ey)).coerceIn(0f, 1f)
        var x = ax + ex * t; var y = ay + ey * t; var l = dist; var i = seg
        while (i < n - 1) {
            val dx = r[i * 2 + 2] - x; val dy = r[i * 2 + 3] - y; val d = hypot(dx, dy)
            if (d >= l || i == n - 2) { val k = if (d < 1e-3f) 0f else min(1f, l / d); aim[0] = x + dx * k; aim[1] = y + dy * k; return }
            l -= d; x = r[i * 2 + 2]; y = r[i * 2 + 3]; i++
        }
        aim[0] = r[n * 2 - 2]; aim[1] = r[n * 2 - 1]
    }
    /** the speed the coming bends allow: each corner is rounded within [ROOM] metres of its point */
    private fun bends(b: Boat, brake: Float): Float {
        val r = route!!; val n = r.size / 2; var d = hypot(r[seg * 2 + 2] - b.x, r[seg * 2 + 3] - b.y); var v = 99f; var i = seg + 1
        while (i < n - 1 && d < 170f) {
            val a0 = atan2(r[i * 2 + 1] - r[i * 2 - 1], r[i * 2] - r[i * 2 - 2]); val a1 = atan2(r[i * 2 + 3] - r[i * 2 + 1], r[i * 2 + 2] - r[i * 2])
            val th = abs(wrap(a1 - a0)) / 2f
            if (th > 0.05f) {
                val c = cos(min(th, 1.4f)); val rad = ROOM * c / max(1e-3f, 1f - c)
                val at = min(60f, max(4.5f, rad * 0.62f * b.turnK) * nerveK)
                v = min(v, sqrt(at * at + 2f * brake * max(0f, d - 6f)))
            }
            d += hypot(r[i * 2 + 2] - r[i * 2], r[i * 2 + 3] - r[i * 2 + 1]); i++
        }
        return v
    }

    /** one step: [want] m/s it would like to do. Sets [throttle] and [steer]; false when the route is sailed */
    fun drive(dt: Float, b: Boat, want: Float): Boolean {
        gatherT -= dt; if (gatherT <= 0f) { gatherT = 0.4f; gather(b) }
        val v = b.surge
        // it ran its bow into something: astern, turning the bow to the open side
        if (backT > 0f) { backT -= dt; throttle = -0.9f; steer = backSteer; stuckT = 0f; return true }
        val r = route
        if (r == null || r.size < 4) { throttle = if (v > 1f) -0.5f else 0f; steer = 0f; return false }
        val n = r.size / 2
        while (seg < n - 2) {
            val ax = r[seg * 2]; val ay = r[seg * 2 + 1]; val ex = r[seg * 2 + 2] - ax; val ey = r[seg * 2 + 3] - ay
            val l2 = ex * ex + ey * ey
            if (l2 < 1e-3f || ((b.x - ax) * ex + (b.y - ay) * ey) / l2 > 1f - min(0.9f, 3f / sqrt(l2)) || hypot(r[seg * 2 + 2] - b.x, r[seg * 2 + 3] - b.y) < 4f) seg++ else break
        }
        point(b, (5f + abs(v) * 0.62f).coerceIn(6f, 30f))
        var h = atan2(aim[1] - b.y, aim[0] - b.x)
        if (offset != 0f) h += atan2(offset, max(8f, hypot(aim[0] - b.x, aim[1] - b.y)))
        lookT -= dt
        if (lookT <= 0f) {
            lookT = 0.12f
            // the way it wants, and a fan of ways round what is in it: the clearest that turns off the least
            val most = (9f + abs(v) * 1.5f).coerceIn(12f, 62f)
            var best = -1e9f; val was = dodge; var pick = 0f
            for (k in FAN) {
                val f = free(b, h + k, most)
                val score = f / most * 2.2f - abs(k) * 0.9f - 0.12f * abs(k - was)
                if (score > best) { best = score; pick = k; ahead = f }
                if (k == 0f && f >= most) break
            }
            dodge = pick
            val far = (12f + v * v / 11f).coerceAtMost(58f); way = if (abs(v) > 7f) path(b, h + dodge, far).let { if (it >= far) 99f else it } else 99f
        }
        val err = wrap(h + dodge - b.heading)
        steer = (err * 2.6f - b.yawRate * 0.5f).coerceIn(-1f, 1f)
        // no faster than the bends, the free water and the turn it still has to make allow
        var lim = min(want, bends(b, 5.5f))
        lim = min(lim, sqrt(14f * max(0.3f, ahead - 5f)) * (0.8f + 0.2f * nerveK))
        if (way < 98f) lim = min(lim, sqrt(11f * max(0.5f, way - 3f)))
        lim = min(lim, max(3.5f, 60f * (1f - abs(err) / 1.1f)))
        throttle = when { lim > v + 1.2f -> 1f; lim > v - 0.5f -> (0.55f + (lim - v) * 0.3f).coerceIn(0f, 1f); lim > v - 3f -> 0f; else -> -((v - lim) / 9f).coerceIn(0.25f, 1f) }
        if (want > 1.5f && abs(v) < 1f && throttle > 0.1f) stuckT += dt else stuckT = max(0f, stuckT - dt * 2f)
        if (stuckT > 1.3f) {
            stuckT = 0f; backT = 1.7f
            backSteer = if (free(b, b.heading + 0.9f, 14f) > free(b, b.heading - 0.9f, 14f)) -1f else 1f       // astern the wheel works the other way
        }
        return seg < n - 2 || hypot(r[n * 2 - 2] - b.x, r[n * 2 - 1] - b.y) > 9f
    }

    companion object {
        private const val ROOM = 3.2f
        private val FAN = floatArrayOf(0f, 0.16f, -0.16f, 0.34f, -0.34f, 0.58f, -0.58f, 0.9f, -0.9f, 1.35f, -1.35f)
        fun wrap(a: Float): Float { var d = a; while (d > PI) d -= 2 * PI.toFloat(); while (d < -PI) d += 2 * PI.toFloat(); return d }
        /** is there open water between two boats (nothing built or grown in the line of sight)? */
        fun sees(world: WorldMap, ax: Float, ay: Float, bx: Float, by: Float): Boolean {
            val d = hypot(bx - ax, by - ay); val n = (d / 4f).toInt()
            for (i in 1 until n) { val t = i.toFloat() / n; if (world.solid(ax + (bx - ax) * t, ay + (by - ay) * t) > 0.55f) return false }
            return true
        }
    }
}
