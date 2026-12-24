// An arrest aboard their boat, from the gun pointed over the water to the prisoner sitting at the stern of the police launch: held at
// gunpoint, the officer steps across, hands up, down on the knees, the cuffs behind the back, the search, up again, over the rails and
// down on the bench. Sometimes the man goes into the water first, or pushes the officer off. It is all a matter of HOW LONG AGO it began:
// whoever knows that (and the seed) sees the same, so every phone does, and it can't stop halfway. Mixamo's recordings (core/Fighter's),
// the hands led only to what they hold. Pure: core/Raid says when, render/RaidScene draws the two.
//
// Everything in THEIR boat's frame (x ahead, y left, z up from the water), the launch lying alongside in it.
package com.blazebaal.venice.core

import com.blazebaal.venice.core.hypot
import kotlin.math.*

class Arrest(val seed: Int, /** he is already in handcuffs' reach of a second officer.. no: he goes over the side, he shoves; for the tests, else by the seed */ force: Int = -1) {
    enum class Step { /** from the wheel to the rail, the gun out */ WALK, /** the gun on him from the launch */ COVER, /** over the rails */ OVER, /** he throws himself backwards into the water */ SPLASH, /** he swims, thinks better of it */ SWIM, /** and climbs out */ CLIMB, ORDER, /** down on his knees, hands up */ KNEEL, /** the officer gets down behind him */ BEHIND,
        /** he jumps up and shoves the officer away */ SHOVE, /** the gun out again: down! */ AGAIN, CUFF, SEARCH, RISE, TURN, /** back over the rails, the arm held */ BACK, /** down on the bench */ SEAT, /** the officer goes back to his place */ HOME }
    /** what he does about it: 0 nothing, 1 the water, 2 a shove */ val kind = if (force >= 0) force else Math.floorMod(seed * 7919 + 13, 10).let { if (it == 0) 1 else if (it <= 2) 2 else 0 }
    private val steps = ArrayList<Pair<Step, Float>>().apply { add(Step.WALK to 1.7f); add(Step.COVER to 1.6f); add(Step.OVER to 2.5f); if (kind == 1) { add(Step.SPLASH to 2.4f); add(Step.SWIM to 3.4f); add(Step.CLIMB to 1.9f) }; add(Step.ORDER to 1.1f); add(Step.KNEEL to 2.5f); add(Step.BEHIND to 1.9f); if (kind == 2) { add(Step.SHOVE to 2.0f); add(Step.AGAIN to 3.0f); add(Step.BEHIND to 1.9f) }
        add(Step.CUFF to 3.4f); add(Step.SEARCH to 3.0f); add(Step.RISE to 2.1f); add(Step.TURN to 1.3f); add(Step.BACK to 3.0f); add(Step.SEAT to 2.4f); add(Step.HOME to 1.7f) }
    val length = steps.sumOf { it.second.toDouble() }.toFloat()
    private val starts = FloatArray(steps.size).also { var a = 0f; for (i in it.indices) { it[i] = a; a += steps[i].second } }
    var step = Step.COVER; private set; /** 0..1 through it */ var k = 0f; private set; /** s into it */ var s = 0f; private set
    /** the cuffs that are closed */ var closed = 0; private set; /** the officer's pistol is out */ var gun = false; private set; /** 0 low before him .. 1 on the man */ var raise = 1f; private set; /** on the launch (its frame decides how they rock) */ var aboard = false; private set; /** where he goes in or comes out, once: x, y */ var splash = 0f; private set
    val officer = Act(); val man = Act()
    private fun grip(k: Grip.Kind, r: Float = 0.006f) = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), r, k, slips = false)
    private val ml = grip(Grip.Kind.FLAT); private val mr = grip(Grip.Kind.FLAT); private val ol = grip(Grip.Kind.WRAP, 0.03f); private val or = grip(Grip.Kind.WRAP, 0.03f)
    private fun sm(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    private fun span(a: Float, b: Float) = sm((s - a) / (b - a))
    /** at [t] since it began: [step], [k], [s] */
    fun at(t: Float) { var i = 0; while (i + 1 < steps.size && t >= starts[i + 1]) i++; step = steps[i].first; s = max(0f, t - starts[i]); k = (s / steps[i].second).coerceIn(0f, 1f); second = steps.subList(0, i).count { it.first == Step.BEHIND } > 0 && step == Step.BEHIND }
    private var second = false
    fun since(w: Step): Float { val i = steps.indexOfFirst { it.first == w }; return if (i < 0) Float.NaN else starts[i] }

    /** [sx], [sz]: where along their boat he kneels, its floor; [side] +1 the launch on their left; [half] half their beam, [rail] their gunwale; [launch] turns a place of the launch's (x, y, z) into this frame's, [turn] which way her bow points in it; [seat] which place on the bench (0..3) */
    class Place(val sx: Float, val sz: Float, val side: Float, val half: Float, val rail: Float, val turn: Float, val seat: Int, /** where on the launch he comes from and goes back to: the wheel, or the stern */ val from: FloatArray = WHEEL, val launch: (Float, Float, Float) -> FloatArray)

    private fun clear(a: Act) { a.left = null; a.right = null; a.bend = 0f; a.twist = 0f; a.lean = 0f; a.side = 0f; a.lookYaw = 0f; a.lookPitch = 0f; a.stand = null; a.reach = 0.25f; a.stance = 0.32f; a.stride = 0f; a.clip = null; a.clipLegs = 0f; a.clipBack = 0f; a.clipHead = 0f; a.clipMirror = false; a.clipLow = 0f; a.clipLean = 0f; a.clipSide = 0f; a.body = Act.Body.STAND }
    private fun clip(a: Act, n: String, t: Float, legs: Float = 1f, back: Float = 1f, head: Float = 1f) { a.clip = Mocap.clip(n); a.clipT = t; a.clipLegs = legs; a.clipBack = back; a.clipHead = head }
    private fun len(n: String) = Mocap.clip(n)?.seconds ?: 1f
    /** a place of his: forward, left, up of where he is, he faces a.yaw */
    private fun put(g: Grip, a: Act, f: Float, l: Float, u: Float, bf: Float, bl: Float, bu: Float, af: Float, al: Float, au: Float) { val c = cos(a.yaw); val n = sin(a.yaw); g.p[0] = a.x + c * f - n * l; g.p[1] = a.y + n * f + c * l; g.p[2] = a.z + u; dir(g.back, c, n, bf, bl, bu); dir(g.axis, c, n, af, al, au) }
    private fun dir(o: FloatArray, c: Float, n: Float, f: Float, l: Float, u: Float) { val m = max(1e-4f, sqrt(f * f + l * l + u * u)); o[0] = (c * f - n * l) / m; o[1] = (n * f + c * l) / m; o[2] = u / m }
    private fun mix(g: Grip, h: Grip, k: Float) { for (i in 0..2) { g.p[i] += (h.p[i] - g.p[i]) * k; g.axis[i] += (h.axis[i] - g.axis[i]) * k; g.back[i] += (h.back[i] - g.back[i]) * k }; for (v in listOf(g.axis, g.back)) { val m = max(1e-4f, sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])); for (i in 0..2) v[i] /= m } }
    private val gl = grip(Grip.Kind.FLAT); private val gr = grip(Grip.Kind.FLAT)
    /** hands beside the head ([up] 1) .. behind the back at the belt ([behind] 1); [low]: how far down he is */
    private fun hands(a: Act, low: Float, behind: Float, lift: Float = 1f) {
        val h = 1.62f * lift + 0.95f * (1f - lift) - low; put(ml, a, 0.16f, 0.30f, h, -0.4f, 0.5f, 0.1f, 0f, -0.2f, 1f); put(mr, a, 0.16f, -0.30f, h, -0.4f, -0.5f, 0.1f, 0f, 0.2f, 1f)
        if (behind > 0f) { val b = 1.0f - low * 0.92f; put(gl, a, -0.17f, 0.055f, b, -0.3f, 0.95f, 0f, 0f, 0f, -1f); put(gr, a, -0.17f, -0.055f, b, -0.3f, -0.95f, 0f, 0f, 0f, -1f)
            // round the side of the body, not through it
            val o = sin(PI.toFloat() * behind) * 0.24f; mix(ml, gl, behind); mix(mr, gr, behind); val c = cos(a.yaw); val n = sin(a.yaw); ml.p[0] -= n * o; ml.p[1] += c * o; mr.p[0] += n * o; mr.p[1] -= c * o }
        a.left = ml; a.right = mr
    }
    /** the officer beside him on the side where he will be on the launch too, whichever way she lies: else they walk through each other */
    private fun aft(p: Place) = if (cos(p.turn) >= 0f) 0.60f else -0.60f
    /** over the two rails, from ([ax], [ay], [az]) to ([bx], [by], [bz]): up on the one with a stair's step, then down off the other with a step of the walk and a give of the knees. [u] 0..1 */
    private fun cross(a: Act, u: Float, ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, r0: Float, r1: Float) {
        val top = max(r0, r1); val g = u * 0.75f + sm(u) * 0.25f; a.x = ax + (bx - ax) * g; a.y = ay + (by - ay) * g
        if (u < UP) { val q = u / UP; clip(a, "f_up", 0.08f + q * 1.24f); a.z = az + (top - az) * q } else { val q = (u - UP) / (1f - UP); clip(a, "f_walk", 0.10f + q * 0.62f); a.z = top + (bz - top) * drop(q); a.bend = 0.14f * sin(PI.toFloat() * ((q - 0.5f) / 0.5f).coerceIn(0f, 1f)) }
        a.clipHead = 0.5f
    }
    /** a step down: held at first, then quickly, soft at the end */
    private fun drop(q: Float) = sm((q - 0.12f) / 0.50f)
    private val w = FloatArray(3); private val v = FloatArray(3)

    /** the two of them at [t]; [clock] for what goes round and round */
    fun pose(t: Float, p: Place, clock: Float) {
        at(t); val o = officer; val m = man; clear(o); clear(m); val sd = p.side; val toward = sd * PI.toFloat() / 2f; val off = -toward; gun = false; aboard = false; splash = 0f; raise = 1f
        val order = step.ordinal; val sy = -sd * min(0.16f, p.half * 0.16f); val by = sd * min(p.half - 0.24f, 0.60f); closed = if (step == Step.CUFF) (if (s > 2.55f) 2 else if (s > 1.35f) 1 else 0) else if (order > Step.CUFF.ordinal) 2 else 0
        // where he steps off: on the launch's stern deck, at the rail towards them; what is a step over it
        val lx = -1.95f; val near = p.launch(lx, 0f, 0f); val ps = if (hypot(near[0] - p.sx, near[1]) >= 0f && p.launch(lx, 0.6f, 0f)[1] * sd < p.launch(lx, -0.6f, 0f)[1] * sd) 1f else -1f; val dk = p.launch(lx, 0.62f * ps, Boarding.SOLE); val lr = p.launch(lx, 1.25f * ps, 0.80f)[2]
        // ---- the officer
        o.x = p.sx; o.y = by; o.z = p.sz; o.yaw = off; val idle = clock
        when (step) {
            Step.WALK, Step.HOME -> { val f = p.launch(p.from[0], p.from[1], Boarding.SOLE); val e = p.launch(-2.05f, 0f, Boarding.SOLE); val a = if (step == Step.WALK) f else e; val b = if (step == Step.WALK) dk else f; val far = hypot(b[0] - a[0], b[1] - a[1]); val g = 0.5f * sm(k) + 0.5f * k; o.x = a[0] + (b[0] - a[0]) * g; o.y = a[1] + (b[1] - a[1]) * g; o.z = a[2] + (b[2] - a[2]) * g
                val y0 = if (step == Step.WALK) p.turn else Pilot.wrap(p.turn + PI.toFloat()); val y1 = if (step == Step.WALK) toward else p.turn; val w = if (far > 0.5f) atan2(b[1] - a[1], b[0] - a[0]) else y1; o.yaw = Pilot.wrap(y0 + Pilot.wrap(w - y0) * sm(k * 5f)); o.yaw = Pilot.wrap(o.yaw + Pilot.wrap(y1 - o.yaw) * sm((k - 0.75f) / 0.25f)); /* the steps are the body's own: they fit whatever deck and way she lies */ if (far <= 0.5f) clip(o, "f_pstand", idle); gun = step == Step.WALK && k > 0.55f; raise = span(1.1f, 1.7f); aboard = true }
            Step.COVER -> { o.x = dk[0]; o.y = dk[1]; o.z = dk[2]; gun = true; clip(o, "f_pstand", idle) }
            Step.OVER -> { gun = s < 0.35f || s > 2.2f; raise = if (s < 1f) 1f - span(0f, 0.3f) else 0f; cross(o, k, dk[0], dk[1], dk[2], p.sx, by, p.sz, lr, p.rail) }
            Step.SPLASH, Step.SWIM, Step.CLIMB, Step.ORDER, Step.KNEEL, Step.AGAIN -> { gun = true; clip(o, "f_pstand", idle); raise = if (step == Step.ORDER && kind != 1 || step == Step.SPLASH) span(0f, 0.5f) else if (step == Step.AGAIN) span(0.4f, 0.9f) else 1f; if (step == Step.AGAIN && s < 0.4f) gun = false; o.lookPitch = if (step == Step.KNEEL || step == Step.AGAIN || step == Step.SWIM) 0.35f else 0.1f }
            Step.BEHIND -> { val c = len("f_kneel"); clip(o, "f_kneel", (0.55f + k * 1.0f).coerceAtMost(1f) * c); gun = false; o.lookPitch = 0.2f }
            Step.SHOVE -> clip(o, "f_hit2", s)
            Step.CUFF, Step.SEARCH -> { clip(o, "f_kneel", len("f_kneel")); o.clipBack = 0.6f; o.lean = 0.10f; o.lookPitch = 0.45f }
            Step.RISE -> { val c = len("f_cstand"); clip(o, "f_cstand", 0.25f * c + k * 0.75f * c, 1f, 0.7f) }
            Step.TURN -> { o.x = p.sx + aft(p) * sm(k); o.y = by + (sy - by) * 0.45f * sm(k); o.yaw = off + PI.toFloat() * sm(k) }
            Step.BACK -> { val b = p.launch(-1.75f, 0.35f * ps, Boarding.SOLE); val u = ((s - 0.35f) / 2.5f).coerceIn(0f, 1f); cross(o, u, p.sx + aft(p), by + (sy - by) * 0.45f, p.sz, b[0] + 0.0f, b[1], b[2], p.rail, lr); o.yaw = toward }
            Step.SEAT -> { val b = p.launch(-1.75f, 0.35f * ps, Boarding.SOLE); val e = p.launch(-2.05f, 0f, Boarding.SOLE); val q = sm(k * 1.6f); o.x = b[0] + (e[0] - b[0]) * q; o.y = b[1] + (e[1] - b[1]) * q; o.z = b[2]; o.yaw = Pilot.wrap(toward + Pilot.wrap(p.turn + PI.toFloat() - toward) * q); o.lookPitch = 0.25f; aboard = true }
        }
        // ---- the man
        m.x = p.sx; m.y = sy; m.z = p.sz; m.yaw = off; val kn = len("f_kneel"); val low = 0.60f
        when (step) {
            Step.WALK, Step.COVER, Step.OVER, Step.ORDER -> { m.yaw = if (step == Step.ORDER) toward - PI.toFloat() * sm(k) * sd else toward; if (kind == 1 && step == Step.ORDER) m.yaw = toward - PI.toFloat() * sm(k) * sd; hands(m, 0f, 0f, if (step == Step.WALK) 0.75f else if (step == Step.COVER) 0.75f + 0.25f * k else 1f); m.lookPitch = 0.08f }
            Step.SPLASH -> { m.yaw = toward + PI.toFloat() * sm(s / 0.45f) * sd; val c = max(0f, s - 0.25f); clip(m, "f_overbrd", 0.70f + c); m.z = p.sz - 1.62f + (1.50f - p.sz) * sm((s - 0.55f) / 0.55f); m.y = sy - sd * max(0f, p.half + 0.50f - 1.10f) * sm((s - 0.4f) / 0.7f); if (s > 1.05f && s < 1.3f) splash = 1f }
            Step.SWIM -> { m.yaw = off + PI.toFloat() * sm((s - 0.5f) / 1.0f); m.y = -sd * (p.half + 1.35f - 0.85f * sm((k - 0.45f) / 0.5f)); m.z = -1.42f; clip(m, "f_tread", idle); if (k > 0.75f) m.lookPitch = -0.2f }
            Step.CLIMB -> { m.yaw = toward; val c = len("f_climb"); val q = min(1f, s / 1.25f); val e = sm(q); val y0 = -sd * (p.half + 0.42f); m.y = y0 + (sy - y0) * sm(q * 1.15f - 0.15f)
                if (s < 1.25f) { clip(m, "f_climb", q * c); m.z = -0.95f + (p.sz - 0.19f + 0.95f) * q } else { val r = (s - 1.25f) / 0.65f; val d = len("f_cstand"); clip(m, "f_cstand", (0.30f + 0.45f * r) * d); m.z = p.sz; m.y = sy } }
            Step.KNEEL -> { clip(m, "f_kneel", k * kn, 1f, 0.5f, 0f); hands(m, low * sm(k * 1.05f), 0f) }
            Step.BEHIND -> { clip(m, "f_kneel", kn, 1f, 0.4f, 0f); hands(m, low, 0f); m.lookPitch = 0.15f; if (!second && kind == 2 && k > 0.6f) m.lookYaw = 0.7f * sm((k - 0.6f) / 0.4f) * sd }
            Step.SHOVE -> { val c = len("f_cstand"); clip(m, "f_cstand", (0.3f + 0.65f * sm(k * 1.5f)) * c); m.yaw = off + PI.toFloat() * sm((s - 0.3f) / 0.5f); val r = span(0.55f, 0.85f) * (1f - span(1.2f, 1.7f)); if (r > 0.02f) { put(ml, m, 0.30f + 0.22f * r, 0.17f, 1.25f, -1f, 0f, 0.3f, 0f, -0.2f, 1f); put(mr, m, 0.30f + 0.22f * r, -0.17f, 1.25f, -1f, 0f, 0.3f, 0f, 0.2f, 1f); m.left = ml; m.right = mr } }
            Step.AGAIN -> { val q = ((s - 0.5f) / 2.4f).coerceIn(0f, 1f); m.yaw = off + PI.toFloat() * (1f - sm(s / 0.9f)); if (s < 0.7f) hands(m, 0f, 0f, sm(s / 0.6f)) else { clip(m, "f_kneel", q * kn, 1f, 0.5f, 0f); hands(m, low * sm(q * 1.05f), 0f) } }
            Step.CUFF -> { clip(m, "f_kneel", kn, 1f, 0.4f, 0f); hands(m, low, span(0.35f, 2.2f)); m.lookPitch = 0.3f * span(0.3f, 1.5f) }
            Step.SEARCH -> { clip(m, "f_kneel", kn, 1f, 0.4f, 0f); hands(m, low, 1f); m.lookPitch = 0.32f }
            Step.RISE -> { val c = len("f_cstand"); val q = sm(k); clip(m, "f_cstand", 0.15f * c + k * 0.85f * c, 1f, 0.4f, 0f); hands(m, low * (1f - q), 1f); m.lookPitch = 0.3f }
            Step.TURN -> { m.yaw = off - PI.toFloat() * sm(k); hands(m, 0f, 1f); m.lookPitch = 0.3f }
            Step.BACK -> { val b = p.launch(-2.35f, 0.30f * ps, Boarding.SOLE); val u = (s / 2.6f).coerceIn(0f, 1f); cross(m, u, p.sx, sy, p.sz, b[0], b[1], b[2], p.rail, lr); m.clipBack = 0.5f; m.yaw = toward; hands(m, -lift(u), 1f); m.lookPitch = 0.3f }
            Step.SEAT, Step.HOME -> { val k = if (step == Step.HOME) 1f else k; val b = p.launch(-2.35f, 0.30f * ps, Boarding.SOLE); val q = bench(p.seat); val e = p.launch(q[0] + 0.42f, q[1], q[2]); val g = sm(k * 2.4f); m.x = b[0] + (e[0] - b[0]) * g; m.y = b[1] + (e[1] - b[1]) * g; m.z = b[2]; m.yaw = Pilot.wrap(toward + Pilot.wrap(p.turn - toward) * g); aboard = true; m.lookPitch = 0.3f
                val d = ((k - 0.42f) / 0.58f).coerceIn(0f, 1f); if (d > 0f) { clip(m, "f_sitdown", d * len("f_sitdown") * 0.98f, 1f, 0.6f, 0f) }; hands(m, 0.42f * sm(d), 1f) }
        }
        // ---- the officer's hands: on his wrists, along his sides, on his arm
        when (step) {
            Step.CUFF -> { val l = span(0.2f, 0.7f); val r = span(0.9f, 1.4f); hold(ol, ml, 0.05f); hold(or, mr, 0.05f); o.left = if (l > 0f) ol else null; o.right = if (r > 0f || s > 0.5f) or else null; if (s < 0.9f) o.right = null }
            Step.SEARCH -> { val u = 0.62f + 0.38f * abs(cos(s * 2.1f)); put(gl, m, 0.02f, -0.21f, u * 0.92f - 0.10f, 0f, -1f, 0f, 0.3f, 0f, 1f); put(gr, m, 0.02f, 0.21f, (1.62f - u) * 0.62f, 0f, 1f, 0f, 0.3f, 0f, 1f); copy(gl, ol); copy(gr, or); o.left = ol; o.right = or }
            Step.RISE, Step.TURN, Step.BACK -> { // the arm just over the elbow, from behind and beside him
                if (grab == 0f) grab = ((o.x - m.x) * -sin(m.yaw) + (o.y - m.y) * cos(m.yaw)).let { if (it >= 0f) 1f else -1f }; val sideOf = if (step == Step.RISE) 1f else grab; if (step == Step.RISE) grab = 0f; val h = if (step == Step.RISE) 1.18f - low * 0.85f * (1f - sm(k)) else 1.18f + (if (step == Step.BACK) lift((s / 2.6f).coerceIn(0f, 1f)) else 0f); put(gl, m, -0.06f, 0.24f * sideOf, h, 0f, sideOf, 0.2f, 1f, 0f, 0.2f)
                if (palm == 0 || step == Step.RISE && s < 0.05f) palm = if ((gl.p[0] - o.x) * -sin(o.yaw) + (gl.p[1] - o.y) * cos(o.yaw) > 0f) 1 else -1; if (palm > 0) { copy(gl, ol); o.left = ol } else { copy(gl, or); o.right = or }; o.reach = 0.3f }
            else -> { }
        }
    }
    private val a3 = FloatArray(3); private val b3 = FloatArray(3); private val c3 = FloatArray(3); private val d3 = FloatArray(3)
    /** the officer's hands where the man's own body has come to be this frame (call it between the two): on his forearms, on his sides, round his arm. By the script alone they would be where a drawing of him is, and so inside him or beside him */
    fun touch(his: BodyPose) {
        val o = officer; val r = his.rig; if (!r.ok) return; val c = cos(man.yaw); val n = sin(man.yaw)
        fun limb(g: Grip, from: Int, to: Int, k: Float, out: Float) { his.joint(from, a3); his.joint(to, b3); var x = b3[0] - a3[0]; var y = b3[1] - a3[1]; var z = b3[2] - a3[2]; val l = max(0.05f, sqrt(x * x + y * y + z * z)); x /= l; y /= l; z /= l; for (i in 0..2) g.p[i] = a3[i] + (b3[i] - a3[i]) * k; g.axis[0] = x; g.axis[1] = y; g.axis[2] = z
            // the palm from the officer's side of it, square to the limb
            var dx = o.x - g.p[0]; var dy = o.y - g.p[1]; val dl = max(0.05f, hypot(dx, dy)); dx /= dl; dy /= dl; var dz = 0.35f; val d = dx * x + dy * y + dz * z; dx -= d * x; dy -= d * y; dz -= d * z; val m = max(0.05f, sqrt(dx * dx + dy * dy + dz * dz)); g.back[0] = dx / m; g.back[1] = dy / m; g.back[2] = dz / m; for (i in 0..2) g.p[i] += g.back[i] * out; clear(g, his, 0.075f) }
        when (step) {
            Step.CUFF -> { limb(ol, r.fore[0], r.hand[0], 0.80f, 0.01f); limb(or, r.fore[1], r.hand[1], 0.80f, 0.01f) }
            Step.SEARCH -> { val u = 0.12f + 0.76f * abs(cos(s * 2.1f)); val v = 0.88f - 0.76f * abs(cos(s * 2.1f)); for (i in 0..1) { val g = if (i == 0) ol else or; val q = if (i == 0) u else v; val sd = if (i == 0) 1f else -1f; his.joint(r.thigh[i], a3); his.joint(r.upper[i], b3); for (k in 0..2) g.p[k] = a3[k] + (b3[k] - a3[k]) * q; g.back[0] = -n * sd * 0.9f - c * 0.45f; g.back[1] = c * sd * 0.9f - n * 0.45f; g.back[2] = 0f; for (k in 0..2) g.axis[k] = b3[k] - a3[k]; val m = max(0.05f, sqrt(g.axis[0] * g.axis[0] + g.axis[1] * g.axis[1] + g.axis[2] * g.axis[2])); for (k in 0..2) g.axis[k] /= m; clear(g, his, 0.055f) } }
            Step.RISE, Step.TURN, Step.BACK -> { val g = if (o.left != null) ol else or; his.joint(r.upper[0], c3); his.joint(r.upper[1], d3); val i = if (hypot(c3[0] - o.x, c3[1] - o.y) <= hypot(d3[0] - o.x, d3[1] - o.y)) 0 else 1; if (near < 0) near = i; val k = near; limb(g, r.upper[k], r.fore[k], 0.70f, 0.02f) }
            else -> { near = -1; return } }
        if (step < Step.RISE) near = -1
    }
    private var near = -1
    /** which of his arms, and with which hand: chosen once, not again at every step they take */
    private var grab = 0f; private var palm = 0
    /** [mine] has a hand round [his] arm, over the elbow, walking behind or beside him; false: too far */
    fun lead(his: BodyPose, mine: Act): Boolean {
        val r = his.rig; if (!r.ok) return false; his.joint(r.upper[0], c3); his.joint(r.upper[1], d3); val u = hypot(c3[0] - mine.x, c3[1] - mine.y); val v = hypot(d3[0] - mine.x, d3[1] - mine.y); if (min(u, v) > 0.95f) { near = -1; return false }; if (near < 0) near = if (u <= v) 0 else 1
        val k = near; his.joint(r.upper[k], a3); his.joint(r.fore[k], b3); var x = b3[0] - a3[0]; var y = b3[1] - a3[1]; var z = b3[2] - a3[2]; val l = max(0.05f, sqrt(x * x + y * y + z * z)); x /= l; y /= l; z /= l; val tx = a3[0] + (b3[0] - a3[0]) * 0.7f; val ty = a3[1] + (b3[1] - a3[1]) * 0.7f; val right = -sin(mine.yaw) * (tx - mine.x) + cos(mine.yaw) * (ty - mine.y) < 0f; val g = if (right) or else ol
        g.axis[0] = x; g.axis[1] = y; g.axis[2] = z; var dx = mine.x - tx; var dy = mine.y - ty; val dl = max(0.05f, hypot(dx, dy)); dx /= dl; dy /= dl; var dz = 0.2f; val d = dx * x + dy * y + dz * z; dx -= d * x; dy -= d * y; dz -= d * z; val m = max(0.05f, sqrt(dx * dx + dy * dy + dz * dz)); g.back[0] = dx / m; g.back[1] = dy / m; g.back[2] = dz / m
        g.p[0] = tx + g.back[0] * 0.02f; g.p[1] = ty + g.back[1] * 0.02f; g.p[2] = a3[2] + (b3[2] - a3[2]) * 0.7f + g.back[2] * 0.02f; clear(g, his, 0.075f); if (right) mine.right = g else mine.left = g; mine.reach = 0.4f; return true
    }
    /** out along its back until it is clear of his trunk */
    private fun clear(g: Grip, his: BodyPose, r: Float) { for (i in 0 until 12) { if (his.inBody(g.p, r) <= 0.002f) break; for (q in 0..2) g.p[q] += g.back[q] * 0.02f } }
    /** how high the stairs' recording has the hips over the act's own floor */
    private fun lift(u: Float) = 0f
    private fun copy(a: Grip, b: Grip) { a.p.copyInto(b.p); a.axis.copyInto(b.axis); a.back.copyInto(b.back) }
    /** a hand round the wrist of another: a little up the forearm */
    private fun hold(o: Grip, his: Grip, up: Float) { for (i in 0..2) { o.p[i] = his.p[i] - his.axis[i] * (0.09f + up); o.axis[i] = his.axis[i]; o.back[i] = his.back[i] } }
    companion object {
        val WHEEL = floatArrayOf(-0.10f, -0.42f)
        /** a prisoner sitting where he was put, in the launch's own frame */
        fun seated(n: Int): Arrest = Arrest(5, 0).also { a -> a.pose(a.length, Place(0f, 0f, 1f, 1f, 0.66f, 0f, n) { x, y, z -> floatArrayOf(x, y, z) }, 0f) }
        /** what the stairs' step climbs (m), and how much of the crossing it takes */ private const val RISE = 0.45f; private const val UP = 0.56f
        /** where they sit on the launch, its frame: the bench at the stern, then the deck before it */
        fun bench(n: Int): FloatArray = when (n % 4) { 0 -> floatArrayOf(-2.95f, 0.56f, 0.36f); 1 -> floatArrayOf(-2.95f, -0.56f, 0.36f); 2 -> floatArrayOf(-2.95f, 0f, 0.36f); else -> floatArrayOf(-2.22f, 0f, 0.36f) }
    }
}
