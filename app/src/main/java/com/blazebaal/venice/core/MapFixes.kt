// Fixes to the map data itself, applied to every tile as it is read (core/WorldMap.tile, so the game, the baker's
// pre-baked tiles and the editor all see them). Each is a rotated rectangle of water to clear: the quay pieces
// (walls) whose middle is in it are dropped and the land mask under it is made water.
package com.blazebaal.venice.core

import kotlin.math.*

object MapFixes {
    /** x, y, rotation (rad), half length, half width */
    val water = listOf(
        // the Arsenale's water gate towards the Bacini: OSM's walkway piles were drawn as a row of quay blocks
        // across the whole channel (a barrier); the gate is now the wall with its arch (render/ArsenaleGate)
        floatArrayOf(997.1f, 509.0f, Math.toRadians(-13.85).toFloat(), 31f, 2.2f),
        // the gate of the Arsenale's east dock basin (the long basin inside the east wall, x 1744..1832,
        // y 453..699): the mask seals it with a ~6 m strip of land at its south end, so the taxi call points
        // on its quays were in water no route could reach -- the only sealed component in the whole mask that
        // contains taxi or vaporetto points (flood-fill audit, 2026-12-17). A boat-width cut along the
        // basin's axis through that strip. (The Marittima basin west of Santa Croce needs no cut: its south
        // mouth, the west mouth past Tronchetto's south tip and the canal east under the Tronchetto bridge
        // are all wide open in the mask and on satellite; routes there failed in the planner's search box,
        // not in the mask -- see RoutePlanner.)
        floatArrayOf(1802f, 450f, Math.toRadians(-81.0).toFloat(), 14f, 6f),
    )

    private fun inside(z: FloatArray, x: Float, y: Float): Boolean {
        val dx = x - z[0]; val dy = y - z[1]; val c = cos(z[2]); val s = sin(z[2])
        return abs(dx * c + dy * s) < z[3] && abs(-dx * s + dy * c) < z[4]
    }

    fun applyTo(t: TileData): TileData {
        val hit = water.filter { z -> val r = z[3] + z[4] + 2f
            z[0] + r > t.ox && z[0] - r < t.ox + TILE_SIZE && z[1] + r > t.oy && z[1] - r < t.oy + TILE_SIZE }
        if (hit.isEmpty()) return t
        val walls = t.walls.filter { w ->
            var sx = 0f; var sy = 0f; val n = w.size / 2; for (i in 0 until n) { sx += w[i * 2]; sy += w[i * 2 + 1] }
            n == 0 || hit.none { inside(it, t.ox + sx / n, t.oy + sy / n) }
        }
        val hard = t.hard?.copyOf()
        if (hard != null) for (j in 0 until MASK_N) for (i in 0 until MASK_N) {
            val x = t.ox + i - 0.5f; val y = t.oy + j - 0.5f
            if (hit.any { inside(it, x, y) }) hard[j * MASK_N + i] = 0
        }
        return TileData(t.tx, t.ty, t.ox, t.oy, hard, t.marsh, t.cls, walls, t.buildings, t.points, t.bridges, t.piers, t.pierPolys).also { it.ids = t.ids }
    }
}
