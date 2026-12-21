// The same static collision boxes for the rendered Arsenale gate and the headless navigation audit.
package com.blazebaal.venice.core

import kotlin.math.*

object ArsenaleGateCollision {
    const val X = 997.1f; const val Y = 509.0f
    val ROT = Math.toRadians(-13.85).toFloat()
    const val OFF = -1.9f
    const val HALF_LEN = 38f; const val THICK = 1.2f
    const val SPAN = 11f; const val CROWN = 4.6f
    private val radius = (SPAN * SPAN + CROWN * CROWN) / (2 * CROWN)
    fun arch(x: Float): Float = if (abs(x) >= SPAN) -1f else CROWN - radius + sqrt(radius * radius - x * x)

    fun blocks(out: MutableList<FloatArray>) {
        var free = 0f
        while (free < SPAN && arch(free) >= 1.7f) free += 0.1f
        val c = cos(ROT); val s = sin(ROT); val ox = X - s * OFF; val oy = Y + c * OFF
        for (sd in floatArrayOf(-1f, 1f)) {
            val mid = sd * (free + HALF_LEN) / 2
            out.add(floatArrayOf(ox + c * mid, oy + s * mid, ROT, (HALF_LEN - free) / 2, THICK / 2 + 0.4f))
            val run = ((5.4f - 1.1f) / 0.18f).toInt() * 0.3f
            val sm = sd * (31.2f + run / 2); val walkY = -OFF
            out.add(floatArrayOf(ox + c * sm - s * walkY, oy + s * sm + c * walkY, ROT, run / 2 + 0.4f, 2.5f / 2 + 0.3f))
        }
    }
}
