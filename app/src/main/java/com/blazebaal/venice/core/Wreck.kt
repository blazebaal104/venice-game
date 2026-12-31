// The boat's health, what damage does to it (smoking engine, broken windscreen, the engine cover torn off), and
// the explosion when it's gone: a fireball that rolls up into black smoke, embers, and the boat itself broken into
// pieces flung through the air that splash down and float. Pure simulation; GameRenderer draws it.
package com.blazebaal.venice.core

import kotlin.math.*
import kotlin.random.Random

/** Damage counted in hits, not hit points: knocks and scrapes don't count, every real crash does - one of five.
 *  The boat shows it more each time (dents and scrapes, then smoke, then the windscreen goes, then the engine
 *  cover and sometimes a piece of the boat); the fifth blows it up. */
class Damage {
    companion object { const val MAX = 5 }
    var hits = 0; private set
    val dead get() = hits >= MAX
    var glassBroken = false; private set
    var cowlLost = false; private set
    var glassJustBroke = false; var cowlJustLost = false
    var hitFlash = 0f                  // 1 on a counted hit, fading: the HUD dot flashes
    private var lastAt = -10.0         // one crash bounces the hull more than once: counted once

    fun reset() { hits = 0; glassBroken = false; cowlLost = false; hitFlash = 0f; lastAt = -10.0 }

    /** how hard a hit is: m/s into it, softened for a glancing blow and for soft things (a moored boat) */
    fun severity(speed: Float, kind: Int, headOn: Float): Float {
        val hardness = when (kind) { 5, 6, 7, 8 -> 0.55f; 15, 16, 17, 18 -> 0.7f; 4 -> 0.85f; 2 -> 0.9f; 3 -> 1.15f; else -> 1f }       // a boat under way hits back harder
        return speed * hardness * (0.5f + 0.5f * headOn.coerceIn(0f, 1f))
    }
    /** true when this hit counted (a real crash: about 25 km/h square into stone, more at an angle or into a soft
     *  boat); `now` in seconds */
    fun hit(speed: Float, kind: Int, headOn: Float, now: Double): Boolean {
        if (dead || now - lastAt < 1.2) return false
        if (severity(speed, kind, headOn) < 6.5f) return false
        lastAt = now
        hits++; hitFlash = 1f
        if (hits >= 3 && !glassBroken) { glassBroken = true; glassJustBroke = true }
        if (hits >= 4 && !cowlLost) { cowlLost = true; cowlJustLost = true }
        return true
    }
    /** what the engine smoke goes by: 100 healthy .. 0 */
    val smokeHealth get() = when (hits) { 0, 1 -> 100f; 2 -> 38f; 3 -> 22f; else -> 6f }
    fun power() = if (hits >= 4) 0.72f else 1f
}

class Blast {
    companion object { const val MAX = 1600; private const val S = 15; private const val HEAT_K = 1.15f; const val OUT = 9 }
    // x y z vx vy vz age life s0 s1 heat0 kind seed rot rotVel (0 fire turning to smoke, 1 smoke, 2 ember / glass, 3 bits of hull, 4 shockwave ring)
    private val p = FloatArray(MAX * S)
    var n = 0; private set
    /** particle budget scale ("Semplice" phones): fewer, bigger puffs, same read */
    var quality = 1f
    private fun cnt(k: Int) = max(2, (k * quality).toInt())
    private val rnd = Random(4)
    private fun r() = rnd.nextFloat()
    private fun rr(a: Float, b: Float) = a + (b - a) * r()

    private fun add(x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, delay: Float, life: Float, s0: Float, s1: Float, heat: Float, kind: Int) {
        if (n >= MAX) return
        val o = n * S
        p[o] = x; p[o + 1] = y; p[o + 2] = z; p[o + 3] = vx; p[o + 4] = vy; p[o + 5] = vz; p[o + 6] = -delay; p[o + 7] = life
        p[o + 8] = s0; p[o + 9] = s1; p[o + 10] = heat; p[o + 11] = kind.toFloat()
        p[o + 12] = r(); p[o + 13] = rr(0f, 6.283f); p[o + 14] = rr(-0.55f, 0.55f) * (if (kind == 1) 0.6f else 1f)
        n++
    }

    // ---------------------------------------------------------------- pieces of the boat
    /** a piece flying: mesh index (-1 the engine cover), position of its centre, velocity, spin, and the pose it
     *  had on the boat (m0 = boat model, c0 = its centre then) */
    class Piece(val mesh: Int, val m0: FloatArray, val cx0: Float, val cy0: Float, val cz0: Float) {
        var x = cx0; var y = cy0; var z = cz0; var vx = 0f; var vy = 0f; var vz = 0f
        var ax = 0f; var ay = 0f; var az = 1f; var ang = 0f; var w = 0f
        var burn = 0f; var wet = false; var t = 0f; var rest = false
        fun model(): FloatArray {
            var m = Mat4.translation(x, y, z)
            m = Mat4.mul(m, Mat4.rotAxis(ax, ay, az, ang))
            m = Mat4.mul(m, Mat4.translation(-cx0, -cy0, -cz0))
            return Mat4.mul(m, m0)
        }
    }
    val pieces = ArrayList<Piece>()
    /** splashes to throw (x, y, strength) for the spray effects and the sound */
    val splashes = ArrayList<FloatArray>()

    /** burning fuel on the water: x, y, time left */
    private val pools = ArrayList<FloatArray>()
    fun clear() { n = 0; pieces.clear(); splashes.clear(); pools.clear() }
    /** take over another Blast's particles, pieces and fuel pools (our own wreck at respawn: the burning
     *  debris stays in the world for us to come back to, instead of being cleared with the boat) */
    fun absorb(o: Blast) {
        val room = min(o.n, MAX - n)
        if (room > 0) { System.arraycopy(o.p, 0, p, n * S, room * S); n += room }
        pieces.addAll(o.pieces); pools.addAll(o.pools)
    }
    /** anything to move or draw at all (most of the time: nothing) */
    val active get() = n > 0 || pieces.isNotEmpty() || pools.isNotEmpty()

    /** the hull crumpling where it hit: a spray of fibreglass and wood bits back off the obstacle */
    fun crumble(x: Float, y: Float, z: Float, nx: Float, ny: Float, amount: Float) {
        repeat(cnt((25 + 60 * amount).toInt())) {
            val a = rr(-1.4f, 1.4f); val sp = rr(2f, 9f) * (0.5f + amount)
            val c = cos(a); val sn = sin(a)
            add(x + rr(-0.5f, 0.5f), y + rr(-0.5f, 0.5f), z + rr(0f, 0.6f), (nx * c - ny * sn) * sp, (nx * sn + ny * c) * sp, rr(1f, 7f), 0f, rr(1.2f, 2.5f), rr(0.05f, 0.16f), 0.05f, 0f, 3)
        }
        repeat(cnt((6 + 10 * amount).toInt())) { add(x, y, z + 0.3f, nx * rr(0.5f, 2f), ny * rr(0.5f, 2f), rr(0.5f, 1.5f), 0f, rr(1.5f, 3f), 0.5f, rr(1.8f, 3f), 0.35f, 1) }
    }

    /** a piece breaking off: thrown with (vx, vy, vz) plus a tumble */
    fun fling(pc: Piece, vx: Float, vy: Float, vz: Float, spin: Float, burn: Float) {
        pc.vx = vx; pc.vy = vy; pc.vz = vz
        val a = rr(0f, 6.283f); val e = rr(-1f, 1f); val k = sqrt(1f - e * e)
        pc.ax = cos(a) * k; pc.ay = sin(a) * k; pc.az = e; pc.w = spin * (if (r() < 0.5f) -1f else 1f)
        pc.burn = if (burn > 0f) min(12f, burn * 1.7f) else 0f   // afloat it keeps burning a while (see update)
        pieces.add(pc)
    }

    /** The explosion at x, y, z; the boat was moving at bvx, bvy. Few, big, slow puffs (many small fast ones read
     *  as a firework): a short white-hot flash, a fireball that swells and rolls upward on itself, darkening into
     *  a thick column of black smoke; a handful of dull burning bits, no sparks. */
    fun explode(x: Float, y: Float, z: Float, bvx: Float, bvy: Float) {
        // the flash: a few big hot puffs, gone in a third of a second
        repeat(cnt(6)) { add(x + rr(-0.4f, 0.4f), y + rr(-0.4f, 0.4f), z + rr(0.2f, 0.8f), 0f, 0f, rr(0.5f, 1.5f), 0f, rr(0.28f, 0.4f), 2.5f, rr(8f, 11f), 1f, 0) }
        // the shockwave: a ring racing out low over the water, flattening as it goes (kind 4, drawn pale)
        val ring = cnt(28)
        repeat(ring) {
            val a = it * 6.283f / ring + rr(-0.05f, 0.05f); val sp = rr(16f, 22f)
            add(x + cos(a) * 1.2f, y + sin(a) * 1.2f, 0.35f, cos(a) * sp, sin(a) * sp, 0.4f, 0f, rr(0.7f, 1.0f), rr(0.9f, 1.5f), rr(2.4f, 3.4f), 0f, 4)
        }
        // a fountain of water and spray thrown up round the hull
        repeat(cnt(36)) {
            val a = rr(0f, 6.283f); val sp = rr(3f, 9f)
            add(x + cos(a) * rr(0.5f, 2.2f), y + sin(a) * rr(0.5f, 2.2f), 0.1f, cos(a) * sp, sin(a) * sp, rr(5f, 11f), rr(0f, 0.08f), rr(0.9f, 1.6f), rr(0.3f, 0.7f), rr(1.2f, 2.2f), -1f, 2)
        }
        // the fireball: two pulses (the fuel, then the tank), thrown out slowly and mostly upward
        for (wave in 0 until 2) {
            val delay = wave * 0.18f
            repeat(cnt(if (wave == 0) 46 else 26)) {
                val a = rr(0f, 6.283f); val up = rr(0.35f, 1f); val k = sqrt(1f - up * up)
                val sp = rr(2.5f, 7f) * (if (wave == 0) 1f else 0.7f)
                add(x + rr(-1f, 1f), y + rr(-1f, 1f), z + rr(0f, 1.2f), cos(a) * k * sp + bvx * 0.25f, sin(a) * k * sp + bvy * 0.25f, up * sp + 1.5f,
                    delay + rr(0f, 0.12f), rr(2.2f, 3.6f), rr(1.6f, 2.6f), rr(5f, 8.5f), rr(0.85f, 1f), 0)
            }
        }
        // fuel burning on the water where it came down
        pools.add(floatArrayOf(x, y, rr(6f, 9f)))
        // the black column that rolls up out of the fire, then thins and is gone by ~15 s:
        // dense core early, a few late wisps that erode away (the shader eats the alpha with age)
        repeat(cnt(58)) {
            val late = it >= 46
            add(x + rr(-1.5f, 1.5f), y + rr(-1.5f, 1.5f), z + rr(1f, 3.5f), rr(-0.6f, 0.6f), rr(-0.6f, 0.6f), rr(1.2f, 3.2f),
                if (late) rr(2.5f, 4.5f) else rr(0.3f, 1.8f), if (late) rr(7f, 10f) else rr(5.5f, 9f), rr(2.5f, 4f), rr(9f, 14f), if (late) 0.55f else 0.9f, 1)
        }
        // burning bits and hull debris arcing out in every direction
        repeat(cnt(30)) {
            val a = rr(0f, 6.283f); val up = rr(0.3f, 1f); val k = sqrt(1f - up * up); val sp = rr(5f, 14f)
            add(x, y, z + 0.6f, cos(a) * k * sp + bvx * 0.3f, sin(a) * k * sp + bvy * 0.3f, up * sp, rr(0f, 0.1f), rr(1f, 2.2f), rr(0.12f, 0.22f), 0.12f, 0.7f, 2)
        }
        repeat(cnt(44)) {
            val a = rr(0f, 6.283f); val up = rr(0.15f, 0.95f); val k = sqrt(1f - up * up); val sp = rr(4f, 15f)
            add(x + rr(-1.5f, 1.5f), y + rr(-1.5f, 1.5f), z + rr(0f, 0.8f), cos(a) * k * sp + bvx * 0.35f, sin(a) * k * sp + bvy * 0.35f, up * sp, 0f, rr(1.4f, 2.8f), rr(0.08f, 0.3f), 0.08f, 0f, 3)
        }
    }

    /** seen from inside: the fire comes from [sx], [sy], [sz] (the engine, the console) through where you are ([x], [y], [z]) and past you, glass and burning bits with it */
    fun inside(x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float) {
        val dx = x - sx; val dy = y - sy; val dz = z - sz; val l = max(0.5f, sqrt(dx * dx + dy * dy + dz * dz))
        repeat(cnt(26)) { val k = rr(0f, 1f); val sp = rr(3f, 9f); add(sx + dx * k + rr(-0.7f, 0.7f), sy + dy * k + rr(-0.7f, 0.7f), sz + dz * k + rr(-0.3f, 0.8f), dx / l * sp + rr(-1.5f, 1.5f), dy / l * sp + rr(-1.5f, 1.5f), dz / l * sp + rr(0f, 2f), rr(0f, 0.12f), rr(0.5f, 1.0f), rr(0.35f, 0.8f), rr(1.6f, 3.2f), rr(0.9f, 1f), 0) }
        repeat(cnt(22)) { val sp = rr(6f, 16f); add(sx, sy, sz + 0.2f, dx / l * sp + rr(-3f, 3f), dy / l * sp + rr(-3f, 3f), rr(0f, 5f), 0f, rr(0.5f, 1.1f), rr(0.02f, 0.07f), 0.03f, 1f, 3) }
        shards(sx, sy, sz + 0.4f, dx / l * 5f, dy / l * 5f)
    }
    /** a hurt engine smoking: thin grey at first, thick and black near the end, now and then a flame */
    /** an outboard going up, not a whole boat: a white crack, a ball of burning petrol a few metres across that rolls up and is gone, a fan of water, bits */
    fun motor(x: Float, y: Float, z: Float, bvx: Float, bvy: Float) {
        repeat(cnt(4)) { add(x + rr(-0.15f, 0.15f), y + rr(-0.15f, 0.15f), z + rr(0f, 0.3f), 0f, 0f, rr(0.5f, 1.2f), 0f, rr(0.16f, 0.24f), 0.7f, rr(2.0f, 2.9f), 1f, 0) }
        repeat(cnt(30)) { val a = rr(0f, 6.283f); val up = rr(0.3f, 1f); val k = sqrt(1f - up * up); val sp = rr(1.2f, 4.2f); add(x + rr(-0.25f, 0.25f), y + rr(-0.25f, 0.25f), z + rr(0f, 0.35f), cos(a) * k * sp + bvx * 0.35f, sin(a) * k * sp + bvy * 0.35f, up * sp + 0.9f, rr(0f, 0.09f), rr(0.8f, 1.5f), rr(0.35f, 0.65f), rr(1.1f, 2.1f), rr(0.82f, 1f), 0) }
        repeat(cnt(22)) { val a = rr(0f, 6.283f); val sp = rr(1.5f, 5f); add(x + cos(a) * rr(0.2f, 0.8f), y + sin(a) * rr(0.2f, 0.8f), 0.1f, cos(a) * sp, sin(a) * sp, rr(2.5f, 6.5f), rr(0f, 0.06f), rr(0.6f, 1.1f), rr(0.12f, 0.28f), rr(0.4f, 0.8f), -1f, 2) }
        repeat(cnt(20)) { add(x + rr(-0.4f, 0.4f), y + rr(-0.4f, 0.4f), z + rr(0.4f, 1.3f), bvx * 0.2f + rr(-0.4f, 0.4f), bvy * 0.2f + rr(-0.4f, 0.4f), rr(1.0f, 2.2f), rr(0.25f, 1.1f), rr(3.0f, 5.5f), rr(0.7f, 1.1f), rr(2.4f, 4.2f), 0.6f, 1) }
        repeat(cnt(26)) { val a = rr(0f, 6.283f); val up = rr(0.25f, 0.95f); val k = sqrt(1f - up * up); val sp = rr(3f, 10f); add(x, y, z + 0.2f, cos(a) * k * sp + bvx * 0.35f, sin(a) * k * sp + bvy * 0.35f, up * sp, 0f, rr(0.9f, 2.0f), rr(0.04f, 0.13f), 0.05f, if (it % 3 == 0) 0.6f else 0f, if (it % 3 == 0) 2 else 3) }
    }

    fun engineSmoke(dt: Float, x: Float, y: Float, z: Float, bvx: Float, bvy: Float, health: Float) {
        if (health >= 45f) return
        val bad = 1f - health / 45f
        acc += dt * (5f + 28f * bad)
        while (acc > 1f) {
            acc -= 1f
            add(x + rr(-0.2f, 0.2f), y + rr(-0.2f, 0.2f), z, bvx * 0.25f + rr(-0.3f, 0.3f), bvy * 0.25f + rr(-0.3f, 0.3f), rr(0.9f, 1.8f), 0f,
                rr(1.6f, 3.2f) + bad * 2f, rr(0.25f, 0.45f), rr(1.4f, 2.6f) + bad * 1.5f, 0.15f + 0.75f * bad, 1)
            if (health < 12f && r() < 0.12f) add(x, y, z, bvx * 0.2f, bvy * 0.2f, rr(1f, 2f), 0f, rr(0.3f, 0.6f), 0.2f, 0.7f, rr(0.7f, 1f), 0)
        }
    }
    private var acc = 0f

    /** the glass of the windscreen bursting: glittering shards */
    fun shards(x: Float, y: Float, z: Float, bvx: Float, bvy: Float) {
        repeat(cnt(26)) {
            val a = rr(0f, 6.283f); val sp = rr(1.5f, 6f)
            add(x + rr(-0.4f, 0.4f), y + rr(-0.4f, 0.4f), z, bvx * 0.6f + cos(a) * sp, bvy * 0.6f + sin(a) * sp, rr(1f, 4f), 0f, rr(0.6f, 1.4f), rr(0.04f, 0.08f), 0.04f, -1f, 2)
        }
    }

    fun update(dt: Float, windX: Float, windY: Float, solid: (Float, Float) -> Float) {
        if (dt <= 0f) return
        var i = 0
        while (i < n) {
            val o = i * S
            p[o + 6] += dt
            val age = p[o + 6]
            if (age < 0f) { i++; continue }
            if (age > p[o + 7]) { val last = (n - 1) * S; for (k in 0 until S) p[o + k] = p[last + k]; n--; continue }
            val kind = p[o + 11].toInt()
            when (kind) {
                0 -> {      // fire: buoyant while hot, heavy drag, drifts downwind as it cools
                    val heat = p[o + 10] * exp(-age * HEAT_K)
                    p[o + 5] += dt * (1.5f + 4f * heat)
                    val dr = exp(-dt * 2.2f); p[o + 3] = p[o + 3] * dr + windX * 0.3f * dt; p[o + 4] = p[o + 4] * dr + windY * 0.3f * dt; p[o + 5] *= exp(-dt * 0.9f)
                }
                1 -> {      // smoke: rises, slows, spreads with the wind
                    val dr = exp(-dt * 0.7f); p[o + 3] = p[o + 3] * dr + windX * 0.45f * dt; p[o + 4] = p[o + 4] * dr + windY * 0.45f * dt
                    p[o + 5] = p[o + 5] * exp(-dt * 0.35f) + dt * 0.3f
                }
                4 -> {      // shockwave: races out, drags hard, hugs the water
                    val dr = exp(-dt * 2.6f); p[o + 3] *= dr; p[o + 4] *= dr; p[o + 5] *= exp(-dt * 4f)
                }
                else -> {   // embers, shards, bits of hull: ballistic, gone in the water
                    p[o + 5] -= 9.8f * dt; p[o + 3] *= exp(-dt * 0.2f); p[o + 4] *= exp(-dt * 0.2f)
                    if (p[o + 2] < 0f) p[o + 7] = age
                }
            }
            p[o] += p[o + 3] * dt; p[o + 1] += p[o + 4] * dt; p[o + 2] += p[o + 5] * dt
            i++
        }
        for (pl in pools) {
            pl[2] -= dt
            if (pl[2] > 0f) {
                val k = min(1f, pl[2] / 3f)
                if (r() < dt * 40f * k * quality) add(pl[0] + rr(-2.5f, 2.5f), pl[1] + rr(-2.5f, 2.5f), 0.1f, 0f, 0f, rr(0.5f, 1.5f), 0f, rr(0.6f, 1.2f), rr(0.4f, 0.8f), rr(1.2f, 2.4f), rr(0.6f, 0.95f), 0)
                if (r() < dt * 10f * k * quality) add(pl[0] + rr(-2f, 2f), pl[1] + rr(-2f, 2f), 1.5f, 0f, 0f, rr(1f, 2.5f), 0f, rr(3f, 5.5f), 1f, rr(3f, 5f), 0.9f, 1)
            }
        }
        pools.removeAll { it[2] <= 0f }
        // the pieces: tumbling through the air trailing fire and smoke, a splash, then afloat burning
        // for a while, bobbing, and finally sinking away (gone by ~15 s, no pop)
        val gone = ArrayList<Piece>()
        for (pc in pieces) {
            pc.t += dt
            val ground = if (solid(pc.x, pc.y) > 0.5f) Z.GROUND + 0.15f else -0.05f
            if (pc.rest) {
                // lying on a quay: smoulders, then settles/sinks out of sight late
                if (pc.burn > 0f) {
                    pc.burn -= dt
                    if (r() < dt * 5f * quality) add(pc.x, pc.y, pc.z + 0.3f, 0f, 0f, 0.7f, 0f, rr(0.6f, 1.1f), 0.5f, rr(1f, 1.7f), rr(0.45f, 0.75f), 0)
                    if (r() < dt * 4f * quality) add(pc.x, pc.y, pc.z + 0.8f, 0f, 0f, 0.9f, 0f, rr(3f, 5f), 0.5f, rr(2f, 3.2f), 0.85f, 1)
                }
                if (pc.t > 13f) pc.z -= dt * 0.35f
                if (pc.t > 16f) gone.add(pc)
                continue
            }
            if (!pc.wet) {
                pc.vz -= 9.8f * dt
                pc.x += pc.vx * dt; pc.y += pc.vy * dt; pc.z += pc.vz * dt
                pc.ang += pc.w * dt
                if (pc.burn > 0f) {
                    // a burning piece trails fewer, larger flames and a dark ribbon (lots of tiny bright puffs sparkled)
                    if (r() < dt * 11f * quality) add(pc.x, pc.y, pc.z, 0f, 0f, 0.5f, 0f, rr(0.5f, 0.9f), 0.5f, rr(1.2f, 1.9f), rr(0.55f, 0.8f), 0)
                    if (r() < dt * 12f * quality) add(pc.x, pc.y, pc.z, 0f, 0f, 0.6f, 0f, rr(2f, 3.5f), 0.5f, rr(1.6f, 2.6f), 0.85f, 1)
                }
                if (pc.z < ground) {
                    if (ground < 0f) {
                        splashes.add(floatArrayOf(pc.x, pc.y, min(1f, abs(pc.vz) / 10f)))
                        pc.wet = true; pc.vz = 0f; pc.vx *= 0.35f; pc.vy *= 0.35f; pc.w *= 0.3f
                        // the splash puts some of them out (steam), the rest keep burning afloat
                        if (pc.burn > 0f && r() < 0.4f) {
                            pc.burn = 0f
                            repeat(cnt(5)) { add(pc.x + rr(-0.4f, 0.4f), pc.y + rr(-0.4f, 0.4f), 0.25f, 0f, 0f, rr(0.8f, 1.6f), 0f, rr(1.5f, 2.8f), 0.6f, rr(1.8f, 3f), 0.18f, 1) }
                        }
                    } else { pc.z = ground; pc.rest = true }
                }
            } else {
                // afloat: drifting to a stop, rocking on the water, burning, then sinking away
                pc.vx *= exp(-dt * 1.2f); pc.vy *= exp(-dt * 1.2f); pc.w *= exp(-dt * 1.5f)
                pc.x += pc.vx * dt; pc.y += pc.vy * dt; pc.ang += pc.w * dt
                val sink = max(0f, pc.t - 10f)
                pc.z = -0.08f - sink * sink * 0.06f + 0.05f * sin(pc.t * 1.7f + pc.cx0) + 0.03f * sin(pc.t * 2.9f + pc.cy0)
                if (pc.burn > 0f && pc.z > -0.55f) {
                    pc.burn -= dt
                    val fade = min(1f, pc.burn / 2.5f)
                    if (r() < dt * 8f * quality * fade) add(pc.x + rr(-0.3f, 0.3f), pc.y + rr(-0.3f, 0.3f), 0.18f, 0f, 0f, 0.65f, 0f, rr(0.6f, 1.1f), 0.45f, rr(0.9f, 1.6f), rr(0.5f, 0.85f), 0)
                    if (r() < dt * 5f * quality) add(pc.x, pc.y, 0.7f, 0f, 0f, 0.85f, 0f, rr(3f, 5f), 0.5f, rr(2f, 3.2f), 0.85f, 1)
                }
                if (pc.z < -1.4f || pc.t > 17f) gone.add(pc)
            }
        }
        pieces.removeAll(gone)
    }

    private val order = IntArray(MAX)
    /** quicksort order[lo..hi] by dist2, far first, in place (no allocation) */
    private fun sortFarFirst(lo: Int, hi: Int) {
        if (lo >= hi) return
        val pivot = dist2[order[(lo + hi) / 2]]
        var i = lo; var j = hi
        while (i <= j) {
            while (dist2[order[i]] > pivot) i++
            while (dist2[order[j]] < pivot) j--
            if (i <= j) { val tmp = order[i]; order[i] = order[j]; order[j] = tmp; i++; j-- }
        }
        sortFarFirst(lo, j); sortFarFirst(i, hi)
    }
    private val dist2 = FloatArray(MAX)

    /** the puffs for the blast program, far-to-near (alpha smoke needs it), one blend pass at a time:
     *  additive=false -> smoke/shockwave/debris, true -> fire/embers (drawn with GL_ONE).
     *  Per instance OUT floats: x y z, size, opacity, darkness (fire: minus heat), seed, rotation, age01+kind*10. */
    fun build(out: FloatArray, camX: Float, camY: Float, camZ: Float, additive: Boolean): Int {
        var m = 0
        for (i in 0 until n) {
            val o = i * S
            if (p[o + 6] < 0f) continue
            val kind = p[o + 11].toInt()
            val heat = if (kind == 0) p[o + 10] * exp(-p[o + 6] * HEAT_K) else 0f
            val add = kind == 2 && p[o + 10] >= 0f || kind == 0 && heat > 0.16f
            if (add != additive) continue
            val dx = p[o] - camX; val dy = p[o + 1] - camY; val dz = p[o + 2] - camZ
            dist2[i] = dx * dx + dy * dy + dz * dz; order[m] = i; m++
        }
        sortFarFirst(0, m - 1)
        for (j in 0 until m) {
            val o = order[j] * S
            val age = p[o + 6]
            val t = (age / p[o + 7]).coerceIn(0f, 1f)
            val kind = p[o + 11].toInt()
            val q = j * OUT
            out[q] = p[o]; out[q + 1] = p[o + 1]; out[q + 2] = p[o + 2]
            val grow = 1f - exp(-age * 2.4f)
            out[q + 3] = p[o + 8] + (p[o + 9] - p[o + 8]) * grow
            when (kind) {
                0 -> {
                    val heat = p[o + 10] * exp(-age * HEAT_K)
                    if (heat > 0.16f) { out[q + 4] = 0.92f * (1f - t * t); out[q + 5] = -heat }
                    else { out[q + 4] = 0.78f * (1f - t * t); out[q + 5] = 0.92f }    // burnt out: thick black smoke
                }
                1 -> { out[q + 4] = 0.6f * min(1f, age * 2f) * (1f - t) * (1f - t * 0.35f); out[q + 5] = p[o + 10] }
                3 -> { out[q + 4] = 1f; out[q + 5] = 0.75f }                          // bits of hull: dark specks
                4 -> { out[q + 4] = 0.22f * (1f - t) * min(1f, age * 9f); out[q + 5] = 0.05f }   // shockwave: pale spray ring
                else -> if (p[o + 10] < 0f) { out[q + 4] = 0.7f * (1f - t); out[q + 5] = 0.35f } else { out[q + 4] = 1f - t * t; out[q + 5] = -(p[o + 10] * (1f - 0.7f * t)) }
            }
            out[q + 6] = p[o + 12]
            out[q + 7] = p[o + 13] + p[o + 14] * age
            out[q + 8] = t + kind * 10f
        }
        return m
    }
}
