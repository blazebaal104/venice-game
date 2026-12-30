// Where the police job's cards and buttons go on the screen, whatever its size: between the steering on the left and the
// throttle on the right, under the banner. Pure maths, tried on every screen by the logic tests (with HudSafe's own boxes).
package com.blazebaal.venice.core

import kotlin.math.*

class PoliceBoxes(val lay: HudSafe.Layout) {
    companion object { /** the damage card, or the round wheel, stands on the left: the notices move over beside it (dp) */ @Volatile var aside = 0f }
    private val s = lay.s
    private val l = lay.margin + 258 * s; private val r = lay.w - lay.margin - 170 * s
    private val mid = (l + r) / 2
    // ---- three small keys side by side in the corner on the right, under the money and over the throttle: nothing of the police's
    // stands in the picture any more (they used to be a column in front of the windscreen)
    // (a low screen or a large HUD: lower keys, so that they fit between the money and the throttle)
    private val keyB = min(lay.margin + 122 * s, max(lay.h * 0.40f - 8 * s, min(lay.margin + 118 * s, lay.h * 0.40f - 2 * s))); private val keyT = max(keyB - 34 * s, lay.margin + 84 * s)
    private fun key(i: Int): FloatArray { val x = lay.w - lay.margin - (i + 1) * 50 * s; return floatArrayOf(x + 4 * s, keyT, x + 50 * s, keyB) }
    /** the right thumb's own place while guns are out */
    val fire get() = floatArrayOf(r - 124 * s, lay.h - lay.margin - 166 * s, r, lay.h - lay.margin - 4 * s)
    /** the big one at the foot: ACCOSTA! / ACCOSTA / FERMA */
    val main get() = floatArrayOf(r - 124 * s, lay.h - lay.margin - 50 * s, r, lay.h - lay.margin - 4 * s)
    /** over it, moored at a station: the shift ends here */
    val end get() = floatArrayOf(r - 124 * s, lay.h - lay.margin - 92 * s, r, lay.h - lay.margin - 58 * s)
    val siren get() = key(0)
    val lamp get() = key(1)
    /** the scanner's button */
    val scan get() = key(2)
    /** the fifth of the row: the gun out, while no robbery is on */
    val arm get() = key(4)
    /** whoever rides has nothing to steer: his keys stand where the wheel was. [col] 0..2 from the left, [row] 0 over the card at the foot, 1 above */
    fun crew(col: Int, row: Int): FloatArray { val x = lay.margin + col * 112 * s; val y = lay.h - lay.margin - (96 + row * 46) * s; return floatArrayOf(x, y, x + 104 * s, y + 38 * s) }
    /** the escape's meter, hanging under the banner that ends at [top] */
    fun escape(top: Float): FloatArray { val a = lay.margin + 226 * s; val b = lay.w - lay.margin - 164 * s; val w = min(b - a, 300 * s); val m = (a + b) / 2; return floatArrayOf(m - w / 2, top + 5 * s, m + w / 2, top + 21 * s) }
    // ---- the notices: on the left between the map and the steering, never in the middle of the picture (ui/Notice)
    /** all of it: the card hangs from its top, the short lines stand on its foot */
    val slot: FloatArray get() { val y0 = lay.margin + 118 * s; val y1 = lay.h - lay.margin - 90 * s; val x = if (aside in 1f..150f) lay.damage()[2] + 8 * s else lay.margin + aside * s; val w = min((if (aside > 0f) 204 else 236) * s, lay.w * 0.34f).let { min(it, max(150 * s, lay.w / 2 - 12 * s - x)) }; val dx = HudSafe.shiftX(x, y0, x + w, y1, lay.cuts, lay.w, 6 * s); return floatArrayOf(x + dx, y0, x + dx + w, y1) }
    /** a call's card */
    fun offer(top: Float): FloatArray { val q = slot; return floatArrayOf(q[0], q[1], q[2], q[1] + 94 * s) }
    /** what the radio says, what you are at */
    fun radio(top: Float): FloatArray { val q = slot; return floatArrayOf(q[0], q[1], q[2], q[1] + 62 * s) }
    /** a word to the others: the fourth key of the row on the right */
    val talk get() = key(3)
    /** the papers: over everything (the boat is tied up) */
    val papers: FloatArray get() { val w = min(lay.w - 2 * lay.margin, 520 * s); val h = min(lay.h - 2 * lay.margin, 306 * s); return floatArrayOf(lay.w / 2 - w / 2, lay.h / 2 - h / 2, lay.w / 2 + w / 2, lay.h / 2 + h / 2) }
}


/** the sight of the scanner over the whole screen (ui/ScopeHud): the boat keeps the left and the middle, its file stands on the right, the buttons in the two lower corners */
class ScopeBoxes(val lay: HudSafe.Layout) {
    private val s = lay.s; private val dx = HudSafe.shiftX(lay.w - lay.margin - 344 * s, lay.margin, lay.w - lay.margin, lay.h - lay.margin, lay.cuts, lay.w, 6 * s)
    private val right = lay.w - lay.margin + dx; private val foot = lay.h - lay.margin; private val wide = min(344 * s, lay.w * 0.41f)
    val file get() = floatArrayOf(right - wide, lay.margin, right, foot - 58 * s)
    val pursue get() = floatArrayOf(right - wide * 0.56f, foot - 50 * s, right, foot)
    val leave get() = floatArrayOf(right - wide, foot - 50 * s, right - wide * 0.56f - 8 * s, foot)
    val archive get() = floatArrayOf(right - 128 * s, foot - 44 * s, right, foot)
    val exit: FloatArray get() { val x = lay.margin + HudSafe.shiftX(lay.margin, foot - 44 * s, lay.margin + 104 * s, foot, lay.cuts, lay.w, 6 * s); return floatArrayOf(x, foot - 44 * s, x + 104 * s, foot) }
}

/** a stop, face to face: the talk down the left, what you can do down the right, the person between them (ui/PatrolHud) */
/** in the canal: the way out on top, the arms under the right thumb, out of the water beside them; the middle and the left are for looking round */
class SwimBoxes(val lay: HudSafe.Layout) {
    private val m = lay.margin; private val s = lay.s; private val dt = HudSafe.shiftX(lay.w / 2 - 150 * s, m, lay.w / 2 + 150 * s, m + 46 * s, lay.cuts, lay.w, 4 * s); private val dr = HudSafe.shiftX(lay.w - m - 118 * s, lay.h - m - 118 * s, lay.w - m, lay.h - m, lay.cuts, lay.w, 4 * s)
    val sign get() = floatArrayOf(lay.w / 2 - 150 * s + dt, m, lay.w / 2 + 150 * s + dt, m + 46 * s)
    val pull get() = floatArrayOf(lay.w - m - 118 * s + dr, lay.h - m - 118 * s, lay.w - m + dr, lay.h - m)
    val out get() = floatArrayOf(lay.w - m - 290 * s + dr, lay.h - m - 84 * s, lay.w - m - 134 * s + dr, lay.h - m - 34 * s)
}
class StopBoxes(val lay: HudSafe.Layout) {
    private val m = lay.margin; private val s = lay.s; private val dl = HudSafe.shiftX(m, m, m + 290 * s, lay.h - m, lay.cuts, lay.w, 4 * s); private val dr = HudSafe.shiftX(lay.w - m - 330 * s, m, lay.w - m, lay.h - m, lay.cuts, lay.w, 4 * s)
    val talk get() = floatArrayOf(m + dl, m, m + dl + min(290 * s, lay.w * 0.335f), lay.h - m)
    val act get() = floatArrayOf(lay.w - m + dr - min(334 * s, lay.w * 0.40f), m, lay.w - m + dr, lay.h - m)
}
