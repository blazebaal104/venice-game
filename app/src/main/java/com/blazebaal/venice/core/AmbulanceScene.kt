// The water ambulance's people at work, as pure geometry: where the paramedic, you, the patient, the relatives and the
// doctors are at every moment of the rescue and of the hand-over, where the stretcher is and what every hand holds.
// Everything is in the moored boat's frame (metres, x to the bow, y to port, z up from the water): the quay is on the
// side [side] (+1 port, -1 starboard). The render side (render/AmbulanceArt) only draws what this says.
//
// The stretcher is carried by its two ends: you at the head (local -x), the paramedic at the feet (local +x). Both walk
// from the rails in the cabin through the stern doors and over the side gate, straight out on the quay, each on a guide
// line of their own (found by search so that a 2 m stretcher turns the corner without touching the doorway); the paramedic
// is always at exactly the stretcher's length from you, so it never stretches and the hands never slip.
package com.blazebaal.venice.core

import kotlin.math.*

/** the player's ambulance, the numbers shared by the model (tools/blender/jobs/ambulance.py), the people and the tests */
object AmbBoat {
    const val SOLE = 0.36f                       // the cabin's, the aft deck's and the cockpit's floor
    const val AFT = -2.90f; const val FWD = 0.10f     // the cabin's end walls
    const val HALF_CABIN = 1.08f
    const val DOOR = 0.56f                       // half the stern doorway; each leaf is this wide
    const val RAIL_Y = 0.20f                     // the stretcher's rails along the cabin
    const val LOCK_X = -1.35f                    // the stretcher's middle, locked
    const val LOCK_Z = SOLE + 0.60f              // the height of its handles there
    const val WALK_Y = -0.42f                    // the way past it
    const val GATE_X = -4.25f                    // the middle of the side gates in the stern bulwark
    const val GATE_HALF = 0.62f
    const val WAY_X = -4.43f                     // where the stretcher crosses the gate and stands on the quay: well aft, to turn in
    const val STEP_Y = 1.02f; const val STEP_Z = 0.74f
    const val HALF_BEAM = 1.30f
    const val HALF_LEN = 4.90f
    val SEAT_CREW = floatArrayOf(-1.95f, -0.80f, SOLE + 0.46f)      // the attendant's folding seat, facing the stretcher
    val SEAT_EXTRA = floatArrayOf(-0.62f, -0.80f, SOLE + 0.46f)     // the nurse's / the doctor's (medical ladder)
    val HELM_STAND = floatArrayOf(1.34f, -0.32f)
    val HELM_SEAT = floatArrayOf(0.96f, -0.42f, SOLE + 0.60f)

    // the stretcher: from its middle to the grips, half its width there, and where a carrier stands
    const val GRIP_X = 1.12f; const val GRIP_Y = 0.24f; const val CARRIER_X = 1.24f
    const val CARRY_Z = 0.76f                    // the handles over the feet of someone carrying
    const val GROUND_Z = 0.20f                   // and when it stands on its own feet
    const val BED_Z = 0.09f                      // the mattress over the handles
}

/** a way on foot, corners rounded off, measured along its length */
class WalkPath(pts: List<FloatArray>, rounds: Int = 3) {
    private val p: List<FloatArray>; private val s: FloatArray
    val length: Float get() = s.last()
    init {
        var q = pts
        repeat(rounds) {
            val n = ArrayList<FloatArray>(); n.add(q.first())
            for (i in 0 until q.size - 1) { val a = q[i]; val b = q[i + 1]
                n.add(FloatArray(3) { a[it] * 0.75f + b[it] * 0.25f }); n.add(FloatArray(3) { a[it] * 0.25f + b[it] * 0.75f }) }
            n.add(q.last()); q = n
        }
        p = q; s = FloatArray(q.size)
        for (i in 1 until q.size) s[i] = s[i - 1] + hypot(q[i][0] - q[i - 1][0], q[i][1] - q[i - 1][1])
    }
    /** x, y, z and the direction (rad) at [d] metres */
    fun at(d: Float, out: FloatArray) {
        val u = d.coerceIn(0f, length); var i = 1; while (i < p.size - 1 && s[i] < u) i++
        val a = p[i - 1]; val b = p[i]; val f = ((u - s[i - 1]) / max(1e-5f, s[i] - s[i - 1])).coerceIn(0f, 1f)
        for (k in 0..2) out[k] = a[k] + (b[k] - a[k]) * f
        out[3] = atan2(b[1] - a[1], b[0] - a[0])
    }
}

/** one person of the scene this frame */
class AmbPerson {
    val act = Act()
    /** false: nowhere to be seen (not needed yet, gone, inside a wall) */
    var shown = false
    /** 1 the person rides the boat .. 0 stands on the quay (the frame it is drawn in is eased between the two) */
    var aboard = 1f
    private val gl = Array(2) { Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.016f, Grip.Kind.WRAP) }
    private val gh = Array(2) { Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.03f, Grip.Kind.HOOK) }
    private val gf = Array(2) { Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.02f, Grip.Kind.FLAT) }
    internal var steps: ((Float, Float) -> Float)? = null
    fun free() { act.left = null; act.right = null }
    private fun hand(kind: Grip.Kind, left: Boolean) = (when (kind) { Grip.Kind.WRAP, Grip.Kind.PINCH -> gl; Grip.Kind.HOOK -> gh; else -> gf })[if (left) 0 else 1]
    /** a hand on (x, y, z), reached from this person's side: fingers across what is held, the back of the hand outwards */
    fun hold(left: Boolean, kind: Grip.Kind, x: Float, y: Float, z: Float, ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float) {
        val g = hand(kind, left); g.p[0] = x; g.p[1] = y; g.p[2] = z
        val al = sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(1e-5f); g.axis[0] = ax / al; g.axis[1] = ay / al; g.axis[2] = az / al
        val bl = sqrt(bx * bx + by * by + bz * bz).coerceAtLeast(1e-5f); g.back[0] = bx / bl; g.back[1] = by / bl; g.back[2] = bz / bl
        if (left) act.left = g else act.right = g
    }
}

/** [berthE]: from the boat's middle line to the edge people can stand on; [quayZ] its height; [sitting]: the patient sits
 *  on a chair instead of lying; [extra]: a nurse or a doctor rides along */
class AmbulanceScene(val rescue: Boolean, val side: Float, val berthE: Float, val quayZ: Float, val sitting: Boolean, val relatives: Int, val extra: Boolean, /** the heart has stopped: heart massage before the lift */ val cpr: Boolean = false) {
    companion object {
        const val PATIENT_DX = 0.74f             // the patient lies this far towards the bow from the stretcher's line
        const val SLOW = 1.1f; /** heart massage: pushes a second (110 a minute) */ const val PUSH = 1.83f; const val BESIDE = 0.55f; const val LIFT = 0.8f; const val CARRY_V = 1.15f; const val WALK_V = 1.45f
        /** how deep the quay has to be behind its edge for the stretcher and its two carriers */
        const val DEPTH = 0.42f + 2f * AmbBoat.CARRIER_X + 0.35f
        /** the cabin's ceiling and its two doorways, the canvas over the helm (the hull's mesh) */
        private val CEILING: (Float, Float) -> Float = { x, y -> if (abs(y) > 1.15f || x < AmbBoat.AFT - 0.05f) 9f else if (x < AmbBoat.FWD + 0.05f) (if (x > AmbBoat.FWD - 0.10f || x < AmbBoat.AFT + 0.05f) 2.05f else 2.11f) else if (x < 1.1f) 2.17f else if (x < 1.9f) 2.17f - (x - 1.1f) * 0.42f else 9f }
        private fun sm(u: Float): Float { val x = u.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }
        private fun ramp(t: Float, a: Float, b: Float) = sm((t - a) / max(1e-3f, b - a))
        /** distance covered after [t] seconds of a walk of [l] metres at [v], starting and stopping gently */
        fun gone(t: Float, l: Float, v: Float): Float { val d = time(l, v); val u = (t / d).coerceIn(0f, 1f); val r = (0.45f / d).coerceAtMost(0.5f)
            val q = when { u < r -> u * u / (2 * r); u > 1 - r -> 1 - r - (1 - u) * (1 - u) / (2 * r); else -> u - r / 2 }; return l * q / (1 - r) }
        fun time(l: Float, v: Float) = max(0.3f, l / v + 0.45f)
    }
    /** the height of this patient's breastbone over the ground they lie on (render: Actor.chestUp) */
    var chest = 0.24f
    val me = AmbPerson(); val para = AmbPerson(); val patient = AmbPerson(); val nurse = AmbPerson()
    val kin = Array(2) { AmbPerson() }; val doc = Array(2) { AmbPerson() }
    val all: List<AmbPerson> = listOf(me, para, patient, nurse) + kin + doc
    /** the stretcher: its middle, the way its foot end points, its slope (foot end up +), 1 aboard .. 0 ashore */
    val bed = FloatArray(3); var bedYaw = 0f; var bedPitch = 0f; var bedAboard = 1f; var bedShown = true
    /** the patient lies on it (render tilts them with it, the belts go over them) */
    var patientOnBed = false; private set
    /** how far the stern doors are open (0..1) */
    var doors = 0f
    /** you are away from the helm: the scene draws you, not the driver */
    var meAway = false

    private val gx = AmbBoat.WAY_X
    private val out0 = berthE + 0.42f            // where the paramedic's feet stop on the quay
    private val outC = out0 + AmbBoat.CARRIER_X; private val outM = outC + AmbBoat.CARRIER_X
    private val out0Q = floatArrayOf(gx, side * outM, quayZ)
    /** your way with the stretcher, from the rails to the quay ... */
    private val carry = WalkPath(listOf(floatArrayOf(AmbBoat.LOCK_X - AmbBoat.CARRIER_X, AmbBoat.RAIL_Y, AmbBoat.SOLE), floatArrayOf(-2.79f, AmbBoat.RAIL_Y, AmbBoat.SOLE),
        floatArrayOf(if (side > 0f) -3.10f else -3.73f, if (side > 0f) -0.15f else -0.25f, AmbBoat.SOLE), floatArrayOf(-4.36f, side * 0.05f, AmbBoat.SOLE),
        floatArrayOf(-4.42f, side * AmbBoat.STEP_Y, AmbBoat.STEP_Z), floatArrayOf(gx, side * (berthE + 0.2f), quayZ), out0Q))
    /** ... and the paramedic's: a swing away from the quay's side in the cabin, for the corner of the doorway */
    private val trail = WalkPath(listOf(floatArrayOf(AmbBoat.LOCK_X + AmbBoat.CARRIER_X, AmbBoat.RAIL_Y, AmbBoat.SOLE), floatArrayOf(-1.2f, AmbBoat.RAIL_Y, AmbBoat.SOLE),
        floatArrayOf(-2.05f, if (side > 0f) -0.40f else 0.20f, AmbBoat.SOLE), floatArrayOf(-2.95f, if (side > 0f) -0.20f else 0.34f, AmbBoat.SOLE), floatArrayOf(-3.6f, side * (if (side > 0f) 0.10f else 0.03f), AmbBoat.SOLE),
        floatArrayOf(gx + 0.03f, side * AmbBoat.STEP_Y, AmbBoat.STEP_Z), floatArrayOf(gx, side * (berthE + 0.2f), quayZ), out0Q))
    private val len = 2f * AmbBoat.CARRIER_X
    private val sLock = 0f
    private val sOut = carry.length
    /** how far along [trail] the paramedic is for you at i / N of [carry] */
    private val behind = FloatArray(241).also { tb -> val p = FloatArray(4); val q = FloatArray(4); var d = 0f
        for (i in tb.indices) { carry.at(sOut * i / 240f, p); d = max(0f, d - 0.05f)
            while (d < trail.length) { trail.at(d, q); if (hypot(q[0] - p[0], q[1] - p[1]) <= len + 0.001f) break; d += 0.004f }
            tb[i] = d } }

    /** a walk that slows down over the gate's step, so that a foot finds each level: metres "as long as they take" and back */
    private fun turned(a: Float, b: Float, k: Float): Float { var d = b - a; while (d > PI.toFloat()) d -= 2f * PI.toFloat(); while (d < -PI.toFloat()) d += 2f * PI.toFloat(); return a + d * k }
    private inner class Pace(private val len: Float, private val slow: (Float) -> Float) {
        private val c = FloatArray(301)
        init { for (i in 1..300) c[i] = c[i - 1] + len / 300f * (1f + SLOW * slow(len * (i - 0.5f) / 300f)) }
        val cost get() = c[300]
        fun of(d: Float): Float { val q = (d / len * 300f).coerceIn(0f, 300f); val i = min(299, q.toInt()); return c[i] + (c[i + 1] - c[i]) * (q - i) }
        fun at(k: Float): Float { if (k <= 0f) return 0f; if (k >= c[300]) return len; var a = 0; var b = 300; while (b - a > 1) { val m = (a + b) / 2; if (c[m] <= k) a = m else b = m }; return len / 300f * (a + (k - c[a]) / max(1e-6f, c[b] - c[a])) }
    }
    /** 1 where somebody's feet are changing level between the deck and the quay */
    private fun atStep(y: Float): Float { val o = y * side; return ramp(o, 0.20f, 0.50f) * (1f - ramp(o, berthE + 0.55f, berthE + 0.85f)) }
    private val carryPace by lazy { val p = FloatArray(4); Pace(sOut) { d -> carry.at(d, p); val m = atStep(p[1]); val i = (d / sOut * 240f).toInt().coerceIn(0, 240); trail.at(behind[i], p); max(m, atStep(p[1])) } }
    private val homePace by lazy { val p = FloatArray(4); Pace(gateToHelm.length) { d -> gateToHelm.at(d, p); atStep(p[1]) } }

    // ---- the timetable
    private val helmToBed = WalkPath(listOf(floatArrayOf(AmbBoat.HELM_STAND[0], AmbBoat.HELM_STAND[1], AmbBoat.SOLE), floatArrayOf(1.10f, 0.02f, AmbBoat.SOLE), floatArrayOf(0.62f, -0.02f, AmbBoat.SOLE), floatArrayOf(0.44f, -0.42f, AmbBoat.SOLE), floatArrayOf(0.08f, -0.45f, AmbBoat.SOLE), floatArrayOf(-0.35f, AmbBoat.WALK_Y, AmbBoat.SOLE),
        floatArrayOf(-2.30f, AmbBoat.WALK_Y, AmbBoat.SOLE), floatArrayOf(AmbBoat.LOCK_X - AmbBoat.CARRIER_X, AmbBoat.RAIL_Y, AmbBoat.SOLE)), 2)
    private val gateToHelm = WalkPath(listOf(floatArrayOf(gx, side * outM, quayZ), floatArrayOf(gx, side * (berthE + 0.2f), quayZ), floatArrayOf(-4.36f, side * AmbBoat.STEP_Y, AmbBoat.STEP_Z),
        floatArrayOf(-4.15f, side * 0.35f, AmbBoat.SOLE), floatArrayOf(-3.2f, -0.05f, AmbBoat.SOLE), floatArrayOf(-2.4f, AmbBoat.WALK_Y, AmbBoat.SOLE), floatArrayOf(-0.35f, AmbBoat.WALK_Y, AmbBoat.SOLE), floatArrayOf(0.08f, -0.45f, AmbBoat.SOLE), floatArrayOf(0.44f, -0.42f, AmbBoat.SOLE), floatArrayOf(0.62f, -0.02f, AmbBoat.SOLE), floatArrayOf(1.10f, 0.02f, AmbBoat.SOLE), floatArrayOf(AmbBoat.HELM_STAND[0], AmbBoat.HELM_STAND[1], AmbBoat.SOLE)), 2)
    private val tUp = 0.7f                                       // out of the seats
    private val tBed = tUp + time(helmToBed.length, WALK_V)      // you at the stretcher's head
    private val tDoor = tBed + 1.3f                              // the doors are open
    private val tLift1 = tDoor + LIFT
    private val tOut = tLift1 + time(carryPace.cost, CARRY_V)      // at the place on the quay
    private val tDown = tOut + LIFT                              // knelt down, the stretcher on its feet
    // the rescue: over to the patient, a look, the lift, back
    private val tRise = tDown + 0.6f; private val tSide = tRise + 2.35f; private val tC = tSide + 6f; private val tLook = if (cpr) tC + 3.1f else tSide + 1.6f; private val tHeave = tLook + 0.8f; private val tOver = tHeave + 1.1f; private val tLaid = tOver + 0.8f; private val tBack = tLaid + 1.5f
    private val tLift2 = tBack + LIFT
    private val tIn = tLift2 + time(carryPace.cost, CARRY_V)       // aboard, over the rails
    private val tLock = tIn + 0.7f                               // lowered on them, locked
    private val tShut = tLock + 1.1f
    private val meIn = helmToBed.length
    // the hand-over: the crew let go, the doctors take it and leave by the gangway
    private val tFree = tDown + 0.8f; private val tTake = tFree + 0.9f; private val tUpD = tTake + LIFT
    private val homeLen = gateToHelm.length
    private val tHome = tFree + 0.7f + time(homePace.cost, WALK_V)
    /** you are back at the helm: the scene is over, the boat may go */
    val duration = (if (rescue) tShut + time(meIn * 0.8f, WALK_V) + 2.0f else tHome) + 0.7f
    /** the doctors keep walking for a while after that */
    val tail = if (rescue) 0f else 9f
    /** when the patient changes hands: the banner's words follow */
    val step: (Float) -> String = { t -> if (rescue) when { t < tLift1 -> "Prendete la barella"; t < tDown -> "Scendete dal paziente"; cpr && t in tSide..tC -> "Il soccorritore fa il massaggio cardiaco"; t < tHeave -> "Il soccorritore visita il paziente"; t < tBack -> "Lo spostate sulla barella"
            t < tIn -> "Lo portate a bordo"; t < tShut -> "Bloccate la barella e chiudete le porte"; else -> "Torni al timone" }
        else when { t < tLift1 -> "Sbloccate la barella"; t < tDown -> "Portate il paziente sul pontile"; t < tUpD -> "Lo affidate ai medici"; else -> "Torni al timone" } }

    private val a = FloatArray(4); private val b = FloatArray(4)
    private var last = Float.NaN; private var lastTime = 0f
    /** the scene as it was [back] seconds before the moment shown last: a hurried frame is posed in small steps (core/SceneClock), and ends where it was. Nothing to do while nobody is at work */
    fun before(back: Float) { if (last.isNaN()) return; val t = last; val w = lastTime; at(max(0f, t - back), w - back); last = t; lastTime = w }

    // ------------------------------------------------------------------ helpers
    private fun put(p: AmbPerson, x: Float, y: Float, z: Float, yaw: Float) {
        val c = p.act; c.x = x; c.y = y; c.z = floor(y, z); c.yaw = yaw; c.body = Act.Body.STAND; c.bend = 0f; c.twist = 0f; c.lean = 0f; c.side = 0f; c.stance = 0.24f; c.stride = 0f; c.lookYaw = 0f; c.lookPitch = 0f; c.reach = 0.3f; c.clip = null; c.clipLegs = 0f; c.clipBack = 0f; c.clipMirror = false
        p.shown = true; p.aboard = aboardAt(y); p.free(); c.ground = p.steps ?: { _: Float, fy: Float -> val o = fy * side; if (o < 0.84f) AmbBoat.SOLE else if (o < 1.36f) AmbBoat.STEP_Z else if (o < berthE + 1.2f) quayZ else c.z }.also { p.steps = it }
        // the cabin's ceiling is low for the tall ones
        c.roof = CEILING; c.narrow = 0f; if (x in AmbBoat.AFT - 0.4f..AmbBoat.FWD + 0.5f && abs(y) < AmbBoat.HALF_CABIN) { c.narrow = 1f; c.lookPitch = -0.1f }
    }
    /** what the feet are on: the boat's floor, its step, the quay; the ways' own heights are smooth, for the stretcher */
    private fun floor(y: Float, z: Float): Float { val o = y * side; return if (o < 0.84f) (if (o > -1.1f && z < AmbBoat.STEP_Z + 0.02f) AmbBoat.SOLE else z) else if (o < 1.28f) AmbBoat.STEP_Z else if (o < berthE + 1.2f && z < quayZ + 0.01f) quayZ else z }
    private fun aboardAt(y: Float) = 1f - ramp(y * side, AmbBoat.STEP_Y - 0.1f, berthE + 0.15f)
    private fun sit(p: AmbPerson, s: FloatArray, yaw: Float) { put(p, s[0], s[1], s[2], yaw); p.act.z = s[2]; p.act.seat = s[2] - AmbBoat.SOLE; p.act.body = Act.Body.SIT; p.act.bend = 0f; p.act.lookPitch = -0.15f }
    private fun follow(p: AmbPerson, w: WalkPath, d: Float, back: Boolean = false) { w.at(d, a); put(p, a[0], a[1], a[2], if (back) a[3] + PI.toFloat() else a[3]) }

    /** both hands on the stretcher's handles at its end [end] (+1 foot, -1 head) */
    private fun grips(p: AmbPerson, end: Float) {
        val c = cos(bedYaw); val s = sin(bedYaw); val cp = cos(bedPitch); val sp = sin(bedPitch); val yaw = p.act.yaw
        for (q in 0..1) {
            val ly = (if (q == 0) 1f else -1f) * AmbBoat.GRIP_Y; val lx = end * AmbBoat.GRIP_X
            val x = bed[0] + c * lx * cp - s * ly; val y = bed[1] + s * lx * cp + c * ly; val z = bed[2] + lx * sp
            // which hand: the one on that side of the body
            val left = -sin(yaw) * (x - p.act.x) + cos(yaw) * (y - p.act.y) > 0f
            val o = if (left) 1f else -1f
            p.hold(left, Grip.Kind.WRAP, x, y, z, cos(yaw) * cp, sin(yaw) * cp, 0f, -sin(yaw) * o, cos(yaw) * o, 0.15f)
        }
    }

    /** the stretcher carried between you at [s] metres along the way and the paramedic at its other end; [k] 0 at rest on
     *  the rails or on its feet .. 1 in your hands; [out]: walking away from the cabin */
    private fun carried(s: Float, k: Float, rest: Float, out: Boolean, kneel: Boolean, first: AmbPerson, second: AmbPerson) {
        carry.at(s, a)
        val q = (s / sOut * 240f).coerceIn(0f, 240f); val i = min(239, q.toInt()); trail.at(behind[i] + (behind[i + 1] - behind[i]) * (q - i), b)
        val hz = rest + (a[2] + AmbBoat.CARRY_Z - rest) * k; val fz = rest + (b[2] + AmbBoat.CARRY_Z - rest) * k
        bed[0] = (a[0] + b[0]) / 2; bed[1] = (a[1] + b[1]) / 2; bed[2] = (hz + fz) / 2
        bedYaw = atan2(b[1] - a[1], b[0] - a[0]); bedPitch = asin(((fz - hz) / (2f * AmbBoat.GRIP_X)).coerceIn(-0.5f, 0.5f))
        bedAboard = (aboardAt(a[1]) + aboardAt(b[1])) / 2f
        // both face the way they go; near the rails the paramedic walks beside them, one hand on the handle
        val face = if (out) bedYaw + PI.toFloat() else bedYaw
        put(first, a[0], a[1], a[2], face)
        val beside = ramp(b[0], -2.75f, -2.25f)
        put(second, b[0], b[1] + (AmbBoat.WALK_Y - b[1]) * beside, b[2], face)
        val low = 1f - k
        for (p in arrayOf(first, second)) { if (kneel && low > 0.05f) p.act.body = Act.Body.KNEEL; if (!kneel) p.act.bend = max(p.act.bend, 0.28f * low) else p.act.bend = 0.85f * low; p.act.stride = 0.12f * low; p.act.lookPitch = -0.25f - 0.3f * low }
        grips(first, -1f)
        if (beside > 0.5f && second.act.y < b[1] - 0.12f) nearOnly(second) else grips(second, 1f)
    }
    /** beside the rails only the near handle is in reach: that hand holds it, the other one is free */
    private fun nearOnly(p: AmbPerson) {
        val y = bed[1] + sin(bedYaw) * AmbBoat.GRIP_X - cos(bedYaw) * AmbBoat.GRIP_Y; val x = bed[0] + cos(bedYaw) * AmbBoat.GRIP_X + sin(bedYaw) * AmbBoat.GRIP_Y; val yaw = p.act.yaw; p.free()
        val left = cos(yaw) * (y - p.act.y) > 0f; val o = if (left) 1f else -1f
        p.hold(left, Grip.Kind.WRAP, x, y, bed[2], cos(yaw), sin(yaw), 0f, -sin(yaw) * o, cos(yaw) * o, 0.4f)
    }
    private fun bedLocked() { bed[0] = AmbBoat.LOCK_X; bed[1] = AmbBoat.RAIL_Y; bed[2] = AmbBoat.LOCK_Z; bedYaw = 0f; bedPitch = 0f; bedAboard = 1f }

    /** lying down: [Act.x], y the hips' middle, yaw from the head to the feet, z what the back rests on */
    private fun lie(x: Float, y: Float, z: Float, yaw: Float) { put(patient, x, y, z, yaw); patient.act.z = z; patientOnBed = false; patient.act.body = Act.Body.LIE; patient.act.bend = 0f; patient.act.lookPitch = 0.1f }
    private fun onBed() { val c = cos(bedPitch); lie(bed[0], bed[1], bed[2] + AmbBoat.BED_Z, bedYaw); patientOnBed = true; patient.aboard = bedAboard; if (c < 0f) patient.shown = false }
    /** where the patient waits: lying with the feet to the water, or on a chair looking at it */
    val chair: FloatArray get() = floatArrayOf(gx + PATIENT_DX, side * outC, quayZ, -side * PI.toFloat() / 2f)

    private fun relativesAt(t: Float, time: Float) {
        for ((i, p) in kin.withIndex()) {
            if (!rescue || i >= relatives) { p.shown = false; continue }
            val x = gx + PATIENT_DX + (if (i == 0) 1.30f else 1.62f); val y = side * (outC + (if (i == 0) -0.35f else 0.75f)); val sx = gx + PATIENT_DX; val sy = side * outC
            put(p, x, y, quayZ, atan2(sy - y, sx - x)); val c = p.act
            if (t < 0f) {
                // calling the boat over: turned to the water, an arm up and waving
                c.yaw = -side * PI.toFloat() / 2f + 0.25f * sin(time * 0.7f + i); val w = 0.22f * sin(time * 5.2f + i * 2f); val right = i == 0; val o = if (right) -1f else 1f
                val fx = cos(c.yaw); val fy = sin(c.yaw); val lx = -fy * o; val ly = fx * o
                p.hold(!right, Grip.Kind.FLAT, x + fx * 0.22f + lx * (0.28f + w), y + fy * 0.22f + ly * (0.28f + w), quayZ + 1.86f, 0f, 0f, 1f, -fx, -fy, 0f)
                if (i == 0) c.lookPitch = 0.05f
            } else if (t < tLook) {
                // pointing at the patient, the other hand at the chest
                val d = hypot(sx - x, sy - y); val nx = (sx - x) / d; val ny = (sy - y) / d; val bob = 0.05f * sin(time * 3.1f + i)
                p.hold(false, Grip.Kind.FLAT, x + nx * 0.48f, y + ny * 0.48f, quayZ + 1.12f + bob, nx, ny, -0.3f, 0f, 0f, 1f); c.lookPitch = -0.35f; c.bend = 0.12f
                p.hold(true, Grip.Kind.FLAT, x + nx * 0.17f - ny * 0.03f, y + ny * 0.17f + nx * 0.03f, quayZ + 1.28f, ny, -nx, 0.2f, nx, ny, 0f)
            } else {
                // following them with the eyes, hands together
                val yaw = atan2(bed[1] - y, bed[0] - x); c.yaw = yaw; c.lookPitch = -0.1f; val nx = cos(yaw); val ny = sin(yaw)
                for (l in 0..1) { val o = if (l == 0) 1f else -1f; p.hold(l == 0, Grip.Kind.FLAT, x + nx * 0.24f - ny * 0.03f * o, y + ny * 0.24f + nx * 0.03f * o, quayZ + 1.10f, ny * -o, nx * o, 0.6f, -ny * o, nx * o, 0f) }
            }
        }
    }

    /** a recorded movement for [p] (core/Mocap): [t] seconds into it, [legs] and [back] how much of it */
    private fun play(p: AmbPerson, name: String, t: Float, legs: Float, back: Float, mirror: Boolean = false) { val c = Mocap.clip(name) ?: return; if (legs <= 0f && back <= 0f) return; val a = p.act; a.clip = c; a.clipT = t; a.clipLegs = legs; a.clipBack = back; a.clipMirror = mirror }
    /** down on a knee from [at] on, up again from [up] on; the back and the arms are the recording's until [busy] */
    private fun kneels(p: AmbPerson, t: Float, at: Float, busy: Float, up: Float, mirror: Boolean = false) {
        if (t < at || t > up + 1.5f) return
        // (once down, the hands have to reach: from there on the pose is the reaching one again)
        val w = ramp(t, at, at + 0.45f) * (if (busy > up) 1f else 1f - ramp(t, at + 0.8f, at + 1.25f))
        if (t < up) { p.act.body = Act.Body.KNEEL; p.act.reach = 0.65f; play(p, "kneel", (t - at) * 1.4f, w, w * (1f - ramp(t, busy - 0.3f, busy + 0.5f)), mirror) }
        else if (up < tLook) play(p, "rise", (t - up) * 1.15f, (1f - ramp(t, up + 0.8f, up + 1.4f)) * (if (busy > up) 1f else ramp(t, up, up + 0.35f)), if (busy > up) 1f - ramp(t, up, up + 0.8f) else 0f, mirror)   // (straight out of another recording: no gap)
    }

    private fun crewSeats() {
        sit(para, AmbBoat.SEAT_CREW, PI.toFloat() / 2f); para.act.bend = 0.12f
        if (extra) { sit(nurse, AmbBoat.SEAT_EXTRA, PI.toFloat() / 2f + 0.35f) } else nurse.shown = false
    }

    /** under way: the crew in their seats, the patient aboard or not; the paramedic keeps a hand on the stretcher */
    fun underWay(loaded: Boolean, stress: Float, time: Float) {
        last = Float.NaN
        patientOnBed = false; bedLocked(); bedShown = true; doors = 0f; meAway = false; me.shown = false; crewSeats()
        if (rescue) { for (d in doc) d.shown = false; relativesAt(duration, time) } else doctors(-1f, time)
        if (loaded) {
            onBed(); val c = para.act; c.lookYaw = -0.35f + 0.2f * sin(time * 0.4f); c.lookPitch = -0.4f; c.bend = 0.18f + 0.12f * stress
            // the wrist, for the pulse; the other hand steadies the stretcher when it gets rough
            para.hold(true, Grip.Kind.PINCH, AmbBoat.LOCK_X - 0.22f, AmbBoat.RAIL_Y - 0.26f, AmbBoat.LOCK_Z + 0.16f, 1f, 0f, 0f, 0f, 0f, 1f)
            if (stress > 0.25f) para.hold(false, Grip.Kind.WRAP, AmbBoat.LOCK_X + 0.05f, AmbBoat.RAIL_Y - 0.29f, AmbBoat.LOCK_Z + 0.13f, 1f, 0f, 0f, 0f, -0.6f, 0.8f)
        } else patient.shown = false
    }

    /** the people ashore while the boat is still coming: the patient and the relatives calling (or the doctors waiting) */
    fun waiting(time: Float) {
        last = Float.NaN
        patientOnBed = false; bedLocked(); bedShown = true; doors = 0f; meAway = false; me.shown = false; crewSeats()
        if (!rescue) onBed()
        if (rescue) { patientWaits(); relativesAt(-1f, time) } else doctors(-1f, time)
    }
    private fun patientWaits() {
        val q = chair
        if (sitting) { put(patient, q[0], q[1], quayZ + 0.45f, q[3]); patient.act.z = quayZ + 0.45f; patientOnBed = false; patient.act.body = Act.Body.SIT; patient.act.seat = 0.45f; patient.act.bend = 0.3f; patient.act.lookPitch = -0.35f
            val fx = cos(q[3]); val fy = sin(q[3]); patient.hold(false, Grip.Kind.FLAT, q[0] + fx * 0.24f, q[1] + fy * 0.24f, quayZ + 0.92f, -fy, fx, 0f, fx, fy, 0.2f) }
        else lie(q[0], q[1], quayZ + 0.02f, q[3])
        patient.aboard = 0f
    }

    private fun doctors(t: Float, time: Float) {
        for (i in 0..1) {
            val p = doc[i]
            if (rescue) { p.shown = false; continue }
            val px = gx + 0.95f; val py = side * (outC + (if (i == 0) 0.85f else -0.55f))
            if (t < tFree) { put(p, px, py, quayZ, if (t < 0f) -side * PI.toFloat() / 2f + 0.15f * sin(time * 0.5f + i) else atan2(bed[1] - py, bed[0] - px)); continue }
            val ex = gx; val ey = side * (if (i == 0) outM else out0)
            if (t < tTake) { val k = ramp(t, tFree, tTake); put(p, px + (ex - px) * k, py + (ey - py) * k, quayZ, if (k < 0.8f) atan2(ey - py, ex - px) else side * PI.toFloat() / 2f) }
        }
        if (rescue || t < tTake) return
        // the lift, then straight off over the gangway (render: the ground's height under them)
        val k = ramp(t, tTake, tUpD); val go = if (t < tUpD) 0f else gone(t - tUpD, 13f, CARRY_V)
        val h = floatArrayOf(gx, side * (outM + go)); val f = floatArrayOf(gx, side * (out0 + go)); val up = quayZ + 0.40f * ramp(go, 1.2f, 6.5f); val upF = quayZ + 0.40f * ramp(go - len, 1.2f, 6.5f)
        put(doc[0], h[0], h[1], up, side * PI.toFloat() / 2f); put(doc[1], f[0], f[1], upF, side * PI.toFloat() / 2f)
        val hz = up + AmbBoat.GROUND_Z + (AmbBoat.CARRY_Z - AmbBoat.GROUND_Z) * k; val fz = upF + AmbBoat.GROUND_Z + (AmbBoat.CARRY_Z - AmbBoat.GROUND_Z) * k
        bed[0] = gx; bed[1] = (h[1] + f[1]) / 2; bed[2] = (hz + fz) / 2; bedYaw = -side * PI.toFloat() / 2f; bedPitch = asin((fz - hz) / (2 * AmbBoat.GRIP_X)); bedAboard = 0f
        for (d in doc) { if (k < 0.95f) { d.act.body = Act.Body.KNEEL; d.act.bend = 0.35f * (1 - k) } }
        grips(doc[0], -1f); grips(doc[1], 1f)
        if (go > 12.5f) { bedShown = false; for (d in doc) d.shown = false; patient.shown = false }
    }

    /** the whole scene at [t] seconds (0..[duration], the doctors to duration + [tail]); [time] runs the small gestures */
    fun at(t: Float, time: Float) {
        bedShown = true; patientOnBed = false; meAway = t < duration - 0.35f && t > 0.35f; last = t; lastTime = time
        crewSeats(); bedLocked()
        // whoever rides along stands up by the front wall while the stretcher goes past the seat, out and in again
        if (extra) { val last = if (rescue) tLock else tFree; val k = ramp(t, tBed - 0.8f, tBed + 0.3f) * (1f - ramp(t, last + 0.2f, last + 1.2f)); val s = AmbBoat.SEAT_EXTRA; if (k > 0.05f) { put(nurse, s[0] + 0.42f * k, s[1] + 0.30f * k * (1f - k) * 4f * 0.6f + 0.02f * k, AmbBoat.SOLE, PI.toFloat() / 2f + 0.35f + 0.7f * k); nurse.act.lookYaw = 0.2f; nurse.act.lookPitch = -0.2f } }
        doors = if (rescue) ramp(t, tBed, tDoor) * (1f - ramp(t, tLock + 0.15f, tShut)) else ramp(t, tBed, tDoor) * (1f - ramp(t, tHome - time(homeLen * 0.55f, WALK_V), tHome - time(homeLen * 0.55f, WALK_V) + 0.9f))
        // ---- out of the seats, to the stretcher's two ends
        val pStand = floatArrayOf(AmbBoat.LOCK_X + AmbBoat.CARRIER_X, AmbBoat.WALK_Y)
        when {
            t < tUp -> { sit(me, AmbBoat.HELM_SEAT, 0f); if (t > 0.35f) put(me, AmbBoat.HELM_STAND[0], AmbBoat.HELM_STAND[1], AmbBoat.SOLE, PI.toFloat()) }
            t < tDoor -> {
                follow(me, helmToBed, gone(t - tUp, helmToBed.length, WALK_V))
                if (t > tBed) { me.act.yaw = PI.toFloat(); for (l in 0..1) { val o = if (l == 0) -1f else 1f; me.hold(l == 0, Grip.Kind.FLAT, me.act.x - 0.42f, 0.10f + o * 0.20f, AmbBoat.SOLE + 1.1f, 0f, 0f, 1f, 1f, 0f, 0f) } }
                // the paramedic lets you by first
                val k = ramp(t, tBed - 0.2f, tDoor); if (k > 0f) { put(para, AmbBoat.SEAT_CREW[0] + (pStand[0] - AmbBoat.SEAT_CREW[0]) * k, -0.55f + (pStand[1] + 0.55f) * k, AmbBoat.SOLE, if (k < 0.85f) 0.05f else PI.toFloat()) }
            }
            t < tLift1 -> carried(sLock, ramp(t, tDoor, tLift1), AmbBoat.LOCK_Z, true, false, me, para)
            t < tOut -> carried(carryPace.at(gone(t - tLift1, carryPace.cost, CARRY_V)), 1f, AmbBoat.LOCK_Z, true, false, me, para)
            else -> {}
        }
        if (!rescue) {
            if (t in tOut..tFree) carried(sOut, 1f - ramp(t, tOut, tDown), quayZ + AmbBoat.GROUND_Z, true, true, me, para)
            if (t >= tDown) {
                carried(sOut, 0f, quayZ + AmbBoat.GROUND_Z, true, false, me, para); bedAboard = 0f
                // a step aside, the stretcher is the doctors'; then home
                val k = ramp(t, tDown + 0.35f, tFree + 0.45f); val d0 = tFree + 0.7f
                put(me, gx - 0.55f * k, side * outM, quayZ, turned(side * PI.toFloat() / 2f, -side * PI.toFloat() / 2f + 0.6f, k)); put(para, gx - 0.55f * ramp(t, tDown, tFree), side * out0, quayZ, side * PI.toFloat() / 2f)
                if (t > d0) { val s = homePace.at(gone(t - d0, homePace.cost, WALK_V)); follow(me, gateToHelm, s); if (s < 2.6f) me.act.x -= 0.55f * (1f - s / 2.6f) }
                val dp = d0 - 0.5f; val lp = homeLen - 3.55f
                if (t > dp) { val c0 = homePace.of(2f * AmbBoat.CARRIER_X); val s = homePace.at(c0 + gone(t - dp, homePace.of(lp) - c0, WALK_V)); follow(para, gateToHelm, s); para.act.x -= 0.55f * (1f - ((s - 2.48f) / 0.5f).coerceIn(0f, 1f)); if (s > lp - 0.05f) sit(para, AmbBoat.SEAT_CREW, PI.toFloat() / 2f) }
                if (t > duration - 0.35f) sit(me, AmbBoat.HELM_SEAT, 0f)
            }
            doctors(t, time); for (k in kin) k.shown = false
            if (patientOn(t)) onBed()
            return
        }
        // ---- the rescue
        val q = chair
        if (t >= tOut) {
            for (d in doc) d.shown = false
            when {
                t < tDown -> carried(sOut, 1f - ramp(t, tOut, tDown), quayZ + AmbBoat.GROUND_Z, true, true, me, para)
                t < tBack -> {
                    carried(sOut, 0f, quayZ + AmbBoat.GROUND_Z, true, false, me, para); bedAboard = 0f
                    // round to the patient's head and feet; down; the look; the lift; a step sideways; down on the stretcher
                    // both on the patient's far side, one at the shoulders, one at the knees: nobody stands where the patient is
                    val over = ramp(t, tRise, tSide) - ramp(t, tHeave, tOver); val x = gx + (q[0] - gx) * over
                    val go = ((t - tRise) / (tSide - tRise)).coerceIn(0f, 1f); val back = ((t - tLaid) / (tBack - tLaid)).coerceIn(0f, 1f)
                    // round its ends: out sideways first, then in; and the other way about
                    val out = if (t < tSide) sm(go / 0.62f) else 1f - sm((back - 0.38f) / 0.62f); val near = if (t < tSide) sm((go - 0.45f) / 0.55f) else 1f - sm(back / 0.55f)
                    val sx = if (t < tSide) gx + (q[0] + BESIDE - gx) * out else gx + (x + BESIDE - gx) * out
                    val mo = outM + (outC + 0.36f - outM) * near; val po = out0 + (outC - 0.40f - out0) * near
                    // (on their knees a little further off: the front foot needs its room)
                    val kn = 0.16f * (ramp(t, tSide - 0.5f, tSide) - ramp(t, tLook, tHeave)); put(me, sx + kn, side * mo, quayZ, 0f); put(para, sx + kn, side * po, quayZ, 0f)
                    // on the way they look where they go, there at the patient
                    /* (up off the knee before anything else, and still the way he carried) */ me.act.yaw = turned((if (t < tSide) side else -side) * PI.toFloat() / 2f, PI.toFloat(), near); para.act.yaw = turned(side * PI.toFloat() / 2f, PI.toFloat(), near)
                    val up = ramp(t, tLook, tHeave) - ramp(t, tOver, tLaid); val flip = side < 0f
                    if (cpr && t < tLook) {
                        // the paramedic at the chest, you at the head; then over to where the lift starts
                        val k = ramp(t, tC + 0.6f, tC + 1.9f); val hx = q[0] + 0.02f; val hy = outC + 1.18f; val px = q[0] + 0.55f; val py = outC + 0.41f; val lx = q[0] + BESIDE + 0.16f
                        if (t < tSide) { val g = ramp(t, tRise, tSide - 0.35f); put(me, gx + (hx - gx) * g, side * (outM + (hy - outM) * g), quayZ, turned(side * PI.toFloat() / 2f, -side * PI.toFloat() / 2f, ramp(t, tRise - 0.1f, tRise + 1.1f))); para.act.x = gx + (px - gx) * out; para.act.y = side * (out0 + (py - out0) * near) }
                        else {
                            put(para, px + (lx - px) * k, side * (py + (outC - 0.40f - py) * k), quayZ, PI.toFloat())
                            val c1 = ramp(t, tC + 0.6f, tC + 1.5f); val c2 = ramp(t, tC + 1.0f, tC + 1.9f)
                            put(me, hx + (lx - hx) * c1, side * (hy + (outC + 0.36f - hy) * c2), quayZ, turned(-side * PI.toFloat() / 2f, PI.toFloat(), k))
                        }
                    }
                    val down = (t in tSide - 0.2f..tHeave - 0.25f) || (t in tOver + 0.2f..tLaid + 0.15f)
                    for (p in arrayOf(me, para)) { if (down && !(cpr && t < tLook)) p.act.body = Act.Body.KNEEL; p.act.bend = 0.45f * near; p.act.lookPitch = -0.6f * near }
                    if (cpr && t < tLook) {
                        kneels(me, t, tSide - 0.35f, tSide + 0.6f, tC); kneels(para, t, tSide - 0.35f, 99f, tC, flip)
                        if (t in tSide + 0.75f..tC) { val w = 1f; play(para, "cpr", (t - tSide) * PUSH * 22f / 30f, w, w, flip)
                            // the hands on the breastbone, one over the other, pushing down with the recording's body
                            val dn = 0.024f * (0.5f - 0.5f * cos(2f * PI.toFloat() * PUSH * (t - tSide))) * ramp(t, tSide + 1.3f, tSide + 1.6f)
                            if (t < tC - 0.2f) for (l in 0..1) para.hold(l == 0, Grip.Kind.FLAT, q[0] + 0.03f, side * (outC + 0.35f), quayZ + 0.02f + chest + (if (l == 0) 0.064f else 0.019f) - dn, if (l == 0) 0.35f else -0.35f, if (l == 0) 1f else -1f, 0f, 0f, 0f, 1f) }
                        for (p in arrayOf(me, para)) { p.act.bend = 0.45f * (if (t < tC) ramp(t, tSide, tSide + 0.7f) * (1f - ramp(t, tC - 0.4f, tC + 0.6f)) else ramp(t, tC + 1.8f, tLook)); if (t in tC + 1.1f..tC + 1.75f) p.act.lookPitch = -0.3f }
                    }
                    for (p in arrayOf(me, para)) kneels(p, t, if (cpr) tC + 1.75f else tSide - 0.5f, if (cpr) tLook - 0.2f else tSide, tLook, flip)
                    val pz = q[2] + (if (sitting) 0.42f else 0.02f)
                    val zt = pz + (quayZ + AmbBoat.GROUND_Z + AmbBoat.BED_Z - pz) * ramp(t, tOver, tLaid) + (if (sitting) 0.24f else 0.60f) * up
                    if (t < tLook) patientWaits()
                    else if (sitting && t < tLook + 0.35f) { patientWaits(); patient.act.z = quayZ + 0.45f + 0.2f * up }
                    else { lie(x, side * outC, zt, q[3]); patient.aboard = 0f }
                    if (cpr && t in tSide + 0.5f..tC - 0.1f) for (l in 0..1) {
                        // the head between both hands, tilted back: the airway stays open
                        val o = (if (l == 0) 1f else -1f) * side; me.hold(l == 0, Grip.Kind.FLAT, q[0] + o * 0.105f, side * (outC + 0.74f), quayZ + 0.13f, 0f, 0f, 1f, o, 0f, 0.1f)
                    } else if (!cpr && t in tSide..tLook - 0.2f) {
                        // the pulse at the near wrist, a hand on the hip; you hold the head and the shoulder still
                        val w = if (side > 0f) false else true
                        para.hold(!w, Grip.Kind.PINCH, x + 0.24f, side * (outC - 0.10f), zt + 0.16f, 0f, 1f, 0f, 0f, 0f, 1f); para.hold(w, Grip.Kind.FLAT, x + 0.10f, side * (outC - 0.42f), zt + 0.18f, -1f, 0f, 0f, 0f, 0f, 1f)
                        me.hold(!w, Grip.Kind.FLAT, x + 0.12f, side * (outC + 0.62f), zt + (if (sitting) 0.62f else 0.16f), -1f, 0f, 0f, 0f, 0f, 1f); me.hold(w, Grip.Kind.FLAT, x + 0.16f, side * (outC + 0.32f), zt + (if (sitting) 0.45f else 0.20f), -1f, 0f, 0f, 0f, 0f, 1f)
                    } else if (t in tLook - 0.2f..tLaid) for (l in 0..1) {
                        // both arms under: neck and back, hips and knees
                        val o = if (l == 0) -1f else 1f
                        me.hold(l == 0, Grip.Kind.HOOK, x + 0.06f, side * (outC + 0.36f) + o * 0.17f, zt + 0.02f, -1f, 0f, 0f, 0f, o * 0.3f, -1f)
                        para.hold(l == 0, Grip.Kind.HOOK, x + 0.06f, side * (outC - 0.40f) + o * 0.18f, zt + 0.02f, -1f, 0f, 0f, 0f, o * 0.3f, -1f)
                    }
                }
                t < tLift2 -> carried(sOut, ramp(t, tBack, tLift2), quayZ + AmbBoat.GROUND_Z, false, true, me, para)
                t < tIn -> carried(carryPace.at(carryPace.cost - gone(t - tLift2, carryPace.cost, CARRY_V)), 1f, AmbBoat.LOCK_Z, false, false, me, para)
                t < tLock -> carried(sLock, 1f - ramp(t, tIn, tLock), AmbBoat.LOCK_Z, false, false, me, para)
                else -> {
                    bedLocked(); val s = helmToBed.length - (if (t < tShut) 0f else gone(t - tShut, helmToBed.length, WALK_V))
                    follow(me, helmToBed, s, true)
                    if (t < tShut) { me.act.yaw = PI.toFloat(); for (l in 0..1) { val o = if (l == 0) -1f else 1f; me.hold(l == 0, Grip.Kind.WRAP, me.act.x - 0.36f, 0.05f + o * 0.12f, AmbBoat.SOLE + 1.0f, 0f, 0f, 1f, 1f, 0f, 0f) } }
                    if (t > duration - 0.35f) sit(me, AmbBoat.HELM_SEAT, 0f)
                    // the paramedic locks the foot end, then sits once you have gone by
                    val free = tShut + time(helmToBed.length * 0.8f, WALK_V)
                    if (t >= free && t < free + 1.9f) { val k = ramp(t, free, free + 1.9f); put(para, pStand[0] + (AmbBoat.SEAT_CREW[0] - pStand[0]) * k, pStand[1] + 0.02f, AmbBoat.SOLE, if (k < 0.9f) PI.toFloat() else PI.toFloat() / 2f) }
                    if (t < free) { val k = ramp(t, tShut, tShut + 0.6f); put(para, pStand[0] + 0.12f * k, pStand[1] - 0.24f * k, AmbBoat.SOLE, PI.toFloat() * (0.62f)); para.act.bend = 0.25f; if (t < tShut) para.hold(true, Grip.Kind.PINCH, AmbBoat.LOCK_X + 0.92f, AmbBoat.RAIL_Y - 0.26f, AmbBoat.LOCK_Z - 0.05f, 0f, 1f, 0f, 0f, 0f, 1f) }
                }
            }
        }
        if (t >= tLaid) { onBed() } else if (t < tOut) patientWaits()
        relativesAt(t, time)
    }
    private fun patientOn(t: Float) = bedShown && t <= duration + tail
}
