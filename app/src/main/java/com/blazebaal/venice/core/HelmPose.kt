// Whoever sits at a boat's wheel or tiller - you, your friends' characters, a suspect - as an Act for the same body everybody else has (core/BodyPose): the hands
// close on the rim at ten and two and go round with it, let go for the key, the start button or a switch and come back, go up beside the head at an arrest. Pure
// logic in the boat's frame: render/Driver draws it, baker/BodyScenes checks it on every helm.
package com.blazebaal.venice.core

import kotlin.math.*

class HelmPose(val body: BodyPose) : HelmHands() {
    fun update(dt: Float, h: Float, seat: FloatArray, floor: Float, wheel: Wheel?, tiller: FloatArray?, root: FloatArray?, turn: Float, upF: Float = 0f, upL: Float = 0f) { compose(dt, h, seat, floor, wheel, tiller, root, turn); body.update(act, dt, h, upF, upL) }
    companion object { fun wheelOf(h: Helms.Helm) = HelmHands.wheelOf(h); val STARTER get() = HelmHands.STARTER; val TAXI get() = HelmHands.TAXI; val TAXI_SEAT get() = HelmHands.TAXI_SEAT; val AT get() = HelmHands.AT }
}

/** the Act of whoever steers, without a body: what the traffic's drivers use (core/AboardFolk) */
open class HelmHands {
    /** a wheel as it stands in the boat: its middle, its own up and its left to the rim (m), its axis towards the driver (unit) */
    class Wheel(val c: FloatArray, val up: FloatArray, val left: FloatArray, val out: FloatArray)
    val act = Act()
    private fun grip(k: Grip.Kind, r: Float, slips: Boolean = true) = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), r, k, slips)
    private val rim = Array(2) { grip(Grip.Kind.WRAP, 0.014f) }; private val till = grip(Grip.Kind.WRAP, 0.017f); private val key = Array(2) { grip(Grip.Kind.PINCH, 0.007f, false) }; private val high = Array(2) { grip(Grip.Kind.FLAT, 0.02f, false) }
    private val f = FloatArray(3); private val b = FloatArray(3); private val a = FloatArray(3); private var clock = 0f
    /** the hand [s] (0 left) goes to a small thing at [tip] whose face looks along [face], turned by [roll]; false: it is on the wheel. Set before [update] */
    var toS = -1; val tip = FloatArray(3); val face = FloatArray(3); var roll = 0f; var reach = 0.28f
    /** crouched behind the wheel, both hands up (0..1); where the eyes go (rad, pitch + = down) */
    var duck = 0f; var handsUp = 0f; var lookYaw = 0f; var lookPitch = 0f

    private var lastW = 0f; private var back = 0f
    /** the engine's start (core/Helms): the hand goes there while [Helms.Goal.w] grows and comes back once it falls */
    fun works(g: Helms.Goal?, hand: Int) { val w = g?.w ?: 0f; if (g != null && w > 0.02f && (w >= lastW - 1e-4f || w > 0.97f)) { toS = hand; for (i in 0..2) { tip[i] = g.tip[i]; face[i] = g.face[i] }; roll = g.roll } else toS = -1; lastW = w }
    private fun unit(v: FloatArray) { val l = max(1e-5f, sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])); for (i in 0..2) v[i] /= l }
    private fun cross(x: FloatArray, y: FloatArray, o: FloatArray) { val p = x[1] * y[2] - x[2] * y[1]; val q = x[2] * y[0] - x[0] * y[2]; val r = x[0] * y[1] - x[1] * y[0]; o[0] = p; o[1] = q; o[2] = r }

    /** [seat]: its top's middle; [floor]: under the feet; [wheel] or the [tiller] (its grip, its root); [turn] of the wheel (rad, + anticlockwise as the driver sees it); [h] the person's scale */
    /** on their feet at it ([seat] is then where they stand, its z the floor); the throttle's knob and how much the right hand is on it (0..1); the horn's button, pressed; the knees ready for the waves (0..1) */
    var standing = false; var lever: FloatArray? = null; var onLever = 0f; var horn: FloatArray? = null; var honk = 0f; var brace = 0f; private val knob = grip(Grip.Kind.PINCH, 0.018f, false); private var leverOn = false
    fun compose(dt: Float, h: Float, seat: FloatArray, floor: Float, wheel: Wheel?, tiller: FloatArray?, root: FloatArray?, turn: Float) {
        clock += dt; val c = act; c.body = if (standing) Act.Body.STAND else Act.Body.SIT; c.x = seat[0]; c.y = seat[1]; c.z = seat[2]; c.seat = (seat[2] - floor).coerceIn(0.2f, 0.95f); c.yaw = 0f; c.stance = 0.36f; c.reach = reach
        c.bend = 0.14f + 0.62f * duck; c.lean = 0.10f; c.side = 0f; c.twist = (turn * 0.05f).coerceIn(-0.08f, 0.08f); c.lookYaw = lookYaw; c.lookPitch = -lookPitch - 0.35f * duck; c.left = null; c.right = null
        // steered from behind: sitting half turned to it, and all the way round for the cord or the button on the engine
        val sh = if (standing) 0.88f * h else 0f          // (the shoulders are that much higher over what they are on)
        if (standing) { c.stance = 0.34f + 0.10f * brace; c.bend = 0.05f + 0.10f * brace + 0.62f * duck; c.lean = 0.04f }
        if (honk > 0.5f && horn != null) { toS = 0; for (i in 0..2) tip[i] = horn!![i]; face[0] = -0.8f; face[1] = 0f; face[2] = 0.6f; roll = 0f } else if (horn != null && toS == 0 && lastW <= 0f) toS = -1
        back += ((if (tiller == null || handsUp > 0.4f) 0f else if (toS == 1 && tip[0] < seat[0]) 1f else 0.38f) - back) * (1f - exp(-dt * 6f)); if (back > 0.01f) { c.yaw = -0.75f * back; c.twist -= 0.85f * back; c.lookYaw += -c.yaw - c.twist * 0.6f; c.side = -0.10f * back }
        if (handsUp > 0.4f) for (s in 0..1) { val g = high[s]; val sd = if (s == 0) 1f else -1f
            g.p[0] = seat[0] + 0.14f; g.p[1] = seat[1] + sd * 0.36f * h; g.p[2] = seat[2] + 0.86f * h; g.axis[0] = 0f; g.axis[1] = -sd; g.axis[2] = 0f; g.back[0] = -1f; g.back[1] = 0f; g.back[2] = 0f; if (s == 0) c.left = g else c.right = g }
        else {
            if (wheel != null) for (s in 0..1) { val g = rim[s]; val sd = if (s == 0) 1f else -1f
                // ten and two; a hand goes round with the wheel as far as an arm does, then the rim runs through it
                val an = sd * (AT + sd * turn).coerceIn(0.35f, 1.95f); val cs = cos(an); val sn = sin(an)
                for (i in 0..2) { g.p[i] = wheel.c[i] + wheel.up[i] * cs + wheel.left[i] * sn; g.axis[i] = (wheel.up[i] * sn - wheel.left[i] * cs) * sd }; unit(g.axis)
                // the palm from outside and from behind, the knuckles over the rim
                for (i in 0..2) f[i] = wheel.up[i] * cs + wheel.left[i] * sn; unit(f); for (i in 0..2) g.back[i] = f[i] * 0.75f + wheel.out[i] * 0.65f; unit(g.back)
                if (s == 0) c.left = g else c.right = g }
            // the throttle: the right hand goes over to it, works it, comes back to the rim
            lever?.let { k -> leverOn = onLever > (if (leverOn) 0.35f else 0.65f); if (leverOn) { c.twist -= 0.20f; c.lean += 0.07f; c.bend += 0.06f; c.side -= 0.04f; val g = knob; for (i in 0..2) g.p[i] = k[i]; g.axis[0] = 0f; g.axis[1] = 1f; g.axis[2] = 0f; g.back[0] = -0.25f; g.back[1] = 0f; g.back[2] = 0.97f; c.right = g } }
            if (tiller != null) { val g = till; for (i in 0..2) { g.p[i] = tiller[i]; g.axis[i] = if (root != null) tiller[i] - root[i] else if (i == 0) 1f else 0f }; unit(g.axis)
                // over the top of it, from the driver's side
                f[0] = 0f; f[1] = -1f; f[2] = 0.35f; val d = f[0] * g.axis[0] + f[1] * g.axis[1] + f[2] * g.axis[2]; for (i in 0..2) g.back[i] = f[i] - g.axis[i] * d; unit(g.back); c.right = g }
            if (toS >= 0) { val s = toS.coerceIn(0, 1); val g = key[s]; val sd = if (s == 0) 1f else -1f
                // the fingers come at it from the shoulder, more or less square to its face
                f[0] = tip[0] - seat[0]; f[1] = tip[1] - seat[1] - sd * 0.18f * h; f[2] = tip[2] - seat[2] - 0.50f * h - sh; unit(f); for (i in 0..2) f[i] = f[i] * 0.8f - face[i] * 0.7f; unit(f)
                b[0] = -0.2f; b[1] = sd * 0.75f; b[2] = 0.65f; var d = b[0] * f[0] + b[1] * f[1] + b[2] * f[2]; for (i in 0..2) b[i] -= f[i] * d; unit(b)
                cross(f, b, a); val cr = cos(roll); val sr = sin(roll); for (i in 0..2) g.back[i] = b[i] * cr + a[i] * sr; unit(g.back)
                if (s == 0) cross(f, g.back, g.axis) else cross(g.back, f, g.axis); for (i in 0..2) g.p[i] = tip[i] + face[i] * 0.012f; if (s == 0) c.left = g else c.right = g }
        }
    }
    companion object {
        /** out of a helm's numbers (core/Helms) */
        fun wheelOf(h: Helms.Helm): Wheel? = h.wheel?.let { w -> Wheel(floatArrayOf(w[0], w[1], w[2]), floatArrayOf(h.up[0] * w[3], 0f, h.up[1] * w[3]), floatArrayOf(0f, w[3], 0f), floatArrayOf(h.toward[0], 0f, h.toward[1])) }
        /** the first boat's (its file's units, stretched with the hull) and the taxi's, in boat metres, like their seats */
        val STARTER by lazy {
            val r = 0.170f; val o = floatArrayOf(-0.5300f * Boat.KX, 0f, 0.8480f); val l = sqrt(o[0] * o[0] + o[2] * o[2]); Wheel(floatArrayOf((1.8010f * Boat.KX - Boat.MESH_CX) * Boat.SCALE, 0f, 0.9785f * Boat.SCALE), floatArrayOf(0.8480f * r * Boat.KX * Boat.SCALE, 0f, 0.5300f * r * Boat.SCALE), floatArrayOf(0f, r * Boat.KY * Boat.SCALE, 0f), floatArrayOf(o[0] / l, 0f, o[2] / l)) }
        val TAXI by lazy { Wheel(floatArrayOf(1.40f, -0.48f, 1.0f), floatArrayOf(0.848f * 0.20f, 0f, 0.53f * 0.20f), floatArrayOf(0f, 0.20f, 0f), floatArrayOf(-0.53f, 0f, 0.848f)) }
        val TAXI_SEAT = floatArrayOf(1.0f, -0.48f, 0.87f)
        /** where the hands hold the rim, from its top (rad) */ val AT = Math.toRadians(58.0).toFloat() }
}
