package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*
import kotlin.math.hypot

/** The water a boat may use, as the game has it: the map with its hand edits, the barene, piers, pontoons, bridges, landmarks and moored boats. */
class Waters(val assets: File, private val without: Boolean = false) {
    val world = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16))); val catalog = BoatCatalog(File(assets, "boats/catalog.txt").readLines())
    /** oriented boxes: x, y, rotation, half length, half width */ private val grid = HashMap<Long, ArrayList<FloatArray>>(); private val tied = FleetBake.moored(catalog)
    val lines: List<String>; val stops: StopLayout.Result
    private fun key(i: Int, j: Int) = (i.toLong() shl 32) xor (j.toLong() and 0xffffffffL)
    private fun put(o: FloatArray) { val r = hypot(o[3], o[4]); for (i in floor((o[0] - r) / 64f).toInt()..floor((o[0] + r) / 64f).toInt()) for (j in floor((o[1] - r) / 64f).toInt()..floor((o[1] + r) / 64f).toInt()) grid.getOrPut(key(i, j)) { ArrayList() }.add(o) }
    private val seen = HashSet<Long>()
    init {
        val edits = File(assets, "map_edits.txt").takeIf { it.isFile }?.let { MapEdits.parse(it.readText()) } ?: MapEdits(); world.edits = edits
        lines = edits.stopLines(File(assets, "landmarks/actv.txt").readLines()); stops = StopLayout.build(lines, world)
        fun mesh(dir: String, name: String) = File(assets, "$dir/$name.mesh").takeIf { it.isFile }?.inputStream()?.let { FleetBake.readMesh(it) }
        val bridges = FleetBake.bridgeBlocks(File(assets, "bridges/bridges.txt").readLines(), { mesh("bridges", it) }, world).toMutableList(); ArsenaleGateCollision.blocks(bridges)
        Fuel.loadConfig { File(assets, "fuel/$it").readText() }
        Obstacles.stops = stops.boxes + Pescheria.box(); Obstacles.reserved = listOf(Pescheria.berth()); Obstacles.bridges = bridges
        Obstacles.landmarkBridges = FleetBake.westHeroBlocks(File(assets, "landmarks/west_blocks.txt").readLines()) + FleetBake.landmarkBridgeBlocks(File(assets, "landmarks/landmarks.txt").readLines(), { mesh("landmarks", it) }, world) +
            Dealer.blocks() + Station.blocks() + Workshop.SITES.flatMap { it.blocks() } + Fuel.stations.flatMap { it.blocks() }
        for (o in Obstacles.reserved + Obstacles.stops + Obstacles.bridges + Obstacles.landmarkBridges + (Station.moored(catalog, false) + Station.moored(catalog, true)).map { val v = catalog.variants[it[3].toInt()]; floatArrayOf(it[0], it[1], it[2], v.len / 2, v.beam / 2) }) put(o)
    }
    /** the moored boats of the tiles round here, read once */
    private fun fetch(x: Float, y: Float) { val (tx, ty) = world.tileCoords(x, y); synchronized(seen) { for (i in tx - 1..tx + 1) for (j in ty - 1..ty + 1) if (seen.add(key(i, j))) world.tile(i, j)?.let { t -> if (!without) for (b in tied(t)) put(b) } } }
    private fun free(x: Float, y: Float): Boolean {
        if (world.solid(x, y) > 0.4f || world.marsh(x, y) > 0.4f) return false
        for (o in synchronized(seen) { grid[key(floor(x / 64f).toInt(), floor(y / 64f).toInt())]?.toTypedArray() } ?: emptyArray()) { val c = cos(o[2]); val s = sin(o[2]); val dx = x - o[0]; val dy = y - o[1]; if (abs(dx * c + dy * s) < o[3] && abs(-dx * s + dy * c) < o[4]) return false }
        val (tx, ty) = world.tileCoords(x, y); world.tilePiers(tx, ty)?.let { (b, p) -> for (o in b) { val c = cos(o[2]); val s = sin(o[2]); val dx = x - o[0]; val dy = y - o[1]; if (abs(dx * c + dy * s) < o[3] && abs(-dx * s + dy * c) < o[4]) return false }; for (q in p) if (q.size >= 6 && inside(q, x, y)) return false }
        return true
    }
    private fun inside(p: FloatArray, x: Float, y: Float): Boolean { var r = false; var j = p.size / 2 - 1; for (i in 0 until p.size / 2) { if ((p[i * 2 + 1] > y) != (p[j * 2 + 1] > y) && x < (p[j * 2] - p[i * 2]) * (y - p[i * 2 + 1]) / (p[j * 2 + 1] - p[i * 2 + 1] + 1e-9f) + p[i * 2]) r = !r; j = i }; return r }
    // ---- how far the nearest thing is, metre by metre, worked out a square at a time
    private val N = 128; private val M = 34; private val far = java.util.concurrent.ConcurrentHashMap<Long, ByteArray>()
    private fun square(i: Int, j: Int) = far.getOrPut(key(i, j)) {
        val n = N + 2 * M; val x0 = i * N - M; val y0 = j * N - M; for (a in 0..2) for (b in 0..2) fetch(x0 + n * a / 2f, y0 + n * b / 2f)
        val inf = 1e6f; val g = FloatArray(n * n) { k -> if (free(x0 + k % n + 0.5f, y0 + k / n + 0.5f)) inf else 0f }; val f = FloatArray(n); val d = FloatArray(n); val v = IntArray(n); val z = FloatArray(n + 1)
        // (Felzenszwalb's exact distance transform, rows then columns)
        fun line() { var k = 0; v[0] = 0; z[0] = -inf; z[1] = inf; for (q in 1 until n) { var s: Float; while (true) { s = ((f[q] + q * q) - (f[v[k]] + v[k] * v[k])) / (2 * q - 2 * v[k]); if (s <= z[k] && k > 0) k-- else break }; if (s <= z[k]) { v[0] = q; z[0] = -inf; z[1] = inf; k = 0 } else { k++; v[k] = q; z[k] = s; z[k + 1] = inf } }; k = 0; for (q in 0 until n) { while (z[k + 1] < q) k++; d[q] = (q - v[k]) * (q - v[k]).toFloat() + f[v[k]] } }
        for (r in 0 until n) { for (q in 0 until n) f[q] = g[r * n + q]; line(); for (q in 0 until n) g[r * n + q] = d[q] }; for (q in 0 until n) { for (r in 0 until n) f[r] = g[r * n + q]; line(); for (r in 0 until n) g[r * n + q] = d[r] }
        ByteArray(N * N) { k -> (sqrt(g[(k / N + M) * n + k % N + M]) * 4f).toInt().coerceAtMost(127).toByte() }
    }
    /** a boat that lies there from now on (its berth) */
    fun moor(o: FloatArray) { synchronized(seen) { put(o) }; fresh(o) }
    /** it casts off */
    fun unmoor(o: FloatArray) { synchronized(seen) { for (g in grid.values) g.removeAll { it === o } }; fresh(o) }
    private fun fresh(o: FloatArray) { for (a in floor((o[0] - 42f) / N).toInt()..floor((o[0] + 42f) / N).toInt()) for (b in floor((o[1] - 42f) / N).toInt()..floor((o[1] + 42f) / N).toInt()) far.remove(key(a, b)) }
    /** metres of free water all round (x, y), up to 31 (to the metre) */
    fun room(x: Float, y: Float): Float { val i = floor(x / N).toInt(); val j = floor(y / N).toInt(); return max(0f, square(i, j)[(floor(y).toInt() - j * N) * N + floor(x).toInt() - i * N] / 4f - 0.5f) }
    /** free water from (x, y) along (ux, uy) up to [most] */
    fun ray(x: Float, y: Float, ux: Float, uy: Float, most: Float): Float { var d = 0f; while (d < most) { val r = room(x + ux * d, y + uy * d); if (r < 0.6f) return d; d += max(0.6f, r * 0.9f) }; return most }
    /** least water beside a hull lying at (x, y, h) */
    fun hull(x: Float, y: Float, h: Float, l: Float, b: Float): Float { val p = max(0f, l - b); var m = 99f; val n = max(1, ceil(p / 1.5f).toInt()); for (k in -n..n) m = min(m, room(x + cos(h) * p * k / n, y + sin(h) * p * k / n) - b); return m }
}
