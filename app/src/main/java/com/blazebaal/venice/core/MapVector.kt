// Vector geometry for the minimap / full-screen map: the game's own world, drawn as paths at any zoom.
//
// Why not a picture: the old map was two fixed-resolution images (minimap.png at 3 m/px and a
// satellite-style map_aerial.jpg at 1.5 m/px over the historic centre only). Zooming blurred, and
// everything the west-Venice rebuild added in 3D (rail throat, roads, parking, aprons, the People
// Mover, the Liberta decks) was missing from the pictures, so Ferrovia read as empty beige next to
// Google Maps. This file turns the same data the 3D world is built from into vector rings/lines in
// world metres; the UI strokes/fills them scaled by the current zoom, so resolution is infinite,
// it works offline and it costs nothing. No Google/OSM/Esri tiles are baked in (see
// docs/minimap-vector.md for the licence evaluation and the optional online satellite underlay).
//
// Sources, all already in the game:
//  - venice.map tiles: ground-class mask (after WestOverlay.applyGround, so asphalt / concrete /
//    ballast / parking in the west), marsh coverage, coastline walls, building footprints+heights,
//    bridges, piers, trees.
//  - WestData (OSM, ODbL): road / rail / tram / People Mover centrelines with widths, parking /
//    apron / platform polygons, building classification (WestOverlay.classify).
//  - Hand footprints for hero meshes that replace generic buildings (Santa Lucia station,
//    Tronchetto garage), mirrored from tools/procedural/ferrovia.py and west_hero.py.
// Pure Kotlin (no Android): the JVM preview tool (tools/west/MinimapPreview.kt) renders the exact
// same geometry the phone draws, which is how the zoom levels are verified.
package com.blazebaal.venice.core

import kotlin.math.*

/** ARGB palette shared by the Android canvas and the JVM preview. Satellite-ish, but map-legible. */
object MapPalette {
    const val WATER = 0xFF1D4F57.toInt()
    const val WATER_DEEP = 0xFF17424B.toInt()
    // ground classes: 1 paving, 2 green, 3 sand, 4 asphalt, 5 concrete, 6 ballast, 7 parking, 8 marsh
    val GROUND = intArrayOf(
        0, 0xFFD8CDB8.toInt(), 0xFF7D9A5C.toInt(), 0xFFE6D6A4.toInt(), 0xFF4A4D52.toInt(),
        0xFFB9B4A8.toInt(), 0xFF8A7F72.toInt(), 0xFF6A6E73.toInt(), 0xFF6F8762.toInt())
    const val COAST = 0xFF8A7A5F.toInt()
    const val ROAD_CASING = 0xFF2E3136.toInt()
    const val ROAD = 0xFF55585E.toInt()
    const val ROAD_MARK = 0xFFF2EFE4.toInt()
    const val RAIL_BED = 0xFF7D7264.toInt()
    const val SLEEPER = 0xFF4C4238.toInt()
    const val RAIL_STEEL = 0xFFD8DEE2.toInt()
    const val MOVER_DECK = 0xFFCFD4D8.toInt()
    const val MOVER_LINE = 0xFF7E8891.toInt()
    const val BRIDGE = 0xFFE8DFC8.toInt()
    const val BRIDGE_CASING = 0xFF9A8B6D.toInt()
    const val PIER = 0xFFA08B6E.toInt()
    const val TREE = 0xFF4E7340.toInt()
    const val SHADOW = 0x55000000
    // historic roofs (terracotta family, varied by building seed) + special kinds
    val ROOFS = intArrayOf(
        0xFFC06A44.toInt(), 0xFFB55F3C.toInt(), 0xFFCC7750.toInt(), 0xFFA85538.toInt(),
        0xFFC97B55.toInt(), 0xFFB96848.toInt(), 0xFFD0835C.toInt(), 0xFF9E5A40.toInt())
    const val ROOF_CHURCH = 0xFF8E7B68.toInt()      // kind 2
    const val ROOF_PUBLIC = 0xFFB09A7C.toInt()      // kind 3
    const val ROOF_SHED = 0xFF9AA0A2.toInt()        // kind 4 (thin / industrial in the converter)
    const val ROOF_PONTOON = 0xFF7E8B8F.toInt()     // kind 5
    const val ROOF_TOWER = 0xFFA66A4A.toInt()       // kind 6 campanile
    const val ROOF_OUTLINE = 0xFF7A4630.toInt()
    // west industrial classes (WestOverlay.B_*)
    val WEST_ROOFS = intArrayOf(
        0, 0xFFC4C8CA.toInt(), 0xFFD8D2C4.toInt(), 0xFFCBB9A4.toInt(), 0xFF8F959A.toInt(), 0xFFE3DCCB.toInt())
    const val STATION_ROOF = 0xFFE3DCCB.toInt()
    const val GARAGE_DECK = 0xFF8F959A.toInt()
}

object MapVector {
    /** one building footprint in world metres; rings = outer + holes, xy interleaved */
    class B(val kind: Int, val height: Float, val seed: Int, val westClass: Int,
            val ringSizes: IntArray, val xy: FloatArray) {
        val cx: Float; val cy: Float; val area: Float
        init {
            var sx = 0f; var sy = 0f; var a = 0f; val n = ringSizes[0]
            for (i in 0 until n) {
                val j = (i + 1) % n
                sx += xy[i * 2]; sy += xy[i * 2 + 1]
                a += xy[i * 2] * xy[j * 2 + 1] - xy[j * 2] * xy[i * 2 + 1]
            }
            cx = sx / n; cy = sy / n; area = abs(a) / 2f
        }
        fun roof(): Int {
            if (westClass != WestOverlay.B_HISTORIC) return MapPalette.WEST_ROOFS[westClass]
            return when (kind) {
                2 -> MapPalette.ROOF_CHURCH; 3 -> MapPalette.ROOF_PUBLIC; 4 -> MapPalette.ROOF_SHED
                5 -> MapPalette.ROOF_PONTOON; 6 -> MapPalette.ROOF_TOWER
                else -> MapPalette.ROOFS[abs(seed) % MapPalette.ROOFS.size]
            }
        }
    }

    class TileVec(
        val tx: Int, val ty: Int,
        /** ground rings per class 1..8 (world metres, closed, even-odd fill) */
        val ground: Array<List<FloatArray>>,
        val buildings: List<B>,
        val bridges: List<LineData>,      // xy tile-local, add (ox, oy)
        val piers: List<LineData>,
        val pierPolys: List<FloatArray>,  // world metres
        val walls: List<FloatArray>,      // coastline, tile-local
        val trees: FloatArray,            // world metres xy
        val ox: Float, val oy: Float,
    )

    /** Build the vector tile from venice.map. Applies the west ground overlay exactly like the 3D
     *  world does (WorldMap.tile), so the map and the world cannot drift apart. */
    fun tile(map: MapData, tx: Int, ty: Int): TileVec? {
        val t = map.load(tx, ty) ?: return null
        WestOverlay.applyGround(t)
        val ground = Array(9) { c -> if (c == 0) emptyList() else contours(t, c) }
        val buildings = t.buildings.map { b ->
            val xy = FloatArray(b.xy.size)
            for (i in b.xy.indices step 2) { xy[i] = b.xy[i] + t.ox; xy[i + 1] = b.xy[i + 1] + t.oy }
            // centroid/area for classification, from the outer ring
            var sx = 0f; var sy = 0f; var a = 0f; val n = b.ringSizes[0]
            for (i in 0 until n) {
                val j = (i + 1) % n
                sx += xy[i * 2]; sy += xy[i * 2 + 1]
                a += xy[i * 2] * xy[j * 2 + 1] - xy[j * 2] * xy[i * 2 + 1]
            }
            val wc = WestOverlay.classify(sx / n, sy / n, abs(a) / 2f, b.height)
            B(b.kind, b.height, b.seed, wc, b.ringSizes, xy)
        }
        val pierPolys = t.pierPolys.map { p ->
            FloatArray(p.xy.size) { i -> p.xy[i] + if (i % 2 == 0) t.ox else t.oy }
        }
        val trees = ArrayList<Float>()
        for (p in t.points) if (p.type == Feature.TREE) { trees.add(p.x + t.ox); trees.add(p.y + t.oy) }
        return TileVec(tx, ty, ground, buildings, t.bridges, t.piers, pierPolys, t.walls,
            trees.toFloatArray(), t.ox, t.oy)
    }

    // ------------------------------------------------------------------ ground contours
    /** Marching-squares rings for one ground class. The class mask is 1 m samples; the rings are
     *  true polygons (chamfered at sample midpoints, simplified), so zooming stays crisp - the
     *  only quantisation left is the 1 m source data itself, same as the 3D ground. */
    private fun contours(t: TileData, cls: Int): List<FloatArray> {
        val clsArr = t.cls ?: return emptyList()
        val marsh = t.marsh
        fun inside(i: Int, j: Int): Boolean {
            if (i < 0 || j < 0 || i >= MASK_N || j >= MASK_N) return false
            val k = j * MASK_N + i
            return if (cls == 8) clsArr[k].toInt() == 0 && marsh != null && (marsh[k].toInt() and 0xff) > 110
            else clsArr[k].toInt() == cls
        }
        // segments between edge midpoints of each sample cell; endpoints keyed on a half-metre grid
        // sample (i, j) sits at local (i-0.5, j-0.5); cell corners are samples, edges between them.
        val segs = ArrayList<IntArray>()   // x0,y0,x1,y1 in half-metres, local + 1 m offset to stay >= 0
        fun key(x: Int, y: Int) = (x shl 16) or y
        fun addSeg(ax: Int, ay: Int, bx: Int, by: Int) { segs.add(intArrayOf(ax, ay, bx, by)) }
        for (j in -1 until MASK_N) for (i in -1 until MASK_N) {
            val a = inside(i, j); val b = inside(i + 1, j); val c = inside(i + 1, j + 1); val d = inside(i, j + 1)
            val code = (if (a) 1 else 0) or (if (b) 2 else 0) or (if (c) 4 else 0) or (if (d) 8 else 0)
            if (code == 0 || code == 15) continue
            // edge midpoints in half-metres: sample (i,j) centre = (2i-1, 2j-1); +2 offset
            val bx = 2 * i + 2; val by = 2 * j + 1        // bottom edge (a-b): x mid, y of a
            val rx = 2 * i + 3; val ry = 2 * j + 2        // right edge (b-c)
            val tx2 = 2 * i + 2; val ty2 = 2 * j + 3      // top edge (d-c)
            val lx = 2 * i + 1; val ly = 2 * j + 2        // left edge (a-d)
            when (code) {
                1, 14 -> addSeg(bx, by, lx, ly)
                2, 13 -> addSeg(rx, ry, bx, by)
                4, 11 -> addSeg(tx2, ty2, rx, ry)
                8, 7 -> addSeg(lx, ly, tx2, ty2)
                3, 12 -> addSeg(rx, ry, lx, ly)
                6, 9 -> addSeg(tx2, ty2, bx, by)
                5 -> { addSeg(bx, by, rx, ry); addSeg(tx2, ty2, lx, ly) }
                10 -> { addSeg(lx, ly, bx, by); addSeg(rx, ry, tx2, ty2) }
            }
        }
        if (segs.isEmpty()) return emptyList()
        // chain segments into rings (undirected: walk from either end)
        val byPoint = HashMap<Int, ArrayList<Int>>()
        for ((idx, s) in segs.withIndex()) {
            byPoint.getOrPut(key(s[0], s[1])) { ArrayList() }.add(idx)
            byPoint.getOrPut(key(s[2], s[3])) { ArrayList() }.add(idx)
        }
        val used = BooleanArray(segs.size)
        val rings = ArrayList<FloatArray>()
        for (start in segs.indices) {
            if (used[start]) continue
            val pts = ArrayList<Int>()
            var cur = start; var px = segs[cur][0]; var py = segs[cur][1]
            pts.add(px); pts.add(py)
            while (true) {
                used[cur] = true
                val s = segs[cur]
                val nx = if (s[0] == px && s[1] == py) s[2] else s[0]
                val ny = if (s[0] == px && s[1] == py) s[3] else s[1]
                px = nx; py = ny
                if (px == pts[0] && py == pts[1]) break
                pts.add(px); pts.add(py)
                val next = byPoint[key(px, py)]?.firstOrNull { !used[it] } ?: break
                cur = next
            }
            if (pts.size < 6) continue
            // half-metres -> world metres (undo the +2 offset: local = (h-2)/2)
            val ring = FloatArray(pts.size) { i ->
                (pts[i] - 2) / 2f + if (i % 2 == 0) t.ox else t.oy
            }
            simplify(ring, 0.30f)?.let { rings.add(it) }
        }
        return rings
    }

    /** Douglas-Peucker on a closed ring (kept closed). Returns null for degenerate rings. */
    private fun simplify(ring: FloatArray, tol: Float): FloatArray? {
        val n = ring.size / 2
        if (n < 3) return null
        if (n <= 4) return ring
        val keep = BooleanArray(n); keep[0] = true
        // split the ring at the point farthest from point 0, simplify both chains
        var far = 0; var farD = -1f
        for (i in 1 until n) {
            val d = hypot(ring[i * 2] - ring[0], ring[i * 2 + 1] - ring[1])
            if (d > farD) { farD = d; far = i }
        }
        keep[far] = true
        fun chain(a0: Int, b0: Int, step: Int) {
            val stack = ArrayDeque<IntArray>(); stack.add(intArrayOf(a0, b0))
            while (stack.isNotEmpty()) {
                val (a, b) = stack.removeLast()
                val ax = ring[a * 2]; val ay = ring[a * 2 + 1]
                val dx = ring[b * 2] - ax; val dy = ring[b * 2 + 1] - ay
                val len = hypot(dx, dy)
                var md = 0f; var mi = -1; var i = a
                while (i != b) {
                    i = (i + step + n) % n
                    if (i == b) break
                    val d = if (len < 1e-6f) hypot(ring[i * 2] - ax, ring[i * 2 + 1] - ay)
                    else abs(dy * (ring[i * 2] - ax) - dx * (ring[i * 2 + 1] - ay)) / len
                    if (d > md) { md = d; mi = i }
                }
                if (md > tol && mi >= 0) { keep[mi] = true; stack.add(intArrayOf(a, mi)); stack.add(intArrayOf(mi, b)) }
            }
        }
        chain(0, far, 1); chain(far, 0, 1)
        val out = ArrayList<Float>()
        for (i in 0 until n) if (keep[i]) { out.add(ring[i * 2]); out.add(ring[i * 2 + 1]) }
        return if (out.size >= 6) out.toFloatArray() else null
    }

    // ------------------------------------------------------------------ hero footprints
    /** Santa Lucia station footprint (OSM polygon from tools/procedural/ferrovia.py FOOT). The hero
     *  mesh replaces the generic building, so without this the station is a hole in the map. */
    val STATION = floatArrayOf(
        -1418.3f, 756.2f, -1360.1f, 828.9f, -1395.1f, 856.7f, -1469.7f, 763.7f, -1460.3f, 756.2f,
        -1456.9f, 760.4f, -1451.1f, 755.7f, -1427.3f, 736.3f, -1414.0f, 752.8f)
    /** Tronchetto garage deck: centre (-2239, 952), rot -31 deg, 140 x 53 m (west_hero.py). */
    val GARAGE: FloatArray = run {
        val cx = -2239f; val cy = 952f; val a = Math.toRadians(-31.0)
        val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val out = FloatArray(8)
        val corners = arrayOf(floatArrayOf(-70f, -26.5f), floatArrayOf(70f, -26.5f),
            floatArrayOf(70f, 26.5f), floatArrayOf(-70f, 26.5f))
        for ((i, p) in corners.withIndex()) {
            out[i * 2] = cx + p[0] * c - p[1] * s; out[i * 2 + 1] = cy + p[0] * s + p[1] * c
        }
        out
    }
    const val GARAGE_ROT = -31f

    /** People Mover station canopies (39 x 5.8 m slabs, west_hero.py people_mover stations):
     *  Tronchetto, Marittima, Piazzale Roma - centres on the guideway line. */
    val MOVER_STATIONS = arrayOf(
        floatArrayOf(-2154f, 906f, -57f), floatArrayOf(-1949f, 651f, -40f), floatArrayOf(-1855f, 565f, -63f))
}
