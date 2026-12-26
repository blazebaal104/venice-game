// The gondola ferry in the world: the landing stages at the city's five real crossings (always there, core/FerryStops), and
// on a shift the gondola da parada with her oar in the forcola and whatever her upgrades have put on her, the player rowing
// (render/Actor), the passengers, the ghost line to the other bank. Models: tools/blender/jobs/ferry_*.py. The stages' and
// the boat's wood is one sheet of strips (assets/jobs/ferry/wood), the signs another.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.*

class FerryScene(private val ctx: Context, private val atlas: (String) -> Int) {
    companion object {
        private const val DIR = "jobs/ferry/"
        private val STAGE = arrayOf("stage_0", "stage_1", "stage_2", "stage_3"); private val HULL = arrayOf("hull_0", "hull_1", "hull_2", "hull_3")
        private const val LINE_VS = """#version 300 es
layout(location=0) in vec2 aP;
uniform mat4 uVP; uniform vec4 uAB; uniform vec4 uCW;
out float vU; out float vV; out float vL;
void main() {
    // a curve from A by way of C to B, lying on the water; aP.x along it, aP.y across
    vec2 a = uAB.xy, b = uAB.zw, c = uCW.xy; float t = aP.x;
    vec2 p = mix(mix(a, c, t), mix(c, b, t), t); vec2 d = normalize(mix(c - a, b - c, t) + vec2(1e-4, 0.0));
    float l = length(c - a) + length(b - c); vL = l; vU = t * l; vV = aP.y;
    gl_Position = uVP * vec4(p + vec2(-d.y, d.x) * aP.y * uCW.z, uCW.w, 1.0);
}
"""
        private const val LINE_FS = """#version 300 es
precision mediump float;
in float vU; in float vV; in float vL; uniform vec4 uCol; uniform float uT;
out vec4 o;
void main() {
    // chevrons that run the way to go
    float s = fract((vU + abs(vV) * 0.35) / 1.5 - uT * 0.55);
    float a = smoothstep(0.0, 0.10, s) * smoothstep(0.62, 0.50, s) * (1.0 - smoothstep(0.72, 1.0, abs(vV)));
    a *= smoothstep(0.0, 2.0, vU) * smoothstep(0.0, 1.5, vL - vU);
    o = vec4(uCol.rgb, uCol.a * a);
}
"""
    }
    // ---- the meshes: read on a worker, one uploaded a frame
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "ferry").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 2 } }
    private val read = ConcurrentHashMap<String, FloatArray>(); private val asked = HashSet<String>(); private val meshes = HashMap<String, Mesh>(); private var upAt = 0L
    private val none = FloatArray(0)
    private fun mesh(n: String): Mesh? {
        meshes[n]?.let { return it }
        if (asked.add(n)) worker.execute { read[n] = (readMeshFloats(ctx, "$DIR$n.mesh") ?: none).also { MeshIndex.prepare(it) } }
        val d = read[n] ?: return null; val now = System.nanoTime(); if (d.isEmpty() || now - upAt < 4_000_000L) return null
        upAt = now; read[n] = none; return Mesh(d).also { meshes[n] = it }
    }
    private var wood = 0; private var signs = 0
    /** the two pictures, read on the worker and put on the GPU one a frame: true when both are there */
    private var sheets: java.util.concurrent.Future<Array<Sheet?>>? = null
    private fun pictures(): Boolean {
        if (wood != 0 && signs != 0) return true
        val f = sheets ?: worker.submit<Array<Sheet?>> { Array(2) { i -> try { Sheet.read(ctx, DIR + (if (i == 0) "wood.jpg" else "signs.jpg")) } catch (e: Exception) { null } } }.also { sheets = it }
        if (!f.isDone) return false
        val s = f.get(); if (wood == 0) { wood = s[0]?.upload() ?: atlas(DIR + "wood.jpg"); return false }; signs = s[1]?.upload() ?: atlas(DIR + "signs.jpg"); sheets = null; return true
    }
    private fun bindWood() { glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, wood) }
    private var broken = false
    private fun fault(where: String, e: Throwable) { android.util.Log.e("Venice", "ferry $where", e); broken = true }

    // ---- the stages
    private class Stage(val s: FerryStops.Stop, i: Int) {
        val m = FloatArray(16).also { place(it, s.x, s.y, s.rot) }; val slot = i
        private fun place(o: FloatArray, x: Float, y: Float, r: Float) { val c = cos(r); val n = sin(r); o[0] = c; o[1] = n; o[4] = -n; o[5] = c; o[10] = 1f; o[12] = x; o[13] = y; o[15] = 1f }
    }
    private val stages = FerryStops.stops.mapIndexed { i, s -> Stage(s, i) }
    private val faces = arrayOfNulls<Mesh>(stages.size)
    /** the painted faces: the name both sides of the board over the steps, the fares on theirs by the way in */
    private fun face(i: Int): Mesh = faces[i] ?: run {
        val u0 = (i % 2) * 0.5f + 0.004f; val u1 = u0 + 0.492f; val v0 = (i / 2) * 150f / 1024f + 0.003f; val v1 = v0 + 144f / 1024f; val o = ArrayList<Float>()
        fun quad(x: Float, y0: Float, y1: Float, z0: Float, z1: Float, nx: Float, ua: Float, ub: Float, va: Float, vb: Float) {
            fun v(y: Float, z: Float, u: Float, w: Float) { o.add(x); o.add(y); o.add(z); o.add(nx); o.add(0f); o.add(0f); o.add(u); o.add(w); o.add(200f); o.add(1f); o.add(1f); o.add(1f) }
            v(y0, z0, ua, vb); v(y1, z0, ub, vb); v(y1, z1, ub, va); v(y0, z0, ua, vb); v(y1, z1, ub, va); v(y0, z1, ua, va) }
        val sx = FerryStops.STEP_U1 + 0.62f; val z = FerryStops.DECK_Z + 2.27f
        quad(sx + 0.022f, -0.93f, 0.93f, z - 0.265f, z + 0.265f, 1f, u0, u1, v0, v1); quad(sx - 0.022f, 0.93f, -0.93f, z - 0.265f, z + 0.265f, -1f, u0, u1, v0, v1)
        quad(0.171f, 1.54f, 0.84f, FerryStops.DECK_Z + 1.62f - 0.19f, FerryStops.DECK_Z + 1.62f + 0.19f, -1f, 0.004f, 0.496f, 752f / 1024f, 1022f / 1024f)
        Mesh(o.toFloatArray()).also { faces[i] = it }
    }
    /** in the opaque pass, main view and mirror; [p] the generic program, set up */
    fun drawStages(p: Program, cx: Float, cy: Float, reflection: Boolean, simple: Boolean, visible: (Float, Float, Float) -> Boolean) {
        if (broken) return
        try {
            val most = if (reflection) 70f else if (simple) 220f else 380f; var bound = false
            for (st in stages) {
                val d = hypot(st.s.x - cx, st.s.y - cy); if (d > most || !visible(st.s.wx(5f, 1f), st.s.wy(5f, 1f), 9f)) continue
                val k = if (simple) 0.6f else 1f; val lod = if (reflection) 2 else if (d < 26f * k) 0 else if (d < 75f * k) 1 else if (d < 160f * k) 2 else 3
                val m = mesh(STAGE[lod]) ?: meshes[STAGE[3]] ?: meshes[STAGE[2]] ?: continue
                if (!bound) { if (!pictures()) return; bindWood(); p.i("uAtlas", 6); bound = true }
                p.mat4("uModel", st.m); m.draw()
                if (d < 150f) { glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, signs); face(st.slot).draw(); glBindTexture(GL_TEXTURE_2D, wood) }
            }
        } catch (e: Throwable) { fault("stages", e) }
    }

    // ---- the gondola
    private val hull = FloatArray(16); private val berth = FloatArray(16); private val part = FloatArray(16); private val tmp = FloatArray(16)
    private var z = 0f; private var pitch = 0f; private var roll = 0f; private var ridden = false
    val shadowModel get() = hull
    /** the player as the ferryman, and the passengers: one actor each, made once a shift */
    private var man: Actor? = null; private val act get() = run?.rower?.act
    private var crowd: Array<Actor>? = null; private var looks: List<String> = emptyList()
    private var run: Traghetto? = null
    val eye: FloatArray? get() = man?.takeIf { it.ready }?.eye
    private var fineN = 0

    private fun rigid(o: FloatArray, x: Float, y: Float, z: Float, h: Float, p: Float, r: Float) {
        val cy = cos(h); val sy = sin(h); val cp = cos(p); val sp = -sin(p); val cr = cos(r); val sr = sin(r)
        o[0] = cy * cp; o[1] = sy * cp; o[2] = -sp; o[3] = 0f; o[4] = cy * sp * sr - sy * cr; o[5] = sy * sp * sr + cy * cr; o[6] = cp * sr; o[7] = 0f
        o[8] = cy * sp * cr + sy * sr; o[9] = sy * sp * cr - cy * sr; o[10] = cp * cr; o[11] = 0f; o[12] = x; o[13] = y; o[14] = z; o[15] = 1f
    }
    /** once a frame on a shift ([t] null: none): places her on the water and moves everybody. [code] the player's look in uniform */
    fun update(t: Traghetto?, x: Float, y: Float, h: Float, time: Float, amp: Float, code: String, avoid: String, simple: Boolean, dt: Float) {
        if (t == null) { if (run != null) { run = null; crowd?.forEach { it.release() }; crowd = null; man?.release(); man = null; ridden = false }; return }
        if (broken) return
        try {
            if (t !== run) { run = t; fineN = if (simple) 1 else 4; crowd?.forEach { it.release() }; looks = FerryPeople.Looks.of(t.people.cap, fineN, avoid, java.util.Random(System.nanoTime())); crowd = Array(t.people.cap) { Actor(ctx) }; ridden = false }
            // she is long and low: she rides the average of the water under her, slowly
            val c = cos(h); val s = sin(h); fun w(lx: Float, ly: Float): Float { val px = x + lx * c - ly * s; val py = y + lx * s + ly * c; return Waves.height(px, py, time, amp) + WakeWaves.sample(px, py) }
            val f = w(3.2f, 0f); val a = w(-3.2f, 0f); val m = w(0f, 0f); val pt = w(0f, 0.8f); val sb = w(0f, -0.8f); val k = if (ridden) 1f - exp(-dt * 3.2f) else 1f; ridden = true
            z += ((f + a + m) / 3f * 0.75f - 0.05f * t.rowing.load - z) * k; pitch += ((f - a) / 6.4f * 0.6f + 0.006f * t.rowing.v * (if (t.rowing.pushing) 1f else 0f) - pitch) * k; roll += (((pt - sb) / 1.6f).coerceIn(-0.12f, 0.12f) * 0.45f - roll) * k
            // she lies a touch over to starboard, where the oar is
            rigid(hull, x, y, z, h, pitch, roll + t.rowing.tilt - 0.018f)
            val at = t.here; rigid(berth, at.berthX, at.berthY, 0f, at.berthH, 0f, 0f)
            val me = man ?: Actor(ctx).also { man = it }
            if (code.isNotEmpty()) me.want(code); me.update(if (t.rower.ashore) berth else hull, t.rower.act, dt)
            val cr = crowd ?: return
            for (p in t.people.people) { val q = cr[p.id]; q.want(looks[p.id])
                // off stage they are posed once, so that they are ready to walk on
                if (p.doing == FerryPeople.Doing.AWAY) { if (!q.ready) q.update(berth, p.act, dt); p.ready = q.ready; continue }
                if (p.aboard) q.update(hull, p.act, dt) else { val st = p.stop ?: at; rigid(tmp, st.berthX, st.berthY, 0f, st.berthH, 0f, 0f); q.update(tmp, p.act, dt) }
                p.ready = q.ready }
        } catch (e: Throwable) { fault("update", e) }
    }

    // what the ladders change (JobBook.TRAGHETTO): magenta, cyan and yellow in the hull are these three paints
    private val paint = FloatArray(24)
    private fun paints(p: Program, t: Traghetto) {
        fun set(i: Int, c: Float, r: Float, g: Float, b: Float) { paint[i * 4] = c; paint[i * 4 + 1] = r; paint[i * 4 + 2] = g; paint[i * 4 + 3] = b }
        val b = t.boatLevel; val hl = t.hullLevel
        if (hl >= 5 || b >= 3) set(0, -1.97f, 0.008f, 0.008f, 0.010f) else set(0, -1.62f, 0.028f, 0.027f, 0.027f)
        when { hl >= 5 -> set(1, -1.7f, 0.20f, 0.03f, 0.025f); hl >= 2 -> set(1, -1.75f, 0.010f, 0.009f, 0.008f); else -> set(1, -1.15f, 0.075f, 0.07f, 0.06f) }
        if (b >= 2) set(2, -1.96f, 0.74f, 0.75f, 0.77f) else set(2, -1.5f, 0.23f, 0.225f, 0.22f)
        glUniform4fv(p.loc("uPaint"), 6, paint, 0); p.f("uPaintOn", 1f)
    }
    /** in the opaque pass: the boat, her fittings and the oar */
    fun drawBoat(p: Program, cx: Float, cy: Float, reflection: Boolean, simple: Boolean) {
        val t = run ?: return; if (broken || !ridden) return
        try {
            val d = hypot(hull[12] - cx, hull[13] - cy); val lod = if (reflection) 2 else if (d < (if (simple) 14f else 30f)) 0 else if (d < 70f) 1 else if (d < 160f) 2 else 3
            val m = mesh(HULL[lod]) ?: meshes[HULL[0]] ?: meshes[HULL[2]] ?: return
            if (!pictures()) return; bindWood(); p.i("uAtlas", 6); p.mat4("uModel", hull); paints(p, t); m.draw(); p.f("uPaintOn", 0f)
            if (!reflection && d < 80f) {
                if (t.boatLevel >= 1) mesh("kit_cushions")?.draw(); if (t.boatLevel >= 4) mesh("kit_brass")?.draw(); if (t.boatLevel >= 5) mesh("kit_gilt")?.draw()
                if (t.hullLevel >= 1) mesh("kit_fenders")?.draw(); if (t.hullLevel >= 3) mesh("kit_oak")?.draw(); if (t.hullLevel >= 4) mesh("kit_elm")?.draw()
            }
            if (reflection || d > 160f) return
            val near = d < 45f; val pv = FerryRower.PIVOT
            Mat4.mul(hull, translate(pv[0], pv[1], pv[2]), part); p.mat4("uModel", part); mesh(if (!near) "forcola_b_far" else if (t.oarLevel >= 4) "forcola_c" else if (t.oarLevel >= 2) "forcola_b" else "forcola_a")?.draw()
            // the oar: from the end he holds along its line; its flat blade stands upright to the water
            val o = t.rower.oarP; val v = t.rower.oarD; var sx = -v[1]; var sy = v[0]; val sl = max(1e-4f, hypot(sx, sy)); sx /= sl; sy /= sl
            // up x: the blade's face turns flat while it comes back through the air
            val ux = -v[2] * sy; val uy = v[2] * sx; val uz = v[0] * sy - v[1] * sx; val feather = (1f - t.rowing.depth) * 0.9f * min(1f, t.rower.set); val cf = cos(feather); val sf = sin(feather)
            tmp.fill(0f); tmp[0] = v[0]; tmp[1] = v[1]; tmp[2] = v[2]; tmp[4] = sx * sf + ux * cf; tmp[5] = sy * sf + uy * cf; tmp[6] = uz * cf
            tmp[8] = v[1] * tmp[6] - v[2] * tmp[5]; tmp[9] = v[2] * tmp[4] - v[0] * tmp[6]; tmp[10] = v[0] * tmp[5] - v[1] * tmp[4]; tmp[12] = o[0]; tmp[13] = o[1]; tmp[14] = o[2]; tmp[15] = 1f
            Mat4.mul(hull, tmp, part); p.mat4("uModel", part); mesh(if (!near) "oar_b_far" else if (t.oarLevel >= 5) "oar_c" else if (t.oarLevel >= 3) "oar_d" else if (t.oarLevel >= 1) "oar_b" else "oar_a")?.draw()
        } catch (e: Throwable) { fault("boat", e) }
    }
    private val tr = FloatArray(16)
    private fun translate(x: Float, y: Float, z: Float): FloatArray { tr.fill(0f); tr[0] = 1f; tr[5] = 1f; tr[10] = 1f; tr[15] = 1f; tr[12] = x; tr[13] = y; tr[14] = z; return tr }
    /** her shape into the boats' shadow map */
    fun shadow(p: Program): Boolean { val m = meshes[HULL[1]] ?: mesh(HULL[1]) ?: meshes[HULL[0]] ?: return false; if (!ridden) return false; p.mat4("uModel", hull); m.draw(); return true }

    /** where the blade's end is (world), for its splashes */
    fun bladeTip(o: FloatArray) { val t = run ?: return; val a = t.rower.oarP; val v = t.rower.oarD; val x = a[0] + v[0] * 4.0f; val y = a[1] + v[1] * 4.0f; val q = a[2] + v[2] * 4.0f
        for (i in 0..2) o[i] = hull[i] * x + hull[4 + i] * y + hull[8 + i] * q + hull[12 + i] }

    fun drawPeople(vp: FloatArray, inHead: Boolean, sunDir: FloatArray, sun: FloatArray, sky: FloatArray, cam: FloatArray, visible: (Float, Float, Float) -> Boolean) {
        val t = run ?: return; if (broken) return
        try {
            man?.let { if (it.ready) it.draw(vp, inHead, sunDir, sun, sky, cam, 1f) }
            val cr = crowd ?: return
            for (p in t.people.people) { if (!p.shown) continue; val st = p.stop
                val a = p.act; val m = if (p.aboard || st == null) hull else { rigid(tmp, st.berthX, st.berthY, 0f, st.berthH, 0f, 0f); tmp }; val x = m[0] * a.x + m[4] * a.y + m[12]; val y = m[1] * a.x + m[5] * a.y + m[13]
                if (hypot(x - cam[0], y - cam[1]) > 170f || !visible(x, y, 1.3f)) continue
                cr[p.id].draw(vp, false, sunDir, sun, sky, cam, 1f) }
        } catch (e: Throwable) { fault("people", e) }
    }

    // ---- the water stays out of her: a lid over the well, into the depth buffer only
    private var lid: Mesh? = null
    fun drawLid(p: Program) { if (run == null || broken || !ridden) return
        val l = lid ?: run { val o = ArrayList<Float>(); val xs = floatArrayOf(-2.7f, -1.8f, -0.6f, 0.6f, 1.8f, 2.9f); val hw = floatArrayOf(0.52f, 0.63f, 0.71f, 0.71f, 0.64f, 0.50f); val zl = 0.47f
            fun v(i: Int, s: Int) { o.add(xs[i]); o.add(0.10f + s * hw[i]); o.add(zl); o.add(0f); o.add(0f); o.add(1f); for (k in 0 until 6) o.add(if (k == 2) -1.1f else 0f) }
            for (i in 0 until xs.size - 1) { v(i, -1); v(i + 1, -1); v(i + 1, 1); v(i, -1); v(i + 1, 1); v(i, 1) }; Mesh(o.toFloatArray()).also { lid = it } }
        glColorMask(false, false, false, false); p.mat4("uModel", hull); l.draw(); glColorMask(true, true, true, true) }

    // ---- the ghost line: from the bow, round into the berth on the other side; and which way the bow itself is swinging
    private var line: Program? = null; private var strip: Mesh? = null
    fun drawLine(vp: FloatArray, time: Float) {
        val t = run ?: return; if (broken || t.phase != Traghetto.Phase.ROW) return
        try {
            val p = line ?: Program(LINE_VS, LINE_FS, "ferryline").also { line = it }
            val g = strip ?: run { val n = 40; val a = FloatArray(n * 6 * 2); var o = 0; fun v(i: Int, s: Float) { a[o++] = i / n.toFloat(); a[o++] = s }; for (i in 0 until n) { v(i, -1f); v(i + 1, -1f); v(i + 1, 1f); v(i, -1f); v(i + 1, 1f); v(i, 1f) }; Mesh(a, 2, intArrayOf(2)).also { strip = it } }
            val c = hull[0]; val s = hull[1]; val bx = hull[12] + c * 5.9f; val by = hull[13] + s * 5.9f; val to = t.there
            glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false); glDisable(GL_CULL_FACE)
            p.use(); p.mat4("uVP", vp); p.f("uT", time)
            // the way to go: ends in the mouth of the berth, coming in the way she has to lie
            glUniform4f(p.loc("uAB"), bx, by, to.wx(11.6f, FerryStops.BERTH_W), to.wy(11.6f, FerryStops.BERTH_W)); glUniform4f(p.loc("uCW"), to.wx(19f, FerryStops.BERTH_W), to.wy(19f, FerryStops.BERTH_W), 0.42f, 0.26f)
            glUniform4f(p.loc("uCol"), 1.0f, 0.90f, 0.62f, 0.62f); g.draw()
            // her own heading: a short arrow that bends with the turn
            val y = t.rowing.yaw * 2.6f; val h1 = atan2(s, c) + y * 0.5f; val h2 = h1 + y * 0.6f; val mx = bx + cos(h1) * 3f; val my = by + sin(h1) * 3f
            glUniform4f(p.loc("uAB"), bx, by, mx + cos(h2) * 3f, my + sin(h2) * 3f); glUniform4f(p.loc("uCW"), mx, my, 0.24f, 0.30f); glUniform4f(p.loc("uCol"), 0.55f, 0.95f, 1.0f, 0.8f); g.draw()
            glDepthMask(true); glDisable(GL_BLEND)
        } catch (e: Throwable) { fault("line", e) }
    }

    /** the GL context went, and everything in it */
    fun lost() { meshes.clear(); asked.clear(); read.clear(); for (i in faces.indices) faces[i] = null; wood = 0; signs = 0; sheets = null; lid = null; line = null; strip = null; man?.dropContext(); man = null; crowd?.forEach { it.dropContext() }; crowd = null; run = null; ridden = false; broken = false }
}
