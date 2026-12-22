// Overboard: somebody shoves you, or a wet rail does it, and you are in the canal in full uniform. Over the side, under, up again;
// then you swim, round their boat and back to the platform at the launch's stern, take hold of it and haul yourself out.
// The body's movements are recorded ones (assets/jobs/police/mocap.bin, tools/actor/mocap_police.py); this moves it about, at the
// times those movements have. Pure, in your launch's own frame (x to the bow, y to port, the water at z = 0).
package com.blazebaal.venice.core

import kotlin.math.*

/** whether this stop ends with you in the canal, once at most: a hothead who has had enough pushes you, or a wet deck does it alone. Pure */
class Overboard(c: Citizen, wet: Float, seed: Long) {
    enum class Why { SHOVE, SLIP }
    private val r = java.util.Random(seed * 131L + 17L); private var t = 0f; private var done = false
    private val rough = if (c.minor || c.mood == Citizen.Mood.FRIENDLY) 0f else (when (c.character) { Citizen.Character.GRUFF -> 0.45f; Citizen.Character.PROUD -> 0.30f; Citizen.Character.CHEEKY -> 0.18f; else -> 0.04f }) + (if (c.worst >= 4) 0.15f else 0f) + (if (c.overLimit) 0.12f else 0f)
    private val push = r.nextFloat() < rough; private val slip = r.nextFloat() < 0.10f * wet.coerceIn(0f, 1f); private val at = 5f + 14f * r.nextFloat()
    /** one frame standing on their deck; [busy]: something is going on or being asked */
    fun due(dt: Float, patience: Float, busy: Boolean): Why? {
        if (done) return null; if (!busy) t += dt
        val w = if (busy) null else if (push && patience < 0.32f && t > 3f) Why.SHOVE else if (slip && t > at) Why.SLIP else null; if (w != null) done = true; return w
    }
    companion object {
        /** the nearest side to go over from ([x], [y]), feet at [z]: the bearing, how far the deck goes on, how high the rail stands over your feet; null: nowhere with water under it. [deck]: the height there, NaN outside */
        fun side(x: Float, y: Float, z: Float, away: Float, deck: (Float, Float) -> Float, free: (Float, Float) -> Boolean): FloatArray? {
            var best: FloatArray? = null
            for (k in intArrayOf(0, 1, -1, 2, -2)) { val a = away * 1.5707964f + k * 0.5f; val c = cos(a); val s = sin(a); var d = 0.12f; var top = z; while (d < 1.7f) { val h = deck(x + c * d, y + s * d); if (h.isNaN()) break; top = max(top, h); d += 0.06f }
                if (d >= 1.7f || top - z > 0.75f || !free(x + c * (d + 0.55f), y + s * (d + 0.55f)) || !free(x + c * (d + 1.3f), y + s * (d + 1.3f))) continue
                if (best == null || d + 0.12f * abs(k) < best[1] + 0.12f * best[3]) best = floatArrayOf(a, d, top - z, abs(k).toFloat()) }
            return best
        }
    }
}

class Swim {
    enum class Step { NONE, /** over the side */ FALL, /** under, and up again */ SINK, /** head out, treading water or swimming */ WATER, /** the last metre to the platform */ REACH, /** holding on to its edge */ HANG, CLIMB, /** from a crouch to your feet */ RISE, /** on the platform, before you walk back aboard */ ABOARD }
    @Volatile var step = Step.NONE; private set
    var t = 0f; private set
    val active get() = step != Step.NONE
    val inWater get() = step == Step.WATER || step == Step.HANG
    /** the root under the hips, z of the hips over the water */
    var x = 0f; private set; var y = 0f; private set; var hips = 0f; private set; var yaw = 0f; private set
    /** 0 treading .. 1 swimming */
    var stroke = 0f; private set
    private var fx = 0f; private var fy = 0f; private var fz = 0f; private var fyaw = 0f; private var vz = 0f; private var beat = 0f; private var clock = 0f; private var sx = 0f; private var sy = 0f; private var sh = 0f; private var syaw = 0f; private var was = Step.NONE; private var turnV = 0f; private var fell = 0.9f; private var side = 1f; private var rail = 0f; /** seconds in the water */ var wet = 0f; private set; private val aft = Boarding(); private var leg = -1
    enum class Ev { SPLASH, STROKE, GRAB, OUT, DONE }
    val events = ArrayList<Ev>()

    /** off the deck at (x, y), feet at [z], towards [yaw]; [side]: +1 port, where you stand once you are back */
    fun fall(x: Float, y: Float, z: Float, yaw: Float, side: Float, rail: Float = 0f) { this.rail = rail; wet = 0f; this.side = side; leg = -1; fx = x; fy = y; fz = z; fyaw = yaw; this.x = x; this.y = y; this.yaw = yaw; hips = z + HIP; vz = 0f; stroke = 0f; beat = 0f; events.clear(); go(Step.FALL) }
    fun stop() { step = Step.NONE; t = 0f; events.clear() }
    private fun go(s: Step) { was = step; step = s; t = 0f; sx = x; sy = y; sh = hips; syaw = yaw }
    /** near enough to the platform to take hold of it */
    val near get() = step == Step.WATER && x < EDGE + 0.2f && hypot(x - (EDGE - 0.45f), y.coerceIn(-0.6f, 0.6f) - y) < 1.15f
    /** your colleague holds a boathook out: at the platform in no time ([wet] too long, or no way round) */
    fun help() { if (step == Step.WATER) { x = EDGE - 0.95f; y = 0f; yaw = 0f; stroke = 0f; go(Step.REACH) } }
    fun grab() { if (near) go(Step.REACH) }
    fun climb() { if (step == Step.HANG && t > 0.25f) go(Step.CLIMB) }

    /** one frame. [turn] -1 right .. 1 left, [on]: the arms are working; [free]: is there water to swim in at (x, y) */
    fun update(dt: Float, turn: Float, on: Boolean, free: (Float, Float) -> Boolean) {
        if (step == Step.NONE || dt <= 0f) return
        t += dt; clock += dt
        when (step) {
            Step.FALL -> {
                // the topple as it was recorded, then the body falls like anything else
                val f = along(TOPPLE, t); x = fx + cos(fyaw) * f; y = fy + sin(fyaw) * f
                if (t < LEAVE) hips = fz + HIP - 0.08f * (t / LEAVE).pow(2) + rail * 0.55f * smooth(t / LEAVE) else { vz -= 9.81f * dt; hips += vz * dt }
                if (hips < 0.12f) { events.add(Ev.SPLASH); fell = t; go(Step.SINK) }
            }
            Step.SINK -> {
                // the water stops it, and brings it up
                vz += (-vz * 4.2f + (UP - hips) * 7.5f) * dt; hips += vz * dt; val k = exp(-t * 2.4f) * 0.7f * dt; x += cos(fyaw) * k; y += sin(fyaw) * k
                if (t > 1.75f && abs(UP - hips) < 0.10f) go(Step.WATER)
            }
            Step.WATER -> {
                wet += dt; val s = stroke; stroke += ((if (on) 1f else 0f) - stroke) * (1f - exp(-dt * 2.6f)); turnV += (turn * (1.5f - 0.5f * s) - turnV) * (1f - exp(-dt * 5f)); yaw += turnV * dt
                val b0 = beat; beat += dt * RATE * stroke; if ((b0 / LOOP).toInt() != (beat / LOOP).toInt()) events.add(Ev.STROKE)
                // each stroke pushes, then it glides
                val v = 0.98f * stroke * (0.72f + 0.42f * sin(2f * PI.toFloat() * beat / LOOP - 0.6f)); val nx = x + cos(yaw) * v * dt; val ny = y + sin(yaw) * v * dt
                if (free(nx, ny)) { x = nx; y = ny } else if (free(nx, y)) x = nx else if (free(x, ny)) y = ny
                val want = UP + (FLAT - UP) * stroke + 0.028f * sin(clock * 2.3f); vz += ((want - hips) * 30f - vz * 9f) * dt; hips += vz * dt
            }
            Step.REACH -> { val k = smooth(t / REACH_S); x = mix(sx, HANG_X, k); y = mix(sy, sy.coerceIn(-0.45f, 0.45f), k); yaw = syaw - wrap(syaw) * smooth(t / 0.9f); hips = mix(sh, HANG_Z, k); if (t >= REACH_S) { events.add(Ev.GRAB); go(Step.HANG) } }
            Step.HANG -> { hips = HANG_Z + 0.018f * sin(clock * 2.1f) * smooth(t); x = HANG_X }
            Step.CLIMB -> { val u = min(1f, t / CLIMB_S); hips = mix(sh, OUT_Z, along01(RISE, u)); x = mix(HANG_X, OUT_X, along01(IN, u)); yaw = ASIDE * smooth((u - 0.45f) / 0.5f); if (t >= CLIMB_S) { events.add(Ev.OUT); go(Step.RISE) } }
            Step.RISE -> { hips = mix(OUT_Z, DECK + HIP, smooth(t / RISE_S)); if (t >= RISE_S) go(Step.ABOARD) }
            Step.ABOARD -> {
                if (leg < 0) { leg = 0; aft.reset(-y, x, DECK, yaw + QUARTER); aft.step(-y, floatArrayOf(x, DECK), floatArrayOf(-3.76f, BENCH), floatArrayOf(-3.60f, BENCH), floatArrayOf(-3.52f, BENCH)) }
                aft.update(dt * 1.2f, Float.NaN, 0f); if (leg == 0) { x = aft.y; y = -aft.x; yaw = aft.yaw - QUARTER } else { x = aft.x; y = aft.y; yaw = aft.yaw }; hips = aft.z + HIP
                if (!aft.walking) when (leg++) {
                    // the bench stands in the middle: round it by the side deck, then down to the sole
                    0 -> { aft.reset(x, y, BENCH, yaw); aft.walk(Boarding.Place.OWN, listOf(floatArrayOf(-3.50f, side * 0.98f, BENCH), floatArrayOf(-3.30f, side * SIDE, BENCH), floatArrayOf(HOME, side * SIDE, BENCH))) }
                    1 -> aft.step(HOME, floatArrayOf(side * SIDE, BENCH), floatArrayOf(side * 0.94f, BENCH), floatArrayOf(side * 0.70f, Boarding.SOLE), floatArrayOf(side * 0.60f, Boarding.SOLE))
                    else -> { events.add(Ev.DONE); step = Step.NONE }
                }
            }
            Step.NONE -> { }
        }
    }
    /** how the body lies in it, into [a]; [l], [r]: the hands, when they hold the platform's edge */
    fun pose(a: Act, l: Grip, r: Grip) {
        a.body = Act.Body.STAND; a.x = x; a.y = y; a.yaw = yaw; a.z = hips - HIP; a.left = null; a.right = null; a.bend = 0f; a.lean = 0f; a.side = 0f; a.twist = 0f; a.lookYaw = 0f; a.lookPitch = 0f; a.stance = 0.3f; a.ground = null; a.hold = -1; a.soft = false; a.clipMirror = false
        a.clipLegs = 1f; a.clipBack = 1f; var hold = 0f
        when (step) {
            Step.FALL -> { a.clip = Mocap.clip("w_fall"); a.clipT = t; val k = smooth(t / 0.25f); a.clipLegs = k; a.clipBack = k }
            Step.SINK -> if (t < 0.55f) { a.clip = Mocap.clip("w_fall"); a.clipT = min(1.9f, fell + t) } else { a.clip = Mocap.clip("w_tread"); a.clipT = clock }
            Step.WATER -> if (stroke > 0.35f) { a.clip = Mocap.clip("w_swim"); a.clipT = beat } else { a.clip = Mocap.clip("w_tread"); a.clipT = clock }
            Step.REACH -> { a.clip = Mocap.clip("w_edge"); a.clipT = t * 1.05f; hold = smooth((t - REACH_S + 0.45f) / 0.45f) }
            Step.HANG -> { a.clip = Mocap.clip("w_edge"); a.clipT = REACH_S * 1.05f + t.coerceAtMost(1.3f); hold = 1f }
            Step.CLIMB -> { a.clip = Mocap.clip("w_climb"); a.clipT = min(1f, t / CLIMB_S) * CLIP_CLIMB; hold = if (t < CLIMB_S * 0.62f) 1f else 0f }
            Step.RISE -> { val k = smooth(t / RISE_S); a.clip = Mocap.clip("w_climb"); a.clipT = CLIP_CLIMB; a.clipLegs = 1f - k; a.clipBack = 1f - smooth(k * 1.2f); a.z = mix(OUT_Z - HIP, DECK, k); a.bend = 0.25f * (1f - k); if (k >= 1f) { a.clip = null; a.clipLegs = 0f; a.clipBack = 0f } }
            Step.ABOARD -> if (leg >= 0) { aft.pose(a, null, r); a.clip = null; a.clipLegs = 0f; a.clipBack = 0f; if (leg == 0) { val q = a.x; a.x = a.y; a.y = -q; a.yaw -= QUARTER; val h = a.holdAt[0]; a.holdAt[0] = a.holdAt[1]; a.holdAt[1] = -h; a.holdAt[3] -= QUARTER } } else { a.clip = null; a.clipLegs = 0f; a.clipBack = 0f; a.z = DECK }
            Step.NONE -> { a.clip = null; a.clipLegs = 0f; a.clipBack = 0f }
        }
        if (hold > 0.3f) { grip(l, 0.21f); grip(r, -0.21f); a.left = l; a.right = r; a.reach = 0.30f } else a.reach = 0.34f
    }
    private fun grip(g: Grip, s: Float) { g.p[0] = EDGE + 0.09f; g.p[1] = y + s; g.p[2] = DECK + 0.012f; g.back[0] = 0f; g.back[1] = 0f; g.back[2] = 1f; g.axis[0] = 0.25f * sign(s); g.axis[1] = sign(s) * 0.97f; g.axis[2] = 0f }
    private fun along(k: FloatArray, t: Float): Float { val u = t * 10f; val i = u.toInt(); return if (i >= k.size - 1) k.last() + (t - (k.size - 1) / 10f) * 1.0f else k[i] + (k[i + 1] - k[i]) * (u - i) }
    private fun along01(k: FloatArray, u: Float): Float { val q = u * (k.size - 1); val i = min(k.size - 2, q.toInt()); return k[i] + (k[i + 1] - k[i]) * (q - i) }
    private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
    private fun smooth(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3f - 2f * c) }
    private fun wrap(a: Float): Float { var x = a; val p = PI.toFloat(); while (x > p) x -= 2 * p; while (x < -p) x += 2 * p; return x }
    companion object {
        /** the hips over the feet of somebody standing */
        const val HIP = 0.93f
        /** the hips' height treading water, swimming; the platform's edge and height at the launch's stern (tools/blender/jobs/police_boat.py) */
        const val UP = -0.36f; const val FLAT = -0.13f; const val EDGE = -4.42f; const val DECK = 0.28f
        const val HANG_X = EDGE - 0.40f; const val HANG_Z = -0.30f; const val OUT_X = EDGE + 0.17f; const val OUT_Z = 0.72f
        /** how far forward the hips went, a tenth of a second apart, and when the feet had left (from the recording) */
        private val TOPPLE = floatArrayOf(0f, 0.12f, 0.25f, 0.38f, 0.51f, 0.65f, 0.78f, 0.88f, 0.98f, 1.02f); const val LEAVE = 0.42f
        /** hauling out: how the height and the way in went, in tenths of the whole */
        private val RISE = floatArrayOf(0f, 0.28f, 0.53f, 0.70f, 0.80f, 0.88f, 0.95f, 1.0f, 1.02f, 1f); private val IN = floatArrayOf(0f, 0.10f, 0.13f, 0.14f, 0.18f, 0.29f, 0.50f, 0.71f, 0.90f, 1f)
        /** the stern deck and the side decks, how far out these are, where the officer stands; turned a little along the platform, there is no room for the knees */
        const val BENCH = 0.83f; const val SIDE = 1.06f; const val HOME = -1.95f; const val ASIDE = 0.85f; private const val QUARTER = 1.5707964f
        const val LOOP = 62f / 30f; const val RATE = 1.45f; const val REACH_S = 1.35f; const val CLIMB_S = 1.45f; const val CLIP_CLIMB = 27f / 30f; const val RISE_S = 0.95f
        /** water to swim in, with the two boats lying there: rounded boxes (x, y of the middle, half length, half beam) */
        fun clear(x: Float, y: Float, b: List<FloatArray>): Boolean = b.none { q -> val dx = abs(x - q[0]) - q[2] + 0.35f; val dy = abs(y - q[1]) - q[3] + 0.35f; hypot(max(0f, dx), max(0f, dy)) < 0.68f }
    }
}
