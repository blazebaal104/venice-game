// What stands on the ground along the Grand Canal, for tools/town (where people can walk, where shops can go): every triangle of the city as the game draws it, the land
// mask and the houses' outlines. args: assets, output folder.
package baker

import com.blazebaal.venice.core.*
import java.io.*
import java.nio.*
import kotlin.math.*

object TownDump {
    /** which of core/TownAreas: -Darea=name */ val AREA = TownAreas.ALL.first { it.name == (System.getProperty("area") ?: "centro") }; val X0 = AREA.x0; val Y0 = AREA.y0; val X1 = AREA.x0 + AREA.w; val Y1 = AREA.y0 + AREA.h
    fun world(assets: File): WorldMap { val w = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16)))
        val e = MapEdits.parse(File(assets, "map_edits.txt").takeIf { it.isFile }?.readText() ?: ""); if (e.objects.isNotEmpty()) w.edits = e
        Exclusions.zones = Exclusions.of(File(assets, "landmarks/landmarks.txt").readLines(), e); return w }
    @JvmStatic fun main(a: Array<String>) {
        val assets = File(a[0]); val out = File(a[1]).also { it.mkdirs() }; val w = world(assets); val e = w.edits ?: MapEdits()
        val f = DataOutputStream(File(out, "tris.bin").outputStream().buffered(1 shl 20)); var n = 0; val b = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN)
        fun tri(kind: Int, p: FloatArray) { if (max(p[0], max(p[3], p[6])) < X0 || min(p[0], min(p[3], p[6])) > X1 || max(p[1], max(p[4], p[7])) < Y0 || min(p[1], min(p[4], p[7])) > Y1) return; if (min(p[2], min(p[5], p[8])) > 14f) return
            b.clear(); b.putInt(kind); for (v in p) b.putFloat(v); f.write(b.array()); n++ }
        val p = FloatArray(9)
        fun soup(kind: Int, d: FloatArray, stride: Int, ox: Float, oy: Float) { var i = 0; while (i + 3 * stride <= d.size) { for (k in 0..2) { p[k * 3] = d[i + k * stride] + ox; p[k * 3 + 1] = d[i + k * stride + 1] + oy; p[k * 3 + 2] = d[i + k * stride + 2] }; tri(kind, p); i += 3 * stride } }
        fun placed(kind: Int, d: FloatArray, stride: Int, x: Float, y: Float, z: Float, rot: Float, sx: Float, sy: Float, sz: Float, skew: Float = 0f) { val c = cos(rot); val s = sin(rot); var i = 0; while (i + 3 * stride <= d.size) { for (k in 0..2) { val v = d[i + k * stride + 1] * sy; val u = d[i + k * stride] * sx + skew * v; p[k * 3] = x + u * c - v * s; p[k * 3 + 1] = y + u * s + v * c; p[k * 3 + 2] = z + d[i + k * stride + 2] * sz }; tri(kind, p); i += 3 * stride } }
        val m = CityMesher(); val (t0, u0) = w.tileCoords(X0, Y0); val (t1, u1) = w.tileCoords(X1, Y1); val nx = (X1 - X0).toInt(); val ny = (Y1 - Y0).toInt()
        val houses = PrintWriter(File(out, "houses.txt")); val pts = PrintWriter(File(out, "points.txt"))
        for (ty in u0..u1) for (tx in t0..t1) { val t = w.tile(tx, ty) ?: continue; val q = m.build(t); var o = 0f; if (q.generic.isNotEmpty()) { o = 0f }
            soup(1, q.facade, FSTRIDE, t.ox, t.oy); soup(2, q.generic, STRIDE, t.ox, t.oy); soup(3, q.detail, STRIDE, t.ox, t.oy); soup(4, q.vegetation, STRIDE, t.ox, t.oy); m.waterfront(t)?.let { soup(5, it.vertices, STRIDE, t.ox, t.oy); for (i in it.spots.indices step 2) pts.println("5 ${it.spots[i] + t.ox} ${it.spots[i + 1] + t.oy} -1") }
            for ((i, h) in t.buildings.withIndex()) { houses.print("${t.tx} ${t.ty} $i ${h.kind} ${h.height}"); for (r in h.ringSizes) houses.print(" r$r"); houses.print(" :"); for (k in h.xy.indices) houses.print(" %.2f".format(java.util.Locale.US, h.xy[k] + if (k % 2 == 0) t.ox else t.oy)); houses.println() }
            for (z in t.points) if (!Exclusions.inside(z.x + t.ox, z.y + t.oy) && t.solidAt(z.x, z.y) > 0.5f) pts.println("${z.type} ${z.x + t.ox} ${z.y + t.oy} ${z.dir}") }
        houses.close(); pts.close()
        fun mesh(n: String) = File(assets, "$n.mesh").takeIf { it.isFile }?.let { FleetBake.readMesh(it.inputStream()) }
        for ((li, line) in File(assets, "landmarks/landmarks.txt").readLines().withIndex()) { if (line.isBlank() || line.startsWith("#") || line.startsWith("z_") || line.startsWith("west_")) continue; val q = line.trim().split(Regex("\\s+")); val ed = e.adjust("lm:$li", q[1].toFloat(), q[2].toFloat(), Math.toRadians(q[3].toDouble()).toFloat()) ?: continue; if (ed[0] !in X0 - 200f..X1 + 200f || ed[1] !in Y0 - 200f..Y1 + 200f) continue
            val d = mesh("landmarks/${q[0]}") ?: continue; println("${q[0]} ${d.size / 36} triangles"); placed(6, d, 12, ed[0], ed[1], ed[6], ed[2], ed[3], ed[4], ed[5]) }
        for ((li, line) in File(assets, "bridges/bridges.txt").readLines().withIndex()) { if (line.isBlank() || line.startsWith("#")) continue; val q = line.trim().split(Regex("\\s+")); if (q.size < 7) continue; val lift = q.getOrNull(7)?.toFloatOrNull() ?: 0f
            val ed = e.adjust("hb:$li", q[1].toFloat(), q[2].toFloat(), Math.toRadians(q[3].toDouble()).toFloat(), q[4].toFloat(), q[5].toFloat(), q[6].toFloat()) ?: continue; if (ed[0] !in X0..X1 || ed[1] !in Y0..Y1) continue; val d = mesh("bridges/${q[0]}") ?: continue
            placed(7, d, 12, ed[0], ed[1], ed[6] + lift + 1.1f * (1f - ed[5]), ed[2], ed[3], ed[4], ed[5], q.getOrNull(8)?.toFloatOrNull() ?: 0f) }
        val lay = StopLayout.build(e.stopLines(File(assets, "landmarks/actv.txt").readLines()), w); PrintWriter(File(out, "stops.txt")).use { o -> for (st in lay.stops) o.println("${st.x} ${st.y} ${st.rot} ${st.len} ${st.name}") }
        for (st in lay.stops) if (st.x in X0..X1 && st.y in Y0..Y1) placed(8, mesh("landmarks/actv${st.len}")!!, 12, st.x, st.y, 0f, st.rot, 1f, 1f, 1f)
        soup(8, lay.extras.floats(), STRIDE, 0f, 0f)
        // where the passengers of the gondola ferries walk: nothing is put down there
        PrintWriter(File(out, "ferry.txt")).use { o -> for (st in FerryStops.stops) if (FerryStops.find(st, w)) { val q = st.way; if (q != null) o.println((0 until q.size / 2).joinToString(" ") { "%.2f %.2f".format(java.util.Locale.US, st.wx(q[it * 2], q[it * 2 + 1]), st.wy(q[it * 2], q[it * 2 + 1])) }) } }
        f.close(); println("$n triangles")
        DataOutputStream(File(out, "land.bin").outputStream().buffered(1 shl 20)).use { o -> for (j in 0 until ny * 4) for (i in 0 until nx * 4) o.writeByte(if (w.solid(X0 + (i + 0.5f) / 4f, Y0 + (j + 0.5f) / 4f) > 0.5f) 1 else 0) }
    }
}
