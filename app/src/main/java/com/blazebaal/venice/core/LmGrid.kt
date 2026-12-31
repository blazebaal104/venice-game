// A landmark's height (roof, domes, the campanile) on a 1.5 m grid: the camera keeps out of it, and no berth is given inside one (core/BerthBake).
package com.blazebaal.venice.core

import kotlin.math.*

class LmGrid(val x0: Float, val y0: Float, val w: Int, val h: Int, val z: FloatArray) {
    fun top(x: Float, y: Float): Float {
        val i = ((x - x0) / CELL).toInt(); val j = ((y - y0) / CELL).toInt()
        return if (x < x0 || y < y0 || i >= w || j >= h) -100f else z[j * w + i]
    }
    companion object {
        const val CELL = 1.5f
        fun of(d: FloatArray, x: Float, y: Float, rot: Float): LmGrid {
            val c = cos(rot); val s = sin(rot)
            val n = d.size / STRIDE
            val wx = FloatArray(n); val wy = FloatArray(n)
            var ax = Float.MAX_VALUE; var ay = Float.MAX_VALUE; var bx = -Float.MAX_VALUE; var by = -Float.MAX_VALUE
            for (k in 0 until n) { val lx = d[k * STRIDE]; val ly = d[k * STRIDE + 1]; wx[k] = x + lx * c - ly * s; wy[k] = y + lx * s + ly * c
                ax = min(ax, wx[k]); ay = min(ay, wy[k]); bx = max(bx, wx[k]); by = max(by, wy[k]) }
            val w = ((bx - ax) / CELL).toInt() + 1; val h = ((by - ay) / CELL).toInt() + 1
            val z = FloatArray(w * h) { -100f }
            // every triangle fills the cells under its outline with its highest point (conservative: the camera
            // would rather stop a little early than see inside)
            var t = 0
            while (t + 2 < n) {
                val z3 = maxOf(d[t * STRIDE + 2], d[(t + 1) * STRIDE + 2], d[(t + 2) * STRIDE + 2])
                val i0 = ((minOf(wx[t], wx[t + 1], wx[t + 2]) - ax) / CELL).toInt(); val i1 = ((maxOf(wx[t], wx[t + 1], wx[t + 2]) - ax) / CELL).toInt()
                val j0 = ((minOf(wy[t], wy[t + 1], wy[t + 2]) - ay) / CELL).toInt(); val j1 = ((maxOf(wy[t], wy[t + 1], wy[t + 2]) - ay) / CELL).toInt()
                if ((i1 - i0) * (j1 - j0) < 4000) for (j in j0..j1) for (i in i0..i1) { val k = j * w + i; if (z3 > z[k]) z[k] = z3 }
                t += 3
            }
            return LmGrid(ax, ay, w, h, z)
        }
    }
}
