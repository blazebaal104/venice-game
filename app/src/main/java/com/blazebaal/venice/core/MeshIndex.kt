package com.blazebaal.venice.core

import java.nio.FloatBuffer

/** Triangles with every vertex written out -> the distinct vertices and an index list, without changing the picture:
 *  only vertices whose every bit is equal are merged, and index i stands for what was vertex i, so the ranges into a
 *  mesh (sub-cells, boat sections) keep their numbers. The GPU then transforms each shared vertex once instead of up to
 *  six times (a quad: 4 instead of 6; the starter: 41 000 instead of 187 500) and reads that much less memory.
 *  Resolution never touches this cost: it is what kept old phones slow at any resolution. */
object MeshIndex {
    /** [verts] distinct vertices, [index] one entry per original vertex; [src] (when the source was left alone): the
     *  original vertex each distinct one is a copy of */
    class Welded(val verts: Int, val index: IntArray, val src: IntArray? = null)

    /** bench_skip=weld: every vertex written out as before, for a like-for-like measurement in one build */
    @Volatile var enabled = true

    private fun mix(h: Int, v: Int): Int { var x = (h xor v) * -0x61c88647; x = x xor (x ushr 15); return x }

    /** the distinct ones among the first [n] vertices of [stride] floats in [a] ([a] is not touched) */
    fun weld(a: FloatArray, n: Int, stride: Int): Welded? {
        if (n < 6) return null
        known(a, n, stride)?.let { return it }
        var cap = 16; while (cap < n + n / 2) cap = cap shl 1
        val table = IntArray(cap); val mask = cap - 1            // 0 = empty, else distinct vertex + 1
        val index = IntArray(n); val src = IntArray(n); var out = 0
        for (i in 0 until n) {
            val s = i * stride
            var h = 17
            for (k in 0 until stride) h = mix(h, a[s + k].toRawBits())
            var j = h and mask; var found = -1
            while (true) {
                val e = table[j]; if (e == 0) break
                val o = src[e - 1] * stride; var eq = true
                for (k in 0 until stride) if (a[o + k].toRawBits() != a[s + k].toRawBits()) { eq = false; break }
                if (eq) { found = e - 1; break }
                j = (j + 1) and mask
            }
            if (found < 0) { found = out; src[out] = i; table[j] = ++out }
            index[i] = found
        }
        return Welded(out, index, src)
    }

    // what a packed model's file already said about itself (MeshPack): checked against the numbers as they are now, which
    // costs a tenth of finding it out again. Somebody changed them since: found out again
    private val told = java.util.WeakHashMap<FloatArray, Welded>()
    fun tell(a: FloatArray, w: Welded) { if (enabled && a.isNotEmpty()) synchronized(told) { told[a] = w } }
    private fun known(a: FloatArray, n: Int, stride: Int): Welded? {
        val w = synchronized(told) { told.remove(a) } ?: return null; val src = w.src ?: return null
        if (w.index.size != n || a.size != n * stride) return null
        for (i in 0 until n) { val f = src[w.index[i]]; if (f == i) continue; val o = f * stride; val s = i * stride
            for (k in 0 until stride) if (a[o + k].toRawBits() != a[s + k].toRawBits()) return null }
        return w
    }

    // models welded ahead, on the thread that decoded them, for the Mesh that will be made of the array (GL thread)
    private val ahead = java.util.WeakHashMap<FloatArray, Welded>()
    /** any thread, once [a] has its final contents */
    fun prepare(a: FloatArray?, stride: Int = 12) {
        if (a == null || a.size < 60 * stride || a.size % stride != 0) return
        val w = weld(a, a.size / stride, stride) ?: return
        synchronized(ahead) { ahead[a] = w }
    }
    fun take(a: FloatArray): Welded? = synchronized(ahead) { ahead.remove(a) }

    /** a unit normal as GL_INT_2_10_10_10_REV (10 bits an axis: 0.1 degrees) */
    fun normal10(x: Float, y: Float, z: Float): Int {
        fun q(v: Float) = Math.round(v.coerceIn(-1f, 1f) * 511f) and 1023
        return q(x) or (q(y) shl 10) or (q(z) shl 20)
    }

    /** the same on a tile's vertex stream, compacting it in place and looking back over the last [WINDOW] distinct vertices only (the mesher writes
     *  a wall's or a roof's corners next to each other): a tenth of the time and no table, on the worker threads. */
    fun weldNear(b: FloatBuffer, stride: Int): Welded? {
        if (!enabled || !b.hasArray() || b.isReadOnly) return null
        val a = b.array(); val base = b.arrayOffset(); val n = b.capacity() / stride
        if (n < 6) return null
        val index = IntArray(n); var out = 0
        for (i in 0 until n) {
            val s = base + i * stride
            val x = a[s].toRawBits(); val y = a[s + 1].toRawBits(); val z = a[s + 2].toRawBits()
            var found = -1
            var c = out - 1; val end = maxOf(0, out - WINDOW)
            while (c >= end) {
                val o = base + c * stride
                if (a[o].toRawBits() == x && a[o + 1].toRawBits() == y && a[o + 2].toRawBits() == z) {
                    var eq = true
                    for (k in 3 until stride) if (a[o + k].toRawBits() != a[s + k].toRawBits()) { eq = false; break }
                    if (eq) { found = c; break }
                }
                c--
            }
            if (found < 0) { found = out; if (out != i) System.arraycopy(a, s, a, base + out * stride, stride); out++ }
            index[i] = found
        }
        return Welded(out, index)
    }
    const val WINDOW = 12
}
