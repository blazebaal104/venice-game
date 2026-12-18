// Bakes the offline map shipped in the app (assets/maptiles): the same vector map the phone used
// to draw live (Renderer in MinimapPreview.kt: core/MapVector + OsmMap + WestOverlay), rendered
// once into a pyramid of 512 px tiles, 0.5 m/px at the sharpest level up to 32 m/px for the whole
// lagoon. The game only blits bitmaps, so the map costs nothing per frame and gets sharper as you
// zoom. Tiles that are open water are not written (the app paints water there).
//
// Build/run (from repo root, see MinimapPreview.kt for the compile line, add this file), then
//   java -jar mapraster.jar app/src/main/assets /tmp/maptiles-png
//   python3 tools/west/pack_maptiles.py /tmp/maptiles-png app/src/main/assets/maptiles
package raster

import com.blazebaal.venice.core.*
import preview.Renderer
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.*

val RASTER_MPP = floatArrayOf(0.5f, 1f, 2f, 4f, 8f, 16f, 32f)
const val RASTER_PX = 512

fun main(args: Array<String>) {
    val assets = File(args[0]); val out = File(args[1]); out.mkdirs()
    val map = File(assets, "venice.map").inputStream().use { MapData(it) }
    val r = Renderer(map)
    val x0 = map.minX; val y0 = map.minY
    val x1 = map.minX + map.tilesX * TILE_SIZE; val y1 = map.minY + map.tilesY * TILE_SIZE
    val water = MapPalette.WATER and 0xFFFFFF
    for ((lv, mpp) in RASTER_MPP.withIndex()) {
        val span = RASTER_PX * mpp
        val nx = ceil((x1 - x0) / span).toInt(); val ny = ceil((y1 - y0) / span).toInt()
        val dir = File(out, "$lv"); dir.mkdirs()
        var kept = 0
        for (ty in 0 until ny) for (tx in 0 until nx) {
            val cx = x0 + (tx + 0.5f) * span; val cy = y0 + (ty + 0.5f) * span
            val img = r.render(cx, cy, 1f / mpp, RASTER_PX, RASTER_PX, "", bare = true)
            var land = 0
            var j = 0
            while (j < RASTER_PX) { var i = 0; while (i < RASTER_PX) { if ((img.getRGB(i, j) and 0xFFFFFF) != water) land++; i += 4 }; j += 4 }
            if (land == 0) continue
            ImageIO.write(img, "png", File(dir, "${tx}_$ty.png")); kept++
        }
        println("level $lv ${mpp} m/px: ${nx}x$ny grid, $kept tiles")
    }
    File(out, "index.txt").writeText("$x0 $y0 $RASTER_PX ${RASTER_MPP.joinToString(" ")}\n")
}
