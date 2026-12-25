// An outboard as a thing that moves: it swings about its steering axis and lifts about the tilt tube at the top of its bracket, by the trim (a few degrees, under
// way) and by the power tilt (all the way up). Where its propeller is then, how deep under this water, and what that does: it bites, sucks air, or spins in the
// open. The same numbers for the boat you drive, the traffic, the moored boats and the other players' (render draws with [matrix], core/Boat pushes with [Bite]).
package com.blazebaal.venice.core

import kotlin.math.*

object Outboard {
    /** how far it steers each way (rad) */ const val STEER = 0.55f
    /** the catalogue's motors (parts ob_<hp>, origin at the top of the transom): the steering axis and the tilt tube, x and z */ const val SWIVEL = -0.10f; const val TUBE_X = -0.03f; const val TUBE_Z = 0.02f
    /** the leg's angle (rad, 0 straight down) for a trim of 0..1 and a tilt of 0..1 */
    fun angle(trim: Float, tilt: Float = 0f) = -0.05f + trim.coerceIn(0f, 1f) * 0.40f + tilt.coerceIn(0f, 1f) * 0.80f
    /** how much bigger or smaller than the 200 hp one (tools/procedural/classic.outboard) */ fun size(hp: Float) = 0.55f + 0.45f * min(1f, ln(hp / 2.5f + 1f) / ln(81f))
    /** the tiller's grip in the part's frame */ fun tiller(hp: Float): FloatArray { val s = size(hp); return floatArrayOf(0.05f - 0.22f * s + 0.52f * s, 0.065f, 0.19f) }
    /** the propeller's middle in the part's frame, leg straight down; the blades' radius */
    fun hub(hp: Float): FloatArray { if (hp == 115f) return floatArrayOf(-0.73f, 0f, -0.69f); val s = size(hp); val cx = -0.22f * s - 0.30f * s + 0.05f; return floatArrayOf(cx + 0.08f - 0.2f * s, 0f, -(0.45f + 0.35f * s) - 0.08f * s) }
    /** the 115 is modelled with a shorter leg than its size: it hangs that much lower on the transom */ fun drop(hp: Float) = if (hp == 115f) -0.17f else 0f
    fun radius(hp: Float) = if (hp == 115f) 0.15f else 0.125f * size(hp)
    /** the motor's own frame in the part's place: steered by [yaw] (rad, + anticlockwise from above), lifted by [a] */
    fun matrix(yaw: Float, a: Float, o: FloatArray, tx: Float = TUBE_X, tz: Float = TUBE_Z, sx: Float = SWIVEL) {
        val c = cos(a); val s = sin(a); val cy = cos(yaw); val sy = sin(yaw)
        // steer about (sx, 0), then lift about the tube, which stays with the boat: x' = c x + s z, z' = -s x + c z
        val ax = sx - sx * cy; val ay = -sx * sy
        o.fill(0f); o[15] = 1f; o[0] = c * cy; o[1] = sy; o[2] = -s * cy; o[4] = -c * sy; o[5] = cy; o[6] = s * sy; o[8] = s; o[10] = c
        o[12] = tx + c * (ax - tx) - s * tz; o[13] = ay; o[14] = tz - s * (ax - tx) - c * tz }
    /** the hub of a motor of [hp] at part place (x, y, z) lifted by [a] steered by [yaw], in the boat's frame */
    fun hubAt(hp: Float, x: Float, y: Float, z: Float, yaw: Float, a: Float, o: FloatArray) { val h = hub(hp); matrix(yaw, a, tmp.get()!!); val m = tmp.get()!!; o[0] = x + m[0] * h[0] + m[8] * h[2] + m[12]; o[1] = y + m[1] * h[0] + m[13]; o[2] = z + m[2] * h[0] + m[10] * h[2] + m[14] }
    /** the trim and the tilt as one number for the others in the room: 0..1 the trim, on to 2 the tilt */ fun packed(trim: Float, tilt: Float) = if (tilt > 0f) 1f + tilt.coerceIn(0f, 1f) else trim.coerceIn(0f, 1f)
    fun unpack(q: Float) = angle(q, q - 1f)
    fun packedOf(leg: Float) = if (leg <= angle(1f)) ((leg + 0.05f) / 0.40f).coerceIn(0f, 1f) else 1f + ((leg - angle(1f)) / 0.80f).coerceIn(0f, 1f)
    private val tmp = object : ThreadLocal<FloatArray>() { override fun initialValue() = FloatArray(16) }
    /** 0 it bites .. 1 it turns in the open: [cover] m of water over the blades' tips, [r] the blades' radius. From a little under the surface it draws air */
    fun air(cover: Float, r: Float) = ((0.02f - cover) / (2f * r + 0.04f)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
}
