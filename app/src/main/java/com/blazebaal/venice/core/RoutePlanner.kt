// The navigator: a route along the canals from the boat to the waypoint, like a sat-nav for the water.
// A* over a 5 m water grid covering both ends plus a margin. Every step costs more the narrower the water is
// (distance to the nearest bank, from a breadth-first distance transform), so the route takes the Canal Grande,
// the Giudecca or the open lagoon whenever they are a sensible way round, and only threads the narrow rii when they
// save a lot. The barene and the quays are walls. The cell path is then pulled straight wherever the line of
// sight stays in water with some room either side. Runs on a worker thread (tens of ms; a few hundred at most).
package com.blazebaal.venice.core

import kotlin.math.*

class RoutePlanner(private val world: WorldMap) {
    private val baseCell = 5f
    companion object {
        /** how much the player's route minds narrow water (1 = the vaporetti, which keep to the big canals) */
        const val NARROW = 0.55f
        fun length(r: FloatArray): Float { var l = 0f; for (i in 0 until r.size / 2 - 1) l += hypot(r[i * 2 + 2] - r[i * 2], r[i * 2 + 3] - r[i * 2 + 1]); return l }
    }

    /** The player's sat-nav: like [plan], but a taxi driver's route rather than a vaporetto's (the rii are taken when
     *  they save real distance), and never cut short by the search area. Venice's canals bulge well outside the box
     *  around the two ends (the Canal Grande's bend from the Bacino to Rialto), so a route that is missing or much
     *  longer than the crow flies is searched again over a much wider area, and the shorter of the two is kept. */
    fun route(sx: Float, sy: Float, tx: Float, ty: Float, coarse: Float = 1f): FloatArray? {
        val straight = hypot(tx - sx, ty - sy)
        val a = plan(sx, sy, tx, ty, coarse, narrow = NARROW)
        if (a != null && length(a) < straight * 1.6f + 250f) return a
        // the wide search on a coarser grid (at most ~640 000 cells): the big canals it is for are wide anyway.
        // The margin has to clear a basin whose only mouth lies well outside the box round the two ends (the
        // Marittima dock basin west of Santa Croce opens only at its south end, ~800 m from a pin across the
        // terminal), or the search sees that basin as sealed and there is no honest route in the box at all
        val b = plan(sx, sy, tx, ty, max(coarse, 1.6f), margin = min(straight * 1.1f + 1100f, 3200f), narrow = NARROW, maxCells = 800)
        return if (a == null) b else if (b == null) a else if (length(b) < length(a)) b else a
    }

    private val taxiObstacles by lazy { Navigator(world, includeMoored = false) }
    private var taxiStops: List<FloatArray>? = null
    private var taxiBridges: List<FloatArray>? = null
    private var taxiLandmarks: List<FloatArray>? = null
    private fun refreshTaxiObstacles() {
        val stops = Obstacles.stops; val bridges = Obstacles.bridges; val landmarks = Obstacles.landmarkBridges
        if (stops !== taxiStops || bridges !== taxiBridges || landmarks !== taxiLandmarks || fitDirty) {
            taxiObstacles.setBlockers(stops + bridges + landmarks + fit); fitDirty = false
            taxiStops = stops; taxiBridges = bridges; taxiLandmarks = landmarks
        }
    }

    /** Taxi beacons are in the water, not arbitrary map pins on land. A route must reach the actual berth.
     *  Repair only the segments where the coarse city-wide grid missed a narrow canal or clipped a corner.
     *  All fine searches reuse the existing bounded scratch buffers, off the render thread. */
    @Synchronized
    fun routeTaxi(sx: Float, sy: Float, tx: Float, ty: Float): FloatArray? {
        refreshTaxiObstacles()
        if (!taxiWater(sx, sy) || !taxiWater(tx, ty)) return null
        taxiDirect(sx, sy, tx, ty)?.let { return it }
        // A long diagonal from one end of the lagoon can coarsen the grid enough to miss a narrow mouth.
        // Split that rare search at a known open-water junction. Both halves must still pass the exact same
        // obstacle checks; this is never a straight-line fallback or a teleport.
        val hubs = listOf(floatArrayOf(-330f, 380f), floatArrayOf(-2600f, -600f), floatArrayOf(2200f, 800f))
            .sortedBy { hypot(it[0] - sx, it[1] - sy) + hypot(it[0] - tx, it[1] - ty) }
        for (h in hubs) {
            if (hypot(h[0] - sx, h[1] - sy) < 1f || hypot(h[0] - tx, h[1] - ty) < 1f || !taxiWater(h[0], h[1])) continue
            val tail = taxiDirect(h[0], h[1], tx, ty) ?: continue
            val head = taxiDirect(sx, sy, h[0], h[1]) ?: continue
            return head + tail.copyOfRange(2, tail.size)
        }
        return null
    }

    // ---- a boat with a size: the bridges too low for it and the canals too narrow for it are closed to its routes
    private var fit: List<FloatArray> = emptyList(); private var fitDirty = false
    private val closed = HashMap<Int, ArrayList<FloatArray>>()
    private var closedFor: List<FloatArray>? = null
    /** like [routeTaxi] for a boat [beam] wide and [air] high above the water: where the way found doesn't fit, that place
     *  is closed (and remembered) and another way is looked for. Null when there is none: never a line that can't be sailed */
    @Synchronized
    fun routeFit(sx: Float, sy: Float, tx: Float, ty: Float, beam: Float, air: Float): FloatArray? {
        val room = Obstacles.headroom
        if (closedFor !== room) { closed.clear(); closedFor = room }
        val shut = closed.getOrPut((beam * 100).toInt() * 10000 + (air * 100).toInt()) {
            // (a bridge's span runs onto both quays; the box is only as deep as its deck)
            ArrayList(room.filter { it[5] < air }.map { floatArrayOf(it[0], it[1], it[2], it[3], it[4]) }) }
        try {
            for (k in 0 until 40) {
                if (fit.size != shut.size || k == 0) { fit = ArrayList(shut); fitDirty = true }
                val r = routeTaxi(sx, sy, tx, ty) ?: return null
                val p = RouteFit.problem(r, world, beam, air, room) ?: return r
                // right at either end it is the berth itself that is tight, not the way there
                if (hypot(p[0] - tx, p[1] - ty) < 9f || hypot(p[0] - sx, p[1] - sy) < 9f) return null
                shut.add(floatArrayOf(p[0], p[1], 0f, 2.5f, 2.5f))
            }
            return null
        } finally { fit = emptyList(); fitDirty = true }
    }

    private fun taxiDirect(sx: Float, sy: Float, tx: Float, ty: Float): FloatArray? {
        val coarse = route(sx, sy, tx, ty)
        if (coarse != null) {
            val points = ArrayList<Float>()
            points.add(sx); points.add(sy)
            fun append(x: Float, y: Float): Boolean {
                val ax = points[points.size - 2]; val ay = points.last()
                if (hypot(x - ax, y - ay) < 0.05f) return true
                if (taxiLine(ax, ay, x, y)) { points.add(x); points.add(y); return true }
                val local = plan(ax, ay, x, y, 0.4f, margin = 90f, narrow = NARROW, strict = true)
                    ?: plan(ax, ay, x, y, 0.4f, margin = 300f, narrow = NARROW, strict = true)
                    ?: return false
                for (i in 2 until local.size) points.add(local[i])
                return true
            }
            var ok = true
            for (i in 0 until coarse.size step 2) {
                if (!taxiWater(coarse[i], coarse[i + 1])) continue
                if (!append(coarse[i], coarse[i + 1])) { ok = false; break }
            }
            if (ok && append(tx, ty) && points.size >= 4) return points.toFloatArray()
        }
        // A 5 m grid can entirely miss the mouth of a small rio. Retry with smaller cells, including the first
        // and last cell and checking every edge against the metre-resolution map.
        return plan(sx, sy, tx, ty, 0.4f, margin = 350f, narrow = NARROW, strict = true)
            ?: plan(sx, sy, tx, ty, 0.5f, margin = 900f, narrow = NARROW, strict = true)
    }

    private fun taxiWater(x: Float, y: Float) = world.solid(x, y) < 0.5f && world.marsh(x, y) < 0.5f && !taxiObstacles.obstacleAt(x, y)
    fun taxiLine(ax: Float, ay: Float, bx: Float, by: Float): Boolean {
        val n = max(1, ceil(hypot(bx - ax, by - ay) / 0.75f).toInt())
        for (i in 0..n) {
            val f = i.toFloat() / n
            if (!taxiWater(ax + (bx - ax) * f, ay + (by - ay) * f)) return false
        }
        return true
    }

    /** world-space polyline (x0, y0, x1, y1, ...) from (sx, sy) to (tx, ty), or null if unreachable */
    /** blocked: extra solid boxes (x, y, rotation, half length, half width) the route must keep out of, with a margin
     *  (vaporetto pontoons, piers): the NPC boats plan round them */
    // the search's arrays, kept between plans: a sat-nav replanning every few seconds no longer churns tens of MB of
    // garbage through the heap while the city's tiles are being meshed (that was the OutOfMemoryError in the self-test)
    // One set for all the planners there are (the traffic's, the sat-nav's, the police's, the ambulance's...): each kept its own,
    // 33 bytes a cell, up to 40 MB apiece on a phone that has 500 in all. Two at work at the same time: the second makes its own and lets it go
    private var room: Room? = null
    private val bWater get() = room!!.water; private val bClear get() = room!!.clear; private val bQ get() = room!!.q; private val bComp get() = room!!.comp
    private val bG get() = room!!.g; private val bFrom get() = room!!.from; private val bClosed get() = room!!.closed; private val bHk get() = room!!.hk; private val bHf get() = room!!.hf
    private fun ensure(n: Int) { val r = PlanRoom.take(); room = if (r != null && r.cap >= n) r else Room(if (n <= PlanRoom.KEEP) min(PlanRoom.KEEP, n + n / 4) else n) }

    @Synchronized
    fun plan(sx: Float, sy: Float, tx: Float, ty: Float, coarse: Float = 1f, blocked: List<FloatArray> = emptyList(), margin: Float = 550f, narrow: Float = 1f, maxCells: Int = 1150, strict: Boolean = false): FloatArray? =
        try { search(sx, sy, tx, ty, coarse, blocked, margin, narrow, maxCells, strict) } finally { room?.let { PlanRoom.give(it) }; room = null }
    private fun search(sx: Float, sy: Float, tx: Float, ty: Float, coarse: Float, blocked: List<FloatArray>, margin: Float, narrow: Float, maxCells: Int, strict: Boolean): FloatArray? {
        val x0 = min(sx, tx) - margin; val y0 = min(sy, ty) - margin
        // long trips (the Lido, Murano...) don't fit a 5 m grid: the cell grows so start and goal are always on it
        val ext = max(max(sx, tx) - min(sx, tx), max(sy, ty) - min(sy, ty)) + 2 * margin
        val cell = max(baseCell * coarse, ext / maxCells)
        val nx = (((max(sx, tx) + margin) - x0) / cell).toInt().coerceIn(8, 1200)
        val ny = (((max(sy, ty) + margin) - y0) / cell).toInt().coerceIn(8, 1200)
        val n = nx * ny
        // water mask
        ensure(n)
        val water = bWater
        for (j in 0 until ny) for (i in 0 until nx) {
            val x = x0 + (i + 0.5f) * cell; val y = y0 + (j + 0.5f) * cell
            water[j * nx + i] = world.solid(x, y) < 0.35f && world.marsh(x, y) < 0.5f
        }
        for (b in if (fit.isEmpty()) blocked else blocked + fit) {
            val c = cos(b[2]); val sn = sin(b[2]); val r = hypot(b[3], b[4]) + 2f
            val i0 = ((b[0] - r - x0) / cell).toInt().coerceIn(0, nx - 1); val i1 = ((b[0] + r - x0) / cell).toInt().coerceIn(0, nx - 1)
            val j0 = ((b[1] - r - y0) / cell).toInt().coerceIn(0, ny - 1); val j1 = ((b[1] + r - y0) / cell).toInt().coerceIn(0, ny - 1)
            for (j in j0..j1) for (i in i0..i1) {
                val dx = x0 + (i + 0.5f) * cell - b[0]; val dy = y0 + (j + 0.5f) * cell - b[1]
                if (abs(dx * c + dy * sn) < b[3] + 1.5f && abs(-dx * sn + dy * c) < b[4] + 1.5f) water[j * nx + i] = false
            }
        }
        // distance to the bank in cells (BFS from every land cell), capped
        val clear = bClear; for (k in 0 until n) clear[k] = if (water[k]) Short.MAX_VALUE else 0
        val q = bQ; var qh = 0; var qt = 0
        for (k in 0 until n) if (!water[k]) q[qt++] = k
        while (qh < qt) {
            val k = q[qh++]; val d = clear[k] + 1
            if (d > 40) continue
            val i = k % nx; val j = k / nx
            if (i > 0 && clear[k - 1] > d) { clear[k - 1] = d.toShort(); q[qt++] = k - 1 }
            if (i < nx - 1 && clear[k + 1] > d) { clear[k + 1] = d.toShort(); q[qt++] = k + 1 }
            if (j > 0 && clear[k - nx] > d) { clear[k - nx] = d.toShort(); q[qt++] = k - nx }
            if (j < ny - 1 && clear[k + nx] > d) { clear[k + nx] = d.toShort(); q[qt++] = k + nx }
        }
        fun idx(x: Float, y: Float): Int {
            val i = ((x - x0) / cell).toInt().coerceIn(0, nx - 1); val j = ((y - y0) / cell).toInt().coerceIn(0, ny - 1)
            // snap to the nearest water cell (the boat might be against a quay, the pin on a fondamenta)
            for (r in 0..24) for (dj in -r..r) for (di in -r..r) {
                if (max(abs(di), abs(dj)) != r) continue
                val ii = i + di; val jj = j + dj
                if (ii in 0 until nx && jj in 0 until ny && water[jj * nx + ii] &&
                    (!strict || (hypot(x0 + (ii + 0.5f) * cell - x, y0 + (jj + 0.5f) * cell - y) <= 12f &&
                        taxiLine(x, y, x0 + (ii + 0.5f) * cell, y0 + (jj + 0.5f) * cell)))) return jj * nx + ii
            }
            return -1
        }
        var s = idx(sx, sy); var t = idx(tx, ty)
        if (s < 0 || t < 0) return null
        // the two ends must be in the same stretch of water: a pin by the Molo or a boat against a quay can snap to a
        // pocket of water the grid sees as closed (between a pier and the bank), and then there is no route at all.
        // The start moves out of a pocket into the open, the end onto the nearest cell the start can reach.
        val comp = bComp; java.util.Arrays.fill(comp, 0, n, 0.toByte())
        fun flood(from: Int, idI: Int): Int {
            val id = idI.toByte()
            var h = 0; var tl = 0; q[tl++] = from; comp[from] = id; var size = 0
            while (h < tl) {
                val k = q[h++]; size++
                val i = k % nx; val j = k / nx
                if (i > 0 && water[k - 1] && comp[k - 1] == 0.toByte()) { comp[k - 1] = id; q[tl++] = k - 1 }
                if (i < nx - 1 && water[k + 1] && comp[k + 1] == 0.toByte()) { comp[k + 1] = id; q[tl++] = k + 1 }
                if (j > 0 && water[k - nx] && comp[k - nx] == 0.toByte()) { comp[k - nx] = id; q[tl++] = k - nx }
                if (j < ny - 1 && water[k + nx] && comp[k + nx] == 0.toByte()) { comp[k + nx] = id; q[tl++] = k + nx }
            }
            return size
        }
        fun nearestIn(k0: Int, ok: (Int) -> Boolean): Int {
            val i = k0 % nx; val j = k0 / nx; var best = -1; var bd = Int.MAX_VALUE
            for (r in 1..60) {
                for (dj in -r..r) for (di in -r..r) {
                    if (max(abs(di), abs(dj)) != r) continue
                    val ii = i + di; val jj = j + dj
                    if (ii !in 0 until nx || jj !in 0 until ny) continue
                    val kk = jj * nx + ii; val dd = di * di + dj * dj
                    if (water[kk] && ok(kk) && dd < bd) { bd = dd; best = kk }
                }
                if (best >= 0) return best
            }
            return -1
        }
        var id = 1
        var size = flood(s, id)
        while (!strict && size < 300 && id < 6) {
            val o = nearestIn(s) { comp[it] == 0.toByte() }      // water not yet seen: outside every pocket so far
            if (o < 0) break
            s = o; size = flood(s, ++id)
        }
        val reach = comp[s]
        if (comp[t] != reach) { if (strict) return null; t = nearestIn(t) { comp[it] == reach } }
        if (t < 0) return null
        // cost of entering a cell: 1 in open water, rising in narrow canals, a lot right against the walls
        fun cost(k: Int): Float { val c = min(clear[k].toInt(), 40); return 1f + narrow * (2.6f / (0.6f + c) + (if (c <= 1) 1.5f else 0f)) }
        val g = bG; java.util.Arrays.fill(g, 0, n, Float.MAX_VALUE); val from = bFrom; java.util.Arrays.fill(from, 0, n, -1)
        val closed = bClosed; java.util.Arrays.fill(closed, 0, n, false)
        // binary heap of (f, cell)
        var hs = 0; val hk = bHk; val hf = bHf
        fun push(k: Int, f: Float) {
            if (hs >= hk.size) return
            var i = hs++; hk[i] = k; hf[i] = f
            while (i > 0) { val p = (i - 1) / 2; if (hf[p] <= hf[i]) break; val tk = hk[p]; hk[p] = hk[i]; hk[i] = tk; val tf = hf[p]; hf[p] = hf[i]; hf[i] = tf; i = p }
        }
        fun pop(): Int {
            val top = hk[0]; hs--; hk[0] = hk[hs]; hf[0] = hf[hs]
            var i = 0
            while (true) { val l = i * 2 + 1; val r = l + 1; var m = i; if (l < hs && hf[l] < hf[m]) m = l; if (r < hs && hf[r] < hf[m]) m = r; if (m == i) break; val tk = hk[m]; hk[m] = hk[i]; hk[i] = tk; val tf = hf[m]; hf[m] = hf[i]; hf[i] = tf; i = m }
            return top
        }
        val ti = t % nx; val tj = t / nx
        fun h(k: Int): Float { val dx = abs(k % nx - ti).toFloat(); val dy = abs(k / nx - tj).toFloat(); return (max(dx, dy) + 0.4142f * min(dx, dy)) }
        g[s] = 0f; push(s, h(s))
        val di = intArrayOf(1, -1, 0, 0, 1, 1, -1, -1); val dj = intArrayOf(0, 0, 1, -1, 1, -1, 1, -1)
        var found = false
        while (hs > 0) {
            val k = pop()
            if (closed[k]) continue
            if (k == t) { found = true; break }
            closed[k] = true
            val i = k % nx; val j = k / nx
            for (d in 0 until 8) {
                val ii = i + di[d]; val jj = j + dj[d]
                if (ii < 0 || jj < 0 || ii >= nx || jj >= ny) continue
                val kk = jj * nx + ii
                if (!water[kk] || closed[kk]) continue
                if (d >= 4 && (!water[j * nx + ii] || !water[jj * nx + i])) continue      // no cutting corners
                if (strict && !taxiLine(x0 + (i + 0.5f) * cell, y0 + (j + 0.5f) * cell, x0 + (ii + 0.5f) * cell, y0 + (jj + 0.5f) * cell)) continue
                val ng = g[k] + (if (d >= 4) 1.4142f else 1f) * cost(kk)
                if (ng < g[kk]) { g[kk] = ng; from[kk] = k; push(kk, ng + h(kk)) }
            }
        }
        if (!found) return null
        val cells = ArrayList<Int>(); var k = t
        while (k >= 0) { cells.add(k); k = from[k] }
        cells.reverse()
        // pull it straight: from each kept point, jump to the furthest later cell still in sight through roomy water
        fun sight(a: Int, b: Int): Boolean {
            val ax = a % nx + 0.5f; val ay = a / nx + 0.5f; val bx = b % nx + 0.5f; val by = b / nx + 0.5f
            if (strict && !taxiLine(x0 + ax * cell, y0 + ay * cell, x0 + bx * cell, y0 + by * cell)) return false
            val steps = (max(abs(bx - ax), abs(by - ay)) * 2).toInt() + 1
            // a shortcut may not pass closer to the buildings than its two ends (up to ~12 m): it can't cut a corner
            val need = min(clear[a].toInt(), clear[b].toInt()).coerceAtMost(max(2, (12f / cell).toInt()))
            for (st in 0..steps) {
                val f = st.toFloat() / steps
                val c = ((ay + (by - ay) * f).toInt()) * nx + (ax + (bx - ax) * f).toInt()
                if (!water[c] || clear[c] < need) return false
            }
            return true
        }
        val keep = ArrayList<Int>(); var a = 0; keep.add(cells[0])
        while (a < cells.size - 1) {
            var b = cells.size - 1
            while (b > a + 1 && !sight(cells[a], cells[b])) b = if (b - a > 40) a + (b - a) / 2 else b - 1
            keep.add(cells[b]); a = b
        }
        if (strict) {
            val out = FloatArray(keep.size * 2 + 4)
            out[0] = sx; out[1] = sy
            for ((m, c) in keep.withIndex()) {
                out[(m + 1) * 2] = x0 + (c % nx + 0.5f) * cell
                out[(m + 1) * 2 + 1] = y0 + (c / nx + 0.5f) * cell
            }
            out[out.size - 2] = tx; out[out.size - 1] = ty
            return out
        }
        val out = FloatArray(keep.size * 2 + 2)
        out[0] = sx; out[1] = sy
        for ((m, c) in keep.withIndex()) { if (m == 0) continue; out[m * 2] = x0 + (c % nx + 0.5f) * cell; out[m * 2 + 1] = y0 + (c / nx + 0.5f) * cell }
        out[keep.size * 2] = tx; out[keep.size * 2 + 1] = ty
        // The A* cells are all water, but the exact ends are not cells: when the pin (or the boat) snapped into a
        // stretch of water this search box cannot reach -- the box clips the basin's only mouth, so the target
        // was moved to the nearest reachable cell -- the last straight segment to the pin crosses the land
        // between, and the sat-nav drew a confident line over the terminal. A route that runs over land is no
        // route: say so, and the caller searches wider (route()) or shows no solid line. A pin on a fondamenta
        // or a boat against a quay only crosses a few metres of quay, which stays allowed.
        fun landOf(p: FloatArray): Float {
            var land = 0f
            for (i in 0 until p.size / 2 - 1) {
                val dx = p[i * 2 + 2] - p[i * 2]; val dy = p[i * 2 + 3] - p[i * 2 + 1]; val l = hypot(dx, dy)
                var m = 0f
                while (m < l) { if (world.solid(p[i * 2] + dx * m / l, p[i * 2 + 1] + dy * m / l) > 0.6f) land += 2f; m += 2f }
                if (land > 30f) return land
            }
            return land
        }
        if (landOf(out) <= 30f) return out
        // a pin dropped on land (the station, a fondamenta): the route to the nearest water the search reached
        // is still the right course, it just must not draw its last metres over the houses to the exact pin.
        // Only when that water is near the pin, though -- a reachable cell hundreds of metres away on the other
        // side of a terminal is the sealed-basin case above, and that stays no route.
        val trimmed = out.copyOf()
        trimmed[0] = x0 + (keep[0] % nx + 0.5f) * cell; trimmed[1] = y0 + (keep[0] / nx + 0.5f) * cell
        trimmed[trimmed.size - 2] = x0 + (keep[keep.size - 1] % nx + 0.5f) * cell
        trimmed[trimmed.size - 1] = y0 + (keep[keep.size - 1] / nx + 0.5f) * cell
        val nearEnds = hypot(trimmed[0] - sx, trimmed[1] - sy) <= 120f &&
            hypot(trimmed[trimmed.size - 2] - tx, trimmed[trimmed.size - 1] - ty) <= 120f
        return if (nearEnds && landOf(trimmed) <= 30f) trimmed else null
    }
}

internal class Room(val cap: Int) {
    val water = BooleanArray(cap); val clear = ShortArray(cap); val q = IntArray(cap); val comp = ByteArray(cap)
    val g = FloatArray(cap); val from = IntArray(cap); val closed = BooleanArray(cap); val hk = IntArray(cap * 2); val hf = FloatArray(cap * 2)
}
/** the room the planners search in (see RoutePlanner) */
object PlanRoom {
    private val spare = java.util.concurrent.atomic.AtomicReference<Room?>()
    internal fun take(): Room? = spare.getAndSet(null)
    internal fun give(r: Room) { if (r.cap <= KEEP) { val o = spare.getAndSet(r); if (o != null && o.cap > r.cap) spare.set(o) } }
    /** short of memory: not even that one is kept (the next plan makes it again) */
    fun forget() { spare.set(null) }
    /** cells kept between plans, for the test */ internal val kept get() = spare.get()?.cap ?: 0
    /** a bigger one than this is made for the trip that needs it and let go (30 MB for one trip to Chioggia, kept for good) */ const val KEEP = 700_000
}
