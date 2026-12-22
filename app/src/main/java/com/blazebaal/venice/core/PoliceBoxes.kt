// Where the police job's cards and buttons go on the screen, whatever its size: between the steering on the left and the
// throttle on the right, under the banner. Pure maths, tried on every screen by the logic tests (with HudSafe's own boxes).
package com.blazebaal.venice.core

import kotlin.math.*

class PoliceBoxes(val lay: HudSafe.Layout) {
    private val s = lay.s
    private val l = lay.margin + 258 * s; private val r = lay.w - lay.margin - 170 * s
    private val mid = (l + r) / 2
    /** the big button at the foot: ACCOSTA! / ACCOSTA */
    val main: FloatArray get() { val w = min(r - l, 150 * s); return floatArrayOf(mid - w / 2, lay.h - lay.margin - 52 * s, mid + w / 2, lay.h - lay.margin - 8 * s) }
    /** the siren's and the searchlight's switches, over the big button */
    val siren get() = floatArrayOf(mid - 74 * s, lay.h - lay.margin - 96 * s, mid - 4 * s, lay.h - lay.margin - 60 * s)
    val lamp get() = floatArrayOf(mid + 4 * s, lay.h - lay.margin - 96 * s, mid + 74 * s, lay.h - lay.margin - 60 * s)
    /** the scanner's button, over those two */
    val scan get() = floatArrayOf(mid - 74 * s, lay.h - lay.margin - 136 * s, mid + 74 * s, lay.h - lay.margin - 102 * s)
    /** the escape's meter, hanging under the banner that ends at [top] */
    fun escape(top: Float): FloatArray { val a = lay.margin + 226 * s; val b = lay.w - lay.margin - 164 * s; val w = min(b - a, 300 * s); val m = (a + b) / 2; return floatArrayOf(m - w / 2, top + 5 * s, m + w / 2, top + 21 * s) }
    /** the dispatch card */
    fun offer(top: Float): FloatArray { val a = lay.margin + 226 * s; val b = lay.w - lay.margin - 164 * s; val w = min(b - a, 380 * s); val m = (a + b) / 2; return floatArrayOf(m - w / 2, top + 8 * s, m + w / 2, top + 8 * s + 158 * s) }
    /** what the radio says, a line under the banner; with its two answers at the right end */
    fun radio(top: Float): FloatArray { val q = offer(top); return floatArrayOf(q[0], q[1], q[2], q[1] + 50 * s) }
    /** the papers: over everything (the boat is tied up) */
    val papers: FloatArray get() { val w = min(lay.w - 2 * lay.margin, 520 * s); val h = min(lay.h - 2 * lay.margin, 306 * s); return floatArrayOf(lay.w / 2 - w / 2, lay.h / 2 - h / 2, lay.w / 2 + w / 2, lay.h / 2 + h / 2) }
}
