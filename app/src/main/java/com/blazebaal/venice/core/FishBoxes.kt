// Where the fisherman's controls go on the screen, whatever its size. At the wheel: between the steering and the throttle,
// like the police's. Away from it the driving controls are gone and both lower corners are free for the thumbs.
// Pure maths, tried on every screen by the logic tests (with HudSafe's own boxes).
package com.blazebaal.venice.core

import kotlin.math.*

class FishBoxes(val lay: HudSafe.Layout) {
    private val s = lay.s; private val m = lay.margin; private val w = lay.w; private val h = lay.h
    private fun box(l: Float, t: Float, r: Float, b: Float): FloatArray { val d = HudSafe.shiftX(l, t, r, b, lay.cuts, w, 6 * s); return floatArrayOf(l + d, t, r + d, b) }
    // ---- at the wheel
    private val dl = m + 258 * s; private val dr = w - m - 170 * s
    /** "Prepara la canna" */
    val prepare: FloatArray get() { val q = min(dr - dl, 210 * s) / 2; val c = (dl + dr) / 2; return floatArrayOf(c - q, h - m - 56 * s, c + q, h - m - 8 * s) }
    /** "Vai al mercato" and what the mooring says, over it */
    val sell: FloatArray get() { val q = min(dr - dl, 180 * s) / 2; val c = (dl + dr) / 2; return floatArrayOf(c - q, h - m - 104 * s, c + q, h - m - 64 * s) }
    /** over them: the net and the trap */
    val net: FloatArray get() { val q = min(dr - dl, 236 * s) / 2; val c = (dl + dr) / 2; return floatArrayOf(c - q, h - m - 144 * s, c - 4 * s, h - m - 112 * s) }
    val trap: FloatArray get() { val q = min(dr - dl, 236 * s) / 2; val c = (dl + dr) / 2; return floatArrayOf(c + 4 * s, h - m - 144 * s, c + q, h - m - 112 * s) }
    // ---- away from it: top left, how to stop, and the ice box
    val quit = box(m, m, m + 156 * s, m + 36 * s)
    val ice = box(m, m + 42 * s, m + 156 * s, m + 68 * s)
    /** the first fish's lesson, under them */
    val learn = box(m, m + 76 * s, m + min(250 * s, w * 0.36f), m + 144 * s)
    /** the power arc (lower on a low screen, clear of the lesson): its box, and the middle of its circle */
    val arcR = min(112 * s, h - m - 206 * s); val arcX = w / 2; val arcY = h - m - 26 * s
    val arc get() = floatArrayOf(arcX - arcR - 14 * s, arcY - arcR - 14 * s, arcX + arcR + 14 * s, h - m)
    /** the bite's cue, and winding in without a fish */
    val pull = floatArrayOf(w / 2 - 130 * s, h - m - 126 * s, w / 2 + 130 * s, h - m - 6 * s)
    val retrieve = floatArrayOf(w / 2 - 80 * s, h - m - 50 * s, w / 2 + 80 * s, h - m - 8 * s)
    // ---- the fight: one thumb winds, the other holds the rod over
    val reel = box(w - m - 118 * s, h - m - 118 * s, w - m, h - m)
    val rod = box(m, h - m - 92 * s, m + min(216 * s, (w - 2 * m) * 0.35f), h - m)
    /** the tension with its hint above and the distance and the fish's strength below */
    val gauge: FloatArray get() { val a = rod[2] + 10 * s; val b = reel[0] - 10 * s; val q = min(b - a, 330 * s) / 2; val c = (a + b) / 2; return floatArrayOf(c - q, h - m - 100 * s, c + q, h - m) }
    /** the catch card on the right (the fish is held up mid-picture), under the buttons and the banner that ends at [top];
     *  its window for the fish takes what the words leave */
    fun card(top: Float): FloatArray { val q = min(290 * s, w * 0.38f); val y = max(m + 52 * s, top + 6 * s); return box(w - m - q, y, w - m, min(h - m, y + 290 * s)) }
    /** the market's receipt, in the same place, down to the edge; its button once you are paid */
    fun receipt(top: Float): FloatArray { val q = min(300 * s, w * 0.40f); val y = max(m + 52 * s, top + 6 * s); return box(w - m - q, y, w - m, h - m) }
    fun done(top: Float): FloatArray { val r = receipt(top); return floatArrayOf(r[0] + 30 * s, r[3] - 42 * s, r[2] - 30 * s, r[3]) }
    fun pic(c: FloatArray) = floatArrayOf(c[0] + 8 * s, c[1] + 8 * s, c[2] - 8 * s, c[3] - WORDS * s)
    fun free(c: FloatArray) = floatArrayOf(c[0] + 10 * s, c[3] - 46 * s, (c[0] + c[2]) / 2 - 4 * s, c[3] - 10 * s)
    fun keep(c: FloatArray) = floatArrayOf((c[0] + c[2]) / 2 + 4 * s, c[3] - 46 * s, c[2] - 10 * s, c[3] - 10 * s)

    companion object {
        /** the height of the card's words and buttons, dp */
        const val WORDS = 146f
        /** the needle: under this the line is slack, over that it is in danger; the gauge ends at [FULL] */
        const val SLACK = 0.12f; const val DANGER = 0.78f; const val FULL = 1.08f
        /** the aim from a drag of [dx] px on a screen [w] wide: + to the left */
        fun aim(dx: Float, w: Float) = (-dx / (w * 0.20f) * Fishing.AIM).coerceIn(-Fishing.AIM, Fishing.AIM)
        /** the rod from a thumb [dx] px from the middle of its area, [half] px to its end: +1 left .. -1 right */
        fun rod(dx: Float, half: Float) = (-dx / (half * 0.72f)).coerceIn(-1f, 1f)
    }
}
