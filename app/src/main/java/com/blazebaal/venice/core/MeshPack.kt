package com.blazebaal.venice.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * The model files as they travel inside the APK: bit for bit the same vertices as the .mesh in the sources, about a
 * quarter smaller. A source file writes every corner of every triangle out in full; here each distinct corner is
 * written once and the triangles only say which. The build does it (baker, packAssets): the sources stay as the tools
 * write them, and [FleetBake.readMesh] reads both.
 *
 * "VPK1", then deflated: corners n, distinct m, the n references (how far below the next new corner; 0 = a new one) and
 * the m distinct corners channel by channel, every number split into its four bytes (alike bytes next to each other
 * are what deflate is good at).
 */
object MeshPack {
    val MAGIC = byteArrayOf('V'.code.toByte(), 'P'.code.toByte(), 'K'.code.toByte(), '1'.code.toByte())

    fun write(a: FloatArray, stride: Int = STRIDE): ByteArray {
        val n = a.size / stride; val w = MeshIndex.weld(a, n, stride)
        val index = w?.index ?: IntArray(n) { it }; val src = w?.src ?: IntArray(n) { it }; val m = w?.verts ?: n
        val out = ByteArrayOutputStream(); out.write(MAGIC)
        val def = Deflater(9)
        DataOutputStream(DeflaterOutputStream(out, def, 1 shl 16).buffered(1 shl 16)).use { d ->
            d.writeInt(n); d.writeInt(m)
            var next = 0; val back = IntArray(n) { i -> val b = next - index[i]; if (b == 0) next++; b }
            for (p in 3 downTo 0) for (v in back) d.write(v ushr (8 * p))
            for (c in 0 until stride) for (p in 3 downTo 0) for (k in 0 until m) d.write(a[src[k] * stride + c].toRawBits() ushr (8 * p))
        }
        def.end()
        return out.toByteArray()
    }

    /** what follows [MAGIC], already inflating */
    fun read(inp: InputStream, stride: Int = STRIDE): FloatArray {
        val chunk = ByteArray(1 shl 16)
        fun fill(n: Int) { var o = 0; while (o < n) { val k = inp.read(chunk, o, n - o); if (k < 0) throw EOFException(); o += k } }
        fun int(o: Int) = ((chunk[o].toInt() and 255) shl 24) or ((chunk[o + 1].toInt() and 255) shl 16) or ((chunk[o + 2].toInt() and 255) shl 8) or (chunk[o + 3].toInt() and 255)
        fun planes(into: IntArray, n: Int) {
            java.util.Arrays.fill(into, 0, n, 0)
            for (p in 0 until 4) { var done = 0
                while (done < n) { val k = minOf(chunk.size, n - done); fill(k); for (j in 0 until k) into[done + j] = (into[done + j] shl 8) or (chunk[j].toInt() and 255); done += k } }
        }
        fill(8); val n = int(0); val m = int(4)
        if (n < 0 || m < 0 || m > n) throw java.io.IOException("mesh: $m of $n")
        val ref = IntArray(n); planes(ref, n)
        val src = IntArray(m); var next = 0
        for (i in 0 until n) { val b = ref[i]; ref[i] = next - b; if (b == 0) { if (next < m) src[next] = i; next++ } }
        if (next != m) throw java.io.IOException("mesh: $next distinct, not $m")
        val out = FloatArray(n * stride); val one = IntArray(m)
        for (c in 0 until stride) { planes(one, m); var o = c; for (i in 0 until n) { out[o] = Float.fromBits(one[ref[i]]); o += stride } }
        MeshIndex.tell(out, MeshIndex.Welded(m, ref, src))
        return out
    }
}
