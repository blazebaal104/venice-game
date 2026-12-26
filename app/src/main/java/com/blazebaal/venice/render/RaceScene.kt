// The races' own things on the water: the marks where one signs up, the buoys of the gates, the start and the finish, the arrow over the next gate, the people
// who watch; and everybody's real boat, light enough for a full grid. Models: tools/race/props.py and rivals.mjs, assets/race. Drawn with the world's shader.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.RaceRun
import com.blazebaal.venice.ui.Settings
import kotlin.math.*

class RaceScene(private val ctx: Context) {
    private val made = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>(); private val parts = HashMap<String, Mesh?>(); @Volatile private var gen = 0; private val used = HashMap<String, Float>(); private var clock = 0f
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "race props").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    /** a model, asked for the first time one wants it; null until it is there */
    private fun part(n: String): Mesh? { used[n] = clock; if (n in parts) return parts[n]; parts[n] = null; val g = gen
        worker.execute { try { val d = readMeshFloats(ctx, "race/$n.mesh"); if (d != null) { MeshIndex.prepare(d); made.add { if (g == gen) parts[n] = Mesh(d) } } } catch (e: Throwable) { android.util.Log.e("Venice", "race $n", e) } }; return null }
    private var realAt = 0L; private val m = FloatArray(16); private val up = HashMap<String, Float>(); private var t = 0f; private var amp = 0f; private var night = 0f
    /** the buoy a boat has just gone over leans away and comes back: by gate and side */ private class Push(var x: Float = 0f, var y: Float = 0f, var vx: Float = 0f, var vy: Float = 0f); private val pushed = HashMap<Int, Push>()
    /** anything of ours within sight */ var near = false; private set
    private fun shown(r: RaceRoute) = !r.night || night > 0.3f

    /** once a frame. [boats]: x, y of everybody near, for the buoys they brush */
    fun update(dt: Float, x: Float, y: Float, time: Float, wave: Float, dark: Float, boats: List<FloatArray>) {
        var up4 = 0; while (up4++ < 4) (made.poll() ?: break)(); t = time; amp = wave; night = dark; clock += dt
        // they come up out of the water when a race is called, and go down when it is over
        val n0 = System.nanoTime(); val real = ((n0 - realAt) / 1e9f).coerceIn(0f, 0.5f); realAt = n0        // (by the clock of the race, however slow the phone)
        for (r in RaceRoute.all) { val on = r in RaceWater.courses; val v = up[r.id] ?: 0f; val w = (v + (if (on) real / 3.5f else -real / 5f)).coerceIn(0f, 1f); if (w > 0f) up[r.id] = w else if (v > 0f) { up.remove(r.id); pushed.clear() } }
        near = up.isNotEmpty() || RaceRoute.all.any { shown(it) && hypot(it.mark[0] - x, it.mark[1] - y) < MARK }
        for ((_, p) in pushed) { p.vx += (-p.x * 9f - p.vx * 2.2f) * dt; p.vy += (-p.y * 9f - p.vy * 2.2f) * dt; p.x += p.vx * dt; p.y += p.vy * dt }
        if (up.isNotEmpty()) for (r in RaceWater.courses) for (k in r.gates.indices) { val g = r.gates[k]; if (hypot(g[0] - x, g[1] - y) > 120f || big(r, k)) continue
            for (s in 0..1) { val bx = side(g, s, 0); val by = side(g, s, 1); for (b in boats) { val dx = bx - b[0]; val dy = by - b[1]; val d = hypot(dx, dy); if (d < 2.1f) { val p = pushed.getOrPut(key(r, k, s)) { Push() }; val e = max(0.2f, d); p.vx += dx / e * dt * 40f; p.vy += dy / e * dt * 40f } } } }
        // what has not been wanted for a while is let go (a boat nobody has any more)
        if (used.size > 20) { val old = used.entries.firstOrNull { clock - it.value > 90f && parts[it.key] != null }; if (old != null) { parts.remove(old.key)?.release(); used.remove(old.key) } }
    }
    private fun key(r: RaceRoute, k: Int, s: Int) = r.id.hashCode() * 131 + k * 2 + s
    private fun side(g: FloatArray, s: Int, i: Int): Float { val q = if (s == 0) g[3] else -g[3]; return if (i == 0) g[0] - sin(g[2]) * q else g[1] + cos(g[2]) * q }
    /** the start and the finish have towers, not buoys */ private fun big(r: RaceRoute, k: Int) = k == 0 || !r.loop && k == r.gates.size - 1

    private fun put(x: Float, y: Float, z: Float, h: Float, roll: Float = 0f, pitch: Float = 0f): FloatArray { val c = cos(h); val s = sin(h)
        // small angles: roll about x, pitch about y, then the heading
        m[0] = c; m[1] = s; m[2] = -pitch; m[3] = 0f; m[4] = -s; m[5] = c; m[6] = roll; m[7] = 0f; m[8] = c * pitch + s * roll; m[9] = s * pitch - c * roll; m[10] = 1f; m[11] = 0f; m[12] = x; m[13] = y; m[14] = z; m[15] = 1f; return m }
    private fun one(p: Program, n: String, d: Float, reflection: Boolean, a: FloatArray) { val lo = part(n + "_far"); val q = if (reflection || d > (if (Settings.simple) 28f else 60f)) lo else part(n) ?: lo; p.mat4("uModel", a); q?.draw() }
    private fun begin(p: Program) { glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 1f); p.f("uRecolor", 0f); glUniform1f(p.loc("uDither"), 0f) }
    private fun end(p: Program) { p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f) }

    fun draw(p: Program, reflection: Boolean, cx: Float, cy: Float, visible: (Float, Float, Float) -> Boolean) {
        if (!near || reflection && Settings.simple) return; begin(p)
        val seeMark = if (reflection) 60f else MARK
        for (r in RaceRoute.all) { if (!shown(r)) continue; val q = r.mark; val d = hypot(q[0] - cx, q[1] - cy); if (d > seeMark || !visible(q[0], q[1], 8f)) continue
            val b = sin(t * 0.9f + q[0]) * amp * 0.5f; one(p, if (r.night) "p_npole" else "p_mark", d, reflection, put(q[0], q[1], b, q[2], sin(t * 0.7f) * amp * 0.18f, cos(t * 0.6f) * amp * 0.12f)) }
        val far = if (reflection) 70f else if (Settings.simple) 420f else 800f; val v = RaceRun.view; val mine = v.race?.route
        for (r in RaceRoute.all) { val u = up[r.id] ?: continue; val sink = (1f - u * u * (3f - 2f * u)); val last = r.gates.size - 1
            for (k in 0..last) { val g = r.gates[k]; val d = hypot(g[0] - cx, g[1] - cy); if (d > far + g[3] || !visible(g[0], g[1], g[3] + 6f)) continue
                if (big(r, k)) { val fin = if (r.loop) mine === r && (v.lap >= r.laps && v.step != RaceRun.Step.COUNT) else k == last; line(p, r, g, fin, sink, d, reflection) }
                else for (s in 0..1) { val x = side(g, s, 0); val y = side(g, s, 1); val dd = hypot(x - cx, y - cy); if (dd > far) continue; val e = pushed[key(r, k, s)]; val ex = e?.x ?: 0f; val ey = e?.y ?: 0f
                    val c = cos(g[2]); val n = sin(g[2]); val ph = t * 1.1f + x * 0.7f + y * 0.4f; val px = (ex * c + ey * n).coerceIn(-1.4f, 1.4f); val py = (-ex * n + ey * c).coerceIn(-1.4f, 1.4f)
                    one(p, if (r.night) (if (s == 0) "p_drum_l" else "p_drum_r") else if (s == 0) "p_buoy_l" else "p_buoy_r", dd, reflection, put(x + ex * 0.5f, y + ey * 0.5f, sin(ph) * amp * 0.8f - sink * 2.6f, g[2], sin(ph * 0.8f) * amp * 0.5f - py * 0.35f, cos(ph * 0.7f) * amp * 0.5f + px * 0.35f)) } } }
        // which way now: an arrow over my next gate, and a paler one over the one after (nobody else sees them)
        if (!reflection && (v.step == RaceRun.Step.RACE || v.step == RaceRun.Step.COUNT && v.toGo < 10.5f)) for (i in 0..1) { val g = (if (i == 0) v.gate else v.after) ?: continue; val d = hypot(g[0] - cx, g[1] - cy); if (d > 650f || !visible(g[0], g[1], 12f)) continue
            val k = (1.5f + d / 90f).coerceAtMost(5f) * (if (i == 0) 1f else 0.62f); val a = put(g[0], g[1], (if (i == 0) 7.6f else 7.2f) + k * 0.4f + 0.25f * sin(t * 3f), g[2])
            // raised at the front, so that from the water one sees its face: ahead is up
            val co = cos(g[2]); val si = sin(g[2]); a[0] = co * 0.5f; a[1] = si * 0.5f; a[2] = 0.866f; a[4] = -si; a[5] = co; a[6] = 0f; a[8] = -co * 0.866f; a[9] = -si * 0.866f; a[10] = 0.5f; for (j in 0..10) if (j % 4 != 3) a[j] *= k; if (i == 1) glUniform1f(p.loc("uDither"), 0.5f); part(if (d > 200f) "p_arrow_far" else "p_arrow").let { q -> p.mat4("uModel", a); q?.draw() }; glUniform1f(p.loc("uDither"), 0f) }
        end(p)
    }
    /** two towers and what hangs between them */
    private fun line(p: Program, r: RaceRoute, g: FloatArray, fin: Boolean, sink: Float, d: Float, reflection: Boolean) {
        val z = -sink * 9.5f; val c = cos(g[2]); val s = sin(g[2]); val w = g[3]; val b = sin(t * 0.8f + g[0]) * amp * 0.3f
        for (i in 0..1) one(p, if (r.night) (if (fin) "p_npole_end" else "p_npole") else (if (fin) "p_end_" else "p_tower_") + (if (i == 0) "l" else "r"), d - w, reflection, put(side(g, i, 0), side(g, i, 1), z + b, g[2]))
        // the beam, one metre at a time drawn as one long piece (it is a lattice: stretched up to a little it still looks right)
        val n = max(1, round(2f * w / 6f).toInt()); val l = 2f * w / n
        if (w < 34f) { val q = part(if (r.night) "p_nspan" else "p_span") ; val lo = part(if (r.night) "p_nspan_far" else "p_span_far"); val fine = d - w < 45f && !reflection && !Settings.simple; val cnt = if (fine) max(1, round(2f * w).toInt()) else n; val ll = 2f * w / cnt
            for (i in 0 until cnt) { val y = -w + ll * (i + 0.5f); val a = put(g[0] - s * y, g[1] + c * y, z + b, g[2]); a[4] *= ll; a[5] *= ll; p.mat4("uModel", a); (if (fine) q ?: lo else lo)?.draw() } }
        val sign = if (r.night) (if (fin) "p_nend" else "p_nstart") else if (fin) "p_end" else "p_start"; val many = max(1, min(3, (2f * w / 14f).toInt()))
        if (w < 34f) for (i in 0 until many) { val y = if (many == 1) 0f else -w + 2f * w * (i + 0.5f) / many; one(p, sign, d - w, reflection, put(g[0] - s * y, g[1] + c * y, z + b, g[2], 0f, sin(t * 1.3f + i) * 0.012f)) }
    }

    /** another player's boat [id] at [a] (hull middle at x 0, metres). [see]: 1 all of it, below that only so many of its pixels (somebody one goes through). False: not loaded yet */
    fun boat(p: Program, id: String, a: FloatArray, d: Float, reflection: Boolean, see: Float): Boolean {
        val lo = part(id + "_far"); val hi = if (reflection || d > (if (Settings.simple) 16f else 38f)) lo else part(id) ?: lo; val q = hi ?: return false
        p.mat4("uModel", a); glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 1f); p.f("uRecolor", 0f); if (see < 1f) glUniform1f(p.loc("uDither"), see); q.draw(); if (see < 1f) glUniform1f(p.loc("uDither"), 0f); p.f("uPaintOn", 0f); return true
    }
    fun lost() { gen++; made.clear(); parts.clear(); used.clear() }
    companion object { private const val MARK = 650f
        /** length, beam and what is solid of each boat, m (assets/race/<id>.mesh) */ private val SIZE = mapOf("starter" to floatArrayOf(6.34f, 1.84f), "topetta" to floatArrayOf(6.28f, 1.81f), "cofano" to floatArrayOf(6.07f, 2.2f), "topa" to floatArrayOf(7.77f, 2.13f), "montauk" to floatArrayOf(6.08f, 2.16f), "selemar" to floatArrayOf(6.69f, 2.34f), "barchino" to floatArrayOf(6.07f, 1.78f), "adriatic" to floatArrayOf(6.93f, 2.2f), "shadow" to floatArrayOf(6.82f, 2.29f), "asmarine" to floatArrayOf(7.16f, 2.25f), "keylargo" to floatArrayOf(9.97f, 2.65f), "albatro" to floatArrayOf(9.82f, 2.25f))
        /** where its helm is: the hull's middle, the transom, its height, the engine's size (render/DealerScene.HullModel) */ private val HELM = mapOf("topetta" to floatArrayOf(0.123f, -2.760f, 0.540f, 0.620f), "cofano" to floatArrayOf(-0.024f, -2.706f, 0.660f, 0.847f), "topa" to floatArrayOf(0.139f, -3.455f, 0.760f, 0.703f), "montauk" to floatArrayOf(0.038f, -2.590f, 0.700f, 1.000f), "selemar" to floatArrayOf(0.032f, -2.901f, 0.670f, 1.000f), "barchino" to floatArrayOf(0.125f, -2.500f, 0.565f, 1.000f), "adriatic" to floatArrayOf(0.065f, -2.951f, 0.710f, 1.093f), "shadow" to floatArrayOf(-0.005f, -2.941f, 0.642f, 1.150f), "asmarine" to floatArrayOf(-0.200f, -3.330f, 0.350f, 1.093f), "keylargo" to floatArrayOf(0.138f, -4.334f, 0.300f, 1.250f), "albatro" to floatArrayOf(0.185f, -4.210f, 0.700f, 1.250f))
        fun helm(id: String): Helms.Helm? = HELM[id]?.let { Helms.forBoat(id, it[0], it[1], it[2], it[3]) }
        fun known(id: String) = id in SIZE
        fun halfLen(id: String) = SIZE[id]?.let { it[0] * 0.45f } ?: Boat.HALF_LEN; fun halfBeam(id: String) = SIZE[id]?.let { it[1] * 0.46f } ?: Boat.HALF_BEAM }
}
