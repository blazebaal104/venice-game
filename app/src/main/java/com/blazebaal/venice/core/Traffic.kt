// What the boats of the traffic have in common, whoever runs them: which generation of the traffic this version has, how much of it is out at each hour,
// how far one hull is from another. The boats themselves: core/NpcRunner (who runs which), core/NpcHelm (how they steer), core/NpcLook (who they are).
package com.blazebaal.venice.core

import kotlin.math.*

object Traffic {
    /** phones with the same number see the same boats (the room keeps the generations apart). Up to 1: the fixed rounds; from 1001 on boats that live round the players */ const val VERSION = 1003   // 1002: people by the boats' own places (boats/layout.txt)
    fun wrap(a: Float): Float { var d = a; while (d > PI) d -= (2 * PI).toFloat(); while (d < -PI) d += (2 * PI).toFloat(); return d }
    private val ROME = java.util.TimeZone.getTimeZone("Europe/Rome")
    /** the hour in Venice, with its minutes: the same on every phone, wherever it is and whatever its own clock says */
    fun hourOf(ms: Long): Float { val l = ms + ROME.getOffset(ms); return ((l % 86_400_000L) / 3_600_000.0).toFloat() }
    private val RUSH = floatArrayOf(.45f, .45f, .45f, .45f, .45f, .5f, .75f, 1f, 1f, 1f, .87f, .85f, .85f, .85f, .85f, .87f, .95f, 1f, 1f, 1f, .75f, .7f, .65f, .55f)
    /** how much of the city's traffic is out at [h] o'clock: all of it in the morning and evening rush, under half in the night */
    fun busy(h: Float): Float { val i = h.toInt().coerceIn(0, 23); val f = h - i; return RUSH[i] + (RUSH[(i + 1) % 24] - RUSH[i]) * f }
    /** distance between two hulls (centre, heading, half length and beam each), as rounded boxes; below 0 they overlap */
    fun gap(x: Float, y: Float, h: Float, l: Float, b: Float, ox: Float, oy: Float, oh: Float, ol: Float, ob: Float): Float {
        val p = max(0f, l - b); val q = max(0f, ol - ob); val dx = ox - x; val dy = oy - y; val far = hypot(dx, dy) - p - q; if (far > 25f) return far - b - ob
        val ax = -cos(h) * p; val ay = -sin(h) * p; val cx = dx - cos(oh) * q; val cy = dy - sin(oh) * q; val ex = dx + cos(oh) * q; val ey = dy + sin(oh) * q
        fun ps(px: Float, py: Float, sx: Float, sy: Float, tx: Float, ty: Float): Float { val vx = tx - sx; val vy = ty - sy; val l2 = vx * vx + vy * vy; val k = if (l2 < 1e-6f) 0f else (((px - sx) * vx + (py - sy) * vy) / l2).coerceIn(0f, 1f); return hypot(px - sx - vx * k, py - sy - vy * k) }
        fun side(px: Float, py: Float, sx: Float, sy: Float, tx: Float, ty: Float) = (tx - sx) * (py - sy) - (ty - sy) * (px - sx)
        if (side(cx, cy, ax, ay, -ax, -ay) * side(ex, ey, ax, ay, -ax, -ay) < 0f && side(ax, ay, cx, cy, ex, ey) * side(-ax, -ay, cx, cy, ex, ey) < 0f) return -b - ob
        return min(min(ps(ax, ay, cx, cy, ex, ey), ps(-ax, -ay, cx, cy, ex, ey)), min(ps(cx, cy, ax, ay, -ax, -ay), ps(ex, ey, ax, ay, -ax, -ay))) - b - ob
    }
}
