// The landing net's cords as they are seen: the bag of core/Landing drawn as a woven mesh of round cords tied in knots, fine enough for
// the smallest fish, following every knot of the simulation smoothly. Every knot is eight-faced, every cord joins two of them; the
// index never changes, only the corners do. Pure (12 floats a corner, the generic shader's layout).
package com.blazebaal.venice.core

import kotlin.math.*

object NetWeave {
    private const val RN = 64; private const val RM = 26
    /** knots: every other crossing of a fine grid */
    private const val ACROSS = RN / 2; private const val KNOTS = ACROSS * (RM + 1)
    const val VERTS = KNOTS * 6; const val FLOATS = VERTS * 12
    val index: IntArray by lazy {
        val o = ArrayList<Int>(RM * ACROSS * 2 * 24)
        fun knot(i: Int, j: Int) = (j * ACROSS + ((i + RN) % RN) / 2) * 6        // (i + j even)
        fun quad(a: Int, b: Int, c: Int, d: Int) { o.add(a); o.add(b); o.add(c); o.add(a); o.add(c); o.add(d) }
        for (j in 0 until RM) for (i in 0 until RN) { if ((i + j) % 2 != 0) continue
            // to the right and down: this one's +u, +v against the next one's -v, -u; to the left and down the same, seen from behind
            val a = knot(i, j); val b = knot(i + 1, j + 1); val c = knot(i - 1, j + 1)
            for ((e, ring) in listOf(b to intArrayOf(4, 0, 5, 2, 4, 3, 5, 1), c to intArrayOf(4, 2, 5, 1, 4, 0, 5, 3))) for (k in 0..3) quad(a + ring[k], a + ring[(k + 1) % 4], e + ring[4 + (k + 1) % 4], e + ring[4 + k]) }
        o.toIntArray()
    }
    private val g = FloatArray((RM + 1) * NetSim.N * 3); private val row = FloatArray((RM + 1) * RN * 3)
    private fun cr(a: Float, b: Float, c: Float, d: Float, t: Float): Float = b + 0.5f * t * (c - a + t * (2f * a - 5f * b + 4f * c - d + t * (3f * (b - c) + d - a)))
    /** the corners into [o]: the bag's knots [p] (x, outwards, z), turned back to the boat with [side]; [thick]: half a cord (m) */
    fun fill(p: FloatArray, side: Float, thick: Float, o: FloatArray) {
        val N = NetSim.N; val M = NetSim.M
        for (j in 0..RM) { val s = j * M / RM.toFloat(); val a = min(M - 1, s.toInt()); val t = s - a; val r0 = max(0, a - 1) * N; val r1 = a * N; val r2 = (a + 1) * N; val r3 = min(M, a + 2) * N
            for (i in 0 until N) for (k in 0..2) g[(j * N + i) * 3 + k] = cr(p[(r0 + i) * 3 + k], p[(r1 + i) * 3 + k], p[(r2 + i) * 3 + k], p[(r3 + i) * 3 + k], t) }
        val f = RN / N
        for (j in 0..RM) for (i in 0 until RN) { val a = i / f; val t = (i % f) / f.toFloat(); val b = j * N; val i0 = (b + (a + N - 1) % N) * 3; val i1 = (b + a) * 3; val i2 = (b + (a + 1) % N) * 3; val i3 = (b + (a + 2) % N) * 3
            for (k in 0..2) row[(j * RN + i) * 3 + k] = cr(g[i0 + k], g[i1 + k], g[i2 + k], g[i3 + k], t) }
        for (j in 0..RM) for (h in 0 until ACROSS) { val i = h * 2 + (j and 1); val c = (j * RN + i) * 3; val e = (j * RN + (i + 1) % RN) * 3; val w = (j * RN + (i + RN - 1) % RN) * 3; val d = (min(RM, j + 1) * RN + i) * 3; val u = (max(0, j - 1) * RN + i) * 3
            var ux = row[e] - row[w]; var uy = row[e + 1] - row[w + 1]; var uz = row[e + 2] - row[w + 2]; var l = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-6f); ux /= l; uy /= l; uz /= l
            var vx = row[d] - row[u]; var vy = row[d + 1] - row[u + 1]; var vz = row[d + 2] - row[u + 2]; l = sqrt(vx * vx + vy * vy + vz * vz).coerceAtLeast(1e-6f); vx /= l; vy /= l; vz /= l
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx; l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f); nx /= l; ny /= l; nz /= l
            var q = (j * ACROSS + h) * 72
            for (k in 0..5) { val s = if (k and 1 == 0) 1f else -1f; val ax = s * (if (k < 2) ux else if (k < 4) vx else nx); val ay = s * (if (k < 2) uy else if (k < 4) vy else ny); val az = s * (if (k < 2) uz else if (k < 4) vz else nz)
                o[q] = row[c] + ax * thick; o[q + 1] = (row[c + 1] + ay * thick) * side; o[q + 2] = row[c + 2] + az * thick; o[q + 3] = ax; o[q + 4] = ay * side; o[q + 5] = az; o[q + 6] = 0f; o[q + 7] = 0f; o[q + 8] = -1.75f; o[q + 9] = 0.055f; o[q + 10] = 0.16f; o[q + 11] = 0.13f; q += 12 } }
    }
}
