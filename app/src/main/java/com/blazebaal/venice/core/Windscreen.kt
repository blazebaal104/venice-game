// The police launch's front windscreen under fire: every round leaves its hole with short cracks, the cracks run on to the frame and from
// hole to hole as she weakens, and then a pane goes: into pieces that fall on the dashboard, the foredeck, the sole, and lie there.
// Everything comes from the list of rounds alone, so two phones with the same list look at the same glass. Pure logic, the boat's own frame
// (x forward, y left, z up, metres). What is drawn of it is made here too, as plain triangles (render/ScreenGlass draws them).
package com.blazebaal.venice.core

import kotlin.math.*

/** numbers that come out the same on every phone, from a seed */
private class Dice(var s: Int) { fun f(): Float { s = s * 1664525 + 1013904223; var x = s; x = x xor (x ushr 15); x *= -2048144789; x = x xor (x ushr 13); return (x ushr 8) / 16777216f }; fun r(a: Float, b: Float) = a + (b - a) * f() }
private fun sn(a: Float) = StrictMath.sin(a.toDouble()).toFloat(); private fun cs(a: Float) = StrictMath.cos(a.toDouble()).toFloat(); private fun at(y: Float, x: Float) = StrictMath.atan2(y.toDouble(), x.toDouble()).toFloat(); private fun ex(a: Float) = StrictMath.exp(a.toDouble()).toFloat()
private fun sm(x: Float): Float { val q = x.coerceIn(0f, 1f); return q * q * (3f - 2f * q) }

/** One sheet of the windscreen. [tri]: 9 floats a triangle, [nrm]: the smooth normals, the same way. A flat frame laid through it: [o] the middle, [n] out of the
 *  cabin, [u] to the left, [v] up the glass; the sheet itself is a little bent over that frame */
class Pane(val i: Int, val tri: FloatArray, val nrm: FloatArray) {
    val o = FloatArray(3); val n = FloatArray(3); val u = FloatArray(3); val v = FloatArray(3); /** round its edge, u v u v .. */ val rim: FloatArray; var u0 = 9f; var u1 = -9f; var v0 = 9f; var v1 = -9f; var area = 0f
    private val flat = FloatArray(tri.size / 3 * 2)
    init {
        for (k in tri.indices) { o[k % 3] += tri[k]; n[k % 3] += nrm[k] }; for (k in 0..2) o[k] /= tri.size / 3f; norm(n)
        u[0] = -n[1]; u[1] = n[0]; norm(u); v[0] = n[1] * u[2] - n[2] * u[1]; v[1] = n[2] * u[0] - n[0] * u[2]; v[2] = n[0] * u[1] - n[1] * u[0]
        for (k in 0 until tri.size / 3) { val a = tri[k * 3] - o[0]; val b = tri[k * 3 + 1] - o[1]; val c = tri[k * 3 + 2] - o[2]; val x = a * u[0] + b * u[1] + c * u[2]; val y = a * v[0] + b * v[1] + c * v[2]; flat[k * 2] = x; flat[k * 2 + 1] = y; u0 = min(u0, x); u1 = max(u1, x); v0 = min(v0, y); v1 = max(v1, y) }
        // the edges only one triangle has, one after the other: its outline
        fun id(k: Int) = ((flat[k * 2] * 500f).roundToInt() + 5000) * 10000 + (flat[k * 2 + 1] * 500f).roundToInt() + 5000
        val e = LinkedHashMap<Long, IntArray>(); for (t in 0 until tri.size / 9) { for (q in 0..2) { val a = t * 3 + q; val b = t * 3 + (q + 1) % 3; val x = id(a); val y = id(b); if (x == y) continue; val key = min(x, y).toLong() * 0x40000000L + max(x, y); if (e.remove(key) == null) e[key] = intArrayOf(a, b) }
            val a = t * 6; area += abs((flat[a + 2] - flat[a]) * (flat[a + 5] - flat[a + 1]) - (flat[a + 4] - flat[a]) * (flat[a + 3] - flat[a + 1])) / 2f }
        val left = ArrayList(e.values); val l = ArrayList<Int>(); var c = left.removeAt(0); l.add(c[0]); while (left.isNotEmpty()) { val w = left.indexOfFirst { id(it[0]) == id(c[1]) || id(it[1]) == id(c[1]) }; if (w < 0) break; val z = left.removeAt(w); c = if (id(z[0]) == id(c[1])) z else intArrayOf(z[1], z[0]); l.add(c[0]) }
        var p = l.map { floatArrayOf(flat[it * 2], flat[it * 2 + 1]) }; var ar = 0f; for (k in p.indices) { val a = p[k]; val b = p[(k + 1) % p.size]; ar += a[0] * b[1] - a[1] * b[0] }; if (ar < 0f) p = p.reversed()
        val keep = ArrayList(p); var k = 0; while (k < keep.size && keep.size > 8) { val a = keep[(k + keep.size - 1) % keep.size]; val b = keep[k]; val d = keep[(k + 1) % keep.size]; val h = hypot(d[0] - a[0], d[1] - a[1]); if (abs((d[0] - a[0]) * (b[1] - a[1]) - (d[1] - a[1]) * (b[0] - a[0])) / max(1e-5f, h) < 0.0035f) keep.removeAt(k) else k++ }
        rim = FloatArray(keep.size * 2) { keep[it / 2][it % 2] }
    }
    private fun norm(a: FloatArray) { val l = max(1e-9f, sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])); for (k in 0..2) a[k] /= l }
    /** a place of the flat frame on the bent sheet: [w] gets where (3) and which way it faces there (3) */
    fun lift(x: Float, y: Float, w: FloatArray): FloatArray {
        var best = -9f; var bt = 0; var p = 0f; var q = 0f; var t = 0
        while (t * 6 < flat.size) { val a = t * 6; val ax = flat[a]; val ay = flat[a + 1]; val ex = flat[a + 2] - ax; val ey = flat[a + 3] - ay; val fx = flat[a + 4] - ax; val fy = flat[a + 5] - ay; val d = ex * fy - ey * fx
            if (abs(d) > 1e-9f) { val r = ((x - ax) * fy - (y - ay) * fx) / d; val s = (ex * (y - ay) - ey * (x - ax)) / d; val m = min(1f - r - s, min(r, s)); if (m > best) { best = m; bt = t; p = r; q = s; if (m >= 0f) break } }; t++ }
        val g = bt * 9; for (k in 0..2) { w[k] = tri[g + k] * (1f - p - q) + tri[g + 3 + k] * p + tri[g + 6 + k] * q; w[3 + k] = nrm[g + k] * (1f - p - q) + nrm[g + 3 + k] * p + nrm[g + 6 + k] * q }
        val l = max(1e-6f, sqrt(w[3] * w[3] + w[4] * w[4] + w[5] * w[5])); for (k in 3..5) w[k] /= l; return w
    }
    fun flat(p: FloatArray, w: FloatArray) { val a = p[0] - o[0]; val b = p[1] - o[1]; val c = p[2] - o[2]; w[0] = a * u[0] + b * u[1] + c * u[2]; w[1] = a * v[0] + b * v[1] + c * v[2] }
    fun inside(x: Float, y: Float): Boolean { var c = false; var j = rim.size / 2 - 1; for (k in 0 until rim.size / 2) { val ay = rim[k * 2 + 1]; val by = rim[j * 2 + 1]; if ((ay > y) != (by > y) && x < (rim[j * 2] - rim[k * 2]) * (y - ay) / (by - ay) + rim[k * 2]) c = !c; j = k }; return c }
    /** how far it is to the frame */
    fun edge(x: Float, y: Float): Float { var m = 9f; var j = rim.size / 2 - 1; for (k in 0 until rim.size / 2) { val ax = rim[j * 2]; val ay = rim[j * 2 + 1]; val ex = rim[k * 2] - ax; val ey = rim[k * 2 + 1] - ay; val t = (((x - ax) * ex + (y - ay) * ey) / max(1e-9f, ex * ex + ey * ey)).coerceIn(0f, 1f); m = min(m, hypot(x - ax - ex * t, y - ay - ey * t)); j = k }; return m }
    /** a ray of the boat's frame -> how far along it goes through, or -1 */
    fun ray(p: FloatArray, d: FloatArray): Float { var b = -1f; var t = 0; while (t < tri.size) { val h = Solids.cross(tri, t, p[0], p[1], p[2], d[0], d[1], d[2]); if (h > 0f && (b < 0f || h < b)) b = h; t += 9 }; return b }

    companion object {
        /** the panes of the front windscreen in the boat's glass ([g]: 12 floats a corner), the big one first; [mine]: which pane each triangle is in, -1 none of them */
        fun find(g: FloatArray, mine: IntArray = IntArray(g.size / 36)): List<Pane> {
            val n = g.size / 36; val up = IntArray(n) { it }; fun f(a: Int): Int { var x = a; while (up[x] != x) x = up[x]; return x }
            val at = HashMap<Long, Int>(); for (t in 0 until n) for (c in 0..2) { val o = t * 36 + c * 12; val k = ((g[o] * 1000f).roundToInt() + 20000L) * 40000L * 40000L + ((g[o + 1] * 1000f).roundToInt() + 20000L) * 40000L + (g[o + 2] * 1000f).roundToInt() + 20000L; val b = at.putIfAbsent(k, t); if (b != null) up[f(t)] = f(b) }
            val l = (0 until n).groupBy { f(it) }.values.mapNotNull { s -> var nx = 0f; var x = 0f; for (t in s) for (c in 0..2) { nx += g[t * 36 + c * 12 + 3]; x += g[t * 36 + c * 12] }; if (nx / (s.size * 3) > 0.30f && x / (s.size * 3) > 1.1f) s else null }
            fun size(s: List<Int>): Float { var a = 0f; for (t in s) { val o = t * 36; val ex = FloatArray(3) { g[o + 12 + it] - g[o + it] }; val fx = FloatArray(3) { g[o + 24 + it] - g[o + it] }; a += hypot(hypot(ex[1] * fx[2] - ex[2] * fx[1], ex[2] * fx[0] - ex[0] * fx[2]), ex[0] * fx[1] - ex[1] * fx[0]) }; return a }
            mine.fill(-1); return l.sortedWith(compareByDescending<List<Int>> { (size(it) * 20f).roundToInt() }.thenByDescending { g[it[0] * 36 + 1] }).take(3).mapIndexed { i, s -> for (t in s) mine[t] = i
                Pane(i, FloatArray(s.size * 9) { g[s[it / 9] * 36 + it % 9 / 3 * 12 + it % 3] }, FloatArray(s.size * 9) { g[s[it / 9] * 36 + it % 9 / 3 * 12 + 3 + it % 3] }) }
        }
    }
}

/** What the pieces fall on: every triangle of the boat's forward half, found quickly from where one is */
class Solids(meshes: List<FloatArray>, st: Int = 12, more: FloatArray = FloatArray(0)) {
    private val t: FloatArray; private val from: IntArray; private val of: IntArray
    init {
        var m = more.size; for (d in meshes) { var i = 0; while (i + st * 3 <= d.size) { if (near(d, i, st)) m += 9; i += st * 3 } }
        t = FloatArray(m); more.copyInto(t); var k = more.size; for (d in meshes) { var i = 0; while (i + st * 3 <= d.size) { if (near(d, i, st)) for (q in 0..2) { t[k++] = d[i + q * st]; t[k++] = d[i + q * st + 1]; t[k++] = d[i + q * st + 2] }; i += st * 3 } }
        from = IntArray(W * H + 1); fun each(f: (Int, Int) -> Unit) { var a = 0; while (a < m) { val x0 = ix(min(t[a], min(t[a + 3], t[a + 6]))); val x1 = ix(max(t[a], max(t[a + 3], t[a + 6]))); val y0 = iy(min(t[a + 1], min(t[a + 4], t[a + 7]))); val y1 = iy(max(t[a + 1], max(t[a + 4], t[a + 7]))); for (y in y0..y1) for (x in x0..x1) f(y * W + x, a); a += 9 } }
        each { c, _ -> from[c + 1]++ }; for (c in 0 until W * H) from[c + 1] += from[c]; of = IntArray(from[W * H]); val w = from.copyOf(); each { c, a -> of[w[c]++] = a }
    }
    private fun near(d: FloatArray, i: Int, st: Int): Boolean = max(d[i], max(d[i + st], d[i + 2 * st])) > X0 && min(d[i + 2], min(d[i + st + 2], d[i + 2 * st + 2])) < 2.2f && max(d[i + 2], max(d[i + st + 2], d[i + 2 * st + 2])) > 0.1f
    private fun ix(x: Float) = ((x - X0) / C).toInt().coerceIn(0, W - 1); private fun iy(y: Float) = ((y - Y0) / C).toInt().coerceIn(0, H - 1)
    /** along a short way: what part of it one gets before a surface is there (the way it faces, to the side one came from, in [n]), or 2 */
    fun meet(x: Float, y: Float, z: Float, dx: Float, dy: Float, dz: Float, n: FloatArray): Float {
        var b = 2f; var at = -1; val z0 = min(z, z + dz); val z1 = max(z, z + dz); val a0 = ix(min(x, x + dx)); val a1 = ix(max(x, x + dx)); val b0 = iy(min(y, y + dy)); val b1 = iy(max(y, y + dy))
        for (r in b0..b1) for (c in a0..a1) for (k in from[r * W + c] until from[r * W + c + 1]) { val a = of[k]; val p = t[a + 2]; val q = t[a + 5]; val s = t[a + 8]; if (p < z0 && q < z0 && s < z0 || p > z1 && q > z1 && s > z1) continue
            val h = cross(t, a, x, y, z, dx, dy, dz); if (h >= 0f && h <= 1f && h < b) { b = h; at = a } }
        if (at < 0) return 2f; val ex = t[at + 3] - t[at]; val ey = t[at + 4] - t[at + 1]; val ez = t[at + 5] - t[at + 2]; val fx = t[at + 6] - t[at]; val fy = t[at + 7] - t[at + 1]; val fz = t[at + 8] - t[at + 2]
        var nx = ey * fz - ez * fy; var ny = ez * fx - ex * fz; var nz = ex * fy - ey * fx; val l = max(1e-12f, sqrt(nx * nx + ny * ny + nz * nz)) * (if (nx * dx + ny * dy + nz * dz > 0f) -1f else 1f); nx /= l; ny /= l; nz /= l; n[0] = nx; n[1] = ny; n[2] = nz; return b
    }
    companion object {
        private const val C = 0.05f; private const val X0 = -1.3f; private const val Y0 = -1.5f; private const val W = 124; private const val H = 60
        /** where a line goes through the triangle at [a], in lengths of d; -1: it doesn't */
        fun cross(t: FloatArray, a: Int, x: Float, y: Float, z: Float, dx: Float, dy: Float, dz: Float): Float {
            val ax = t[a]; val ay = t[a + 1]; val az = t[a + 2]; val ex = t[a + 3] - ax; val ey = t[a + 4] - ay; val ez = t[a + 5] - az; val fx = t[a + 6] - ax; val fy = t[a + 7] - ay; val fz = t[a + 8] - az
            val hx = dy * fz - dz * fy; val hy = dz * fx - dx * fz; val hz = dx * fy - dy * fx; val d = ex * hx + ey * hy + ez * hz; if (abs(d) < 1e-13f) return -1f; val f = 1f / d; val sx = x - ax; val sy = y - ay; val sz = z - az
            val u = f * (sx * hx + sy * hy + sz * hz); if (u < -1e-4f || u > 1.0001f) return -1f; val qx = sy * ez - sz * ey; val qy = sz * ex - sx * ez; val qz = sx * ey - sy * ex; val v = f * (dx * qx + dy * qy + dz * qz); if (v < -1e-4f || u + v > 1.0001f) return -1f; return f * (fx * qx + fy * qy + fz * qz)
        }
    }
}

/** How a crack gets on: at first only [short], the whole of its [full] way once the pane is weak enough ([a] it starts, [b] how much more it takes) */
class Reach(val hit: Int, val short: Float, var full: Float, val a: Float, val b: Float) { fun at(w: Float) = min(full, short + (full - short) * sm((w - a) / b)) }
/** A crack: its corners in the pane's flat frame, how far from the hole each is along it; [two]: a piece of ring, there when both its arms have come so far */
class Crack(val p: FloatArray, val d: FloatArray, val by: Reach, val two: Reach?, val seed: Float, /** what it branches off */ val stem: Reach? = null)

/** A piece of a broken pane: its corners about its middle [c] (as it sat in the frame), the pane's normal there, how big */
class Shard(val p: FloatArray, val c: FloatArray, val n: FloatArray, val inr: Float, val far: Float, /** stays in the frame */ val tooth: Boolean, val wait: Float, val v: FloatArray, val w: FloatArray, val seed: Float)

class Windscreen(val panes: List<Pane>) {
    /** a round's number: pane 2 bits, its place in the order 4, u 8, v 8, power 3, outward 1, seed 6 */
    private val l = ArrayList<Int>(); private var sticky = 0; /** 0..255: how many times she has had new glass */ var made = 0; private set
    /** goes up with every change */ var version = 0; private set
    private class State { var hits = IntArray(0); var w = FloatArray(0); var broken = false; var cracks = ArrayList<List<Crack>>(); var segs = ArrayList<FloatArray>(); var shards: List<Shard>? = null }
    private val st = Array(panes.size) { State() }
    val size get() = l.size

    fun hits(pane: Int): IntArray = st[pane].hits
    fun u(h: Int): Float = place(h)[0]; fun v(h: Int): Float = place(h)[1]
    fun outward(h: Int) = (h ushr 6) and 1 == 1; fun power(h: Int) = 0.5f + ((h ushr 7) and 7) * 0.5f
    /** where a round went in (never in the frame itself) */
    fun place(h: Int): FloatArray { val p = panes[h ushr 30]; var x = p.u0 + (p.u1 - p.u0) * ((h ushr 18) and 255) / 255f; var y = p.v0 + (p.v1 - p.v0) * ((h ushr 10) and 255) / 255f; var k = 0; while (k++ < 40 && (!p.inside(x, y) || p.edge(x, y) < 0.012f)) { x *= 0.97f; y *= 0.97f }; return floatArrayOf(x, y) }
    /** 0 .. 1 and over: how near it is to going */ fun weak(pane: Int) = st[pane].w.lastOrNull() ?: 0f
    fun broken(pane: Int) = st[pane].broken
    /** 0 whole, 1 holes with short cracks, 2 cracks from edge to edge, 3 gone */
    fun stage(pane: Int): Int { val s = st[pane]; return if (s.broken) 3 else if (s.hits.isEmpty()) 0 else if (weak(pane) < SPREAD) 1 else 2 }

    /** a round through the pane at [u], [v] of its flat frame; [power]: 1 a pistol's; [out]: it was fired from the cabin. false: there is no glass there any more */
    fun hit(pane: Int, u: Float, v: Float, power: Float, seed: Int, out: Boolean = true): Boolean {
        val p = panes.getOrNull(pane) ?: return false; val s = st[pane]; if (s.broken || s.hits.size >= MOST) return false
        val n = (s.hits.maxOfOrNull { (it ushr 26) and 15 } ?: -1) + 1; val a = ((u - p.u0) / (p.u1 - p.u0) * 255f).roundToInt().coerceIn(0, 255); val b = ((v - p.v0) / (p.v1 - p.v0) * 255f).roundToInt().coerceIn(0, 255); val q = (power * 2f - 1f).roundToInt().coerceIn(0, 7)
        l.add((pane shl 30) or (min(15, n) shl 26) or (a shl 18) or (b shl 10) or (q shl 7) or ((if (out) 1 else 0) shl 6) or (seed and 63)); settle(); return true
    }
    /** new glass */
    fun mend() { made = (made + 1) and 255; l.clear(); sticky = 0; settle() }

    /** what it all comes to, from the list */
    private fun settle() {
        l.sortWith { a, b -> Integer.compareUnsigned(a, b) }; version++
        for (p in panes) { val s = st[p.i]; var h = l.filter { it ushr 30 == p.i }.toIntArray(); if (h.size > MOST) { val cut = h.drop(MOST).toSet(); l.removeAll(cut); h = h.copyOf(MOST) }
            val w = ArrayList<Float>(); var sum = 0f; val at = h.map { place(it) }; val soft = if (p.area < 0.5f) 1.15f else 1f
            for (k in h.indices) { var near = 0f; for (j in 0 until k) { val d = hypot(at[k][0] - at[j][0], at[k][1] - at[j][1]) / 0.11f; near += ex(-d * d) }; val e = Dice(h[k] * 31 + 7); e.f(); sum += BASE * soft * StrictMath.pow(power(h[k]).toDouble(), 0.9).toFloat() * e.r(0.9f, 1.12f) * (1f + 0.55f * min(1.6f, near)); w.add(sum); if (sum >= 1f || k == MOST - 1) { sticky = sticky or (1 shl p.i); break } }
            // the cracks of the rounds that were there already stay as they are
            var same = 0; while (same < min(s.hits.size, h.size) && s.hits[same] == h[same]) same++; while (s.cracks.size > same) { s.cracks.removeAt(s.cracks.size - 1); s.segs.removeAt(s.segs.size - 1) }
            if (same < h.size || h.size < s.hits.size) s.shards = null; s.hits = h; s.w = FloatArray(h.size) { w.getOrElse(it) { sum } }; s.broken = sticky ushr p.i and 1 == 1
        }
    }

    // ------------------------------------------------------------------------------------------------ told to the other phone
    fun pack(): ByteArray { val b = ByteArray(4 + l.size * 4); b[0] = FORM; b[1] = made.toByte(); b[2] = sticky.toByte(); b[3] = l.size.toByte(); for ((i, h) in l.withIndex()) for (k in 0..3) b[4 + i * 4 + k] = (h ushr (24 - k * 8)).toByte(); return b }
    private fun parse(b: ByteArray): IntArray? { if (b.size < 4 || b[0] != FORM) return null; val n = b[3].toInt() and 255; if (b.size < 4 + n * 4 || n > MOST * 3) return null; val h = IntArray(n) { i -> var x = 0; for (k in 0..3) x = (x shl 8) or (b[4 + i * 4 + k].toInt() and 255); x }; return if (h.any { it ushr 30 >= panes.size }) null else h }
    /** this and nothing else; false: it makes no sense */
    fun read(b: ByteArray): Boolean { val h = parse(b) ?: return false; made = b[1].toInt() and 255; sticky = b[2].toInt() and ((1 shl panes.size) - 1); l.clear(); l.addAll(h.distinct()); settle(); return true }
    /** what the other knows on top of what is known here (as often as one likes, in any order); newer glass goes before older. true: something changed */
    fun merge(b: ByteArray): Boolean {
        val h = parse(b) ?: return false; val g = ((b[1].toInt() and 255) - made + 256) and 255; if (g in 1..127) return read(b); if (g != 0) return false
        val s = b[2].toInt() and ((1 shl panes.size) - 1); val was = l.toList(); val bits = sticky; val more = h.filter { it !in l }.distinct(); if (more.isEmpty() && s or sticky == sticky) return false; val v = version; l.addAll(more); sticky = sticky or s; settle(); if (l == was && sticky == bits) { version = v; return false }; return true
    }

    // ------------------------------------------------------------------------------------------------ the cracks
    /** all the cracks there will ever be from these rounds, round by round; how much of each is there: [when] */
    fun cracks(pane: Int): List<List<Crack>> { val s = st[pane]; while (s.cracks.size < s.hits.size) grow(panes[pane], s, s.cracks.size); return s.cracks }
    private fun grow(p: Pane, s: State, i: Int) {
        val h = s.hits[i]; val at = place(h); val r = Dice(h xor 0x5bd1e995); val pw = power(h); val out = ArrayList<Crack>(); val mine = ArrayList<Float>(); val all = s.segs
        fun cut(x: Float, y: Float, a: Float, b: Float, own: Boolean): Float { var t = 2f
            fun one(q: FloatArray, n: Int) { var k = 0; while (k < n) { val cx = q[k]; val cy = q[k + 1]; val ex = q[k + 2] - cx; val ey = q[k + 3] - cy; val dx = a - x; val dy = b - y; val d = dx * ey - dy * ex; if (abs(d) > 1e-10f) { val u = ((cx - x) * ey - (cy - y) * ex) / d; val v = ((cx - x) * dy - (cy - y) * dx) / d; if (u > 0.001f && u < t && u <= 1f && v in 0f..1f) t = u }; k += 4 } }
            for (q in all) one(q, q.size); if (own) { val q = mine.toFloatArray(); one(q, q.size) }; return t }
        /** a way through the glass: nearly straight, in short straight bits, till it meets the frame or another crack */
        fun way(x0: Float, y0: Float, a0: Float, d0: Float, most: Float, own: Boolean): Pair<FloatArray, FloatArray> {
            val pts = ArrayList<Float>(); val ds = ArrayList<Float>(); var x = x0; var y = y0; var a = a0; var d = d0; pts.add(x); pts.add(y); ds.add(d); var k = 0
            while (d < most && k++ < 26) { val st = min(0.062f, 0.013f + 0.016f * r.f() + 0.11f * (d - d0 * 0.5f)); a += r.r(-0.13f, 0.13f) * (if (r.f() < 0.16f) 2.4f else 1f) + (a0 - a) * 0.25f; var nx = x + cs(a) * st; var ny = y + sn(a) * st; var end = false
                val c = cut(x, y, nx, ny, own && k > 1); if (c <= 1f) { nx = x + (nx - x) * c; ny = y + (ny - y) * c; end = true }
                if (!p.inside(nx, ny)) { var lo = 0f; var hi = 1f; for (q in 0..9) { val m = (lo + hi) / 2f; if (p.inside(x + (nx - x) * m, y + (ny - y) * m)) lo = m else hi = m }; nx = x + (nx - x) * lo; ny = y + (ny - y) * lo; end = true }
                d += hypot(nx - x, ny - y); x = nx; y = ny; pts.add(x); pts.add(y); ds.add(d); if (end) break }
            for (q in 0 until ds.size - 1) { mine.add(pts[q * 2]); mine.add(pts[q * 2 + 1]); mine.add(pts[q * 2 + 2]); mine.add(pts[q * 2 + 3]) }
            return pts.toFloatArray() to ds.toFloatArray()
        }
        val num = (if (i < 3) 8 else 6) + (r.f() * 3f).toInt() + (if (pw > 1.4f) 2 else 0); val turn = r.r(0f, 6.283f); val dirs = ArrayList<Float>(); for (k in 0 until num) dirs.add(turn + (k + r.r(-0.38f, 0.38f)) * 6.28318f / num)
        // one straight for the nearest hole of those that were there
        (0 until i).map { place(s.hits[it]) }.minByOrNull { hypot(it[0] - at[0], it[1] - at[1]) }?.takeIf { hypot(it[0] - at[0], it[1] - at[1]) in 0.03f..0.6f }?.let { q -> val a = at(q[1] - at[1], q[0] - at[0]); val w = dirs.indices.minByOrNull { k -> var o = abs(dirs[k] - a) % 6.28318f; if (o > 3.14159f) o = 6.28318f - o; o }!!; dirs[w] = a }
        val arms = ArrayList<Crack>(); val r0 = 0.005f * StrictMath.sqrt(pw.toDouble()).toFloat()
        for ((k, a) in dirs.withIndex()) {
            val runs = k % 3 == 0; val w = way(at[0] + cs(a) * r0, at[1] + sn(a) * r0, a, r0, 1.7f, true); val full = w.second.last(); val short = min(full, r.r(0.022f, 0.10f) * (0.6f + 0.4f * pw)); val g = Reach(i, short, full, if (runs) r.r(0.08f, 0.18f) else r.r(0.20f, 0.68f), if (runs) 0.26f else 0.24f); val c = Crack(w.first, w.second, g, null, r.f()); arms.add(c); out.add(c)
            // it forks
            if (r.f() < 0.5f && full > 0.10f) { val n = w.second.size; var q = 1 + (r.f() * min(n - 2, 6)).toInt(); q = q.coerceIn(1, n - 1); val x = w.first[q * 2]; val y = w.first[q * 2 + 1]; val b = at(y - w.first[q * 2 - 1], x - w.first[q * 2 - 2]) + (if (r.f() < 0.5f) -1f else 1f) * r.r(0.35f, 0.8f); val d = w.second[q]; val e = way(x, y, b, d, d + r.r(0.06f, 0.5f), true); if (e.second.size > 1) out.add(Crack(e.first, e.second, Reach(i, short, e.second.last(), min(0.8f, g.a + 0.08f), 0.24f), null, r.f(), g)) }
        }
        // bits of rings hung from arm to arm, close about the hole; more of them as the pane gives
        fun on(c: Crack, d: Float): FloatArray? { if (d >= c.d.last() || d <= c.d[0]) return null; var k = 1; while (c.d[k] < d) k++; val t = (d - c.d[k - 1]) / max(1e-6f, c.d[k] - c.d[k - 1]); return FloatArray(2) { c.p[k * 2 - 2 + it] + (c.p[k * 2 + it] - c.p[k * 2 - 2 + it]) * t } }
        val order = arms.indices.sortedBy { ((dirs[it] % 6.28318f) + 6.28318f) % 6.28318f }
        for (k in order.indices) { val a = arms[order[k]]; val b = arms[order[(k + 1) % order.size]]; var rad = r.r(0.013f, 0.024f); var j = 0
            while (j < 6) { val da = rad * r.r(0.9f, 1.1f); val db = rad * r.r(0.9f, 1.1f); if (r.f() < 0.80f - j * 0.11f) { val x = on(a, da); val y = on(b, db); if (x != null && y != null && hypot(x[0] - y[0], x[1] - y[1]) in 0.004f..rad * 1.25f) { val m = FloatArray(2) { (x[it] + y[it]) / 2f }; val z = hypot(m[0] - at[0], m[1] - at[1]); val f = 1f + r.r(0.0f, 0.10f); if (z > 0.003f) { m[0] = at[0] + (m[0] - at[0]) * f; m[1] = at[1] + (m[1] - at[1]) * f }
                    if (cut(x[0], x[1], m[0], m[1], false) > 1f && cut(m[0], m[1], y[0], y[1], false) > 1f && p.inside(m[0], m[1])) { val q = max(da, db); out.add(Crack(floatArrayOf(x[0], x[1], m[0], m[1], y[0], y[1]), floatArrayOf(q, q + 0.004f, q + 0.008f), a.by, b.by, r.f())) } } }
                rad *= r.r(1.5f, 1.95f); j++ } }
        s.cracks.add(out); s.segs.add(mine.toFloatArray())
    }
    /** when a crack gets [d] far: [t] is when each of the pane's rounds came; the last bit of a crack's way it creeps. 1e9: not with what has come so far */
    fun when_(pane: Int, g: Reach, d: Float, t: FloatArray): Float {
        val w = st[pane].w; var was = 0f; for (k in g.hit until w.size) { val r = g.at(w[k]); if (d <= r + 1e-5f) { val f = ((d - was) / max(1e-4f, r - was)).coerceIn(0f, 1f); return t[k] + (if (f <= 0.86f) 0.30f * f * sqrt(f) else 0.24f + (f - 0.86f) / 0.14f * CREEP) }; was = r }; return 1e9f
    }

    // ------------------------------------------------------------------------------------------------ the pieces
    /** the pieces a broken pane goes into, always the same for the same rounds; a few stay in the frame */
    fun shards(pane: Int): List<Shard> { val s = st[pane]; s.shards?.let { return it }; return shards(pane, s.hits).also { s.shards = it } }
    /** the same for any rounds (any thread) */ fun shards(pane: Int, hits: IntArray): List<Shard> = cut(panes[pane], hits)
    private fun cut(p: Pane, hits: IntArray): List<Shard> {
        var sd = 17; for (h in hits) sd = sd * 31 + h; val r = Dice(sd); val at = hits.map { place(it) }; val pts = ArrayList<FloatArray>(); val n = p.rim.size / 2
        fun free(x: Float, y: Float, d: Float) = pts.none { hypot(it[0] - x, it[1] - y) < d }
        // along the frame, small ones; round the holes, small ones in rings; between, bigger ones
        var go = 0.04f; for (k in 0 until n) { val ax = p.rim[k * 2]; val ay = p.rim[k * 2 + 1]; val ex = p.rim[(k + 1) % n * 2] - ax; val ey = p.rim[(k + 1) % n * 2 + 1] - ay; val e = hypot(ex, ey); while (go < e) { val x = ax + ex * go / e; val y = ay + ey * go / e; val d = r.r(0.014f, 0.042f); val a = x - ey / e * d; val b = y + ex / e * d; if (p.inside(a, b) && free(a, b, 0.035f)) pts.add(floatArrayOf(a, b, 1f)); go += r.r(0.09f, 0.21f) }; go -= e }
        val most = pts.size + 26 + (28 * min(1f, p.area)).toInt()
        for (h in at) { val a0 = r.r(0f, 6.28f); for (q in 0 until 3) { val a = a0 + (q + r.r(-0.3f, 0.3f)) * 2.0944f; val d = r.r(0.03f, 0.06f); val x = h[0] + cs(a) * d; val y = h[1] + sn(a) * d; if (pts.size < most && p.inside(x, y) && free(x, y, 0.03f)) pts.add(floatArrayOf(x, y, 0f)) } }
        while (pts.size < most) { var b: FloatArray? = null; var m = -1f; for (q in 0 until 5) { val x = r.r(p.u0, p.u1); val y = r.r(p.v0, p.v1); if (!p.inside(x, y)) continue; val d = pts.minOf { hypot(it[0] - x, it[1] - y) } / (0.40f + min(1f, 2.2f * (at.minOfOrNull { hypot(it[0] - x, it[1] - y) } ?: 1f))); if (d > m) { m = d; b = floatArrayOf(x, y, 0f) } }; if (b != null) pts.add(b) }
        val out = ArrayList<Shard>(); val w = FloatArray(6); val last = at.lastOrNull() ?: floatArrayOf(0f, 0f); val way = if (hits.isEmpty() || outward(hits.last())) 1f else -1f; var teeth = 0
        for ((k, q) in pts.withIndex()) {
            var c = p.rim; for ((j, o) in pts.withIndex()) { if (j == k || c.isEmpty()) continue; val mx = (q[0] + o[0]) / 2f; val my = (q[1] + o[1]) / 2f; val nx = o[0] - q[0]; val ny = o[1] - q[1]; val z = ArrayList<Float>(); var i = 0; val m = c.size / 2
                while (i < m) { val ax = c[i * 2]; val ay = c[i * 2 + 1]; val bx = c[(i + 1) % m * 2]; val by = c[(i + 1) % m * 2 + 1]; val da = (ax - mx) * nx + (ay - my) * ny; val db = (bx - mx) * nx + (by - my) * ny; if (da <= 0f) { z.add(ax); z.add(ay) }; if ((da <= 0f) != (db <= 0f)) { val t = da / (da - db); z.add(ax + (bx - ax) * t); z.add(ay + (by - ay) * t) }; i++ }; c = z.toFloatArray() }
            // corners that are hardly any, and pieces that are hardly any
            val l = ArrayList<FloatArray>(); for (i in 0 until c.size / 2) if (l.isEmpty() || hypot(c[i * 2] - l.last()[0], c[i * 2 + 1] - l.last()[1]) > 0.004f) l.add(floatArrayOf(c[i * 2], c[i * 2 + 1])); while (l.size > 1 && hypot(l[0][0] - l.last()[0], l[0][1] - l.last()[1]) <= 0.004f) l.removeAt(l.size - 1)
            while (l.size > 8) { val i = l.indices.minByOrNull { i -> val a = l[(i + l.size - 1) % l.size]; val b = l[i]; val d = l[(i + 1) % l.size]; abs((d[0] - a[0]) * (b[1] - a[1]) - (d[1] - a[1]) * (b[0] - a[0])) }!!; l.removeAt(i) }; if (l.size < 3) continue
            var ar = 0f; var cx = 0f; var cy = 0f; for (i in l.indices) { val a = l[i]; val b = l[(i + 1) % l.size]; val e = a[0] * b[1] - a[1] * b[0]; ar += e; cx += (a[0] + b[0]) * e; cy += (a[1] + b[1]) * e }; if (abs(ar) < 1.6e-4f) continue; cx /= 3f * ar; cy /= 3f * ar
            val mid = p.lift(cx, cy, w).copyOf(); val e = FloatArray(l.size * 3); var far = 0f; var inr = 9f; for (i in l.indices) { p.lift(l[i][0], l[i][1], w); for (z in 0..2) e[i * 3 + z] = w[z] - mid[z]; far = max(far, hypot(l[i][0] - cx, l[i][1] - cy)); val b = l[(i + 1) % l.size]; inr = min(inr, abs((b[0] - l[i][0]) * (l[i][1] - cy) - (b[1] - l[i][1]) * (l[i][0] - cx)) / max(1e-5f, hypot(b[0] - l[i][0], b[1] - l[i][1]))) }
            val tooth = q[2] == 1f && (if (p.area > 0.5f) 12 else 6) > teeth && l.maxOf { p.edge(it[0], it[1]) } < 0.12f && r.f() < 0.42f; if (tooth) teeth++; val dl = hypot(cx - last[0], cy - last[1]); val push = ex(-dl * 2.2f)
            val vn = (if (r.f() < 0.78f) way else -way) * (r.r(0.12f, 0.7f) + 1.5f * push * r.f()); val sx = r.r(-0.25f, 0.25f); val sy = r.r(-0.25f, 0.15f); val vv = FloatArray(3) { p.n[it] * vn + p.u[it] * sx + p.v[it] * sy }; val tw = r.r(-1f, 1f) * (1.5f + 6f * push); val tu = r.r(-1f, 1f) * (1.5f + 6f * push); val tn = r.r(-1.5f, 1.5f)
            out.add(Shard(e, mid.copyOf(3), mid.copyOfRange(3, 6), inr, far, tooth, dl * 0.16f + r.f() * 0.10f + 0.12f * p.edge(cx, cy).let { 1f - min(1f, it * 6f) }, vv, FloatArray(3) { p.u[it] * tu + p.v[it] * tw + p.n[it] * tn }, r.f()))
        }
        return out
    }
    companion object { /** rounds a pane can take at the very most */ const val MOST = 12; private const val BASE = 0.130f; /** from here the cracks run to the frame */ const val SPREAD = 0.40f; private const val FORM: Byte = 1; private const val CREEP = 22f
        /** how hard a gun is on the glass */ fun power(a: Arm) = when (a) { Arm.PISTOL -> 1f; Arm.RIFLE -> 1.5f; Arm.SNIPER -> 3f } }
}

/** The pieces of one pane falling: small thin plates that turn over in the air, strike with their corners and end up lying on what is under them. In steps of the same length
 *  always, so it ends the same way everywhere */
class Fall(val l: List<Shard>, private val on: Solids) {
    val n = l.size; val c = FloatArray(n * 3); /** how each is turned: columns */ val r = FloatArray(n * 9); private val v = FloatArray(n * 3); private val w = FloatArray(n * 3); /** 0 still in place, 1 on its way, 2 lies, 3 in the water, 4 a tooth */ val how = IntArray(n); private val calm = FloatArray(n); private val touch = FloatArray(n) { -9f }; private val was = FloatArray(n * 6); private val rung = IntArray(n); private val free = Array(n) { BooleanArray(l[it].p.size / 3) }; /** how far each corner was in the rubber of the frame at the start */ private val held = Array(n) { FloatArray(l[it].p.size / 3) }
    var t = 0f; private set; private var rest = 0f; var moving = n; private set; /** where one struck and how hard: x y z strength */ val clinks = ArrayList<FloatArray>(); private val q = FloatArray(3); private val nm = FloatArray(3); private val r0 = FloatArray(9); /** the way the last surface faced it */ private val push = FloatArray(n * 3)
    init { for (i in 0 until n) { l[i].c.copyInto(c, i * 3); l[i].v.copyInto(v, i * 3); l[i].w.copyInto(w, i * 3); r[i * 9] = 1f; r[i * 9 + 4] = 1f; r[i * 9 + 8] = 1f; if (l[i].tooth) { how[i] = 4; moving-- }; val a = i * 3; for (k in held[i].indices) { corner(i, k, q); val dx = q[0] - c[a]; val dy = q[1] - c[a + 1]; val dz = q[2] - c[a + 2]; val h = on.meet(c[a], c[a + 1], c[a + 2], dx, dy, dz, nm); if (h > 1f) free[i][k] = true else held[i][k] = -(dx * nm[0] + dy * nm[1] + dz * nm[2]) * (1f - h) + 0.002f } } }
    fun tick(dt: Float) { rest = min(rest + dt, 0.12f); while (rest >= H) { rest -= H; step() } }
    /** to the end at once */
    fun finish() { var k = 0; while (moving > 0 && k++ < 2400) step(); clinks.clear() }
    fun corner(i: Int, k: Int, o: FloatArray) { val p = l[i].p; val m = i * 9; for (z in 0..2) o[z] = c[i * 3 + z] + r[m + z] * p[k * 3] + r[m + 3 + z] * p[k * 3 + 1] + r[m + 6 + z] * p[k * 3 + 2] }
    fun step() {
        t += H; if (moving <= 0) return
        for (i in 0 until n) { if (how[i] == 0) { if (t < l[i].wait) continue; how[i] = 1 }; if (how[i] == 1) fly(i) }
    }
    private fun fly(i: Int) {
        val s = l[i]; val a = i * 3; val m = i * 9; v[a + 2] -= 9.81f * H; val sp = sqrt(v[a] * v[a] + v[a + 1] * v[a + 1] + v[a + 2] * v[a + 2]); val dr = 1f - min(0.2f, 0.16f * sp * H); for (z in 0..2) v[a + z] *= dr
        // turn
        r.copyInto(r0, 0, m, m + 9)
        val wx = w[a]; val wy = w[a + 1]; val wz = w[a + 2]; for (k in 0..2) { val x = r[m + k * 3]; val y = r[m + k * 3 + 1]; val z = r[m + k * 3 + 2]; r[m + k * 3] = x + (wy * z - wz * y) * H; r[m + k * 3 + 1] = y + (wz * x - wx * z) * H; r[m + k * 3 + 2] = z + (wx * y - wy * x) * H }; square(m)
        // the middle: never through anything
        val c0 = c[a]; val c1 = c[a + 1]; val c2 = c[a + 2]; var met = 0; val sx = v[a] * H; val sy = v[a + 1] * H; val sz = v[a + 2] * H
        if (go(a, sx, sy, sz)) { val nx = nm[0]; val ny = nm[1]; val nz = nm[2]; go(a, nx * GAP, ny * GAP, nz * GAP); strike(i, 0f, 0f, 0f, nx, ny, nz); met++ }
        // its corners: what sticks through is pushed back out, and is struck there
        var left = 0.014f; for (k in 0 until s.p.size / 3) { corner(i, k, q); val dx = q[0] - c[a]; val dy = q[1] - c[a + 1]; val dz = q[2] - c[a + 2]; val h = on.meet(c[a], c[a + 1], c[a + 2], dx, dy, dz, nm); if (h > 1f) { free[i][k] = true; continue }; val sunk = if (free[i][k]) 0f else held[i][k]
            val nx = nm[0]; val ny = nm[1]; val nz = nm[2]; val deep = min(left, -(dx * nx + dy * ny + dz * nz) * (1f - h) + 0.0004f - sunk); if (deep <= 0.0004f && sunk > 0f) continue; left -= deep
            val x0 = c[a]; val y0 = c[a + 1]; val z0 = c[a + 2]; go(a, nx * deep, ny * deep, nz * deep); val b = (c[a] - x0) * nx + (c[a + 1] - y0) * ny + (c[a + 2] - z0) * nz
            // wedged under something: it has to turn instead
            if (b < deep * 0.9f) { val u = 0.4f * deep / max(1e-4f, dx * dx + dy * dy + dz * dz) / H; w[a] += (dy * nz - dz * ny) * u; w[a + 1] += (dz * nx - dx * nz) * u; w[a + 2] += (dx * ny - dy * nx) * u }
            strike(i, dx, dy, dz, nx, ny, nz); met++ }
        // pushed round a corner and through, or too far into something to be pushed out: not that way, it stays where it was a moment ago
        if (left <= 0f || met > 0 && stuck(i)) { c[a] = c0; c[a + 1] = c1; c[a + 2] = c2; r0.copyInto(r, m) } else if (met > 0 && on.meet(c0, c1, c2, c[a] - c0, c[a + 1] - c1, c[a + 2] - c2, nm) <= 1f) { c[a] = c0; c[a + 1] = c1; c[a + 2] = c2 }
        if (c[a + 2] < -0.05f || abs(c[a + 1]) > 3f || c[a] > 6f || c[a] < -1.25f) { how[i] = 3; moving--; return }
        if (met > 0) { val k = 1f - (if (t > 4f) 14f else 5f) * H; for (z in 0..2) { w[a + z] *= k; v[a + z] *= 1f - (1f - k) * 0.35f } }
        // lies: it hasn't got anywhere for a while, and something holds it
        if (met > 0) touch[i] = t; calm[i] += H; if (calm[i] >= 0.2f) { calm[i] = 0f; val g6 = i * 6; var d = 0f; var e = 0f; for (z in 0..2) { val q0 = c[a + z] - was[g6 + z]; d += q0 * q0; val q1 = r[m + z] - was[g6 + 3 + z]; e += q1 * q1; was[g6 + z] = c[a + z]; was[g6 + 3 + z] = r[m + z] }; val k = if (t > 8f) 1e6f else if (t > 5f) 60f else if (t > 3f) 6f else 1f; if (d < 4e-6f * k && e < 1.6e-3f * k && t - touch[i] < 0.05f) { if (borne(i) || t > 12f) { how[i] = 2; moving-- } else { val o = l[i].seed * 97f + t * 5f; v[a] += cs(o) * 0.35f + push[a] * 0.5f; v[a + 1] += sn(o) * 0.35f + push[a + 1] * 0.5f; v[a + 2] += 0.25f; for (z in 0..2) w[a + z] += sn(o * (2.3f + z)) * 5f } } }
    }
    /** something is under it, not only beside it: under its middle, a corner, half way out or half way along an edge */
    private fun borne(i: Int): Boolean { val a = i * 3; val m = l[i].p.size / 3; for (k in 0 until m) { corner(i, k, q); val x = q[0]; val y = q[1]; val z = q[2]; corner(i, (k + 1) % m, q); if (under(c[a], c[a + 1], c[a + 2]) || under(x, y, z) || under((x + c[a]) / 2f, (y + c[a + 1]) / 2f, (z + c[a + 2]) / 2f) || under((x + q[0]) / 2f, (y + q[1]) / 2f, (z + q[2]) / 2f)) return true }; return false }
    private fun under(x: Float, y: Float, z: Float) = on.meet(x, y, z + 0.008f, 0f, 0f, -0.018f, nm) <= 1f
    /** one of its corners is still well inside something */
    private fun stuck(i: Int): Boolean { val a = i * 3; for (k in free[i].indices) { corner(i, k, q); val dx = q[0] - c[a]; val dy = q[1] - c[a + 1]; val dz = q[2] - c[a + 2]; val h = on.meet(c[a], c[a + 1], c[a + 2], dx, dy, dz, nm); if (h <= 1f && -(dx * nm[0] + dy * nm[1] + dz * nm[2]) * (1f - h) > 0.006f + (if (free[i][k]) 0f else held[i][k])) return true }; return false }
    /** its middle moves so far, but never up to a surface; true: one was there (its side in nm) */
    private fun go(a: Int, x: Float, y: Float, z: Float): Boolean {
        val l = sqrt(x * x + y * y + z * z); if (l < 1e-9f) return false; val k = 1f + GAP * 2f / l; val h = on.meet(c[a], c[a + 1], c[a + 2], x * k, y * k, z * k, nm)
        val m = if (h > 1f) 1f else max(0f, h * k - GAP / l).coerceAtMost(1f); c[a] += x * m; c[a + 1] += y * m; c[a + 2] += z * m; return h <= 1f }
    /** a blow at [x] from its middle, off a surface that faces n: it bounces a little, drags, turns */
    private fun strike(i: Int, x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) {
        val a = i * 3; push[a] = nx; push[a + 1] = ny; push[a + 2] = nz; val inv = 1f / (l[i].far * l[i].far * 0.30f + 1e-5f); val px = v[a] + w[a + 1] * z - w[a + 2] * y; val py = v[a + 1] + w[a + 2] * x - w[a] * z; val pz = v[a + 2] + w[a] * y - w[a + 1] * x; val vn = px * nx + py * ny + pz * nz; if (vn >= 0f) return
        fun arm(ax: Float, ay: Float, az: Float): Float { val b = y * az - z * ay; val c = z * ax - x * az; val d = x * ay - y * ax; return 1f / (1f + (b * b + c * c + d * d) * inv) }
        val j = -(1f + (if (vn < -0.35f) 0.28f else 0f)) * vn * arm(nx, ny, nz); var tx = px - nx * vn; var ty = py - ny * vn; var tz = pz - nz * vn; val tl = sqrt(tx * tx + ty * ty + tz * tz); var f = 0f; if (tl > 1e-5f) { tx /= tl; ty /= tl; tz /= tl; f = min(0.42f * j, tl * arm(tx, ty, tz)) }
        val jx = nx * j - tx * f; val jy = ny * j - ty * f; val jz = nz * j - tz * f; v[a] += jx; v[a + 1] += jy; v[a + 2] += jz; w[a] += (y * jz - z * jy) * inv; w[a + 1] += (z * jx - x * jz) * inv; w[a + 2] += (x * jy - y * jx) * inv
        val ws = sqrt(w[a] * w[a] + w[a + 1] * w[a + 1] + w[a + 2] * w[a + 2]); if (ws > 26f) for (k in 0..2) w[a + k] *= 26f / ws
        if (vn < -0.7f && rung[i] < 2 && clinks.size < 24) { rung[i]++; clinks.add(floatArrayOf(c[a] + x, c[a + 1] + y, c[a + 2] + z, min(1f, -vn / 5f) * min(1f, l[i].far * 9f))) }
    }
    private fun square(m: Int) { var k = 1f / sqrt(r[m] * r[m] + r[m + 1] * r[m + 1] + r[m + 2] * r[m + 2]); for (z in 0..2) r[m + z] *= k; val d = r[m] * r[m + 3] + r[m + 1] * r[m + 4] + r[m + 2] * r[m + 5]; for (z in 0..2) r[m + 3 + z] -= r[m + z] * d; k = 1f / sqrt(r[m + 3] * r[m + 3] + r[m + 4] * r[m + 4] + r[m + 5] * r[m + 5]); for (z in 0..2) r[m + 3 + z] *= k
        r[m + 6] = r[m + 1] * r[m + 5] - r[m + 2] * r[m + 4]; r[m + 7] = r[m + 2] * r[m + 3] - r[m] * r[m + 5]; r[m + 8] = r[m] * r[m + 4] - r[m + 1] * r[m + 3] }
    companion object { const val H = 1f / 120f; private const val GAP = 0.0006f }
}

/** The windscreen of the launch you are on, yours or the one you ride in. One thread (the one that draws), but for [fit] and [ground] */
object WindscreenLife {
    /** floats a corner of what is drawn: where 3, normal 3, along 3, numbers 4 */ const val OUT = 13; const val THICK = 0.0055f; /** where the dashboard ends */ private const val IN = 1.846f; private const val FLOOR = 0.36f
    @Volatile var screen: Windscreen? = null; private set; @Volatile private var on: Solids? = null; /** somebody has to read the boat for the pieces to fall on */ @Volatile var wantsGround = false; private set
    private val falls = arrayOfNulls<Fall>(3); private var times = HashMap<Int, Float>(); private var drawn = -1; private var late: ByteArray? = null
    /** its own clock, for the cracks */ var now = 0f; private set
    /** goes up when the lines have to be made again; the pieces: while [falling] every frame */ var lines = 0; private set; val falling get() = falls.any { it != null && it.moving > 0 }; /** a pane went, or came back */ var pieces = 0; private set
    /** for the ear, emptied by who listens: x y z strength (boat frame) */ val clinks = ArrayList<FloatArray>(); /** splinters to throw: x y z, the way they fly 3, how many (boat frame) */ val chips = ArrayList<FloatArray>()
    val version get() = screen?.version ?: 0; val any get() = (screen?.size ?: 0) > 0

    /** the boat's glass is read ([g]: glass.mesh): its front panes are found, once; -> what is left of it without them, then each pane alone (null: there are none) */
    fun fit(g: FloatArray): List<FloatArray>? {
        val of = IntArray(g.size / 36); val p = Pane.find(g, of); if (p.isEmpty()) return null; if (screen == null) screen = Windscreen(p)
        return (-1 until p.size).map { w -> val s = of.indices.filter { of[it] == w }; val o = FloatArray(s.size * 36); for ((k, t) in s.withIndex()) System.arraycopy(g, t * 36, o, k * 36, 36); o }
    }
    /** what the pieces fall on: the launch's body and her cabin (any thread; takes a moment) */
    fun ground(meshes: List<FloatArray>) { val s = screen ?: return; on = solids(meshes, s.panes); wantsGround = false }
    /** with the ledge, and a floor inside the dashboard and the bow in front of it: what slips down a gap there stays there, unseen */
    fun solids(meshes: List<FloatArray>, p: List<Pane>) = Solids(meshes, 12, shelf(p) + floatArrayOf(1.45f, -0.95f, FLOOR, 2.3f, -0.95f, FLOOR, 2.3f, 0.95f, FLOOR, 1.45f, -0.95f, FLOOR, 2.3f, 0.95f, FLOOR, 1.45f, 0.95f, FLOOR))
    /** the slot between the dashboard and the glass is open in the model: a black ledge closes it (triangles) */
    fun shelf(p: List<Pane>): FloatArray { val c = p.firstOrNull() ?: return FloatArray(0); val o = ArrayList<Float>(); val w = FloatArray(6); val v = c.v0 + 0.004f; var y = -0.60f; fun x(y: Float) = c.lift(y, v, w)[0] - 0.012f
        while (y < 0.59f) { val b = y + 0.1f; for (q in listOf(IN to y, x(y) to y, x(b) to b, IN to y, x(b) to b, IN to b)) { o.add(q.first); o.add(q.second); o.add(if (q.first == IN) 1.1684f else 1.1808f) }; y = b }; return o.toFloatArray() }

    /** a ray in the boat's frame ([d]: length 1) -> pane, u, v, how far, where 3, normal towards the shooter 3, 1 if it leaves the cabin; null: past it, or that pane is gone */
    fun ray(o: FloatArray, d: FloatArray): FloatArray? {
        val s = screen ?: return null; var b = 1e9f; var at = -1; for (p in s.panes) { if (s.broken(p.i)) continue; val t = p.ray(o, d); if (t > 0f && t < b) { b = t; at = p.i } }; if (at < 0) return null
        val p = s.panes[at]; val x = FloatArray(3) { o[it] + d[it] * b }; val uv = FloatArray(2); p.flat(x, uv); val w = p.lift(uv[0], uv[1], FloatArray(6)); val out = w[3] * d[0] + w[4] * d[1] + w[5] * d[2] > 0f; val k = if (out) -1f else 1f
        return floatArrayOf(at.toFloat(), uv[0], uv[1], b, x[0], x[1], x[2], w[3] * k, w[4] * k, w[5] * k, if (out) 1f else 0f)
    }
    /** a round fired from inside the cabin and forward leaves through the glass, whatever: standing with one's head at the ceiling the sights are level with the top of the frame, and a round that
     *  went a finger over it, or into a pillar, left the screen whole for ever. The nearest place of a pane to the way it goes; null: a pane that is gone already is in its way, or it goes out at the back */
    fun outward(o: FloatArray, d: FloatArray): FloatArray? {
        val s = screen ?: return null; fun first(e: FloatArray): Int { var b = 1e9f; var at = -1; for (p in s.panes) { val t = p.ray(o, e); if (t > 0f && t < b) { b = t; at = p.i } }; return at }
        val a = first(d); if (a >= 0) return if (s.broken(a)) null else ray(o, d); if (!Aboard.inCabin(o[0], o[1]) || d[0] < 0.55f) return null
        val y = atan2(d[1], d[0]); val z = asin(d[2].coerceIn(-1f, 1f)); for (n in 1..9) for ((u, v) in listOf(0f to -1f, 1f to 0f, -1f to 0f, 1f to -1f, -1f to -1f, 0f to 1f)) { val q = y + u * n * 0.03f; val w = z + v * n * 0.03f; val e = floatArrayOf(cos(q) * cos(w), sin(q) * cos(w), sin(w)); val k = first(e); if (k >= 0) return if (s.broken(k)) null else ray(o, e) }
        return null
    }
    /** which front pane a place of the boat's glass is on, -1 none (broken ones too) */
    fun paneAt(p: FloatArray, reach: Float = 0.03f): Int { val s = screen ?: return -1; val uv = FloatArray(2); val w = FloatArray(6); for (q in s.panes) { q.flat(p, uv); if (!q.inside(uv[0], uv[1]) && q.edge(uv[0], uv[1]) > 0.02f) continue; q.lift(uv[0], uv[1], w); if (hypot(hypot(w[0] - p[0], w[1] - p[1]), w[2] - p[2]) < reach) return q.i }; return -1 }
    fun isScreen(p: FloatArray) = paneAt(p) >= 0
    /** there is nothing there any more: a round goes on through */ fun open(p: FloatArray): Boolean { val i = paneAt(p); return i >= 0 && screen!!.broken(i) }
    /** it isn't drawn with the boat's glass any more */ fun gone(pane: Int) = falls[pane] != null

    /** a round through it, from [ray]; false: it does nothing */
    fun hit(at: FloatArray, power: Float, seed: Int) = hit(at[0].toInt(), at[1], at[2], power, seed, at[10] > 0.5f)
    fun hit(pane: Int, u: Float, v: Float, power: Float, seed: Int, out: Boolean = true): Boolean { val s = screen ?: return false; if (!s.hit(pane, u, v, power, seed, out)) return false; seen(false); return true }
    fun pack(): ByteArray? = screen?.pack()
    /** what the other phone tells, as often as it likes; true: something is new here too */
    fun take(b: ByteArray): Boolean { val s = screen ?: run { late = b; return false }; if (!s.merge(b)) return false; seen(false); return true }
    /** another launch, or this one as it was left ([b] null: whole): there at once, nothing falls */
    fun board(b: ByteArray?) { val s = screen ?: run { late = b; return }; clear(); if (b == null || !s.read(b)) { val v = s.pack(); v[2] = 0; v[3] = 0; s.read(v.copyOf(4)) }; seen(true) }
    fun mend() { screen?.mend() ?: return; seen(false) }
    private fun clear() { falls.fill(null); asked.fill(null); ready.clear(); times.clear(); pieces++ }

    private val keys = Array(3) { IntArray(0) }; private var old = false
    private fun seen(was: Boolean) {
        val s = screen ?: return; val l = HashMap<Int, Float>(); val w = FloatArray(6)
        for (p in s.panes) for (h in s.hits(p.i)) { val t = times[h]; l[h] = t ?: if (was) now - 100f else now; if (t == null && !was) { val a = s.place(h); p.lift(a[0], a[1], w); val k = if (s.outward(h)) 1f else -1f; chips.add(floatArrayOf(w[0], w[1], w[2], w[3] * k, w[4] * k, w[5] * k, 14f)); chips.add(floatArrayOf(w[0], w[1], w[2], -w[3] * k, -w[4] * k, -w[5] * k, 6f)) } }
        times = l; if (was) old = true; if (s.size > 0 && on == null) wantsGround = true; lines++; while (chips.size > 40) chips.removeAt(0); burst()
    }
    /** who works out how a pane goes to pieces, so that no frame waits for it: for the time being whoever asks */ @Volatile var aside: (() -> Unit) -> Unit = { it() }
    private class Gone(val pane: Int, val hits: IntArray, val fall: Fall, val was: Boolean); private val ready = java.util.concurrent.ConcurrentLinkedQueue<Gone>(); private val asked = arrayOfNulls<IntArray>(3)
    /** a pane that has gone comes down (once there is something for it to fall on) */
    private fun burst() {
        val s = screen ?: return; val g = on; for (p in s.panes) { val i = p.i; val f = falls[i]
            if (!s.broken(i)) { asked[i] = null; if (f != null) { falls[i] = null; pieces++; lines++ }; continue }; val h = s.hits(i); if (g == null || f != null && keys[i].contentEquals(h) || asked[i].contentEquals(h)) continue
            asked[i] = h; val was = old || f != null && f.moving == 0; val upTo = f?.t ?: 0f; aside { try { val n = Fall(s.shards(i, h), g); if (was) n.finish() else while (n.t < upTo && n.moving > 0) n.step(); ready.add(Gone(i, h, n, was || upTo > 0f)) } catch (_: Throwable) { } } }
        if (g != null) old = false; down()
    }
    private fun down() { while (true) { val r = ready.poll() ?: return; val s = screen ?: return; val i = r.pane; if (i >= s.panes.size || !s.broken(i) || !s.hits(i).contentEquals(r.hits)) continue
        if (r.was) r.fall.clinks.clear() else { val p = s.panes[i]; for (q in r.fall.l.indices step 4) { val c = r.fall.l[q]; chips.add(floatArrayOf(c.c[0], c.c[1], c.c[2], c.n[0], c.n[1], c.n[2], 3f)) }; clinks.add(floatArrayOf(p.o[0], p.o[1], p.o[2], 1f)) }
        falls[i] = r.fall; keys[i] = r.hits; pieces++; lines++ } }
    fun tick(dt: Float) {
        if (late != null && screen != null) { val b = late; late = null; board(b) }; val s = screen ?: return; if (s.size == 0) return; now += dt; if (on != null && s.panes.any { s.broken(it.i) && falls[it.i] == null }) burst(); down()
        for (f in falls) if (f != null && f.moving > 0) { f.tick(dt); if (f.moving == 0) pieces++; clinks.addAll(f.clinks); f.clinks.clear() }; while (clinks.size > 32) clinks.removeAt(0)
    }
    /** for a test: as at the start */ fun reset() { screen = null; on = null; wantsGround = false; clear(); now = 0f; clinks.clear(); chips.clear(); late = null; old = false }

    // ------------------------------------------------------------------------------------------------ what is drawn, as triangles
    /** grows as needed */ class Tris(var a: FloatArray = FloatArray(OUT * 6 * 256)) { var n = 0; fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, tx: Float, ty: Float, tz: Float, q0: Float, q1: Float, q2: Float, q3: Float) { if (n + OUT > a.size) a = a.copyOf(a.size * 2); val b = a; var i = n; b[i++] = x; b[i++] = y; b[i++] = z; b[i++] = nx; b[i++] = ny; b[i++] = nz; b[i++] = tx; b[i++] = ty; b[i++] = tz; b[i++] = q0; b[i++] = q1; b[i++] = q2; b[i++] = q3; n = i } }
    /** holes and cracks of the panes that stand. Kinds (the last number's whole part): 0 a crack: which edge of its ribbon, when it comes, how open, | 1 a hole: across -1..1 twice, | 4 the ledge */
    fun lines(o: Tris) {
        o.n = 0; val s = screen ?: return; if (s.size == 0) return; val a = FloatArray(6); val b = FloatArray(6)
        for (p in s.panes) { if (gone(p.i)) continue; val h = s.hits(p.i); if (h.isEmpty()) continue; val t = FloatArray(h.size) { times[h[it]] ?: (now - 100f) }
            for (l in s.cracks(p.i)) for (c in l) { val n = c.d.size; p.lift(c.p[0], c.p[1], a); var ta = c.time(s, p.i, 0, t); if (ta > 1e8f) continue; for (k in 1 until n) { if (ta > 1e8f) break; val tb = c.time(s, p.i, k, t); val open0 = open(c, k - 1); val open1 = if (k == n - 1) open(c, k) * 0.4f else open(c, k); p.lift(c.p[k * 2], c.p[k * 2 + 1], b)
                    // the bit it is in the middle of: as far as it will get
                    val e = if (tb > 1e8f) { val r = c.by.at(s.weak(p.i)); ((r - c.d[k - 1]) / max(1e-5f, c.d[k] - c.d[k - 1])).coerceIn(0f, 1f) } else 1f; if (e <= 0.02f || tb > 1e8f && c.two != null) break
                    if (e < 1f) for (z in 0..5) b[z] = a[z] + (b[z] - a[z]) * e; val te = if (tb > 1e8f) ta + 0.05f else tb; var dx = b[0] - a[0]; var dy = b[1] - a[1]; var dz = b[2] - a[2]; val g = max(1e-6f, sqrt(dx * dx + dy * dy + dz * dz)); dx /= g; dy /= g; dz /= g; val sd = ((c.seed * 97f + k * 0.618f) % 1f) * 0.98f
                    fun v(q: FloatArray, side: Float, w: Float, op: Float) = o.v(q[0], q[1], q[2], q[3], q[4], q[5], dx, dy, dz, side, w, op, sd)
                    v(a, -1f, ta, open0); v(a, 1f, ta, open0); v(b, 1f, te, open1); v(a, -1f, ta, open0); v(b, 1f, te, open1); v(b, -1f, te, open1); if (tb > 1e8f) break; System.arraycopy(b, 0, a, 0, 6); ta = tb } }
            for (z in h) { val w = s.place(z); p.lift(w[0], w[1], a); val k = if (s.outward(z)) 1f else -1f; val r = 0.058f * StrictMath.pow(s.power(z).toDouble(), 0.4).toFloat(); val d = Dice(z); d.f(); val g = d.f() * 0.98f; var ux = p.u[0]; var uy = p.u[1]; var uz = p.u[2]; val q = ux * a[3] + uy * a[4] + uz * a[5]; ux -= a[3] * q; uy -= a[4] * q; uz -= a[5] * q; val vx = a[4] * uz - a[5] * uy; val vy = a[5] * ux - a[3] * uz; val vz = a[3] * uy - a[4] * ux
                fun v(x: Float, y: Float) = o.v(a[0] + (ux * x + vx * y) * r, a[1] + (uy * x + vy * y) * r, a[2] + (uz * x + vz * y) * r, a[3] * k, a[4] * k, a[5] * k, ux, uy, uz, x, y, r, 1f + g)
                v(-1f, -1f); v(1f, -1f); v(1f, 1f); v(-1f, -1f); v(1f, 1f); v(-1f, 1f) } }
    }
    private fun open(c: Crack, k: Int) = if (c.two != null) 0.55f else 1f - 0.55f * min(1f, c.d[k] / 0.5f)
    private fun Crack.time(s: Windscreen, pane: Int, k: Int, t: FloatArray): Float { val a = s.when_(pane, by, d[if (two != null) 0 else k], t); if (a > 1e8f) return a; if (stem != null) return max(a, s.when_(pane, stem, d[0], t) + 0.05f); if (two == null) return a; val b = s.when_(pane, two, d[0], t); return if (b > 1e8f) b else max(a, b) + 0.02f + (d[k] - d[0]) * 6f }
    /** the pieces, where they are now. Kinds: 2 a face: 0 at its rim 1 in the middle, how far that is, | 3 its broken edge: 0 below 1 above, | 4 the ledge */
    fun pieces(o: Tris) {
        o.n = 0; val s = screen ?: return; if (falls.all { it == null }) return; val q = Array(8) { FloatArray(3) }
        val l = shelf(s.panes); for (k in 0 until l.size / 3) o.v(l[k * 3], l[k * 3 + 1], l[k * 3 + 2], 0f, 0f, 1f, 1f, 0f, 0f, 0f, 0f, 0f, 4f)          // first: the pieces lie on it
        for (f in falls) { if (f == null) continue
            for (i in 0 until f.n) { if (f.how[i] == 3) continue; val g = f.l[i]; val m = i * 9; val n = g.p.size / 3; val r = f.r; val nx = r[m] * g.n[0] + r[m + 3] * g.n[1] + r[m + 6] * g.n[2]; val ny = r[m + 1] * g.n[0] + r[m + 4] * g.n[1] + r[m + 7] * g.n[2]; val nz = r[m + 2] * g.n[0] + r[m + 5] * g.n[1] + r[m + 8] * g.n[2]
                // it lies on its lower face
                val up = 0.5f * THICK * (nz * 4f).coerceIn(-1f, 1f); val a = up - THICK / 2f; val b = up + THICK / 2f; for (k in 0 until n) f.corner(i, k, q[k]); val x = f.c[i * 3]; val y = f.c[i * 3 + 1]; val z = f.c[i * 3 + 2]; val sd = g.seed * 0.98f
                for (k in 0 until n) { val c = q[k]; val d = q[(k + 1) % n]; var tx = d[0] - c[0]; var ty = d[1] - c[1]; var tz = d[2] - c[2]; val tl = max(1e-6f, sqrt(tx * tx + ty * ty + tz * tz)); tx /= tl; ty /= tl; tz /= tl
                    for (e in 0..1) { val h = if (e == 0) a else b; val u = if (e == 0) -1f else 1f; fun v(p0: Float, p1: Float, p2: Float, w: Float) = o.v(p0 + nx * h, p1 + ny * h, p2 + nz * h, nx * u, ny * u, nz * u, tx, ty, tz, w, g.inr, u, 2f + sd)
                    v(c[0], c[1], c[2], 0f); v(d[0], d[1], d[2], 0f); v(x, y, z, 1f) }
                    val sx = ty * nz - tz * ny; val sy = tz * nx - tx * nz; val sz = tx * ny - ty * nx; val e = 3f + (g.seed * 7.3f + k * 0.37f) % 0.98f; fun v(p: FloatArray, h: Float, w: Float, l: Float) = o.v(p[0] + nx * h, p[1] + ny * h, p[2] + nz * h, sx, sy, sz, nx, ny, nz, w, l, tl, e)
                    v(c, a, 0f, 0f); v(d, a, 0f, 1f); v(d, b, 1f, 1f); v(c, a, 0f, 0f); v(d, b, 1f, 1f); v(c, b, 1f, 0f) } } }
    }
}
