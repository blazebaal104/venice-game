// Pigeons on the squares: a dozen to a place, walking about with their heads going, pecking; when somebody walks into them or a boat goes by fast they take off, wheel
// round over the houses' first floors and come down again, there or a little further on. Only the places near the player are alive. Pure.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class TownBirds(/** x y z radius of each place */ val places: Array<FloatArray>) {
    class Bird { var x = 0f; var y = 0f; var z = 0f; var yaw = 0f; var gx = 0f; var gy = 0f; var v = 0f; var t = 0f; var wait = 0f; var flying = false; var phase = 0f; /** 0 folded .. 1 open */ var open = 0f; var bank = 0f; var fx = 0f; var fy = 0f; var fz = 0f; var ft = 0f; var long = 1f; var turn = 1f; var peck = 0f }
    private class Flock(val at: FloatArray, n: Int, r: Random) { val birds = Array(n) { Bird() }; var seen = 0f; init { for (b in birds) { val a = r.nextFloat() * 6.283f; val d = sqrt(r.nextFloat()) * at[3]; b.x = at[0] + cos(a) * d; b.y = at[1] + sin(a) * d; b.z = at[2]; b.yaw = r.nextFloat() * 6.283f; b.gx = b.x; b.gy = b.y; b.wait = r.nextFloat() * 3f; b.phase = r.nextFloat() * 6f } } }
    private val live = HashMap<Int, Flock>(); private val r = Random(9); /** how many have just taken off, and where: for the ears */ var rush = 0; var rushX = 0f; var rushY = 0f
    val count get() = live.values.sumOf { it.birds.size }
    fun each(f: (Bird) -> Unit) { for (q in live.values) for (b in q.birds) f(b) }
    /** [who]: x, y, speed of whatever moves near; [few]: weak phones; [night]: they sleep on the cornices */
    fun update(dt: Float, x: Float, y: Float, reach: Float, few: Boolean, night: Boolean, rain: Boolean, who: FloatArray, n: Int) { rush = 0
        for (i in places.indices) { val p = places[i]; val d = hypot(p[0] - x, p[1] - y); if (d < reach && !night && !live.containsKey(i) && live.size < 6) live[i] = Flock(p, (if (few) 5 else if (rain) 6 else 12) + i % 4, Random(i * 31L + 7)) else if (d > reach * 1.25f) live.remove(i) }
        for (f in live.values) { var fright = false; for (k in 0 until n) if (who[k * 3 + 2] > 0.4f && hypot(who[k * 3] - f.at[0], who[k * 3 + 1] - f.at[1]) < f.at[3] + 3f + who[k * 3 + 2] * 0.5f) { for (b in f.birds) if (!b.flying && hypot(b.x - who[k * 3], b.y - who[k * 3 + 1]) < 1.25f + who[k * 3 + 2] * 0.35f) { off(b, f, who[k * 3], who[k * 3 + 1]); fright = true } }
            if (fright && r.nextFloat() < 0.4f) for (b in f.birds) if (!b.flying && r.nextFloat() < 0.5f) off(b, f, b.x + r.nextFloat() - 0.5f, b.y + r.nextFloat() - 0.5f)
            for (b in f.birds) step(b, f, dt) } }
    private fun off(b: Bird, f: Flock, tx: Float, ty: Float) { b.flying = true; b.ft = -r.nextFloat() * 0.35f; b.long = 4.5f + r.nextFloat() * 4f; b.fx = b.x; b.fy = b.y; b.fz = b.z; b.yaw = atan2(b.y - ty, b.x - tx) + (r.nextFloat() - 0.5f) * 0.9f; b.turn = if (r.nextBoolean()) 1f else -1f; val a = r.nextFloat() * 6.283f; val d = sqrt(r.nextFloat()) * f.at[3]; b.gx = f.at[0] + cos(a) * d; b.gy = f.at[1] + sin(a) * d; b.v = 0f; rush++; rushX = b.x; rushY = b.y }
    private fun step(b: Bird, f: Flock, dt: Float) { b.t += dt
        if (b.flying) { b.ft += dt; if (b.ft < 0f) return; val u = b.ft / b.long; b.open = min(1f, b.open + dt * 6f); b.phase += dt * (if (u < 0.35f) 52f else if (u > 0.85f) 44f else 34f)
            if (u >= 1f && hypot(b.x - b.gx, b.y - b.gy) < 0.3f) { b.flying = false; b.z = f.at[2]; b.v = 0f; b.wait = 0.6f + r.nextFloat(); b.bank = 0f; return }
            val home = atan2(b.gy - b.y, b.gx - b.x); val want = if (u < 0.55f) b.yaw + b.turn * 1.1f * dt * 30f else home; val dy = TownPlan.wrap(want - b.yaw); val rate = if (u < 0.55f) 1.0f else 3.4f; val st = dy.coerceIn(-rate * dt, rate * dt); b.yaw += st; b.bank += ((-st / dt * 0.45f).coerceIn(-0.7f, 0.7f) - b.bank) * min(1f, dt * 5f)
            val left = hypot(b.gx - b.x, b.gy - b.y); val sp = if (u < 0.55f) min(8f, 2.5f + b.ft * 6f) else min(8f, max(0.8f, left * 1.6f)); b.v += (sp - b.v) * min(1f, dt * 4f); val m = if (u > 0.9f && left < 1.5f) min(left, b.v * dt) else b.v * dt; if (u > 0.9f && left < 1.5f) { b.x += (b.gx - b.x) / max(1e-3f, left) * m; b.y += (b.gy - b.y) / max(1e-3f, left) * m } else { b.x += cos(b.yaw) * m; b.y += sin(b.yaw) * m }
            val top = 3.2f + 2.6f * ((b.turn + 1f) * 0.3f + (b.long - 4.5f) / 4f); val goal = f.at[2] + (if (u < 0.55f) top * min(1f, b.ft / 1.6f) else top * (left / 9f).coerceIn(0f, 1f)); b.z += (goal - b.z) * min(1f, dt * 3.2f); if (b.z < f.at[2]) b.z = f.at[2]; return }
        b.open = max(0f, b.open - dt * 5f); if (b.wait > 0f) { b.wait -= dt; b.v = 0f; b.peck = if (b.wait > 0.2f && sin(b.t * 7f + b.phase) > 0.1f) min(1f, b.peck + dt * 7f) else max(0f, b.peck - dt * 6f); return }
        b.peck = max(0f, b.peck - dt * 6f); val dx = b.gx - b.x; val dy = b.gy - b.y; val d = hypot(dx, dy); if (d < 0.06f) { b.wait = 0.8f + r.nextFloat() * 4f; val a = b.yaw + (r.nextFloat() - 0.5f) * 3f; val l = 0.3f + r.nextFloat() * 1.3f; val nx = b.x + cos(a) * l; val ny = b.y + sin(a) * l; if (hypot(nx - f.at[0], ny - f.at[1]) < f.at[3]) { b.gx = nx; b.gy = ny } else { b.gx = b.x + (f.at[0] - b.x) * 0.3f; b.gy = b.y + (f.at[1] - b.y) * 0.3f }; return }
        val w = TownPlan.wrap(atan2(dy, dx) - b.yaw); b.yaw += w.coerceIn(-5f * dt, 5f * dt); if (abs(w) < 0.5f) { b.v = 0.32f; val m = min(d, b.v * dt); b.x += dx / d * m; b.y += dy / d * m } else b.v = 0f }
}
