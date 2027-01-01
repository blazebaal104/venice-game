// The one clock of a job's scene. "TIENI PER ACCELERARE" makes it run faster, and EVERYTHING in the scene goes by it: where people are, their steps,
// turns and hands, the recordings, the stretcher, the doors. Before this the script ran three times as fast while the bodies (core/BodyPose) still lived
// at the normal pace: they were asked to walk at 4 m/s, took it for a jump, and slid after it at 1.35.
//
// A frame of a hurried scene is cut into a few small steps, each posed in turn: one long step would be clamped (BodyPose: 0.1 s) and miss footfalls.
// At the normal pace there is exactly one step of the frame's own length, as ever.
package com.blazebaal.venice.core

import kotlin.math.*

class SceneClock(/** how many times as fast while hurried */ val fast: Float) {
    companion object {
        /** the longest step (s of the scene), and the most of them in a frame: 60 pictures a second need two, 120 one */ const val STEP = 0.034f; const val MOST = 4
        /** s to get to full speed and back: nothing jerks when the button goes down or up */ const val EASE = 0.22f
    }
    /** how fast it runs now, 1 .. [fast] */ var rate = 1f; private set
    /** the last frame: how many steps, how long each (s of the scene) */ var steps = 1; private set; var step = 0f; private set
    /** it isn't at the normal pace: the bodies have to take [steps] of [step] instead of the frame's own time */ val running get() = rate > 1.0001f || was > 1.0001f
    private var was = 1f
    /** a frame of [dt] goes by; the seconds of the scene in it */
    fun tick(dt: Float, hurry: Boolean): Float {
        was = rate; val by = dt * (fast - 1f) / EASE; rate = if (hurry) min(fast, rate + by) else max(1f, rate - by)
        if (!running) { steps = 1; step = dt; return dt }
        val s = dt * (was + rate) * 0.5f; steps = ceil(s / STEP - 1e-3f).toInt().coerceIn(1, MOST); step = s / steps; return s
    }
    /** the bodies' part of a frame of [dt]: [pose] once for every step, with its seconds, how long before the frame's end it ends (the scene has to be put back there), and whether it is the last */
    inline fun play(dt: Float, pose: (sec: Float, back: Float, last: Boolean) -> Unit) { if (dt <= 0f || !running) pose(dt, 0f, true) else for (i in 0 until steps) pose(step, (steps - 1 - i) * step, i == steps - 1) }
    fun reset() { rate = 1f; was = 1f; steps = 1; step = 0f }
}
