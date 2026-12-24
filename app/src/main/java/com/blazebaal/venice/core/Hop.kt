// From one boat to the other, for whoever runs away: to the side, over - a step where they lie rail to rail, a jump where there is water
// between them, a climb where the other is higher - down with his weight, and to the wheel. One in a while the jump is short: into the
// water, and out again up her side. As in core/Arrest all of it follows from how long ago he set off. Mixamo's recordings. Pure.
// Everything in the frame of the boat he leaves.
package com.blazebaal.venice.core

import kotlin.math.*

class Hop(val how: Int) {
    enum class Step { SIDE, OVER, LAND, FALL, SWIM, CLIMB, UP, GO, SIT }
    private val steps = ArrayList<Pair<Step, Float>>().apply { add(Step.SIDE to 1.1f); when (how) { STEP -> add(Step.OVER to 2.1f); LEAP -> { add(Step.OVER to 0.98f); add(Step.LAND to 0.95f) }; HIGH -> { add(Step.CLIMB to 1.35f); add(Step.UP to 0.8f) }; else -> { add(Step.OVER to 0.62f); add(Step.FALL to 1.3f); add(Step.SWIM to 1.8f); add(Step.CLIMB to 1.35f); add(Step.UP to 0.8f) } }; add(Step.GO to 1.5f); add(Step.SIT to 1.1f) }
    private val starts = FloatArray(steps.size).also { var a = 0f; for (i in it.indices) { it[i] = a; a += steps[i].second } }; val length = steps.sumOf { it.second.toDouble() }.toFloat()
    /** he has left the first boat for good */ val over get() = step >= Step.LAND && step != Step.CLIMB || step == Step.OVER && k > 0.6f
    var step = Step.SIDE; private set; var k = 0f; private set; private var s = 0f; var splash = 0f; private set; val act = Act()
    private fun sm(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    private fun len(n: String) = Mocap.clip(n)?.seconds ?: 1f
    private fun clip(n: String, t: Float) { act.clip = Mocap.clip(n); act.clipT = t; act.clipLegs = 1f; act.clipBack = 1f; act.clipHead = 0.7f }
    /** [x], [y], [z] where he stood; [half], [rail] of this boat; [side] +1 the other on the left; [other] a place of hers (x, y, z) in this frame, [turn] where her bow points in it, [half2], [rail2], [floor2] hers; [seat] the wheel's seat there, or where he stands, ([drives]) */
    class Place(val x: Float, val y: Float, val z: Float, val half: Float, val rail: Float, val side: Float, val turn: Float, val half2: Float, val rail2: Float, val floor2: Float, val seat: FloatArray, val drives: Boolean, val other: (Float, Float, Float) -> FloatArray)
    fun pose(t: Float, p: Place, clock: Float) {
        var i = 0; while (i + 1 < steps.size && t >= starts[i + 1]) i++; step = steps[i].first; s = max(0f, t - starts[i]); k = (s / steps[i].second).coerceIn(0f, 1f); splash = 0f
        val a = act; a.left = null; a.right = null; a.bend = 0f; a.twist = 0f; a.lean = 0f; a.side = 0f; a.lookYaw = 0f; a.lookPitch = 0f; a.stand = null; a.reach = 0.25f; a.stance = 0.32f; a.stride = 0f; a.clip = null; a.clipLegs = 0f; a.clipBack = 0f; a.clipHead = 0f; a.clipMirror = false; a.clipLow = 0f; a.clipLean = 0f; a.clipSide = 0f; a.body = Act.Body.STAND
        val sd = p.side; val to = sd * PI.toFloat() / 2f; val c = cos(p.turn); val near = if (p.other(0f, 1f, 0f)[1] * sd < p.other(0f, -1f, 0f)[1] * sd) 1f else -1f          // which of her sides is towards us
        val x0 = p.x; val y0 = sd * (p.half - 0.38f); val lx = (x0 - p.other(0f, 0f, 0f)[0]) * c; val land = p.other(lx, near * (p.half2 - 0.42f), p.floor2); val edge = p.other(lx, near * p.half2, p.rail2)
        fun at(x: Float, y: Float, z: Float) { a.x = x; a.y = y; a.z = z }
        a.yaw = to
        when (step) {
            Step.SIDE -> { val g = sm(k); at(x0, p.y + (y0 - p.y) * g, p.z); a.yaw = Pilot.wrap(to * sm(k * 2.5f)); a.lookPitch = 0.25f * k }
            Step.OVER -> if (how == STEP) { val u = k; val g = u * 0.75f + sm(u) * 0.25f; val top = max(p.rail, p.rail2); at(x0 + (land[0] - x0) * g, y0 + (land[1] - y0) * g, 0f)
                    if (u < 0.56f) { val q = u / 0.56f; clip("f_up", 0.08f + q * 1.24f); a.z = p.z + (top - p.z) * q } else { val q = (u - 0.56f) / 0.44f; clip("f_walk", 0.10f + q * 0.62f); a.z = top + (land[2] - top) * sm((q - 0.12f) / 0.5f); a.bend = 0.14f * sin(PI.toFloat() * ((q - 0.5f) / 0.5f).coerceIn(0f, 1f)) } }
                else { // the run-up on the spot of the recording, then off the rail: from the take-off on he flies
                    val c1 = len("f_leap"); val q = s / (if (how == MISS) 0.62f else 0.98f); clip("f_leap", (0.25f + 0.75f * (s / 0.98f).coerceIn(0f, 1f)) * c1); val fly = sm((q - 0.22f) / 0.78f); val ex = if (how == MISS) edge[0] else land[0]; val ey = if (how == MISS) (sd * p.half + edge[1]) / 2f + sd * 0.05f else land[1]
                    val top = max(p.rail, p.rail2) + 0.12f; val h = 4f * fly * (1f - fly); val endZ = if (how == MISS) 0.25f else land[2]; at(x0 + (ex - x0) * fly, y0 + (ey - y0) * fly, p.z + (endZ - p.z) * fly + (top - min(p.z, endZ)) * h * 0.55f - 0.80f * sm((s / 0.98f - 0.55f) / 0.45f)) }
            Step.LAND -> { val d = len("f_cstand"); clip("f_cstand", (0.28f + 0.47f * k) * d); at(land[0], land[1] + sd * 0.12f * sm(k), land[2]) }
            Step.FALL -> { val y = (sd * p.half + edge[1]) / 2f + sd * 0.05f; clip("f_tread", clock * 1.6f); at(edge[0], y, 0.10f - 1.95f * sm(s / 0.45f) + 0.43f * sm((s - 0.45f) / 0.8f)); if (s in 0.12f..0.35f) splash = 1f }
            Step.SWIM -> { val y = (sd * p.half + edge[1]) / 2f + sd * 0.05f; clip("f_tread", clock); at(edge[0], y, -1.42f) }
            Step.CLIMB -> { val q = k; val y = if (how == HIGH) y0 else (sd * p.half + edge[1]) / 2f + sd * 0.05f; val z = if (how == HIGH) p.z - 0.05f else -0.95f; clip("f_climb", q * len("f_climb")); val e = sm(q * 1.2f - 0.2f); at(x0 + (land[0] - x0) * e, y + (land[1] - y) * e, z + (land[2] - 0.19f - z) * q + 0.10f * sin(PI.toFloat() * q)) }
            Step.UP -> { val d = len("f_cstand"); clip("f_cstand", (0.30f + 0.45f * k) * d); at(land[0], land[1], land[2]) }
            Step.GO -> { val e = goal(p); val g = sm(k) * 0.4f + k * 0.6f; at(land[0] + (e[0] - land[0]) * g, land[1] + (e[1] - land[1]) * g, land[2]); val w = atan2(e[1] - land[1], e[0] - land[0]); a.yaw = Pilot.wrap(to + Pilot.wrap(w - to) * sm(k * 4f)); val f = Pilot.wrap(p.turn - a.yaw); a.yaw = Pilot.wrap(a.yaw + f * sm((k - 0.72f) / 0.28f)) }
            Step.SIT -> { val e = goal(p); at(e[0], e[1], land[2]); a.yaw = p.turn; if (p.drives) clip("f_sitdown", (0.25f + 0.73f * k) * len("f_sitdown")) }
        }
    }
    private fun goal(p: Place) = if (p.drives) p.other(p.seat[0] + 0.40f, p.seat[1], p.floor2) else p.other(p.seat[0], p.seat[1], p.floor2)
    companion object { const val STEP = 0; const val LEAP = 1; const val HIGH = 2; const val MISS = 3; /** the water between the two rails for each */ fun gap(how: Int) = when (how) { STEP -> 0.22f; HIGH -> 0.18f; LEAP -> 0.85f; else -> 1.15f } }
}
