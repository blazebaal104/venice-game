// The bytes of render/NoiseTex: periodic value noise and fbms, baked on the CPU (pure Kotlin: the tests check it).
package com.blazebaal.venice.core

object NoiseBake {
    /** RGBA bytes, row-major, size x size: r fbm 4 octaves, g value noise, b fbm 5, a fbm 3; repeating every [period] units */
    fun bake(size: Int, period: Int): ByteArray {
        val out = ByteArray(size * size * 4)
        val texPerUnit = size / period
        // one random lattice per octave and per channel family (r/g share theirs: noise() is fbm's first octave, as
        // before; the sky's two fbms get their own, as their offsets made them independent before)
        fun lattice(seed: Int, n: Int) = FloatArray(n * n).also { a -> var s = seed.toLong() * 0x9E3779B97F4A7C15uL.toLong() + 1
            for (i in a.indices) { s = s xor (s shl 13); s = s xor (s ushr 7); s = s xor (s shl 17); a[i] = ((s ushr 40) and 0xFFFFFF).toFloat() / 16777216f } }
        val fam = Array(3) { f -> Array(5) { k -> lattice(1000 * f + k + 1, period shl k) } }
        fun vn(l: FloatArray, n: Int, x: Float, y: Float): Float {
            val xf = kotlin.math.floor(x); val yf = kotlin.math.floor(y)
            var fx = x - xf; var fy = y - yf
            fx = fx * fx * (3f - 2f * fx); fy = fy * fy * (3f - 2f * fy)
            val i0 = Math.floorMod(xf.toInt(), n); val j0 = Math.floorMod(yf.toInt(), n)
            val i1 = (i0 + 1) % n; val j1 = (j0 + 1) % n
            val a = l[j0 * n + i0]; val b = l[j0 * n + i1]; val c = l[j1 * n + i0]; val d = l[j1 * n + i1]
            val ab = a + (b - a) * fx; val cd = c + (d - c) * fx
            return ab + (cd - ab) * fy
        }
        fun fbm(f: Int, octaves: Int, x: Float, y: Float): Float {
            var s = 0f; var amp = 0.5f
            for (k in 0 until octaves) { val n = period shl k; s += amp * vn(fam[f][k], n, x * (1 shl k), y * (1 shl k)); amp *= 0.5f }
            return s
        }
        fun b(v: Float) = (v * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
        val rows = java.util.concurrent.atomic.AtomicInteger()
        val workers = List(2) {
            Thread {
                while (true) {
                    val yy = rows.getAndIncrement(); if (yy >= size) break
                    val y = (yy + 0.5f) / texPerUnit
                    for (xx in 0 until size) {
                        val x = (xx + 0.5f) / texPerUnit
                        val o = (yy * size + xx) * 4
                        out[o] = b(fbm(0, 4, x, y)); out[o + 1] = b(vn(fam[0][0], period, x, y))
                        out[o + 2] = b(fbm(1, 5, x, y)); out[o + 3] = b(fbm(2, 3, x, y))
                    }
                }
            }.apply { start() }
        }
        workers.forEach { it.join() }
        return out
    }
}
