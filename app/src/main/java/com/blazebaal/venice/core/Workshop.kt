// The boat workshops ("officine"): five boatyards round Venice where you repair, repaint, customise and tune the boat
// you drive. It works like the boat dealer (core/Dealer): the game takes the helm at the door, the interior is a place of
// its own (render/WorkshopScene, the city neither drawn nor updated meanwhile), the menu is a page (ui/WorkshopPage) and
// the money is the taxi wallet (Jobs). Pure logic, no Android and no OpenGL: the logic tests run the whole loop.
//
// The loop of a visit:
//   OUTSIDE    the doors of the workshops you come near open by themselves (a warning light turns while they move) and
//              close again when you have gone; touch the beacon in front of an open door and the yard takes the helm
//   ENTERING   the boat is steered into the door on a smooth curve, the camera on the water outside watches; the picture
//              fades to black as the bow goes through
//   ARRIVING   inside: the boat glides up the basin to the berth, the door rolls down behind it
//   LIFTING    the slings (crane, travel lift or towers) go down and the boat comes up out of the water
//   MENU       the page is open: repair, paint, customise, change the engine, tune. EXIT ->
//   CLOSING    the picture fades to black
//   EXITING    outside, the camera on the water looking at the closed door: the door opens and the boat comes out under
//              its own power, the camera swings round behind it
//   HANDOVER   the camera settles into its usual place; the helm is yours again (the beacon re-arms once you've left)
package com.blazebaal.venice.core

import kotlin.math.*

object Workshop {
    /** a workshop on the map: [x], [y] the middle of its water door (world metres), [rotDeg] the way into the building */
    class Site(val id: String, val name: String, val where: String, val blurb: String, val special: String,
               val x: Float, val y: Float, val rotDeg: Float, val halfW: Float, val depth: Float, val halfWide: Float) {
        val rot = Math.toRadians(rotDeg.toDouble()).toFloat()
        val c = cos(rot); val s = sin(rot)
        /** world from the door's frame: [d] metres into the building (negative: out on the water), [a] across (left +) */
        fun wx(d: Float, a: Float) = x + d * c - a * s
        fun wy(d: Float, a: Float) = y + d * s + a * c
        fun depthOf(px: Float, py: Float) = (px - x) * c + (py - y) * s
        fun acrossOf(px: Float, py: Float) = -(px - x) * s + (py - y) * c
        /** where the beacon floats: on the water just in front of the door */
        val beaconX get() = wx(-BEACON_OUT, 0f)
        val beaconY get() = wy(-BEACON_OUT, 0f)
        /** the building as solid blocks ([x, y, rotRad, halfLen, halfWidth], halves under 8 m): you can only be taken in */
        fun blocks(): List<FloatArray> {
            val out = ArrayList<FloatArray>()
            val n = ceil(depth / 14f).toInt(); val st = depth / n
            for (k in 0 until n) { val d = st * (k + 0.5f); out.add(floatArrayOf(wx(d, 0f), wy(d, 0f), rot, st / 2f, halfWide)) }
            // the timber aprons either side of the door (tools/blender/workshops/exterior.py): 3 m out, from the door's
            // frame to the corner
            val a0 = halfW + 1.2f; val a1 = halfWide
            for (sg in floatArrayOf(-1f, 1f)) out.add(floatArrayOf(wx(-1.5f, sg * (a0 + a1) / 2f), wy(-1.5f, sg * (a0 + a1) / 2f), rot, 1.6f, (a1 - a0) / 2f))
            return out
        }
    }

    const val BEACON_OUT = 7f
    const val BEACON_R = 5.5f
    /** the doors start opening when you are this close, and close once you are this far */
    const val DOOR_NEAR = 42f; const val DOOR_FAR = 58f
    const val DOOR_S = 2.6f
    /** leave the beacon this far before it takes you in again */
    const val REARM_R = 18f

    /** the five yards (the first three from the artist's GTACTV-Cantieri-v3.blend, the last two new) */
    val SITES = listOf(
        Site("colombuola", "Colombuola", "Tronchetto · Darsena della Colombuola",
            "Cantiere storico del Tronchetto: carroponte giallo, fondali petrolio, si ripara di tutto.", "Carroponte da 10 t",
            -2881f, 573f, 58f, 3.6f, 22f, 9f),
        Site("mercato", "Officina Mercato", "Tronchetto · Mercato",
            "Officina tra i banchi del mercato: travel lift rosso, cabina di verniciatura, ricambi.", "Cabina di verniciatura",
            -2336f, 293f, 140f, 3.6f, 22f, 9f),
        Site("darsena27", "Darsena 27", "Castello · Celestia",
            "Capannone moderno in acciaio e vetro: diagnosi elettronica e torri di alaggio.", "Diagnosi elettronica",
            1240f, 470f, 281f, 3.0f, 20f, 9f),
        Site("squero", "Squero della Giudecca", "Giudecca · Rio del Ponte Longo",
            "Squero di legno e mattoni con lo scivolo: restauro di barche classiche, vernici a pennello.", "Piegatura a vapore e sala vernici",
            -986f, -839f, 249f, 3.6f, 22f, 9f),
        Site("corse", "Misericordia Corse", "Cannaregio · Sacca della Misericordia",
            "Officina racing: banco prova in vasca, elaborazioni motore, carbonio.", "Vasca banco prova",
            -290f, 1348f, 142f, 3.4f, 22f, 9f),
    )
    fun site(id: String) = SITES.firstOrNull { it.id == id }

    enum class Phase { OUTSIDE, ENTERING, ARRIVING, LIFTING, MENU, CLOSING, EXITING, HANDOVER }
    var phase = Phase.OUTSIDE; private set
    var t = 0f; private set
    /** the yard of the current visit (null outside) */
    var current: Site? = null; private set
    /** each door: 0 shut .. 1 open, and where it is going */
    val door = FloatArray(SITES.size); private val doorWant = FloatArray(SITES.size)
    private val armed = BooleanArray(SITES.size) { true }
    /** the boat's scripted pose: world x, y, heading, speed (outside), or interior x, y, heading, speed (inside) */
    val pose = FloatArray(4)
    /** the boat inside: height above the water (the lift) */
    var lift = 0f; private set
    /** the slings: 0 up in the roof .. 1 round the hull */
    var slings = 0f; private set
    /** the spreaders' height over the point where the straps go taut round the floating boat (negative: slack) */
    var bar = -SLACK; private set
    const val SLACK = 1.5f
    /** the interior's door: 0 shut .. 1 open */
    var innerDoor = 1f; private set
    /** UI -> workshop renderer only: -1 general, 0 engines, 1 propellers, 2 components, 3 unlock. */
    @Volatile var engineView = -1
    @Volatile var engineFrameH = 0.48f
    @Volatile var enginePropSeated = false
    @Volatile var wantExit = false
    /** is the water outside [current]'s door free (the renderer knows who is about) */
    var wayFree: () -> Boolean = { true }
    /** the boat's damage as the renderer has it (the menu prices the repair from it) */
    @Volatile var damage = WorkshopCatalog.Damage(0, 0, false, false)
    /** set by the menu when the hull repair is paid: the renderer mends the boat (dents, glass, cowl) and clears it */
    @Volatile var mendRequest = false
    var visits = 0; private set
    /** the interior's numbers from its layout (WorkshopScene sets them when it loads; the tests use the defaults) */
    var inDoorX = -10f; var inBerthX = 0f; var liftH = 1.6f
    /** the length of the boat being handled (the berth and the drive out allow for it) */
    var boatLen = 6f

    private var enterS = 3f
    private val bez = FloatArray(8)

    const val ARRIVE_S = 1.6f; const val LIFT_S = 7f; const val FADE_S = 0.7f
    /** the part of the lift spent closing the straps round the hull before it comes up */
    const val TIGHTEN = 0.38f
    const val EXIT_DOOR_S = 2.2f; const val EXIT_DRIVE_S = 4.6f; const val HANDOVER_S = 2.0f

    fun scripted() = phase != Phase.OUTSIDE
    /** true while the interior is drawn instead of the city */
    fun inside() = phase == Phase.ARRIVING || phase == Phase.LIFTING || phase == Phase.MENU || (phase == Phase.CLOSING && t < FADE_S)
    fun menuOpen() = phase == Phase.MENU
    /** 0 clear .. 1 black */
    fun black(): Float = when (phase) {
        Phase.ENTERING -> enterBlack
        Phase.ARRIVING -> 1f - (t / 0.45f).coerceIn(0f, 1f)
        Phase.CLOSING -> if (t < FADE_S) (t / FADE_S).coerceIn(0f, 1f) else 1f
        Phase.EXITING -> 1f - (t / FADE_S).coerceIn(0f, 1f)
        else -> 0f
    }
    /** the door of [i] is moving: its warning light turns */
    fun doorMoving(i: Int) = abs(door[i] - doorWant[i]) > 0.002f

    /** each frame outside: the doors follow the boat, and the beacon may take the helm. [canEnter] false while the
     *  taxi shift, a wreck, a menu or the dealer holds the boat. Returns the site that took the helm, or null. */
    fun watch(x: Float, y: Float, heading: Float, speed: Float, canEnter: Boolean, dt: Float): Site? {
        for ((i, s) in SITES.withIndex()) {
            val d = hypot(x - s.x, y - s.y)
            // only from the water side of the door
            val front = s.depthOf(x, y) < 2f
            if (phase == Phase.OUTSIDE) doorWant[i] = if (d < DOOR_NEAR && front) 1f else if (d > DOOR_FAR || !front) 0f else doorWant[i]
            stepDoor(i, dt)
            if (!armed[i] && hypot(x - s.beaconX, y - s.beaconY) > REARM_R) armed[i] = true
        }
        if (phase != Phase.OUTSIDE || !canEnter) return null
        for ((i, s) in SITES.withIndex()) {
            if (!armed[i] || door[i] < 0.98f) continue
            if (hypot(x - s.beaconX, y - s.beaconY) < BEACON_R) { start(i, x, y, heading, speed); return s }
        }
        return null
    }
    private fun stepDoor(i: Int, dt: Float) {
        val w = doorWant[i]
        door[i] = if (door[i] < w) min(w, door[i] + dt / DOOR_S) else max(w, door[i] - dt / DOOR_S)
    }

    /** the drive in: the autopilot's path from where you touched the beacon, lined up on the door, through it and up
     *  the basin to the berth (world metres); the yard's layout may give its own (site-frame "path_in" d a pairs) */
    var pathIn: AutoPath? = null; private set
    /** the drive in the hall (its own frame), from outside its door to the berth */
    var hallPath: AutoPath? = null; private set
    private var enterBlack = 0f; private var enterHeld = 0f
    /** the berth along the building's axis (metres in from the door) */
    val berthD get() = inBerthX - inDoorX
    /** site-frame points (d, a) of a custom approach, set from the yard's layout file; null: the default */
    val customIn = HashMap<String, FloatArray>()
    private fun start(i: Int, x: Float, y: Float, heading: Float, speed: Float) {
        engineView = -1
        val s = SITES[i]; current = s; phase = Phase.ENTERING; t = 0f; wantExit = false; armed[i] = false; doorWant[i] = 1f
        val pts = ArrayList<Float>()
        fun add(px: Float, py: Float) { pts.add(px); pts.add(py) }
        add(x, y)
        // a little way on along your heading (no snap of the bow), then onto the axis well before the door
        val lead = (2.5f + abs(speed) * 0.5f).coerceAtMost(6f)
        add(x + cos(heading) * lead, y + sin(heading) * lead)
        val custom = customIn[s.id]
        if (custom != null && custom.size >= 4) { var k = 0; while (k + 1 < custom.size) { add(s.wx(custom[k], custom[k + 1]), s.wy(custom[k], custom[k + 1])); k += 2 } }
        else for (d in floatArrayOf(-4.5f, -2f, 0f)) add(s.wx(d, 0f), s.wy(d, 0f))
        // up to the door and in: the picture goes black as the bow passes under the shutter (the hall itself is a place of
        // its own, render/WorkshopScene, where the boat comes in from outside its door)
        add(s.wx(0.6f, 0f), s.wy(0.6f, 0f))
        pathIn = AutoPath(pts.toFloatArray(), max(abs(speed), 2.5f), cruise = 3.6f, brakeDist = 1.2f)
        enterS = pathIn!!.duration
        pose[0] = x; pose[1] = y; pose[2] = heading; pose[3] = speed
    }
    private fun ease(u: Float) = u * u * (3f - 2f * u)
    private fun bezAt(u: Float, out: FloatArray) {
        val a = 1 - u
        val b0 = a * a * a; val b1 = 3 * a * a * u; val b2 = 3 * a * u * u; val b3 = u * u * u
        out[0] = b0 * bez[0] + b1 * bez[2] + b2 * bez[4] + b3 * bez[6]
        out[1] = b0 * bez[1] + b1 * bez[3] + b2 * bez[5] + b3 * bez[7]
    }
    private val tmp = FloatArray(2); private val tmp2 = FloatArray(2)

    fun update(dt: Float): Phase {
        t += dt
        val s = current
        when (phase) {
            Phase.OUTSIDE -> {}
            Phase.ENTERING -> {
                if (enterBlack >= 1f) enterHeld += dt
                // the autopilot drives the real boat to the door; the fade (black()) covers its last stretch
                pathIn?.pose(t, pose)
                // black as soon as half the boat is past the shutter's line
                val st = s!!
                enterBlack = ((st.depthOf(pose[0], pose[1]) + 1.1f) / 1.1f).coerceIn(0f, 1f)
                if (pathIn?.done(t) != false || (enterBlack >= 1f && enterHeld >= 0.08f)) {
                    enterHeld = 0f; enterBlack = 0f
                    phase = Phase.ARRIVING; t = 0f; visits++; innerDoor = 1f; lift = 0f; slings = 0f
                    // in the hall: from outside its door, on the axis, under way, to the berth in the slings
                    // in the hall: from half-way through its door (as it was outside), on to the berth in the slings
                    hallPath = AutoPath(floatArrayOf(inDoorX, 0f, inDoorX + 3f, 0.1f, (inDoorX + inBerthX) / 2f + 1f, 0.12f, inBerthX, 0f),
                        3.2f, cruise = 3.2f, brakeDist = 4f)
                    hallPath!!.pose(0f, pose)
                }
            }
            Phase.ARRIVING -> {
                hallPath?.pose(t, pose)
                // the door rolls down behind once the stern is in
                if (pose[0] - boatLen * 0.5f > inDoorX + 0.8f) innerDoor = max(0f, innerDoor - dt / DOOR_S)
                if (hallPath?.done(t) != false && t > FADE_S) { phase = Phase.LIFTING; t = 0f; pose[0] = inBerthX; pose[1] = 0f; pose[2] = 0f; pose[3] = 0f }
            }
            Phase.LIFTING -> {
                innerDoor = max(0f, innerDoor - dt / DOOR_S)
                // the winch: the spreaders come up from low (the straps hanging slack in the water under the keel); the
                // straps rise, meet the hull and close round it (render/WorkshopScene simulates them), go taut, and only
                // then does the boat come up with them. bar 0 = taut at the boat's waterline height.
                val u = (t / LIFT_S).coerceIn(0f, 1f)
                val e = u * u * u * (u * (u * 6f - 15f) + 10f)
                bar = -SLACK + (liftH + SLACK) * e
                slings = ((bar + SLACK) / SLACK).coerceIn(0f, 1f)
                lift = max(0f, bar)
                pose[3] = 0f
                if (t >= LIFT_S) { phase = Phase.MENU; t = 0f; slings = 1f; lift = liftH; bar = liftH }
            }
            Phase.MENU -> if (wantExit && Doorstep.mayLeave(wayFree(), dt)) { wantExit = false; phase = Phase.CLOSING; t = 0f }
            Phase.CLOSING -> if (t >= FADE_S + 0.25f) {
                // outside, behind the shut door: the boat just inside, bow out
                phase = Phase.EXITING; t = 0f; lift = 0f; slings = 0f
                s?.let { st ->
                    val i = SITES.indexOf(st); door[i] = 0f; doorWant[i] = 0f
                    pose[0] = st.wx(boatLen * 0.5f + 1.5f, 0f); pose[1] = st.wy(boatLen * 0.5f + 1.5f, 0f); pose[2] = st.rot + PI.toFloat(); pose[3] = 0f
                }
            }
            Phase.EXITING -> s?.let { st ->
                val i = SITES.indexOf(st)
                if (t > FADE_S * 0.6f) doorWant[i] = 1f
                stepDoor(i, dt)
                // out under its own power once the door is up: from a crawl to 5 m/s, straight out along the axis
                val td = t - (FADE_S * 0.6f + EXIT_DOOR_S)
                val start = boatLen * 0.5f + 1.5f
                val run = 22f
                val u = (td / EXIT_DRIVE_S).coerceIn(0f, 1f)
                val e = u * u * (3f - 2f * u) * 0.35f + u * u * 0.65f
                val d = start - run * e
                pose[0] = st.wx(d, 0f); pose[1] = st.wy(d, 0f); pose[2] = st.rot + PI.toFloat()
                pose[3] = if (td > 0f) run * (0.35f * 6f * u * (1f - u) + 0.65f * 2f * u) / EXIT_DRIVE_S else 0f
                if (u >= 1f) { phase = Phase.HANDOVER; t = 0f }
            }
            Phase.HANDOVER -> s?.let { st ->
                // still going straight while the camera settles; then the helm is yours
                pose[0] += cos(pose[2]) * pose[3] * dt; pose[1] += sin(pose[2]) * pose[3] * dt
                if (t >= HANDOVER_S) { phase = Phase.OUTSIDE; t = 0f; current = null; doorWant[SITES.indexOf(st)] = 0f }
            }
        }
        return phase
    }

    /** inside: from the door to the berth under its own power, coming off the throttle - a gentle S (the helmsman
     *  lining it up with the slings), the heading along the path, the speed easing to nothing */
    private fun inPose(u: Float) {
        val x0 = inDoorX - boatLen * 0.5f; val run = inBerthX - x0
        // distance covered: speed falls linearly from v0 to 0 -> position is a quadratic ease-out (no stop-start)
        val e = 1f - (1f - u) * (1f - u)
        val lat = 0.32f * sin(e * 2f * PI.toFloat()) * (1f - e)
        val e2 = 1f - (1f - min(1f, u + 0.01f)) * (1f - min(1f, u + 0.01f))
        val lat2 = 0.32f * sin(e2 * 2f * PI.toFloat()) * (1f - e2)
        pose[0] = x0 + run * e
        pose[1] = lat
        pose[2] = if (u < 1f) atan2(lat2 - lat, max(1e-4f, run * (e2 - e))) else 0f
        pose[3] = 2f * run / ARRIVE_S * (1f - u)
    }

    fun exit() { if (phase == Phase.MENU) wantExit = true }
    /** a wreck, a respawn, the tests: straight back to the street, the doors as they are */
    fun reset() { engineView = -1; phase = Phase.OUTSIDE; t = 0f; current = null; wantExit = false; lift = 0f; slings = 0f; for (i in armed.indices) armed[i] = true }
    fun rearm() { for (i in armed.indices) armed[i] = true }
    /** tests: open every door at once */
    fun openAll() { for (i in door.indices) { door[i] = 1f; doorWant[i] = 1f } }
}
