// Your own eyes as you go about on the launch somebody else drives. Out on deck they are the body's; under the cabin's roof, where one stoops and the head hangs well ahead of the
// feet and swings round with every look, the picture would swing with it, into the walls and back: there the eyes stay over your feet, at one height under the ceiling, and it is the
// body that is put where its head belongs. Everything in the boat's frame. Pure; tested in FixTests.
package com.blazebaal.venice.core

import kotlin.math.*

class DeckEye {
    /** the eyes */ val at = floatArrayOf(Float.NaN, 0f, 0f)
    /** the body is drawn so far from where its feet are told to be */ var shiftX = 0f; private set; var shiftY = 0f; private set
    /** how much of it is the cabin's, 0 on deck .. 1 inside */ var k = 0f; private set
    fun reset() { at[0] = Float.NaN; shiftX = 0f; shiftY = 0f; k = 0f }
    /** [body]: the eyes as the body has them; the feet at [x], [y], on a floor at [z]; [look]: where you look. [on]: you are on your feet aboard */
    fun update(dt: Float, body: FloatArray, x: Float, y: Float, z: Float, look: Float, on: Boolean) {
        val s = Aboard.stoop(x, y) / 0.42f; k += ((if (on) s.coerceIn(0f, 1f) else 0f) - k) * min(1f, dt * 9f); if (k < 0.004f) { k = 0f }
        val ex = x + cos(look) * AHEAD; val ey = y + sin(look) * AHEAD; val ez = min(z + STAND, Aboard.roof(x, y) - UNDER)
        val tx = body[0] + (ex - body[0]) * k; val ty = body[1] + (ey - body[1]) * k; val tz = body[2] + (ez - body[2]) * k
        if (at[0].isNaN() || hypot(tx - at[0], ty - at[1]) > 0.8f) { at[0] = tx; at[1] = ty; at[2] = tz }
        // out on deck exactly the body's, or the gun would leave the hand; inside it goes the way there softly
        val e = 1f - exp(-dt * 14f); val f = 1f - (1f - e) * k; at[0] += (tx - at[0]) * f; at[1] += (ty - at[1]) * f; at[2] += (tz - at[2]) * (1f - (1f - (1f - exp(-dt * 7f))) * k)
        // the head to where the eyes are: [body] has last time's shift in it already
        val g = min(1f, dt * 12f); val wx = (shiftX + (at[0] - body[0])).coerceIn(-MOST, MOST) * k; val wy = (shiftY + (at[1] - body[1])).coerceIn(-MOST, MOST) * k; shiftX += (wx - shiftX) * g; shiftY += (wy - shiftY) * g
    }
    companion object { const val AHEAD = 0.07f; const val STAND = 1.60f; const val UNDER = 0.20f; const val MOST = 0.42f }
}
