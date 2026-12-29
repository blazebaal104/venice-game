// The far-away city: every building of a tile as a plain prism (walls + flat roof) in the facade vertex format, a
// few hundred triangles where the full tile has tens of thousands. Drawn with the low-end facade shader, which paints
// the house colours and the house's own windows on it (a negative style code marks these walls). Built in a few
// milliseconds straight from the map data, so far chunks never need the cache or the pre-baked tiles.
package com.blazebaal.venice.core

import kotlin.math.*

object CityLod {
    private val meshers = object : ThreadLocal<CityMesher>() { override fun initialValue() = CityMesher() }

    fun build(t: TileData): FloatArray {
        val f = FacadeBuilder(1024)
        val mesher = meshers.get()!!
        mesher.rasterOccupancy(t)
        for ((bi, b) in t.buildings.withIndex()) {
            if (b.ringSizes.isEmpty() || b.height < 1f || TownKeeps.kiosk(b, t)) continue
            val n0 = b.ringSizes[0]
            if (Exclusions.zones.isNotEmpty()) {
                var sx = 0f; var sy = 0f
                for (i in 0 until n0) { sx += b.xy[i * 2]; sy += b.xy[i * 2 + 1] }
                if (n0 > 0 && Exclusions.inside(t.ox + sx / n0, t.oy + sy / n0)) continue
            }
            val top = Z.GROUND + b.height
            val seed01 = (b.seed and 0xffff) / 65535f
            // the walls carry the house's real windows (CityMesher.farWalls): the same ones, lit the same, as up close
            mesher.farWalls(f, b, bi, t)
            // industrial flat roof marker (-class.variant), same as the near mesher
            var area2 = 0f; var ccx = 0f; var ccy = 0f
            for (i in 0 until n0) { val j = (i + 1) % n0; area2 += b.xy[i * 2] * b.xy[j * 2 + 1] - b.xy[j * 2] * b.xy[i * 2 + 1]; ccx += b.xy[i * 2]; ccy += b.xy[i * 2 + 1] }
            val ind = WestOverlay.classify(t.ox + ccx / max(n0, 1), t.oy + ccy / max(n0, 1), abs(area2) / 2, b.height)
            if (ind != 0) f.style(-ind - 0.2f, 0f, -1f, 0f) else f.style(3.6f, 3.2f, -1f, 0f)
            val tris = b.roofTris
            for (k in 0 until tris.size / 3) for (q in 0..2) {
                val i = tris[k * 3 + q].toInt()
                val x = b.xy[i * 2]; val y = b.xy[i * 2 + 1]
                f.v(x, y, top, 0f, 0f, 1f, x, y, 0f, seed01, 1f, 0f)
            }
        }
        return faceOut(f.floats())
    }
}
