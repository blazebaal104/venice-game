// Real people's movements (motion capture, from Mixamo) for the moments where a hand-made pose shows: getting down on a
// knee, getting up, heart massage, waving for help. assets/jobs/ambulance/mocap.bin, made by tools/actor/mocap_export.py:
// every joint's turn away from the bind pose in a person's own space (x left, y backwards, z up), so that it fits any
// character of core/BodyRig. BodyPose lays it over its own pose: hands that hold something still reach it exactly.
package com.blazebaal.venice.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

object Mocap {
    const val HIPS = 0; const val CHEST = 1; const val NECK = 2; const val HEAD = 3
    /** then left, right of each */
    const val CLAV = 4; const val UPPER = 6; const val FORE = 8; const val HAND = 10; const val THIGH = 12; const val CALF = 14; const val FOOT = 16; const val TOE = 18
    const val BONES = 20

    class Clip(val name: String, val fps: Int, val frames: Int, val loop: Boolean, /** upper arm, forearm, thigh, calf; left, right: which way they point in the bind pose */ val dir: FloatArray,
               /** hips, left ankle, right ankle: in leg lengths, z over a flat foot's ankle */ val place: FloatArray, val turn: FloatArray) {
        val seconds get() = (frames - 1f) / fps
        /** the pose at [t] seconds: 9 places and 4 numbers per joint into [o]; [mirror]: left and right changed over */
        fun at(t: Float, mirror: Boolean, o: FloatArray) {
            val len = seconds; val u = (if (loop) ((t % len) + len) % len else t.coerceIn(0f, len)) * fps
            val i = min(frames - 2, u.toInt()); val f = (u - i).coerceIn(0f, 1f)
            for (k in 0 until 9) { val v = place[i * 9 + k] + (place[i * 9 + 9 + k] - place[i * 9 + k]) * f
                if (!mirror) o[k] = v else o[if (k < 3) k else if (k < 6) k + 3 else k - 3] = if (k % 3 == 0) -v else v }
            for (b in 0 until BONES) {
                val a = (i * BONES + b) * 4; val c = a + BONES * 4; val to = 9 + 4 * (if (mirror && b >= CLAV) b xor 1 else b)
                val sg = if (turn[a] * turn[c] + turn[a + 1] * turn[c + 1] + turn[a + 2] * turn[c + 2] + turn[a + 3] * turn[c + 3] < 0f) -1f else 1f
                for (k in 0..3) o[to + k] = turn[a + k] + (turn[c + k] * sg - turn[a + k]) * f
                if (mirror) { o[to + 2] = -o[to + 2]; o[to + 3] = -o[to + 3] }
                unit(o, to)
            }
        }
    }
    const val SIZE = 9 + BONES * 4
    fun unit(o: FloatArray, a: Int) { val l = 1f / max(1e-6f, sqrt(o[a] * o[a] + o[a + 1] * o[a + 1] + o[a + 2] * o[a + 2] + o[a + 3] * o[a + 3])); for (k in 0..3) o[a + k] *= l }
    /** part [f] of the way from pose [a] to pose [b], into [b] */
    fun blend(a: FloatArray, b: FloatArray, f: Float) {
        for (k in 0 until 9) b[k] = a[k] + (b[k] - a[k]) * f
        for (j in 0 until BONES) { val q = 9 + j * 4; var d = 0f; for (k in 0..3) d += a[q + k] * b[q + k]; val sg = if (d < 0f) -1f else 1f
            for (k in 0..3) b[q + k] = a[q + k] * sg + (b[q + k] - a[q + k] * sg) * f; unit(b, q) }
    }
    /** pose [p] of somebody something pulls at: [lean] forward (+) from the ankles and the hips, [side] to the left, [twist] of the shoulders to the left, the hips [low] m (of a leg of 0.885) lower */
    fun pulled(p: FloatArray, lean: Float, side: Float, twist: Float, low: Float) {
        p[1] -= sin(lean) * 0.42f; p[0] += sin(side) * 0.42f; p[2] -= low / 0.885f + (1f - cos(lean)) * 0.3f
        for (b in 0 until BONES) { if (b in THIGH until BONES) continue
            val up = if (b == HIPS) 0.45f else 1f; val hd = if (b == HEAD) 0.35f else if (b == NECK) 0.7f else 1f; val q = 9 + b * 4
            before(p, q, 1f, 0f, 0f, lean * up * hd); before(p, q, 0f, 1f, 0f, side * up * hd); before(p, q, 0f, 0f, 1f, twist * (if (b == HIPS) 0.25f else hd)) }
    }
    /** the turn at [q] turned further about an axis of the person's space */
    private fun before(p: FloatArray, q: Int, x: Float, y: Float, z: Float, a: Float) {
        if (a == 0f) return; val c = cos(a / 2); val s = sin(a / 2); val bx = x * s; val by = y * s; val bz = z * s; val w = p[q]; val i = p[q + 1]; val j = p[q + 2]; val k = p[q + 3]
        p[q] = c * w - bx * i - by * j - bz * k; p[q + 1] = c * i + bx * w + by * k - bz * j; p[q + 2] = c * j - bx * k + by * w + bz * i; p[q + 3] = c * k + bx * j - by * i + bz * w
    }
    fun matrix(q: FloatArray, a: Int, o: FloatArray, oo: Int) {
        val w = q[a]; val x = q[a + 1]; val y = q[a + 2]; val z = q[a + 3]
        o[oo] = 1 - 2 * (y * y + z * z); o[oo + 1] = 2 * (x * y - w * z); o[oo + 2] = 2 * (x * z + w * y)
        o[oo + 3] = 2 * (x * y + w * z); o[oo + 4] = 1 - 2 * (x * x + z * z); o[oo + 5] = 2 * (y * z - w * x)
        o[oo + 6] = 2 * (x * z - w * y); o[oo + 7] = 2 * (y * z + w * x); o[oo + 8] = 1 - 2 * (x * x + y * y)
    }

    @Volatile private var clips: Map<String, Clip> = emptyMap()
    /** null as long as the file isn't loaded: everybody then moves the hand-made way */
    fun clip(name: String): Clip? = clips[name]
    /** for the checker: every recording there is */ fun names(): Set<String> = clips.keys
    fun load(s: InputStream) {
        val b = ByteBuffer.wrap(s.readBytes()).order(ByteOrder.LITTLE_ENDIAN); val m = ByteArray(4); b.get(m); require(String(m) == "MOC1") { "not a mocap file" }
        val out = HashMap<String, Clip>(clips)
        repeat(b.int) {
            val nm = ByteArray(12); b.get(nm); val name = String(nm).trimEnd('\u0000'); val fps = b.int; val n = b.int; val loop = b.int == 1; require(b.int == BONES && n in 2..5000) { "mocap $name" }
            val dir = FloatArray(24) { b.float }; val pl = FloatArray(n * 9); val tu = FloatArray(n * BONES * 4)
            for (i in 0 until n) { for (k in 0 until 9) pl[i * 9 + k] = b.float; for (k in 0 until BONES * 4) tu[i * BONES * 4 + k] = b.short / 32767f }
            out[name] = Clip(name, fps, n, loop, dir, pl, tu)
        }
        clips = clips + out      // each job brings its own file
    }
}
