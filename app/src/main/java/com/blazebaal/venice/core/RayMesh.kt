// A ray against a mesh of the game (12 floats a vertex, three vertices a triangle), for bullets: where on the real surface, which way it
// faces. A few milliseconds for a hull, asked once a shot. Pure logic.
package com.blazebaal.venice.core

import kotlin.math.*

object RayMesh {
    /** [m]: the mesh's frame (rigid); -> distance, normal in the world (3), code of the surface; null: past it */
    fun hit(data: FloatArray, m: FloatArray, o: FloatArray, d: FloatArray, far: Float, st: Int = 12): FloatArray? {
        val px = o[0] - m[12]; val py = o[1] - m[13]; val pz = o[2] - m[14]
        val ox = px * m[0] + py * m[1] + pz * m[2]; val oy = px * m[4] + py * m[5] + pz * m[6]; val oz = px * m[8] + py * m[9] + pz * m[10]
        val dx = d[0] * m[0] + d[1] * m[1] + d[2] * m[2]; val dy = d[0] * m[4] + d[1] * m[5] + d[2] * m[6]; val dz = d[0] * m[8] + d[1] * m[9] + d[2] * m[10]
        var best = far; var at = -1; var i = 0; val s2 = st * 2; val step = st * 3
        while (i + step <= data.size) {
            val ax = data[i]; val ay = data[i + 1]; val az = data[i + 2]; val ex = data[i + st] - ax; val ey = data[i + st + 1] - ay; val ez = data[i + st + 2] - az; val fx = data[i + s2] - ax; val fy = data[i + s2 + 1] - ay; val fz = data[i + s2 + 2] - az
            val hx = dy * fz - dz * fy; val hy = dz * fx - dx * fz; val hz = dx * fy - dy * fx; val a = ex * hx + ey * hy + ez * hz
            if (abs(a) > 1e-9f) { val f = 1f / a; val sx = ox - ax; val sy = oy - ay; val sz = oz - az; val u = f * (sx * hx + sy * hy + sz * hz)
                if (u in 0f..1f) { val qx = sy * ez - sz * ey; val qy = sz * ex - sx * ez; val qz = sx * ey - sy * ex; val v = f * (dx * qx + dy * qy + dz * qz); if (v >= 0f && u + v <= 1f) { val t = f * (fx * qx + fy * qy + fz * qz); if (t > 0.05f && t < best) { best = t; at = i } } } }
            i += step
        }
        if (at < 0) return null
        val ex = data[at + st] - data[at]; val ey = data[at + st + 1] - data[at + 1]; val ez = data[at + st + 2] - data[at + 2]; val fx = data[at + s2] - data[at]; val fy = data[at + s2 + 1] - data[at + 1]; val fz = data[at + s2 + 2] - data[at + 2]
        var nx = ey * fz - ez * fy; var ny = ez * fx - ex * fz; var nz = ex * fy - ey * fx; val l = max(1e-9f, sqrt(nx * nx + ny * ny + nz * nz)) * (if (nx * dx + ny * dy + nz * dz > 0f) -1f else 1f); nx /= l; ny /= l; nz /= l
        return floatArrayOf(best, m[0] * nx + m[4] * ny + m[8] * nz, m[1] * nx + m[5] * ny + m[9] * nz, m[2] * nx + m[6] * ny + m[10] * nz, if (st > 8) data[at + 8] else 0f)
    }
}
