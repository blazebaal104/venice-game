// The robberies the police go after together, in the running game (core/Raid shared by core/net/Raids): the alert, your answer, the gun in
// your hand and what it hits, theirs and what it does to you, the arrest, a colleague who is down, the boats that come to help, the last
// picture and the pay. Drawn by render/RaidScene, buttons in ui/RaidHud. The GL thread's, but for the taps.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.core.net.*
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlin.math.*

object RaidRun {
    @Volatile var raids: Raids? = null; private set
    // ---- the HUD's taps
    @Volatile var tapAnswer = 0; @Volatile var tapCuff = false; @Volatile var tapMate = false; @Volatile var tapHelp = false; @Volatile var tapLeave = false
    // ---- what the HUD shows
    val case get() = raids?.mine; val raid get() = case?.raid
    /** you are on one: no other calls meanwhile */ val busy get() = case?.let { it.raid?.stage != Raid.Stage.CLOSED } == true || scene >= 0f
    @Volatile var offer: Raids.Case? = null; private set; @Volatile var offerT = 0f; private set; const val OFFER_S = 24f
    @Volatile var gun: Sidearm? = null; private set; @Volatile var may = false; private set
    /** you: 1 well .. 0 down; how long down (s), who is helping you or whom you help (0..1) */
    @Volatile var hp = 1f; private set; @Volatile var downT = 0f; private set; @Volatile var help = 0f; private set; val down get() = hp <= 0f
    @Volatile var canCuff = false; private set; @Volatile var canHelp = ""; private set; /** a hit on you, s since */ @Volatile var hurtT = 9f; private set
    /** a boat of theirs in the picture: where (0..1), how far, 0 running 1 stopped 2 given up, its engine */
    class Mark(val x: Float, val y: Float, val dist: Float, val kind: Int, val motor: Float, val kmh: Float)
    @Volatile var marks: List<Mark> = emptyList()
    /** engines that have just gone: x, y, z, vx, vy (the renderer empties it); water thrown up: x, y, how much */
    val bursts = ArrayList<FloatArray>(); val splashes = ArrayList<FloatArray>()
    /** rounds that went into one of their boats, mine and the colleagues': from, which way, how far (render/RaidScene looks where on the hull) */ val dents = ArrayList<FloatArray>()
    /** colleagues who have just fired (render/CrewScene empties it) */ val shooters = ArrayList<Int>()
    @Volatile var black = 0f; private set; /** seconds into the last picture, -1: none */ @Volatile var scene = -1f; private set
    /** the wheel isn't yours: you are down, or it is the last picture */ val still get() = down || scene >= 0f || board != null || taking

    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "raid-ways").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val back = ConcurrentLinkedQueue<() -> Unit>(); private var ways = 0; private var placing = false
    private val r = java.util.Random(); private var nextT = 70f; private var wpT = 0f; private var pinned = false; private var told = 0; private var wasOn = false; private var mendT = 0f; private var civil = 0; private var warnT = 0f; private var calmT = 0f; private var armedSaid = 0; private var sceneOf = 0; private var stop: (() -> Unit)? = null; private var helping = 0f; private var beepT = 0f
    private var ctx: Context? = null; private val cops = HashMap<Int, Raid.Cop>(); private val gv = ArrayList<Sidearm.Ev>(); private var remotes: List<Pair<Int, FloatArray>> = emptyList(); private var me: Boat? = null
    /** the boat the helicopter is to keep in its light (jobs/HeliOps), null: none; it lies still */ @Volatile var prey: Boat? = null; private set; @Volatile var preyStill = false; private set; private var skyFor = 0
    /** ask for one now (the test menu) */ @Volatile var force = false

    // ---------------------------------------------------------------- everybody, as this phone sees them
    /** an officer's place: his own boat, or the one of whoever drives him */
    fun cop(who: Int): Raid.Cop? {
        val b = me ?: return null; val c = cops.getOrPut(who) { Raid.Cop(who) }
        if (who == Wire.me) { c.x = b.x; c.y = b.y; c.h = b.heading; c.v = b.surge; c.health = hp; c.lights = PoliceRun.on && Controls.lightsOn && com.blazebaal.venice.render.DayCycle.night > 0.4f; return c }
        val k = Wire.of(who) ?: return null; val seat = if (k.crew.isEmpty()) k.seat else Wire.post.get("crew/${k.crew}")?.let { Crew.read(it.data) }?.driver?.let { d -> if (d == Wire.me) return cop(d)?.let { m -> c.x = m.x; c.y = m.y; c.h = m.h; c.v = m.v; c.health = k.health; c } else Wire.of(d)?.seat } ?: k.seat
        val s = remotes.firstOrNull { it.first == seat }?.second ?: return null; c.x = s[0]; c.y = s[1]; c.h = s[3]; c.v = s[6]; c.health = k.health; return c
    }
    private fun officers() = Wire.officers()
    /** [who] and those on the same launch */ fun aboardWith(who: Int): Set<Int> { val q = CrewRun.crews ?: return setOf(who); val id = if (who == Wire.me) (if (CrewRun.riding) q.id else q.own) else Wire.of(who)?.crew?.ifEmpty { null } ?: Wire.post.under("crew/").firstOrNull { x -> x.topic.count { it == '/' } == 1 && Crew.read(x.data)?.driver == who }?.topic?.removePrefix("crew/") ?: ""; if (id.isEmpty()) return setOf(who); val c = q.crew(id) ?: return setOf(who); return q.seats(id).values.toSet() + c.driver + who }
    /** how many are in handcuffs on my launch, whoever put them there */ private fun loaded(c: Raids.Case, rd: Raid): Int { val w = aboardWith(Wire.me); val l = StationRun.seen; return l.size + rd.men.count { m -> (m.does == Raid.Does.CUFFED || m.does == Raid.Does.TAKEN) && m.by in w && l.none { it.raid == c.id && it.man == m.n } } }
    /** where on that launch's stern bench he sits: the places of those who were there before stay theirs */
    fun benchOf(raid: Int, m: Raid.Man): Int { if (m.by !in aboardWith(Wire.me)) return m.bench and 3; val l = StationRun.seen; l.firstOrNull { it.raid == raid && it.man == m.n }?.let { return it.seat }; return (0..3).filter { n -> l.none { it.seat == n && it.raid != raid } }.getOrElse(m.bench) { 3 } }

    // ---------------------------------------------------------------- a frame
    fun tick(dt: Float, boat: Boat, world: WorldMap, ctx: Context, others: List<Pair<Int, FloatArray>>) {
        me = boat; remotes = others; if (dt <= 0f) return; if (!read) { read = true; arrests = ctx.getSharedPreferences("venice", Context.MODE_PRIVATE).getInt("police_arrests", 0); Armory.load(ctx) }; this.ctx = ctx.applicationContext; val on = PoliceRun.on; val q = raids ?: Raids(world, Wire.post) { Wire.now() }.also { raids = it; it.mates = ::aboardWith }
        if (stop == null) stop = Wire.post.on("heal/") { m -> if (m.isEvent && m.topic == "heal/" + Post.hex(Wire.me) && down) up("Un collega ti ha rimesso in piedi") }
        while (true) (back.poll() ?: break)()
        if (wasOn && !on) { q.mine?.let { q.leave(it) }; reset() }; wasOn = on; hurtT += dt
        q.clerk = Wire.others().none { it.who < Wire.me }; if (on) dispatch(dt, q, boat, world)
        q.tick(dt, ::cop) { c -> paid(c, ctx) }; if (on || HeliLink.mine) HeliOps.ready(world); val flies = q.mine?.boss == true; HeliLink.tick(dt, flies || !CrewRun.riding && CrewRun.aboard.isNotEmpty()); if (!on && HeliLink.mine || on && CrewRun.riding && (flies || HeliOps.mine)) HeliOps.fly(dt, world)
        for (c in q.cases) { for (e in c.out) heard(c, e, boat); c.out.clear(); if (c.boss) { run(c, world); send(c, world) } }; haul(dt, boat, world); undress(dt)
        for (f in q.fired) { shooters.add(f.who); val d = hypot(f.x - boat.x, f.y - boat.y); if (d > 600f) continue; ArmedRun.out.add(Armed.Ev.Theirs(f.x, f.y, f.z, f.tx, f.ty, f.tz, 9f, f.who)); Audio.event(Audio.EV_GUN, 1f, f.x, f.y, if (gunOf(f.who)?.fit?.any { it.quiet } == true) 22f else when (Arm.values().getOrNull(f.arm)) { Arm.RIFLE -> 24f; Arm.SNIPER -> 25f; else -> 1f }); if (f.who in aboardWith(Wire.me)) { val ex = f.tx - f.x; val ey = f.ty - f.y; val ez = f.tz - f.z; val l = max(0.1f, hypot(hypot(ex, ey), ez)); ArmedRun.through(floatArrayOf(f.x - ex / l * 0.6f, f.y - ey / l * 0.6f, f.z - ez / l * 0.6f), floatArrayOf(ex / l, ey / l, ez / l), l, 0f) }; if (f.on == 3 || f.on == 4) { val ex = f.tx - f.x; val ey = f.ty - f.y; val ez = f.tz - f.z; val l = max(0.1f, hypot(hypot(ex, ey), ez)); dents.add(floatArrayOf(f.x, f.y, f.z, ex / l, ey / l, ez / l, l)) }; strike(f.on, f.tx, f.ty, f.tz, 0f, 0f, 1f, false) }; q.fired.clear()
        if (!on) { marks = emptyList(); pins = emptyList(); had.clear(); return }
        keepHold()
        words(dt, boat)
        alert(dt, q, boat); val c = q.mine; val rd = c?.raid
        if (tapLeave) { tapLeave = false; c?.let { q.leave(it); reset(); Events.post("INTERVENTO LASCIATO", Events.WARN, "ci pensano le altre pattuglie", cooldownMs = 0) } }
        tellGun(dt); Armory.tell(dt)
        if (c == null || rd == null) { if (pinned || board != null || dip > 0f) reset(); free(dt, boat); return }
        shoot(dt, q, c, rd, boat); body(dt, boat); arrest(dt, q, c, rd, boat); point(dt, c, rd, boat); end(dt, c, rd, boat)
    }
    private fun reset() { prey = null; board = null; auto = null; dip = 0f; askT = 0f; canMate = false; gun?.let { rounds[it.arm] = it.rounds }; gun = null; may = false; aimed = false; sight = 0f; held = false; canCuff = false; canHelp = ""; help = 0f; marks = emptyList(); if (pinned) { pinned = false; if (GameState.wpJob) GameState.clearWaypoint() }; if (scene < 0f) black = 0f; if (down) up(""); civil = 0 }

    // ---- a chase of my own that ended with them giving up (jobs/ArmedRun): from here on it is one of these
    /** the one that is not to be seen yet: its people are being dressed (the renderer says when: [dressed]); 0: none */ @Volatile var quiet = 0; private set; @Volatile var dressed = false; private var quietT = 0f; private var shown: (() -> Unit)? = null
    /** [then]: the moment it can be seen, for whoever showed it until now */
    fun adopt(model: String, fit: String, b: Boat, place: String, looks: List<String>, mates: List<FloatArray>, then: () -> Unit): Boolean { val q = raids ?: return false; val m = me ?: return false; if (q.mine != null) return false; val id = Raids.OWN + (System.currentTimeMillis() / 100L % 400_000_000L).toInt(); quiet = id; dressed = false; quietT = 0f; shown = then; q.adopt(Raid.caught(q.world, id, r.nextInt(), model, fit, b.x, b.y, b.heading, looks, m.x, m.y, mates), place); told = id; hp = 1f; downT = 0f; civil = 0; armedSaid = 1; return true }
    private fun undress(dt: Float) { if (quiet == 0) return; quietT += dt; if (dressed || quietT > 7f) { quiet = 0; shown?.invoke(); shown = null } }
    /** the self-test: a robbery that has just ended near ([x], [y]), its patrol and two arrested, sent to the station; [watch] looks at it */
    @Volatile var watch: FloatArray? = null
    fun filmTow(x: Float, y: Float, h: Float): Int { val q = raids ?: return 0; val w = tows ?: return 0; val id = 900 + (System.currentTimeMillis() / 1000 % 90).toInt(); val rd = Raid.caught(q.world, id, 77, "selemar", "hc=3;dc=1", x, y, h, listOf("", ""), x, y, listOf(floatArrayOf(x + cos(h + 1.9f) * 9f, y + sin(h + 1.9f) * 9f, h + 2.4f)))
        val ev = ArrayList<Raid.Ev>(); for (m in rd.men) { rd.cuff(m, rd.patrolId(1), ev) }; val l = w.plan(rd, planner ?: RoutePlanner(q.world).also { planner = it }) { true }; if (l.isNotEmpty()) w.send(rd, l); return if (l.isEmpty()) 0 else id }
    /** the self-test: two of them in a stopped boat at ([x], [y]), for whoever is filmed; [wound] puts a round into one of them (where: Raid.Man.wound; how much) */
    fun filmHurt(x: Float, y: Float, h: Float) { val q = raids ?: return; val rd = Raid.caught(q.world, Raids.OWN + 77, 77, "selemar", "hc=3;dc=1", x, y, h, listOf("", ""), x, y, emptyList()); rd.men[0].does = Raid.Does.WAIT; rd.men[0].nerve = 90f; q.adopt(rd, "film") }
    fun wound(man: Int, at: Int, k: Float) { val c = case ?: return; val rd = c.raid ?: return; val s = rd.spot(rd.men[man]); val p = rd.world(rd.craft[rd.men[man].craft], s[0], s[1], s[2] + (if (at == 1) 1.2f else if (at == 4) 0.5f else 0.9f)); mineHit.add(c.id to man); strike(5, p[0], p[1], p[2], 0.7f, 0.7f, 0.1f, true); raids?.hitMan(c, man, k, at, 1f) }
    // ---- the control room: every so often something happens somewhere, to whoever is on duty
    private fun dispatch(dt: Float, q: Raids, boat: Boat, world: WorldMap) {
        val of = officers(); if (of.any { it.who < Wire.me }) { nextT = max(nextT, 25f); if (!force) return }
        val open = q.cases.count { !it.over }; val most = min(3, 1 + of.size / 2); if (open >= most) { nextT = max(nextT, 60f); return }
        if (PoliceRun.run != null || PoliceRun.mission != null) nextT = max(nextT, 20f)
        nextT -= dt; if (nextT > 0f && !force) return; if (JobPoints.points == null) return
        val near = force; force = false; nextT = (if (of.isEmpty()) 240f else 130f) + 110f * r.nextFloat(); val x = boat.x; val y = boat.y; val pts = JobPoints.points!!; val seed = r.nextInt()
        exec.execute { try { val l = pts.filter { it.name.isNotBlank() && hypot(it.cx - x, it.cy - y) in (if (near) 180f..500f else 320f..1100f) && (0 until 10).all { k -> world.solid(it.cx + cos(k * 0.628f) * 6f, it.cy + sin(k * 0.628f) * 6f) < 0.15f } }.shuffled(java.util.Random(seed.toLong())); val p = l.firstOrNull { !Pilot.sees(world, x, y, it.cx, it.cy) } ?: l.firstOrNull()
            if (p != null) back.add { q.report((System.currentTimeMillis() / 100L % 100000000L).toInt(), SHOPS[(seed and 0x7fffffff) % SHOPS.size] + ", " + p.name, p.cx, p.cy, seed) } } catch (t: Throwable) { android.util.Log.e("Venice", "raid place", t) } }
    }
    /** those I have put a round into, and how many of them are down: it costs */ private val mineHit = HashSet<Pair<Int, Int>>(); private var felled = 0; private val q0 get() = raids
    private val had = HashSet<Pair<Int, Int>>()
    private fun alert(dt: Float, q: Raids, boat: Boat) {
        // carried: whatever your driver is on you are on, whenever you came aboard, whatever you had left or missed before
        if (CrewRun.riding && scene < 0f) { val his = CrewRun.driverWho; val on = q.cases.lastOrNull { !it.over && it.inc != null && it.raid?.stage != Raid.Stage.CLOSED && his in it.officers }
            if (on != null && q.mine !== on) { told = on.id; q.answer(on); felled = 0; mineHit.clear(); offer = null; tapAnswer = 0; hp = 1f; downT = 0f; civil = 0; armedSaid = 0; return } }
        val o = q.offers.lastOrNull(); val free = q.mine == null && scene < 0f
        if (o == null || !free) { offer = null; offerT = 0f; tapAnswer = 0; if (o != null && !free) return; return }
        if (o.id != told) { told = o.id; offerT = 0f; val i = o.inc!!; val d = hypot(i.x - boat.x, i.y - boat.y); Audio.event(Audio.EV_SIREN, 0.7f, boat.x, boat.y); Audio.event(Audio.EV_RADIO, 1f); PoliceRun.onAir(PatrolRadio.ROOM, "Centrale a tutte le pattuglie: rapina in corso, ${i.place}. Uomini in fuga in barca, a ${meters(d)} da voi.", words = false) }
        offer = o; offerT += dt; beepT -= dt; if (beepT <= 0f && offerT < 8f) { beepT = 1.6f; Audio.event(Audio.EV_BEEP, 0.7f) }
        val t = tapAnswer; tapAnswer = 0
        // carried: your yes or no is the crew's, the boat goes when its driver's phone says so
        if (CrewRun.riding) { if (t != 0) CrewLink.send(CrewDo.RAID, t); if (offerT > OFFER_S) offer = null; return }
        if (t == 1) { PoliceRun.handOver(); q.answer(o); felled = 0; mineHit.clear(); offer = null; hp = 1f; downT = 0f; civil = 0; armedSaid = 0; PoliceRun.siren(true); PoliceRun.onAir(PatrolRadio.YOU, "Pattuglia uno, ricevuto. Andiamo noi, passo.") }
        else if (t == 2 || offerT > OFFER_S && PoliceRun.run == null) { q.refuse(o); offer = null }
    }
    /** the boat your searchlight keeps on, by its key (jobs/PoliceRun.search) */ val lit: Boat? get() { val b = me ?: return null; val rd = raid ?: return null; if (!PoliceRun.search || scene >= 0f || rd.stage >= Raid.Stage.CUSTODY) return null; return rd.craft.filter { !it.police && !it.empty && !it.spare }.minByOrNull { hypot(it.boat.x - b.x, it.boat.y - b.y) }?.boat?.takeIf { hypot(it.x - b.x, it.y - b.y) < 170f } }
    fun meters(d: Float) = if (d < 950f) "${(d / 50f).roundToInt() * 50} metri" else String.format(java.util.Locale.ITALY, "%.1f chilometri", d / 1000f)

    // ---- what the phone that runs it owes the others: the ways of the boats, the patrols that come
    private fun run(c: Raids.Case, world: WorldMap) {
        val rd = c.raid ?: return
        for (o in rd.craft) { val w = o.want ?: continue; if (ways >= 2) break; o.want = null; ways++; exec.execute { val p = try { fit(w, world) } catch (t: Throwable) { android.util.Log.e("Venice", "raid way", t); null }; back.add { ways--; o.route(p) } } }
        if (rd.hospital == null) rd.hospital = JobPoints.points?.firstOrNull { it.name == "Ospedale" }?.let { floatArrayOf(it.cx, it.cy) }
        rd.wanted?.let { g -> if (!placing) { placing = true; val eyes = c.officers.mapNotNull { cop(it) }.map { floatArrayOf(it.x, it.y) }; val sd = r.nextLong(); val gx = g[0]; val gy = g[1]; exec.execute { val p = try { place(world, gx, gy, eyes, java.util.Random(sd)) } catch (e: Throwable) { null }; back.add { placing = false; if (p != null) { val l = ArrayList<Raid.Ev>(); rd.medics(p[0], p[1], p[2], l); c.out.addAll(l); q0?.say(c, l) } else rd.noMedics() } } } }
        rd.barrier?.let { g -> if (!placing) { placing = true; val eyes = c.officers.mapNotNull { cop(it) }.map { floatArrayOf(it.x, it.y) }; val sd = r.nextLong(); val gx = g[0]; val gy = g[1]; exec.execute { val p = try { place(world, gx, gy, eyes, java.util.Random(sd)) } catch (e: Throwable) { null }; back.add { placing = false; if (p != null) { val l = ArrayList<Raid.Ev>(); rd.close(p[0], p[1], p[2], l); c.out.addAll(l) } else rd.noBarrier() } } } }
        if (rd.help > 0 && !placing) { val t = rd.craft.filter { !it.police && !it.empty && !it.spare }.minByOrNull { o -> c.officers.mapNotNull { cop(it) }.minOfOrNull { hypot(it.x - o.boat.x, it.y - o.boat.y) } ?: 0f }?.boat ?: return; placing = true; val x = t.x; val y = t.y; val eyes = c.officers.mapNotNull { cop(it) }.map { floatArrayOf(it.x, it.y) }; val sd = r.nextLong()
            exec.execute { val p = try { place(world, x, y, eyes, java.util.Random(sd)) } catch (e: Throwable) { android.util.Log.e("Venice", "raid patrol", e); null }; back.add { placing = false; if (p != null) { val l = ArrayList<Raid.Ev>(); rd.patrol(p[0], p[1], p[2], l); c.out.addAll(l) } else rd.noPatrol() } } }
    }
    private var planner: RoutePlanner? = null
    private fun fit(w: FloatArray, world: WorldMap) = (planner ?: RoutePlanner(world).also { planner = it }).routeFit(w[0], w[1], w[2], w[3], 2.4f, 1.9f)
    /** where a patrol comes from: round a corner, as near as it can be without anybody seeing it appear; a minute at the most */
    fun place(world: WorldMap, x: Float, y: Float, eyes: List<FloatArray>, rn: java.util.Random): FloatArray? {
        var best: FloatArray? = null; var top = 1e9f; var tries = 0
        for (k in 0 until 140) { val a = rn.nextFloat() * 6.283f; val d = 75f + 190f * rn.nextFloat() + (k / 40) * 40f; val px = x + cos(a) * d; val py = y + sin(a) * d; if (d > top || (0 until 8).any { world.solid(px + cos(it * 0.785f) * 6f, py + sin(it * 0.785f) * 6f) > 0.1f } || world.marsh(px, py) > 0.1f) continue
            if (eyes.any { e -> val q = hypot(e[0] - px, e[1] - py); q < 60f || q < 330f && Pilot.sees(world, e[0], e[1], px, py) } || Pilot.sees(world, x, y, px, py) && d < 200f) continue
            if (tries++ > 7) break; val w = fit(floatArrayOf(px, py, x, y), world) ?: continue; val l = RoutePlanner.length(w); if (l < top) { top = l; best = floatArrayOf(px, py, atan2(w[3] - w[1], w[2] - w[0])) }; if (l < 190f) break }
        return best
    }

    // ---------------------------------------------------------------- what happened, for the eye and the ear
    private fun strike(on: Int, x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, mine: Boolean) { val o = when (on) { 1 -> Armed.On.WATER; 2 -> Armed.On.WALL; 3 -> Armed.On.HULL; 4, 9 -> Armed.On.MOTOR; 5 -> Armed.On.BODY; 6 -> Armed.On.OTHER; 7 -> Armed.On.WOOD; else -> return }
        ArmedRun.out.add(Armed.Ev.Hit(o, x, y, z, nx, ny, nz, mine)); Audio.event(Audio.EV_GUN, 1f, x, y, when (on) { 1 -> 14f; 2 -> 7f; 4, 9 -> 5f; 5 -> 16f; 7 -> 15f; else -> 4f }) }
    private fun heard(c: Raids.Case, e: Raid.Ev, boat: Boat) {
        val rd = c.raid ?: return; val on = c.on
        when (e) {
            is Raid.Ev.Shot -> { if (on && shotIn != c.id) { shotIn = c.id; Events.post("HANNO SPARATO", Events.WARN, "ora puoi estrarre l'arma: mira al motore", cooldownMs = 0, life = 4200L) }; val m = rd.men.getOrNull(e.man) ?: return; val k = rd.craft.getOrNull(e.craft) ?: return; val s = rd.spot(m); val f = rd.world(k, s[0], s[1], s[2] + 0.98f); val t = if (!e.hit) floatArrayOf(e.a, e.b, e.c) else { val q = cop(e.at) ?: return; floatArrayOf(q.x + cos(q.h) * e.a - sin(q.h) * e.b, q.y + sin(q.h) * e.a + cos(q.h) * e.b, e.c) }
                if (hypot(f[0] - boat.x, f[1] - boat.y) > 700f) return; val near = hypot(t[0] - boat.x, t[1] - boat.y); ArmedRun.out.add(Armed.Ev.Theirs(f[0], f[1], f[2], t[0], t[1], t[2], near)); Audio.event(Audio.EV_GUN, 1f, f[0], f[1], 1f); val mine = near < 4.5f && e.hit
                if (mine) { ArmedRun.out.add(Armed.Ev.Hit(Armed.On.MINE, t[0], t[1], t[2], (f[0] - t[0]) / 40f, (f[1] - t[1]) / 40f, 0.3f, false, f)); Audio.event(Audio.EV_GUN, 1f, t[0], t[1], 4f); if (on && scene < 0f && !down && r.nextFloat() < 0.8f) hit(0.10f + 0.05f * r.nextFloat()) } else { if (near < 6f) Audio.event(Audio.EV_GUN, 1f, t[0], t[1], 8f); if (!e.hit && t[2] < 0.05f) strike(1, t[0], t[1], 0f, 0f, 0f, 1f, false) } }
            is Raid.Ev.Burst -> { val k = rd.craft.getOrNull(e.craft) ?: return; val m = rd.motorAt(k); bursts.add(floatArrayOf(m[0], m[1], m[2] + 0.1f, cos(k.boat.heading) * k.boat.surge, sin(k.boat.heading) * k.boat.surge)); Audio.event(Audio.EV_GUN, 1f, m[0], m[1], 9f); if (on) Events.post("MOTORE FUORI USO", Events.GOOD, "i rinforzi arrivano in pochi secondi", cooldownMs = 0) }
            is Raid.Ev.Loot -> { splashes.add(floatArrayOf(e.x, e.y, 0.5f)); Audio.event(Audio.EV_SPLASH, 1.3f, e.x, e.y); if (on) say("Buttano la refurtiva in acqua! La recuperiamo dopo.") }
            is Raid.Ev.Out -> if (on) when (e.does) { Raid.Does.CUFFED -> { val m = rd.men.getOrNull(e.man); if (m?.by == Wire.me) ctx?.let { arrested(it) }; Audio.event(Audio.EV_CUFFS, 1f, boat.x, boat.y); Events.post("IN MANETTE", Events.GOOD, if (m?.by == Wire.me) (if (m.mate) "arrestato dal tuo collega" else "arrestato da te") else if (m?.by == Raid.NPC || m != null && rd.patrolOf(m.by) != null) "arrestato dalla pattuglia" else "arrestato da ${Wire.of(m?.by ?: 0)?.name ?: "un collega"}", cooldownMs = 0) }; Raid.Does.HANDS -> Events.post("SI ARRENDE", Events.GOOD, "affiancalo piano e ammanettalo", cooldownMs = 4000); Raid.Does.DOWN -> { val me = mineHit.contains(c.id to e.man); if (me) felled++; Events.post("SOSPETTO A TERRA", Events.WARN, if (me) "gli hai sparato tu: paga e giudizio più bassi. Arriva l'ambulanza" else "arriva l'ambulanza", cooldownMs = 0, life = 4600L); PoliceRun.onAir(PatrolRadio.ROOM, "Centrale: idroambulanza in arrivo da voi, un ferito d'arma da fuoco.") }; else -> { } }
            is Raid.Ev.Go -> if (on) when (e.stage) { Raid.Stage.SHOOTOUT -> armedSaid++; Raid.Stage.CUSTODY -> PoliceRun.onAir("Pattuglia due", "Li abbiamo tutti. La refurtiva in acqua la raccogliamo noi."); else -> { } }
            is Raid.Ev.Patrol -> if (on) PoliceRun.onAir(if (e.craft % 2 == 0) "Pattuglia due" else "Pattuglia tre", "Siamo in vista, arriviamo!")
            is Raid.Ev.Say -> if (on) LINES[e.key]?.let { l -> val t = l[(rd.seed and 0xffff) % l.size]; if (e.key in THEIRS) { Events.post(t, android.graphics.Color.WHITE, "Sospetto", cooldownMs = 0, life = 2600L, speech = true); val b = rd.craft.firstOrNull { !it.police }?.boat; PoliceVoice.say(t, PoliceVoice.THEM_HOT, PoliceVoice.NOW, PoliceVoice.person(false, 1L)) { b?.let { floatArrayOf(it.x, it.y, 1.5f) } } } else say(t) }
        }
    }
    private fun say(t: String) { Events.post(t, android.graphics.Color.WHITE, "Collega", cooldownMs = 0, life = 2400L + t.length * 40L, speech = true); PoliceVoice.say(t, PoliceVoice.MATE_HOT, PoliceVoice.NOW, PoliceVoice.MATE) }

    // ---------------------------------------------------------------- a word to the others, and a mark on their map
    /** the lines one can say with a tap; [ping]: it leaves a mark where you are, or where they are */
    enum class Word(val short: String, val text: String, val ping: Ping.Kind?) { GO("Vado io", "Vado io, sono il più vicino.", null), HELP("Aiuto!", "Mi serve aiuto qui, subito!", Ping.Kind.HELP), SEEN("Li vedo", "Li ho in vista, sono qui.", Ping.Kind.SUSPECT), HERE("Vieni qui", "Raggiungetemi in questo punto.", Ping.Kind.HERE), BLOCK("Blocco", "Chiudete il canale davanti a loro.", Ping.Kind.BLOCK), OK("Ricevuto", "Ricevuto.", null) }
    @Volatile var tapWord = -1; class Pin(val x: Float, val y: Float, val name: String, val kind: Ping.Kind, val until: Double)
    /** the marks on everybody's map */ @Volatile var pins: List<Pin> = emptyList(); private set; private var ears = false; private var wordT = 0f
    private fun words(dt: Float, boat: Boat) {
        wordT -= dt; if (!ears) { ears = true
            Wire.post.on("radio") { m -> if (m.isEvent && m.who != Wire.me && PoliceRun.on && m.data.isNotEmpty()) Word.values().getOrNull(m.data[0].toInt())?.let { w -> val n = Wire.of(m.who)?.name ?: "Un collega"; Audio.event(Audio.EV_RADIO, 1f); Events.post(w.text, android.graphics.Color.WHITE, n, cooldownMs = 0, life = 3600L, speech = true); PoliceVoice.say(w.text, PoliceVoice.MATE_HOT, PoliceVoice.CALL, PoliceVoice.MATE) } }
            Wire.post.on(Ping.TOPIC) { m -> if (m.isEvent) Ping.read(m.data)?.let { p -> if (p.kind == Ping.Kind.BLOCK && m.who != Wire.me && Wire.of(m.who)?.role == Role.DISPATCHER) raids?.let { q -> q.mine?.takeIf { it.boss }?.let { q.block(it, p.x, p.y) } }       // the control room closes a canal
                val n = if (m.who == Wire.me) "Tu" else Wire.of(m.who)?.name ?: "Un collega"; pins = pins.filter { it.name != n } + Pin(p.x, p.y, n, p.kind, Wire.now() + 25000) } } }
        if (pins.any { it.until < Wire.now() }) pins = pins.filter { it.until >= Wire.now() }
        val w = Word.values().getOrNull(tapWord); tapWord = -1; if (w == null || wordT > 0f) return; wordT = 1.2f; val c = case; val rd = raid; val t = rd?.craft?.filter { !it.police && !it.empty && !it.spare && it.burst < 0f }?.minByOrNull { hypot(it.boat.x - boat.x, it.boat.y - boat.y) }
        Wire.post.event("radio", byteArrayOf(w.ordinal.toByte())); CrewRun.talkT = 2.4f
            // (heard and read here as well: on the phone of whoever rides, the driver's last line used to take its place at once)
            Audio.event(Audio.EV_RADIO, 0.8f); Events.post(w.text, android.graphics.Color.WHITE, "Tu", cooldownMs = 0, life = 3600L, speech = true); PoliceVoice.say(w.text, PoliceVoice.YOU_AIR, PoliceVoice.CALL, PoliceVoice.YOU)
        if (w == Word.BLOCK) { if (c == null || t == null) { Events.post("NESSUNO DA BLOCCARE", Events.INFO, "", cooldownMs = 0); return }
            // on their way, far enough ahead for a boat to get there first
            val r = t.pilot.route; var x = t.boat.x + cos(t.boat.heading) * 170f; var y = t.boat.y + sin(t.boat.heading) * 170f; if (r != null && r.size >= 6) { var l = 0f; var k = (0 until r.size / 2).minByOrNull { hypot(r[it * 2] - t.boat.x, r[it * 2 + 1] - t.boat.y) } ?: 0; while (k + 1 < r.size / 2 && l < 190f) { l += hypot(r[k * 2 + 2] - r[k * 2], r[k * 2 + 3] - r[k * 2 + 1]); k++ }; x = r[k * 2]; y = r[k * 2 + 1] }
            raids?.block(c, x, y); Wire.post.event(Ping.TOPIC, Ping(Ping.Kind.BLOCK, x, y).write()); return }
        w.ping?.let { k -> val at = if (k == Ping.Kind.SUSPECT && t != null) t.boat else boat; Wire.post.event(Ping.TOPIC, Ping(k, at.x, at.y).write()) }
    }

    // ---------------------------------------------------------------- you
    /** which gun: the pistol at the wheel; whoever is carried may take the rifle */ @Volatile var arm = Arm.PISTOL
    /** the sight at the eye: asked for, and how far it is up */ @Volatile var aimed = false; @Volatile var sight = 0f; private set
    /** what has been fitted to the guns: they come with the arrests you have made */
    enum class Part(val at: Int, val title: String) { SCOPE(2, "Mirino telescopico"), LIGHT(5, "Torcia sull'arma"), MAGAZINE(9, "Caricatore maggiorato"), GRIP(14, "Impugnatura anteriore") }
    @Volatile var arrests = 0; private set
    /** the self-test's: everything fitted */ fun film(n: Int) { arrests = n; gun = null }
    fun fitted(p: Part) = arrests >= p.at
    private fun arrested(ctx: Context) { arrests++; ctx.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putInt("police_arrests", arrests).apply(); Armory.gifts(); Weapons.RANKS.firstOrNull { it.second == arrests }?.let { Events.post("PROMOSSO: ${it.first.uppercase()}", Events.GOOD, "nuovo materiale in armeria", cooldownMs = 0, life = 4200L) } }
    private var read = false
    /** the gun of your choice in your hand, with as many rounds in it as when it was put away */ private val rounds = HashMap<Arm, Int>()
    private fun inHand(): Sidearm = gun?.takeIf { it.arm == arm } ?: Sidearm(r.nextLong(), arm, Armory.stats(arm)).also { n -> gun?.let { rounds[it.arm] = it.rounds }; rounds[arm]?.let { n.keep(it) }; gun = n }
    /** something else has been fitted to it */ fun refit() { gun?.let { rounds.remove(it.arm); gun = null } }
    /** no robbery on: the gun is yours to hold all the same (jobs/Armory) */
    private fun free(dt: Float, boat: Boat) { if (ArmedRun.a != null) { gun = null; may = false; return }; val hold = Armory.mayHold(); val g0 = gun; if (!hold && g0 == null) { may = false; aimed = false; sight = 0f; return }; val g = inHand(); ArmedRun.pass(dt); look(dt, g); Armory.idle(dt, g, boat); may = hold; if (!hold && g.up <= 0.02f) { rounds[g.arm] = g.rounds; gun = null } }
    /** an arrest of yours: it counts for your rank */ fun arrestMade(c: Context) = arrested(c)
    /** the finger is held on the trigger: the rifle goes on by itself */ @Volatile var held = false
    /** nearer to the eye, for whoever has [g] in his hand */ fun look(dt: Float, g: Sidearm) { if (!g.wanted || g.reload >= 0f) aimed = false; sight += ((if (aimed && g.up > 0.8f) 1f else 0f) - sight) * min(1f, dt * 1.3f / Armory.toEye(g.arm)) }
    /** the robbery in which they have shot at somebody: from then on, and only there, the officers may */ @Volatile private var shotIn = 0
    val allowed: Boolean get() { val c = case ?: return false; return c.id == shotIn || test == c.id || c.raid?.let { it.stage == Raid.Stage.SHOOTOUT || it.stage == Raid.Stage.STOPPED && it.men.any { m -> m.rounds < 12 } } == true }; /** the test's: as if they had */ @Volatile var test = 0
    private fun shoot(dt: Float, q: Raids, c: Raids.Case, rd: Raid, boat: Boat) {
        if (Controls.screen != com.blazebaal.venice.ui.Screen.NONE || StationVisit.on) { held = false; ArmedRun.tapFire = 0; ArmedRun.tapDraw = false }      // no shooting from a menu or indoors
        ArmedRun.pass(dt); val g = inHand(); look(dt, g); g.eyeK = sight; if (held && g.arm.auto && g.wanted && g.reload < 0f && g.rounds > 0) ArmedRun.tapFire = 1; warnT -= dt
        val hot = rd.stage == Raid.Stage.CHASE || rd.stage == Raid.Stage.SHOOTOUT || rd.stage == Raid.Stage.STOPPED && rd.men.any { it.free }
        may = scene < 0f && !down && !taking && (board == null || board!!.who != Wire.me) && CrewRun.walk == null && (hot && allowed && rd.craft.any { !it.police && !it.empty && !it.spare && hypot(it.boat.x - boat.x, it.boat.y - boat.y) < 260f } || g.wanted); gv.clear()
        if (ArmedRun.tapDraw) { ArmedRun.tapDraw = false; if (may) { g.toggle(gv); if (g.wanted) Controls.cameraMode = 2 } }; if (ArmedRun.tapReload) { ArmedRun.tapReload = false; g.startReload(gv) }; Armory.swap(g, gv)
        if (down || !hot && g.wanted) { calmT += dt; if (down || calmT > 1.6f) { g.holster(gv); aimed = false } } else calmT = 0f
        g.update(dt, (abs(boat.surge) / 22f + abs(boat.impact) * 0.05f).coerceIn(0f, 1f), gv)
        while (ArmedRun.tapFire > 0) { ArmedRun.tapFire--; val e = ArmedRun.eye; if (hot && allowed && !down && !e[0].isNaN() && g.trigger(gv)) round(q, c, rd, e.copyOf(), ArmedRun.barrel.copyOf(), g) }
        for (e in gv) { val k = when (e) { Sidearm.Ev.DRAWN, Sidearm.Ev.AWAY -> 12f; Sidearm.Ev.SHOT -> { PoliceRun.buzz = 1; if (g.st.quiet) (if (g.arm == Arm.SNIPER) 23f else 22f) else if (g.arm == Arm.RIFLE) 20f else if (g.arm == Arm.SNIPER) 21f else 0f }; Sidearm.Ev.CLICK -> 13f; else -> 2f }; Audio.event(Audio.EV_GUN, if (e == Sidearm.Ev.SHOT) 1f else 0.7f, Float.NaN, Float.NaN, k) }; ArmedRun.gunOut2.addAll(gv)
    }
    // ---- how each holds his gun, for the others' screens: which, how far up, where he aims (against his boat), the reloading
    class Held(val arm: Arm, val up: Float, val yaw: Float, val pitch: Float, val reload: Float, val kick: Float, val at: Double, /** what is fitted to it */ val fit: List<Weapons.Att> = emptyList(), /** its lamp, its laser lit */ val lamp: Boolean = false, val laser: Boolean = false, /** its bolt or slide locked back: empty */ val empty: Boolean = false)
    /** ms somebody's gun stays as he last told it */ private const val GUN_KEPT = 4000
    private val guns = java.util.concurrent.ConcurrentHashMap<Int, Held>(); private var toldT = 0f; private var toldUp = false; private var hears = false
    /** a colleague's gun as he holds it now, null: he has none in his hand */ fun gunOf(who: Int): Held? = guns[who]?.takeIf { Wire.now() - it.at < GUN_KEPT }?.let { h -> val s = ((Wire.now() - h.at) / 1000).toFloat(); /* (he says so when he puts it away: a line that stutters doesn't take it out of his hands) */ if (h.reload >= 0f || s > 0.3f) Held(h.arm, h.up, h.yaw, h.pitch, if (h.reload >= 0f) (h.reload + s).let { q -> if (q > 6f) -1f else q } else -1f, if (s > 0.3f) 0f else h.kick, h.at, h.fit, h.lamp, h.laser, h.empty) else h }
    private fun tellGun(dt: Float) {
        if (!hears) { hears = true; Wire.post.on("arm") { m -> if (m.who != Wire.me && m.data.size >= 18) try { java.io.DataInputStream(java.io.ByteArrayInputStream(m.data)).run { val a = Arm.values().getOrElse(readUnsignedByte()) { Arm.PISTOL }; val up = readUnsignedByte() / 255f; guns[m.who] = Held(a, up, readFloat(), readFloat(), readFloat(), readFloat(), Wire.now(), if (available() >= 4) Weapons.of(readInt()) else emptyList()).let { h -> val q = if (available() > 0) readUnsignedByte() else 0; Held(h.arm, h.up, h.yaw, h.pitch, h.reload, h.kick, h.at, h.fit, q and 1 != 0, q and 2 != 0, q and 4 != 0) } } } catch (e: Exception) { } } }
        val g = ArmedRun.gun; val up = (g?.up ?: 0f) > 0.02f; toldT -= dt; if (!Wire.shared || toldT > 0f || !up && !toldUp) return; toldT = 0.11f; toldUp = up; Wire.post.cast("arm", Post.build { writeByte((g?.arm ?: Arm.PISTOL).ordinal); writeByte(((g?.up ?: 0f) * 255f).toInt()); writeFloat(g?.yaw ?: 0f); writeFloat(g?.pitch ?: 0f); writeFloat(g?.reload ?: -1f); writeFloat(g?.kick ?: 0f); writeInt(if (g == null) 0 else Weapons.mask(Armory.fitted(g.arm))); writeByte((if (Armory.light != null) 1 else 0) or (if (Armory.laser != null) 2 else 0) or (if (g?.locked == true) 4 else 0)) })
    }
    /** the poles in the water along a round's way */ fun poles(w: WorldMap, o: FloatArray, d: FloatArray, far: Float): List<FloatArray> { val l = ArrayList<FloatArray>(); val s = ArrayList<FloatArray>(); var t = 6f; while (t < min(far, 130f) + 6f) { s.clear(); w.posts(o[0] + d[0] * t, o[1] + d[1] * t, 9f, s); for (p in s) if (l.none { it[0] == p[0] && it[1] == p[1] }) l.add(p); t += 12f }; return l }
    private fun round(q: Raids, c: Raids.Case, rd: Raid, o: FloatArray, d: FloatArray, g: Sidearm) {
        // (whoever is on your own launch is in no round's way: her box round you used to take the ones you fired downwards)
        val own = aboardWith(Wire.me); val fr = c.officers.filter { it !in own }.mapNotNull { cop(it) }.map { floatArrayOf(it.x, it.y, it.h, 4.1f, 1.25f) }; val more = Obstacles.npc + Obstacles.moored + Obstacles.boats + fr; val m = rd.ray(o, d, more); val p = g.st.power
        // a pole in the way takes it
        val tp = rd.pole(o, d, poles(q.world, o, d, m.t), m.t); if (!tp.isNaN()) { ArmedRun.through(o, d, tp, p); val x = o[0] + d[0] * tp; val y = o[1] + d[1] * tp; val z = o[2] + d[2] * tp; strike(7, x, y, z, -d[0], -d[1], 0.1f, true); q.shot(c, o[0] + d[0] * 0.6f, o[1] + d[1] * 0.6f, o[2] - 0.05f, x, y, z, g.arm.ordinal, 7); return }
        // what it goes into, for the eye and the ear (another's boat: of wood, of iron, or of resin)
        val on = if (m.what == 6) (more.getOrNull(m.n)?.getOrNull(5)?.toInt()).let { if (it == 6) 7 else if (it == 8) 9 else 6 } else m.what
        when (m.what) { 4 -> { q.hitMotor(c, m.n, 0.145f * p); ArmedRun.mark(true) }
            3 -> { ArmedRun.mark(false); val k = rd.craft[m.n].boat; if ((m.x - k.x) * cos(k.heading) + (m.y - k.y) * sin(k.heading) < -rd.craft[m.n].len * 0.3f) q.hitMotor(c, m.n, 0.05f * p) }
            5 -> { val man = rd.men[m.n]; if (man.does == Raid.Does.HANDS) wrong("Si è arreso: non sparare!") else { val w = rd.part(man, m.x, m.y, m.z, d); mineHit.add(c.id to m.n); q.hitMan(c, m.n, 0.36f * p, w.first, w.second); ArmedRun.mark(false) } }
            6 -> wrong("Attento, c'è gente!") }
        if (m.what == 3 || m.what == 4) dents.add(floatArrayOf(o[0], o[1], o[2], d[0], d[1], d[2], m.t))
        strike(on, m.x, m.y, m.z, m.nx, m.ny, m.nz, true); ArmedRun.through(o, d, m.t, p); q.shot(c, o[0] + d[0] * 0.6f, o[1] + d[1] * 0.6f, o[2] - 0.05f, m.x, m.y, m.z, g.arm.ordinal, on)
    }
    private fun wrong(t: String) { civil++; if (warnT <= 0f) { warnT = 5f; say(t) } }
    /** the pull towards the engine, or the man, you are nearly on: yaw and pitch to add this frame */
    fun assist(dt: Float, eye: FloatArray, head: Float, o: FloatArray) {
        o[0] = 0f; o[1] = 0f; val rd = raid ?: return; val g = gun ?: return; if (!may || g.up < 0.9f) return; var best = 9f; var by = 0f; var bp = 0f; var bd = 0f
        for (c in rd.craft) { if (c.police || c.empty || c.burst >= 0f) continue; val m = rd.motorAt(c); val dx = m[0] - eye[0]; val dy = m[1] - eye[1]; val d = hypot(dx, dy); if (d > 95f) continue; val ey = Pilot.wrap(atan2(dy, dx) - head - g.yaw); val ep = atan2(m[2] - eye[2], d) - g.pitch; val off = hypot(ey, ep); if (off < best) { best = off; by = ey; bp = ep; bd = d } }
        val cone = (0.035f + 1.6f / max(8f, bd)) * (1f - 0.6f * sight); if (best > cone) return; val k = min(1f, dt * 3f) * (1f - best / cone * 0.6f); o[0] = by * k; o[1] = bp * k
    }
    private fun hit(k0: Float) { val k = k0 * Armory.guard; hp = max(if (taking) 0.12f else 0f, hp - k); hurtT = 0f; mendT = 0f; PoliceRun.buzz = 2; if (down) { downT = 0f; help = 0f; gun?.holster(ArrayList()); Events.post("SEI A TERRA", Events.WARN, if (officers().isEmpty()) "un equipaggio sta venendo da te" else "chiedi aiuto ai colleghi", cooldownMs = 0); PoliceRun.onAir("Collega", "Agente a terra! Serve aiuto, subito!") } }
    private fun up(t: String) { hp = 0.55f; downT = 0f; help = 0f; if (t.isNotEmpty()) Events.post("DI NUOVO IN PIEDI", Events.GOOD, t, cooldownMs = 0) }
    private fun body(dt: Float, boat: Boat) {
        if (down) { downT += dt; val near = Wire.officers().any { o -> o.health > 0f && cop(o.who)?.let { hypot(it.x - boat.x, it.y - boat.y) < 220f } == true }; val wait = if (near) 28f else 9f; if (downT > wait - 3.5f) help = ((downT - wait + 3.5f) / 3.5f).coerceIn(0f, 1f); if (downT > wait) up("L'equipaggio di soccorso ti ha rimesso in piedi") }
        else { mendT += dt; if (mendT > 7f && hp < 1f) hp = min(1f, hp + dt * 0.05f) }
        // a colleague who is down, right here
        val o = if (down || abs(boat.surge) > 3f) null else Wire.officers().filter { it.health <= 0f }.minByOrNull { k -> cop(k.who)?.let { hypot(it.x - boat.x, it.y - boat.y) } ?: 999f }?.takeIf { k -> cop(k.who)?.let { hypot(it.x - boat.x, it.y - boat.y) < 14f } == true }
        canHelp = o?.name ?: ""; if (o == null) { helping = 0f; tapHelp = false; if (!down) help = 0f } else { if (tapHelp) { tapHelp = false; if (helping <= 0f) helping = 0.01f }; if (helping > 0f) { helping += dt; help = min(1f, helping / 3.5f); if (helping > 3.5f) { helping = 0f; help = 0f; Wire.post.event("heal/" + Post.hex(o.who)); Events.post("COLLEGA RIANIMATO", Events.GOOD, o.name, cooldownMs = 0) } } }
    }
    // ---- the arrest (core/Arrest): the launch comes alongside by itself and lies there, one of you goes over for him
    /** where the launch is led to beside their boat and held while somebody is over there; [p]: x, y, heading in THEIR frame */
    private class Board(val case: Int, val man: Int, val who: Int, val mate: Boolean, val craft: Raid.Craft, val p: FloatArray, val side: Float, val against: Boolean) { var t = 0f; var v = 0f; var sent = -1f }
    private val passed = HashSet<Pair<Int, Int>>(); /** the driver can't lay her alongside for me: done from where we lie */ @Volatile private var dipFor = 0
    private var board: Board? = null; private var ears2 = false; private var askT = 0f; private var asked = 0; private var dip = 0f
    /** the wheel is led: jobs/PoliceRun hands it to the renderer */ var auto: Pursuit.Auto? = null; get() = field?.takeIf { System.nanoTime() - ledAt < 700_000_000L }; private set(v) { field = v; ledAt = System.nanoTime() }
    @Volatile private var ledAt = 0L      // whatever happens to the robbery's own frame, the wheel comes back by itself
    /** alone aboard: the colleague can go instead of you */ @Volatile var canMate = false; private set; /** he is being fetched */ val boarding get() = board?.let { it.sent < 0f } == true
    /** this officer is over there now: he isn't at his place in his own boat */
    fun away(who: Int): Boolean { val l = raids?.cases ?: return false; for (c in l) { val rd = c.raid ?: continue; for (m in rd.men) if (m.does == Raid.Does.TAKEN && m.by == who && !m.mate) return true }; return false }
    /** I have skipped the rest of this one: it goes on for the others, I look out from my own boat */ @Volatile var unseen = false; private set; private var skipT = -1f
    /** you are; your colleague is */ val taking get() = away(Wire.me); val mateAway get() = raid?.men?.any { it.does == Raid.Does.TAKEN && it.by == Wire.me && it.mate } == true
    private fun alongside(c: Raids.Case, rd: Raid, m: Raid.Man, who: Int, mate: Boolean, boat: Boat): Boolean {
        if (board != null || CrewRun.riding || down || scene >= 0f) return false; val k = rd.craft[m.craft]; val keep = officers().filter { it.who != Wire.me }.mapNotNull { cop(it.who) }.filter { hypot(it.x - boat.x, it.y - boat.y) > 1f }.map { floatArrayOf(it.x, it.y, it.h) }
        val q = rd.beside(k, rd.spot(m)[0], 4.1f, 1.25f, 0.24f, -1.95f, boat.x, boat.y, boat.heading, keep = keep) ?: return false; val b = k.boat; val co = cos(b.heading); val si = sin(b.heading); val dx = q[0] - b.x; val dy = q[1] - b.y
        board = Board(c.id, m.n, who, mate, k, floatArrayOf(dx * co + dy * si, -dx * si + dy * co, Pilot.wrap(q[2] - b.heading)), q[3], q[4] > 0f).also { it.v = abs(boat.surge) }; if (gun?.wanted == true) gun?.holster(ArrayList()); return true
    }
    private fun arrest(dt: Float, q: Raids, c: Raids.Case, rd: Raid, boat: Boat) {
        if (!ears2) { ears2 = true; Wire.post.on("board/") { m -> if (m.isEvent && m.topic == "board/" + Post.hex(Wire.me) && m.data.size >= 5) try { val d = java.io.DataInputStream(java.io.ByteArrayInputStream(m.data)); val id = d.readInt(); val n = d.readUnsignedByte(); val k = case; val r2 = k?.raid; val man = r2?.men?.getOrNull(n); val b = me
            if (k == null || k.id != id || r2 == null || man == null || b == null || man.does != Raid.Does.HANDS || m.who !in aboardWith(Wire.me)) { }
            else if (!alongside(k, r2, man, m.who, false, b)) { if (board?.man != n && !taking) Wire.post.event("boardno/" + Post.hex(m.who), Post.build { writeByte(n) }) }
            else Events.post("ACCOSTI", Events.INFO, "${Wire.of(m.who)?.name ?: "Il collega"} sale a prenderlo", cooldownMs = 0) } catch (e: Exception) { } }
            Wire.post.on("boardno/") { m -> if (m.isEvent && m.topic == "boardno/" + Post.hex(Wire.me) && m.data.isNotEmpty() && askT > 0f && (m.data[0].toInt() and 255) == asked) dipFor = 1 } }
        if (!taking) { unseen = false; if (scene < 0f) tapSkip = false } else if (tapSkip) { tapSkip = false; if (!unseen && skipT < 0f) skipT = 0f }
        val b = board; val m = if (down || scene >= 0f || b != null || taking || askT > 0f) null else rd.arrestable(boat.x, boat.y, boat.surge); canCuff = m != null; canMate = m != null && !CrewRun.riding && CrewRun.aboard.isEmpty()
        if (askT > 0f) { askT -= dt; if (taking) askT = 0f else if (askT <= 0f) say("Qui non riesco ad accostare, avviciniamoci ancora.") }
        var go = tapCuff; var send = tapMate; tapCuff = false; tapMate = false
        // no place left on the bench: it says so by itself, and a patrol with places free comes alongside for him
        if (m != null && loaded(c, rd) >= StationRun.ROOM) { canCuff = false; canMate = false; if (go || passed.add(c.id to m.n)) { q.pass(c, m.n); Events.post("PILOTINA PIENA", Events.WARN, "avete già tre fermati: arriva una pattuglia con posti liberi e lo prende lei", cooldownMs = 0, life = 5200L); PoliceRun.onAir("Pattuglia due", "Abbiamo posto noi: lasciatelo lì, ci affianchiamo.") }; go = false; send = false }
        if (dipFor != 0) { val n = asked; if (rd.men.getOrNull(n)?.does == Raid.Does.HANDS && rd.arrestable(boat.x, boat.y, 0f)?.n == n) { askT = 0f; dip = 1.2f }; dipFor = 0 }
        if (m != null && (go || send && canMate)) {
            if (CrewRun.riding) { askT = 9f; asked = m.n; gun?.takeIf { it.wanted }?.holster(ArrayList()); Wire.post.event("board/" + Post.hex(CrewRun.driverWho), Post.build { writeInt(c.id); writeByte(m.n) }) }
            else if (!alongside(c, rd, m, Wire.me, send, boat)) { dip = 1.2f; asked = m.n }      // no water for a boat beside them: done in the dark
        }
        if (skipT >= 0f) { val was = skipT; skipT += dt; black = if (skipT < 0.4f) skipT / 0.4f else if (skipT < 0.9f) 1f else max(0f, 1f - (skipT - 0.9f) / 0.5f); if (was < 0.4f && skipT >= 0.4f) { unseen = true; if (Cut.alone()) rd.men.firstOrNull { it.does == Raid.Does.TAKEN && it.by == Wire.me && !it.mate }?.let { q.finish(c, it.n) } }; if (skipT > 1.4f) { skipT = -1f; black = 0f } }
        if (dip > 0f) { val w = dip; dip = max(0f, dip - dt); if (w > 0.6f && dip <= 0.6f) q.cuff(c, asked); if (scene < 0f) black = (1f - abs(dip - 0.6f) / 0.6f * 1.4f + 0.4f).coerceIn(0f, 1f).let { if (dip <= 0f) 0f else it } }
        if (b == null) { auto = null; return }
        val man = rd.men.getOrNull(b.man); b.t += dt; if (b.sent >= 0f) b.sent += dt; val mine = man != null && man.does == Raid.Does.TAKEN && man.by == b.who
        if (man == null || b.case != c.id || man.out || down || scene >= 0f || b.sent > 3f && !mine || b.sent < 0f && (man.does != Raid.Does.HANDS || b.t > 16f)) { if (b.sent < 0f && b.t > 16f && man?.does == Raid.Does.HANDS) { dip = 1.2f; asked = b.man }; board = null; auto = null; return }
        // first level with the place and clear of their side, then in
        val k = b.craft.boat; val co = cos(k.heading); val si = sin(k.heading); val px = k.x + b.p[0] * co - b.p[1] * si; val py = k.y + b.p[0] * si + b.p[1] * co; val ph = Pilot.wrap(k.heading + b.p[2]); val along = abs((boat.x - px) * co + (boat.y - py) * si); val turn = abs(Pilot.wrap(ph - boat.heading))
        val out = if (b.sent >= 0f) 0f else (1.9f * ((along - 0.4f) / 2.5f).coerceIn(0f, 1f) + 1.2f * ((turn - 0.1f) / 0.6f).coerceIn(0f, 1f)) * b.side; val tx = px - si * out; val ty = py + co * out; val e = hypot(tx - boat.x, ty - boat.y); b.v = min(3.6f, 0.22f + e * 0.6f).coerceAtMost(b.v + dt * 1.6f + 0.02f); val g = min(e, b.v * dt); val u = max(1e-4f, e)
        val x = boat.x + (tx - boat.x) / u * g; val y = boat.y + (ty - boat.y) / u * g; val h = Pilot.wrap(boat.heading + Pilot.wrap(ph - boat.heading).coerceIn(-0.7f * dt, 0.7f * dt)); auto = Pursuit.Auto(x, y, h)
        if (b.sent < 0f && hypot(px - x, py - y) < 0.10f && abs(Pilot.wrap(ph - h)) < 0.04f) { b.sent = 0f; q.arrest(c, b.man, b.who, b.mate, b.side, b.against) }
    }
    // ---- seen from beside them while it is you: from where nothing stands in the way, kept until it is over
    private val shot = FloatArray(6); private var shotOf = -1; private var shotAt = 0; private val lookAt = FloatArray(3)
    private fun arrestCam(): FloatArray? {
        val rd = raid ?: return null; if (unseen) return null; val m = rd.men.firstOrNull { it.does == Raid.Does.TAKEN && it.by == Wire.me && !it.mate } ?: run { shotOf = -1; return null }; val c = rd.craft[m.craft]; val s = rd.spot(m); val a = Arrest(m.seed); a.at(m.t); val w = raids?.world
        val fresh = shotOf != m.n; if (fresh) { shotOf = m.n; val free = VIEWS.indices.map { i -> val v = VIEWS[i]; var bad = 0f; for (q in 1..4) { val p = rd.world(c, s[0] + v[0] * q / 4f, v[1] * m.side * q / 4f, 0f); if (w != null) bad += w.solid(p[0], p[1]) * q }; bad + i * 0.2f }; shotAt = free.indices.minByOrNull { free[it] } ?: 0 }
        val v = VIEWS[shotAt]; val e = rd.world(c, s[0] + v[0], v[1] * m.side, v[2]); val over = when { a.step <= Arrest.Step.COVER -> 0.75f; a.step == Arrest.Step.OVER -> 0.75f - 0.6f * a.k; a.step == Arrest.Step.BACK -> 0.15f + 0.85f * a.k; a.step > Arrest.Step.BACK -> 1f; else -> 0.1f }; val low = if (a.step in Arrest.Step.KNEEL..Arrest.Step.SEARCH) 0.95f else 1.25f
        val t = rd.world(c, s[0] - (if (a.step >= Arrest.Step.SEAT) 0.4f else 0f), m.side * over * (c.beam / 2f + 0.9f), low); for (i in 0..2) lookAt[i] = if (fresh) t[i] else lookAt[i] + (t[i] - lookAt[i]) * 0.06f
        shot[0] = e[0]; shot[1] = e[1]; shot[2] = e[2] - c.boat.z; for (i in 0..2) shot[3 + i] = lookAt[i]; return shot
    }
    private fun point(dt: Float, c: Raids.Case, rd: Raid, boat: Boat) {
        // the helicopter comes to two in three of those who shoot, for everybody who is on it
        val lead = rd.craft.filter { !it.police && !it.empty && !it.spare }.let { l -> l.firstOrNull { it.burst < 0f } ?: l.firstOrNull() }; prey = if (rd.stage in Raid.Stage.SHOOTOUT..Raid.Stage.CUSTODY) lead?.boat else null; preyStill = rd.stage >= Raid.Stage.STOPPED
        if (prey != null && rd.stage == Raid.Stage.SHOOTOUT && rd.stageT > 6f && skyFor != c.id) { skyFor = c.id; if (c.boss && ((rd.seed and 0x7fffffff) % 3 != 0 || com.blazebaal.venice.render.DayCycle.night > 0.4f)) HeliOps.force = true }
        wpT -= dt; if (wpT > 0f) return; wpT = 0.8f; val t = rd.craft.filter { k -> !k.police && !k.empty && rd.men.any { it.craft == k.n && !it.out } }.minByOrNull { hypot(it.boat.x - boat.x, it.boat.y - boat.y) }; val i = c.inc ?: return
        if (rd.stage >= Raid.Stage.CUSTODY) { if (pinned) { pinned = false; GameState.clearWaypoint() }; return }
        pinned = true; GameState.jobWaypoint(t?.boat?.x ?: i.x, t?.boat?.y ?: i.y, "Rapina")
    }

    // ---------------------------------------------------------------- the end: theirs towed away, then "good job"
    private fun end(dt: Float, c: Raids.Case, rd: Raid, boat: Boat) {
        val j = tows?.job(c.id)?.takeIf { it.ways.isNotEmpty() }; val p = j?.raid?.prize?.boat; if (scene < 0f && rd.stage >= Raid.Stage.TOW && sceneOf != c.id && j != null) { sceneOf = c.id; tapSkip = false; mine(j); if (c.there > 6f && p != null && hypot(p.x - boat.x, p.y - boat.y) < 400f && j.raid.tug?.boat?.let { hypot(it.x - p.x, it.y - p.y) < 26f } == true) { scene = 0f; gun?.holster(ArrayList()) } }
        if (scene < 0f) { if (rd.stage == Raid.Stage.CLOSED && c.shut > 0.6f) close(c); return }
        if (tapSkip) { tapSkip = false; if (scene < SCENE_S - 1.4f) scene = SCENE_S - 1.4f }
        scene += dt; val s = scene; black = if (s < 0.5f) s / 0.5f else if (s < 0.75f) 1f else if (s < 1.3f) 1f - (s - 0.75f) / 0.55f else if (s < SCENE_S - 1.4f) 0f else if (s < SCENE_S - 0.8f) (s - SCENE_S + 1.4f) / 0.6f else if (s < SCENE_S - 0.5f) 1f else max(0f, (SCENE_S - s) / 0.5f)
        if (s > SCENE_S) { scene = -1f; black = 0f; close(c) }
    }
    /** SALTA */ @Volatile var tapSkip = false
    /** whom I arrested sits on my stern bench until I bring him in */
    private fun mine(j: Tows.Job) = mine(j.raid)
    /** from the moment the second cuff clicks they are the launch's, not the robbery's: whatever becomes of that one - another call, a colleague who loses the link, a tow that never comes - they stay on the bench until they are handed in */
    private fun keepHold() { if (CrewRun.riding) return; for (c in raids?.cases ?: return) c.raid?.let { mine(it) } }
    private fun mine(rd: Raid) { if (rd.id == quiet) return; val w = aboardWith(Wire.me); val l = rd.men.filter { it.does == Raid.Does.CUFFED && it.by in w && (rd.id to it.n) !in had }; for (m in l) had.add(rd.id to m.n); val j = rd; if (l.isNotEmpty() && !CrewRun.riding) StationRun.bring(j.id, l.sortedBy { it.bench }.map { it.n to it.seed }, l.sortedBy { it.bench }.map { it.look }, me?.x ?: 0f, me?.y ?: 0f) }
    private fun close(c: Raids.Case) { if (c.pay == 2) say(GOOD.random()); PoliceRun.card(); raids?.leave(c); reset() }
    /** your launch is right in front of the last picture's camera */ @Volatile var hides = false; private set
    val filming get() = scene > 0.7f && scene < SCENE_S - 0.65f
    /** low over the water beside them as they go by, turning after them */
    private val cam = FloatArray(6)
    fun camera(): FloatArray? {
        watch?.let { return it }; hides = false; if (!filming) return arrestCam(); val rd = tows?.job(sceneOf)?.raid ?: return null; if (!rd.picture((scene - 0.7f) / (SCENE_S - 1.3f), cam, me?.x ?: 1e6f, me?.y ?: 1e6f)) return null; return cam
    }
    private fun paid(c: Raids.Case, ctx: Context) {
        val rd = c.raid ?: return; val n = c.officers.size.coerceAtLeast(1); val by = rd.men.count { it.by == Wire.me }; val caught = rd.men.count { it.does == Raid.Does.CUFFED || it.does == Raid.Does.DOWN && (c.id to it.n) !in mineHit }
        val e = JobRules.eurHour / 3600f * (210f + 45f * rd.men.size) * 1.5f * (0.5f + 0.5f * caught / max(1, rd.men.size)) * (1f + 0.06f * by) * max(0.6f, 1f - 0.08f * civil) * max(0.25f, 1f - 0.35f * felled)
        val st = ((if (civil == 0 && caught == rd.men.size) 5 else if (caught * 2 >= rd.men.size) 4 else 3) - 2 * felled).coerceAtLeast(1); if (felled > 0) PoliceRun.blame(0.6f * felled); val t = "$caught su ${rd.men.size} presi" + (if (by > 0) ", $by da te" else "") + (if (felled > 0) " · $felled a terra per mano tua" else "") + (if (rd.loot > 0) " · refurtiva ${rd.loot - rd.cases.count { !it.got }}/${rd.loot}" else "") + (if (n > 1) " · in $n agenti" else ""); PoliceRun.bonus(e, st, t, ctx)
    }
    /** a boat of theirs that is running or shooting, the traffic keeps clear of it */
    fun hot(): Boat? = raids?.cases?.firstNotNullOfOrNull { c -> c.raid?.takeIf { it.stage == Raid.Stage.CHASE || it.stage == Raid.Stage.SHOOTOUT }?.craft?.firstOrNull { !it.police && !it.empty && !it.spare && it.burst < 0f }?.boat }
    fun patrols(x: Float, y: Float, f: (Int, Float, Float) -> Unit) { val l = raids?.cases ?: return; for (c in l) { val q = c.raid ?: continue; for (k in q.craft) if (q.stage < Raid.Stage.CUSTODY || k.medic) if (k.police && !k.empty && !k.set && !(k.medic && k.burst >= 0f) && hypot(k.boat.x - x, k.boat.y - y) < 800f) f(k.n, k.boat.x, k.boat.y) } }
    private var heardOf: List<FloatArray>? = null; private var heardN: List<FloatArray> = emptyList(); private val motors = HashMap<Int, FloatArray>()
    /** their engines with everybody else's, in LiveBoats.audio's format */
    fun sounds(others: List<FloatArray>, x: Float, y: Float): List<FloatArray> {
        val l = near(x, y, 420f); if (l.isEmpty()) return others
        val out = ArrayList<FloatArray>(others.size + 4); for (q in l) for (k in q.craft) { if (k.empty || k.burst >= 0f || hypot(k.boat.x - x, k.boat.y - y) > 420f) continue; val id = 990100 + (q.id % 50) * 10 + k.n; val e = motors.getOrPut(id) { FloatArray(9) }; val v = abs(k.boat.surge); e[0] = k.boat.x; e[1] = k.boat.y; e[2] = k.boat.surge; e[3] = 9f; e[4] = 0f; e[5] = (0.16f + 0.84f * v / 26f).coerceIn(0f, 1f); e[6] = k.boat.heading; e[7] = id.toFloat(); e[8] = 1f; out.add(e) }
        if (out.isEmpty()) return others; if (heardOf === others && heardN.size == others.size + out.size) return heardN; heardOf = others; out.addAll(0, others); heardN = out; return out
    }
    /** their boats, to run into and to be drawn over */
    fun solids(): List<FloatArray> = everywhere().flatMap { it.solids() }; fun hulls(): List<FloatArray> = everywhere().flatMap { it.hulls() }
    fun near(x: Float, y: Float, d: Float): List<Raid> = everywhere().filter { q -> q.craft.any { !it.empty && hypot(it.boat.x - x, it.boat.y - y) < d } }
    /** the robberies, each as it is to be seen: once its boats are on the way to the station, those (core/net/Tows) */
    private fun everywhere(): List<Raid> { val t = tows?.jobs ?: emptyList<Tows.Job>(); return (raids?.cases?.mapNotNull { it.raid }?.filter { r -> r.stage != Raid.Stage.CLOSED && t.none { it.id == r.id && it.ways.isNotEmpty() } } ?: emptyList()) + t.filter { it.ways.isNotEmpty() }.map { it.raid } }
    @Volatile var tows: Tows? = null; private set; private var planning = 0
    /** it is over: the journeys of its boats, worked out once, by the phone that ran it */
    private fun send(c: Raids.Case, world: WorldMap) { val rd = c.raid ?: return; val w = tows ?: return; if (rd.stage != Raid.Stage.TOW || rd.sent || planning == c.id || w.job(c.id) != null) return; planning = c.id; val copy = Raid(world, rd.id, rd.seed, rd.x0, rd.y0); copy.hear(rd.write(), first = true); val busy = BooleanArray(Station.sites.size) { StationRun.berths.held(it, 0) }
        exec.execute { val l = try { w.plan(copy, planner ?: RoutePlanner(world).also { planner = it }) { !busy[it] } } catch (e: Throwable) { android.util.Log.e("Venice", "raid tow", e); emptyList() }; back.add { if (rd.stage == Raid.Stage.TOW) { if (l.isNotEmpty()) w.send(rd, l); rd.sent = true } } } }
    /** a patrol for somebody in handcuffs on a quay: [then] true when it is on its way */
    fun collect(id: Int, seed: Int, look: String, stop: FloatArray, world: WorldMap, then: (Boolean) -> Unit) { val w = tows ?: return then(false); val busy = BooleanArray(Station.sites.size) { StationRun.berths.held(it, 0) }
        exec.execute { val l = try { w.fetch(id, seed, look, stop, planner ?: RoutePlanner(world).also { planner = it }) { !busy[it] } } catch (e: Throwable) { android.util.Log.e("Venice", "collect", e); null }; back.add { if (l != null) w.send(l.first, listOf(l.second)); then(l != null) } } }
    /** one frame of whatever is on its way */
    private fun haul(dt: Float, boat: Boat, world: WorldMap) {
        val w = tows ?: Tows(world, Wire.post) { Wire.now() }.also { tows = it }; val e = eyeAt; w.tick(dt, if (e[0].isNaN()) boat.x else e[0], if (e[0].isNaN()) boat.y else e[1], boat.time, boat.waveAmp, raids?.clerk != false)
        val d = BooleanArray(Station.sites.size) { k -> w.jobs.any { j -> j.ways.any { it.site == k } } }; if (!d.contentEquals(Station.due)) Station.due = d
        for (j in w.done) for (c in j.ways) if (c.site >= 0) c.prizes.firstOrNull()?.let { p -> j.raid.craft.getOrNull(p.n)?.let { StationRun.seized(c.site, it.model, j.id.toLong()) } }; w.done.clear()
    }
    /** the picture's eye (the renderer's) */ val eyeAt = floatArrayOf(Float.NaN, 0f, 0f)

    /** where the arrest is looked at from: ahead of him, to the far side (their frame, y times the launch's side), how high */ private val VIEWS = arrayOf(floatArrayOf(3.3f, -2.1f, 2.15f), floatArrayOf(-3.6f, -2.1f, 2.25f), floatArrayOf(4.4f, 1.2f, 2.6f), floatArrayOf(-4.6f, 1.0f, 2.7f))
    const val SCENE_S = 13f
    private val SHOPS = listOf("gioielleria", "tabaccheria", "banca", "bottega del vetro", "farmacia", "ufficio postale")
    private val GOOD = listOf("Ottimo lavoro. Davvero.", "Bel lavoro, tutti quanti.", "Presi. Ottimo lavoro!")
    private val THEIRS = setOf("yield", "bluff")
    private val LINES = mapOf("flee" to listOf("Eccoli, partono! Stagli dietro!", "Hanno mollato gli ormeggi, vai!"), "shots" to listOf("Ci sparano addosso! Tieni giù la testa!", "Spari! Sono armati!"), "burst" to listOf("Motore andato! Sono fermi!", "Colpito il motore, non vanno più da nessuna parte!"),
        "yield" to listOf("Basta, basta! Mi arrendo!", "Non sparate! Ci arrendiamo!"), "bluff" to listOf("Fossi matto!", "Mai, avete capito?"), "medics" to listOf("Arriva l'ambulanza, fatele posto!", "Ecco l'idroambulanza."), "taken" to listOf("Lo portano al Civile.", "L'hanno preso loro, va in ospedale."), "down" to listOf("Uno è a terra. Chiama l'ambulanza.", "È ferito, ma respira."), "escaped" to listOf("Una barca l'abbiamo persa.", "Li abbiamo persi, accidenti."), "change" to listOf("Hanno cambiato barca! Occhio, adesso è un'altra!"), "apart" to listOf("Le barche si sono staccate! Riproviamo."), "stop" to listOf("Fermo! Ha le mani alzate!"), "block" to listOf("Ricevuto: una pattuglia chiude il canale nel punto indicato."), "noblock" to listOf("Lì non possiamo mettere un blocco."))
}
