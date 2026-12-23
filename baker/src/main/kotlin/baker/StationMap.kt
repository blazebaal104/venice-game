// The lagoon as the police's control room has it on the wall (assets/jobs/station/laguna.jpg): the game's own land and houses, dark, over the stretch in [X0]..
// java -cp ... baker.StationMapKt ASSETS OUT.jpg
package baker

import com.blazebaal.venice.core.*
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File

fun main(a: Array<String>) {
    val world = WorldMap(MapData(File(a[0], "venice.map").inputStream().buffered(1 shl 16))); val w = StationMap.W; val h = StationMap.H; val b = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); val k = w / (StationMap.X1 - StationMap.X0)
    for (y in 0 until h) for (x in 0 until w) { var n = 0; for (i in 0..1) for (j in 0..1) if (world.solid(StationMap.X0 + (x + 0.25f + i * 0.5f) / k, StationMap.Y1 - (y + 0.25f + j * 0.5f) / k) > 0.5f) n++; val f = n / 4f; b.setRGB(x, y, Color(((9 + 29 * f)).toInt(), (24 + 36 * f).toInt(), (40 + 38 * f).toInt()).rgb) }
    val g = b.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = Color(72, 104, 126); val seen = HashSet<Long>(); var ty = StationMap.Y1 - h / k
    while (ty <= StationMap.Y1) { var tx = StationMap.X0; while (tx <= StationMap.X1) { val (i, j) = world.tileCoords(tx, ty); if (seen.add(i.toLong() shl 32 or (j.toLong() and 0xffffffffL))) world.tile(i, j)?.let { t -> for (q in t.buildings) { val m = q.ringSizes.firstOrNull() ?: continue; val p = Path2D.Float(); for (v in 0 until m) { val px = (q.xy[v * 2] + t.ox - StationMap.X0) * k; val py = (StationMap.Y1 - q.xy[v * 2 + 1] - t.oy) * k; if (v == 0) p.moveTo(px, py) else p.lineTo(px, py) }; p.closePath(); g.fill(p) } }; tx += 40f }; ty += 40f }
    g.color = Color(255, 255, 255, 10); val s = 500f * k; var q = 0f; while (q < w) { g.fillRect(q.toInt(), 0, 1, h); q += s }; q = 0f; while (q < h) { g.fillRect(0, q.toInt(), w, 1); q += s }
    val o = javax.imageio.ImageIO.getImageWritersByFormatName("jpg").next(); val p = o.defaultWriteParam; p.compressionMode = javax.imageio.ImageWriteParam.MODE_EXPLICIT; p.compressionQuality = 0.86f; o.output = javax.imageio.ImageIO.createImageOutputStream(File(a[1]).also { it.delete() }); o.write(null, javax.imageio.IIOImage(b, null, null), p); o.dispose()
}
