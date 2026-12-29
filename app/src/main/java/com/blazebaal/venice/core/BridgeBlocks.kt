// Where a bridge stops a boat: its abutments and the low ends of its arch, as oriented boxes in the water. The
// vaporetti's routes go round them (core/Navigator), so a route passes under the arch, never through the steps.
package com.blazebaal.venice.core

import kotlin.math.*

object BridgeBlocks {
    /** underside heights below this (m above the water) are solid for a boat. What passes nearest the low ends of an arch is
     *  the hull's side, not the cabin's roof, which stands in from it: with 1.7 m the real arches (tools/bridges), lower
     *  at their ends than the old models, shut canals a launch does pass */
    const val HEADROOM = 1.35f
    private const val NB = 48
    /** a boat's way through is at least this wide under any bridge, or as wide as its canal (m) */
    private const val WAY = 5f
    /** canals up to this wide: no abutments in the water at all (m) */
    private const val NARROW = 7.5f

    /** a bridge mesh without the triangles that reach down towards the water (its piles): a walkway hung high over a
     *  water gate (bridges.txt's 8th field lifts it) */
    fun withoutPiles(d: FloatArray): FloatArray {
        val n = d.size / STRIDE; if (n % 3 != 0) return d
        val out = FloatArray(d.size); var o = 0
        for (t in 0 until n / 3) {
            val b = t * 3 * STRIDE
            if (min(d[b + 2], min(d[b + STRIDE + 2], d[b + 2 * STRIDE + 2])) < 0.3f) continue
            System.arraycopy(d, b, out, o, 3 * STRIDE); o += 3 * STRIDE
        }
        return out.copyOf(o)
    }

    /** the span of a bridge and the most headroom under it, over the middle of its water: x, y, rotation, half length,
     *  half width, metres above the water (core/JobRules.RouteFit: tall boats) */
    fun headroom(d: FloatArray, x: Float, y: Float, rot: Float, sx: Float, sy: Float, sz: Float, z0: Float): FloatArray? {
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var hw = 0f; var i = 0
        while (i + 2 < d.size) { minX = min(minX, d[i]); maxX = max(maxX, d[i]); hw = max(hw, abs(d[i + 1])); i += STRIDE }
        if (maxX - minX < 0.5f) return null
        val lo = FloatArray(NB) { Float.MAX_VALUE }; val span = maxX - minX; i = 0
        while (i + 2 < d.size) { val k = ((d[i] - minX) / span * (NB - 1)).roundToInt().coerceIn(0, NB - 1); lo[k] = min(lo[k], d[i + 2]); i += STRIDE }
        var top = -Float.MAX_VALUE
        for (k in NB / 4..NB * 3 / 4) if (lo[k] < Float.MAX_VALUE) top = max(top, lo[k] * sz + z0)
        val mid = (minX + maxX) / 2f * sx
        return floatArrayOf(x + cos(rot) * mid, y + sin(rot) * mid, rot, span * abs(sx) / 2f, hw * sy, top)
    }

    /** d: the bridge mesh (STRIDE floats a vertex), placed at x, y, rotation rot, stretched sx, sy, sz with the vertical
     *  offset z0; boxes (x, y, rotation, half length, half width) appended to out. skew: metres along the bridge for each
     *  metre across it, for one that crosses its canal at an angle (its ends run with the banks) */
    fun blocks(d: FloatArray, x: Float, y: Float, rot: Float, sx: Float, sy: Float, sz: Float, z0: Float, out: MutableList<FloatArray>, skew: Float = 0f, water: (Float, Float) -> Boolean = { _, _ -> true }) {
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var hw = 0f
        var i = 0
        while (i + 2 < d.size) { minX = min(minX, d[i]); maxX = max(maxX, d[i]); hw = max(hw, abs(d[i + 1])); i += STRIDE }
        if (maxX - minX < 0.5f) return
        val lo = FloatArray(NB) { Float.MAX_VALUE }
        val span = maxX - minX
        i = 0
        while (i + 2 < d.size) { val k = ((d[i] - minX) / span * (NB - 1)).roundToInt().coerceIn(0, NB - 1); lo[k] = min(lo[k], d[i + 2]); i += STRIDE }
        for (k in 0 until NB) if (lo[k] == Float.MAX_VALUE) lo[k] = if (k > 0) lo[k - 1] else 0f
        val c = cos(rot); val s = sin(rot)
        val bin = span / NB
        // a bin is passable when the underside clears the boats; when the model is so low nothing passes, the middle
        // 40 % stays open anyway (the real bridge is passed by the line, the model is only an approximation)
        val open = BooleanArray(NB) { lo[it] * sz + z0 >= HEADROOM }
        // which bins are over water (the span runs onto the quays at both ends)
        val wet = BooleanArray(NB) { val m = (minX + (it + 0.5f) * bin) * sx; water(x + c * m, y + s * m) }
        var w0 = -1; var w1 = -1; for (k in 0 until NB) if (wet[k]) { if (w0 < 0) w0 = k; w1 = k }
        if (w0 >= 0) {
            var openWet = 0; for (k in w0..w1) if (open[k]) openWet++
            // too low everywhere over the water for the model to be right: the middle 40 % of the water stays open
            if (openWet < (w1 - w0 + 1) * 0.3f) { val mid = (w0 + w1) / 2f; val half = max(1f, (w1 - w0 + 1) * 0.2f); for (k in 0 until NB) open[k] = abs(k - mid) <= half }
        }
        // the small rii are 4-6 m wide: an arch's low ends on both sides left less than a boat's beam in the middle
        // over a rio this narrow the arch stands on the banks, and those stop the boat already: a box as wide as the bridge
        // only stuck out into the canal wherever it crosses at an angle or on a bend
        if (w0 >= 0) {
            // measured straight across the canal, not along the bridge
            val m = (minX + ((w0 + w1) / 2 + 0.5f) * bin) * sx; val mx = x + c * m; val my = y + s * m; var narrow = Float.MAX_VALUE
            for (a in 0 until 12) {
                val ux = cos(a * PI.toFloat() / 12f); val uy = sin(a * PI.toFloat() / 12f); var len = 0f
                for (sg in intArrayOf(-1, 1)) { var d = 0.25f; while (d < NARROW + 1f && water(mx + ux * d * sg, my + uy * d * sg)) d += 0.25f; len += d }
                narrow = min(narrow, len)
            }
            if (narrow < NARROW) return
        }
        if (w0 >= 0) {
            var a = -1; var b = -1; var r = w0
            while (r <= w1) { if (!open[r]) { r++; continue }; var e = r; while (e < w1 && open[e + 1]) e++; if (a < 0 || e - r > b - a) { a = r; b = e }; r = e + 1 }
            if (a < 0) { a = (w0 + w1) / 2; b = a; open[a] = true }
            val need = min(w1 - w0 + 1, ceil(WAY / (bin * abs(sx))).toInt())
            while (b - a + 1 < need) {
                // the side with more water left first: the way ends up in the middle of the canal
                if (a > w0 && (b >= w1 || a - w0 >= w1 - b)) a-- else b++
                open[a] = true; open[b] = true
            }
        }
        var k = 0
        while (k < NB) {
            if (open[k]) { k++; continue }
            var e = k; while (e + 1 < NB && !open[e + 1]) e++
            val a = (minX + k * bin) * sx; val b = (minX + (e + 1) * bin) * sx
            val mid = (a + b) / 2f
            if (abs(skew) < 0.05f) out.add(floatArrayOf(x + c * mid, y + s * mid, rot, (b - a) / 2f, hw * sy + 0.5f))
            else { val h = hw * sy; for (q in -1..1) { val v = q * h * 2f / 3f; val u = mid + skew * v; val e = h / 3f + if (q == 0) 0.05f else 0.25f; val w = v + q * 0.2f; out.add(floatArrayOf(x + c * u - s * w, y + s * u + c * w, rot, (b - a) / 2f, e)) } }
            k = e + 1
        }
    }
}
