package com.blazebaal.venice.core

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * The people (.chr) as they travel inside the APK, less than half of what the sources take. The same file, piece for
 * piece as long, only written so that deflate can work on it: positions, texture coordinates and the idle movement in
 * fractions of 1/32768 (three hundredths of a millimetre; they carried noise far below that) as the difference from the vertex, or the
 * two frames, before, alike bytes next to each other. The build does it (baker, packAssets), [open] reads both kinds.
 */
object ChrPack {
    private val MAGIC = "CHP1".toByteArray()
    private const val ONE = 32768.0

    /** the plain bytes of a .chr, however it was packed */
    fun open(input: InputStream): ByteArray = input.use {
        val p = PushbackInputStream(it, 4); val m = ByteArray(4); var n = 0
        while (n < 4) { val k = p.read(m, n, 4 - n); if (k < 0) break; n += k }
        val packed = n == 4 && m.contentEquals(MAGIC); if (!packed && n > 0) p.unread(m, 0, n)
        val z = Inflater(); val b = try { InflaterInputStream(p, z, 1 shl 16).readBytes() } finally { z.end() }
        if (packed) walk(b, false); b
    }
    fun pack(plain: ByteArray): ByteArray {
        val b = plain.copyOf(); walk(b, true); val o = ByteArrayOutputStream(); o.write(MAGIC); val d = Deflater(9)
        DeflaterOutputStream(o, d, 1 shl 16).use { it.write(b) }; d.end(); return o.toByteArray()
    }

    /** through the file (render/Characters reads the same way), every long run of numbers turned over where it lies */
    private fun walk(b: ByteArray, pack: Boolean) {
        var o = 0
        fun u8() = b[o++].toInt() and 255
        fun u16(): Int { val v = u8(); return v or (u8() shl 8) }
        fun i32(): Int { val v = u16(); return v or (u16() shl 16) }
        fun text() { val n = u16(); o += n }
        require(b[0] == 'C'.code.toByte() && b[1] == 'H'.code.toByte() && b[2] == 'R'.code.toByte()) { "not a character file" }
        o = 4; val version = u16(); o += 24
        val joints = u16(); repeat(joints) { text(); o += 2 + 64 }
        val parts = u16(); val verts = IntArray(parts)
        for (p in 0 until parts) {
            o++; val flags = u8(); repeat(3) { text() }; o += 4 * (if (version >= 2) 8 else 4)
            val nv = i32(); val ni = i32(); verts[p] = nv
            vertices(b, o, nv, pack); o += nv * 32
            val w = if (flags and 1 != 0) 4 else 2; numbers(b, o, ni, w, pack); o += ni * w
        }
        repeat(u16()) { text(); o += 4; val frames = u16(); clip(b, o, frames, joints * 12, pack); o += frames * joints * 48 }
        repeat(u16()) { text(); val n = verts[u8()]; strided(b, o, n, 3, 2, pack); o += n * 6; strided(b, o, n, 3, 1, pack); o += n * 3 }
        require(o == b.size) { "a character of $o bytes, not ${b.size}" }
    }

    private fun get(b: ByteArray, o: Int, w: Int): Int { var v = 0; for (k in w - 1 downTo 0) v = (v shl 8) or (b[o + k].toInt() and 255); return when (w) { 1 -> v.toByte().toInt(); 2 -> v.toShort().toInt(); else -> v } }
    private fun put(b: ByteArray, o: Int, w: Int, v: Int) { for (k in 0 until w) b[o + k] = (v ushr (8 * k)).toByte() }
    private fun short(v: Int, w: Int) = when (w) { 1 -> v.toByte().toInt(); 2 -> v.toShort().toInt(); else -> v }
    private fun fold(v: Int) = (v shl 1) xor (v shr 31)
    private fun unfold(v: Int, w: Int): Int { val u = if (w == 4) v else v and ((1 shl (8 * w)) - 1); return (u ushr 1) xor -(u and 1) }

    /** a column of [n] numbers of [w] bytes: its differences, byte by byte, at [to] of [out] */
    private inline fun column(out: ByteArray, to: Int, n: Int, w: Int, v: (Int) -> Int) { var last = 0; for (i in 0 until n) { val x = v(i); val f = fold(short(x - last, w)); last = x; for (p in 0 until w) out[to + p * n + i] = (f ushr (8 * p)).toByte() } }
    private inline fun back(b: ByteArray, at: Int, n: Int, w: Int, set: (Int, Int) -> Unit) { var last = 0; for (i in 0 until n) { var f = 0; for (p in w - 1 downTo 0) f = (f shl 8) or (b[at + p * n + i].toInt() and 255); last = short(last + unfold(f, w), w); set(i, last) } }

    private fun numbers(b: ByteArray, o: Int, n: Int, w: Int, pack: Boolean) = strided(b, o, n, 1, w, pack)
    /** [n] rows of [cols] whole numbers */
    private fun strided(b: ByteArray, o: Int, n: Int, cols: Int, w: Int, pack: Boolean) {
        val t = ByteArray(n * cols * w)
        for (c in 0 until cols) if (pack) column(t, c * n * w, n, w) { get(b, o + (it * cols + c) * w, w) } else back(b, o + c * n * w, n, w) { i, v -> put(t, (i * cols + c) * w, w, v) }
        t.copyInto(b, o)
    }
    private fun float(b: ByteArray, o: Int) = Float.fromBits(get(b, o, 4))
    private fun coded(v: Float): Int { require(kotlin.math.abs(v) < 60000f) { "a number too large: $v" }; return Math.rint(v * ONE).toInt() }
    private fun value(q: Int) = (q / ONE).toFloat().toRawBits()
    /** position (3 floats), normal (4 bytes), texture (2 floats), joints and weights (8 bytes) */
    private fun vertices(b: ByteArray, o: Int, n: Int, pack: Boolean) {
        val t = ByteArray(n * 32); var at = 0
        for (c in intArrayOf(0, 4, 8, 16, 20)) { if (pack) column(t, at, n, 4) { coded(float(b, o + it * 32 + c)) } else back(b, o + at, n, 4) { i, v -> put(t, i * 32 + c, 4, value(v)) }; at += n * 4 }
        for (c in intArrayOf(12, 13, 14, 15, 24, 25, 26, 27, 28, 29, 30, 31)) { if (pack) column(t, at, n, 1) { b[o + it * 32 + c].toInt() } else back(b, o + at, n, 1) { i, v -> t[i * 32 + c] = v.toByte() }; at += n }
        t.copyInto(b, o)
    }
    /** [frames] of [k] numbers, each as what it does beside going on as it was */
    private fun clip(b: ByteArray, o: Int, frames: Int, k: Int, pack: Boolean) {
        val n = frames * k; val t = ByteArray(n * 4)
        for (c in 0 until k) { var a = 0; var step = 0
            for (f in 0 until frames) { val i = c * frames + f; val at = o + (f * k + c) * 4
                if (pack) { val q = coded(float(b, at)); val d = q - a; val v = fold(d - step); step = d; a = q; for (p in 0 until 4) t[p * n + i] = (v ushr (8 * p)).toByte() }
                else { var v = 0; for (p in 3 downTo 0) v = (v shl 8) or (b[o + p * n + i].toInt() and 255); step += unfold(v, 4); a += step; put(t, (f * k + c) * 4, 4, value(a)) } } }
        t.copyInto(b, o)
    }
}
