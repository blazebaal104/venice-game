// The water ambulance at a suspect who has been shot: two of its crew go over the side to him, kneel by him, lift him, carry him back through the gate in the bulwark, lay him on
// the stretcher and roll it in; then the doors shut and she is off to the hospital. All of it follows from how long ago she was made fast, so every phone shows the same. Pure;
// everything in the ambulance's own frame (core/AmbBoat). Tested in FixTests.
package com.blazebaal.venice.core

import kotlin.math.*

class Medevac {
    val a = Act(); val b = Act(); val man = Act()
    /** he is on the stretcher; the doors 0 shut .. 1 open; the stretcher's middle */ var onBed = false; private set; var doors = 0f; private set; val bed = floatArrayOf(BED_OUT, AmbBoat.RAIL_Y, AmbBoat.LOCK_Z)
    /** they have him in their hands or beyond: until then he lies where he fell */ var has = false; private set
    private val g = Array(4) { Grip(FloatArray(3), floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 0f, -1f), 0.03f, Grip.Kind.FLAT, slips = false) }
    private fun sm(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    private fun k(t: Float, a: Float, b: Float) = sm((t - a) / (b - a))
    /** [t] s since she lies alongside; he lies at ([hx], [hy]), on a floor at [hz], his feet towards [hyaw]; [side] +1 his boat is on her left; [rail]: the higher of the two gunwales */
    fun pose(t: Float, hx: Float, hy: Float, hz: Float, hyaw: Float, side: Float, rail: Float) {
        val lift = k(t, KNEEL + 0.4f, LIFT); val over = k(t, LIFT, OVER); val laid = k(t, OVER, LAID); val roll = k(t, LAID, IN); has = t >= KNEEL
        doors = k(t, OVER - 1.5f, OVER) * (1f - k(t, IN + 0.8f, DONE - 0.4f)); bed[0] = BED_OUT + (AmbBoat.LOCK_X - BED_OUT) * roll; onBed = t >= LAID
        // ---- him
        val gate = side * (AmbBoat.HALF_BEAM + 0.05f); val my = hy + (bed[1] - hy) * over; val mx = hx + (AmbBoat.GATE_X - hx) * k(t, LIFT, LIFT + 1.6f) + (BED_OUT - AmbBoat.GATE_X) * laid; val up = height(my, hz, gate, rail)
        man.body = Act.Body.LIE; man.left = null; man.right = null; man.clip = null; man.clipLegs = 0f; man.clipBack = 0f; man.clipHead = 0f; man.bend = 0f; man.twist = 0f; man.lookPitch = 0.1f; man.yaw = Pilot.wrap(hyaw + Pilot.wrap(PI.toFloat() - hyaw) * over)
        man.x = if (onBed) bed[0] else mx; man.y = if (onBed) bed[1] else my; man.z = if (onBed) bed[2] + AmbBoat.BED_Z else (hz + 0.10f) + (up + CARRY - hz - 0.10f) * lift + (bed[2] + AmbBoat.BED_Z - (AmbBoat.SOLE + CARRY)) * laid
        // ---- the two of them: at his head and at his feet
        for (i in 0..1) { val p = if (i == 0) a else b; val e = if (i == 0) -1f else 1f; val wait = i * 0.7f; val go = k(t, 0.6f + wait, REACH + wait)
            p.left = null; p.right = null; p.clip = null; p.clipLegs = 0f; p.clipBack = 0f; p.clipHead = 0f; p.twist = 0f; p.lookYaw = 0f; p.reach = 0.4f; p.stance = 0.30f; p.soft = true; p.bend = 0f; p.lookPitch = 0.15f; p.body = Act.Body.STAND
            val c = cos(man.yaw); val s = sin(man.yaw); val x0 = AmbBoat.GATE_X + e * 0.34f; val y0 = -side * 0.35f
            // beside him where he lies: on the side that is farther from the ambulance and the nearer one
            val kx = hx + cos(hyaw) * e * 0.34f - sin(hyaw) * e * 0.46f; val ky = hy + sin(hyaw) * e * 0.34f + cos(hyaw) * e * 0.46f
            // while they carry: one before, one behind along the way they go, across the two boats
            val cx = man.x - c * 0.05f + c * e * 0.52f; val cy = man.y + s * e * 0.52f - side * 0f
            if (t < LIFT) { p.x = x0 + (kx - x0) * go; p.y = y0 + (ky - y0) * go; p.z = height(p.y, hz, gate, rail); p.yaw = if (go < 0.9f) atan2(ky - y0, kx - x0) else atan2(hy - p.y, hx - p.x)
                if (t in KNEEL - 0.9f + wait..KNEEL + 1.2f) p.body = Act.Body.KNEEL; p.bend = if (p.body == Act.Body.KNEEL) 0.22f else 0.45f * k(t, KNEEL + 0.6f, LIFT - 0.4f) * (1f - 0.55f * k(t, LIFT - 0.5f, LIFT)); if (p.body == Act.Body.KNEEL || t > KNEEL) p.lookPitch = 0.6f }
            else if (t < LAID) { val f = k(t, LIFT, LIFT + 0.8f); p.x = kx + (cx - kx) * f; p.y = ky + (cy - ky) * f; p.z = height(p.y, hz, gate, rail); p.yaw = atan2(man.y - p.y, man.x - p.x); p.bend = 0.20f + 0.10f * laid; p.lookPitch = 0.45f }
            else { val f = k(t, LAID, LAID + 1.1f); if (i == 0) { // one goes in with him and sits down by him
                    val r = k(t, LAID + 0.6f, IN + 0.6f); val tx = AmbBoat.SEAT_CREW[0]; p.x = cx + (tx - cx) * r; p.y = cy + (AmbBoat.WALK_Y - cy) * f; p.z = AmbBoat.SOLE; p.yaw = if (r < 0.98f) 0f else PI.toFloat() / 2f; p.bend = 0.12f; if (t > IN + 1f) { p.body = Act.Body.SIT; p.x = tx; p.y = AmbBoat.SEAT_CREW[1]; p.z = AmbBoat.SEAT_CREW[2]; p.seat = AmbBoat.SEAT_CREW[2] - AmbBoat.SOLE; p.yaw = PI.toFloat() / 2f } }
                else { val hold = AmbBoat.AFT - 0.75f; p.x = cx + (hold - cx) * f; p.y = cy + (0.05f - cy) * f; p.z = AmbBoat.SOLE; p.yaw = 0f; p.bend = 0.10f * (1f - k(t, IN, IN + 0.8f)); p.lookPitch = 0.1f } }
            // their hands on him, under his shoulders and his knees
            if (t > KNEEL - 0.3f + wait && t < LAID + 0.5f) for (h in 0..1) { val q = g[i * 2 + h]; val o = if (h == 0) 1f else -1f; val sx = -sin(p.yaw) * o; val sy = cos(p.yaw) * o; val along = man.x + c * e * 0.30f; val al2 = man.y + s * e * 0.30f; q.p[0] = along + sx * 0.17f - cos(p.yaw) * 0.10f; q.p[1] = al2 + sy * 0.17f - sin(p.yaw) * 0.10f; q.p[2] = man.z + (if (t < KNEEL + 0.6f) 0.17f else 0.02f)
                val under = t >= KNEEL + 0.6f; q.axis[0] = -sin(p.yaw) * -o; q.axis[1] = cos(p.yaw) * -o; q.axis[2] = 0f; q.back[0] = 0f; q.back[1] = 0f; q.back[2] = if (under) -1f else 1f; if (h == 0) p.left = q else p.right = q } }
    }
    /** what one steps on on the way over: his floor, the two gunwales, the aft deck */
    private fun height(y: Float, hz: Float, gate: Float, rail: Float): Float { val o = (y - gate) * sign(gate); val step = 1f - sm(abs(o) / 0.62f); val floor = AmbBoat.SOLE + (hz - AmbBoat.SOLE) * sm((o + 0.5f) / 1f); return floor + (rail - floor) * step }
    companion object { const val REACH = 4.2f; const val KNEEL = 5.6f; const val LIFT = 9.2f; const val OVER = 13.4f; const val LAID = 15f; const val IN = 18f; const val DONE = 20.5f; private const val CARRY = 0.52f
        /** where the stretcher stands while he is laid on it: the open deck behind the cabin */ const val BED_OUT = -4.02f }
}
