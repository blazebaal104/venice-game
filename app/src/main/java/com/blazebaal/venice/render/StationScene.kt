// The people outside the police stations and the doors they go through (core/StationLife, jobs/StationRun): three officers in the city
// police's uniform, whoever is handed over to them, the door that opens. Only near a station, and only what can be seen.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.StationRun
import com.blazebaal.venice.ui.Settings
import kotlin.math.*

class StationScene(private val ctx: Context) {
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "station-people").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val made = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>(); @Volatile private var gen = 0
    private var people: Array<Actor>? = null; private var him: Actor? = null; private var of: StationLife? = null; private val site = FloatArray(16); private val m = FloatArray(16); private val at = FloatArray(16)
    private val wear = Array(3) { Wear() }; private var cuffs: Mesh? = null; private var frame: Mesh? = null; private var leaf: Mesh? = null; private var near = false
    val on get() = of != null
    fun release() { if (of == null) return; of = null; gen++; made.clear(); people?.forEach { it.release() }; people = null; him?.release(); him = null; wear.forEach { it.drop(true) }; cuffs?.release(); cuffs = null; dropDoor(true); StationRun.swapped = false }
    /** the GL context is gone, and everything in it */
    fun lost() { of = null; gen++; made.clear(); people?.forEach { it.dropContext() }; people = null; him?.dropContext(); him = null; wear.forEach { it.drop(false) }; cuffs = null; dropDoor(false); StationRun.swapped = false }
    private fun dropDoor(gl: Boolean) { if (gl) { frame?.release(); leaf?.release() }; frame = null; leaf = null }

    fun update(dt: Float, camX: Float, camY: Float) {
        made.poll()?.invoke()
        val l = StationRun.life; val d = if (l == null) 9e9f else hypot(l.site.x - camX, l.site.y - camY); near = d < 125f
        if (l == null || d > 210f) { release(); return }
        if (of !== l) { val same = of?.site === l.site; if (!same) release(); of = l; val c = cos(l.site.rot); val s = sin(l.site.rot); site.fill(0f); site[0] = c; site[1] = s; site[4] = -s; site[5] = c; site[10] = 1f; site[12] = l.site.x; site[13] = l.site.y; site[15] = 1f }
        if (!near) return
        val k = people ?: Array(3) { Actor(ctx) }.also { a -> people = a
            val faces = Presets.all.filter { it.metahuman }; val r = java.util.Random(if (l.site.id == "police_hq") 41L else 77L); val u = JobRules.uniforms["polizia"]; val used = HashSet<String>()
            for (q in a) { var f = faces[r.nextInt(faces.size)].id; while (!used.add(f) && used.size < faces.size) f = faces[r.nextInt(faces.size)].id; val b = Look(preset = f); q.want((u?.on(b) ?: b).encode()) } }
        val most = if (Settings.simple) 2 else 3
        for (i in 0 until most) if (l.officers[i].shown) k[i].update(site, l.officers[i].act, dt)
        if (l.busy && StationRun.hisLook.isNotEmpty()) { val h = him ?: Actor(ctx).also { him = it }; h.want(StationRun.hisLook); h.update(site, l.hisAct, dt); if (h.ready && l.hisShown) StationRun.swapped = true }
        else if (him != null && !l.busy) { him?.release(); him = null }
    }
    private fun visibleAt(l: StationLife, x: Float, y: Float, v: (Float, Float, Float) -> Boolean) = v(l.site.wx(x, y), l.site.wy(x, y), 2f)
    private val dirN = FloatArray(3); private val colN = FloatArray(3); private val skyN = FloatArray(3)
    /** [night] 0..1, [k] the picture's scale: after dark the pontoon's lamps light them, from above and the quay's side */
    fun draw(vp: FloatArray, sunDir0: FloatArray, sun0: FloatArray, sky0: FloatArray, cam: FloatArray, night: Float, k0: Float, visible: (Float, Float, Float) -> Boolean) {
        val l = of ?: return; if (!near) return; val k = people ?: return; val q = night.coerceIn(0f, 1f); val c = cos(l.site.rot); val s = sin(l.site.rot); val lx = 0.35f * c + 0.45f * s; val ly = 0.35f * s - 0.45f * c
        dirN[0] = sunDir0[0] * (1f - q) + lx * q; dirN[1] = sunDir0[1] * (1f - q) + ly * q; dirN[2] = sunDir0[2] * (1f - q) + 0.82f * q; val n = sqrt(dirN[0] * dirN[0] + dirN[1] * dirN[1] + dirN[2] * dirN[2]).coerceAtLeast(1e-4f); for (i in 0..2) { dirN[i] /= n; colN[i] = sun0[i] * (1f - 0.7f * q) + LAMP[i] * q * k0; skyN[i] = sky0[i] + LAMP[i] * 0.22f * q * k0 }
        val sunDir = dirN; val sun = colN; val sky = skyN
        for (i in k.indices) { val o = l.officers[i]; if (o.shown && k[i].ready && !(i == 2 && Settings.simple) && visibleAt(l, o.walk.x, o.walk.y, visible)) k[i].draw(vp, false, sunDir, sun, sky, cam, 1f) }
        val h = him; if (h != null && h.ready && l.hisShown) h.draw(vp, false, sunDir, sun, sky, cam, 1f)
    }
    private val LAMP = floatArrayOf(0.62f, 0.50f, 0.33f)
    /** caps, radios, cuffs and the doors, with the generic program [p]; before the people: it dresses them too */
    fun things(p: Program, visible: (Float, Float, Float) -> Boolean) {
        val l = of ?: return; glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f)
        val f = l.leaf; if (visibleAt(l, f[0], f[1], visible)) door(p, l)
        if (!near) return; val k = people ?: return
        for (i in k.indices) { val o = l.officers[i]; k[i].kit = wear[i].fit(k[i].chr, k[i].wears?.build ?: 0f); if (o.shown && k[i].ready && !(i == 2 && Settings.simple) && visibleAt(l, o.walk.x, o.walk.y, visible)) wear[i].draw(p, k[i]) }
        val h = him; if (h != null && h.ready && l.hisShown && StationRun.hisLook.isNotEmpty() && l.tied) {
            val q = cuffs ?: PoliceKit.cuffs().let { MeshIndex.prepare(it); Mesh(it) }.also { cuffs = it }; val a = h.handL; val b = h.handR; val dx = a[0] - b[0]; val dy = a[1] - b[1]; val n = hypot(dx, dy)
            if (n > 0.02f && n < 0.4f) { val u = dx / n; val w = dy / n; m.fill(0f); m[0] = w; m[1] = -u; m[4] = u; m[5] = w; m[10] = 1f; m[12] = (a[0] + b[0]) / 2; m[13] = (a[1] + b[1]) / 2; m[14] = (a[2] + b[2]) / 2 + 0.075f; m[15] = 1f; p.mat4("uModel", m); q.draw() }
        }
    }
    /** the staff door: the headquarters' own (a steel door by the gangway), San Marco's portal; behind it a dark hall, a little light on the floor */
    private fun door(p: Program, l: StationLife) {
        val f = l.leaf; val w = f[3]; val h = f[4]; val hq = l.site.id == "police_hq"
        val fr = frame ?: MeshBuilder(4000).let { b ->
            b.color(0.030f, 0.032f, 0.036f); b.bar(w / 2, -0.02f, h / 2, w / 2, 0.012f, h / 2)
            if (hq) {      // frame, sill, a hood with its lamp, the plate
                b.color(0.55f, 0.57f, 0.60f, 0.4f); b.bar(-0.05f, 0.03f, h / 2, 0.05f, 0.06f, h / 2 + 0.05f); b.bar(w + 0.05f, 0.03f, h / 2, 0.05f, 0.06f, h / 2 + 0.05f); b.bar(w / 2, 0.03f, h + 0.05f, w / 2 + 0.1f, 0.06f, 0.05f); b.color(0.42f, 0.42f, 0.41f); b.bar(w / 2, 0.16f, -0.02f, w / 2 + 0.15f, 0.20f, 0.03f)
                b.color(0.07f, 0.16f, 0.38f, 0.3f); b.bar(w / 2, 0.42f, h + 0.42f, w / 2 + 0.35f, 0.44f, 0.035f); b.color(0.95f, 0.93f, 0.84f); b.bar(w / 2, 0.40f, h + 0.375f, 0.22f, 0.06f, 0.012f)
                b.color(0.05f, 0.14f, 0.40f, 0.3f); b.bar(w + 0.52f, 0.01f, 1.62f, 0.24f, 0.012f, 0.17f); b.color(0.92f, 0.93f, 0.95f); b.bar(w + 0.52f, 0.024f, 1.68f, 0.17f, 0.004f, 0.022f); b.bar(w + 0.52f, 0.024f, 1.60f, 0.13f, 0.004f, 0.014f); b.bar(w + 0.52f, 0.024f, 1.545f, 0.15f, 0.004f, 0.010f)
                b.color(0.10f, 0.11f, 0.12f, 0.5f); b.bar(w + 0.22f, 0.02f, 1.18f, 0.05f, 0.025f, 0.08f)
            }
            val d = b.floats(); MeshIndex.prepare(d); Mesh(d) }.also { frame = it }
        val lf = leaf ?: MeshBuilder(4000).let { b ->
            if (hq) { b.color(0.10f, 0.21f, 0.42f, 0.35f); b.bar(w / 2, 0.02f, h / 2, w / 2 - 0.008f, 0.022f, h / 2 - 0.006f); b.color(0.30f, 0.38f, 0.44f, 0.9f); b.bar(w * 0.5f, 0.045f, h * 0.70f, 0.17f, 0.006f, 0.28f); b.color(0.66f, 0.68f, 0.70f, 0.8f); b.bar(w - 0.12f, 0.085f, 1.02f, 0.012f, 0.012f, 0.16f); b.bar(w - 0.12f, 0.06f, 1.16f, 0.010f, 0.03f, 0.010f); b.bar(w - 0.12f, 0.06f, 0.88f, 0.010f, 0.03f, 0.010f); b.bar(w / 2, 0.045f, 0.13f, w / 2 - 0.05f, 0.004f, 0.11f) }
            else { b.color(0.055f, 0.050f, 0.046f, 0.35f); for (i in 0..1) { val a = w * (0.25f + 0.5f * i); b.bar(a, 0.02f, h / 2, w / 4 - 0.008f, 0.022f, h / 2 - 0.006f); b.color(0.085f, 0.075f, 0.066f, 0.35f); for (z in floatArrayOf(0.22f, 0.53f, 0.83f)) b.bar(a, 0.046f, h * z, w / 4 - 0.12f, 0.006f, h * 0.115f); b.color(0.055f, 0.050f, 0.046f, 0.35f) }; b.color(0.62f, 0.50f, 0.24f, 0.8f); b.bar(w * 0.5f + 0.07f, 0.07f, 1.08f, 0.02f, 0.03f, 0.03f); b.bar(w * 0.5f - 0.07f, 0.07f, 1.08f, 0.02f, 0.03f, 0.03f) }
            val d = b.floats(); MeshIndex.prepare(d); Mesh(d) }.also { leaf = it }
        turn(f[0], f[1], f[2], 0f); p.mat4("uModel", at); fr.draw(); val e = l.door; turn(f[0], f[1] + 0.005f, f[2], 1.62f * e * e * (3f - 2f * e)); p.mat4("uModel", at); lf.draw()
    }
    private fun turn(x: Float, y: Float, z: Float, a: Float) { val s = of!!.site; val r = s.rot + a; val c = cos(r); val n = sin(r); at.fill(0f); at[0] = c; at[1] = n; at[4] = -n; at[5] = c; at[10] = 1f; at[12] = s.wx(x, y); at[13] = s.wy(x, y); at[14] = z; at[15] = 1f }

    /** one officer's cap and radio, fitted to the character on the worker (as render/PoliceScene does for its own) */
    private inner class Wear {
        private var chr: ChrData? = null; private var kit: PoliceKit.Kit? = null; private var cap: Mesh? = null; private var radio: Mesh? = null; private val j = FloatArray(16)
        fun drop(gl: Boolean) { if (gl) { cap?.release(); radio?.release() }; cap = null; radio = null; kit = null; chr = null }
        fun fit(c: ChrData?, build: Float): FloatArray? {
            if (c == null) return null
            if (c !== chr) { drop(true); chr = c; val g = gen; worker.execute { try {
                val rig = BodyRig(Array(c.joints.size) { c.joints[it].name }, IntArray(c.joints.size) { c.joints[it].parent }, FloatArray(c.joints.size * 3) { c.joints[it / 3].rest[12 + it % 3] }); val f = PoliceKit.Fit(rig)
                for (q in c.parts) { f.add(q.kind, q.verts, q.nVerts); if (q.kind == ChrData.TOP || q.kind == ChrData.OUTFIT || q.kind == ChrData.RB_BODY) { val ix = q.idx.duplicate().order(java.nio.ByteOrder.nativeOrder()); f.cover(q.verts, q.nIdx) { if (q.idx32) ix.getInt(it * 4) else ix.getShort(it * 2).toInt() and 0xffff } } }
                val k = f.build(build); if (k != null) { MeshIndex.prepare(k.cap); MeshIndex.prepare(k.radio); made.add { if (g == gen && chr === c) { cap = Mesh(k.cap); radio = Mesh(k.radio); kit = k } } }
            } catch (e: Throwable) { android.util.Log.e("Venice", "station cap", e) } } }
            return kit?.shader
        }
        fun draw(p: Program, a: Actor) { val k = kit ?: return; if (a.jointMatrix(k.head, j)) { p.mat4("uModel", j); cap?.draw() }; if (a.jointMatrix(k.chest, j)) { p.mat4("uModel", j); radio?.draw() } }
    }
}
