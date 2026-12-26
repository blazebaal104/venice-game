// The map of Venice used by the minimap and the full-screen map: VECTOR geometry, drawn fresh at
// whatever zoom the player is at, so zooming in never blurs (no fixed-resolution image is scaled).
//
// Layers, bottom to top:
//  1. optional online satellite underlay (Esri World Imagery tiles, only when the player turns it
//     on; attribution is drawn by the screens - see SATELLITE_ATTRIBUTION). Offline or on any
//     failure the vector map below is simply what you see: graceful fallback, no holes.
//  2. the game's own world as vectors (core/MapVector): ground classes incl. west asphalt /
//     concrete / rail ballast / parking, coastline, building footprints, bridges, piers, trees -
//     the same venice.map + WestOverlay data the 3D world is built from, so the map matches the
//     world 1:1 (Ferrovia throat, Tronchetto, Piazzale Roma included).
//  3. the bundled OpenStreetMap extract (core/OsmMap, ODbL; credit in Settings > credits, not
//     drawn on the map): every road/calle, railway, landuse/park/water area and extra building
//     in Venice, packed into the APK and aligned to world metres. Offline, free.
//  4. linework that must stay crisp over everything: roads, rail tracks (ballast, sleepers,
//     steel rails), tram, People Mover guideway, hero building footprints (Santa Lucia station,
//     Tronchetto garage - both real buildings). Nothing invented is drawn: no parked-car rows,
//     no prop footprints, no fake markings - only real OSM/world geometry.
// Labels, stops, vaporetti, players, route and the boat arrow are drawn by HudView/ScreenView on
// top, in screen space, decluttered by core/MapDeclutter.
//
// Performance: the static vector layer is rendered into an offscreen bitmap covering the view
// plus a pan margin, keyed by centre/scale/satellite/data version. Pan/zoom gestures just
// transform that bitmap (smooth, no per-frame vector redraw); when the gesture settles, or the
// view leaves the margin, or new tiles arrive, it re-renders vector-crisp at the exact scale.
// Linework paths are precomputed once, grouped by kind/width, instead of stroking thousands of
// segments per frame.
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
    private val pool = Executors.newFixedThreadPool(4) { r -> Thread(r, "map-vector").apply { isDaemon = true } }
    /** bumped whenever new static geometry arrives (tile / OSM paths / satellite tile) */
    @Volatile private var dataVersion = 0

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
                val sh = min(b.height * 0.35f, 9f)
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
            fun seg(p: Path, ax: Float, ay: Float, bx: Float, by: Float) {
                p.moveTo(ax, -ay); p.lineTo(bx, -by)
            }
        }
    }
    // Whole Venice at once is ~200 data tiles (256 m each); the old 160 cap evicted the south
    // while the north was on screen, and prefetch used to request nothing at all for views over
    // 400 tiles - together they left San Marco/Dorsoduro/Giudecca as outline-only linework over
    // water. 640 holds the whole lagoon extract with room to spare.
    private val tileCache = object : LinkedHashMap<Int, TilePaths>(256, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, TilePaths>) = size > 640
    }
    private val tileBusy = HashSet<Int>()
    @Volatile private var invalidate: (() -> Unit)? = null

    // ---- bundled OSM extract + west linework paths (built once, lazily, on the pool).
    // Grouped by (kind, width bucket) so a frame strokes a few dozen paths, not every segment.
    @Volatile private var osmReady = false
    private val osmAreaPaths = HashMap<Int, Path>()
    private val osmBuildingPaths = HashMap<Int, Path>()
    private class LineGroup(val kind: Int, val width: Float, val path: Path)
    private var osmCasing: List<LineGroup> = emptyList()
    private var osmFill: List<LineGroup> = emptyList()
    private var osmMark: Path? = null
    private var osmRails: Path? = null
    private var westCasing: List<LineGroup> = emptyList()
    private var westFill: List<LineGroup> = emptyList()
    private var westMark: Path? = null
    private var westPaths: List<LineGroup> = emptyList()   // kind 4 footpaths
    private var westRailBed: List<LineGroup> = emptyList()
    private var westTramBed: List<LineGroup> = emptyList()
    private var westRails: Path? = null
    private var westSleepers: Path? = null
    private var westMover: Path? = null
    private var westMoverShadow: Path? = null


    /** the page that was to be redrawn is closed */
    fun forget() { invalidate = null }
    fun load(ctx: Context, onReady: () -> Unit) {
        Satellite.dir = java.io.File(ctx.cacheDir, "sat").also { it.mkdirs() }
        if (ready) { onReady(); return }
        pool.execute { MapRaster.load(ctx); invalidate?.invoke() }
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
                buildLinePaths()
            } catch (_: Exception) { }
            onReady()
        }
    }

    private fun buildLinePaths() {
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
            fun groups(): HashMap<Long, LineGroup> = HashMap()
            fun grp(map: HashMap<Long, LineGroup>, kind: Int, width: Float): Path {
                val wb = (width * 2).roundToInt()
                return map.getOrPut(kind * 100000L + wb) { LineGroup(kind, wb / 2f, Path()) }.path
            }
            fun railsInto(p: Path, xy: FloatArray, skip: ((Float, Float, Float, Float) -> Boolean)? = null) {
                var i = 0
                while (i + 3 < xy.size) {
                    val ax = xy[i]; val ay = xy[i + 1]; val bx = xy[i + 2]; val by = xy[i + 3]
                    val dx = bx - ax; val dy = by - ay; val len = kotlin.math.hypot(dx, dy)
                    if (len > 0.05f && skip?.invoke(ax, ay, bx, by) != true) {
                        val nx = -dy / len * 0.72f; val ny = dx / len * 0.72f
                        TilePaths.seg(p, ax + nx, ay + ny, bx + nx, by + ny)
                        TilePaths.seg(p, ax - nx, ay - ny, bx - nx, by - ny)
                    }
                    i += 2
                }
            }
            val casing = groups(); val fill = groups(); val mark = Path(); val rails = Path()
            for (l in OsmMap.lines) {
                if (l.westOwned) continue
                if (l.kind < OsmMap.L_PATH) TilePaths.line(grp(casing, l.kind, l.width), l.xy, 0f, 0f)
                TilePaths.line(grp(fill, l.kind, l.width), l.xy, 0f, 0f)
                if (l.kind == OsmMap.L_ROAD && l.width >= 6.5f) TilePaths.line(mark, l.xy, 0f, 0f)
                if (l.kind == OsmMap.L_RAIL) railsInto(rails, l.xy)
            }
            osmCasing = casing.values.toList(); osmFill = fill.values.toList(); osmMark = mark; osmRails = rails

            val wCasing = groups(); val wFill = groups(); val wMark = Path(); val wPaths = groups()
            val wRail = groups(); val wTram = groups(); val wRails = Path(); val wSleep = Path()
            val mover = Path(); val moverSh = Path()
            for (l in WestOverlay.lines) {
                when (l.kind) {
                    0 -> {   // roads, with the 3D world's suppressions applied per segment
                        var i = 0
                        while (i + 3 < l.xy.size) {
                            val ax = l.xy[i]; val ay = l.xy[i + 1]; val bx = l.xy[i + 2]; val by = l.xy[i + 3]
                            if (!WestOverlay.roadSuppressed((ax + bx) / 2, (ay + by) / 2, bx - ax, by - ay)) {
                                TilePaths.seg(grp(wCasing, 0, l.width), ax, ay, bx, by)
                                TilePaths.seg(grp(wFill, 0, l.width), ax, ay, bx, by)
                                if (l.width >= 6.5f) TilePaths.seg(wMark, ax, ay, bx, by)
                            }
                            i += 2
                        }
                    }
                    4 -> TilePaths.line(grp(wPaths, 4, l.width), l.xy, 0f, 0f)
                    1, 2 -> {
                        val tram = l.kind == 2
                        TilePaths.line(grp(if (tram) wTram else wRail, l.kind, l.width), l.xy, 0f, 0f)
                        railsInto(wRails, l.xy) { ax, ay, bx, by ->
                            tram && WestOverlay.roadSuppressed((ax + bx) / 2, (ay + by) / 2, bx - ax, by - ay)
                        }
                        if (!tram) {
                            var i = 0
                            while (i + 3 < l.xy.size) {
                                val ax = l.xy[i]; val ay = l.xy[i + 1]; val bx = l.xy[i + 2]; val by = l.xy[i + 3]
                                val dx = bx - ax; val dy = by - ay; val len = kotlin.math.hypot(dx, dy)
                                if (len > 0.05f) {
                                    val nx = -dy / len; val ny = dx / len
                                    var d = 0.7f
                                    while (d < len) {
                                        val px = ax + dx * d / len; val py = ay + dy * d / len
                                        TilePaths.seg(wSleep, px - nx * 1.25f, py - ny * 1.25f, px + nx * 1.25f, py + ny * 1.25f)
                                        d += 1.35f
                                    }
                                }
                                i += 2
                            }
                        }
                    }
                    3 -> { TilePaths.line(mover, l.xy, 0f, 0f); TilePaths.line(moverSh, l.xy, 3f, -4f) }
                }
            }
            westCasing = wCasing.values.toList(); westFill = wFill.values.toList(); westMark = wMark
            westPaths = wPaths.values.toList(); westRailBed = wRail.values.toList(); westTramBed = wTram.values.toList()
            westRails = wRails; westSleepers = wSleep; westMover = mover; westMoverShadow = moverSh
            osmReady = true
            dataVersion++
            invalidate?.invoke()
        } catch (_: Exception) { }
    }

    /** Ask for the vector tiles (and satellite tiles, if on) covering a world-metre rect.
     *  Centre-out, no tile-count cap that could starve a zoomed-out view: the nearest tiles
     *  land first, the rest stream in behind them. */
    fun prefetch(x0: Float, y0: Float, x1: Float, y1: Float, pxPerM: Float, pin: Boolean = false, done: () -> Unit) {
        invalidate = done
        if (Settings.mapSatellite) Satellite.prefetch(x0, y0, x1, y1, pxPerM, pin, done)
        MapRaster.request(x0, y0, x1, y1, pxPerM, done)
        if (MapRaster.ready) return          // the raster pyramid replaces the live vector map
        val m = map ?: return
        val tx0 = floor((x0 - m.minX) / TILE_SIZE).toInt() - 1
        val tx1 = floor((x1 - m.minX) / TILE_SIZE).toInt() + 1
        val ty0 = floor((y0 - m.minY) / TILE_SIZE).toInt() - 1
        val ty1 = floor((y1 - m.minY) / TILE_SIZE).toInt() + 1
        val ccx = (x0 + x1) / 2; val ccy = (y0 + y1) / 2
        val want = ArrayList<IntArray>()   // tx, ty, dist2 (tile units)
        synchronized(tileCache) {
            for (ty in ty0..ty1) for (tx in tx0..tx1) {
                if (!m.hasTile(tx, ty)) continue
                val k = ty * m.tilesX + tx
                if (tileCache.containsKey(k) || k in tileBusy) continue
                val dx = m.minX + (tx + 0.5f) * TILE_SIZE - ccx
                val dy = m.minY + (ty + 0.5f) * TILE_SIZE - ccy
                want.add(intArrayOf(tx, ty, ((dx * dx + dy * dy) / 65536f).toInt()))
            }
        }
        want.sortBy { it[2] }
        for (w in want.take(2500)) {
            val tx = w[0]; val ty = w[1]; val k = ty * m.tilesX + tx
            val go = synchronized(tileCache) { !tileCache.containsKey(k) && tileBusy.add(k) }
            if (!go) continue
            pool.execute {
                try {
                    MapVector.tile(m, tx, ty)?.let { v ->
                        val tp = TilePaths(v)
                        synchronized(tileCache) { tileCache[k] = tp }
                        dataVersion++
                    }
                } catch (_: Exception) { } finally {
                    synchronized(tileCache) { tileBusy.remove(k) }
                    done()
                }
            }
        }
    }

    /** Keep the full-screen map centre over the map's extent (plus a tile of lagoon). */
    fun clampCenter(x: Float, y: Float): Pair<Float, Float> {
        val m = map ?: return x to y
        return MapTiles.clampCenter(x, y, m.minX - 256f, m.minY - 256f,
            m.minX + m.tilesX * TILE_SIZE + 256f, m.minY + m.tilesY * TILE_SIZE + 256f)
    }

    /** What the last draw composited: satellite on/off and the imagery credit to show. */
    data class DrawResult(val sources: Int = 0, val satellite: Boolean = false) {
        fun credit(): String = if (sources == 0) "" else
            if (com.blazebaal.venice.BuildConfig.MAPTILER_KEY.isNotEmpty()) "© MapTiler, Maxar" else "© Esri, Maxar"
    }

    /** prefetch + draw in one call (full-screen map and minimap): the view's tiles are asked
     *  for, newest first, and the frame is drawn from whatever is already in memory. */
    fun draw(ink: Ink, cx: Float, cy: Float, pxPerM: Float, rotDeg: Float, halfW: Float, halfH: Float,
             minimap: Boolean = false, active: Boolean = true, invalidate: () -> Unit): DrawResult {
        val r = if (rotDeg == 0f) 0f else kotlin.math.hypot(halfW, halfH)
        val hx = if (rotDeg == 0f) halfW else r; val hy = if (rotDeg == 0f) halfH else r
        if (active) prefetch(cx - hx, cy - hy, cx + hx, cy + hy, pxPerM, pin = minimap, done = invalidate)
        draw(ink, cx, cy, pxPerM, rotDeg, halfW, halfH)
        val sat = Settings.mapSatellite && Satellite.usable()
        return DrawResult(if (sat) 1 else 0, sat)
    }

    /** Leaving the full-screen map: satellite bitmaps go, vector paths stay (they are the minimap). */
    fun dropRegion() { dataVersion++ }   // satellite tiles stay: the minimap needs them the moment the map closes

    fun named() = Places.named(GameState.lat0, GameState.lon0)

    /** Screen position of world point (x, y) for the same transform as draw(), relative to the canvas origin. */
    fun toScreen(x: Float, y: Float, cx: Float, cy: Float, pxPerM: Float, rotDeg: Float): PointF {
        val dx = (x - cx) * pxPerM; val dy = -(y - cy) * pxPerM
        val a = Math.toRadians(rotDeg.toDouble())
        return PointF((dx * cos(a) - dy * sin(a)).toFloat(), (dx * sin(a) + dy * cos(a)).toFloat())
    }

    // ------------------------------------------------------------------ static-layer bitmap cache
    private var bmp: Bitmap? = null
    private var requestedScale = 0f
    private var bmpCx = 0f; private var bmpCy = 0f; private var bmpScale = 0f
    private var bmpHalfW = 0f; private var bmpHalfH = 0f   // metres covered, each side of centre
    private var bmpSat = false; private var bmpVersion = -1; private var bmpAt = 0L
    private var lastCx = Float.NaN; private var lastCy = Float.NaN; private var lastScale = 0f
    private var paramsChangedAt = 0L

    /** Draws the map so world point (cx, cy) is at the canvas origin, `pxPerM` screen pixels per
     *  metre, rotated by `rotDeg` (0 = north up). Call inside a clipped canvas. `viewHalfM` /
     *  `viewHalfHM` are half the visible width/height in metres. The static layer comes from the
     *  bitmap cache: gestures transform it, settle re-renders it vector-crisp. */
    fun draw(ink: Ink, cx: Float, cy: Float, pxPerM: Float, rotDeg: Float, viewHalfM: Float,
             viewHalfHM: Float = viewHalfM) {
        val c = ink.c
        val sat = Settings.mapSatellite && Satellite.usable()
        if (MapRaster.ready) {
            // straight to screen, no cached re-render: raster tiles (+ satellite on top) are just
            // bitmap blits, so pan/zoom/rotate cost nothing and nothing re-renders on settle
            val r = kotlin.math.hypot(viewHalfM, viewHalfHM)
            val vr = r * pxPerM + 8f
            ink.fill.style = Paint.Style.FILL; ink.fill.color = MapPalette.WATER; ink.fill.alpha = 255; ink.fill.shader = null
            c.drawRect(-vr, -vr, vr, vr, ink.fill)
            val save = c.save()
            c.rotate(rotDeg); c.scale(pxPerM, pxPerM); c.translate(-cx, cy)
            val hx = if (rotDeg == 0f) viewHalfM else r; val hy = if (rotDeg == 0f) viewHalfHM else r
            MapRaster.draw(ink, cx - hx, cy - hy, cx + hx, cy + hy, pxPerM)
            if (sat) Satellite.draw(ink, cx - hx, cy - hy, cx + hx, cy + hy, pxPerM)
            c.restoreToCount(save)
            return
        }
        val now = System.nanoTime()
        if (cx != lastCx || cy != lastCy || pxPerM != lastScale) {
            lastCx = cx; lastCy = cy; lastScale = pxPerM; paramsChangedAt = now
        }
        val settled = now - paramsChangedAt > 140_000_000L
        val b = bmp
        // The capped raster scale can be permanently lower than the requested zoom.
        val ratio = if (b != null && requestedScale > 0f) pxPerM / requestedScale else 0f
        val covers = b != null && if (rotDeg == 0f)
            abs(cx - bmpCx) + viewHalfM <= bmpHalfW && abs(cy - bmpCy) + viewHalfHM <= bmpHalfH
        else {
            val r = kotlin.math.hypot(viewHalfM, viewHalfHM)
            abs(cx - bmpCx) + r <= bmpHalfW && abs(cy - bmpCy) + r <= bmpHalfH
        }
        val stale = bmpVersion != dataVersion && (settled || now - bmpAt > 300_000_000L)
        if (b == null || sat != bmpSat || !covers || ratio < 0.72f || ratio > 1.38f || stale ||
            (settled && abs(ratio - 1f) > 0.03f)) {
            renderBitmap(ink, cx, cy, pxPerM, rotDeg, viewHalfM, viewHalfHM, sat)
        }
        val bb = bmp ?: return
        val save = c.save()
        c.rotate(rotDeg)
        c.scale(pxPerM / bmpScale, pxPerM / bmpScale)
        c.translate(bmpScale * (bmpCx - cx) - bb.width / 2f, -bmpScale * (bmpCy - cy) - bb.height / 2f)
        ink.bmp.isFilterBitmap = true
        c.drawBitmap(bb, 0f, 0f, ink.bmp)
        c.restoreToCount(save)
    }

    private fun renderBitmap(ink: Ink, cx: Float, cy: Float, pxPerM: Float, rotDeg: Float,
                             viewHalfM: Float, viewHalfHM: Float, sat: Boolean) {
        val version = dataVersion
        val margin = (2600f / (2f * max(viewHalfM, viewHalfHM) * pxPerM)).coerceIn(1.08f,1.35f)
        val coverW: Float; val coverH: Float
        if (rotDeg == 0f) { coverW = viewHalfM * margin; coverH = viewHalfHM * margin }
        else { val r = kotlin.math.hypot(viewHalfM, viewHalfHM) * 1.3f; coverW = r; coverH = r }
        var scale = pxPerM
        val maxDim = 2600f; val maxPx = 5_000_000f
        scale = min(scale, maxDim / (2 * coverW)); scale = min(scale, maxDim / (2 * coverH))
        val px = (2 * coverW * scale) * (2 * coverH * scale)
        if (px > maxPx) scale *= sqrt(maxPx / px)
        val w = max(64, (2 * coverW * scale).roundToInt()); val h = max(64, (2 * coverH * scale).roundToInt())
        val old = bmp
        val nb = if (old != null && old.width == w && old.height == h && !old.isRecycled) old
            else Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val bc = Canvas(nb)
        val realCanvas = ink.c
        try {
            ink.c = bc
            bc.translate(w / 2f, h / 2f)
            renderVector(ink, cx, cy, scale, kotlin.math.hypot(coverW, coverH), sat)
        } finally {
            ink.c = realCanvas
        }
        requestedScale = pxPerM
        if (nb !== old) old?.recycle()
        bmp = nb; bmpCx = cx; bmpCy = cy; bmpScale = scale
        bmpHalfW = w / 2f / scale; bmpHalfH = h / 2f / scale
        bmpSat = sat; bmpVersion = version; bmpAt = System.nanoTime()
    }

    // ------------------------------------------------------------------ vector drawing (into the cache bitmap)
    private fun renderVector(ink: Ink, cx: Float, cy: Float, pxPerM: Float, viewHalfM: Float, sat: Boolean) {
        val c = ink.c
        ink.fill.style = Paint.Style.FILL; ink.fill.color = if (sat) Color.rgb(24, 70, 74) else MapPalette.WATER
        ink.fill.alpha = 255; ink.fill.shader = null
        val vr = viewHalfM * pxPerM * 1.5f + 64f
        c.drawRect(-vr, -vr, vr, vr, ink.fill)

        val save = c.save()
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
        // pxPerM here is raw screen px: whole Venice ~0.3, lagoon ~0.08. Buildings fill at every
        // zoom the city is recognisable at; only shadows/trees/markings wait for close zoom.
        val detail = pxPerM > 0.045f
        val fine = pxPerM > 0.55f
        val finer = pxPerM > 1.4f

        if (!sat) {
            for (cls in intArrayOf(8, 1, 2, 3, 5, 7, 4, 6)) {
                ink.fill.color = MapPalette.GROUND[cls]
                for (t in tiles) t.ground[cls]?.let { c.drawPath(it, ink.fill) }
            }
            if (osmReady) for (kind in OsmMap.AREA_ORDER) {
                val p = osmAreaPaths[kind] ?: continue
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

        if (!sat) {
            drawWestPolys(ink, x0, y0, x1, y1, sat)
            drawOsmLines(ink, pxPerM, fine, sat)
            drawWestLines(ink, pxPerM, fine, sat)
        }

        if (detail && !sat) {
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
            if (fine) {
                ink.fill.color = MapPalette.SHADOW
                for (t in tiles) c.drawPath(t.buildingShadow, ink.fill)
            }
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
        }

        if (!sat) drawHeroFootprints(ink, pxPerM, sat)

        if (pxPerM > 1.5f && !sat) {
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

    /** Bundled OSM roads/paths/rail/waterways from the precomputed grouped paths. West
     *  road/rail/tram/mover records are excluded (drawWestLines draws them with the 3D
     *  suppressions); the calli network and the rest of Venice come from here. */
    private fun drawOsmLines(ink: Ink, pxPerM: Float, fine: Boolean, sat: Boolean) {
        if (!osmReady) return
        val c = ink.c
        val casingExtra = min(2.2f, max(0.7f, 1.4f / pxPerM))
        ink.stroke.pathEffect = null
        ink.stroke.color = if (sat) Color.argb(160, 20, 24, 28) else MapPalette.ROAD_CASING
        for (g in osmCasing) {
            ink.stroke.strokeWidth = g.width + casingExtra
            c.drawPath(g.path, ink.stroke)
        }
        for (g in osmFill) {
            ink.stroke.color = when {
                g.kind == OsmMap.L_WATERWAY -> MapPalette.WATER
                g.kind >= OsmMap.L_PATH -> if (sat) Color.argb(170, 240, 236, 220) else MapPalette.PATH
                g.kind == OsmMap.L_RAIL -> MapPalette.RAIL_BED
                else -> if (sat) Color.argb(200, 245, 240, 225) else MapPalette.ROAD
            }
            ink.stroke.strokeWidth = if (g.kind >= OsmMap.L_PATH)
                min(3f, max(g.width, 0.9f / pxPerM)) else g.width
            c.drawPath(g.path, ink.stroke)
        }
        osmRails?.let {
            ink.stroke.color = MapPalette.RAIL_STEEL
            ink.stroke.strokeWidth = max(0.14f, 0.9f / pxPerM)
            c.drawPath(it, ink.stroke)
        }
        if (fine) osmMark?.let {
            ink.stroke.color = MapPalette.ROAD_MARK
            ink.stroke.strokeWidth = max(0.16f, 0.9f / pxPerM)
            ink.stroke.pathEffect = DashPathEffect(floatArrayOf(3f, 4.5f), 0f)
            c.drawPath(it, ink.stroke)
            ink.stroke.pathEffect = null
        }
    }

    /** West linework with the same suppressions as the 3D world: roads + markings, rail tracks
     *  (ballast bed, sleepers, twin steel rails), tram, People Mover guideway. All from the
     *  precomputed grouped paths; suppression was applied when they were built. */
    private fun drawWestLines(ink: Ink, pxPerM: Float, fine: Boolean, sat: Boolean) {
        if (!osmReady) return
        val c = ink.c
        ink.stroke.pathEffect = null
        ink.stroke.color = MapPalette.ROAD_CASING
        val casingExtra = min(2.4f, max(0.9f, 1.6f / pxPerM))
        for (g in westCasing) {
            ink.stroke.strokeWidth = g.width + casingExtra
            c.drawPath(g.path, ink.stroke)
        }
        ink.stroke.color = if (sat) Color.argb(215, 70, 73, 78) else MapPalette.ROAD
        for (g in westFill) {
            ink.stroke.strokeWidth = g.width
            c.drawPath(g.path, ink.stroke)
        }
        if (fine) westMark?.let {
            ink.stroke.color = MapPalette.ROAD_MARK
            ink.stroke.strokeWidth = max(0.16f, 0.9f / pxPerM)
            ink.stroke.pathEffect = DashPathEffect(floatArrayOf(3f, 4.5f), 0f)
            c.drawPath(it, ink.stroke)
            ink.stroke.pathEffect = null
        }
        ink.stroke.color = if (sat) Color.argb(170, 240, 236, 220) else MapPalette.PATH
        for (g in westPaths) {
            ink.stroke.strokeWidth = min(3f, max(g.width, 1.0f / pxPerM))
            c.drawPath(g.path, ink.stroke)
        }
        if (!sat) {
            ink.stroke.color = MapPalette.RAIL_BED
            for (g in westRailBed) {
                ink.stroke.strokeWidth = max(g.width, min(4f, 2.2f / pxPerM))
                c.drawPath(g.path, ink.stroke)
            }
            ink.stroke.color = MapPalette.GROUND[4]
            for (g in westTramBed) {
                ink.stroke.strokeWidth = g.width
                c.drawPath(g.path, ink.stroke)
            }
        }
        if (fine && pxPerM > 0.9f) westSleepers?.let {
            ink.stroke.color = MapPalette.SLEEPER
            ink.stroke.strokeWidth = max(0.28f, 1.0f / pxPerM)
            c.drawPath(it, ink.stroke)
        }
        westRails?.let {
            ink.stroke.color = MapPalette.RAIL_STEEL
            ink.stroke.strokeWidth = max(0.14f, 0.9f / pxPerM)
            c.drawPath(it, ink.stroke)
        }
        westMoverShadow?.let {
            ink.stroke.color = MapPalette.SHADOW; ink.stroke.strokeWidth = 4.6f
            c.drawPath(it, ink.stroke)
        }
        westMover?.let {
            ink.stroke.color = MapPalette.MOVER_DECK; ink.stroke.strokeWidth = 4.6f
            c.drawPath(it, ink.stroke)
            ink.stroke.color = MapPalette.MOVER_LINE
            ink.stroke.strokeWidth = max(0.3f, 1.0f / pxPerM)
            c.drawPath(it, ink.stroke)
        }
    }

    /** Hero-mesh footprints that replace generic buildings: Santa Lucia station, Tronchetto
     *  garage. Both are real buildings with real OSM-derived outlines - no invented detail
     *  (deck stripes / parked cars) is drawn on them any more. */
    private fun drawHeroFootprints(ink: Ink, pxPerM: Float, sat: Boolean) {
        if (pxPerM <= 0.045f) return
        if (!sat) {
            ink.fill.color = MapPalette.STATION_ROOF; fillWorld(ink, MapVector.STATION)
            ink.fill.color = MapPalette.GARAGE_DECK; fillWorld(ink, MapVector.GARAGE)
        }
        ink.stroke.color = MapPalette.ROOF_OUTLINE; ink.stroke.strokeWidth = max(0.25f, 1.0f / pxPerM)
        strokeLine(ink, MapVector.STATION + floatArrayOf(MapVector.STATION[0], MapVector.STATION[1]), 0f, 0f)
        strokeLine(ink, MapVector.GARAGE + floatArrayOf(MapVector.GARAGE[0], MapVector.GARAGE[1]), 0f, 0f)
    }

    const val SATELLITE_ATTRIBUTION =
        "Powered by Esri — Source: Esri, Maxar, Earthstar Geographics, and the GIS User Community"
    // OSM credit lives in Settings > credits (ScreenView.creditLines), not drawn on the map.

    // ------------------------------------------------------------------ satellite underlay
    /** Optional Esri World Imagery tiles, fetched only for the visible area while the player has
     *  satellite on. In-memory cache only (no disk cache, no prefetching beyond the view, no bulk
     *  download), identifying User-Agent, failures back off - offline it just never appears and
     *  the vector map carries on. Attribution: SATELLITE_ATTRIBUTION, drawn by the screens
     *  whenever this layer is on. See docs/minimap-vector.md before shipping commercially:
     *  current ArcGIS Location Platform terms want an account/API key for basemap services. */
    private object Satellite {
        private val cache = LinkedHashMap<Long, Bitmap>(64, 0.75f, true)
        private const val CAP = 150
        /** minimap tiles stay in memory while the full map is open (closing it showed them reloading) */
        private val pinnedUntil = HashMap<Long, Long>()
        /** when each tile was last on screen: a queued download nobody looks at any more is dropped */
        private val wantedAt = HashMap<Long, Long>()
        private val busy = HashSet<Long>()
        private val failedAt = HashMap<Long, Long>()
        /** newest request first: while zooming/panning the tiles for where you are now load before
         *  the backlog of where you were (a FIFO pool made the full map crawl) */
        private val pool = java.util.concurrent.ThreadPoolExecutor(8, 8, 30L, java.util.concurrent.TimeUnit.SECONDS,
            object : java.util.concurrent.LinkedBlockingDeque<Runnable>() {
                override fun offer(e: Runnable) = offerFirst(e)
                override fun add(e: Runnable): Boolean { addFirst(e); return true }
            }) { r -> Thread(r, "map-satellite").apply { isDaemon = true } }
        /** MapTiler serves 512 px tiles: one zoom level less gives the same sharpness with 4x fewer tiles */
        @Volatile private var bigTiles = false

        private fun put(k: Long, b: Bitmap) {
            synchronized(cache) {
                cache[k] = b
                if (cache.size > CAP) {
                    val now = System.currentTimeMillis()
                    val it = cache.entries.iterator()
                    while (it.hasNext() && cache.size > CAP) {
                        val e = it.next()
                        if ((pinnedUntil[e.key] ?: 0L) > now) continue
                        // on screen right now (asked for in the last 3 s): evicting it made squares of the view
                        // blink to the vector map under it while panning, then download again
                        if (now - (wantedAt[e.key] ?: 0L) < 3000L) continue
                        it.remove()                       // not recycled: a UI draw may still hold it
                    }
                    if (cache.size > CAP + 160) { val i2 = cache.entries.iterator(); while (i2.hasNext() && cache.size > CAP) { i2.next(); i2.remove() } }
                }
            }
        }

        /** False when offline and nothing was ever downloaded: the vector map takes over. */
        fun usable(): Boolean = synchronized(cache) { cache.isNotEmpty() || failedAt.isEmpty() }

        fun clear() { synchronized(cache) { cache.clear() } }

        private fun zoomFor(pxPerM: Float): Int =
            (ln(pxPerM * 110000f) / ln(2f) + 0.45f - (if (bigTiles) 1f else 0f)).roundToInt().coerceIn(12, 19)

        /** Sharpest zoom whose tile count for this view stays loadable: a wide view asks for a
         *  coarser level instead of giving up (the old caps left the map empty at 500 m scale). */
        /** The view rect comes with a 1.45x pan margin; satellite only needs the screen plus a little. */
        private fun tight(v: Float, lo: Float, hi: Float) = (lo + hi) / 2f + (v - (lo + hi) / 2f) * 0.95f

        private fun fitZoom(x0: Float, y0: Float, x1: Float, y1: Float, pxPerM: Float): Int {
            var z = zoomFor(pxPerM)
            while (z > 11) {
                val r = tileRange(tight(x0, x0, x1), tight(y0, y0, y1), tight(x1, x0, x1), tight(y1, y0, y1), z)
                if ((r[2] - r[0] + 1).toLong() * (r[3] - r[1] + 1) <= 210) break
                z--
            }
            return z
        }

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

        /** Disk cache of already downloaded tiles (set when the map loads): re-opening the map or
         *  panning back never downloads again, and visited areas keep working with no network. */
        @Volatile var dir: java.io.File? = null


        @Volatile private var mtDead = false
        @Volatile private var mtFails = 0
        @Volatile private var pcnDead = false
        @Volatile private var pcnFails = 0
        @Volatile private var pcnLayer: String? = null
        private const val PCN = "http://wms.pcn.minambiente.it/ogc?map=/ms_ogc/WMS_v1.3/raster/ortofoto_colore_12.map"

        /** Layer name of the 2012 colour orthophoto for Venice (UTM 33), read from the service itself. */
        private fun pcnLayerName(): String {
            pcnLayer?.let { return it }
            var name = "OI.ORTOIMMAGINI.2012.33"
            try {
                val c = URL("$PCN&SERVICE=WMS&REQUEST=GetCapabilities&VERSION=1.1.1").openConnection() as HttpURLConnection
                c.connectTimeout = 6000; c.readTimeout = 8000
                val xml = c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                val names = Regex("<Name>([^<]+)</Name>").findAll(xml).map { it.groupValues[1] }.toList()
                names.firstOrNull { it.contains("2012") && it.endsWith("33") }?.let { name = it }
            } catch (_: Exception) { }
            pcnLayer = name; return name
        }

        /** One 512 px tile of the Web-Mercator grid asked of the WMS in plain lat/lon (tiles are tiny, so no visible skew). */
        private fun pcnTile(z: Int, tx: Int, ty: Int): ByteArray? {
            return try {
                val n = (1 shl z).toDouble()
                fun lon(t: Int) = t / n * 360.0 - 180.0
                fun lat(t: Int) = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * t / n))))
                val bbox = "${lon(tx)},${lat(ty + 1)},${lon(tx + 1)},${lat(ty)}"
                val url = URL("$PCN&SERVICE=WMS&VERSION=1.1.1&REQUEST=GetMap&LAYERS=${pcnLayerName()}&STYLES=&SRS=EPSG:4326&BBOX=$bbox&WIDTH=512&HEIGHT=512&FORMAT=image/jpeg")
                val c = url.openConnection() as HttpURLConnection
                c.connectTimeout = 6000; c.readTimeout = 10000
                if (c.responseCode != 200 || c.contentType?.startsWith("image") != true) return null
                c.inputStream.use { it.readBytes() }
            } catch (_: Exception) { null }
        }

        /** True for an empty tile (all white / all black / transparent), i.e. no survey there. */
        private fun blank(b: Bitmap): Boolean {
            var lit = 0
            for (i in 0 until 8) for (j in 0 until 8) {
                val px = b.getPixel((b.width - 1) * i / 7, (b.height - 1) * j / 7)
                val a = Color.alpha(px); val sum = Color.red(px) + Color.green(px) + Color.blue(px)
                if (a > 200 && sum in 30..720) lit++
            }
            return lit < 6
        }

        /** 16-bit pixels: a 512 px tile is 0.5 MB instead of 1 MB (the phone ran out of memory with ~300 of them) */
        private fun SAT_OPTS() = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }

        private fun key(z: Int, tx: Int, ty: Int) = (z.toLong() shl 42) or (tx.toLong() shl 21) or ty.toLong()

        private fun fetch(z: Int, tx: Int, ty: Int, done: () -> Unit) {
            val k = key(z, tx, ty)
            val want = synchronized(cache) {
                if (cache.containsKey(k) || busy.contains(k)) false
                else if (System.currentTimeMillis() - (failedAt[k] ?: 0L) < 60_000L) false
                else { busy.add(k); true }
            }
            if (!want) return
            pool.execute {
                try {
                    val now0 = System.currentTimeMillis()
                    val stale = synchronized(cache) { now0 - (wantedAt[k] ?: 0L) > 2500L && (pinnedUntil[k] ?: 0L) < now0 }
                    if (stale) return@execute        // scrolled away before its turn: skip (finally frees it)
                    var bmp: Bitmap? = null
                    // 0) MapTiler satellite (sharp, current imagery) when a key was built in
                    val mk = com.blazebaal.venice.BuildConfig.MAPTILER_KEY
                    if (mk.isNotEmpty() && !mtDead) {
                        val fm = dir?.let { java.io.File(it, "mt_${z}_${tx}_$ty.jpg") }
                        bmp = if (fm != null && fm.length() > 0) BitmapFactory.decodeFile(fm.path, SAT_OPTS()) else null
                        if (bmp == null) {
                            try {
                                val c = URL("https://api.maptiler.com/tiles/satellite-v2/$z/$tx/$ty.jpg?key=$mk").openConnection() as HttpURLConnection
                                c.connectTimeout = 6000; c.readTimeout = 8000
                                if (c.responseCode == 200) {
                                    val bytes = c.inputStream.use { it.readBytes() }
                                    bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, SAT_OPTS())
                                    if (bmp != null && fm != null) try { fm.writeBytes(bytes) } catch (_: Exception) {}
                                    mtFails = 0
                                } else if (c.responseCode == 401 || c.responseCode == 403 || c.responseCode == 429) { if (++mtFails >= 3) mtDead = true }
                            } catch (_: Exception) { }
                        }
                    }
                    // 1) Italian national orthophotos (Geoportale Nazionale / AGEA): real aerial photos, no clouds
                    if (bmp == null && !pcnDead && com.blazebaal.venice.BuildConfig.MAPTILER_KEY.isEmpty()) {
                        val fp = dir?.let { java.io.File(it, "pcn_${z}_${tx}_$ty.jpg") }
                        bmp = if (fp != null && fp.length() > 0) BitmapFactory.decodeFile(fp.path, SAT_OPTS()) else null
                        if (bmp == null) {
                            val bytes = pcnTile(z, tx, ty)
                            if (bytes != null) {
                                bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, SAT_OPTS())
                                if (bmp != null && fp != null) try { fp.writeBytes(bytes) } catch (_: Exception) {}
                            }
                            if (bmp != null && blank(bmp)) { bmp = null; fp?.delete() }   // outside the survey: white/empty
                            if (bmp != null) pcnFails = 0 else if (bytes == null && ++pcnFails >= 4) pcnDead = true
                        }
                    }
                    // 2) Esri World Imagery as fallback
                    if (bmp == null) {
                        val f = dir?.let { java.io.File(it, "sat_${z}_${tx}_$ty.jpg") }
                        bmp = if (f != null && f.length() > 0) BitmapFactory.decodeFile(f.path, SAT_OPTS()) else null
                        if (bmp == null) {
                            val url = URL("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$z/$ty/$tx")
                            val conn = url.openConnection() as HttpURLConnection
                            conn.connectTimeout = 6000; conn.readTimeout = 8000
                            conn.setRequestProperty("User-Agent", "GTACTV/1.0 (Venice boat game; github.com/blazebaal104/venice-game)")
                            val bytes = conn.inputStream.use { it.readBytes() }
                            bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, SAT_OPTS())
                            if (bmp != null && f != null) try { f.writeBytes(bytes) } catch (_: Exception) {}
                        }
                    }
                    if (bmp != null) { if (bmp.width >= 512) bigTiles = true; put(k, bmp); dataVersion++ }
                    else synchronized(cache) { failedAt[k] = System.currentTimeMillis() }
                } catch (_: Throwable) {
                    synchronized(cache) { failedAt[k] = System.currentTimeMillis() }
                } finally {
                    synchronized(cache) { busy.remove(k) }
                    done()
                }
            }
        }

        /** Loads the tiles for the zoom the screen needs, plus a coarser level two steps up that
         *  stays on screen while the sharp tiles arrive (so zooming never shows a hole). */
        fun prefetch(x0: Float, y0: Float, x1: Float, y1: Float, pxPerM: Float, pin: Boolean, done: () -> Unit) {
            val z = fitZoom(x0, y0, x1, y1, pxPerM)
            val now = System.currentTimeMillis()
            val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
            // LIFO pool: submit the sharp level far-to-near, then the coarse one, so the coarse
            // backdrop lands first and the sharp tiles fill in from the centre outwards
            for (zz in intArrayOf(z, maxOf(11, z - 2))) {
                val r = tileRange(tight(x0, x0, x1), tight(y0, y0, y1), tight(x1, x0, x1), tight(y1, y0, y1), zz)
                if ((r[2] - r[0] + 1).toLong() * (r[3] - r[1] + 1) > 230) continue
                val list = ArrayList<IntArray>()
                for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
                    val k = key(zz, tx, ty)
                    synchronized(cache) { wantedAt[k] = now; if (pin) pinnedUntil[k] = now + 120_000L }
                    val tr = tileRect(zz, tx, ty)
                    val dx = (tr[0] + tr[2]) / 2 - cx; val dy = (tr[1] + tr[3]) / 2 - cy
                    list.add(intArrayOf(tx, ty, (dx * dx + dy * dy).toInt()))
                }
                list.sortByDescending { it[2] }
                for (t in list) fetch(zz, t[0], t[1], done)
            }
            if (wantedAt.size > 4000) synchronized(cache) { wantedAt.entries.removeIf { now - it.value > 10_000L }; pinnedUntil.entries.removeIf { it.value < now } }
        }

        fun draw(ink: Ink, x0: Float, y0: Float, x1: Float, y1: Float, pxPerM: Float) {
            val z = fitZoom(x0, y0, x1, y1, pxPerM)
            val r = tileRange(tight(x0, x0, x1), tight(y0, y0, y1), tight(x1, x0, x1), tight(y1, y0, y1), z)
            val dst = RectF(); val src = Rect()
            for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
                val tr = tileRect(z, tx, ty)
                dst.set(tr[0], -tr[3], tr[2], -tr[1])
                var drawn = false
                // exact tile, otherwise a blurrier parent tile (up to 3 levels coarser)
                for (d in 0..3) {
                    val zz = z - d; if (zz < 11) break
                    val bmp = synchronized(cache) { cache[key(zz, tx shr d, ty shr d)] } ?: continue
                    if (bmp.isRecycled) continue
                    if (d == 0) ink.c.drawBitmap(bmp, null, dst, ink.bmp)
                    else {
                        val w = bmp.width shr d; val h = bmp.height shr d
                        if (w < 1 || h < 1) continue
                        val sx = (tx and ((1 shl d) - 1)) * w; val sy = (ty and ((1 shl d) - 1)) * h
                        src.set(sx, sy, sx + w, sy + h)
                        ink.c.drawBitmap(bmp, src, dst, ink.bmp)
                    }
                    drawn = true; break
                }
                if (drawn) continue
                // no parent either (zooming out over freshly seen ground): the four sharper children, if loaded
                val zc = z + 1; if (zc > 19) continue
                for (cy in 0..1) for (cx in 0..1) {
                    val bmp = synchronized(cache) { cache[key(zc, tx * 2 + cx, ty * 2 + cy)] } ?: continue
                    if (bmp.isRecycled) continue
                    val ctr = tileRect(zc, tx * 2 + cx, ty * 2 + cy)
                    dst.set(ctr[0], -ctr[3], ctr[2], -ctr[1]); ink.c.drawBitmap(bmp, null, dst, ink.bmp)
                }
            }
        }
    }
}
