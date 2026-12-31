// Walking about on the launch somebody else is driving. Everything is in the boat's own frame - the feet, the eyes, what the others are told -
// so however she pitches and turns nothing trembles: you move with her, and only your steps are your own. You stay where her deck carries a
// foot and has room for a head (core/Decks), go round whoever is there, and walk back to your place by yourself when you are wanted there.
package com.blazebaal.venice.core

import kotlin.math.*

/** Where somebody who is carried is on the launch: on his feet, or in a place he chose himself. [x], [y]: where he stands to take it and where he is when he gets up again; [seat]: its number on the bench across the stern */
enum class Spot(val x: Float, val y: Float, val what: String, val seat: Int = -1) {
    FEET(-1.95f, 0.58f, ""), CABIN(0.10f, 0.06f, "SIEDITI"), LEAN_L(-1.95f, 0.50f, "APPOGGIATI"), LEAN_R(-1.95f, -0.50f, "APPOGGIATI"), BENCH_L(-2.42f, 0.56f, "SIEDITI", 0), BENCH_R(-2.42f, -0.56f, "SIEDITI", 1), BENCH_M(-2.42f, 0f, "SIEDITI", 2);
    val sits get() = this == CABIN || seat >= 0; val leans get() = this == LEAN_L || this == LEAN_R; val side get() = if (this == LEAN_R) -1f else 1f
}
/** The police launch as somebody walks about on her: her cabin is lower than a person, and one goes in all the same */
object Aboard {
    const val SOLE = 0.36f; /** the cabin's ceiling, the top of its doorway */ const val CEIL = 1.89f; const val DOOR_TOP = 1.87f; const val DOOR_X = -0.80f; const val DOOR_Y = 0.40f
    fun inCabin(x: Float, y: Float) = x > -0.92f && x < 1.6f && abs(y) < 1.0f
    fun head(x: Float, y: Float) = if (x > -0.98f && x < -0.62f && y > 0.13f && y < 0.69f) -0.36f else if (inCabin(x, y)) 1.24f else 1.72f
    /** how far somebody stoops there by himself, going in: before the lintel, not under it */ fun stoop(x: Float, y: Float): Float { if (!inCabin(x, y) && abs(y - DOOR_Y) > 0.6f) return 0f; val k = ((x + 1.65f) / 0.5f).coerceIn(0f, 1f); return 0.42f * k * k * (3f - 2f * k) }
    /** what is over the head there */ fun roof(x: Float, y: Float) = if (!inCabin(x, y)) 9f else if (x < -0.66f) DOOR_TOP else CEIL
}

class DeckWalk(private val d: Decks, x0: Float, y0: Float) {
    var x = 0f; private set; var y = 0f; private set; var z = 0f; private set; var yaw = 0f; private set; private var vx = 0f; private var vy = 0f
    /** false: back in your place */ var on = false; private set; private val seatX = x0; private val seatY = y0; private var way: List<FloatArray>? = null; private var i = 0; val going get() = way != null
    init { cell(x0, y0)?.let { x = it[0]; y = it[1]; z = it[2]; on = true } }
    /** the nearest place to stand to there */
    private fun cell(u: Float, v: Float): FloatArray? { var best: FloatArray? = null; var m = 1.2f; for (a in -12..12) for (b in -12..12) { val p = u + a * C; val q = v + b * C; val e = hypot(p - u, q - v); if (e < m && d.stands(p, q)) { m = e; best = floatArrayOf(p, q, d.height(p, q)) } }; return best }
    private fun ok(u: Float, v: Float, others: List<FloatArray>): Boolean { if (!d.stands(u, v) || d.height(u, v) > TOP || abs(d.height(u, v) - z) > STEP) return false; return others.none { val n = hypot(it[0] - u, it[1] - v); n < 0.42f && n < hypot(it[0] - x, it[1] - y) } }
    /** [fwd], [left]: the stick, -1..1, against where you look ([look], against the bow) */
    fun step(dt: Float, fwd: Float, left: Float, look: Float, others: List<FloatArray>, /** a gun up: he stands square to where he looks */ square: Boolean = false) {
        if (!on || dt <= 0f) return; val w = way
        if (w != null) { val p = w[i]; val e = hypot(p[0] - x, p[1] - y); val s = (if (quick && x < -1.6f) QUICK else PACE) * dt; if (e <= s) { x = p[0]; y = p[1]; i++; if (i >= w.size) { on = stays; stays = false; quick = false; way = null } } else { x += (p[0] - x) / e * s; y += (p[1] - y) / e * s; turn(atan2(p[1] - y, p[0] - x), dt) } }
        else { val m = max(1f, hypot(fwd, left)); val k = min(1f, dt * 6f); vx += ((cos(look) * fwd - sin(look) * left) / m * PACE - vx) * k; vy += ((sin(look) * fwd + cos(look) * left) / m * PACE - vy) * k; val a = x + vx * dt; val b = y + vy * dt
            if (ok(a, b, others)) { x = a; y = b } else if (ok(a, y, others)) { x = a; vy = 0f } else if (ok(x, b, others)) { y = b; vx = 0f } else { vx = 0f; vy = 0f }
            var o = look - yaw; while (o > PI) o -= 2 * PI.toFloat(); while (o < -PI) o += 2 * PI.toFloat(); if (abs(o) > (if (square || hypot(vx, vy) > 0.15f) 0.05f else 0.6f)) turn(look, dt) }
        val h = d.height(x, y); if (!h.isNaN()) z += (h - z).coerceIn(-1.5f * dt, 1.5f * dt)
    }
    private fun turn(to: Float, dt: Float) { var o = to - yaw; while (o > PI) o -= 2 * PI.toFloat(); while (o < -PI) o += 2 * PI.toFloat(); yaw += (o * (1f - exp(-dt * 8f))).coerceIn(-3.6f * dt, 3.6f * dt) }
    /** nobody drives him any more: he stays where he is */ fun stay() { way = null }
    private var quick = false; /** the way is done and he is there */ val there get() = !on
    /** over there by yourself, quickly; there you go on as you like (still on your feet) */ fun over(tx: Float, ty: Float) { if (!on || way != null) return; home(tx, ty); if (way == null) on = true else { quick = true; stays = true } }
    private var stays = false; val swift get() = quick && way != null
    /** back to your place, round what is in the way */
    fun home(toX: Float = seatX, toY: Float = seatY) {
        if (!on || way != null) return; val g = cell(toX, toY); if (g == null) { on = false; return }; val key = { u: Int, v: Int -> (u + 200) * 1000 + v + 200 }; val from = HashMap<Int, Int>(); val q = ArrayDeque<IntArray>(); q.add(intArrayOf(0, 0)); from[key(0, 0)] = -1; var end = -1
        while (q.isNotEmpty() && end < 0) { val c = q.removeFirst(); val cx = x + c[0] * C; val cy = y + c[1] * C; if (hypot(cx - g[0], cy - g[1]) < C) { end = key(c[0], c[1]); break }; val h = if (c[0] == 0 && c[1] == 0) z else d.height(cx, cy)
            for ((u, v) in DIR) { val k = key(c[0] + u, c[1] + v); if (k in from || abs(c[0] + u) > 90 || abs(c[1] + v) > 40) continue; val nx = cx + u * C; val ny = cy + v * C; if (!d.stands(nx, ny) || d.height(nx, ny) > TOP || abs(d.height(nx, ny) - h) > STEP) continue; from[k] = key(c[0], c[1]); q.add(intArrayOf(c[0] + u, c[1] + v)) } }
        if (end < 0) { on = false; return }; val l = ArrayList<FloatArray>(); var k = end; while (k >= 0) { l.add(floatArrayOf(x + (k / 1000 - 200) * C, y + (k % 1000 - 200) * C)); k = from.getValue(k) }; l.reverse(); l.add(floatArrayOf(g[0], g[1])); way = l; i = 0
    }
    companion object { private const val C = 0.12f; const val PACE = 1.15f; const val QUICK = 1.7f; const val STEP = 0.24f; /** nobody climbs on the benches or the rail */ const val TOP = 0.62f; private val DIR = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1) }
}
