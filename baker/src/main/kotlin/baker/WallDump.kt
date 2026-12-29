// The houses themselves as the game meshes them, for tools/town/look_town.py (option "walls"): args: assets, output folder, x0 y0 x1 y1, and if wanted x y where one tree of each kind is set in a row (core/Trees).
package baker

import com.blazebaal.venice.core.*
import java.io.*
import java.nio.*

object WallDump {
    @JvmStatic fun main(a: Array<String>) {
        val w = TownDump.world(File(a[0])); val (t0, u0) = w.tileCoords(a[2].toFloat(), a[3].toFloat()); val (t1, u1) = w.tileCoords(a[4].toFloat(), a[5].toFloat()); val m = CityMesher()
        fun save(n: String, l: List<FloatArray>) { File(a[1], n).outputStream().channel.use { c -> for (d in l) { val q = ByteBuffer.allocate(d.size * 4).order(ByteOrder.LITTLE_ENDIAN); q.asFloatBuffer().put(d); c.write(q) } } }
        fun at(d: FloatArray, s: Int, t: TileData): FloatArray { val r = d.copyOf(); var i = 0; while (i < r.size) { r[i] += t.ox; r[i + 1] += t.oy; i += s }; return r }
        val f = ArrayList<FloatArray>(); val g = ArrayList<FloatArray>(); val l = ArrayList<FloatArray>()
        for (ty in u0..u1) for (tx in t0..t1) { val t = w.tile(tx, ty) ?: continue; val q = m.build(t); if (a.size > 6) println("tile $tx $ty: ${q.vegetation.size / STRIDE} vertices of trees"); f.add(at(q.facade, FSTRIDE, t)); g.add(at(q.generic, STRIDE, t)); g.add(at(q.detail, STRIDE, t)); g.add(at(q.vegetation, STRIDE, t)); m.waterfront(t)?.let { g.add(at(it.vertices, STRIDE, t)) }; l.add(at(CityLod.build(t), FSTRIDE, t)) }
        // the landmarks built in the city's own layers (the Rialto market)
        for (line in File(a[0], "landmarks/landmarks.txt").readLines()) { if (!line.startsWith("rialto_") && !line.startsWith("libreria_") && !(System.getProperty("molo") != null && (line.startsWith("piazza") || line.startsWith("ducale") || line.startsWith("fuel_lido")))) continue; val q = line.trim().split(Regex("\\s+")); val d = FleetBake.readMesh(File(a[0], "landmarks/${q[0]}.mesh").inputStream())!!; val r = Math.toRadians(q[3].toDouble()); val c = kotlin.math.cos(r).toFloat(); val n = kotlin.math.sin(r).toFloat(); var i = 0
            while (i < d.size) { val x = d[i]; val y = d[i + 1]; d[i] = q[1].toFloat() + x * c - y * n; d[i + 1] = q[2].toFloat() + x * n + y * c; val u = d[i + 3]; val v = d[i + 4]; d[i + 3] = u * c - v * n; d[i + 4] = u * n + v * c; i += STRIDE }; g.add(d) }
        if (a.size > 7) { val b = MeshBuilder(); for (k in 0 until 8) { val n = b.count; Trees(b).grow(a[6].toFloat() + k * 9f, a[7].toFloat(), 1.1f, k % 4, k * 7 + 1); println("tree ${k % 4}: ${(b.count - n) / 3} triangles") }; g.add(b.floats()) }
        File(a[1], "noise.bin").writeBytes(NoiseBake.bake(1024, 64)); save("fac.bin", f); save("gen.bin", g); save("faclod.bin", l); println("${f.sumOf { it.size } / 48} ${g.sumOf { it.size } / 36} ${l.sumOf { it.size } / 48} triangles")
    }
}
