// The camera after a wreck: round what is left of the boat, all the way and on, for as long as it takes - whoever was carried waits there until the one who drives is back on the
// water, never aboard the sunk boat. It keeps clear of houses, bridges and quays: it goes nearer, and higher the nearer it is. Pure; tested in FixTests.
package com.blazebaal.venice.core

import kotlin.math.*

class WreckOrbit {
    val eye = FloatArray(3); private var a = 0f; private var r = 0f; private var on = false
    /** [x], [y], [z]: the wreck; from where the picture was ([cx], [cy]) the first time. [blocked]: something is there at (x, y, z) */
    fun update(dt: Float, x: Float, y: Float, z: Float, cx: Float, cy: Float, blocked: (Float, Float, Float) -> Boolean) {
        if (!on) { on = true; a = atan2(cy - y, cx - x); r = min(FAR, free(x, y, z, a, blocked)) }
        a = Pilot.wrap(a + TURN * dt)
        // what it can have here and a little further on: it begins to come nearer before the wall is there
        var most = FAR; for (k in -1..5) most = min(most, free(x, y, z, a + k * 0.07f, blocked) + max(0, k) * 0.25f); r += (most - r) * (1f - exp(-dt * (if (most < r) 5f else 1.2f)))
        val f = free(x, y, z, a, blocked); if (r > f) r = f
        place(x, y, z, a, r, eye)
    }
    private fun place(x: Float, y: Float, z: Float, a: Float, r: Float, o: FloatArray) { o[0] = x + cos(a) * r; o[1] = y + sin(a) * r; o[2] = high(z, r) }
    private fun high(z: Float, r: Float) = z + 2.3f + (FAR - r).coerceAtLeast(0f) * 0.62f
    /** how far out along [a] nothing is in the way */
    private fun free(x: Float, y: Float, z: Float, a: Float, blocked: (Float, Float, Float) -> Boolean): Float {
        var l = NEAR; while (l <= FAR + ROOM) { val h = high(z, min(l, FAR)); if (blocked(x + cos(a) * l, y + sin(a) * l, h) || blocked(x + cos(a) * l * 0.75f, y + sin(a) * l * 0.75f, z + (h - z) * 0.75f)) return max(NEAR, l - ROOM); l += 0.5f }; return FAR }
    fun reset() { on = false }
    companion object { const val FAR = 11.5f; const val NEAR = 2.6f; const val ROOM = 0.9f; /** once round in some eleven seconds */ const val TURN = 0.56f }
}
