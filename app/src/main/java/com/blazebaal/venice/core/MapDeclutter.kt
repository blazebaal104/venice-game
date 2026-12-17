// Map label / marker declutter, pure Kotlin so the phone, the JVM preview and LogicTests all
// run the exact same placement. Zoom `z` is dp per metre (mapScale / density): whole Venice
// ~0.1, a sestiere ~0.45, a calle ~2, max 8.
package com.blazebaal.venice.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

object MapDeclutter {
    /** a label candidate in screen px; rect is centred on (x, y) with the given size */
    class Cand(val id: Int, val x: Float, val y: Float, val w: Float, val h: Float, val prio: Int)

    /** Greedy collision-free placement: highest priority first (ties: input order), a candidate
     *  is kept only if its padded rect overlaps no already-kept rect. Returns kept ids. */
    fun place(cands: List<Cand>, pad: Float): Set<Int> {
        val kept = ArrayList<Cand>()
        val out = HashSet<Int>()
        for (c in cands.sortedWith(compareByDescending<Cand> { it.prio }.thenBy { it.id })) {
            var clash = false
            for (k in kept) {
                if (abs(c.x - k.x) * 2 < c.w + k.w + pad * 2 && abs(c.y - k.y) * 2 < c.h + k.h + pad * 2) { clash = true; break }
            }
            if (!clash) { kept.add(c); out.add(c.id) }
        }
        return out
    }

    // ---- zoom gates (alpha 0 = hidden). District names own the mid zoom and get out of the
    // way close in; landmarks/water/stops take over as you zoom in. Nothing shows at every zoom.
    private fun ramp(z: Float, a: Float, b: Float) = ((z - a) / (b - a)).coerceIn(0f, 1f)
    fun districtAlpha(z: Float) = ramp(z, 0.055f, 0.10f) * (1f - ramp(z, 0.85f, 1.30f))
    fun waterAlpha(z: Float) = ramp(z, 0.10f, 0.20f) * (1f - ramp(z, 1.1f, 1.8f))
    fun landmarkAlpha(z: Float) = ramp(z, 0.25f, 0.42f)
    fun stopAlpha(z: Float) = ramp(z, 0.75f, 1.05f)
    fun stopNameAlpha(z: Float) = ramp(z, 1.5f, 2.1f)
    /** canal names along the water (minimap + big map) */
    fun canalAlpha(z: Float) = ramp(z, 0.16f, 0.30f) * (1f - ramp(z, 2.6f, 4.0f))

    // ---- vaporetto markers
    class Mark(val id: Int, val x: Float, val y: Float)
    /** a drawn marker: either one boat (count 1, id = boat index) or a cluster badge */
    class Group(val x: Float, val y: Float, val count: Int, val firstId: Int)

    /** Screen-space clustering: boats closer than `cell` px merge into one badge at their
     *  centroid (count shown, no line numbers). Deterministic: input order is preserved, a
     *  boat joins the first group whose seed is within `cell`. At high zoom callers pass a
     *  small cell, so every boat keeps its own numbered chip unless truly on top of another. */
    fun cluster(marks: List<Mark>, cell: Float): List<Group> {
        if (cell <= 0f) return marks.map { Group(it.x, it.y, 1, it.id) }
        val seeds = ArrayList<Mark>(); val sums = ArrayList<FloatArray>()  // sx, sy, n
        for (m in marks) {
            var gi = -1
            for (i in seeds.indices) if (hypot(m.x - seeds[i].x, m.y - seeds[i].y) < cell) { gi = i; break }
            if (gi < 0) { seeds.add(m); sums.add(floatArrayOf(m.x, m.y, 1f)) }
            else { sums[gi][0] += m.x; sums[gi][1] += m.y; sums[gi][2] += 1f }
        }
        return seeds.mapIndexed { i, s ->
            val n = sums[i][2].toInt()
            Group(sums[i][0] / n, sums[i][1] / n, n, s.id)
        }
    }

    /** marker style by zoom: 0 = cluster badges only, 1 = small dots (no numbers),
     *  2 = numbered chips. Cell sizes are in dp; multiply by density at the call site. */
    fun markerStyle(z: Float): Int = when {
        z < 0.22f -> 0
        z < 0.55f -> 1
        else -> 2
    }
    fun markerCellDp(z: Float): Float = when (markerStyle(z)) {
        0 -> 46f
        1 -> 24f
        else -> 30f
    }
    /** label font size (sp-ish dp) for a district name at zoom z: grows gently, then fades out */
    fun districtSize(z: Float) = max(11f, minOf(17f, 10f + z * 9f))
}
