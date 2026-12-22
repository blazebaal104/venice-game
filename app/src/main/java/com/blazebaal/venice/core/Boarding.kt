// Stepping from your boat onto the one you stopped: where its deck can be walked on, the way from the rail to the person at the
// wheel (or the stern, or back to your own boat for the radio), and you going along it. Pure: render/PoliceScene gives it the
// hull and the two boats' places and draws you; the legs are core/BodyPose's.
package com.blazebaal.venice.core

import kotlin.math.*

/** what of a hull can be stood on, from its own shape: cells of [C] m, each with the height of the floor and whether a person fits over it */
class Decks(mesh: FloatArray, stride: Int) {
    private var x0 = 9e9f; private var y0 = 9e9f; val nx: Int; val ny: Int; private val floor: FloatArray; private val free: BooleanArray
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
        for (a in hs.indices) { val l = hs[a] ?: continue; val z = l.filter { it <= STEP_UP }.maxOrNull() ?: continue; floor[a] = z; free[a] = z > 0.05f && l.none { it > z + 0.12f && it < z + 1.72f } }
    }
    private fun hypot(a: Float, b: Float, c: Float) = sqrt(a * a + b * b + c * c)
    private fun at(x: Float, y: Float): Int { val i = floor((x - x0) / C).toInt(); val j = floor((y - y0) / C).toInt(); return if (i in 0 until nx && j in 0 until ny) j * nx + i else -1 }
    private fun mid(a: Int) = floatArrayOf(x0 + (a % nx + 0.5f) * C, y0 + (a / nx + 0.5f) * C, floor[a])
    private fun room(a: Int): Boolean { if (!free[a]) return false; val i = a % nx; val j = a / nx; for (q in -1..1) for (w in -1..1) { val u = i + q; val v = j + w; if (u !in 0 until nx || v !in 0 until ny) continue; val b = v * nx + u; if (!floor[b].isNaN() && !free[b] && q * w == 0) return false }; return true }

    /** the way from the rail on side [side] (+1 port), stepping over it at an x in [from]..[to], to within reach of ([tx], [ty]) but not nearer than [near]; people stand at [others] (x, y each).
     *  Points x, y, z; null: it can't be walked */
    fun way(side: Float, from: Float, to: Float, tx: Float, ty: Float, near: Float, others: List<FloatArray>): List<FloatArray>? {
        val n = nx * ny; val prev = IntArray(n) { -2 }; val q = IntArray(n); var h = 0; var t = 0
        fun ok(a: Int): Boolean { if (!room(a)) return false; val p = mid(a); return others.none { kotlin.math.hypot(it[0] - p[0], it[1] - p[1]) < 0.42f } }
        // over the rail: the outermost cell of each row that can be stood on
        for (i in 0 until nx) { val x = x0 + (i + 0.5f) * C; if (x < min(from, to) || x > max(from, to)) continue; val js = if (side > 0f) (ny - 1 downTo 0) else (0 until ny); for (j in js) { val a = j * nx + i; if (floor[a].isNaN()) continue; if (ok(a)) { prev[a] = -1; q[t++] = a; break }; if (abs((if (side > 0f) ny - 1 - j else j) * C) > 0.5f) break } }
        var best = -1; var bd = 9e9f
        while (h < t) { val a = q[h++]; val p = mid(a); val d = kotlin.math.hypot(p[0] - tx, p[1] - ty); val s = abs(d - near) + (if (d < near - 0.12f) 3f else 0f) + max(0f, p[2] - 0.75f) * 2f; if (s < bd) { bd = s; best = a }
            val i = a % nx; val j = a / nx; for ((u, v) in DIRS) { if (i + u !in 0 until nx || j + v !in 0 until ny) continue; val b = (j + v) * nx + i + u; if (prev[b] == -2 && ok(b) && abs(floor[b] - floor[a]) < 0.5f) { prev[b] = a; q[t++] = b } } }
        if (best < 0) return null
        val l = ArrayList<FloatArray>(); var a = best; while (a >= 0) { l.add(mid(a)); a = prev[a] }; l.reverse()
        // the corners only, where the floor's height changes kept
        val o = ArrayList<FloatArray>(); for ((i, p) in l.withIndex()) { if (i == 0 || i == l.size - 1) { o.add(p); continue }; val b = l[i - 1]; val c = l[i + 1]; if (abs((p[0] - b[0]) * (c[1] - p[1]) - (p[1] - b[1]) * (c[0] - p[0])) > 1e-5f || abs(p[2] - o.last()[2]) > 0.07f) o.add(p) }
        return o
    }
    companion object { const val C = 0.12f; /** the highest thing a foot is put on */ const val STEP_UP = 1.05f; private val DIRS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1) }
}

/** you, walking: along a line of points in your own boat's frame, over to the other and back */
class Boarding {
    enum class Place { /** by the line on your own deck */ OWN, /** in front of who has the wheel */ DRIVER, STERN, /** among the others */ MIDDLE }
    var x = 0f; private set; var y = 0f; private set; var z = 0f; private set; var yaw = 0f; private set
    /** aboard the other boat, or on the way */
    var over = false; private set
    var walking = false; private set
    var place = Place.OWN; private set
    private var way: List<FloatArray> = emptyList(); private var i = 0; private var started = false; private var pace = SPEED
    fun reset(x: Float, y: Float, z: Float, yaw: Float) { this.x = x; this.y = y; this.z = z; this.yaw = yaw; over = false; walking = false; place = Place.OWN; way = emptyList(); i = 0; started = true }
    /** to [p] along [w] (your boat's frame, the last where you stop) */
    fun go(p: Place, w: List<FloatArray>) { if (!started) return; place = p; way = w; i = 0; walking = w.isNotEmpty(); var l = 0f; for ((j, q) in w.withIndex()) l += hypot(q[0] - (if (j == 0) x else w[j - 1][0]), q[1] - (if (j == 0) y else w[j - 1][1])); pace = (l / 7f).coerceIn(SPEED, 1.35f); if (p != Place.OWN) over = true }
    /** one frame; [face]: where to look once there (your boat's frame), NaN: as you came */
    fun update(dt: Float, faceX: Float, faceY: Float) {
        var left = pace * dt
        while (walking && left > 0f) {
            val p = way[i]; val dx = p[0] - x; val dy = p[1] - y; val d = hypot(dx, dy); val dz = p[2] - z; val cost = d + abs(dz) * 0.6f
            if (cost <= left || cost < 1e-4f) { x = p[0]; y = p[1]; z = p[2]; left -= cost; i++; if (i >= way.size) { walking = false; if (place == Place.OWN) over = false } }
            else { val k = left / cost; x += dx * k; y += dy * k; z += dz * k; left = 0f }
            if (d > 0.05f) turn(atan2(dy, dx), dt, 7f)
        }
        if (!walking && !faceX.isNaN()) turn(atan2(faceY - y, faceX - x), dt, 5f)
    }
    private fun turn(to: Float, dt: Float, v: Float) { var a = to - yaw; val p = PI.toFloat(); while (a > p) a -= 2 * p; while (a < -p) a += 2 * p; yaw += a * (1f - exp(-dt * v)) }
    companion object { const val SPEED = 0.95f
        /** what is walked to for [w] of PatrolCheck.Act.where */
        fun placeOf(w: Int) = when (w) { 0 -> Place.DRIVER; 1 -> Place.STERN; 2 -> Place.MIDDLE; else -> Place.OWN } }
}
