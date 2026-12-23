// Boats driven by NPCs (core/NpcCatalog): people going about their day on the boats you really see in Venice (the
// mototopo delivering goods, the varnished taxi, the barchino and the sandolo with an outboard, the topa, the gondola).
// Each one gets a trip between two real places (landmarks and ACTV stops), a route planned along the canals round the
// vaporetto pontoons and the piers (core/RoutePlanner, on a worker thread), smoothed into curves, and drives it:
//  * straight and brisk: a pure-pursuit helm on a lookahead point well ahead, damped, no hunting left and right;
//    the speed is the boat's own (a mototopo ~11 km/h, a taxi up to ~30 in open water), less in the narrow rii;
//  * keeps to the right, moving over slowly; senses the canal and the obstacles 8 times a second, not every frame;
//  * looks ahead for the player and the other boats (closest point of approach) and follows the rules of the road:
//      head on -> both move over to starboard; the player coming from its right -> it slows and passes astern;
//      overtaken -> it moves right and lets him by; too close -> it gets out of the way;
//  * never takes a step that would bring its hull within half a metre of the player's or another boat's, nor into
//    a pontoon, a pier, a vaporetto or a moored boat;
//  * if the player rams it, it stops, waits a little, and goes on.
// Spawned out of sight (150-450 m from the player) and dropped when far away or at the end of the trip.
package com.blazebaal.venice.core

import java.util.Random
import java.util.concurrent.Executors
import kotlin.math.*

class NpcBoats(private val world: WorldMap, private val catalog: BoatCatalog, private val places: List<Destinations.Place>) {
    /** someone aboard: stand (true) or sit, position and heading in the boat's frame, who (for the colours) */
    class Rider(val stand: Boolean, val x: Float, val y: Float, val z: Float, val yaw: Float, val type: NpcCatalog.Type)

    class Npc(val id: Int, val type: NpcCatalog.Type, val variant: BoatCatalog.Variant, var x: Float, var y: Float, var heading: Float) {
        @Volatile var route: FloatArray? = null
        var seg = 0
        var speed = 0f
        var yawRate = 0f
        var cruise = 5f
        /** this driver's pace (0.85..1.1) and whether they open it up in the lagoon (most do, some just cruise) */
        var pace = 1f; var flatOut = true
        /** how they drive in town: 0 calm (slower than most), 1 normal, 2 in a hurry (noticeably faster in the canals) */
        var style = 1
        /** rowed (no engine) */
        var rowing = false
        /** water across the boat (m, both sides, up to 120) sensed twice a second, and ahead along the route */
        var width = 40f; var widthAhead = 40f; var openT = 0f
        @Volatile var state = PLANNING
        var timer = 0f
        /** how hard it is giving way right now (0..1) */
        var yielding = 0f
        /** how far right of the route it keeps (m), and what it is moving over to */
        var lane = 0f; var laneWant = 0f
        /** sensing (8 Hz): canal width either side, the width-limited speed, the avoidance offset and how long it holds */
        var senseT = 0f; var wr = 10f; var wl = 10f; var limit = 5f; var dodge = 0f; var dodgeT = 0f
        var stuck = 0f
        /** seconds spent frozen in a vaporetto's path: past a few, it reverses out - the battello never waits */
        var vapWait = 0f
        var dest: Destinations.Place? = null
        val riders = ArrayList<Rider>()
        val halfLen get() = variant.len / 2
        val halfBeam get() = variant.beam / 2
        /** this hull's speeds, looked up once (drive() asked the string map every step) */
        val speeds = SPEED[variant.base] ?: Speeds(1.5f, 3f, 5f)
        val topSpeed = speeds.lagoon
        /** collision box, reused (was a fresh FloatArray per boat per step) */
        val box = FloatArray(6)
        /** what the renderer and the collisions use: x, y, heading, variant, speed, rider count, riders (RIDER_F each) */
        var pose = FloatArray(6)
    }

    companion object {
        const val PLANNING = 0; const val CRUISING = 1; const val STOPPED = 2; const val ARRIVED = 3; const val ANGRY = 4
        const val SPAWN_MIN = 150f; const val SPAWN_MAX = 450f; const val DROP = 600f; const val EYE_DROP = 300f
        /** speed by where they are (m/s): in a rio (careful), in a canal like the Canal Grande (calm), flat out in the
         *  open lagoon. A taxi opens up to ~70 km/h out there; the work boats can't go much faster than in town */
        class Speeds(val rio: Float, val canal: Float, val lagoon: Float)
        val SPEED = mapOf(
            "taxi" to Speeds(1.8f, 3.6f, 22.2f), "lancia" to Speeds(1.8f, 3.5f, 12.5f),
            "barchino" to Speeds(1.6f, 3.2f, 9.7f), "mototopo" to Speeds(1.5f, 2.8f, 4.2f), "barge" to Speeds(1.4f, 2.6f, 3.6f),
            "topa" to Speeds(1.5f, 2.8f, 5.5f), "sandolo" to Speeds(1.4f, 2.4f, 5.5f), "sciopon" to Speeds(1.4f, 2.4f, 5f),
            "gondola" to Speeds(1.2f, 1.3f, 1.3f))
        /** top speed of a hull under way (for how far its bow lifts), m/s */
        fun top(base: String) = SPEED[base]?.lagoon ?: 5f
        /** the fleet you see on the water: how common each kind of boat is, whoever drives it */
        val MIX = mapOf("taxi" to 0.22f, "mototopo" to 0.2f, "barchino" to 0.2f, "sandolo" to 0.13f, "lancia" to 0.1f, "topa" to 0.08f,
            "barge" to 0.03f, "sciopon" to 0.02f, "gondola" to 0.02f)
        /** the floats per rider in the pose array: stand, x, y, z, yaw, shirt, trousers, skin, hair */
        const val RIDER_F = 9
    }

    val npcs = ArrayList<Npc>()
    /** the boats to draw this frame (Npc.pose), refreshed by update */
    val poses = ArrayList<FloatArray>()
    /** collision boxes for the player: x, y, heading, half length, half beam, sound kind */
    val boxes = ArrayList<FloatArray>()
    var target = 12
    /** an emergency boat with its siren on (police chase, ambulance): boats near it slow right down and let it by */
    @Volatile var sirenX = Float.NaN; @Volatile var sirenY = Float.NaN
    /** the player's hull: half length, half beam */
    var playerHalfLen = 3.24f; var playerHalfBeam = 1.32f
    /** the police are about on a shift: most keep to the limits then, a good quarter doesn't (else everybody runs, as in the city) */
    @Volatile var law = false
    /** km/h that boat [n] thinks fit where the water is this wide */
    private fun lawful(n: Npc): Float { val lim = Waterways.of(if (n.width >= 117f) 200f else n.width).limit; return if (n.style == 2) lim * (1.35f + (n.id % 7) * 0.13f) else lim * (0.72f + (n.id % 5) * 0.06f) }
    /** the police have it now: gone from here (NpcRunner.take) */
    fun give(id: Int) { npcs.removeAll { it.id == id } }
    private var playerH = 0f
    /** where the host's camera looks (not the hull): a boat spawning astern of the hull can still be right in
     *  front of the eyes when looking round, which is exactly the pop-in people report */
    private var camH = Float.NaN
    @Volatile private var playerX = 0f; @Volatile private var playerY = 0f; @Volatile private var playerV = 0f
    /** the other players in the room when this phone is the host: x, y, heading, vx, vy each. The NPCs are the
     *  room's, not the host's: they spawn round everyone, keep clear of everyone, and only go when far from
     *  everyone (they used to live round the host alone, so a friend across the lagoon sailed an empty world
     *  and crashed into boats that had been dropped for being far from the host, invisible to everyone else) */
    @Volatile var others: List<FloatArray> = emptyList()
    /** the city's cameras while they are watched: x, y, which way they look. Boats are kept passing there; nobody gives way to them */ var eyes: List<FloatArray> = emptyList(); private var eyeT = 0f
    private val rnd = Random(20261210L)
    private var nextId = 0
    private var spawnT = 0f
    private var warmT = 0f
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "npc-boats").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val pending = java.util.concurrent.atomic.AtomicInteger()
    private val usable: Map<String, List<BoatCatalog.Variant>> = catalog.variants.filter { !it.covered && it.base in SPEED }.groupBy { it.base }
    // pointAhead scratch (drive runs on the one NpcRunner thread)
    private val aheadScratch = FloatArray(2); private val probeScratch = FloatArray(2)
    private val aimScratch = FloatArray(2); private val farScratch = FloatArray(2)
    /** solid things in the water near the player, refreshed twice a second: x, y, rotation, half length, half width */
    private val solids = ArrayList<FloatArray>()
    private val pierPolys = ArrayList<FloatArray>()
    private var solidsT = 0f

    /** hour: local hour of the day; player: position, heading, speed (m/s, forward); moored: the moored boats' boxes */
    fun update(dt: Float, px: Float, py: Float, pHeading: Float, pSpeed: Float, hour: Int, moored: List<FloatArray>, others: List<FloatArray> = emptyList(), camHeading: Float = Float.NaN) {
        this.others = others
        if (dt <= 0f) return
        playerH = pHeading; playerX = px; playerY = py; playerV = abs(pSpeed); camH = camHeading
        // an arrived boat only goes once nobody is watching it (it used to vanish 8 s after tying up, in plain
        // sight of whoever was looking at it); far from everyone, or after a good while, it can go
        npcs.removeAll { (it.state != PLANNING && hypot(it.x - px, it.y - py) > DROP && others.none { o -> hypot(it.x - o[0], it.y - o[1]) <= DROP } && eyes.none { o -> hypot(it.x - o[0], it.y - o[1]) <= EYE_DROP }) ||
            (it.state == ARRIVED && it.timer > 8f && (it.timer > 90f || (hypot(it.x - px, it.y - py) > 350f && others.none { o -> hypot(it.x - o[0], it.y - o[1]) <= 350f } && eyes.none { o -> hypot(it.x - o[0], it.y - o[1]) <= 200f }))) ||
            (it.state == PLANNING && it.timer > 20f) }
        // the solid things around (pontoons, piers, vaporetti, moored boats) twice a second
        solidsT -= dt
        if (solidsT <= 0f) {
            solidsT = 0.5f; solids.clear(); pierPolys.clear()
            val (tx, ty) = world.tileCoords(px, py)
            for (j in ty - 2..ty + 2) for (i in tx - 2..tx + 2) world.tilePiers(i, j)?.let { (b, p) -> solids.addAll(b); pierPolys.addAll(p) }
            for (l in arrayOf(Obstacles.stops, Obstacles.boats, moored, Obstacles.reserved)) for (o in l) if (abs(o[0] - px) < 520f && abs(o[1] - py) < 520f) solids.add(o)
        }
        spawnT -= dt
        warmT += dt
        // just after the start the first boats come in close (some pass right by you); afterwards out of sight
        val warm = warmT < 6f
        if (spawnT <= 0f && npcs.size < target && pending.get() < (if (warm) 4 else 2)) {
            spawnT = if (warm) 0.15f else 1.2f
            // spawn round whoever has the emptiest water round them (the host counts as one of the room)
            var ax = px; var ay = py; var emptiest = npcs.count { hypot(it.x - px, it.y - py) < SPAWN_MAX }
            for (o in others) { val c = npcs.count { hypot(it.x - o[0], it.y - o[1]) < SPAWN_MAX }; if (c < emptiest) { emptiest = c; ax = o[0]; ay = o[1] } }
            spawn(ax, ay, hour, warm && ax == px && ay == py)
        }
        // in front of the city's cameras too, while somebody looks at them: two or three boats each, on their way past
        if (eyes.isNotEmpty()) { eyeT -= dt; if (eyeT <= 0f && pending.get() < 3) { eyeT = 0.5f; val e = eyes.minByOrNull { o -> npcs.count { hypot(it.x - o[0], it.y - o[1]) < EYE_DROP } }!!; if (npcs.count { hypot(it.x - e[0], it.y - e[1]) < EYE_DROP } < 3) spawn(e[0], e[1], hour, false, e) } }
        val pvx = cos(pHeading) * pSpeed; val pvy = sin(pHeading) * pSpeed
        for (n in npcs) {
            n.timer += dt
            if (n.state == PLANNING) continue
            if (n.route == null) {
                // adopted on a host change, route still planning: coast on and slow down, never freeze or vanish
                val nx = n.x + cos(n.heading) * n.speed * dt; val ny = n.y + sin(n.heading) * n.speed * dt
                if (world.solid(nx + cos(n.heading) * n.halfLen, ny + sin(n.heading) * n.halfLen) < 0.45f) { n.x = nx; n.y = ny } else n.speed = 0f
                n.speed *= exp(-dt * 0.4f)
                continue
            }
            drive(n, dt, px, py, pvx, pvy)
        }
        poses.clear(); boxes.clear()
        for (n in npcs) {
            if (n.state == PLANNING) continue
            val need = 6 + n.riders.size * RIDER_F
            if (n.pose.size != need) n.pose = FloatArray(need)
            val o = n.pose
            o[0] = n.x; o[1] = n.y; o[2] = n.heading; o[3] = n.variant.id.toFloat(); o[4] = n.speed; o[5] = n.riders.size.toFloat()
            for ((k, r) in n.riders.withIndex()) {
                val b = 6 + k * RIDER_F
                o[b] = if (r.stand) 1f else 0f; o[b + 1] = r.x; o[b + 2] = r.y; o[b + 3] = r.z; o[b + 4] = r.yaw
                o[b + 5] = r.type.shirt.toFloat(); o[b + 6] = r.type.trousers.toFloat(); o[b + 7] = r.type.skin.toFloat(); o[b + 8] = r.type.hair.toFloat()
            }
            poses.add(o)
            val bdx = n.x - px; val bdy = n.y - py
            if (bdx * bdx + bdy * bdy < 22500f) {
                val bx = n.box; bx[0] = n.x; bx[1] = n.y; bx[2] = n.heading; bx[3] = n.halfLen * 0.94f; bx[4] = n.halfBeam; bx[5] = n.variant.hitKind.toFloat()
                boxes.add(bx)
            }
        }
    }

    /** the player hit this boat (from the collision code): it stops and sulks for a while */
    fun rammed(x: Float, y: Float) {
        val n = npcs.minByOrNull { hypot(it.x - x, it.y - y) } ?: return
        if (hypot(n.x - x, n.y - y) > n.halfLen + 6f) return
        n.state = ANGRY; n.timer = 0f; n.speed *= 0.3f
    }

    // ---------------------------------------------------------------- spawning
    private fun spawn(px: Float, py: Float, hour: Int, warm: Boolean = false, eye: FloatArray? = null) {
        var sx = 0f; var sy = 0f; var ok = false
        val lo = if (eye != null) 20f else if (warm) 90f else SPAWN_MIN; val hi = if (eye != null) 240f else if (warm) 320f else SPAWN_MAX
        for (tries in 0 until 30) {
            val a = rnd.nextFloat() * 2f * PI.toFloat(); val d = lo + rnd.nextFloat() * (hi - lo)
            sx = px + cos(a) * d; sy = py + sin(a) * d
            if (eye == null) { if (onYourWay(sx, sy, px, py, warm)) continue }
            else { if (hypot(sx - playerX, sy - playerY) < SPAWN_MIN || others.any { hypot(sx - it[0], sy - it[1]) < SPAWN_MIN }) continue; if (cos(atan2(sy - py, sx - px) - eye[2]) > 0.55f && d < 200f) continue }          // never out of nothing in its picture
            if (roomy(sx, sy, 7f) && npcs.none { hypot(it.x - sx, it.y - sy) < 30f } && solids.none { inBox(it, sx, sy, 6f) }) { ok = true; break }
        }
        if (!ok) return
        val type = NpcCatalog.pick(hour, rnd)
        val variant = variantFor(type) ?: return
        // one for a camera goes where that camera looks
        val dest = (if (eye != null) Destinations.choose(places, px + cos(eye[2]) * 170f, py + sin(eye[2]) * 170f, 0f, 260f, type.role.dest, rnd) else null) ?: Destinations.choose(places, sx, sy, 250f, 1500f, type.role.dest, rnd) ?: return
        val n = Npc(nextId++, type, variant, sx, sy, rnd.nextFloat() * 2f * PI.toFloat())
        val rowing = variant.propulsion == "row" && variant.hp <= 0f && variant.base != "gondola"
        n.rowing = rowing
        n.pace = 0.85f + 0.25f * rnd.nextFloat()
        n.flatOut = rnd.nextFloat() < 0.7f
        n.style = rnd.nextFloat().let { if (it < 0.25f) 0 else if (it < 0.75f) 1 else 2 }
        n.cruise = speedFor(n, 40f)
        n.dest = dest
        seat(n, rowing)
        npcs.add(n)
        planRoute(n, dest, warm, hideIfSeen = true)
    }

    /** plan n's route to dest on the worker; a fresh spawn that someone has come up on meanwhile never appears,
     *  an adopted boat (already on everyone's screen) keeps its heading and just takes the route when it lands */
    private fun planRoute(n: Npc, dest: Destinations.Place, warm: Boolean, hideIfSeen: Boolean) {
        val sx = n.x; val sy = n.y
        pending.incrementAndGet()
        val blocked = ArrayList(solids.filter { it.size < 6 })          // pontoons, piers and vaporetti, not the moored boats
        exec.execute {
            // a small search area round the trip (220 m): a few MB of grid, not tens
            val r = try { RoutePlanner(world).plan(sx, sy, dest.x, dest.y, 1.2f, blocked, 220f) } catch (e: Throwable) { null }
            if (r != null && r.size >= 4 && hideIfSeen && onYourWay(sx, sy, playerX, playerY, warm)) { n.state = ARRIVED; n.timer = 99f }
            else if (r != null && r.size >= 4) {
                val sm = smooth(r)
                n.route = sm; n.seg = 0
                if (hideIfSeen) n.heading = atan2(sm[3] - sm[1], sm[2] - sm[0])
                n.timer = 0f
                n.state = CRUISING
            } else if (!hideIfSeen) { n.state = ARRIVED; n.timer = 0f }   // no route from here: it ties up and goes unseen
            pending.decrementAndGet()
        }
    }

    /** This phone just became the room's host (the old host left): take over the boats everyone already sees,
     *  exactly where they are, same ids, hulls, riders and colours, and plan each a fresh trip from there.
     *  Without this the whole traffic vanished on every host change and trickled back over the next minute.
     *  poses: (id, pose) as received on the NPC channel. Returns how many were taken over. */
    fun adopt(poses: List<Pair<Int, FloatArray>>, hour: Int): Int {
        var taken = 0
        for ((id, p) in poses) {
            if (p.size < 6 || npcs.any { it.id == id || hypot(it.x - p[0], it.y - p[1]) < 12f }) continue
            val variant = catalog.variants.getOrNull(p[3].toInt()) ?: continue
            if (variant.covered || variant.base !in SPEED) continue
            val type = NpcCatalog.pick(hour, rnd)
            val dest = Destinations.choose(places, p[0], p[1], 250f, 1500f, type.role.dest, rnd) ?: continue
            val n = Npc(id, type, variant, p[0], p[1], p[2])
            if (id >= nextId) nextId = id + 1
            n.rowing = variant.propulsion == "row" && variant.hp <= 0f && variant.base != "gondola"
            n.pace = 0.85f + 0.25f * rnd.nextFloat(); n.flatOut = rnd.nextFloat() < 0.7f
            n.style = rnd.nextFloat().let { if (it < 0.25f) 0 else if (it < 0.75f) 1 else 2 }
            n.cruise = speedFor(n, 40f); n.dest = dest
            n.speed = p[4]
            // the riders as they were (pose order: shirt, trousers, skin, hair)
            val nr = p[5].toInt()
            for (k in 0 until nr) {
                val o = 6 + k * RIDER_F
                if (o + RIDER_F > p.size) break
                val t = NpcCatalog.Type(type.id, type.role, type.name, p[o + 5].toInt(), p[o + 6].toInt(), p[o + 8].toInt(), p[o + 7].toInt(),
                    type.thing, type.height, type.patienceMul, type.tipMul, type.speedMul)
                n.riders.add(Rider(p[o] > 0.5f, p[o + 1], p[o + 2], p[o + 3], p[o + 4], t))
            }
            if (n.riders.isEmpty()) seat(n, n.rowing)
            n.state = CRUISING          // drawn and collided with at once; it coasts until its route lands
            npcs.add(n); taken++
            planRoute(n, dest, warm = false, hideIfSeen = false)
        }
        return taken
    }

    /** would a boat appearing here pop up in front of the player? Never closer than 60 m; and nothing in the cone ahead
     *  (±75°) closer than ~15 s at the player's speed (at least 220 m, 120 m just after the start) */
    private fun onYourWay(sx: Float, sy: Float, px: Float, py: Float, warm: Boolean): Boolean {
        if (inTheWay(sx, sy, px, py, playerH, playerV, warm)) return true
        // and not in front of the host's eyes either, wherever the hull points (looking astern counts)
        if (!camH.isNaN() && inTheWay(sx, sy, playerX, playerY, camH, playerV, warm)) return true
        for (o in others) if (inTheWay(sx, sy, o[0], o[1], o[2], hypot(o[3], o[4]), warm)) return true
        return false
    }
    private fun inTheWay(sx: Float, sy: Float, px: Float, py: Float, heading: Float, speed: Float, warm: Boolean): Boolean {
        val dx = sx - px; val dy = sy - py; val d = hypot(dx, dy)
        if (d < 80f) return true
        val ahead = cos(atan2(dy, dx) - heading) > 0.26f
        val reach = max(if (warm) 180f else 240f, speed * 15f)
        return ahead && d < reach
    }

    /** who is aboard and where: the driver at the helm of that kind of boat, and the company some people keep */
    private fun seat(n: Npc, rowing: Boolean) {
        val v = n.variant; val L2 = v.len / 2; val t = n.type
        val console = v.parts.firstOrNull { it.name == "console" }
        when (v.base) {
            "gondola" -> n.riders.add(Rider(true, -L2 * 0.8f, -0.2f, 0.42f, 0f, t))
            "mototopo" -> n.riders.add(Rider(true, -4.3f, 0.72f, 0.92f, 0f, t))   // standing behind the console on the aft deck (Blender model)
            "barge" -> n.riders.add(Rider(true, -3.9f, 0f, 0.8f, 0f, t))
            "taxi" -> n.riders.add(Rider(true, 1.3f, -0.45f, 0.57f, 0f, t))   // at the helm (the model at 0.95 scale)
            "topa" -> n.riders.add(Rider(true, -L2 + 0.9f, 0f, 0.07f, 0f, t))
            else -> when {
                console != null -> n.riders.add(Rider(true, console.x - 0.55f, 0f, console.z, 0f, t))
                rowing -> n.riders.add(Rider(true, -L2 * 0.62f, -0.15f, 0.0f, 0f, t))
                else -> n.riders.add(Rider(false, -L2 + 0.75f, 0.15f, 0.25f, 0f, t))
            }
        }
        // company: couples and families travel together (on the boats that have room)
        val extra = when (t.role.id) { "famiglia" -> 2; "amici" -> 2; "luna_di_miele", "sposa" -> 1; else -> if (rnd.nextFloat() < 0.25f) 1 else 0 }
        val room = v.len > 5f && v.base != "barge" && v.base != "taxi" && v.base != "mototopo"
        for (k in 0 until if (room) extra else 0) {
            val mate = NpcCatalog.byRole[t.role.id]!!.let { it[rnd.nextInt(it.size)] }
            val x = if (v.base == "gondola") -0.85f + k * 1.0f else (-0.1f + k * 0.8f) * L2 * 0.5f
            val z = when (v.base) { "gondola" -> 0.32f; "mototopo" -> 0.72f; "motoscafo" -> 0.75f; "lancia", "barchino" -> 0.5f; else -> 0.35f }
            n.riders.add(Rider(false, x, if (k % 2 == 0) 0.3f else -0.3f, z, if (v.base == "gondola") PI.toFloat() else 0f, mate))
        }
    }

    /** the speed this boat wants for water `width` m wide (rio / canal / lagoon, blended in between) */
    private fun speedFor(n: Npc, width: Float): Float {
        val sp = n.speeds
        if (n.rowing) return 1.3f * n.pace
        val lagoon = if (n.flatOut) sp.lagoon else sp.lagoon * 0.55f + sp.canal * 0.45f
        // in town the driver's style shows: the calm ones dawdle, the ones in a hurry push it (still slow in the rii)
        val town = when (n.style) { 0 -> 0.8f; 2 -> 1.5f; else -> 1f }
        val rio = sp.rio * (if (n.style == 2) 1.2f else if (n.style == 0) 0.85f else 1f); val canal = sp.canal * town
        val v = when {
            width < 12f -> rio
            width < 22f -> rio + (canal - rio) * (width - 12f) / 10f
            width < 80f -> canal
            width < 110f -> canal + (lagoon - canal) * (width - 80f) / 30f
            else -> lagoon
        }
        return v * n.pace
    }

    private fun variantFor(type: NpcCatalog.Type): BoatCatalog.Variant? {
        val bases = NpcCatalog.boatsFor(type.role).filter { usable.containsKey(it.first) }
        if (bases.isEmpty()) return null
        // the role's boats, weighted by how common they are on the water, and less likely the more of that kind are
        // already about (no taxi after taxi after taxi)
        val counts = HashMap<String, Int>(); for (o in npcs) counts.merge(o.variant.base, 1, Int::plus)
        val w = bases.map { (b, rw) -> b to rw * (MIX[b] ?: 0.03f) * 0.3f.pow(counts[b] ?: 0) }
        var x = rnd.nextFloat() * w.sumOf { it.second.toDouble() }.toFloat()
        var base = w.last().first
        for ((b, ww) in w) { if (x < ww) { base = b; break }; x -= ww }
        val list = usable[base] ?: return null
        return list[rnd.nextInt(list.size)]
    }

    private fun roomy(x: Float, y: Float, r: Float): Boolean {
        if (world.solid(x, y) > 0.2f) return false
        for (k in 0 until 8) { val a = k * PI.toFloat() / 4f; if (world.solid(x + cos(a) * r, y + sin(a) * r) > 0.3f) return false }
        return true
    }

    /** two rounds of corner cutting (Chaikin): the planner's straight legs become curves a boat can follow */
    private fun smooth(r: FloatArray): FloatArray {
        var p = r
        repeat(2) {
            val n = p.size / 2
            if (n < 3) return p
            val o = FloatArray((2 * (n - 1)) * 2 + 4)
            var k = 0
            o[k++] = p[0]; o[k++] = p[1]
            for (i in 0 until n - 1) {
                val ax = p[i * 2]; val ay = p[i * 2 + 1]; val bx = p[i * 2 + 2]; val by = p[i * 2 + 3]
                o[k++] = ax * 0.75f + bx * 0.25f; o[k++] = ay * 0.75f + by * 0.25f
                o[k++] = ax * 0.25f + bx * 0.75f; o[k++] = ay * 0.25f + by * 0.75f
            }
            o[k++] = p[p.size - 2]; o[k++] = p[p.size - 1]
            p = o
        }
        return p
    }

    // ---------------------------------------------------------------- driving
    // Angles are counter-clockwise (x east, y north): a positive bearing is on the LEFT (port), negative on the right.
    private fun drive(n: Npc, dt: Float, px: Float, py: Float, pvx: Float, pvy: Float) {
        val r = n.route ?: return
        val segs = r.size / 2 - 1
        while (n.seg < segs - 1) {
            val ax = r[n.seg * 2]; val ay = r[n.seg * 2 + 1]; val bx = r[n.seg * 2 + 2]; val by = r[n.seg * 2 + 3]
            val l2 = (bx - ax) * (bx - ax) + (by - ay) * (by - ay)
            val k = if (l2 < 1e-3f) 1f else ((n.x - ax) * (bx - ax) + (n.y - ay) * (by - ay)) / l2
            if (k >= 1f) n.seg++ else break
        }
        val ex = r[r.size - 2]; val ey = r[r.size - 1]
        val toEnd = hypot(ex - n.x, ey - n.y)
        if (n.state == CRUISING && n.seg >= segs - 1 && toEnd < 12f) { n.state = ARRIVED; n.timer = 0f }
        val dx = cos(n.heading); val dy = sin(n.heading)
        val rx = dy; val ry = -dx                        // starboard (right) of the heading

        // ---- how open the water is, twice a second: across the boat, and where the route goes next (to slow down
        // before a canal, not in it)
        n.openT -= dt
        if (n.openT <= 0f) {
            n.openT = 0.5f
            n.width = free(n.x, n.y, rx, ry, 60f) + free(n.x, n.y, -rx, -ry, 60f)
            pointAhead(r, n.seg, n.x, n.y, 25f + n.speed * n.speed / 3f, aheadScratch)
            pointAhead(r, n.seg, n.x, n.y, 30f + n.speed * n.speed / 3f, probeScratch)
            val ta = atan2(probeScratch[1] - aheadScratch[1], probeScratch[0] - aheadScratch[0])
            n.widthAhead = free(aheadScratch[0], aheadScratch[1], sin(ta), -cos(ta), 60f) + free(aheadScratch[0], aheadScratch[1], -sin(ta), cos(ta), 60f)
        }
        // ---- sensing, 8 times a second: the banks either side, the lane, obstacles right ahead
        n.senseT -= dt
        if (n.senseT <= 0f) {
            n.senseT = 0.125f
            n.wr = free(n.x, n.y, rx, ry, 30f); n.wl = free(n.x, n.y, -rx, -ry, 30f)
            val w = n.wr + n.wl
            // the lane: in a rio the middle; in a canal to the right of the middle, like the vaporetti; out in the
            // lagoon a fixed few metres right of the route (no reason to drift with banks that are far away)
            val want = when {
                n.width < 14f -> (n.wr - n.wl) / 2f
                n.width < 100f -> (n.wr - n.wl) / 2f + min(w * 0.18f, 6f)
                else -> 4f
            }.coerceIn(min(0f, -n.wl + n.halfBeam + 1.5f), max(0f, n.wr - n.halfBeam - 1.5f))
            if (abs(want - n.laneWant) > 0.8f) n.laneWant = want        // small changes in the banks don't move it
            n.limit = speedFor(n, n.width)
            // something solid on the line ahead (pontoon, pier, moored boat, vaporetto): sidestep it, and hold that
            val feel = 8f + abs(n.speed) * 2.5f + n.halfLen
            if (blocked(n, n.heading, feel, 0f)) {
                val goRight = !blocked(n, n.heading, feel, 3f + n.halfBeam)
                val goLeft = !blocked(n, n.heading, feel, -3f - n.halfBeam)
                n.dodge = if (goRight) 3f + n.halfBeam else if (goLeft) -3f - n.halfBeam else n.dodge
                n.dodgeT = 2.5f
            }
        }
        n.dodgeT -= dt
        if (n.dodgeT <= 0f) n.dodge *= max(0f, 1f - dt * 0.5f)
        // the helm looks further ahead the faster it goes: at 70 km/h ~70 m, straight as an arrow
        val look = max(16f, 3.2f * abs(n.speed) + n.variant.len)
        pointAhead(r, n.seg, n.x, n.y, look, aimScratch); val aim = aimScratch
        pointAhead(r, n.seg, n.x, n.y, look * 2f, farScratch); val far = farScratch
        val routeDir = atan2(far[1] - aim[1], far[0] - aim[0])
        val bend = abs(angleDiff(routeDir, atan2(aim[1] - n.y, aim[0] - n.x)))
        // speed: the zone's, slowed in time for narrower water ahead (braking ~2.5 m/s2) and for the bend ahead
        // (a turn of radius R at most sqrt(2.5 R): planing boats lean into it, they don't skid)
        val dAhead = 25f + n.speed * n.speed / 5f
        val vAhead = speedFor(n, n.widthAhead)
        var vWant = min(n.limit, sqrt(vAhead * vAhead + 2f * 2.5f * dAhead))
        if (bend > 0.05f) { val rad = look / (2f * sin(bend / 2f)); vWant = min(vWant, max(1.5f, sqrt(2.5f * rad))) }
        if (n.state == ARRIVED || toEnd < 30f) vWant = min(vWant, max(0.3f, toEnd * 0.12f))
        if (toEnd < 30f + n.speed * n.speed / 5f) vWant = min(vWant, max(2f, sqrt(2f * 2.5f * toEnd)))

        // most of those in a hurry ease off when they see who is ahead; one in four doesn't look, or doesn't care
        if (law) { val v = lawful(n); vWant = min(vWant, (if (n.style == 2 && n.id % 4 != 0 && hypot(n.x - playerX, n.y - playerY) < 48f) v * 0.62f else v) / 3.6f) }

        // ---- the players (the host and everyone else in the room): when and how close will we pass, and what
        // the rules say. Every player counts, not just the host: an NPC that only kept clear of the host drove
        // straight through his friends, who then crashed into a boat that never reacted to them
        var laneShift = 0f; var speedMul = 1f; var flee = Float.NaN; var fleeDist = Float.MAX_VALUE
        val vx = dx * n.speed; val vy = dy * n.speed
        val safe = n.halfLen + 8f
        var dist = hypot(px - n.x, py - n.y)
        for (pl in others) dist = min(dist, hypot(pl[0] - n.x, pl[1] - n.y))
        // host first (index -1), then the others: x, y, vx, vy
        for (pi in -1 until others.size) {
            val qx = if (pi < 0) px else others[pi][0]; val qy = if (pi < 0) py else others[pi][1]
            val qvx = if (pi < 0) pvx else others[pi][3]; val qvy = if (pi < 0) pvy else others[pi][4]
            val relx = qx - n.x; val rely = qy - n.y
            if (abs(relx) >= 150f || abs(rely) >= 150f) continue
            val qdist = hypot(relx, rely)
            if (qdist >= 150f) continue
            val rvx = qvx - vx; val rvy = qvy - vy
            val rv2 = rvx * rvx + rvy * rvy
            val tcpa = if (rv2 < 1e-3f) 0f else (-(relx * rvx + rely * rvy) / rv2).coerceIn(0f, 30f)
            val dcpa = hypot(relx + rvx * tcpa, rely + rvy * tcpa)
            val bearing = angleDiff(atan2(rely, relx), n.heading)
            val pSpeed = hypot(qvx, qvy)
            val rel = abs(angleDiff(atan2(qvy, qvx), n.heading))
            val closing = if (qdist > 0.1f) -(relx * rvx + rely * rvy) / qdist else 0f
            if (qdist < safe && (closing > 0.3f || qdist < n.halfLen + 4f)) {
                if (qdist < fleeDist) { fleeDist = qdist; flee = atan2(-rely, -relx) }   // on top of us: out of the way
                speedMul = max(speedMul, 1.3f)
            } else if (tcpa < 14f && dcpa < safe + 6f) {
                val u = ((safe + 6f - dcpa) / (safe + 6f)).coerceIn(0f, 1f) * (1f - tcpa / 16f).coerceIn(0.25f, 1f)
                val (shift, mul) = when {
                    pSpeed < 1f -> (if (bearing > 0f) 6f * u else -6f * u) to 1f - 0.4f * u   // he's stopped in the way: round him
                    rel > 2.4f -> 7f * u to 1f - 0.35f * u                                   // head on: over to starboard
                    abs(bearing) > 2.2f -> 5f * u to 1f - 0.2f * u                           // overtaken: move right
                    bearing < 0f -> 3f * u to 1f - 0.85f * u                                 // from our right: give way
                    else -> (if (u > 0.5f) 6f * u else 0f) to 1f - 0.3f * u                  // from our left: stand on, carefully
                }
                if (abs(shift) > abs(laneShift)) laneShift = shift
                speedMul = min(speedMul, mul)
            }
        }
        // ---- the other NPC boats: the one that has the other on its right (or meets it head on) gives way
        var backOff = false
        for (o in npcs) {
            if (o === n || o.state == PLANNING) continue
            val ox = o.x - n.x; val oy = o.y - n.y
            if (abs(ox) > 70f || abs(oy) > 70f) continue
            val d = hypot(ox, oy); if (d > 70f) continue
            val ovx = cos(o.heading) * o.speed - vx; val ovy = sin(o.heading) * o.speed - vy
            val v2 = ovx * ovx + ovy * ovy
            val t = if (v2 < 1e-3f) 0f else (-(ox * ovx + oy * ovy) / v2).coerceIn(0f, 20f)
            val dc = hypot(ox + ovx * t, oy + ovy * t)
            val b = angleDiff(atan2(oy, ox), n.heading)
            if (d < n.halfLen + o.halfLen + 2f && abs(b) < 1.3f) {
                if (n.id > o.id) backOff = true
                laneShift = max(laneShift, 4f); speedMul = min(speedMul, 0.25f)
            } else if (dc < n.halfBeam + o.halfBeam + 5f && t < 10f) {
                val u = (1f - t / 12f).coerceIn(0.3f, 1f)
                if (abs(angleDiff(o.heading, n.heading)) > 2.4f) { laneShift = max(laneShift, 5f * u); speedMul = min(speedMul, 1f - 0.3f * u) }
                else if (b < 0f) { laneShift = max(laneShift, 2f * u); speedMul = min(speedMul, 1f - 0.7f * u) }
                else if (abs(b) < 0.5f && o.speed < n.speed) { laneShift = min(laneShift, -4f * u); speedMul = min(speedMul, (o.speed / max(n.speed, 0.1f)).coerceIn(0.3f, 1f)) }
            }
        }
        // ---- the vaporetti (they move, so read live every frame, not from the half-second list): the NPC
        // always yields - keep a gap behind one going the same way, move aside for one coming head on, and
        // if it ends up frozen in one's path, reverse out of the corridor. It used to just stop there:
        // speedMul hit zero, so vWant hit zero, so the stuck detector (which needs vWant > 0) never fired,
        // and the battello arrived at a boat that would not move for ever
        var vapBlock = false
        for (o in Obstacles.boats) {
            val ox = o[0] - n.x; val oy = o[1] - n.y
            if (abs(ox) > 90f || abs(oy) > 90f) continue
            val reachAll = 14f + abs(n.speed) * 3.2f + n.halfLen
            var s = n.halfLen
            var hitAt = -1f
            while (s < reachAll) {
                if (inBox(o, n.x + dx * s, n.y + dy * s, n.halfBeam + 1.6f)) { hitAt = s; break }
                s += 2.5f
            }
            if (hitAt < 0f) continue
            val gapNow = (hitAt - n.halfLen - 1.5f).coerceAtLeast(0f)
            speedMul = min(speedMul, (gapNow / max(reachAll * 0.6f, 6f)).coerceIn(0f, 1f))
            val b = angleDiff(atan2(oy, ox), n.heading)
            laneShift = if (b >= 0f) min(laneShift, -(5f + n.halfBeam)) else max(laneShift, 5f + n.halfBeam)
            // is it coming at us (not one we're following)? o[5] is its speed when the publisher provides it
            val vapSpeed = if (o.size > 5) o[5] else 0f
            val rel = abs(angleDiff(o[2], n.heading))
            if (rel > 1.2f && (vapSpeed > 0.4f || gapNow < 8f)) vapBlock = true
        }
        if (vapBlock && abs(n.speed) < 0.6f) n.vapWait += dt else n.vapWait = max(0f, n.vapWait - dt * 2f)
        if (n.state == ANGRY) { speedMul = 0f; if (n.timer > 6f) n.state = CRUISING }

        // ---- the lane: moves over slowly (a few seconds), never past the bank
        val laneTarget = (n.laneWant + laneShift + n.dodge).coerceIn(-n.wl + n.halfBeam + 1f, max(-n.wl + n.halfBeam + 1f, n.wr - n.halfBeam - 1f))
        n.lane += (laneTarget - n.lane) * min(1f, dt * (if (laneShift != 0f || n.dodge != 0f) 0.9f else 0.25f))
        // the aim point moved over to the lane (sideways to the route there, not to the boat)
        val ax = aim[0] + sin(routeDir) * n.lane; val ay = aim[1] - cos(routeDir) * n.lane
        var course = if (!flee.isNaN()) flee else atan2(ay - n.y, ax - n.x)
        if (!flee.isNaN()) vWant = max(vWant, min(n.cruise * 1.3f, 6f).coerceAtLeast(2.5f)) else vWant *= speedMul
        // stuck against something: back off for a while, then try again; dropped out of sight
        if (abs(n.speed) < 0.3f && n.state == CRUISING && vWant > 0.5f) n.stuck += dt else if (n.stuck < 5f) n.stuck = 0f
        if (n.stuck > 5f) { vWant = -1f; course = n.heading + 0.5f; if (n.stuck > 8f) { n.stuck = 0f; n.dodge = -n.dodge + 4f; n.dodgeT = 4f } else n.stuck += dt }
        if (backOff) vWant = -0.8f
        // frozen in a vaporetto's corridor for a few seconds: back out of it (the lane shift keeps pulling
        // it sideways meanwhile); once clear, vapWait decays and it goes on its way
        if (n.vapWait > 3f) vWant = -1.2f
        if (n.stuck > 0f && dist > 140f && n.timer > 40f && abs(n.speed) < 0.3f) { n.state = ARRIVED; n.timer = 7f }
        n.yielding += ((1f - speedMul).coerceIn(0f, 1f) - n.yielding) * min(1f, dt * 2f)

        // ---- helm: pure pursuit, damped (no hunting): the turn rate the arc to the aim point needs, then limited
        val maxYaw = (1.0f - n.variant.len * 0.055f).coerceIn(0.22f, 0.8f) * (0.25f + 0.75f * (abs(n.speed) / 3f).coerceAtMost(1f)) / (1f + abs(n.speed) / 12f)
        val err = angleDiff(course, n.heading)
        // pure pursuit: the curvature of the arc through the aim point, times the speed; no extra term (it made them weave)
        val yawWant = (2f * abs(n.speed).coerceAtLeast(1f) * sin(err) / look).coerceIn(-maxYaw, maxYaw)
        n.yawRate += (yawWant - n.yawRate) * min(1f, dt * 2.5f)
        val h0 = n.heading
        n.heading += n.yawRate * dt
        // big turns slow it down; throttle gentle, brakes firmer
        if (abs(err) > 0.6f) vWant = min(vWant, max(1.2f, n.cruise * 0.45f))
        // a siren close by: give way (slow to a crawl until it has passed)
        if (!sirenX.isNaN() && (sirenX - n.x) * (sirenX - n.x) + (sirenY - n.y) * (sirenY - n.y) < 70f * 70f) vWant = min(vWant, 0.8f)
        val acc = if (vWant > n.speed) 0.6f + n.topSpeed * 0.07f + (if (!flee.isNaN()) 1.5f else 0f) else 2.5f
        n.speed += (vWant - n.speed).coerceIn(-acc * dt, acc * dt)
        val nx = n.x + cos(n.heading) * n.speed * dt; val ny = n.y + sin(n.heading) * n.speed * dt
        val end = if (n.speed >= 0f) n.halfLen else -n.halfLen
        val bx = nx + cos(n.heading) * end; val by = ny + sin(n.heading) * end
        if (world.solid(bx, by) < 0.45f && !hitsSolid(bx, by) && !intrudes(n, h0, nx, ny, px, py)) { n.x = nx; n.y = ny }
        else {
            n.speed = 0f
            // turning on the spot would swing the hull into the other boat too: only if that doesn't bring it closer
            if (intrudes(n, h0, n.x, n.y, px, py)) { n.heading = h0; n.yawRate = 0f }
        }
    }

    private fun inBox(o: FloatArray, x: Float, y: Float, pad: Float): Boolean {
        val r = o[3] + o[4] + pad
        if (abs(o[0] - x) > r || abs(o[1] - y) > r) return false
        val c = cos(o[2]); val s = sin(o[2]); val lx = (x - o[0]) * c + (y - o[1]) * s; val ly = -(x - o[0]) * s + (y - o[1]) * c
        return abs(lx) < o[3] + pad && abs(ly) < o[4] + pad
    }

    private fun inPoly(p: FloatArray, x: Float, y: Float): Boolean {
        var inside = false; var j = p.size / 2 - 1
        for (i in 0 until p.size / 2) {
            val xi = p[i * 2]; val yi = p[i * 2 + 1]; val xj = p[j * 2]; val yj = p[j * 2 + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi + 1e-9f) + xi) inside = !inside
            j = i
        }
        return inside
    }

    /** the bow (or stern) point inside a pontoon, a pier, a vaporetto or a moored boat */
    private fun hitsSolid(x: Float, y: Float): Boolean {
        // (7 numbers: water kept free round somebody who fishes; who is in it already may leave)
        for (o in solids) if (o.size < 7 && inBox(o, x, y, 0.3f)) return true
        for (p in pierPolys) if (p.size >= 6 && abs(p[0] - x) < 120f && abs(p[1] - y) < 120f && inPoly(p, x, y)) return true
        return false
    }

    /** a point `ahead` metres further along the route, measured from the boat's place on its current
     *  segment, written into out[0..1] (it used to allocate a FloatArray per call, several per boat per step) */
    private fun pointAhead(r: FloatArray, seg: Int, x: Float, y: Float, ahead: Float, out: FloatArray) {
        var i = seg; var left = ahead
        val n = r.size / 2
        val sax = r[i * 2]; val say = r[i * 2 + 1]; val sbx = r[i * 2 + 2]; val sby = r[i * 2 + 3]
        val l2 = (sbx - sax) * (sbx - sax) + (sby - say) * (sby - say)
        val k = if (l2 < 1e-3f) 0f else (((x - sax) * (sbx - sax) + (y - say) * (sby - say)) / l2).coerceIn(0f, 1f)
        var cx = sax + (sbx - sax) * k; var cy = say + (sby - say) * k
        while (i < n - 1) {
            val bx = r[i * 2 + 2]; val by = r[i * 2 + 3]
            val d = hypot(bx - cx, by - cy)
            if (d >= left && d > 1e-4f) { out[0] = cx + (bx - cx) / d * left; out[1] = cy + (by - cy) / d * left; return }
            left -= d; cx = bx; cy = by; i++
        }
        out[0] = r[r.size - 2]; out[1] = r[r.size - 1]
    }

    /** open water from (x, y) along (ux, uy), up to `max` metres */
    private fun free(x: Float, y: Float, ux: Float, uy: Float, max: Float): Float {
        var d = 1f
        while (d < max) { if (world.solid(x + ux * d, y + uy * d) > 0.5f) return d; d += 2f }
        return max
    }

    /** anything solid along the heading `a` up to `len` metres, `side` metres to the right of the keel line */
    private fun blocked(n: Npc, a: Float, len: Float, side: Float): Boolean {
        val ux = cos(a); val uy = sin(a)
        val ox = n.x + uy * side; val oy = n.y - ux * side
        var d = n.halfLen
        while (d < len) {
            val x = ox + ux * d; val y = oy + uy * d
            if (world.solid(x, y) > 0.4f) return true
            for (o in solids) if (inBox(o, x, y, n.halfBeam + 0.8f) && !(o.size >= 7 && inBox(o, n.x, n.y, n.halfLen))) return true
            for (p in pierPolys) if (p.size >= 6 && abs(p[0] - x) < 120f && abs(p[1] - y) < 120f && inPoly(p, x, y)) return true
            d += 2.5f
        }
        return false
    }

    /** would moving to (nx, ny) with the new heading bring the hull within half a metre of the player's or another
     *  boat's, and closer than it is now (at h0, its heading before this step)? */
    private fun intrudes(n: Npc, h0: Float, nx: Float, ny: Float, px: Float, py: Float): Boolean {
        fun gap(x: Float, y: Float, h: Float, l: Float, b: Float, ox: Float, oy: Float, oh: Float, ol: Float, ob: Float) =
            segGap(x, y, h, max(0f, l - b), ox, oy, oh, max(0f, ol - ob)) - b - ob
        // every player in the room, not just the host (see drive)
        for (pi in -1 until others.size) {
            val qx = if (pi < 0) px else others[pi][0]; val qy = if (pi < 0) py else others[pi][1]
            val qh = if (pi < 0) playerH else others[pi][2]
            if (abs(qx - nx) > 40f || abs(qy - ny) > 40f) continue
            val gNow = gap(n.x, n.y, h0, n.halfLen, n.halfBeam, qx, qy, qh, playerHalfLen, playerHalfBeam)
            val gNew = gap(nx, ny, n.heading, n.halfLen, n.halfBeam, qx, qy, qh, playerHalfLen, playerHalfBeam)
            // 1.5 m: the capsules are rounder than the boxes the player's hull collides with (their corners stick out)
            if (gNew < 1.5f && gNew < gNow) return true
            // already overlapping (the gap is stuck at its floor): any step that doesn't take it away from us is
            // refused, or it would keep going through us and push us across the map
            if (gNew <= 0.2f && hypot(nx - qx, ny - qy) <= hypot(n.x - qx, n.y - qy) + 0.01f) return true
        }
        for (o in Obstacles.boats) {
            if (abs(o[0] - nx) > 40f || abs(o[1] - ny) > 40f) continue
            val a = gap(n.x, n.y, h0, n.halfLen, n.halfBeam, o[0], o[1], o[2], o[3], o[4])
            val b = gap(nx, ny, n.heading, n.halfLen, n.halfBeam, o[0], o[1], o[2], o[3], o[4])
            if (b < 1.2f && b < a) return true
        }
        for (o in npcs) {
            if (o === n || o.state == PLANNING || abs(o.x - nx) > 30f || abs(o.y - ny) > 30f) continue
            val a = gap(n.x, n.y, h0, n.halfLen, n.halfBeam, o.x, o.y, o.heading, o.halfLen, o.halfBeam)
            val b = gap(nx, ny, n.heading, n.halfLen, n.halfBeam, o.x, o.y, o.heading, o.halfLen, o.halfBeam)
            if (b < 1.0f && b < a) return true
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
        fun side(px: Float, py: Float, sx: Float, sy: Float, tx: Float, ty: Float) = (tx - sx) * (py - sy) - (ty - sy) * (px - sx)
        if (side(cx, cy, ax, ay, bx, by) * side(ex, ey, ax, ay, bx, by) < 0f && side(ax, ay, cx, cy, ex, ey) * side(bx, by, cx, cy, ex, ey) < 0f) return 0f
        return min(min(ps(ax, ay, cx, cy, ex, ey), ps(bx, by, cx, cy, ex, ey)), min(ps(cx, cy, ax, ay, bx, by), ps(ex, ey, ax, ay, bx, by)))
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
