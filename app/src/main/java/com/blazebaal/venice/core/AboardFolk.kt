// The people of a boat of the traffic, in the boat's own frame: who steers and with what (the wheel, the throttle, the horn, a tiller, an oar), who sits where
// (core/BoatLayout), and how they take the waves. Everything is an Act in the hull's frame, so whatever the hull does they do it too. Pure: render/NearFolk draws
// them, baker/LayoutTests checks every seat of every boat.
package com.blazebaal.venice.core

import kotlin.math.*

/** what is steered with on this very boat: the hull's wheel, a console's, an outboard's tiller, a rudder's */
class HelmRig(val v: BoatCatalog.Variant, val l: BoatLayout) {
    val motors = v.parts.filter { it.name.startsWith("ob_") }; private val console = v.parts.firstOrNull { it.name == "console" }; val hp1 = if (motors.isEmpty()) 0f else motors[0].name.split('_')[1].toFloat()
    /** no motor on this one */ val rowed = v.base == "gondola" || l.oar || v.hp <= 0f && motors.isEmpty()
    /** a tiller on the engine: up to 60 hp where there is no wheel */ val byHand = l.wheel == null && console == null && l.tiller == null && motors.isNotEmpty() && hp1 <= 60f
    /** x, y, z, radius, tilt; null: none */ val wheel: FloatArray? = when { console != null -> floatArrayOf(console.x - 0.355f, console.y - 0.05f, console.z + 0.79f, 0.171f, 0.5f); l.wheel != null -> l.wheel; else -> null }
    val ownWheel = console == null && l.wheelOwn
    val spot: BoatLayout.Spot = if (rowed && l.row != null) BoatLayout.Spot(true, l.row[0], l.row[1], l.row[2], l.row[2], 0f, "stand") else if (console != null) BoatLayout.Spot(false, console.x - 0.82f, console.y - 0.05f, console.z + 0.78f, console.z + 0.37f, 0f, "chair") else l.helm
    val lever: FloatArray? = if (console != null) floatArrayOf(console.x - 0.13f, console.y - 0.26f, console.z + 1.06f) else l.lever; val horn: FloatArray? = if (console != null) floatArrayOf(console.x - 0.20f, console.y + 0.20f, console.z + 0.90f) else l.horn
    /** the wheel as the hands want it */ val hold = wheel?.let { w -> val c = cos(w[4]); val s = sin(w[4]); HelmHands.Wheel(floatArrayOf(w[0], w[1], w[2]), floatArrayOf(s * w[3], 0f, c * w[3]), floatArrayOf(0f, w[3], 0f), floatArrayOf(-c, 0f, s)) }
    private val grip = FloatArray(3); private val root = FloatArray(3); private val knob = FloatArray(3)
    /** where the tiller's grip and root are at [steer] (-1..1, + to port) */
    fun tiller(steer: Float): Pair<FloatArray, FloatArray>? {
        val t = l.tiller; if (t != null) { val a = -steer * 0.55f; val dx = t[0] - t[3]; val dy = t[1] - t[4]; grip[0] = t[3] + dx * cos(a) - dy * sin(a); grip[1] = t[4] + dx * sin(a) + dy * cos(a); grip[2] = t[2]; root[0] = t[3]; root[1] = t[4]; root[2] = t[5]; return grip to root }
        if (!byHand) return null; val m = motors[0]; val g = Outboard.tiller(hp1); val a = -steer * Outboard.STEER; val c = cos(a); val s = sin(a); val x0 = Outboard.SWIVEL; val dx = g[0] - x0
        grip[0] = m.x + x0 + dx * c - g[1] * s; grip[1] = m.y + dx * s + g[1] * c; grip[2] = m.z + g[2]; root[0] = m.x + x0; root[1] = m.y; root[2] = m.z + g[2] - 0.05f; return grip to root }
    /** the throttle's knob at [k] -1..1 */ fun knob(k: Float): FloatArray? { val q = lever ?: return null; val a = k * 0.7f; knob[0] = q[0] + 0.09f * sin(a); knob[1] = q[1]; knob[2] = q[2] - 0.09f * (1f - cos(a)); return knob }
}

class AboardFolk(val v: BoatCatalog.Variant, val l: BoatLayout) {
    /** how the boat is now: steering -1..1 (+ to port), throttle -1..1, the roll (+ port up) and pitch (+ bow up) of its frame, rad, how hard the waves are 0..1, the horn sounding */
    class Now { var steer = 0f; var throttle = 0f; var roll = 0f; var pitch = 0f; var rough = 0f; var horn = false; /** m/s */ var speed = 0f }
    val rig = HelmRig(v, l); val hands = HelmHands(); private var was = 0f; private var work = 0f; private val at = FloatArray(3); private var bal = 0f; private var balP = 0f
    private val roof: ((Float, Float) -> Float)? = l.low.takeIf { it < 50f }?.let { z -> { _, _ -> z } }
    val count get() = 1 + l.seats.size
    fun spot(i: Int) = if (i == 0) rig.spot else l.seats[i - 1]
    /** the driver's Act; [h] how tall they are against the common body, [look] where they look by themselves */
    fun driver(n: Now, dt: Float, t: Float, h: Float = 1f): Act {
        val s = rig.spot; if (rig.rowed) return row(n, dt, t, s); val g = hands; val w = rig.hold; val tl = rig.tiller(n.steer); g.standing = s.stand; at[0] = s.x; at[1] = s.y; at[2] = s.z
        if (abs(n.throttle - was) > 0.04f) { was += (n.throttle - was) * min(1f, dt * 3f); work = 1.2f } else work = max(0f, work - dt)
        g.lever = if (w != null) rig.knob(n.throttle) else null; g.onLever += ((if (work > 0f && abs(n.steer) < 0.55f) 1f else 0f) - g.onLever) * min(1f, dt * 6f); g.horn = if (w != null) rig.horn else null; g.honk = if (n.horn) 1f else 0f; g.brace += (n.rough - g.brace) * min(1f, dt * 3f)
        g.lookYaw = (n.steer * 0.55f + 0.28f * sin(t * 0.31f) * (1f - abs(n.steer))).coerceIn(-0.9f, 0.9f); g.lookPitch = 0.05f; g.compose(dt, h, at, s.floor, w, tl?.first, tl?.second, n.steer * 2.0f)
        val a = g.act; if (w == null && tl == null && !l.oar) { a.clip = Mocap.clip(if (s.stand) "idle" else "f_sit"); a.clipT = t; a.clipBack = 0.7f } else { a.clip = null; a.clipBack = 0f }; a.yaw += s.yaw; a.roof = roof; balance(a, n, dt, s.stand, s.yaw); return a }
    // ---- the oar, as the ferry's rower uses his (core/FerryRower): both hands over the loom, the push from the back foot, the blade back through the air
    /** its held end and which way it points (unit), in the boat's frame; how deep the blade is (0..1) */ val oarP = FloatArray(3); val oarD = FloatArray(3); var depth = 0f; private set; val rows get() = rig.rowed
    private val gl = Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.022f); private val gr = Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.024f); private val pull = Act(); private var ph = 0f
    private fun row(n: Now, dt: Float, t: Float, s: BoatLayout.Spot): Act { val a = pull; val go = abs(n.speed) > 0.25f; if (go) ph = (ph + dt / 1.9f) % 1f else ph += (0.75f - ph) * min(1f, dt * 2f); fun sm(x: Float): Float { val k = x.coerceIn(0f, 1f); return k * k * (3f - 2f * k) }
        val push = ph < 0.46f; val e = if (push) sm(ph / 0.46f) else 1f - sm((ph - 0.46f) / 0.54f); depth = if (!go) 0f else if (push) sm(ph / 0.06f) * (1f - sm((ph - 0.40f) / 0.06f)) else 0f
        val floor = s.floor; val q = l.row; val px = q?.get(3) ?: (s.x + 0.18f); val py = q?.get(4) ?: (s.y - 0.60f); val pz = q?.get(5) ?: (floor + 0.40f); val az = (-104f - 26f * e - 5f * n.steer) * PI.toFloat() / 180f; val out = FerryRower.OAR - FerryRower.AT_PIVOT; val tip = (0.13f + 0.09f * sin(PI.toFloat() * e)) * (1f - depth) - 0.32f * depth
        val dz = ((tip - pz) / out).coerceIn(-0.8f, 0.5f); val h = sqrt(1f - dz * dz); oarD[0] = cos(az) * h; oarD[1] = sin(az) * h; oarD[2] = dz; oarP[0] = px - oarD[0] * FerryRower.AT_PIVOT; oarP[1] = py - oarD[1] * FerryRower.AT_PIVOT; oarP[2] = pz - dz * FerryRower.AT_PIVOT + 0.028f
        for (i in 0..2) { gl.p[i] = oarP[i] + oarD[i] * FerryRower.HAND_L; gr.p[i] = oarP[i] + oarD[i] * FerryRower.HAND_R; gl.axis[i] = oarD[i]; gr.axis[i] = -oarD[i] }
        val bx = -0.62f; val bz = 0.78f; val dot = bx * oarD[0] + bz * oarD[2]; val x = bx - oarD[0] * dot; val y = -oarD[1] * dot; val z = bz - oarD[2] * dot; val ln = sqrt(x * x + y * y + z * z); gl.back[0] = x / ln; gl.back[1] = y / ln; gl.back[2] = z / ln; gl.back.copyInto(gr.back)
        a.body = Act.Body.STAND; a.x = s.x; a.y = s.y; a.z = floor; a.yaw = 0f; a.left = gl; a.right = gr; a.stride = 0.42f; a.stance = 0.30f; a.lean = 0.02f + 0.28f * e; a.bend = 0.05f + 0.09f * depth * (1f - 0.4f * e); a.twist = -0.18f - 0.32f * e; a.side = -0.05f * depth - 0.05f * n.steer; a.lookYaw = -a.twist * 0.5f + 0.35f * sin(t * 0.23f) + n.steer * 0.3f; a.lookPitch = 0.08f; a.clip = null; val sd = a.side; balance(a, n, dt, true, 0f); a.side += sd; return a }
    /** who sits (or stands) at place [i] >= 1 */
    fun other(i: Int, a: Act, n: Now, dt: Float, t: Float) { val s = spot(i); a.body = if (s.stand) Act.Body.STAND else Act.Body.SIT; a.x = s.x; a.y = s.y; a.z = s.z; a.seat = (s.z - s.floor).coerceIn(0.2f, 0.7f); a.yaw = s.yaw; a.stance = if (s.stand) 0.34f else 0.26f; a.bend = 0.05f; a.left = null; a.right = null
        a.clip = Mocap.clip(if (s.stand) "idle" else "f_sit"); a.clipT = t + i * 1.7f; a.clipLegs = 0f; a.clipBack = if (roof == null) 0.85f else 0.45f; a.clipHead = 0.35f; a.lookYaw = 0.55f * sin(t * 0.27f + i * 2.1f); a.lookPitch = 0f; a.roof = roof; balance(a, n, dt, s.stand, s.yaw) }
    /** they keep themselves upright while the boat goes over: a part of its roll and pitch given back from the hips up, never the feet or the seat */
    private fun balance(a: Act, n: Now, dt: Float, stand: Boolean, yaw: Float) { val k = min(1f, dt * 5f); bal += (n.roll - bal) * k; balP += (n.pitch - balP) * k; val c = cos(yaw); val s = sin(yaw); val r = (if (stand) 0.65f else 0.45f)
        a.side = ((bal * c + balP * s) * -r).coerceIn(-0.22f, 0.22f); a.lean += ((balP * c - bal * s) * r).coerceIn(-0.05f, 0.22f) }
}
