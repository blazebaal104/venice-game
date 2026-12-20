package com.blazebaal.venice.core

/** A cache hit must never shorten the preset's reuse interval in normal motion.
 * Invalid camera state is handled by the caller before sampling the mirror. */
object MirrorSchedule {
    fun due(simple: Boolean, reuse: Int, age: Int, elapsedNs: Long, move: Float, turn: Float): Boolean {
        if (move > 4.5f || turn > 0.075f) return true
        val moving = if (simple) move > 0.5f || turn > 0.02f else move > 0.35f || turn > 0.012f
        val eligible = age >= 2 || (moving && (simple || age >= reuse))
        return eligible && elapsedNs >= (if (simple) 48_000_000L else 32_000_000L)
    }
}
