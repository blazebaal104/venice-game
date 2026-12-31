// Somebody is under arrest: "turn round", their hands behind their back, the cuffs - one click, then the other - and over to your
// launch, you first, so that you can hold their arm while they step across. They sit down on the bench across the stern, where
// they stay until the station. It moves two people along the way you came (core/Boarding). Pure, in your launch's frame.
package com.blazebaal.venice.core

import kotlin.math.*

class Custody(private val me: Boarding, private val side: Float, x: Float, y: Float, z: Float, yaw: Float, /** on a quay, not on their boat: in cuffs they wait there until [go]; then you walk behind them, and they are the one who steps aboard */ private val quay: Boolean = false, /** across the launch's stern bench: where there is room for them */ private val by: Float = BY) {
    enum class Step { /** they turn their back to you */ TURN, /** up to them */ CLOSE, CUFF, /** on the quay: they stand there in cuffs */ HELD, /** to the edge, you behind them with a hand on their arm */ WALK, /** you go first */ LEAD, /** you hold their arm, they step over */ OVER, /** to the bench */ BENCH, SIT, DONE }
    @Volatile var step = Step.TURN; private set
    var t = 0f; private set
    private var all = 0f
    val him = Boarding().also { it.reset(x, y, z, yaw); me.beside(it) }
    private val px = x; private val py = y; private var clicks = 0
    /** 0..1 how far their hands are behind their back; the cuffs closed: one, both */
    var back = 0f; private set; val closed get() = clicks
    enum class Ev { CLICK, DONE }
    val events = ArrayList<Ev>()
    private var hold = 0f; private var crossed = false
    private val l = grip(); private val r = grip(); private val ml = grip(); private val mr = grip()
    private fun grip() = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.030f, Grip.Kind.WRAP, slips = false)
    private fun go(s: Step) { step = s; t = 0f }
    /** what is going on, for the screen */
    val text get() = when (step) { Step.TURN -> "Si giri. Mani dietro la schiena."; Step.CLOSE, Step.CUFF -> "Ammanetti il fermato"; Step.HELD -> "In manette"; Step.WALK, Step.LEAD, Step.OVER -> "Accompagnalo sulla pilotina"; else -> "Seduto a poppa" }

    /** in cuffs already, waiting to be fetched */ fun stands() { clicks = 2; back = 1f; go(Step.HELD) }
    /** the rest of it at once: he sits there, you stand on your own deck */
    fun skip() { if (step == Step.DONE) return; while (clicks < 2) { clicks++; events.add(Ev.CLICK) }; back = 1f; hold = 0f; if (quay && step <= Step.HELD) { go(Step.HELD); return }; if (quay) { him.reset(STOP, by, Boarding.SOLE, 0f); go(Step.DONE); events.add(Ev.DONE); return }; him.reset(STOP, by, Boarding.SOLE, 0f); me.reset(HX, side * HY, Boarding.SOLE, PI.toFloat()); go(Step.DONE); events.add(Ev.DONE) }
    fun update(dt: Float) {
        if (dt <= 0f || step == Step.DONE) return
        t += dt; all += dt; val dx = me.x - px; val dy = me.y - py; val d = max(0.01f, hypot(dx, dy))
        when (step) {
            Step.TURN -> { him.update(dt, him.x - dx, him.y - dy); back = min(1f, max(0f, (t - 0.7f) / 0.9f)); if (t > 1.9f && abs(turned(dx, dy)) < 0.2f || t > 3.2f) { go(Step.CLOSE); if (d > NEAR + 0.04f) me.walk(me.place, listOf(floatArrayOf(px + dx / d * NEAR, py + dy / d * NEAR, me.z))) } }
            Step.CLOSE -> if (!me.walking && t > 0.5f) go(Step.CUFF)
            Step.CUFF -> { if (clicks == 0 && t > 1.35f || clicks == 1 && t > 2.35f) { clicks++; events.add(Ev.CLICK) }; if (t > 3.1f) { if (quay) go(Step.HELD) else { go(Step.LEAD); if (!me.back(side, HX, side * HY)) go(Step.DONE) } } }
            Step.HELD -> { }
            Step.WALK -> if (!him.walking && t > 0.4f) { me.beside(him); him.follow(listOf(floatArrayOf(-2.30f, side * 0.50f, Boarding.SOLE), floatArrayOf(STOP, by, Boarding.SOLE))); go(Step.OVER) }
            // room first, then they come after you as far as the rail
            Step.LEAD -> { if (me.hopping) crossed = true; if (him.place == Boarding.Place.OWN && (hypot(me.x - him.x, me.y - him.y) > 1.10f && crossed && !me.hopping || t > 9f)) me.lead(him); if (!me.walking && !him.walking && him.place != Boarding.Place.OWN && t > 1f) { go(Step.OVER); him.follow(listOf(floatArrayOf(-2.30f, side * 0.50f, Boarding.SOLE), floatArrayOf(STOP, by, Boarding.SOLE))) } }
            Step.OVER -> if (!him.hopping && t > 1f) go(Step.BENCH)
            Step.BENCH -> if (!him.walking && t > 0.5f && abs(sin(him.yaw / 2f)) < 0.13f) go(Step.SIT)
            Step.SIT -> if (t > 1.6f) go(Step.DONE)
            Step.DONE -> { }
        }
        if (!quay && all > 60f || quay && step > Step.WALK && t > 25f) go(Step.DONE)
        if (step == Step.DONE) { events.add(Ev.DONE); return }
        if (step == Step.WALK) { him.update(dt, Float.NaN, 0f); follow(dt) }
        else if (step == Step.HELD) him.update(dt, him.x + cos(him.yaw), him.y + sin(him.yaw))
        else if (step > Step.TURN) { if (him.walking) him.update(dt, Float.NaN, 0f) else if (step == Step.LEAD) him.update(dt, me.x, me.y) else if (step == Step.BENCH) him.update(dt, him.x + 1f, him.y) }
        // a hand for their arm while they balance without theirs
        val near = hypot(me.x - him.x, me.y - him.y); val want = step == Step.OVER && near in 0.35f..0.98f && t > 0.4f; hold = (hold + dt / (if (want) 0.4f else -0.3f)).coerceIn(0f, 1f)
    }
    // ---- on the quay
    private val trail = ArrayList<FloatArray>()
    /** where you stand to take their arm (this frame) */ fun behind() = floatArrayOf(him.x - cos(him.yaw) * NEAR, him.y - sin(him.yaw) * NEAR)
    /** along [way] (this frame) to where one steps aboard; you stand behind them already */
    fun go(way: List<FloatArray>) { if (step != Step.HELD) return; trail.clear(); trail.add(floatArrayOf(me.x, me.y, me.z)); trail.add(floatArrayOf(him.x, him.y, him.z)); me.put(me.x, me.y, me.z, me.yaw); him.walk(Boarding.Place.MIDDLE, way); go(Step.WALK) }
    /** you, a step behind them on the way they went */
    private fun follow(dt: Float) {
        if (hypot(him.x - trail.last()[0], him.y - trail.last()[1]) > 0.06f) trail.add(floatArrayOf(him.x, him.y, him.z)); var left = NEAR + 0.12f; var x = him.x; var y = him.y; var z = him.z; var i = trail.size - 1
        while (i >= 0) { val q = trail[i]; val d = hypot(q[0] - x, q[1] - y); if (d >= left) { val k = left / max(1e-4f, d); x += (q[0] - x) * k; y += (q[1] - y) * k; z = q[2]; left = 0f; break }; left -= d; x = q[0]; y = q[1]; z = q[2]; i-- }
        val k = 1f - exp(-dt * 7f); val nx = me.x + (x - me.x) * k; val ny = me.y + (y - me.y) * k; var a = atan2(him.y - ny, him.x - nx) - me.yaw; val p = PI.toFloat(); while (a > p) a -= 2 * p; while (a < -p) a += 2 * p
        me.put(nx, ny, z, me.yaw + a * (1f - exp(-dt * 5f)))
    }
    private fun turned(dx: Float, dy: Float): Float { var a = atan2(-dy, -dx) - him.yaw; val p = PI.toFloat(); while (a > p) a -= 2 * p; while (a < -p) a += 2 * p; return a }

    /** them, into [a]; [at]: where the body really is, a turn behind what it is told */
    fun pose(a: Act, at: BodyPose?) {
        him.pose(a, null, r); a.stance = 0.26f; a.lookPitch = 0.30f; a.bend = max(a.bend, 0.06f)
        if (step == Step.SIT || step == Step.DONE) { a.body = Act.Body.SIT; a.x = SEAT_X; a.y = by; a.z = 0.86f; a.seat = 0.48f; a.yaw = 0f; a.bend = 0.16f; a.hold = -1; a.lookPitch = 0.42f }
        behind(a, l, r, if (step == Step.TURN) back > 0f else true, at); a.reach = 0.7f
    }
    /** you: only the hands, the rest is [Boarding.pose] */
    /** [his]: how they really stand, in the same frame: broad backs and long arms have their wrists somewhere else than the act says */
    fun hands(a: Act, his: BodyPose? = null) {
        if (step == Step.CUFF && t < 2.85f) {
            // each hand has one of their wrists; then the cuff goes round the one, round the other
            val c = cos(him.yaw); val s = sin(him.yaw); val bx = him.x - c * BACK; val by = him.y - s * BACK; val z = him.z + UP + 0.085f
            for (h in 0..1) { val g = if (h == 0) ml else mr; val e = if (h == 0) 1f else -1f; val busy = if (h == 1 && t < 1.45f || h == 0 && t > 1.45f && t < 2.45f) 0.02f * sin(min(1f, (t % 1.45f) / 0.9f) * PI.toFloat()) else 0f
                g.p[0] = bx - s * e * 0.085f - c * (0.03f + busy); g.p[1] = by + c * e * 0.085f - s * (0.03f + busy); g.p[2] = z + busy; g.axis[0] = c * 0.35f; g.axis[1] = s * 0.35f; g.axis[2] = 0.94f; g.back[0] = -s * e * 0.94f - c * 0.2f; g.back[1] = c * e * 0.94f - s * 0.2f; g.back[2] = 0f; if (his != null && his.rig.ok) onWrist(g, his, h, e, c, s, busy); ortho(g) }
            a.left = ml; a.right = mr; a.lean = 0.05f; a.bend = 0f; a.lookPitch = 0.62f; a.reach = 0.5f
        } else if (hold > 0.02f) {
            // the upper arm nearer to you
            val c = cos(him.yaw); val s = sin(him.yaw); val ax = -s * 0.22f; val ay = c * 0.22f; val left = hypot(him.x + ax - me.x, him.y + ay - me.y) < hypot(him.x - ax - me.x, him.y - ay - me.y); val e = if (left) 1f else -1f
            val mc = cos(me.yaw); val ms = sin(me.yaw); val tx = him.x + ax * e; val ty = him.y + ay * e; val right = -ms * (tx - me.x) + mc * (ty - me.y) < 0f; val g = if (right) mr else ml
            g.p[0] = tx; g.p[1] = ty; g.p[2] = him.z + 1.20f; g.axis[0] = 0f; g.axis[1] = 0f; g.axis[2] = 1f; val n = max(0.01f, hypot(tx - me.x, ty - me.y)); val q = if (right) -1f else 1f; g.back[0] = -ms * q; g.back[1] = mc * q; g.back[2] = 0f; if (n > 0.01f) ortho(g)
            if (right) a.right = g else a.left = g; a.reach = 0.45f; a.lean = 0.06f
        }
    }
    private val w3 = FloatArray(3); private val f3 = FloatArray(3)
    /** my hand on the outside of the real wrist, come up to from behind and not through the arm or the back */
    private fun onWrist(g: Grip, his: BodyPose, h: Int, e: Float, c: Float, s: Float, busy: Float) {
        his.joint(his.rig.hand[h], w3); his.joint(his.rig.fore[h], f3); var dx = w3[0] - f3[0]; var dy = w3[1] - f3[1]; var dz = w3[2] - f3[2]; val n = max(0.05f, sqrt(dx * dx + dy * dy + dz * dz)); dx /= n; dy /= n; dz /= n
        var ox = -c - s * e * 0.8f; var oy = -s + c * e * 0.8f; var oz = 0f; val d = ox * dx + oy * dy; ox -= dx * d; oy -= dy * d; oz -= dz * d; val m = max(0.05f, sqrt(ox * ox + oy * oy + oz * oz)); ox /= m; oy /= m; oz /= m
        val k = OFF + busy; val far = 0.17f * (1f - (t / 0.75f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }) + 0.12f * ((t - 2.45f) / 0.4f).coerceIn(0f, 1f)
        g.p[0] = w3[0] - dx * 0.03f + ox * k - c * far; g.p[1] = w3[1] - dy * 0.03f + oy * k - s * far; g.p[2] = w3[2] - dz * 0.03f + oz * k
        for (i in 0 until 10) { if (his.inBody(g.p, 0.03f) <= 0.002f) break; g.p[0] -= c * 0.02f; g.p[1] -= s * 0.02f }
    }
    private fun ortho(g: Grip) { val b = g.back; val a = g.axis; val d = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; for (i in 0..2) b[i] -= a[i] * d; val n = sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2]); for (i in 0..2) b[i] /= n }

    companion object {
        /** how near you stand to put them on; where you stand while they come over; where they stop before the bench, and sit */
        const val NEAR = 0.66f; const val HX = -1.55f; const val HY = -0.12f; const val STOP = -2.50f; const val BY = 0.50f; const val SEAT_X = -2.95f
        /** the wrists behind the back: how far back of the hips, how high over the feet */
        const val BACK = 0.185f; /** from the middle of a wrist to the palm on it */ const val OFF = 0.05f; const val UP = 1.03f
        /** hands behind the back, wrists together, into [l] and [r], for somebody posed as [a] says and standing as [at] is */
        fun behind(a: Act, l: Grip, r: Grip, on: Boolean, at: BodyPose?) {
            if (!on) { a.left = null; a.right = null; return }
            val yaw = at?.yaw ?: a.yaw; val x = at?.x ?: a.x; val y = at?.y ?: a.y; val c = cos(yaw); val s = sin(yaw); val sit = a.body == Act.Body.SIT; val z = if (sit) a.z + 0.13f else a.z + UP - 0.5f * a.bend * 0.3f; val k = if (sit) 0.175f else BACK
            for (h in 0..1) { val g = if (h == 0) l else r; val e = if (h == 0) 1f else -1f; g.p[0] = x - c * k - s * e * 0.055f; g.p[1] = y - s * k + c * e * 0.055f; g.p[2] = z
                g.back[0] = c * 0.80f - (-s) * e * 0.6f; g.back[1] = s * 0.80f - c * e * 0.6f; g.back[2] = 0f; val ax = -s * -e; val ay = c * -e; g.axis[0] = ax; g.axis[1] = ay; g.axis[2] = 0f
                val d = g.axis[0] * g.back[0] + g.axis[1] * g.back[1]; g.axis[0] -= g.back[0] * d; g.axis[1] -= g.back[1] * d; val n = hypot(g.axis[0], g.axis[1]); g.axis[0] /= n; g.axis[1] /= n }
            a.left = l; a.right = r
        }
    }
}
