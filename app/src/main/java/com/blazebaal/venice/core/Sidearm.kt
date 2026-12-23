// The service pistol in the hand: drawn and put away, aimed with a hand that breathes and a boat that moves, fired, kicked up by its
// own recoil, empty after twelve, reloaded. Pure logic: render/ArmedScene draws it, the thumb's drags come from ui/ArmedHud.
package com.blazebaal.venice.core

import kotlin.math.*

class Sidearm(seed: Long = 1L) {
    enum class Ev { DRAWN, AWAY, SHOT, CLICK, MAG_OUT, MAG_IN, SLIDE }
    /** 0 in the holster .. 1 up in front of the eye */
    var up = 0f; private set; var wanted = false; private set
    var rounds = MAG; private set
    /** seconds into the reload, -1: none */
    var reload = -1f; private set
    /** where it points against the boat's bow (rad, left +) and over the horizon; the hand's own wander is on top */
    var yaw = 0f; var pitch = 0f
    /** the kick, up and to a side (rad), and the slide's travel 0..1 */
    var kick = 0f; private set; var kickSide = 0f; private set; private var kickV = 0f; private var sideV = 0f; var slide = 0f; private set
    var swayYaw = 0f; private set; var swayPitch = 0f; private set
    var sinceShot = 9f; private set; private var t = 0f; private val r = java.util.Random(seed); var shots = 0; private set
    val ready get() = up > 0.93f && reload < 0f && sinceShot > EVERY
    val locked get() = rounds == 0 && reload < 0f

    fun toggle(ev: MutableList<Ev>) { if (wanted) holster(ev) else draw(ev) }
    fun draw(ev: MutableList<Ev>) { if (!wanted) { wanted = true; ev.add(Ev.DRAWN) } }
    fun holster(ev: MutableList<Ev>) { if (wanted) { wanted = false; reload = -1f; ev.add(Ev.AWAY) } }
    fun drag(dYaw: Float, dPitch: Float) { yaw = (yaw + dYaw).coerceIn(-1.9f, 1.9f); pitch = (pitch + dPitch).coerceIn(-0.45f, 0.35f) }
    fun startReload(ev: MutableList<Ev>) { if (wanted && reload < 0f && rounds < MAG) { reload = 0f; ev.add(Ev.MAG_OUT) } }
    /** the trigger: true when a round left */
    fun trigger(ev: MutableList<Ev>): Boolean {
        if (up <= 0.93f || reload >= 0f || sinceShot <= EVERY) return false
        if (rounds == 0) { sinceShot = 0f; ev.add(Ev.CLICK); startReload(ev); return false }
        rounds--; shots++; sinceShot = 0f; slide = 1f; kickV += 2.7f + 0.6f * r.nextFloat(); sideV += (r.nextFloat() - 0.42f) * 0.7f; ev.add(Ev.SHOT); return true
    }
    /** [rough]: how much the boat throws the arm about, 0..1 */
    fun update(dt: Float, rough: Float, ev: MutableList<Ev>) {
        t += dt; sinceShot += dt; up += ((if (wanted) 1f else 0f) - up).coerceIn(-dt / 0.34f, dt / 0.42f)
        // a spring brings it back down, a little past, then still
        kickV += (-kick * 150f - kickV * 17f) * dt; kick += kickV * dt; sideV += (-kickSide * 120f - sideV * 15f) * dt; kickSide += sideV * dt
        slide = if (rounds == 0 && reload < 1.25f) max(slide - dt * 14f, 0.92f) else max(0f, slide - dt * 14f)
        val a = 0.0016f + 0.0065f * rough.coerceIn(0f, 1f); swayYaw = a * (sin(t * 1.31f) + 0.55f * sin(t * 2.87f + 1f) + 0.4f * rough * sin(t * 6.1f)); swayPitch = a * (sin(t * 1.07f + 2f) + 0.5f * sin(t * 3.3f) + 0.5f * rough * sin(t * 7.3f + 0.6f))
        if (reload >= 0f) { val was = reload; reload += dt; if (was < 0.95f && reload >= 0.95f) { rounds = MAG; ev.add(Ev.MAG_IN) }; if (was < 1.3f && reload >= 1.3f) ev.add(Ev.SLIDE); if (reload >= RELOAD) reload = -1f }
    }
    /** the direction of the barrel in the world for a bow at [head] */
    fun aim(head: Float, o: FloatArray) { val a = head + yaw + swayYaw - kickSide * 0.35f; val p = (pitch + swayPitch + kick * 0.35f); o[0] = cos(a) * cos(p); o[1] = sin(a) * cos(p); o[2] = sin(p) }
    companion object { const val MAG = 12; const val EVERY = 0.19f; const val RELOAD = 1.65f }
}
