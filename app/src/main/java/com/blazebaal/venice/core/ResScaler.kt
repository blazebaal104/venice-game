// The dynamic resolution's decisions (render/GameRenderer.adaptResolution): down when frames come late, as far as the
// lateness asks for, not always one small step; up again with patience, and with more each time a step up didn't hold
// (every step makes new render targets, which itself costs a late frame, and a picture that breathes is worse than a
// slightly softer one).
package com.blazebaal.venice.core

import kotlin.math.*

class ResScaler {
    private var ema = 0f; private var bad = 0f; private var good = 0f; private var clock = 0f
    private var roseAt = -1000f; private var fellAt = -1000f
    /** seconds without a late spell before the next step up; doubled when the last one failed */
    var patience = FIRST; private set
    val late get() = lateNow
    private var lateNow = false
    fun reset() { ema = 0f; bad = 0f; good = 0f; patience = FIRST; roseAt = -1000f; fellAt = -1000f }
    /** once a frame: [scale] now, between [lo] and [hi], frames of [dt] s wanted every [target] s; the scale to use */
    fun step(dt: Float, target: Float, scale: Float, lo: Float, hi: Float): Float {
        clock += dt; if (ema <= 0f) ema = target
        ema += (dt - ema) * 0.08f; lateNow = ema > target * 1.12f
        if (lateNow) { bad += dt; good = 0f } else { bad = max(0f, bad - dt * 0.5f); if (ema < target * 1.05f) good += dt else good = 0f }
        var s = scale.coerceIn(lo, hi)
        if (bad > 0.7f && s > lo + 0.01f) {
            // the pixels are most of a frame, never all of it: the square root of the lateness is the whole way, at most 25 % at once
            s = max(lo, s * sqrt(target / ema).coerceIn(0.75f, 0.94f)); bad = 0f; good = 0f
            if (clock - roseAt < 20f) patience = min(MOST, patience * 2f) else if (clock - fellAt > 180f) patience = FIRST
            fellAt = clock; ema = target * 1.06f
        } else if (good > 5f && s < hi - 0.01f && clock - max(fellAt, roseAt) > patience) { s = min(hi, s + 0.06f); good = 0f; roseAt = clock }
        return s
    }
    companion object { const val FIRST = 10f; const val MOST = 160f }
}
