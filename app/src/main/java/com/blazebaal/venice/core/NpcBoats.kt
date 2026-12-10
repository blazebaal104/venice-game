// Boats driven by NPCs (core/NpcCatalog): people going about their day on the moored-boat hulls (core/BoatCatalog).
// Each one gets a trip between two real places (landmarks and ACTV stops), a route planned along the canals
// (core/RoutePlanner, on a worker thread) and drives it like a Venetian would:
//  * keeps to the right of the canal, slows down in the narrow rii and before the bends, at its own pace;
//  * looks ahead for the player and for the other NPC boats with a closest-point-of-approach test (where and when
//    the two will be nearest if nobody changes course) and acts on it like the rules of the road say:
//      head on      -> both alter to starboard (it moves over to its right and eases off);
//      crossing     -> the player coming from its right has the way: it slows and passes astern of him;
//                      from its left it holds on but still eases off if the player does not give way;
//      overtaken    -> it holds its line, moves to the right and lets the player by;
//      too close    -> it gets out of the way: turns away from him and opens the throttle;
//    and it never takes a step that would bring its hull within half a metre of the player's or another boat's;
//  * steers off quay walls and the moored boats (feelers ahead, the collision boxes of core/Obstacles);
//  * if the player rams it, it stops, waits a little (angry), and goes on.
// Spawned out of sight (150-450 m from the player) and dropped when far away or at the end of the trip.
package com.blazebaal.venice.core

import java.util.Random
import java.util.concurrent.Executors
import kotlin.math.*

class NpcBoats(private val world: WorldMap, private val catalog: BoatCatalog, private val places: List<Destinations.Place>) {
    class Npc(val id: Int, val type: NpcCatalog.Type, val variant: BoatCatalog.Variant, var x: Float, var y: Float, var heading: Float) {
        @Volatile var route: FloatArray? = null
        var seg = 0
        var speed = 0f
        var yawRate = 0f
        var cruise = 5f
        @Volatile var state = PLANNING
        var timer = 0f
        /** how hard it is giving way right now (0..1) and how far right of the route it keeps (m) */
        var yielding = 0f; var lane = 0f
        /** seconds pushed against something without moving */
        var stuck = 0f
        var dest: Destinations.Place? = null
        val halfLen get() = variant.len / 2
        val halfBeam get() = variant.beam / 2
        /** what the renderer and the collisions use: x, y, heading, variant, speed (5 floats = a moving boat) */
        val pose = FloatArray(5)
    }

    companion object {
        const val PLANNING = 0; const val CRUISING = 1; const val STOPPED = 2; const val ARRIVED = 3; const val ANGRY = 4
        const val SPAWN_MIN = 150f; const val SPAWN_MAX = 450f; const val DROP = 600f
    }

    val npcs = ArrayList<Npc>()
    /** the boats to draw this frame (Npc.pose), refreshed by update */
    val poses = ArrayList<FloatArray>()
    /** collision boxes for the player: x, y, heading, half length, half beam, sound kind */
    val boxes = ArrayList<FloatArray>()
    var target = 12
    private val rnd = Random(20261210L)
    private var nextId = 0
    private var spawnT = 0f
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "npc-boats").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val pending = java.util.concurrent.atomic.AtomicInteger()
    private var playerH = 0f
    /** the player's hull, as a capsule: half length of its middle segment and radius */
    var playerHalfLen = 3.24f; var playerHalfBeam = 1.32f
    private val usable: Map<String, List<BoatCatalog.Variant>> =
        catalog.variants.filter { !it.covered }.groupBy { it.base }

    /** hour: local hour of the day; player: position, heading, speed (m/s, forward) */
    fun update(dt: Float, px: Float, py: Float, pHeading: Float, pSpeed: Float, hour: Int, moored: List<FloatArray>) {
        if (dt <= 0f) return
        // drop the ones far away or done
        npcs.removeAll { (it.state != PLANNING && hypot(it.x - px, it.y - py) > DROP) || (it.state == ARRIVED && it.timer > 8f) || (it.state == PLANNING && it.timer > 20f) }
        spawnT -= dt
        if (spawnT <= 0f && npcs.size < target && pending.get() < 2) { spawnT = 1.2f; spawn(px, py, hour) }
        val pvx = cos(pHeading) * pSpeed; val pvy = sin(pHeading) * pSpeed
        playerH = pHeading
        for (n in npcs) {
            n.timer += dt
            if (n.state == PLANNING) continue
            drive(n, dt, px, py, pvx, pvy, moored)
        }
        poses.clear(); boxes.clear()
        for (n in npcs) {
            if (n.state == PLANNING) continue
            n.pose[0] = n.x; n.pose[1] = n.y; n.pose[2] = n.heading; n.pose[3] = n.variant.id.toFloat(); n.pose[4] = n.speed
            poses.add(n.pose)
            if (hypot(n.x - px, n.y - py) < 150f) boxes.add(floatArrayOf(n.x, n.y, n.heading, n.halfLen * 0.94f, n.halfBeam, n.variant.hitKind.toFloat()))
        }
    }

    /** the player hit this boat (from the collision code): it stops and sulks for a while */
    fun rammed(x: Float, y: Float) {
        val n = npcs.minByOrNull { hypot(it.x - x, it.y - y) } ?: return
        if (hypot(n.x - x, n.y - y) > n.halfLen + 6f) return
        n.state = ANGRY; n.timer = 0f; n.speed *= 0.3f
    }

    // ---------------------------------------------------------------- spawning
    private fun spawn(px: Float, py: Float, hour: Int) {
        // a start out of sight on roomy water, a place to go 250-1500 m away
        var sx = 0f; var sy = 0f; var ok = false
        for (tries in 0 until 30) {
            val a = rnd.nextFloat() * 2f * PI.toFloat(); val d = SPAWN_MIN + rnd.nextFloat() * (SPAWN_MAX - SPAWN_MIN)
            sx = px + cos(a) * d; sy = py + sin(a) * d
            if (roomy(sx, sy, 7f) && npcs.none { hypot(it.x - sx, it.y - sy) < 30f }) { ok = true; break }
        }
        if (!ok) return
        val type = NpcCatalog.pick(hour, rnd)
        val variant = variantFor(type) ?: return
        val dest = Destinations.choose(places, sx, sy, 250f, 1500f, type.role.dest, rnd) ?: return
        val n = Npc(nextId++, type, variant, sx, sy, rnd.nextFloat() * 2f * PI.toFloat())
        n.cruise = (type.role.cruiseLo + rnd.nextFloat() * (type.role.cruiseHi - type.role.cruiseLo)) * type.speedMul
        n.dest = dest
        npcs.add(n)
        pending.incrementAndGet()
        exec.execute {
            val r = try { RoutePlanner(world).plan(sx, sy, dest.x, dest.y, 1.5f) } catch (e: Throwable) { null }
            if (r != null && r.size >= 4) {
                n.route = r; n.seg = 0
                n.heading = atan2(r[3] - r[1], r[2] - r[0])
                n.timer = 0f
                n.state = CRUISING
            }
            pending.decrementAndGet()
        }
    }

    private fun variantFor(type: NpcCatalog.Type): BoatCatalog.Variant? {
        val bases = type.role.bases.filter { usable.containsKey(it.first) }
        if (bases.isEmpty()) return null
        var x = rnd.nextFloat() * bases.sumOf { it.second.toDouble() }.toFloat()
        var base = bases.last().first
        for ((b, w) in bases) { if (x < w) { base = b; break }; x -= w }
        val list = usable[base] ?: return null
        return list[rnd.nextInt(list.size)]
    }

    private fun roomy(x: Float, y: Float, r: Float): Boolean {
        if (world.solid(x, y) > 0.2f) return false
        for (k in 0 until 8) { val a = k * PI.toFloat() / 4f; if (world.solid(x + cos(a) * r, y + sin(a) * r) > 0.3f) return false }
        return true
    }

    // ---------------------------------------------------------------- driving
    // Angles are counter-clockwise (x east, y north): a positive bearing is on the LEFT (port), negative on the right.
    private fun drive(n: Npc, dt: Float, px: Float, py: Float, pvx: Float, pvy: Float, moored: List<FloatArray>) {
        val r = n.route ?: return
        val segs = r.size / 2 - 1
        // progress along the route: the segment we are on
        while (n.seg < segs - 1) {
            val ax = r[n.seg * 2]; val ay = r[n.seg * 2 + 1]; val bx = r[n.seg * 2 + 2]; val by = r[n.seg * 2 + 3]
            val l2 = (bx - ax) * (bx - ax) + (by - ay) * (by - ay)
            val k = if (l2 < 1e-3f) 1f else ((n.x - ax) * (bx - ax) + (n.y - ay) * (by - ay)) / l2
            if (k >= 1f || hypot(n.x - bx, n.y - by) < max(6f, n.variant.len)) n.seg++ else break
        }
        val ex = r[r.size - 2]; val ey = r[r.size - 1]
        val toEnd = hypot(ex - n.x, ey - n.y)
        if (n.state == CRUISING && n.seg >= segs - 1 && toEnd < 12f) { n.state = ARRIVED; n.timer = 0f }
        val look = 10f + abs(n.speed) * 1.5f + n.variant.len
        val aim = pointAhead(r, n.seg, n.x, n.y, look)
        val dx = cos(n.heading); val dy = sin(n.heading)
        val rx = dy; val ry = -dx                        // starboard (right) of the heading
        // canal width across the boat: keep to the right; slow in the narrow rii and before a sharp bend
        val wr = free(n.x, n.y, rx, ry, 30f); val wl = free(n.x, n.y, -rx, -ry, 30f)
        val width = wr + wl
        val keepRight = ((wr - wl) / 2f + min(width * 0.18f, 6f)).coerceIn(min(0f, -wl + n.halfBeam + 1f), max(0f, wr - n.halfBeam - 1f))
        val far = pointAhead(r, n.seg, n.x, n.y, look * 2.2f)
        val bend = abs(angleDiff(atan2(far[1] - aim[1], far[0] - aim[0]), atan2(aim[1] - n.y, aim[0] - n.x)))
        var vWant = n.cruise
        vWant = min(vWant, 1.5f + (width - 6f).coerceAtLeast(0f) * 0.35f)
        vWant *= (1f - (bend / 1.6f).coerceIn(0f, 0.6f))
        if (n.state == ARRIVED || toEnd < 30f) vWant = min(vWant, max(0.3f, toEnd * 0.15f))
        n.lane += (keepRight - n.lane) * min(1f, dt * 0.6f)
        var desired = atan2(aim[1] + ry * n.lane - n.y, aim[0] + rx * n.lane - n.x)

        // ---- the player: when and how close will we pass (closest point of approach), and what the rules say
        var turn = 0f                  // course alteration, rad (+ left, - right)
        var speedMul = 1f
        var flee = Float.NaN           // heading to run off on, when he is right on top of us
        val vx = dx * n.speed; val vy = dy * n.speed
        val relx = px - n.x; val rely = py - n.y
        val dist = hypot(relx, rely)
        val safe = n.halfLen + 8f
        if (dist < 150f) {
            val rvx = pvx - vx; val rvy = pvy - vy
            val rv2 = rvx * rvx + rvy * rvy
            val tcpa = if (rv2 < 1e-3f) 0f else (-(relx * rvx + rely * rvy) / rv2).coerceIn(0f, 30f)
            val dcpa = hypot(relx + rvx * tcpa, rely + rvy * tcpa)
            val bearing = angleDiff(atan2(rely, relx), n.heading)
            val pSpeed = hypot(pvx, pvy)
            val rel = abs(angleDiff(atan2(pvy, pvx), n.heading))
            val closing = if (dist > 0.1f) -(relx * rvx + rely * rvy) / dist else 0f
            if (dist < safe && (closing > 0.3f || dist < n.halfLen + 4f)) {
                // he is on top of us: get out of the way, away from him and a little ahead
                flee = atan2(-rely, -relx)
                speedMul = 1.4f
            } else if (tcpa < 12f && dcpa < safe + 6f) {
                val u = ((safe + 6f - dcpa) / (safe + 6f)).coerceIn(0f, 1f) * (1f - tcpa / 14f).coerceIn(0.25f, 1f)
                when {
                    pSpeed < 1f -> { turn = if (bearing > 0f) -0.7f * u else 0.7f * u; speedMul = 1f - 0.4f * u }   // he is stopped in our way: go round
                    rel > 2.4f -> { turn = -0.8f * u; speedMul = 1f - 0.4f * u }                                    // head on: alter to starboard
                    abs(bearing) > 2.2f -> { turn = -0.4f * u; speedMul = 1f - 0.25f * u }                          // overtaken: move right, let him by
                    bearing < 0f -> { turn = -0.5f * u; speedMul = 1f - 0.85f * u }                                 // he comes from our right: give way, pass astern
                    else -> { if (u > 0.5f) turn = -0.9f * u; speedMul = 1f - 0.3f * u }                            // from our left: stand on, but dodge if he doesn't
                }
            }
        }
        // ---- the other NPC boats: the same test; the one that has the other on its right (or meets it head on) gives way
        var backOff = false
        for (o in npcs) {
            if (o === n || o.state == PLANNING) continue
            val ox = o.x - n.x; val oy = o.y - n.y
            val d = hypot(ox, oy); if (d > 70f) continue
            val ovx = cos(o.heading) * o.speed - vx; val ovy = sin(o.heading) * o.speed - vy
            val v2 = ovx * ovx + ovy * ovy
            val t = if (v2 < 1e-3f) 0f else (-(ox * ovx + oy * ovy) / v2).coerceIn(0f, 20f)
            val dc = hypot(ox + ovx * t, oy + ovy * t)
            val b = angleDiff(atan2(oy, ox), n.heading)
            val room = n.halfLen + o.halfLen
            if (d < room + 2f && abs(b) < 1.3f) {
                // nose to nose or right behind it: the younger one backs off and both bear right
                if (n.id > o.id) backOff = true
                turn = min(turn, -0.8f); speedMul = min(speedMul, 0.2f)
            } else if (dc < n.halfBeam + o.halfBeam + 5f && t < 10f) {
                val u = (1f - t / 12f).coerceIn(0.3f, 1f)
                val headOn = abs(angleDiff(o.heading, n.heading)) > 2.4f
                if (headOn) { turn = min(turn, -0.6f * u); speedMul = min(speedMul, 1f - 0.3f * u) }
                else if (b < 0f) { turn = min(turn, -0.3f * u); speedMul = min(speedMul, 1f - 0.7f * u) }
            }
        }
        if (n.state == ANGRY) { speedMul = 0f; if (n.timer > 6f) n.state = CRUISING }

        // ---- the course to hold: the route (or the escape), altered, then the nearest free heading to it
        desired = if (!flee.isNaN()) flee else desired + turn.coerceIn(-1.2f, 1.2f)
        val feel = 6f + abs(n.speed) * 2f + n.halfLen
        var course = Float.NaN
        for (o in floatArrayOf(0f, -0.3f, 0.3f, -0.6f, 0.6f, -0.9f, 0.9f, -1.3f, 1.3f)) {
            if (!blocked(n, desired + o, feel, moored)) { course = desired + o; break }
        }
        if (course.isNaN()) { course = n.heading + (if (wl > wr) 1f else -1f); vWant = min(vWant, 0.6f) }
        if (!flee.isNaN()) vWant = max(vWant * speedMul, min(n.cruise * 1.3f, 6f).coerceAtLeast(3f)) else vWant *= speedMul
        // stuck (pushed against something): back off for a while, then try again; give up out of sight
        if (abs(n.speed) < 0.3f && n.state == CRUISING && vWant > 0.5f) n.stuck += dt else if (n.stuck < 5f) n.stuck = 0f
        if (n.stuck > 5f) { vWant = -1f; course = n.heading + 0.6f; if (n.stuck > 8f) n.stuck = 0f else n.stuck += dt }
        if (backOff) vWant = -0.8f
        if (n.stuck > 0f && dist > 140f && n.timer > 40f && abs(n.speed) < 0.3f) { n.state = ARRIVED; n.timer = 7f }
        n.yielding += ((1f - speedMul).coerceIn(0f, 1f) - n.yielding) * min(1f, dt * 2f)

        // ---- helm and throttle: a long boat turns slower, nothing turns standing still
        val maxYaw = (1.1f - n.variant.len * 0.06f).coerceIn(0.25f, 0.9f) * (0.3f + 0.7f * (abs(n.speed) / 3f).coerceAtMost(1f))
        val err = angleDiff(course, n.heading)
        val yawWant = (err * 1.5f).coerceIn(-maxYaw, maxYaw)
        n.yawRate += (yawWant - n.yawRate) * min(1f, dt * 3f)
        n.heading += n.yawRate * dt
        val acc = if (vWant > n.speed) 0.8f + n.cruise * 0.05f + (if (!flee.isNaN()) 1.5f else 0f) else 2.2f
        n.speed += (vWant - n.speed).coerceIn(-acc * dt, acc * dt)
        val nx = n.x + cos(n.heading) * n.speed * dt; val ny = n.y + sin(n.heading) * n.speed * dt
        val end = if (n.speed >= 0f) n.halfLen else -n.halfLen
        // never drive into anyone: a step that would bring the hull closer than half a metre to the player's or to
        // another NPC's hull (capsules) is not taken, unless it moves away from them
        if (world.solid(nx + cos(n.heading) * end, ny + sin(n.heading) * end) < 0.45f && !intrudes(n, nx, ny, px, py)) { n.x = nx; n.y = ny } else n.speed = 0f
    }

    private fun intrudes(n: Npc, nx: Float, ny: Float, px: Float, py: Float): Boolean {
        fun gap(x: Float, y: Float, h: Float, l: Float, b: Float, ox: Float, oy: Float, oh: Float, ol: Float, ob: Float) =
            segGap(x, y, h, max(0f, l - b), ox, oy, oh, max(0f, ol - ob)) - b - ob
        val gNow = gap(n.x, n.y, n.heading, n.halfLen, n.halfBeam, px, py, playerH, playerHalfLen, playerHalfBeam)
        val gNew = gap(nx, ny, n.heading, n.halfLen, n.halfBeam, px, py, playerH, playerHalfLen, playerHalfBeam)
        if (gNew < 0.5f && gNew < gNow) return true
        for (o in npcs) {
            if (o === n || o.state == PLANNING || abs(o.x - nx) > 30f || abs(o.y - ny) > 30f) continue
            val a = gap(n.x, n.y, n.heading, n.halfLen, n.halfBeam, o.x, o.y, o.heading, o.halfLen, o.halfBeam)
            val b = gap(nx, ny, n.heading, n.halfLen, n.halfBeam, o.x, o.y, o.heading, o.halfLen, o.halfBeam)
            if (b < 0.5f && b < a) return true
        }
        return false
    }

    /** distance between two segments: centre (x, y), direction h, half length l */
    private fun segGap(x: Float, y: Float, h: Float, l: Float, ox: Float, oy: Float, oh: Float, ol: Float): Float {
        val ax = x - cos(h) * l; val ay = y - sin(h) * l; val bx = x + cos(h) * l; val by = y + sin(h) * l
        val cx = ox - cos(oh) * ol; val cy = oy - sin(oh) * ol; val ex = ox + cos(oh) * ol; val ey = oy + sin(oh) * ol
        fun ps(px: Float, py: Float, sx: Float, sy: Float, tx: Float, ty: Float): Float {
            val vx = tx - sx; val vy = ty - sy; val l2 = vx * vx + vy * vy
            val k = if (l2 < 1e-6f) 0f else (((px - sx) * vx + (py - sy) * vy) / l2).coerceIn(0f, 1f)
            return hypot(px - sx - vx * k, py - sy - vy * k)
        }
        // crossing segments touch
        fun side(px: Float, py: Float, sx: Float, sy: Float, tx: Float, ty: Float) = (tx - sx) * (py - sy) - (ty - sy) * (px - sx)
        if (side(cx, cy, ax, ay, bx, by) * side(ex, ey, ax, ay, bx, by) < 0f && side(ax, ay, cx, cy, ex, ey) * side(bx, by, cx, cy, ex, ey) < 0f) return 0f
        return min(min(ps(ax, ay, cx, cy, ex, ey), ps(bx, by, cx, cy, ex, ey)), min(ps(cx, cy, ax, ay, bx, by), ps(ex, ey, ax, ay, bx, by)))
    }

    /** a point `ahead` metres further along the route from the segment we are on */
    private fun pointAhead(r: FloatArray, seg: Int, x: Float, y: Float, ahead: Float): FloatArray {
        var i = seg; var left = ahead
        var cx = x; var cy = y
        val n = r.size / 2
        while (i < n - 1) {
            val bx = r[i * 2 + 2]; val by = r[i * 2 + 3]
            val d = hypot(bx - cx, by - cy)
            if (d >= left) return floatArrayOf(cx + (bx - cx) / d * left, cy + (by - cy) / d * left)
            left -= d; cx = bx; cy = by; i++
        }
        return floatArrayOf(r[r.size - 2], r[r.size - 1])
    }

    /** open water from (x, y) along (ux, uy), up to `max` metres */
    private fun free(x: Float, y: Float, ux: Float, uy: Float, max: Float): Float {
        var d = 1f
        while (d < max) { if (world.solid(x + ux * d, y + uy * d) > 0.5f) return d; d += 1.5f }
        return max
    }

    private fun blocked(n: Npc, a: Float, len: Float, moored: List<FloatArray>): Boolean {
        val ux = cos(a); val uy = sin(a)
        var d = n.halfLen
        while (d < len) {
            val x = n.x + ux * d; val y = n.y + uy * d
            if (world.solid(x, y) > 0.4f) return true
            for (m in moored) {
                if (abs(m[0] - x) > 14f || abs(m[1] - y) > 14f) continue
                val c = cos(m[2]); val s = sin(m[2]); val lx = (x - m[0]) * c + (y - m[1]) * s; val ly = -(x - m[0]) * s + (y - m[1]) * c
                if (abs(lx) < m[3] + 1f && abs(ly) < m[4] + 1f) return true
            }
            d += 2f
        }
        return false
    }

    private fun angleDiff(a: Float, b: Float): Float {
        var d = a - b
        while (d > PI) d -= (2 * PI).toFloat()
        while (d < -PI) d += (2 * PI).toFloat()
        return d
    }
}

/** Places people go: the landmarks of core/Places and the ACTV stops (assets/landmarks/actv.txt), with their kind. */
object Destinations {
    class Place(val name: String, val x: Float, val y: Float, val kind: Int)

    private val stationWords = listOf("Ferrovia", "Piazzale Roma", "Tronchetto", "Stazione Marittima", "Terminal", "Santa Lucia")
    private val islandWords = listOf("Murano", "Burano", "Lido", "Certosa", "Clemente", "Lazzaretto", "San Michele", "Cimitero", "Giudecca",
        "Punta Sabbioni", "San Francesco", "Torcello", "Sant'Elena", "Mazzorbo", "Redentore", "Zitelle", "Palanca", "San Giorgio")

    fun kindOf(name: String, landmark: Boolean): Int = when {
        stationWords.any { name.contains(it, ignoreCase = true) } -> NpcCatalog.DEST_STATION
        islandWords.any { name.contains(it, ignoreCase = true) } -> NpcCatalog.DEST_ISLAND
        landmark -> NpcCatalog.DEST_MONUMENT
        else -> NpcCatalog.DEST_STOP
    }

    /** landmarks (Places.named, kind 1) + ACTV stop lines `name<TAB>x<TAB>y...` */
    fun build(landmarks: List<Places.World>, actvLines: List<String>): List<Place> {
        val out = ArrayList<Place>()
        for (l in landmarks) if (l.kind == 1) out.add(Place(l.name, l.x, l.y, kindOf(l.name, true)))
        for (line in actvLines) {
            val p = line.split('\t'); if (p.size < 3) continue
            val x = p[1].toFloatOrNull() ?: continue; val y = p[2].toFloatOrNull() ?: continue
            val name = p[0].replace(Regex("\\s*\"[^\"]*\"\\s*$"), "").trim()
            out.add(Place(name, x, y, kindOf(name, false)))
        }
        return out
    }

    /** a destination from (x, y) between minD and maxD away, by kind weights; nearer ones a little likelier */
    fun choose(places: List<Place>, x: Float, y: Float, minD: Float, maxD: Float, kindW: FloatArray, rnd: Random): Place? {
        var tot = 0.0
        val w = DoubleArray(places.size)
        val mid = (minD + maxD) / 2; val spread = (maxD - minD) / 2 + 1f
        for ((i, p) in places.withIndex()) {
            val d = hypot(p.x - x, p.y - y)
            if (d < minD || d > maxD * 1.3f) continue
            val k = kindW[p.kind].toDouble() + 0.02
            val g = exp(-((d - mid) / spread).toDouble().pow(2.0))
            w[i] = k * (0.3 + g); tot += w[i]
        }
        if (tot <= 0.0) return null
        var r = rnd.nextDouble() * tot
        for ((i, p) in places.withIndex()) { if (r < w[i]) return p; r -= w[i] }
        return null
    }
}
