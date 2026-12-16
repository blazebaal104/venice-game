// The V of waves every moving boat leaves behind (NPCs, vaporetti, the other players), simple enough to run on the
// CPU for the four points where our hull meets the water, strong enough to feel: you cross a fast boat's wake and the
// bow lifts and drops over 3-4 crests, each weaker than the one before.
// How: each source boat's track is remembered (a point every 0.2 s for 10 s). Every track point sends out a ring of
// waves at cw = 1/3 of the speed the boat had there - rings spreading slower than the boat that made them line up
// into a V behind it (the Kelvin-like cone, sin(half angle) = cw / v ~ 19.5 deg). At a point we take the strongest
// ring that is passing, as a short train of crests (cos x gaussian), weaker with age and with the boat's speed lower.
package com.blazebaal.venice.core

import kotlin.math.*

object WakeWaves {
    private const val N = 50                     // track points per boat (10 s at 0.2 s)
    private const val EVERY = 0.2f
    private const val LAMBDA = 2.6f              // wavelength of the crests (m)

    private class Track { val x = FloatArray(N); val y = FloatArray(N); val t = FloatArray(N); val v = FloatArray(N); var head = 0; var n = 0; var seen = 0f
        // the box round the remembered track, widened by how far its waves can have spread (cheap reject)
        var x0 = 0f; var x1 = 0f; var y0 = 0f; var y1 = 0f
    }
    private val tracks = HashMap<Int, Track>()
    @Volatile var enabled = true

    /** where boat [id] is now and how fast it goes (m/s); call every frame (cheap: a point every 0.2 s) */
    fun record(id: Int, x: Float, y: Float, speed: Float, time: Float) {
        val tr = tracks.getOrPut(id) { Track() }
        tr.seen = time
        if (tr.n > 0) {
            val last = (tr.head + N - 1) % N
            if (time - tr.t[last] < EVERY) return
            // a jump (teleport, respawn): a new track, no wave line drawn across the city
            if (hypot(x - tr.x[last], y - tr.y[last]) > 40f) { tr.n = 0; tr.head = 0 }
        }
        tr.x[tr.head] = x; tr.y[tr.head] = y; tr.t[tr.head] = time; tr.v[tr.head] = abs(speed)
        tr.head = (tr.head + 1) % N; tr.n = min(N, tr.n + 1)
        var a = Float.MAX_VALUE; var b = -Float.MAX_VALUE; var c = Float.MAX_VALUE; var e = -Float.MAX_VALUE; var vmax = 0f
        for (k in 0 until tr.n) { val i = (tr.head + N - 1 - k) % N; a = min(a, tr.x[i]); b = max(b, tr.x[i]); c = min(c, tr.y[i]); e = max(e, tr.y[i]); vmax = max(vmax, tr.v[i]) }
        val reach = max(1.2f, vmax / 3f) * 10f + 4f * LAMBDA
        tr.x0 = a - reach; tr.x1 = b + reach; tr.y0 = c - reach; tr.y1 = e + reach
    }

    /** forget boats not seen for a few seconds (gone, out of range) */
    fun prune(time: Float) { tracks.values.removeAll { time - it.seen > 4f } }
    fun clear() = tracks.clear()

    /** the wake waves' height (m, + up) at (px, py) now */
    fun height(px: Float, py: Float, time: Float): Float {
        if (!enabled || tracks.isEmpty()) return 0f
        var best = 0f
        for (tr in tracks.values) {
            if (tr.n < 3) continue
            // quick reject: outside the box its waves can have reached
            if (px < tr.x0 || px > tr.x1 || py < tr.y0 || py > tr.y1) continue
            // the nearest point of its track (projected on the segments between the remembered points): the ring sent
            // from there has reached r = cw x age, and that ring's edge is where the arm of the V passes us
            var bestR2 = 1e18f; var bestAge = 0f; var bestV = 0f
            for (k in 0 until tr.n - 1) {
                val i = (tr.head + N - 1 - k) % N; val j = (tr.head + N - 2 - k) % N
                val ax = tr.x[i]; val ay = tr.y[i]; val sx = tr.x[j] - ax; val sy = tr.y[j] - ay
                val l2 = sx * sx + sy * sy
                val f = if (l2 < 1e-6f) 0f else (((px - ax) * sx + (py - ay) * sy) / l2).coerceIn(0f, 1f)
                val rdx = px - ax - sx * f; val rdy = py - ay - sy * f; val r2 = rdx * rdx + rdy * rdy
                if (r2 < bestR2) { bestR2 = r2; bestAge = time - (tr.t[i] + (tr.t[j] - tr.t[i]) * f); bestV = tr.v[i] + (tr.v[j] - tr.v[i]) * f }
            }
            val bestR = sqrt(bestR2)
            if (bestV < 2.5f || bestAge < 0.3f || bestAge > 10f) continue
            val cw = max(1.2f, bestV / 3f)
            val u = (bestR - cw * bestAge) / LAMBDA          // 0 at the arm, the train of crests just outside it
            if (u < -0.6f || u > 3.6f) continue
            // 3-4 crests, the first the biggest; height grows with speed (a fast taxi ~30 cm), fades with age
            val sv = ((bestV - 2.5f) / 11.5f).coerceIn(0f, 1f)
            val amp = 0.3f * sv * sv * (3f - 2f * sv) / (1f + 0.35f * bestAge)
            val w = amp * cos(2f * PI.toFloat() * u) * exp(-u * u / 4.5f)
            if (abs(w) > abs(best)) best = w
        }
        return best
    }
}
