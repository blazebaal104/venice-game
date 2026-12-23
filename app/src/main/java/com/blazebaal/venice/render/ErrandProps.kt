// The two mooring lines of the errand jobs' boats, thrown to the quay and made fast. (The boxes that stood in for a cargo
// and a medical cabin are gone: those boats have their own hulls.)
package com.blazebaal.venice.render

import kotlin.math.*

class ErrandProps {
    private val rope by lazy { Boxes().box(0.5f, 0f, 0f, 1f, 1f, 1f, 0.62f, 0.5f, 0.32f).mesh() }
    private val m = FloatArray(16)

    /** the two mooring lines, thrown and made fast ([bm] the job boat's matrix) */
    fun ropes(p: Program, bm: FloatArray, on: Boolean, thrown: Float, ln: FloatArray, side: Float, /** the cleats: how far fore and aft, how high */ cleat: Float = 3f, deckZ: Float = 0.75f) = ropes(p, bm, on, thrown, ln, side, cleat, -cleat, 0.9f, deckZ)
    fun ropes(p: Program, bm: FloatArray, on: Boolean, thrown: Float, ln: FloatArray, side: Float, fore: Float, aft: Float, out: Float, deckZ: Float = 0.75f) {
        if (on && thrown > 0.01f) {
            for ((i, lx) in floatArrayOf(fore, aft).withIndex()) {
                val t = ((thrown - i * 0.2f) * 1.25f).coerceIn(0f, 1f); if (t <= 0f) continue
                val ly = side * out; val lz = deckZ + 0.2f
                val ax = bm[0] * lx + bm[4] * ly + bm[8] * lz + bm[12]; val ay = bm[1] * lx + bm[5] * ly + bm[9] * lz + bm[13]; val az = bm[2] * lx + bm[6] * ly + bm[10] * lz + bm[14]
                val bx = ln[i * 3]; val by = ln[i * 3 + 1]; val bz = ln[i * 3 + 2]
                var px = ax; var py = ay; var pz = az
                for (k in 1..8) {
                    val u = k / 8f * t
                    val qx = ax + (bx - ax) * u; val qy = ay + (by - ay) * u
                    val qz = az + (bz - az) * u + sin(PI.toFloat() * u) * (if (t < 1f) 1.4f * (1f - t) + 0.2f else 0.2f) - 0.12f * sin(PI.toFloat() * k / 8f) * t
                    seg(p, px, py, pz, qx, qy, qz); px = qx; py = qy; pz = qz
                }
            }
        }
    }
    private fun seg(p: Program, ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float) {
        var dx = bx - ax; var dy = by - ay; var dz = bz - az
        val l = sqrt(dx * dx + dy * dy + dz * dz); if (l < 1e-4f) return
        dx /= l; dy /= l; dz /= l
        var ex = -dy; var ey = dx; val el = sqrt(ex * ex + ey * ey)
        if (el < 1e-3f) { ex = 1f; ey = 0f } else { ex /= el; ey /= el }
        val th = 0.035f
        m.fill(0f)
        m[0] = dx * l; m[1] = dy * l; m[2] = dz * l
        m[4] = ex * th; m[5] = ey * th
        m[8] = -dz * ey * th; m[9] = dz * ex * th; m[10] = (dx * ey - dy * ex) * th
        m[12] = ax; m[13] = ay; m[14] = az; m[15] = 1f
        p.mat4("uModel", m); rope.draw()
    }
}
