// A piece that has to move on its own, taken out of a mesh it was modelled into: the wheel out of a hull, a tiller, the propeller out of an outboard. Whole pieces
// only (what is welded to anything outside stays where it is). Boats that come with wheel_<model>.mesh and the like don't need it.
package com.blazebaal.venice.core

import kotlin.math.*

object BoatCut {
    private const val S = 12
    /** [m] without the pieces that lie wholly [inside], and those pieces; null: there is none */
    fun split(m: FloatArray, most: Int = 60000, inside: (Float, Float, Float) -> Boolean): Pair<FloatArray, FloatArray>? {
        val n = m.size / (3 * S); val inn = BooleanArray(n); var c = 0
        for (t in 0 until n) { val o = t * 36; if (inside(m[o], m[o + 1], m[o + 2]) && inside(m[o + 12], m[o + 13], m[o + 14]) && inside(m[o + 24], m[o + 25], m[o + 26])) { inn[t] = true; c++ } }
        if (c == 0) return null
        fun key(o: Int): Long = ((m[o] * 2000f).roundToInt().toLong() and 0x1fffff shl 42) or ((m[o + 1] * 2000f).roundToInt().toLong() and 0x1fffff shl 21) or ((m[o + 2] * 2000f).roundToInt().toLong() and 0x1fffff)
        val at = HashMap<Long, Int>(c * 4); val up = IntArray(n) { it }; fun root(i: Int): Int { var a = i; while (up[a] != a) { up[a] = up[up[a]]; a = up[a] }; return a }
        for (t in 0 until n) if (inn[t]) for (k in 0..2) { val q = key(t * 36 + k * 12); val w = at[q]; if (w == null) at[q] = t else up[root(t)] = root(w) }
        val bad = HashSet<Int>(); for (t in 0 until n) if (!inn[t]) for (k in 0..2) at[key(t * 36 + k * 12)]?.let { bad.add(root(it)) }
        var g = 0; for (t in 0 until n) if (inn[t]) { if (root(t) in bad) inn[t] = false else g++ }; if (g == 0 || g > most) return null
        val rest = FloatArray(m.size - g * 36); val out = FloatArray(g * 36); var a = 0; var b = 0
        for (t in 0 until n) if (inn[t]) { System.arraycopy(m, t * 36, out, b, 36); b += 36 } else { System.arraycopy(m, t * 36, rest, a, 36); a += 36 }
        return rest to out }
    /** the wheel of [w] (x, y, z, radius, tilt), with its hub: only if there is a rim in it */
    fun wheel(m: FloatArray, w: FloatArray): Pair<FloatArray, FloatArray>? { val ax = -cos(w[4]); val az = sin(w[4]); val r1 = w[3] + 0.035f
        val q = split(m) { x, y, z -> val dx = x - w[0]; val dy = y - w[1]; val dz = z - w[2]; val d = dx * ax + dz * az; val r = sqrt(max(0f, dx * dx + dy * dy + dz * dz - d * d)); r < r1 && d > -0.10f && d < 0.07f } ?: return null
        var far = 0; val p = q.second; var i = 0; while (i < p.size) { val dy = abs(p[i + 1] - w[1]); if (dy > w[3] * 0.8f) far++; i += S }; return if (far >= 6) q else null }
    /** the propeller of an outboard of [hp] (the bright blades about the hub) */
    fun prop(m: FloatArray, hp: Float): Pair<FloatArray, FloatArray>? { val h = Outboard.hub(hp); val r = Outboard.radius(hp) + 0.03f; return split(m) { x, y, z -> abs(x - h[0]) < 0.10f && hypot(y - h[1], z - h[2]) < r } }
}
