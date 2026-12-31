// The police shift in the running game: the radio's calls (core/PoliceCalls) offered on a card, the one taken played by
// core/Pursuit, its events turned into words, sounds and money, the player's boat held while it is alongside. What it looks
// like is render/PoliceScene's, the buttons and meters are ui/PoliceHud's. Ways are planned on a worker, never on the GL thread.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import java.util.Calendar
import java.util.concurrent.Executors
import java.util.concurrent.Future
import com.blazebaal.venice.core.hypot
import kotlin.math.*

object PoliceRun {
    /** a call with the place its boat is at: x, y, heading, metres by water */
    class Offer(val call: PoliceCall, val at: FloatArray, val reward: Int, val place: String, val tow: CallPoint? = null) { val since = System.currentTimeMillis() }
    const val OFFER_S = 16f
    @Volatile var offer: Offer? = null; private set
    @Volatile var run: Pursuit? = null; private set
    /** the last one, still on its way to the quay (or away) */
    @Volatile var gone: Pursuit? = null; private set
    // ---- the HUD's taps, taken on the GL thread
    @Volatile var answer = 0                 // 1 accept, 2 refuse
    @Volatile var tapOrder = false; @Volatile var tapBoard = false; @Volatile var tapSiren = false; @Volatile var tapLamp = false
    @Volatile var decided: Papers.Verdict? = null
    /** where the suspect is on the screen, 0..1 (NaN: out of the picture), set by the scene */
    @Volatile var markX = Float.NaN; @Volatile var markY = Float.NaN
    @Volatile var canBoard = false; @Volatile var hint = ""
    /** the card with what the last one was worth */
    class Result(val eur: Float, val stars: Int, val line: String) { val at = System.currentTimeMillis() }
    @Volatile var result: Result? = null; private set

    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "police-route").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private var planner: RoutePlanner? = null
    private var way: Future<FloatArray?>? = null; private var wayFor: Pursuit? = null
    private var next: Future<Offer?>? = null
    private var nextT = 0f; private var count = 0; private var earned = 0f; private var last: PoliceCall.Kind? = null; private var wpT = 0f
    private var tile = Int.MIN_VALUE
    private val ev = ArrayList<Pursuit.Ev>(); private val late = ArrayList<Pursuit.Ev>()
    /** crates already paid of the last call's, and how long you may still look for the others */
    private var paid = 0; const val CRATES_S = 80f
    /** the nearest crate still floating after the arrest */
    val crate: Pursuit.Crate? get() { return null; }
    /** (as it was: you went back for them. Now the patrol that comes picks them up, below) */
    private fun crateAfloat(): Pursuit.Crate? { val g = gone ?: return null; if (!on || run != null || g.phase != Pursuit.Phase.DONE || g.phaseT > CRATES_S) return null; return g.crates.filter { !it.got }.minByOrNull { hypot(it.x - GameState.x, it.y - GameState.y) } }
    private val def get() = JobBook.POLICE

    val on get() = JobBook.active == "polizia"
    val chasing get() = on && run?.phase == Pursuit.Phase.FLEE
    /** heard, and minded by the traffic */
    val sirenOn: Boolean get() { val r = run ?: return on && freeSiren; return on && r.siren && (r.phase == Pursuit.Phase.ORDER || r.phase == Pursuit.Phase.FLEE || r.phase == Pursuit.Phase.SPOT && r.call.kind == PoliceCall.Kind.RUNAWAY) }
    /** the blue lamps: with the siren, and all the time a boat is stopped */
    val flashing: Boolean get() { val r = run ?: return on && freeSiren; return on && (sirenOn || r.phase >= Pursuit.Phase.ORDER && r.phase <= Pursuit.Phase.TOW) }
    /** the boat the player is after, or the one leaving */
    val shown get() = if (!on) null else (run ?: gone)?.takeIf { !it.adopted }
    /** the one that has just ended: somebody may still be brought over from it */ val last0 get() = gone; /** SALTA, while the handcuffs go on (render/PoliceScene) */ @Volatile var skipCustody = false
    fun stats() = count to earned
    /** a number of its own for every shift: the same colleague until it ends */
    @Volatile var shift = 1L; private set
    /** the suspect's engine for the mixer, in LiveBoats.audio's format */
    private val engine = FloatArray(9); private var heard: List<FloatArray>? = null; private var heardOf: List<FloatArray>? = null
    fun sounds(others: List<FloatArray>): List<FloatArray> {
        val s = shown ?: return others          // (the patrols are heard by their sirens)
        val top = max(6f, s.top); val v = abs(s.boat.surge); val still = s.phase in Pursuit.Phase.STOPPED..Pursuit.Phase.CHECK
        engine[0] = s.boat.x; engine[1] = s.boat.y; engine[2] = s.boat.surge; engine[3] = 9f; engine[4] = if (still) 1f else 0f
        engine[5] = if (s.call.kind.help || s.docked) 0f else (0.16f + 0.84f * (v / top)).coerceIn(0f, 1f); engine[6] = s.boat.heading; engine[7] = 990001f; engine[8] = 1f
        if (s.call.kind.help || s.docked) return others
        if (heardOf !== others || heard == null) { heardOf = others; heard = ArrayList<FloatArray>(others.size + 1).also { it.addAll(others); it.add(engine) } }
        return heard!!
    }
    private var musicT = 0f; private var beepT = 0f; private var mateT = 0f; private var was: Pursuit.Phase? = null; private var wasRun: Pursuit? = null
    private fun mate(t: String) { mateT = 9f; Events.post(t, android.graphics.Color.WHITE, "Collega", cooldownMs = 0, life = 2600L + t.length * 40L, speech = true); PoliceVoice.say(t, PoliceVoice.MATE) }
    /** where the one it is about stands, for the ear: x, y, a mouth's height */
    private val theirs: () -> FloatArray? = { (run ?: gone)?.let { p -> floatArrayOf(p.boat.x, p.boat.y, 1.6f) } }
    private val mineAt: () -> FloatArray? = { floatArrayOf(lastX, lastY, 2.6f) }
    private fun voiceOf(p: Pursuit?) = (p?.call?.citizen).let { c -> PoliceVoice.person(c?.woman ?: false, c?.seed ?: 0L, c != null && Calendar.getInstance().get(Calendar.YEAR) - c.born > 52) }
    /** what is heard and said that changes nothing: the music of a party, the speed gun, the radio's talk, the colleague's */
    private fun ambience(dt: Float, r: Pursuit?) {
        mateT -= dt
        if (r == null) {
            was = null; wasRun = null; return
        }
        if (wasRun !== r) { wasRun = r; was = r.phase; if (r.call.kind.help) mate("Prepariamo la cima da traino.") else mate("Occhi aperti: ${r.call.title.lowercase()}.") }
        if (r.call.kind == PoliceCall.Kind.PARTY && r.phase < Pursuit.Phase.BOARD) { musicT -= dt; if (musicT <= 0f) { musicT = Audio.PARTY_S; if (r.dist < 260f) Audio.event(Audio.EV_PARTY, 1f, r.boat.x, r.boat.y) } }
        if (r.call.kind == PoliceCall.Kind.SPEED && r.phase == Pursuit.Phase.SPOT && r.measured == 0f && r.laser > 0.02f) { beepT -= dt; if (beepT <= 0f) { beepT = 0.34f - 0.24f * r.laser; Audio.event(Audio.EV_BEEP, 0.5f + 0.5f * r.laser) } }
        val q = r.phase
        if (q != was) {
            was = q
            when (q) {
                Pursuit.Phase.FLEE -> mate(listOf("Scappa! Stagli dietro!", "Vai, vai, vai!", "Non perderlo di vista!").random())
                Pursuit.Phase.YIELD -> mate(listOf("Si ferma. Piano adesso.", "Preso! Avvicinati piano.").random())
                Pursuit.Phase.TOW -> mate("Cima fissata. Vai piano, la guardo io.")
                else -> { }
            }
        } else if (mateT <= 0f && q == Pursuit.Phase.FLEE) when {
            r.escape > 0.4f -> mate("Lo stiamo perdendo!")
            r.arrest > 0.7f -> mate("Sta per cedere, continua così!")
            !r.siren -> mate("Accendi la sirena!")
            r.dist < 25f && r.clock > 15f -> mate("Tagliagli la strada!")
        }
    }

    fun load(c: Context) { val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE); count = p.getInt("job_polizia_done", 0); earned = p.getFloat("job_polizia_earned", 0f); standing = p.getFloat("police_standing", 4f); radioOn = p.getBoolean("police_radio", true); prefs = p; PoliceVoice.desk = p.getInt("police_desk", 3); for (i in 0..3) { shifts[i] = p.getInt("police_desk_n$i", 0); mood[i] = p.getInt("police_desk_m$i", 0) } }
    private fun save(c: Context) { c.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putInt("job_polizia_done", count).putFloat("job_polizia_earned", earned).putFloat("police_standing", standing).apply() }

    /** the ways of the job's boats: a small hull's, that can take the rii (exec thread) */
    private fun fit(ax: Float, ay: Float, bx: Float, by: Float, world: WorldMap): FloatArray? {
        val pl = planner ?: RoutePlanner(world).also { planner = it }
        return try { pl.routeFit(ax, ay, bx, by, 2.3f, 1.9f) } catch (t: Throwable) { android.util.Log.e("Venice", "police way", t); null }
    }

    /** once a frame (GL thread); [boat] is the player's, [steps] how many physics steps its frame took */
    fun tick(dt: Float, boat: Boat, steps: Int, world: WorldMap, ctx: Context) {
        if (!on) { GameState.policePhase = -1; if (boat.others.isNotEmpty()) boat.others = emptyList(); StationRun.tick(dt, boat, false, false, ctx); return }
        if (dt <= 0f) return
        // carried by a friend: his call, on this screen too (jobs/CrewLink). The wage of being out there is yours as well
        if (CrewRun.riding) { CrewLink.ride(dt, world); lastX = boat.x; lastY = boat.y; wage(dt, ctx); this.ctx = ctx.applicationContext; if (boat.others.isNotEmpty()) boat.others = emptyList(); GameState.policePhase = run?.phase?.ordinal ?: -1; return }
        this.ctx = ctx.applicationContext; CrewLink.begin(world); try { alone(dt, boat, steps, world, ctx) } finally { CrewLink.end(dt) }
    }
    private var ctx: Context? = null
    // ---- for those aboard (jobs/CrewLink)
    /** who goes over to the stopped boat, or puts the handcuffs on: a player's number, 0 the driver */ @Volatile var boarder = 0; /** the tap to go over was this colleague's (CrewLink); 0: yours */ @Volatile var boardBy = 0; /** your own feet are over there, the handcuffs too (render/PoliceScene) */ @Volatile var overThere = false
    /** whoever is over there now is me */ val mineToBoard get() = if (boarder == 0) !CrewRun.riding else boarder == com.blazebaal.venice.core.net.Wire.me
    /** and is it the one who rides, not the one at the wheel */ val mateBoards get() = if (CrewRun.riding) boarder == com.blazebaal.venice.core.net.Wire.me || boarder != 0 && boarder != CrewRun.driverWho else boarder != 0 && boarder != com.blazebaal.venice.core.net.Wire.me
    /** handcuffs are going on, somebody is brought over: nothing else has a key on the screen */ val cuffing get() = (run ?: gone)?.custody == true || SceneRun.lead != null || RaidRun.taking
    /** yours are the feet on the other boat */ val busyBoarding get() = mineToBoard && (run ?: gone)?.let { it.phase == Pursuit.Phase.BOARD || it.phase == Pursuit.Phase.CHECK || it.custody } == true || overThere
    /** the check's page is on the screen (ui/PatrolHud) */ @Volatile var checkOpen = false
    fun mirror() = com.blazebaal.venice.core.net.CrewState(run, gone, mission, going, gut).also { s -> val now = System.currentTimeMillis(); line?.let { s.lineWho = it.who; s.lineText = it.text; s.lineOf = it.incident; s.lineAge = (now - it.at).toInt() }; missionOffer?.let { s.big = it.mission; s.bigAge = (now - it.at).toInt() }
        s.siren = freeSiren; s.radio = radioOn; s.search = search; s.standing = standing; s.canBoard = canBoard; s.hint = hint; s.hull = hisHull; s.boarder = boarder; s.desk = PoliceVoice.desk; s.direct = direct; if (GameState.wpJob) { s.wpX = GameState.wpX; s.wpY = GameState.wpY; s.wpName = GameState.wpName }; if (CrewLink.lampHeld) { s.lampYaw = CrewLink.lamp[0]; s.lampPitch = CrewLink.lamp[1] }; s.lampOn = CrewLink.lampOn }
    /** the driver's call as it is now, on this phone (null: nothing is heard of him) */
    fun mirrored(s: com.blazebaal.venice.core.net.CrewState?) {
        if (s == null) { run = null; gone = null; line = null; missionOffer = null; mission = null; going = null; gut = null; canBoard = false; hint = ""; boarder = 0; marks = emptyList(); unpin(); return }
        val now = System.currentTimeMillis(); line = if (s.lineText.isEmpty()) null else line?.takeIf { it.text == s.lineText && it.incident === s.lineOf } ?: Line(s.lineWho, s.lineText, s.lineOf).also { it.at = now - s.lineAge }
        missionOffer = s.big?.let { b -> missionOffer?.takeIf { it.mission === b } ?: MissionOffer(b).also { it.at = now - s.bigAge } }; if (s.run != null && run == null) { lock = null; result = null }
        run = s.run; gone = s.gone; mission = s.mission; going = s.going; gut = s.gut; freeSiren = s.siren; radioOn = s.radio; search = s.search; standing = s.standing; canBoard = s.canBoard; hint = s.hint; hisHull = s.hull; boarder = s.boarder; PoliceVoice.desk = s.desk.coerceIn(0, 3); direct = s.direct; CrewLink.lampOn = s.lampOn
        if (s.wpX.isNaN()) { if (GameState.wpJob) GameState.clearWaypoint() } else GameState.jobWaypoint(s.wpX, s.wpY, s.wpName)
    }
    /** somebody went down by your hand: they think less of you */ fun blame(k: Float) { standing = max(1f, standing - k); ctx?.let { save(it) } }
    /** your part of what the crew has earned */
    fun share(e: Float, stars: Int, what: String) { val c = ctx ?: return; count++; earned += e; Jobs.credit(e); JobStats.task("polizia", e, stars.toFloat()); standing = min(5f, standing + 0.12f); save(c); result = Result(e, stars, what) }
    /** the boat of the traffic with that number is the one meant, with the speed somebody aboard has measured */
    fun choose(id: Int, kmh: Float): Boolean { val t = tracks.firstOrNull { it.id == id } ?: return false; lock = t; if (kmh > 0f && kmh < 200f) t.saved = kmh; return true }
    fun saved(id: Int, kmh: Float) { tracks.firstOrNull { it.id == id }?.let { if (kmh > 0f && kmh < 200f) it.saved = kmh } }
    private var seas: WorldMap? = null
    /** a boat measured with the laser in somebody's hand (core/HandLaser): the same for both, whoever held it. [by]: his name, "" you */
    fun measured(id: Int, kmh: Float, by: String) { if (kmh <= 0f || kmh > 200f) return; if (id == com.blazebaal.venice.core.HandLaser.CALL) { run?.let { if (!com.blazebaal.venice.jobs.CrewRun.riding) it.measure(kmh, ev) }; return }
        val t = tracks.firstOrNull { it.id == id } ?: return; lock = t; t.saved = kmh; t.steady = 0f; val c = who(t); val lim = seas?.let { Waterways.at(it, t.x, t.y) }; if (lim != null) { t.limit = lim.limit; t.water = lim.label }; t.plate = if (c.readable) c.plate else "targa sporca"
        val over = Waterways.over(kmh, t.limit); val bad = c.readable && c.stolen
        Events.post("${kmh.roundToInt()} KM/H" + (if (t.limit > 0) ", LIMITE ${t.limit}" else ""), if (over > 0f || bad) Events.WARN else Events.GOOD, "${t.name}, ${t.plate}" + (if (bad) ": RISULTA RUBATA" else "") + (if (by.isEmpty()) "" else " · laser di $by"), cooldownMs = 0, life = 5200L); Audio.event(Audio.EV_BEEP, 1f) }
    private fun wage(dt: Float, ctx: Context) { wageT += dt; if (wageT > 150f) { wageT = 0f; val e = JobRules.eurHour / 3600f * 150f * 0.3f; earned += e; Jobs.credit(e); save(ctx) } }
    private fun alone(dt: Float, boat: Boat, steps: Int, world: WorldMap, ctx: Context) {
        if (tapBoard) { boarder = boardBy; boardBy = 0 }; if (run == null && gone?.custody != true && gone?.waiting != true) boarder = 0
        if ((tapVerdict == PatrolCheck.Verdict.ARREST || decided == Papers.Verdict.ARREST) && StationRun.full) { tapVerdict = null; decided = null; Events.post("LA PILOTINA È PIENA", Events.WARN, "porta prima in stazione i tre fermati, o fai una multa", cooldownMs = 0) }
        if (tapVerdict == PatrolCheck.Verdict.ARREST && !mineToBoard && CrewLink.sharing) { tapVerdict = null; CrewLink.arrest(com.blazebaal.venice.core.net.Wire.me, PatrolCheck.Verdict.ARREST) }
        calls(dt, boat, world, ctx); barks(dt, boat); missions(dt, boat, world, ctx)
        HeliOps.update(dt, run ?: gone?.takeIf { HeliOps.heli != null && it.phase == Pursuit.Phase.DONE }, boat.x, boat.y, world) { who, text -> if (radioOn) { speak(who, text, null); line = null; Events.post(text, android.graphics.Color.WHITE, if (who == PatrolRadio.ROOM) "Centrale" else who, cooldownMs = 0, life = 2400L + text.length * 40L, speech = true) } }
        ev.clear(); runTest(boat, world)
        val r = run; ambience(dt, r)
        if (r != null) {
            r.gear = JobBook.lv(def, 1); r.levels = JobBook.total(def)
            if (r.phase == Pursuit.Phase.FLEE && r.phaseT < 0.5f && asked !== r) { asked = r; if (!CrewLink.sharing) ArmedRun.begins(r, count, boat.x, boat.y, boat.heading) }
            if (tapSiren) r.siren = !r.siren; if (tapLamp) r.lamp = !r.lamp
            if (tapOrder) r.order(ev)
            if (tapBoard) r.board(boat.x, boat.y, boat.heading, boat.surge, ev)
            decided?.let { r.decide(it, ev) }
            r.check?.let { k -> hear(k, r); tapTone?.let { k.tone = it }; if (tapAnswer >= 0) k.answer(tapAnswer); when (k.sound) { 1 -> Audio.event(Audio.EV_SPLASH, 1.4f, r.boat.x, r.boat.y); 2 -> Audio.event(Audio.EV_SIREN, 0.7f, boat.x, boat.y) }; k.sound = 0 }
            if (r.phase == Pursuit.Phase.CHECK) gut?.let { g -> if (tapGut == 1) g.follow()?.let { a -> tapAct = a } else if (tapGut == 2) g.drop(); g.update(dt) }; tapGut = 0
            tapAct?.let { a -> r.check?.start(a) }; tapVerdict?.let { v -> if (r.conclude(v, ev)) { if (r.call.npc >= 0) endings[r.call.npc] = v; r.outcome?.let { o -> rate(o.score, o.why); if (o.fine > 0) fined += o.fine; if (o.missed.any { m -> m.weight >= 3 }) lateNews = r.call.citizen to 90f } } }
        }
        tapAct = null; tapVerdict = null; tapAnswer = -1; tapTone = null; if (tapStop) { tapStop = false; if (run == null) stopIt(boat, world) }; if (tapPursue) { tapPursue = false; pursueIt(boat, world) }
        lateNews?.let { (c, t) -> if (run == null) { if (t < 0f) { lateNews = null; if (radioOn && c != null) speak(PatrolRadio.ROOM, "Centrale a pattuglia uno: ${c.fullName}, che avete lasciato andare, risulta ${if (c.wanted) "ricercato" else if (c.stolen) "su una barca rubata" else "segnalato"}.", null) } else lateNews = c to t - dt } }
        tapSiren = false; tapLamp = false; tapOrder = false; tapBoard = false; decided = null
        for (p in listOfNotNull(r, gone)) sail(p, dt, boat, steps, world)
        ArmedRun.tick(dt, boat, world, { w, done -> matePlan(w, world, done) }, ctx); mateWay?.let { (f, done) -> if (f.isDone) { mateWay = null; done(try { f.get() } catch (e: Exception) { null }) } }
        placed?.let { l -> val f = l.first(); if (f.first.isDone) { placed = l.drop(1).ifEmpty { null }; f.second(try { f.first.get() } catch (e: Exception) { null }) } }
        boat.others = (r?.boxes() ?: emptyList()) + RaidRun.solids() + (ArmedRun.a?.mates?.filter { m -> !GiveWay.step(m.boat, 4.0f, 1.2f, listOf(floatArrayOf(boat.x, boat.y, boat.heading, 4.0f, 1.25f)), world) }?.map { m -> floatArrayOf(m.boat.x, m.boat.y, m.boat.heading, 4.1f, 1.25f, 5f, 0f, 0f) } ?: emptyList())
        for (e in ev) tell(e, r, boat, ctx)
        if (r != null) {
            canBoard = r.canBoard(boat.surge); hint = r.hint(boat.surge)
            pin(r, dt, boat)
            if (r.over && chaseOn) { chaseOn = false; mission?.chased(r.phase == Pursuit.Phase.DONE, r.got, r.crates.size) }
            if (r.over) { if (r.freed) { val q = r.call.pose!!.copyOf(); q[0] = r.boat.x; q[1] = r.boat.y; q[2] = r.boat.heading; q[4] = r.boat.surge; giving = r.call.npc to q }
                mine?.let { i -> air.clear(); radio?.done(i, r.phase == Pursuit.Phase.DONE, air); for (q in air) if (q is PatrolRadio.Ev.Say) speak(q.who, q.text, null); mine = null }; standing = if (r.phase == Pursuit.Phase.DONE) min(5f, standing + 0.12f) else standing; if (r.taken && r.phase == Pursuit.Phase.DONE) StationRun.take(r.call.citizen?.fullName ?: r.call.papers.name, r.verdict == Papers.Verdict.ARREST || r.ended == PatrolCheck.Verdict.ARREST, cat?.let { Station.variant(it, r.call.pose, r.call.boat, r.call.seed) } ?: -1, boat.x, boat.y).also { Cases.taken(r.call.kind.name, r.call.kind.title, r.call.citizen?.woman == true) }; gone = if (r.freed) null else r; run = null; nextT = 7f; canBoard = false; hint = ""; unpin() }
        }
        gone?.let { g ->
            if (run == null && g.phase == Pursuit.Phase.DONE && g.phaseT > 6f && crateAfloat() != null) { for (k in g.crates) k.got = true; onAir("Pattuglia due", "Le casse in acqua le abbiamo prese noi. Voi andate pure.") }
            if (g.got > paid && run == null) { val e = (g.got - paid) * g.crateWorth(); paid = g.got; earned += e; Jobs.credit(e); CrewLink.paid(e, 0, "Cassa recuperata"); save(ctx); Events.post("CASSA RECUPERATA  € ${JobStats.euro(e)}", Events.GOOD, cooldownMs = 0); Audio.event(Audio.EV_DOCK, 0.6f, boat.x, boat.y) }
            val c = crate
            if (c != null) { nextT = max(nextT, 3f); direct = true; GameState.jobWaypoint(c.x, c.y, "Cassa in acqua") } else if (run == null && GameState.wpName == "Cassa in acqua") unpin()
        }
        gone?.let { if (crate == null && hypot(it.boat.x - boat.x, it.boat.y - boat.y) > 380f || it.phaseT > 160f) gone = null }
        if (!CrewRun.riding) StationRun.tick(dt, boat, true, run == null && !RaidRun.busy && mission == null && crate == null && (gone == null || gone!!.auto == null && !gone!!.custody), ctx)
        GameState.policePhase = run?.phase?.ordinal ?: -1
    }
    /** nobody of yours is at the wheel: on the way to the rail, on the other boat, on the way back (render/PoliceScene, core/HelmWalk) */
    @Volatile var away = false
    /** your colleague is on the way to the wheel of the boat you stopped */ @Volatile var relief = false
    /** where the player's boat is held while it is alongside */
    val auto get() = if (CrewRun.riding) null else SceneRun.auto ?: RaidRun.auto ?: (run ?: gone)?.auto ?: StationRun.auto
    /** the pay of something done with the others (jobs/RaidRun) */
    fun bonus(e: Float, stars: Int, text: String, ctx: Context) { shown0 = Result(e, stars, text); earned += e; count++; Jobs.credit(e); standing = min(5f, standing + 0.12f); save(ctx) }
    private var shown0: Result? = null
    /** its card, once the last picture is over */
    fun card() { shown0?.let { result = Result(it.eur, it.stars, it.line); Audio.event(Audio.EV_DOCK, 0.6f) }; shown0 = null }
    fun siren(on: Boolean) { freeSiren = on }
    /** whatever you were at is somebody else's now */
    fun clear() { HeliOps.stop(); ArmedRun.stop(); run = null; gone = null; mission = null; missionOffer = null; mine = null; going = null; unpin() }
    /** something urgent has come in between: what you were at goes to a patrol of the radio's, nothing of it is lost and nobody blames you */
    fun handOver() {
        val had = run != null || mission != null || going != null || mine != null; val i = mine ?: going; val rd = radio; if (i != null && rd != null) { air.clear(); rd.pass(i, air); air.clear() }
        if (SceneRun.hand() || had) speak(PatrolRadio.ROOM, "Ricevuto, a quello che stavate facendo ci pensa un'altra pattuglia.", null); if (had) clear()
    }
    /** somebody handed over at the station: a little for the trip, and it counts */
    fun handed(name: String, cuffed: Boolean, ctx: Context) { Cases.handed(name, cuffed, ctx); val e = JobRules.eurHour / 3600f * 80f; earned += e; Jobs.credit(e); CrewLink.paid(e, 0, name); standing = min(5f, standing + 0.08f); save(ctx); Events.post("CONSEGNATO  € ${JobStats.euro(e)}", Events.GOOD, if (cuffed) "$name è in custodia" else "$name risponderà in stazione", cooldownMs = 0, life = 3600L) }

    private fun sail(p: Pursuit, dt: Float, boat: Boat, steps: Int, world: WorldMap) {
        // a way it wants, found on the worker; one at a time, the chase first
        val w = way
        if (w != null && w.isDone) { val r = try { w.get() } catch (e: Exception) { null }; wayFor?.route(r); way = null; wayFor = null }
        val q = p.want
        if (q != null && way == null) { wayFor = p; way = exec.submit<FloatArray?> { fit(q[0], q[1], q[2], q[3], world) } }
        // the city round it read before it gets there
        val (tx, ty) = world.tileCoords(p.boat.x + cos(p.boat.heading) * 60f, p.boat.y + sin(p.boat.heading) * 60f)
        val k = ty * 10000 + tx
        if (k != tile) { tile = k; exec.execute { try { world.prefetchCollision(tx, ty) } catch (t: Throwable) { } } }
        p.update(dt, boat.x, boat.y, boat.heading, boat.surge, if (p === run) ev else late.also { it.clear() }, steps.coerceIn(1, 3))
    }

    // ---------------------------------------------------------------- the free patrol: the radio talks, you choose
    /** the control room, the other patrols, what is going on in the city (core/PatrolRadio); made at the start of the shift */
    @Volatile var radio: PatrolRadio? = null; private set
    /** the last thing said on the air, and whether it can still be answered */
    class Line(val who: String, val text: String, val incident: PatrolRadio.Incident?) { var at = System.currentTimeMillis(); val open get() = incident != null && incident.state == PatrolRadio.State.OPEN && run == null && going == null }
    @Volatile var line: Line? = null; private set
    /** what you said you'd see to that is no chase: a place to go to and look around */
    @Volatile var going: PatrolRadio.Incident? = null; private set
    private var mine: PatrolRadio.Incident? = null; private var look = 0f; private var goingM = 0f
    /** 0..5: what the command thinks of you */
    @Volatile var standing = 4f; private set
    @Volatile var radioOn = true; private set
    @Volatile var freeSiren = false; private set
    @Volatile var tapRadio = false
    /** what an incident is once you get there: a boat to deal with, or null - somewhere to go and look */
    private fun playable(k: PatrolRadio.Kind): PoliceCall.Kind? = when (k) {
        PatrolRadio.Kind.NOISE -> PoliceCall.Kind.PARTY; PatrolRadio.Kind.WAVES -> PoliceCall.Kind.WAKE; PatrolRadio.Kind.BREAKDOWN, PatrolRadio.Kind.DRIFT -> PoliceCall.Kind.TOW; PatrolRadio.Kind.LIGHTS -> PoliceCall.Kind.LIGHTS
        PatrolRadio.Kind.THEFT -> PoliceCall.Kind.ENGINES; PatrolRadio.Kind.STOLEN -> PoliceCall.Kind.STOLEN; PatrolRadio.Kind.POACHING -> PoliceCall.Kind.POACH; PatrolRadio.Kind.ROBBERY -> PoliceCall.Kind.RUNAWAY; else -> null
    }
    // ---------------------------------------------------------------- the boats passing by
    /** a boat of the traffic in the picture: set by the scene every frame */
    class Track(val id: Int) { var hull = ""; var paint = FloatArray(0); var plain = false; var pose = FloatArray(0); var x = 0f; var y = 0f; var sx = 0f; var sy = 0f; var dist = 0f; var live = false; var seen = false; var kmh = 0f; var limit = 20; var water = ""; var name = ""; var plate = "targa non leggibile"; var saved = 0f; var hp = 0; var len = 6f; var beam = 2f; internal var lookT = 0f; internal var steady = 0f
        val over get() = if (seen) Waterways.over(kmh, limit) else 0f }
    /** those near enough to be worth a look; replaced whole, read by the HUD */
    @Volatile var tracks: List<Track> = emptyList(); private set
    @Volatile var lock: Track? = null; private set
    @Volatile var tapSave = false; @Volatile var tapStop = false; @Volatile var tapAct: PatrolCheck.Act? = null; @Volatile var tapVerdict: PatrolCheck.Verdict? = null; @Volatile var tapAnswer = -1; @Volatile var tapTone: PatrolCheck.Tone? = null
    val canStop get() = on && run == null && mission == null && !RaidRun.busy && lock?.let { it.live && it.seen && it.dist < 95f && it.hp > 0 } == true && mayTake
    /** the traffic is this phone's to stop (in a room it is the host's) */
    @Volatile var mayTake = true
    /** for the renderer: this boat leaves the traffic / comes back to it as it is */
    @Volatile var taking = -1; @Volatile var giving: Pair<Int, FloatArray>? = null
    private val met = HashMap<Int, Citizen>(); private val seenBefore = HashSet<Int>(); /** how each one's last stop ended: they haven't forgotten */ private val endings = HashMap<Int, PatrolCheck.Verdict>()
    fun unlock() { lock = null }
    /** a word from a boat going by: over which one, and what */
    class Bark(val on: Track, val text: String) { val at = System.currentTimeMillis() }
    @Volatile var bark: Bark? = null; private set
    private val barked = HashSet<Int>(); private var barkT = 12f; private val barks = HashSet<String>(); private val barkR = java.util.Random()
    private fun barks(dt: Float, boat: Boat) {
        barkT -= dt; bark?.let { if (System.currentTimeMillis() - it.at > 4200L) bark = null }
        if (barkT > 0f || run != null || abs(boat.surge) > 7f) return
        val t = tracks.firstOrNull { it.live && it.seen && it.hp > 0 && it.dist < 19f && it.id !in barked && it.pose.size > 6 && it.pose[5] > 0f } ?: run { barkT = 0.5f; return }
        barked.add(t.id); barkT = 14f + 22f * barkR.nextFloat(); if (barkR.nextFloat() > 0.75f) return
        val c = who(t); val dark = dark(); val k = when { c.foreign -> "bark.tourist"; c.worst >= 2 && c.aboard > 1 && barkR.nextFloat() < 0.6f -> "bark.nervous"; t.name == "Mototopo" || t.name == "Chiatta" -> "bark.work"; dark && barkR.nextFloat() < 0.6f -> "bark.night"; c.character == Citizen.Character.GRUFF -> "bark.angry"; c.character == Citizen.Character.CHEEKY -> "bark.cheeky"; else -> "bark.greet" }
        bark = Bark(t, PatrolLines.pick(barkR, barks, k, "bark.greet")).also { b -> PoliceVoice.say(b.text, PoliceVoice.person(c.woman, c.seed, Calendar.getInstance().get(Calendar.YEAR) - c.born > 52), PoliceVoice.TALK) { floatArrayOf(t.x, t.y, 1.6f) } }
    }
    fun touch(x: Float, y: Float, rx: Float, ry: Float): Boolean {
        val t = tracks.filter { it.live }.minByOrNull { val a = (it.sx - x) / rx; val b = (it.sy - y) / ry; a * a + b * b } ?: return false
        val a = (t.sx - x) / rx; val b = (t.sy - y) / ry; if (a * a + b * b > 3.2f) return false
        lock = t; Audio.event(Audio.EV_BEEP, 0.5f); return true
    }
    private val NAMES = mapOf("barchino" to "Barchino", "topa" to "Topa", "sandolo" to "Sandolo a motore", "sciopon" to "S'ciopon", "mototopo" to "Mototopo", "barge" to "Chiatta", "taxi" to "Motoscafo", "lancia" to "Lancia", "gondola" to "Gondola")
    /** the traffic as drawn this frame; [vp] the camera's matrix */
    fun watch(ids: List<Int>, poses: List<FloatArray>, vp: FloatArray, bx: Float, by: Float, world: WorldMap, variants: List<BoatCatalog.Variant>, dt: Float) {
        seas = world; if (!on || run != null) { if (tracks.isNotEmpty()) tracks = emptyList(); if (run != null) lock = null; return }
        val old = tracks; var out: ArrayList<Track>? = null; var n = 0
        for (i in ids.indices) {
            val id = ids[i]; if (id >= 990000 || id == taking) continue
            val p = poses[i]; val d = hypot(p[0] - bx, p[1] - by); if (d > (if (Scope.active) 440f else 210f) && lock?.id != id || d > 470f) continue
            val v = variants.getOrNull(p[3].toInt()) ?: continue; if (v.base == "gondola" && !Scope.active || "polizia" in v.model || "carabinieri" in v.model || "guardia" in v.model || "vigili" in v.model || "idroambulanza" in v.model) continue
            var t = old.firstOrNull { it.id == id }; if (t == null) { t = Track(id).also { it.name = NAMES[v.base] ?: "Barca"; it.hull = v.model; it.paint = v.paint; it.plain = v.base == "gondola"; it.hp = v.hp.toInt(); it.len = v.len; it.beam = v.beam }; if (out == null) out = ArrayList(old) ; out!!.add(t) }
            n++; t.pose = p; t.x = p[0]; t.y = p[1]; t.dist = d; val x = p[0]; val y = p[1]; val z = 1.5f; val w = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]
            t.live = w > 1f; if (t.live) { t.sx = (vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / w * 0.5f + 0.5f; t.sy = 0.5f - (vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / w * 0.5f; t.live = t.sx in 0.03f..0.97f && t.sy in 0.05f..0.95f }
            t.kmh += (abs(p[4]) * 3.6f - t.kmh) * min(1f, dt * 5f)
            t.lookT -= dt; if (t.lookT <= 0f) { t.lookT = if (t === lock) 0.2f else 0.6f; t.seen = d < (if (Scope.active) 440f else 230f) && Pilot.sees(world, bx, by, t.x, t.y)
                if (t === lock) { val q = Waterways.at(world, t.x, t.y); t.limit = q.limit; t.water = q.label; val c = who(t); val dark = com.blazebaal.venice.render.DayCycle.night > 0.5f; val near = if (dark) 22f else 38f; if (near > d && t.seen) t.plate = if (c.readable) c.plate else "targa sporca" } }
        }
        val keep = (out ?: old).filter { t -> ids.any { it == t.id } && (t.dist < (if (Scope.active) 440f else 230f) || t === lock) && (!t.plain || Scope.active) }; if (out != null || keep.size != old.size) tracks = keep
        lock?.let { l -> if (keep.none { it === l }) lock = null }
        // the gauge, steady on it, saves a reading by itself; or you do
        lock?.let { l -> if (l.seen && l.over > 0f && l.dist < 160f) l.steady += dt else l.steady = 0f
            if ((tapSave || l.steady > 2.5f) && l.saved == 0f && l.seen) { l.saved = l.kmh; Audio.event(Audio.EV_BEEP, 1f); if (l.over > 0f) mate("${l.kmh.roundToInt()} dove il limite è ${l.limit}. Lo fermiamo?") } }
        tapSave = false
    }
    // ---------------------------------------------------------------- the big calls (core/PoliceMission)
    class MissionOffer(val mission: PoliceMission) { var at = System.currentTimeMillis() }
    const val MISSION_S = 22f
    @Volatile var missionOffer: MissionOffer? = null; private set
    @Volatile var mission: PoliceMission? = null; private set
    /** 1 yes, 2 no, 3 give it up */ @Volatile var tapMission = 0
    /** the searchlight, with nobody chased: on after dark, yours to switch */ @Volatile var search = true
    val searching get() = on && run == null && search && mission?.let { it.step != PoliceMission.Step.HIDE && it.kind != PoliceMission.Kind.STAKEOUT && dark() } == true
    /** over whom to put a mark: 0 to be saved, 1 to be sent away, 2 to be kept safe */
    class Mark(val sx: Float, val sy: Float, val dist: Float, val kind: Int, val k: Float)
    @Volatile var marks: List<Mark> = emptyList(); private set
    private var missionT = 80f; private var lastBig: PoliceMission.Kind? = null; private var making: Future<PoliceMission?>? = null; private var bigWay: Future<FloatArray?>? = null; private var bigLen: Future<FloatArray?>? = null; private var bigChase: Future<Pursuit?>? = null; private var chaseOn = false; private var vWas = 0f; private var stepWas: PoliceMission.Step? = null; private val big = ArrayList<PoliceMission.Ev>(); private val bigR = java.util.Random()
    private fun plan(ax: Float, ay: Float, bx: Float, by: Float, world: WorldMap) = try { (planner ?: RoutePlanner(world).also { planner = it }).routeFit(ax, ay, bx, by, 2.2f, 1.9f) } catch (t: Throwable) { android.util.Log.e("Venice", "mission way", t); null }
    private fun missions(dt: Float, boat: Boat, world: WorldMap, ctx: Context) {
        if (RaidRun.busy || RaidRun.offer != null || CrewRun.riding) { missionOffer = null; missionT = max(missionT, 60f); return }
        val tap = tapMission; tapMission = 0; val m = mission; val drop = boat.surge.let { v -> val d = abs(vWas) - abs(v); vWas = v; if (d > 1.6f && dt < 0.1f) d * 2f else 0f }
        if (m == null) {
            marks = emptyList(); val o = missionOffer
            if (o != null) { val age = (System.currentTimeMillis() - o.at) / 1000f
                if (tap == 1) { missionOffer = null; mission = o.mission; lastBig = o.mission.kind; stepWas = null; line = null; search = true; speak(PatrolRadio.YOU, "Pattuglia uno, ricevuto. Andiamo noi, passo.", null); line = null; freeSiren = o.mission.kind != PoliceMission.Kind.STAKEOUT; val (x, y) = boat.x to boat.y; bigLen = exec.submit<FloatArray?> { plan(x, y, o.mission.tx, o.mission.ty, world) } }
                else if (tap == 2 || age > MISSION_S || run != null) { missionOffer = null; missionT = 300f + 240f * bigR.nextFloat(); if (tap == 2) { speak(PatrolRadio.YOU, "Centrale, non riusciamo. Mandate un'altra pattuglia.", null); line = null } }
                return }
            if (run != null || going != null || next != null || SceneRun.mine != null || StationRun.full || Scope.active || !radioOn || gone != null && crate != null) return
            missionT -= dt; val f = making; if (StationRun.dock != StationRun.Dock.OFF) { missionT = max(missionT, 14f); return }      // not while you lie at the station
            if (missionT <= 0f && f == null) { val x = boat.x; val y = boat.y; val pts = (JobPoints.points ?: return).filter { it.name.isNotBlank() }; val k = PoliceMission.pick(bigR, dark(), lastBig); val sd = bigR.nextLong(); val nt = dark(); val tp = JobRules.boats["polizia"]?.topKmh(JobBook.lv(def, 0)) ?: 110f
                making = exec.submit<PoliceMission?> { try { PoliceMission(k, world, pts, sd, x, y, nt, tp) } catch (t: Throwable) { android.util.Log.e("Venice", "mission", t); null } } }
            else if (f != null && f.isDone) { making = null; missionT = 300f; val q = try { f.get() } catch (e: Exception) { null }; if (q != null) { missionOffer = MissionOffer(q); line = null; Audio.event(Audio.EV_RADIO, 1f); PoliceVoice.say("Centrale a pattuglia uno, intervento speciale. " + String.format(q.kind.call, q.from.name), PoliceVoice.ROOM, PoliceVoice.CALL) } }
            return
        }
        if (tap == 3) { Events.post("INTERVENTO ABBANDONATO", Events.WARN, m.kind.title, cooldownMs = 0); rate(-0.15f, "Intervento abbandonato"); endMission(); return }
        if (drop > 0f && run == null) m.bump(drop)
        // the ways of its boats, one at a time; how long yours really is
        bigWay?.let { if (it.isDone) { m.route(try { it.get() } catch (e: Exception) { null }); bigWay = null } }
        if (bigWay == null) m.wants.firstOrNull()?.let { (_, w) -> bigWay = exec.submit<FloatArray?> { plan(w[0], w[1], w[2], w[3], world) } }
        bigLen?.let { if (it.isDone) { (try { it.get() } catch (e: Exception) { null })?.let { w -> m.way(RoutePlanner.length(w)) }; bigLen = null } }
        big.clear(); m.update(dt, boat.x, boat.y, boat.heading, boat.surge, freeSiren || sirenOn, search, big)
        if (m.step != stepWas) { stepWas = m.step; if (m.step == PoliceMission.Step.BRING) { val x = boat.x; val y = boat.y; bigLen = exec.submit<FloatArray?> { plan(x, y, m.tx, m.ty, world) } } }
        for (e in big) when (e) {
            is PoliceMission.Ev.Say -> if (e.who == PatrolRadio.ROOM) { Events.post(e.text, android.graphics.Color.WHITE, e.who, cooldownMs = 0, life = 3000L + e.text.length * 45L, speech = true); PoliceVoice.say(e.text, PoliceVoice.ROOM, PoliceVoice.CALL) } else if (e.who == "Collega") mate(e.text) else { Events.post(e.text, android.graphics.Color.WHITE, e.who, cooldownMs = 0, life = 2800L + e.text.length * 45L, speech = true); if (e.who == "Tu") PoliceVoice.say(e.text, PoliceVoice.YOU_LOUD, PoliceVoice.TALK, PoliceVoice.YOU, mineAt) else PoliceVoice.say(e.text, PoliceVoice.person(e.text.length % 2 == 0, 0L, e.text.length % 5 == 0), PoliceVoice.TALK) { floatArrayOf(m.tx.takeIf { !it.isNaN() && hypot(m.tx - lastX, m.ty - lastY) < 60f } ?: lastX, m.ty.takeIf { !it.isNaN() && hypot(m.tx - lastX, m.ty - lastY) < 60f } ?: lastY, 1f) } }
            is PoliceMission.Ev.Info -> { Events.post(e.text, if (e.good) Events.GOOD else Events.WARN, e.sub, cooldownMs = 0); Audio.event(Audio.EV_BEEP, 0.4f) }
            is PoliceMission.Ev.Splash -> Audio.event(Audio.EV_SPLASH, 1.6f, e.x, e.y); is PoliceMission.Ev.Shout -> { }
            is PoliceMission.Ev.Chase -> { val yr = Calendar.getInstance(); val y0 = yr.get(Calendar.YEAR); val mo = yr.get(Calendar.MONTH) + 1; val dn = count + (if (e.pro) 20 else 4); val tp = JobRules.boats["polizia"]?.topKmh(JobBook.lv(def, 0)) ?: 110f; val sd = bigR.nextLong(); val pts = JobPoints.points ?: emptyList(); val d = hypot(e.x - boat.x, e.y - boat.y); val only = e.call; val h = atan2(e.y - boat.y, e.x - boat.x)
                bigChase = exec.submit<Pursuit?> { try { var c = PoliceCalls.next(sd, dn, tp, y0, mo, null, true, only); var z = 0; while (!c.flees && z < 40) { z++; c = PoliceCalls.next(sd + z, dn, tp, y0, mo, null, true, only) }; Pursuit(world, c, pts).also { it.begin(e.x, e.y, h, d) } } catch (t: Throwable) { android.util.Log.e("Venice", "mission chase", t); null } } }
        }
        bigChase?.let { f -> if (f.isDone) { bigChase = null; val p = try { f.get() } catch (e: Exception) { null }; if (p != null && run == null) { gone = null; result = null; mine = null; run = p; last = p.call.kind; wpT = 0f; tile = Int.MIN_VALUE; lock = null; chaseOn = true } else m.chased(false, 0, 0) } }
        if (run == null) { if (m.tx.isNaN()) unpin() else { direct = m.step == PoliceMission.Step.RESCUE || m.step == PoliceMission.Step.GUARD || m.step == PoliceMission.Step.SAIL && hypot(m.tx - boat.x, m.ty - boat.y) < 170f; wpT -= dt; if (direct || wpT <= 0f || hypot(GameState.wpX - m.tx, GameState.wpY - m.ty) > 30f) { wpT = 3f; GameState.jobWaypoint(m.tx, m.ty, m.toName) } } }
        if (m.over) {
            if (m.step == PoliceMission.Step.WON) { pay(m.pay(JobBook.total(def)), m.stars, "${m.kind.title}: ${m.end.replaceFirstChar { it.lowercase() }}", ctx); standing = min(5f, standing + 0.25f); verdict(true); mate(listOf("Bel lavoro. Davvero.", "Questa la raccontiamo stasera.", "Ce l'abbiamo fatta. Respira.").random()) }
            else { Events.post("INTERVENTO FALLITO", Events.WARN, m.end, cooldownMs = 0); result = Result(0f, 0, m.end); standing = max(0f, standing - 0.1f); verdict(false) }
            endMission()
        }
    }
    /** the self-test: this big call, now, near (x, y) */
    fun testMission(k: PoliceMission.Kind, world: WorldMap, x: Float, y: Float) { missionOffer = null; mission = PoliceMission(k, world, (JobPoints.points ?: return).filter { it.name.isNotBlank() }, 5L, x, y, dark()); stepWas = null; search = true }
    /** the self-test: the nearest boat with somebody in it, chosen */
    fun testLock(): Track? = tracks.filter { it.hp > 0 && it.pose.size > 6 && it.pose[5] > 0f }.minByOrNull { it.dist }?.also { lock = it }
    private fun endMission() { mission = null; marks = emptyList(); chaseOn = false; bigChase = null; missionT = 420f + 300f * bigR.nextFloat(); freeSiren = false; if (run == null) unpin() }
    /** where they are in the picture, from the scene */
    fun markMission(vp: FloatArray, x0: Float, y0: Float) {
        val m = mission; if (m == null || run != null) { if (marks.isNotEmpty()) marks = emptyList(); return }
        val o = ArrayList<Mark>(); fun at(x: Float, y: Float, z: Float, kind: Int, k: Float) { val w = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]; if (w < 1f) return; val sx = (vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / w * 0.5f + 0.5f; val sy = 0.5f - (vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / w * 0.5f; if (sx in 0.03f..0.97f && sy in 0.1f..0.95f) o.add(Mark(sx, sy, hypot(x - x0, y - y0), kind, k)) }
        if (m.step == PoliceMission.Step.RESCUE) for (q in m.swimmers) if (!q.aboard) at(q.x, q.y, 1.1f, 0, max(q.up, (q.hold / 0.7f).coerceIn(0f, 0.3f)))
        if (m.step == PoliceMission.Step.GUARD || m.step == PoliceMission.Step.SAIL) for (b in m.boats) if (!b.gone && !b.turned) at(b.x, b.y, 3f, if (b.hot) 1 else 2, 0f)
        marks = o
    }
    /** always the same person in the same boat, lost and found again */
    private fun who(t: Track): Citizen = met.getOrPut(t.id) { NpcPeople.of(t.id, t.hp, t.len) }      // the same as everybody sees, before and after
    // ---------------------------------------------------------------- the scanner (core/Telelaser) and the look through it (core/Scope)
    @Volatile var tapScan = false
    /** what went wrong while the scope's own marks were drawn: it ends the shift */
    @Volatile var hudFault: Throwable? = null
    /** out of the picture: 1 back to the cabin, 2 after the boat it is on (the HUD's taps, taken by the scene) */
    @Volatile var tapOut = 0
    /** the squares the machine draws, a few times a second: left, top, right, bottom (0..1 of the picture), id, metres, sure 0..1, plain 0/1 */
    @Volatile var boxes: List<FloatArray> = emptyList()
    /** what the register says of the boat the scope is on */
    class Record(val id: Int, val hull: String, val paint: FloatArray, val name: String, val lines: List<Triple<String, String, /** 0 as it should be, 1 to look into, 2 plain */ Int>>, val stolen: Boolean, val theft: String, val readable: Boolean, val ago: String)
    @Volatile var record: Record? = null; private set
    /** the scope has turned to boat [id] (-1: to none) */
    fun scopeOn(id: Int) {
        if (id < 0) { if (record != null) { record = null; lock = null }; return }
        val k = tracks.firstOrNull { it.id == id } ?: return; if (lock !== k) lock = k; if (record?.id == id) return
        val c = who(k); val ok = c.readable; val q = Calendar.getInstance(); val now = q.get(Calendar.YEAR) * 12 + q.get(Calendar.MONTH); val ins = "%02d/%d".format(c.insuredTo % 12 + 1, c.insuredTo / 12)
        val l = ArrayList<Triple<String, String, Int>>(); fun row(a: String, b: String, s: Int = 2) { l.add(Triple(a, b, s)) }
        row("TARGA", if (ok) c.plate else "NON LEGGIBILE", if (ok) 2 else 1); row("MODELLO", "${k.name}, ${String.format(java.util.Locale.ITALY, "%.1f", k.len)} m")
        if (ok) { row("MOTORE", "${c.declaredHp} CV dichiarati"); row("INTESTATARIO", c.ownerName.ifBlank { c.fullName }); row("PORTATA", "${c.allowed} persone"); row("ISCRIZIONE", "ATTIVA", 0); row("ASSICURAZIONE", if (c.insuredTo >= now) "VALIDA FINO A $ins" else "SCADUTA $ins", if (c.insuredTo >= now) 0 else 1); row("TASSA D'ORMEGGIO", "REGOLARE", 0) }
        else { row("MOTORE", "stimato ${k.hp} CV"); row("INTESTATARIO", "serve la targa", 1) }
        record = Record(id, k.hull, k.paint, k.name, l, ok && c.stolen, theft(c.seed).first, ok, theft(c.seed).second); Scope.lines = l.size; Scope.stolen = ok && c.stolen
    }
    private fun dark() = com.blazebaal.venice.render.DayCycle.night > 0.5f
    /** when a stolen boat was reported, and how long ago that is */
    private fun theft(seed: Long): Pair<String, String> { val h = abs((seed xor 0x5DEECE66DL).hashCode()); val d = when (h % 3) { 0 -> 1 + h / 3 % 6; 1 -> 7 + h / 3 % 21; else -> 30 + h / 3 % 300 }; val q = Calendar.getInstance(); q.add(Calendar.DAY_OF_MONTH, -d)
        return String.format("%02d/%02d/%d", q.get(Calendar.DAY_OF_MONTH), q.get(Calendar.MONTH) + 1, q.get(Calendar.YEAR)) to (if (d == 1) "ieri" else if (d < 7) "$d giorni fa" else if (d < 14) "una settimana fa" else if (d < 30) "${d / 7} settimane fa" else if (d < 60) "un mese fa" else "${d / 30} mesi fa") }
    fun scanSaved(kmh: Float) { lock?.let { if (it.saved == 0f) it.saved = kmh } }
    /** after it: it doesn't know yet, and nobody has told it to stop. The first metres are sailed for you ([auto]) */
    private var self: Pilot? = null; private var selfWay: Future<FloatArray?>? = null
    private fun pursueIt(boat: Boat, world: WorldMap) {
        val r = lock ?: return; if (run != null || mission != null || !mayTake) return
        val dist = r.dist; startOn(r, boat, world); run?.siren = false; self = Pilot(world)
        val x = boat.x; val y = boat.y; val tx = r.x; val ty = r.y; selfWay?.cancel(true); selfWay = exec.submit<FloatArray?> { try { (planner ?: RoutePlanner(world).also { planner = it }).routeFit(x, y, tx, ty, 2.65f, 2.45f) } catch (e: Throwable) { null } }
        mate(if (dist > 150f) "Bene, andiamogli dietro." else "Eccolo. Gli stiamo dietro.")
    }
    @Volatile var tapPursue = false
    /** the boat sailed for you while the hands are busy: throttle and rudder into [o] */
    fun sailing(dt: Float, boat: Boat, o: FloatArray) {
        val p = self; o[0] = 0f; o[1] = 0f; if (p == null) return
        selfWay?.let { if (it.isDone) { selfWay = null; p.follow(try { it.get() } catch (e: Exception) { null }) } }
        if (p.route != null) { p.drive(dt, boat, 7.5f); o[0] = p.throttle.coerceIn(-0.6f, 0.62f); o[1] = p.steer } else { val r = run ?: return; val a = Pilot.wrap(atan2(r.boat.y - boat.y, r.boat.x - boat.x) - boat.heading); o[0] = if (abs(a) < 1.2f) 0.25f else 0.12f; o[1] = (a * 0.8f).coerceIn(-0.7f, 0.7f) }
    }
    fun sailed() { self = null; selfWay?.cancel(true); selfWay = null }
    private fun stopIt(boat: Boat, world: WorldMap) {
        val t = lock ?: return; if (!canStop) return
        startOn(t, boat, world); val p = run ?: return
        if (!p.order(ev)) { /* out of sight this very moment: the button is there again */ }
    }
    /** this boat of the traffic is yours to deal with from now on */
    /** what your instinct says of who you stopped, and your answer to it: 1 follow, 2 let go */
    @Volatile var gut: Instinct? = null; private set
    @Volatile var tapGut = 0
    // ---- in the canal (core/Swim, moved by render/PoliceScene)
    val swim = com.blazebaal.venice.core.Swim(); /** the arms are to work; out of it; the colleague's boathook */ @Volatile var swimOn = false; @Volatile var tapHaul = false; @Volatile var tapHook = false
    /** the platform from where you look: the angle (left +), metres; how long you have been in */ @Volatile var ladderAt = 0f; @Volatile var ladderM = 0f
    /** the hull of the traffic boat you are dealing with */
    var hisHull = ""; private set
    private fun startOn(t: Track, boat: Boat, world: WorldMap) {
        val c = who(t); val over = if (t.saved > 0f) Waterways.over(t.saved, t.limit) else 0f
        val call = PoliceCalls.ofTraffic(t.id, c, t.name, t.hp, t.len, t.beam, t.pose.copyOf(), t.pose[4], over)
        val p = Pursuit(world, call, JobPoints.points ?: emptyList()); p.begin(t.x, t.y, t.pose[2], t.dist); p.boat.surge = t.pose[4]; val again = !seenBefore.add(t.id); val dark = com.blazebaal.venice.render.DayCycle.night > 0.5f; val cal = Calendar.getInstance()
        hisHull = t.hull; gut = null; p.checkOf = { q -> PatrolCheck(q.citizen!!, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, q.overBy, dark, again, endings[t.id]).also { gut = Instinct(it, q.citizen.seed) } }
        taking = t.id; gone = null; result = null; mine = null; run = p; last = null; wpT = 0f; tile = Int.MIN_VALUE; lock = null; p.siren = true
        p.update(0.001f, boat.x, boat.y, boat.heading, boat.surge, ev)
    }
    /** the boat you were after belongs to another patrol already (online): that one keeps it */
    fun lost() { val r = run ?: return; if (r.call.npc < 0) return; run = null; gone = null; result = null; mine = null; taking = -1; giving = null; hint = ""; canBoard = false; Events.post("GIÀ FERMATA", Events.INFO, "se ne occupa un'altra pattuglia", key = "lost") }
    // ---- the test menu (Impostazioni, under "Mostra FPS", on duty): each thing by itself, now
    @Volatile var test = ""; private var voiceN = 0
    val TESTS = listOf("rapina" to "Rapina (tutti)", "elicottero" to "Elicottero", "sirena" to "Sirena", "voci" to "Prossima voce", "fuga" to "Inseguimento armato", "spari" to "Sparatoria", "motore" to "Motore che esplode", "resa" to "Resa", "ferma" to "Ferma tutto")
    private fun runTest(boat: Boat, world: WorldMap) {
        val t = test; if (t.isEmpty()) return; test = ""
        when (t) {
            "sirena" -> freeSiren = !freeSiren
            "elicottero" -> if (run?.phase == Pursuit.Phase.FLEE) HeliOps.force = true else HeliOps.bait = floatArrayOf(boat.x + cos(boat.heading) * 25f, boat.y + sin(boat.heading) * 25f, boat.heading, 0.2f)
            "voci" -> { val n = PoliceVoice.SAMPLES[voiceN++ % PoliceVoice.SAMPLES.size]; Events.post(n.second, android.graphics.Color.WHITE, n.first, cooldownMs = 0, life = 4000L, speech = true); PoliceVoice.say(n.second, n.third, PoliceVoice.CALL) }
            "rapina" -> { clear(); RaidRun.force = true }
            "ferma" -> { if (RaidRun.busy) RaidRun.tapLeave = true; HeliOps.stop(); ArmedRun.stop(); run = null; gone = null; freeSiren = false; unpin() }
            else -> {
                ArmedRun.stop(); val c = Calendar.getInstance(); var s = System.nanoTime(); var k = PoliceCalls.next(s, 20, JobRules.boats["polizia"]?.topKmh(JobBook.lv(def, 0)) ?: 110f, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, null, true, PoliceCall.Kind.SMUGGLE); while (!k.flees) k = PoliceCalls.next(++s, 20, 110f, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, null, true, PoliceCall.Kind.SMUGGLE)
                // ahead of you, on open water
                var x = boat.x; var y = boat.y; var h = boat.heading; for (d in floatArrayOf(32f, 24f, 45f, 16f)) { val q = (0 until 24).map { boat.heading + (if (it % 2 == 0) 1 else -1) * (it / 2) * 0.26f }.firstOrNull { a -> (2..(d / 2f).toInt() + 5).all { world.solid(boat.x + cos(a) * it * 2f, boat.y + sin(a) * it * 2f) < 0.1f } }; if (q != null) { x = boat.x + cos(q) * d; y = boat.y + sin(q) * d; h = q; break } }
                val p = Pursuit(world, k, JobPoints.points ?: emptyList()); p.begin(x, y, h, hypot(x - boat.x, y - boat.y)); gone = null; result = null; mission = null; missionOffer = null; mine = null; going = null; run = p; asked = p; wpT = 0f; tile = Int.MIN_VALUE; p.start(ev); ArmedRun.force = true; ArmedRun.begins(p, 99, boat.x, boat.y, boat.heading)
                if (t != "fuga") ArmedRun.jump(when (t) { "spari" -> Armed.Step.FIGHT; "motore" -> Armed.Step.BURST; else -> Armed.Step.SURRENDER })
            }
        }
    }
    // ---- for jobs/ArmedRun
    private var asked: Pursuit? = null; private var mateWay: Pair<Future<FloatArray?>, (FloatArray?) -> Unit>? = null; private var placed: List<Pair<Future<FloatArray?>, (FloatArray?) -> Unit>>? = null
    private fun matePlan(w: FloatArray, world: WorldMap, done: (FloatArray?) -> Unit) { if (mateWay != null || way != null) return; mateWay = exec.submit<FloatArray?> { try { (planner ?: RoutePlanner(world).also { planner = it }).routeFit(w[0], w[1], w[2], w[3], 2.65f, 2.45f) } catch (t: Throwable) { null } } to done }
    /** a spot for a patrol that comes to help: where the [i]th nearest one is, if that is far enough not to be seen appearing; else by water, out of sight */
    fun placeNear(x: Float, y: Float, i: Int, done: (FloatArray?) -> Unit) {
        val near = radio?.patrols?.sortedBy { hypot(it.x - x, it.y - y) }?.getOrNull(i)?.takeIf { hypot(it.x - x, it.y - y) in 110f..330f && !Pilot.sees(run?.world ?: return@takeIf false, x, y, it.x, it.y) }?.let { floatArrayOf(it.x, it.y, it.h) }; val w = run?.world ?: return done(null); val seed = shift + i * 7L
        placed = (placed ?: emptyList()) + ((exec.submit<FloatArray?> { near ?: RaidRun.place(w, x, y, listOf(floatArrayOf(x, y)), java.util.Random(seed)) ?: Pursuit.place(w, x, y, java.util.Random(seed)) { a, b, c, d -> fit(a, b, c, d, w) } }) to done)
    }
    fun onAir(who: String, t: String, words: Boolean = true) { if (radioOn) { speak(who, t, null); line = null; if (words) Events.post(t, android.graphics.Color.WHITE, if (who == PatrolRadio.ROOM) deskName else who, cooldownMs = 0, life = 2400L + t.length * 40L, speech = true) } }
    /** the boat put somewhere else (x, y, heading, speed) under a black screen, taken by the renderer; a buzz of the phone (1 your shot, 2 a hit on you) */
    @Volatile var moved: FloatArray? = null; @Volatile var buzz = 0
    fun replace(p: Pursuit) { gone = null; result = null; run = p; asked = p; wpT = 0f; tile = Int.MIN_VALUE; way = null; wayFor = null }
    fun after(e: List<Pursuit.Ev>, boat: Boat, ctx: Context) { for (x in e) tell(x, run, boat, ctx) }
    private val air = ArrayList<PatrolRadio.Ev>(); private var wageT = 0f
    // ---- the control room: who is on tonight, how many shifts you did together, how the last one went (kept with the save)
    private val shifts = IntArray(4); private val mood = IntArray(4); private var deskT = 0f; private var greeted = false; private var luck = 0; private var prefs: android.content.SharedPreferences? = null; private var quietT = 0f
    val deskName get() = PoliceDesk.ALL[PoliceVoice.desk].name
    private fun newDesk() { val r = java.util.Random(shift); val was = PoliceVoice.desk; PoliceVoice.desk = (was + 1 + r.nextInt(3)) % 4; deskT = 3.5f; greeted = false; luck = 0; quietT = 200f }
    private fun keepDesk() { if (!greeted) return; greeted = false; val d = PoliceVoice.desk; shifts[d]++; mood[d] = luck.sign; prefs?.edit()?.putInt("police_desk", d)?.putInt("police_desk_n$d", shifts[d])?.putInt("police_desk_m$d", mood[d])?.apply() }
    private fun deskTalk(dt: Float) {
        val d = PoliceVoice.desk; val p = PoliceDesk.ALL[d]
        if (!greeted) { deskT -= dt; if (deskT <= 0f && radioOn && line == null) { greeted = true; speak(PatrolRadio.ROOM, p.hello(shifts[d], mood[d], barkR), null) }; return }
        // a word when nothing happens, not often
        if (run != null || mission != null || going != null || line?.open == true) { quietT = max(quietT, 120f); return }
        quietT -= dt; if (quietT <= 0f) { quietT = 330f + 200f * barkR.nextFloat(); if (radioOn && !PoliceVoice.speaking) speak(PatrolRadio.ROOM, p.quiet[barkR.nextInt(p.quiet.size)], null) }
    }
    /** how it went, in the words of whoever is on */
    private fun verdict(well: Boolean) { luck += if (well) 1 else -1; if (!radioOn || barkR.nextFloat() > 0.6f) return; val p = PoliceDesk.ALL[PoliceVoice.desk]; val l = if (well) p.good else p.bad; val t = l[barkR.nextInt(l.size)]; line = Line(PatrolRadio.ROOM, t, null); PoliceVoice.say(t, PoliceVoice.ROOM, PoliceVoice.TALK) }
    /** the talk alongside: every new line of the check, spoken by whoever says it */
    private var heardN = 0; private var heardIn: PatrolCheck? = null
    private fun hear(k: PatrolCheck, r: Pursuit) {
        if (heardIn !== k) { heardIn = k; heardN = 0 }; val n = k.log.size; if (n < heardN) heardN = n
        while (heardN < n) { val q = k.log[heardN++]; when (q.who) {
            "Istinto" -> { }; "Tu" -> PoliceVoice.say(q.text, PoliceVoice.YOU, PoliceVoice.CALL); "Centrale" -> PoliceVoice.say(q.text, PoliceVoice.ROOM, PoliceVoice.CALL); "Collega" -> PoliceVoice.say(q.text, PoliceVoice.MATE, PoliceVoice.CALL)
            "Bambino" -> PoliceVoice.say(q.text, PoliceVoice.person(false, 0L, child = true), PoliceVoice.CALL, at = theirs); else -> PoliceVoice.say(q.text, voiceOf(r), PoliceVoice.CALL, at = theirs) } }
    }
    private fun speak(who: String, text: String, i: PatrolRadio.Incident?) {
        line = Line(who, text, i)
        when (who) {
            PatrolRadio.YOU -> PoliceVoice.say(text, PoliceVoice.YOU_AIR, PoliceVoice.CALL, PoliceVoice.YOU); PatrolRadio.ROOM -> PoliceVoice.say(text, PoliceVoice.ROOM, if (i != null) PoliceVoice.CALL else PoliceVoice.TALK)
            HeliOps.NAME -> PoliceVoice.say(text, PoliceVoice.FALCO, PoliceVoice.TALK); else -> PoliceVoice.patrol(who)?.let { PoliceVoice.say("$who. $text", it, PoliceVoice.CHAT) }
        }
    }
    /** euros of fines written this shift (never yours), and what comes out later about somebody you let go */
    @Volatile var fined = 0; private set
    private var lateNews: Pair<Citizen?, Float>? = null
    private fun rate(by: Float, why: String) { standing = (standing + by).coerceIn(0f, 5f); if (by < 0f) Events.post("VALUTAZIONE  ${String.format(java.util.Locale.ITALY, "%.1f", standing)}", Events.WARN, why, cooldownMs = 0) }
    private fun calls(dt: Float, boat: Boat, world: WorldMap, ctx: Context) {
        lastX = boat.x; lastY = boat.y; if (RaidRun.busy || CrewRun.riding) { if (tapSiren) { tapSiren = false; freeSiren = !freeSiren }; if (tapLamp) { tapLamp = false; search = !search }; tapRadio = false; if (line?.open == true) line = null; answer = 0; return }
        val x = boat.x; val y = boat.y; lastX = x; lastY = y; deskTalk(dt)
        val rd = radio ?: PatrolRadio((JobPoints.points ?: return).filter { it.name.isNotBlank() }, shift).also { it.begin(x, y); radio = it }
        if (tapRadio) { tapRadio = false; radioOn = !radioOn; if (!radioOn) { line = null; PoliceVoice.hush(); PoliceVoice.warm() }; Events.post(if (radioOn) "RADIO ACCESA" else "RADIO SPENTA", Events.INFO, if (radioOn) "" else "la centrale non ti chiamerà", cooldownMs = 0); ctx.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putBoolean("police_radio", radioOn).apply() }
        if (run == null && tapSiren) freeSiren = !freeSiren
        if (run != null) freeSiren = false; if (mission != null && run == null && tapLamp) search = !search
        rd.on = radioOn; rd.busy = run != null || mission != null || missionOffer != null || going != null || next != null || SceneRun.mine != null || StationRun.full; rd.night = com.blazebaal.venice.render.DayCycle.night > 0.5f
        air.clear(); rd.update(dt, x, y, air); if (mission != null || missionOffer != null) air.removeAll { it is PatrolRadio.Ev.Say }      // one thing at a time on the air
        // the other patrols' ways, after yours and the suspect's
        rd.want?.let { q -> if (radioWay == null && way == null && next == null) { radioWay = exec.submit<FloatArray?> { try { (planner ?: RoutePlanner(world).also { planner = it }).routeFit(q[0], q[1], q[2], q[3], 2.65f, 2.45f) } catch (t: Throwable) { null } } } }      // one at a time: it is asked for until it is answered
        radioWay?.let { if (it.isDone) { rd.route(try { it.get() } catch (e: Exception) { null }); radioWay = null } }
        // your answer
        val a = answer; answer = 0; val l = line
        if (a != 0 && l != null && l.open) { val i = l.incident!!; if (a == 1) { if (rd.take(i, air)) go(i, boat, world) } else rd.refuse(i, air) }
        for (e in air) when (e) { is PatrolRadio.Ev.Say -> speak(e.who, e.text, e.incident); is PatrolRadio.Ev.Standing -> rate(e.by, e.why); is PatrolRadio.Ev.Gone -> if (going === e.incident) { going = null; unpin() } }
        // found: the boat it is about
        next?.let { f -> if (f.isDone) { next = null; val o = try { f.get() } catch (e: Exception) { android.util.Log.e("Venice", "police call", e); null }; val i = mine
            if (o != null && i != null && run == null) { val p = Pursuit(world, o.call, JobPoints.points ?: emptyList()); p.begin(o.at[0], o.at[1], o.at[2], o.at[3], o.tow); gone = null; result = null; run = p; last = o.call.kind; wpT = 0f; tile = Int.MIN_VALUE }
            else if (i != null) { going = i; look = 0f } } }
        // somewhere to look: you are there, and slow; the colleague has a word with whoever called
        going?.let { i ->
            val d = hypot(i.at.cx - x, i.at.cy - y); GameState.jobWaypoint(i.at.cx, i.at.cy, "${i.kind.label} · ${i.at.name}")
            if (d < 26f && abs(boat.surge) < 1.6f) { if (look == 0f) mate("Eccoci. Vedo di capire cosa è successo."); look += dt } else if (look < 9f) look = max(0f, look - dt * 0.5f)
            if (look > 9f) {
                val good = kotlin.random.Random.nextFloat() < 0.8f; air.clear(); going = null; mine = null; rd.done(i, good, air); for (e in air) if (e is PatrolRadio.Ev.Say) speak(e.who, e.text, null)
                val eur = JobRules.eurHour / 3600f * (JobRules.parSeconds("polizia", goingM, 0f) + 24f); pay(eur, if (good) 5 else 4, i.kind.label, ctx); standing = min(5f, standing + 0.1f); unpin()
            }
        }
        // the wage of being out there at all, by the quarter of an hour of play
        wage(dt, ctx)
    }
    /** the patrols with their siren on, the two nearest: number, x, y */
    fun sirens(): List<FloatArray> { val rd = radio ?: return emptyList(); val out = ArrayList<FloatArray>(2); ArmedRun.a?.let { a -> if (a.step < Armed.Step.SURRENDER) for (m in a.mates) if (hypot(m.boat.x - lastX, m.boat.y - lastY) < 900f) out.add(floatArrayOf(60f + m.n, m.boat.x, m.boat.y)) }; RaidRun.patrols(lastX, lastY) { n, x, y -> out.add(floatArrayOf(70f + n, x, y)) }; try { for (p in rd.patrols) if (p.siren && hypot(p.x - lastX, p.y - lastY) < 900f) out.add(floatArrayOf(p.n.toFloat(), p.x, p.y)) } catch (e: ConcurrentModificationException) { }; if (out.size > 2) { out.sortBy { hypot(it[1] - lastX, it[2] - lastY) }; return out.subList(0, 2) }; return out }
    private var lastX = 0f; private var lastY = 0f
    private var radioWay: Future<FloatArray?>? = null
    private fun pay(eur: Float, stars: Int, what: String, ctx: Context) { CrewLink.paid(eur, stars, what); count++; earned += eur; Jobs.credit(eur); JobStats.task("polizia", eur, stars.toFloat()); save(ctx); result = Result(eur, stars, what); Events.post("SERVIZIO CONCLUSO  € ${JobStats.euro(eur)}", Events.GOOD, what, cooldownMs = 0, life = 3500L) }
    /** on your way: the boat it is about is worked out on the worker, near the place the radio named */
    private fun go(i: PatrolRadio.Incident, boat: Boat, world: WorldMap) {
        mine = i; goingM = hypot(i.at.cx - boat.x, i.at.cy - boat.y) * 1.35f; look = 0f; val k = playable(i.kind)
        if (k == null) { going = i; return }
        val x = boat.x; val y = boat.y; val seed = System.nanoTime(); val done = count; val lv = JobBook.total(def); val top = JobRules.boats["polizia"]?.topKmh(JobBook.lv(def, 0)) ?: 110f
        val c = Calendar.getInstance(); val yr = c.get(Calendar.YEAR); val mo = c.get(Calendar.MONTH) + 1; val pts = JobPoints.points ?: emptyList()
        next = exec.submit<Offer?> {
            val call = PoliceCalls.next(seed, done, top, yr, mo, null, true, k); val w = fit(x, y, i.at.cx, i.at.cy, world)
            val at = if (w != null && w.size >= 4) floatArrayOf(i.at.cx + i.at.nx * 3f, i.at.cy + i.at.ny * 3f, atan2(i.at.nx, -i.at.ny), RoutePlanner.length(w)) else null
            val to = if (at == null || !call.kind.help) null else Pursuit.towPlace(pts, at[0], at[1], java.util.Random(seed)) { a, b, cx, cy -> fit(a, b, cx, cy, world) }
            if (at == null || call.kind.help && to == null) null else { val p = Pursuit(world, call, pts); p.levels = lv; p.begin(at[0], at[1], at[2], at[3], to); Offer(call, at, p.reward().roundToInt(), i.at.name, to) }
        }
    }

    /** the pin: on the boat itself when you see it, moved now and then while a way there has to be planned */
    private fun pin(r: Pursuit, dt: Float, boat: Boat) {
        if (r.call.npc >= 0) { if (GameState.wpJob) unpin(); direct = r.seen; return }        // you chose it yourself: nothing on the map, you follow it with your eyes
        val name = if (r.phase == Pursuit.Phase.SPOT) (if (r.call.kind.help) "Barca in avaria" else "Ultima posizione nota") else if (r.call.kind.help) "Barca in avaria" else "Sospettato"
        wpT -= dt
        if (r.phase == Pursuit.Phase.TOW) { direct = false; r.tow?.let { if (wpT <= 0f) { wpT = 2f; GameState.jobWaypoint(it.cx, it.cy, it.name) } }; return }
        if (r.phase >= Pursuit.Phase.BOARD) { unpin(); return }
        direct = r.seen && r.dist < 170f
        if (direct) { GameState.jobWaypoint(r.boat.x, r.boat.y, name); wpT = 0f }
        else if (wpT <= 0f || hypot(GameState.wpX - r.boat.x, GameState.wpY - r.boat.y) > 220f) { wpT = 3.5f; GameState.jobWaypoint(r.boat.x, r.boat.y, name) }
    }
    /** in plain sight: no route, the arrow and the distance are straight to it */
    @Volatile var direct = false; private set
    private fun unpin() { direct = false; if (GameState.wpJob) GameState.clearWaypoint() }

    private fun tell(e: Pursuit.Ev, r: Pursuit?, boat: Boat, ctx: Context) {
        when (e) {
            is Pursuit.Ev.Say -> {
                Events.post(e.text, android.graphics.Color.WHITE, e.who, cooldownMs = 0, life = 3000L + e.text.length * 45L, speech = true)
                if (e.who == "Tu") { if (r != null && r.phase <= Pursuit.Phase.FLEE) PoliceVoice.say(e.text, PoliceVoice.YOU_LOUD, PoliceVoice.CALL, PoliceVoice.YOU, mineAt) else PoliceVoice.say(e.text, PoliceVoice.YOU, PoliceVoice.TALK, PoliceVoice.YOU_LOUD) } else PoliceVoice.say(e.text, voiceOf(r), PoliceVoice.TALK, at = theirs)
            }
            is Pursuit.Ev.Info -> Events.post(e.text, if (e.good) Events.GOOD else Events.WARN, e.sub, cooldownMs = 0)
            is Pursuit.Ev.Crate -> Audio.event(Audio.EV_SPLASH, 2.2f, e.x, e.y)
            is Pursuit.Ev.Bump -> if (!e.police && r != null) Audio.event(Audio.EV_IMPACT, e.speed * 0.6f, r.boat.x, r.boat.y, 5f)
            is Pursuit.Ev.Moor -> when (e.kind) { 0 -> Audio.event(Audio.EV_ROPE, 1f, boat.x, boat.y); 1 -> { Audio.event(Audio.EV_ROPE, 1f, boat.x, boat.y); Audio.event(Audio.EV_SCRAPE, 0.6f, boat.x, boat.y) }; else -> Audio.event(Audio.EV_DEPART, 1f, boat.x, boat.y) }
            is Pursuit.Ev.Lost -> { verdict(false); Events.post("È SCAPPATO", Events.WARN, e.why, cooldownMs = 0); result = Result(0f, 0, e.why) }
            is Pursuit.Ev.Paid -> { verdict(true)
                if (r?.verdict == Papers.Verdict.ARREST) Audio.event(Audio.EV_CUFFS, 1f, boat.x, boat.y)
                // the crates picked up on the way are paid with it
                val eur = e.eur + (r?.let { it.got * it.crateWorth() } ?: 0f)
                CrewLink.paid(eur, e.stars, e.line); paid = r?.got ?: 0; count++; earned += eur; Jobs.credit(eur); JobStats.task("polizia", eur, e.stars.toFloat()); save(ctx)
                result = Result(eur, e.stars, e.line)
                Events.post("SERVIZIO CONCLUSO  € ${JobStats.euro(eur)}", Events.GOOD, e.line, cooldownMs = 0, life = 3500L)
            }
        }
    }

    /** the boats of the traffic (render/GameRenderer) */
    @Volatile var cat: BoatCatalog? = null
    fun start() {
        JobBook.active = "polizia"; shift = System.nanoTime(); missionOffer = null; mission = null; missionT = 80f; chaseOn = false; tapMission = 0; Telelaser.reset(); tapScan = false; tapOut = 0; tapPursue = false; hudFault = null; Scope.abort(); boxes = emptyList(); record = null; nextT = 3.5f; run = null; gone = null; offer = null; result = null; last = null; next?.cancel(true); next = null
        radio = null; line = null; going = null; mine = null; radioWay = null; freeSiren = false; wageT = 0f; met.clear(); seenBefore.clear(); endings.clear(); barked.clear(); bark = null; lock = null; tracks = emptyList(); taking = -1; giving = null; fined = 0; lateNews = null; PoliceVoice.warm(); newDesk(); Events.post("IN SERVIZIO", Events.GOOD, "pattuglia dove vuoi: la radio parla, decidi tu", cooldownMs = 0)
    }
    fun stop() {
        CrewRun.stop(); StationRun.stop(); HeliOps.stop(); ArmedRun.stop(); mateWay = null; placed = null; missionOffer = null; mission = null; marks = emptyList(); chaseOn = false; making?.cancel(true); making = null; bigWay = null; bigLen = null; bigChase = null
        Telelaser.reset(); Scope.abort(); boxes = emptyList(); record = null; sailed()
        lock = null; tracks = emptyList(); lateNews = null; run?.let { r -> if (r.call.npc >= 0 && !r.taken) { val q = r.call.pose!!.copyOf(); q[0] = r.boat.x; q[1] = r.boat.y; q[2] = r.boat.heading; q[4] = 0f; giving = r.call.npc to q } }
        radio = null; line = null; going = null; mine = null; radioWay?.cancel(true); radioWay = null; freeSiren = false
        run = null; gone = null; offer = null; result = null; next?.cancel(true); next = null; way = null; wayFor = null; canBoard = false; hint = ""; direct = false
        if (on) { JobBook.active = null; GameState.clearWaypoint() }
        GameState.policePhase = -1; if (greeted) PoliceVoice.say(PoliceDesk.ALL[PoliceVoice.desk].end, PoliceVoice.ROOM, PoliceVoice.CALL); keepDesk(); PoliceVoice.close()
    }
}
