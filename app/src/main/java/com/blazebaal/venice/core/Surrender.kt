// Armed people on their boat: aiming at you, and giving up. The giving up in the order it happens: a moment of doubt, a look at the
// other one, the gun held out over the side and let go, the hands coming up slowly, down on one knee, the hands behind the head.
// Legs from recordings (Mocap a_down, a_kneel), the arms led by hand over them. Pure logic.
package com.blazebaal.venice.core

import kotlin.math.*

class Surrender(private val i: Int) {
    private val right = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), 0.017f, Grip.Kind.WRAP, slips = false)
    private val open = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), 0.004f, Grip.Kind.FLAT, slips = false)
    private val left = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), 0.004f, Grip.Kind.FLAT, slips = false)
    private var t = 0f; private var up = 0f
    /** 0: the gun is in the hand; then how long ago it was let go (s) */
    var dropped = 0f; private set
    private fun sm(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    /** a grip at (forward, left, up) of the person, who faces [y] */
    private fun put(g: Grip, a: Act, y: Float, f: Float, l: Float, u: Float, bf: Float, bl: Float, bu: Float, af: Float, al: Float, au: Float) {
        val c = cos(y); val s = sin(y); g.p[0] = a.x + c * f - s * l; g.p[1] = a.y + s * f + c * l; g.p[2] = a.z + u
        fun v(o: FloatArray, p: Float, q: Float, r: Float) { val n = max(1e-4f, sqrt(p * p + q * q + r * r)); o[0] = (c * p - s * q) / n; o[1] = (s * p + c * q) / n; o[2] = r / n }
        v(g.back, bf, bl, bu); v(g.axis, af, al, au)
    }
    /** shooting: down on one knee behind the gunwale, the arm on whoever is after them. [to]: which way (rad, the boat's frame), [raise] 0 the gun at the thigh .. 1 aimed, [kick] of the last shot */
    fun fight(a: Act, dt: Float, to: Float, tilt: Float, raise: Float, kick: Float) {
        t += dt; dropped = 0f; up += (raise - up) * min(1f, dt * 6f); a.body = Act.Body.STAND; a.yaw = to; a.stance = 0.42f; a.bend = 0.05f; a.lookYaw = 0f; a.lookPitch = 0f; a.twist = 0f; a.lean = 0.05f; a.side = 0.02f * sin(t * 1.7f)
        a.clip = Mocap.clip("a_kneel"); a.clipT = t; a.clipLegs = 1f; a.clipBack = 0.25f; a.clipHead = 0f; a.stand = null
        val k = sm(up); val e = 0.16f * kick; put(right, a, to, 0.30f + 0.30f * k - 0.05f * kick, -0.17f + 0.07f * k, 0.52f + 0.42f * k + 0.35f * sin(tilt) * k + e * 0.4f, 0f, -1f, 0f, (1f - k) * 0.2f - e, 0f, 1f); a.right = right; a.left = null; a.reach = 0.12f
    }
    /** the motor is gone: up from the knee, slowly, the gun sinking to the side; they look round at the boats that close in. [s]: seconds since */
    fun rise(a: Act, dt: Float, s: Float, to: Float) {
        t += dt; val down = Mocap.clip("a_down"); val q = ((s - 0.5f) / 1.5f).coerceIn(0f, 1f); val k = sm(q); a.body = Act.Body.STAND; a.yaw = to; a.stance = 0.32f; a.stride = 0.05f * k; a.lean = 0f; a.side = 0f; a.bend = 0.03f; a.reach = 0.35f; a.stand = null; dropped = 0f
        if (down != null && q < 1f) { if (s < 0.5f) { a.clip = Mocap.clip("a_kneel"); a.clipT = t } else { a.clip = down; a.clipT = (1f - q) * down.seconds }; a.clipLegs = 1f - sm((q - 0.8f) / 0.2f); a.clipBack = 0.2f * (1f - k); a.clipHead = 0f } else { a.clip = null; a.clipLegs = 0f; a.clipBack = 0f }
        val g = 0.9f * sin(t * 0.8f + i * 1.6f) * k; a.lookYaw = g; a.twist = 0.18f * g; a.lookPitch = 0.05f; a.left = null
        put(right, a, to, 0.30f - 0.08f * k, -0.17f - 0.09f * k, 0.52f + 0.34f * k, 0f, -1f, 0f, 1f, 0f, 1f); a.right = right
    }
    /** [s]: seconds since it began for this one (under 0: not yet); [to]: where you are; [other]: where the other one is */
    fun give(a: Act, dt: Float, s: Float, to: Float, other: Float) {
        t += dt; val down = Mocap.clip("a_down"); val kneel = Mocap.clip("a_kneel"); val look = sm((s - 0.1f) / 0.45f) * (1f - sm((s - 1.35f) / 0.5f)); val sag = sm((s - 3.9f) / 1.7f); val low = 0.44f * sag; val head = sm((s - 5.9f) / 1.2f)
        a.body = Act.Body.STAND; a.yaw = to; a.stance = 0.32f; a.stride = 0.05f; a.bend = 0.03f + 0.03f * look; a.lean = 0f; a.side = 0f; a.stand = null; a.reach = 0.3f; val turn = Pilot.wrap(other - to).coerceIn(-1.25f, 1.25f); a.twist = 0.28f * turn * look
        a.lookYaw = turn * look; a.lookPitch = 0.10f * sm((s - 1.3f) / 0.4f) * (1f - sm((s - 2.4f) / 0.6f)) + 0.28f * sag
        if (down != null && kneel != null && sag > 0f) { val q = (s - 3.9f) / 1.7f; if (q < 1f) { a.clip = down; a.clipT = q * down.seconds } else { a.clip = kneel; a.clipT = t }; a.clipLegs = sm(sag * 6f); a.clipBack = 0.15f * sag; a.clipHead = 0f } else { a.clip = null; a.clipLegs = 0f; a.clipBack = 0f }
        // the gun: low, then out over the side at arm's length, the fingers open
        val out = sm((s - 1.25f) / 0.75f); val lift = sm((s - 2.35f) / 1.5f); val sh = 0.03f * sin(t * 7f) * lift * (1f - sag * 0.6f) * (if (i == 1) 1f else 0.5f); dropped = max(0f, s - 2.05f)
        // where a hand that comes up goes: from the side, through chest height, to beside the head, then behind it
        val hx = 0.10f + 0.22f * sin(lift * 3.14f); val hu = 0.92f + 0.80f * lift - low; val hl = 0.30f + 0.08f * lift
        if (s < 2.35f) { val g = if (dropped > 0f) open else right; put(g, a, to, 0.22f + 0.26f * out, -0.26f - 0.28f * out, 0.86f + 0.24f * out, 0f, -1f, 0.25f * out, 1f - out * 0.4f, 0f, 1f); a.right = g }
        else { val k = 1f - lift; put(open, a, to, hx + 0.32f * k * k - 0.24f * head, -(hl + 0.22f * k * k) + 0.19f * head, hu + 0.16f * k * k - 0.05f * head + sh, -(1f - head), -0.9f * head, 0.2f, 0f, 0.55f * head, 1f - 0.6f * head); a.right = open }
        if (s < 1.6f) a.left = null
        else { val l2 = sm((s - 1.75f) / 1.7f); put(left, a, to, 0.10f + 0.22f * sin(l2 * 3.14f) - 0.24f * head, 0.30f + 0.08f * l2 - 0.19f * head, 0.92f + 0.80f * l2 - low - 0.05f * head - sh, -(1f - head), 0.9f * head, 0.2f, 0f, -0.55f * head, 1f - 0.6f * head); a.left = left }
    }
}
