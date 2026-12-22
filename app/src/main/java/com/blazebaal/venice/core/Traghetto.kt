// The gondola traghetto: you row a gondola da parada across the Canal Grande at its real crossing points (Santa Sofia
// / Ca' d'Oro - Pescheria, San Tomà - Sant'Angelo, Santa Maria del Giglio - Salute, San Samuele - Ca' Rezzonico,
// Dogana - San Marco Vallaresso), 5 to 15 passengers standing, as Venetians do. The rowing: a stroke at a time, in
// rhythm - too quick and the oar slips, too slow and the gondola stops; a good rhythm builds the speed. Mooring at
// both ends is the shared realistic one. Pure logic: jobs/TraghettoRun puts it in the game.
package com.blazebaal.venice.core

import kotlin.math.*

class Traghetto(val world: WorldMap, private val pairs: List<Pair<CallPoint, CallPoint>>, seed: Long) {
    enum class Phase { TO_A, MOOR_A, BOARD, CROSS, MOOR_B, ALIGHT, RESULT }
    sealed class Ev {
        class Info(val text: String, val good: Boolean = true) : Ev()
        class Paid(val eur: Float, val n: Int, val seconds: Float) : Ev()
        class Dock(val kind: Int) : Ev()
        class Stroke(val good: Boolean) : Ev()
    }
    class Auto(val x: Float, val y: Float, val h: Float)

    private val rnd = java.util.Random(seed)
    var phase = Phase.TO_A; private set
    var a: CallPoint? = null; private set
    var b: CallPoint? = null; private set
    var name = ""; private set
    var hint = ""; private set
    var auto: Auto? = null; private set
    /** passengers aboard now (they get on one by one at the stop, off one by one at the other side) */
    var aboard = 0; private set
    var want = 0; private set            // how many are waiting at this crossing
    // the rowing: the speed it gives (m/s), the rhythm quality 0..1, the time since the last stroke
    var rowSpeed = 0f; private set
    var rhythm = 0f; private set
    var sinceStroke = 9f; private set
    var strokePhase = 0f; private set    // 0..1 through the stroke, for the gondolier's animation
    var oarLevel = 0; var boatLevel = 0; var hullLevel = 0
    var clock = 0f; private set
    var done = 0; var earned = 0f; var bestCross = Float.MAX_VALUE
    private var t0 = 0f; private var tied = 0f; private var pushT = -1f; private var waitT = 0f
    private var sx = 0f; private var sy = 0f; private var sh = 0f; private var tx = 0f; private var ty = 0f; private var th = 0f; private var mnx = 0f; private var mny = 1f
    private var moorT = 0f; private var moorDur = 2f; private var lastV = 0f; private val out = FloatArray(3)
    private var pendingDock = -1
    val side get() = 1f

    val target: CallPoint? get() = when (phase) { Phase.TO_A, Phase.MOOR_A, Phase.BOARD -> a; Phase.CROSS, Phase.MOOR_B, Phase.ALIGHT -> b; else -> null }
    val canMoor get() = (phase == Phase.TO_A || phase == Phase.CROSS) && hint.isEmpty()
    /** the best interval between strokes (s): a better oar and forcola allow a quicker stroke */
    val beat get() = 1.25f - 0.06f * oarLevel
    val topRow get() = JobRules.boats["traghetto"]?.let { it.topKmh(oarLevel) / 3.6f } ?: (1.67f + 0.22f * oarLevel)

    init { pick(Float.NaN, Float.NaN) }

    /** the nearest crossing (either way across), the passengers waiting there */
    fun pick(x: Float, y: Float) {
        val all = pairs.flatMap { listOf(it, it.second to it.first) }
        val p = if (x.isNaN()) all[rnd.nextInt(all.size)] else all.sortedBy { hypot(it.first.cx - x, it.first.cy - y) }.take(2)[rnd.nextInt(2)]
        a = p.first; b = p.second; name = "${p.first.name} → ${p.second.name}"
        want = 5 + rnd.nextInt(11); aboard = 0; clock = 0f
        phase = Phase.TO_A; auto = null
    }

    /** a tap on the oar: in rhythm it drives the gondola on, too soon it slips, after a long pause it starts again */
    fun stroke(ev: MutableList<Ev>) {
        if (phase == Phase.MOOR_A || phase == Phase.MOOR_B || phase == Phase.BOARD || phase == Phase.ALIGHT || phase == Phase.RESULT) return
        val gap = sinceStroke
        val good = abs(gap - beat) < 0.28f + 0.03f * oarLevel
        val early = gap < beat * 0.55f
        rhythm = when { good -> min(1f, rhythm + 0.25f); early -> max(0f, rhythm - 0.35f); else -> max(0f, rhythm - 0.1f) + (if (gap > beat * 2f) 0.15f else 0f) }
        rowSpeed = min(topRow, rowSpeed + (if (early) 0.05f else 0.25f + 0.45f * rhythm))
        sinceStroke = 0f; strokePhase = 0f
        ev.add(Ev.Stroke(good))
    }

    fun update(dt: Float, x: Float, y: Float, h: Float, v: Float): List<Ev> {
        val ev = ArrayList<Ev>()
        lastV = v
        if (pendingDock >= 0) { ev.add(Ev.Dock(pendingDock)); pendingDock = -1 }
        sinceStroke += dt; strokePhase = min(1f, strokePhase + dt / beat)
        // the gondola glides on between strokes, slowing in the water
        rowSpeed = max(0f, rowSpeed - dt * (0.32f + 0.25f * (1f - rhythm)))
        if (sinceStroke > beat * 2.2f) rhythm = max(0f, rhythm - dt * 0.4f)
        if (pushT >= 0f) {
            pushT += dt; val k = (pushT / Mooring.PUSH_S).coerceIn(0f, 1f); val o = Mooring.pushOff(k)
            auto = Auto(tx + mnx * o[0], ty + mny * o[0], th - o[1]); if (k >= 1f) { pushT = -1f; auto = null }
        }
        when (phase) {
            Phase.TO_A -> hint = moorHint(x, y, h, v, a!!)
            Phase.CROSS -> { clock += dt; hint = moorHint(x, y, h, v, b!!) }
            Phase.MOOR_A, Phase.MOOR_B -> {
                moorT += dt / moorDur; rowSpeed = 0f
                Mooring.glide(moorT.coerceIn(0f, 1f), sx, sy, sh, tx, ty, th, mnx, mny, out); auto = Auto(out[0], out[1], out[2])
                if (moorT >= 1f) { tied = 0f; t0 = 0f; phase = if (phase == Phase.MOOR_A) Phase.BOARD else Phase.ALIGHT }
            }
            Phase.BOARD, Phase.ALIGHT -> {
                t0 += dt; tied += dt
                val w = Mooring.sway(tied); auto = Auto(tx + mnx * w[0], ty + mny * w[0], th + w[1])
                // one person a step every 0.7 s
                if (t0 >= 0.7f) {
                    t0 = 0f
                    if (phase == Phase.BOARD) { if (aboard < want) aboard++ else { pushT = 0f; ev.add(Ev.Dock(2)); phase = Phase.CROSS; clock = 0f; ev.add(Ev.Info("Rema verso ${b!!.name}")) } }
                    else { if (aboard > 0) aboard-- else { pay(ev); pushT = 0f; ev.add(Ev.Dock(2)); phase = Phase.RESULT; waitT = 0f } }
                }
            }
            Phase.RESULT -> { waitT += dt; if (waitT > 2.5f && pushT < 0f) { val oa = b; pick(x, y); if (oa != null) { pairs.firstOrNull { it.first === oa || it.second === oa }?.let { pr -> a = oa; b = if (pr.first === oa) pr.second else pr.first; name = "${a!!.name} → ${b!!.name}" } } } }
        }
        return ev
    }

    private fun pay(ev: MutableList<Ev>) {
        val quick = (90f / max(30f, clock)).coerceIn(0.6f, 1.6f)
        val metres = hypot(b!!.cx - a!!.cx, b!!.cy - a!!.cy)
        val eur = JobRules.pay("traghetto", metres, want * 1.4f + 34f, (0.92f + 0.2f * (quick - 0.6f)) * (0.9f + want / 100f)) * (1f + 0.03f * (oarLevel + boatLevel + hullLevel))
        done++; earned += eur; if (clock < bestCross) bestCross = clock
        ev.add(Ev.Paid(eur, want, clock))
    }

    private fun moorHint(x: Float, y: Float, h: Float, v: Float, p: CallPoint): String {
        if (hypot(p.cx - x, p.cy - y) > 12f) return "Avvicinati all'approdo"
        if (hypot(p.nx, p.ny) < 0.5f) return if (abs(v) > Mooring.SLOPPY_SPEED) Mooring.hint(Mooring.Verdict.TOO_FAST) else ""
        val vd = Mooring.judge(h, v, p.nx, p.ny)
        return if (vd == Mooring.Verdict.TOO_FAST || vd == Mooring.Verdict.BAD_ANGLE) Mooring.hint(vd) else ""
    }

    fun moor(x: Float, y: Float, h: Float): Boolean {
        val p = target ?: return false
        if (!canMoor) return false
        val sloppy = hypot(p.nx, p.ny) >= 0.5f && Mooring.judge(h, lastV, p.nx, p.ny) == Mooring.Verdict.SLOPPY
        val tangX = -p.ny; val tangY = p.nx
        val f1 = cos(h) * tangX + sin(h) * tangY
        th = if (hypot(p.nx, p.ny) < 0.5f) h else atan2(if (f1 >= 0f) tangY else -tangY, if (f1 >= 0f) tangX else -tangX)
        tx = p.x + p.nx * 1.15f; ty = p.y + p.ny * 1.15f
        sx = x; sy = y; sh = h; mnx = p.nx; mny = p.ny
        moorDur = Mooring.glideTime(sx, sy, tx, ty, lastV); moorT = 0f
        pendingDock = if (sloppy) 1 else 0
        phase = if (phase == Phase.TO_A) Phase.MOOR_A else Phase.MOOR_B
        hint = ""; rowSpeed = 0f
        return true
    }
    fun stop() { auto = null; pushT = -1f }
}
