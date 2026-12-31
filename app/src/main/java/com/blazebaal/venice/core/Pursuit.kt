// One police call from the radio to the end of it. The boat it is about is a real one: the player's own physics
// (core/Boat) with somebody at its wheel (core/Pilot), so it is as fast as the call says, takes the canals, brakes for the
// bends or gets them wrong, and hits what you would hit.
//   SPOT     it goes about its business and doesn't know yet (speed check: hold it in the laser first)
//   ORDER    "Accosta!": a second or two while the driver looks back and makes up their mind
//   FLEE     the chase. Two meters: [arrest] fills as the driver loses heart (you close by, in sight, siren and searchlight
//            on, the way blocked, the engine hurt), [escape] as they get away (too far, or out of sight behind the houses)
//   YIELD    hands up, it slows to a stop      STOPPED  come alongside       BOARD  your boat is brought in, the line goes over
//   TOW      (somebody broken down) the line made fast astern of you: bring it to the quay, gently
//   CHECK    the papers: read them and decide  LEAVE    cast off; it is taken to the nearest quay   DONE / LOST
// Pure logic: jobs/PoliceRun puts it in the game, the logic tests sail it on the real map.
package com.blazebaal.venice.core

import kotlin.math.*

class Pursuit(val world: WorldMap, val call: PoliceCall, private val points: List<CallPoint> = emptyList()) {
    enum class Phase { SPOT, ORDER, FLEE, YIELD, STOPPED, BOARD, CHECK, TOW, LEAVE, DONE, LOST }
    sealed class Ev {
        /** somebody speaks: the officer, the suspect, the radio */
        class Say(val who: String, val text: String) : Ev()
        class Info(val text: String, val sub: String = "", val good: Boolean = true) : Ev()
        class Crate(val x: Float, val y: Float) : Ev()
        /** the two boats touched, or it hit something (m/s) */
        class Bump(val speed: Float, val police: Boolean) : Ev()
        class Moor(val kind: Int) : Ev()
        class Paid(val eur: Float, val stars: Int, val line: String) : Ev()
        class Lost(val why: String) : Ev()
    }
    class Crate(var x: Float, var y: Float, val vx: Float, val vy: Float, val yaw: Float) { var t = 0f; var got = false }

    val rule = JobRules.boats["polizia"]
    /** the ladders: equipment 0..5 (how far you see, how soon they give up), all levels together (pay) */
    var gear = 0; var levels = 0
    var siren = true; var lamp = true
    val boat = Boat(0f, 0f, 0f)
    val pilot = Pilot(world)
    private val rnd = java.util.Random(call.seed xor 0x51f15eL)
    var phase = Phase.SPOT; private set
    var phaseT = 0f; private set
    var arrest = 0f; private set
    var escape = 0f; private set
    /** the laser's hold on it (speed check) and what it read, km/h */
    var laser = 0f; private set; var measured = 0f; private set
    var dist = 999f; private set
    var seen = false; private set
    /** held in the police helicopter's light (jobs/HeliOps): it can't slip away, and it knows */
    var skyLit = false
    /** they are armed (core/Armed): no giving up from the pressure alone, it ends when the motor does */
    var armed: Armed? = null
    /** what Armed does to the boat: the motor worse and worse, gone, the boat at rest where it drifted to */
    fun maim(k: Float) { engine = k; tune(); if (k < 0.6f && coughT <= 0f && rnd.nextFloat() < (0.6f - k) * 0.03f) { slip = 2; slipT = 0.9f; coughT = 0.45f + 0.5f * (0.6f - k) } }
    fun burst() { engine = 0f; duck = 1f; pilot.offset = 0f; pilot.nerveK = 1f; burstT = 0f }
    private var burstT = -1f
    fun freeze() { boat.surge = 0f; sx = boat.x; sy = boat.y; sh = boat.heading; go(Phase.STOPPED) }
    /** Armed is done with it: closed, towed away by the others */
    /** its boat and its people go on in a robbery's (core/Raid.caught): nothing of it is to be drawn any more */ @Volatile var adopted = false
    fun close(eur: Float, stars: Int, line: String, ev: MutableList<Ev>) { ev.add(Ev.Paid(eur, stars, line)); docked = true; go(Phase.DONE) }
    /** 1 sound .. 0 the engine is finished */
    var engine = 1f; private set
    /** seconds of the chase itself */
    var clock = 0f; private set
    /** hits harder than they need be, crates in the water and picked up */
    var rough = 0; private set
    val crates = ArrayList<Crate>()
    val got get() = crates.count { it.got }
    /** for the picture of the driver: how far they look back (rad), crouch (0..1), hold their hands up (0..1) */
    var lookBack = 0f; private set; var duck = 0f; private set; var hands = 0f; private set
    val reach get() = 260f + 45f * gear
    /** somebody aboard has measured it with the laser in his hand */ fun measure(kmh: Float, ev: MutableList<Ev>) { if (call.kind != PoliceCall.Kind.SPEED || measured > 0f || kmh <= 0f) return; laser = 1f; measured = max(kmh, call.cruise * 0.9f * 3.6f); ev.add(Ev.Info("${measured.roundToInt()} KM/H", "limite 20: ordinagli di accostare")) }
    val laserReach get() = 130f + 18f * gear
    init { boat.hitL = call.model.lengthM / 5.5f; boat.hitB = call.model.beamM / 1.8f }
    private var lookT = 0f; private var tryT = 2f; private var slipT = 0f; /** a mistake at the wheel: 1 it brakes too late, 2 the engine dies */ var slip = 0; private set; private var coughT = 0f; private var feintT = 0f; private var feint = 0f
    private var blockT = 0f; private var far = 0f; private var warned = false; private var hushT = 0f
    private var toCall = 0f
    private val out = FloatArray(3)
    val top = call.topKmh / 3.6f

    /** a way to be found, off the render thread: from x, y to x, y; hand it to [route] (null: there is none) */
    @Volatile var want: FloatArray? = null; private set
    private var wantNext = false; private var tries = 0

    /** the boat put on the water at (x, y), [metres] by water from the police */
    fun begin(x: Float, y: Float, h: Float, metres: Float, towTo: CallPoint? = null) {
        boat.x = x; boat.y = y; boat.heading = h; toCall = metres
        tune(); phase = Phase.SPOT; phaseT = 0f
        if (call.kind.help) {
            // where it is to be brought: a quay not too near and not too far
            engine = 0.3f; sx = x; sy = y; sh = h
            tow = towTo
        } else ask(x, y, 0f, 0f, false)
    }
    private fun tune() {
        boat.topK = top / Boat.TOP_SPEED * (0.42f + 0.58f * engine)
        val ph = BoatModels.physicsOf(call.model)
        boat.thrustK = max(0.85f, ph.thrustK) * (0.5f + 0.5f * engine); boat.turnK = ph.turnK.coerceIn(0.9f, 1.2f)
    }

    // ---------------------------------------------------------------- where to
    /** somewhere to run to from (x, y): away from (px, py), 600 to 1,500 m off, on the water */
    private fun ask(x: Float, y: Float, px: Float, py: Float, away: Boolean) {
        wantNext = pilot.route != null && hypot(pilot.endX() - x, pilot.endY() - y) < 1f
        val a0 = if (away) atan2(y - py, x - px) else rnd.nextFloat() * 6.283f
        for (k in 0 until 60) {
            val spread = if (away) 1.1f + k * 0.05f else 3.1f
            val a = a0 + (rnd.nextFloat() - 0.5f) * 2f * spread
            val d = (600f + 900f * rnd.nextFloat()) * (if (k > 30) 0.6f else 1f)
            val tx = x + cos(a) * d; val ty = y + sin(a) * d
            if (!inMap(tx, ty) || !roomy(tx, ty, if (away && k < 26) 38f else 7f)) continue
            want = floatArrayOf(x, y, tx, ty); return
        }
        want = floatArrayOf(x, y, -330f, 380f)
    }
    private fun inMap(x: Float, y: Float): Boolean { val (tx, ty) = world.tileCoords(x, y); return tx > 2 && ty > 2 && tx < world.map.tilesX - 3 && ty < world.map.tilesY - 3 && world.map.hasTile(tx, ty) }
    private fun roomy(x: Float, y: Float, r: Float): Boolean {
        if (world.solid(x, y) > 0.2f || world.marsh(x, y) > 0.3f) return false
        for (k in 0 until 8) { val a = k * PI.toFloat() / 4f; if (world.solid(x + cos(a) * r, y + sin(a) * r) > 0.3f) return false }
        return true
    }
    fun route(r: FloatArray?) {
        want = null
        if (r == null || r.size < 4) { tries++; return }
        tries = 0
        if (wantNext) pilot.append(r) else pilot.follow(r)
    }

    // ---------------------------------------------------------------- one frame
    private val box = floatArrayOf(0f, 0f, 0f, call.model.lengthM * 0.48f, call.model.beamM * 0.47f, 5f, 0f, 0f)
    private val policeBox = floatArrayOf(0f, 0f, 0f, 4.3f, 1.27f, 5f, 0f, 0f)
    private val boxL = listOf(box); private val policeL = listOf(policeBox)
    /** its hull for the player's collisions (Boat.others) */
    fun boxes(): List<FloatArray> = if (phase >= Phase.BOARD) emptyList() else boxL

    /** [px], [py], [ph], [pv]: the police boat; [steps]: physics steps in this frame */
    fun update(dt: Float, px: Float, py: Float, ph: Float, pv: Float, ev: MutableList<Ev>, steps: Int = 2) {
        if (dt <= 0f) return
        phaseT += dt; hushT -= dt
        val b = boat
        dist = hypot(b.x - px, b.y - py)
        lookT -= dt; if (lookT <= 0f) { lookT = 0.2f; seen = dist < 700f && Pilot.sees(world, px, py, b.x, b.y) }
        policeBox[0] = px; policeBox[1] = py; policeBox[2] = ph; policeBox[6] = cos(ph) * pv; policeBox[7] = sin(ph) * pv
        for (c in crates) if (!c.got) {
            c.t += dt; val k = exp(-c.t * 1.4f); c.x += c.vx * k * dt; c.y += c.vy * k * dt
            if (c.t > 1.2f && hypot(c.x - px, c.y - py) < 4.2f && abs(pv) < 8f) { c.got = true; ev.add(Ev.Info("CASSA RECUPERATA", "$got su ${crates.size}")) }
        }
        when (phase) {
            Phase.SPOT -> if (call.kind.help) adrift(dt, ev) else spot(dt, px, py, ph, pv, ev)
            Phase.TOW -> towed(dt, px, py, ph, pv, ev)
            Phase.ORDER -> order(dt, px, py, ev)
            Phase.FLEE -> flee(dt, px, py, ph, pv, ev)
            Phase.YIELD -> yields(dt, ev)
            Phase.STOPPED -> { hold(dt); val z = if (armed != null) null else call.citizen
                // stopped, and then not: as you come up they open it again
                if (z != null && z.reaction == Citizen.Reaction.STOPS_THEN_BOLTS && !bolted && dist < 17f && phaseT > 2f) { bolted = true; ev.add(Ev.Say(z.name, line("flee"))); run(ev); return }
                if (dist > 220f && armed == null) lose("Ti sei allontanato e se n'è andata", ev) }
            Phase.BOARD -> board(dt, ev)
            Phase.CHECK -> { hold(dt); if (!overboard && !walking) check?.update(dt) }
            Phase.LEAVE -> leave(dt)
            Phase.DONE, Phase.LOST -> leave(dt)
        }
        if ((phase < Phase.STOPPED || phase > Phase.TOW) && !(call.kind.help && phase == Phase.SPOT)) sail(dt, steps, ev)
        box[0] = b.x; box[1] = b.y; box[2] = b.heading; box[6] = cos(b.heading) * b.surge; box[7] = sin(b.heading) * b.surge
        val hu = if (call.kind.help) (if (phase <= Phase.STOPPED && dist < 130f) 0.5f + 0.5f * sin(phaseT * 5f) else 0f) else if (armed == null && (phase == Phase.YIELD || phase == Phase.STOPPED)) 1f else 0f
        hands += (hu - hands) * min(1f, dt * 4f)
        duck = max(0f, duck - dt * 0.8f)
    }
    private fun go(p: Phase) { phase = p; phaseT = 0f }
    /** on a friend's phone, between one word of the driver's and the next: only time goes by */
    fun drift(dt: Float) { phaseT += dt; for (c in crates) { c.t += dt; if (!c.got) { val k = exp(-c.t * 1.4f); c.x += c.vx * k * dt; c.y += c.vy * k * dt } }; check?.drift(dt) }
    /** a word over the loudspeaker while they run: their heart sinks a little, not twice in a few seconds */
    fun hail() { if (phase == Phase.FLEE && clock - hailed > 6f) { hailed = clock; arrest = min(1f, arrest + 0.05f) } }
    private var hailed = -9f

    private var thr = 0f
    private var goal = 0f
    /** a bow lifts when the throttle opens, it doesn't rear up */
    private fun calm() { boat.pitch = boat.pitch.coerceIn(-0.10f, 0.14f) }
    private fun sail(dt: Float, steps: Int, ev: MutableList<Ev>) {
        calm()
        val b = boat
        val chased = phase == Phase.FLEE
        b.others = if (phase == Phase.DONE || phase == Phase.LEAVE) emptyList() else policeL; pilot.extra = b.others
        val more = pilot.drive(dt, b, goal)
        // the next leg is asked for well before this one runs out
        if (want == null && tries < 12 && (phase <= Phase.FLEE || phase == Phase.LOST)) {
            if (!more || pilot.route == null) ask(b.x, b.y, policeBox[0], policeBox[1], chased)
            else if (pilot.left(b.x, b.y) < 120f + abs(b.surge) * 11f) ask(pilot.endX(), pilot.endY(), policeBox[0], policeBox[1], chased)
        } else if (tries >= 12) { tries = 0; pilot.follow(null) }
        thr = if (coughT > 0f) 0f else pilot.throttle
        for (k in 0 until steps) b.update(dt / steps, thr, pilot.steer, world)
        if (b.impact > 0f) {
            val hit = b.impact; b.impact = 0f
            val byPolice = b.impactKind >= 10 && hypot(b.x - policeBox[0], b.y - policeBox[1]) < 11f
            ev.add(Ev.Bump(hit, byPolice))
            if (chased) { if (byPolice) contact(hit, ev) else if (hit > 5f) { engine = max(0.12f, engine - hit * 0.012f); arrest += 0.03f; duck = 1f; tune() } }
        }
    }
    /** a shove along its side hurts the engine; ramming hurts everybody and is written down */
    private fun contact(hit: Float, ev: MutableList<Ev>) {
        duck = 1f
        if (hit > 9f) { rough++; engine = max(0.12f, engine - 0.14f); ev.add(Ev.Info("SPERONAMENTO", "troppo forte: conta nel rapporto", false)) }
        else { engine = max(0.12f, engine - 0.05f - 0.012f * hit); arrest += 0.05f; if (hushT <= 0f) { hushT = 5f; ev.add(Ev.Info("CONTATTO", "il suo motore ne risente")) } }
        tune()
    }

    private fun spot(dt: Float, px: Float, py: Float, ph: Float, pv: Float, ev: MutableList<Ev>) {
        goal = min(call.cruise, top); look(dt, 0f)
        // a drunk at the wheel: from one side of the water to the other
        pilot.offset = if (call.kind == PoliceCall.Kind.DRUNK) 5.5f * sin(phaseT * 0.85f) + 2f * sin(phaseT * 2.1f) else 0f
        if (call.kind == PoliceCall.Kind.SPEED && measured == 0f) {
            // the laser: on it, in sight, within its reach and more or less ahead of you
            val on = seen && dist < laserReach && dist > 6f && abs(Pilot.wrap(atan2(boat.y - py, boat.x - px) - ph)) < 0.75f
            laser = if (on) min(1f, laser + dt / (3.2f - 0.3f * gear)) else max(0f, laser - dt * 0.4f)
            if (laser >= 1f) { measured = max(boat.surge, call.cruise * 0.9f) * 3.6f; ev.add(Ev.Info("${measured.roundToInt()} KM/H", "limite 20: ordinagli di accostare")) }
        }
        // it sees you coming with everything on, or feels you
        if (dist < 30f && siren && call.flees) { ev.add(Ev.Info("TI HA VISTO", "scappa!", false)); run(ev) }
        else if (call.kind == PoliceCall.Kind.RUNAWAY && dist < 120f && seen) run(ev)
        else if (phaseT > 240f && dist > 500f) lose("Non sei arrivato in tempo", ev)
    }
    /** broken down: it lies where it is and waves until you come */
    private fun adrift(dt: Float, ev: MutableList<Ev>) {
        hold(dt)
        if (dist < 34f && seen) { ev.add(Ev.Say(call.papers.name, "Meno male! Il motore non parte più, andavamo alla deriva!")); go(Phase.STOPPED) }
        else if (phaseT > 300f && dist > 500f) lose("L'ha aiutata un'altra barca", ev)
    }
    /** the person stopped, once you are alongside: what you ask and find (only for boats of the traffic) */
    var check: PatrolCheck? = null; private set
    var checkOf: ((PoliceCall) -> PatrolCheck)? = null
    private var orders = 0; private var bolted = false; private val said = HashSet<String>()
    private fun line(k: String) = PatrolLines.pick(rnd, said, *(if (call.citizen?.foreign == true) arrayOf("en.$k", k) else arrayOf(k)))
    val canOrder get() = !call.kind.help && phase == Phase.SPOT && seen && dist < 95f && (call.kind != PoliceCall.Kind.SPEED || measured > 0f)
    /** "Accosta!" */
    fun order(ev: MutableList<Ev>): Boolean {
        if (!canOrder) return false
        go(Phase.ORDER); orders++; ev.add(Ev.Say("Tu", if (orders > 1) "Ehi, lei! Ho detto accosti!" else if (call.citizen != null) "Polizia locale, accosti per favore!" else "Polizia locale! Accosta!")); return true
    }
    private fun order(dt: Float, px: Float, py: Float, ev: MutableList<Ev>) {
        goal = call.cruise * 0.6f; pilot.offset = 0f; look(dt, back(px, py))
        val c = call.citizen
        if (c != null) {
            // everybody has their own way of being told to stop
            if (phaseT < 1.7f) return
            when (c.reaction) {
                Citizen.Reaction.FLEES -> { ev.add(Ev.Say(c.name, line("flee"))); run(ev) }
                Citizen.Reaction.LOOKS_FOR_A_SPOT -> { goal = 2.6f; if (phaseT - dt < 1.7f) ev.add(Ev.Say(c.name, line("spot"))); if (phaseT > 8f && Waterways.across(world, boat.x, boat.y, 40f) > 9f || phaseT > 20f) go(Phase.YIELD) }
                Citizen.Reaction.PRETENDS -> if (orders < 2 && !(siren && phaseT > 7f)) { goal = call.cruise; if (phaseT - dt < 1.7f) ev.add(Ev.Say(c.name, line("pretend"))); if (phaseT > 9f) go(Phase.SPOT) } else go(Phase.YIELD)
                Citizen.Reaction.COMPLAINS -> { if (phaseT - dt < 1.7f) ev.add(Ev.Say(c.name, line("complain"))); if (phaseT > 3f) go(Phase.YIELD) }
                Citizen.Reaction.BREAKS_DOWN -> { engine = 0.3f; ev.add(Ev.Say(c.name, line("broken"))); go(Phase.YIELD) }
                else -> { ev.add(Ev.Say(c.name, line(if (c.foreign) "hello" else "surrender").let { if (c.foreign) it else "Va bene, mi fermo!" })); go(Phase.YIELD) }
            }
            return
        }
        if (phaseT > 1.7f) if (call.flees) { ev.add(Ev.Say("Sospetto", listOf("Col cavolo!", "Non mi prendete!", "Tieniti forte!")[rnd.nextInt(3)])); run(ev) }
            else { ev.add(Ev.Say(call.papers.name, "Va bene, va bene, mi fermo.")); go(Phase.YIELD) }
    }
    /** straight into the flight (a second try) */
    fun start(ev: MutableList<Ev>) = run(ev)
    private fun run(ev: MutableList<Ev>) { go(Phase.FLEE); tryT = 3f; ev.add(Ev.Info("INSEGUIMENTO", "resta vicino, in vista, con sirena e faro")) }

    /** where the police are, seen from its helm: how far the head has to turn */
    private fun back(px: Float, py: Float) = Pilot.wrap(atan2(py - boat.y, px - boat.x) - boat.heading).coerceIn(-1.9f, 1.9f)
    private fun look(dt: Float, to: Float) { lookBack += (to - lookBack) * min(1f, dt * 5f) }

    private var glance = 0f
    private fun flee(dt: Float, px: Float, py: Float, ph: Float, pv: Float, ev: MutableList<Ev>) {
        clock += dt; val sk = call.skill; val b = boat
        // ---- the driver: flat out, looking back now and then, more often the closer you are
        glance -= dt; if (glance < -(1.2f + dist / 40f)) glance = 0.7f + 0.5f * rnd.nextFloat()
        look(dt, if (glance > 0f) back(px, py) else 0f)
        slipT -= dt; coughT -= dt; if (slipT <= 0f) { slip = 0; pilot.nerveK = 1f }
        // mistakes: the more the heart goes, the more of them
        if (slipT <= 0f && clock > 6f && rnd.nextFloat() < dt * sk.errors * (0.5f + 1.6f * arrest) * (if (dist < 45f) 1.6f else 0.8f)) {
            if (rnd.nextFloat() < 0.6f) { slip = 1; slipT = 3.5f; pilot.nerveK = 1.5f } else { slip = 2; slipT = 1.6f; coughT = 1.3f }
        }
        // feints and weaves, where there is room for them: to one side, then hard over to the other
        feintT -= dt
        if (feintT <= 0f) {
            feint = 0f
            if (dist < 55f && pilot.ahead > 30f && rnd.nextFloat() < dt * sk.feints * 3f) { feintT = 2.2f; feint = (if (rnd.nextBoolean()) 1f else -1f) * (4f + 4f * rnd.nextFloat()) }
        }
        pilot.offset = if (feintT > 1.3f) feint else if (feintT > 0f) -feint else 0f
        // another way altogether: a turn you weren't expecting
        tryT -= dt
        if (tryT <= 0f) { tryT = 9f + 8f * rnd.nextFloat(); if (dist < 70f && want == null && b.surge < 17f && rnd.nextFloat() < 0.25f + sk.feints * 4f) { pilotTurn(px, py) } }
        goal = top * 1.05f
        // ---- the heart: close, in sight, noise and light
        val near = 1f - ((dist - 28f) / 75f).coerceIn(0f, 1f)
        val push = near * (if (seen) 1f else 0.15f) * (if (siren) 1f else 0.35f) * (if (lamp && dist < 75f) 1.18f else 1f) * (1f + 0.07f * gear) * (if (skyLit) 1.15f else 1f)
        var d = push / sk.hold + (1f - engine) * near / 45f
        // boxed in: your boat across its bow, or a dead end with you behind
        val stopped = abs(b.surge) < 3.2f && dist < 17f
        blockT = if (stopped) blockT + dt else max(0f, blockT - dt * 2f)
        if (blockT > 1f) d += 0.07f
        if (dist > 110f || !seen && dist > 60f) d -= 1f / 80f
        arrest = (arrest + d * dt).coerceIn(0f, max(0.02f, min(1f, clock / sk.least)))
        // ---- getting away
        far = if (dist > reach * (if (skyLit) 1.8f else 1f)) 1f / 15f else if (skyLit) -1f / 7f else if (!seen && dist > 90f) (1f - 0.12f * gear) / 26f else -1f / 7f
        escape = (escape + far * dt).coerceIn(0f, 1f)
        if (escape > 0.45f && !warned) { warned = true; ev.add(Ev.Info("LO STAI PERDENDO", "accorcia la distanza", false)) } else if (escape < 0.1f) warned = false
        if (escape >= 1f && (armed == null || armed!!.step <= Armed.Step.FIGHT)) { lose(if (dist > reach) "Troppo lontano: l'hai perso" else "È sparito tra i canali", ev); return }
        // ---- the crates over the side as it gets worse
        if (crates.size < call.crates && arrest > 0.16f + 0.2f * crates.size && dist < 160f) {
            val c = cos(b.heading); val s = sin(b.heading); val sd = if (rnd.nextBoolean()) 1f else -1f
            val x = b.x - c * 2.4f - s * sd * 1.6f; val y = b.y - s * 2.4f + c * sd * 1.6f
            if (world.solid(x, y) < 0.3f) { crates.add(Crate(x, y, c * b.surge * 0.35f - s * sd * 2f, s * b.surge * 0.35f + c * sd * 2f, rnd.nextFloat() * 6f)); ev.add(Ev.Crate(x, y))
                if (crates.size == 1) ev.add(Ev.Info("BUTTA LE CASSE IN ACQUA", "recuperale dopo il fermo", false)) }
        }
        if (burstT >= 0f) { burstT += dt; goal = 0f; coughT = 0.2f; if (burstT > 25f) freeze(); return }
        if (arrest >= 1f && armed == null) { pilot.offset = 0f; pilot.nerveK = 1f; coughT = 0f; go(Phase.YIELD); ev.add(Ev.Say("Sospetto", listOf("Basta, basta! Mi arrendo!", "Ok, mi fermo!", "Avete vinto, accosto!")[rnd.nextInt(3)])) }
    }
    private fun pilotTurn(px: Float, py: Float) {
        ask(boat.x, boat.y, px, py, true); wantNext = false
    }
    private fun yields(dt: Float, ev: MutableList<Ev>) {
        goal = 0f; look(dt, back(policeBox[0], policeBox[1]))
        val b = boat
        if (abs(b.surge) < 0.9f && phaseT > 1f || phaseT > 9f) { b.surge = 0f; go(Phase.STOPPED); sx = b.x; sy = b.y; sh = b.heading; ev.add(Ev.Info("È FERMO", "affiancalo piano e tocca ACCOSTA")) }
    }
    private var sx = 0f; private var sy = 0f; private var sh = 0f
    private fun hold(dt: Float) {
        // lying stopped: the engine idling, the hull breathing on the water
        val b = boat; b.surge = 0f; b.sway = 0f; b.yawRate = 0f; b.time += dt
        // no motor, nobody at the wheel: it drifts
        if (armed != null) { val x = sx + 0.10f * dt * cos(sh + 0.9f); val y = sy + 0.10f * dt * sin(sh + 0.9f); if (world.solid(x + cos(sh + 0.9f) * 4f, y + sin(sh + 0.9f) * 4f) < 0.1f) { sx = x; sy = y } }
        b.x = sx; b.y = sy; b.heading = sh + 0.01f * sin(phaseT * 0.7f); b.pitch *= 1f - min(1f, dt * 2f); b.roll = 0.02f * sin(phaseT * 1.3f); b.z += (0f - b.z) * min(1f, dt * 2f)
        look(dt, back(policeBox[0], policeBox[1]))
    }

    // ---------------------------------------------------------------- alongside
    /** where the police boat is put while it is brought in and lies alongside (null: it is the player's to drive) */
    class Auto(var x: Float, var y: Float, var h: Float)
    var auto: Auto? = null; private set
    /** the line between the two boats: 0 in the hand .. 1 made fast; which side of the police boat it goes from (+1 port) */
    var line = 0f; private set; var side = 1f; private set
    private var bx = 0f; private var by = 0f; private var bh = 0f; private var ax = 0f; private var ay = 0f; private var ah = 0f; private var nx = 0f; private var ny = 0f; private var dur = 2f
    fun hint(pv: Float): String = when { phase != Phase.STOPPED -> ""; dist > 13f -> "Affianca la barca"; abs(pv) > Mooring.SLOPPY_SPEED -> "Rallenta"; else -> "" }
    fun canBoard(pv: Float) = phase == Phase.STOPPED && hint(pv).isEmpty()
    fun board(px: Float, py: Float, ph: Float, pv: Float, ev: MutableList<Ev>): Boolean {
        if (!canBoard(pv)) return false
        // on the side the police are, unless there is no water there; pointing the way they already point
        val ux = -sin(sh); val uy = cos(sh)
        var s = if ((px - sx) * ux + (py - sy) * uy >= 0f) 1f else -1f
        val off = call.model.beamM / 2f + (rule?.beam ?: 2.5f) / 2f + 0.28f
        fun clear(q: Float): Boolean { for (k in -2..2) if (world.solid(sx + ux * q * off + cos(sh) * k * 2f, sy + uy * q * off + sin(sh) * k * 2f) > 0.4f) return false; return true }
        if (!clear(s) && clear(-s)) s = -s
        nx = ux * s; ny = uy * s
        val along = cos(ph - sh) >= 0f
        bx = sx + nx * off - cos(sh) * 0.4f; by = sy + ny * off - sin(sh) * 0.4f; bh = if (along) sh else sh + PI.toFloat()
        side = if ((-sin(bh)) * -nx + cos(bh) * -ny > 0f) 1f else -1f
        ax = px; ay = py; ah = ph; dur = Mooring.glideTime(px, py, bx, by, pv); line = 0f
        if (abs(pv) > Mooring.GOOD_SPEED) { ev.add(Ev.Moor(1)) } else ev.add(Ev.Moor(0))
        go(Phase.BOARD); auto = Auto(px, py, ph); return true
    }
    /** when you leave the wheel (the colleague holds the boat for the last metres), and when you are at the rail with the line (render/PoliceScene walks you there) */
    val getUp get() = max(0f, dur - 2.4f)
    private val thrown get() = max(dur * 0.75f, getUp + HelmWalk.OUT_S)
    private fun board(dt: Float, ev: MutableList<Ev>) {
        hold(dt); val end = thrown + 1.4f
        val k = (phaseT / dur).coerceIn(0f, 1f)
        Mooring.glide(k, ax, ay, ah, bx, by, bh, nx, ny, out); auto?.let { it.x = out[0]; it.y = out[1]; it.h = out[2] }
        line = ((phaseT - thrown) / 1.1f).coerceIn(0f, 1f)
        if (phaseT > end && call.kind.help) { strain = 0f; ev.add(Ev.Say("Tu", "Tranquilli, vi portiamo a riva. Cima a poppa!")); go(Phase.TOW) }
        else if (phaseT > end && call.citizen != null) { if (check == null) check = checkOf?.invoke(call) ?: PatrolCheck(call.citizen, 2026, 12, call.overBy); check!!.open(); go(Phase.CHECK) }
        else if (phaseT > end) { go(Phase.CHECK); ev.add(Ev.Say("Tu", "Documenti della barca e patente, per favore.")); ev.add(Ev.Say(call.papers.name, call.papers.says)) }
    }

    // ---------------------------------------------------------------- towing
    /** the quay it is brought to */
    var tow: CallPoint? = null; private set
    /** how hard the line is pulled, 1: it parts */
    var strain = 0f; private set
    private var snaps = 0
    private fun towed(dt: Float, px: Float, py: Float, ph: Float, pv: Float, ev: MutableList<Ev>) {
        val a = auto
        if (a != null) {
            val o = Mooring.pushOff((phaseT / Mooring.PUSH_S).coerceIn(0f, 1f)); a.x = bx + nx * o[0]; a.y = by + ny * o[0]; a.h = bh - side * o[1]
            hold(dt); if (phaseT > Mooring.PUSH_S) auto = null; return
        }
        val b = boat; val half = call.model.lengthM / 2f; val hx = px - cos(ph) * 4.3f; val hy = py - sin(ph) * 4.3f
        val c = cos(b.heading); val s = sin(b.heading); val fx = b.x + c * half; val fy = b.y + s * half; val d = hypot(hx - fx, hy - fy)
        look(dt, 0f); b.time += dt; b.pitch *= 1f - min(1f, dt * 2f); b.roll = 0.025f * sin(phaseT * 1.3f); b.z += (0f - b.z) * min(1f, dt * 2f)
        var going = 0f
        if (d > ROPE) {
            // the bow goes where the line pulls it, the stern follows: a boat on a string
            val k = (d - ROPE) * min(1f, dt * 5f) / d; val nx2 = fx + (hx - fx) * k; val ny2 = fy + (hy - fy) * k
            val rx = b.x - c * half * 0.7f; val ry = b.y - s * half * 0.7f; val h = b.heading + Pilot.wrap(atan2(ny2 - ry, nx2 - rx) - b.heading) * min(1f, dt * 3f)
            val x = nx2 - cos(h) * half; val y = ny2 - sin(h) * half
            if (world.solid(x, y) < 0.45f) { going = hypot(x - b.x, y - b.y) / dt; b.x = x; b.y = y; b.heading = h }
        }
        b.surge += (min(going, 12f) - b.surge) * min(1f, dt * 3f); sx = b.x; sy = b.y; sh = b.heading
        strain = (strain + (if (abs(pv) > 8f) (abs(pv) - 7f) / 14f else -0.35f) * dt + max(0f, d - ROPE - 4f) * 0.25f * dt).coerceIn(0f, 1f)
        if (strain > 0.35f && hushT <= 0f) { hushT = 6f; ev.add(Ev.Info("PIANO: LA CIMA NON REGGE", "resta sotto i 28 km/h", false)) }
        if (strain >= 1f || d > ROPE + 14f) { snaps++; strain = 0f; line = 0f; b.surge = 0f; ev.add(Ev.Info("CIMA SPEZZATA", "torna ad affiancarla", false)); go(Phase.STOPPED); return }
        val q = tow
        if (q == null || (hypot(b.x - q.cx, b.y - q.cy) < 24f || hypot(px - q.cx, py - q.cy) < 11f) && abs(pv) < 2.6f) {
            b.surge = 0f; docked = true; berth = q
            val eur = reward() * (1.1f - 0.08f * min(snaps, 3))
            ev.add(Ev.Say(call.papers.name, "Grazie mille, agenti! Vi offro uno spritz!")); ev.add(Ev.Paid(eur, (5 - snaps).coerceIn(2, 5), if (snaps == 0) "Traino riuscito, cima intatta" else "Traino riuscito, cime spezzate: $snaps")); ev.add(Ev.Moor(2)); go(Phase.DONE)
        }
    }

    // ---------------------------------------------------------------- the papers, and what it was worth
    var verdict: Papers.Verdict? = null; private set
    /** metres and seconds a call of this kind is worth: the way there and the usual length of what follows */
    private fun par(): Float { val sk = call.skill; if (call.kind.help) return JobRules.parSeconds("polizia", toCall, 0f) + 38f + (tow?.let { hypot(it.cx - sx, it.cy - sy) } ?: 300f) * 1.4f / 5.6f
        val chase = if (call.flees) 14f + sk.hold * 0.98f else 0f; return JobRules.parSeconds("polizia", toCall, 0f) + chase + (if (call.kind == PoliceCall.Kind.SPEED) 8f else 0f) + HANDLING }
    fun reward() = JobRules.eurHour / 3600f * par() * (1f + 0.03f * levels)
    fun decide(v: Papers.Verdict, ev: MutableList<Ev>): Boolean {
        if (phase != Phase.CHECK) return false
        verdict = v; val p = call.papers; val good = v == p.right
        var k = 1.08f
        if (!good) k -= if (p.right == Papers.Verdict.ARREST || v == Papers.Verdict.ARREST) 0.22f else 0.14f
        k -= 0.06f * min(rough, 3)
        if (call.flees) k += 0.1f * ((call.skill.hold - clock) / call.skill.hold).coerceIn(-1f, 1f)
        val eur = reward() * k.coerceIn(0.8f, 1.2f)
        val stars = (5 - (if (good) 0 else 2) - min(rough, 2)).coerceIn(1, 5)
        val what = when (v) { Papers.Verdict.ARREST -> "Arresto"; Papers.Verdict.FINE -> "Verbale da € ${p.fine}"; else -> "Lasciato andare" }
        ev.add(Ev.Paid(eur, stars, if (good) "$what: decisione giusta" else "$what: la centrale non è d'accordo (${p.faults.joinToString { it.label.lowercase() }.ifEmpty { "era tutto in regola" }})"))
        ev.add(Ev.Moor(2))
        // it goes to the nearest quay - a colleague at its wheel after an arrest - and stays there
        val q = points.filter { it.kind == 0 && hypot(it.cx - boat.x, it.cy - boat.y) > 25f }.minByOrNull { hypot(it.cx - boat.x, it.cy - boat.y) }
        if (q != null) { berth = q; wantNext = false; pilot.follow(null); want = floatArrayOf(boat.x, boat.y, q.cx, q.cy) }
        go(Phase.LEAVE); return true
    }
    /** the decision at the end of a stop of your own; null while there is none */
    var ended: PatrolCheck.Verdict? = null; private set
    var outcome: PatrolCheck.Outcome? = null; private set
    fun conclude(v: PatrolCheck.Verdict, ev: MutableList<Ev>): Boolean {
        val k = check ?: return false
        if (phase != Phase.CHECK) return false
        val o = k.decide(v); ended = v; outcome = o; k.log.lastOrNull()?.let { ev.add(Ev.Say(it.who, it.text)) }
        // paid for the work, never for the fine
        val eur = JobRules.eurHour / 3600f * (46f + min(k.clock, 95f) + (if (clock > 0f) clock * 0.9f else 0f)) * (1f + 0.03f * levels) * o.pay
        ev.add(Ev.Paid(eur, o.stars, "${v.label}${if (o.fine > 0) ", verbale da € ${o.fine}" else ""}: ${o.why.replaceFirstChar { it.lowercase() }}")); ev.add(Ev.Moor(2))
        if (taken || v == PatrolCheck.Verdict.GROUND) {
            val q = points.filter { it.kind == 0 && hypot(it.cx - boat.x, it.cy - boat.y) > 25f }.minByOrNull { hypot(it.cx - boat.x, it.cy - boat.y) }
            if (q != null) { berth = q; wantNext = false; pilot.follow(null); want = floatArrayOf(boat.x, boat.y, q.cx, q.cy) }
        }
        go(Phase.LEAVE); return true
    }
    /** on its way again, a boat like the others: it can go back to the traffic */
    val freed get() = phase == Phase.DONE && call.npc >= 0 && ended != null && ended!! <= PatrolCheck.Verdict.FINE
    /** a colleague has the wheel (after an arrest) */
    val taken get() = verdict == Papers.Verdict.ARREST || ended == PatrolCheck.Verdict.ARREST || ended == PatrolCheck.Verdict.SEIZE
    /** what a crate picked up is worth */
    fun crateWorth() = reward() * 0.04f
    private var berth: CallPoint? = null
    var docked = false; private set
    /** you are still on their deck: the boats stay side by side until you are back (render/PoliceScene) */
    @Volatile var waiting = false
    /** the officer is in the canal (core/Swim): nobody talks until they are back */
    @Volatile var overboard = false
    /** on your way to do what the check is at: it begins when you are there */
    @Volatile var walking = false
    /** the handcuffs go on and the prisoner is brought over (core/Custody): the boats lie side by side until they sit; what is going on */
    @Volatile var custody = false; @Volatile var custodyText = ""
    private var backT = 0f
    private fun leave(dt: Float) {
        if (phase == Phase.LEAVE && auto != null && waiting && (custody || backT < 32f)) { if (!custody) backT += dt; phaseT = 0f; hold(dt); goal = 0f; return }
        look(dt, 0f); line = max(0f, line - dt * 1.5f)
        if (phase == Phase.LOST) { goal = top * 0.9f; return }
        val a = auto
        if (a != null) {
            // pushed off a boat's width, then it is yours again
            val o = Mooring.pushOff((phaseT / Mooring.PUSH_S).coerceIn(0f, 1f)); a.x = bx + nx * o[0]; a.y = by + ny * o[0]; a.h = bh - side * o[1]
            if (phaseT > Mooring.PUSH_S) auto = null
        }
        val q = berth
        if (docked) { goal = 0f; return }
        if (phaseT < Mooring.PUSH_S + 0.8f) { goal = 0f; return }
        val d = if (q == null) 99f else hypot(q.cx - boat.x, q.cy - boat.y)
        goal = if (taken) 5.5f else 4.2f
        if (q != null && d < 14f) { goal = 1.2f; if (d < 6f) docked = true }
        if (phase == Phase.LEAVE && phaseT > Mooring.PUSH_S + 1f) go(Phase.DONE)
        if (phaseT > 100f) docked = true
    }
    private fun lose(why: String, ev: MutableList<Ev>) { go(Phase.LOST); ev.add(Ev.Lost(why)) }
    /** over: nothing more for the player to do with it */
    val over get() = phase == Phase.DONE || phase == Phase.LOST

    companion object {
        /** seconds of the job that aren't the way there or the chase: the card, the order, stopping, coming alongside, the papers */
        const val HANDLING = 44f
        /** the towing line, m */ const val ROPE = 9f
        /** the quay a broken down boat at (x, y) is towed to: not too near, not too far, and there is a way there */
        fun towPlace(points: List<CallPoint>, x: Float, y: Float, rnd: java.util.Random, plan: (Float, Float, Float, Float) -> FloatArray?): CallPoint? =
            points.filter { it.kind == 0 && hypot(it.cx - x, it.cy - y) in 180f..700f }.shuffled(rnd).take(14).firstOrNull { q -> plan(x, y, q.cx, q.cy)?.let { RoutePlanner.length(it) < 1300f } == true }
        /** a place for the boat of a call: on the water, a sensible way from the police by water */
        fun place(world: WorldMap, x: Float, y: Float, rnd: java.util.Random, plan: (Float, Float, Float, Float) -> FloatArray?): FloatArray? {
            for (k in 0 until 40) {
                val a = rnd.nextFloat() * 6.283f; val d = 320f + 480f * rnd.nextFloat(); val tx = x + cos(a) * d; val ty = y + sin(a) * d
                if (world.solid(tx, ty) > 0.2f || world.marsh(tx, ty) > 0.3f) continue
                if ((0 until 8).any { val q = it * PI.toFloat() / 4f; world.solid(tx + cos(q) * 8f, ty + sin(q) * 8f) > 0.3f }) continue
                val r = plan(x, y, tx, ty) ?: continue
                val l = RoutePlanner.length(r); if (l < 300f || l > 1300f) continue
                val n = r.size
                return floatArrayOf(tx, ty, atan2(r[n - 1] - r[n - 3], r[n - 2] - r[n - 4]), l)
            }
            return null
        }
    }
}
