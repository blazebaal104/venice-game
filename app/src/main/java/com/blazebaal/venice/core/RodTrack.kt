// The fishing rod as the hands of the owner's two recordings hold it (assets/jobs/fishing_rod.bin, tools/actor/mocap_fishing.py):
// for each frame where the left hand has it, which way it points, which side its reel hangs from, whether the right hand is on the
// grip above or winds the handle, and how far the handle has turned. core/FishStage puts the rod there and the hands of any body go to it.
package com.blazebaal.venice.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class RodTrack(val name: String, val fps: Int, val frames: Int, private val d: FloatArray) {
    val seconds get() = (frames - 1f) / fps
    /** at [t] s: 0-2 the left hand (ahead, to the left, up; leg lengths), 3-5 the rod's way, 6-8 away from its reel (both unit), 9 the right hand on the grip (1) or on the handle (0), 10 the handle's turn (rad) */
    fun at(t: Float, loop: Boolean, o: FloatArray) {
        val len = seconds; val u = (if (loop) ((t % len) + len) % len else t.coerceIn(0f, len)) * fps; val i = min(frames - 2, u.toInt()); val f = (u - i).coerceIn(0f, 1f)
        for (k in 0 until N) o[k] = d[i * N + k] + (d[i * N + N + k] - d[i * N + k]) * f
        unit(o, 3); val p = o[3] * o[6] + o[4] * o[7] + o[5] * o[8]; for (k in 0..2) o[6 + k] -= o[3 + k] * p; unit(o, 6)
    }
    companion object {
        const val N = 11
        fun unit(o: FloatArray, a: Int) { val l = 1f / max(1e-5f, sqrt(o[a] * o[a] + o[a + 1] * o[a + 1] + o[a + 2] * o[a + 2])); for (k in 0..2) o[a + k] *= l }
        /** in the cast (s): how long the rod goes back before it waits there; the frame the tip is fastest forward, where the line goes; the right hand takes the handle, and lets go of it; the end */
        const val BACK = 1.42f; const val WHIP = 116f / 60f; const val WIND = 4.72f; const val WOUND = 8.40f; const val END = 8.75f
        /** where in the cast the wind-up is, [t] s after the finger went down: its own pace, then a breath at the back */
        fun windUp(t: Float) = if (t < BACK) t else BACK + 0.045f * sin((t - BACK) * 1.7f)
        @Volatile var cast: RodTrack? = null; private set
        @Volatile var idle: RodTrack? = null; private set
        fun load(s: InputStream) {
            val b = ByteBuffer.wrap(s.readBytes()).order(ByteOrder.LITTLE_ENDIAN); val m = ByteArray(4); b.get(m); require(String(m) == "ROD1") { "not a rod file" }
            repeat(b.int) { val nm = ByteArray(12); b.get(nm); val name = String(nm).trimEnd('\u0000'); val fps = b.int; val n = b.int; val d = FloatArray(n * N) { b.float }; val r = RodTrack(name, fps, n, d); if (name == "f_cast") cast = r else idle = r }
        }
    }
}
