// Somebody else with a gun (a colleague, a robber, a patrol), on every phone the same: before he is posed his hands are told where to go
// (core/GunHold), after it the gun is hung from the right one as it came out. Pure, and wholly in the frame he is posed in: his eyes used to
// be taken from the world with the boat's place of this picture, but they were those of the last one - at 95 km/h she had gone on 44 cm, the
// gun was asked for that much behind him, and the arms went after it (docs/MULTIPLAYER.md).
package com.blazebaal.venice.core

import kotlin.math.*

class GunCarry {
    val hold = GunHold(); private val eye = FloatArray(3); private val z = FloatArray(3); private val y = FloatArray(3); /** 0 low before him .. 1 at the eye, as it is now */ var up = 0f; private var on = false
    /** he aims [yaw], [pitch] (up +) in his frame; [raise]: at the eye (1) or low before him (0); [reload] s, -1 none. False: there is nobody yet */
    fun before(b: BodyPose, act: Act, yaw: Float, pitch: Float, raise: Float, arm: Arm, low: Boolean, dt: Float, reload: Float = -1f, kick: Float = 0f, fit: List<Weapons.Att> = emptyList()): Boolean {
        on = false; if (!b.rig.ok || b.fresh0) return false; up += (raise - up) * min(1f, dt * 6f); b.eyeIn(eye)
        hold.fit(arm, fit); hold.aim(eye, yaw, pitch, up, kick, reload, Weapons.stats(arm, fit).load / 1.65f, arm, true, low, dt); hold.into(act); on = true; return true
    }
    /** the gun into the hand, once he is posed */
    fun after(b: BodyPose, dt: Float) { b.handTurn(1, z, y); hold.hang(b.hands[1], z, y, if (on) dt else 0f); on = false }
}
