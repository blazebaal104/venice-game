// Selling the catch at the Pescheria di Rialto: where its landing stage and the fishmonger's stall are, the mooring (the
// rule of every job, core/Mooring), and the visit from the lines on the bollards to casting off. You carry the crate
// ashore, the fishmonger weighs the fish, the receipt fills line by line, you are paid. Everybody's body, the crate, the
// fish and the camera are here as one pure function of the time (as core/FishStage does on the water), in the market's
// own frame: x along the canal's edge, y inland, z up, the origin at the landmark's (tools/blender/rialto/market.py).
package com.blazebaal.venice.core

import kotlin.math.*

object Pescheria {
    /** the landmark's place in the world (assets/landmarks/landmarks.txt; the renderer says so if the map editor moved it) */
    @Volatile var x = -349.15f; private set
    @Volatile var y = 644.96f; private set
    @Volatile var rot = Math.toRadians(140.3).toFloat(); private set
    fun put(px: Float, py: Float, r: Float) { x = px; y = py; rot = r }
    /** the landing stage: from..to along the edge, its outer side, its deck */
    const val X0 = 4f; const val X1 = 14f; const val EDGE = -3.92f; const val DECK = 0.85f; const val STEPS = 9f; const val QUAY = Ground.QUAY
    /** the bench in the arch, what stands on it and round it */
    const val BENCH_X = 8.90f; const val BENCH_Y = 2.90f; const val TOP = QUAY + 0.846f
    const val CRATE_X = 8.42f; const val SCALE_X = 8.95f; const val PAN_Z = TOP + 0.092f; const val SOLD_X = 9.42f
    const val ICE_X = 7.20f; const val BOARD_X = 6.35f; const val BOARD_Y = 0.75f; const val LAMP_Z = QUAY + 2.15f
    fun wx(lx: Float, ly: Float) = x + lx * cos(rot) - ly * sin(rot)
    fun wy(lx: Float, ly: Float) = y + lx * sin(rot) + ly * cos(rot)
    /** the mooring point: the stage's outer edge before its steps, looking out on the canal */
    fun point() = CallPoint(wx(STEPS, EDGE), wy(STEPS, EDGE), sin(rot), -cos(rot), 1, "Pescheria di Rialto", (X1 - X0) / 2)
    /** the fishermen's berth along the stage, and the way in and out before it: no parked boat, taxi or gondola (x, y, radius: core/Moorings.keepClear), no traffic (core/Obstacles.reserved) */
    fun clear() = FloatArray(12).also { k -> for ((i, q) in floatArrayOf(-1f, 6f, 12f, 19f).withIndex()) { k[i * 3] = wx(q, EDGE - 4f); k[i * 3 + 1] = wy(q, EDGE - 4f); k[i * 3 + 2] = 14f } }
    fun berth() = floatArrayOf(wx(STEPS, EDGE - 2.2f), wy(STEPS, EDGE - 2.2f), rot, (X1 - X0) / 2 + 2f, 2.0f)
    /** what marks it: a painted pole at each end of the stage, the board between them */
    const val POLE_A = X0 - 0.55f; const val POLE_B = X1 + 0.55f; const val POLE_Y = EDGE - 0.25f; const val SIGN_X = 12.45f; const val SIGN_Y = -3.35f
    /** the stage as a solid box in the water (core/Obstacles' format) */
    fun box() = floatArrayOf(wx(STEPS, (EDGE - 0.2f) / 2), wy(STEPS, (EDGE - 0.2f) / 2), rot, (X1 - X0) / 2, (-EDGE - 0.2f) / 2)
}

class MarketVisit {
    enum class Phase { /** not here */ OUT, /** the glide in */ MOOR, /** the crate ashore */ UNLOAD, /** on the scale, one after the other */ WEIGH, /** paid: the whole receipt */ PAID, /** the empty crate back aboard, and to the wheel */ BACK, /** casting off */ PUSH }
    enum class Cue { DOCK, BUMP, STEP, CRATE, PAN, TOTAL, DEPART }
    /** one weighing: a fish, or the last small ones of a kind together */
    class Load(val sp: FishData.Species, val n: Int, val kg: Float, val eur: Float, val cm: Float) { val perKg get() = eur / max(0.001f, kg) }

    @Volatile var phase = Phase.OUT; private set
    var t = 0f; private set
    val busy get() = phase != Phase.OUT
    /** up on your feet in the boat (core/FishStage shows it), then ashore (this does) */
    val aboard get() = phase == Phase.UNLOAD && t < ABOARD_S || home
    val ashore get() = phase == Phase.UNLOAD && t >= ABOARD_S || phase == Phase.WEIGH || phase == Phase.PAID || phase == Phase.BACK && t < BACK_A
    /** back aboard with the empty crate: down with it and to the wheel, since [homeT] s */
    val home get() = phase == Phase.BACK && t >= BACK_A; val homeT get() = t - BACK_A
    @Volatile var loads: List<Load> = emptyList(); private set
    /** how many are on the receipt; what the scale shows (kg) */
    @Volatile var done = 0; private set
    @Volatile var shown = 0f; private set
    @Volatile var total = 0f; private set
    private var hurry = false
    /** the scene's own clock; you, the fishmonger and the camera go by it (render/MarketScene, FishingScene) */ val pace = SceneClock(3f)
    /** a tap: it all goes faster until the next moment */
    fun hasten() { hurry = true }

    // ---- the boat
    var bx = 0f; private set; var by = 0f; private set; var bh = 0f; private set
    /** which side of the boat the stage is on: +1 port, -1 starboard */
    var side = 1f; private set
    val lines = FloatArray(6); var linesOn = false; private set; var lineT = 0f; private set
    private var sx = 0f; private var sy = 0f; private var sh = 0f; private var tx = 0f; private var ty = 0f; private var th = 0f; private var nx = 0f; private var ny = 1f
    private var dur = 2f; private var tied = 0f; private val out = FloatArray(3)
    private var hull = FishDeck.side("starter"); private var stand = 0f; private var gate = Pescheria.STEPS
    private var bump = false

    /** what is missing to moor here, "" when nothing is */
    fun missing(x: Float, y: Float, h: Float, v: Float): String { val p = Pescheria.point(); return Mooring.missing(p.x, p.y, p.nx, p.ny, x, y, h, v, FAR) }
    /** ORMEGGIA, with the boat as it is now ([boat]: its id) and the catch weighed out in [loads] */
    fun moor(x: Float, y: Float, h: Float, v: Float, boat: String, loads: List<Load>): Boolean {
        if (busy || loads.isEmpty() || missing(x, y, h, v).isNotEmpty()) return false
        val p = Pescheria.point(); hull = FishDeck.side(boat); stand = FishDeck.of(boat).sx
        val ax = cos(Pescheria.rot); val ay = sin(Pescheria.rot); val f = if (cos(h) * ax + sin(h) * ay >= 0f) 1f else -1f
        side = f; th = atan2(ay * f, ax * f); nx = p.nx; ny = p.ny
        // the place you step ashore from lies before the steps
        val lx = (Pescheria.STEPS - f * stand).coerceIn(Pescheria.X0 + 1.6f, Pescheria.X1 - 1.6f); gate = lx + f * stand
        val ly = Pescheria.EDGE - hull[0] - 0.10f
        tx = Pescheria.wx(lx, ly); ty = Pescheria.wy(lx, ly); sx = x; sy = y; sh = h; bx = x; by = y; bh = h
        dur = Mooring.glideTime(sx, sy, tx, ty, v); bump = Mooring.judge(h, v, nx, ny) == Mooring.Verdict.SLOPPY
        val hx = cos(th); val hy = sin(th); val posts = listOf(5.2f, 12.8f).map { floatArrayOf(Pescheria.wx(it, -3.4f), Pescheria.wy(it, -3.4f)) }
        val ln = Mooring.lines(tx + hx * 2.2f, ty + hy * 2.2f, tx - hx * 2.2f, ty - hy * 2.2f, p.x, p.y, nx, ny, Pescheria.DECK, posts); System.arraycopy(ln, 0, lines, 0, 6)
        linesOn = true; lineT = 0f; this.loads = loads; done = 0; shown = 0f; total = 0f; tied = 0f; go(Phase.MOOR); said = false
        return true
    }
    private var said = false; private var step = 0f; private var sway1 = 0f
    private fun go(p: Phase) { phase = p; t = 0f; hurry = false }
    /** whatever was going on ends: the boat is yours where it lies, nothing sold, nothing lost */
    fun abort() { go(Phase.OUT); linesOn = false; loads = emptyList() }
    /** the receipt read */
    fun leave() { if (phase == Phase.PAID && t > 0.5f) go(Phase.BACK) }

    /** seconds a load takes: calm when they are few */
    private val each get() = (17f / max(1, loads.size)).coerceIn(1.15f, 1.9f)
    /** once a frame. True at the moment you are paid: the caller sells the hold and credits [total] */
    fun update(dt: Float, cue: (Cue) -> Unit): Boolean {
        if (phase == Phase.OUT) return false
        if (!said) { said = true; cue(if (bump) Cue.BUMP else Cue.DOCK) }
        val was = t; t += pace.tick(dt, hurry); var paid = false
        fun at(s: Float) = was < s && t >= s
        when (phase) {
            Phase.MOOR -> {
                Mooring.glide((t / dur).coerceIn(0f, 1f), sx, sy, sh, tx, ty, th, nx, ny, out); bx = out[0]; by = out[1]; bh = out[2]
                lineT = ((t / dur - 0.5f) * 2f).coerceIn(0f, 1f); if (t >= dur) { tied = 0f; go(Phase.UNLOAD) }
            }
            Phase.UNLOAD -> { sway(dt); if (at(2.9f)) cue(Cue.CRATE); if (at(ABOARD_S + 1.0f)) cue(Cue.STEP); if (at(ABOARD_S + DOWN_AT)) cue(Cue.CRATE); if (t >= ABOARD_S + ASHORE_S) go(Phase.WEIGH) }
            Phase.WEIGH -> {
                sway(dt); val e = each; val i = (t / e).toInt(); val u = t / e - i
                if (i < loads.size) {
                    val kg = loads[i].kg; shown = if (u < PUT || u > OFF) 0f else kg * (1f + 0.10f * exp(-(u - PUT) * 16f) * cos((u - PUT) * 60f))
                    if (done == i && u >= READ) { done = i + 1; total += loads[i].eur }
                    if (at((i + PUT) * e)) cue(Cue.PAN)
                } else shown = 0f
                if (t >= loads.size * e + 0.5f) { done = loads.size; total = sum(loads); go(Phase.PAID); cue(Cue.TOTAL); paid = true }
            }
            Phase.PAID -> { sway(dt); shown = 0f }
            Phase.BACK -> { sway(dt); if (at(0.75f)) cue(Cue.CRATE); if (at(BACK_A - 0.5f)) cue(Cue.STEP); if (at(BACK_A + 1.0f)) cue(Cue.CRATE); if (t >= BACK_S) { linesOn = false; lineT = 0f; cue(Cue.DEPART); go(Phase.PUSH) } }
            Phase.PUSH -> { val k = (t / Mooring.PUSH_S).coerceIn(0f, 1f); val o = Mooring.pushOff(k); bx = tx + nx * o[0]; by = ty + ny * o[0]; bh = th - side * o[1]; if (k >= 1f) abort() }
            Phase.OUT -> {}
        }
        return paid
    }
    private fun sway(dt: Float) { tied += dt; val b = 0.035f * (0.5f + 0.5f * sin(tied * 1.3f)) + 0.012f * sin(tied * 2.9f); bx = tx + nx * b; by = ty + ny * b; bh = th + 0.006f * sin(tied * 0.9f + 1f) * side }

    // ---------------------------------------------------------------- the people ashore (the market's frame)
    val me = Act(); val monger = Act()
    /** the crate: its middle on its bottom, its turn; how many fish are still in it */
    val crate = FloatArray(4); var inCrate = 0; private set
    /** the fish being weighed: its middle, the way its head points (rad); the money in the fishmonger's hand */
    var fish = -1; private set; val fishP = FloatArray(3); var fishYaw = 0f; private set
    var money = false; private set; val moneyP = FloatArray(3); var moneyYaw = 0f; private set
    val eye = FloatArray(3); val look = FloatArray(3); var fov = 46f; private set; var follow = 3f; private set; var cut = 0; private set
    private var shotNow = -1
    private val gripL = Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.014f, Grip.Kind.HOOK); private val gripR = Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.014f, Grip.Kind.HOOK)
    private val fishL = Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0f, Grip.Kind.FLAT); private val fishR = Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0f, Grip.Kind.FLAT)
    private val pay = Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.004f, Grip.Kind.PINCH); private val take = Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.004f, Grip.Kind.PINCH)
    private var way = WalkPath(listOf(FloatArray(3), FloatArray(3), FloatArray(3))); private var wayFor = Float.NaN
    private val w4 = FloatArray(4); private var clock = 0f
    private fun sm(u: Float): Float { val q = u.coerceIn(0f, 1f); return q * q * (3f - 2f * q) }
    private fun ramp(v: Float, a: Float, b: Float) = sm((v - a) / (b - a))
    private fun lerp(a: Float, b: Float, k: Float) = a + (b - a) * k
    private fun set(g: Grip, x: Float, y: Float, z: Float, ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float): Grip {
        g.p[0] = x; g.p[1] = y; g.p[2] = z; val a = sqrt(ax * ax + ay * ay + az * az); g.axis[0] = ax / a; g.axis[1] = ay / a; g.axis[2] = az / a
        val b = sqrt(bx * bx + by * by + bz * bz); g.back[0] = bx / b; g.back[1] = by / b; g.back[2] = bz / b; return g
    }
    private fun shot(n: Int, ex: Float, ey: Float, ez: Float, lx: Float, ly: Float, lz: Float, f: Float, k: Float) { if (n != shotNow) { shotNow = n; cut++ }; eye[0] = ex; eye[1] = ey; eye[2] = ez; look[0] = lx; look[1] = ly; look[2] = lz; fov = f; follow = k }

    /** poses everybody ashore for this moment ([dt] only for the breathing). The fishmonger is there whenever the stall is open */
    fun pose(dt: Float, /** as it was so many seconds before now: a hurried frame is posed in small steps (core/SceneClock) */ late: Float = 0f) { val now = t; t = max(0f, t - late); stepped = ashore; posed(dt); t = now }
    /** you were ashore in the moment posed last */ var stepped = false; private set
    private fun posed(dt: Float) {
        clock += dt; fish = -1; money = false
        idle(); monger.x += sway1; step = 0f
        if (!ashore) { inCrate = 0; if (phase == Phase.OUT) shotNow = -1; return }
        me.left = null; me.right = null; me.bend = 0f; me.lean = 0f; me.twist = 0f; me.lookYaw = 0f; me.lookPitch = 0f; me.stance = 0.26f; me.stride = 0f; me.reach = 0.3f
        if (phase == Phase.UNLOAD) carry(t - ABOARD_S) else if (phase == Phase.BACK) carryBack(t) else { me.x = WAIT_X; me.y = FRONT_Y; me.z = Pescheria.QUAY; me.yaw = PI2 + 0.10f; me.lookPitch = 0.12f; crate[0] = Pescheria.CRATE_X; crate[1] = Pescheria.BENCH_Y; crate[2] = Pescheria.TOP; crate[3] = 0f }
        if (phase == Phase.WEIGH) weigh() else if (phase == Phase.PAID) hand() else inCrate = if (phase == Phase.BACK) 0 else loads.size
        // he shifts his weight towards what he reaches for
        sway1 += (step - sway1) * min(1f, dt * 7f); monger.x = MONGER_X + sway1
    }
    private fun idle() {
        val m = monger; m.x = MONGER_X; m.y = BACK_Y; m.z = Pescheria.QUAY; m.yaw = -PI2; m.body = Act.Body.STAND; m.stance = 0.30f; m.stride = 0f; m.bend = 0.03f; m.lean = 0.03f; m.twist = 0.10f * sin(clock * 0.37f); m.reach = 0.35f
        m.lookYaw = 0.45f * sin(clock * 0.23f) * abs(sin(clock * 0.11f)); m.lookPitch = 0.06f
        // both hands on the bench's edge, as they stand all day
        m.left = set(fishL, MONGER_X + 0.26f, Pescheria.BENCH_Y + 0.30f, Pescheria.TOP + 0.02f, 0.25f, -1f, 0f, 0f, 0f, 1f); m.right = set(fishR, MONGER_X - 0.26f, Pescheria.BENCH_Y + 0.30f, Pescheria.TOP + 0.02f, -0.25f, -1f, 0f, 0f, 0f, 1f)
    }
    /** over the side with the crate in both hands, along the stage, up the steps, down with it on the bench */
    private fun carry(s: Float) {
        if (wayFor != gate + hull[1] * 100f + side * 10f) {
            wayFor = gate + hull[1] * 100f + side * 10f; val e = Pescheria.EDGE
            way = WalkPath(listOf(floatArrayOf(gate, e - 0.10f - (hull[0] - hull[1]), hull[2]), floatArrayOf(gate, e + 0.32f, Pescheria.DECK), floatArrayOf(lerp(gate, Pescheria.CRATE_X, 0.35f), -2.1f, Pescheria.DECK), floatArrayOf(Pescheria.CRATE_X, -0.75f, Pescheria.DECK), floatArrayOf(Pescheria.CRATE_X, 0.35f, Pescheria.QUAY), floatArrayOf(Pescheria.CRATE_X, FRONT_Y, Pescheria.QUAY)), 2)
        }
        val m = me; val go = WALK_T; val u = ((s - 0.35f) / go).coerceIn(0f, 1f); way.at(way.length * even(u), w4); m.x = w4[0]; m.y = w4[1]; m.z = w4[2]
        // the floor under the feet: the gunwale, the stage, the steps
        m.z = if (w4[1] < -0.22f) lerp(hull[2], Pescheria.DECK, ramp(w4[1], Pescheria.EDGE - 0.12f, Pescheria.EDGE + 0.30f)) else lerp(Pescheria.DECK, Pescheria.QUAY, ramp(w4[1], -0.22f, 0.10f))
        m.yaw = if (u <= 0f) PI2 else lerp(w4[3], PI2, max(1f - ramp(u, 0f, 0.12f), ramp(u, 0.85f, 1f)))
        val down = ramp(s, DOWN_AT - 0.75f, DOWN_AT); val off = ramp(s, DOWN_AT + 0.25f, ASHORE_S - 0.1f)
        val c = cos(m.yaw); val n = sin(m.yaw); val hold = 0.37f
        crate[0] = lerp(m.x + c * hold, Pescheria.CRATE_X, down); crate[1] = lerp(m.y + n * hold, Pescheria.BENCH_Y, down); crate[2] = lerp(m.z + 0.88f, Pescheria.TOP, down) + 0.10f * sin(PI.toFloat() * down); crate[3] = lerp(m.yaw - PI2, 0f, down)
        m.bend = 0.16f * down * (1f - off); m.lean = 0.06f * down * (1f - off) - 0.05f * (1f - down); m.lookPitch = 0.15f
        if (s < DOWN_AT + 0.2f) { val a = crate[3]; val ca = cos(a); val sa = sin(a); val z = crate[2] + 0.075f
            m.right = set(gripR, crate[0] + ca * 0.262f, crate[1] + sa * 0.262f, z, -sa, ca, 0f, ca, sa, -0.3f); m.left = set(gripL, crate[0] - ca * 0.262f, crate[1] - sa * 0.262f, z, -sa, ca, 0f, -ca, -sa, -0.3f) }
        // aside, to see the scale
        m.x = lerp(m.x, WAIT_X, off); if (off > 0f) m.yaw = PI2 + 0.10f * off
        monger.lookYaw = lerp(monger.lookYaw, -0.25f, ramp(s, 1f, 2f))
        val k = ramp(s, 0f, WALK_T + 0.6f)
        if (s < SHOT2) shot(10, gate + 3.3f, -1.15f, Pescheria.DECK + 1.75f, m.x, m.y + 0.25f, m.z + 0.95f, 48f, 5f)
        else shot(11, lerp(6.35f, 6.75f, k), 1.05f, Pescheria.QUAY + 1.85f, 8.75f, 2.65f, Pescheria.QUAY + 1.00f, 52f, 3f)
    }
    private var wayBack = WalkPath(listOf(FloatArray(3), FloatArray(3), FloatArray(3))); private var backFor = Float.NaN
    /** the empty crate off the bench, back down the steps and along the stage, over the side with it */
    private fun carryBack(s: Float) {
        if (backFor != wayFor) { backFor = wayFor; val e = Pescheria.EDGE
            wayBack = WalkPath(listOf(floatArrayOf(Pescheria.CRATE_X, FRONT_Y, Pescheria.QUAY), floatArrayOf(Pescheria.CRATE_X, 0.35f, Pescheria.QUAY), floatArrayOf(Pescheria.CRATE_X, -0.75f, Pescheria.DECK), floatArrayOf(lerp(gate, Pescheria.CRATE_X, 0.35f), -2.1f, Pescheria.DECK), floatArrayOf(gate, e + 0.32f, Pescheria.DECK), floatArrayOf(gate, e - 0.10f - (hull[0] - hull[1]), hull[2]))) }
        val m = me; val over = ramp(s, 0f, 0.6f); val u = ((s - 1.35f) / (BACK_A - 1.45f)).coerceIn(0f, 1f); wayBack.at(wayBack.length * even(u), w4); m.x = w4[0]; m.y = w4[1]; if (u <= 0f) m.x = lerp(WAIT_X, Pescheria.CRATE_X, over)
        m.z = if (w4[1] < -0.22f) lerp(hull[2], Pescheria.DECK, ramp(w4[1], Pescheria.EDGE - 0.12f, Pescheria.EDGE + 0.30f)) else lerp(Pescheria.DECK, Pescheria.QUAY, ramp(w4[1], -0.22f, 0.10f))
        // round by the canal's side, not on the spot like a top
        val turn = ramp(s, 1.15f, 2.1f); m.yaw = lerp(PI2, lerp(-PI2, wrapTo(w4[3], -PI2), ramp(u, 0.12f, 0.3f) * (1f - ramp(u, 0.85f, 1f))), turn)
        val up = ramp(s, 0.70f, 1.35f); val c = cos(m.yaw); val n = sin(m.yaw); val hold = 0.37f
        crate[0] = lerp(Pescheria.CRATE_X, m.x + c * hold, up); crate[1] = lerp(Pescheria.BENCH_Y, m.y + n * hold, up); crate[2] = lerp(Pescheria.TOP, m.z + 0.88f, up) + 0.10f * sin(PI.toFloat() * up); crate[3] = lerp(0f, m.yaw - PI2, up)
        m.bend = 0.16f * ramp(s, 0.35f, 0.75f) * (1f - up); m.lean = 0.06f * (1f - up) - 0.04f * up; m.lookPitch = 0.15f
        if (s > 0.35f) { val a = crate[3]; val ca = cos(a); val sa = sin(a); val z = crate[2] + 0.075f
            m.right = set(gripR, crate[0] + ca * 0.262f, crate[1] + sa * 0.262f, z, -sa, ca, 0f, ca, sa, -0.3f); m.left = set(gripL, crate[0] - ca * 0.262f, crate[1] - sa * 0.262f, z, -sa, ca, 0f, -ca, -sa, -0.3f) }
        if (s < 3.0f) shot(14, 6.75f, 1.05f, Pescheria.QUAY + 1.85f, lerp(8.75f, m.x, over), lerp(2.65f, m.y, ramp(s, 1.2f, 2.6f)), Pescheria.QUAY + 0.95f, 52f, 3f) else shot(15, gate + 3.3f, -1.15f, Pescheria.DECK + 1.75f, m.x, m.y + 0.25f, m.z + 0.95f, 48f, 5f)
    }
    private fun wrapTo(a: Float, near: Float): Float { var x = a - near; while (x > PI) x -= 2 * PI.toFloat(); while (x < -PI) x += 2 * PI.toFloat(); return near + x }
    /** a walk's even pace with a soft start and end */
    private fun even(u: Float): Float { val r = 0.12f; val q = when { u < r -> u * u / (2 * r); u > 1 - r -> 1 - r - (1 - u) * (1 - u) / (2 * r); else -> u - r / 2 }; return q / (1 - r) }

    private fun weigh() {
        val e = each; val i = min((t / e).toInt(), loads.size); val u = t / e - i; val m = monger
        inCrate = loads.size - i
        val by = Pescheria.BENCH_Y
        if (i < loads.size) {
            // out of the crate, on the pan, read, off it into the sold ones
            val a = ramp(u, 0f, GRAB); val b = ramp(u, GRAB, PUT); val c = ramp(u, OFF, 1f); val half = (loads[i].cm / 200f).coerceIn(0.07f, 0.26f)
            val x: Float; val y = by + 0.02f; val z: Float; val top = Pescheria.TOP
            if (u < GRAB) { x = lerp(if (i == 0) MONGER_X else Pescheria.SOLD_X, Pescheria.CRATE_X, a); z = top + 0.09f + 0.24f * sin(PI.toFloat() * a) }
            else if (u < OFF) { x = lerp(Pescheria.CRATE_X, Pescheria.SCALE_X, b); z = lerp(top + 0.09f, Pescheria.PAN_Z + 0.04f, b) + 0.20f * sin(PI.toFloat() * b) }
            else { x = lerp(Pescheria.SCALE_X, Pescheria.SOLD_X, c); z = lerp(Pescheria.PAN_Z + 0.04f, top + 0.10f, c) + 0.17f * sin(PI.toFloat() * c) }
            val rest = u in PUT + 0.06f..OFF - 0.05f
            if (u >= GRAB) { fish = i; fishP[0] = x; fishP[1] = y; fishP[2] = z; inCrate = loads.size - i - 1; fishYaw = if (u < OFF) 0f else PI2 * c }
            m.twist = (x - MONGER_X) * 0.45f; m.lean = 0.10f + 0.05f * abs(x - MONGER_X); m.bend = 0.10f; step = (x - MONGER_X) * 0.36f; m.lookPitch = 0.45f; m.lookYaw = (x - MONGER_X) * 0.8f; m.reach = 0.16f
            if (!rest) {
                val h = max(0.10f, half * 0.55f); val cy = cos(fishYaw); val sy = sin(fishYaw)
                m.left = set(fishL, x + cy * h, y + sy * h, z - 0.012f, 0f, -1f, 0f, 0.5f, 0.2f, -1f); m.right = set(fishR, x - cy * h, y - sy * h, z - 0.012f, 0f, -1f, 0f, -0.5f, 0.2f, -1f)
            } else { m.left = set(fishL, Pescheria.SCALE_X + 0.27f, by + 0.26f, top + 0.03f, 0f, -1f, 0f, 0f, 0f, 1f); m.right = set(fishR, Pescheria.SCALE_X - 0.27f, by + 0.26f, top + 0.03f, 0f, -1f, 0f, 0f, 0f, 1f); m.lookPitch = 0.35f }
        }
        me.lookPitch = 0.22f; me.lookYaw = 0.10f * sin(clock * 0.5f); me.lean = 0.04f
        shot(12, 7.95f, 1.42f, Pescheria.QUAY + 1.72f, Pescheria.SCALE_X + 0.34f, by + 0.05f, Pescheria.TOP + 0.34f, 52f, 2.2f)
    }
    /** the money over the bench */
    private fun hand() {
        inCrate = 0; val k = ramp(t, 0.2f, 1.0f); val gone = ramp(t, 1.9f, 2.6f); val m = monger; val by = Pescheria.BENCH_Y
        val hx = 9.02f; val hy = by - 0.06f; val hz = Pescheria.QUAY + 1.24f
        if (t < 3.0f) {
            val x = lerp(MONGER_X - 0.2f, hx, k); val y = lerp(by + 0.42f, hy, k); val z = lerp(Pescheria.QUAY + 1.05f, hz, k)
            m.lean = 0.16f * k; m.bend = 0.05f; m.lookPitch = 0.12f; m.lookYaw = 0f
            if (t < 1.75f) { m.right = set(pay, x, y, z, 0f, -1f, 0.1f, -0.3f, 0.1f, 1f); m.left = null }
            if (t > 0.55f) { me.right = set(take, lerp(hx, WAIT_X + 0.18f, gone), lerp(hy - 0.10f, FRONT_Y + 0.28f, gone), lerp(hz, Pescheria.QUAY + 1.10f, gone), 0f, 1f, 0.1f, 0.3f, -0.1f, 1f); me.lean = 0.14f * ramp(t, 0.55f, 1.2f) * (1f - gone) }
            money = t < 2.75f; val own = ramp(t, 1.45f, 1.75f)
            moneyP[0] = lerp(x, me.right?.p?.get(0) ?: x, own); moneyP[1] = lerp(y, me.right?.p?.get(1) ?: y, own); moneyP[2] = lerp(z, me.right?.p?.get(2) ?: z, own); moneyYaw = -PI2
        }
        shot(13, 7.15f, 0.70f, Pescheria.QUAY + 1.80f, 9.15f, 2.75f, Pescheria.QUAY + 1.18f, 46f, 1.8f)
    }

    companion object {
        const val FAR = "Avvicinati al pontile della Pescheria"
        /** up from the wheel with the crate; the walk ashore; when the crate touches the bench */
        const val ABOARD_S = 4.4f; const val WALK_T = 5.4f; const val DOWN_AT = 6.5f; const val ASHORE_S = 7.6f; const val BACK_A = 7.4f; const val BACK_S = 11.4f; private const val SHOT2 = 4.0f
        private const val PI2 = 1.5707964f
        private const val MONGER_X = 8.93f; private const val BACK_Y = 3.58f; private const val FRONT_Y = 2.12f; private const val WAIT_X = 9.05f
        /** parts of one weighing: in the hands, on the pan, on the receipt, off again */
        private const val GRAB = 0.20f; private const val PUT = 0.42f; private const val READ = 0.56f; private const val OFF = 0.78f
        /** the catch on the scale: each of the best alone, the small fry of a kind together. [price] in euros, in cents exactly */
        fun weighOut(hold: List<Fishing.Catch>, price: (Fishing.Catch) -> Float): List<Load> {
            fun cents(v: Float) = (v * 100f).roundToInt() / 100f
            val by = hold.sortedByDescending { price(it) }; val alone = if (by.size <= 9) by.size else 6; val o = ArrayList<Load>()
            for (i in 0 until alone) { val c = by[i]; o.add(Load(c.sp, 1, c.kg, cents(price(c)), c.cm)) }
            for ((sp, l) in by.drop(alone).groupBy { it.sp }) { var kg = 0f; var e = 0f; var cm = 0f; for (c in l) { kg += c.kg; e += price(c); cm = max(cm, c.cm) }; o.add(Load(sp, l.size, kg, cents(e), cm)) }
            return o
        }
        fun sum(l: List<Load>): Float { var c = 0; for (q in l) c += (q.eur * 100f).roundToInt(); return c / 100f }
    }
}
