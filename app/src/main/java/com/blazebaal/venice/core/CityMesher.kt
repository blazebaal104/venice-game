// Turns a decoded map tile into render meshes (tile-local coordinates). Pure Kotlin.
package com.blazebaal.venice.core

import kotlin.math.*

object Z {
    const val GROUND = 1.1f      // fondamenta / campi height above mean water
    const val MARSH = 0.05f      // barene: a carpet of vegetation just above the water (far away; up close: MarshGrass)
    const val WALL_BOTTOM = -1.8f
}

object Kind { const val WALL = 0f; const val ROOF = 1f; const val QUAY = 2f; const val CORNICE = 3f; const val TOWER = 4f }

class TileMeshes(val facade: FloatArray, val generic: FloatArray, val detail: FloatArray, val vegetation: FloatArray, val hasGround: Boolean, val hasMarsh: Boolean)

/** What tools/town/place.py puts down from its own models in the centre, and the map's mesh leaves out */
internal object TownKeeps {
    /** in the centre the lamps, benches, wells, bins and fountains are the town's own models (tools/town/place.py, render/TownKit): here only the lamps' light */
    fun town(x: Float, y: Float) = TownAreas.ALL.any { it.holds(x, y, 8f) }
    /** a news-stand or a ticket booth of the centre: a model of the town's too, no box of plaster */
    fun kiosk(b: BuildingData, t: TileData): Boolean { if (b.height > 4.01f) return false; val n = b.ringSizes[0]; var a = 0f; var j = n - 1; for (i in 0 until n) { a += b.xy[j * 2] * b.xy[i * 2 + 1] - b.xy[i * 2] * b.xy[j * 2 + 1]; j = i }; return abs(a) * 0.5f in 5f..17f && town(t.ox + b.xy[0], t.oy + b.xy[1]) }
}

object Palette {
    val BRICK = floatArrayOf(1f, 1f, 1f, 100f + L.BRICK0)
    val ISTRIAN = floatArrayOf(1f, 0.99f, 0.95f, 100f + L.ISTRIAN)
    val TRACHYTE = floatArrayOf(1f, 1f, 1f, 100f + L.MASEGNI)
    val WOOD_DARK = floatArrayOf(0.7f, 0.65f, 0.6f, 100f + L.PLANKS_OLD)
    val WOOD_POLE = floatArrayOf(0.9f, 0.85f, 0.8f, 100f + L.POLE)
    val WOOD_DECK = floatArrayOf(1f, 1f, 1f, 100f + L.PLANKS)
    val IRON = floatArrayOf(0.08f, 0.10f, 0.09f, 0.4f)
    val LEAF = arrayOf(floatArrayOf(0.13f, 0.21f, 0.085f), floatArrayOf(0.16f, 0.24f, 0.10f), floatArrayOf(0.11f, 0.19f, 0.08f))
    val TRUNK = floatArrayOf(0.30f, 0.24f, 0.18f, 0f)
    val CHIMNEY = arrayOf(floatArrayOf(0.62f, 0.33f, 0.25f), floatArrayOf(0.78f, 0.72f, 0.64f), floatArrayOf(0.70f, 0.45f, 0.33f))
    val ACTV_YELLOW = floatArrayOf(0.95f, 0.75f, 0.10f, 0.2f)
    val BRONZE = floatArrayOf(0.25f, 0.30f, 0.22f, 0.5f)
    // shutters (persiane): Venetian green, brown, dove grey; awnings; palina stripe colours
    val SHUTTER = arrayOf(floatArrayOf(0f, 0f, 0f), floatArrayOf(0.20f, 0.34f, 0.26f), floatArrayOf(0.40f, 0.28f, 0.20f), floatArrayOf(0.58f, 0.58f, 0.54f))
    val AWNING = arrayOf(floatArrayOf(0.55f, 0.12f, 0.10f), floatArrayOf(0.15f, 0.30f, 0.20f), floatArrayOf(0.80f, 0.74f, 0.60f), floatArrayOf(0.20f, 0.25f, 0.42f))
    val PALINA = arrayOf(floatArrayOf(0.85f, 0.10f, 0.10f), floatArrayOf(0.10f, 0.20f, 0.55f), floatArrayOf(0.10f, 0.40f, 0.20f), floatArrayOf(0.90f, 0.70f, 0.10f))
}

/** How one building looks: architectural type, rhythm of floors and openings, materials, roof. */
/** close-up detail / vegetation vertex budgets per tile (memory: 12 floats per vertex) */
private const val DET_MAX = 380_000
private const val VEG_MAX = 260_000

private class Style(
    val type: Int,                 // 0 casa popolare, 1 gothic palazzo, 2 renaissance, 3 baroque, 4 19th century
    val groundH: Float, val floorH: Float, val pn: Boolean,
    val winType: Int, val shutter: Int, val frame: Int, val winW: Float, val winH: Float,
    val mat: Int, val string: Int, val rust: Boolean,
    val roof: Int, val slope: Float, val shopP: Float, val balP: Float,
    val ind: Int = 0,             // west industrial class (WestOverlay.B_*): warehouse/terminal/slab/deck/station
    val variant: Int = 0,         // cladding / colour variant of an industrial building
)

private class Bay(val c: Float, val w: Float, val kind: Int, val ground: Int, val jseed: Int, val bal: Int)

class CityMesher {
    private val fac = FacadeBuilder(32768)
    private val genMain = MeshBuilder(32768)
    /** the corner of the tile being built */ private var tileX = 0f; private var tileY = 0f
    /** trees and bushes go in their own mesh so they can have a shorter render distance than the buildings */
    private val veg = MeshBuilder(16384)
    private var gen = genMain
    private val det = MeshBuilder(32768)
    // Generated alongside cached and freshly built tiles alike. One batch per quay tile.
    class Waterfront(val vertices: FloatArray, val light: ByteArray, val lamps: Int, val trees: Int, /** where the lamps stand, x y in the tile */ val spots: FloatArray)
    private val quay = MeshBuilder(4096)

    fun waterfront(t: TileData): Waterfront? {
        val cls = t.cls ?: return null
        if (t.hard == null || t.walls.isEmpty() || t.buildings.isEmpty()) return null
        rasterOccupancy(t)
        quay.clear()
        val m = quay
        val z = Z.GROUND
        val xs = FloatArray(20)
        val ys = FloatArray(20)
        var lamps = 0
        var trees = 0
        val lampX = FloatArray(20); val lampY = FloatArray(20)
        var light: ByteArray? = null
        fun pool(x: Float, y: Float) {
            val a = light ?: ByteArray(MASK_N * MASK_N).also { light = it }
            for (j in max(0, y.toInt()-5)..min(MASK_N-1, y.toInt()+6))
                for (i in max(0, x.toInt()-5)..min(MASK_N-1, x.toInt()+6)) {
                    val dx = i - 0.5f - x
                    val dy = j - 0.5f - y
                    val k = j * MASK_N + i
                    val fall = max(0f, 1f - (dx*dx + dy*dy) / 30f)
                    a[k] = max(a[k].toInt() and 255, (255f * fall * fall).toInt()).toByte()
                }
        }
        for (p in t.points) if (p.type == Feature.LAMP) pool(p.x, p.y)
        fun clear(x: Float, y: Float, tree: Boolean): Boolean {
            if (x !in 6f..250f || y !in 6f..250f || cls[(y.toInt()+1)*MASK_N+x.toInt()+1].toInt() !in 0..2) return false
            fun near(a: Float, b: Float, r: Float) = (a-x)*(a-x)+(b-y)*(b-y) < r*r
            for (i in 0 until lamps+trees) if (near(xs[i],ys[i],if (tree) 6f else 19f)) return false
            val radius = if (tree) 2.6f else 0.85f
            for (i in -1..1) for (j in -1..1) {
                val a = x + radius*i
                val b = y + radius*j
                if (occAt(a,b) != 0 || t.solidAt(a,b) < 0.78f) return false
            }
            for (p in t.points) if (near(p.x,p.y,if (!tree && p.type == Feature.LAMP) 17f else radius+2f)) return false
            fun blocked(a: FloatArray, w: Float): Boolean {
                for (i in 2 until a.size step 2) {
                    val dx = a[i]-a[i-2]
                    val dy = a[i+1]-a[i-1]
                    val u = (((x-a[i-2])*dx+(y-a[i-1])*dy)/max(0.001f,dx*dx+dy*dy)).coerceIn(0f,1f)
                    if (near(a[i-2]+dx*u,a[i-1]+dy*u,radius+w+2f)) return true
                }
                return false
            }
            return t.bridges.none { blocked(it.xy,it.width/2) } && t.piers.none { blocked(it.xy,it.width/2) } &&
                t.pierPolys.none { blocked(it.xy,2f) }
        }
        fun place(x: Float, y: Float, tree: Boolean) {
            xs[lamps+trees] = x
            ys[lamps+trees] = y
            if (tree) {
                trees++
                val seed = (x*97+y*71).toInt()
                val h = 2.8f + (seed and 7)*0.14f
                m.color(0.55f,0.28f,0.16f,0.1f)
                m.frustum(x,y,z,0.54f,0.7f,0.54f,8,capTop=true)
                m.color(0.22f,0.12f,0.06f,0.1f)
                m.frustum(x,y,z+0.5f,0.17f,0.09f,h,6)
                m.color(0.12f,0.27f,0.075f,0.05f)
                m.blob(x-0.64f,y,z+h,1.22f,0.91f,seed)
                m.color(0.18f,0.34f,0.09f,0.05f)
                m.blob(x+0.71f,y+0.2f,z+h+0.3f,1.25f,0.94f,seed+1)
                m.color(0.22f,0.38f,0.11f,0.05f)
                m.blob(x,y-0.25f,z+h+1.1f,1.34f,0.92f,seed+2)
            } else {
                lampX[lamps] = x; lampY[lamps] = y; lamps++
                pool(x,y)
                if (TownKeeps.town(t.ox + x, t.oy + y)) return
                m.color(Palette.IRON)
                m.frustum(x,y,z,0.21f,0.12f,0.55f,6)
                m.frustum(x,y,z+0.55f,0.10f,0.055f,2.68f,6)
                m.frustum(x,y,z+3.23f,0.07f,0.2f,0.17f,6)
                m.color(0.9f,0.85f,0.6f,0.6f)
                m.frustum(x,y,z+3.4f,0.17f,0.24f,0.48f,6)
                m.color(Palette.IRON)
                m.frustum(x,y,z+3.88f,0.32f,0.055f,0.24f,6)
                m.frustum(x,y,z+4.12f,0.055f,0.01f,0.16f,5)
            }
        }
        outer@ for (a in t.walls) for (i in 2 until a.size step 2) {
            val dx = a[i]-a[i-2]
            val dy = a[i+1]-a[i-1]
            val len = hypot(dx,dy)
            if (len < 1f) continue
            val count = max(1,(len/23f).roundToInt())
            for (k in 0 until count) {
                if (lamps >= 16) break@outer
                val x = a[i-2]+dx*((k+0.5f)/count)
                val y = a[i-1]+dy*((k+0.5f)/count)
                val sign = if (t.solidAt(x-dy/len*2,y+dx/len*2) > 0.8f) 1f else -1f
                val nx = -dy/len*sign
                val ny = dx/len*sign
                if (t.solidAt(x-nx*1.5f,y-ny*1.5f) > 0.2f) continue
                val lx = x+nx*1.85f
                val ly = y+ny*1.85f
                if (!clear(lx,ly,false)) continue
                place(lx,ly,false)
                val tx = x+nx*4.8f+dx/len*9f
                val ty = y+ny*4.8f+dy/len*9f
                // (nobody has put a tree in a tub on the quays of the Grand Canal: there the town's own things stand, tools/town)
                if (trees < 4 && !TownKeeps.town(t.ox + tx, t.oy + ty) && clear(tx,ty,true)) place(tx,ty,true)
            }
        }
        return light?.let { Waterfront(m.floats(),it,lamps,trees,FloatArray(lamps*2) { i -> if (i % 2 == 0) lampX[i/2] else lampY[i/2] }) }
    }

    private val occ = ShortArray(TILE_SIZE * TILE_SIZE)

    /** Every item is built on its own: if one building, boat or prop fails (bad data, a bug), only that item is
     *  skipped - never the whole tile (a failed tile used to leave a hole in the city until the app restarted).
     *  minimal = quays and ground only, the last-resort build for a tile that keeps failing. */
    /** between a tile and the next: the room only the biggest needed goes back */
    fun trim() { fac.trim(); genMain.trim(); veg.trim(); det.trim(); quay.trim() }
    fun build(t: TileData, minimal: Boolean = false): TileMeshes {
        gen = genMain
        fac.clear(); genMain.clear(); veg.clear(); det.clear()
        fun safe(what: String, f: () -> Unit) { try { f() } catch (e: Throwable) { gen = genMain; android.util.Log.w("Venice", "tile ${t.tx},${t.ty}: $what failed", e) } }
        safe("occupancy") { rasterOccupancy(t) }
        tileX = t.ox; tileY = t.oy; if (!minimal) for ((i, b) in t.buildings.withIndex()) if (!TownKeeps.kiosk(b, t)) safe("building $i") { building(b, i, t) }
        fac.style(0f, 0f, 0f, 0f)
        for (w in t.walls) safe("quay") { quay(w) }
        if (!minimal) {
            // moored boats are drawn by render/MooredBoats (shared hull models, not baked into the tile)
            // bridges are hand-built models placed by GameRenderer.loadBridges (assets/bridges), nothing generic is meshed here
            for (p in t.piers) safe("pier") { if (!inMarina(t, p.xy)) linePier(p) }
            for (p in t.pierPolys) safe("pier polygon") { if (!inMarina(t, p.xy)) polyPier(p) }
            for (p in t.points) safe("prop") { prop(p, t) }
            safe("west overlay") { WestOverlay.buildDetail(t, genMain, det, veg) { x, y -> occAt(x, y) != 0 } }
            safe("parks") { parkTrees(t) }
            safe("courtyards") { courtyardTrees(t) }
        }
        val hasMarsh = t.marsh?.any { it != 0.toByte() } ?: false
        return TileMeshes(faceOut(fac.floats()), genMain.floats(), det.floats(), veg.floats(), t.hard != null, hasMarsh)
    }

    private fun rnd(seed: Int, k: Int): Float { var h = seed * 374761393 + k * 668265263; h = (h xor (h ushr 13)) * 1274126177; return ((h xor (h ushr 16)) and 0xffff) / 65535f }
    private fun pick(r: Float, vararg w: Float): Int { var acc = 0f; val tot = w.sum(); for ((i, x) in w.withIndex()) { acc += x / tot; if (r < acc) return i }; return w.size - 1 }

    // ------------------------------------------------------------------ which building covers each square metre
    fun rasterOccupancy(t: TileData) {
        occ.fill(0)
        val xs = FloatArray(256)
        for ((bi, b) in t.buildings.withIndex()) {
            var minY = 1e9f; var maxY = -1e9f
            for (k in 0 until b.xy.size / 2) { minY = min(minY, b.xy[k * 2 + 1]); maxY = max(maxY, b.xy[k * 2 + 1]) }
            for (row in max(0, floor(minY).toInt())..min(TILE_SIZE - 1, ceil(maxY).toInt())) {
                val y = row + 0.5f; var nx = 0; var start = 0
                for (n in b.ringSizes) {
                    for (i in 0 until n) {
                        val j = (i + 1) % n
                        val ay = b.xy[(start + i) * 2 + 1]; val by = b.xy[(start + j) * 2 + 1]
                        if ((ay <= y) != (by <= y) && nx < xs.size) {
                            val ax = b.xy[(start + i) * 2]; val bx = b.xy[(start + j) * 2]
                            xs[nx++] = ax + (y - ay) / (by - ay) * (bx - ax)
                        }
                    }
                    start += n
                }
                xs.sort(0, nx)
                var k = 0
                while (k + 1 < nx) {
                    for (col in max(0, ceil(xs[k] - 0.5f).toInt())..min(TILE_SIZE - 1, floor(xs[k + 1] - 0.5f).toInt())) occ[row * TILE_SIZE + col] = (bi + 1).toShort()
                    k += 2
                }
            }
        }
    }
    private fun occAt(x: Float, y: Float): Int {
        val i = floor(x).toInt(); val j = floor(y).toInt()
        if (i < 0 || j < 0 || i >= TILE_SIZE || j >= TILE_SIZE) return 0
        return occ[j * TILE_SIZE + i].toInt()
    }

    // ------------------------------------------------------------------ style
    private fun styleFor(b: BuildingData, longest: Float, waterFront: Boolean, ind: Int = 0, area: Float = 0f, cx: Float = 0f, cy: Float = 0f): Style {
        val s = b.seed
        if (ind != 0) {
            // west industrial quarter: cladding, strip windows, roller doors, open parking decks.
            // groundH/floorH/winW/winH are read by the industrial branch of the facade shader.
            // the Questura only (courtyard block at -1740,709): brick, punched windows, red pitched
            // roofs round the courtyard. Other big slabs keep the modern cladding variants.
            val questura = ind == WestOverlay.B_SLAB && hypot(cx + 1740f, cy - 709f) < 95f
            // Ferrovia station-side slabs (east bank, Calatrava -> Santa Lucia): travertine/
            // brick rationalist facades with punched windows, not plain striped cladding
            val ferrovia = (ind == WestOverlay.B_SLAB || ind == WestOverlay.B_STATION) &&
                cx in -1560f..-1240f && cy in 520f..920f
            val variant = if (questura) 5 else if (ferrovia) 6
                else if (ind == WestOverlay.B_TERMINAL) (if (rnd(s, 31) < 0.5f) 0 else 4)  // QA3 neutral terminals
                else (rnd(s, 31) * 5).toInt().coerceAtMost(4)
            return when (ind) {
                WestOverlay.B_TERMINAL -> Style(12, 4.6f, 3.6f, false, 0, 0, 3, 3.0f, 1.6f, 0, 0, false, 2, 0f, 0f, 0f, ind, variant)
                WestOverlay.B_SLAB -> Style(13, 3.6f, 3.1f, false, 0, 0, 3, 1.8f, 1.5f, 0, 0, false, 2, 0f, 0f, 0f, ind, variant)  // Questura pitched ring: indRoofProps
                WestOverlay.B_DECK -> Style(14, 3.0f, 3.0f, false, 0, 0, 3, 2.4f, 1.2f, 0, 0, false, 2, 0f, 0f, 0f, ind, variant)
                WestOverlay.B_STATION -> Style(15, 5.5f, 3.6f, false, 0, 0, 3, 3.0f, 1.6f, 0, 0, false, 2, 0f, 0f, 0f, ind, variant)
                else -> Style(11, 3.2f, 3.4f, false, 0, 0, 3, 2.4f, 1.1f, 0, 0, false, 2, 0f, 0f, 0f, ind, variant)
            }
        }
        val big = longest > 13f && b.height > 12f
        // canal fronts are lined with palazzi (gothic above all); the inner calli with plain houses
        val type = if (waterFront && b.height > 11f && longest > 9f) pick(rnd(s, 1), 0.14f, 0.44f, 0.14f, 0.12f, 0.16f)
                   else if (big) pick(rnd(s, 1), 0.30f, 0.26f, 0.12f, 0.10f, 0.22f)
                   else pick(rnd(s, 1), 0.70f, 0.07f, 0.02f, 0.03f, 0.18f)
        val r = { k: Int -> rnd(s, 100 + k) }
        return when (type) {
            1 -> Style(1, 3.7f + r(1) * 0.8f, 3.6f + r(2) * 0.6f, true, if (r(3) < 0.5f) 3 else if (r(3) < 0.8f) 2 else 6,
                pick(r(4), 0.5f, 0.3f, 0.2f, 0f), 1, 0.9f + r(5) * 0.25f, 2.0f + r(6) * 0.45f,
                pick(r(7), 0.5f, 0.15f, 0.35f, 0f), if (r(8) < 0.7f) 1 else 2, false,
                if (r(9) < 0.75f) 0 else 1, 0.38f + r(10) * 0.08f, 0.1f, 0.28f)
            2 -> Style(2, 3.9f + r(1) * 0.7f, 3.8f + r(2) * 0.6f, true, if (r(3) < 0.7f) 1 else 0,
                if (r(4) < 0.6f) 0 else 1, 1, 0.95f + r(5) * 0.2f, 2.1f + r(6) * 0.4f,
                if (r(7) < 0.55f) 3 else 0, 1, r(8) < 0.7f, 0, 0.38f + r(10) * 0.06f, 0.05f, 0.38f)
            3 -> Style(3, 3.9f + r(1) * 0.6f, 3.8f + r(2) * 0.5f, true, if (r(3) < 0.5f) 4 else 5,
                if (r(4) < 0.5f) 0 else 1, 1, 1.0f + r(5) * 0.2f, 2.1f + r(6) * 0.3f,
                if (r(7) < 0.5f) 3 else 0, 1, r(8) < 0.5f, 0, 0.36f + r(10) * 0.06f, 0.05f, 0.42f)
            4 -> Style(4, 3.3f + r(1) * 0.6f, 3.1f + r(2) * 0.4f, false, if (r(3) < 0.65f) 0 else 5,
                pick(r(4), 0.1f, 0.7f, 0.15f, 0.05f), if (r(5) < 0.8f) 1 else 0, 0.85f + r(6) * 0.2f, 1.65f + r(7) * 0.3f,
                if (r(8) < 0.85f) 0 else 1, if (r(9) < 0.7f) 1 else 2, r(10) < 0.25f, if (r(11) < 0.8f) 0 else 1, 0.36f + r(12) * 0.08f, 0.3f, 0.45f)
            else -> Style(0, 2.7f + r(1) * 0.7f, 2.75f + r(2) * 0.4f, false, pick(r(3), 0.74f, 0.16f, 0.10f),
                pick(r(4), 0.12f, 0.55f, 0.25f, 0.08f), pick(r(5), 0.3f, 0.6f, 0.0f, 0.1f), 0.72f + r(6) * 0.3f, 1.3f + r(7) * 0.35f,
                pick(r(8), 0.55f, 0.35f, 0.10f), if (r(9) < 0.6f) 0 else 2, false,
                pick(r(10), 0.72f, 0.2f, 0.08f), 0.36f + r(11) * 0.12f, 0.28f, 0.22f)
        }
    }

    private fun code1(st: Style, bay: Bay): Float =
        (st.winType + 8 * st.shutter + 32 * st.frame + 128 * bay.kind + 512 * bay.ground + 4096 * (if (st.pn) 1 else 0) +
            8192 * st.mat + 32768 * st.string + 131072 * (if (st.rust) 1 else 0) + 262144 * st.ind + 2097152 * st.variant).toFloat()
    private fun code2(st: Style, bay: Bay): Float =
        ((st.winW * 100).roundToInt().coerceIn(30, 255) + 256 * (st.winH * 50).roundToInt().coerceIn(30, 255) + 65536 * bay.jseed + 1048576 * bay.bal).toFloat()

    // ------------------------------------------------------------------ buildings
    private class Survey(val cls: IntArray, val st: Style, val main: Int, val area: Float, val cx: Float, val cy: Float)

    private fun survey(b: BuildingData, bi: Int, t: TileData): Survey {
        val n0 = b.ringSizes[0]
        // classify the outer walls: against another building (party wall), on the water, or on a street
        val cls = IntArray(n0); var longest = 0f; var waterFront = false
        for (i in 0 until n0) {
            val j = (i + 1) % n0
            val ax = b.xy[i * 2]; val ay = b.xy[i * 2 + 1]; val bx = b.xy[j * 2]; val by = b.xy[j * 2 + 1]
            val len = hypot(bx - ax, by - ay); if (len < 0.05f) continue
            val nx = (by - ay) / len; val ny = -(bx - ax) / len
            var party = 0; var water = 0
            for (f in floatArrayOf(0.2f, 0.5f, 0.8f)) {
                val px = ax + (bx - ax) * f + nx * 1.2f; val py = ay + (by - ay) * f + ny * 1.2f
                val o = occAt(px, py); if (o != 0 && o != bi + 1) party++
                if (t.solidAt(ax + (bx - ax) * f + nx * 3f, ay + (by - ay) * f + ny * 3f) < 0.5f) water++
            }
            cls[i] = if (party >= 2) 1 else if (water >= 2) 2 else 0
            if (cls[i] == 2) waterFront = true
            if (cls[i] != 1) longest = max(longest, len)
        }
        var area2 = 0f; var ccx = 0f; var ccy = 0f
        for (i in 0 until n0) { val j = (i + 1) % n0; area2 += b.xy[i * 2] * b.xy[j * 2 + 1] - b.xy[j * 2] * b.xy[i * 2 + 1]; ccx += b.xy[i * 2]; ccy += b.xy[i * 2 + 1] }
        val area = abs(area2) / 2; val wcx = t.ox + ccx / max(n0, 1); val wcy = t.oy + ccy / max(n0, 1)
        val ind = if (b.kind == 6) 0 else WestOverlay.classify(wcx, wcy, area, b.height)
        val st = styleFor(b, longest, waterFront, ind, area, wcx, wcy)
        // the main facade (polifora + balconies) of a palazzo: its longest canal front, else its longest street front
        var main = -1; var mainLen = 0f
        if (st.type in 1..3) for (i in 0 until n0) {
            if (cls[i] == 1) continue
            val j = (i + 1) % n0
            val len = hypot(b.xy[j * 2] - b.xy[i * 2], b.xy[j * 2 + 1] - b.xy[i * 2 + 1])
            val score = len + if (cls[i] == 2) 100f else 0f
            if (len >= 8.5f && score > mainLen) { mainLen = score; main = i }
        }
        return Survey(cls, st, main, area, wcx, wcy)
    }

    private fun building(b: BuildingData, bi: Int, t: TileData) {
        if (Exclusions.zones.isNotEmpty()) {
            var sx = 0f; var sy = 0f; val n = b.ringSizes[0]
            for (i in 0 until n) { sx += b.xy[i * 2]; sy += b.xy[i * 2 + 1] }
            if (n > 0 && Exclusions.inside(t.ox + sx / n, t.oy + sy / n)) return      // replaced by a landmark
        }
        if (b.kind == 6) { tower(b, t.ox); return }
        val top = Z.GROUND + b.height
        val seed01 = (b.seed and 0xffff) / 65535f
        val sv = survey(b, bi, t)
        val cls = sv.cls; val st = sv.st; val main = sv.main
        val roofFn = roof(b, st, top, seed01)
        val court = FerroviaCourt.matches(b, t)
        if (court) FerroviaCourt.build(b, t, genMain, det, veg)
        var start = 0
        for ((ri, n) in b.ringSizes.withIndex()) {
            for (i in 0 until n) {
                val j = (i + 1) % n
                val ax = b.xy[(start + i) * 2]; val ay = b.xy[(start + i) * 2 + 1]
                val bx = b.xy[(start + j) * 2]; val by = b.xy[(start + j) * 2 + 1]
                if (court && ri == 0 && i in 22..27) continue
                val c = if (ri == 0) cls[i] else 0
                wall(b, st, ax, ay, bx, by, top, seed01, c, ri == 0 && i == main, ri > 0, roofFn)
            }
            if (ri == 0) cornice(b, start, n, top, seed01, st)
            start += n
        }
        roofProps(b, st, top, roofFn)
    }

    private fun wallSeed(b: BuildingData, ax: Float, ay: Float) = b.seed * 31 + (ax * 7.3f + ay * 3.1f).toInt()
    private fun wallShade(es: Int) = (rnd(es, 200) * 16).toInt() and 15

    private fun bays(b: BuildingData, st: Style, es: Int, len: Float, cls: Int, main: Boolean, court: Boolean): ArrayList<Bay> {
        // the bay's own little number (shutters, doors, which window has its lamp on): a plain sum from the wall's
        // and the bay's place in it, so that the far version and its shader can work out the very same one
        val ws = wallShade(es)
        val bays = ArrayList<Bay>()
        fun js() = (ws + bays.size * 7) and 15
        val water = cls == 2
        if (st.ind != 0) {
            if (cls == 1 || len < 2.5f) { bays.add(Bay(len / 2, len, 2, 4, 0, 0)); return bays }
            // boat-scale bays: one big roller door / entrance per bay, far apart (was 6 m warehouse
            // bays = a row of small doors shoulder to shoulder from across the basin)
            val target = when (st.ind) { WestOverlay.B_WAREHOUSE -> 12f; WestOverlay.B_TERMINAL -> 10f;
                WestOverlay.B_DECK -> 9.6f; WestOverlay.B_SLAB -> 4.8f; else -> 9.6f }
            val nb = max(1, (len / target).roundToInt()); val bw = len / nb
            for (k in 0 until nb) {
                val ground = when (st.ind) {
                    WestOverlay.B_WAREHOUSE, WestOverlay.B_TERMINAL ->
                        if (!water && !court && rnd(es, 40 + k) < 0.62f) 6 else 4   // roller door / blank
                    WestOverlay.B_SLAB, WestOverlay.B_STATION ->
                        if (!court && k == nb / 2) 7 else 0                          // glass entrance / strip window
                    else -> 4                                                        // open deck
                }
                bays.add(Bay(bw * (k + 0.5f), bw, 0, ground, js(), 0))
            }
            return bays
        }
        if (cls == 1 || len < 1.8f) bays.add(Bay(len / 2, len, 2, 4, 0, 0))
        else if (main && len >= 8.5f) {
            // tripartite palazzo front: side windows, a central polifora of 3..7 lights over balconies
            val lightW = 0.95f + rnd(es, 3) * 0.2f
            val nL = (len * 0.32f / lightW).roundToInt().coerceIn(3, 7)
            val cw = nL * lightW
            val side = (len - cw) / 2
            val ns = max(1, (side / 2.7f).toInt())
            val sw = side / ns
            val balFloors = 1 or (if (rnd(es, 4) < 0.55f) 2 else 0)
            var u = 0f
            for (k in 0 until ns) { bays.add(Bay(u + sw / 2, sw, 0, if (water) 0 else if (rnd(es, 10 + k) < 0.5f) 0 else 4, js(), 0)); u += sw }
            for (k in 0 until nL) {
                val gk = if (water) (if (k == nL / 2 || (nL % 2 == 0 && k == nL / 2 - 1)) 3 else 4) else (if (k == nL / 2) 1 else 4)
                bays.add(Bay(u + lightW / 2, lightW, 1, gk, js(), balFloors)); u += lightW
            }
            for (k in 0 until ns) { bays.add(Bay(u + sw / 2, sw, 0, if (water) 0 else if (rnd(es, 30 + k) < 0.5f) 0 else 4, js(), 0)); u += sw }
        } else {
            val target = when (st.type) { 0 -> 2.6f + rnd(b.seed, 7) * 0.8f; 4 -> 2.9f + rnd(b.seed, 7) * 0.5f; else -> 3.2f + rnd(b.seed, 7) * 0.6f }
            val nb = max(1, (len / target).toInt())
            val w = FloatArray(nb) { if (st.type == 0) 1f + 0.45f * (rnd(es, 60 + it) - 0.5f) else 1f }
            val ws = w.sum()
            var u = 0f
            val doorAt = if (water) -1 else (rnd(es, 5) * nb).toInt().coerceAtMost(nb - 1)
            val waterDoorAt = if (water && nb >= 2 && rnd(es, 6) < 0.8f) nb / 2 else -1
            val waterDoor2 = if (water && nb >= 6 && rnd(es, 9) < 0.5f) (if (rnd(es, 10) < 0.5f) 1 else nb - 2) else -1
            for (k in 0 until nb) {
                val bw = len * w[k] / ws
                val blank = st.type == 0 && !court && rnd(es, 70 + k) < 0.10f
                val ground = when {
                    court -> 0
                    k == waterDoorAt || k == waterDoor2 -> 3
                    k == doorAt -> 1
                    !water && rnd(es, 80 + k) < st.shopP -> 2
                    rnd(es, 90 + k) < 0.68f -> 0
                    else -> 4
                }
                // single balconies (poggioli): mostly on the first floor
                var bal = 0
                // (more on canal fronts; palazzi often stack them on the first two piani nobili)
                if (!court && !blank && rnd(es, 110 + k) < st.balP * (if (water) 1.15f else 1f)) {
                    val r2 = rnd(es, 120 + k)
                    bal = when (st.type) {
                        0 -> if (r2 < 0.55f) 1 else if (r2 < 0.9f) 2 else 3
                        else -> if (r2 < 0.65f) 1 else if (r2 < 0.85f) 3 else 2
                    }
                }
                bays.add(Bay(u + bw / 2, bw, if (blank) 2 else 0, ground, js(), bal))
                u += bw
            }
        }
        return bays
    }

    // ------------------------------------------------------------------ the same building seen from far away
    /** Walls only, one quad for up to 8 bays, carrying what the light facade shader needs to draw the very windows
     *  the full mesh has (core/CityLod):
     *  vS = (ground floor height, floor height, -(1 + 3 bits per bay: ground opening, 5 = blank),
     *        wall shade + 16*first bay + 1024*piano nobile + 2048*shutter + 8192*winW + 131072*winH + 2097152*polifora),
     *  vA.w = bay width, u = metres from the first bay of the quad. */
    fun farWalls(f: FacadeBuilder, b: BuildingData, bi: Int, t: TileData) {
        val top = Z.GROUND + b.height
        val seed01 = (b.seed and 0xffff) / 65535f
        val sv = if (b.kind == 6) null else survey(b, bi, t)
        var start = 0
        for ((ri, n) in b.ringSizes.withIndex()) {
            for (i in 0 until n) {
                val p = start + i; val q = start + (i + 1) % n
                val ax = b.xy[p * 2]; val ay = b.xy[p * 2 + 1]; val bx = b.xy[q * 2]; val by = b.xy[q * 2 + 1]
                val len = hypot(bx - ax, by - ay); if (len < 0.05f) continue
                val tx = (bx - ax) / len; val ty = (by - ay) / len
                val nx = ty; val ny = -tx
                fun quad(u0: Float, u1: Float, bayW: Float) {
                    val pax = ax + tx * u0; val pay = ay + ty * u0; val pbx = ax + tx * u1; val pby = ay + ty * u1
                    fun v(x: Float, y: Float, z: Float, u: Float) = f.v(x, y, z, nx, ny, 0f, u, z, 0f, seed01, Kind.WALL, bayW)
                    v(pax, pay, 0f, 0f); v(pbx, pby, 0f, u1 - u0); v(pbx, pby, top, u1 - u0)
                    v(pax, pay, 0f, 0f); v(pbx, pby, top, u1 - u0); v(pax, pay, top, 0f)
                }
                if (sv == null) { f.style(3f, 3f, -(1f + 5f), 0f); quad(0f, len, len); continue }     // a bell tower: no windows
                val st = sv.st
                val es = wallSeed(b, ax, ay)
                val bays = bays(b, st, es, len, if (ri == 0) sv.cls[i] else 0, ri == 0 && i == sv.main, ri > 0)
                var k = 0
                while (k < bays.size) {
                    val lights = bays[k].kind == 1
                    var end = k; var mask = 0; var poly = 0
                    while (end < bays.size && end - k < 8 && (bays[end].kind == 1) == lights) {
                        val bay = bays[end]
                        mask = mask or ((if (bay.kind == 2) 5 else bay.ground) shl (3 * (end - k)))
                        if (lights) poly = bay.bal and 3
                        end++
                    }
                    val u0 = bays[k].c - bays[k].w / 2; val u1 = bays[end - 1].c + bays[end - 1].w / 2
                    val wq = ((st.winW - 0.70f) / 0.05f).roundToInt().coerceIn(0, 15)
                    val hq = ((st.winH - 1.30f) / 0.08f).roundToInt().coerceIn(0, 15)
                    val code = wallShade(es) + 16 * (k and 63) + 1024 * (if (st.pn) 1 else 0) + 2048 * st.shutter + 8192 * wq + 131072 * hq + 2097152 * poly
                    if (st.ind != 0) f.style(-st.ind - st.variant * 0.1f, st.floorH, -(1f + mask), code.toFloat())   // -class.variant
                    else f.style(st.groundH, st.floorH, -(1f + mask), code.toFloat())
                    quad(u0, u1, (u1 - u0) / (end - k))
                    k = end
                }
            }
            start += n
        }
    }

    /** One wall: split into bays (each a quad carrying its opening codes), plus its 3D details. */
    private fun wall(b: BuildingData, st: Style, ax: Float, ay: Float, bx: Float, by: Float, top: Float, seed01: Float,
                     cls: Int, main: Boolean, court: Boolean, roofFn: (Float, Float) -> Float) {
        val dx = bx - ax; val dy = by - ay; val len = sqrt(dx * dx + dy * dy)
        if (len < 0.05f) return
        val tx = dx / len; val ty = dy / len
        val nx = ty; val ny = -tx // outward (outer ring is CCW, holes CW)
        val z0 = Z.WALL_BOTTOM; val z1 = top - 0.32f
        val es = wallSeed(b, ax, ay)
        val water = cls == 2
        val bays = bays(b, st, es, len, cls, main, court)
        // ---- the wall quads, one per bay
        for (bay in bays) {
            fac.style(st.groundH, st.floorH, code1(st, bay), code2(st, bay))
            val u0 = bay.c - bay.w / 2; val u1 = bay.c + bay.w / 2
            val pax = ax + tx * u0; val pay = ay + ty * u0; val pbx = ax + tx * u1; val pby = ay + ty * u1
            fac.v(pax, pay, z0, nx, ny, 0f, u0, z0, bay.c, seed01, Kind.WALL, bay.w)
            fac.v(pbx, pby, z0, nx, ny, 0f, u1, z0, bay.c, seed01, Kind.WALL, bay.w)
            fac.v(pbx, pby, z1, nx, ny, 0f, u1, z1, bay.c, seed01, Kind.WALL, bay.w)
            fac.v(pax, pay, z0, nx, ny, 0f, u0, z0, bay.c, seed01, Kind.WALL, bay.w)
            fac.v(pbx, pby, z1, nx, ny, 0f, u1, z1, bay.c, seed01, Kind.WALL, bay.w)
            fac.v(pax, pay, z1, nx, ny, 0f, u0, z1, bay.c, seed01, Kind.WALL, bay.w)
        }
        if (st.ind != 0) {
            if (cls != 1 && !court && det.count <= DET_MAX) indDetails(b, st, bays, ax, ay, tx, ty, nx, ny, top, es, len)
            return
        }
        // ---- gable / infill wall up to the roof surface along this edge (where the roof does not come down to it)
        val blankBay = Bay(len / 2, len, 2, 4, 0, 0)
        fac.style(st.groundH, st.floorH, code1(st, blankBay), code2(st, blankBay))
        val k = max(1, ceil(len / 0.8f).toInt())
        for (q in 0 until k) {
            val ua = len * q / k; val ub = len * (q + 1) / k
            val pax = ax + tx * ua; val pay = ay + ty * ua; val pbx = ax + tx * ub; val pby = ay + ty * ub
            val ha = roofFn(pax, pay); val hb = roofFn(pbx, pby)
            if (max(ha, hb) < 0.03f) continue
            fac.v(pax, pay, top - 0.02f, nx, ny, 0f, ua, top, blankBay.c, seed01, Kind.WALL, len)
            fac.v(pbx, pby, top - 0.02f, nx, ny, 0f, ub, top, blankBay.c, seed01, Kind.WALL, len)
            fac.v(pbx, pby, top + hb, nx, ny, 0f, ub, top + hb, blankBay.c, seed01, Kind.WALL, len)
            fac.v(pax, pay, top - 0.02f, nx, ny, 0f, ua, top, blankBay.c, seed01, Kind.WALL, len)
            fac.v(pbx, pby, top + hb, nx, ny, 0f, ub, top + hb, blankBay.c, seed01, Kind.WALL, len)
            fac.v(pax, pay, top + ha, nx, ny, 0f, ua, top + ha, blankBay.c, seed01, Kind.WALL, len)
        }
        if (cls == 1 || court) return
        // per-tile memory budget for close-up detail: the densest tiles stop adding balconies, shutters, poles
        // instead of growing one mesh to hundreds of MB (that ran the app out of memory)
        if (det.count > DET_MAX || veg.count > VEG_MAX) return
        details(b, st, bays, ax, ay, tx, ty, nx, ny, top, water, es, len)
    }

    /** Industrial wall furniture: loading-dock canopies and bollards, entrance canopies, the blue P. */
    private fun indDetails(b: BuildingData, st: Style, bays: List<Bay>, ax: Float, ay: Float, tx: Float, ty: Float,
                           nx: Float, ny: Float, top: Float, es: Int, len: Float) {
        val rot = atan2(ty, tx)
        fun wx(u: Float, off: Float) = ax + tx * u + nx * off
        fun wy(u: Float, off: Float) = ay + ty * u + ny * off
        for (bay in bays) {
            if (bay.ground == 6) {
                // dock canopy on brackets over the roller door, bollards either side
                val hw = min(bay.w / 2 - 0.4f, 3.6f); val zt = Z.GROUND + 5.3f
                det.color(0.20f, 0.22f, 0.24f, 0.45f)
                det.quad(Vec3(wx(bay.c - hw, 0.05f), wy(bay.c - hw, 0.05f), zt), Vec3(wx(bay.c + hw, 0.05f), wy(bay.c + hw, 0.05f), zt),
                    Vec3(wx(bay.c + hw, 2.2f), wy(bay.c + hw, 2.2f), zt - 0.4f), Vec3(wx(bay.c - hw, 2.2f), wy(bay.c - hw, 2.2f), zt - 0.4f))
                for (side in intArrayOf(-1, 1)) {
                    det.color(0.42f, 0.28f, 0.035f, 0.3f)
                    det.frustum(wx(bay.c + side * (hw - 0.2f), 0.65f), wy(bay.c + side * (hw - 0.2f), 0.65f), Z.GROUND, 0.13f, 0.13f, 1.0f, 6)
                }
            }
            if (bay.ground == 7 && (st.ind == WestOverlay.B_SLAB || st.ind == WestOverlay.B_STATION || st.ind == WestOverlay.B_TERMINAL)) {
                val hw = min(bay.w / 2 + 0.6f, 3.8f); val zt = Z.GROUND + 3.8f
                det.color(0.14f, 0.16f, 0.18f, 0.5f)
                det.box(wx(bay.c, 1.1f), wy(bay.c, 1.1f), zt, hw, 1.1f, 0.09f, rot)
                for (side in intArrayOf(-1, 1)) det.frustum(wx(bay.c + side * (hw - 0.25f), 2.0f), wy(bay.c + side * (hw - 0.25f), 2.0f), Z.GROUND, 0.10f, 0.10f, 3.8f, 6)
            }
        }
        if (st.ind == WestOverlay.B_DECK && len > 18f) {
            // the blue P sign on the longest fronts
            val u = len / 2; val zt = top - 1.6f
            det.color(0.020f, 0.10f, 0.42f, 0.25f)
            det.box(wx(u, 0.18f), wy(u, 0.18f), zt, 1.15f, 0.10f, 1.15f, rot)
            det.color(0.62f, 0.62f, 0.60f, 0.1f)
            det.box(wx(u - 0.28f, 0.30f), wy(u - 0.28f, 0.30f), zt, 0.13f, 0.03f, 0.72f, rot)          // P stem
            det.box(wx(u + 0.08f, 0.30f), wy(u + 0.08f, 0.30f), zt + 0.42f, 0.42f, 0.03f, 0.30f, rot) // P bowl
        }
        if (st.ind == WestOverlay.B_TERMINAL && len > 25f) {
            // continuous passenger canopy along the long terminal fronts
            val zt = Z.GROUND + 4.4f
            det.color(0.34f, 0.36f, 0.38f, 0.4f)
            det.box(wx(len / 2, 1.15f), wy(len / 2, 1.15f), zt, len / 2 - 1f, 1.15f, 0.08f, rot)
            var u = 6f
            while (u < len - 3f) { det.color(0.18f, 0.20f, 0.22f, 0.5f); det.frustum(wx(u, 2.1f), wy(u, 2.1f), Z.GROUND, 0.11f, 0.11f, 4.4f, 6); u += 13.5f }
        }
    }

    // ------------------------------------------------------------------ 3D details on a wall (near-LOD mesh)
    private fun floorOf(st: Style, fl: Int): Pair<Float, Float> { // (start rel z, height)
        val pnF = if (st.pn) 1.22f else 1f
        return when (fl) { 0 -> Pair(0f, st.groundH); 1 -> Pair(st.groundH, st.floorH * pnF); else -> Pair(st.groundH + st.floorH * pnF + (fl - 2) * st.floorH, st.floorH) }
    }

    private fun details(b: BuildingData, st: Style, bays: List<Bay>, ax: Float, ay: Float, tx: Float, ty: Float, nx: Float, ny: Float,
                        top: Float, water: Boolean, es: Int, len: Float) {
        val rot = atan2(ty, tx)
        fun wx(u: Float, off: Float) = ax + tx * u + nx * off
        fun wy(u: Float, off: Float) = ay + ty * u + ny * off
        val relTop = top - 0.32f - Z.GROUND
        // polifora balcony groups (contiguous bays of kind 1)
        var g0 = -1
        for (i in 0..bays.size) {
            val inG = i < bays.size && bays[i].kind == 1
            if (inG && g0 < 0) g0 = i
            if (!inG && g0 >= 0) {
                val u0 = bays[g0].c - bays[g0].w / 2; val u1 = bays[i - 1].c + bays[i - 1].w / 2
                val mask = bays[g0].bal
                for (fl in 1..4) if ((mask shr (fl - 1)) and 1 == 1) {
                    val (fs, fh) = floorOf(st, fl)
                    if (fs + fh > relTop) continue
                    balcony(wx((u0 + u1) / 2, 0f), wy((u0 + u1) / 2, 0f), rot, nx, ny, (u1 - u0) / 2 + 0.25f, Z.GROUND + fs + 0.5f, true, st.type == 1, es + fl * 31)
                }
                g0 = -1
            }
        }
        val pnF = if (st.pn) 1.22f else 1f
        for (bay in bays) {
            if (bay.kind == 2) continue
            // ---- ground floor: paline in front of water doors, awnings over shops
            if (bay.ground == 1 && !water && rnd(es + bay.jseed, 13) < 0.22f && !TownKeeps.town(tileX + wx(bay.c, 0f), tileY + wy(bay.c, 0f))) {
                // potted shrubs either side of a front door (vegetation mesh: shorter draw distance, dither fade)
                val saved = gen; gen = veg
                for (side in intArrayOf(-1, 1)) {
                    val u = bay.c + side * (min(bay.w, 1.6f) / 2 + 0.3f)
                    gen.color(0.16f, 0.075f, 0.045f, 0.05f); gen.frustum(wx(u, 0.35f), wy(u, 0.35f), Z.GROUND, 0.2f, 0.26f, 0.5f, 6)
                    gen.color(0.045f, 0.10f + rnd(es, 14) * 0.03f, 0.035f, 0f)
                    gen.frustum(wx(u, 0.35f), wy(u, 0.35f), Z.GROUND + 0.5f, 0.32f, 0.12f, 0.9f + rnd(es + bay.jseed, 15) * 0.6f, 7)
                }
                gen = saved
            }
            if (bay.ground != 3 && bay.ground != 2 && !water && st.type == 0 && rnd(es + bay.jseed, 16) < 0.04f) {
                // a creeper: three stems up the wall from the ground, small leaves along them that lie on the plaster, thinning out at the top
                val saved = gen; gen = veg; val hgt = min(relTop - 0.6f, 2.5f + rnd(es + bay.jseed, 17) * 4f); val side = if (rnd(es, 23) < 0.5f) -1f else 1f
                for (st3 in 0 until 3) { var u = bay.c + side * (bay.w * 0.5f - 0.12f) - side * st3 * 0.10f; val lean = -side * (0.05f + 0.16f * st3); val h3 = hgt * (1f - 0.22f * st3); val n = (h3 / 0.075f).toInt()
                    for (k in 0 until n) { val f = k / n.toFloat(); u += lean * 0.075f + 0.05f * sin(k * 0.31f + st3 * 2f); val z = Z.GROUND + f * h3
                        if (k % 6 == 0) { gen.color(0.030f, 0.020f, 0.012f, 0.05f); gen.quad(Vec3(wx(u - 0.012f, 0.02f), wy(u - 0.012f, 0.02f), z), Vec3(wx(u + 0.012f, 0.02f), wy(u + 0.012f, 0.02f), z), Vec3(wx(u + 0.012f + lean * 0.45f, 0.02f), wy(u + 0.012f + lean * 0.45f, 0.02f), z + 0.46f), Vec3(wx(u - 0.012f + lean * 0.45f, 0.02f), wy(u - 0.012f + lean * 0.45f, 0.02f), z + 0.46f)) }
                        if (rnd(es + k, 24 + st3) < 0.25f + 0.6f * f) continue
                        val q = u + (rnd(es + k, 30 + st3) - 0.5f) * (0.75f - 0.4f * f); val zz = z + rnd(es + k, 34 + st3) * 0.12f; val w = 0.055f + 0.055f * rnd(es + k, 38 + st3); val d = 0.7f + 0.7f * rnd(es + k, 42 + st3); val t = (rnd(es + k, 46 + st3) - 0.5f) * 1.6f; val c = cos(t) * w; val e = sin(t) * w
                        gen.color(0.026f * d, 0.050f * d, 0.017f * d, 0.05f); gen.quad(Vec3(wx(q, 0.03f), wy(q, 0.03f), zz + w * 1.1f), Vec3(wx(q - c, 0.05f), wy(q - c, 0.05f), zz - e), Vec3(wx(q, 0.10f), wy(q, 0.10f), zz - w * 1.4f), Vec3(wx(q + c, 0.05f), wy(q + c, 0.05f), zz + e)) } }
                gen = saved
            }
            if (water && bay.ground != 3) {
                // more poles on the water: a painted palina in front of palazzi, plain timber mooring poles elsewhere
                val r1 = rnd(es + bay.jseed, 40)
                val off = 1.4f + rnd(es + bay.jseed, 41) * 0.6f
                if (st.type in 1..3 && r1 < 0.28f) palina(wx(bay.c, off), wy(bay.c, off), Palette.PALINA[(rnd(es, 7) * 4).toInt().coerceAtMost(3)])
                else if (r1 < 0.24f) {
                    woodPole(wx(bay.c - bay.w * 0.2f, off), wy(bay.c - bay.w * 0.2f, off), es + bay.jseed)
                    if (rnd(es + bay.jseed, 42) < 0.4f) woodPole(wx(bay.c + bay.w * 0.25f, off + 0.2f), wy(bay.c + bay.w * 0.25f, off + 0.2f), es + bay.jseed + 5)
                }
            }
            if (bay.ground == 3 && water) waterSteps(bay.c, min(bay.w - 0.5f, 2.4f) / 2 + 0.12f, ::wx, ::wy)
            if (bay.ground == 3) {
                val cols = Palette.PALINA[(rnd(es, 7) * 4).toInt().coerceAtMost(3)]
                for (side in intArrayOf(-1, 1)) palina(wx(bay.c + side * (min(bay.w - 0.5f, 2.4f) / 2 + 0.5f), 1.3f), wy(bay.c + side * (min(bay.w - 0.5f, 2.4f) / 2 + 0.5f), 1.3f), cols)
            }
            if (bay.ground == 0 && !water && st.type != 1 && rnd(es + bay.jseed, 5) < 0.5f) {
                // iron grate (inferriata) over a ground-floor window
                val gw = min(st.winW, bay.w - 0.5f) / 2 + 0.06f
                val z0 = Z.GROUND + 0.75f; val z1 = Z.GROUND + min(st.groundH - 0.5f, 2.3f)
                det.color(Palette.IRON)
                val nbar = max(3, (gw * 2 / 0.14f).toInt())
                for (k in 0..nbar) { val u = bay.c - gw + 2 * gw * k / nbar; det.bar(wx(u, 0.07f), wy(u, 0.07f), (z0 + z1) / 2, 0.012f, 0.012f, (z1 - z0) / 2, rot) }
                for (zz in floatArrayOf(z0 + 0.05f, (z0 + z1) / 2, z1 - 0.05f)) det.box(wx(bay.c, 0.07f), wy(bay.c, 0.07f), zz, gw, 0.015f, 0.012f, rot)
            }
            if (bay.ground == 2 && rnd(es + bay.jseed, 3) < 0.45f && !TownKeeps.town(tileX + wx(bay.c, 0f), tileY + wy(bay.c, 0f))) {
                val col = Palette.AWNING[(rnd(es + bay.jseed, 4) * 4).toInt().coerceAtMost(3)]
                det.color(col[0], col[1], col[2], 0.05f)
                val hw = bay.w / 2 - 0.2f; val zt = Z.GROUND + min(st.groundH - 0.55f, 2.8f) + 0.35f
                det.quad(Vec3(wx(bay.c - hw, 0.05f), wy(bay.c - hw, 0.05f), zt), Vec3(wx(bay.c + hw, 0.05f), wy(bay.c + hw, 0.05f), zt),
                    Vec3(wx(bay.c + hw, 1.1f), wy(bay.c + hw, 1.1f), zt - 0.55f), Vec3(wx(bay.c - hw, 1.1f), wy(bay.c - hw, 1.1f), zt - 0.55f))
                det.quad(Vec3(wx(bay.c - hw, 1.1f), wy(bay.c - hw, 1.1f), zt - 0.55f), Vec3(wx(bay.c + hw, 1.1f), wy(bay.c + hw, 1.1f), zt - 0.55f),
                    Vec3(wx(bay.c + hw, 1.1f), wy(bay.c + hw, 1.1f), zt - 0.8f), Vec3(wx(bay.c - hw, 1.1f), wy(bay.c - hw, 1.1f), zt - 0.8f))
            }
            if (bay.kind != 0) continue
            // ---- upper floors: single balconies, open shutter leaves
            for (fl in 1..8) {
                val (fs, fh) = floorOf(st, fl)
                if (fs + fh > relTop + 0.05f) break
                val ow = min(st.winW, bay.w - 0.4f)
                val balHere = (bay.bal shr (fl - 1)) and 1 == 1
                val sill = if (balHere) 0.05f else if (fl == 1 && st.pn) 0.75f else 0.9f
                val y1 = min(fh - 0.45f, (if (fl == 1 && st.pn) 0.75f else 0.9f) + st.winH * (fh / st.floorH))
                val jit = ((bay.jseed * 7 + fl * 13) % 17) / 16f - 0.5f
                val xoff = if (st.pn || st.mat == 3) 0f else jit * max(0f, bay.w - ow - 0.6f) * 0.35f
                val cu = bay.c + xoff
                if (balHere) balcony(wx(cu, 0f), wy(cu, 0f), rot, nx, ny, ow / 2 + 0.28f, Z.GROUND + fs - 0.02f, st.type in 1..3, false, es + bay.jseed * 17 + fl)
                // washing hung out on a line along the facade (ordinary houses, never on palazzi or over a balcony)
                if (!balHere && st.type == 0 && fl <= 3 && rnd(es + bay.jseed, 60 + fl) < 0.06f) laundry(::wx, ::wy, rot, cu, Z.GROUND + fs + sill - 0.25f, es + bay.jseed * 3 + fl)
                // (the open leaves of the shutters are the wall's own shader's: render/Shaders, FACADE_FS and WALL_FS)
                // a few flower boxes on sills
                if (!balHere && rnd(es + bay.jseed, 30 + fl) < 0.07f) {
                    det.color(0.45f, 0.25f, 0.18f, 0f)
                    val zz = Z.GROUND + fs + sill
                    det.box(wx(cu, 0.17f), wy(cu, 0.17f), zz + 0.08f, ow / 2, 0.11f, 0.08f, rot)
                    plant(wx(cu - ow * 0.24f, 0.17f), wy(cu - ow * 0.24f, 0.17f), zz + 0.16f, 0.22f, es + fl * 5, true); plant(wx(cu + ow * 0.24f, 0.17f), wy(cu + ow * 0.24f, 0.17f), zz + 0.16f, 0.21f, es + fl * 9, true)
                }
            }
        }
        // ---- downpipe at one end and a gutter along the eave (plain houses)
        if (st.type == 0 || st.type == 4) {
            if (len > 5f && rnd(es, 11) < 0.45f) {
                det.color(0.36f, 0.30f, 0.26f, 0.2f)
                val u = if (rnd(es, 12) < 0.5f) 0.25f else len - 0.25f
                det.frustum(wx(u, 0.1f), wy(u, 0.1f), Z.GROUND, 0.055f, 0.055f, top - 0.4f - Z.GROUND, 6)
            }
            if (len > 3f) {
                det.color(0.40f, 0.33f, 0.28f, 0.25f)
                det.box(wx(len / 2, 0.36f), wy(len / 2, 0.36f), top - 0.08f, len / 2, 0.07f, 0.06f, rot)
            }
        }
    }

    /** Balcony on brackets. Stone: balusters, a gothic arcade of little columns, or a solid carved parapet.
     *  Iron (poggiolo): straight bars, the bellied Venetian "pancia", or bars with a crossed band. Some carry plants. */
    private fun balcony(cx: Float, cy: Float, rot: Float, nx: Float, ny: Float, hw: Float, z: Float, stone: Boolean, gothic: Boolean, seed: Int) {
        val style = (rnd(seed, 1) * 3).toInt().coerceAtMost(2)
        val d = if (stone) 0.55f else 0.42f + (if (!stone && style == 1) 0.08f else 0f)
        val ox = cx + nx * d / 2; val oy = cy + ny * d / 2
        val tx = -ny; val ty = nx
        det.color(Palette.ISTRIAN)
        det.box(ox, oy, z - 0.07f, hw, d / 2, 0.08f, rot)
        // moulded edge under the slab
        det.box(ox + nx * 0.02f, oy + ny * 0.02f, z - 0.18f, hw - 0.04f, d / 2 - 0.04f, 0.04f, rot)
        // brackets (mensole)
        val nb = max(2, (hw * 2 / 0.9f).toInt())
        for (k in 0..nb) {
            val f = -hw + 0.12f + (2 * hw - 0.24f) * k / nb
            det.box(cx + tx * f + nx * d * 0.35f, cy + ty * f + ny * d * 0.35f, z - 0.3f, 0.07f, d * 0.35f, 0.12f, rot)
            det.box(cx + tx * f + nx * d * 0.15f, cy + ty * f + ny * d * 0.15f, z - 0.45f, 0.06f, d * 0.15f, 0.07f, rot)
        }
        fun front(f: Float, out: Float) = floatArrayOf(ox + tx * f + nx * (d / 2 - out), oy + ty * f + ny * (d / 2 - out))
        if (stone) {
            val g = gothic || style == 1
            when {
                g -> {
                    // gothic arcade: slender columns, pointed arches between them, a rail on top
                    val n = max(3, (hw * 2 / 0.32f).toInt())
                    for (k in 0..n) {
                        val f = -hw + 0.08f + (2 * hw - 0.16f) * k / n; val p = front(f, 0.07f)
                        det.bar(p[0], p[1], z + 0.25f, 0.035f, 0.035f, 0.25f, rot)
                        if (k < n) {
                            val f2 = -hw + 0.08f + (2 * hw - 0.16f) * (k + 0.5f) / n; val q = front(f2, 0.07f)
                            val span = (2 * hw - 0.16f) / n
                            det.box(q[0], q[1], z + 0.56f, span * 0.28f, 0.05f, 0.025f, rot + 0.5f)
                            det.box(q[0], q[1], z + 0.56f, span * 0.28f, 0.05f, 0.025f, rot - 0.5f)
                        }
                    }
                    val p = front(0f, 0.07f); det.box(p[0], p[1], z + 0.66f, hw, 0.08f, 0.05f, rot)
                }
                style == 2 -> {
                    // solid parapet with a carved, recessed panel
                    val p = front(0f, 0.08f); det.box(p[0], p[1], z + 0.35f, hw, 0.08f, 0.35f, rot)
                    det.color(Palette.ISTRIAN[0] * 0.85f, Palette.ISTRIAN[1] * 0.84f, Palette.ISTRIAN[2] * 0.8f, 0.1f)
                    val q = front(0f, -0.005f); det.box(q[0], q[1], z + 0.35f, hw - 0.18f, 0.01f, 0.2f, rot)
                    det.color(Palette.ISTRIAN)
                    val r = front(0f, 0.08f); det.box(r[0], r[1], z + 0.72f, hw + 0.02f, 0.1f, 0.04f, rot)
                }
                else -> {
                    val n = max(3, (hw * 2 / 0.19f).toInt())
                    for (k in 0..n) {
                        val f = -hw + 0.06f + (2 * hw - 0.12f) * k / n; val p = front(f, 0.08f)
                        det.bar(p[0], p[1], z + 0.3f, 0.038f, 0.038f, 0.3f, rot + 0.785f)
                    }
                    val p = front(0f, 0.08f); det.box(p[0], p[1], z + 0.66f, hw, 0.08f, 0.05f, rot)
                }
            }
            for (side in intArrayOf(-1, 1)) det.box(ox + tx * side * (hw - 0.06f), oy + ty * side * (hw - 0.06f), z + 0.33f, 0.07f, d / 2 - 0.02f, 0.33f, rot)
        } else {
            det.color(Palette.IRON)
            val n = max(4, (hw * 2 / 0.15f).toInt())
            for (k in 0..n) {
                val f = -hw + 0.03f + (2 * hw - 0.06f) * k / n
                if (style == 1) {
                    // bellied railing: each bar bows out over the street
                    val a = front(f, 0.11f); val m = front(f, -0.04f); val t = front(f, 0.06f)
                    det.bar((a[0] + m[0]) / 2, (a[1] + m[1]) / 2, z + 0.25f, 0.009f, 0.009f, 0.26f, rot)
                    det.bar((m[0] + t[0]) / 2, (m[1] + t[1]) / 2, z + 0.73f, 0.009f, 0.009f, 0.25f, rot)
                } else {
                    val p = front(f, 0.03f); det.bar(p[0], p[1], z + 0.48f, 0.009f, 0.009f, 0.48f, rot)
                }
            }
            val bulge = if (style == 1) -0.02f else 0.03f
            val top = front(0f, if (style == 1) 0.06f else 0.03f); det.box(top[0], top[1], z + 0.97f, hw, 0.025f, 0.02f, rot)
            val low = front(0f, bulge); det.box(low[0], low[1], z + 0.12f, hw, 0.015f, 0.015f, rot)
            if (style == 2) {
                // decorative band: a row of crosses
                val bz = z + 0.72f; val p = front(0f, 0.03f)
                det.box(p[0], p[1], bz + 0.1f, hw, 0.012f, 0.012f, rot); det.box(p[0], p[1], bz - 0.1f, hw, 0.012f, 0.012f, rot)
                val nc = max(2, (hw * 2 / 0.25f).toInt())
                for (k in 0 until nc) {
                    val f = -hw + (2 * hw) * (k + 0.5f) / nc; val q = front(f, 0.03f)
                    det.box(q[0], q[1], bz, 0.11f, 0.01f, 0.01f, rot + 0.785f); det.box(q[0], q[1], bz, 0.11f, 0.01f, 0.01f, rot - 0.785f)
                }
            }
            for (side in intArrayOf(-1, 1)) det.box(ox + tx * side * (hw - 0.02f), oy + ty * side * (hw - 0.02f), z + 0.97f, 0.02f, d / 2 - 0.02f, 0.02f, rot)
        }
        // plants: pots at the ends, greenery spilling over, sometimes geraniums
        if (rnd(seed, 7) < 0.35f) {
            for (side in intArrayOf(-1, 1)) {
                if (rnd(seed, 8 + side) < 0.3f) continue
                val f = side * (hw - 0.22f); val p = front(f, d / 2)
                det.color(0.55f, 0.30f, 0.20f, 0.05f); det.frustum(p[0], p[1], z + 0.01f, 0.13f, 0.17f, 0.25f, 6)
                plant(p[0], p[1], z + 0.24f, 0.26f, seed + side * 31, rnd(seed, 11 + side) < 0.5f)
            }
        }
    }

    /** a pot plant: leaves that lean out every way, a few hanging, small heads of flowers if it blooms (geraniums) */
    private fun plant(x: Float, y: Float, z: Float, r: Float, seed: Int, blooms: Boolean) {
        for (k in 0 until 16) { val a = k * 2.399f + rnd(seed, 70 + k); val out = r * (0.35f + 0.75f * rnd(seed, 90 + k)); val up = r * (1.5f - 1.9f * (out / r) + 0.5f * rnd(seed, 110 + k)); val c = cos(a); val s = sin(a); val w = r * (0.20f + 0.14f * rnd(seed, 130 + k)); val d = 0.75f + 0.5f * rnd(seed, 150 + k)
            det.color(0.075f * d, 0.135f * d, 0.050f * d, 0f); val mx = x + c * out * 0.6f; val my = y + s * out * 0.6f; val mz = z + max(up, 0f) * 0.75f + r * 0.18f
            det.quad(Vec3(x + c * out * 0.12f, y + s * out * 0.12f, z), Vec3(mx + s * w, my - c * w, mz), Vec3(x + c * out * 1.1f, y + s * out * 1.1f, z + up), Vec3(mx - s * w, my + c * w, mz)) }
        if (blooms) for (k in 0 until 6) { val a = k * 2.1f + rnd(seed, 170 + k) * 2f; val o = r * (0.2f + 0.6f * rnd(seed, 180 + k)); val h = r * (0.95f + 0.5f * rnd(seed, 190 + k)); val q = r * 0.16f; if (rnd(seed, 12) < 0.6f) det.color(0.42f, 0.030f, 0.035f, 0f) else det.color(0.52f, 0.16f, 0.24f, 0f)
            det.box(x + cos(a) * o, y + sin(a) * o, z + h, q, q * 0.8f, q * 0.6f, a) }
    }

    /** A washing line along the facade under a window, with a few clothes pegged on it. */
    private fun laundry(wx: (Float, Float) -> Float, wy: (Float, Float) -> Float, rot: Float, cu: Float, z: Float, seed: Int) {
        val hl = 0.9f + rnd(seed, 1) * 0.6f
        det.color(0.75f, 0.75f, 0.72f, 0.2f)
        for (side in intArrayOf(-1, 1)) det.box(wx(cu + side * hl, 0.18f), wy(cu + side * hl, 0.18f), z, 0.015f, 0.18f, 0.015f, rot)
        det.box(wx(cu, 0.35f), wy(cu, 0.35f), z, hl, 0.006f, 0.006f, rot)
        val cols = arrayOf(floatArrayOf(0.92f, 0.92f, 0.9f), floatArrayOf(0.25f, 0.35f, 0.6f), floatArrayOf(0.8f, 0.25f, 0.25f), floatArrayOf(0.9f, 0.8f, 0.4f), floatArrayOf(0.4f, 0.6f, 0.45f), floatArrayOf(0.95f, 0.7f, 0.75f))
        var u = cu - hl + 0.15f; var k = 0
        while (u < cu + hl - 0.15f) {
            val w = 0.18f + rnd(seed, 20 + k) * 0.25f; val h = 0.3f + rnd(seed, 30 + k) * 0.4f
            val c = cols[(rnd(seed, 40 + k) * cols.size).toInt().coerceAtMost(cols.size - 1)]
            det.color(c[0], c[1], c[2], 0.02f)
            det.quad(Vec3(wx(u, 0.35f), wy(u, 0.35f), z), Vec3(wx(u + w, 0.35f), wy(u + w, 0.35f), z), Vec3(wx(u + w, 0.37f), wy(u + w, 0.37f), z - h), Vec3(wx(u, 0.37f), wy(u, 0.37f), z - h))
            u += w + 0.08f + rnd(seed, 50 + k) * 0.15f; k++
        }
    }

    /** Striped mooring pole (palina) in front of a palazzo's water door. */
    /** the steps of a palace's water door, worn Istrian stone going down into the canal: the lowest always wet, green where the tide
     *  reaches (they stay inside the painted poles, 1.3 m out: no boat gets there) */
    private fun waterSteps(u: Float, hw: Float, wx: (Float, Float) -> Float, wy: (Float, Float) -> Float) {
        var z1 = 0.80f; var o0 = 0f
        for ((i, o1) in floatArrayOf(0.42f, 0.68f, 0.92f, 1.14f).withIndex()) {
            val z0 = if (i == 3) -0.6f else z1 - 0.25f; val h = hw + i * 0.05f
            when (i) { 0 -> gen.mat(L.ISTRIAN_WORN, 0.80f, 0.79f, 0.75f); 1 -> gen.mat(L.ISTRIAN_WORN, 0.58f, 0.60f, 0.52f); 2 -> gen.mat(L.ISTRIAN_WORN, 0.34f, 0.40f, 0.27f); else -> gen.mat(L.ISTRIAN_WORN, 0.20f, 0.27f, 0.16f) }
            fun p(a: Float, o: Float, z: Float) = Vec3(wx(u + a, o), wy(u + a, o), z)
            gen.quad(p(-h, o0, z1), p(-h, o1, z1), p(h, o1, z1), p(h, o0, z1))
            gen.quad(p(-h, o1, z0), p(h, o1, z0), p(h, o1, z1), p(-h, o1, z1))
            gen.quad(p(-h, 0f, z0), p(-h, o1, z0), p(-h, o1, z1), p(-h, 0f, z1)); gen.quad(p(h, o1, z0), p(h, 0f, z0), p(h, 0f, z1), p(h, o1, z1))
            o0 = o1; z1 = z0
        }
    }
    /** a plain timber mooring pole: weathered wood, green slime band at the waterline, dark top */
    private fun woodPole(x: Float, y: Float, seed: Int) {
        // thicker, paler timber + a cream reflective band near the top: plain dark poles were
        // invisible at night and boats hit them unseen (Bhoom 2026-12-17)
        val z0 = Z.WALL_BOTTOM; val top = 3.2f + rnd(seed, 1) * 1.4f
        val r = 0.15f + rnd(seed, 2) * 0.04f
        det.color(0.20f, 0.24f, 0.15f, 0.35f); det.frustum(x, y, z0, r, r * 0.98f, 0.55f - z0, 7)
        val w = 0.40f + rnd(seed, 3) * 0.12f
        det.color(w, w * 0.82f, w * 0.62f, 0.05f); det.frustum(x, y, 0.55f, r * 0.98f, r * 0.85f, top - 0.55f, 7)
        det.color(0.88f, 0.86f, 0.78f, 0.35f); det.frustum(x, y, top - 0.62f, r * 0.92f, r * 0.88f, 0.34f, 7)  // pale band
        det.color(0.55f, 0.48f, 0.38f, 0.05f); det.frustum(x, y, top, r * 0.85f, r * 0.4f, 0.12f, 7, capTop = true)
    }

    private fun palina(x: Float, y: Float, col: FloatArray) {
        val z0 = Z.WALL_BOTTOM; val h = 5.2f - Z.WALL_BOTTOM
        val n = 9
        for (k in 0 until n) {
            if (k % 2 == 0) det.color(col[0], col[1], col[2], 0.3f) else det.color(0.92f, 0.92f, 0.88f, 0.3f)
            val za = z0 + h * k / n
            det.frustum(x, y, za, 0.12f - 0.03f * k / n, 0.12f - 0.03f * (k + 1) / n, h / n, 7, capTop = k == n - 1)
        }
        det.color(col[0], col[1], col[2], 0.3f)
        det.frustum(x, y, z0 + h, 0.1f, 0.02f, 0.25f, 7)
    }

    // ------------------------------------------------------------------ roofs: hip / gable / flat over the oriented box
    /** Builds the roof and returns its height above `top` at any world point of the footprint. */
    private fun roof(b: BuildingData, st: Style, top: Float, seed01: Float): (Float, Float) -> Float {
        val n0 = b.ringSizes[0]
        // oriented bounding rectangle: best of the footprint's own edge directions
        var best = 1e18f; var ang = 0f; var cxB = 0f; var cyB = 0f; var hA = 1f; var hB = 1f
        for (i in 0 until n0) {
            val j = (i + 1) % n0
            val a = atan2(b.xy[j * 2 + 1] - b.xy[i * 2 + 1], b.xy[j * 2] - b.xy[i * 2])
            val c = cos(a); val s = sin(a)
            var x0 = 1e9f; var x1 = -1e9f; var y0 = 1e9f; var y1 = -1e9f
            for (k in 0 until n0) { val px = b.xy[k * 2] * c + b.xy[k * 2 + 1] * s; val py = -b.xy[k * 2] * s + b.xy[k * 2 + 1] * c
                x0 = min(x0, px); x1 = max(x1, px); y0 = min(y0, py); y1 = max(y1, py) }
            val area = (x1 - x0) * (y1 - y0)
            if (area < best) {
                best = area
                val mx = (x0 + x1) / 2; val my = (y0 + y1) / 2
                if (x1 - x0 >= y1 - y0) { ang = a; hA = (x1 - x0) / 2; hB = (y1 - y0) / 2; cxB = mx * c - my * s; cyB = mx * s + my * c }
                else { ang = a + PI.toFloat() / 2; hA = (y1 - y0) / 2; hB = (x1 - x0) / 2; cxB = mx * c - my * s; cyB = mx * s + my * c }
            }
        }
        val ex = cos(ang); val ey = sin(ang)
        val A = hA; val B = hB
        val type = if ((st.ind != 0 && !(st.ind == WestOverlay.B_SLAB && st.variant == 5)) || b.height < 5f) 2 else st.roof
        if (st.ind != 0) fac.style(-st.ind - st.variant * 0.1f, 0f, 0f, 0f)   // flat industrial roof (facade shader)
        val s = st.slope
        val cap = if (type == 2) 0f else min(B, (if (st.ind == WestOverlay.B_SLAB && st.variant == 5) 5.6f else 3.0f) / s)  // QA4 Questura: real pitched ridge, not a flat slab
        val lx = { x: Float, y: Float -> (x - cxB) * ex + (y - cyB) * ey }
        val ly = { x: Float, y: Float -> -(x - cxB) * ey + (y - cyB) * ex }
        val hFn: (Float, Float) -> Float = when (type) {
            0 -> { x, y -> s * max(0f, minOf(B - abs(ly(x, y)), A - abs(lx(x, y)), cap)) }
            1 -> { x, y -> s * max(0f, min(B - abs(ly(x, y)), cap)) }
            else -> { _, _ -> 0f }
        }
        // facets: convex region (local coords) + plane: z = s * (k0 + kx*lx + ky*ly), downslope direction (local)
        class Facet(val poly: FloatArray, val k0: Float, val kx: Float, val ky: Float, val dx: Float, val dy: Float)
        val c = cap
        val fs = ArrayList<Facet>()
        when (type) {
            0 -> {
                fs.add(Facet(floatArrayOf(-A, B, -A + c, B - c, A - c, B - c, A, B), B, 0f, -1f, 0f, 1f))
                fs.add(Facet(floatArrayOf(A, -B, A - c, -B + c, -A + c, -B + c, -A, -B), B, 0f, 1f, 0f, -1f))
                fs.add(Facet(floatArrayOf(A, B, A - c, B - c, A - c, -B + c, A, -B), A, -1f, 0f, 1f, 0f))
                fs.add(Facet(floatArrayOf(-A, -B, -A + c, -B + c, -A + c, B - c, -A, B), A, 1f, 0f, -1f, 0f))
                if (c < B - 0.01f) fs.add(Facet(floatArrayOf(-A + c, -B + c, -A + c, B - c, A - c, B - c, A - c, -B + c), c, 0f, 0f, 0f, 1f))
            }
            1 -> {
                fs.add(Facet(floatArrayOf(-A, B, -A, B - c, A, B - c, A, B), B, 0f, -1f, 0f, 1f))
                fs.add(Facet(floatArrayOf(A, -B, A, -B + c, -A, -B + c, -A, -B), B, 0f, 1f, 0f, -1f))
                if (c < B - 0.01f) fs.add(Facet(floatArrayOf(-A, -B + c, -A, B - c, A, B - c, A, -B + c), c, 0f, 0f, 0f, 1f))
            }
            else -> fs.add(Facet(floatArrayOf(-A - 1f, -B - 1f, -A - 1f, B + 1f, A + 1f, B + 1f, A + 1f, -B - 1f), 0f, 0f, 0f, 0f, 1f))
        }
        val tris = b.roofTris
        val bufA = FloatArray(64); val bufB = FloatArray(64)
        for (f in fs) {
            // world-space normal & uv frame of this facet
            val gx = f.kx * ex - f.ky * ey; val gy = f.kx * ey + f.ky * ex      // gradient of the plane (per metre) in world
            var nxw = -s * gx; var nyw = -s * gy; var nzw = 1f
            val nl = sqrt(nxw * nxw + nyw * nyw + nzw * nzw); nxw /= nl; nyw /= nl; nzw /= nl
            val ddx = f.dx * ex - f.dy * ey; val ddy = f.dx * ey + f.dy * ex     // downslope (world)
            for (k in tris.indices step 3) {
                // triangle in local coords, clipped against the facet's convex region
                var m = 0
                for (q in 0 until 3) { val vi = tris[k + q].toInt(); val x = b.xy[vi * 2]; val y = b.xy[vi * 2 + 1]; bufA[m * 2] = lx(x, y); bufA[m * 2 + 1] = ly(x, y); m++ }
                // orientation of the clip polygon
                val pp = f.poly; val pn = pp.size / 2
                var area = 0f
                for (q in 0 until pn) { val r = (q + 1) % pn; area += pp[q * 2] * pp[r * 2 + 1] - pp[r * 2] * pp[q * 2 + 1] }
                val sign = if (area >= 0) 1f else -1f
                var src = bufA; var dst = bufB
                for (q in 0 until pn) {
                    val r = (q + 1) % pn
                    val ax = pp[q * 2]; val ay = pp[q * 2 + 1]; val bx = pp[r * 2]; val by = pp[r * 2 + 1]
                    if (abs(bx - ax) + abs(by - ay) < 1e-5f) continue
                    var o = 0
                    fun inside(x: Float, y: Float) = sign * ((bx - ax) * (y - ay) - (by - ay) * (x - ax)) >= -1e-5f
                    for (v in 0 until m) {
                        val w = (v + 1) % m
                        val px = src[v * 2]; val py = src[v * 2 + 1]; val qx = src[w * 2]; val qy = src[w * 2 + 1]
                        val pin = inside(px, py); val qin = inside(qx, qy)
                        if (pin && o < 30) { dst[o * 2] = px; dst[o * 2 + 1] = py; o++ }
                        if (pin != qin && o < 30) {
                            val d1 = (bx - ax) * (py - ay) - (by - ay) * (px - ax); val d2 = (bx - ax) * (qy - ay) - (by - ay) * (qx - ax)
                            val tt = d1 / (d1 - d2)
                            dst[o * 2] = px + (qx - px) * tt; dst[o * 2 + 1] = py + (qy - py) * tt; o++
                        }
                    }
                    m = o; val tmp = src; src = dst; dst = tmp
                    if (m < 3) break
                }
                if (m < 3) continue
                // fan: lift to the facet plane, emit (CCW from above)
                fun emit(q: Int) {
                    val px = src[q * 2]; val py = src[q * 2 + 1]
                    val wx = cxB + px * ex - py * ey; val wy = cyB + px * ey + py * ex
                    val z = top + s * max(0f, f.k0 + f.kx * px + f.ky * py)
                    fac.v(wx, wy, z, nxw, nyw, nzw, wx * -ddy + wy * ddx, wx * ddx + wy * ddy, 0f, seed01, Kind.ROOF, 0f)
                }
                for (q in 1 until m - 1) {
                    val x0 = src[0]; val y0 = src[1]; val x1 = src[q * 2]; val y1 = src[q * 2 + 1]; val x2 = src[q * 2 + 2]; val y2 = src[q * 2 + 3]
                    val cr = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
                    if (abs(cr) < 1e-6f) continue
                    if (cr > 0) { emit(0); emit(q); emit(q + 1) } else { emit(0); emit(q + 1); emit(q) }
                }
            }
        }
        return hFn
    }

    // ------------------------------------------------------------------ roof furniture: chimneys, altane, antennas
    private fun roofProps(b: BuildingData, st: Style, top: Float, roofH: (Float, Float) -> Float) {
        val n = b.roofTris.size / 3
        if (n == 0) return
        if (st.ind != 0) { indRoofProps(b, st, top); return }
        if (b.height < 6f) return
        var area = 0f
        for (k in 0 until n) area += triArea(b, k)
        fun randomPoint(k0: Int): FloatArray {
            var pick = rnd(b.seed, k0) * area; var k = 0
            while (k < n - 1 && pick > triArea(b, k)) { pick -= triArea(b, k); k++ }
            val i0 = b.roofTris[k * 3].toInt(); val i1 = b.roofTris[k * 3 + 1].toInt(); val i2 = b.roofTris[k * 3 + 2].toInt()
            var u = rnd(b.seed, k0 + 1); var v = rnd(b.seed, k0 + 2); if (u + v > 1) { u = 1 - u; v = 1 - v }
            return floatArrayOf(b.xy[i0 * 2] + (b.xy[i1 * 2] - b.xy[i0 * 2]) * u + (b.xy[i2 * 2] - b.xy[i0 * 2]) * v,
                b.xy[i0 * 2 + 1] + (b.xy[i1 * 2 + 1] - b.xy[i0 * 2 + 1]) * u + (b.xy[i2 * 2 + 1] - b.xy[i0 * 2 + 1]) * v)
        }
        // chimneys: several Venetian shapes - funnel (a fumaiolo), inverted bell, cube with a little roof, plain stack
        val count = when { area < 50f -> if (rnd(b.seed, 1) < 0.6f) 1 else 0; area < 200f -> 1 + (rnd(b.seed, 2) * 2.5f).toInt(); else -> 2 + (rnd(b.seed, 3) * 4).toInt() }
        val shape = (rnd(b.seed, 9) * 4).toInt().coerceAtMost(3)
        for (c in 0 until count) {
            val p = randomPoint(10 + c * 3)
            val base = top + roofH(p[0], p[1])
            val col = Palette.CHIMNEY[(rnd(b.seed, 40 + c) * 3).toInt().coerceAtMost(2)]
            gen.mat(L.PLASTER0 + 2, col[0] * 1.25f, col[1] * 1.25f, col[2] * 1.25f)
            val h = 1.3f + rnd(b.seed, 50 + c) * 0.9f
            val rot = rnd(b.seed, 60 + c) * 1.57f
            gen.box(p[0], p[1], base - 0.3f + (h + 0.3f) / 2, 0.27f, 0.27f, (h + 0.3f) / 2, rot)
            val zt = base + h
            when ((shape + c) % 4) {
                0 -> { gen.frustum(p[0], p[1], zt, 0.22f, 0.58f, 0.75f, 8); gen.color(0.12f, 0.11f, 0.1f, 0f); gen.frustum(p[0], p[1], zt + 0.75f, 0.52f, 0.4f, 0.08f, 8) }
                1 -> { gen.frustum(p[0], p[1], zt, 0.3f, 0.48f, 0.35f, 8); gen.frustum(p[0], p[1], zt + 0.35f, 0.48f, 0.3f, 0.35f, 8); gen.color(0.12f, 0.11f, 0.1f, 0f); gen.frustum(p[0], p[1], zt + 0.7f, 0.3f, 0.2f, 0.05f, 8) }
                2 -> { gen.box(p[0], p[1], zt + 0.25f, 0.4f, 0.4f, 0.25f, rot); gen.mat(L.ROOF0, 1f, 1f, 1f); gen.frustum(p[0], p[1], zt + 0.5f, 0.55f, 0.05f, 0.35f, 4) }
                else -> { gen.color(0.12f, 0.11f, 0.1f, 0f); gen.box(p[0], p[1], zt + 0.04f, 0.3f, 0.3f, 0.04f, rot) }
            }
        }
        // altana: the wooden roof terrace on posts, typical of Venice
        if (st.type == 0 && area > 45f && rnd(b.seed, 70) < 0.24f) {
            val p = randomPoint(80)
            val h0 = top + roofH(p[0], p[1])
            val zDeck = top + max(roofH(p[0], p[1]) + 0.9f, 2.0f)
            val w = 1.4f + rnd(b.seed, 71) * 0.8f; val d = 1.1f + rnd(b.seed, 72) * 0.6f
            val rot = rnd(b.seed, 73) * 3.14f
            val c = cos(rot); val s = sin(rot)
            det.mat(L.PLANKS_OLD, 0.9f, 0.85f, 0.8f)
            det.box(p[0], p[1], zDeck, w, d, 0.05f, rot)
            for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) {
                val px = p[0] + c * sx * (w - 0.1f) - s * sy * (d - 0.1f); val py = p[1] + s * sx * (w - 0.1f) + c * sy * (d - 0.1f)
                val zb = top + roofH(px, py) - 0.1f
                det.box(px, py, (zb + zDeck + 1.0f) / 2, 0.06f, 0.06f, (zDeck + 1.0f - zb) / 2, rot)
            }
            for (sy in intArrayOf(-1, 1)) det.box(p[0] - s * sy * (d - 0.1f), p[1] + c * sy * (d - 0.1f), zDeck + 1.0f, w, 0.04f, 0.04f, rot)
            for (sx in intArrayOf(-1, 1)) det.box(p[0] + c * sx * (w - 0.1f), p[1] + s * sx * (w - 0.1f), zDeck + 1.0f, 0.04f, d, 0.04f, rot)
            for (sy in intArrayOf(-1, 1)) det.box(p[0] - s * sy * (d - 0.1f), p[1] + c * sy * (d - 0.1f), zDeck + 0.5f, w, 0.03f, 0.03f, rot)
            if (h0 < zDeck) { det.color(0.25f, 0.4f, 0.18f, 0f); det.box(p[0] + c * (w - 0.4f), p[1] + s * (w - 0.4f), zDeck + 0.2f, 0.2f, 0.2f, 0.15f, rot) }
        }
        // TV antennas
        if (rnd(b.seed, 90) < 0.35f) {
            val p = randomPoint(95)
            val base = top + roofH(p[0], p[1])
            det.color(0.55f, 0.56f, 0.58f, 0.6f)
            det.frustum(p[0], p[1], base, 0.025f, 0.02f, 2.6f, 4)
            val rot = rnd(b.seed, 96) * 3.14f
            for (k in 0..2) det.box(p[0], p[1], base + 1.8f + k * 0.3f, 0.5f - k * 0.1f, 0.01f, 0.01f, rot)
        }
    }

    /** Flat industrial roofs: HVAC plant, vents, skylight ridges, solar rows, rooftop parking. */
    private fun indRoofProps(b: BuildingData, st: Style, top: Float) {
        val n0 = b.ringSizes[0]
        var minX = 1e9f; var maxX = -1e9f; var minY = 1e9f; var maxY = -1e9f
        for (i in 0 until n0) { minX = min(minX, b.xy[i * 2]); maxX = max(maxX, b.xy[i * 2]); minY = min(minY, b.xy[i * 2 + 1]); maxY = max(maxY, b.xy[i * 2 + 1]) }
        fun inside(x: Float, y: Float): Boolean {
            var ins = false; var j = n0 - 1
            for (i in 0 until n0) {
                val xi = b.xy[i * 2]; val yi = b.xy[i * 2 + 1]; val xj = b.xy[j * 2]; val yj = b.xy[j * 2 + 1]
                if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) ins = !ins
                j = i
            }
            return ins
        }
        val area = (maxX - minX) * (maxY - minY)
        if (st.ind == WestOverlay.B_SLAB && st.variant == 5) {
            // QA5 Questura: pitched terracotta roof ring round the courtyard (outer slope,
            // ridge, inner slope) + chimneys -- the bbox-facet roof read as a flat slab
            // oriented frame from the longest outer wall (the axis-aligned bbox of this
            // rotated block overhangs the footprint by tens of metres)
            var ang = 0f; var bestL = 0f
            for (i in 0 until n0) {
                val j = (i + 1) % n0
                val dx = b.xy[j * 2] - b.xy[i * 2]; val dy = b.xy[j * 2 + 1] - b.xy[i * 2 + 1]
                val l = hypot(dx, dy); if (l > bestL) { bestL = l; ang = atan2(dy, dx) }
            }
            val ca = cos(ang); val sa = sin(ang)
            val bcx = (minX + maxX) / 2; val bcy = (minY + maxY) / 2
            var u0 = 1e9f; var u1 = -1e9f; var v0 = 1e9f; var v1 = -1e9f
            for (i in 0 until n0) {
                val dx = b.xy[i * 2] - bcx; val dy = b.xy[i * 2 + 1] - bcy
                val u = dx * ca + dy * sa; val v = -dx * sa + dy * ca
                u0 = min(u0, u); u1 = max(u1, u); v0 = min(v0, v); v1 = max(v1, v)
            }
            val insetO = 0.4f; val insetR = 7.5f; val insetI = 14.5f
            fun pt(u: Float, v: Float, z: Float) = Vec3(bcx + ca * u - sa * v, bcy + sa * u + ca * v, z)
            fun rect(inset: Float, z: Float) = arrayOf(
                pt(u0 + inset, v0 + inset, z), pt(u1 - inset, v0 + inset, z),
                pt(u1 - inset, v1 - inset, z), pt(u0 + inset, v1 - inset, z))
            val o = rect(insetO, top + 0.15f); val r = rect(insetR, top + 3.6f); val i2 = rect(insetI, top + 0.55f)
            gen.mat(L.ROOF0, 0.82f, 0.76f, 0.70f)
            for (k in 0..3) {
                val j = (k + 1) % 4
                gen.quad(o[k], o[j], r[j], r[k])          // outer slope
                gen.quad(r[k], r[j], i2[j], i2[k])        // inner (courtyard) slope
            }
            gen.color(0.30f, 0.16f, 0.11f, 0.1f)          // ridge caps
            for (k in 0..3) {
                val j = (k + 1) % 4
                gen.box((r[k].x + r[j].x) / 2, (r[k].y + r[j].y) / 2, top + 3.68f,
                    hypot(r[j].x - r[k].x, r[j].y - r[k].y) / 2, 0.22f, 0.10f, atan2(r[j].y - r[k].y, r[j].x - r[k].x))
            }
            gen.mat(L.PLASTER0 + 2, 0.72f, 0.55f, 0.46f)  // chimneys on the ridge
            for (f in floatArrayOf(0.22f, 0.5f, 0.78f)) for (side in 0..1) {
                val p = pt(u0 + insetR + f * (u1 - u0 - 2 * insetR), if (side == 0) v0 + insetR else v1 - insetR, top)
                gen.box(p.x, p.y, top + 4.15f, 0.42f, 0.42f, 0.85f, ang)
                gen.frustum(p.x, p.y, top + 5.0f, 0.34f, 0.62f, 0.55f, 8)
            }
            return
        }
        // HVAC boxes and vent stacks, scattered but kept off the parapet
        val plant = (area / 900f).toInt().coerceIn(1, 14)
        for (k in 0 until plant) {
            val x = minX + (0.12f + 0.76f * rnd(b.seed, 300 + k)) * (maxX - minX)
            val y = minY + (0.12f + 0.76f * rnd(b.seed, 340 + k)) * (maxY - minY)
            if (!inside(x, y)) continue
            if (rnd(b.seed, 380 + k) < 0.65f) {
                gen.color(0.30f, 0.31f, 0.33f, 0.4f)
                gen.box(x, y, top + 0.55f, 1.1f + rnd(b.seed, 390 + k) * 1.4f, 0.8f, 0.55f, rnd(b.seed, 395 + k) * 1.57f)
                gen.color(0.14f, 0.15f, 0.16f, 0.4f)
                gen.frustum(x, y, top + 1.1f, 0.32f, 0.32f, 0.25f, 8)
            } else {
                gen.color(0.28f, 0.29f, 0.30f, 0.45f)
                gen.frustum(x, y, top, 0.22f, 0.18f, 1.5f, 7)
                gen.frustum(x, y, top + 1.5f, 0.42f, 0.10f, 0.35f, 7)
            }
        }
        if (st.ind == WestOverlay.B_WAREHOUSE || st.ind == WestOverlay.B_TERMINAL) {
            // skylight ridges along the building's long axis (its longest wall), kept inside the footprint
            var ang = 0f; var best = 0f
            for (i in 0 until n0) {
                val j = (i + 1) % n0
                val dx = b.xy[j * 2] - b.xy[i * 2]; val dy = b.xy[j * 2 + 1] - b.xy[i * 2 + 1]
                val l = hypot(dx, dy); if (l > best) { best = l; ang = atan2(dy, dx) }
            }
            val ca = cos(ang); val sa = sin(ang)
            val cx = (minX + maxX) / 2; val cy = (minY + maxY) / 2
            val rows = ((min(maxX - minX, maxY - minY)) / 16f).toInt().coerceIn(1, 4)
            for (r in 0 until rows) {
                val off = (r - (rows - 1) / 2f) * 13f
                var u = -best / 2 + 10f
                while (u < best / 2 - 9f) {
                    val x = cx + ca * u - sa * off; val y = cy + sa * u + ca * off
                    if (inside(x, y) && inside(x + ca * 5f, y + sa * 5f) && inside(x - ca * 5f, y - sa * 5f)) {
                        gen.color(0.30f, 0.30f, 0.29f, 0.4f)   // neutral kerb frame (QA3)
                        gen.box(x, y, top + 0.16f, 5.15f, 1.20f, 0.16f, ang)
                        gen.color(0.045f, 0.052f, 0.058f, 0.7f)   // neutral grey skylight, no blue diamonds (QA3)
                        gen.box(x, y, top + 0.38f, 5f, 1.05f, 0.22f, ang)
                        gen.color(0.30f, 0.31f, 0.32f, 0.5f)   // centre ridge bar
                        gen.box(x, y, top + 0.62f, 5f, 0.09f, 0.05f, ang)
                    }
                    u += 17f
                }
            }
        }
        if (st.ind == WestOverlay.B_DECK) {   // QA3: terminals get neutral skylights/HVAC only, no rooftop cars/canopies
            // Rooftop parking + solar canopies in the building's own frame (longest wall), as
            // deterministic ROWS over the whole roof: full car rows with narrow canopy strips
            // between them. QA2: the old random either/or grid hit its 160 cap in the first
            // third of big roofs (Tronchetto/Autorimessa south ends stood blank) and the panel
            // tables read as solid blue slabs.
            var ang = 0f; var best = 0f
            for (i in 0 until n0) {
                val j = (i + 1) % n0
                val dx = b.xy[j * 2] - b.xy[i * 2]; val dy = b.xy[j * 2 + 1] - b.xy[i * 2 + 1]
                val l = hypot(dx, dy); if (l > best) { best = l; ang = atan2(dy, dx) }
            }
            val ca = cos(ang); val sa = sin(ang)
            val cx = (minX + maxX) / 2; val cy = (minY + maxY) / 2
            var u0 = 1e9f; var u1 = -1e9f; var v0 = 1e9f; var v1 = -1e9f
            for (i in 0 until n0) {
                val dx = b.xy[i * 2] - cx; val dy = b.xy[i * 2 + 1] - cy
                val u = dx * ca + dy * sa; val v = -dx * sa + dy * ca
                u0 = min(u0, u); u1 = max(u1, u); v0 = min(v0, v); v1 = max(v1, v)
            }
            fun corner(gx: Float, gy: Float, du: Float, dv: Float) = inside(gx + ca * du - sa * dv, gy + sa * du + ca * dv)
            // QA4 desaturated roof cars (saturated primaries + near-white read as toys from above)
            val cols = arrayOf(floatArrayOf(0.40f,0.40f,0.39f), floatArrayOf(0.40f,0.40f,0.39f), floatArrayOf(0.27f,0.28f,0.29f),
                               floatArrayOf(0.16f,0.17f,0.18f), floatArrayOf(0.030f,0.032f,0.038f), floatArrayOf(0.105f,0.038f,0.035f),
                               floatArrayOf(0.038f,0.055f,0.090f), floatArrayOf(0.085f,0.09f,0.10f))
            var cars = 0; var panels = 0; var row = 0
            var v = v0 + 4.5f
            while (v < v1 - 4f) {
                val canopyRow = row % 3 == 1
                if (canopyRow) {
                    var u = u0 + 8f
                    while (u < u1 - 7f && panels < 220) {
                        val gx = cx + ca * u - sa * v; val gy = cy + sa * u + ca * v
                        if (corner(gx, gy, 6.4f, 1.5f) && corner(gx, gy, -6.4f, 1.5f) && corner(gx, gy, 6.4f, -1.5f) && corner(gx, gy, -6.4f, -1.5f)) {
                            gen.color(0.07f, 0.075f, 0.08f, 0.4f)
                            for (du in floatArrayOf(-5.8f, 5.8f)) for (dv in floatArrayOf(-1.15f, 1.15f)) {
                                val px = gx + ca * du - sa * dv; val py = gy + sa * du + ca * dv
                                gen.frustum(px, py, top, 0.07f, 0.07f, if (dv < 0) 1.9f else 2.5f, 5)
                            }
                            fun pt(du: Float, dv: Float, z: Float) = Vec3(gx + ca * du - sa * dv, gy + sa * du + ca * dv, z)
                            gen.color(0.040f, 0.050f, 0.060f, 0.35f)   // QA4 solar grey-blue desaturated (navy lanes)
                            gen.quad(pt(-6.4f, -2.2f, top + 1.85f), pt(6.4f, -2.2f, top + 1.85f),
                                     pt(6.4f, 2.2f, top + 2.75f), pt(-6.4f, 2.2f, top + 2.75f))
                            gen.quad(pt(6.4f, -2.2f, top + 1.85f), pt(-6.4f, -2.2f, top + 1.85f),
                                     pt(-6.4f, 2.2f, top + 2.75f), pt(6.4f, 2.2f, top + 2.75f))
                            gen.color(0.16f, 0.17f, 0.18f, 0.4f)       // frame rails, both edges + seam
                            for ((dv, dz) in arrayOf(-2.2f to 1.83f, -0.73f to 2.13f, 0.73f to 2.43f, 2.2f to 2.77f))
                                gen.box(gx - sa * dv, gy + ca * dv, top + dz, 6.4f, 0.06f, 0.05f, ang)
                            panels++
                        }
                        u += 13.5f
                    }
                } else {
                    var u = u0 + 4f
                    while (u < u1 - 3.5f && cars < 760) {
                        val gx = cx + ca * u - sa * v; val gy = cy + sa * u + ca * v
                        val seed = b.seed + (u * 7f).toInt() * 31 + (v * 11f).toInt()
                        if (rnd(seed, 1) < 0.92f && corner(gx, gy, 1.4f, 2.4f) && corner(gx, gy, -1.4f, 2.4f) &&
                            corner(gx, gy, 1.4f, -2.4f) && corner(gx, gy, -1.4f, -2.4f)) {
                            val c = cols[(rnd(seed, 2) * cols.size).toInt().coerceAtMost(cols.size - 1)]
                            val rot = ang + PI.toFloat() / 2 + if (row % 2 == 0) 0f else PI.toFloat()
                            gen.color(c[0], c[1], c[2], 0.55f); gen.box(gx, gy, top + 0.42f, 2.15f, 0.88f, 0.30f, rot)
                            gen.color(0.006f, 0.014f, 0.026f, 0.85f); gen.box(gx, gy, top + 0.92f, 1.05f, 0.78f, 0.24f, rot)
                            gen.color(c[0], c[1], c[2], 0.55f); gen.box(gx, gy, top + 1.18f, 0.95f, 0.74f, 0.045f, rot)
                            cars++
                        }
                        u += 3.1f
                    }
                }
                v += 6.4f; row++
            }
            // QA3 Autorimessa ramp: a sloped ramp along the roof edge with cars on it, in the
            // generic mesh so it reads in Semplice too (detail mesh is near-only)
            run {
                val ru0 = u0 + 7f; val ru1 = u1 - 7f; val rv = v0 + 3.4f
                if (ru1 - ru0 > 26f) {
                    fun rp(u: Float, dv: Float, z: Float) = Vec3(cx + ca * u - sa * (rv + dv), cy + sa * u + ca * (rv + dv), z)
                    val zTop = top - 0.15f; val zBot = max(Z.GROUND + 0.4f, top - 7.5f)
                    if (corner(cx + ca * ru0 - sa * rv, cy + sa * ru0 + ca * rv, 0f, -2.6f) &&
                        corner(cx + ca * ru1 - sa * rv, cy + sa * ru1 + ca * rv, 0f, 2.6f)) {
                        gen.color(0.075f, 0.078f, 0.085f, 0.05f)   // asphalt ramp
                        gen.quad(rp(ru0, -2.6f, zBot), rp(ru1, -2.6f, zTop), rp(ru1, 2.6f, zTop), rp(ru0, 2.6f, zBot))
                        gen.color(0.30f, 0.30f, 0.29f, 0.05f)      // parapets
                        for (dv in floatArrayOf(-2.6f, 2.6f)) {
                            gen.quad(rp(ru0, dv, zBot), rp(ru1, dv, zTop), rp(ru1, dv, zTop + 0.85f), rp(ru0, dv, zBot + 0.85f))
                            gen.quad(rp(ru1, dv, zTop), rp(ru0, dv, zBot), rp(ru0, dv, zBot + 0.85f), rp(ru1, dv, zTop + 0.85f))
                        }
                        gen.color(0.55f, 0.55f, 0.53f, 0.1f)       // centre line dashes on the ramp
                        var du = ru0 + 3f
                        while (du < ru1 - 3f) {
                            val f0 = (du - ru0) / (ru1 - ru0); val f1 = (du + 2.4f - ru0) / (ru1 - ru0)
                            gen.quad(rp(du, -0.09f, zBot + (zTop - zBot) * f0 + 0.03f), rp(du + 2.4f, -0.09f, zBot + (zTop - zBot) * f1 + 0.03f),
                                     rp(du + 2.4f, 0.09f, zBot + (zTop - zBot) * f1 + 0.03f), rp(du, 0.09f, zBot + (zTop - zBot) * f0 + 0.03f))
                            du += 6f
                        }
                        var cu = ru0 + 6f; var ci = 0
                        while (cu < ru1 - 5f) {   // cars climbing the ramp
                            val f = (cu - ru0) / (ru1 - ru0); val cz = zBot + (zTop - zBot) * f
                            val gx = cx + ca * cu - sa * rv; val gy = cy + sa * cu + ca * rv
                            val c = cols[(ci * 3 + 1) % cols.size]
                            gen.color(c[0], c[1], c[2], 0.55f); gen.box(gx, gy, cz + 0.48f, 2.15f, 0.88f, 0.30f, ang)
                            gen.color(0.006f, 0.014f, 0.026f, 0.85f); gen.box(gx, gy, cz + 0.98f, 1.05f, 0.78f, 0.24f, ang)
                            gen.color(c[0], c[1], c[2], 0.55f); gen.box(gx, gy, cz + 1.24f, 0.95f, 0.74f, 0.045f, ang)
                            cu += 11f; ci++
                        }
                    }
                }
            }
        }
    }

    /** Campanile: brick shaft (facade shader draws lesene and the belfry arcade), stone cornice, spire. */
    private fun tower(b: BuildingData, tileOx: Float = 0f) {
        val n = b.ringSizes[0]
        val total = Z.GROUND + b.height
        val r = rnd(b.seed, 5)
        val spireH = b.height * (0.20f + 0.08f * r)
        val top = total - spireH
        val seed01 = (b.seed and 0xffff) / 65535f
        fac.style(0f, 0f, 0f, 0f)
        for (i in 0 until n) {
            val j = (i + 1) % n
            val ax = b.xy[i * 2]; val ay = b.xy[i * 2 + 1]; val bx = b.xy[j * 2]; val by = b.xy[j * 2 + 1]
            val dx = bx - ax; val dy = by - ay; val len = sqrt(dx * dx + dy * dy)
            if (len < 0.05f) continue
            val nx = dy / len; val ny = -dx / len
            val z0 = Z.WALL_BOTTOM; val z1 = top - 0.32f
            fac.v(ax, ay, z0, nx, ny, 0f, 0f, z0, len, seed01, Kind.TOWER, top)
            fac.v(bx, by, z0, nx, ny, 0f, len, z0, len, seed01, Kind.TOWER, top)
            fac.v(bx, by, z1, nx, ny, 0f, len, z1, len, seed01, Kind.TOWER, top)
            fac.v(ax, ay, z0, nx, ny, 0f, 0f, z0, len, seed01, Kind.TOWER, top)
            fac.v(bx, by, z1, nx, ny, 0f, len, z1, len, seed01, Kind.TOWER, top)
            fac.v(ax, ay, z1, nx, ny, 0f, 0f, z1, len, seed01, Kind.TOWER, top)
        }
        cornice(b, 0, n, top, seed01, null)
        var cx = 0f; var cy = 0f
        for (i in 0 until n) { cx += b.xy[i * 2]; cy += b.xy[i * 2 + 1] }
        cx /= n; cy /= n
        when { cx + tileOx < -1400f -> gen.mat(L.LEAD, 0.62f, 0.66f, 0.64f)  // QA4 west spires: muted lead, no orange cone
            r < 0.35f -> gen.mat(L.LEAD, 0.55f, 0.82f, 0.70f); r < 0.7f -> gen.mat(L.BRICK0, 0.95f, 0.85f, 0.8f); else -> gen.mat(L.LEAD, 0.9f, 0.9f, 0.92f) }
        val apex = total
        for (i in 0 until n) {
            val j = (i + 1) % n
            val ax = cx + (b.xy[i * 2] - cx) * 0.86f; val ay = cy + (b.xy[i * 2 + 1] - cy) * 0.86f
            val bx = cx + (b.xy[j * 2] - cx) * 0.86f; val by = cy + (b.xy[j * 2 + 1] - cy) * 0.86f
            gen.tri(ax, ay, top, bx, by, top, cx, cy, apex)
        }
        gen.mat(L.ISTRIAN, 1f, 1f, 1f)
        gen.frustum(cx, cy, apex - 0.2f, 0.18f, 0.05f, 1.6f, 6)   // finial
    }

    private fun cornice(b: BuildingData, start: Int, n: Int, top: Float, seed01: Float, st: Style?) {
        if (st != null && st.ind != 0 && !(st.ind == WestOverlay.B_SLAB && st.variant == 5)) {
            // flat-roof parapet (Questura keeps its stone cornice under the pitched roof): a plain upstand band round the edge, no stone cornice
            val tint = when (st.ind) { WestOverlay.B_DECK -> 0.62f; WestOverlay.B_SLAB -> 0.58f; else -> 0.52f }
            gen.mat(L.ISTRIAN_WORN, tint, tint, tint * 0.98f)
            for (i in 0 until n) {
                val j = (i + 1) % n
                val ax = b.xy[(start + i) * 2]; val ay = b.xy[(start + i) * 2 + 1]
                val bx = b.xy[(start + j) * 2]; val by = b.xy[(start + j) * 2 + 1]
                val len = hypot(bx - ax, by - ay); if (len < 0.1f) continue
                gen.box((ax + bx) / 2, (ay + by) / 2, top + 0.24f, len / 2 + 0.12f, 0.15f, 0.30f, atan2(by - ay, bx - ax))
            }
            return
        }
        // palazzi: deep dentilled stone cornice; plain houses: a slim eave
        val over = when (st?.type) { null -> 0.28f; 0 -> 0.22f + rnd(b.seed, 77) * 0.1f; 4 -> 0.32f; else -> 0.42f }
        fac.style(0f, 0f, 0f, 0f)
        val ox = FloatArray(n); val oy = FloatArray(n)
        for (i in 0 until n) {
            val p = (i - 1 + n) % n; val q = (i + 1) % n
            val x = b.xy[(start + i) * 2]; val y = b.xy[(start + i) * 2 + 1]
            var e1x = x - b.xy[(start + p) * 2]; var e1y = y - b.xy[(start + p) * 2 + 1]
            var e2x = b.xy[(start + q) * 2] - x; var e2y = b.xy[(start + q) * 2 + 1] - y
            val l1 = sqrt(e1x * e1x + e1y * e1y).coerceAtLeast(1e-6f); val l2 = sqrt(e2x * e2x + e2y * e2y).coerceAtLeast(1e-6f)
            e1x /= l1; e1y /= l1; e2x /= l2; e2y /= l2
            var mx = e1y + e2y; var my = -e1x - e2x
            val ml = sqrt(mx * mx + my * my)
            if (ml < 1e-4f) { mx = e1y; my = -e1x } else { mx /= ml; my /= ml }
            val cosHalf = (mx * e1y - my * e1x).coerceAtLeast(0.35f)
            ox[i] = x + mx * over / cosHalf; oy[i] = y + my * over / cosHalf
        }
        val zb = top - 0.32f
        for (i in 0 until n) {
            val j = (i + 1) % n
            val ax = b.xy[(start + i) * 2]; val ay = b.xy[(start + i) * 2 + 1]; val bx = b.xy[(start + j) * 2]; val by = b.xy[(start + j) * 2 + 1]
            val dx = bx - ax; val dy = by - ay; val len = sqrt(dx * dx + dy * dy)
            if (len < 0.05f) continue
            val nx = dy / len; val ny = -dx / len
            fq(ax, ay, zb, bx, by, zb, ox[j], oy[j], zb + 0.12f, ox[i], oy[i], zb + 0.12f, nx * 0.4f, ny * 0.4f, -0.9f, len, seed01)
            fq(ox[i], oy[i], zb + 0.12f, ox[j], oy[j], zb + 0.12f, ox[j], oy[j], top, ox[i], oy[i], top, nx, ny, 0f, len, seed01)
            fq(ox[i], oy[i], top, ox[j], oy[j], top, bx, by, top, ax, ay, top, 0f, 0f, 1f, len, seed01)
        }
    }

    private fun fq(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float, dx: Float, dy: Float, dz: Float,
                   nx: Float, ny: Float, nz: Float, len: Float, seed01: Float) {
        val k = Kind.CORNICE
        fac.v(ax, ay, az, nx, ny, nz, 0f, az, len, seed01, k, 0f); fac.v(bx, by, bz, nx, ny, nz, len, bz, len, seed01, k, 0f); fac.v(cx, cy, cz, nx, ny, nz, len, cz, len, seed01, k, 0f)
        fac.v(ax, ay, az, nx, ny, nz, 0f, az, len, seed01, k, 0f); fac.v(cx, cy, cz, nx, ny, nz, len, cz, len, seed01, k, 0f); fac.v(dx, dy, dz, nx, ny, nz, 0f, dz, len, seed01, k, 0f)
    }

    private fun triArea(b: BuildingData, k: Int): Float {
        val i0 = b.roofTris[k * 3].toInt(); val i1 = b.roofTris[k * 3 + 1].toInt(); val i2 = b.roofTris[k * 3 + 2].toInt()
        return abs((b.xy[i1 * 2] - b.xy[i0 * 2]) * (b.xy[i2 * 2 + 1] - b.xy[i0 * 2 + 1]) - (b.xy[i2 * 2] - b.xy[i0 * 2]) * (b.xy[i1 * 2 + 1] - b.xy[i0 * 2 + 1])) / 2
    }

    // ------------------------------------------------------------------ quay walls (fondamenta edges)
    private fun quay(p: FloatArray) {
        val n = p.size / 2
        if (n < 2) return
        // per-vertex mitred normal (water side) so the stone coping is continuous
        val mx = FloatArray(n); val my = FloatArray(n)
        for (i in 0 until n) {
            var sx = 0f; var sy = 0f
            if (i > 0) { val dx = p[i * 2] - p[i * 2 - 2]; val dy = p[i * 2 + 1] - p[i * 2 - 1]; val l = hypot(dx, dy).coerceAtLeast(1e-6f); sx += dy / l; sy += -dx / l }
            if (i < n - 1) { val dx = p[i * 2 + 2] - p[i * 2]; val dy = p[i * 2 + 3] - p[i * 2 + 1]; val l = hypot(dx, dy).coerceAtLeast(1e-6f); sx += dy / l; sy += -dx / l }
            val l = hypot(sx, sy).coerceAtLeast(1e-6f); mx[i] = sx / l; my[i] = sy / l
            if (i in 1 until n - 1) {
                val dx = p[i * 2 + 2] - p[i * 2]; val dy = p[i * 2 + 3] - p[i * 2 + 1]; val ll = hypot(dx, dy).coerceAtLeast(1e-6f)
                val c = (mx[i] * dy / ll - my[i] * dx / ll).coerceAtLeast(0.5f)
                mx[i] /= c; my[i] /= c
            }
        }
        var u = 0f
        val o = 0.08f; val wdt = 0.58f; val zt = Z.GROUND + 0.07f  // QA4 wider coping: quay edge reads continuous, not jagged
        for (i in 0 until n - 1) {
            val ax = p[i * 2]; val ay = p[i * 2 + 1]; val bx = p[i * 2 + 2]; val by = p[i * 2 + 3]
            val dx = bx - ax; val dy = by - ay; val len = sqrt(dx * dx + dy * dy)
            if (len < 0.01f) continue
            val nx = dy / len; val ny = -dx / len // water side
            val z0 = Z.WALL_BOTTOM; val z1 = Z.GROUND - 0.2f
            fac.v(ax, ay, z0, nx, ny, 0f, u, z0, len, 0f, Kind.QUAY, 0f); fac.v(bx, by, z0, nx, ny, 0f, u + len, z0, len, 0f, Kind.QUAY, 0f); fac.v(bx, by, z1, nx, ny, 0f, u + len, z1, len, 0f, Kind.QUAY, 0f)
            fac.v(ax, ay, z0, nx, ny, 0f, u, z0, len, 0f, Kind.QUAY, 0f); fac.v(bx, by, z1, nx, ny, 0f, u + len, z1, len, 0f, Kind.QUAY, 0f); fac.v(ax, ay, z1, nx, ny, 0f, u, z1, len, 0f, Kind.QUAY, 0f)
            // Istrian stone coping: continuous, mitred, projecting 5 cm over the water
            gen.color(Palette.ISTRIAN)
            val aox = ax + mx[i] * o; val aoy = ay + my[i] * o; val box = bx + mx[i + 1] * o; val boy = by + my[i + 1] * o
            val aix = ax - mx[i] * wdt; val aiy = ay - my[i] * wdt; val bix = bx - mx[i + 1] * wdt; val biy = by - my[i + 1] * wdt
            gen.quad(Vec3(aox, aoy, zt), Vec3(box, boy, zt), Vec3(bix, biy, zt), Vec3(aix, aiy, zt))
            gen.quad(Vec3(aox, aoy, Z.GROUND - 0.22f), Vec3(box, boy, Z.GROUND - 0.22f), Vec3(box, boy, zt), Vec3(aox, aoy, zt))
            gen.quad(Vec3(ax, ay, Z.GROUND - 0.22f), Vec3(bx, by, Z.GROUND - 0.22f), Vec3(box, boy, Z.GROUND - 0.22f), Vec3(aox, aoy, Z.GROUND - 0.22f))
            // tidal step projecting over the water below the coping (boat-level quay detail)
            gen.mat(L.ISTRIAN_WORN, 0.82f, 0.82f, 0.80f)
            val sox = ax + mx[i] * 0.30f; val soy = ay + my[i] * 0.30f; val sbx = bx + mx[i + 1] * 0.30f; val sby = by + my[i + 1] * 0.30f
            gen.quad(Vec3(sox, soy, Z.GROUND - 0.62f), Vec3(sbx, sby, Z.GROUND - 0.62f), Vec3(bx, by, Z.GROUND - 0.62f), Vec3(ax, ay, Z.GROUND - 0.62f))
            gen.quad(Vec3(sox, soy, Z.GROUND - 0.88f), Vec3(sbx, sby, Z.GROUND - 0.88f), Vec3(sbx, sby, Z.GROUND - 0.62f), Vec3(sox, soy, Z.GROUND - 0.62f))
            u += len
        }
    }

    // ------------------------------------------------------------------ piers / docks
    /** NW Tronchetto marina: the map's pier outline is a floating rectangular frame; the hero
     *  chunk builds real finger piers + boats there instead (QA3 no frame) */
    private fun inMarina(t: TileData, xy: FloatArray): Boolean {
        if (xy.isEmpty()) return false
        var cx = 0f; var cy = 0f; val n = xy.size / 2
        for (i in 0 until n) { cx += xy[i * 2]; cy += xy[i * 2 + 1] }
        val wx = t.ox + cx / n; val wy = t.oy + cy / n
        return wx in -2700f..-2400f && wy in 1075f..1290f
    }

    private fun linePier(p: LineData) {
        val n = p.xy.size / 2
        val hw = (p.width / 2).coerceIn(0.95f, 4f)
        val z = 0.85f
        for (i in 0 until n - 1) {
            val ax = p.xy[i * 2]; val ay = p.xy[i * 2 + 1]; val bx = p.xy[i * 2 + 2]; val by = p.xy[i * 2 + 3]
            val len = hypot(bx - ax, by - ay); if (len < 0.05f) continue
            val nx = -(by - ay) / len; val ny = (bx - ax) / len
            gen.mat(L.PLANKS, 0.85f, 0.78f, 0.70f)
            gen.quad(Vec3(ax - nx * hw, ay - ny * hw, z), Vec3(bx - nx * hw, by - ny * hw, z), Vec3(bx + nx * hw, by + ny * hw, z), Vec3(ax + nx * hw, ay + ny * hw, z))
            gen.color(Palette.WOOD_DARK)
            gen.quad(Vec3(ax - nx * hw, ay - ny * hw, -0.25f), Vec3(bx - nx * hw, by - ny * hw, -0.25f), Vec3(bx - nx * hw, by - ny * hw, z), Vec3(ax - nx * hw, ay - ny * hw, z))
            gen.quad(Vec3(bx + nx * hw, by + ny * hw, -0.25f), Vec3(ax + nx * hw, ay + ny * hw, -0.25f), Vec3(ax + nx * hw, ay + ny * hw, z), Vec3(bx + nx * hw, by + ny * hw, z))
            val posts = max(1, (len / 2.4f).toInt())
            for (k in 0..posts) {
                val f = k.toFloat() / posts
                val x = ax + (bx - ax) * f; val y = ay + (by - ay) * f
                // tarred piles in pairs, the outer ones taller (mooring posts), green slime at the waterline
                for (s in intArrayOf(-1, 1)) {
                    gen.color(0.20f, 0.17f, 0.14f, 0.1f)
                    gen.frustum(x + nx * (hw + 0.1f) * s, y + ny * (hw + 0.1f) * s, Z.WALL_BOTTOM, 0.13f, 0.12f, 1.3f - Z.WALL_BOTTOM + (if (k % 2 == 0) 0.9f else 0.15f), 7)
                    gen.color(0.16f, 0.24f, 0.13f, 0f)
                    gen.frustum(x + nx * (hw + 0.1f) * s, y + ny * (hw + 0.1f) * s, -0.15f, 0.145f, 0.14f, 0.35f, 7, capTop = false)
                }
            }
        }
    }

    private fun polyPier(p: PolyData) {
        val z = 0.85f
        gen.color(Palette.WOOD_DECK)
        for (k in p.tris.indices step 3) {
            val a = p.tris[k].toInt(); val b = p.tris[k + 1].toInt(); val c = p.tris[k + 2].toInt()
            var bx = p.xy[b * 2]; var by = p.xy[b * 2 + 1]; var cx = p.xy[c * 2]; var cy = p.xy[c * 2 + 1]
            val ar = (bx - p.xy[a * 2]) * (cy - p.xy[a * 2 + 1]) - (cx - p.xy[a * 2]) * (by - p.xy[a * 2 + 1])
            if (ar < 0) { val tx = bx; val ty = by; bx = cx; by = cy; cx = tx; cy = ty }
            gen.tri(p.xy[a * 2], p.xy[a * 2 + 1], z, bx, by, z, cx, cy, z)
        }
        val n = p.xy.size / 2
        gen.color(Palette.WOOD_DARK)
        for (i in 0 until n) {
            val j = (i + 1) % n
            val ax = p.xy[i * 2]; val ay = p.xy[i * 2 + 1]; val bx = p.xy[j * 2]; val by = p.xy[j * 2 + 1]
            gen.quad(Vec3(ax, ay, -0.25f), Vec3(bx, by, -0.25f), Vec3(bx, by, z), Vec3(ax, ay, z))
            gen.quad(Vec3(bx, by, -0.25f), Vec3(ax, ay, -0.25f), Vec3(ax, ay, z), Vec3(bx, by, z))
        }
        gen.color(Palette.WOOD_POLE)
        for (i in 0 until n) {
            val j = (i + 1) % n
            val ax = p.xy[i * 2]; val ay = p.xy[i * 2 + 1]; val bx = p.xy[j * 2]; val by = p.xy[j * 2 + 1]
            val len = hypot(bx - ax, by - ay); val posts = max(1, (len / 3.2f).toInt())
            for (k in 0 until posts) {
                val f = k.toFloat() / posts
                gen.frustum(ax + (bx - ax) * f, ay + (by - ay) * f, Z.WALL_BOTTOM, 0.13f, 0.12f, 1.45f - Z.WALL_BOTTOM, 6)
            }
        }
    }

    // ------------------------------------------------------------------ trees
    private fun treeKind(wx: Float, wy: Float, s: Int): Int = when {
        Places.inside(Places.santElena, wx, wy) -> if (rnd(s, 9) < 0.85f) 1 else 0     // umbrella pines
        Places.inside(Places.giardini, wx, wy) || Places.inside(Places.napoleonici, wx, wy) -> if (rnd(s, 9) < 0.12f) 1 else 0
        WestOverlay.inWest(wx, wy) -> 3   // Tronchetto/port: small quay plane trees, not park blobs (Bhoom)
        else -> if (rnd(s, 9) < 0.3f) 2 else 0
    }

    /** Parks: planted on a jittered grid over the grass (dense in the Giardini, tall stone pines at Sant'Elena). */
    /** Trees in the private courtyards and gardens enclosed by buildings (the holes of building outlines): from the
     *  canals you see their crowns over the walls, a very Venetian sight. */
    private fun courtyardTrees(t: TileData) {
        for ((bi, b) in t.buildings.withIndex()) {
            if (b.ringSizes.size < 2) continue
            var start = b.ringSizes[0]
            for (ri in 1 until b.ringSizes.size) {
                val n = b.ringSizes[ri]
                var area = 0f; var cx = 0f; var cy = 0f
                for (i in 0 until n) {
                    val ax = b.xy[(start + i) * 2]; val ay = b.xy[(start + i) * 2 + 1]
                    val bx = b.xy[(start + (i + 1) % n) * 2]; val by = b.xy[(start + (i + 1) % n) * 2 + 1]
                    area += ax * by - bx * ay; cx += ax; cy += ay
                }
                area = abs(area) / 2; cx /= n; cy /= n
                start += n
                val s = b.seed * 31 + ri
                if (area < 35f || rnd(s, 1) < 0.35f) continue
                if (cx < 1f || cy < 1f || cx > TILE_SIZE - 1f || cy > TILE_SIZE - 1f) continue
                val wx = t.ox + cx; val wy = t.oy + cy
                tree(cx, cy, Z.GROUND, treeKind(wx, wy, s), s)
                if (area > 160f) {
                    val ang = rnd(s, 2) * 6.28f; val d = sqrt(area) * 0.25f
                    tree(cx + cos(ang) * d, cy + sin(ang) * d, Z.GROUND, treeKind(wx, wy, s + 7), s + 7)
                }
            }
        }
    }

    private fun parkTrees(t: TileData) {
        val cls = t.cls ?: return
        val cxw = t.ox + 128f; val cyw = t.oy + 128f
        val spacing = when {
            Places.inside(Places.giardini, cxw, cyw) || Places.inside(Places.napoleonici, cxw, cyw) -> 7.0f
            Places.inside(Places.santElena, cxw, cyw) -> 10.0f
            Places.inside(Places.reali, cxw, cyw) -> 8f
            else -> 14f
        }
        val n = (TILE_SIZE / spacing).toInt()
        for (j in 0 until n) for (i in 0 until n) {
            val s = (t.tx * 7919 + t.ty * 104729) * 31 + j * 977 + i * 131
            val x = (i + 0.2f + rnd(s, 1) * 0.6f) * spacing; val y = (j + 0.2f + rnd(s, 2) * 0.6f) * spacing
            val ci = (floor(x).toInt() + 1).coerceIn(0, MASK_N - 1); val cj = (floor(y).toInt() + 1).coerceIn(0, MASK_N - 1)
            if (cls[cj * MASK_N + ci].toInt() != 2) continue
            if (occAt(x, y) != 0 || occAt(x + 2.5f, y) != 0 || occAt(x - 2.5f, y) != 0 || occAt(x, y + 2.5f) != 0 || occAt(x, y - 2.5f) != 0) continue
            val wx = t.ox + x; val wy = t.oy + y
            // sparse lawns outside the big gardens
            if (spacing > 13f && rnd(s, 3) < 0.45f) continue
            tree(x, y, Z.GROUND, treeKind(wx, wy, s), s)
        }
    }

    private fun tree(x: Float, y: Float, gz: Float, kind: Int, s: Int) {
        if (veg.count > VEG_MAX) return
        val saved = gen; gen = veg
        try { treeBody(x, y, gz, kind, s) } finally { gen = saved }
    }

    private fun treeBody(x: Float, y: Float, gz: Float, kind: Int, s: Int) {
        val r = { k: Int -> rnd(s, 200 + k) }
        when (kind) {
            1 -> {
                // umbrella (stone) pine: tall bare trunk leaning a little, limbs fanning out to a flat, wide canopy
                val h = 12f + r(1) * 5f
                val lx = (r(2) - 0.5f) * 0.12f; val ly = (r(3) - 0.5f) * 0.12f
                gen.color(0.42f, 0.30f, 0.23f, 0f)
                gen.frustum(x, y, gz, 0.34f, 0.22f, h * 0.78f, 7, lx, ly)
                val tx = x + lx * h * 0.78f; val ty = y + ly * h * 0.78f; val tz = gz + h * 0.78f
                val crown = 3.8f + r(4) * 2.2f
                for (k in 0 until 3) {
                    val a = r(10 + k) * 6.283f
                    gen.frustum(tx, ty, tz, 0.16f, 0.08f, h * 0.14f, 5, cos(a) * crown * 0.35f / (h * 0.14f), sin(a) * crown * 0.35f / (h * 0.14f))
                }
                val c = floatArrayOf(0.13f, 0.21f, 0.09f)
                gen.mat(L.GRASS, c[0] * 3.4f, c[1] * 3.0f, c[2] * 3.2f)
                gen.blob(tx, ty, gz + h * 0.93f, crown * 0.55f, 0.42f, s)
                val nb = 6 + (r(5) * 3).toInt()
                for (k in 0 until nb) {
                    val a = k * 6.283f / nb + r(20 + k) * 0.6f; val d = crown * (0.45f + 0.35f * r(30 + k))
                    gen.blob(tx + cos(a) * d, ty + sin(a) * d, gz + h * (0.88f + 0.06f * r(40 + k)), crown * (0.42f + 0.15f * r(50 + k)), 0.38f, s + k)
                }
            }
            2 -> {
                // small ornamental tree
                val h = 4f + r(1) * 2.5f
                gen.color(0.36f, 0.30f, 0.24f, 0f)
                gen.frustum(x, y, gz, 0.17f, 0.11f, h * 0.52f, 6)
                for (k in 0 until 3) { val a = r(10 + k) * 6.283f; gen.frustum(x, y, gz + h * 0.46f, 0.08f, 0.045f, h * 0.24f, 5, cos(a) * 0.65f, sin(a) * 0.65f) }
                val c = Palette.LEAF[(r(2) * 3).toInt().coerceAtMost(2)]
                gen.mat(L.GRASS, c[0] * 3.3f, c[1] * 2.95f, c[2] * 3.1f)
                gen.blob(x, y, gz + h * 0.74f, 1.15f + r(3) * 0.45f, 0.72f, s)   // QA4 wide flat crown, not a lollipop ball
                gen.blob(x + 0.95f, y + 0.45f, gz + h * 0.63f, 1.05f, 0.70f, s + 1)
                gen.blob(x - 0.9f, y - 0.4f, gz + h * 0.66f, 0.95f, 0.70f, s + 2)
            }
            3 -> {
                // west quay plane tree (QA-246: still a lollipop): short thick trunk,
                // three visible forked limbs, wide irregular flattened olive crown of
                // offset clumps at varied heights, smaller overall
                gen.color(0.40f, 0.34f, 0.26f, 0f); gen.frustum(x, y, gz, 0.42f, 0.26f, 2.5f, 7)
                gen.frustum(x, y, gz + 2.2f, 0.20f, 0.10f, 1.7f, 5, 0.75f, 0.30f)
                gen.frustum(x, y, gz + 2.2f, 0.20f, 0.10f, 1.7f, 5, -0.70f, -0.40f)
                gen.frustum(x, y, gz + 2.3f, 0.17f, 0.09f, 1.5f, 5, 0.10f, -0.85f)
                gen.mat(L.GRASS, 0.40f, 0.54f, 0.27f)
                gen.blob(x, y, gz + 4.5f, 1.95f + r(1) * 0.5f, 0.48f, s)
                gen.blob(x + 1.75f, y + 0.7f, gz + 3.9f, 1.30f, 0.55f, s + 1)
                gen.blob(x - 1.65f, y - 0.8f, gz + 4.15f, 1.25f, 0.55f, s + 2)
                gen.blob(x + 0.4f, y - 1.55f, gz + 3.7f, 1.10f, 0.52f, s + 3)
                gen.blob(x - 0.5f, y + 1.35f, gz + 4.8f, 1.05f, 0.50f, s + 4)
            }
            else -> {
                // broad-leaved park tree (plane, lime, horse chestnut): trunk, a fork, a full rounded crown of clumps
                val h = 8f + r(1) * 6f
                gen.color(0.38f, 0.34f, 0.28f, 0f)
                gen.frustum(x, y, gz, 0.3f, 0.2f, h * 0.45f, 7)
                for (k in 0 until 2) { val a = r(10 + k) * 6.283f; gen.frustum(x, y, gz + h * 0.42f, 0.16f, 0.09f, h * 0.25f, 5, cos(a) * 0.5f, sin(a) * 0.5f) }
                val c = Palette.LEAF[(r(2) * 3).toInt().coerceAtMost(2)]
                val crown = 1.55f + r(4) * 0.9f
                gen.mat(L.GRASS, c[0] * 3.5f, c[1] * 3.1f, c[2] * 3.3f)
                gen.blob(x, y, gz + h * 0.74f, crown * 1.12f, 0.70f, s)
                for (k in 0 until 5) {
                    val a = k * 1.257f + r(20 + k) * 0.5f; val d = crown * 0.6f
                    gen.blob(x + cos(a) * d, y + sin(a) * d, gz + h * (0.6f + 0.18f * r(30 + k)), crown * (0.55f + 0.2f * r(40 + k)), 0.8f, s + k)
                }
            }
        }
    }

    /** Is the tile-local point on a pier deck (line pier within its width, or inside a pier polygon)? */
    private fun onPier(t: TileData, x: Float, y: Float): Boolean {
        for (p in t.piers) {
            val hw = (p.width / 2).coerceIn(0.6f, 4f) + 0.6f
            for (i in 0 until p.xy.size / 2 - 1) {
                val ax = p.xy[i * 2]; val ay = p.xy[i * 2 + 1]; val ex = p.xy[i * 2 + 2] - ax; val ey = p.xy[i * 2 + 3] - ay
                val l2 = ex * ex + ey * ey; if (l2 < 1e-6f) continue
                val k = (((x - ax) * ex + (y - ay) * ey) / l2).coerceIn(0f, 1f)
                if (hypot(ax + ex * k - x, ay + ey * k - y) < hw) return true
            }
        }
        for (pp in t.pierPolys) {
            val n = pp.xy.size / 2; var inside = false; var j = n - 1
            for (i in 0 until n) {
                val xi = pp.xy[i * 2]; val yi = pp.xy[i * 2 + 1]; val xj = pp.xy[j * 2]; val yj = pp.xy[j * 2 + 1]
                if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi + 1e-9f) + xi) inside = !inside
                j = i
            }
            if (inside) return true
        }
        return false
    }

    // ------------------------------------------------------------------ street furniture & lagoon props
    private fun prop(p: PointData, t: TileData) {
        if (Exclusions.zones.isNotEmpty() && Exclusions.inside(t.ox + p.x, t.oy + p.y)) return
        val onLand = t.solidAt(p.x, p.y) > 0.5f
        // street furniture OSM puts a few metres into a canal (lamps, benches, bins, trees...) is not built,
        // unless it stands on a pier or pontoon deck
        if (p.type != Feature.BRICOLA && p.type != Feature.STOP && t.solidAt(p.x, p.y) < 0.3f && !onPier(t, p.x, p.y)) return
        if (onLand && TownKeeps.town(t.ox + p.x, t.oy + p.y) && (p.type == Feature.LAMP || p.type == Feature.BENCH || p.type == Feature.WELL || p.type == Feature.BIN || p.type == Feature.FOUNTAIN)) return
        val gz = if (onLand) Z.GROUND else 0f
        val s = (p.x * 73.1f + p.y * 19.7f).toInt()
        val dir = if (p.dir >= 0) Math.toRadians(90.0 - p.dir).toFloat() else rnd(s, 7) * PI.toFloat()
        when (p.type) {
            Feature.BRICOLA -> {
                // OSM sometimes puts mooring piles a metre inland (by Rialto they stood in the pavement): only in water
                if (t.solidAt(p.x, p.y) > 0.25f) return
                // three tarred oak piles leaning together, lashed at the top
                val lean = 0.06f
                val baseR = 0.38f
                gen.color(Palette.WOOD_POLE)
                for (k in 0 until 3) {
                    val a = dir + k * 2.094f
                    val bx = p.x + cos(a) * baseR; val by = p.y + sin(a) * baseR
                    gen.frustum(bx, by, Z.WALL_BOTTOM, 0.21f, 0.17f, 3.6f - Z.WALL_BOTTOM, 7, -cos(a) * lean, -sin(a) * lean)
                }
                // pale reflective band + lighter lashing: bricole were pitch black at night (Bhoom)
                gen.color(0.88f, 0.86f, 0.78f, 0.35f)
                gen.frustum(p.x, p.y, 2.28f, 0.46f, 0.43f, 0.36f, 8, capTop = false)
                gen.color(0.38f, 0.34f, 0.28f, 0.1f)
                gen.frustum(p.x, p.y, 2.75f, 0.42f, 0.38f, 0.25f, 8, capTop = false)
                gen.color(0.72f, 0.68f, 0.60f, 0.2f)
                gen.frustum(p.x, p.y, 3.45f, 0.30f, 0.12f, 0.18f, 8, capTop = true)  // pale cap
                gen.color(0.20f, 0.30f, 0.22f, 0f) // algae ring at the waterline
                gen.frustum(p.x, p.y, -0.05f, 0.58f, 0.56f, 0.35f, 8, capTop = false)
            }
            Feature.BENCH -> {
                gen.color(Palette.ISTRIAN)
                gen.box(p.x, p.y, gz + 0.42f, 0.9f, 0.23f, 0.05f, dir)
                gen.box(p.x + cos(dir) * 0.7f, p.y + sin(dir) * 0.7f, gz + 0.2f, 0.08f, 0.2f, 0.2f, dir)
                gen.box(p.x - cos(dir) * 0.7f, p.y - sin(dir) * 0.7f, gz + 0.2f, 0.08f, 0.2f, 0.2f, dir)
            }
            Feature.WELL -> { // vera da pozzo
                gen.color(Palette.ISTRIAN)
                gen.frustum(p.x, p.y, gz, 0.95f, 0.95f, 0.12f, 8)
                gen.frustum(p.x, p.y, gz + 0.12f, 0.72f, 0.66f, 0.85f, 8)
                gen.frustum(p.x, p.y, gz + 0.97f, 0.78f, 0.78f, 0.1f, 8)
                gen.color(Palette.BRONZE)
                gen.frustum(p.x, p.y, gz + 1.07f, 0.62f, 0.2f, 0.12f, 8)
            }
            Feature.TREE -> tree(p.x, p.y, gz, treeKind(t.ox + p.x, t.oy + p.y, s), s)
            Feature.LAMP -> {
                gen.color(Palette.IRON)
                gen.frustum(p.x, p.y, gz, 0.09f, 0.05f, 3.4f, 6)
                gen.color(0.9f, 0.85f, 0.6f, 0.6f)
                gen.frustum(p.x, p.y, gz + 3.4f, 0.13f, 0.18f, 0.38f, 6)
                gen.color(Palette.IRON)
                gen.frustum(p.x, p.y, gz + 3.78f, 0.2f, 0.02f, 0.18f, 6)
            }
            Feature.STOP -> {
                gen.color(Palette.IRON)
                gen.frustum(p.x, p.y, gz, 0.05f, 0.05f, 2.6f, 6)
                gen.color(Palette.ACTV_YELLOW)
                gen.box(p.x, p.y, gz + 2.5f, 0.35f, 0.04f, 0.22f, dir)
            }
            Feature.FLAGPOLE -> { gen.color(0.85f, 0.85f, 0.82f, 0.3f); gen.frustum(p.x, p.y, gz, 0.09f, 0.04f, 9f, 6) }
            Feature.BIN -> { gen.color(0.12f, 0.16f, 0.13f, 0.2f); gen.frustum(p.x, p.y, gz, 0.22f, 0.24f, 0.9f, 8) }
            Feature.FOUNTAIN -> { gen.color(Palette.IRON); gen.frustum(p.x, p.y, gz, 0.16f, 0.11f, 1.0f, 8) }
        }
    }
}
