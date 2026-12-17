// JVM preview of the vector minimap: renders the exact core geometry the phone draws
// (core/MapVector + core/OsmMap + WestOverlay, same palette/order as ui/MapLayer) to PNGs at
// several zooms, so crispness/detail can be verified without a phone. This is a verification
// tool, not a shipped asset: the game draws vectors live and bundles no map picture.
//
// Build/run (from repo root):
//   kotlinc app/src/main/java/com/blazebaal/venice/core/*.kt tools/west/MinimapPreview.kt -include-runtime -d /tmp/minimap-preview.jar
//   java -jar /tmp/minimap-preview.jar app/src/main/assets <out-dir>
package preview

import com.blazebaal.venice.core.*
import java.awt.*
import java.awt.geom.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.*

private fun col(argb: Int) = Color(argb, true)

class Renderer(val map: MapData) {
    private val tileCache = HashMap<Int, MapVector.TileVec?>()
    fun tile(tx: Int, ty: Int): MapVector.TileVec? {
        val k = ty * map.tilesX + tx
        if (!tileCache.containsKey(k)) tileCache[k] = if (map.hasTile(tx, ty)) MapVector.tile(map, tx, ty) else null
        return tileCache[k]
    }

    /** Render centre (cx, cy) world metres at pxPerM into a w x h image. Same layer order as MapLayer. */
    fun render(cx: Float, cy: Float, pxPerM: Float, w: Int, h: Int, label: String): BufferedImage {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = col(MapPalette.WATER); g.fillRect(0, 0, w, h)
        val halfW = w / 2f / pxPerM; val halfH = h / 2f / pxPerM
        val x0 = cx - halfW * 1.05f; val x1 = cx + halfW * 1.05f
        val y0 = cy - halfH * 1.05f; val y1 = cy + halfH * 1.05f
        g.translate(w / 2.0, h / 2.0); g.scale(pxPerM.toDouble(), -pxPerM.toDouble()); g.translate(-cx.toDouble(), -cy.toDouble())
        fun path(xy: FloatArray, dx: Float = 0f, dy: Float = 0f, close: Boolean = true): Path2D {
            val p = Path2D.Float(Path2D.WIND_EVEN_ODD)
            if (xy.size >= 4) {
                p.moveTo(xy[0] + dx, xy[1] + dy)
                for (i in 1 until xy.size / 2) p.lineTo(xy[i * 2] + dx, xy[i * 2 + 1] + dy)
                if (close) p.closePath()
            }
            return p
        }
        fun stroke(xy: FloatArray, widthM: Float, color: Int, dx: Float = 0f, dy: Float = 0f, dash: FloatArray? = null) {
            g.color = col(color)
            g.stroke = BasicStroke(widthM, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, dash, 0f)
            g.draw(path(xy, dx, dy, close = false))
        }
        fun fill(xy: FloatArray, color: Int, dx: Float = 0f, dy: Float = 0f) {
            g.color = col(color); g.fill(path(xy, dx, dy))
        }
        val tiles = ArrayList<MapVector.TileVec>()
        val tx0 = floor((x0 - map.minX) / TILE_SIZE).toInt(); val tx1 = floor((x1 - map.minX) / TILE_SIZE).toInt()
        val ty0 = floor((y0 - map.minY) / TILE_SIZE).toInt(); val ty1 = floor((y1 - map.minY) / TILE_SIZE).toInt()
        for (ty in ty0..ty1) for (tx in tx0..tx1) tile(tx, ty)?.let { tiles.add(it) }
        val detail = pxPerM > 0.16f; val fine = pxPerM > 0.55f; val finer = pxPerM > 1.6f

        for (cls in intArrayOf(8, 1, 2, 3, 5, 7, 4, 6)) {
            g.color = col(MapPalette.GROUND[cls])
            for (t in tiles) for (r in t.ground[cls]) g.fill(path(r))
        }
        for (a in OsmMap.areas) if (a.hits(x0, y0, x1, y1)) fill(a.xy, OsmMap.areaColor(a.kind))
        for (t in tiles) for (wl in t.walls) stroke(wl, max(0.7f, 1.1f / pxPerM), MapPalette.COAST, t.ox, t.oy)
        for (t in tiles) for (pp in t.pierPolys) fill(pp, MapPalette.PIER)
        for (p in WestOverlay.polys) if (p.hits(x0, y0, x1, y1)) fill(p.xy, when (p.kind) {
            0 -> MapPalette.GROUND[7]; 2 -> MapPalette.GROUND[6]; 3 -> MapPalette.GROUND[4]; else -> MapPalette.GROUND[5] })
        // OSM lines
        for (pass in 0..2) {
            if (pass == 2 && !fine) break
            for (l in OsmMap.lines) {
                if (l.westOwned || !l.hits(x0, y0, x1, y1)) continue
                when (pass) {
                    0 -> if (l.kind < OsmMap.L_PATH) stroke(l.xy, l.width + max(0.8f, 1.4f / pxPerM), MapPalette.ROAD_CASING)
                    1 -> {
                        stroke(l.xy, if (l.kind >= OsmMap.L_PATH) max(l.width, 1f / pxPerM) else l.width, when {
                            l.kind == OsmMap.L_WATERWAY -> MapPalette.WATER
                            l.kind >= OsmMap.L_PATH -> 0xFFEFE6D2.toInt()
                            l.kind == OsmMap.L_RAIL -> MapPalette.RAIL_BED
                            else -> MapPalette.ROAD })
                        if (l.kind == OsmMap.L_RAIL) rails(g, l.xy, pxPerM)
                    }
                    else -> if (l.kind == OsmMap.L_ROAD && l.width >= 6.5f)
                        stroke(l.xy, max(0.16f, 0.9f / pxPerM), MapPalette.ROAD_MARK, dash = floatArrayOf(3f, 4.5f))
                }
            }
        }
        // west lines
        for (pass in 0..2) {
            if (pass == 2 && !fine) break
            for (l in WestOverlay.lines) {
                if (l.kind != 0 || !l.hits(x0, y0, x1, y1)) continue
                val (wdt, cc, dash) = when (pass) {
                    0 -> Triple(l.width + max(0.9f, 1.6f / pxPerM), MapPalette.ROAD_CASING, null)
                    1 -> Triple(l.width, MapPalette.ROAD, null)
                    else -> Triple(max(0.16f, 0.9f / pxPerM), MapPalette.ROAD_MARK, floatArrayOf(3f, 4.5f))
                }
                if (pass == 2 && l.width < 6.5f) continue
                var i = 0
                while (i + 3 < l.xy.size) {
                    val ax = l.xy[i]; val ay = l.xy[i + 1]; val bx = l.xy[i + 2]; val by = l.xy[i + 3]
                    if (!WestOverlay.roadSuppressed((ax + bx) / 2, (ay + by) / 2, bx - ax, by - ay))
                        stroke(floatArrayOf(ax, ay, bx, by), wdt, cc, dash = dash)
                    i += 2
                }
            }
        }
        for (l in WestOverlay.lines) {
            if (!l.hits(x0, y0, x1, y1)) continue
            when (l.kind) {
                4 -> stroke(l.xy, max(l.width, 1f / pxPerM), MapPalette.GROUND[5])
                1, 2 -> {
                    stroke(l.xy, if (l.kind == 2) l.width else max(l.width, 2.2f / pxPerM),
                        if (l.kind == 2) MapPalette.GROUND[4] else MapPalette.RAIL_BED)
                    if (fine && l.kind == 1) sleepers(g, l.xy, pxPerM)
                    rails(g, l.xy, pxPerM)
                }
                3 -> {
                    stroke(l.xy, 4.6f, MapPalette.SHADOW, 3f, -4f)
                    stroke(l.xy, 4.6f, MapPalette.MOVER_DECK)
                    stroke(l.xy, max(0.3f, 1f / pxPerM), MapPalette.MOVER_LINE)
                }
            }
        }
        if (fine) for (st in MapVector.MOVER_STATIONS) fill(rect(st[0], st[1], st[2], 19.5f, 2.9f), MapPalette.MOVER_DECK)
        if (detail) {
            for (pass in 0..1) for (t in tiles) for (br in t.bridges)
                stroke(br.xy, br.width + if (pass == 0) 1f else 0f,
                    if (pass == 0) MapPalette.BRIDGE_CASING else MapPalette.BRIDGE, t.ox, t.oy)
            for (t in tiles) for (p in t.piers) stroke(p.xy, max(p.width, 1.2f), MapPalette.PIER, t.ox, t.oy)
            for (t in tiles) for (b in t.buildings) {
                val sh = min(b.height * 0.45f, 14f)
                var o = 0
                for (size in b.ringSizes) { fill(b.xy.copyOfRange(o * 2, (o + size) * 2), MapPalette.SHADOW, sh * 0.7f, -sh); o += size }
            }
            for (t in tiles) for (b in t.buildings) {
                var o = 0
                for (size in b.ringSizes) { fill(b.xy.copyOfRange(o * 2, (o + size) * 2), b.roof()); o += size }
            }
            for (b in OsmMap.extraBuildings) fill(b.xy, b.roof)
            if (finer) for (t in tiles) for (b in t.buildings) {
                var o = 0
                for (size in b.ringSizes) { stroke(b.xy.copyOfRange(o * 2, (o + size) * 2) +
                    floatArrayOf(b.xy[o * 2], b.xy[o * 2 + 1]), max(0.18f, 0.8f / pxPerM), MapPalette.ROOF_OUTLINE); o += size }
            }
            // hero footprints
            fill(MapVector.STATION, MapPalette.SHADOW, 5f, -7f); fill(MapVector.GARAGE, MapPalette.SHADOW, 6f, -8f)
            fill(MapVector.STATION, MapPalette.STATION_ROOF); fill(MapVector.GARAGE, MapPalette.GARAGE_DECK)
            if (fine) {
                val a = Math.toRadians(MapVector.GARAGE_ROT.toDouble()); val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
                for (ly in floatArrayOf(-21f, -9f, 3f, 15f)) {
                    fun gp(lx: Float) = floatArrayOf(-2239f + lx * ca - ly * sa, 952f + lx * sa + ly * ca)
                    val p0 = gp(-66f); val p1 = gp(66f)
                    stroke(floatArrayOf(p0[0], p0[1], p1[0], p1[1]), 3.6f, 0x78283440.toInt())
                }
            }
            stroke(MapVector.STATION + floatArrayOf(MapVector.STATION[0], MapVector.STATION[1]), max(0.25f, 1f / pxPerM), MapPalette.ROOF_OUTLINE)
            stroke(MapVector.GARAGE + floatArrayOf(MapVector.GARAGE[0], MapVector.GARAGE[1]), max(0.25f, 1f / pxPerM), MapPalette.ROOF_OUTLINE)
        }
        if (fine) {
            g.color = col(MapPalette.TREE)
            for (t in tiles) {
                var i = 0
                while (i < t.trees.size) {
                    val x = t.trees[i]; val y = t.trees[i + 1]
                    if (x in x0..x1 && y in y0..y1) g.fill(Ellipse2D.Float(x - 2.3f, y - 2.3f, 4.6f, 4.6f))
                    i += 2
                }
            }
        }
        // chrome: label, scale bar, attribution (screen space)
        g.setTransform(java.awt.geom.AffineTransform())
        g.font = Font("SansSerif", Font.BOLD, 22)
        g.color = Color(10, 27, 50, 220); g.fillRoundRect(14, 14, g.fontMetrics.stringWidth(label) + 28, 40, 20, 20)
        g.color = Color.WHITE; g.drawString(label, 28, 42)
        val metres = listOf(20f, 50f, 100f, 200f, 500f, 1000f).lastOrNull { it * pxPerM < 220 } ?: 20f
        g.stroke = BasicStroke(3f); g.color = Color.WHITE
        val sy = h - 26
        g.drawLine(20, sy, 20 + (metres * pxPerM).toInt(), sy)
        g.font = Font("SansSerif", Font.BOLD, 18)
        g.drawString(if (metres >= 1000) "${(metres / 1000).toInt()} km" else "${metres.toInt()} m", 20, sy - 10)
        val attr = "© OpenStreetMap contributors"
        g.font = Font("SansSerif", Font.PLAIN, 16)
        g.drawString(attr, w - g.fontMetrics.stringWidth(attr) - 16, h - 14)
        g.dispose()
        return img
    }

    private fun rails(g: Graphics2D, xy: FloatArray, pxPerM: Float) {
        g.color = col(MapPalette.RAIL_STEEL)
        g.stroke = BasicStroke(max(0.14f, 0.9f / pxPerM), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        var i = 0
        while (i + 3 < xy.size) {
            val ax = xy[i]; val ay = xy[i + 1]; val bx = xy[i + 2]; val by = xy[i + 3]
            val dx = bx - ax; val dy = by - ay; val len = kotlin.math.hypot(dx, dy)
            if (len > 0.05f) {
                val nx = -dy / len * 0.72f; val ny = dx / len * 0.72f
                g.draw(Line2D.Float(ax + nx, ay + ny, bx + nx, by + ny))
                g.draw(Line2D.Float(ax - nx, ay - ny, bx - nx, by - ny))
            }
            i += 2
        }
    }
    private fun sleepers(g: Graphics2D, xy: FloatArray, pxPerM: Float) {
        g.color = col(MapPalette.SLEEPER)
        g.stroke = BasicStroke(max(0.28f, 1f / pxPerM), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        var i = 0
        while (i + 3 < xy.size) {
            val ax = xy[i]; val ay = xy[i + 1]; val bx = xy[i + 2]; val by = xy[i + 3]
            val dx = bx - ax; val dy = by - ay; val len = kotlin.math.hypot(dx, dy)
            if (len > 0.05f) {
                val nx = -dy / len; val ny = dx / len
                var d = 0.7f
                while (d < len) {
                    val px = ax + dx * d / len; val py = ay + dy * d / len
                    g.draw(Line2D.Float(px - nx * 1.25f, py - ny * 1.25f, px + nx * 1.25f, py + ny * 1.25f))
                    d += 1.35f
                }
            }
            i += 2
        }
    }
    private fun rect(cx: Float, cy: Float, rotDeg: Float, halfL: Float, halfW: Float): FloatArray {
        val a = Math.toRadians(rotDeg.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val out = FloatArray(8)
        val corners = arrayOf(floatArrayOf(-halfL, -halfW), floatArrayOf(halfL, -halfW),
            floatArrayOf(halfL, halfW), floatArrayOf(-halfL, halfW))
        for ((i, p) in corners.withIndex()) { out[i * 2] = cx + p[0] * c - p[1] * s; out[i * 2 + 1] = cy + p[0] * s + p[1] * c }
        return out
    }
}

fun main(args: Array<String>) {
    val assets = File(args[0]); val outDir = File(args[1]); outDir.mkdirs()
    val map = File(assets, "venice.map").inputStream().use { MapData(it) }
    val r = Renderer(map)
    println("OSM extract: ${OsmMap.lines.size} lines, ${OsmMap.areas.size} areas, ${OsmMap.extraBuildings.size} extra buildings")
    println("WestData: ${WestOverlay.lines.size} lines, ${WestOverlay.polys.size} polys")
    // name, cx, cy, pxPerM, w, h, label
    val shots = listOf(
        arrayOf("ferrovia-z1-overview", -1650f, 850f, 0.55f, 1500, 1000, "Ferrovia — vector map (overview)"),
        arrayOf("ferrovia-z2-throat", -1620f, 880f, 1.4f, 1500, 1000, "Ferrovia throat — tracks/platforms"),
        arrayOf("ferrovia-z3-station", -1450f, 800f, 3.2f, 1500, 1000, "Santa Lucia station — zoomed in"),
        arrayOf("ferrovia-z4-maxzoom", -1560f, 870f, 7.0f, 1500, 1000, "Max zoom — sleepers/rails crisp"),
        arrayOf("tronchetto", -2320f, 900f, 1.1f, 1500, 1000, "Tronchetto — garage, lots, People Mover"),
        arrayOf("ple-roma", -1750f, 620f, 1.4f, 1500, 1000, "Piazzale Roma — roads, tram, aprons"),
        arrayOf("liberta-causeway", -2350f, 1400f, 0.8f, 1500, 1000, "Ponte della Libertà — road + rail decks"),
        arrayOf("centro-calli", -500f, 500f, 1.6f, 1500, 1000, "Santa Croce / Canal Grande — calli network"),
        arrayOf("west-wide", -2000f, 750f, 0.32f, 1600, 1100, "West Venice wide"),
        arrayOf("minimap-ferrovia", -1500f, 780f, 1.15f, 520, 520, "Minimap size"),
    )
    for (s in shots) {
        val img = r.render(s[1] as Float, s[2] as Float, s[3] as Float, s[4] as Int, s[5] as Int, s[6] as String)
        val f = File(outDir, "${s[0]}.png")
        ImageIO.write(img, "png", f)
        println("${f.name} ${img.width}x${img.height}")
    }
}
