package com.blazebaal.venice.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs

/**
 * The model files as they travel inside the APK, about a third of the format before it. The build makes them (baker,
 * packAssets): the sources stay as the tools write them, and [FleetBake.readMesh] reads both.
 *
 * Two things make them small. A source file writes every corner of every triangle out in full; here each distinct corner
 * is written once and the triangles only say which. And a source carries seven digits of everything, most of them noise
 * nobody can see and deflate can do nothing with: here ([settle]) positions go in eighths of a millimetre, normals in
 * 1/1024 (the GPU gets them in 1/511), texture coordinates in 1/32768 and baked light in 1/2048. What a corner's first
 * extra number holds (the material) and whatever takes only a few values stays exactly as it was.
 *
 * "VPK2", then deflated: corners n, distinct m, the n references (how far below the next new corner; 0 = a new one), then
 * the channels one by one: how they are written ([RAW], [PLAIN], [STEP], [BESIDE]), in which fraction, how many bytes a number
 * takes, and those bytes, alike ones next to each other.
 */
object MeshPack {
    val MAGIC = byteArrayOf('V'.code.toByte(), 'P'.code.toByte(), 'K'.code.toByte(), '2'.code.toByte())
    /** a channel's numbers as float bits; as fractions; as the difference from the corner before; the same, of what the channel before doesn't say already */
    private const val RAW = 0; private const val PLAIN = 1; private const val STEP = 2; private const val BESIDE = 3
    private const val EXACT = -1

    /** per channel the fraction its numbers are kept in (1 / 2^that), or [EXACT] */
    fun fractions(a: FloatArray, stride: Int = STRIDE): IntArray {
        val f = IntArray(stride) { EXACT }; if (stride != STRIDE || a.isEmpty()) return f
        fun most(c: Int): Float { var m = 0f; var i = c; while (i < a.size) { val v = abs(a[i]); if (!(v <= m)) m = v; i += stride }; return m }
        val far = maxOf(most(0), most(1), most(2))
        // (a watch, a fish, a pistol: finer still)
        if (far < 60000f) { val k = if (far < 1f) 16 else if (far < 1000f) 13 else 12; f[0] = k; f[1] = k; f[2] = k }
        if (maxOf(most(3), most(4), most(5)) <= 1.001f) { f[3] = 10; f[4] = 10; f[5] = 10 }
        for (c in 6..7) if (most(c) < 30000f) f[c] = 15
        for (c in 9..11) { val m = most(c); if (m < 16f && many(a, c, stride)) f[c] = if (m < 0.1f) 15 else 11 }
        return f
    }
    /** more than a handful of values: light or a shade worked out for every corner, not a setting */
    private fun many(a: FloatArray, c: Int, stride: Int): Boolean { val s = HashSet<Int>(); var i = c; while (i < a.size) { s.add(a[i].toRawBits()); if (s.size > 256) return true; i += stride }; return false }
    private fun coded(v: Float, k: Int) = Math.rint(v.toDouble() * (1 shl k)).toInt()
    private fun value(q: Int, k: Int) = (q.toDouble() / (1 shl k)).toFloat()

    /** the numbers as they will come back */
    fun settle(a: FloatArray, f: IntArray): FloatArray { val s = f.size; return FloatArray(a.size) { i -> val k = f[i % s]; if (k == EXACT) a[i] else value(coded(a[i], k), k) } }

    fun write(source: FloatArray, stride: Int = STRIDE): ByteArray {
        val f = fractions(source, stride); val a = settle(source, f)
        val n = a.size / stride; val w = MeshIndex.weld(a, n, stride)
        val index = w?.index ?: IntArray(n) { it }; val src = w?.src ?: IntArray(n) { it }; val m = w?.verts ?: n
        val out = ByteArrayOutputStream(); out.write(MAGIC)
        val def = Deflater(9); val trial = Deflater(5); val sink = ByteArray(1 shl 16)
        fun size(b: ByteArray): Int { trial.reset(); trial.setInput(b); trial.finish(); var k = 0; while (!trial.finished()) k += trial.deflate(sink); return k }
        DataOutputStream(DeflaterOutputStream(out, def, 1 shl 16).buffered(1 shl 16)).use { d ->
            d.writeInt(n); d.writeInt(m)
            var next = 0; val back = IntArray(n) { i -> val b = next - index[i]; if (b == 0) next++; b }
            d.write(planes(back))
            var before: IntArray? = null
            for (c in 0 until stride) {
                val k = f[c]
                if (k == EXACT) { before = null; d.write(RAW); d.write(0); d.write(planes(IntArray(m) { a[src[it] * stride + c].toRawBits() })); continue }
                val q = IntArray(m) { coded(a[src[it] * stride + c], k) }; val prev = before?.takeIf { f[c - 1] == k }
                fun step(v: (Int) -> Int) = planes(IntArray(m) { fold(v(it) - (if (it > 0) v(it - 1) else 0)) })
                var how = PLAIN; var best = planes(IntArray(m) { fold(q[it]) }); var least = size(best)
                step { q[it] }.let { val z = size(it); if (z < least) { how = STEP; best = it; least = z } }
                if (prev != null) step { q[it] - prev[it] }.let { val z = size(it); if (z < least) { how = BESIDE; best = it } }
                d.write(how); d.write(k); d.write(best); before = q
            }
        }
        def.end(); trial.end()
        return out.toByteArray()
    }
    /** small numbers of either sign as small numbers */
    private fun fold(v: Int) = (v shl 1) xor (v shr 31)
    private fun unfold(v: Int) = (v ushr 1) xor -(v and 1)
    /** how many bytes the largest takes, then those bytes, the high ones first */
    private fun planes(v: IntArray): ByteArray {
        var all = 0; for (x in v) all = all or x; val b = (32 - Integer.numberOfLeadingZeros(all) + 7) / 8
        val o = ByteArray(1 + b * v.size); o[0] = b.toByte(); var at = 1
        for (p in b - 1 downTo 0) for (x in v) o[at++] = (x ushr (8 * p)).toByte()
        return o
    }

    /** what follows [MAGIC], already inflating */
    fun read(inp: InputStream, stride: Int = STRIDE): FloatArray {
        val chunk = ByteArray(1 shl 16)
        fun fill(n: Int) { var o = 0; while (o < n) { val k = inp.read(chunk, o, n - o); if (k < 0) throw EOFException(); o += k } }
        fun int(o: Int) = ((chunk[o].toInt() and 255) shl 24) or ((chunk[o + 1].toInt() and 255) shl 16) or ((chunk[o + 2].toInt() and 255) shl 8) or (chunk[o + 3].toInt() and 255)
        fun planes(into: IntArray, n: Int) {
            fill(1); val b = chunk[0].toInt(); if (b !in 0..4) throw java.io.IOException("mesh: $b bytes a number"); java.util.Arrays.fill(into, 0, n, 0)
            for (p in 0 until b) { var done = 0
                while (done < n) { val k = minOf(chunk.size, n - done); fill(k); for (j in 0 until k) into[done + j] = (into[done + j] shl 8) or (chunk[j].toInt() and 255); done += k } }
        }
        fill(8); val n = int(0); val m = int(4)
        if (n < 0 || m < 0 || m > n) throw java.io.IOException("mesh: $m of $n")
        val ref = IntArray(n); planes(ref, n)
        val src = IntArray(m); var next = 0
        for (i in 0 until n) { val b = ref[i]; ref[i] = next - b; if (b == 0) { if (next < m) src[next] = i; next++ } }
        if (next != m) throw java.io.IOException("mesh: $next distinct, not $m")
        val out = FloatArray(n * stride); var one = IntArray(m); var prev = IntArray(m); val v = FloatArray(m)
        for (c in 0 until stride) {
            fill(2); val how = chunk[0].toInt(); val k = chunk[1].toInt(); planes(one, m)
            if (how == RAW) for (i in 0 until m) v[i] = Float.fromBits(one[i])
            else {
                var at = 0
                if (how == PLAIN) for (i in 0 until m) one[i] = unfold(one[i]) else for (i in 0 until m) { at += unfold(one[i]); one[i] = at }
                if (how == BESIDE) for (i in 0 until m) one[i] += prev[i]
                // (a power of two: dividing by it in single precision is exact up to 24 bits, past them the double is rounded once, as when written)
                val by = 1.0 / (1 shl k); for (i in 0 until m) v[i] = (one[i] * by).toFloat()
                val t = prev; prev = one; one = t
            }
            var o = c; for (i in 0 until n) { out[o] = v[ref[i]]; o += stride }
        }
        MeshIndex.tell(out, MeshIndex.Welded(m, ref, src))
        return out
    }
}
