// The police job: a boat that won't stop for a check runs through the canals, you chase it with the siren on and
// bring it to a halt alongside. The suspect follows real routes along the water (core/RoutePlanner, planned off the
// render thread by the caller) to escape points 0.8-1.5 km away, fast on the straights, slower in the bends, speeding
// up when you're close. Alongside it (close, matched speed) the arrest bar fills; far behind it drains; lost for too
// long, or the clock runs out, it got away. Pure logic.
package com.blazebaal.venice.core

import kotlin.math.*

class Chase(seed: Long) {
    enum class Phase { WAIT_ROUTE, CHASE, ARRESTED, ESCAPED }
    sealed class Ev {
        class Info(val text: String, val good: Boolean = true) : Ev()
        class Arrested(val eur: Float, val seconds: Float) : Ev()
        class Escaped(val why: String) : Ev()
        /** the suspect needs a route from (x, y) to somewhere: the caller plans it and hands it to [route] */
        class NeedRoute(val x: Float, val y: Float, val tx: Float, val ty: Float) : Ev()
    }
    private val rnd = java.util.Random(seed)
    var phase = Phase.WAIT_ROUTE; private set
    var x = 0f; var y = 0f; var h = 0f; var speed = 0f; private set
    private var path: FloatArray? = null; private var seg = 0
    var bar = 0f; private set            // the arrest bar 0..1
    var clock = 0f; private set
    var lost = 0f; private set           // seconds too far behind
    var dist = 0f; private set
    // the ladders: engine (the caller caps the player's speed), equipment (faster arrest, longer reach), hull
    var gearLevel = 0; var hullLevel = 0; var levels = 0
    /** the land mask (the caller's world): ahead blocked, the suspect turns straight for the next route point */
    var solid: ((Float, Float) -> Float)? = null
    var top = 11f                         // the suspect's top speed (m/s), set per chase
    private var asked = false; private var panic = 0f
    val limit get() = 240f
    val reach get() = 450f + 60f * gearLevel

    /** start a chase with the suspect at (sx, sy), heading [sh] */
    fun begin(sx: Float, sy: Float, sh: Float, difficulty: Float) {
        x = sx; y = sy; h = sh; speed = 4f; bar = 0f; clock = 0f; lost = 0f; path = null; seg = 0
        top = 10f + 4f * difficulty.coerceIn(0f, 1f)
        phase = Phase.WAIT_ROUTE; asked = false
    }
    fun route(r: FloatArray?) {
        if (r == null || r.size < 4) { asked = false; return }
        path = r; seg = 0; if (phase == Phase.WAIT_ROUTE) phase = Phase.CHASE; asked = false
    }

    fun update(dt: Float, px: Float, py: Float, pv: Float, impact: Float): List<Ev> {
        val ev = ArrayList<Ev>()
        if (phase == Phase.ARRESTED || phase == Phase.ESCAPED) return ev
        dist = hypot(x - px, y - py)
        val p = path
        if (p == null || seg >= p.size / 2 - 1) {
            if (!asked) {
                // somewhere new to run to: away from the police, 0.8-1.5 km
                val a0 = atan2(y - py, x - px) + (rnd.nextFloat() - 0.5f) * 1.6f
                val d = 800f + 700f * rnd.nextFloat()
                ev.add(Ev.NeedRoute(x, y, x + cos(a0) * d, y + sin(a0) * d)); asked = true
            }
            speed = max(0f, speed - dt * 3f)
        } else {
            // follow the route: aim a few metres ahead, slow for the bends
            val ax = p[seg * 2 + 2]; val ay = p[seg * 2 + 3]
            val dx = ax - x; val dy = ay - y; val dl = hypot(dx, dy)
            if (dl < 6f) seg++
            val want = atan2(dy, dx)
            var dh = want - h; while (dh > PI) dh -= 2 * PI.toFloat(); while (dh < -PI) dh += 2 * PI.toFloat()
            h += dh.coerceIn(-1.6f * dt, 1.6f * dt)
            solid?.let { if (it(x + cos(h) * 4f, y + sin(h) * 4f) > 0.5f) { h = want; speed *= 0.9f } }
            if (dist < 40f) panic = 3f
            panic = max(0f, panic - dt)
            val bend = (abs(dh) / 1.2f).coerceIn(0f, 0.7f)
            val target = top * (1f - bend) * (if (panic > 0f) 1.18f else 1f) * (if (impact > 3f && dist < 15f) 0.5f else 1f)
            speed += (target - speed).coerceIn(-6f * dt, 3.5f * dt)
            x += cos(h) * speed * dt; y += sin(h) * speed * dt
        }
        if (phase == Phase.WAIT_ROUTE) return ev
        clock += dt
        // the arrest: close and at its speed
        val close = dist < 11f + 1.5f * gearLevel && abs(abs(pv) - speed) < 3.5f
        bar = if (close) min(1f, bar + dt * (0.28f + 0.05f * gearLevel)) else max(0f, bar - dt * 0.12f)
        if (bar >= 1f) {
            phase = Phase.ARRESTED; speed = 0f
            // the time it took (and the wait for the call) at the hourly rate, up to 20 % more for a quick one
            val eur = JobRules.eurHour / 3600f * (clock + 14f) * (0.95f + 0.25f * (1f - clock / limit).coerceIn(0f, 1f)) * (1f + 0.03f * levels)
            ev.add(Ev.Arrested(eur, clock)); return ev
        }
        lost = if (dist > reach) lost + dt else max(0f, lost - dt * 2f)
        if (lost > 8f) { phase = Phase.ESCAPED; ev.add(Ev.Escaped("Lo hai perso di vista")) }
        else if (clock > limit) { phase = Phase.ESCAPED; ev.add(Ev.Escaped("Tempo scaduto")) }
        return ev
    }
}
