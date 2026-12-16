// The vaporetto timetable turned into fixed paths. Every trip of the day (ACTV's official GTFS timetable) gets its
// whole route planned once, pontoon to pontoon through the canals (core/Navigator, legs shared between trips and
// cached on disk), with the timetable's arrival and departure time at every stop. Where a boat is at timetable time
// t is then a pure function: docked at a pontoon, or a known distance along a known leg with a smooth speed
// profile (pulls away, cruises, brakes into the stop). Nothing is steered or re-planned at run time, so no boat can
// wander off: ACTV's live positions only say how early or late each trip is running (render/LiveBoats).
package com.blazebaal.venice.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

/** a vaporetto berth: alongside a pontoon (x, y), the pontoon's axis, its stop name and lookup key, the water side */
class Berth(val x: Float, val y: Float, val axis: Float, val name: String, val key: String, val nx: Float, val ny: Float)

class FleetPlan(private val nav: Navigator, private val berths: List<Berth>, private val cacheDir: File?, bundled: (() -> java.io.InputStream?)? = null) {
    /** one trip of the day: the pontoons it calls at (indices into berths) and absolute times (s since midnight) */
    class Trip(val id: String, val line: String, val head: String, val berth: IntArray, val arr: IntArray, val dep: IntArray) {
        val legKeys = LongArray(berth.size - 1) { key(berth[it], berth[it + 1]) }
        val start get() = dep[0]
        val end get() = arr[arr.size - 1]
    }
    /** a planned leg: points every STEP m from pontoon a to pontoon b, heading when leaving / when coming alongside */
    class Leg(val pts: FloatArray, val len: Float, val startH: Float, val endH: Float, val clr: ByteArray)

    @Volatile var trips: List<Trip> = emptyList(); private set
    private val legs = ConcurrentHashMap<Long, Leg>()
    @Volatile var pending = 0; private set
    private var worker: Thread? = null
    // berth positions rounded to the metre: the same layout planned on the build machine matches the phone's
    private val sig: Long = berths.fold(LEG_VERSION.toLong()) { h, b -> h * 31 + b.x.roundToLong() * 7 + b.y.roundToLong() }

    init {
        // the routes baked at build time for ACTV's whole timetable (assets), then the ones planned on this phone
        bundled?.let { open -> try { open()?.use { readLegs(it) } } catch (_: Throwable) { } }
        file()?.takeIf { it.exists() }?.let { f -> try { f.inputStream().use { readLegs(it) } } catch (_: Throwable) { } }
    }
    val legCount get() = legs.size

    fun ready(t: Trip): Boolean { for (k in t.legKeys) if (!legs.containsKey(k)) return false; return true }

    /** the legs a timetable needs that aren't planned yet, the ones needed soonest first */
    fun missing(list: List<Trip>, nowSecs: Float): List<Long> {
        val need = HashMap<Long, Float>()
        for (t in list) {
            if (t.end < nowSecs - 60) continue
            val urgency = max(0f, t.start - nowSecs)
            for (k in t.legKeys) if (!legs.containsKey(k)) need[k] = min(need[k] ?: Float.MAX_VALUE, urgency)
        }
        return need.entries.sortedBy { it.value }.map { it.key }
    }

    /** plans the given legs now, on `threads` threads, and keeps them (the loading screen, and the build machine) */
    fun buildAll(keys: Collection<Long>, threads: Int, progress: ((Int, Int) -> Unit)? = null) {
        val todo = keys.filter { !legs.containsKey(it) }
        if (todo.isEmpty()) return
        val pool = java.util.concurrent.Executors.newFixedThreadPool(threads.coerceAtLeast(1))
        val done = java.util.concurrent.atomic.AtomicInteger()
        for (k in todo) pool.execute {
            legs[k] = buildOrDirect(k)
            progress?.invoke(done.incrementAndGet(), todo.size)
        }
        pool.shutdown(); pool.awaitTermination(1, java.util.concurrent.TimeUnit.HOURS)
        saveCache()
    }

    /** new timetable. Its routes were planned in the loading screen (or baked into the app); any still missing - a
     *  timetable that changed while playing - are planned one at a time, slowly, at the lowest priority */
    fun setTrips(list: List<Trip>, nowSecs: Float, background: Boolean = true) {
        trips = list
        worker?.interrupt()
        if (!background) { pending = 0; return }
        val order = missing(list, nowSecs)
        pending = order.size
        if (order.isEmpty()) return
        worker = Thread({
            var since = 0
            for (k in order) {
                if (Thread.currentThread().isInterrupted) return@Thread
                if (!legs.containsKey(k)) legs[k] = buildOrDirect(k)
                pending--
                if (++since >= 40) { since = 0; saveCache() }
                try { Thread.sleep(40) } catch (_: InterruptedException) { return@Thread }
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
        if (time < t.dep[0] - 600 || time > t.arr[n - 1] + 600) return -1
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
        val wOut = smooth01(s / 22f); h = dockIn + FleetPlan.wrap(h - dockIn) * wOut
        val wIn = 1f - smooth01((leg.len - s) / 10f); h += FleetPlan.wrap(leg.endH - h) * wIn
        out[0] = px; out[1] = py; out[2] = h
        return UNDERWAY
    }

    /** The inverse of pose(): the timetable time at which the trip is `s` metres along leg `li` (the same
     *  pull-away / cruise / brake-in profile, solved for the time). */
    fun timeAt(t: Trip, li: Int, s: Float): Float {
        val leg = legs[t.legKeys.getOrNull(li) ?: return Float.NaN] ?: return Float.NaN
        val dur = max(1, t.arr[li + 1] - t.dep[li]).toFloat()
        val a = (45f / max(leg.len, 1f)).coerceIn(0.12f, 0.4f)
        val vp = 1f / (1f - a)
        val e = (s / max(leg.len, 1f)).coerceIn(0f, 1f)
        val f = when {
            e < vp * a / 2f -> sqrt(2f * a * e / vp)
            e > 1f - vp * a / 2f -> 1f - sqrt(2f * a * (1f - e) / vp)
            else -> e / vp + a / 2f
        }
        return t.dep[li] + f.coerceIn(0f, 1f) * dur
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
    /** a hull sailing a trip. It keeps its own place on the route (leg, metres along it, or alongside a stop): the
     *  timetable only says how hard to push, so a late boat finishes its leg late instead of being dragged across
     *  the city to where the timetable says it should be. */
    class Drive {
        var x = 0f; var y = 0f; var h = 0f; var v = 0f; var yawV = 0f; var acc = 0f
        var trip: Trip? = null
        var leg = -1            // the leg it is sailing, -1 alongside
        var stop = 0            // alongside: which stop of the trip
        var s = 0f              // metres along the leg
        var astern = 0          // 0 not decided yet on this leg, 1 backing out of the berth, 2 ahead
        var waitT = 0f
        var dockT = 0f          // seconds alongside
        var dockLate = 0f       // how late (s) it came alongside
        /** sideways offset from the route (m, + to port) the traffic logic asks for: keeping right of an oncoming
         *  boat, overtaking a slower one on its left; `lat` follows it smoothly */
        var latWant = 0f; var lat = 0f
        /** what is capping the speed: 0 nothing, 1 a boat ahead going the same way (queue: wait for it to move),
         *  2 head-on / crossing / docked / the player (deadlock watchdog applies: the schedule wins) */
        var clearKind = 0
        /** seconds held up before the watchdog creeps: the priority winner goes first, the yielder waits longer */
        var waitLimit = 7f
    }
    private val tmp = FloatArray(2); private val ref = FloatArray(9)

    /** One step of the driver at timetable time `time`. Returns DOCKED, UNDERWAY, or -1 when the trip isn't on the
     *  water (not started, finished, not planned). `clear` (m/s) caps the speed for traffic ahead. */
    fun drive(d: Drive, t: Trip, time: Float, dt: Float, yawRate: Float, accel: Float, vmax: Float, clear: Float, canSnap: Boolean = true): Int {
        val st = pose(t, time, ref)
        if (st < 0 && !(d.trip === t && d.leg >= 0 && time <= t.end + 600)) return -1
        val n = t.berth.size
        val refStop = if (st == DOCKED) ref[6].toInt() else if (st == UNDERWAY) ref[7].toInt() else n - 1
        val refProg = when (st) { DOCKED -> refStop.toFloat(); UNDERWAY -> refStop + ref[8] / max(legLen(t, refStop), 1f); else -> (n - 1).toFloat() }
        val ownProg = if (d.leg < 0) d.stop.toFloat() else d.leg + d.s / max(legLen(t, d.leg), 1f)
        // a new trip, or more than a whole leg behind (a long pause, a big jump in the live delay): onto the plan
        // (in sight of the camera it never jumps: it just keeps sailing, late)
        if (d.trip !== t || canSnap && refProg - ownProg > 1.2f) {
            d.trip = t; d.x = ref[0]; d.y = ref[1]; d.h = ref[2]; d.v = ref[3]; d.yawV = 0f; d.astern = 0; d.waitT = 0f
            if (st == DOCKED || st < 0) { d.leg = -1; d.stop = refStop } else { d.leg = refStop; d.s = ref[8]; d.astern = 2 }
            return if (d.leg < 0) DOCKED else UNDERWAY
        }
        if (dt <= 0f) return if (d.leg < 0) DOCKED else UNDERWAY
        val v0 = d.v
        if (d.leg < 0) {
            // alongside: hold the berth, the hull settles parallel to the pontoon
            val b = berths[t.berth[d.stop]]
            val dh = if (d.stop > 0) endHeading(t, d.stop - 1) else legs[t.legKeys[0]]?.startH ?: d.h
            val k = 1f - exp(-dt * 0.9f)
            d.x += (b.x - d.x) * k; d.y += (b.y - d.y) * k
            if (!dh.isNaN()) d.h = FleetPlan.wrap(d.h + FleetPlan.wrap(dh - d.h) * (1f - exp(-dt * 0.7f)))
            d.v *= exp(-dt * 2f); d.yawV *= exp(-dt * 3f)
            d.dockT += dt
            // cast off when the timetable has it under way (or already further on) - and it has stood alongside long
            // enough: its usual stop, cut short by however late it came in (at least 5 s, people get on and off),
            // so a delayed boat makes up time at the stops instead of racing between them
            val ks = d.stop
            val planned = (t.dep[ks] - t.arr[ks]).toFloat().coerceAtLeast(0f)
            val minDwell = if (ks == 0) 0f else max(min(5f, planned), planned - d.dockLate)
            if (d.stop < n - 1 && d.dockT >= minDwell && (st == UNDERWAY && refStop >= d.stop || st == DOCKED && refStop > d.stop)) {
                d.leg = d.stop; d.s = 0f; d.astern = 0; d.waitT = 0f
            }
            d.acc = (d.v - v0) / dt
            return if (d.leg < 0) DOCKED else UNDERWAY
        }
        // under way on its own leg: how far the timetable's point is ahead of it, along the route
        val li = d.leg; val len = legLen(t, li)
        val behind = when {
            st == UNDERWAY && refStop == li -> ref[8] - d.s
            refProg > li + 1f || st == DOCKED && refStop > li || st < 0 -> (len - d.s) + 40f
            else -> -(d.s + 20f)                                       // ahead of the timetable: ease off
        }
        val refV = if (st == UNDERWAY && refStop == li) ref[3] else vmax * 0.8f
        steer(d, t, li, len, behind, refV, dt, yawRate, accel, vmax, clear)
        // where it now is along its route: the nearest point a little either side of the last
        val p = legs[t.legKeys[li]]!!.pts; val np = p.size / 2
        val i0 = max(0, ((d.s - 4f) / STEP).toInt()); val i1 = min(np - 1, ((d.s + 8f + abs(d.v) * dt * 4f) / STEP).toInt() + 1)
        var bi = i0; var bd = Float.MAX_VALUE
        for (i in i0..i1) { val dx = p[i * 2] - d.x; val dy = p[i * 2 + 1] - d.y; val q = dx * dx + dy * dy; if (q < bd) { bd = q; bi = i } }
        d.s = max(d.s, bi * STEP)
        // alongside the next pontoon
        val rem = len - d.s
        if (rem < 1.2f || rem < 3f && abs(d.v) < 0.6f) {
            d.leg = -1; d.stop = li + 1; d.astern = 0; d.dockT = 0f; d.lat = 0f; d.latWant = 0f
            d.dockLate = max(0f, time - t.arr[li + 1])
        }
        d.acc = (d.v - v0) / dt
        return if (d.leg < 0) DOCKED else UNDERWAY
    }

    /** metres left on the leg it is sailing (0 alongside) */
    fun remaining(d: Drive): Float { val t = d.trip ?: return 0f; return if (d.leg < 0) 0f else legLen(t, d.leg) - d.s }

    /** The planned route is the reference: the bow swings at a limited rate of turn towards a point ahead on the
     *  route (further the faster it goes), the hull moves where the bow points, the throttle closes the gap to the
     *  timetable, slowed for bends, tight water and traffic. Lined up with the pontoon over the last metres; where
     *  the route leaves a pontoon the opposite way to the bow (a pontoon square to the canal), it backs out first. */
    private fun steer(d: Drive, t: Trip, li: Int, len: Float, behind: Float, refV: Float, dt: Float, yawRate: Float, accel: Float, vmax: Float, clear: Float) {
        val o = tmp
        val sb = d.s; val rem = len - sb
        if (d.astern == 0) {
            point(t, li, 16f, o); val p0x = o[0]; val p0y = o[1]; point(t, li, 0f, o)
            val dep = atan2(p0y - o[1], p0x - o[0])
            d.astern = if (sb < 10f && abs(FleetPlan.wrap(dep - d.h)) > 2.0f) 1 else 2
        }
        if (d.astern == 1 && (sb > 20f || rem < 30f)) d.astern = 2
        val L = (7f + abs(d.v) * 1.5f).coerceIn(7f, 17f)
        // the sideways offset traffic asks for, never wider than the water allows, less near the pontoons.
        // It fades out at low speed and while the deadlock watchdog is creeping: steering at a point 8 m to
        // the side while stopped is what swung two battelli broadside across the Canal Grande, each turning
        // on the spot towards its offset and never getting there because the other capped its speed at zero
        val roomHere = min(room(t, li, sb + L), room(t, li, sb + L * 2f))
        val latMax = max(0f, roomHere - 2.4f) * if (sb < 25f || rem < 35f) 0.4f else 1f
        val lw = d.latWant.coerceIn(-latMax, latMax) * (abs(d.v) / 2f).coerceIn(0.25f, 1f)
        d.lat += (lw - d.lat).coerceIn(-1.2f * dt, 1.2f * dt)
        point(t, li, sb + L + 2f, o); val fx = o[0]; val fy = o[1]
        point(t, li, sb + L, o)
        val routeDir = atan2(fy - o[1], fx - o[0])
        if (d.lat != 0f) { var nx = fx - o[0]; var ny = fy - o[1]; val nl = max(hypot(nx, ny), 1e-3f); nx /= nl; ny /= nl; o[0] += -ny * d.lat; o[1] += nx * d.lat }
        var hd = atan2(o[1] - d.y, o[0] - d.x)
        if (hypot(o[0] - d.x, o[1] - d.y) < 1.5f) hd = d.h
        // never aim more than ~37 degrees off the route direction (the pontoon line-up below still applies):
        // a vaporetto has no business ending up perpendicular to its canal, and if it somehow is, this is
        // what swings the bow back onto the route instead of holding it broadside
        if (d.astern != 1 && rem >= 20f) hd = routeDir + FleetPlan.wrap(hd - routeDir).coerceIn(-0.65f, 0.65f)
        if (d.astern == 1) {
            // backing out: the stern leads along the route, the bow swings slowly the other way
            hd = FleetPlan.wrap(hd + PI.toFloat())
            val want = (FleetPlan.wrap(hd - d.h) * 1.2f).coerceIn(-yawRate * 0.5f, yawRate * 0.5f)
            d.yawV += (want - d.yawV) * (1f - exp(-dt * 2f))
            d.h = FleetPlan.wrap(d.h + d.yawV * dt)
            val vt = -min(2.0f, max(0.4f, clear))
            d.v += (vt - d.v).coerceIn(-0.6f * dt, 0.6f * dt)
            d.x += cos(d.h) * d.v * dt; d.y += sin(d.h) * d.v * dt
            return
        }
        // the last stretch: bow on the pontoon's line so it comes alongside, not nose first
        val eh = endHeading(t, li)
        if (!eh.isNaN() && rem < 20f) { val w = 1f - rem / 20f; hd += FleetPlan.wrap(eh - hd) * w * w }
        val dh = FleetPlan.wrap(hd - d.h)
        // rate of turn: rudder authority grows with speed; a big swing is made slowly, nearly on the spot
        val big = abs(dh) > 1.1f || abs(FleetPlan.wrap(d.h - routeDir)) > 0.65f   // incl. broadside across the canal: swing back at full yaw, creeping
        val maxYaw = yawRate * if (big) 0.9f else (0.45f + 0.55f * min(1f, abs(d.v) / 2.5f))
        val want = (dh * 1.5f).coerceIn(-maxYaw, maxYaw)
        d.yawV += (want - d.yawV) * (1f - exp(-dt * 2.2f))
        d.h = FleetPlan.wrap(d.h + d.yawV * dt)
        var vt = refV + (behind * 0.3f).coerceIn(-2.5f, 2.5f)
        if (big) vt = if (rem > 12f) max(min(vt, 0.9f), 0.8f) else min(vt, 0.9f)   // broadside recovery: creep while swinging back, even if ahead of the timetable
        // slow for the bends ahead: a hull turns at most yawRate, so a bend of radius R allows yawRate * R
        val span = (12f + abs(d.v) * 5f).coerceAtMost(45f)
        point(t, li, sb + 1f, o); var qx = o[0]; var qy = o[1]
        point(t, li, sb + 4f, o); val h1 = atan2(o[1] - qy, o[0] - qx)
        point(t, li, sb + span, o); qx = o[0]; qy = o[1]
        point(t, li, sb + span + 3f, o); val h2 = atan2(o[1] - qy, o[0] - qx)
        val bend = abs(FleetPlan.wrap(h2 - h1)) + abs(dh) * 0.7f
        if (bend > 0.05f) vt = min(vt, max(1.2f, yawRate * 0.85f * span / bend))
        // and where it's tight (a narrow stretch, moored boats close by): dead slow, as in the rii
        val room = min(room(t, li, sb), room(t, li, sb + 12f + abs(d.v) * 2f))
        vt = min(vt, 2.2f + room * 0.45f)
        // braking into the stop: at a rate the hull can manage
        vt = min(vt, sqrt(2f * 0.35f * max(0f, rem - 1f)) + 0.3f)
        // under way between stops it never just stops (ahead of the timetable it dawdles, it doesn't park
        // mid-canal); only traffic below may hold it, and the watchdog bounds that too
        if (rem > 25f) vt = max(vt, 0.7f)
        // traffic: it slows and waits a while - but the timetable is authoritative, so a boat held up by
        // anything but a same-direction queue (head-on, crossing, docked in the way, the player sitting on
        // its route) creeps forward after 7 s and keeps creeping faster until it is past: two battelli
        // capping each other at zero, and the queue behind them, used to block a canal for good. A follower
        // in a queue never creeps into its leader; it resumes when the leader's own watchdog moves it
        if (clear < vt) {
            d.waitT += dt; vt = clear
            if (d.clearKind == 2 && d.waitT > d.waitLimit && rem > 12f) vt = max(vt, min(1.6f, 0.4f + (d.waitT - d.waitLimit) * 0.25f))
        } else d.waitT = max(0f, d.waitT - dt * 2f)
        vt = vt.coerceIn(0f, vmax * 1.12f)
        val acc = if (vt > d.v) accel * 1.8f else 1.2f
        d.v += (vt - d.v).coerceIn(-acc * dt, acc * dt)
        d.x += cos(d.h) * d.v * dt; d.y += sin(d.h) * d.v * dt
        // the last metres: the thrusters walk it onto the berth
        if (rem < 7f) { point(t, li, len, o); val k = 1f - exp(-dt * 1.4f * (1f - rem / 7f)); d.x += (o[0] - d.x) * k; d.y += (o[1] - d.y) * k }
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
    /** a leg planned through the water, or - when the search fails (the long lagoon crossings of the motonavi, out
     *  past the edge of the map's water) - the straight line between the two stops, so the trip still exists: the boat
     *  is on the water and on the map instead of missing for good (and the failed search isn't tried on every update) */
    private fun buildOrDirect(k: Long): Leg {
        val a = (k ushr 32).toInt(); val b = (k and 0xffffffffL).toInt()
        try { return build(a, b) } catch (_: Throwable) { }
        val A = berths[a]; val B = berths[b]
        val r = resample(floatArrayOf(A.x, A.y, A.x + A.nx * 10f, A.y + A.ny * 10f, B.x + B.nx * 10f, B.y + B.ny * 10f, B.x, B.y))
        val h = atan2(B.y - A.y, B.x - A.x)
        return mkLeg(r, h, h)
    }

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
            return mkLeg(r, atan2(aay * oa, aax * oa), atan2(bay * ob, bax * ob))
        }
        for (i in 2 until mid.size) pts.add(mid[i])
        if (hasIn) { pts.add(i1x); pts.add(i1y); pts.add(B.x); pts.add(B.y) } else if (pts[pts.size - 2] != B.x || pts[pts.size - 1] != B.y) { pts.add(B.x); pts.add(B.y) }
        val r = resample(chaikin(pts.toFloatArray()))
        // alongside, the hull lies along the pontoon, pointing the way the planned route really leaves / comes in
        val r0 = along(r, 12f, false); val r1 = along(r, 12f, true)
        val oa = if (r0[0] * aax + r0[1] * aay >= 0f) 1f else -1f
        val ob = if (r1[0] * bax + r1[1] * bay >= 0f) 1f else -1f
        return mkLeg(r, atan2(aay * oa, aax * oa), atan2(bay * ob, bax * ob))
    }

    /** a leg with the room around it measured every 4 m (0.5 m units, up to 12 m): the driver slows where it's tight */
    private fun mkLeg(r: FloatArray, sh: Float, eh: Float): Leg {
        val n = r.size / 2; val c = ByteArray(n)
        var i = 0
        while (i < n) { val v = (nav.clearance(r[i * 2], r[i * 2 + 1], 12f) * 2f).toInt().coerceIn(0, 24).toByte(); c[i] = v; if (i + 1 < n) c[i + 1] = v; i += 2 }
        return Leg(r, (n - 1) * STEP, sh, eh, c)
    }
    /** room (m) around leg li at s */
    fun room(t: Trip, li: Int, s: Float): Float {
        val k = t.legKeys.getOrNull(li) ?: return 12f; val l = legs[k] ?: return 12f
        val i = (s / STEP).toInt().coerceIn(0, l.clr.size - 1); return l.clr[i] / 2f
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
                // the cut reaches at most 18 m back along each side: a gentle bend, not a chord across the canal
                val fa = min(0.25f, 18f / max(hypot(px - cx, py - cy), 1e-3f)); val fb = min(0.25f, 18f / max(hypot(nx - cx, ny - cy), 1e-3f))
                val qx = cx + (px - cx) * fa; val qy = cy + (py - cy) * fa
                val rx = cx + (nx - cx) * fb; val ry = cy + (ny - cy) * fb
                if (nav.clearLine(qx, qy, rx, ry, 3.0f) || !nav.clearLine(cx, cy, cx, cy, 3.0f) && nav.clearLine(qx, qy, rx, ry, 1.0f)) { o.add(qx); o.add(qy); o.add(rx); o.add(ry) } else { o.add(cx); o.add(cy) }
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

    /** "FLG2", deflated: signature, then per leg its key, headings, the first point and every following point as
     *  a centimetre step from the one before (2 m apart, so a short each), and the room along it */
    /** more legs from a stream (the server's newer routes): they replace the same legs planned before */
    fun addLegs(input: java.io.InputStream) = readLegs(input, true)

    private fun readLegs(input: java.io.InputStream, override: Boolean = false) {
        DataInputStream(java.util.zip.InflaterInputStream(input).buffered(1 shl 16)).use { d ->
            if (d.readInt() != 0x464c4732) return
            if (d.readLong() != sig) return
            val n = d.readInt()
            repeat(n) {
                val k = d.readLong(); val sh = d.readFloat(); val eh = d.readFloat(); val m = d.readInt()
                val p = FloatArray(m * 2)
                var x = d.readFloat(); var y = d.readFloat(); p[0] = x; p[1] = y
                for (i in 1 until m) { x += d.readShort() / 100f; y += d.readShort() / 100f; p[i * 2] = x; p[i * 2 + 1] = y }
                val c = ByteArray(m); d.readFully(c)
                val l = Leg(p, (m - 1) * STEP, sh, eh, c)
                if (override) legs[k] = l else legs.putIfAbsent(k, l)
            }
        }
    }
    /** all the legs planned so far, in the format above */
    fun writeLegs(out: java.io.OutputStream) {
        DataOutputStream(java.util.zip.DeflaterOutputStream(out, java.util.zip.Deflater(9)).buffered(1 shl 16)).use { d ->
            val snap = java.util.TreeMap(legs)
            d.writeInt(0x464c4732); d.writeLong(sig); d.writeInt(snap.size)
            for ((k, l) in snap) {
                val m = l.pts.size / 2
                d.writeLong(k); d.writeFloat(l.startH); d.writeFloat(l.endH); d.writeInt(m)
                var x = l.pts[0]; var y = l.pts[1]; d.writeFloat(x); d.writeFloat(y)
                for (i in 1 until m) {
                    // steps quantised against the reconstructed point, so the rounding never adds up along the leg
                    val sx = ((l.pts[i * 2] - x) * 100f).roundToInt().coerceIn(-32000, 32000); val sy = ((l.pts[i * 2 + 1] - y) * 100f).roundToInt().coerceIn(-32000, 32000)
                    d.writeShort(sx); d.writeShort(sy); x += sx / 100f; y += sy / 100f
                }
                d.write(l.clr)
            }
        }
    }
    @Synchronized private fun saveCache() {
        val f = file() ?: return
        try {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.outputStream().use { writeLegs(it) }
            tmp.renameTo(f)
        } catch (_: Throwable) { }
    }

    companion object {
        fun wrap(a: Float): Float { var x = a; while (x > PI) x -= (2 * PI).toFloat(); while (x < -PI) x += (2 * PI).toFloat(); return x }
        const val DOCKED = 0; const val UNDERWAY = 1
        const val STEP = 2f
        const val LEG_VERSION = 9
        fun key(a: Int, b: Int) = (a.toLong() shl 32) or (b.toLong() and 0xffffffffL)
    }
}
