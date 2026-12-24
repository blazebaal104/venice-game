// From the wheel of the police launch to the people on the quay, and back: she glides alongside, you get up and go out to the rail, the lines go
// round a bricola or through a ring, you step over onto the stones and walk up to whoever you want to speak to, round the others. On the way back
// the same in reverse, down to your hands on the wheel. Pure, in the launch's own frame as she lies there (x ahead, y to port, z up):
// jobs/SceneRun drives it, render/SceneArt gives it a body and you its eyes.
package com.blazebaal.venice.core

import kotlin.math.*

class GoAshore(val at: CallPoint, private val pave: Paving, private val berth: Berth, x: Float, y: Float, h: Float, v: Float, posts: List<FloatArray>, /** the launch's own height over the map's zero */ private val lie: Float = 0f) {
    /** where she lies: x, y, heading; [side] +1 the quay to port; where your foot comes down (world), how far from her middle the edge is */
    class Berth(val x: Float, val y: Float, val h: Float, val side: Float, val footX: Float, val footY: Float, val z: Float, val edge: Float, /** the edge's own way out to the water */ val nx: Float, val ny: Float)
    enum class Step { /** alongside */ GLIDE, /** from the seat to the rail */ OUT, /** the lines */ TIE, OVER, /** on the quay, as long as you like */ ASHORE, /** to the edge */ BACK, HOP, UNTIE, /** to the wheel */ IN, CAST, DONE }
    @Volatile var step = Step.GLIDE; private set
    var t = 0f; private set
    val side = berth.side; private val c = cos(berth.h); private val s = sin(berth.h); private val nx = berth.nx; private val ny = berth.ny
    /** where the launch is held now */ var bx = x; private set; var by = y; private set; var bh = h; private set
    private val fx = x; private val fy = y; private val fh = h; private val time = Mooring.glideTime(x, y, berth.x, berth.y, v)
    /** the lines: thrown 0..1, their ends (x y z twice, world), which of them is round a post */ var line = 0f; private set
    val lines = Mooring.lines(berth.x + c * CLEAT, berth.y + s * CLEAT, berth.x - c * CLEAT, berth.y - s * CLEAT, berth.x - nx * berth.edge, berth.y - ny * berth.edge, nx, ny, berth.z, posts)
    val posted = BooleanArray(2) { i -> posts.any { hypot(it[0] - lines[i * 3], it[1] - lines[i * 3 + 1]) < 0.05f } }
    val helm = HelmWalk(); val walk = Boarding(); private val hand = Grip(FloatArray(3), floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 0f, 1f), 0.018f)
    private val floor = berth.z - lie; private val foot = local(berth.footX, berth.footY)
    /** who you look at (this frame: x y z), NaN nobody */ val face = floatArrayOf(Float.NaN, 0f, 0f)
    private var own: Decks? = null; private var clock = 0f; @Volatile var tied = false; private set
    /** 0 the launch carries you (she rocks) .. 1 the quay does */ var ground = 0f; private set
    val held get() = step != Step.DONE; val ashore get() = step == Step.ASHORE; val still get() = step == Step.ASHORE && !walk.walking
    fun local(x: Float, y: Float): FloatArray { val dx = x - berth.x; val dy = y - berth.y; return floatArrayOf(dx * c + dy * s, -dx * s + dy * c) }
    fun world(x: Float, y: Float) = floatArrayOf(berth.x + x * c - y * s, berth.y + x * s + y * c)
    /** you, on the map: x y z yaw */ fun you(): FloatArray { val p = world(walk.x, walk.y); return floatArrayOf(p[0], p[1], walk.z + lie, walk.yaw + berth.h) }
    /** the launch's frame lying still: column major */ fun frame(m: FloatArray) { m.fill(0f); m[0] = c; m[1] = s; m[4] = -s; m[5] = c; m[10] = 1f; m[12] = berth.x; m[13] = berth.y; m[14] = lie; m[15] = 1f }
    val heading get() = berth.h
    /** core/Custody moves you now: behind somebody in handcuffs */ var led = false
    /** on your own feet again where you are now */ fun stand() { led = false; face[0] = Float.NaN; if (walk.y * side < berth.edge) walk.land(foot[0], foot[1], floor, side * PI.toFloat() / 2f) }
    private fun go(n: Step) { step = n; t = 0f }

    /** one frame; how you hold yourself into [a]; [deck]: your own launch's, null: not read yet */
    fun update(dt: Float, a: Act, deck: Decks? = null) {
        if (dt <= 0f || step == Step.DONE) return; t += dt; clock += dt; if (deck != null) own = deck
        when (step) {
            Step.GLIDE -> { val k = (t / time).coerceIn(0f, 1f); val o = FloatArray(3); Mooring.glide(k, fx, fy, fh, berth.x, berth.y, berth.h, nx, ny, o); bx = o[0]; by = o[1]; bh = o[2]; if (k >= 1f) { helm.out(side); go(Step.OUT) } }
            Step.CAST -> { val o = Mooring.pushOff((t / Mooring.PUSH_S).coerceIn(0f, 1f)); bx = berth.x + nx * o[0]; by = berth.y + ny * o[0]; bh = berth.h - side * o[1]; if (t > Mooring.PUSH_S) { go(Step.DONE); return } }
            else -> { val w = Mooring.sway(clock); val k = min(1f, (if (step == Step.OUT) t else 9f) / 1.5f); bx = berth.x + nx * w[0] * k; by = berth.y + ny * w[0] * k; bh = berth.h + w[1] * k }
        }
        when (step) {
            Step.GLIDE, Step.CAST -> { sit(a); helm.update(dt, a) }
            Step.OUT -> { helm.update(dt, a); if (helm.step == HelmWalk.Step.RAIL) { walk.reset(HelmWalk.RAIL_X, side * HelmWalk.RAIL_Y, Boarding.SOLE, side * PI.toFloat() / 2f); go(Step.TIE) } }
            Step.TIE -> { helm.update(dt, a); line = min(1f, t / TIE_S); throwing(a, line); if (t > TIE_S + 0.35f) { tied = true; over(); go(Step.OVER) } }
            Step.UNTIE -> { helm.update(dt, a); line = 1f - min(1f, t / 0.8f); throwing(a, 1f - line); if (t > 1.1f) { tied = false; helm.home(walk.x, walk.y, walk.yaw); go(Step.IN) } }
            Step.IN -> { helm.update(dt, a); if (!helm.away) go(Step.CAST) }
            else -> { helm.update(dt, a); if (!led) walk.update(dt, face[0], face[1]); walk.pose(a, null, hand); a.ground = steps
                if (step == Step.OVER && !walk.walking && !walk.hopping && t > 0.5f) go(Step.ASHORE)
                if (step == Step.BACK && !walk.walking) { if (walk.back(side)) { go(Step.HOP) } }
                if (step == Step.HOP && !walk.walking && t > 1f) { face[0] = Float.NaN; go(Step.UNTIE) } }
        }
        // whose floor it is you stand on
        val y = abs(walk.y); val e = berth.edge; ground = if (step in Step.OVER..Step.HOP) ((y - (e - 0.35f)) / 0.55f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) } else 0f
    }
    private val steps: (Float, Float) -> Float = { x, y -> if (step in Step.OVER..Step.HOP && y * side > berth.edge - 0.02f) floor else Boarding.SOLE }
    /** the coil swung back, then out over the rail */
    private fun throwing(a: Act, k: Float) { walk.pose(a, null, hand); a.x = HelmWalk.RAIL_X; a.y = side * HelmWalk.RAIL_Y; a.z = Boarding.SOLE; a.yaw = side * PI.toFloat() / 2f; a.bend = 0.10f; a.stance = 0.34f; a.ground = null
        val q = sin(k * PI.toFloat()); hand.p[0] = -1.72f; hand.p[1] = side * (0.78f + 0.42f * k); hand.p[2] = 1.18f + 0.45f * q; hand.back[0] = 0f; hand.back[1] = 0f; hand.back[2] = 1f; hand.axis[0] = 1f; hand.axis[1] = 0f; hand.axis[2] = 0f; a.right = hand }
    private fun sit(a: Act) { val q = HelmWalk.SEAT; a.body = Act.Body.SIT; a.x = q[0]; a.y = q[1]; a.z = q[2]; a.seat = q[2] - Boarding.SOLE; a.yaw = 0f; a.left = null; a.right = null; a.bend = 0.10f; a.twist = 0f; a.lean = 0f; a.side = 0f; a.lookYaw = 0f; a.lookPitch = 0.1f; a.stance = 0.26f; a.ground = null; a.clip = null; a.clipLegs = 0f; a.clipBack = 0f }
    private fun over() { val y = side * berth.edge; walk.visit(Boarding.Place.MIDDLE, listOf(floatArrayOf(HelmWalk.RAIL_X, y + side * 0.10f, floor), floatArrayOf(foot[0], foot[1], floor)), side, own) }

    /** where one stands to speak to somebody at ([x], [y]) who faces [yaw] (world); the others at [who] */
    fun spot(x: Float, y: Float, yaw: Float, who: List<FloatArray>): FloatArray? {
        val me = you(); var best: FloatArray? = null; var top = -9e9f
        for (r in floatArrayOf(1.15f, 0.95f, 1.4f)) for (i in 0 until 24) { val a = i * PI.toFloat() / 12f; val px = x + cos(a) * r; val py = y + sin(a) * r; if (!pave.free(px, py)) continue; val d = who.minOfOrNull { hypot(it[0] - px, it[1] - py) } ?: 9f; if (d < 0.72f) continue
            val v = cos(a - yaw) * 0.8f - hypot(px - me[0], py - me[1]) * 0.25f + min(d, 1.4f) * 0.5f - (if (r == 1.15f) 0f else 0.4f); if (v > top) { top = v; best = floatArrayOf(px, py) } }
        return best
    }
    /** walk up to somebody at ([x], [y], [z]); false: no way there */
    fun to(x: Float, y: Float, z: Float, yaw: Float, who: List<FloatArray>): Boolean {
        if (step != Step.ASHORE) return false; val q = local(x, y); face[0] = q[0]; face[1] = q[1]; face[2] = z - lie; val me = you(); if (hypot(me[0] - x, me[1] - y) < 1.5f && who.none { hypot(it[0] - me[0], it[1] - me[1]) < 0.6f }) return true
        val rest = who.filter { hypot(it[0] - x, it[1] - y) > 0.1f }; val g = spot(x, y, yaw, rest); return g != null && along(g[0], g[1], who) || along(x, y, who, true)
    }
    /** to a place on the quay (world) */
    fun along(x: Float, y: Float, who: List<FloatArray>, short: Boolean = false): Boolean { if (step != Step.ASHORE && step != Step.BACK) return false; val me = you(); var w = pave.way(me[0], me[1], x, y, who, short) ?: return false
        if (short) { // up to them, not into them
            val o = ArrayList<FloatArray>(); var px = me[0]; var py = me[1]; for (q in w) { val l = hypot(q[0] - px, q[1] - py); var k = 0f; while (k < l && hypot(px + (q[0] - px) * k / l - x, py + (q[1] - py) * k / l - y) > 0.95f) k += 0.05f; if (k < l) { o.add(floatArrayOf(px + (q[0] - px) * k / l, py + (q[1] - py) * k / l, q[2])); break }; o.add(q); px = q[0]; py = q[1] }; w = o }
        walk.walk(Boarding.Place.MIDDLE, w.map { val p = local(it[0], it[1]); floatArrayOf(p[0], p[1], it[2] - lie) }); return true }
    /** aboard again: back to where you stepped ashore, over, the lines, the wheel */
    fun leave(who: List<FloatArray>) { if (step != Step.ASHORE || led) return; go(Step.BACK); face[0] = Float.NaN; if (!along(berth.footX, berth.footY, who)) if (!along(berth.footX, berth.footY, emptyList())) walk.walk(Boarding.Place.MIDDLE, listOf(floatArrayOf(foot[0], foot[1], floor))) }
    /** the way from ([x], [y]) (world) to where one steps aboard, in this frame */
    fun edgeFrom(x: Float, y: Float, who: List<FloatArray>): List<FloatArray> = (pave.way(x, y, berth.footX, berth.footY, who) ?: listOf(floatArrayOf(berth.footX, berth.footY, berth.z))).map { val p = local(it[0], it[1]); floatArrayOf(p[0], p[1], it[2] - lie) }
    /** what is left of the way there, or back, at once (the picture is black) */
    fun skip() { when (step) {
        Step.GLIDE, Step.OUT, Step.TIE, Step.OVER -> { helm.atRail(side); walk.reset(HelmWalk.RAIL_X, side * HelmWalk.RAIL_Y, Boarding.SOLE, side * PI.toFloat() / 2f); over(); walk.land(foot[0], foot[1], floor, side * PI.toFloat() / 2f); line = 1f; tied = true; bx = berth.x; by = berth.y; bh = berth.h; go(Step.ASHORE) }
        Step.BACK, Step.HOP, Step.UNTIE, Step.IN -> { helm.reset(); walk.reset(HelmWalk.RAIL_X, side * HelmWalk.RAIL_Y, Boarding.SOLE, 0f); line = 0f; tied = false; go(Step.CAST) }
        else -> { } } }
    /** where you look (this frame) from eyes at height [ez], into [o] */
    fun gaze(a: Act, ez: Float, o: FloatArray) { if (step == Step.GLIDE || step == Step.CAST) { o[0] = 1f; o[1] = 0f; o[2] = -0.08f } else if (step == Step.OUT || step == Step.IN) helm.gaze(a, o) else if (step == Step.TIE || step == Step.UNTIE) { o[0] = 0.05f; o[1] = side; o[2] = -0.30f } else if (face[0].isNaN()) walk.gaze(walk.x + cos(walk.yaw) * 3f, walk.y + sin(walk.yaw) * 3f, ez - 0.35f, ez, o) else walk.gaze(face[0], face[1], face[2], ez, o) }

    companion object {
        /** the tests: why not */ val why = HashMap<String, Int>(); private fun no(w: String) { if (dbg) why[w] = (why[w] ?: 0) + 1 }; var dbg = false
        /** the cleats fore and aft */ const val CLEAT = 3.7f; const val TIE_S = 1.1f; /** half her beam and the fenders */ const val HALF = 1.45f
        /** a berth at [p] for a launch that points along [h]: your foot comes down where nobody of [who] stands, she lies clear of [boats] (x y heading half length) and of every wall; null: none */
        fun berth(world: WorldMap, pave: Paving, p: CallPoint, h: Float, who: List<FloatArray>, boats: List<FloatArray> = emptyList(), /** how far along the quay it may be, in steps of 0.4 m */ reach: Int = 14): Berth? {
            // the edge as it really runs: how far out it is, every 0.4 m along
            val ax = -p.ny; val ay = p.nx; val SPAN = reach + 12; val n = 2 * SPAN + 1; val e = FloatArray(n) { i -> val o = (i - SPAN) * 0.4f; var r = Float.NaN; var d = 3f; while (d > -3f) { if (!pave.height(p.x + ax * o + p.nx * d, p.y + ay * o + p.ny * d).isNaN()) { r = d; break }; d -= 0.1f }; r }
            var best: Berth? = null; var top = -9e9f
            for (m in SPAN - reach..SPAN + reach) for (f in 0..1) { // [m]: the middle of the hull; [f]: which way she points
                var k = 0; var so = 0f; var se = 0f; var soo = 0f; var soe = 0f; for (i in m - 11..m + 11) { if (e[i].isNaN()) continue; val o = (i - m) * 0.4f; k++; so += o; se += e[i]; soo += o * o; soe += o * e[i] }; if (k < 14) { no("edge"); continue }
                val b = (k * soe - so * se) / max(1e-3f, k * soo - so * so); val a = (se - b * so) / k; if (abs(b) > 0.6f) { no("bent"); continue }; var most = -9f; for (i in m - 11..m + 11) if (!e[i].isNaN()) most = max(most, e[i] - a - b * (i - m) * 0.4f)
                // along the line: tangent and the normal out to the water
                val l = sqrt(1f + b * b); var hx = (ax + p.nx * b) / l; var hy = (ay + p.ny * b) / l; val nx = (p.nx - ax * b) / l; val ny = (p.ny - ay * b) / l; if (f == 1) { hx = -hx; hy = -hy }; if (hx * cos(h) + hy * sin(h) < 0f) continue
                val side = if (-hy * -nx + hx * -ny > 0f) 1f else -1f; val lx = p.x + ax * (m - SPAN) * 0.4f + p.nx * a; val ly = p.y + ay * (m - SPAN) * 0.4f + p.ny * a; val rx = lx + hx * HelmWalk.RAIL_X; val ry = ly + hy * HelmWalk.RAIL_X
                var d0 = Float.NaN; var d = 1.6f; while (d > -1.6f) { if (!pave.height(rx + nx * d, ry + ny * d).isNaN()) { d0 = d; break }; d -= 0.1f }; if (d0.isNaN()) { no("step"); continue }
                val gx = rx + nx * (d0 - 0.50f); val gy = ry + ny * (d0 - 0.50f); val z = pave.height(gx, gy); if (z.isNaN() || !pave.free(gx - nx * 0.25f, gy - ny * 0.25f)) { no("foot"); continue }; val near = who.minOfOrNull { hypot(it[0] - gx, it[1] - gy) } ?: 9f; if (near < 0.80f) { no("people"); continue }
                for (more in floatArrayOf(0f, 0.2f, 0.4f, 0.6f)) { val out = HALF + max(0f, most) * 0.6f + more; if (out - d0 > 2.1f) { no("far"); break }; val mx = lx + nx * out; val my = ly + ny * out; var room = true; var u = -4.4f
                    while (u <= 4.7f && room) { for (w in floatArrayOf(-1.2f, 0f, 1.2f)) { val q = if (u > 3.4f) w * 0.45f else w; val qx = mx + hx * u + nx * q; val qy = my + hy * u + ny * q; if (world.solid(qx, qy) > 0.45f || !pave.height(qx, qy).isNaN()) { room = false; no("land"); break } }; u += 0.7f }
                    if (room && boats.any { q -> val dx = q[0] - mx; val dy = q[1] - my; abs(dx * hx + dy * hy) < 4.7f + q[3] && abs(-dx * hy + dy * hx) < 2.4f }) { room = false; no("boat") }; if (!room) continue
                    val v = min(near, 2f) * 0.5f - hypot(gx - p.x, gy - p.y) * 0.3f - (out - d0 - HALF) * 2f; if (v > top) { top = v; best = Berth(mx, my, atan2(hy, hx), side, gx, gy, z, out - d0, nx, ny) }; break } }
            return best
        }
    }
}
