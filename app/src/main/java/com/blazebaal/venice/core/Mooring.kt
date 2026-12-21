// Mooring like in real life, for every job that lies alongside a quay or a pontoon (the taxi today, the others as they
// come). A boat is brought in roughly parallel to the edge, slowly, with the side towards it; the helmsman then puts
// the fenders on the edge and the lines on the bollards. Here:
//   judge()   is the approach good enough? Angle to the edge (parallel either way), speed, distance. A good approach
//             moors cleanly, a sloppy one (a bit too fast or too skew) moors with a bump against the fenders, a bad one
//             is refused with a hint ("too fast", "come in parallel"). The boat is never thrown sideways into place.
//   glide()   the assisted last metres: from where the boat is (already nearly parallel) it slides in alongside, the
//             heading turning only the few degrees left, slowing to the fenders; a little idle sway once tied up
//   pushOff() casting off: the lines come off and the boat is pushed out a metre and a bit before the helm is back
// Settings "ormeggio facile" keeps the old forgiving rule (any angle, up to 6 m/s) for whoever prefers it.
// Pure maths: the tests drive it.
package com.blazebaal.venice.core

import kotlin.math.*

object Mooring {
    /** the forgiving old way (Settings): any angle, faster */
    @Volatile var easy = false
    const val GOOD_ANGLE = 30f          // degrees off parallel for a clean mooring
    const val SLOPPY_ANGLE = 50f        // up to this it moors, with a bump
    const val GOOD_SPEED = 3.0f         // m/s (about 6 knots: already a lot alongside)
    const val SLOPPY_SPEED = 4.5f
    const val EASY_SPEED = 6f

    enum class Verdict { CLEAN, SLOPPY, TOO_FAST, BAD_ANGLE }
    /** degrees between the boat's heading and the edge's line (0 parallel, 90 straight at it), either way along */
    fun angleOff(heading: Float, nx: Float, ny: Float): Float {
        val tx = -ny; val ty = nx
        val c = abs(cos(heading) * tx + sin(heading) * ty).coerceIn(0f, 1f)
        return Math.toDegrees(acos(c).toDouble()).toFloat()
    }
    fun judge(heading: Float, speed: Float, nx: Float, ny: Float): Verdict {
        val v = abs(speed)
        if (easy) return if (v > EASY_SPEED) Verdict.TOO_FAST else Verdict.CLEAN
        val a = angleOff(heading, nx, ny)
        if (v > SLOPPY_SPEED) return Verdict.TOO_FAST
        if (a > SLOPPY_ANGLE) return Verdict.BAD_ANGLE
        return if (v > GOOD_SPEED || a > GOOD_ANGLE) Verdict.SLOPPY else Verdict.CLEAN
    }
    fun hint(v: Verdict): String = when (v) {
        Verdict.TOO_FAST -> "Troppo veloce: rallenta per ormeggiare"
        Verdict.BAD_ANGLE -> "Mettiti parallelo alla riva per ormeggiare"
        else -> ""
    }

    /** the assisted last metres: start pose (sx, sy, sh), berth (tx, ty, th), the edge's normal out to the water.
     *  [k] 0..1; out = x, y, heading. The boat slides in from its side, the turn spread over the first two thirds. */
    fun glide(k: Float, sx: Float, sy: Float, sh: Float, tx: Float, ty: Float, th: Float, nx: Float, ny: Float, out: FloatArray) {
        val e = 1f - (1f - k) * (1f - k) * (1f - k)
        // the way in: along the edge first (where the boat already is), sideways only at the end
        val dxs = sx - tx; val dys = sy - ty
        val off = dxs * nx + dys * ny                 // how far out from the berth line the boat is
        val ax = sx - nx * off * 0.35f; val ay = sy - ny * off * 0.35f
        val cx = tx + nx * min(off, 1.6f).coerceAtLeast(0f) * 0.6f + (ax - tx) * 0.25f
        val cy = ty + ny * min(off, 1.6f).coerceAtLeast(0f) * 0.6f + (ay - ty) * 0.25f
        val u = 1f - e
        out[0] = u * u * sx + 2 * u * e * cx + e * e * tx
        out[1] = u * u * sy + 2 * u * e * cy + e * e * ty
        var dh = th - sh; while (dh > PI) dh -= 2 * PI.toFloat(); while (dh < -PI) dh += 2 * PI.toFloat()
        val eh = (k * 1.5f).coerceAtMost(1f).let { 1f - (1f - it) * (1f - it) }
        out[2] = sh + dh * eh
    }
    /** seconds for the glide (a longer way in takes longer, never a snap) */
    fun glideTime(sx: Float, sy: Float, tx: Float, ty: Float, speed: Float) =
        (1.4f + hypot(tx - sx, ty - sy) / max(1.2f, abs(speed) * 0.8f + 1.2f)).coerceIn(1.6f, 5f)

    /** tied up: a slow breathing against the fenders (metres out, radians) */
    fun sway(t: Float): FloatArray = floatArrayOf(0.035f * (0.5f + 0.5f * sin(t * 1.3f)) + 0.012f * sin(t * 2.9f), 0.006f * sin(t * 0.9f + 1f))

    const val PUSH_S = 1.5f
    /** casting off: [k] 0..1 over PUSH_S, the offset out from the berth (m) and the bow turned away (rad) */
    fun pushOff(k: Float): FloatArray { val e = k * k * (3f - 2f * k); return floatArrayOf(1.4f * e, 0.07f * e) }

    /** the two lines: the boat's bow and stern cleats to the nearest bollards / bricole along the edge ([posts]: x, y
     *  of what there is within reach), else rings on the quay's edge itself. Returns x, y, z for bow then stern. */
    fun lines(bowX: Float, bowY: Float, sternX: Float, sternY: Float, edgeX: Float, edgeY: Float, nx: Float, ny: Float, quayZ: Float, posts: List<FloatArray>): FloatArray {
        val tx = -ny; val ty = nx
        fun onEdge(px: Float, py: Float): FloatArray {
            // the point on the edge level with the cleat, a little further along (lines lead forward and aft)
            val along = (px - edgeX) * tx + (py - edgeY) * ty
            return floatArrayOf(edgeX + tx * along, edgeY + ty * along)
        }
        fun pick(px: Float, py: Float, lead: Float): FloatArray {
            val e = onEdge(px, py)
            val want = floatArrayOf(e[0] + tx * lead - nx * 0.4f, e[1] + ty * lead - ny * 0.4f)
            val p = posts.filter { hypot(it[0] - want[0], it[1] - want[1]) < 4.5f }.minByOrNull { hypot(it[0] - want[0], it[1] - want[1]) }
            return if (p != null) floatArrayOf(p[0], p[1], 1.4f) else floatArrayOf(want[0], want[1], quayZ + 0.2f)
        }
        val dirB = sign((bowX - sternX) * tx + (bowY - sternY) * ty).let { if (it == 0f) 1f else it }
        val b = pick(bowX, bowY, 1.6f * dirB); val s = pick(sternX, sternY, -1.6f * dirB)
        return floatArrayOf(b[0], b[1], b[2], s[0], s[1], s[2])
    }
}
