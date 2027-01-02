// A short list in a small window: some rows to be seen, the finger drags it, it runs on a little when let go, and a new row at the bottom brings the window down to it.
// The notes of a police stop (ui/PatrolHud). Positions in rows. Pure.
package com.blazebaal.venice.core

import kotlin.math.*

class NoteRoll(val seen: Int = 3) {
    /** how many rows are over the window's top edge */ var at = 0f; private set
    private var n = 0; private var v = 0f; private var to = -1f; private var held = false
    val most get() = max(0, n - seen).toFloat(); val scrolls get() = n > seen
    /** another stop: empty, at the top */ fun clear() { at = 0f; n = 0; v = 0f; to = -1f; held = false }
    /** once a frame: [rows] there are now */
    fun tick(rows: Int, dt: Float) {
        if (rows > n) { val first = n == 0; n = rows; v = 0f; held = false; if (first) { at = most; to = -1f } else to = most } else if (rows < n) { n = rows; at = at.coerceAtMost(most); to = -1f }
        if (held) return
        if (to >= 0f) { at += (to - at) * (1f - exp(-dt * 9f)); if (abs(to - at) < 0.01f) { at = to; to = -1f } }
        else if (v != 0f) { at += v * dt; v *= exp(-dt * 5f); if (abs(v) < 0.15f) v = 0f; if (at <= 0f || at >= most) { at = at.coerceIn(0f, most); v = 0f } } }
    fun grab() { held = true; v = 0f; to = -1f }
    /** the finger went up the list by [rows] in [dt] seconds (a finger moving up shows what is further down) */
    fun drag(rows: Float, dt: Float) { if (!held) return; at = (at + rows).coerceIn(0f, most); val q = rows / dt.coerceIn(0.004f, 0.1f); v = v * 0.6f + q.coerceIn(-30f, 30f) * 0.4f }
    fun let() { held = false }
    /** the little bar: where it begins and how long it is, as parts of its track */ val barTop get() = if (n <= 0) 0f else at / n; val barLong get() = if (n <= 0) 1f else min(1f, seen.toFloat() / n)
}
