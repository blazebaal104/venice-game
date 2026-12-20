package com.blazebaal.venice.core

import kotlin.math.min

/** Block ranges are in unsigned short indices. Shared corners preserve the wave samples and diagonals. */
class LagoonGrid(half: Float, step: Float, hole: Float, blocks: Int, coarse: Boolean = false) {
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
        fun triangle(a: Int, b: Int, c: Int) {
            indices[used++] = a.toShort()
            indices[used++] = b.toShort()
            indices[used++] = c.toShort()
        }
        val per = (n + blocks - 1) / blocks
        if (coarse) require(hole == 0f && per % 2 == 0 && n == per * blocks)
        for (bj in 0 until blocks) for (bi in 0 until blocks) {
            val b = bj * blocks + bi
            first[b] = used
            for (j in bj * per until min(n, (bj + 1) * per)) for (i in bi * per until min(n, (bi + 1) * per)) {
                val a = j * row + i
                if (coarse) {
                    if (i % 2 != 0 || j % 2 != 0) continue
                    val right = a + 2
                    val top = a + 2 * row
                    val end = top + 2
                    // Preserve EVERY boundary sample so neighboring LODs meet at the same height.
                    if (i % per != 0 && j % per != 0 && (i+2) % per != 0 && (j+2) % per != 0) {
                        triangle(a, right, end); triangle(a, end, top)
                    } else {
                        val mid = a + row + 1
                        fun edge(p: Int, q: Int, split: Boolean) {
                            if (split) {
                                triangle(mid,p,(p+q)/2); triangle(mid,(p+q)/2,q)
                            } else triangle(mid,p,q)
                        }
                        edge(a,right,j % per == 0); edge(right,end,(i+2) % per == 0)
                        edge(end,top,(j+2) % per == 0); edge(top,a,i % per == 0)
                    }
                    continue
                }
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
