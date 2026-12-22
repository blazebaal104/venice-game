// The water ambulance in the running game: starts and ends the shift, finds the calls on a worker, feeds core/Ambulance the
// boat, turns its events into banners, sounds and money, dresses the people and tells the HUD and the renderer what to show.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import kotlin.math.*
import kotlin.math.hypot

object AmbulanceRun {
    const val ID = "ambulanza"
    @Volatile var run: Ambulance? = null; private set
    val on get() = run != null && JobBook.active == ID
    /** taps of the HUD, taken on the game's thread */
    @Volatile var moorTap = false; @Volatile var acceptTap = false; @Volatile var closeTap = false; @Volatile var sirenTap = false; @Volatile var hurry = false; @Volatile var kitTap = -1
    /** the radio on the dash: off, the voices are only words */
    @Volatile var radioOn = true
    /** the dispatcher or the driver is on the air (s left): the handset light, the hand on the button */
    var airT = 0f; private set; var airMe = false; private set
    val beaconsOn get() = on && run?.beacons == true
    /** what went wrong in the HUD (its own thread): the next tick ends the shift with it */
    @Volatile var hudFault: Throwable? = null
    val sirenOn get() = on && run?.sirenOn == true
    /** codes of the people (core/Look): the paramedic of this shift, the one more of the medical ladder, this call's */
    var para = ""; private set; var nurse = ""; private set; var doctorAboard = ""; private set; var patient = ""; private set
    val kin = arrayOf("", ""); val doctors = arrayOf("", "")
    private val def get() = JobBook.AMBULANCE

    // ---- who they are
    private val SCRUBS = JobRules.Uniform(0, 5, 2, 5); private val COAT = JobRules.Uniform(4, 1, 2, 4)
    private fun someone(r: java.util.Random, female: Boolean? = null, dress: JobRules.Uniform? = null): String {
        val mine = try { Look.decode(com.blazebaal.venice.ui.Settings.character)?.preset } catch (e: Exception) { null }
        var l = Look.random(r); var n = 0
        while (n++ < 60 && (l.preset == mine || female != null && Presets.byId(l.preset).female != female || dress != null && !Presets.byId(l.preset).canClothes)) l = Look.random(r)
        return (dress?.on(l) ?: l).encode()
    }

    fun start(world: WorldMap) {
        pending?.cancel(true); pending = null; retry = 0f; hudFault = null; moorTap = false; acceptTap = false; closeTap = false; sirenTap = false; hurry = false; kitTap = -1; radioOn = true; airT = 0f;
        val r = java.util.Random(); val u = JobRules.uniforms[ID]
        para = someone(r, null, u); nurse = someone(r, null, SCRUBS); doctorAboard = someone(r, null, COAT); for (i in 0..1) doctors[i] = someone(r, null, if (i == 0) COAT else SCRUBS)
        run = Ambulance(world, System.nanoTime()); JobBook.active = ID
        Events.post("TURNO INIZIATO: IDROAMBULANZA", Events.GOOD, "resta in ascolto, arriva una chiamata", cooldownMs = 0)
        radio("Centrale 118, prova radio. Idroambulanza, siete operativi.", false)
    }
    fun stop() {
        run?.stop(); run = null; airT = 0f; pending?.cancel(true); pending = null; hurry = false
        if (JobBook.active == ID) JobBook.active = null
    }

    private fun radio(t: String, me: Boolean) {
        // (no voice for now: the phone's own reads like a machine. The words, and the radio's click)
        if (radioOn) Audio.event(Audio.EV_RADIO, if (me) 0.5f else 1f)
        airT = 1.2f + t.length * 0.055f; airMe = me; if (t.isEmpty()) return
        Events.post(t, android.graphics.Color.rgb(255, 214, 150), if (me) "Tu, alla radio" else "Centrale 118", cooldownMs = 0L, life = 4200L, speech = true)
    }

    /** once a frame. [yawRate] with the speed gives the sideways push of the turns */
    fun tick(dt: Float, x: Float, y: Float, h: Float, v: Float, yawRate: Float, impact: Float, slam: Float, world: WorldMap) {
        val r = run; if (r == null || !on) return
        r.levels = JobBook.total(def); r.careLevel = JobBook.lv(def, 1); r.softLevel = JobBook.lv(def, 2)
        if (r.phase == Ambulance.Phase.IDLE) order(r, world, x, y, dt)
        if (acceptTap) { acceptTap = false; r.accept() }
        if (closeTap) { closeTap = false; r.close() }
        airT = max(0f, airT - dt)
        // one key, like the real control box: lights and siren, the lights alone, off
        if (sirenTap) { sirenTap = false; if (!r.beacons) r.siren = true else if (r.siren) r.siren = false else r.beacons = false }
        if (kitTap >= 0) { r.choose(kitTap); kitTap = -1 }
        r.hurry = hurry
        if (moorTap) { moorTap = false; if (r.moor(x, y, h)) GameState.clearWaypoint() }
        val was = r.phase
        for (e in r.update(dt, x, y, h, v, v * yawRate, impact, slam)) when (e) {
            is Ambulance.Ev.Info -> Events.post(e.text.uppercase(), if (e.good) Events.GOOD else Events.WARN, e.sub, cooldownMs = 0)
            is Ambulance.Ev.Say -> Events.post(e.text, android.graphics.Color.WHITE, "Soccorritore", cooldownMs = 0L, life = 3600L, speech = true)
            is Ambulance.Ev.Radio -> radio(e.text, e.me)
            is Ambulance.Ev.Doors -> Audio.event(Audio.EV_DOCK, 0.4f, x, y)
            is Ambulance.Ev.Dock -> when (e.kind) {
                0 -> Audio.event(Audio.EV_DOCK, 1f, x, y)
                1 -> { Audio.event(Audio.EV_DOCK, 1f, x, y); Audio.event(Audio.EV_SCRAPE, 0.7f, x, y); Events.post("ORMEGGIO BRUSCO", Events.WARN, if (r.loaded) "il paziente ne risente" else "entra piano e parallelo alla riva", cooldownMs = 0) }
                else -> Audio.event(Audio.EV_DEPART, 1f, x, y)
            }
            is Ambulance.Ev.Paid -> { Jobs.credit(e.eur); JobStats.task(ID, e.eur, e.stars.toFloat()); Events.post("PAGATO € ${String.format(java.util.Locale.ITALY, "%.2f", e.eur)}", Events.GOOD, "paziente affidato ai medici", cooldownMs = 0) }
        }
        // the doctors come out as you get near (or once the place of the rescue is far behind)
        if (r.phase == Ambulance.Phase.TO_HOSPITAL) { val b = r.call?.trip?.b; if (b != null && (hypot(b.cx - x, b.cy - y) < 220f || !r.berth[0].isNaN() && hypot(r.berth[0] - x, r.berth[1] - y) > 170f)) r.hospitalNear() }
        if (r.phase != was || !GameState.hasWaypoint()) r.target?.let { t -> if (r.driving || r.phase == Ambulance.Phase.CALL) GameState.jobWaypoint(t.cx, t.cy, if (r.loaded) "Pronto soccorso" else "Paziente, ${t.name}") }
    }

    // ---- the next call: the fondamente near enough and wide enough, then the ways by water (core/JobTrips)
    private val exec = java.util.concurrent.Executors.newSingleThreadExecutor { q -> Thread(q, "ambulance-calls").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private var pending: java.util.concurrent.Future<JobTrip?>? = null; private var planner: RoutePlanner? = null; private var retry = 0f
    private fun order(r: Ambulance, world: WorldMap, x: Float, y: Float, dt: Float) {
        val f = pending
        if (f == null) {
            retry -= dt; if (retry > 0f) return
            val pts = JobPoints.points ?: return; val pl = planner ?: RoutePlanner(world).also { planner = it }
            pending = exec.submit<JobTrip?> { try { find(pts, world, pl, x, y) } catch (t: Throwable) { android.util.Log.e("Venice", "ambulance call", t); null } }
        } else if (f.isDone) {
            pending = null; val t = try { f.get() } catch (e: Exception) { null }
            if (t != null) {
                r.assign(t); val c = r.call!!; val q = java.util.Random(c.seed); patient = someone(q, c.female); for (i in 0..1) kin[i] = someone(q)
                Audio.ui(); GameState.jobWaypoint(t.a.cx, t.a.cy, "Paziente, ${t.a.name}")
            } else { retry = 5f; Events.post("NESSUNA CHIAMATA IN ZONA", Events.INFO, "spostati verso il centro", cooldownMs = 20000) }
        }
    }
    private fun find(pts: List<CallPoint>, world: WorldMap, pl: RoutePlanner, x: Float, y: Float): JobTrip? {
        val far = JobRules.ranges.getValue(ID).max; val hs = pts.first { it.name == "Ospedale" }; val rnd = java.util.Random()
        val near = pts.filter { it.kind == 0 && hypot(it.cx - x, it.cy - y) < far }.toMutableList(); java.util.Collections.shuffle(near, rnd)
        val ok = ArrayList<CallPoint>(); for (p in near) { if (Thread.currentThread().isInterrupted) return null; AmbPlaces.fit(p, world)?.let { ok.add(it) }; if (ok.size >= 18) break }
        return JobTrips.pick(ID, ok + hs, emptyList(), listOf("Ospedale"), x, y, pl, rnd)
    }

    /** the banner's words (jobs/Banner) */
    fun banner(): Banner? {
        val r = run ?: return null; val c = r.call; val col = c?.code?.color ?: Banners.colors.getValue(ID); val icon = Banners.icons.getValue(ID)
        fun clock(s: Float) = (if (s < 0f) "+" else "") + String.format(java.util.Locale.ROOT, "%d:%02d", (abs(s) / 60).toInt(), (abs(s) % 60).toInt())
        fun b(what: String, place: String = "", way: Boolean = false, meter: Float = Float.NaN, mt: String = "", good: Boolean = true, side: String = "") = Banner(icon, col, "IDROAMBULANZA", what, place, way && GameState.hasWaypoint(), meter, mt, good, side)
        val s = r.state
        return when (r.phase) {
            Ambulance.Phase.IDLE -> b("In attesa di una chiamata")
            Ambulance.Phase.CALL -> b("Nuova chiamata", "Indirizzo: ${c!!.address}", true, side = clock(r.left))
            Ambulance.Phase.TO_PATIENT -> b(if (r.canMoor) "Accosta e ormeggia" else "Raggiungi il paziente", "${c!!.patient} · ${c.address}", true, side = clock(r.left))
            Ambulance.Phase.MOOR_A -> b("Ormeggio in corso", "${c!!.patient} · ${c.address}")
            Ambulance.Phase.RESCUE -> b(r.scene?.step?.invoke(r.t) ?: "", "${c!!.patient} · ${c.address}")
            Ambulance.Phase.TO_HOSPITAL -> b(if (r.canMoor) "Accosta e ormeggia" else "Porta il paziente in ospedale, senza scossoni", "Pronto soccorso, Ospedale Civile", true, s!!.condition / 100f, "Paziente ${s.word}", s.condition > 40f, clock(r.left))
            Ambulance.Phase.MOOR_B -> b("Ormeggio in corso", "Pronto soccorso, Ospedale Civile")
            Ambulance.Phase.HANDOVER -> b(r.scene?.step?.invoke(r.t) ?: "", "Pronto soccorso, Ospedale Civile")
            Ambulance.Phase.RESULT -> b("Paziente affidato ai medici", "Pronto soccorso, Ospedale Civile")
        }
    }
    /** where the camera would like to look from during a scene (radians round the boat), NaN: wherever it is */
    fun view(): Float { val r = run ?: return Float.NaN; return if (on && (r.phase == Ambulance.Phase.RESCUE || r.phase == Ambulance.Phase.HANDOVER)) r.side * 0.95f else Float.NaN }
}
