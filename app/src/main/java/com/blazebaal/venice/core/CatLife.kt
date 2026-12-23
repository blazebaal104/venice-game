// Mosè, the cat of San Lorenzo: what he does with his day (asleep rolled up, asleep stretched out, awake, sitting, a long stretch between one thing and the next)
// and how his bones lie for it. Five poses made on the model's own skeleton (tools/blender/cat_pose.py); everything that lives between them is worked out here:
// breath, ears, tail, eyelids, where he looks, what a hand on his back does to him. No graphics: render/Mose draws him.
package com.blazebaal.venice.core

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.InflaterInputStream
import kotlin.math.*

class CatData(s: InputStream) {
    /** a corner: x y z, normal, u v, four bones, how much of each */ val corners: FloatArray; val index: ShortArray; val bones: Int; val parent: IntArray; /** what takes a corner from the model into its bone: 3 rows of 4 */ val back: FloatArray; /** pose x bone x (quaternion x y z w, place in the parent) */ val poses: Array<FloatArray>
    init {
        val d = DataInputStream(ByteArrayInputStream(InflaterInputStream(s).readBytes())); val nv = d.readInt(); val ni = d.readInt(); bones = d.readInt(); val np = d.readInt()
        corners = FloatArray(nv * 16) { d.readFloat() }; index = ShortArray(ni) { d.readShort() }; parent = IntArray(bones) { d.readInt() }; back = FloatArray(bones * 12) { d.readFloat() }; poses = Array(np) { FloatArray(bones * 7) { d.readFloat() } }
        // the short way round from one pose to the next
        for (p in 1 until np) for (b in 0 until bones) { val i = b * 7; var k = 0f; for (c in 0..3) k += poses[0][i + c] * poses[p][i + c]; if (k < 0f) for (c in 0..3) poses[p][i + c] = -poses[p][i + c] }
    }
}

class CatLife(val data: CatData, seed: Long = 5L) {
    enum class Does { /** rolled up */ CURL, /** on his belly, the head on his paws */ SLEEP, /** the same, the head up */ WATCH, SIT, STRETCH }
    private val r = java.util.Random(seed); var does = Does.CURL; private set; private var left = 18f; private var next = Does.WATCH
    private val w = FloatArray(5).also { it[0] = 1f }; private var t = 0f
    /** the hand on him: 0..1, and where along his back (0 the neck, 1 the root of the tail) */ var petted = 0f; private set; var strokeAt = 0f; private set; private var pet = -1f; private var petT = 0f
    /** how loud he purrs, 0..1 */ var purr = 0f; private set
    val stroking get() = pet >= 0f; /** seconds into being stroked, and how long that lasts */ val strokeT get() = pet
    private var lid = 1f; private var blink = 0f; private var blinkT = 3f; private val ear = FloatArray(2); private val earV = FloatArray(2); private var earT = 2f; private var tailT = 4f; private var tail = 0f; private var tailTo = 0f; private var lookY = 0f; private var lookP = 0f; private var wanderT = 0f; private var wanderY = 0f; private var wanderP = 0f
    /** what draws him takes these: 3 rows of 4 a bone, from the model's rest to where it is now (metres, the ground at 0, looking along -y) */ val skin = FloatArray(data.bones * 12)
    private val m = FloatArray(data.bones * 12); private val extra = arrayOfNulls<FloatArray>(data.bones); private val ex = Array(28) { FloatArray(9) }; private var exN = 0
    companion object { const val STROKE = 7.2f; const val HIPS = 1; const val SPINE = 10; const val NECK = 22; const val NECK1 = 23; const val HEAD = 24; const val TAIL = 27; const val EAR = 34; const val LID = 36 }

    /** somebody strokes him. A sleeping cat wakes up a little for it */
    fun stroke() { if (pet >= 0f) return; pet = 0f; if (does == Does.CURL || does == Does.SLEEP) { go(Does.WATCH, 20f); next = Does.SIT } else left = max(left, STROKE + 6f) }
    private val was = FloatArray(5).also { it[0] = 1f }; private var since = 9f
    private fun go(d: Does, s: Float) { if (d != does) { w.copyInto(was); since = 0f }; does = d; left = s }
    private fun sm(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

    /** [ex],[ey],[ez]: whose eyes he could look at, in his own frame (metres); [near]: that they are close */
    fun update(dt: Float, ex: Float, ey: Float, ez: Float, near: Boolean) {
        t = (t + dt) % 3600f; left -= dt
        if (left <= 0f) when (does) {
            Does.CURL, Does.SLEEP -> { go(Does.WATCH, 9f + 10f * r.nextFloat()); next = if (r.nextFloat() < 0.7f) Does.STRETCH else Does.SLEEP }
            Does.WATCH -> if (next == Does.STRETCH) go(Does.STRETCH, 5.2f) else go(next, if (next == Does.SIT) 16f + 14f * r.nextFloat() else 45f + 50f * r.nextFloat())
            Does.STRETCH -> go(Does.SIT, 18f + 16f * r.nextFloat())
            Does.SIT -> { go(Does.WATCH, 7f + 6f * r.nextFloat()); next = if (r.nextFloat() < 0.6f) Does.CURL else Does.SLEEP }
        }
        // from one pose into the next in a second and a half, softly at both ends
        since += dt; val k = sm(since / 1.7f); for (i in 0..4) w[i] = was[i] + ((if (i == does.ordinal) 1f else 0f) - was[i]) * k
        if (pet >= 0f) { pet += dt; if (pet > STROKE) pet = -1f }
        val on = if (pet >= 0f) sm((pet - 1.0f) / 0.5f) * (1f - sm((pet - STROKE + 0.9f) / 0.7f)) else 0f; petted += (on - petted) * (1f - exp(-dt * 6f)); strokeAt = strokePlace(pet)
        purr += ((if (petted > 0.2f) 1f else if (does == Does.CURL) 0.06f else 0f) - purr) * (1f - exp(-dt * (if (petted > 0.2f) 1.6f else 0.35f)))
        val asleep = does == Does.CURL || does == Does.SLEEP
        // eyelids: shut asleep, half shut when he is stroked, now and then a blink
        blinkT -= dt; if (blinkT <= 0f) { blinkT = 2.5f + 5f * r.nextFloat(); blink = 1f }; blink = max(0f, blink - dt * 5f); val shut = if (asleep) 1f else max(0.10f + 0.62f * petted, sin(PI.toFloat() * blink)); lid += (shut - lid) * (1f - exp(-dt * (if (blink > 0f) 26f else 4f)))
        // ears: flicks, more of them when something touches him
        earT -= dt; if (earT <= 0f) { earT = (if (petted > 0.3f) 0.7f else if (asleep) 5f else 2.4f) * (0.5f + r.nextFloat()); earV[r.nextInt(2)] += (if (r.nextBoolean()) 1f else -1f) * (7f + 6f * r.nextFloat()) }
        for (i in 0..1) { earV[i] += (-ear[i] * 260f - earV[i] * 17f) * dt; ear[i] += earV[i] * dt }
        tailT -= dt; if (tailT <= 0f) { tailT = (if (asleep) 6f else 1.6f) * (0.6f + r.nextFloat()); tailTo = (r.nextFloat() * 2f - 1f) * (if (asleep) 0.22f else 0.55f) }; tail += (tailTo - tail) * (1f - exp(-dt * 3.2f))
        // where he looks: at you when you are near and he is awake, else about
        wanderT -= dt; if (wanderT <= 0f) { wanderT = 1.5f + 3.5f * r.nextFloat(); wanderY = (r.nextFloat() * 2f - 1f) * 0.7f; wanderP = (r.nextFloat() * 2f - 1f) * 0.18f }
        var yaw = wanderY; var pitch = wanderP; if (near && petted < 0.4f) { yaw = atan2(ex, -ey + 0.0001f).coerceIn(-1.05f, 1.05f); pitch = atan2(ez - 0.25f, hypot(ex, ey)).coerceIn(-0.3f, 0.75f) }
        if (petted > 0.1f) { yaw += (0.28f * sin(t * 1.7f) - yaw) * petted; pitch += (0.42f - pitch) * petted }; if (asleep || does == Does.STRETCH) { yaw = 0f; pitch = 0f }
        lookY += (yaw - lookY) * (1f - exp(-dt * 3.4f)); lookP += (pitch - lookP) * (1f - exp(-dt * 3.4f)); pose()
    }
    /** the hand's way: down the back from the neck to the tail, lifted, and again */
    private fun strokePlace(p: Float): Float { if (p < 0f) return 0f; val u = ((p - 1.2f) / 1.55f).coerceAtLeast(0f); val f = u - floor(u); return if (f < 0.72f) sm(f / 0.72f) else 1f - sm((f - 0.72f) / 0.28f) }
    /** how far the hand is off him on its way back to the neck, 0..1 */ fun lifted(): Float { if (pet < 0f) return 1f; val u = ((pet - 1.2f) / 1.55f).coerceAtLeast(0f); val f = u - floor(u); val up = if (f < 0.72f) 0f else sin(PI.toFloat() * (f - 0.72f) / 0.28f); return max(up, 1f - sm((pet - 0.75f) / 0.5f) * (1f - sm((pet - STROKE + 0.8f) / 0.7f))) }

    private fun turn(b: Int, ax: Float, ay: Float, az: Float, a: Float) {
        val m = ex[exN++]; val c = cos(a); val s = sin(a); val q = 1f - c; m[0] = c + ax * ax * q; m[1] = ax * ay * q - az * s; m[2] = ax * az * q + ay * s; m[3] = ay * ax * q + az * s; m[4] = c + ay * ay * q; m[5] = ay * az * q - ax * s; m[6] = az * ax * q - ay * s; m[7] = az * ay * q + ax * s; m[8] = c + az * az * q
        val o = extra[b]; if (o == null) extra[b] = m else { val z = FloatArray(9); for (i in 0..2) for (j in 0..2) z[i * 3 + j] = m[i * 3] * o[j] + m[i * 3 + 1] * o[3 + j] + m[i * 3 + 2] * o[6 + j]; extra[b] = z }
    }
    private fun pose() {
        exN = 0; extra.fill(null); val nb = data.bones; val lying = w[0] + w[1] + w[2]
        val br = sin(t * 2f * PI.toFloat() / 3.4f); val deep = 0.016f + 0.014f * (w[0] + w[1]); val hum = if (purr > 0.1f) 0.0012f * purr * sin(t * 2f * PI.toFloat() * 24f) else 0f
        turn(NECK, 0f, 0f, 1f, lookY * 0.35f); turn(NECK1, 0f, 0f, 1f, lookY * 0.25f)
        // the head turns and nods about its own ears' line, and leans into the hand
        val cy = cos(lookY * 0.8f); val sy = sin(lookY * 0.8f); turn(HEAD, cy, sy, 0f, -lookP); turn(HEAD, 0f, 0f, 1f, lookY * 0.4f); turn(HEAD, 0f, 1f, 0f, 0.22f * petted * sin(t * 1.3f))
        // the back comes up under the hand
        val arch = petted * (0.04f + 0.06f * strokeAt); turn(SPINE, 1f, 0f, 0f, arch * (1f - 0.6f * lying)); turn(SPINE + 2, 1f, 0f, 0f, -arch * (1f - 0.6f * lying))
        for (i in 0..4) turn(TAIL + i, 0f, 0f, 1f, tail * (0.10f + 0.10f * i) * (1f + sin(t * 1.9f - i * 0.6f) * 0.5f)); if (petted > 0.05f && lying < 0.5f) turn(TAIL, 1f, 0f, 0f, 0.5f * petted)
        for (i in 0..nb - 1) {
            var qx = 0f; var qy = 0f; var qz = 0f; var qw = 0f; var px = 0f; var py = 0f; var pz = 0f; val k = i * 7
            for (p in 0..4) { val g = w[p]; if (g < 0.002f) continue; val a = data.poses[p]; qx += a[k] * g; qy += a[k + 1] * g; qz += a[k + 2] * g; qw += a[k + 3] * g; px += a[k + 4] * g; py += a[k + 5] * g; pz += a[k + 6] * g }
            // the lids and ears are his own business, not the pose's
            if (i >= LID) { val a = data.poses[2]; qx = a[k]; qy = a[k + 1]; qz = a[k + 2]; qw = a[k + 3] }
            val l = 1f / sqrt(qx * qx + qy * qy + qz * qz + qw * qw); qx *= l; qy *= l; qz *= l; qw *= l
            val a0 = 1f - 2f * (qy * qy + qz * qz); val a1 = 2f * (qx * qy - qz * qw); val a2 = 2f * (qx * qz + qy * qw); val a3 = 2f * (qx * qy + qz * qw); val a4 = 1f - 2f * (qx * qx + qz * qz); val a5 = 2f * (qy * qz - qx * qw); val a6 = 2f * (qx * qz - qy * qw); val a7 = 2f * (qy * qz + qx * qw); val a8 = 1f - 2f * (qx * qx + qy * qy)
            val o = i * 12; val pa = data.parent[i]
            if (pa < 0) { m[o] = a0; m[o + 1] = a1; m[o + 2] = a2; m[o + 3] = px; m[o + 4] = a3; m[o + 5] = a4; m[o + 6] = a5; m[o + 7] = py; m[o + 8] = a6; m[o + 9] = a7; m[o + 10] = a8; m[o + 11] = pz }
            else { val q = pa * 12; for (y in 0..2) { val b0 = m[q + y * 4]; val b1 = m[q + y * 4 + 1]; val b2 = m[q + y * 4 + 2]; m[o + y * 4] = b0 * a0 + b1 * a3 + b2 * a6; m[o + y * 4 + 1] = b0 * a1 + b1 * a4 + b2 * a7; m[o + y * 4 + 2] = b0 * a2 + b1 * a5 + b2 * a8; m[o + y * 4 + 3] = b0 * px + b1 * py + b2 * pz + m[q + y * 4 + 3] } }
            if (i >= EAR) { // about the head's own side-to-side line (the ears: a little outwards too)
                val h = HEAD * 12; val bk = data.back; fun ax(y: Int, c: Int) = m[h + y * 4] * bk[h + c] + m[h + y * 4 + 1] * bk[h + 4 + c] + m[h + y * 4 + 2] * bk[h + 8 + c]
                val x0 = ax(0, 0); val x1 = ax(1, 0); val x2 = ax(2, 0)
                if (i < LID) { val s = i - EAR; val z0 = ax(0, 2); val z1 = ax(1, 2); val z2 = ax(2, 2); turn(i, z0, z1, z2, ear[s] * (if (s == 0) 1f else -1f)); turn(i, x0, x1, x2, -0.5f * abs(ear[s]) - 0.35f * petted * (if (strokeAt < 0.25f) 1f else 0.25f)) }
                else turn(i, x0, x1, x2, (if ((i - LID) % 2 == 0) 1.75f else -1.47f) * lid) }
            extra[i]?.let { e -> for (x in 0..2) { val c0 = m[o + x]; val c1 = m[o + 4 + x]; val c2 = m[o + 8 + x]; m[o + x] = e[0] * c0 + e[1] * c1 + e[2] * c2; m[o + 4 + x] = e[3] * c0 + e[4] * c1 + e[5] * c2; m[o + 8 + x] = e[6] * c0 + e[7] * c1 + e[8] * c2 } }
        }
        for (i in 0 until nb) { val o = i * 12; val b = data.back
            // breath: the ribs widen and the back lifts, about the bone itself
            val g = if (i in SPINE..SPINE + 2) (floatArrayOf(0.7f, 1f, 0.7f)[i - SPINE] * deep * br + hum) else 0f
            for (y in 0..2) for (x in 0..3) skin[o + y * 4 + x] = (m[o + y * 4] * b[o + x] + m[o + y * 4 + 1] * b[o + 4 + x] + m[o + y * 4 + 2] * b[o + 8 + x]) + (if (x == 3) m[o + y * 4 + 3] else 0f)
            if (g != 0f) for (y in 0..2) { val c = m[o + y * 4 + 3]; val s = 1f + g; for (x in 0..3) skin[o + y * 4 + x] = if (x == 3) c + (skin[o + y * 4 + 3] - c) * s else skin[o + y * 4 + x] * s } }
    }
    /** a point on his back, [u] from the neck (0) to the root of the tail (1), just on the fur: in his frame; [out]: x y z, then which way the back runs there */
    fun back(u: Float, out: FloatArray) {
        val b = intArrayOf(SPINE + 3, SPINE + 2, SPINE + 1, SPINE, HIPS); val f = u.coerceIn(0f, 1f) * 4f; val i = min(3, f.toInt()); val k = f - i; val p = b[i] * 12; val q = b[i + 1] * 12; for (c in 0..2) { out[c] = m[p + c * 4 + 3] * (1f - k) + m[q + c * 4 + 3] * k; out[3 + c] = m[q + c * 4 + 3] - m[p + c * 4 + 3] }
        out[2] += 0.062f; val l = 1f / max(1e-4f, sqrt(out[3] * out[3] + out[4] * out[4] + out[5] * out[5])); for (c in 3..5) out[c] *= l
    }
}
