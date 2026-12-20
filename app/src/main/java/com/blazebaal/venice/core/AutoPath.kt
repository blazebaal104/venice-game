// A drive the game does for you (the autopilot of the cutscenes): the workshops and the dealer take the helm and steer
// the player's own boat, in the real city on the real water, along a path - into the yard, alongside the berth - and
// brake it to a stop there. A path is a polyline of world points, rounded off (Chaikin), walked by distance with a
// speed profile: from the speed you had, up or down to a cruise, and braking smoothly to nothing at the end. The pose
// it gives (x, y, heading, speed) is what the boat is set to each frame; the physics are paused meanwhile, the wake
// and the water are the city's own.
//
// Paths can come from data (core/AutoPath.parse: "x y" pairs in a frame, see assets/workshop/<id>.txt "path_in"),
// or be built by the caller (a curve from wherever you were into a fixed approach).
package com.blazebaal.venice.core

import kotlin.math.*

class AutoPath(points: FloatArray, startSpeed: Float, val cruise: Float = 3.2f, val brakeDist: Float = 7f) {
    /** the rounded polyline, x y pairs */
    val pts: FloatArray = smooth(points)
    private val cum: FloatArray
    val length: Float
    /** the schedule: distance along the path at time t, built once */
    private val times = ArrayList<Float>(); private val dists = ArrayList<Float>()
    val duration: Float
    init {
        val n = pts.size / 2
        cum = FloatArray(n)
        for (i in 1 until n) cum[i] = cum[i - 1] + hypot(pts[i * 2] - pts[i * 2 - 2], pts[i * 2 + 1] - pts[i * 2 - 1])
        length = cum[n - 1]
        // integrate the speed profile: start at v0, approach the cruise at ~1 m/s2, brake to 0 over the last brakeDist
        // (v^2 = 2 a s, a gentle constant deceleration: no lurch at either end)
        val v0 = startSpeed.coerceIn(0.8f, 9f)
        var s = 0f; var v = v0; var t = 0f
        val dt = 1f / 60f
        times.add(0f); dists.add(0f)
        while (s < length - 0.005f && t < 120f) {
            val left = length - s
            val brakeV = sqrt(2f * (cruise * cruise / (2f * brakeDist)) * max(left, 0f))
            val target = min(cruise, brakeV)
            v += (target - v).coerceIn(-2.2f * dt, 1.0f * dt)
            v = max(v, min(0.25f, left * 2f))
            s = min(length, s + v * dt); t += dt
            times.add(t); dists.add(s)
        }
        duration = t
    }

    /** the pose at [t] seconds: out = x, y, heading, speed */
    fun pose(t: Float, out: FloatArray) {
        val k = ((t / duration.coerceAtLeast(1e-3f)) * (times.size - 1)).let { it.coerceIn(0f, (times.size - 1).toFloat()) }
        val i = k.toInt().coerceAtMost(times.size - 2).coerceAtLeast(0)
        val f = k - i
        val s = dists[i] + (dists[min(i + 1, dists.size - 1)] - dists[i]) * f
        val sp = if (i + 1 < dists.size) (dists[i + 1] - dists[i]) * 60f else 0f
        at(s, out); out[3] = if (t >= duration) 0f else sp
    }
    fun done(t: Float) = t >= duration

    /** the point at distance [s] and the heading there (looked at a little ahead, so turns are smooth) */
    fun at(s: Float, out: FloatArray) {
        point(s, out)
        val x = out[0]; val y = out[1]
        val ahead = FloatArray(2)
        if (s < length - 0.6f) { point(s + 0.6f, ahead); out[2] = atan2(ahead[1] - y, ahead[0] - x) }
        else { point(max(0f, length - 0.6f), ahead); out[2] = atan2(y - ahead[1], x - ahead[0]) }
    }
    private fun point(s0: Float, out: FloatArray) {
        val s = s0.coerceIn(0f, length)
        var lo = 0; var hi = cum.size - 1
        while (hi - lo > 1) { val m = (lo + hi) / 2; if (cum[m] <= s) lo = m else hi = m }
        val l = cum[hi] - cum[lo]
        val f = if (l > 1e-6f) (s - cum[lo]) / l else 0f
        out[0] = pts[lo * 2] + (pts[hi * 2] - pts[lo * 2]) * f
        out[1] = pts[lo * 2 + 1] + (pts[hi * 2 + 1] - pts[lo * 2 + 1]) * f
    }

    companion object {
        /** Chaikin's corner cutting, three rounds: the turns become curves, the ends stay put */
        fun smooth(p: FloatArray): FloatArray {
            var a = p
            repeat(3) {
                val n = a.size / 2
                if (n < 3) return a
                val o = ArrayList<Float>(); o.add(a[0]); o.add(a[1])
                for (i in 0 until n - 1) {
                    val x0 = a[i * 2]; val y0 = a[i * 2 + 1]; val x1 = a[i * 2 + 2]; val y1 = a[i * 2 + 3]
                    if (i > 0) { o.add(0.75f * x0 + 0.25f * x1); o.add(0.75f * y0 + 0.25f * y1) }
                    if (i < n - 2) { o.add(0.25f * x0 + 0.75f * x1); o.add(0.25f * y0 + 0.75f * y1) }
                }
                o.add(a[a.size - 2]); o.add(a[a.size - 1])
                a = o.toFloatArray()
            }
            return a
        }
        /** "x y; x y; ..." (or one pair per line) into a flat array */
        fun parse(s: String): FloatArray = s.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            .flatMap { it.split(Regex("\\s+")).take(2).map { v -> v.toFloat() } }.toFloatArray()
    }
}
