// The shade the clouds lay on the city: the sky shader's own cloud pattern (Shaders.SKY_FS, cumulus) read for a square of
// ground, on the CPU, into a small picture the shaders look up once. One pass is spread over some frames: a few rows each.
package com.blazebaal.venice.core

import kotlin.math.*

class CloudShade(noise: ByteArray, size: Int) {
    companion object {
        const val N = 96; const val SPAN = 4.2f            // the square, in the sky shader's units (1.1 to the kilometre)
        const val PER_M = 0.0011f; const val DECK = 1.5f    // units a metre ; the clouds' height (km)
        /** how much of the sun a thick cloud takes, for this height of the sun and this cover (0 clear .. 1 overcast: then the light is even already) */
        fun strength(sunZ: Float, cover: Float, night: Float): Float { fun st(a: Float, b: Float, v: Float) = ((v - a) / (b - a)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
            return 0.55f * st(0.10f, 0.32f, sunZ) * (1f - st(0.72f, 0.95f, cover)) * (1f - night.coerceIn(0f, 1f)) }
    }
    // the noise at a quarter of its size (4 dots a unit: a cloud's edge is wider than that on the ground), channels b and a
    private val m = size / 4; private val five = FloatArray(m * m); private val three = FloatArray(m * m)
    init { for (y in 0 until m) for (x in 0 until m) { var b = 0; var a = 0; for (j in 0..3) for (i in 0..3) { val o = ((y * 4 + j) * size + x * 4 + i) * 4; b += noise[o + 2].toInt() and 255; a += noise[o + 3].toInt() and 255 }; five[y * m + x] = b / 4080f; three[y * m + x] = a / 4080f } }
    private fun read(t: FloatArray, x: Float, y: Float): Float { val u = x * 4f - 0.5f; val v = y * 4f - 0.5f; val i = floor(u); val j = floor(v); val fx = u - i; val fy = v - j
        val i0 = Math.floorMod(i.toInt(), m); val j0 = Math.floorMod(j.toInt(), m) * m; val i1 = (i0 + 1) % m; val j1 = (j0 + m) % (m * m)
        return (t[j0 + i0] * (1 - fx) + t[j0 + i1] * fx) * (1 - fy) + (t[j1 + i0] * (1 - fx) + t[j1 + i1] * fx) * fy }
    /** the density of the clouds at a place of the sky shader's pattern, 0..1 (its cumulus()) */
    fun density(x: Float, y: Float, cover: Float): Float { val wx = read(three, x * 0.55f + 3.1f, y * 0.55f + 3.1f) - 0.5f; val wy = read(three, x * 0.55f + 7.7f, y * 0.55f + 7.7f) - 0.5f
        val d = read(five, x + wx * 1.3f, y + wy * 1.3f); val a = 0.58f - cover * 0.18f; val t = ((d - a) / (0.80f - a)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    val cells = ByteArray(N * N); private var row = 0; private var qx = 0f; private var qy = 0f; private var cv = 0f
    /** the corner of the finished square, in the pattern's units */
    var ox = 0f; private set; var oy = 0f; private set; var ready = false; private set
    /** a few rows more, round a place of the pattern ; true when a new square is finished (cells, ox, oy) */
    fun step(cx: Float, cy: Float, cover: Float, rows: Int): Boolean {
        if (row == 0) { qx = cx - SPAN / 2; qy = cy - SPAN / 2; cv = cover }
        val e = min(N, row + rows); for (j in row until e) for (i in 0 until N) cells[j * N + i] = (density(qx + (i + 0.5f) * SPAN / N, qy + (j + 0.5f) * SPAN / N, cv) * 255f + 0.5f).toInt().toByte()
        row = e; if (row < N) return false; row = 0; ox = qx; oy = qy; ready = true; return true
    }
}
