// Rowing a gondola the Venetian way: standing at the stern with one oar to starboard, turning in the mouth of the forcola.
// There is no motor: the only thing that moves the boat is the blade pushed through the water. The finger is the oar:
//   push   the finger drags back, the blade goes in and is pushed aft; how far and how fast the finger goes is the stroke
//   recover lift the finger (or bring it forward again): the blade comes out, feathers forward and is ready for the next
//   beat   a ring closes on the moment the next push is best begun; on it the stroke runs smooth and strong, off it the
//          boat jerks, a push much too fast only stirs the water
//   steer  the finger left or right while it drags: the blade pushes away from the hull or draws towards it, and between
//          strokes it trails as a rudder. Fine movements, an 11 m boat turns slowly
// The boat carries on by itself, slower and slower; people aboard make her heavier to start and to stop. She rocks: with
// clumsy strokes, wakes on the beam, knocks and sharp turns, and a good rhythm lets her settle.
package com.blazebaal.venice.core

import kotlin.math.*

class Rowing {
    companion object {
        /** the finger's drag, in the control's own travel, for a whole push */
        const val FULL = 1f
        const val HALF = 5.35f; const val HALF_BEAM = 0.8f
        /** seconds the blade takes back by itself once the finger is lifted */
        const val RECOVER = 0.62f
        /** a push that takes about this long is the good one */
        const val PUSH = 0.85f
        /** hull points that touch things: x, y in the boat's frame */
        val HULL = arrayOf(floatArrayOf(HALF, 0.02f), floatArrayOf(4.3f, 0.34f), floatArrayOf(4.3f, -0.28f), floatArrayOf(2.6f, 0.76f), floatArrayOf(2.6f, -0.56f), floatArrayOf(0f, 0.93f), floatArrayOf(0f, -0.72f),
            floatArrayOf(-2.6f, 0.76f), floatArrayOf(-2.6f, -0.56f), floatArrayOf(-4.3f, 0.34f), floatArrayOf(-4.3f, -0.28f), floatArrayOf(-HALF, 0.02f))
    }
    enum class Grade { PERFECT, GOOD, EARLY, LATE, SLIP }

    // ---- what the player does
    /** the finger on the control */
    var held = false
    /** how far back it has dragged, 0 .. 1, and to the side, -1 (left) .. 1 (right) */
    var drag = 0f; var lateral = 0f

    // ---- the boat's fit-out
    /** the oar and forcola: 0..5 */
    var oar = 0
    /** 0 empty .. 1 fifteen people */
    var load = 0f
    var top = 6f / 3.6f

    // ---- the oar, for the picture: how far through the stroke the blade is (0 forward, 1 aft), how deep (0 out, 1 buried)
    var s = 0f; private set
    var depth = 0f; private set
    /** pushed away (+) or drawn in (-), eased */
    var steer = 0f; private set
    var pushing = false; private set
    // ---- the boat
    var v = 0f; var yaw = 0f
    /** the drift the water gives her (current, wakes), world m/s */
    var driftX = 0f; var driftY = 0f
    /** the roll the people feel, radians (+ port side up), and its rate */
    var tilt = 0f; private set
    private var tiltV = 0f
    /** 0..1 how unsteady she is just now: eased peaks of the roll */
    var rough = 0f; private set
    // ---- the rhythm
    /** seconds since the last push began */
    var since = 9f; private set
    /** the best time between the beginnings of two pushes: a better oar is quicker */
    val beat get() = 2.05f - 0.06f * oar
    /** 0 .. 1: strokes in rhythm one after another */
    var rhythm = 0f; private set
    var grade: Grade? = null; private set
    /** seconds since [grade] was given */
    var gradeAge = 9f; private set
    var strokes = 0; private set; var clean = 0; private set
    private var q = 1f                        // this stroke's strength by its timing
    private var pushT = 0f; private var work = 0f; private var from = 0f
    private var ended = true
    /** the push was so quick that the blade slips: it stirs up foam */
    var slip = 0f; private set
    /** the blade went in / came out this frame (consumed by whoever makes the splash) */
    var enter = 0f; var leave = 0f

    fun reset() { s = 0f; depth = 0f; steer = 0f; v = 0f; yaw = 0f; tilt = 0f; tiltV = 0f; rough = 0f; since = 9f; rhythm = 0f; grade = null; held = false; drag = 0f; lateral = 0f; pushing = false; ended = true; driftX = 0f; driftY = 0f; strokes = 0; clean = 0; slip = 0f }

    /** how wide the good moment is, seconds either side: opens a little with the oar */
    val window get() = 0.26f + 0.022f * oar
    /** -1 far too early .. 0 now .. +1 late: for the ring */
    fun offBeat() = ((since - beat) / beat).coerceIn(-1f, 1.5f)

    /** drag of the water on her, m/s2 at speed [u] */
    private fun resist(u: Float) = 0.045f * u + 0.062f * u * abs(u)
    /** the way a perfect stroke gives so that a steady rhythm settles at [top] */
    private val perStroke get() = resist(top) * beat * 1.04f

    private fun begin() {
        val e = since - beat; val first = since > beat * 2.1f
        val g = when { first -> Grade.GOOD; abs(e) < window * 0.5f -> Grade.PERFECT; abs(e) < window -> Grade.GOOD; e < 0f -> Grade.EARLY; else -> Grade.LATE }
        // too soon there is no water to push against yet, and she lurches; late only loses way
        q = when (g) { Grade.PERFECT -> 1f; Grade.GOOD -> 0.9f; Grade.LATE -> 0.76f; else -> 0.30f + 0.40f * (since / beat).coerceIn(0f, 1f) }
        rhythm = when (g) { Grade.PERFECT -> min(1f, rhythm + 0.24f); Grade.GOOD -> min(1f, rhythm + (if (first) 0.05f else 0.14f)); Grade.LATE -> rhythm * 0.72f; else -> rhythm * 0.45f }
        if (g == Grade.EARLY) tiltV += 0.085f * (1f - since / beat)
        grade = g; gradeAge = 0f; since = 0f; strokes++; if (g == Grade.PERFECT || g == Grade.GOOD) clean++
        pushT = 0f; work = 0f; from = s; ended = false; pushing = true; enter = 0.5f + 0.5f * (1f - rhythm)
    }
    private fun finish() { if (ended) return; ended = true; pushing = false; leave = min(1f, work * 1.2f) }

    /** one step; [wakeSlope] the water's slope across her beam (port side up positive), [free] false: tied up or carried */
    fun update(dt: Float, wakeSlope: Float = 0f, free: Boolean = true) {
        if (dt <= 0f) return
        since += dt; gradeAge += dt
        steer += ((if (held) lateral else 0f) - steer) * min(1f, dt * 9f)
        val was = s
        // the blade follows the finger one to one; only a jerk no arm could make is held back
        val goal = if (held) drag.coerceIn(0f, 1f) else 0f
        if (goal > s) s = min(goal, s + dt * 5.5f) else s = max(goal, s - dt * (if (held) 4f else 1f / RECOVER) * (0.55f + 0.45f * sin(PI.toFloat() * (s / max(0.2f, from + work)).coerceIn(0f, 1f)).coerceAtLeast(0.2f)))
        val ds = s - was; val rate = ds / dt
        if (ds > 1e-4f && held) {
            if (ended) { if (s > 0.03f) begin() }
            if (!ended) {
                pushT += dt; work += ds
                // too quick: the blade tears loose from the water
                slip = ((rate * PUSH - 2.2f) / 2.2f).coerceIn(0f, 1f)
                if (slip > 0.5f && grade != Grade.SLIP) { grade = Grade.SLIP; gradeAge = 0f; rhythm *= 0.6f; tiltV += 0.05f }
                if (free) {
                    // the push is strongest while the blade stands square to the hull, amidships of its arc
                    val arc = 0.55f + 0.9f * sin(PI.toFloat() * s.coerceIn(0f, 1f)).coerceAtLeast(0f).pow(0.8f)
                    val gain = perStroke * ds * arc / 1.12f * q * (0.86f + 0.14f * rhythm) * (1f - 0.75f * slip) * (1f - 0.6f * abs(steer))      // pushed out to the side it turns her, and drives her less
                    v += gain / (1f + 0.35f * load)
                    // one oar, to starboard: pushing swings the bow a hair to port, and the finger's side bends it
                    yaw += (0.012f - steer * (0.20f + 0.10f * abs(steer))) * ds * (1f - 0.5f * slip) * (1.15f - 0.25f * load)
                    tiltV += (0.012f + 0.05f * (1f - q) + 0.05f * slip) * ds
                }
            }
        } else { slip = max(0f, slip - dt * 3f); if (!ended && (!held || ds < -1e-3f || pushT > 0f && abs(rate) < 0.02f && s > 0.93f)) finish() }
        // the blade in the water while it pushes, trailing just under it when it is held still to steer, out on its way back
        val wantD = if (!ended) 1f else if (held && abs(rate) < 0.2f && abs(lateral) > 0.12f) 0.45f else 0f
        depth += (wantD - depth) * min(1f, dt * (if (wantD > depth) 14f else 9f))
        if (free) {
            v -= resist(v) * dt / (1f + 0.35f * load)
            // the trailing blade steers with the way she has; an 11 m keel stops turning soon
            yaw -= steer * depth * (0.10f + 0.16f * min(1.4f, abs(v))) * dt * (if (pushing) 0.5f else 1f)
            if (!pushing) yaw += 0.006f * depth * v * dt * -sign(yaw)
            yaw -= yaw * min(1f, dt * 0.95f)
            yaw = yaw.coerceIn(-0.34f, 0.34f)
        } else { v = 0f; yaw = 0f }
        if (since > beat * 2.1f) rhythm = max(0f, rhythm - dt * 0.25f)
        // she rolls like a cradle: a slow spring, steadied by the people's feet and by a trailing blade
        tiltV += (-tilt * 5.2f - tiltV * (0.75f + 0.5f * rhythm) + wakeSlope * 5.5f - yaw * v * 0.55f) * dt
        tilt = (tilt + tiltV * dt).coerceIn(-0.22f, 0.22f)
        val now = (abs(tilt) / 0.075f + abs(tiltV) / 0.22f) * 0.5f
        rough += (now.coerceAtMost(1.5f) - rough) * min(1f, dt * (if (now > rough) 5f else 0.8f))
    }
    /** a push on the hull from outside: someone stepping aboard at (their weight's side), a knock */
    fun rock(k: Float) { tiltV += k }

    /**
     * Keeps the long hull out of what is solid: [x], [y], [h] her place, moved in place in [pose] (x, y, heading). [solid]
     * says how far into something a point is (0 clear) and leaves the way out in its array. Returns the speed of the blow.
     */
    fun collide(pose: FloatArray, solid: (Float, Float, FloatArray) -> Float): Float {
        var blow = 0f; val c = cos(pose[2]); val sn = sin(pose[2]); val out = tmp
        for (p in HULL) {
            val rx = p[0] * c - p[1] * sn; val ry = p[0] * sn + p[1] * c
            val d = solid(pose[0] + rx, pose[1] + ry, out); if (d <= 0f) continue
            val nx = out[0]; val ny = out[1]
            // the point's own speed against the wall: her way and her turning
            val px = v * c - yaw * ry; val py = v * sn + yaw * rx; val vn = px * nx + py * ny
            pose[0] += nx * d * 0.6f; pose[1] += ny * d * 0.6f
            val arm = (rx * ny - ry * nx); pose[2] += arm * d * 0.4f / 14f
            if (vn < 0f) {
                blow = max(blow, -vn)
                yaw += -vn * arm / 22f; yaw = yaw.coerceIn(-0.34f, 0.34f)
                val f = nx * c + ny * sn; v -= vn * f * 1.15f; if (abs(v) < 0.02f) v = 0f
                tiltV += -vn * 0.10f * sign(-nx * sn + ny * c)
            }
        }
        return blow
    }
    private val tmp = FloatArray(2)
}
