// How a boat of the traffic is being driven at this moment, read off its way through the water (every phone sees the same way, so everybody sees the same hands on
// the wheel): the steering, the throttle, the motor's angle, how it leans into a turn or is knocked by a blow, how rough it is aboard.
package com.blazebaal.venice.core

import kotlin.math.*

class BoatRide(val id: Int, v: BoatCatalog.Variant) {
    /** -1..1, + to port */ var steer = 0f; private set; /** -1..1 */ var throttle = 0f; private set; /** the motor: 0..1 each */ var trim = 0.12f; private set; var tilt = 0f
    /** the propeller's turn (rad) */ var spin = 0f; private set; /** rad, + port side up; + bow up */ var heel = 0f; private set; var pitch = 0f; private set; /** 0..1 */ var rough = 0f; private set; /** sounding its horn */ var horn = 0f
    /** hit just now: they'll say so */ var struck = false
    /** its propeller out of the water 0..1 (a wave, a jump) */ var air = 0f; private set
    private val top = max(1f, NpcBoats.top(v.base)); private val planes = top > 8f; private val soft = 1f / (1f + v.len * 0.08f); private var lh = Float.NaN; private var lv = 0f; private var w = 0f; private var kick = 0f; private var kickV = 0f; private var nod = 0f; private var nodV = 0f; private var lr = 0f; private var lp = 0f
    /** struck on its [side] (+1 to port) at [speed] m/s, [along] the hull -1 stern..1 bow */
    fun knock(side: Float, speed: Float, along: Float) { val q = min(speed, 14f) * soft; kickV += side * 0.16f * q; nodV += along * 0.05f * q; rough = max(rough, min(1f, speed * 0.12f)) }
    /** once a frame: heading, speed; [roll] and [bow] of its frame the frame before, the water's own [cover] over the propeller */
    fun step(dt: Float, h: Float, v: Float, roll: Float, bow: Float, cover: Float, r: Float) { if (dt <= 0f) return; val k = min(1f, dt * 3.5f)
        if (lh.isNaN()) { lh = h; lv = v }; val rate = (Traffic.wrap(h - lh) / dt).coerceIn(-1.2f, 1.2f); val acc = ((v - lv) / dt).coerceIn(-4f, 4f); lh = h; lv = v; w += (rate - w) * k
        // a slow boat needs the helm hard over for the same turn
        val want = (w / (0.16f + 0.05f * min(abs(v), 9f))).coerceIn(-1f, 1f); steer += (want - steer) * min(1f, dt * 3f)
        val push = (if (abs(v) < 0.15f) 0f else 0.12f + 0.78f * (abs(v) / top).coerceIn(0f, 1f)) * (if (v < -0.1f) -1f else 1f) + acc * 0.22f; throttle += (push.coerceIn(-0.7f, 1f) - throttle) * min(1f, dt * 2.5f)
        trim += ((if (planes && v > top * 0.6f) 0.42f else 0.12f) - trim) * min(1f, dt * 0.5f); air += (Outboard.air(cover, r) - air) * min(1f, dt * 9f); spin = (spin + dt * (if (abs(throttle) < 0.03f) 0f else 9f + 55f * abs(throttle) * (1f + 0.5f * air)) * sign(throttle)) % (2f * PI.toFloat())
        val lean = if (planes) -(w * v * 0.055f).coerceIn(-0.24f, 0.24f) else (w * v * 0.02f).coerceIn(-0.05f, 0.05f)
        kickV += (-26f * kick - 3.2f * kickV) * dt; kick += kickV * dt; nodV += (-30f * nod - 4f * nodV) * dt; nod += nodV * dt; heel += (lean + kick.coerceIn(-0.3f, 0.3f) - heel) * min(1f, dt * 6f); pitch = nod.coerceIn(-0.12f, 0.12f)
        val shake = min(1f, (abs(roll - lr) + abs(bow - lp)) / dt * 1.6f); lr = roll; lp = bow; rough += (shake - rough) * min(1f, dt * (if (shake > rough) 4f else 0.8f)); horn = max(0f, horn - dt) }
    /** what the people aboard feel (core/AboardFolk) */
    fun into(n: AboardFolk.Now, roll: Float, bow: Float, v: Float) { n.steer = steer; n.throttle = throttle; n.roll = roll; n.pitch = bow; n.rough = rough; n.horn = horn > 0f; n.speed = v }
}
