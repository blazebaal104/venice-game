// The HUD and the phone's own holes: the front camera's punch hole or teardrop notch sits on a short edge of the screen,
// so in landscape it is on the left or the right (which one depends on how the phone is turned), half-way down. The HUD
// asks Android where the cutouts are (WindowInsets.displayCutout) and moves whatever would sit on one out of its way.
// Pure maths so the logic tests can try every phone and both rotations.
package com.blazebaal.venice.core

import kotlin.math.max
import kotlin.math.min

object HudSafe {
    /** px a dp for the HUD: the phone's own times what the player chose, never so large that the thumbs' controls and the gauges no longer fit one over the other */
    fun scale(base: Float, wanted: Float, w: Float, h: Float) = if (h <= 0f) base * wanted else min(base * wanted, max(base * 0.8f, min(h / 305f, w / 650f)))
    /**
     * How far (px, + to the right) the box l t r b must move sideways to clear every cutout (each l t r b) by [gap].
     * A cutout on the left half pushes it right, one on the right half pushes it left; 0 when it is clear already.
     */
    fun shiftX(l: Float, t: Float, r: Float, b: Float, cuts: List<FloatArray>, width: Float, gap: Float): Float {
        var dx = 0f
        for (c in cuts) {
            if (b + gap <= c[1] || t - gap >= c[3]) continue
            if (r + dx + gap <= c[0] || l + dx - gap >= c[2]) continue
            dx = if ((c[0] + c[2]) / 2 < width / 2) max(dx, c[2] + gap - l) else min(dx, c[0] - gap - r)
        }
        return dx
    }
    fun overlaps(a: FloatArray, b: FloatArray) = a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]

    /** a job's own corner: on the left edge between the speedometer and the wheel (right of the damage card when that is
     *  on). The call's card, the heart monitor and the marks all live there, off the way ahead */
    fun corner(l: Layout, damage: Boolean): FloatArray {
        val x0 = if (damage) l.damage()[2] + 8 * l.s else l.margin; val y = l.margin + 118 * l.s; val b = l.h - l.margin - 92 * l.s
        val dx = shiftX(x0, y, x0 + 210 * l.s, b, l.cuts, l.w, 6 * l.s); return floatArrayOf(x0 + dx, y, x0 + dx + 210 * l.s, b)
    }
    fun vitals(l: Layout, damage: Boolean): FloatArray { val c = corner(l, damage); return floatArrayOf(c[0], c[1], c[0] + 132 * l.s, c[1] + 64 * l.s) }
    /** the lights and siren key: right under the light switch */
    fun siren(l: Layout): FloatArray { val x = l.jackX; val y = l.trimUpC[1]; val r = 20 * l.s; return floatArrayOf(x - r, y - r, x + r, y + r) }
    /** the free room at the bottom between the wheel and the right column: its left and right */
    fun lane(l: Layout) = floatArrayOf(l.margin + 260 * l.s, l.w - l.margin - 172 * l.s)

    /** the HUD's main boxes on a [w] x [h] px screen at [s] px per dp, with the cutouts [cuts] (ui/HudView draws them) */
    class Layout(val w: Float, val h: Float, val s: Float, val cuts: List<FloatArray>) {
        val margin = 14 * s
        private val gap = 6 * s
        // the right column: the throttle lever, the engine / trim / lights / lift buttons beside it
        private val rightBox = floatArrayOf(w - margin - 48 * s - 36 * s - 58 * s - 22 * s, h * 0.40f - 4 * s, w - margin, h - margin)
        /** the right column's sideways move: none any more (Dec 2026, the player's choice: the throttle and the trim
         *  where and as big as they always were, even if a camera hole in landscape touches the lever's edge) */
        val rightDx = 0f
        // the left column under the speedometer: the FPS line, the damage card and the fuel gauge (with its can button)
        private val leftMid = floatArrayOf(margin, margin + 114 * s, margin + 262 * s, margin + 166 * s)
        val leftDx = shiftX(leftMid[0], leftMid[1], leftMid[2], leftMid[3], cuts, w, gap)
        /** the fuel pill: under the speedometer (beside the damage card when that's on), its can button to its right */
        fun fuelPill(): FloatArray = floatArrayOf(margin, margin + 114 * s, margin + 96 * s, margin + 138 * s).let { val d = shiftX(it[0], it[1], it[2], it[3], cuts, w, gap); it[0] += d; it[2] += d; it }
        /** the cans' button: right of the pill, clear of the minimap above it */
        fun can(): FloatArray { val cx = max(fuelPill()[2], damage()[2]) + 24 * s; val cy = margin + 144 * s; return floatArrayOf(cx - 18 * s, cy - 18 * s, cx + 18 * s, cy + 18 * s) }
        /** the propeller out of the water: under the minimap, beside the cans' button, clear of the job's cards in the middle (a service boat, an inboard, never shows it) */
        fun propOut(): FloatArray { val x = max(can()[2] + 4 * s, margin + 142 * s); return floatArrayOf(x, margin + 116 * s, x + 84 * s, margin + 142 * s) }
        /** the damage card under the fuel */
        fun damage(): FloatArray = floatArrayOf(margin, margin + 141 * s, margin + 96 * s, margin + 173 * s).let { val d = shiftX(it[0], it[1], it[2], it[3], cuts, w, gap); it[0] += d; it[2] += d; it }

        // ---- the engine, trim and lift: columns beside the throttle, from the engine button to the bottom edge. The buttons
        // keep their size; between them there is always room for a name, a number and a bar, however low the screen
        private val colX = w - margin - 84 * s
        val engineC = floatArrayOf(colX, h * 0.40f + 20 * s)
        val trimUpC = floatArrayOf(colX, engineC[1] + 47 * s); val trimDownC = floatArrayOf(colX, h - margin - 21 * s)
        val jackX = colX - 58 * s
        /** the number's middle, and whether the name (and the bar) fit with it */
        val trimMid get() = (trimUpC[1] + trimDownC[1]) / 2
        val trimGap get() = trimDownC[1] - trimUpC[1] - 40 * s

        // ---- the job's banner: between the minimap and the buttons
        class BannerBoxes(val box: FloatArray, val icon: FloatArray, val text: FloatArray, /** baselines: job, instruction, place */ val lines: FloatArray, val meter: FloatArray?, val way: FloatArray?)
        fun banner(way: Boolean, place: Boolean, meter: Boolean): BannerBoxes {
            val l = margin + 226 * s; val rr = w - margin - 164 * s
            val bw = min(rr - l, 380 * s); val x0 = (l + rr) / 2 - bw / 2; val x1 = x0 + bw
            var y = margin + 34 * s; val l1 = margin + 15 * s; val l2 = margin + 31 * s
            var l3 = y; if (place) { l3 = margin + 45 * s; y = margin + 52 * s } else y = margin + 40 * s
            val wx = x1 - 62 * s; val tx1 = if (way) wx - 8 * s else x1 - 14 * s; val tx0 = x0 + 46 * s
            val m = if (meter) { val q = floatArrayOf(tx0, y, tx1, y + 7 * s); y += 14 * s; q } else null
            if (way) y = max(y, margin + 48 * s)
            val mid = (margin + y) / 2
            return BannerBoxes(floatArrayOf(x0, margin, x1, y), floatArrayOf(x0 + 8 * s, mid - 15 * s, x0 + 38 * s, mid + 15 * s), floatArrayOf(tx0, margin + 5 * s, tx1, if (place) margin + 48 * s else margin + 34 * s),
                floatArrayOf(l1, l2, l3), m, if (way) floatArrayOf(wx, margin + 5 * s, x1, y - 6 * s) else null)
        }
        /** the top-right row: weather, money, online; on a job only the money (the banner needs the room) */
        fun topRow(job: Boolean) = floatArrayOf(w - margin - (if (job) 152 else 300) * s, margin + 54 * s, w - margin, margin + 82 * s)
        /** every box, moved, for the overlap tests */
        fun boxes(job: Boolean = false): Map<String, FloatArray> = mapOf(
            "speedo" to floatArrayOf(margin, margin, margin + 96 * s, margin + 96 * s),
            "fuel" to fuelPill(), "damage" to damage(), "cans" to can(),
            "minimap" to floatArrayOf(margin + 104 * s, margin, margin + 216 * s, margin + 112 * s),
            "steering" to floatArrayOf(margin, h - margin - 86 * s, margin + 250 * s, h - margin),
            "buttons" to floatArrayOf(w - margin - 154 * s, margin, w - margin, margin + 46 * s),
            "top row" to topRow(job),
            "right column" to floatArrayOf(rightBox[0], rightBox[1], rightBox[2], rightBox[3]),
        ).let { if (job) it else it + ("prop out" to propOut()) }
    }
}
