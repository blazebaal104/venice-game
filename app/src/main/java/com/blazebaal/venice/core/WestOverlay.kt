// West Venice overlay: Tronchetto, the cruise port, Piazzale Roma and the Santa Lucia rail throat.
//
// The map converter never read highway / railway / parking / landuse, and its ground classes are only
// water / land / green / sand / marsh, so this whole industrial quarter used to render as masegni
// paving with palazzo facades. The missing data is baked from OpenStreetMap into WestData (see
// tools/west/make_west_overlay.py) and applied here, gated to the west zones so the historic centre
// is untouched:
//  - applyGround: new ground classes rasterised into the tile's class mask
//    (4 asphalt, 5 concrete apron, 6 rail ballast, 7 parking) - shaded in Shaders GROUND_FS
//  - buildDetail: road markings, rails + sleepers, parking bays and parked cars/buses, the People
//    Mover guideway, catenary and lighting masts, containers, quay trees (generic/detail/veg meshes)
//  - classify: which buildings are warehouses / terminals / modern slabs / parking decks / the
//    station, for CityMesher's industrial facades (Phase C)
//  - causewayMesh: the Ponte della Liberta decks NW of Tronchetto, where the map has no tiles at all
// Pure Kotlin, like CityMesher: the baker, the game, the editor and the preview all share it.
package com.blazebaal.venice.core

import kotlin.math.*

object WestOverlay {
    // ground classes (cls mask values; 0 water, 1 paving, 2 green, 3 sand are the converter's)
    const val CLS_ASPHALT = 4; const val CLS_CONCRETE = 5; const val CLS_BALLAST = 6; const val CLS_PARKING = 7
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
    /** the Liberta causeway corridor, Venice end to beyond the map edge */
    fun inCauseway(x: Float, y: Float): Boolean {
        val ax = -1860f; val ay = 1145f; val dx = -2440f; val dy = 2035f
        val t = (((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
        return hypot(x - (ax + dx * t), y - (ay + dy * t)) < 95f
    }
    private fun tileInWest(t: TileData) =
        inWest(t.ox + 128f, t.oy + 128f) || inWest(t.ox, t.oy) || inWest(t.ox + 256f, t.oy) ||
        inWest(t.ox, t.oy + 256f) || inWest(t.ox + 256f, t.oy + 256f)

    // ------------------------------------------------------------------ packed data
    private class Rec(val kind: Int, val width: Float, val xy: FloatArray) {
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
    private val lines: List<Rec> by lazy { decodeGeom(WestData.LINES) }   // 0 road 1 rail 2 tram 3 people mover 4 path
    private val polys: List<Rec> by lazy { decodeGeom(WestData.POLYS) }   // 0 parking 1 concrete 2 ballast 3 asphalt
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
                if (inWest(x, y) && inPoly(rec.xy, x, y)) cls[k] = value.toByte()
            }
        }
        fun stroke(rec: Rec, value: Int, overGreen: Boolean) {
            val hw = rec.width / 2
            for (s in 0 until rec.xy.size / 2 - 1) {
                val ax = rec.xy[s * 2]; val ay = rec.xy[s * 2 + 1]; val bx = rec.xy[s * 2 + 2]; val by = rec.xy[s * 2 + 3]
                if (!inWest((ax + bx) / 2, (ay + by) / 2) && !inCauseway((ax + bx) / 2, (ay + by) / 2)) continue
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

    private val CAR_COLS = arrayOf(
        floatArrayOf(0.75f,0.76f,0.78f), floatArrayOf(0.12f,0.13f,0.16f), floatArrayOf(0.55f,0.08f,0.08f),
        floatArrayOf(0.10f,0.20f,0.45f), floatArrayOf(0.85f,0.85f,0.84f), floatArrayOf(0.25f,0.30f,0.33f),
        floatArrayOf(0.45f,0.50f,0.55f), floatArrayOf(0.08f,0.30f,0.28f), floatArrayOf(0.70f,0.45f,0.15f))
    private fun car(g: MeshBuilder, x: Float, y: Float, rot: Float, seed: Int) {
        val c = CAR_COLS[(rnd(seed, 1) * CAR_COLS.size).toInt().coerceAtMost(CAR_COLS.size - 1)]
        g.color(0.05f, 0.05f, 0.05f, 0f); g.box(x, y, Z.GROUND + 0.06f, 2.2f, 0.95f, 0.06f, rot)          // shadow / tyres
        g.color(c[0], c[1], c[2], 0.55f); g.box(x, y, Z.GROUND + 0.42f, 2.15f, 0.88f, 0.30f, rot)          // body
        g.color(0.10f, 0.14f, 0.18f, 0.8f); g.box(x - cos(rot) * 0.15f, y - sin(rot) * 0.15f, Z.GROUND + 0.92f, 1.05f, 0.78f, 0.24f, rot) // glasshouse
    }
    private fun bus(g: MeshBuilder, x: Float, y: Float, rot: Float, seed: Int) {
        val cols = arrayOf(floatArrayOf(0.88f,0.88f,0.86f), floatArrayOf(0.10f,0.35f,0.65f),
                           floatArrayOf(0.05f,0.45f,0.45f), floatArrayOf(0.75f,0.20f,0.15f))
        val c = cols[(rnd(seed, 2) * cols.size).toInt().coerceAtMost(cols.size - 1)]
        g.color(0.05f, 0.05f, 0.05f, 0f); g.box(x, y, Z.GROUND + 0.10f, 5.6f, 1.32f, 0.10f, rot)
        g.color(c[0], c[1], c[2], 0.35f); g.box(x, y, Z.GROUND + 1.45f, 5.5f, 1.27f, 1.25f, rot)
        g.color(0.08f, 0.12f, 0.16f, 0.8f); g.box(x, y, Z.GROUND + 2.05f, 5.52f, 1.29f, 0.42f, rot)        // window band
        g.color(0.92f, 0.92f, 0.90f, 0.2f); g.box(x, y, Z.GROUND + 2.78f, 5.3f, 1.18f, 0.09f, rot)         // roof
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
                            0 -> if (solid && l.width >= 6.5f) {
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
                            1, 2 -> if (solid) {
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
                                            det.frustum(mx, my, Z.GROUND, 0.14f, 0.09f, 6.4f, 6)
                                            det.box(mx - sin(ang) * -1.7f * side, my + cos(ang) * -1.7f * side, Z.GROUND + 6.1f, 0.05f, 1.75f, 0.05f, ang)
                                            masts++
                                        }
                                        d += 48f
                                    }
                                }
                            }
                            3 -> { // People Mover: elevated concrete guideway on pillars
                                val ang = atan2(by - ay, bx - ax)
                                val mx = (lx0 + lx1) / 2; val my = (ly0 + ly1) / 2
                                val len = hypot(lx1 - lx0, ly1 - ly0)
                                if (len > 0.1f) {
                                    gen.mat(L.ISTRIAN_WORN, 0.82f, 0.82f, 0.80f)
                                    gen.box(mx, my, 6.55f, len / 2 + 0.1f, 1.45f, 0.45f, ang)
                                    gen.color(0.55f, 0.58f, 0.60f, 0.4f)
                                    gen.box(mx - sin(ang) * 1.38f, my + cos(ang) * 1.38f, 7.35f, len / 2 + 0.1f, 0.07f, 0.38f, ang)
                                    gen.box(mx + sin(ang) * 1.38f, my - cos(ang) * 1.38f, 7.35f, len / 2 + 0.1f, 0.07f, 0.38f, ang)
                                    var d = ceil((arc + cl[4] * segLen) / 24f) * 24f
                                    while (d < arc + cl[5] * segLen) {
                                        val f = (d - arc) / segLen
                                        val px = ax - ox + (bx - ax) * f; val py = ay - oy + (by - ay) * f
                                        if (px in 0f..256f && py in 0f..256f) {
                                            gen.mat(L.ISTRIAN_WORN, 0.78f, 0.78f, 0.76f)
                                            gen.frustum(px, py, -1.2f, 0.62f, 0.52f, 7.3f, 8)
                                        }
                                        d += 24f
                                    }
                                }
                            }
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
            val busPark = hypot(pcx + 1700f, pcy - 620f) < 320f || hypot(pcx + 2690f, pcy - 630f) < 180f
            val rowStep = if (busPark) 15f else 11f
            var row = 0
            var v = v0 + rowStep / 2
            while (v < v1 - 2f) {
                var u = u0 + 3f
                while (u < u1 - 3f) {
                    val wx = u * ca - v * sa; val wy = u * sa + v * ca
                    val lx = wx - ox; val ly = wy - oy
                    if (lx in 2f..254f && ly in 2f..254f && inPoly(p.xy, wx, wy) && clsAt(lx, ly) == CLS_PARKING && !occupied(lx, ly)) {
                        val seed = (wx * 13.7f + wy * 7.1f).toInt()
                        if (busPark && buses < 20 && rnd(seed, 5) < 0.5f) { bus(gen, lx, ly, ang, seed); buses++ }
                        else if (!busPark && cars < 260 && rnd(seed, 5) < 0.55f) { car(gen, lx, ly, ang + PI.toFloat() / 2, seed); cars++ }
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
                    if (lx in 1f..255f && ly in 1f..255f && inPoly(p.xy, gx, gy) && clsAt(lx, ly) == CLS_PARKING && !occupied(lx, ly)) {
                        gen.color(0.40f, 0.43f, 0.45f, 0.5f); gen.frustum(lx, ly, Z.GROUND, 0.16f, 0.09f, 15f, 6)
                        gen.color(0.9f, 0.85f, 0.6f, 0.6f); gen.box(lx, ly, Z.GROUND + 15.1f, 0.9f, 0.25f, 0.12f, ang)
                    }
                    gy += 55f
                }
                gx += 55f
            }
        }
        // ---- containers on the port aprons (hand clusters from the satellite refs)
        val clusters = arrayOf(
            floatArrayOf(-2620f, 150f, 0.62f), floatArrayOf(-2560f, 205f, 0.62f), floatArrayOf(-2310f, 455f, 0.62f),
            floatArrayOf(-2140f, 590f, 0.62f), floatArrayOf(-2780f, 720f, 0.62f), floatArrayOf(-2050f, 820f, 0.1f))
        val contCols = arrayOf(floatArrayOf(0.42f,0.16f,0.11f), floatArrayOf(0.11f,0.22f,0.38f),
                               floatArrayOf(0.13f,0.32f,0.24f), floatArrayOf(0.50f,0.36f,0.14f), floatArrayOf(0.38f,0.40f,0.43f))
        for ((ci, cl) in clusters.withIndex()) {
            if (cl[0] < ox - 60 || cl[0] > ox + 316 || cl[1] < oy - 60 || cl[1] > oy + 316) continue
            for (r in 0 until 3) for (k in 0 until 5) {
                val seed = ci * 100 + r * 17 + k * 31
                if (rnd(seed, 1) < 0.3f) continue
                val wx = cl[0] + cos(cl[2]) * (k - 2) * 13f - sin(cl[2]) * r * 3.2f
                val wy = cl[1] + sin(cl[2]) * (k - 2) * 13f + cos(cl[2]) * r * 3.2f
                val lx = wx - ox; val ly = wy - oy
                if (lx !in 4f..252f || ly !in 4f..252f || occupied(lx, ly) || t.solidAt(lx, ly) < 0.6f || clsAt(lx, ly) == CLS_PARKING) continue
                val stack = 1 + (rnd(seed, 2) * 2.4f).toInt()
                for (s2 in 0 until stack) {
                    val c = contCols[(rnd(seed + s2, 3) * contCols.size).toInt().coerceAtMost(contCols.size - 1)]
                    gen.color(c[0], c[1], c[2], 0.25f)
                    gen.box(lx, ly, Z.GROUND + 1.3f + s2 * 2.6f, 6.05f, 1.22f, 1.3f, cl[2])
                }
            }
        }
        // ---- quay trees: Tronchetto south front and the Piazzale Roma planters
        val treeLines = arrayOf(
            floatArrayOf(-2820f, 560f, -2380f, 350f), floatArrayOf(-2380f, 350f, -2050f, 480f),
            floatArrayOf(-1820f, 545f, -1600f, 575f))
        for (tl in treeLines) {
            val len = hypot(tl[2] - tl[0], tl[3] - tl[1]); val n = (len / 14f).toInt()
            for (k in 0..n) {
                val f = k.toFloat() / max(n, 1)
                val wx = tl[0] + (tl[2] - tl[0]) * f; val wy = tl[1] + (tl[3] - tl[1]) * f
                val lx = wx - ox; val ly = wy - oy
                if (lx !in 1f..255f || ly !in 1f..255f || t.solidAt(lx, ly) < 0.6f || occupied(lx, ly)) continue
                val seed = (wx * 3.1f + wy).toInt()
                veg.color(0.38f, 0.32f, 0.26f, 0f); veg.frustum(lx, ly, Z.GROUND, 0.16f, 0.11f, 3.2f, 6)
                veg.mat(L.GRASS, 0.45f, 0.62f, 0.30f)
                veg.blob(lx, ly, Z.GROUND + 4.6f, 2.1f + rnd(seed, 1) * 0.7f, 0.85f, seed)
                veg.blob(lx + 0.8f, ly + 0.4f, Z.GROUND + 3.9f, 1.4f, 0.8f, seed + 1)
            }
        }
    }

    // ------------------------------------------------------------------ Ponte della Liberta causeway
    /** Deck height of the causeway: ramps up from the Venice end to the lagoon crossing. */
    private fun deckZ(x: Float): Float {
        val f = ((-1920f - x) / 650f).coerceIn(0f, 1f)
        return 2.0f + 4.2f * f * f * (3 - 2 * f)
    }
    /**
     * The road + rail + tram decks NW of Tronchetto as one world-space generic mesh (the map has no
     * tiles out there, so this is drawn like a landmark). Piers every ~38 m, guardrails, lamp posts.
     * Also returns the pier collision boxes (x, y, rot, halfL, halfW) via [causewayBlocks].
     */
    fun causewayMesh(): FloatArray {
        val g = MeshBuilder(8192)
        for (l in lines) {
            if (l.kind > 2) continue
            var arc = 0f
            for (s in 0 until l.xy.size / 2 - 1) {
                val ax = l.xy[s * 2]; val ay = l.xy[s * 2 + 1]; val bx = l.xy[s * 2 + 2]; val by = l.xy[s * 2 + 3]
                val segLen = hypot(bx - ax, by - ay)
                val mx = (ax + bx) / 2; val my = (ay + by) / 2
                // only the lagoon crossing: east of here the ramps land on real tiles / bridge models
                if (inCauseway(mx, my) && mx < -1900f && segLen > 0.05f) {
                    val ang = atan2(by - ay, bx - ax)
                    val zA = deckZ(ax); val zB = deckZ(bx)
                    val steps = max(1, ceil(segLen / 19f).toInt())
                    for (q in 0 until steps) {
                        val f0 = q.toFloat() / steps; val f1 = (q + 1).toFloat() / steps
                        val x0 = ax + (bx - ax) * f0; val y0 = ay + (by - ay) * f0
                        val x1 = ax + (bx - ax) * f1; val y1 = ay + (by - ay) * f1
                        val zz0 = zA + (zB - zA) * f0; val zz1 = zA + (zB - zA) * f1
                        val hw = when (l.kind) { 0 -> l.width / 2; 1 -> 2.6f; else -> 3.9f }
                        // deck slab: top, fascia sides, soffit
                        when (l.kind) {
                            0 -> g.mat(L.TRACHYTE_DARK, 0.62f, 0.62f, 0.64f)
                            1 -> g.mat(L.TRACHYTE_DARK, 0.55f, 0.54f, 0.52f)
                            else -> g.mat(L.TRACHYTE_DARK, 0.78f, 0.78f, 0.78f)
                        }
                        val nx = -sin(ang); val ny = cos(ang)
                        g.quad(Vec3(x0 - nx * hw, y0 - ny * hw, zz0), Vec3(x1 - nx * hw, y1 - ny * hw, zz1),
                               Vec3(x1 + nx * hw, y1 + ny * hw, zz1), Vec3(x0 + nx * hw, y0 + ny * hw, zz0))
                        g.mat(L.ISTRIAN_WORN, 0.70f, 0.69f, 0.66f)
                        for (side in intArrayOf(-1, 1)) {
                            g.quad(Vec3(x0 + nx * hw * side, y0 + ny * hw * side, zz0 - 1.1f),
                                   Vec3(x1 + nx * hw * side, y1 + ny * hw * side, zz1 - 1.1f),
                                   Vec3(x1 + nx * hw * side, y1 + ny * hw * side, zz1),
                                   Vec3(x0 + nx * hw * side, y0 + ny * hw * side, zz0))
                        }
                        if (l.kind == 0) {
                            // edge lines + guardrails both sides
                            g.color(0.88f, 0.88f, 0.84f, 0.05f)
                            ribbonOff(g, x0, y0, x1, y1, hw - 0.4f, 0.08f, zz0 + 0.03f)
                            ribbonOff(g, x0, y0, x1, y1, -(hw - 0.4f), 0.08f, zz0 + 0.03f)
                            g.color(0.62f, 0.65f, 0.68f, 0.7f)
                            for (side in intArrayOf(-1, 1)) {
                                val ex0 = x0 + nx * (hw - 0.15f) * side; val ey0 = y0 + ny * (hw - 0.15f) * side
                                val ex1 = x1 + nx * (hw - 0.15f) * side; val ey1 = y1 + ny * (hw - 0.15f) * side
                                g.quad(Vec3(ex0, ey0, zz0 + 0.55f), Vec3(ex1, ey1, zz1 + 0.55f),
                                       Vec3(ex1, ey1, zz1 + 0.85f), Vec3(ex0, ey0, zz0 + 0.85f))
                            }
                        }
                        if (l.kind == 1 || l.kind == 2) {
                            g.color(0.62f, 0.64f, 0.66f, 0.9f)
                            ribbonOff(g, x0, y0, x1, y1, 0.7175f, 0.035f, zz0 + 0.10f)
                            ribbonOff(g, x0, y0, x1, y1, -0.7175f, 0.035f, zz0 + 0.10f)
                            if (l.kind == 1) {
                                g.color(0.16f, 0.13f, 0.10f, 0f)
                                var d = ceil((arc + segLen * f0) / 2.7f) * 2.7f
                                while (d < arc + segLen * f1) {
                                    val f = (d - arc) / segLen
                                    g.box(ax + (bx - ax) * f, ay + (by - ay) * f, deckZ(ax + (bx - ax) * f) + 0.04f, 0.14f, 1.25f, 0.04f, ang)
                                    d += 2.7f
                                }
                            }
                        }
                    }
                    // piers + lamps on the road decks
                    if (l.kind == 0) {
                        var d = ceil(arc / 38f) * 38f
                        while (d < arc + segLen) {
                            val f = (d - arc) / segLen
                            val px = ax + (bx - ax) * f; val py = ay + (by - ay) * f
                            val zz = deckZ(px)
                            g.mat(L.ISTRIAN_WORN, 0.72f, 0.71f, 0.68f)
                            for (side in intArrayOf(-1, 1))
                                g.frustum(px - sin(ang) * 3.4f * side, py + cos(ang) * 3.4f * side, -1.6f, 1.05f, 0.95f, zz - 0.4f, 8)
                            g.box(px, py, zz - 0.85f, 0.8f, 4.6f, 0.45f, ang)
                            if ((d / 38f).toInt() % 2 == 0) {
                                g.color(0.40f, 0.43f, 0.45f, 0.5f)
                                g.frustum(px - sin(ang) * 5.2f, py + cos(ang) * 5.2f, zz, 0.11f, 0.07f, 8.5f, 6)
                                g.color(0.9f, 0.85f, 0.6f, 0.6f)
                                g.box(px - sin(ang) * 4.4f, py + cos(ang) * 4.4f, zz + 8.5f, 0.25f, 0.9f, 0.10f, ang)
                            }
                            d += 38f
                        }
                    }
                    if (l.kind == 1) {
                        var d = ceil(arc / 38f) * 38f
                        while (d < arc + segLen) {
                            val f = (d - arc) / segLen
                            val px = ax + (bx - ax) * f; val py = ay + (by - ay) * f
                            g.mat(L.ISTRIAN_WORN, 0.68f, 0.67f, 0.64f)
                            g.frustum(px, py, -1.6f, 1.15f, 1.05f, deckZ(px) - 1.9f, 8)
                            d += 38f
                        }
                    }
                }
                arc += segLen
            }
        }
        return g.floats()
    }
    /** pier collision boxes for the causeway, same format as Obstacles.bridges */
    fun causewayBlocks(): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        for (l in lines) {
            if (l.kind > 1) continue
            var arc = 0f
            for (s in 0 until l.xy.size / 2 - 1) {
                val ax = l.xy[s * 2]; val ay = l.xy[s * 2 + 1]; val bx = l.xy[s * 2 + 2]; val by = l.xy[s * 2 + 3]
                val segLen = hypot(bx - ax, by - ay); val mx = (ax + bx) / 2; val my = (ay + by) / 2
                if (inCauseway(mx, my) && mx < -1900f && segLen > 0.05f) {
                    val ang = atan2(by - ay, bx - ax)
                    var d = ceil(arc / 38f) * 38f
                    while (d < arc + segLen) {
                        val f = (d - arc) / segLen
                        out.add(floatArrayOf(ax + (bx - ax) * f, ay + (by - ay) * f, ang, 1.3f, if (l.kind == 0) 4.6f else 1.4f))
                        d += 38f
                    }
                }
                arc += segLen
            }
        }
        return out
    }
}
