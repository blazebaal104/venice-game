// The game's sound files, packed without losing a single sample (tools/audio/pack.py writes them): every stretch of 1024 samples is
// foretold from the ones before it (the best of four simple ways) and only what was guessed wrong is kept, in as few bits as it takes.
// A recording of water or of an engine comes out at 55-65 % of its size, bit for bit the same. 'SFX1' files, plain, are read too.
package com.blazebaal.venice.core

object SoundPack {
    class Sound(val name: String, val sr: Int, val pcm: ShortArray, val marks: IntArray)

    fun read(b: ByteArray, want: (String) -> Boolean = { true }): List<Sound> {
        val out = ArrayList<Sound>(); if (b.size < 6 || b[0] != 'S'.code.toByte() || b[1] != 'F'.code.toByte() || b[2] != 'X'.code.toByte()) return out
        val packed = b[3] == '2'.code.toByte(); if (!packed && b[3] != '1'.code.toByte()) return out
        var o = 6; val n = (b[4].toInt() and 255) or ((b[5].toInt() and 255) shl 8)
        fun int(): Int { val v = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or ((b[o + 2].toInt() and 255) shl 16) or (b[o + 3].toInt() shl 24); o += 4; return v }
        repeat(n) {
            val l = b[o].toInt() and 255; val name = String(b, o + 1, l, Charsets.US_ASCII); o += 1 + l
            val sr = int(); val frames = int(); val marks = IntArray(int()); for (i in marks.indices) marks[i] = int()
            val size = if (packed) int() else frames * 2
            if (want(name)) { val pcm = ShortArray(frames); if (packed) unpack(b, o, pcm) else for (i in 0 until frames) pcm[i] = ((b[o + i * 2].toInt() and 255) or (b[o + i * 2 + 1].toInt() shl 8)).toShort(); out.add(Sound(name, sr, pcm, marks)) }
            o += size
        }
        return out
    }
    const val BLOCK = 1024
    /** bits from the top; each block: 2 bits how it is foretold (0..3 samples back), 4 bits how many low bits each miss has (15: as they are, 16 bits), then the misses */
    private fun unpack(b: ByteArray, from: Int, pcm: ShortArray) {
        var o = from; var acc = 0L; var have = 0
        fun fill() { while (have <= 48) { acc = (acc shl 8) or (if (o < b.size) (b[o].toLong() and 255) else 0L); o++; have += 8 } }
        fun bits(n: Int): Int { if (have < n) fill(); have -= n; return ((acc ushr have) and ((1L shl n) - 1)).toInt() }
        var a = 0; var c = 0; var d = 0; var i = 0
        while (i < pcm.size) {
            val how = bits(2); val k = bits(4); val end = minOf(pcm.size, i + BLOCK)
            while (i < end) {
                val miss = if (k == 15) bits(16).toShort().toInt() else {
                    if (have < 40) fill()
                    var q = 0; while ((acc ushr (have - 1)) and 1L == 0L) { have--; q++; if (have == 0) fill() }
                    have--; val u = if (q == 24) bits(17) else (q shl k) or (if (k > 0) bits(k) else 0); (u ushr 1) xor -(u and 1)
                }
                val v = miss + when (how) { 0 -> 0; 1 -> a; 2 -> 2 * a - c; else -> 3 * a - 3 * c + d }
                pcm[i++] = v.toShort(); d = c; c = a; a = v
            }
        }
    }
}
