// What a police officer wears over the uniform's shirt and trousers (core/JobRules.uniforms): a peaked cap (navy crown, white
// band, black shiny peak, a plain round silver badge: nobody's real insignia) and a loudspeaker-microphone on the chest with
// its curly cable. The hi-vis vest itself is not a mesh: a shell over a skinned body clips as soon as the back bends, so the
// character shader paints it on the shirt in rest-pose space (render/Characters.FS, uKit), from the numbers measured here.
//
// The meshes are built in the character's own bind-pose space (+X the person's left, -Y forward, +Z up, metres) from the
// character's own head and chest, so a joint's skin matrix puts them in place as it does with the skin ([joint]).
// Pure Kotlin, the game's vertex format (core/MeshBuilder; code < 0 = flat colour). Built once per character, on a worker.
package com.blazebaal.venice.core

import java.nio.ByteBuffer
import kotlin.math.*

object PoliceKit {
    /** model matrix x the joint's skin matrix (3 rows of 4 in [skin]), column-major: a bind-space mesh hung on joint [j] */
    fun joint(model: FloatArray, skin: FloatArray, j: Int, out: FloatArray) {
        val o = j * 12
        for (c in 0..3) for (r in 0..2) {
            var v = 0f; for (k in 0..2) v += model[k * 4 + r] * skin[o + k * 4 + c]
            out[c * 4 + r] = if (c == 3) v + model[12 + r] else v
        }
        out[3] = 0f; out[7] = 0f; out[11] = 0f; out[15] = 1f
    }

    /** one character's: [cap] hangs on joint [head], [radio] on [chest]; [shader] = uKit, three vec4: (1 = worn, the
     *  height the hair is cut at under the cap, its slope, the y it is measured from), (the shoulder's x and z, the neck's y, the hem's z), (the shoulder's y) */
    class Kit(val head: Int, val chest: Int, val cap: FloatArray, val radio: FloatArray, val shader: FloatArray, /** instead of the cap, and over the vest: what hangs in the launch's cabin; [ARMOUR]th number of [shader]: the vest is the stab vest */ val helmet: FloatArray, val plates: FloatArray)
    const val ARMOUR = 9

    /** takes the character's measures: [add] every part of it, [cover] what is on its chest, then [build] */
    class Fit(private val rig: BodyRig) {
        private val hz = rig.rest[rig.head * 3 + 2]; private val hy = rig.rest[rig.head * 3 + 1]
        private var pts = FloatArray(3 * 4096); private var np = 0
        private var eyes = 0f; private var ne = 0
        private val sx = abs(rig.rest[rig.upper[0] * 3]); private val sy = rig.rest[rig.upper[0] * 3 + 1]; private val sz = rig.rest[rig.upper[0] * 3 + 2]
        /** how far forward the chest comes, in cells of 1 cm (x from 0, z down from the shoulder) */
        private val front = FloatArray(NX * NZ) { 9f }

        /** [kind]: render/ChrData's (1, 12 the head's skin, 4 eyes); 32 bytes a vertex */
        fun add(kind: Int, verts: ByteBuffer, n: Int) {
            for (i in 0 until n) {
                val o = i * 32; val x = verts.getFloat(o); val y = verts.getFloat(o + 4); val z = verts.getFloat(o + 8)
                when (kind) {
                    1, 12 -> if (z > hz) { if (np * 3 + 3 > pts.size) pts = pts.copyOf(pts.size * 2); pts[np * 3] = x; pts[np * 3 + 1] = y; pts[np * 3 + 2] = z; np++ }
                    4 -> { eyes += z; ne++ }
                }
            }
        }
        /** the triangles of what covers the chest (kinds 7, 10, 11): [idx] gives [n] corners. Sampled closely: a Rocketbox chest is a few big ones */
        fun cover(verts: ByteBuffer, n: Int, idx: (Int) -> Int) {
            val p = FloatArray(9)
            for (t in 0 until n / 3) {
                var ok = false
                for (c in 0..2) { val o = idx(t * 3 + c) * 32; for (q in 0..2) p[c * 3 + q] = verts.getFloat(o + q * 4); if (p[c * 3 + 1] < sy && p[c * 3 + 2] > sz - 0.36f && abs(p[c * 3]) < sx + 0.02f) ok = true }
                if (!ok) continue
                var l = 0f; for (c in 0..2) { val d = (c + 1) % 3; l = max(l, max(abs(p[c * 3] - p[d * 3]), abs(p[c * 3 + 2] - p[d * 3 + 2]))) }
                val k = min(40, ceil(l / 0.007f).toInt() + 1)
                for (i in 0..k) for (j in 0..k - i) {
                    val u = i / k.toFloat(); val v = j / k.toFloat(); val w = 1f - u - v; val x = u * p[0] + v * p[3] + w * p[6]; val y = u * p[1] + v * p[4] + w * p[7]; val z = u * p[2] + v * p[5] + w * p[8]
                    val a = (x * 100f).roundToInt(); val b = ((sz - z) * 100f).roundToInt()
                    if (y < sy && a in 0 until NX && b in 0 until NZ && x < sx + 0.01f) front[b * NX + a] = min(front[b * NX + a], y)
                }
            }
        }
        /** coarse skins leave cells without a point: filled from their neighbours */
        private fun fill() {
            for (pass in 0 until NZ) { var left = false; val was = front.copyOf()
                for (q in 0 until NZ) for (p in 0 until NX) if (was[q * NX + p] > 8f) {
                    var s = 0f; var n = 0
                    for (b in max(0, q - 1)..min(NZ - 1, q + 1)) for (a in max(0, p - 1)..min(NX - 1, p + 1)) { val v = was[b * NX + a]; if (v < 8f) { s += v; n++ } }
                    if (n > 0) front[q * NX + p] = s / n else left = true
                }
                if (!left) return
            }
        }
        private fun chestY(x: Float, z: Float): Float {
            val p = (x * 100f).coerceIn(0f, NX - 1.01f); val q = ((sz - z) * 100f).coerceIn(0f, NZ - 1.01f); val a = p.toInt(); val b = q.toInt(); val f = p - a; val g = q - b
            fun at(i: Int, j: Int): Float { val v = front[j * NX + i]; return if (v < 8f) v else sy - 0.10f }
            return (at(a, b) * (1 - f) + at(a + 1, b) * f) * (1 - g) + (at(a, b + 1) * (1 - f) + at(a + 1, b + 1) * f) * g
        }

        /** [build]: the look's heavier (+) or slimmer body, which the skin shader blows up; null: a skeleton without a head */
        fun build(build: Float): Kit? {
            if (!rig.ok || np < 50) return null
            fill()
            // (the last of the points left out: a lock standing up in a Rocketbox head would make the cap a size too big; the
            // shader hides it)
            val zs = FloatArray(np) { pts[it * 3 + 2] }; zs.sort(); val top = min(zs[np - 1], zs[((np - 1) * 0.985f).toInt()] + 0.008f)
            // the band's lower edge: a finger and a half over the brows, a little lower at the back
            val eye = if (ne > 0) eyes / ne else top - 0.118f
            val fz = (eye + 0.046f).coerceIn(top - 0.088f, top - 0.060f)
            // the head's outline above it: an ellipse, then grown until every point is inside
            var x0 = 9f; var x1 = -9f; var y0 = 9f; var y1 = -9f
            fun over(i: Int, m: Float) = pts[i * 3 + 2] > fz + SLOPE * (pts[i * 3 + 1] - hy + 0.08f) + m
            for (i in 0 until np) if (over(i, 0f)) { x0 = min(x0, pts[i * 3]); x1 = max(x1, pts[i * 3]); y0 = min(y0, pts[i * 3 + 1]); y1 = max(y1, pts[i * 3 + 1]) }
            if (x1 <= x0 || y1 <= y0) return null
            val cx = (x0 + x1) / 2f; val cy = (y0 + y1) / 2f; val a = (x1 - x0) / 2f; val b = (y1 - y0) / 2f; var k = 1f
            for (i in 0 until np) if (over(i, 0f)) k = max(k, hypot((pts[i * 3] - cx) / a, (pts[i * 3 + 1] - cy) / b))
            k = min(k, 1.07f)
            val z0 = fz + SLOPE * (cy - hy + 0.08f)
            val cap = Cap(cx, cy, z0, a * k + 0.0055f, b * k + 0.0055f, max(0.074f, top - z0 + 0.007f)).mesh(); val helmet = Cap(cx, cy, z0, a * k + 0.0055f, b * k + 0.0055f, max(0.074f, top - z0 + 0.007f)).helmet()
            val neck = rig.rest[(if (rig.neck.isNotEmpty()) rig.neck[0] else rig.head) * 3 + 1]
            val sh = floatArrayOf(1f, z0 + 0.002f, SLOPE, cy, sx, sz, neck, rig.hipRest[2] + 0.02f, sy, 0f, 0f, 0f)
            return Kit(rig.head, rig.chest, cap, radio(max(0f, build) * 0.026f + 0.006f), sh, helmet, plates(max(0f, build) * 0.026f + 0.004f))
        }
        /** the plate over the chest with its name strip, three pouches under it, a holster of zip ties beside: all of it lies on the cloth, square to it */
        private fun plates(off: Float): FloatArray {
            val m = MeshBuilder(9000)
            fun part(px: Float, dz: Float, lift: Float, w: Float, h: Float, d: Float, r: Float) { val z = sz - dz; val ya = chestY(abs(px), z + h * 0.7f); val yb = chestY(abs(px), z - h * 0.7f); val s = ((yb - ya) / (h * 1.4f)).coerceIn(-0.35f, 0.35f); val l = sqrt(1f + s * s); val x1 = chestY(min(abs(px) + w, sx - 0.02f), z); val y = min(min(chestY(abs(px), z), (ya + yb) / 2f), (x1 + chestY(max(0f, abs(px) - w), z)) / 2f) - off - lift; pad(m, px, y, z, floatArrayOf(0f, -s / l, 1f / l), floatArrayOf(0f, -1f / l, -s / l), w, h, d, r) }
            m.color(0.020f, 0.028f, 0.060f, 0.10f); part(0f, 0.215f, 0f, 0.112f, 0.098f, 0.020f, 0.016f)
            m.color(0.70f, 0.72f, 0.74f, 0.1f); part(0f, 0.150f, 0.019f, 0.078f, 0.0150f, 0.0022f, 0.003f); m.color(0.03f, 0.10f, 0.36f, 0.1f); part(0f, 0.150f, 0.0212f, 0.070f, 0.0065f, 0.0012f, 0.002f)
            for (i in -1..1) { m.color(0.024f, 0.033f, 0.070f, 0.10f); part(i * 0.071f, 0.262f, 0.018f, 0.031f, 0.041f, 0.024f, 0.008f); m.color(0.015f, 0.020f, 0.045f, 0.12f); part(i * 0.071f, 0.234f, 0.020f, 0.0325f, 0.0125f, 0.025f, 0.004f); m.color(0.30f, 0.31f, 0.33f, 0.7f); part(i * 0.071f, 0.240f, 0.0445f, 0.0045f, 0.0045f, 0.0015f, 0.0044f) }
            return m.floats()
        }

        private fun radio(off: Float): FloatArray {
            val m = MeshBuilder(6000); val rx = sx * 0.56f; val rz = sz - 0.085f
            // it lies on the chest: its own up and out from the cloth above and below it
            val ya = chestY(rx, rz + 0.03f); val yb = chestY(rx, rz - 0.03f); val s = ((yb - ya) / 0.06f).coerceIn(-0.4f, 0.4f); val l = sqrt(1f + s * s)
            val u = floatArrayOf(0f, -s / l, 1f / l); val f = floatArrayOf(0f, -1f / l, -s / l); val y = min(chestY(rx, rz), (ya + yb) / 2f) - off
            fun part(px: Float, pz: Float, py: Float, w: Float, h: Float, d: Float, r: Float) = pad(m, rx + px, y + u[1] * pz + f[1] * py, rz + u[2] * pz + f[2] * py, u, f, w, h, d, r)
            m.color(0.035f, 0.037f, 0.042f, 0.25f); part(0f, 0f, 0f, 0.0245f, 0.034f, 0.021f, 0.009f)
            m.color(0.10f, 0.105f, 0.115f, 0.1f); for (i in 0..4) part(0f, 0.016f - 0.0062f * i, 0.0205f, 0.0155f, 0.0017f, 0.0016f, 0.0015f)      // the loudspeaker's slots
            m.color(0.55f, 0.10f, 0.05f, 0.35f); part(-0.012f, 0.0265f, 0.0195f, 0.0042f, 0.0030f, 0.0022f, 0.0022f)
            m.color(0.07f, 0.075f, 0.085f, 0.2f); part(0.0245f, 0.004f, 0.007f, 0.0035f, 0.015f, 0.008f, 0.003f)                                  // the key on its side
            // the cable: out of its foot, a hanging loop, and in at the vest's zip
            val n = 260; val p = FloatArray(n * 3); val turns = 21f
            for (i in 0 until n) {
                val t = i / (n - 1f); val q = 1f - t
                val bx = q * q * q * rx + 3 * q * q * t * (rx + 0.004f) + 3 * q * t * t * 0.045f + t * t * t * 0.004f
                val bz = q * q * q * (rz - 0.031f) + 3 * q * q * t * (rz - 0.125f) + 3 * q * t * t * (rz - 0.135f) + t * t * t * (rz - 0.085f)
                val e = min(1f, min(t, q) * 14f); val r = 0.0052f * e; val w = turns * 2f * PI.toFloat() * t
                // square to the way it goes, in the chest's plane, and out of it
                val dx = 3 * q * q * 0.004f + 6 * q * t * (0.041f - rx) + 3 * t * t * -0.041f; val dz = 3 * q * q * -0.094f + 6 * q * t * -0.010f + 3 * t * t * 0.050f; val dl = max(1e-5f, hypot(dx, dz))
                p[i * 3] = bx + cos(w) * r * -dz / dl; p[i * 3 + 2] = bz + cos(w) * r * dx / dl
                p[i * 3 + 1] = chestY(bx, bz) - off - 0.0085f + sin(w) * r + 0.012f * (t * 8f - 7f).coerceAtLeast(0f)
            }
            m.color(0.045f, 0.045f, 0.05f, 0.3f); tube(m, p, n, 0.0019f, 6)
            return m.floats()
        }
    }
    private fun box(m: MeshBuilder, x: Float, y: Float, z: Float, hx: Float, hy: Float, hz: Float) {
        for (a in 0..2) for (e in intArrayOf(-1, 1)) { val h = floatArrayOf(hx, hy, hz); val b = (a + 1) % 3; val c = (a + 2) % 3; val n = FloatArray(3); n[a] = e.toFloat(); val p = Array(4) { i -> val v = floatArrayOf(x, y, z); v[a] += e * h[a]; v[b] += (if (i == 0 || i == 3) -1f else 1f) * h[b]; v[c] += (if (i < 2) -1f else 1f) * h[c]; v }
            for (i in if (e > 0) intArrayOf(0, 1, 2, 0, 2, 3) else intArrayOf(0, 2, 1, 0, 3, 2)) m.cv(p[i][0], p[i][1], p[i][2], n[0], n[1], n[2]) }
    }
    /** the breath tester: x towards who reads it, z up along it, the mouthpiece out of its top; the hand holds it in the middle */
    fun tester(): FloatArray { val m = MeshBuilder(2000); m.color(0.95f, 0.72f, 0.06f, 0.4f); box(m, 0f, 0f, 0f, 0.013f, 0.030f, 0.062f); m.color(0.03f, 0.035f, 0.04f, 0.5f); box(m, 0.012f, 0f, 0.026f, 0.0025f, 0.024f, 0.019f); m.color(0.10f, 0.11f, 0.12f, 0.2f); box(m, 0f, 0f, -0.064f, 0.0135f, 0.0305f, 0.006f); for (k in -1..1) box(m, 0.012f, k * 0.014f, -0.022f, 0.003f, 0.0045f, 0.0045f)
        m.color(0.93f, 0.94f, 0.95f, 0.5f); tube(m, floatArrayOf(-0.004f, 0f, 0.058f, -0.004f, 0f, 0.075f, -0.012f, 0f, 0.090f, -0.030f, 0f, 0.100f), 4, 0.0065f, 10); return m.floats() }
    /** "0,87" in lit segments on its screen, y to the reader's right; [bad]: red */
    fun digits(v: Float, bad: Boolean): FloatArray {
        val m = MeshBuilder(1200); if (bad) m.color(1f, 0.16f, 0.10f, 0f) else m.color(0.25f, 1f, 0.40f, 0f); val t = String.format(java.util.Locale.US, "%.2f", v.coerceIn(0f, 9.99f)); val seg = intArrayOf(0x77, 0x24, 0x5D, 0x6D, 0x2E, 0x6B, 0x7B, 0x25, 0x7F, 0x6F); var y = 0.0165f
        for (ch in t) { if (ch == '.') { box(m, 0.0152f, -(y + 0.0022f), 0.0166f, 0.0006f, 0.0014f, 0.0022f); y -= 0.0034f; continue }; val s = seg[ch - '0']; val cy = y - 0.0048f; val w = 0.0040f; val h = 0.0085f; val z = 0.026f; val k = 0.0011f
            if (s and 1 != 0) box(m, 0.0152f, -cy, z + h, 0.0006f, w - k, k); if (s and 2 != 0) box(m, 0.0152f, -(cy + w), z + h / 2, 0.0006f, k, h / 2 - k); if (s and 4 != 0) box(m, 0.0152f, -(cy - w), z + h / 2, 0.0006f, k, h / 2 - k); if (s and 8 != 0) box(m, 0.0152f, -cy, z, 0.0006f, w - k, k)
            if (s and 16 != 0) box(m, 0.0152f, -(cy + w), z - h / 2, 0.0006f, k, h / 2 - k); if (s and 32 != 0) box(m, 0.0152f, -(cy - w), z - h / 2, 0.0006f, k, h / 2 - k); if (s and 64 != 0) box(m, 0.0152f, -cy, z - h, 0.0006f, w - k, k); y -= 0.0118f }
        return m.floats()
    }
    /** what is under the cowling, in the outboard mesh's own measures: the block, the flywheel, the intakes, the leads. [plate]: the flange that holds the power back is there, with its seals;
     *  without it the intake is open and the screws shine */
    fun engine(plate: Boolean): FloatArray {
        val m = MeshBuilder(12000); val cx = -0.44f
        m.color(0.20f, 0.21f, 0.23f, 0.35f); box(m, cx, 0f, 0.41f, 0.30f, 0.19f, 0.015f); m.color(0.34f, 0.35f, 0.37f, 0.45f); box(m, cx - 0.03f, 0f, 0.53f, 0.15f, 0.105f, 0.11f); m.color(0.27f, 0.28f, 0.30f, 0.4f); box(m, cx - 0.21f, 0f, 0.54f, 0.055f, 0.125f, 0.095f); for (k in 0..3) box(m, cx - 0.272f, 0f, 0.475f + k * 0.043f, 0.008f, 0.10f, 0.013f)
        // the flywheel on top, under its black guard
        m.color(0.06f, 0.065f, 0.07f, 0.5f); val n = 25; for ((z, rr) in listOf(0.655f to 0.125f, 0.672f to 0.118f, 0.686f to 0.07f)) { val p = FloatArray(n * 3); for (i in 0 until n) { val a = i * 2f * PI.toFloat() / (n - 1); p[i * 3] = cx + 0.01f + cos(a) * rr; p[i * 3 + 1] = sin(a) * rr; p[i * 3 + 2] = z }; tube(m, p, n, 0.013f, 8) }; box(m, cx + 0.01f, 0f, 0.662f, 0.095f, 0.095f, 0.012f)
        // the leads
        for ((k, c) in listOf(floatArrayOf(0.55f, 0.06f, 0.05f), floatArrayOf(0.05f, 0.05f, 0.06f), floatArrayOf(0.08f, 0.16f, 0.45f)).withIndex()) { m.color(c[0], c[1], c[2], 0.4f); val p = FloatArray(9 * 3); for (i in 0..8) { val u = i / 8f; p[i * 3] = cx - 0.24f + 0.34f * u; p[i * 3 + 1] = -0.118f - 0.03f * sin(u * 3.1416f) - 0.008f * k; p[i * 3 + 2] = 0.47f + 0.045f * k + 0.05f * sin(u * 3.1416f * 2f) }; tube(m, p, 9, 0.0055f, 7) }
        // the intakes, on your side
        val ix = cx + 0.14f; m.color(0.42f, 0.43f, 0.45f, 0.55f); for (k in 0..2) { val z = 0.475f + k * 0.055f; tube(m, floatArrayOf(ix - 0.02f, 0f, z, ix + 0.03f, 0.01f, z, ix + 0.07f, 0.035f, z - 0.005f), 3, 0.020f, 12) }
        if (plate) { m.color(0.62f, 0.05f, 0.04f, 0.45f); box(m, ix + 0.012f, 0f, 0.53f, 0.007f, 0.066f, 0.088f); m.color(0.75f, 0.62f, 0.12f, 0.6f); for (e in intArrayOf(-1, 1)) for (z in floatArrayOf(0.455f, 0.605f)) box(m, ix + 0.021f, e * 0.052f, z, 0.004f, 0.007f, 0.007f) }
        else { m.color(0.02f, 0.02f, 0.02f, 0.1f); box(m, ix + 0.004f, 0f, 0.53f, 0.003f, 0.060f, 0.082f); m.color(0.92f, 0.93f, 0.95f, 0.95f); for (e in intArrayOf(-1, 1)) for (z in floatArrayOf(0.455f, 0.605f)) box(m, ix + 0.012f, e * 0.052f, z, 0.006f, 0.0075f, 0.0075f) }
        return m.floats()
    }
    /** a pair of handcuffs, about the middle between the wrists: x forward, y from wrist to wrist, z along the forearms */
    /** Where a handcuff closes on a wrist, measured on the person himself, sleeve and all: [hand], [elbow] the two joints in the bind pose, [skins] his meshes (their corners and how many).
     *  -> middle 3, along the forearm 3, across the wrist's wide side 3, half the wide side, half the narrow one (m); null: no such arm */
    fun wrist(hand: FloatArray, elbow: FloatArray, skins: List<Pair<ByteBuffer, Int>>): FloatArray? {
        val d = FloatArray(3) { elbow[it] - hand[it] }; val n = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]); if (n < 0.05f) return null; for (i in 0..2) d[i] /= n
        val u = if (abs(d[2]) < 0.8f) floatArrayOf(-d[1], d[0], 0f) else floatArrayOf(0f, -d[2], d[1]); val ul = sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]); for (i in 0..2) u[i] /= ul; val v = floatArrayOf(d[1] * u[2] - d[2] * u[1], d[2] * u[0] - d[0] * u[2], d[0] * u[1] - d[1] * u[0])
        val a = ArrayList<Float>(); val b = ArrayList<Float>(); var wide = 0.012f
        while (a.size < 24 && wide < 0.05f) { a.clear(); b.clear(); for ((q, m) in skins) for (i in 0 until m) { val o = i * 32; val x = q.getFloat(o) - hand[0]; val y = q.getFloat(o + 4) - hand[1]; val z = q.getFloat(o + 8) - hand[2]; val t = x * d[0] + y * d[1] + z * d[2]; if (abs(t - WRIST) > wide) continue; val p = x * u[0] + y * u[1] + z * u[2]; val r = x * v[0] + y * v[1] + z * v[2]; if (hypot(p, r) < 0.075f) { a.add(p); b.add(r) } }; wide += 0.008f }
        if (a.size < 6) return null
        // the way round in which it is widest; a few corners that stick out (a thumb's root, a cuff's fold) don't count
        var best = 0f; var o = FloatArray(0); for (k in 0 until 12) { val w = k * PI.toFloat() / 12f; val c = cos(w); val s = sin(w); val p = FloatArray(a.size) { a[it] * c + b[it] * s }.also { it.sort() }; val r = FloatArray(a.size) { -a[it] * s + b[it] * c }.also { it.sort() }; val cut = a.size / 14; val p0 = p[cut]; val p1 = p[p.size - 1 - cut]; val r0 = r[cut]; val r1 = r[r.size - 1 - cut]
            if (p1 - p0 > best) { best = p1 - p0; val mp = (p0 + p1) / 2f; val mr = (r0 + r1) / 2f; val x = mp * c - mr * s; val y = mp * s + mr * c; o = FloatArray(11); for (i in 0..2) { o[i] = hand[i] + d[i] * WRIST + u[i] * x + v[i] * y; o[3 + i] = d[i]; o[6 + i] = u[i] * c + v[i] * s }; o[9] = ((p1 - p0) / 2f).coerceIn(0.022f, 0.046f); o[10] = ((r1 - r0) / 2f).coerceIn(0.018f, 0.042f) } }
        return o
    }
    /** how far up the forearm from the wrist's joint it sits */ const val WRIST = 0.007f
    /** a handcuff closed round [w] (from [wrist]), in the bind pose: two thin hoops, the cheek between them, the lock's housing on the narrow side */
    fun bracelet(w: FloatArray): FloatArray {
        val m = MeshBuilder(5000); val f = floatArrayOf(w[4] * w[8] - w[5] * w[7], w[5] * w[6] - w[3] * w[8], w[3] * w[7] - w[4] * w[6]); val a = w[9] + GAP; val b = w[10] + GAP; val n = 33; val p = FloatArray(n * 3)
        for (q in -1..1) { if (q == 0) m.color(0.50f, 0.52f, 0.55f, 0.85f) else m.color(0.64f, 0.66f, 0.69f, 0.9f); val g = if (q == 0) -0.0012f else 0f; for (i in 0 until n) { val t = i * 2f * PI.toFloat() / (n - 1); for (k in 0..2) p[i * 3 + k] = w[k] + w[3 + k] * q * 0.0036f + w[6 + k] * cos(t) * (a + g) + f[k] * sin(t) * (b + g) }; tube(m, p, n, if (q == 0) 0.0030f else 0.0026f, 8) }
        m.color(0.58f, 0.60f, 0.63f, 0.85f); pad(m, w[0] + f[0] * (b + 0.003f), w[1] + f[1] * (b + 0.003f), w[2] + f[2] * (b + 0.003f), floatArrayOf(w[3], w[4], w[5]), f, 0.014f, 0.0065f, 0.004f, 0.002f); return m.floats()
    }
    private const val GAP = 0.0022f
    /** how far the hoop is from the middle of [w] towards ([x], [y], [z]) */ fun hoop(w: FloatArray): Float = (w[9] + w[10]) / 2f + GAP
    /** one link of the chain, [LINK] long along x */
    fun link(): FloatArray { val m = MeshBuilder(900); m.color(0.56f, 0.58f, 0.61f, 0.85f); val n = 15; val p = FloatArray(n * 3); for (i in 0 until n) { val a = i * 2f * PI.toFloat() / (n - 1); p[i * 3] = cos(a) * (LINK / 2f + 0.002f); p[i * 3 + 1] = sin(a) * 0.0052f; p[i * 3 + 2] = 0f }; tube(m, p, n, 0.0017f, 6); return m.floats() }
    const val LINK = 0.017f
    fun cuffs(): FloatArray {
        val m = MeshBuilder(6000); m.color(0.62f, 0.64f, 0.67f, 0.85f)
        for (e in intArrayOf(-1, 1)) {
            val n = 33; val p = FloatArray(n * 3); for (q in 0..1) { for (i in 0 until n) { val a = i * 2f * PI.toFloat() / (n - 1); p[i * 3] = cos(a) * 0.034f; p[i * 3 + 1] = e * 0.058f + sin(a) * 0.031f; p[i * 3 + 2] = (q - 0.5f) * 0.007f }; tube(m, p, n, 0.0040f, 8) }
            // the lock's housing, on the inner side, towards you
            pad(m, -0.030f, e * 0.040f, 0f, floatArrayOf(0f, 0f, 1f), floatArrayOf(-0.86f, -0.5f * e, 0f), 0.013f, 0.0085f, 0.009f, 0.003f)
        }
        // three links between them
        m.color(0.55f, 0.57f, 0.60f, 0.8f); for (k in -1..1) { val n = 17; val p = FloatArray(n * 3); for (i in 0 until n) { val a = i * 2f * PI.toFloat() / (n - 1); val u = cos(a) * 0.0105f; val w = sin(a) * 0.0058f; p[i * 3] = -0.030f + (if (k == 0) w else 0f); p[i * 3 + 1] = k * 0.0145f + u; p[i * 3 + 2] = if (k == 0) 0f else w }; tube(m, p, n, 0.0019f, 6) }
        return m.floats()
    }
    private const val NX = 24; private const val NZ = 36
    /** the cap sits a little lower at the back */
    private const val SLOPE = -0.10f

    // ---------------------------------------------------------------- shapes
    /** a sheet of [rows] x [cols] points with smooth normals; (ix, iy, iz) any point on its inner side */
    private fun sheet(m: MeshBuilder, p: FloatArray, rows: Int, cols: Int, ix: Float, iy: Float, iz: Float, closed: Boolean) {
        val nn = FloatArray(p.size)
        for (r in 0 until rows) for (c in 0 until cols) {
            val o = (r * cols + c) * 3
            val c0 = if (closed) (c + cols - 2) % (cols - 1) else max(0, c - 1); val c1 = if (closed) (c + 1) % (cols - 1) else min(cols - 1, c + 1); val r0 = max(0, r - 1); val r1 = min(rows - 1, r + 1)
            val a = (r * cols + c0) * 3; val b = (r * cols + c1) * 3; val d = (r0 * cols + c) * 3; val e = (r1 * cols + c) * 3
            val ux = p[b] - p[a]; val uy = p[b + 1] - p[a + 1]; val uz = p[b + 2] - p[a + 2]; val vx = p[e] - p[d]; val vy = p[e + 1] - p[d + 1]; val vz = p[e + 2] - p[d + 2]
            var x = uy * vz - uz * vy; var y = uz * vx - ux * vz; var z = ux * vy - uy * vx; val l = sqrt(x * x + y * y + z * z)
            if (l < 1e-12f) { x = p[o] - ix; y = p[o + 1] - iy; z = p[o + 2] - iz; val k = max(1e-9f, sqrt(x * x + y * y + z * z)); x /= k; y /= k; z /= k } else { x /= l; y /= l; z /= l }
            nn[o] = x; nn[o + 1] = y; nn[o + 2] = z
        }
        // all of a sheet's normals turned the same way: outwards for most of it
        var s = 0f; for (i in 0 until rows * cols) s += (p[i * 3] - ix) * nn[i * 3] + (p[i * 3 + 1] - iy) * nn[i * 3 + 1] + (p[i * 3 + 2] - iz) * nn[i * 3 + 2]
        val g = if (s < 0f) -1f else 1f
        fun v(i: Int) = m.cv(p[i * 3], p[i * 3 + 1], p[i * 3 + 2], nn[i * 3] * g, nn[i * 3 + 1] * g, nn[i * 3 + 2] * g)
        for (r in 0 until rows - 1) for (c in 0 until cols - 1) {
            val a = r * cols + c; val b = a + 1; val d = a + cols; val e = d + 1
            if (g > 0f) { v(a); v(b); v(e); v(a); v(e); v(d) } else { v(a); v(e); v(b); v(a); v(d); v(e) }
        }
    }
    private fun tube(m: MeshBuilder, p: FloatArray, n: Int, r: Float, seg: Int) {
        val q = FloatArray(n * (seg + 1) * 3); val c = FloatArray(3); var ux = 0f; var uy = 0f; var uz = 1f
        for (i in 0 until n) {
            val a = max(0, i - 1) * 3; val b = min(n - 1, i + 1) * 3; var dx = p[b] - p[a]; var dy = p[b + 1] - p[a + 1]; var dz = p[b + 2] - p[a + 2]; val l = max(1e-9f, sqrt(dx * dx + dy * dy + dz * dz)); dx /= l; dy /= l; dz /= l
            var k = ux * dx + uy * dy + uz * dz; if (abs(k) > 0.97f) { ux = if (abs(dx) < 0.7f) 1f else 0f; uy = if (ux == 0f) 1f else 0f; uz = 0f; k = ux * dx + uy * dy }
            ux -= k * dx; uy -= k * dy; uz -= k * dz; val h = sqrt(ux * ux + uy * uy + uz * uz); ux /= h; uy /= h; uz /= h
            val wx = dy * uz - dz * uy; val wy = dz * ux - dx * uz; val wz = dx * uy - dy * ux
            for (s in 0..seg) { val t = s * 2f * PI.toFloat() / seg; val e = cos(t) * r; val f = sin(t) * r; val o = (i * (seg + 1) + s) * 3; q[o] = p[i * 3] + ux * e + wx * f; q[o + 1] = p[i * 3 + 1] + uy * e + wy * f; q[o + 2] = p[i * 3 + 2] + uz * e + wz * f }
        }
        // (inside: each piece's own middle; pieces short enough that one point serves)
        var i = 0
        while (i < n - 1) { val e = min(n - 1, i + 4); for (k in 0..2) c[k] = (p[i * 3 + k] + p[e * 3 + k]) / 2f; sheet(m, q.copyOfRange(i * (seg + 1) * 3, (e + 1) * (seg + 1) * 3), e - i + 1, seg + 1, c[0], c[1], c[2], true); i = e }
    }
    /** a box with round corners and edges lying on a surface: half width [w], half height [h] along [u], [d] thick along [f] */
    private fun pad(m: MeshBuilder, x: Float, y: Float, z: Float, u: FloatArray, f: FloatArray, w: Float, h: Float, d: Float, r: Float) {
        val e = min(r, d * 0.45f); val cols = 33; val rows = 7; val q = FloatArray(rows * cols * 3)
        val sx = u[1] * f[2] - u[2] * f[1]; val sy = u[2] * f[0] - u[0] * f[2]; val sz = u[0] * f[1] - u[1] * f[0]
        for (j in 0 until rows) {
            // up its side, round the edge, then in to the middle of the face
            val (inn, up) = when (j) { 0 -> 0f to 0f; in 1..5 -> { val t = (j - 1) / 4f * PI.toFloat() / 2f; e * (1f - cos(t)) to d - e + e * sin(t) }; else -> 9f to d }
            for (c in 0 until cols) {
                val a = 2f * PI.toFloat() * (c % 32 + 0.5f) / 32f; val ca = cos(a); val sa = sin(a); val rr = min(r, min(w, h))
                val px = if (inn > 1f) 0f else (w - rr) * sign(ca) + (rr - min(inn, rr)) * ca; val pz = if (inn > 1f) 0f else (h - rr) * sign(sa) + (rr - min(inn, rr)) * sa
                val o = (j * cols + c) * 3; q[o] = x + sx * px + u[0] * pz + f[0] * up; q[o + 1] = y + sy * px + u[1] * pz + f[1] * up; q[o + 2] = z + sz * px + u[2] * pz + f[2] * up
            }
        }
        sheet(m, q, rows, cols, x + f[0] * d * 0.3f, y + f[1] * d * 0.3f, z + f[2] * d * 0.3f, true)
    }

    /** the cap round an ellipse a x b about (cx, cy), its lower edge at z0 there; [hTop] the crown's height over it */
    private class Cap(val cx: Float, val cy: Float, val z0: Float, val a: Float, val b: Float, val hTop: Float) {
        val m = MeshBuilder(12000)
        /** the point [d] outside the ellipse and [h] up, [t] round from the front (+ to the person's left) */
        fun at(t: Float, d: Float, h: Float, o: FloatArray, i: Int) {
            var nx = sin(t) / a; var ny = -cos(t) / b; val l = hypot(nx, ny); nx /= l; ny /= l
            o[i] = cx + a * sin(t) + nx * d; o[i + 1] = cy - b * cos(t) + ny * d; o[i + 2] = z0 + SLOPE * (o[i + 1] - cy) + h
        }
        /** rows of (d, h, how much higher at the front) all the way round */
        fun ring(vararg r: Float) {
            val rows = r.size / 3; val q = FloatArray(rows * (N + 1) * 3)
            for (j in 0 until rows) for (c in 0..N) { val t = 2f * PI.toFloat() * (c % N) / N; val f = 0.5f + 0.5f * cos(t); at(t, r[j * 3], r[j * 3 + 1] + r[j * 3 + 2] * f * f, q, (j * (N + 1) + c) * 3) }
            sheet(m, q, rows, N + 1, cx, cy, z0 + hTop * 0.4f, true)
        }
        fun mesh(): FloatArray {
            val e = hTop - 0.010f; val up = 0.011f                                     // the crown's edge, and how much its front stands up
            val navy = floatArrayOf(0.022f, 0.034f, 0.085f)
            m.color(0.03f, 0.03f, 0.035f); ring(-0.0045f, 0.016f, 0f, -0.0040f, 0.002f, 0f, -0.0015f, 0f, 0f)                             // the sweatband inside
            m.color(navy[0], navy[1], navy[2], 0.05f); ring(-0.0015f, 0f, 0f, 0.0015f, 0f, 0f, 0.0032f, 0.0015f, 0f, 0.0038f, 0.0045f, 0f)
            m.color(0.86f, 0.87f, 0.88f, 0.08f); ring(0.0030f, 0.0040f, 0f, 0.0044f, 0.0050f, 0f, 0.0046f, 0.020f, 0f, 0.0050f, 0.0345f, 0f, 0.0036f, 0.0358f, 0f)
            m.color(navy[0], navy[1], navy[2], 0.05f)
            ring(0.0036f, 0.0352f, 0f, 0.0058f, 0.0362f, 0f, 0.0080f, 0.0390f, 0.001f, 0.0145f, 0.0350f + (e - 0.035f) * 0.42f, up * 0.4f, 0.0215f, 0.0350f + (e - 0.035f) * 0.72f, up * 0.75f, 0.0255f, e - 0.0035f, up, 0.0262f, e - 0.0012f, up)
            // the piping round the crown's edge
            val pp = FloatArray(8 * 3); for (i in 0..7) { val t = i * 2f * PI.toFloat() / 7f; pp[i * 3] = 0.0262f + 0.0021f * cos(t); pp[i * 3 + 1] = e + 0.0021f * sin(t); pp[i * 3 + 2] = up }
            m.color(0.045f, 0.065f, 0.15f, 0.15f); piping(pp)
            m.color(navy[0], navy[1], navy[2], 0.04f)
            top(e, up)
            peak(); strap(); badge(e, up)
            return m.floats()
        }
        /** a patrol helmet: a white shell down over the ears and the nape, its black edge, a blue band, the visor pushed up */
        fun helmet(): FloatArray {
            val rows = 13; val q = FloatArray(rows * (N + 1) * 3); val hi = hTop + 0.024f
            // the rim: over the brows in front, down behind them
            fun rim(t: Float): Float { val f = 0.5f - 0.5f * cos(t); return 0.004f - 0.062f * (f * 1.9f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) } }
            fun shell(t: Float, j: Float, out: Float, o: FloatArray, i: Int) { val lo = rim(t); val u = j.coerceIn(0f, 1f); val p = u * PI.toFloat() / 2f; val w = max(0f, cos(p)).pow(0.72f); val h = lo + (hi + out - lo) * max(0f, sin(p)).pow(1.12f); at(t, 0.017f + out + 0.006f * sin(p * 2f), h, o, i); o[i] = cx + (o[i] - cx) * w; o[i + 1] = cy + (o[i + 1] - cy) * w; o[i + 2] = z0 + SLOPE * (o[i + 1] - cy) + h }
            for (j in 0 until rows) for (c in 0..N) shell(2f * PI.toFloat() * (c % N) / N, j / (rows - 1f), 0f, q, (j * (N + 1) + c) * 3)
            m.color(0.80f, 0.81f, 0.82f, 0.55f); sheet(m, q, rows, N + 1, cx, cy, z0 + 0.03f, true)
            val e = FloatArray((N + 1) * 3); for (c in 0..N) shell(2f * PI.toFloat() * (c % N) / N, 0f, 0.0005f, e, c * 3); m.color(0.02f, 0.02f, 0.023f, 0.3f); tube(m, e, N + 1, 0.0052f, 8)
            fun strip(a: Float, b: Float, t0: Float, t1: Float, out: Float) { val n = 41; val s = FloatArray(4 * n * 3); for (j in 0..3) for (c in 0 until n) shell(t0 + (t1 - t0) * c / (n - 1), a + (b - a) * j / 3f, out, s, (j * n + c) * 3); sheet(m, s, 4, n, cx, cy, z0 + 0.03f, false) }
            m.color(0.02f, 0.08f, 0.38f, 0.5f); strip(0.20f, 0.29f, 0.95f, 2f * PI.toFloat() - 0.95f, 0.0012f)
            m.color(0.03f, 0.04f, 0.05f, 0.93f); strip(0.34f, 0.80f, -1.05f, 1.05f, 0.0095f); m.color(0.02f, 0.02f, 0.023f, 0.3f); strip(0.30f, 0.35f, -1.08f, 1.08f, 0.0105f)
            val c = FloatArray(3); val d = FloatArray(3); m.color(0.03f, 0.03f, 0.035f, 0.4f); for (s in intArrayOf(-1, 1)) { shell(s * 1.16f, 0.40f, 0.004f, c, 0); shell(s * 1.16f, 0.40f, 0.03f, d, 0); disc(c, d, 0.0145f, 0.0075f, false) }
            return m.floats()
        }
        private fun piping(r: FloatArray) {
            // a thin tube: its own middle is the inside, so it goes in short pieces
            val s = 4; for (g in 0 until N / s) {
                val q = FloatArray(8 * (s + 1) * 3); val c = FloatArray(3); val f0 = 0.5f + 0.5f * cos(2f * PI.toFloat() * (g * s + s / 2f) / N); at(2f * PI.toFloat() * (g * s + s / 2f) / N, 0.0262f, hTop - 0.010f + r[2] * f0 * f0, c, 0)
                for (j in 0..7) for (k in 0..s) { val t = 2f * PI.toFloat() * (g * s + k) / N; val f = 0.5f + 0.5f * cos(t); at(t, r[j * 3], r[j * 3 + 1] + r[j * 3 + 2] * f * f, q, (j * (s + 1) + k) * 3) }
                sheet(m, q, 8, s + 1, c[0], c[1], c[2], false)
            }
        }
        private fun top(e: Float, up: Float) {
            // the crown's top: stretched cloth, dipping a little inside the edge, over the head in the middle
            val k = floatArrayOf(1f, 0.93f, 0.82f, 0.66f, 0.45f, 0.22f, 0.0f); val dz = floatArrayOf(0f, 0.0004f, 0.0022f, 0.0055f, 0.0085f, 0.0098f, 0.010f); val q = FloatArray(k.size * (N + 1) * 3)
            for (j in k.indices) for (c in 0..N) {
                val t = 2f * PI.toFloat() * (c % N) / N; val f = 0.5f + 0.5f * cos(t); val i = (j * (N + 1) + c) * 3; at(t, 0.0255f, 0f, q, i)
                q[i] = cx + (q[i] - cx) * k[j]; q[i + 1] = cy + (q[i + 1] - cy) * k[j]
                q[i + 2] = z0 + SLOPE * (q[i + 1] - cy) + e + 0.0012f + up * f * f * k[j] * k[j] + dz[j]
            }
            sheet(m, q, k.size, N + 1, cx, cy, z0 - 0.2f, true)
        }
        private fun peak() {
            val cols = 41; val half = 1.08f; val len = 0.052f; val th = 0.0016f
            // across it: the top from the band out, round the edge, back underneath
            val g = floatArrayOf(0f, 1f, 0.2f, 1f, 0.4f, 1f, 0.6f, 1f, 0.8f, 1f, 0.94f, 1f, 0.985f, 0.7f, 1f, 0f, 0.985f, -0.7f, 0.94f, -1f, 0.6f, -1f, 0.3f, -1f, 0f, -1f)
            val rows = g.size / 2; val q = FloatArray(rows * cols * 3)
            for (c in 0 until cols) {
                val s = c * 2f / (cols - 1) - 1f; val t = s * half; val l = len * (1f - s * s).coerceAtLeast(0f).pow(0.62f) + 0.0025f; val i0 = FloatArray(3); at(t, 0.0025f, 0.0045f, i0, 0)
                // it goes forward rather than outward, and down, more so at its sides
                var ox = sin(t) * 0.42f; var oy = -cos(t) * 0.42f - 0.58f; val ol = hypot(ox, oy); ox /= ol; oy /= ol
                for (j in 0 until rows) {
                    val w = g[j * 2]; val o = (j * cols + c) * 3
                    q[o] = i0[0] + ox * l * w; q[o + 1] = i0[1] + oy * l * w; q[o + 2] = i0[2] - l * (0.34f * w + 0.20f * w * w) + g[j * 2 + 1] * th
                }
            }
            m.color(0.012f, 0.012f, 0.014f, 0.86f); sheet(m, q, rows, cols, cx, cy - b - 0.02f, z0 - 0.012f, false)
        }
        private fun strap() {
            // the cord over the peak and its two buttons
            val n = 34; val p = FloatArray(n * 3); val end = 1.22f
            for (i in 0 until n) { val s = i * 2f / (n - 1) - 1f; at(s * end, 0.0066f, 0.0095f + 0.006f * s * s, p, i * 3) }
            m.color(0.62f, 0.64f, 0.67f, 0.7f); tube(m, p, n, 0.0021f, 8)
            for (s in intArrayOf(-1, 1)) { val c = FloatArray(3); val d = FloatArray(3); at(s * end, 0.0040f, 0.0155f, c, 0); at(s * end, 0.0140f, 0.0155f, d, 0); disc(c, d, 0.0062f, 0.0042f, false) }
        }
        private fun badge(e: Float, up: Float) {
            // on the front of the crown, leaning out as it does
            val h0 = 0.0350f + (e - 0.035f) * 0.42f + up * 0.4f; val lo = FloatArray(3); val hi = FloatArray(3); at(0f, 0.0080f, 0.040f, lo, 0); at(0f, 0.0145f, h0, hi, 0)
            val dy = hi[1] - lo[1]; val dz = hi[2] - lo[2]; val l = hypot(dy, dz); val c = floatArrayOf(cx, (lo[1] + hi[1]) / 2f, (lo[2] + hi[2]) / 2f)
            disc(c, floatArrayOf(cx, c[1] - dz / l * 0.01f, c[2] + dy / l * 0.01f), 0.0150f, 0.0050f, true)
        }
        /** a round metal piece at [c] facing [to], with a raised rim round a domed middle ([rim]) or just domed */
        private fun disc(c: FloatArray, to: FloatArray, r: Float, d: Float, rim: Boolean) {
            var fx = to[0] - c[0]; var fy = to[1] - c[1]; var fz = to[2] - c[2]; val l = sqrt(fx * fx + fy * fy + fz * fz); fx /= l; fy /= l; fz /= l
            val h = max(1e-6f, hypot(fx, fy)); val sx = -fy / h; val sy = fx / h; val ux = -fz * sy; val uy = fz * sx; val uz = fx * sy - fy * sx
            val k = if (rim) floatArrayOf(1f, -0.6f, 1f, 0.55f, 0.97f, 0.85f, 0.91f, 1f, 0.84f, 0.88f, 0.80f, 0.55f, 0.74f, 0.58f, 0.5f, 0.86f, 0.25f, 1.02f, 0f, 1.08f) else floatArrayOf(1f, -0.4f, 1f, 0.3f, 0.86f, 0.7f, 0.5f, 0.95f, 0f, 1.05f)
            val rows = k.size / 2; val q = FloatArray(rows * 29 * 3)
            for (j in 0 until rows) for (i in 0..28) { val t = 2f * PI.toFloat() * (i % 28) / 28f; val e = k[j * 2] * r; val x = cos(t) * e; val z = sin(t) * e; val g = k[j * 2 + 1] * d; val o = (j * 29 + i) * 3; q[o] = c[0] + sx * x + ux * z + fx * g; q[o + 1] = c[1] + sy * x + uy * z + fy * g; q[o + 2] = c[2] + uz * z + fz * g }
            m.color(0.66f, 0.68f, 0.71f, 0.8f); sheet(m, q, rows, 29, c[0] - fx * 0.01f, c[1] - fy * 0.01f, c[2] - fz * 0.01f, true)
        }
        companion object { const val N = 56 }
    }
}
