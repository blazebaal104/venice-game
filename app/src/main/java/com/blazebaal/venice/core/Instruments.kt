// What the dashboard shows, from the boat's real state: the electrical power that follows the key (OFF, ACC, ON,
// START), the gauge check when the power comes on (every needle sweeps to full and back, every lamp lights for a moment,
// the backlight fades in), the needles with their weight (a little inertia and overshoot, a flutter at high revs, the
// fuel needle damped), the warning lamps (oil and charge on until the engine runs, reserve amber then red and blinking,
// overheating, trim at its limit, shallow water with a beep) and the shut-down (the needles fall, the lights go out).
//
// Pure logic (no Android, no GL): render/DashRender reads it, the logic tests drive it.
package com.blazebaal.venice.core

import kotlin.math.*

class Instruments {
    /** the boat's state this frame, filled in by the caller */
    class In {
        var kmh = 0f; var speedMax = 160f
        var rpm = 0f; var rpmScale = 7000f; var redline = 6000f
        var fuel = 1f; var litres = 0f; var reserve = 0.25f; var critical = 0.10f
        var engineC = 20f; var oilWarn = false
        var running = false; var cranking = false
        /** the key's turn (rad: 0 OFF, ~0.3 ACC, 0.6 ON, 1.2 START) - or, for a button, 0.6 while it powers the boat */
        var key = 0f
        var trim = 0.3f; var depth = 5f; var heading = 0f
        var navLights = false; var anchor = false; var spot = false; var bilge = false; var lanyard = true
        /** the blue lights and the siren of an emergency boat */
        var beacons = false; var siren = false
        /** the taxi's sign, or the crane's pump running */
        var fare = true
        var night = 0f; var wear = 0f; var pitchRate = 0f
    }
    val input = In()

    enum class Phase { OFF, CHECK, ON, DOWN }
    var phase = Phase.OFF; private set
    /** seconds into the current phase */
    var phaseT = 0f; private set
    /** the gauges' backlight, 0 .. 1 (fades in and out) */
    var backlight = 0f; private set
    /** the voltage the voltmeter shows */
    var volts = 0f; private set
    var oilPsi = 0f; private set
    /** soft beeps asked for since the last look (the caller plays them and sets it back to 0) */
    var beeps = 0
    private var time = 0f

    // ---- the needles: 0 .. 1 of their sweep, with speed
    enum class N { SPEED, RPM, FUEL, TEMP, OIL, VOLT, TRIM, DEPTH }
    val pos = FloatArray(N.values().size); private val vel = FloatArray(N.values().size)
    // ---- the lamps: 0 dark .. 1 lit; red or amber where it matters
    val lamp = FloatArray(Dashes.L.values().size)
    val lampRed = BooleanArray(Dashes.L.values().size)

    val powered get() = phase == Phase.CHECK || phase == Phase.ON

    /** the engine already running when the game starts: no gauge check, everything on */
    fun warmStart() { phase = Phase.ON; phaseT = 10f; backlight = 1f }

    /** a frame of [dt0] seconds (a slow frame is cut into steps: the needles and the timeline keep real time) */
    fun update(dt0: Float) {
        var left = dt0.coerceIn(0f, 2f)
        while (left > 1e-5f) { val d = min(left, 0.05f); step(d); left -= d }
    }
    private fun step(dt: Float) {
        val i = input
        time += dt; phaseT += dt
        val keyOn = i.key > 0.25f || i.running
        when (phase) {
            Phase.OFF, Phase.DOWN -> if (keyOn) { phase = Phase.CHECK; phaseT = 0f }
            Phase.CHECK -> if (!keyOn) { phase = Phase.DOWN; phaseT = 0f } else if (phaseT >= CHECK_S) { phase = Phase.ON; phaseT = 0f }
            Phase.ON -> if (!keyOn) { phase = Phase.DOWN; phaseT = 0f }
        }
        if (phase == Phase.DOWN && phaseT > 1.5f) phase = Phase.OFF
        // the backlight: in over 0.7 s with the power, out over 0.5 s a moment after it goes
        val blWant = if (powered) 1f else 0f
        val blRate = if (blWant > backlight) 1f / 0.7f else if (phase == Phase.DOWN && phaseT < 0.2f) 0f else 1f / 0.5f
        backlight = if (blWant > backlight) min(blWant, backlight + blRate * dt) else max(blWant, backlight - blRate * dt)

        // ---- what each needle should show
        volts = when { !powered -> 0f; i.cranking -> 10.6f + 0.4f * sin(time * 31f); i.running -> 14.1f + 0.08f * sin(time * 0.7f); else -> 12.5f }
        val rpmF = (i.rpm / max(1f, i.rpmScale)).coerceIn(0f, 1.05f)
        oilPsi = if (i.running) (if (i.oilWarn) 6f else 22f + 48f * rpmF - 0.08f * max(0f, i.engineC - 85f)) else 0f
        val target = FloatArray(N.values().size)
        if (powered) {
            target[N.SPEED.ordinal] = (i.kmh / max(1f, i.speedMax)).coerceIn(0f, 1.03f)
            target[N.RPM.ordinal] = rpmF
            target[N.FUEL.ordinal] = i.fuel.coerceIn(0f, 1f) + 0.012f * i.pitchRate.coerceIn(-1f, 1f)
            target[N.TEMP.ordinal] = ((i.engineC - 40f) / 80f).coerceIn(0f, 1f)
            target[N.OIL.ordinal] = (oilPsi / 80f).coerceIn(0f, 1f)
            target[N.VOLT.ordinal] = ((volts - 8f) / 8f).coerceIn(0f, 1f)
            target[N.TRIM.ordinal] = i.trim.coerceIn(0f, 1f)
            target[N.DEPTH.ordinal] = (i.depth / 30f).coerceIn(0f, 1f)
        }
        // the gauge check: up to the end in 0.55 s, a breath, back down by 1.3 s, then the real values
        if (phase == Phase.CHECK) {
            val t = phaseT
            val k = when { t < 0.55f -> ease(t / 0.55f); t < 0.7f -> 1f; t < 1.3f -> 1f - ease((t - 0.7f) / 0.6f); else -> -1f }
            if (k >= 0f) for (n in N.values()) target[n.ordinal] = max(target[n.ordinal] * (1f - k), k)
        }
        // the engine's shake at high revs (on the speed and revs needles), a gentle tremor at idle
        // (a few Hz, slow enough for the needle's weight to follow: a buzz faster than that would be filtered out)
        val shake = if (i.running) 0.003f + 0.03f * max(0f, (rpmF - 0.72f) / 0.28f) else 0f
        target[N.RPM.ordinal] += shake * (sin(time * 21f) * 0.6f + sin(time * 34f) * 0.4f)
        target[N.SPEED.ordinal] += shake * 0.5f * sin(time * 17f + 1f)
        // ---- the needles move like real ones: a stiff spring, damped (the fuel and temperature needles slowly)
        for (n in N.values()) {
            val k = n.ordinal
            val (w, z) = when (n) { N.FUEL -> 2.2f to 1.1f; N.TEMP -> 3f to 1f; N.DEPTH -> 6f to 0.9f; else -> 15f to 0.62f }
            // a gauge check sweeps the slow ones fast too
            val ww = if (phase == Phase.CHECK && phaseT < 1.4f) max(w, 14f) else w
            val steps = 4; val h = dt / steps
            repeat(steps) {
                val a = ww * ww * (target[k] - pos[k]) - 2f * z * ww * vel[k]
                vel[k] += a * h; pos[k] += vel[k] * h
                // the stop pins: a needle falling onto its peg bounces a little
                if (pos[k] < -0.015f) { pos[k] = -0.015f; vel[k] = -vel[k] * 0.25f }
                if (pos[k] > 1.04f) { pos[k] = 1.04f; vel[k] = -vel[k] * 0.25f }
            }
        }

        // ---- the lamps
        val blink = sin(time * 2f * PI.toFloat() * 2f) > 0f          // 2 Hz
        for (k in lamp.indices) { lamp[k] = 0f; lampRed[k] = false }
        fun set(l: Dashes.L, on: Boolean, red: Boolean = false) { lamp[l.ordinal] = if (on) 1f else 0f; lampRed[l.ordinal] = red }
        if (phase == Phase.CHECK && phaseT < 1.2f) {
            for (l in Dashes.L.values()) set(l, true, l == Dashes.L.OIL || l == Dashes.L.TEMP || l == Dashes.L.CHECK || l == Dashes.L.KILL || l == Dashes.L.SHALLOW)
        } else if (powered) {
            set(Dashes.L.OIL, !i.running || i.oilWarn, true)
            set(Dashes.L.BATT, !i.running || volts < 11.8f, true)
            set(Dashes.L.TEMP, i.engineC > 95f && (i.engineC < 102f || blink), i.engineC > 100f)
            set(Dashes.L.CHECK, i.wear > 0.75f || i.engineC > 104f)
            when {
                i.fuel < i.critical -> set(Dashes.L.FUEL, blink, true)
                i.fuel < i.reserve -> set(Dashes.L.FUEL, true, false)
            }
            set(Dashes.L.RUN, i.running)
            set(Dashes.L.NAV, i.navLights); set(Dashes.L.ANCHOR, i.anchor); set(Dashes.L.SPOT, i.spot); set(Dashes.L.BILGE, i.bilge)
            set(Dashes.L.TRIM, i.trim > 0.94f)
            set(Dashes.L.KILL, !i.lanyard, true)
            val shallow = i.depth < SHALLOW
            set(Dashes.L.SHALLOW, shallow && blink, true)
            if (shallow) { beepT -= dt; if (beepT <= 0f) { beeps++; beepT = 1.6f } } else beepT = 0f
            set(Dashes.L.FARE, i.fare)
            // the emergency lamps wink with what they stand for: the blue lights fast, the siren slowly
            set(Dashes.L.BEACON, i.beacons && sin(time * 2f * PI.toFloat() * 2.7f) > -0.2f); set(Dashes.L.SIREN, i.siren && sin(time * 2f * PI.toFloat() * 0.83f) > -0.4f, true)
        }
    }
    private var beepT = 0f

    companion object {
        /** how long the gauge check takes (s) */
        const val CHECK_S = 1.5f
        /** the depth alarm (m) */
        const val SHALLOW = 1.0f
        private fun ease(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

        /** the lagoon's water temperature by month (°C, Venice, a typical year) and a little by the hour */
        fun waterC(month: Int, hour: Float): Float {
            val m = floatArrayOf(8.5f, 8.5f, 10.5f, 14f, 18.5f, 23f, 25.5f, 25.5f, 22.5f, 18f, 13.5f, 10f)
            return m[(month - 1).coerceIn(0, 11)] + 0.8f * sin((hour - 9f) / 24f * 2f * PI.toFloat())
        }
        /** how deep the water under the boat is likely to be (m), from the width of the water it is in: a narrow rio
         *  1 - 2 m, the Canal Grande about 5, the wide canals and the lagoon's channels deeper */
        fun depthOf(waterWidth: Float): Float = (0.75f + 0.085f * waterWidth).coerceIn(0.9f, 14f)
    }
}
