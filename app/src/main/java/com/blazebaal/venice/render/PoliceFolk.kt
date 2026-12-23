// The people of the police's big calls (core/PoliceMission): whoever is in the water - treading it, an arm up - hauled over the
// side by the colleague, then sitting on the launch's stern under what it brings home. Drawn with the same people as the rest
// (render/Actor), a few at a time, and only near enough to see.
package com.blazebaal.venice.render

import android.content.Context
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.PoliceRun
import com.blazebaal.venice.ui.Settings
import kotlin.math.*

class PoliceFolk(private val ctx: Context) {
    private class One(ctx: Context) { val body = Actor(ctx); val act = Act(); val l = hand(); val r = hand(); var of: PoliceMission.Swimmer? = null; var shown = false }
    private val folk = ArrayList<One>(); private var mission: PoliceMission? = null; private var time = 0f; private val world = FloatArray(16).also { for (i in 0..3) it[i * 5] = 1f }
    private var month = 0; private var year = 0; private val inv = FloatArray(3)
    fun release() { folk.forEach { it.body.release() }; folk.clear(); mission = null }
    fun lost() { folk.forEach { it.body.dropContext() }; folk.clear(); mission = null }
    /** the seats of the launch's stern (its own metres), in the order they fill */
    private val SEAT = arrayOf(floatArrayOf(-2.95f, 0.50f), floatArrayOf(-2.95f, -0.50f), floatArrayOf(-2.95f, 0f), floatArrayOf(-2.40f, 0.62f), floatArrayOf(-2.40f, -0.62f))
    fun update(me: FloatArray, dt: Float, t: Float, amp: Float) {
        time += dt; val m = PoliceRun.mission
        if (m == null || m.swimmers.isEmpty()) { if (folk.isNotEmpty()) release(); return }
        if (mission !== m) { release(); mission = m; val c = java.util.Calendar.getInstance(); year = c.get(java.util.Calendar.YEAR); month = c.get(java.util.Calendar.MONTH) + 1 }
        val most = if (Settings.simple) 2 else 5; val near = m.swimmers.sortedBy { hypot(it.x - me[12], it.y - me[13]) + (if (it.aboard) -50f else 0f) }.take(most)
        for (f in folk) if (f.of != null && f.of !in near) { f.of = null; f.shown = false }
        for (s in near) {
            val d = hypot(s.x - me[12], s.y - me[13]); if (!s.aboard && d > 95f) { folk.firstOrNull { it.of === s }?.shown = false; continue }
            val f = folk.firstOrNull { it.of === s } ?: folk.firstOrNull { it.of == null }?.also { it.of = s } ?: One(ctx).also { it.of = s; folk.add(it) }
            val r = java.util.Random(s.seed); val age = 19 + r.nextInt(55); f.body.want(Casting.look(r, r.nextFloat() < 0.45f, age, if (age > 66) Casting.Dress.RETIRED else if (r.nextBoolean()) Casting.Dress.TOURIST else Casting.Dress.CASUAL, month, true).encode())
            f.shown = true; val a = f.act; val z = Waves.height(s.x, s.y, t, amp); val w = time + s.n * 1.7f
            if (s.aboard) {
                val q = SEAT[(s.n + (if (com.blazebaal.venice.jobs.StationRun.aboard != null) 1 else 0)) % SEAT.size]; a.clip = null; a.clipLegs = 0f; a.clipBack = 0f; a.body = Act.Body.SIT; a.x = q[0]; a.y = q[1]; a.z = 0.86f; a.seat = 0.48f; a.yaw = 0f; a.stance = 0.24f; a.bend = 0.20f + 0.03f * sin(w * 1.4f); a.twist = 0f; a.side = 0.02f * sin(w * 0.7f); a.lean = 0f; a.lookPitch = 0.30f; a.lookYaw = 0.35f * sin(w * 0.35f)
                // arms round themselves, shivering
                val k = 0.008f * sin(w * 31f); put(f.l, a.x + 0.25f, a.y - 0.13f + k, a.z + 0.36f, 1f, 0f, 0.1f); put(f.r, a.x + 0.22f, a.y + 0.13f - k, a.z + 0.32f, 1f, 0f, 0.1f); a.left = f.l; a.right = f.r
                f.body.update(me, a, dt)
            } else {
                // from the water to the deck in one haul: up along the side, over it
                val u = s.up; val e = u * u * (3f - 2f * u); val lx = (me[0] * (s.x - me[12]) + me[1] * (s.y - me[13])).coerceIn(-3.2f, 1f); val side = if (me[4] * (s.x - me[12]) + me[5] * (s.y - me[13]) >= 0f) 1f else -1f
                for (i in 0..2) inv[i] = me[i] * lx + me[4 + i] * side * 0.7f + me[12 + i]
                a.body = Act.Body.STAND; a.yaw = s.yaw; a.x = s.x + (inv[0] - s.x) * e; a.y = s.y + (inv[1] - s.y) * e; a.z = (z - 1.42f + 0.05f * sin(w * 2.3f)) * (1f - e) + (0.85f + 0.55f * sin(e * PI.toFloat())) * e
                a.stance = 0.34f; a.stride = 0.22f * sin(w * 3.4f) * (1f - e); a.bend = 0.10f * (1f - e); a.lean = 0.10f; a.twist = 0.12f * sin(w * 1.9f); a.side = 0.05f * sin(w * 1.3f); a.lookPitch = -0.12f; a.lookYaw = 0.2f * sin(w * 0.8f)
                val c = cos(a.yaw); val q = sin(a.yaw); val help = u > 0f || sin(w * 0.5f) > -0.1f
                val lh = if (u > 0f) 0.62f else 0.02f + 0.10f * sin(w * 3.4f); putY(f.l, a, c, q, 0.36f, 0.42f - 0.2f * u, 1.36f + lh, u > 0f); a.left = f.l
                val rh = if (help) 0.52f else 0.02f - 0.10f * sin(w * 3.4f); putY(f.r, a, c, q, if (help) 0.16f else 0.36f, -0.30f + (if (help) 0.16f * sin(w * 6.5f) else 0f), 1.36f + rh, help); a.right = f.r
                // a real swimmer treading water (core/Mocap), the arms ours only when one waves or is taken hold of; the hips where the chin clears the water
                val m = Mocap.clip("tread"); if (m != null) { a.clip = m; a.clipT = w; a.clipLegs = 1f - e; a.clipBack = 1f - e; a.clipHead = 0.4f; a.z += 0.10f * (1f - e); a.bend = 0f; a.lean = 0f; if (u <= 0f) { a.left = null; if (!help) a.right = null } }
                f.body.update(world, a, dt)
            }
        }
    }
    private fun put(g: Grip, x: Float, y: Float, z: Float, bx: Float, by: Float, bz: Float) { g.p[0] = x; g.p[1] = y; g.p[2] = z; g.back[0] = bx; g.back[1] = by; g.back[2] = bz; g.axis[0] = 0f; g.axis[1] = 0f; g.axis[2] = 1f }
    /** forward, left, up of somebody turned by (c, q): [high] the palm out, waving; low the palm down, treading */
    private fun putY(g: Grip, a: Act, c: Float, q: Float, f: Float, s: Float, u: Float, high: Boolean) { g.p[0] = a.x + c * f - q * s; g.p[1] = a.y + q * f + c * s; g.p[2] = a.z + u
        val sd = if (s > 0f) -1f else 1f; if (high) { g.back[0] = -c; g.back[1] = -q; g.back[2] = 0f } else { g.back[0] = 0f; g.back[1] = 0f; g.back[2] = 1f }; g.axis[0] = -q * sd; g.axis[1] = c * sd; g.axis[2] = 0f }
    fun draw(vp: FloatArray, sunDir: FloatArray, sun: FloatArray, sky: FloatArray, cam: FloatArray, visible: (Float, Float, Float) -> Boolean) {
        for (f in folk) { val s = f.of ?: continue; if (f.shown && f.body.ready && (s.aboard || visible(s.x, s.y, 2f))) f.body.draw(vp, false, sunDir, sun, sky, cam, 1f) }
    }
    companion object { private fun hand() = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), 0.004f, Grip.Kind.FLAT, slips = false) }
}
