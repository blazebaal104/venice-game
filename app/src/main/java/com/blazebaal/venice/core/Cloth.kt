// What keeps clothes whole: a garment's picture is cut into pieces, and where two pieces meet the mesh has every point twice.
// Those twins must stay one point - in their weights, in the direction they are pushed out by the cloth's thickness, in the hem's
// line - or the seam opens and one sees through the sleeve. Worked out once, on the loading thread (render/Characters).
// A vertex: 32 bytes, position 3f, normal 3 bytes, bulk 1 byte, uv 2f, joints 4 bytes at 24, weights 4 bytes at 28.
package com.blazebaal.venice.core

import java.nio.ByteBuffer
import kotlin.math.*

object Cloth {
    /** for each vertex the first one at exactly the same place (itself, when it is alone) */
    fun weld(verts: ByteBuffer, n: Int): IntArray {
        val seen = HashMap<Long, Int>(n * 2); val next = IntArray(n) { -1 }; val to = IntArray(n) { it }
        for (v in 0 until n) { val o = v * 32; val x = verts.getInt(o); val y = verts.getInt(o + 4); val z = verts.getInt(o + 8)
            val key = (x * 73856093L) xor (y * 19349663L shl 7) xor (z * 83492791L shl 17); val head = seen[key]; if (head == null) { seen[key] = v; continue }
            var u: Int = head; while (u >= 0) { val q = u * 32; if (verts.getInt(q) == x && verts.getInt(q + 4) == y && verts.getInt(q + 8) == z) break; u = next[u] }
            if (u >= 0) to[v] = u else { next[v] = next[head]; next[head] = v } }
        return to
    }

    /** the edges where the cloth really ends (hem, cuffs, collar), as pairs of vertices: an edge that only the picture's cut leaves
     *  with one triangle on its own copy of the points has another one on the twins', and is no end. [weld]: from [weld], or groups */
    fun ends(idx: IntArray, weld: IntArray): IntArray {
        val count = HashMap<Long, Int>(idx.size * 2); fun key(a: Int, b: Int): Long { val p = weld[a]; val q = weld[b]; return (min(p, q).toLong() shl 32) or max(p, q).toLong() }
        var t = 0
        while (t + 2 < idx.size) { val a = weld[idx[t]]; val b = weld[idx[t + 1]]; val c = weld[idx[t + 2]]
            if (a != b && b != c && a != c) for (k in 0..2) { val e = key(idx[t + k], idx[t + (k + 1) % 3]); count[e] = (count[e] ?: 0) + 1 }; t += 3 }
        val out = IntArray(idx.size * 2); var m = 0; t = 0
        while (t + 2 < idx.size) { for (k in 0..2) { val a = idx[t + k]; val b = idx[t + (k + 1) % 3]; if (weld[a] != weld[b] && count[key(a, b)] == 1) { out[m++] = a; out[m++] = b } }; t += 3 }
        return out.copyOf(m)
    }

    /** how far (m) the twins of [verts] come apart when the cloth is pushed out by [inflate] and [build] as the vertex shader does it */
    fun gap(verts: ByteBuffer, n: Int, build: Float, inflate: Float): Float {
        val to = weld(verts, n); var most = 0f; val a = FloatArray(3); val b = FloatArray(3)
        for (v in 0 until n) if (to[v] != v) { push(verts, v, build, inflate, a); push(verts, to[v], build, inflate, b); most = max(most, sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2))) }
        return most
    }
    /** the vertex shader's push (CharacterStudio.VS): along the normal, against it where the bulk is below zero */
    fun push(verts: ByteBuffer, v: Int, build: Float, inflate: Float, o: FloatArray) {
        val q = v * 32; val w = verts.get(q + 15) / 127f; val d = w * build + (if (w < 0f) -inflate else inflate); for (k in 0..2) o[k] = verts.get(q + 12 + k) / 127f * d
    }

    /**
     * One direction for the twins at every seam. They used to have each its own normal, and the cloth's thickness pushed them up to
     * 14 mm apart. Now they share the middle one (the light crosses the seam without an edge too); where the cloth is folded back on
     * itself - a hem, a lining, normals facing each other - both sides move outwards, and the one that looks inwards keeps doing so
     * (its bulk is stored below zero: the shader pushes it against its normal). [crisp]: shoes, whose edges are to stay sharp: there
     * the thickness [solid] is put into the shape itself, and what differs a lot doesn't swell. [centre]: a point inside the limb or
     * trunk the vertex belongs to.
     */
    fun stitch(verts: ByteBuffer, n: Int, crisp: Boolean = false, solid: Float = 0f, centre: (Int, FloatArray) -> Unit) {
        val to = weld(verts, n); val at = HashMap<Int, ArrayList<Int>>(); for (v in 0 until n) if (to[v] != v) at.getOrPut(to[v]) { arrayListOf(to[v]) }.add(v)
        val m = FloatArray(3); val c = FloatArray(3); val sg = FloatArray(64); fun b(v: Int, k: Int) = verts.get(v * 32 + 12 + k) / 127f
        fun put(v: Int, x: Float, y: Float, z: Float) { verts.put(v * 32 + 12, (x * 127f).roundToInt().toByte()); verts.put(v * 32 + 13, (y * 127f).roundToInt().toByte()); verts.put(v * 32 + 14, (z * 127f).roundToInt().toByte()) }
        for (g in at.values) { val s = min(g.size, sg.size)
            // which of them look the same way, and the middle direction
            for (k in 0..2) m[k] = b(g[0], k); var mixed = false; var least = 1f
            repeat(3) { var x = 0f; var y = 0f; var z = 0f; for (i in 0 until s) { val v = g[i]; sg[i] = if (b(v, 0) * m[0] + b(v, 1) * m[1] + b(v, 2) * m[2] < 0f) -1f else 1f; x += sg[i] * b(v, 0); y += sg[i] * b(v, 1); z += sg[i] * b(v, 2) }
                val l = max(1e-6f, sqrt(x * x + y * y + z * z)); m[0] = x / l; m[1] = y / l; m[2] = z / l }
            for (i in 0 until s) { val d = b(g[i], 0) * m[0] + b(g[i], 1) * m[1] + b(g[i], 2) * m[2]; sg[i] = if (d < 0f) -1f else 1f; if (sg[i] != sg[0]) mixed = true; least = min(least, abs(d)) }
            if (!mixed && sg[0] < 0f) { for (k in 0..2) m[k] = -m[k]; for (i in 0 until s) sg[i] = 1f }
            if (mixed) { val o = g[0] * 32; centre(g[0], c); if (m[0] * (verts.getFloat(o) - c[0]) + m[1] * (verts.getFloat(o + 4) - c[1]) + m[2] * (verts.getFloat(o + 8) - c[2]) < 0f) { for (k in 0..2) m[k] = -m[k]; for (i in 0 until s) sg[i] = -sg[i] } }
            var bulk = 0; for (v in g) bulk = max(bulk, abs(verts.get(v * 32 + 15).toInt()))
            if (crisp) { for (v in g) { val o = v * 32; for (k in 0..2) verts.putFloat(o + k * 4, verts.getFloat(o + k * 4) + m[k] * solid) }
                if (mixed || least < 0.92f) { for (v in g) verts.put(v * 32 + 15, 0); continue } }
            for (i in 0 until s) { put(g[i], m[0] * sg[i], m[1] * sg[i], m[2] * sg[i]); verts.put(g[i] * 32 + 15, (if (sg[i] < 0f) -max(1, bulk) else bulk).toByte()) } }
        if (crisp) for (v in 0 until n) if (to[v] == v && v !in at) { val o = v * 32; for (k in 0..2) verts.putFloat(o + k * 4, verts.getFloat(o + k * 4) + b(v, k) * solid) }
    }

    /** four joints' weights as bytes that make exactly 255 together. Cut off one by one they made 252 to 255, different from a point to the
     *  next, and a point whose weights lack a hundredth hangs a hundredth nearer to the ground: up to 18 mm of saw teeth */
    fun weights(verts: ByteBuffer, v: Int, w: FloatArray) {
        var sum = 0f; for (k in 0..3) sum += w[k]; if (sum < 1e-6f) return
        var left = 255; var top = 0; for (k in 1..3) if (w[k] > w[top]) top = k
        for (k in 0..3) if (k != top) { val b = (w[k] / sum * 255f).roundToInt(); verts.put(v * 32 + 28 + k, b.toByte()); left -= b }
        verts.put(v * 32 + 28 + top, left.toByte())
    }

    /** [w] (0..1) from below [z0] to above [z1], without a corner */
    fun ease(z: Float, z0: Float, z1: Float): Float { val t = ((z - z0) / (z1 - z0)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
}
