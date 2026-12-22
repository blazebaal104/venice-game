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
    val crate: Pursuit.Crate? get() { val g = gone ?: return null; if (!on || run != null || g.phase != Pursuit.Phase.DONE || g.phaseT > CRATES_S) return null; return g.crates.filter { !it.got }.minByOrNull { hypot(it.x - GameState.x, it.y - GameState.y) } }
    private val def get() = JobBook.POLICE

    val on get() = JobBook.active == "polizia"
    val chasing get() = on && run?.phase == Pursuit.Phase.FLEE
    /** heard, and minded by the traffic */
    val sirenOn: Boolean get() { val r = run ?: return false; return on && r.siren && (r.phase == Pursuit.Phase.ORDER || r.phase == Pursuit.Phase.FLEE || r.phase == Pursuit.Phase.SPOT && r.call.kind == PoliceCall.Kind.RUNAWAY) }
    /** the blue lamps: with the siren, and all the time a boat is stopped */
    val flashing: Boolean get() { val r = run ?: return false; return on && (sirenOn || r.phase >= Pursuit.Phase.ORDER && r.phase <= Pursuit.Phase.TOW) }
    /** the boat the player is after, or the one leaving */
    val shown get() = if (!on) null else run ?: gone
    fun stats() = count to earned
    /** a number of its own for every shift: the same colleague until it ends */
    @Volatile var shift = 1L; private set
    /** the suspect's engine for the mixer, in LiveBoats.audio's format */
    private val engine = FloatArray(9); private var heard: List<FloatArray>? = null; private var heardOf: List<FloatArray>? = null
    fun sounds(others: List<FloatArray>): List<FloatArray> {
        val s = shown ?: return others
        val top = max(6f, s.top); val v = abs(s.boat.surge); val still = s.phase in Pursuit.Phase.STOPPED..Pursuit.Phase.CHECK
        engine[0] = s.boat.x; engine[1] = s.boat.y; engine[2] = s.boat.surge; engine[3] = 9f; engine[4] = if (still) 1f else 0f
        engine[5] = if (s.call.kind.help || s.docked) 0f else (0.16f + 0.84f * (v / top)).coerceIn(0f, 1f); engine[6] = s.boat.heading; engine[7] = 990001f; engine[8] = 1f
        if (s.call.kind.help || s.docked) return others
        if (heardOf !== others || heard == null) { heardOf = others; heard = ArrayList<FloatArray>(others.size + 1).also { it.addAll(others); it.add(engine) } }
        return heard!!
    }
    private var musicT = 0f; private var beepT = 0f; private var chatT = 20f; private var mateT = 0f; private var was: Pursuit.Phase? = null; private var wasRun: Pursuit? = null
    private val chat = listOf("Centrale a pattuglia tre, rientrate a Tronchetto.", "Pattuglia cinque, siamo in Canal Grande, tutto regolare.", "Centrale a tutte le unità: acqua alta prevista stasera.", "Pattuglia due, controllo terminato alla Giudecca.",
        "Centrale, qui pattuglia quattro: traffico intenso a Rialto.", "Pattuglia uno, assistiamo un vaporetto a San Zaccaria.", "Centrale a pattuglia sei, serve una mano a Murano.", "Ricevuto, centrale. Passiamo per il Canale della Giudecca.")
    private fun mate(t: String) { mateT = 9f; Events.post(t, android.graphics.Color.WHITE, "Collega", cooldownMs = 0, life = 2600L + t.length * 40L, speech = true); PoliceVoice.say(t, PoliceVoice.MATE) }
    /** what is heard and said that changes nothing: the music of a party, the speed gun, the radio's talk, the colleague's */
    private fun ambience(dt: Float, r: Pursuit?) {
        mateT -= dt
        if (r == null) {
            if (offer == null) { chatT -= dt; if (chatT <= 0f) { chatT = 28f + 30f * Math.random().toFloat(); Audio.event(Audio.EV_RADIO, 0.35f); PoliceVoice.say(chat.random(), PoliceVoice.RADIO) } }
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

    fun load(c: Context) { val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE); count = p.getInt("job_polizia_done", 0); earned = p.getFloat("job_polizia_earned", 0f) }
    private fun save(c: Context) { c.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putInt("job_polizia_done", count).putFloat("job_polizia_earned", earned).apply() }

    /** the ways of the job's boats: a small hull's, that can take the rii (exec thread) */
    private fun fit(ax: Float, ay: Float, bx: Float, by: Float, world: WorldMap): FloatArray? {
        val pl = planner ?: RoutePlanner(world).also { planner = it }
        return try { pl.routeFit(ax, ay, bx, by, 2.3f, 1.9f) } catch (t: Throwable) { android.util.Log.e("Venice", "police way", t); null }
    }

    /** once a frame (GL thread); [boat] is the player's, [steps] how many physics steps its frame took */
    fun tick(dt: Float, boat: Boat, steps: Int, world: WorldMap, ctx: Context) {
        if (!on) { GameState.policePhase = -1; if (boat.others.isNotEmpty()) boat.others = emptyList(); return }
        if (dt <= 0f) return
        calls(dt, boat, world)
        ev.clear()
        val r = run; ambience(dt, r)
        if (r != null) {
            r.gear = JobBook.lv(def, 1); r.levels = JobBook.total(def)
            if (tapSiren) r.siren = !r.siren; if (tapLamp) r.lamp = !r.lamp
            if (tapOrder) r.order(ev)
            if (tapBoard) r.board(boat.x, boat.y, boat.heading, boat.surge, ev)
            decided?.let { r.decide(it, ev) }
        }
        tapSiren = false; tapLamp = false; tapOrder = false; tapBoard = false; decided = null
        for (p in listOfNotNull(r, gone)) sail(p, dt, boat, steps, world)
        boat.others = r?.boxes() ?: emptyList()
        for (e in ev) tell(e, r, boat, ctx)
        if (r != null) {
            canBoard = r.canBoard(boat.surge); hint = r.hint(boat.surge)
            pin(r, dt, boat)
            if (r.over) { gone = r; run = null; nextT = 7f; canBoard = false; hint = ""; unpin() }
        }
        gone?.let { g ->
            if (g.got > paid && run == null) { val e = (g.got - paid) * g.crateWorth(); paid = g.got; earned += e; Jobs.credit(e); save(ctx); Events.post("CASSA RECUPERATA  € ${JobStats.euro(e)}", Events.GOOD, cooldownMs = 0); Audio.event(Audio.EV_DOCK, 0.6f, boat.x, boat.y) }
            val c = crate
            if (c != null) { nextT = max(nextT, 3f); direct = true; GameState.jobWaypoint(c.x, c.y, "Cassa in acqua") } else if (run == null && GameState.wpName == "Cassa in acqua") unpin()
        }
        gone?.let { if (crate == null && hypot(it.boat.x - boat.x, it.boat.y - boat.y) > 380f || it.phaseT > 160f) gone = null }
        GameState.policePhase = run?.phase?.ordinal ?: -1
    }
    /** where the player's boat is held while it is alongside */
    val auto get() = (run ?: gone)?.auto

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

    private fun calls(dt: Float, boat: Boat, world: WorldMap) {
        val o = offer
        if (o != null) {
            val a = answer; answer = 0
            if (a == 1) {
                offer = null; result = null; gone = null
                val p = Pursuit(world, o.call, JobPoints.points ?: emptyList())
                p.begin(o.at[0], o.at[1], o.at[2], o.at[3], o.tow); run = p; last = o.call.kind; wpT = 0f; tile = Int.MIN_VALUE
                Audio.event(Audio.EV_RADIO, 0.8f); PoliceVoice.say("Ricevuto, andiamo.", PoliceVoice.OFFICER)
            } else if (a == 2 || System.currentTimeMillis() - o.since > OFFER_S * 1000f) { offer = null; last = o.call.kind; nextT = 6f; if (a != 2) Events.post("CHIAMATA PASSATA A UN'ALTRA PATTUGLIA", Events.INFO, cooldownMs = 0) }
            return
        }
        answer = 0
        if (run != null) return
        val f = next
        if (f == null) {
            nextT -= dt; if (nextT > 0f) return
            val x = boat.x; val y = boat.y; val seed = System.nanoTime(); val done = count; val lv = JobBook.total(def); val was = last
            val top = JobRules.boats["polizia"]?.topKmh(JobBook.lv(def, 0)) ?: 110f
            val c = Calendar.getInstance(); val yr = c.get(Calendar.YEAR); val mo = c.get(Calendar.MONTH) + 1; val dark = com.blazebaal.venice.render.DayCycle.night > 0.5f
            next = exec.submit<Offer?> {
                val call = PoliceCalls.next(seed, done, top, yr, mo, was, dark)
                val at = Pursuit.place(world, x, y, java.util.Random(seed)) { a, b, cx, cy -> fit(a, b, cx, cy, world) }
                val to = if (at == null || !call.kind.help) null else Pursuit.towPlace(JobPoints.points ?: emptyList(), at[0], at[1], java.util.Random(seed)) { a, b, cx, cy -> fit(a, b, cx, cy, world) }
                if (at == null || call.kind.help && to == null) null else {
                    val near = JobPoints.points?.minByOrNull { hypot(it.cx - at[0], it.cy - at[1]) }?.name ?: "in laguna"
                    val p = Pursuit(world, call, JobPoints.points ?: emptyList()); p.levels = lv; p.begin(at[0], at[1], at[2], at[3], to)
                    Offer(call, at, p.reward().roundToInt(), near, to)
                }
            }
        } else if (f.isDone) {
            next = null
            val got = try { f.get() } catch (e: Exception) { android.util.Log.e("Venice", "police call", e); null }
            if (got == null) { nextT = 4f; return }
            offer = got; Audio.event(Audio.EV_RADIO, 1f)
            PoliceVoice.say("Centrale a pattuglia sette. ${got.call.kind.title}, zona ${got.place}. ${got.call.title}.", PoliceVoice.RADIO)
        }
    }

    /** the pin: on the boat itself when you see it, moved now and then while a way there has to be planned */
    private fun pin(r: Pursuit, dt: Float, boat: Boat) {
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
                if (e.who == "Tu") { if (r?.phase == Pursuit.Phase.ORDER) Audio.event(Audio.EV_RADIO, 0.6f); PoliceVoice.say(e.text, PoliceVoice.OFFICER) } else PoliceVoice.say(e.text, PoliceVoice.SUSPECT)
            }
            is Pursuit.Ev.Info -> Events.post(e.text, if (e.good) Events.GOOD else Events.WARN, e.sub, cooldownMs = 0)
            is Pursuit.Ev.Crate -> Audio.event(Audio.EV_SPLASH, 2.2f, e.x, e.y)
            is Pursuit.Ev.Bump -> if (!e.police && r != null) Audio.event(Audio.EV_IMPACT, e.speed * 0.6f, r.boat.x, r.boat.y, 5f)
            is Pursuit.Ev.Moor -> when (e.kind) { 0 -> Audio.event(Audio.EV_ROPE, 1f, boat.x, boat.y); 1 -> { Audio.event(Audio.EV_ROPE, 1f, boat.x, boat.y); Audio.event(Audio.EV_SCRAPE, 0.6f, boat.x, boat.y) }; else -> Audio.event(Audio.EV_DEPART, 1f, boat.x, boat.y) }
            is Pursuit.Ev.Lost -> { Events.post("È SCAPPATO", Events.WARN, e.why, cooldownMs = 0); result = Result(0f, 0, e.why) }
            is Pursuit.Ev.Paid -> {
                if (r?.verdict == Papers.Verdict.ARREST) Audio.event(Audio.EV_CUFFS, 1f, boat.x, boat.y)
                // the crates picked up on the way are paid with it
                val eur = e.eur + (r?.let { it.got * it.crateWorth() } ?: 0f)
                paid = r?.got ?: 0; count++; earned += eur; Jobs.credit(eur); JobStats.task("polizia", eur, e.stars.toFloat()); save(ctx)
                result = Result(eur, e.stars, e.line)
                Events.post("SERVIZIO CONCLUSO  € ${JobStats.euro(eur)}", Events.GOOD, e.line, cooldownMs = 0, life = 3500L)
            }
        }
    }

    fun start() {
        JobBook.active = "polizia"; shift = System.nanoTime(); chatT = 25f; nextT = 3.5f; run = null; gone = null; offer = null; result = null; last = null; next?.cancel(true); next = null
        PoliceVoice.warm(); Events.post("IN SERVIZIO", Events.GOOD, "resta in ascolto: la centrale ti chiama", cooldownMs = 0)
    }
    fun stop() {
        run = null; gone = null; offer = null; result = null; next?.cancel(true); next = null; way = null; wayFor = null; canBoard = false; hint = ""; direct = false
        if (on) { JobBook.active = null; GameState.clearWaypoint() }
        GameState.policePhase = -1; PoliceVoice.hush()
    }
}
