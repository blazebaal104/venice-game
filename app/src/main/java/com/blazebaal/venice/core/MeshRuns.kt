package com.blazebaal.venice.core

import kotlin.math.*

/**
 * A big model cut into runs of triangles, each with the ball that holds it, so that what lies behind the camera is not
 * drawn: a stretch of the west side is 450 m long and used to be drawn whole as long as any of it was in the picture (at
 * Piazzale Roma 300,000 triangles, 70 to 85 % of them outside it). The triangles stay in the order they have: which of
 * two that lie on each other is seen does not change.
 */
class MeshRuns private constructor(/** corners in all */ val count: Int, /** x y z r of every run */ val balls: FloatArray) {
    val size get() = balls.size / 4
    fun first(i: Int) = i * RUN * 3
    fun end(i: Int) = min(count, (i + 1) * RUN * 3)

    /** hands [draw] the stretches (first corner, how many) to draw under [model]: the runs [seen] (x, y, z, r in the world) wants. A run
     *  between two seen ones is drawn with them (another draw call costs more) */
    inline fun each(model: FloatArray, seen: (Float, Float, Float, Float) -> Boolean, draw: (Int, Int) -> Unit) {
        val k = widest(model); var from = -1; var to = -1
        for (i in 0 until size) {
            val o = i * 4; val x = balls[o]; val y = balls[o + 1]; val z = balls[o + 2]
            if (!seen(model[0] * x + model[4] * y + model[8] * z + model[12], model[1] * x + model[5] * y + model[9] * z + model[13], model[2] * x + model[6] * y + model[10] * z + model[14], balls[o + 3] * k)) continue
            if (from >= 0 && i - to > 2) { draw(first(from), end(to) - first(from)); from = -1 }
            if (from < 0) from = i; to = i
        }
        if (from >= 0) draw(first(from), end(to) - first(from))
    }

    companion object {
        /** triangles in a run */ const val RUN = 512
        /** the most a model stretches anything (columns 0..2) */
        fun widest(m: FloatArray): Float = sqrt(max(length2(m, 0), max(length2(m, 4), length2(m, 8))))
        private fun length2(m: FloatArray, c: Int) = m[c] * m[c] + m[c + 1] * m[c + 1] + m[c + 2] * m[c + 2]
        /** null: too small a model to be worth it. [a]: every corner of every triangle, [stride] numbers each, x y z first */
        fun of(a: FloatArray, stride: Int = STRIDE): MeshRuns? {
            val n = a.size / stride; if (n < RUN * 3 * 4) return null
            val per = RUN * 3; val b = FloatArray((n + per - 1) / per * 4)
            for (i in 0 until b.size / 4) {
                var x0 = Float.MAX_VALUE; var y0 = x0; var z0 = x0; var x1 = -x0; var y1 = -x0; var z1 = -x0; val end = min(n, (i + 1) * per)
                for (v in i * per until end) { val o = v * stride; x0 = min(x0, a[o]); x1 = max(x1, a[o]); y0 = min(y0, a[o + 1]); y1 = max(y1, a[o + 1]); z0 = min(z0, a[o + 2]); z1 = max(z1, a[o + 2]) }
                val x = (x0 + x1) / 2; val y = (y0 + y1) / 2; val z = (z0 + z1) / 2; var r = 0f
                for (v in i * per until end) { val o = v * stride; r = max(r, (a[o] - x).pow(2) + (a[o + 1] - y).pow(2) + (a[o + 2] - z).pow(2)) }
                b[i * 4] = x; b[i * 4 + 1] = y; b[i * 4 + 2] = z; b[i * 4 + 3] = sqrt(r) * 1.0001f + 0.001f
            }
            return MeshRuns(n, b)
        }
    }
}
