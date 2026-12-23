// You inside a police station: in by the door, about on foot, out again. The place is core/StationRoom, who is in it core/StationCrew, the picture
// render/StationRoom, the fingers and the words ui/StationPage. While you are in there the city stands still (like in a workshop) and is only heard, dull,
// through the walls. Where you were is kept, so that a call, another app or a closed game bring you back to the same spot.
// The GL thread's, but for the taps and what is marked volatile. Any error in here puts you back outside, never ends the game.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import com.blazebaal.venice.ui.Screen
import kotlin.math.*

object StationVisit {
    enum class Phase { OUT, /** to black, the rooms are read, the view from the windows is taken */ COMING, IN, LEAVING }
    @Volatile var phase = Phase.OUT; private set
    @Volatile var site: Station.Site? = null; private set
    val id get() = if (site === Station.HQ) "hq" else "sl"
    @Volatile var plan: StationPlan? = null; private set; @Volatile var crew: StationCrew? = null; private set
    val you = StationPlan.You(); private var t = 0f; private var blk = 0f
    val inside get() = phase == Phase.IN || phase == Phase.LEAVING
    val on get() = phase != Phase.OUT
    fun black() = if (phase == Phase.OUT) max(0f, blk) else blk
    // ---- the fingers (ui/StationPage)
    @Volatile var ahead = 0f; @Volatile var left = 0f; @Volatile var tapDo = false; @Volatile var tapExit = false; @Volatile var goRoom: String? = null; private val look = FloatArray(2)
    fun turn(dx: Float, dy: Float) { synchronized(look) { look[0] += dx; look[1] += dy } }
    // ---- what the page shows
    class Aim(val kind: String, val label: String, val spot: StationPlan.Spot?, val door: StationPlan.Door?, val who: StationCrew.Person?)
    @Volatile var aim: Aim? = null; private set
    enum class Card { NONE, BOARD, TALK, MAP }
    @Volatile var card = Card.NONE; class Choice(val label: String, val sub: String, val act: () -> Unit); @Volatile var choices: List<Choice> = emptyList(); private set; @Volatile var talkTo = ""; private set
    class Line(val who: String, val text: String, val until: Long); @Volatile var line: Line? = null; private set
    @Volatile var note = ""; private set; @Volatile private var noteT = 0L
    fun say(text: String) { note = text; noteT = System.currentTimeMillis() + 2600L + text.length * 35L }
    val noteNow get() = if (System.currentTimeMillis() < noteT) note else ""
    /** a cup in your hand, and how much is in it */ @Volatile var cup = 0f; private set; @Volatile var ticket = 0; private set
    private val ev = ArrayList<StationCrew.Ev>(); private var keysT = 0f; private var tickT = 0f; private var ringT = 12f; private var saveT = 0f; private var quietT = 25f; private var after: (() -> Unit)? = null; private var tries = 0f

    /** may you go in now? "" yes, else why not, to be shown */
    fun mayEnter(): String {
        val a = JobBook.active
        return if (StationRun.aboard != null) "Prima consegna il fermato agli agenti sul pontile" else if (StationRun.life?.busy == true) "Aspetta che il fermato sia dentro" else if (StationRun.dock == StationRun.Dock.IN || StationRun.dock == StationRun.Dock.OUT) "Prima finisci la manovra" else if (GameState.wrecked) "Prima rimetti in sesto la barca" else if (ArmedRun.a != null) "Non adesso: vi stanno sparando" else if (PoliceRun.run != null) "Prima chiudi l'inseguimento" else if (PoliceRun.mission != null) "Prima porta a termine la missione" else if (PoliceRun.lock != null) "Prima finisci il controllo" else if (a != null && a != "polizia" || GameState.taxiOn) "Prima finisci il turno che hai cominciato" else ""
    }
    /** in through the door of [s]; false: not now, and the reason is on the screen */
    fun enter(s: Station.Site, x: Float = 0.75f, y: Float = 0f, yaw: Float = 0f): Boolean {
        if (phase != Phase.OUT) return false; val no = mayEnter(); if (no.isNotEmpty()) { Events.post("NON PUOI ENTRARE", Events.WARN, no, cooldownMs = 800); return false }
        site = s; plan = null; crew = null; you.put(x, y, yaw); phase = Phase.COMING; t = 0f; tries = 0f; card = Card.NONE; line = null; note = ""; cup = 0f; ahead = 0f; left = 0f; goRoom = null; tapExit = false; tapDo = false; after = null; Controls.lever = 0f; Audio.inRoom(StationSound.of("open"), 0.5f); return true
    }
    // ---- the picture from the windows is taken by the city's own renderer, over a few black frames
    val shooting get() = phase == Phase.COMING && blk >= 1f; private var shots = 0; @Volatile var shot = false
    /** where from: x, y, z, the way it looks (world) */
    fun window(): FloatArray = if (site === Station.HQ) floatArrayOf(-2297f, 997.2f, 3.2f, 2.60f) else floatArrayOf(409.6f, 317.8f, 2.2f, 0.04f)

    /** once a frame, before anything is drawn. [ready]: the rooms are up, [p]: their plan; [day] 0 night .. 1 */
    fun tick(dt: Float, ready: Boolean, p: StationPlan?, day: Float, ctx: Context) {
        when (phase) {
            Phase.OUT -> { if (blk > 0f) blk = max(0f, blk - dt / 0.5f); return }
            Phase.COMING -> { t += dt; blk = min(1f, blk + dt / 0.35f); if (blk < 1f) return; tries += dt; shots++
                if (shots == 6) shot = true
                if (tries > 14f) { Events.post("PORTA CHIUSA", Events.WARN, "La stazione non si carica: riprova tra poco", cooldownMs = 0); quit(); return }
                if (shots > 7 && !shot && ready && p != null) { plan = p; shots = 0; val c = StationCrew(p, System.nanoTime()); c.busy = 0.25f + 0.75f * day; crew = c; val q = floatArrayOf(you.x, you.y); p.push(q, StationPlan.R); you.put(q[0], q[1], you.yaw); you.room = p.roomAt(you.x, you.y, 0.6f); phase = Phase.IN; t = 0f; PoliceVoice.init(ctx); PoliceVoice.warm(); Audio.room = true; Audio.roomTone = StationSound.of("air_$id"); Audio.inRoom(StationSound.of("shut"), 0.45f); say(if (id == "hq") "Comando della Polizia locale" else "Commissariato San Marco") } }
            Phase.IN -> { blk = max(0f, blk - dt / 0.6f); walk(dt, day, ctx) }
            Phase.LEAVING -> { blk = min(1f, blk + dt / 0.4f); if (blk >= 1f) { val a = after; quit(); a?.invoke() } else walk(0f, day, ctx) }
        }
    }
    private fun quit() { phase = Phase.OUT; plan = null; crew = null; site = null; shots = 0; shot = false; aim = null; card = Card.NONE; choices = emptyList(); line = null; Audio.room = false; Audio.roomTone = null; PoliceVoice.hush(); if (JobBook.active == "polizia") PoliceVoice.warm(); keep?.edit()?.remove("station_in")?.apply() }
    fun leave(then: (() -> Unit)? = null) { if (phase == Phase.IN) { after = then; phase = Phase.LEAVING; card = Card.NONE; Audio.inRoom(StationSound.of("open"), 0.5f) } }
    /** the GL context went (the app was away): in again by the same door, at the same place, once the rooms are back */
    fun lostGl() { if (phase == Phase.IN) { phase = Phase.COMING; blk = 1f; tries = 0f; shots = 0; shot = false; plan = null; crew = null; card = Card.NONE; Audio.room = false } }
    /** something went wrong in here: out, at once */
    fun fault(e: Throwable) { android.util.Log.e("Venice", "station", e); quit(); blk = 1f; Events.post("USCITA", Events.WARN, "Qualcosa è andato storto in stazione", cooldownMs = 0) }

    // ---------------------------------------------------------------- inside
    private fun walk(dt: Float, day: Float, ctx: Context) {
        val p = plan ?: return; val c = crew ?: return; if (dt > 0f) t += dt
        synchronized(look) { you.yaw += look[0]; you.pitch = (you.pitch + look[1]).coerceIn(-1.25f, 1.15f); look.fill(0f) }
        val still = card != Card.NONE || phase == Phase.LEAVING; ev.clear()
        if (dt > 0f) { val foot = you.update(p, dt, if (still) 0f else ahead, if (still) 0f else left, c.bodies()); if (foot) step(p, you.x, you.y, 0.34f, 0f) }
        c.px = you.x; c.py = you.y; c.pin = true; c.busy = 0.25f + 0.75f * day; if (dt > 0f) { c.update(dt, ev); p.update(dt) }
        Audio.hear(you.x, you.y, you.yaw); for (e in ev) tell(e, p)
        goRoom?.let { n -> goRoom = null; p.rooms.firstOrNull { it.name == n }?.let { r -> val d = p.doors.firstOrNull { it.to == n || it.main && n == "lobby" }; if (d != null) { val s = if (d.main) 1f else if (r.has(d.mx - d.s * 0.7f, d.my + d.c * 0.7f, 0.2f)) 1f else -1f; val q = if (d.main) floatArrayOf(0.8f, 0f) else floatArrayOf(d.mx - d.s * 0.75f * s, d.my + d.c * 0.75f * s); p.push(q, StationPlan.R); you.put(q[0], q[1], atan2(r.cy - q[1], r.cx - q[0])); you.room = r; blk = 1f; card = Card.NONE } } }
        aim = if (still) null else target(p, c); if (tapDo) { tapDo = false; if (card == Card.NONE) aim?.let { act(it, p, c) } }
        if (tapExit) { tapExit = false; leave() }
        // straight on through the open street door
        if (dt > 0f && you.x < 0.30f && abs(you.y) < 0.9f && p.doors.any { it.main && it.open > 0.6f } && ahead > 0.3f && cos(you.yaw) < -0.5f) leave()
        if (cup > 0f) cup = max(0f, cup - dt / 45f)
        sounds(dt, p, c); saveT -= dt; if (saveT <= 0f && phase == Phase.IN) { saveT = 3f; save(ctx) }
    }
    private fun pan(x: Float, y: Float): Float { val dx = x - you.x; val dy = y - you.y; val d = hypot(dx, dy); return if (d < 0.3f) 0f else ((dx * sin(you.yaw) - dy * cos(you.yaw)) / d * min(1f, d / 2f)).coerceIn(-1f, 1f) }
    private fun near(x: Float, y: Float, p: StationPlan): Float { val d = hypot(x - you.x, y - you.y); return 1f / (1f + (d / 2.6f).pow(1.7f)) }
    private fun wall(x: Float, y: Float, p: StationPlan): Float { val r = p.roomAt(x, y, 0.3f); return if (r == null || p.sees(you.room, r)) 0f else 0.8f }
    private fun shot(kind: String, n: Int, x: Float, y: Float, g: Float, p: StationPlan) { val w = wall(x, y, p); Audio.inRoom(StationSound.of(kind, n), g * near(x, y, p) * (1f - 0.5f * w), pan(x, y), 1f, w) }
    private var foot = 0
    private fun step(p: StationPlan, x: Float, y: Float, g: Float, far: Float) { foot = (foot + 1 + (System.nanoTime() and 1).toInt()) % 6; val soft = id == "hq" && p.roomAt(x, y, 0.3f)?.name != "lobby"; shot(if (soft) "step_soft" else "step_hard", foot, x, y, g, p) }
    private val feet = HashMap<StationCrew.Person, Float>()
    private fun sounds(dt: Float, p: StationPlan, c: StationCrew) {
        if (dt <= 0f) return
        for (q in c.people) { if (!q.here) continue
            if (q.moving) { val s = (feet[q] ?: 0f) + dt * StationCrew.WALK / 0.62f; if (floor(s) != floor(feet[q] ?: 0f)) step(p, q.x, q.y, 0.26f, 0f); feet[q] = s } }
        keysT -= dt; if (keysT <= 0f) { keysT = 1.7f; c.people.filter { it.here && it.sitting && it.doing == StationCrew.Do.TYPE }.forEach { shot("keys", (System.nanoTime() % 4).toInt(), it.x, it.y, 0.30f, p) } }
        tickT -= dt; if (tickT <= 0f) { tickT = 1f; p.spots.filter { it.kind == "clock" }.forEach { shot("tick", (t.toInt() and 1), it.x, it.y, 0.35f, p) } }
        ringT -= dt; if (ringT <= 0f) { ringT = 28f + 40f * Math.random().toFloat(); p.spot("desk")?.let { shot("ring", 0, it.x, it.y, 0.30f, p) } }
        // the radio on the counter: the control room, now and then
        quietT -= dt; if (quietT <= 0f && line == null) { quietT = 35f + 50f * Math.random().toFloat(); val d = PoliceDesk.ALL[PoliceVoice.desk]; val s = d.quiet[(Math.random() * d.quiet.size).toInt() % d.quiet.size]; p.spot("desk")?.let { q -> speak("Radio · ${d.name}", s, null, floatArrayOf(q.x + 0.4f, q.y - 1.2f, 0.4f), d) } }
        line?.let { if (System.currentTimeMillis() > it.until) line = null }
    }
    private fun speak(who: String, text: String, q: StationCrew.Person?, at: FloatArray, desk: PoliceDesk? = null) {
        line = Line(who, text, System.currentTimeMillis() + 1500L + text.length * 60L)
        val v = if (desk != null) PoliceVoice.ROOM else if (q == null) PoliceVoice.person(false, 3L) else PoliceVoice.person(q.woman, q.seed, q.age > 60)
        PoliceVoice.say(text, v, PoliceVoice.CALL) { at }
    }
    private fun tell(e: StationCrew.Ev, p: StationPlan) {
        when (e.kind) { "open", "shut", "locked" -> { shot(e.kind, 0, e.x, e.y, 0.55f, p); if (e.kind == "locked") say("Chiusa a chiave: ci stanno ancora lavorando") }
            "say" -> { val q = e.who; if (q != null && hypot(q.x - you.x, q.y - you.y) < 7f) speak(if (q.role == StationCrew.Role.PUBLIC) (if (q.woman) "Signora" else "Signore") else "Agente", e.text, q, floatArrayOf(q.x, q.y, 0.2f)) } }
    }

    // ---------------------------------------------------------------- what is in front of you
    private fun target(p: StationPlan, c: StationCrew): Aim? {
        if (you.seat != null) return Aim("stand", "ALZATI", null, null, null)
        var best: Aim? = null; var bs = 0f; val cy = cos(you.yaw); val sy = sin(you.yaw)
        fun score(x: Float, y: Float, reach: Float): Float { val dx = x - you.x; val dy = y - you.y; val d = hypot(dx, dy); if (d > reach) return 0f; val f = if (d < 0.35f) 1f else (dx * cy + dy * sy) / d; return if (f < 0.62f) 0f else f * f * (1.35f - d / reach) }
        fun put(s: Float, a: () -> Aim) { if (s > bs) { bs = s; best = a() } }
        for (d in p.doors) if (d.open < 0.3f || d.main) put(score(d.mx, d.my, 1.55f)) { if (d.main) Aim("exit", "ESCI", null, d, null) else Aim("door", "APRI", null, d, null) }
        for (q in c.people) if (q.here && !q.moving) { val desk = q.role == StationCrew.Role.DESK; put(score(q.x, q.y, if (desk) 2.9f else 1.7f) * (if (desk) 1.25f else 1f)) { Aim("talk", "PARLA", null, null, q) } }
        for (s in p.spots) { val l = when (s.kind) { "seat" -> "SIEDITI"; "coffee" -> if (cup > 0f) "" else "CAFFÈ"; "water" -> "BEVI"; "board" -> "LEGGI"; "ticket" -> "PRENDI IL NUMERO"; "bell" -> "SUONA"; else -> "" }; if (l.isEmpty()) continue
            if (s.kind == "seat" && c.people.any { it.here && it.seat === s }) continue
            // the thing itself is behind the place where one stands to use it
            val k = if (s.kind == "seat") 0f else 0.55f; put(score(s.x + cos(s.a) * k, s.y + sin(s.a) * k, 1.75f) * (if (s.kind == "seat") 0.8f else 1f)) { Aim(s.kind, l, s, null, null) } }
        return best
    }
    private fun act(a: Aim, p: StationPlan, c: StationCrew) {
        when (a.kind) {
            "stand" -> { you.stand(); Audio.inRoom(StationSound.of("chair"), 0.25f) }
            "seat" -> { you.sit(a.spot!!); Audio.inRoom(StationSound.of("chair"), 0.3f) }
            "door" -> { ev.clear(); c.open(a.door!!, ev); for (e in ev) tell(e, p); ev.clear() }
            "exit" -> leave()
            "coffee" -> { if (!Jobs.spend(60L)) say("Non hai 60 centesimi") else { Audio.inRoom(StationSound.of("coffee"), 0.55f); cup = 1f; say("Un espresso, 0,60 €. Scotta.") } }
            "water" -> { Audio.inRoom(StationSound.of("water"), 0.5f); say("Acqua fresca") }
            "board" -> { card = Card.BOARD; Audio.inRoom(StationSound.of("paper"), 0.4f) }
            "ticket" -> { ticket = (c.calling + 1 + c.people.count { it.here && it.role == StationCrew.Role.PUBLIC && it.told == 0 }) % 100; Audio.inRoom(StationSound.of("ticket"), 0.5f); say("Numero A $ticket. Adesso servono il ${c.calling}. Ma tu sei di casa: vai pure al banco.") }
            "bell" -> { Audio.inRoom(StationSound.of("bell"), 0.6f); c.people.firstOrNull { it.role == StationCrew.Role.DESK }?.let { speak("Agente", StationTalk.BELL[(Math.random() * StationTalk.BELL.size).toInt() % StationTalk.BELL.size], it, floatArrayOf(it.x, it.y, 0.2f)) } }
            "talk" -> talk(a.who!!)
        }
    }
    private fun of(l: List<String>) = l[(Math.random() * l.size).toInt() % l.size]
    private fun talk(q: StationCrew.Person) {
        val at = floatArrayOf(q.x, q.y, 0.2f)
        if (q.role == StationCrew.Role.PUBLIC) { speak(if (q.woman) "Signora" else "Signore", of(StationTalk.WAITING), q, at); return }
        if (q.role != StationCrew.Role.DESK) { speak("Collega", if (Math.random() < 0.5) fame() else of(StationTalk.COLLEAGUE), q, at); return }
        val duty = JobBook.active == "polizia"; val l = ArrayList<Choice>(); talkTo = "Agente al banco"
        speak("Agente", of(if (duty) StationTalk.HELLO_DUTY else StationTalk.HELLO), q, at)
        fun close() { card = Card.NONE }
        if (!duty) l.add(Choice("Inizio il turno", "Esci con la motovedetta già pronta al pontile") { close(); speak("Agente", StationTalk.GO, q, at); leave { GameState.jobRequest = "polizia" } })
        else { l.add(Choice("C'è qualcosa per me?", "Scegli una missione") { missions(q, at) }); l.add(Choice("Finisco il turno", "Oggi hai guadagnato € ${JobStats.euro(JobStats.shiftEarned)}") { close(); speak("Agente", StationTalk.END, q, at); leave { GameState.jobRequest = "-" } }) }
        l.add(Choice("Come sto andando?", "") { close(); val s = JobStats.of("polizia"); speak("Agente", fame(), q, at); say(if (s.shifts == 0) "Nessun turno finora" else "${Italian.count(s.shifts, "turno", "turni")} · ${Italian.count(s.tasks, "arresto", "arresti")} · € ${JobStats.euro(s.earned)} · reputazione ${String.format(java.util.Locale.ITALY, "%.1f", PoliceRun.standing)} su 5") })
        l.add(Choice("Niente, grazie", "") { close() }); choices = l; card = Card.TALK
    }
    private fun missions(q: StationCrew.Person, at: FloatArray) {
        val night = com.blazebaal.venice.render.DayCycle.night > 0.5f; val l = ArrayList<Choice>(); talkTo = "Chiamate in attesa"; val s = site ?: return
        for (k in PoliceMission.Kind.values()) if (k.dark == 0 || night) l.add(Choice(k.title, k.call.substringBefore(" vicino").substringBefore(" davanti").substringBefore(" a %s").substringBefore(":").substringBefore(",")) { card = Card.NONE; speak("Agente", StationTalk.GO, q, at); val b = s.world(s.launch); leave { request = Triple(k, b[0], b[1]) } })
        l.add(Choice("Non adesso", "") { card = Card.NONE }); choices = l
    }
    /** a mission picked at the counter: the renderer hands it to the police job once you are out */ @Volatile var request: Triple<PoliceMission.Kind, Float, Float>? = null
    /** what they say about you: by your standing, and how much you have done */
    private fun fame(): String { val s = JobStats.of("polizia"); val v = PoliceRun.standing; return of(if (s.shifts == 0) StationTalk.NEW else if (v >= 4.3f) StationTalk.FAMOUS else if (v >= 3f) StationTalk.GOOD else StationTalk.POOR) }

    // ---------------------------------------------------------------- kept, for when the phone rings or the game is closed
    private var keep: android.content.SharedPreferences? = null
    private fun save(c: Context) { val k = keep ?: c.getSharedPreferences("venice", Context.MODE_PRIVATE).also { keep = it }; k.edit().putString("station_in", "$id ${you.x} ${you.y} ${you.yaw} ${System.currentTimeMillis()}").apply() }
    /** back where you were when the game was closed, if that was today. Called when you go on from the menu */
    fun resume(c: Context): Boolean {
        val k = c.getSharedPreferences("venice", Context.MODE_PRIVATE).also { keep = it }; val p = k.getString("station_in", null)?.split(' ') ?: return false; k.edit().remove("station_in").apply()
        return try { if (p.size < 5 || System.currentTimeMillis() - p[4].toLong() > 12 * 3600_000L || phase != Phase.OUT || mayEnter().isNotEmpty()) false else enter(if (p[0] == "hq") Station.HQ else Station.SAN_MARCO, p[1].toFloat(), p[2].toFloat(), p[3].toFloat()) } catch (e: Exception) { false }
    }
    /** the key on the water, the test menu's buttons, going on from the menu after the game was closed in there */ @Volatile var wantIn = false; @Volatile var wantTest: Station.Site? = null; @Volatile var wantBack = false
    // ---- the way in from the water: near a station's launch berth, slow, nothing on
    @Volatile var offer: Station.Site? = null; private set
    fun watch(boat: Boat, free: Boolean) { val s = Station.nearest(boat.x, boat.y); val q = s.world(s.launch); offer = if (free && phase == Phase.OUT && abs(boat.surge) < 1.2f && hypot(q[0] - boat.x, q[1] - boat.y) < 15f && mayEnter().isEmpty()) s else null }
}
