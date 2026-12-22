// The gondola ferry (traghetto da parada), one shift on one real crossing of the Canal Grande (core/FerryStops): the
// ferryman walks down his jetty, takes the oar, helps the people aboard, rows them across (core/Rowing: the oar is the only
// thing that moves her) and lands; they pay and walk off, the next ones are already queuing there, and back again.
// Pure logic: jobs/TraghettoRun puts it in the game, render/FerryScene draws it.
package com.blazebaal.venice.core

import kotlin.math.*

class Traghetto(val crossing: FerryStops.Crossing, start: FerryStops.Stop, cap: Int, seed: Long) {
    enum class Phase { /** he comes down the jetty and gets in */ WALK, /** takes the oar, sets it in the forcola */ OAR, BOARD, /** pushed out astern and turned */ CAST, ROW, /** the last metres into the berth */ DOCK, ALIGHT }
    sealed class Ev {
        class Info(val text: String, val sub: String = "", val good: Boolean = true) : Ev()
        class Paid(val eur: Float, val n: Int, val seconds: Float, val stars: Float, val why: String) : Ev()
        /** 0 alongside, 1 with a bump, 2 casting off */
        class Dock(val kind: Int) : Ev()
        /** the blade goes in ([out] false) or comes out, how hard */
        class Splash(val out: Boolean, val k: Float) : Ev()
        class Stroke(val grade: Rowing.Grade) : Ev()
        class Step(val on: Boolean) : Ev()
        class Coin : Ev()
        class Knock(val k: Float) : Ev()
        class Say(val text: String) : Ev()
    }
    class Pose(var x: Float, var y: Float, var h: Float)

    private val rnd = java.util.Random(seed)
    val rowing = Rowing(); val rower = FerryRower(); val people = FerryPeople(cap, rnd)
    var phase = Phase.WALK; private set
    /** where she lies or left from, and where she goes */
    var here = start; private set
    var there = if (start === crossing.a) crossing.b else crossing.a; private set
    /** the boat's place while she is held or carried; null: she is rowed */
    var auto: Pose? = Pose(start.berthX, start.berthY, start.berthH); private set
    var oarLevel = 0; var boatLevel = 0; var hullLevel = 0
    var clock = 0f; private set
    var done = 0; private set; var bestCross = Float.MAX_VALUE
    val aboard get() = people.aboard
    val want get() = people.toBoard
    var hint = ""; private set
    var canLand = false; private set
    /** metres to the landing's ring, and its bearing against the bow (radians) */
    var dist = 0f; private set
    /** 0..5: how this crossing is going */
    var stars = 5f; private set
    private var t = 0f; private var x = start.berthX; private var y = start.berthY; private var h = start.berthH
    /** where the rowed boat has got to after update() */
    val outX get() = x; val outY get() = y; val outH get() = h
    private var tied = 0f; private var roughSum = 0f; private var roughT = 0f; private var knocks = 0f; private var cut = 0f; private var dockCost = 0f
    private var cutCool = 0f; private var sayCool = 6f; private var knockCool = 0f; private var why = ""
    // the carried moves: a curve from (sx, sy, sh) to the berth, or astern out of it and round
    private var sx = 0f; private var sy = 0f; private var sh = 0f; private var ex = 0f; private var ey = 0f; private var eh = 0f; private var spin = 0f; private var dur = 1f
    private var dirX = 0f; private var dirY = 0f; private var cur = 0f; private var paidN = 0; private var curT = rnd.nextFloat() * 60f
    /** seconds of the shift: the picture is black at first, and everybody may still take their place */
    private var age = 0f; private var opened = false
    val lesson = FerryLesson()

    init { rower.begin(); people.gather(here, groupSize(), true); current() }

    private fun groupSize(): Int { val most = min(FerryPeople.SPOTS, people.cap - 5 - people.aboard); return (5 + rnd.nextInt(max(1, most - 4))).coerceIn(min(5, people.cap), max(5, most)) }
    private fun current() {
        // the canal runs across the crossing; the tide one way or the other
        val dx = crossing.b.x - crossing.a.x; val dy = crossing.b.y - crossing.a.y; val l = hypot(dx, dy); val s = if (rnd.nextBoolean()) 1f else -1f
        dirX = -dy / l * s; dirY = dx / l * s; cur = 0.06f + 0.12f * rnd.nextFloat()
    }
    /** the way the water runs now, world m/s */
    val currentX get() = dirX * cur * (0.75f + 0.25f * sin(curT * 0.11f)); val currentY get() = dirY * cur * (0.75f + 0.25f * sin(curT * 0.11f))

    /** the player's finger and button; the world as the boat meets it: [solid] as in Rowing.collide, [slope] of the water across the
     *  beam at her place, [vaporetti] the big boats about (x, y, heading, half length, half beam, speed) */
    class World(val solid: (Float, Float, FloatArray) -> Float, val slope: (Float, Float, Float) -> Float, val vaporetti: () -> List<FloatArray>)
    private val pose = FloatArray(3); private val out = ArrayList<Ev>()

    /** lands: the button. True when she is taken in */
    fun land(): Boolean {
        if (!canLand) return false
        val a = angle(h, there.berthH); val sloppy = abs(rowing.v) > 1.55f || a > 0.7f
        sx = x; sy = y; sh = h; ex = there.berthX; ey = there.berthY; eh = there.berthH; dur = (hypot(ex - sx, ey - sy) / 1.0f + 1.6f).coerceIn(5f, 16f); t = 0f; phase = Phase.DOCK; canLand = false; hint = ""
        dockCost = if (sloppy) 0.5f else 0f; auto = Pose(x, y, h); return true
    }
    private fun angle(a: Float, b: Float): Float { var d = a - b; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); return abs(d) }
    private fun sm(k: Float): Float { val q = k.coerceIn(0f, 1f); return q * q * (3f - 2f * q) }
    /** the ferryman rows by himself while she is carried: the same stroke the finger makes */
    private fun byHimself(dt: Float, on: Boolean) { val r = rowing; r.lateral = 0f; val b = r.beat; val q = (r.since % (b * 3f)); if (!on) { r.held = false; r.drag = 0f } else if (r.held) { r.drag = min(1f, r.drag + dt / Rowing.PUSH); if (r.drag >= 1f) r.held = false } else if (q >= b - 0.02f) { r.held = true; r.drag = 0.04f } }

    /** one step of the shift. In [bx], [by], [bh], [bv]: where the game has the boat and her speed */
    fun update(dt: Float, bx: Float, by: Float, bh: Float, w: World): List<Ev> {
        out.clear(); if (dt <= 0f) return out
        t += dt; age += dt; curT += dt; x = bx; y = by; h = bh
        rowing.oar = oarLevel; rowing.top = (JobRules.boats["traghetto"]?.topKmh(oarLevel) ?: (6f + 0.8f * oarLevel)) / 3.6f; rowing.load = (people.aboard / 15f).coerceIn(0f, 1f)
        if (!opened && age > 3.6f) { opened = true; people.curtain() }
        var helper = false
        when (phase) {
            Phase.WALK -> { hold(here); rowing.update(dt, 0f, false); if (!rower.ashore && !stepped) { stepped = true; rowing.rock(0.10f); out.add(Ev.Step(true)) }; if (rower.job == FerryRower.Job.TAKE) phase = Phase.OAR }
            Phase.OAR -> { hold(here); rowing.update(dt, 0f, false); if (rower.job == FerryRower.Job.SET && rower.there) board() }
            Phase.BOARD -> {
                hold(here); rowing.update(dt, 0f, false)
                if (want == 0) { if (people.count(FerryPeople.Doing.QUEUE, here) >= min(5, max(1, people.expected(here)))) { people.openBoarding(here, 15); rower.start(FerryRower.Job.HELP); out.add(Ev.Info("I passeggeri salgono", "dai la mano a ognuno")) } else if (people.expected(here) == 0) people.gather(here, groupSize(), false) }
                else if (people.allAboard()) { if (rower.job == FerryRower.Job.HELP) rower.start(FerryRower.Job.ROW) else if (rower.there) castOff() }
                helper = rower.job == FerryRower.Job.HELP && rower.there
            }
            Phase.CAST -> {
                val k = (t / dur).coerceIn(0f, 1f); byHimself(dt, k in 0.1f..0.9f); rowing.update(dt, 0f, false)
                // astern out of the berth first, then the stern swings and the bow comes round to the other bank
                val go = sm(k / 0.55f); val rot = sm((k - 0.38f) / 0.62f); val drift = 1.4f * sm((k - 0.5f) / 0.5f)
                auto?.let { it.x = here.berthX + here.nx * 10.2f * go + cos(eh) * drift; it.y = here.berthY + here.ny * 10.2f * go + sin(eh) * drift; it.h = here.berthH + spin * rot }
                if (k >= 1f) { phase = Phase.ROW; t = 0f; auto = null; rowing.v = 0.35f; rowing.yaw = 0f; rowing.held = false; rowing.drag = 0f; clock = 0f; out.add(Ev.Info("Rema verso ${there.name}", "trascina indietro per spingere il remo")) }
            }
            Phase.ROW -> row(dt, w)
            Phase.DOCK -> {
                val k = (t / dur).coerceIn(0f, 1f); byHimself(dt, k < 0.55f); rowing.update(dt, 0f, false); clock += dt
                // along a curve that leaves the way she points and arrives the way she lies
                val e = 1f - (1f - k) * (1f - k); val l = hypot(ex - sx, ey - sy) * 0.95f; val a = e * e * (3f - 2f * e); val b = e * (1f - e) * (1f - e); val c = -e * e * (1f - e)
                auto?.let { it.x = sx + (ex - sx) * a + cos(sh) * l * b + cos(eh) * l * c; it.y = sy + (ey - sy) * a + sin(sh) * l * b + sin(eh) * l * c
                    var d = eh - sh; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); it.h = sh + d * sm(e * 1.15f) }
                if (k >= 1f) { phase = Phase.ALIGHT; t = 0f; tied = 0f; here = there; there = if (here === crossing.a) crossing.b else crossing.a; out.add(Ev.Dock(if (dockCost > 0f) 1 else 0)); rowing.rock(if (dockCost > 0f) 0.14f else 0.05f); paidN = people.aboard; people.openLeaving(here); rower.start(FerryRower.Job.HELP) }
            }
            Phase.ALIGHT -> {
                hold(here); rowing.update(dt, 0f, false); helper = rower.job == FerryRower.Job.HELP && rower.there
                if (people.allOff()) { pay(); done++; phase = Phase.BOARD; t = 0f; people.openBoarding(here, 0); if (people.expected(here) == 0) people.gather(here, groupSize(), false) }
            }
        }
        rower.offer = people.hand
        people.dip = 0f; people.coins = 0
        people.update(dt, helper, rowing.rough, rowing.tilt)
        if (people.dip != 0f) { rowing.rock(people.dip); out.add(Ev.Step(people.dip > 0f)) }
        for (i in 0 until people.coins) out.add(Ev.Coin())
        rower.update(dt, rowing, rowing.tilt)
        if (rowing.enter > 0f) { out.add(Ev.Splash(false, rowing.enter)); if (phase == Phase.ROW) rowing.grade?.let { out.add(Ev.Stroke(it)) }; rowing.enter = 0f }
        if (rowing.leave > 0f) { out.add(Ev.Splash(true, rowing.leave)); rowing.leave = 0f }
        return out
    }
    private var stepped = false
    private fun board() { phase = Phase.BOARD; t = 0f; people.openBoarding(here, 0) }
    private fun hold(s: FerryStops.Stop) { tied += 0f; val a = auto ?: Pose(0f, 0f, 0f).also { auto = it }
        // she breathes against the rope pads
        val k = min(1f, t / 1.5f); a.x = s.berthX + s.nx * 0.03f * sin(age * 0.7f) * k; a.y = s.berthY + s.ny * 0.03f * sin(age * 0.7f) * k; a.h = s.berthH + 0.004f * sin(age * 0.5f + 1f) * k }

    private fun castOff() {
        phase = Phase.CAST; t = 0f; dur = 8.5f; stars = 5f; roughSum = 0f; roughT = 0f; knocks = 0f; cut = 0f; dockCost = 0f; why = ""; current()
        val px = here.berthX + here.nx * 10.2f; val py = here.berthY + here.ny * 10.2f; eh = atan2(there.ringY - py, there.ringX - px)
        // round the way that keeps the bow off the jetty: the poles' side is open
        var d = eh - here.berthH; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); if (abs(d) > 2.6f && d > 0f) d -= 2f * PI.toFloat(); spin = d
        out.add(Ev.Dock(2))
        // the next ones over there start out now, so that they stand waiting when she comes
        val n = min(groupSize(), people.free); if (people.expected(there) < 5 && n >= 3) people.gather(there, n, false)
    }

    private fun row(dt: Float, w: World) {
        clock += dt; val r = rowing; val c = cos(h); val sn = sin(h)
        val slope = w.slope(x, y, h); r.update(dt, slope, true)
        pose[0] = x + (r.v * c + currentX - slope * -sn * 0.9f) * dt; pose[1] = y + (r.v * sn + currentY - slope * c * 0.9f) * dt; pose[2] = h + r.yaw * dt
        val blow = r.collide(pose, w.solid); x = pose[0]; y = pose[1]; h = pose[2]; knockCool -= dt; cutCool -= dt; sayCool -= dt
        val take = 1f - 0.12f * hullLevel
        if (blow > 0.28f && knockCool <= 0f) { knockCool = 1.6f; knocks += (if (blow > 0.9f) 1f else 0.5f) * take; why = "un urto"; out.add(Ev.Knock(blow)); if (sayCool < 0f) { sayCool = 7f; out.add(Ev.Say(KNOCK[rnd.nextInt(KNOCK.size)])) } }
        roughT += dt; roughSum += max(0f, r.rough - 0.35f - 0.04f * boatLevel) * dt
        if (r.rough > 0.85f && sayCool < 0f && people.aboard > 0) { sayCool = 9f; out.add(Ev.Say(ROUGH[rnd.nextInt(ROUGH.size)])) }
        // giving way: a vaporetto close, coming on, that would meet her - the ferry waits
        for (b in w.vaporetti()) { if (b.size < 6 || abs(b[5]) < 1.2f) continue
            val dx = x - b[0]; val dy = y - b[1]; val bc = cos(b[2]); val bs = sin(b[2]); val f = dx * bc + dy * bs; val s = -dx * bs + dy * bc
            if (f > b[3] && f < b[3] + 6f + abs(b[5]) * 3.2f && abs(s) < b[4] + 4.6f) { if (cutCool <= 0f && r.v > 0.3f) { cut += 1f; cutCool = 12f; why = "hai tagliato la strada al vaporetto"; out.add(Ev.Info("Dai la precedenza al vaporetto", "-1 stella", false)) } } }
        stars = (5f - knocks - cut - (roughSum / 6f).coerceAtMost(1.5f) - ((clock - PAR(crossing) * 2.2f) / 60f).coerceIn(0f, 1f)).coerceIn(1f, 5f)
        val rx = there.ringX - x; val ry = there.ringY - y; dist = hypot(rx, ry)
        // near the berth's mouth, slowly and pointing in: she can be taken in
        val near = dist < 7.5f; val slow = abs(r.v) < 2.1f; val a = angle(h, there.berthH)
        canLand = near && slow && a < 1.15f; hint = if (!near) "" else if (!slow) "Rallenta: non spingere più" else if (a >= 1.15f) "Punta la prua verso la riva" else ""
        lesson.update(dt, r, near, canLand)
    }
    private fun PAR(c: FerryStops.Crossing) = 12f + c.length / 1.35f

<<<<<<< HEAD
    /** stars to skill: five pay a fifth more, one a fifth less */
    private fun pay() {
        var s = stars - dockCost; if (dockCost > 0f && why.isEmpty()) why = "approdo brusco"; if (why.isEmpty() && s < 4.6f) why = "vogata a scatti"
        s = (round(s.coerceIn(1f, 5f) * 2f) / 2f); val eur = fare(crossing, paidN, s) * (1f + 0.03f * (oarLevel + boatLevel + hullLevel))
        if (clock < bestCross) bestCross = clock; out.add(Ev.Paid(eur, paidN, clock, s, if (s >= 4.75f) "" else why)); stars = 5f
=======
    private fun moorHint(x: Float, y: Float, h: Float, v: Float, p: CallPoint): String {
        return Mooring.missing(p.x, p.y, p.nx, p.ny, x, y, h, v, "Avvicinati all'approdo")
>>>>>>> origin/main
    }
    fun stop() { auto = null; people.clear() }

<<<<<<< HEAD
    companion object {
        /** what a crossing is worth: its time by the clock (casting off, the water, landing, everybody off and the next ones on) at the jobs' hourly rate */
        fun fare(c: FerryStops.Crossing, n: Int, stars: Float) = JobRules.pay("traghetto", c.length, 22f + n * 3.2f, 0.8f + 0.1f * (stars - 1f))
        private val KNOCK = arrayOf("Ehi, piano!", "Ostrega, che botta!", "Tenetevi forte!", "Attento al palo!")
        private val ROUGH = arrayOf("Balla un po', eh?", "Mi tengo a lei…", "Che onda!", "Più dolce, gondoliere!")
=======
    fun moor(x: Float, y: Float, h: Float): Boolean {
        val p = target ?: return false
        if (!canMoor) return false
        hint = moorHint(x, y, h, lastV, p); if (hint.isNotEmpty()) return false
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
>>>>>>> origin/main
    }
}

/** the first crossing, taught as it happens: each line stays until it has been done */
class FerryLesson {
    var on = false
    var step = 0; private set
    private var t = 0f; private var good = 0; private var seen = 0; private var side = 0f
    val text get() = if (!on) "" else when (step) { 0 -> "Appoggia il dito sul remo e trascinalo indietro: spingi l'acqua"; 1 -> "Alza il dito: il remo esce dall'acqua e torna avanti"
        2 -> "L'anello si chiude sul remo: riparti proprio quando lo tocca"; 3 -> "Trascina un po' a sinistra o a destra per girare la prua"; 4 -> "Segui la linea chiara fino all'approdo"; 5 -> "Smetti di spingere e tocca APPRODA"; else -> "" }
    fun begin() { on = true; step = 0; t = 0f; good = 0; seen = 0; side = 0f }
    internal fun update(dt: Float, r: Rowing, near: Boolean, can: Boolean) {
        if (!on) return; t += dt
        when (step) {
            0 -> if (r.s > 0.7f) next()
            1 -> if (r.s < 0.1f && !r.held) { next(); seen = r.strokes }
            2 -> { if (r.strokes > seen) { seen = r.strokes; if (r.grade == Rowing.Grade.PERFECT || r.grade == Rowing.Grade.GOOD) good++ }; if (good >= 3) next() }
            3 -> { side += abs(r.steer) * dt; if (side > 0.8f) next() }
            4 -> if (near) next()
            5 -> if (can) t = 0f
        }
        if (near && step < 4 && good >= 1) step = 5
    }
    private fun next() { step++; t = 0f }
    /** landed: that was all of it */
    fun finish() { on = false }
}
