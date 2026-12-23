// Every boat's dashboard, as a real object: a raked binnacle facing the driver's eyes with real-size instruments in it
// (85 mm speedometer and tachometer, 52 mm small gauges, LED warning lamps, LCD windows, glass screens), a switch panel
// beside the key, and the steering wheel's look. Pure data and maths (no Android): render/DashRender builds the meshes
// from it, the logic tests check that nothing overlaps, that every instrument is the size of a real one and that the
// wheel doesn't hide the main gauges from the driver's eyes.
//
// Frames: everything is in the boat's frame (metres; x to the bow, y to port, z up) like core/Helms. A binnacle face
// has its own 2D frame: x to the driver's right (starboard), y up the face, origin at its middle.
package com.blazebaal.venice.core

import kotlin.math.*

object Dashes {
    // ---- what a dial shows (also the LCD windows inside them)
    enum class G { SPEED, RPM, FUEL, TEMP, OIL, VOLT, TRIM, DEPTH, COMPASS, WATER, HOURS, CLOCK, TRIP }
    // ---- the warning and status lamps
    enum class L { CHECK, OIL, TEMP, BATT, FUEL, RUN, NAV, ANCHOR, SPOT, BILGE, TRIM, SHALLOW, KILL, FARE, SIREN, BEACON }
    // ---- the switches (the main ones can be tapped in the helm view)
    enum class Sw { NAV, ANCHOR, BILGE, HORN, SPOT, WIPER, BLOWER, RADIO, PUMP, SIREN, BEACON, OXYGEN, CABIN }
    enum class SwType { ROCKER, TOGGLE, PUSH }
    /** the glass displays */
    enum class Scr { MFD, ENGINES, NAV, DIGITAL, RADIO, RACE, MAP, LOAD }

    /** a dial's face */
    enum class Face { WHITE, BLACK, CREAM, BLUE, CARBON, SILVER }
    /** the ring round it */
    enum class Bezel { CHROME, STEEL, BLACK, BRASS }
    /** the binnacle's face and the switch panel */
    enum class Plate { MATTE, GELCOAT, CARBON, WOOD, LEATHER, TEAK, RUBBER }
    /** the wheel */
    enum class WheelKind { SPORT, CLASSIC_WOOD, WORK, RACE, LUXURY }

    class Gauge(val g: G, val x: Float, val y: Float, val d: Float, val lcd: G? = null) { val r get() = d / 2 }
    class Screen(val kind: Scr, val x: Float, val y: Float, val w: Float, val h: Float)
    class Lamp(val l: L, val x: Float, val y: Float, val d: Float = LAMP)
    class Switch(val s: Sw, val type: SwType, val x: Float, val y: Float)

    /** a flat surface with things on it: [c] its middle, [rx] its right, [uy] its up, [n] out of it towards the
     *  driver (all unit, boat frame), [w] x [h] metres; [depth] how deep the box behind it goes */
    class Surface(val c: FloatArray, val rx: FloatArray, val uy: FloatArray, val n: FloatArray, val w: Float, val h: Float, val depth: Float) {
        /** a point of the face (x right, y up, [out] metres out of it) in the boat's frame */
        fun at(x: Float, y: Float, out: Float = 0f, o: FloatArray = FloatArray(3)): FloatArray {
            for (i in 0..2) o[i] = c[i] + rx[i] * x + uy[i] * y + n[i] * out
            return o
        }
    }

    /** the look of a boat's instruments: their faces, bezels, the plate, the needles and the backlight's colour */
    class Look(val face: Face, val bezel: Bezel, val plate: Plate, val sub: Plate, val needle: Int, val back: Int, val accent: Int,
               val wheel: WheelKind, val brand: String, /** a visor over the binnacle (sun shade) */ val hood: Boolean)

    class Dash(
        val id: String, val look: Look,
        val face: Surface, val gauges: List<Gauge>, val screens: List<Screen>, val lamps: List<Lamp>,
        /** the switch panel beside the key, its switches, a 12 V socket, a USB socket, a cup holder */
        val sub: Surface?, val switches: List<Switch>, val socket: FloatArray?, val usb: FloatArray?, val cup: FloatArray?,
        /** the scales: speed (km/h at the end of the dial), revs (rpm at the end), red line (rpm) */
        val speedMax: Float, val rpmMax: Float, val redline: Float,
        /** the eyes this dash was laid out for (boat frame) */
        val eye: FloatArray,
        /** on the boat's own panel (a thin plate over it), not a binnacle of its own */
        val flush: Boolean = false,
    )

    // real sizes (m): 3 3/8" dials, 2 1/16" dials, the bezel's lip, a lamp's lens, the gap between things
    const val BIG = 0.086f; const val MID = 0.066f; const val SMALL = 0.053f; const val LIP = 0.006f; const val LAMP = 0.010f; const val GAP = 0.008f

    // colours (0xRRGGBB): amber and white-blue backlight, a red needle, an orange one, white
    const val AMBER = 0xFFB040; const val ICE = 0xBFE4FF; const val RED = 0xE8321E; const val ORANGE = 0xFF7A1A; const val WHITE_N = 0xF4F4F0
    const val BLUE = 0x3C8CFF; const val GREEN = 0x3CDC78; const val GOLD = 0xD8B060

    /** the driver's eyes, seated at [seat] (the pelvis on the cushion): the head ahead of it as the person leans to the
     *  wheel (render/Driver poses a 0.32 rad lean) and about 0.7 m up */
    fun eyeOf(seat: FloatArray) = floatArrayOf(seat[0] + 0.24f, seat[1], seat[2] + 0.72f)
    /** the starter's and the taxi's helms keep their seat in render/Driver (boat metres) */
    val STARTER_SEAT = floatArrayOf((1.36f * Boat.KX - Boat.MESH_CX) * Boat.SCALE, 0f, 0.49f * Boat.SCALE)
    val STARTER_WHEEL: FloatArray by lazy {
        // render/Driver's WHEEL_* (file units, through the boat's stretch): centre and radius (across the boat)
        floatArrayOf((1.801f * Boat.KX - Boat.MESH_CX) * Boat.SCALE, 0f, 0.9785f * Boat.SCALE, 0.170f * Boat.KY * Boat.SCALE)
    }
    val TAXI_SEAT = floatArrayOf(1.0f, -0.48f, 0.87f)
    val TAXI_WHEEL = floatArrayOf(1.40f, -0.48f, 1.0f, 0.20f)

    // ---------------------------------------------------------------- building a face
    private fun sub(a: FloatArray, b: FloatArray) = floatArrayOf(a[0] - b[0], a[1] - b[1], a[2] - b[2])
    private fun add(a: FloatArray, b: FloatArray, k: Float = 1f) = floatArrayOf(a[0] + b[0] * k, a[1] + b[1] * k, a[2] + b[2] * k)
    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    fun norm(a: FloatArray): FloatArray { val l = sqrt(dot(a, a)).coerceAtLeast(1e-6f); return floatArrayOf(a[0] / l, a[1] / l, a[2] / l) }
    private val Z = floatArrayOf(0f, 0f, 1f)

    /**
     * A binnacle face [w] x [h] whose bottom edge stands on the console at [base] (its middle), raked back towards the
     * [eye] by [rake] of the full turn (1 = facing the eyes square on, 0 = upright), [depth] deep behind.
     */
    fun binnacle(base: FloatArray, eye: FloatArray, w: Float, h: Float, rake: Float, depth: Float): Surface {
        // the way to the eyes, flattened to the boat's own fore-and-aft plane through the base (no twist sideways: a real
        // binnacle is square to the console even if the helm seat is a little off its middle)
        val toEye = sub(eye, base); toEye[1] = 0f
        val flat = norm(floatArrayOf(toEye[0], 0f, 0f))
        val square = norm(toEye)
        val n = norm(floatArrayOf(flat[0] + (square[0] - flat[0]) * rake, 0f, flat[2] + (square[2] - flat[2]) * rake))
        // right: to starboard (-y) when the face looks aft (n.x < 0)
        val rx = norm(cross(n, Z)).let { if (it[1] > 0f) floatArrayOf(-it[0], -it[1], -it[2]) else it }
        val uy = norm(cross(rx, n)).let { if (it[2] < 0f) floatArrayOf(-it[0], -it[1], -it[2]) else it }
        val c = add(base, uy, h / 2)
        return Surface(c, rx, uy, n, w, h, depth)
    }
    /** a panel lying on a surface: [c] its middle, its normal [n] (towards the driver), [w] x [h] */
    fun panel(c: FloatArray, n: FloatArray, w: Float, h: Float, depth: Float = 0.012f): Surface {
        val nn = norm(n)
        val rx = norm(if (abs(nn[2]) > 0.95f) floatArrayOf(0f, -1f, 0f) else cross(nn, Z)).let { if (it[1] > 0f) floatArrayOf(-it[0], -it[1], -it[2]) else it }
        val uy = norm(cross(rx, nn)).let { u -> if (abs(nn[2]) > 0.95f) (if (u[0] < 0f) floatArrayOf(-u[0], -u[1], -u[2]) else u) else if (u[2] < 0f) floatArrayOf(-u[0], -u[1], -u[2]) else u }
        return Surface(c, rx, uy, nn, w, h, depth)
    }

    // ---------------------------------------------------------------- laying the instruments out
    /** a row of dials centred on [cx], all at [y], from left to right, [gap] apart (rim to rim, bezels included) */
    private fun row(list: List<Pair<G, Float>>, cx: Float, y: Float, lcd: Map<G, G> = emptyMap(), gap: Float = GAP): List<Gauge> {
        val total = list.sumOf { (it.second + 2 * LIP).toDouble() }.toFloat() + gap * (list.size - 1)
        var x = cx - total / 2
        return list.map { (g, d) -> val gg = Gauge(g, x + d / 2 + LIP, y, d, lcd[g]); x += d + 2 * LIP + gap; gg }
    }
    private fun lamps(list: List<L>, cx: Float, y: Float, pitch: Float = 0.022f) = list.mapIndexed { i, l -> Lamp(l, cx + (i - (list.size - 1) / 2f) * pitch, y) }
    private fun switches(list: List<Sw>, type: SwType, cx: Float, y: Float, pitch: Float = 0.036f) = list.mapIndexed { i, s -> Switch(s, type, cx + (i - (list.size - 1) / 2f) * pitch, y) }

    // ---------------------------------------------------------------- the boats
    private val cache = HashMap<String, Dash?>()
    /** the dash of [id] at [helm] (the helm already moved by the hull's centre, as GameRenderer gets it) */
    fun forHelm(id: String, helm: Helms.Helm, centre: Float = 0f): Dash? = synchronized(cache) {
        cache.getOrPut("$id@${"%.3f".format(centre)}") { build(id, helm) }
    }

    private fun build(id: String, h: Helms.Helm): Dash? {
        val seat = when (id) { "starter" -> STARTER_SEAT; "taxi" -> TAXI_SEAT; else -> h.seat }
        val eye = eyeOf(seat)
        val wheel = when (id) { "starter" -> STARTER_WHEEL; "taxi" -> TAXI_WHEEL; else -> h.wheel }
        // where the dash goes: the old panel's middle, in line with the wheel (or the driver) across the boat
        val p = h.panel
        val pc = p?.let { floatArrayOf(it.origin[0] + it.right[0] * it.w / 2 + it.down[0] * it.h / 2, it.origin[1] + it.right[1] * it.w / 2 + it.down[1] * it.h / 2, it.origin[2] + it.right[2] * it.w / 2 + it.down[2] * it.h / 2) }
        val lineY = wheel?.get(1) ?: seat[1]
        return when (id) {
            // ---- the starter runabout: a white gelcoat binnacle with a black brow, two white 85 mm dials seen through the
            // wheel's upper opening, four small ones beside the rim, the lamps in a strip under them; rockers by the key
            "starter" -> {
                val w = wheel!!
                // ahead of the wheel on the raked dash, where the eyes look through the upper half of the rim
                val base = floatArrayOf(w[0] + 0.20f, 0f, w[2] - 0.0f)
                val face = binnacle(base, eye, 0.50f, 0.135f, 0.75f, 0.10f)
                val g = row(listOf(G.FUEL to SMALL, G.VOLT to SMALL, G.SPEED to BIG, G.RPM to BIG, G.TEMP to SMALL, G.TRIM to SMALL), 0f, -0.008f,
                    mapOf(G.SPEED to G.TRIP, G.RPM to G.HOURS))
                val lm = lamps(listOf(L.CHECK, L.OIL, L.TEMP, L.BATT, L.FUEL, L.TRIM, L.NAV, L.RUN), 0f, 0.052f, 0.020f)
                val subC = floatArrayOf(-0.48f, -0.16f, 0.665f)
                val subS = panel(subC, floatArrayOf(-0.354f, 0f, 0.935f), 0.19f, 0.075f)
                val sw = switches(listOf(Sw.NAV, Sw.ANCHOR, Sw.BILGE, Sw.HORN), SwType.ROCKER, -0.01f, 0.006f, 0.034f)
                Dash(id, Look(Face.WHITE, Bezel.STEEL, Plate.MATTE, Plate.MATTE, RED, ICE, BLUE, WheelKind.SPORT, "LAGUNA", true),
                    face, g, emptyList(), lm, subS, sw, subS.at(0.075f, -0.016f), subS.at(0.075f, 0.022f), floatArrayOf(-0.46f, 0.22f, 0.72f), 160f, 7000f, 6000f, eye)
            }
            // ---- the old wooden topetta, tiller steered: a tank gauge and a small tacho / hour meter clamped on the
            // thwart by the driver's knee
            "topetta" -> {
                val st = h.seat
                val base = floatArrayOf(st[0] + 0.62f, st[1] + 0.16f, st[2] + 0.10f)
                val face = binnacle(base, eye, 0.20f, 0.075f, 0.9f, 0.05f)
                val g = row(listOf(G.FUEL to SMALL, G.RPM to SMALL), 0f, 0.0f, mapOf(G.RPM to G.HOURS), gap = 0.012f)
                val lm = listOf(Lamp(L.FUEL, 0.087f, 0.018f), Lamp(L.OIL, 0.087f, -0.018f))
                Dash(id, Look(Face.BLACK, Bezel.BLACK, Plate.RUBBER, Plate.RUBBER, ORANGE, AMBER, GOLD, WheelKind.WORK, "TOHATSU", false),
                    face, g, emptyList(), lm, null, emptyList(), null, null, null, 40f, 6000f, 5500f, eye)
            }
            // ---- the barchino, tiller steered: a varnished mahogany pod on the side deck by the driver's left hand, two
            // chrome-ringed dials and a little binnacle compass, brass toggles
            "barchino" -> {
                val st = h.seat
                val base = floatArrayOf(st[0] + 0.66f, st[1] + 0.18f, st[2] + 0.22f)
                val face = binnacle(base, eye, 0.40f, 0.090f, 0.85f, 0.07f)
                val g = row(listOf(G.RPM to MID, G.SPEED to MID, G.FUEL to SMALL, G.COMPASS to SMALL), -0.012f, 0.0f, mapOf(G.RPM to G.HOURS), gap = 0.008f)
                val lm = listOf(Lamp(L.FUEL, 0.178f, 0.030f), Lamp(L.OIL, 0.178f, 0.008f), Lamp(L.BATT, 0.178f, -0.014f), Lamp(L.RUN, 0.178f, -0.036f))
                val subS = panel(face.at(0f, -0.075f, -0.02f), face.n, 0.16f, 0.05f)
                val sw = switches(listOf(Sw.NAV, Sw.BILGE, Sw.HORN), SwType.TOGGLE, 0f, 0f, 0.04f)
                Dash(id, Look(Face.CREAM, Bezel.CHROME, Plate.WOOD, Plate.WOOD, 0x1A1A1A, AMBER, GOLD, WheelKind.CLASSIC_WOOD, "SERENISSIMA", false),
                    face, g, emptyList(), lm, subS, sw, null, null, null, 120f, 6000f, 5500f, eye)
            }
            // ---- the Cofano: the Venetians' work boat - a rugged black dash, two dials, big toggles, a VHF
            "cofano" -> {
                val base = floatArrayOf(pc!![0] - 0.06f, lineY, pc[2] + 0.005f)
                val face = binnacle(base, eye, 0.34f, 0.125f, 0.8f, 0.09f)
                val g = row(listOf(G.RPM to BIG, G.FUEL to SMALL, G.TEMP to SMALL), -0.02f, 0.008f, mapOf(G.RPM to G.HOURS))
                val lm = lamps(listOf(L.OIL, L.TEMP, L.BATT, L.FUEL, L.RUN), 0.11f, -0.040f, 0.019f)
                val subS = panel(floatArrayOf(pc[0] - 0.02f, lineY + 0.21f, pc[2] + 0.002f), Z, 0.15f, 0.08f)
                val sw = switches(listOf(Sw.NAV, Sw.BILGE, Sw.HORN), SwType.TOGGLE, 0f, 0.008f, 0.042f)
                Dash(id, Look(Face.BLACK, Bezel.BLACK, Plate.RUBBER, Plate.RUBBER, ORANGE, AMBER, ORANGE, WheelKind.WORK, "LAGUNA", true),
                    face, g, emptyList(), lm, subS, sw, subS.at(-0.05f, -0.025f), null, null, 80f, 6000f, 5500f, eye)
            }
            // ---- the Topa: varnished mahogany, cream dials in chrome, brass toggles, a binnacle compass
            "topa" -> {
                val base = floatArrayOf(pc!![0] - 0.10f, lineY, pc[2] + 0.005f)
                val face = binnacle(base, eye, 0.44f, 0.13f, 0.72f, 0.10f)
                val g = row(listOf(G.FUEL to SMALL, G.SPEED to BIG, G.COMPASS to MID, G.RPM to BIG, G.TEMP to SMALL), 0f, 0.012f, mapOf(G.RPM to G.HOURS, G.SPEED to G.CLOCK))
                val lm = lamps(listOf(L.OIL, L.BATT, L.FUEL, L.NAV, L.RUN), 0f, -0.048f, 0.024f)
                val subS = panel(floatArrayOf(pc[0] - 0.05f, lineY + 0.21f, pc[2] + 0.002f), Z, 0.16f, 0.07f)
                val sw = switches(listOf(Sw.NAV, Sw.ANCHOR, Sw.BILGE, Sw.HORN), SwType.TOGGLE, 0f, 0.006f, 0.036f)
                Dash(id, Look(Face.CREAM, Bezel.CHROME, Plate.WOOD, Plate.WOOD, 0x141414, AMBER, GOLD, WheelKind.CLASSIC_WOOD, "SERENISSIMA", false),
                    face, g, emptyList(), lm, subS, sw, subS.at(-0.065f, -0.02f), null, floatArrayOf(pc[0] - 0.05f, lineY - 0.25f, pc[2] + 0.01f), 80f, 6000f, 5500f, eye)
            }
            // ---- the Whaler: white faces in chrome, a compass on a binnacle, toggles; gelcoat console
            "montauk" -> {
                val base = floatArrayOf(pc!![0] - 0.08f, lineY, pc[2] + 0.005f)
                val face = binnacle(base, eye, 0.46f, 0.125f, 0.72f, 0.10f)
                val g = row(listOf(G.FUEL to SMALL, G.SPEED to BIG, G.RPM to BIG, G.TEMP to SMALL, G.TRIM to SMALL), 0f, 0.010f, mapOf(G.RPM to G.HOURS, G.SPEED to G.TRIP))
                val lm = lamps(listOf(L.CHECK, L.OIL, L.TEMP, L.BATT, L.FUEL, L.RUN), -0.03f, -0.047f, 0.021f)
                val subS = panel(floatArrayOf(pc[0] - 0.03f, lineY + 0.20f, pc[2] + 0.002f), Z, 0.17f, 0.07f)
                val sw = switches(listOf(Sw.NAV, Sw.ANCHOR, Sw.BILGE, Sw.HORN), SwType.TOGGLE, 0f, 0.006f, 0.036f)
                Dash(id, Look(Face.WHITE, Bezel.CHROME, Plate.GELCOAT, Plate.MATTE, 0x1A2C50, ICE, 0x1A3C78, WheelKind.SPORT, "MONTAUK", true),
                    face, g, emptyList(), lm, subS, sw, subS.at(0.06f, -0.02f), subS.at(0.06f, 0.02f), null, 80f, 7000f, 6000f, eye)
            }
            // ---- the Selemar open: black faces with white numbers, rockers, an honest dash
            "selemar" -> {
                val base = floatArrayOf(pc!![0] - 0.08f, lineY, pc[2] + 0.005f)
                val face = binnacle(base, eye, 0.46f, 0.125f, 0.75f, 0.10f)
                val g = row(listOf(G.FUEL to SMALL, G.SPEED to BIG, G.RPM to BIG, G.TEMP to SMALL, G.VOLT to SMALL), 0f, 0.010f, mapOf(G.RPM to G.HOURS))
                val lm = lamps(listOf(L.CHECK, L.OIL, L.TEMP, L.BATT, L.FUEL, L.NAV, L.RUN), 0f, -0.047f, 0.020f)
                val subS = panel(floatArrayOf(pc[0] - 0.03f, lineY + 0.21f, pc[2] + 0.002f), Z, 0.17f, 0.07f)
                val sw = switches(listOf(Sw.NAV, Sw.ANCHOR, Sw.BILGE, Sw.HORN), SwType.ROCKER, 0f, 0.006f, 0.036f)
                Dash(id, Look(Face.BLACK, Bezel.STEEL, Plate.MATTE, Plate.MATTE, ORANGE, AMBER, WHITE_N, WheelKind.SPORT, "SELEMAR", true),
                    face, g, emptyList(), lm, subS, sw, subS.at(0.065f, -0.02f), subS.at(0.065f, 0.02f), floatArrayOf(pc[0] - 0.05f, lineY - 0.25f, pc[2] + 0.01f), 80f, 7000f, 6000f, eye)
            }
            // ---- the Adriatic: sporty, a 7" multifunction screen between two black dials with blue rings
            "adriatic" -> {
                val base = floatArrayOf(pc!![0] - 0.10f, lineY, pc[2] + 0.005f)
                val face = binnacle(base, eye, 0.50f, 0.14f, 0.78f, 0.11f)
                val g = listOf(Gauge(G.SPEED, -0.168f, 0.010f, BIG, G.TRIP), Gauge(G.RPM, 0.168f, 0.010f, BIG, G.HOURS))
                val sc = listOf(Screen(Scr.MFD, 0f, 0.016f, 0.155f, 0.093f))
                val lm = lamps(listOf(L.CHECK, L.OIL, L.TEMP, L.BATT, L.FUEL, L.TRIM, L.NAV, L.RUN), 0f, -0.050f, 0.019f)
                val subS = panel(floatArrayOf(pc[0] - 0.04f, lineY + 0.22f, pc[2] + 0.002f), Z, 0.17f, 0.07f)
                val sw = switches(listOf(Sw.NAV, Sw.ANCHOR, Sw.BILGE, Sw.HORN), SwType.ROCKER, 0f, 0.006f, 0.036f)
                Dash(id, Look(Face.BLUE, Bezel.STEEL, Plate.CARBON, Plate.MATTE, ORANGE, ICE, BLUE, WheelKind.SPORT, "ADRIATIC", true),
                    face, g, sc, lm, subS, sw, subS.at(0.065f, -0.02f), subS.at(0.065f, 0.02f), floatArrayOf(pc[0] - 0.05f, lineY - 0.24f, pc[2] + 0.01f), 100f, 7000f, 6000f, eye)
            }
            // ---- the Shadow bowrider: a red-lit digital display, two small red-ringed dials, START / STOP
            "shadow" -> {
                val base = floatArrayOf(pc!![0] - 0.08f, lineY, pc[2] + 0.005f)
                val face = binnacle(base, eye, 0.42f, 0.13f, 0.8f, 0.10f)
                val g = listOf(Gauge(G.FUEL, -0.155f, 0.014f, MID), Gauge(G.TEMP, 0.155f, 0.014f, MID))
                val sc = listOf(Screen(Scr.DIGITAL, 0f, 0.016f, 0.19f, 0.085f))
                val lm = lamps(listOf(L.CHECK, L.OIL, L.TEMP, L.BATT, L.FUEL, L.TRIM, L.NAV, L.RUN), 0f, -0.048f, 0.019f)
                val subS = panel(floatArrayOf(pc[0] - 0.05f, lineY + 0.19f, pc[2] + 0.002f), Z, 0.16f, 0.07f)
                val sw = switches(listOf(Sw.NAV, Sw.ANCHOR, Sw.BILGE, Sw.HORN), SwType.ROCKER, 0f, 0.006f, 0.034f)
                Dash(id, Look(Face.CARBON, Bezel.BLACK, Plate.CARBON, Plate.CARBON, RED, 0xFF3A2A, RED, WheelKind.SPORT, "RANIERI", true),
                    face, g, sc, lm, subS, sw, subS.at(0.06f, -0.02f), subS.at(0.06f, 0.02f), null, 100f, 7000f, 6000f, eye)
            }
            // ---- the AS Marine: a big 12" glass display and two small dials, teak console top
            "asmarine" -> {
                val base = floatArrayOf(pc!![0] - 0.10f, lineY, pc[2] + 0.005f)
                val face = binnacle(base, eye, 0.50f, 0.18f, 0.75f, 0.10f)
                val g = listOf(Gauge(G.FUEL, 0.205f, 0.035f, SMALL), Gauge(G.TEMP, 0.205f, -0.035f, SMALL))
                val sc = listOf(Screen(Scr.MFD, -0.035f, 0.0f, 0.26f, 0.14f))
                val lm = listOf(Lamp(L.CHECK, -0.21f, 0.045f), Lamp(L.OIL, -0.21f, 0.022f), Lamp(L.TEMP, -0.21f, -0.001f), Lamp(L.BATT, -0.21f, -0.024f),
                    Lamp(L.FUEL, -0.21f, -0.047f), Lamp(L.RUN, -0.21f, -0.070f))
                val subS = panel(floatArrayOf(pc[0] - 0.04f, lineY + 0.22f, pc[2] + 0.002f), Z, 0.17f, 0.07f)
                val sw = switches(listOf(Sw.NAV, Sw.ANCHOR, Sw.BILGE, Sw.HORN), SwType.ROCKER, 0f, 0.006f, 0.036f)
                Dash(id, Look(Face.BLACK, Bezel.STEEL, Plate.MATTE, Plate.TEAK, WHITE_N, ICE, 0x36C8FF, WheelKind.LUXURY, "AS MARINE", true),
                    face, g, sc, lm, subS, sw, subS.at(0.065f, -0.02f), subS.at(0.065f, 0.02f), floatArrayOf(pc[0] - 0.05f, lineY - 0.24f, pc[2] + 0.01f), 100f, 7000f, 6000f, eye)
            }
            // ---- the Key Largo, twin engines: two tachometers in chrome, an engine screen and a chart screen, leather
            "keylargo" -> {
                val base = floatArrayOf(pc!![0] - 0.16f, lineY + 0.02f, pc[2] + 0.005f)
                val face = binnacle(base, eye, 0.72f, 0.15f, 0.7f, 0.11f)
                val g = listOf(Gauge(G.RPM, -0.24f, 0.018f, BIG, G.HOURS), Gauge(G.SPEED, 0.24f, 0.018f, BIG, G.TRIP),
                    Gauge(G.FUEL, -0.325f, 0.018f, 0.040f), Gauge(G.TEMP, 0.325f, 0.018f, 0.040f))
                val sc = listOf(Screen(Scr.ENGINES, -0.082f, 0.010f, 0.15f, 0.11f), Screen(Scr.NAV, 0.082f, 0.010f, 0.15f, 0.11f))
                val lm = lamps(listOf(L.CHECK, L.OIL, L.TEMP, L.BATT, L.FUEL, L.TRIM, L.NAV, L.ANCHOR, L.RUN), 0f, -0.060f, 0.019f)
                val subS = panel(floatArrayOf(pc[0] - 0.10f, lineY + 0.30f, pc[2] + 0.002f), Z, 0.20f, 0.075f)
                val sw = switches(listOf(Sw.NAV, Sw.ANCHOR, Sw.BILGE, Sw.BLOWER, Sw.HORN), SwType.ROCKER, 0f, 0.006f, 0.036f)
                Dash(id, Look(Face.BLACK, Bezel.CHROME, Plate.LEATHER, Plate.LEATHER, WHITE_N, ICE, 0x5AC8FF, WheelKind.LUXURY, "SESSA", true),
                    face, g, sc, lm, subS, sw, subS.at(0.085f, -0.022f), subS.at(0.085f, 0.022f), floatArrayOf(pc[0] - 0.12f, lineY - 0.26f, pc[2] + 0.01f), 120f, 6000f, 5500f, eye)
            }
            // ---- the Albatro race boat: matte carbon, a race display, shift lights, tacho and speedo, a switch row
            "albatro" -> {
                val w = wheel!!
                // up on the dash, where the eyes look through the top half of the wheel
                val base = floatArrayOf(w[0] + 0.25f, w[1], w[2] - 0.0f)
                val face = binnacle(base, eye, 0.53f, 0.135f, 0.8f, 0.09f)
                val g = listOf(Gauge(G.RPM, -0.150f, 0.004f, BIG, G.HOURS), Gauge(G.SPEED, 0.150f, 0.004f, BIG, G.TRIP),
                    Gauge(G.OIL, -0.234f, -0.012f, 0.036f), Gauge(G.TEMP, 0.234f, -0.012f, 0.036f))
                val sc = listOf(Screen(Scr.RACE, 0f, 0.012f, 0.17f, 0.082f))
                val lm = lamps(listOf(L.CHECK, L.OIL, L.TEMP, L.BATT, L.FUEL, L.TRIM, L.KILL), 0f, -0.0555f, 0.019f)
                // the old dash strip low down: the switches (the start buttons are already there, core/Helms)
                val subS = panel(floatArrayOf(0.792f, -0.42f, 0.86f), floatArrayOf(-1f, 0f, 0f), 0.22f, 0.07f)
                val sw = switches(listOf(Sw.NAV, Sw.ANCHOR, Sw.BILGE, Sw.BLOWER, Sw.HORN), SwType.TOGGLE, 0f, 0f, 0.036f)
                Dash(id, Look(Face.CARBON, Bezel.BLACK, Plate.CARBON, Plate.CARBON, RED, 0xFF5030, 0xFFD22A, WheelKind.RACE, "ALBATRO", true),
                    face, g, sc, lm, subS, sw, subS.at(0.095f, -0.022f), subS.at(0.095f, 0.022f), null, 220f, 7000f, 6200f, eye)
            }
            // ---- the water taxi: moulded into its own console top under the windscreen (a raked face, 0.72 x 0.16 m, the
            // console's colour, no box or hood of its own): a bigger boat,
            // more on it - speed, revs, fuel, temperature, oil pressure, the VHF, the LIBERO / OCCUPATO light, eight
            // toggles in two rows (lights, anchor light, wipers, searchlight, bilge, water pump, blower, horn)
            "taxi" -> {
                val face = panel(floatArrayOf(1.688f, -0.48f, 1.048f), floatArrayOf(-0.64f, 0f, 0.77f), 0.72f, 0.16f, 0.10f)
                val g = row(listOf(G.FUEL to SMALL, G.SPEED to BIG, G.RPM to BIG, G.TEMP to SMALL, G.OIL to SMALL), 0.005f, 0.012f, mapOf(G.RPM to G.HOURS, G.SPEED to G.CLOCK))
                val sc = listOf(Screen(Scr.RADIO, 0.27f, 0.016f, 0.085f, 0.055f))
                val lm = lamps(listOf(L.CHECK, L.OIL, L.TEMP, L.BATT, L.FUEL, L.BILGE, L.NAV, L.RUN), 0.005f, -0.058f, 0.019f) + Lamp(L.FARE, 0.27f, -0.045f, 0.022f)
                val subS = panel(face.at(-0.29f, 0f, 0.002f), face.n, 0.14f, 0.13f)
                val sw = switches(listOf(Sw.NAV, Sw.ANCHOR, Sw.WIPER, Sw.SPOT), SwType.TOGGLE, 0f, 0.025f, 0.034f) +
                         switches(listOf(Sw.BILGE, Sw.PUMP, Sw.BLOWER, Sw.HORN), SwType.TOGGLE, 0f, -0.032f, 0.034f)
                Dash(id, Look(Face.WHITE, Bezel.CHROME, Plate.MATTE, Plate.MATTE, RED, AMBER, GOLD, WheelKind.CLASSIC_WOOD, "VENEZIA TAXI", false),
                    face, g, sc, lm, subS, sw, null, null, null, 80f, 4000f, 3500f, eye, flush = true)
            }
            // ---- the water ambulance: a wide moulded face over the whole console top (tools/blender/jobs/ambulance.py helm), black
            // dials lit white-blue like a car's: speed and revs through the wheel's opening, the sat-nav to port, the radio to
            // starboard over twelve toggles in three rows (blue lights, siren, radio, horn / navigation, searchlight, anchor,
            // cabin / oxygen, bilge, blower, wipers), a strip of ten lamps on top
            "idroambulanza" -> {
                val n = floatArrayOf(-0.50f, 0f, 0.866f); val face = panel(floatArrayOf(1.74f - 0.5f * 0.078f + 0.866f * 0.02f, -0.42f, 1.14f + 0.866f * 0.078f + 0.5f * 0.02f), n, 0.90f, 0.38f, 0.07f)
                // where the wheel's opening shows them (core/Dashes.behindWheel): two 100 mm dials, fuel and temperature at their feet
                val g = listOf(Gauge(G.SPEED, -0.060f, -0.045f, 0.100f, G.CLOCK), Gauge(G.RPM, 0.060f, -0.045f, 0.100f, G.HOURS),
                               Gauge(G.FUEL, -0.146f, -0.092f, SMALL), Gauge(G.TEMP, 0.146f, -0.092f, SMALL),
                               Gauge(G.OIL, -0.410f, -0.115f, SMALL), Gauge(G.VOLT, -0.337f, -0.115f, SMALL), Gauge(G.DEPTH, -0.264f, -0.115f, SMALL))
                val sc = listOf(Screen(Scr.MAP, -0.32f, 0.045f, 0.19f, 0.19f), Screen(Scr.RADIO, 0.338f, 0.130f, 0.12f, 0.065f))
                val lm = lamps(listOf(L.BEACON, L.SIREN, L.CHECK, L.OIL, L.TEMP, L.BATT, L.FUEL, L.SHALLOW, L.NAV, L.RUN), 0f, 0.166f, 0.026f)
                val subS = panel(face.at(0.338f, -0.050f, 0.002f), face.n, 0.205f, 0.22f)
                val sw = switches(listOf(Sw.BEACON, Sw.SIREN, Sw.RADIO, Sw.HORN), SwType.TOGGLE, 0f, 0.062f, 0.047f) +
                         switches(listOf(Sw.NAV, Sw.SPOT, Sw.ANCHOR, Sw.CABIN), SwType.TOGGLE, 0f, -0.004f, 0.047f) +
                         switches(listOf(Sw.OXYGEN, Sw.BILGE, Sw.BLOWER, Sw.WIPER), SwType.TOGGLE, 0f, -0.070f, 0.047f)
                Dash(id, Look(Face.BLACK, Bezel.STEEL, Plate.MATTE, Plate.CARBON, RED, ICE, 0xFF7A5C, WheelKind.SPORT, "SUEM 118", false),
                    face, g, sc, lm, subS, sw, null, null, null, 140f, 5000f, 4200f, eye, flush = true)
            }
            // ---- the cargo barge: a black strip on the varnished console with chrome dials, the way to port, the hold seen from
            // above to starboard; the ten switches hang over the driver's head (among them the crane's pump)
            "trasporti" -> {
                val face = panel(floatArrayOf(-3.4646f, 0f, 1.2686f), floatArrayOf(-0.731f, 0f, 0.682f), 0.83f, 0.19f, 0.03f)
                val g = listOf(Gauge(G.SPEED, -0.047f, -0.0505f, 0.076f, G.CLOCK), Gauge(G.RPM, 0.047f, -0.0505f, 0.076f, G.HOURS), Gauge(G.FUEL, -0.240f, 0.030f, 0.050f), Gauge(G.TEMP, 0.240f, 0.030f, 0.050f))
                val sc = listOf(Screen(Scr.MAP, -0.342f, 0f, 0.122f, 0.150f), Screen(Scr.LOAD, 0.342f, 0f, 0.122f, 0.150f))
                val lm = lamps(listOf(L.CHECK, L.OIL, L.TEMP, L.BATT, L.FUEL), -0.185f, 0.0845f, 0.022f) + lamps(listOf(L.FARE, L.BILGE, L.SHALLOW, L.NAV, L.RUN), 0.185f, 0.0845f, 0.022f)
                val subS = panel(floatArrayOf(-3.62f, 0f, 2.115f), floatArrayOf(-0.82f, 0f, -0.57f), 0.29f, 0.15f, 0.03f)
                val sw = switches(listOf(Sw.NAV, Sw.SPOT, Sw.ANCHOR, Sw.CABIN, Sw.HORN), SwType.TOGGLE, 0f, 0.036f, 0.050f) + switches(listOf(Sw.PUMP, Sw.BILGE, Sw.BLOWER, Sw.WIPER, Sw.RADIO), SwType.TOGGLE, 0f, -0.030f, 0.050f)
                Dash(id, Look(Face.CREAM, Bezel.BRASS, Plate.MATTE, Plate.MATTE, RED, AMBER, GOLD, WheelKind.CLASSIC_WOOD, "MOTOTOPO", false),
                    face, g, sc, lm, subS, sw, null, null, null, 90f, 3000f, 2600f, eye, flush = true)
            }
            // ---- the police launch: the whole laid-back top of the dash; the sat-nav as big as it goes to port, the instruments
            // through the wheel's opening, the radio and the blue lights' panel to starboard. The radar has its own case beside it
            "polizia_pilotina" -> {
                val n = floatArrayOf(-0.50f, 0f, 0.866f); val face = panel(floatArrayOf(1.74f - 0.5f * 0.078f + 0.866f * 0.02f - 0.41f, -0.42f, 1.14f + 0.866f * 0.078f + 0.5f * 0.02f - 0.10f), n, 0.90f, 0.38f, 0.07f)
                val g = listOf(Gauge(G.SPEED, -0.060f, -0.045f, 0.100f, G.CLOCK), Gauge(G.RPM, 0.060f, -0.045f, 0.100f, G.HOURS),
                               Gauge(G.FUEL, -0.146f, -0.092f, SMALL), Gauge(G.TEMP, 0.146f, -0.092f, SMALL),
                               Gauge(G.OIL, -0.410f, -0.142f, SMALL), Gauge(G.VOLT, -0.337f, -0.142f, SMALL), Gauge(G.DEPTH, -0.264f, -0.142f, SMALL))
                val sc = listOf(Screen(Scr.MAP, -0.316f, 0.032f, 0.25f, 0.25f), Screen(Scr.RADIO, 0.338f, 0.130f, 0.12f, 0.065f))
                val lm = lamps(listOf(L.BEACON, L.SIREN, L.CHECK, L.OIL, L.TEMP, L.BATT, L.FUEL, L.SHALLOW, L.NAV, L.RUN), 0.03f, 0.166f, 0.026f)
                val subS = panel(face.at(0.338f, -0.050f, 0.002f), face.n, 0.205f, 0.22f)
                val sw = switches(listOf(Sw.BEACON, Sw.SIREN, Sw.RADIO, Sw.HORN), SwType.TOGGLE, 0f, 0.062f, 0.047f) +
                         switches(listOf(Sw.NAV, Sw.SPOT, Sw.ANCHOR, Sw.CABIN), SwType.TOGGLE, 0f, -0.004f, 0.047f) +
                         switches(listOf(Sw.PUMP, Sw.BILGE, Sw.BLOWER, Sw.WIPER), SwType.TOGGLE, 0f, -0.070f, 0.047f)
                Dash(id, Look(Face.BLACK, Bezel.STEEL, Plate.MATTE, Plate.CARBON, RED, ICE, 0x5AA8FF, WheelKind.SPORT, "POLIZIA LOCALE", false),
                    face, g, sc, lm, subS, sw, null, null, null, 160f, 6000f, 5200f, eye, flush = true)
            }
            else -> null
        }
    }

    // ---------------------------------------------------------------- checks (logic tests, and the dev preview)
    /** everything on a surface as circles / boxes (x, y, half w, half h) for the overlap check */
    fun footprint(d: Dash): List<Pair<String, FloatArray>> {
        val out = ArrayList<Pair<String, FloatArray>>()
        for (g in d.gauges) out.add("dial ${g.g}" to floatArrayOf(g.x, g.y, g.r + LIP, g.r + LIP))
        for (s in d.screens) out.add("screen ${s.kind}" to floatArrayOf(s.x, s.y, s.w / 2 + 0.006f, s.h / 2 + 0.006f))
        for (l in d.lamps) out.add("lamp ${l.l}" to floatArrayOf(l.x, l.y, l.d / 2 + 0.002f, l.d / 2 + 0.002f))
        return out
    }
    /** problems with a dash's layout: overlaps, things off the face, sizes no real instrument has */
    fun problems(d: Dash): List<String> {
        val out = ArrayList<String>()
        val fp = footprint(d)
        for (i in fp.indices) for (j in i + 1 until fp.size) {
            val a = fp[i].second; val b = fp[j].second
            if (abs(a[0] - b[0]) < a[2] + b[2] - 1e-4f && abs(a[1] - b[1]) < a[3] + b[3] - 1e-4f) {
                // two circles: only if they really touch
                val round = fp[i].first.startsWith("dial") && fp[j].first.startsWith("dial") || fp[i].first.startsWith("lamp") && fp[j].first.startsWith("lamp")
                if (!round || hypot(a[0] - b[0], a[1] - b[1]) < a[2] + b[2] - 1e-4f) out.add("${d.id}: ${fp[i].first} overlaps ${fp[j].first}")
            }
        }
        for ((n, b) in fp) if (abs(b[0]) + b[2] > d.face.w / 2 + 1e-4f || abs(b[1]) + b[3] > d.face.h / 2 + 1e-4f) out.add("${d.id}: $n is off the face")
        for (g in d.gauges) if (g.d < 0.034f || g.d > 0.11f) out.add("${d.id}: ${g.g} dial ${(g.d * 1000).roundToInt()} mm is no real gauge")
        for (g in d.gauges) if (g.g == G.SPEED || g.g == G.RPM) if (g.d < 0.050f) out.add("${d.id}: the ${g.g} is too small to read")
        d.sub?.let { s ->
            for (i in d.switches.indices) for (j in i + 1 until d.switches.size) if (hypot(d.switches[i].x - d.switches[j].x, d.switches[i].y - d.switches[j].y) < 0.028f) out.add("${d.id}: switches ${d.switches[i].s} and ${d.switches[j].s} touch")
            for (sw in d.switches) if (abs(sw.x) + 0.014f > s.w / 2 || abs(sw.y) + 0.02f > s.h / 2) out.add("${d.id}: switch ${sw.s} is off its panel")
        }
        return out
    }

    /**
     * How a point of the face is seen from the eyes past the wheel (centre [w] x y z, radius w[3], its 'up' [up] and the
     * axis towards the driver [toward] in the x-z plane): 0 in the clear (beside the rim or through the opening's upper
     * half), 1 behind the rim, 2 behind a spoke or the hub (3, 6 and 9 o'clock).
     */
    fun behindWheel(eye: FloatArray, p: FloatArray, w: FloatArray, up: FloatArray, toward: FloatArray, tube: Float = 0.02f): Int {
        val ax = floatArrayOf(toward[0], 0f, toward[1]); val u = floatArrayOf(up[0], 0f, up[1])
        val side = cross(ax, u)        // across the wheel
        val c = floatArrayOf(w[0], w[1], w[2])
        val d = sub(p, eye)
        val den = dot(d, ax); if (abs(den) < 1e-5f) return 0
        val t = dot(sub(c, eye), ax) / den
        if (t <= 0f || t >= 1f) return 0                     // the wheel isn't between the eyes and the point
        val q = sub(add(eye, d, t), c)
        val a = dot(q, u); val b = dot(q, side); val r = hypot(a, b)
        val R = w[3]
        if (r > R + tube) return 0
        if (r > R - tube) return 1
        // the hub and the spokes (at 3, 6 and 9 o'clock: the upper half stays open)
        if (r < 0.045f) return 2
        val ang = atan2(b, a)                                // 0 at the top
        for (s in floatArrayOf(PI.toFloat() / 2, PI.toFloat(), -PI.toFloat() / 2)) {
            var da = abs(ang - s); if (da > PI) da = (2 * PI).toFloat() - da
            if (da * r < 0.022f) return 2
        }
        return 0
    }
}
