// The engines' voices. Each kind of motor has its own recordings (assets/audio/motor_*.pack, made by tools/audio/engines.py), every
// cycle of the engine marked in them. A voice plays short pieces of them, a third to one second long, one melting into the next:
//  - which piece: one recorded at the revs the motor is doing now, so nothing is stretched far and there is no loop to be heard;
//    between the revs of two recordings both play, the one giving way to the other little by little: no steps in the tone either;
//  - where in it: every piece is read by the same turning shaft, cycle for cycle, so two pieces that overlap beat together and
//    going up the revs is one line, without steps.
// On top: starting and stopping as recorded, the lever's clunk, going astern, the propeller out of the water, misfires, wear,
// a remapped engine. Pure: no Android here, the tests run it. audio/Audio mixes it.
package com.blazebaal.venice.core

import kotlin.math.*

object Motors {
    const val SR = 24000
    /** a recording: how many turns of the shaft one mark is, whether its cycles are alike (they add up as one when two pieces overlap) or not */
    class Take(val name: String, val turns: Float, val alike: Boolean = true)
    /** a kind of motor. [up], [down]: seconds to change revs. [bright]: cut-off at rest, more under load, more with the revs. [grit]: how it roars under load. [level]: against the others */
    class Kind(val id: Int, val label: String, val packs: List<String>, val takes: List<List<Take>>, val idle: Float, val top: Float, val up: Float, val down: Float,
               val bright: FloatArray, val grit: Float, val level: Float, val start: List<String>, val stop: String, val crank: List<String>, val gear: String, val gearRate: Float,
               /** the gears' whine: how loud, its rate at full revs */ val whine: Float = 0f, val whineRate: Float = 1f, val diesel: Boolean = false, /** the electric-like song of a vaporetto */ val sings: Boolean = false)

    // from the lowest revs to the highest; recordings in one bracket are of the same revs and take turns
    private fun row(vararg t: List<Take>) = t.toList()
    private fun t(n: String, turns: Float, alike: Boolean = true) = listOf(Take(n, turns, alike))
    private val small = row(t("e_small_idle", 1f, false), t("e_small_run", 1f, false), listOf(Take("e_small_rev", 1f, false), Take("e_small_rev2", 1f, false)))
    private val mid = row(t("e_mid_idle", .5f), t("e_mid_low", 1f), t("e_mid_slow", 1f), t("e_mid_sweep", 1f))
    private val big = row(listOf(Take("e_big_idle", 1f), Take("e_big_idle2", 1f)), t("e_big_rev2", 1f), t("e_big_rev", 1f), t("e_big_mid", 2f), t("e_big_run", 2f), t("e_big_top", 2f))
    private val dsl = row(t("e_dsl_idle", 2f), t("e_dsl_rev", 2f), t("e_dsl_rev2", 2f), t("e_yan_slow", 2f), t("e_yan_mid", 2f), t("e_yan_fast", 2f))
    private val hvy = row(t("e_cum_idle", 1f), t("e_arv_low", 1f), t("e_hvy_run", .5f, false), t("e_arv_run", 2f), t("e_yan_fast", 2f))
    private val pol = row(t("e_hvy_idle", .5f, false), t("e_cum_idle", 1f), t("e_hvy_mid", .5f, false), t("e_hvy_run", .5f, false), t("e_arv_run", 2f), t("e_yan_fast", 2f))
    private val brg = row(t("e_brg_idle", 2f, false), t("e_brg_puff", 2f), t("e_brg_low", 2f))
    private val vap = row(t("e_hvy_idle", .5f, false), t("e_hvy_mid", .5f, false), t("e_hvy_run", .5f, false))

    const val SMALL = 0; const val MID = 1; const val BIG = 2; const val DIESEL = 3; const val TAXI = 4; const val POLICE = 5; const val BARGE = 6; const val VAPORETTO = 7; const val AMBULANCE = 8
    val kinds = listOf(
        Kind(SMALL, "Fuoribordo piccolo", listOf("small"), small, 1500f, 5900f, .16f, .20f, floatArrayOf(3200f, 4200f, 2600f), .5f, .46f, listOf("x_start_small"), "x_stop_small", listOf("x_crank_out2"), "x_gear1", .9f),
        Kind(MID, "Fuoribordo medio", listOf("mid"), mid, 700f, 5700f, .24f, .22f, floatArrayOf(1700f, 6200f, 4200f), .7f, 1.08f, listOf("x_start_mid"), "x_stop_mid", listOf("x_crank_out", "x_crank_out2"), "x_gear2", 1f, .05f, 1.5f),
        Kind(BIG, "Fuoribordo grande", listOf("big"), big, 650f, 5900f, .30f, .28f, floatArrayOf(2000f, 5200f, 3200f), 1.1f, .92f, listOf("x_start_big", "x_start_big2"), "x_stop_big", listOf("x_crank_out"), "x_gear2", .82f, .06f, 1.3f),
        Kind(DIESEL, "Entrobordo diesel", listOf("dsl"), dsl, 850f, 3100f, .42f, .40f, floatArrayOf(3000f, 5000f, 3200f), .8f, 1.12f, listOf("x_start_dsl"), "x_stop_dsl", listOf("x_crank_dsl", "x_crank_dsl2"), "x_gear0", 1.05f, .07f, 1.1f, true),
        Kind(TAXI, "Taxi", listOf("hvy", "dsl"), hvy, 680f, 3300f, .40f, .38f, floatArrayOf(2300f, 3200f, 2200f), 1f, 1.04f, listOf("x_start_hvy"), "x_stop_hvy", listOf("x_crank_dsl"), "x_gear0", .9f, .10f, 1.2f, true),
        Kind(POLICE, "Motovedetta", listOf("hvy", "dsl"), pol, 620f, 3000f, .45f, .42f, floatArrayOf(2100f, 3600f, 2200f), 1.3f, 1.12f, listOf("x_start_hvy"), "x_stop_hvy", listOf("x_crank_dsl2", "x_crank_dsl"), "x_gear0", .72f, .12f, 1.35f, true),
        Kind(BARGE, "Mototopo", listOf("brg"), brg, 420f, 1750f, .85f, .75f, floatArrayOf(1900f, 1900f, 900f), .9f, .74f, listOf("x_start_dsl"), "x_stop_dsl", listOf("x_crank_dsl2"), "x_gear0", .62f, .05f, .8f, true),
        Kind(VAPORETTO, "Vaporetto", listOf("hvy", "vap"), vap, 500f, 1850f, .90f, .80f, floatArrayOf(1500f, 2300f, 900f), .8f, 1.1f, listOf("x_start_hvy"), "x_stop_hvy", listOf("x_crank_dsl2"), "x_gear0", .55f, .05f, .7f, true, true),
        Kind(AMBULANCE, "Idroambulanza", listOf("hvy", "dsl"), hvy, 700f, 3400f, .36f, .36f, floatArrayOf(2500f, 3400f, 2200f), 1f, 1.04f, listOf("x_start_hvy"), "x_stop_hvy", listOf("x_crank_dsl"), "x_gear0", .85f, .13f, 1.25f, true))
    fun kind(id: Int) = kinds[id.coerceIn(0, kinds.size - 1)]
    /** the motor of a boat of yours: horses of each engine, a diesel inside or outboards */
    fun of(hp: Int, inboard: Boolean) = if (inboard) DIESEL else if (hp <= 30) SMALL else if (hp <= 170) MID else BIG
    /** the motor of any boat of the city, by its hull, what drives it (row, outboard, inboard) and its horses; -1: none */
    fun ofBoat(base: String, drive: String, hp: Float, police: Boolean = false): Int = if (drive == "row" || hp <= 0f) -1 else if (drive == "outboard") of(hp.toInt(), false) else if (police) POLICE else when (base) { "taxi", "motoscafo", "cruiser" -> TAXI; "mototopo", "barge", "bragozzo" -> if (hp < 60f) DIESEL else BARGE; else -> if (hp <= 90f) DIESEL else TAXI }

    /** a recording made ready: where each cycle begins (1/64 of a sample) and the revs it was turning at */
    class Reel(val take: Take, val s: SoundPack.Sound) {
        val m = s.marks; val n = m.size - 1; val pcm = s.pcm
        val rpm = FloatArray(n) { i -> val a = max(0, i - 4); val b = min(n, i + 5); 60f * take.turns * SR * 64f * (b - a) / (m[b] - m[a]) }
        /** the cycles in order of revs */ val order: IntArray = (0 until n).sortedBy { rpm[it] }.toIntArray(); val lo = rpm[order[n / 50]]; val hi = rpm[order[n - 1 - n / 50]]
        fun first(r: Float): Int { var a = 0; var b = n; while (a < b) { val q = (a + b) / 2; if (rpm[order[q]] < r) a = q + 1 else b = q }; return a }
        fun far(r: Float) = if (r < lo) ln(lo / r) else if (r > hi) ln(r / hi) else 0f
    }
    /** recordings of the same revs, from [lo] to [hi] */
    class Band(val reels: List<Reel>) { val lo = reels.minOf { it.lo }; val hi = reels.maxOf { it.hi } }
    class Set(val kind: Kind, val bands: List<Band>)
    fun make(kind: Kind, sound: (String) -> SoundPack.Sound?): Set? = kind.takes.mapNotNull { g -> g.mapNotNull { t -> sound(t.name)?.takeIf { it.marks.size > 24 }?.let { Reel(t, it) } }.takeIf { it.isNotEmpty() }?.let { Band(it) } }.takeIf { it.isNotEmpty() }?.let { Set(kind, it) }

    /** the pieces of one band: one playing, two while one gives way to the next */
    private class Layer(val band: Band, private val rnd: java.util.Random) {
        private class Head { var r: Reel? = null; var q = 0.0; var i = -1; var a = 0f; var b = 0f; var age = 0; var life = 0; var native = 1f }
        private val h = arrayOf(Head(), Head()); private var cur = 0; private var fade = 0; private var fadeN = 1; private var was: Reel? = null; private var wasAt = 0; var w = 0f
        val native get() = h[cur].native
        fun rest() { h[0].r = null; h[1].r = null; fade = 0; w = 0f }
        private fun pick(rpm: Float, secs: Float, turn: Double): Head {
            var r = band.reels[0]; if (band.reels.size > 1) { var cost = 1e9f; for (q in band.reels) { val c = q.far(rpm) + rnd.nextFloat() * 0.06f; if (c < cost) { cost = c; r = q } } }
            val need = (secs * rpm / 60f / r.take.turns).toInt() + 3; val room = max(1, r.n - need)
            // among the cycles within three per cent of these revs, or the forty nearest: any but those just heard
            var a = r.first(rpm * 0.97f); var b = r.first(rpm * 1.03f); if (b - a < 40) { val c = (a + b) / 2; a = max(0, min(r.n - 40, c - 20)); b = min(r.n, a + 40) }
            var at = 0; for (t in 0 until 7) { at = r.order[a + rnd.nextInt(max(1, b - a))]; if (at >= room) at = max(0, min(at, r.n - 1) - need); if (r !== was || abs(at - wasAt) > min(r.n / 4, need)) break }
            val x = h[1 - cur]; x.r = r; val p = turn / r.take.turns; x.q = at + (p - floor(p)); x.i = -1; x.age = 0; was = r; wasAt = at; x.native = r.rpm[min(at, r.n - 1)]; return x
        }
        fun step(rpm: Float, turn: Double) {
            if (fade != 0) return; val c = h[cur]; val r = c.r
            if (r == null || c.age > c.life || abs(ln(rpm / c.native)) > 0.13f && c.age > SR / 12 && rpm > band.lo * 0.95f && rpm < band.hi * 1.05f || c.q > r.n - 2 - 0.13f * rpm / 60f / r.take.turns) {
                val secs = 0.35f + 0.6f * rnd.nextFloat(); val x = pick(rpm, secs + 0.15f, turn); x.life = (secs * SR).toInt(); fadeN = if (r == null) 1 else (SR * 0.085f).toInt(); fade = fadeN; cur = 1 - cur }
        }
        fun sample(d: Double): Float {
            val p = h[cur]; val r = p.r ?: return 0f; var v = next(p, r, d)
            if (fade > 0) { val o = h[1 - cur]; val or = o.r; val g = 1f - fade / fadeN.toFloat(); val e = if (or != null) next(o, or, d) else 0f; v = if (r.take.alike) v * g + e * (1f - g) else v * sqrt(g) + e * sqrt(1f - g); if (--fade == 0) o.r = null }
            return v
        }
        fun aged(n: Int) { h[cur].age += n }
        private fun next(x: Head, r: Reel, d: Double): Float {
            val i = x.q.toInt(); if (i >= r.n) return 0f
            if (i != x.i) { x.i = i; x.a = r.m[i] / 64f; x.b = r.m[i + 1] / 64f - x.a }
            val pos = x.a + (x.q - i).toFloat() * x.b; val j = pos.toInt(); x.q += d / r.take.turns; val pcm = r.pcm; if (j + 2 >= pcm.size) return 0f
            // four points: the top stays clean when a piece is read faster or slower than it was recorded
            val f = pos - j; val p0 = (if (j > 0) pcm[j - 1] else pcm[j]).toFloat(); val p1 = pcm[j].toFloat(); val p2 = pcm[j + 1].toFloat(); val p3 = pcm[j + 2].toFloat()
            return (p1 + 0.5f * f * (p2 - p0 + f * (2f * p0 - 5f * p1 + 4f * p2 - p3 + f * (3f * (p1 - p2) + p3 - p0)))) * (1f / 32768f)
        }
    }
    /** the whole range of a motor: one shaft turning, the bands of recordings read by it */
    class Core(bands: List<Band>, seed: Long) {
        private val rnd = java.util.Random(seed); private val layers = bands.map { Layer(it, rnd) }; private var gate = 1f; private var gateTo = 1f; private val to = FloatArray(bands.size); private val dw = FloatArray(bands.size); private var fresh = true
        /** turns of the shaft since it was made */ var turn = 0.0; private set
        /** how far what is heard is stretched from how it was recorded, 1: not at all (for the tests) */ var stretch = 1f; private set
        /** how much each band is to be heard at these revs: all of one inside its own, both in between */
        fun weigh(rpm: Float, w: FloatArray) {
            java.util.Arrays.fill(w, 0f); var i = 0; while (i + 1 < layers.size && rpm >= edge(i, 1)) i++
            if (i + 1 >= layers.size || rpm <= edge(i, 0)) { w[i] = 1f; return }
            val x = ln(rpm / edge(i, 0)) / ln(edge(i, 1) / edge(i, 0)); w[i + 1] = x; w[i] = 1f - x
        }
        /** where band [i] begins to give way to the next, and where it has: never closer than a sixth of the revs */
        private fun edge(i: Int, k: Int): Float { val a = layers[i].band.hi; val b = layers[i + 1].band.lo; val m = sqrt(a * b); val half = max(1.085f, max(a, b) / m); val lo = max(m / half, sqrt(layers[i].band.lo * layers[i].band.hi).coerceAtMost(m / 1.02f)); val hi = min(m * half, sqrt(layers[i + 1].band.lo * layers[i + 1].band.hi).coerceAtLeast(m * 1.02f)); return if (k == 0) lo else hi }
        /** [n] samples more into [out] from [at], the revs going from [r0] to [r1]; [miss]: how likely a cycle is not to fire */
        fun play(out: FloatArray, at: Int, n: Int, r0: Float, r1: Float, gain: Float, miss: Float) {
            weigh(r1, to); var s = 0f; for (q in layers.indices) { val l = layers[q]; if (fresh) l.w = to[q]; if (to[q] == 0f && l.w < 0.002f) { l.rest(); dw[q] = 0f } else { l.step(r1, turn); dw[q] = ((to[q] - l.w) * 0.35f) / n; s += to[q] * abs(ln(r1 / l.native)) } }; stretch = exp(s); fresh = false
            val dt = (r1 - r0) / n; var rpm = r0
            for (k in 0 until n) {
                rpm += dt; val d = rpm / (60.0 * SR); val before = turn; turn += d
                if (miss > 0f) { if (floor(before) != floor(turn)) gateTo = if (rnd.nextFloat() < miss) 0.12f else 1f } else gateTo = 1f
                gate += (gateTo - gate) * 0.02f; var v = 0f; var e = 0f
                for (q in layers.indices) { val l = layers[q]; if (l.w <= 0f && dw[q] <= 0f) continue; l.w += dw[q]; v += l.sample(d) * l.w; e += l.w * l.w }
                // two bands beat together in the bass and not in the hiss: half-way between adding as one and as strangers
                out[at + k] += v * (if (e < 0.999f) 0.5f + 0.5f / sqrt(e) else 1f) * gate * gain
            }
            for (l in layers) l.aged(n)
        }
    }

    /** what the driver and the sea ask of the motor, for one block */
    class Ask { @JvmField var on = false; /** the lever, -1..1 */ @JvmField var lever = 0f; /** how fast the boat goes, 0..1 of what this motor can do */ @JvmField var way = 0f; /** 1: the propeller deep, 0: in the air */ @JvmField var bite = 1f; @JvmField var air = false; @JvmField var trim = 0f; @JvmField var weed = 0f; @JvmField var slam = 0f
        /** drinking the last drops: it misses, and dies without being switched off */ @JvmField var starving = false; /** 0..1 */ @JvmField var worn = 0f; /** what the workshop did to it, 0..1: louder, sharper, pops when you shut the throttle */ @JvmField var tuned = 0f; /** two or more engines, a little apart */ @JvmField var twin = false; /** the prop's hub: more to be heard going astern */ @JvmField var quiet = false }

    /** your motor */
    class Voice(val set: Set, seed: Long, private val clip: (String) -> SoundPack.Sound?) {
        private val k = set.kind; private val one = Core(set.bands, seed); private val two = Core(set.bands, seed + 1); private val rnd = java.util.Random(seed + 2)
        private val song = if (k.sings) clip("e_vap_whine")?.takeIf { it.marks.size > 24 }?.let { Core(listOf(Band(listOf(Reel(Take("e_vap_whine", 1f), it)))), seed + 3) } else null
        var rpm = 0f; private set; private var on = false; private var fired = 0f; private var hold = 0f; private var offT = 9f; private var gearAt = 0; private var dip = 0f; private var astern = 0f; private var load = 0f; private var sway = 0f; private var swayTo = 0f; private var swayT = 0f; private var steady = 0f; private var popT = 0f; private var wasLever = 0f
        private var z1 = 0f; private var z2 = 0f; private var hp = 0f; private var hpx = 0f; private var lug = 0f; private var level = 0f
        private class Shot(val s: SoundPack.Sound, val rate: Float, var gain: Float, val mine: Int) { var p = 0f; var fall = 0f }
        private val shots = ArrayList<Shot>(); private val whine = if (k.whine > 0f) clip("x_whine") else null; private var whineAt = 0f; private var whineG = 0f
        /** how hard it breathes out under the water, for the bubbles at the hub: 0..1 */ var breath = 0f; private set
        val gear get() = gearAt; val running get() = on
        /** it is running already when we come to it */ fun already() { on = true; fired = 1f; rpm = k.idle }
        private fun shot(n: String, rate: Float, gain: Float, mine: Int = 0) { val s = clip(n) ?: return; if (shots.size < 5) shots.add(Shot(s, rate, gain, mine)) }
        fun aim(a: Ask): Float {
            val span = k.top - k.idle; val thr = abs(a.lever); val lug = (1f - a.way) * thr
            if (!a.on) return 0f
            val inGear = thr > 0.05f; val pull = if (a.lever < 0f) 0.62f else 1f
            var r = k.idle + span * (0.62f * thr + (if (inGear) 0.38f else 0.10f) * a.way) * pull * (1f + 0.10f * a.trim * thr) - span * 0.05f * lug * (1f - a.trim)
            r += span * thr * (0.30f * (1f - a.bite) + (if (a.air) 0.12f else 0f)) + span * 0.10f * a.slam * thr - span * 0.5f * a.weed * thr
            if (a.weed > 0.6f) r = max(r, k.idle * 0.72f) else r = max(r, k.idle * (if (inGear && k.diesel) 0.94f else 1f))
            return min(r, k.top * (1.04f + 0.05f * a.tuned)) * (1f - 0.12f * dip) * (1f + sway * (0.006f + 0.02f * a.worn + 0.012f * (1f - thr)))
        }
        /** one block of [n] samples into [out] (written over) */
        fun play(out: FloatArray, n: Int, a: Ask) {
            java.util.Arrays.fill(out, 0, n, 0f); val dt = n / SR.toFloat(); val thr = abs(a.lever)
            // ---- the key, the lever
            if (a.on && !on) { on = true; if (offT > 0.7f && !a.starving) { rpm = k.idle * 1.35f; fired = 0f; hold = 0.55f; shot(k.start[rnd.nextInt(k.start.size)], 0.98f + 0.04f * rnd.nextFloat(), 0.80f * k.level, 1) } else rpm = max(rpm, k.idle * 0.6f) }
            if (!a.on && on) { on = false; offT = 0f; if (!a.starving) shot(k.stop, 0.97f + 0.06f * rnd.nextFloat(), 0.55f * k.level * min(1f, fired + 0.2f), 2) }
            if (!a.on) offT += dt
            val g = if (a.lever > 0.07f) 1 else if (a.lever < -0.07f) -1 else if (thr < 0.04f) 0 else gearAt
            if (g != gearAt) { if (on) { shot(k.gear, k.gearRate * (0.95f + 0.1f * rnd.nextFloat()), (if (g == 0) 0.16f else 0.30f) * (if (a.quiet) 0.6f else 1f)); if (g != 0) dip = 1f }; gearAt = g }
            dip *= exp(-dt * 5f); astern += ((if (g < 0 && on) 1f else 0f) - astern) * min(1f, dt * 6f)
            for (s in shots) { if (s.mine == 1 && (thr > 0.12f || !on)) s.fall = 1f; if (s.mine == 2 && on) s.fall = 1f }
            // it takes over from the recorded start, sooner if you are in a hurry
            if (on) { hold = max(0f, hold - dt * (if (thr > 0.12f) 6f else 1f)); if (hold <= 0f) fired = min(1f, fired + dt * (if (thr > 0.12f || a.starving) 7f else 1.5f)) } else fired = max(0f, fired - dt * (if (a.starving) 6f else 11f))
            // ---- the revs: they never stand perfectly still
            swayT -= dt; if (swayT <= 0f) { swayT = 0.12f + 0.5f * rnd.nextFloat(); swayTo = rnd.nextFloat() * 2f - 1f }; sway += (swayTo - sway) * min(1f, dt * 4f)
            val want = aim(a); val r0 = rpm; val free = a.bite < 0.6f || a.air
            val tau = if (want > rpm) (if (free) k.up * 0.45f else k.up * (1.15f - 0.25f * a.tuned)) else (if (on) k.down else 0.16f); rpm += (want - rpm) * (1f - exp(-dt / tau)); if (rpm < 30f) rpm = 0f
            val top = (rpm / k.top).coerceIn(0f, 1.2f); load += ((if (on) thr * (0.35f + 0.65f * a.bite) * (1f - 0.35f * a.way) else 0f) - load) * min(1f, dt * 9f)
            // the same speed for long: the ear is spared, a decibel and a half less and a duller top, all back at the first touch of the lever
            if (on && thr > 0.2f && abs(a.lever - wasLever) < 0.02f && !free) steady = min(1f, steady + dt / 14f) else steady = max(0f, steady - dt * 1.6f); wasLever += (a.lever - wasLever) * min(1f, dt * 3f)
            val miss = (if (a.starving) 0.45f else 0f) + 0.22f * a.weed * thr + (if (a.worn > 0.45f) (a.worn - 0.45f) * 0.35f * (0.4f + 0.6f * (1f - top)) else 0f)
            level = (0.35f + 0.65f * top) * (0.66f + 0.34f * load) * (if (free) 1.14f else 1f) * (1f + 0.22f * a.tuned) * (1f - 0.17f * steady) * k.level
            // ---- the engine
            if (rpm > 60f && fired > 0f) {
                var i = 0; val e = fired * fired * (3f - 2f * fired)
                while (i < n) { val m = min(128, n - i); val q0 = r0 + (rpm - r0) * i / n; val q1 = r0 + (rpm - r0) * (i + m) / n; one.play(out, i, m, max(60f, q0), max(60f, q1), e * (if (a.twin) 0.80f else 1f), miss); if (a.twin) two.play(out, i, m, max(60f, q0 * 1.013f), max(60f, q1 * 1.013f), e * 0.62f, miss); i += m }
            }
            // ---- its tone: opens with the load and the revs, the roar under load, thinner out of the water, muffled astern
            val fc = (k.bright[0] + k.bright[1] * load + k.bright[2] * top + (if (free) 2600f else 0f) + 1500f * a.tuned) * (1f - 0.28f * steady) * (1f - 0.38f * astern)
            val c = 1f - exp(-2f * PI.toFloat() * min(fc, 11000f) / SR); val hc = exp(-2f * PI.toFloat() * (if (free) 130f else 34f) / SR); val drive = k.grit * (0.25f + 1.5f * load * load + 0.8f * a.worn + 0.7f * a.tuned)
            val lugW = if (a.weed > 0.02f) 0.4f * a.weed else 0f
            for (i in 0 until n) {
                var v = out[i] * level * 3.2f; v = v * (1f + drive * 0.35f) / (1f + drive * abs(v)); z1 += (v - z1) * c; z2 += (z1 - z2) * c; v = z2 + (z1 - z2) * 0.55f
                val y = v - hpx + hc * hp; hpx = v; hp = y; v = y
                if (lugW > 0f) { lug += 5.3f / SR; if (lug > 1f) lug -= 1f; v *= 1f - lugW * (0.5f + 0.5f * sin(lug * 6.2832f)) }
                out[i] = v
            }
            // ---- the gears' whine, the vaporetto's song, the pops of a tuned engine when the lever comes back
            whineG += ((if (on && gearAt != 0) k.whine * (0.25f + 0.75f * top) * (0.5f + 0.5f * load) * (if (astern > 0.5f) 1.8f else 1f) else 0f) - whineG) * min(1f, dt * 5f)
            if (whineG > 0.001f) whine?.let { w -> val r = (0.35f + 0.65f * top) * k.whineRate; for (i in 0 until n) { val j = whineAt.toInt(); val f = whineAt - j; out[i] += (w.pcm[j] + (w.pcm[if (j + 1 >= w.pcm.size) 0 else j + 1] - w.pcm[j]) * f) / 32768f * whineG * 2f; whineAt += r; if (whineAt >= w.pcm.size) whineAt -= w.pcm.size } }
            song?.let { if (on && fired > 0f) { val f = (345f + 205f * ((rpm - k.idle) / (k.top - k.idle)).coerceIn(0f, 1f)) * 60f; it.play(out, 0, n, f, f, 0.30f * load * fired, 0f) } }
            popT -= dt; if (a.tuned > 0.2f && !k.diesel && on && top > 0.45f && thr < 0.15f && want < rpm * 0.8f && popT <= 0f) { popT = 0.07f + 0.22f * rnd.nextFloat(); shot(if (rnd.nextBoolean()) "x_pop0" else "x_pop1", 0.9f + 0.4f * rnd.nextFloat(), 0.20f + 0.35f * a.tuned * rnd.nextFloat()) }
            // ---- the recorded moments
            var q = 0
            while (q < shots.size) { val s = shots[q]; val pcm = s.s.pcm; val step = s.rate * s.s.sr / SR; var over = false
                for (i in 0 until n) { val j = s.p.toInt(); if (j + 1 >= pcm.size) { over = true; break }; out[i] += (pcm[j] + (pcm[j + 1] - pcm[j]) * (s.p - j)) / 32768f * s.gain; s.p += step; if (s.fall > 0f) s.gain *= 0.9994f }
                if (over || s.gain < 0.002f) shots.removeAt(q) else q++ }
            breath = if (on) ((0.30f + 0.7f * load + 0.6f * astern) * (1f - 0.85f * a.way) * fired * a.bite).coerceIn(0f, 1f) else 0f
        }
    }
}
