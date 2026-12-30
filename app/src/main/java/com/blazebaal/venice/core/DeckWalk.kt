// Walking about on the launch somebody else is driving. Everything is in the boat's own frame - the feet, the eyes, what the others are told -
// so however she pitches and turns nothing trembles: you move with her, and only your steps are your own. You stay where her deck carries a
// foot and has room for a head (core/Decks), go round whoever is there, and walk back to your place by yourself when you are wanted there.
package com.blazebaal.venice.core

import kotlin.math.*

class DeckWalk(private val d: Decks, x0: Float, y0: Float) {
    var x = 0f; private set; var y = 0f; private set; var z = 0f; private set; var yaw = 0f; private set; private var vx = 0f; private var vy = 0f
    /** false: back in your place */ var on = false; private set; private val seatX = x0; private val seatY = y0; private var way: List<FloatArray>? = null; private var i = 0; val going get() = way != null
    init { cell(x0, y0)?.let { x = it[0]; y = it[1]; z = it[2]; on = true } }
    /** the nearest place to stand to there */
    private fun cell(u: Float, v: Float): FloatArray? { var best: FloatArray? = null; var m = 1.2f; for (a in -12..12) for (b in -12..12) { val p = u + a * C; val q = v + b * C; val e = hypot(p - u, q - v); if (e < m && d.stands(p, q)) { m = e; best = floatArrayOf(p, q, d.height(p, q)) } }; return best }
    private fun ok(u: Float, v: Float, others: List<FloatArray>): Boolean { if (!d.stands(u, v) || abs(d.height(u, v) - z) > STEP) return false; return others.none { val n = hypot(it[0] - u, it[1] - v); n < 0.42f && n < hypot(it[0] - x, it[1] - y) } }
    /** [fwd], [left]: the stick, -1..1, against where you look ([look], against the bow) */
    fun step(dt: Float, fwd: Float, left: Float, look: Float, others: List<FloatArray>) {
        if (!on || dt <= 0f) return; val w = way
        if (w != null) { val p = w[i]; val e = hypot(p[0] - x, p[1] - y); val s = PACE * dt; if (e <= s) { x = p[0]; y = p[1]; i++; if (i >= w.size) { on = false; way = null } } else { x += (p[0] - x) / e * s; y += (p[1] - y) / e * s; turn(atan2(p[1] - y, p[0] - x), dt) } }
        else { val m = max(1f, hypot(fwd, left)); val k = min(1f, dt * 6f); vx += ((cos(look) * fwd - sin(look) * left) / m * PACE - vx) * k; vy += ((sin(look) * fwd + cos(look) * left) / m * PACE - vy) * k; val a = x + vx * dt; val b = y + vy * dt
            if (ok(a, b, others)) { x = a; y = b } else if (ok(a, y, others)) { x = a; vy = 0f } else if (ok(x, b, others)) { y = b; vx = 0f } else { vx = 0f; vy = 0f }
            var o = look - yaw; while (o > PI) o -= 2 * PI.toFloat(); while (o < -PI) o += 2 * PI.toFloat(); if (abs(o) > (if (hypot(vx, vy) > 0.15f) 0.05f else 0.6f)) turn(look, dt) }
        val h = d.height(x, y); if (!h.isNaN()) z += (h - z).coerceIn(-1.5f * dt, 1.5f * dt)
    }
    private fun turn(to: Float, dt: Float) { var o = to - yaw; while (o > PI) o -= 2 * PI.toFloat(); while (o < -PI) o += 2 * PI.toFloat(); yaw += (o * (1f - exp(-dt * 8f))).coerceIn(-3.6f * dt, 3.6f * dt) }
    /** back to your place, round what is in the way */
    fun home(toX: Float = seatX, toY: Float = seatY) {
        if (!on || way != null) return; val g = cell(toX, toY); if (g == null) { on = false; return }; val key = { u: Int, v: Int -> (u + 200) * 1000 + v + 200 }; val from = HashMap<Int, Int>(); val q = ArrayDeque<IntArray>(); q.add(intArrayOf(0, 0)); from[key(0, 0)] = -1; var end = -1
        while (q.isNotEmpty() && end < 0) { val c = q.removeFirst(); val cx = x + c[0] * C; val cy = y + c[1] * C; if (hypot(cx - g[0], cy - g[1]) < C) { end = key(c[0], c[1]); break }; val h = if (c[0] == 0 && c[1] == 0) z else d.height(cx, cy)
            for ((u, v) in DIR) { val k = key(c[0] + u, c[1] + v); if (k in from || abs(c[0] + u) > 90 || abs(c[1] + v) > 40) continue; val nx = cx + u * C; val ny = cy + v * C; if (!d.stands(nx, ny) || abs(d.height(nx, ny) - h) > STEP) continue; from[k] = key(c[0], c[1]); q.add(intArrayOf(c[0] + u, c[1] + v)) } }
        if (end < 0) { on = false; return }; val l = ArrayList<FloatArray>(); var k = end; while (k >= 0) { l.add(floatArrayOf(x + (k / 1000 - 200) * C, y + (k % 1000 - 200) * C)); k = from.getValue(k) }; l.reverse(); l.add(floatArrayOf(g[0], g[1])); way = l; i = 0
    }
    companion object { private const val C = 0.12f; const val PACE = 1.15f; const val STEP = 0.24f; private val DIR = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1) }
}
