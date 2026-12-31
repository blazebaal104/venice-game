package baker

import com.blazebaal.venice.core.BerthBake
import com.blazebaal.venice.core.BridgeBake
import com.blazebaal.venice.core.StopLayout
import com.blazebaal.venice.core.ChrPack
import com.blazebaal.venice.core.FleetBake
import com.blazebaal.venice.core.MapData
import com.blazebaal.venice.core.MapEdits
import com.blazebaal.venice.core.MeshPack
import com.blazebaal.venice.core.WorldMap
import java.io.File
import java.util.stream.Collectors

/**
 * app/src/main/assets as the APK gets them: the models and the people packed (core/MeshPack, core/ChrPack: each one is read
 * back and compared before it is written) and what the game never opens left out: a picture whose .etc next to it is what
 * the game loads, and the clothes nobody can wear any more. Everything else as it is.
 */
fun main(args: Array<String>) {
    val from = File(args[0]); val to = File(args[1]); to.deleteRecursively(); to.mkdirs()
    val files = from.walkTopDown().filter { it.isFile }.toList()
    val names = files.map { it.relativeTo(from).invariantSeparatorsPath }.toHashSet()
    // read through render/Gl.kt Sheet: the .etc if there is one, never both
    val sheets = setOf("fuel/boats/moored.webp", "boats/police/launch.jpg", "jobs/ambulance/amb.jpg", "jobs/stall/stall.webp", "jobs/ferry/wood.jpg", "jobs/ferry/signs.jpg") + listOf("goods", "boat_0", "boat_1", "boat_2").map { "jobs/cargo/$it.webp" }
    fun unread(n: String) = ((n.startsWith("landmarks/") || n.startsWith("bridges/")) && n.endsWith("_atlas.jpg") || n in sheets) && n.substringBeforeLast('.') + ".etc" in names
    // the photo materials (render/Gl TexArrays): the .etc alone; the PNGs and JPEGs stay for the map editor's tools
    fun material(n: String) = n.startsWith("tex/") && (n.endsWith(".png") || n.endsWith(".jpg")) && n.substringBeforeLast('.') + ".etc" in names
    // the stations' rooms (render/StationRooms): the compressed sheets (tools/textures/station.py). prints.jpg stays (a page shows it too) and so does the rooms' light (_lamp, _day)
    fun room(n: String): Boolean { if (!n.startsWith("jobs/station/") || !n.endsWith(".jpg") || n.endsWith("/prints.jpg")) return false
        val b = n.removeSuffix(".jpg"); return b.removeSuffix("_a") + ".etc" in names }
    // a garment taken out of the wardrobe (core/Look: hidden, a saved look that wears it opens without) and the pictures only such ones have
    val (gone, worn) = files.filter { it.name.endsWith(".chr") }.partition { f -> com.blazebaal.venice.core.Wardrobe.all.any { it.hidden && "characters/" + it.asset == f.relativeTo(from).invariantSeparatorsPath } }
    val used = worn.map { String(ChrPack.open(it.inputStream()), Charsets.ISO_8859_1) }
    val old = gone.map { it.relativeTo(from).invariantSeparatorsPath }.toHashSet(); names.filterTo(old) { n -> n.startsWith("characters/tex/") && n.substringAfterLast('/').let { t -> used.none { t in it } } }
    println("left out: ${old.size} files of clothes, ${files.count { material(it.relativeTo(from).invariantSeparatorsPath) }} plain materials")
    val sizes = files.parallelStream().map { f ->
        val n = f.relativeTo(from).invariantSeparatorsPath
        if (unread(n) || material(n) || room(n) || n in old) return@map longArrayOf(f.length(), 0)
        val out = File(to, n); out.parentFile.mkdirs()
        val packed = if (n.endsWith(".mesh")) pack(f) else if (n.endsWith(".chr")) person(f) else null
        if (packed != null) out.writeBytes(packed) else f.copyTo(out, true)
        longArrayOf(f.length(), out.length())
    }.collect(Collectors.toList())
    // what the bridges mean to a boat (core/BridgeBake)
    val t0 = System.currentTimeMillis(); val edits = MapEdits.parse(File(from, "map_edits.txt").takeIf { it.isFile }?.readText() ?: "")
    val world = WorldMap(MapData(File(from, "venice.map").inputStream().buffered(1 shl 16))).also { if (edits.objects.isNotEmpty()) it.edits = edits }
    val baked = BridgeBake.all(File(from, "bridges/bridges.txt").readLines(), edits, { n -> File(from, "bridges/$n.mesh").takeIf { it.isFile }?.inputStream()?.use { FleetBake.readMesh(it) } }, world)
    BridgeBake.write(baked, File(to, "bridges/blocks.bin").outputStream()); println("bridges: ${baked.headroom.size} with their headroom, ${baked.blocks.size} boxes in the water, ${System.currentTimeMillis() - t0} ms")
    // every berth of the city (core/BerthBake)
    val t1 = System.currentTimeMillis(); fun lines(n: String) = File(from, n).readLines()
    val stops = StopLayout.build(edits.stopLines(lines("landmarks/actv.txt")), world).stops
    val berths = BerthBake.all(lines("taxi_points.txt"), stops, world, BerthBake.heights(lines("landmarks/landmarks.txt"), edits) { n -> File(from, "landmarks/$n.mesh").takeIf { it.isFile }?.inputStream()?.use { FleetBake.readMesh(it) } })
    BerthBake.write(berths, File(to, "jobs/berths.bin").also { it.parentFile.mkdirs() }.outputStream()); println("berths: ${berths.size}, ${System.currentTimeMillis() - t1} ms")
    println("assets: ${files.size} files, ${sizes.sumOf { it[0] } / 1_000_000} MB -> ${sizes.sumOf { it[1] } / 1_000_000} MB")
}

/** null: leave the file alone (not smaller, or it would not come back as it should) */
fun pack(f: File): ByteArray? = try {
    val a = f.inputStream().use { FleetBake.readMesh(it) }; val want = MeshPack.settle(a, MeshPack.fractions(a)); val b = MeshPack.write(a)
    val back = b.inputStream().use { FleetBake.readMesh(it) }
    val same = back.size == a.size && a.indices.all { want[it].toRawBits() == back[it].toRawBits() || want[it] == 0f && back[it] == 0f }
    if (!same) System.err.println("${f.name}: did not come back the same, left as it is")
    b.takeIf { same && it.size < f.length() }
} catch (e: Exception) { System.err.println("${f.name}: $e, left as it is"); null }

/** a character file (core/ChrPack): it has to come back as long, and packed again it has to be the same */
fun person(f: File): ByteArray? = try {
    val a = ChrPack.open(f.inputStream()); val b = ChrPack.pack(a); val back = ChrPack.open(b.inputStream())
    val same = back.size == a.size && ChrPack.pack(back).contentEquals(b)
    if (!same) System.err.println("${f.name}: did not come back the same, left as it is")
    b.takeIf { same && it.size < f.length() }
} catch (e: Exception) { System.err.println("${f.name}: $e, left as it is"); null }
