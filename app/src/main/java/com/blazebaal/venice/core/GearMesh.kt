// The nets' and traps' own shapes, made from numbers for the generic shader (12 floats a corner): a trap, the cork that floats a net,
// the flag at its ends, the curtain that hangs from the hands to the water, and the heap it makes on the deck. Pure.
package com.blazebaal.venice.core

import kotlin.math.*

object GearMesh {
    private fun tube(m: MeshBuilder, p: FloatArray, r: Float, seg: Int) {
        val n = p.size / 3; for (i in 0 until n - 1) { val a = i * 3; var dx = p[a + 3] - p[a]; var dy = p[a + 4] - p[a + 1]; var dz = p[a + 5] - p[a + 2]; val l = sqrt(dx * dx + dy * dy + dz * dz); if (l < 1e-6f) continue; dx /= l; dy /= l; dz /= l
            var ux = -dy; var uy = dx; var uz = 0f; var ul = sqrt(ux * ux + uy * uy); if (ul < 0.05f) { ux = 1f; uy = 0f; ul = 1f }; ux /= ul; uy /= ul; val vx = dy * uz - dz * uy; val vy = dz * ux - dx * uz; val vz = dx * uy - dy * ux
            for (s in 0 until seg) { val t0 = s * 6.2831855f / seg; val t1 = (s + 1) * 6.2831855f / seg; fun c(q: Int, t: Float) { val e = cos(t); val f = sin(t); val nx = ux * e + vx * f; val ny = uy * e + vy * f; val nz = uz * e + vz * f; m.cv(p[a + q] + nx * r, p[a + q + 1] + ny * r, p[a + q + 2] + nz * r, nx, ny, nz) }; c(0, t0); c(0, t1); c(3, t1); c(0, t0); c(3, t1); c(3, t0) } }
    }
    /** a round trap lying across you, 74 cm long: hoops, bars, netting, the funnel at one end */
    fun trap(): FloatArray {
        val m = MeshBuilder(9000); val r = 0.20f; val l = 0.37f; m.color(0.42f, 0.25f, 0.10f, 0.25f)
        for (k in 0..3) { val x = -l + 2 * l * k / 3f; val p = FloatArray(17 * 3); for (i in 0..16) { val a = i * 6.2831855f / 16; p[i * 3] = x; p[i * 3 + 1] = cos(a) * r; p[i * 3 + 2] = sin(a) * r }; tube(m, p, 0.0075f, 6) }
        for (k in 0..5) { val a = k * 1.0472f; tube(m, floatArrayOf(-l, cos(a) * r, sin(a) * r, l, cos(a) * r, sin(a) * r), 0.006f, 5) }
        m.color(0.16f, 0.30f, 0.20f, 0.05f)
        for (d in intArrayOf(-1, 1)) for (k in 0..11) { val p = FloatArray(9 * 3); for (i in 0..8) { val a = k * 0.5236f + d * i * 0.40f; p[i * 3] = -l + 2 * l * i / 8f; p[i * 3 + 1] = cos(a) * r * 0.985f; p[i * 3 + 2] = sin(a) * r * 0.985f }; tube(m, p, 0.0016f, 3) }
        // the ends: shut on one side, the funnel on the other
        for (k in 0..7) { val a = k * 0.7854f; tube(m, floatArrayOf(l, cos(a) * r, sin(a) * r, l * 0.35f, cos(a) * 0.055f, sin(a) * 0.055f), 0.0016f, 3); tube(m, floatArrayOf(-l, cos(a) * r, sin(a) * r, -l, 0f, 0f), 0.0016f, 3) }
        return m.floats()
    }
    /** the landing net's hoop, one metre in radius in the plane of x and y, its tube [t] of that; the handle comes to it from -x */
    fun hoop(t: Float): FloatArray { val m = MeshBuilder(9000); m.color(0.62f, 0.65f, 0.68f, 0.7f); val n = 48; val p = FloatArray((n + 1) * 3); for (i in 0..n) { val a = i * 6.2831855f / n; p[i * 3] = cos(a); p[i * 3 + 1] = sin(a) }; tube(m, p, t, 9)
        // the socket the handle turns in
        m.color(0.08f, 0.09f, 0.10f, 0.35f); tube(m, floatArrayOf(-1.16f, 0f, 0f, -1.0f, 0f, 0f), t * 1.9f, 9); tube(m, floatArrayOf(-0.995f, -0.10f, 0f, -1.012f, 0f, 0f, -0.995f, 0.10f, 0f), t * 1.6f, 8); return m.floats() }
    const val INNER = 1.45f
    /** its handle, from the hand (0) towards the hoop (+x): the outer tube with its grip, and the inner one that slides out of it (from its own far end back) */
    fun netHandle(): FloatArray { val m = MeshBuilder(3000); m.color(0.09f, 0.10f, 0.12f, 0.12f); tube(m, floatArrayOf(-0.13f, 0f, 0f, -0.125f, 0f, 0f, 0.13f, 0f, 0f, 0.135f, 0f, 0f), 0.0155f, 12); m.color(0.10f, 0.22f, 0.42f, 0.65f); tube(m, floatArrayOf(-0.20f, 0f, 0f, 0.44f, 0f, 0f), 0.0125f, 12)
        m.color(0.75f, 0.10f, 0.07f, 0.4f); tube(m, floatArrayOf(0.415f, 0f, 0f, 0.445f, 0f, 0f), 0.0150f, 12); ends(m, -0.13f, 0.0155f, -1f); ends(m, -0.20f, 0.0125f, -1f); return m.floats() }
    fun netInner(): FloatArray { val m = MeshBuilder(1200); m.color(0.66f, 0.69f, 0.72f, 0.75f); tube(m, floatArrayOf(-INNER, 0f, 0f, 0f, 0f, 0f), 0.0095f, 10); return m.floats() }
    private fun ends(m: MeshBuilder, x: Float, r: Float, s: Float) { for (k in 0 until 12) { val a = k * 0.5235988f; val b = a + 0.5235988f; m.cv(x, 0f, 0f, s, 0f, 0f); if (s > 0) { m.cv(x, cos(a) * r, sin(a) * r, s, 0f, 0f); m.cv(x, cos(b) * r, sin(b) * r, s, 0f, 0f) } else { m.cv(x, cos(b) * r, sin(b) * r, s, 0f, 0f); m.cv(x, cos(a) * r, sin(a) * r, s, 0f, 0f) } } }
    /** a mooring pole of the fishermen's berth, its foot at z 0 (the water): blue and white turning round it, a gilded cap */
    fun pole(high: Float): FloatArray { val m = MeshBuilder(20000); val seg = 16; val n = 64; val r = 0.13f
        for (i in 0 until n) for (s in 0 until seg) { val z0 = -1.5f + (high + 1.5f) * i / n; val z1 = -1.5f + (high + 1.5f) * (i + 1) / n; val a = s * 6.2831855f / seg; val b = a + 6.2831855f / seg; val w = ((a + (z0 + z1) * 1.9f) / 3.1415927f).let { it - floor(it) }; if (z1 < 0.35f) m.color(0.10f, 0.12f, 0.08f, 0.5f) else if (w < 0.5f) m.color(0.05f, 0.20f, 0.50f, 0.45f) else m.color(0.88f, 0.88f, 0.84f, 0.4f)
            m.cv(cos(a) * r, sin(a) * r, z0, cos(a), sin(a), 0f); m.cv(cos(b) * r, sin(b) * r, z0, cos(b), sin(b), 0f); m.cv(cos(b) * r, sin(b) * r, z1, cos(b), sin(b), 0f); m.cv(cos(a) * r, sin(a) * r, z0, cos(a), sin(a), 0f); m.cv(cos(b) * r, sin(b) * r, z1, cos(b), sin(b), 0f); m.cv(cos(a) * r, sin(a) * r, z1, cos(a), sin(a), 0f) }
        m.color(0.80f, 0.58f, 0.16f, 0.8f); val h = floatArrayOf(high, 0.15f, high + 0.05f, 0.16f, high + 0.10f, 0.12f, high + 0.20f, 0.10f, high + 0.30f, 0.06f, high + 0.38f, 0.0f)
        for (i in 0 until h.size / 2 - 1) for (s in 0 until seg) { val a = s * 6.2831855f / seg; val b = a + 6.2831855f / seg; val z0 = h[i * 2]; val r0 = h[i * 2 + 1]; val z1 = h[i * 2 + 2]; val r1 = h[i * 2 + 3]; val nz = (r0 - r1) / (z1 - z0 + 1e-4f); fun c(t: Float, r2: Float, z: Float) { val l = sqrt(1f + nz * nz); m.cv(cos(t) * r2, sin(t) * r2, z, cos(t) / l, sin(t) / l, nz / l) }
            c(a, r0, z0); c(b, r0, z0); c(b, r1, z1); c(a, r0, z0); c(b, r1, z1); c(a, r1, z1) }
        return m.floats() }
    /** the board between the poles: two posts and a panel 1.7 m wide, its faces to -y and +y (what is written is painted over it) */
    fun boardFrame(): FloatArray { val m = MeshBuilder(2000); m.color(0.30f, 0.19f, 0.10f, 0.25f); for (x in floatArrayOf(-0.80f, 0.80f)) tube(m, floatArrayOf(x, 0f, 0f, x, 0f, 2.55f), 0.045f, 8)
        m.color(0.05f, 0.18f, 0.42f, 0.35f); val x0 = -0.90f; val x1 = 0.90f; val z0 = 1.72f; val z1 = 2.42f; val y0 = -0.055f; val y1 = 0.055f
        fun q(a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray) { m.tri(a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2]); m.tri(a[0], a[1], a[2], c[0], c[1], c[2], d[0], d[1], d[2]) }
        q(floatArrayOf(x0, y0, z0), floatArrayOf(x1, y0, z0), floatArrayOf(x1, y0, z1), floatArrayOf(x0, y0, z1)); q(floatArrayOf(x1, y1, z0), floatArrayOf(x0, y1, z0), floatArrayOf(x0, y1, z1), floatArrayOf(x1, y1, z1)); q(floatArrayOf(x0, y1, z0), floatArrayOf(x0, y0, z0), floatArrayOf(x0, y0, z1), floatArrayOf(x0, y1, z1)); q(floatArrayOf(x1, y0, z0), floatArrayOf(x1, y1, z0), floatArrayOf(x1, y1, z1), floatArrayOf(x1, y0, z1)); q(floatArrayOf(x0, y0, z1), floatArrayOf(x1, y0, z1), floatArrayOf(x1, y1, z1), floatArrayOf(x0, y1, z1)); q(floatArrayOf(x0, y1, z0), floatArrayOf(x1, y1, z0), floatArrayOf(x1, y0, z0), floatArrayOf(x0, y0, z0))
        return m.floats() }
    /** a cork on the head rope, a little way in the water */
    fun cork(): FloatArray { val m = MeshBuilder(400); m.color(0.80f, 0.36f, 0.10f, 0.35f); val p = FloatArray(6 * 3); val r = floatArrayOf(0.010f, 0.032f, 0.040f, 0.040f, 0.032f, 0.010f); val seg = 9; for (i in 0..4) for (s in 0 until seg) { fun c(q: Int, k: Int) { val a = k * 6.2831855f / seg; val x = -0.055f + 0.022f * q; m.cv(x, cos(a) * r[q], sin(a) * r[q], if (q == 0) -0.7f else if (q == 5) 0.7f else 0f, cos(a), sin(a)) }; c(i, s); c(i + 1, s + 1); c(i, s + 1); c(i, s); c(i + 1, s); c(i + 1, s + 1) }; if (p.isEmpty()) return p; return m.floats() }
    /** the flag over an end: a cane through a float, and a rag at the top */
    fun flag(): FloatArray {
        val m = MeshBuilder(1500); m.color(0.55f, 0.44f, 0.22f, 0.2f); tube(m, floatArrayOf(0f, 0f, -0.55f, 0f, 0f, 1.55f), 0.012f, 7); m.color(0.93f, 0.93f, 0.90f, 0.3f); tube(m, floatArrayOf(0f, 0f, -0.10f, 0f, 0f, -0.03f, 0f, 0f, 0.05f, 0f, 0f, 0.12f), 0.105f, 14)
        for (e in floatArrayOf(-0.10f, 0.12f)) for (s in 0 until 14) { val a = s * 0.44880f; val b = a + 0.44880f; val z = if (e < 0f) -1f else 1f; m.cv(0f, 0f, e, 0f, 0f, z); if (z > 0f) { m.cv(cos(a) * 0.105f, sin(a) * 0.105f, e, 0f, 0f, z); m.cv(cos(b) * 0.105f, sin(b) * 0.105f, e, 0f, 0f, z) } else { m.cv(cos(b) * 0.105f, sin(b) * 0.105f, e, 0f, 0f, z); m.cv(cos(a) * 0.105f, sin(a) * 0.105f, e, 0f, 0f, z) } }
        // the rag, both its sides, with a fold in it
        m.color(0.85f, 0.07f, 0.05f, 0.1f); for (side in 0..1) for (i in 0..5) { fun c(k: Int, top: Boolean) { val x = 0.012f + k * 0.062f; val y = 0.030f * sin(k * 1.2f); m.cv(x, y, if (top) 1.52f - 0.02f * k else 1.26f + 0.012f * k, 0f, if (side == 0) -1f else 1f, 0f) }; if (side == 0) { c(i, false); c(i + 1, false); c(i + 1, true); c(i, false); c(i + 1, true); c(i, true) } else { c(i, false); c(i + 1, true); c(i + 1, false); c(i, false); c(i, true); c(i + 1, true) } }
        return m.floats()
    }
    /** a metre of net, one along x and one down z, for whoever stretches it between two points */
    fun web(): FloatArray { val m = MeshBuilder(4000); m.color(0.20f, 0.36f, 0.30f, 0.1f); val n = 11; for (d in intArrayOf(-1, 1)) for (k in -n..n) { val p = ArrayList<Float>(); for (i in 0..n) { val x = (k + d * i) / n.toFloat(); if (x < -0.001f || x > 1.001f) { continue }; p.add(x); p.add(0.018f * sin(x * 9f + i)); p.add(-i / n.toFloat()) }; if (p.size >= 6) tube(m, p.toFloatArray(), 0.0022f, 3) }; return m.floats() }
    /** the net as it lies on the deck when it is in, 1 across and 1 high */
    fun heap(): FloatArray { val m = MeshBuilder(6000); val r = java.util.Random(3); for (k in 0 until 26) { if (k % 7 == 3) m.color(0.80f, 0.36f, 0.10f, 0.3f) else m.color(0.13f + 0.09f * r.nextFloat(), 0.28f + 0.10f * r.nextFloat(), 0.22f, 0.12f); val a = r.nextFloat() * 6.28f; val p = FloatArray(10 * 3); for (i in 0..9) { val b = a + i * 0.62f; val q = 0.16f + 0.30f * r.nextFloat() * (1f - k / 40f); val z = k / 26f; p[i * 3] = cos(b) * q * (1f - 0.45f * z); p[i * 3 + 1] = sin(b) * q * (1f - 0.45f * z); p[i * 3 + 2] = (z * 0.9f + 0.08f * r.nextFloat()) }; tube(m, p, 0.030f, 5) }; return m.floats() }
}
