// Somebody with a gun, drawn (robbers, colleagues, patrols): core/GunCarry with a body of render/Actor. The same for all of them, on every phone.
package com.blazebaal.venice.render

import com.blazebaal.venice.core.*

class GunHand {
    private val c = GunCarry(); private var arm = Arm.PISTOL; private var fit: List<Weapons.Att> = emptyList(); /** the player he is, 0: nobody */ var who = 0
    fun before(b: Actor, act: Act, yaw: Float, pitch: Float, raise: Float, arm: Arm, low: Boolean, dt: Float, reload: Float = -1f, kick: Float = 0f, fit: List<Weapons.Att> = emptyList()) { this.arm = arm; this.fit = fit; if (b.ready) b.bodyNow?.let { c.before(it, act, yaw, pitch, raise, arm, low, dt, reload, kick, fit) } }
    /** the gun into the hand, in the frame [m] he was posed in: false when there is nobody yet */
    fun after(b: Actor, m: FloatArray, dt: Float, guns: ArmedScene?): Boolean { val n = b.bodyNow ?: return false; if (!b.ready) return false; c.after(n, dt); guns?.held(m, c.hold, arm, fit, who); return true }
}
