// Rain and what it leaves: how soaked the city is, and where it stays dry (under a bridge). Plain sums, no Android: the
// tests check them; the shaders use them (render/Shaders: soak, shed).
package com.blazebaal.venice.core

import kotlin.math.*

object Shelter {
    /** how soaked the city ends up in a rain of this intensity (0..1): a drizzle doesn't leave the pools a downpour does */
    fun soaked(rain: Float) = if (rain <= 0.01f) 0f else (0.62f + 0.55f * rain).coerceAtMost(1f)
    /** the wetness [dt] seconds on: it takes about half a minute to soak, and some four minutes to dry. Dry is 0, not nearly 0 */
    fun wetness(wet: Float, rain: Float, dt: Float): Float { val to = soaked(rain); val w = wet + (to - wet) * (1f - exp(-dt * (if (to > wet) 0.08f else 0.015f))); return if (to == 0f && w < 0.02f) 0f else w }
    /** a bridge's underside [lo] (heights along the span) as a parabola: its height in the middle, and how much lower the ends are. Never above the stone in the middle third */
    fun arch(lo: FloatArray): FloatArray {
        val n = lo.size; val a = n / 3; val b = n - a; var mid = 0f; for (i in a until b) mid += lo[i]; mid /= (b - a)
        var sx = 0f; var sy = 0f; for (i in lo.indices) { val t = 2f * i / (n - 1) - 1f; val q = t * t; sx += q * q; sy += q * (mid - lo[i]) }
        return floatArrayOf(mid, max(0f, sy / max(1e-4f, sx)))
    }
    /** is (x, y, z) out of the rain: the shaders' shed(), for the tests. A: x, y, cos, sin ; B: half length, half width, underside in the middle, drop at the ends */
    fun under(a: FloatArray, b: FloatArray, x: Float, y: Float, z: Float): Boolean { if (b[0] <= 0f) return false
        val dx = x - a[0]; val dy = y - a[1]; val lx = abs(dx * a[2] + dy * a[3]); val ly = abs(dy * a[2] - dx * a[3]); val t = lx / b[0]
        return t < 1f && ly < b[1] - 0.15f && z < b[2] - b[3] * t * t }
}
