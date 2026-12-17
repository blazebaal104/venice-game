package com.blazebaal.venice.core

import kotlin.math.min

/** Block ranges are in unsigned short indices. Shared corners preserve the wave samples and diagonals. */
class LagoonGrid(half: Float, step: Float, hole: Float, blocks: Int) {
    private val n = (2 * half / step).toInt()
    init { require(n in 1..255 && blocks in 1..n) }
    val positions = FloatArray((n + 1) * (n + 1) * 3)
    val indices = ShortArray(n * n * 6)
    val first = IntArray(blocks * blocks)
    val count = IntArray(blocks * blocks)
    val box = FloatArray(blocks * blocks * 4)
    var used = 0
        private set

    init {
        val row = n + 1
        for (j in 0..n) for (i in 0..n) {
            val p = (j * row + i) * 3
            positions[p] = -half + i * step
            positions[p + 1] = -half + j * step
        }
        val per = (n + blocks - 1) / blocks
        for (bj in 0 until blocks) for (bi in 0 until blocks) {
            val b = bj * blocks + bi
            first[b] = used
            for (j in bj * per until min(n, (bj + 1) * per)) for (i in bi * per until min(n, (bi + 1) * per)) {
                val a = j * row + i
                val x = positions[a * 3]
                val y = positions[a * 3 + 1]
                if (hole > 0 && x >= -hole && x + step <= hole && y >= -hole && y + step <= hole) continue
                indices[used++] = a.toShort()
                indices[used++] = (a + 1).toShort()
                indices[used++] = (a + row + 1).toShort()
                indices[used++] = a.toShort()
                indices[used++] = (a + row + 1).toShort()
                indices[used++] = (a + row).toShort()
            }
            count[b] = used - first[b]
            box[b * 4] = -half + bi * per * step
            box[b * 4 + 1] = -half + bj * per * step
            box[b * 4 + 2] = min(half, -half + (bi + 1) * per * step)
            box[b * 4 + 3] = min(half, -half + (bj + 1) * per * step)
        }
    }
}
