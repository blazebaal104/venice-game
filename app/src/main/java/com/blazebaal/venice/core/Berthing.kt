// Laying a boat alongside a fuel pontoon the way a skipper does it: from wherever it is, with the controls a boat has
// (ahead, astern, the helm - never sideways like a crab, never spun on the spot), to the nearest stretch of the berth
// that can take it (at least its after half against the pontoon). Planned once, as a short simulation of a slow boat
// (speed and turn limited, the turn rate proportional to the speed), then played back by core/Fuel.Stop.
//
// All in the station's own frame (metres): the berth is the line y = [berthY] with the water on its -y side, the
// pontoon from x = -[pontoon]/2 to +[pontoon]/2.
package com.blazebaal.venice.core

import kotlin.math.*

object Berthing {
    /** one planned manoeuvre: poses every [DT] s (x, y, heading, signed speed), local frame */
    class Plan(val poses: FloatArray, val bow: Float, val berthX: Float, /** no manoeuvre found: a quick fade to the berth */ val fade: Boolean = false) {
        val count get() = poses.size / 4
        val duration get() = (count - 1) * DT
        fun at(t: Float, out: FloatArray) {
            val k = (t / DT).coerceIn(0f, (count - 1).toFloat()); val i = min(k.toInt(), count - 2).coerceAtLeast(0); val f = k - i
            for (q in 0..3) { val a = poses[i * 4 + q]; val b = poses[(i + 1) * 4 + q]
                out[q] = if (q == 2) a + wrap(b - a) * f else a + (b - a) * f }
        }
    }
    const val DT = 1f / 30f
    /** why the last tries failed (the tests print it) */
    val why = StringBuilder()
    /** the tightest turn of a boat going slowly (m) and the most helm a second */
    private const val RADIUS = 2.6f
    private const val CRUISE = 1.6f; private const val ACCEL = 1.0f

    fun wrap(a: Float): Float { var x = a; while (x > PI) x -= (2 * PI).toFloat(); while (x < -PI) x += (2 * PI).toFloat(); return x }

    /** the stretch of the berth where the boat's middle may lie, bow along [bow] (+1 / -1): its after half on the pontoon */
    fun range(pontoon: Float, len: Float, bow: Float): FloatArray {
        val a = -pontoon / 2; val b = pontoon / 2
        return if (bow > 0f) floatArrayOf(a + len / 2, b) else floatArrayOf(a, b - len / 2)
    }

    /**
     * Plans the boat at (x, y, h) (local, h from the station's +x) with length [len] and half beam [halfBeam] into the
     * berth: tries both ways the bow could lie and both first gears, keeps the quickest that ends alongside without
     * touching the pontoon and without turning the boat more than it needs.
     */
    fun plan(x: Float, y: Float, h: Float, speed: Float, berthY: Float, pontoon: Float, len: Float, halfBeam: Float): Plan =
        planOnce(x, y, h, speed, berthY, pontoon, len, halfBeam) ?: clearThen(x, y, h, berthY, pontoon, len, halfBeam)
            ?: straight(x, y, h, berthY, pontoon, len, if (cos(h) >= 0f) 1f else -1f)

    /** nothing works from here (too close, facing the wrong way): first straight out away from the pontoon - ahead or
     *  astern, whichever moves away - a few metres, then the manoeuvre from there */
    private fun clearThen(x: Float, y: Float, h: Float, berthY: Float, pontoon: Float, len: Float, halfBeam: Float): Plan? {
        val gear = if (sin(h) < 0f) 1f else -1f
        val out = ArrayList<Float>()
        var px = x; var py = y; var v = 0f; var s = 0f; val dist = 4.5f
        while (s < dist) {
            val vt = gear * min(1.3f, sqrt(2f * ACCEL * max(0.02f, dist - s)))
            v += (vt - v).coerceIn(-ACCEL * DT, ACCEL * DT)
            px += v * cos(h) * DT; py += v * sin(h) * DT; s += abs(v) * DT
            out.add(px); out.add(py); out.add(h); out.add(v)
            if (out.size > 4 * 600) return null
        }
        val rest = planOnce(px, py, h, 0f, berthY, pontoon, len, halfBeam) ?: return null
        return Plan(out.toFloatArray() + rest.poses, rest.bow, rest.berthX)
    }

    private fun planOnce(x: Float, y: Float, h: Float, speed: Float, berthY: Float, pontoon: Float, len: Float, halfBeam: Float): Plan? {
        val near = if (cos(h) >= 0f) 1f else -1f
        var best: Plan? = null; var bestScore = Float.MAX_VALUE
        why.setLength(0)
        // a wider swing and a gentler helm for the awkward starts (a long boat on a short pontoon)
        for ((pass, wl) in listOf(2.3f to 0.45f, 3.6f to 0.45f, 3.6f to 0.7f, 5f to 0.95f).withIndex()) for (bow in floatArrayOf(near, -near)) for (gear in floatArrayOf(1f, -1f)) {
            if (best != null && pass > 0) break
            val wide = wl.first; val ldK = wl.second
            val p = sim(x, y, h, speed, berthY, pontoon, len, halfBeam, bow, gear, wide, ldK) ?: continue
            // the boat turned round to the other way only if nothing else works
            val score = p.duration + (if (bow != near) 30f else 0f)
            if (score < bestScore) { bestScore = score; best = p }
        }
        return best
    }

    /** the last resort (a handful of awkward starts in a thousand): no sideways slide through the pontoon - a short fade
     *  to black and the boat is alongside (core/Fuel.Stop and the renderer fade the picture) */
    private fun straight(x: Float, y: Float, h: Float, berthY: Float, pontoon: Float, len: Float, bow: Float): Plan {
        val r = range(pontoon, len, bow); val tx = x.coerceIn(r[0], r[1]); val th = if (bow > 0f) 0f else PI.toFloat()
        val n = 36; val out = FloatArray(n * 4)
        for (i in 0 until n) { val at = i >= n / 2
            out[i * 4] = if (at) tx else x; out[i * 4 + 1] = if (at) berthY else y; out[i * 4 + 2] = if (at) th else h; out[i * 4 + 3] = 0f }
        return Plan(out, bow, tx, fade = true)
    }

    /** does the boat at (x, y, h) touch the pontoon (its inner edge at berthY + halfBeam + a fender's width)? */
    fun touches(x: Float, y: Float, h: Float, berthY: Float, pontoon: Float, len: Float, halfBeam: Float): Boolean {
        val edge = berthY + 1.25f
        val c = cos(h); val s = sin(h)
        for (u in floatArrayOf(-0.5f, 0f, 0.5f)) for (v in floatArrayOf(-1f, 1f)) {
            val px = x + c * u * len - s * v * halfBeam * 0.92f; val py = y + s * u * len + c * v * halfBeam * 0.92f
            if (px > -pontoon / 2 - 0.3f && px < pontoon / 2 + 0.3f && py > edge + 0.12f) return true      // (the fenders give 10 cm)
        }
        return false
    }

    private fun sim(x0: Float, y0: Float, h0: Float, v0: Float, berthY: Float, pontoon: Float, len: Float, halfBeam: Float, bow: Float, gear0: Float, wide: Float, ldK: Float): Plan? {
        val r = range(pontoon, len, bow)
        val th = if (bow > 0f) 0f else PI.toFloat()
        var x = x0; var y = y0; var h = h0; var v = v0.coerceIn(-0.6f, 0.6f); var curv = 0f
        var gear = gear0; var lane = if (abs(y - berthY) < 2.0f && abs(wrap(th - h)) < 0.7f) berthY else berthY - wide
        val out = ArrayList<Float>(); var t = 0f; var turned = 0f; var gearChanges = 0
        fun push() { out.add(x); out.add(y); out.add(h); out.add(v) }
        push()
        val dt = DT
        while (t < 30f) {
            val eh = wrap(th - h)
            if (lane != berthY && abs(eh) < 0.15f && abs(y - lane) < 0.5f) lane = berthY
            // ---- the helm: pure pursuit of a point on the lane ahead in the way it travels
            val travel = if (gear > 0f) h else h + PI.toFloat()
            val dirX = bow * gear                       // along the berth: the way the boat is going along it
            val dy = abs(y - lane)
            val ld = max(max(1.6f, min(ldK * len, 0.22f * len + 0.9f * dy * ldK / 0.45f)), 1.1f * dy + 1.2f)
            val px = x + dirX * ld; val py = lane
            var ang = wrap(atan2(py - y, px - x) - travel)
            // near the pontoon the boat may only lie at so much of an angle to it that neither end's corner reaches the
            // pontoon's edge (a boat pointing a little away swings its stern in): the heading wanted is held to that
            val clear = (berthY + 1.25f + 0.1f) - (y + halfBeam) - (if (abs(y - berthY) < 0.8f) 0.1f else 0.35f) - 0.6f * abs(v) * abs(sin(eh))
            if (clear < len / 2) {
                val emax = asin((clear / (len / 2)).coerceIn(0.06f, 1f))
                val hd = travel + ang + (if (gear < 0f) PI.toFloat() else 0f)
                val e = wrap(hd - th)
                if (abs(e) > emax) ang = wrap(th + sign(e) * emax + (if (gear < 0f) PI.toFloat() else 0f) - travel)
            }
            val want = (2f * sin(ang) / ld).coerceIn(-1f / RADIUS, 1f / RADIUS)
            curv += (want - curv).coerceIn(-1.6f * dt, 1.6f * dt)
            // ---- the throttle: slowly along, braking in time for the berth's end, stopping once alongside
            val endX = if (dirX > 0f) r[1] else r[0]
            val room = (endX - x) * dirX
            val aligned = lane == berthY && abs(y - berthY) < 0.06f && abs(eh) < 0.04f
            val inRange = x >= r[0] - 0.01f && x <= r[1] + 0.01f
            // a little quicker while out on the water, slow for the last few metres
            val cruise = if (abs(y - berthY) > 3f) 2.8f else CRUISE
            var vt = gear * min(cruise, sqrt(2f * ACCEL * max(0f, room - 0.4f)))
            if (aligned && inRange) vt = 0f
            // out of room before alongside: change gear (ahead <-> astern), a skipper's back-and-fill
            if (room < 0.5f && !aligned && abs(v) < 0.05f) { gear = -gear; gearChanges++; if (gearChanges > 4) { why.append("[$bow/$gear0 gears at %.1f %.1f] ".format(x, y)); return null } }
            v += (vt - v).coerceIn(-ACCEL * dt, ACCEL * dt)
            // ---- the boat
            val dh = abs(v) * curv * dt
            h += dh; turned += abs(dh)
            x += v * cos(h) * dt; y += v * sin(h) * dt
            t += dt
            if (touches(x, y, h, berthY, pontoon, len, halfBeam)) { why.append("[$bow/$gear0 touch t%.1f at %.1f %.1f %.2f] ".format(t, x, y, h)); return null }
            push()
            if (aligned && inRange && abs(v) < 0.02f) break
        }
        if (abs(y - berthY) > 0.1f || abs(wrap(th - h)) > 0.08f || x < r[0] - 0.05f || x > r[1] + 0.05f) { why.append("[$bow/$gear0 end %.1f %.2f %.2f] ".format(x, y, h)); return null }
        // a boat that went round more than it had to is not how a skipper does it
        if (turned > abs(wrap(th - h0)) + 1.4f) { why.append("[$bow/$gear0 turned %.1f] ".format(turned)); return null }
        // the last few centimetres eased in exactly
        val n = 12
        val fx = x; val fy = y; val fh = h
        for (i in 1..n) { val f = i / n.toFloat(); x = fx; y = fy + (berthY - fy) * f; h = fh + wrap(th - fh) * f; v = 0f; push() }
        return Plan(out.toFloatArray(), bow, x)
    }
}
