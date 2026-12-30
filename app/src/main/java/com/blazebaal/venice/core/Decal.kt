// A mark on a real surface (a bullet's hole): the triangles of the mesh that lie under it, cut to its square, so that it follows the
// boat's side round a bend and ends where the side ends - never a card standing in the air. Made once, when the round goes in. Pure logic.
package com.blazebaal.venice.core

import kotlin.math.*

object Decal {
    /** floats a corner: where (the mesh's frame), u v (-1..1 over the mark), the surface's own normal, how it lies [the direction u runs in] */
    const val OUT = 8; private const val MOST = 72
    /** [data]: triangles, [st] floats a vertex, position then normal. The mark: its middle [p], the surface's normal there [n], the way u runs [a] (made square to n),
     *  half its height [size], how much longer it is along u ([long] >= 1). null: there is no surface there */
    fun on(data: FloatArray, p: FloatArray, n: FloatArray, a: FloatArray, size: Float, long: Float = 1f, st: Int = 12): FloatArray? {
        val b = floatArrayOf(n[1] * a[2] - n[2] * a[1], n[2] * a[0] - n[0] * a[2], n[0] * a[1] - n[1] * a[0]); val su = size * long; val reach = su * 1.42f; val deep = size * 0.85f
        var out = FloatArray(12 * 3 * OUT); var k = 0; var tris = 0; var i = 0; val step = st * 3; var poly = FloatArray(9 * 6); var next = FloatArray(9 * 6)
        while (i + step <= data.size && tris < MOST) {
            val at = i; i += step
            // far from it: most of the boat
            var lo = data[at] - p[0]; var hi = lo; for (q in 1..2) { val v = data[at + q * st] - p[0]; if (v < lo) lo = v; if (v > hi) hi = v }; if (lo > reach || hi < -reach) continue
            lo = data[at + 1] - p[1]; hi = lo; for (q in 1..2) { val v = data[at + q * st + 1] - p[1]; if (v < lo) lo = v; if (v > hi) hi = v }; if (lo > reach || hi < -reach) continue
            lo = data[at + 2] - p[2]; hi = lo; for (q in 1..2) { val v = data[at + q * st + 2] - p[2]; if (v < lo) lo = v; if (v > hi) hi = v }; if (lo > reach || hi < -reach) continue
            val ex = data[at + st] - data[at]; val ey = data[at + st + 1] - data[at + 1]; val ez = data[at + st + 2] - data[at + 2]; val fx = data[at + 2 * st] - data[at]; val fy = data[at + 2 * st + 1] - data[at + 1]; val fz = data[at + 2 * st + 2] - data[at + 2]
            val gx = ey * fz - ez * fy; val gy = ez * fx - ex * fz; val gz = ex * fy - ey * fx; val gl = sqrt(gx * gx + gy * gy + gz * gz); if (gl < 1e-10f) continue
            val face = (gx * n[0] + gy * n[1] + gz * n[2]) / gl; if (abs(face) < 0.42f) continue          // it turns away: the mark would be drawn out into a smear
            var c = 3; for (q in 0..2) { val o = at + q * st; val x = data[o] - p[0]; val y = data[o + 1] - p[1]; val z = data[o + 2] - p[2]; val w = q * 6
                poly[w] = (x * a[0] + y * a[1] + z * a[2]) / su; poly[w + 1] = (x * b[0] + y * b[1] + z * b[2]) / size; poly[w + 2] = x * n[0] + y * n[1] + z * n[2]
                var nx = data[o + 3]; var ny = data[o + 4]; var nz = data[o + 5]; if (nx * n[0] + ny * n[1] + nz * n[2] < 0f) { nx = -nx; ny = -ny; nz = -nz }; poly[w + 3] = nx; poly[w + 4] = ny; poly[w + 5] = nz }
            // cut on the four sides, then above and below
            for (side in 0 until 6) { val ax = side / 2; val sg = if (side % 2 == 0) 1f else -1f; val lim = if (ax < 2) 1f else deep; var m = 0
                for (q in 0 until c) { val o = q * 6; val e = (q + 1) % c * 6; val d0 = lim - sg * poly[o + ax]; val d1 = lim - sg * poly[e + ax]
                    if (d0 >= 0f) { poly.copyInto(next, m * 6, o, o + 6); m++ }
                    if ((d0 >= 0f) != (d1 >= 0f)) { val t = d0 / (d0 - d1); for (z in 0..5) next[m * 6 + z] = poly[o + z] + (poly[e + z] - poly[o + z]) * t; m++ } }
                val s = poly; poly = next; next = s; c = m; if (c < 3) break }
            if (c < 3) continue
            for (q in 1 until c - 1) { if (k + 3 * OUT > out.size) out = out.copyOf(out.size * 2)
                for (o in intArrayOf(0, q * 6, (q + 1) * 6)) { val u = poly[o] * su; val v = poly[o + 1] * size; val w = poly[o + 2]; for (z in 0..2) out[k++] = p[z] + a[z] * u + b[z] * v + n[z] * w; out[k++] = poly[o]; out[k++] = poly[o + 1]
                    val l = max(1e-6f, sqrt(poly[o + 3] * poly[o + 3] + poly[o + 4] * poly[o + 4] + poly[o + 5] * poly[o + 5])); for (z in 3..5) out[k++] = poly[o + z] / l }
                tris++ }
        }
        return if (k == 0) null else out.copyOf(k)
    }
    /** the way u runs on the surface: along the round's flight [d]; -> how much longer the mark is for coming in at a slant */
    fun along(n: FloatArray, d: FloatArray, a: FloatArray): Float {
        val q = d[0] * n[0] + d[1] * n[1] + d[2] * n[2]; for (i in 0..2) a[i] = d[i] - n[i] * q; var l = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
        if (l < 0.02f) { if (abs(n[2]) < 0.8f) { a[0] = -n[1]; a[1] = n[0]; a[2] = 0f } else { a[0] = 0f; a[1] = n[2]; a[2] = -n[1] }; l = max(1e-6f, sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])) }
        for (i in 0..2) a[i] /= l; return (1f / max(0.3f, abs(q))).coerceIn(1f, 1.35f)
    }
    /** only what is needed of a mesh to shoot at it: six floats a vertex */
    fun lean(d: FloatArray, st: Int = 12): FloatArray { val n = d.size / st; val o = FloatArray(n * 6); for (i in 0 until n) System.arraycopy(d, i * st, o, i * 6, 6); return o }
}
