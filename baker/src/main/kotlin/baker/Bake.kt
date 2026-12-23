package baker

import com.blazebaal.venice.core.CityMesher
import com.blazebaal.venice.core.MapData
import com.blazebaal.venice.core.SubCells
import com.blazebaal.venice.core.TilePack
import com.blazebaal.venice.core.WorldMap
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** args: venice.map, output dir. Each tile in core/TilePack's format. */
fun main(args: Array<String>) {
    val map = MapData(File(args[0]).inputStream().buffered(1 shl 16))
    val world = WorldMap(map)
    // the approved map edits (map editor) are baked in: the tiles in the APK already carry them
    File(File(args[0]).parentFile, "map_edits.txt").takeIf { it.isFile }?.let { f ->
        val e = com.blazebaal.venice.core.MapEdits.parse(f.readText())
        if (e.objects.isNotEmpty()) { world.edits = e; println("map edits: ${e.objects.size} objects") }
    }
    // where a hand-built landmark stands the map's own building goes, as the game does with the chunks it meshes itself
    val marks = File(File(args[0]).parentFile, "landmarks/landmarks.txt")
    com.blazebaal.venice.core.Exclusions.zones = com.blazebaal.venice.core.Exclusions.of(marks.readLines(), world.edits ?: com.blazebaal.venice.core.MapEdits())
    println("landmark zones: ${com.blazebaal.venice.core.Exclusions.zones.size}")
    val out = File(args[1]); out.deleteRecursively(); out.mkdirs()
    val pool = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
    val meshers = ThreadLocal.withInitial { CityMesher() }
    val tiles = AtomicInteger(); val raw = AtomicLong(); val packed = AtomicLong()
    val t0 = System.currentTimeMillis()
    // the historic centre, the Giudecca and San Giorgio: where the game is played. Everything else is meshed on the
    // phone the first time it's seen and kept in its cache (which now survives app updates)
    val x0 = -2900f; val x1 = 2300f; val y0 = -1500f; val y1 = 1900f
    for (ty in 0 until map.tilesY) for (tx in 0 until map.tilesX) {
        if (!map.hasTile(tx, ty)) continue
        val cx = map.minX + (tx + 0.5f) * 256f; val cy = map.minY + (ty + 0.5f) * 256f
        if (cx < x0 || cx > x1 || cy < y0 || cy > y1) continue
        pool.execute {
            val t = world.tile(tx, ty) ?: return@execute
            val m = meshers.get().build(t)
            val arrays = arrayOf(m.facade, m.generic, m.detail, m.vegetation)
            val strides = intArrayOf(16, 12, 12, 12)
            val bytes = 4 * 6 + arrays.sumOf { it.size } * 4
            val settled = arrays.mapIndexed { k, a -> TilePack.settle(a, strides[k]) }
            val split = settled.mapIndexed { k, a -> if (a.isEmpty()) null else SubCells.split(java.nio.FloatBuffer.wrap(a), strides[k]) }      // (sorts in place)
            val b = TilePack.write(m.hasMarsh, settled, strides, split.map { it?.second })
            // read back as the phone will: a tile that is not what the mesher made must never ship
            val back = b.inputStream().let { java.util.zip.InflaterInputStream(it) }.use { TilePack.read(it) }!!
            for ((k, a) in settled.withIndex()) { val r = back.meshes[k]; val e = split[k]?.second
                check(if (r == null) a.isEmpty() else r.expand(strides[k]).contentEquals(a) && r.cells.first.contentEquals(e!!.first) && r.cells.count.contentEquals(e.count) && r.cells.box.contentEquals(e.box) && r.cells.walls.contentEquals(e.walls)) { "tile $tx,$ty mesh $k" } }
            File(out, "${tx}_$ty.gtc").writeBytes(b)
            tiles.incrementAndGet(); raw.addAndGet(bytes.toLong()); packed.addAndGet(b.size.toLong())
        }
    }
    pool.shutdown(); pool.awaitTermination(1, TimeUnit.HOURS)
    println("baked ${tiles.get()} tiles: ${raw.get() / 1048576} MB of meshes -> ${packed.get() / 1048576} MB in the APK, ${(System.currentTimeMillis() - t0) / 1000} s")
}
