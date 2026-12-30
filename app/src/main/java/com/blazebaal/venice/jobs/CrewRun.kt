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
    private var seen: List<Pair<Int, FloatArray>> = emptyList(); private var filmed = false; private var home: FloatArray? = null; private var last: FloatArray? = null; private var me: Boat? = null; private var listT = 0f; var driverWho = 0; private set; private var lost = 0f
    /** the self-test's: a launch with nobody of the room at its wheel (x, y, z, heading, pitch, roll, speed...) */ @Volatile var film: FloatArray? = null
    val driverSeat get() = if (film != null) 999 else if (riding) Wire.of(driverWho)?.seat ?: -1 else -1

    /** your shift begins aboard, or ends there (the renderer's): the police launch's rules and clothes, and no launch of your own */ var shift: ((Boolean) -> Unit)? = null
    /** you came off duty: the shift ends as you get off; not to be stopped by the changing of jobs that is part of it */ @Volatile var guest = false; private set; private var turning = false
    /** the end of the shift, or another job, asked for while you are carried: first off the boat */ @Volatile var then: String? = null
    private var hold = 0f; private var going: Crews.Ev.Seat? = null; private var goT = 0f; private var camWas = 0; private var heldSaid = false; private var atSaid = 0f
    // ---- on your feet aboard (core/DeckWalk)
    /** the walk about her deck, null: in your place. Moved by render/CrewScene */ @Volatile var deck: DeckWalk? = null; @Volatile var tapFeet = false; @Volatile var stickX = 0f; @Volatile var stickY = 0f
    /** sitting in the cabin beside the driver (ENTRA, ESCI), else on your feet astern */ @Volatile var seated = false; @Volatile var tapCabin = false; /** on the way in (1) or out (2) */ @Volatile var through = 0
    /** near enough to the cabin's door to go in */ val nearDoor: Boolean get() { val d = deck ?: return !seated; return !d.going && hypot(d.x + 0.95f, d.y) < 1.35f }
    fun inside(who: Int): Boolean = Others.all("cabin")[who]?.firstOrNull() == 1.toByte()
    fun sit(on: Boolean) { seated = on; Others.keep("cabin", byteArrayOf(if (on) 1 else 0)); if (on) RaidRun.aimed = false }
    /** nothing on that wants you in your place */ val mayWalk get() = riding && !(PoliceRun.mineToBoard && PoliceRun.run?.phase?.let { it == Pursuit.Phase.BOARD || it == Pursuit.Phase.CHECK } == true) && walk == null && !RaidRun.busy && !ArmedRun.gunOut
    /** the others on their feet: x y z yaw in their boat's frame, and when it was said */ val decks = java.util.concurrent.ConcurrentHashMap<Int, FloatArray>(); private val deckAt = java.util.concurrent.ConcurrentHashMap<Int, Long>(); private var deckT = 0f; private var deckWired = false
    fun onDeck(who: Int): FloatArray? = decks[who]?.takeIf { System.nanoTime() - (deckAt[who] ?: 0L) < 1_500_000_000L }
    fun tellDeck(dt: Float) { if (!deckWired) { deckWired = true; Others.on("deck") { from, b -> if (b.size == 16) { val q = java.nio.ByteBuffer.wrap(b); val v = FloatArray(4) { q.getFloat() }; if (v.all { it.isFinite() && kotlin.math.abs(it) < 30f }) { decks[from] = v; deckAt[from] = System.nanoTime() } } }; Others.left { decks.remove(it) } }
        val d = deck ?: return; deckT -= dt; if (deckT > 0f || !Others.together) return; deckT = 0.12f; Others.cast("deck", java.nio.ByteBuffer.allocate(16).putFloat(d.x).putFloat(d.y).putFloat(d.z).putFloat(d.yaw).array()) }
    /** how many wait at the door besides the first */ @Volatile var queue = 0; private set
    /** the seats (the room's numbers) of whoever is carried by somebody: none of them has a boat, to look at, to run into, on the map or by name. From the moment the
     *  room gave them the place until a moment after they left it */
    fun carried(): Set<Int> = Crews.carried(Wire.post, Wire.others())
    fun hide(remotes: MutableList<Pair<Int, FloatArray>>) { if (remotes.isEmpty()) return; val c = carried(); val d = driverSeat; if (c.isNotEmpty() || d >= 0) remotes.removeAll { it.first in c || it.first == d } }
    /** the question can be put to you now */
    private fun free() = GameState.black < 0.3f && GameState.jobBlack <= 0f && !GameState.wrecked && !RaidRun.still && walk == null && going == null
    private fun why(w: Int, n: String) = when (w) { Crews.FULL -> "la lancia di $n è piena"; Crews.OFF -> "$n non è più in servizio"; Crews.CARRIED -> "$n è a bordo con un altro collega"; Crews.WRECKED -> "la lancia di $n è fuori uso"; else -> "$n ha rifiutato" }

    /** once a frame, after the others' boats are in, in the menus and indoors too; [all]: everybody's */
    fun tick(dt: Float, boat: Boat, all0: List<Pair<Int, FloatArray>>) {
        val f = film; val all = if (f != null) all0 + (999 to f) else all0; seen = all; val q = crews ?: Crews(Wire.post) { Wire.now() }.also { crews = it }; me = boat
        if (f != null && !riding) { seat = Crew.Seat.GUNNER; driver = "Marco"; board(boat, q) } else if (f == null && filmed && riding) { riding = false; back(boat, "") }; filmed = f != null
        val on = PoliceRun.on
        if (tapAsk != 0) { val w = tapAsk; tapAsk = 0; val c = Wire.of(w); if (c == null) Events.post("NON È PIÙ IN SERVIZIO", Events.WARN, "scegli un altro collega", cooldownMs = 0) else if (GameState.wrecked) Events.post("ASPETTA UN MOMENTO", Events.WARN, "la tua barca è distrutta: chiedi appena sei di nuovo in acqua", cooldownMs = 0) else { q.ask(w); heldSaid = false; Events.post("RICHIESTA INVIATA", Events.INFO, "aspetta che ${c.name} risponda", cooldownMs = 0) } }
        if (tapBack) { tapBack = false; q.back() }
        val can = free(); if (!can) q.hold(); val a = if (can) q.asks.firstOrNull() else null; queue = max(0, q.asks.size - 1); knock = if (a == null) "" else Wire.of(a.who)?.name ?: "Un collega"; knockT = if (a == null) 0f else ((Wire.now() - a.at) / (Crews.ASK_S * 1000)).toFloat()
        if (tapYes || tapNo) { val y = tapYes; tapYes = false; tapNo = false; if (a != null) { if (y && !on) { q.asks.remove(a); q.no(a.who, Crews.OFF) } else q.reply(a, y, Wire.sign, "polizia"); if (y && on) Events.post("BENVENUTO A BORDO", Events.GOOD, knock, cooldownMs = 0); knock = "" } }
        if (!on && going == null && !riding && hold <= 0f && q.own.isNotEmpty()) q.leave()
        for (e in q.tick(dt) { w -> Wire.of(w) != null }) { val n = Wire.of(q.to)?.name ?: "Il collega"; when (e) {
            is Crews.Ev.Asked -> if (!on) q.asks.firstOrNull { it.who == e.who }?.let { q.asks.remove(it); q.no(e.who, Crews.OFF) } else Audio.event(Audio.EV_RADIO, 1f)
            is Crews.Ev.Refused -> Events.post("NON PUOI SALIRE", Events.WARN, why(e.why, n), cooldownMs = 0); Crews.Ev.Silence -> Events.post("NON PUOI SALIRE", Events.WARN, if (Wire.of(q.to) == null) "$n si è scollegato" else "$n non ha risposto", cooldownMs = 0)
            Crews.Ev.Held -> if (!heldSaid) { heldSaid = true; Events.post("UN ATTIMO", Events.INFO, "$n è occupato: risponde appena può", cooldownMs = 0) }
            is Crews.Ev.Seat -> { going = e; goT = 0f }
            is Crews.Ev.Wheel -> { }
            Crews.Ev.Over -> { going?.let { going = null; Events.post("NON PUOI SALIRE", Events.WARN, "$n si è scollegato", cooldownMs = 0) }; if (riding) { riding = false; back(boat, "$driver non c'è più: torni sulla tua barca") } } } }
        // the place is yours: aboard as soon as his boat is known and you can move; if not, you are told, and stay where you are
        going?.let { g -> goT += dt; seat = g.seat; driverWho = g.crew.driver; driver = Wire.of(driverWho)?.name ?: driver; val at = his(all, g.crew.id)
            if (at != null && !GameState.wrecked && GameState.jobBlack <= 0f) { going = null; board(boat, q) }
            else if (goT > 12f) { going = null; hold = 0f; q.leave(); Events.post("NON PUOI SALIRE", Events.WARN, if (GameState.wrecked) "la tua barca è ancora fuori uso" else "la barca di $driver non arriva dal server: riprova", cooldownMs = 0) } }
        if (tapOff) { tapOff = false; if (riding) { riding = false; back(boat, "la tua barca era dove l'avevi lasciata") } }
        then?.let { t -> if (riding) { riding = false; val g = guest; back(boat, ""); if (g && t == "-") then = null } else if (hold <= 0f) { then = null; GameState.jobRequest = t } }
        if (hold > 0f) { hold -= dt; if (hold <= 0f) q.leave() }
        if (tapSeat) { tapSeat = false; Armory.tapSwap = true }
        Wire.crew = if (riding || hold > 0f || going != null) q.id else ""
        if (!riding) walk = null; walk?.let { w -> if (GameState.black < 0.6f) w.step(dt, StationRun.life?.officers?.filter { it.shown }?.map { floatArrayOf(w.site.wx(it.walk.x, it.walk.y), w.site.wy(it.walk.x, it.walk.y)) } ?: emptyList()); if (w.left(boat.x, boat.y) || w.over && seat == Crew.Seat.RADAR) { walk = null; jump = true } else if (w.done) walk = null }
        if (riding) follow(all, boat, dt, q.id); CrewLink.tick(dt)
        // the driver is indoors, or can't be seen: where his launch lies stays known to those aboard
        if (q.own.isNotEmpty() && !riding) { atSaid -= dt; if (StationVisit.on && atSaid <= 0f) { atSaid = 3f; Wire.post.set("crew/${q.own}/at", Post.build { writeFloat(boat.x); writeFloat(boat.y); writeFloat(boat.heading) }, ttl = Crews.GONE_S) } }
        val cards = Wire.others()
        aboard = if (q.own.isEmpty() && !riding) emptyList() else { val i = if (riding) q.id else q.own; q.seats(i).filter { it.value != Wire.me }.map { it.value to it.key } }
        listT -= dt; if (listT <= 0f) { listT = 0.5f; mates = cards.filter { it.role == Role.OFFICER && it.crew.isEmpty() && it.who != Wire.me }.map { c -> val p = all.firstOrNull { it.first == c.seat }?.second; val i = Wire.post.under("crew/").mapNotNull { if (it.topic.count { ch -> ch == '/' } == 1) Crew.read(it.data) else null }.firstOrNull { it.driver == c.who }
            Mate(c.who, c.name, if (p == null) -1f else hypot(p[0] - boat.x, p[1] - boat.y), if (i == null) Crews.SEATS.size else q.free(i.id), if (RaidRun.raids?.cases?.any { !it.over && c.who in it.officers } == true) "in una rapina" else if (c.place.isNotEmpty()) c.place else "in pattuglia") }; asking = if (q.state == Crews.State.ASKED) Wire.of(q.to)?.name ?: "" else "" }
    }
    private val still = FloatArray(14)
    /** where the driver's launch is: as the room says, or as he left it when he went indoors */
    private fun his(all: List<Pair<Int, FloatArray>>, id: String): FloatArray? { val s = driverSeat.let { d -> if (d >= 0) d else Wire.of(driverWho)?.seat ?: -1 }; all.firstOrNull { it.first == s }?.second?.let { return it }
        val b = Wire.post.get("crew/$id/at")?.data ?: return null; return try { java.io.DataInputStream(java.io.ByteArrayInputStream(b)).run { still.fill(0f); still[0] = readFloat(); still[1] = readFloat(); still[3] = readFloat(); still } } catch (e: Exception) { null } }
    /** from where you are into your place on his launch, in one picture: no launch of your own is ever put in the water */
    private fun board(b: Boat, q: Crews) {
        home = floatArrayOf(b.x, b.y, b.heading); camWas = Controls.cameraMode; guest = !PoliceRun.on && film == null; StationVisit.abandon(); Controls.screen = if (Controls.screen == com.blazebaal.venice.ui.Screen.MENU) Controls.screen else com.blazebaal.venice.ui.Screen.NONE
        turning = true; try { if (!PoliceRun.on) shift?.invoke(true) else { if (PoliceRun.run != null || PoliceRun.mission != null) PoliceRun.clear(); StationRun.stop() } } finally { turning = false }
        riding = true; lost = 0f; last = null; jump = true; val at = his(seen, q.id); walk = at?.let { Gangway.at(it[0], it[1], it[3], it[6], StationRun.world) }; Controls.lever = 0f; Controls.cameraMode = 2; RaidRun.arm = Arm.PISTOL; seated = seat == Crew.Seat.RADAR; through = 0; Others.keep("cabin", byteArrayOf(if (seated) 1 else 0)); PoliceRun.boarder = 0; Wire.crew = q.id; follow(seen, b, 0f, q.id)
        Events.post("A BORDO CON ${driver.uppercase()}", Events.GOOD, if (seated) "sei in cabina, accanto a chi guida" else "sei a poppa: entra in cabina quando vuoi", cooldownMs = 0) }
    /** back in your own boat, where it was (or beside it, if something lies there now); the place is given up a moment later, when everybody has seen you gone */
    private fun back(b: Boat, t: String) { CrewLink.left(); PoliceRun.mirrored(null); seated = false; through = 0; Others.keep("cabin", null); val g = guest; guest = false; walk = null; hold = 0.8f; RaidRun.arm = Arm.PISTOL; Controls.lever = 0f; Controls.cameraMode = camWas; if (g) { turning = true; try { shift?.invoke(false) } finally { turning = false } }
        val h = home; home = null; if (h != null) { val p = clear(h); b.x = p[0]; b.y = p[1]; b.heading = h[2]; b.z = 0f; b.pitch = 0f; b.roll = 0f; b.resetMotion(); b.resetWakeContact(); jump = true }; if (t.isNotEmpty()) Events.post("SULLA TUA BARCA", Events.INFO, t.replaceFirstChar { it.lowercase() }, cooldownMs = 0) }
    /** water nobody lies in, as near as can be */
    private fun clear(h: FloatArray): FloatArray { val w = StationRun.world ?: return h; for (r in 0..8) for (k in 0 until (if (r == 0) 1 else 12)) { val x = h[0] + cos(k * 0.5236f) * r * 4f; val y = h[1] + sin(k * 0.5236f) * r * 4f; if (r > 0 && (-2..2).any { i -> w.solid(x + cos(h[2]) * i * 2f, y + sin(h[2]) * i * 2f) > 0.1f }) continue; if ((Obstacles.npc + Obstacles.moored).none { o -> val dx = o[0] - x; val dy = o[1] - y; hypot(dx, dy) < 3f + o[3] * 0.8f }) return floatArrayOf(x, y) }; return h }
    /** his boat is where yours is: the whole picture, the sound and the map go with it */
    private fun follow(all: List<Pair<Int, FloatArray>>, b: Boat, dt: Float, id: String) {
        val s = his(all, id); if (s != null) { last = s; lost = 0f } else lost += dt; val q = last ?: return
        // he was put somewhere else (a new start after a wreck): black for a moment, not a flight over the roofs
        if (dt > 0f && hypot(q[0] - b.x, q[1] - b.y) > 45f) jump = true
        // out of hearing for a moment: it goes on as it went, then lies still
        if (s == null) { val v = if (lost < 1.2f) q[6] else q[6] * exp(-(lost - 1.2f)); q[0] += cos(q[3]) * v * dt; q[1] += sin(q[3]) * v * dt }
        b.x = q[0]; b.y = q[1]; b.z = q[2]; b.porpZ = 0f; b.porpPitch = 0f; b.heading = q[3]; b.pitch = q[4]; b.roll = q[5]; b.surge = q[6]; b.sway = 0f; b.yawRate = 0f; b.vz = 0f; b.pitchRate = 0f; b.rollRate = 0f; b.time += dt
    }
    /** the shift is over (jobs/PoliceRun.stop). Not when it is the shift that begins or ends as you come aboard or get off: that used to give your place away */
    fun stop() { if (turning) return; CrewLink.left(); crews?.leave(); riding = false; going = null; guest = false; hold = 0f; home = null; Wire.crew = "" }
}
