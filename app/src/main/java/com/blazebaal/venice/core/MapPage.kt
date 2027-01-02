// The sat-nav's page: how big the picture round the boat is, when the next one is wanted, and which part of it the screen shows. Pure.
package com.blazebaal.venice.core

import kotlin.math.*

class MapPage {
    /** the middle of the picture wanted last */ @Volatile var x = Float.NaN; private set; @Volatile var y = 0f; private set
    private var way: FloatArray? = null; private var wayT = -9.0
    fun far(bx: Float, by: Float) = !(abs(bx - x) < NEAR && abs(by - y) < NEAR)
    fun at(bx: Float, by: Float) { x = bx; y = by }
    /** it could not be painted: asked for again */ fun failed() { x = Float.NaN; wayT = -9.0 }
    /** the way is another one: drawn again, not more often than every [EVERY] s */
    fun redraw(r: FloatArray?, now: Double) = r !== way && now - wayT > EVERY
    fun drawn(r: FloatArray?, now: Double) { way = r; wayT = now }
    companion object {
        /** m across, pixels, samples of the land */ const val SPAN = 640f; const val N = 768; const val CELLS = 400
        /** a new one is begun this far from its middle (m) */ const val NEAR = 90f; const val EVERY = 0.8
        /** m from the top of the screen to its foot; where the boat is on it, from the top */ const val TALL = 210f; const val BOAT = 0.60f
        /** where in the picture (0..1, v down) the screen's point ([sx], [sy] from its top left corner, 0..1) is: the same sum as the dash's shader does.
         *  [dx], [dy]: the boat from the picture's middle (m), [h] her heading, [wide] the screen's width against its height */
        fun uv(sx: Float, sy: Float, dx: Float, dy: Float, h: Float, wide: Float, o: FloatArray) { val f = (BOAT - sy) * TALL; val r = (sx - 0.5f) * TALL * wide; val c = cos(h); val s = sin(h); o[0] = 0.5f + (dx + f * c + r * s) / SPAN; o[1] = 0.5f - (dy + f * s - r * c) / SPAN }
    }
}
