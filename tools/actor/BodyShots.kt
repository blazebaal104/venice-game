// What the animation checker (baker/BodyCheck) found, seen: only the flagged frames, drawn without a phone.
//   BodyShots ASSETS OUTDIR sheet MOVEMENT [HOW MANY] [KIND]      a sheet: one row per problem, front, side, three quarters, close from behind
//   BodyShots ASSETS OUTDIR film MOVEMENT BODY FROM TO [YAW,PITCH,DIST]     pictures of every second frame, two views, for ffmpeg
package tools

import baker.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import java.awt.image.BufferedImage
import java.io.*
import java.util.IdentityHashMap
import kotlin.math.*

object BodyShots {
    private val HEADS = setOf(1, 3, 4, 5, 6, 12, 13)
    private lateinit var scenes: BodyScenes; private val skins = HashMap<String, ArrayList<BodyRig.Companion.Skin>>(); private lateinit var assets: String
    private fun person(b: BodyPose): BoardDump.Person { val n = scenes.chr[b]!!; return BoardDump.Person(skins.getOrPut(n) { ArrayList<BodyRig.Companion.Skin>().also { l -> FileInputStream(File(assets, "characters/$n.chr")).use { BodyRig.read(it, l) } } }, b) }
    private fun draw(r: Raster, b: BodyPose, around: Boolean, headless: Boolean = false) { val p = FloatArray(9); val nn = FloatArray(9)
        for (o in BodyCheck.cast()) if (o === b || BodyCheck.group && hypot(o.x - b.x, o.y - b.y) < 2.5f) { val h = o.tallness; for ((k, pv) in BoardDump.skin(person(o))) if (!(headless && o === b && k.kind in HEADS)) for (f in 0 until k.idx.size / 3) { for (e in 0..2) { val q = k.idx[f * 3 + e] * 6; p[e * 3] = o.x + (pv[q] - o.x) * h; p[e * 3 + 1] = o.y + (pv[q + 1] - o.y) * h; p[e * 3 + 2] = o.z + (pv[q + 2] - o.z) * h; for (i in 0..2) nn[e * 3 + i] = pv[q + 3 + i] }; r.tri(p, if (o === b) colour(k.kind) else (colour(k.kind) and 0xFEFEFE shr 1) + 0x303840, nn) } }
        if (around) for (s in BodyCheck.solidsOf(b)) { val inv = s.into; val m = if (inv == null) null else back(inv); for (t in 0 until s.tri.size / 9) { for (e in 0..2) { val x = s.tri[t * 9 + e * 3]; val y = s.tri[t * 9 + e * 3 + 1]; val z = s.tri[t * 9 + e * 3 + 2]; if (m == null) { p[e * 3] = x; p[e * 3 + 1] = y; p[e * 3 + 2] = z } else for (i in 0..2) p[e * 3 + i] = m[i] * x + m[3 + i] * y + m[6 + i] * z + m[9 + i] }; r.tri(p, 0xB8B0A0, null) } }
        // the ground they stand on
        val g = b.z; for (i in -3..2) for (j in -3..2) { if (around && BodyCheck.solidsOf(b).isNotEmpty()) break; val x = floor(b.x) + i; val y = floor(b.y) + j; val c = if ((x.toInt() + y.toInt()) and 1 == 0) 0x8C9698 else 0x7E888C; for (t in 0..1) { val q = if (t == 0) floatArrayOf(x, y, x + 1, y, x + 1, y + 1) else floatArrayOf(x, y, x + 1, y + 1, x, y + 1); for (e in 0..2) { p[e * 3] = q[e * 2]; p[e * 3 + 1] = q[e * 2 + 1]; p[e * 3 + 2] = g - 0.002f }; r.tri(p, c, null) } } }
    /** a way into a solid's own frame, the other way round (rigid) */
    private fun back(f: (FloatArray) -> Unit): FloatArray { val o = floatArrayOf(0f, 0f, 0f); f(o); val r = FloatArray(12); for (a in 0..2) { val e = FloatArray(3); e[a] = 1f; f(e); for (i in 0..2) r[i * 3 + a] = e[i] - o[i] }; for (a in 0..2) r[9 + a] = -(r[a] * o[0] + r[3 + a] * o[1] + r[6 + a] * o[2]); return r }
    private fun view(b: BodyPose, yaw: Float, pitch: Float, dist: Float, z: Float, fov: Float = 0.62f): Raster { val a = b.yaw + yaw; val at = floatArrayOf(b.x, b.y, b.z + z); return Raster(floatArrayOf(at[0] + dist * cos(a) * cos(pitch), at[1] + dist * sin(a) * cos(pitch), at[2] + dist * sin(pitch)), at, fov) }
    private fun eyes(b: BodyPose): Raster { val e = b.eye; val h = b.tallness; val c = cos(b.yaw); val s = sin(b.yaw); val p = floatArrayOf(b.x + h * (-e[1] * c - e[0] * s), b.y + h * (-e[1] * s + e[0] * c), b.z + h * e[2]); val f = b.face; return Raster(p, floatArrayOf(p[0] + (-f[1] * c - f[0] * s), p[1] + (-f[1] * s + f[0] * c), p[2] + f[2] - 0.45f), 1.2f) }
    @JvmStatic fun main(a: Array<String>) { assets = a[0]; val out = File(a[1]).also { it.mkdirs() }; scenes = BodyScenes(File(a[0]), a[3]); BodyCheck.on()
        if (a[2] == "film") { val v = a.getOrElse(7) { "0.7,0.15,3.2" }.split(",").map { it.toFloat() }; var n = 0; BodyCheck.also = { b, _, t, f -> if (BodyCheck.nameOf(b).startsWith(a[4]) && t >= a[5].toFloat() && t <= a[6].toFloat() && f % 2 == 0) { val im = BufferedImage(W * 2, H, 1); for ((i, y) in listOf(v[0], v[0] + 1.571f).withIndex()) { val r = view(b, y, v[1], v[2], 0.95f); draw(r, b, true); im.setRGB(i * W, 0, W, H, r.shot().px, 0, W) }; im.createGraphics().apply { color = java.awt.Color.BLACK; drawString("${BodyCheck.job}  %.2f s".format(t), 8, 16) }; javax.imageio.ImageIO.write(im, "jpg", File(out, "f%05d.jpg".format(n++))) } }; scenes.play(); println("$n pictures"); return }
        scenes.play(); val most = a.getOrElse(4) { "12" }.toInt(); val kind = a.getOrElse(5) { "" }; val seen = HashSet<String>()
        val l = BodyCheck.found.values.filter { it.bad && (kind.isEmpty() || kind in "${it.kind}|${it.part}|${it.body}") }.sortedByDescending { it.worst / it.serious }.filter { seen.add("${it.job}|${it.part.replace("left", "").replace("right", "")}") }.take(most); if (l.isEmpty()) { println("nothing"); return }
        val want = l.groupBy { it.job + "|" + it.body }; val rows = HashMap<BodyCheck.Found, BufferedImage>(); val again = LinkedHashMap(BodyCheck.found); BodyCheck.clear()
        BodyCheck.also = { b, _, _, f -> want[BodyCheck.job + "|" + BodyCheck.nameOf(b)]?.forEach { q -> if (q.frame == f && q !in rows) { val im = BufferedImage(W * 4, H, 1); val vs = listOf(view(b, 0.0f, 0.05f, 3.3f, 0.92f), view(b, if ("left" in q.part) 1.45f else -1.45f, 0.05f, 3.3f, 0.92f), view(b, if ("left" in q.part) 0.7f else -0.7f, 0.25f, 3.3f, 0.92f), eyes(b)); for ((i, r) in vs.withIndex()) { draw(r, b, true, i == 3); im.setRGB(i * W, 0, W, H, r.shot().px, 0, W) }; im.createGraphics().apply { color = java.awt.Color(120, 0, 0); drawString(q.toString().replace(Regex(" +"), " "), 8, 16) }; rows[q] = im } } }
        scenes = BodyScenes(File(a[0]), a[3]); scenes.play(); val done = l.filter { it in rows }; if (done.isEmpty()) { println("no frames"); return }; val im = BufferedImage(W * 4, H * done.size, 1); for ((i, q) in done.withIndex()) im.createGraphics().drawImage(rows[q], 0, i * H, null)
        javax.imageio.ImageIO.write(im, "jpg", File(out, "sheet.jpg")); println("${done.size} rows; ${again.size} found") } }
