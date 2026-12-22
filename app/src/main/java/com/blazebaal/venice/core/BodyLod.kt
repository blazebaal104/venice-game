// Fewer triangles for a person far away: the same vertices, an index list where those that sit close together (same joint,
// same piece of the picture) are drawn as one. Built once on the loading thread.
package com.blazebaal.venice.core

import java.nio.ByteBuffer
import kotlin.math.floor

object BodyLod {
    /** [verts]: 32 bytes each (position 3f, normal, uv 2f at 16, joints at 24, weights at 28); [cell] metres */
    fun thin(verts: ByteBuffer, n: Int, idx: IntArray, cell: Float): IntArray {
        val seen = HashMap<Long, Int>(n); val to = IntArray(n)
        for (v in 0 until n) {
            val o = v * 32; var best = 0
            for (k in 1..3) if ((verts.get(o + 28 + k).toInt() and 255) > (verts.get(o + 28 + best).toInt() and 255)) best = k
            fun q(x: Float, c: Float, bits: Int) = (floor(x / c).toInt() and ((1 shl bits) - 1)).toLong()
            var key = q(verts.getFloat(o), cell, 9); key = key shl 9 or q(verts.getFloat(o + 4), cell, 9); key = key shl 9 or q(verts.getFloat(o + 8), cell, 9)
            key = key shl 8 or (verts.get(o + 24 + best).toLong() and 255)
            key = key shl 6 or q(verts.getFloat(o + 16), 0.07f, 6); key = key shl 6 or q(verts.getFloat(o + 20), 0.07f, 6)
            // front and back of thin things stay apart
            key = key shl 3 or ((if (verts.get(o + 12) < 0) 1L else 0L) or (if (verts.get(o + 13) < 0) 2L else 0L) or (if (verts.get(o + 14) < 0) 4L else 0L))
            to[v] = seen.getOrPut(key) { v }
        }
        val out = IntArray(idx.size); var m = 0; var i = 0
        while (i + 2 < idx.size) {
            val a = to[idx[i]]; val b = to[idx[i + 1]]; val c = to[idx[i + 2]]
            if (a != b && b != c && a != c) { out[m] = a; out[m + 1] = b; out[m + 2] = c; m += 3 }
            i += 3
        }
        return out.copyOf(m)
    }
}
