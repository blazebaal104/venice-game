package com.blazebaal.venice.core

/** ETC2 pictures undone by hand, for a driver that won't take a compressed texture array (the emulator's; no phone has
 *  so far): the plain pictures no longer travel in the APK just for that. The ways of writing a block tools/textures uses:
 *  individual, differential, planar; [alpha]: an EAC block before each (RGBA8) */
object EtcDecode {
    private val MOD = intArrayOf(2, 8, -2, -8, 5, 17, -5, -17, 9, 29, -9, -29, 13, 42, -13, -42, 18, 60, -18, -60, 24, 80, -24, -80, 33, 106, -33, -106, 47, 183, -47, -183)
    private val EAC = arrayOf(intArrayOf(-3, -6, -9, -15, 2, 5, 8, 14), intArrayOf(-3, -7, -10, -13, 2, 6, 9, 12), intArrayOf(-2, -5, -8, -13, 1, 4, 7, 12), intArrayOf(-2, -4, -6, -13, 1, 3, 5, 12),
        intArrayOf(-3, -6, -8, -12, 2, 5, 7, 11), intArrayOf(-3, -7, -9, -11, 2, 6, 8, 10), intArrayOf(-4, -7, -8, -11, 3, 6, 7, 10), intArrayOf(-3, -5, -8, -11, 2, 4, 7, 10),
        intArrayOf(-2, -6, -8, -10, 1, 5, 7, 9), intArrayOf(-2, -5, -8, -10, 1, 4, 7, 9), intArrayOf(-2, -4, -8, -10, 1, 3, 7, 9), intArrayOf(-2, -5, -7, -10, 1, 4, 6, 9),
        intArrayOf(-3, -4, -7, -10, 2, 3, 6, 9), intArrayOf(-1, -2, -3, -10, 0, 1, 2, 9), intArrayOf(-4, -6, -8, -9, 3, 5, 7, 8), intArrayOf(-3, -5, -7, -9, 2, 4, 6, 8))
    private fun byte(v: Int) = (if (v < 0) 0 else if (v > 255) 255 else v).toByte()

    /** [blocks]: one level of w x h pixels, row by row of blocks -> RGBA, 4 bytes a pixel */
    fun rgba(blocks: java.nio.ByteBuffer, w: Int, h: Int, alpha: Boolean): ByteArray {
        val b = blocks.duplicate().order(java.nio.ByteOrder.BIG_ENDIAN); b.position(0); val out = ByteArray(w * h * 4); val c = IntArray(9)
        for (by in 0 until (h + 3) / 4) for (bx in 0 until (w + 3) / 4) {
            val a = if (alpha) b.getLong() else 0L; val v = b.getLong()
            fun bits(s: Int, n: Int) = (v ushr s).toInt() and ((1 shl n) - 1)
            val diff = bits(33, 1) == 1; val flip = bits(32, 1) == 1; var planar = false
            if (diff) for (k in 0..2) { val q = bits(59 - 8 * k, 5); var d = bits(56 - 8 * k, 3); if (d >= 4) d -= 8; val r = q + d; if (r !in 0..31) planar = true; c[k] = (q shl 3) or (q shr 2); c[3 + k] = (r shl 3) or (r shr 2) }
            else for (k in 0..2) { c[k] = bits(60 - 8 * k, 4) * 17; c[3 + k] = bits(56 - 8 * k, 4) * 17 }
            if (planar) {
                fun six(q: Int) = (q shl 2) or (q shr 4)
                fun sev(q: Int) = (q shl 1) or (q shr 6)
                c[0] = six(bits(57, 6)); c[1] = sev((bits(56, 1) shl 6) or bits(49, 6)); c[2] = six((bits(48, 1) shl 5) or (bits(43, 2) shl 3) or bits(39, 3))
                c[3] = six((bits(34, 5) shl 1) or bits(32, 1)); c[4] = sev(bits(25, 7)); c[5] = six(bits(19, 6)); c[6] = six(bits(13, 6)); c[7] = sev(bits(6, 7)); c[8] = six(bits(0, 6))
            }
            val t0 = bits(37, 3) * 4; val t1 = bits(34, 3) * 4; val base = (a ushr 56).toInt() and 255; val mul = (a ushr 52).toInt() and 15; val tab = EAC[(a ushr 48).toInt() and 15]
            for (x in 0..3) for (y in 0..3) {
                val px = bx * 4 + x; val py = by * 4 + y; if (px >= w || py >= h) continue
                val i = x * 4 + y; val o = (py * w + px) * 4
                if (planar) for (k in 0..2) out[o + k] = byte((x * (c[3 + k] - c[k]) + y * (c[6 + k] - c[k]) + 4 * c[k] + 2) shr 2)
                else { val second = if (flip) y >= 2 else x >= 2; val m = MOD[(if (second) t1 else t0) + ((bits(16 + i, 1) shl 1) or bits(i, 1))]; val at = if (second) 3 else 0; for (k in 0..2) out[o + k] = byte(c[at + k] + m) }
                out[o + 3] = if (alpha) byte(base + mul * tab[((a ushr (45 - 3 * i)).toInt() and 7)]) else -1
            }
        }
        return out
    }
}
