package baker
import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*

/** clothes stay whole (core/Cloth): seams closed whatever the build and the pose, weights that make one, hems that are hems */
fun clothTests(assets: File, test: (String, () -> String) -> Unit) {
    fun skins(f: File): Pair<BodyRig, ArrayList<BodyRig.Companion.Skin>> { val l = ArrayList<BodyRig.Companion.Skin>(); val r = f.inputStream().use { BodyRig.read(it, l) }; return r to l }
    /** the vertex shader's place of [v] in the pose [m] */
    fun at(s: BodyRig.Companion.Skin, v: Int, m: FloatArray, build: Float, inflate: Float, o: FloatArray) { val p = FloatArray(3); Cloth.push(s.verts, v, build, inflate, p); for (k in 0..2) p[k] += s.verts.getFloat(v * 32 + k * 4); o.fill(0f)
        for (k in 0..3) { val w = (s.verts.get(v * 32 + 28 + k).toInt() and 255) / 255f; if (w <= 0f) continue; val j = (s.verts.get(v * 32 + 24 + k).toInt() and 255) * 12; for (r in 0..2) o[r] += w * (m[j + r * 4] * p[0] + m[j + r * 4 + 1] * p[1] + m[j + r * 4 + 2] * p[2] + m[j + r * 4 + 3]) } }
    test("clothes: no garment opens at a seam, on anybody, arrested, at the wheel or sitting") {
        var worst = 0f; var before = 0f; var parts = 0; val a = FloatArray(3); val b = FloatArray(3)
        val files = File(assets, "characters").listFiles()!!.filter { it.name.endsWith(".chr") } + File(assets, "characters/wardrobe").listFiles()!!.filter { it.name.endsWith(".chr") }
        for (f in files.sortedBy { it.name }) { val (rig, l) = skins(f); if (!rig.ok) continue; val poses = ArrayList<FloatArray>(); val body = BodyPose(rig)
            for (way in 0..2) { body.reset(); val act = Act(); if (way > 0) { act.body = Act.Body.SIT; act.seat = 0.46f; act.z = 0.46f }; val gl = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0f); val gr = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0f); act.reach = 0.3f
                repeat(30) { if (way < 2) Custody.behind(act, gl, gr, true, body) else { act.left = Grip(floatArrayOf(0.42f, 0.17f, 1.05f), floatArrayOf(0f, 0f, 1f), floatArrayOf(-1f, 0f, 0f), 0.02f); act.right = Grip(floatArrayOf(0.42f, -0.17f, 1.05f), floatArrayOf(0f, 0f, 1f), floatArrayOf(-1f, 0f, 0f), 0.02f) }; body.update(act, 1f / 30f, 1f) }; poses.add(body.skin.copyOf()) }
            for (s in l) { if (s.kind !in listOf(7, 8, 9, 10, 11)) continue; parts++; val shoe = s.kind == 9; before = max(before, Cloth.gap(s.verts, s.nVerts, 0.028f, 0.007f))
                fun long(v: Int) = sqrt((12..14).sumOf { (s.verts.get(v * 32 + it) / 127.0).pow(2) })
                val had = BooleanArray(s.nVerts) { long(it) > 0.9 }
                Cloth.stitch(s.verts, s.nVerts, shoe, 0.002f) { v, o -> o[0] = 0f; o[1] = 0f; o[2] = s.verts.getFloat(v * 32 + 8) }
                val to = Cloth.weld(s.verts, s.nVerts); for (m in poses) for (build in listOf(-0.014f, 0.028f)) for (v in 0 until s.nVerts) if (to[v] != v) { at(s, v, m, build, if (shoe) 0f else 0.007f, a); at(s, to[v], m, build, if (shoe) 0f else 0.007f, b); val d = sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2)); if (d > worst) worst = d; if (d > 0.0005f) throw Exception("${f.name} ${s.tex}: ${d * 1000} mm open at vertex $v") }
                for (v in 0 until s.nVerts) { val n = long(v); if (had[v] && n < 0.9) throw Exception("${f.name} ${s.tex}: vertex $v has no normal ($n)") } } }
        "$parts garments, the widest seam ${"%.2f".format(worst * 1000)} mm (${"%.0f".format(before * 1000)} without the stitching)"
    }
    test("clothes: four weights always make 255, and a hem is where the cloth ends, not where its picture is cut") {
        val r = java.util.Random(7); val v = java.nio.ByteBuffer.allocate(32); val w = FloatArray(4)
        repeat(20000) { for (k in 0..3) w[k] = if (r.nextInt(4) == 0) 0f else r.nextFloat(); if (w.sum() > 0f) { Cloth.weights(v, 0, w); val s = (28..31).sumOf { v.get(it).toInt() and 255 }; if (s != 255) throw Exception("weights ${w.toList()} make $s") } }
        // a ring of cloth in one piece whose picture is cut along x = 1: two ends, upper and lower, and no third
        val n = 9; val b = java.nio.ByteBuffer.allocate(n * 2 * 32); val idx = ArrayList<Int>()
        for (i in 0 until n) for (h in 0..1) { val a = (i % (n - 1)) * 2 * PI / (n - 1); b.putFloat((i * 2 + h) * 32, cos(a).toFloat()); b.putFloat((i * 2 + h) * 32 + 4, sin(a).toFloat()); b.putFloat((i * 2 + h) * 32 + 8, h.toFloat()) }
        for (i in 0 until n - 1) idx.addAll(listOf(i * 2, i * 2 + 2, i * 2 + 1, i * 2 + 1, i * 2 + 2, i * 2 + 3))
        val e = Cloth.ends(idx.toIntArray(), Cloth.weld(b, n * 2)); if (e.size != (n - 1) * 4) throw Exception("${e.size / 2} edges, not ${(n - 1) * 2}")
        for (i in e.indices step 2) if (b.getFloat(e[i] * 32 + 8) != b.getFloat(e[i + 1] * 32 + 8)) throw Exception("the picture's cut counts as a hem")
        "ok"
    }
}
