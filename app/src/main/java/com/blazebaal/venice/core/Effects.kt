// Boat spray simulated on the CPU: bow sheets breaking into droplets, the rooster tail thrown up behind the outboard,
// landing splashes and wall impacts. Drawn as instanced, velocity-stretched sprites.
package com.blazebaal.venice.core

import kotlin.math.*
import kotlin.random.Random

class Effects {
    companion object { const val MAX_P = 4500 }
    // ---- droplets: x y z vx vy vz life maxLife size
    val p = FloatArray(MAX_P * 9)
    var count = 0
    /** particle budget scale ("Semplice" phones, set by the renderer like Blast.quality):
     *  fewer, bigger droplets, same read; 1 = Realistica, unchanged */
    var quality = 1f
    private val sizeK get() = 1f + (1f - quality) * 0.6f
    private val rnd = Random(7)
    private var sprayAcc = 0f; private var roosterAcc = 0f; private var mistAcc = 0f

    private fun emit(x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, life: Float, size: Float) {
        if (count >= MAX_P) return
        val o = count * 9
        p[o] = x; p[o + 1] = y; p[o + 2] = z; p[o + 3] = vx; p[o + 4] = vy; p[o + 5] = vz; p[o + 6] = life; p[o + 7] = life; p[o + 8] = size
        count++
    }
    private fun r() = rnd.nextFloat()

    /** something heavy landing in the water at x, y (0..1 how hard): a crown of droplets and a puff of mist */
    fun burst(x: Float, y: Float, strength: Float) {
        val n = max(4, ((30 + 90 * strength) * quality).toInt())
        repeat(n) {
            val a = r() * 6.283f; val sp = 1f + r() * (2f + 5f * strength); val ca = cos(a); val sa = sin(a)
            emit(x + ca * 0.3f, y + sa * 0.3f, 0.05f, ca * sp, sa * sp, 2f + r() * (3f + 6f * strength), 0.6f + r() * 0.8f, (0.03f + r() * 0.05f) * sizeK)
        }
        repeat(max(2, ((4 + 8 * strength) * quality).toInt())) { emit(x, y, 0.2f, r() - 0.5f, r() - 0.5f, 1f + r() * 2f, 1.2f + r(), (0.3f + r() * 0.3f) * sizeK) }
    }

    /** a few small drops from (x, y, z): [out] m/s to the sides, [up] m/s up (a float, a fish, a dripping net) */
    fun drops(x: Float, y: Float, z: Float, n: Int, out: Float, up: Float, size: Float) {
        for (i in 0 until n) { val a = r() * 6.283f; val sp = out * (0.3f + 0.7f * r()); emit(x + cos(a) * 0.04f, y + sin(a) * 0.04f, z, cos(a) * sp, sin(a) * sp, up * (0.4f + 0.6f * r()), 0.45f + r() * 0.4f, size * (0.6f + 0.8f * r()) * sizeK) }
    }
    /** an oar's blade at x, y: [k] how hard, thrown towards (dx, dy); [n] drops */
    fun oar(x: Float, y: Float, z: Float, k: Float, dx: Float, dy: Float, n: Int) {
        repeat(max(1, (n * quality).toInt())) { val a = r() * 6.283f; val s = r() * (0.35f + 0.9f * k)
            emit(x + cos(a) * 0.12f, y + sin(a) * 0.12f, z, dx * k * (0.4f + r()) + cos(a) * s, dy * k * (0.4f + r()) + sin(a) * s, (0.5f + 1.9f * r()) * k, 0.35f + r() * 0.4f, (0.016f + r() * 0.028f) * sizeK) }
    }

    fun update(dt: Float, b: Boat, throttle: Float, prop: Float = WakeWaves.RUNABOUT) {
        if (dt <= 0f) return
        val c = cos(b.heading); val s = sin(b.heading)
        val spd = abs(b.surge)
        val vx = b.surge * c - b.sway * s; val vy = b.surge * s + b.sway * c
        val thr = abs(throttle)
        // 0 = trimmed fully in (bow down), 1 = trimmed fully out (bow up)
        val tOut = ((b.trim + 1f) * 0.5f).coerceIn(0f, 1f)
        if (!b.airborne && spd > 1.5f) {
            // bow spray: water peels off both chines, thrown out, up and back in thin sheets. Trimmed in, the bow is
            // buried and throws a lot of spray far forward; trimmed out, only the aft part of the hull is wet.
            sprayAcc += dt * quality * ((spd - 1.5f) / 5f).coerceIn(0f, 1f) * min(spd * 12f + abs(b.vz) * 40f, 350f) * (1.35f - 0.7f * tOut) * (1f - 0.8f * ((spd - 16f) / 14f).coerceIn(0f, 1f))   // flat out the bow is clear of the water: little spray
            // porpoising: every time the bow slams back down it throws a burst of white water
            if (b.porpoise > 0.25f) sprayAcc += dt * quality * 1400f * b.porpoise * b.slam
            while (sprayAcc > 1f) {
                sprayAcc -= 1f
                val side = if (rnd.nextBoolean()) 1f else -1f
                val lx = Boat.HALF_LEN * (0.15f - 0.45f * tOut + r() * 0.5f); val ly = side * Boat.HALF_BEAM * (0.9f + r() * 0.15f)
                val wx = b.x + lx * c - ly * s; val wy = b.y + lx * s + ly * c
                val nx = -s * side; val ny = c * side
                val outV = 0.6f + min(spd, 10f) * (0.06f + 0.08f * r())        // two thin sheets close along the hull (at most ~1 beam out), not a snow of drops
                val back = 0.35f + 0.35f * r()
                val up = 0.8f + min(spd, 24f) * (0.08f + 0.12f * r())
                emit(wx, wy, b.z + 0.05f, vx * back + nx * outV, vy * back + ny * outV, up * 0.7f, 0.3f + r() * 0.3f, (0.04f + r() * 0.05f) * sizeK)   // fewer, bigger drops that fall back within ~0.5 s
                if (r() < 0.10f) emit(wx, wy, b.z + 0.2f, vx * 0.3f + nx * outV * 0.5f, vy * 0.3f + ny * outV * 0.5f, up * 0.5f, 1.0f + r(), (0.28f + r() * 0.2f) * sizeK)
            }
        }
        // rooster tail: the outboard's lower unit throws a column of water up and back; it arcs over and falls into
        // the wash behind the boat. Taller, longer and denser the faster you go (and the harder the throttle), and
        // shaped by the trim: trimmed in it is a low, wide, flat fan of white water; trimmed out the prop runs close
        // to the surface and throws a tall, narrow column (the "big rooster tail" of a boat trimmed too high).
        if (!b.airborne && spd > 5f && thr > 0.2f) {
            val k = ((spd - 5f) / 34f).coerceIn(0f, 1f)           // 0 at 18 km/h .. 1 at 140 km/h
            val tall = 0.5f + 1.0f * tOut * tOut + 0.25f * tOut    // 0.5x trimmed in .. 1.75x trimmed out
            val wide = 1.45f - 0.85f * tOut
            val lx = -prop
            val bx = b.x + lx * c; val by = b.y + lx * s
            roosterAcc += dt * quality * (66f + 220f * k) * (0.5f + 0.5f * thr) * (0.65f + 0.6f * tOut)
            while (roosterAcc > 1f) {
                roosterAcc -= 1f
                val lat = (r() - 0.5f) * (0.25f + 0.35f * k) * wide
                // the jet leaves the lower unit backwards relative to the boat, so in the world it keeps most of the
                // boat's speed: the arc trails 3..9 m behind the motor and falls back into the wash
                val keep = 0.94f - 0.06f * k - 0.03f * r()
                val vz = (1.15f + 3.7f * k) * (0.7f + 0.45f * r()) * (0.6f + 0.4f * thr) * tall
                val side = (r() - 0.5f) * (0.5f + 1.2f * k) * wide
                emit(bx - s * lat, by + c * lat, b.z - 0.05f,
                    vx * keep - s * side, vy * keep + c * side, vz,
                    0.23f + 0.32f * r() * (0.5f + k), (0.04f + r() * (0.04f + 0.05f * k)) * sizeK)
            }
            // the thick white base of the column and a veil of mist drifting off the top
            mistAcc += dt * quality * (4f + 12f * k)
            while (mistAcc > 1f) {
                mistAcc -= 1f
                val keep = 0.92f - 0.04f * k
                emit(bx + (r() - 0.5f) * 0.4f * wide, by + (r() - 0.5f) * 0.4f * wide, b.z + 0.1f,
                    vx * keep, vy * keep, (0.8f + 3.5f * k) * (0.6f + 0.6f * r()) * (0.6f + 0.4f * tall),
                    0.30f + r() * 0.30f, (0.26f + r() * (0.14f + 0.13f * k)) * sizeK)
            }
        }
        // landing splash
        if (b.splash > 1.5f) {
            val n = (b.splash * 40 * quality).toInt().coerceAtMost(260)
            for (i in 0 until n) {
                val a = r() * 6.283f; val rr = Boat.HALF_BEAM * (0.6f + r() * 0.8f); val ca = cos(a); val sa = sin(a)
                val ox = ca * rr; val oy = sa * rr * 1.8f
                emit(b.x + ox * c - oy * s, b.y + ox * s + oy * c, b.z, vx * 0.4f + ca * 2.5f, vy * 0.4f + sa * 2.5f, 2f + r() * b.splash * 0.9f, 0.7f + r() * 0.7f, (0.2f + r() * 0.25f) * sizeK)
            }
            b.splash = 0f
        }
        // wall impact spray
        if (b.wallHit > 2f) {
            for (i in 0 until (b.wallHit * 20 * quality).toInt().coerceAtMost(160)) {
                val lx = Boat.HALF_LEN * 0.9f
                emit(b.x + lx * c, b.y + lx * s, b.z + 0.3f, -vx * 0.2f + (r() - 0.5f) * 4f, -vy * 0.2f + (r() - 0.5f) * 4f, 1.5f + r() * 3f, 0.6f + r() * 0.5f, (0.15f + r() * 0.2f) * sizeK)
            }
            b.wallHit = 0f
        }
        // integrate droplets
        var i = 0
        val dragK = exp(-dt * 1.1f)
        while (i < count) {
            val o = i * 9
            p[o + 6] -= dt
            if (p[o + 6] <= 0f || (p[o + 2] < -0.25f && p[o + 5] < 0f)) {
                val last = (count - 1) * 9
                for (k in 0 until 9) p[o + k] = p[last + k]
                count--; continue
            }
            p[o + 5] -= 9.81f * dt
            p[o + 3] *= dragK; p[o + 4] *= dragK
            p[o] += p[o + 3] * dt; p[o + 1] += p[o + 4] * dt; p[o + 2] += p[o + 5] * dt
            i++
        }
    }

    /** One instance per droplet: x, y, z, vx, vy, vz, life fraction, size. Returns the instance count. */
    fun buildInstances(out: FloatArray): Int {
        val n = min(count, out.size / 8)
        for (i in 0 until n) {
            val b = i * 9; val o = i * 8
            out[o] = p[b]; out[o + 1] = p[b + 1]; out[o + 2] = p[b + 2]
            out[o + 3] = p[b + 3]; out[o + 4] = p[b + 4]; out[o + 5] = p[b + 5]
            out[o + 6] = p[b + 6] / p[b + 7]; out[o + 7] = p[b + 8]
        }
        return n
    }
}
