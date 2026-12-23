package com.blazebaal.venice.core

import java.nio.FloatBuffer

/** A chunk mesh's triangles grouped by 64 m sub-cell (4 x 4 per chunk): cell i is vertices first[i] until
 *  first[i] + count[i], and box[i * 6 ..] its exact bounds (min x, y, z, max x, y, z, chunk-local) - the bounds
 *  of the triangles themselves, so a triangle hanging over the cell edge is still inside them. Lets the renderer
 *  draw only the parts of a chunk that are within the detail fade distance and inside the view. */
class SubCells(val first: IntArray, val count: IntArray, val box: FloatArray, val walls: FloatArray? = null) {
    companion object {
        const val N = 4
        const val SIZE = TILE_SIZE / N.toFloat()

        /** Reorders `src` (non-indexed triangles, `stride` floats a vertex, chunk-local positions first) by
         *  sub-cell of each triangle's centre; returns the new buffer and its cells. Runs on the builder threads. */
        fun split(src0: FloatBuffer?, stride: Int = STRIDE): Pair<FloatBuffer, SubCells>? {
            if (src0 == null) return null
            val src = if (!src0.isReadOnly) src0 else FloatBuffer.wrap(FloatArray(src0.capacity())).also { src0.position(0); it.put(src0); it.position(0); src0.position(0) }
            val walls = if (stride == FSTRIDE) WallCover.extract(src,stride) else null
            val tf = stride * 3
            val tris = src.capacity() / tf
            if (tris == 0) return null
            val cell = ByteArray(tris)
            val count = IntArray(N * N)
            val box = FloatArray(N * N * 6) { if (it % 6 < 3) Float.MAX_VALUE else -Float.MAX_VALUE }
            for (t in 0 until tris) {
                val b = t * tf
                var cx = 0f; var cy = 0f
                for (v in 0 until 3) { cx += src.get(b + v * stride); cy += src.get(b + v * stride + 1) }
                val i = ((cx / 3f / SIZE).toInt().coerceIn(0, N - 1)) + N * ((cy / 3f / SIZE).toInt().coerceIn(0, N - 1))
                cell[t] = i.toByte(); count[i] += 3
                for (v in 0 until 3) for (c in 0 until 3) {
                    val x = src.get(b + v * stride + c)
                    if (x < box[i * 6 + c]) box[i * 6 + c] = x
                    if (x > box[i * 6 + 3 + c]) box[i * 6 + 3 + c] = x
                }
            }
            val first = IntArray(N * N)
            for (i in 1 until N * N) first[i] = first[i - 1] + count[i - 1]
            val at = first.copyOf()
            // reordered in place (following the permutation's cycles): a second buffer the size of the mesh (up to
            // ~19 MB, a non-movable array on Android) could fail to find room in a fragmented heap
            val dest = IntArray(tris)
            for (t in 0 until tris) { val i = cell[t].toInt(); dest[t] = at[i] / 3; at[i] += 3 }
            val done = java.util.BitSet(tris)
            var a = FloatArray(tf); var b = FloatArray(tf)
            for (st in 0 until tris) {
                if (done.get(st)) continue
                if (dest[st] == st) { done.set(st); continue }
                src.position(st * tf); src.get(a)
                var cur = st
                while (true) {
                    val d = dest[cur]
                    src.position(d * tf); src.get(b)
                    src.position(d * tf); src.put(a); done.set(d)
                    if (d == st) break
                    val t2 = a; a = b; b = t2; cur = d
                }
            }
            src.position(0)
            return Pair(src, SubCells(first, count, box, walls))
        }
    }
}
