package com.blazebaal.venice.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * A meshed chunk of the city as the APK carries it ("GTC5", deflated; the baker writes it, TileStreamer reads it).
 * Positions in centimetres (when they fit), normals in 1/127, places on a picture in 1/4096 and the tints of props and plants
 * in 1/2048 (they used to carry seven digits each, half of a chunk's size); a wall's own numbers and the materials stay exact. A corner that repeats one of the
 * last [LOOK] is only a step back (a wall's six corners are four); the distinct ones go component by component, each
 * number split into its bytes, as the difference from the one before where that packs better. The triangles are already sorted into their sub-cells and the corners merged, both of
 * which the phone used to do for every chunk it came near, on a copy of the mesh written out in full.
 */
object TilePack {
    const val MAGIC = 0x47544335
    const val LOOK = 255

    private const val CM = 2; private const val NORMAL = 1; private const val EXACT = 4; private const val PICTURE = 12; private const val TINT = 11
    /** how component [c] of a corner of [s] numbers is kept ([PICTURE], [TINT]: in 1 / 2^that). [fine] false: a number too large for a fraction, all exact */
    private fun kind(c: Int, s: Int, cm: Boolean, fine: Boolean) = if (c < 3 && cm) CM else if (c in 3..5) NORMAL else if (!fine) EXACT else if (c == 6 || c == 7) PICTURE else if (s == 12 && c > 8) TINT else EXACT
    /** in how many bytes */
    private fun bytes(w: Int) = if (w == CM) 2 else if (w == NORMAL) 1 else 4
    private fun coded(v: Float, w: Int): Int = when (w) {
        CM -> kotlin.math.round(v * 100f).toInt()          // (ties to even, as the format before)
        NORMAL -> kotlin.math.round(v.coerceIn(-1f, 1f) * 127f).toInt()
        EXACT -> v.toRawBits()
        else -> Math.rint(v.toDouble() * (1 shl w)).toInt() }
    private fun value(q: Int, w: Int): Float = when (w) { CM -> q.toShort() / 100f; NORMAL -> q.toByte() / 127f; EXACT -> Float.fromBits(q); else -> (q * (1.0 / (1 shl w))).toFloat() }
    private fun fine(a: FloatArray, s: Int): Boolean { var i = 0; while (i < a.size) { for (c in 6 until s) if (c != 8 && (s == 12 || c < 8) && !(kotlin.math.abs(a[i + c]) < 100000f)) return false; i += s }; return true }
    /** small numbers of either sign as small numbers */
    private fun fold(v: Int) = (v shl 1) xor (v shr 31)
    /** a difference in as many bytes as the number itself: round the corner is as good */
    private fun short(v: Int, w: Int) = when (w) { 1 -> v.toByte().toInt(); 2 -> v.toShort().toInt(); else -> v }
    private fun unfold(v: Int) = (v ushr 1) xor -(v and 1)

    fun fitsCm(a: FloatArray, stride: Int): Boolean { var i = 0; while (i < a.size) { for (c in 0 until 3) if (kotlin.math.abs(a[i + c]) > 327f) return false; i += stride }; return true }

    /** the numbers as they will come back, in the mesher's order: sorting, boxes and walls are worked out on these */
    fun settle(a: FloatArray, stride: Int): FloatArray { val cm = fitsCm(a, stride); val fine = fine(a, stride); val w = IntArray(stride) { kind(it, stride, cm, fine) }; return FloatArray(a.size) { val k = w[it % stride]; value(coded(a[it], k), k) } }

    /** [arrays]: settled and sorted; [cells]: what sorting them gave */
    fun write(marsh: Boolean, arrays: List<FloatArray>, strides: IntArray, cells: List<SubCells?>): ByteArray {
        val out = ByteArrayOutputStream(); val def = Deflater(9)
        DataOutputStream(DeflaterOutputStream(out, def, 1 shl 16).buffered(1 shl 16)).use { d ->
            d.writeInt(MAGIC); d.writeInt(if (marsh) 1 else 0)
            val trial = Deflater(4); val sink = ByteArray(1 shl 16)
            fun size(b: ByteArray): Int { trial.reset(); trial.setInput(b); trial.finish(); var n = 0; while (!trial.finished()) n += trial.deflate(sink); return n }
            for ((k, a) in arrays.withIndex()) {
                val s = strides[k]; val n = a.size / s; val cm = fitsCm(a, s); val fine = fine(a, s); val kinds = IntArray(s) { kind(it, s, cm, fine) }
                val q = IntArray(n * s) { i -> coded(a[i], kinds[i % s]) }
                val back = ByteArray(n); val fresh = IntArray(n); var m = 0
                val last = HashMap<Int, Int>()          // hash of a corner -> the last one that had it
                for (i in 0 until n) {
                    var h = 17; for (c in 0 until s) h = h * 31 + q[i * s + c]
                    val j = last.put(h, i)
                    if (j != null && i - j <= LOOK && (0 until s).all { q[j * s + it] == q[i * s + it] }) back[i] = (i - j).toByte()
                    else fresh[m++] = i
                }
                d.writeInt(n); d.writeInt(m); d.writeInt(s or (if (cm) 0x100 else 0) or (if (fine) 0x200 else 0))
                if (n > 0) { val e = cells[k]!!; for (v in e.first) d.writeInt(v); for (v in e.count) d.writeInt(v); for (v in e.box) d.writeFloat(v)
                    d.writeInt(e.walls?.size ?: -1); e.walls?.let { w -> for (v in w) d.writeFloat(v) } }
                d.write(back)
                for (c in 0 until s) {
                    val w = bytes(kinds[c])
                    // as they are (0), what changes from the corner before (1), what changes of the difference from the component before (2: a tint's green follows its red)
                    fun planes(how: Int) = ByteArray(m * w).also { b -> for (i in 0 until m) {
                        fun at(j: Int) = q[fresh[j] * s + c] - (if (how == 2) q[fresh[j] * s + c - 1] else 0)
                        val v = if (how == 0) at(i) else fold(short(at(i) - (if (i > 0) at(i - 1) else 0), w))
                        for (p in 0 until w) b[p * m + i] = (v ushr (8 * p)).toByte() } }
                    val ways = (if (c > 0 && kinds[c] == TINT && kinds[c - 1] == TINT) 0..2 else 0..1).map { planes(it) }
                    val best = ways.indices.minByOrNull { size(ways[it]) }!!; d.write(best); d.write(ways[best])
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

    /** [inp]: already inflating. [keep]: which meshes to keep (bit 0 the first...); the others are read past. Null: not a GTC5 */
    fun read(inp: InputStream, keep: Int = 15): Tile? {
        val chunk = ByteArray(1 shl 16); val box = java.nio.ByteBuffer.wrap(chunk)
        fun fill(n: Int) { var o = 0; while (o < n) { val k = inp.read(chunk, o, n - o); if (k < 0) throw EOFException(); o += k } }
        fun int(): Int { fill(4); return box.getInt(0) }
        fun past(n: Int) { var left = n; while (left > 0) { val k = minOf(chunk.size, left); fill(k); left -= k } }
        if (int() != MAGIC) return null
        val marsh = int() == 1; val out = arrayOfNulls<Mesh>(4); val cn = SubCells.N * SubCells.N
        for (k in 0 until 4) {
            val n = int(); val m = int(); val f = int(); val s = f and 255; val cm = f and 0x100 != 0; val fine = f and 0x200 != 0
            if (n < 0 || m < 0 || m > n) throw java.io.IOException("tile: $m of $n")
            if (n == 0) { for (c in 0 until s) past(1); continue }
            fill(cn * 32); val cells0 = IntArray(cn) { box.getInt(it * 4) }; val count = IntArray(cn) { box.getInt((cn + it) * 4) }; val b6 = FloatArray(cn * 6) { box.getFloat((cn * 2 + it) * 4) }
            val wn = int(); val walls = if (wn < 0) null else FloatArray(wn).also { w -> var o = 0; while (o < wn) { val z = minOf(chunk.size / 4, wn - o); fill(z * 4); for (j in 0 until z) w[o + j] = box.getFloat(j * 4); o += z } }
            if (keep and (1 shl k) == 0) { past(n); for (c in 0 until s) { past(1); past(m * bytes(kind(c, s, cm, fine))) }; continue }
            // the distinct corner behind each corner
            val ref = IntArray(n); var next = 0; var done = 0
            while (done < n) { val z = minOf(chunk.size, n - done); fill(z)
                for (j in 0 until z) { val b = chunk[j].toInt() and 255; val i = done + j; ref[i] = if (b == 0) next++ else ref[i - b] }
                done += z }
            if (next != m) throw java.io.IOException("tile: $next distinct, not $m")
            val a = FloatArray(m * s); var q = IntArray(m); var before = IntArray(m)
            for (c in 0 until s) {
                val kind = kind(c, s, cm, fine); val w = bytes(kind); fill(1); val how = chunk[0].toInt()
                java.util.Arrays.fill(q, 0)
                for (p in 0 until w) { var o = 0; val sh = 8 * p
                    while (o < m) { val z = minOf(chunk.size, m - o); fill(z); for (j in 0 until z) q[o + j] = q[o + j] or ((chunk[j].toInt() and 255) shl sh); o += z } }
                if (how > 0) {
                    var at = 0; for (i in 0 until m) { at += unfold(q[i]); q[i] = at }
                    if (how == 2) for (i in 0 until m) q[i] += before[i]
                }
                var o = c
                when (kind) { CM -> for (i in 0 until m) { a[o] = q[i].toShort() / 100f; o += s }; NORMAL -> for (i in 0 until m) { a[o] = q[i].toByte() / 127f; o += s }; EXACT -> for (i in 0 until m) { a[o] = Float.fromBits(q[i]); o += s }
                    else -> { val by = 1.0 / (1 shl kind); for (i in 0 until m) { a[o] = (q[i] * by).toFloat(); o += s } } }
                val t = before; before = q; q = t
            }
            out[k] = Mesh(a, ref, SubCells(cells0, count, b6, walls))
        }
        return Tile(marsh, out)
    }
}
