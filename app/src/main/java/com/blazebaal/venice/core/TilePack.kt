package com.blazebaal.venice.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * A meshed chunk of the city as the APK carries it ("GTC4", deflated; the baker writes it, TileStreamer reads it).
 * Positions in centimetres (when they fit), normals in 1/127, everything else exact. A corner that repeats one of the
 * last [LOOK] is only a step back (a wall's six corners are four); the distinct ones go component by component, each
 * number split into its bytes, as the difference from the one before where that packs better. Half the size of the
 * format before it (GTC3), number for number the same. The triangles are already sorted into their sub-cells and the corners merged, both of
 * which the phone used to do for every chunk it came near, on a copy of the mesh written out in full.
 */
object TilePack {
    const val MAGIC = 0x47544334
    const val LOOK = 255

    /** bytes of component [c]: 2 = centimetres, 1 = a normal, 4 = a float as it is */
    private fun width(c: Int, cm: Boolean) = if (c < 3 && cm) 2 else if (c in 3..5) 1 else 4
    private fun coded(v: Float, w: Int): Int = when (w) {
        2 -> kotlin.math.round(v * 100f).toInt()          // (ties to even, as the format before)
        1 -> kotlin.math.round(v.coerceIn(-1f, 1f) * 127f).toInt()
        else -> v.toRawBits() }
    private fun value(q: Int, w: Int): Float = when (w) { 2 -> q.toShort() / 100f; 1 -> q.toByte() / 127f; else -> Float.fromBits(q) }

    /** what comes back for [v] (the baker checks itself against it) */
    fun rounded(v: Float, c: Int, cm: Boolean): Float { val w = width(c, cm); return value(coded(v, w), w) }
    fun fitsCm(a: FloatArray, stride: Int): Boolean { var i = 0; while (i < a.size) { for (c in 0 until 3) if (kotlin.math.abs(a[i + c]) > 327f) return false; i += stride }; return true }

    /** the numbers as they will come back, in the mesher's order: sorting, boxes and walls are worked out on these */
    fun settle(a: FloatArray, stride: Int): FloatArray { val cm = fitsCm(a, stride); return FloatArray(a.size) { rounded(a[it], it % stride, cm) } }

    /** [arrays]: settled and sorted; [cells]: what sorting them gave */
    fun write(marsh: Boolean, arrays: List<FloatArray>, strides: IntArray, cells: List<SubCells?>): ByteArray {
        val out = ByteArrayOutputStream(); val def = Deflater(9)
        DataOutputStream(DeflaterOutputStream(out, def, 1 shl 16).buffered(1 shl 16)).use { d ->
            d.writeInt(MAGIC); d.writeInt(if (marsh) 1 else 0)
            val trial = Deflater(4); val sink = ByteArray(1 shl 16)
            fun size(b: ByteArray): Int { trial.reset(); trial.setInput(b); trial.finish(); var n = 0; while (!trial.finished()) n += trial.deflate(sink); return n }
            for ((k, a) in arrays.withIndex()) {
                val s = strides[k]; val n = a.size / s; val cm = fitsCm(a, s)
                val q = IntArray(n * s) { i -> val c = i % s; coded(a[i], width(c, cm)) }
                val back = ByteArray(n); val fresh = IntArray(n); var m = 0
                val last = HashMap<Int, Int>()          // hash of a corner -> the last one that had it
                for (i in 0 until n) {
                    var h = 17; for (c in 0 until s) h = h * 31 + q[i * s + c]
                    val j = last.put(h, i)
                    if (j != null && i - j <= LOOK && (0 until s).all { q[j * s + it] == q[i * s + it] }) back[i] = (i - j).toByte()
                    else fresh[m++] = i
                }
                d.writeInt(n); d.writeInt(m); d.writeInt(s or (if (cm) 0x100 else 0))
                if (n > 0) { val e = cells[k]!!; for (v in e.first) d.writeInt(v); for (v in e.count) d.writeInt(v); for (v in e.box) d.writeFloat(v)
                    d.writeInt(e.walls?.size ?: -1); e.walls?.let { w -> for (v in w) d.writeFloat(v) } }
                d.write(back)
                for (c in 0 until s) {
                    val w = width(c, cm)
                    fun planes(diff: Boolean) = ByteArray(m * w).also { b -> for (i in 0 until m) {
                        val v = q[fresh[i] * s + c] - (if (diff && i > 0) q[fresh[i - 1] * s + c] else 0)
                        for (p in 0 until w) b[p * m + i] = (v ushr (8 * p)).toByte() } }
                    val plain = planes(false); val diff = planes(true)
                    if (size(diff) < size(plain)) { d.write(1); d.write(diff) } else { d.write(0); d.write(plain) }
                }
            }
            trial.end()
        }
        def.end()
        return out.toByteArray()
    }

    /** [corners]: the distinct ones, [index]: one entry per corner of every triangle */
    class Mesh(val corners: FloatArray, val index: IntArray, val cells: SubCells) {
        fun expand(stride: Int) = FloatArray(index.size * stride) { corners[index[it / stride] * stride + it % stride] }
    }
    class Tile(val marsh: Boolean, val meshes: Array<Mesh?>)

    /** [inp]: already inflating. [keep]: which meshes to keep (bit 0 the first...); the others are read past. Null: not a GTC4 */
    fun read(inp: InputStream, keep: Int = 15): Tile? {
        val chunk = ByteArray(1 shl 16); val box = java.nio.ByteBuffer.wrap(chunk)
        fun fill(n: Int) { var o = 0; while (o < n) { val k = inp.read(chunk, o, n - o); if (k < 0) throw EOFException(); o += k } }
        fun int(): Int { fill(4); return box.getInt(0) }
        fun past(n: Int) { var left = n; while (left > 0) { val k = minOf(chunk.size, left); fill(k); left -= k } }
        if (int() != MAGIC) return null
        val marsh = int() == 1; val out = arrayOfNulls<Mesh>(4); val cn = SubCells.N * SubCells.N
        for (k in 0 until 4) {
            val n = int(); val m = int(); val f = int(); val s = f and 255; val cm = f and 0x100 != 0
            if (n < 0 || m < 0 || m > n) throw java.io.IOException("tile: $m of $n")
            if (n == 0) { for (c in 0 until s) past(1); continue }
            fill(cn * 32); val cells0 = IntArray(cn) { box.getInt(it * 4) }; val count = IntArray(cn) { box.getInt((cn + it) * 4) }; val b6 = FloatArray(cn * 6) { box.getFloat((cn * 2 + it) * 4) }
            val wn = int(); val walls = if (wn < 0) null else FloatArray(wn).also { w -> var o = 0; while (o < wn) { val z = minOf(chunk.size / 4, wn - o); fill(z * 4); for (j in 0 until z) w[o + j] = box.getFloat(j * 4); o += z } }
            if (keep and (1 shl k) == 0) { past(n); for (c in 0 until s) { past(1); past(m * width(c, cm)) }; continue }
            // the distinct corner behind each corner
            val ref = IntArray(n); var next = 0; var done = 0
            while (done < n) { val z = minOf(chunk.size, n - done); fill(z)
                for (j in 0 until z) { val b = chunk[j].toInt() and 255; val i = done + j; ref[i] = if (b == 0) next++ else ref[i - b] }
                done += z }
            if (next != m) throw java.io.IOException("tile: $next distinct, not $m")
            val a = FloatArray(m * s); val q = IntArray(m)
            for (c in 0 until s) {
                val w = width(c, cm); fill(1); val diff = chunk[0].toInt() == 1
                java.util.Arrays.fill(q, 0)
                for (p in 0 until w) { var o = 0; val sh = 8 * p
                    while (o < m) { val z = minOf(chunk.size, m - o); fill(z); for (j in 0 until z) q[o + j] = q[o + j] or ((chunk[j].toInt() and 255) shl sh); o += z } }
                if (diff) for (i in 1 until m) q[i] += q[i - 1]
                var o = c
                when (w) { 2 -> for (i in 0 until m) { a[o] = q[i].toShort() / 100f; o += s }; 1 -> for (i in 0 until m) { a[o] = q[i].toByte() / 127f; o += s }; else -> for (i in 0 until m) { a[o] = Float.fromBits(q[i]); o += s } }
            }
            out[k] = Mesh(a, ref, SubCells(cells0, count, b6, walls))
        }
        return Tile(marsh, out)
    }
}
