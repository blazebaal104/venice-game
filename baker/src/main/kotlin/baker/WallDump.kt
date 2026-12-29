// The houses themselves as the game meshes them, for tools/town/look_town.py (option "walls"): args: assets, output folder, x0 y0 x1 y1.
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
        for (ty in u0..u1) for (tx in t0..t1) { val t = w.tile(tx, ty) ?: continue; val q = m.build(t); f.add(at(q.facade, FSTRIDE, t)); g.add(at(q.generic, STRIDE, t)); g.add(at(q.detail, STRIDE, t)); m.waterfront(t)?.let { g.add(at(it.vertices, STRIDE, t)) }; l.add(at(CityLod.build(t), FSTRIDE, t)) }
        File(a[1], "noise.bin").writeBytes(NoiseBake.bake(1024, 64)); save("fac.bin", f); save("gen.bin", g); save("faclod.bin", l); println("${f.sumOf { it.size } / 48} ${g.sumOf { it.size } / 36} ${l.sumOf { it.size } / 48} triangles")
    }
}
