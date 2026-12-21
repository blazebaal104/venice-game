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
            // from well out in front of the door (the quay strip that ran across it is gone: the boat goes from open
            // water straight under the shutter) to the back wall
            val d0 = -7.5f; val d1 = st.depth + 0.5f; val dc = (d0 + d1) / 2f
            floatArrayOf(st.wx(dc, 0f), st.wy(dc, 0f), st.rot, (d1 - d0) / 2f, st.halfWide + 0.6f)
        } + listOf(
            // the dealer's showroom out on the lagoon (core/Dealer.ABS_X/Y): no briccola or pole standing in its hall
            floatArrayOf(Dealer.absX(3f, 0f), Dealer.absY(3f, 0f), Dealer.ABS_ROT, 41f, 21f))
    }

    private fun inside(z: FloatArray, x: Float, y: Float): Boolean {
        val dx = x - z[0]; val dy = y - z[1]; val c = cos(z[2]); val s = sin(z[2])
        return abs(dx * c + dy * s) < z[3] && abs(-dx * s + dy * c) < z[4]
    }

    /** the part of the segment a -> b inside the box [z] as [t0, t1] (0..1 along it, the box widened by 0.3 m), or null */
    private fun segIn(z: FloatArray, ax: Float, ay: Float, bx: Float, by: Float): FloatArray? {
        val c = cos(z[2]); val s = sin(z[2])
        val u0 = (ax - z[0]) * c + (ay - z[1]) * s; val v0 = -(ax - z[0]) * s + (ay - z[1]) * c
        val u1 = (bx - z[0]) * c + (by - z[1]) * s; val v1 = -(bx - z[0]) * s + (by - z[1]) * c
        var t0 = 0f; var t1 = 1f
        fun clip(p0: Float, p1: Float, h: Float): Boolean {
            val d = p1 - p0
            if (abs(d) < 1e-6f) return abs(p0) < h
            var a = (-h - p0) / d; var b = (h - p0) / d
            if (a > b) { val x = a; a = b; b = x }
            t0 = max(t0, a); t1 = min(t1, b); return t0 < t1
        }
        if (!clip(u0, u1, z[3] + 0.3f) || !clip(v0, v1, z[4] + 0.3f)) return null
        return floatArrayOf(t0, t1)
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
        // the quay walls: a long one whose middle is outside still crosses the hall - cut out the stretches inside. Each
        // segment is clipped against the boxes exactly (a straight quay of 100 m with both ends far away ran right across
        // the door: the strip of fondamenta in front of the shutter)
        val cut = ArrayList<FloatArray>()
        for (w in walls) {
            val n = w.size / 2; var run = ArrayList<Float>()
            fun flush() { if (run.size >= 4) cut.add(run.toFloatArray()); run = ArrayList() }
            for (i in 0 until n - 1) {
                val ax = w[i * 2]; val ay = w[i * 2 + 1]; val bx = w[i * 2 + 2]; val by = w[i * 2 + 3]
                val ins = ArrayList<FloatArray>()
                for (z in box) segIn(z, t.ox + ax, t.oy + ay, t.ox + bx, t.oy + by)?.let { ins.add(it) }
                if (ins.isEmpty()) {
                    if (run.isEmpty()) { run.add(ax); run.add(ay) }
                    run.add(bx); run.add(by); continue
                }
                ins.sortBy { it[0] }
                var u = 0f
                for (iv in ins) {
                    if (iv[0] > u + 1e-4f) {
                        if (run.isEmpty()) { run.add(ax + (bx - ax) * u); run.add(ay + (by - ay) * u) }
                        run.add(ax + (bx - ax) * iv[0]); run.add(ay + (by - ay) * iv[0])
                    }
                    flush(); u = max(u, iv[1])
                }
                if (u < 1f - 1e-4f) { run.add(ax + (bx - ax) * u); run.add(ay + (by - ay) * u); run.add(bx); run.add(by) }
            }
            flush()
        }
        // the houses: every one that reaches into the box (2 m of margin), not just those whose middle is in it - a house
        // half in the hall put its wall through the workshop
        fun overlaps(b: BuildingData): Boolean {
            val n = b.ringSizes[0]
            for (z in box) {
                val zz = floatArrayOf(z[0], z[1], z[2], z[3] + 2f, z[4] + 2f)
                for (i in 0 until n) if (inside(zz, t.ox + b.xy[i * 2], t.oy + b.xy[i * 2 + 1])) return true
                // the box's middle and corners inside the house
                val c = cos(z[2]); val sn = sin(z[2])
                for ((u, v) in listOf(0f to 0f, 1f to 1f, 1f to -1f, -1f to 1f, -1f to -1f)) {
                    val px = z[0] + u * z[3] * c - v * z[4] * sn - t.ox; val py = z[1] + u * z[3] * sn + v * z[4] * c - t.oy
                    var inPoly = false; var j = n - 1
                    for (i in 0 until n) {
                        val xi = b.xy[i * 2]; val yi = b.xy[i * 2 + 1]; val xj = b.xy[j * 2]; val yj = b.xy[j * 2 + 1]
                        if ((yi > py) != (yj > py) && px < (xj - xi) * (py - yi) / (yj - yi) + xi) inPoly = !inPoly
                        j = i
                    }
                    if (inPoly) return true
                }
            }
            return false
        }
        val keepB = t.buildings.indices.filter { !overlaps(t.buildings[it]) }
        val ids = arrayOf(keepB.map { t.idOf(0, it) }, keepPts.map { t.idOf(1, it) }, t.bridges.indices.map { t.idOf(2, it) },
            keepPi.map { t.idOf(3, it) }, keepPo.map { t.idOf(4, it) })
        return TileData(t.tx, t.ty, t.ox, t.oy, hard, t.marsh, t.cls, cut, keepB.map { t.buildings[it] }, keepPts.map { t.points[it] }, t.bridges,
            keepPi.map { t.piers[it] }, keepPo.map { t.pierPolys[it] }).also { it.ids = ids }
    }
}
