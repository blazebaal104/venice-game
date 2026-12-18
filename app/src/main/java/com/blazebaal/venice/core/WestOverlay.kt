// West Venice overlay: Tronchetto, the cruise port, Piazzale Roma and the Santa Lucia rail throat.
//
// The map converter never read highway / railway / parking / landuse, and its ground classes are only
// water / land / green / sand / marsh, so this whole industrial quarter used to render as masegni
// paving with palazzo facades. The missing data is baked from OpenStreetMap into WestData (see
// tools/west/make_west_overlay.py) and applied here, gated to the west zones so the historic centre
// is untouched:
//  - applyGround: new ground classes rasterised into the tile's class mask
//    (4 asphalt, 5 concrete apron, 6 rail ballast, 7 parking) - shaded in Shaders GROUND_FS
//  - buildDetail: road markings, rails + sleepers, parking bays and parked cars/buses, catenary
//    and lighting masts, containers, quay trees (generic/detail/veg meshes)
//  - classify: which buildings are warehouses / terminals / modern slabs / parking decks / the
//    station, for CityMesher's industrial facades (Phase C)
// The hero structures are NOT built here: Ponte della Liberta road+rail decks, the People Mover
// guideway/stations, the Tronchetto garage, P.le Roma ramps, the Santa Lucia throat fan and the
// cruise aprons are hand-built landmark chunks (tools/procedural/west_hero.py -> landmarks/west_*).
// This overlay only paints the ground under them and fills the lots they do not cover; where the
// two overlap, buildDetail suppresses its own copy (see HERO_LOTS / inThroat / inCauseway below)
// so nothing is drawn twice.
// Pure Kotlin, like CityMesher: the baker, the game, the editor and the preview all share it.
package com.blazebaal.venice.core

import kotlin.math.*

object WestOverlay {
    // ground classes (cls mask values; 0 water, 1 paving, 2 green, 3 sand are the converter's)
    const val CLS_ASPHALT = 4; const val CLS_CONCRETE = 5; const val CLS_BALLAST = 6; const val CLS_PARKING = 7
    const val CLS_FONDAMENTA = 8   // pale masegni quay paving (Questura apron; build273 slab fix)
    // building classes
    const val B_HISTORIC = 0; const val B_WAREHOUSE = 1; const val B_TERMINAL = 2
    const val B_SLAB = 3; const val B_DECK = 4; const val B_STATION = 5

    // Tronchetto + cruise piers + Santa Marta port (west of the basin), and the Piazzale Roma /
    // Questura / Santa Lucia throat wedge. East of B is historic Santa Croce: not touched.
    private val ZONE_A = floatArrayOf(-2900f,-180f, -1820f,-180f, -1820f,1350f, -2900f,1350f)
    private val ZONE_B = floatArrayOf(-2050f,230f, -1620f,230f, -1560f,430f, -1500f,590f,
                                      -1390f,720f, -1310f,960f, -1280f,1400f, -2050f,1400f)

    private fun inPoly(poly: FloatArray, x: Float, y: Float): Boolean {
        var inside = false; var j = poly.size / 2 - 1
        for (i in 0 until poly.size / 2) {
            val xi = poly[i * 2]; val yi = poly[i * 2 + 1]; val xj = poly[j * 2]; val yj = poly[j * 2 + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }
    fun inWest(x: Float, y: Float) = inPoly(ZONE_A, x, y) || inPoly(ZONE_B, x, y)
    // People Mover guideway centreline (mirrored from tools/procedural/west_hero.py MOVER):
    // the asphalt road ribbon painted along/under it read as a road on the pavement from a
    // boat -- it is an elevated double bridge (guideway + suspended walkway), so parallel
    // road asphalt/markings in its corridor are suppressed (cross streets keep theirs).
    private val MOVER = floatArrayOf(-2400f,897f, -2337f,860f, -2306f,846f, -2176f,792f, -2168f,788f, -2161f,782f, -2074f,698f,
                                     -2058f,678f, -2040f,661f, -2016f,643f, -2000f,629f, -1987f,620f, -1976f,614f,
                                     -1898f,587f, -1885f,580f, -1715f,446f)
    private fun moverRibbon(x: Float, y: Float, dx: Float, dy: Float): Boolean {
        val dl = hypot(dx, dy); if (dl < 0.01f) return false
        var i = 0
        while (i + 3 < MOVER.size) {
            val ax = MOVER[i]; val ay = MOVER[i + 1]; val bx = MOVER[i + 2]; val by = MOVER[i + 3]
            val ex = bx - ax; val ey = by - ay; val el2 = ex * ex + ey * ey
            val u = if (el2 < 1e-6f) 0f else (((x - ax) * ex + (y - ay) * ey) / el2).coerceIn(0f, 1f)
            if (hypot(ax + ex * u - x, ay + ey * u - y) < 8f &&
                abs((dx * ex + dy * ey) / (dl * sqrt(el2))) > 0.65f) return true
            i += 2
        }
        return false
    }
    // Leftover road stub east of P.le Roma: the diagonal road/tram apron ran as asphalt
    // right to (and over) the canal quay south of the Questura. That end is fondamenta
    // pavement in reality, so road/tram asphalt + markings are suppressed inside it and
    // the base concrete shows instead; the road inland (west of the polygon) is untouched.
    private val STUB = floatArrayOf(-1680f,572f, -1638f,652f, -1592f,630f, -1545f,520f, -1520f,430f, -1600f,390f, -1660f,430f, -1665f,528f)
    private fun inStub(x: Float, y: Float) = inPoly(STUB, x, y)
    /** map rendering shares the 3D suppressions (stub / People Mover corridor) */
    fun roadSuppressed(x: Float, y: Float, dx: Float, dy: Float) =
        inStub(x, y) || moverRibbon(x, y, dx, dy)
    /** the Liberta causeway corridor, Venice end to beyond the map edge */
    fun inCauseway(x: Float, y: Float): Boolean {
        val ax = -1860f; val ay = 1145f; val dx = -2440f; val dy = 2035f
        val t = (((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
        return hypot(x - (ax + dx * t), y - (ay + dy * t)) < 95f
    }
    // Footprints of the hero chunks' own parked rows / coach aprons / container lines
    // (cx, cy, rotDeg, halfLen, halfWidth, mirrored from tools/procedural/west_hero.py car_rows /
    // coach / container placements). Inside these the hero mesh already has the cars, bay lines
    // and masts, so the overlay must not scatter a second set through them.
    private val HERO_LOTS = arrayOf(
        floatArrayOf(-2355f, 892f, -10f, 62f, 16f),   // Tronchetto south surface lot
        floatArrayOf(-2595f, 795f, 12f, 42f, 16f),    // Tronchetto south-west arm lot
        floatArrayOf(-2165f, 888f, -30f, 34f, 16f),   // Tronchetto east lot
        floatArrayOf(-2610f, 935f, 55f, 95f, 18f),    // Tronchetto west lot, full length incl. south blocks
        floatArrayOf(-2455f, 1030f, -25f, 40f, 13f),  // Tronchetto north apron rows
        floatArrayOf(-2239f, 952f, -31f, 78f, 32f),   // Tronchetto garage (also a landmarks.txt exclusion)
        floatArrayOf(-2635f, 1005f, 103f, 24f, 16f),  // Tronchetto west-quay container stack
        floatArrayOf(-1880f, 611f, 0f, 42f, 26f),     // P.le Roma coach apron
        floatArrayOf(-1888f, 545f, 8f, 50f, 16f),     // P.le Roma south car rows
        floatArrayOf(-1888f, 700f, 82f, 32f, 13f),    // P.le Roma north car rows
        floatArrayOf(-1965f, 610f, 80f, 28f, 13f),    // P.le Roma west car rows
        floatArrayOf(-2305f, 380f, 56f, 55f, 16f),    // cruise east-apron car rows
        floatArrayOf(-2380f, 220f, 56f, 45f, 16f),    // cruise south car rows
        floatArrayOf(-2185f, 605f, 56f, 45f, 16f),    // Marittima car rows
        floatArrayOf(-2065f, 330f, 56f, 37f, 13f),    // Santa Marta car rows
        floatArrayOf(-2230f, 494f, 56f, 38f, 12f),    // cruise coach rows
        floatArrayOf(-2490f, 150f, 56f, 24f, 16f),    // cruise container stack yard
        floatArrayOf(-2435f, 295f, 56f, 18f, 14f),    // cruise container stack yard
        floatArrayOf(-2708f, 902f, 55f, 40f, 16f),    // Tronchetto west-lot fill rows (QA3)
        floatArrayOf(-2672f, 828f, 55f, 38f, 16f),
        floatArrayOf(-2350f, 655f, 56f, 42f, 16f),    // cruise apron fill rows (QA3)
        floatArrayOf(-1995f, 470f, 56f, 34f, 14f),
        floatArrayOf(-2240f, 285f, 56f, 38f, 14f),
        floatArrayOf(-2720f, 800f, 55f, 34f, 16f),   // Tronchetto south-lot fill (QA4)
        floatArrayOf(-2700f, 760f, 55f, 30f, 16f),
        floatArrayOf(-2050f, 620f, 56f, 38f, 16f),   // cruise east-apron fill (QA4)
        floatArrayOf(-1980f, 520f, 56f, 36f, 16f),
        floatArrayOf(-2520f, 120f, 56f, 40f, 20f),   // cruise container yards (QA4 denser)
        floatArrayOf(-2465f, 268f, 56f, 34f, 18f),
        floatArrayOf(-2500f, 430f, 56f, 34f, 18f),
        floatArrayOf(-1545.6f, 847.9f, -33.7f, 115f, 89f),   // Santa Lucia platform field: no overlay cars/masts
        floatArrayOf(-1674.6f, 976.7f, -36.9f, 85f, 65f),    // Santa Lucia throat fan
        floatArrayOf(-1723f, 945f, 90f, 42f, 7f),     // Ferrovia B: HZ shed east-quay parking row
        floatArrayOf(-1777f, 972f, 90f, 14f, 9f),     // Ferrovia B: DLF courtyard rows
        floatArrayOf(-1800f, 902f, 0f, 18f, 9f),      // Ferrovia B: DLF south lot
        floatArrayOf(-1718f, 896f, 0f, 15f, 7f))      // Ferrovia B: Rio Torate north-bank row
    /** the hero chunks' hand-placed lighting masts; no second grid mast within 20 m of one */
    private val HERO_MASTS = arrayOf(
        floatArrayOf(-2450f, 895f), floatArrayOf(-2320f, 885f), floatArrayOf(-2200f, 870f),
        floatArrayOf(-2560f, 990f), floatArrayOf(-2420f, 1020f), floatArrayOf(-2620f, 820f), floatArrayOf(-1875f, 640f),
        floatArrayOf(-1800f, 600f), floatArrayOf(-1735f, 620f), floatArrayOf(-1895f, 745f),
        floatArrayOf(-2285f, 360f), floatArrayOf(-2205f, 520f), floatArrayOf(-2360f, 235f),
        floatArrayOf(-2135f, 635f), floatArrayOf(-2405f, 145f))
    /** inside a hero chunk's own parking/props footprint (world metres) */
    fun inHeroLot(x: Float, y: Float): Boolean {
        for (r in HERO_LOTS) {
            val a = Math.toRadians(r[2].toDouble()); val c = cos(a).toFloat(); val sn = sin(a).toFloat()
            val dx = x - r[0]; val dy = y - r[1]
            if (abs(dx * c + dy * sn) <= r[3] && abs(-dx * sn + dy * c) <= r[4]) return true
        }
        return false
    }
    /** the Santa Lucia station + throat the hero chunk builds (25 tracks, platforms, sawtooth
     *  canopies, trains, buffers, Sala Blu wing): the overlay's ground-level OSM
     *  rails/sleepers/catenary would duplicate it and poke through. Three oriented rects
     *  (cx, cy, rotDeg, halfLen, halfWidth) mirrored from tools/procedural/west_hero.py
     *  rail_throat: platform field, throat fan, east yard sidings. The throat rect stops
     *  short of the Santa Croce buildings SW of the fan. */
    private val THROAT_RECTS = arrayOf(
        floatArrayOf(-1545.6f, 847.9f, -33.7f, 115f, 89f),   // platform field s240..470, off -98..80
        floatArrayOf(-1674.6f, 976.7f, -36.9f, 85f, 65f),    // throat fan s90..260, off -48..82
        floatArrayOf(-1601.9f, 1020.8f, -37.9f, 85f, 20f))   // east yard sidings s120..290, off 76..116
    fun inThroat(x: Float, y: Float): Boolean {
        for (r in THROAT_RECTS) {
            val a = Math.toRadians(r[2].toDouble()); val c = cos(a).toFloat(); val sn = sin(a).toFloat()
            val dx = x - r[0]; val dy = y - r[1]
            if (abs(dx * c + dy * sn) <= r[3] && abs(-dx * sn + dy * c) <= r[4]) return true
        }
        return false
    }
    private fun tileInWest(t: TileData) =
        inWest(t.ox + 128f, t.oy + 128f) || inWest(t.ox, t.oy) || inWest(t.ox + 256f, t.oy) ||
        inWest(t.ox, t.oy + 256f) || inWest(t.ox + 256f, t.oy + 256f) ||
        inThroat(t.ox + 128f, t.oy + 128f) || inThroat(t.ox, t.oy) || inThroat(t.ox + 256f, t.oy + 256f)

    // ------------------------------------------------------------------ packed data
    class Rec(val kind: Int, val width: Float, val xy: FloatArray) {
        var minX = 1e9f; var minY = 1e9f; var maxX = -1e9f; var maxY = -1e9f
        init { var i = 0; while (i < xy.size) { minX = min(minX, xy[i]); maxX = max(maxX, xy[i]); minY = min(minY, xy[i + 1]); maxY = max(maxY, xy[i + 1]); i += 2 } }
        fun hits(x0: Float, y0: Float, x1: Float, y1: Float) = maxX >= x0 && minX <= x1 && maxY >= y0 && minY <= y1
    }
    private fun decodeInts(s: String): IntArray {
        val out = IntArray(s.length); var n = 0; var z = 0; var sh = 0
        for (ch in s) {
            val c = when (ch) { in 'A'..'Z' -> ch - 'A'; in 'a'..'z' -> ch - 'a' + 26; in '0'..'9' -> ch - '0' + 52; '+' -> 62; else -> 63 }
            z = z or ((c and 31) shl sh); sh += 5
            if (c and 32 == 0) { out[n++] = if (z % 2 == 0) z / 2 else -(z + 1) / 2; z = 0; sh = 0 }
        }
        return out.copyOf(n)
    }
    private fun decodeGeom(s: String): List<Rec> {
        val v = decodeInts(s); val out = ArrayList<Rec>(v[0]); var i = 1
        repeat(v[0]) {
            val kind = v[i]; val w = v[i + 1] / 10f; val n = v[i + 2]; i += 3
            val xy = FloatArray(n * 2); var x = 0; var y = 0
            for (k in 0 until n) { x += v[i]; y += v[i + 1]; i += 2; xy[k * 2] = x / 10f; xy[k * 2 + 1] = y / 10f }
            out.add(Rec(kind, w, xy))
        }
        return out
    }
    /** OSM centrelines for the vector map: 0 road 1 rail 2 tram 3 people mover 4 path */
    val lines: List<Rec> by lazy { decodeGeom(WestData.LINES) }   // 0 road 1 rail 2 tram 3 people mover 4 path
    /** OSM area polygons for the vector map: 0 parking 1 concrete 2 ballast 3 asphalt */
    val polys: List<Rec> by lazy { decodeGeom(WestData.POLYS) }   // 0 parking 1 concrete 2 ballast 3 asphalt
    private val specials: IntArray by lazy { decodeInts(WestData.SPECIALS) } // kind, cx, cy, r (dm)

    private fun rnd(seed: Int, k: Int): Float { var h = seed * 374761393 + k * 668265263; h = (h xor (h ushr 13)) * 1274126177; return ((h xor (h ushr 16)) and 0xffff) / 65535f }

    // ------------------------------------------------------------------ building classification (Phase C)
    /** Industrial class of a building whose footprint centroid is (cx, cy) world metres. OSM building
     *  types (terminal / industrial / multi-storey parking / church...) win; otherwise zone + size.
     *  Small buildings in the Piazzale Roma transition wedge keep their historic facades. */
    fun classify(cx: Float, cy: Float, area: Float, height: Float): Int {
        if (!inWest(cx, cy)) return B_HISTORIC
        var best = 0; var bestD = 1e9f
        var i = 1
        while (i + 3 < specials.size) {
            val kind = specials[i]; val sx = specials[i + 1] / 10f; val sy = specials[i + 2] / 10f; val r = specials[i + 3] / 10f
            val d = hypot(cx - sx, cy - sy)
            if (d < r && d < bestD) { bestD = d; best = kind }
            i += 4
        }
        if (best == 9) return B_HISTORIC                       // a church in the zone (Sant'Andrea, Nome di Gesu)
        // Autorimessa Comunale and its P.le Roma annexes: one parking-deck identity. The annex
        // slabs classified B_SLAB read zebra-black / salmon next to the deck (QA2).
        if (cx in -1900f..-1600f && cy in 380f..700f && area >= 240f) return B_DECK
        if (best != 0 && (best != B_SLAB || area >= 500f)) return best
        return if (inPoly(ZONE_A, cx, cy)) {
            when { area >= 450f -> B_WAREHOUSE; area >= 40f -> B_WAREHOUSE; else -> B_HISTORIC }
        } else {
            when { area >= 2600f -> B_SLAB; area >= 900f -> B_SLAB; else -> B_HISTORIC }
        }
    }

    // ------------------------------------------------------------------ ground classes
    /** Rasterise asphalt / concrete / ballast / parking into the tile's class mask. Idempotent.
     *  Only hard land is repainted; green and sand survive except under roads, rails and parking. */
    fun applyGround(t: TileData) {
        val cls = t.cls ?: return; val hard = t.hard ?: return
        if (!tileInWest(t)) return
        fun cell(i: Int, j: Int) = j * MASK_N + i
        // base: the port and the terminal quarter are concrete aprons, not masegni
        for (j in 0 until MASK_N) for (i in 0 until MASK_N) {
            val k = cell(i, j)
            if ((hard[k].toInt() and 0xff) < 100 || cls[k].toInt() != 1) continue
            if (inWest(t.ox + i - 0.5f, t.oy + j - 0.5f)) cls[k] = CLS_CONCRETE.toByte()
        }
        fun fillPoly(rec: Rec, value: Int, overGreen: Boolean) {
            val i0 = max(0, floor(rec.minX - t.ox).toInt()); val i1 = min(MASK_N - 1, ceil(rec.maxX - t.ox).toInt() + 1)
            val j0 = max(0, floor(rec.minY - t.oy).toInt()); val j1 = min(MASK_N - 1, ceil(rec.maxY - t.oy).toInt() + 1)
            for (j in j0..j1) for (i in i0..i1) {
                val k = cell(i, j); val c = cls[k].toInt()
                if ((hard[k].toInt() and 0xff) < 100 || c == 3 || (c == 2 && !overGreen)) continue
                val x = t.ox + i - 0.5f; val y = t.oy + j - 0.5f
                if (value == CLS_ASPHALT && inStub(x, y)) continue
                if (inWest(x, y) && inPoly(rec.xy, x, y)) cls[k] = value.toByte()
            }
        }
        fun stroke(rec: Rec, value: Int, overGreen: Boolean) {
            val hw = rec.width / 2
            for (s in 0 until rec.xy.size / 2 - 1) {
                val ax = rec.xy[s * 2]; val ay = rec.xy[s * 2 + 1]; val bx = rec.xy[s * 2 + 2]; val by = rec.xy[s * 2 + 3]
                if (!inWest((ax + bx) / 2, (ay + by) / 2) && !inCauseway((ax + bx) / 2, (ay + by) / 2)) continue
                if (value == CLS_ASPHALT && roadSuppressed((ax + bx) / 2, (ay + by) / 2, bx - ax, by - ay)) continue
                val i0 = max(0, floor(min(ax, bx) - hw - t.ox).toInt()); val i1 = min(MASK_N - 1, ceil(max(ax, bx) + hw - t.ox).toInt() + 1)
                val j0 = max(0, floor(min(ay, by) - hw - t.oy).toInt()); val j1 = min(MASK_N - 1, ceil(max(ay, by) + hw - t.oy).toInt() + 1)
                val dx = bx - ax; val dy = by - ay; val l2 = dx * dx + dy * dy
                for (j in j0..j1) for (i in i0..i1) {
                    val k = cell(i, j); val c = cls[k].toInt()
                    if ((hard[k].toInt() and 0xff) < 100 || c == 3 || (c == 2 && !overGreen)) continue
                    val x = t.ox + i - 0.5f; val y = t.oy + j - 0.5f
                    val u = if (l2 < 1e-6f) 0f else (((x - ax) * dx + (y - ay) * dy) / l2).coerceIn(0f, 1f)
                    if (hypot(ax + dx * u - x, ay + dy * u - y) < hw) cls[k] = value.toByte()
                }
            }
        }
        for (p in polys) if (p.hits(t.ox - 2, t.oy - 2, t.ox + 258, t.oy + 258))
            fillPoly(p, when (p.kind) { 0 -> CLS_PARKING; 2 -> CLS_BALLAST; 3 -> CLS_ASPHALT; else -> CLS_CONCRETE }, p.kind == 0)
        for (l in lines) {
            if (!l.hits(t.ox - 8, t.oy - 8, t.ox + 264, t.oy + 264)) continue
            when (l.kind) {
                4 -> stroke(l, CLS_CONCRETE, false)
                0 -> stroke(l, CLS_ASPHALT, true)
                2 -> stroke(l, CLS_ASPHALT, false)      // tramway is paved
                1 -> stroke(l, CLS_BALLAST, true)
            }
        }
        // hand fills over (win over OSM polys) under the hero aprons: P.le Roma coach/car aprons are asphalt, not pale
        // concrete; Tronchetto/cruise lots are parking; the throat fan is ballast (QA2)
        val rects = arrayOf(
            floatArrayOf(-1880f, 611f, 0f, 48f, 30f, CLS_ASPHALT.toFloat()),     // P.le Roma coach apron
            floatArrayOf(-1888f, 545f, 8f, 54f, 18f, CLS_PARKING.toFloat()),
            floatArrayOf(-1888f, 700f, 82f, 36f, 15f, CLS_PARKING.toFloat()),
            floatArrayOf(-1965f, 610f, 80f, 32f, 15f, CLS_PARKING.toFloat()),
            floatArrayOf(-2610f, 935f, 55f, 95f, 20f, CLS_PARKING.toFloat()),    // Tronchetto west lot, full length
            floatArrayOf(-2355f, 892f, -10f, 66f, 18f, CLS_PARKING.toFloat()),
            floatArrayOf(-2595f, 795f, 12f, 46f, 18f, CLS_PARKING.toFloat()),
            floatArrayOf(-2305f, 380f, 56f, 58f, 18f, CLS_PARKING.toFloat()),
            floatArrayOf(-2185f, 605f, 56f, 48f, 18f, CLS_PARKING.toFloat()),
            floatArrayOf(-1545.6f, 847.9f, -33.7f, 112f, 87f, CLS_BALLAST.toFloat()),  // Santa Lucia platform field
            floatArrayOf(-1674.6f, 976.7f, -36.9f, 85f, 62f, CLS_BALLAST.toFloat()),   // Santa Lucia throat fan
            floatArrayOf(-1601.9f, 1020.8f, -37.9f, 80f, 19f, CLS_BALLAST.toFloat()),  // east yard sidings
            floatArrayOf(-1723f, 945f, 90f, 44f, 7f, CLS_PARKING.toFloat()),     // Ferrovia B east-quay row
            floatArrayOf(-1785f, 950f, 0f, 26f, 34f, CLS_CONCRETE.toFloat()),    // Ferrovia B DLF courtyard apron
            floatArrayOf(-1800f, 902f, 0f, 20f, 9f, CLS_PARKING.toFloat()))      // Ferrovia B south lot
        for (r in rects) {
            val a = Math.toRadians(r[2].toDouble()); val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
            for (j in 0 until MASK_N) for (i in 0 until MASK_N) {
                val k = cell(i, j); val c = cls[k].toInt()
                if (c == 3 || (hard[k].toInt() and 0xff) < 100) continue   // QA int: ballast rects must not paint water (spill NW of throat)
                val x = t.ox + i - 0.5f; val y = t.oy + j - 0.5f
                val dx = x - r[0]; val dy = y - r[1]
                if (abs(dx * ca + dy * sa) <= r[3] && abs(-dx * sa + dy * ca) <= r[4]) cls[k] = r[5].toInt().toByte()
            }
        }
        // build273 round2: the WHOLE visible Questura fondamenta slab (south apron to the
        // Scomenzera pontoons, east water edge x~-1672@y680 to x~-1692@y720, narrow north
        // strip) is pale masegni quay paving, not road asphalt/concrete. East edge overshoots
        // into water on purpose: only hard-land cells are painted, so the waterline stays exact.
        // West edge stays east of the tram diagonal / Questura face. Wins over OSM polys+rects.
        val fond = floatArrayOf(-1630f,610f, -1640f,645f, -1660f,672f, -1668f,700f, -1682f,732f,
                                -1702f,768f, -1728f,802f, -1760f,802f, -1735f,760f, -1715f,718f,
                                -1725f,685f, -1745f,655f, -1735f,620f, -1680f,600f)
        for (j in 0 until MASK_N) for (i in 0 until MASK_N) {
            val k = cell(i, j)
            if (cls[k].toInt() == 3 || (hard[k].toInt() and 0xff) < 100) continue
            val x = t.ox + i - 0.5f; val y = t.oy + j - 0.5f
            if (inPoly(fond, x, y)) cls[k] = CLS_FONDAMENTA.toByte()
        }
    }

    // ------------------------------------------------------------------ ribbons and props in a tile
    private fun clipSeg(ax: Float, ay: Float, bx: Float, by: Float, x0: Float, y0: Float, x1: Float, y1: Float): FloatArray? {
        var t0 = 0f; var t1 = 1f; val dx = bx - ax; val dy = by - ay
        fun clip(p: Float, q: Float): Boolean {
            if (abs(p) < 1e-9f) return q >= 0
            val r = q / p
            if (p < 0) { if (r > t1) return false; if (r > t0) t0 = r } else { if (r < t0) return false; if (r < t1) t1 = r }
            return true
        }
        if (!clip(-dx, ax - x0) || !clip(dx, x1 - ax) || !clip(-dy, ay - y0) || !clip(dy, y1 - ay)) return null
        return floatArrayOf(ax + dx * t0, ay + dy * t0, ax + dx * t1, ay + dy * t1, t0, t1)
    }

    /** flat ribbon quad, normal up; coordinates tile-local */
    private fun ribbon(g: MeshBuilder, ax: Float, ay: Float, bx: Float, by: Float, hw: Float, z: Float) {
        val dx = bx - ax; val dy = by - ay; val l = hypot(dx, dy); if (l < 0.01f) return
        val nx = -dy / l * hw; val ny = dx / l * hw
        g.quad(Vec3(ax - nx, ay - ny, z), Vec3(bx - nx, by - ny, z), Vec3(bx + nx, by + ny, z), Vec3(ax + nx, ay + ny, z))
    }
    private fun ribbonOff(g: MeshBuilder, ax: Float, ay: Float, bx: Float, by: Float, off: Float, hw: Float, z: Float) {
        val dx = bx - ax; val dy = by - ay; val l = hypot(dx, dy); if (l < 0.01f) return
        val nx = -dy / l; val ny = dx / l
        ribbon(g, ax + nx * off, ay + ny * off, bx + nx * off, by + ny * off, hw, z)
    }

    // linear colours weighted like a real car park: mostly white/silver/grey/black, muted colour cars
    // QA4 desaturated (toy cars)
    // lifted palette: the old near-black weighting read as dark slabs at night (Bhoom 2026-12-17)
    private val CAR_COLS = arrayOf(
        floatArrayOf(0.47f,0.47f,0.46f), floatArrayOf(0.47f,0.47f,0.46f), floatArrayOf(0.34f,0.35f,0.36f),
        floatArrayOf(0.34f,0.35f,0.36f), floatArrayOf(0.22f,0.23f,0.24f), floatArrayOf(0.075f,0.080f,0.095f),
        floatArrayOf(0.14f,0.15f,0.16f), floatArrayOf(0.19f,0.070f,0.065f), floatArrayOf(0.075f,0.10f,0.16f),
        floatArrayOf(0.080f,0.13f,0.15f), floatArrayOf(0.19f,0.12f,0.070f), floatArrayOf(0.095f,0.14f,0.095f))
    private fun car(g: MeshBuilder, x: Float, y: Float, rot: Float, seed: Int) {
        val c = CAR_COLS[(rnd(seed, 1) * CAR_COLS.size).toInt().coerceAtMost(CAR_COLS.size - 1)]
        g.color(0.05f, 0.05f, 0.05f, 0f); g.box(x, y, Z.GROUND + 0.06f, 2.2f, 0.95f, 0.06f, rot)          // shadow / tyres
        g.color(c[0], c[1], c[2], 0.55f); g.box(x, y, Z.GROUND + 0.42f, 2.15f, 0.88f, 0.30f, rot)          // body
        g.color(0.045f, 0.085f, 0.13f, 0.85f); g.box(x - cos(rot) * 0.15f, y - sin(rot) * 0.15f, Z.GROUND + 0.92f, 1.05f, 0.78f, 0.24f, rot) // glass band, blue-grey not black
        g.color(c[0], c[1], c[2], 0.55f); g.box(x - cos(rot) * 0.20f, y - sin(rot) * 0.20f, Z.GROUND + 1.18f, 0.95f, 0.74f, 0.045f, rot) // roof panel: cabin reads
        // pale side trim + head/tail lights so the silhouette reads as a car after dark
        g.color(0.55f, 0.56f, 0.55f, 0.4f)
        for (sy in intArrayOf(-1, 1)) g.box(x - sin(rot) * sy * 0.90f, y + cos(rot) * sy * 0.90f, Z.GROUND + 0.62f, 1.9f, 0.025f, 0.05f, rot)
        g.color(0.85f, 0.80f, 0.62f, 0.5f)
        for (sy in intArrayOf(-1, 1)) g.box(x + cos(rot) * 2.16f - sin(rot) * sy * 0.58f, y + sin(rot) * 2.16f + cos(rot) * sy * 0.58f, Z.GROUND + 0.52f, 0.03f, 0.20f, 0.11f, rot)
        g.color(0.55f, 0.06f, 0.05f, 0.5f)
        for (sy in intArrayOf(-1, 1)) g.box(x - cos(rot) * 2.16f - sin(rot) * sy * 0.58f, y - sin(rot) * 2.16f + cos(rot) * sy * 0.58f, Z.GROUND + 0.58f, 0.03f, 0.20f, 0.10f, rot)
    }
    private fun bus(g: MeshBuilder, x: Float, y: Float, rot: Float, seed: Int) {
        val cols = arrayOf(floatArrayOf(0.40f,0.40f,0.39f), floatArrayOf(0.040f,0.065f,0.115f),
                           floatArrayOf(0.035f,0.085f,0.072f), floatArrayOf(0.115f,0.045f,0.040f), floatArrayOf(0.42f,0.42f,0.41f))
        val c = cols[(rnd(seed, 2) * cols.size).toInt().coerceAtMost(cols.size - 1)]
        g.color(0.05f, 0.05f, 0.05f, 0f); g.box(x, y, Z.GROUND + 0.10f, 5.6f, 1.32f, 0.10f, rot)
        g.color(c[0], c[1], c[2], 0.35f); g.box(x, y, Z.GROUND + 1.45f, 5.5f, 1.27f, 1.25f, rot)
        g.color(0.006f, 0.014f, 0.026f, 0.85f); g.box(x, y, Z.GROUND + 2.05f, 5.52f, 1.29f, 0.42f, rot)   // window band
        g.color(c[0], c[1], c[2], 0.35f)                                                                     // window pillars
        for (dx in floatArrayOf(-4.4f, -2.9f, -1.45f, 0f, 1.45f, 2.9f, 4.4f)) for (sy in intArrayOf(-1, 1))
            g.box(x + cos(rot) * dx - sin(rot) * sy * 1.31f, y + sin(rot) * dx + cos(rot) * sy * 1.31f, Z.GROUND + 2.05f, 0.11f, 0.035f, 0.44f, rot)
        g.color(0.030f, 0.030f, 0.032f, 0.2f); g.box(x, y, Z.GROUND + 0.42f, 5.42f, 1.30f, 0.30f, rot)    // skirt
        g.color(0.012f, 0.012f, 0.014f, 0.1f)                                                                // wheels
        for (sx in floatArrayOf(-3.9f, 3.9f)) for (sy in intArrayOf(-1, 1))
            g.box(x + cos(rot) * sx - sin(rot) * sy * 1.30f, y + sin(rot) * sx + cos(rot) * sy * 1.30f, Z.GROUND + 0.50f, 0.52f, 0.16f, 0.50f, rot)
        g.color(0.42f, 0.42f, 0.40f, 0.2f); g.box(x, y, Z.GROUND + 2.78f, 5.3f, 1.18f, 0.09f, rot)         // weathered roof
    }

    /**
     * Markings, tracks and street furniture for one tile, in tile-local coordinates.
     * gen = generic mesh, det = close-up detail mesh, veg = vegetation mesh.
     * occupied(x, y) tile-local: a building stands there.
     */
    fun buildDetail(t: TileData, gen: MeshBuilder, det: MeshBuilder, veg: MeshBuilder, occupied: (Float, Float) -> Boolean) {
        if (!tileInWest(t)) return
        val ox = t.ox; val oy = t.oy
        fun clsAt(lx: Float, ly: Float): Int {
            val c = t.cls ?: return 1
            val i = (floor(lx).toInt() + 1).coerceIn(0, MASK_N - 1); val j = (floor(ly).toInt() + 1).coerceIn(0, MASK_N - 1)
            return c[j * MASK_N + i].toInt()
        }
        var cars = 0; var buses = 0; var masts = 0
        // ---- lines: markings, rails, sleepers, guideway, catenary
        for (l in lines) {
            if (!l.hits(ox - 10, oy - 10, ox + 266, oy + 266)) continue
            var arc = 0f
            for (s in 0 until l.xy.size / 2 - 1) {
                val ax = l.xy[s * 2]; val ay = l.xy[s * 2 + 1]; val bx = l.xy[s * 2 + 2]; val by = l.xy[s * 2 + 3]
                val segLen = hypot(bx - ax, by - ay)
                val midIn = inWest((ax + bx) / 2, (ay + by) / 2)
                if (midIn && segLen > 0.05f) {
                    val cl = clipSeg(ax - ox, ay - oy, bx - ox, by - oy, 0f, 0f, 256f, 256f)
                    if (cl != null) {
                        val (lx0, ly0, lx1, ly1) = floatArrayOf(cl[0], cl[1], cl[2], cl[3])
                        val solid = t.solidAt((lx0 + lx1) / 2, (ly0 + ly1) / 2) > 0.5f
                        when (l.kind) {
                            0 -> if (solid && l.width >= 6.5f &&
                                    !roadSuppressed((ax + bx) / 2, (ay + by) / 2, bx - ax, by - ay)) {
                                det.color(0.88f, 0.88f, 0.84f, 0.05f)
                                ribbonOff(det, lx0, ly0, lx1, ly1, l.width / 2 - 0.4f, 0.08f, Z.GROUND + 0.035f)
                                ribbonOff(det, lx0, ly0, lx1, ly1, -(l.width / 2 - 0.4f), 0.08f, Z.GROUND + 0.035f)
                                // centre dashes, in phase along the whole way
                                var d = arc + cl[4] * segLen
                                val dEnd = arc + cl[5] * segLen
                                while (d < dEnd) {
                                    val dashEnd = min(dEnd, (floor(d / 7.5f) + 1) * 7.5f - 4.5f)
                                    if (dashEnd > d) {
                                        val f0 = (d - arc) / segLen; val f1 = (dashEnd - arc) / segLen
                                        ribbon(det, ax - ox + (bx - ax) * f0, ay - oy + (by - ay) * f0,
                                               ax - ox + (bx - ax) * f1, ay - oy + (by - ay) * f1, 0.09f, Z.GROUND + 0.035f)
                                    }
                                    d = (floor(d / 7.5f) + 1) * 7.5f
                                }
                            }
                            // rail: not in the hero throat fan or under the Liberta rail deck, which
                            // carry their own tracks + catenary (ground masts would pierce the decks)
                            1, 2 -> if (solid && !(l.kind == 2 && inStub((ax + bx) / 2, (ay + by) / 2)) &&
                                    (l.kind == 2 || (!inThroat((ax + bx) / 2, (ay + by) / 2) &&
                                    !inCauseway((ax + bx) / 2, (ay + by) / 2)))) {
                                val tram = l.kind == 2
                                if (!tram) {
                                    det.color(0.16f, 0.13f, 0.10f, 0f)
                                    var d = ceil((arc + cl[4] * segLen) / 1.35f) * 1.35f
                                    while (d < arc + cl[5] * segLen) {
                                        val f = (d - arc) / segLen
                                        val px = ax - ox + (bx - ax) * f; val py = ay - oy + (by - ay) * f
                                        val ang = atan2(by - ay, bx - ax)
                                        ribbon(det, px - cos(ang) * 0.14f, py - sin(ang) * 0.14f,
                                               px + cos(ang) * 0.14f, py + sin(ang) * 0.14f, 1.25f, Z.GROUND + 0.055f)
                                        d += 1.35f
                                    }
                                }
                                det.color(0.62f, 0.64f, 0.66f, 0.9f)
                                val rz = Z.GROUND + if (tram) 0.045f else 0.13f
                                ribbonOff(det, lx0, ly0, lx1, ly1, 0.7175f, 0.035f, rz)
                                ribbonOff(det, lx0, ly0, lx1, ly1, -0.7175f, 0.035f, rz)
                                // catenary masts along the throat tracks
                                if (!tram && masts < 40) {
                                    var d = ceil((arc + cl[4] * segLen) / 48f) * 48f
                                    while (d < arc + cl[5] * segLen && masts < 40) {
                                        val f = (d - arc) / segLen
                                        val px = ax - ox + (bx - ax) * f; val py = ay - oy + (by - ay) * f
                                        val ang = atan2(by - ay, bx - ax)
                                        val side = if ((d / 48f).toInt() % 2 == 0) 1f else -1f
                                        val mx = px - sin(ang) * 3.4f * side; val my = py + cos(ang) * 3.4f * side
                                        if (mx in 0f..256f && my in 0f..256f && t.solidAt(mx, my) > 0.5f && !occupied(mx, my)) {
                                            det.color(0.35f, 0.38f, 0.40f, 0.5f)
                                            det.frustum(mx, my, Z.GROUND, 0.20f, 0.13f, 6.4f, 6)
                                            det.box(mx - sin(ang) * -1.7f * side, my + cos(ang) * -1.7f * side, Z.GROUND + 6.1f, 0.08f, 1.75f, 0.08f, ang)
                                            masts++
                                        }
                                        d += 48f
                                    }
                                }
                            }
                            // 3 (People Mover) is not drawn here: the hero chunks carry the
                            // guideway, stations and vehicle on the same line
                        }
                    }
                }
                arc += segLen
            }
        }
        // ---- parking: bay lines, parked cars and buses, lighting masts
        for (p in polys) {
            if (p.kind != 0 || !p.hits(ox - 4, oy - 4, ox + 260, oy + 260)) continue
            // principal axis = longest edge
            var ang = 0f; var bestL = 0f
            for (s in 0 until p.xy.size / 2) {
                val q = (s + 1) % (p.xy.size / 2)
                val dx = p.xy[q * 2] - p.xy[s * 2]; val dy = p.xy[q * 2 + 1] - p.xy[s * 2 + 1]
                val l = hypot(dx, dy); if (l > bestL) { bestL = l; ang = atan2(dy, dx) }
            }
            val ca = cos(ang); val sa = sin(ang)
            var u0 = 1e9f; var u1 = -1e9f; var v0 = 1e9f; var v1 = -1e9f
            for (s in 0 until p.xy.size / 2) {
                val u = p.xy[s * 2] * ca + p.xy[s * 2 + 1] * sa; val v = -p.xy[s * 2] * sa + p.xy[s * 2 + 1] * ca
                u0 = min(u0, u); u1 = max(u1, u); v0 = min(v0, v); v1 = max(v1, v)
            }
            val pcx = (p.minX + p.maxX) / 2; val pcy = (p.minY + p.maxY) / 2
            val busPark = false  // QA4: overlay buses spawned diagonal to the aprons; hero chunks own aligned coaches
            val rowStep = if (busPark) 15f else 11f
            var row = 0
            var v = v0 + rowStep / 2
            while (v < v1 - 2f) {
                var u = u0 + 3f
                while (u < u1 - 3f) {
                    val wx = u * ca - v * sa; val wy = u * sa + v * ca
                    val lx = wx - ox; val ly = wy - oy
                    if (lx in 2f..254f && ly in 2f..254f && inPoly(p.xy, wx, wy) && clsAt(lx, ly) == CLS_PARKING && !occupied(lx, ly) && !inHeroLot(wx, wy)) {
                        val seed = (wx * 13.7f + wy * 7.1f).toInt()
                        if (busPark && buses < 26 && rnd(seed, 5) < 0.78f) { bus(gen, lx, ly, ang, seed); buses++ }
                        else if (!busPark && cars < 320 && rnd(seed, 5) < 0.88f) { car(gen, lx, ly, ang + PI.toFloat() / 2, seed); cars++ }
                        // stall divider line
                        det.color(0.85f, 0.85f, 0.82f, 0.05f)
                        val du = if (busPark) 6f else 2.5f
                        ribbon(det, lx - ca * du / 2 - (-sa) * 0f, ly - sa * du / 2, lx + ca * du / 2, ly + sa * du / 2, 0.06f, Z.GROUND + 0.03f)
                    }
                    u += if (busPark) 13f else 2.6f
                }
                v += rowStep; row++
            }
            // lighting masts on a coarse grid over the lot
            var gx = floor(p.minX / 55f) * 55f
            while (gx < p.maxX) {
                var gy = floor(p.minY / 55f) * 55f
                while (gy < p.maxY) {
                    val lx = gx - ox; val ly = gy - oy
                    if (lx in 1f..255f && ly in 1f..255f && inPoly(p.xy, gx, gy) && clsAt(lx, ly) == CLS_PARKING && !occupied(lx, ly) && !inHeroLot(gx, gy) &&
                            HERO_MASTS.none { hypot(it[0] - gx, it[1] - gy) < 20f }) {
                        gen.color(0.40f, 0.43f, 0.45f, 0.5f); gen.frustum(lx, ly, Z.GROUND, 0.24f, 0.14f, 15f, 6)
                        gen.color(0.9f, 0.85f, 0.6f, 0.6f); gen.box(lx, ly, Z.GROUND + 15.1f, 1.2f, 0.32f, 0.16f, ang)
                    }
                    gy += 55f
                }
                gx += 55f
            }
        }
        // containers: hero chunks own the aligned stack yards on the aprons; the overlay's old
        // hand clusters sat in parking rows / road forks and are removed (QA2)
        // ---- quay trees: Tronchetto south front and the Piazzale Roma planters
        val treeLines = arrayOf(
            floatArrayOf(-2820f, 560f, -2380f, 350f), floatArrayOf(-2380f, 350f, -2050f, 480f))
            // P.le Roma planter line removed: crowns intersected coach roofs and
            // stood in the tram carriageway (QA 2026-12-17)
        for (tl in treeLines) {
            val len = hypot(tl[2] - tl[0], tl[3] - tl[1]); val n = (len / 14f).toInt()
            for (k in 0..n) {
                val f = k.toFloat() / max(n, 1)
                val wx = tl[0] + (tl[2] - tl[0]) * f; val wy = tl[1] + (tl[3] - tl[1]) * f
                val lx = wx - ox; val ly = wy - oy
                if (lx !in 1f..255f || ly !in 1f..255f || t.solidAt(lx, ly) < 0.6f || occupied(lx, ly) || inHeroLot(wx, wy)) continue
                val seed = (wx * 3.1f + wy).toInt()
                // quay plane tree: thicker trunk, forked limbs, wide multi-clump crown (not a lollipop)
                // lighter bark + olive crown, smaller: dark blobs on hairline
                // trunks after dark (Bhoom 2026-12-17 bus-station photo)
                veg.color(0.30f, 0.24f, 0.18f, 0f); veg.frustum(lx, ly, Z.GROUND, 0.34f, 0.20f, 3.4f, 7)
                veg.frustum(lx, ly, Z.GROUND + 3.0f, 0.15f, 0.08f, 1.6f, 5, 0.45f, 0.2f)
                veg.frustum(lx, ly, Z.GROUND + 3.0f, 0.15f, 0.08f, 1.6f, 5, -0.4f, -0.25f)
                veg.mat(L.GRASS, 0.38f, 0.52f, 0.26f)
                veg.blob(lx, ly, Z.GROUND + 5.2f, 2.3f + rnd(seed, 1) * 0.6f, 0.62f, seed)
                veg.blob(lx + 1.3f, ly + 0.6f, Z.GROUND + 4.4f, 1.35f, 0.75f, seed + 1)
                veg.blob(lx - 1.2f, ly - 0.5f, Z.GROUND + 4.6f, 1.3f, 0.75f, seed + 2)
                veg.blob(lx + 0.3f, ly - 1.1f, Z.GROUND + 4.2f, 1.1f, 0.72f, seed + 3)
            }
        }
    }

}
