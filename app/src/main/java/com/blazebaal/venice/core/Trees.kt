// The trees of the city as they stand in December: planes and limes bare to the twig, umbrella pines, holm oaks and laurels green.
// All of them go into a tile's vegetation mesh (generic shader, plain colours), 250 triangles bare, 350-540 green.
package com.blazebaal.venice.core

import kotlin.math.*

/** [thick]: a grove, where hundreds stand on a tile: fewer and larger leaves */
class Trees(private val gen: MeshBuilder, private val thick: Boolean = false) {
    private fun rnd(seed: Int, k: Int): Float { var h = seed * 374761393 + k * 668265263; h = (h xor (h ushr 13)) * 1274126177; return ((h xor (h ushr 16)) and 0xffff) / 65535f }

    /** A clump of leaves: a small dark heart with tufts all over its round, each lit as the round is (not as its own little face), dark underneath */
    private fun leaves(cx: Float, cy: Float, cz: Float, rad: Float, sz: Float, many: Int, leaf: Float, c: FloatArray, s: Int) {
        val n = if (thick) many / 2 else many; val size = if (thick) leaf * 1.32f else leaf
        val r = { k: Int -> rnd(s, 400 + k) }
        fun at(nx: Float, ny: Float, nz: Float, k: Float) = Vec3(cx + nx * rad * k, cy + ny * rad * k, cz + nz * rad * sz * k)
        gen.color(c[0] * 0.34f, c[1] * 0.34f, c[2] * 0.34f)
        val e = arrayOf(Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f), Vec3(-1f, 0f, 0f), Vec3(0f, -1f, 0f)); val up = Vec3(0f, 0f, 1f); val dn = Vec3(0f, 0f, -1f)
        for (i in 0 until 4) for (top in 0..1) {
            val q = if (top == 0) arrayOf(e[i], e[(i + 1) % 4], up) else arrayOf(e[(i + 1) % 4], e[i], dn)
            for (d in q) { val v = at(d.x, d.y, d.z, 0.54f); gen.cv(v.x, v.y, v.z, d.x, d.y, d.z) }
        }
        for (k in 0 until n) {
            // evenly round the ball, a little shaken
            val z = (1f - 2f * (k + 0.5f) / n + (r(k * 5) - 0.5f) * 0.16f).coerceIn(-1f, 1f); val a = k * 2.39996f + r(k * 5 + 1) * 0.7f; val h = sqrt(1f - z * z)
            val nx = cos(a) * h; val ny = sin(a) * h; val out = 0.58f + 0.48f * r(k * 5 + 2); val o = at(nx, ny, z, out)
            // two directions across the outward one
            val tl = if (h > 0.05f) h else 1f; val tx = if (h > 0.05f) -ny / tl else 1f; val ty = if (h > 0.05f) nx / tl else 0f
            val bx = -z * ty; val by = z * tx; val bz = nx * ty - ny * tx
            val w = r(k * 5 + 3) * 6.283f; val q = size * (0.7f + 0.7f * r(k * 5 + 4)); val l = (0.98f + 0.42f * z) * (0.72f + 0.56f * r(k * 5 + 5)) * (0.55f + 0.45f * out)
            gen.color(c[0] * l, c[1] * l, c[2] * l)
            for (j in 0 until 3) {
                val g = w + j * 2.0944f; val m = q * (if (j == 0) 1.25f else 0.8f); val lift = if (j == 0) 0.45f else -0.2f; val u = cos(g) * m; val v = sin(g) * m
                gen.cv(o.x + tx * u + bx * v + nx * lift * q, o.y + ty * u + by * v + ny * lift * q, o.z + bz * v + z * lift * q, nx, ny, z)
            }
        }
    }

    /** a branch from a point along a direction, thinner at its end (three sides) */
    private fun branch(p: Vec3, d: Vec3, len: Float, r0: Float, r1: Float, segs: Int): Vec3 {
        val q = Vec3(p.x + d.x * len, p.y + d.y * len, p.z + d.z * len)
        val sx = if (abs(d.z) < 0.9f) Vec3(d.y, -d.x, 0f).norm() else Vec3(1f, 0f, 0f)
        val sy = Vec3(d.y * sx.z - d.z * sx.y, d.z * sx.x - d.x * sx.z, d.x * sx.y - d.y * sx.x)
        fun put(o: Vec3, a: Float, r: Float) { val c = cos(a); val s = sin(a); val nx = sx.x * c + sy.x * s; val ny = sx.y * c + sy.y * s; val nz = sx.z * c + sy.z * s; gen.cv(o.x + nx * r, o.y + ny * r, o.z + nz * r, nx, ny, nz) }
        for (i in 0 until segs) {
            val a = 6.2832f * i / segs; val b = 6.2832f * (i + 1) / segs
            put(p, a, r0); put(p, b, r0); put(q, b, r1); put(p, a, r0); put(q, b, r1); put(q, a, r1)
        }
        return q
    }

    /** a plane or a lime in December: the bark, the limbs, the fine twigs, no leaf */
    private fun bareTree(x: Float, y: Float, gz: Float, h: Float, s: Int) {
        val r = { k: Int -> rnd(s, 700 + k) }
        val t = 0.85f + 0.3f * r(1); val th = h * (0.27f + 0.08f * r(2)); val r0 = 0.020f * h + 0.06f
        gen.color(0.150f * t, 0.132f * t, 0.105f * t)
        val foot = Vec3(x, y, gz - 0.1f); val lean = Vec3((r(3) - 0.5f) * 0.08f, (r(4) - 0.5f) * 0.08f, 1f).norm()
        val fork = branch(foot, lean, th, r0 * 1.15f, r0 * 0.86f, 7)
        val limbs = 5; var k = 10
        for (i in 0 until limbs) {
            val a = i * 6.283f / limbs + r(k++) * 0.8f; val rise = if (i == 0) 2.6f else 0.85f + 0.8f * r(k++)
            val d = Vec3(cos(a), sin(a), rise).norm(); val len = h * (0.26f + 0.09f * r(k++))
            val from = Vec3(fork.x, fork.y, fork.z - th * 0.12f * r(k++))
            gen.color(0.140f * t, 0.123f * t, 0.098f * t)
            val e = branch(from, d, len, r0 * 0.58f, r0 * 0.30f, 4)
            for (j in 0 until 3) {
                val at = if (j == 0) 1f else 0.45f + 0.25f * j * r(k++)
                val p = Vec3(from.x + d.x * len * at, from.y + d.y * len * at, from.z + d.z * len * at); val b = a + (j - 1) * 0.95f + (r(k++) - 0.5f) * 0.5f
                val f = Vec3(d.x * 0.55f + cos(b) * 0.55f, d.y * 0.55f + sin(b) * 0.55f, d.z * 0.62f + 0.32f).norm(); val fl = h * (0.17f + 0.08f * r(k++))
                gen.color(0.118f * t, 0.100f * t, 0.080f * t); branch(p, f, fl, r0 * (if (j == 0) 0.29f else 0.22f), r0 * 0.07f, 3)
                gen.color(0.100f * t, 0.082f * t, 0.066f * t)
                for (w in 0 until (if (thick) 4 else 7)) {
                    val u = 0.25f + 0.75f * (w + r(k++)) / 7f; val g = b + (r(k++) - 0.5f) * 3.4f; val tl = h * (0.07f + 0.07f * r(k++)) * (1.2f - 0.4f * u)
                    val q = Vec3(p.x + f.x * fl * u, p.y + f.y * fl * u, p.z + f.z * fl * u); val dx = f.x * 0.5f + cos(g) * 0.7f; val dy = f.y * 0.5f + sin(g) * 0.7f; val dz = f.z * 0.55f + 0.25f
                    val tw = 0.016f + 0.0016f * h
                    // one long sliver of a triangle, turned to be seen from the side
                    gen.cv(q.x - sin(g) * tw, q.y + cos(g) * tw, q.z - tw, cos(g) * 0.6f, sin(g) * 0.6f, 0.5f); gen.cv(q.x + sin(g) * tw, q.y - cos(g) * tw, q.z + tw, cos(g) * 0.6f, sin(g) * 0.6f, 0.5f)
                    gen.cv(q.x + dx * tl, q.y + dy * tl, q.z + dz * tl, cos(g) * 0.6f, sin(g) * 0.6f, 0.5f)
                }
            }
        }
    }

    fun grow(x: Float, y: Float, gz: Float, kind: Int, s: Int) {
        val r = { k: Int -> rnd(s, 200 + k) }
        when (kind) {
            1 -> {
                // umbrella (stone) pine: tall bare trunk leaning a little, limbs fanning out to a flat, wide canopy
                val h = 12f + r(1) * 5f
                val d = Vec3((r(2) - 0.5f) * 0.14f, (r(3) - 0.5f) * 0.14f, 1f).norm()
                gen.color(0.165f, 0.098f, 0.066f)
                val top = branch(Vec3(x, y, gz - 0.1f), d, h * 0.74f, 0.33f, 0.21f, 7)
                val crown = 3.8f + r(4) * 2.2f; val c = floatArrayOf(0.050f + 0.014f * r(6), 0.088f, 0.034f)
                leaves(top.x, top.y, gz + h * 0.95f, crown * 0.62f, 0.40f, 110, 0.30f, c, s)
                for (k in 0 until 5) {
                    val a = k * 1.2566f + r(20 + k) * 0.6f; val o = crown * (0.52f + 0.22f * r(30 + k)); val z = gz + h * (0.87f + 0.06f * r(40 + k))
                    val px = top.x + cos(a) * o; val py = top.y + sin(a) * o; val v = Vec3(px - top.x, py - top.y, z - top.z)
                    gen.color(0.150f, 0.090f, 0.062f); branch(top, v.norm(), sqrt(v.x * v.x + v.y * v.y + v.z * v.z) * 0.9f, 0.13f, 0.05f, 3)
                    leaves(px, py, z, crown * (0.42f + 0.12f * r(50 + k)), 0.36f, 74, 0.28f, c, s + k * 17 + 3)
                }
            }
            2 -> {
                // a laurel or a small magnolia in a courtyard: green all winter
                val h = 4f + r(1) * 2.5f; val g = 0.85f + 0.3f * r(2); val c = floatArrayOf(0.058f * g, 0.108f * g, 0.036f)
                gen.color(0.125f, 0.105f, 0.082f); branch(Vec3(x, y, gz - 0.1f), Vec3(0.05f, 0.03f, 1f).norm(), h * 0.62f, 0.14f, 0.07f, 5)
                leaves(x, y, gz + h * 0.70f, 1.30f + r(3) * 0.45f, 1.05f, 150, 0.17f, c, s)
                leaves(x + 0.75f, y + 0.4f, gz + h * 0.52f, 0.95f, 0.85f, 80, 0.16f, c, s + 1); leaves(x - 0.7f, y - 0.45f, gz + h * 0.57f, 0.90f, 0.9f, 80, 0.16f, c, s + 2)
            }
            3 -> bareTree(x, y, gz, 6.2f + r(1) * 1.6f, s)      // the port's young planes
            else -> if (r(6) < 0.66f) bareTree(x, y, gz, 9f + r(1) * 5f, s) else {
                // holm oak: a dense dark crown nearly down to a man's height, green all winter
                val h = 7.5f + r(1) * 4f; val g = 0.85f + 0.3f * r(2); val c = floatArrayOf(0.056f * g, 0.088f * g, 0.038f * g); val crown = 1.7f + r(4) * 0.8f
                gen.color(0.115f, 0.100f, 0.080f); val top = branch(Vec3(x, y, gz - 0.1f), Vec3((r(8) - 0.5f) * 0.1f, 0.03f, 1f).norm(), h * 0.5f, 0.27f, 0.18f, 7)
                leaves(top.x, top.y, gz + h * 0.78f, crown * 1.15f, 0.80f, 130, 0.24f, c, s)
                for (k in 0 until 4) {
                    val a = k * 1.571f + r(20 + k) * 0.6f; val o = crown * 0.78f; val z = gz + h * (0.56f + 0.14f * r(30 + k)); val v = Vec3(cos(a) * o, sin(a) * o, z - top.z)
                    gen.color(0.105f, 0.092f, 0.074f); branch(top, v.norm(), o, 0.11f, 0.05f, 3)
                    leaves(top.x + v.x, top.y + v.y, z, crown * (0.72f + 0.18f * r(40 + k)), 0.78f, 80, 0.23f, c, s + k * 17 + 3)
                }
            }
        }
    }
}
