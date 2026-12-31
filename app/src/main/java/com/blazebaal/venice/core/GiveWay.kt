// The police's own boats make room for the players: whoever is overlapped is moved out of the way on the water, not the player (they used to be walls that sail: they pushed one
// along, up onto the quay, through houses). Pure; tested in FixTests.
package com.blazebaal.venice.core

import kotlin.math.*

object GiveWay {
    /** moves [b] (half length [hl], half beam [hb]) off the [others] (x, y, heading, half length, half beam), as little as will do; only where there is water. True: it is clear of them */
    fun step(b: Boat, hl: Float, hb: Float, others: List<FloatArray>, world: WorldMap, most: Float = 0.7f): Boolean {
        var clear = true; var left = most
        for (n in 0..2) { var moved = false
            for (o in others) { val p = overlap(b.x, b.y, b.heading, hl, hb, o) ?: continue; clear = false; val d = hypot(p[0], p[1]); val k = min(left, d + 0.02f) / max(1e-4f, d); if (left <= 0f) return false
                // away from him, or else to a side; never onto the land
                for (a in TURNS) { val c = cos(a); val s = sin(a); val x = b.x + (p[0] * c - p[1] * s) * k; val y = b.y + (p[0] * s + p[1] * c) * k; if (wet(world, x, y, b.heading, hl, hb) || !wet(world, b.x, b.y, b.heading, hl, hb) && a == 0f) { b.x = x; b.y = y; b.surge *= 0.85f; left -= d * k; moved = true; break } } }
            if (!moved) break; if (others.none { overlap(b.x, b.y, b.heading, hl, hb, it) != null }) return true }
        return clear || others.none { overlap(b.x, b.y, b.heading, hl, hb, it) != null }
    }
    private val TURNS = floatArrayOf(0f, 0.9f, -0.9f, 1.57f, -1.57f)
    fun wet(w: WorldMap, x: Float, y: Float, h: Float, hl: Float, hb: Float): Boolean { val c = cos(h); val s = sin(h); for (i in -2..2) for (j in -1..1 step 2) if (w.solid(x + c * hl * i / 2f - s * hb * j, y + s * hl * i / 2f + c * hb * j) > 0.45f) return false; return true }
    /** the shortest way out of [o] for the first box, null: they don't touch */
    fun overlap(x: Float, y: Float, h: Float, hl: Float, hb: Float, o: FloatArray): FloatArray? {
        val dx = x - o[0]; val dy = y - o[1]; if (hypot(dx, dy) > hl + hb + o[3] + o[4]) return null; var best = 1e9f; var bx = 0f; var by = 0f; val ac = cos(h); val a_s = sin(h); val bc = cos(o[2]); val bs = sin(o[2])
        for (k in 0..3) { val ux = if (k == 0) ac else if (k == 1) -a_s else if (k == 2) bc else -bs; val uy = if (k == 0) a_s else if (k == 1) ac else if (k == 2) bs else bc
            val ra = hl * abs(ac * ux + a_s * uy) + hb * abs(-a_s * ux + ac * uy); val rb = o[3] * abs(bc * ux + bs * uy) + o[4] * abs(-bs * ux + bc * uy); val d = dx * ux + dy * uy; val p = ra + rb - abs(d); if (p <= 0f) return null; if (p < best) { best = p; val g = if (d >= 0f) 1f else -1f; bx = ux * g * p; by = uy * g * p } }
        return floatArrayOf(bx, by)
    }
}
