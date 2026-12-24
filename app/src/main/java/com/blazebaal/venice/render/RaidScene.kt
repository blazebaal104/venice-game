// What a robbery looks like (jobs/RaidRun, core/Raid): their boats with everybody in them, the patrols that come to help, the cases in the
// water, the marks for the HUD. A boat is there with its lights and its people, or not at all. The guns and what flies are ArmedScene's.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.PoliceRun
import com.blazebaal.venice.jobs.RaidRun
import kotlin.math.*

class RaidScene(private val ctx: Context) {
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "raid-models").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val made = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>(); @Volatile private var gen = 0
    private val hulls = HashMap<String, HullModel?>(); private var outboard: Mesh? = null; private var crate: Mesh? = null; private var asked = false; private var bad = false; private var idle = 0f; private var time = 0f
    private val xf = Mat4.HullTransform()
    /** a boat in the picture: its frame, the frame of its mesh, how far */
    private inner class Seen(val rd: Raid, val c: Raid.Craft) { val m = FloatArray(16); val hull = FloatArray(16); var d = 0f; var model: HullModel? = null; var helm: Helms.Helm? = null; var turn = 0f; var on = false; val holes = ArrayList<ArmedScene.Hole>() }
    private val boats = ArrayList<Seen>()
    /** somebody in the picture: whose, his body, how he moves */
    private inner class One(val key: Long, val of: Raid.Man?, var at: Seen) { val body = Actor(ctx); lateinit var way: Fighter; val gun = GunHand(); var used = true; var frame = at.m; /** the cuffs hang between his wrists */ var cuffs = false; var clip = 0f }
    /** an officer's launch and his clothes, by who he is (the renderer's) */ var launchOf: (Int) -> FloatArray? = { null }; var dressOf: (Int) -> String? = { null }; private var cuffsM: Mesh? = null; private val links = FloatArray(16); private val arrests = HashMap<Long, Arrest>(); private val seats = arrayOfNulls<Arrest>(4)
    /** how many people of a robbery at once (the renderer's, by how the phone is doing) */ var room = 5
    private val folk = LinkedHashMap<Long, One>()
    private fun load() { if (asked) return; asked = true; val g = gen; worker.execute { readMeshFloats(ctx, "dealer/outboard.mesh")?.let { d -> MeshIndex.prepare(d); made.add { if (g == gen) outboard = Mesh(d) } }; readMeshFloats(ctx, "boats/police/crate.mesh")?.let { d -> MeshIndex.prepare(d); made.add { if (g == gen) crate = Mesh(d) } } } }
    private fun hull(mesh: String): HullModel? { if (mesh in hulls) return hulls[mesh]?.takeIf { it.mesh != null }; hulls[mesh] = null; val g = gen; worker.execute { try { HullModel.load(ctx, mesh)?.let { h -> MeshIndex.prepare(h.data); h.glass?.let { MeshIndex.prepare(it) }; made.add { if (g == gen) { h.upload(); hulls[mesh] = h } } } } catch (e: Throwable) { android.util.Log.e("Venice", "raid hull", e) } }; return null }
    fun release() { if (!asked) return; gen++; made.clear(); hulls.values.forEach { it?.release() }; hulls.clear(); outboard?.release(); outboard = null; crate?.release(); crate = null; cuffsM?.release(); cuffsM = null; arrests.clear(); folk.values.forEach { it.body.release() }; folk.clear(); boats.clear(); asked = false }
    fun lost() { gen++; made.clear(); hulls.clear(); outboard = null; crate = null; cuffsM = null; folk.values.forEach { it.body.dropContext() }; folk.clear(); boats.clear(); asked = false }

    private val cal = java.util.Calendar.getInstance(); private val month = cal.get(java.util.Calendar.MONTH) + 1; private val looks = HashMap<Long, String>()
    private fun look(seed: Int, police: Boolean) = looks.getOrPut(seed * 2L + (if (police) 1 else 0)) { val r = java.util.Random(seed * 131L + 5L); repeat(3) { r.nextInt() }; val l = Casting.look(r, police && r.nextFloat() < 0.35f, 24 + r.nextInt(24), if (police) Casting.Dress.CASUAL else if (r.nextBoolean()) Casting.Dress.WORKER else Casting.Dress.SPORT, month, com.blazebaal.venice.ui.Settings.simple); (if (police) JobRules.uniforms["polizia"]?.on(l) ?: l else l).encode() }

    /** once a frame, before anything is drawn; [guns]: who draws the pistols */
    fun update(dt: Float, camX: Float, camY: Float, guns: ArmedScene?) {
        made.poll()?.invoke(); time += dt; val l = RaidRun.near(camX, camY, 460f); if (bad || l.isEmpty()) { boats.clear(); idle += dt; if (idle > 20f) release(); return }; idle = 0f; load()
        boats.removeAll { s -> l.none { it === s.rd } || s.c.empty }
        for (rd in l) for (c in rd.craft) { if (c.empty) continue; val s = boats.firstOrNull { it.c === c } ?: Seen(rd, c).also { boats.add(it) }; val b = c.boat; s.d = hypot(b.x - camX, b.y - camY)
            xf.set(b.x, b.y, b.z + b.porpZ, b.heading, -(b.pitch + b.porpPitch), b.roll, 1f, 0f, s.m); s.turn += (rd.steer(c) * 1.7f - s.turn) * min(1f, dt * 7f)
            if (c.police) { s.on = s.d < 420f; continue }
            val h = hull(c.spec.mesh); if (h != null && s.model !== h) { s.model = h; val e = h.engines(1); s.helm = Helms.forBoat(c.spec.id, h.centre, e[0], e[2], h.engineScale(c.spec.maxHp / max(1, c.spec.engines))); s.helm?.seat?.copyInto(c.seat); rail(s, h) }
            s.on = h != null && s.d < 440f; xf.set(b.x, b.y, b.z + b.porpZ, b.heading, -(b.pitch + b.porpPitch), b.roll, 1f, h?.centre ?: 0f, s.hull) }
        dent(guns); people(dt, guns)
    }
    /** the rounds that went in: on the hull itself, not on the box the shot is reckoned with; they stay with the boat */
    private fun dent(guns: ArmedScene?) {
        val l = RaidRun.dents; if (l.isEmpty()) return; val g = guns
        if (g != null) for (k in l.takeLast(4)) { val o = floatArrayOf(k[0], k[1], k[2]); val d = floatArrayOf(k[3], k[4], k[5]); var best: FloatArray? = null; var of: Seen? = null; var kind = 0
            for (s in boats) { val h = s.model ?: continue; if (!s.on || abs(hypot(s.c.boat.x - o[0], s.c.boat.y - o[1]) - k[6]) > s.c.len) continue
                RayMesh.hit(h.data, s.hull, o, d, k[6] + 12f)?.let { q -> if (best == null || q[0] < best!![0]) { best = q; of = s; kind = 0 } }; h.glass?.let { RayMesh.hit(it, s.hull, o, d, k[6] + 12f) }?.let { q -> if (best == null || q[0] < best!![0]) { best = q; of = s; kind = 1 } } }
            val q = best ?: continue; g.pierce(of!!.holes, of!!.hull, o, d, q, kind) }
        l.clear()
    }
    /** the boats with holes in them, for ArmedScene.holes */
    fun holed(): List<Pair<List<ArmedScene.Hole>, FloatArray>> = if (boats.none { it.on && it.holes.isNotEmpty() && it.d < 90f }) emptyList() else boats.filter { it.on && it.holes.isNotEmpty() && it.d < 90f }.map { it.holes to it.hull }
    /** who is near enough to be somebody: the nearest first, no more than the phone can carry; he stays himself as long as he is there */
    private fun people(dt: Float, guns: ArmedScene?) {
        for (o in folk.values) { o.used = false; o.cuffs = false }; var room = this.room; hands(dt, guns)
        for (s in boats.sortedBy { it.d }) { if (!s.on || s.d > 95f) continue; val c = s.c; val rd = s.rd
            if (c.police) { val tow = rd.stage == Raid.Stage.TOW && c === rd.tug; if (RaidRun.filming && !tow && rd === RaidRun.raid) continue
                for (i in 0..1) { if (room <= 0) break; if (s.d > 60f && i == 1 && !tow) break; room--; val o = one(rd.id * 1000L + c.n * 10 + i, null, s, rd.seed + c.n * 17 + i, true); val aims = rd.stage <= Raid.Stage.STOPPED && c.shot < 5f; o.way.officer(dt, i == 0, if (i == 0) 0.55f else if (tow) -1.75f else -2.55f, if (i == 0) -0.42f else if (tow) 0.55f else 0.15f, 0.86f, 0.36f, if (i == 0) Pilot.wrap(c.aim - c.boat.heading) else if (tow) PI.toFloat() else Pilot.wrap(c.aim - c.boat.heading), aims, s.turn); if (i == 1 && !tow) before(o, s, dt, aims, aims, Pilot.wrap(c.aim - c.boat.heading)); o.body.update(s.m, o.way.act, dt); if (i == 1 && o.body.ready && !tow) after(o, s, dt, guns) }
                if (tow) { var k = 0; for (m in rd.men) if (m.does == Raid.Does.CUFFED && (m.by == Raid.NPC || rd.patrolOf(m.by) === c) && k < 2 && room > 0) { room--; val o = one(rd.id * 1000L + 500 + m.n, m, s, m.seed, false); o.frame = s.m; o.way.taken(dt, -2.95f, if (k == 0) 0.45f else -0.45f, 0.86f, 0.38f); o.cuffs = true; o.body.update(s.m, o.way.act, dt); k++ } }
                continue }
            val b = c.boat; val men = rd.men.filter { it.craft == c.n && it.does != Raid.Does.GONE && it.does != Raid.Does.TAKEN && it.does != Raid.Does.HOP && !(it.does == Raid.Does.CUFFED && it.by != Raid.NPC) }; if (rd.stage >= Raid.Stage.TOW) continue
            for (m in men) { if (room-- <= 0) break; val o = one(rd.id * 1000L + 500 + m.n, m, s, m.seed, false); o.frame = s.m; val p = rd.spot(m); val mate = men.firstOrNull { it !== m }?.let { rd.spot(it) }; val q = s.helm?.wheel
                o.way.pose(dt, m.does, m.t, p[0], p[1], p[2], Pilot.wrap(m.yaw - b.heading), q, s.turn, if (mate == null) 0.6f else atan2(mate[1] - p[1], mate[0] - p[0])); val fights = m.does == Raid.Does.AIM || m.does == Raid.Does.COVER || m.does == Raid.Does.WAIT || m.does == Raid.Does.RELOAD; if (fights && o.way.armed) before(o, s, dt, m.does == Raid.Does.AIM, true, Pilot.wrap(m.yaw - b.heading), if (m.does == Raid.Does.RELOAD && m.t < 1.65f) m.t else -1f); o.cuffs = m.does == Raid.Does.CUFFED; o.body.update(s.m, o.way.act, dt); if (o.body.ready && (o.way.armed || o.way.drops)) after(o, s, dt, guns) } }
        val i = folk.entries.iterator(); while (i.hasNext()) { val o = i.next().value; if (!o.used) { o.body.release(); i.remove() } }
    }
    /** a place in [b]'s frame as [a]'s sees it (two boats, no scale) */
    private fun into(a: FloatArray, b: FloatArray, x: Float, y: Float, z: Float): FloatArray { val p = FloatArray(3) { b[it] * x + b[4 + it] * y + b[8 + it] * z + b[12 + it] - a[12 + it] }; return FloatArray(3) { a[4 * it] * p[0] + a[4 * it + 1] * p[1] + a[4 * it + 2] * p[2] } }
    private fun heading(a: FloatArray, b: FloatArray) = Pilot.wrap(atan2(b[1], b[0]) - atan2(a[1], a[0]))
    private fun rider(who: Int): Boolean { val w = com.blazebaal.venice.core.net.Wire; val q = com.blazebaal.venice.jobs.CrewRun; if (who == w.me) return q.riding; val c = w.of(who)?.crew ?: return false; return c.isNotEmpty() && q.crews?.crew(c)?.driver != who }
    private fun launch(rd: Raid, by: Int): FloatArray? = rd.patrolOf(by)?.let { p -> boats.firstOrNull { it.c === p }?.m } ?: launchOf(by)
    /** the gunwale over the water amidships, off the hull itself */
    private fun rail(s: Seen, h: HullModel) { val c = s.c; var best = 0f; for (sd in floatArrayOf(1f, -1f)) for (q in floatArrayOf(0.98f, 0.94f, 0.90f, 0.86f)) { val y = sd * q * c.beam / 2f; val m = s.m; val x = -0.6f; val o = FloatArray(3) { m[it] * x + m[4 + it] * y + m[8 + it] * 1.7f + m[12 + it] }; val d = FloatArray(3) { -m[8 + it] }; RayMesh.hit(h.data, s.hull, o, d, 3f)?.let { best = max(best, 1.7f - it[0]) } }; if (best > 0.2f) c.rail = best.coerceIn(0.42f, 1.35f) }
    /** those who are being arrested, with whoever does it; those who change boat; those who sit in handcuffs on a launch: always there, whatever the phone has room for */
    private fun hands(dt: Float, guns: ArmedScene?) {
        for (s in boats) { val c = s.c; val rd = s.rd; if (c.police || !s.on || s.d > 95f || rd.stage >= Raid.Stage.TOW) continue
            for (m in rd.men) { if (m.craft != c.n) continue
                if (m.does == Raid.Does.TAKEN) { val l = launch(rd, m.by) ?: continue; val key = rd.id * 1000L + 500 + m.n; val a = arrests.getOrPut(key) { Arrest(m.seed) }; val at = rd.spot(m); val pt = rd.patrolOf(m.by); val rides = pt == null && !m.mate && rider(m.by)
                    a.pose(m.t, Arrest.Place(at[0], at[2], m.side, c.beam / 2f, c.rail, heading(s.m, l), m.bench, if (pt != null || m.mate || rides) ASTERN else Arrest.WHEEL) { x, y, z -> into(s.m, l, x, y, z) }, time)
                    if (a.splash > 0f && !wet.contains(key)) { wet.add(key); splash(s.m, a.man) }
                    val o = one(key, m, s, m.seed, false); o.frame = s.m; o.cuffs = a.closed > 0; o.body.update(s.m, a.man, dt)
                    val f = one(rd.id * 1000L + 700 + m.n, null, s, if (pt != null) rd.seed + pt.n * 17 + 1 else rd.seed + 991, true); if (pt == null && !m.mate) dressOf(m.by)?.let { f.body.want(it) }; f.frame = s.m; val gun = a.gun
                    if (gun) { val dx = a.man.x - a.officer.x; val dy = a.man.y - a.officer.y; val low = if (a.step >= Arrest.Step.KNEEL || a.step == Arrest.Step.SWIM) 0.75f else 0f; f.gun.before(f.body, a.officer, s.m, atan2(dy, dx), -atan2(low + (a.officer.z - a.man.z), max(0.6f, hypot(dx, dy))), a.raise, Arm.PISTOL, false, dt) }
                    f.body.update(s.m, a.officer, dt); if (gun) f.gun.after(f.body, s.m, dt, guns) }
                else if (m.does == Raid.Does.HOP) { val t = boats.firstOrNull { it.c.n == m.to && it.rd === rd } ?: continue; val key = rd.id * 1000L + 500 + m.n; val h = Hop(m.how); val at = rd.spot(m); val fl = max(0.18f, t.c.seat[2] - 0.46f); val o = one(key, m, s, m.seed, false); o.frame = s.m; val lead = m.nature == Raid.Nature.CHANGE
                    h.pose(m.t, Hop.Place(at[0], at[1], at[2] - (if (at[2] > 0.6f) 0.46f else 0f), c.beam / 2f, c.rail, m.side, heading(s.m, t.m), t.c.beam / 2f, t.c.rail, fl, if (lead) t.c.seat else floatArrayOf(t.c.seat[0] - 1.25f, 0.3f, fl), lead) { x, y, z -> into(s.m, t.m, x, y, z) }, time)
                    if (h.splash > 0f && wet.add(key)) splash(s.m, h.act); o.body.update(s.m, h.act, dt) } } }
        for (rd in boats.map { it.rd }.distinct()) for (m in rd.men) { if (m.does != Raid.Does.CUFFED || m.by == Raid.NPC) continue; val pt = rd.patrolOf(m.by); if (pt != null && rd.stage >= Raid.Stage.TOW && pt === rd.tug || m.by == com.blazebaal.venice.core.net.Wire.me && RaidRun.hides) continue; val l = launch(rd, m.by) ?: continue
            val s = boats.first { it.rd === rd }; val a = seats[m.bench and 3] ?: Arrest.seated(m.bench and 3).also { seats[m.bench and 3] = it }; val o = one(rd.id * 1000L + 500 + m.n, m, s, m.seed, false); o.frame = l; o.cuffs = true; o.body.update(l, a.man, dt) }
        if (folk.isEmpty()) { arrests.clear(); wet.clear() }
    }
    private val wet = HashSet<Long>()
    private fun splash(m: FloatArray, a: Act) { val x = m[0] * a.x + m[4] * a.y + m[12]; val y = m[1] * a.x + m[5] * a.y + m[13]; RaidRun.splashes.add(floatArrayOf(x, y, 0.9f)); com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_SPLASH, 1.2f, x, y) }
    private fun one(key: Long, m: Raid.Man?, s: Seen, seed: Int, police: Boolean): One { val o = folk.getOrPut(key) { One(key, m, s).also { it.way = Fighter(seed); it.body.want(look(seed, police)) } }; o.at = s; o.used = true; return o }
    private val at = FloatArray(3)
    private fun before(o: One, s: Seen, dt: Float, aims: Boolean, low: Boolean, yaw: Float, reload: Float = -1f) { o.gun.before(o.body, o.way.act, s.m, yaw, 0f, if (aims) 1f else 0f, Arm.PISTOL, low, dt, reload) }
    private fun after(o: One, s: Seen, dt: Float, guns: ArmedScene?) { val g = guns ?: return; if (o.way.drops) { val h = o.body.handR; val f = s.m; for (i in 0..2) at[i] = f[i] * h[0] + f[4 + i] * h[1] + f[8 + i] * h[2] + f[12 + i]; g.dropped(at, f[4] * 1.6f, f[5] * 1.6f) } else o.gun.after(o.body, s.m, dt, g) }

    // ---------------------------------------------------------------- drawing
    private val pt = FloatArray(16)
    private fun engine(m: FloatArray, x: Float, y: Float, z: Float, a: Float, k: Float) { val c = cos(a) * k; val s = sin(a) * k; for (i in 0..2) { pt[i] = m[i] * c + m[4 + i] * s; pt[4 + i] = -m[i] * s + m[4 + i] * c; pt[8 + i] = m[8 + i] * k; pt[12 + i] = m[i] * x + m[4 + i] * y + m[8 + i] * z + m[12 + i] }; pt[3] = 0f; pt[7] = 0f; pt[11] = 0f; pt[15] = 1f }
    /** the hulls and the cases, with the generic program; [patrol]: draws a launch at that frame, false when it can't (the traffic's stands in) */
    fun draw(p: Program, reflection: Boolean, camX: Float, camY: Float, t: Float, amp: Float, visible: (Float, Float, Float) -> Boolean, patrol: (FloatArray, Float, Boolean) -> Boolean) {
        if (boats.isEmpty()) return; glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f)
        for (s in boats) { val b = s.c.boat; if (!s.on || s.d > (if (reflection) 70f else 430f) || !visible(b.x, b.y, 7f)) continue
            if (s.c.police) { if (!RaidRun.filming || s.c === s.rd.tug || s.rd !== RaidRun.raid) patrol(s.m, s.d, reflection); continue }
            val h = s.model ?: continue; p.mat4("uModel", s.hull); h.mesh?.draw(); h.glassMesh?.draw(); val ob = outboard ?: continue; val sp = s.c.spec; val e = h.engines(sp.engines); val k = h.engineScale(sp.maxHp / max(1, sp.engines)); val a = if (s.c.burst >= 0f) 0.5f else -s.rd.steer(s.c) * 0.35f; var i = 0; while (i < e.size) { engine(s.hull, e[i], e[i + 1], e[i + 2], a, k); p.mat4("uModel", pt); ob.draw(); i += 3 } }
        if (!reflection) for (o in folk.values) { if (!o.cuffs || !o.body.ready || !visible(o.frame[12], o.frame[13], 5f)) continue; val a = o.body.handL; val b = o.body.handR; var dx = a[0] - b[0]; var dy = a[1] - b[1]; val n = hypot(dx, dy); if (n < 0.02f || n > 0.45f) continue; dx /= n; dy /= n
            val m = cuffsM ?: PoliceKit.cuffs().let { MeshIndex.prepare(it); Mesh(it) }.also { cuffsM = it }; val f = o.frame; for (i in 0..2) { links[i] = f[i] * dy - f[4 + i] * dx; links[4 + i] = f[i] * dx + f[4 + i] * dy; links[8 + i] = f[8 + i]; links[12 + i] = f[i] * (a[0] + b[0]) / 2f + f[4 + i] * (a[1] + b[1]) / 2f + f[8 + i] * ((a[2] + b[2]) / 2f + 0.075f) + f[12 + i] }; links[3] = 0f; links[7] = 0f; links[11] = 0f; links[15] = 1f; p.mat4("uModel", links); m.draw() }
        val cr = crate; if (cr != null && !reflection) { var last: Raid? = null; for (s in boats) { if (s.rd === last) continue; last = s.rd; for (c in s.rd.cases) { if (c.got || hypot(c.x - camX, c.y - camY) > 200f) continue; val z = Waves.height(c.x, c.y, t, amp) + (if (c.t < 0.45f) 0.9f - 4.5f * c.t * c.t else -0.10f); val a = c.n * 1.3f + c.t * 0.05f; val ro = 0.10f * sin(t * 1.4f + c.n); val cy = cos(a); val sy = sin(a); val q = cos(ro); val w = sin(ro)
            pt[0] = cy; pt[1] = sy; pt[2] = 0f; pt[3] = 0f; pt[4] = -sy * q; pt[5] = cy * q; pt[6] = w; pt[7] = 0f; pt[8] = sy * w; pt[9] = -cy * w; pt[10] = q; pt[11] = 0f; pt[12] = c.x; pt[13] = c.y; pt[14] = z; pt[15] = 1f; p.mat4("uModel", pt); cr.draw() } } }
    }
    fun people(vp: FloatArray, sunDir: FloatArray, sun: FloatArray, sky: FloatArray, cam: FloatArray, w: Float, visible: (Float, Float, Float) -> Boolean) {
        if (bad) return; try { for (o in folk.values) if (o.body.ready && visible(o.frame[12], o.frame[13], 5f)) o.body.draw(vp, false, sunDir, sun, sky, cam, 1f) } catch (e: Throwable) { android.util.Log.e("Venice", "raid people", e); bad = true }
        // the marks, for the HUD
        val on = RaidRun.raid; val l = ArrayList<RaidRun.Mark>(4); if (on != null) for (s in boats) { val c = s.c; if (s.rd !== on || c.police || on.men.none { it.craft == c.n && !it.out }) continue; val x = c.boat.x; val y = c.boat.y; val z = 2.4f; val q = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]; if (q < 1f) continue; val men = on.men.filter { it.craft == c.n && !it.out }
            l.add(RaidRun.Mark((vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / q * 0.5f + 0.5f, 0.5f - (vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / q * 0.5f, s.d, if (men.all { it.does == Raid.Does.HANDS }) 2 else if (c.burst >= 0f) 1 else 0, c.motor, abs(c.boat.surge) * 3.6f)) }; RaidRun.marks = l
    }
    /** theirs unless they hide; the blue lamps of the patrols by day too */
    fun lights(n: NavLights, k: Float) {
        for (s in boats) { if (!s.on) continue; val m = s.m; val c = s.c; fun glow(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, q: Float) = n.light(m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14], r, g, b, q)
            if (c.police) { val t = (time * 1.9f + c.n * 0.37f) % 1f; val w = 0.75f + 0.55f * k; if (t < 0.09f || t in 0.16f..0.25f || t in 0.32f..0.38f) glow(PoliceScene.BAR_X, 0.40f, PoliceScene.BAR_Z, 0.12f * w, 0.34f * w, 1.5f * w, 0.32f); if (t in 0.5f..0.59f || t in 0.66f..0.75f || t in 0.82f..0.88f) glow(PoliceScene.BAR_X, -0.40f, PoliceScene.BAR_Z, 0.12f * w, 0.34f * w, 1.5f * w, 0.32f); if (k > 0f) { glow(3.08f, 0.83f, 1.06f, k, 0.08f * k, 0.05f * k, 0.09f); glow(3.08f, -0.83f, 1.06f, 0.06f * k, 0.9f * k, 0.35f * k, 0.09f) } }
            else if (k > 0f && !c.dark && !c.spare && c.burst < 0f) { val x = c.len * 0.40f; glow(x, 0.45f, 0.85f, k, 0.08f * k, 0.05f * k, 0.08f); glow(x, -0.45f, 0.85f, 0.06f * k, 0.9f * k, 0.35f * k, 0.08f); glow(-c.len * 0.40f, 0f, 1.15f, 0.9f * k, 0.85f * k, 0.7f * k, 0.08f) } }
    }
    /** the line from the patrol to the boat it tows: the patrol's frame, the bow it is made fast to */
    inline fun rope(f: (FloatArray, Float, Float, Float) -> Unit) { for (s in tows()) f(s.first, s.second[0], s.second[1], s.second[2]) }
    fun tows(): List<Pair<FloatArray, FloatArray>> { var o: ArrayList<Pair<FloatArray, FloatArray>>? = null; for (s in boats) if (s.rd.stage == Raid.Stage.TOW && s.c === s.rd.tug && s.on) { val p = s.rd.prize ?: continue; val q = boats.firstOrNull { it.c === p } ?: continue; if (o == null) o = ArrayList(1); val x = p.len * 0.45f; o.add(s.m to FloatArray(3) { q.m[it] * x + q.m[8 + it] * 0.72f + q.m[12 + it] }) }; return o ?: emptyList() }
    /** engines that smoke: x, y, z, their speed */
    inline fun smokes(f: (Float, Float, Float, Float, Float) -> Unit) { for (rd in RaidRun.near(0f, 0f, 1e9f)) for (c in rd.craft) if (!c.police && !c.empty && c.motor < 0.6f && rd.stage < Raid.Stage.TOW) { val q = rd.motorAt(c); f(q[0], q[1], q[2] + 0.4f, cos(c.boat.heading) * c.boat.surge, sin(c.boat.heading) * c.boat.surge) } }
    /** poses for the wakes and the spray: x, y, heading, -, speed, 0 people */
    fun poses(f: (Int, Raid.Craft) -> Unit) { for (s in boats) if (s.on) f(990100 + (s.rd.id % 50) * 10 + s.c.n, s.c) }
    private companion object { /** where whoever is no driver stands on a launch */ val ASTERN = floatArrayOf(-1.95f, 0f) }
}
