// Somebody at a wheel with a pistol in the right hand, the left still on the rim: the same body, hands and hold as everybody else who has a gun
// (core/BodyPose, core/GunHold). It is laid over the way he sits when he has none (render/Driver) by [w], joint by joint, and the gun is hung
// from the hand as it comes out of that, so it is in the closed fingers at every moment, also on the way up. Pure; everything in the boat's frame.
package com.blazebaal.venice.core

import kotlin.math.*

class HelmGun(val body: BodyPose) {
    /** what is asked for, every frame: where he aims against the bow (rad, left +; up +), 0 on the wheel .. 1 at the eye, the kick (rad), s into the reload (-1 none) and how long it takes, how near the eye the sights are (0..1) */
    var yaw = 0f; var pitch = 0f; var up = 0f; var kick = 0f; var reload = -1f; var load = Sidearm.RELOAD; var sight = 1f; /** which: a long one takes both hands, the wheel waits */ var arm = Arm.PISTOL; var sightZ = Guns.SIGHT_Z
    /** what is fitted to it */ var fit: List<Weapons.Att> = emptyList()
    val hold = GunHold(); val act = Act()
    /** how much of all this there is */ var w = 0f; private set
    /** the eye, for the camera: on the line of the sights when they are up */ val eye = floatArrayOf(Float.NaN, 0f, 0f)
    private val rim = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(-1f, 0f, 0f), 0.013f, Grip.Kind.WRAP, slips = false); private val at = FloatArray(3); private var ey = false; private var t = 0f; private var ya = 0f; private var pi = 0f
    private val p = FloatArray(3); private val z = FloatArray(3); private val y = FloatArray(3)
    private fun sm(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    /** [seat] x, y, z of its top; [wheel] x, y, z, radius; [upV], [out]: the wheel's own up and its axis towards him (x, z); [turn] how far it is turned; [skin]: his pose without a gun, 12 a joint, made with the
     *  person's root at the seat facing the bow; it is changed. [h]: his height's scale */
    fun update(dt: Float, h: Float, seat: FloatArray, floor: Float, wheel: FloatArray, upV: FloatArray, out: FloatArray, turn: Float, skin: FloatArray) {
        if (up <= 0.01f || !body.rig.ok) { w = 0f; ey = false; eye[0] = Float.NaN; body.reset(); return }
        t += dt; w = sm(up * 2.2f); val a = act; if (!ey) { ya = yaw; pi = pitch }; ya = yaw; pi = pitch
        a.body = Act.Body.SIT; a.x = seat[0]; a.y = seat[1]; a.z = seat[2]; a.seat = seat[2] - floor; a.yaw = 0f; a.clip = Mocap.clip(if (arm.long) "f_sit" else "f_drive"); a.clipT = t; a.clipLegs = 0f; a.clipBack = if (arm.long) 0.8f else 0.5f; a.clipHead = 0f
        // he turns to it from the hips up; looking far back he leans round the seat
        val on = ya.coerceIn(-Fighter.SEATED_R, Fighter.SEATED); val seatYaw = if (arm.long) ya - on else 0f; a.twist = if (arm.long) on * 0.5f else (if (ya < 0f) ya * TW_R else ya * TW_L).coerceIn(-1.15f, 0.95f); a.bend = if (arm.long) 0f else 0.05f; a.side = if (arm.long) 0f else (-ya * 0.05f).coerceIn(-0.1f, 0.1f); a.lookYaw = ya - seatYaw - a.twist; a.lookPitch = -pi
        val g = rim; val an = (Math.toRadians(58.0).toFloat() + (if (pi > 0f) -pi * ya.coerceIn(0f, 1.6f) else 0f) + turn).coerceIn(0.15f, 2.3f); val r = wheel[3]; val c = cos(an); val s = sin(an)
        g.p[0] = wheel[0] + r * c * upV[0]; g.p[1] = wheel[1] + r * s; g.p[2] = wheel[2] + r * c * upV[1]
        g.axis[0] = -s * upV[0]; g.axis[1] = c; g.axis[2] = -s * upV[1]; for (i in 0..2) g.axis[i] = -g.axis[i]      // along the rim, the index towards its top
        // the palm on the rim from outside and behind, the knuckles over it
        val o0 = c * upV[0]; val o2 = c * upV[1]; g.back[0] = o0 * 0.75f + out[0] * 0.65f; g.back[1] = s * 0.75f; g.back[2] = o2 * 0.75f + out[1] * 0.65f; one(g.back)
        if (!ey) { at[0] = seat[0] + 0.10f; at[1] = seat[1]; at[2] = seat[2] + 0.72f * h }
        hold.fit(arm, fit); hold.aim(at, ya, pi, up, kick, reload, load / Sidearm.RELOAD, arm, arm.long, false, dt, sight * sm((up - 0.55f) / 0.45f) * (if (reload < 0f) 1f else 1f - sm(reload / 0.3f) * (1f - sm((reload / (load / Sidearm.RELOAD) - 1.4f) / 0.25f))), 0.10f * sm((-ya - 0.8f) / 0.3f) + 0.12f * sm((-ya - 1.5f) / 0.35f), sightZ)
        a.left = g; hold.into(a); if (a.left == null) a.left = g; if (arm.long) a.yaw += seatYaw else { a.yaw = 0f; a.lookYaw = ya - a.twist }; a.reach = 0.14f
        body.update(a, dt, h)
        // both ways of sitting in one: the skin matrices, joint by joint
        val rg = body.rig; val ox = (body.y - seat[1]) / h; val oy = -(body.x - seat[0]) / h; val oz = (body.z - seat[2]) / h; val b = body.skin; val n = min(skin.size, b.size) / 12
        val cy = cos(body.yaw); val sy = sin(body.yaw); fun turned(q: Int, i: Int) = if (i < 4) cy * b[q + i] - sy * b[q + 4 + i] else if (i < 8) sy * b[q + i - 4] + cy * b[q + i] else b[q + i]      // (a long gun turns him on his seat)
        for (j in 0 until n) { val q = j * 12; for (i in 0..11) { val v = turned(q, i) + (if (i == 3) ox else if (i == 7) oy else if (i == 11) oz else 0f); skin[q + i] += (v - skin[q + i]) * w } }
        // the hand as it is drawn, and the gun in it
        val H = rg.hand[1]; val sh = rg.shape(1, Grip.Kind.GUN, hold.right.radius / h).hold; val q = H * 12; val hf = rg.handFrame[1]
        fun dir(x: Float, y0: Float, z0: Float, o: FloatArray) { val mx = skin[q] * x + skin[q + 1] * y0 + skin[q + 2] * z0; val my = skin[q + 4] * x + skin[q + 5] * y0 + skin[q + 6] * z0; val mz = skin[q + 8] * x + skin[q + 9] * y0 + skin[q + 10] * z0; o[0] = -my; o[1] = mx; o[2] = mz }
        val rx = rg.rest[H * 3] + sh[0]; val ry = rg.rest[H * 3 + 1] + sh[1]; val rz = rg.rest[H * 3 + 2] + sh[2]; dir(rx, ry, rz, p); p[0] = seat[0] + h * (p[0] - skin[q + 7]); p[1] = seat[1] + h * (p[1] + skin[q + 3]); p[2] = seat[2] + h * (p[2] + skin[q + 11])
        dir(hf[0], hf[1], hf[2], z); dir(-hf[3], -hf[4], -hf[5], y); hold.hang(p, z, y, dt)
        // his eyes, for the next frame and for the camera: on the line over the sights
        body.eyeIn(at); ey = true
        val hz = if (arm.long) sightZ else Guns.PISTOL_Z; val m = hold.gun; val back = 0f.let { var d = 0f; for (i in 0..2) d += (m[12 + i] + m[8 + i] * hz - at[i]) * m[i]; d }; val k = sight * sm((up - 0.6f) / 0.4f); var off = 0f
        for (i in 0..2) { p[i] = m[12 + i] + m[8 + i] * hz - m[i] * back - at[i]; off += p[i] * p[i] }; off = sqrt(off); val lim = if (off > 0.05f) 0.05f / off else 1f; for (i in 0..2) eye[i] = at[i] + p[i] * lim * k
        miss = off
    }
    // (to the right the arm goes straighter out: folded, the wrist would not lay the barrel where he looks)
    /** how far the eyes were off the line of the sights (m), for the tests */ var miss = 0f; private set
    companion object { /** how much of the way round the shoulders go, aiming to the right and to the left */ const val TW_R = 0.42f; const val TW_L = 0.55f }
    private fun one(v: FloatArray) { val n = max(1e-5f, sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])); for (i in 0..2) v[i] /= n }
}
