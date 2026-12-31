// Stepping from your boat onto the one you stopped: where its deck can be walked on, the way from the rail to the person at the
// wheel (or the stern, or back to your own boat for the radio), and you going along it. Pure: render/PoliceScene gives it the
// hull and the two boats' places and draws you; the legs are core/BodyPose's.
package com.blazebaal.venice.core

import kotlin.math.*

/** what of a hull can be stood on, from its own shape: cells of [C] m, each with the height of the floor and whether a person fits over it */
class Decks(mesh: FloatArray, stride: Int, /** the room for a head a place must have, m: less in a cabin one stoops in; negative: a doorway, open whatever the mesh has there, its floor so high */ head: (Float, Float) -> Float = { _, _ -> 1.72f }) {
    /** the hull from above: middle x, y, half length, half beam */
    val box get() = floatArrayOf(x0 + nx * C / 2f, y0 + ny * C / 2f, nx * C / 2f, ny * C / 2f)
    private var x0 = 9e9f; private var y0 = 9e9f; val nx: Int; val ny: Int; private val floor: FloatArray; private val free: BooleanArray; /** all there is above each cell, for [sight] */ private val all: Array<FloatArray?>
    init {
        var x1 = -9e9f; var y1 = -9e9f; val n = mesh.size / stride; for (i in 0 until n) { val x = mesh[i * stride]; val y = mesh[i * stride + 1]; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
        if (n == 0) { x0 = 0f; x1 = 0f; y0 = 0f; y1 = 0f }
        nx = ((x1 - x0) / C).toInt() + 1; ny = ((y1 - y0) / C).toInt() + 1; floor = FloatArray(nx * ny) { Float.NaN }; free = BooleanArray(nx * ny); val hs = arrayOfNulls<ArrayList<Float>>(nx * ny)
        for (f in 0 until n / 3) {
            val o = f * 3 * stride; val b = o + stride; val c = b + stride
            val e = max(max(hypot(mesh[b] - mesh[o], mesh[b + 1] - mesh[o + 1], mesh[b + 2] - mesh[o + 2]), hypot(mesh[c] - mesh[o], mesh[c + 1] - mesh[o + 1], mesh[c + 2] - mesh[o + 2])), hypot(mesh[c] - mesh[b], mesh[c + 1] - mesh[b + 1], mesh[c + 2] - mesh[b + 2]))
            val k = (e / (C * 0.7f)).toInt() + 1
            for (i in 0..k) for (j in 0..k - i) { val u = i / k.toFloat(); val v = j / k.toFloat(); val w = 1f - u - v; val a = at(mesh[o] * w + mesh[b] * u + mesh[c] * v, mesh[o + 1] * w + mesh[b + 1] * u + mesh[c + 1] * v); if (a >= 0) (hs[a] ?: ArrayList<Float>().also { hs[a] = it }).add(mesh[o + 2] * w + mesh[b + 2] * u + mesh[c + 2] * v) }
        }
        all = Array(hs.size) { hs[it]?.toFloatArray() }
        for (a in hs.indices) { val l = hs[a] ?: continue; val z = l.filter { it <= STEP_UP }.maxOrNull() ?: continue; floor[a] = z; val up = head(x0 + (a % nx + 0.5f) * C, y0 + (a / nx + 0.5f) * C); if (up < 0f) { floor[a] = l.filter { it in 0.2f..0.5f }.maxOrNull() ?: -up; free[a] = true; continue }; free[a] = z > 0.05f && l.none { it > z + 0.12f && it < z + up } }
    }
    private fun hypot(a: Float, b: Float, c: Float) = sqrt(a * a + b * b + c * c)
    private fun at(x: Float, y: Float): Int { val i = floor((x - x0) / C).toInt(); val j = floor((y - y0) / C).toInt(); return if (i in 0 until nx && j in 0 until ny) j * nx + i else -1 }
    private fun mid(a: Int) = floatArrayOf(x0 + (a % nx + 0.5f) * C, y0 + (a / nx + 0.5f) * C, floor[a])
    private fun room(a: Int): Boolean { if (!free[a]) return false; val i = a % nx; val j = a / nx; for (q in -1..1) for (w in -1..1) { val u = i + q; val v = j + w; if (u !in 0 until nx || v !in 0 until ny) continue; val b = v * nx + u; if (!floor[b].isNaN() && !free[b] && q * w == 0) return false }; return true }

    /** can two people whose eyes are at a and b (x, y, height) see each other: no wall or roof between them, a rail doesn't count */
    fun sight(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float): Boolean = clear(ax, ay, az, bx, by, bz) || clear(ax, ay, az, bx, by, bz - 0.28f)
    private fun clear(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float): Boolean { val d = hypot(bx - ax, by - ay); val n = (d / (C * 0.5f)).toInt(); for (i in 0..n) { val k = i / max(1f, n.toFloat()); if (k * d < 0.12f || (1f - k) * d < 0.2f) continue; val a = at(ax + (bx - ax) * k, ay + (by - ay) * k); val l = (if (a < 0) null else all[a]) ?: continue; val z = az + (bz - az) * k; for (h in l) if (abs(h - z) < 0.05f) return false }; return true }

    /** a foot is carried there, and there is room for a head */ fun stands(x: Float, y: Float): Boolean { val a = at(x, y); return a >= 0 && room(a) }
    /** the floor there, NaN: nothing to stand on */
    fun height(x: Float, y: Float): Float { val a = at(x, y); return if (a < 0) Float.NaN else floor[a] }
    /** 0 on a flat floor with room for both feet .. 1 on an edge, a rail, a narrow plank */
    private fun edge(a: Int): Float { var k = 0; val i = a % nx; val j = a / nx; for (q in -2..2) for (w in -2..2) { val u = i + q; val v = j + w; if (q * q + w * w > 4) continue; val b = if (u in 0 until nx && v in 0 until ny) v * nx + u else -1; if (b < 0 || floor[b].isNaN() || abs(floor[b] - floor[a]) > 0.09f) k++ }; return min(1f, k / 6f) }
    /** where somebody can come out and stand to be talked to from a boat at side [side] (+1 port): flat, nothing overhead, near that rail, aft rather than on the bow; null: nowhere */
    fun outside(side: Float): FloatArray? {
        var best = -1; var top = 9e9f; val b = box
        for (a in 0 until nx * ny) { if (!room(a) || edge(a) > 0.5f) continue; val p = mid(a); val s = (b[1] + side * b[3] - p[1]) * side * 1.2f + abs(p[0] - (b[0] - b[2] * 0.45f)) * 0.5f + edge(a); if (s < top) { top = s; best = a } }
        return if (best < 0) null else mid(best)
    }
    /** the way from the rail on side [side] (+1 port), stepping over it at an x in [from]..[to], to within reach of ([tx], [ty]) but not nearer than [near], and where you see a face at height [face] there; people stand at [others] (x, y each).
     *  Points x, y, z: the rail, where you come down, and on from there; null: it can't be walked */
    fun way(side: Float, from: Float, to: Float, tx: Float, ty: Float, near: Float, others: List<FloatArray>, face: Float = Float.NaN): List<FloatArray>? {
        val n = nx * ny; val prev = IntArray(n) { -2 }; val cost = FloatArray(n) { 9e9f }; val open = java.util.PriorityQueue<Pair<Float, Int>>(compareBy { it.first })
        fun ok(a: Int): Boolean { if (!room(a)) return false; val p = mid(a); return others.none { kotlin.math.hypot(it[0] - p[0], it[1] - p[1]) < 0.42f } }
        // over the rail: in each row the outermost cell that carries a foot, and the lowest floor a step inside it to come down on
        val rail = HashMap<Int, Int>()
        for (i in 0 until nx) { val x = x0 + (i + 0.5f) * C; if (x < min(from, to) || x > max(from, to)) continue; val js = if (side > 0f) (ny - 1 downTo 0) else (0 until ny); val inw = if (side > 0f) -1 else 1
            for (j in js) { val a = j * nx + i; if (floor[a].isNaN()) continue; if (free[a]) { var l = -1; for (m in 3..5) { val v = j + inw * m; if (v !in 0 until ny) break; val b = v * nx + i; if (ok(b) && floor[b] < floor[a] + 0.10f && edge(b) < 0.7f && (l < 0 || floor[b] < floor[l] - 0.04f)) l = b }; if (l >= 0) { rail[l] = a; prev[l] = -1; cost[l] = edge(l) + abs(mid(l)[0] - tx) * 0.15f; open.add(cost[l] to l) }; break }; if (abs((if (side > 0f) ny - 1 - j else j) * C) > 0.4f) break } }
        var best = -1; var bd = 9e9f
        while (open.isNotEmpty()) { val (c, a) = open.poll()!!; if (c > cost[a] + 1e-4f) continue; val p = mid(a); val d = kotlin.math.hypot(p[0] - tx, p[1] - ty); val s = abs(d - near) + (if (d < near - 0.12f) 3f else 0f) + max(0f, p[2] - 0.75f) * 2f + 0.9f * edge(a) + 0.02f * c + (if (near > 0.5f) 0.55f * (1f - (p[0] - tx) / max(0.2f, d)) else 0f);        // (beside them or before them, not at their back)
            if (s < bd && (face.isNaN() || sight(p[0], p[1], p[2] + 1.62f, tx, ty, face))) { bd = s; best = a }
            val i = a % nx; val j = a / nx; for ((u, v) in DIRS) { if (i + u !in 0 until nx || j + v !in 0 until ny) continue; val b = (j + v) * nx + i + u; if (prev[b] == -1 || !ok(b) || abs(floor[b] - floor[a]) >= 0.17f) continue; val k = c + C * hypot(u.toFloat(), v.toFloat(), 0f) + abs(floor[b] - floor[a]) * 7f + 0.35f * edge(b); if (k < cost[b] - 1e-4f) { cost[b] = k; prev[b] = a; open.add(k to b) } } }
        if (best < 0 || edge(best) > 0.67f) return null          // (nowhere flat enough for two people: you talk from your own rail)
        val l = ArrayList<FloatArray>(); var a = best; while (a >= 0) { l.add(mid(a)); a = prev[a] }; l.reverse(); val up = mid(rail.getValue(at(l[0][0], l[0][1])))
        // the corners only, where the floor's height changes kept
        val o = ArrayList<FloatArray>(); o.add(up); for ((i, p) in l.withIndex()) { if (i == 0 || i == l.size - 1) { o.add(p); continue }; val b = l[i - 1]; val c = l[i + 1]; if (abs((p[0] - b[0]) * (c[1] - p[1]) - (p[1] - b[1]) * (c[0] - p[0])) > 1e-5f || abs(p[2] - o.last()[2]) > 0.07f) o.add(p) }
        return o
    }
    companion object { const val C = 0.12f; /** the highest thing a foot is put on */ const val STEP_UP = 1.05f; private val DIRS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1) }
}

/** you, over to the other boat and back: walking along a line of points in your own boat's frame, and between the two decks the step over the rails.
 *  That step is made of key poses, as one does it: a moment to look and lean back on the rear foot; the front foot up on the near rail; the body up over it, and the rear foot
 *  across to the far rail; down with the front foot to the deck; the other beside it. A foot that is down stays where it is. */
class Boarding {
    enum class Place { /** by the line on your own deck */ OWN, /** in front of who has the wheel */ DRIVER, STERN, /** among the others */ MIDDLE }
    var x = 0f; private set; var y = 0f; private set; var z = 0f; private set; var yaw = 0f; private set
    /** aboard the other boat, or on the way */
    var over = false; private set
    var walking = false; private set
    var place = Place.OWN; private set
    /** the step over: from the floor at a, by the near rail b and the far rail c, to the floor at d (y, z each) */
    private class Hop(val x: Float, val a: FloatArray, val b: FloatArray, val c: FloatArray, val d: FloatArray)
    private val legs = ArrayList<Any>(); private var i = 0; private var started = false; private var pace = SPEED; private var speed = 0f; private var hopT = -1f; private var nHold = 0; private var segI = -1; private var fromY = 0f; private var fromZ = 0f; private var sloping = false; private var stepI = -1
    val hopping get() = hopT >= 0f
    fun reset(x: Float, y: Float, z: Float, yaw: Float) { this.x = x; this.y = y; this.z = z; this.yaw = yaw; over = false; walking = false; place = Place.OWN; legs.clear(); i = 0; started = true; path = null; hop = null; hopT = -1f; speed = 0f }
    /** on the other side already (after [visit]), nobody saw you step over */
    fun land(x: Float, y: Float, z: Float, yaw: Float) { this.x = x; this.y = y; this.z = z; this.yaw = yaw; over = true; walking = false; legs.clear(); hopT = -1f; speed = 0f }
    /** put there by whoever leads them (core/StationLife) */
    fun put(x: Float, y: Float, z: Float, yaw: Float) { this.x = x; this.y = y; this.z = z; this.yaw = yaw; walking = false; legs.clear(); hopT = -1f; speed = 0f }
    private fun go(p: Place, l: List<Any>, from: FloatArray) { if (!started) return; segI = -1; place = p; legs.clear(); legs.addAll(l); i = 0; walking = l.isNotEmpty(); var s = 0f; var q = from; for (k in l) { val e = if (k is Hop) floatArrayOf(k.x, k.d[0]) else k as FloatArray; if (k !is Hop) s += hypot(e[0] - q[0], e[1] - q[1]); q = e }; pace = (s / 6f).coerceIn(SPEED, 1.35f); if (p != Place.OWN) over = true }
    /** along [w] (your boat's frame, the last where you stop), without any rail */
    fun walk(p: Place, w: List<FloatArray>) = go(p, w, floatArrayOf(x, y))

    /** over something crosswise at [x], the four places ([a] where you stand, [b], [c], [d] where you end) each y and height, then along [then] */
    fun step(x: Float, a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray, then: List<FloatArray> = emptyList()) = go(Place.OWN, listOf<Any>(Hop(x, a, b, c, d)) + then, floatArrayOf(this.x, y))

    /** one frame; ([faceX], [faceY]): whom to look at once there (your boat's frame), NaN: as you came */
    fun update(dt: Float, faceX: Float, faceY: Float) {
        if (dt <= 0f) return
        var left = dt
        while (walking && left > 1e-5f) {
            val k = legs[i]
            if (k is Hop) {
                if (hopT < 0f) { hopT = 0f; stepI = -1; speed = 0f; fromY = y; fromZ = z }
                hopT += left; left = 0f; hopAt(k); val s = if (k.d[0] > k.a[0]) 1f else -1f; turn(s * PI.toFloat() / 2f, dt, 6f)
                if (hopT >= HOP_S) { hopT = -1f; x = k.x; y = k.d[0]; z = k.d[1]; i++; if (i >= legs.size) end() }
                continue
            }
            val p = k as FloatArray; if (i != segI) { segI = i; sloping = abs(p[2] - z) > 0.06f }; val dx = p[0] - x; val dy = p[1] - y; val d = hypot(dx, dy)
            // eases off before a stop: the end, or the rail
            var rest = d; for (q in i + 1 until legs.size) { val e = legs[q]; if (e is Hop) break; val g = legs[q - 1] as FloatArray; e as FloatArray; rest += hypot(e[0] - g[0], e[1] - g[1]) }
            val want = min(pace, 0.12f + 1.9f * sqrt(max(0f, rest))); speed += (want - speed).coerceIn(-3.2f * left, 1.6f * left); val go = max(0.08f, speed) * left
            if (d <= go) { x = p[0]; y = p[1]; z = p[2]; left -= d / max(0.08f, speed); i++; if (i >= legs.size) end() }
            else { val u = go / d; x += dx * u; y += dy * u; z += (p[2] - z) * u; left = 0f }
            if (d > 0.05f) turn(atan2(dy, dx), dt, 7f)
        }
        if (!walking && !faceX.isNaN()) turn(atan2(faceY - y, faceX - x), dt, 4f, 2.2f)
    }
    private fun end() { walking = false; speed = 0f; if (place == Place.OWN) over = false }
    private fun turn(to: Float, dt: Float, v: Float, most: Float = 3.2f) { var a = to - yaw; val p = PI.toFloat(); while (a > p) a -= 2 * p; while (a < -p) a += 2 * p; yaw += (a * (1f - exp(-dt * v))).coerceIn(-most * dt, most * dt) }

    // ---- the step over, key by key
    private fun s(a: Float, b: Float) = ((hopT - a) / (b - a)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
    /** where the hips are over the feet, and which foot is on its way */
    private fun hopAt(h: Hop) {
        val g = if (h.d[0] > h.a[0]) 1f else -1f; x = h.x
        // back on the rear foot, up over the near rail, across, down: the hips go before the foot leaves
        var q = fromY - g * 0.05f * s(0f, 0.28f); q += (h.b[0] - g * 0.02f - q) * s(0.66f, 1.30f); q += (mix(h.b[0], h.c[0], 0.80f) - q) * s(1.42f, 1.98f); q += (mix(h.c[0], h.d[0], 0.62f) - q) * s(2.02f, 2.72f); q += (h.d[0] - q) * s(2.72f, 3.25f); y = q
        // the height: the knees give before the push and take the drop
        var u = mix(fromZ, h.a[1], s(0f, 0.3f)) - 0.035f * s(0.05f, 0.30f); u += (h.b[1] - 0.13f - u) * s(0.84f, 1.72f); u += (min(h.b[1], h.c[1]) - 0.17f - u) * s(1.55f, 2.05f); u += (h.d[1] - 0.04f - u) * s(1.92f, 2.70f); u += (h.d[1] - u) * s(2.86f, 3.3f); z = u
    }
    /** the four footfalls: when each foot leaves and lands */
    private val FALL = arrayOf(floatArrayOf(0.30f, 0.86f), floatArrayOf(1.10f, 1.86f), floatArrayOf(2.02f, 2.68f), floatArrayOf(2.72f, 3.22f))
    private fun footfall(a: Act) {
        val h = legs.getOrNull(i) as? Hop; if (hopT < 0f || h == null) { a.hold = -1; return }
        val g = if (h.d[0] > h.a[0]) 1f else -1f; val n = FALL.indexOfLast { hopT >= it[0] }; val w = g * PI.toFloat() / 2f; val lead = 1
        if (n < 0) { a.hold = -1; return }
        if (stepI != n) { stepI = n; nHold++ }
        val f = if (n % 2 == 0) lead else 1 - lead; val e = if (f == 0) -g else g           // the left foot is to the left of the way
        val t = when (n) { 0 -> h.b; 1 -> h.c; else -> h.d }; a.hold = nHold; a.holdFoot = f; a.holdAt[0] = h.x + e * 0.09f; a.holdAt[1] = t[0] + (if (n == 2) g * 0.07f else if (n == 3) -g * 0.03f else 0f); a.holdAt[2] = t[1]; a.holdAt[3] = w; a.holdT = (hopT - FALL[n][0]) / (FALL[n][1] - FALL[n][0]); a.holdUp = if (n == 3) 0.10f else 0.07f
    }

    // ---- the whole visit (your boat's frame; [side] +1 port)
    private var path: List<FloatArray>? = null; /** the way you went back */ private var trail: List<FloatArray>? = null; private var hop: Hop? = null
    /** to [to] along [there]: their deck's way, already in your boat's frame, from the rail; [mine]: your own deck */
    fun visit(to: Place, there: List<FloatArray>, side: Float, mine: Decks?) {
        val old = path
        if (!over || old == null) {
            val r = there[0]; val x = r[0].coerceIn(-2.6f, -1.4f)
            // the near rail: the outermost of your own that carries a foot
            var ry = 1.16f; var rz = 0.80f; if (mine != null) { var y = 1.5f; while (y > 0.85f) { val h = mine.height(x, side * y); if (!h.isNaN() && h > SOLE + 0.05f) { ry = y - 0.06f; rz = h; var q = y; while (q > y - 0.16f) { val v = mine.height(x, side * q); if (!v.isNaN() && v > rz) rz = v; q -= 0.04f }; break }; y -= 0.03f } }
            val h = Hop(x, floatArrayOf(side * (ry - 0.40f), SOLE), floatArrayOf(side * ry, rz), floatArrayOf(r[1] + side * 0.03f, r[2]), floatArrayOf(there[1][1], there[1][2])); hop = h
            val on = floatArrayOf(x, h.d[0], h.d[1]); val rest = there.drop(2); path = listOf(on) + rest
            go(to, listOf<Any>(floatArrayOf(x, h.a[0], SOLE), h) + rest, floatArrayOf(this.x, y))
        } else {      // along their deck: back as far as the two ways are one, then the other
            val rest = there.drop(1); val fresh = listOf(old[0]) + rest; val l = ArrayList<Any>()
            var c = 0; while (c < old.size && c < fresh.size && hypot(old[c][0] - fresh[c][0], old[c][1] - fresh[c][1]) < 0.10f) c++
            for (i in old.size - 2 downTo max(0, c - 1)) l.add(old[i]); for (i in max(1, c) until fresh.size) l.add(fresh[i]); path = fresh; go(to, l, floatArrayOf(x, y))
        }
    }
    /** false: not now (you are over the rail) */
    fun back(side: Float, endX: Float = -1.95f, endY: Float = side * 0.58f): Boolean {
        val h = hop ?: return false; if (hopping) return false; val l = ArrayList<Any>(); path?.let { p -> for (i in p.size - 2 downTo 0) l.add(p[i]) }
        l.add(Hop(h.x, h.d, h.c, h.b, h.a)); l.add(floatArrayOf(endX, endY, SOLE)); trail = path; path = null; go(Place.OWN, l, floatArrayOf(x, y)); return true
    }
    /** [c], who is over there at the end of your way, is to come the same one: first as far as the rail; then [follow] */
    fun lead(c: Boarding) { val h = hop ?: return; beside(c); val l = ArrayList<Any>(); (path ?: trail)?.let { p -> for (i in p.size - 1 downTo 0) l.add(p[i]) }; c.go(Place.DRIVER, l, floatArrayOf(c.x, c.y)) }
    /** [c] stands on the same deck as you */
    fun beside(c: Boarding) { c.hop = hop; c.over = true }
    /** over the rail after somebody, and along [then] */
    fun follow(then: List<FloatArray>) { val h = hop ?: return; go(Place.OWN, listOf<Any>(Hop(h.x, h.d, h.c, h.b, h.a)) + then, floatArrayOf(x, y)) }
    /** how you stand there, into [a]; [busy]: what you are doing; [hand]: your right one when it holds something. True: it holds the papers */
    fun pose(a: Act, busy: PatrolCheck.Act?, hand: Grip): Boolean {
        a.body = Act.Body.STAND; a.x = x; a.y = y; a.z = z; a.yaw = yaw; a.stance = if (walking) 0.20f else 0.30f; a.stride = 0f; a.left = null; a.right = null; a.lean = 0f; a.side = 0f; a.twist = 0f; a.lookYaw = 0f; a.soft = true; a.balance = 0f; footfall(a)
        val stoop = !walking && (place == Place.STERN || busy == PatrolCheck.Act.SEARCH || busy == PatrolCheck.Act.JACKETS); a.bend = if (stoop) 0.32f else 0.03f; a.lookPitch = if (stoop) 0.45f else 0.08f
        if (hopping) { val m = s(0.15f, 0.7f) * (1f - s(2.7f, 3.2f)); a.lookPitch = 0.08f + 0.42f * m; a.bend = 0.03f + 0.13f * m; a.lean = 0.05f * m; a.balance = s(0.1f, 0.6f) * (1f - s(2.75f, 3.25f)) }       // eyes on the rail, a little forward
        val papers = !walking && busy == PatrolCheck.Act.DOCUMENTS; val blow = !walking && busy == PatrolCheck.Act.BREATH
        if (papers || blow) { val c = cos(yaw); val s = sin(yaw); val r = if (blow) 0.46f else 0.34f; hand.p[0] = x + c * r + s * 0.12f; hand.p[1] = y + s * r - c * 0.12f; hand.p[2] = z + (if (blow) 1.34f else 1.08f); hand.back[0] = s; hand.back[1] = -c; hand.back[2] = 0f; hand.axis[0] = 0f; hand.axis[1] = 0f; hand.axis[2] = 1f; a.right = hand }
        return papers
    }
    /** where your eyes go, a direction (your boat's frame) into [o]: the way ahead, the rail and your own foot while you step over it, then their face at ([fx], [fy], [fz]); [eyeZ]: how high yours are */
    fun gaze(fx: Float, fy: Float, fz: Float, eyeZ: Float, o: FloatArray) {
        val c = cos(yaw); val s = sin(yaw); var dx = c; var dy = s; var dz = -0.16f; val h = legs.getOrNull(i) as? Hop
        if (hopping && h != null) { val k = s(0f, 0.35f) * (1f - s(2.55f, 3.2f)); val at = mix(h.b[0], h.d[0], s(0.8f, 2.3f)) + (if (h.d[0] > h.a[0]) 0.28f else -0.28f); val az = mix(h.b[1], h.d[1], s(0.8f, 2.3f)); val g = max(0.45f, abs(at - y)); dz = mix(dz, ((az - eyeZ) / g).coerceIn(-1.25f, 0f), k) }
        else if (!walking || place != Place.OWN && legs.size - i <= 1) { val ax = fx - x; val ay = fy - y; val n = max(0.25f, hypot(ax, ay)); dx = ax / n; dy = ay / n; dz = ((fz - eyeZ) / n).coerceIn(-0.8f, 0.5f) }
        val n = sqrt(dx * dx + dy * dy + dz * dz); o[0] = dx / n; o[1] = dy / n; o[2] = dz / n
    }
    /** the ground under a foot at (x, y) while you walk: your own deck, or theirs ([his], NaN: none there). What stands up from it - the rail, a thwart - isn't stepped on in passing */
    fun ground(x: Float, y: Float, his: (Float, Float) -> Float): Float {
        val h = hop; if (!over || h == null || abs(this.y) < (abs(h.b[0]) + abs(h.c[0])) / 2f) return SOLE
        val b = his(x, y); return if (b.isNaN() || abs(b - z) > (if (sloping) 0.36f else 0.035f)) z else b
    }
    companion object { const val SPEED = 0.95f; const val SOLE = 0.36f; const val HOP_S = 3.34f
        /** what is walked to for [w] of PatrolCheck.Act.where */
        fun placeOf(w: Int) = when (w) { 0 -> Place.DRIVER; 1 -> Place.STERN; 2 -> Place.MIDDLE; else -> Place.OWN } }
}
