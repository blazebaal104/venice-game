package baker

import com.blazebaal.venice.core.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Plans every vaporetto route of ACTV's current timetable on the build machine (the game's own FleetPlan, shared
 *  source) and writes them as an APK asset, so the phone never has to plan them.
 *  args: assets dir, output file, GTFS url. Never fails the build: without the timetable the phone plans as before. */
fun main(args: Array<String>) {
    val out = File(args[1])
    val gtfs = download(args[2]) ?: run { println("fleet: timetable not reachable, nothing baked"); return }
    bakeLegs(File(args[0]), gtfs, out)
}

/** plans every leg of the timetable; false (and no file) if anything went wrong */
fun bakeLegs(assets: File, gtfs: ByteArray, out: File): Boolean {
    try {
        val t0 = System.currentTimeMillis()
        val world = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16)))
        val lay = StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world)
        val berths = FleetBake.berths(lay.stops, world)
        val bridges = FleetBake.bridgeBlocks(File(assets, "bridges/bridges.txt").readLines(), { m ->
            File(assets, "bridges/$m.mesh").takeIf { it.exists() }?.inputStream()?.let { FleetBake.readMesh(it) } }, world)
        val lmBridges = FleetBake.landmarkBridgeBlocks(File(assets, "landmarks/landmarks.txt").readLines(), { m ->
            File(assets, "landmarks/$m.mesh").takeIf { it.exists() }?.inputStream()?.let { FleetBake.readMesh(it) } }, world)
        val cat = BoatCatalog(File(assets, "boats/catalog.txt").readLines())
        if (cat.variants.isNotEmpty()) Navigator.moored = FleetBake.moored(cat)
        val westBlocks = File(assets, "landmarks/west_blocks.txt").takeIf { it.exists() }?.let { FleetBake.westHeroBlocks(it.readLines()) } ?: emptyList()
        val nav = Navigator(world); nav.setBlockers(lay.boxes + bridges + lmBridges + westBlocks)
        val keys = FleetBake.legsOf(gtfs.inputStream(), berths, world.map.lat0, world.map.lon0)
        println("fleet: ${berths.size} berths, ${bridges.size} + ${lmBridges.size} + ${westBlocks.size} bridge blocks, ${keys.size} legs in the timetable")
        val plan = FleetPlan(nav, berths, null)
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        var last = 0L
        plan.buildAll(keys, threads) { done, total -> val now = System.currentTimeMillis(); if (now - last > 10_000) { last = now; println("fleet: $done/$total") } }
        out.parentFile.mkdirs()
        out.outputStream().buffered().use { plan.writeLegs(it) }
        println("fleet: ${plan.legCount} legs, ${out.length() / 1024} KB in ${(System.currentTimeMillis() - t0) / 1000}s")
        return true
    } catch (e: Throwable) {
        println("fleet: baking failed ($e), the phone will plan the routes itself"); e.printStackTrace()
        out.delete(); return false
    }
}

fun download(url: String): ByteArray? {
    if (!url.startsWith("http")) return File(url).takeIf { it.exists() }?.readBytes()
    repeat(3) {
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 20_000; c.readTimeout = 60_000; c.setRequestProperty("User-Agent", "Mozilla/5.0 (venice-game build)")
            try { if (c.responseCode == 200) return c.inputStream.readBytes() else println("fleet: HTTP ${c.responseCode}") } finally { c.disconnect() }
        } catch (e: Exception) { println("fleet: download failed: $e") }
    }
    return null
}
