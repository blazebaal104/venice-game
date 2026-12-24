// Going aboard a friend's launch that lies at a police station: from the pontoon's planks to its side, a step over the rail, and your place
// astern. Only where your eyes are and how far you have come: jobs/CrewRun starts it, the renderer looks through it. Pure.
package com.blazebaal.venice.core

import com.blazebaal.venice.core.hypot
import kotlin.math.*

class Gangway private constructor(private val site: Station.Site, private val side: Float, aft: Float) {
    var t = 0f; private set
    private val a = floatArrayOf(site.wx(site.step[0] + aft + side * AWAY, site.step[1] - 0.55f), site.wy(site.step[0] + aft + side * AWAY, site.step[1] - 0.55f)); private val b = floatArrayOf(site.wx(site.step[0] + aft, site.step[1]), site.wy(site.step[0] + aft, site.step[1]))
    private val long = hypot(b[0] - a[0], b[1] - a[1]) / PACE + 0.35f
    val done get() = t >= WAIT + long + OVER; /** you have left the planks */ val over get() = t > WAIT + long
    /** where you look as it begins: at the launch */
    fun face(x: Float, y: Float) = atan2(y - a[1], x - a[0])
    /** the launch went without you */
    fun left(x: Float, y: Float) = !over && hypot(x - site.wx(site.launch[0], site.launch[1]), y - site.wy(site.launch[0], site.launch[1])) > 6f
    fun step(dt: Float) { t += min(dt, 0.1f) }
    /** your eyes now; [to]: where they will be in your place aboard */
    fun eye(to: FloatArray, o: FloatArray) {
        val w = t - WAIT; val k = if (w <= 0f) 0f else { val q = (w / long).coerceIn(0f, 1f); q + (sin(q * 2f * PI.toFloat()) / (2f * PI.toFloat())) * -0.35f }
        val s = if (over) ((t - WAIT - long) / OVER).coerceIn(0f, 1f) else 0f; val e = s * s * (3f - 2f * s); val f = sin(k * long * 1.9f * PI.toFloat()); val going = if (w > 0f && !over) sin(PI.toFloat() * (w / long).coerceIn(0f, 1f)) else 0f
        val x = a[0] + (b[0] - a[0]) * k; val y = a[1] + (b[1] - a[1]) * k; val z = StationLife.D + TALL + 0.014f * f * f * going
        o[0] = x + (to[0] - x) * e; o[1] = y + (to[1] - y) * e; o[2] = z + (to[2] - z) * e + 0.10f * sin(PI.toFloat() * s)
    }
    /** on the planks all the way */
    fun ashore(p: FloatArray) = site.blocks().any { q -> val dx = p[0] - q[0]; val dy = p[1] - q[1]; abs(dx * cos(q[2]) + dy * sin(q[2])) < q[3] - 0.25f && abs(-dx * sin(q[2]) + dy * cos(q[2])) < q[4] - 0.05f }
    companion object {
        const val PACE = 1.25f; const val WAIT = 1.3f; const val OVER = 1.35f; const val TALL = 1.62f; private const val AWAY = 4f; /** aft of the cabin */ const val STERN = 1.95f
        /** a launch lying still in a station's berth, or null: then you are simply aboard */
        fun at(x: Float, y: Float, heading: Float, speed: Float): Gangway? { if (abs(speed) > 0.6f) return null; val s = Station.nearest(x, y); val q = s.world(s.launch); if (hypot(q[0] - x, q[1] - y) > 2.5f) return null; val aft = -STERN * cos(heading - q[2]); return Gangway(s, -1f, aft).takeIf { it.ashore(it.a) && it.ashore(it.b) } ?: Gangway(s, 1f, aft).takeIf { it.ashore(it.a) && it.ashore(it.b) } }
    }
}
