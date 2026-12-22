// The fisherman's gear in the world: the rod over the starboard rail, the line out to the float (a sag when slack,
// straight and humming when the fish pulls), the float bobbing (pulled under at a bite), and the fish itself on the
// line as it comes in and in the hand on the card - the parametric meshes of core/FishMesh, LOD by distance.
// Drawn in the generic shader's pass with the boat's model matrix; nothing of the pipeline changes.
package com.blazebaal.venice.render

import com.blazebaal.venice.core.FishData
import com.blazebaal.venice.core.FishMesh
import com.blazebaal.venice.core.Fishing
import kotlin.math.*

class FishingLine {
    private val box by lazy { Boxes().box(0.5f, 0f, 0f, 1f, 1f, 1f, 0.9f, 0.9f, 0.85f).mesh() }
    private val rodBox by lazy { Boxes().box(0.5f, 0f, 0f, 1f, 1f, 1f, 0.12f, 0.12f, 0.14f).mesh() }
    private val floatTop by lazy { Boxes().box(0f, 0f, 0.05f, 0.06f, 0.06f, 0.1f, 0.95f, 0.25f, 0.1f).box(0f, 0f, -0.02f, 0.07f, 0.07f, 0.05f, 0.95f, 0.95f, 0.92f).mesh() }
    private val fishMeshes = HashMap<String, Mesh>()
    private val m = FloatArray(16)

    private fun fishMesh(s: FishData.Species, lod: Int) = fishMeshes.getOrPut(s.id + lod) { Mesh(FishMesh.build(s, lod)) }

    private fun seg(p: Program, mesh: Mesh, ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, th: Float) {
        var dx = bx - ax; var dy = by - ay; var dz = bz - az
        val l = sqrt(dx * dx + dy * dy + dz * dz); if (l < 1e-4f) return
        dx /= l; dy /= l; dz /= l
        var ex = -dy; var ey = dx; val el = sqrt(ex * ex + ey * ey)
        if (el < 1e-3f) { ex = 1f; ey = 0f } else { ex /= el; ey /= el }
        val fx = -dz * ey; val fy = dz * ex; val fz = dx * ey - dy * ex
        m.fill(0f)
        m[0] = dx * l; m[1] = dy * l; m[2] = dz * l
        m[4] = ex * th; m[5] = ey * th
        m[8] = fx * th; m[9] = fy * th; m[10] = fz * th
        m[12] = ax; m[13] = ay; m[14] = az; m[15] = 1f
        p.mat4("uModel", m); mesh.draw()
    }

    /** [bm] the boat's model matrix, [f] the session, [time] seconds, [camX]/[camY] for the fish's LOD */
    fun draw(p: Program, bm: FloatArray, f: Fishing, time: Float, camX: Float, camY: Float) {
        val ph = f.phase
        if (ph == Fishing.Phase.FREE) return
        fun w(lx: Float, ly: Float, lz: Float) = floatArrayOf(bm[0] * lx + bm[4] * ly + bm[8] * lz + bm[12], bm[1] * lx + bm[5] * ly + bm[9] * lz + bm[13], bm[2] * lx + bm[6] * ly + bm[10] * lz + bm[14])
        // the rod: from the rail out over the water, bending with the tension
        val butt = w(0.2f, -0.9f, 1.0f)
        val bend = if (ph == Fishing.Phase.REEL) (f.tension / f.lineMax).coerceIn(0f, 1f) else 0f
        val tip = w(0.6f + 0.3f * (1f - bend), -2.7f + 0.3f * bend, 2.6f - 1.0f * bend - (if (ph == Fishing.Phase.AIM) 0.6f * f.power else 0f))
        val mid = floatArrayOf((butt[0] + tip[0]) / 2, (butt[1] + tip[1]) / 2, (butt[2] + tip[2]) / 2 + 0.25f * (1f - bend))
        seg(p, rodBox, butt[0], butt[1], butt[2], mid[0], mid[1], mid[2], 0.03f)
        seg(p, rodBox, mid[0], mid[1], mid[2], tip[0], tip[1], tip[2], 0.018f)
        if (ph == Fishing.Phase.READY || ph == Fishing.Phase.AIM || ph == Fishing.Phase.CATCH) return
        // the float out there
        val bob = when (ph) { Fishing.Phase.BITE -> -0.12f - 0.05f * sin(time * 30f); Fishing.Phase.REEL -> -0.15f; else -> 0.02f * sin(time * 2.1f) }
        val fx = f.floatX; val fy = f.floatY; val fz = bob
        // the line: a sag when slack, straight under tension
        val n = 10
        val sag = if (ph == Fishing.Phase.REEL) 0.4f * (1f - (f.tension / f.lineMax).coerceIn(0f, 1f)) else 0.6f
        var px = tip[0]; var py = tip[1]; var pz = tip[2]
        for (i in 1..n) {
            val u = i.toFloat() / n
            val qx = tip[0] + (fx - tip[0]) * u; val qy = tip[1] + (fy - tip[1]) * u
            val qz = tip[2] + (fz - tip[2]) * u - sag * sin(PI.toFloat() * u)
            seg(p, box, px, py, pz, qx, qy, qz, 0.008f)
            px = qx; py = qy; pz = qz
        }
        m.fill(0f); m[0] = 1f; m[5] = 1f; m[10] = 1f; m[12] = fx; m[13] = fy; m[14] = fz; m[15] = 1f
        p.mat4("uModel", m); floatTop.draw()
        // the hooked fish breaking the surface near the end of the fight
        val sp = f.hooked ?: return
        if (ph == Fishing.Phase.REEL && f.dist < 6f) {
            val d = hypot(fx - camX, fy - camY)
            val lod = if (d < 12f) 0 else if (d < 40f) 1 else 2
            val len = f.hookedLength / 100f
            val yaw = atan2(fy - tip[1], fx - tip[0]) + sin(time * 9f) * 0.5f
            val c = cos(yaw) * len; val s = sin(yaw) * len
            m.fill(0f); m[0] = c; m[1] = s; m[4] = -s; m[5] = c; m[10] = len; m[12] = fx; m[13] = fy; m[14] = 0.05f + 0.1f * abs(sin(time * 7f)); m[15] = 1f
            p.mat4("uModel", m); fishMesh(sp, lod).draw()
        }
    }
}
