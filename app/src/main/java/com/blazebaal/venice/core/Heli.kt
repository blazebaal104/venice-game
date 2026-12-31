// The police helicopter, flown and not slid along a line: a thrust that points where the rotor's disc points, six tonnes that take
// their time, drag, wind and gusts. The pilot (the lower half) asks for a tilt, a turn and a pull on the collective, and gets them as
// late as a real one does. A second pair of hands works the searchlight: it follows the boat a little behind, loses it under a bridge
// or behind a house, looks where it should come out and catches it again.
// Pure logic: render/HeliScene draws it, audio/Audio is told where it is.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class Heli(private val sky: Skyline, seed: Long, fromX: Float, fromY: Float, toX: Float, toY: Float) {
    enum class Phase { COMING, ON, LEAVING, GONE }
    /** what the pilot has to say; the caller finds the words */
    enum class Say { COMING, SEEN, LEFT, RIGHT, BRIDGE, HOUSES, AGAIN, LAGOON, FUEL, LEAVING, STOPPED }

    // ---------------------------------------------------------------- the machine. Pitch nose up +, roll right down +, yaw as a boat's heading
    var x = fromX; var y = fromY; var z = 70f; var vx = 0f; var vy = 0f; var vz = 0f
    var yaw = atan2(toY - fromY, toX - fromX); var pitch = 0f; var roll = 0f; private var wp = 0f; private var wr = 0f; var turn = 0f; private set
    /** the pull of the rotor against its weight (1: hovering) */ var load = 1f; private set
    /** the disc against the body: it tilts first and the body swings after it (rad, forward + and right +); the blades' cone */
    var flapF = 0f; private set; var flapR = 0f; private set; var cone = 0.06f; private set
    /** how far round the rotor and the tail rotor have turned (rad), and at what part of full speed */
    var spin = 0f; private set; var spinTail = 0f; private set; var rpm = 1f; private set
    private var gx = 0f; private var gy = 0f; private var gz = 0f; private val r = Random(seed)
    var windX = 0f; var windY = 0f
    var phase = Phase.COMING; private set; var clock = 0f; private set; var stay = 260f
    private var askP = 0f; private var askR = 0f; private var askTurn = 0f; private var askLoad = 1f; private var left = 0f; private var side = if (r.nextBoolean()) 1f else -1f; private var sideT = 0f; private var circle = r.nextFloat() * 6.28f; private var back = 34f; private var shut = 0f; private var tellAgain = 0f; private var round = 0f
    val speed get() = hypot(vx, vy)

    // ---------------------------------------------------------------- the lamp
    /** where the lamp is, which way it shines (world), whether it burns and whether it has the boat */
    val lampAt = FloatArray(3); val lampDir = floatArrayOf(1f, 0f, -0.5f); var lit = false; var locked = false; private set
    /** the fork's and the drum's angles against the body, for the model */ var lampYaw = 0f; private set; var lampPitch = 0.5f; private set
    private var aimX = toX; private var aimY = toY; private var avx = 0f; private var avy = 0f; private var lost = 0f; private var got = 0f; private var hunt = 0f; private var lastX = toX; private var lastY = toY; private var lastVx = 0f; private var lastVy = 0f; private var wob = r.nextFloat() * 9f
    private var saidT = 0f; private var wasTurn = 0f; private var said = HashSet<Say>()

    /** somebody's hands on it: the stick (-1..1), the lamp, and the point on the water it lights; null: it flies itself */
    class Hands { @Volatile var fwd = 0f; @Volatile var side = 0f; @Volatile var up = 0f; @Volatile var turn = 0f; @Volatile var lamp = true; @Volatile var aimX = 0f; @Volatile var aimY = 0f }
    @Volatile var hands: Hands? = null; private var high = 60f
    /** how it is, for the other phones */
    fun state() = floatArrayOf(x, y, z, vx, vy, vz, yaw, pitch, roll, turn, load, lampYaw, lampPitch, if (lit) 1f else 0f, if (locked) 1f else 0f, phase.ordinal.toFloat())
    /** flown on another phone: on from what it last said, eased to it */
    fun follow(dt: Float, s: FloatArray, fresh: Boolean) {
        if (fresh && hypot(s[0] - x, s[1] - y) > 60f) { x = s[0]; y = s[1]; z = s[2]; yaw = s[6]; pitch = s[7]; roll = s[8] }
        s[0] += s[3] * dt; s[1] += s[4] * dt; s[2] += s[5] * dt; s[6] = Pilot.wrap(s[6] + s[9] * dt); val k = 1f - exp(-dt * 6f); vx = s[3]; vy = s[4]; vz = s[5]
        x += vx * dt + (s[0] - x - vx * dt) * k; y += vy * dt + (s[1] - y - vy * dt) * k; z += vz * dt + (s[2] - z - vz * dt) * k; yaw = Pilot.wrap(yaw + Pilot.wrap(s[6] - yaw) * k); pitch += (s[7] - pitch) * k; roll += (s[8] - roll) * k; turn = s[9]; load += (s[10] - load) * k
        lampYaw += (s[11] - lampYaw) * k; lampPitch += (s[12] - lampPitch) * k; lit = s[13] > 0.5f; locked = s[14] > 0.5f; phase = Phase.values()[s[15].toInt().coerceIn(0, 3)]; clock += dt; cone = 0.030f + 0.034f * load; spin = (spin + OMEGA * dt) % TAU; spinTail = (spinTail + OMEGA * 4.86f * dt) % TAU
        val o = FloatArray(3); body(LX, LY, LZ, o); lampAt[0] = x + o[0]; lampAt[1] = y + o[1]; lampAt[2] = z + o[2]; val cy = cos(lampYaw); val sy = sin(lampYaw); val cq = cos(lampPitch); val sq = sin(lampPitch); body(cy * cq, sy * cq, -sq, lampDir)
    }
    fun leave() { if (phase == Phase.COMING || phase == Phase.ON) { phase = Phase.LEAVING; left = 0f } }

    /** [bx], [by]: the boat it is after, its speed over the water and its heading; [done]: it has stopped for good */
    fun update(dtIn: Float, bx: Float, by: Float, bvx: Float, bvy: Float, done: Boolean, dark: Boolean, say: MutableList<Say>) {
        if (phase == Phase.GONE || dtIn <= 0f) return
        val dt = min(dtIn, 0.1f); clock += dt; saidT -= dt
        val d = hypot(bx - x, by - y)
        if (phase == Phase.COMING && d < 130f) phase = Phase.ON
        if (clock > 6f && said.add(Say.COMING)) say.add(Say.COMING)
        if (phase == Phase.ON) { stay -= dt; if (stay < 45f && said.add(Say.FUEL)) say.add(Say.FUEL); if (stay <= 0f) { leave(); say.add(Say.LEAVING) } }
        pilot(dt, bx, by, bvx, bvy, done, d)
        var left = dt; while (left > 1e-4f) { val h = min(left, 1f / 60f); fly(h); left -= h }
        lamp(dt, bx, by, bvx, bvy, dark, done, say)
        if (phase == Phase.LEAVING) { this.left += dt; if (this.left > 28f && d > 900f || this.left > 90f) phase = Phase.GONE }
    }

    private fun pilot(dt: Float, bx: Float, by: Float, bvx: Float, bvy: Float, done: Boolean, d: Float) {
        val bs = hypot(bvx, bvy); val tx: Float; val ty: Float; var wantVx: Float; var wantVy: Float; var face = Float.NaN
        val hd = hands
        if (hd != null && phase != Phase.LEAVING) { phase = Phase.ON; stay = 260f; val c = cos(yaw); val s = sin(yaw); val f = hd.fwd.coerceIn(-0.5f, 1f) * 44f; val l = hd.side.coerceIn(-1f, 1f) * 18f; wantVx = c * f + s * l; wantVy = s * f - c * l }
        else if (phase == Phase.LEAVING) { val a = atan2(y - by, x - bx); wantVx = cos(a) * 62f; wantVy = sin(a) * 62f }
        else if (phase == Phase.COMING) { val a = atan2(by - y, bx - x); val v = min(70f, sqrt(2f * 2.4f * max(0f, d - 45f)) + bs); wantVx = cos(a) * v; wantVy = sin(a) * v; if (d < 300f) face = a }
        else {
            // behind it and a little to a side while it runs, so that the lamp looks down the canal it is in; round it, slowly, once it stands
            back += ((if (shut > 0.4f) 7f else 34f) - back) * min(1f, dt * (if (shut > 0.4f) 0.9f else 0.12f))       // houses in the way: over its head
            sideT -= dt; if (sideT <= 0f) { sideT = 14f + 14f * r.nextFloat(); side = -side }
            if (bs > 3.5f) { val ux = bvx / bs; val uy = bvy / bs; tx = bx - ux * back - uy * side * back * 0.32f; ty = by - uy * back + ux * side * back * 0.32f; circle = atan2(ty - by, tx - bx) }
            else { circle += side * dt * 0.075f; tx = bx + cos(circle) * (back + 2f); ty = by + sin(circle) * (back + 2f) }
            val ex = tx - x; val ey = ty - y; val e = hypot(ex, ey); val v = min(e * 0.42f, sqrt(2f * 2.2f * e)); wantVx = bvx + (if (e > 0.1f) ex / e * v else 0f); wantVy = bvy + (if (e > 0.1f) ey / e * v else 0f)
            val s = hypot(wantVx, wantVy); if (s > 58f) { wantVx *= 58f / s; wantVy *= 58f / s }
            face = atan2(by - y, bx - x)
        }
        // the bell towers: round them, never over
        var hard = false; var any = false
        for (t in sky.towers) if (t[3] > z - 14f) {
            val nx = x - t[0]; val ny = y - t[1]; val e = max(1f, hypot(nx, ny)); val ux = nx / e; val uy = ny / e; val coming = max(0f, -(vx * nx + vy * ny) / e); val room = e - t[2] - 24f - coming * 1.1f; if (room > 90f) continue; any = true
            // never faster towards it than it can still stop; what is left of the speed goes round, on the side it is already on
            val inward = -(wantVx * ux + wantVy * uy); val may = if (room > 0f) sqrt(2f * 1.8f * room) else -7f
            if (inward > may) { wantVx += ux * (inward - may); wantVy += uy * (inward - may); if (round == 0f) round = if (vx * -uy + vy * ux >= 0f) 1f else -1f; val sd = round; hard = true; val g = min(14f, (inward - max(0f, may)) * 0.8f); wantVx += -uy * sd * g; wantVy += ux * sd * g }
        }
        if (!any) round = 0f
        // the tilt that gives that change of speed, never more than a passenger would forgive
        var ax = (wantVx - vx) * 0.62f; var ay = (wantVy - vy) * 0.62f; val a = hypot(ax, ay); val most = if (hard) 6.2f else 4.6f; if (a > most) { ax *= most / a; ay *= most / a }
        val air = hypot(vx - windX, vy - windY); ax += DRAG * air * (vx - windX); ay += DRAG * air * (vy - windY)
        val c = cos(yaw); val s = sin(yaw); val f = ax * c + ay * s; val rt = ax * s - ay * c
        askP = (-atan(f / G)).coerceIn(-0.46f, 0.46f); askR = atan(rt / G).coerceIn(-0.58f, 0.58f)
        // fast, the nose goes where it flies; slow, it looks at what it lights
        val fast = ((speed - 13f) / 10f).coerceIn(0f, 1f); val course = if (speed > 1f) atan2(vy, vx) else yaw
        var e = Pilot.wrap(course - yaw) * fast; if (!face.isNaN()) e += Pilot.wrap(face - yaw) * (1f - fast)
        askTurn = if (hd != null) hd.turn.coerceIn(-1f, 1f) * -0.62f else (e * 0.9f).coerceIn(-0.62f, 0.62f)
        // high enough over what it will be over in the next seconds
        var top = sky.around(x, y, 22f); for (t in intArrayOf(1, 2, 4, 6, 9)) top = max(top, sky.around(x + vx * t, y + vy * t, 16f)); if (phase == Phase.ON) top = max(top, sky.around(bx, by, 26f) - 4f)
        if (hd != null) high = (high + hd.up.coerceIn(-1f, 1f) * 7f * dt).coerceIn(top + 12f, 190f) else high = z
        val goal = if (hd != null) high else max(if (phase == Phase.ON) 32f else 60f, top + (if (phase == Phase.ON) 17f else 20f)) + (if (phase == Phase.LEAVING) 30f else 0f) + (if (done) -4f else 0f); val vzWant = ((goal - z) * 0.45f).coerceIn(-5.5f, 8f)
        askLoad = ((1f + (vzWant - vz) * 0.85f / G) / max(0.6f, cos(pitch) * cos(roll))).coerceIn(0.45f, 1.55f)
    }

    private fun fly(h: Float) {
        // gusts: each wanders and forgets
        val k = sqrt(h) * 0.9f; gx += -gx * h * 0.5f + r.nextGaussian().toFloat() * k * (0.35f + 0.10f * hypot(windX, windY)); gy += -gy * h * 0.5f + r.nextGaussian().toFloat() * k * (0.35f + 0.10f * hypot(windX, windY)); gz += -gz * h * 0.9f + r.nextGaussian().toFloat() * k * 0.25f
        // the disc answers the stick at once, the body hangs under it and swings after
        val tp = askP + gx * 0.006f; val tr = askR + gy * 0.006f
        flapF += (((pitch - tp) * 0.42f).coerceIn(-0.10f, 0.10f) - flapF) * min(1f, h * 7f); flapR += (((tr - roll) * 0.42f).coerceIn(-0.10f, 0.10f) - flapR) * min(1f, h * 7f)
        wp += ((tp - pitch) * 3.4f - wp * 2.7f) * h; wr += ((tr - roll) * 4.6f - wr * 3.2f) * h; wp = wp.coerceIn(-0.45f, 0.45f); wr = wr.coerceIn(-0.6f, 0.6f)
        pitch += wp * h; roll += wr * h; turn += ((askTurn - turn) * 1.7f) * h; yaw = Pilot.wrap(yaw + turn * h); load += (askLoad - load) * min(1f, h * 2.8f)
        val t = G * load; val c = cos(yaw); val s = sin(yaw); val f = -sin(pitch) * t; val rt = sin(roll) * cos(pitch) * t; val up = cos(roll) * cos(pitch) * t
        val ax = vx - windX - gx; val ay = vy - windY - gy; val air = hypot(ax, ay); val across = ax * s - ay * c
        vx += (f * c + rt * s - DRAG * air * ax - 0.0011f * abs(across) * across * s) * h; vy += (f * s - rt * c - DRAG * air * ay + 0.0011f * abs(across) * across * c) * h; vz += (up - G - vz * 0.10f + gz * 0.35f) * h
        x += vx * h; y += vy * h; z += vz * h
        cone += ((0.030f + 0.034f * load) - cone) * min(1f, h * 6f); rpm += ((1f - 0.018f * (load - 1f)) - rpm) * min(1f, h * 1.2f)
        spin = (spin + OMEGA * rpm * h) % TAU; spinTail = (spinTail + OMEGA * 4.86f * rpm * h) % TAU
    }

    private fun lamp(dt: Float, bx: Float, by: Float, bvx: Float, bvy: Float, dark: Boolean, done: Boolean, say: MutableList<Say>) {
        // the lamp hangs under the nose
        val o = FloatArray(3); body(LX, LY, LZ, o); lampAt[0] = x + o[0]; lampAt[1] = y + o[1]; lampAt[2] = z + o[2]
        val d = hypot(bx - lampAt[0], by - lampAt[1]); lit = (hands?.lamp ?: dark) && phase != Phase.GONE && (phase == Phase.ON || phase == Phase.COMING && d < 420f || phase == Phase.LEAVING && left < 4f)
        val under = sky.covered(bx, by); val hid = under || blocked(bx, by); val wasLocked = locked; shut = if (hid && !under) min(1.2f, shut + dt) else max(0f, shut - dt * 0.25f); tellAgain -= dt
        if (!hid) lost = max(0f, lost - dt * 3f) else lost += dt
        val seen = lost < 0.35f && d < 260f
        if (seen) { lastX = bx; lastY = by; lastVx = bvx; lastVy = bvy; hunt = 0f } else { hunt += dt; lastX += lastVx * dt * exp(-hunt * 0.25f); lastY += lastVy * dt * exp(-hunt * 0.25f) }
        // the hand on the lamp: a spring after the boat, a little late, never quite still; when it is gone, circles round where it should be
        wob += dt; val slack = 0.5f + d * 0.006f + hypot(bvx, bvy) * 0.02f
        var gxT = lastX + slack * sin(wob * 1.3f) * 0.7f; var gyT = lastY + slack * cos(wob * 1.07f + 1f) * 0.7f
        if (!seen) { val q = min(16f, 2.5f + hunt * 3f); gxT += q * cos(hunt * 1.9f); gyT += q * sin(hunt * 1.9f) }
        val w = if (seen) 3.4f else 2.2f; avx += ((gxT - aimX) * w * w - (avx - lastVx * (if (seen) 0.86f else 0.4f)) * 2f * 0.72f * w) * dt; avy += ((gyT - aimY) * w * w - (avy - lastVy * (if (seen) 0.86f else 0.4f)) * 2f * 0.72f * w) * dt; aimX += avx * dt; aimY += avy * dt
        val off = hypot(aimX - bx, aimY - by); got = if (!hid && off < 6.5f && d < 260f) got + dt else 0f; locked = lit && got > 0.45f || locked && !hid && off < 9f
        var lx = aimX - lampAt[0]; var ly = aimY - lampAt[1]; var lz = 0.4f - lampAt[2]; val n = max(0.01f, sqrt(lx * lx + ly * ly + lz * lz)); lx /= n; ly /= n; lz /= n
        // into the body's frame: what the fork can reach
        val c = cos(yaw); val s = sin(yaw); val f = lx * c + ly * s; val l = -lx * s + ly * c; val cp = cos(pitch); val sp = sin(pitch); val f2 = f * cp + lz * sp; val u2 = -f * sp + lz * cp; val cr = cos(roll); val sr = sin(roll); val l3 = l * cr + u2 * sr; val u3 = u2 * cr - l * sr
        lampYaw = atan2(l3, f2).coerceIn(-2.2f, 2.2f); lampPitch = atan2(-u3, hypot(f2, l3)).coerceIn(-0.1f, 1.5f)
        val cy = cos(lampYaw); val sy = sin(lampYaw); val cq = cos(lampPitch); val sq = sin(lampPitch); body(cy * cq, sy * cq, -sq, lampDir)
        // what there is to say, one thing at a time
        if (phase != Phase.ON) { wasTurn = atan2(bvy, bvx); return }
        if (locked && said.add(Say.SEEN)) { say.add(Say.SEEN); saidT = 7f }
        if (!locked && hid && lost > (if (under) 0.35f else 1.3f) && !lostSaid && tellAgain <= 0f && saidT < 3f && Say.SEEN in said) { say.add(if (under) Say.BRIDGE else Say.HOUSES); saidT = 5f; lostSaid = true; tellAgain = 22f } else if (!wasLocked && locked && lostSaid) { lostSaid = false; if (saidT < 3f) { say.add(Say.AGAIN); saidT = 6f } }
        if (done && said.add(Say.STOPPED)) { say.add(Say.STOPPED); saidT = 8f }
        val bs = hypot(bvx, bvy); if (bs > 5f) { val h = atan2(bvy, bvx); val t = Pilot.wrap(h - wasTurn); if (locked && saidT <= 0f && abs(t) > 0.95f) { say.add(if (t > 0f) Say.LEFT else Say.RIGHT); saidT = 9f; wasTurn = h } else if (abs(t) < 0.5f || saidT > 0f) wasTurn = Pilot.wrap(wasTurn + t * min(1f, dt * 0.45f)) }
    }
    private var lostSaid = false
    /** a house stands between the lamp and the boat */
    private fun blocked(bx: Float, by: Float): Boolean {
        val dx = bx - lampAt[0]; val dy = by - lampAt[1]; val n = max(6, (hypot(dx, dy) / 5f).toInt())
        for (i in 1 until n) { val t = i.toFloat() / n; if (hypot(dx, dy) * (1f - t) < 4.5f) break; val h = lampAt[2] + (0.8f - lampAt[2]) * t; if (h < 34f && h < sky.top(lampAt[0] + dx * t, lampAt[1] + dy * t) - 2f) return true }
        return false
    }
    /** a vector of the body (forward, left, up) in the world */
    fun body(f: Float, l: Float, u: Float, o: FloatArray) {
        val cr = cos(roll); val sr = sin(roll); val l1 = l * cr - u * sr; val u1 = l * sr + u * cr       // rolled right: the left side comes up
        val cp = cos(pitch); val sp = sin(pitch); val f2 = f * cp - u1 * sp; val u2 = f * sp + u1 * cp; val c = cos(yaw); val s = sin(yaw); o[0] = f2 * c - l1 * s; o[1] = f2 * s + l1 * c; o[2] = u2
    }
    /** the body's frame at the middle of the rotor's mast on the ground line, column-major */
    fun frame(m: FloatArray) { val o = FloatArray(3); for (i in 0..2) { body(if (i == 0) 1f else 0f, if (i == 1) 1f else 0f, if (i == 2) 1f else 0f, o); m[i * 4] = o[0]; m[i * 4 + 1] = o[1]; m[i * 4 + 2] = o[2]; m[i * 4 + 3] = 0f }; m[12] = x - m[8] * 1.6f; m[13] = y - m[9] * 1.6f; m[14] = z - m[10] * 1.6f; m[15] = 1f }
    companion object {
        /** how many numbers state() has */ const val STATE = 16
        const val G = 9.81f; private const val DRAG = 0.00055f; private const val TAU = 6.2831855f
        /** 296 turns a minute */ const val OMEGA = 31f
        /** the lamp's pivot against the model's weight, which is 1.6 m over the wheels (tools/blender/jobs/helicopter.py SPOT) */
        const val LX = 3.72f; const val LY = -0.26f; const val LZ = 0.30f - 1.6f
        /** too much wind, or a fog it can't see through: it stays on the ground */
        fun canFly(windMs: Float, fog: Float, storm: Float) = windMs < 19f && fog < 0.75f && storm < 0.35f
    }
}
