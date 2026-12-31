// The chase after armed people in the running game (core/Armed): when a chase turns into one, your thumb's taps, what is heard and
// said, the boats that come, the cut to the engine, the fade at the end, trying again. Drawn by render/ArmedScene, buttons in
// ui/ArmedHud. The GL thread's, but for the taps.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import kotlin.math.*

object ArmedRun {
    @Volatile var a: Armed? = null; private set
    // ---- the HUD's taps
    @Volatile var tapDraw = false; @Volatile var tapFire = 0; @Volatile var tapReload = false
    /** what the HUD shows: may you draw, the hit marker (s since; 9: none), black over everything 0..1 */
    @Volatile var hitT = 9f; private set; @Volatile var hitMotor = false; private set; @Volatile var black = 0f; private set
    val gunOut get() = gun?.wanted == true
    /** the gun in your hand, whichever of the two it is for: this chase, or the robbery with the others (jobs/RaidRun) */
    val gun: Sidearm? get() = a?.gun ?: RaidRun.gun
    /** the thumb has the gun's buttons */ val may get() = a?.let { it.step == Armed.Step.FIGHT && canDraw || it.gun.wanted } ?: RaidRun.may
    val sound get() = a?.mine ?: RaidRun.hp
    fun mark(motor: Boolean) { hitT = 0f; hitMotor = motor }
    fun pass(dt: Float) { hitT += dt }
    /** rounds that have just left your boat, from inside or from the deck: from (x, y, z), which way (3), how far they went, how strong (render/ArmedScene looks whether the windscreen was in the way) */ val gone = ArrayList<FloatArray>()
    fun through(o: FloatArray, d: FloatArray, far: Float, power: Float) { gone.add(floatArrayOf(o[0], o[1], o[2], d[0], d[1], d[2], far, power)); while (gone.size > 12) gone.removeAt(0) }
    /** where you shoot from and which way, from the renderer: the eye, then the barrel */
    val eye = floatArrayOf(Float.NaN, 0f, 0f); val barrel = FloatArray(3)
    /** what happened, for the scene; it empties it */
    val out = ArrayList<Armed.Ev>(); val gunOut2 = ArrayList<Sidearm.Ev>()
    /** the cut: seconds into it, -1 none; its camera (eye, look at) */
    @Volatile var cut = -1f; private set; private val cam = FloatArray(6); private var cutSide = 1f
    @Volatile var force = false; /** SALTA */ @Volatile var tapSkip = false
    private var lastLine = ""; private var failT = -1f; private var start: FloatArray? = null; private val ev = ArrayList<Armed.Ev>(); private val gv = ArrayList<Sidearm.Ev>(); private val r = java.util.Random(); private var again = 0; private var overT = 0f; private val pev = ArrayList<Pursuit.Ev>()
    /** a chase begins: is it one of these? Smugglers and robbers, some of them; never the first jobs */
    fun begins(p: Pursuit, done: Int, bx: Float, by: Float, bh: Float) {
        if (p.armed != null || a != null) return; val k = p.call.kind; val may = k == PoliceCall.Kind.SMUGGLE || k == PoliceCall.Kind.STOLEN && p.call.skill == PoliceCall.Skill.EXPERT
        if (!force && !(may && done >= 3 && r.nextFloat() < 0.45f)) return
        force = false; open(p, bx, by, bh); again = 0
    }
    private fun open(p: Pursuit, bx: Float, by: Float, bh: Float) { val q = Armed(p.world, p, r.nextLong()); p.armed = q; a = q; rounds.clear(); RaidRun.arm = Arm.PISTOL; q.gun = Sidearm(r.nextLong(), Arm.PISTOL, Armory.stats(Arm.PISTOL)); start = floatArrayOf(bx, by, bh, p.boat.x, p.boat.y, p.boat.heading); failT = -1f; cut = -1f; hitT = 9f; out.clear(); tapFire = 0; tapDraw = false; tapReload = false }
    /** the test menu's: from this step on */
    fun jump(s: Armed.Step) { jumpTo = s }
    private var jumpTo: Armed.Step? = null; private val rounds = HashMap<Arm, Int>()
    fun stop() { jumpTo = null; a?.p?.armed = null; a = null; cut = -1f; black = 0f; failT = -1f; out.clear(); force = false }

    private fun line(s: ChaseLines.Step, who: String) {
        val t = ChaseLines.pick(s, who, r, lastLine) ?: return; lastLine = t; val q = a ?: return; val b = q.p.boat; val his: () -> FloatArray? = { floatArrayOf(b.x, b.y, 1.5f) }; val mine: () -> FloatArray? = { floatArrayOf(GameState.x, GameState.y, 2.6f) }; val V = PoliceVoice; val hot = if (q.step == Armed.Step.FIGHT) V.NOW else V.CALL
        when (who) {
            "room" -> PoliceRun.onAir(PatrolRadio.ROOM, t); "air" -> PoliceRun.onAir(PatrolRadio.YOU, t); "patrol" -> PoliceRun.onAir(q.mates.randomOrNull()?.name ?: "Pattuglia due", t)
            "falco" -> { if (HeliOps.heli == null) return; PoliceRun.onAir(HeliOps.NAME, t) }
            "sky" -> { val h = HeliOps.heli ?: return; V.say(t, V.FALCO_LOUD, hot) { floatArrayOf(h.x, h.y, h.z) } }
            "loud" -> { show("Tu", t); V.say(t, V.YOU_LOUD, hot, V.YOU, mine) }; "mate" -> { show("Collega", t); V.say(t, V.MATE_HOT, hot, V.MATE) }; "them" -> { show("Sospetto", t); V.say(t, V.THEM_HOT, hot, V.person(false, 1L), his) }
        }
    }
    private fun show(who: String, t: String) = Events.post(t, android.graphics.Color.WHITE, who, cooldownMs = 0, life = 2200L + t.length * 40L, speech = true)

    /** [way]: finds a route off the thread for a boat of that beam, one at a time; [place]: a spot for a patrol out of sight */
    fun tick(dt: Float, boat: Boat, world: WorldMap, plan: (FloatArray, (FloatArray?) -> Unit) -> Unit, ctx: android.content.Context) {
        val q = a ?: return; val p = q.p; hitT += dt
        ev.clear(); gv.clear(); jumpTo?.let { jumpTo = null; q.jump(it, ev); if (it == Armed.Step.BURST) canDraw = true }; q.update(dt, boat.x, boat.y, boat.heading, boat.surge, ev)
        // ---- the gun
        if (tapDraw) { tapDraw = false; if (q.step <= Armed.Step.FIGHT && canDraw || q.gun.wanted) { q.gun.toggle(gv); if (q.gun.wanted) Controls.cameraMode = 2 } }
        if (tapReload) { tapReload = false; q.gun.startReload(gv) }
        // the other weapon, with as many rounds in it as when it was put away
        Armory.swap(q.gun, gv); if (q.gun.arm != RaidRun.arm) { rounds[q.gun.arm] = q.gun.rounds; q.gun = Sidearm(r.nextLong(), RaidRun.arm, Armory.stats(RaidRun.arm)).also { n -> rounds[n.arm]?.let { n.keep(it) } } }; if (RaidRun.held && q.gun.arm.auto && q.gun.wanted && q.gun.reload < 0f && q.gun.rounds > 0) tapFire = 1; q.gun.eyeK = RaidRun.sight
        RaidRun.look(dt, q.gun); q.gun.update(dt, (abs(boat.surge) / 22f + abs(boat.impact) * 0.05f).coerceIn(0f, 1f), gv)
        while (tapFire > 0) { tapFire--; if (q.free && !eye[0].isNaN() && q.gun.trigger(gv)) { val o = eye.copyOf(); val d = barrel.copyOf(); through(o, d, 60f, q.gun.st.power); q.shoot(o, d, Obstacles.npc + Obstacles.moored + Obstacles.boats, ev) } }
        if (q.step >= Armed.Step.STOPPED && q.gun.wanted && q.stepT > 6f) q.gun.holster(gv)
        for (e in gv) when (e) { Sidearm.Ev.DRAWN, Sidearm.Ev.AWAY -> snd(12, 0.8f); Sidearm.Ev.SHOT -> { val g = q.gun; snd(if (g.st.quiet) (if (g.arm == Arm.SNIPER) 23 else 22) else if (g.arm == Arm.RIFLE) 20 else if (g.arm == Arm.SNIPER) 21 else 0, 1f); PoliceRun.buzz = 1 }; Sidearm.Ev.CLICK -> snd(13, 0.6f); Sidearm.Ev.MAG_OUT -> snd(2, 0.6f); Sidearm.Ev.MAG_IN -> snd(2, 0.8f); Sidearm.Ev.SLIDE -> snd(2, 1f) }
        gunOut2.addAll(gv)
        // ---- what happened
        for (e in ev) when (e) {
            is Armed.Ev.Say -> line(e.step, e.who)
            is Armed.Ev.Hit -> { val s = when (e.on) { Armed.On.MOTOR -> 5; Armed.On.GLASS -> 6; Armed.On.HULL, Armed.On.MINE -> 4; Armed.On.WALL -> 7; Armed.On.WATER -> 14; Armed.On.WOOD -> 15; Armed.On.BODY -> 16; else -> 4 }; Audio.event(Audio.EV_GUN, 1f, e.x, e.y, s.toFloat()); if (e.by && (e.on == Armed.On.HULL || e.on == Armed.On.GLASS || e.on == Armed.On.MOTOR)) { hitT = 0f; hitMotor = e.on == Armed.On.MOTOR }; if (e.on == Armed.On.MINE) PoliceRun.buzz = 2 }
            is Armed.Ev.Theirs -> { Audio.event(Audio.EV_GUN, 1f, e.x, e.y, 1f); if (e.near < 5f) Audio.event(Audio.EV_GUN, 1f, e.tx, e.ty, 8f) }
            Armed.Ev.Burst -> { cut = 0f; cutSide = if (r.nextBoolean()) 1f else -1f; Audio.event(Audio.EV_GUN, 1f, p.boat.x, p.boat.y, 9f) }
            Armed.Ev.Weapon -> { canDraw = true; Events.post("HANNO SPARATO", Events.WARN, "puoi estrarre l'arma: mira al motore", cooldownMs = 0, life = 4200L) }
            Armed.Ev.Danger -> if (HeliOps.heli == null) HeliOps.force = true
            Armed.Ev.Surrounded -> { }
            // they have given up: from here on it is like any robbery with the others - each of them taken aboard, their boat towed (core/Raid)
            Armed.Ev.Fade -> { val c = p.call; payEur = p.reward() * 1.1f * max(0.6f, 1f - 0.1f * q.penalty); if (!RaidRun.adopt(c.boat, c.fit.encode(), p.boat, c.title, facesOf(), q.mates.map { floatArrayOf(it.boat.x, it.boat.y, it.boat.heading) }) { finish(q, p, boat, ctx) }) finish(q, p, boat, ctx) }
            is Armed.Ev.Failed -> { failT = 0f; q.gun.holster(gunOut2); Events.post("RITIRATA", Events.WARN, e.why.lowercase() + ": si riprova da qui", cooldownMs = 0, life = 3600L) }
        }
        out.addAll(ev)
        // ---- help: the nearest patrols, from where they are if that is out of sight
        if (q.wantsHelp && !placing) { placing = true; q.asked(); val rd = PoliceRun.radio; val names = listOf("Pattuglia due", "Pattuglia tre"); for (i in 0..1) PoliceRun.placeNear(boat.x, boat.y, i) { at -> val now = a; if (now === q && at != null) q.join(Armed.Mate(i + 2, rd?.patrols?.getOrNull(i)?.name ?: names[i], at[0], at[1], at[2], world)); if (i == 1) placing = false } }
        for (m in q.mates) PoliceRun.radio?.patrols?.firstOrNull { it.name == m.name }?.let { it.x = m.boat.x; it.y = m.boat.y; it.h = m.boat.heading; it.v = 0f; it.route = null }
        for (m in q.mates) { val w = m.want; if (w != null) plan(w) { m.route(it) } }
        // ---- the cut to the engine
        if (tapSkip) { tapSkip = false; cut = -1f }
        if (cut >= 0f) { cut += dt / timeK().coerceAtLeast(0.2f); if (cut > CUT_S) cut = -1f }
        if (q.step == Armed.Step.OVER) { overT += dt; if (overT > 20f) { a = null; canDraw = false; overT = 0f } } else overT = 0f
        // ---- failing: a short black, and again from where the flight began. Nothing is lost
        if (failT >= 0f) {
            val was = failT; failT += dt; black = if (failT < 2.4f) 0f else if (failT < 3.4f) failT - 2.4f else if (failT < 3.88f) 1f else max(0f, 1f - (failT - 3.88f) / 1.2f)
            if (was < 3.45f && failT >= 3.45f) { val s = start!!; val n = Pursuit(world, p.call, JobPoints.points ?: emptyList()); n.begin(s[3], s[4], s[5], hypot(s[0] - s[3], s[1] - s[4])); PoliceRun.moved = floatArrayOf(s[0], s[1], s[2], 6f); PoliceRun.replace(n); val f = failT; open(n, s[0], s[1], s[2]); failT = f; again++; canDraw = false; pev.clear(); n.start(pev) }
            if (failT > 5.1f) { failT = -1f; black = 0f }
        }
    }
    /** who the two are, from the renderer (render/PoliceScene) */ @Volatile var facesOf: () -> List<String> = { listOf("", "") }
    private fun finish(q: Armed, p: Pursuit, boat: Boat, ctx: android.content.Context) { pev.clear(); p.adopted = true; p.close(payEur, if (q.mine > 0.6f && q.penalty < 1f) 5 else 4, "Armati fermati, nessun ferito", pev); PoliceRun.after(pev, boat, ctx); q.mates.clear(); snd(12, 0f); a = null; canDraw = false; overT = 0f }
    private var placing = false; @Volatile var canDraw = false; private set; private var payEur = 0f
    /** time, slower while the engine goes */
    fun timeK(): Float { val c = cut; return if (c < 0f) 1f else if (c < 0.15f) 1f else if (c < 1.7f) 0.32f else if (c < 2.3f) 0.32f + 0.68f * (c - 1.7f) / 0.6f else 1f }
    const val CUT_S = 3.6f
    /** low over the water, off its quarter, drifting back as it goes up */
    fun camera(): FloatArray? {
        val c = cut; val q = a ?: return null; if (c < 0f) return null; val b = q.p.boat; val m = q.spot(q.motorAt); val h = b.heading; val back = 4.0f + c * 1.3f; val sd = cutSide * (3.1f + c * 0.4f)
        cam[0] = m[0] - cos(h) * back - sin(h) * sd; cam[1] = m[1] - sin(h) * back + cos(h) * sd; cam[2] = 1.15f + c * 0.45f; cam[3] = m[0] + cos(h) * 0.8f; cam[4] = m[1] + sin(h) * 0.8f; cam[5] = m[2] + 0.35f + c * 0.25f
        if (q.p.world.solid(cam[0], cam[1]) > 0.2f) { cam[0] = m[0] - cos(h) * back + sin(h) * sd * 0.6f; cam[1] = m[1] - sin(h) * back - cos(h) * sd * 0.6f }
        return cam
    }
    private fun snd(k: Int, s: Float) = Audio.event(Audio.EV_GUN, s, Float.NaN, Float.NaN, k.toFloat())
}
