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

    // ---- inside: the showroom's own coordinates (tools/blender/boats/venice/dealer_interior.py, layout.txt)
    const val IN_GATE_X = 28f; const val IN_DOCK_X = 4f
    const val ARRIVE_S = 3.6f; const val LEAVE_S = 2.8f; const val FADE_S = 0.7f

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
                if (t >= ARRIVE_S) { phase = Phase.SHOWROOM; t = 0f; insidePose(1f, true) }
            }
            Phase.SHOWROOM -> if (wantExit) { wantExit = false; phase = Phase.LEAVING; t = 0f }
            Phase.LEAVING -> {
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

    /** the boat inside: from the gate to the dock (in) or back (out); bow towards the back wall going in */
    private fun insidePose(u: Float, arriving: Boolean) {
        val e = if (arriving) 1f - (1f - u) * (1f - u) else u * u
        val x = if (arriving) IN_GATE_X + (IN_DOCK_X - IN_GATE_X) * e else IN_DOCK_X + (IN_GATE_X - IN_DOCK_X) * e
        pose[0] = x; pose[1] = 0f
        pose[2] = if (arriving) PI.toFloat() else 0f
        pose[3] = if (arriving) 6f * (1f - u) else 6f * u
    }

    /** the exit asked from the page (or Back) */
    fun exit() { if (phase == Phase.SHOWROOM) wantExit = true }

    /** where the boat is put when you come back out (the renderer places the boat there and lets go) */
    fun releasePose(out: FloatArray): FloatArray { out[0] = pose[0]; out[1] = pose[1]; out[2] = pose[2]; out[3] = pose[3]; return out }

    /** tests and the wreck/respawn: straight back to the street, nothing half done */
    fun reset() { phase = Phase.OUTSIDE; t = 0f; armed = true; wantExit = false }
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
    fun saveWear() { store?.put("mods_$active", modsOf().encode()) }
}
