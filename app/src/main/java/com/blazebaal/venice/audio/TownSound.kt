// What the quays sound like from the boat: the talk of the crowd, cups and plates at the tables, the sellers of the market calling, steps on a bridge, pigeons
// going up. How loud and from which side follows the people that are really there (core/TownLife.heard): the drawing thread tells, the sound thread plays.
package com.blazebaal.venice.audio

import kotlin.math.*

object TownSound {
    const val TALK = 0; const val TABLES = 1; const val SELL = 2; const val STEPS = 3
    /** each: how many near by (one at ten metres counts a half), where on the whole */ private val sum = FloatArray(4); private val px = FloatArray(4); private val py = FloatArray(4)
    @Volatile private var rush = 0; @Volatile private var rushX = 0f; @Volatile private var rushY = 0f; private var seen = 0
    fun tell(heard: Array<FloatArray>, flown: Int, x: Float, y: Float) { for (k in 0..3) { val h = heard[k]; val n = h[0]; if (n > 0.01f) { px[k] = h[1] / n; py[k] = h[2] / n }; sum[k] = n }; if (flown > 0) { rushX = x; rushY = y; rush++ } }
    fun hush() { sum.fill(0f) }
    /** how loud a bed of sound is for so many: it fills up, a crowd of a hundred is not ten times one of ten */
    fun gain(k: Int): Float = LOUD[k] * (1f - exp(-max(0f, sum[k] - 0.03f) * FILL[k]))
    fun x(k: Int) = px[k]; fun y(k: Int) = py[k]
    /** pigeons gone up since the last time asked: where, or null */
    fun wings(): FloatArray? { val r = rush; if (r == seen) return null; seen = r; return floatArrayOf(rushX, rushY) }
    private val LOUD = floatArrayOf(1.15f, 0.7f, 0.6f, 0.75f); private val FILL = floatArrayOf(0.22f, 0.45f, 0.5f, 0.6f)

    // the sound thread's
    private val g = FloatArray(4); private var callT = 4f; private var sayT = 9f; private var last = -1
    fun ease(k: Int, dt: Float, on: Boolean): Float { val t = if (on) gain(k) else 0f; g[k] += (t - g[k]) * min(1f, dt * 1.6f); return g[k] }
    /** which call is due now, of [n]: never the same twice; -1: none. More sellers near, more often */
    fun call(dt: Float, n: Int, r: java.util.Random): Int { val s = sum[SELL]; if (s < 0.12f || n < 2) return -1; callT -= dt * (0.6f + min(1.4f, s * 0.5f)); if (callT > 0f) return -1; callT = 3.5f + r.nextFloat() * 7f; var k = r.nextInt(n); if (k == last) k = (k + 1) % n; last = k; return k }
    fun say(dt: Float, n: Int, r: java.util.Random): Int { val s = sum[TALK]; if (s < 0.5f || n < 2) return -1; sayT -= dt * min(1.5f, 0.4f + s * 0.15f); if (sayT > 0f) return -1; sayT = 9f + r.nextFloat() * 14f; return r.nextInt(n) }
}
