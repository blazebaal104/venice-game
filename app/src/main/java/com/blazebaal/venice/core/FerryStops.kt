// The gondola ferry's landing stages (traghetti da parada) at the city's real crossings of the Canal Grande: where each one
// stands on its bank, the shape of the stage (every number the game, the people and the Blender model share), its solid
// boxes, and the way the people on foot take between the stage and a place nobody on the water can see.
//
// A stage's own frame: u out from the bank over the water, w to the left of that, z up from the water. A straight wooden
// jetty runs out from the bank; near its end broad steps go down on the +w side to a low landing, and the gondola lies there
// between the steps and a row of poles, bow to the bank, so a crossing ends as it is rowed: straight in.
package com.blazebaal.venice.core

import kotlin.math.*

object FerryStops {
    // ---- the shape (tools/blender/jobs/ferry_stage.py builds exactly this)
    const val DECK_Z = 1.28f; const val DECK_HW = 1.25f; const val DECK_END = 9.4f
    const val STEP_U0 = 5.0f; const val STEP_U1 = 8.4f; const val STEP_MID = (STEP_U0 + STEP_U1) / 2f
    /** the landing at the foot of the steps: its height, and where it starts and ends in w */
    const val LAND_Z = 0.44f; const val LAND_W0 = 2.05f; const val LAND_W1 = 2.65f
    /** the gondola's place: its middle, bow to the bank */
    const val BERTH_U = 7.1f; const val BERTH_W = LAND_W1 + 0.92f
    /** poles: u, w, height over the water, lean */
    val POLES = arrayOf(floatArrayOf(4.75f, 1.62f, 2.9f), floatArrayOf(4.75f, 2.5f, 2.35f), floatArrayOf(8.7f, 1.62f, 3.05f), floatArrayOf(8.7f, 2.5f, 2.5f),
        floatArrayOf(9.75f, 0.9f, 3.3f), floatArrayOf(9.75f, -0.9f, 3.0f), floatArrayOf(3.2f, 5.0f, 2.7f), floatArrayOf(7.1f, 5.02f, 2.9f), floatArrayOf(11.2f, 5.05f, 3.4f), floatArrayOf(4.2f, -1.7f, 2.6f))
    /** where the boat must be to land: out from the berth */
    const val RING_U = 14.8f
    /** the queue: two files on the steps' side of the jetty, from their head back to the bank, the first ones first; along the
     *  bench there is room for those who are leaving */
    fun queue(i: Int, out: FloatArray) { out[0] = 4.5f - (i / 2) * 0.62f - (i % 2) * 0.24f; out[1] = if (i % 2 == 0) 0.82f else 0.33f }
    const val LEAVE_W = -0.42f
    /** the berth's own frame, that is the boat's as she lies there: x to the bank, y to the steps */
    fun bx(u: Float) = BERTH_U - u
    fun by(w: Float) = BERTH_W - w

    class Stop(val name: String, /** short, for the sign */ val sign: String, val x: Float, val y: Float, val nx: Float, val ny: Float) {
        val rot = atan2(ny, nx)
        fun wx(u: Float, w: Float) = x + nx * u - ny * w
        fun wy(u: Float, w: Float) = y + ny * u + nx * w
        fun u(px: Float, py: Float) = (px - x) * nx + (py - y) * ny
        fun w(px: Float, py: Float) = -(px - x) * ny + (py - y) * nx
        val berthX get() = wx(BERTH_U, BERTH_W); val berthY get() = wy(BERTH_U, BERTH_W)
        val berthH = atan2(-ny, -nx)
        val ringX get() = wx(RING_U, BERTH_W); val ringY get() = wy(RING_U, BERTH_W)
        /** the way inland, from the head of the jetty (u -0.5) to out of sight: u, w pairs; found once (find) */
        @Volatile var way: FloatArray = floatArrayOf(-0.5f, 0f, -4f, 0f)
        /** how high the ground is at each point of it */ @Volatile var high: FloatArray = floatArrayOf(Z.GROUND, Z.GROUND)
        /** everything solid of the stage: x, y, rotation, half length, half width */
        val boxes: List<FloatArray> by lazy {
            fun b(u0: Float, u1: Float, w0: Float, w1: Float) = floatArrayOf(wx((u0 + u1) / 2, (w0 + w1) / 2), wy((u0 + u1) / 2, (w0 + w1) / 2), rot, (u1 - u0) / 2, (w1 - w0) / 2)
            listOf(b(0f, DECK_END, -DECK_HW, DECK_HW), b(STEP_U0, STEP_U1, DECK_HW, LAND_W1)) + POLES.map { b(it[0] - 0.13f, it[0] + 0.13f, it[1] - 0.13f, it[1] + 0.13f) }
        }
    }
    class Crossing(val id: String, val name: String, val a: Stop, val b: Stop) { val length get() = hypot(a.ringX - b.ringX, a.ringY - b.ringY) }

    /** the five that run today (Comune di Venezia; docs/jobs-sources.md), each end on the piers the map has there */
    val all: List<Crossing> = listOf(
        Crossing("sofia", "Santa Sofia", Stop("Santa Sofia", "SANTA SOFIA", -350.2f, 718.2f, -0.540f, -0.842f), Stop("Pescaria di Rialto", "PESCARIA", -371.8f, 664.0f, 0.631f, 0.776f)),
        Crossing("toma", "San Tomà", Stop("San Tomà", "SAN TOMÀ", -836.4f, 172.6f, 0.62f, -0.785f), Stop("Ca' Garzoni", "CA' GARZONI", -759.2f, 139.2f, -0.33f, 0.944f)),
        Crossing("giglio", "Santa Maria del Giglio", Stop("Santa Maria del Giglio", "S. MARIA DEL GIGLIO", -468.0f, -260.8f, -0.03f, -1f), Stop("Calle Lanza", "CALLE LANZA", -460.6f, -331.6f, -0.03f, 1f)),
        Crossing("dogana", "Dogana", Stop("San Marco Vallaresso", "S. MARCO", -166.3f, -194.1f, 0.375f, -0.927f), Stop("Punta della Dogana", "DOGANA", -222.2f, -324.8f, 0.10f, 0.995f)),
        Crossing("carbon", "Riva del Carbon", Stop("Riva del Carbon", "CARBON", -306.9f, 347.2f, -0.52f, 0.854f), Stop("Riva del Vin", "RIVA DEL VIN", -356.9f, 379.9f, 0.53f, -0.848f)))
    val stops: List<Stop> get() = all.flatMap { listOf(it.a, it.b) }
    val boxes: List<FloatArray> by lazy { stops.flatMap { it.boxes } }
    fun nearest(x: Float, y: Float): Pair<Crossing, Stop> { var bc = all[0]; var bs = bc.a; var d = Float.MAX_VALUE
        for (c in all) for (s in listOf(c.a, c.b)) { val q = hypot(s.x - x, s.y - y); if (q < d) { d = q; bc = c; bs = s } }; return bc to bs }

    /** the map's own bare jetties where a stage stands are left out of a tile as it is read (core/WorldMap) */
    fun applyTo(t: TileData): TileData {
        val near = stops.filter { it.x > t.ox - 20 && it.x < t.ox + TILE_SIZE + 20 && it.y > t.oy - 20 && it.y < t.oy + TILE_SIZE + 20 }
        if (near.isEmpty()) return t
        fun under(xy: FloatArray): Boolean { val n = xy.size / 2; if (n == 0) return false
            for (i in 0 until n - 1) for (k in 0..4) { val f = k / 4f; val px = t.ox + xy[i * 2] + (xy[i * 2 + 2] - xy[i * 2]) * f; val py = t.oy + xy[i * 2 + 1] + (xy[i * 2 + 3] - xy[i * 2 + 1]) * f
                if (near.any { val u = it.u(px, py); val w = it.w(px, py); u > 0.5f && u < 13f && w > -3.2f && w < 6.6f }) return true }
            return false }
        val keep = t.piers.indices.filter { !under(t.piers[it].xy) }
        val pts = t.points.indices.filter { i -> val p = t.points[i]; near.none { val u = it.u(t.ox + p.x, t.oy + p.y); val w = it.w(t.ox + p.x, t.oy + p.y); u > -1.2f && u < 13f && w > -2f && w < 6f } }
        if (keep.size == t.piers.size && pts.size == t.points.size) return t
        val ids = arrayOf(t.buildings.indices.map { t.idOf(0, it) }, pts.map { t.idOf(1, it) }, t.bridges.indices.map { t.idOf(2, it) }, keep.map { t.idOf(3, it) }, t.pierPolys.indices.map { t.idOf(4, it) })
        return TileData(t.tx, t.ty, t.ox, t.oy, t.hard, t.marsh, t.cls, t.walls, t.buildings, pts.map { t.points[it] }, t.bridges, keep.map { t.piers[it] }, t.pierPolys).also { it.ids = ids }
    }

    // ---- the way out of sight. A half-metre grid of the land behind the stage: free where there is ground and no house
    const val GRID = 320; const val CELL = 0.5f
    class Ground(val s: Stop, world: WorldMap) {
        val free = BooleanArray(GRID * GRID); val house = BooleanArray(GRID * GRID)
        val ox = s.x - GRID * CELL / 2f; val oy = s.y - GRID * CELL / 2f
        fun i(x: Float) = floor((x - ox) / CELL).toInt(); fun j(y: Float) = floor((y - oy) / CELL).toInt()
        init {
            val (ti, tj) = world.tileCoords(s.x, s.y)
            for (dj in -1..1) for (di in -1..1) { val t = world.tile(ti + di, tj + dj) ?: continue
                for (b in t.buildings) { val n = b.ringSizes[0]; var x0 = 1e9f; var x1 = -1e9f; var y0 = 1e9f; var y1 = -1e9f
                    for (k in 0 until n) { x0 = min(x0, b.xy[k * 2]); x1 = max(x1, b.xy[k * 2]); y0 = min(y0, b.xy[k * 2 + 1]); y1 = max(y1, b.xy[k * 2 + 1]) }
                    for (jj in max(0, j(y0 + t.oy))..min(GRID - 1, j(y1 + t.oy))) for (ii in max(0, i(x0 + t.ox))..min(GRID - 1, i(x1 + t.ox))) {
                        val px = ox + (ii + 0.5f) * CELL - t.ox; val py = oy + (jj + 0.5f) * CELL - t.oy; var ins = false; var q = n - 1
                        for (k in 0 until n) { val xi = b.xy[k * 2]; val yi = b.xy[k * 2 + 1]; val xj = b.xy[q * 2]; val yj = b.xy[q * 2 + 1]
                            if ((yi > py) != (yj > py) && px < (xj - xi) * (py - yi) / (yj - yi) + xi) ins = !ins; q = k }
                        if (ins) house[jj * GRID + ii] = true
                    } } }
            for (jj in 0 until GRID) for (ii in 0 until GRID) free[jj * GRID + ii] = !house[jj * GRID + ii] && world.solid(ox + (ii + 0.5f) * CELL, oy + (jj + 0.5f) * CELL) > 0.5f
        }
        /** a house between the two points? */
        fun hidden(ax: Float, ay: Float, bx: Float, by: Float): Boolean { val l = hypot(bx - ax, by - ay); val n = (l / 0.5f).toInt()
            var run = 0; for (k in 1 until n) { val f = k / n.toFloat(); val ii = i(ax + (bx - ax) * f); val jj = j(ay + (by - ay) * f)
                if (ii in 0 until GRID && jj in 0 until GRID && house[jj * GRID + ii]) { if (++run >= 4) return true } else run = 0 }
            return false }
    }
    /** the same ways over the real floor, its steps and heights, round the shops, the tables and the stalls that stand on it now: u, w, z (tools/town/ferry_ways.py: run it again when the
     *  town's things change). Without them people walked through whatever had been put there */
    private val WAYS = mapOf(
        "Santa Sofia" to "-52.11,5.88,1.10 -53.61,7.30,1.10 -53.59,8.20,1.10",
        "Pescaria di Rialto" to "-16.50,-15.58,1.10 -23.42,-18.95,1.10 -37.68,-19.26,1.10 -37.99,-18.87,1.10",
        "San Tomà" to "-31.12,16.32,1.10",
        "Ca' Garzoni" to "-4.93,-1.00,1.10 -27.10,-3.05,1.10 -27.34,-2.97,1.10",
        "Santa Maria del Giglio" to "-37.50,1.25,1.10 -38.27,1.98,1.10 -38.31,3.23,1.10",
        "Calle Lanza" to "-18.02,0.82,1.10 -18.26,1.07,1.10",
        "San Marco Vallaresso" to "-4.83,25.33,1.10 -4.96,25.66,1.10 -8.68,25.81,1.10",
        "Punta della Dogana" to "-1.17,-36.63,1.10 -0.59,-54.91,1.17 -4.44,-61.58,1.10 -12.32,-63.12,1.10 -12.87,-62.68,1.10 -12.92,-62.18,1.10",
        "Riva del Carbon" to "-2.07,16.45,1.10 -4.53,27.31,1.10 -4.29,38.28,1.10 -5.68,48.50,1.10 -3.69,64.26,1.10",
        "Riva del Vin" to "-1.29,-18.62,1.10 -3.46,-50.87,1.10 -2.83,-51.27,1.17")
    private fun given(s: Stop): Boolean { val l = WAYS[s.name] ?: return false; val p = l.split(' ').map { q -> q.split(',').map { it.toFloat() } }; val w = floatArrayOf(-0.5f, 0f) + p.flatMap { listOf(it[0], it[1]) }.toFloatArray(); s.high = floatArrayOf(Z.GROUND) + p.map { it[2] }.toFloatArray(); s.way = w; return true }
    /** finds [Stop.way]: along the ground to the nearest place no eye out on the canal can see (worker thread, tens of ms) */
    fun find(s: Stop, world: WorldMap): Boolean = given(s) || search(s, world)
    fun search(s: Stop, world: WorldMap): Boolean {
        val g = Ground(s, world); val from = IntArray(GRID * GRID) { -2 }; val q = IntArray(GRID * GRID); var h = 0; var e = 0
        val si = g.i(s.wx(-0.5f, 0f)); val sj = g.j(s.wy(-0.5f, 0f))
        // from every bit of ground at the head of the jetty (its middle can be the strip of quay in front of a house)
        for (r in 0..6) for (dj in -r..r) for (di in -r..r) { val k = (sj + dj) * GRID + si + di; if (max(abs(di), abs(dj)) == r && g.free[k]) { from[k] = -1; q[e++] = k } }
        val eyes = ArrayList<FloatArray>()
        for (u in intArrayOf(8, 22, 40, 62)) for (w in intArrayOf(-45, -28, -12, 3, 18, 32, 48)) eyes.add(floatArrayOf(s.wx(u.toFloat(), w.toFloat()), s.wy(u.toFloat(), w.toFloat())))
        var goal = -1
        while (h < e) {
            val k = q[h++]; val ii = k % GRID; val jj = k / GRID; val x = g.ox + (ii + 0.5f) * CELL; val y = g.oy + (jj + 0.5f) * CELL
            if (eyes.all { g.hidden(x, y, it[0], it[1]) }) { goal = k; break }
            for (d in 0 until 8) { val di = intArrayOf(1, -1, 0, 0, 1, 1, -1, -1)[d]; val dj = intArrayOf(0, 0, 1, -1, 1, -1, 1, -1)[d]
                val ni = ii + di; val nj = jj + dj; if (ni !in 1 until GRID - 1 || nj !in 1 until GRID - 1) continue
                val nk = nj * GRID + ni; if (from[nk] != -2 || !g.free[nk]) continue
                if (d > 3 && (!g.free[jj * GRID + ni] && !g.free[nj * GRID + ii])) continue
                from[nk] = k; q[e++] = nk }
        }
        // Calle Ca' Garzoni ends in a sotoportego, under the houses (the map has only the houses): its far end, 40 m in, is
        // where people come out of the dark
        if (goal < 0 && e > 0) { val k = q[e - 1]; if (hypot(g.ox + (k % GRID) * CELL - s.x, g.oy + (k / GRID) * CELL - s.y) > 25f) goal = k }
        if (goal < 0) return false
        val cells = ArrayList<Int>(); var k = goal; while (k >= 0) { cells.add(k); k = from[k] }; cells.reverse()
        // pulled straight: a corner stays only where the straight line would leave the ground
        fun clear(a: Int, b: Int): Boolean { val ax = a % GRID + 0.5f; val ay = a / GRID + 0.5f; val bx = b % GRID + 0.5f; val by = b / GRID + 0.5f; val n = max(1, (hypot(bx - ax, by - ay) / 0.25f).toInt())
            for (m in 0..n) { val f = m / n.toFloat(); if (!g.free[floor(ay + (by - ay) * f).toInt() * GRID + floor(ax + (bx - ax) * f).toInt()]) return false }; return true }
        val out = ArrayList<Float>(); out.add(-0.5f); out.add(0f); var c = 0
        while (c < cells.size - 1) { var n = c + 1; for (m in cells.size - 1 downTo c + 1) if (clear(cells[c], cells[m])) { n = m; break }; c = n
            val x = g.ox + (cells[c] % GRID + 0.5f) * CELL; val y = g.oy + (cells[c] / GRID + 0.5f) * CELL; out.add(s.u(x, y)); out.add(s.w(x, y)) }
        s.high = FloatArray(out.size / 2) { Z.GROUND }; s.way = out.toFloatArray(); return true
    }
}
