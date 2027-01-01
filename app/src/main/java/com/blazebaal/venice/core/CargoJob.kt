// A cargo shift: to the depot, along its quay, an order off the board, the goods aboard one by one, the run with a heavy
// boat and a load that can shift, the mooring, the goods ashore, the customer's signature, the pay - and on to the next
// depot. Pure logic; jobs/CargoRun puts it in the game, core/CargoWork moves people and goods, core/CargoHold holds them.
package com.blazebaal.venice.core

import kotlin.math.*

class CargoJob(private val world: WorldMap) {
    companion object { /** how fast the work goes with nobody hurrying it */ const val CALM = 1.15f }
    enum class Phase { /** looking for the next depot */ IDLE, TO_DEPOT, MOOR_IN, /** the board: pick one */ ORDERS, LOAD, RUN, MOOR_OUT, UNLOAD, SIGN, /** paid; still tied up for a moment */ RESULT }
    sealed class Ev {
        class Info(val text: String, val sub: String = "", val good: Boolean = true) : Ev()
        /** as TaxiShift's: 0 alongside, 1 a bump, 2 cast off */
        class Dock(val kind: Int) : Ev()
        class Paid(val eur: Float, val line: String, val stars: Int) : Ev()
        /** 0 set down, 1 the hook on, 2 the load slides, 3 something broke or fell, 4 the load under a bridge */
        class Sound(val kind: Int, val k: Float) : Ev()
    }
    var phase = Phase.IDLE; private set
    var depot: Cargo.Stop? = null; private set
    var orders: List<Cargo.Order>? = null
    var order: Cargo.Order? = null; private set
    val hold = CargoHold()
    /** the work at the depot and at the drop; the one left behind stays to be seen while the boat leaves */
    var work: CargoWork? = null; private set; var left: CargoWork? = null; private set
    var clock = 0f; private set
    var hint = ""; private set
    /** the upgrades (set by the caller): the load ladder, and every ladder together */
    var loadLevel = 0; var levels = 0
    /** the player is in a hurry to see the work done */
    var hurry = false
    /** the work's own clock; the people's bodies go by it too (render/CargoArt) */ val pace = SceneClock(3.5f / CALM)
    /** called between two small steps of a hurried frame, with the seconds the bodies have to go through */ var between: ((CargoWork, Float) -> Unit)? = null
    // the boat held at its berth, and the two lines (as core/Errand's)
    class Auto(var x: Float, var y: Float, var h: Float)
    private val pose = Auto(0f, 0f, 0f); private var held = false
    val auto: Auto? get() = if (held) pose else null
    val lines = FloatArray(6); var lineT = 0f; private set; var linesOn = false; private set
    val side get() = berthSide
    private var berthSide = 1f
    private var sx = 0f; private var sy = 0f; private var sh = 0f; private var tx = 0f; private var ty = 0f; private var th = 0f; private var mnx = 0f; private var mny = 1f
    private var moorT = 0f; private var moorDur = 2f; private var tied = 0f; private var pushT = -1f; private var lastV = 0f; private val out = FloatArray(3)
    private var dock = -1; private var wait = 0f
    // the last run, for the card
    class Result(val order: Cargo.Order, val whole: Float, val broken: Int, val onTime: Boolean, val clock: Float, val stars: Int, val eur: Float)
    var result: Result? = null; private set
    var done = 0; private set

    val target: CallPoint? get() = when (phase) { Phase.TO_DEPOT -> depot?.p; Phase.RUN -> order?.to; else -> null }
    val canMoor get() = target != null && hint.isEmpty()
    val onTime get() = order.let { it == null || clock <= it.allowed }

    private fun site(p: CallPoint, room: CargoRoom, drop: Boolean) = CargoWork(p.x, p.y, p.nx, p.ny, if (p.kind == 1) Ground.DECK else Ground.QUAY, room.depth(p), drop)
    fun go(d: Cargo.Stop, room: CargoRoom) { depot = d; orders = null; order = null; left = work; work = site(d.p, room, false); phase = Phase.TO_DEPOT; hint = "Avvicinati al punto"; hold.pieces.clear(); hold.weigh() }

    fun choose(i: Int, room: CargoRoom): Boolean {
        val o = orders?.getOrNull(i) ?: return false; if (phase != Phase.ORDERS) return false
        order = o; hold.set(o.items); hold.weigh(); hurry = false
        work!!.load(hold, Cargo.craneSpeed(loadLevel)); phase = Phase.LOAD; next = site(o.to, room, true); return true
    }
    private var next: CargoWork? = null

    // what the boat did, for the load: its speeds a step ago
    private var pu = Float.NaN; private var pv = 0f; private var shiftSaid = 0f; private var wholeSaid = 1f
    /** the headroom of the bridge ahead the load may not clear, NaN: none; [bridgeAt] metres to it */
    var lowBridge = Float.NaN; private set; var bridgeAt = 0f; private set
    private var bridgeT = 0f; private var struck: FloatArray? = null

    /** the boat now: where, heading, speeds in its own frame, how it lies; [knock] a new blow (m/s) */
    fun update(dt: Float, x: Float, y: Float, h: Float, surge: Float, sway: Float, yaw: Float, roll: Float, pitch: Float, knock: Float, boatM: FloatArray?): List<Ev> {
        val ev = ArrayList<Ev>(2); lastV = surge
        if (dock >= 0) { ev.add(Ev.Dock(dock)); dock = -1 }
        if (pushT >= 0f) {
            pushT += dt; val k = (pushT / Mooring.PUSH_S).coerceIn(0f, 1f); val o = Mooring.pushOff(k)
            pose.x = tx + mnx * o[0]; pose.y = ty + mny * o[0]; pose.h = th - berthSide * o[1]; if (k >= 1f) { pushT = -1f; held = false }
        }
        hint = target?.let { moorHint(x, y, h, surge, it) } ?: ""
        val w = work; if (w != null) { w.boat(if (phase.ordinal in Phase.MOOR_IN.ordinal..Phase.LOAD.ordinal || phase.ordinal >= Phase.MOOR_OUT.ordinal) boatM else null) }
        val sec = pace.tick(dt, hurry && (phase == Phase.LOAD || phase == Phase.UNLOAD))
        when (phase) {
            Phase.TO_DEPOT -> w?.step(dt)
            Phase.MOOR_IN, Phase.MOOR_OUT -> {
                w?.step(dt); moorT += dt / moorDur
                Mooring.glide(moorT.coerceIn(0f, 1f), sx, sy, sh, tx, ty, th, mnx, mny, out); pose.x = out[0]; pose.y = out[1]; pose.h = out[2]; lineT = ((moorT - 0.5f) * 2f).coerceIn(0f, 1f)
                if (moorT >= 1f) { tied = 0f; if (phase == Phase.MOOR_IN) phase = Phase.ORDERS else { phase = Phase.UNLOAD; hurry = false; w!!.unload(hold, Cargo.craneSpeed(loadLevel)) } }
            }
            Phase.ORDERS -> { lie(dt); w?.step(dt) }
            Phase.LOAD, Phase.UNLOAD -> {
                lie(dt)
                // small steps, so that a quick look doesn't make anybody jump
                if (!pace.running) { var t = sec * CALM; while (t > 1e-4f) { val s = min(t, 0.034f); w!!.step(s); t -= s; for (q in w.sounds) ev.add(Ev.Sound(q, 1f)) } }
                else for (i in 0 until pace.steps) { w!!.step(pace.step * CALM); for (q in w.sounds) ev.add(Ev.Sound(q, 1f)); if (i < pace.steps - 1) between?.invoke(w, pace.step) }
                if (!w!!.working) if (phase == Phase.LOAD) { castOff(ev); left = w; work = next; phase = Phase.RUN; clock = 0f; pu = Float.NaN; wholeSaid = 1f; ev.add(Ev.Info("Consegna a ${order!!.to.name}", order!!.load.title)) } else { phase = Phase.SIGN; w.sign() }
            }
            Phase.RUN -> { clock += dt; w?.step(dt); drive(dt, x, y, h, surge, sway, yaw, roll, pitch, knock, ev) }
            Phase.SIGN -> { lie(dt); w!!.step(dt); if (w.signed) { pay(ev); phase = Phase.RESULT; wait = 0f } }
            Phase.RESULT -> { wait += dt; w?.step(dt); if (wait < 2.5f) lie(dt) else if (linesOn) castOff(ev); if (wait > 6.5f && pushT < 0f) phase = Phase.IDLE }
            Phase.IDLE -> w?.step(dt)
        }
        // the quay left behind goes on living until it is out of sight
        left?.let { l -> l.boat(null); if (hypot(l.ex - x, l.ey - y) > 220f) left = null else if (l !== work) l.step(dt) }
        return ev
    }
    private fun lie(dt: Float) { tied += dt; val s = Mooring.sway(tied); pose.x = tx + mnx * s[0]; pose.y = ty + mny * s[0]; pose.h = th + s[1] * berthSide; held = true }
    private fun castOff(ev: MutableList<Ev>) { linesOn = false; lineT = 0f; pushT = 0f; ev.add(Ev.Dock(2)) }

    private fun drive(dt: Float, x: Float, y: Float, h: Float, u: Float, v: Float, yaw: Float, roll: Float, pitch: Float, knock: Float, ev: MutableList<Ev>) {
        if (!held && dt > 0f) {
            if (pu.isNaN()) { pu = u; pv = v }
            // a blow stops the boat within a frame: the load feels at most a 3 m/s jerk of it
            val ax = ((u - pu).coerceIn(-3f, 3f)) / dt - v * yaw; val ay = ((v - pv).coerceIn(-3f, 3f)) / dt + u * yaw
            hold.step(dt, ax, ay, roll, pitch, knock, Cargo.grip(loadLevel), Cargo.care(loadLevel)); pu = u; pv = v
            shiftSaid -= dt
            val wh = hold.whole()
            if (hold.blow > 0.9f) ev.add(Ev.Sound(3, (hold.blow / 4f).coerceIn(0.2f, 1f)))
            if (hold.moved > 0.25f && shiftSaid <= 0f) { shiftSaid = 5f; ev.add(Ev.Sound(2, hold.moved.coerceIn(0f, 1f))); ev.add(Ev.Info("LA MERCE SI SPOSTA", if (knock > 1f) "evita gli urti" else "vira e frena più piano", false)) }
            else if (wholeSaid - wh > 0.12f) { wholeSaid = wh; ev.add(Ev.Info("MERCE DANNEGGIATA", "intatta al ${(wh * 100).roundToInt()}%", false)) }
        } else pu = Float.NaN
        bridges(dt, x, y, h, u, ev)
    }
    /** a load that stands higher than the boat: told before a low bridge, and what happens to it under one */
    private fun bridges(dt: Float, x: Float, y: Float, h: Float, u: Float, ev: MutableList<Ev>) {
        val top = hold.top - hold.sink + 0.04f
        val c = cos(h); val s = sin(h)
        for (b in Obstacles.headroom) {
            if (b[5] >= top || abs(b[0] - x) > b[3] + 8f || abs(b[1] - y) > b[3] + 8f || b === struck) continue
            // the load's own place, amidships and forward, under the span?
            val px = x + c * 0.7f - b[0]; val py = y + s * 0.7f - b[1]; val bc = cos(b[2]); val bs = sin(b[2])
            if (abs(px * bc + py * bs) < b[3] && abs(-px * bs + py * bc) < b[4] * 0.6f) { struck = b; for (p in hold.pieces) if (p.aboard && p.z + p.kind.h - hold.sink > b[5] - 0.04f) { p.whole = (p.whole - 0.35f - 0.02f * abs(u)).coerceAtLeast(0f); if (p.kind.h > 1.6f && p.toppled == 0) p.toppled = if (p.y >= 0f) 1 else -1 }; ev.add(Ev.Sound(4, 1f)); ev.add(Ev.Info("IL CARICO HA URTATO IL PONTE", "è troppo alto per passare", false)) }
        }
        bridgeT -= dt; if (bridgeT > 0f) return
        bridgeT = 0.3f; var near = 95f; val was = lowBridge; lowBridge = Float.NaN
        if (top > 1.9f) for (b in Obstacles.headroom) {
            if (b[5] > top + 0.35f || b === struck) continue
            val dx = b[0] - x; val dy = b[1] - y; val along = dx * c + dy * s; val off = abs(-dx * s + dy * c)
            if (along > -2f && along < near && off < 7f + along * 0.35f) { near = along; lowBridge = b[5]; bridgeAt = along.coerceAtLeast(0f) }
        }
        if (!lowBridge.isNaN() && was.isNaN()) ev.add(if (lowBridge < top) Ev.Info("PONTE TROPPO BASSO", "passa ${m(lowBridge)}, il carico è alto ${m(top)}: gira al largo", false) else Ev.Info("PONTE BASSO", "ci passi per ${((lowBridge - top) * 100).roundToInt()} cm: vai piano", false))
        if (struck != null && hypot(struck!![0] - x, struck!![1] - y) > 60f) struck = null
    }
    private fun m(v: Float) = String.format(java.util.Locale.ITALY, "%.1f m", v)

    private fun pay(ev: MutableList<Ev>) {
        val o = order!!; val wh = hold.whole(); val ok = onTime; val skill = Cargo.skill(ok, wh); val st = Cargo.stars(ok, wh); val eur = o.pay * skill; val broken = hold.pieces.count { it.whole < 0.7f }
        result = Result(o, wh, broken, ok, clock, st, eur); done++
        ev.add(Ev.Paid(eur, "${if (ok) "In orario" else "In ritardo"} · merce intatta al ${(wh * 100).roundToInt()}%", st))
    }

    private fun moorHint(x: Float, y: Float, h: Float, v: Float, p: CallPoint): String {
        // the one rule of every job: alongside, slow and close
        return Mooring.missing(p.x, p.y, p.nx, p.ny, x, y, h, v, "Avvicinati al punto")
    }
    fun moor(x: Float, y: Float, h: Float): Boolean {
        val p = target ?: return false; if (!canMoor) return false
        hint = moorHint(x, y, h, lastV, p); if (hint.isNotEmpty()) return false
        val vd = Mooring.judge(h, lastV, p.nx, p.ny); val ax = -p.ny; val ay = p.nx; val f = if (cos(h) * ax + sin(h) * ay >= 0f) 1f else -1f
        berthSide = f; val hx = ax * f; val hy = ay * f; th = atan2(hy, hx)
        tx = p.x + p.nx * CargoWork.EDGE; ty = p.y + p.ny * CargoWork.EDGE; sx = x; sy = y; sh = h; mnx = p.nx; mny = p.ny
        moorDur = Mooring.glideTime(sx, sy, tx, ty, lastV); moorT = 0f; pushT = -1f; pose.x = x; pose.y = y; pose.h = h; held = true
        val posts = ArrayList<FloatArray>(); world.posts(p.x, p.y, 14f, posts)
        Mooring.lines(tx + hx * 4.95f, ty + hy * 4.95f, tx - hx * 5.35f, ty - hy * 5.35f, p.x, p.y, p.nx, p.ny, if (p.kind == 1) Ground.DECK else Ground.QUAY, posts).copyInto(lines); linesOn = true; lineT = 0f
        work?.moored(th)
        if (vd == Mooring.Verdict.SLOPPY) { dock = 1; if (phase == Phase.RUN) for (q in hold.pieces) q.whole = (q.whole - 0.05f * q.kind.fragile * Cargo.care(loadLevel)).coerceAtLeast(0f) } else dock = 0
        phase = if (phase == Phase.TO_DEPOT) Phase.MOOR_IN else Phase.MOOR_OUT; hint = ""; lowBridge = Float.NaN
        return true
    }
}
