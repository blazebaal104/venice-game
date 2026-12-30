// The officer between the wheel and the rail of the police launch: up from the seat, stooping under the low roof to the
// sliding door, the hand on its handle, out and along the cockpit; and all of it back again until both hands are on the
// wheel. Pure (the launch's own frame: x to the bow, y to port, z up): render/PoliceScene draws the person and the door,
// core/BodyPose makes the steps, tools/actor/DoorDump.kt shows it without a phone.
package com.blazebaal.venice.core

import kotlin.math.*

class HelmWalk {
    enum class Step { /** at the wheel */ HELM, RISE, /** to the door */ TO_DOOR, /** the hand on it, it slides */ OPEN, /** through it and on */ THROUGH, /** by the rail, or on the other boat */ RAIL, /** back in front of the door */ BACK, PULL, IN, SIT }
    var step = Step.HELM; private set
    var t = 0f; private set
    /** how far the door is open, 0..1 */
    var door = 0f; private set
    val away get() = step != Step.HELM
    /** where you stand on her while you walk */ val x get() = go.x; val y get() = go.y
    val busy get() = away && step != Step.RAIL
    private var clock = 0f; private val go = Boarding(); private var side = 1f; private var speed = 0f
    private val r = grip(0.013f); private val wl = grip(0.016f); private val wr = grip(0.016f)
    /** how high the head joint is over the floor, standing (BodyPose.headUp): the taller, the lower they stoop */
    var tall = 1.6f; private val stoop get() = (0.45f + (tall - LOW) * 1.46f).coerceIn(0.22f, 0.85f)
    /** what is to be heard now: 1 the door moves, 2 it is shut */
    var sound = 0
    private fun grip(k: Float) = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), k)
    /** somebody else goes through it */ fun push(dt: Float) { door = min(1f, door + 2.6f * dt); speed = 0f }
    /** and slides shut behind him */ fun close(dt: Float) { if (door > 0f) door = max(0f, door - 1.8f * dt) }
    /** only the door, as another one has it */ fun mirror(o: HelmWalk) { door = o.door }
    fun reset() { step = Step.HELM; t = 0f; door = 0f; speed = 0f; sound = 0 }
    private fun to(s: Step) { step = s; t = 0f }

    /** out to the rail on side [s] (+1 port) */
    fun out(s: Float) { side = s; if (step == Step.HELM) { go.reset(SEAT[0], SEAT[1], SOLE, 0f); to(Step.RISE) } }
    /** you stand by the rail already (nobody saw you get there) */
    fun atRail(s: Float) { side = s; if (step != Step.RAIL) { go.reset(RAIL_X, s * RAIL_Y, SOLE, s * PI.toFloat() / 2f); to(Step.RAIL) } }
    /** back to the wheel from ([x], [y]) */
    fun home(x: Float, y: Float, yaw: Float) { if (step != Step.RAIL) return; go.reset(x, y, SOLE, yaw); go.walk(Boarding.Place.OWN, listOf(floatArrayOf(-1.42f, 0.30f, SOLE), floatArrayOf(OUT_X, OUT_Y, SOLE))); to(Step.BACK) }

    /** one frame; how you hold yourself into [a] (not in RAIL: there you have other things to do) */
    fun update(dt: Float, a: Act) {
        if (step == Step.HELM) { slide(dt); return }
        t += dt; clock += dt
        when (step) {
            Step.RISE -> if (t > RISE_S) { go.reset(BEHIND[0], BEHIND[1], SOLE, PI.toFloat()); go.walk(Boarding.Place.OWN, listOf(floatArrayOf(IN_X, IN_Y, SOLE))); to(Step.TO_DOOR) }
            Step.TO_DOOR -> { go.update(dt, IN_X - 1f, IN_Y); if (!go.walking) to(Step.OPEN) }
            Step.OPEN -> { go.update(dt, IN_X - 1f, IN_Y); if (t > REACH_S) pull(dt); if (door >= 1f) { go.walk(Boarding.Place.OWN, listOf(floatArrayOf(-0.62f, 0.40f, SOLE), floatArrayOf(-1.12f, 0.40f, SOLE), floatArrayOf(-1.45f, 0.30f, SOLE), floatArrayOf(RAIL_X, side * RAIL_Y, SOLE))); to(Step.THROUGH) } }
            Step.THROUGH -> { go.update(dt, RAIL_X, side * 3f); if (!go.walking && abs(M(go.yaw - side * PI.toFloat() / 2f)) < 0.35f) to(Step.RAIL) }
            Step.BACK -> { go.update(dt, OUT_X + 1f, OUT_Y); if (!go.walking && abs(M(go.yaw)) < 0.5f) to(Step.PULL) }
            Step.PULL -> { go.update(dt, OUT_X + 1f, OUT_Y); if (t > REACH_S) pull(dt); if (door >= 1f) { go.walk(Boarding.Place.OWN, listOf(floatArrayOf(-1.15f, 0.40f, SOLE), floatArrayOf(-0.45f, 0.40f, SOLE), floatArrayOf(0f, 0.06f, SOLE), floatArrayOf(AISLE[0], AISLE[1], SOLE))); to(Step.IN) } }
            Step.IN -> { go.update(dt, AISLE[0] + 1f, AISLE[1]); if (!go.walking) to(Step.SIT) }
            Step.SIT -> if (t > SIT_S) { to(Step.HELM); return }
            else -> { }
        }
        if (step != Step.OPEN && step != Step.PULL) slide(dt)
        if (step != Step.RAIL) pose(a)
    }
    /** how far the leaf has come out of the wall to slide along it */
    val shift get() = DOOR_OUT * min(1f, door * 12f)
    /** the hand has it: it starts heavy and runs */
    private fun pull(dt: Float) { if (speed == 0f) sound = 1; speed = min(2.1f, speed + 5.2f * dt); door = min(1f, door + speed * dt); if (door >= 1f) speed = 0f }
    /** nobody in the doorway: a spring brings it back, a damper lets it in softly */
    private fun slide(dt: Float) {
        val clear = when (step) { Step.THROUGH -> go.x < -1.35f; Step.IN -> go.x > -0.35f; else -> true }
        if (door <= 0f || !clear) return
        speed = min(1.0f, speed + 1.6f * dt); door = max(0f, door - min(speed, 0.12f + 2.4f * door) * dt); if (door == 0f) { speed = 0f; sound = 2 }
    }
    private fun pose(a: Act) {
        a.left = null; a.right = null; a.lean = 0f; a.side = 0f; a.twist = 0f; a.stride = 0f; a.lookYaw = 0f; a.hold = -1; a.soft = false; a.ground = null; a.clip = null; a.reach = 0.35f; a.stance = 0.26f
        if (step == Step.RISE || step == Step.SIT) {
            // sitting at the wheel; up out of the seat, a hand still on the rim, a step back between the two seats, and only behind them round to the door
            val sat = if (step == Step.RISE) t < 0.36f else t > 0.12f
            if (sat) { a.body = Act.Body.SIT; a.x = SEAT[0]; a.y = SEAT[1]; a.z = SEAT[2]; a.seat = SEAT[2] - SOLE; a.yaw = 0f; a.bend = if (step == Step.RISE) 0.10f + 1.3f * t else 0.10f + (stoop - 0.10f) * (1f - sm((t - 0.35f) / 0.9f)) }
            else { a.body = Act.Body.STAND; val back = step == Step.RISE; val q = if (back) sm((t - 0.36f) / 1.0f) else 0f; a.x = if (back) SEAT[0] + (BEHIND[0] - SEAT[0]) * q else AISLE[0]; a.y = if (back) SEAT[1] + (BEHIND[1] - SEAT[1]) * min(1f, 1.9f * q) else AISLE[1]; a.z = SOLE; a.yaw = if (back) PI.toFloat() * sm((t - 0.95f) / 0.95f) else 0f; a.bend = stoop }
            a.lookPitch = 0.1f; a.lookYaw = if (step == Step.RISE) 0.7f * sm(t / 0.4f) * (1f - sm((t - 1.0f) / 0.7f)) else 0f
            if (step == Step.RISE) { if (t < 0.14f) a.left = rim(wl, 1f); if (t < 0.42f) a.right = rim(wr, -1f) } else { if (t > 0.45f) a.right = rim(wr, -1f); if (t > 0.62f) a.left = rim(wl, 1f) }
            return
        }
        a.body = Act.Body.STAND; a.x = go.x; a.y = go.y; a.z = SOLE; a.yaw = go.yaw
        // under the roof you stoop; lowest in the doorway
        val under = when (step) { Step.BACK -> 0.45f * sm((go.x + 1.85f) / 0.4f); Step.PULL -> 0.45f + 0.55f * sm((t - 0.15f) / 0.8f); Step.THROUGH -> sm((go.x + 1.55f) / 0.45f); else -> 1f }; val low = under * (1f - sm((abs(go.x + 0.95f) - 0.30f) / 0.30f)); a.bend = 0.03f + (stoop - 0.03f) * under + LOWER * low; a.lookPitch = 0.10f - 0.55f * a.bend
        // a shoulder first through the frame
        if (step == Step.THROUGH || step == Step.IN) { a.twist = 0.32f * low; a.lookYaw = -0.25f * low }
        if (step == Step.OPEN || step == Step.PULL) {
            // the handle, and the hand that goes with it as far as the arm likes; the door runs the rest by itself. From inside it is
            // the right hand at the far edge, pulled across; from outside the right hand again, at the near edge, pushed away
            val inside = step == Step.OPEN; r.p[0] = (if (inside) -0.712f else -0.832f) - shift; r.p[1] = (if (inside) HANDLE_IN else HANDLE_Y) - DOOR_W * door; r.p[2] = 1.03f; r.back[0] = if (inside) 1f else -1f; r.back[1] = 0f; r.back[2] = 0f
            if (door < (if (inside) 0.80f else 0.72f)) a.right = r; a.reach = REACH_S - 0.06f
            val k = sm(t / 0.4f); a.twist = (if (inside) -0.28f + 0.5f * door else -0.30f * (0.4f + door)) * k; a.lookYaw = (if (inside) -0.30f + 0.5f * door else -0.35f) * k; a.side = if (inside) 0f else -0.06f * door; a.lookPitch = 0.20f - 0.55f * a.bend; a.stance = 0.32f
        }
    }
    private fun rim(g: Grip, s: Float): Grip { g.p[0] = WHEEL[0]; g.p[1] = WHEEL[1] + s * WHEEL[3]; g.p[2] = WHEEL[2]; g.axis[0] = 0.503f; g.axis[1] = 0f; g.axis[2] = 0.864f; g.back[0] = 0.60f * 0.864f; g.back[1] = s * 0.8f; g.back[2] = -0.60f * 0.503f; return g }
    private fun sm(v: Float): Float { val k = v.coerceIn(0f, 1f); return k * k * (3f - 2f * k) }
    private fun M(a: Float): Float { var v = a; val p = PI.toFloat(); while (v > p) v -= 2 * p; while (v < -p) v += 2 * p; return v }
    /** the way you look (the launch's frame): ahead along the way, at the handle, at the water over the wheel */
    fun gaze(a: Act, o: FloatArray) { val y = a.yaw + a.lookYaw + a.twist * 0.5f; val p = if (step == Step.OPEN || step == Step.PULL) -0.30f else -0.10f; o[0] = cos(y) * cos(p); o[1] = sin(y) * cos(p); o[2] = sin(p) }

    companion object {
        const val SOLE = 0.36f
        /** the seat's top, the wheel (middle, radius): core/Helms.PILOTINA */
        val SEAT = floatArrayOf(0.55f, -0.42f, 0.86f); val WHEEL = floatArrayOf(1.07f, -0.42f, 1.16f, 0.19f); private val AISLE = floatArrayOf(0.34f, 0.02f); private val BEHIND = floatArrayOf(-0.02f, 0.06f)
        /** where you stand to open it, inside and out; by the rail */
        const val IN_X = -0.08f; const val IN_Y = 0.30f; const val OUT_X = -1.42f; const val OUT_Y = 0.33f; const val RAIL_X = -1.95f; const val RAIL_Y = 0.66f
        /** the door (tools/blender/jobs/police_door.py): how far it slides to starboard, its handle; it comes out of the wall first */
        const val DOOR_W = 0.565f; const val HANDLE_Y = 0.155f; const val HANDLE_IN = 0.645f; const val DOOR_OUT = 0.048f
        /** who is this high needs 0.45 of a bend */ const val LOW = 1.563f
        const val LOWER = 0.04f; const val RISE_S = 1.75f; const val REACH_S = 0.40f; const val SIT_S = 1.75f
        /** the whole way out, about (s): core/Pursuit throws the line when you are there */
        const val OUT_S = 6.5f
    }
}
