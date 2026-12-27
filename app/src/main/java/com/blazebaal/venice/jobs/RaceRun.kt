// A race as the game plays it: ties the room's referee (core/RaceClient, tools/play/race.js), or the phone's own (SoloReferee), to the boat, the wallet, the sounds, the camera and
// the pages. A normal race is run in a place of its own ([place]): a room with only its racers, or none at all when one races alone or against the computer's boats; the boat is taken
// there and brought back where it was. The illegal ones stay in the lagoon one is in. Asked for from the pages and the HUD (any thread) with ask {}, run on the GL thread by tick().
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
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.Screen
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
    /** away at a race, on the grid or racing: no jobs, no doors, no teleport */ val locked get() = place != null || view.step == Step.COUNT && onGrid.isNotEmpty() || view.step == Step.RACE
    val racing get() = view.step == Step.RACE
    /** a stretch without moving, for the HUD's button */ @Volatile var stuck = 0f; private set
    /** a gate was left out: until when it is said */ @Volatile var missedAt = 0L; private set; @Volatile var passedAt = 0L; private set; @Volatile var passedMs = 0; private set; @Volatile var goAt = 0L; private set
    /** the boat is to be put here (GL thread takes it): x, y, heading */ @Volatile var moved: FloatArray? = null

    // ---- where one is, and what the picture shows
    /** null: in the lagoon one plays in, whatever that is. A room's name: in a race's own. "": at a race with no room, nobody else about */ @Volatile var place: String? = null; private set
    val apart get() = place != null; /** the room the link is to */ private val roomNow get() = place ?: (if (Settings.online) Online.room else "")
    /** my boat isn't there: nobody sees it, nor do I (in the lobby, on the results, watching) */ @Volatile var unseen = false; private set
    enum class Film { NONE, LOBBY, PREVIEW, LINE, HOME, PAGE, WATCH }
    @Volatile var film = Film.NONE; private set
    /** the film's picture this frame (core/RaceShow), null: the game's own */ @Volatile var shot: FloatArray? = null; private set
    /** 1: the whole picture is the sky's light, while the city behind it is loaded */ @Volatile var veil = 0f; private set
    /** the renderer: the city round the camera is there */ @Volatile var cityReady = false
    /** the course whose gates are out besides the ones being raced: looked over, waited at, watched */ @Volatile var showing: RaceRoute? = null; private set
    /** what is written under the film */ @Volatile var words = ""; private set
    /** the computer's boats: number, and what the room would say of another player's */ @Volatile var rivals: List<Pair<Int, FloatArray>> = emptyList(); private set; fun nameOf(seat: Int) = if (seat >= RaceRival.SEAT) solo?.rivals?.getOrNull(seat - RaceRival.SEAT)?.name else null
    /** waiting for full throttle: how many have given it, of how many; null it isn't the moment */ @Volatile var gas: Pair<Int, Int>? = null; private set; @Volatile var myGas = false; private set
    /** what the engine gives just after the start, 0..1: less for whoever had no throttle on */ @Volatile var launch = 1f; private set
    /** the boat runs out by itself (home, or out of the race) */ @Volatile var ashore = false; private set
    /** the open races, as the server has them; when they were asked for; whether it answered */ class Open(val room: String, val id: String, val routeId: String, val fee: Long, val private: Boolean, val state: Int, val n: Int, val host: String, val names: List<String>, val watching: Int) { val route get() = RaceRoute.of(routeId); val lobby get() = state == RaceInfo.LOBBY }
    @Volatile var open: List<Open> = emptyList(); private set; @Volatile var openAt = 0L; private set; private var openAsk = 0L; @Volatile var serverUp = 0; private set      // 0 not known, 1 it has the race rooms, -1 not (yet)
    /** watching: whom, how */ @Volatile var watching = false; private set; @Volatile var whom = 0; @Volatile var way = RaceEye.Way.BEHIND; @Volatile var watched = ""; private set
    /** at a great event: the television's picture instead of mine */ @Volatile var tv = false
    /** the helicopters that film (core/Heli.follow's state each) */ @Volatile var helis: List<FloatArray> = emptyList(); private set
    /** on the way there or back, or waiting for the room to answer */ val going get() = trip != null || todo != null

    private class Trip(val fast: Boolean, val least: Float, val go: () -> Unit, val there: () -> Boolean, val after: () -> Unit) { var phase = 0; var t = 0f; var frames = 0 }
    private var trip: Trip? = null; private var skyH = 0f; private var todo: ((RaceClient) -> Unit)? = null; private var todoAt = 0L; private var filmT = 0f; private var legs: List<RaceShow.Leg> = emptyList(); private var leg = 0; private var legT = 0f; private var skipped = false; private var homeOf = ""; private var lostT = 0f; private var soloT = 0.0; private var gasAsked = ""; private var goT = 9f; private var hourWas = Float.NaN; private var hourOn = false; private val eye = RaceEye(); private val flown = ArrayList<RaceHeli>(); private var tvK = 0f; private var mist = 0f
    private val sh = FloatArray(8); private val sky = FloatArray(8); private val out0 = FloatArray(8); private val out1 = FloatArray(8)
    /** taken somewhere else: the eyes go up to the sky, [go] is done while only the sky is seen, and they come down again once [there] says that what is below is ready. [fast]: a page covers the picture already */
    private fun travel(fast: Boolean, least: Float = 0.35f, there: () -> Boolean = { cityReady }, after: () -> Unit = {}, go: () -> Unit) { val old = trip; if (old != null && old.phase == 0) old.go(); trip = Trip(fast || old != null && old.phase < 2, least, go, there, after) }
    private fun close() { if (Controls.screen == Screen.RACE) Controls.screen = Screen.NONE }
    private fun page() { if (Controls.screen == Screen.NONE) Controls.screen = Screen.RACE }
    private fun put(p: FloatArray) { moved = floatArrayOf(p[0], p[1], p[2]) }
    private fun hour(r: RaceRoute?) { if (r != null && !r.hour.isNaN()) { if (!hourOn) { hourWas = GameState.hourOverride; hourOn = true }; GameState.hourOverride = r.hour } else if (hourOn) { hourOn = false; GameState.hourOverride = hourWas } }

    /** to a race's own place: [room] "" for none. [then]: what is said to its referee once he answers */
    private fun enter(room: String, r: RaceRoute?, then: ((RaceClient) -> Unit)?) { GameState.clearWaypoint(); invite = null; result = null; ended = null; watching = false; lostT = 0f
        travel(Controls.screen == Screen.RACE, there = { cityReady && todo == null }) { client?.leave(); solo = null; rivals = emptyList(); if (before == null) before = floatArrayOf(GameState.x, GameState.y, GameState.heading); place = room; unseen = true; film = Film.LOBBY; filmT = 0f; todo = then; todoAt = System.currentTimeMillis(); r?.let { stage(it) } } }
    /** the course in front of which one waits */
    private fun stage(r: RaceRoute) { showing = r; hour(r); put(r.grid[0]) }
    /** back to the lagoon, where one was, as one was */
    private fun goHome(say: (() -> Unit)? = null) { if (!apart && before == null) { say?.invoke(); return }
        travel(Controls.screen == Screen.RACE || film == Film.PAGE, after = { close(); say?.invoke() }) { leaveAll(); place = null; before?.let { moved = it }; before = null } }
    private fun leaveAll() { todo = null; client?.leave(); solo = null; rivals = emptyList(); client?.races?.keys?.removeAll { it.startsWith("solo") }; client?.results?.removeAll { it.race.startsWith("solo") }; result = null; ended = null; unseen = false; watching = false; film = Film.NONE; showing = null; hour(null); held = false; ashore = false; onGrid = ""; tv = false; join = "" }


    private val inbox = java.util.concurrent.ConcurrentLinkedQueue<String>(); private val asks = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()
    private var client: RaceClient? = null; private var solo: SoloReferee? = null; private var ctx: Context? = null; private var link = ""; private var lostAt = 0L; private var linkAt = 0L; private var net: NetSession? = null; private var said = ""; private var duty = false; private var onGrid = ""; private var beep = 99; private var wasStep = Step.NONE; private var join = ""; private var joinAt = 0L; private var alerted = HashSet<String>(); @Volatile var overAt = 0L; private set; private var recAsked = HashMap<String, Long>(); private var before: FloatArray? = null
    /** GL thread or the pages' */ fun ask(f: () -> Unit) { asks.add(f) }
    /** the network's thread */ fun hear(t: String) { inbox.add(t) }

    // ---- what the pages ask
    private fun name() = Settings.playerName.ifBlank { "Marinaio" }
    private fun newRoom(): String { val a = "abcdefghjkmnpqrstuvwxyz23456789"; val r = java.security.SecureRandom(); return "g-" + String(CharArray(8) { a[r.nextInt(a.length)] }) }
    fun create(route: String, paid: Boolean, private: Boolean) = ask { val r = RaceRoute.of(route); if (r != null && may(route)) { if (r.night) client?.create(route, paid, private) else if (r.quota > Jobs.cents && paid) no("soldi") else if (serverUp < 0) no("server") else enter(newRoom(), r) { it.create(route, paid, private) } } }
    /** an illegal one, in this lagoon */ fun join(id: String) = ask { client?.races?.get(id)?.let { r -> if (may(r.routeId)) { if (r.fee > Jobs.cents) no("soldi") else client?.join(id) } } }
    fun join(o: Open) = ask { if (may(o.routeId)) { if (o.fee > Jobs.cents) no("soldi") else enter(o.room, o.route) { it.join(o.id) } } }
    fun watch(o: Open) = ask { val b = obstacle(); if (b.isNotEmpty()) Events.post(b.uppercase(), Events.WARN, "poi si guarda", cooldownMs = 1500) else { enter(o.room, o.route) { it.watch() }; watching = true; whom = 0; way = RaceEye.Way.BEHIND } }
    /** into whatever is open and can be paid; else one of one's own, on a course that is right for this boat */
    fun quick() = ask { val b = obstacle(); if (b.isNotEmpty()) { Events.post(b.uppercase(), Events.WARN, "poi si corre", cooldownMs = 1500); return@ask }; if (serverUp < 0) { no("server"); return@ask }
        com.blazebaal.venice.online.Lobby.races(Settings.friendCode) { l -> ask { heard(l); if (l == null) { no("server"); return@ask }
            val q = open.filter { o -> o.lobby && !o.private && o.n < (o.route?.seats ?: 0) && o.fee <= Jobs.cents && fits(o.route) }.sortedWith(compareByDescending<Open> { it.n }.thenBy { it.route?.hard ?: 9 }).firstOrNull()
            if (q != null) enter(q.room, q.route) { it.join(q.id) } else RaceRoute.all.filter { !it.night && it.champ == 0 && it.hard <= 3 && fits(it) && it.length < 7000f }.randomOrNull()?.let { r -> enter(newRoom(), r) { it.create(r.id, false, false) } } } } }
    /** the list of the open ones, asked for while its page is looked at */
    fun look() { val t = System.currentTimeMillis(); if (t - openAsk < 4000L) return; openAsk = t; com.blazebaal.venice.online.Lobby.races(Settings.friendCode) { l -> ask { heard(l) } } }
    private fun heard(l: List<Open>?) { serverUp = if (l == null) -1 else 1; if (l != null) { open = l.filter { it.route != null }; openAt = System.currentTimeMillis() } }
    fun ready(on: Boolean) = ask { client?.ready(on) }
    /** the host picks another course */ fun change(route: String, paid: Boolean) = ask { val r = RaceRoute.of(route); if (r != null) { if (!fits(r)) no("ponti") else if (paid && r.quota > Jobs.cents) no("soldi") else client?.route(route, paid) } }
    /** out of the lobby, out of the race, off the results: back to the lagoon */
    fun leave() = ask { join = ""; if (apart) goHome() else { result = null; ended = null; client?.leave(); if (before != null) goHome() } }
    /** once more with the same ones */
    fun again() = ask { val r = ended ?: client?.race; result = null; ended = null; if (place == "") { val q = RaceRoute.of(r?.routeId ?: ""); val n = solo?.rivals?.size ?: soloN; if (q != null) start(q, n) } else if (r != null) { client?.say?.invoke("again\t${r.id}") } }
    /** the results have been seen */ fun closeResult() = leave()
    fun invite(code: String) = ask { client?.say?.invoke("invite\t$code") }
    fun back() = ask { if (view.step == Step.RACE || view.step == Step.COUNT) (if (solo != null) solo!!.hear("back") else client?.say?.invoke("back")); stuck = 0f }
    fun records(route: String) = ask { val t = System.currentTimeMillis(); if (t - (recAsked[route] ?: 0L) > 20_000L) { recAsked[route] = t; com.blazebaal.venice.online.Lobby.records(route) { l -> ask { if (l != null) board = HashMap(board).also { it[route] = l } } } } }
    private var soloN = 0
    /** without a room: against the clock ([n] 0) or against the computer's boats. Needs no link; what it pays is half of a free race's */
    fun practice(route: String, n: Int = 0) = ask { val r = RaceRoute.of(route); if (r != null && may(route, true)) { soloN = min(n, r.seats - 1); start(r, soloN) } }
    private fun start(r: RaceRoute, n: Int) { result = null; ended = null; watching = false; GameState.clearWaypoint(); invite = null
        travel(Controls.screen == Screen.RACE, after = { close(); solo?.begin() }) { client?.leave(); client?.races?.clear(); inbox.clear(); if (before == null) before = floatArrayOf(GameState.x, GameState.y, GameState.heading); place = ""; stage(r); unseen = false; soloT = 0.0; skipped = false
            val boats = BoatModels.ALL.filter { com.blazebaal.venice.render.RaceScene.known(it.id) && air(it.id) <= r.air }.map { it.id to (Boat.TOP_SPEED * 3.6f * BoatModels.physicsOf(it).topK).roundToInt() }
            val s = SoloReferee(r, key(), name(), BoatGarage.active, top(), RaceRival.of(r, n, top(), boats, (System.nanoTime() ushr 12).toInt() and 0xffff), { soloT }) { inbox.add(it) }; solo = s; put(r.grid[s.slot]); onGrid = s.id; film = Film.LINE; filmT = 0f } }
    /** off the results or out of the lobby; there is somewhere to go back to */ fun home() = leave(); val hasHome get() = before != null
    /** the course seen from the air, before deciding: from its page and back to it */
    fun preview(route: String) = ask { val r = RaceRoute.of(route) ?: return@ask; if (locked && !apart || trip != null) return@ask; val o = obstacle(); if (o.isNotEmpty() && !apart) { Events.post(o.uppercase(), Events.WARN, "poi si guarda il percorso", cooldownMs = 1500); return@ask }
        legs = RaceShow.legs(r); leg = 0; legT = 0f; travel(true, after = { close() }) { film = Film.PREVIEW; showing = r; hour(r); words = legs[0].words } }
    fun endPreview() = ask { if (film == Film.PREVIEW && trip == null) { val c = client?.race; travel(false, 0.1f, { true }, { page() }) { film = if (apart) Film.LOBBY else Film.NONE; words = ""; showing = if (apart) c?.route ?: showing else null; hour(if (apart) showing else null) } } }
    /** the picture is a film's: no lever, no map over it */ val filming get() = film == Film.PREVIEW || film == Film.HOME || film == Film.WATCH || film == Film.PAGE || film == Film.LOBBY || film == Film.LINE && (shot?.get(7) ?: 0f) > 0.35f || trip.let { it != null && (it.phase == 1 || veil > 0.6f) }
    /** the film can be skipped; the others may still be looking at it */ val skippable get() = trip == null && veil < 0.5f && (film == Film.PREVIEW || film == Film.LINE && !skipped && filmT in 0.4f..RaceShow.LINE_S - 2f || film == Film.HOME && filmT > 0.8f)
    fun skip() = ask { when (film) { Film.PREVIEW -> endPreview(); Film.LINE -> { skipped = true; solo?.skip() }; Film.HOME -> filmT = max(filmT, RaceShow.HOME_S); else -> {} } }

    fun accept() { val v = invite ?: return; invite = null; ask { if (JobBook.active != null || GameState.taxiOn) GameState.jobRequest = "-"; if (StationVisit.on) StationVisit.tapExit = true
        if (v.room.startsWith("g-")) { if (!fits(RaceRoute.of(v.routeId))) no("ponti") else if (v.fee > Jobs.cents) no("soldi") else { pendingRoom = v; joinAt = System.currentTimeMillis() } } else { if (v.room.isNotEmpty() && v.room != Online.room) Online.room = v.room; join = v.race; joinAt = System.currentTimeMillis() } } }
    private var pendingRoom: RaceInvite? = null
    fun decline() { invite = null }

    /** Venice's hour is one of the illegal ones' */ fun nightNow(): Boolean { val h = if (!GameState.hourOverride.isNaN()) GameState.hourOverride else Traffic.hourOf(Wire.now().toLong().let { if (it < 1_000_000_000_000L) System.currentTimeMillis() else it }); return h >= 20f || h < 6f }
    fun air(id: String) = when (id) { "keylargo" -> 2.9f; "selemar" -> 2.05f; "asmarine" -> 2.0f; else -> 1.7f }
    fun fits(r: RaceRoute?) = r != null && r.air >= air(BoatGarage.active)
    /** what stands in the way of a race now, "" nothing */
    fun obstacle(): String = when { GameState.taxiOn || JobBook.active != null -> "Finisci prima il turno"; StationVisit.on -> "Esci prima dalla stazione"; Workshop.scripted() || Dealer.scripted() || Fuel.Stop.scripted() -> "Esci prima da qui"; GameState.wrecked -> "Aspetta di essere di nuovo in acqua"; Fuel.dry -> "Prima fai benzina: il serbatoio è vuoto"; CrewRun.riding -> "Scendi prima dalla barca del collega"; else -> "" }
    private fun may(route: String, alone: Boolean = false): Boolean { val r = RaceRoute.of(route) ?: return false; val o = obstacle(); if (o.isNotEmpty()) { Events.post(o.uppercase(), Events.WARN, "poi si corre", cooldownMs = 1500); return false }; if (!fits(r)) { no("ponti"); return false }; if (r.night && !nightNow()) { Events.post("SOLO DI NOTTE", Events.WARN, "si corre dalle 20 alle 6", cooldownMs = 1500); return false }; if (!alone && r.night && client?.ready != true) { Events.post("SERVE LA LAGUNA ONLINE", Events.WARN, "le clandestine si corrono in mezzo agli altri", cooldownMs = 1500); return false }; return true }
    private fun no(why: String) { Events.post(when (why) { "soldi" -> "NON HAI ABBASTANZA SOLDI"; "ponti" -> "LA TUA BARCA NON PASSA SOTTO I PONTI"; "piena" -> "GARA AL COMPLETO"; "partita" -> "GARA GIÀ PARTITA"; "invito" -> "GARA SU INVITO"; "occupato" -> "QUI SI STA GIÀ CORRENDO"; "finita" -> "LA GARA NON C'È PIÙ"; "in gara" -> "SEI GIÀ IN GARA"; "server" -> "GARE ONLINE NON RAGGIUNGIBILI"; "aggiorna" -> "SERVE LA NUOVA VERSIONE DEL GIOCO"; else -> "NON SI PUÒ, ORA" }, Events.WARN, when (why) { "occupato" -> "scegli un altro percorso, o aspetta che finiscano"; "ponti" -> "per questo percorso ne serve una più bassa"; "partita" -> "puoi guardarla"; "server" -> "intanto puoi correre contro il computer"; else -> "" }, cooldownMs = 1200) }

    private fun key(): String { val p = ctx!!.getSharedPreferences("venice", Context.MODE_PRIVATE); return p.getString("raceKey", null) ?: java.lang.String.format("%016x", java.security.SecureRandom().nextLong()).also { p.edit().putString("raceKey", it).apply() } }
    /** the boat's own top speed with what is fitted on it, km/h */ private fun top(): Int { val m = BoatGarage.activeModel(); return (Boat.TOP_SPEED * 3.6f * (if (WorkshopCatalog.loaded) WorkshopCatalog.physics(m, BoatGarage.modsOf(m.id)).topK else BoatModels.physicsOf(m).topK)).roundToInt() }
    private val wallet = object : RaceLedger.Wallet { override fun cents() = Jobs.cents; override fun take(c: Long) = Jobs.spend(c); override fun give(c: Long) = Jobs.refund(c); override fun fine(c: Long) = Jobs.fine(c / 100f) }
    private var ledger: RaceLedger? = null; private var askedAt = 0L

    private fun begin(c: Context) { ctx = c.applicationContext; val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE); p.getString("raceBest", "")!!.split(';').forEach { val q = it.split('='); if (q.size == 2) mineBest[q[0]] = q[1].toIntOrNull() ?: 0 }
        if (RaceRoute.all.isEmpty()) try { RaceRoute.all = c.assets.open("race/routes.txt").bufferedReader().use { RaceRoute.parse(it.readLines()) } } catch (e: Exception) { android.util.Log.e("Venice", "race routes", e) }
        val l = RaceLedger(p.getString("raceLedger", null), wallet) { s -> p.edit().putString("raceLedger", s).apply() }; ledger = l; client = RaceClient(key(), l) { t -> val s = solo; if (s != null && t != "leave" && !t.startsWith("rec") && !t.startsWith("me\t") && !t.startsWith("got") && !t.startsWith("ask")) s.hear(t) else net?.race(t) } }
    private fun pump() { val c = client ?: return; while (true) c.hear(inbox.poll() ?: break) }

    /** the camera of the last frame, x y z and which way it looks (the renderer's); the others' boats as they are drawn */ val eyeNow = FloatArray(4); @Volatile var remotes: List<Pair<Int, FloatArray>> = emptyList()
    /** GL thread, every frame, whatever page is open. [n]: the link, null alone */
    fun tick(dt: Float, boat: Boat, n: NetSession?, c: Context) {
        if (client == null) begin(c); val cl = client ?: return; net = n; val now = System.currentTimeMillis(); if (solo != null && trip.let { it == null || it.phase == 2 }) soloT += dt * 1000.0
        // ---- the link: who I am, on every new one; again with another boat
        val on = n?.online == true; val l = if (on) "${System.identityHashCode(n)}/${n!!.links}" else ""
        if (l != link) { link = l; linkAt = now; said = ""; duty = false; if (l.isEmpty()) { cl.lost(); lostAt = now; cl.races.keys.removeAll { !it.startsWith("solo") && it != cl.mine } } }
        // half a minute without a link: the referee has given up on us, and so do we
        if (l.isEmpty() && lostAt != 0L && now - lostAt > 34_000L) { lostAt = 0L; if (solo == null && (cl.race != null || place?.isNotEmpty() == true) && todo == null) { val had = cl.race != null; cl.races.clear(); cl.leave(); goHome { Events.post(if (had) "GARA PERSA" else "COLLEGAMENTO PERSO", Events.WARN, "la linea non è tornata in tempo", cooldownMs = 0, life = 6000L) } } }
        val who = if (on) "${Settings.playerName}|${BoatGarage.active}|${top()}" else ""
        if (on && who != said && !(cl.ready && (view.step == Step.COUNT || view.step == Step.RACE))) { val first = said.isEmpty(); said = who; if (first) cl.hello(roomNow, Settings.friendCode, name(), BoatGarage.active, air(BoatGarage.active), top()); else n!!.race("me\t${cl.key}\t${Settings.friendCode}\t${name()}\t${BoatGarage.active}\t${air(BoatGarage.active)}\t${top()}\t2") }
        while (true) (asks.poll() ?: break)(); pump(); elsewhere(now)
        pendingRoom?.let { v -> if (now - joinAt > 25_000L) { pendingRoom = null; no("finita") } else if (obstacle().isEmpty() && trip == null) { pendingRoom = null; enter(v.room, RaceRoute.of(v.routeId)) { it.join(v.race) } } }
        // in the race's own room, once its referee has said hello: what one came for
        todo?.let { f -> if (trip?.phase != 0 && place != null) { if (cl.ready && on) { todo = null; f(cl) } else if (cl.old && on || now - todoAt > 15_000L) { todo = null; serverUp = -1; goHome { no("server") } } } }
        if (cl.refused.isNotEmpty()) { val w = cl.refused; cl.refused = ""; val q = lastRoute; if (w == "finita" && film == Film.LOBBY && apart && cl.race == null && q != null && again) { again = false; cl.create(q.first, q.second, q.third) } else { no(w); if (w == "finita" && film == Film.PAGE && q != null) cl.create(q.first, q.second, q.third); if (place?.startsWith("g-") == true && cl.race == null && !watching && film != Film.PAGE) goHome() } }
        cl.invite?.let { if (it.race != cl.mine && !locked) { invite = it; inviteAt = now; Audio.event(Audio.EV_PARTY, 0.5f, boat.x, boat.y) }; cl.invite = null }; if (invite != null && now - inviteAt > 45_000L) invite = null
        if (join.isNotEmpty()) { if (cl.ready && obstacle().isEmpty() && join in cl.races) { val r = cl.races[join]!!; join = ""; if (may(r.routeId)) { if (r.fee > Jobs.cents) no("soldi") else cl.join(r.id) } } else if (now - joinAt > 25_000L) { join = ""; no("finita") } }
        // an officer on his shift hears of the illegal ones
        val cop = PoliceRun.on; if (on && cl.ready && cop != duty) { duty = cop; n!!.race("duty\t${if (cop) 1 else 0}") }
        if (cop) for (r in cl.races.values) if (r.running && r.route?.night == true && alerted.add(r.id)) { Events.post("GARA CLANDESTINA", Events.WARN, "${r.route!!.where}: ${r.men.size} barche. Stagli addosso per fermarle", cooldownMs = 0, life = 9000L); Audio.event(Audio.EV_RADIO, 1f, boat.x, boat.y) }

        val clock = if (solo != null) soloT else Wire.now(); val r = cl.race; val me = cl.me; val route = r?.route
        val step = when { r == null || me == null -> Step.NONE; r.lobby -> Step.LOBBY; r.over || !me.racing && r.live -> if (me.racing || r.over || me.end > 0 || me.out.isNotEmpty()) Step.DONE else Step.NONE; r.counting && (r.startAt == 0.0 || clock < r.startAt) -> Step.COUNT; else -> Step.RACE }
        val toGo = if (r != null && r.live) (if (r.startAt == 0.0) 99f else ((r.startAt - clock) / 1000.0).toFloat()) else 0f
        if (r != null && route != null) { lastRoute = Triple(route.id, r.fee > 0, r.private); again = true }
        // a job begun, a door gone through: out of the lobby
        if (step == Step.LOBBY && !apart && obstacle().isNotEmpty()) { cl.leave(); Events.post("SEI USCITO DALLA GARA", Events.INFO, obstacle().replaceFirstChar { it.lowercase() }, cooldownMs = 0) }
        if (step == Step.LOBBY && (film == Film.PAGE || result != null)) { result?.let { q -> if (q.prize > 0) Events.post("HAI VINTO ${Jobs.money(q.prize)}", Events.GOOD, "${q.place}° posto", cooldownMs = 0, life = 6000L) }; result = null; ended = null; if (film == Film.PAGE) { film = Film.LOBBY; filmT = 0f; mist = 1f; route?.let { stage(it) } } }
        // the host has chosen another course: there we go
        if (step == Step.LOBBY && apart && route != null && route !== showing && trip == null) travel(true) { stage(route); film = Film.LOBBY }
        // nothing is left here (the lobby closed, the race was called off)
        lostT = if (place?.isNotEmpty() == true && trip == null && todo == null && on && cl.ready && !watching && r == null && result == null && !cl.waiting) lostT + dt else 0f; if (lostT > 5f) { lostT = 0f; goHome { no("finita") } }
        // ---- the water the races have
        val live = cl.races.values.filter { it.live }.mapNotNull { it.route }.distinct(); if (live != RaceWater.courses) RaceWater.courses = live
        // ---- on the line
        if (step == Step.COUNT && route != null && solo == null && me!!.slot >= 0 && onGrid != r!!.id) { onGrid = r.id; skipped = false; myGas = false; beep = 99; invite = null; alerted.add(r.id); val g = route.grid[min(me.slot, route.grid.size - 1)]
            travel(Controls.screen == Screen.RACE, after = { close() }) { if (before == null) before = floatArrayOf(boat.x, boat.y, boat.heading); GameState.clearWaypoint(); unseen = false; put(g); film = Film.LINE; filmT = 0f; if (apart) { showing = route; hour(route) } } }
        val there = trip?.phase != 0; if (step == Step.COUNT && r!!.id != gasAsked) { gasAsked = r.id; myGas = false; beep = 99; skipped = false }
        held = (step == Step.COUNT && onGrid == r!!.id && there && film == Film.LINE) || unseen || film == Film.PAGE
        if (held && moved == null) { val g = if (step == Step.COUNT && me!!.slot >= 0 && !unseen) route!!.grid[min(me.slot, route.grid.size - 1)] else null; if (g != null) { boat.x += (g[0] - boat.x) * min(1f, dt * 3f); boat.y += (g[1] - boat.y) * min(1f, dt * 3f); boat.heading = g[2] }; boat.surge = 0f; boat.sway = 0f; boat.yawRate = 0f }
        // full throttle, everybody; then three, two, one
        val gone = if (step == Step.COUNT && r!!.showAt > 0.0) ((clock - r.showAt) / 1000.0).toFloat() else 0f
        gas = if (step == Step.COUNT && r!!.showAt > 0.0 && gone > RaceShow.LINE_S - 0.2f && r.startAt == 0.0) { val m = r.men.filter { it.racing }; if (!myGas && Controls.throttle() > 0.9f && Controls.engineOn && gone > RaceShow.LINE_S) { myGas = true; cl.gas(); Audio.event(Audio.EV_UI, 1f, boat.x, boat.y) }; Pair(m.count { it.gas }, m.size) } else null
        if (step == Step.COUNT && toGo < 3.2f) { val s = ceil(toGo).toInt(); if (s in 1..3 && s != beep) { beep = s; Audio.event(Audio.EV_BEEP, 1f, boat.x, boat.y) } }
        if (step == Step.RACE && wasStep == Step.COUNT) { goAt = now; goT = 0f; ready2 = Controls.throttle() > 0.85f; Audio.event(Audio.EV_HORN, 1f, boat.x, boat.y); film = Film.NONE }
        if (step == Step.RACE && film == Film.LINE) film = Film.NONE          // (a phone that hung on the way to the line: the race is on, no more films)
        // back on the line after it was cut, and the race is on: to the last gate
        if (step == Step.RACE && onGrid != r!!.id && route != null) { onGrid = r.id; unseen = false; film = Film.NONE; close(); if (before == null) before = floatArrayOf(boat.x, boat.y, boat.heading); cl.say("back") }
        goT += dt; launch = if (step != Step.RACE || ready2) 1f else 0.42f + 0.58f * RaceShow.smooth((goT - 0.5f) / 2.4f)
        cl.placeAt?.let { moved = it; mist = 1f; cl.placeAt = null; stuck = 0f }
        // ---- on the way
        solo?.let { if (moved == null && there) it.step(boat.x, boat.y, boat.surge); rivals = it.rivals.mapIndexed { i, q -> RaceRival.SEAT + i to q.state } }; if (solo == null && rivals.isNotEmpty()) rivals = emptyList()
        while (cl.passed.isNotEmpty()) { val q = cl.passed.removeFirst(); passedAt = now; passedMs = q[1]; if (q[0] < (route?.total ?: 0)) Audio.event(Audio.EV_UI, 0.9f, boat.x, boat.y) }
        if (cl.missed > 0) { cl.missed = 0; missedAt = now; Audio.event(Audio.EV_FUEL_ALARM, 0.7f, boat.x, boat.y) }
        while (cl.news.isNotEmpty()) { val (s, w) = cl.news.removeFirst(); val m = r?.men?.firstOrNull { it.slot == s } ?: continue; val mine = m.tag == me?.tag; val nm = m.name.uppercase()
            when (w) { "ripresa" -> if (mine) Events.post("RIPARTI DALLA PORTA", Events.WARN, "5 secondi di penalità", cooldownMs = 0); "preso" -> Events.post(if (mine) "PRESO!" else "$nm È STATO PRESO", if (mine) Events.BAD else Events.WARN, if (mine) "multa e niente premio" else "gli altri continuano", cooldownMs = 0, life = 6000L); else -> if (!mine) Events.post("$nm FUORI GARA", Events.INFO, w, cooldownMs = 0) } }
        stuck = if (step == Step.RACE && abs(boat.surge) < 0.9f && goT > 4f) stuck + dt else 0f
        // ---- it's over
        while (cl.results.isNotEmpty()) { val q = cl.results.removeFirst()
            if ('-' in q.race) { Events.post("CORSARO FERMATO", Events.GOOD, "la tua parte della multa: ${Jobs.money(q.prize)}", cooldownMs = 0, life = 6000L); continue }
            if (q.void) { Events.post("GARA ANNULLATA", Events.WARN, "ti abbiamo ridato la quota", cooldownMs = 0, life = 6000L); continue }
            if (q.race.startsWith("solo") && q.prize > 0) Jobs.refund(q.prize)
            val z = cl.races[q.race] ?: r; result = q; ended = z; overAt = now; gain = q.prize - q.fine; record = false; val id = z?.routeId
            if (id != null && q.ms > 0) { val b = best(id); if (b == 0 || q.ms < b) { record = true; synchronized(mineBest) { mineBest[id] = q.ms }; ctx!!.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putString("raceBest", synchronized(mineBest) { mineBest.entries.joinToString(";") { "${it.key}=${it.value}" } }).apply() }; recAsked.remove(id) } }
        if (step == Step.DONE && result != null && ended?.id == r?.id) ended = r          // (the last ones come home while the first look at the podium)
        // he is home, or out of it: the boat runs out, the film, then the results on a page of their own
        if (r != null && me != null && onGrid == r.id && homeOf != r.id && step == Step.DONE && film != Film.PAGE) { homeOf = r.id; ashore = true; Controls.lever = 0f; tv = false; film = if (me.end > 0) Film.HOME else Film.NONE; filmT = 0f; Audio.event(if (me.end > 0) Audio.EV_HORN else Audio.EV_FUEL_ALARM, 1f, boat.x, boat.y); if (me.end > 0) Audio.event(Audio.EV_PARTY, 1f, boat.x, boat.y) }
        filmT += dt; if (ashore && trip == null && (film == Film.HOME && filmT > RaceShow.HOME_S || film == Film.NONE && filmT > 1.9f)) travel(false, 0.25f, { true }, { page() }) { film = Film.PAGE; ashore = false; Controls.lever = 0f; boat.resetMotion(); if (apart) { unseen = true; showing?.let { put(it.grid[0]) } } }
        if (ashore) { boat.surge -= boat.surge * min(1f, dt * (if (filmT > 1.6f) 0.8f else 0.35f)) }
        if (board !== cl.best && cl.best.isNotEmpty()) { board = HashMap(board).also { it.putAll(cl.best) }; cl.best.clear() }
        // ---- whoever only watches
        var seen: FloatArray? = null
        if (watching && apart) { val q = cl.races.values.lastOrNull { !it.over } ?: cl.races.values.lastOrNull(); val rt = q?.route; if (rt != null && rt !== showing && trip == null) travel(false) { stage(rt); film = Film.WATCH }; if (film == Film.LOBBY && there) film = Film.WATCH
            val m = q?.let { z -> cl.order(z).filter { it.slot >= 0 && (it.racing || z.over) } } ?: emptyList(); if (m.isNotEmpty() && q!!.live) { whom = Math.floorMod(whom, m.size); val t = m.firstOrNull { it.seat == whoSeat } ?: m[whom]; if (whoAt != whom) { whoAt = whom; whoSeat = m[whom].seat; eye.cut() } else { whom = m.indexOf(t); whoAt = whom; whoSeat = t.seat }; val f = m[whom]; watched = f.name; seen = remotes.firstOrNull { it.first == f.seat }?.second } else watched = ""
            words = if (q == null || q.over) "La gara è finita" else if (q.lobby) "In attesa della partenza" else if (q.counting) "Sulla linea" else "" }
        // nothing to watch any more: home again
        alone = if (watching && apart && film == Film.WATCH && trip == null && todo == null && (on && cl.ready || !on)) (cl.races.values.lastOrNull().let { if (it == null) alone + dt * 3f else if (it.over) alone + dt else 0f }) else 0f; if (alone > 20f) { alone = 0f; goHome { no("finita") } }
        // ---- the helicopters of the great events
        val great = (route ?: showing)?.champ ?: 0; val film0 = film != Film.NONE && film != Film.PAGE; val target = seen ?: if (watching || unseen) (showing?.start?.let { floatArrayOf(it[0], it[1], 0f, it[2], 0f, 0f, 0f, 0f, 0f, 0f) }) else floatArrayOf(boat.x, boat.y, 0f, boat.heading, 0f, 0f, boat.surge, 0f, 0f, 0f)
        if (great > 0 && target != null && film != Film.PAGE && (apart || film0)) { val many = if (great >= 2 && !Settings.simple) 2 else 1; while (flown.size < many) flown.add(RaceHeli(flown.size)); for ((i, h) in flown.withIndex()) h.step(dt, target, i == 1); helis = flown.map { it.state } } else if (helis.isNotEmpty()) { helis = emptyList(); flown.clear() }
        picture(dt, boat, cl, r, clock, seen)
        // ---- what is shown
        val order = if (r == null) emptyList() else cl.order(r); val at = if (me == null) 0 else order.indexOf(me) + 1; val go = r != null && r.live && me != null
        fun near(i: Int, sign: Float): Pair<String, Float>? { val o = order.getOrNull(i) ?: return null; if (o.out.isNotEmpty()) return null; val g = if (sign > 0) cl.gap(o, me!!) else cl.gap(me!!, o); return o.name to g }
        val left = route?.takeIf { me != null && me.racing && r!!.live && me.done < it.total }
        view = View(step, r, me, order, at, if (route != null && me != null) min(route.laps, me.done / (if (route.loop) route.gates.size else 9999) + 1) else 0, toGo, if (go) max(0f, -toGo) + me!!.pen / 1000f else (me?.end ?: 0) / 1000f, if (go && at > 1) near(at - 2, 1f) else null, if (go && at > 0) near(at, -1f) else null,
            left?.gate(me!!.done), if (left != null && me!!.done + 1 < left.total) left.gate(me.done + 1) else null, solo != null || r?.id?.startsWith("solo") == true, cl.races.values.filter { !it.id.startsWith("solo") }.toList(), cl.ready, on && now - linkAt > 4000L)
        wasStep = step
    }
    private var ready2 = true; private var lastRoute: Triple<String, Boolean, Boolean>? = null; private var again = false; private var whoAt = -1; private var whoSeat = -1; private var legWait = 0f; private var legFrames = 9; private val from = FloatArray(4); private var cutK = 1f
    /** the camera, when it isn't the game's own */
    /** the filmed run's own look at something (x y z, tx ty tz, fov, 1) */ @Volatile var testEye: FloatArray? = null
    private var alone = 0f
    private fun picture(dt: Float, boat: Boat, cl: RaceClient, r: RaceInfo?, clock: Double, seen: FloatArray?) {
        var a: FloatArray? = null; var v = 0f; val s = showing; cutK = if (film == Film.LINE && skipped) max(0f, cutK - dt / 0.7f) else 1f; tvK = (tvK + (if (tv && view.step == Step.RACE && helis.isNotEmpty()) dt else -dt) / 0.6f).coerceIn(0f, 1f)
        when (film) {
            Film.LOBBY -> if (s != null) a = RaceShow.lobby(s, filmT, sh)
            Film.PREVIEW -> if (s != null && legs.isNotEmpty()) { val l = legs[leg]; a = RaceShow.leg(s, l, legT, sh); words = l.words; val still = trip.let { it != null && it.phase < 2 }
                if (legFrames < 6 || legWait > 0f && !cityReady) { legFrames++; legWait -= dt; v = if (leg == 0) 0f else 1f } else if (!still) { legT += dt; if (leg > 0) v = 1f - RaceShow.smooth(legT / 0.5f); if (leg < legs.size - 1) { v = max(v, RaceShow.smooth((legT - l.secs + 0.45f) / 0.45f)); if (legT >= l.secs) { leg++; legT = 0f; legFrames = 0; legWait = 6f; v = 1f; a = RaceShow.leg(s, legs[leg], 0f, sh) } } else if (legT > l.secs - 0.9f) endPreview() } }
            Film.LINE -> { val z = r ?: cl.races.values.firstOrNull { it.live }; val rt = z?.route; if (rt != null) { val u = if (z.showAt > 0.0) ((clock - z.showAt) / 1000.0).toFloat() else 0f; a = RaceShow.lineup(rt, max(z.n, z.men.size), cl.me?.slot ?: -1, u, sh); a[7] *= RaceShow.smooth(cutK); if (a[7] < 0.004f) a = null } }
            Film.HOME -> (r?.route ?: ended?.route)?.let { a = RaceShow.home(it, filmT, boat.x, boat.y, boat.heading, sh) }
            Film.PAGE -> { a = RaceShow.sky(boat.x, boat.y, 6f, boat.heading, sh); v = 1f }
            Film.WATCH -> { val z = cl.races.values.lastOrNull { !it.over }; val rt = z?.route; a = if (z != null && rt != null && z.counting) RaceShow.lineup(rt, z.men.size, -1, if (z.showAt > 0.0) ((clock - z.showAt) / 1000.0).toFloat() else 0f, sh) else if (seen != null) eye.follow(way, seen, helis.firstOrNull(), dt, sh) else s?.let { RaceShow.lobby(it, filmT, sh) } }
            Film.NONE -> if (testEye != null) a = testEye!!.copyOf() else if (tvK > 0f) { a = eye.follow(RaceEye.Way.HELI, floatArrayOf(boat.x, boat.y, 0f, boat.heading, 0f, 0f, boat.surge, 0f, 0f, 0f), helis.firstOrNull(), dt, sh); a!![7] = RaceShow.smooth(tvK) } else if (!watching) eye.cut()
        }
        testEye?.let { if (film == Film.PREVIEW) { a = it.copyOf(); v = 0f } }
        val t = trip
        if (t != null) { if (t.phase == 0 && t.t == 0f) eyeNow.copyInto(from)
            t.t += dt; t.frames++; var k = 1f
            when (t.phase) {
                0 -> { k = RaceShow.smooth(t.t / 0.95f); v = max(v, RaceShow.smooth((t.t - 0.5f) / 0.42f)); RaceShow.sky(from[0], from[1], from[2], from[3], sky); if (t.fast || t.t >= 0.97f) { v = 1f; t.go(); t.phase = 1; t.t = 0f; t.frames = 0; legFrames = 0; legWait = 6f; filmT = 0f } }
                1 -> { v = 1f; if (t.t > t.least && t.frames > 5 && moved == null && t.there() || t.t > 12f) { t.after(); t.phase = 2; t.t = 0f } }
                else -> { v = max(v, 1f - RaceShow.smooth(t.t / 0.5f)); k = 1f - RaceShow.smooth((t.t - 0.08f) / 1.15f) }
            }
            if (t.phase > 0) { val b = a; if (b != null && b[7] > 0.5f) RaceShow.sky(b[0], b[1], b[2], atan2(b[4] - b[1], b[3] - b[0]), sky) else RaceShow.sky(boat.x - cos(boat.heading) * 8f, boat.y - sin(boat.heading) * 8f, 3.2f, boat.heading, sky) }
            if (film != Film.PAGE || t.phase == 0) a = RaceShow.over(a, sky, k, out0); if (t.phase == 2 && t.t > 1.25f) trip = null }
        mist = max(0f, mist - dt / 0.55f); veil = max(v, RaceShow.smooth(mist)); shot = a?.copyOf()
    }
    /** a race of mine is in a room I am no longer in: what became of it is asked there, now and then */
    private fun elsewhere(now: Long) {
        val l = ledger ?: return; if (now - askedAt < 20_000L) return; askedAt = now; val o = l.pending.firstOrNull { (it.room != roomNow || client?.ready != true) && it.id != client?.mine } ?: return; if (o.room.isEmpty()) return; val k = key()
        com.blazebaal.venice.online.Lobby.raceOf(o.room, o.id, k) { a -> if (a != null) hear(a) }
    }

    // ---- who one can touch
    /** the player in [seat] of the room is as solid as he looks: both of us in the same race, or neither in one */
    fun solid(seat: Int): Boolean { val v = view; val r = v.race; val inRace = v.step == Step.RACE || v.step == Step.COUNT; val his = v.list.firstOrNull { q -> q.live && q.men.any { it.seat == seat && it.racing } }; if (!inRace) return his == null || !his.live; if (r == null || his?.id != r.id) return false; return v.step == Step.RACE && v.toGo < -2.5f }
    /** he is in a race: which (for his name's colour), null he isn't */ fun raceOfSeat(seat: Int): RaceInfo? = view.list.firstOrNull { q -> q.live && q.men.any { it.seat == seat && it.racing } }
    /** the boat he drives, as the referee has it; "" not known */ fun boatOf(seat: Int): String = view.list.firstNotNullOfOrNull { q -> q.men.firstOrNull { it.seat == seat }?.boat } ?: ""
}
