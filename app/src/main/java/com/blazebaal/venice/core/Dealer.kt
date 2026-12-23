// The boat dealership at Sant'Elena ("Marina di Sant'Elena"): where it stands, the drive in and out, which boats you own.
// Pure logic, no Android and no OpenGL, so the logic tests drive the whole loop: the renderer reads the phase, the
// boat's scripted pose and the fade from here, and the showroom page buys through BoatGarage.
//
// The loop:
//   OUTSIDE   you drive about; touch the zone in front of the south water gate and the dealer takes the helm
//   ENTERING  the boat is steered smoothly into the gate (a curve from where you were), the camera on the quay watches,
//             the picture fades to black
//   ARRIVING  inside (a separate place: the city is not drawn or updated): the boat glides up the basin to the dock
//   SHOWROOM  the page is open: browse, buy, choose. Back / "Esci" ->
//   LEAVING   the boat glides back to the gate, fade to black
//   OUTSIDE   the city again, the boat just outside the gate heading out, under way; the zone re-arms once you have
//             left it, so you don't drive straight back in
package com.blazebaal.venice.core

import kotlin.math.*

object Dealer {
    // ---- the site: the old boat hall on the south shore of Sant'Elena (the landmark "dealer_santelena"),
    // local +x along the hall towards its gates (east), local +y towards the shore
    const val CX = 1842.08f
    const val CY = -1020.08f
    const val ROT_DEG = -17.2f
    val ROT = Math.toRadians(ROT_DEG.toDouble()).toFloat()
    private val C = cos(ROT); private val S = sin(ROT)
    /** the hall's walls: local x from BACK to FRONT, y within +-HALF_W */
    const val BACK = -18.4f; const val FRONT = 18.2f; const val HALF_W = 9.6f
    /** the south gate the boats use (local y), and the zone in front of it */
    const val GATE_Y = -4.4f
    const val ZONE_X = 25.5f; const val ZONE_R = 6.5f
    /** leave this far from the zone before it can take you in again */
    const val REARM_R = 16f

    fun worldX(lx: Float, ly: Float) = CX + lx * C - ly * S
    fun worldY(lx: Float, ly: Float) = CY + lx * S + ly * C
    fun localX(x: Float, y: Float) = (x - CX) * C + (y - CY) * S
    fun localY(x: Float, y: Float) = -(x - CX) * S + (y - CY) * C
    val zoneX get() = worldX(ZONE_X, GATE_Y)
    val zoneY get() = worldY(ZONE_X, GATE_Y)
    /** where the marker floats (over the zone) */
    val markerX get() = zoneX
    val markerY get() = zoneY

    /** the hall as solid blocks for the boat's collision ([x, y, rotRad, halfLen, halfWidth], half-lengths kept
     *  under 8 m like every landmark block): you can't drive through the walls, only be driven in through the gate */
    fun blocks(): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        val n = ceil((FRONT - BACK) / 14f).toInt()
        val step = (FRONT - BACK) / n
        for (k in 0 until n) {
            val lx = BACK + step * (k + 0.5f)
            out.add(floatArrayOf(worldX(lx, 0f), worldY(lx, 0f), ROT, step / 2f, HALF_W))
        }
        return out
    }

    /** The order the arrows walk the showroom in, as you would on foot from your berth by the gate: the boats on the
     *  water first - the one in front of you, the next one on, across the basin to the one opposite it and back down
     *  that side (a U) - then from there up onto the stands on that side, along them to the race boat on its stage at
     *  the end of the hall and back down the stands on the other side (a bigger U that starts where the first one ends).
     *  Every step is to a neighbour: the camera never jumps across the hall. Boats not named here come last. */
    val TOUR = listOf("cofano", "topetta", "topa", "barchino", "adriatic", "selemar", "montauk", "albatro", "shadow", "asmarine", "keylargo")
    val SHOWROOM: List<BoatModels.Model> by lazy {
        val byId = BoatModels.FOR_SALE.associateBy { it.id }
        TOUR.mapNotNull { byId[it] } + BoatModels.FOR_SALE.filter { it.id !in TOUR }
    }
    /** the boat at showroom position [i] (0 is yours, at the berth) */
    fun showroomAt(i: Int): BoatModels.Model? = if (i <= 0) null else SHOWROOM.getOrNull(i - 1)

    // ---- the showroom in the world: it is drawn in the city's own pass, on the city's own water (the same waves, the same
    // light), out on open lagoon water a little way off Sant'Elena where nothing else stands - the showroom is bigger than
    // the old boat hall, so it cannot be inside it. Going in, the picture fades at the real gate and opens again at the
    // showroom's gate, your boat under way; through that gate you see the real lagoon and Venice. Its +x (the gate) faces
    // San Marco. (Found by scanning the map for 100 x 50 m of open water, no barene, 300 m+ from any ACTV stop.)
    const val ABS_X = 1950f; const val ABS_Y = -1250f
    val ABS_ROT = atan2(0f - ABS_Y, 0f - ABS_X)
    private val AC = cos(ABS_ROT); private val AS = sin(ABS_ROT)
    /** world from showroom metres */
    fun absX(sx: Float, sy: Float) = ABS_X + sx * AC - sy * AS
    fun absY(sx: Float, sy: Float) = ABS_Y + sx * AS + sy * AC
    /** the boat's pose in the world: outside as it is, inside turned from the showroom's frame */
    fun worldPose(out: FloatArray): FloatArray {
        if (!inside()) { out[0] = pose[0]; out[1] = pose[1]; out[2] = pose[2]; out[3] = pose[3]; return out }
        out[0] = absX(pose[0], pose[1]); out[1] = absY(pose[0], pose[1]); out[2] = pose[2] + ABS_ROT; out[3] = pose[3]; return out
    }
    /** the showroom's gate shutter: 0 down .. 1 up. Up as you come in, down behind you once you are past it (eased by
     *  the renderer: slow, quick, slow); up again for the way out */
    var gate = 1f; private set
    const val GATE_X = 36f

    // ---- inside: the showroom's own coordinates (tools/blender/boats/venice/dealer_interior.py, layout.txt)
    const val ARRIVE_S = 5.2f; const val LEAVE_S = 6.0f; const val FADE_S = 0.7f
    /** the way your boat comes in through the gate and into its berth, and the way out (a U-turn in the basin and out
     *  of the gate); x, y pairs, smoothed. The showroom's layout.txt sets them; these are its defaults. */
    var pathIn = smooth(floatArrayOf(45f, 0f, 32f, 0f, 30.5f, -2.4f, 27.5f, -5.6f, 24f, -6.3f)); private set
    var pathOut = smooth(floatArrayOf(24f, -6.3f, 19f, -5.6f, 16.4f, -3.4f, 16f, 0f, 17.6f, 3f, 21f, 3.6f, 27f, 2f, 34f, 0f, 45f, 0f)); private set
    val berthX get() = pathIn[pathIn.size - 2]
    val berthY get() = pathIn[pathIn.size - 1]
    fun setPaths(inP: FloatArray, outP: FloatArray) { if (inP.size >= 4) pathIn = smooth(inP); if (outP.size >= 4) pathOut = smooth(outP) }
    /** Chaikin's corner cutting, three rounds: the turns become curves, the ends stay put */
    fun smooth(p: FloatArray): FloatArray {
        var a = p
        repeat(3) {
            val n = a.size / 2
            val o = ArrayList<Float>(); o.add(a[0]); o.add(a[1])
            for (i in 0 until n - 1) {
                val x0 = a[i * 2]; val y0 = a[i * 2 + 1]; val x1 = a[i * 2 + 2]; val y1 = a[i * 2 + 3]
                o.add(0.75f * x0 + 0.25f * x1); o.add(0.75f * y0 + 0.25f * y1); o.add(0.25f * x0 + 0.75f * x1); o.add(0.25f * y0 + 0.75f * y1)
            }
            o.add(a[a.size - 2]); o.add(a[a.size - 1])
            a = o.toFloatArray()
        }
        return a
    }
    /** the point at [u] (0..1 of the length) along a path, and the direction there */
    private fun along(p: FloatArray, u: Float, out: FloatArray) {
        val n = p.size / 2
        var total = 0f
        for (i in 0 until n - 1) total += hypot(p[i * 2 + 2] - p[i * 2], p[i * 2 + 3] - p[i * 2 + 1])
        var want = u.coerceIn(0f, 1f) * total
        for (i in 0 until n - 1) {
            val dx = p[i * 2 + 2] - p[i * 2]; val dy = p[i * 2 + 3] - p[i * 2 + 1]; val l = hypot(dx, dy)
            if (want <= l || i == n - 2) {
                val f = if (l > 1e-6f) (want / l).coerceIn(0f, 1f) else 0f
                out[0] = p[i * 2] + dx * f; out[1] = p[i * 2 + 1] + dy * f; out[2] = atan2(dy, dx); out[3] = total
                return
            }
            want -= l
        }
    }
    private val alongTmp = FloatArray(4)

    enum class Phase { OUTSIDE, ENTERING, ARRIVING, SHOWROOM, LEAVING }
    var phase = Phase.OUTSIDE; private set
    /** seconds into the current phase */
    var t = 0f; private set
    private var armed = true
    /** how long the drive in takes (from the distance) */
    private var enterS = 3f
    // the drive in: a Bezier from where you were to the gate
    private val bez = FloatArray(8)
    /** the boat's scripted pose: x, y (world outside, showroom metres inside), heading, speed m/s */
    val pose = FloatArray(4)
    /** asked from the showroom (Back, the exit button) */
    @Volatile var wantExit = false
    /** is the water outside the gate free (the renderer knows who is about) */
    var wayFree: () -> Boolean = { true }
    /** how many times you've been in and out (the tests run the loop many times) */
    var visits = 0; private set

    /** true while the dealer drives the boat (no throttle, no steering, no physics step) */
    fun scripted() = phase != Phase.OUTSIDE
    /** true while you're in the separate interior (the city is not drawn or updated) */
    fun inside() = phase == Phase.ARRIVING || phase == Phase.SHOWROOM || (phase == Phase.LEAVING && t < LEAVE_S)
    fun showroomOpen() = phase == Phase.SHOWROOM
    /** 0 clear .. 1 black: the cut at the gate both ways */
    fun black(): Float = when (phase) {
        Phase.ENTERING -> ((t - (enterS - FADE_S)) / FADE_S).coerceIn(0f, 1f)
        Phase.ARRIVING -> 1f - (t / FADE_S).coerceIn(0f, 1f)
        Phase.LEAVING -> if (t < LEAVE_S) ((t - (LEAVE_S - FADE_S)) / FADE_S).coerceIn(0f, 1f) else 1f - ((t - LEAVE_S) / FADE_S).coerceIn(0f, 1f)
        else -> 0f
    }

    /** the zone test: in it, armed, not busy elsewhere */
    fun inZone(x: Float, y: Float) = hypot(x - zoneX, y - zoneY) < ZONE_R

    /** each frame while outside: may start the drive in. [canEnter] false while the taxi shift, a wreck or a menu
     *  holds the boat. Returns true when it took the helm. */
    fun watch(x: Float, y: Float, heading: Float, speed: Float, canEnter: Boolean): Boolean {
        if (phase != Phase.OUTSIDE) return false
        val d = hypot(x - zoneX, y - zoneY)
        if (!armed) { if (d > REARM_R) armed = true; return false }
        if (!canEnter || d >= ZONE_R) return false
        start(x, y, heading, speed)
        return true
    }

    private fun start(x: Float, y: Float, heading: Float, speed: Float) {
        phase = Phase.ENTERING; t = 0f; wantExit = false
        // the curve: from the boat along its heading, into the gate along the hall's -x
        val gx = worldX(FRONT + 0.6f, GATE_Y); val gy = worldY(FRONT + 0.6f, GATE_Y)
        val dist = hypot(gx - x, gy - y)
        val lead = max(3f, min(dist * 0.45f, 4f + abs(speed) * 0.6f))
        bez[0] = x; bez[1] = y
        bez[2] = x + cos(heading) * lead; bez[3] = y + sin(heading) * lead
        bez[4] = gx + C * dist * 0.45f; bez[5] = gy + S * dist * 0.45f
        bez[6] = gx; bez[7] = gy
        enterS = (2.4f + dist / 9f).coerceIn(2.6f, 4.2f)
        pose[0] = x; pose[1] = y; pose[2] = heading; pose[3] = speed
    }

    /** cubic ease: slow-in from the boat's own speed is handled by the curve's lead, slow-out at the gate */
    private fun ease(u: Float) = u * u * (3f - 2f * u)
    private fun bezAt(u: Float, out: FloatArray) {
        val a = 1 - u
        val b0 = a * a * a; val b1 = 3 * a * a * u; val b2 = 3 * a * u * u; val b3 = u * u * u
        out[0] = b0 * bez[0] + b1 * bez[2] + b2 * bez[4] + b3 * bez[6]
        out[1] = b0 * bez[1] + b1 * bez[3] + b2 * bez[5] + b3 * bez[7]
    }
    private val tmp = FloatArray(2); private val tmp2 = FloatArray(2)

    /** advances the loop; returns the phase it is in afterwards */
    fun update(dt: Float): Phase {
        t += dt
        when (phase) {
            Phase.OUTSIDE -> {}
            Phase.ENTERING -> {
                val u = ease((t / enterS).coerceIn(0f, 1f))
                bezAt(u, tmp); bezAt(min(1f, u + 0.01f), tmp2)
                val px = pose[0]; val py = pose[1]
                pose[0] = tmp[0]; pose[1] = tmp[1]
                if (hypot(tmp2[0] - tmp[0], tmp2[1] - tmp[1]) > 1e-4f) pose[2] = atan2(tmp2[1] - tmp[1], tmp2[0] - tmp[0])
                pose[3] = if (dt > 0f) hypot(pose[0] - px, pose[1] - py) / dt else 0f
                if (t >= enterS) { phase = Phase.ARRIVING; t = 0f; visits++; insidePose(0f, true) }
            }
            Phase.ARRIVING -> {
                insidePose((t / ARRIVE_S).coerceIn(0f, 1f), true)
                if (pose[0] < GATE_X - 9f) gate = max(0f, gate - dt / 2.4f) else gate = min(1f, gate + dt / 1.5f)
                if (t >= ARRIVE_S) { phase = Phase.SHOWROOM; t = 0f; insidePose(1f, true) }
            }
            Phase.SHOWROOM -> { gate = max(0f, gate - dt / 2.4f); if (wantExit && Doorstep.mayLeave(wayFree(), dt)) { wantExit = false; phase = Phase.LEAVING; t = 0f } }
            Phase.LEAVING -> {
                gate = min(1f, gate + dt / 2.4f)
                if (t < LEAVE_S) insidePose((t / LEAVE_S).coerceIn(0f, 1f), false)
                else {
                    // back outside: just out of the gate, heading out, under way
                    val lx = FRONT + 3.5f + 4.5f * ((t - LEAVE_S) / FADE_S).coerceIn(0f, 1f)
                    pose[0] = worldX(lx, GATE_Y); pose[1] = worldY(lx, GATE_Y); pose[2] = ROT; pose[3] = 6f
                    if (t >= LEAVE_S + FADE_S) { phase = Phase.OUTSIDE; t = 0f; armed = false }
                }
            }
        }
        return phase
    }

    /** the boat inside: in through the gate to the berth (slowing to a stop), or out of it (pulling away, the U-turn,
     *  out of the gate), always bow first */
    private fun insidePose(u: Float, arriving: Boolean) {
        val e = if (arriving) 1f - (1f - u) * (1f - u) else u * u * (3f - 2f * u) * 0.35f + u * 0.65f * u
        along(if (arriving) pathIn else pathOut, e, alongTmp)
        pose[0] = alongTmp[0]; pose[1] = alongTmp[1]; pose[2] = alongTmp[2]
        val dur = if (arriving) ARRIVE_S else LEAVE_S
        val de = if (arriving) 2f * (1f - u) else (6f * u * (1f - u) * 0.35f + 2f * u * 0.65f)
        pose[3] = alongTmp[3] * de / dur
    }

    /** the exit asked from the page (or Back) */
    fun exit() { if (phase == Phase.SHOWROOM) wantExit = true }

    /** where the boat is put when you come back out (the renderer places the boat there and lets go) */
    fun releasePose(out: FloatArray): FloatArray { out[0] = pose[0]; out[1] = pose[1]; out[2] = pose[2]; out[3] = pose[3]; return out }

    /** tests and the wreck/respawn: straight back to the street, nothing half done */
    fun reset() { phase = Phase.OUTSIDE; t = 0f; armed = true; wantExit = false; gate = 1f }
    /** tests: the zone forgets you left it */
    fun rearm() { armed = true }
}

/** The boats you own and the one you drive. Saved through [Store] (SharedPreferences in the game, a map in the tests). */
object BoatGarage {
    interface Store { fun get(key: String): String?; fun put(key: String, value: String) }
    interface Wallet { fun cents(): Long; fun spend(cents: Long): Boolean }
    enum class Buy { OK, OWNED, NO_MONEY, UNKNOWN }

    private const val K_OWNED = "garageOwned"; private const val K_ACTIVE = "garageActive"
    private var store: Store? = null
    private val owned = LinkedHashSet<String>()
    /** the boat you drive: "starter" or a BoatModels id */
    @Volatile var active = "starter"; private set
    /** bumped on every change (the renderer reloads the boat it draws) */
    @Volatile var version = 0; private set

    fun load(s: Store) {
        store = s; owned.clear(); owned.add("starter"); mods.clear()
        s.get(K_OWNED)?.split(',')?.map { it.trim() }?.filter { BoatModels.byId(it) != null }?.forEach { owned.add(it) }
        active = s.get(K_ACTIVE)?.takeIf { it in owned } ?: "starter"
        version++
    }
    private fun save() {
        val s = store ?: return
        s.put(K_OWNED, owned.joinToString(",")); s.put(K_ACTIVE, active)
    }
    fun owns(id: String) = id in owned
    fun ownedIds(): List<String> = owned.toList()
    fun activeModel(): BoatModels.Model = BoatModels.byId(active) ?: BoatModels.STARTER

    /** buys [id] if the wallet has its price: the boat becomes yours and the one you drive */
    fun buy(id: String, wallet: Wallet): Buy {
        val m = BoatModels.FOR_SALE.firstOrNull { it.id == id } ?: return Buy.UNKNOWN
        if (owns(id)) return Buy.OWNED
        val cost = m.price * 100L
        if (wallet.cents() < cost) return Buy.NO_MONEY
        if (!wallet.spend(cost)) return Buy.NO_MONEY
        owned.add(id); active = id; version++; save()
        return Buy.OK
    }
    /** drive a boat you own */
    fun select(id: String): Boolean {
        if (!owns(id)) return false
        if (active != id) { active = id; version++; save() }
        return true
    }
    /** tests */
    /** the game's self-test: drive this boat now (owned for the run) */
    fun testUse(id: String) { owned.add(id); if (active != id) { active = id; version++ } }
    fun clear() { owned.clear(); owned.add("starter"); active = "starter"; mods.clear(); version++; save() }

    // ---- what the workshops fitted, boat by boat (core/WorkshopCatalog.BoatMods): one saved line each
    private val mods = HashMap<String, BoatMods>()
    /** bumped when the fitting of a boat changes (the renderer re-reads its look and physics) */
    @Volatile var modsVersion = 0; private set
    fun modsOf(id: String = active): BoatMods = mods.getOrPut(id) { BoatMods.decode(store?.get("mods_$id")) }
    fun setMods(id: String, m: BoatMods) { mods[id] = m; store?.put("mods_$id", m.encode()); modsVersion++ }
    /** wear from driving and knocks on the boat you drive (saved now and then by the caller via [saveWear]) */
    fun wear(hull: Float, engine: Float) {
        val m = modsOf(); m.hullWear = (m.hullWear + hull).coerceIn(0f, 100f); m.engineWear = (m.engineWear + engine).coerceIn(0f, 100f)
    }
    /** off the render thread: a disk write there was the hitch when the helm came back after a workshop */
    @Volatile var asyncSave = false
    fun saveWear() { val st = store ?: return; val k = "mods_$active"; val v = modsOf().encode()
        if (!asyncSave) st.put(k, v) else Thread { synchronized(st) { st.put(k, v) } }.apply { isDaemon = true }.start() }

    // ---- each boat's engine hours (the hour meter on its dashboard), kept between games
    private val hoursOf = HashMap<String, Float>()
    fun hours(id: String): Float = hoursOf.getOrPut(id) { store?.get("hours_$id")?.toFloatOrNull() ?: (if (id == "starter") 412.3f else 0f) }
    fun addHours(id: String, h: Float) { hoursOf[id] = hours(id) + h }
    fun saveHours() { val st = store ?: return; val copy = HashMap(hoursOf)
        Thread { synchronized(st) { for ((k, v) in copy) st.put("hours_$k", "%.3f".format(java.util.Locale.US, v)) } }.apply { isDaemon = true }.start() }
}
