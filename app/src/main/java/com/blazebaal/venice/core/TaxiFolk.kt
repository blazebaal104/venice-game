// A taxi's passengers as people (core/BodyPose): where core/TaxiShift has somebody walk, wait, bend under the canvas and sit down becomes an Act. On the
// quay the Act is in the world, aboard it is in the boat's own frame, so that they ride its waves. Pure logic: render/Passengers draws it, baker/BodyScenes checks it.
package com.blazebaal.venice.core

import kotlin.math.*

class TaxiFolk(val m: TaxiShift.Member) {
    val act = Act(); private val l = grip(); private val r = grip(); private var clock = m.seat * 3.7f; private var stoop = 0f; private var over = 0f
    /** they have their back to the bench: only now do they sit down */ private var turned = false; private var side = Float.NaN; private var seated = false; private var stood = 0f; private var face = 0f
    /** the Act is in the boat's frame */ var aboard = false; private set
    /** the bag, the camera: where they hang (the Act's frame) and which way */ val held = FloatArray(4); var holds = false; private set
    private fun grip() = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.018f, Grip.Kind.WRAP)
    /** the ground aboard, by where the foot is: the side deck, the cockpit, the cabin's sole; ashore: the quay */
    private val deck: (Float, Float) -> Float = { x, y -> if (abs(y) > TaxiShift.HALF_BEAM + 0.05f || abs(x) > 4.6f) TaxiShift.QUAY else if (x < TaxiShift.CABIN_DOOR_X) TaxiShift.SOLE else if (abs(y) > 0.62f) TaxiShift.DECK else TaxiShift.COCKPIT_Z }
    private var bx = 0f; private var by = 0f; private var bc = 1f; private var bs = 0f; private var bh = 0f
    /** the same from the quay: a foot already over the boat goes down onto its deck */
    private val shore: (Float, Float) -> Float = { x, y -> val dx = x - bx; val dy = y - by; deck(dx * bc + dy * bs, -dx * bs + dy * bc) }
    /** what of the way over the head is known: the canvas over the cockpit, the cabin's ceiling (over the water); 0: the sky */
    private fun roof() = if (!m.aboard) 0f else if (m.localX < TaxiShift.CABIN_DOOR_X) CEILING else if (m.localX < TaxiShift.BOARD_X - 0.12f) CANVAS else 0f
    /** the head of [body] as it was last posed, against the roof: they stoop as far as they must */
    fun room(body: BodyPose?, dt: Float) { val top = roof(); turned = body == null || abs(BodyMath.wrap(body.yaw - BodyMath.wrap(m.yaw - bh))) < 0.35f; if (body == null || top == 0f) { over = max(0f, over - dt * 0.8f); return }; val h = body.tallness; val z = body.z + h * (body.eye[2] + 0.13f); val e = z - top; over = (over + (if (e > 0f) min(1.6f * dt, e * 6f * dt) else if (e < -0.08f) -0.25f * dt else 0f)).coerceIn(0f, 0.6f) }

    /** @return true when the frame changes just now: the body goes on from where it is (BodyPose.reframe) */
    fun step(dt: Float, boatX: Float, boatY: Float, boatH: Float): Boolean {
        clock += dt; val was = aboard; aboard = m.aboard; val a = act; val h = m.look.height * m.scale; bx = boatX; bh = boatH; by = boatY; bc = cos(boatH); bs = sin(boatH)
        val wants = m.anim == TaxiShift.Anim.SIT; if (!wants) seated = false else if (turned && (abs(side) < AISLE + 0.02f || side.isNaN())) seated = true; val sit = wants && seated
        if (aboard) { val c = cos(boatH); val s = sin(boatH); val dx = m.x - boatX; val dy = m.y - boatY; a.x = dx * c + dy * s; a.y = -dx * s + dy * c; a.yaw = BodyMath.wrap(m.yaw - boatH)
            // in the cabin they walk down the middle, turn there with their back to the bench, and only then sit down on it
            val want = if (a.x < TaxiShift.CABIN_DOOR_X && !sit) a.y.coerceIn(-AISLE, AISLE) else a.y; if (side.isNaN() || a.x > TaxiShift.CABIN_DOOR_X) side = want else side += (want - side).coerceIn(-dt * 0.8f, dt * 0.8f); a.y = side
            // (one thing at a time: they come to a stand, then turn step by step)
            if (wants && !sit) { stood += dt; if (stood > 0.35f) face = BodyMath.wrap(face + BodyMath.wrap(a.yaw - face).coerceIn(-1.7f * dt, 1.7f * dt)); a.yaw = face } else { stood = 0f; face = a.yaw } } else { a.x = m.x; a.y = m.y; a.yaw = m.yaw; side = Float.NaN }
        stoop += ((m.crouch + (if (sit) 0f else over)).coerceIn(0f, 1.2f) - stoop) * (1f - exp(-dt * 6f))
        a.left = null; a.right = null; a.twist = 0f; a.side = 0f; holds = false; a.reach = 0.4f; a.clip = null; a.clipBack = 0f; a.clipLegs = 0f
        if (sit) { a.body = Act.Body.SIT; a.z = m.z; a.seat = m.z - TaxiShift.SOLE; a.ground = null; a.stance = 0.26f; a.bend = 0.05f + 0.5f * over; a.lean = 0f; a.lookYaw = sin(clock * 0.35f) * 0.45f; a.lookPitch = 0.05f
            if (m.spec.carry == TaxiTalk.Carry.BAG) hang(a, h, 0.24f, 0.18f, a.z + 0.17f) }
        else { a.body = Act.Body.STAND; a.z = if (wants) TaxiShift.SOLE else m.z; a.ground = if (aboard) deck else shore; a.stance = 0.24f; a.soft = aboard; a.bend = 0.62f * stoop.coerceIn(0f, 1f); a.lean = 0f; a.lookPitch = 0.35f * stoop.coerceIn(0f, 1f); a.lookYaw = if (m.anim == TaxiShift.Anim.WALK) 0f else sin(clock * 0.5f) * 0.4f
            when {
                m.spec.carry == TaxiTalk.Carry.STROLLER || m.spec.carry == TaxiTalk.Carry.CART -> { val f = 0.37f + PUSH * m.crouch; a.lean = 0.06f; for (i in 0..1) { val s = if (i == 0) 1f else -1f; put(if (i == 0) l else r, a, f, s * 0.15f, 1.0f, 0f, -s, 0f, -0.35f, 0f, 0.94f) }; a.left = l; a.right = r }
                m.anim == TaxiShift.Anim.PHOTO -> { val z = 1.53f * h; for (i in 0..1) { val s = if (i == 0) 1f else -1f; put(if (i == 0) l else r, a, 0.27f, s * 0.065f, z, 0f, 0f, 1f, 0.1f, s, 0f) }; a.left = l; a.right = r; held[0] = a.x + 0.27f * cos(a.yaw); held[1] = a.y + 0.27f * sin(a.yaw); held[2] = a.z + z; held[3] = a.yaw; holds = true; a.lookPitch = -0.05f }
                m.spec.carry == TaxiTalk.Carry.BAG -> hang(a, h, 0.02f, 0.27f, a.z + 0.80f * h - 0.25f * stoop) } }
        return was != aboard
    }
    /** the bag in the left hand, by its handle */
    private fun hang(a: Act, h: Float, f: Float, s: Float, z: Float) { put(l, a, f, s, z - a.z, 1f, 0f, 0f, 0f, 1f, 0.15f); a.left = l; held[0] = l.p[0]; held[1] = l.p[1]; held[2] = l.p[2]; held[3] = a.yaw + PI.toFloat() / 2f; holds = true }
    private fun put(g: Grip, a: Act, f: Float, s: Float, z: Float, af: Float, al: Float, au: Float, bf: Float, bl: Float, bu: Float) { val c = cos(a.yaw); val n = sin(a.yaw); g.p[0] = a.x + c * f - n * s; g.p[1] = a.y + n * f + c * s; g.p[2] = a.z + z
        g.axis[0] = c * af - n * al; g.axis[1] = n * af + c * al; g.axis[2] = au; g.back[0] = c * bf - n * bl; g.back[1] = n * bf + c * bl; g.back[2] = bu; for (o in arrayOf(g.axis, g.back)) { val q = 1f / max(1e-4f, sqrt(o[0] * o[0] + o[1] * o[1] + o[2] * o[2])); for (i in 0..2) o[i] *= q } }
    companion object { /** the cabin's ceiling, the canvas over the cockpit, their undersides over the water */ const val CEILING = 1.58f; const val CANVAS = 1.80f; /** how far from the middle they walk in the cabin (m) */ const val AISLE = 0.22f
        /** how much further ahead the pram or the cart goes for somebody who stoops (m) */ const val PUSH = 0.24f }
}
