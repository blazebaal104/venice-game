// Going aboard a friend's launch that lies at a police station: from the pontoon's planks to its side, a step over the rail, and your place
// astern. Only where your eyes are and how far you have come: jobs/CrewRun starts it, the renderer looks through it. Pure.
package com.blazebaal.venice.core

import com.blazebaal.venice.core.hypot
import kotlin.math.*

class Gangway private constructor(val site: Station.Site, private val side: Float, aft: Float, private val lies: FloatArray, foot: FloatArray, private val quay: Boolean) {
    var t = 0f; private set
    private val a = floatArrayOf(site.wx(foot[0] + aft + side * AWAY, foot[1] - 0.55f), site.wy(foot[0] + aft + side * AWAY, foot[1] - 0.55f)); private val b = floatArrayOf(site.wx(foot[0] + aft, foot[1]), site.wy(foot[0] + aft, foot[1]))
    private val long = hypot(b[0] - a[0], b[1] - a[1]) / PACE + 0.35f
    val done get() = t >= WAIT + long + OVER; /** you have left the planks */ val over get() = t > WAIT + long
    /** where you look as it begins: at the launch */
    fun face(x: Float, y: Float) = atan2(y - a[1], x - a[0])
    /** the launch went without you */
    fun left(x: Float, y: Float) = moved(x, y) > 0.9f
    /** how far she is from where she lay as it began */ fun moved(x: Float, y: Float): Float { if (from.isNaN()) { from = x; fromY = y }; return hypot(x - from, y - fromY) }
    private var from = Float.NaN; private var fromY = 0f
    /** round whoever stands on the planks: how far to the left of the straight way (m), eased */
    private var off = Float.NaN; private var waited = 0f; private val ux = (b[0] - a[0]) / hypot(b[0] - a[0], b[1] - a[1]); private val uy = (b[1] - a[1]) / hypot(b[0] - a[0], b[1] - a[1])
    private fun k(): Float { val w = t - WAIT; if (w <= 0f) return 0f; val q = (w / long).coerceIn(0f, 1f); return q + (sin(q * 2f * PI.toFloat()) / (2f * PI.toFloat())) * -0.35f }
    private fun put(m: Float, d: Float, o: FloatArray) { val f = 1f - ((m - 0.86f) / 0.14f).coerceIn(0f, 1f); o[0] = a[0] + (b[0] - a[0]) * m - uy * d * f; o[1] = a[1] + (b[1] - a[1]) * m + ux * d * f }
    private val q1 = FloatArray(3)
    private fun room(d: Float, m: Float, l: List<FloatArray>): Float { var r = 9f; for (j in 0..5) { put(min(1f, m + j * 0.09f), d, q1); if (!ashore(q1)) return -1f; for (p in l) r = min(r, hypot(p[0] - q1[0], p[1] - q1[1])) }; return r }
    /** [others]: who is on the pontoon now, x and y in the world */
    fun step(dt0: Float, others: List<FloatArray> = emptyList()) {
        val dt = min(dt0, 0.25f); if (over) { t += dt; return }; val m = k(); var best = 0f; var top = -9f
        for (j in -12..12) { val d = j * 0.15f; val r = room(d, m, others); if (r < 0f) continue; val s = min(r, 0.95f) * 3f - abs(d) * 0.25f - (if (off.isNaN()) 0f else abs(d - off) * 0.15f); if (s > top) { top = s; best = d } }
        off = if (off.isNaN()) best else off + (best - off).coerceIn(-0.9f * dt, 0.9f * dt)
        put(m, off, q1); val x = q1[0]; val y = q1[1]
        // somebody right in the way: a moment's patience, then on
        if (waited < 4f && others.any { val f = (it[0] - x) * ux + (it[1] - y) * uy; f > -0.1f && hypot(it[0] - x, it[1] - y) < 0.7f }) { waited += dt; return }
        t += dt
    }
    /** your eyes now; [to]: where they will be in your place aboard */
    fun eye(to: FloatArray, o: FloatArray) {
        val w = t - WAIT; val k = k()
        val s = if (over) ((t - WAIT - long) / OVER).coerceIn(0f, 1f) else 0f; val e = s * s * (3f - 2f * s); val f = sin(k * long * 1.9f * PI.toFloat()); val going = if (w > 0f && !over) sin(PI.toFloat() * (w / long).coerceIn(0f, 1f)) else 0f
        put(k, if (off.isNaN()) 0f else off, q1); val x = q1[0]; val y = q1[1]; val z = (if (quay) StationLife.Q else StationLife.D) + TALL + 0.014f * f * f * going
        o[0] = x + (to[0] - x) * e; o[1] = y + (to[1] - y) * e; o[2] = z + (to[2] - z) * e + 0.10f * sin(PI.toFloat() * s)
    }
    /** on the planks all the way */
    fun ashore(p: FloatArray) = if (quay) { val dx = p[0] - site.x; val dy = p[1] - site.y; (-dx * sin(site.rot) + dy * cos(site.rot)) in -1.7f..-0.2f } else site.blocks().any { q -> val dx = p[0] - q[0]; val dy = p[1] - q[1]; abs(dx * cos(q[2]) + dy * sin(q[2])) < q[3] - 0.25f && abs(-dx * sin(q[2]) + dy * cos(q[2])) < q[4] - 0.05f }
    companion object {
        const val PACE = 1.25f; const val WAIT = 1.3f; const val OVER = 1.35f; const val TALL = 1.62f; private const val AWAY = 4f; /** aft of the cabin */ const val STERN = 1.95f
        /** a launch lying still in a station's berth, or null: then you are simply aboard */
        fun at(x: Float, y: Float, heading: Float, speed: Float, world: WorldMap? = null): Gangway? {
            if (abs(speed) > 0.2f) return null; val s = Station.nearest(x, y); val l = Station.berths(s, world); val n = l.indices.take(5).firstOrNull { val q = s.world(l[it]); hypot(q[0] - x, q[1] - y) < 2.5f } ?: return null
            val b = l[n]; val aft = -STERN * cos(heading - s.rot - b[2]); val foot = if (n == 0) s.step else floatArrayOf(b[0], -0.4f)
            return listOf(-1f, 1f).map { d -> Gangway(s, d, aft, b, foot, n != 0) }.firstOrNull { it.ashore(it.a) && it.ashore(it.b) } }
    }
}
