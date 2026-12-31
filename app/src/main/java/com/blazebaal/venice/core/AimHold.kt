// Where you aim is a direction of the world, not of the boat: whoever drives may turn her as he likes, the picture and the barrel stay on what you had in the sight, and only your
// finger moves them. The same on your feet, on the bench, beside the wheel and at the wheel itself. The view is kept as an angle against the bow ([step] gives the new one).
// Pure; tested in FixTests.
package com.blazebaal.venice.core

import kotlin.math.abs

class AimHold {
    private var was = Float.NaN
    /** once a frame, always. [on]: a gun is up, or you stand on her deck; [heading]: the boat's now; [off]: where you look against the bow. A jump of the boat (a new start, somebody else's) is no turn */
    fun step(on: Boolean, heading: Float, off: Float): Float {
        val h = was; was = heading; if (!on || h.isNaN()) return off
        val d = Pilot.wrap(heading - h); return if (abs(d) > JUMP) off else Pilot.wrap(off - d)
    }
    /** how far the bow has gone up or down is not in the sight either: [pitch] of the look (down +) with the boat's own taken in only while no gun is up ([gun] 0..1) */
    fun pitch(look: Float, boat: Float, gun: Float): Float = look - boat * 0.6f * (1f - gun.coerceIn(0f, 1f))
    companion object { const val JUMP = 0.5f }
}
