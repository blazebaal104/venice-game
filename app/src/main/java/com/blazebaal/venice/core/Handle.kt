// What a check is done with, handled for real on the other boat: the papers go from their pocket to their hand, to yours, and back;
// the breath tester comes off your belt, they blow, you read the number; the outboard's cowling is unlatched, lifted off, stood on
// the deck beside you, and goes back on. It says where each thing is and what both people's hands do, second by second, by the
// clock of the check itself (core/PatrolCheck: doing, doingT). Pure, in your launch's frame.
package com.blazebaal.venice.core

import kotlin.math.*

class Handle {
    enum class Where { NONE, THEIRS, YOURS }
    var papers = Where.NONE; private set
    var tester = Where.NONE; private set
    /** the cowling lies off its engine: its own origin x, y, z and the way it points; null: where it belongs */
    var cowl: FloatArray? = null; private set
    var act: PatrolCheck.Act? = null; private set
    var t = 0f; private set
    /** seconds since it was finished, your hands still busy */
    private var after = 0f
    val busy get() = act != null
    /** what the tester shows: not yet, or the number it found */
    var reading = Float.NaN; private set
    enum class Ev { PAPER, BLOW, BEEP, LATCH, DOWN }
    val events = ArrayList<Ev>()
    private val r = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.012f, Grip.Kind.PINCH, slips = false)
    private val r2 = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.022f, slips = false)
    private val cl = Grip(FloatArray(3), floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), 0.02f, Grip.Kind.HOOK, slips = false); private val cr = Grip(FloatArray(3), floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), 0.02f, Grip.Kind.HOOK, slips = false)
    // ---- the engine, when there is one within reach
    private var home = FloatArray(4); private var scale = 1f; private var down = FloatArray(4); private var reach = false; private val now = FloatArray(4)

    fun reset() { act = null; papers = Where.NONE; tester = Where.NONE; cowl = null; t = 0f; after = 0f; events.clear(); reach = false; reading = Float.NaN }
    /** the engine you are at: the cowling's origin [x], [y], [z], its [yaw] and size, and the free piece of deck beside you ([dx], [dy], [dz]) */
    fun engine(x: Float, y: Float, z: Float, yaw: Float, size: Float, dx: Float, dy: Float, dz: Float) { home = floatArrayOf(x, y, z, yaw); scale = size; down = floatArrayOf(dx, dy, dz, yaw); reach = true }
    val hasEngine get() = reach

    /** one frame. [doing], [at]: what the check is at and how far; [number]: what the tester will say, NaN: nothing */
    fun update(dt: Float, doing: PatrolCheck.Act?, at: Float, number: Float) {
        if (doing != null && (doing == PatrolCheck.Act.DOCUMENTS || doing == PatrolCheck.Act.BREATH || doing == PatrolCheck.Act.ENGINE && reach)) { if (act != doing) { val e = reach; val h = home; val d = down; reset(); reach = e; home = h; down = d; act = doing }; val b = t; t = at; marks(b, t) }
        else if (act != null) {
            after += dt; if (act == PatrolCheck.Act.BREATH) { reading = number; if (after - dt <= 0f && !number.isNaN()) events.add(Ev.BEEP) }
            val s = when (act) { PatrolCheck.Act.BREATH -> 2.6f; PatrolCheck.Act.DOCUMENTS -> 0.7f; else -> 0.1f }; if (act == PatrolCheck.Act.DOCUMENTS) papers = if (after < 0.45f) Where.THEIRS else Where.NONE; if (act == PatrolCheck.Act.BREATH && after > 2.1f) tester = Where.NONE; if (after > s) reset()
        }
        when (act) {
            PatrolCheck.Act.DOCUMENTS -> if (after == 0f) papers = if (t < 1.05f) Where.NONE else if (t < TAKE) Where.THEIRS else if (t < GIVE) Where.YOURS else Where.THEIRS
            PatrolCheck.Act.BREATH -> if (after == 0f) tester = if (t < 0.5f) Where.NONE else if (t < 1.45f) Where.YOURS else if (t < 6.05f) Where.THEIRS else Where.YOURS
            PatrolCheck.Act.ENGINE -> cowl = if (after > 0f || t < LIFT || t > SHUT) null else now.also { place(it) }
            else -> { }
        }
    }
    private fun marks(a: Float, b: Float) { fun on(x: Float, e: Ev) { if (a < x && b >= x) events.add(e) }
        when (act) { PatrolCheck.Act.DOCUMENTS -> { on(TAKE, Ev.PAPER); on(3.0f, Ev.PAPER); on(GIVE, Ev.PAPER) }; PatrolCheck.Act.BREATH -> { on(1.0f, Ev.BEEP); on(2.4f, Ev.BLOW) }; PatrolCheck.Act.ENGINE -> { on(LIFT - 0.15f, Ev.LATCH); on(DOWN, Ev.DOWN); on(SHUT, Ev.LATCH) }; else -> { } } }
    /** off, over to the deck and down on it, and the same way back: up first, clear of the engine, then across */
    private fun place(o: FloatArray) {
        val k = if (t < 4f) s((t - LIFT) / (DOWN - LIFT)) else 1f - s((t - UP) / (SHUT - UP)); val up = s(k / 0.42f); val go = s((k - 0.30f) / 0.70f); val top = max(home[2] + 0.40f * scale, down[2] + 0.35f)
        o[0] = home[0] + (down[0] - home[0]) * go; o[1] = home[1] + (down[1] - home[1]) * go; o[2] = if (k < 0.62f) home[2] + (top - home[2]) * up else top + (down[2] - top) * s((k - 0.62f) / 0.38f); o[3] = home[3]
    }
    private fun s(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3f - 2f * c) }

    /** where a thing passes from hand to hand: between you ([me]) and somebody whose feet are at ([x], [y], [z]) */
    private fun pass(me: Boarding, x: Float, y: Float, z: Float, o: FloatArray) { val dx = me.x - x; val dy = me.y - y; val d = max(0.05f, hypot(dx, dy)); val k = (d * 0.54f).coerceIn(0.30f, 0.52f); o[0] = x + dx / d * k; o[1] = y + dy / d * k; o[2] = (z + me.z) / 2f + 1.22f }
    private val mid = FloatArray(3); private var dip = 0.10f
    /** your hands, over what [Boarding.pose] says; ([x], [y], [z]): their feet, [eye]: how high your eyes are over yours */
    fun yours(a: Act, me: Boarding, x: Float, y: Float, z: Float): Boolean {
        val c = cos(me.yaw); val q = sin(me.yaw)
        fun put(g: Grip, f: Float, l: Float, u: Float) { g.p[0] = me.x + c * f - q * l; g.p[1] = me.y + q * f + c * l; g.p[2] = me.z + u; g.back[0] = q; g.back[1] = -c; g.back[2] = 0f; g.axis[0] = 0f; g.axis[1] = 0f; g.axis[2] = 1f }
        fun over(g: Grip, k: Float) { pass(me, x, y, z, mid); val dx = me.x - x; val dy = me.y - y; val d = max(0.05f, hypot(dx, dy)); val w = s(k); val o = floatArrayOf(mid[0] + dx / d * 0.05f, mid[1] + dy / d * 0.05f, mid[2]); for (i in 0..2) g.p[i] += (o[i] - g.p[i]) * w }
        when (act) {
            PatrolCheck.Act.DOCUMENTS -> { a.right = null; if (after > 0f || t < 1.35f) return true; put(r, 0.36f, -0.08f, 1.16f); over(r, if (t < 3f) 1f - (t - TAKE - 0.05f) / 0.55f else (t - 3.55f) / 0.55f); a.right = r; a.reach = 0.55f; a.lookPitch = if (papers == Where.YOURS) 0.42f else 0.16f; return true }
            PatrolCheck.Act.BREATH -> {
                a.right = null; a.lookPitch = 0.08f
                val belt = if (after > 0f) s((after - 1.4f) / 0.6f) else if (t < 0.6f) 1f else 1f - s((t - 0.6f) / 0.5f)
                if (after > 2.2f || t in 1.75f..5.35f && after == 0f) return true
                if (after == 0f && t < 5.35f) { put(r2, 0.36f, -0.10f, 1.20f); over(r2, (t - 0.7f) / 0.5f) } else { put(r2, 0.36f, -0.06f, 1.26f); over(r2, if (after > 0f) 0f else 1f - (t - 6.1f) / 0.5f); if (tester == Where.YOURS) a.lookPitch = 0.36f }
                if (belt > 0f) { val b = floatArrayOf(me.x + c * 0.06f + q * 0.25f, me.y + q * 0.06f - c * 0.25f, me.z + 1.00f); for (i in 0..2) r2.p[i] += (b[i] - r2.p[i]) * belt; if (belt > 0.5f) a.lookPitch = 0.3f }
                a.right = r2; a.reach = 0.45f; return true
            }
            PatrolCheck.Act.ENGINE -> {
                if (after > 0f) return true
                // both hands under its lower edge; while it stands on the deck, one on the engine and the eyes in it
                val look = t in DOWN + 0.25f..UP - 0.35f; val o = cowl ?: home; val hc = cos(o[3]); val hs = sin(o[3]); a.reach = 0.42f; val low0 = home[2] + EDGE_Z * scale - me.z < 0.36f; val hz = (if (look) home[2] + 0.62f * scale else o[2] + (if (low0) GRIP_Z else EDGE_Z) * scale) - me.z; dip += ((0.10f + (0.95f * (0.50f - hz)).coerceIn(0f, 0.38f)) - dip) * 0.12f; a.bend = dip; a.lookPitch = 0.55f
                val mx = o[0] - hc * EDGE_X * scale; val my = o[1] - hs * EDGE_X * scale
                if (!look && t > 0.35f && t < SHUT + 0.35f) {
                    // whichever side of it is on your left
                    val lx = -hs * EDGE_Y * scale; val ly = hc * EDGE_Y * scale; val left = if (-q * lx + c * ly > 0f) 1f else -1f
                    for (h in 0..1) { val g = if (h == 0) cl else cr; val e = if (h == 0) left else -left; g.p[0] = mx + lx * e; g.p[1] = my + ly * e; g.p[2] = o[2] + (if (home[2] + EDGE_Z * scale - me.z < 0.36f) GRIP_Z else EDGE_Z) * scale; val n = hypot(lx, ly); g.back[0] = lx * e / n; g.back[1] = ly * e / n; g.back[2] = 0f; val f = if (c * hc + q * hs > 0f) 1f else -1f; g.axis[0] = hc * f; g.axis[1] = hs * f; g.axis[2] = 0f }
                    // beside you and low it hangs from the nearer hand only
                    val low = cowl != null && hypot(o[0] - home[0], o[1] - home[1]) > 0.55f * hypot(down[0] - home[0], down[1] - home[1]); val dl = hypot(cl.p[0] - me.x + q * 0.2f, cl.p[1] - me.y - c * 0.2f); val dr = hypot(cr.p[0] - me.x - q * 0.2f, cr.p[1] - me.y + c * 0.2f)
                    a.left = if (low && dl > dr) null else cl; a.right = if (low && dr >= dl) null else cr
                } else if (look) { val w = t * 1.7f; put(r, 0.40f, -0.10f, 1.1f); r.p[0] = home[0] - cos(home[3]) * (0.26f + 0.05f * sin(w)) * scale; r.p[1] = home[1] - sin(home[3]) * (0.26f + 0.05f * sin(w)) * scale; r.p[2] = home[2] + (0.62f + 0.03f * sin(w * 1.3f)) * scale; r.back[0] = 0f; r.back[1] = 0f; r.back[2] = 1f; r.axis[0] = -q; r.axis[1] = c; r.axis[2] = 0f; a.right = r; a.left = null; a.lookPitch = 0.62f }
                return true
            }
            else -> return false
        }
    }
    /** their right hand, over what core/Demeanour says; [a]: them, in their own boat's frame; [at]: a point of your frame in theirs */
    fun theirs(a: Act, me: Boarding, x: Float, y: Float, z: Float, at: (Float, Float, Float) -> FloatArray) {
        val g = a.right ?: return
        val k = when (act) { PatrolCheck.Act.DOCUMENTS -> if (after > 0f) 1f - s(after / 0.4f) else s((t - 1.15f) / 0.6f); PatrolCheck.Act.BREATH -> if (after > 0f) 0f else if (t < 3f) s((t - 0.55f) / 0.45f) * (1f - s((t - 1.55f) / 0.6f)) else s((t - 5.4f) / 0.5f) * (1f - s((t - 6.3f) / 0.5f)); else -> 0f }
        if (k <= 0f) return
        pass(me, x, y, z, mid); val dx = me.x - x; val dy = me.y - y; val d = max(0.05f, hypot(dx, dy)); val o = at(mid[0] - dx / d * 0.03f, mid[1] - dy / d * 0.03f, mid[2]); for (i in 0..2) g.p[i] += (o[i] - g.p[i]) * k
    }
    /** the tester's three directions in a hand, for somebody facing ([fx], [fy]): [theirs]: at their mouth, its screen to you; else read. x (3), y (3), z (3) into [o] */
    fun hold(theirs: Boolean, fx: Float, fy: Float, o: FloatArray) {
        val up = theirs && act == PatrolCheck.Act.BREATH && t in 1.5f..5.9f; val c = if (theirs) (if (up) 0.88f else 0.94f) else 0.80f; val s = sqrt(1f - c * c); val e = if (theirs) 1f else -1f
        o[0] = fx * c * e; o[1] = fy * c * e; o[2] = s; o[3] = -fy * e; o[4] = fx * e; o[5] = 0f; o[6] = -fx * s * e; o[7] = -fy * s * e; o[8] = c
    }
    companion object {
        const val TAKE = 2.25f; const val GIVE = 4.15f
        /** the cowling: unlatched and up, on the deck, picked up again, shut */
        const val LIFT = 1.0f; const val DOWN = 2.9f; const val UP = 5.1f; const val SHUT = 7.0f
        /** its lower edge, in the outboard mesh's own measures (assets/dealer/outboard.mesh): how far back you hold it, half as wide, how high; where the mesh comes apart */
        const val EDGE_X = 0.30f; const val EDGE_Y = 0.235f; const val EDGE_Z = 0.425f; /** a low engine: by the handholds in its sides */ const val GRIP_Z = 0.70f; const val SEAM = 0.394f
        /** can you get your hands round that cowling from where you stand */
        fun within(me: Boarding, x: Float, y: Float, z: Float, yaw: Float, size: Float): Boolean { val d = hypot(x - cos(yaw) * EDGE_X * size - me.x, y - sin(yaw) * EDGE_X * size - me.y); val h = z + EDGE_Z * size - me.z; return h in 0.02f..1.35f && d < (if (h < 0.35f) 0.92f else 1.0f) }
        /** a free piece of deck to stand the cowling on, within reach of you and not in front of the engine at ([ex], [ey]): its x, y, z; null: none */
        fun beside(me: Boarding, ex: Float, ey: Float, deck: (Float, Float) -> Float): FloatArray? {
            val a = atan2(ey - me.y, ex - me.x); for (d in floatArrayOf(1.35f, -1.35f, 1.0f, -1.0f, 1.8f, -1.8f, 2.3f, -2.3f, 2.7f, -2.7f)) for (r in floatArrayOf(0.52f, 0.62f, 0.44f)) { val x = me.x + cos(a + d) * r; val y = me.y + sin(a + d) * r; val z = deck(x, y); if (z.isNaN() || abs(z - me.z) > 0.38f) continue
                var ok = true; for (u in -1..1) for (v in -1..1) { val h = deck(x + u * 0.13f, y + v * 0.11f); if (h.isNaN() || h > z + 0.08f || h < z - 0.12f) ok = false }; if (ok) return floatArrayOf(x, y, z) }
            return null
        }
        /** the outboard in two: the engine as it is with its cowling off, and the cowling */
        fun split(m: FloatArray, stride: Int): Pair<FloatArray, FloatArray> {
            val a = ArrayList<Int>(); val b = ArrayList<Int>(); for (f in 0 until m.size / stride / 3) { val o = f * 3 * stride; (if (min(m[o + 2], min(m[o + stride + 2], m[o + 2 * stride + 2])) >= SEAM) b else a).add(o) }
            fun of(l: List<Int>): FloatArray { val r = FloatArray(l.size * 3 * stride); for ((i, o) in l.withIndex()) m.copyInto(r, i * 3 * stride, o, o + 3 * stride); return r }
            return of(a) to of(b)
        }
    }
}
