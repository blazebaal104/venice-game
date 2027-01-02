// A person on their feet: turns an Act into every joint's place. The feet are planted in the frame they stand in and take
// steps as the person moves (never sliding), the hips ride over them, the back bends and turns joint by joint, the arms
// reach the grips exactly by IK with the elbow and the wrist kept human, and the fingers close until they touch
// (BodyRig.shape). Pure maths, no garbage per frame; render/Actor draws the result.
//
// Inside, everything is in the character's own space: x to the person's left, y backwards, z up from the floor under the
// root, metres before the height scale h. "The frame" is the space the Act is in (the boat's, or the world's).
package com.blazebaal.venice.core

import com.blazebaal.venice.core.BodyMath as M
import kotlin.math.*

class BodyPose(val rig: BodyRig) {
    private val n = rig.n
    /** each joint's turn away from the bind pose, and place */
    val turn = FloatArray(n * 9); val pos = FloatArray(n * 3)
    /** what the skin shader wants: 3 rows of 4 per joint */
    val skin = FloatArray(n * 12)
    /** the person's root in the frame: the floor under the feet's middle (or under the seat), and the way they face */
    var x = 0f; private set
    var y = 0f; private set
    var z = 0f; private set
    var yaw = 0f; private set
    private var h = 1f; private var cs = 1f; private var sn = 0f
    /** where the palms' hold ended up, in the frame: [0] left, [1] right */
    val hands = Array(2) { FloatArray(3) }
    /** the eyes and the way the face looks, character space */
    val eye = FloatArray(3); val face = FloatArray(3)
    /** for the tests: how far each wrist is bent (radians: towards the palm / the back, sideways, rolled), each hand's closed shape */
    val wrist = Array(2) { FloatArray(3) }
    fun shape(s: Int): BodyRig.Shape = arm[s].now
    /** for the tests: just begun, or cut to somewhere else */ val fresh0 get() = !started
    /** how much of its hips and legs, of its back and arms the recording has now */ val clipShare get() = max(cl, cb)
    /** the character's height scale */ val tallness get() = h
    /** the hand's own directions in the frame: from the little finger to the index in [z], out of the palm in [y] */
    fun handTurn(s: Int, z: FloatArray, y: FloatArray) { val H = rig.hand[s] * 9; val f = rig.handFrame[s]; M.apply(turn, H, f[0], f[1], f[2], v0, 0); M.apply(turn, H, -f[3], -f[4], -f[5], v1, 0)
        z[0] = -v0[1] * cs - v0[0] * sn; z[1] = -v0[1] * sn + v0[0] * cs; z[2] = v0[2]; y[0] = -v1[1] * cs - v1[0] * sn; y[1] = -v1[1] * sn + v1[0] * cs; y[2] = v1[2] }
    /** the eyes in the frame, as he was last posed in it: it may have gone anywhere since */
    fun eyeIn(o: FloatArray) = outOf(eye[0], eye[1], eye[2], o)
    /** 1 when the hand has arrived at what it holds */
    fun arrived(s: Int) = if (arm[s].held) arm[s].t else 0f

    private var started = false
    private var time = 0f
    /** set for people standing together, so that they don't breathe as one */
    var phase = 0f
    fun reset() { started = false; resets++ }
    /** how often it began anew: what comes after has nothing to do with what was before */ var resets = 0; private set

    // ---- what the act asks for, eased
    private val sv = FloatArray(8); private val sd = FloatArray(8)     // bend twist lean side lookYaw lookPitch tiltForward tiltLeft
    private fun ease(i: Int, to: Float, w: Float, dt: Float): Float {
        if (!started) { sv[i] = to; sd[i] = 0f; return to }
        val d = sv[i] - to; val c = (sd[i] + w * d) * dt; val e = exp(-w * dt)
        sd[i] = (sd[i] - w * c) * e; sv[i] = to + (d + c) * e
        return sv[i]
    }
    // the four ways of being (Act.Body): how far into each, and its share now
    private val mode = FloatArray(4); private val mw = FloatArray(4)

    // ---- the root
    private var ax = 0f; private var ay = 0f; private var ayaw = 0f        // the act's, last frame
    private var ex = 0f; private var ey = 0f; private var eyaw = 0f        // how far behind it the root still is
    private var evx = 0f; private var evy = 0f; private var evyaw = 0f
    private var vx = 0f; private var vy = 0f; private var vyaw = 0f; private var walk = 0f; private var moved = 0f

    /** out of the frame into the character's space */
    private fun into(px: Float, py: Float, pz: Float, o: FloatArray, oo: Int) { val dx = px - x; val dy = py - y; o[oo] = (dy * cs - dx * sn) / h; o[oo + 1] = -(dx * cs + dy * sn) / h; o[oo + 2] = (pz - z) / h }
    private fun intoDir(dx: Float, dy: Float, dz: Float, o: FloatArray, oo: Int) { o[oo] = dy * cs - dx * sn; o[oo + 1] = -(dx * cs + dy * sn); o[oo + 2] = dz }
    private fun outOf(mx: Float, my: Float, mz: Float, o: FloatArray) { o[0] = x + h * (-my * cs - mx * sn); o[1] = y + h * (-my * sn + mx * cs); o[2] = z + h * mz }

    /** how much more they bend for what is over the head, here and a step on */ private var under = 0f
    private fun stoop(act: Act, dt: Float): Float {
        val f = act.roof; if (f == null || being == Act.Body.LIE) { under = max(0f, under - dt * 0.8f); return under }
        val hx = x + h * (-eye[1] * cs - eye[0] * sn); val hy = y + h * (-eye[1] * sn + eye[0] * cs); val top = min(f(hx, hy), f(hx + vx * 0.4f, hy + vy * 0.4f)); val e = z + h * (eye[2] + 0.125f) + 0.025f - top
        if (!started) under = max(0f, e * 1.2f); under = (under + (if (e > 0f) min(1.6f * dt, e * 6f * dt) else if (e < -0.05f) -0.3f * dt else 0f)).coerceIn(0f, 0.75f); return under
    }
    /**
     * One step of the person. [height]: the character's scale; [upF], [upL]: how much the world's up leans forward and to
     * the left of the frame's own (a heeling boat): the person leans against it.
     */
    fun update(act: Act, dtIn: Float, height: Float, upF: Float = 0f, upL: Float = 0f) {
        if (!rig.ok) return
        val dt = dtIn.coerceIn(0f, 0.1f); h = height; time += dt; step = dt
        unlay(); stepDt = dt; root(act, dt)
        val b = ease(0, (act.bend + stoop(act, dt)).coerceIn(0f, 1f), 7f, dt); val tw = ease(1, act.twist.coerceIn(-1.4f, 1.4f), 10f, dt)
        val ln = ease(2, act.lean.coerceIn(-0.6f, 0.6f), 9f, dt) + ease(6, upF.coerceIn(-0.3f, 0.3f) * 0.7f, 5f, dt)
        val si = ease(3, act.side.coerceIn(-0.6f, 0.6f), 9f, dt) + ease(7, upL.coerceIn(-0.3f, 0.3f) * 0.7f, 5f, dt)
        val ly = ease(4, act.lookYaw, 8f, dt); val lp = ease(5, act.lookPitch, 8f, dt)
        feet(act, dt)
        mocap(act, dt)
        targets(act, dt)
        standing(b)
        body(act, b, tw, ln, si, ly)
        if (cb > 0f) mocapBack()
        look(ly, lp, b)
        if (cb > 0f) mocapHead()
        for (i in 0 until n) if (rig.hipJoint[i]) { M.copy(hipD, 0, turn, i * 9); place(i) }
        for (i in 0..1) leg(i)
        kneesApart()
        // something held in both hands: the right arm first, then the thing as it lies in that hand, then the left to where it really is (told beforehand, it was last
        // picture's: on a phone that struggles the hand was centimetres beside the gun)
        val two = act.both; if (two != null && act.right === two.right && arm[1].held) { nearer(two, act.left); oneArm(1, dt); handTurn(1, bz, by); two.lies(hands[1], bz, by); val g = act.left; if (g === two.left && arm[0].held) { aimed(0, arm[0], g); hold(arm[0], arm[0].turn) }; oneArm(0, dt) } else for (s in 0..1) oneArm(s, dt)
        finish()
        started = true
        watch?.invoke(this, act, dt)
    }

    private val bz = FloatArray(3); private val by = FloatArray(3)
    /** his second arm doesn't get that far: he holds the thing so much closer to that shoulder, as anybody would. Both hands come, and the thing with them */
    private fun nearer(two: GunHold, g: Grip?) {
        if (g !== two.left || !arm[0].held || two.stays <= 0f) return; val a = arm[0]; val C = rig.clav[0]; val U = rig.upper[0]; place(C); M.copy(turn, rig.chest * 9, turn, C * 9); place(U); val l = (rig.upperLen[0] + rig.foreLen[0]) * REACH
        val dx = a.w[0] - pos[U * 3]; val dy = a.w[1] - pos[U * 3 + 1]; val dz = a.w[2] - pos[U * 3 + 2]; val d = sqrt(dx * dx + dy * dy + dz * dz); val k = -min(0.14f, soft(d - l)) * two.stays / max(0.05f, d); if (k > -0.001f) return
        outOf(a.gp[0], a.gp[1], a.gp[2], bz); outOf(a.gp[0] + dx * k, a.gp[1] + dy * k, a.gp[2] + dz * k, by); for (q in 0..2) by[q] -= bz[q]; two.moved(by); aimed(1, arm[1], two.right); hold(arm[1], arm[1].turn)
    }
    private fun oneArm(s: Int, dt: Float) { arm(s, dt); if (recW > 0f) standArm(s); if (gaitW > 0f) gaitArm(s); if (cb > 0f) mocapArm(s, cb); if (!arm[s].held) { human(s); clear(s) } else outs[s].fill(0f); calm(s, if (cb > 0.5f) 24f else 11f) }

    /** the act goes on in another frame (off one boat, onto the next): the body is where it was, only its numbers change. The new frame sees the old one's origin at ([dx], [dy], [dz]), turned by [dyaw] */
    fun reframe(dx: Float, dy: Float, dz: Float, dyaw: Float) {
        if (!started) return; val c = cos(dyaw); val s = sin(dyaw)
        fun at(a: FloatArray, b: FloatArray, i: Int) { val u = a[i]; val v = b[i]; a[i] = c * u - s * v + dx; b[i] = s * u + c * v + dy }
        var u = x; var v = y; x = c * u - s * v + dx; y = s * u + c * v + dy; z += dz; yaw = M.wrap(yaw + dyaw); u = ax; v = ay; ax = c * u - s * v + dx; ay = s * u + c * v + dy; ayaw = M.wrap(ayaw + dyaw)
        u = ex; v = ey; ex = c * u - s * v; ey = s * u + c * v; u = evx; v = evy; evx = c * u - s * v; evy = s * u + c * v; u = vx; v = vy; vx = c * u - s * v; vy = s * u + c * v; cs = cos(yaw); sn = sin(yaw)
        for (i in 0..1) { at(fx, fy, i); at(sx, sy, i); at(gx, gy, i); fz[i] += dz; sz[i] += dz; gz[i] += dz; fw[i] = M.wrap(fw[i] + dyaw); syaw[i] = M.wrap(syaw[i] + dyaw); gw[i] = M.wrap(gw[i] + dyaw) }
    }
    /** what the person is doing: act.body, but on their feet as long as they are not where they are to sit or kneel */
    private var being = Act.Body.STAND; private var afar = false
    private fun root(act: Act, dt: Float) {
        val late = hypot(ex, ey) + (if (started) hypot(act.x - ax, act.y - ay).let { if (it > 0.1f) it else 0f } else 0f)
        being = if (started && act.body != Act.Body.STAND && act.body != Act.Body.LIE && late > (if (being == act.body) 0.55f else 0.12f + (if (mode[0] > 0.99f && !afar) 0.43f else 0f))) Act.Body.STAND else act.body
        afar = being != act.body
        val floor = if (act.body == Act.Body.SIT) act.z - act.seat else act.z
        val dx = act.x - ax; val dy = act.y - ay; val dyaw = M.wrap(act.yaw - ayaw)
        if (!started || hypot(dx, dy) > 4f || abs(floor - z) > 2.5f) {
            started = false
            ex = 0f; ey = 0f; eyaw = 0f; evx = 0f; evy = 0f; evyaw = 0f; vx = 0f; vy = 0f; vyaw = 0f; walk = 0f; z = floor
            for (i in 0..3) mode[i] = if (being.ordinal == i) 1f else 0f
        } else if (dt > 0f) {
            // the act moves at a person's pace: the root goes with it. It jumps: the root walks there after it
            if (hypot(dx, dy) > 3.5f * dt + 0.03f) { ex -= dx; ey -= dy }
            if (abs(dyaw) > 5f * dt + 0.05f) eyaw = M.wrap(eyaw - dyaw) else if (being == Act.Body.STAND && act.clipLegs < 0.3f && abs(dyaw) > TURN_V * dt) eyaw = M.wrap(eyaw - (dyaw - sign(dyaw) * TURN_V * dt))   // no faster than the feet can follow
            val w = 5.5f; val k = 1f / (1f + 2f * w * dt + w * w * dt * dt)
            var gox = (evx - w * w * ex * dt) * k - evx; var goy = (evy - w * w * ey * dt) * k - evy; val gl = hypot(gox, goy)
            if (gl > 7f * dt) { gox *= 7f * dt / gl; goy *= 7f * dt / gl }                 // nobody starts at full pace
            evx += gox; evy += goy
            val vm = hypot(evx, evy); if (vm > 1.35f) { evx *= 1.35f / vm; evy *= 1.35f / vm }
            ex += evx * dt; ey += evy * dt
            // up or down a high step nobody goes at a street's pace: the feet take their time, the root waits for them and catches up after it
            if (act.ground != null && being == Act.Body.STAND && act.hold < 0 && (act.left == null || act.right == null)) {
                val mx = act.x + ex - x; val my = act.y + ey - y; val go = hypot(mx, my)
                if (go > 0.2f * dt) { val ux = mx / go; val uy = my / go; val g = act.ground!!; val a0 = g(x - ux * 0.12f, y - uy * 0.12f); val rise = max(abs(g(x + ux * 0.18f, y + uy * 0.18f) - a0), abs(g(x + ux * 0.40f, y + uy * 0.40f) - a0))
                    if (rise > 0.22f) { val late0 = hypot(ex, ey); val top = max(1.5f / (1f + 3.4f * (rise - 0.1f)), (late0 - 0.55f) * 3f) * dt; if (go > top) { ex -= ux * (go - top); ey -= uy * (go - top) } } }
            }
            evyaw = ((evyaw - 36f * eyaw * dt) / (1f + 12f * dt + 36f * dt * dt)).coerceIn(-TURN_V, TURN_V); eyaw += evyaw * dt
            // on steps the hips go by the two feet, not by the edge the middle happens to be over
            val on = if (act.ground != null && being == Act.Body.STAND) 0.5f * ((if (swing[0] >= 0f) gz[0] else fz[0]) + (if (swing[1] >= 0f) gz[1] else fz[1])) else floor
            z += ((if (act.hold >= 0) act.z else if (act.clipLegs > 0.3f && act.ground == null) floor else on) - z) * (1f - exp(-dt * (if (act.clipLegs > 0.3f) 90f else if (act.hold >= 0) 16f else 7f)))
        }
        val ox = x; val oy = y; val oyaw = yaw
        ax = act.x; ay = act.y; ayaw = act.yaw
        x = act.x + ex; y = act.y + ey; yaw = act.yaw + eyaw; cs = cos(yaw); sn = sin(yaw)
        moved = if (started) hypot(x - ox, y - oy) else 0f
        if (started && dt > 0f) {
            val k = 1f - exp(-dt * 14f)
            vx += ((x - ox) / dt - vx) * k; vy += ((y - oy) / dt - vy) * k; vyaw += (M.wrap(yaw - oyaw) / dt - vyaw) * k
            walk += (M.smooth((hypot(vx, vy) - 0.06f) / 0.5f) - walk) * (1f - exp(-dt * 9f))
        }
        // from one way of being to another: about a second
        var sum = 0f; val st = dt / (if (being == Act.Body.LIE || mode[3] > 0f) 1.3f else 0.95f)
        for (i in 0..3) {
            mode[i] = if (being.ordinal == i) min(1f, mode[i] + st) else max(0f, mode[i] - st)
            mw[i] = M.smooth(mode[i]); sum += mw[i]
        }
        for (i in 0..3) mw[i] /= max(1e-4f, sum)
    }

    private fun under(act: Act, x: Float, y: Float, floor: Float) = if (being == Act.Body.STAND) act.ground?.invoke(x, y) ?: floor else floor
    // ---- the feet: planted in the frame, or on their way to the next place
    private val fx = FloatArray(2); private val fy = FloatArray(2); private val fz = FloatArray(2); private val fw = FloatArray(2)   // flat on the floor under the ankle, and yaw
    private val sx = FloatArray(2); private val sy = FloatArray(2); private val sz = FloatArray(2); private val syaw = FloatArray(2) // where the step began
    private val gx = FloatArray(2); private val gy = FloatArray(2); private val gw = FloatArray(2); private val gz = FloatArray(2)                                   // where it goes
    /** how far the foot turns in this step */ private val turnBy = FloatArray(2)
    private val swing = floatArrayOf(-1f, -1f); private val stepLen = FloatArray(2)
    /** heel up (+) or toes up (-) */
    private val roll = FloatArray(2); private val toes = FloatArray(2); private val rollV = FloatArray(2); private val toesV = FloatArray(2)
    private var lay = false; private var held = -1
    private var weight = 0.5f                                                // on the left foot
    private val hm = FloatArray(3)
    /** foot [i] planted? and where it stands, in the frame (flat, under the ankle) */
    fun planted(i: Int) = swing[i] < 0f
    /** for the tests: how far foot [i] is turned out from the way the person faces, (+) left */ fun footTurn(i: Int) = M.wrap(fw[i] - yaw)
    fun footAt(i: Int, o: FloatArray) { o[0] = fx[i]; o[1] = fy[i]; o[2] = fz[i] }

    /** where foot [i] belongs with the root at (rx, ry, ryaw): [hm] = x, y, yaw */
    private fun home(act: Act, i: Int, rx: Float, ry: Float, ryaw: Float) {
        val sd = if (i == 0) 1f else -1f; var f: Float; val l: Float; var out = 0.06f
        when (being) {
            Act.Body.SIT -> { val sh = act.seat / h; f = (rig.thighLen[i] * 0.93f + max(0f, 0.36f - sh) * 0.9f) * h; l = max(0.11f, act.stance * 0.42f) }
            Act.Body.KNEEL -> { l = 0.12f; if (i == 0) f = rig.thighLen[0] * 0.93f * h else { f = -(kneeBack() - 0.02f) * h; out = 0f } }
            else -> { l = act.stance * 0.5f + (min(act.stance * 0.5f, 0.085f) - act.stance * 0.5f) * walk; f = act.stride * 0.5f * (1f - walk) * sd }
        }
        val c = cos(ryaw); val s = sin(ryaw)
        hm[0] = rx + c * f - s * l * sd; hm[1] = ry + s * f + c * l * sd; hm[2] = ryaw + out * sd
    }
    /** kneeling: how far behind the knee the flat foot would be, so that with the heel up the shin lies on the floor */
    private fun kneeBack(): Float {
        val a = rig.foot[1]; val t = rig.toe[1]; val by = rig.d(a, t, 1); val bz = rig.d(a, t, 2)
        // the ankle once the foot has rolled up on its ball
        val ya = by - (by * cos(KNEE_ROLL) - bz * sin(KNEE_ROLL)); val za = rig.footZ + bz - (by * sin(KNEE_ROLL) + bz * cos(KNEE_ROLL))
        val dz = za - KNEE_R
        return sqrt(max(0.01f, rig.calfLen[1] * rig.calfLen[1] - dz * dz)) - ya
    }

    // ---- the recorded walk's own feet (assets/jobs/walk.bin): how the foot flies, rolls over heel and toes, on whatever stride this person makes
    private val W = 27; private var walkFor: Mocap.Clip? = null; private val wp = FloatArray(Mocap.SIZE)
    /** in the air, by how far the step has got (0..1): how much of the way is done, how high the flat foot is (m of height 1), the foot's and the toes' pitch */
    private val flyE = FloatArray(W); private val flyH = FloatArray(W); private val flyR = FloatArray(W); private val flyT = FloatArray(W)
    /** on the ground, by how far the foot is behind the hips (cycles): its pitch, the toes'; the hips' height (m of height 1), by the phase of the walk */
    private val onB = FloatArray(W); private val onR = FloatArray(W); private val onT = FloatArray(W); private val hipZ = FloatArray(W); private var walkCycle = 1f
    private fun pitchOf(b: Int): Float { Mocap.matrix(wp, 9 + 4 * b, m1, 0); return atan2(m1[7], m1[8]) }
    /** the flat foot under a pitched one: it turned over its ball or its heel (left foot); leaves y (behind), z in v3 */
    private fun flat(r: Float) {
        val a = rig.foot[0]; val t = rig.toe[0]; val by = if (r >= 0f) rig.d(a, t, 1) else 0.05f; val bz = if (r >= 0f) rig.d(a, t, 2) else -rig.footZ
        v3[1] = wp[4] * legLen - (by - (by * cos(r) - bz * sin(r))); v3[2] = wp[5] * legLen - (bz - (by * sin(r) + bz * cos(r)))
    }
    private fun learnWalk(c: Mocap.Clip) {
        walkFor = c; val n = c.seconds
        // how fast the ground goes by under the standing foot (m per second of the clip)
        c.at(0.533f * n, false, wp); val y0 = wp[4]; c.at(0.733f * n, false, wp); val v = (wp[4] - y0) * legLen / (0.2f * n); walkCycle = v * n
        val off = 0.02f; val on = 0.45f; val y = FloatArray(W); val z = FloatArray(W)
        for (i in 0 until W) { val f = i / (W - 1f); val t = (off + (on - off) * f) * n; c.at(t, false, wp); flyR[i] = pitchOf(Mocap.FOOT); flyT[i] = pitchOf(Mocap.TOE); flat(flyR[i]); y[i] = -v3[1] + v * (t - off * n); z[i] = v3[2] }
        val go = (y[W - 1] - y[0]).coerceAtLeast(0.1f)
        for (i in 0 until W) { val f = i / (W - 1f); flyE[i] = ((y[i] - y[0]) / go).coerceIn(0f, 1f); flyH[i] = max(0f, z[i] - z[0] - (z[W - 1] - z[0]) * f) }
        for (i in 0 until W) { val t = (on + (1f + off - on) * i / (W - 1f)) * n; c.at(t, false, wp); onR[i] = pitchOf(Mocap.FOOT); onT[i] = pitchOf(Mocap.TOE); flat(onR[i]); onB[i] = max(v3[1] / walkCycle, if (i > 0) onB[i - 1] + 1e-3f else -9f) }
        for (i in 0 until W) { c.at(i / (W - 1f) * n, false, wp); hipZ[i] = (tall(wp[2]) + 0.010f) * legLen + rig.footZ }
    }
    /** the recorded skeleton keeps its knees some 15 degrees more bent than people do: the straighter the leg, the more of that goes */
    private fun tall(z: Float) = z + 0.024f * M.smooth((z - 0.90f) / 0.07f)
    private fun of(a: FloatArray, u: Float): Float { val f = u.coerceIn(0f, 1f) * (W - 1); val i = min(W - 2, f.toInt()); return a[i] + (a[i + 1] - a[i]) * (f - i) }
    private fun behind(b: Float): Float { var i = 0; while (i < W - 2 && onB[i + 1] < b) i++; return (i + ((b - onB[i]) / (onB[i + 1] - onB[i])).coerceIn(0f, 1f)) / (W - 1f) }
    /** how much of the walk's feet is the recording's: forwards, and no step up or down */
    private var stepW = 0f
    /** a short step lifts and rolls the foot much less than a long one */
    private fun small(cyc: Float) = min(1f, cyc / (walkCycle * h)).pow(1.6f)
    /** 1: the ground goes up or down in steps here */
    private var steps = 0f

    /** the least there is between the ankles, sideways (m of height 1): the legs never cross */ private val APART = 0.125f
    /** a place (px, py) for foot [i], out of the way of the other one at (ox, oy) seen by somebody who faces [ryaw]; into [hm] */
    private fun apart(i: Int, px: Float, py: Float, ox: Float, oy: Float, ryaw: Float) {
        val sd = if (i == 0) 1f else -1f; val c = cos(ryaw); val s = sin(ryaw); val dx = px - ox; val dy = py - oy; val fwd = dx * c + dy * s; val left = (-dx * s + dy * c) * sd; val want = APART * h
        val push = max(0f, want - left) * M.smooth((0.62f - abs(fwd)) / 0.30f) * sd; hm[0] = px - s * push; hm[1] = py + c * push
    }
    private fun feet(act: Act, dt: Float) {
        val floor = if (act.body == Act.Body.SIT) act.z - act.seat else act.z
        if (!started || lay && being != Act.Body.LIE) {
            // (getting up from a bed: the feet, up to now lying with the legs, come down where they are wanted)
            for (i in 0..1) { home(act, i, act.x, act.y, act.yaw); fx[i] = hm[0]; fy[i] = hm[1]; fz[i] = floor; fw[i] = hm[2]; swing[i] = -1f }
            weight = 0.5f
        }
        lay = mode[3] > 0.98f
        val v = hypot(vx, vy); val dx = if (v > 1e-3f) vx / v else cs; val dy = if (v > 1e-3f) vy / v else sn
        // the length of a whole cycle (two steps): longer the faster, much shorter sideways
        val leg = (rig.thighLen[0] + rig.calfLen[0]) * h / 0.885f
        val along = abs(dx * cs + dy * sn); val backwards = dx * cs + dy * sn < -0.3f
        val sf = (0.42f + 0.66f * v).coerceIn(0.42f, 1.75f) * leg * (if (backwards) 0.75f else 1f) * (1f - 0.35f * sv[0]); val sl = max(0.36f, act.stance * 1.15f)
        var cyc = 1f / sqrt((along / sf).pow(2) + max(0f, 1f - along * along) / (sl * sl))
        // on steps: one at a time, not two
        val climb = if (act.ground == null || being != Act.Body.STAND || v < 0.05f) 0f else M.smooth((abs(under(act, x + dx * 0.5f, y + dy * 0.5f, floor) - under(act, x - dx * 0.25f, y - dy * 0.25f, floor)) - 0.10f) / 0.15f)
        steps += (climb - steps) * (1f - exp(-dt * 6f)); if (steps > 0.01f) cyc += (min(cyc, max(0.64f, v * 0.62f)) - cyc) * steps
        val walking = being == Act.Body.STAND && walk > 0.03f && v > 0.05f
        Mocap.clip("walk")?.let { if (walkFor !== it) learnWalk(it) }
        val rec = if (walkFor == null || !walking || backwards) 0f else walk * M.smooth((v - 0.12f) / 0.4f) * M.smooth(((dx * cs + dy * sn) - 0.45f) / 0.4f); stepW += (rec - stepW) * (1f - exp(-dt * 8f))
        if (act.hold >= 0 && started && being == Act.Body.STAND) {
            // told where: this foot goes there, the other stays put
            val i = act.holdFoot; val o = 1 - i; if (swing[o] >= 0f) { val k = 1f - exp(-dt * 20f); fx[o] += (gx[o] - fx[o]) * k; fy[o] += (gy[o] - fy[o]) * k; fz[o] += (gz[o] - fz[o]) * k; swing[o] = max(swing[o], 0.6f) + dt * 3f; if (swing[o] >= 1f) swing[o] = -1f }
            if (act.hold != held) { held = act.hold; sx[i] = fx[i]; sy[i] = fy[i]; sz[i] = fz[i]; syaw[i] = fw[i]; swing[i] = 0f }
            val u = act.holdT.coerceIn(0f, 1f); gx[i] = act.holdAt[0]; gy[i] = act.holdAt[1]; gz[i] = act.holdAt[2]; gw[i] = act.holdAt[3]; stepLen[i] = hypot(gx[i] - sx[i], gy[i] - sy[i])
            if (u < 1f) { // up first, over, then down on it: an arc, not a ramp
                val e = M.smooth((u - 0.12f) / 0.80f); val top = max(sz[i], gz[i]) + act.holdUp; swing[i] = u
                fx[i] = sx[i] + (gx[i] - sx[i]) * e; fy[i] = sy[i] + (gy[i] - sy[i]) * e; fw[i] = syaw[i] + M.wrap(gw[i] - syaw[i]) * M.smooth(u)
                fz[i] = if (u < 0.48f) sz[i] + (top - sz[i]) * M.smooth(u / 0.48f) else gz[i] + (top - gz[i]) * (1f - M.smooth((u - 0.48f) / 0.52f))
            } else { swing[i] = -1f; fx[i] = gx[i]; fy[i] = gy[i]; fz[i] = gz[i]; fw[i] = gw[i] }
        } else { held = -1
        for (i in 0..1) if (swing[i] >= 0f) {
            val rate = max(if (dt > 0f) moved / dt / (0.38f * cyc) else 0f, 1f / 0.46f).coerceAtLeast(min(4f, abs(vyaw) * 1.6f)).coerceAtMost(4.4f).coerceAtMost(max(1.7f, 3.0f / max(0.3f, stepLen[i] + 1.2f * abs(gz[i] - sz[i]))))   // a foot is only so fast
            swing[i] += rate * dt
            val left = max(0f, 1f - swing[i]) / rate
            if (walking) {
                home(act, i, x + vx * left, y + vy * left, yaw + (vyaw * left).coerceIn(-0.7f, 0.7f))
                hm[0] += dx * 0.24f * cyc * walk; hm[1] += dy * 0.24f * cyc * walk
            } else home(act, i, act.x, act.y, act.yaw)
            // (a change of mind while the foot is in the air: it goes there at a foot's speed, and another step does the rest)
            val cx = hm[0] - gx[i]; val cy = hm[1] - gy[i]; val cl = hypot(cx, cy); val k = if (cl > 1e-5f) min(1f, 2.6f * dt / cl) else 1f
            gx[i] += cx * k; gy[i] += cy * k; if (being == Act.Body.STAND) { val o = 1 - i; val w2 = hm[2]; apart(i, gx[i], gy[i], if (swing[o] >= 0f) gx[o] else fx[o], if (swing[o] >= 0f) gy[o] else fy[o], yaw + vyaw * left); gx[i] = hm[0]; gy[i] = hm[1]; hm[2] = w2 }; val tw0 = M.wrap(hm[2] - gw[i]).coerceIn(-8f * dt, 8f * dt); gw[i] += tw0; turnBy[i] += tw0
            stepLen[i] = hypot(gx[i] - sx[i], gy[i] - sy[i])
            val e = M.smooth(swing[i]).let { it + (of(flyE, swing[i]) - it) * stepW }; val up = sin(PI.toFloat() * swing[i].coerceIn(0f, 1f))
            fx[i] = sx[i] + (gx[i] - sx[i]) * e; fy[i] = sy[i] + (gy[i] - sy[i]) * e
            if (being == Act.Body.STAND) { val o = 1 - i; apart(i, fx[i], fy[i], fx[o], fy[o], yaw); val k = M.smooth(swing[i] * 5f); fx[i] += (hm[0] - fx[i]) * k; fy[i] += (hm[1] - fy[i]) * k }
            // up early for a step up, down late for a step down
            gz[i] += (under(act, gx[i], gy[i], floor) - gz[i]).coerceIn(-4f * dt, 4f * dt); val rise = gz[i] - sz[i]
            val ez = M.smooth(swing[i] * (1.7f - 0.45f * M.smooth((rise - 0.12f) / 0.2f)) - (0.7f - 0.25f * stepW) * M.smooth(0.5f - rise * 10f))
            fz[i] = sz[i] + rise * ez + (0.022f + 0.05f * min(1f, stepLen[i] / 0.5f)) * h * up * (1f - stepW) + of(flyH, swing[i]) * M.smooth(swing[i] * 6f) * h * small(cyc) * stepW * (1f - 0.7f * M.smooth(abs(rise) / 0.14f)) + min(0.13f, max(0f, abs(rise) - 0.02f) * (if (rise < 0f) 0.5f - 0.3f * stepW else 0.5f)) * up
            // (the toes come round early in the step; more than half a turn is still the same way round)
            fw[i] = syaw[i] + turnBy[i] * M.smooth(swing[i] * 1.5f); if (being == Act.Body.STAND) { val d = turnBy[i] * (M.smooth(swing[i] * 1.5f) - 1f) + M.wrap(gw[i] - yaw); val hi = if (i == 0) 0.80f else 0.50f; val lo = if (i == 0) -0.50f else -0.80f; if (d > hi || d < lo) { val w = d.coerceIn(lo, hi) - d; fw[i] += w * M.smooth(swing[i] * 3f) } }
            if (swing[i] >= 1f) { swing[i] = -1f; fz[i] = gz[i] }
        } else { val f = under(act, fx[i], fy[i], floor); if (abs(fz[i] - f) < 0.08f) fz[i] += (f - fz[i]) * (1f - exp(-dt * 12f)) }
        if (swing[0] < 0f && swing[1] < 0f && mw[3] < 0.5f && dt > 0f) {
            var lift = -1
            if (walking) {
                // how far each foot is behind the root along the way it goes; when the middle of the two falls behind, the
                // last one steps (a steady walk comes out of this by itself, from any start)
                val b0 = (x - fx[0]) * dx + (y - fy[0]) * dy; val b1 = (x - fx[1]) * dx + (y - fy[1]) * dy
                if ((b0 + b1) * 0.5f > 0.13f * cyc || max(b0, b1) > 0.42f * cyc || steps < 0.05f && (taut[0] && b0 > b1 || taut[1] && b1 > b0)) lift = if (abs(b0 - b1) < 0.03f) (if (dy * cs - dx * sn >= 0f) 0 else 1) else if (b0 > b1) 0 else 1
                // sideways: the foot on that side goes first, the other one closes up to it, never past it
                val ld = dy * cs - dx * sn; if (lift >= 0 && abs(ld) > 0.5f) { val gap = -(fx[0] - fx[1]) * sn + (fy[0] - fy[1]) * cs; val lead = if (ld > 0f) 0 else 1; lift = if (gap < APART * h + 0.09f) lead else 1 - lead }
            } else {
                var worst = if (being == Act.Body.SIT) 0.13f else 0.075f
                for (i in 0..1) {
                    home(act, i, act.x, act.y, act.yaw)
                    val e = hypot(fx[i] - hm[0], fy[i] - hm[1]) + 0.25f * abs(M.wrap(fw[i] - hm[2])) + (if (abs(fz[i] - under(act, fx[i], fy[i], floor)) >= 0.04f) 1f else 0f)
                    if (e > worst) { worst = e; lift = i }
                }
            }
            if (lift >= 0) { swing[lift] = 0f; sx[lift] = fx[lift]; sy[lift] = fy[lift]; sz[lift] = fz[lift]; syaw[lift] = fw[lift]; turnBy[lift] = 0f
                if (walking) { home(act, lift, x + vx * 0.4f, y + vy * 0.4f, yaw + (vyaw * 0.4f).coerceIn(-0.7f, 0.7f)); hm[0] += dx * 0.24f * cyc * walk; hm[1] += dy * 0.24f * cyc * walk } else home(act, lift, act.x, act.y, act.yaw)
                gx[lift] = hm[0]; gy[lift] = hm[1]; gw[lift] = hm[2]; turnBy[lift] = M.wrap(yaw - syaw[lift]) + M.wrap(hm[2] - yaw); gz[lift] = under(act, hm[0], hm[1], floor) }
        }
        }
        for (i in 0..1) {
            if (started && being == Act.Body.STAND && act.hold < 0) { val e = M.wrap(fw[i] - yaw); val m = if (i == 0) (if (e > 0f) 0.85f else 0.55f) else (if (e < 0f) 0.85f else 0.55f); if (abs(e) > m) fw[i] = M.wrap(fw[i] + (sign(e) * m - e) * (1f - exp(-dt * 18f))) }
            // heel and toes
            var to = 0f; var tt = 0f
            if (swing[i] >= 0f) {
                val k = (stepLen[i] / 0.7f).coerceIn(0.25f, 1f); val s = swing[i]
                to = (if (s < 0.25f) 0.95f * M.smooth(s * 4f) else 0.95f - 1.25f * M.smooth((s - 0.25f) / 0.5f)) * k
                tt = max(0f, to) * 0.5f * M.smooth(s * 4f)
            } else if (walking && !backwards) {
                val b = (x - fx[i]) * dx + (y - fy[i]) * dy
                to = 0.8f * M.smooth((b - 0.08f * cyc) / (0.32f * cyc)) * walk * min(1f, cyc / 1.2f) * along
            }
            if (stepW > 0f) {
                // the foot as recorded: down on the heel, flat, up over the ball, the toes last; smaller on small steps
                val big = small(cyc); val r1: Float; val t1: Float
                if (swing[i] >= 0f) { r1 = of(flyR, swing[i]); t1 = of(flyT, swing[i]) } else { val u = behind(((x - fx[i]) * dx + (y - fy[i]) * dy) / cyc); r1 = of(onR, u); t1 = of(onT, u) }
                val lvl = 1f - 0.7f * M.smooth(abs(if (swing[i] >= 0f) gz[i] - sz[i] else fz[i] - fz[1 - i]) / 0.14f)
                to += (r1 * big * lvl - to) * stepW; tt += (max(0f, t1) * big * lvl - tt) * stepW
            }
            if (i == 1 && mode[2] > 0f) { to += (KNEE_ROLL - to) * mw[2]; tt *= 1f - mw[2] }
            // (a foot has weight: its turning speeds up and slows down)
            if (!started) { roll[i] = to; toes[i] = tt; rollV[i] = 0f; toesV[i] = 0f } else { val w = if (swing[i] >= 0f) 42f else 34f; val e = exp(-w * dt); var d = roll[i] - to; var c = (rollV[i] + w * d) * dt; rollV[i] = (rollV[i] - w * c) * e; roll[i] = to + (d + c) * e; d = toes[i] - tt; c = (toesV[i] + w * d) * dt; toesV[i] = (toesV[i] - w * c) * e; toes[i] = tt + (d + c) * e }
            sole(i)
        }
        val to = if (swing[0] >= 0f) 0f else if (swing[1] >= 0f) 1f else 0.5f
        weight += (to - weight) * (1f - exp(-dt * 8f))
    }
    /** foot [i] as it is rolled now: its ankle in the character's space, the foot turned over its ball, or over its heel */
    private fun sole(i: Int) {
        into(fx[i], fy[i], fz[i], v0, 0); val r = roll[i]
        M.axis(0f, 0f, 1f, fw[i] - yaw, toeD, i * 9); M.axis(1f, 0f, 0f, r, m0, 0); M.mul(toeD, i * 9, m0, 0, footD, i * 9)
        val a = rig.foot[i]; val t = rig.toe[i]
        val bx = if (r >= 0f) rig.d(a, t, 0) else 0f; val by = if (r >= 0f) rig.d(a, t, 1) else 0.05f; val bz = if (r >= 0f) rig.d(a, t, 2) else -rig.footZ
        M.apply(toeD, i * 9, bx, by, bz, v1, 0); M.apply(footD, i * 9, bx, by, bz, v2, 0)
        for (q in 0..2) ankle[i * 3 + q] = v0[q] + v1[q] - v2[q]
        ankle[i * 3 + 2] += rig.footZ
        M.axis(1f, 0f, 0f, if (r < 0f) r else toes[i], m0, 0); M.mul(toeD, i * 9, m0, 0, toeD, i * 9)
    }
    /** walking off a foot: before the leg is out straight the heel comes up and the knee gives, as it does before every step; else the knee locks and then snaps */
    private fun heelUp(i: Int) {
        taut[i] = false; if (swing[i] >= 0f || walk < 0.05f || cl > 0.5f) return; val T = rig.thigh[i]; val l = (rig.thighLen[i] + rig.calfLen[i]) * 0.978f; val r0 = roll[i]
        for (it in 0..3) { hipPoint(T, v4, 0); val dy = ankle[i * 3 + 1] - v4[1]; if (dy < 0.02f) break; val dx = ankle[i * 3] - v4[0]; val dz = ankle[i * 3 + 2] - v4[2]; val over = sqrt(dx * dx + dy * dy + dz * dz) - l; if (over < 0.0005f) break; roll[i] = min(max(r0, 1.0f), max(0f, roll[i]) + over * 6f * M.smooth(dy / 0.12f)); sole(i) }
        run { hipPoint(T, v4, 0); val dx = ankle[i * 3] - v4[0]; val dy = ankle[i * 3 + 1] - v4[1]; val dz = ankle[i * 3 + 2] - v4[2]; taut[i] = sqrt(dx * dx + dy * dy + dz * dz) > l * 1.006f }
        // (and it gets there at a heel's pace)
        if (step > 0f && roll[i] > r0) { val v = min((roll[i] - r0) / step, rollV[i] + 60f * step); roll[i] = r0 + v * step; rollV[i] = max(rollV[i], v * 0.5f); sole(i) }
    }
    private val ankle = FloatArray(6); private val footD = FloatArray(18); private val toeD = FloatArray(18)
    private val v0 = FloatArray(3); private val v1 = FloatArray(3); private val v2 = FloatArray(3); private val v3 = FloatArray(3); private val v4 = FloatArray(3)
    private val m0 = FloatArray(9); private val m1 = FloatArray(9); private val m2 = FloatArray(9); private val m3 = FloatArray(9); private val m4 = FloatArray(9)

    // ---- hips and back
    private val hip = FloatArray(3); private val hipD = FloatArray(9); private val bendV = FloatArray(3)
    private fun hipPoint(j: Int, o: FloatArray, oo: Int) {
        M.apply(hipD, 0, rig.rest[j * 3] - rig.hipRest[0], rig.rest[j * 3 + 1] - rig.hipRest[1], rig.rest[j * 3 + 2] - rig.hipRest[2], o, oo)
        for (q in 0..2) o[oo + q] += hip[q]
    }
    private fun place(i: Int) {
        val p = rig.parent[i]
        if (rig.hipJoint[i]) { hipPoint(i, pos, i * 3); return }
        M.apply(turn, p * 9, rig.d(p, i, 0), rig.d(p, i, 1), rig.d(p, i, 2), pos, i * 3)
        for (q in 0..2) pos[i * 3 + q] += pos[p * 3 + q]
    }
    private fun back() {
        for (k in rig.spine.indices) {
            val i = rig.spine[k]; val p = rig.parent[i]
            if (rig.hipJoint[p]) { M.copy(hipD, 0, turn, p * 9); hipPoint(p, pos, p * 3) }
            place(i); val s = rig.spineShare[k]
            M.turn(bendV[0] * s, bendV[1] * s, bendV[2] * s, m0, 0); M.mul(turn, p * 9, m0, 0, turn, i * 9)
        }
    }

    /** standing on it stretches the leg out: time for that foot to step */ private val taut = BooleanArray(2)
    private var hipS = 0f; private var hipV = 0f; private var give = 0f; private var stepDt = 0f
    private fun body(act: Act, b: Float, tw: Float, ln: Float, si: Float, ly: Float) {
        val st = mw[0]; val sit = mw[1]; val kn = mw[2]; val lie = mw[3]
        val legH = rig.hipRest[2] - rig.footZ
        into(fx[0], fy[0], fz[0], v0, 0); into(fx[1], fy[1], fz[1], v1, 0)
        val ahead = (v1[1] - v0[1]).coerceIn(-0.8f, 0.8f) * walk          // the left foot in front of the right
        val br = sin(time * 1.5f + phase); val still = (1f - walk) * st; val sway = sin(time * 0.43f + phase) * still
        val feetYaw = (M.wrap(fw[0] - yaw) + M.wrap(fw[1] - yaw)) * 0.5f
        val pYaw = 0.2f * tw * st - ahead * 0.16f + (feetYaw * 0.45f).coerceIn(-0.4f, 0.4f) * st
        // getting up or down the back leans over the feet
        val tip = 1.7f * (max(st * sit, sit * kn) + 0.6f * st * kn)
        val pPitch = st * (ln * 0.8f + 0.55f * b + 0.05f * walk) + sit * (-0.10f + 0.35f * b + 0.5f * ln) + kn * (0.06f + 0.35f * b + 0.4f * ln) + tip * 0.5f - lie * (PI.toFloat() * 0.5f)
        val drop = (weight - 0.5f) * 0.11f * walk
        val pSide = si * 0.35f - drop + 0.012f * sway
        bendV[0] = st * (ln * 0.2f + 0.80f * b + 0.02f) + sit * (0.10f + 0.6f * b + 0.4f * ln) + kn * (0.05f + 0.75f * b + 0.4f * ln) + lie * 0.7f * b + tip * 0.5f + 0.012f * br
        bendV[1] = si * 0.65f + drop * 1.1f - 0.012f * sway
        bendV[2] = 0.8f * tw * (1f - 0.4f * lie) + ahead * 0.30f + ly.coerceIn(-1.5f, 1.5f) * 0.18f * (1f - lie)
        // the hips: over the feet, sinking and going back as the knees bend; on the seat; over the knee; lying
        hip[0] = st * ((weight - 0.5f) * 0.045f * walk + 0.010f * sway + sin(si) * 0.40f * legH)
        hip[1] = st * (rig.hipRest[1] * 0.5f + 0.20f * b * (1.15f - 0.35f * b) - sin(ln) * 0.55f * legH) + kn * 0.10f * b
        val zs = rig.hipRest[2] - 0.012f - 0.018f * walk - 0.42f * legH * (b * b * 0.45f + b * 0.55f)
        hip[2] = st * zs + sit * (act.seat / h + SEAT_R) + kn * (KNEE_R + rig.thighLen[1] - 0.004f - 0.10f * b) + lie * LIE_R
        M.axis(0f, 0f, 1f, pYaw, hipD, 0); M.axis(1f, 0f, 0f, pPitch, m0, 0); M.mul(hipD, 0, m0, 0, hipD, 0); M.axis(0f, 1f, 0f, pSide, m0, 0); M.mul(hipD, 0, m0, 0, hipD, 0)
        if (recW > 0f) {
            // as a real person stands and bends (assets/jobs/people.bin): the hips over these feet, the back; what is asked on top of it (a lean, a turn) on top of it
            val k = recW; val mx = (ankle[0] + ankle[3]) / 2; val my = (ankle[1] + ankle[4]) / 2
            hip[0] += (mx + recHip[0] + sin(si) * 0.40f * legH - hip[0]) * k * (1f - walk); hip[1] += (my + recHip[1] - sin(ln) * 0.55f * legH - hip[1]) * k * (1f - walk); hip[2] += (recHip[2] - hip[2]) * k
            M.axis(0f, 0f, 1f, 0.2f * tw + (feetYaw * 0.45f).coerceIn(-0.4f, 0.4f), m1, 0); M.axis(1f, 0f, 0f, ln * 0.8f, m2, 0); M.mul(m1, 0, m2, 0, m1, 0); M.axis(0f, 1f, 0f, si * 0.35f, m2, 0); M.mul(m1, 0, m2, 0, m1, 0); M.mul(m1, 0, recHipD, 0, m1, 0); mix(hipD, 0, m1, 0, k, hipD, 0)
            bendV[0] += (recBack[0] + ln * 0.2f + 0.010f * br - bendV[0]) * k; bendV[1] += (recBack[1] + si * 0.65f - bendV[1]) * k; bendV[2] += (recBack[2] + 0.8f * tw + ly.coerceIn(-1.5f, 1.5f) * 0.18f - bendV[2]) * k
        }
        if (lie < 0.999f) {
            // the hips' height has weight too: no corners in it
            if (started && step > 0f && st > 0.99f && act.hold < 0 && cl <= 0f) { val w = 26f; val e = exp(-w * step); val d = hipS - hip[2]; val c = (hipV + w * d) * step; hipV = (hipV - w * c) * e; hip[2] += (d + c) * e; hipS = hip[2] } else { hipS = hip[2]; hipV = 0f }
            for (i in 0..1) heelUp(i)
            // never higher than the legs are long
            var top = hip[2]
            for (i in 0..1) {
                hipPoint(rig.thigh[i], v2, 0); val dx = v2[0] - ankle[i * 3]; val dy = v2[1] - ankle[i * 3 + 1]
                val r = (rig.thighLen[i] + rig.calfLen[i]) * 0.9975f
                top = M.softMin(top, hip[2] + ankle[i * 3 + 2] + sqrt(max(0.02f, r * r - dx * dx - dy * dy)) - v2[2], 0.012f)
            }
            // on steps and rails a leg comes to its full length all at once: the hips give way softly, and come back up slowly
            val need = max(0f, hip[2] - top)
            if (act.soft && started && stepDt > 0f) { give += (need - give) * (1f - exp(-stepDt * (if (need > give) 26f else 7f))); hip[2] -= max(give, need - 0.022f) * (1f - lie) } else { give = need; hip[2] += (top - hip[2]) * (1f - lie) }
        }
        if (cl > 0f) { for (q in 0..2) hip[q] += (cpos(0, q) - hip[q]) * cl; Mocap.matrix(cp, 9, m1, 0); mix(hipD, 0, m1, 0, cl, hipD, 0) }
        back()
        // the shoulders go along with a far reach
        val bx = bendV[0]; val by = bendV[1]; val bz = bendV[2]; var wx = 0f; var wy = 0f; var wz = 0f
        for (it in 0..2) {
            var any = false
            for (s in 0..1) {
                val a = arm[s]; if (!a.held) continue
                val e = M.jerk(a.t); if (e <= 0f) continue
                val j = rig.upper[s]; place(rig.clav[s]); M.copy(turn, rig.chest * 9, turn, rig.clav[s] * 9); place(j)
                val dx = a.w[0] - pos[j * 3]; val dy = a.w[1] - pos[j * 3 + 1]; val dz = a.w[2] - pos[j * 3 + 2]; val d = sqrt(dx * dx + dy * dy + dz * dz)
                val over = soft(d - (rig.upperLen[s] + rig.foreLen[s]) * 0.94f) * e; if (over < 1e-4f) continue
                val b0 = rig.spine[0] * 3; val rx = pos[j * 3] - pos[b0]; val ry = pos[j * 3 + 1] - pos[b0 + 1]; val rz = pos[j * 3 + 2] - pos[b0 + 2]
                val k = 0.9f * over / d / max(0.05f, rx * rx + ry * ry + rz * rz)
                M.unapply(hipD, 0, (ry * dz - rz * dy) * k, (rz * dx - rx * dz) * k, (rx * dy - ry * dx) * k, v2, 0)
                wx += v2[0]; wy += v2[1]; wz += v2[2]; any = true
            }
            if (!any) break
            val l = sqrt(wx * wx + wy * wy + wz * wz); if (l > 0.9f) { wx *= 0.9f / l; wy *= 0.9f / l; wz *= 0.9f / l }
            bendV[0] = bx + wx; bendV[1] = by + wy; bendV[2] = bz + wz
            back()
        }
        // (a new thing to reach for: what the back did for the last one goes slowly)
        far(0, wx); far(1, wy); far(2, wz); bendV[0] = bx + far[0]; bendV[1] = by + far[1]; bendV[2] = bz + far[2]; back()
        // and the knees give for what is still too low (a stretcher's handles, a rope on the deck)
        var low = 0f
        if (st + kn > 0f) for (s in 0..1) {
            val a = arm[s]; if (!a.held) continue
            val j = rig.upper[s]; place(rig.clav[s]); M.copy(turn, rig.chest * 9, turn, rig.clav[s] * 9); place(j)
            val dx = a.w[0] - pos[j * 3]; val dy = a.w[1] - pos[j * 3 + 1]; val dz = a.w[2] - pos[j * 3 + 2]; val r = (rig.upperLen[s] + rig.foreLen[s]) * 0.99f
            val flat = min(r * 0.98f, hypot(dx, dy)); val need = -dz - sqrt(r * r - flat * flat) - 0.012f
            low = max(low, min(0.42f, soft(need)) * M.jerk(a.t))
        }
        far(3, low); fresh = false
        if (far[3] > 0f) { hip[2] -= far[3] * (st + kn * 0.08f) * (1f - cl); back() }
    }
    private fun far(i: Int, now: Float) {
        if (!started) farOff[i] = 0f else if (fresh) farOff[i] = far[i] - now else farOff[i] *= exp(-step * 7f)
        // (a back bends at a back's speed, and gets going before it goes fast)
        val to = now + farOff[i]; if (!started) { far[i] = to; farV[i] = 0f } else { val d = to - far[i]; val most = min(3.2f, farV[i] + 22f * step) * step; val go = d.coerceIn(-most, most); far[i] += go; farV[i] = if (step > 1e-5f) abs(go) / step else 0f }
    }
    /** nothing below 0, itself well above, without a corner */
    private fun soft(d: Float): Float { val k = 0.03f; return if (d <= -k) 0f else if (d >= k) d else (d + k) * (d + k) / (4f * k) }

    private fun look(ly: Float, lp: Float, b: Float) {
        val c = rig.chest; val lie = mw[3]
        // where the face should look, against the chest: level with the world, but bowing part of the way with the back
        val bow = (0.42f * b) * (1f - lie)
        M.axis(0f, 0f, 1f, ly + 0.03f * sin(time * 0.31f + phase * 2f), m0, 0); M.axis(1f, 0f, 0f, lp + bow + 0.02f * sin(time * 0.53f + phase), m1, 0); M.mul(m0, 0, m1, 0, m0, 0)
        if (lie > 0f) { M.mul(turn, c * 9, m0, 0, m1, 0); mix(m0, 0, m1, 0, lie, m0, 0) }
        M.tmul(turn, c * 9, m0, 0, m1, 0); M.log(m1, 0, v0, 0)
        v0[0] = v0[0].coerceIn(-0.95f, 0.9f); v0[1] = v0[1].coerceIn(-0.5f, 0.5f); v0[2] = v0[2].coerceIn(-1.25f, 1.25f)
        val parts = rig.neck.size; var used = 0f
        for (k in 0 until parts) {
            val i = rig.neck[k]; place(i); val s = 0.46f / parts; used += s
            M.turn(v0[0] * s, v0[1] * s, v0[2] * s, m1, 0); M.mul(turn, rig.parent[i] * 9, m1, 0, turn, i * 9)
        }
        val i = rig.head; place(i); val s = 1f - used
        M.turn(v0[0] * s, v0[1] * s, v0[2] * s, m1, 0); M.mul(turn, rig.parent[i] * 9, m1, 0, turn, i * 9)
        M.apply(turn, i * 9, 0f, -1f, 0f, face, 0); M.apply(turn, i * 9, 0f, -0.09f, 0.07f, eye, 0); for (q in 0..2) eye[q] += pos[i * 3 + q]
    }
    /** part [t] of the way from turn [a] to turn [b] */
    private fun mix(a: FloatArray, ao: Int, b: FloatArray, bo: Int, t: Float, o: FloatArray, oo: Int) {
        if (t >= 1f) { M.copy(b, bo, o, oo); return }
        // b a^T, some of it, then a
        for (r in 0..2) for (c in 0..2) mm[r * 3 + c] = b[bo + r * 3] * a[ao + c * 3] + b[bo + r * 3 + 1] * a[ao + c * 3 + 1] + b[bo + r * 3 + 2] * a[ao + c * 3 + 2]
        M.log(mm, 0, mv, 0); M.turn(mv[0] * t, mv[1] * t, mv[2] * t, mm, 0); M.mul(mm, 0, a, ao, o, oo)
    }
    private val mm = FloatArray(9); private val mv = FloatArray(3)
    private val was = FloatArray(54); private val wasV = FloatArray(6); private val calmF = FloatArray(135); private val calmR = FloatArray(9)
    /** the last word on an arm that is on its way: no joint turns faster than [most] (rad/s), nor starts all at once, whatever the ways it is mixed from make of it */
    private fun calm(s: Int, most: Float) {
        val H = rig.hand[s]; val on = arm[s].held && arm[s].t >= 1f; var moved = false
        for (k in 0..2) { val p = if (k == 0) rig.chest else if (k == 1) rig.upper[s] else rig.fore[s]; val j = if (k == 0) rig.upper[s] else if (k == 1) rig.fore[s] else H; val o = s * 27 + k * 9; val vi = s * 3 + k
            // (what hangs further down the arm goes on in its own way)
            M.tmul(if (k == 0) turn else calmP, if (k == 0) p * 9 else (k - 1) * 9, turn, j * 9, calmR, 0); if (k < 2) M.copy(turn, j * 9, calmP, k * 9)
            if (started) { for (r in 0..2) for (c in 0..2) mm[r * 3 + c] = calmR[r * 3] * was[o + c * 3] + calmR[r * 3 + 1] * was[o + c * 3 + 1] + calmR[r * 3 + 2] * was[o + c * 3 + 2]
                M.log(mm, 0, mv, 0); val an = sqrt(mv[0] * mv[0] + mv[1] * mv[1] + mv[2] * mv[2]); val lim = min((if (on) HELD else most) * step, wasV[vi] * step + (if (on) HELD else 7f) * step); val go = min(an, lim); wasV[vi] = if (step > 1e-5f) go / step else 0f
                if (an > lim + 1e-4f) { mix(was, o, calmR, 0, lim / an, calmR, 0); moved = true } } else wasV[vi] = 0f
            M.copy(calmR, 0, was, o)
            if (moved) { if (k == 2) for (i in 0..14) { M.tmul(turn, H * 9, turn, rig.finger[s * 15 + i] * 9, calmF, i * 9) }; M.mul(turn, p * 9, calmR, 0, turn, j * 9) } }
        if (!moved) return
        place(rig.fore[s]); place(H)
        for (i in 0..14) M.mul(turn, H * 9, calmF, i * 9, turn, rig.finger[s * 15 + i] * 9)
        for (q in 0..2) arm[s].w[q] = pos[H * 3 + q]
        val c = rig.cup[s]; M.apply(turn, H * 9, c[0], c[1], c[2], v0, 0); outOf(pos[H * 3] + v0[0], pos[H * 3 + 1] + v0[1], pos[H * 3 + 2] + v0[2], hands[s])
    }
    private val calmP = FloatArray(18); private val HELD = 40f

    /** the side a knee or an elbow points to: turned from [st] (last frame's) towards p round the limb's line u, never at once */
    private fun settle(st: FloatArray, ux: Float, uy: Float, uz: Float, p: FloatArray, dt: Float) {
        // last frame's side carried along with the limb (its line then in st[3..5])
        val k = (st[0] * ux + st[1] * uy + st[2] * uz) / max(0.05f, 1f + st[3] * ux + st[4] * uy + st[5] * uz)
        var qx = st[0] - k * (st[3] + ux); var qy = st[1] - k * (st[4] + uy); var qz = st[2] - k * (st[5] + uz)
        val d = qx * ux + qy * uy + qz * uz; qx -= d * ux; qy -= d * uy; qz -= d * uz; val l = sqrt(qx * qx + qy * qy + qz * qz)
        if (started && l > 1e-3f) {
            val ax = qx / l; val ay = qy / l; val az = qz / l
            val an = atan2((ay * p[2] - az * p[1]) * ux + (az * p[0] - ax * p[2]) * uy + (ax * p[1] - ay * p[0]) * uz, ax * p[0] + ay * p[1] + az * p[2])
            val go = (an * (1f - exp(-dt * 22f))).coerceIn(-11f * dt, 11f * dt); val c = cos(go); val s = sin(go)
            p[0] = ax * c + (uy * az - uz * ay) * s; p[1] = ay * c + (uz * ax - ux * az) * s; p[2] = az * c + (ux * ay - uy * ax) * s
        }
        for (q in 0..2) st[q] = p[q]
        st[3] = ux; st[4] = uy; st[5] = uz
    }
    private val kneeSide = Array(2) { FloatArray(6) }; private val side3 = FloatArray(3); private val v6 = FloatArray(6); private var step = 0f

    // ---- the arms
    private class ArmState {
        /** the turn of the upper arm and the forearm about themselves left over from before this reach */ var twU = 0f; var twF = 0f; var fresh = false; var tried = 0; /** s this reach takes at a hand's speed */ var long = 0f
        var slips = true; var free = 1f; var held = false
        val p = FloatArray(3); val axis = FloatArray(3); val back = FloatArray(3); var radius = 0f; var kind = Grip.Kind.WRAP   // the grip, as last given
        var t = 1f                                                            // the reach, 0..1
        /** where the shoulder was then: the hand on its way goes along with it */ val fromSh = FloatArray(3)
        val fromW = FloatArray(3); val fromR = FloatArray(9); /** how the wrist was bent when it let go */ val fromJ = FloatArray(3); val lastW = FloatArray(3); /** the grip it is asked for has to wait: see awaits() */ var waits = false; /** how long the elbow has been on this side (s): it doesn't go to and fro between two ways */ var kept = 0f; val fromS = BodyRig.Shape()
        val w = FloatArray(3); val r = FloatArray(9); val now = BodyRig.Shape()   // the wrist's place, the hand's turn, its shape
        val goal = BodyRig.Shape(); val pre = BodyRig.Shape()
        var face = 0f; var faceAt = Grip.Face.EAR; val facePt = FloatArray(3); val faceAxis = FloatArray(3); val faceBack = FloatArray(3); val gb = FloatArray(3); val gp0 = FloatArray(3); val ga0 = FloatArray(3)   // held to the head
        val gp = FloatArray(3); val gr = FloatArray(9); val ga = FloatArray(3)    // the grip in the character's space: place, turn (unrolled), axis
        var swivel = 0f; var swivelTo = 0f; var turn = 0f                      // the elbow round the shoulder-wrist line; the hand round the bar
        var scan = true
        val last = FloatArray(9); var late = false; var roll = 0f              // the hand's turn last frame, and whether it is still on its way to where it should be
        val side = FloatArray(6); val sideNow = FloatArray(6)                  // where the elbow points
        /** 0..1: a free arm that has come to hang goes over to the recorded one */ var idle = 0f
        /** how far round the body it goes just now */ val shove = FloatArray(3); var shoveV = 0f; val shrug = FloatArray(3); val shrugOff = FloatArray(3)                // the collarbone's part in the reach, and what is left of the last one's
    }
    private val arm = Array(2) { ArmState() }

    /** a new thing to hold, or the same one a little further on? */
    private fun changed(a: ArmState, g: Grip, dt: Float): Boolean {
        if (!a.held || a.kind != g.kind || abs(a.radius - g.radius) > 0.004f) return true
        val d = sqrt((g.p[0] - a.p[0]).pow(2) + (g.p[1] - a.p[1]).pow(2) + (g.p[2] - a.p[2]).pow(2))
        return d > 0.06f + 5f * dt || g.axis[0] * a.axis[0] + g.axis[1] * a.axis[1] + g.axis[2] * a.axis[2] < 0.6f || g.back[0] * a.back[0] + g.back[1] * a.back[1] + g.back[2] * a.back[2] < 0.3f
    }

    /** somebody who is still turning round turns first and reaches then: not behind the back, nor across the chest */
    private fun awaits(act: Act, g: Grip, s: Int, a: ArmState): Boolean {
        if (!started || being == Act.Body.LIE || a.held && a.t >= 1f && !changed(a, g, step)) return false
        val off = abs(M.wrap(act.yaw - yaw)); if (off < (if (a.waits) 0.35f else 0.6f)) return false
        val dx = g.p[0] - x; val dy = g.p[1] - y; if (dx * dx + dy * dy < 0.02f) return false
        val az = M.wrap(atan2(dy, dx) - yaw) * (if (s == 0) 1f else -1f); return az > (if (a.waits) 1.3f else 1.6f) || az < (if (a.waits) -0.6f else -0.8f)
    }
    /** the grip as the hand needs it: its place, the way of the bar, the hand's turn */
    private fun aimed(s: Int, a: ArmState, g: Grip) {
        into(g.p[0], g.p[1], g.p[2], a.gp, 0); intoDir(g.axis[0], g.axis[1], g.axis[2], a.ga, 0); intoDir(g.back[0], g.back[1], g.back[2], v0, 0)
        val l = max(1e-6f, sqrt(a.ga[0] * a.ga[0] + a.ga[1] * a.ga[1] + a.ga[2] * a.ga[2])); for (q in 0..2) a.ga[q] /= l
        M.frame(a.ga[0], a.ga[1], a.ga[2], v0[0], v0[1], v0[2], m0, 0); M.tmul(m0, 0, rig.handFrame[s], 0, a.gr, 0)
    }
    /** the grips in this frame, before the back bends towards them */
    private fun targets(act: Act, dt: Float) {
        for (s in 0..1) {
            val a = arm[s]; val want = if (s == 0) act.left else act.right; a.waits = want != null && awaits(act, want, s, a); val g = if (a.waits) null else want
            val ch = if (g == null) a.held else changed(a, g, dt)
            if (ch) { fresh = true; a.fromS.set(a.now)
                // it leaves from where the arm was seen, whatever held it there: a recording, the walk, the last thing in the hand
                if (started) { val k = s * 9; for (q in 0..2) { a.fromW[q] = shownArm[k + 6 + q]; a.fromSh[q] = shownArm[k + q]; a.shove[q] = 0f }; M.copy(shownHand, k, a.fromR, 0); bent0(s, a); a.fresh = true; for (q in 0..2) a.lastW[q] = wrist[s][q].coerceIn(-1.9f, 1.9f); a.fromJ[0] = wrist[s][0]; a.fromJ[1] = wrist[s][1]; a.fromJ[2] = wrist[s][2].coerceIn(-1.9f, 1.9f) }; a.t = 0f; a.scan = true; a.turn = 0f }
            if (ch) a.long = 0f
            if (started && g != null && a.t < 1f) { into(g.p[0], g.p[1], g.p[2], v0, 0); a.long = max(a.long, sqrt((v0[0] - a.fromW[0]).pow(2) + (v0[1] - a.fromW[1]).pow(2) + (v0[2] - a.fromW[2]).pow(2)) * h / HAND_V) }
            a.t = if (!started) 1f else min(1f, a.t + dt / max(0.05f, max(act.reach, a.long)))
            a.held = g != null
            // how far the arm is the recording's: from one hold to the next it never goes back to it
            val to = if (g == null) 1f else 0f; val k = dt / max(0.05f, max(act.reach, 0.22f)); a.free = if (!started) to else if (a.free < to) min(to, a.free + k) else max(to, a.free - k)
            if (g == null) continue
            a.kind = g.kind; a.radius = g.radius; a.slips = g.slips
            for (q in 0..2) { a.p[q] = g.p[q]; a.axis[q] = g.axis[q]; a.back[q] = g.back[q] }
            a.goal.set(rig.shape(s, g.kind, g.radius / h))
            a.face = g.face; if (g.face > 0f) { a.faceAt = g.faceAt; g.facePt.copyInto(a.facePt); g.faceAxis.copyInto(a.faceAxis); g.faceBack.copyInto(a.faceBack) }
            aimed(s, a, g)
            if (a.face > 0f) { v0.copyInto(a.gb); a.gp.copyInto(a.gp0); a.ga.copyInto(a.ga0); if (started) toFace(s, a) }
            hold(a, a.turn)
        }
    }
    /** shoulder, elbow and wrist of each arm as last shown, and the hand's turn */ private val shownArm = FloatArray(18); private val shownHand = FloatArray(18)
    private fun bent0(s: Int, a: ArmState) {
        val k = s * 9; var ux = shownArm[k + 6] - shownArm[k]; var uy = shownArm[k + 7] - shownArm[k + 1]; var uz = shownArm[k + 8] - shownArm[k + 2]; val l = max(1e-4f, sqrt(ux * ux + uy * uy + uz * uz)); ux /= l; uy /= l; uz /= l
        var px = shownArm[k + 3] - shownArm[k]; var py = shownArm[k + 4] - shownArm[k + 1]; var pz = shownArm[k + 5] - shownArm[k + 2]; val d = px * ux + py * uy + pz * uz; px -= d * ux; py -= d * uy; pz -= d * uz; val m = sqrt(px * px + py * py + pz * pz); if (m < 0.012f) return
        a.side[0] = px / m; a.side[1] = py / m; a.side[2] = pz / m; a.side[3] = ux; a.side[4] = uy; a.side[5] = uz
    }
    /** the grip of a hand at the head, where the head is now */
    private fun toFace(s: Int, a: ArmState) {
        val H = rig.head; val q = if (a.faceAt == Grip.Face.EAR) rig.ear[s] else rig.mouth; M.apply(turn, H * 9, q[0] + a.facePt[0], q[1] + a.facePt[1], q[2] + a.facePt[2], v1, 0); val k = a.face
        for (i in 0..2) a.gp[i] = a.gp0[i] + (pos[H * 3 + i] + v1[i] - a.gp0[i]) * k
        M.apply(turn, H * 9, a.faceAxis[0], a.faceAxis[1], a.faceAxis[2], v1, 0); M.apply(turn, H * 9, a.faceBack[0], a.faceBack[1], a.faceBack[2], v2, 0)
        for (i in 0..2) { a.ga[i] = a.ga0[i] + (v1[i] - a.ga0[i]) * k; v2[i] = a.gb[i] + (v2[i] - a.gb[i]) * k }
        val l = max(1e-6f, sqrt(a.ga[0] * a.ga[0] + a.ga[1] * a.ga[1] + a.ga[2] * a.ga[2])); for (i in 0..2) a.ga[i] /= l
        M.frame(a.ga[0], a.ga[1], a.ga[2], v2[0], v2[1], v2[2], m0, 0); M.tmul(m0, 0, rig.handFrame[s], 0, a.gr, 0)
    }
    // ---- no arm through the trunk
    private val chain by lazy { IntArray(rig.spine.size + 1) { if (it == 0) -1 else rig.spine[it - 1] } }; private val t2 = FloatArray(2); private val t3 = FloatArray(3)
    /** how deep a point of the character's space, [r] of flesh round it, is in the trunk as it is bent now; the way out in [o] */
    private fun trunkAt(x: Float, y: Float, z: Float, r: Float, o: FloatArray): Float {
        var worst = 0f; val rs = rig.rest
        for (i in chain.indices) { val j = chain[i]; val lo = if (j < 0) -9f else rs[j * 3 + 2]; val hi = if (i + 1 < chain.size) rs[chain[i + 1] * 3 + 2] else 9f
            if (j < 0) { M.unapply(hipD, 0, x - hip[0], y - hip[1], z - hip[2], t3, 0); for (q in 0..2) t3[q] += rig.hipRest[q] } else { M.unapply(turn, j * 9, x - pos[j * 3], y - pos[j * 3 + 1], z - pos[j * 3 + 2], t3, 0); for (q in 0..2) t3[q] += rs[j * 3 + q] }
            if (t3[2] < lo - 0.015f || t3[2] > hi + 0.015f) continue; val d = rig.inTrunk(t3[0], t3[1], t3[2], r, t2); if (d > worst) { worst = d; if (j < 0) M.apply(hipD, 0, t2[0], t2[1], 0f, o, 0) else M.apply(turn, j * 9, t2[0], t2[1], 0f, o, 0) } }
        return worst
    }
    private val o4 = FloatArray(3)
    /** the trunk, and the thighs under it: how deep, and the way out in [o] (the legs are where this frame has them) */
    /** a hand keeps a little air to a leg, which may be on its way up (m of height 1) */ private val THIGH_AIR = 0.014f
    private fun fleshAt(x: Float, y: Float, z: Float, r: Float, o: FloatArray): Float {
        var w = trunkAt(x, y, z, r, o); val th = rig.thick
        for (i in 0..1) { val T = rig.thigh[i] * 3; val K = rig.calf[i] * 3; val ux = pos[K] - pos[T]; val uy = pos[K + 1] - pos[T + 1]; val uz = pos[K + 2] - pos[T + 2]; val l2 = max(1e-4f, ux * ux + uy * uy + uz * uz); val f = ((x - pos[T]) * ux + (y - pos[T + 1]) * uy + (z - pos[T + 2]) * uz) / l2; if (f < -0.1f || f > 1.05f) continue
            val g = f.coerceIn(0f, 1f); val dx = x - pos[T] - ux * g; val dy = y - pos[T + 1] - uy * g; val dz = z - pos[T + 2] - uz * g; val d = sqrt(dx * dx + dy * dy + dz * dz); val deep = r + THIGH_AIR + (th[4] + (th[5] - th[4]) * g) * 0.92f - d
            if (deep > w) { w = deep; val side = if (i == 0) 1f else -1f
                // out of the leg's own side, never in between the two
                var ox = dx / max(d, 1e-4f); var oy = dy / max(d, 1e-4f); var oz = dz / max(d, 1e-4f); if (mw[1] < 0.5f && ox * side < 0.35f) { ox += side * (0.35f - ox * side + 0.4f); val m = max(1e-4f, sqrt(ox * ox + oy * oy + oz * oz)); ox /= m; oy /= m; oz /= m }; o[0] = ox; o[1] = oy; o[2] = oz } }
        return w
    }
    /** a recorded arm on another body: the wrist no further than a wrist goes, and the hand's roll shared by the forearm, whose bones turn over each other */
    private fun human(s: Int) {
        val U = rig.upper[s]; val F = rig.fore[s]; val H = rig.hand[s]; val bl = 1f / rig.foreLen[s]; val bx = rig.d(F, H, 0) * bl; val by = rig.d(F, H, 1) * bl; val bz = rig.d(F, H, 2) * bl
        // the forearm as it would hang on this upper arm with no roll of its own
        M.apply(turn, U * 9, bx, by, bz, v0, 0); val dx = (pos[H * 3] - pos[F * 3]) * bl; val dy = (pos[H * 3 + 1] - pos[F * 3 + 1]) * bl; val dz = (pos[H * 3 + 2] - pos[F * 3 + 2]) * bl
        swing(v0[0], v0[1], v0[2], dx, dy, dz, m0); M.mul(m0, 0, turn, U * 9, foD, 0)
        M.tmul(foD, 0, turn, H * 9, m2, 0); M.log(m2, 0, v3, 0); val an = sqrt(v3[0] * v3[0] + v3[1] * v3[1] + v3[2] * v3[2]); val dq = if (an > 1e-5f) sin(an * 0.5f) * (v3[0] * bx + v3[1] * by + v3[2] * bz) / an else 0f
        val a = arm[s]; var ro = 2f * atan2(dq, cos(an * 0.5f)); if (started) ro = a.roll + M.wrap(ro - a.roll); if (abs(ro) > 2.6f) ro = M.wrap(ro); M.axis(bx, by, bz, -ro, m3, 0); M.mul(m2, 0, m3, 0, m2, 0); M.log(m2, 0, v3, 0)
        val cu = rig.curl[s]; val hf = rig.handFrame[s]; var fl = v3[0] * cu[0] + v3[1] * cu[1] + v3[2] * cu[2]; var dv = v3[0] * hf[3] + v3[1] * hf[4] + v3[2] * hf[5]
        val out = max(1f, sqrt((fl / 1.05f).pow(2) + (dv / 0.50f).pow(2))); fl /= out; dv /= out; var rl = ro.coerceIn(-1.7f, 1.7f)
        // (the bones turn over each other from one end to the other, not through where they can't: at a hand's speed)
        if (started) rl = a.roll + (rl - a.roll).coerceIn(-ROLL_V * step, ROLL_V * step); a.roll = rl; wrist[s][0] = fl; wrist[s][1] = dv; wrist[s][2] = rl
        M.copy(turn, H * 9, c0, 18); for (i in 0..14) M.copy(turn, rig.finger[s * 15 + i] * 9, c0, 27 + i * 9)
        M.axis(bx, by, bz, rl * 0.5f, m0, 0); M.mul(foD, 0, m0, 0, turn, F * 9)
        M.turn(cu[0] * fl + hf[3] * dv, cu[1] * fl + hf[4] * dv, cu[2] * fl + hf[5] * dv, m2, 0); M.axis(bx, by, bz, rl, m3, 0); M.mul(m2, 0, m3, 0, m2, 0); M.mul(foD, 0, m2, 0, turn, H * 9)
        // the fingers go with the hand
        for (i in 0..14) { M.tmul(c0, 18, c0, 27 + i * 9, m0, 0); M.mul(turn, H * 9, m0, 0, turn, rig.finger[s * 15 + i] * 9) }
        val c = rig.cup[s]; M.apply(turn, H * 9, c[0], c[1], c[2], v0, 0); outOf(pos[H * 3] + v0[0], pos[H * 3 + 1] + v0[1], pos[H * 3 + 2] + v0[2], hands[s])
    }
    private val ROLL_V = 9f
    private val out3 = FloatArray(3); private val at3 = FloatArray(3)
    /** an arm that holds nothing (it hangs, or a recording moves it): swung out at the shoulder, and bent less at the elbow, until it is clear of the trunk */
    private fun clear(s: Int) {
        val U = rig.upper[s]; val F = rig.fore[s]; val H = rig.hand[s]; if (mw[3] > 0.5f) return; val kn = rig.finger[s * 15 + 6]
        M.copy(turn, U * 9, c0, 0); M.copy(turn, F * 9, c0, 9); M.copy(turn, H * 9, c0, 18); for (i in 0..14) M.copy(turn, rig.finger[s * 15 + i] * 9, c0, 27 + i * 9)
        for (i in 0..14) place(rig.finger[s * 15 + i])
        swungOut(s, U, F, H, kn)
        // how far that turned the whole arm: it gets there in a moment, not in a frame
        for (r in 0..2) for (c in 0..2) mm[r * 3 + c] = turn[U * 9 + r * 3] * c0[c * 3] + turn[U * 9 + r * 3 + 1] * c0[c * 3 + 1] + turn[U * 9 + r * 3 + 2] * c0[c * 3 + 2]
        M.log(mm, 0, mv, 0); val o = outs[s]; val more = mv[0] * mv[0] + mv[1] * mv[1] + mv[2] * mv[2] > o[0] * o[0] + o[1] * o[1] + o[2] * o[2]; val k = if (!started) 1f else 1f - exp(-step * (if (more) 38f else 7f)); for (q in 0..2) o[q] += (mv[q] - o[q]) * k
        M.turn(o[0], o[1], o[2], mm, 0); M.mul(mm, 0, c0, 0, turn, U * 9); place(F); M.mul(mm, 0, c0, 9, turn, F * 9); place(H); M.mul(mm, 0, c0, 18, turn, H * 9); for (i in 0..14) M.mul(mm, 0, c0, 27 + i * 9, turn, rig.finger[s * 15 + i] * 9)
        val c = rig.cup[s]; M.apply(turn, H * 9, c[0], c[1], c[2], v0, 0); outOf(pos[H * 3] + v0[0], pos[H * 3 + 1] + v0[1], pos[H * 3 + 2] + v0[2], hands[s])
    }
    private val c0 = FloatArray(27 + 135); private val outs = Array(2) { FloatArray(3) }
    private fun swungOut(s: Int, U: Int, F: Int, H: Int, kn: Int) {
        for (it in 0..5) {
            // the elbow, by the shoulder; then the forearm and the hand, by the shoulder too: the whole arm goes
            var worst = 0f; val wx = FloatArray(3); val at = FloatArray(3)
            for (i in 0..8) { val f = i / 4f; if (i < 5) for (q in 0..2) at3[q] = pos[F * 3 + q] + (pos[H * 3 + q] - pos[F * 3 + q]) * f else if (i == 5) for (q in 0..2) at3[q] = (pos[kn * 3 + q] + pos[H * 3 + q]) * 0.5f else { val tip = rig.finger[s * 15 + (if (i == 6) 5 else if (i == 7) 11 else 2)]; for (q in 0..2) at3[q] = pos[tip * 3 + q] }
                val d = fleshAt(at3[0], at3[1], at3[2], if (i == 0) 0.036f else if (i < 5) 0.036f - 0.010f * f else if (i == 5) 0.022f else 0.014f, out3); if (d > worst) { worst = d; out3.copyInto(wx); at3.copyInto(at) } }
            if (worst < 0.0015f) return
            val rx = at[0] - pos[U * 3]; val ry = at[1] - pos[U * 3 + 1]; val rz = at[2] - pos[U * 3 + 2]; val l = max(0.12f, sqrt(rx * rx + ry * ry + rz * rz)); val an = min(0.5f, worst * 1.05f / l)
            var ax = ry * wx[2] - rz * wx[1]; var ay = rz * wx[0] - rx * wx[2]; var az = rx * wx[1] - ry * wx[0]; val al = sqrt(ax * ax + ay * ay + az * az); if (al < 1e-4f) return; ax /= al; ay /= al; az /= al
            M.axis(ax, ay, az, an, mm, 0); for (j in intArrayOf(U, F, H)) { M.mul(mm, 0, turn, j * 9, turn, j * 9); if (j != U) place(j) }
            for (f in 0..4) for (k in 0..2) { val i = rig.finger[s * 15 + f * 3 + k]; M.mul(mm, 0, turn, i * 9, turn, i * 9); place(i) }
        }
    }
    /** for the tests: how deep the forearm, the hand and the knuckles of arm [s] are in the trunk (m of height 1) */
    fun armIn(s: Int): Float { val F = rig.fore[s]; val H = rig.hand[s]; val kn = rig.finger[s * 15 + 6]; var w = 0f
        for (i in 1..6) { val f = i / 6f; w = max(w, trunkAt(pos[F * 3] + (pos[H * 3] - pos[F * 3]) * f, pos[F * 3 + 1] + (pos[H * 3 + 1] - pos[F * 3 + 1]) * f, pos[F * 3 + 2] + (pos[H * 3 + 2] - pos[F * 3 + 2]) * f, 0.032f - 0.008f * f, out3)) }
        return max(w, trunkAt(pos[kn * 3], pos[kn * 3 + 1], pos[kn * 3 + 2], 0.012f, out3)) }
    /** for the tests: the upper arm from its middle down; against the ribs it may lie */
    fun upperIn(s: Int): Float { val F = rig.fore[s]; var w = 0f
        val U = rig.upper[s]; for (f in floatArrayOf(0.65f, 0.85f, 1f)) w = max(w, trunkAt(pos[U * 3] + (pos[F * 3] - pos[U * 3]) * f, pos[U * 3 + 1] + (pos[F * 3 + 1] - pos[U * 3 + 1]) * f, pos[U * 3 + 2] + (pos[F * 3 + 2] - pos[U * 3 + 2]) * f, 0.022f, out3) - 0.012f)
        return w }
    /** for the checker: the same for a point of the character's own space, [r] in m of height 1 */ fun trunkDeep(x: Float, y: Float, z: Float, r: Float) = trunkAt(x, y, z, r, out3)
    /** for the checker: how much of the forward walk it walks with just now */ val walkShare get() = max(stepW, gaitW) * walk
    /** BodyRig.belly, in metres */ val belly get() = rig.belly * h
    /** for the tests: how deep a point of the frame is in the trunk */
    fun inBody(p: FloatArray, r: Float): Float { into(p[0], p[1], p[2], at3, 0); return trunkAt(at3[0], at3[1], at3[2], r / h, out3) }
    private var fresh = false
    private val far = FloatArray(4); private val farOff = FloatArray(4); private val farV = FloatArray(4)       // the back's part in the reach (a turn, and the knees'), and what is left of the last one's
    /** the wrist of the grip with the hand rolled [th] round it: a.w, a.r */
    private fun hold(a: ArmState, th: Float) {
        if (th != 0f) { M.axis(a.ga[0], a.ga[1], a.ga[2], th, m1, 0); M.mul(m1, 0, a.gr, 0, a.r, 0) } else M.copy(a.gr, 0, a.r, 0)
        val o = a.goal.hold; M.apply(a.r, 0, o[0], o[1], o[2], v1, 0); for (q in 0..2) a.w[q] = a.gp[q] - v1[q]
    }

    private val sh = FloatArray(3); private val elbow = FloatArray(3); private val upD = FloatArray(9); private val foD = FloatArray(9)
    /** two bones to the wrist a.w with the elbow swung [sw] from its natural side; leaves [elbow], [upD], [foD] and the wrist's bends in [wrist] */
    private fun solve(s: Int, a: ArmState, sw: Float, commit: Boolean = false) {
        val side = if (s == 0) 1f else -1f; val la = rig.upperLen[s]; val lb = rig.foreLen[s]
        var ux = a.w[0] - sh[0]; var uy = a.w[1] - sh[1]; var uz = a.w[2] - sh[2]; val l = max(1e-4f, sqrt(ux * ux + uy * uy + uz * uz)); ux /= l; uy /= l; uz /= l
        val d = l.coerceIn((la + lb) * 0.26f, (la + lb) * 0.9995f)     // (an elbow folds to about 30 degrees)
        // the elbow hangs: down, a little out and back; further out when the hand is high
        val c = rig.chest * 9; val high = ((a.w[2] - sh[2]) / 0.35f).coerceIn(0f, 1f); val down = max(0f, -uz)
        M.apply(turn, c, side * (0.42f + 0.7f * high), 0.30f + 0.8f * down * down, 0f, v2, 0)
        var px = v2[0]; var py = v2[1]; var pz = v2[2] - 1f + 0.35f * high
        if (mw[3] > 0f) { M.apply(turn, c, side * 0.8f, 0.35f, -0.3f, v3, 0); px += (v3[0] - px) * mw[3]; py += (v3[1] - py) * mw[3]; pz += (v3[2] - pz) * mw[3] }
        val pd = px * ux + py * uy + pz * uz; px -= pd * ux; py -= pd * uy; pz -= pd * uz; val pl = max(1e-4f, sqrt(px * px + py * py + pz * pz)); px /= pl; py /= pl; pz /= pl
        if (sw != 0f) { val cc = cos(sw); val ss = sin(sw) * side; val qx = uy * pz - uz * py; val qy = uz * px - ux * pz; val qz = ux * py - uy * px; px = px * cc + qx * ss; py = py * cc + qy * ss; pz = pz * cc + qz * ss }
        if (commit) { side3[0] = px; side3[1] = py; side3[2] = pz; a.side.copyInto(a.sideNow); settle(a.sideNow, ux, uy, uz, side3, step); px = side3[0]; py = side3[1]; pz = side3[2] }
        val ca = ((la * la + d * d - lb * lb) / (2f * la * d)).coerceIn(-1f, 1f); val sa = sqrt(1f - ca * ca)
        elbow[0] = sh[0] + (ux * ca + px * sa) * la; elbow[1] = sh[1] + (uy * ca + py * sa) * la; elbow[2] = sh[2] + (uz * ca + pz * sa) * la
        // both bones turned with the plane they bend in, so the skin doesn't wring
        val nx = uy * pz - uz * py; val ny = uz * px - ux * pz; val nz = ux * py - uy * px
        val U = rig.upper[s]; val F = rig.fore[s]; val H = rig.hand[s]
        val ax = rig.d(U, F, 0); val ay = rig.d(U, F, 1); val az = rig.d(U, F, 2); val bx = rig.d(F, H, 0); val by = rig.d(F, H, 1); val bz = rig.d(F, H, 2)
        val kx = ay * bz - az * by; val ky = az * bx - ax * bz; val kz = ax * by - ay * bx
        M.frame(ax, ay, az, kx, ky, kz, m0, 0); M.frame(elbow[0] - sh[0], elbow[1] - sh[1], elbow[2] - sh[2], -nx, -ny, -nz, m1, 0); M.tmul(m1, 0, m0, 0, upD, 0)
        M.frame(bx, by, bz, kx, ky, kz, m0, 0); M.frame(sh[0] + ux * d - elbow[0], sh[1] + uy * d - elbow[1], sh[2] + uz * d - elbow[2], -nx, -ny, -nz, m1, 0); M.tmul(m1, 0, m0, 0, foD, 0)
        // the hand against the forearm: rolled about it, then bent
        M.tmul(foD, 0, a.r, 0, m2, 0); M.log(m2, 0, v3, 0)
        val an = sqrt(v3[0] * v3[0] + v3[1] * v3[1] + v3[2] * v3[2]); val bl = 1f / lb; val gx = bx * bl; val gy = by * bl; val gz = bz * bl
        val dq = if (an > 1e-5f) sin(an * 0.5f) * (v3[0] * gx + v3[1] * gy + v3[2] * gz) / an else 0f
        val ro = 2f * atan2(dq, cos(an * 0.5f))
        M.axis(gx, gy, gz, -ro, m3, 0); M.mul(m2, 0, m3, 0, m2, 0); M.log(m2, 0, v3, 0)
        val cu = rig.curl[s]; val hf = rig.handFrame[s]; val wr = wrist[s]
        wr[0] = v3[0] * cu[0] + v3[1] * cu[1] + v3[2] * cu[2]; wr[1] = v3[0] * hf[3] + v3[1] * hf[4] + v3[2] * hf[5]; wr[2] = ro
    }
    private fun strain(s: Int, a: ArmState, sw: Float, th: Float): Float {
        hold(a, th); solve(s, a, sw); val w = wrist[s]
        var c = 0.35f * sw * sw + 0.14f * th * th + 0.45f * w[0] * w[0] + 0.6f * w[1] * w[1] + 0.12f * w[2] * w[2]
        val f = abs(w[0]) - 0.55f; if (f > 0f) c += 12f * f * f
        val d = abs(w[1]) - 0.3f; if (d > 0f) c += 14f * d * d
        val t = abs(w[2]) - 1.1f; if (t > 0f) c += 9f * t * t
        // the elbow out of the ribs
        val k = rig.chest; M.unapply(turn, k * 9, elbow[0] - pos[k * 3], elbow[1] - pos[k * 3 + 1], elbow[2] - pos[k * 3 + 2], v3, 0)
        val e = 1f - sqrt((v3[0] / 0.21f).pow(2) + (v3[1] / 0.17f).pow(2)); if (e > 0f) c += 8f * e * e
        // the forearm out of the trunk: its middle, and near the wrist; and out of the shoulder's height when the hand is at the head
        for (i in 0..2) { val f = i * 0.4f; val x = trunkAt(elbow[0] + (a.w[0] - elbow[0]) * f, elbow[1] + (a.w[1] - elbow[1]) * f, elbow[2] + (a.w[2] - elbow[2]) * f, 0.034f, out3); if (x > 0f) c += 60f * x + 900f * x * x }
        if (a.face > 0f) { val x = elbow[2] - (sh[2] - 0.19f); if (x > 0f) c += a.face * (16f * x + 90f * x * x) }
        return c
    }

    /** round the body, never through it: hand and forearm kept clear of the belly, the chest and the jacket. It goes there and back smoothly, and a hand that has arrived stays on what it holds */
    private fun around(s: Int, a: ArmState) {
        val w0 = a.w[0]; val w1 = a.w[1]; val w2 = a.w[2]
        if (mw[3] <= 0.5f) for (it in 0..4) {
            solve(s, a, a.swivel); var dp = fleshAt(a.w[0], a.w[1], a.w[2], 0.036f, out3); var gx = out3[0] * dp; var gy = out3[1] * dp; var gz = out3[2] * dp; var any = dp > 0.001f
            for (i in 1..3) { val f = i * 0.25f; dp = fleshAt(elbow[0] + (a.w[0] - elbow[0]) * f, elbow[1] + (a.w[1] - elbow[1]) * f, elbow[2] + (a.w[2] - elbow[2]) * f, 0.034f, out3) * (0.6f / f).coerceAtLeast(1f)
                if (dp > 0.001f) { any = true; if (dp * dp > gx * gx + gy * gy + gz * gz) { gx = out3[0] * dp; gy = out3[1] * dp; gz = out3[2] * dp } } }
            if (!any) break; a.w[0] += gx; a.w[1] += gy; a.w[2] += gz
        }
        var gx = a.w[0] - w0; var gy = a.w[1] - w1; var gz = a.w[2] - w2; val l = sqrt(gx * gx + gy * gy + gz * gz); val e = M.jerk(a.t); val most = if (a.held) 0.022f + 0.27f * (1f - e) else 0.25f
        if (l > most) { gx *= most / l; gy *= most / l; gz *= most / l }
        var k = if (!started) 1f else 1f - exp(-step * 20f)
        // (it speeds up, it doesn't start at full speed)
        if (started) { val far = sqrt((gx - a.shove[0]).pow(2) + (gy - a.shove[1]).pow(2) + (gz - a.shove[2]).pow(2)) * k; val v = min(far, min(3f * step, a.shoveV * step + 26f * step * step)); if (far > 1e-6f) k *= v / far; a.shoveV = if (step > 0f) v / step else 0f }
        a.shove[0] += (gx - a.shove[0]) * k; a.shove[1] += (gy - a.shove[1]) * k; a.shove[2] += (gz - a.shove[2]) * k
        a.w[0] = w0 + a.shove[0]; a.w[1] = w1 + a.shove[1]; a.w[2] = w2 + a.shove[2]
    }
    private fun arm(s: Int, dt: Float) {
        val a = arm[s]; val side = if (s == 0) 1f else -1f; val chest = rig.chest * 9
        val C = rig.clav[s]; val U = rig.upper[s]; val F = rig.fore[s]; val H = rig.hand[s]; val bl = 1f / rig.foreLen[s]
        if (a.held && a.face > 0f) { toFace(s, a); hold(a, a.turn) }
        // the collarbone follows a far or high hand a little
        place(C); M.copy(turn, chest, turn, C * 9); place(U)
        val e = M.jerk(a.t); val reachE = if (a.held) e else 1f - e
        if (a.held || a.t < 1f) {
            val w = if (a.held) a.w else a.fromW
            val dx = w[0] - pos[U * 3]; val dy = w[1] - pos[U * 3 + 1]; val dz = w[2] - pos[U * 3 + 2]; val d = sqrt(dx * dx + dy * dy + dz * dz)
            val o = min(0.06f, soft(d - (rig.upperLen[s] + rig.foreLen[s]) * 0.86f)) * reachE / max(0.05f, d); val up = (dz / 0.6f).coerceIn(0f, 1f) * 0.035f * reachE
            v1[0] = dx * o; v1[1] = dy * o; v1[2] = dz * o + up
        } else { v1[0] = 0f; v1[1] = 0f; v1[2] = 0f }
        for (q in 0..2) {
            if (!started) a.shrugOff[q] = 0f else if (a.scan) a.shrugOff[q] = a.shrug[q] - v1[q] else a.shrugOff[q] *= exp(-step * 7f)
            a.shrug[q] = v1[q] + a.shrugOff[q]
        }
        M.apply(turn, chest, rig.d(C, U, 0), rig.d(C, U, 1), rig.d(C, U, 2), v0, 0)
        swing(v0[0], v0[1], v0[2], v0[0] + a.shrug[0], v0[1] + a.shrug[1], v0[2] + a.shrug[2], m0); M.mul(m0, 0, turn, chest, turn, C * 9)
        M.axis(0f, 1f, 0f, -side * 0.012f * sin(time * 1.5f + phase), m0, 0); M.mul(turn, C * 9, m0, 0, turn, C * 9)   // breathing lifts the shoulders
        place(U); for (q in 0..2) sh[q] = pos[U * 3 + q]
        if (started && a.t < 1f) for (q in 0..2) { a.fromW[q] += sh[q] - a.fromSh[q]; a.fromSh[q] = sh[q] }

        if (a.held) {
            // a bar can be held from a little further round: that spares the wrist
            val lim = if (!a.slips) 0f else if (a.kind == Grip.Kind.WRAP) 1.25f else if (a.kind == Grip.Kind.PINCH) 0.4f else 0f
            if (a.scan) {
                // a new grip: the elbow and the roll of the hand that strain least
                a.scan = false; var best = Float.MAX_VALUE; var bs = 0f; var bt = 0f; val m = if (lim > 0f) 3 else 0
                for (i in -5..5) for (j in -m..m) { val c = strain(s, a, i * 0.25f, j * lim / 3f); if (c < best) { best = c; bs = i * 0.25f; bt = j * lim / 3f } }
                a.swivelTo = bs; a.turn = bt; a.kept = 0.8f
            }
            val g = 0.04f; val step = 5f * dt; val c0 = strain(s, a, a.swivelTo, a.turn)
            // (the way the elbow went at first can become the worse one: another way is tried now and then)
            a.tried = (a.tried + 1) % 13; a.kept += dt; val other = -1.8f + a.tried * 0.3f; if (c0 > 0.6f && a.kept > 1.2f && abs(other - a.swivelTo) > 0.25f && strain(s, a, other, a.turn) < c0 * 0.72f - 0.15f) { a.swivelTo = other; a.kept = 0f }
            a.swivelTo = (a.swivelTo + newton(strain(s, a, a.swivelTo - g, a.turn), c0, strain(s, a, a.swivelTo + g, a.turn), g, step)).coerceIn(-1.9f, 1.9f)
            if (lim > 0f) a.turn = (a.turn + newton(strain(s, a, a.swivelTo, a.turn - g), strain(s, a, a.swivelTo, a.turn), strain(s, a, a.swivelTo, a.turn + g), g, step)).coerceIn(-lim, lim)
            hold(a, a.turn)
        } else { a.swivelTo = 0f; a.scan = false; hang(s, a) }
        if (started) a.swivel += (a.swivelTo - a.swivel) * (1f - exp(-dt * 10f)) else a.swivel = a.swivelTo

        // the hand's shape: it opens on the way and closes on arriving
        val goal = if (a.held) a.goal else rig.relaxed
        if (a.t >= 1f) a.now.set(goal)
        else {
            a.pre.mix(rig.open, goal, if (a.held) 0.3f else 0.6f)
            if (a.t < 0.5f) a.now.mix(a.fromS, a.pre, M.smooth(a.t / 0.45f)) else a.now.mix(a.pre, goal, M.smooth((a.t - 0.55f) / 0.45f))
            // on its way: along a curve, up and out round what it might hit
            val len = sqrt((a.w[0] - a.fromW[0]).pow(2) + (a.w[1] - a.fromW[1]).pow(2) + (a.w[2] - a.fromW[2]).pow(2))
            val arc = min(0.09f, len * 0.22f) * 4f * e * (1f - e)
            // and in front of the chest and the shoulder, never through them: as far out as the straight way comes too close
            val k = rig.chest; var gap = Float.MAX_VALUE; var deep = 0f
            for (i in 1..3) {
                val f = i * 0.25f; val px = a.fromW[0] + (a.w[0] - a.fromW[0]) * f; val py = a.fromW[1] + (a.w[1] - a.fromW[1]) * f; val pz = a.fromW[2] + (a.w[2] - a.fromW[2]) * f
                M.unapply(turn, chest, px - pos[k * 3], py - pos[k * 3 + 1], pz - pos[k * 3 + 2], v0, 0)
                deep = max(deep, soft(v0[1] + 0.20f) * M.smooth(1.6f - abs(v0[0]) / 0.16f))
                gap = min(gap, sqrt((px - sh[0]).pow(2) + (py - sh[1]).pow(2) + (pz - sh[2]).pow(2)))
            }
            deep = min(0.3f, max(deep, soft(0.26f - gap) * 1.3f)) * 4f * e * (1f - e)
            M.apply(turn, chest, side * 0.7f * arc, -0.2f * arc - deep, 0.7f * arc, v0, 0)
            for (q in 0..2) a.w[q] = a.fromW[q] + (a.w[q] - a.fromW[q]) * e + v0[q]
            if (a.held) mix(a.fromR, 0, a.r, 0, e, a.r, 0)
        }
        solve(s, a, a.swivel, true)
        // a wrist only bends so far: past that the hand turns about what it holds instead, which stays where it is
        val o = if (a.held) a.goal.hold else a.now.hold
        M.apply(a.r, 0, o[0], o[1], o[2], v0, 0); val hx = a.w[0] + v0[0]; val hy = a.w[1] + v0[1]; val hz = a.w[2] + v0[2]; var bent = false
        if (!a.held && a.t < 1f && started) {
            // it lets go: the wrist straightens and the forearm turns back by the joints' own way (turned about in space, it could go round through where no bone goes)
            val w = wrist[s]; val out = max(1f, sqrt((w[0] / 1.0f).pow(2) + (w[1] / 0.50f).pow(2))); val j = a.fromJ; val f = j[0] + (w[0] / out - j[0]) * e; val d = j[1] + (w[1] / out - j[1]) * e; val rl = j[2] + (M.wrap(w[2]).coerceIn(-1.75f, 1.75f) - j[2]) * e; val cu = rig.curl[s]; val hf = rig.handFrame[s]
            M.turn(cu[0] * f + hf[3] * d, cu[1] * f + hf[4] * d, cu[2] * f + hf[5] * d, m2, 0); M.axis(rig.d(F, H, 0) * bl, rig.d(F, H, 1) * bl, rig.d(F, H, 2) * bl, rl, m3, 0); M.mul(m2, 0, m3, 0, m2, 0); M.mul(foD, 0, m2, 0, a.r, 0); solve(s, a, a.swivel, true); a.late = false
        } else for (it in 0..3) {
            val w = wrist[s]; val out = max(1f, sqrt((w[0] / 1.0f).pow(2) + (w[1] / 0.50f).pow(2)))
            // the roll carries on from last frame's (half a turn either way is the same hand, not the same arm)
            val ro = (a.roll + M.wrap(w[2] - a.roll)).let { if (abs(it) > 1.75f && abs(M.wrap(w[2])) < abs(it) - 0.01f) M.wrap(w[2]) else it }; val rl = ro.coerceIn(-1.75f, 1.75f)
            if (out < 1.002f && abs(rl - w[2]) < 1e-3f) break
            bent = true; val f = w[0] / out; val d = w[1] / out; val cu = rig.curl[s]; val hf = rig.handFrame[s]
            M.turn(cu[0] * f + hf[3] * d, cu[1] * f + hf[4] * d, cu[2] * f + hf[5] * d, m2, 0)
            M.axis(rig.d(F, H, 0) * bl, rig.d(F, H, 1) * bl, rig.d(F, H, 2) * bl, rl, m3, 0); M.mul(m2, 0, m3, 0, m2, 0); M.mul(foD, 0, m2, 0, a.r, 0)
            regrip(a, o, hx, hy, hz); solve(s, a, a.swivel, true)
        }
        if ((bent || a.late) && started && (a.held || a.t >= 1f)) {
            // (and it gets there by the wrist's own joints, at a hand's speed: turned about in space it could go round through where no wrist goes)
            val w = wrist[s]; val most = 11f * step; val f0 = w[0]; val d0 = w[1]; val f = (a.lastW[0] + ((f0 - a.lastW[0]) * 0.35f).coerceIn(-most, most)).coerceIn(-1.05f, 1.05f); val d = (a.lastW[1] + ((d0 - a.lastW[1]) * 0.35f).coerceIn(-most, most)).coerceIn(-0.52f, 0.52f); val to = w[2].coerceIn(-1.75f, 1.75f); val rl = a.lastW[2] + ((to - a.lastW[2]) * 0.35f).coerceIn(-most, most)
            a.late = abs(f - f0) + abs(d - d0) + abs(rl - to) > 0.012f
            if (a.late) for (it in 0..2) { val cu = rig.curl[s]; val hf = rig.handFrame[s]; M.turn(cu[0] * f + hf[3] * d, cu[1] * f + hf[4] * d, cu[2] * f + hf[5] * d, m2, 0); M.axis(rig.d(F, H, 0) * bl, rig.d(F, H, 1) * bl, rig.d(F, H, 2) * bl, rl, m3, 0); M.mul(m2, 0, m3, 0, m2, 0); M.mul(foD, 0, m2, 0, a.r, 0); regrip(a, o, hx, hy, hz); solve(s, a, a.swivel, true) }
            if (a.late) { a.lastW[0] = f; a.lastW[1] = d; a.lastW[2] = rl } else wrist[s].copyInto(a.lastW)
        } else { a.late = false; wrist[s].copyInto(a.lastW) }
        around(s, a); solve(s, a, a.swivel, true)
        // (pushed off the body the forearm comes from elsewhere: the hand gives way before the wrist does)
        val shoved = abs(a.shove[0]) + abs(a.shove[1]) + abs(a.shove[2]) > 0.004f; if (shoved || abs(wrist[s][2]) > 1.92f) run { val w = wrist[s]; val out = max(1f, sqrt((w[0] / 1.1f).pow(2) + (w[1] / 0.55f).pow(2))); val rl = w[2].coerceIn(if (shoved) -1.8f else -1.92f, if (shoved) 1.8f else 1.92f)
            if (out > 1.002f || abs(rl - w[2]) > 1e-3f) { val f = w[0] / out; val d = w[1] / out; val cu = rig.curl[s]; val hf = rig.handFrame[s]; M.turn(cu[0] * f + hf[3] * d, cu[1] * f + hf[4] * d, cu[2] * f + hf[5] * d, m2, 0); M.axis(rig.d(F, H, 0) * bl, rig.d(F, H, 1) * bl, rig.d(F, H, 2) * bl, rl, m3, 0); M.mul(m2, 0, m3, 0, m2, 0); M.copy(m2, 0, c0, 0); M.mul(foD, 0, m2, 0, a.r, 0); solve(s, a, a.swivel, true); M.mul(foD, 0, c0, 0, a.r, 0); wrist[s][0] = f; wrist[s][1] = d; wrist[s][2] = rl } }
        a.roll = wrist[s][2]
        a.sideNow.copyInto(a.side)
        M.copy(upD, 0, turn, U * 9)
        // a recorded arm is turned about its own bones another way than this one: it turns over on the way, not in a frame
        if (a.fresh && started) { a.twU = about(s * 9, upD, U, F); a.twF = about(s * 9, foD, F, H, wrist[s][2] * 0.5f) } else { val k = exp(-step * 8f); a.twU *= k; a.twF *= k }; a.fresh = false
        if (abs(a.twU) > 0.002f) twist(U, F, a.twU); place(F)
        // the forearm's two bones turn over each other: it carries half of the hand's roll
        M.axis(rig.d(F, H, 0) * bl, rig.d(F, H, 1) * bl, rig.d(F, H, 2) * bl, wrist[s][2] * 0.5f, m0, 0); M.mul(foD, 0, m0, 0, turn, F * 9); if (abs(a.twF) > 0.002f) twist(F, H, a.twF)
        place(H); M.copy(a.r, 0, turn, H * 9)
        // (out of reach: the hand stops where the arm ends)
        for (q in 0..2) a.w[q] = pos[H * 3 + q]
        val c = if (a.held) o else rig.cup[s]; M.apply(a.r, 0, c[0], c[1], c[2], v0, 0); outOf(a.w[0] + v0[0], a.w[1] + v0[1], a.w[2] + v0[2], hands[s])
        for (f in 0..4) for (k in 0..2) { val i = rig.finger[s * 15 + f * 3 + k]; rig.fingerTurn(s, f, k, a.now, m4, 0); M.mul(turn, H * 9, m4, 0, turn, i * 9) }
    }
    private val shownTurn = FloatArray(36)
    /** how far bone [j]-[e] was turned about itself when last shown, against turn [m] (rolled [more] on top) */
    private fun about(sh9: Int, m: FloatArray, j: Int, e: Int, more: Float = 0f): Float {
        val l = 1f / max(1e-4f, sqrt(rig.d(j, e, 0).pow(2) + rig.d(j, e, 1).pow(2) + rig.d(j, e, 2).pow(2))); val x = rig.d(j, e, 0) * l; val y = rig.d(j, e, 1) * l; val z = rig.d(j, e, 2) * l; M.axis(x, y, z, more, m0, 0); M.mul(m, 0, m0, 0, m1, 0)
        M.tmul(m1, 0, shownTurn, sh9 * 2 + (if (j == rig.fore[0] || j == rig.fore[1]) 9 else 0), m2, 0); M.log(m2, 0, v3, 0); val an = sqrt(v3[0] * v3[0] + v3[1] * v3[1] + v3[2] * v3[2]); val q = if (an > 1e-5f) sin(an * 0.5f) * (v3[0] * x + v3[1] * y + v3[2] * z) / an else 0f; return M.wrap(2f * atan2(q, cos(an * 0.5f)))
    }
    private fun twist(j: Int, e: Int, a: Float) { val l = 1f / max(1e-4f, sqrt(rig.d(j, e, 0).pow(2) + rig.d(j, e, 1).pow(2) + rig.d(j, e, 2).pow(2))); M.axis(rig.d(j, e, 0) * l, rig.d(j, e, 1) * l, rig.d(j, e, 2) * l, a, m0, 0); M.mul(turn, j * 9, m0, 0, turn, j * 9) }
    private fun regrip(a: ArmState, o: FloatArray, hx: Float, hy: Float, hz: Float) { if (a.held && !a.slips) return /* an empty hand turns at the wrist, which stays on its way */; M.apply(a.r, 0, o[0], o[1], o[2], v1, 0); a.w[0] = hx - v1[0]; a.w[1] = hy - v1[1]; a.w[2] = hz - v1[2] }
    private fun newton(cm: Float, c0: Float, cp: Float, g: Float, most: Float): Float {
        val d = (cp - cm) / (2f * g); val dd = (cp - 2f * c0 + cm) / (g * g)
        return (if (dd > 0.05f) -d / dd * 0.6f else -d).coerceIn(-most, most)
    }
    private fun swing(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, o: FloatArray) {
        val x = ay * bz - az * by; val y = az * bx - ax * bz; val z = ax * by - ay * bx; val s = sqrt(x * x + y * y + z * z)
        if (s < 1e-8f) { M.id(o, 0); return }
        M.axis(x / s, y / s, z / s, atan2(s, ax * bx + ay * by + az * bz), o, 0)
    }

    /** a hand with nothing to do: it hangs and swings with the walk, or lies on the thigh of somebody sitting */
    private fun hang(s: Int, a: ArmState) {
        val side = if (s == 0) 1f else -1f; val lie = mw[3]; val chest = rig.chest * 9
        val rest = mw[1] + (if (s == 0) mw[2] else 0f)
        // facing with the shoulders, but hanging straight down whatever the back does
        val turned = atan2(turn[chest + 3], turn[chest]) * (1f - lie); val c = cos(turned); val n2 = sin(turned)   // left = (c, n2), forward = (n2, -c)
        into(fx[0], fy[0], fz[0], v0, 0); into(fx[1], fy[1], fz[1], v1, 0)
        val fwd = ((v1[1] - v0[1]) * -side).coerceIn(-0.8f, 0.8f) * walk * 0.62f + 0.05f + 0.02f * sin(time * 0.7f + phase + side) * (1f - walk)
        val lift = bal * (1f - lie); val sw = side * balF
        val lx = sin(0.13f + 0.05f * walk * abs(fwd) + lift * (0.62f + 0.16f * sw)) * side; val ff = sin(fwd * (1f - 0.6f * lift) + lift * (0.10f + 0.42f * sw))
        val len = (rig.upperLen[s] + rig.foreLen[s]) * (0.972f - 0.10f * max(0f, fwd) - 0.02f * walk - 0.055f * lift)
        v2[0] = c * lx + n2 * ff; v2[1] = n2 * lx - c * ff; v2[2] = -sqrt(max(0.05f, 1f - lx * lx - ff * ff))
        if (lie > 0f) { M.apply(turn, chest, side * 0.16f, -0.02f, -0.98f, v3, 0); for (q in 0..2) v2[q] += (v3[q] - v2[q]) * lie }
        val vl = sqrt(v2[0] * v2[0] + v2[1] * v2[1] + v2[2] * v2[2]); for (q in 0..2) a.w[q] = sh[q] + v2[q] / vl * len
        // the back of the hand outwards and a little to the front, the thumb forward
        v4[0] = c * -side * 0.35f + n2 * 0.94f; v4[1] = n2 * -side * 0.35f - c * 0.94f; v4[2] = 0.12f + max(0f, ff) * 0.5f
        v3[0] = c * side + n2 * 0.35f; v3[1] = n2 * side - c * 0.35f; v3[2] = 0f
        if (lie > 0f) { M.apply(turn, chest, 0f, -1f, 0f, v1, 0); M.apply(turn, chest, side, -0.3f, 0f, v0, 0); for (q in 0..2) { v4[q] += (v1[q] - v4[q]) * lie; v3[q] += (v0[q] - v3[q]) * lie } }
        M.frame(v4[0], v4[1], v4[2], v3[0], v3[1], v3[2], m0, 0); M.tmul(m0, 0, rig.handFrame[s], 0, a.r, 0)
        if (rest > 0.001f) {
            // on the thigh, near the knee: palm down, the fingers over its front
            hipPoint(rig.thigh[s], v0, 0); kneeAt(s, v0, v1)
            var tx = v1[0] - v0[0]; var ty = v1[1] - v0[1]; var tz = v1[2] - v0[2]; val tl = max(0.1f, sqrt(tx * tx + ty * ty + tz * tz)); tx /= tl; ty /= tl; tz /= tl
            // up, square to the thigh
            var ux = -tz * tx; var uy = -tz * ty; var uz = 1f - tz * tz; val ul = max(0.05f, sqrt(ux * ux + uy * uy + uz * uz)); ux /= ul; uy /= ul; uz /= ul
            v2[0] = v0[0] + tx * tl * 0.56f + ux * 0.098f + side * 0.012f; v2[1] = v0[1] + ty * tl * 0.56f + uy * 0.098f; v2[2] = v0[2] + tz * tl * 0.56f + uz * 0.098f
            // little finger to index: inwards, across the thigh
            val qx = ty * uz - tz * uy; val qy = tz * ux - tx * uz; val qz = tx * uy - ty * ux; val sg = if (qx * -side >= 0f) 1f else -1f
            M.frame(qx * sg - tx * 0.15f, qy * sg - ty * 0.15f, qz * sg - tz * 0.15f, ux - tx * -0.2f, uy - ty * -0.2f, uz - tz * -0.2f, m0, 0); M.tmul(m0, 0, rig.handFrame[s], 0, m1, 0)
            for (q in 0..2) a.w[q] += (v2[q] - a.w[q]) * rest
            mix(a.r, 0, m1, 0, rest, a.r, 0)
        }
    }

    // ---- the legs
    private val kneeV = FloatArray(3); private val an = FloatArray(3)
    /** the ankle: on its planted foot, or lying with the body */
    private fun ankleAt(i: Int) {
        val lie = mw[3] * (1f - cl); for (q in 0..2) an[q] = ankle[i * 3 + q]
        if (lie > 0f) {
            val T = rig.thigh[i]; val A = rig.foot[i]; hipPoint(T, v4, 0)
            M.apply(hipD, 0, rig.d(T, A, 0) * 1.3f, rig.d(T, A, 1) - 0.03f, rig.d(T, A, 2) * 0.985f, v3, 0)
            for (q in 0..2) an[q] += (v4[q] + v3[q] - an[q]) * lie
        }
    }
    private val flexS = FloatArray(2); private val flexV = FloatArray(2); private val flexD = FloatArray(2); private val flexAt = FloatArray(2) { -1f }
    /** a leg almost straight folds a long way for a finger's breadth: in the air the knee speeds up and slows down as a knee does, and the foot is that finger's breadth off; it is where it should be when it lands */
    private fun flexed(i: Int, d: Float, la: Float, lb: Float) {
        val f = PI.toFloat() - acos(((la * la + lb * lb - d * d) / (2f * la * lb)).coerceIn(-1f, 1f)); flexD[i] = 0f
        if (!started || step <= 0f || swing[i] < 0f || cl > 0.3f) { flexV[i] = if (started && step > 0f) ((f - flexS[i]) / step).coerceIn(-6f, 6f) else 0f; flexS[i] = f; return }
        val w = 40f; val e = exp(-w * step); val x = flexS[i] - f; val c = (flexV[i] + w * x) * step; flexV[i] = (flexV[i] - w * c) * e; val g = f + (x + c) * e; flexS[i] = g
        val k = f + (g - f) * M.smooth((1f - swing[i]) * 5f); val a = PI.toFloat() - max(0f, k); flexD[i] = sqrt(max(0f, la * la + lb * lb - 2f * la * lb * cos(a))) - d
    }
    /** the knee between hip joint [hp] and the ankle, on the side the foot points */
    private fun kneeAt(i: Int, hp: FloatArray, o: FloatArray, commit: Boolean = false) {
        ankleAt(i); val side = if (i == 0) 1f else -1f; val lie = mw[3] * (1f - cl)
        val la = rig.thighLen[i]; val lb = rig.calfLen[i]
        var ux = an[0] - hp[0]; var uy = an[1] - hp[1]; var uz = an[2] - hp[2]; val l = max(1e-4f, sqrt(ux * ux + uy * uy + uz * uz)); ux /= l; uy /= l; uz /= l
        if (commit && flexAt[i] != time) { flexAt[i] = time; flexed(i, l.coerceIn((la + lb) * 0.29f, (la + lb) * 0.9995f), la, lb) }
        val d = (l + flexD[i]).coerceIn((la + lb) * 0.29f, (la + lb) * 0.9995f)
        val psi = fw[i] - yaw; val out = kneeOut * side + 0.10f * side + 0.25f * side * sv[0] * mw[0] + 0.05f * side * mw[1]
        // forward the way the foot points; a kneeling shin wants the knee down in front
        var px = sin(psi) + out; var py = -cos(psi); var pz = 0.15f * mw[1] + (if (i == 1) -1.2f else 0.4f) * mw[2]
        if (lie > 0f) { M.apply(hipD, 0, out, -1f, 0f, v4, 0); px += (v4[0] - px) * lie; py += (v4[1] - py) * lie; pz += (v4[2] - pz) * lie }
        if (cl > 0f) {
            // the recorded knee's side: where its thigh points
            Mocap.matrix(cp, 9 + 4 * (Mocap.THIGH + i), m1, 0); cdir(4 + i, v4); M.apply(m1, 0, v4[0], v4[1], v4[2], v4, 0)
            px += (v4[0] + 0.12f * px - px) * cl; py += (v4[1] + 0.12f * py - py) * cl; pz += (v4[2] - pz) * cl
        }
        val pd = px * ux + py * uy + pz * uz; px -= pd * ux; py -= pd * uy; pz -= pd * uz; val pl = max(1e-4f, sqrt(px * px + py * py + pz * pz)); px /= pl; py /= pl; pz /= pl
        side3[0] = px; side3[1] = py; side3[2] = pz; kneeSide[i].copyInto(v6)
        settle(if (commit) kneeSide[i] else v6, ux, uy, uz, side3, step); px = side3[0]; py = side3[1]; pz = side3[2]
        val ca = ((la * la + d * d - lb * lb) / (2f * la * d)).coerceIn(-1f, 1f); val sa = sqrt(1f - ca * ca)
        o[0] = hp[0] + (ux * ca + px * sa) * la; o[1] = hp[1] + (uy * ca + py * sa) * la; o[2] = hp[2] + (uz * ca + pz * sa) * la
        // the hinge: pole x leg
        kneeV[0] = py * uz - pz * uy; kneeV[1] = pz * ux - px * uz; kneeV[2] = px * uy - py * ux
        an[0] = hp[0] + ux * d; an[1] = hp[1] + uy * d; an[2] = hp[2] + uz * d
    }
    private var kneeOut = 0f
    /** two knees passing each other, or a foot turned in under the body: they go round each other, not through */
    private fun kneesApart() {
        val a = rig.calf[0] * 3; val b = rig.calf[1] * 3; val need = rig.thick[5] * 1.9f; var gap = 0f; for (q in 0..2) gap += (pos[a + q] - pos[b + q]) * hipD[q * 3]
        val ahead = hypot(pos[a + 1] - pos[b + 1], pos[a + 2] - pos[b + 2]); val short = max(0f, need - gap) * M.smooth((need * 1.5f - ahead) / (need * 0.7f))
        val to = if (mw[0] < 0.5f || cl > 0.5f) 0f else (kneeOut + short * 9f - 0.05f).coerceIn(0f, 0.9f); kneeOut += (to - kneeOut) * (1f - exp(-step * 28f))
        if (short > 0.004f && started) { leg(0); leg(1) }
    }
    private fun leg(i: Int, commit: Boolean = true) {
        val T = rig.thigh[i]; val K = rig.calf[i]; val A = rig.foot[i]; val B = rig.toe[i]
        hipPoint(T, v0, 0); kneeAt(i, v0, v1, commit)
        M.frame(rig.d(T, K, 0), rig.d(T, K, 1), rig.d(T, K, 2), 1f, 0f, 0f, m0, 0); M.frame(v1[0] - v0[0], v1[1] - v0[1], v1[2] - v0[2], kneeV[0], kneeV[1], kneeV[2], m1, 0); M.tmul(m1, 0, m0, 0, turn, T * 9)
        M.frame(rig.d(K, A, 0), rig.d(K, A, 1), rig.d(K, A, 2), 1f, 0f, 0f, m0, 0); M.frame(an[0] - v1[0], an[1] - v1[1], an[2] - v1[2], kneeV[0], kneeV[1], kneeV[2], m1, 0); M.tmul(m1, 0, m0, 0, turn, K * 9)
        M.copy(footD, i * 9, turn, A * 9); M.copy(toeD, i * 9, turn, B * 9)
        // an ankle bends so far and no further
        if (mw[2] < 0.5f) { M.tmul(turn, K * 9, footD, i * 9, m2, 0); M.log(m2, 0, v3, 0); val x = v3[0].coerceIn(-0.72f, 0.92f); if (x != v3[0]) { M.axis(kneeV[0], kneeV[1], kneeV[2], (x - v3[0]) * -1f, m3, 0); M.apply(turn, K * 9, 1f, 0f, 0f, v4, 0); M.axis(v4[0], v4[1], v4[2], x - v3[0], m3, 0); M.mul(m3, 0, footD, i * 9, turn, A * 9); M.mul(m3, 0, toeD, i * 9, turn, B * 9) } }
        if (mw[3] > 0f && cl < 1f) {
            M.axis(1f, 0f, 0f, 0.38f, m2, 0); M.mul(hipD, 0, m2, 0, m2, 0); M.axis(0f, 0f, 1f, if (i == 0) 0.25f else -0.25f, m3, 0); M.mul(m2, 0, m3, 0, m2, 0)
            mix(footD, i * 9, m2, 0, mw[3] * (1f - cl), turn, A * 9); mix(toeD, i * 9, m2, 0, mw[3] * (1f - cl), turn, B * 9)
        }
        place(T); place(K); place(A); place(B)
    }

    // ---- how a real person stands, and bends down and comes up again: recorded, for everybody on their feet
    private val rec = FloatArray(Mocap.SIZE); private val rec2 = FloatArray(Mocap.SIZE); private var recW = 0f; private var recClip: Mocap.Clip? = null
    /** the recorded hips from between the feet, their turn, and the back's bend from hips to chest */
    private val recHip = FloatArray(3); private val recHipD = FloatArray(9); private val recBack = FloatArray(3)
    private fun standing(b: Float) {
        val st = Mocap.clip("stand"); val bd = Mocap.clip("bend"); recClip = st; recW = 0f; if (st == null || bd == null) return
        val go = min(stepW, gaitW); recW = mw[0] * (1f - max(0f, walk - go)) * (1f - cl); if (recW < 0.004f) { recW = 0f; return }
        st.at(time * 0.9f + phase * 3f, false, rec)
        if (b > 0.001f) { bd.at(bendAt(bd, b), false, rec2); val k = M.smooth(b * 4f); Mocap.blend(rec, rec2, k); rec2.copyInto(rec) }
        for (q in 0..1) recHip[q] = (rec[q] - (rec[3 + q] + rec[6 + q]) / 2f) * legLen
        // (a deep reach: the knees give more than the recording's)
        recHip[2] = tall(rec[2]) * legLen + rig.footZ - 0.16f * legLen * M.smooth((b - 0.55f) / 0.45f)
        // walking: the hips and the back of the recorded walk, in step with the feet
        gclip?.let { if (go > 0f && b < 0.3f) { val k = go * (1f - b / 0.3f); recHip[2] += (of(hipZ, gp) - recHip[2]) * k; gpose.copyInto(rec2); Mocap.blend(rec, rec2, k); rec2.copyInto(rec) } }
        Mocap.matrix(rec, 9, recHipD, 0); Mocap.matrix(rec, 9 + 4 * Mocap.CHEST, m1, 0); M.tmul(recHipD, 0, m1, 0, m2, 0); M.log(m2, 0, recBack, 0)
    }
    /** where in the recorded bend the back leans as far as [b] says: how steep the chest is at 33 moments of it, turned round */
    private fun bendAt(c: Mocap.Clip, b: Float): Float {
        if (steep[32] == 0f) { val q = FloatArray(Mocap.SIZE); for (i in 0..32) { c.at(BEND0 + (BEND1 - BEND0) * i / 32f, false, q); Mocap.matrix(q, 9 + 4 * Mocap.CHEST, m1, 0); steep[i] = max(if (i == 0) 0f else steep[i - 1] + 1e-4f, atan2(m1[7], m1[8])) }; val s0 = steep[0]; for (i in 0..32) steep[i] -= s0 }
        val w = 1.35f * b; var i = 0; while (i < 31 && steep[i + 1] < w) i++
        return BEND0 + (BEND1 - BEND0) * (i + ((w - steep[i]) / (steep[i + 1] - steep[i])).coerceIn(0f, 1f)) / 32f
    }
    private val steep = FloatArray(33)
    private fun standArm(s: Int) {
        val c = recClip ?: return; val a = arm[s]; if (!started) a.idle = 1f else if (a.free <= 0f) a.idle = 0f else if (!a.held && a.t >= 1f && a.free >= 1f) a.idle = min(1f, a.idle + step / 0.6f)
        if (a.idle <= 0f) return; val p = cp; val k = cclip; val m = cmir; cp = rec; cclip = c; cmir = false
        mocapArm(s, recW * (1f - gaitW) * M.smooth(a.idle)); cp = p; cclip = k; cmir = m
    }

    // ---- a recorded movement over the pose (core/Mocap)
    private var cp = FloatArray(Mocap.SIZE); private val cq = FloatArray(Mocap.SIZE); private val cs2 = FloatArray(Mocap.SIZE); private var cclip: Mocap.Clip? = null; private var cmir = false; private var cfade = 1f
    /** its share: hips and legs, back and arms */
    private var cl = 0f; private var cb = 0f; private var ch = 1f
    private val legLen = if (rig.ok) rig.thighLen[0] + rig.calfLen[0] else 1f
    /** hips (0), left and right ankle (1, 2) of the recording, on these legs */
    private fun cpos(j: Int, q: Int) = cp[j * 3 + q] * legLen + (if (q == 2) rig.footZ else 0f)
    private fun cdir(k: Int, o: FloatArray) { val c = cclip!!; val j = if (cmir) k xor 1 else k; for (q in 0..2) o[q] = c.dir[j * 3 + q]; if (cmir) o[0] = -o[0] }
    private fun mocap(act: Act, dt: Float) {
        val b = if (act.hold >= 0 && being == Act.Body.STAND) act.balance else 0f; bal += (b - bal) * (1f - exp(-dt * 6f)); balF += ((if (b > 0f && act.holdT < 1f) (if (act.holdFoot == 0) -1f else 1f) else 0f) - balF) * (1f - exp(-dt * 4f))
        val c = act.clip; val far = if (started) dt / CLIP_IN else 1f; tight += (act.narrow - tight) * (1f - exp(-dt * 6f))
        if (c == null) { cl = max(0f, cl - far); cb = max(0f, cb - far); gait(act, dt); if (cclip == null || cl <= 0f && cb <= 0f) { cl = 0f; cb = 0f; cclip = null; return }; clipLegs(); return }
        // out of a walk into a recording: the arms leave the walk while the recording takes them, not in one frame
        if (gaitW > 0f) { gaitW *= exp(-dt * 7f); if (gaitW < 0.004f) gaitW = 0f }
        // its share is taken and given back over a moment: a recording that begins or ends in one frame is a cut
        cl += (act.clipLegs.coerceIn(0f, 1f) - cl).coerceIn(-far, far); cb += (act.clipBack.coerceIn(0f, 1f) - cb).coerceIn(-far, far); ch += (act.clipHead.coerceIn(0f, 1f) - ch).coerceIn(-far, far)
        // from one recording to the next: half a second, out of the last pose
        if (cclip != null && cclip !== c && started) { cp.copyInto(cq); cfade = 0f } else if (cclip == null) cfade = 1f
        cclip = c; cmir = act.clipMirror; c.at(act.clipT, cmir, cp)
        act.stand?.let { f -> if (f !== c) { f.at(act.standT, false, cs2)
            for (q in 0..1) { val d = (cs2[3 + q] + cs2[6 + q] - cp[3 + q] - cp[6 + q]) / 2f; cp[q] += d }
            for (q in 3..8) cp[q] = cs2[q]; for (b in Mocap.FOOT until Mocap.BONES) for (q in 0..3) cp[9 + b * 4 + q] = cs2[9 + b * 4 + q] } }
        if (cfade < 1f) { cfade = min(1f, cfade + dt / 0.5f); Mocap.blend(cq, cp, M.smooth(cfade)) }
        if (act.clipLean != 0f || act.clipSide != 0f || act.clipTwist != 0f || act.clipLow != 0f) Mocap.pulled(cp, act.clipLean, act.clipSide, act.clipTwist, act.clipLow)
        clipLegs()
    }
    private val CLIP_IN = 0.30f
    private fun clipLegs() {
        if (cl > 0f) for (i in 0..1) {
            for (q in 0..2) ankle[i * 3 + q] += (cpos(1 + i, q) - ankle[i * 3 + q]) * cl
            Mocap.matrix(cp, 9 + 4 * (Mocap.FOOT + i), m1, 0); mix(footD, i * 9, m1, 0, cl, footD, i * 9)
            Mocap.matrix(cp, 9 + 4 * (Mocap.TOE + i), m1, 0); mix(toeD, i * 9, m1, 0, cl, toeD, i * 9)
        }
    }
    // ---- the arms of a walk (assets/jobs/walk.bin): in step with the feet, which stay the steps made here
    private var gaitW = 0f; private var gp = 0f
    /** the balance (Act.balance), and which arm goes forward: +1 the left one */ private var bal = 0f; private var balF = 0f
    private fun gait(act: Act, dt: Float) {
        val c = Mocap.clip("walk"); val v = hypot(vx, vy); val ahead = if (v > 0.05f) (vx * cs + vy * sn) / v else 0f
        val want = if (c == null || being != Act.Body.STAND) 0f else walk * M.smooth((v - 0.12f) / 0.5f) * M.smooth((ahead - 0.2f) / 0.5f) * (1f - act.balance); gaitW += (want - gaitW) * (1f - exp(-dt * 9f)); if (c == null || gaitW < 0.004f) { gaitW = 0f; return }
        // the clip starts where the left foot leaves the ground, the right one half a turn later; a foot is in the air for 0.4 of it
        val to = if (swing[0] >= 0f) 0.45f * swing[0] else if (swing[1] >= 0f) 0.5f + 0.45f * swing[1] else gp + min(0.9f * dt, (if (gp < 0.5f) 0.5f else 1f) - gp)
        var d = to - gp; if (d > 0.5f) d -= 1f else if (d < -0.5f) d += 1f
        gp += (d * (1f - exp(-dt * 13f))).coerceIn(-2.2f * dt, 2.2f * dt); gp -= floor(gp)
        gclip = c; c.at(gp * c.seconds, false, gpose)
    }
    private val gpose = FloatArray(Mocap.SIZE); private var gclip: Mocap.Clip? = null
    private var tight = 0f
    private fun gaitArm(s: Int) {
        val c = gclip ?: return; val p = cp; val k = cclip; val m = cmir; cp = gpose; cclip = c; cmir = false
        mocapArm(s, gaitW * (1f - 0.85f * tight)); cp = p; cclip = k; cmir = m
    }
    private fun over(j: Int, b: Int, w: Float) { Mocap.matrix(cp, 9 + 4 * b, m1, 0); mix(turn, j * 9, m1, 0, w, turn, j * 9) }
    /** the back: the recording's bend from the hips to the chest, spread over the joints */
    private fun mocapBack() {
        Mocap.matrix(cp, 9, m2, 0); Mocap.matrix(cp, 9 + 4 * Mocap.CHEST, m3, 0); var s = 0f
        for (k in rig.spine.indices) { val i = rig.spine[k]; s += rig.spineShare[k]; place(i); mix(m2, 0, m3, 0, min(0.9999f, s), m1, 0); mix(turn, i * 9, m1, 0, cb, turn, i * 9) }
    }
    private fun mocapHead() { for (i in rig.neck) { place(i); over(i, Mocap.NECK, cb * ch) }; place(rig.head); over(rig.head, Mocap.HEAD, cb * ch) }
    /** a limb's recorded turn, [k] its bone in Clip.dir, for a rig whose bind pose holds that bone another way */
    private fun limb(j: Int, to: Int, k: Int, b: Int, w: Float) {
        cdir(k, v1); val x = rig.d(j, to, 0); val y = rig.d(j, to, 1); val z = rig.d(j, to, 2); val l = 1f / max(1e-4f, sqrt(x * x + y * y + z * z))
        swing(x * l, y * l, z * l, v1[0], v1[1], v1[2], m0); Mocap.matrix(cp, 9 + 4 * b, m1, 0); M.mul(m1, 0, m0, 0, m2, 0); mix(turn, j * 9, m2, 0, w, turn, j * 9)
    }
    private fun mocapArm(s: Int, share: Float) {
        val a = arm[s]; val w = share * M.jerk(a.free); if (w <= 0f) return
        val C = rig.clav[s]; val U = rig.upper[s]; val F = rig.fore[s]; val H = rig.hand[s]
        over(C, Mocap.CLAV + s, w); limb(U, F, s, Mocap.UPPER + s, w); limb(F, H, 2 + s, Mocap.FORE + s, w); limb(H, rig.finger[s * 15 + 6], 2 + s, Mocap.HAND + s, w)
        place(C); place(U); place(F); place(H)
        for (f in 0..4) for (k in 0..2) { val i = rig.finger[s * 15 + f * 3 + k]; rig.fingerTurn(s, f, k, a.now, m4, 0); M.mul(turn, H * 9, m4, 0, turn, i * 9) }
        val c = rig.cup[s]; M.apply(turn, H * 9, c[0], c[1], c[2], v0, 0); outOf(pos[H * 3] + v0[0], pos[H * 3 + 1] + v0[1], pos[H * 3 + 2] + v0[2], hands[s])
    }

    private val own = BooleanArray(n).also { o ->
        if (rig.ok) { for (a in arrayOf(rig.clav, rig.upper, rig.fore, rig.hand, rig.thigh, rig.calf, rig.foot, rig.toe, rig.finger, rig.spine, rig.neck)) for (i in a) o[i] = true; o[rig.head] = true }
    }
    // ---- never a jump: whatever the act does (one recording after another, a script that starts a new one), the body leaves from where it was
    private val lastT = FloatArray(n * 9); private val offT = FloatArray(n * 3); private val offHip = FloatArray(3); private val lastHip = FloatArray(3); private var offK = 1f; private var hadClip: Mocap.Clip? = null; private var hadL = 0f; private var hadB = 0f
    /** the big joints, that show a jump */ private val big = if (rig.ok) intArrayOf(rig.chest, rig.head, rig.upper[0], rig.upper[1], rig.fore[0], rig.fore[1]) else IntArray(0)
    /** 0..1: how much of the last jump is still being made up for (the hands are on their way) */ val settling get() = if (offK >= 1f) 0f else 1f - M.smooth(offK)
    private fun smoothly() {
        for (i in 0 until n) if (rig.hipJoint[i]) M.copy(hipD, 0, turn, i * 9) else if (!own[i]) M.copy(turn, rig.parent[i] * 9, turn, i * 9)
        if (rig.ok) for (i in 0..1) { skipLay[rig.thigh[i]] = true; skipLay[rig.calf[i]] = true; skipLay[rig.foot[i]] = true; skipLay[rig.toe[i]] = true; if (arm[i].held) freeAtJump[i] = false; val k = !freeAtJump[i]; skipLay[rig.upper[i]] = k; skipLay[rig.fore[i]] = k; skipLay[rig.hand[i]] = k; for (f in 0..14) skipLay[rig.finger[i * 15 + f]] = k }
        if (!started) offK = 1f else if (step > 0f) {
            offK = min(1f, offK + step / EASE); turn.copyInto(rawT); hip.copyInto(rawHip); hipD.copyInto(rawHipD); pos.copyInto(rawPos); if (offK < 1f) { lay(1f - M.smooth(offK)) }
            // still further than a body goes in this time: from here on, out of the last frame
            val most = 17f * step + 0.03f; var jump = (cclip == null) != (hadClip == null) || abs(cl - hadL) > 0.3f || abs(cb - hadB) > 0.3f
            if (!jump) for ((bi, j) in big.withIndex()) { if (bi in 2..5 && (arm[bi and 1].held || arm[bi and 1].t < 1f)) continue /* it holds something: that is what moves it */; var tr = 0f; for (q in 0..8) tr += lastT[j * 9 + q] * turn[j * 9 + q]; if (tr < 1f + 2f * cos(min(3.1f, most))) { jump = true; break } }
            if (!jump) jump = abs(hip[0] - lastHip[0]) + abs(hip[1] - lastHip[1]) > 4f * step + 0.03f || abs(z / h + hip[2] - lastHip[2]) > 3.5f * step + 0.03f
            for (i in 0..1) { var d = 0f; val lw0 = if (moved3) 1f - M.smooth(offK) else 0f; for (q in 0..2) { val v = ankle[i * 3 + q] + offAnk[i * 3 + q] * lw0 + (if (q == 2) z / h else 0f); d += abs(v - askedAnk[i * 3 + q]) }; if (!jump && d > 14f * step + 0.05f) jump = true }
            if (jump) { for (i in 0..1) freeAtJump[i] = !arm[i].held
                for (i in 0..1) { val k = arm[i].held; skipLay[rig.upper[i]] = k; skipLay[rig.fore[i]] = k; skipLay[rig.hand[i]] = k; for (f in 0..14) skipLay[rig.finger[i * 15 + f]] = k }
                if (moved3) { rawT.copyInto(turn); rawHip.copyInto(hip) }
                for (i in 0 until n) { for (a in 0..2) for (c in 0..2) mm[a * 3 + c] = lastT[i * 9 + a * 3] * turn[i * 9 + c * 3] + lastT[i * 9 + a * 3 + 1] * turn[i * 9 + c * 3 + 1] + lastT[i * 9 + a * 3 + 2] * turn[i * 9 + c * 3 + 2]; M.log(mm, 0, offT, i * 3) }
                for (q in 0..1) offHip[q] = lastHip[q] - hip[q]; offHip[2] = lastHip[2] - (z / h + hip[2])
                for (i in 0..1) { for (q in 0..1) offAnk[i * 3 + q] = lastAnk[i * 3 + q] - ankle[i * 3 + q]; offAnk[i * 3 + 2] = lastAnk[i * 3 + 2] - (z / h + ankle[i * 3 + 2]); for (a in 0..2) for (c in 0..2) mm[a * 3 + c] = lastFoot[i * 9 + a * 3] * footD[i * 9 + c * 3] + lastFoot[i * 9 + a * 3 + 1] * footD[i * 9 + c * 3 + 1] + lastFoot[i * 9 + a * 3 + 2] * footD[i * 9 + c * 3 + 2]; M.log(mm, 0, offFoot, i * 3) }
                offK = 0f; lay(1f)
            }
        }
        val lw1 = if (moved3) 1f - M.smooth(offK) else 0f; for (i in 0..1) { M.copy(turn, rig.foot[i] * 9, lastFoot, i * 9); for (q in 0..2) askedAnk[i * 3 + q] = ankle[i * 3 + q] + offAnk[i * 3 + q] * lw1 + (if (q == 2) z / h else 0f) }
        turn.copyInto(lastT); lastHip[0] = hip[0]; lastHip[1] = hip[1]; lastHip[2] = z / h + hip[2]; hadClip = cclip; hadL = cl; hadB = cb
    }
    /** the pose with [w] of the way back to where it came from */
    private fun lay(w: Float) {
        if (w <= 0f) return
        for (i in 0 until n) { if (skipLay[i]) continue; M.turn(offT[i * 3] * w, offT[i * 3 + 1] * w, offT[i * 3 + 2] * w, mm, 0); M.mul(mm, 0, turn, i * 9, turn, i * 9) }
        for (i in 0 until n) if (rig.hipJoint[i]) { M.copy(turn, i * 9, hipD, 0); break }
        for (q in 0..2) hip[q] += offHip[q] * w
        moved3 = true
        for (i in 0 until n) { if (skipLay[i]) continue; if (rig.hipJoint[i]) M.copy(hipD, 0, turn, i * 9) else if (!own[i]) M.copy(turn, rig.parent[i] * 9, turn, i * 9); place(i) }
        // the feet go from where they stood to where they stand, the hands stay on what they hold: legs and arms between them bend as they must
        for (i in 0..1) { for (q in 0..2) ankle[i * 3 + q] += offAnk[i * 3 + q] * w; val o = i * 3; M.turn(offFoot[o] * w, offFoot[o + 1] * w, offFoot[o + 2] * w, mm, 0); M.mul(mm, 0, footD, i * 9, footD, i * 9); M.mul(mm, 0, toeD, i * 9, toeD, i * 9)
            leg(i, false); for (q in 0..2) ankle[i * 3 + q] -= offAnk[i * 3 + q] * w; M.turn(-offFoot[o] * w, -offFoot[o + 1] * w, -offFoot[o + 2] * w, mm, 0); M.mul(mm, 0, footD, i * 9, footD, i * 9); M.mul(mm, 0, toeD, i * 9, toeD, i * 9) }
        for (s in 0..1) if (arm[s].held) { val a = arm[s]; val U = rig.upper[s]; val F = rig.fore[s]; val H = rig.hand[s]; val bl = 1f / rig.foreLen[s]; place(U); for (q in 0..2) sh[q] = pos[U * 3 + q]; for (q in 0..2) wk[q] = wrist[s][q]; solve(s, a, a.swivel); M.copy(upD, 0, turn, U * 9); place(F)
            M.axis(rig.d(F, H, 0) * bl, rig.d(F, H, 1) * bl, rig.d(F, H, 2) * bl, wrist[s][2] * 0.5f, m0, 0); M.mul(foD, 0, m0, 0, turn, F * 9); place(H); for (q in 0..2) wrist[s][q] = wk[q]; for (f in 0..14) place(rig.finger[s * 15 + f]) }
    }
    private val wk = FloatArray(3); private val offAnk = FloatArray(6); private val lastAnk = FloatArray(6); private val askedAnk = FloatArray(6); private val offFoot = FloatArray(6); private val lastFoot = FloatArray(18); private val skipLay = BooleanArray(n); private val freeAtJump = booleanArrayOf(true, true)
    private var moved3 = false; private val rawT = FloatArray(n * 9); private val rawHip = FloatArray(3); private val rawHipD = FloatArray(9); private val rawPos = FloatArray(n * 3)
    /** the joints go on from where they had them reckoned, not from where they were shown */
    private fun unlay() { if (!moved3) return; rawT.copyInto(turn); rawHip.copyInto(hip); rawHipD.copyInto(hipD); rawPos.copyInto(pos); moved3 = false }
    private fun finish() {
        moved3 = false; smoothly()
        val r = rig.rest
        for (i in 0 until n) {
            if (rig.hipJoint[i]) M.copy(hipD, 0, turn, i * 9) else if (!own[i]) M.copy(turn, rig.parent[i] * 9, turn, i * 9)
            place(i); if (i == rig.foot[0] || i == rig.foot[1]) { val q = if (i == rig.foot[0]) 0 else 3; lastAnk[q] = pos[i * 3]; lastAnk[q + 1] = pos[i * 3 + 1]; lastAnk[q + 2] = pos[i * 3 + 2] + z / h }
            val t = i * 9; val o = i * 12
            M.apply(turn, t, r[i * 3], r[i * 3 + 1], r[i * 3 + 2], v0, 0)
            for (q in 0..2) { skin[o + q * 4] = turn[t + q * 3]; skin[o + q * 4 + 1] = turn[t + q * 3 + 1]; skin[o + q * 4 + 2] = turn[t + q * 3 + 2]; skin[o + q * 4 + 3] = pos[i * 3 + q] - v0[q] }
        }
        for (s in 0..1) { val k = s * 9; for (q in 0..2) { shownArm[k + q] = pos[rig.upper[s] * 3 + q]; shownArm[k + 3 + q] = pos[rig.fore[s] * 3 + q]; shownArm[k + 6 + q] = pos[rig.hand[s] * 3 + q] }; M.copy(turn, rig.hand[s] * 9, shownHand, k); M.copy(turn, rig.upper[s] * 9, shownTurn, k * 2); M.copy(turn, rig.fore[s] * 9, shownTurn, k * 2 + 9) }
        if (moved3) {
            // the hands' own places and the eyes go along
            for (s in 0..1) { val H = rig.hand[s]; val c = if (arm[s].held) arm[s].now.hold else rig.cup[s]; M.apply(turn, H * 9, c[0], c[1], c[2], v0, 0); outOf(pos[H * 3] + v0[0], pos[H * 3 + 1] + v0[1], pos[H * 3 + 2] + v0[2], hands[s]) }
            val i = rig.head; M.apply(turn, i * 9, 0f, -1f, 0f, face, 0); M.apply(turn, i * 9, 0f, -0.09f, 0.07f, eye, 0); for (q in 0..2) eye[q] += pos[i * 3 + q]
        }
    }
    /** lying: the breastbone over the bed (m) */
    fun chestUp() = (LIE_R + rig.front) * h
    /** a joint's place in the frame */
    val rigJoints get() = n
    /** the head joint over the soles, standing straight (m) */
    val headUp get() = if (rig.ok) rig.rest[rig.head * 3 + 2] * h else 1.6f
    fun joint(j: Int, o: FloatArray) = outOf(pos[j * 3], pos[j * 3 + 1], pos[j * 3 + 2], o)

    companion object { /** as far as the second arm goes out with a thing in both hands, of its length */ var REACH = 0.96f
        /** the animation checker (baker/BodyCheck) looks at every pose there is; in the game nobody does */ var watch: ((BodyPose, Act, Float) -> Unit)? = null
        /** the hip joints over a seat, over a bed; the knee over the floor (flesh and cloth); how far a kneeling foot rolls up */
        /** s it takes to make up for a jump of the act's */ const val EASE = 0.38f
        /** rad/s: how fast one turns round on one's feet */ private const val TURN_V = 2.7f
        /** m/s on the way to something, on the whole (twice that halfway) */ private const val HAND_V = 2.3f
        const val SEAT_R = 0.088f; const val LIE_R = 0.115f; const val KNEE_R = 0.062f; private const val KNEE_ROLL = 1.2f
        /** the recorded bend (s): where it begins, and its lowest */ private const val BEND0 = 0.75f; private const val BEND1 = 2.40f
    }
}
