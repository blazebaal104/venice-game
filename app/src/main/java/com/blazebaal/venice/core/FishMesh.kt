// The catch, modelled: a parametric mesh for every lagoon species, built from the numbers in fishing.txt (its shape
// family, colours and pattern) at three levels of detail. No downloaded models: every fish is made here, so there is
// nothing to license. Families: fish (a lateral-compressed spindle with forked tail and fins), flat (sole, flounder),
// eel, cuttle (mantle, fin skirt, arms), mantis (the canocchia: segments, tail fan, claws), crab.
// Output: triangles in the generic shader's 12-float vertex format (pos, normal, uv, -1 r g b linear), length 1 m
// along +x (head forward), z up, centred; the caller scales by the length. LOD 0 close up (the card, in the hand),
// 1 on deck, 2 far / in the hold.
package com.blazebaal.venice.core

import kotlin.math.*

object FishMesh {
    /** rings along the body and sides around it, per LOD */
    private val RINGS = intArrayOf(26, 14, 7)
    private val SIDES = intArrayOf(18, 10, 6)

    class Out {
        val d = ArrayList<Float>()
        fun lin(c: Float) = c.coerceIn(0f, 1f).pow(2.2f)
        fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, r: Float, g: Float, b: Float) {
            d.add(x); d.add(y); d.add(z); d.add(nx); d.add(ny); d.add(nz); d.add(0f); d.add(0f); d.add(-1f); d.add(lin(r)); d.add(lin(g)); d.add(lin(b))
        }
        /** a flat triangle with its own normal, both faces (fins are thin) */
        fun tri2(a: FloatArray, b: FloatArray, c: FloatArray, col: FloatArray) {
            val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]; val wx = c[0] - a[0]; val wy = c[1] - a[1]; val wz = c[2] - a[2]
            var nx = uy * wz - uz * wy; var ny = uz * wx - ux * wz; var nz = ux * wy - uy * wx
            val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f); nx /= l; ny /= l; nz /= l
            for (p in arrayOf(a, b, c)) v(p[0], p[1], p[2], nx, ny, nz, col[0], col[1], col[2])
            for (p in arrayOf(a, c, b)) v(p[0], p[1], p[2], -nx, -ny, -nz, col[0], col[1], col[2])
        }
        fun array() = d.toFloatArray()
    }

    fun build(s: FishData.Species, lod: Int): FloatArray {
        val o = Out(); val l = lod.coerceIn(0, 2)
        when (s.shape) {
            "flat" -> flat(o, s, l)
            "eel" -> body(o, s, l, depth = 0.075f, width = 0.8f, profile = { t -> if (t < 0.12f) sqrt(t / 0.12f) else 1f - 0.35f * (t - 0.12f) }, eelFin = true)
            "cuttle" -> cuttle(o, s, l)
            "mantis" -> mantis(o, s, l)
            "crab" -> crab(o, s, l)
            else -> {
                // a lateral-compressed spindle: deepest a third back from the head, a slim tail stalk
                val deep = when (s.id) { "orada" -> 0.40f; "go" -> 0.22f; "anguela" -> 0.17f; "barbon" -> 0.26f; "volpina", "bosega" -> 0.24f; else -> 0.27f }
                body(o, s, l, depth = deep, width = if (s.id == "go") 0.75f else 0.48f, profile = { t -> spindle(t) }, eelFin = false)
                fins(o, s, l, deep)
            }
        }
        return o.array()
    }

    /** depth along the body: t 0 the tail stalk .. 1 the snout */
    private fun spindle(t: Float): Float {
        val stalk = 0.16f
        return when {
            t < 0.1f -> stalk + (0.35f - stalk) * (t / 0.1f)
            t < 0.62f -> { val k = (t - 0.1f) / 0.52f; 0.35f + 0.65f * sin(k * PI.toFloat() / 2) }
            else -> { val k = ((t - 0.62f) / 0.38f).coerceIn(0f, 1f); cos(k * PI.toFloat() / 2).coerceAtLeast(0f).pow(0.7f).coerceAtLeast(0.04f) }
        }
    }

    private fun colour(s: FishData.Species, x: Float, z: Float, nz: Float, side: Float): FloatArray {
        val top = s.top; val bel = s.belly
        // the back's colour on top, the belly's underneath, a soft line between
        val k = ((nz + 0.15f) * 1.6f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        var r = (bel[0] + (top[0] - bel[0]) * k) / 255f; var g = (bel[1] + (top[1] - bel[1]) * k) / 255f; var b = (bel[2] + (top[2] - bel[2]) * k) / 255f
        val dark = when (s.pattern) {
            "stripes" -> if (nz > -0.2f && sin(z * 120f) > 0.55f) 0.72f else 1f
            "spots" -> if (sin(x * 61f + 1.3f) * sin(z * 73f + side * 2f) > 0.62f) 0.6f else 1f
            "zebra" -> if (nz > 0.1f && sin(x * 70f + side * z * 40f) > 0.3f) 0.62f else 1f
            "band" -> if (abs(nz) < 0.25f) 1.25f else 1f
            else -> 1f
        }
        r *= dark; g *= dark; b *= dark
        if (s.pattern == "gold" && x > 0.30f && x < 0.36f && nz > 0.2f) { r = 0.95f; g = 0.78f; b = 0.25f }   // the orata's gold brow
        return floatArrayOf(r, g, b)
    }

    /** a body of rings: [profile](t) the depth share along it, [width] the cross-section's breadth over its depth */
    private fun body(o: Out, s: FishData.Species, l: Int, depth: Float, width: Float, profile: (Float) -> Float, eelFin: Boolean) {
        val nr = RINGS[l] * (if (eelFin) 2 else 1); val ns = SIDES[l]
        val ring = Array(nr + 1) { i ->
            val t = i.toFloat() / nr
            val x = -0.5f + t * (if (eelFin) 1f else 0.82f)       // the tail fin takes the last 18 %
            val hz = depth * 0.5f * profile(t); val hy = hz * width
            Array(ns) { j ->
                val a = j * 2 * PI.toFloat() / ns
                val y = cos(a) * hy; val zz = sin(a) * hz * (if (sin(a) < 0) 0.92f else 1f)
                // the ellipse's normal
                var nx = 0f; var ny = cos(a) / max(1e-4f, hy); var nz = sin(a) / max(1e-4f, hz)
                val nl = sqrt(ny * ny + nz * nz); ny /= nl; nz /= nl
                floatArrayOf(x - 0.5f * 0f, y, zz, nx, ny, nz)
            }
        }
        val xs = FloatArray(nr + 1) { ring[it][0][0] }
        val xmin = xs.first(); val xmax = xs.last()
        for (i in 0 until nr) for (j in 0 until ns) {
            val a = ring[i][j]; val b = ring[i + 1][j]; val c = ring[i + 1][(j + 1) % ns]; val d = ring[i][(j + 1) % ns]
            for (p in arrayOf(a, b, c, a, c, d)) {
                val col = colour(s, (p[0] - xmin) / (xmax - xmin) * 0.82f - 0.5f + 0.5f, p[2], p[5], sign(p[1]))
                o.v(p[0], p[1], p[2], p[3], p[4], p[5], col[0], col[1], col[2])
            }
        }
        // the eye: a dark disc on each side near the snout
        if (!eelFin || true) {
            val ex = xmin + (xmax - xmin) * (if (eelFin) 0.97f else 0.9f); val hz = depth * 0.5f * profile(if (eelFin) 0.97f else 0.9f)
            for (sd in floatArrayOf(-1f, 1f)) {
                val cy = sd * hz * width * 0.95f + sd * 0.003f; val cz = hz * 0.25f; val rr = max(0.012f, depth * 0.09f)
                val n = if (l == 0) 10 else 6
                for (k in 0 until n) {
                    val a0 = k * 2 * PI.toFloat() / n; val a1 = (k + 1) * 2 * PI.toFloat() / n
                    val p0 = floatArrayOf(ex, cy, cz); val p1 = floatArrayOf(ex + cos(a0) * rr, cy, cz + sin(a0) * rr); val p2 = floatArrayOf(ex + cos(a1) * rr, cy, cz + sin(a1) * rr)
                    o.tri2(p0, p1, p2, floatArrayOf(0.04f, 0.04f, 0.05f))
                }
            }
        }
        if (eelFin) {
            // the eel's long ribbon fin above and below
            val fc = floatArrayOf(s.top[0] / 300f, s.top[1] / 300f, s.top[2] / 300f)
            for (i in 0 until nr) {
                val t0 = i.toFloat() / nr; val t1 = (i + 1f) / nr
                if (t0 > 0.6f) continue
                val x0 = -0.5f + t0; val x1 = -0.5f + t1
                val h0 = depth * 0.5f * profile(t0); val h1 = depth * 0.5f * profile(t1)
                for (sd in floatArrayOf(1f, -1f)) o.tri2(floatArrayOf(x0, 0f, sd * h0), floatArrayOf(x1, 0f, sd * h1), floatArrayOf(x0, 0f, sd * (h0 + 0.025f)), fc)
                    .also { for (sd2 in floatArrayOf(1f, -1f)) o.tri2(floatArrayOf(x1, 0f, sd2 * h1), floatArrayOf(x1, 0f, sd2 * (h1 + 0.025f)), floatArrayOf(x0, 0f, sd2 * (h0 + 0.025f)), fc) }
            }
        }
    }

    private fun fins(o: Out, s: FishData.Species, l: Int, deep: Float) {
        val fc = floatArrayOf((s.top[0] * 0.8f + 30) / 255f, (s.top[1] * 0.8f + 30) / 255f, (s.top[2] * 0.8f + 30) / 255f)
        val tailX = -0.5f + 0.82f * 0f - 0f
        // the tail: forked (most), rounded (go)
        val tx = -0.5f; val stalk = deep * 0.5f * 0.16f
        if (s.id == "go") {
            val n = if (l == 0) 8 else 4
            for (k in 0 until n) {
                val a0 = PI.toFloat() * (0.5f + k.toFloat() / n); val a1 = PI.toFloat() * (0.5f + (k + 1f) / n)
                o.tri2(floatArrayOf(tx, 0f, 0f), floatArrayOf(tx + cos(a0) * 0.14f, 0f, sin(a0) * 0.1f), floatArrayOf(tx + cos(a1) * 0.14f, 0f, sin(a1) * 0.1f), fc)
            }
        } else {
            val span = deep * 0.62f
            o.tri2(floatArrayOf(tx + 0.02f, 0f, stalk), floatArrayOf(tx - 0.17f, 0f, span), floatArrayOf(tx - 0.08f, 0f, 0f), fc)
            o.tri2(floatArrayOf(tx + 0.02f, 0f, -stalk), floatArrayOf(tx - 0.08f, 0f, 0f), floatArrayOf(tx - 0.17f, 0f, -span), fc)
        }
        // the dorsal fin(s) on the back, the anal fin underneath, a pectoral on each side
        val back = deep * 0.5f
        val dors = if (s.id == "branzin" || s.id == "volpina" || s.id == "bosega" || s.id == "go" || s.id == "barbon") listOf(0.05f to 0.16f, -0.16f to -0.02f) else listOf(-0.18f to 0.16f)
        for ((a, b) in dors) {
            val za = back * spindle(((a + 0.5f) / 0.82f).coerceIn(0f, 1f)) * 0.95f; val zb = back * spindle(((b + 0.5f) / 0.82f).coerceIn(0f, 1f)) * 0.95f
            o.tri2(floatArrayOf(a, 0f, za), floatArrayOf(b, 0f, zb), floatArrayOf(a + (b - a) * 0.3f, 0f, max(za, zb) + deep * 0.28f), fc)
            o.tri2(floatArrayOf(a + (b - a) * 0.3f, 0f, max(za, zb) + deep * 0.28f), floatArrayOf(b, 0f, zb), floatArrayOf(b - 0.01f, 0f, zb + deep * 0.08f), fc)
        }
        val ax = -0.2f; val az = -back * spindle(((ax + 0.5f) / 0.82f)) * 0.9f
        o.tri2(floatArrayOf(ax, 0f, az), floatArrayOf(ax + 0.12f, 0f, az * 0.95f), floatArrayOf(ax + 0.02f, 0f, az - deep * 0.18f), fc)
        val px = 0.2f; val pz = -back * 0.3f
        for (sd in floatArrayOf(-1f, 1f)) {
            val py = sd * back * 0.48f * 0.9f
            o.tri2(floatArrayOf(px, py, pz), floatArrayOf(px - 0.1f, py + sd * 0.05f, pz - 0.02f), floatArrayOf(px - 0.03f, py + sd * 0.03f, pz - 0.06f), fc)
        }
        // the barbels of the triglia
        if (s.id == "barbon") for (sd in floatArrayOf(-1f, 1f)) o.tri2(floatArrayOf(0.46f, sd * 0.01f, -0.04f), floatArrayOf(0.48f, sd * 0.012f, -0.1f), floatArrayOf(0.47f, sd * 0.02f, -0.04f), floatArrayOf(0.9f, 0.85f, 0.7f))
        if (tailX < -1f) Unit
    }

    /** sole and flounder: an oval disc lying on its side, eyes on top, a fin fringe all round */
    private fun flat(o: Out, s: FishData.Species, l: Int) {
        val n = SIDES[l] * 2; val rings = RINGS[l] / 3 + 2
        val hw = if (s.id == "sfogio") 0.21f else 0.26f; val th = 0.035f
        for (k in 0 until n) {
            val a0 = k * 2 * PI.toFloat() / n; val a1 = (k + 1) * 2 * PI.toFloat() / n
            for (r in 0 until rings) {
                val f0 = r.toFloat() / rings; val f1 = (r + 1f) / rings
                for (top in floatArrayOf(1f, -1f)) {
                    fun p(a: Float, f: Float): FloatArray {
                        val x = cos(a) * 0.4f * f + 0.02f; val y = sin(a) * hw * f
                        val z = top * th * sqrt(max(0f, 1f - f * f))
                        return floatArrayOf(x, y, z)
                    }
                    val q = arrayOf(p(a0, f0), p(a0, f1), p(a1, f1), p(a0, f0), p(a1, f1), p(a1, f0))
                    val order = if (top > 0) intArrayOf(0, 1, 2, 3, 4, 5) else intArrayOf(0, 2, 1, 3, 5, 4)
                    for (i in order) {
                        val pt = q[i]; val nz = top
                        val col = if (top > 0) colour(s, pt[0], pt[1], 1f, 1f) else floatArrayOf(s.belly[0] / 255f, s.belly[1] / 255f, s.belly[2] / 255f)
                        o.v(pt[0], pt[1], pt[2], pt[0] * 0.3f, pt[1] * 0.3f, nz, col[0], col[1], col[2])
                    }
                }
            }
            // the fringe
            val fc = floatArrayOf(s.top[0] / 290f, s.top[1] / 290f, s.top[2] / 290f)
            if (cos(a0) > -0.85f) o.tri2(floatArrayOf(cos(a0) * 0.4f + 0.02f, sin(a0) * hw, 0f), floatArrayOf(cos(a1) * 0.4f + 0.02f, sin(a1) * hw, 0f), floatArrayOf(cos(a0) * 0.45f + 0.02f, sin(a0) * (hw + 0.04f), 0f), fc)
        }
        // the tail and the two eyes on top
        val fc = floatArrayOf(s.top[0] / 290f, s.top[1] / 290f, s.top[2] / 290f)
        o.tri2(floatArrayOf(-0.38f, 0f, 0f), floatArrayOf(-0.5f, 0.07f, 0f), floatArrayOf(-0.5f, -0.07f, 0f), fc)
        for (ey in floatArrayOf(0.035f, -0.02f)) o.tri2(floatArrayOf(0.33f, ey, th + 0.004f), floatArrayOf(0.35f, ey + 0.012f, th + 0.004f), floatArrayOf(0.35f, ey - 0.012f, th + 0.004f), floatArrayOf(0.05f, 0.05f, 0.05f))
    }

    private fun cuttle(o: Out, s: FishData.Species, l: Int) {
        body(o, s, l, depth = 0.24f, width = 1.45f, profile = { t -> sin((0.05f + 0.9f * t) * PI.toFloat()).coerceAtLeast(0f).pow(0.6f) }, eelFin = false)
        // the fin skirt all along the mantle, the arms ahead
        val fc = floatArrayOf(s.top[0] / 240f, s.top[1] / 240f, s.top[2] / 240f)
        val n = RINGS[l]
        for (i in 0 until n) {
            val t0 = i.toFloat() / n; val t1 = (i + 1f) / n
            val x0 = -0.5f + t0 * 0.82f; val x1 = -0.5f + t1 * 0.82f
            val w0 = 0.12f * 1.45f * sin((0.05f + 0.9f * t0) * PI.toFloat()).pow(0.6f); val w1 = 0.12f * 1.45f * sin((0.05f + 0.9f * t1) * PI.toFloat()).pow(0.6f)
            for (sd in floatArrayOf(-1f, 1f)) {
                o.tri2(floatArrayOf(x0, sd * w0, 0f), floatArrayOf(x1, sd * w1, 0f), floatArrayOf(x0, sd * (w0 + 0.04f), 0.005f), fc)
                o.tri2(floatArrayOf(x1, sd * w1, 0f), floatArrayOf(x1, sd * (w1 + 0.04f), 0.005f), floatArrayOf(x0, sd * (w0 + 0.04f), 0.005f), fc)
            }
        }
        val ac = floatArrayOf(s.belly[0] / 260f, s.belly[1] / 260f, s.belly[2] / 260f)
        val arms = if (l == 2) 4 else 8
        for (k in 0 until arms) {
            val a = k * 2 * PI.toFloat() / arms
            val y = cos(a) * 0.04f; val z = sin(a) * 0.03f
            o.tri2(floatArrayOf(0.31f, y - 0.012f, z), floatArrayOf(0.31f, y + 0.012f, z), floatArrayOf(0.47f + 0.02f * (k % 2), y * 1.4f, z * 1.4f - 0.01f), ac)
        }
    }

    private fun mantis(o: Out, s: FishData.Species, l: Int) {
        body(o, s, l, depth = 0.09f, width = 1.7f, profile = { t -> 0.75f + 0.25f * sin(t * 60f).absoluteValue.pow(0.3f) * (if (t < 0.9f) 1f else 0.5f) }, eelFin = false)
        val c = floatArrayOf(s.top[0] / 255f, s.top[1] / 255f, s.top[2] / 255f)
        // the tail fan, with the two purple-ringed spots, and the folded claws
        o.tri2(floatArrayOf(-0.5f, 0f, 0.01f), floatArrayOf(-0.62f, 0.11f, 0.01f), floatArrayOf(-0.62f, -0.11f, 0.01f), c)
        for (sd in floatArrayOf(-1f, 1f)) {
            o.tri2(floatArrayOf(-0.47f, sd * 0.05f, 0.046f), floatArrayOf(-0.5f, sd * 0.07f, 0.046f), floatArrayOf(-0.5f, sd * 0.04f, 0.046f), floatArrayOf(0.45f, 0.2f, 0.5f))
            o.tri2(floatArrayOf(0.28f, sd * 0.06f, -0.02f), floatArrayOf(0.42f, sd * 0.1f, -0.03f), floatArrayOf(0.35f, sd * 0.07f, 0f), c)
            o.tri2(floatArrayOf(0.42f, sd * 0.1f, -0.03f), floatArrayOf(0.30f, sd * 0.12f, -0.035f), floatArrayOf(0.35f, sd * 0.09f, -0.02f), c)
        }
    }

    private fun crab(o: Out, s: FishData.Species, l: Int) {
        // a carapace wider than long, eight legs, two claws (the scale is the carapace's width)
        body(o, s, l, depth = 0.34f, width = 2.4f, profile = { t -> sin(t * PI.toFloat()).coerceAtLeast(0f).pow(0.5f) }, eelFin = false)
        val c = floatArrayOf(s.top[0] / 255f, s.top[1] / 255f, s.top[2] / 255f)
        for (sd in floatArrayOf(-1f, 1f)) {
            for (k in 0 until 4) {
                val x = -0.25f + k * 0.12f; val y = sd * 0.36f
                o.tri2(floatArrayOf(x, y, 0f), floatArrayOf(x - 0.05f, y + sd * 0.36f, -0.1f), floatArrayOf(x + 0.04f, y, -0.02f), c)
            }
            o.tri2(floatArrayOf(0.25f, sd * 0.3f, 0f), floatArrayOf(0.55f, sd * 0.42f, 0f), floatArrayOf(0.3f, sd * 0.45f, 0f), floatArrayOf(c[0] * 0.8f, c[1] * 0.8f, c[2] * 0.8f))
        }
    }

    /** triangles in a mesh (12 floats a vertex, 3 vertices a triangle) */
    fun tris(a: FloatArray) = a.size / 36
}
