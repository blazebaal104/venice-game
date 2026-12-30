// How a gun is held, by whoever has one: where the two hands go for the way he aims, and then the gun itself, hung from the right hand as
// it really came out (the arm may be too short, the wrist bends only so far, the picture may be late): it can't lie beside the hand. Pure.
// Everything in the frame the body is posed in (a boat's). The gun's own frame: the barrel +x, up +z, its origin over the grip.
package com.blazebaal.venice.core

import kotlin.math.*

class GunHold {
    val right = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, -1f, 0f), 0.017f, Grip.Kind.GUN, slips = false); val left = Grip(FloatArray(3), floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), 0.021f, Grip.Kind.WRAP, slips = false)
    /** the gun and its magazine, column-major */ val gun = FloatArray(16); val mag = FloatArray(16); var magIn = true; private set
    private val f = FloatArray(3); private val l = FloatArray(3); private val u = FloatArray(3); private var away = 0f; private var inn = 0f; private var long = false; private var two = false; private var arm = Arm.RIFLE
    /** the small things that make a hold one a wrist can do (HOLDS), as they are now */ private val T = FloatArray(6); private var knee = 0f; /** his arm is shorter than the hold asks: so much nearer (m) */ private var near = 0f; private var stuck = 0f; /** how the gun came to lie against where it was asked for */ private val off = FloatArray(3)
    private fun sm(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    private fun axes(yaw: Float, pit: Float, cant: Float) { val cy = cos(yaw); val sy = sin(yaw); val cp = cos(pit); val sp = sin(pit); f[0] = cy * cp; f[1] = sy * cp; f[2] = sp; val cc = cos(cant); val sc = sin(cant); val ux = -cy * sp; val uy = -sy * sp; val rx = sy; val ry = -cy
        u[0] = ux * cc + rx * sc; u[1] = uy * cc + ry * sc; u[2] = cp * cc; l[0] = -rx * cc + ux * sc; l[1] = -ry * cc + uy * sc; l[2] = cp * sc }
    /** [eye]: his eyes; [yaw], [pitch]: where he aims; [up] 0 the gun low before him .. 1 at the eye; [kick] rad; [reload] s into it, -1 none, [load] how long it takes against the pistol's; [low]: he is down on a knee */
    fun aim(eye: FloatArray, yaw: Float, pitch: Float, up: Float, kick: Float, reload: Float, load: Float, arm: Arm, support: Boolean, low: Boolean = false, dt: Float = 0f, /** the sights at the eye, 0..1 */ sight: Float = 0f, /** the pistol so much farther out than in two hands (m) */ far1: Float = 0f, /** the rifle's line of sight over the grip (m) */ sightZ: Float = Guns.SIGHT_Z) {
        long = arm.long; this.arm = arm; two = support; val e = sm(up); knee += ((if (low) 1f else 0f) - knee) * (if (dt <= 0f) 1f else min(1f, dt * 5f)); val h = if (long) 3 else 0; for (i in T.indices) T[i] = (HOLDS[h][i] * (1f - knee) + HOLDS[h + 1][i] * knee) * e + HOLDS[h + 2][i] * (1f - e); val rl = if (reload < 0f) 0f else sm(reload / 0.38f) * (1f - sm((reload / load - 1.32f) / 0.33f)); axes(yaw + 0.30f * rl + (if (long) 0.35f else 0.1f) * (1f - e), pitch * e + kick * 0.75f - (if (long) 0.62f else 0.80f) * (1f - e) + 0.30f * rl, -0.05f - 0.60f * rl)
        val cy = cos(yaw); val sy = sin(yaw); val px: Float; val ps: Float; val pz: Float
        if (long) { px = 0.20f + 0.03f * (1f - e); ps = 0.115f; pz = -0.225f - 0.13f * (1f - e) } else { px = 0.40f - 0.03f * min(1f, kick * 6f) - 0.13f * (1f - e) - 0.08f * rl; ps = 0.02f + 0.03f * (1f - e); pz = -0.085f + 0.02f * min(1f, kick * 5f) - 0.33f * (1f - e) - 0.08f * rl }
        val k = if (long) min(0.05f, kick * 0.35f) else 0f; val x = eye[0] + cy * px + sy * ps - f[0] * k; val y = eye[1] + sy * px - cy * ps - f[1] * k; val z = eye[2] + pz + sin(pitch) * px * e * 0.9f - f[2] * k; put(x + cy * (T[0] - near) + sy * T[1], y + sy * (T[0] - near) - cy * T[1], z + T[2])
        if (sight > 0f) { val far = if (long) 0.185f - k else Guns.PISTOL_X + far1 - near - 0.03f * min(1f, kick * 6f); val hi = if (long || sightZ != Guns.SIGHT_Z) sightZ else Guns.PISTOL_Z; for (i in 0..2) { val a = eye[i] + f[i] * far - u[i] * hi; gun[12 + i] += (a - gun[12 + i]) * sight }; magAt() }
        val t = reload; inn = if (t < 0f) 0f else sm((t / load - 0.22f) / 0.40f) * (1f - sm((t / load - 1.35f) / 0.30f)); magIn = t < 0f || t > 0.62f * load; away = if (t < 0f || t > 0.95f * load) 0f else ((0.95f * load - t) / (0.33f * load)).coerceIn(0f, 1f); hands()
    }
    private fun put(x: Float, y: Float, z: Float) { for (i in 0..2) { gun[i] = f[i]; gun[4 + i] = l[i]; gun[8 + i] = u[i] }; gun[3] = 0f; gun[7] = 0f; gun[11] = 0f; gun[12] = x; gun[13] = y; gun[14] = z; gun[15] = 1f; magAt() }
    private fun magAt() { gun.copyInto(mag); for (i in 0..2) mag[12 + i] = gun[12 + i] - u[i] * 0.16f * away }
    /** where the second hand goes on it (core/Weapons, grip_l) */ private val fore get() = Weapons.point(arm, "grip_l")
    private fun hands() {
        for (i in 0..2) { right.p[i] = gun[12 + i] - u[i] * PALM_Z + f[i] * PALM_X; right.axis[i] = u[i] * RAKE_U - f[i] * RAKE_F; right.back[i] = -l[i] }
        for (i in 0..2) if (long) { val a = gun[12 + i] + f[i] * fore[0] + l[i] * fore[1] + u[i] * fore[2]; val m = mag[12 + i] + f[i] * 0.105f - u[i] * 0.045f; left.p[i] = a + (m - a) * inn; left.axis[i] = (f[i] * Fighter.FORE_AXIS[0] + l[i] * Fighter.FORE_AXIS[1]) * (1f - inn) + (u[i] * 0.95f + f[i] * 0.3f) * inn; left.back[i] = (l[i] * Fighter.FORE_BACK[1] + u[i] * Fighter.FORE_BACK[2] + f[i] * Fighter.FORE_BACK[0]) * (1f - inn) + l[i] * inn }
        else { val a = gun[12 + i] - u[i] * 0.040f + f[i] * 0.022f + l[i] * 0.034f; val m = mag[12 + i] - u[i] * 0.09f; left.p[i] = a + (m - a) * inn; left.axis[i] = u[i] * 0.92f + f[i] * 0.38f; left.back[i] = l[i] }
        if (inn < 0.02f) { val c = cos(T[3]); val n = sin(T[3]); for (i in 0..2) { val a = left.axis[i]; val b = left.back[i]; x1[i] = a; x2[i] = b }; val w0 = x1[1] * x2[2] - x1[2] * x2[1]; val w1 = x1[2] * x2[0] - x1[0] * x2[2]; val w2 = x1[0] * x2[1] - x1[1] * x2[0]; val c4 = cos(T[4]); val s4 = sin(T[4])
            for (i in 0..2) { val w = if (i == 0) w0 else if (i == 1) w1 else w2; left.axis[i] = x1[i] * c + w * n; val w2b = -x1[i] * n + w * c; left.back[i] = x2[i] * c4 + w2b * s4 } }
        for (i in 0..2) left.p[i] += off[i]
        one(right.axis); one(right.back); one(left.axis); one(left.back)
    }
    private val x1 = FloatArray(3); private val x2 = FloatArray(3)
    private fun one(v: FloatArray) { val n = max(1e-5f, sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])); for (i in 0..2) v[i] /= n }
    /** the act of whoever holds it: the hands to it */
    fun into(a: Act) { a.yaw -= T[5]; a.lookYaw += T[5]; a.right = right; a.left = if (two || inn > 0.02f) left else null; a.reach = 0.40f }
    /** the hand as it came out: [p] the middle of its hold, [z] from the little finger to the index, [y] out of the palm (BodyPose.hands, handTurn): the gun goes there */
    fun hang(p: FloatArray, z: FloatArray, y: FloatArray, dt: Float = 0f) {
        val r = sqrt((p[0] - right.p[0]).pow(2) + (p[1] - right.p[1]).pow(2) + (p[2] - right.p[2]).pow(2)); if (dt > 0f) {
            near = if (r in 0.004f..0.12f) min(0.12f, near + (r - 0.003f) * min(1f, dt * 6f)) else max(0f, near - dt * 0.003f)
            // nearer didn't bring the hand to it: then it isn't the arm that is too short (it was still on its way there), and so near the wrist can't do it any more. Out again, from the start
            stuck = if (r < 0.004f) 0f else stuck + dt; if (stuck > 0.6f && near > 0.03f) { near = 0f; stuck = -0.6f } }
        val x = gun[12]; val y0 = gun[13]; val z0 = gun[14]; hang(p, z, y, gun, f, l, u); magAt(); val k = if (dt <= 0f) 0f else min(1f, dt * 14f); val d0 = gun[12] - x; val d1 = gun[13] - y0; val d2 = gun[14] - z0; val n = min(1f, 0.08f / max(1e-4f, sqrt(d0 * d0 + d1 * d1 + d2 * d2))); off[0] += (d0 * n - off[0]) * k; off[1] += (d1 * n - off[1]) * k; off[2] += (d2 * n - off[2]) * k }
    /** where the second hand has its place on the gun as it lies now */
    fun fore(o: FloatArray) { if (long) for (i in 0..2) o[i] = gun[12 + i] + gun[i] * fore[0] + gun[4 + i] * fore[1] + gun[8 + i] * fore[2] else for (i in 0..2) o[i] = gun[12 + i] - gun[8 + i] * 0.040f + gun[i] * 0.022f + gun[4 + i] * 0.034f }
    companion object {
        /** pistol: standing, on a knee, lowered; rifle: the same. The gun farther ahead, to the right, up (m); the second hand turned about the back of itself and about the barrel (rad); the body turned side-on (rad).
         *  Found by trying: on all the bodies of the game, aiming up, level and down, both hands are where they should be to the millimetre and no wrist is asked for more than it has */
        val HOLDS = arrayOf(floatArrayOf(0f, -0.018f, 0f, 0.261f, 0.541f, -0.020f), floatArrayOf(0f, -0.084f, 0f, 0.718f, 0.612f, -0.015f), floatArrayOf(0f, 0.120f, 0f, 1.300f, -1.217f, 0.118f), floatArrayOf(-0.037f, 0.115f, 0f, -0.297f, -0.080f, 0.138f), floatArrayOf(-0.001f, 0.120f, 0.001f, -0.033f, -0.379f, 0.121f), floatArrayOf(-0.001f, 0.030f, 0.001f, -0.330f, -0.125f, 0.136f))

        const val PALM_Z = 0.016f; const val PALM_X = 0.004f; /** the front of the trigger, the gun's frame (the pistol's and the rifle's are within half a centimetre) */ const val TRIGGER_X = 0.039f; const val TRIGGER_Z = 0.016f; const val RAKE_U = 0.96f; const val RAKE_F = 0.28f
        fun hang(p: FloatArray, z: FloatArray, y: FloatArray, o: FloatArray, f: FloatArray = FloatArray(3), l: FloatArray = FloatArray(3), u: FloatArray = FloatArray(3)) {
            val nz = max(1e-5f, sqrt(z[0] * z[0] + z[1] * z[1] + z[2] * z[2])); val ax = z[0] / nz; val ay = z[1] / nz; val az = z[2] / nz; val d = y[0] * ax + y[1] * ay + y[2] * az; l[0] = y[0] - ax * d; l[1] = y[1] - ay * d; l[2] = y[2] - az * d; val nl = max(1e-5f, sqrt(l[0] * l[0] + l[1] * l[1] + l[2] * l[2])); for (i in 0..2) l[i] /= nl
            val qx = l[1] * az - l[2] * ay; val qy = l[2] * ax - l[0] * az; val qz = l[0] * ay - l[1] * ax
            f[0] = RAKE_U * qx - RAKE_F * ax; f[1] = RAKE_U * qy - RAKE_F * ay; f[2] = RAKE_U * qz - RAKE_F * az; u[0] = RAKE_F * qx + RAKE_U * ax; u[1] = RAKE_F * qy + RAKE_U * ay; u[2] = RAKE_F * qz + RAKE_U * az
            for (i in 0..2) { o[i] = f[i]; o[4 + i] = l[i]; o[8 + i] = u[i]; o[12 + i] = p[i] + u[i] * PALM_Z - f[i] * PALM_X }; o[3] = 0f; o[7] = 0f; o[11] = 0f; o[15] = 1f }
    }
}
