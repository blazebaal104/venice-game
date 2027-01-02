// Planing-hull boat physics: thrust, drag, side-slip, plus buoyancy on the shared wave field
// (heave / pitch / roll with gravity, so the boat rides waves, can leave the water and lands with a splash).
package com.blazebaal.venice.core

import kotlin.math.*

class Boat(var x: Float, var y: Float, var heading: Float) {
    companion object { /** as far as other boats push this one in one step (m) */ const val SHOVE = 0.30f;
        private val EMPTY_BOXES = emptyList<FloatArray>()
        // the true size next to the 10 m Blender water taxi: ~1.2 m above the water at the windscreen (a bit more than
        // half the taxi's cabin), and a real 115 hp runabout's length and beam: the hull (not the outboard) is
        // stretched KX along and KY across when the model is loaded -> ~5.5 m x 1.8 m. It used to be 1.44 uniform
        // (7.3 m, taller than a taxi), then 0.85 (4.3 m: a dinghy next to the taxi).
        const val SCALE = 0.75f
        const val KX = 1.65f
        const val KY = 1.32f
        /** the outboard's growth (1: the Blender-made 115 in boat.mesh is already a real 115's size) */
        const val EK = 1.0f
        /** the hull's centre along x in the (stretched) model coordinates */
        const val MESH_CX = 2.22f * KX
        /** how far the chase camera sits compared to when the boat was 1.44 (the camera follows the boat's size, not 1:1) */
        const val CAM_K = 0.78f
        const val TOP_SPEED = 38.9f        // m/s (140 km/h) flat out at the best trim
        /** the trim that gives the most speed once on the plane (trim gauge 40-60, best at 50) */
        const val TRIM_OPT = 0.0f
        /** from here (gauge 85) up, fast, the hull porpoises: hops and slams back on the water */
        const val TRIM_PORPOISE = 0.7f
        const val REVERSE_SPEED = 4f
        const val HALF_LEN = 2.25f * SCALE * KX
        const val HALF_BEAM = 0.92f * SCALE * KY
        val HULL = arrayOf(
            floatArrayOf(2.25f, 0f), floatArrayOf(1.7f, 0.6f), floatArrayOf(1.7f, -0.6f), floatArrayOf(0.6f, 0.92f), floatArrayOf(0.6f, -0.92f),
            floatArrayOf(-0.8f, 0.92f), floatArrayOf(-0.8f, -0.92f), floatArrayOf(-2.2f, 0.85f), floatArrayOf(-2.2f, -0.85f), floatArrayOf(-2.6f, 0f),
        ).map { floatArrayOf(it[0] * SCALE * KX, it[1] * SCALE * KY) }
        // open-water probe directions (28 m ring, then 70 m ring turned by 0.3 rad): the same
        // 16 angles every substep, so their cos/sin are constants, not 32 trig calls a substep
        val PROBE = FloatArray(32) { i ->
            val a = (i / 2) * PI.toFloat() / 4 + if (i >= 16) 0.3f else 0f
            if (i % 2 == 0) cos(a) else sin(a)
        }
    }

    var surge = 0f; var sway = 0f; var yawRate = 0f
    /** barene: 0..1 how much weed is wrapped round the prop (1 = stuck); marsh = coverage under the hull now */
    var entangle = 0f; var marsh = 0f
    /** Outboard trim, -1 trimmed in (bow down) .. +1 trimmed out (bow up).
     *  Like a real outboard: trimmed in gets you on the plane fastest and bites in turns but ploughs (more wetted hull,
     *  lower top speed); trimming out lifts the bow, takes hull out of the water and gains speed up to a sweet spot
     *  (TRIM_OPT); past it the prop starts to ventilate, the boat loses speed, the rooster tail grows tall and the
     *  bow starts porpoising. */
    var trim = 0f
    /** 0..1, how hard the bow is porpoising right now (for camera + HUD warning) */
    var porpoise = 0f
    private var porpPhase = 0f
    /** the porpoising rock as an overlay on the ride: pitch (rad, bow up positive) and height (m) */
    var porpPitch = 0f; var porpZ = 0f
    /** 0..1, a porpoising slap on the water just happened (spray, the revs flare) */
    var slam = 0f
    /** extra surface height from the simulated wake (own wake, reflections off walls), if any */
    var wakeHeight: ((Float, Float) -> Float)? = null
    // vertical dynamics
    var z = 0f; var vz = 0f
    var pitch = 0f; var pitchRate = 0f      // positive = bow up
    var roll = 0f; var rollRate = 0f        // positive = port side up
    var airborne = false
    private var lastWake = Float.NaN
    fun resetWakeContact() { lastWake = Float.NaN }
    var taxiHull = false
    /** a longer, wider hull than the runabout's for the collisions (1: the runabout's own outline) */
    var hitL = 1f; var hitB = 1f
    /** a job boat's half length and half beam for the buoyancy (0: the taxi's or your own) */
    var hullL = 0f; var hullB = 0f
    /** a cargo aboard (core/CargoHold): how much more there is to push, stop and turn (1: none), metres deeper, and the list
     *  (+ port side up) and the trim (+ bow up) it settles at */
    private var mass = 1f; private var sink = 0f; private var list = 0f; private var loadTrim = 0f
    fun load(mass: Float, sink: Float, list: Float, trim: Float) { this.mass = mass; this.sink = sink; this.list = list; loadTrim = trim }
    var waveAmp = 0.08f
    /** live-weather multiplier on open-water chop (wind) */
    var weatherWaves = 1f
    // events for effects
    var bump = 0f; var splash = 0f; var wallHit = 0f
    /** what the hull touched this step: 0 nothing, 1 quay / land, 2 pier or pontoon, 3 a vaporetto */
    var contact = 0; private set
    /** pushed by a moving boat for too long: let NPCs / other players through for a moment (set by the renderer) */
    var ghostMoving = false
    /** boats only this one runs into, in Obstacles' format (the police and the boat it is after: core/Pursuit) */
    var others: List<FloatArray> = EMPTY_BOXES
    /** a new impact (m/s into the obstacle) and what it hit; consumed by the renderer for effects and HUD texts */
    var impact = 0f; var impactKind = 0
    /** how square-on the last impact was: 1 bow straight into it, 0 a glancing blow */
    var impactHeadOn = 0f
    /** where on the hull (metres from its centre, boat frame) and from which side (world normal, out of the
     *  obstacle) the last impact came */
    var impactLX = 0f; var impactLY = 0f; var impactNx = 0f; var impactNy = 0f
    private var deepLX = 0f; private var deepLY = 0f
    /** seconds spent scraping along a quay at speed */
    var scrape = 0f; private set
    private var impactCooldown = 0f
    private var lastHeadOn = 0f
    private var hitNx = 0f; private var hitNy = 0f; private var hitLX = 0f; private var hitLY = 0f

    /** a brand-new boat at rest (respawn): every bit of motion and every leftover effect cleared - a leftover bump
     *  from the crash was what shook the camera for a second after coming back */
    fun resetMotion() {
        resetWakeContact()
        surge = 0f; sway = 0f; yawRate = 0f; entangle = 0f; marsh = 0f; porpoise = 0f; porpPhase = 0f; porpPitch = 0f; porpZ = 0f; slam = 0f
        z = 0f; vz = 0f; pitch = 0f; pitchRate = 0f; roll = 0f; rollRate = 0f; airborne = false
        bump = 0f; splash = 0f; wallHit = 0f; contact = 0; impact = 0f; impactKind = 0; impactHeadOn = 0f
        scrape = 0f; impactCooldown = 0f
    }
    var time = 0f
    private val posts = ArrayList<FloatArray>()
    private val pierBoxes = ArrayList<FloatArray>(); private val pierPolys = ArrayList<FloatArray>()
    // collision scratch, reused every substep (180x/s): rotated hull offsets, the obstacle
    // list table, and pier-polygon bounding boxes (minX, minY, maxX, maxY per polygon)
    private val hullOff = FloatArray(HULL.size * 2)
    private val obstacleLists = arrayOfNulls<List<FloatArray>>(9)
    private var pierBox4 = FloatArray(64)

    fun speedKmh() = abs(surge) * 3.6f
    /** the boat you drive, against the starter (BoatModels.physicsOf): top speed, thrust, turn rate */
    var topK = 1f; var thrustK = 1f; var turnK = 1f

    /** The power lift (hydraulic jack plate, a workshop extra): 0..1 raises the outboard 0..14 cm on the transom (a
     *  real one travels about 5.6 inches). Raised a little on the plane the gearcase drags less and the top speed goes up
     *  (a few per cent, best around 7-9 cm); raised more the prop runs in the aerated water at the surface and ventilates
     *  - thrust falls away - and at the top of its travel, on the plane (the stern rides higher), the prop breaks the
     *  surface: it spins in the air and pushes nothing ("blowout"). Low and slow it costs hole shot. */
    var jack = 0f
    var hasJack = false
    /** the engine running (the HUD's power button): a stopped engine turns no prop */
    var engineRunning = true
    /** how far the prop's top is under the surface (m; < 0 out of the water) */
    var propCover = 0.2f; private set
    /** 0 the prop bites, 1 it is spinning in the air */
    var ventilation = 0f; private set
    /** the prop's turn (radians), for the picture: with the throttle, astern the other way, freer when it ventilates */
    var propAngle = 0f; private set
    /** an outboard on the transom (an inboard's screw is under the hull: it neither trims nor tilts) */
    var outboard = true
    /** the power tilt that is asked for, 0..1: past the end of the trim the same rams lift the whole motor out of the water */
    var tilt = 0f
    /** where the motor's leg is now (rad, core/Outboard.angle): the rams take their time */
    var leg = Outboard.angle(0.3f, 0f); private set
    /** the rams are working: +1 up, -1 down */ var rams = 0; private set
    /** the transom against where it rides on average (m, + deeper): a wave under it, a hop */ private var sternAv = Float.NaN; private var sternDip = 0f
    /** how much the leg turned up by [a] lifts the propeller (m): it goes round the tilt tube, at the top of the bracket */
    private fun raised(a: Float) = 0.70f * sin(a) + 0.98f * (1f - cos(a))
    /** the workshop's trim tabs (core/TrimTabs): 0 none fitted, 1 or 2 the kit; where the two rams are and how fast they go (port at, speed, starboard at, speed; 0 in .. 1 down) */
    var tabKit = 0; val tab = floatArrayOf(TrimTabs.FLUSH, 0f, TrimTabs.FLUSH, 0f); /** the list the levelling sees (rad, + port up), the chop taken out of it */ private var tabLean = 0f; /** what stays when she runs straight (people on one side): taken out little by little */ private var tabHold = 0f
    private fun tabs(dt: Float, thr: Float) { if (tabKit <= 0) return
        tabLean += (roll - tabLean) * min(1f, dt * 3.5f); val g = if (engineRunning) thr else 0f
        if (surge > 4f) { if (abs(yawRate) < 0.12f) tabHold = (tabHold + roll * dt * 0.9f).coerceIn(-0.09f, 0.09f) } else tabHold -= tabHold * min(1f, dt); val lean = tabLean + tabHold
        TrimTabs.ram(tab, 0, TrimTabs.want(trim, surge, g, -lean), dt); TrimTabs.ram(tab, 2, TrimTabs.want(trim, surge, g, lean), dt) }
    fun updateProp(dt: Float, throttle: Float, engineOn: Boolean, planing: Float) {
        val jm = if (hasJack) jack.coerceIn(0f, 1f) * 0.14f else 0f
        val want = Outboard.angle((trim + 1f) / 2f, if (outboard) tilt else 0f); val gap = want - leg; val pace = if (want > Outboard.angle(1f, 0f) + 0.01f || leg > Outboard.angle(1f, 0f) + 0.01f) 0.24f else 0.5f
        rams = if (abs(gap) < 0.004f) 0 else if (gap > 0f) 1 else -1; leg += gap.coerceIn(-pace * dt, pace * dt)
        // under way the running hull carries the transom deeper as the trim lifts the leg: only a part of it is felt; the tilt is felt whole
        val top = Outboard.angle(1f, 0f); val byTrim = (raised(min(leg, top)) - raised(Outboard.angle(0.5f))).coerceAtLeast(0f) * (1f - 0.78f * planing); val byTilt = if (leg > top) raised(leg) - raised(top) else 0f
        val chop = sternDip.coerceIn(-0.6f, 0.3f) * (1f - 0.6f * planing); val ride = sign(chop) * max(0f, abs(chop) - 0.05f) + sink - loadTrim * HALF_LEN - (if (porpoise > 0.02f) porpZ * 0.7f else 0f) - (if (airborne) 1f else 0f)
        propCover = if (outboard) 0.16f - 0.06f * planing - jm - byTrim - byTilt + ride else 0.42f + ride
        // it draws air from a little under the surface, spins free once it is clear; the air is there at once, the bite comes back little by little
        val air = Outboard.air(propCover, 0.05f); ventilation += (air - ventilation) * (1f - exp(-dt * (if (air > ventilation) 7f else 2.6f))); if (ventilation < 0.004f && air == 0f) ventilation = 0f else if (ventilation > 0.996f && air == 1f) ventilation = 1f
        val w = if (!engineOn) 0f else (5f + 22f * abs(throttle) * (1f + 0.8f * ventilation)) * (if (throttle < -0.02f) -1f else 1f)
        // what the eye can follow: a three-blade prop stepping near a third of a turn a frame looks still, or turning
        // backwards (it did at full throttle at 30-45 fps). At most ~26 degrees a frame: always plainly turning its way
        val step = (w * dt).coerceIn(-0.45f, 0.45f)
        propAngle = (propAngle + step) % (2f * PI.toFloat() * 64f)
    }

    /** top speed for the current trim (and power lift), m/s */
    fun topSpeed(): Float {
        val dev = trim - TRIM_OPT
        // the power lift: up to +6 % on the plane with the gearcase just under the surface (cover ~3 cm). All the way
        // down it is the boat without one (fitting it costs nothing on its own): the gain comes as you raise it
        val jackGain = if (hasJack) 0.06f * exp(-((propCover - 0.03f) / 0.045f).let { it * it }) * min(1f, jack / 0.35f) else 0f
        return TOP_SPEED * topK * (1f - (if (dev < 0) 0.12f else 0.17f) * dev * dev) * (1f + jackGain)
    }

    fun update(dt: Float, throttle: Float, steer: Float, world: WorldMap) {
        time += dt
        val thr = throttle.coerceIn(-1f, 1f)
        val inWater = !airborne
        // ---- horizontal
        // thrust strong at low speed (hole shot) and fading near the top. Trimmed in = better hole shot,
        // trimmed out = the prop ventilates until the hull is on the plane.
        val top = topSpeed()
        val planingH = (abs(surge) / 11f).coerceIn(0f, 1f)
        val holeShot = 1f + (1f - planingH) * (-0.22f * trim) - (if (hasJack) (1f - planingH) * 0.25f * jack else 0f)
        updateProp(dt, thr, engineRunning, planingH)
        // the tabs: how far each one is down past flush, and what the water running under it makes of that (nothing astern or in the air)
        tabs(dt, thr); val tk = if (tabKit <= 0 || !inWater || surge <= 0f) 0f else if (tabKit > 1) 1f else 0.75f
        val tp = tk * ((tab[0] - TrimTabs.FLUSH) / (1f - TrimTabs.FLUSH)).coerceIn(0f, 1f); val ts = tk * ((tab[2] - TrimTabs.FLUSH) / (1f - TrimTabs.FLUSH)).coerceIn(0f, 1f)
        val both = (tp + ts) * 0.5f; val run = (surge / 10f).coerceIn(0f, 1f).let { it * it }; val climb = (surge / 5f).coerceIn(0f, 1f)
        // a ventilating prop loses its grip; out of the water it pushes nothing at all
        val bite = 1f - ventilation
        // (the stern held up, she climbs over her own bow wave sooner: less of the hump to push through)
        val thrust = 9.4f * thrustK * (1.15f - 0.35f * (surge / top).coerceIn(0f, 1f)) * (holeShot + 0.55f * both * climb * (1f - planingH * planingH)) * bite
        // weed round the prop: less and less thrust as it wraps up (in the grass it wraps faster the harder you push)
        val weed = 1f - entangle * entangle * 0.92f
        val accel = (if (!inWater) 0f else if (thr >= 0) thr * thrust else thr * (if (surge > 0.5f) 11f else 2.6f) * bite) * weed
        val dragK = (9.4f * thrustK * 0.8f - 0.06f * top) / (top * top)       // thrust = drag exactly at the top speed
        val drag = if (surge >= 0) dragK * surge * abs(surge) * (1f + 0.07f * both * run) else 2.6f / (REVERSE_SPEED * REVERSE_SPEED) * surge * abs(surge)
        // the grass itself drags on the hull
        val grass = marsh * (0.35f + 0.04f * abs(surge)) * surge
        surge += (accel - drag * (if (inWater) 1f else 0.15f) - (if (surge >= 0) 0.06f else 0.3f) * surge * (if (inWater) 1f else 0.1f) - grass) * dt / mass
        if (marsh > 0.4f && abs(thr) > 0.05f) entangle = (entangle + dt * (0.03f + 0.04f * abs(thr) + 0.004f * abs(surge))).coerceAtMost(1f)
        else if (marsh < 0.2f) entangle = (entangle - dt * (if (thr < -0.1f) 0.12f else 0.03f)).coerceAtLeast(0f)   // astern shakes it off
        // trimmed out the hull slides more in turns (less wetted surface), trimmed in it grips
        sway += (-sway * (if (inWater) 3.4f * (1f - 0.3f * max(trim, 0f)) + 0.6f * max(-trim, 0f) else 0.3f) - surge * yawRate * 0.14f) * dt
        val authority = (abs(surge) / 5f).coerceIn(0f, 1f) * 0.95f * (1f - 0.16f * trim) + abs(thr) * 0.4f * (1f - (abs(surge) / 6f).coerceIn(0f, 1f)) * bite
        val dirSign = if (surge >= -0.2f) 1f else -1f
        // turn rate drops at high speed (wide, fast arcs instead of spinning on the spot)
        val grip = if (outboard) bite else 1f       // (an outboard steers with its propeller and its leg: in the air it steers nothing)
        val target = if (inWater) steer * authority * grip * dirSign * turnK * (1.0f - 0.55f * (abs(surge) / (TOP_SPEED * topK))) else yawRate
        yawRate += (target - yawRate) * min(1f, dt * 3.0f / mass)
        heading += yawRate * dt
        val c = cos(heading); val s = sin(heading)
        x += (surge * c - sway * s) * dt
        y += (surge * s + sway * c) * dt
        collide(world, dt)

        // ---- wave amplitude follows how open the water is around the boat (canals calm, lagoon choppy)
        var open = 0f
        for (k in 0 until 8) if (world.solid(x + PROBE[k * 2] * 28f, y + PROBE[k * 2 + 1] * 28f) < 0.5f) open += 1f
        for (k in 8 until 16) if (world.solid(x + PROBE[k * 2] * 70f, y + PROBE[k * 2 + 1] * 70f) < 0.5f) open += 1f
        val openK = ((open / 16f - 0.35f) / 0.65f).coerceIn(0f, 1f)
        val targetAmp = 0.035f + 0.075f * openK * weatherWaves
        waveAmp += (targetAmp - waveAmp) * min(1f, dt * 0.5f)

        // ---- buoyancy on four hull points (bow, stern, port, starboard)
        val L = if (hullL > 0f) hullL else if (taxiHull) 4.08f else HALF_LEN * 0.8f; val B = (if (hullB > 0f) hullB else if (taxiHull) TaxiShift.HALF_BEAM else HALF_BEAM) * 0.85f
        var wakeSum = 0f
        fun wh(lx: Float, ly: Float): Float {
            val px = x + lx * c - ly * s; val py = y + lx * s + ly * c
            val wave = WakeWaves.sample(px, py)
            wakeSum += wave
            return Waves.height(px, py, time, waveAmp) + wave
        }
        val hb = wh(L, 0f); val hs = wh(-L, 0f); val hp = wh(0f, B); val hst = wh(0f, -B)
        // only going ahead: astern a hull doesn't plane and its bow doesn't climb (that sank the transom under the
        // water); going astern it sits a touch higher at the stern, as the prop wash lifts it
        val planing = (surge / 9f).coerceIn(0f, 1f)
        val lift = planing * (0.16f + 0.06f * trim) + (-surge / 4f).coerceIn(0f, 1f) * 0.05f + 0.022f * both * run
        val hump = sin(PI.toFloat() * (surge / 8f).coerceIn(0f, 1f)) * 0.10f * (1f - 0.45f * both)
        // hull point heights given current pose
        val zb = z + sin(pitch) * L; val zs = z - sin(pitch) * L
        val zp = z + sin(roll) * B; val zst = z - sin(roll) * B
        val draft = 0.258f   // equilibrium: k * draft = g, so the hull floats at the design waterline
        fun sub(hw: Float, zh: Float) = (hw + draft + lift - sink - zh)
        val db = sub(hb, zb); val ds = sub(hs, zs); val dp = sub(hp, zp); val dst = sub(hst, zst)
        val deep = ds - draft; if (sternAv.isNaN()) sternAv = deep; sternAv += (deep - sternAv) * min(1f, dt * 1.1f); sternDip = deep - sternAv
        val k = 38f; val damp = 6.5f
        fun f(d: Float) = if (d > 0) min(d, 0.6f) * k else 0f
        val fb = f(db); val fs = f(ds); val fp = f(dp); val fst = f(dst)
        val wet = (if (db > 0) 1 else 0) + (if (ds > 0) 1 else 0) + (if (dp > 0) 1 else 0) + (if (dst > 0) 1 else 0)
        val wasAir = airborne
        airborne = wet == 0
        // Damping is relative to the moving surface. Integrate the change in sampled height
        // directly, keeping the impulse independent of how many substeps read the same grid.
        val wake = 0.25f*wakeSum
        if (wet > 0 && lastWake.isFinite() && dt > 0f)
            vz += damp * (wake-lastWake).coerceIn(-0.15f,0.15f) * (wet*0.25f)
        lastWake = wake
        val fz = (fb + fs + fp + fst) / 4f - 9.81f - (if (wet > 0) damp * vz else 0f)
        vz += fz * dt
        z += vz * dt
        // pitch: buoyancy difference + the bow rising over the hump while getting on the plane
        // trim sets the running attitude: a few degrees bow-down trimmed in, bow-up trimmed out.
        // Trimmed right out and fast (gauge 85+), the hull porpoises like a real one: the bow climbs, the hull hops
        // clear, falls back and slaps the water (spray everywhere, the revs flare as the prop bites again), and is thrown
        // up again a little faster - "vam, vam, vam" - higher and quicker the further out and the faster you go.
        // Porpoising, a slow regular rock: the bow comes up, the hull lifts a little and comes back down, again and
        // again, about once a second (quicker and deeper the further out the trim and the faster the boat). It is an
        // overlay on the ride (porpPitch / porpZ), so the hull physics underneath stay calm. Every time the bow
        // comes back down it slaps the water (spray, the revs flare).
        val pk = ((trim - TRIM_PORPOISE) / (1f - TRIM_PORPOISE)).coerceIn(0f, 1f) * ((abs(surge) - 15f) / 12f).coerceIn(0f, 1f)
        porpoise += (pk - porpoise) * min(1f, dt * 0.9f)
        if (porpoise > 0.02f && !airborne) {
            val period = 1.5f - 0.5f * porpoise
            val before = porpPhase
            porpPhase += dt * 2f * PI.toFloat() / period
            // the slap: the phase passes the bottom of the cycle
            val bottom = 1.5f * PI.toFloat()
            val cyc = 2f * PI.toFloat()
            if (floor((porpPhase - bottom) / cyc) > floor((before - bottom) / cyc) && porpoise > 0.25f) {
                slam = max(slam, 0.4f + 0.6f * porpoise); splash = max(splash, 1.2f + 1.8f * porpoise)
            }
            if (porpPhase > 1000f * cyc) porpPhase -= 1000f * cyc
        }
        val tgtP: Float; val tgtZ: Float
        if (porpoise > 0f) {
            val ph = sin(porpPhase) + 0.22f * sin(2f * porpPhase + 0.8f)
            tgtP = porpoise * (0.095f * ph + 0.035f)             // +- 5.5 deg about a bow-up mean
            // the hop: the hull comes clear of the water (up to ~35 cm at full trim) and drops back quicker than it rose
            val hop = max(0f, sin(porpPhase - 0.9f)).let { it.pow(1.4f) }
            tgtZ = porpoise * (0.36f * hop - 0.03f)
        } else { tgtP = 0f; tgtZ = 0f }
        porpPitch += (tgtP - porpPitch) * min(1f, dt * 12f)
        porpZ += (tgtZ - porpZ) * min(1f, dt * 12f)
        slam *= exp(-dt * 7f)
        // flat out the bow rides high: up to ~15 deg at top speed trimmed for speed (more trimmed out)
        val flat = (abs(surge) / TOP_SPEED).coerceIn(0f, 1f)
        val runAttitude = 0.6f * trim + 0.15f + 3.2f * flat * flat * (0.8f + 0.2f * max(trim, 0f))
        // on the plane the bow leaves the water: it stops carrying the boat (the hull rides on its after part)
        val bowSupport = 1f - 0.85f * flat * flat
        val pTorque = (fb * bowSupport - fs) * 0.11f + (if (!airborne) hump * 9f + runAttitude * planing * 0.9f - (-surge / 4f).coerceIn(0f, 1f) * 0.25f - pitch * 6f + (loadTrim - 0.032f * both * run) * (6f + 8.4f * L) else -0.6f - pitch * 2.5f) - pitchRate * (if (airborne) 0.8f else 3.2f)
        pitchRate += pTorque * dt; pitch = (pitch + pitchRate * dt).coerceIn(-0.35f, 0.45f)
        val rTorque = (fp - fst) * 0.16f + (yawRate * surge * 0.05f).coerceIn(-0.2f, 0.2f) * 6f - roll * 5f + (if (airborne) 0f else (list + 0.075f * (tp - ts) * run) * (5f + 12.2f * B)) - rollRate * (if (airborne) 0.4f else 3.5f)
        rollRate += rTorque * dt; roll = (roll + rollRate * dt).coerceIn(-0.4f, 0.4f)
        if (wasAir && !airborne && vz < -1.2f) { splash = max(splash, -vz); bump = max(bump, -vz * 0.6f) }
        if (!airborne && vz < -2.5f) vz *= 0.6f
        bump *= exp(-dt * 4f); splash *= exp(-dt * 6f); wallHit *= exp(-dt * 6f)
    }

    /** how much of the hull is inside something of stone */
    private fun inStone(world: WorldMap): Float { var v = 0f; for (hi in HULL.indices) v += max(0f, world.solid(x + hullOff[hi * 2], y + hullOff[hi * 2 + 1]) - 0.5f); return v }
    private fun collide(world: WorldMap, dt: Float) {
        val c = cos(heading); val s = sin(heading)
        var hit = 0f; var kind = 0; var touching = 0
        impactCooldown -= dt
        world.posts(x, y, 8f, posts)
        world.piers(x, y, pierBoxes, pierPolys)
        // heading is fixed for the whole collide (only x/y get pushed), so rotate the hull
        // points once instead of in each of the four loops below, up to 6 iterations each
        for (i in HULL.indices) { val p = HULL[i]; val px = p[0] * hitL; val py = p[1] * hitB; hullOff[i * 2] = px * c - py * s; hullOff[i * 2 + 1] = px * s + py * c }
        // pier polygons had no bounding-box reject at all: every polygon x 10 hull points x
        // edges, every iteration. One bbox scan per polygon here pays for itself immediately.
        if (pierBox4.size < pierPolys.size * 4) pierBox4 = FloatArray(pierPolys.size * 4)
        for (pi in pierPolys.indices) {
            val poly = pierPolys[pi]; var mnx = Float.MAX_VALUE; var mny = Float.MAX_VALUE; var mxx = -Float.MAX_VALUE; var mxy = -Float.MAX_VALUE
            var vi = 0
            while (vi < poly.size) {
                if (poly[vi] < mnx) mnx = poly[vi]; if (poly[vi] > mxx) mxx = poly[vi]
                if (poly[vi + 1] < mny) mny = poly[vi + 1]; if (poly[vi + 1] > mxy) mxy = poly[vi + 1]
                vi += 2
            }
            pierBox4[pi * 4] = mnx; pierBox4[pi * 4 + 1] = mny; pierBox4[pi * 4 + 2] = mxx; pierBox4[pi * 4 + 3] = mxy
        }
        // another boat may shove you, never into a wall, never far in one step, never into the air
        val x0 = x; val y0 = y; var shoved = 0f; val stone = if (others.isEmpty() && Obstacles.npc.isEmpty() && Obstacles.boats.isEmpty()) 0f else inStone(world); val fresh = impactCooldown <= 0f
        for (iter in 0 until 6) {
            var iterKind = 0
            var pushX = 0f; var pushY = 0f; var deepest = 0f
            var deepVx = 0f; var deepVy = 0f   // velocity of the deepest box, if it is a boat under way (o[6], o[7])
            for (hi in HULL.indices) {
                val p = HULL[hi]
                val wx = x + hullOff[hi * 2]; val wy = y + hullOff[hi * 2 + 1]
                val sol = world.solid(wx, wy)
                if (sol > 0.5f) {
                    var (gx, gy) = world.toWater(wx, wy)
                    if (hypot(gx, gy) < 1e-3f) { gx = x - wx; gy = y - wy }
                    val l = hypot(gx, gy).coerceAtLeast(1e-4f)
                    val depth = (sol - 0.5f) * 1.2f + 0.05f
                    pushX += gx / l * depth; pushY += gy / l * depth
                    if (depth > deepest) { deepest = depth; iterKind = 1; deepLX = p[0] * hitL; deepLY = p[1] * hitB }
                }
            }
            for (pp in posts) for (hi in HULL.indices) {
                val p = HULL[hi]
                val wx = x + hullOff[hi * 2]; val wy = y + hullOff[hi * 2 + 1]
                val dx = wx - pp[0]; val dy = wy - pp[1]; val d = hypot(dx, dy)
                if (d < 0.75f && d > 1e-4f) { pushX += dx / d * (0.75f - d); pushY += dy / d * (0.75f - d); if (0.75f - d > deepest) { deepest = 0.75f - d; iterKind = 4; deepLX = p[0] * hitL; deepLY = p[1] * hitB } }      // 4: a pole in the water (bricola / palina)
            }
            // oriented boxes: vaporetto pontoons and gangways, then line piers
            val npcList = if (ghostMoving) EMPTY_BOXES else Obstacles.npc
            obstacleLists[0] = Obstacles.stops; obstacleLists[1] = pierBoxes; obstacleLists[2] = Obstacles.boats
            obstacleLists[3] = Obstacles.moored; obstacleLists[4] = npcList; obstacleLists[5] = Obstacles.bridges
            obstacleLists[6] = Obstacles.landmarkBridges; obstacleLists[7] = others; obstacleLists[8] = RaceWater.solid
            for (list in obstacleLists) for (o in list!!) {
                // oriented box: x, y, rotation, half length, half width (reject before anything else)
                if (abs(o[0] - x) > o[3] + 9f || abs(o[1] - y) > o[3] + 9f) continue
                // bridge abutments and the low ends of the arches (the Rialto's too) are stone
                // a boat under way (NPC or another player): its material + 10, so the game can tell it from a moored one
                val lk = if (list === Obstacles.boats) 3 else if (list === npcList || list === others) o[5].toInt() + 10 else if (list === Obstacles.moored) o[5].toInt() else if (list === Obstacles.bridges || list === Obstacles.landmarkBridges) 1 else 2
                val oc = cos(o[2]); val os = sin(o[2])
                for (hi in HULL.indices) {
                    val p = HULL[hi]
                    val wx = x + hullOff[hi * 2]; val wy = y + hullOff[hi * 2 + 1]
                    val dx = wx - o[0]; val dy = wy - o[1]
                    val lx = dx * oc + dy * os; val ly = -dx * os + dy * oc
                    val px = o[3] - abs(lx); val py = o[4] - abs(ly)
                    if (px <= 0f || py <= 0f) continue
                    if (px < py) { val sgn = if (lx >= 0) 1f else -1f; pushX += oc * sgn * px; pushY += os * sgn * px; if (px > deepest) { deepest = px; iterKind = lk; deepLX = p[0] * hitL; deepLY = p[1] * hitB; deepVx = if (o.size > 7) o[6] else 0f; deepVy = if (o.size > 7) o[7] else 0f } }
                    else { val sgn = if (ly >= 0) 1f else -1f; pushX += -os * sgn * py; pushY += oc * sgn * py; if (py > deepest) { deepest = py; iterKind = lk; deepLX = p[0] * hitL; deepLY = p[1] * hitB; deepVx = if (o.size > 7) o[6] else 0f; deepVy = if (o.size > 7) o[7] else 0f } }
                }
            }
            // wooden docks drawn as areas: hull points inside the outline are pushed out through the nearest edge
            for (pi in pierPolys.indices) {
                val poly = pierPolys[pi]
                // whole polygon out of hull reach (9 m covers the longest hull offset): skip it
                if (x + 9f < pierBox4[pi * 4] || x - 9f > pierBox4[pi * 4 + 2] || y + 9f < pierBox4[pi * 4 + 1] || y - 9f > pierBox4[pi * 4 + 3]) continue
                val n = poly.size / 2
                for (hi in HULL.indices) {
                    val wx = x + hullOff[hi * 2]; val wy = y + hullOff[hi * 2 + 1]
                    var inside = false; var j = n - 1
                    for (i in 0 until n) {
                        val xi = poly[i * 2]; val yi = poly[i * 2 + 1]; val xj = poly[j * 2]; val yj = poly[j * 2 + 1]
                        if ((yi > wy) != (yj > wy) && wx < (xj - xi) * (wy - yi) / (yj - yi + 1e-9f) + xi) inside = !inside
                        j = i
                    }
                    if (!inside) continue
                    var best = Float.MAX_VALUE; var bnx = 0f; var bny = 0f; j = n - 1
                    for (i in 0 until n) {
                        val ax = poly[j * 2]; val ay = poly[j * 2 + 1]; val bx = poly[i * 2]; val by = poly[i * 2 + 1]
                        val ex = bx - ax; val ey = by - ay; val el = ex * ex + ey * ey
                        val tt = if (el < 1e-9f) 0f else (((wx - ax) * ex + (wy - ay) * ey) / el).coerceIn(0f, 1f)
                        val qx = ax + ex * tt - wx; val qy = ay + ey * tt - wy; val d = hypot(qx, qy)
                        if (d < best) { best = d; bnx = qx; bny = qy }
                        j = i
                    }
                    if (best < 1e9f && best > 1e-5f) { pushX += bnx / best * (best + 0.05f); pushY += bny / best * (best + 0.05f); if (best + 0.05f > deepest) { deepest = best + 0.05f; iterKind = 2 } }
                }
            }
            if (deepest <= 0f) break
            touching = 1; if (kind == 0) kind = iterKind
            val pl = hypot(pushX, pushY).coerceAtLeast(1e-4f)
            val nx = pushX / pl; val ny = pushY / pl
            val afloat = iterKind == 3 || iterKind >= 10; val far = if (afloat) min(min(deepest, 0.15f), max(0f, SHOVE - shoved)) else min(deepest, 0.5f); if (afloat) shoved += far
            x += nx * far; y += ny * far
            val vx = surge * c - sway * s; val vy = surge * s + sway * c
            val vn = vx * nx + vy * ny
            // closing speed against the other boat, not just ours into a wall: a friend ramming a stationary
            // boat used to impart nothing (vn was 0) and shove through by push-out alone, so the two phones
            // disagreed about whether a hit happened. The impact and the knock now go by relative velocity.
            val vnRel = vn - (deepVx * nx + deepVy * ny)
            if (vnRel < 0) {
                if (-vnRel > hit) {
                    hitNx = nx; hitNy = ny; hitLX = deepLX; hitLY = deepLY
                    // how square the bow met it; a hard hit square-on throws the hull up the wall (bow already up:
                    // it climbs; bow down: it digs in and the stern kicks up)
                    val headOn = (-(nx * c + ny * s)).coerceIn(0f, 1f)
                    lastHeadOn = headOn
                    if (-vnRel > 4f && headOn > 0.45f && iter == 0 && (fresh || !afloat)) {
                        val kick = (-vnRel - 4f).coerceAtMost(if (afloat) 7f else 99f) * headOn
                        if (pitch >= -0.03f) { pitchRate += 0.11f * kick; vz += 0.16f * kick } else { pitchRate -= 0.09f * kick; vz += 0.06f * kick }
                    }
                    // a blow on the side rolls it away from the wall
                    val side = nx * (-s) + ny * c
                    if (-vnRel > 3f) rollRate += side * (-vnRel) * 0.06f
                }
                hit = max(hit, -vnRel)
                if (vn < 0) {
                    val rvx = vx - 1.35f * vn * nx; val rvy = vy - 1.35f * vn * ny
                    surge = (rvx * c + rvy * s) * 0.75f; sway = (-rvx * s + rvy * c) * 0.75f
                } else {
                    // he hit us: knocked away along the blow, so his screen and ours tell the same story
                    val knock = min(-vnRel * 0.55f, 5f)
                    val kvx = vx + nx * knock; val kvy = vy + ny * knock
                    surge = kvx * c + kvy * s; sway = -kvx * s + kvy * c
                }
                yawRate += (nx * s - ny * c) * vnRel * 0.08f
            }
        }
        if (shoved > 0f && inStone(world) > stone + 0.25f) { x = x0; y = y0 }
        contact = if (touching > 0) kind else 0
        // only a real, new impact throws spray and counts as a hit: resting against a pontoon or brushing a moving
        // vaporetto used to re-trigger the impact spray every frame (thousands of sprites behind the motor)
        if (hit > 1.8f && impactCooldown <= 0f) {
            bump = max(bump, hit); wallHit = max(wallHit, hit); impact = hit; impactKind = kind; impactCooldown = 0.6f; impactHeadOn = lastHeadOn
            impactNx = hitNx; impactNy = hitNy; impactLX = hitLX; impactLY = hitLY
        } else if (hit > 0f) bump = max(bump, min(hit, 1.2f))
        // scraping along a quay at speed (sliding contact, no big impact)
        scrape = if (contact == 1 && abs(surge) > 3f && hit < 1.8f) scrape + dt else max(0f, scrape - dt * 2f)
    }
}
