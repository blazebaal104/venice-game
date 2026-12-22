// Every boat's helm, for the driver and the dashboard: where the person sits, the wheel (or the tiller), where the feet
// go, how the engine is started (a key, twin keys, a push button, race buttons under a flip cover, the pull cord of a
// small outboard, the start button on a tiller) and the instrument panel on the console with its style.
//
// All in the boat's own frame, metres (x to the bow, y to port, z up; the origin where the game's boat is), so the
// driver, the moving parts (key, buttons, cover, cord) and the panel are placed with the boat's frame alone. The bought
// hulls' numbers are read off their Blender scripts (tools/blender/boats/venice: the 'wheel', 'dash', seat and console
// objects) in the hull's own coordinates; forBoat() moves them by the hull's centre. The starter's come from its
// console (tools/blender/build_boat.py build_console) through the boat file's stretch (Boat.KX, KY, SCALE).
//
// The start is one timeline shared by the hand (render/Driver), the parts (render/HelmParts) and the engine
// (GameRenderer: the engine catches at [Start.fireAt]); pure maths, so it is the same everywhere.
package com.blazebaal.venice.core

import kotlin.math.*

object Helms {
    enum class Kind { KEY, KEY2, BUTTON, COVER2, CORD, THUMB }
    /** how the engine is started: [p1] (and [p2], the second key or button) on a surface facing [face] (unit, the way
     *  out of the surface towards the hand), with the hand [hand] (0 left / port, 1 right / starboard) */
    class Start(val kind: Kind, val p1: FloatArray, val face: FloatArray, val hand: Int = 1, val p2: FloatArray? = null,
                /** CORD: the way the cord is pulled; COVER2: the cover's hinge side (up) */
                val dir: FloatArray? = null) {
        /** seconds from the request to the engine starting (or stopping). On: the power comes on first (the key to ON,
         *  a first press of the button), the dashboard checks its gauges (core/Instruments, 1.5 s), then START cranks */
        fun fireAt(on: Boolean) = if (!on) when (kind) { Kind.KEY, Kind.KEY2 -> 0.55f; Kind.BUTTON, Kind.COVER2, Kind.THUMB, Kind.CORD -> 0.45f }
                                  else when (kind) { Kind.KEY, Kind.KEY2 -> 2.3f; Kind.BUTTON -> 2.25f; Kind.COVER2 -> 2.3f; Kind.CORD -> 0.66f; Kind.THUMB -> 2.05f }
        /** when the starter motor is heard (one per engine) */
        fun crankAt(on: Boolean): FloatArray = if (!on) floatArrayOf() else when (kind) {
            Kind.KEY -> floatArrayOf(1.95f); Kind.KEY2 -> floatArrayOf(1.95f, 2.8f); Kind.BUTTON -> floatArrayOf(1.92f)
            Kind.COVER2 -> floatArrayOf(2.06f); Kind.CORD -> floatArrayOf(0.5f); Kind.THUMB -> floatArrayOf(1.82f)
        }
        fun duration(on: Boolean) = if (!on) (if (kind == Kind.KEY || kind == Kind.KEY2) 0.95f else 0.85f)
                                    else when (kind) { Kind.KEY -> 2.85f; Kind.KEY2 -> 3.6f; Kind.BUTTON -> 2.75f; Kind.COVER2 -> 2.8f; Kind.CORD -> 1.35f; Kind.THUMB -> 2.35f }
        /** when the boat's power comes on (on) or goes (off): the first click of the key, the first press */
        fun powerAt(on: Boolean) = if (!on) when (kind) { Kind.KEY, Kind.KEY2 -> 0.45f; Kind.CORD -> 0.45f; else -> 0.42f }
                                   else when (kind) { Kind.KEY, Kind.KEY2 -> 0.36f; Kind.BUTTON -> 0.42f; Kind.COVER2 -> 0.56f; Kind.THUMB -> 0.3f; Kind.CORD -> 9f }
    }
    /** the instrument panel: its top-left corner, the way to its right and down (unit), its size (m), and the style */
    class Panel(val origin: FloatArray, val right: FloatArray, val down: FloatArray, val w: Float, val h: Float, val style: Int)
    class Helm(val seat: FloatArray, val wheel: FloatArray?, val up: FloatArray, val toward: FloatArray, val feet: FloatArray,
               /** a tiller boat: where the steering hand holds it, and the tiller's root at the engine */
               val tiller: FloatArray?, val tillerRoot: FloatArray?, val start: Start, val panel: Panel?)

    // ---- the styles of the dashboards (render/HelmParts draws them)
    const val S_STARTER = 0; const val S_SPORT = 1; const val S_RACE = 2; const val S_GLASS = 3; const val S_WORK = 4
    const val S_LUXURY = 5; const val S_WHALER = 6; const val S_OPEN = 7; const val S_DIGITAL = 8; const val S_CLASSIC = 9; const val S_TAXI = 10

    private val UP = floatArrayOf(0f, 0f, 1f); private val AFT = floatArrayOf(-1f, 0f, 0f)
    private fun v(vararg a: Float): FloatArray = a
    /** a flat panel on a console top (horizontal): x0..x1 fore and aft, y0..y1 across, at height z. The image's right is
     *  to starboard, its top forward (the driver looks forward over it) */
    private fun flat(x0: Float, x1: Float, y0: Float, y1: Float, z: Float, style: Int) =
        Panel(v(x1, y1, z), v(0f, -1f, 0f), v(-1f, 0f, 0f), y1 - y0, x1 - x0, style)
    /** a panel on an aft-facing face at x: y0..y1 across, z0..z1 up */
    private fun face(x: Float, y0: Float, y1: Float, z0: Float, z1: Float, style: Int) =
        Panel(v(x, y1, z1), v(0f, -1f, 0f), v(0f, 0f, -1f), y1 - y0, z1 - z0, style)
    /** the bought hulls' wheels lean their top aft (the scripts' rims: -0.5 sin, cos, 0.86 sin) */
    private val HULL_UP = floatArrayOf(-0.5f / 0.9950f, 0.86f / 0.9950f)
    private val HULL_TOWARD = floatArrayOf(-0.86f / 0.9950f, -0.5f / 0.9950f)

    /** the starter's helm in boat metres (its console: build_boat.py), from the boat file's units */
    private fun sx(x: Float) = (x * Boat.KX - Boat.MESH_CX) * Boat.SCALE
    private fun sy(y: Float) = y * Boat.KY * Boat.SCALE
    private fun sz(z: Float) = z * Boat.SCALE
    val STARTER: Helm by lazy {
        // the dash: from (1.70, 0.78) up to (2.06, 1.005), +-0.255 across; the wheel's middle at (1.801, 0, 0.9785)
        val dx = 0.848f; val dz = 0.530f; val nx = -0.530f; val nz = 0.848f
        fun dash(s: Float, y: Float, off: Float) = v(sx(1.70f + dx * s + nx * off), sy(y), sz(0.78f + dz * s + nz * off))
        val dl = 0.4245f
        val o = dash(dl - 0.05f, 0.255f, 0.03f); val a = dash(dl - 0.05f, -0.255f, 0.03f); val b = dash(0.05f, 0.255f, 0.03f)
        val r = norm(v(a[0] - o[0], a[1] - o[1], a[2] - o[2])); val d = norm(v(b[0] - o[0], b[1] - o[1], b[2] - o[2]))
        val panel = Panel(o, r, d, dist(o, a), dist(o, b), S_STARTER)
        val key = dash(0.10f, -0.215f, 0.032f)
        val faceN = norm(v(nx * Boat.KX, 0f, nz))
        // the driver at it in boat metres too (render/Driver used to work in the boat file's units): the seat, a round
        // 34 cm wheel on the shaft (render/DashRender draws it), laid back like the dash, its axis square to it
        val up = norm(v(dx * Boat.KX, 0f, dz)); val tw = v(-up[2], 0f, up[0])
        Helm(Dashes.STARTER_SEAT, Dashes.STARTER_WHEEL, v(up[0], up[2]), v(tw[0], tw[2]), v(sx(1.62f), sz(0.17f)), null, null, Start(Kind.KEY, key, faceN), panel)
    }
    /** the water taxi (tools/blender/boats/taxi_geo.py build_helm): the dark dash panel across the cockpit front facing aft */
    val TAXI: Helm by lazy {
        val panel = face(1.628f, -0.84f, -0.12f, 0.85f, 1.0f, S_TAXI)
        Helm(v(0f, 0f, 0f), null, v(0.848f, 0.53f), v(-0.53f, 0.848f), v(0f, 0f), null, null, Start(Kind.KEY, v(1.626f, -0.78f, 0.90f), AFT), panel)
    }

    /** the helm of a job's boat, by its catalogue model; null: its wheelhouse is closed (or too low to sit in), nobody is
     *  drawn inside. The job boats built for the player come with theirs */
    fun service(model: String): Helm? = if (model == "idroambulanza") AMBULANCE else if (model == "polizia_pilotina") PILOTINA else if (model == "trasporti") MOTOTOPO else null
    /** the police launch's second helm, out in the cockpit behind the cabin (tools/blender/jobs/police_boat.py: SEAT, WHEEL, UPV, TOW) */
    val PILOTINA by lazy { Helm(v(-1.70f, -0.56f, 1.285f), v(-1.265f, -0.56f, 1.585f, 0.172f), v(0.5f / 0.995f, 0.86f / 0.995f), v(-0.86f / 0.995f, 0.5f / 0.995f), v(-1.36f, 0.83f), null, null, Start(Kind.KEY, v(-1.114f, -0.36f, 1.434f), v(-0.634f, 0f, 0.773f)), null) }
    /** the ambulance's helm under its hood, to starboard (tools/blender/jobs/ambulance.py; core/AmbBoat) */
    private val AMBULANCE by lazy { Helm(AmbBoat.HELM_SEAT, v(1.48f, -0.42f, 1.26f, 0.19f), v(0.503f, 0.864f), v(-0.864f, 0.503f), v(1.50f, 0.47f), null, null, Start(Kind.KEY, v(1.801f, -0.645f, 1.274f), v(-0.5f, 0f, 0.866f)), null) }

    /** the cargo barge's steering place, aft under its shelter (tools/blender/jobs/cargo_boat.py shelter, wheel) */
    val MOTOTOPO by lazy { Helm(v(-4.31f, 0f, 1.095f), v(-3.72f, 0f, 1.30f, 0.20f), v(0.5f, 0.866f), v(-0.866f, 0.5f), v(-3.70f, 0.60f), null, null, Start(Kind.KEY, v(-3.53f, -0.30f, 1.186f), v(-0.42f, 0f, 0.907f)), null) }

    /** a bought boat's helm, in boat metres ([centre]: the hull's middle, HullModel.centre; [ex], [ez]: its engine's
     *  place on the transom and [k] its scale, for the tiller boats) */
    fun forBoat(id: String, centre: Float, ex: Float = 0f, ez: Float = 0f, k: Float = 1f): Helm? {
        val h = raw(id, ex, ez, k) ?: return null
        fun m(p: FloatArray?) = p?.let { floatArrayOf(it[0] - centre, it[1], it[2]) }
        val st = h.start
        return Helm(m(h.seat)!!, h.wheel?.let { floatArrayOf(it[0] - centre, it[1], it[2], it[3]) }, h.up, h.toward, floatArrayOf(h.feet[0] - centre, h.feet[1]),
            m(h.tiller), m(h.tillerRoot), Start(st.kind, m(st.p1)!!, st.face, st.hand, m(st.p2), st.dir),
            h.panel?.let { p -> Panel(m(p.origin)!!, p.right, p.down, p.w, p.h, p.style) })
    }
    private fun console(seat: FloatArray, wheel: FloatArray, feet: FloatArray, start: Start, panel: Panel) =
        Helm(seat, wheel, HULL_UP, HULL_TOWARD, feet, null, null, start, panel)
    private fun raw(id: String, ex: Float, ez: Float, k: Float): Helm? = when (id) {
        // a sporty open: the key on the dash top to starboard, black dials with blue rings
        "adriatic" -> console(v(-0.50f, -0.06f, 0.84f), v(-0.14f, -0.06f, 1.22f, 0.17f), v(-0.18f, 0.31f),
            Start(Kind.KEY, v(0.13f, -0.235f, 1.276f), UP), flat(0.10f, 0.46f, -0.27f, 0.27f, 1.272f, S_SPORT))
        // the race boat: two red start buttons under a flip cover on the dash face, pressed with the left hand
        "albatro" -> Helm(v(-0.08f, -0.30f, 0.59f), v(0.62f, -0.30f, 1.06f, 0.17f), floatArrayOf(-0.447f, 0.894f), floatArrayOf(-0.894f, -0.447f), v(0.42f, 0.29f),
            null, null, Start(Kind.COVER2, v(0.79f, -0.075f, 0.845f), AFT, hand = 0, p2 = v(0.79f, -0.005f, 0.845f), dir = UP), face(0.795f, -0.60f, 0.06f, 0.78f, 0.912f, S_RACE))
        // a big glass display on the console top; the key on the console's aft face
        "asmarine" -> console(v(-0.55f, -0.08f, 1.534f), v(-0.10f, -0.08f, 1.604f, 0.17f), v(-0.22f, 0.735f),
            Start(Kind.KEY, v(0.046f, -0.24f, 1.42f), AFT), flat(0.06f, 0.40f, -0.30f, 0.30f, 1.612f, S_GLASS))
        // the Venetians' work boat: two plain dials, the key low on the console's aft face
        "cofano" -> console(v(-0.38f, -0.12f, 0.65f), v(-0.03f, -0.12f, 0.92f, 0.16f), v(-0.05f, 0.13f),
            Start(Kind.KEY, v(0.086f, -0.22f, 0.70f), AFT), flat(0.11f, 0.43f, -0.27f, 0.27f, 0.905f, S_WORK))
        // twin engines: two keys side by side on the dash top, turned one after the other; two screens and chrome dials
        "keylargo" -> console(v(-0.50f, -0.57f, 0.82f), v(0.34f, -0.57f, 1.17f, 0.18f), v(-0.15f, 0.23f),
            Start(Kind.KEY2, v(0.142f, -0.86f, 0.80f), AFT, p2 = v(0.142f, -0.78f, 0.80f)), flat(0.46f, 0.78f, -0.92f, -0.12f, 1.25f, S_LUXURY))
        // the Whaler: white faces in chrome, the key on the console's aft face
        "montauk" -> console(v(-0.76f, -0.05f, 0.825f), v(-0.25f, -0.05f, 1.25f, 0.17f), v(-0.45f, 0.31f),
            Start(Kind.KEY, v(-0.153f, -0.25f, 1.02f), AFT), flat(-0.05f, 0.26f, -0.29f, 0.29f, 1.285f, S_WHALER))
        "selemar" -> console(v(-0.42f, -0.16f, 0.79f), v(-0.04f, -0.16f, 1.16f, 0.158f), v(-0.10f, 0.27f),
            Start(Kind.KEY, v(0.116f, -0.25f, 0.95f), AFT), flat(0.14f, 0.46f, -0.29f, 0.29f, 1.172f, S_OPEN))
        // the bowrider: a digital display and a push button START / STOP on the console top
        "shadow" -> console(v(-0.32f, -0.48f, 0.73f), v(0.13f, -0.50f, 1.05f, 0.17f), v(0.0f, 0.26f),
            Start(Kind.BUTTON, v(0.25f, -0.30f, 1.088f), UP), flat(0.21f, 0.57f, -0.70f, -0.26f, 1.078f, S_DIGITAL))
        // the varnished topa: cream dials in chrome bezels, the key on the console's aft face
        "topa" -> console(v(-0.55f, -0.52f, 0.615f), v(-0.21f, -0.52f, 0.91f, 0.17f), v(-0.20f, 0.08f),
            Start(Kind.KEY, v(-0.094f, -0.36f, 0.66f), AFT), flat(-0.07f, 0.27f, -0.66f, -0.30f, 0.917f, S_CLASSIC))
        // the tiller boats: no console. The topetta's small outboard is started by its pull cord (the handle on the
        // front of the cowl, pulled forward); the barchino's by the start button on its tiller
        "topetta" -> {
            val root = v(ex - 0.06f * k, 0f, ez + 0.30f * k)
            val grip = v(root[0] + 0.62f, -0.06f, root[2] + 0.10f)
            Helm(v(-1.97f, 0f, 0.515f), null, v(0f, 1f), v(-1f, 0f), v(-1.62f, 0.12f), grip, root,
                Start(Kind.CORD, v(ex - 0.09f * k, 0.05f, ez + 0.66f * k), v(1f, 0f, 0f), dir = norm(v(1f, 0f, 0.25f))), null)
        }
        "barchino" -> {
            val root = v(ex - 0.06f * k, 0f, ez + 0.30f * k)
            val grip = v(root[0] + 0.60f, -0.05f, root[2] + 0.12f)
            Helm(v(-1.86f, 0.12f, 0.52f), null, v(0f, 1f), v(-1f, 0f), v(-1.45f, 0.09f), grip, root,
                Start(Kind.THUMB, v(root[0] + 0.30f, -0.05f, root[2] + 0.13f), UP), null)
        }
        else -> null
    }

    // ---- the start's timeline, the same for the hand and the parts
    private fun sm(u: Float): Float { val x = u.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }
    private fun ramp(t: Float, a: Float, b: Float) = sm((t - a) / (b - a))
    /** how far the hand has left the wheel (0 on it .. 1 at the key/button) */
    fun reach(s: Start, t: Float, on: Boolean): Float {
        val d = s.duration(on); val back = if (s.kind == Kind.THUMB) 0.2f else 0.35f
        return if (t < 0f || t > d) 0f else min(ramp(t, 0f, if (s.kind == Kind.THUMB) 0.2f else 0.33f), 1f - ramp(t, d - back, d))
    }
    /** the key's turn (rad): 0 OFF, 0.3 ACC, 0.6 ON, 1.2 START; [which] 0 the first key, 1 the second. On: to ON, held
     *  there while the gauges check themselves, then to START until the engine catches, then back to ON */
    fun keyAngle(s: Start, t: Float, on: Boolean, running: Boolean, which: Int = 0): Float {
        val rest = if (running) 0.6f else 0f
        if (t < 0f) return rest
        if (!on) return if (which == 0 || s.kind == Kind.KEY2) 0.6f - 0.6f * ramp(t, 0.35f, 0.55f) else 0f
        val second = s.kind == Kind.KEY2 && which == 1
        val t0 = if (second) 2.62f else 0.30f
        val st = if (second) 2.72f else 1.85f
        val back = if (second) 3.15f else (if (s.kind == Kind.KEY2) 2.30f else 2.35f)
        return when {
            t < t0 -> 0f
            t < st -> 0.6f * ramp(t, t0, t0 + 0.12f)
            t < back -> 0.6f + 0.6f * ramp(t, st, st + 0.08f)
            else -> 1.2f - 0.6f * ramp(t, back, back + 0.12f)
        }
    }
    /** the boat's power as a key turn (for core/Instruments): the key itself, or ON from the first press on */
    fun power(s: Start, t: Float, on: Boolean, running: Boolean): Float {
        if (t < 0f) return if (running) 0.6f else 0f
        return when (s.kind) {
            Kind.KEY -> keyAngle(s, t, on, running)
            Kind.KEY2 -> max(keyAngle(s, t, on, running, 0), keyAngle(s, t, on, running, 1))
            else -> if (on) (if (t >= s.powerAt(true) && s.kind != Kind.CORD) 0.6f else 0f) else (if (t >= s.powerAt(false)) 0f else 0.6f)
        }
    }
    /** how far a button is pushed in (0..1); [which] for the race boat's two. On: a short press for the power, then the
     *  start held while the engine cranks */
    fun press(s: Start, t: Float, on: Boolean, which: Int = 0): Float = when (s.kind) {
        Kind.BUTTON -> if (!on) ramp(t, 0.33f, 0.42f) * (1f - ramp(t, 0.5f, 0.6f))
                       else max(ramp(t, 0.33f, 0.42f) * (1f - ramp(t, 0.5f, 0.6f)), ramp(t, 1.85f, 1.92f) * (1f - ramp(t, 2.3f, 2.4f)))
        Kind.THUMB -> if (!on) ramp(t, 0.22f, 0.3f) * (1f - ramp(t, 0.45f, 0.55f))
                      else max(ramp(t, 0.22f, 0.3f) * (1f - ramp(t, 0.36f, 0.44f)), ramp(t, 1.75f, 1.82f) * (1f - ramp(t, 2.1f, 2.18f)))
        Kind.COVER2 -> if (!on) (if (which == 0) ramp(t, 0.33f, 0.4f) * (1f - ramp(t, 0.5f, 0.58f)) else 0f)
                       else if (which == 0) ramp(t, 0.5f, 0.56f) * (1f - ramp(t, 0.74f, 0.8f)) else ramp(t, 2.0f, 2.06f) * (1f - ramp(t, 2.3f, 2.36f))
        else -> 0f
    }
    /** the race boat's cover (0 down .. 1 up, flipped open to press the buttons) */
    fun cover(s: Start, t: Float, on: Boolean): Float = if (s.kind != Kind.COVER2 || t < 0f) 0f
        else if (!on) ramp(t, 0.25f, 0.33f) * (1f - ramp(t, 0.62f, 0.72f)) else ramp(t, 0.3f, 0.45f) * (1f - ramp(t, 2.4f, 2.55f))
    /** the pull cord: metres out of the cowl */
    fun cord(s: Start, t: Float, on: Boolean): Float = if (s.kind != Kind.CORD || !on || t < 0f) 0f
        else 0.5f * ramp(t, 0.42f, 0.62f) * (1f - ramp(t, 0.66f, 0.98f))
    /** where the hand's fingertips are and which way the hand comes at them; the roll of the wrist (rad) */
    class Goal { val tip = FloatArray(3); val face = FloatArray(3); var roll = 0f; var w = 0f }
    fun goal(s: Start, t: Float, on: Boolean, running: Boolean, out: Goal): Goal {
        out.w = reach(s, t, on); out.roll = 0f
        for (i in 0..2) { out.tip[i] = s.p1[i]; out.face[i] = s.face[i] }
        when (s.kind) {
            Kind.KEY -> out.roll = keyAngle(s, t, on, running) - (if (on) 0f else 0.6f)
            Kind.KEY2 -> {
                // the second key after the first
                val mv = if (on) ramp(t, 2.45f, 2.6f) else 0f
                val p2 = s.p2 ?: s.p1
                for (i in 0..2) out.tip[i] = s.p1[i] + (p2[i] - s.p1[i]) * mv
                out.roll = if (mv < 0.5f) keyAngle(s, t, on, running, 0) - (if (on) 0f else 0.6f) else keyAngle(s, t, on, running, 1)
            }
            Kind.BUTTON, Kind.THUMB -> { val p = press(s, t, on); for (i in 0..2) out.tip[i] -= s.face[i] * (0.012f * p - 0.008f * (1f - p)) }
            Kind.COVER2 -> {
                // first the cover's edge (lift it), then button one, then button two
                val p2 = s.p2 ?: s.p1
                val up = s.dir ?: UP
                val lift = cover(s, t, on)
                val atTwo = if (on) ramp(t, 1.88f, 1.98f) else 0f
                val onCover = 1f - ramp(t, 0.42f, 0.5f)
                for (i in 0..2) {
                    val base = s.p1[i] + (p2[i] - s.p1[i]) * atTwo
                    out.tip[i] = base + up[i] * (0.05f * onCover + 0.03f * lift * onCover) - s.face[i] * (0.012f * (press(s, t, on, 0) + press(s, t, on, 1)))
                }
                out.roll = -0.5f * lift * onCover
            }
            Kind.CORD -> {
                val c = cord(s, t, on); val d = s.dir ?: s.face
                for (i in 0..2) out.tip[i] = s.p1[i] + d[i] * c
            }
        }
        return out
    }

    fun norm(a: FloatArray): FloatArray { val l = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).coerceAtLeast(1e-6f); return floatArrayOf(a[0] / l, a[1] / l, a[2] / l) }
    private fun dist(a: FloatArray, b: FloatArray) = sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2))
}
