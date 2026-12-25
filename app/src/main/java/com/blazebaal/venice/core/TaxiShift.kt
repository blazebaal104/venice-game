// A taxi shift, start to finish, as pure logic (no drawing, no Android): where the next call is, the people waiting,
// mooring alongside, getting in and out on foot, the ride with its star rating, the fare and the tip.
//
//   TO_PICKUP  a call point is picked among the ~500 of assets/taxi_points.txt (quay edges on open water and ACTV
//              landing stages, found by tools/taxi) and shown as a beacon; the group stands there.
//   MOOR_IN    within reach of the point the ORMEGGIA button appears; the boat is then taken to lie along the quay
//              (a short eased move: it never ends up in the paving), and the ropes go on.
//   BOARD      each person walks from the quay through the cockpit into the cabin and sits (paths in boat and world
//              frames); a pram goes in with its pusher. Then they say where to, and the navigator is set to it.
//   RIDE       a rating starts at 5 stars and loses half stars for knocks (by how hard), for taking longer than the
//              person allows (a late businesswoman allows little) and for wild turning at speed.
//   MOOR_OUT   ORMEGGIA again at the drop-off (the call point nearest to the place they asked for), they get out.
//   RESULT     fare + tip (rating, how well off they are, the upgrades) go to the wallet; a new call comes.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class CallPoint(val x: Float, val y: Float, val nx: Float, val ny: Float, val kind: Int, val name: String,
                /** ACTV landing stage: half its length (people wait spread along it) and where its gangway meets the
                 *  quay (they walk off that way); NaN for a quay */
                val half: Float = 0f, val exitX: Float = Float.NaN, val exitY: Float = Float.NaN,
                /** the gangway's foot on the pontoon (people walk there first, then up the gangway) */
                val midX: Float = Float.NaN, val midY: Float = Float.NaN) {
    /** the middle of the area where the boat must be to moor: out on the water in front of the edge, far enough that
     *  the beacon's ring never reaches the quay or the pontoon */
    val cx get() = x + nx * OUT
    val cy get() = y + ny * OUT
    companion object {
        /** metres from the edge to the beacon's centre (its ring is render/Beacon.RING wide) */
        const val OUT = 3.6f          // the ray stands about where the taxi moors, a little out from its side
        fun parse(lines: List<String>): List<CallPoint> = lines.mapNotNull { l ->
            if (l.isBlank() || l.startsWith("#")) return@mapNotNull null
            val t = l.split(' ', limit = 6); if (t.size < 6) return@mapNotNull null
            try { CallPoint(t[0].toFloat(), t[1].toFloat(), t[2].toFloat(), t[3].toFloat(), t[4].toInt(), t[5].trim()) } catch (e: NumberFormatException) { null }
        }

        /** The ACTV stops in taxi_points.txt are just the stop's position (the middle of the pontoon, no direction):
         *  the boat was taken right into the pontoon. Each one is put on the water edge of its pontoon (the side away
         *  from the gangway, where the vaporetti come alongside), facing out, with the pontoon's length and the
         *  gangway's foot. A stop with no pontoon near gets the direction of the most open water. */
        fun onStops(points: List<CallPoint>, stops: List<StopLayout.Stop>, world: WorldMap): List<CallPoint> = points.map { p ->
            if (p.kind != 1) return@map p
            val st = stops.filter { hypot(it.x - p.x, it.y - p.y) < 35f }.minByOrNull { hypot(it.x - p.x, it.y - p.y) }
            if (st != null) {
                val c = cos(st.rot); val s = sin(st.rot)
                // the pontoon's +Y (its gangway) faces the quay: the boats moor on its -Y side
                val nx = s; val ny = -c
                val ex = st.x + nx * PONTOON_HALF_W; val ey = st.y + ny * PONTOON_HALF_W
                val gx = st.len / 2f - min(5f, st.len * 0.3f) + 1.4f
                CallPoint(ex, ey, nx, ny, 1, p.name, st.len / 2f, st.x + c * gx - s * 7f, st.y + s * gx + c * 7f, st.x + c * gx - s * 1.6f, st.y + s * gx + c * 1.6f)
            } else {
                var best = 0f; var bx = 1f; var by = 0f
                for (k in 0 until 16) {
                    val ux = cos(k * PI.toFloat() / 8f); val uy = sin(k * PI.toFloat() / 8f)
                    var d = 0f; while (d < 40f && world.solid(p.x + ux * (d + 1f), p.y + uy * (d + 1f)) < 0.3f) d += 1f
                    if (d > best) { best = d; bx = ux; by = uy }
                }
                CallPoint(p.x + bx * 3f, p.y + by * 3f, bx, by, 1, p.name, 5f, p.x - bx * 4f, p.y - by * 4f)
            }
        }
        /** A call point the taxi can really use: the point itself on the edge (not inside a building or a square),
         *  open water in front of it, a straight bank for the length of the taxi (no corners, where it moored
         *  diagonally), and nothing in the way of the berth or the beacon - no jetty, walkway or pontoon. The 500
         *  points were generated from the land mask alone, which knows nothing of the piers. */
        fun usable(p: CallPoint, world: WorldMap, built: (Float, Float) -> Boolean = { _, _ -> false }): Boolean {
            val tx = -p.ny; val ty = p.nx
            fun solid(x: Float, y: Float) = world.solid(x, y)
            if (solid(p.cx, p.cy) > 0.3f) return false
            // inside a hand-built landmark (San Marco, the Palazzo Ducale...): the mask has water or a quay there
            for (o in floatArrayOf(-1f, 0.5f, 1.8f, OUT)) if (built(p.x + p.nx * o, p.y + p.ny * o)) return false
            var gaps = 0; var blocked = 0
            for (t in floatArrayOf(-5f, -2.5f, 0f, 2.5f, 5f)) {
                // the water side: the hull's width, along the berth (a bank that turns into the water = a corner)
                for (o in floatArrayOf(1.2f, 2.4f, 3.6f)) if (solid(p.x + p.nx * o + tx * t, p.y + p.ny * o + ty * t) > 0.5f) blocked++
                // the bank behind it (a quay): there all along, or this is a corner / the end of a fondamenta
                if (p.kind == 0 && solid(p.x - p.nx * 1.5f + tx * t, p.y - p.ny * 1.5f + ty * t) < 0.5f) gaps++
            }
            if (blocked > 1 || gaps > 1) return false
            // jetties and walkways (map piers) near the berth or across the way to the beacon
            val (ti, tj) = world.tileCoords(p.x, p.y)
            for (j in tj - 1..tj + 1) for (i in ti - 1..ti + 1) {
                val t = world.tile(i, j) ?: continue
                fun near(px: Float, py: Float, w: Float): Boolean {
                    for (k in 0 until 9) {
                        val f = k / 8f
                        // samples on the berth and out to the beacon
                        for (q in 0..2) {
                            val o = when (q) { 0 -> 1.8f; 1 -> 5f; else -> OUT }
                            val bx = p.x + p.nx * o + tx * (f * 12f - 6f) * (if (q == 2) 0.5f else 1f) - t.ox
                            val by = p.y + p.ny * o + ty * (f * 12f - 6f) * (if (q == 2) 0.5f else 1f) - t.oy
                            if (hypot(bx - px, by - py) < w) return true
                        }
                    }
                    return false
                }
                for (l in t.piers) {
                    val xy = l.xy; val w = l.width / 2f + 1.3f
                    for (m in 0 until xy.size / 2 - 1) {
                        val ax = xy[m * 2]; val ay = xy[m * 2 + 1]; val bx = xy[m * 2 + 2]; val by = xy[m * 2 + 3]
                        val len = hypot(bx - ax, by - ay); val n = max(1, (len / 1.5f).toInt())
                        for (k in 0..n) if (near(ax + (bx - ax) * k / n, ay + (by - ay) * k / n, w)) return false
                    }
                }
                for (pp in t.pierPolys) { val q = pp.xy; for (m in 0 until q.size / 2) if (near(q[m * 2], q[m * 2 + 1], 2.5f)) return false }
            }
            // other pontoons than its own (an ACTV stop's point is on its own pontoon's edge)
            for (b in Obstacles.stops) {
                val dx0 = p.x - b[0]; val dy0 = p.y - b[1]
                if (p.kind == 1 && dx0 * dx0 + dy0 * dy0 < 60f * 60f && abs(dx0 * cos(b[2]) + dy0 * sin(b[2])) < b[3] + 0.5f && abs(-dx0 * sin(b[2]) + dy0 * cos(b[2])) < b[4] + 0.5f) continue
                for (o in floatArrayOf(2.0f, 5f, OUT)) for (t in floatArrayOf(-5f, 0f, 5f)) {
                    val x = p.x + p.nx * o + tx * t; val y = p.y + p.ny * o + ty * t
                    val dx = x - b[0]; val dy = y - b[1]; val c = cos(b[2]); val sn = sin(b[2])
                    if (abs(dx * c + dy * sn) < b[3] + 0.6f && abs(-dx * sn + dy * c) < b[4] + 0.6f) return false
                }
            }
            return true
        }

        /** Exact quay normal and edge used by the mooring animation and by the offline route audit. */
        fun fit(p: CallPoint, world: WorldMap): CallPoint {
            val tx = -p.ny; val ty = p.nx
            var n = 0; var sa = 0f; var sd = 0f; var saa = 0f; var sad = 0f
            for (k in -6..6) {
                val a = k * 1.0f
                // from 6 m out on the water inwards, the first solid metre
                var d = 6f; var hit = false
                while (d > -4f) { if (world.solid(p.x + tx * a + p.nx * d, p.y + ty * a + p.ny * d) > 0.5f) { hit = true; break }; d -= 0.25f }
                if (!hit) continue
                n++; sa += a; sd += d; saa += a * a; sad += a * d
            }
            if (n < 5) return p
            val den = n * saa - sa * sa; if (abs(den) < 1e-3f) return p
            val slope = (n * sad - sa * sd) / den                  // d(edge offset along n) / d(along)
            if (abs(slope) > 0.6f) return p                       // a corner or a ragged edge: keep the point's own
            // the edge runs along (t + slope n): its normal to the water is n - slope t, normalised
            var nx = p.nx - slope * tx; var ny = p.ny - slope * ty; val l = hypot(nx, ny); nx /= l; ny /= l
            val d0 = (sd - slope * sa) / n                         // the edge's offset at the point
            return CallPoint(p.x + p.nx * (d0 + 0.25f), p.y + p.ny * (d0 + 0.25f), nx, ny, p.kind, p.name, p.half, p.exitX, p.exitY, p.midX, p.midY)
        }

        /** half the width of an ACTV pontoon's deck (core/StopLayout: its solid box is 2.75) */
        const val PONTOON_HALF_W = 2.75f
    }
}

class TaxiShift(private val world: WorldMap, private val points: List<CallPoint>, private val places: List<Destinations.Place>, seed: Long = 11L) {
    enum class Phase { OFF, TO_PICKUP, MOOR_IN, BOARD, RIDE, MOOR_OUT, ALIGHT, RESULT }
    enum class Anim { STAND, WALK, SIT, PHOTO, WAVE }

    /** a step of a person's walk, in the world's frame or the boat's (x forward, y to port, z up from the water) */
    class Wp(val boat: Boolean, val x: Float, val y: Float, val z: Float, val speed: Float, val pause: Float = 0f, val anim: Anim = Anim.STAND,
             /** how far down the person is bent on reaching it (0 upright, 1 ducked right down: the cabin's roof is
              *  1.66 m over a sole at 0.25, its aft doors 1.5 m high) */
             val crouch: Float = 0f)

    /** one person of the group, as the renderer needs them (position in the world, z up from the water) */
    class Member(val spec: TaxiTalk.Spec, val look: Look, val scale: Float, val seat: Int) {
        var x = 0f; var y = 0f; var z = 1.1f; var yaw = 0f
        var anim = Anim.STAND
        /** the walking cycle, in steps (one per stride); the renderer swings the legs by it */
        var gait = 0f
        var sitSide = 1f
        /** bent down 0..1 (eased along each step of the walk) and settled in the seat 0..1 (eased, with a little bounce) */
        var crouch = 0f; var sitT = 0f
        internal var segZ = 0f; internal var segC = 0f; internal var segD = -1f
        /** gone from view (walked away): not drawn */
        var gone = false
        internal val route = ArrayList<Wp>()
        internal var wait = 0f; internal var pause = 0f
        /** inside the cabin (past its door) / stepped off onto the quay: the moment the player may drive */
        internal var inCabin = false; internal var offBoat = false
        // From the first step onto the deck until the step off, keep the
        // walking position relative to the hull, even before reaching a seat.
        var aboard = false
            internal set
        internal var localX = 0f; internal var localY = 0f; internal var localYaw = 0f
        val walking get() = route.isNotEmpty()
    }
    /** the pram: where it is and which way, and whether the baby is in it */
    class Pram { var x = 0f; var y = 0f; var z = 1.1f; var yaw = 0f; var shown = false }

    sealed class Ev {
        class Say(val who: String, val text: String) : Ev()
        class Info(val text: String, val good: Boolean = true) : Ev()
        class Knock(val half: Int) : Ev()
        class Paid(val fare: Float, val tip: Float, val stars: Float, val method: String, val line: String) : Ev()
        /** a mooring sound: 0 coming alongside (fenders, lines made fast), 1 a sloppy bump on the fenders, 2 casting off */
        class Dock(val kind: Int) : Ev()
    }

    /** where the boat is told to be while mooring (the game moves it there) */
    class Auto(val x: Float, val y: Float, val h: Float)

    companion object {
        const val BOW_X = 3.6f          // m: the bow / stern cleats from the middle
        const val SOLE = 0.25f; const val DECK = 0.8f; const val QUAY = 1.1f
        /** seats: the benches along both sides of the cabin (boat frame) */
        /** seats, the front ones first: whoever gets in first goes furthest, nobody squeezes past someone seated */
        val SEATS = arrayOf(floatArrayOf(-1.7f, 0.62f), floatArrayOf(-1.7f, -0.62f), floatArrayOf(-2.7f, 0.62f),
            floatArrayOf(-2.7f, -0.62f), floatArrayOf(-0.7f, 0.62f), floatArrayOf(-0.7f, -0.62f))
        const val SEAT_Z = 0.71f
        const val STERN_X = -4.2f; const val DOOR_X = -3.3f
        /** the cabin's aft face, where its pair of doors opens onto the aft deck (tools/blender/boats/taxi_geo.py XA) */
        const val AFT_DOOR_X = -3.55f
        /** the open cockpit at the helm (tools/blender/boats/taxi_geo.py: XF 0.62 .. XW 1.95, floor 0.60) and the
         *  companion door in the cabin's front that leads down from it: the way in and out */
        const val COCKPIT_X = 1.25f; const val COCKPIT_Z = 0.60f; const val CABIN_DOOR_X = 0.62f
        /** where people step aboard: the gap between the canvas over the helm (it ends at x 1.65) and the windscreen
         *  (1.95), so nobody walks through the canopy */
        const val BOARD_X = 1.8f
        /** at most this many people per ride: a quick boarding, not a queue */
        const val MAX_GROUP = 2
        const val HALF_BEAM = 1.28f
    }

    var phase = Phase.OFF; private set
    var group: List<Member> = emptyList(); private set
    val pram = Pram()
    var arch: TaxiTalk.Arch? = null; private set
    var pickup: CallPoint? = null; private set
    var dropoff: CallPoint? = null; private set
    var destName = ""; private set
    var rating = 5f; private set
    var auto: Auto? = null; private set
    /** the rope: from the boat (its frame) to a post or the quay (world); progress 0..1 as it is thrown */
    var ropeX = 0f; var ropeY = 0f; var ropeZ = 1.4f; var ropeT = 0f; var ropeOn = false; private set
    var rideSeconds = 0f; private set
    var resultFare = 0f; private set; var resultTip = 0f; private set; var resultStars = 0f; private set; var resultMethod = ""; private set
    var earnedToday = 0f; private set
    /** the player's own character preset: nobody who boards ever looks like it */
    var avoidPreset = ""
    var ridesToday = 0; private set

    private val rnd = Random(seed)
    private var t = 0f
    private var moorT = 0f; private var moorDur = 1f
    private var sx = 0f; private var sy = 0f; private var sh = 0f; private var ax = 0f; private var ay = 0f
    private var tx = 0f; private var ty = 0f; private var th = 0f
    private var side = 1f
    /** the edge's normal (to the water) at the berth, for the sway and the push-off */
    private var mnx = 0f; private var mny = 1f
    /** the second line (the stern's), the first one is ropeX/Y/Z at the bow */
    var rope2X = 0f; var rope2Y = 0f; var rope2Z = 1.4f; private set
    /** casting off: seconds into the push away from the berth (< 0 not pushing) */
    private var pushT = -1f
    private var tied = 0f
    private var lastV = 0f; private var pendingDock = -1
    /** which side of the boat the quay is on (+1 port, -1 starboard) */
    val ropeSide get() = side
    private var penalties = 0f; private var wildT = 0f; private var knockCool = 0f; private var chatT = 0f
    private var allowed = 0f; private var distance = 0f
    private var lastPoint: CallPoint? = null
    private var payBase = 0f
    private var tipMood = 1f
    /** the taxi's fit-out, set by the game every frame: the full tip as a share of the fare (jobs/Jobs comfort) and
     *  how much of a knock the passengers feel (jobs/Jobs hull: 1 = all of it) */
    var tipShare = 0.22f; var knockScale = 1f
    private var hint = ""
    /** shown to the player while it can't moor yet ("Avvicinati al punto", ...) */
    val moorHint get() = hint

    // ------------------------------------------------------------------ shift
    /** Run on the navigator thread. A short straight line across Venice
     *  can mean a long detour by water. Check the actual beacon after fitting the quay. */
    fun firstPickup(bx: Float, by: Float, planner: RoutePlanner): CallPoint? {
        val nearby = points.filter { hypot(it.cx - bx, it.cy - by) <= 1510f }.toMutableList()
        java.util.Collections.shuffle(nearby, rnd)
        // Vary calls within each neighbourhood, favour short approaches.
        nearby.sortBy { (hypot(it.cx - bx, it.cy - by) / 400f).toInt() }
        for (p in nearby) {
            if (Thread.currentThread().isInterrupted) return null
            val b = if (p.kind == 0) trueEdge(p) else p
            if (hypot(b.cx - bx, b.cy - by) > 1500f || moorHint(b.cx, b.cy, 0f, b).isNotEmpty()) continue
            val route = planner.routeTaxi(bx, by, b.cx, b.cy) ?: continue
            if (RoutePlanner.length(route) <= 1500f) return p
        }
        return null
    }

    fun start(bx: Float, by: Float, hour: Int, first: CallPoint? = firstPickup(bx, by, RoutePlanner(world))) {
        stop()
        earnedToday = 0f; ridesToday = 0
        if (first != null) newCall(bx, by, hour, first)
    }
    fun stop() { pushT = -1f; phase = Phase.OFF; group = emptyList(); pickup = null; dropoff = null; auto = null; ropeOn = false; pram.shown = false }
    val on get() = phase != Phase.OFF

    /** ORMEGGIA is on offer: near the point, slow enough, the way in clear */
    val canMoor get() = (phase == Phase.TO_PICKUP || phase == Phase.RIDE) && hint.isEmpty()
    val moorTarget: CallPoint? get() = if (phase == Phase.TO_PICKUP) pickup else if (phase == Phase.RIDE) dropoff else null
    /** the beacon: where it stands now, null when there is none */
    val beacon: CallPoint? get() = when (phase) { Phase.TO_PICKUP, Phase.MOOR_IN, Phase.BOARD -> pickup; Phase.RIDE, Phase.MOOR_OUT -> dropoff; else -> null }

    private fun nextPickup(bx: Float, by: Float): CallPoint {
        // Subsequent calls keep the existing distribution.
        var tot = 0.0; val w = DoubleArray(points.size)
        for ((i, p) in points.withIndex()) {
            val d = hypot(p.x - bx, p.y - by)
            if (d < 350f || d > 2200f || p === lastPoint) continue
            w[i] = exp(-((d - 700f) / 700f).toDouble().pow(2.0)) + 0.05; tot += w[i]
        }
        if (tot <= 0.0) { for (i in points.indices) { w[i] = 1.0; tot += 1.0 } }
        var r = rnd.nextDouble() * tot; var pick = points[0]
        for ((i, p) in points.withIndex()) { if (r < w[i]) { pick = p; break }; r -= w[i] }
        return pick
    }

    private fun newCall(bx: Float, by: Float, hour: Int, pick: CallPoint = nextPickup(bx, by)) {
        pickup = if (pick.kind == 0) trueEdge(pick) else pick; lastPoint = pick
        val a = TaxiTalk.pick(hour, rnd); arch = a
        // where they want to go and where the boat can put them down
        var dest: Destinations.Place? = null; var drop: CallPoint? = null
        for (tries in 0 until 12) {
            val d = Destinations.choose(places, pick.x, pick.y, a.rideMin, a.rideMax, a.dest, rnd) ?: continue
            val c = points.filter { hypot(it.x - d.x, it.y - d.y) < 260f && hypot(it.x - pick.x, it.y - pick.y) > 150f }.minByOrNull { hypot(it.x - d.x, it.y - d.y) } ?: continue
            dest = d; drop = c; break
        }
        if (dest == null || drop == null) {
            val viable = points.filter { it !== pick && hypot(it.x - pick.x, it.y - pick.y) > 150f }
            val candidates = viable.filter { hypot(it.x - pick.x, it.y - pick.y) in 500f..1600f }.ifEmpty { viable }
            if (candidates.isEmpty()) { stop(); return }
            drop = candidates[rnd.nextInt(candidates.size)]
            dest = Destinations.Place(drop.name, drop.x, drop.y, NpcCatalog.DEST_STOP)
        }
        dropoff = if (drop.kind == 0) trueEdge(drop) else drop; destName = dest.name
        distance = hypot(drop.x - pick.x, drop.y - pick.y)
        allowed = (distance * 1.35f / 8f * a.patience * 1.4f) + 30f
        payBase = (40f + 23f * distance / 1000f) * a.rich        // a ride pays like a real one (x4 the first version)
        tipMood = 0.5f + rnd.nextFloat()
        rating = 5f; penalties = 0f; rideSeconds = 0f; wildT = 0f; knockCool = 0f; chatT = 25f
        buildGroup(a, pickup!!)
        phase = Phase.TO_PICKUP; hint = "Avvicinati al punto di chiamata"
    }

    private fun buildGroup(a: TaxiTalk.Arch, p: CallPoint) {
        val specs = a.group(rnd).filter { it.kind != TaxiTalk.Kind.BABY }.take(MAX_GROUP)
        val tangX = -p.ny; val tangY = p.nx
        val list = ArrayList<Member>()
        var seat = 0
        for ((i, s) in specs.withIndex()) {
            if (s.kind == TaxiTalk.Kind.BABY) continue
            val look = randomLook()
            val scale = when (s.kind) { TaxiTalk.Kind.CHILD -> 0.62f + rnd.nextFloat() * 0.1f; TaxiTalk.Kind.ELDER -> 0.94f; else -> 0.97f + rnd.nextFloat() * 0.08f }
            val m = Member(s, look, scale, seat++)
            // they wait on the quay, a little back from its edge and spread along it (on a pontoon: on its deck)
            val back = if (p.kind == 1) 1.0f + (i % 2) * 0.8f else 1.6f + (i % 2) * 0.6f
            val along = ((i - (specs.size - 1) / 2f) * 1.1f).let { if (p.kind == 1) it.coerceIn(-(p.half - 1.2f).coerceAtLeast(0f), (p.half - 1.2f).coerceAtLeast(0f)) else it }
            m.x = p.x - p.nx * back + tangX * along; m.y = p.y - p.ny * back + tangY * along
            m.yaw = atan2(p.ny, p.nx)       // facing the water
            m.anim = Anim.STAND
            list.add(m)
        }
        group = list
        pram.shown = specs.any { it.carry == TaxiTalk.Carry.STROLLER }
        if (pram.shown) { val c = list.firstOrNull { it.spec.carry == TaxiTalk.Carry.STROLLER }; if (c != null) { pram.x = c.x + p.nx * 0.90f; pram.y = c.y + p.ny * 0.90f; pram.z = QUAY; pram.yaw = c.yaw } }
    }

    /** a random person who is not the player: a preset with its face blended with two others, random clothes */
    private fun randomLook(): Look {
        var l = Look.random(rnd)
        var tries = 0
        while (l.preset == avoidPreset && tries++ < 20) l = Look.random(rnd)
        // the player's own look never comes up: nobody gets in who is the player's double
        if (l.faceMix < 0.15f && l.metahuman()) l = l.copy(faceMix = 0.3f + rnd.nextFloat() * 0.5f)
        return dress(l)
    }
    /** real clothes for the fares (the random look alone is a t-shirt and shorts, often barefoot: they all looked the
     *  same): a baked garment from the wardrobe for the top, the bottom and the feet, now and then the plain style */
    private fun dress(l: Look): Look {
        if (!Presets.byId(l.preset).canClothes) return l
        fun pick(list: List<Garment>, chance: Float): Int {
            if (rnd.nextFloat() > chance) return 0
            val ok = list.indices.filter { !list[it].hidden && list[it].slot != "outfit" }
            return if (ok.isEmpty()) 0 else ok[rnd.nextInt(ok.size)] + 1
        }
        return l.copy(topGarment = pick(Wardrobe.top, 0.7f), bottomGarment = pick(Wardrobe.bottom, 0.75f), shoeGarment = pick(Wardrobe.shoes, 0.9f),
            shoeStyle = if (l.shoeStyle == ClothStyles.SHOE_NONE) 0 else l.shoeStyle,
            height = (0.93f + rnd.nextFloat() * 0.14f).let { Math.round(it * 1000f) / 1000f })
    }
    private fun Look.metahuman() = Presets.byId(preset).metahuman

    // ------------------------------------------------------------------ the frame
    private fun cs(h: Float) = cos(h); private fun sn(h: Float) = sin(h)
    private fun bWorldX(bx: Float, by: Float, bh: Float, lx: Float, ly: Float) = bx + lx * cs(bh) - ly * sn(bh)
    private fun bWorldY(bx: Float, by: Float, bh: Float, lx: Float, ly: Float) = by + lx * sn(bh) + ly * cs(bh)

    /**
     * One step. The boat (x, y, heading, forward speed, yaw rate), the biggest knock of this frame (m/s, 0 for none),
     * the hour, the pay multiplier of the upgrades. Returns what the player should be told.
     */
    fun update(dt: Float, x: Float, y: Float, h: Float, v: Float, yawRate: Float, impact: Float, hour: Int, payMult: Float): List<Ev> {
        val ev = ArrayList<Ev>()
        lastV = v
        if (pendingDock >= 0) { ev.add(Ev.Dock(pendingDock)); pendingDock = -1 }
        if (phase == Phase.OFF) return ev
        t += dt; knockCool -= dt
        pushing(dt)     // casting off runs on whatever comes next (the ride, the payment, the next call)
        when (phase) {
            Phase.TO_PICKUP -> {
                val p = pickup ?: return ev
                hint = moorHint(x, y, v, p, h)
            }
            Phase.MOOR_IN, Phase.MOOR_OUT -> {
                moorT += dt / moorDur
                // the boat comes in already nearly parallel: it slides in alongside, slowing to the fenders, the
                // heading only turning the few degrees that are left (Mooring.glide)
                Mooring.glide(moorT.coerceIn(0f, 1f), sx, sy, sh, tx, ty, th, mnx, mny, glideOut)
                auto = Auto(glideOut[0], glideOut[1], glideOut[2])
                // the ropes go on in the last part of the move
                if (ropeOn) ropeT = ((moorT - 0.5f) * 2f).coerceIn(0f, 1f)
                if (moorT >= 1f) {
                    tied = 0f
                    if (phase == Phase.MOOR_IN) { phase = Phase.BOARD; startBoarding(); ev.add(Ev.Info("Ormeggiato. I clienti salgono.")) }
                    else { phase = Phase.ALIGHT; startAlighting() }
                }
            }
            Phase.BOARD -> {
                // the moment everyone is inside the cabin the player drives: they settle into their
                // seats while the boat is already moving (boat-frame waypoints follow it)
                if (group.all { it.inCabin }) {
                    phase = Phase.RIDE; waitT = 0f; hint = "Avvicinati alla destinazione"
                    val a = arch!!
                    ev.add(Ev.Say(a.label, TaxiTalk.ask(a, rnd, destName)))
                    ev.add(Ev.Info("Destinazione: $destName"))
                    castOff(ev)
                } else holdTied(dt)
            }
            Phase.RIDE -> {
                rideSeconds += dt
                val d = dropoff ?: return ev
                hint = moorHint(x, y, v, d, h)
                // knocks: by how hard, and how touchy these people are
                if (impact > 4f && knockCool <= 0f) {   // only a serious knock (the damage model's heavy hit), not a graze
                    knockCool = 1.5f
                    val half = if (impact > 9f) 3 else if (impact > 6f) 2 else 1
                    val cost = half * 0.5f * arch!!.touchy * (if (half == 1) 0.4f else 1f) * knockScale
                    penalties += cost; ev.add(Ev.Knock(half))
                    ev.add(Ev.Say(arch!!.label, TaxiTalk.line(arch!!.bump, rnd)))
                }
                // (turns and speed cost no stars any more - not even with a child aboard: only knocks and lateness do)
                // being late
                chatT -= dt
                if (chatT <= 0f) {
                    chatT = 30f + rnd.nextFloat() * 25f      // now and then, not all the time
                    val a = arch!!
                    val over = rideSeconds > allowed
                    val line = if (over && rnd.nextFloat() < 0.7f) TaxiTalk.line(a.slow, rnd) else if (v > 14f && rnd.nextFloat() < 0.5f) TaxiTalk.line(a.fast, rnd) else TaxiTalk.line(a.chatter, rnd)
                    ev.add(Ev.Say(a.label, line))
                }
                rating = currentRating()
            }
            Phase.ALIGHT -> {
                // off the boat and on the quay: paid and free to drive, they walk away behind you
                if (group.all { it.offBoat }) {
                    phase = Phase.RESULT; waitT = 0f
                    val a = arch!!
                    val stars = finalRating()
                    val km = distance / 1000f
                    val n = group.size + (if (pram.shown) 1 else 0)
                    var fare = payBase * payMult * (1f + 0.25f * (n - 1))
                    if (stars <= 1.5f) fare *= 0.8f
                    val good = ((stars - 3.5f) / 1.5f).coerceIn(0f, 1f)
                    val tip = fare * tipShare * good * a.rich * tipMood
                    resultFare = round2(fare); resultTip = round2(tip); resultStars = stars
                    resultMethod = a.pays[rnd.nextInt(a.pays.size)]
                    earnedToday += resultFare + resultTip; ridesToday++
                    val line = TaxiTalk.line(if (stars >= 3.5f) a.happy else a.upset, rnd)
                    ev.add(Ev.Paid(resultFare, resultTip, stars, resultMethod, line))
                    pram.shown = false; castOff(ev)
                } else holdTied(dt)
            }
            Phase.RESULT -> {
                if (wait(dt) > 3f && group.all { it.gone }) { newCall(x, y, hour) }
            }
            else -> {}
        }
        moveMembers(dt, x, y, h)
        return ev
    }
    private var waitT = 0f
    private fun wait(dt: Float): Float { waitT += dt; return waitT }

    private fun currentRating(): Float {
        var p = penalties
        if (rideSeconds > allowed) p += ((rideSeconds - allowed) / allowed * 1.2f).coerceAtMost(1.6f) * (if (arch!!.patience < 1f) 1.3f else 1f)
        return ((((5f - p) * 2f).roundToInt()) / 2f).coerceIn(1f, 5f)
    }
    private fun finalRating() = currentRating()

    private val glideOut = FloatArray(3)
    /** the boat held at the berth: its lines a little slack, it breathes against the fenders */
    private fun holdTied(dt: Float) {
        tied += dt
        val w = Mooring.sway(tied)
        auto = Auto(tx + mnx * w[0], ty + mny * w[0], th + w[1] * side)
    }
    /** casting off: the lines come off, the boat is pushed out from the berth, then the helm is the player's */
    private fun pushing(dt: Float) {
        if (pushT < 0f) return
        pushT += dt
        val k = (pushT / Mooring.PUSH_S).coerceIn(0f, 1f)
        val o = Mooring.pushOff(k)
        auto = Auto(tx + mnx * o[0], ty + mny * o[0], th - side * o[1])
        if (k >= 1f) { pushT = -1f; auto = null }
    }
    private fun castOff(ev: MutableList<Ev>) { ropeOn = false; ropeT = 0f; pushT = 0f; ev.add(Ev.Dock(2)) }

    private fun moorHint(x: Float, y: Float, v: Float, p: CallPoint, h: Float = Float.NaN): String {
        // the same rule as the cargo barge and the ambulance (Mooring.missing); no heading = only the place is asked about
        val miss = Mooring.missing(p.x, p.y, p.nx, p.ny, x, y, if (h.isNaN()) atan2(p.nx, -p.ny) else h, v, "Avvicinati al punto")
        if (miss.isNotEmpty()) return miss
        // the way in: the water between the boat and the spot off the quay must be clear
        val ox = p.x + p.nx * 7f; val oy = p.y + p.ny * 7f
        val n = max(2, (hypot(ox - x, oy - y) / 2f).toInt())
        for (i in 0..n) { val f = i.toFloat() / n; if (world.solid(x + (ox - x) * f, y + (oy - y) * f) > 0.4f) return "Troppo vicino alla riva: sposta la barca in acqua libera" }
        return ""
    }

    // ------------------------------------------------------------------ mooring
    /** the player pressed ORMEGGIA */
    fun moor(x: Float, y: Float, h: Float): Boolean {
        val p0 = moorTarget ?: return false
        if (!canMoor) return false
        // asked again with the boat as it is now: the button was drawn a moment ago
        hint = moorHint(x, y, lastV, p0, h); if (hint.isNotEmpty()) return false
        val verdict = Mooring.judge(h, lastV, p0.nx, p0.ny)
        // the points' directions are coarse (16 ways): the quay's real line is measured here, so the boat lies
        // parallel to it and not at a slight angle
        val p = p0
        val tangX = -p.ny; val tangY = p.nx
        // the boat lies along the quay, heading whichever way is nearer to its own
        val f1 = cs(h) * tangX + sn(h) * tangY
        val hx = if (f1 >= 0f) tangX else -tangX; val hy = if (f1 >= 0f) tangY else -tangY
        th = atan2(hy, hx)
        // alongside, its side a hand off the edge (never in it: the quay's edge in the land mask is a little ragged, a
        // pontoon's deck is solid), the door at the point; the way in comes from a spot further out
        // where the quay bends or another pontoon is close, the berth slides along the edge (or a little out) until
        // the whole hull is in clear water
        var off = HALF_BEAM + (if (p.kind == 1) 0.3f else 0.45f); var along = -BOARD_X     // the boarding gap at the point
        var found = false
        search@ for (out in floatArrayOf(0f, 0.6f, 1.3f)) for (sl in floatArrayOf(0f, -1.5f, 1.5f, -3f, 3f, -4.5f, 4.5f, -6f, 6f, -8f, 8f, -10f, 10f))
            if (hullClear(p.x + p.nx * (off + out) + hx * (-BOARD_X + sl), p.y + p.ny * (off + out) + hy * (-BOARD_X + sl), hx, hy, p.nx, p.ny)) { off += out; along = -BOARD_X + sl; found = true; break@search }
        if (!found) { hint = "Ormeggio occupato: attendi che sia libero"; return false }
        tx = p.x + p.nx * off + hx * along; ty = p.y + p.ny * off + hy * along
        ax = p.x + p.nx * (off + 4.5f) + hx * along; ay = p.y + p.ny * (off + 4.5f) + hy * along
        sx = x; sy = y; sh = h; mnx = p.nx; mny = p.ny
        moorDur = Mooring.glideTime(sx, sy, tx, ty, lastV); moorT = 0f
        pendingDock = if (verdict == Mooring.Verdict.SLOPPY) 1 else 0
        // which side of the boat the quay is on (the left of the heading is y to port)
        side = if ((-sn(th)) * (-p.nx) + cs(th) * (-p.ny) > 0f) 1f else -1f
        phase = if (phase == Phase.TO_PICKUP) Phase.MOOR_IN else Phase.MOOR_OUT
        // ropes: at a landing stage or where there are bricole they go round a post
        val posts = ArrayList<FloatArray>()
        world.posts(p.x, p.y, 14f, posts)
        // two lines, bow and stern, to the nearest bricole / bollards ahead and astern, else rings on the edge
        val ln = Mooring.lines(tx + hx * BOW_X, ty + hy * BOW_X, tx - hx * BOW_X, ty - hy * BOW_X, p.x, p.y, p.nx, p.ny, QUAY, posts)
        ropeOn = true
        ropeX = ln[0]; ropeY = ln[1]; ropeZ = ln[2]; rope2X = ln[3]; rope2Y = ln[4]; rope2Z = ln[5]; ropeT = 0f
        hint = ""
        return true
    }

    /** the quay edge at a point, measured: where land starts along the normal, at offsets along the quay, fitted
     *  with a straight line; the point keeps its place, its normal becomes the line's (pointing to the water) */
    private fun trueEdge(p: CallPoint) = CallPoint.fit(p, world)

    /** the taxi's hull (10.2 m x 2.6 m) at (x, y), heading (hx, hy), clear of the quays and the pontoons */
    private fun hullClear(x: Float, y: Float, hx: Float, hy: Float, sx: Float, sy: Float): Boolean {
        for (lx in floatArrayOf(-5f, -2.5f, 0f, 2.5f, 5f)) for (ly in floatArrayOf(-1.25f, 0f, 1.25f)) {
            val px = x + hx * lx + sx * ly; val py = y + hy * lx + sy * ly
            if (world.solid(px, py) > 0.5f) return false
            for (b in Obstacles.moored) {
                val dx = px - b[0]; val dy = py - b[1]; val c = cos(b[2]); val sn = sin(b[2])
                if (abs(dx * c + dy * sn) < b[3] + 0.3f && abs(-dx * sn + dy * c) < b[4] + 0.3f) return false
            }
            for (b in Obstacles.stops) {
                val dx = px - b[0]; val dy = py - b[1]; val c = cos(b[2]); val sn = sin(b[2])
                if (abs(dx * c + dy * sn) < b[3] && abs(-dx * sn + dy * c) < b[4]) return false
            }
        }
        return true
    }

    // ------------------------------------------------------------------ people on foot
    private fun startBoarding() {
        val p = pickup ?: return
        for ((i, m) in group.withIndex()) {
            val s = SEATS[m.seat.coerceAtMost(SEATS.size - 1)]
            val photo = arch?.photos == true && m.spec.carry == TaxiTalk.Carry.CAMERA
            m.route.clear(); m.inCabin = false; m.offBoat = false; m.wait = 0.15f + i * 0.55f; m.sitSide = if (s[1] > 0) 1f else -1f; m.sitT = 0f
            if (photo) m.route.add(Wp(false, p.x - p.nx * 1.2f, p.y - p.ny * 1.2f, QUAY, 1.6f, 1.2f, Anim.PHOTO))
            // to the edge, a step down into the open cockpit by the helm (where the taxi's real doors are), through
            // the companion door in the cabin's front, bent under its frame and the roof, and down into the seat
            m.route.add(Wp(false, p.x - p.nx * 0.4f, p.y - p.ny * 0.4f, QUAY, 1.9f, 0f))
            m.route.add(Wp(true, BOARD_X, side * 0.95f, DECK, 1.3f, 0f, crouch = 0.1f))
            m.route.add(Wp(true, BOARD_X - 0.05f, side * 0.3f, COCKPIT_Z, 1.2f, 0f, crouch = 0.4f))
            // under the canvas (1.86 m over the water, the cockpit floor 0.60): bent right down
            m.route.add(Wp(true, COCKPIT_X, 0.1f * side, COCKPIT_Z, 1.0f, 0f, crouch = 1f))
            m.route.add(Wp(true, CABIN_DOOR_X + 0.25f, 0f, COCKPIT_Z, 1.0f, 0f, crouch = 1f))
            m.route.add(Wp(true, CABIN_DOOR_X - 0.45f, 0f, SOLE, 1.0f, 0f, crouch = 1f))
            m.route.add(Wp(true, s[0] + 0.35f, s[1] * 0.3f, SOLE, 1.1f, 0f, crouch = 0.85f))
            m.route.add(Wp(true, s[0], s[1], SOLE, 1.0f, 0f, Anim.SIT, crouch = 0.6f))     // feet on the sole; seated, z is the seat
            m.anim = Anim.STAND
        }
        // the pram goes in with its pusher (the first to move)
        waitT = 0f
    }

    private fun startAlighting() {
        val p = dropoff ?: return
        val tangX = -p.ny; val tangY = p.nx
        for ((i, m) in group.withIndex()) {
            val s = SEATS[m.seat.coerceAtMost(SEATS.size - 1)]
            m.route.clear(); m.offBoat = false; m.wait = 0.15f + i * 1.5f; m.gone = false
            m.segD = -1f; m.pause = 0f; m.sitT = 1f
            m.route.add(Wp(true, s[0] + 0.35f, s[1] * 0.3f, SOLE, 1.1f, 0f, crouch = 0.85f))
            m.route.add(Wp(true, CABIN_DOOR_X - 0.45f, 0f, SOLE, 1.1f, 0f, crouch = 1f))
            m.route.add(Wp(true, CABIN_DOOR_X + 0.25f, 0f, COCKPIT_Z, 1.0f, 0f, crouch = 1f))
            m.route.add(Wp(true, COCKPIT_X, 0.1f * side, COCKPIT_Z, 1.0f, 0f, crouch = 1f))
            m.route.add(Wp(true, BOARD_X - 0.05f, side * 0.3f, COCKPIT_Z, 1.2f, 0f, crouch = 0.4f))
            m.route.add(Wp(true, BOARD_X, side * 0.95f, DECK, 1.3f, 0f, crouch = 0.1f))
            m.route.add(Wp(false, p.x - p.nx * 0.5f, p.y - p.ny * 0.5f, QUAY, 1.6f))
            if (p.kind == 1 && !p.exitX.isNaN()) {
                // along the pontoon to its gangway, and up it to the fondamenta
                m.route.add(Wp(false, p.midX, p.midY, QUAY, 1.7f)); m.route.add(Wp(false, p.exitX, p.exitY, QUAY, 1.7f))
            } else {
                // along the quay (never into the wall behind it), then they are gone
                val dir = if (i % 2 == 0) 1f else -1f
                m.route.add(Wp(false, p.x - p.nx * 1.6f + tangX * dir * 1.5f, p.y - p.ny * 1.6f + tangY * dir * 1.5f, QUAY, 1.7f))
                m.route.add(Wp(false, p.x - p.nx * 1.8f + tangX * dir * 4.5f, p.y - p.ny * 1.8f + tangY * dir * 4.5f, QUAY, 1.8f))
            }
            m.anim = Anim.SIT
        }

    }

    private fun moveMembers(dt: Float, bx: Float, by: Float, bh: Float) {
        // while mooring the boat is moved by the game: the people stand where the boat is told to be
        val cx = auto?.x ?: bx; val cy = auto?.y ?: by; val ch = auto?.h ?: bh
        for (m in group) {
            if (m.gone) continue
            // on foot ashore: the feet on what is really there - the quay, a pontoon's deck, the gangway, a pier -
            // eased, so a step up or down is a step and not a jump (the boarding steps keep their own heights)
            if (!m.aboard && (m.route.isEmpty() || !m.route[0].boat) && m.anim != Anim.SIT) {
                val g = Ground.at(m.x, m.y, m.z)
                m.z += (g - m.z) * min(1f, dt * 9f)
            }
            if (m.aboard && m.anim != Anim.SIT) {
                m.x = bWorldX(cx, cy, ch, m.localX, m.localY)
                m.y = bWorldY(cx, cy, ch, m.localX, m.localY)
                m.yaw = ch + m.localYaw
            }
            if (m.wait > 0f) { m.wait -= dt; followSeat(m, cx, cy, ch); continue }
            if (m.route.isEmpty()) {
                if (m.anim == Anim.SIT) followSeat(m, cx, cy, ch)
                continue
            }
            if (m.pause > 0f) { m.pause -= dt; continue }
            if (m.anim == Anim.SIT && phase == Phase.ALIGHT) { m.anim = Anim.STAND; m.sitT = 0f; m.z = SOLE; m.crouch = 0.6f; m.segD = -1f }
            val w = m.route[0]
            val wx = if (w.boat) bWorldX(cx, cy, ch, w.x, w.y) else w.x; val wy = if (w.boat) bWorldY(cx, cy, ch, w.x, w.y) else w.y
            val wz = w.z
            val dx = wx - m.x; val dy = wy - m.y; val d = hypot(dx, dy)
            // a new step: where it starts from, so height and stoop are eased along it (a step down, not a glide)
            if (m.segD < 0f) { m.segD = max(d, 0.05f); m.segZ = m.z; m.segC = m.crouch }
            // slower setting off and arriving, a bit slower still when bent double
            val f = (1f - d / m.segD).coerceIn(0f, 1f)
            val ease = (0.45f + 0.55f * sin(PI.toFloat() * f).coerceAtLeast(0f)).coerceAtMost(1f) * (1f - 0.25f * m.crouch)
            // one behind the other, never one through the other: whoever is nearer to where they go is let by
            val near = group.any { o -> o !== m && !o.gone && hypot(o.x - m.x, o.y - m.y) < 0.78f && (o.x - m.x) * dx + (o.y - m.y) * dy > 0f && o.anim != Anim.SIT && (o.walking || o.wait > 0f) && (o.route.size < m.route.size || o.route.size == m.route.size && o.seat < m.seat) }
            val step = w.speed * dt * max(0.35f, ease) * (if (near) 0.12f else 1f)
            if (d <= step + 0.02f) {
                m.x = wx; m.y = wy; m.z = wz; m.crouch = w.crouch; m.segD = -1f
                m.pause = w.pause
                if (w.anim == Anim.SIT) {
                    m.anim = Anim.SIT; m.sitT = 0f; m.z = SEAT_Z
                    m.yaw = ch + (if (m.sitSide > 0) -PI.toFloat() / 2f else PI.toFloat() / 2f)
                } else if (w.anim == Anim.PHOTO) { m.anim = Anim.PHOTO; m.yaw = atan2(pickup?.ny ?: 0f, pickup?.nx ?: 1f) }
                m.aboard = w.boat
                if (w.boat && w.x < CABIN_DOOR_X) m.inCabin = true
                if (!w.boat && phase == Phase.ALIGHT) { m.offBoat = true; m.inCabin = false }
                m.route.removeAt(0)
                if (m.route.isEmpty() && m.anim != Anim.SIT) {
                    m.anim = Anim.STAND; m.crouch = 0f
                    if (m.offBoat) m.gone = true
                }
            } else {
                m.x += dx / d * step; m.y += dy / d * step
                val g = (1f - (d - step) / m.segD).coerceIn(0f, 1f)
                // the height changes in the middle of the step (stepping down or up), the stoop comes on early
                val gz = ((g - 0.3f) / 0.45f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
                val gc = (g / 0.6f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
                m.z = m.segZ + (wz - m.segZ) * gz
                m.crouch = m.segC + (w.crouch - m.segC) * gc
                // turn towards where they're going, not in one snap
                var dyaw = atan2(dy, dx) - m.yaw; while (dyaw > PI) dyaw -= 2 * PI.toFloat(); while (dyaw < -PI) dyaw += 2 * PI.toFloat()
                m.yaw += dyaw * min(1f, dt * 8f)
                m.anim = Anim.WALK; m.gait += step / (0.7f * (1f - 0.35f * m.crouch))
            }
            if (m.aboard && m.anim != Anim.SIT) {
                val rx = m.x - cx; val ry = m.y - cy
                m.localX = rx * cs(ch) + ry * sn(ch)
                m.localY = ry * cs(ch) - rx * sn(ch)
                m.localYaw = m.yaw - ch
            }
        }
        for (m in group) if (m.anim == Anim.SIT && m.sitT < 1f) m.sitT = min(1f, m.sitT + dt / 0.9f)
        // the pram follows its pusher, and is parked in the aisle once they sit
        if (pram.shown) {
            val c = group.firstOrNull { it.spec.carry == TaxiTalk.Carry.STROLLER }
            if (c != null) {
                if (c.anim == Anim.SIT || (phase == Phase.RIDE)) {
                    pram.x = bWorldX(cx, cy, ch, -1.7f, 0f); pram.y = bWorldY(cx, cy, ch, -1.7f, 0f); pram.z = SOLE; pram.yaw = ch
                } else if (!c.gone) {
                    val o = 0.90f + TaxiFolk.PUSH * c.crouch; pram.x = c.x + cs(c.yaw) * o; pram.y = c.y + sn(c.yaw) * o; pram.z = c.z; pram.yaw = c.yaw
                } else pram.shown = false
            }
        }
    }
    private fun followSeat(m: Member, cx: Float, cy: Float, ch: Float) {
        if (m.anim != Anim.SIT) {
            // waiting on the quay for their turn: they turn to the boat as it comes in
            return
        }
        val s = SEATS[m.seat.coerceAtMost(SEATS.size - 1)]
        m.x = bWorldX(cx, cy, ch, s[0], s[1]); m.y = bWorldY(cx, cy, ch, s[0], s[1]); m.z = SEAT_Z
        m.yaw = ch + (if (m.sitSide > 0) -PI.toFloat() / 2f else PI.toFloat() / 2f)
    }

    private fun round2(v: Float) = (v * 100f).roundToInt() / 100f
}
