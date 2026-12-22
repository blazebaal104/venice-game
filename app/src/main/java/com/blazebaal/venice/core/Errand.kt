// The "go there, moor, load, take it there, moor, unload" jobs: cargo and the water ambulance (and any other job of
// that shape, from assets/jobs/errands.txt). Real places: the berths are the taxi's audited call points, the hospital is
// the Ospedale Civile's emergency pier on the Fondamente Nove, the depots are the real goods quays. Mooring is the
// shared realistic one (core/Mooring: approach judged, glide alongside, two lines, sway, push-off).
//   TO_A    drive to the pickup (beacon, waypoint). In reach, slow and parallel: ORMEGGIA.
//   MOOR_A  the glide in; LOAD the boxes go aboard / the patient is carried on (a few seconds, the boat tied up)
//   TO_B    the run: the clock (cargo: on time pays a bonus; ambulance: the patient's health falls, faster with knocks)
//   MOOR_B, UNLOAD, RESULT  paid by distance, time, care; then the next job comes
// Pure logic; jobs/ErrandRun puts it in the game.
package com.blazebaal.venice.core

import kotlin.math.*

object ErrandData {
    class Def(val id: String, val title: String, val pickups: List<String>, val drops: List<String>, val load: Float,
              val base: Float, val perKm: Float, val kmh: Float, val kgMin: Float, val kgMax: Float, val health: Boolean)
    val defs = ArrayList<Def>()
    /** per job: the three ladders' values at levels 0..5 (speed km/h, the second ladder, the third) */
    val ladders = HashMap<String, Array<FloatArray>>()
    fun parse(text: String) {
        defs.clear(); ladders.clear()
        for (raw in text.lineSequence()) {
            val ln = raw.trim(); if (ln.isEmpty() || ln.startsWith("#")) continue
            val p = ln.split("|")
            when (p[0]) {
                "job" -> defs.add(Def(p[1], p[2], p[3].split(",").map { it.trim() }, p[4].split(",").map { it.trim() }.filter { it.isNotEmpty() },
                    p[5].toFloat(), p[6].toFloat(), p[7].toFloat(), p[8].toFloat(), p[9].toFloat(), p[10].toFloat(), p[11] == "1"))
                "ladder" -> { val a = ladders.getOrPut(p[1]) { Array(3) { FloatArray(6) } }; val i = p[2].toInt(); for (k in 0 until 6) a[i][k] = p[3 + k].toFloat() }
            }
        }
    }
    fun def(id: String) = defs.first { it.id == id }
    fun lv(job: String, ladder: Int, level: Int) = ladders[job]?.get(ladder)?.get(level.coerceIn(0, 5)) ?: 0f
}

class Errand(val world: WorldMap, val def: ErrandData.Def, private val points: List<CallPoint>, seed: Long) {
    enum class Phase { TO_A, MOOR_A, LOAD, TO_B, MOOR_B, UNLOAD, RESULT }
    sealed class Ev {
        class Info(val text: String, val good: Boolean = true) : Ev()
        class Paid(val eur: Float, val line: String, val stars: Int) : Ev()
        class Dock(val kind: Int) : Ev()          // as TaxiShift's: 0 alongside, 1 sloppy bump, 2 cast off
        class Failed(val why: String) : Ev()
    }
    class Auto(val x: Float, val y: Float, val h: Float)

    private val rnd = java.util.Random(seed)
    var phase = Phase.TO_A; private set
    var a: CallPoint? = null; private set
    var b: CallPoint? = null; private set
    var hint = ""; private set
    var auto: Auto? = null; private set
    // the two lines while tied up (bow then stern: x, y, z each) and how far they are out (0..1)
    val lines = FloatArray(6); var lineT = 0f; private set; var linesOn = false; private set
    var side = 1f; private set
    // the load: kilos aboard (cargo), the patient's health 0..100 (ambulance), how intact the load is (0..1)
    var kg = 0f; private set
    var health = 100f; private set
    var intact = 1f; private set
    var clock = 0f; private set          // seconds on the run
    var allowed = 0f; private set        // seconds the run should take
    var done = 0; var earned = 0f; var bestTime = HashMap<String, Float>()
    // the ladders' effects (set by the caller from the job's levels)
    var careLevel = 0; var hullLevel = 0
    private var t0 = 0f; private var tied = 0f; private var pushT = -1f; private var waitT = 0f
    private var sx = 0f; private var sy = 0f; private var sh = 0f; private var tx = 0f; private var ty = 0f; private var th = 0f; private var mnx = 0f; private var mny = 1f
    private var moorT = 0f; private var moorDur = 2f; private var lastV = 0f; private val out = FloatArray(3)
    private var pendingDock = -1

    val target: CallPoint? get() = when (phase) { Phase.TO_A, Phase.MOOR_A, Phase.LOAD -> a; Phase.TO_B, Phase.MOOR_B, Phase.UNLOAD -> b; else -> null }
    val canMoor get() = (phase == Phase.TO_A || phase == Phase.TO_B) && hint.isEmpty()

    init { next(Float.NaN, Float.NaN) }

    private fun named(list: List<String>): List<CallPoint> =
        if (list.isEmpty() || list == listOf("*")) points.filter { it.kind == 0 } else points.filter { p -> list.any { p.name.equals(it, true) || p.name.startsWith("$it ", true) } }

    /** a new job: the pickup near the boat (cargo: a depot; ambulance: a patient somewhere), the drop at the other end */
    fun next(x: Float, y: Float) {
        val pa = named(def.pickups).ifEmpty { points }
        val near = if (x.isNaN()) pa else pa.sortedBy { hypot(it.cx - x, it.cy - y) }.take(max(3, pa.size / 3))
        a = near[rnd.nextInt(near.size)]
        val pb = named(def.drops).filter { it !== a && it.name != a!!.name && hypot(it.cx - a!!.cx, it.cy - a!!.cy) > 350f }.ifEmpty { named(def.drops).filter { it !== a } }.ifEmpty { points.filter { it !== a } }
        // not absurdly far: up to 2.5 km for cargo, the hospital wherever it is
        val pbN = pb.filter { hypot(it.cx - a!!.cx, it.cy - a!!.cy) < 2500f }.ifEmpty { pb }
        b = pbN[rnd.nextInt(pbN.size)]
        kg = if (def.kgMax > 0f) def.kgMin + (def.kgMax - def.kgMin) * rnd.nextFloat() else 0f
        health = if (def.health) 55f + 35f * rnd.nextFloat() else 100f
        intact = 1f; clock = 0f
        val km = hypot(b!!.cx - a!!.cx, b!!.cy - a!!.cy) * 1.35f / 1000f
        allowed = 25f + km / def.kmh * 3600f * 1.6f
        phase = Phase.TO_A; auto = null; linesOn = false
    }

    fun update(dt: Float, x: Float, y: Float, h: Float, v: Float, impact: Float): List<Ev> {
        val ev = ArrayList<Ev>()
        lastV = v
        if (pendingDock >= 0) { ev.add(Ev.Dock(pendingDock)); pendingDock = -1 }
        if (pushT >= 0f) {
            pushT += dt; val k = (pushT / Mooring.PUSH_S).coerceIn(0f, 1f); val o = Mooring.pushOff(k)
            auto = Auto(tx + mnx * o[0], ty + mny * o[0], th - side * o[1]); if (k >= 1f) { pushT = -1f; auto = null }
        }
        when (phase) {
            Phase.TO_A -> hint = moorHint(x, y, h, v, a!!)
            Phase.TO_B -> {
                clock += dt; hint = moorHint(x, y, h, v, b!!)
                if (def.health) {
                    // the patient: worse with time, much worse with knocks; the medical kit slows it
                    val care = 1f - 0.12f * careLevel
                    health -= dt * 0.55f * care
                    if (impact > 2f) health -= impact * 2.2f * care * (1f - 0.1f * hullLevel)
                    if (health <= 0f) { health = 0f; phase = Phase.RESULT; waitT = 0f; ev.add(Ev.Failed("Il paziente non ce l'ha fatta: corri, ma senza urti")); }
                } else if (impact > 2f) intact = (intact - impact * 0.02f * (1f - 0.12f * careLevel)).coerceAtLeast(0f)
            }
            Phase.MOOR_A, Phase.MOOR_B -> {
                moorT += dt / moorDur
                Mooring.glide(moorT.coerceIn(0f, 1f), sx, sy, sh, tx, ty, th, mnx, mny, out); auto = Auto(out[0], out[1], out[2])
                lineT = ((moorT - 0.5f) * 2f).coerceIn(0f, 1f)
                if (moorT >= 1f) { tied = 0f; t0 = 0f; phase = if (phase == Phase.MOOR_A) Phase.LOAD else Phase.UNLOAD
                    ev.add(Ev.Info(if (phase == Phase.LOAD) (if (def.health) "Il paziente sale a bordo" else "Carico in corso") else (if (def.health) "Il paziente viene portato in pronto soccorso" else "Scarico in corso"))) }
            }
            Phase.LOAD, Phase.UNLOAD -> {
                t0 += dt; tied += dt
                val w = Mooring.sway(tied); auto = Auto(tx + mnx * w[0], ty + mny * w[0], th + w[1] * side)
                if (t0 >= def.load) {
                    linesOn = false; lineT = 0f; pushT = 0f; ev.add(Ev.Dock(2))
                    if (phase == Phase.LOAD) { phase = Phase.TO_B; clock = 0f; ev.add(Ev.Info("Destinazione: ${b!!.name}")) }
                    else { pay(ev); phase = Phase.RESULT; waitT = 0f }
                }
            }
            Phase.RESULT -> { waitT += dt; if (waitT > 3f && pushT < 0f) next(x, y) }
        }
        return ev
    }

    private fun pay(ev: MutableList<Ev>) {
        val km = hypot(b!!.cx - a!!.cx, b!!.cy - a!!.cy) * 1.35f / 1000f
        var eur = def.base + def.perKm * km
        if (def.kgMax > 0f) eur *= 0.8f + 0.4f * (kg - def.kgMin) / max(1f, def.kgMax - def.kgMin)
        val onTime = clock <= allowed
        val stars: Int
        if (def.health) { eur *= 0.4f + 0.9f * health / 100f; stars = (1 + (health / 25f).toInt()).coerceIn(1, 5) }
        else { eur *= intact; if (onTime) eur *= 1.25f; stars = ((if (onTime) 3 else 1) + (intact * 2f).toInt()).coerceIn(1, 5) }
        done++; earned += eur
        val key = "${a!!.name}>${b!!.name}"
        if (clock < (bestTime[key] ?: Float.MAX_VALUE)) bestTime[key] = clock
        val line = if (def.health) "Paziente consegnato · salute ${health.roundToInt()}%" else "Consegnato" + (if (onTime) " in orario" else " in ritardo") + " · merce intatta ${(intact * 100).roundToInt()}%"
        ev.add(Ev.Paid(eur, line, stars))
    }

    /** a point with no known edge direction (rare): only the speed is judged */
    private fun verdict(h: Float, v: Float, p: CallPoint) =
        if (hypot(p.nx, p.ny) < 0.5f) (if (abs(v) > Mooring.SLOPPY_SPEED) Mooring.Verdict.TOO_FAST else Mooring.Verdict.CLEAN) else Mooring.judge(h, v, p.nx, p.ny)

    private fun moorHint(x: Float, y: Float, h: Float, v: Float, p: CallPoint): String {
        if (hypot(p.cx - x, p.cy - y) > 12f) return "Avvicinati al punto"
        val vd = verdict(h, v, p)
        if (vd == Mooring.Verdict.TOO_FAST || vd == Mooring.Verdict.BAD_ANGLE) return Mooring.hint(vd)
        return ""
    }

    /** the player pressed ORMEGGIA: the berth alongside the edge, the glide in, the two lines */
    fun moor(x: Float, y: Float, h: Float): Boolean {
        val p = target ?: return false
        if (!canMoor) return false
        val vd = verdict(h, lastV, p)
        val tangX = -p.ny; val tangY = p.nx
        val f1 = cos(h) * tangX + sin(h) * tangY
        val hx = if (f1 >= 0f) tangX else -tangX; val hy = if (f1 >= 0f) tangY else -tangY
        th = atan2(hy, hx)
        val off = 1.35f + (if (p.kind == 1) 0.3f else 0.45f)
        tx = p.x + p.nx * off; ty = p.y + p.ny * off
        sx = x; sy = y; sh = h; mnx = p.nx; mny = p.ny
        moorDur = Mooring.glideTime(sx, sy, tx, ty, lastV); moorT = 0f
        side = if ((-sin(th)) * (-p.nx) + cos(th) * (-p.ny) > 0f) 1f else -1f
        val posts = ArrayList<FloatArray>(); world.posts(p.x, p.y, 14f, posts)
        val ln = Mooring.lines(tx + hx * 3.2f, ty + hy * 3.2f, tx - hx * 3.2f, ty - hy * 3.2f, p.x, p.y, p.nx, p.ny, Ground.QUAY, posts)
        System.arraycopy(ln, 0, lines, 0, 6); linesOn = true; lineT = 0f
        pendingDock = if (vd == Mooring.Verdict.SLOPPY) 1 else 0
        if (vd == Mooring.Verdict.SLOPPY && def.health) health = (health - 4f).coerceAtLeast(1f)
        if (vd == Mooring.Verdict.SLOPPY && !def.health) intact = (intact - 0.05f).coerceAtLeast(0f)
        phase = if (phase == Phase.TO_A) Phase.MOOR_A else Phase.MOOR_B
        hint = ""
        return true
    }
    fun stop() { auto = null; linesOn = false; pushT = -1f }
}
