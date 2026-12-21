// Dev tool: every boat's dashboard (core/Dashes) seen from the driver's eyes as a wireframe, to check the layout and the
// view past the wheel without a phone. Writes one SVG per boat (2340 x 1080, the helm camera: 70 deg vertical, pitched
// down 0.32 rad):   kotlinc on core + this file, then  java PreviewKt out-dir
import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*

private const val W = 2340; private const val H = 1080
fun main(args: Array<String>) {
    val dir = File(args.getOrElse(0) { "dash-preview" }).apply { mkdirs() }
    val pitch = args.getOrElse(1) { "0.32" }.toFloat()
    val ids = listOf("starter") + BoatModels.FOR_SALE.map { it.id } + "taxi"
    for (id in ids) {
        val h = when (id) { "starter" -> Helms.STARTER; "taxi" -> Helms.TAXI; else -> Helms.forBoat(id, 0f, -2.7f, 0.4f, 0.7f)!! }
        val d = Dashes.forHelm(id, h) ?: continue
        val e = d.eye
        val f = 1f / tan(Math.toRadians(35.0).toFloat()) * H / 2
        val fw = floatArrayOf(cos(pitch), 0f, -sin(pitch)); val rt = floatArrayOf(0f, -1f, 0f); val up = Dashes.cross(rt, fw)
        fun pr(p: FloatArray): FloatArray? {
            val q = floatArrayOf(p[0] - e[0], p[1] - e[1], p[2] - e[2])
            val z = q[0] * fw[0] + q[1] * fw[1] + q[2] * fw[2]; if (z < 0.05f) return null
            val x = q[0] * rt[0] + q[1] * rt[1] + q[2] * rt[2]; val y = q[0] * up[0] + q[1] * up[1] + q[2] * up[2]
            return floatArrayOf(W / 2 + x / z * f, H / 2 - y / z * f)
        }
        val sb = StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' width='$W' height='$H' viewBox='0 0 $W $H'><rect width='$W' height='$H' fill='#24303a'/>\n")
        fun poly(pts: List<FloatArray>, stroke: String, fill: String = "none", sw: Float = 2f, close: Boolean = true) {
            val ps = pts.mapNotNull { pr(it) }; if (ps.size < 2) return
            sb.append("<polyline points='${ps.joinToString(" ") { "%.1f,%.1f".format(it[0], it[1]) }}${if (close) " %.1f,%.1f".format(ps[0][0], ps[0][1]) else ""}' stroke='$stroke' fill='$fill' stroke-width='$sw'/>\n")
        }
        fun circle(s: Dashes.Surface, x: Float, y: Float, r: Float, stroke: String, fill: String) =
            poly((0 until 40).map { k -> val a = 2 * PI.toFloat() * k / 40; s.at(x + cos(a) * r, y + sin(a) * r) }, stroke, fill)
        fun rect(s: Dashes.Surface, x: Float, y: Float, w: Float, hh: Float, stroke: String, fill: String) =
            poly(listOf(s.at(x - w / 2, y - hh / 2), s.at(x + w / 2, y - hh / 2), s.at(x + w / 2, y + hh / 2), s.at(x - w / 2, y + hh / 2)), stroke, fill)
        // the horizon
        pr(floatArrayOf(e[0] + 100f, e[1] - 60f, e[2]))?.let { a -> pr(floatArrayOf(e[0] + 100f, e[1] + 60f, e[2]))?.let { b -> sb.append("<line x1='${a[0]}' y1='${a[1]}' x2='${b[0]}' y2='${b[1]}' stroke='#6a8aa0' stroke-width='2'/>\n") } }
        h.panel?.let { p -> poly(listOf(p.origin, Dashes.norm(p.right).let { r -> floatArrayOf(p.origin[0] + r[0] * p.w, p.origin[1] + r[1] * p.w, p.origin[2] + r[2] * p.w) },
            floatArrayOf(p.origin[0] + p.right[0] * p.w + p.down[0] * p.h, p.origin[1] + p.right[1] * p.w + p.down[1] * p.h, p.origin[2] + p.right[2] * p.w + p.down[2] * p.h),
            floatArrayOf(p.origin[0] + p.down[0] * p.h, p.origin[1] + p.down[1] * p.h, p.origin[2] + p.down[2] * p.h)), "#555", "none", 1f) }
        val fc = d.face
        rect(fc, 0f, 0f, fc.w, fc.h, "#ddd", "#3a3a3e")
        d.sub?.let { s -> rect(s, 0f, 0f, s.w, s.h, "#aaa", "#333"); for (sw in d.switches) rect(s, sw.x, sw.y, 0.018f, 0.032f, "#fff", "#111") }
        for (s in d.screens) rect(fc, s.x, s.y, s.w, s.h, "#5cf", "#0b1622")
        for (g in d.gauges) { circle(fc, g.x, g.y, g.r + Dashes.LIP, "#ccc", "#888"); circle(fc, g.x, g.y, g.r, "#222", if (d.look.face == Dashes.Face.WHITE || d.look.face == Dashes.Face.CREAM) "#eee" else "#111")
            val c = pr(fc.at(g.x, g.y)); if (c != null) sb.append("<text x='${c[0]}' y='${c[1]}' fill='#f80' font-size='22' text-anchor='middle'>${g.g}</text>\n") }
        for (l in d.lamps) circle(fc, l.x, l.y, l.d / 2, "#fa0", "#530")
        // the wheel: rim (two circles), the spokes at 3 6 9, the hub
        val wh = when (id) { "starter" -> Dashes.STARTER_WHEEL; "taxi" -> Dashes.TAXI_WHEEL; else -> h.wheel }
        if (wh != null) {
            val (ux, uz) = if (id == "starter") floatArrayOf(0.935f, 0.354f).let { it[0] to it[1] } else if (id == "taxi") 0.848f to 0.53f else h.up[0] to h.up[1]
            val u = floatArrayOf(ux, 0f, uz); val ax = floatArrayOf(-uz, 0f, ux).let { if (it[0] > 0) floatArrayOf(-it[0], 0f, -it[2]) else it }
            val sd = Dashes.cross(ax, u)
            fun rim(r: Float, a: Float) = floatArrayOf(wh[0] + (u[0] * cos(a) + sd[0] * sin(a)) * r, wh[1] + (u[1] * cos(a) + sd[1] * sin(a)) * r, wh[2] + (u[2] * cos(a) + sd[2] * sin(a)) * r)
            for (rr in floatArrayOf(wh[3] - 0.017f, wh[3] + 0.017f)) poly((0 until 64).map { rim(rr, 2 * PI.toFloat() * it / 64) }, "#e33", "none", 3f)
            for (a in floatArrayOf(PI.toFloat() / 2, PI.toFloat(), -PI.toFloat() / 2)) poly(listOf(rim(0.04f, a), rim(wh[3], a)), "#e33", "none", 6f, false)
            poly((0 until 24).map { rim(0.04f, 2 * PI.toFloat() * it / 24) }, "#e33", "#622")
            // what the wheel hides
            for (g in d.gauges) { val v = Dashes.behindWheel(e, fc.at(g.x, g.y), wh, floatArrayOf(ux, uz), floatArrayOf(ax[0], ax[2]))
                if (v > 0) { val c = pr(fc.at(g.x, g.y)); if (c != null) sb.append("<text x='${c[0]}' y='${c[1] + 26}' fill='#f33' font-size='22' text-anchor='middle'>${if (v == 1) "RIM" else "SPOKE"}</text>\n") } }
        }
        // the key
        pr(h.start.p1)?.let { k -> sb.append("<circle cx='${k[0]}' cy='${k[1]}' r='9' fill='#ff0'/>\n") }
        sb.append("<text x='30' y='50' fill='#fff' font-size='34'>$id  eye ${e.joinToString(" ") { "%.2f".format(it) }}  ${Dashes.problems(d).joinToString("; ")}</text></svg>")
        File(dir, "$id.svg").writeText(sb.toString())
    }
}
