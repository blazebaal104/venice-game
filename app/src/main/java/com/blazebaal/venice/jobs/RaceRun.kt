// A race as the game plays it: ties the room's referee (core/RaceClient, tools/play/race.js) to the boat, the wallet, the sounds and the pages. Asked for from the
// pages and the HUD (any thread) with ask {}, run on the GL thread by tick(); what the pages and the HUD read is one object made anew every frame (view).
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.core.net.NetSession
import com.blazebaal.venice.core.net.Online
import com.blazebaal.venice.core.net.Wire
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import com.blazebaal.venice.ui.Settings
import kotlin.math.*

object RaceRun {
    enum class Step { NONE, LOBBY, COUNT, RACE, DONE }
    /** everything there is to show, once a frame */
    class View(val step: Step, val race: RaceInfo?, val me: Racer?, val order: List<Racer>, /** 1.. */ val place: Int, val lap: Int, /** seconds to the start (below 0: since) */ val toGo: Float, /** my time so far, penalties in it, s */ val time: Float,
               /** the one ahead, the one behind: name and seconds, NaN not known */ val ahead: Pair<String, Float>?, val behind: Pair<String, Float>?, /** x, y, course, half width of my next gate, null none */ val gate: FloatArray?, val after: FloatArray?, val solo: Boolean, /** the open races here */ val list: List<RaceInfo>, /** the referee is there */ val ready: Boolean, /** there is a link to the room */ val linked: Boolean)
    private val empty = View(Step.NONE, null, null, emptyList(), 0, 0, 0f, 0f, null, null, null, null, false, emptyList(), false, false)
    @Volatile var view = empty; private set
    @Volatile var invite: RaceInvite? = null; private set; @Volatile var inviteAt = 0L; private set
    /** how it ended, for the podium; the race as it was then */ @Volatile var result: RaceResult? = null; private set; @Volatile var ended: RaceInfo? = null; private set
    /** what I was given or it cost me, cents, already in the wallet */ @Volatile var gain = 0L; private set
    /** my best on each course (ms), kept on the phone; the best of everybody, as the server knows them */ private val mineBest = HashMap<String, Int>(); @Volatile var record = false; private set
    fun best(route: String): Int = synchronized(mineBest) { mineBest[route] ?: 0 }
    @Volatile var board: Map<String, List<Triple<String, String, Int>>> = emptyMap(); private set
    /** the grid I am about to be put on: x, y */ @Volatile var ahead: FloatArray? = null; private set
    /** the boat is held where the race has put it (no helm) */ @Volatile var held = false; private set
    /** on the grid or racing: no jobs, no doors, no teleport */ val locked get() = view.step == Step.COUNT && view.toGo < GRID_S + 0.5f || view.step == Step.RACE
    val racing get() = view.step == Step.RACE
    /** 1: black, while the boat is put somewhere */ @Volatile var black = 0f; private set
    /** a stretch without moving, for the HUD's button */ @Volatile var stuck = 0f; private set
    /** a gate was left out: until when it is said */ @Volatile var missedAt = 0L; private set; @Volatile var passedAt = 0L; private set; @Volatile var passedMs = 0; private set; @Volatile var goAt = 0L; private set
    /** the boat is to be put here (GL thread takes it): x, y, heading */ @Volatile var moved: FloatArray? = null
    private const val GRID_S = 10f; private const val FREE_S = 3f

    private val inbox = java.util.concurrent.ConcurrentLinkedQueue<String>(); private val asks = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()
    private var client: RaceClient? = null; private var solo: SoloReferee? = null; private var ctx: Context? = null; private var link = ""; private var lostAt = 0L; private var linkAt = 0L; private var net: NetSession? = null; private var said = ""; private var duty = false; private var onGrid = ""; private var beep = 99; private var wasStep = Step.NONE; private var join = ""; private var joinAt = 0L; private var fadeT = 9f; private var alerted = HashSet<String>(); @Volatile var overAt = 0L; private set; private var recAsked = HashMap<String, Long>(); private var before: FloatArray? = null
    /** GL thread or the pages' */ fun ask(f: () -> Unit) { asks.add(f) }
    /** the network's thread */ fun hear(t: String) { inbox.add(t) }

    // ---- what the pages ask
    fun create(route: String, paid: Boolean, private: Boolean) = ask { if (may(route)) client?.create(route, paid, private) }
    fun join(id: String) = ask { client?.races?.get(id)?.let { r -> if (may(r.routeId)) { if (r.fee > Jobs.cents) no("soldi") else client?.join(id) } } }
    /** into whatever is open and can be paid; else one of one's own, on a course that is right for this boat */
    fun quick() = ask { val c = client ?: return@ask; val l = c.races.values.filter { r -> r.lobby && !r.private && r.men.size < (r.route?.seats ?: 0) && r.fee <= Jobs.cents && fits(r.route) && (r.route?.night != true || nightNow()) }.sortedWith(compareByDescending<RaceInfo> { it.men.size }.thenBy { it.route?.hard ?: 9 })
        if (l.isNotEmpty()) c.join(l[0].id) else { val near = RaceRoute.all.filter { !it.night && it.hard <= 3 && fits(it) && c.races.values.none { q -> q.routeId == it.id && !q.over } }.sortedBy { hypot(it.mark[0] - GameState.x, it.mark[1] - GameState.y) }.take(6); near.randomOrNull()?.let { if (may(it.id)) c.create(it.id, false, false) } } }
    fun ready(on: Boolean) = ask { client?.ready(on) }
    fun leave() = ask { result = null; ended = null; client?.leave(); solo?.let { it.hear("leave"); solo = null }; pump(); join = "" }
    fun again() = ask { result = null; val r = ended; ended = null; if (solo != null || r?.id?.startsWith("solo") == true) { solo = null; client?.let { it.races.keys.removeAll { k -> k.startsWith("solo") } }; r?.let { start(it.routeId) } } else r?.let { client?.say?.invoke("again\t${it.id}") } }
    /** the podium has been seen: out of that race (nothing of it is left to come) */ fun closeResult() { result = null; ended = null; ask { val r = client?.race; if (r != null && (r.over || (client?.me?.end ?: 0) > 0 || client?.me?.out?.isNotEmpty() == true)) client?.leave() } }
    fun invite(code: String) = ask { client?.say?.invoke("invite\t$code") }
    fun back() = ask { client?.say?.invoke("back"); stuck = 0f }
    fun records(route: String) = ask { val t = System.currentTimeMillis(); if (t - (recAsked[route] ?: 0L) > 20_000L) { recAsked[route] = t; client?.say?.invoke("rec\t$route") } }
    /** the course alone, against the clock: needs nobody, pays nothing */ fun practice(route: String) = ask { if (may(route, true)) start(route) }
    private fun start(route: String) { val r = RaceRoute.of(route) ?: return; val c = client ?: return; c.leave(); result = null; ended = null; solo = SoloReferee(r, key(), Settings.playerName.ifBlank { "Tu" }, BoatGarage.active, top(), { System.nanoTime() / 1e6 }) { inbox.add(it) } }
    /** back to where I was when the race took me */ fun home() = ask { before?.let { moved = it; fadeT = 0f }; before = null; result = null; ended = null }
    val hasHome get() = before != null

    fun accept() { val v = invite ?: return; invite = null; ask { if (v.room.isNotEmpty() && v.room != Online.room) { Online.room = v.room }; join = v.race; joinAt = System.currentTimeMillis(); if (JobBook.active != null || GameState.taxiOn) GameState.jobRequest = "-"; if (StationVisit.on) StationVisit.tapExit = true } }
    fun decline() { invite = null }

    /** Venice's hour is one of the illegal ones' */ fun nightNow(): Boolean { val h = if (!GameState.hourOverride.isNaN()) GameState.hourOverride else Traffic.hourOf(Wire.now().toLong().let { if (it < 1_000_000_000_000L) System.currentTimeMillis() else it }); return h >= 20f || h < 6f }
    fun air(id: String) = when (id) { "keylargo" -> 2.9f; "selemar" -> 2.05f; "asmarine" -> 2.0f; else -> 1.7f }
    fun fits(r: RaceRoute?) = r != null && r.air >= air(BoatGarage.active)
    /** what stands in the way of a race now, "" nothing */
    fun obstacle(): String = when { GameState.taxiOn || JobBook.active != null -> "Finisci prima il turno"; StationVisit.on -> "Esci prima dalla stazione"; Workshop.scripted() || Dealer.scripted() || Fuel.Stop.scripted() -> "Esci prima da qui"; GameState.wrecked -> "Aspetta di essere di nuovo in acqua"; Fuel.dry -> "Prima fai benzina: il serbatoio è vuoto"; CrewRun.riding -> "Scendi prima dalla barca del collega"; else -> "" }
    private fun may(route: String, alone: Boolean = false): Boolean { val r = RaceRoute.of(route) ?: return false; val o = obstacle(); if (o.isNotEmpty()) { Events.post(o.uppercase(), Events.WARN, "poi si corre", cooldownMs = 1500); return false }; if (!fits(r)) { no("ponti"); return false }; if (r.night && !nightNow()) { Events.post("SOLO DI NOTTE", Events.WARN, "si corre dalle 20 alle 6", cooldownMs = 1500); return false }; if (!alone && client?.ready != true) { Events.post("GARE NON DISPONIBILI", Events.WARN, if (Settings.online) "il server si sta aggiornando: puoi provare i percorsi da solo" else "entra online per correre con gli altri", cooldownMs = 1500); return false }; return true }
    private fun no(why: String) { Events.post(when (why) { "soldi" -> "NON HAI ABBASTANZA SOLDI"; "ponti" -> "LA TUA BARCA NON PASSA SOTTO I PONTI"; "piena" -> "GARA AL COMPLETO"; "partita" -> "GARA GIÀ PARTITA"; "invito" -> "GARA SU INVITO"; "occupato" -> "QUI SI STA GIÀ CORRENDO"; "finita" -> "LA GARA NON C'È PIÙ"; "in gara" -> "SEI GIÀ IN GARA"; else -> "NON SI PUÒ, ORA" }, Events.WARN, when (why) { "occupato" -> "scegli un altro percorso, o aspetta che finiscano"; "ponti" -> "per questo percorso ne serve una più bassa"; "partita" -> "puoi seguirla dall'acqua"; else -> "" }, cooldownMs = 1200) }

    private fun key(): String { val p = ctx!!.getSharedPreferences("venice", Context.MODE_PRIVATE); return p.getString("raceKey", null) ?: java.lang.String.format("%016x", java.security.SecureRandom().nextLong()).also { p.edit().putString("raceKey", it).apply() } }
    /** the boat's own top speed with what is fitted on it, km/h */ private fun top(): Int { val m = BoatGarage.activeModel(); return (Boat.TOP_SPEED * 3.6f * (if (WorkshopCatalog.loaded) WorkshopCatalog.physics(m, BoatGarage.modsOf(m.id)).topK else BoatModels.physicsOf(m).topK)).roundToInt() }
    private val wallet = object : RaceLedger.Wallet { override fun cents() = Jobs.cents; override fun take(c: Long) = Jobs.spend(c); override fun give(c: Long) = Jobs.refund(c); override fun fine(c: Long) = Jobs.fine(c / 100f) }
    private var ledger: RaceLedger? = null; private var askedAt = 0L

    private fun begin(c: Context) { ctx = c.applicationContext; val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE); p.getString("raceBest", "")!!.split(';').forEach { val q = it.split('='); if (q.size == 2) mineBest[q[0]] = q[1].toIntOrNull() ?: 0 }
        if (RaceRoute.all.isEmpty()) try { RaceRoute.all = c.assets.open("race/routes.txt").bufferedReader().use { RaceRoute.parse(it.readLines()) } } catch (e: Exception) { android.util.Log.e("Venice", "race routes", e) }
        val l = RaceLedger(p.getString("raceLedger", null), wallet) { s -> p.edit().putString("raceLedger", s).apply() }; ledger = l; client = RaceClient(key(), l) { t -> val s = solo; if (s != null && t != "leave" && !t.startsWith("rec") && !t.startsWith("me\t") && !t.startsWith("got") && !t.startsWith("ask")) s.hear(t) else net?.race(t) } }
    private fun pump() { val c = client ?: return; while (true) c.hear(inbox.poll() ?: break) }

    /** GL thread, every frame, whatever page is open. [n]: the link, null alone */
    fun tick(dt: Float, boat: Boat, n: NetSession?, c: Context) {
        if (client == null) begin(c); val cl = client ?: return; net = n; val now = System.currentTimeMillis()
        // ---- the link: who I am, on every new one; again with another boat
        val on = n?.online == true; val l = if (on) "${System.identityHashCode(n)}/${n!!.links}" else ""
        if (l != link) { link = l; linkAt = now; said = ""; duty = false; if (l.isEmpty()) { cl.lost(); lostAt = now; cl.races.keys.removeAll { !it.startsWith("solo") && it != cl.mine } } }
        // half a minute without a link: the referee has given up on us, and so do we
        if (l.isEmpty() && lostAt != 0L && now - lostAt > 34_000L) { lostAt = 0L; if (cl.race != null && solo == null && !cl.mine.startsWith("solo")) { cl.races.clear(); cl.leave(); Events.post("GARA PERSA", Events.WARN, "il collegamento non è tornato in tempo", cooldownMs = 0, life = 6000L) } }
        val who = if (on) "${Settings.playerName}|${BoatGarage.active}|${top()}" else ""
        if (on && who != said && !(cl.ready && locked)) { val first = said.isEmpty(); said = who; if (first) { val s = solo; cl.hello(Online.room, Settings.friendCode, Settings.playerName.ifBlank { "Marinaio" }, BoatGarage.active, air(BoatGarage.active), top()); if (s != null) solo = null } else n!!.race("me\t${cl.key}\t${Settings.friendCode}\t${Settings.playerName.ifBlank { "Marinaio" }}\t${BoatGarage.active}\t${air(BoatGarage.active)}\t${top()}") }
        while (true) (asks.poll() ?: break)(); pump(); elsewhere(now)
        if (cl.refused.isNotEmpty()) { no(cl.refused); cl.refused = "" }
        cl.invite?.let { if (it.race != cl.mine && !locked) { invite = it; inviteAt = now; Audio.event(Audio.EV_PARTY, 0.5f, boat.x, boat.y) }; cl.invite = null }; if (invite != null && now - inviteAt > 45_000L) invite = null
        if (join.isNotEmpty()) { if (cl.ready && obstacle().isEmpty() && join in cl.races) { val r = cl.races[join]!!; join = ""; if (may(r.routeId)) { if (r.fee > Jobs.cents) no("soldi") else cl.join(r.id) } } else if (now - joinAt > 25_000L) { join = ""; no("finita") } }
        // an officer on his shift hears of the illegal ones
        val cop = PoliceRun.on; if (on && cl.ready && cop != duty) { duty = cop; n!!.race("duty\t${if (cop) 1 else 0}") }
        if (cop) for (r in cl.races.values) if (r.running && r.route?.night == true && alerted.add(r.id)) { Events.post("GARA CLANDESTINA", Events.WARN, "${r.route!!.where}: ${r.men.size} barche. Stagli addosso per fermarle", cooldownMs = 0, life = 9000L); Audio.event(Audio.EV_RADIO, 1f, boat.x, boat.y) }

        val clock = if (solo != null) System.nanoTime() / 1e6 else Wire.now(); val r = cl.race; val me = cl.me; val route = r?.route
        val step = when { r == null || me == null -> Step.NONE; r.lobby -> Step.LOBBY; r.over || !me.racing && r.live -> if (me.racing || r.over || me.end > 0 || me.out.isNotEmpty()) (if (r.over) Step.DONE else Step.DONE) else Step.NONE; r.counting && clock < r.startAt -> Step.COUNT; else -> Step.RACE }
        val toGo = if (r != null && r.live) ((r.startAt - clock) / 1000.0).toFloat() else 0f
        // a job begun, a door gone through: out of the lobby
        if (step == Step.LOBBY && obstacle().isNotEmpty()) { cl.leave(); Events.post("SEI USCITO DALLA GARA", Events.INFO, obstacle().replaceFirstChar { it.lowercase() }, cooldownMs = 0) }
        // ---- the water the races have
        val live = cl.races.values.filter { it.live }.mapNotNull { it.route }.distinct(); if (live != RaceWater.courses) RaceWater.courses = live
        // ---- the grid
        ahead = if (step == Step.COUNT && route != null && toGo in GRID_S..GRID_S + 14f) ahead ?: floatArrayOf(route.start[0], route.start[1]) else null
        if (step == Step.COUNT && route != null && toGo < GRID_S && me!!.slot >= 0) { val g = route.grid[min(me.slot, route.grid.size - 1)]
            if (onGrid != r.id) { onGrid = r.id; before = floatArrayOf(boat.x, boat.y, boat.heading); moved = floatArrayOf(g[0], g[1], g[2]); fadeT = 0f; beep = 99; GameState.clearWaypoint(); invite = null; alerted.add(r.id) }
            held = toGo > FREE_S; if (held && moved == null) { boat.x += (g[0] - boat.x) * min(1f, dt * 3f); boat.y += (g[1] - boat.y) * min(1f, dt * 3f); boat.heading = g[2]; boat.surge = 0f; boat.sway = 0f; boat.yawRate = 0f }
            val s = ceil(toGo).toInt(); if (s in 1..3 && s != beep) { beep = s; Audio.event(Audio.EV_BEEP, 1f, boat.x, boat.y) } } else held = false
        if (step == Step.RACE && wasStep == Step.COUNT) { goAt = now; Audio.event(Audio.EV_HORN, 1f, boat.x, boat.y); if (onGrid != r!!.id && route != null) { onGrid = r.id; before = floatArrayOf(boat.x, boat.y, boat.heading); cl.say("back") } }
        cl.placeAt?.let { moved = it; fadeT = 0f; cl.placeAt = null; stuck = 0f }
        fadeT += dt; black = if (fadeT < 0.8f) 1f - (fadeT / 0.8f).coerceIn(0f, 1f) else 0f
        // ---- on the way
        solo?.let { if (moved == null) it.step(boat.x, boat.y) }
        while (cl.passed.isNotEmpty()) { val q = cl.passed.removeFirst(); passedAt = now; passedMs = q[1]; if (q[0] < (route?.total ?: 0)) Audio.event(Audio.EV_UI, 0.9f, boat.x, boat.y) }
        if (cl.missed > 0) { cl.missed = 0; missedAt = now; Audio.event(Audio.EV_FUEL_ALARM, 0.7f, boat.x, boat.y) }
        while (cl.news.isNotEmpty()) { val (s, w) = cl.news.removeFirst(); val m = r?.men?.firstOrNull { it.slot == s } ?: continue; val mine = m.tag == me?.tag; val nm = m.name.uppercase()
            when (w) { "falsa partenza" -> Events.post(if (mine) "FALSA PARTENZA" else "$nm: FALSA PARTENZA", if (mine) Events.BAD else Events.INFO, "5 secondi di penalità", cooldownMs = 0); "ripresa" -> if (mine) Events.post("RIPARTI DALLA PORTA", Events.WARN, "5 secondi di penalità", cooldownMs = 0); "preso" -> Events.post(if (mine) "PRESO!" else "$nm È STATO PRESO", if (mine) Events.BAD else Events.WARN, if (mine) "multa e niente premio" else "gli altri continuano", cooldownMs = 0, life = 6000L); else -> if (!mine) Events.post("$nm FUORI GARA", Events.INFO, w, cooldownMs = 0) } }
        stuck = if (step == Step.RACE && abs(boat.surge) < 0.9f) stuck + dt else 0f
        // ---- it's over
        while (cl.results.isNotEmpty()) { val q = cl.results.removeFirst()
            if ('-' in q.race) { Events.post("CORSARO FERMATO", Events.GOOD, "la tua parte della multa: ${Jobs.money(q.prize)}", cooldownMs = 0, life = 6000L); continue }
            if (q.void) { Events.post("GARA ANNULLATA", Events.WARN, "ti abbiamo ridato la quota", cooldownMs = 0, life = 6000L); continue }
            val z = cl.races[q.race] ?: r; result = q; ended = z; overAt = now; gain = q.prize - q.fine; record = false; val id = z?.routeId
            if (id != null && q.ms > 0) { val b = best(id); if (b == 0 || q.ms < b) { record = true; synchronized(mineBest) { mineBest[id] = q.ms }; ctx!!.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putString("raceBest", synchronized(mineBest) { mineBest.entries.joinToString(";") { "${it.key}=${it.value}" } }).apply() }; recAsked.remove(id) }
            if (q.place > 0) Audio.event(if (q.place <= 3) Audio.EV_PARTY else Audio.EV_HORN, 1f, boat.x, boat.y) }
        if (step == Step.DONE && result != null && ended?.id == r?.id) ended = r          // (the last ones come home while the first look at the podium)
        if (solo?.over == true) solo = null
        if (board !== cl.best) board = HashMap(cl.best)
        // ---- what is shown
        val order = if (r == null) emptyList() else cl.order(r); val at = if (me == null) 0 else order.indexOf(me) + 1; val go = r != null && r.live && me != null
        fun near(i: Int, sign: Float): Pair<String, Float>? { val o = order.getOrNull(i) ?: return null; if (o.out.isNotEmpty()) return null; val g = if (sign > 0) cl.gap(o, me!!) else cl.gap(me!!, o); return o.name to g }
        val left = route?.takeIf { me != null && me.racing && r!!.live && me.done < it.total }
        view = View(step, r, me, order, at, if (route != null && me != null) min(route.laps, me.done / (if (route.loop) route.gates.size else 9999) + 1) else 0, toGo, if (go) max(0f, -toGo) + me!!.pen / 1000f else (me?.end ?: 0) / 1000f, if (go && at > 1) near(at - 2, 1f) else null, if (go && at > 0) near(at, -1f) else null,
            left?.gate(me!!.done), if (left != null && me!!.done + 1 < left.total) left.gate(me.done + 1) else null, solo != null || r?.id?.startsWith("solo") == true, cl.races.values.filter { !it.id.startsWith("solo") }.toList(), cl.ready, on && now - linkAt > 4000L)
        wasStep = step
    }
    /** a race of mine is in a room I am no longer in: what became of it is asked there, now and then */
    private fun elsewhere(now: Long) {
        val l = ledger ?: return; if (now - askedAt < 20_000L) return; askedAt = now; val o = l.pending.firstOrNull { (it.room != Online.room || client?.ready != true) && it.id != client?.mine } ?: return; if (o.room.isEmpty()) return; val k = key()
        com.blazebaal.venice.online.Lobby.raceOf(o.room, o.id, k) { a -> if (a != null) hear(a) }
    }

    // ---- who one can touch
    /** the player in [seat] of the room is as solid as he looks: both of us in the same race, or neither in one */
    fun solid(seat: Int): Boolean { val v = view; val r = v.race; val inRace = v.step == Step.RACE || v.step == Step.COUNT && v.toGo < GRID_S; val his = v.list.firstOrNull { q -> q.live && q.men.any { it.seat == seat && it.racing } }; if (!inRace) return his == null || !(his.running || his.startAt - Wire.now() < GRID_S * 1000.0); if (r == null || his?.id != r.id) return false; return v.step == Step.RACE && v.toGo < -2.5f }
    /** he is in a race: which (for his name's colour), null he isn't */ fun raceOfSeat(seat: Int): RaceInfo? = view.list.firstOrNull { q -> q.live && q.men.any { it.seat == seat && it.racing } }
    /** the boat he drives, as the referee has it; "" not known */ fun boatOf(seat: Int): String = view.list.firstNotNullOfOrNull { q -> q.men.firstOrNull { it.seat == seat }?.boat } ?: ""
}
