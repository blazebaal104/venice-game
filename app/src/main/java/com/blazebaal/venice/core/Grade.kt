// The colour grade of the final image by the time of day and the weather (docs/style-guide.md): warm and a little
// richer in the golden hour, cool at the blue hour, blue-grey with lifted shadows at night (never crushed to black),
// greyer and softer under rain and heavy cloud, neutral at noon. Seven numbers into the composite pass's existing
// maths (a gain, a lift and a saturation step on the same pixel): no texture, no extra pass. Pure.
package com.blazebaal.venice.core

import kotlin.math.*

object Grade {
    /** out: gain-1 r g b, lift r g b, saturation-1 */
    fun of(sunElev: Float, night: Float, rain: Float, cloud: Float, out: FloatArray) {
        fun band(x: Float, a: Float, b: Float, c: Float, d: Float) = when { x <= a || x >= d -> 0f; x < b -> (x - a) / (b - a); x <= c -> 1f; else -> (d - x) / (d - c) }
        val golden = band(sunElev, -1f, 2f, 9f, 16f)            // sun low and warm
        val blue = band(sunElev, -9f, -6f, -2f, 1f)              // after sunset / before sunrise
        val n = night.coerceIn(0f, 1f)
        val grey = (0.6f * rain + 0.4f * max(0f, cloud - 0.55f) / 0.45f).coerceIn(0f, 1f)
        var gr = 0.06f * golden - 0.03f * blue - 0.02f * n - 0.02f * grey
        var gg = 0.012f * golden + 0f * blue + 0f * n - 0.01f * grey
        var gb = -0.05f * golden + 0.05f * blue + 0.04f * n + 0.01f * grey
        val lr = 0.004f * blue + 0.006f * n; val lg = 0.006f * blue + 0.008f * n; val lb = 0.012f * blue + 0.014f * n
        val sat = 0.06f * golden - 0.02f * blue - 0.10f * n - 0.12f * grey
        out[0] = gr; out[1] = gg; out[2] = gb; out[3] = lr; out[4] = lg; out[5] = lb; out[6] = sat
    }
}
