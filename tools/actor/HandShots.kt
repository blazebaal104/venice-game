// The hands of every body from close by, without a phone: HandShots ASSETS OUT.jpg BODY,... A row a body: at the wheel (left, right), on the throttle, on an outboard's tiller, at rest in
// the lap (left, right), hanging in the standing clip (left, right).
package tools

import com.blazebaal.venice.core.*
import java.awt.image.BufferedImage
import java.io.*
import kotlin.math.*

object HandShots { @JvmStatic fun main(a: Array<String>) {
    val lay = BoatLayout.read(File(a[0], "boats/layout.txt").readLines()); val cat = BoatCatalog(File(a[0], "boats/catalog.txt").readLines())
    for (m in listOf("people.bin", "walk.bin", "police_mocap.bin", "police/mocap.bin", "police/fight.bin")) File(a[0], "jobs/$m").takeIf { it.isFile }?.let { FileInputStream(it).use { s -> Mocap.load(s) } }
    fun folk(m: String, tiller: Boolean = false) = cat.variants.first { v -> v.model == m && !v.covered && v.hp > 0f && (!tiller || HelmRig(v, lay[m]!!).byHand) }.let { AboardFolk(it, lay[m]!!) }
    val rows = ArrayList<BufferedImage>()
    for (n in a[2].split(',')) { val im = BufferedImage(W * 8, H, 1); var col = 0
        fun shot(p: BoardDump.Person, s: Int, rod: Pair<FloatArray, FloatArray>?) { val h = FloatArray(3); p.body.joint(p.body.rig.hand[s], h); val sk = BoardDump.skin(p); val sd = if (s == 0) 1f else -1f; val r = Raster(floatArrayOf(h[0] + 0.42f, h[1] + sd * 0.26f, h[2] + 0.30f), floatArrayOf(h[0] + 0.05f, h[1], h[2] - 0.02f), 0.55f); val q = FloatArray(9); val nn = FloatArray(9)
            for ((k, pv) in sk) for (t in 0 until k.idx.size / 3) { for (c in 0..2) for (e in 0..2) { q[c * 3 + e] = pv[k.idx[t * 3 + c] * 6 + e]; nn[c * 3 + e] = pv[k.idx[t * 3 + c] * 6 + 3 + e] }; if (abs(q[0] - h[0]) < 0.4f && abs(q[1] - h[1]) < 0.4f && abs(q[2] - h[2]) < 0.4f) r.tri(q, 0xD9A07C, nn) }
            rod?.let { (c, d) -> for (k in 0 until 10) for (j in 0..1) { val u = k * PI.toFloat() / 5f; val u1 = u + PI.toFloat() / 5f; val up = if (abs(d[2]) > 0.8f) floatArrayOf(1f, 0f, 0f) else floatArrayOf(0f, 0f, 1f); val x = floatArrayOf(d[1] * up[2] - d[2] * up[1], d[2] * up[0] - d[0] * up[2], d[0] * up[1] - d[1] * up[0]).also { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); for (i in 0..2) v[i] /= l }; val y = floatArrayOf(x[1] * d[2] - x[2] * d[1], x[2] * d[0] - x[0] * d[2], x[0] * d[1] - x[1] * d[0])
                fun at(an: Float, e: Float) = FloatArray(3) { c[it] + d[it] * e + (x[it] * cos(an) + y[it] * sin(an)) * 0.013f }
                val p0 = at(u, -0.12f); val p1 = at(u1, -0.12f); val p2 = at(u1, 0.12f); val p3 = at(u, 0.12f); r.tri(if (j == 0) p0 + p1 + p2 else p0 + p2 + p3, 0x303030, null) } }
            im.setRGB(col++ * W, 0, W, H, r.shot().px, 0, W) }
        fun held(p: BoardDump.Person, act: Act, s: Int) = (if (s == 0) act.left else act.right)?.let { it.p.copyOf() to it.axis.copyOf() }
        fun drive(m: String, thr: Float, secs: Float, tiller: Boolean = false): Pair<BoardDump.Person, Act> { val p = BoardDump.person(a[0], n); val f = folk(m, tiller); val now = AboardFolk.Now().also { it.speed = 2f; it.throttle = thr }; var t = 0f; var x = Act(); while (t < secs) { x = f.driver(now, 1f / 30f, t); p.body.update(x, 1f / 30f, 1f); t += 1f / 30f }; return p to x }
        drive("carabinieri", 0f, 3f).let { (p, x) -> for (s in 0..1) shot(p, s, held(p, x, s)) }; drive("carabinieri", 0.8f, 1.4f).let { (p, x) -> shot(p, 1, held(p, x, 1)) }; drive("topa", 0f, 3f, true).let { (p, x) -> shot(p, 1, held(p, x, 1)) }
        for (clip in listOf("f_sit", "idle")) { val p = BoardDump.person(a[0], n); val x = Act(); x.body = if (clip == "idle") Act.Body.STAND else Act.Body.SIT; x.seat = 0.45f; x.z = if (clip == "idle") 0f else 0.45f; x.clip = Mocap.clip(clip); x.clipBack = 0.85f; x.clipHead = 0.3f; var t = 0f; while (t < 3f) { x.clipT = t; p.body.update(x, 1f / 30f, 1f); t += 1f / 30f }; for (s in 0..1) shot(p, s, null) }
        im.createGraphics().apply { color = java.awt.Color.BLACK; font = font.deriveFont(26f); drawString(n, 8, 28) }; rows.add(im) }
    val o = BufferedImage(W * 4, H / 2 * rows.size, 1); val g = o.createGraphics(); g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC); for ((i, r) in rows.withIndex()) g.drawImage(r, 0, i * H / 2, W * 4, H / 2, null); javax.imageio.ImageIO.write(o, "jpg", File(a[1])) }
}
