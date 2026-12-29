// The land mask and the houses as the game has them, half a metre a cell, a bit each: what tools/bridges/place.py puts the bridges on.
//   java ... baker.CanalDumpKt ASSETS OUT
package baker

import com.blazebaal.venice.core.*
import java.io.*

fun main(a: Array<String>) {
    val assets = File(a[0]); val out = File(a[1]).also { it.mkdirs() }; val w = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16)))
    w.edits = File(assets, "map_edits.txt").takeIf { it.isFile }?.let { MapEdits.parse(it.readText()) } ?: MapEdits()
    Exclusions.zones = Exclusions.of(File(assets, "landmarks/landmarks.txt").readLines(), w.edits!!)
    val c = 0.5f; val nx = (w.map.tilesX * TILE_SIZE / c).toInt(); val ny = (w.map.tilesY * TILE_SIZE / c).toInt(); val land = ByteArray(nx / 8 * ny); val house = ByteArray(nx / 8 * ny)
    java.util.stream.IntStream.range(0, ny).parallel().forEach { j -> for (i in 0 until nx) if (w.solid(w.map.minX + (i + 0.5f) * c, w.map.minY + (j + 0.5f) * c) > 0.5f) land[j * (nx / 8) + i / 8] = (land[j * (nx / 8) + i / 8].toInt() or (1 shl i % 8)).toByte() }
    for (ty in 0 until w.map.tilesY) for (tx in 0 until w.map.tilesX) { val t = w.tile(tx, ty) ?: continue
        for (h in t.buildings) { val m = h.ringSizes[0]; if (h.height < 1.5f || m < 3) continue; var y0 = 1e9f; var y1 = -1e9f; for (k in 0 until m) { y0 = minOf(y0, h.xy[k * 2 + 1]); y1 = maxOf(y1, h.xy[k * 2 + 1]) }
            var j = kotlin.math.ceil((y0 + t.oy - w.map.minY) / c - 0.5f).toInt(); while (true) { val y = w.map.minY + (j + 0.5f) * c - t.oy; if (y > y1) break; val xs = ArrayList<Float>(); var p = m - 1
                for (k in 0 until m) { val ya = h.xy[p * 2 + 1]; val yb = h.xy[k * 2 + 1]; if ((ya > y) != (yb > y)) xs.add(h.xy[p * 2] + (h.xy[k * 2] - h.xy[p * 2]) * (y - ya) / (yb - ya)); p = k }; xs.sort()
                for (q in 0 until xs.size / 2) { val i0 = kotlin.math.ceil((xs[q * 2] + t.ox - w.map.minX) / c - 0.5f).toInt(); val i1 = kotlin.math.floor((xs[q * 2 + 1] + t.ox - w.map.minX) / c - 0.5f).toInt(); if (j in 0 until ny) for (i in maxOf(0, i0)..minOf(nx - 1, i1)) house[j * (nx / 8) + i / 8] = (house[j * (nx / 8) + i / 8].toInt() or (1 shl i % 8)).toByte() }; j++ } } }
    File(out, "land.bits").writeBytes(land); File(out, "house.bits").writeBytes(house); File(out, "grid.txt").writeText("${w.map.minX} ${w.map.minY} $c $nx $ny\n")
}
