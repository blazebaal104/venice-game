// The city as the control room sees it, and nothing but what is really there: the players in the room and what each is doing, the other patrols of your shift
// (they are boats on the water), the helicopter while one is up, the calls of the shift. Off duty the wall shows the players and is quiet. Only the GL thread
// writes here; the wall's painter reads the lists.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.*

object StationWatch {
    enum class What { /** a patrol of the shift that nobody plays */ PATROL, YOU, HELI, PLAYER }
    /** [id]: a player's number, a patrol's; [more]: what a tap on it tells */
    class Dot(val what: What, val x: Float, val y: Float, val h: Float, val label: String, val hot: Boolean, val doing: Doing.What = Doing.What.POLICE, val inside: Boolean = false, val id: Int = 0, val more: String = "")
    /** [state]: 0 waiting, 1 on their way, 2 there, 3 yours */
    class Call(val label: String, val place: String, val state: Int, val x: Float, val y: Float, val by: String, val secs: Float, val grave: Boolean, val of: PatrolRadio.Incident? = null)
    class Said(val who: String, val text: String, val hour: Float)
    @Volatile var dots: List<Dot> = emptyList(); private set
    @Volatile var calls: List<Call> = emptyList(); private set
    @Volatile var said: List<Said> = emptyList(); private set

    private var exec: java.util.concurrent.ExecutorService? = null; private var way: Future<FloatArray?>? = null; private var planner: RoutePlanner? = null
    private val ev = ArrayList<PatrolRadio.Ev>(); private val ev2 = ArrayList<PatrolRadio.Ev>(); private var listT = 0f
    /** the self-test shows its own players */ @Volatile var test = false
    /** the others on the water, from the renderer: number (its bits), x, y, heading, speed (m/s) */ @Volatile var sailing: List<FloatArray> = emptyList()
    /** who is indoors: number, x, y, the building */ class Indoor(val id: Int, val x: Float, val y: Float, val where: String); @Volatile var indoor: List<Indoor> = emptyList()
    @Volatile var names: Map<Int, String> = emptyMap()

    /** [hear]: who says what on the air, told once each */
    fun tick(dt: Float, world: WorldMap, x: Float, y: Float, hear: (String, String, PatrolRadio.Incident?) -> Unit) {
        val rd = Duty.air()
        listT -= dt; if (rd == null) { calls = emptyList(); if (listT <= 0f) { listT = 0.25f; dots = people(x, y) }; return }
        rd.on = true; rd.busy = Duty.desk == Desk.DISPATCH; rd.night = com.blazebaal.venice.render.DayCycle.night > 0.5f; ev.clear(); rd.update(dt, x, y, ev)
        for (e in ev) if (e is PatrolRadio.Ev.Say && e.who != PatrolRadio.YOU) {
            // put to you by name: but you are in here, so it goes to the others, and nobody holds it against you
            if (e.incident?.asked == true && e.who == PatrolRadio.ROOM) { if (e.incident.state == PatrolRadio.State.OPEN) { say("Centrale", "Centrale a tutte le pattuglie: ${e.incident.text}.", e.incident, hear); ev2.clear(); rd.refuse(e.incident, ev2); for (q in ev2) if (q is PatrolRadio.Ev.Say && q.who != PatrolRadio.YOU) say(q.who, q.text, q.incident, hear) } }
            else say(if (e.who == PatrolRadio.ROOM) "Centrale" else e.who, e.text, e.incident, hear)
        }
        // the ways the patrols ask for
        rd.want?.let { q -> if (way == null) { val ex = exec ?: Executors.newSingleThreadExecutor { r -> Thread(r, "station-watch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }.also { exec = it }; way = ex.submit<FloatArray?> { try { (planner ?: RoutePlanner(world).also { planner = it }).routeFit(q[0], q[1], q[2], q[3], 2.65f, 2.45f) } catch (t: Throwable) { null } } } }
        way?.let { if (it.isDone) { rd.route(try { it.get() } catch (e: Exception) { null }); way = null } }
        if (listT <= 0f) { listT = 0.25f
            dots = people(x, y) + rd.patrols.map { p -> val j = p.job; Dot(What.PATROL, p.x, p.y, p.h, "P${p.n}", p.siren, id = p.n, more = p.name + (if (j == null) " · in perlustrazione" else if (j.state == PatrolRadio.State.THERE) " · sul posto: ${j.label.lowercase()}, ${j.at.name}" else " · in arrivo: ${j.label.lowercase()}, ${j.at.name}")) }
            calls = rd.incidents.filter { it.state != PatrolRadio.State.CLOSED }.map { i -> Call(i.label, i.at.name, when (i.state) { PatrolRadio.State.OPEN -> 0; PatrolRadio.State.TAKEN -> 1; PatrolRadio.State.THERE -> 2; else -> 3 }, i.at.cx, i.at.cy, i.who.ifEmpty { i.by?.let { "P${it.n}" } ?: if (i.state == PatrolRadio.State.YOURS) "TU" else "" }, i.t, i.urgency == PatrolRadio.Urgency.NOW, i) } + raids() }
    }
    /** the robberies everybody in the room plays (core/net/Raids), where their boat is by now */
    private fun raids(): List<Call> = RaidRun.raids?.cases?.toList()?.mapNotNull { k -> val i = k.inc ?: return@mapNotNull null; if (k.over || k.raid?.stage == Raid.Stage.CLOSED) null else { val b = k.raid?.craft?.firstOrNull { !it.police }?.boat; val n = k.officers.size
        Call(if ((k.raid?.stage ?: Raid.Stage.LOADING) >= Raid.Stage.STOPPED) "Rapinatori fermati" else "Rapina in corso", i.place, if (n == 0) 0 else 2, b?.x ?: i.x, b?.y ?: i.y, if (n == 0) "" else if (n == 1) "1 agente" else "$n agenti", ((com.blazebaal.venice.core.net.Wire.now() - i.since) / 1000.0).toFloat(), true) } } ?: emptyList()
    private fun say(who: String, text: String, i: PatrolRadio.Incident?, hear: (String, String, PatrolRadio.Incident?) -> Unit) { said = (said + Said(who, text, com.blazebaal.venice.render.DayCycle.hour)).takeLast(12); hear(who, text, i) }
    /** the players, you among them, each with what he does; the helicopter while there is one */
    private fun people(x: Float, y: Float): List<Dot> {
        val l = ArrayList<Dot>(); val d = Others.all("who").mapValues { Doing.of(it.value) }; val duty = Doing.job(JobBook.active)
        l.add(Dot(What.YOU, x, y, 0f, "TU", false, duty, true, Others.me, "Tu · ${duty.label} · in stazione"))
        for (q in sailing) { val id = q[0].toRawBits(); val w = d[id]; val n = names[id] ?: "Giocatore"; l.add(Dot(What.PLAYER, q[1], q[2], q[3], n, w?.hot == true, w?.what ?: Doing.What.FREE, false, id, "$n · ${(w?.what ?: Doing.What.FREE).label} · ${(abs(q[4]) * 3.6f).roundToInt()} km/h")) }
        for (q in indoor) { val w = d[q.id]; val n = names[q.id] ?: "Giocatore"; l.add(Dot(What.PLAYER, q.x, q.y, 0f, n, false, w?.what ?: Doing.What.FREE, true, q.id, "$n · ${(w?.what ?: Doing.What.FREE).label} · dentro: ${q.where}")) }
        HeliOps.heli?.let { h -> l.add(Dot(What.HELI, h.x, h.y, h.yaw, "FALCO 1", true, more = "Falco 1 · ${hypot(h.vx, h.vy).let { (it * 3.6f).roundToInt() }} km/h, quota ${h.z.roundToInt()} m")) }
        if (HeliOps.heli == null) Duty.falco?.let { h -> l.add(Dot(What.HELI, h[0], h[1], h[2], "FALCO 1", true, more = "Falco 1 · in volo, guidato dalla centrale")) }
        return l
    }
    /** out of the station: the way being looked for is forgotten */
    fun end() { way?.cancel(false); way = null; exec?.shutdownNow(); exec = null; planner = null; dots = emptyList(); calls = emptyList(); said = emptyList() }
}
