// The patrol's rifle: nobody's in particular, a short carbine with a rail. Built here, not a model from outside. Origin where the hand
// holds the grip, x along the barrel, y to the left, z up, metres (like jobs/gun/pistol.mesh). Pure.
package com.blazebaal.venice.core

import kotlin.math.*

object Guns {
    const val MUZZLE_X = 0.47f; const val BORE_Z = 0.083f; /** where the other hand is */ const val FORE_X = 0.225f; const val FORE_Z = 0.052f; /** the middle of the sight */ const val SIGHT_Z = 0.158f; /** without a scope: the top of the post, in the notch */ const val IRON_Z = 0.1355f; /** the pistol's: the tops of its post and its notch over the grip */ const val PISTOL_Z = 0.0718f; /** and how far before the eye it is held */ const val PISTOL_X = 0.44f
    private fun rod(m: MeshBuilder, x0: Float, x1: Float, z: Float, r0: Float, r1: Float, n: Int = 12) { for (i in 0 until n) { val a = i * 2f * PI.toFloat() / n; val b = (i + 1) * 2f * PI.toFloat() / n; val ca = cos(a); val sa = sin(a); val cb = cos(b); val sb = sin(b)
        m.cv(x0, ca * r0, z + sa * r0, 0f, ca, sa); m.cv(x1, ca * r1, z + sa * r1, 0f, ca, sa); m.cv(x1, cb * r1, z + sb * r1, 0f, cb, sb); m.cv(x0, ca * r0, z + sa * r0, 0f, ca, sa); m.cv(x1, cb * r1, z + sb * r1, 0f, cb, sb); m.cv(x0, cb * r0, z + sb * r0, 0f, cb, sb)
        m.cv(x1, 0f, z, 1f, 0f, 0f); m.cv(x1, cb * r1, z + sb * r1, 1f, 0f, 0f); m.cv(x1, ca * r1, z + sa * r1, 1f, 0f, 0f); m.cv(x0, 0f, z, -1f, 0f, 0f); m.cv(x0, ca * r0, z + sa * r0, -1f, 0f, 0f); m.cv(x0, cb * r0, z + sb * r0, -1f, 0f, 0f) } }
    /** a block leaning in the plane of the barrel: from (x0, z0) to (x1, z1), [w] half its width, [t] half its thickness */
    private fun slab(m: MeshBuilder, x0: Float, z0: Float, x1: Float, z1: Float, w: Float, t0: Float, t1: Float) { val l = max(1e-4f, sqrt((x1 - x0) * (x1 - x0) + (z1 - z0) * (z1 - z0))); val nx = -(z1 - z0) / l; val nz = (x1 - x0) / l
        val a = Vec3(x0 + nx * t0, w, z0 + nz * t0); val b = Vec3(x1 + nx * t1, w, z1 + nz * t1); val c = Vec3(x1 - nx * t1, w, z1 - nz * t1); val d = Vec3(x0 - nx * t0, w, z0 - nz * t0)
        fun o(v: Vec3) = Vec3(v.x, -v.y, v.z)
        val e = o(a); val f = o(b); val g = o(c); val h = o(d)
        m.quad(a, b, c, d); m.quad(d, c, b, a); m.quad(e, h, g, f); m.quad(f, g, h, e); m.quad(a, e, f, b); m.quad(b, f, e, a); m.quad(d, c, g, h); m.quad(h, g, c, d); m.quad(b, f, g, c); m.quad(c, g, f, b); m.quad(a, d, h, e); m.quad(e, h, d, a) }
    /** all but the magazine; [scope] on the rail, [light] under the barrel, [grip]: a second grip in front */
    fun rifle(scope: Boolean, light: Boolean, grip: Boolean): FloatArray {
        val m = MeshBuilder(6000); m.color(0.030f, 0.031f, 0.034f, 0.35f)
        m.box(0.045f, 0f, 0.083f, 0.115f, 0.019f, 0.026f); m.box(0.035f, 0f, 0.048f, 0.085f, 0.015f, 0.014f); m.color(0.022f, 0.023f, 0.025f, 0.2f); slab(m, 0.004f, 0.036f, -0.030f, -0.062f, 0.0145f, 0.019f, 0.022f)
        slab(m, 0.030f, 0.012f, 0.066f, 0.012f, 0.005f, 0.002f, 0.002f); slab(m, 0.066f, 0.012f, 0.074f, 0.040f, 0.005f, 0.002f, 0.002f); slab(m, 0.044f, 0.036f, 0.040f, 0.018f, 0.003f, 0.003f, 0.002f)
        m.color(0.026f, 0.027f, 0.030f, 0.25f); m.box(0.245f, 0f, 0.083f, 0.086f, 0.021f, 0.022f); for (i in 0 until 9) m.box(0.175f + i * 0.0175f, 0f, 0.1085f, 0.0055f, 0.011f, 0.0035f); for (i in 0 until 9) m.box(-0.055f + i * 0.0175f, 0f, 0.1125f, 0.0055f, 0.011f, 0.0035f)
        m.color(0.045f, 0.046f, 0.050f, 0.6f); rod(m, 0.33f, 0.435f, 0.083f, 0.0085f, 0.0085f); rod(m, 0.425f, MUZZLE_X, 0.083f, 0.0125f, 0.0120f)
        m.color(0.022f, 0.023f, 0.025f, 0.2f); rod(m, -0.165f, -0.068f, 0.086f, 0.0145f, 0.0145f); slab(m, -0.150f, 0.082f, -0.275f, 0.070f, 0.0165f, 0.022f, 0.044f); slab(m, -0.275f, 0.070f, -0.287f, 0.069f, 0.0175f, 0.050f, 0.050f)
        m.color(0.035f, 0.036f, 0.040f, 0.4f); if (scope) { m.box(0.040f, 0f, 0.124f, 0.026f, 0.010f, 0.010f); rod(m, -0.050f, 0.115f, SIGHT_Z, 0.0165f, 0.0165f, 16); rod(m, 0.085f, 0.135f, SIGHT_Z, 0.0165f, 0.0225f, 16); rod(m, -0.075f, -0.040f, SIGHT_Z, 0.0205f, 0.0180f, 16); m.box(0.035f, 0f, SIGHT_Z + 0.022f, 0.009f, 0.009f, 0.007f); m.color(0.10f, 0.16f, 0.24f, 0.95f); rod(m, 0.1345f, 0.1355f, SIGHT_Z, 0.0195f, 0.0195f, 16) }
        else { m.box(-0.045f, 0f, 0.124f, 0.004f, 0.010f, 0.011f); m.box(0.305f, 0f, 0.122f, 0.003f, 0.0025f, 0.014f) }
        if (light) { m.color(0.05f, 0.05f, 0.055f, 0.5f); rod(m, 0.255f, 0.335f, 0.045f, 0.0105f, 0.0135f); m.color(1.6f, 1.5f, 1.25f, 0.9f); rod(m, 0.3352f, 0.3362f, 0.045f, 0.011f, 0.011f) }
        if (grip) { m.color(0.022f, 0.023f, 0.025f, 0.2f); slab(m, FORE_X + 0.01f, 0.060f, FORE_X - 0.004f, -0.018f, 0.0125f, 0.016f, 0.014f) }
        return m.floats()
    }
    fun magazine(big: Boolean): FloatArray { val m = MeshBuilder(400); m.color(0.028f, 0.029f, 0.032f, 0.3f); val l = if (big) 0.165f else 0.115f; slab(m, 0.098f, 0.050f, 0.106f, 0.050f - l * 0.5f, 0.0115f, 0.027f, 0.027f); slab(m, 0.106f, 0.052f - l * 0.5f, 0.124f, 0.050f - l, 0.0115f, 0.027f, 0.027f); return m.floats() }
}
