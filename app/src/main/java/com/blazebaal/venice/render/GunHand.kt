// Somebody with a gun, drawn (robbers, colleagues, patrols): before he is posed his hands are told where to go (core/GunHold), after it the
// gun is hung from the right one as it came out. The same for all of them, on every phone.
package com.blazebaal.venice.render

import com.blazebaal.venice.core.*
import kotlin.math.*

class GunHand {
    private val hold = GunHold(); private val eye = FloatArray(3); private val z = FloatArray(3); private val y = FloatArray(3); private var up = 0f; private var on = false; private var arm = Arm.PISTOL; private var fit: List<Weapons.Att> = emptyList(); /** the player he is, 0: nobody */ var who = 0
    /** [m] the frame he is posed in; he aims [yaw], [pitch] in it; [raise]: at the eye (1) or low before him (0); [reload] s, -1 none */
    fun before(b: Actor, act: Act, m: FloatArray, yaw: Float, pitch: Float, raise: Float, arm: Arm, low: Boolean, dt: Float, reload: Float = -1f, kick: Float = 0f, fit: List<Weapons.Att> = emptyList()) {
        on = false; this.arm = arm; this.fit = fit; val e = b.eye; if (!b.ready || e[0].isNaN()) return; up += (raise - up) * min(1f, dt * 6f); val dx = e[0] - m[12]; val dy = e[1] - m[13]; val dz = e[2] - m[14]; for (i in 0..2) eye[i] = m[i * 4] * dx + m[i * 4 + 1] * dy + m[i * 4 + 2] * dz
        hold.aim(eye, yaw, pitch, up, kick, reload, Weapons.stats(arm, fit).load / 1.65f, arm, true, low, dt); hold.into(act); on = true
    }
    /** the gun into the hand: false when there is nobody yet */
    fun after(b: Actor, m: FloatArray, dt: Float, guns: ArmedScene?): Boolean { val n = b.bodyNow ?: return false; if (!b.ready) return false; n.handTurn(1, z, y); hold.hang(b.handR, z, y, if (on) dt else 0f); on = false; guns?.held(m, hold, arm, fit, who); return true }
}
