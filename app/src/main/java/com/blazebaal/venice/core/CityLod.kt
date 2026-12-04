// The far-away city: every building of a tile as a plain prism (walls + flat roof) in the facade vertex format, a
// few hundred triangles where the full tile has tens of thousands. Drawn with the low-end facade shader, which paints
// the house colours and a regular window grid on it (style code -1 marks these walls). Built in a few milliseconds
// straight from the map data, so far chunks never need the full mesher, the cache or the pre-baked tiles.
package com.blazebaal.venice.core

import kotlin.math.*

object CityLod {
    fun build(t: TileData): FloatArray {
        val f = FacadeBuilder(1024)
        for (b in t.buildings) {
            if (b.ringSizes.isEmpty() || b.height < 1f) continue
            val n0 = b.ringSizes[0]
            if (Exclusions.zones.isNotEmpty()) {
                var sx = 0f; var sy = 0f
                for (i in 0 until n0) { sx += b.xy[i * 2]; sy += b.xy[i * 2 + 1] }
                if (n0 > 0 && Exclusions.inside(t.ox + sx / n0, t.oy + sy / n0)) continue
            }
            val top = Z.GROUND + b.height
            val seed01 = (b.seed and 0xffff) / 65535f
            f.style(3.6f, 3.2f, -1f, 0f)
            var start = 0
            for (n in b.ringSizes) {
                var u = 0f
                for (i in 0 until n) {
                    val a = start + i; val j = start + (i + 1) % n
                    val ax = b.xy[a * 2]; val ay = b.xy[a * 2 + 1]; val bx = b.xy[j * 2]; val by = b.xy[j * 2 + 1]
                    val len = hypot(bx - ax, by - ay); if (len < 0.05f) continue
                    val nx = (by - ay) / len; val ny = -(bx - ax) / len
                    val u1 = u + len
                    fun v(x: Float, y: Float, z: Float, uu: Float) = f.v(x, y, z, nx, ny, 0f, uu, z, 0f, seed01, 0f, 3.3f)
                    v(ax, ay, 0f, u); v(bx, by, 0f, u1); v(bx, by, top, u1)
                    v(ax, ay, 0f, u); v(bx, by, top, u1); v(ax, ay, top, u)
                    u = u1
                }
                start += n
            }
            val tris = b.roofTris
            for (k in 0 until tris.size / 3) for (q in 0..2) {
                val i = tris[k * 3 + q].toInt()
                val x = b.xy[i * 2]; val y = b.xy[i * 2 + 1]
                f.v(x, y, top, 0f, 0f, 1f, x, y, 0f, seed01, 1f, 0f)
            }
        }
        return f.floats()
    }
}
