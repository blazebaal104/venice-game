// Hydraulic trim tabs (the workshop's "trim_tabs"): two stainless plates hinged on the bottom edge of the transom, left and right of the motor, each pushed down by a
// hydraulic ram that hangs from a bracket higher up on the transom, with its hose going through the hull. Measures as in the makers' instructions (Bennett): the plate's
// inner edge at least 20 cm from the motor's middle, its outer one 8-10 cm in from the chine, about 20 degrees of travel, a little above flush when it is all the way in.
//
// Three things here, all pure: where they go on each hull (FITS, read off the hull's own mesh; baker/TabTests holds them against hull, ladder and every motor),
// the parts and where each one is for a given travel (the plate turns on its hinge, the barrel swings on its bracket, the rod slides out of it: one linkage, no
// part moves on its own), and what they are told to do ([want]) - there are no buttons: they follow the motor's trim and level the boat by themselves.
package com.blazebaal.venice.core

import kotlin.math.*

object TrimTabs {
    const val ID = "trim_tabs"
    /** all the way in: a touch above the line of the bottom; all the way down (rad, trailing edge down) */ const val IN = -0.05f; const val DOWN = 0.35f
    /** where "flush" is on the travel 0..1 */ const val FLUSH = -IN / (DOWN - IN)
    fun angle(t: Float) = IN + (DOWN - IN) * t.coerceIn(0f, 1f)

    /** on one hull, metres in the hull's own frame: the transom's [x], the hinge from ([y0], [z0]) inboard to ([y1], [z1]) outboard, the ram's upper pin at height [top] where the
     *  transom is at [topX], [out] along the hinge (0 inboard .. 1); the plate's [chord]; [mid]: the hull's middle, for the boats drawn about it */
    class Fit(val x: Float, val y0: Float, val z0: Float, val y1: Float, val z1: Float, val top: Float, val mid: Float, val chord: Float = 0.23f, val out: Float = 0.5f, val topX: Float = x)
    val FITS = mapOf(
        "starter" to Fit(0f, 0.47f, -0.139f, 0.765f, -0.066f, 0.155f, 2.747f, chord = 0.21f, out = 0.62f),
        "topetta" to Fit(-2.710f, 0.23f, -0.072f, 0.53f, -0.072f, 0.205f, 0.123f, chord = 0.21f, out = 0.28f),
        "cofano" to Fit(-2.572f, 0.34f, -0.182f, 0.66f, -0.088f, 0.170f, -0.024f, topX = -2.622f),
        "topa" to Fit(-3.408f, 0.25f, -0.012f, 0.58f, -0.012f, 0.275f, 0.139f),
        "montauk" to Fit(-2.548f, 0.38f, -0.060f, 0.74f, -0.050f, 0.235f, 0.038f, topX = -2.555f),
        "selemar" to Fit(-2.752f, 0.44f, -0.152f, 0.80f, -0.039f, 0.200f, 0.033f),
        "barchino" to Fit(-2.456f, 0.38f, -0.079f, 0.70f, -0.021f, 0.225f, 0.123f, topX = -2.463f),
        "adriatic" to Fit(-2.802f, 0.40f, -0.172f, 0.72f, -0.036f, 0.190f, 0.063f),
        "shadow" to Fit(-2.752f, 0.46f, -0.141f, 0.82f, -0.016f, 0.215f, -0.006f),
        "asmarine" to Fit(-2.851f, 0.46f, -0.151f, 0.84f, -0.026f, 0.135f, -0.200f),
        "keylargo" to Fit(-3.626f, 0.50f, -0.284f, 0.92f, -0.151f, 0.055f, 0.142f, chord = 0.28f),
        "albatro" to Fit(-3.901f, 0.20f, -0.222f, 0.50f, 0.014f, 0.215f, 0.187f, chord = 0.175f, out = 0.45f))
    fun of(boat: String): Fit? = FITS[boat]

    // ------------------------------------------------------------------ the linkage
    /** the barrel's length and the rod's, m; how high over the plate the lower pin is, how far back along it */ const val BARREL = 0.150f; const val PIN_UP = 0.030f
    private const val STAND = 0.034f       // the upper pin off the transom
    /** where the rod is fixed: this much of the chord */ private const val BACK = 0.60f
    /** rod long enough to stay inside the barrel all the way out */ fun rod(f: Fit) = reach(f, 1f) - BARREL + 0.035f
    private fun upper(f: Fit, o: FloatArray) { val s = f.out; o[0] = f.topX - STAND; o[1] = f.y0 + (f.y1 - f.y0) * s; o[2] = f.top }
    /** the lower pin at travel [t] */
    private fun lower(f: Fit, t: Float, o: FloatArray) {
        // hinge line u, straight aft a, n = up square to both; the plate turned by d: aft' = a cos d - n sin d
        val dy = f.y1 - f.y0; val dz = f.z1 - f.z0; val l = hypot(dy, dz); val ny = -dz / l; val nz = dy / l; val d = angle(t); val c = cos(d); val s = sin(d); val b = f.chord * BACK
        o[0] = f.x - b * c - PIN_UP * s; val up = PIN_UP * c - b * s
        o[1] = f.y0 + dy * f.out + ny * up; o[2] = f.z0 + dz * f.out + nz * up
    }
    /** pin to pin at travel [t], m */
    fun reach(f: Fit, t: Float): Float { val a = FloatArray(3); val b = FloatArray(3); upper(f, a); lower(f, t, b); return sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2)) }

    /** matrices (column by column) in the hull's metres for the side [side] (+1 port) at travel [t]: the plate (its origin the hinge's middle, x aft, y outboard, z up), the barrel
     *  (origin the upper pin, z along it downwards) and the rod (origin the lower pin, z up into the barrel) */
    fun plate(f: Fit, side: Float, t: Float, o: FloatArray) {
        val dy = f.y1 - f.y0; val dz = f.z1 - f.z0; val l = hypot(dy, dz); val d = angle(t); val c = cos(d); val s = sin(d); val ny = -dz / l; val nz = dy / l
        // x: aft along the plate, y: outboard along the hinge, z: the plate's upper face
        set(o, -c, -ny * s * side, -nz * s, 0f, dy / l * side, dz / l, -s, ny * c * side, nz * c, f.x, (f.y0 + dy / 2f) * side, f.z0 + dz / 2f)
    }
    private fun along(from: FloatArray, to: FloatArray, side: Float, o: FloatArray) {
        var zx = to[0] - from[0]; var zy = (to[1] - from[1]) * side; var zz = to[2] - from[2]; val l = sqrt(zx * zx + zy * zy + zz * zz); zx /= l; zy /= l; zz /= l
        // y: across the boat, squared to z; x = y x z
        val k = zy; var yx = -k * zx; var yy = 1f - k * zy; var yz = -k * zz; val m = sqrt(yx * yx + yy * yy + yz * yz); yx /= m; yy /= m; yz /= m
        set(o, yy * zz - yz * zy, yz * zx - yx * zz, yx * zy - yy * zx, yx, yy, yz, zx, zy, zz, from[0], from[1] * side, from[2])
    }
    fun barrel(f: Fit, side: Float, t: Float, o: FloatArray) { val a = FloatArray(3); val b = FloatArray(3); upper(f, a); lower(f, t, b); along(a, b, side, o) }
    fun rod(f: Fit, side: Float, t: Float, o: FloatArray) { val a = FloatArray(3); val b = FloatArray(3); upper(f, a); lower(f, t, b); along(b, a, side, o) }
    private fun set(o: FloatArray, a: Float, b: Float, c: Float, d: Float, e: Float, f: Float, g: Float, h: Float, i: Float, x: Float, y: Float, z: Float) {
        o[0] = a; o[1] = b; o[2] = c; o[3] = 0f; o[4] = d; o[5] = e; o[6] = f; o[7] = 0f; o[8] = g; o[9] = h; o[10] = i; o[11] = 0f; o[12] = x; o[13] = y; o[14] = z; o[15] = 1f
    }

    // ------------------------------------------------------------------ the parts (metres, each in its own frame)
    private val INOX = floatArrayOf(0.66f, 0.68f, 0.70f); private val CHROME = floatArrayOf(0.80f, 0.82f, 0.84f); private val BLACK = floatArrayOf(0.045f, 0.045f, 0.05f); private val BRONZE = floatArrayOf(0.42f, 0.43f, 0.45f)
    private const val SHEET = -1.72f; private const val DARK = -1.45f
    /** the plate: the sheet, its two edges folded up, the hinge's knuckles that turn with it, and the clevis the rod is pinned to */
    fun plateMesh(f: Fit): FloatArray {
        val o = BoatDress.Out(); val w = hypot(f.y1 - f.y0, f.z1 - f.z0) / 2f; val c = f.chord; val at = (f.out - 0.5f) * 2f * w
        BoatDress.box(o, c / 2f + 0.004f, 0f, 0f, c / 2f - 0.004f, w, 0.0022f, SHEET, INOX)
        for (s in floatArrayOf(-1f, 1f)) BoatDress.box(o, c / 2f + 0.012f, s * (w - 0.0015f), 0.008f, c / 2f - 0.014f, 0.0015f, 0.008f, SHEET, INOX)
        var k = 0; val n = 9; while (k < n) { if (k % 2 == 1) { val a = -w + 2f * w * k / n; BoatDress.rod(o, 0f, a + 0.0015f, 0f, 0f, a + 2f * w / n - 0.0015f, 0f, 0.0062f, SHEET, INOX, 8) }; k++ }
        // the clevis: a foot, two cheeks, the pin through them
        val b = c * BACK; BoatDress.box(o, b, at, 0.0042f, 0.026f, 0.019f, 0.002f, SHEET, BRONZE)
        for (s in floatArrayOf(-1f, 1f)) BoatDress.box(o, b, at + s * 0.0135f, 0.021f, 0.011f, 0.0025f, 0.018f, SHEET, BRONZE)
        BoatDress.rod(o, b, at - 0.019f, PIN_UP, b, at + 0.019f, PIN_UP, 0.0045f, -1.85f, CHROME, 8)
        for (q in floatArrayOf(-0.018f, 0.018f)) for (s in floatArrayOf(-1f, 1f)) BoatDress.box(o, b + q, at + s * 0.006f, 0.007f, 0.003f, 0.003f, 0.0012f, -1.85f, CHROME)
        return o.result()
    }
    /** the ram's body: black, a steel collar at each end, the eye it hangs by */
    fun barrelMesh(): FloatArray {
        val o = BoatDress.Out(); BoatDress.rod(o, 0f, 0f, 0.016f, 0f, 0f, BARREL - 0.010f, 0.0195f, -1.55f, BLACK, 14)
        BoatDress.rod(o, 0f, 0f, 0.012f, 0f, 0f, 0.026f, 0.0215f, -1.8f, INOX, 14); BoatDress.rod(o, 0f, 0f, BARREL - 0.018f, 0f, 0f, BARREL, 0.0215f, -1.8f, INOX, 14)
        cap(o, BARREL, 0.0215f, 1f, INOX); cap(o, BARREL + 0.0005f, 0.0125f, 1f, BLACK); cap(o, 0.012f, 0.0215f, -1f, INOX)
        BoatDress.rod(o, 0f, -0.009f, 0f, 0f, 0.009f, 0f, 0.0125f, -1.8f, INOX, 10); BoatDress.box(o, 0f, 0f, 0.008f, 0.0085f, 0.0085f, 0.008f, -1.8f, INOX)
        return o.result()
    }
    /** the rod, chromed, with its eye at the lower pin */
    fun rodMesh(f: Fit): FloatArray { val o = BoatDress.Out(); BoatDress.rod(o, 0f, 0f, 0.006f, 0f, 0f, rod(f), 0.0085f, -1.93f, CHROME, 10); BoatDress.rod(o, 0f, -0.0095f, 0f, 0f, 0.0095f, 0f, 0.0115f, -1.8f, INOX, 10); return o.result() }
    private fun cap(o: BoatDress.Out, z: Float, r: Float, up: Float, c: FloatArray) { val n = 14; for (i in 0 until n) { val a = i * 2f * PI.toFloat() / n * up; val b = (i + 1) * 2f * PI.toFloat() / n * up
        o.put(0f, 0f, z, 0f, 0f, up, 0f, 0f, -1.7f, c[0], c[1], c[2]); o.put(cos(a) * r, sin(a) * r, z, 0f, 0f, up, 0f, 0f, -1.7f, c[0], c[1], c[2]); o.put(cos(b) * r, sin(b) * r, z, 0f, 0f, up, 0f, 0f, -1.7f, c[0], c[1], c[2]) } }

    /** what never moves, both sides, in the hull's metres times [k]: the hinge's strip and its knuckles, the bracket, the hose and its fitting through the transom */
    fun still(f: Fit, k: Float): FloatArray {
        val o = BoatDress.Out(); val dy = f.y1 - f.y0; val dz = f.z1 - f.z0; val w = hypot(dy, dz) / 2f; val uy = dy / (2f * w); val uz = dz / (2f * w); val my = f.y0 + dy / 2f; val mz = f.z0 + dz / 2f
        // a slab against the transom, its long side along the hinge: from a to b along u, h0..h1 over it, t thick
        fun slab(a: Float, b: Float, h0: Float, h1: Float, x0: Float, x1: Float, code: Float, c: FloatArray) {
            fun p(x: Float, u: Float, h: Float) = floatArrayOf(x, my + uy * u - uz * h, mz + uz * u + uy * h)
            fun q(a0: FloatArray, a1: FloatArray, a2: FloatArray, a3: FloatArray) { val e = FloatArray(3) { a1[it] - a0[it] }; val g = FloatArray(3) { a3[it] - a0[it] }; val n = floatArrayOf(e[1] * g[2] - e[2] * g[1], e[2] * g[0] - e[0] * g[2], e[0] * g[1] - e[1] * g[0]); val l = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]); for (i in 0..2) n[i] /= l; BoatDress.quad(o, arrayOf(a0, a1, a2, a3), n, null, code, c) }
            q(p(x1, a, h0), p(x1, a, h1), p(x1, b, h1), p(x1, b, h0)); q(p(x0, a, h1), p(x0, b, h1), p(x1, b, h1), p(x1, a, h1)); q(p(x0, a, h0), p(x1, a, h0), p(x1, b, h0), p(x0, b, h0))
            q(p(x0, a, h0), p(x0, a, h1), p(x1, a, h1), p(x1, a, h0)); q(p(x0, b, h0), p(x1, b, h0), p(x1, b, h1), p(x0, b, h1)) }
        slab(-w, w, -0.007f, 0.034f, f.x + 0.012f, f.x - 0.0025f, SHEET, INOX)
        for (i in 0 until 5) { val u = -w * 0.86f + 2f * w * 0.86f * i / 4f; slab(u - 0.004f, u + 0.004f, 0.020f, 0.028f, f.x, f.x - 0.0045f, -1.85f, CHROME) }
        for (i in 0 until 9 step 2) { val a = -w + 2f * w * i / 9f; val b = a + 2f * w / 9f; BoatDress.rod(o, f.x, my + uy * a, mz + uz * a, f.x, my + uy * b, mz + uz * b, 0.0062f, SHEET, INOX, 8) }
        // the upper bracket: a plate on the transom, two cheeks, the pin; four screws
        val u = FloatArray(3); upper(f, u); val tx = f.topX
        BoatDress.box(o, tx + 0.004f, u[1], u[2], 0.008f, 0.030f, 0.036f, SHEET, BRONZE)
        for (s in floatArrayOf(-1f, 1f)) { BoatDress.box(o, tx - STAND / 2f - 0.005f, u[1] + s * 0.0145f, u[2], STAND / 2f + 0.009f, 0.0028f, 0.015f, SHEET, BRONZE); for (h in floatArrayOf(-0.027f, 0.027f)) BoatDress.box(o, tx - 0.0055f, u[1] + s * 0.021f, u[2] + h, 0.002f, 0.0038f, 0.0038f, -1.85f, CHROME) }
        BoatDress.rod(o, u[0], u[1] - 0.020f, u[2], u[0], u[1] + 0.020f, u[2], 0.0048f, -1.85f, CHROME, 8)
        // the hose: out of the ram's head, a loop up and back in through the hull, a cap round the hole
        val hz = u[2] + 0.075f; val p = Array(7) { i -> val t = i / 6f; val a = PI.toFloat() * t; floatArrayOf(u[0] - 0.012f - 0.030f * sin(a) + (tx + 0.012f - u[0]) * t * t, u[1] - 0.004f - 0.034f * t, u[2] + 0.010f + (hz - u[2] - 0.010f) * (1f - cos(a)) / 2f) }
        for (i in 0 until 6) BoatDress.rod(o, p[i][0], p[i][1], p[i][2], p[i + 1][0], p[i + 1][1], p[i + 1][2], 0.0052f, DARK, BLACK, 7)
        BoatDress.rod(o, tx + 0.004f, u[1] - 0.038f, hz, tx - 0.007f, u[1] - 0.038f, hz, 0.0125f, -1.6f, BLACK, 10)
        val step = PI.toFloat() / 5f
        for (i in 0 until 10) { val a = i * step; val b = a + step; val py = floatArrayOf(0f, cos(b), cos(a)); val pz = floatArrayOf(0f, sin(b), sin(a))
            for (q in 0..2) o.put(tx - 0.007f, u[1] - 0.038f + py[q] * 0.0125f, hz + pz[q] * 0.0125f, -1f, 0f, 0f, 0f, 0f, -1.6f, BLACK[0], BLACK[1], BLACK[2]) }
        // both sides, in the hull's units
        val one = o.result(); val out = FloatArray(one.size * 2); one.copyInto(out)
        var i = 0; while (i < one.size) { out[i] *= k; out[i + 1] *= k; out[i + 2] *= k; i += 12 }
        // (mirrored: two corners change places, so the triangles keep facing outwards)
        i = 0; while (i < one.size) { for (v in 0..2) { val from = i + 12 * intArrayOf(0, 2, 1)[v]; val to = one.size + i + 12 * v; for (j in 0 until 12) out[to + j] = one[from + j]; for (j in 0..2) out[to + j] *= k; out[to + 1] = -out[to + 1]; out[to + 4] = -out[to + 4] }; i += 36 }
        return out
    }

    // ------------------------------------------------------------------ what they do
    /** what both are told for the motor's [trim] (-1 bow down .. +1 bow up): in from a little over the middle, all the way down with the bow down */
    fun byTrim(trim: Float): Float { val t = ((0.10f - trim) / 1.0f).coerceIn(0f, 1f); return t * t * (3f - 2f * t) * 0.35f + t * 0.65f }
    /** water running past them (or about to: the throttle is open): 0 at rest and astern */
    fun flow(surge: Float, throttle: Float): Float { val v = ((surge - 0.6f) / 2.4f).coerceIn(0f, 1f); val g = if (surge > -0.3f) ((throttle - 0.08f) / 0.2f).coerceIn(0f, 1f) else 0f; return max(v * v * (3f - 2f * v), g) }
    /** the travel one side is told, 0..1 (1 down). [low]: how far this side lies under the other (rad, smoothed): the low side goes down further, the high one comes in */
    fun want(trim: Float, surge: Float, throttle: Float, low: Float): Float {
        val f = flow(surge, throttle); if (surge < -0.3f) return 0f
        val lean = (abs(low) - 0.012f).coerceAtLeast(0f) * sign(low); val level = (lean * 9f).coerceIn(-0.7f, 0.7f) * ((surge - 2f) / 5f).coerceIn(0f, 1f)
        return (FLUSH * (1f - f) + f * (byTrim(trim) + level)).coerceIn(0f, 1f) }
    /** one step of a ram towards [want]: it sets off and stops softly and has a top speed (all the way in a second and a bit). [v]: at, speed */
    fun ram(v: FloatArray, i: Int, want: Float, dt: Float) { var left = dt; while (left > 0f) { val h = min(left, 1f / 120f); left -= h; val a = 90f * (want - v[i]) - 19f * v[i + 1]; v[i + 1] = (v[i + 1] + a * h).coerceIn(-1.0f, 1.0f); v[i] += v[i + 1] * h; if (v[i] < 0f) { v[i] = 0f; v[i + 1] = max(0f, v[i + 1]) } else if (v[i] > 1f) { v[i] = 1f; v[i + 1] = min(0f, v[i + 1]) } } }
}
