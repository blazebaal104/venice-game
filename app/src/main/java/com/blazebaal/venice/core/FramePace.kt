package com.blazebaal.venice.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Frame rates a display can actually show evenly.
 *
 * A frame rate only looks smooth when every frame stays on screen for the same whole number of refreshes. 90 fps on a
 * panel that only offers 60 and 120 Hz alternates 8.3 ms and 16.7 ms frames: it judders and feels worse than a steady
 * 60. So the rate the game holds is always a divisor of one of the display's modes, and the display is asked for the
 * mode that matches it (60 Hz for 60 fps: then vsync alone paces the frames, and the panel uses less power).
 */
object FramePace {
    /** the rates the game can hold, highest first */
    val RATES = intArrayOf(120, 90, 72, 60, 45, 40, 30)

    /** how many refreshes of [hz] one frame at [rate] lasts, or 0 when it isn't a whole number */
    fun multiple(hz: Float, rate: Int): Int {
        if (rate <= 0 || hz <= 0f) return 0
        val k = hz / rate
        val n = k.roundToInt()
        return if (n >= 1 && abs(k - n) < 0.03f * n) n else 0
    }

    /** the highest rate at or below [want] that some mode shows evenly; [want] itself when the modes are unknown */
    fun snap(want: Int, modes: FloatArray?): Int {
        if (modes == null || modes.isEmpty()) return want
        for (r in RATES) if (r <= want && modes.any { multiple(it, r) > 0 }) return r
        return want
    }

    /** the display mode (refresh rate) to ask for when holding [rate]: the lowest one that shows it evenly, or 0 */
    fun modeFor(rate: Int, modes: FloatArray?): Float {
        if (modes == null) return 0f
        var best = 0f
        for (m in modes) if (multiple(m, rate) > 0 && (best == 0f || m < best)) best = m
        return best
    }

    /** the display already refreshes at [rate]: waiting for vsync paces the frames, a CPU timer on top only drifts
     *  against it and now and then skips a refresh */
    fun vsyncPaced(displayHz: Float, rate: Int): Boolean = multiple(displayHz, rate) == 1
}
