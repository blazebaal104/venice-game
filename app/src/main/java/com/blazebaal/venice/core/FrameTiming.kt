package com.blazebaal.venice.core

/** Monotonic nanoseconds. Restart after a pause or rate change. A late frame never queues extra work. */
object FrameTiming {
    fun deadline(previous: Long, start: Long, now: Long, budget: Long, oldBudget: Long): Long {
        if (previous == 0L || budget != oldBudget || start - previous > budget)
            return maxOf(now, start + budget)
        val due = previous + budget
        return if (now > due + budget / 2 || due > now + budget * 2) now else due
    }
}
