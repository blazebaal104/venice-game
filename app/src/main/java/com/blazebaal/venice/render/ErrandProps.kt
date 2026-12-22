// What the errand jobs put on and around the boat: the cargo on deck (crates and sacks, as many as the kilos), the
// ambulance's blue flashing light and red cross panel, and the two mooring lines to the quay while tied up.
// Generic shader pass, the boat's model matrix; a handful of boxes.
package com.blazebaal.venice.render

import com.blazebaal.venice.core.Errand
import kotlin.math.*

class ErrandProps {
    private val crate by lazy { Boxes().box(0f, 0f, 0.25f, 0.8f, 0.6f, 0.5f, 0.62f, 0.46f, 0.26f).box(0f, 0f, 0.5f, 0.82f, 0.62f, 0.03f, 0.5f, 0.36f, 0.2f).mesh() }
    private val sack by lazy { Boxes().box(0f, 0f, 0.15f, 0.7f, 0.45f, 0.3f, 0.82f, 0.78f, 0.66f).mesh() }
    private val lightOn by lazy { Boxes().box(0f, 0f, 0f, 0.22f, 0.5f, 0.12f, 0.2f, 0.45f, 1f).mesh() }
    private val lightOff by lazy { Boxes().box(0f, 0f, 0f, 0.22f, 0.5f, 0.12f, 0.08f, 0.12f, 0.3f).mesh() }
    private val cross by lazy { Boxes().box(0f, 0f, 0f, 0.02f, 0.5f, 0.14f, 0.85f, 0.08f, 0.08f).box(0f, 0f, 0f, 0.02f, 0.14f, 0.5f, 0.85f, 0.08f, 0.08f).box(-0.01f, 0f, 0f, 0.01f, 0.7f, 0.7f, 0.95f, 0.95f, 0.95f).mesh() }
    private val rope by lazy { Boxes().box(0.5f, 0f, 0f, 1f, 1f, 1f, 0.62f, 0.5f, 0.32f).mesh() }
    private val m = FloatArray(16)

    private fun place(p: Program, bm: FloatArray, lx: Float, ly: Float, lz: Float, yaw: Float, mesh: Mesh) {
        val c = cos(yaw); val s = sin(yaw)
        // local rotation about z, then the boat
        for (k in 0 until 3) {
            m[k] = bm[k] * c + bm[4 + k] * s; m[4 + k] = -bm[k] * s + bm[4 + k] * c; m[8 + k] = bm[8 + k]
            m[12 + k] = bm[k] * lx + bm[4 + k] * ly + bm[8 + k] * lz + bm[12 + k]
        }
        m[3] = 0f; m[7] = 0f; m[11] = 0f; m[15] = 1f
        p.mat4("uModel", m); mesh.draw()
    }

    /** the police boat's blue light bar, flashing */
    fun siren(p: Program, bm: FloatArray, time: Float, deckZ: Float = 0.75f) {
        val ph = (time * 4f) % 1f
        place(p, bm, 0.6f, -0.18f, deckZ + 1.35f, 0f, if (ph < 0.5f) lightOn else lightOff)
        place(p, bm, 0.6f, 0.18f, deckZ + 1.35f, 0f, if (ph >= 0.5f) lightOn else lightOff)
    }

    fun draw(p: Program, bm: FloatArray, r: Errand, time: Float, deckZ: Float = 0.75f) {
        val loaded = r.phase == Errand.Phase.TO_B || r.phase == Errand.Phase.MOOR_B || r.phase == Errand.Phase.UNLOAD
        if (r.def.kgMax > 0f && loaded) {
            val n = (2 + r.kg / 120f).toInt().coerceIn(2, 9)
            for (i in 0 until n) {
                val col = i % 3; val row = i / 3
                place(p, bm, -0.4f - row * 0.9f, (col - 1) * 0.66f, deckZ + (if (i >= 6) 0.5f else 0f), (i * 0.37f) % 0.2f - 0.1f, if (i % 4 == 3) sack else crate)
            }
        }
        if (r.def.health) {
            val flash = (time * 3f) % 1f < 0.5f
            place(p, bm, 0.6f, 0f, deckZ + 1.35f, 0f, if (flash) lightOn else lightOff)
            for (sd in floatArrayOf(-1f, 1f)) place(p, bm, -0.5f, sd * 0.72f, deckZ + 0.5f, if (sd > 0) PI.toFloat() / 2 else -PI.toFloat() / 2, cross)
        }
        if (r.linesOn && r.lineT > 0.01f) {
            val ln = r.lines
            for ((i, lx) in floatArrayOf(3.0f, -3.0f).withIndex()) {
                val t = ((r.lineT - i * 0.2f) * 1.25f).coerceIn(0f, 1f); if (t <= 0f) continue
                val ly = r.side * 0.9f; val lz = deckZ + 0.2f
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
