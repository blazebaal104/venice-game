// The city as the control room sees it while you are in a station: the other patrols go on sailing, calls come in and are given out (core/PatrolRadio, the same
// one as on the water: on duty it is your own shift's, off duty one of its own). Only the GL thread writes here; the wall's painter reads the lists.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.*

object StationWatch {
    enum class What { PATROL, YOU, HELI }
    class Dot(val what: What, val x: Float, val y: Float, val h: Float, val label: String, val hot: Boolean)
    /** [state]: 0 waiting, 1 on their way, 2 there, 3 yours */
    class Call(val label: String, val place: String, val state: Int, val x: Float, val y: Float, val by: String, val secs: Float, val grave: Boolean)
    class Said(val who: String, val text: String, val hour: Float)
    @Volatile var dots: List<Dot> = emptyList(); private set
    @Volatile var calls: List<Call> = emptyList(); private set
    @Volatile var said: List<Said> = emptyList(); private set

    private var own: PatrolRadio? = null; private var exec: java.util.concurrent.ExecutorService? = null; private var way: Future<FloatArray?>? = null; private var planner: RoutePlanner? = null
    private val ev = ArrayList<PatrolRadio.Ev>(); private val ev2 = ArrayList<PatrolRadio.Ev>(); private var listT = 0f
    // Falco, when it isn't over somebody in earnest: it lifts off for the gravest calls, looks at them from above and goes home
    private val pad = floatArrayOf(2950f, 260f); private val fly = floatArrayOf(2950f, 260f, 0f); private var target: PatrolRadio.Incident? = null; private var over = 0f; private var up = false

    /** [hear]: who says what on the air, told once each */
    fun tick(dt: Float, world: WorldMap, x: Float, y: Float, hear: (String, String, PatrolRadio.Incident?) -> Unit) {
        val rd = (if (PoliceRun.on) PoliceRun.radio else null) ?: own ?: PatrolRadio((JobPoints.points ?: return).filter { it.name.isNotBlank() }, System.nanoTime()).also { it.begin(x, y); own = it; repeat(3) { _ -> it.happen(x, y, asked = false) } }
        rd.on = true; rd.busy = false; rd.night = com.blazebaal.venice.render.DayCycle.night > 0.5f; ev.clear(); rd.update(dt, x, y, ev)
        for (e in ev) if (e is PatrolRadio.Ev.Say && e.who != PatrolRadio.YOU) {
            // put to you by name: but you are in here, so it goes to the others, and nobody holds it against you
            if (e.incident?.asked == true && e.who == PatrolRadio.ROOM) { if (e.incident.state == PatrolRadio.State.OPEN) { say("Centrale", "Centrale a tutte le pattuglie: ${e.incident.text}.", e.incident, hear); ev2.clear(); rd.refuse(e.incident, ev2); for (q in ev2) if (q is PatrolRadio.Ev.Say && q.who != PatrolRadio.YOU) say(q.who, q.text, q.incident, hear) } }
            else say(if (e.who == PatrolRadio.ROOM) "Centrale" else e.who, e.text, e.incident, hear)
        }
        // the ways the patrols ask for
        rd.want?.let { q -> if (way == null) { val ex = exec ?: Executors.newSingleThreadExecutor { r -> Thread(r, "station-watch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }.also { exec = it }; way = ex.submit<FloatArray?> { try { (planner ?: RoutePlanner(world).also { planner = it }).routeFit(q[0], q[1], q[2], q[3], 2.65f, 2.45f) } catch (t: Throwable) { null } } } }
        way?.let { if (it.isDone) { rd.route(try { it.get() } catch (e: Exception) { null }); way = null } }
        falco(dt, rd)
        listT -= dt; if (listT <= 0f) { listT = 0.25f
            val l = ArrayList<Dot>(); for (p in rd.patrols) l.add(Dot(What.PATROL, p.x, p.y, p.h, "P${p.n}", p.siren)); l.add(Dot(What.YOU, x, y, 0f, "P1", false))
            val h = HeliOps.heli; if (h != null) l.add(Dot(What.HELI, h.x, h.y, h.yaw, "FALCO 1", true)) else l.add(Dot(What.HELI, fly[0], fly[1], fly[2], if (up) "FALCO 1" else "FALCO 1 · a terra", up)); dots = l
            calls = rd.incidents.filter { it.state != PatrolRadio.State.CLOSED }.map { i -> Call(i.kind.label, i.at.name, when (i.state) { PatrolRadio.State.OPEN -> 0; PatrolRadio.State.TAKEN -> 1; PatrolRadio.State.THERE -> 2; else -> 3 }, i.at.cx, i.at.cy, i.by?.let { "P${it.n}" } ?: if (i.state == PatrolRadio.State.YOURS) "P1" else "", i.t, i.kind.urgency == PatrolRadio.Urgency.NOW) } }
    }
    private fun say(who: String, text: String, i: PatrolRadio.Incident?, hear: (String, String, PatrolRadio.Incident?) -> Unit) { said = (said + Said(who, text, com.blazebaal.venice.render.DayCycle.hour)).takeLast(12); hear(who, text, i) }
    private fun falco(dt: Float, rd: PatrolRadio) {
        if (HeliOps.heli != null) return
        val g = target; if (g == null || g.state == PatrolRadio.State.CLOSED || over > 45f) { target = null; over = 0f; if (g == null) rd.incidents.firstOrNull { it.kind.urgency == PatrolRadio.Urgency.NOW && it.state == PatrolRadio.State.TAKEN && it.t < 30f }?.let { target = it } }
        val tx = target?.at?.cx ?: pad[0]; val ty = target?.at?.cy ?: pad[1]; val dx = tx - fly[0]; val dy = ty - fly[1]; val d = hypot(dx, dy); up = d > 30f || target != null
        if (d > 30f) { fly[0] += dx / d * 42f * dt; fly[1] += dy / d * 42f * dt; fly[2] = atan2(dy, dx) } else if (target != null) { over += dt; fly[2] += dt * 0.6f }
    }
    /** out of the station: the off-duty city is forgotten, the way being looked for too */
    fun end() { own = null; way?.cancel(false); way = null; exec?.shutdownNow(); exec = null; planner = null; target = null; over = 0f; dots = emptyList(); calls = emptyList(); said = emptyList() }
}
