// Seen through somebody's own eyes his head isn't drawn, and a body without one is open at the top: whoever looked over his shoulder, or down, saw into
// the collar. So the eye goes round the neck with the look, as far from it as the collar and the vest stand out, and never comes over the opening.
// And of anybody else's body nothing is drawn while the eye is inside it. Pure; world coordinates.
package com.blazebaal.venice.core

import kotlin.math.*

object NeckView {
    /** how far before the neck the eye is, looking level, and looking straight down */ const val LEVEL = 0.15f; const val DOWN = 0.30f
    fun reach(down: Float): Float { val k = (down / 0.8f).coerceIn(0f, 1f); return LEVEL + (DOWN - LEVEL) * k * k * (3f - 2f * k) }
    /** [eye] is moved (x, y) so that the neck [n] lies behind whoever looks towards [yaw], [down] rad below level */
    fun clear(eye: FloatArray, n: FloatArray, yaw: Float, down: Float, /** also not beside it (not with a gun up: the eye is on its sights) */ level: Boolean = true) {
        val c = cos(yaw); val s = sin(yaw); val dx = eye[0] - n[0]; val dy = eye[1] - n[1]; if (dx * dx + dy * dy > 0.36f) return          // (the eye is somewhere else: a cut, a scope)
        val on = dx * c + dy * s; val r = reach(down); if (on < r) { eye[0] += c * (r - on); eye[1] += s * (r - on) }
        // and not beside it either: the look runs away from the neck, or an open collar comes in at the edge of a wide picture
        if (!level) return; val side = -dx * s + dy * c; val keep = side.coerceIn(-0.05f, 0.05f); eye[0] += s * (side - keep); eye[1] -= c * (side - keep)
    }
    /** the same for the whole neck, from its foot [n] to the skull [top]: stooping it runs forward, up to the eye, and its skin is there however far the foot lies behind */
    fun clear(eye: FloatArray, n: FloatArray, top: FloatArray, yaw: Float, down: Float, level: Boolean = true) {
        clear(eye, n, yaw, down, level); if (top[0].isNaN()) return; val c = cos(yaw); val s = sin(yaw); val dx = eye[0] - top[0]; val dy = eye[1] - top[1]; if (dx * dx + dy * dy > 0.36f) return
        val on = dx * c + dy * s; val r = 0.10f + 0.10f * (down / 0.8f).coerceIn(0f, 1f); if (on < r) { eye[0] += c * (r - on); eye[1] += s * (r - on) }
    }
    /** the eye is in the head or the neck between [n] (the neck's foot) and [top] (his eyes), or in the chest under it */
    fun inside(eye: FloatArray, n: FloatArray, top: FloatArray): Boolean { if (n[0].isNaN() || top[0].isNaN()) return false; val ux = top[0] - n[0]; val uy = top[1] - n[1]; val uz = top[2] - n[2]; val px = eye[0] - n[0]; val py = eye[1] - n[1]; val pz = eye[2] - n[2]
        val k = ((px * ux + py * uy + pz * uz) / max(1e-4f, ux * ux + uy * uy + uz * uz)).coerceIn(-1.6f, 1.2f); val r = if (k < 0f) 0.21f else 0.19f; val dx = px - ux * k; val dy = py - uy * k; val dz = pz - uz * k; return dx * dx + dy * dy + dz * dz < r * r }
}
