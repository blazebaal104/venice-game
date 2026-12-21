// The HUD and the phone's own holes: the front camera's punch hole or teardrop notch sits on a short edge of the screen,
// so in landscape it is on the left or the right (which one depends on how the phone is turned), half-way down. The HUD
// asks Android where the cutouts are (WindowInsets.displayCutout) and moves whatever would sit on one out of its way.
// Pure maths so the logic tests can try every phone and both rotations.
package com.blazebaal.venice.core

import kotlin.math.max
import kotlin.math.min

object HudSafe {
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

    /** the HUD's main boxes on a [w] x [h] px screen at [s] px per dp, with the cutouts [cuts] (ui/HudView draws them) */
    class Layout(val w: Float, val h: Float, val s: Float, val cuts: List<FloatArray>) {
        val margin = 14 * s
        private val gap = 6 * s
        // the right column: the throttle lever, the engine / trim / lights / lift buttons beside it
        private val rightBox = floatArrayOf(w - margin - 48 * s - 36 * s - 58 * s - 22 * s, h * 0.40f - 4 * s, w - margin, h - margin)
        /** the right column's sideways move */
        val rightDx = shiftX(rightBox[0], rightBox[1], rightBox[2], rightBox[3], cuts, w, gap)
        // the left column's middle: the FPS line and the damage card
        private val leftMid = floatArrayOf(margin, margin + 114 * s, margin + 150 * s, margin + 168 * s)
        val leftDx = shiftX(leftMid[0], leftMid[1], leftMid[2], leftMid[3], cuts, w, gap)
        /** the fuel pill: in the row under the top-right buttons, left of the money (its right edge given by the caller) */
        fun fuelPill(right: Float, width: Float) = floatArrayOf(right - width, margin + 54 * s, right, margin + 82 * s)
        /** every box, moved, for the overlap tests */
        fun boxes(pillRight: Float, pillW: Float): Map<String, FloatArray> = mapOf(
            "speedo" to floatArrayOf(margin, margin, margin + 96 * s, margin + 96 * s),
            "minimap" to floatArrayOf(margin + 104 * s, margin, margin + 216 * s, margin + 112 * s),
            "left middle" to floatArrayOf(leftMid[0] + leftDx, leftMid[1], leftMid[2] + leftDx, leftMid[3]),
            "steering" to floatArrayOf(margin, h - margin - 86 * s, margin + 250 * s, h - margin),
            "buttons" to floatArrayOf(w - margin - 154 * s, margin, w - margin, margin + 46 * s),
            "fuel" to fuelPill(pillRight, pillW),
            "right column" to floatArrayOf(rightBox[0] + rightDx, rightBox[1], rightBox[2] + rightDx, rightBox[3]),
        )
    }
}
