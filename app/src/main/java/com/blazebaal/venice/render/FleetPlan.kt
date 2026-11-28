// The vaporetto timetable turned into fixed paths. Every trip of the day (ACTV's official GTFS timetable) gets its
// whole route planned once, pontoon to pontoon through the canals (core/Navigator, legs shared between trips and
// cached on disk), with the timetable's arrival and departure time at every stop. Where a boat is at timetable time
// t is then a pure function: docked at a pontoon, or a known distance along a known leg with a smooth speed
// profile (pulls away, cruises, brakes into the stop). Nothing is steered or re-planned at run time, so no boat can
// wander off: ACTV's live positions only say how early or late each trip is running (render/LiveBoats).
package com.blazebaal.venice.render

import com.blazebaal.venice.core.Navigator
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

class FleetPlan(private val nav: Navigator, private val berths: List<LiveBoats.Berth>, private val cacheDir: File?) {
    /** one trip of the day: the pontoons it calls at (indices into berths) and absolute times (s since midnight) */
    class Trip(val id: String, val line: String, val head: String, val berth: IntArray, val arr: IntArray, val dep: IntArray) {
        val legKeys = LongArray(berth.size - 1) { key(berth[it], berth[it + 1]) }
        val start get() = dep[0]
        val end get() = arr[arr.size - 1]
    }
    /** a planned leg: points every STEP m from pontoon a to pontoon b, heading when leaving / when coming alongside */
    class Leg(val pts: FloatArray, val len: Float, val startH: Float, val endH: Float)

    @Volatile var trips: List<Trip> = emptyList(); private set
    private val legs = ConcurrentHashMap<Long, Leg>()
    @Volatile var pending = 0; private set
    private var worker: Thread? = null
    private val sig: Long = berths.fold(LEG_VERSION.toLong()) { h, b -> h * 31 + (b.x * 10).roundToLong() * 7 + (b.y * 10).roundToLong() }

    init { loadCache() }

    fun ready(t: Trip): Boolean { for (k in t.legKeys) if (!legs.containsKey(k)) return false; return true }

    /** new timetable: the trips, then every leg not planned yet, the ones needed soonest first */
    fun setTrips(list: List<Trip>, nowSecs: Float) {
        trips = list
        val need = HashMap<Long, Float>()
        for (t in list) {
            if (t.end < nowSecs - 60) continue
            val urgency = max(0f, t.start - nowSecs)
            for (k in t.legKeys) if (!legs.containsKey(k)) need[k] = min(need[k] ?: Float.MAX_VALUE, urgency)
        }
        val order = need.entries.sortedBy { it.value }.map { it.key }
        pending = order.size
        worker?.interrupt()
        if (order.isEmpty()) return
        worker = Thread({
            var since = 0
            for (k in order) {
                if (Thread.currentThread().isInterrupted) return@Thread
                if (!legs.containsKey(k)) try { legs[k] = build((k ushr 32).toInt(), (k and 0xffffffffL).toInt()) } catch (_: Throwable) { }
                pending--
                if (++since >= 40) { since = 0; saveCache() }
            }
            saveCache()
        }, "fleet-plan").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    fun shutdown() { worker?.interrupt() }

    // ---------------------------------------------------------------- where a trip is at timetable time t
    /** out (9): x, y, heading, speed (m/s), acceleration (m/s2), metres to the next stop, stop index, leg index (-1
     *  when docked), metres along that leg.
     *  Returns DOCKED, UNDERWAY, or -1 when t is outside the trip or its route isn't planned yet. */
    fun pose(t: Trip, time: Float, out: FloatArray): Int {
        val n = t.berth.size
        if (time < t.dep[0] - 90 || time > t.arr[n - 1] + 90) return -1
        var i = 0
        while (i < n - 1 && time >= t.arr[i + 1]) i++
        if (time <= t.dep[i] || i == n - 1) {
            val b = berths[t.berth[i]]
            out[0] = b.x; out[1] = b.y; out[3] = 0f; out[4] = 0f; out[5] = 0f; out[6] = i.toFloat(); out[7] = -1f; out[8] = 0f
            // alongside, pointing the way it came in (or the way it will leave, at the first stop)
            out[2] = when {
                i > 0 -> legs[t.legKeys[i - 1]]?.endH ?: return -1
                else -> legs[t.legKeys[0]]?.startH ?: return -1
            }
            return DOCKED
        }
        val leg = legs[t.legKeys[i]] ?: return -1
        val dur = max(1, t.arr[i + 1] - t.dep[i]).toFloat()
        val f = ((time - t.dep[i]) / dur).coerceIn(0f, 1f)
        // pulls away, cruises, brakes in: a trapezoid speed profile (a = share of the leg spent accelerating)
        val a = (45f / max(leg.len, 1f)).coerceIn(0.12f, 0.4f)
        val vp = 1f / (1f - a)
        val e: Float; val de: Float; val dde: Float
        when {
            f < a -> { e = vp * f * f / (2f * a); de = vp * f / a; dde = vp / a }
            f > 1f - a -> { val g = 1f - f; e = 1f - vp * g * g / (2f * a); de = vp * g / a; dde = -vp / a }
            else -> { e = vp * (f - a / 2f); de = vp; dde = 0f }
        }
        val s = (e.coerceIn(0f, 1f)) * leg.len
        at(leg, s, out)
        out[3] = leg.len * de / dur; out[4] = leg.len * dde / (dur * dur); out[5] = leg.len - s; out[6] = (i + 1).toFloat(); out[7] = i.toFloat(); out[8] = s
        // heading: the path's direction, eased out of the berth heading and into the next berth heading
        val px = out[0]; val py = out[1]
        at(leg, s + 7f, out); val ax = out[0]; val ay = out[1]
        at(leg, s - 5f, out)
        var h = atan2(ay - out[1], ax - out[0])
        val dockIn = if (i > 0) legs[t.legKeys[i - 1]]?.endH ?: leg.startH else leg.startH
        val wOut = smooth01(s / 22f); h = dockIn + LiveBoats.wrap(h - dockIn) * wOut
        val wIn = 1f - smooth01((leg.len - s) / 10f); h += LiveBoats.wrap(leg.endH - h) * wIn
        out[0] = px; out[1] = py; out[2] = h
        return UNDERWAY
    }

    /** a point `s` metres along leg `li` of a trip (clamped to the leg): the driver's look-ahead target */
    fun point(t: Trip, li: Int, s: Float, out: FloatArray): Boolean {
        val leg = legs[t.legKeys.getOrNull(li) ?: return false] ?: return false
        at(leg, s.coerceIn(0f, leg.len), out); return true
    }
    /** the heading a trip has alongside the pontoon at the end of leg li */
    fun endHeading(t: Trip, li: Int): Float { val k = t.legKeys.getOrNull(li) ?: return Float.NaN; return legs[k]?.endH ?: Float.NaN }
    fun legLen(t: Trip, li: Int): Float { val k = t.legKeys.getOrNull(li) ?: return 0f; return legs[k]?.len ?: 0f }

    // ---------------------------------------------------------------- the driver
    /** a hull being driven along a trip: position, heading, speed (negative going astern), rate of turn */
    class Drive {
        var x = 0f; var y = 0f; var h = 0f; var v = 0f; var yawV = 0f
        var astern = 0          // 0 not decided yet on this leg, 1 backing out of the berth, 2 ahead
        var waitT = 0f
        fun reset() { yawV = 0f; astern = 0; waitT = 0f }
    }
    private val tmp = FloatArray(2)

    /** One step of the driver for an UNDERWAY pose (from pose()). The planned route is the reference: the bow swings
     *  at a limited rate of turn towards a point ahead on the route (further the faster it goes), the hull moves
     *  where the bow points, the throttle closes the gap to where the timetable wants it, `clear` (m/s) caps it for
     *  traffic. Lined up with the pontoon over the last metres; where the route leaves a pontoon the opposite way
     *  to the bow (a pontoon square to the canal), it backs out first and turns in open water. */
    fun steer(d: Drive, t: Trip, pose: FloatArray, dt: Float, yawRate: Float, accel: Float, vmax: Float, clear: Float) {
        val rx = pose[0]; val ry = pose[1]; val rv = pose[3]; val rem = pose[5]
        val li = pose[7].toInt(); val s = pose[8]; val len = legLen(t, li)
        val o = tmp
        point(t, li, s + 2f, o); val ax = o[0]; val ay = o[1]
        point(t, li, s - 2f, o)
        var tx = ax - o[0]; var ty = ay - o[1]; val tl = hypot(tx, ty)
        if (tl < 1e-3f) { tx = cos(d.h); ty = sin(d.h) } else { tx /= tl; ty /= tl }
        val ex = rx - d.x; val ey = ry - d.y
        val behind = ex * tx + ey * ty                 // > 0: the boat is behind the timetable's point
        val cross = -ex * ty + ey * tx                 // sideways off the route
        val sb = s - behind                            // the boat's own place along the route
        if (d.astern == 0) {
            point(t, li, 16f, o); val p0x = o[0]; val p0y = o[1]; point(t, li, 0f, o)
            val dep = atan2(p0y - o[1], p0x - o[0])
            d.astern = if (sb < 10f && abs(LiveBoats.wrap(dep - d.h)) > 2.0f) 1 else 2
        }
        if (d.astern == 1 && (sb > 20f || rem < 30f)) d.astern = 2
        val L = (8f + abs(d.v) * 1.7f).coerceIn(8f, 24f)
        point(t, li, sb + L, o)
        var hd = atan2(o[1] - d.y, o[0] - d.x)
        if (hypot(o[0] - d.x, o[1] - d.y) < 1.5f) hd = d.h
        if (d.astern == 1) {
            // backing out: the stern leads along the route, the bow swings slowly the other way
            hd = LiveBoats.wrap(hd + PI.toFloat())
            val want = (LiveBoats.wrap(hd - d.h) * 1.2f).coerceIn(-yawRate * 0.5f, yawRate * 0.5f)
            d.yawV += (want - d.yawV) * (1f - exp(-dt * 2f))
            d.h = LiveBoats.wrap(d.h + d.yawV * dt)
            val vt = -min(2.0f, max(0.4f, clear))
            d.v += (vt - d.v).coerceIn(-0.6f * dt, 0.6f * dt)
            d.x += cos(d.h) * d.v * dt; d.y += sin(d.h) * d.v * dt
            return
        }
        // the last stretch: bow on the pontoon's line so it comes alongside, not nose first
        val eh = endHeading(t, li)
        if (!eh.isNaN() && rem < 20f) { val w = 1f - rem / 20f; hd += LiveBoats.wrap(eh - hd) * w * w }
        val dh = LiveBoats.wrap(hd - d.h)
        // rate of turn: rudder authority grows with speed; a big swing is made slowly, nearly on the spot
        val big = abs(dh) > 1.1f
        val maxYaw = yawRate * if (big) 0.9f else (0.45f + 0.55f * min(1f, abs(d.v) / 2.5f))
        val want = (dh * 1.5f).coerceIn(-maxYaw, maxYaw)
        d.yawV += (want - d.yawV) * (1f - exp(-dt * 2.2f))
        d.h = LiveBoats.wrap(d.h + d.yawV * dt)
        var vt = rv + (behind * 0.3f).coerceIn(-2.5f, 2.5f)
        if (big) vt = min(vt, 0.9f)
        if (clear < vt) { d.waitT += dt; if (d.waitT < 20f) vt = clear } else d.waitT = max(0f, d.waitT - dt)
        vt = vt.coerceIn(0f, vmax * 1.12f)
        val acc = if (vt > d.v) accel * 1.8f else 1.2f
        d.v += (vt - d.v).coerceIn(-acc * dt, acc * dt)
        d.x += cos(d.h) * d.v * dt; d.y += sin(d.h) * d.v * dt
        // a hull well off the route (a corner taken wide) is eased back before it can reach a quay
        if (!big && abs(cross) > 5f) { val k = (abs(cross) - 5f) * min(1f, dt * 0.5f) * sign(cross); d.x += -ty * k; d.y += tx * k }
        // the last metres: the thrusters walk it onto the berth
        if (rem < 7f && s > len * 0.5f) { val k = 1f - exp(-dt * 1.4f * (1f - rem / 7f)); d.x += (rx - d.x) * k; d.y += (ry - d.y) * k }
    }

    private fun smooth01(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3f - 2f * c) }

    private fun at(leg: Leg, s: Float, out: FloatArray) {
        val p = leg.pts; val n = p.size / 2
        val f = (s / STEP).coerceIn(0f, (n - 1).toFloat()); val i = min(f.toInt(), n - 2); val k = f - i
        out[0] = p[i * 2] + (p[i * 2 + 2] - p[i * 2]) * k; out[1] = p[i * 2 + 1] + (p[i * 2 + 3] - p[i * 2 + 1]) * k
    }

    /** the planned length of the leg between two pontoons (straight distance x1.2 while not planned yet) */
    fun legLength(a: Int, b: Int): Float = legs[key(a, b)]?.len ?: (hypot(berths[a].x - berths[b].x, berths[a].y - berths[b].y) * 1.2f)

    // ---------------------------------------------------------------- planning one leg
    private fun build(a: Int, b: Int): Leg {
        val A = berths[a]; val B = berths[b]
        val aax = cos(A.axis); val aay = sin(A.axis)
        // which way along the pontoon to leave and to come in: the way the canal route actually runs at each end
        // (not the straight line between the stops, which in a bending canal can point back the way the boat came)
        val raw = nav.path(A.x + A.nx * 8f, A.y + A.ny * 8f, B.x + B.nx * 8f, B.y + B.ny * 8f)
        val d0 = along(raw, 45f, false); val d1 = along(raw, 45f, true)
        val sa = if (d0[0] * aax + d0[1] * aay >= 0f) 1f else -1f
        // out from the pontoon the way a hull leaves it: bow first along the pontoon, easing away from it only once
        // under way (a boat can't step sideways off the berth), then out into the canal
        val e1x = A.x + aax * sa * 12f + A.nx * 1.5f; val e1y = A.y + aay * sa * 12f + A.ny * 1.5f
        var ex = A.x + aax * sa * 28f + A.nx * 7f; var ey = A.y + aay * sa * 28f + A.ny * 7f
        val hasE1 = nav.clearLine(A.x, A.y, e1x, e1y, 1.5f)
        if (!hasE1 || !nav.clearLine(e1x, e1y, ex, ey, 2f)) { ex = A.x + A.nx * 7f + aax * sa * 10f; ey = A.y + A.ny * 7f + aay * sa * 10f }
        val hasEx = nav.clearLine(if (hasE1) e1x else A.x, if (hasE1) e1y else A.y, ex, ey, 1.5f)
        val fx = if (hasEx) ex else A.x; val fy = if (hasEx) ey else A.y
        // into the next pontoon: the last stretch parallel to it, so it comes alongside instead of nosing in
        val bax = cos(B.axis); val bay = sin(B.axis)
        val sb = if (d1[0] * bax + d1[1] * bay >= 0f) 1f else -1f
        val ix = B.x - bax * sb * 30f + B.nx * 6f; val iy = B.y - bay * sb * 30f + B.ny * 6f
        val i1x = B.x - bax * sb * 13f + B.nx * 1.5f; val i1y = B.y - bay * sb * 13f + B.ny * 1.5f
        val hasI1 = nav.clearLine(i1x, i1y, B.x, B.y, 1.5f)
        val hasIn = hasI1 && nav.clearLine(ix, iy, i1x, i1y, 1.5f)
        val tx = if (hasIn) ix else B.x; val ty = if (hasIn) iy else B.y
        val pts = ArrayList<Float>()
        pts.add(A.x); pts.add(A.y)
        if (hasE1 && hasEx) { pts.add(e1x); pts.add(e1y) }
        if (hasEx) { pts.add(ex); pts.add(ey) }
        val mid = nav.path(fx, fy, tx, ty)
        if (mid.size == 4 && !nav.clearLine(fx, fy, tx, ty, 1f)) {
            // the manoeuvring points ended up somewhere the search can't get out of (boxed in by landing stages or a
            // bridge's abutments): the plain route between the two berths' water sides instead
            pts.clear(); pts.add(A.x); pts.add(A.y)
            for (i in 0 until raw.size) pts.add(raw[i])
            pts.add(B.x); pts.add(B.y)
            val r = resample(chaikin(pts.toFloatArray()))
            val r0 = along(r, 12f, false); val r1 = along(r, 12f, true)
            val oa = if (r0[0] * aax + r0[1] * aay >= 0f) 1f else -1f
            val ob = if (r1[0] * bax + r1[1] * bay >= 0f) 1f else -1f
            return Leg(r, (r.size / 2 - 1) * STEP, atan2(aay * oa, aax * oa), atan2(bay * ob, bax * ob))
        }
        for (i in 2 until mid.size) pts.add(mid[i])
        if (hasIn) { pts.add(i1x); pts.add(i1y); pts.add(B.x); pts.add(B.y) } else if (pts[pts.size - 2] != B.x || pts[pts.size - 1] != B.y) { pts.add(B.x); pts.add(B.y) }
        val r = resample(chaikin(pts.toFloatArray()))
        // alongside, the hull lies along the pontoon, pointing the way the planned route really leaves / comes in
        val r0 = along(r, 12f, false); val r1 = along(r, 12f, true)
        val oa = if (r0[0] * aax + r0[1] * aay >= 0f) 1f else -1f
        val ob = if (r1[0] * bax + r1[1] * bay >= 0f) 1f else -1f
        return Leg(r, (r.size / 2 - 1) * STEP, atan2(aay * oa, aax * oa), atan2(bay * ob, bax * ob))
    }

    /** direction of travel over the first (or last) `d` metres of a polyline */
    private fun along(p: FloatArray, d: Float, fromEnd: Boolean): FloatArray {
        val n = p.size / 2
        var acc = 0f; var k = 0
        val i0 = if (fromEnd) n - 1 else 0; val step = if (fromEnd) -1 else 1
        var i = i0
        while (k < n - 1) { val j = i + step; acc += hypot(p[j * 2] - p[i * 2], p[j * 2 + 1] - p[i * 2 + 1]); i = j; k++; if (acc >= d) break }
        val ax = p[i0 * 2]; val ay = p[i0 * 2 + 1]; val bx = p[i * 2]; val by = p[i * 2 + 1]
        val l = max(hypot(bx - ax, by - ay), 1e-3f)
        return if (fromEnd) floatArrayOf((ax - bx) / l, (ay - by) / l) else floatArrayOf((bx - ax) / l, (by - ay) / l)
    }

    /** corner cutting (3 passes, ends kept): a curve a hull can follow. The route hugs the inside of bends, so a
     *  cut that would clip a quay corner is refused and that corner stays as it was. */
    private fun chaikin(p0: FloatArray): FloatArray {
        var p = p0
        repeat(3) {
            val n = p.size / 2; if (n < 3) return@repeat
            val o = ArrayList<Float>(n * 4)
            o.add(p[0]); o.add(p[1])
            for (i in 1 until n - 1) {
                val px = p[i * 2 - 2]; val py = p[i * 2 - 1]; val cx = p[i * 2]; val cy = p[i * 2 + 1]; val nx = p[i * 2 + 2]; val ny = p[i * 2 + 3]
                val qx = cx * 0.75f + px * 0.25f; val qy = cy * 0.75f + py * 0.25f
                val rx = cx * 0.75f + nx * 0.25f; val ry = cy * 0.75f + ny * 0.25f
                if (nav.clearLine(qx, qy, rx, ry, 1.0f)) { o.add(qx); o.add(qy); o.add(rx); o.add(ry) } else { o.add(cx); o.add(cy) }
            }
            o.add(p[p.size - 2]); o.add(p[p.size - 1])
            p = o.toFloatArray()
        }
        return p
    }

    private fun resample(p: FloatArray): FloatArray {
        val out = ArrayList<Float>(); out.add(p[0]); out.add(p[1])
        var carry = 0f
        for (i in 0 until p.size / 2 - 1) {
            val ax = p[i * 2]; val ay = p[i * 2 + 1]; val bx = p[i * 2 + 2]; val by = p[i * 2 + 3]
            val l = hypot(bx - ax, by - ay); if (l < 1e-4f) continue
            var d = STEP - carry
            while (d <= l) { out.add(ax + (bx - ax) * d / l); out.add(ay + (by - ay) * d / l); d += STEP }
            carry = l - (d - STEP)
        }
        out.add(p[p.size - 2]); out.add(p[p.size - 1])
        if (out.size < 4) { out.add(p[p.size - 2]); out.add(p[p.size - 1]) }
        return out.toFloatArray()
    }

    // ---------------------------------------------------------------- disk cache (legs survive restarts and new timetables)
    private fun file() = cacheDir?.let { File(it, "fleet_legs.bin") }
    private fun loadCache() {
        val f = file() ?: return
        if (!f.exists()) return
        try {
            DataInputStream(f.inputStream().buffered()).use { d ->
                if (d.readLong() != sig) return
                val n = d.readInt()
                repeat(n) {
                    val k = d.readLong(); val sh = d.readFloat(); val eh = d.readFloat(); val m = d.readInt()
                    val p = FloatArray(m) { d.readFloat() }
                    legs[k] = Leg(p, (m / 2 - 1) * STEP, sh, eh)
                }
            }
        } catch (_: Throwable) { legs.clear() }
    }
    @Synchronized private fun saveCache() {
        val f = file() ?: return
        try {
            val tmp = File(f.parentFile, f.name + ".tmp")
            DataOutputStream(tmp.outputStream().buffered()).use { d ->
                val snap = HashMap(legs)
                d.writeLong(sig); d.writeInt(snap.size)
                for ((k, l) in snap) { d.writeLong(k); d.writeFloat(l.startH); d.writeFloat(l.endH); d.writeInt(l.pts.size); for (v in l.pts) d.writeFloat(v) }
            }
            tmp.renameTo(f)
        } catch (_: Throwable) { }
    }

    companion object {
        const val DOCKED = 0; const val UNDERWAY = 1
        const val STEP = 2f
        const val LEG_VERSION = 5
        fun key(a: Int, b: Int) = (a.toLong() shl 32) or (b.toLong() and 0xffffffffL)
    }
}
