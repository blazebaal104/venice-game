// The eye getting used to the light (Realistica): under a dark bridge the picture opens a little, and coming out into
// the sun it is too bright for a moment, then settles. Nothing here is tuned by hour or place: what counts is how the
// picture differs from the last minute's, so a view that stays the same always ends up exactly as the lighting was made.
// Pure Kotlin: the renderer (render/EyeMeter) gives it the brightness of a few dozen points, in stops (log2).
package com.blazebaal.venice.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

class EyeAdapt {
    /** what to multiply the exposure by */ var gain = 1f; private set
    private var now = Float.NaN; private var usual = Float.NaN; private var cur = 0f; private var blind = 0f

    /** what is seen now: [n] points in stops. The darkest and the brightest eighth don't count (the sun, a lamp, a black corner) */
    fun see(stops: FloatArray, n: Int = stops.size) {
        if (n < 8) return
        val s = stops.copyOf(n); for (v in s) if (!v.isFinite()) return
        s.sort(); val cut = n / 8; var sum = 0f; for (i in cut until n - cut) sum += s[i]
        now = sum / (n - 2 * cut); if (usual.isNaN() || blind > GAP) { usual = now; cur = 0f }
        blind = 0f
    }
    /** nothing seen any more: a new place, a page, a black screen */
    fun forget() { now = Float.NaN; usual = Float.NaN; cur = 0f; gain = 1f; blind = 0f }

    fun step(dt: Float): Float {
        if (!dt.isFinite() || dt <= 0f || now.isNaN()) return gain
        val d = dt.coerceAtMost(0.25f); blind += d
        usual += (now - usual) * (1f - exp(-d / USUAL_S))
        val off = usual - now; val far = if (abs(off) <= DEAD) 0f else if (off > 0f) off - DEAD else off + DEAD
        val want = (far * STRENGTH).coerceIn(-DOWN, UP)
        // out into the light the eye closes fast; into the dark it opens slowly
        cur += (want - cur) * (1f - exp(-d / (if (want < cur) CLOSE_S else OPEN_S)))
        gain = 2f.pow(cur).coerceIn(0.5f, 2f); return gain
    }
    companion object {
        const val USUAL_S = 50f; const val CLOSE_S = 0.5f; const val OPEN_S = 1.3f; const val GAP = 1.5f
        /** stops: a difference this small is only looking around */ const val DEAD = 0.35f
        const val STRENGTH = 0.45f; /** the most it opens and closes, in stops */ const val UP = 0.5f; const val DOWN = 0.4f
    }
}
