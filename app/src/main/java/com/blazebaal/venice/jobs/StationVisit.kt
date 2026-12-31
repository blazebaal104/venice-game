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
    enum class Card { NONE, BOARD, TALK, MAP, /** one of the control room's two walls, large */ SCREEN, /** the desks of the control room: ui/DutyPage */ DUTY, /** your file: [file] 0 the service and the cases, 1 the honours */ FILE }
    @Volatile var file = 0
    /** what was tapped on the lagoon: a dot's or a call's own key, "" nothing */ @Volatile var picked = ""
    /** which wall: 0 the lagoon, 1 the cameras; and what hangs on the board you are reading, null: the notices */ @Volatile var wall = 0; @Volatile var sheets: List<String>? = null; private set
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
        return if (StationRun.aboard != null) "Prima consegna il fermato agli agenti sul pontile" else if (StationRun.life?.busy == true) "Aspetta che il fermato sia dentro" else if (StationRun.dock == StationRun.Dock.IN || StationRun.dock == StationRun.Dock.OUT) "Prima finisci la manovra" else if (GameState.wrecked) "Prima rimetti in sesto la barca" else if (RaidRun.busy) "Prima chiudi la rapina" else if (CrewRun.riding) "Prima scendi dalla barca del collega" else if (ArmedRun.a != null) "Non adesso: vi stanno sparando" else if (PoliceRun.run != null) "Prima chiudi l'inseguimento" else if (PoliceRun.mission != null) "Prima porta a termine la missione" else if (PoliceRun.lock != null) "Prima finisci il controllo" else if (a != null && a != "polizia" || GameState.taxiOn) "Prima finisci il turno che hai cominciato" else ""
    }
    /** in through the door of [s]; false: not now, and the reason is on the screen */
    fun enter(s: Station.Site, x: Float = 0.75f, y: Float = 0f, yaw: Float = 0f): Boolean {
        if (phase != Phase.OUT) return false; val no = mayEnter(); if (no.isNotEmpty()) { Events.post("NON PUOI ENTRARE", Events.WARN, no, cooldownMs = 800); return false }
        site = s; plan = null; crew = null; seen = false; you.put(x, y, yaw); phase = Phase.COMING; t = 0f; tries = 0f; card = Card.NONE; line = null; note = ""; cup = 0f; ahead = 0f; left = 0f; goRoom = null; tapExit = false; tapDo = false; after = null; Controls.lever = 0f; Audio.inRoom(StationSound.of("open"), 0.5f); return true
    }
    // ---- the city outside the windows is drawn by the city's own renderer (render/GameRenderer.stationLook). While the picture is black it reads the
    // streets and the water round the station first: nobody comes in over a void
    val shooting get() = phase == Phase.COMING && blk >= 1f
    /** the city round here is up and has been drawn from every side of the house */ @Volatile var seen = false
    /** back outside: is the city round your boat up again */ @Volatile var cityUp = true; private var backT = 0f

    /** once a frame, before anything is drawn. [ready]: the rooms are up, [p]: their plan; [day] 0 night .. 1 */
    fun tick(dt: Float, ready: Boolean, p: StationPlan?, day: Float, ctx: Context) {
        when (phase) {
            Phase.OUT -> { if (blk > 0f) { backT += dt; if (cityUp || backT > 8f) blk = max(0f, blk - dt / 0.5f) } else backT = 0f; return }
            Phase.COMING -> { t += dt; blk = min(1f, blk + dt / 0.35f); if (blk < 1f) return; tries += dt
                if (tries > 20f && !ready) { Events.post("PORTA CHIUSA", Events.WARN, "La stazione non si carica: riprova tra poco", cooldownMs = 0); quit(); return }
                if (ready && p != null && (seen || tries > 14f)) { plan = p; StationDeeds.begin(); val c = StationCrew(p, System.nanoTime(), StationDeeds.guests()); c.busy = 0.25f + 0.75f * day; crew = c; val q = floatArrayOf(you.x, you.y); p.push(q, StationPlan.R); you.put(q[0], q[1], you.yaw); you.room = p.roomAt(you.x, you.y, 0.6f); phase = Phase.IN; t = 0f; PoliceVoice.init(ctx); PoliceVoice.warm(); Audio.room = true; Audio.roomTone = StationSound.of("air_$id"); toneNow = "air_$id"; Audio.inRoom(StationSound.of("shut"), 0.45f); say(if (id == "hq") "Comando della Polizia locale" else "Commissariato San Marco") } }
            Phase.IN -> { blk = max(0f, blk - dt / 0.6f); walk(dt, day, ctx); if (goOut && Doorstep.mayLeave(wayFree(), dt)) leave(after) }
            Phase.LEAVING -> { blk = min(1f, blk + dt / 0.4f); if (blk >= 1f) { val a = after; quit(); a?.invoke() } else walk(0f, day, ctx) }
        }
    }
    // ---- the other players in here
    val mates = StationMates { plan }; private var tellT = 0f; private var lastTold = ByteArray(0); private var quiet = 0f; private var wired = false; private var signN = 0; private var signC = 0; /** a gesture asked for on the page */ @Volatile var wantSign: StationMates.Sign? = null
    /** heads in the picture, from the renderer: x, y (0..1), the name, the words */ class Head(val x: Float, val y: Float, val name: String, val word: String); @Volatile var heads: List<Head> = emptyList()
    private fun mates(p: StationPlan, c: StationCrew, dt: Float) {
        if (!wired) { wired = true; Others.on("st") { from, b -> StationMates.unpack(b)?.let { (s, n) -> if (phase != Phase.OUT && s == Station.sites.indexOf(site)) mates.hear(from, n) else mates.gone(from) } }; Others.left { mates.gone(it) } }
        val who = Others.all("who"); for (m in mates.all) if (m.signT > 3f && who[m.who]?.let { Doing.of(it).station.isEmpty() } == true) mates.gone(m.who)
        for (m in mates.all) m.name = StationWatch.names[m.who] ?: "Collega"; mates.update(dt); c.others = mates.bodies(); c.theirs = mates.all.mapNotNull { it.seat }.toSet()
        you.seat?.let { if (mates.taken(it, Others.me, true)) { you.stand(); Duty.leave(); say("Il posto è già occupato") } }
        wantSign?.let { wantSign = null; signN = it.ordinal; signC = (signC + 1) and 0xff; tellT = 0f; line = Line("Tu", it.word, System.currentTimeMillis() + 2200L); PoliceVoice.say(it.word, PoliceVoice.YOU, PoliceVoice.CALL) { null } }
        if (!Others.together) return; tellT -= dt; quiet += dt; if (tellT > 0f) return; tellT = 0.12f
        val b = StationMates.pack(Station.sites.indexOf(site), StationMates.Now(you.x, you.y, you.yaw, you.pitch, you.seat?.let { p.spots.indexOf(it) } ?: -1, if (signC > 0) signN else -1, signC, cup > 0f)); if (b.contentEquals(lastTold) && quiet < 1.2f) return; lastTold = b; quiet = 0f; Others.cast("st", b)
    }
    /** out at once: somebody takes you aboard (jobs/CrewRun), under his black picture */
    fun abandon() { if (on) quit() }
    /** "Annulla" on the loading screen: not in after all */ fun giveUp() { if (phase == Phase.COMING) quit() }
    private fun quit() { mates.clear(); heads = emptyList(); Duty.leave(); goOut = false; Doorstep.stay(); phase = Phase.OUT; plan = null; crew = null; site = null; seen = false; aim = null; card = Card.NONE; cutTo = null; choices = emptyList(); line = null; Audio.room = false; Audio.roomTone = null; StationWatch.end(); PoliceVoice.hush(); if (JobBook.active == "polizia") PoliceVoice.warm(); keep?.edit()?.remove("station_in")?.apply() }
    /** is there water for the boat out there (the renderer knows who is about); somebody lies in your berth: you wait inside, and are told */
    var wayFree: () -> Boolean = { true }
    private var goOut = false
    fun leave(then: (() -> Unit)? = null) { if (phase == Phase.IN) { if (!goOut && !wayFree()) { goOut = true; after = then; card = Card.NONE; say("C'è una barca al tuo posto: esci appena si sposta"); return }; goOut = false; after = then; phase = Phase.LEAVING; card = Card.NONE; Audio.inRoom(StationSound.of("open"), 0.5f) } }
    /** the GL context went (the app was away): in again by the same door, at the same place, once the rooms are back */
    fun lostGl() { if (phase == Phase.IN) { phase = Phase.COMING; blk = 1f; tries = 0f; seen = false; plan = null; crew = null; card = Card.NONE; Audio.room = false } }
    /** the picture goes dark, [then] happens, it comes back */
    fun cut(then: () -> Unit) { if (cutTo == null) { cutTo = then; card = Card.NONE } }
    private var cutTo: (() -> Unit)? = null
    fun ask(who: String, l: List<Choice>) { talkTo = who; choices = l; card = Card.TALK }
    fun sound(kind: String, x: Float, y: Float, g: Float) { plan?.let { shot(kind, 0, x, y, g, it) } }
    /** has one of these honours come since you last heard of it from the commander? then it isn't news any more */
    fun news(l: List<String>): Boolean { val k = keep ?: return false; val seen = (k.getString("police_honours", "") ?: "").split(' ').filter { it.isNotEmpty() }; val n = l.any { it !in seen }; if (n) k.edit().putString("police_honours", l.joinToString(" ")).apply(); return n && l.isNotEmpty() }
    /** something went wrong in here: out, at once */
    fun fault(e: Throwable) { android.util.Log.e("Venice", "station", e); quit(); blk = 1f; Events.post("USCITA", Events.WARN, "Qualcosa è andato storto in stazione", cooldownMs = 0) }

    // ---------------------------------------------------------------- inside
    private fun walk(dt: Float, day: Float, ctx: Context) {
        val p = plan ?: return; val c = crew ?: return; if (dt > 0f) t += dt
        synchronized(look) { you.yaw += look[0]; you.pitch = (you.pitch + look[1]).coerceIn(-1.25f, 1.15f); look.fill(0f) }
        cutTo?.let { f -> blk = min(1f, blk + dt / 0.18f); if (blk >= 1f) { cutTo = null; f() } }; StationDeeds.tick(dt)
        val still = card != Card.NONE || phase == Phase.LEAVING || cutTo != null || petFrom != null; ev.clear()
        if (dt > 0f) { val foot = you.update(p, dt, if (still) 0f else ahead, if (still) 0f else left, c.bodies()); if (foot) step(p, you.x, you.y, 0.34f, 0f) }
        mates(p, c, dt); petting(dt); c.px = you.x; c.py = you.y; c.pin = true; c.busy = 0.25f + 0.75f * day; if (dt > 0f) { c.update(dt, ev); p.update(dt) }
        Audio.hear(you.x, you.y, you.yaw); for (e in ev) tell(e, p)
        goRoom?.let { n -> goRoom = null; p.rooms.firstOrNull { it.name == n }?.let { r ->
            // just inside its door, looking in; a room without a door of its own: somewhere free near its middle
            val d = p.doors.firstOrNull { it.to == n || it.main && n == "lobby" }; var q: FloatArray? = null
            if (d != null) { val s = if (d.main) 1f else if (r.has(d.mx - d.s * 0.7f, d.my + d.c * 0.7f, 0.2f)) 1f else -1f; q = if (d.main) floatArrayOf(0.8f, 0f) else floatArrayOf(d.mx - d.s * 0.75f * s, d.my + d.c * 0.75f * s) }
            else { var bd = 99f; var x = r.x0 + 0.35f; while (x < r.x1) { var y = r.y0 + 0.35f; while (y < r.y1) { val e = hypot(x - r.cx, y - r.cy); if (e < bd && p.clear(x, y, x, y, 0.3f) && p.way(0.8f, 0f, x, y) != null) { bd = e; q = floatArrayOf(x, y) }; y += 0.3f }; x += 0.3f } }
            q?.let { p.push(it, StationPlan.R); you.put(it[0], it[1], atan2(r.cy - it[1], r.cx - it[0])); you.room = r; blk = 1f } }; card = Card.NONE }
        aim = if (still) null else target(p, c); if (tapDo) { tapDo = false; if (card == Card.NONE) aim?.let { act(it, p, c) } }
        if (tapExit) { tapExit = false; if (StationDeeds.talk != null) StationDeeds.back() else leave() }
        // got up from the table in the middle of it: that is the end of it too
        if (StationDeeds.talk != null && you.seat == null && cutTo == null && card == Card.NONE) StationDeeds.back()
        // straight on through the open street door
        if (dt > 0f && you.x < 0.30f && abs(you.y) < 0.9f && p.doors.any { it.main && it.open > 0.6f } && ahead > 0.3f && cos(you.yaw) < -0.5f) leave()
        if (cup > 0f) cup = max(0f, cup - dt / 45f)
        // under the open sky it sounds of outdoors
        val tone = if (id != "hq" && you.room?.name == "hall") "air_corte" else "air_$id"; if (tone != toneNow) { toneNow = tone; Audio.roomTone = StationSound.of(tone) }
        sounds(dt, p, c); saveT -= dt; if (saveT <= 0f && phase == Phase.IN) { saveT = 3f; save(ctx) }
    }
    // ---- Mosè: you step up to him, look down at him, and step back when he has had enough
    @Volatile var catLife: com.blazebaal.venice.core.CatLife? = null; private var petFrom: FloatArray? = null; private var petNear = FloatArray(3); private var purrT = 0f
    private fun petting(dt: Float) {
        val l = catLife; if (l != null && l.purr > 0.12f) { purrT -= dt; if (purrT <= 0f) { purrT = 3.05f; Audio.inRoom(StationSound.of("purr"), 0.62f * l.purr * near(petNear[0], petNear[1], plan ?: return), pan(petNear[0], petNear[1])) } }; if (l == null || l.purr <= 0.12f) purrT = 0f
        val f = petFrom ?: return; if (l == null || !l.stroking) { petFrom = null; you.x = f[0]; you.y = f[1]; return }
        fun sm(q: Float) = q.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        val s = l.strokeT; val k = sm(s / 1.1f) * (1f - sm((s - com.blazebaal.venice.core.CatLife.STROKE + 0.8f) / 0.8f)); val dx = f[0] - petNear[0]; val dy = f[1] - petNear[1]; val d = max(0.05f, hypot(dx, dy))
        // round to his side, the nearer one: from in front the arm would go through his face
        fun near(a: Float): Float { var t = a; while (t > PI) t -= 2f * PI.toFloat(); while (t < -PI) t += 2f * PI.toFloat(); return t }
        val from = atan2(dy, dx); val face = com.blazebaal.venice.render.Mose.TURN - PI.toFloat() / 2f; val a = near(face + PI.toFloat() / 2f - from); val b = near(face - PI.toFloat() / 2f - from); val at = from + (if (abs(a) < abs(b)) a else b) * k; val r = d + (0.54f - d) * k
        you.x = petNear[0] + cos(at) * r; you.y = petNear[1] + sin(at) * r; you.yaw = f[2] + near(at + PI.toFloat() + 0.06f - f[2]) * k; you.pitch = f[3] + (atan2(petNear[2] - you.eye, 0.54f) + 0.20f - f[3]) * k
    }
    private fun pan(x: Float, y: Float): Float { val dx = x - you.x; val dy = y - you.y; val d = hypot(dx, dy); return if (d < 0.3f) 0f else ((dx * sin(you.yaw) - dy * cos(you.yaw)) / d * min(1f, d / 2f)).coerceIn(-1f, 1f) }
    private fun near(x: Float, y: Float, p: StationPlan): Float { val d = hypot(x - you.x, y - you.y); return 1f / (1f + (d / 2.6f).pow(1.7f)) }
    private fun wall(x: Float, y: Float, p: StationPlan): Float { val r = p.roomAt(x, y, 0.3f); return if (r == null || p.sees(you.room, r)) 0f else 0.8f }
    private fun shot(kind: String, n: Int, x: Float, y: Float, g: Float, p: StationPlan) { val w = wall(x, y, p); Audio.inRoom(StationSound.of(kind, n), g * near(x, y, p) * (1f - 0.5f * w), pan(x, y), 1f, w) }
    private var foot = 0; private var toneNow = ""
    private fun step(p: StationPlan, x: Float, y: Float, g: Float, far: Float) { foot = (foot + 1 + (System.nanoTime() and 1).toInt()) % 6; val soft = p.roomAt(x, y, 0.3f)?.name.let { if (id == "hq") it != "lobby" else it == "operativa" || it == "comandante" }; shot(if (soft) "step_soft" else "step_hard", foot, x, y, g, p) }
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
    /** who sounds how in here: tools/audio/police_voices.py has the same groups */
    private fun voiceOf(q: StationCrew.Person): PoliceVoice.Who = when (q.role) {
        StationCrew.Role.PUBLIC, StationCrew.Role.HELD -> PoliceVoice.person(q.woman, q.seed, q.age > 60); StationCrew.Role.CHIEF -> PoliceVoice.Who(if (q.woman) "cf" else "cm")
        StationCrew.Role.DISPATCH -> crew?.let { c -> desk(q, c) }?.takeIf { it >= 0 }?.let { PoliceVoice.Who("r$it") } ?: PoliceVoice.Who(if (q.woman) "sf" else "sm"); else -> PoliceVoice.Who(if (q.woman) "sf" else "sm") }
    fun speak(who: String, text: String, q: StationCrew.Person?, at: FloatArray, desk: PoliceDesk? = null) {
        line = Line(who, text, System.currentTimeMillis() + 1500L + text.length * 60L)
        val v = if (desk != null) PoliceVoice.ROOM else if (q == null) PoliceVoice.YOU else voiceOf(q)
        PoliceVoice.say(text, v, PoliceVoice.CALL) { at }
    }
    private fun tell(e: StationCrew.Ev, p: StationPlan) {
        when (e.kind) { "open", "shut", "locked" -> { shot(e.kind, 0, e.x, e.y, 0.55f, p); if (e.kind == "locked") say("Chiusa a chiave: ci stanno ancora lavorando") }
            "say" -> { val q = e.who; if (q != null && hypot(q.x - you.x, q.y - you.y) < 7f) speak(if (q.role == StationCrew.Role.PUBLIC) (if (q.woman) "Signora" else "Signore") else "Agente", e.text, q, floatArrayOf(q.x, q.y, 0.2f)) } }
    }

    // ---------------------------------------------------------------- what is in front of you
    private fun target(p: StationPlan, c: StationCrew): Aim? {
        if (you.seat != null) return if (Duty.on) Aim("desk", "TORNA AL LAVORO", null, null, null) else Aim("stand", "ALZATI", null, null, null)
        var best: Aim? = null; var bs = 0f; val cy = cos(you.yaw); val sy = sin(you.yaw)
        fun score(x: Float, y: Float, reach: Float): Float { val dx = x - you.x; val dy = y - you.y; val d = hypot(dx, dy); if (d > reach) return 0f; val f = if (d < 0.35f) 1f else (dx * cy + dy * sy) / d; return if (f < 0.78f) 0f else f * f * (1.35f - d / reach) }
        // nothing through a wall, a shut door or a pane: what is aimed at last is looked at once more, for whether one gets to it
        fun put(s: Float, a: () -> Aim) { if (s > bs) { val q = a(); if (within(p, c, q)) { bs = s; best = q } } }
        for (d in p.doors) if (d.open < 0.3f || d.main) put(score(d.mx, d.my, 1.55f)) { if (d.main) Aim("exit", "ESCI", null, d, null) else Aim("door", "APRI", null, d, null) }
        for (q in c.people) if (q.here && !q.moving) { val desk = q.role == StationCrew.Role.DESK || q.role == StationCrew.Role.CHIEF || q.role == StationCrew.Role.KEEPER || q.role == StationCrew.Role.HELD; if (StationDeeds.talk == null) put(score(q.x, q.y, if (desk) 2.6f else 1.7f) * (if (desk) 1.25f else 1f)) { Aim("talk", if (q.name.isEmpty()) "PARLA" else "PARLA CON ${q.name.uppercase()}", null, null, q) } }
        StationDeeds.target(p, { x, y, z, reach -> if (z.isNaN()) score(x, y, reach) else gaze(x, y, z, reach) }) { v, a -> put(v, a) }
        Armory.wallOf(p.id)?.let { w -> put(score(w[0], w[1], 2.1f) * 2.8f) { Aim("arms", "ARMERIA", null, null, null) } }
        for (s in p.spots) { val l = when (s.kind) { "seat" -> "SIEDITI"; "coffee" -> if (cup > 0f) "" else "CAFFÈ"; "water" -> "BEVI"; "board" -> "LEGGI"; "ticket" -> "PRENDI IL NUMERO"; "bell" -> "SUONA"; "bigmap" -> "GUARDA LA MAPPA"; "cams" -> "TELECAMERE"; "white", "chart" -> "LEGGI"; "disp" -> if (c.people.any { it.here && it.seat === s } || mates.taken(s, Others.me, false)) "" else "SIEDITI AL LAVORO"; "cat" -> "ACCAREZZA MOSÈ"; else -> "" }; if (l.isEmpty()) continue
            if (s.kind == "seat" && (c.people.any { it.here && it.seat === s } || mates.taken(s, Others.me, false))) continue
            // the thing itself is behind the place where one stands to use it
            val k = if (s.kind == "seat" || s.kind == "cat") 0f else 0.55f; put(score(s.x + cos(s.a) * k, s.y + sin(s.a) * k, 1.75f) * (if (s.kind == "seat") 0.8f else 1f)) { Aim(s.kind, l, s, null, null) } }
        return best
    }
    /** is it in reach of a hand or a voice from here: see StationPlan.reaches; through bars or a counter's window only from in front of it */
    private fun within(p: StationPlan, c: StationCrew, a: Aim): Boolean {
        a.who?.let { q -> val w = c.behind(q); return if (w != null) p.reaches(you.x, you.y, w.x, w.y) && hypot(w.x - you.x, w.y - you.y) < 1.15f else p.reaches(you.x, you.y, q.x, q.y) }
        return a.spot?.let { p.reaches(you.x, you.y, it.x, it.y) } ?: true
    }
    /** how well you look at a small thing: height counts too */
    private fun gaze(x: Float, y: Float, z: Float, reach: Float): Float { val dx = x - you.x; val dy = y - you.y; val dz = z - you.eye; val d = sqrt(dx * dx + dy * dy + dz * dz); if (d > reach || d < 0.05f) return 0f; val f = (dx * cos(you.yaw) * cos(you.pitch) + dy * sin(you.yaw) * cos(you.pitch) + dz * sin(you.pitch)) / d; return if (f < 0.90f) 0f else f.pow(24) * (1.35f - d / reach) }
    private fun act(a: Aim, p: StationPlan, c: StationCrew) {
        if (StationDeeds.act(a)) return
        when (a.kind) {
            "desk" -> card = Card.DUTY
            "arms" -> { Audio.ui(); com.blazebaal.venice.ui.ArmoryView.ask = true }
            "stand" -> { you.stand(); Audio.inRoom(StationSound.of("chair"), 0.25f) }
            "seat" -> { you.sit(a.spot!!); Audio.inRoom(StationSound.of("chair"), 0.3f) }
            "door" -> { ev.clear(); c.open(a.door!!, ev); for (e in ev) tell(e, p); ev.clear() }
            "exit" -> leave()
            "coffee" -> { if (!Jobs.spend(60L)) say("Non hai 60 centesimi") else { Audio.inRoom(StationSound.of("coffee"), 0.55f); cup = 1f; say("Un espresso, 0,60 €. Scotta.") } }
            "water" -> { Audio.inRoom(StationSound.of("water"), 0.5f); say("Acqua fresca") }
            "bigmap", "cams" -> { wall = if (a.kind == "cams") 1 else 0; card = Card.SCREEN; Audio.ui() }
            "cat" -> catLife?.let { if (!it.stroking) { it.stroke(); petFrom = floatArrayOf(you.x, you.y, you.yaw, you.pitch); petNear = floatArrayOf(a.spot!!.x, a.spot.y, a.spot.z); say(of(StationTalk.CAT)) } }
            "disp" -> card = Card.DUTY
            "white", "chart" -> { sheets = listOf(if (a.kind == "white") "lavagna" else "mappa_carta"); card = Card.BOARD }
            "board" -> { sheets = null; card = Card.BOARD; Audio.inRoom(StationSound.of("paper"), 0.4f) }
            "ticket" -> { ticket = (c.calling + 1 + c.people.count { it.here && it.role == StationCrew.Role.PUBLIC && it.told == 0 }) % 100; Audio.inRoom(StationSound.of("ticket"), 0.5f); say("Numero A $ticket. Adesso servono il ${c.calling}. Ma tu sei di casa: vai pure al banco.") }
            "bell" -> { Audio.inRoom(StationSound.of("bell"), 0.6f); c.people.firstOrNull { it.role == StationCrew.Role.DESK }?.let { speak("Agente", StationTalk.BELL[(Math.random() * StationTalk.BELL.size).toInt() % StationTalk.BELL.size], it, floatArrayOf(it.x, it.y, 0.2f)) } }
            "talk" -> talk(a.who!!)
        }
    }
    private fun of(l: List<String>) = l[(Math.random() * l.size).toInt() % l.size]
    private fun talk(q: StationCrew.Person) {
        if (StationDeeds.talkTo(q)) return
        val at = floatArrayOf(q.x, q.y, 0.2f)
        if (q.role == StationCrew.Role.PUBLIC) { speak(if (q.woman) "Signora" else "Signore", of(StationTalk.WAITING), q, at); return }
        if (q.role == StationCrew.Role.DISPATCH) { dispatcher(q, at); return }
        if (q.role != StationCrew.Role.DESK) { speak("Collega", if (Math.random() < 0.5) fame() else of(StationTalk.COLLEAGUE), q, at); return }
        val duty = JobBook.active == "polizia"; val l = ArrayList<Choice>(); talkTo = "Agente al banco"
        speak("Agente", of(if (duty) StationTalk.HELLO_DUTY else StationTalk.HELLO), q, at)
        fun close() { card = Card.NONE }
        if (!duty) l.add(Choice("Inizio il turno", "Esci con la motovedetta già pronta al pontile") { close(); speak("Agente", StationTalk.GO, q, at); leave { GameState.jobRequest = "polizia" } })
        else { l.add(Choice("C'è qualcosa per me?", "Scegli una missione") { missions(q, at) }); l.add(Choice("Finisco il turno", "Oggi hai guadagnato € ${JobStats.euro(JobStats.shiftEarned)}") { close(); speak("Agente", StationTalk.END, q, at); leave { GameState.jobRequest = "-" } }) }
        l.add(Choice("Come sto andando?", "") { close(); val s = JobStats.of("polizia"); speak("Agente", fame(), q, at); say(if (s.shifts == 0) "Nessun turno finora" else "${Italian.count(s.shifts, "turno", "turni")} · ${Italian.count(s.tasks, "arresto", "arresti")} · € ${JobStats.euro(s.earned)} · reputazione ${String.format(java.util.Locale.ITALY, "%.1f", PoliceRun.standing)} su 5") })
        l.add(Choice("Niente, grazie", "") { close() }); choices = l; card = Card.TALK
    }
    // ---- the control room: who sits there, and what goes on on the air
    private fun desk(q: StationCrew.Person, c: StationCrew): Int = if (id == "hq") c.room.indexOf(q).coerceIn(0, 3) else -1
    private fun voice(q: StationCrew.Person, c: StationCrew) = desk(q, c).let { if (it >= 0) PoliceVoice.Who("d$it", air = true) else PoliceVoice.patrol(if (q.woman) "quattro" else "tre") ?: PoliceVoice.ROOM }
    private fun dispatcher(q: StationCrew.Person, at: FloatArray) {
        val c = crew ?: return; val n = desk(q, c); val d = PoliceDesk.ALL.getOrNull(n); val duty = JobBook.active == "polizia"; val l = ArrayList<Choice>(); talkTo = q.name; c.air(q, 3.5f)
        fun told(s: String) { line = Line(q.name, s, System.currentTimeMillis() + 1800L + s.length * 60L); c.air(q, 1.5f + s.length * 0.06f); PoliceVoice.say(s, voiceOf(q), PoliceVoice.CALL) { at } }
        told(d?.quiet?.let { of(it) } ?: of(StationTalk.OPERATOR))
        l.add(Choice("Che succede in giro?", "") { card = Card.NONE; val w = StationWatch.calls; val open = w.filter { it.state == 0 }; told(if (w.isEmpty()) StationTalk.CALM else if (open.isEmpty()) StationTalk.COVERED else StationTalk.WAITING_CALLS); if (w.isNotEmpty()) say(w.take(3).joinToString("  ·  ") { "${it.label}, ${it.place}" }) })
        l.add(Choice("Lascia fare a me", "Prendi un posto in sala operativa") { card = Card.DUTY })
        if (duty) l.add(Choice("Dammi qualcosa da fare", "Scegli una missione") { missions(q, at) })
        l.add(Choice("Fammi vedere la mappa", "") { wall = 0; card = Card.SCREEN }); l.add(Choice("Ti lascio lavorare", "") { card = Card.NONE }); choices = l; card = Card.TALK
    }
    /** something is said on the police radio: heard only in the control room, from the desk of whoever is on the shift's channel, or from its loudspeaker */
    fun hear(who: String, text: String) {
        val c = crew ?: return; if (phase != Phase.IN || you.room?.name != "operativa" || card == Card.TALK || c.room.isEmpty()) return; val q = c.room[if (id == "hq") PoliceVoice.desk.coerceIn(0, c.room.size - 1) else 0]; val at = floatArrayOf(q.x, q.y, 0.2f)
        if (who == "Centrale") { line = Line(q.name, text, System.currentTimeMillis() + 1500L + text.length * 62L); c.air(q, 1.2f + text.length * 0.062f); PoliceVoice.say(text, voice(q, c), PoliceVoice.CALL) { at } }
        else { line = Line("Radio · $who", text, System.currentTimeMillis() + 1500L + text.length * 62L); PoliceVoice.patrol(who)?.let { v -> PoliceVoice.say("$who. $text", v, PoliceVoice.CHAT) { floatArrayOf(q.x + cos(q.act.yaw) * 0.9f, q.y + sin(q.act.yaw) * 0.9f, 0.8f) } } }
    }
    /** the painter of the two walls asks here */
    val feed = object : com.blazebaal.venice.render.StationScreens.Feed {
        override val dots get() = StationWatch.dots; override val calls get() = StationWatch.calls
        override val said get() = StationWatch.said.map { "%02d:%02d  %s: %s".format(it.hour.toInt() % 24, ((it.hour % 1f) * 60f).toInt(), it.who, it.text) }
        override val hour get() = com.blazebaal.venice.render.DayCycle.hour; override val night get() = com.blazebaal.venice.render.DayCycle.night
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
