// The dashboard and the steering wheel of the boat you drive (core/Dashes lays them out, core/Instruments drives them),
// built like real ones and cheap to draw:
//   * one static mesh, made once per boat: the raked binnacle (gelcoat, carbon, varnished wood, leather...), each dial's
//     recessed face, its bevelled bezel (chrome, brushed steel, black, brass), the hub caps, the LED lamps in their rings,
//     the switch panel with its sockets and screws, a cup holder; contact shadow baked into the vertices;
//   * the dial faces painted ONCE into an atlas (ticks, numbers, units, red zones, the maker's name, LCD windows, the lamp
//     symbols, the glyphs of the LCD digits): nothing is re-painted while you drive;
//   * the needles (with a counterweight and a soft shadow), the LCD digits, the compass card and the switches' levers in
//     one small buffer rewritten each frame; the lamps lit through a uniform array;
//   * the glass over every dial and screen in one blended draw: a fresnel edge, the sky and a moving highlight reflected
//     from its curve, a few smudges (the "Semplice" tier skips the smudges and the needle shadows);
//   * the glass screens (multifunction, engines, chart, VHF, race display) painted into one small texture a few times a
//     second, only in the helm view;
//   * the wheel: a stitched leather (or varnished wood, rubber, carbon) rim with finger grips, brushed spokes at 3, 6 and
//     9 o'clock so the upper half shows the gauges, a hub with the maker's badge, the shaft's shroud; turned with the helm.
package com.blazebaal.venice.render

import android.graphics.*
import android.opengl.GLES30.*
import android.opengl.GLUtils
import com.blazebaal.venice.core.Dashes
import com.blazebaal.venice.core.Dashes.G
import com.blazebaal.venice.core.Dashes.L
import com.blazebaal.venice.core.Helms
import com.blazebaal.venice.core.Instruments
import com.blazebaal.venice.core.Mat4
import kotlin.math.*

class DashRender {
    private var prog: Program? = null; private var glassP: Program? = null
    private var stat: Mesh? = null; private var glass: Mesh? = null; private var wheelM: Mesh? = null
    private var dyn: DynMesh? = null; private var shade: DynMesh? = null
    private var atlas = 0; private var screenTex = 0
    private var built: Dashes.Dash? = null; private var builtHi = false
    private var wheelFor = ""
    val inst = Instruments()
    /** the boat's switches (they live here: the HUD and the taps on the dash both change them) */
    var anchorOn = false; var bilgeOn = false; var spotOn = false; var lanyard = true
    /** what the screens show (set by the renderer every frame) */
    var heading = 0f; var depth = 5f; var waterC = 15f; var tripKm = 0f; var hours = 0f; var clock = "12:00"; var litres = 0f; var trimPct = 30
    var engines = 1; var fuelName = ""

    fun lost() { prog = null; glassP = null; stat = null; glass = null; wheelM = null; dyn = null; shade = null; atlas = 0; screenTex = 0; built = null; wheelFor = ""; wheelDash = null; wheelHelm = null; bmp = null; mapTex = 0; mapX = Float.NaN; map?.again() }
    fun release() {
        stat?.release(); glass?.release(); wheelM?.release()
        if (atlas != 0) Tex.release(atlas); if (screenTex != 0) Tex.release(screenTex); if (mapTex != 0) Tex.release(mapTex)
        lost()
    }

    // ================================================================= geometry
    private class B {
        var d = FloatArray(1 shl 16); var n = 0
        fun v(p: FloatArray, nr: FloatArray, u: Float, w: Float, mat: Float, col: Int, a0: Float = 0f, a1: Float = 0f, ao: Float = 1f) {
            if (n + 15 > d.size) d = d.copyOf(d.size * 2)
            d[n++] = p[0]; d[n++] = p[1]; d[n++] = p[2]; d[n++] = nr[0]; d[n++] = nr[1]; d[n++] = nr[2]; d[n++] = u; d[n++] = w; d[n++] = mat
            d[n++] = ((col shr 16) and 255) / 255f; d[n++] = ((col shr 8) and 255) / 255f; d[n++] = (col and 255) / 255f
            d[n++] = a0; d[n++] = a1; d[n++] = ao
        }
        fun out() = d.copyOf(n)
    }
    private fun sub(a: FloatArray, b: FloatArray) = floatArrayOf(a[0] - b[0], a[1] - b[1], a[2] - b[2])
    private fun nrm(a: FloatArray) = Dashes.norm(a)
    private fun cr(a: FloatArray, b: FloatArray) = Dashes.cross(a, b)
    private fun lerp3(a: FloatArray, b: FloatArray, t: Float) = floatArrayOf(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t)
    private fun axpy(c: FloatArray, a: FloatArray, ka: Float, b: FloatArray, kb: Float, n: FloatArray? = null, kn: Float = 0f) =
        floatArrayOf(c[0] + a[0] * ka + b[0] * kb + (n?.get(0) ?: 0f) * kn, c[1] + a[1] * ka + b[1] * kb + (n?.get(1) ?: 0f) * kn, c[2] + a[2] * ka + b[2] * kb + (n?.get(2) ?: 0f) * kn)

    /** a quad a b c d (counter-clockwise seen from the side its normal points to); uv from (u0,v0) to (u1,v1) */
    private fun B.quad(a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray, mat: Float, col: Int, u0: Float = 0f, v0: Float = 0f, u1: Float = 1f, v1: Float = 1f,
                       a0: Float = 0f, a1: Float = 0f, ao: FloatArray = AO1) {
        val n = nrm(cr(sub(b, a), sub(d, a)))
        v(a, n, u0, v1, mat, col, a0, a1, ao[0]); v(b, n, u1, v1, mat, col, a0, a1, ao[1]); v(c, n, u1, v0, mat, col, a0, a1, ao[2])
        v(a, n, u0, v1, mat, col, a0, a1, ao[0]); v(c, n, u1, v0, mat, col, a0, a1, ao[2]); v(d, n, u0, v0, mat, col, a0, a1, ao[3])
    }
    /** a box on a surface frame: centre [c], axes x [ax], y [ay], z [az] (unit), half sizes; top (z+) face's AO */
    private fun B.box(c: FloatArray, ax: FloatArray, ay: FloatArray, az: FloatArray, hx: Float, hy: Float, hz: Float, mat: Float, col: Int, skipBack: Boolean = false) {
        fun p(sx: Float, sy: Float, sz: Float) = floatArrayOf(c[0] + ax[0] * hx * sx + ay[0] * hy * sy + az[0] * hz * sz, c[1] + ax[1] * hx * sx + ay[1] * hy * sy + az[1] * hz * sz, c[2] + ax[2] * hx * sx + ay[2] * hy * sy + az[2] * hz * sz)
        quad(p(-1f, -1f, 1f), p(1f, -1f, 1f), p(1f, 1f, 1f), p(-1f, 1f, 1f), mat, col)                 // front (+z)
        if (!skipBack) quad(p(1f, -1f, -1f), p(-1f, -1f, -1f), p(-1f, 1f, -1f), p(1f, 1f, -1f), mat, col)
        quad(p(-1f, 1f, 1f), p(1f, 1f, 1f), p(1f, 1f, -1f), p(-1f, 1f, -1f), mat, col, ao = AO_SIDE)    // top (+y)
        quad(p(1f, -1f, 1f), p(-1f, -1f, 1f), p(-1f, -1f, -1f), p(1f, -1f, -1f), mat, col, ao = AO_SIDE)
        quad(p(1f, -1f, 1f), p(1f, -1f, -1f), p(1f, 1f, -1f), p(1f, 1f, 1f), mat, col, ao = AO_SIDE)
        quad(p(-1f, -1f, -1f), p(-1f, -1f, 1f), p(-1f, 1f, 1f), p(-1f, 1f, -1f), mat, col, ao = AO_SIDE)
    }
    /** a solid of revolution about [n] at [c] on a surface (axes [rx], [uy]): profile (radius, height) pairs, from the
     *  inside out; [aoIn]/[aoOut] contact shadow at the first and last ring */
    private fun B.lathe(c: FloatArray, rx: FloatArray, uy: FloatArray, n: FloatArray, prof: List<FloatArray>, segs: Int, mat: Float, col: Int, aoFirst: Float = 1f, aoLast: Float = 1f, a0: Float = 0f) {
        for (k in 0 until segs) {
            val t0 = 2 * PI.toFloat() * k / segs; val t1 = 2 * PI.toFloat() * (k + 1) / segs
            for (i in 0 until prof.size - 1) {
                val p0 = prof[i]; val p1 = prof[i + 1]
                fun pt(r: Float, h: Float, t: Float) = axpy(c, rx, sin(t) * r, uy, cos(t) * r, n, h)
                val a = pt(p0[0], p0[1], t0); val b = pt(p0[0], p0[1], t1); val cc = pt(p1[0], p1[1], t1); val d = pt(p1[0], p1[1], t0)
                // the profile's own normal, smooth round the ring
                val dr = p1[0] - p0[0]; val dh = p1[1] - p0[1]; val l = max(1e-6f, hypot(dr, dh))
                fun nn(t: Float) = nrm(axpy(floatArrayOf(0f, 0f, 0f), rx, sin(t) * dh / l, uy, cos(t) * dh / l, n, -dr / l))
                val ao0 = if (i == 0) aoFirst else 1f; val ao1 = if (i + 1 == prof.size - 1) aoLast else 1f
                val n0 = nn(t0); val n1 = nn(t1)
                // facing out of the solid: flip when the profile runs the other way
                v(a, n0, t0, 0f, mat, col, a0, 0f, ao0); v(cc, n1, t1, 1f, mat, col, a0, 0f, ao1); v(b, n1, t1, 0f, mat, col, a0, 0f, ao0)
                v(a, n0, t0, 0f, mat, col, a0, 0f, ao0); v(d, n0, t0, 1f, mat, col, a0, 0f, ao1); v(cc, n1, t1, 1f, mat, col, a0, 0f, ao1)
            }
        }
    }
    /** a flat disc at [c] facing [n], radius [r], its uv a circle in the atlas (centre cu cv, radius cr) */
    private fun B.disc(c: FloatArray, rx: FloatArray, uy: FloatArray, n: FloatArray, r: Float, mat: Float, col: Int, cu: Float, cv: Float, crr: Float, segs: Int = 36, a0: Float = 0f, a1: Float = 0f, aoEdge: Float = 1f) {
        for (k in 0 until segs) {
            val t0 = 2 * PI.toFloat() * k / segs; val t1 = 2 * PI.toFloat() * (k + 1) / segs
            val p0 = axpy(c, rx, sin(t0) * r, uy, cos(t0) * r); val p1 = axpy(c, rx, sin(t1) * r, uy, cos(t1) * r)
            v(c, n, cu, cv, mat, col, a0, a1, 1f)
            v(p0, n, cu + sin(t0) * crr, cv - cos(t0) * crr, mat, col, a0, a1, aoEdge)
            v(p1, n, cu + sin(t1) * crr, cv - cos(t1) * crr, mat, col, a0, a1, aoEdge)
        }
    }
    /** a domed lens / glass: raised [dome] in the middle */
    private fun B.dome(c: FloatArray, rx: FloatArray, uy: FloatArray, n: FloatArray, r: Float, dome: Float, mat: Float, col: Int, cu: Float, cv: Float, crr: Float, a0: Float = 0f, rings: Int = 4, segs: Int = 32) {
        for (j in 0 until rings) for (k in 0 until segs) {
            val s0 = j.toFloat() / rings; val s1 = (j + 1f) / rings
            val t0 = 2 * PI.toFloat() * k / segs; val t1 = 2 * PI.toFloat() * (k + 1) / segs
            fun p(s: Float, t: Float) = axpy(c, rx, sin(t) * r * s, uy, cos(t) * r * s, n, dome * (1f - s * s))
            fun q(s: Float, t: Float): FloatArray { val g = 2f * dome * s / r; return nrm(axpy(n, rx, sin(t) * g, uy, cos(t) * g)) }
            fun vv(s: Float, t: Float) = v(p(s, t), q(s, t), cu + sin(t) * crr * s, cv - cos(t) * crr * s, mat, col, a0, 0f, 1f)
            vv(s0, t0); vv(s1, t0); vv(s1, t1); vv(s0, t0); vv(s1, t1); vv(s0, t1)
        }
    }
    private fun B.cyl(p0: FloatArray, p1: FloatArray, r: Float, mat: Float, col: Int, segs: Int = 16, ao0: Float = 1f) {
        val ax = nrm(sub(p1, p0)); val ref = if (abs(ax[2]) < 0.9f) floatArrayOf(0f, 0f, 1f) else floatArrayOf(1f, 0f, 0f)
        val a = nrm(cr(ax, ref)); val b = cr(ax, a)
        for (k in 0 until segs) {
            val t0 = 2 * PI.toFloat() * k / segs; val t1 = 2 * PI.toFloat() * (k + 1) / segs
            val n0 = axpy(floatArrayOf(0f, 0f, 0f), a, cos(t0), b, sin(t0)); val n1 = axpy(floatArrayOf(0f, 0f, 0f), a, cos(t1), b, sin(t1))
            val q0 = axpy(p0, n0, r, b, 0f); val q1 = axpy(p0, n1, r, b, 0f); val q2 = axpy(p1, n1, r, b, 0f); val q3 = axpy(p1, n0, r, b, 0f)
            v(q0, n0, t0, 0f, mat, col, 0f, 0f, ao0); v(q1, n1, t1, 0f, mat, col, 0f, 0f, ao0); v(q2, n1, t1, 1f, mat, col)
            v(q0, n0, t0, 0f, mat, col, 0f, 0f, ao0); v(q2, n1, t1, 1f, mat, col); v(q3, n0, t0, 1f, mat, col)
            v(p1, ax, 0f, 0f, mat, col); v(q3, ax, 0f, 0f, mat, col); v(q2, ax, 0f, 0f, mat, col)
        }
    }

    // ---- the atlas: 4 x 4 cells of 256 px (1024; 512 on the low tier)
    private class Cell(val col: Int, val row: Int) { val u get() = (col + 0.5f) / 4f; val v get() = (row + 0.5f) / 4f; val r get() = 0.5f / 4f * 0.94f }
    private val cellOf = HashMap<Dashes.Gauge, Cell>()
    private var iconCell = Cell(2, 3); private var glyphCell = Cell(3, 3); private var badgeCell = Cell(1, 3); private var cardCell = Cell(0, 3)

    private fun build(d: Dashes.Dash, hi: Boolean) {
        built = d; builtHi = hi
        cells(d)
        paintAtlas(d, hi)
        val b = B(); val gl = B()
        val f = d.face; val lk = d.look
        val plateMat = plateMat(lk.plate); val plateCol = plateCol(lk.plate)
        // ---- the binnacle: its face plate, a box behind it down into the console, a brow over it
        val back = f.depth
        val bc = f.at(0f, 0f, -back / 2)
        b.box(bc, f.rx, f.uy, f.n, f.w / 2 + 0.008f, f.h / 2 + 0.008f, back / 2, plateMat, plateCol, skipBack = true)
        // the skirt under a binnacle, down to the console (hides any gap); a dash on the boat's own panel has none
        if (!d.flush) {
            val sk = f.at(0f, -f.h / 2 - 0.05f, -back * 0.55f)
            b.box(sk, f.rx, floatArrayOf(0f, 0f, 1f), nrm(floatArrayOf(f.n[0], f.n[1], 0f)), f.w / 2 + 0.006f, 0.055f, back * 0.5f, plateMat, darker(plateCol, 0.85f), skipBack = true)
        }
        if (lk.hood && !d.flush) {
            // a sun brow: a thin curved shell over the top edge, reaching out over the dials (shade = baked AO on the face)
            val segs = 10
            for (k in 0 until segs) {
                val x0 = -f.w / 2 - 0.012f + (f.w + 0.024f) * k / segs; val x1 = -f.w / 2 - 0.012f + (f.w + 0.024f) * (k + 1) / segs
                fun reach(x: Float) = 0.055f * (1f - (2f * x / f.w).pow(4).coerceAtMost(1f) * 0.6f)
                fun top(x: Float, o: Float) = f.at(x, f.h / 2 + 0.010f + o * 0.18f, o)
                val a0 = top(x0, -0.01f); val a1 = top(x1, -0.01f); val c0 = top(x0, reach(x0)); val c1 = top(x1, reach(x1))
                val dn = 0.008f
                b.quad(a0, c0, c1, a1, plateMat, darker(plateCol, 0.9f))
                b.quad(floatArrayOf(c0[0] - f.uy[0] * dn, c0[1] - f.uy[1] * dn, c0[2] - f.uy[2] * dn), floatArrayOf(a0[0] - f.uy[0] * dn, a0[1] - f.uy[1] * dn, a0[2] - f.uy[2] * dn),
                    floatArrayOf(a1[0] - f.uy[0] * dn, a1[1] - f.uy[1] * dn, a1[2] - f.uy[2] * dn), floatArrayOf(c1[0] - f.uy[0] * dn, c1[1] - f.uy[1] * dn, c1[2] - f.uy[2] * dn), M_PLASTIC, 0x101012)
                b.quad(c0, floatArrayOf(c0[0] - f.uy[0] * dn, c0[1] - f.uy[1] * dn, c0[2] - f.uy[2] * dn), floatArrayOf(c1[0] - f.uy[0] * dn, c1[1] - f.uy[1] * dn, c1[2] - f.uy[2] * dn), c1, M_PLASTIC, 0x18181a)
            }
        }
        // a thin trim line round the face (chrome on the classics, black elsewhere)
        val trimMat = if (lk.bezel == Dashes.Bezel.CHROME || lk.bezel == Dashes.Bezel.BRASS) M_CHROME else M_PLASTIC
        val trimCol = if (lk.bezel == Dashes.Bezel.BRASS) 0xC8A050 else if (trimMat == M_CHROME) 0xE0E2E6 else 0x141416
        for ((x0, y0, x1, y1) in listOf(floatArrayOf(-1f, 1f, 1f, 1f), floatArrayOf(-1f, -1f, 1f, -1f))) {
            val y = y0 * (f.h / 2 + 0.004f)
            b.box(f.at(0f, y, 0.002f), f.rx, f.uy, f.n, f.w / 2 + 0.008f, 0.003f, 0.003f, trimMat, trimCol)
        }
        // screws at the face's corners
        for (sx in floatArrayOf(-1f, 1f)) for (sy in floatArrayOf(-1f, 1f)) {
            val p = f.at(sx * (f.w / 2 - 0.009f), sy * (f.h / 2 - 0.008f))
            b.dome(p, f.rx, f.uy, f.n, 0.0035f, 0.0015f, M_CHROME, 0xC8CACE, 0f, 0f, 0f, rings = 2, segs = 10)
        }

        // ---- the dials
        val bezMat = when (lk.bezel) { Dashes.Bezel.CHROME -> M_CHROME; Dashes.Bezel.STEEL -> M_BRUSHED; Dashes.Bezel.BRASS -> M_CHROME; Dashes.Bezel.BLACK -> M_PLASTIC }
        val bezCol = when (lk.bezel) { Dashes.Bezel.CHROME -> 0xE6E8EC; Dashes.Bezel.STEEL -> 0xB8BCC2; Dashes.Bezel.BRASS -> 0xD0A65A; Dashes.Bezel.BLACK -> 0x161618 }
        val emis = when (lk.face) { Dashes.Face.WHITE, Dashes.Face.CREAM, Dashes.Face.SILVER -> 0.42f; else -> 1f }
        for (g in d.gauges) {
            val c = f.at(g.x, g.y); val r = g.r; val cell = cellOf[g]!!
            val lip = Dashes.LIP
            // the whole dial stands in front of the plate (it sat 4 mm inside it: the plate hid the faces and the needles)
            b.lathe(c, f.rx, f.uy, f.n, listOf(floatArrayOf(r, FACE), floatArrayOf(r, FACE + 0.006f)), 40, M_PLASTIC, 0x0A0A0B, 0.4f, 0.8f)
            b.disc(f.at(g.x, g.y, FACE), f.rx, f.uy, f.n, r, M_FACE, 0xFFFFFF, cell.u, cell.v, cell.r, 40, 0f, emis, 0.55f)
            // the bezel: a rounded lip standing 7 mm proud, sitting on the plate (contact shadow on the plate side)
            val prof = listOf(floatArrayOf(r - 0.0005f, FACE + 0.006f), floatArrayOf(r + 0.0005f, FACE + 0.0095f), floatArrayOf(r + lip * 0.3f, FACE + 0.0112f),
                floatArrayOf(r + lip * 0.7f, FACE + 0.0105f), floatArrayOf(r + lip * 0.95f, 0.006f), floatArrayOf(r + lip, 0.0004f))
            b.lathe(c, f.rx, f.uy, f.n, prof, 40, bezMat, bezCol, 1f, 0.35f)
            // a soft ring of shadow on the plate round the bezel
            for (k in 0 until 32) {
                val t0 = 2 * PI.toFloat() * k / 32; val t1 = 2 * PI.toFloat() * (k + 1) / 32
                fun pp(rr: Float, t: Float) = axpy(c, f.rx, sin(t) * rr, f.uy, cos(t) * rr, f.n, 0.0004f)
                b.v(pp(r + lip, t0), f.n, 0f, 0f, plateMat, plateCol, 0f, 0f, 0.45f); b.v(pp(r + lip + 0.007f, t0), f.n, 0f, 0f, plateMat, plateCol, 0f, 0f, 1f); b.v(pp(r + lip + 0.007f, t1), f.n, 0f, 0f, plateMat, plateCol, 0f, 0f, 1f)
                b.v(pp(r + lip, t0), f.n, 0f, 0f, plateMat, plateCol, 0f, 0f, 0.45f); b.v(pp(r + lip + 0.007f, t1), f.n, 0f, 0f, plateMat, plateCol, 0f, 0f, 1f); b.v(pp(r + lip, t1), f.n, 0f, 0f, plateMat, plateCol, 0f, 0f, 0.45f)
            }
            // the glass, a shallow dome sitting in the bezel
            gl.dome(f.at(g.x, g.y, FACE + 0.0085f), f.rx, f.uy, f.n, r + 0.0008f, 0.0018f, M_GLASS, 0xFFFFFF, 0f, 0f, 0.5f, rings = 3, segs = 28)
        }
        // ---- the screens: a black frame, the picture, the glass
        val scrCells = d.screens.size
        for ((i, s) in d.screens.withIndex()) {
            val fr = 0.006f
            b.box(f.at(s.x, s.y, 0.003f), f.rx, f.uy, f.n, s.w / 2 + fr, s.h / 2 + fr, 0.004f, M_PLASTIC, 0x0C0C0E)
            val u0 = i.toFloat() / scrCells; val u1 = (i + 1f) / scrCells
            b.quad(f.at(s.x - s.w / 2, s.y - s.h / 2, 0.0078f), f.at(s.x + s.w / 2, s.y - s.h / 2, 0.0078f), f.at(s.x + s.w / 2, s.y + s.h / 2, 0.0078f), f.at(s.x - s.w / 2, s.y + s.h / 2, 0.0078f),
                M_SCREEN, 0xFFFFFF, u0, 0f, u1, 1f, a0 = if (s.kind == Dashes.Scr.MAP) 1f else 0f)
            if (s.kind == Dashes.Scr.MAP) { mapCell[0] = u0; mapCell[1] = 1f / (u1 - u0); mapWide = s.w / s.h }
            gl.quad(f.at(s.x - s.w / 2, s.y - s.h / 2, 0.0092f), f.at(s.x + s.w / 2, s.y - s.h / 2, 0.0092f), f.at(s.x + s.w / 2, s.y + s.h / 2, 0.0092f), f.at(s.x - s.w / 2, s.y + s.h / 2, 0.0092f),
                M_GLASS, 0xFFFFFF, 0f, 0f, 1f, 1f)
            // the screen's buttons along its bottom edge
            for (k in 0 until 4) { val bx = s.x - s.w * 0.3f + s.w * 0.2f * k; b.box(f.at(bx, s.y - s.h / 2 - fr * 0.5f, 0.0075f), f.rx, f.uy, f.n, 0.007f, 0.0018f, 0.0012f, M_PLASTIC, 0x2A2A2E) }
        }
        // ---- the lamps: a black ring, a domed lens with its symbol
        for (l in d.lamps) {
            val c = f.at(l.x, l.y, 0.0012f); val r = l.d / 2
            b.lathe(c, f.rx, f.uy, f.n, listOf(floatArrayOf(r, 0.0015f), floatArrayOf(r + 0.0012f, 0.0025f), floatArrayOf(r + 0.0022f, 0.0003f)), 18, M_PLASTIC, 0x121214, 1f, 0.5f)
            val ic = iconUv(l.l)
            b.dome(c, f.rx, f.uy, f.n, r, 0.0018f, M_LAMP, lampCol(l.l), ic[0], ic[1], ic[2], a0 = l.l.ordinal.toFloat(), rings = 2, segs = 16)
        }
        // ---- the switch panel: its plate, screws, the sockets
        d.sub?.let { s ->
            val sm = plateMat(lk.sub); val sc = plateCol(lk.sub)
            b.box(s.at(0f, 0f, 0.004f), s.rx, s.uy, s.n, s.w / 2, s.h / 2, 0.006f, sm, sc)
            for (sx in floatArrayOf(-1f, 1f)) for (sy in floatArrayOf(-1f, 1f)) b.dome(s.at(sx * (s.w / 2 - 0.007f), sy * (s.h / 2 - 0.007f), 0.010f), s.rx, s.uy, s.n, 0.003f, 0.0012f, M_CHROME, 0xC8CACE, 0f, 0f, 0f, rings = 2, segs = 10)
            if (named(d)) for ((i, sw) in d.switches.withIndex()) {
                val u0 = (768f + (i % 2) * 128f + 2f) / 1024f; val v0 = (512f + (i / 2) * 42f + 2f) / 1024f; val u1 = u0 + 124f / 1024f; val v1 = v0 + 38f / 1024f; val y = sw.y - 0.021f; val w = 0.021f; val h2 = 0.0064f
                b.v(s.at(sw.x - w, y - h2, 0.0104f), s.n, u0, v1, M_PRINT, 0x141416); b.v(s.at(sw.x + w, y - h2, 0.0104f), s.n, u1, v1, M_PRINT, 0x141416); b.v(s.at(sw.x + w, y + h2, 0.0104f), s.n, u1, v0, M_PRINT, 0x141416)
                b.v(s.at(sw.x - w, y - h2, 0.0104f), s.n, u0, v1, M_PRINT, 0x141416); b.v(s.at(sw.x + w, y + h2, 0.0104f), s.n, u1, v0, M_PRINT, 0x141416); b.v(s.at(sw.x - w, y + h2, 0.0104f), s.n, u0, v0, M_PRINT, 0x141416)
            }
            for (sw in d.switches) {
                // the switch's bezel (its lever / rocker is in the moving buffer) and its small status LED above
                val c = s.at(sw.x, sw.y, 0.010f)
                if (sw.type == Dashes.SwType.TOGGLE) b.lathe(c, s.rx, s.uy, s.n, listOf(floatArrayOf(0.0055f, 0.0005f), floatArrayOf(0.0065f, 0.004f), floatArrayOf(0.009f, 0.004f), floatArrayOf(0.0095f, 0.0f)), 12, M_CHROME, 0xD8DADE, 1f, 0.5f)
                else b.box(axpy(c, s.n, 0.002f, s.rx, 0f), s.rx, s.uy, s.n, 0.0095f, 0.0165f, 0.002f, M_PLASTIC, 0x111113)
                swLamp(sw.s)?.let { l -> b.dome(s.at(sw.x, sw.y + 0.024f, 0.010f), s.rx, s.uy, s.n, 0.0022f, 0.001f, M_LAMP, lampCol(l), iconCell.u, iconCell.v, 0.001f, a0 = l.ordinal.toFloat(), rings = 1, segs = 8) }
            }
        }
        d.socket?.let { p -> val s = d.sub!!; b.lathe(axpy(p, s.n, 0.010f, s.rx, 0f), s.rx, s.uy, s.n, listOf(floatArrayOf(0.0105f, -0.006f), floatArrayOf(0.0105f, 0.001f), floatArrayOf(0.0125f, 0.003f), floatArrayOf(0.014f, 0.0005f)), 18, M_CHROME, 0xC0C2C6, 0.3f, 0.6f)
            b.disc(axpy(p, s.n, 0.004f, s.rx, 0f), s.rx, s.uy, s.n, 0.0105f, M_PLASTIC, 0x050505, 0f, 0f, 0f, 18, aoEdge = 0.3f) }
        d.usb?.let { p -> val s = d.sub!!; b.box(axpy(p, s.n, 0.011f, s.rx, 0f), s.rx, s.uy, s.n, 0.011f, 0.007f, 0.002f, M_PLASTIC, 0x141416)
            b.box(axpy(p, s.n, 0.0125f, s.rx, 0f), s.rx, s.uy, s.n, 0.006f, 0.002f, 0.0005f, M_PLASTIC, 0x020202) }
        d.cup?.let { p -> val up = floatArrayOf(0f, 0f, 1f); val rx = floatArrayOf(0f, -1f, 0f); val uy = floatArrayOf(1f, 0f, 0f)
            b.lathe(p, rx, uy, up, listOf(floatArrayOf(0.036f, -0.07f), floatArrayOf(0.036f, 0.0f), floatArrayOf(0.040f, 0.004f), floatArrayOf(0.046f, 0.001f)), 24, M_CHROME, 0xD0D2D6, 0.25f, 0.6f)
            b.disc(floatArrayOf(p[0], p[1], p[2] - 0.07f), rx, uy, up, 0.036f, M_RUBBER, 0x101012, 0f, 0f, 0f, 24, aoEdge = 0.3f) }

        val sd = b.out(); val gd = gl.out()
        stat?.release(); glass?.release()
        stat = Mesh(sd, STRIDE, LAYOUT); glass = Mesh(gd, STRIDE, LAYOUT)
    }
    private fun darker(c: Int, k: Float) = Color.rgb((Color.red(c) * k).toInt(), (Color.green(c) * k).toInt(), (Color.blue(c) * k).toInt())
    private fun plateMat(p: Dashes.Plate) = when (p) { Dashes.Plate.CARBON -> M_CARBON; Dashes.Plate.WOOD, Dashes.Plate.TEAK -> M_WOOD; Dashes.Plate.LEATHER -> M_LEATHER; Dashes.Plate.GELCOAT -> M_GELCOAT; Dashes.Plate.RUBBER -> M_RUBBER; Dashes.Plate.MATTE -> M_PLASTIC }
    private fun plateCol(p: Dashes.Plate) = when (p) { Dashes.Plate.CARBON -> 0x1C1C1E; Dashes.Plate.WOOD -> 0x6A2E14; Dashes.Plate.TEAK -> 0x8A5A30; Dashes.Plate.LEATHER -> 0x2A2422; Dashes.Plate.GELCOAT -> 0xEEEEEA; Dashes.Plate.RUBBER -> 0x1E1E1F; Dashes.Plate.MATTE -> 0x1A1A1C }
    private fun swLamp(s: Dashes.Sw) = when (s) { Dashes.Sw.NAV -> L.NAV; Dashes.Sw.ANCHOR -> L.ANCHOR; Dashes.Sw.BILGE -> L.BILGE; Dashes.Sw.SPOT -> L.SPOT; Dashes.Sw.BEACON -> L.BEACON; Dashes.Sw.SIREN -> L.SIREN; else -> null }
    /** the lamp's colour when lit (the red ones may also go amber: core/Instruments.lampRed) */
    private fun lampCol(l: L) = when (l) { L.RUN, L.NAV, L.ANCHOR -> 0x30F070; L.SPOT -> 0x5AA8FF; L.BEACON -> 0x2A66FF; L.SIREN -> 0xFF2A1A; L.FARE -> 0xFFC020; L.OIL, L.TEMP, L.CHECK, L.KILL, L.SHALLOW -> 0xFF2A1A; else -> 0xFFA020 }

    // ---------------------------------------------------------------- the wheel
    private fun buildWheel(h: Helms.Helm, kind: Dashes.WheelKind) {
        val w = h.wheel ?: return
        val R = w[3]
        val b = B()
        // wheel-local: x along 'up' (12 o'clock), y to port (9 o'clock), z towards the driver; the centre at 0
        val X = floatArrayOf(1f, 0f, 0f); val Y = floatArrayOf(0f, 1f, 0f); val Zt = floatArrayOf(0f, 0f, 1f)
        val tube = if (kind == Dashes.WheelKind.RACE) 0.0175f else 0.0165f
        val rimMat = when (kind) { Dashes.WheelKind.CLASSIC_WOOD -> M_WOOD; Dashes.WheelKind.WORK -> M_RUBBER; Dashes.WheelKind.RACE -> M_LEATHER; else -> M_LEATHER }
        val rimCol = when (kind) { Dashes.WheelKind.CLASSIC_WOOD -> 0x7A3A18; Dashes.WheelKind.WORK -> 0x1A1A1B; Dashes.WheelKind.RACE -> 0x1C1C1E; Dashes.WheelKind.LUXURY -> 0x3A2E28; Dashes.WheelKind.SPORT -> 0x181819 }
        val dish = 0.022f       // the rim sits towards the driver, the hub forward
        val segs = 64; val ts = 12
        for (k in 0 until segs) for (j in 0 until ts) {
            val a0 = 2 * PI.toFloat() * k / segs; val a1 = 2 * PI.toFloat() * (k + 1) / segs
            val b0 = 2 * PI.toFloat() * j / ts; val b1 = 2 * PI.toFloat() * (j + 1) / ts
            fun grip(a: Float, bb: Float): Float {
                // finger grips on the inside of the rim (sport and race): a ridge every 15 deg where the fingers wrap
                if (kind != Dashes.WheelKind.SPORT && kind != Dashes.WheelKind.RACE) return 0f
                val inside = max(0f, -cos(bb))
                return 0.0022f * inside * (0.5f + 0.5f * cos(a * 24f))
            }
            fun p(a: Float, bb: Float): FloatArray { val rr = tube + grip(a, bb); val rad = R + cos(bb) * rr; return floatArrayOf(cos(a) * rad, sin(a) * rad, dish + sin(bb) * rr) }
            fun n(a: Float, bb: Float) = floatArrayOf(cos(a) * cos(bb), sin(a) * cos(bb), sin(bb))
            fun vv(a: Float, bb: Float, u: Float, vv: Float) = b.v(p(a, bb), n(a, bb), u, vv, rimMat, rimCol, 1f /* rim: stitches */, 0f, 1f)
            val u0 = k.toFloat() / segs * 24f; val u1 = (k + 1f) / segs * 24f; val v0 = j.toFloat() / ts; val v1 = (j + 1f) / ts
            vv(a0, b0, u0, v0); vv(a1, b0, u1, v0); vv(a1, b1, u1, v1); vv(a0, b0, u0, v0); vv(a1, b1, u1, v1); vv(a0, b1, u0, v1)
        }
        // the spokes at 3, 6 and 9 o'clock: flat brushed bars, a little wider at the hub, dished
        val spMat = when (kind) { Dashes.WheelKind.WORK -> M_PLASTIC; Dashes.WheelKind.RACE -> M_CARBON; Dashes.WheelKind.CLASSIC_WOOD -> M_CHROME; else -> M_BRUSHED }
        val spCol = when (kind) { Dashes.WheelKind.WORK -> 0x202022; Dashes.WheelKind.RACE -> 0x222224; Dashes.WheelKind.CLASSIC_WOOD -> 0xE2E4E8; else -> 0xC4C8CE }
        for (a in floatArrayOf(PI.toFloat() / 2, PI.toFloat(), -PI.toFloat() / 2)) {
            val dx = floatArrayOf(cos(a), sin(a), 0f); val side = floatArrayOf(-sin(a), cos(a), 0f)
            val r0 = 0.040f; val r1 = R - tube * 0.6f
            for (s in 0 until 4) {
                val t0 = s / 4f; val t1 = (s + 1) / 4f
                fun c(t: Float): FloatArray { val r = r0 + (r1 - r0) * t; return floatArrayOf(dx[0] * r, dx[1] * r, dish * t * t * 0.9f) }
                fun wdt(t: Float) = 0.016f - 0.006f * t
                val th = 0.0045f
                val p0 = c(t0); val p1 = c(t1)
                fun e(p: FloatArray, t: Float, sd: Float, z: Float) = floatArrayOf(p[0] + side[0] * wdt(t) * sd, p[1] + side[1] * wdt(t) * sd, p[2] + z)
                b.quad(e(p0, t0, -1f, th), e(p1, t1, -1f, th), e(p1, t1, 1f, th), e(p0, t0, 1f, th), spMat, spCol, 0f, 0f, 1f, 1f)
                b.quad(e(p0, t0, 1f, -th), e(p1, t1, 1f, -th), e(p1, t1, -1f, -th), e(p0, t0, -1f, -th), spMat, darker(spCol, 0.8f))
                b.quad(e(p0, t0, 1f, th), e(p1, t1, 1f, th), e(p1, t1, 1f, -th), e(p0, t0, 1f, -th), spMat, spCol)
                b.quad(e(p0, t0, -1f, -th), e(p1, t1, -1f, -th), e(p1, t1, -1f, th), e(p0, t0, -1f, th), spMat, spCol)
            }
        }
        // the hub: a short drum, its cap with the badge, a chrome ring
        val hubCol = if (kind == Dashes.WheelKind.WORK) 0x1A1A1C else 0x141416
        b.lathe(floatArrayOf(0f, 0f, 0f), Y, X, Zt, listOf(floatArrayOf(0.026f, -0.06f), floatArrayOf(0.034f, -0.03f), floatArrayOf(0.046f, -0.006f), floatArrayOf(0.046f, 0.010f)), 32, M_PLASTIC, hubCol, 0.4f, 1f)
        b.lathe(floatArrayOf(0f, 0f, 0f), Y, X, Zt, listOf(floatArrayOf(0.046f, 0.010f), floatArrayOf(0.044f, 0.0135f), floatArrayOf(0.040f, 0.0145f)), 32, M_CHROME, 0xE0E2E6)
        b.disc(floatArrayOf(0f, 0f, 0.0145f), Y, X, Zt, 0.040f, M_FACE, 0xFFFFFF, badgeCell.u, badgeCell.v, badgeCell.r, 32, 0f, 0f, 0.7f)
        // the shaft's shroud, into the dash
        b.cyl(floatArrayOf(0f, 0f, -0.16f), floatArrayOf(0f, 0f, -0.055f), 0.028f, M_PLASTIC, 0x111113, 16, 0.4f)
        wheelM?.release(); wheelM = Mesh(b.out(), STRIDE, LAYOUT)
    }

    // ================================================================= painting the atlas (once per boat)
    private var bmp: Bitmap? = null
    private val pf = Paint(Paint.ANTI_ALIAS_FLAG); private val ps = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }
    private val ptLight = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    private class FaceLook(val bg: Int, val bg2: Int, val ink: Int, val minor: Int, val red: Int, val ring: Int)
    private fun faceLook(f: Dashes.Face, accent: Int) = when (f) {
        Dashes.Face.WHITE -> FaceLook(0xFFF4F4F0.toInt(), 0xFFDCDCD8.toInt(), 0xFF141414.toInt(), 0xFF3A3A3A.toInt(), 0xFFD8281C.toInt(), 0)
        Dashes.Face.CREAM -> FaceLook(0xFFEDE3C6.toInt(), 0xFFD6C9A6.toInt(), 0xFF2A1E12.toInt(), 0xFF4A3C2A.toInt(), 0xFFB02418.toInt(), 0)
        Dashes.Face.SILVER -> FaceLook(0xFFD2D6DA.toInt(), 0xFFA8ADB2.toInt(), 0xFF101014.toInt(), 0xFF303034.toInt(), 0xFFD02418.toInt(), 0)
        Dashes.Face.BLACK -> FaceLook(0xFF121214.toInt(), 0xFF060607.toInt(), 0xFFF2F2F0.toInt(), 0xFFB8B8B8.toInt(), 0xFFFF3A28.toInt(), 0)
        Dashes.Face.BLUE -> FaceLook(0xFF101318.toInt(), 0xFF05070A.toInt(), 0xFFF0F4FA.toInt(), 0xFFAAB4C4.toInt(), 0xFFFF3A28.toInt(), (0xFF000000.toInt() or accent))
        Dashes.Face.CARBON -> FaceLook(0xFF1A1A1C.toInt(), 0xFF0A0A0B.toInt(), 0xFFF4F4F4.toInt(), 0xFFBBBBBB.toInt(), 0xFFFF3A28.toInt(), (0xFF000000.toInt() or accent))
    }

    private fun cells(d: Dashes.Dash) { cellOf.clear(); var ci = 0; for (g in d.gauges) { cellOf[g] = Cell(ci % 4, ci / 4); ci = min(ci + 1, 11) } }
    @Volatile private var made: Triple<Dashes.Dash, Boolean, Bitmap>? = null; @Volatile private var making: Dashes.Dash? = null
    /** the dials of a boat you are about to get, painted on a thread of their own (any thread; a second painter with its own brushes) */
    fun ahead(d: Dashes.Dash, hi: Boolean) {
        if (built === d && builtHi == hi || making === d || made?.let { it.first === d && it.second == hi } == true) return; making = d
        Thread({ try { val q = DashRender(); q.cells(d); made = Triple(d, hi, q.paint(d, hi)) } catch (e: Throwable) { android.util.Log.w("Venice", "dash ahead", e) } finally { making = null } }, "dash").start()
    }
    private fun paint(d: Dashes.Dash, hi: Boolean): Bitmap {
        val S = 1024
        val bm = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888); val c = Canvas(bm)
        c.drawColor(Color.BLACK)
        for (g in d.gauges) { val cell = cellOf[g]!!; c.save(); c.translate(cell.col * 256f, cell.row * 256f); dial(c, g, d); c.restore() }
        if (named(d)) { c.save(); c.translate(768f, 512f); swNames(c, d); c.restore() }
        c.save(); c.translate(0f, 768f); compassCard(c); c.restore()
        c.save(); c.translate(256f, 768f); badge(c, d.look.brand, d.look.accent); c.restore()
        c.save(); c.translate(512f, 768f); icons(c, if (d.id == "trasporti") "GRU" else "TAXI"); c.restore()
        c.save(); c.translate(768f, 768f); glyphs(c); c.restore()
        return if (hi) bm else Bitmap.createScaledBitmap(bm, 512, 512, true).also { bm.recycle() }
    }
    private fun paintAtlas(d: Dashes.Dash, hi: Boolean) {
        val out = made?.takeIf { it.first === d && it.second == hi }?.third ?: paint(d, hi); made = null
        if (atlas != 0) Tex.release(atlas)
        val ids = IntArray(1); glGenTextures(1, ids, 0); atlas = ids[0]
        glBindTexture(GL_TEXTURE_2D, atlas)
        bitmapTex(GL_TEXTURE_2D, 0, out, 0)
        glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        out.recycle()
    }

    /** a dial's sweep: where the needle points at the scale's start and end (rad from 12 o'clock, clockwise) */
    private fun sweep(g: G): FloatArray = when (g) {
        G.SPEED, G.RPM -> floatArrayOf(-2.27f, 2.27f)
        G.COMPASS -> floatArrayOf(0f, 0f)
        else -> floatArrayOf(-0.95f, 0.95f)
    }
    private fun dial(c: Canvas, g: Dashes.Gauge, d: Dashes.Dash) {
        val lk = faceLook(d.look.face, d.look.accent)
        val cx = 128f; val cy = 128f; val R = 120f
        // the face: a soft radial gradient (a real face is never one flat colour), a fine outer ring
        pf.shader = RadialGradient(cx - 30f, cy - 40f, R * 1.3f, lk.bg, lk.bg2, Shader.TileMode.CLAMP); c.drawCircle(cx, cy, R + 8f, pf); pf.shader = null
        if (d.look.face == Dashes.Face.CARBON) {
            // the carbon weave under the print
            ps.strokeWidth = 3f
            var k = 0
            for (x in -260..260 step 6) { ps.color = if (k++ % 2 == 0) 0x30FFFFFF else 0x18FFFFFF; c.drawLine(cx + x, cy - 130f, cx + x + 130f, cy + 130f, ps) }
            pf.shader = RadialGradient(cx, cy, R, 0x00000000, 0xAA000000.toInt(), Shader.TileMode.CLAMP); c.drawCircle(cx, cy, R + 8f, pf); pf.shader = null
        }
        if (lk.ring != 0) { ps.color = lk.ring; ps.strokeWidth = 5f; c.drawCircle(cx, cy, R - 3f, ps) }
        ps.color = lk.minor; ps.strokeWidth = 1.2f; c.drawCircle(cx, cy, R - 9f, ps)
        if (g.g == G.COMPASS) {
            // the bowl: dark, a lubber line at the top, the card turns over it (the moving buffer)
            pf.color = 0xFF0C0C0E.toInt(); c.drawCircle(cx, cy, R, pf)
            pf.color = 0xFFFF6A20.toInt(); c.drawRect(cx - 2.5f, cy - R + 2f, cx + 2.5f, cy - R + 30f, pf)
            return
        }
        val sw = sweep(g.g)
        fun at(f: Float, r: Float): FloatArray { val a = sw[0] + (sw[1] - sw[0]) * f; return floatArrayOf(cx + sin(a) * r, cy - cos(a) * r) }
        fun tick(f: Float, r0: Float, r1: Float, w: Float, col: Int) { val p0 = at(f, r0); val p1 = at(f, r1); ps.color = col; ps.strokeWidth = w; ps.strokeCap = Paint.Cap.BUTT; c.drawLine(p0[0], p0[1], p1[0], p1[1], ps) }
        fun arc(f0: Float, f1: Float, r: Float, w: Float, col: Int) {
            ps.color = col; ps.strokeWidth = w; ps.strokeCap = Paint.Cap.BUTT
            val a0 = Math.toDegrees((sw[0] + (sw[1] - sw[0]) * f0).toDouble()).toFloat() - 90f; val a1 = Math.toDegrees((sw[0] + (sw[1] - sw[0]) * f1).toDouble()).toFloat() - 90f
            c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), a0, a1 - a0, false, ps)
        }
        fun num(s: String, f: Float, r: Float, size: Float) { val p = at(f, r); pt.textSize = size; pt.color = lk.ink; c.drawText(s, p[0], p[1] + size * 0.36f, pt) }
        fun label(s: String, y: Float, size: Float, col: Int = lk.ink, light: Boolean = false) { val p = if (light) ptLight else pt; p.textSize = size; p.color = col; c.drawText(s, cx, y, p) }
        val big = g.g == G.SPEED || g.g == G.RPM
        when (g.g) {
            G.SPEED -> {
                val mx = d.speedMax; val step = if (mx > 160f) 20f else if (mx > 90f) 10f else 10f
                val numEvery = if (mx > 160f) 40f else 20f
                arc(0.86f, 1f, R - 14f, 7f, lk.red)
                var v = 0f
                while (v <= mx + 0.1f) { val f = v / mx; val major = (v % numEvery) < 0.1f; tick(f, R - 10f, R - (if (major) 30f else 20f), if (major) 4f else 2f, lk.ink); if (major) num("${v.roundToInt()}", f, R - 50f, 25f); v += step / 2 }
                label("km/h", cy + 52f, 20f); label("KNOTS ${(mx / 1.852f).roundToInt()}", cy - 40f, 11f, lk.minor, true)
            }
            G.RPM -> {
                val mx = d.rpmMax; val k = (mx / 1000f).roundToInt()
                arc(d.redline / mx, 1f, R - 14f, 9f, lk.red)
                for (i in 0..k * 4) { val f = i / (k * 4f); val major = i % 4 == 0; tick(f, R - 10f, R - (if (major) 30f else if (i % 2 == 0) 22f else 17f), if (major) 4f else 2f, if (f >= d.redline / mx - 0.001f) lk.red else lk.ink); if (major) num("${i / 4}", f, R - 50f, 28f) }
                label("RPM x1000", cy + 52f, 15f)
            }
            G.FUEL, G.TEMP, G.OIL, G.VOLT, G.TRIM, G.DEPTH, G.WATER, G.HOURS, G.CLOCK, G.TRIP -> {
                val (marks, title, redLo, redHi) = when (g.g) {
                    G.FUEL -> Quad(listOf("E", "", "½", "", "F"), "FUEL  L", 0f, 0.10f)
                    G.TEMP -> Quad(listOf("40", "", "80", "", "120"), "TEMP °C", 0.75f, 1f)
                    G.OIL -> Quad(listOf("0", "", "40", "", "80"), "OIL PSI", 0f, 0.12f)
                    G.VOLT -> Quad(listOf("8", "", "12", "", "16"), "VOLTS", 0f, 0.2f)
                    G.TRIM -> Quad(listOf("DN", "", "", "", "UP"), "TRIM", 0.94f, 1f)
                    else -> Quad(listOf("0", "", "", "", ""), g.g.name, -1f, -1f)
                }
                if (redLo >= 0f) arc(redLo, redHi, R - 16f, 9f, lk.red)
                if (g.g == G.FUEL) arc(0.10f, 0.25f, R - 16f, 9f, 0xFFFF9A1E.toInt())
                for (i in 0..8) { val f = i / 8f; val major = i % 2 == 0; tick(f, R - 8f, R - (if (major) 30f else 20f), if (major) 5f else 2.5f, lk.ink) }
                for ((i, m) in marks.withIndex()) if (m.isNotEmpty()) num(m, i / 4f, R - 52f, if (m.length > 2) 22f else 28f)
                label(title, cy + 46f, 21f)
            }
            G.COMPASS -> {}
        }
        // the LCD window inside the big dials, its little caption under it
        g.lcd?.let { l ->
            val wd = if (big) 92f else 70f; val ht = 26f; val y = cy + 74f
            pf.color = 0xFF0E1412.toInt(); c.drawRoundRect(RectF(cx - wd / 2, y - ht / 2, cx + wd / 2, y + ht / 2), 4f, 4f, pf)
            ps.color = 0xFF3A3E3C.toInt(); ps.strokeWidth = 1.5f; c.drawRoundRect(RectF(cx - wd / 2, y - ht / 2, cx + wd / 2, y + ht / 2), 4f, 4f, ps)
            val cap = when (l) { G.HOURS -> "HOURS"; G.TRIP -> "TRIP km"; G.CLOCK -> "CLOCK"; G.DEPTH -> "DEPTH m"; G.WATER -> "WATER °C"; else -> l.name }
            ptLight.textSize = 10f; ptLight.color = lk.minor; c.drawText(cap, cx, y + ht / 2 + 11f, ptLight)
        }
        // the maker's name, small, above the hub
        ptLight.textSize = if (big) 12f else 10f; ptLight.color = lk.minor
        c.drawText(d.look.brand, cx, cy - (if (big) 22f else 24f), ptLight)
        // the hub's shadow ring
        pf.color = 0x50000000; c.drawCircle(cx + 2f, cy + 3f, 13f, pf)
    }
    private data class Quad(val a: List<String>, val b: String, val c: Float, val d: Float)

    private fun compassCard(c: Canvas) {
        val cx = 128f; val cy = 128f
        pf.color = 0xFF101012.toInt(); c.drawCircle(cx, cy, 124f, pf)
        for (i in 0 until 72) {
            val a = i * 5f; val r0 = 118f; val r1 = if (i % 18 == 0) 92f else if (i % 2 == 0) 104f else 110f
            val ar = Math.toRadians(a.toDouble()).toFloat()
            ps.color = if (i == 0) 0xFFFF5A20.toInt() else 0xFFEDEDED.toInt(); ps.strokeWidth = if (i % 18 == 0) 4f else 2f
            c.drawLine(cx + sin(ar) * r0, cy - cos(ar) * r0, cx + sin(ar) * r1, cy - cos(ar) * r1, ps)
        }
        pt.textSize = 30f
        for ((k, s) in listOf("N", "E", "S", "W").withIndex()) {
            pt.color = if (k == 0) 0xFFFF5A20.toInt() else 0xFFF0F0F0.toInt()
            c.save(); c.rotate(k * 90f, cx, cy); c.drawText(s, cx, cy - 58f, pt); c.restore()
        }
    }
    private fun badge(c: Canvas, brand: String, accent: Int) {
        val cx = 128f; val cy = 128f
        pf.shader = RadialGradient(cx - 30f, cy - 40f, 170f, 0xFF2C2C30.toInt(), 0xFF0A0A0C.toInt(), Shader.TileMode.CLAMP); c.drawCircle(cx, cy, 124f, pf); pf.shader = null
        ps.color = 0xFF000000.toInt() or accent; ps.strokeWidth = 6f; c.drawCircle(cx, cy, 110f, ps)
        // a wave over the maker's name
        val p = Path(); p.moveTo(cx - 70f, cy - 18f)
        for (k in 0..28) { val x = cx - 70f + k * 5f; p.lineTo(x, cy - 18f - sin(k * 0.45f) * 14f) }
        ps.strokeWidth = 7f; ps.color = 0xFFE8E8E8.toInt(); ps.strokeCap = Paint.Cap.ROUND; c.drawPath(p, ps)
        pt.textSize = if (brand.length > 8) 24f else 32f; pt.color = 0xFFE8E8E8.toInt(); c.drawText(brand, cx, cy + 34f, pt)
    }
    /** the lamps' symbols, white on black, 4 x 4 in a 256 px cell (index = the lamp's ordinal) */
    private fun icons(c: Canvas, sign: String) {
        for (l in L.values()) {
            val i = l.ordinal; val ox = (i % 4) * 64f + 32f; val oy = (i / 4) * 64f + 32f
            c.save(); c.translate(ox, oy)
            ps.color = Color.WHITE; ps.strokeWidth = 4f; ps.strokeCap = Paint.Cap.ROUND; ps.strokeJoin = Paint.Join.ROUND; pf.color = Color.WHITE
            val p = Path()
            when (l) {
                L.OIL -> { p.moveTo(-18f, 4f); p.lineTo(6f, 4f); p.lineTo(16f, -6f); p.lineTo(20f, -4f); p.moveTo(-18f, 4f); p.lineTo(-18f, 12f); p.lineTo(8f, 12f); p.lineTo(8f, 4f); c.drawPath(p, ps); c.drawCircle(20f, 6f, 3f, pf); c.drawRect(-10f, -4f, -4f, 4f, pf) }
                L.TEMP -> { c.drawLine(0f, -18f, 0f, 8f, ps); c.drawCircle(0f, 12f, 6f, pf); for (k in 0..2) c.drawLine(2f, -14f + k * 7f, 10f, -14f + k * 7f, ps); ps.strokeWidth = 3f; p.moveTo(-18f, 20f); p.quadTo(-9f, 14f, 0f, 20f); p.quadTo(9f, 26f, 18f, 20f); c.drawPath(p, ps) }
                L.BATT -> { c.drawRect(-18f, -10f, 18f, 14f, ps); c.drawRect(-13f, -15f, -7f, -10f, pf); c.drawRect(7f, -15f, 13f, -10f, pf); c.drawLine(-14f, 2f, -6f, 2f, ps); c.drawLine(6f, 2f, 14f, 2f, ps); c.drawLine(10f, -2f, 10f, 6f, ps) }
                L.FUEL -> { c.drawRect(-14f, -16f, 6f, 18f, ps); c.drawRect(-10f, -12f, 2f, -4f, pf); p.moveTo(6f, -6f); p.lineTo(14f, -2f); p.lineTo(14f, 12f); p.lineTo(18f, 12f); p.lineTo(18f, -10f); c.drawPath(p, ps) }
                L.CHECK -> { p.moveTo(-18f, -4f); p.lineTo(-12f, -4f); p.lineTo(-12f, -10f); p.lineTo(4f, -10f); p.lineTo(8f, -4f); p.lineTo(16f, -4f); p.lineTo(16f, 12f); p.lineTo(-12f, 12f); p.lineTo(-12f, 6f); p.lineTo(-18f, 6f); p.close(); c.drawPath(p, ps); c.drawLine(-4f, -16f, 4f, -16f, ps); c.drawLine(0f, -16f, 0f, -10f, ps) }
                L.RUN -> { c.drawCircle(0f, 0f, 14f, ps); c.drawLine(0f, -14f, 0f, 14f, ps); c.drawLine(-12f, 7f, 12f, -7f, ps); c.drawLine(-12f, -7f, 12f, 7f, ps) }
                L.NAV -> { c.drawCircle(0f, -2f, 10f, ps); c.drawLine(-5f, 12f, 5f, 12f, ps); c.drawLine(-4f, 17f, 4f, 17f, ps); for (k in 0..4) { val a = -PI.toFloat() / 2 + (k - 2) * 0.6f; c.drawLine(cos(a) * 14f, -2f + sin(a) * 14f, cos(a) * 20f, -2f + sin(a) * 20f, ps) } }
                L.ANCHOR -> { c.drawCircle(0f, -14f, 4f, ps); c.drawLine(0f, -10f, 0f, 16f, ps); c.drawLine(-8f, -4f, 8f, -4f, ps); p.moveTo(-16f, 4f); p.quadTo(-12f, 16f, 0f, 16f); p.quadTo(12f, 16f, 16f, 4f); c.drawPath(p, ps) }
                L.SPOT -> { p.moveTo(-18f, -8f); p.lineTo(-6f, -8f); p.lineTo(-6f, 8f); p.lineTo(-18f, 8f); p.close(); c.drawPath(p, ps); for (k in -1..1) c.drawLine(0f, k * 8f, 18f, k * 12f, ps) }
                L.BILGE -> { p.moveTo(-18f, 10f); p.quadTo(-9f, 4f, 0f, 10f); p.quadTo(9f, 16f, 18f, 10f); c.drawPath(p, ps); c.drawLine(0f, 4f, 0f, -16f, ps); c.drawLine(-6f, -10f, 0f, -16f, ps); c.drawLine(6f, -10f, 0f, -16f, ps) }
                L.TRIM -> { c.drawLine(-14f, 16f, 14f, 16f, ps); c.drawLine(-6f, 10f, 10f, -14f, ps); c.drawLine(10f, -14f, 4f, -14f, ps); c.drawLine(10f, -14f, 12f, -8f, ps) }
                L.SHALLOW -> { p.moveTo(-18f, -6f); p.quadTo(-9f, -12f, 0f, -6f); p.quadTo(9f, 0f, 18f, -6f); c.drawPath(p, ps); c.drawLine(-18f, 14f, 18f, 14f, ps); c.drawLine(0f, 0f, 0f, 9f, ps); c.drawLine(-4f, 5f, 0f, 9f, ps); c.drawLine(4f, 5f, 0f, 9f, ps) }
                L.KILL -> { c.drawCircle(-8f, -10f, 5f, ps); p.moveTo(-8f, -5f); p.lineTo(-8f, 6f); p.lineTo(2f, 16f); c.drawPath(p, ps); ps.strokeWidth = 2.5f; p.reset(); p.moveTo(-8f, 0f); p.cubicTo(6f, 2f, 10f, -10f, 18f, -4f); c.drawPath(p, ps) }
                L.SIREN -> { p.moveTo(-16f, -5f); p.lineTo(-8f, -5f); p.lineTo(2f, -14f); p.lineTo(2f, 14f); p.lineTo(-8f, 5f); p.lineTo(-16f, 5f); p.close(); c.drawPath(p, pf); c.drawArc(RectF(-4f, -9f, 12f, 9f), -50f, 100f, false, ps); c.drawArc(RectF(-6f, -16f, 19f, 16f), -50f, 100f, false, ps) }
                L.BEACON -> { p.moveTo(-10f, 12f); p.lineTo(-10f, 2f); p.arcTo(RectF(-10f, -8f, 10f, 12f), 180f, 180f); p.lineTo(10f, 12f); p.close(); c.drawPath(p, pf); c.drawLine(0f, -12f, 0f, -18f, ps); c.drawLine(-12f, -8f, -17f, -13f, ps); c.drawLine(12f, -8f, 17f, -13f, ps) }
                L.FARE -> { pt.textSize = 20f; pt.color = Color.WHITE; c.drawText(sign, 0f, 7f, pt) }
            }
            c.restore()
        }
    }
    private fun iconUv(l: L): FloatArray { val i = l.ordinal; return floatArrayOf((2f + ((i % 4) * 64f + 32f) / 256f) / 4f, (3f + ((i / 4) * 64f + 32f) / 256f) / 4f, 26f / 1024f) }
    /** the LCD digits: 16 glyphs 16 px wide, 48 px tall, in the cell's top band */
    private val GL_CHARS = "0123456789.:- °L"
    private fun glyphs(c: Canvas) {
        val seg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 22f }
        for ((i, ch) in GL_CHARS.withIndex()) c.drawText(ch.toString(), i * 16f + 8f, 30f, seg)
    }

    // ================================================================= the screens (only in the helm view, a few times a second)
    private var scrBmp: Bitmap? = null; private var scrCanvas: Canvas? = null; private var scrT = 0f
    private val sf = Paint(Paint.ANTI_ALIAS_FLAG); private val ss = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }
    private fun paintScreens(d: Dashes.Dash, hi: Boolean) {
        if (d.screens.isEmpty()) return
        val W = 512; val H = 256
        if (scrBmp == null) { scrBmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); scrCanvas = Canvas(scrBmp!!) }
        val c = scrCanvas!!; c.drawColor(Color.BLACK)
        val n = d.screens.size; val cw = W.toFloat() / n
        val ins = inst
        for ((i, s) in d.screens.withIndex()) {
            c.save(); c.translate(i * cw, 0f); c.clipRect(0f, 0f, cw, H.toFloat())
            // the real aspect of the screen inside its slot
            val w = cw; val h = H.toFloat()
            when {
                ins.phase == Instruments.Phase.OFF || ins.phase == Instruments.Phase.DOWN && ins.phaseT > 0.3f -> {}
                ins.phase == Instruments.Phase.CHECK -> boot(c, w, h, d)
                else -> when (s.kind) {
                    Dashes.Scr.MFD -> mfd(c, w, h, d); Dashes.Scr.ENGINES -> enginesScr(c, w, h, d); Dashes.Scr.NAV -> navScr(c, w, h, d)
                    Dashes.Scr.DIGITAL -> digital(c, w, h, d); Dashes.Scr.RADIO -> radio(c, w, h); Dashes.Scr.RACE -> race(c, w, h, d); Dashes.Scr.MAP -> mapScr(c, w, h); Dashes.Scr.LOAD -> loadScr(c, w, h)
                }
            }
            c.restore()
        }
        if (screenTex == 0) {
            val ids = IntArray(1); glGenTextures(1, ids, 0); screenTex = ids[0]
            glBindTexture(GL_TEXTURE_2D, screenTex)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            bitmapTex(GL_TEXTURE_2D, 0, scrBmp, 0)
        } else { glBindTexture(GL_TEXTURE_2D, screenTex); GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, scrBmp) }
    }
    private fun txt(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int, align: Paint.Align = Paint.Align.CENTER) { st.textSize = size; st.color = col; st.textAlign = align; c.drawText(s, x, y, st) }
    private fun bar(c: Canvas, x: Float, y: Float, w: Float, h: Float, f: Float, col: Int) {
        sf.color = 0x30FFFFFF; c.drawRoundRect(RectF(x, y, x + w, y + h), h / 2, h / 2, sf)
        sf.color = col; c.drawRoundRect(RectF(x, y, x + w * f.coerceIn(0.02f, 1f), y + h), h / 2, h / 2, sf)
    }
    private fun fuelCol() = when { inst.lamp[L.FUEL.ordinal] > 0f && inst.lampRed[L.FUEL.ordinal] -> 0xFFFF3A28.toInt(); inst.input.fuel < inst.input.reserve -> 0xFFFFA020.toInt(); else -> 0xFF3CDC78.toInt() }
    private fun boot(c: Canvas, w: Float, h: Float, d: Dashes.Dash) {
        val k = (inst.phaseT / 1.2f).coerceIn(0f, 1f)
        c.drawColor(0xFF06090D.toInt())
        txt(c, d.look.brand, w / 2, h * 0.5f, h * 0.16f, Color.argb((255 * k).toInt(), 230, 236, 245))
        bar(c, w * 0.25f, h * 0.66f, w * 0.5f, h * 0.035f, k, 0xFF000000.toInt() or d.look.accent)
    }
    private fun mfd(c: Canvas, w: Float, h: Float, d: Dashes.Dash) {
        val i = inst.input; val acc = 0xFF000000.toInt() or d.look.accent
        sf.shader = LinearGradient(0f, 0f, 0f, h, 0xFF0B1420.toInt(), 0xFF04070B.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, sf); sf.shader = null
        // speed, big, with the revs as an arc round it
        val cx = w * 0.32f; val cy = h * 0.55f; val r = min(w * 0.26f, h * 0.38f)
        ss.strokeWidth = h * 0.05f; ss.color = 0x30FFFFFF; c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 140f, 260f, false, ss)
        val rf = (i.rpm / i.rpmScale).coerceIn(0f, 1f); ss.color = if (i.rpm > i.redline) 0xFFFF3A28.toInt() else acc
        c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 140f, 260f * rf, false, ss)
        txt(c, "${i.kmh.roundToInt()}", cx, cy + h * 0.08f, h * 0.26f, 0xFFF2F6FA.toInt())
        txt(c, "km/h", cx, cy + h * 0.2f, h * 0.07f, acc)
        txt(c, "${(i.rpm / 10f).roundToInt() * 10} rpm", cx, h * 0.95f, h * 0.075f, 0xFFB8C4D0.toInt())
        // the right column: fuel litres, temperature, trim, heading, depth
        val x0 = w * 0.62f; val bw = w * 0.32f
        fun row(y: Float, label: String, value: String, f: Float, col: Int) {
            txt(c, label, x0, y, h * 0.062f, 0xFF8FA0B4.toInt(), Paint.Align.LEFT); txt(c, value, x0 + bw, y, h * 0.075f, 0xFFF2F6FA.toInt(), Paint.Align.RIGHT)
            bar(c, x0, y + h * 0.03f, bw, h * 0.03f, f, col)
        }
        row(h * 0.16f, "FUEL", "${litres.roundToInt()} L", i.fuel, fuelCol())
        row(h * 0.36f, "ENGINE", "${i.engineC.roundToInt()}°C", ((i.engineC - 40f) / 80f), if (i.engineC > 100f) 0xFFFF3A28.toInt() else acc)
        row(h * 0.56f, "TRIM", "$trimPct", i.trim, if (i.trim > 0.94f) 0xFFFFA020.toInt() else acc)
        txt(c, "HDG ${hdg()}°", x0, h * 0.80f, h * 0.075f, 0xFFF2F6FA.toInt(), Paint.Align.LEFT)
        txt(c, "%.1f m".format(depth), x0 + bw, h * 0.80f, h * 0.075f, if (depth < Instruments.SHALLOW) 0xFFFF3A28.toInt() else 0xFF7FE0FF.toInt(), Paint.Align.RIGHT)
        txt(c, "DEPTH", x0 + bw, h * 0.92f, h * 0.05f, 0xFF8FA0B4.toInt(), Paint.Align.RIGHT)
        txt(c, clock, x0, h * 0.92f, h * 0.05f, 0xFF8FA0B4.toInt(), Paint.Align.LEFT)
    }
    private fun hdg(): String { val deg = ((90f - Math.toDegrees(heading.toDouble()).toFloat()) % 360f + 360f) % 360f; return "%03d".format(deg.roundToInt() % 360) }
    private fun enginesScr(c: Canvas, w: Float, h: Float, d: Dashes.Dash) {
        val i = inst.input; val acc = 0xFF000000.toInt() or d.look.accent
        c.drawColor(0xFF070A0E.toInt())
        txt(c, "MOTORI", w / 2, h * 0.11f, h * 0.075f, acc)
        for (e in 0 until max(1, engines)) {
            val x = w * (if (engines > 1) 0.27f + 0.46f * e else 0.5f)
            val bw = w * 0.16f; val top = h * 0.18f; val bh = h * 0.5f
            val rf = (i.rpm / i.rpmScale).coerceIn(0f, 1f) * (if (e == 1) 0.985f else 1f)
            sf.color = 0x22FFFFFF; c.drawRect(x - bw / 2, top, x + bw / 2, top + bh, sf)
            sf.color = if (i.rpm > i.redline) 0xFFFF3A28.toInt() else acc; c.drawRect(x - bw / 2, top + bh * (1f - rf), x + bw / 2, top + bh, sf)
            txt(c, "${(i.rpm * (if (e == 1) 0.985f else 1f) / 10f).roundToInt() * 10}", x, top + bh + h * 0.09f, h * 0.075f, 0xFFF2F6FA.toInt())
            txt(c, "${i.engineC.roundToInt()}°  ${inst.oilPsi.roundToInt()} psi", x, top + bh + h * 0.17f, h * 0.055f, 0xFF9AA8B8.toInt())
            txt(c, if (engines > 1) (if (e == 0) "SX" else "DX") else "", x, top + bh + h * 0.25f, h * 0.05f, 0xFF9AA8B8.toInt())
        }
        txt(c, "%.1f V".format(inst.volts), w * 0.5f, h * 0.96f, h * 0.05f, 0xFF9AA8B8.toInt())
    }
    private fun navScr(c: Canvas, w: Float, h: Float, d: Dashes.Dash) {
        val acc = 0xFF000000.toInt() or d.look.accent
        c.drawColor(0xFF0A1622.toInt())
        // a compass rose turned with the boat, the heading and the depth under it
        val cx = w / 2; val cy = h * 0.46f; val r = min(w, h) * 0.32f
        ss.strokeWidth = 2f; ss.color = 0x80FFFFFF.toInt(); c.drawCircle(cx, cy, r, ss)
        val hd = Math.toRadians((90.0 - Math.toDegrees(heading.toDouble()))).toFloat()
        for (k in 0 until 36) { val a = -hd + k * PI.toFloat() / 18; val r1 = if (k % 9 == 0) r * 0.78f else r * 0.9f
            ss.color = if (k == 0) 0xFFFF5A20.toInt() else 0xB0FFFFFF.toInt(); ss.strokeWidth = if (k % 9 == 0) 3f else 1.5f
            c.drawLine(cx + sin(a) * r, cy - cos(a) * r, cx + sin(a) * r1, cy - cos(a) * r1, ss) }
        for ((k, s) in listOf("N", "E", "S", "W").withIndex()) { val a = -hd + k * PI.toFloat() / 2; txt(c, s, cx + sin(a) * r * 0.62f, cy - cos(a) * r * 0.62f + h * 0.025f, h * 0.07f, if (k == 0) 0xFFFF5A20.toInt() else 0xFFE8EEF4.toInt()) }
        sf.color = acc; val p = Path(); p.moveTo(cx, cy - h * 0.06f); p.lineTo(cx + h * 0.035f, cy + h * 0.04f); p.lineTo(cx - h * 0.035f, cy + h * 0.04f); p.close(); c.drawPath(p, sf)
        txt(c, "HDG ${hdg()}°   ${(inst.input.kmh / 1.852f).roundToInt()} kn", w / 2, h * 0.88f, h * 0.068f, 0xFFF2F6FA.toInt())
        txt(c, "FONDO %.1f m   ACQUA %.0f°".format(depth, waterC), w / 2, h * 0.97f, h * 0.055f, 0xFF8FB0C8.toInt())
    }
    /** the hold from above, bow up: each piece in its place, green as it left the depot, red when it is ruined; the weight, how the
     *  boat lies because of it */
    var cargo: com.blazebaal.venice.core.CargoHold? = null
    private fun loadScr(c: Canvas, w: Float, h: Float) {
        c.drawColor(0xFF0B1218.toInt()); val hd = cargo; val H = com.blazebaal.venice.core.CargoHold; val k = min(w * 0.62f / 2.4f, h * 0.70f / (H.FORE - H.AFT)); val cx = w * 0.40f; val y0 = h * 0.05f
        ss.strokeWidth = 3f; ss.color = 0xFF8FA0B4.toInt(); way.reset(); for (i in 0..8) { val x = H.FORE - (H.FORE - H.AFT) * i / 8f; val q = cx - H.half(x) * k; val y = y0 + (H.FORE - x) * k; if (i == 0) way.moveTo(q, y) else way.lineTo(q, y) }
        for (i in 8 downTo 0) { val x = H.FORE - (H.FORE - H.AFT) * i / 8f; way.lineTo(cx + H.half(x) * k, y0 + (H.FORE - x) * k) }; way.close(); c.drawPath(way, ss)
        if (hd != null) try { for (p in hd.pieces) if (p.aboard) { sf.color = if (p.whole > 0.9f) 0xFF3CDC78.toInt() else if (p.whole > 0.6f) 0xFFFFC040.toInt() else 0xFFFF4A38.toInt(); val x = cx - p.y * k; val y = y0 + (H.FORE - p.x) * k; c.drawRect(x - p.hw * k + 1.5f, y - p.hl * k + 1.5f, x + p.hw * k - 1.5f, y + p.hl * k - 1.5f, sf) } } catch (e: ConcurrentModificationException) { }
        // the bubble: which side it leans to
        val li = hd?.list ?: 0f; sf.color = 0x40FFFFFF; c.drawRoundRect(RectF(w * 0.82f, h * 0.06f, w * 0.94f, h * 0.72f), 8f, 8f, sf)
        sf.color = if (abs(li) > 0.05f) 0xFFFF4A38.toInt() else 0xFFFFB040.toInt(); val by2 = h * (0.39f + (li / 0.12f).coerceIn(-1f, 1f) * 0.28f); c.drawCircle(w * 0.88f, by2, w * 0.055f, sf)
        txt(c, "${((hd?.kg ?: 0f) / 10f).roundToInt() * 10} kg", w * 0.5f, h * 0.87f, h * 0.10f, 0xFFF2F6FA.toInt()); txt(c, if (hd == null || hd.kg < 1f) "VUOTO" else "INTATTA ${(hd.whole() * 100).roundToInt()}%", w * 0.5f, h * 0.965f, h * 0.075f, 0xFFFFB040.toInt())
    }
    private val mapCell = floatArrayOf(0f, 1f); private var mapWide = 1f; private var mapTex = 0; private var mapX = Float.NaN; private var mapY = 0f
    /** a new picture of the city, if there is one: its pixels and its place in the same moment */
    private fun mapUp() {
        val p = map?.take() ?: return; val fresh = mapTex == 0
        if (fresh) { val ids = IntArray(1); glGenTextures(1, ids, 0); mapTex = ids[0] }; glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, mapTex)
        if (fresh) { glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE); bitmapTex(GL_TEXTURE_2D, 0, p.bitmap, 0) }
        else GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, p.bitmap)
        mapX = p.x0; mapY = p.y0; map?.done(p)
    }
    private val mvp = FloatArray(16)
    /** the sat-nav: the houses round the boat (render/DashMap), the way, the goal; the map turns with the bow up */
    var map: DashMap? = null; var bx = 0f; var by = 0f; var goalName = ""; var goalM = 0f
    private val way = Path()
    private fun mapScr(c: Canvas, w: Float, h: Float) {
        // only what stands still on the glass: the city and the way under it are turned by the shader, every frame (render/DashMap, core/MapPage)
        c.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR); val cy = h * com.blazebaal.venice.core.MapPage.BOAT
        sf.color = Color.WHITE; way.reset(); way.moveTo(w / 2, cy - 15f); way.lineTo(w / 2 + 10f, cy + 11f); way.lineTo(w / 2, cy + 5f); way.lineTo(w / 2 - 10f, cy + 11f); way.close(); c.drawPath(way, sf)
        if (goalName.isNotEmpty()) {
            sf.color = 0xE0101820.toInt(); c.drawRect(0f, h * 0.80f, w, h, sf)
            st.textSize = h * 0.075f; var t = goalName; while (t.length > 4 && st.measureText(t) > w * 0.94f) t = t.dropLast(2)
            txt(c, t, w * 0.03f, h * 0.875f, h * 0.075f, 0xFFF2F6FA.toInt(), Paint.Align.LEFT)
            val eta = (goalM / max(4f, inst.input.kmh / 3.6f)).roundToInt()
            txt(c, if (goalM >= 1000f) "%.1f km".format(goalM / 1000f) else "${(goalM / 10f).roundToInt() * 10} m", w * 0.03f, h * 0.965f, h * 0.075f, 0xFFFFB030.toInt(), Paint.Align.LEFT)
            txt(c, "%d:%02d".format(eta / 60, eta % 60), w * 0.97f, h * 0.965f, h * 0.075f, 0xFFFFB030.toInt(), Paint.Align.RIGHT)
        }
    }
    private fun digital(c: Canvas, w: Float, h: Float, d: Dashes.Dash) {
        val i = inst.input; val red = 0xFFFF3A28.toInt()
        c.drawColor(0xFF0C0404.toInt())
        // the revs as a sweep of segments along the top
        val n = 24; val rf = (i.rpm / i.rpmScale).coerceIn(0f, 1f)
        for (k in 0 until n) { val on = k < rf * n; sf.color = if (on) (if (k > n * 0.85f) 0xFFFFE040.toInt() else red) else 0x30FF3A28; val x = w * 0.06f + k * (w * 0.88f / n); c.drawRect(x, h * 0.08f, x + w * 0.88f / n * 0.7f, h * 0.2f, sf) }
        txt(c, "${i.kmh.roundToInt()}", w * 0.42f, h * 0.68f, h * 0.42f, 0xFFFFE6E0.toInt())
        txt(c, "km/h", w * 0.42f, h * 0.84f, h * 0.08f, red)
        txt(c, "${litres.roundToInt()} L", w * 0.85f, h * 0.45f, h * 0.1f, fuelCol(), Paint.Align.RIGHT)
        txt(c, "${i.engineC.roundToInt()}°C", w * 0.85f, h * 0.62f, h * 0.1f, 0xFFFFD8D0.toInt(), Paint.Align.RIGHT)
        txt(c, "TRIM $trimPct", w * 0.85f, h * 0.79f, h * 0.08f, 0xFFFFD8D0.toInt(), Paint.Align.RIGHT)
        txt(c, clock, w * 0.85f, h * 0.94f, h * 0.06f, 0xFFB08078.toInt(), Paint.Align.RIGHT)
    }
    private fun radio(c: Canvas, w: Float, h: Float) {
        c.drawColor(0xFF1C2A1A.toInt())
        txt(c, "16", w * 0.42f, h * 0.68f, h * 0.48f, 0xFFD8F0C8.toInt())
        txt(c, "CH", w * 0.12f, h * 0.36f, h * 0.14f, 0xFF9AB890.toInt(), Paint.Align.LEFT)
        txt(c, "25W", w * 0.92f, h * 0.36f, h * 0.13f, 0xFF9AB890.toInt(), Paint.Align.RIGHT)
        txt(c, "DSC", w * 0.92f, h * 0.62f, h * 0.13f, 0xFF9AB890.toInt(), Paint.Align.RIGHT)
        txt(c, clock, w * 0.5f, h * 0.94f, h * 0.13f, 0xFF9AB890.toInt())
    }
    private fun race(c: Canvas, w: Float, h: Float, d: Dashes.Dash) {
        val i = inst.input
        c.drawColor(0xFF050506.toInt())
        // shift lights: green, yellow, red, all flashing at the limit
        val n = 12; val rf = (i.rpm / i.redline).coerceIn(0f, 1.1f); val flash = rf > 1f && (System.currentTimeMillis() / 90) % 2 == 0L
        for (k in 0 until n) { val lit = rf > 0.55f + k * 0.04f || flash; val col = if (k < 5) 0xFF3CE878.toInt() else if (k < 9) 0xFFFFD22A.toInt() else 0xFFFF3020.toInt()
            sf.color = if (lit) col else (col and 0x30FFFFFF); c.drawCircle(w * 0.08f + k * w * 0.077f, h * 0.12f, h * 0.045f, sf) }
        txt(c, "${i.kmh.roundToInt()}", w * 0.5f, h * 0.64f, h * 0.38f, 0xFFFFFFFF.toInt())
        txt(c, "KM/H", w * 0.5f, h * 0.76f, h * 0.07f, 0xFFFFD22A.toInt())
        txt(c, "${litres.roundToInt()}L", w * 0.06f, h * 0.94f, h * 0.08f, fuelCol(), Paint.Align.LEFT)
        txt(c, "${i.engineC.roundToInt()}°", w * 0.5f, h * 0.94f, h * 0.08f, 0xFFE0E0E0.toInt())
        txt(c, "%.1fkm".format(tripKm), w * 0.94f, h * 0.94f, h * 0.08f, 0xFFE0E0E0.toInt(), Paint.Align.RIGHT)
        txt(c, "T$trimPct", w * 0.06f, h * 0.42f, h * 0.08f, 0xFFE0E0E0.toInt(), Paint.Align.LEFT)
        txt(c, hdg(), w * 0.94f, h * 0.42f, h * 0.08f, 0xFFE0E0E0.toInt(), Paint.Align.RIGHT)
    }

    // ================================================================= the moving parts, every frame
    private var dd = FloatArray(4096 * STRIDE); private var dn = 0
    private var sh = FloatArray(512 * STRIDE); private var sn = 0
    private fun dv(p: FloatArray, n: FloatArray, u: Float, v: Float, mat: Float, col: Int, a0: Float = 0f, a1: Float = 0f) {
        if (dn + STRIDE > dd.size) dd = dd.copyOf(dd.size * 2)
        val o = dn; dd[o] = p[0]; dd[o + 1] = p[1]; dd[o + 2] = p[2]; dd[o + 3] = n[0]; dd[o + 4] = n[1]; dd[o + 5] = n[2]; dd[o + 6] = u; dd[o + 7] = v; dd[o + 8] = mat
        dd[o + 9] = ((col shr 16) and 255) / 255f; dd[o + 10] = ((col shr 8) and 255) / 255f; dd[o + 11] = (col and 255) / 255f; dd[o + 12] = a0; dd[o + 13] = a1; dd[o + 14] = 1f
        dn += STRIDE
    }
    private fun shv(p: FloatArray, n: FloatArray) {
        if (sn + STRIDE > sh.size) sh = sh.copyOf(sh.size * 2)
        val o = sn; sh[o] = p[0]; sh[o + 1] = p[1]; sh[o + 2] = p[2]; sh[o + 3] = n[0]; sh[o + 4] = n[1]; sh[o + 5] = n[2]
        for (k in 6 until 14) sh[o + k] = 0f; sh[o + 8] = M_SHADOW; sh[o + 14] = 1f
        sn += STRIDE
    }
    private val tp = FloatArray(3)
    /** the needle of [g] at [f] (0..1 of its sweep): a tapered blade from its counterweight to the tip, a cap */
    private fun needle(f: Dashes.Surface, g: Dashes.Gauge, frac: Float, col: Int, hi: Boolean) {
        val sw = sweep(g.g); val a = sw[0] + (sw[1] - sw[0]) * frac
        val dx = sin(a); val dy = cos(a); val r = g.r
        val ox = -dy; val oy = dx           // across the blade
        val z = FACE + 0.0028f
        fun P(along: Float, across: Float, out: Float) = f.at(g.x + dx * along + ox * across, g.y + dy * along + oy * across, out)
        val tip = r * 0.86f; val tail = -r * 0.24f; val wb = r * 0.045f; val wt = r * 0.012f
        val n = f.n
        // the blade (a slight ridge down its middle catches the light)
        fun tri(a1: FloatArray, b1: FloatArray, c1: FloatArray, m: Float, cc: Int) { dv(a1, n, 0f, 0f, m, cc); dv(b1, n, 0f, 0f, m, cc); dv(c1, n, 0f, 0f, m, cc) }
        tri(P(tail, -wb * 1.2f, z), P(tip, 0f, z), P(tail, 0f, z + 0.0007f), M_NEEDLE, col)
        tri(P(tail, 0f, z + 0.0007f), P(tip, 0f, z), P(tail, wb * 1.2f, z), M_NEEDLE, darkerC(col))
        tri(P(0f, -wb, z), P(tip, -wt, z), P(tip, 0f, z), M_NEEDLE, col)
        // the counterweight: a dark disc on the tail
        for (k in 0 until 10) { val t0 = 2 * PI.toFloat() * k / 10; val t1 = 2 * PI.toFloat() * (k + 1) / 10
            tri(P(tail, 0f, z + 0.0004f), P(tail + cos(t0) * wb * 1.8f, sin(t0) * wb * 1.8f, z + 0.0004f), P(tail + cos(t1) * wb * 1.8f, sin(t1) * wb * 1.8f, z + 0.0004f), M_PLASTIC, 0x141414) }
        // the cap
        for (k in 0 until 12) { val t0 = 2 * PI.toFloat() * k / 12; val t1 = 2 * PI.toFloat() * (k + 1) / 12; val cr = r * 0.11f
            tri(f.at(g.x, g.y, z + 0.0018f), f.at(g.x + cos(t0) * cr, g.y + sin(t0) * cr, z + 0.0008f), f.at(g.x + cos(t1) * cr, g.y + sin(t1) * cr, z + 0.0008f), M_CHROME, 0x2A2A2C) }
        if (hi) {
            // its shadow on the face: offset down and to the right, soft
            val off = 0.0016f
            fun S(along: Float, across: Float) = f.at(g.x + dx * along + ox * across + off * 0.6f, g.y + dy * along + oy * across - off, FACE + 0.0004f)
            shv(S(tail, -wb * 2f), n); shv(S(tip, 0f), n); shv(S(tail, wb * 2f), n)
        }
    }
    private fun darkerC(c: Int) = darker(c, 0.72f)
    /** an LCD's characters over its window: [s] right-aligned in [chars] places */
    private fun lcd(f: Dashes.Surface, g: Dashes.Gauge, s: String) {
        val big = g.g == G.SPEED || g.g == G.RPM
        val chars = 6; val wd = g.d * (if (big) 0.34f else 0.27f); val cw = wd / chars; val ht = g.d * 0.075f
        val cy = g.y - g.r * (74f / 120f)
        val txt = s.takeLast(chars).padStart(chars)
        for ((k, ch) in txt.withIndex()) {
            val gi = GL_CHARS.indexOf(ch); if (gi < 0 || ch == ' ') continue
            val x0 = g.x - wd / 2 + k * cw; val x1 = x0 + cw
            val u0 = (768f + gi * 16f + 1f) / 1024f; val u1 = (768f + gi * 16f + 15f) / 1024f; val v0 = (768f + 6f) / 1024f; val v1 = (768f + 38f) / 1024f
            val n = f.n
            val a = f.at(x0, cy - ht / 2, FACE + 0.0003f); val b = f.at(x1, cy - ht / 2, FACE + 0.0003f); val c = f.at(x1, cy + ht / 2, FACE + 0.0003f); val dd2 = f.at(x0, cy + ht / 2, FACE + 0.0003f)
            dv(a, n, u0, v1, M_LCD, 0xFFFFFF); dv(b, n, u1, v1, M_LCD, 0xFFFFFF); dv(c, n, u1, v0, M_LCD, 0xFFFFFF)
            dv(a, n, u0, v1, M_LCD, 0xFFFFFF); dv(c, n, u1, v0, M_LCD, 0xFFFFFF); dv(dd2, n, u0, v0, M_LCD, 0xFFFFFF)
        }
    }
    private fun compass(f: Dashes.Surface, g: Dashes.Gauge) {
        val r = g.r * 0.92f; val n = f.n
        val rot = -(PI.toFloat() / 2 - heading)        // the card keeps north to the north
        for (k in 0 until 32) {
            val t0 = 2 * PI.toFloat() * k / 32; val t1 = 2 * PI.toFloat() * (k + 1) / 32
            fun p(t: Float, rr: Float) = f.at(g.x + sin(t) * rr, g.y + cos(t) * rr, FACE + 0.0012f)
            fun uv(t: Float, rr: Float) = floatArrayOf(cardCell.u + sin(t + rot) * cardCell.r * rr, cardCell.v - cos(t + rot) * cardCell.r * rr)
            val c0 = uv(0f, 0f); val a = uv(t0, 1f); val b = uv(t1, 1f)
            dv(f.at(g.x, g.y, FACE + 0.0012f), n, c0[0], c0[1], M_FACE, 0xFFFFFF, 0f, 1f); dv(p(t0, r), n, a[0], a[1], M_FACE, 0xFFFFFF, 0f, 1f); dv(p(t1, r), n, b[0], b[1], M_FACE, 0xFFFFFF, 0f, 1f)
        }
    }
    /** the switches' levers and rockers, by their state */
    private fun switchParts(d: Dashes.Dash, lights: Boolean) {
        val s = d.sub ?: return
        for (sw in d.switches) {
            val on = shown[sw.s] ?: swOn(sw.s, lights)
            val c = s.at(sw.x, sw.y, 0.010f)
            if (sw.type == Dashes.SwType.TOGGLE) {
                // a chrome bat leaning up (on) or down (off)
                val tilt = if (on) 0.45f else -0.45f
                val dir = nrm(floatArrayOf(s.n[0] * cos(tilt) + s.uy[0] * sin(tilt), s.n[1] * cos(tilt) + s.uy[1] * sin(tilt), s.n[2] * cos(tilt) + s.uy[2] * sin(tilt)))
                val tipP = floatArrayOf(c[0] + dir[0] * 0.022f, c[1] + dir[1] * 0.022f, c[2] + dir[2] * 0.022f)
                val side = s.rx
                fun q(p: FloatArray, w: Float, k: Float) = floatArrayOf(p[0] + side[0] * w * k, p[1] + side[1] * w * k, p[2] + side[2] * w * k)
                val nn = nrm(cr(side, dir))
                for (sgn in floatArrayOf(1f, -1f)) {
                    val nf = floatArrayOf(nn[0] * sgn, nn[1] * sgn, nn[2] * sgn)
                    dv(q(c, 0.0025f, -1f), nf, 0f, 0f, M_CHROME, 0xE8EAEE); dv(q(tipP, 0.0035f, -1f), nf, 0f, 0f, M_CHROME, 0xE8EAEE); dv(q(tipP, 0.0035f, 1f), nf, 0f, 0f, M_CHROME, 0xE8EAEE)
                    dv(q(c, 0.0025f, -1f), nf, 0f, 0f, M_CHROME, 0xE8EAEE); dv(q(tipP, 0.0035f, 1f), nf, 0f, 0f, M_CHROME, 0xE8EAEE); dv(q(c, 0.0025f, 1f), nf, 0f, 0f, M_CHROME, 0xE8EAEE)
                }
            } else {
                // a rocker cap rocked on its pivot, its symbol printed on the top half
                val tilt = if (on) 0.18f else -0.18f
                val hw = 0.0078f; val hh = 0.0145f
                fun r(x: Float, y: Float, z: Float): FloatArray { val yy = y * cos(tilt); val zz = z + 0.004f + y * sin(tilt); return s.at(sw.x + x, sw.y + yy, 0.010f + zz) }
                val nn = nrm(floatArrayOf(s.n[0] * cos(tilt) - s.uy[0] * sin(tilt), s.n[1] * cos(tilt) - s.uy[1] * sin(tilt), s.n[2] * cos(tilt) - s.uy[2] * sin(tilt)))
                val l = swLamp(sw.s) ?: L.NAV
                val ic = iconUv(l)
                val icr = ic[2]
                fun quad(a: FloatArray, b: FloatArray, c2: FloatArray, d2: FloatArray, u0: Float, v0: Float, u1: Float, v1: Float, m: Float) {
                    dv(a, nn, u0, v1, m, 0x1C1C1E); dv(b, nn, u1, v1, m, 0x1C1C1E); dv(c2, nn, u1, v0, m, 0x1C1C1E)
                    dv(a, nn, u0, v1, m, 0x1C1C1E); dv(c2, nn, u1, v0, m, 0x1C1C1E); dv(d2, nn, u0, v0, m, 0x1C1C1E)
                }
                quad(r(-hw, -hh, 0f), r(hw, -hh, 0f), r(hw, 0f, 0f), r(-hw, 0f, 0f), 0f, 0f, 0f, 0f, M_PLASTIC)
                quad(r(-hw, 0f, 0f), r(hw, 0f, 0f), r(hw, hh, 0f), r(-hw, hh, 0f), ic[0] - icr, ic[1] - icr, ic[0] + icr, ic[1] + icr, if (sw.s == Dashes.Sw.HORN || swLamp(sw.s) == null) M_PLASTIC else M_PRINT)
            }
        }
    }
    /** the switches with nothing else behind them (wipers, the water pump, the blower): just their position */
    val otherOn = HashSet<Dashes.Sw>()
    /** where the hand has left each lever: it moves when a finger flicks it, a moment after what it switches */
    val shown = HashMap<Dashes.Sw, Boolean>()
    private fun swName(s: Dashes.Sw) = when (s) { Dashes.Sw.NAV -> "LUCI VIA"; Dashes.Sw.ANCHOR -> "FONDA"; Dashes.Sw.BILGE -> "SENTINA"; Dashes.Sw.HORN -> "CLACSON"; Dashes.Sw.SPOT -> "FARO"; Dashes.Sw.WIPER -> "TERGI"
        Dashes.Sw.BLOWER -> "VENTOLA"; Dashes.Sw.RADIO -> "RADIO"; Dashes.Sw.PUMP -> if (built?.id == "trasporti") "GRU" else "POMPA"; Dashes.Sw.SIREN -> "SIRENA"; Dashes.Sw.BEACON -> "BLU"; Dashes.Sw.OXYGEN -> "OSSIGENO"; Dashes.Sw.CABIN -> "CABINA" }
    /** the engraved names, 4 x 16 in the last dial cell (only when no dial needs it) */
    private fun named(d: Dashes.Dash) = d.gauges.size < 12 && d.switches.size > 8
    private fun swNames(c: Canvas, d: Dashes.Dash) { pt.color = Color.WHITE; pt.textAlign = Paint.Align.CENTER
        for ((i, sw) in d.switches.withIndex()) { val t = swName(sw.s); pt.textSize = 30f; val w = pt.measureText(t); if (w > 122f) pt.textSize = 30f * 122f / w; c.drawText(t, (i % 2) * 128f + 64f, (i / 2) * 42f + 31f, pt) } }
    fun swOn(s: Dashes.Sw, lights: Boolean) = when (s) { Dashes.Sw.NAV -> lights; Dashes.Sw.ANCHOR -> anchorOn; Dashes.Sw.BILGE -> bilgeOn; Dashes.Sw.SPOT -> spotOn || lights && com.blazebaal.venice.jobs.PoliceRun.on; else -> s in otherOn }

    private fun lcdText(l: G): String = when (l) {
        G.HOURS -> "%.1f".format(hours)
        G.TRIP -> "%.1f".format(tripKm)
        G.CLOCK -> clock
        G.DEPTH -> "%.1f".format(depth)
        G.WATER -> "%.0f°".format(waterC)
        else -> ""
    }
    private fun needleFor(g: G): Instruments.N? = when (g) {
        G.SPEED -> Instruments.N.SPEED; G.RPM -> Instruments.N.RPM; G.FUEL -> Instruments.N.FUEL; G.TEMP -> Instruments.N.TEMP; G.OIL -> Instruments.N.OIL
        G.VOLT -> Instruments.N.VOLT; G.TRIM -> Instruments.N.TRIM; G.DEPTH -> Instruments.N.DEPTH; else -> null
    }

    // ================================================================= drawing
    private val model = FloatArray(16); private val wm = FloatArray(16); private val lampU = FloatArray(16 * 4)
    private var dynFor: Dashes.Dash? = null

    /**
     * Draws the dash of [d] (and the wheel of [helm], turned by [wheelAng]) in the boat's frame [frame]; [helmView]: the
     * camera is the driver's eyes (the moving parts every frame, the screens painted); [hi]: the full tier.
     */
    fun draw(vp: FloatArray, frame: FloatArray, d: Dashes.Dash, helm: Helms.Helm, wheelAng: Float, cam: FloatArray, sunDir: FloatArray, sunCol: FloatArray,
             sky: FloatArray, k: Float, night: Float, lights: Boolean, dt: Float, helmView: Boolean, hi: Boolean, drawWheel: Boolean) {
        if (prog == null) { prog = Program(VS, FS, "dash"); glassP = Program(VS, GLASS_FS, "dash glass") }
        if (built !== d || builtHi != hi) build(d, hi)
        // (the key string only when the dash or the helm changes: it was built - joinToString - every frame)
        if (drawWheel && (d !== wheelDash || helm !== wheelHelm)) {
            wheelDash = d; wheelHelm = helm
            val wkey = "${d.id}#${helm.wheel?.joinToString()}"
            if (wkey != wheelFor) { wheelFor = wkey; buildWheel(helm, d.look.wheel) }
        }
        val p = prog!!
        // ---- the moving parts (in the helm view every frame; seen from outside a few times a second)
        dynT -= dt
        if (dyn == null) { dyn = DynMesh(STRIDE, LAYOUT, 4096 * STRIDE); shade = DynMesh(STRIDE, LAYOUT, 1024 * STRIDE) }
        if (helmView || dynT <= 0f || dynFor !== d) {
            dynT = 0.25f; dynFor = d; dn = 0; sn = 0
            val f = d.face
            val needleCol = d.look.needle
            for (g in d.gauges) {
                if (g.g == G.COMPASS) { compass(f, g); continue }
                val n = needleFor(g.g) ?: continue
                needle(f, g, inst.pos[n.ordinal], needleCol, hi && helmView)
                if (inst.powered && inst.backlight > 0.05f) g.lcd?.let { lcd(f, g, lcdText(it)) }
            }
            switchParts(d, lights)
            dyn!!.upload(dd, dn); shade!!.upload(sh, sn)
        }
        mapUp()
        if (helmView && d.screens.isNotEmpty()) { scrT -= dt; if (scrT <= 0f) { scrT = if (hi) 0.12f else 0.28f; paintScreens(d, hi) } }
        // ---- the uniforms
        p.use(); p.mat4("uVP", vp); p.mat4("uModel", frame)
        // straight from the dash's own frame to the screen: through the world's coordinates (kilometres, to a quarter of a millimetre) the picture and the plate behind it changed places as she went
        Mat4.mul(vp, frame, mvp); p.mat4("uMvp", mvp)
        val hasMap = mapTex != 0 && !mapX.isNaN(); val S = com.blazebaal.venice.core.MapPage.SPAN; val T = com.blazebaal.venice.core.MapPage.TALL
        glUniform4f(p.loc("uMap0"), if (hasMap) (bx - mapX) / S else 9f, if (hasMap) (by - mapY) / S else 9f, cos(heading), sin(heading)); glUniform4f(p.loc("uMap1"), mapCell[0], mapCell[1], T * mapWide / S, T / S)
        p.vec3("uSunDir", sunDir); p.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); p.vec3("uSky", sky[0], sky[1], sky[2]); p.vec3("uCam", cam[0], cam[1], cam[2])
        p.f("uK", k); p.f("uNight", night); p.f("uHi", if (hi) 1f else 0f)
        val bl = inst.backlight * (0.45f + 1.1f * max(night, if (lights) 0.7f else 0f))
        val back = d.look.back
        p.vec3("uBack", ((back shr 16) and 255) / 255f * bl, ((back shr 8) and 255) / 255f * bl, (back and 255) / 255f * bl)
        p.f("uScreenOn", if (inst.powered || inst.phase == Instruments.Phase.DOWN && inst.phaseT < 0.3f) 1f else 0f)
        for (l in L.values()) {
            val i = l.ordinal; val c = if (inst.lampRed[i] && l != L.BEACON && l != L.NAV && l != L.RUN) 0xFF2A1A else if (l == L.OIL || l == L.TEMP || l == L.CHECK || l == L.KILL || l == L.SHALLOW) 0xFFA020 else lampCol(l)
            lampU[i * 4] = ((c shr 16) and 255) / 255f; lampU[i * 4 + 1] = ((c shr 8) and 255) / 255f; lampU[i * 4 + 2] = (c and 255) / 255f; lampU[i * 4 + 3] = inst.lamp[i]
        }
        glUniform4fv(p.loc("uLampC"), 16, lampU, 0)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, atlas); p.i("uAtlas", 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, if (screenTex != 0) screenTex else atlas); p.i("uScreen", 1); glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, if (mapTex != 0) mapTex else atlas); p.i("uMap", 2)
        glEnable(GL_DEPTH_TEST); glDisable(GL_BLEND); glDisable(GL_CULL_FACE)
        stat?.draw()
        dyn?.draw(GL_TRIANGLES)
        if (drawWheel && helm.wheel != null) {
            wheelMatrix(helm, wheelAng); Mat4.mul(frame, wm, model); p.mat4("uModel", model); Mat4.mul(vp, model, mvp); p.mat4("uMvp", mvp)
            wheelM?.draw()
            p.mat4("uModel", frame); Mat4.mul(vp, frame, mvp); p.mat4("uMvp", mvp)
        }
        // ---- the needles' shadows and the glass, blended
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        if (hi && helmView) shade?.draw(GL_TRIANGLES)
        val gp = glassP!!
        gp.use(); gp.mat4("uVP", vp); gp.mat4("uModel", frame); gp.mat4("uMvp", mvp)
        gp.vec3("uSunDir", sunDir); gp.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); gp.vec3("uSky", sky[0], sky[1], sky[2]); gp.vec3("uCam", cam[0], cam[1], cam[2])
        gp.f("uK", k); gp.f("uHi", if (hi) 1f else 0f)
        glass?.draw()
        glDepthMask(true); glDisable(GL_BLEND)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, 0); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, 0)
    }
    private var dynT = 0f
    private var wheelDash: Dashes.Dash? = null; private var wheelHelm: Helms.Helm? = null

    /** the wheel's model matrix in the boat's frame: centre, x along its 'up' turned by [ang], y to port, z to the driver */
    private fun wheelMatrix(h: Helms.Helm, ang: Float) {
        val w = h.wheel!!
        val u = floatArrayOf(h.up[0], 0f, h.up[1]); val a = floatArrayOf(h.toward[0], 0f, h.toward[1])
        val y = nrm(cr(a, u)).let { if (it[1] < 0f) floatArrayOf(-it[0], -it[1], -it[2]) else it }
        val c = cos(ang); val s = sin(ang)
        val xc = floatArrayOf(u[0] * c + y[0] * s, u[1] * c + y[1] * s, u[2] * c + y[2] * s)
        val yc = floatArrayOf(-u[0] * s + y[0] * c, -u[1] * s + y[1] * c, -u[2] * s + y[2] * c)
        wm[0] = xc[0]; wm[1] = xc[1]; wm[2] = xc[2]; wm[3] = 0f
        wm[4] = yc[0]; wm[5] = yc[1]; wm[6] = yc[2]; wm[7] = 0f
        wm[8] = a[0]; wm[9] = a[1]; wm[10] = a[2]; wm[11] = 0f
        wm[12] = w[0]; wm[13] = w[1]; wm[14] = w[2]; wm[15] = 1f
    }

    /** a point of a dash surface on screen (for the taps in the helm view): NaN off screen */
    fun project(vp: FloatArray, frame: FloatArray, p: FloatArray, out: FloatArray): FloatArray {
        val x = frame[0] * p[0] + frame[4] * p[1] + frame[8] * p[2] + frame[12]; val y = frame[1] * p[0] + frame[5] * p[1] + frame[9] * p[2] + frame[13]; val z = frame[2] * p[0] + frame[6] * p[1] + frame[10] * p[2] + frame[14]
        val cx = vp[0] * x + vp[4] * y + vp[8] * z + vp[12]; val cy = vp[1] * x + vp[5] * y + vp[9] * z + vp[13]; val cw = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]
        if (cw <= 0.01f) { out[0] = Float.NaN; out[1] = Float.NaN; return out }
        out[0] = (cx / cw * 0.5f + 0.5f); out[1] = (1f - (cy / cw * 0.5f + 0.5f)); return out
    }

    companion object {
        const val STRIDE = 15
        /** the dial's face, out of the binnacle's plate (m) */
        const val FACE = 0.0015f
        val LAYOUT = intArrayOf(3, 3, 2, 1, 3, 3)
        val AO1 = floatArrayOf(1f, 1f, 1f, 1f)
        val AO_SIDE = floatArrayOf(0.8f, 0.8f, 0.55f, 0.55f)
        // materials
        const val M_PLASTIC = 0f; const val M_FACE = 1f; const val M_CHROME = 2f; const val M_BRUSHED = 3f; const val M_WOOD = 4f; const val M_LEATHER = 5f
        const val M_CARBON = 6f; const val M_RUBBER = 7f; const val M_GELCOAT = 8f; const val M_LAMP = 9f; const val M_NEEDLE = 10f; const val M_LCD = 11f
        const val M_SCREEN = 12f; const val M_GLASS = 13f; const val M_SHADOW = 14f; const val M_PRINT = 15f

        internal const val VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=1) in vec3 aNrm; layout(location=2) in vec2 aUv; layout(location=3) in float aMat;
layout(location=4) in vec3 aCol; layout(location=5) in vec3 aAux;
uniform mat4 uVP; uniform mat4 uModel; uniform highp mat4 uMvp;
out vec3 vN; out vec3 vP; out vec2 vUv; out vec3 vCol; out vec3 vAux; out vec3 vL; flat out int vMat;
void main() {
    vec4 w = uModel * vec4(aPos, 1.0); gl_Position = uMvp * vec4(aPos, 1.0);
    vN = normalize(mat3(uModel) * aNrm); vP = w.xyz; vUv = aUv; vCol = aCol; vAux = aAux; vMat = int(aMat + 0.5); vL = aPos;
}
"""
        internal const val FS = """#version 300 es
precision highp float;
in vec3 vN; in vec3 vP; in vec2 vUv; in vec3 vCol; in vec3 vAux; in vec3 vL; flat in int vMat;
uniform vec3 uSunDir; uniform vec3 uSunCol; uniform vec3 uSky; uniform vec3 uCam; uniform vec3 uBack;
uniform float uK; uniform float uNight; uniform float uHi; uniform float uScreenOn;
uniform vec4 uLampC[16];
uniform sampler2D uAtlas; uniform sampler2D uScreen; uniform sampler2D uMap;
uniform vec4 uMap0;   // the boat from the middle of the sat-nav's picture (in pictures), her heading (cos, sin)
uniform vec4 uMap1;   // the screen's place among the others (u0, 1 / its width), how much of the picture it shows across and down
out vec4 o;
float h21(vec2 p) { vec3 q = fract(vec3(p.xyx) * .1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
float vnoise(vec2 p) { vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(h21(i), h21(i + vec2(1, 0)), f.x), mix(h21(i + vec2(0, 1)), h21(i + vec2(1, 1)), f.x), f.y); }
vec3 lin(vec3 c) { return c * c; }
// the sky and the bright horizon reflected in shiny things (no real reflections: cheap and stable)
vec3 env(vec3 r) { float up = clamp(r.z, -1.0, 1.0);
    vec3 sky = uSky * mix(1.7, 0.9, max(up, 0.0)); vec3 ground = uSky * 0.35;
    return mix(ground, sky, smoothstep(-0.25, 0.15, up)) + uSunCol * pow(max(dot(r, normalize(uSunDir)), 0.0), 48.0) * 3.0; }
void main() {
    vec3 n = normalize(vN); vec3 v = normalize(uCam - vP); if (dot(n, v) < 0.0) n = -n;
    vec3 Ld = normalize(uSunDir); float nl = max(dot(n, Ld), 0.0);
    float ao = vAux.z;
    vec3 alb = lin(vCol); float rough = 0.6; float metal = 0.0; float coat = 0.0; vec3 emit = vec3(0.0);
    int m = vMat;
    if (m == 1) {                                   // a dial face (or the badge, the compass card)
        alb = lin(texture(uAtlas, vUv).rgb); rough = 0.55; emit = alb * uBack * (vAux.y > 0.0 ? vAux.y : 0.0) * 1.6;
    } else if (m == 2) { metal = 1.0; rough = 0.12; }
    else if (m == 3) { metal = 1.0; rough = 0.3; alb *= 0.86 + 0.14 * vnoise(vec2(vL.x * 900.0 + vL.y * 40.0, vL.z * 900.0)); }
    else if (m == 4) {                              // varnished mahogany: grain, a clear coat on top
        float g = vnoise(vec2((vL.x + vL.y) * 30.0, vL.z * 400.0 + vnoise(vL.xy * 60.0) * 6.0));
        alb *= mix(0.62, 1.15, g); rough = 0.5; coat = 1.0;
    } else if (m == 5) { alb *= 0.85 + 0.15 * vnoise(vL.xy * 900.0 + vL.z * 600.0); rough = 0.62;
        // the stitching along the inside of a leather rim (aux.x 1)
        if (vAux.x > 0.5) { float s = step(0.5, fract(vUv.x * 6.0)) * (1.0 - smoothstep(0.02, 0.05, abs(vUv.y - 0.5)));
            alb = mix(alb, lin(vec3(0.55, 0.52, 0.48)), s * 0.8); }
    } else if (m == 6) {                            // carbon twill under a glossy coat
        vec2 q = floor(vec2(dot(vL, vec3(1.0, 1.0, 0.0)) * 220.0, vL.z * 220.0 + dot(vL, vec3(1.0, -1.0, 0.0)) * 220.0));
        float tw = mod(q.x + q.y, 4.0) < 2.0 ? 1.0 : 0.55; alb *= tw; rough = 0.35; coat = 1.0;
    } else if (m == 7) { rough = 0.85; alb *= 0.9 + 0.1 * vnoise(vL.xy * 1400.0); }
    else if (m == 8) { rough = 0.28; coat = 0.6; }
    else if (m == 9) {                              // an LED lamp's lens: dark tinted glass, its symbol lights in its colour
        int li = int(vAux.x + 0.5); vec4 lc = uLampC[li];
        float ic = texture(uAtlas, vUv).r;
        alb = lin(lc.rgb) * 0.06; rough = 0.15; coat = 1.0;
        emit = lin(lc.rgb) * lc.a * (0.35 + 1.9 * ic) * 1.6;
    } else if (m == 10) { rough = 0.4; emit = alb * uBack * 0.9; }
    else if (m == 11) { float g = texture(uAtlas, vUv).r; alb = vec3(0.0); emit = uBack * g * 2.2 + vec3(0.02, 0.03, 0.025) * g * (1.0 - step(0.01, uBack.r + uBack.g)); }
    else if (m == 12) { vec4 t = texture(uScreen, vUv);
        if (vAux.x > 0.5) { // the sat-nav: the city turned under the boat (core/MapPage.uv), what is written on the glass over it
            vec2 q = vec2(((vUv.x - uMap1.x) * uMap1.y - 0.5) * uMap1.z, (0.60 - vUv.y) * uMap1.w);
            vec2 w = uMap0.xy + vec2(q.y * uMap0.z + q.x * uMap0.w, q.y * uMap0.w - q.x * uMap0.z); vec2 a = vec2(0.5 + w.x, 0.5 - w.y); vec2 e = abs(w);
            vec3 g = max(e.x, e.y) < 0.498 ? texture(uMap, a).rgb : vec3(0.0706, 0.196, 0.290); t.rgb += g * (1.0 - t.a); }
        vec3 s = lin(t.rgb); alb = vec3(0.01); rough = 0.2; emit = s * uScreenOn * 1.25; }
    else if (m == 15) { float g = texture(uAtlas, vUv).r; alb = mix(alb, vec3(0.75), g); rough = 0.5; emit = uBack * g * 0.8; }
    // ---- light: the sky from above, the sun, a bounce from the deck below; the contact shadow
    vec3 amb = uSky * mix(0.45, 1.0, n.z * 0.5 + 0.5);
    vec3 dif = (amb + uSunCol * nl) * ao;
    vec3 r = reflect(-v, n);
    float F = 0.04 + 0.96 * pow(1.0 - max(dot(n, v), 0.0), 5.0);
    vec3 spec = env(r) * mix(F, 1.0, metal) * (1.0 - rough * 0.85);
    vec3 col = alb * dif * (1.0 - metal) + spec * mix(vec3(1.0), alb, metal) * ao;
    col += coat * env(r) * F * 0.9 * ao;
    o = vec4(col + emit * uK, 1.0);
    if (m == 14) o = vec4(0.0, 0.0, 0.0, 0.32);
}
"""
        internal const val GLASS_FS = """#version 300 es
precision highp float;
in vec3 vN; in vec3 vP; in vec2 vUv; in vec3 vCol; in vec3 vAux; in vec3 vL; flat in int vMat;
uniform vec3 uSunDir; uniform vec3 uSunCol; uniform vec3 uSky; uniform vec3 uCam; uniform float uK; uniform float uHi;
out vec4 o;
float h21(vec2 p) { vec3 q = fract(vec3(p.xyx) * .1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
void main() {
    vec3 n = normalize(vN); vec3 v = normalize(uCam - vP); if (dot(n, v) < 0.0) n = -n;
    vec3 r = reflect(-v, n);
    float F = 0.04 + 0.96 * pow(1.0 - max(dot(n, v), 0.0), 5.0);
    float up = r.z;
    vec3 sky = uSky * mix(1.8, 1.0, max(up, 0.0));
    // a soft band where the sky meets the horizon, and the sun's glint: they slide over the curve as the head moves
    float band = smoothstep(-0.05, 0.25, up) * (1.0 - smoothstep(0.35, 0.8, up));
    vec3 c = sky * (0.4 + 0.9 * band) + uSunCol * pow(max(dot(r, normalize(uSunDir)), 0.0), 220.0) * 6.0;
    float a = clamp(0.05 + F * 0.85 + band * 0.08, 0.0, 0.9);
    if (uHi > 0.5) {
        // a few smudges and a fine film of dust, seen in the light
        float s = h21(floor(vL.xy * 2600.0 + vL.z * 1900.0)); float dirt = smoothstep(0.985, 1.0, s) * 0.12 + 0.012;
        a += dirt * (0.3 + band); c += uSky * dirt;
    }
    o = vec4(c, a);
}
"""
    }
}
