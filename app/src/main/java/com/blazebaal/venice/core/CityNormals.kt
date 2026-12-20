package com.blazebaal.venice.core

import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/** Compact worker-owned vertices after the spatial split, never the disk cache.
 * Keep positions, UVs and material IDs exact. Positive top byte avoids NaN payloads.
 * Return the original layout for unexpected data or read-only buffers. */
object CityNormals {
    private fun snorm(v: Float) = (v * 127f).roundToInt() and 255
    fun compact(buf: FloatBuffer?, stride: Int): FloatBuffer? {
        if (buf == null || buf.isReadOnly || ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN ||
            buf.capacity() % stride != 0 || buf.limit() != buf.capacity()) return buf
        var i = 0
        while (i < buf.capacity()) {
            for (j in 3..5) if (buf[i+j] !in -1f..1f) return buf
            i += stride
        }
        var dst = 0
        i = 0
        while (i < buf.capacity()) {
            for (j in 0..2) buf.put(dst++,buf[i+j])
            val bits = snorm(buf[i+3]) or (snorm(buf[i+4]) shl 8) or (snorm(buf[i+5]) shl 16)
            buf.put(dst++,Float.fromBits(bits))
            for (j in 6 until stride) buf.put(dst++,buf[i+j])
            i += stride
        }
        buf.position(0)
        buf.limit(dst)
        return buf.slice()
    }
}
