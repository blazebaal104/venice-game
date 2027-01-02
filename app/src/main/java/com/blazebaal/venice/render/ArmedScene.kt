// What a gunfight on the water looks like (jobs/ArmedRun, core/Armed): the pistol in your hand and in theirs, flashes, streaks, sparks,
// splinters, the cases, the holes that stay where the rounds went in. The people are PoliceScene's.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.ArmedRun
import kotlin.math.*

class ArmedScene(private val ctx: Context) {
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "armed-models").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val made = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>(); private val parts = HashMap<String, Mesh>(); private var asked = false; @Volatile private var gen = 0; @Volatile private var myHull: FloatArray? = null
    private val r = java.util.Random(4); private var time = 0f
    private fun load() { if (asked) return; asked = true; for (n in listOf("pistol", "pistol_slide", "pistol_mag", "pistol_case")) part(n) }
    private val sought = HashSet<String>()
    /** the piece of that name, once it is read: jobs/gun/<name>.mesh, or as long as there is no such file the stand-in of the same name (core/Guns). null: not yet, or there is none */
    fun part(n: String): Mesh? { parts[n]?.let { return it }; if (!sought.add(n)) return null; val g = gen; worker.execute { try { val d = readMeshFloats(ctx, "jobs/gun/$n.mesh") ?: Guns.stand(n); if (d != null) { MeshIndex.prepare(d); made.add { if (g == gen) parts[n] = Mesh(d) } } } catch (e: Throwable) { android.util.Log.e("Venice", "gun $n", e) } }; return null }
    fun poll() { made.poll()?.invoke() }
    private val pm = FloatArray(16); private val at = FloatArray(16); /** the guns' own light and finishes */ val paint = GunPaint(ctx)
    /** a weapon with everything on it, its frame [m]; [mag] the magazine's (null: out of it); [slide] 0..1 back, [bolt] 0..1 worked; [far] from some way off; [noOptic] its lens is at your eye */
    fun weapon(p0: Program, arm: Arm, fit: List<Weapons.Att>, m: FloatArray, mag: FloatArray?, slide: Float = 0f, bolt: Float = 0f, far: Boolean = false, /** its finish (core/GunLook) */ skin: String = "", /** how much of the sun gets to it */ shade: Float = 1f) {
        val q = paint.begin(arm, skin, shade); try { body(q ?: p0, arm, fit, m, mag, slide, bolt, far, q != null) } finally { if (q != null) { paint.end(); p0.use() } }
    }
    private fun body(p: Program, arm: Arm, fit: List<Weapons.Att>, m: FloatArray, mag: FloatArray?, slide: Float, bolt: Float, far: Boolean, own: Boolean) {
        if (own) p.f("uPart", 0f); val id = arm.id; p.mat4("uModel", m); val whole = if (far) part(id + "_lod") else null; (whole ?: part(id))?.draw(); val big = fit.firstOrNull { it.slot == Weapons.Slot.MAG }
        if (mag != null && whole == null) { if (big != null) { mounted(mag, arm, "mag", pm); p.mat4("uModel", pm); part(big.part)?.draw() } else { p.mat4("uModel", mag); part(id + "_mag")?.draw() } }; if (far) { fit.firstOrNull { it.slot == Weapons.Slot.OPTIC }?.let { mounted(m, arm, "optic", pm); p.mat4("uModel", pm); part(it.part)?.draw() }; return }
        if (arm == Arm.PISTOL) { back(m, 0.036f * slide); p.mat4("uModel", pm); part("pistol_slide")?.draw() } else if (arm == Arm.RIFLE) { if (own) p.f("uPart", 1f); back(m, 0.060f * slide); p.mat4("uModel", pm); part("rifle_bolt")?.draw() }
        else { // up by a third of a turn, back, and down again
            if (own) p.f("uPart", 1f); val up = (bolt / 0.35f).coerceIn(0f, 1f) * -1.047f; val bk = ((bolt - 0.35f) / 0.65f).coerceIn(0f, 1f) * 0.07f; val z = 0.084f; val c = cos(up); val q = sin(up); for (i in 0..2) { val y = m[4 + i]; val u = m[8 + i]; pm[i] = m[i]; pm[4 + i] = y * c - u * q; pm[8 + i] = y * q + u * c; pm[12 + i] = m[12 + i] - m[i] * bk + u * z - pm[8 + i] * z }; pm[3] = 0f; pm[7] = 0f; pm[11] = 0f; pm[15] = 1f; p.mat4("uModel", pm); part("sniper_bolt")?.draw() }
        if (own) p.f("uPart", 1f); for (a in fit) if (a.slot != Weapons.Slot.MAG && arm in a.on) { mounted(m, arm, a.slot.id, pm); p.mat4("uModel", pm); part(a.part)?.draw() }
    }
    private fun back(m: FloatArray, k: Float) { m.copyInto(pm); for (i in 0..2) pm[12 + i] = m[12 + i] - m[i] * k }
    private fun mounted(m: FloatArray, arm: Arm, point: String, o: FloatArray) { val a = Weapons.point(arm, point); m.copyInto(o); for (i in 0..2) o[12 + i] = m[12 + i] + m[i] * a[0] + m[4 + i] * a[1] + m[8 + i] * a[2] }
    /** the rack behind the pilot with what stands in it: [long] the crew's guns, those somebody has in his hands not there; [m] the launch's frame */
    fun rack(p: Program, m: FloatArray, long: List<Pair<Arm, String>>, near: Boolean) {
        // it faces ahead, towards the pilot's back; the guns stand muzzle up, rolled on their side: along the gun is up, its left is out, its top to the left
        val r = at; m.copyInto(r); for (i in 0..2) r[12 + i] = m[12 + i] + m[i] * RACK[0] + m[4 + i] * RACK[1] + m[8 + i] * RACK[2]; p.mat4("uModel", r); part("rack")?.draw(); val used = HashSet<String>()
        for (q in long) { val at = (listOf(q.first.id) + listOf("rifle", "sniper")).firstOrNull { it !in used && (it != "pistol" || q.first == Arm.PISTOL) } ?: continue; if (!q.first.long && at != "pistol") continue; used.add(at); val a = Weapons.at("rack", at) ?: continue; val g = FloatArray(16); for (i in 0..2) { g[i] = r[8 + i]; g[4 + i] = r[i]; g[8 + i] = r[4 + i]; g[12 + i] = r[12 + i] + r[i] * a[0] + r[4 + i] * a[1] + r[8 + i] * a[2] }; g[15] = 1f; weapon(p, q.first, emptyList(), g, g, far = !near, skin = q.second, shade = 0.25f) }
    }
    /** a weapon on the armoury's wall or its shelf, muzzle to the right; [w] the wall's frame */
    fun wall(p: Program, w: FloatArray, arms: List<Pair<Arm, String>>) { p.mat4("uModel", w); part("armory_wall")?.draw()
        for ((arm, skin) in arms) { val a = Weapons.at("wall", arm.id) ?: continue; val g = FloatArray(16); for (i in 0..2) { g[i] = w[4 + i]; g[4 + i] = -w[i]; g[8 + i] = w[8 + i]; g[12 + i] = w[12 + i] + w[i] * a[0] + w[4 + i] * a[1] + w[8 + i] * a[2] }; g[15] = 1f; weapon(p, arm, emptyList(), g, g, skin = skin) } }
    fun lost() { paint.lost(); gen++; made.clear(); parts.clear(); sought.clear(); asked = false; fxP = null; fxM = null; holeP = null; mine.lost(); theirs.lost(); hullAsked = false; myHull = null; myGlass = null; if (mine.isNotEmpty()) hull() }
    fun release() { paint.release(); if (!asked && !hullAsked) return; gen++; made.clear(); parts.values.forEach { it.release() }; parts.clear(); sought.clear(); asked = false; bits.clear(); cases.clear(); guns.clear(); theirs.clear(); theirs.release(); mine.release(); hullAsked = false; myHull = null; myGlass = null }

    // ---------------------------------------------------------------- what is left behind
    /** a hole: where (the frame of what it is in), which way the surface faces, the way u runs (the round's flight), half its size, how much longer, what in (0 hull, 1 glass,
     *  2 metal), its own chance, on which piece (0 the boat, 1.. its engines). [tri]: the very surface it lies on (core/Decal) */
    class Hole(val p: FloatArray, val n: FloatArray, val a: FloatArray, val size: Float, val long: Float, val kind: Int, val turn: Float, val part: Int = 0) { @Volatile var tri: FloatArray? = null }
    /** the holes of one boat, and the picture of them: made again only when one is added */
    class Marks { val l = ArrayList<Hole>(); private var m: DynMesh? = null; private var room = 0; private var made = -1; private val from = IntArray(5); private var parts = 0; var turn = 0
        fun isEmpty() = l.isEmpty(); fun isNotEmpty() = l.isNotEmpty(); fun clear() { l.clear(); turn++ }
        fun add(h: Hole) { l.add(h); while (l.size > 40) l.removeAt(0); turn++ }
        fun lost() { m = null; room = 0; made = -1 }; fun release() { m?.let { glDeleteVertexArrays(1, intArrayOf(it.vao), 0); glDeleteBuffers(1, intArrayOf(it.vbo), 0) }; lost() }
        /** with the holes' program in use; [frame]: where piece n is now, null: not there */
        fun draw(p: Program, frame: (Int) -> FloatArray?) {
            if (made != turn) { made = turn; val n = l.sumOf { (it.tri?.size ?: 0) / Decal.OUT }; if (n * V > room || m == null) { val t = turn; release(); made = t; room = max(n * V * 3 / 2, 4096); m = DynMesh(V, intArrayOf(3, 3, 3, 4), room) }
                val o = FloatArray(n * V); var k = 0; parts = 0; for (q in 0..3) { from[q] = k / V; for (h in l) if (h.part == q) h.tri?.let { t -> var i = 0; while (i < t.size) { o[k] = t[i]; o[k + 1] = t[i + 1]; o[k + 2] = t[i + 2]; o[k + 3] = t[i + 5]; o[k + 4] = t[i + 6]; o[k + 5] = t[i + 7]; o[k + 6] = h.a[0]; o[k + 7] = h.a[1]; o[k + 8] = h.a[2]; o[k + 9] = t[i + 3] * h.long; o[k + 10] = t[i + 4]; o[k + 11] = h.kind.toFloat(); o[k + 12] = h.turn + (if (h.long > 1.25f) 8f else 0f); k += V; i += Decal.OUT } } }; from[4] = k / V; m!!.upload(o, k) }
            val g = m ?: return; if (g.count == 0) return
            for (q in 0..3) { val n = from[q + 1] - from[q]; if (n <= 0) continue; p.mat4("uM", frame(q) ?: continue); glBindVertexArray(g.vao); glDrawArrays(GL_TRIANGLES, from[q], n); com.blazebaal.venice.Bench.draws++; com.blazebaal.venice.Bench.verts += n }; glBindVertexArray(0) }
        private companion object { const val V = 13 } }
    /** something a round can go into: its mesh ([st] floats a vertex) as it stands in [frame] (one scale all round), what it is made of, which piece of the boat it is */
    class Piece(val of: Marks, val data: FloatArray, val st: Int, frame: FloatArray, val kind: Int, val part: Int = 0) { val m = frame.copyOf(); val k = sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]).coerceAtLeast(1e-4f)
        fun local(v: FloatArray, at: Boolean) = FloatArray(3) { c -> var s = 0f; for (r in 0..2) s += m[c * 4 + r] * (v[r] - (if (at) m[12 + r] else 0f)); s / (if (at) k * k else k) }
        fun world(v: FloatArray, at: Boolean) = FloatArray(3) { r -> (m[r] * v[0] + m[4 + r] * v[1] + m[8 + r] * v[2]) / (if (at) 1f else k) + (if (at) m[12 + r] else 0f) } }
    /** in your boat, until it is repaired; in theirs */
    val mine = Marks(); private val theirs = Marks(); private var theirOf: Pursuit? = null
    /** a round from [o] along [d]: into the first of [pieces] it really meets, no further than [far]; off the frame's thread, then [then] with where (the world) and which way it faces, null: into nothing */
    fun shot(pieces: List<Piece>, o: FloatArray, d: FloatArray, far: Float, then: (FloatArray?, FloatArray, Int) -> Unit) {
        val g = gen; val seed = r.nextFloat(); val s0 = 0.85f + 0.3f * r.nextFloat()
        worker.execute { try { var best: FloatArray? = null; var of: Piece? = null; var lo = o; var ld = d
            for (q in pieces) { val a = q.local(o, true); val b = q.local(d, false); val h = RayMesh.hit(q.data, ID, a, b, (best?.get(0) ?: far) / q.k, q.st) ?: continue; h[0] *= q.k; best = h; of = q; lo = a; ld = b }
            val q = of; val h = best; if (q == null || h == null) { made.add { then(null, d, 0) }; return@execute }
            val p = FloatArray(3) { lo[it] + ld[it] * h[0] / q.k }; val n = floatArrayOf(h[1], h[2], h[3]); val a = FloatArray(3); val long = Decal.along(n, ld, a); val hole = Hole(p, n, a, SIZE[q.kind] * s0 / q.k, long, q.kind, seed * 6.28f, q.part); hole.tri = Decal.on(q.data, p, n, a, hole.size, long, q.st); val w = q.world(p, true); val wn = q.world(n, false)
            val lo1 = lo; val ld1 = ld; made.add { if (g == gen && q.of === mine && q.kind == 1 && WindscreenLife.isScreen(p)) { if (!com.blazebaal.venice.jobs.CrewRun.riding) { val n1 = sqrt(ld1[0] * ld1[0] + ld1[1] * ld1[1] + ld1[2] * ld1[2]).coerceAtLeast(1e-4f); WindscreenLife.ray(lo1, FloatArray(3) { ld1[it] / n1 })?.let { WindscreenLife.hit(it, 1f, (seed * 1e6f).toInt()) } } } else if (g == gen && hole.tri != null) { q.of.add(hole); if (q.of === mine) dirty = true }; then(w, wn, q.kind) } } catch (e: Throwable) { android.util.Log.e("Venice", "a hole", e) } }
    }
    fun save() = mine.l.joinToString(";") { h -> (h.p + h.n + h.a + floatArrayOf(h.size, h.long, h.kind.toFloat(), h.turn)).joinToString(",") { "%.4f".format(java.util.Locale.US, it) } }
    /** kept from last time; each is laid on the boat again as soon as its hull is read, and one that has no surface under it is forgotten */
    fun restore(s: String) { mine.clear(); for (q in s.split(';')) { val f = q.split(',').mapNotNull { it.toFloatOrNull() }.toFloatArray(); val old = f.size == 9; if (f.size != 13 && !old) continue; val n = f.copyOfRange(3, 6); val a = if (old) FloatArray(3).also { Decal.along(n, n, it) } else f.copyOfRange(6, 9); val k = if (old) 6 else 9
        mine.add(if (old) Hole(f.copyOf(3), n, a, SIZE[f[7].toInt().coerceIn(0, 2)], 1f, f[7].toInt().coerceIn(0, 2), f[8]) else Hole(f.copyOf(3), n, a, f[k], f[k + 1].coerceIn(1f, 2f), f[k + 2].toInt().coerceIn(0, 2), f[k + 3])) }; if (mine.isNotEmpty()) hull() }
    /** your launch, to shoot at: its body and its panes, read once something needs them */
    private var hullAsked = false
    private fun hull() { if (hullAsked) return; hullAsked = true; val g = gen; worker.execute { try { val b = readMeshFloats(ctx, if (com.blazebaal.venice.ui.Settings.simple) "boats/police/launch_1.mesh" else "boats/police/launch_0.mesh")?.let { Decal.lean(it) }; val w = readMeshFloats(ctx, "boats/police/glass.mesh")?.let { Decal.lean(it) }
        val old = ArrayList<Hole>(); for (h in ArrayList(mine.l)) if (h.tri == null) { h.tri = (if (h.kind == 1) w else b)?.let { Decal.on(it, h.p, h.n, h.a, h.size, h.long, 6) }; if (h.tri == null) old.add(h) }
        made.add { if (g == gen) { myHull = b; myGlass = w; if (old.isNotEmpty()) { mine.l.removeAll(old.toSet()); dirty = true }; mine.turn++ } } } catch (e: Throwable) { android.util.Log.e("Venice", "your hull", e) } } }
    @Volatile private var myGlass: FloatArray? = null; /** rounds that came before the hull was read, in the boat's own frame: from, at */ private val late = ArrayList<FloatArray>()
    /** one of theirs that is meant for your boat, from [f] at [t]: where it really goes in; if it would go by, the nearest it can to the middle of the side */
    private fun intoMine(me: FloatArray, f: FloatArray, t: FloatArray) {
        hull(); val b = myHull ?: run { val i = FloatArray(6) { q -> val v = if (q < 3) f else t; val c = q % 3; (v[0] - me[12]) * me[c * 4] + (v[1] - me[13]) * me[c * 4 + 1] + (v[2] - me[14]) * me[c * 4 + 2] }; if (late.size < 12) late.add(i); return }; val l = ArrayList<Piece>(2); l.add(Piece(mine, b, 6, me, 0)); myGlass?.let { l.add(Piece(mine, it, 6, me, 1)) }; val x = ((t[0] - me[12]) * me[0] + (t[1] - me[13]) * me[1] + (t[2] - me[14]) * me[2]).coerceIn(-3.6f, 3.4f)
        fun go(c: FloatArray, last: Boolean) { val d = FloatArray(3) { c[it] - f[it] }; val n = max(0.1f, sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])); for (i in 0..2) d[i] /= n; shot(l, f, d, n + 9f) { w, wn, k -> if (w != null) chips(w, wn, k) else if (!last) go(l[0].world(floatArrayOf(x * 0.8f, 0f, 0.45f), true), true) } }
        go(t, false)
    }
    /** how many there are, for the test */ val count get() = "${mine.l.size} (${mine.l.count { it.tri != null }} laid), late ${late.size}, hull ${myHull != null}"
    private fun chips(w: FloatArray, n: FloatArray, kind: Int) { if (kind == 1) spray(w[0], w[1], w[2], n[0], n[1], n[2], 18, 1.5f, 5f, 0.6f, 0.009f, GLASS, 9.8f, 0.8f) else { spray(w[0], w[1], w[2], n[0], n[1], n[2], 14, 1.5f, 6f, 0.7f, 0.012f, CHIP, 9.8f, 0.6f); spray(w[0], w[1], w[2], n[0], n[1], n[2], 6, 4f, 10f, 0.16f, 0.007f, SPARK, 4f, 0.5f); if (kind == 0) spray(w[0], w[1], w[2], n[0], n[1], n[2], 5, 0.5f, 1.6f, 0.7f, 0.022f, DUST, 1.5f, 0.5f) } }

    // ---------------------------------------------------------------- what flies
    /** a spark, a splinter, a drop: x y z, speed, life, its length, colour; heavy: falls */
    private class Bit(val p: FloatArray, val v: FloatArray, val life: Float, val w: Float, val c: FloatArray, val fall: Float, val kind: Int) { var t = 0f }
    private val bits = ArrayList<Bit>()
    private class Loose(val p: FloatArray, val v: FloatArray, val what: String, var a: Float, val w: Float) { var t = 0f; var rang = false }
    private val cases = ArrayList<Loose>(); private val guns = ArrayList<Loose>()
    /** a flash's light on the world: where, how strong (0: none) */
    val flash = FloatArray(4)
    private fun rr(a: Float, b: Float) = a + (b - a) * r.nextFloat()
    private fun spray(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, n: Int, v0: Float, v1: Float, life: Float, w: Float, c: FloatArray, fall: Float, wide: Float) {
        repeat(n) { val s = rr(v0, v1); bits.add(Bit(floatArrayOf(x, y, z), floatArrayOf((nx + rr(-wide, wide)) * s, (ny + rr(-wide, wide)) * s, (nz + rr(-wide, wide) + 0.25f) * s), life * rr(0.5f, 1.2f), w, c, fall, 0)) }
        while (bits.size > 260) bits.removeAt(0)
    }
    private fun muzzle(x: Float, y: Float, z: Float, d: FloatArray, big: Float) {
        bits.add(Bit(floatArrayOf(x + d[0] * 0.06f, y + d[1] * 0.06f, z + d[2] * 0.06f), FloatArray(3), 0.055f, 0.34f * big, floatArrayOf(3.2f, 2.1f, 0.9f), 0f, 1)); bits.add(Bit(floatArrayOf(x + d[0] * 0.16f, y + d[1] * 0.16f, z + d[2] * 0.16f), FloatArray(3), 0.045f, 0.55f * big, floatArrayOf(1.5f, 0.8f, 0.25f), 0f, 2))
        spray(x, y, z, d[0], d[1], d[2], 5, 5f, 14f, 0.10f, 0.006f, floatArrayOf(2.4f, 1.3f, 0.4f), 0f, 0.22f); flash[0] = x; flash[1] = y; flash[2] = z; flash[3] = 1f
    }

    // ---------------------------------------------------------------- a frame
    private val inv = FloatArray(16); private var myFrame = FloatArray(16); private val gunAt = FloatArray(16); private var gunShown = false; private val magAt = FloatArray(16); private var magShown = false
    /** [me], [his]: the frames of the two boats' meshes; [hisData], [hisGlass]: theirs as numbers; [splash]: water thrown up at (x, y) */
    fun update(dt: Float, me: FloatArray, his: FloatArray?, hisData: FloatArray?, hisGlass: FloatArray?, motors: () -> List<Pair<FloatArray, FloatArray>>, splash: (Float, Float, Float) -> Unit) {
        panes(me); gore.update(dt)
        time += dt; made.poll()?.invoke(); val a = ArmedRun.a; me.copyInto(myFrame); flash[3] = max(0f, flash[3] - dt / 0.06f)
        if (ArmedRun.gun != null) load(); if (ArmedRun.gun != null || a != null || com.blazebaal.venice.jobs.RaidRun.raid != null) hull()
        fun intoTheirs(e: Armed.Ev.Hit) { val f = e.from ?: return; val m = his ?: return; val b = hisData ?: return; if (a == null) return; val d = floatArrayOf(e.x - f[0], e.y - f[1], e.z - f[2]); val n = max(0.1f, sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])); for (i in 0..2) d[i] /= n
            val l = arrayListOf(Piece(theirs, b, 12, m, 0)); hisGlass?.let { if (it.isNotEmpty()) l.add(Piece(theirs, it, 12, m, 1)) }; for ((i, q) in motors().withIndex()) if (i < 3) l.add(Piece(theirs, q.first, 12, q.second, 2, i + 1)); shot(l, f, d, n + 3f) { _, _, _ -> } }
        if (a != null) { load(); if (theirOf !== a.p) { theirOf = a.p; theirs.clear() }
            a.surface = { o, d, m -> if (m) null else if (his != null && hisData != null) { val h = RayMesh.hit(hisData, his, o, d, 260f); val g = hisGlass?.let { RayMesh.hit(it, his, o, d, 260f) }; if (g != null && (h == null || g[0] < h[0])) { g[4] = 1f; g } else h?.also { it[4] = 0f } } else null }
        }
        if (late.isNotEmpty() && myHull != null) { val l = ArrayList(late); late.clear()
            fun w(q: FloatArray, o: Int) = FloatArray(3) { me[it] * q[o] + me[4 + it] * q[o + 1] + me[8 + it] * q[o + 2] + me[12 + it] }
            for (q in l) intoMine(me, w(q, 0), w(q, 3)) }
        for (e in ArmedRun.out) when (e) {
            is Armed.Ev.Hit -> { val big = !e.by
                when (e.on) {
                    Armed.On.WATER -> { splash(e.x, e.y, 0.10f); spray(e.x, e.y, 0.05f, 0f, 0f, 1f, 9, 2f, 6.5f, 0.5f, 0.018f, WET, 9.8f, 0.18f) }
                    Armed.On.WALL -> { spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 8, 2f, 7f, 0.3f, 0.008f, SPARK, 6f, 0.7f); spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 7, 1f, 3f, 0.6f, 0.02f, DUST, 6f, 0.5f) }
                    Armed.On.HULL -> { intoTheirs(e); spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 12, 1.5f, 6f, 0.7f, 0.012f, CHIP, 9.8f, 0.6f); spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 4, 4f, 9f, 0.15f, 0.007f, SPARK, 4f, 0.5f) }
                    Armed.On.WOOD -> { spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 16, 1.5f, 6f, 0.7f, 0.013f, SPLINTER, 9.8f, 0.6f); spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 5, 0.5f, 1.8f, 0.6f, 0.022f, DUST, 2f, 0.5f) }
                    Armed.On.BODY -> { spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 4, 0.6f, 2f, 0.4f, 0.012f, CLOTH, 5f, 0.5f); gore.hit(e.x, e.y, e.z, floatArrayOf(-e.nx, -e.ny, -e.nz), GameSpeed.v, 1.5f) }
                    Armed.On.GLASS -> { intoTheirs(e); spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 16, 1.5f, 5f, 0.6f, 0.009f, GLASS, 9.8f, 0.8f) }
                    Armed.On.MOTOR -> { intoTheirs(e); spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 22, 3f, 12f, 0.32f, 0.010f, SPARK, 9.8f, 0.8f); bits.add(Bit(floatArrayOf(e.x, e.y, e.z), FloatArray(3), 0.07f, 0.4f, floatArrayOf(1.6f, 1.0f, 0.4f), 0f, 2)) }
                    Armed.On.MINE -> e.from?.let { intoMine(me, it, floatArrayOf(e.x, e.y, e.z)) }
                    Armed.On.OTHER -> if (big || e.z < 4f) spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 8, 2f, 6f, 0.4f, 0.01f, CHIP, 9.8f, 0.6f)
                } }
            is Armed.Ev.Theirs -> { val d = floatArrayOf(e.tx - e.x, e.ty - e.y, e.tz - e.z); val n = max(0.1f, sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])); for (i in 0..2) d[i] /= n; if (e.who == 0 || hypot(e.x - eyeW[0], e.y - eyeW[1]) > 80f) muzzle(e.x + d[0] * 0.5f, e.y + d[1] * 0.5f, e.z + d[2] * 0.5f, d, 1.7f)
                // the round itself, for the eye: a thread of light, gone at once
                bits.add(Bit(floatArrayOf(e.x + d[0] * 2f, e.y + d[1] * 2f, e.z + d[2] * 2f), floatArrayOf(d[0] * 260f, d[1] * 260f, d[2] * 260f), min(0.35f, n / 260f), 0.012f, floatArrayOf(0.9f, 0.6f, 0.25f), 0f, 0)) }
            Armed.Ev.Burst -> { val m = a?.spot(a.motorAt); if (m != null) { spray(m[0], m[1], m[2], 0f, 0f, 1f, 70, 5f, 19f, 1.1f, 0.016f, SPARK, 9.8f, 0.9f); spray(m[0], m[1], m[2], 0f, 0f, 1f, 26, 4f, 13f, 1.6f, 0.05f, SOOT, 9.8f, 0.7f); flash[0] = m[0]; flash[1] = m[1]; flash[2] = m[2] + 0.6f; flash[3] = 4f } }
            else -> { }
        }
        ArmedRun.out.clear()
        for (e in ArmedRun.gunOut2) { if (e == Sidearm.Ev.SHOT && gunShown) ArmedRun.gun?.let { g -> goes(gunAt, g.arm, com.blazebaal.venice.jobs.Armory.fitted(g.arm), g.st.quiet) }
            if (e == Sidearm.Ev.MAG_OUT && gunShown) cases.add(Loose(FloatArray(3) { gunAt[12 + it] }, FloatArray(3) { -gunAt[8 + it] * 0.7f + GameSpeed.v[it] }, (ArmedRun.gun?.arm ?: Arm.PISTOL).id + "_mag", 0f, 3f)) }
        ArmedRun.gunOut2.clear()
        var i = 0; while (i < bits.size) { val b = bits[i]; b.t += dt; if (b.t > b.life) { bits.removeAt(i); continue }; b.v[2] -= b.fall * dt; val k = exp(-dt * (if (b.fall > 0f) 1.4f else 0f)); for (q in 0..2) { b.v[q] *= k; b.p[q] += b.v[q] * dt }; if (b.p[2] < 0f && b.fall > 0f) b.t = b.life; i++ }
        for (l in listOf(cases, guns)) { i = 0; while (i < l.size) { val c = l[i]; c.t += dt; c.v[2] -= 9.8f * dt; for (q in 0..2) c.p[q] += c.v[q] * dt; c.a += c.w * dt
            // the deck of your boat catches a case: it rings, hops, lies there a while
            if (l === cases && !c.rang) { val x = c.p[0] - me[12]; val y = c.p[1] - me[13]; val z = c.p[2] - me[14]; val lz = x * me[8] + y * me[9] + z * me[10]; val lx = x * me[0] + y * me[1] + z * me[2]; if (lz < 0.72f && abs(lx) < 3.6f) { c.rang = true; c.t = 5f } }
            if (c.p[2] < -0.05f) { if (l === guns) { splash(c.p[0], c.p[1], 0.35f); com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_SPLASH, 1.2f, c.p[0], c.p[1]) }; c.t = 99f }
            if (c.t > 4.9f) l.removeAt(i) else i++ } }
    }
    /** the rounds that have left your boat: was the windscreen in the way; and the splinters of it */
    private fun panes(me: FloatArray) {
        val W = WindscreenLife; if (me[15] != 0f) for (s in ArmedRun.gone) { if (s[7] <= 0f) continue; val o = FloatArray(3) { c -> (0..2).sumOf { r -> (me[c * 4 + r] * (s[r] - me[12 + r])).toDouble() }.toFloat() }; val d = FloatArray(3) { c -> me[c * 4] * s[3] + me[c * 4 + 1] * s[4] + me[c * 4 + 2] * s[5] }; val h = W.outward(o, d) ?: continue; if (h[3] < max(s[6], 2.6f)) W.hit(h, s[7] * (if (ArmedRun.gun?.arm == Arm.RIFLE) 2.4f else 1.25f), r.nextInt()) }; ArmedRun.gone.clear()
        for (c in W.chips) { val p = place(me, c, 0); val d = FloatArray(3) { me[it] * c[3] + me[4 + it] * c[4] + me[8 + it] * c[5] }; spray(p[0], p[1], p[2], d[0], d[1], d[2], c[6].toInt().coerceIn(1, 24), 1f, 4f, 0.6f, 0.006f, GLASS, 9.8f, 0.7f) }; W.chips.clear() }
    /** a point of the boat in the world */ fun place(m: FloatArray, p: FloatArray, i: Int = 0) = FloatArray(3) { m[it] * p[i] + m[4 + it] * p[i + 1] + m[8 + it] * p[i + 2] + m[12 + it] }
    /** your boat's holes have changed: to be kept */ var dirty = false

    // ---------------------------------------------------------------- the gun in your hand
    private fun sm(x: Float): Float { val q = x.coerceIn(0f, 1f); return q * q * (3f - 2f * q) }
    private val W = FloatArray(3); private val K = FloatArray(3); private val L = FloatArray(3)
    /** puts the arm where the gun is: [eye] and [head] (your boat's heading) in the world; the gun follows core/Sidearm */
    fun hand(d: Driver?, me: FloatArray, eye: FloatArray, head: Float, crew: CrewScene? = null) {
        crew?.holds = false
        // the eye was taken in the last frame: kept in the boat's own frame since, or at speed the gun would trail behind the hand
        if (!eyeL[0].isNaN() && !eye[0].isNaN()) { for (i in 0..2) eyeW[i] = me[i] * eyeL[0] + me[4 + i] * eyeL[1] + me[8 + i] * eyeL[2] + me[12 + i]; hold(d, me, eyeW, head, crew) } else hold(d, me, eye, head, crew)
    }
    private val eyeL = floatArrayOf(Float.NaN, 0f, 0f); private val eyeW = FloatArray(3)
    /** where the eye is, in the frame of the boat it is on, as the camera is set */
    fun look(me: FloatArray, x: Float, y: Float, z: Float) { val a = x - me[12]; val b = y - me[13]; val c = z - me[14]; for (i in 0..2) eyeL[i] = me[i * 4] * a + me[i * 4 + 1] * b + me[i * 4 + 2] * c }
    private fun hold(d: Driver?, me: FloatArray, eye: FloatArray, head: Float, crew: CrewScene?) {
        val g = ArmedRun.gun; val hg = d?.gun; if (g == null || g.up <= 0.01f || crew == null && (hg == null || !d.ready) || eye[0].isNaN()) { drv = null; gunShown = false; magShown = false; if (crew == null) hg?.up = 0f; return }
        val b = ArmedRun.barrel; bl[0] = b[0] * me[0] + b[1] * me[1] + b[2] * me[2]; bl[1] = b[0] * me[4] + b[1] * me[5] + b[2] * me[6]; bl[2] = b[0] * me[8] + b[1] * me[9] + b[2] * me[10]; val y = atan2(bl[1], bl[0]); val p = asin(bl[2].coerceIn(-1f, 1f))
        if (crew != null) { val h = crew.hold; for (i in 0..2) el[i] = eyeL[i]; el[0] -= cos(y) * 0.09f; el[1] -= sin(y) * 0.09f        // the camera stands a little before the eyes
            val long = g.arm.long; val st = Weapons.sight(g.arm, com.blazebaal.venice.jobs.Armory.fitted(g.arm)); h.fit(g.arm, com.blazebaal.venice.jobs.Armory.fitted(g.arm)); h.aim(el, y, p, g.up, g.kick, g.reload, g.load / 1.65f, g.arm, true, crew.knee, GameSpeed.dt, if (long) com.blazebaal.venice.jobs.RaidRun.sight else if (g.reload < 0f) sm((g.up - 0.55f) / 0.45f) else 0f, sightZ = st[2]); crew.holds = true; magShown = h.magIn; put(me, h); drv = null; return }
        hg!!.arm = g.arm; hg.fit = com.blazebaal.venice.jobs.Armory.fitted(g.arm); hg.sight = if (g.arm.long) com.blazebaal.venice.jobs.RaidRun.sight else 1f; hg.sightZ = if (g.arm.long) Weapons.sight(g.arm, com.blazebaal.venice.jobs.Armory.fitted(g.arm))[2] else Guns.SIGHT_Z; ask(hg, y, p, g.up, g.kick, g.reload, g.load); drv = d; gunShown = true
    }
    private fun ask(h: HelmGun, yaw: Float, pitch: Float, up: Float, kick: Float, reload: Float, load: Float) { h.yaw = yaw; h.pitch = pitch; h.up = up; h.kick = kick; h.reload = reload; h.load = load }
    private val bl = FloatArray(3); private val el = FloatArray(3); private var drv: Driver? = null
    /** a hold's gun, from the frame [m] it is kept in to the world */
    private fun world(m: FloatArray, a: FloatArray, o: FloatArray) { for (c in 0..3) for (r in 0..2) o[c * 4 + r] = m[r] * a[c * 4] + m[4 + r] * a[c * 4 + 1] + m[8 + r] * a[c * 4 + 2] + (if (c == 3) m[12 + r] else 0f); o[3] = 0f; o[7] = 0f; o[11] = 0f; o[15] = 1f }
    /** your own gun as it hangs in your hand, once the body is posed */
    fun put(m: FloatArray, h: GunHold) { world(m, h.gun, gunAt); world(m, h.mag, magAt); gunShown = true }
    /** somebody else's */
    fun held(m: FloatArray, h: GunHold, arm: Arm, fit: List<Weapons.Att> = emptyList(), /** a player's */ who: Int = 0) { val o = Other(arm, h.magIn, fit, who); world(m, h.gun, o.gun); world(m, h.mag, o.mag); others.add(o) }
    /** a colleague has fired: his gun's flash, its bolt, the case, at the next picture of it */ fun fired(who: Int) { if (who != 0) { firedAt[who] = time; owed.add(who) } }
    private val firedAt = HashMap<Int, Float>(); private val owed = ArrayList<Int>()
    /** the lamps under the colleagues' barrels: from, which way, which lamp */ val lamps = ArrayList<Triple<FloatArray, FloatArray, Weapons.Att>>()
    /** the thread of a laser, and its dot on what it meets */
    private fun beam(m: FloatArray, arm: Arm, a: Weapons.Att) { val s = Weapons.point(arm, "side"); val o = FloatArray(3) { m[12 + it] + m[it] * (s[0] + 0.04f) + m[4 + it] * s[1] + m[8 + it] * s[2] }; bits.add(Bit(o, FloatArray(3) { m[it] * 120f }, 0.012f, 0.0016f, a.ray, 0f, 0))
        val d = lands?.invoke(o, floatArrayOf(m[0], m[1], m[2])) ?: return; val at = FloatArray(3) { o[it] + m[it] * (d - 0.03f) }; bits.add(Bit(at, FloatArray(3), 0.012f, (0.012f + d * 0.0012f).coerceAtMost(0.07f), FloatArray(3) { a.ray[it] * 1.6f }, 0f, 2)) }
    /** how far something is in that direction (m), null: nothing near */ var lands: ((FloatArray, FloatArray) -> Float?)? = null
    private fun lampOf(m: FloatArray, arm: Arm, a: Weapons.Att) { val s = Weapons.point(arm, "side"); lamps.add(Triple(FloatArray(3) { m[12 + it] + m[it] * (s[0] + 0.05f) + m[4 + it] * s[1] + m[8 + it] * s[2] }, floatArrayOf(m[0], m[1], m[2]), a)); val o = lamps.last().first; bits.add(Bit(o, FloatArray(3), 0.012f, 0.05f, floatArrayOf(1.5f, 1.45f, 1.3f), 0f, 2)) }
    /** what leaves a gun as it fires: the flash at its muzzle, the case out of its side */
    private fun goes(m: FloatArray, arm: Arm, fit: List<Weapons.Att>, quiet: Boolean) {
        val mu = Weapons.muzzle(arm, fit); val ej = Weapons.point(arm, "eject"); muzzle(m[12] + m[0] * mu[0] + m[4] * mu[1] + m[8] * mu[2], m[13] + m[1] * mu[0] + m[5] * mu[1] + m[9] * mu[2], m[14] + m[2] * mu[0] + m[6] * mu[1] + m[10] * mu[2], floatArrayOf(m[0], m[1], m[2]), if (quiet) 0.28f else if (arm == Arm.SNIPER) 1.5f else 1f); if (quiet) flash[3] = 0.12f
        val b = GameSpeed.v; cases.add(Loose(FloatArray(3) { m[12 + it] + m[it] * ej[0] + m[4 + it] * ej[1] + m[8 + it] * ej[2] }, FloatArray(3) { -m[4 + it] * rr(1.4f, 2.1f) + m[8 + it] * rr(1.2f, 1.9f) - m[it] * rr(0.2f, 0.6f) + b[it] }, arm.id + "_case", 0f, rr(14f, 26f))); while (cases.size > 20) cases.removeAt(0)
    }
    private class Other(val arm: Arm, val magIn: Boolean, val fit: List<Weapons.Att>, val who: Int) { val gun = FloatArray(16); val mag = FloatArray(16) }
    private val others = ArrayList<Other>()
    /** another player at his wheel with a pistol up, as he told ([yaw], [pitch] in his boat's frame), before he is posed; then, once he is, the pistol in his hand */
    fun wheelArm(d: Driver, a: com.blazebaal.venice.jobs.RaidRun.Held?) { val h = d.gun ?: return; if (a == null) h.up = 0f else { h.arm = a.arm; h.sight = if (a.arm.long) 0f else 1f; ask(h, a.yaw, a.pitch, h.up + (a.up - h.up) * 0.35f, a.kick, a.reload, Weapons.stats(a.arm, a.fit).load) } }
    fun wheelGun(d: Driver, who: Int) { val h = d.gun ?: return; if (h.w < 0.35f) return; val g = com.blazebaal.venice.jobs.RaidRun.gunOf(who); held(d.frameNow, h.hold, h.arm, g?.fit ?: emptyList(), who) }
    /** let go: from there it falls */
    fun dropped(p: FloatArray, vx: Float, vy: Float) { guns.add(Loose(p.copyOf(3), floatArrayOf(vx, vy, 0.4f), "pistol", 0f, rr(2f, 5f))) }

    /** a long gun at the eye of whoever sits at the wheel: its sights on the very line he looks along (an arm bent round a wheel lays it there within a hand's breadth, and that is what the others see) */
    private fun sighted() {
        val g = ArmedRun.gun ?: return; val R = com.blazebaal.venice.jobs.RaidRun; if (!g.arm.long || g.reload >= 0f || R.sight <= 0.01f || eyeW[0].isNaN()) return; val k = sm(R.sight); val f = ArmedRun.barrel; val o = gunAt
        val z = Weapons.sight(g.arm, com.blazebaal.venice.jobs.Armory.fitted(g.arm))[2]; val n = hypot(f[0], f[1]).coerceAtLeast(1e-3f); val l = floatArrayOf(-f[1] / n, f[0] / n, 0f); val u = floatArrayOf(f[1] * l[2] - f[2] * l[1], f[2] * l[0] - f[0] * l[2], f[0] * l[1] - f[1] * l[0])
        for (i in 0..2) { o[i] += (f[i] - o[i]) * k; o[4 + i] += (l[i] - o[4 + i]) * k; o[8 + i] += (u[i] - o[8 + i]) * k; o[12 + i] += (eyeW[i] + f[i] * (0.16f - min(0.05f, g.kick * 0.35f)) - u[i] * z - o[12 + i]) * k }
        for (c in 0..2) { val q = sqrt(o[c * 4] * o[c * 4] + o[c * 4 + 1] * o[c * 4 + 1] + o[c * 4 + 2] * o[c * 4 + 2]).coerceAtLeast(1e-3f); for (i in 0..2) o[c * 4 + i] /= q }; o.copyInto(magAt) }

    /** the solid things, with the generic program */
    fun draw(p: Program, inside: Boolean) {
        if (parts.isEmpty()) { others.clear(); return }; drv?.let { d -> val h = d.gun; if (h != null && h.w >= 0.35f && d.ready) { put(d.frameNow, h.hold); magShown = h.hold.magIn; if (inside) sighted() } else gunShown = false }; glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f)
        if (gunShown) ArmedRun.gun?.let { g -> val A = com.blazebaal.venice.jobs.Armory; if (!(inside && A.scoped && com.blazebaal.venice.jobs.RaidRun.sight > 0.72f)) weapon(p, g.arm, A.fitted(g.arm), gunAt, if (magShown) magAt else null, g.slide, g.bolt, skin = A.skin(g.arm), shade = if (com.blazebaal.venice.jobs.CrewRun.riding && !com.blazebaal.venice.jobs.CrewRun.indoors) 1f else 0.4f)
            A.laser?.let { beam(gunAt, g.arm, it) } }
        lamps.clear()
        for (o in others) { val h = if (o.who != 0) com.blazebaal.venice.jobs.RaidRun.gunOf(o.who) else null; val s = firedAt[o.who]?.let { time - it } ?: 9f; if (o.who != 0 && owed.remove(o.who)) goes(o.gun, o.arm, o.fit, o.fit.any { it.quiet })
            val out = o.who != 0 && com.blazebaal.venice.jobs.CrewRun.body(o.who)?.let { !Aboard.inCabin(it.x, it.y) } == true
            weapon(p, o.arm, o.fit, o.gun, if (o.magIn) o.mag else null, slide = if (h?.empty == true) 0.92f else max(0f, 1f - s * 14f), bolt = if (o.arm == Arm.SNIPER) ((s / 1.48f - 0.28f) / 0.6f).let { if (it <= 0f || it >= 1f) 0f else sin(it * PI.toFloat()) } else 0f, far = o.arm.long && hypot(o.gun[12] - eyeW[0], o.gun[13] - eyeW[1]) > 9f, skin = if (o.who != 0) com.blazebaal.venice.jobs.Armory.of(o.who).skinOf(o.arm) else "", shade = if (out || o.who == 0) 1f else 0.4f)
            if (h != null) { if (h.laser) o.fit.firstOrNull { it.laser }?.let { beam(o.gun, o.arm, it) }; if (h.lamp) o.fit.firstOrNull { it.light }?.let { lampOf(o.gun, o.arm, it) } } }; others.clear(); if (owed.size > 8) owed.clear()
        for (l in listOf(cases, guns)) for (c in l) { val s = sin(c.a); val q = cos(c.a); val m = floatArrayOf(q, s * 0.8f, s * 0.6f, 0f, -s * 0.8f, q, 0f, 0f, -s * 0.6f, 0f, q, 0f, c.p[0], c.p[1], c.p[2], 1f); if (c.what == "pistol") gun(p, m, 0f, m) else { p.mat4("uModel", m); part(c.what)?.draw() } }
    }
    private fun gun(p: Program, m: FloatArray, slide: Float, mag: FloatArray?) = weapon(p, Arm.PISTOL, emptyList(), m, mag, slide)

    // ---------------------------------------------------------------- light and holes
    private var fxP: Program? = null; private var fxM: DynMesh? = null; private var holeP: Program? = null; private val fd = FloatArray(280 * 6 * 9); private var bad = false
    /** [sun], [sunCol]: the light that has a direction, [sky]: the one that hasn't; [motors]: where their engines are now; [more]: other boats' */
    fun holes(vp: FloatArray, me: FloatArray, his: FloatArray?, motors: () -> List<Pair<FloatArray, FloatArray>>, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, camX: Float, camY: Float, camZ: Float, more: List<Pair<Marks, (Int) -> FloatArray?>> = emptyList()) {
        if (bad || mine.isEmpty() && theirs.isEmpty() && more.isEmpty()) return; if (holeP == null) try { holeP = Program(HVS, HFS, "hole") } catch (e: Throwable) { android.util.Log.e("Venice", "holes", e); bad = true; return }
        val p = holeP!!; glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false); glDisable(GL_CULL_FACE); p.use(); p.mat4("uVP", vp); p.vec3("uSun", sun[0], sun[1], sun[2]); p.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); p.vec3("uSky", sky[0], sky[1], sky[2]); p.vec3("uCam", camX, camY, camZ)
        if (mine.isNotEmpty() && me[15] != 0f) mine.draw(p) { if (it == 0) me else null }; if (his != null && theirs.isNotEmpty()) { val e = motors(); theirs.draw(p) { if (it == 0) his else e.getOrNull(it - 1)?.second } }; for ((l, f) in more) l.draw(p, f)
        glDepthMask(true); glDisable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    }
    /** blood (render/GoreArt) */ val gore = GoreArt()
    fun fx(vp: FloatArray, camX: Float, camY: Float, camZ: Float, night: Float) {
        if (bad || bits.isEmpty()) return; if (fxP == null) try { fxP = Program(FVS, FFS, "gunfx"); fxM = DynMesh(9, intArrayOf(3, 3, 2, 1), fd.size) } catch (e: Throwable) { android.util.Log.e("Venice", "gunfx", e); bad = true; return }
        var o = 0; val a = FloatArray(3); val b = FloatArray(3)
        for (s in bits) { if (o + 54 > fd.size) break; val k = 1f - s.t / s.life; val vx = camX - s.p[0]; val vy = camY - s.p[1]; val vz = camZ - s.p[2]; val vl = max(0.05f, sqrt(vx * vx + vy * vy + vz * vz)); val n = floatArrayOf(vx / vl, vy / vl, vz / vl); val sp = sqrt(s.v[0] * s.v[0] + s.v[1] * s.v[1] + s.v[2] * s.v[2])
            if (s.kind == 0 && sp > 0.01f) { val len = min(sp * 0.018f, 2.4f) + s.w; for (i in 0..2) a[i] = s.v[i] / sp * len; val cx = n[1] * a[2] - n[2] * a[1]; val cy = n[2] * a[0] - n[0] * a[2]; val cz = n[0] * a[1] - n[1] * a[0]; val cl = max(1e-4f, sqrt(cx * cx + cy * cy + cz * cz)); val w = max(s.w, vl * 0.0011f); b[0] = cx / cl * w; b[1] = cy / cl * w; b[2] = cz / cl * w }
            else { val h = max(1e-3f, hypot(n[0], n[1])); val c = cos(s.p[0] * 90f + s.p[1] * 70f); val z = sin(s.p[0] * 90f + s.p[1] * 70f); val rx = -n[1] / h; val ry = n[0] / h; val ux = -n[2] * ry; val uy = n[2] * rx; val uz = n[0] * ry - n[1] * rx; val q = s.w * (if (s.kind == 1) 0.75f + 0.25f * k else 1f); a[0] = (rx * c + ux * z) * q; a[1] = (ry * c + uy * z) * q; a[2] = uz * z * q; b[0] = (-rx * z + ux * c) * q; b[1] = (-ry * z + uy * c) * q; b[2] = uz * c * q }
            val f = if (s.kind == 0) min(1f, k * 1.6f) * (if (s.fall > 5f && s.c[0] < 1f) 0.25f + 0.75f * (1f - night * 0.75f) else 1f) else k * (0.25f + 0.75f * com.blazebaal.venice.ui.Settings.flashes)
            fun v(u: Float, w: Float) { for (i in 0..2) fd[o++] = s.p[i] + a[i] * u + b[i] * w; for (i in 0..2) fd[o++] = s.c[i] * f; fd[o++] = u; fd[o++] = w; fd[o++] = s.kind.toFloat() }
            v(-1f, -1f); v(1f, -1f); v(1f, 1f); v(-1f, -1f); v(1f, 1f); v(-1f, 1f) }
        if (o == 0) return; val p = fxP!!; val m = fxM!!; m.upload(fd, o); glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE); glDepthMask(false); glDisable(GL_CULL_FACE); p.use(); p.mat4("uVP", vp); m.draw(GL_TRIANGLES); glDepthMask(true); glDisable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    }
    /** how fast your boat goes, for what leaves the gun */ object GameSpeed { val v = FloatArray(3); /** this frame's time */ var dt = 0.016f }
    companion object {
        /** half a mark's size: hull, glass, metal [m] */ private val SIZE = floatArrayOf(0.060f, 0.17f, 0.045f); private val ID = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        /** the rack's place aboard: behind the pilot, by the cabin's side */ private val RACK = floatArrayOf(-0.55f, -0.44f, 0.84f)
        private val SPLINTER = floatArrayOf(0.30f, 0.20f, 0.11f); private val CLOTH = floatArrayOf(0.16f, 0.16f, 0.17f); private val SPARK = floatArrayOf(2.6f, 1.5f, 0.5f); private val CHIP = floatArrayOf(0.55f, 0.53f, 0.48f); private val GLASS = floatArrayOf(0.55f, 0.66f, 0.70f); private val WET = floatArrayOf(0.42f, 0.48f, 0.50f); private val DUST = floatArrayOf(0.30f, 0.24f, 0.18f); private val SOOT = floatArrayOf(0.9f, 0.32f, 0.08f)
        private const val FVS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aC; layout(location=2) in vec2 aUv; layout(location=3) in float aK; uniform mat4 uVP; out mediump vec3 vC; out highp vec2 vUv; flat out mediump float vK;
void main() { vC = aC; vUv = aUv; vK = aK; gl_Position = uVP * vec4(aP, 1.0); }
"""
        private const val FFS = """#version 300 es
precision mediump float;
in mediump vec3 vC; in highp vec2 vUv; flat in mediump float vK; out vec4 o;
void main() {
    float a;
    if (vK < 0.5) { a = (1.0 - vUv.y * vUv.y) * smoothstep(-1.0, 0.7, vUv.x) * (1.0 - smoothstep(0.85, 1.0, vUv.x)); }
    else if (vK < 1.5) { highp float r = length(vUv); highp float t = atan(vUv.y, vUv.x); float ray = pow(abs(cos(t * 2.5)), 7.0) * 0.8 + pow(abs(cos(t * 1.5 + 0.8)), 11.0) * 0.6; a = clamp(1.0 - r / (0.28 + 0.72 * ray), 0.0, 1.0); a = a * a * 1.4 + pow(max(0.0, 1.0 - r * 2.6), 2.0) * 2.0; }
    else { float r = clamp(1.0 - length(vUv), 0.0, 1.0); a = r * r * 0.9; }
    o = vec4(vC * a, 1.0);
}
"""
        private const val HVS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=2) in vec3 aA; layout(location=3) in vec4 aK; uniform mat4 uVP; uniform mat4 uM; out highp vec3 vW; out highp vec3 vN; out highp vec3 vA; out highp vec2 vUv; flat out highp vec2 vK;
void main() { vec4 w = uM * vec4(aP, 1.0); vW = w.xyz; vN = mat3(uM) * aN; vA = mat3(uM) * aA; vUv = aK.xy; vK = aK.zw; gl_Position = uVP * w; gl_Position.z -= 0.00005 * gl_Position.w; }
"""
        // Close up it is a hole with a depth: you look down into it, its lip and the chipped coat catch the sun, the cracks are as fine as a
        // hair and never wider than a pixel needs. u runs the way the round flew: at a slant it tore the far lip open.
        private const val HFS = """#version 300 es
precision highp float;
in highp vec3 vW; in highp vec3 vN; in highp vec3 vA; in highp vec2 vUv; flat in highp vec2 vK; uniform vec3 uSun; uniform vec3 uSunCol; uniform vec3 uSky; uniform highp vec3 uCam; out vec4 o;
float h1(float x) { return fract(sin(x * 91.7 + 1.3) * 4375.5); }
float h2(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.55); }
float ns(vec2 p) { vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f); return mix(mix(h2(i), h2(i + vec2(1.0, 0.0)), f.x), mix(h2(i + vec2(0.0, 1.0)), h2(i + vec2(1.0)), f.x), f.y); }
float ring(float t, float s, float n) { float k = t / 6.2831853 * n; float i = floor(k); float f = fract(k); return mix(h1(mod(i, n) + s), h1(mod(i + 1.0, n) + s), f * f * (3.0 - 2.0 * f)); }
// broken, not wavy: straight from corner to corner
float shard(float t, float s, float n) { float k = t / 6.2831853 * n; float i = floor(k); return mix(h1(mod(i, n) + s), h1(mod(i + 1.0, n) + s), fract(k)); }
// a line of half width w, d away, never thinner than the pixel but then fainter
float hair(float d, float w, float px) { float q = max(w, px * 0.6); return (1.0 - smoothstep(q * 0.6, q * 1.4, d)) * min(1.0, w / q); }
void main() {
    float seed = mod(vK.y, 8.0) * 3.7; float slant = step(7.9, vK.y); vec2 uv = vUv; float px = max(length(dFdx(uv)), length(dFdy(uv)));
    vec3 N = normalize(vN); vec3 V = normalize(uCam - vW); vec3 A = normalize(vA - N * dot(vA, N)); vec3 B = cross(N, A); float nv = dot(N, V); if (nv < 0.0 && vK.x != 1.0) discard;
    vec2 lk = -vec2(dot(V, A), dot(V, B)) / max(0.18, abs(nv));      // how the eye's ray slides as it goes in
    uv.x -= slant * 0.10; float r = length(uv); float t = atan(uv.y, uv.x) + 3.1415927; float aa = px * 1.2; vec2 dir = uv / max(r, 1e-4);
    vec3 alb = vec3(0.0); float a = 0.0; vec2 tilt = vec2(0.0); float spec = 0.0; float gloss = 24.0; float shade = 1.0;
    if (vK.x < 0.5) {                 // gelcoat over glass and resin
        float ho = 0.135 + 0.035 * ring(t, seed, 9.0) + slant * 0.05 * max(0.0, dir.x);
        float jag = 0.050 * (ns(uv * 17.0 + seed) - 0.5) + 0.028 * (ns(uv * 44.0 + seed) - 0.5);
        float lam = ho + 0.035 + 0.075 * shard(t, seed + 4.0, 17.0) + jag * 0.8;                             // the laminate, torn
        float big = shard(t, seed + 9.0, 7.0); float chip = lam + 0.035 + 0.30 * big * big + 0.05 * shard(t, seed + 14.0, 23.0) + jag + slant * 0.10 * max(0.0, dir.x);        // where the coat flew off: a flake here, hardly anything there
        float grain = ns(uv * 38.0 + seed); float weave = 0.5 + 0.5 * sin((uv.x + uv.y) * 95.0) * sin((uv.x - uv.y) * 95.0); weave = mix(weave, 0.5, smoothstep(0.012, 0.035, px));
        float inHole = 1.0 - smoothstep(ho - aa, ho + aa, r); float inLam = 1.0 - smoothstep(lam - aa, lam + aa, r); float inChip = 1.0 - smoothstep(chip - aa, chip + aa, r);
        // hair cracks in the coat: a star, and rings between its arms
        float ck = 0.0; for (int i = 0; i < 7; i++) { float fi = float(i); float an = (fi + 0.75 * h1(fi + seed)) * 0.8976; float w = t - an + 0.12 * (ns(vec2(r * 9.0, fi * 7.0 + seed)) - 0.5); float run = 0.42 + 0.5 * h1(fi * 2.7 + seed); ck = max(ck, step(0.0, cos(w)) * hair(abs(sin(w)) * r, 0.0055 * (1.2 - r), px) * (1.0 - smoothstep(run * 0.75, run, r))); }
        float rc = 0.60 + 0.07 * (ring(t, seed + 21.0, 7.0) - 0.5); ck = max(ck, hair(abs(r - rc), 0.004, px) * step(0.45, ring(t, seed + 30.0, 9.0)) * 0.8);
        float smut = (1.0 - smoothstep(0.18, 0.95, r + 0.22 * (ns(uv * 5.0 + seed) - 0.5))) * 0.42;           // the bruise: lead and smoke
        alb = vec3(0.055, 0.052, 0.05); a = max(smut, ck * 0.75); alb = mix(alb, vec3(0.03), ck);
        vec3 bare = mix(vec3(0.60, 0.57, 0.48), vec3(0.74, 0.72, 0.66), grain); vec3 fib = mix(vec3(0.33, 0.28, 0.17), vec3(0.60, 0.53, 0.36), weave * 0.7 + grain * 0.3);
        vec2 fc = floor(uv * 13.0 + seed); vec2 fp = fract(uv * 13.0 + seed) - 0.5; float bit = step(0.80, h2(fc)) * (1.0 - smoothstep(0.62, 0.74, r)) * (1.0 - smoothstep(0.16, 0.16 + px * 14.0, max(abs(fp.x + 0.5 * fp.y), abs(fp.y)) + 0.12 * h2(fc + 3.0))); inChip = max(inChip, bit * 0.9);      // small ones off round it
        alb = mix(alb, bare, inChip); alb = mix(alb, fib, inLam); a = mix(a, 1.0, inChip);
        // the step of the coat's broken edge, the slope of the torn laminate
        float edge = (1.0 - smoothstep(0.0, 0.028 + aa, abs(r - chip))); tilt = -dir * edge * 1.1; tilt += -dir * inLam * (1.0 - inHole) * 1.3; tilt += (vec2(grain, ns(uv.yx * 41.0 + seed)) - 0.5) * 0.7 * inChip; spec = edge * 0.35; shade = mix(1.0, 0.62 + 0.38 * smoothstep(ho, lam, r), inLam);
        if (inHole > 0.0) {           // in: the wall of the skin on the far side from the eye, then the dark
            float wall = length(uv + lk * 0.10); float se = 1.0 - smoothstep(ho * 0.80, ho * 1.10, wall); float ply = 0.5 + 0.5 * sin((wall - ho) * 210.0); vec3 side = mix(vec3(0.20, 0.16, 0.09), vec3(0.42, 0.36, 0.23), ply) * 0.45; vec3 inn = mix(side, vec3(0.002), se); alb = mix(alb, inn, inHole); tilt *= 1.0 - inHole; spec *= 1.0 - inHole; shade = mix(shade, 1.0, inHole); }
    } else if (vK.x < 1.5) {          // a pane
        float ho = 0.040 + 0.012 * shard(t, seed, 9.0); float cru = 0.105 + 0.075 * shard(t, seed + 3.0, 13.0); float ck = 0.0; float gl = 0.0;
        for (int i = 0; i < 13; i++) { float fi = float(i); float an = (fi + 0.85 * h1(fi + seed)) * 0.48332; float w = t - an + (0.16 * (ns(vec2(r * 6.0, fi * 5.0 + seed)) - 0.5)) * smoothstep(0.05, 0.6, r); float run = 0.35 + 0.65 * h1(fi * 3.1 + seed); float l = step(0.0, cos(w)) * hair(abs(sin(w)) * r, 0.0042 * (1.15 - r), px) * (1.0 - smoothstep(run * 0.85, run, r)); ck = max(ck, l); gl = max(gl, l * h1(fi * 5.3 + seed)); }
        // the rings hang from arm to arm: straight, broken
        for (int i = 0; i < 4; i++) { float fi = float(i); float rr = 0.17 + 0.15 * fi + 0.05 * shard(t, seed + 11.0 * fi, 13.0); ck = max(ck, hair(abs(r - rr), 0.0032, px) * step(0.30 + 0.13 * fi, h1(floor(t / 0.48332) + fi * 17.0 + seed)) * 0.85); }
        float inCr = 1.0 - smoothstep(cru - aa, cru + 0.03 + aa, r); float gr = h2(floor(uv * 90.0) + seed); gr = mix(gr, 0.5, smoothstep(0.006, 0.02, px)); float haze = (1.0 - smoothstep(0.10, 0.42, r)) * 0.16;
        alb = mix(vec3(0.62, 0.68, 0.70), vec3(0.88, 0.93, 0.95), gr); a = max(max(ck * 0.85, haze), inCr * (0.72 + 0.26 * gr)); tilt = (vec2(gr, h2(floor(uv.yx * 90.0) + seed)) - 0.5) * 1.6 * inCr + dir * ck * 0.8; spec = 0.9 * max(inCr * gr, ck * (0.35 + gl)); gloss = 40.0;
        float inHole = 1.0 - smoothstep(ho - aa, ho + aa, r); alb = mix(alb, vec3(0.012), inHole); a = mix(a, 0.93, inHole); spec *= 1.0 - inHole;
    } else {                          // sheet metal and an engine's cowling: dented round it, the lip rolled in, the paint flaked
        float ho = 0.20 + 0.018 * ring(t, seed, 7.0) + slant * 0.06 * max(0.0, dir.x); float lip = ho + 0.075; float fl = lip + 0.05 + 0.17 * shard(t, seed + 6.0, 10.0); float inHole = 1.0 - smoothstep(ho - aa, ho + aa, r); float inLip = 1.0 - smoothstep(lip - aa, lip + aa, r); float inFl = 1.0 - smoothstep(fl - aa, fl + aa, r);
        float brush = ns(vec2(t * 26.0, r * 7.0 + seed)); float dent = 1.0 - smoothstep(fl, 0.98, r); alb = vec3(0.03); a = dent * 0.36; alb = mix(alb, mix(vec3(0.34, 0.34, 0.35), vec3(0.56, 0.56, 0.57), brush), inFl); alb = mix(alb, vec3(0.70, 0.69, 0.67) * (0.8 + 0.3 * brush), inLip); a = mix(a, 1.0, inFl);
        tilt = -dir * (dent * 0.35 + inFl * 0.25 + inLip * 0.8) - dir * (1.0 - smoothstep(0.0, 0.02 + aa, abs(r - fl))) * 0.8; spec = inFl * 0.6 + inLip * 0.9; gloss = 30.0;
        if (inHole > 0.0) { float se = 1.0 - smoothstep(ho * 0.72, ho * 1.05, length(uv + lk * 0.07)); alb = mix(alb, mix(vec3(0.16, 0.155, 0.15), vec3(0.002), se), inHole); tilt *= 1.0 - inHole; spec *= 1.0 - inHole; }
    }
    a *= 1.0 - smoothstep(0.90, 1.0, max(abs(vUv.x) / (1.0 + slant * 0.25), abs(vUv.y)));
    if (a < 0.004) discard;
    vec3 n = normalize((nv < 0.0 ? -N : N) + (A * tilt.x + B * tilt.y) * 0.85); float nl = max(0.0, dot(n, uSun)); vec3 H = normalize(uSun + V); float sp = pow(max(0.0, dot(n, H)), gloss) * spec;
    vec3 c = alb * shade * (uSky * (0.75 + 0.25 * n.z) + uSunCol * nl * 0.55) + uSunCol * sp * 0.55 + uSky * spec * 0.10;
    o = vec4(c, clamp(a, 0.0, 1.0));
}
"""
    }
}
