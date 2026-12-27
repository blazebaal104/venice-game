// The pictures of a race: where the camera stands while the boats are shown on the line, over the course before one decides, as somebody comes home, from the television's
// helicopter, for whoever only watches; how it looks up to the sky and down again when one is taken somewhere else; and the helicopters' flight. Pure: jobs/RaceRun plays it.
// A shot is [eye x y z, a point it looks at x y z, field of view, how much of the picture is the film's (0: the game's own camera)].
package com.blazebaal.venice.core

import kotlin.math.*

object RaceShow {
    fun smooth(x: Float): Float { val k = x.coerceIn(0f, 1f); return k * k * (3f - 2f * k) }
    private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
    private fun put(o: FloatArray, x: Float, y: Float, z: Float, lx: Float, ly: Float, lz: Float, fov: Float, w: Float = 1f): FloatArray { o[0] = x; o[1] = y; o[2] = z; o[3] = lx; o[4] = ly; o[5] = lz; o[6] = fov; o[7] = w; return o }

    // ---- the line-up: along the bows, up over the line, round one's own boat into the game's camera
    const val LINE_S = 9f; private const val A = 3.6f; private const val B = 6.3f
    /** [t] s of it; [n] boats; [slot] mine (-1: I only watch) */
    fun lineup(r: RaceRoute, n: Int, slot: Int, t: Float, o: FloatArray): FloatArray {
        val s = r.start; val c = cos(s[2]); val e = sin(s[2]); var lo = 1e9f; var hi = -1e9f; var back = 0f; for (i in 0 until min(n, r.grid.size)) { val g = r.grid[i]; val l = -(g[0] - s[0]) * e + (g[1] - s[1]) * c; val f = (g[0] - s[0]) * c + (g[1] - s[1]) * e; lo = min(lo, l); hi = max(hi, l); if (i == 0) back = f }
        fun x(f: Float, l: Float) = s[0] + c * f - e * l
        fun y(f: Float, l: Float) = s[1] + e * f + c * l
        // (never further to the side than the water goes: the start's own gate is all on it)
        val side = s[3]; val u = t.coerceIn(0f, LINE_S)
        if (u < A) { val k = smooth(u / A); val a = min(hi + 4.5f, side + 1f); val b = max(lo - 4.5f, -side - 1f); val l = mix(a, b, k); return put(o, x(back + 11.5f, l), y(back + 11.5f, l), 1.55f + 0.5f * k, x(back, mix(l, (lo + hi) / 2f, 0.35f) - 1.5f), y(back, mix(l, (lo + hi) / 2f, 0.35f) - 1.5f), 0.85f, 46f) }
        if (u < B || slot < 0) { val k = smooth((u - A) / (if (slot < 0) LINE_S - A else B - A)); val m = (lo + hi) / 2f; return put(o, x(back - 24f + 5f * k, m), y(back - 24f + 5f * k, m), mix(2.4f, 12.5f, k), x(mix(10f, 55f, k), 0f), y(mix(10f, 55f, k), 0f), mix(2.2f, 1.5f, k), 52f) }
        val g = r.grid[min(slot, r.grid.size - 1)]; val k = smooth((u - B) / (LINE_S - B)); val a = g[2] + PI.toFloat() + 2.35f * (1f - k); val d = mix(6.5f, 9.4f, k); return put(o, g[0] + cos(a) * d, g[1] + sin(a) * d, mix(1.5f, 3.2f, k), g[0] + cos(g[2]) * 2f * k, g[1] + sin(g[2]) * 2f * k, mix(0.9f, 1.4f, k), mix(44f, 56f, k), 1f - smooth((u - LINE_S + 1.5f) / 1.5f))
    }

    // ---- over the course before one decides
    class Leg(/** metres along the course */ val from: Float, val to: Float, val secs: Float, val high: Float, val words: String)
    /** the start, its two hardest bends, the fastest stretch or the finish: some twenty seconds */
    fun legs(r: RaceRoute): List<Leg> {
        val o = FloatArray(3); val p = FloatArray(3); val n = (r.lap / 12f).toInt(); val bend = FloatArray(n) { i -> val s = i * 12f; if (s < 90f || s > r.lap - 90f) 0f else { r.point(s - 26f, o); r.point(s + 26f, p); var d = p[2] - o[2]; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); abs(d) + (if (r.freeAt(s) < 6f) 0.3f else 0f) } }
        val got = ArrayList<Float>(); for (k in 0 until 2) { var b = -1; for (i in 0 until n) if (got.none { abs(it - i * 12f) < 260f } && (b < 0 || bend[i] > bend[b])) b = i; if (b >= 0 && bend[b] > 0.2f) got.add(b * 12f) }; got.sort()
        fun high(s: Float) = if (r.canals.any { s > it[0] - 30f && s < it[1] + 30f }) 17f else 12f
        val l = ArrayList<Leg>(); l.add(Leg(-28f, 120f, 6.5f, 11f, if (r.loop) "Partenza e arrivo" else "Partenza")); for ((i, s) in got.withIndex()) l.add(Leg(s - 75f, s + 62f, 5.5f, high(s), if (r.freeAt(s) < 6f) "Il passaggio stretto" else if (i == 0) "La curva più dura" else "Occhio qui")); val e = r.lap; l.add(Leg(e - 190f, e - 22f, 6.5f, high(e - 60f), "Traguardo")); return l
    }
    private val p0 = FloatArray(3); private val p1 = FloatArray(3)
    private fun on(r: RaceRoute, s: Float, o: FloatArray) { if (r.loop || s in 0f..r.lap) r.point(s, o) else { val e = if (s < 0f) 0f else r.lap; r.point(e, o); o[0] += cos(o[2]) * (s - e); o[1] += sin(o[2]) * (s - e) } }
    fun leg(r: RaceRoute, l: Leg, t: Float, o: FloatArray): FloatArray { val k = (t / l.secs).coerceIn(0f, 1f); val e = k + (smooth(k) - k) * 0.35f; val s = l.from + (l.to - l.from) * e
        // the way it flies is the course's, much rounder: the middle of what lies before and behind
        var x = 0f; var y = 0f; var ax = 0f; var ay = 0f; for (i in -3..3) { on(r, s + i * 11f, p0); x += p0[0] / 7f; y += p0[1] / 7f; on(r, s + 62f + i * 11f, p1); ax += p1[0] / 7f; ay += p1[1] / 7f }; return put(o, x, y, l.high + 3.5f * sin(e * PI.toFloat()), ax, ay, 1f, 54f) }

    /** behind the lobby's page: before the line, drifting a little */
    fun lobby(r: RaceRoute, t: Float, o: FloatArray): FloatArray { val s = r.start; val c = cos(s[2]); val e = sin(s[2]); val l = sin(t * 0.13f) * s[3] * 0.55f; val b = -31f + 4f * cos(t * 0.09f); return put(o, s[0] + c * b - e * l, s[1] + e * b + c * l, 7.5f + 1.5f * sin(t * 0.11f), s[0] + c * 22f, s[1] + e * 22f, 2.4f, 56f) }

    // ---- home: from the finish's tower as he goes through, then before his bow while the boat runs out
    const val HOME_S = 5.4f
    fun home(r: RaceRoute, t: Float, x: Float, y: Float, h: Float, o: FloatArray): FloatArray { val g = r.finish
        // goes round it in one move, from behind to before the bow, with the finish and its lights at its back; then it drifts on
        val k = smooth(t / 3.0f); val a = h + PI.toFloat() + side(r) * (2.55f * k + 0.05f * t); val d = min(mix(10.5f, 8.2f, k), 3f + g[3])
        return put(o, x + cos(a) * d, y + sin(a) * d, mix(3.6f, 1.9f, k) + 0.6f * smooth((t - 3f) / 3f), x, y, 1.15f, mix(58f, 46f, k), smooth(t / 0.6f)) }
    /** the side the camera goes round by: always the same one of a course */ private fun side(r: RaceRoute) = if (r.id.length % 2 == 0) 1f else -1f

    /** up to the sky from (x, y, z), the way it was looking */
    fun sky(x: Float, y: Float, z: Float, h: Float, o: FloatArray): FloatArray = put(o, x, y, max(z, 3f), x + cos(h) * 6f, y + sin(h) * 6f, max(z, 3f) + 19f, 62f)
    /** [b] over [a] by [k] (a null: the game's own camera is under it) */
    fun over(a: FloatArray?, b: FloatArray, k: Float, o: FloatArray): FloatArray { if (a == null) { b.copyInto(o); o[7] = b[7] * k; return o }
        // the eyes slide, the gaze turns
        val la = max(0.1f, sqrt((a[3] - a[0]).pow(2) + (a[4] - a[1]).pow(2) + (a[5] - a[2]).pow(2))); val lb = max(0.1f, sqrt((b[3] - b[0]).pow(2) + (b[4] - b[1]).pow(2) + (b[5] - b[2]).pow(2))); val e = FloatArray(3) { mix(a[it], b[it], k) }; for (i in 0..2) o[3 + i] = e[i] + mix((a[3 + i] - a[i]) / la, (b[3 + i] - b[i]) / lb, k) * 20f; for (i in 0..2) o[i] = e[i]; o[6] = mix(a[6], b[6], k); o[7] = max(a[7], k); return o }
}

/** the camera of whoever watches: behind a boat, from the helicopter, from straight above; it follows a little late, like a hand would */
class RaceEye { enum class Way(val label: String) { BEHIND("Da dietro"), HELI("Elicottero"), ABOVE("Dall'alto") }
    private var x = Float.NaN; private var y = 0f; private var z = 0f; private var lx = 0f; private var ly = 0f; private var lz = 0f; private var h = 0f; private var fov = 56f
    fun cut() { x = Float.NaN }
    fun follow(way: Way, s: FloatArray, heli: FloatArray?, dt: Float, o: FloatArray): FloatArray {
        var d = s[3] - h; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); val fresh = x.isNaN(); h += d * (if (fresh) 1f else min(1f, dt * 2.6f)); val c = cos(h); val e = sin(h); val v = s[6]; var f = 58f; val w = FloatArray(6)
        when (way) { Way.BEHIND -> { w[0] = s[0] - c * 10.5f; w[1] = s[1] - e * 10.5f; w[2] = 3.7f; w[3] = s[0] + c * 9f; w[4] = s[1] + e * 9f; w[5] = 1.2f; f = 58f + 14f * min(1f, v / 36f) }
            Way.HELI -> { val q = heli; if (q != null) { w[0] = q[0]; w[1] = q[1]; w[2] = q[2] - 1.5f } else { w[0] = s[0] - c * 30f - e * 26f; w[1] = s[1] - e * 30f + c * 26f; w[2] = 30f }; w[3] = s[0] + c * v * 0.25f; w[4] = s[1] + e * v * 0.25f; w[5] = 0.8f; f = 34f }
            Way.ABOVE -> { w[0] = s[0] - c * 9f; w[1] = s[1] - e * 9f; w[2] = 62f; w[3] = s[0] + c * 12f; w[4] = s[1] + e * 12f; w[5] = 0f; f = 50f } }
        if (fresh || hypot(w[0] - x, w[1] - y) > 160f) { x = w[0]; y = w[1]; z = w[2]; lx = w[3]; ly = w[4]; lz = w[5]; fov = f }
        // (the boat's own way is taken with it, so that what is left to catch up is only the turn)
        val mx = cos(s[3]) * v * dt; val my = sin(s[3]) * v * dt; x += mx; y += my; lx += mx; ly += my; val k = 1f - exp(-dt * (if (way == Way.HELI) 3.2f else 5f)); x += (w[0] - x) * k; y += (w[1] - y) * k; z += (w[2] - z) * k; lx += (w[3] - lx) * k * 1.4f.coerceAtMost(1f / max(k, 0.01f)); ly += (w[4] - ly) * k * 1.4f.coerceAtMost(1f / max(k, 0.01f)); lz += (w[5] - lz) * k; fov += (f - fov) * k
        o[0] = x; o[1] = y; o[2] = z; o[3] = lx; o[4] = ly; o[5] = lz; o[6] = fov; o[7] = 1f; return o }
}

/** a television helicopter: where it wants to be beside whom it films, how six tonnes get there. Its state is what [Heli.follow] takes */
class RaceHeli(private val n: Int) {
    val state = FloatArray(16); private var x = Float.NaN; private var y = 0f; private var z = 0f; private var vx = 0f; private var vy = 0f; private var vz = 0f; private var yaw = 0f; private var ax = 0f; private var ay = 0f; private var t = n * 7f; private var turn = 0f
    fun step(dt: Float, s: FloatArray, far: Boolean) {
        t += dt; val a = s[3] + (if (n % 2 == 0) 2.25f else -2.5f) + 0.55f * sin(t * 0.11f) + (if (far) 0.5f else 0f); val d = (if (far) 78f else 46f) + 9f * sin(t * 0.17f + n); val wx = s[0] + cos(s[3]) * s[6] * 0.9f + cos(a) * d; val wy = s[1] + sin(s[3]) * s[6] * 0.9f + sin(a) * d; val wz = (if (far) 46f else 31f) + 3f * sin(t * 0.21f + n)
        if (x.isNaN() || hypot(wx - x, wy - y) > 420f) { x = wx + cos(a) * 90f; y = wy + sin(a) * 90f; z = wz + 14f; vx = 0f; vy = 0f; yaw = atan2(s[1] - y, s[0] - x) }
        val tx = cos(s[3]) * s[6]; val ty = sin(s[3]) * s[6]; var gx = (wx - x) * 0.55f + (tx - vx) * 1.25f; var gy = (wy - y) * 0.55f + (ty - vy) * 1.25f; val g = hypot(gx, gy); if (g > 8.5f) { gx *= 8.5f / g; gy *= 8.5f / g }; val k = 1f - exp(-dt * 2.2f); ax += (gx - ax) * k; ay += (gy - ay) * k; vx += ax * dt; vy += ay * dt; vz += ((wz - z) * 0.5f - vz) * min(1f, dt * 1.2f); x += vx * dt; y += vy * dt; z += vz * dt
        // the nose where it goes when it is fast, on what it films when it is slow; the door's camera does the rest
        val see = atan2(s[1] - y, s[0] - x); val go = atan2(vy, vx); val f = RaceShow.smooth((hypot(vx, vy) - 6f) / 14f); var q = go - see; while (q > PI) q -= 2f * PI.toFloat(); while (q < -PI) q += 2f * PI.toFloat(); var e = see + q * f * 0.85f - yaw; while (e > PI) e -= 2f * PI.toFloat(); while (e < -PI) e += 2f * PI.toFloat(); turn += ((e * 1.3f).coerceIn(-0.9f, 0.9f) - turn) * min(1f, dt * 2f); yaw += turn * dt
        val c = cos(yaw); val i = sin(yaw); val o = state; o[0] = x; o[1] = y; o[2] = z; o[3] = vx; o[4] = vy; o[5] = vz; o[6] = yaw; o[7] = -((ax * c + ay * i) / 9.8f + hypot(vx, vy) * 0.0035f).coerceIn(-0.4f, 0.4f); o[8] = ((ax * i - ay * c) / 9.8f).coerceIn(-0.45f, 0.45f); o[9] = turn; o[10] = 1f + (abs(o[7]) + abs(o[8])) * 0.25f
        var l = see - yaw; while (l > PI) l -= 2f * PI.toFloat(); while (l < -PI) l += 2f * PI.toFloat(); o[11] = l.coerceIn(-1.9f, 1.9f); o[12] = atan2(z, hypot(s[0] - x, s[1] - y)); o[13] = 0f; o[14] = 1f; o[15] = 1f
    }
}
