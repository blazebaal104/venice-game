// What the police launch's crew do with their bodies, in the launch's own frame (x to the bow, y to port, z up): the
// colleague in the cockpit - holding on and watching, the speed gun up, pointing, minding the towing line, reaching over the
// side for a crate - and whoever has been arrested, on the bench across the stern. Pure numbers: render/PoliceScene draws them.
package com.blazebaal.venice.core

import kotlin.math.*

object PoliceCrew {
    enum class Duty { /** a hand on the cabin's edge, eyes on the other boat */ WATCH, /** the speed gun in both hands */ GUN, /** an arm out: over there! */ POINT, /** astern, on the towing line */ TOW, /** over the side for a crate */ CRATE }
    const val SOLE = 0.36f
    fun grip(r: Float) = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), FloatArray(3), r)
    private fun set(g: Grip, x: Float, y: Float, z: Float, bx: Float, by: Float, bz: Float, ax: Float = 0f, ay: Float = 0f, az: Float = 1f) {
        g.p[0] = x; g.p[1] = y; g.p[2] = z; g.back[0] = bx; g.back[1] = by; g.back[2] = bz; g.axis[0] = ax; g.axis[1] = ay; g.axis[2] = az
    }
    /** the colleague. [to]: the bearing of the other boat from the launch's bow (rad, + to port), [watch]: it is in sight;
     *  [side]: the crate's side (+1 port) */
    fun pose(a: Act, r: Grip, l: Grip, duty: Duty, to: Float, watch: Boolean, side: Float, time: Float) {
        a.body = Act.Body.STAND; a.z = SOLE; a.stance = 0.36f; a.lean = 0f; a.side = 0f; a.twist = 0f; a.lookPitch = 0f; a.lookYaw = 0f; a.left = null; a.right = null; a.reach = 0.35f; a.bend = 0.05f
        a.x = -1.42f; a.y = 0.46f; a.yaw = 0f
        when (duty) {
            Duty.CRATE -> {
                a.x = -2.35f; a.y = 0.76f * side; a.yaw = side * PI.toFloat() / 2f; a.bend = 0.5f; a.lookPitch = 0.6f
                set(r, a.x + 0.20f * side, 1.27f * side, 0.90f, 0f, 0f, 1f, 1f, 0f, 0f); a.right = r
                set(l, a.x - 0.20f * side, 1.27f * side, 0.90f, 0f, 0f, 1f, 1f, 0f, 0f); a.left = l
            }
            Duty.TOW -> { a.x = -2.42f; a.y = 0.15f; a.yaw = PI.toFloat(); a.lookPitch = 0.12f; a.bend = 0.08f }
            Duty.GUN -> {
                a.yaw = to; val c = cos(to); val s = sin(to); val z = SOLE + 1.44f; a.reach = 0.5f
                set(r, a.x + c * 0.44f, a.y + s * 0.44f, z, s, -c, 0f); a.right = r
                set(l, a.x + c * 0.42f - s * 0.035f, a.y + s * 0.42f + c * 0.035f, z - 0.03f, -s, c, 0f); a.left = l
            }
            Duty.POINT -> {
                val t = to.coerceIn(-1.5f, 1.5f); val c = cos(t); val s = sin(t); a.yaw = t * 0.7f
                set(r, a.x + c * 0.50f + s * 0.16f, a.y + s * 0.50f - c * 0.16f, SOLE + 1.42f + 0.04f * sin(time * 7f), 0f, 0f, 1f, -s, c, 0f); a.right = r
            }
            Duty.WATCH -> {
                // in the mate's seat, a hand on the patrol's laptop (tools/blender/jobs/police_cabin.py)
                a.body = Act.Body.SIT; a.x = 0.42f; a.y = 0.47f; a.z = 0.865f; a.seat = 0.52f
                set(r, 0.93f, 0.37f, 1.075f, 0f, 0f, 1f, 0f, 1f, 0f); a.right = r; a.bend = 0.10f + 0.02f * sin(time * 1.1f)
                if (watch) { val t = to.coerceIn(-1.9f, 1.9f); a.twist = 0.25f * t; a.lookYaw = (t * 0.75f).coerceIn(-1.2f, 1.2f) } else { a.lookYaw = 0.5f * sin(time * 0.27f); a.lookPitch = 0.05f }
            }
        }
    }
    /** under arrest: on the stern bench, the head down */
    fun prisoner(a: Act, time: Float, y: Float = 0.50f) {
        a.body = Act.Body.SIT; a.x = -2.95f; a.y = y; a.z = 0.86f; a.seat = 0.48f; a.yaw = 0f; a.bend = 0.10f; a.lookPitch = 0.38f; a.lookYaw = 0.25f * sin(time * 0.3f)
    }
}
