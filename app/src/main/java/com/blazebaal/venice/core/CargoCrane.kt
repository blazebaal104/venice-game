// The mototopo's crane (tools/blender/jobs/cargo_boat.py): a column that slews, a boom, a jib beside it with two beams that
// slide out, a hook on a rope. It is always moved through its joints at the speed of its rams, so it never jumps; where
// the hook has to go becomes angles in [aim]. Boat frame, metres and radians.
package com.blazebaal.venice.core

import kotlin.math.*

class CargoCrane {
    companion object {
        /** the column's foot, the shoulder over it, the boom, the jib to the sheave with nothing out, how far it slides out, the jib's own line beside the boom */
        const val X = 3.62f; const val Z = 0.982f; const val SH = 0.86f; const val L1 = 2.10f; const val L2 = 1.93f; const val OUT = 2.9f; const val SIDE = 0.185f
        const val FOLDED = -PI.toFloat()
        private fun near(a: Float) = if (a > PI) a - 2f * PI.toFloat() else if (a < -PI) a + 2f * PI.toFloat() else a
    }
    var slew = 0f; private set; var boom = 0f; private set; var jib = FOLDED; private set; var ext = 0f; private set
    /** rope from the sheave to the hook block */
    var wire = 0.12f; private set
    /** the sheave, boat frame */
    val tip = FloatArray(3)
    /** the hook block swings under the sheave (metres sideways) */
    var swingX = 0f; private set; var swingY = 0f; private set; private var svx = 0f; private var svy = 0f
    private val goal = FloatArray(4)          // slew, boom, jib, ext
    private var goalWire = 0.12f; private var fold = true
    private val was = FloatArray(3)
    init { place() }

    /** the hook over (x, y) with the sheave [zt] up. False: out of reach (it goes as near as it can) */
    fun aim(x: Float, y: Float, zt: Float): Boolean {
        val dx = x - X; val r = hypot(dx, y).coerceAtLeast(0.6f); val h = zt - Z - SH + 0.03f; val rr = sqrt(r * r - SIDE * SIDE)
        goal[0] = near(atan2(y, dx) - asin(SIDE / r)); val d = hypot(rr, h)
        // the elbow is kept at about 140 degrees: the beams slide out for the rest
        val phi = 2.44f; val s = L1 * sin(phi); val l2 = (L1 * cos(phi) + sqrt(max(0f, d * d - s * s))).coerceIn(L2, L2 + OUT); val dd = d.coerceIn(abs(L1 - l2) + 0.02f, L1 + l2 - 0.02f)
        val at = acos(((L1 * L1 + dd * dd - l2 * l2) / (2f * L1 * dd)).coerceIn(-1f, 1f)); val el = acos(((L1 * L1 + l2 * l2 - dd * dd) / (2f * L1 * l2)).coerceIn(-1f, 1f))
        goal[1] = atan2(h, rr) + at; goal[2] = el - PI.toFloat(); goal[3] = l2 - L2; fold = false
        return abs(dd - d) < 0.05f
    }
    /** the rope let out so that the hook block hangs at [z] */
    fun hookAt(z: Float) { goalWire = (tip[2] - z).coerceAtLeast(0.12f) }
    /** the rope stays as it is */
    fun hold() { goalWire = wire }
    /** the four levers of the valve block as they stand now (-1 .. 1): slew, boom, beams, rope. They lead the arm in either mode */
    val levers = FloatArray(4)
    fun foldUp() { fold = true; goalWire = 0.12f }
    val folded get() = fold && abs(slew) < 0.01f && boom < 0.01f && jib < FOLDED + 0.01f
    private fun off(i: Int, v: Float) = if (i == 0) abs(near(goal[0] - v)) else abs(goal[i] - v)
    /** the arm is there (the rope aside) */
    val there get() = !fold && off(0, slew) < 0.012f && off(1, boom) < 0.012f && off(2, jib) < 0.012f && off(3, ext) < 0.015f
    val hung get() = abs(wire - goalWire) < 0.015f

    private fun to(v: Float, g: Float, rate: Float, dt: Float): Float { val d = g - v; val k = min(1f, abs(d) / (rate * 0.35f)).coerceAtLeast(0.12f); return if (abs(d) <= rate * k * dt) g else v + sign(d) * rate * k * dt }
    fun step(dt: Float, speed: Float) {
        if (dt <= 0f) return
        val r = speed; tip.copyInto(was)
        if (fold) {
            // beams in, over the bow, the jib back beside the boom, then down on its rest
            ext = to(ext, 0f, 1.4f * r, dt)
            if (jib > FOLDED + 0.3f && boom < 0.95f && abs(slew) > 0.02f || jib > FOLDED + 0.02f && boom < 0.85f) boom = to(boom, 1.0f, 0.55f * r, dt)
            if (ext < 0.4f) slew = near(slew + turn(near(0f - slew), r, dt))
            if (abs(slew) < 0.35f && boom > 0.8f) jib = to(jib, FOLDED, 1.3f * r, dt)
            if (jib < FOLDED + 0.02f && abs(slew) < 0.02f) { jib = FOLDED; boom = to(boom, 0f, 0.55f * r, dt) }
        } else {
            // up off its rest before anything else, open before it slews
            val shut = jib < -2.75f
            boom = to(boom, if (shut) max(1.0f, goal[1]) else goal[1], 0.55f * r, dt)
            if (boom > 0.8f || !shut) { jib = to(jib, goal[2], 1.3f * r, dt) }
            if (jib > -2.6f) { slew = near(slew + turn(near(goal[0] - slew), r, dt)); ext = to(ext, goal[3], 1.4f * r, dt) }
        }
        val s0 = pslew; val b0 = pboom; val e0 = pext; val w0 = wire
        place(); wire = to(wire, goalWire, 1.9f * r, dt); pslew = slew; pboom = boom + jib; pext = ext
        lever(0, near(slew - s0) / (1.05f * r * dt), dt); lever(1, (pboom - b0) / (1.0f * r * dt), dt); lever(2, (ext - e0) / (1.4f * r * dt), dt); lever(3, (w0 - wire) / (1.9f * r * dt), dt)
        // the block lags behind the sheave and settles
        val k = 9.81f / max(0.8f, wire); svx += (-k * swingX - 2.6f * svx) * dt - (tip[0] - was[0]) * 0.25f; svy += (-k * swingY - 2.6f * svy) * dt - (tip[1] - was[1]) * 0.25f
        swingX = (swingX + svx * dt).coerceIn(-0.25f, 0.25f); swingY = (swingY + svy * dt).coerceIn(-0.25f, 0.25f)
    }
    private var pslew = 0f; private var pboom = FOLDED; private var pext = 0f
    private fun lever(i: Int, v: Float, dt: Float) { val g = if (abs(v) < 0.02f) 0f else sign(v) * (0.45f + 0.55f * min(1f, abs(v))); levers[i] += (g - levers[i]) * min(1f, dt * 9f) }
    private fun turn(d: Float, r: Float, dt: Float): Float = to(0f, d, 1.05f * r, dt)
    private fun place() {
        val e = L2 + ext; val r = L1 * cos(boom) + e * cos(boom + jib) + 0.03f * sin(boom + jib); val z = L1 * sin(boom) + e * sin(boom + jib) - 0.03f * cos(boom + jib)
        tip[0] = X + r * cos(slew) - SIDE * sin(slew); tip[1] = r * sin(slew) + SIDE * cos(slew); tip[2] = Z + SH + z
    }

    // ---- the parts' matrices in the boat's frame, column-major
    fun column(out: FloatArray) = arm(0f, 0f, 0f, 0f, out)
    fun boomM(out: FloatArray) = arm(0f, SH, boom, 0f, out)
    fun jibM(out: FloatArray) = arm(L1 * cos(boom), SH + L1 * sin(boom), boom + jib, 0f, out)
    /** the first (0) and the second (1) sliding beam */
    fun beam(i: Int, out: FloatArray) = arm(L1 * cos(boom), SH + L1 * sin(boom), boom + jib, if (i == 0) 0.10f + ext / 2f else 0.20f + ext, out)
    fun hook(out: FloatArray) { Mat4id(out); out[12] = tip[0] + swingX; out[13] = tip[1] + swingY; out[14] = tip[2] - wire }
    /** the boom's ram: its body from the column's lug, its rod from the boom's, each pointing along the line between them */
    fun ram(rod: Boolean, out: FloatArray) {
        val ax = 0.25f; val az = 0.35f; val bx = 0.80f * cos(boom) + 0.165f * sin(boom); val bz = SH + 0.80f * sin(boom) - 0.165f * cos(boom)
        val a = atan2(bz - az, bx - ax); if (rod) arm(bx, bz, a, 0f, out) else arm(ax, az, a, 0f, out)
    }
    /** a frame in the arm's plane: at (r, z over the foot), pitched up by [p], moved [along] itself */
    private fun arm(r: Float, z: Float, p: Float, along: Float, out: FloatArray) {
        val c = cos(slew); val s = sin(slew); val cp = cos(p); val sp = sin(p); val q = r + along * cp
        out[0] = c * cp; out[1] = s * cp; out[2] = sp; out[3] = 0f; out[4] = -s; out[5] = c; out[6] = 0f; out[7] = 0f
        out[8] = -c * sp; out[9] = -s * sp; out[10] = cp; out[11] = 0f; out[12] = X + c * q; out[13] = s * q; out[14] = Z + z + along * sp; out[15] = 1f
    }
    private fun Mat4id(o: FloatArray) { o.fill(0f); o[0] = 1f; o[5] = 1f; o[10] = 1f; o[15] = 1f }
}
