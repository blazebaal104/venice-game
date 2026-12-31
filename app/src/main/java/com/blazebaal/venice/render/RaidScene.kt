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
    private inner class Seen(val rd: Raid, val c: Raid.Craft) { val m = FloatArray(16); val hull = FloatArray(16); var d = 0f; var model: HullModel? = null; var helm: Helms.Helm? = null; var turn = 0f; fun turnOf() = c.boat.heading; /** its hull was drawn in the last picture: nobody stands where there is no boat */ var shown = false; var on = false; val holes = ArmedScene.Marks(); /** its own paint */ var paint: BoatLook? = null; var mods: BoatMods? = null }
    private val boats = ArrayList<Seen>()
    /** somebody in the picture: whose, his body, how he moves */
    private inner class One(val key: Long, val of: Raid.Man?, var at: Seen) { val body = Actor(ctx); lateinit var way: Fighter; val gun = GunHand(); var used = true; /** through the station's door */ var gone = false; var frame = at.m; /** the cuffs hang between his wrists */ var cuffs = 0; var clip = 0f; /** which boat he is on now */ private var on: Any? = null; private val was = FloatArray(16)
        /** he belongs to this boat's frame from now on: on a change he stays where he stands */ fun aboard(k: Any, m: FloatArray) { if (on != null && on != k) body.reframe(was, m); on = k; frame = m; m.copyInto(was) } }
    /** an officer's launch and his clothes, by who he is (the renderer's) */ var launchOf: (Int) -> FloatArray? = { null }; var dressOf: (Int) -> String? = { null }; private val irons = CuffArt(); private val faults = Faults { w, e -> android.util.Log.e("Venice", "raid $w", e); com.blazebaal.venice.StartLog.fault(ctx, "raid $w", e) }; private val arrests = HashMap<Long, Arrest>(); private val seats = arrayOfNulls<Arrest>(4)
    /** how many people of a robbery at once (the renderer's, by how the phone is doing) */ var room = 5
    private val folk = LinkedHashMap<Long, One>()
    private fun load() { if (asked) return; asked = true; val g = gen; worker.execute { readMeshFloats(ctx, "dealer/outboard.mesh")?.let { d -> MeshIndex.prepare(d); made.add { if (g == gen) { motorData = d; outboard = Mesh(d) } } }; readMeshFloats(ctx, "boats/police/crate.mesh")?.let { d -> MeshIndex.prepare(d); made.add { if (g == gen) crate = Mesh(d) } } } }
    private fun hull(mesh: String): HullModel? { if (mesh in hulls) return hulls[mesh]?.takeIf { it.mesh != null }; hulls[mesh] = null; val g = gen; worker.execute { try { HullModel.load(ctx, mesh)?.let { h -> MeshIndex.prepare(h.data); h.glass?.let { MeshIndex.prepare(it) }; made.add { if (g == gen) { h.upload(); hulls[mesh] = h } } } } catch (e: Throwable) { android.util.Log.e("Venice", "raid hull", e) } }; return null }
    fun release() { if (!asked) return; gen++; made.clear(); hulls.values.forEach { it?.release() }; hulls.clear(); outboard?.release(); outboard = null; crate?.release(); crate = null; irons.release(); amb?.release(); amb = null; cares.clear(); lying.clear(); arrests.clear(); folk.values.forEach { it.body.release() }; folk.clear(); boats.forEach { it.holes.release() }; boats.clear(); asked = false }
    /** everything of [rd] near by is loaded and posed: its boats, its people */ fun ready(rd: Raid): Boolean { val b = boats.filter { it.rd === rd }; return b.isNotEmpty() && b.all { it.c.police || it.model != null } && rd.men.all { m -> folk[rd.id * 1000L + 500 + m.n]?.body?.ready == true } }
    fun lost() { gen++; made.clear(); hulls.clear(); outboard = null; crate = null; irons.lost(); amb?.dropContext(); amb = null; folk.values.forEach { it.body.dropContext() }; folk.clear(); boats.clear(); asked = false }

    private val cal = java.util.Calendar.getInstance(); private val month = cal.get(java.util.Calendar.MONTH) + 1; private val looks = HashMap<Long, String>()
    private fun look(seed: Int, police: Boolean): String = looks.getOrPut(seed * 2L + (if (police) 1 else 0)) { val r = java.util.Random(seed * 131L + 5L); repeat(3) { r.nextInt() }; val l = Casting.look(r, police && r.nextFloat() < 0.35f, 24 + r.nextInt(24), if (police) Casting.Dress.CASUAL else if (r.nextBoolean()) Casting.Dress.WORKER else Casting.Dress.SPORT, month, com.blazebaal.venice.ui.Settings.simple); (if (police) JobRules.uniforms["polizia"]?.on(l) ?: l else l).encode() }

    /** once a frame, before anything is drawn; [guns]: who draws the pistols */
    fun update(dt: Float, camX: Float, camY: Float, guns: ArmedScene?) {
        made.poll()?.invoke(); time += dt; val l = RaidRun.near(camX, camY, 460f); if (bad || l.isEmpty()) { boats.clear(); /* no boat, no people: nobody stays standing over the water */ if (folk.isNotEmpty()) { folk.values.forEach { it.body.release() }; folk.clear(); arrests.clear(); wet.clear() }; idle += dt; if (idle > 20f) release(); return }; idle = 0f; load()
        boats.removeAll { s -> (l.none { it === s.rd } || s.c.empty).also { if (it) { s.paint?.release(); s.holes.release() } } }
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
        if (g != null) for (k in l.takeLast(4)) { val o = floatArrayOf(k[0], k[1], k[2]); val d = floatArrayOf(k[3], k[4], k[5]); val into = ArrayList<ArmedScene.Piece>()
            for (s in boats) { val h = s.model ?: continue; if (!s.on || abs(hypot(s.c.boat.x - o[0], s.c.boat.y - o[1]) - k[6]) > s.c.len) continue
                into.add(ArmedScene.Piece(s.holes, h.data, 12, s.hull, 0)); h.glass?.let { if (it.isNotEmpty()) into.add(ArmedScene.Piece(s.holes, it, 12, s.hull, 1)) }; motorData?.let { m -> for (i in 0 until min(3, s.c.spec.engines)) motorAt(s, i)?.let { into.add(ArmedScene.Piece(s.holes, m, 12, it, 2, i + 1)) } } }
            if (into.isNotEmpty()) g.shot(into, o, d, k[6] + 12f) { _, _, _ -> } }
        l.clear()
    }
    /** the boats with holes in them, for ArmedScene.holes */
fun holed(): List<Pair<ArmedScene.Marks, (Int) -> FloatArray?>> = if (boats.none { it.on && it.holes.isNotEmpty() && it.d < 90f }) emptyList() else boats.filter { it.on && it.holes.isNotEmpty() && it.d < 90f }.map { b -> b.holes to { n: Int -> if (n == 0) b.hull else motorAt(b, n - 1) } }
    private var motorData: FloatArray? = null
    /** where one of its engines hangs, as it is drawn */
    private fun motorAt(s: Seen, i: Int): FloatArray? { val h = s.model ?: return null; val sp = s.c.spec; val e = h.engines(sp.engines); if (i * 3 + 2 >= e.size) return null; engine(s.hull, e[i * 3], e[i * 3 + 1], e[i * 3 + 2], if (s.c.burst >= 0f) 0.5f else -s.rd.steer(s.c) * 0.35f, h.engineScale(sp.maxHp / max(1, sp.engines))); return pt.copyOf() }
    /** who is near enough to be somebody: the nearest first, no more than the phone can carry; he stays himself as long as he is there */
    // ---- the ambulance that comes for somebody who was shot (core/Raid.medic, core/Medevac)
    private var amb: AmbulanceArt? = null; private var ambIdle = 0f; private val cares = HashMap<Int, Medevac>(); /** whoever lies there, and since when: the patch under him */ private val lying = HashMap<Long, Float>()
    private fun medicLook(seed: Int) = looks.getOrPut(seed * 2L + 7_000_000_000L) { val r = java.util.Random(seed * 77L + 3L); repeat(3) { r.nextInt() }; val l = Casting.look(r, r.nextFloat() < 0.4f, 26 + r.nextInt(22), Casting.Dress.CASUAL, month, com.blazebaal.venice.ui.Settings.simple); (JobRules.uniforms["ambulanza"]?.on(l) ?: l).encode() }
    private fun medics(s: Seen, dt: Float) {
        val c = s.c; val rd = s.rd; val art = amb ?: AmbulanceArt(ctx).also { amb = it; it.warm(); it.engine = 2; it.medical = 1 }; ambIdle = 0f; val t = c.burst; val own = rd.patrolId(c.n); art.flashing = true; art.wheel = s.turn
        for (i in 0..1) { val key = rd.id * 1000L + c.n * 10 + i; val o = one(key, null, s, rd.seed + c.n * 17 + i, true); o.body.want(medicLook(rd.seed + c.n * 5 + i)); o.aboard(c, s.m) }
        val o0 = folk[rd.id * 1000L + c.n * 10]!!; val o1 = folk[rd.id * 1000L + c.n * 10 + 1]!!
        val m = rd.men.filter { it.does == Raid.Does.DOWN && (it.by == 0 && t >= 0f || it.by == own) }.let { l -> if (t >= 0f) l.filter { it.by == 0 }.minByOrNull { q -> val k = rd.craft[q.craft].boat; hypot(k.x - c.boat.x, k.y - c.boat.y) } else l.lastOrNull() }
        val v = cares.getOrPut(rd.id * 16 + c.n) { Medevac() }; art.medevac = v
        if (m == null || t < 0f && m.by != own) { v.pose(0f, AmbBoat.GATE_X, 1.6f, 0.36f, 0f, 1f, 0.8f); o0.way.act.let { a -> a.body = Act.Body.STAND }; v.a.x = AmbBoat.AFT - 0.55f; v.a.y = 0.35f; v.a.z = AmbBoat.SOLE; v.a.yaw = 0f; v.b.x = AmbBoat.AFT - 0.85f; v.b.y = -0.30f; v.b.z = AmbBoat.SOLE; v.b.yaw = 0.2f; v.a.clip = null; v.b.clip = null; o0.body.update(s.m, v.a, dt); o1.body.update(s.m, v.b, dt); return }
        val k = rd.craft[m.craft]; val km = boats.firstOrNull { it.c === k }?.m; val at = rd.spot(m); val p = if (km == null || m.by == own) floatArrayOf(AmbBoat.GATE_X, 1.8f, 0.36f) else into(s.m, km, at[0], at[1], at[2]); val turn = if (km == null) 0f else heading(s.m, km)
        // (he fell on his back away from where he was facing)
        v.pose(if (m.by == own) Medevac.DONE else t, p[0], p[1], p[2], Pilot.wrap(m.yaw - k.boat.heading + turn), if (p[1] >= 0f) 1f else -1f, max(k.rail, 0.86f)); o0.body.update(s.m, v.a, dt); o1.body.update(s.m, v.b, dt)
        if (v.has || m.by == own) { val o = one(rd.id * 1000L + 500 + m.n, m, s, m.seed, false); o.cuffs = 0; o.aboard(c, s.m); o.body.update(s.m, v.man, dt) }
    }
    /** somebody of theirs who is in the ambulance's hands: not where he fell any more */ private fun cared(rd: Raid, m: Raid.Man): Boolean = m.does == Raid.Does.DOWN && (m.by <= -10 || rd.craft.any { it.medic && !it.empty && it.burst >= Medevac.KNEEL && cares[rd.id * 16 + it.n]?.has == true && hypot(it.boat.x - rd.craft[m.craft].boat.x, it.boat.y - rd.craft[m.craft].boat.y) < 14f })
    /** the ambulance's glass, over the people */ fun glass(vp: FloatArray, cam: FloatArray, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, night: Float) { if (boats.any { it.c.medic && it.on && it.d < 160f }) amb?.glass(vp, cam, sun, sunCol, sky, night) }
    /** dark patches under those who were hit, for [g] */
    fun pools(g: GoreArt) { g.pools.clear(); for (s in boats) { if (!s.on || s.d > 60f || s.c.police) continue; for (m in s.rd.men) { if (m.craft != s.c.n || m.does != Raid.Does.DOWN) continue; val k = s.rd.id * 1000L + m.n; val t = lying.getOrDefault(k, 0f); val e = ((t - 1.2f) / 9f).coerceIn(0f, 1f); if (e <= 0f) continue; val at = s.rd.spot(m); val r = 0.10f + 0.24f * sqrt(e); val y = Pilot.wrap(m.yaw - s.c.boat.heading); val x0 = at[0] - cos(y) * 0.45f; val y0 = at[1] - sin(y) * 0.45f; val q = s.m
        g.pools.add(FloatArray(10).also { o -> for (i in 0..2) { o[i] = q[i] * x0 + q[4 + i] * y0 + q[8 + i] * (at[2] + 0.014f) + q[12 + i]; o[3 + i] = q[i] * r; o[6 + i] = q[4 + i] * r * 0.8f }; o[9] = min(1f, e * 3f) }) } } }
    private fun people(dt: Float, guns: ArmedScene?) {
        for (s in boats) for (m in s.rd.men) if (m.craft == s.c.n && m.does == Raid.Does.DOWN) lying.merge(s.rd.id * 1000L + m.n, dt) { a, b -> a + b }; if (boats.isEmpty()) lying.clear()
        if (amb != null && boats.none { it.c.medic }) { ambIdle += dt; if (ambIdle > 12f) { amb?.release(); amb = null; cares.clear() } }
        for (o in folk.values) { o.used = false; o.cuffs = 0 }; var room = this.room; hands(dt, guns)
        for (s in boats.sortedBy { it.d }) { if (!s.on || s.d > 95f) continue; val c = s.c; val rd = s.rd
            val j = RaidRun.tows?.job(rd.id)?.takeIf { it.raid === rd }; if (j != null) { j.of(c.n)?.let { (w, k) -> journey(s, j, w, k, dt) }; continue }
            if (c.medic) { medics(s, dt); continue }
            if (c.police) {
                for (i in 0..1) { if (room <= 0) break; if (s.d > 60f && i == 1) break; room--; val o = one(rd.id * 1000L + c.n * 10 + i, null, s, rd.seed + c.n * 17 + i, true); o.aboard(c, s.m); val aims = rd.stage <= Raid.Stage.STOPPED && c.shot < 5f; o.way.officer(dt, i == 0, if (i == 0) 0.55f else -2.55f, if (i == 0) -0.42f else 0.15f, 0.86f, 0.36f, Pilot.wrap(c.aim - c.boat.heading), aims, s.turn); if (i == 1) before(o, s, dt, aims, aims, Pilot.wrap(c.aim - c.boat.heading)); o.body.update(s.m, o.way.act, dt); if (i == 1 && o.body.ready) after(o, s, dt, guns) }
                continue }
            val b = c.boat; val men = rd.men.filter { it.craft == c.n && it.does != Raid.Does.GONE && it.does != Raid.Does.TAKEN && it.does != Raid.Does.HOP && !(it.does == Raid.Does.CUFFED && it.by != Raid.NPC) && !cared(rd, it) };
            for (m in men) { if (room-- <= 0) break; val o = one(rd.id * 1000L + 500 + m.n, m, s, m.seed, false); o.aboard(s.c, s.m); val p = rd.spot(m); val mate = men.firstOrNull { it !== m }?.let { rd.spot(it) }; val q = s.helm?.wheel
                o.way.wound = m.wound; o.way.from = m.from; o.way.pose(dt, m.does, m.t, p[0], p[1], p[2], Pilot.wrap(m.yaw - b.heading), q, s.turn, if (mate == null) 0.6f else atan2(mate[1] - p[1], mate[0] - p[0])); val fights = m.does == Raid.Does.AIM || m.does == Raid.Does.COVER || m.does == Raid.Does.WAIT || m.does == Raid.Does.RELOAD; if (fights && o.way.armed) before(o, s, dt, m.does == Raid.Does.AIM, true, Pilot.wrap(m.yaw - b.heading), if (m.does == Raid.Does.RELOAD && m.t < 1.65f) m.t else -1f); o.cuffs = if (m.does == Raid.Does.CUFFED) 2 else 0; o.body.update(s.m, o.way.act, dt); if (o.body.ready && (o.way.armed || o.way.drops)) after(o, s, dt, guns) } }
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
    /** the launch you are on has just gone up */ var blown = false
    private fun hands(dt: Float, guns: ArmedScene?) {
        for (s in boats) { val c = s.c; val rd = s.rd; if (c.police || !s.on || s.d > 95f || rd.stage >= Raid.Stage.TOW && RaidRun.tows?.job(rd.id) != null) continue
            for (m in rd.men) { if (m.craft != c.n) continue
                if (m.does == Raid.Does.TAKEN) { val l = launch(rd, m.by) ?: continue; val key = rd.id * 1000L + 500 + m.n; val a = arrests.getOrPut(key) { Arrest(m.seed) }; val at = rd.spot(m); val pt = rd.patrolOf(m.by); val rides = pt == null && !m.mate && rider(m.by)
                    a.pose(m.t, Arrest.Place(at[0], at[2], m.side, c.beam / 2f, c.rail, heading(s.m, l), RaidRun.benchOf(rd.id, m), if (pt != null || m.mate || rides) ASTERN else Arrest.WHEEL) { x, y, z -> into(s.m, l, x, y, z) }, time)
                    if (a.splash > 0f && !wet.contains(key)) { wet.add(key); splash(s.m, a.man) }
                    val o = one(key, m, s, m.seed, false); o.aboard(s.c, s.m); o.cuffs = a.closed; o.body.update(s.m, a.man, dt)
                    val f = one(rd.id * 1000L + 700 + m.n, null, s, if (pt != null) rd.seed + pt.n * 17 + 1 else rd.seed + 991, true); if (pt == null && !m.mate) dressOf(m.by)?.let { f.body.want(it) }; f.aboard(s.c, s.m); val gun = a.gun
                    if (gun) { val dx = a.man.x - a.officer.x; val dy = a.man.y - a.officer.y; val low = if (a.step >= Arrest.Step.KNEEL || a.step == Arrest.Step.SWIM) 0.75f else 0f; f.gun.before(f.body, a.officer, s.m, atan2(dy, dx), -atan2(low + (a.officer.z - a.man.z), max(0.6f, hypot(dx, dy))), a.raise, Arm.PISTOL, false, dt) }
                    if (o.body.ready) o.body.bodyNow?.let { a.touch(it) }; f.body.update(s.m, a.officer, dt); if (gun) f.gun.after(f.body, s.m, dt, guns) }
                else if (m.does == Raid.Does.HOP) { val t = boats.firstOrNull { it.c.n == m.to && it.rd === rd } ?: continue; val key = rd.id * 1000L + 500 + m.n; val h = Hop(m.how); val at = rd.spot(m); val fl = max(0.18f, t.c.seat[2] - 0.46f); val o = one(key, m, s, m.seed, false); o.aboard(s.c, s.m); val lead = m.nature == Raid.Nature.CHANGE
                    h.pose(m.t, Hop.Place(at[0], at[1], at[2] - (if (at[2] > 0.6f) 0.46f else 0f), c.beam / 2f, c.rail, m.side, heading(s.m, t.m), t.c.beam / 2f, t.c.rail, fl, if (lead) t.c.seat else floatArrayOf(t.c.seat[0] - 1.25f, 0.3f, fl), lead) { x, y, z -> into(s.m, t.m, x, y, z) }, time)
                    if (h.splash > 0f && wet.add(key)) splash(s.m, h.act); o.body.update(s.m, h.act, dt) } } }
        for (rd in boats.map { it.rd }.distinct()) for (m in rd.men) { if (m.does != Raid.Does.CUFFED || m.by == Raid.NPC) continue; com.blazebaal.venice.jobs.StationRun.let { sr -> sr.seen.firstOrNull { it.raid == rd.id && it.man == m.n }?.let { if (it.look.isEmpty()) it.look = m.look.ifEmpty { look(m.seed, false) } } }; if (com.blazebaal.venice.jobs.StationRun.keeps(rd.id, m.n)) continue; val pt = rd.patrolOf(m.by); val job = RaidRun.tows?.job(rd.id)?.takeIf { it.raid === rd }; if (job != null && (pt != null || m.n in job.off) || m.by == com.blazebaal.venice.core.net.Wire.me && RaidRun.hides || blown && m.by in RaidRun.aboardWith(com.blazebaal.venice.core.net.Wire.me)) continue; val l = launch(rd, m.by) ?: continue
            val s = boats.first { it.rd === rd }; val be = RaidRun.benchOf(rd.id, m); val a = seats[be] ?: Arrest.seated(be).also { seats[be] = it }; val o = one(rd.id * 1000L + 500 + m.n, m, s, m.seed, false); o.aboard(m.by, l); o.cuffs = 2; o.body.update(l, a.man, dt) }
        if (folk.isEmpty()) { arrests.clear(); wet.clear(); fetches.clear() }
    }
    // ---- on the way to the station (core/Convoy): the crew, whoever they bring, and the walk in
    private val sites = Array(Station.sites.size) { i -> val q = Station.sites[i]; val c = cos(q.rot); val n = sin(q.rot); floatArrayOf(c, n, 0f, 0f, -n, c, 0f, 0f, 0f, 0f, 1f, 0f, q.x, q.y, 0f, 1f) }
    private val ashore = HashMap<Long, Ashore>(); private val lead = Arrest(1, 0)
    /** somebody is collected from a quay on the way (core/Fetch) */
    private class Fetched(w: WorldMap, d: FloatArray) { val f = Fetch(w, d); var man: One? = null; private val a = FloatArray(16); private val b = FloatArray(16)
        fun mix(m: FloatArray, g: GoAshore, k: Float = g.ground): FloatArray { g.frame(a); for (i in 0..15) b[i] = m[i] + (a[i] - m[i]) * k; return b } }
    private val fetches = HashMap<Int, Fetched>()
    private fun journey(s: Seen, j: com.blazebaal.venice.core.net.Tows.Job, w: Convoy, k: Int, dt: Float) {
        val rd = s.rd; val c = s.c; val t = w.time(com.blazebaal.venice.core.net.Wire.now()); val f = w.file; val walkers = ArrayList<Boarding>()
        fun goes(i: Int, o: One, sx: Float, sy: Float, tied: Boolean): Boolean {
            if (i < 0 || t < w.rises(i)) return false; val key = o.key; val st = Station.sites[w.site]; val a = ashore.getOrPut(key) { val p = FloatArray(3) { s.m[it] * sx + s.m[4 + it] * sy + s.m[8 + it] * 0.36f + s.m[12 + it] }; val dx = p[0] - st.x; val dy = p[1] - st.y; val cs = cos(st.rot); val sn = sin(st.rot); val floor = if (k == 0) Boarding.SOLE else 0.36f
                Ashore(w.wayIn(k)!!, dx * cs + dy * sn, -dx * sn + dy * cs, floor, Pilot.wrap(s.turnOf() - st.rot), StationLife.leafY(st), tied) }
            o.aboard("site${w.site}", sites[w.site]); a.update(dt, t - w.rises(i), o.body.bodyNow); if (a.inside) { o.gone = true; return true }; walkers.add(a.walk)
            if (!tied && i > 0) { val p = folk[rd.id * 1000L + 500 + f[i - 1][0]]; if (p != null && !p.gone && p.body.ready) p.body.bodyNow?.let { lead.lead(it, a.act) } }
            o.body.update(sites[w.site], a.act, dt); return true }
        val fe = if (k == 0 && w.stop.isNotEmpty() && t > w.there && t < w.laid + w.wait) fetches.getOrPut(rd.id) { Fetched(RaidRun.tows!!.world, w.stop) } else null; val ft = fe?.f; if (ft != null) { val fr = if (t >= w.laid) { ft.update(t - w.laid, fe.man?.body?.bodyNow); fe.mix(s.m, ft.go) } else { ft.update(0f, fe.man?.body?.bodyNow); fe.mix(s.m, ft.go, 1f) }
            rd.men.firstOrNull()?.let { m -> val o = one(rd.id * 1000L + 500 + m.n, m, s, m.seed, false); fe.man = o; o.cuffs = 2; o.aboard("quay", fr); o.body.update(fr, ft.man, dt); if (o.body.ready) com.blazebaal.venice.jobs.SceneRun.fetched.add(rd.id) } }
        if (k == 0) for (i in 0..1) { if (i == 0 && ft != null && t >= w.laid) { val o = one(rd.id * 1000L + c.n * 10, null, s, rd.seed + c.n * 17, true); val fr = fe!!.mix(s.m, ft.go); o.aboard("wheel", fr); if (ft.him.step == Custody.Step.WALK) fe.man?.body?.bodyNow?.let { lead.lead(it, ft.officer) }; o.body.update(fr, ft.officer, dt); continue }; val o = one(rd.id * 1000L + c.n * 10 + i, null, s, rd.seed + c.n * 17 + i, true); if (o.gone) continue; if (t < w.moored) o.aboard(c, s.m); val x = if (i == 0) 0.55f else -1.75f; val y = if (i == 0) -0.42f else 0.62f
            if (i == 1 && goes(f.indexOfFirst { it[0] == -1 }, o, x, y, false)) continue; val h = c.boat.yawRate; s.turn += ((h * 2.2f).coerceIn(-1.4f, 1.4f) - s.turn) * min(1f, dt * 3f); val look = if (i == 0) (h * 1.2f).coerceIn(-0.6f, 0.6f) else if (w.prizes.isEmpty() || t > w.arrives) 0.4f * sin(time * 0.3f) else PI.toFloat() + 0.25f * sin(time * 0.4f); o.way.officer(dt, i == 0, x, y, 0.86f, 0.36f, look, false, s.turn); if (i == 1) { o.way.act.clip = Mocap.clip("idle"); o.way.act.clipT = time }; o.body.update(s.m, o.way.act, dt) }
        if (k == 0 && w.stop.isNotEmpty() && t < w.laid + w.wait) return
        for (m in rd.men) { val q = w.men.firstOrNull { it[0] == m.n && it[1] == k } ?: continue; val o = one(rd.id * 1000L + 500 + m.n, m, s, m.seed, false); if (o.gone) continue; o.cuffs = 2; if (t < w.moored) { if (k == 0) o.aboard(m.by, s.m) else o.aboard(c, s.m) }
            val b = Arrest.bench(m.bench); val p = rd.spot(m); if (goes(f.indexOfFirst { it === q || it[0] == m.n }, o, if (k == 0) b[0] + 0.42f else p[0], if (k == 0) b[1] else p[1], true)) continue
            if (k == 0) { val a = seats[m.bench and 3] ?: Arrest.seated(m.bench and 3).also { seats[m.bench and 3] = it }; o.body.update(s.m, a.man, dt) } else { o.way.pose(dt, Raid.Does.CUFFED, m.t, p[0], p[1], p[2], 0f, null, 0f, 0.6f); o.body.update(s.m, o.way.act, dt) } }
        if (w.site >= 0) com.blazebaal.venice.jobs.StationRun.life?.let { l -> if (l.site === Station.sites[w.site] && (walkers.isNotEmpty() || k == 0)) l.guests = if (k == 0) walkers else l.guests + walkers }
    }
    private val wet = HashSet<Long>()
    private fun splash(m: FloatArray, a: Act) { val x = m[0] * a.x + m[4] * a.y + m[12]; val y = m[1] * a.x + m[5] * a.y + m[13]; RaidRun.splashes.add(floatArrayOf(x, y, 0.9f)); com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_SPLASH, 1.2f, x, y) }
    private fun one(key: Long, m: Raid.Man?, s: Seen, seed: Int, police: Boolean): One { val o = folk.getOrPut(key) { One(key, m, s).also { it.way = Fighter(seed); it.body.want(m?.look?.ifEmpty { null } ?: look(seed, police)) } }; o.at = s; o.used = true; return o }
    private val at = FloatArray(3)
    private fun before(o: One, s: Seen, dt: Float, aims: Boolean, low: Boolean, yaw: Float, reload: Float = -1f) { o.gun.before(o.body, o.way.act, s.m, yaw, 0f, if (aims) 1f else 0f, Arm.PISTOL, low, dt, reload) }
    private fun after(o: One, s: Seen, dt: Float, guns: ArmedScene?) { val g = guns ?: return; if (o.way.drops) { val h = o.body.handR; val f = s.m; for (i in 0..2) at[i] = f[i] * h[0] + f[4 + i] * h[1] + f[8 + i] * h[2] + f[12 + i]; g.dropped(at, f[4] * 1.6f, f[5] * 1.6f) } else o.gun.after(o.body, s.m, dt, g) }

    // ---------------------------------------------------------------- drawing
    private val pt = FloatArray(16)
    private fun engine(m: FloatArray, x: Float, y: Float, z: Float, a: Float, k: Float) { val c = cos(a) * k; val s = sin(a) * k; for (i in 0..2) { pt[i] = m[i] * c + m[4 + i] * s; pt[4 + i] = -m[i] * s + m[4 + i] * c; pt[8 + i] = m[8 + i] * k; pt[12 + i] = m[i] * x + m[4 + i] * y + m[8 + i] * z + m[12 + i] }; pt[3] = 0f; pt[7] = 0f; pt[11] = 0f; pt[15] = 1f }
    /** the hulls and the cases, with the generic program; [patrol]: draws a launch at that frame, false when it can't (the traffic's stands in) */
    fun draw(p: Program, reflection: Boolean, camX: Float, camY: Float, t: Float, amp: Float, visible: (Float, Float, Float) -> Boolean, patrol: (FloatArray, Float, Boolean) -> Boolean) {
        if (boats.isEmpty()) return; val hush = RaidRun.quiet; glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f)
        for (s in boats) { val b = s.c.boat; if (s.rd.id == hush || !s.on || s.d > (if (reflection) 70f else 430f) || !visible(b.x, b.y, 7f)) continue
            if (s.c.medic) { val a = amb ?: continue; val w = IntArray(1); glGetIntegerv(GL_ACTIVE_TEXTURE, w, 0); val unit = w[0]; glActiveTexture(GL_TEXTURE6); glGetIntegerv(GL_TEXTURE_BINDING_2D, w, 0); a.medevac = cares[s.rd.id * 16 + s.c.n]; a.draw(p, s.m, camX, camY, 2f, t, reflection, com.blazebaal.venice.ui.Settings.simple); glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, w[0]); glActiveTexture(unit); if (!reflection) s.shown = true; continue }
            if (s.c.police) { val ok = patrol(s.m, s.d, reflection); if (!reflection) s.shown = ok || !PoliceRun.on; continue }
            val h = s.model; if (!reflection) s.shown = h?.mesh != null; if (h == null) continue
            if (s.c.fit.isNotEmpty()) { val m = s.mods ?: BoatMods.decode(s.c.fit).also { s.mods = it }; val l = s.paint ?: BoatLook().also { s.paint = it }; l.update(s.c.model, m, h.data, 1f); val rc = l.recolor; p.f("uPaintOn", 0f); if (rc.n > 0) { p.f("uPaintOn", 1f); p.f("uRecolor", 1f); glUniform4fv(p.loc("uRecolorFrom"), 6, rc.from, 0); glUniform4fv(p.loc("uPaint"), 6, rc.to, 0) }; p.mat4("uModel", s.hull); h.mesh?.draw(); if (rc.n > 0) { p.f("uPaintOn", 0f); p.f("uRecolor", 0f) }; h.glassMesh?.draw(); if (s.d < 160f && !reflection) l.drawExtras(p, s.hull, 6) }
            else { p.mat4("uModel", s.hull); h.mesh?.draw(); h.glassMesh?.draw() }
             val ob = outboard ?: continue; val sp = s.c.spec; val e = h.engines(sp.engines); val k = h.engineScale(sp.maxHp / max(1, sp.engines)); val a = if (s.c.burst >= 0f) 0.5f else -s.rd.steer(s.c) * 0.35f; var i = 0; while (i < e.size) { engine(s.hull, e[i], e[i + 1], e[i + 2], a, k); p.mat4("uModel", pt); ob.draw(); i += 3 } }
        if (!reflection) for (o in folk.values) { if (o.cuffs <= 0 || o.gone || !o.body.ready || !visible(o.frame[12], o.frame[13], 5f)) continue; irons.draw(p, o.body, o.cuffs) }
        val cr = crate; if (cr != null && !reflection) { var last: Raid? = null; for (s in boats) { if (s.rd === last) continue; last = s.rd; for (c in s.rd.cases) { if (c.got || hypot(c.x - camX, c.y - camY) > 200f) continue; val z = Waves.height(c.x, c.y, t, amp) + (if (c.t < 0.45f) 0.9f - 4.5f * c.t * c.t else -0.10f); val a = c.n * 1.3f + c.t * 0.05f; val ro = 0.10f * sin(t * 1.4f + c.n); val cy = cos(a); val sy = sin(a); val q = cos(ro); val w = sin(ro)
            pt[0] = cy; pt[1] = sy; pt[2] = 0f; pt[3] = 0f; pt[4] = -sy * q; pt[5] = cy * q; pt[6] = w; pt[7] = 0f; pt[8] = sy * w; pt[9] = -cy * w; pt[10] = q; pt[11] = 0f; pt[12] = c.x; pt[13] = c.y; pt[14] = z; pt[15] = 1f; p.mat4("uModel", pt); cr.draw() } } }
    }
    fun people(vp: FloatArray, sunDir: FloatArray, sun: FloatArray, sky: FloatArray, cam: FloatArray, w: Float, visible: (Float, Float, Float) -> Boolean) {
        if (!faults.may("people")) return; try { for (o in folk.values) if (o.body.ready && !o.gone && o.at.rd.id != RaidRun.quiet && (o.frame !== o.at.m || o.at.shown) && visible(o.frame[12], o.frame[13], 60f)) o.body.draw(vp, false, sunDir, sun, sky, cam, 1f) } catch (e: Throwable) { faults.bad("people", e) }
        // the marks, for the HUD
        val on = RaidRun.raid; val l = ArrayList<RaidRun.Mark>(4); if (on != null) for (s in boats) { val c = s.c; if (s.rd !== on || c.police || on.men.none { it.craft == c.n && !it.out }) continue; val x = c.boat.x; val y = c.boat.y; val z = 2.4f; val q = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]; if (q < 1f) continue; val men = on.men.filter { it.craft == c.n && !it.out }
            l.add(RaidRun.Mark((vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / q * 0.5f + 0.5f, 0.5f - (vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / q * 0.5f, s.d, if (men.all { it.does == Raid.Does.HANDS }) 2 else if (c.burst >= 0f) 1 else 0, c.motor, abs(c.boat.surge) * 3.6f)) }; RaidRun.marks = l
    }
    /** theirs unless they hide; the blue lamps of the patrols by day too */
    fun lights(n: NavLights, k: Float) {
        for (s in boats) { if (!s.on || s.rd.id == RaidRun.quiet) continue; val m = s.m; val c = s.c; fun glow(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, q: Float) = n.light(m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14], r, g, b, q)
            if (c.medic) { val g = amb?.lit(time) ?: -1; if (g >= 0) { val q = AmbulanceArt.LAMPS[g]; val w = 0.6f + 0.5f * k; for (i in 0..2) glow(q[i * 3], q[i * 3 + 1], q[i * 3 + 2], 0.12f * w, 0.34f * w, 1.5f * w, 0.30f) } }
            else if (c.police) { val t = (time * 1.9f + c.n * 0.37f) % 1f; val w = 0.75f + 0.55f * k; if (t < 0.09f || t in 0.16f..0.25f || t in 0.32f..0.38f) glow(PoliceScene.BAR_X, 0.40f, PoliceScene.BAR_Z, 0.12f * w, 0.34f * w, 1.5f * w, 0.32f); if (t in 0.5f..0.59f || t in 0.66f..0.75f || t in 0.82f..0.88f) glow(PoliceScene.BAR_X, -0.40f, PoliceScene.BAR_Z, 0.12f * w, 0.34f * w, 1.5f * w, 0.32f); if (k > 0f) { glow(3.08f, 0.83f, 1.06f, k, 0.08f * k, 0.05f * k, 0.09f); glow(3.08f, -0.83f, 1.06f, 0.06f * k, 0.9f * k, 0.35f * k, 0.09f) } }
            else if (k > 0f && !c.dark && !c.spare && c.burst < 0f) { val x = c.len * 0.40f; glow(x, 0.45f, 0.85f, k, 0.08f * k, 0.05f * k, 0.08f); glow(x, -0.45f, 0.85f, 0.06f * k, 0.9f * k, 0.35f * k, 0.08f); glow(-c.len * 0.40f, 0f, 1.15f, 0.9f * k, 0.85f * k, 0.7f * k, 0.08f) } }
    }
    /** the line from the patrol to the boat it tows: the patrol's frame, the bow it is made fast to */
    inline fun rope(f: (FloatArray, Float, Float, Float) -> Unit) { for (s in tows()) f(s.first, s.second[0], s.second[1], s.second[2]) }
    fun tows(): List<Pair<FloatArray, FloatArray>> { var o: ArrayList<Pair<FloatArray, FloatArray>>? = null; for (s in boats) { val j = RaidRun.tows?.job(s.rd.id)?.takeIf { it.raid === s.rd } ?: continue; val (w, k) = j.of(s.c.n) ?: continue; if (k >= w.prizes.size || !s.on || !w.tied(w.time(com.blazebaal.venice.core.net.Wire.now()))) continue; val q = boats.firstOrNull { it.rd === s.rd && it.c.n == w.prizes[k].n } ?: continue
        if (o == null) o = ArrayList(2); val x = w.prizes[k].len * Convoy.BOW; val f = if (k == 0) s.m else FloatArray(16).also { r -> s.m.copyInto(r); val b = -(w.prizes[k - 1].len * 0.46f - 3.95f); for (i in 0..2) r[12 + i] += s.m[i] * b }; o.add(f to FloatArray(3) { q.m[it] * x + q.m[8 + it] * 0.72f + q.m[12 + it] }) }; return o ?: emptyList() }
    /** engines that smoke: x, y, z, their speed */
    inline fun smokes(f: (Float, Float, Float, Float, Float) -> Unit) { for (rd in RaidRun.near(0f, 0f, 1e9f)) for (c in rd.craft) if (!c.police && !c.empty && c.motor < 0.6f && rd.stageT < 60f) { val q = rd.motorAt(c); f(q[0], q[1], q[2] + 0.4f, cos(c.boat.heading) * c.boat.surge, sin(c.boat.heading) * c.boat.surge) } }
    /** poses for the wakes and the spray: x, y, heading, -, speed, 0 people */
    fun poses(f: (Int, Raid.Craft) -> Unit) { for (s in boats) if (s.on && s.rd.id != RaidRun.quiet) f(990100 + (s.rd.id % 50) * 10 + s.c.n, s.c) }
    private companion object { /** where whoever is no driver stands on a launch */ val ASTERN = floatArrayOf(-1.95f, 0f) }
}
