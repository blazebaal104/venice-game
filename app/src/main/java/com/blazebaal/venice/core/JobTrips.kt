// Where a job sends you: a pickup and a drop whose routes exist for this very boat (width, bridges) and whose lengths BY
// WATER are in the job's range (assets/jobs/jobs.txt). Runs on a worker thread: planning takes a while on a phone.
package com.blazebaal.venice.core

import kotlin.math.*

class JobTrip(val a: CallPoint, val b: CallPoint, /** metres by water to the pickup, and from it to the drop */ val toA: Float, val run: Float, val special: Boolean)

object JobTrips {
    /** [pickups] / [drops]: names of call points, empty = any quay. Null when nothing fits (the caller says so) */
    fun pick(job: String, points: List<CallPoint>, pickupNames: List<String>, dropNames: List<String>, x: Float, y: Float, planner: RoutePlanner, rnd: java.util.Random): JobTrip? {
        val pickups = pickupNames - "*"; val drops = dropNames - "*"        // * = any quay
        val rule = JobRules.boats.getValue(job); val range = JobRules.ranges.getValue(job)
        fun named(n: List<String>) = if (n.isEmpty()) points.filter { it.kind == 0 } else points.filter { it.name in n }
        fun len(ax: Float, ay: Float, p: CallPoint): Float? = planner.routeFit(ax, ay, p.cx, p.cy, rule.beam, rule.air)?.let { RoutePlanner.length(it) }
        val special = rnd.nextFloat() < range.special
        val most = if (special) range.specialMax else range.max
        val pa = named(pickups).filter { hypot(it.cx - x, it.cy - y) < range.max }.toMutableList()
        java.util.Collections.shuffle(pa, rnd)
        // you are often standing at the depot already: that one is as good as any (no trip to it)
        for (a in (if (pickups.isEmpty()) pa else pa.sortedBy { hypot(it.cx - x, it.cy - y) }).take(14)) {
            if (Thread.currentThread().isInterrupted) return null
            val toA = if (hypot(a.cx - x, a.cy - y) < 12f) 0f else len(x, y, a) ?: continue
            if (toA > range.max || pickups.isEmpty() && toA < range.min) continue
            val pb = named(drops).filter { it.name != a.name && hypot(it.cx - a.cx, it.cy - a.cy) in range.min * 0.6f..most }.toMutableList()
            java.util.Collections.shuffle(pb, rnd)
            for (b in pb.take(10)) {
                val run = len(a.cx, a.cy, b) ?: continue
                if (run < range.min || run > most) continue
                return JobTrip(a, b, toA, run, special && run > range.max)
            }
        }
        return null
    }
}
