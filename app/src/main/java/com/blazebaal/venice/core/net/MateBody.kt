// How an officer holds himself, told to the others about ten times a second: where he is on the launch, how he stands, where his head looks, what he
// has on and in his hand. Whoever rides with him, or lies alongside, shows exactly that (render/CrewScene, render/Driver); the gun goes its own way
// (jobs/RaidRun.gunOf). In the boat's own frame, so that a late message is a late step and never a jump of the boat's length. Pure.
package com.blazebaal.venice.core.net

import com.blazebaal.venice.core.Spot
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs

class MateBody(/** null: he has the wheel */ val spot: Spot?, val x: Float, val y: Float, val z: Float, val yaw: Float, /** where he looks, against the bow, left +; down + */ val look: Float, val pitch: Float, val flags: Int) {
    fun has(f: Int) = flags and f != 0
    fun pack(): ByteArray = ByteBuffer.allocate(SIZE).put((spot?.ordinal ?: 255).toByte()).putShort(cm(x)).putShort(cm(y)).putShort(cm(z)).putShort(an(yaw)).putShort(an(look)).putShort(an(pitch)).putShort(flags.toShort()).array()
    /** nothing anybody could see has changed */
    fun like(o: MateBody?) = o != null && spot == o.spot && flags == o.flags && abs(x - o.x) < 0.01f && abs(y - o.y) < 0.01f && abs(z - o.z) < 0.01f && abs(yaw - o.yaw) < 0.01f && abs(look - o.look) < 0.01f && abs(pitch - o.pitch) < 0.01f
    companion object {
        const val SIZE = 15; /** down on a knee, lying hit, speaking, the laser in his hand, its beam on, the torch, a helmet, the heavy vest */
        const val KNEEL = 1; const val DOWN = 2; const val TALK = 4; const val LASER = 8; const val BEAM = 16; const val TORCH = 32; const val HELMET = 64; const val ARMOUR = 128; /** he has just been hit */ const val HURT = 256
        private fun cm(v: Float) = (v * 100f).coerceIn(-3200f, 3200f).toInt().toShort()
        private fun an(v: Float): Short { val p = PI.toFloat(); var a = if (v.isFinite()) v else 0f; while (a > p) a -= 2 * p; while (a < -p) a += 2 * p; return (a * 10000f).toInt().toShort() }
        fun read(b: ByteArray): MateBody? { if (b.size < SIZE) return null; val q = ByteBuffer.wrap(b); val s = q.get().toInt() and 255; if (s != 255 && s >= Spot.values().size) return null
            fun c(): Float { return q.getShort() / 100f }
            fun a(): Float { return q.getShort() / 10000f }
            return MateBody(if (s == 255) null else Spot.values()[s], c(), c(), c(), a(), a(), a(), q.getShort().toInt() and 0xffff) }
    }
}
