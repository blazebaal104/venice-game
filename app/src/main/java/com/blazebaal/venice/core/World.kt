// Tile cache + collision queries for the map. Pure Kotlin, thread-safe loading.
package com.blazebaal.venice.core

import kotlin.math.*

class WorldMap(val map: MapData) {
    init { Places.init(map.lat0, map.lon0) }
    // a slot per tile, read without a lock: this is asked for thousands of times a frame (collision, wakes, routes), and a
    // synchronized HashMap with boxed keys was 90 % of planning a route. null = not read yet, NONE = nothing there
    private val slots = java.util.concurrent.atomic.AtomicReferenceArray<Any?>(map.tilesX * map.tilesY)
    private val loadedKeys = HashSet<Int>()      // under lock
    private val lock = Any()

    /** hand edits from the map editor (core/MapEdits), applied to every tile as it is read */
    @Volatile var edits: MapEdits? = null

    fun tile(tx: Int, ty: Int): TileData? {
        if (tx < 0 || ty < 0 || tx >= map.tilesX || ty >= map.tilesY) return null
        val k = ty * map.tilesX + tx
        val got = slots.get(k)
        if (got != null) return if (got === NONE) null else got as TileData
        if (!map.hasTile(tx, ty)) { slots.set(k, NONE); return null }
        val raw = map.load(tx, ty)
        val t = raw?.let { r -> FerryStops.applyTo(MapFixes.applyTo(edits?.applyTo(r) ?: r)).also { WestOverlay.applyGround(it) } }
        synchronized(lock) { slots.set(k, t ?: NONE); loadedKeys.add(k) }
        return t
    }

    /** the tile as the map file has it, without the edits (the editor needs the originals) */
    fun original(tx: Int, ty: Int): TileData? = if (map.hasTile(tx, ty)) map.load(tx, ty) else null

    /** forget a tile (its edits changed): it is read again, edits applied, next time it is asked for */
    fun forget(tx: Int, ty: Int) {
        val k = ty * map.tilesX + tx
        synchronized(lock) { slots.set(k, null); loadedKeys.remove(k); pierGeo.remove(k) }
    }

    private companion object { val NONE = Any() }

    fun tileCoords(x: Float, y: Float) = Pair(floor((x - map.minX) / TILE_SIZE).toInt(), floor((y - map.minY) / TILE_SIZE).toInt())

    /** 0 = open water, 1 = solid (quay, island, barena, building). Outside the map counts as open water. */
    fun solid(x: Float, y: Float): Float {
        // inlined tileCoords: this runs thousands of times a second (collision, sensing,
        // planning) and the Pair + boxed Ints were pure garbage on every call
        val t = tile(floor((x - map.minX) / TILE_SIZE).toInt(), floor((y - map.minY) / TILE_SIZE).toInt()) ?: return 0f
        return t.solidAt(x - t.ox, y - t.oy)
    }

    /** Exact solid() sample coordinates, one synchronized tile lookup per horizontal span. */
    fun sampleLand(dst: ByteArray, n: Int, ox: Float, oy: Float, cell: Float,
                   i0: Int, i1: Int, j0: Int, j1: Int) {
        for (j in j0 until j1) {
            val y = oy + (j + 0.5f) * cell
            val ty = floor((y - map.minY) / TILE_SIZE).toInt()
            var last = Int.MIN_VALUE
            var tileData: TileData? = null
            for (i in i0 until i1) {
                val x = ox + (i + 0.5f) * cell
                val tx = floor((x - map.minX) / TILE_SIZE).toInt()
                if (tx != last) { last = tx; tileData = tile(tx, ty) }
                val t = tileData
                dst[j * n + i] = if (t != null && t.solidAt(x - t.ox, y - t.oy) > 0.5f) -1 else 0
            }
        }
    }

    /** Move overlapping rows in place and sample only newly exposed strips at the new origin. */
    fun moveLand(dst: ByteArray, n: Int, ox: Float, oy: Float, cell: Float, dx: Int, dy: Int) {
        require(abs(dx) < n && abs(dy) < n)
        val x0 = max(0, -dx); val x1 = min(n, n - dx)
        val y0 = max(0, -dy); val y1 = min(n, n - dy)
        for (k in y0 until y1) {
            val j = if (dy < 0) y1 - 1 - (k - y0) else k
            System.arraycopy(dst, (j + dy) * n + x0 + dx, dst, j * n + x0, x1 - x0)
        }
        if (dx != 0) sampleLand(dst, n, ox, oy, cell, if (dx > 0) x1 else 0, if (dx > 0) n else x0, y0, y1)
        if (dy != 0) sampleLand(dst, n, ox, oy, cell, 0, n, if (dy > 0) y1 else 0, if (dy > 0) n else y0)
    }

    /** 0..1 barena (marsh vegetation) coverage */
    fun marsh(x: Float, y: Float): Float {
        val t = tile(floor((x - map.minX) / TILE_SIZE).toInt(), floor((y - map.minY) / TILE_SIZE).toInt()) ?: return 0f
        return t.marshAt(x - t.ox, y - t.oy)
    }

    /** Gradient of solidity pointing towards water (unnormalised). */
    fun toWater(x: Float, y: Float): Pair<Float, Float> {
        val e = 0.6f
        val gx = solid(x - e, y) - solid(x + e, y)
        val gy = solid(x, y - e) - solid(x, y + e)
        return Pair(gx, gy)
    }

    /** Bricole near a point (world coords). Piles OSM placed on land are not built, so they do not collide either. */
    fun posts(x: Float, y: Float, r: Float, out: ArrayList<FloatArray>) {
        out.clear()
        val (tx, ty) = tileCoords(x, y)
        for (dy in -1..1) for (dx in -1..1) {
            val t = tile(tx + dx, ty + dy) ?: continue
            for (p in t.points) if (p.type == Feature.BRICOLA && t.solidAt(p.x, p.y) <= 0.25f) {
                val px = p.x + t.ox; val py = p.y + t.oy
                if (abs(px - x) < r && abs(py - y) < r) out.add(floatArrayOf(px, py))
            }
        }
    }

    // ---------------------------------------------------------------- piers and wooden docks (solid for the boat)
    private class PierGeo(val boxes: List<FloatArray>, val polys: List<FloatArray>)
    private val pierGeo = HashMap<Int, PierGeo>()

    private fun pierGeo(tx: Int, ty: Int): PierGeo? {
        val t = tile(tx, ty) ?: return null
        val k = ty * map.tilesX + tx
        synchronized(lock) { pierGeo[k]?.let { return it } }
        val boxes = ArrayList<FloatArray>(); val polys = ArrayList<FloatArray>()
        // line piers: one oriented box per segment (x, y, rotation, half length, half width), deck plus its piles
        for (p in t.piers) {
            val hw = (p.width / 2).coerceIn(0.6f, 4f) + 0.25f
            val n = p.xy.size / 2
            for (i in 0 until n - 1) {
                val ax = p.xy[i * 2] + t.ox; val ay = p.xy[i * 2 + 1] + t.oy; val bx = p.xy[i * 2 + 2] + t.ox; val by = p.xy[i * 2 + 3] + t.oy
                val len = hypot(bx - ax, by - ay); if (len < 0.05f) continue
                boxes.add(floatArrayOf((ax + bx) / 2, (ay + by) / 2, atan2(by - ay, bx - ax), len / 2 + 0.2f, hw))
            }
        }
        // area piers / pontoons: the outline polygon in world coordinates
        for (pp in t.pierPolys) {
            if (pp.xy.size < 6) continue
            polys.add(FloatArray(pp.xy.size) { i -> pp.xy[i] + if (i % 2 == 0) t.ox else t.oy })
        }
        // the gondola ferries' landing stages (render/FerryScene draws them)
        for (b in FerryStops.boxes) if (b[0] >= t.ox && b[0] < t.ox + TILE_SIZE && b[1] >= t.oy && b[1] < t.oy + TILE_SIZE) boxes.add(b)
        val g = PierGeo(boxes, polys)
        synchronized(lock) { pierGeo[k] = g }
        return g
    }

    /** Preload the same 3x3 neighborhood as the collision queries, off the renderer.
     * Collision queries still load a true missing tile synchronously (never pretend land is water). */
    fun prefetchCollision(tx:Int,ty:Int) {
        pierGeo(tx,ty)
        for(dy in -1..1) for(dx in -1..1) {
            if(Thread.currentThread().isInterrupted) return
            if(dx!=0 || dy!=0) pierGeo(tx+dx,ty+dy)
        }
    }

    /** One tile's pier boxes (x, y, rotation, half length, half width) and pontoon polygons, world coordinates. */
    fun tilePiers(tx: Int, ty: Int): Pair<List<FloatArray>, List<FloatArray>>? = pierGeo(tx, ty)?.let { Pair(it.boxes, it.polys) }

    /** Pier boxes within [reach] metres and pontoon polygons whose tile is within one tile of (x, y). */
    fun piers(x: Float, y: Float, boxesOut: ArrayList<FloatArray>, polysOut: ArrayList<FloatArray>, reach: Float = 12f) {
        boxesOut.clear(); polysOut.clear()
        val (tx, ty) = tileCoords(x, y)
        for (dy in -1..1) for (dx in -1..1) {
            val g = pierGeo(tx + dx, ty + dy) ?: continue
            for (b in g.boxes) if (abs(b[0] - x) < b[3] + reach && abs(b[1] - y) < b[3] + reach) boxesOut.add(b)
            for (p in g.polys) polysOut.add(p)
        }
    }

    fun evictFar(x: Float, y: Float, keepRadiusTiles: Int) {
        val (tx, ty) = tileCoords(x, y)
        synchronized(lock) {
            val it = loadedKeys.iterator()
            while (it.hasNext()) {
                val k = it.next(); val kx = k % map.tilesX; val ky = k / map.tilesX
                if (abs(kx - tx) > keepRadiusTiles || abs(ky - ty) > keepRadiusTiles) { it.remove(); slots.set(k, null); pierGeo.remove(k) }
            }
        }
    }
}
