// The sounds of a police station, made here (no recordings): steps on terrazzo, lino and the old floor, doors with their latch, keys tapped at a desk, a chair,
// a coffee machine, paper, the counter's bell, a telephone, and the room itself (the air, the neon, a clock). 24 kHz mono. audio/Audio plays them.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

object StationSound {
    const val SR = 24000
    private val made = HashMap<String, ShortArray>()
    /** [n]: which of a few of the kind */
    /** the recorded ones, by name (audio/Audio, once its files are read): what is not among them is made here */ @Volatile var recorded: ((String) -> ShortArray?)? = null
    @Synchronized fun of(kind: String, n: Int = 0): ShortArray = real(kind, n) ?: made.getOrPut("$kind$n") { build(kind, n) }
    private fun real(kind: String, n: Int): ShortArray? { val r = recorded ?: return null; return r(when (kind) { "step_hard" -> "x_step_hard${n and 3}"; "step_soft" -> "x_step_soft${n and 3}"; "open" -> "x_door_open"; "shut" -> "x_door_shut"; "locked" -> "x_door_locked"; "keys", "chair", "coffee", "paper", "bell", "ticket", "locker", "bars", "purr" -> "x_$kind"; "water" -> "x_pour"; "ring" -> "x_phone"; "air_hq" -> "x_room"; "air_sl" -> "x_neon"; else -> return null }) }
    private const val P2 = 6.2831855f
    private fun norm(a: FloatArray, peak: Float): ShortArray { var m = 1e-4f; for (v in a) m = max(m, abs(v)); return ShortArray(a.size) { (a[it] / m * peak * 32000f).toInt().toShort() } }
    private inline fun gen(sec: Float, f: (Float, Int) -> Float) = FloatArray((sec * SR).toInt()) { f(it / SR.toFloat(), it) }
    /** a knock at [at]: a few modes that ring, a burst of noise through a low pass */
    private fun knock(o: FloatArray, at: Float, g: Float, modes: FloatArray, decay: Float, hiss: Float, lp: Float, r: Random) {
        var y = 0f; val i0 = (at * SR).toInt(); for (i in i0 until min(o.size, i0 + (SR * 0.6f).toInt())) { val t = (i - i0) / SR.toFloat(); var v = 0f; for (k in modes.indices) v += sin(P2 * modes[k] * t) * exp(-t * decay * (1f + 0.5f * k)) / (1f + 0.6f * k); y += ((r.nextFloat() * 2f - 1f) - y) * lp; o[i] += g * (v * 0.5f + y * hiss * exp(-t * decay * 1.6f)) * min(1f, t / 0.0008f) }
    }
    private fun build(kind: String, n: Int): ShortArray { val r = Random(kind.hashCode() * 31L + n); fun rr(a: Float, b: Float) = a + (b - a) * r.nextFloat()
        return when (kind) {
            // the heel, then the sole rolling down
            "step_hard" -> { val o = FloatArray((0.30f * SR).toInt()); knock(o, 0f, 1f, floatArrayOf(rr(150f, 185f), rr(410f, 520f), rr(1250f, 1650f)), 48f, 1.4f, 0.42f, r); knock(o, rr(0.055f, 0.075f), 0.42f, floatArrayOf(rr(200f, 250f), 900f), 62f, 1.6f, 0.30f, r); norm(o, 0.75f) }
            "step_soft" -> { val o = FloatArray((0.28f * SR).toInt()); knock(o, 0f, 1f, floatArrayOf(rr(105f, 130f), rr(260f, 320f)), 44f, 1.1f, 0.10f, r); knock(o, rr(0.06f, 0.08f), 0.5f, floatArrayOf(160f), 60f, 1.3f, 0.12f, r); norm(o, 0.65f) }
            "open" -> { val o = FloatArray((0.75f * SR).toInt()); knock(o, 0f, 0.55f, floatArrayOf(1900f, 3150f, 5200f), 95f, 0.7f, 0.6f, r); knock(o, 0.075f, 0.8f, floatArrayOf(850f, 1700f), 80f, 0.9f, 0.45f, r); var y = 0f; for (i in o.indices) { val t = i / SR.toFloat() - 0.12f; if (t > 0f) { y += ((r.nextFloat() * 2f - 1f) - y) * 0.035f; o[i] += y * 0.9f * sin(PI.toFloat() * min(1f, t / 0.6f)) } }; norm(o, 0.55f) }
            "shut" -> { val o = FloatArray((0.55f * SR).toInt()); knock(o, 0f, 1f, floatArrayOf(92f, 178f, 330f), 24f, 1.5f, 0.12f, r); knock(o, 0.022f, 0.5f, floatArrayOf(1400f, 2600f), 90f, 0.8f, 0.5f, r); norm(o, 0.75f) }
            "locked" -> { val o = FloatArray((0.42f * SR).toInt()); for (k in 0..2) { knock(o, k * 0.12f, 0.8f - 0.2f * k, floatArrayOf(620f, 1480f, 2900f), 70f, 0.8f, 0.4f, r) }; norm(o, 0.6f) }
            "keys" -> { val o = FloatArray((1.5f * SR).toInt()); var t = 0f; while (t < 1.35f) { knock(o, t, rr(0.45f, 1f), floatArrayOf(rr(1500f, 2100f), rr(3200f, 4300f)), 170f, 1.1f, 0.5f, r); t += if (r.nextFloat() < 0.14f) rr(0.24f, 0.42f) else rr(0.075f, 0.16f) }; norm(o, 0.42f) }
            "chair" -> { val o = gen(0.55f) { t, _ -> val f = 310f + 90f * sin(t * 7f); (sin(P2 * f * t) + 0.4f * sin(P2 * f * 2.7f * t)) * 0.12f * sin(PI.toFloat() * t / 0.55f) }; knock(o, 0.02f, 0.5f, floatArrayOf(140f, 260f), 40f, 1.2f, 0.1f, r); norm(o, 0.38f) }
            "coffee" -> { var y = 0f; var z = 0f; val o = gen(4.2f) { t, _ -> val w = r.nextFloat() * 2f - 1f; y += (w - y) * 0.05f; z += (w - z) * 0.35f; val grind = if (t < 1.35f) (sin(P2 * 98f * t) + sin(P2 * 196f * t) * 0.6f + y * 3f) * min(1f, t / 0.08f) * min(1f, (1.35f - t) / 0.1f) * 0.5f else 0f; val pour = if (t > 1.8f && t < 3.9f) (z - y) * (0.6f + 0.4f * sin(t * 31f)) * min(1f, (t - 1.8f) / 0.3f) * min(1f, (3.9f - t) / 0.5f) * 0.55f else 0f; val pump = if (t > 1.6f && t < 3.6f) sin(P2 * 51f * t) * 0.22f else 0f; grind + pour + pump }; knock(o, 1.5f, 0.5f, floatArrayOf(520f, 1300f), 60f, 1f, 0.3f, r); norm(o, 0.5f) }
            "water" -> { val o = gen(1.6f) { _, _ -> 0f }; var t = 0f; while (t < 1.4f) { val f = rr(380f, 760f); val i0 = (t * SR).toInt(); for (i in i0 until min(o.size, i0 + 2200)) { val u = (i - i0) / SR.toFloat(); o[i] += sin(P2 * f * u * (1f + 2.4f * u)) * exp(-u * 26f) * 0.6f }; t += rr(0.05f, 0.16f) }; norm(o, 0.4f) }
            "paper" -> { var y = 0f; norm(gen(0.45f) { t, _ -> val w = r.nextFloat() * 2f - 1f; y += (w - y) * 0.45f; (w - y) * (0.35f + 0.65f * abs(sin(t * 23f + 1.3f * sin(t * 61f)))) * sin(PI.toFloat() * t / 0.45f) }, 0.32f) }
            "bell" -> norm(gen(1.8f) { t, _ -> var v = 0f; for ((k, f) in floatArrayOf(2093f, 2097f, 4710f, 7480f).withIndex()) v += sin(P2 * f * t) * exp(-t * (2.6f + 2.2f * k)) / (1f + 0.7f * k); v * min(1f, t / 0.0006f) }, 0.5f)
            "ring" -> norm(gen(1.2f) { t, _ -> val on = if (t < 0.45f || t in 0.60f..1.05f) 1f else 0f; val w = sin(P2 * 22f * t); (sin(P2 * 1180f * t) + 0.6f * sin(P2 * 1475f * t)) * on * (0.6f + 0.4f * w) }, 0.22f)
            "tick" -> { val o = FloatArray((0.09f * SR).toInt()); knock(o, 0f, 1f, floatArrayOf(2400f + 500f * n, 4100f), 190f, 0.5f, 0.6f, r); norm(o, 0.16f) }
            "ticket" -> { var y = 0f; val o = gen(0.5f) { t, _ -> val w = r.nextFloat() * 2f - 1f; y += (w - y) * 0.3f; if (t < 0.32f) y * (0.5f + 0.5f * sin(P2 * 62f * t)) else 0f }; knock(o, 0.34f, 1.2f, floatArrayOf(1300f, 2700f), 110f, 1.4f, 0.6f, r); norm(o, 0.42f) }
            "locker" -> { val o = FloatArray((0.7f * SR).toInt()); knock(o, 0f, 1f, floatArrayOf(235f, 610f, 1130f, 1890f), 13f, 1f, 0.35f, r); norm(o, 0.5f) }
            "bars" -> { val o = FloatArray((1.3f * SR).toInt()); knock(o, 0f, 1f, floatArrayOf(148f, 402f, 988f, 1710f, 2440f), 7f, 0.8f, 0.3f, r); knock(o, 0.10f, 0.5f, floatArrayOf(820f, 2100f), 40f, 1f, 0.5f, r); norm(o, 0.7f) }
            // the rooms: four seconds that join up
            "air_hq" -> loop(4f, r) { t, w, y -> y * 2.2f + 0.05f * sin(P2 * 100f * t) + 0.02f * sin(P2 * 250f * t) + (w - y) * 0.010f }
            // a cat's purr: a low flutter, in and out with its breath
            "purr" -> { val o = gen(3.2f) { t, w -> val b = 0.5f + 0.5f * sin(P2 * t / 1.55f); val f = 25.5f + 1.5f * b; val u = (t * f) % 1f; (exp(-u * 7f) * sin(P2 * 118f * t) * 0.7f + w * 0.10f * exp(-u * 5f)) * (0.35f + 0.65f * b) * min(1f, t * 4f) * min(1f, (3.2f - t) * 3f) }; norm(o, 0.42f) }
            // the court: the canal beyond the wall, the air over the roofs, a far bird now and then
            "air_corte" -> loop(8f, r) { t, w, y -> y * 2.0f * (0.7f + 0.3f * sin(P2 * t / 8f)) + (w - y) * 0.010f + 0.030f * sin(P2 * (260f + 90f * sin(P2 * t * 0.75f)) * t.rem(2f)) * max(0f, sin(P2 * t / 2f)).pow(6) * 0.25f + (if (t.rem(4f) in 1.0f..1.35f) 0.035f * sin(P2 * 3100f * t + 9f * sin(P2 * 17f * t)) * sin(PI.toFloat() * (t.rem(4f) - 1f) / 0.35f) else 0f) }
            "air_sl" -> loop(4f, r) { t, w, y -> y * 1.2f + 0.060f * sin(P2 * 100f * t) + 0.030f * sin(P2 * 300f * t) + 0.012f * sin(P2 * 700f * t) + (w - y) * 0.006f }
            else -> ShortArray(1)
        } }
    /** whole periods of every tone in it, the noise blended into itself at the seam */
    private fun loop(sec: Float, r: Random, f: (Float, Float, Float) -> Float): ShortArray { val n = (sec * SR).toInt(); val x = n / 8; var y = 0f; val a = FloatArray(n + x) { val w = r.nextFloat() * 2f - 1f; y += (w - y) * 0.012f; f(it / SR.toFloat(), w, y) }; for (i in 0 until x) { val k = i / x.toFloat(); a[i] = a[i] * k + a[n + i] * (1f - k) }; return norm(a.copyOf(n), 0.5f) }
}
