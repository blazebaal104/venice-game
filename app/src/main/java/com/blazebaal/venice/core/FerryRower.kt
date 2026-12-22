// The ferryman: where the oar is at every instant of the stroke and what his body does with it (core/Act, drawn by
// render/Actor), and his way through a crossing: along the jetty and down into the boat, up onto the poppa, the oar taken
// from where it lies and set in the forcola, a hand for everybody who steps aboard, and back to the oar.
// Boat frame: x to the bow, y to port, z up from the water; the numbers are tools/blender/jobs/ferry_gondola.py's.
package com.blazebaal.venice.core

import kotlin.math.*

class FerryRower {
    companion object {
        /** the mouth of the forcola, where the oar turns; the platform's top; where he stands on it */
        val PIVOT = floatArrayOf(-3.22f, -0.735f, 1.215f)
        const val PLAT = 0.815f; const val FX = -3.40f; const val FY = -0.12f
        /** the oar: its whole length, the forcola's leather and the two hands along it from the end he holds */
        const val OAR = 4.2f; const val AT_PIVOT = 1.22f; const val HAND_L = 0.20f; const val HAND_R = 0.60f
        /** the sole of the well, where the passengers stand and he helps them in */
        const val SOLE = 0.075f
        const val HELP_X = -0.42f; const val HELP_Y = 0.12f
        /** the oar at rest along the starboard side, blade forward */
        val REST_P = floatArrayOf(-3.3f, -0.36f, 0.86f); val REST_D = floatArrayOf(0.99f, -0.03f, -0.135f)
        private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
        private fun sm(k: Float): Float { val t = k.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
    }
    enum class Job { /** walking along the way given */ WALK, TAKE, SET, ROW, HELP, STAND }
    val act = Act()
    /** the oar: where its held end is and which way it points (unit), in the boat's frame */
    val oarP = REST_P.copyOf(); val oarD = REST_D.copyOf()
    var job = Job.STAND; private set
    /** on the jetty or the quay: the act's frame is the berth itself (the boat's frame as she lies there, without her rocking) */
    var ashore = false; private set
    /** 1 when the oar lies in the forcola */
    var set = 0f; private set
    /** he is where he has to be for this job */
    var there = false; private set
    private var t = 0f
    private val way = ArrayList<FloatArray>(); private var wi = 0
    private val gl = Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.022f); private val gr = Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.024f)
    private val hand = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.022f)
    /** the hand he holds out to whoever is stepping in (boat frame), null when nobody is */
    var offer: FloatArray? = null

    fun start(j: Job) { if (j != job) { job = j; t = 0f; there = false } }
    /** straight to the oar, ready to row */
    fun atOar() { job = Job.ROW; set = 1f; ashore = false; act.x = FX; act.y = FY; act.z = PLAT; act.yaw = 0f; there = true; way.clear() }
    /** begins ashore, at the bank's end of the jetty */
    fun begin() {
        ashore = true; set = 0f; REST_P.copyInto(oarP); REST_D.copyInto(oarD); act.x = FerryStops.bx(-0.2f); act.y = FerryStops.by(0.5f); act.z = Z.GROUND; act.yaw = PI.toFloat(); act.left = null; act.right = null
        way.clear(); wi = 0; val S = FerryStops
        // u, w, z: along the deck, down the four steps, onto the landing's edge
        fun add(u: Float, w: Float, z: Float) = way.add(floatArrayOf(S.bx(u), S.by(w), z))
        add(0.4f, 0.55f, S.DECK_Z); add(S.STEP_MID - 0.3f, 0.85f, S.DECK_Z)
        for (k in 0 until 3) add(S.STEP_MID, S.DECK_HW + 0.06f + 0.2f * (k + 0.5f), S.DECK_Z - 0.21f * (k + 1))
        add(S.STEP_MID, S.LAND_W0 + 0.36f, S.LAND_Z)
        job = Job.WALK; t = 0f; there = false
    }
    private fun toward(x: Float, y: Float, z: Float, v: Float, dt: Float, face: Float? = null): Boolean {
        val dx = x - act.x; val dy = y - act.y; val d = hypot(dx, dy); val m = v * dt
        if (d > 0.05f && face == null) turn(atan2(dy, dx), dt) else if (face != null) turn(face, dt)
        if (d <= m || d < 1e-3f) { act.x = x; act.y = y; act.z = z; return true }
        act.x += dx / d * m; act.y += dy / d * m; act.z += (z - act.z) * min(1f, m / d * 1.6f); return false
    }
    private fun turn(to: Float, dt: Float) { var d = to - act.yaw; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); act.yaw += d.coerceIn(-3f * dt, 3f * dt) }

    /** the oar for a stroke [s] 0..1, blade [depth] 0..1 in the water, [steer]; [boatRoll] the hull's roll */
    private fun oarAt(s: Float, depth: Float, steer: Float) {
        // the blade's bearing from the forcola: nearly square to the boat at the catch, well aft at the end
        val az = (-104f - 26f * s - 5f * steer) * PI.toFloat() / 180f
        // buried its end is 30 cm under; recovering it swings clear of the water, highest half-way back
        val zTip = mix(0.13f + 0.09f * sin(PI.toFloat() * s), -0.30f - 0.05f * abs(steer), depth); val out = OAR - AT_PIVOT
        val dz = ((zTip - PIVOT[2]) / out).coerceIn(-0.8f, 0.5f); val h = sqrt(1f - dz * dz)
        oarD[0] = cos(az) * h; oarD[1] = sin(az) * h; oarD[2] = dz
        for (i in 0..2) oarP[i] = PIVOT[i] - oarD[i] * AT_PIVOT; oarP[2] += 0.028f
    }
    private val a0 = FloatArray(6)
    private fun hold(k: Float) {
        // both hands over the top of the loom, thumbs towards each other, the palms pushing it forward and down
        for (i in 0..2) { gl.p[i] = oarP[i] + oarD[i] * HAND_L; gr.p[i] = oarP[i] + oarD[i] * HAND_R; gl.axis[i] = oarD[i]; gr.axis[i] = -oarD[i] }
        // the backs look up and towards him, square to the oar
        val bx = -0.62f; val bz = 0.78f; val dot = bx * oarD[0] + bz * oarD[2]; val x = bx - oarD[0] * dot; val y = -oarD[1] * dot; val z = bz - oarD[2] * dot; val l = sqrt(x * x + y * y + z * z)
        gl.back[0] = x / l; gl.back[1] = y / l; gl.back[2] = z / l; gl.back.copyInto(gr.back)
        act.left = if (k > 0f) gl else null; act.right = if (k > 0f) gr else null
    }

    /** one step; [r] the rowing (null: he isn't), [stop] the stage the boat lies at, for the step from one frame into the other */
    fun update(dt: Float, r: Rowing?, sway: Float) {
        t += dt; act.bend = 0f; act.twist = 0f; act.lean = 0f; act.side = 0f; act.lookYaw = 0f; act.lookPitch = 0f; act.stance = 0.28f; act.stride = 0f
        when (job) {
            Job.WALK -> {
                act.left = null; act.right = null
                if (ashore && wi < way.size) { val w = way[wi]; val steps = wi >= 2; act.lookPitch = if (steps) 0.4f else 0f; if (toward(w[0], w[1], w[2], if (steps) 0.75f else 1.3f, dt)) wi++ }
                else if (ashore) {
                    ashore = false; t = 0f                 // over the side: from the landing into the well
                } else {
                    // down onto the boards, arms out for balance while she rocks, and aft up onto the poppa
                    val k = t; act.lookPitch = 0.35f; act.side = sway * 1.6f; if (k < 1.6f) { act.stance = 0.42f; act.bend = 0.10f * sin(PI.toFloat() * (k / 1.6f)) }
                    if (k < 0.9f) toward(FerryStops.bx(FerryStops.STEP_MID), 0.25f, SOLE, 0.9f, dt, 3f) else if (act.x > -2.55f) toward(-2.6f, 0.06f, SOLE, 0.8f, dt) else if (act.x > FX + 0.02f) toward(FX, FY, PLAT, 0.75f, dt, 3f) else { there = true; start(Job.TAKE) }
                }
            }
            Job.TAKE -> {
                // turns to the bow, bends to the oar lying along the side, closes both hands on it
                turn(0f, dt); act.x = FX; act.y = FY; act.z = PLAT; REST_P.copyInto(oarP); REST_D.copyInto(oarD); act.bend = 0.35f * sm((t - 0.5f) / 0.6f); act.twist = -0.35f * sm((t - 0.5f) / 0.6f); act.lookPitch = 0.45f; act.lookYaw = -0.4f; act.stride = 0.28f
                if (t > 0.7f) hold(1f); if (t > 1.7f) start(Job.SET)
            }
            Job.SET -> {
                // lifts it, swings the blade out over the starboard side and lowers it into the forcola's mouth
                turn(0f, dt); val k = sm(t / 1.9f); oarAt(0.12f, 0f, 0f); for (i in 0..2) { a0[i] = oarP[i]; a0[3 + i] = oarD[i] }
                var l = 0f; for (i in 0..2) { oarP[i] = mix(REST_P[i], a0[i], k); oarD[i] = mix(REST_D[i], a0[3 + i], k); l += oarD[i] * oarD[i] }; l = sqrt(l); for (i in 0..2) oarD[i] /= l
                oarP[2] += 0.34f * sin(PI.toFloat() * k); oarD[2] += 0.10f * sin(PI.toFloat() * k)
                act.bend = 0.35f * (1f - k); act.twist = -0.35f + 0.10f * k; act.stride = 0.30f; act.lookYaw = -0.5f * sin(PI.toFloat() * k); act.lookPitch = 0.3f; hold(1f)
                set = k; if (t > 2.0f) { set = 1f; there = true }
            }
            Job.ROW -> {
                there = toward(FX, FY, PLAT, 0.8f, dt, 0f)
                val s = r?.s ?: 0f; val d = r?.depth ?: 0f; val st = r?.steer ?: 0f; oarAt(s, d, st)
                // the weight goes from the back foot onto the front one with the push, and back with the blade in the air
                act.stride = 0.46f; act.stance = 0.32f; val e = sm(s); val press = d
                act.lean = 0.02f + 0.28f * e; act.bend = 0.05f + 0.09f * press * (1f - 0.4f * e); act.twist = -0.18f - 0.32f * e; act.side = -0.05f * press - 0.05f * st + sway * 1.2f
                act.lookYaw = -st * 0.25f; act.lookPitch = 0.10f
                if (there || abs(act.x - FX) < 0.25f) hold(1f) else { act.left = null; act.right = null }
            }
            Job.HELP -> {
                // down in the well by the side, facing whoever comes over it, a hand held out to theirs
                oarAt(0.62f, 0.25f, 0f); there = toward(HELP_X, HELP_Y, SOLE, 0.95f, dt, if (hypot(act.x - HELP_X, act.y - HELP_Y) < 0.3f) 1.25f else null); act.right = null; act.left = null
                act.side = sway * 1.2f; act.stance = 0.36f
                val o = offer; if (o != null && there) { for (i in 0..2) hand.p[i] = o[i]; act.lean = 0.12f; act.bend = 0.06f; act.lookPitch = 0.12f; act.left = hand }
            }
            Job.STAND -> { act.left = null; act.right = null }
        }
        if (job == Job.WALK || job == Job.STAND) { if (set < 0.5f) { REST_P.copyInto(oarP); REST_D.copyInto(oarD) } else oarAt(0.62f, 0.25f, 0f) }
    }
}
