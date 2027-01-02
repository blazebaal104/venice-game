// Somebody of the crew aboard the launch, as he is: on his feet, leaning, on a seat, on a knee, lying; with a gun up or without. The same for
// you and for whoever is seen from outside (render/CrewScene), for the tests (baker/GripTests) and for the contact sheets (tools/actor/GunSheet). Pure.
package com.blazebaal.venice.core

import kotlin.math.*

class DeckBody(val way: Fighter) {
    /** the side of the boat he is on (+1 left) */ var side = 1f; private var lean = 0f
    /** [look], [pitch] (down +) against the bow; [yaw]: how his feet stand; [seatY]: where the seat of a bench is across the boat */
    fun pose(dt: Float, s: Spot, x: Float, y: Float, z: Float, yaw: Float, look: Float, pitch: Float, kneels: Boolean, down: Boolean, holds: Boolean, seatY: Float) {
        val a = way; side += ((if (s.leans) s.side else if (abs(y) > 0.12f) sign(y) else side) - side) * min(1f, dt * 6f)
        val ahead = if (s.leans && !kneels) ((cos(look) - 0.25f) / 0.5f).coerceIn(0f, 1f) else 0f; lean += (ahead - lean) * min(1f, dt * 3f)
        when { s.leans -> a.deck(dt, SX, (SY + 0.16f * lean) * s.side, SOLE, look, kneels, down, Fighter.LEAN * lean * s.side, holds).also { if (!holds) a.act.lookPitch = pitch.coerceIn(-0.6f, 0.7f) }
            s.sits && !down -> { a.sits(dt, if (s.seat < 0) 0.55f else -2.95f, if (s.seat < 0) 0.44f else seatY, 0.86f, SOLE, look, pitch); if (holds) { val w = Pilot.wrap(look); val q = w.coerceIn(-Fighter.SEATED_R, Fighter.SEATED); a.act.yaw = w - q; a.act.twist = q * 0.5f; a.act.lookYaw = q - a.act.twist } }
            down || kneels && !Aboard.inCabin(x, y) -> a.deck(dt, x, y, z, look, kneels, down, 0f, holds); else -> a.roam(dt, x, y, z, yaw, look, pitch, holds) }
    }
    companion object { const val SX = -1.95f; const val SY = 0.58f; const val SOLE = 0.36f }
}
