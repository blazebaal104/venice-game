// Pre-baked wakes and water columns (assets/water/kelvin.png, spray.png, baked by tools/water/wake_sprites.py):
// instead of simulating the water, each boat lays a textured strip along the path it has just followed - the Kelvin
// pattern (the two 19.5 deg arms, the transverse waves, the churned wash, the slick) stretched over the strip by the
// distance from the stern, so the wake bends when the boat turns - and, in "Semplice", the player's boat throws up a
// water column behind the outboard and spray sheets at the bow, sprites whose size and frame follow the speed and the
// trim. A few hundred vertices a frame in all, one draw for the wakes and one for the spray.
// Vertex: x, y, z, u, v, strength.
package com.blazebaal.venice.render

import kotlin.math.*

class WakeDecals {
    private class Track(var x: Float, var y: Float) {
        val px = FloatArray(N); val py = FloatArray(N); var head = 0; var count = 0; var seen = 0f
    }
    companion object { const val N = 24; const val STEP = 2f; const val F = 6; const val MAX_V = 9000 }
    private val tracks = HashMap<Int, Track>()
    val wake = FloatArray(MAX_V * F); var wakeN = 0; private set
    val spray = FloatArray(600 * F); var sprayN = 0; private set

    fun begin() { wakeN = 0; sprayN = 0 }

    /** a boat's wake: id (stable per boat), stern position, heading, speed m/s, beam m; time for forgetting tracks */
    fun boat(id: Int, x: Float, y: Float, heading: Float, speed: Float, halfLen: Float, beam: Float, time: Float) {
        val sx = x - cos(heading) * halfLen; val sy = y - sin(heading) * halfLen
        val t = tracks.getOrPut(id) { Track(sx, sy).also { it.px[0] = sx; it.py[0] = sy; it.count = 1 } }
        t.seen = time
        val lx = t.px[t.head]; val ly = t.py[t.head]
        if (hypot(sx - lx, sy - ly) > 30f) { t.count = 1; t.px[t.head] = sx; t.py[t.head] = sy }      // teleported / respawned
        if (hypot(sx - lx, sy - ly) > STEP) { t.head = (t.head + 1) % N; t.px[t.head] = sx; t.py[t.head] = sy; t.count = min(N, t.count + 1) }
        val str = ((speed - 0.6f) / 5f).coerceIn(0f, 1f)
        if (str <= 0.01f) return
        // the wake is longer the faster the boat, and as wide as the Kelvin wedge at each distance
        val len = (8f + speed * 4.5f).coerceAtMost(60f)
        val tanK = 0.354f
        fun put(qx: Float, qy: Float, u: Float, v: Float) {
            if (wakeN >= MAX_V) return
            val o = wakeN * F; wake[o] = qx; wake[o + 1] = qy; wake[o + 2] = 0f; wake[o + 3] = u; wake[o + 4] = v; wake[o + 5] = str; wakeN++
        }
        // the path back from the stern: the track's points, newest first, then straight on past its end
        var ax = sx; var ay = sy; var d = 0f
        var dirx = -cos(heading); var diry = -sin(heading)
        var k = 0
        while (d < len - 0.01f) {
            var bx: Float; var by: Float
            if (k < t.count) {
                val i = (t.head - k + N) % N; k++
                bx = t.px[i]; by = t.py[i]
                if (hypot(bx - ax, by - ay) < 0.3f) continue
            } else { bx = ax + dirx * (len - d); by = ay + diry * (len - d) }
            val el = max(hypot(bx - ax, by - ay), 1e-3f)
            dirx = (bx - ax) / el; diry = (by - ay) / el
            val seg = min(el, len - d)
            val nx = -diry; val ny = dirx
            val d1 = d + seg
            val cx = ax + dirx * seg; val cy = ay + diry * seg
            // the half width of the Kelvin wedge at each end (its arms just inside the strip's edges)
            val w0 = (beam * 0.5f + d * tanK) / 0.94f; val w1 = (beam * 0.5f + d1 * tanK) / 0.94f
            val v0 = d / len; val v1 = d1 / len
            put(ax - nx * w0, ay - ny * w0, 0f, v0); put(ax + nx * w0, ay + ny * w0, 1f, v0); put(cx + nx * w1, cy + ny * w1, 1f, v1)
            put(ax - nx * w0, ay - ny * w0, 0f, v0); put(cx + nx * w1, cy + ny * w1, 1f, v1); put(cx - nx * w1, cy - ny * w1, 0f, v1)
            ax = cx; ay = cy; d = d1
        }
    }

    /** forget the tracks of boats not seen for a while */
    fun end(time: Float) { if (tracks.size > 40) tracks.entries.removeAll { time - it.value.seen > 5f } }

    /** the water thrown up by the player's boat (Semplice): rooster tail behind the outboard, spray at the bow.
     *  camera at (cx, cy) for the column to face it; kmh speed; trim01 0 trimmed in .. 1 trimmed out */
    fun playerSpray(x: Float, y: Float, heading: Float, halfLen: Float, halfBeam: Float, kmh: Float, trim01: Float, camX: Float, camY: Float, time: Float) {
        val c = cos(heading); val s = sin(heading)
        // the column: from 35 km/h, taller with speed and with the bow trimmed out (more prop wash thrown up)
        val col = ((kmh - 35f) / 70f).coerceIn(0f, 1f) * (0.5f + 0.7f * trim01)
        if (col > 0.03f) {
            val h = 0.6f + col * 3.2f; val w = h * 1.1f
            val fr = ((col * 3.99f).toInt() + (if (sin(time * 13f) > 0.6f) 1 else 0)).coerceIn(0, 3)
            val flip = if (((time * 9f).toInt() and 1) == 0) 0f else 1f
            val bx = x - c * (halfLen + 0.4f + h * 0.15f); val by = y - s * (halfLen + 0.4f + h * 0.15f)
            // faces the camera, turning about the vertical only
            var fx = camX - bx; var fy = camY - by; val fl = max(hypot(fx, fy), 1e-3f); fx /= fl; fy /= fl
            val rx = -fy * w * 0.5f; val ry = fx * w * 0.5f
            // the plume streams back from the boat: lean its sprite so its curl points astern
            val back = if ((-c) * (-fy) + (-s) * fx > 0f) 1f - flip else flip
            quad(bx - rx, by - ry, bx + rx, by + ry, -0.1f, h, fr, 0, back, col)
        }
        // bow spray: one sheet each side, from 20 km/h, biggest around 50, lower when trimmed out (bow out of the water)
        val bow = (((kmh - 20f) / 30f).coerceIn(0f, 1f) * (1f - ((kmh - 70f) / 40f).coerceIn(0f, 0.6f))) * (1f - 0.5f * trim01)
        if (bow > 0.05f) {
            val fr = (bow * 3.99f).toInt().coerceIn(0, 3)
            val h = 0.35f + bow * 0.9f; val l = 1.2f + bow * 1.8f
            for (sd in intArrayOf(-1, 1)) {
                // from a third of the hull back from the bow, outward and aft
                val ox = x + c * halfLen * 0.35f - s * halfBeam * sd; val oy = y + s * halfLen * 0.35f + c * halfBeam * sd
                val ex = ox - c * l * 0.8f - s * l * 0.6f * sd; val ey = oy - s * l * 0.8f + c * l * 0.6f * sd
                quad(ox, oy, ex, ey, 0f, h, fr, 1, 0f, bow)
            }
        }
    }

    private fun quad(ax: Float, ay: Float, bx: Float, by: Float, z0: Float, h: Float, frame: Int, row: Int, flip: Float, str: Float) {
        if ((sprayN + 6) * F > spray.size) return
        val u0 = (frame + (if (flip > 0.5f) 1f else 0f)) / 4f; val u1 = (frame + (if (flip > 0.5f) 0f else 1f)) / 4f
        val vTop = row * 0.5f; val vBot = row * 0.5f + 0.5f
        fun v(x: Float, y: Float, z: Float, u: Float, vv: Float) { val o = sprayN * F; spray[o] = x; spray[o + 1] = y; spray[o + 2] = z; spray[o + 3] = u; spray[o + 4] = vv; spray[o + 5] = str; sprayN++ }
        v(ax, ay, z0, u0, vBot); v(bx, by, z0, u1, vBot); v(bx, by, z0 + h, u1, vTop)
        v(ax, ay, z0, u0, vBot); v(bx, by, z0 + h, u1, vTop); v(ax, ay, z0 + h, u0, vTop)
    }
}
