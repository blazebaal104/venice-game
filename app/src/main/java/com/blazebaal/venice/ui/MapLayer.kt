// The map of Venice used by the minimap and the full-screen map: VECTOR geometry, drawn fresh at
// whatever zoom the player is at, so zooming in never blurs (no fixed-resolution image is scaled).
//
// Layers, bottom to top:
//  1. optional online satellite underlay (Esri World Imagery tiles, only when the player turns it
//     on; attribution is drawn by the screens - see SATELLITE_ATTRIBUTION). Offline or on any
//     failure the vector map below is simply what you see: graceful fallback, no holes.
//  2. the game's own world as vectors (core/MapVector): ground classes incl. west asphalt /
//     concrete / rail ballast / parking, coastline, building footprints with height shadows,
//     bridges, piers, trees - the same venice.map + WestOverlay data the 3D world is built from,
//     so the map matches the world 1:1 (Ferrovia throat, Tronchetto, Piazzale Roma included).
//  3. the bundled OpenStreetMap extract (core/OsmMap, ODbL, (c) OpenStreetMap contributors):
//     every road/calle, railway, landuse/park/water area and extra building in Venice, packed
//     into the APK and aligned to world metres with the converter's projection. Offline, free.
//  4. linework that must stay crisp over everything: roads with markings, rail tracks (ballast,
//     sleepers, steel rails), tram, People Mover guideway + stations, hero footprints (Santa
//     Lucia station, Tronchetto garage).
// Labels, stops, vaporetti, players, route and the boat arrow are drawn by HudView/ScreenView on
// top, in screen space. Tile vector paths are cached (LRU) and built on a background thread;
// missing tiles are requested and appear when ready.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.*
import com.blazebaal.venice.core.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.*

object MapLayer {
    class Stop(val name: String, val x: Float, val y: Float)
    @Volatile var stops: List<Stop> = emptyList(); private set

    private var map: MapData? = null
    @Volatile private var ready = false
    private val pool = Executors.newFixedThreadPool(3) { r -> Thread(r, "map-vector").apply { isDaemon = true } }

    // ---- vector tile path cache (world-metre coordinates, y flipped to screen-style so the draw
    // transform is a plain rotate+scale+translate; canvas does the zoom, paths never blur)
    private class TilePaths(val vec: MapVector.TileVec) {
        val ground = arrayOfNulls<Path>(9)
        val buildingShadow = Path()
        val buildingsByRoof = HashMap<Int, Path>()
        val buildingOutline = Path()
        val coast = Path()
        val pierFill = Path()
        init {
            for (c in 1..8) {
                val rings = vec.ground[c]; if (rings.isEmpty()) continue
                val p = Path(); p.fillType = Path.FillType.EVEN_ODD
                for (r in rings) ring(p, r, 0f, 0f)
                ground[c] = p
            }
            for (b in vec.buildings) {
                val p = buildingsByRoof.getOrPut(b.roof()) { Path().apply { fillType = Path.FillType.EVEN_ODD } }
                var o = 0
                for (size in b.ringSizes) { ring(p, b.xy, o, size, 0f, 0f); ring(buildingOutline, b.xy, o, size, 0f, 0f); o += size }
                val sh = min(b.height * 0.45f, 14f)
                o = 0
                for (size in b.ringSizes) { ring(buildingShadow, b.xy, o, size, sh * 0.7f, -sh); o += size }
            }
            for (w in vec.walls) line(coast, w, vec.ox, vec.oy)
            for (pp in vec.pierPolys) ring(pierFill, pp, 0f, 0f)
        }
        companion object {
            fun ring(p: Path, xy: FloatArray, dx: Float, dy: Float) = ring(p, xy, 0, xy.size / 2, dx, dy)
            fun ring(p: Path, xy: FloatArray, startPt: Int, n: Int, dx: Float, dy: Float) {
                if (n < 3) return
                p.moveTo(xy[startPt * 2] + dx, -(xy[startPt * 2 + 1] + dy))
                for (i in 1 until n) p.lineTo(xy[(startPt + i) * 2] + dx, -(xy[(startPt + i) * 2 + 1] + dy))
                p.close()
            }
            fun line(p: Path, xy: FloatArray, dx: Float, dy: Float) {
                if (xy.size < 4) return
                p.moveTo(xy[0] + dx, -(xy[1] + dy))
                for (i in 1 until xy.size / 2) p.lineTo(xy[i * 2] + dx, -(xy[i * 2 + 1] + dy))
            }
        }
    }
    private val tileCache = object : LinkedHashMap<Int, TilePaths>(96, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, TilePaths>) = size > 160
    }
    private val tileBusy = HashSet<Int>()
    @Volatile private var invalidate: (() -> Unit)? = null

    // ---- bundled OSM extract paths (built once, lazily, on the pool)
    @Volatile private var osmReady = false
    private val osmAreaPaths = HashMap<Int, Path>()
    private val osmBuildingPaths = HashMap<Int, Path>()

    fun load(ctx: Context, onReady: () -> Unit) {
        if (ready) { onReady(); return }
        pool.execute {
            try {
                if (map == null) map = ctx.assets.open("venice.map").use { MapData(it) }
                val m = map!!
                GameState.minX = m.minX; GameState.minY = m.minY
                stops = try {
                    ctx.assets.open("landmarks/actv.txt").bufferedReader().readLines().mapNotNull { l ->
                        val p = l.split('\t'); if (p.size < 3) null else Stop(p[0], p[1].toFloat(), p[2].toFloat())
                    }.distinctBy { it.name }
                } catch (_: Exception) { emptyList() }
                ready = true
                buildOsmPaths()
            } catch (_: Exception) { }
            onReady()
        }
    }

    private fun buildOsmPaths() {
        if (osmReady) return
        try {
            for (a in OsmMap.areas) {
                val p = osmAreaPaths.getOrPut(a.kind) { Path().apply { fillType = Path.FillType.EVEN_ODD } }
                TilePaths.ring(p, a.xy, 0f, 0f)
            }
            for (b in OsmMap.extraBuildings) {
                val p = osmBuildingPaths.getOrPut(b.roof) { Path().apply { fillType = Path.FillType.EVEN_ODD } }
                TilePaths.ring(p, b.xy, 0f, 0f)
            }
            osmReady = true
            invalidate?.invoke()
        } catch (_: Exception) { }
    }

    /** Ask for the vector tiles (and satellite tiles, if on) covering a world-metre rect. */
    fun prefetch(x0: Float, y0: Float, x1: Float, y1: Float, pxPerM: Float, done: () -> Unit) {
        invalidate = done
        val m = map ?: return
        val tx0 = floor((x0 - m.minX) / TILE_SIZE).toInt() - 1
        val tx1 = floor((x1 - m.minX) / TILE_SIZE).toInt() + 1
        val ty0 = floor((y0 - m.minY) / TILE_SIZE).toInt() - 1
        val ty1 = floor((y1 - m.minY) / TILE_SIZE).toInt() + 1
        if ((tx1 - tx0 + 1).toLong() * (ty1 - ty0 + 1) <= 400) {
            for (ty in ty0..ty1) for (tx in tx0..tx1) {
                if (!m.hasTile(tx, ty)) continue
                val k = ty * m.tilesX + tx
                val want = synchronized(tileCache) { !tileCache.containsKey(k) && tileBusy.add(k) }
                if (!want) continue
                pool.execute {
                    try {
                        MapVector.tile(m, tx, ty)?.let { v ->
                            val tp = TilePaths(v)
                            synchronized(tileCache) { tileCache[k] = tp }
                        }
                    } catch (_: Exception) { } finally {
                        synchronized(tileCache) { tileBusy.remove(k) }
                        done()
                    }
                }
            }
        }
        if (Settings.mapSatellite) Satellite.prefetch(x0, y0, x1, y1, pxPerM, done)
    }

    /** Leaving the full-screen map: satellite bitmaps go, vector paths stay (they are the minimap). */
    fun dropRegion() { Satellite.clear() }

    fun named() = Places.named(GameState.lat0, GameState.lon0)

    /** Screen position of world point (x, y) for the same transform as draw(), relative to the canvas origin. */
    fun toScreen(x: Float, y: Float, cx: Float, cy: Float, pxPerM: Float, rotDeg: Float): PointF {
        val dx = (x - cx) * pxPerM; val dy = -(y - cy) * pxPerM
        val a = Math.toRadians(rotDeg.toDouble())
        return PointF((dx * cos(a) - dy * sin(a)).toFloat(), (dx * sin(a) + dy * cos(a)).toFloat())
    }

    // ------------------------------------------------------------------ drawing
    /** Draws the map so world point (cx, cy) is at the canvas origin, `pxPerM` screen pixels per
     *  metre, rotated by `rotDeg` (0 = north up). Call inside a clipped canvas. `viewHalfM` is
     *  roughly half the visible width in metres, for culling. */
    fun draw(ink: Ink, cx: Float, cy: Float, pxPerM: Float, rotDeg: Float, viewHalfM: Float) {
        val c = ink.c
        val sat = Settings.mapSatellite
        ink.fill.style = Paint.Style.FILL; ink.fill.color = MapPalette.WATER
        val vr = viewHalfM * pxPerM * 1.5f + 64f
        c.drawRect(-vr, -vr, vr, vr, ink.fill)

        val save = c.save()
        c.rotate(rotDeg)
        c.scale(pxPerM, pxPerM)
        c.translate(-cx, cy)   // paths store y flipped: world (x, y) is path (x, -y)
        val x0 = cx - viewHalfM * 1.45f; val x1 = cx + viewHalfM * 1.45f
        val y0 = cy - viewHalfM * 1.45f; val y1 = cy + viewHalfM * 1.45f

        if (sat) Satellite.draw(ink, x0, y0, x1, y1, pxPerM)

        val m = map
        val tiles = ArrayList<TilePaths>()
        if (m != null) {
            val tx0 = floor((x0 - m.minX) / TILE_SIZE).toInt(); val tx1 = floor((x1 - m.minX) / TILE_SIZE).toInt()
            val ty0 = floor((y0 - m.minY) / TILE_SIZE).toInt(); val ty1 = floor((y1 - m.minY) / TILE_SIZE).toInt()
            synchronized(tileCache) {
                for (ty in ty0..ty1) for (tx in tx0..tx1) tileCache[ty * m.tilesX + tx]?.let { tiles.add(it) }
            }
        }
        val detail = pxPerM > 0.16f
        val fine = pxPerM > 0.55f
        val finer = pxPerM > 1.6f

        if (!sat) {
            for (cls in intArrayOf(8, 1, 2, 3, 5, 7, 4, 6)) {
                ink.fill.color = MapPalette.GROUND[cls]
                for (t in tiles) t.ground[cls]?.let { c.drawPath(it, ink.fill) }
            }
            if (osmReady) for ((kind, p) in osmAreaPaths) {
                ink.fill.color = OsmMap.areaColor(kind)
                c.drawPath(p, ink.fill)
            }
            ink.stroke.color = MapPalette.COAST
            ink.stroke.strokeWidth = max(0.7f, 1.1f / pxPerM)
            ink.stroke.pathEffect = null
            for (t in tiles) c.drawPath(t.coast, ink.stroke)
            ink.fill.color = MapPalette.PIER
            for (t in tiles) c.drawPath(t.pierFill, ink.fill)
        }

        drawWestPolys(ink, x0, y0, x1, y1, sat)
        drawOsmLines(ink, x0, y0, x1, y1, pxPerM, fine, sat)
        drawWestLines(ink, x0, y0, x1, y1, pxPerM, fine, sat)

        if (detail) {
            for (pass in 0..1) {
                ink.stroke.color = if (pass == 0) MapPalette.BRIDGE_CASING else MapPalette.BRIDGE
                for (t in tiles) for (br in t.vec.bridges) {
                    ink.stroke.strokeWidth = br.width + if (pass == 0) 1.0f else 0f
                    strokeLine(ink, br.xy, t.vec.ox, t.vec.oy)
                }
            }
            ink.stroke.color = MapPalette.PIER
            for (t in tiles) for (p in t.vec.piers) {
                ink.stroke.strokeWidth = max(p.width, 1.2f)
                strokeLine(ink, p.xy, t.vec.ox, t.vec.oy)
            }
        }

        if (detail && !sat) {
            ink.fill.color = MapPalette.SHADOW
            for (t in tiles) c.drawPath(t.buildingShadow, ink.fill)
            for (t in tiles) for ((roof, p) in t.buildingsByRoof) {
                ink.fill.color = roof; c.drawPath(p, ink.fill)
            }
            if (osmReady) for ((roof, p) in osmBuildingPaths) {
                ink.fill.color = roof; c.drawPath(p, ink.fill)
            }
            if (finer) {
                ink.stroke.color = MapPalette.ROOF_OUTLINE
                ink.stroke.strokeWidth = max(0.18f, 0.8f / pxPerM)
                for (t in tiles) c.drawPath(t.buildingOutline, ink.stroke)
            }
        } else if (detail && sat) {
            ink.stroke.color = Color.argb(150, 255, 255, 255)
            ink.stroke.strokeWidth = max(0.25f, 1.0f / pxPerM)
            for (t in tiles) c.drawPath(t.buildingOutline, ink.stroke)
        }

        drawHeroFootprints(ink, pxPerM, fine, sat)

        if (fine && !sat) {
            ink.fill.color = MapPalette.TREE
            for (t in tiles) {
                val tr = t.vec.trees
                var i = 0
                while (i < tr.size) {
                    if (tr[i] in x0..x1 && tr[i + 1] in y0..y1) c.drawCircle(tr[i], -tr[i + 1], 2.3f, ink.fill)
                    i += 2
                }
            }
        }
        c.restoreToCount(save)
    }

    private fun strokeLine(ink: Ink, xy: FloatArray, dx: Float, dy: Float) {
        val p = ink.path; p.reset()
        TilePaths.line(p, xy, dx, dy)
        ink.c.drawPath(p, ink.stroke)
    }
    private fun strokeWorld(ink: Ink, xy: FloatArray) = strokeLine(ink, xy, 0f, 0f)

    private fun fillWorld(ink: Ink, xy: FloatArray) {
        val p = ink.path; p.reset(); p.fillType = Path.FillType.EVEN_ODD
        TilePaths.ring(p, xy, 0f, 0f)
        ink.c.drawPath(p, ink.fill)
    }

    /** West OSM area polygons (parking / aprons / platforms / ballast): exact shapes at any zoom,
     *  including platforms/piers at the water edge that ground contours clip. */
    private fun drawWestPolys(ink: Ink, x0: Float, y0: Float, x1: Float, y1: Float, sat: Boolean) {
        if (sat) return
        for (p in WestOverlay.polys) {
            if (!p.hits(x0, y0, x1, y1)) continue
            ink.fill.color = when (p.kind) {
                0 -> MapPalette.GROUND[7]; 2 -> MapPalette.GROUND[6]; 3 -> MapPalette.GROUND[4]
                else -> MapPalette.GROUND[5]
            }
            fillWorld(ink, p.xy)
        }
    }

    /** Bundled OSM roads/paths/rail/waterways. West road/rail/tram/mover records are skipped
     *  (drawWestLines draws them with markings and the 3D suppressions); the calli network and
     *  the rest of Venice come from here. */
    private fun drawOsmLines(ink: Ink, x0: Float, y0: Float, x1: Float, y1: Float,
                             pxPerM: Float, fine: Boolean, sat: Boolean) {
        if (!osmReady) return
        for (pass in 0..2) {
            if (pass == 2 && !fine) break
            for (l in OsmMap.lines) {
                if (l.westOwned || !l.hits(x0, y0, x1, y1)) continue
                when (pass) {
                    0 -> {
                        if (l.kind >= OsmMap.L_PATH) continue
                        ink.stroke.color = if (sat) Color.argb(160, 20, 24, 28) else MapPalette.ROAD_CASING
                        ink.stroke.strokeWidth = l.width + max(0.8f, 1.4f / pxPerM)
                        ink.stroke.pathEffect = null
                    }
                    1 -> {
                        ink.stroke.color = when {
                            l.kind == OsmMap.L_WATERWAY -> MapPalette.WATER
                            l.kind >= OsmMap.L_PATH -> if (sat) Color.argb(170, 240, 236, 220) else 0xFFEFE6D2.toInt()
                            l.kind == OsmMap.L_RAIL -> MapPalette.RAIL_BED
                            else -> if (sat) Color.argb(200, 245, 240, 225) else MapPalette.ROAD
                        }
                        ink.stroke.strokeWidth = if (l.kind >= OsmMap.L_PATH) max(l.width, 1.0f / pxPerM) else l.width
                        ink.stroke.pathEffect = null
                    }
                    else -> {
                        if (l.kind != OsmMap.L_ROAD || l.width < 6.5f) continue
                        ink.stroke.color = MapPalette.ROAD_MARK
                        ink.stroke.strokeWidth = max(0.16f, 0.9f / pxPerM)
                        ink.stroke.pathEffect = DashPathEffect(floatArrayOf(3f, 4.5f), 0f)
                    }
                }
                strokeWorld(ink, l.xy)
                if (pass == 1 && l.kind == OsmMap.L_RAIL) {
                    // twin steel rails over the bed, same as the west tracks
                    ink.stroke.color = MapPalette.RAIL_STEEL
                    ink.stroke.strokeWidth = max(0.14f, 0.9f / pxPerM)
                    var i = 0
                    while (i + 3 < l.xy.size) {
                        val ax = l.xy[i]; val ay = l.xy[i + 1]; val bx = l.xy[i + 2]; val by = l.xy[i + 3]
                        val dx = bx - ax; val dy = by - ay; val len = kotlin.math.hypot(dx, dy)
                        if (len > 0.05f) {
                            val nx = -dy / len * 0.72f; val ny = dx / len * 0.72f
                            ink.c.drawLine(ax + nx, -(ay + ny), bx + nx, -(by + ny), ink.stroke)
                            ink.c.drawLine(ax - nx, -(ay - ny), bx - nx, -(by - ny), ink.stroke)
                        }
                        i += 2
                    }
                }
            }
        }
        ink.stroke.pathEffect = null
    }

    /** West linework with the same suppressions as the 3D world: roads + markings, rail tracks
     *  (ballast bed, sleepers, twin steel rails), tram, People Mover guideway. Per segment, so
     *  stub/mover-corridor suppression matches WestOverlay exactly. */
    private fun drawWestLines(ink: Ink, x0: Float, y0: Float, x1: Float, y1: Float,
                              pxPerM: Float, fine: Boolean, sat: Boolean) {
        val c = ink.c
        fun seg(ax: Float, ay: Float, bx: Float, by: Float) = c.drawLine(ax, -ay, bx, -by, ink.stroke)
        for (pass in 0..2) {
            if (pass == 2 && !fine) break
            for (l in WestOverlay.lines) {
                if (l.kind != 0 || !l.hits(x0, y0, x1, y1)) continue
                when (pass) {
                    0 -> { ink.stroke.color = MapPalette.ROAD_CASING; ink.stroke.strokeWidth = l.width + max(0.9f, 1.6f / pxPerM); ink.stroke.pathEffect = null }
                    1 -> { ink.stroke.color = if (sat) Color.argb(215, 70, 73, 78) else MapPalette.ROAD; ink.stroke.strokeWidth = l.width; ink.stroke.pathEffect = null }
                    else -> {
                        if (l.width < 6.5f) continue
                        ink.stroke.color = MapPalette.ROAD_MARK; ink.stroke.strokeWidth = max(0.16f, 0.9f / pxPerM)
                        ink.stroke.pathEffect = DashPathEffect(floatArrayOf(3f, 4.5f), 0f)
                    }
                }
                var i = 0
                while (i + 3 < l.xy.size) {
                    val ax = l.xy[i]; val ay = l.xy[i + 1]; val bx = l.xy[i + 2]; val by = l.xy[i + 3]
                    if (!WestOverlay.roadSuppressed((ax + bx) / 2, (ay + by) / 2, bx - ax, by - ay)) seg(ax, ay, bx, by)
                    i += 2
                }
            }
        }
        ink.stroke.pathEffect = null
        ink.stroke.color = if (sat) Color.argb(170, 240, 236, 220) else MapPalette.GROUND[5]
        for (l in WestOverlay.lines) {
            if (l.kind != 4 || !l.hits(x0, y0, x1, y1)) continue
            ink.stroke.strokeWidth = max(l.width, 1.0f / pxPerM)
            strokeWorld(ink, l.xy)
        }
        for (l in WestOverlay.lines) {
            if ((l.kind != 1 && l.kind != 2) || !l.hits(x0, y0, x1, y1)) continue
            val tram = l.kind == 2
            if (!sat) {
                ink.stroke.color = if (tram) MapPalette.GROUND[4] else MapPalette.RAIL_BED
                ink.stroke.strokeWidth = if (tram) l.width else max(l.width, 2.2f / pxPerM)
                strokeWorld(ink, l.xy)
            }
            var i = 0
            while (i + 3 < l.xy.size) {
                val ax = l.xy[i]; val ay = l.xy[i + 1]; val bx = l.xy[i + 2]; val by = l.xy[i + 3]
                val dx = bx - ax; val dy = by - ay; val len = kotlin.math.hypot(dx, dy)
                if (len > 0.05f && !(tram && WestOverlay.roadSuppressed((ax + bx) / 2, (ay + by) / 2, dx, dy))) {
                    val nx = -dy / len; val ny = dx / len
                    if (pxPerM > 0.9f && !tram) {   // sleepers: thousands of ticks, only when they read
                        ink.stroke.color = MapPalette.SLEEPER
                        ink.stroke.strokeWidth = max(0.28f, 1.0f / pxPerM)
                        var d = 0.7f
                        while (d < len) {
                            val px = ax + dx * d / len; val py = ay + dy * d / len
                            seg(px - nx * 1.25f, py - ny * 1.25f, px + nx * 1.25f, py + ny * 1.25f)
                            d += 1.35f
                        }
                    }
                    ink.stroke.color = MapPalette.RAIL_STEEL
                    ink.stroke.strokeWidth = max(0.14f, 0.9f / pxPerM)
                    seg(ax + nx * 0.72f, ay + ny * 0.72f, bx + nx * 0.72f, by + ny * 0.72f)
                    seg(ax - nx * 0.72f, ay - ny * 0.72f, bx - nx * 0.72f, by - ny * 0.72f)
                }
                i += 2
            }
        }
        for (l in WestOverlay.lines) {
            if (l.kind != 3 || !l.hits(x0, y0, x1, y1)) continue
            ink.stroke.color = MapPalette.SHADOW; ink.stroke.strokeWidth = 4.6f
            val p = ink.path; p.reset(); TilePaths.line(p, l.xy, 3f, -4f); c.drawPath(p, ink.stroke)
            ink.stroke.color = MapPalette.MOVER_DECK; ink.stroke.strokeWidth = 4.6f
            strokeWorld(ink, l.xy)
            ink.stroke.color = MapPalette.MOVER_LINE; ink.stroke.strokeWidth = max(0.3f, 1.0f / pxPerM)
            strokeWorld(ink, l.xy)
        }
        if (fine) for (st in MapVector.MOVER_STATIONS) {
            if (st[0] !in x0..x1 || st[1] !in y0..y1) continue
            ink.fill.color = MapPalette.MOVER_DECK
            fillWorld(ink, rect(st[0], st[1], st[2], 19.5f, 2.9f))
        }
        if (pxPerM > 0.8f && !sat) drawParkedCars(ink, x0, y0, x1, y1)
    }

    private fun rect(cx: Float, cy: Float, rotDeg: Float, halfL: Float, halfW: Float): FloatArray {
        val a = Math.toRadians(rotDeg.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val out = FloatArray(8)
        val corners = arrayOf(floatArrayOf(-halfL, -halfW), floatArrayOf(halfL, -halfW),
            floatArrayOf(halfL, halfW), floatArrayOf(-halfL, halfW))
        for ((i, p) in corners.withIndex()) {
            out[i * 2] = cx + p[0] * c - p[1] * s; out[i * 2 + 1] = cy + p[0] * s + p[1] * c
        }
        return out
    }

    /** Deterministic parked-car rows in west lots, like the 3D overlay: satellite feel, vector. */
    private fun drawParkedCars(ink: Ink, x0: Float, y0: Float, x1: Float, y1: Float) {
        val cols = intArrayOf(0xFFE8E8E6.toInt(), 0xFFC9CCCE.toInt(), 0xFF3A3E42.toInt(),
            0xFF7A2E2A.toInt(), 0xFF2E4A6B.toInt(), 0xFF5A6B5E.toInt())
        var drawn = 0
        for (p in WestOverlay.polys) {
            if (p.kind != 0 || !p.hits(x0, y0, x1, y1) || drawn > 900) continue
            var ang = 0f; var best = 0f
            val n = p.xy.size / 2
            for (s in 0 until n) {
                val q = (s + 1) % n
                val dx = p.xy[q * 2] - p.xy[s * 2]; val dy = p.xy[q * 2 + 1] - p.xy[s * 2 + 1]
                val l = kotlin.math.hypot(dx, dy); if (l > best) { best = l; ang = atan2(dy, dx) }
            }
            val ca = cos(ang); val sa = sin(ang)
            var u0 = 1e9f; var u1 = -1e9f; var v0 = 1e9f; var v1 = -1e9f
            for (s in 0 until n) {
                val u = p.xy[s * 2] * ca + p.xy[s * 2 + 1] * sa
                val v = -p.xy[s * 2] * sa + p.xy[s * 2 + 1] * ca
                u0 = min(u0, u); u1 = max(u1, u); v0 = min(v0, v); v1 = max(v1, v)
            }
            var v = v0 + 5.5f
            while (v < v1 - 2f && drawn <= 900) {
                var u = u0 + 3f
                while (u < u1 - 3f && drawn <= 900) {
                    val wx = u * ca - v * sa; val wy = u * sa + v * ca
                    if (wx in x0..x1 && wy in y0..y1 && inPoly(p.xy, wx, wy)) {
                        val seed = (wx * 13.7f + wy * 7.1f).toInt()
                        if (rnd(seed, 5) < 0.82f) {
                            ink.fill.color = cols[(rnd(seed, 1) * cols.size).toInt().coerceAtMost(cols.size - 1)]
                            fillWorld(ink, rect(wx, wy, Math.toDegrees((ang + PI / 2).toDouble()).toFloat(), 2.15f, 0.88f))
                            drawn++
                        }
                    }
                    u += 2.6f
                }
                v += 11f
            }
        }
    }

    private fun inPoly(xy: FloatArray, x: Float, y: Float): Boolean {
        var inside = false; var j = xy.size / 2 - 1
        for (i in 0 until xy.size / 2) {
            val xi = xy[i * 2]; val yi = xy[i * 2 + 1]; val xj = xy[j * 2]; val yj = xy[j * 2 + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }
    private fun rnd(seed: Int, k: Int): Float {
        var h = seed * 374761393 + k * 668265263; h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xffff) / 65535f
    }

    /** Hero-mesh footprints that replace generic buildings: Santa Lucia station, Tronchetto garage. */
    private fun drawHeroFootprints(ink: Ink, pxPerM: Float, fine: Boolean, sat: Boolean) {
        if (pxPerM <= 0.16f) return
        if (!sat) {
            ink.fill.color = MapPalette.SHADOW
            fillWorld(ink, MapVector.STATION.mapIndexed { i, v -> v + if (i % 2 == 0) 5f else -7f }.toFloatArray())
            fillWorld(ink, MapVector.GARAGE.mapIndexed { i, v -> v + if (i % 2 == 0) 6f else -8f }.toFloatArray())
            ink.fill.color = MapPalette.STATION_ROOF; fillWorld(ink, MapVector.STATION)
            ink.fill.color = MapPalette.GARAGE_DECK; fillWorld(ink, MapVector.GARAGE)
            if (fine) {
                ink.stroke.color = Color.argb(120, 40, 52, 64); ink.stroke.strokeWidth = 3.6f
                val a = Math.toRadians(MapVector.GARAGE_ROT.toDouble())
                val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
                for (ly in floatArrayOf(-21f, -9f, 3f, 15f)) {
                    fun gp(lx: Float) = floatArrayOf(-2239f + lx * ca - ly * sa, 952f + lx * sa + ly * ca)
                    val p0 = gp(-66f); val p1 = gp(66f)
                    ink.c.drawLine(p0[0], -p0[1], p1[0], -p1[1], ink.stroke)
                }
                ink.stroke.color = Color.argb(160, 90, 110, 120); ink.stroke.strokeWidth = 2.2f
                ink.c.drawLine(-1418.3f, -756.2f, -1360.1f, -828.9f, ink.stroke)
            }
        }
        ink.stroke.color = MapPalette.ROOF_OUTLINE; ink.stroke.strokeWidth = max(0.25f, 1.0f / pxPerM)
        strokeWorld(ink, MapVector.STATION + floatArrayOf(MapVector.STATION[0], MapVector.STATION[1]))
        strokeWorld(ink, MapVector.GARAGE + floatArrayOf(MapVector.GARAGE[0], MapVector.GARAGE[1]))
    }

    const val SATELLITE_ATTRIBUTION =
        "Powered by Esri — Source: Esri, Maxar, Earthstar Geographics, and the GIS User Community"
    const val OSM_ATTRIBUTION = "© OpenStreetMap contributors"

    // ------------------------------------------------------------------ satellite underlay
    /** Optional Esri World Imagery tiles, fetched only for the visible area while the player has
     *  satellite on. In-memory cache only (no disk cache, no prefetching beyond the view, no bulk
     *  download), identifying User-Agent, failures back off - offline it just never appears and
     *  the vector map carries on. Attribution: SATELLITE_ATTRIBUTION, drawn by the screens
     *  whenever this layer is on. See docs/minimap-vector.md before shipping commercially:
     *  current ArcGIS Location Platform terms want an account/API key for basemap services. */
    private object Satellite {
        private val cache = object : LinkedHashMap<Long, Bitmap>(64, 0.75f, true) {
            override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, Bitmap>): Boolean {
                if (size > 96) { e.value.recycle(); return true }; return false
            }
        }
        private val busy = HashSet<Long>()
        private val failedAt = HashMap<Long, Long>()
        private val pool = Executors.newFixedThreadPool(4) { r -> Thread(r, "map-satellite").apply { isDaemon = true } }

        fun clear() { synchronized(cache) { for (b in cache.values) b.recycle(); cache.clear() } }

        private fun zoomFor(pxPerM: Float): Int =
            (ln(pxPerM * 110000f) / ln(2f)).roundToInt().coerceIn(12, 19)

        private fun tileRange(x0: Float, y0: Float, x1: Float, y1: Float, z: Int): IntArray {
            val nw = latLon(x0, y1); val se = latLon(x1, y0)
            val n = (1 shl z).toDouble()
            fun tx(lon: Double) = floor((lon + 180.0) / 360.0 * n).toInt()
            fun ty(lat: Double): Int {
                val r = Math.toRadians(lat.coerceIn(-85.05, 85.05))
                return floor((1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * n).toInt()
            }
            return intArrayOf(tx(nw.second), ty(nw.first), tx(se.second), ty(se.first))
        }

        private fun latLon(x: Float, y: Float): Pair<Double, Double> {
            val lat0 = GameState.lat0; val lon0 = GameState.lon0
            val phi = Math.toRadians(lat0)
            val mLat = 111132.954 - 559.822 * cos(2 * phi) + 1.175 * cos(4 * phi)
            val mLon = 111412.84 * cos(phi) - 93.5 * cos(3 * phi) + 0.118 * cos(5 * phi)
            return Pair(lat0 + y / mLat, lon0 + x / mLon)
        }
        private fun tileRect(z: Int, tx: Int, ty: Int): FloatArray {
            val n = (1 shl z).toDouble()
            fun lon(t: Int) = t / n * 360.0 - 180.0
            fun lat(t: Int): Double {
                val v = PI * (1.0 - 2.0 * t / n)
                return Math.toDegrees(atan(sinh(v)))
            }
            val nw = Places.project(lat(ty), lon(tx), GameState.lat0, GameState.lon0)
            val se = Places.project(lat(ty + 1), lon(tx + 1), GameState.lat0, GameState.lon0)
            return floatArrayOf(nw[0], se[1], se[0], nw[1])
        }

        fun prefetch(x0: Float, y0: Float, x1: Float, y1: Float, pxPerM: Float, done: () -> Unit) {
            val z = zoomFor(pxPerM)
            val r = tileRange(x0, y0, x1, y1, z)
            if ((r[2] - r[0] + 1).toLong() * (r[3] - r[1] + 1) > 64) return
            val now = System.currentTimeMillis()
            for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
                val k = (z.toLong() shl 42) or (tx.toLong() shl 21) or ty.toLong()
                val want = synchronized(cache) {
                    if (cache.containsKey(k) || busy.contains(k)) false
                    else if (now - (failedAt[k] ?: 0L) < 60_000L) false
                    else { busy.add(k); true }
                }
                if (!want) continue
                pool.execute {
                    try {
                        val url = URL("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$z/$ty/$tx")
                        val conn = url.openConnection() as HttpURLConnection
                        conn.connectTimeout = 6000; conn.readTimeout = 8000
                        conn.setRequestProperty("User-Agent", "GTACTV/1.0 (Venice boat game; github.com/blazebaal104/venice-game)")
                        val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                        if (bmp != null) synchronized(cache) { cache[k] = bmp }
                        else synchronized(cache) { failedAt[k] = System.currentTimeMillis() }
                    } catch (_: Exception) {
                        synchronized(cache) { failedAt[k] = System.currentTimeMillis() }
                    } finally {
                        synchronized(cache) { busy.remove(k) }
                        done()
                    }
                }
            }
        }

        fun draw(ink: Ink, x0: Float, y0: Float, x1: Float, y1: Float, pxPerM: Float) {
            val z = zoomFor(pxPerM)
            val r = tileRange(x0, y0, x1, y1, z)
            if ((r[2] - r[0] + 1).toLong() * (r[3] - r[1] + 1) > 96) return
            val dst = RectF()
            for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
                val k = (z.toLong() shl 42) or (tx.toLong() shl 21) or ty.toLong()
                val bmp = synchronized(cache) { cache[k] } ?: continue
                if (bmp.isRecycled) continue
                val tr = tileRect(z, tx, ty)
                dst.set(tr[0], -tr[3], tr[2], -tr[1])
                ink.c.drawBitmap(bmp, null, dst, ink.bmp)
            }
        }
    }
}
