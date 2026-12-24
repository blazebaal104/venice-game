// Going out in a friend's launch, in the running game (core/net/Crews): who is on duty, asking and being asked, the jump aboard under a
// short black, the seat you ride in - everything of yours follows his boat, so nothing shakes - the wheel when he is gone, and back to
// your own boat afterwards. Drawn by render/CrewScene, buttons in ui/CrewHud. The GL thread's, but for the taps.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.core.net.*
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import kotlin.math.*

object CrewRun {
    @Volatile var crews: Crews? = null; private set
    // ---- taps
    /** whom to ask (the police card's list) */ @Volatile var tapAsk = 0; @Volatile var tapYes = false; @Volatile var tapNo = false; @Volatile var tapBack = false; @Volatile var tapOff = false; @Volatile var tapSeat = false
    /** somebody on duty, for the list: who, his name, how far, how many seats, what he is at */
    class Mate(val who: Int, val name: String, val dist: Float, val free: Int, val what: String)
    @Volatile var mates: List<Mate> = emptyList(); private set
    @Volatile var asking = ""; private set; /** the one at the door: his name; how long he has been there 0..1 */ @Volatile var knock = ""; private set; @Volatile var knockT = 0f; private set
    /** you are carried: whose boat, which seat; whom you carry */
    @Volatile var riding = false; private set; @Volatile var driver = ""; private set; @Volatile var seat = Crew.Seat.GUNNER; private set; @Volatile var aboard: List<Pair<Int, Crew.Seat>> = emptyList(); private set
    /** the picture goes black until the city there is loaded: taken by the renderer */ @Volatile var jump = false
    /** on foot from the pontoon to his launch, null: aboard */ @Volatile var walk: Gangway? = null; private set
    /** the pontoon didn't come in time: simply aboard */ fun skipWalk() { walk = null }
    private var seen: List<Pair<Int, FloatArray>> = emptyList(); private var filmed = false; private var home: FloatArray? = null; private var waiting = 0f; private var last: FloatArray? = null; private var me: Boat? = null; private var listT = 0f; private var driverWho = 0; private var lost = 0f
    /** the self-test's: a launch with nobody of the room at its wheel (x, y, z, heading, pitch, roll, speed...) */ @Volatile var film: FloatArray? = null
    val driverSeat get() = if (film != null) 999 else if (riding) Wire.of(driverWho)?.seat ?: -1 else -1

    /** once a frame, after the others' boats are in; [all]: everybody's, [remotes]: those to be drawn as boats - whoever is carried has none */
    fun tick(dt: Float, boat: Boat, all0: List<Pair<Int, FloatArray>>, remotes: MutableList<Pair<Int, FloatArray>>) {
        val f = film; val all = if (f != null) all0 + (999 to f) else all0; seen = all; if (f != null && !riding) { seat = Crew.Seat.GUNNER; driver = "Marco"; board(boat) } else if (f == null && filmed) { riding = false; back(boat, "") }; filmed = f != null
        me = boat; val q = crews ?: Crews(Wire.post) { Wire.now() }.also { crews = it }; val on = PoliceRun.on
        if (tapAsk != 0) { val w = tapAsk; tapAsk = 0; val c = Wire.of(w); if (c != null) { q.ask(w); Events.post("RICHIESTA INVIATA", Events.INFO, "aspetta che ${c.name} risponda", cooldownMs = 0) } }
        if (tapBack) { tapBack = false; q.back() }
        val a = q.asks.firstOrNull(); knock = if (a == null) "" else Wire.of(a.who)?.name ?: "Un collega"; knockT = if (a == null) 0f else ((Wire.now() - a.at) / (Crews.ASK_S * 1000)).toFloat()
        if (tapYes || tapNo) { val y = tapYes && on && !GameState.wrecked && !riding; tapYes = false; tapNo = false; if (a != null) { q.reply(a, y, Wire.sign, "polizia"); if (y) Events.post("BENVENUTO A BORDO", Events.GOOD, knock, cooldownMs = 0) } }
        if (!on && waiting <= 0f && (q.state == Crews.State.SEATED || q.own.isNotEmpty())) off(q, boat, false)
        for (e in q.tick(dt) { w -> Wire.of(w) != null }) when (e) {
            is Crews.Ev.Asked -> { val n = Wire.of(e.who)?.name ?: "Un collega"; if (!on) q.asks.firstOrNull { it.who == e.who }?.let { q.reply(it, false, "", "") } else { Audio.event(Audio.EV_RADIO, 1f); Events.post("$n CHIEDE DI SALIRE".uppercase(), Events.INFO, "accetta o rifiuta", cooldownMs = 0) } }
            Crews.Ev.Refused -> Events.post("NON C'È POSTO", Events.WARN, "la richiesta è stata rifiutata", cooldownMs = 0); Crews.Ev.Silence -> Events.post("NESSUNA RISPOSTA", Events.WARN, "riprova tra poco", cooldownMs = 0)
            is Crews.Ev.Seat -> { seat = e.seat; driverWho = e.crew.driver; driver = Wire.of(driverWho)?.name ?: ""; if (on) board(boat) else { waiting = 20f; GameState.jobRequest = "polizia" } }
            is Crews.Ev.Wheel -> if (riding) { riding = false; Controls.lever = 0f; home = null; Events.post("HAI TU IL TIMONE", Events.GOOD, "$driver non è più a bordo", cooldownMs = 0); RaidRun.arm = Arm.PISTOL }
            Crews.Ev.Over -> { val was = riding; riding = false; if (was) back(boat, "La barca non c'è più: torni sulla tua lancia") } }
        if (waiting > 0f) { waiting -= dt; if (PoliceRun.on && !GameState.wrecked && GameState.jobBlack <= 0f) { waiting = 0f; board(boat) } else if (waiting <= 0f) { q.leave() } }
        if (tapOff) { tapOff = false; if (riding) off(q, boat, true) }; if (tapSeat) { tapSeat = false; if (riding) RaidRun.arm = if (RaidRun.arm == Arm.RIFLE) Arm.PISTOL else Arm.RIFLE }
        Wire.crew = if (riding) q.id else ""
        if (!riding) walk = null; walk?.let { w -> if (GameState.black < 0.6f) w.step(dt, StationRun.life?.officers?.filter { it.shown }?.map { floatArrayOf(w.site.wx(it.walk.x, it.walk.y), w.site.wy(it.walk.x, it.walk.y)) } ?: emptyList()); if (w.left(boat.x, boat.y) || w.over && seat == Crew.Seat.RADAR) { walk = null; jump = true } else if (w.done) walk = null }
        if (riding) { val c = q.crew(); if (c != null && c.driver != driverWho) { driverWho = c.driver; driver = Wire.of(driverWho)?.name ?: driver }; follow(all, boat, dt) }
        // who is carried has no boat of his own in the picture, and nobody runs into him
        val cards = Wire.others(); if (remotes.isNotEmpty()) { val s = driverSeat; remotes.removeAll { (id, _) -> id == s || cards.any { it.seat == id && it.crew.isNotEmpty() } } }
        aboard = if (q.own.isEmpty() && !riding) emptyList() else { val i = if (riding) q.id else q.own; q.seats(i).filter { it.value != Wire.me }.map { it.value to it.key } }
        listT -= dt; if (listT <= 0f) { listT = 0.5f; mates = cards.filter { it.role == Role.OFFICER && it.crew.isEmpty() && it.who != Wire.me }.map { c -> val s = all.firstOrNull { it.first == c.seat }?.second; val i = Wire.post.under("crew/").mapNotNull { if (it.topic.count { ch -> ch == '/' } == 1) Crew.read(it.data) else null }.firstOrNull { it.driver == c.who }
            Mate(c.who, c.name, if (s == null) -1f else hypot(s[0] - boat.x, s[1] - boat.y), if (i == null) Crews.SEATS.size else q.free(i.id), if (RaidRun.raids?.cases?.any { !it.over && c.who in it.officers } == true) "in una rapina" else if (c.place.isNotEmpty()) c.place else "in pattuglia") }; asking = if (q.state == Crews.State.ASKED) Wire.of(q.to)?.name ?: "" else "" }
    }
    private fun board(b: Boat, at: FloatArray? = seen.firstOrNull { it.first == driverSeat }?.second) { home = floatArrayOf(b.x, b.y, b.heading); if (PoliceRun.run != null || PoliceRun.mission != null) PoliceRun.clear(); StationRun.stop(); riding = true; lost = 0f; last = null; jump = true; walk = film?.let { Gangway.at(it[0], it[1], it[3], it[6]) } ?: at?.let { Gangway.at(it[0], it[1], it[3], it[6]) }; Controls.lever = 0f; Controls.cameraMode = 2; RaidRun.arm = if (seat == Crew.Seat.GUNNER) Arm.RIFLE else Arm.PISTOL; Events.post("A BORDO CON ${driver.uppercase()}", Events.GOOD, if (seat == Crew.Seat.GUNNER) "sei il tiratore: stai a poppa" else "sei al radar: siedi in cabina", cooldownMs = 0) }
    private fun off(q: Crews, b: Boat, say: Boolean) { val was = riding; q.leave(); riding = false; if (was) back(b, if (say) "la tua lancia era dove l'avevi lasciata" else "") }
    private fun back(b: Boat, t: String) { Wire.crew = ""; RaidRun.arm = Arm.PISTOL; val h = home; home = null; if (h != null) { b.x = h[0]; b.y = h[1]; b.heading = h[2]; b.resetMotion(); b.resetWakeContact(); jump = true }; if (t.isNotEmpty()) Events.post("SULLA TUA BARCA", Events.INFO, t.lowercase(), cooldownMs = 0) }
    /** his boat is where yours is: the whole picture, the sound and the map go with it */
    private fun follow(all: List<Pair<Int, FloatArray>>, b: Boat, dt: Float) {
        val s = all.firstOrNull { it.first == driverSeat }?.second; if (s != null) { last = s; lost = 0f } else lost += dt; val q = last ?: return
        // out of hearing for a moment: it goes on as it went, then lies still
        if (s == null) { val v = if (lost < 1.2f) q[6] else q[6] * exp(-(lost - 1.2f)); q[0] += cos(q[3]) * v * dt; q[1] += sin(q[3]) * v * dt }
        b.x = q[0]; b.y = q[1]; b.z = q[2]; b.porpZ = 0f; b.porpPitch = 0f; b.heading = q[3]; b.pitch = q[4]; b.roll = q[5]; b.surge = q[6]; b.sway = 0f; b.yawRate = 0f; b.vz = 0f; b.pitchRate = 0f; b.rollRate = 0f; b.time += dt
    }
    fun stop() { crews?.leave(); riding = false; waiting = 0f; home = null; Wire.crew = "" }
}
