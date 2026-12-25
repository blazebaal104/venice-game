// The work at the quay: three people and the crane move the goods, one by one, from the stacks to their place in the hold,
// and from the hold to the quay at the other end, where the customer signs. Nobody jumps: they walk over the gangplank one
// at a time, bend, take hold, lift, carry, set down; a piece is always on the quay, in the hold, in somebody's arms or on
// the hook. The renderer reads [people] (an Act each, world frame) and [matrix] of every piece.
//
// Site frame: x along the moored boat (to its bow), q across, from the boat's middle towards the quay, z over the water.
package com.blazebaal.venice.core

import kotlin.math.*

class CargoWork(/** the edge's point, its normal out to the water */ val ex: Float, val ey: Float, val nx: Float, val ny: Float, val quayZ: Float, /** clear quay behind the edge (m) */ val depth: Float,
                /** the drop (a customer waits) or the depot (the boss waits) */ val drop: Boolean) {
    companion object {
        /** the boat's middle to the edge: half its beam and the tyres */
        const val EDGE = 1.72f
        const val PLANK_IN = 0.47f; const val PLANK_OUT = 2.04f; const val BOX = 0.42f; const val DECK = 0.985f; const val HELM_X = -4.02f; const val SOLE = 0.34f; const val DOOR_X = -4.45f
        /** the levers on the valve block, boat x, and their pivots */
        val LEVER_X = floatArrayOf(3.455f, 3.493f, 3.531f, 3.569f); const val LEVER_Y = -0.36f; const val LEVER_Z = 1.63f
        /** how far a lever leans at full throw (rad) */
        const val TILT = 0.36f
        /** where the three on the quay wait: behind the crane's goods, clear of the stacks and of the way to the plank */
        private val HOME = floatArrayOf(2.1f, 0.8f, -0.7f)
        private const val PI_ = PI.toFloat()
        fun wrap(a: Float): Float { var v = a; while (v > PI_) v -= 2 * PI_; while (v < -PI_) v += 2 * PI_; return v }
    }
    /** which way the boat lies: +1 the quay to port */
    var side = 1f; private set
    /** the moored boat's matrix (render), null: at rest on flat water */
    private val boatM = FloatArray(16); private var haveM = false

    class Person(val role: Int) {
        val act = Act()
        var x = 0f; var q = 0f; var yaw = 0f; var bend = 0f; var speed = 0f
        /** what is in their arms, and how far it has come from where it lay (0) to the arms (1) */
        var carry: CargoHold.Piece? = null; var grab = 0f
        internal val from = FloatArray(4); internal val plan = ArrayDeque<Step>(); internal var t = 0f
        /** the clipboard in the left hand; writing on it 0..1 */
        var board = false; var writing = 0f
        internal /** the hands are on what hangs from the crane */ var steadying = false; var stoop = 0f
        /** hands on the crane's levers / on a load that is coming down */
        var levers = false; var steady: CargoHold.Piece? = null
        var aboard = 0f
        internal var home = FloatArray(3)
    }
    internal class Step(val kind: Int, val x: Float = 0f, val q: Float = 0f, val secs: Float = 0f, val piece: CargoHold.Piece? = null)
    private object K { const val GO = 0; const val FACE = 1; const val TAKE = 2; const val PUT = 3; const val LOCK = 4; const val FREE = 5; const val WAIT = 6; const val LEVERS = 7 }

    /** two carriers, the boss (or the customer), and you: at the wheel until the crane is needed */
    val people = Array(4) { Person(it) }
    val me get() = people[3]
    /** you are out of the shelter */
    val meAway get() = me.plan.isNotEmpty() || me.levers || hypot(me.x - HELM_X, me.q) > 0.06f
    /** the player works the crane: slew (+ to port), reach (+ out), rope (+ up), -1 .. 1 each; false: it works by itself */
    var manual = false; var inSlew = 0f; var inReach = 0f; var inRope = 0f
    /** the crane is waiting for the player: where the hook has to go (boat frame x, y), how far it is; the next thing to do */
    val craneOn get() = me.levers && cs != 0
    val stage get() = cs
    /** the height of what lies there, for the mark on it */
    var markZ = 0f; private set
    val aimAt = FloatArray(3); var aimOff = 0f; private set
    private var mr = 2f; private var ma = 0f; private var over1 = false; private var delay = 0f
    val crane = CargoCrane()
    /** each piece: 0 on the quay, 1 in the hold, 2 in somebody's arms, 3 on the hook */
    val where = HashMap<CargoHold.Piece, Int>()
    /** its place on the quay: x, q, z, yaw (site frame) */
    val quay = HashMap<CargoHold.Piece, FloatArray>()
    private var hold: CargoHold? = null
    private var lock: Person? = null
    private val handJobs = ArrayDeque<CargoHold.Piece>(); private val craneJobs = ArrayDeque<CargoHold.Piece>()
    private var cs = 0; private var ct = 0f; private var cp: CargoHold.Piece? = null
    /** the piece on the hook: its middle's x, y (boat frame), foot's z, yaw */
    private val hung = FloatArray(4)
    var loading = false; private set; var working = false; private set
    var total = 0; private set; var done = 0; private set
    var signT = -1f; private set
    /** a sound at (what: 0 set down, 1 hooked) this step */
    val sounds = ArrayList<Int>()
    var craneSpeed = 1f

    init {
        val g = arrayOf(floatArrayOf(HOME[0], 3.1f), floatArrayOf(HOME[1], 3.3f), floatArrayOf(HOME[2], 4.0f))
        me.x = HELM_X; me.q = 0f; me.home = floatArrayOf(HELM_X, 0f, 0f); me.aboard = 1f
        for ((i, p) in people.take(3).withIndex()) { p.home = floatArrayOf(g[i][0], min(g[i][1], EDGE + depth - 0.4f), 0f); p.x = p.home[0]; p.q = p.home[1]; p.yaw = -PI_ / 2 + 0.3f * (i - 1) }
        people[2].board = true
    }

    /** the boat is tied up heading [h]: its frame decides which way x runs (people stay where they stand) */
    fun moored(h: Float) {
        val s = if (cos(h) * -ny + sin(h) * nx >= 0f) 1f else -1f
        // with the bow along (-ny, nx) the quay is to port
        if (s != side) { side = s; for (p in people.take(3)) { p.x = -p.x; p.yaw = wrap(PI_ - p.yaw); p.home[0] = -p.home[0] } }
        // back to where they belong on this side of things
        for ((i, p) in people.take(3).withIndex()) { p.home[0] = HOME[i] }
    }
    fun boat(m: FloatArray?) { haveM = m != null && m[15] != 0f; if (haveM) System.arraycopy(m!!, 0, boatM, 0, 16) }

    // ---- frames
    private val tx get() = -ny * side; private val ty get() = nx * side        // the bow's way along the edge
    fun worldX(x: Float, q: Float) = ex + nx * (EDGE - q) + tx * x
    fun worldY(x: Float, q: Float) = ey + ny * (EDGE - q) + ty * x
    /** a yaw of the site (0 to the bow, + towards the quay) as the world's */
    fun worldYaw(yaw: Float) = atan2(sin(yaw) * -ny + cos(yaw) * ty, sin(yaw) * -nx + cos(yaw) * tx)
    /** site point -> world, riding the boat by [aboard] 0..1 */
    fun world(x: Float, q: Float, z: Float, aboard: Float, out: FloatArray) {
        out[0] = worldX(x, q); out[1] = worldY(x, q); out[2] = z
        if (haveM && aboard > 0f) { val y = q * side; for (i in 0..2) { val b = boatM[i] * x + boatM[4 + i] * y + boatM[8 + i] * z + boatM[12 + i]; out[i] += (b - out[i]) * aboard } }
    }
    /** the fore deck, which rises to the bow (the hull's mesh) */
    private fun fore(x: Float) = (0.905f + 0.115f * (x - 3.1f)).coerceIn(0.905f, 1.10f)
    /** what is underfoot */
    fun ground(x: Float, q: Float): Float {
        // the shelter's sole, a step up on the side deck, the quay
        if (x < -3.4f && q < EDGE) return if (q < 0.70f) SOLE else if (q < 1.05f) SOLE + (0.86f - SOLE) * ((q - 0.70f) / 0.35f) else if (q < 1.40f) 0.86f else 0.86f + (quayZ - 0.86f) * ((q - 1.40f) / (EDGE - 1.40f))
        if (x > CargoHold.FORE + 0.1f) return if (q > EDGE) quayZ else if (q > 1.2f) fore(x) + (quayZ - fore(x)) * ((q - 1.2f) / (EDGE - 1.2f)) else fore(x)
        if (q >= PLANK_OUT || q > EDGE && abs(x - CargoHold.GATE) > 0.45f) return quayZ
        val gx = abs(x - CargoHold.GATE)
        if (q >= PLANK_IN && gx < 0.45f) return BOX + 0.04f + (quayZ + 0.05f - BOX - 0.04f) * ((q - PLANK_IN) / (PLANK_OUT - PLANK_IN))
        // the box step: up on it from the lane, and down again a pace either side of it
        val up = min((q - 0.02f) / 0.2f, (0.62f - gx) / 0.25f).coerceIn(0f, 1f)
        if (q < 0.72f && up > 0f) return CargoHold.FLOOR + (BOX - CargoHold.FLOOR) * up
        return CargoHold.FLOOR
    }
    /** what a foot finds there: the same places with real steps instead of the way the hips go over them */
    private fun footing(x: Float, q: Float): Float {
        if (x < -3.4f && q < EDGE) return if (q < 0.86f) SOLE else if (q < 1.44f) 0.86f else quayZ
        if (x > CargoHold.FORE + 0.02f) return if (q > EDGE - 0.10f) quayZ else fore(x)
        val gx = abs(x - CargoHold.GATE)
        if (q >= PLANK_OUT || q > EDGE && gx > 0.45f) return quayZ
        if (q >= PLANK_IN && gx < 0.45f) return BOX + 0.04f + (quayZ + 0.05f - BOX - 0.04f) * ((q - PLANK_IN) / (PLANK_OUT - PLANK_IN))
        return if (q > 0.06f && q < 0.76f && gx < 0.42f) BOX else CargoHold.FLOOR
    }
    private val fw = FloatArray(3)
    private val underfoot: (Float, Float) -> Float = { px, py -> val x = (px - ex) * tx + (py - ey) * ty; val q = EDGE - ((px - ex) * nx + (py - ey) * ny); world(x, q, footing(x, q), if (q < PLANK_OUT - 0.2f && (x < CargoHold.FORE + 0.1f || q < EDGE)) 1f else 0f, fw); fw[2] }
    /** the gangplank's ends, world: the quay's, the boat's */
    fun plank(a: FloatArray, b: FloatArray) { world(CargoHold.GATE, PLANK_OUT, quayZ + 0.02f, 0f, a); world(CargoHold.GATE, PLANK_IN, BOX + 0.02f, 1f, b) }

    // ---- the two jobs
    fun load(h: CargoHold, speed: Float) { begin(h, true, speed); for (p in h.pieces) { where[p] = 0; p.aboard = false }; stack(h.pieces); queue(h.pieces, true); h.weigh() }
    fun unload(h: CargoHold, speed: Float) { begin(h, false, speed); for (p in h.pieces) where[p] = 1; stack(h.pieces); queue(h.pieces.sortedByDescending { it.z }, false) }
    private fun begin(h: CargoHold, l: Boolean, speed: Float) { hold = h; loading = l; working = true; craneSpeed = speed; done = 0; total = h.pieces.size; where.clear(); quay.clear(); lock = null; cs = 0; cp = null; signT = -1f; for (p in people) { p.plan.clear(); p.carry = null; p.t = 0f } }
    private fun queue(l: List<CargoHold.Piece>, crane: Boolean) {
        handJobs.clear(); craneJobs.clear()
        for (p in l) (if (p.kind.crane) craneJobs else handJobs).add(p)
    }
    /** the goods' places on the quay: crane goods in rows along the edge where the crane reaches, the rest in stacks by the gangplank */
    private fun stack(l: List<CargoHold.Piece>) {
        var x = 3.5f; var q = EDGE + 0.40f; var deep = 0f
        for (p in l.filter { it.kind.crane }) {
            if (x - p.kind.l < -1.35f) { x = 3.5f; q += deep + 0.25f; deep = 0f }
            quay[p] = floatArrayOf(x - p.hl, min(q + p.hw, EDGE + max(depth, 1.6f) - p.hw), quayZ, if (side > 0f) 0f else PI_); x -= p.kind.l + 0.20f; deep = max(deep, p.kind.w)
        }
        var i = 0; val at = EDGE + min(depth - 0.35f, 2.55f)
        for ((k, n) in l.filter { !it.kind.crane }.groupBy { it.kind }) for (c in n.chunked(if (loading) k.stack else min(3, k.stack))) {
            val w = 0.86f; val col = i++; val cx = -3.15f - w * (col % 3); val cq = at - 1.05f * (col / 3)
            for ((j, p) in c.withIndex()) quay[p] = floatArrayOf(cx, max(cq, EDGE + 0.55f), quayZ + (if (loading) j else j) * k.h, 0f)
        }
        // taken from the top, so the order they go in follows the stacks
        if (loading) for ((_, n) in l.filter { !it.kind.crane }.groupBy { it.kind }) { val spots = n.map { quay.getValue(it) }; val by = spots.groupBy { it[0] to it[1] }.values.flatMap { c -> c.sortedByDescending { it[2] } }; for ((p, s) in n.zip(by)) quay[p] = s }
    }

    // ---- a step of the work
    fun step(dt: Float) {
        sounds.clear()
        val h = hold
        if (working && h != null) {
            // loading: the crane first, then the arms; unloading the other way round (nobody under the load)
            val craneTurn = if (loading) true else handJobs.isEmpty() && people.all { it.carry == null && it.plan.isEmpty() }
            crane(dt, h, craneTurn)
            val arms = !loading || craneJobs.isEmpty() && cs == 0
            for (i in people.indices) if (people[i].plan.isEmpty() && people[i].carry == null) give(people[i], arms)
            if (done == total && crane.folded && !meAway && people.take(3).all { it.plan.isEmpty() && it.carry == null && it.aboard < 0.01f }) working = false
        } else { crane.foldUp(); crane.step(dt, craneSpeed); if (signT >= 0f) signT += dt }
        for (p in people) walk(p, dt); room(dt); for (p in people) pose(p, dt)
    }
    /** nobody stands in somebody else: whoever isn't busy with a piece gives way */
    private fun room(dt: Float) { for (i in 0..3) for (k in i + 1..3) { val a = people[i]; val b = people[k]; val dx = b.x - a.x; val dq = b.q - a.q; val d = hypot(dx, dq); if (d >= 0.72f || abs(ground(a.x, a.q) - ground(b.x, b.q)) > 0.5f) continue
        val sa = if (still(a)) 0f else 1f; val sb = if (still(b)) 0f else 1f; if (sa + sb == 0f) continue; val m = min(0.72f - d, 0.9f * dt) / (sa + sb); val ux = if (d > 0.02f) dx / d else 1f; val uq = if (d > 0.02f) dq / d else 0f; a.x -= ux * m * sa; a.q -= uq * m * sa; b.x += ux * m * sb; b.q += uq * m * sb } }
    private fun still(p: Person) = p.levers || p.plan.firstOrNull()?.kind.let { it == K.TAKE || it == K.PUT } || lock === p
    fun sign() { if (signT < 0f) signT = 0f }
    private val operator get() = me
    private val needCrane get() = craneJobs.isNotEmpty() || cs != 0 || !crane.folded

    private fun give(p: Person, arms: Boolean) {
        if (p === me) {
            val wanted = needCrane && (loading || handJobs.isEmpty())
            if (wanted && !p.levers) { route(p, 3.50f, if (side > 0f) -0.84f else 0.84f); p.plan.add(Step(K.LEVERS)) }
            else if (!wanted && (p.levers || meAway)) { p.levers = false; if (hypot(p.x - HELM_X, p.q) > 0.06f) route(p, HELM_X, 0f) }
            return
        }
        if (p.levers) { p.levers = false }
        // the customer (the boss) watches from the quay; the other two carry
        val carrier = if (drop) p.role != 2 else p.role != 2
        if (carrier && arms && handJobs.isNotEmpty()) {
            val j = handJobs.removeFirst(); val s = quay.getValue(j)
            if (loading) { route(p, s[0], s[1] - p.reach(j)); p.plan.add(Step(K.TAKE, piece = j)); slot(p, j, K.PUT) } else { slot(p, j, K.TAKE); route(p, s[0], s[1] - p.reach(j)); p.plan.add(Step(K.PUT, piece = j)) }
            return
        }
        // one of them steadies what the crane brings, on the quay's side
        if (p.role == 0 && cp != null && (loading && cs in 1..4 || !loading && cs >= 5)) { val s = quay.getValue(cp!!); val x = s[0] - cp!!.hl - 0.45f; if (hypot(p.x - x, p.q - s[1]) > 0.35f) { route(p, x, s[1]); return }; p.steady = if (cs in 2..3 || cs in 6..7) cp else null; if (p.steady != null) p.yaw += wrap(0f - p.yaw) * 0.2f; return }
        p.steady = null
        if (hypot(p.x - p.home[0], p.q - p.home[1]) > 0.3f) route(p, p.home[0], p.home[1])
    }
    private fun Person.reach(j: CargoHold.Piece) = j.hw + (if (j.hw > 0.35f) 0.26f else 0.34f)
    private fun inside(x: Float, q: Float) = q < 0.1f || x > CargoHold.FORE && q < 1.2f
    /** walk to (x, q), over the plank when the way leads aboard or ashore */
    private fun route(p: Person, x: Float, q: Float) {
        val last = p.plan.lastOrNull { it.kind == K.GO }; val fx = last?.x ?: p.x; val fq = last?.q ?: p.q
        val bow = { a: Float, b: Float -> a > CargoHold.FORE + 0.1f && b < EDGE }
        if (helm(fx, fq) && fq < 0.6f && !helm(x, q)) { p.plan.add(Step(K.GO, DOOR_X + 0.1f, 0.42f)); p.plan.add(Step(K.GO, DOOR_X, EDGE + 0.42f)); route(p, x, q); return }
        if (helm(x, q) && !helm(fx, fq)) { route(p, DOOR_X, EDGE + 0.42f); p.plan.add(Step(K.GO, DOOR_X, 0.60f)); p.plan.add(Step(K.GO, DOOR_X + 0.1f, 0.42f)); p.plan.add(Step(K.GO, x, q)); return }
        when {
            bow(x, q) && !bow(fx, fq) -> { ashore(p, fx, fq); p.plan.add(Step(K.GO, x, EDGE + 0.45f)); if (q < 0f) { p.plan.add(Step(K.GO, 3.46f, 0.62f)); p.plan.add(Step(K.GO, 3.46f, -0.62f)) }; p.plan.add(Step(K.GO, x, q)) }
            bow(fx, fq) && !bow(x, q) -> { if (fq < 0f) { p.plan.add(Step(K.GO, 3.46f, -0.62f)); p.plan.add(Step(K.GO, 3.46f, 0.62f)) }; p.plan.add(Step(K.GO, fx, EDGE + 0.45f)); route(p, x, q) }
            q < EDGE && fq > EDGE -> { p.plan.add(Step(K.GO, CargoHold.GATE - 0.75f, PLANK_OUT + 0.55f)); p.plan.add(Step(K.LOCK, 1f)); p.plan.add(Step(K.GO, CargoHold.GATE, PLANK_OUT + 0.35f)); p.plan.add(Step(K.GO, CargoHold.GATE, -0.10f)); p.plan.add(Step(K.GO, x, q)); p.plan.add(Step(K.FREE)) }
            q > EDGE && fq < EDGE -> { ashore(p, fx, fq); p.plan.add(Step(K.GO, x, q)) }
            else -> p.plan.add(Step(K.GO, x, q))
        }
    }
    private fun helm(x: Float, q: Float) = x < -3.4f && q < EDGE
    private fun ashore(p: Person, fx: Float, fq: Float) {
        if (fq > EDGE) return
        p.plan.add(Step(K.LOCK)); p.plan.add(Step(K.GO, CargoHold.GATE, -0.10f)); p.plan.add(Step(K.GO, CargoHold.GATE, PLANK_OUT + 0.45f)); p.plan.add(Step(K.GO, CargoHold.GATE + 0.45f, PLANK_OUT + 1.10f)); p.plan.add(Step(K.FREE))
    }
    /** to a piece's place in the hold and set it down there, or take it up */
    private fun slot(p: Person, j: CargoHold.Piece, what: Int) {
        val y = (if (what == K.PUT) j.slot[1] else j.y) * side; val x = if (what == K.PUT) j.slot[0] else j.x; val s = if (y >= 0f) 1f else -1f
        route(p, x, y - s * p.reach(j)); p.plan.add(Step(what, piece = j))
    }

    private val w3 = FloatArray(3)
    private fun walk(p: Person, dt: Float) {
        val s = p.plan.firstOrNull(); var v = 0f
        if (s != null) when (s.kind) {
            K.GO -> {
                val dx = s.x - p.x; val dq = s.q - p.q; val d = hypot(dx, dq)
                if (d < 0.03f) { p.plan.removeFirst(); p.t = 0f } else {
                    val yaw = atan2(dq, dx); val off = abs(wrap(yaw - p.yaw)); p.yaw = wrap(p.yaw + wrap(yaw - p.yaw).coerceIn(-3.4f * dt, 3.4f * dt))
                    val next = p.plan.getOrNull(1); val on = next?.kind == K.GO
                    val top = if (p.carry != null) 1.15f else 1.45f; v = top * (if (off > 1.2f) 0.15f else if (off > 0.5f) 0.5f else 1f) * (if (on) 1f else (0.25f + d / 0.5f).coerceAtMost(1f))
                    // the two carriers don't walk through each other: the second lets the first go by
                    if (p.role == 1 && lock !== p) { val o = people[0]; val ox = o.x - p.x; val oq = o.q - p.q; if (o.plan.isNotEmpty() && hypot(ox, oq) < 0.85f && ox * dx + oq * dq > 0f) v *= 0.05f }
                    // (somebody is busy where he is going: he stops a step short until they are done)
                    if (d < 1.15f && next != null && (next.kind == K.TAKE || next.kind == K.PUT) && people.any { it !== p && it.t > 0f && hypot(it.x - s.x, it.q - s.q) < 0.78f }) { v = 0f; p.speed *= max(0f, 1f - 7f * dt) }
                    // up and down steps nobody walks at a street's pace
                    val ux = dx / max(d, 1e-3f); val uq = dq / max(d, 1e-3f); v /= 1f + 2.6f * abs(footing(p.x + ux * 0.35f, p.q + uq * 0.35f) - footing(p.x - ux * 0.15f, p.q - uq * 0.15f))
                    p.speed += (v - p.speed) * min(1f, dt * 6f); val m = min(d, p.speed * dt); p.x += dx / d * m; p.q += dq / d * m
                }
            }
            // the plank takes one at a time, and there is room for one with a load below: he waits for the other to come up
            K.LOCK -> if ((lock == null || lock === p) && (s.x == 0f || people.none { it !== p && it.role < 2 && it.aboard > 0.3f && it.x < CargoHold.FORE })) { lock = p; p.plan.removeFirst() }
            K.FREE -> { if (lock === p) lock = null; p.plan.removeFirst() }
            K.LEVERS -> { turn(p, if (side > 0f) PI_ / 2 else -PI_ / 2, dt); p.levers = true; p.plan.removeFirst() }
            // (the place is taken: he waits until the other is done there)
            K.TAKE, K.PUT -> if (p.t > 0f || people.none { it !== p && it.t > 0f && hypot(it.x - p.x, it.q - p.q) < 0.75f }) { if (s.kind == K.TAKE) take(p, s.piece!!, dt) else put(p, s.piece!!, dt) }
        }
        if (v == 0f) p.speed *= max(0f, 1f - 8f * dt)
        if (s == null) { val face = when { p.levers -> if (side > 0f) PI_ / 2 else -PI_ / 2; p.steady != null || p === me -> 0f; else -> -PI_ / 2 + 0.25f * (p.role - 1) }; turn(p, face, dt) }
        val on = if (p.q < PLANK_OUT - 0.2f && (p.x < CargoHold.FORE + 0.1f || p.q < EDGE)) 1f else 0f; p.aboard += (on - p.aboard).coerceIn(-3f * dt, 3f * dt)
    }
    private fun turn(p: Person, yaw: Float, dt: Float): Boolean { val d = wrap(yaw - p.yaw); p.yaw = wrap(p.yaw + d.coerceIn(-3f * dt, 3f * dt)); return abs(d) < 0.08f }
    private val TAKE_S = 1.05f; private val PUT_S = 0.95f
    private fun take(p: Person, j: CargoHold.Piece, dt: Float) {
        if (p.t == 0f) { spot(j, p.from); if (!turn(p, atan2(p.from[1] - p.q, p.from[0] - p.x), dt)) return }
        p.t += dt; val u = p.t / TAKE_S; p.carry = j; p.grab = sm((u - 0.42f) / 0.58f)
        p.bend = low(p.from[2] - ground(p.x, p.q)) * (if (u < 0.42f) sm(u / 0.42f) else 1f - p.grab)
        if (u > 0.42f && where[j] != 2) { where[j] = 2; j.aboard = false; if (!loading) { hold?.weigh() } }
        if (u >= 1f) { p.t = 0f; p.grab = 1f; p.bend = 0f; p.plan.removeFirst() }
    }
    private fun put(p: Person, j: CargoHold.Piece, dt: Float) {
        if (p.t == 0f) { goalOf(j, p.from); if (!turn(p, atan2(p.from[1] - p.q, p.from[0] - p.x), dt)) return }
        p.t += dt; val u = p.t / PUT_S; p.grab = 1f - sm(u / 0.6f); p.bend = low(p.from[2] - ground(p.x, p.q)) * (if (u < 0.6f) 1f - p.grab else 1f - sm((u - 0.6f) / 0.4f))
        if (u > 0.6f && where[j] == 2) { land(j); p.carry = null }
        if (u >= 1f) { p.t = 0f; p.bend = 0f; p.plan.removeFirst() }
    }
    /** how far down one bends for something [z] over the feet */
    private fun low(z: Float) = (1f - z / 0.85f).coerceIn(0f, 1f) * 0.95f
    private fun sm(u: Float): Float { val x = u.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }
    private fun land(j: CargoHold.Piece) {
        done++; sounds.add(0)
        if (loading) { where[j] = 1; j.x = j.slot[0]; j.y = j.slot[1]; j.z = j.slot[2]; j.yaw = j.slot[3]; j.tiltX = 0f; j.tiltY = 0f; j.aboard = true } else { where[j] = 0; j.aboard = false }
        hold?.weigh()
    }
    /** where a piece lies / has to go, site frame: x, q, foot's z, yaw */
    private fun spot(j: CargoHold.Piece, out: FloatArray) { if (where[j] == 1) { out[0] = j.x; out[1] = j.y * side; out[2] = j.z; out[3] = j.yaw * side } else quay.getValue(j).copyInto(out) }
    private fun goalOf(j: CargoHold.Piece, out: FloatArray) { if (loading) { out[0] = j.slot[0]; out[1] = j.slot[1] * side; out[2] = j.slot[2]; out[3] = j.slot[3] * side } else quay.getValue(j).copyInto(out) }

    // ---- the crane's round: 1 over it, 2 the rope down, 3 the slings on, 4 up and across, 5 over its place, 6 down, 7 the slings off, 8 the hook up
    private val a4 = FloatArray(4); private val b4 = FloatArray(4)
    fun sling(j: CargoHold.Piece) = 0.40f + 0.32f * max(j.kind.l, j.kind.w)
    /** the hook block's origin over the sling's ring */
    private val HOOK = 0.31f
    private fun crane(dt: Float, h: CargoHold, mine: Boolean) {
        crane.step(dt, craneSpeed); ct += dt
        val op = operator
        if (cs == 0) {
            if (mine && craneJobs.isNotEmpty() && op.levers) { cp = craneJobs.removeFirst(); cs = 1; ct = 0f } else if (craneJobs.isEmpty()) crane.foldUp()
            return
        }
        val j = cp ?: return; spot(j, a4); goalOf(j, b4); val s = sling(j)
        // the sheave high enough to carry this piece over the ones already there, and over the bulwark
        val over = max(1.25f, h.top) + 0.35f; val high = max(over + j.kind.h + s + HOOK + 0.35f, 3.2f)
        val hookHigh = over + j.kind.h + s + HOOK
        fun hookOn(z: Float) = crane.hookAt(z + j.kind.h + s + HOOK)
        markZ = if (cs <= 2) a4[2] + j.kind.h else b4[2]
        when (cs) {
            1 -> if (!steer(a4[0], a4[1] * side, max(high, a4[2] + j.kind.h + s + HOOK + 0.35f), dt)) crane.hookAt(max(hookHigh, a4[2] + j.kind.h + s + HOOK + 0.25f)) else { crane.aim(a4[0], a4[1] * side, max(high, a4[2] + j.kind.h + s + HOOK + 0.35f)); crane.hookAt(max(hookHigh, a4[2] + j.kind.h + s + HOOK + 0.25f)); if (crane.there && crane.hung) next(2) }
            2 -> { if (manual && inRope > -0.2f) { crane.hold(); return hang(j, b4, s, dt) }; hookOn(a4[2]); if (crane.hung && ct > 0.2f) next(3) }
            3 -> if (ct > 0.9f / craneSpeed) { sounds.add(1); hung[0] = a4[0]; hung[1] = a4[1] * side; hung[2] = a4[2]; hung[3] = a4[3] * side; where[j] = 3; j.aboard = false; h.weigh(); next(4) }
            4 -> { if (manual && inRope < 0.2f) { crane.hold(); return hang(j, b4, s, dt) }; hookOn(over); if (crane.hung && ct > 0.2f) next(5) }
            5 -> if (!steer(b4[0], b4[1] * side, high, dt)) hookOn(over) else { crane.aim(b4[0], b4[1] * side, high); hookOn(over); if (crane.there && ct > 0.3f) next(6) }
            6 -> { if (manual && inRope > -0.2f) { crane.hold(); return hang(j, b4, s, dt) }; hookOn(b4[2]); if (crane.hung && ct > 0.3f) { land(j); next(7) } }
            7 -> if (ct > 0.7f / craneSpeed) next(8)
            8 -> { crane.hookAt(hookHigh); if (crane.hung) { cp = null; next(0) } }
        }
        hang(j, b4, s, dt)
    }
    private fun hang(j: CargoHold.Piece, b4: FloatArray, s: Float, dt: Float) {
        if (where[j] == 3) {
            // it hangs under the hook; near its place hands and ropes take the swing out of it
            val calm = if (cs == 6) (ct * craneSpeed / 0.8f).coerceIn(0f, 1f) else 0f
            hung[0] = crane.tip[0] + crane.swingX * (1f - calm); hung[1] = crane.tip[1] + crane.swingY * (1f - calm); hung[2] = crane.tip[2] - crane.wire - HOOK - s - j.kind.h
            val yaw = b4[3] * side; hung[3] += wrap(yaw - hung[3]) * min(1f, dt * 2f * craneSpeed)
        }
    }
    /** the player brings the hook over (x, y), boat frame, with the two levers; true: near enough, the arm settles there by itself */
    private fun steer(x: Float, y: Float, z: Float, dt: Float): Boolean {
        aimAt[0] = x; aimAt[1] = y; aimAt[2] = z; aimOff = hypot(crane.tip[0] - x, crane.tip[1] - y)
        if (!manual || over1) return true
        val dx = crane.tip[0] - CargoCrane.X; if (!opened) { mr = max(2.2f, hypot(dx, crane.tip[1])); ma = if (crane.jib < -2.6f) (if (y >= 0f) 0.9f else -0.9f) else atan2(crane.tip[1], dx); opened = true }
        ma = wrap(ma + inSlew * 0.62f * craneSpeed * dt); mr = (mr + inReach * 1.15f * craneSpeed * dt).coerceIn(1.0f, 6.4f)
        crane.aim(CargoCrane.X + cos(ma) * mr, sin(ma) * mr, z)
        if (aimOff < 0.38f && crane.jib > -2.6f) { over1 = true; return true }
        return false
    }
    private var opened = false
    private fun next(s: Int) { cs = s; ct = 0f; over1 = false; opened = false }
    /** the slings are on this piece (null none); their ring is under the hook, their feet at its top corners */
    val slung: CargoHold.Piece? get() = if (cs in 3..7) cp else null

    // ---- how they stand and what they hold
    private var hl = 0; private var hr = 3; private val hx = floatArrayOf(LEVER_X[0], LEVER_X[3])
    private val g3 = FloatArray(3)
    private fun grip(old: Grip?, x: Float, q: Float, z: Float, ab: Float, axX: Float, axQ: Float, axZ: Float, bX: Float, bQ: Float, bZ: Float, r: Float, k: Grip.Kind): Grip {
        world(x, q, z, ab, g3); val g = if (old != null && old.kind == k && old.radius == r) old else Grip(FloatArray(3), FloatArray(3), FloatArray(3), r, k)
        g3.copyInto(g.p); dir(axX, axQ, axZ, g.axis); dir(bX, bQ, bZ, g.back); return g
    }
    private fun dir(x: Float, q: Float, z: Float, o: FloatArray) { val l = sqrt(x * x + q * q + z * z).coerceAtLeast(1e-5f); o[0] = (tx * x - nx * q) / l; o[1] = (ty * x - ny * q) / l; o[2] = z / l }
    private fun pose(p: Person, dt: Float) {
        val a = p.act; val z = ground(p.x, p.q); world(p.x, p.q, z, p.aboard, w3); a.ground = underfoot; a.x = w3[0]; a.y = w3[1]; a.z = w3[2]; a.yaw = worldYaw(p.yaw); a.body = Act.Body.STAND
        a.stance = if (p.carry != null) 0.34f else 0.27f; a.stride = if (p.carry != null && p.speed < 0.1f) 0.12f else 0f; a.twist = 0f; a.side = 0f; a.lookYaw = 0f; a.lookPitch = 0f; a.reach = 0.3f; a.lean = 0f; a.bend = p.bend
        // forward and to the left, in the site's axes (left is mirrored with the boat)
        val fx = cos(p.yaw); val fq = sin(p.yaw); val lx = -fq * side; val lq = fx * side
        val j = p.carry; val st = p.steady
        when {
            j != null -> {
                carried(p, j, c4); val hz = c4[2] + min(0.07f, j.kind.h * 0.3f); val half = j.hl - 0.01f; val lean = if (p.grab > 0.9f) -0.05f else 0f; a.lean = lean; a.lookPitch = 0.35f * (1f - p.grab)
                // never further than the arms go: a little deeper at the knees while it is still down there
                fun far(b: Float): Float { val e = hypot(hypot(c4[0] - p.x, c4[1] - p.q) - 0.42f * b, half); return hypot(e, hz - z - 1.42f + 0.75f * b) }
                while (far(a.bend) > 0.93f && a.bend < 0.95f) a.bend += 0.01f
                // fingers under its two ends
                // (which end is the left hand's is settled by how it lies once it is in the arms: it never changes hands on the way)
                val cc = cos(c4[3]); val ss = sin(c4[3]); val hy = p.yaw + PI_ / 2; val whole = c4[3] + if (p.grab >= 0.999f) 0f else turnOf(p) * (1f - p.grab); val s = (if (cos(whole - hy) >= 0f) 1f else -1f) * (if (cos(hy) * lx + sin(hy) * lq >= 0f) 1f else -1f)
                // the hand goes on in the forearm's line: down beside a piece on the floor, forward beside one in the arms; the thumb's side away from it
                val th = ((1.05f - (hz - z)) / 0.75f).coerceIn(0f, 1f) * 1.35f; val af = sin(th); val az = cos(th)
                if (p.t > TAKE_S * 0.30f || p.t == 0f || p.grab > 0f) {
                    a.left = grip(a.left, c4[0] + cc * half * s, c4[1] + ss * half * s, hz, p.aboard, fx * af, fq * af, az, cc * s, ss * s, -0.12f, 0.02f, Grip.Kind.HOOK)
                    a.right = grip(a.right, c4[0] - cc * half * s, c4[1] - ss * half * s, hz, p.aboard, fx * af, fq * af, az, -cc * s, -ss * s, -0.12f, 0.02f, Grip.Kind.HOOK)
                }
            }
            p.levers -> {
                // the left hand on the slew or the boom lever, the right on the beams' or the rope's: whichever is moving
                val lv = crane.levers; a.lookYaw = wrap(crane.slew * side - p.yaw).coerceIn(-1.1f, 1.1f) * side; a.lookPitch = 0.1f; a.bend = 0.06f
                // facing port the bow is on the right: the pair nearer the stern is the left hand's
                val left = if (abs(lv[1]) > abs(lv[0]) + 0.05f) 1 else if (abs(lv[0]) > abs(lv[1]) + 0.05f) 0 else hl; hl = left
                val right = if (abs(lv[2]) > abs(lv[3]) + 0.05f) 2 else if (abs(lv[3]) > abs(lv[2]) + 0.05f) 3 else hr; hr = right
                hx[0] += (LEVER_X[left] - hx[0]) * min(1f, dt * 8f); hx[1] += (LEVER_X[right] - hx[1]) * min(1f, dt * 8f)
                val al = lv[left] * TILT; val ar = lv[right] * TILT
                a.left = grip(a.left, hx[0], (LEVER_Y - 0.125f * sin(al)) * side, LEVER_Z + 0.125f * cos(al), 1f, 0f, -0.35f * side, 0.94f, lx, lq, 0.45f, 0.012f, Grip.Kind.PINCH)
                a.right = grip(a.right, hx[1], (LEVER_Y - 0.125f * sin(ar)) * side, LEVER_Z + 0.125f * cos(ar), 1f, 0f, -0.35f * side, 0.94f, -lx, -lq, 0.45f, 0.012f, Grip.Kind.PINCH)
                // he turns to them first, then reaches
                if (abs(wrap((if (side > 0f) PI_ / 2 else -PI_ / 2) - p.yaw)) > 0.45f) { a.left = null; a.right = null }
            }
            st != null && (p.steadying || p.stoop >= stoopFor(st) - 0.25f) && (where[st] == 3 && hung[2] < quayZ + 0.9f || where[st] == 0) -> {
                p.steadying = true; val s = quay.getValue(st); val zz = (if (where[st] == 3) hung[2] else s[2]) + min(1.05f, st.kind.h * 0.8f); val x = s[0] - st.hl - 0.015f; a.reach = 0.45f; p.stoop += ((1.0f - (zz - z)) / 0.75f).coerceIn(0f, 0.95f).let { it - p.stoop } * min(1f, dt * 5f); a.bend = p.stoop
                a.left = grip(a.left, x, s[1] + 0.17f * side, zz, 0f, 0f, 0f, 1f, -1f, 0f, 0f, 0.02f, Grip.Kind.FLAT); a.right = grip(a.right, x, s[1] - 0.17f * side, zz, 0f, 0f, 0f, 1f, -1f, 0f, 0f, 0.02f, Grip.Kind.FLAT)
            }
            p.board -> {
                // the sheet in the crook of the left arm; the pen when it is time to sign
                val bx = p.x + fx * 0.30f + lx * 0.10f; val bq = p.q + fq * 0.30f + lq * 0.10f; val bz = z + 1.12f
                a.left = grip(a.left, bx + lx * 0.09f, bq + lq * 0.09f, bz - 0.02f, 0f, fx, fq, 0.35f, lx, lq, -0.9f, 0.012f, Grip.Kind.HOOK)
                val w = if (signT in 0f..SIGN_S) sm(signT / 0.5f) * (1f - sm((signT - SIGN_S + 0.5f) / 0.5f)) else 0f; p.writing = w
                if (w > 0.02f) { val t = signT; val along = -0.05f + 0.10f * ((t * 0.45f) % 1f); a.right = grip(a.right, bx - lx * along - fx * 0.05f, bq - lq * along - fq * 0.05f, bz + 0.055f + 0.008f * abs(sin(t * 13f)), 0f, -fx * 0.4f, -fq * 0.4f, 0.8f, -fx * 0.5f - lx * 0.3f, -fq * 0.5f - lq * 0.3f, 0.7f, 0.006f, Grip.Kind.PINCH); a.lookPitch = 0.55f } else { a.right = null; if (signT > SIGN_S || !working) a.lookPitch = 0.1f else a.lookPitch = 0.25f }
            }
            else -> { a.left = null; a.right = null; p.steadying = false; val g = if (st != null) stoopFor(st) else 0f; p.stoop += (g - p.stoop) * min(1f, dt * 5f); if (p.stoop > 0.02f) a.bend = p.stoop }
        }
    }
    val SIGN_S = 3.2f
    val signed get() = signT > SIGN_S
    private val c4 = FloatArray(4)
    /** how far down the hands go for a load standing on the quay */
    private fun stoopFor(j: CargoHold.Piece) = ((1.0f - min(1.05f, j.kind.h * 0.8f)) / 0.75f).coerceIn(0f, 0.95f)
    /** a carried piece between where it lay and the arms: x, q, foot's z, yaw */
    private fun turnOf(p: Person): Float { var dy = wrap(p.yaw + PI_ / 2 - p.from[3]); if (dy > PI_ / 2) dy -= PI_ else if (dy < -PI_ / 2) dy += PI_; return dy }
    private fun carried(p: Person, j: CargoHold.Piece, out: FloatArray) {
        val d = 0.31f + j.hw; val hx = p.x + cos(p.yaw) * d; val hq = p.q + sin(p.yaw) * d; val hz = ground(p.x, p.q) + (if (j.kind.h > 0.7f) 0.55f else 0.86f); val hy = p.yaw + PI_ / 2; val g = p.grab
        // lifted first, then drawn in
        val gi = g * g; out[0] = p.from[0] + (hx - p.from[0]) * gi; out[1] = p.from[1] + (hq - p.from[1]) * gi; out[2] = p.from[2] + (hz - p.from[2]) * g
        out[3] = p.from[3] + turnOf(p) * g
        if (g >= 0.999f) out[3] = hy
    }
    private val m1 = FloatArray(16)
    /** where a piece is drawn, world, column-major */
    fun matrix(j: CargoHold.Piece, out: FloatArray) {
        when (where[j] ?: 1) {
            0 -> { val s = quay.getValue(j); upright(s[0], s[1], s[2], s[3], 0f, out) }
            2 -> { val p = people.first { it.carry === j }; carried(p, j, c4); upright(c4[0], c4[1], c4[2], c4[3], p.aboard, out) }
            3 -> { CargoHold.matrix(hung[0], hung[1], hung[2], hung[3], 0f, 0f, 0f, 0f, m1); aboard(m1, out) }
            else -> { hold!!.matrix(j, m1); aboard(m1, out) }
        }
    }
    /** a boat-frame matrix into the world */
    fun aboard(m: FloatArray, out: FloatArray) { if (haveM) Mat4.mul(boatM, m, out) else { rest(r16); Mat4.mul(r16, m, out) } }
    private val r16 = FloatArray(16)
    private fun rest(o: FloatArray) { o.fill(0f); o[0] = tx; o[1] = ty; o[4] = -ty; o[5] = tx; o[10] = 1f; o[12] = worldX(0f, 0f); o[13] = worldY(0f, 0f); o[15] = 1f }
    private fun upright(x: Float, q: Float, z: Float, yaw: Float, ab: Float, o: FloatArray) { world(x, q, z, ab, w3); val y = worldYaw(yaw); val c = cos(y); val s = sin(y); o.fill(0f); o[0] = c; o[1] = s; o[4] = -s; o[5] = c; o[10] = 1f; o[12] = w3[0]; o[13] = w3[1]; o[14] = w3[2]; o[15] = 1f }
}
