// The lagoon's tide as the moon and the sun make it, from the three strongest waves at the Punta della Salute (M2, S2, K1, rounded):
// good for "is the water moving", not for a forecast - no wind, no pressure, no Mose. Pure.
package com.blazebaal.venice.core

import kotlin.math.*

object Tide {
    // half range (cm), period (h), how late it is against the epoch (h)
    private val W = arrayOf(doubleArrayOf(23.4, 12.4206012, 3.1), doubleArrayOf(13.8, 12.0, 9.4), doubleArrayOf(18.2, 23.9344696, 5.2))
    /** cm over the middle of the tide at [ms] */
    fun height(ms: Long): Float { val h = ms / 3_600_000.0; var s = 0.0; for (w in W) s += w[0] * cos(2 * PI * ((h - w[2]) / w[1])); return s.toFloat() }
    /** cm an hour, + coming in */
    fun flow(ms: Long): Float = (height(ms + 900_000L) - height(ms - 900_000L)) * 2f
    /** 0 slack water .. 1 running as hard as it does at springs */
    fun running(ms: Long) = (abs(flow(ms)) / 20f).coerceIn(0f, 1f)
    fun word(ms: Long): String { val f = flow(ms); return if (abs(f) < 4f) "stanca" else if (f > 0f) "crescente" else "calante" }
    /** how willing the fish are: moving water stirs them, a little rain helps, a downpour or a gale sends them down */
    fun mood(ms: Long, rain: Float, windKmh: Float) = (0.80f + 0.38f * running(ms) + (if (rain in 0.05f..0.45f) 0.08f else if (rain > 0.7f) -0.14f else 0f) - 0.12f * ((windKmh - 28f) / 25f).coerceIn(0f, 1f)).coerceIn(0.6f, 1.3f)
}
