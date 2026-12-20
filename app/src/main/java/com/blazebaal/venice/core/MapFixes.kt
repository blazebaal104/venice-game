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

    /** the boat workshops (core/Workshop): the whole box of each building, from just in front of its door to its back
     *  wall, is cleared to open water - land, quay walls, piers, props, buildings - so nothing of the city pokes through
     *  the hall and the boat drives in on water */
    val workshops: List<FloatArray> by lazy {
        Workshop.SITES.map { st ->
            val d0 = -2.5f; val d1 = st.depth + 0.5f; val dc = (d0 + d1) / 2f
            floatArrayOf(st.wx(dc, 0f), st.wy(dc, 0f), st.rot, (d1 - d0) / 2f, st.halfWide + 0.6f)
        } + listOf(
            // the dealer's showroom out on the lagoon (core/Dealer.ABS_X/Y): no briccola or pole standing in its hall
            floatArrayOf(Dealer.absX(3f, 0f), Dealer.absY(3f, 0f), Dealer.ABS_ROT, 41f, 21f))
    }

    private fun inside(z: FloatArray, x: Float, y: Float): Boolean {
        val dx = x - z[0]; val dy = y - z[1]; val c = cos(z[2]); val s = sin(z[2])
        return abs(dx * c + dy * s) < z[3] && abs(-dx * s + dy * c) < z[4]
    }

    fun applyTo(t: TileData): TileData {
        val hit = (water + workshops).filter { z -> val r = z[3] + z[4] + 2f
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
        // inside a workshop box nothing but water stays: piers, pontoons, props and buildings whose middle is in it go
        val box = workshops.filter { it in hit }
        if (box.isEmpty()) return TileData(t.tx, t.ty, t.ox, t.oy, hard, t.marsh, t.cls, walls, t.buildings, t.points, t.bridges, t.piers, t.pierPolys).also { it.ids = t.ids }
        fun mid(xy: FloatArray): Boolean { var sx = 0f; var sy = 0f; val n = xy.size / 2; if (n == 0) return false
            for (i in 0 until n) { sx += xy[i * 2]; sy += xy[i * 2 + 1] }; return box.any { inside(it, t.ox + sx / n, t.oy + sy / n) } }
        // the ids are per index (buildings, points, bridges, piers, pontoons): filtered alongside their lists
        val keepPts = t.points.indices.filter { i -> val p = t.points[i]; box.none { inside(it, t.ox + p.x, t.oy + p.y) } }
        val keepPi = t.piers.indices.filter { !mid(t.piers[it].xy) }
        val keepPo = t.pierPolys.indices.filter { !mid(t.pierPolys[it].xy) }
        // the quay walls: a long one whose middle is outside still crosses the hall - cut out the stretches inside
        val cut = ArrayList<FloatArray>()
        for (w in walls) {
            val n = w.size / 2; var run = ArrayList<Float>()
            fun flush() { if (run.size >= 4) cut.add(run.toFloatArray()); run = ArrayList() }
            for (i in 0 until n - 1) {
                val mx = t.ox + (w[i * 2] + w[i * 2 + 2]) / 2; val my = t.oy + (w[i * 2 + 1] + w[i * 2 + 3]) / 2
                val ax = t.ox + w[i * 2]; val ay = t.oy + w[i * 2 + 1]; val bx = t.ox + w[i * 2 + 2]; val by = t.oy + w[i * 2 + 3]
                if (box.any { inside(it, mx, my) || inside(it, ax, ay) || inside(it, bx, by) }) { flush(); continue }
                if (run.isEmpty()) { run.add(w[i * 2]); run.add(w[i * 2 + 1]) }
                run.add(w[i * 2 + 2]); run.add(w[i * 2 + 3])
            }
            flush()
        }
        val ids = arrayOf(t.buildings.indices.map { t.idOf(0, it) }, keepPts.map { t.idOf(1, it) }, t.bridges.indices.map { t.idOf(2, it) },
            keepPi.map { t.idOf(3, it) }, keepPo.map { t.idOf(4, it) })
        return TileData(t.tx, t.ty, t.ox, t.oy, hard, t.marsh, t.cls, cut, t.buildings, keepPts.map { t.points[it] }, t.bridges,
            keepPi.map { t.piers[it] }, keepPo.map { t.pierPolys[it] }).also { it.ids = ids }
    }
}
