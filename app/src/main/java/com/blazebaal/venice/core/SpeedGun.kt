// The speed gun held up to the eye: where it points (your thumb, a hand that is never quite still, a boat that rocks), what is in
// its reticle, and how it gets a reading - the beam has to stay on ONE boat, in plain sight, for most of a second; the figures
// hunt, settle and hold. It never jumps to another boat, reads through nothing, and forgets when the beam comes off. Pure.
package com.blazebaal.venice.core

import kotlin.math.*

class SpeedGun {
    /** a boat it could measure: bearing and elevation from the eye (rad), distance, m/s, whether nothing is in between, half its length (m) */
    class Mark(val id: Int, var yaw: Float, var pitch: Float, var dist: Float, var v: Float, var clear: Boolean, var half: Float)
    var yaw = 0f; var pitch = -0.02f; private set; private var vy = 0f; private var vp = 0f; private var t = 0f
    /** 0, 1, 2: wide, normal, far */
    var zoom = 1; val fov get() = FOV[zoom]; var fovNow = FOV[0]; private set
    /** the boat under the beam, how sure of it (0..1), and what the display says (km/h, m) */
    var on = -1; private set; var lock = 0f; private set; var kmh = 0f; private set; var dist = 0f; private set
    /** held on the display after the trigger; 0: none */
    var held = 0f; var heldId = -1; var heldDist = 0f
    /** strength of the return, 0..5 */
    var bars = 0; private set
    /** true for one update: a tick of the search, the tone of a lock */
    var tick = false; private set; var tone = false; private set
    private var tickT = 0f; private var lost = 0f; private val rnd = java.util.Random(7)
    fun aim(y: Float) { yaw = y; pitch = -0.02f; vy = 0f; vp = 0f; on = -1; lock = 0f; held = 0f; heldId = -1; zoom = 1; fovNow = 38f }
    /** [dx], [dy]: the thumb's drag (rad at the normal field of view); [rock]: how much the boat moves, 0..1 */
    fun update(dt: Float, dx: Float, dy: Float, rock: Float, marks: List<Mark>, most: Float) {
        t += dt; val k = fovNow / 40f
        // the thumb pushes, the arms have weight
        vy += (dx * k / max(dt, 1e-3f) * 0.9f - vy) * min(1f, dt * 14f); vp += (dy * k / max(dt, 1e-3f) * 0.9f - vp) * min(1f, dt * 14f)
        yaw = Pilot.wrap(yaw + vy * dt); pitch = (pitch + vp * dt).coerceIn(-0.5f, 0.35f); fovNow += (fov - fovNow) * min(1f, dt * 7f)
        tick = false; tone = false; val a = aimYaw(rock); val b = aimPitch(rock)
        val m = marks.filter { it.clear && it.dist < most && it.dist > 5f }.filter { val w = atan2(it.half * 0.9f, it.dist) + 0.0035f; val h = atan2(1.3f, it.dist) + 0.0035f; abs(Pilot.wrap(it.yaw - a)) < w && abs(it.pitch - b) < h }.let { l -> l.firstOrNull { it.id == on } ?: l.minByOrNull { it.dist } }
        val same = marks.firstOrNull { it.id == on }
        if (m != null && (on < 0 || m.id == on)) {
            on = m.id; lost = 0f; val was = lock; lock = min(1f, lock + dt / (0.55f + m.dist / most * 0.7f)); if (was < 1f && lock >= 1f) tone = true
            // the figures hunt until it is sure
            val noise = (1f - lock) * 14f; kmh = max(0f, abs(m.v) * 3.6f + noise * (rnd.nextFloat() - 0.5f) + 0.35f * sin(t * 9f)); dist = m.dist + noise * 0.4f * (rnd.nextFloat() - 0.5f); bars = (5f * (1f - m.dist / most * 0.75f) * (0.5f + 0.5f * lock)).roundToInt().coerceIn(1, 5)
        } else { lost += dt; bars = 0; lock = max(0f, lock - dt * 2.5f); if (lock <= 0f || same == null || lost > 0.6f) { on = -1; lock = 0f; kmh = 0f; dist = 0f } }
        tickT -= dt; if (on >= 0 && lock < 1f && tickT <= 0f) { tickT = 0.2f - 0.12f * lock; tick = true }
    }
    /** the trigger: what is locked goes on the display and stays; false: nothing locked */
    fun trigger(): Boolean { if (lock < 1f || on < 0) return false; held = kmh; heldId = on; heldDist = dist; return true }
    /** where it really points, hands and boat included */
    fun aimYaw(rock: Float) = yaw + (0.0022f * sin(t * 1.7f) + 0.0011f * sin(t * 4.3f + 1f)) * (1f + 2.2f * rock)
    fun aimPitch(rock: Float) = pitch + (0.0019f * sin(t * 1.3f + 2f) + 0.0010f * sin(t * 5.1f)) * (1f + 2.8f * rock)
    companion object { val FOV = floatArrayOf(16f, 8f, 4f) }
}
