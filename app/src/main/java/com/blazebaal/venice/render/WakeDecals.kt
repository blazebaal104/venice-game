// Pre-baked wakes and water columns (assets/water/kelvin.png, spray.png, baked by tools/water/wake_sprites.py):
// instead of simulating the water, each boat lays a textured mesh along the path it has just followed - the Kelvin
// pattern (divergent and transverse waves inside the cusp lines, the churned wash, the slick) stretched over it by the
// distance from the stern, so the wake bends when the boat turns. Its layers change with the boat in real time: a slow
// boat leaves a short, calm V of small waves and no foam; a planing boat a long, narrower wake with white water, and
// throws up a column of water behind the propeller and spray sheets at the bow (animated sprite loops). The mesh is
// fine enough (6 columns, pieces of at most 3 m) to follow the waves it lies on instead of cutting under them.
// Vertex: x, y, z, u, v, amplitude (waves) or alpha (spray), foam.
package com.blazebaal.venice.render

import kotlin.math.*

class WakeDecals {
    private class Track {
        val px = FloatArray(N); val py = FloatArray(N); var head = 0; var count = 0; var seen = 0f
    }
    companion object { const val N = 48; const val STEP = 2.5f; const val F = 7; const val MAX_V = 24000; const val COLS = 6; const val SPRAY_V = 1200 }
    private val tracks = HashMap<Int, Track>()
    val wake = FloatArray(MAX_V * F); var wakeN = 0; private set
    val spray = FloatArray(SPRAY_V * F); var sprayN = 0; private set
    private val ptsX = FloatArray(80); private val ptsY = FloatArray(80); private val ptsD = FloatArray(80)

    fun begin() { wakeN = 0; sprayN = 0 }

    private fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    /** a boat's wake: id (stable per boat), centre, heading, speed m/s, half length, beam, its top speed (m/s), and
     *  whether it planes (light, fast hulls) */
    fun boat(id: Int, x: Float, y: Float, heading: Float, speed: Float, halfLen: Float, beam: Float, top: Float, planing: Boolean, time: Float) {
        val sx = x - cos(heading) * halfLen; val sy = y - sin(heading) * halfLen
        val t = tracks.getOrPut(id) { Track() }
        t.seen = time
        if (t.count == 0 || hypot(sx - t.px[t.head], sy - t.py[t.head]) > 40f) { t.count = 1; t.head = 0; t.px[0] = sx; t.py[0] = sy }
        else if (hypot(sx - t.px[t.head], sy - t.py[t.head]) > STEP) { t.head = (t.head + 1) % N; t.px[t.head] = sx; t.py[t.head] = sy; t.count = min(N, t.count + 1) }
        val sp = abs(speed)
        if (sp < 0.5f) return
        val f = (sp / max(top, 1f)).coerceIn(0f, 1.2f)
        // the layers: small calm waves when slow; on the plane, white water and a long wake, narrower (high Froude)
        val foam = if (planing) smooth(0.35f, 0.95f, f) else 0.25f * smooth(0.6f, 1f, f)
        val amp = (sp / 4f).coerceIn(0.15f, 1f)
        val len = if (planing && foam > 0f) (8f + sp * 3f + foam * sp * 2.5f).coerceAtMost(110f) else (6f + sp * 3.5f).coerceAtMost(30f)
        val tanK = 0.354f * (1f - 0.45f * foam)
        // the path back from the stern: the track's points, newest first, then straight on past its end, in pieces
        // of at most 3 m
        ptsX[0] = sx; ptsY[0] = sy; ptsD[0] = 0f
        var n = 1
        var k = 0; var dirx = -cos(heading); var diry = -sin(heading)
        var guard = 0
        while (ptsD[n - 1] < len - 0.01f && n < ptsX.size && guard++ < 400) {
            val ax = ptsX[n - 1]; val ay = ptsY[n - 1]
            var bx: Float; var by: Float
            if (k < t.count) {
                val i = (t.head - k + N) % N
                bx = t.px[i]; by = t.py[i]
                if (hypot(bx - ax, by - ay) < 0.5f) { k++; continue }
            } else { bx = ax + dirx * 3f; by = ay + diry * 3f }
            val el = hypot(bx - ax, by - ay)
            dirx = (bx - ax) / el; diry = (by - ay) / el
            val step = min(el, 3f)
            ptsX[n] = ax + dirx * step; ptsY[n] = ay + diry * step; ptsD[n] = ptsD[n - 1] + step
            if (k < t.count && step >= el - 1e-3f) k++              // reached that track point: on to the next
            n++
        }
        // the strip: COLS columns across, every piece a row of quads
        for (i in 0 until n - 1) {
            if (wakeN + COLS * 6 > MAX_V) return
            val ax = ptsX[i]; val ay = ptsY[i]; val bx = ptsX[i + 1]; val by = ptsY[i + 1]
            val ex = bx - ax; val ey = by - ay; val el = max(hypot(ex, ey), 1e-3f)
            val nx = -ey / el; val ny = ex / el
            val d0 = ptsD[i]; val d1 = min(ptsD[i + 1], len)
            val w0 = (beam * 0.5f + d0 * tanK) / 0.94f; val w1 = (beam * 0.5f + d1 * tanK) / 0.94f
            val v0 = d0 / len; val v1 = d1 / len
            for (c in 0 until COLS) {
                val u0 = c.toFloat() / COLS; val u1 = (c + 1f) / COLS
                val s0 = u0 * 2f - 1f; val s1 = u1 * 2f - 1f
                val x00 = ax + nx * w0 * s0; val y00 = ay + ny * w0 * s0
                val x10 = ax + nx * w0 * s1; val y10 = ay + ny * w0 * s1
                val x11 = bx + nx * w1 * s1; val y11 = by + ny * w1 * s1
                val x01 = bx + nx * w1 * s0; val y01 = by + ny * w1 * s0
                put(x00, y00, 0f, u0, v0, amp, foam); put(x10, y10, 0f, u1, v0, amp, foam); put(x11, y11, 0f, u1, v1, amp, foam)
                put(x00, y00, 0f, u0, v0, amp, foam); put(x11, y11, 0f, u1, v1, amp, foam); put(x01, y01, 0f, u0, v1, amp, foam)
            }
        }
    }

    private fun put(x: Float, y: Float, z: Float, u: Float, v: Float, a: Float, f: Float) {
        val o = wakeN * F; wake[o] = x; wake[o + 1] = y; wake[o + 2] = z; wake[o + 3] = u; wake[o + 4] = v; wake[o + 5] = a; wake[o + 6] = f; wakeN++
    }

    /** forget the tracks of boats not seen for a while */
    fun end(time: Float) { if (tracks.size > 40) tracks.entries.removeAll { time - it.value.seen > 5f } }

    /** The water a planing boat throws up: the rooster tail behind the propeller (column 0..1: how big) and the spray
     *  sheets along the bow (bow 0..1). Sprites turned to the camera about the vertical; an 8-frame loop. */
    fun throwUp(id: Int, x: Float, y: Float, heading: Float, halfLen: Float, halfBeam: Float, column: Float, bow: Float, camX: Float, camY: Float, time: Float) {
        val c = cos(heading); val s = sin(heading)
        val frame = ((time * 14f).toInt() + id * 3) and 7
        if (column > 0.03f) {
            val h = 0.5f + column * 3.6f; val w = h * 1.25f
            // the column starts at the propeller and leans back: its base a little astern of the transom
            val bx = x - c * (halfLen + 0.3f); val by = y - s * (halfLen + 0.3f)
            var fx = camX - bx; var fy = camY - by; val fl = max(hypot(fx, fy), 1e-3f); fx /= fl; fy /= fl
            // screen-right on the sprite = astern: whether astern is to the right as seen from the camera
            val astRight = (-c) * (-fy) + (-s) * fx > 0f
            val rx = -fy * w; val ry = fx * w
            // the propeller sits at a third of the sprite's width from its left (u 0.32 in the bake)
            val l = 0.32f
            val ax: Float; val ay: Float; val ex: Float; val ey: Float
            if (astRight) { ax = bx - rx * l; ay = by - ry * l; ex = bx + rx * (1 - l); ey = by + ry * (1 - l) }
            else { ax = bx + rx * l; ay = by + ry * l; ex = bx - rx * (1 - l); ey = by - ry * (1 - l) }
            quad(ax, ay, ex, ey, -0.15f, h, frame, 0, min(1f, column * 1.6f))
        }
        if (bow > 0.05f) {
            val h = 0.3f + bow * 0.9f; val l = 1.4f + bow * 2.2f
            for (sd in intArrayOf(-1, 1)) {
                // from a third of the hull back from the stem, outward and aft
                val ox = x + c * halfLen * 0.4f - s * halfBeam * sd; val oy = y + s * halfLen * 0.4f + c * halfBeam * sd
                val ex = ox - c * l * 0.85f - s * l * 0.5f * sd; val ey = oy - s * l * 0.85f + c * l * 0.5f * sd
                quad(ox, oy, ex, ey, -0.05f, h, (frame + 4 * (sd + 1) / 2) and 7, 1, min(1f, bow * 1.4f))
            }
        }
    }

    private fun quad(ax: Float, ay: Float, bx: Float, by: Float, z0: Float, h: Float, frame: Int, row: Int, alpha: Float) {
        if (sprayN + 6 > SPRAY_V) return
        val u0 = frame / 8f; val u1 = (frame + 1) / 8f
        val vTop = row * 0.5f; val vBot = row * 0.5f + 0.5f
        fun v(x: Float, y: Float, z: Float, u: Float, vv: Float) { val o = sprayN * F; spray[o] = x; spray[o + 1] = y; spray[o + 2] = z; spray[o + 3] = u; spray[o + 4] = vv; spray[o + 5] = alpha; spray[o + 6] = 0f; sprayN++ }
        v(ax, ay, z0, u0, vBot); v(bx, by, z0, u1, vBot); v(bx, by, z0 + h, u1, vTop)
        v(ax, ay, z0, u0, vBot); v(bx, by, z0 + h, u1, vTop); v(ax, ay, z0 + h, u0, vTop)
    }
}
