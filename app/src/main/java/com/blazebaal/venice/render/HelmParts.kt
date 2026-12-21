// The working parts of every helm (core/Helms) and its instrument panel, drawn in the boat's frame after the boat:
//   the ignition key in its barrel (it turns OFF / ON / START with the hand), the twin keys of the Key Largo, the push
//   START / STOP of the Shadow, the Albatro's two race buttons under a red flip cover, the topetta's pull cord (the
//   handle comes out with the hand), the barchino's start button on its tiller, the tiller arm of both;
//   the dashboard: a panel drawn on the console with Android's Canvas a dozen times a second (the needles, the digits,
//   the lamps), in the style of the boat - white Faria-like dials, black sports dials, a race carbon row with shift
//   lights, a glass display, twin screens and chrome, cream dials in chrome bezels on the topa.
package com.blazebaal.venice.render

import android.graphics.*
import android.opengl.GLES30.*
import android.opengl.GLUtils
import com.blazebaal.venice.core.Helms
import com.blazebaal.venice.core.Mat4
import kotlin.math.*

class HelmParts {
    private var prog: Program? = null
    private var cube: Mesh? = null; private var cyl: Mesh? = null; private var quad: Mesh? = null
    private var tex = 0; private var bmp: Bitmap? = null; private var canvas: Canvas? = null
    private var texStyle = -1; private var texW = 0; private var texH = 0
    private var drawT = 0f
    /** what the panel shows: speed and its scale, revs, fuel, temperature, heading, the engine running */
    class State {
        var kmh = 0f; var topKmh = 140f; var rpm = 0f; var rpmMax = 6000f; var fuel = 1f; var litres = 0f; var temp = 20f
        var heading = 0f; var running = true; var oil = false; var night = 0f
        // the start: seconds since it began (-1 none), on/off
        var startT = -1f; var startOn = true; var runningBefore = true
    }
    val state = State()

    private fun programs() {
        if (prog != null) return
        prog = Program(VS, FS, "helm parts")
        cube = Mesh(unitCube()); cyl = Mesh(unitCyl(18)); quad = Mesh(unitQuad())
    }
    fun release() {
        cube?.release(); cyl?.release(); quad?.release(); cube = null; cyl = null; quad = null; prog = null
        if (tex != 0) glDeleteTextures(1, intArrayOf(tex), 0); tex = 0; texStyle = -1
        bmp?.recycle(); bmp = null; canvas = null
    }
    /** the GL context went away (the textures and buffers with it) */
    fun lost() { cube = null; cyl = null; quad = null; prog = null; tex = 0; texStyle = -1 }

    private val model = FloatArray(16); private val tmp = FloatArray(16); private val basis = FloatArray(16)
    private lateinit var vpM: FloatArray; private lateinit var frameM: FloatArray

    fun draw(vp: FloatArray, frame: FloatArray, helm: Helms.Helm, sunDir: FloatArray, sunCol: FloatArray, sky: FloatArray, dt: Float, panel: Boolean) {
        programs()
        val p = prog ?: return
        vpM = vp; frameM = frame
        p.use()
        p.mat4("uVP", vp)
        p.vec3("uSunDir", sunDir); p.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); p.vec3("uSky", sky[0], sky[1], sky[2])
        p.f("uTex", 0f)
        val s = helm.start; val st = state
        val t = st.startT
        // ---- the tiller arm (the boats steered by hand): from the engine to the rubber grip
        helm.tillerRoot?.let { r -> helm.tiller?.let { g ->
            rod(r, g, 0.018f, 0.08f, 0.08f, 0.09f)
            val d = Helms.norm(floatArrayOf(g[0] - r[0], g[1] - r[1], g[2] - r[2]))
            rod(floatArrayOf(g[0] - d[0] * 0.12f, g[1] - d[1] * 0.12f, g[2] - d[2] * 0.12f), floatArrayOf(g[0] + d[0] * 0.04f, g[1] + d[1] * 0.04f, g[2] + d[2] * 0.04f), 0.026f, 0.03f, 0.03f, 0.03f)
        } }
        // ---- the start's parts
        when (s.kind) {
            Helms.Kind.KEY -> key(s.p1, s.face, Helms.keyAngle(s, t, st.startOn, st.runningBefore.takeIf { t >= 0f } ?: st.running))
            Helms.Kind.KEY2 -> {
                val rb = if (t >= 0f) st.runningBefore else st.running
                key(s.p1, s.face, Helms.keyAngle(s, t, st.startOn, rb, 0)); s.p2?.let { key(it, s.face, Helms.keyAngle(s, t, st.startOn, rb, 1)) }
            }
            Helms.Kind.BUTTON, Helms.Kind.THUMB -> button(s.p1, s.face, Helms.press(s, t, st.startOn), if (s.kind == Helms.Kind.BUTTON) floatArrayOf(0.85f, 0.1f, 0.08f) else floatArrayOf(0.1f, 0.6f, 0.15f), st.running)
            Helms.Kind.COVER2 -> {
                button(s.p1, s.face, Helms.press(s, t, st.startOn, 0), floatArrayOf(0.8f, 0.08f, 0.06f), st.running)
                s.p2?.let { button(it, s.face, Helms.press(s, t, st.startOn, 1), floatArrayOf(0.8f, 0.08f, 0.06f), st.running) }
                cover(s, Helms.cover(s, t, st.startOn))
            }
            Helms.Kind.CORD -> {
                val c = Helms.cord(s, t, st.startOn); val d = s.dir ?: s.face
                val hp = floatArrayOf(s.p1[0] + d[0] * (0.02f + c), s.p1[1] + d[1] * (0.02f + c), s.p1[2] + d[2] * (0.02f + c))
                if (c > 0.005f) rod(s.p1, hp, 0.003f, 0.85f, 0.85f, 0.8f)
                // the T handle across the pull
                part(cube!!, hp, d, 0f, 0f, 0.10f, 0.022f, 0.024f, 0.05f, 0.05f, 0.055f)
            }
        }
        // ---- the dashboard
        val pn = helm.panel
        if (panel && pn != null) {
            drawT -= dt
            if (drawT <= 0f || texStyle != pn.style) { drawT = 0.08f; paint(pn) }
            // the bezel behind it, then the face
            val n = cross(pn.down, pn.right)
            val c = floatArrayOf(pn.origin[0] + pn.right[0] * pn.w / 2 + pn.down[0] * pn.h / 2 - n[0] * 0.0065f,
                pn.origin[1] + pn.right[1] * pn.w / 2 + pn.down[1] * pn.h / 2 - n[1] * 0.0065f,
                pn.origin[2] + pn.right[2] * pn.w / 2 + pn.down[2] * pn.h / 2 - n[2] * 0.0065f)
            frameAt(c, pn.right, pn.down, n, pn.w + 0.012f, pn.h + 0.012f, 0.011f)
            colour(0.03f, 0.03f, 0.035f); cube!!.draw()
            frameAt(floatArrayOf(pn.origin[0] + pn.right[0] * pn.w / 2 + pn.down[0] * pn.h / 2, pn.origin[1] + pn.right[1] * pn.w / 2 + pn.down[1] * pn.h / 2,
                pn.origin[2] + pn.right[2] * pn.w / 2 + pn.down[2] * pn.h / 2), pn.right, pn.down, n, pn.w, pn.h, 1f)
            glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, tex); p.i("uT", 0)
            p.f("uTex", 1f); p.f("uGlow", 0.55f + 0.45f * st.night); quad!!.draw(); p.f("uTex", 0f)
        }
    }

    // ---- the pieces
    private fun colour(r: Float, g: Float, b: Float) { prog!!.vec3("uCol", r, g, b) }
    /** a frame on the surface at [c]: x along [ax], y along [ay], z out along [az], scaled */
    private fun frameAt(c: FloatArray, ax: FloatArray, ay: FloatArray, az: FloatArray, sx: Float, sy: Float, sz: Float) {
        basis[0] = ax[0] * sx; basis[1] = ax[1] * sx; basis[2] = ax[2] * sx; basis[3] = 0f
        basis[4] = ay[0] * sy; basis[5] = ay[1] * sy; basis[6] = ay[2] * sy; basis[7] = 0f
        basis[8] = az[0] * sz; basis[9] = az[1] * sz; basis[10] = az[2] * sz; basis[11] = 0f
        basis[12] = c[0]; basis[13] = c[1]; basis[14] = c[2]; basis[15] = 1f
        Mat4.mul(frameM, basis, model); prog!!.mat4("uModel", model)
    }
    private fun axes(face: FloatArray, roll: Float): Array<FloatArray> {
        val z = Helms.norm(face)
        val ref = if (abs(z[2]) < 0.9f) floatArrayOf(0f, 0f, 1f) else floatArrayOf(1f, 0f, 0f)
        var x = Helms.norm(cross(ref, z)); var y = cross(z, x)
        val c = cos(roll); val s = sin(roll)
        val x2 = floatArrayOf(x[0] * c + y[0] * s, x[1] * c + y[1] * s, x[2] * c + y[2] * s)
        val y2 = floatArrayOf(-x[0] * s + y[0] * c, -x[1] * s + y[1] * c, -x[2] * s + y[2] * c)
        x = x2; y = y2
        return arrayOf(x, y, z)
    }
    /** a mesh at [p] standing [out] metres out of a surface facing [face], rolled by [roll], sized sx sy sz */
    private fun part(m: Mesh, p: FloatArray, face: FloatArray, roll: Float, out: Float, sx: Float, sy: Float, sz: Float, r: Float, g: Float, b: Float) {
        val a = axes(face, roll)
        frameAt(floatArrayOf(p[0] + a[2][0] * out, p[1] + a[2][1] * out, p[2] + a[2][2] * out), a[0], a[1], a[2], sx, sy, sz)
        colour(r, g, b); m.draw()
    }
    private fun rod(p0: FloatArray, p1: FloatArray, rad: Float, r: Float, g: Float, b: Float) {
        val d = floatArrayOf(p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]); val l = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]); if (l < 1e-4f) return
        val a = axes(d, 0f)
        frameAt(floatArrayOf((p0[0] + p1[0]) / 2, (p0[1] + p1[1]) / 2, (p0[2] + p1[2]) / 2), a[0], a[1], a[2], rad * 2, rad * 2, l)
        colour(r, g, b); cyl!!.draw()
    }
    /** the ignition: a chrome bezel, the black barrel, the key standing out of it turned by [angle] (0 OFF .. 1.2 START) */
    private fun key(p: FloatArray, face: FloatArray, angle: Float) {
        part(cyl!!, p, face, 0f, 0.004f, 0.044f, 0.044f, 0.008f, 0.62f, 0.64f, 0.66f)
        part(cyl!!, p, face, 0f, 0.009f, 0.03f, 0.03f, 0.006f, 0.04f, 0.04f, 0.045f)
        part(cube!!, p, face, angle, 0.017f, 0.006f, 0.016f, 0.012f, 0.72f, 0.72f, 0.7f)          // the blade's shoulder
        part(cube!!, p, face, angle, 0.031f, 0.009f, 0.03f, 0.018f, 0.06f, 0.06f, 0.07f)          // the head
        part(cyl!!, p, face, angle, 0.044f, 0.012f, 0.012f, 0.004f, 0.75f, 0.75f, 0.72f)          // the ring on it
    }
    /** a push button in a black ring; its cap goes in by [press] (0..1); a green ring lights while the engine runs */
    private fun button(p: FloatArray, face: FloatArray, press: Float, col: FloatArray, running: Boolean) {
        part(cyl!!, p, face, 0f, 0.004f, 0.05f, 0.05f, 0.008f, 0.05f, 0.05f, 0.055f)
        if (running) part(cyl!!, p, face, 0f, 0.0085f, 0.036f, 0.036f, 0.002f, 0.2f, 1.6f, 0.4f)
        part(cyl!!, p, face, 0f, 0.012f - 0.007f * press, 0.032f, 0.032f, 0.012f, col[0], col[1], col[2])
    }
    /** the race cover: a red guard over both buttons, hinged along its top edge, lifted by [up] (0..1) */
    private fun cover(s: Helms.Start, up: Float) {
        val p2 = s.p2 ?: s.p1
        val mid = floatArrayOf((s.p1[0] + p2[0]) / 2, (s.p1[1] + p2[1]) / 2, (s.p1[2] + p2[2]) / 2)
        val a = axes(s.face, 0f)
        val upv = s.dir ?: floatArrayOf(0f, 0f, 1f)
        val hinge = floatArrayOf(mid[0] + upv[0] * 0.035f + s.face[0] * 0.03f, mid[1] + upv[1] * 0.035f + s.face[1] * 0.03f, mid[2] + upv[2] * 0.035f + s.face[2] * 0.03f)
        // turn the plate (lying flat over the buttons, hanging from the hinge) up about the across axis
        val ang = up * 1.7f
        val across = Helms.norm(floatArrayOf(p2[0] - s.p1[0], p2[1] - s.p1[1], p2[2] - s.p1[2]))
        val hang = floatArrayOf(-upv[0], -upv[1], -upv[2])
        val c = cos(ang); val sn = sin(ang)
        val dir = floatArrayOf(hang[0] * c + s.face[0] * sn, hang[1] * c + s.face[1] * sn, hang[2] * c + s.face[2] * sn)
        val nrm = cross(across, dir)
        frameAt(floatArrayOf(hinge[0] + dir[0] * 0.035f, hinge[1] + dir[1] * 0.035f, hinge[2] + dir[2] * 0.035f), across, dir, nrm, 0.17f, 0.07f, 0.005f)
        colour(0.85f, 0.05f, 0.04f); cube!!.draw()
        // its hinge barrel
        rod(floatArrayOf(hinge[0] - across[0] * 0.085f, hinge[1] - across[1] * 0.085f, hinge[2] - across[2] * 0.085f), floatArrayOf(hinge[0] + across[0] * 0.085f, hinge[1] + across[1] * 0.085f, hinge[2] + across[2] * 0.085f), 0.006f, 0.6f, 0.62f, 0.64f)
        a.size
    }
    private fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

    // ---------------------------------------------------------------- the panel, painted
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }
    private val rect = RectF(); private val path = Path()
    private fun paint(pn: Helms.Panel) {
        val w = 512; val h = (512f * pn.h / pn.w).roundToInt().coerceIn(64, 512)
        if (bmp == null || texW != w || texH != h) {
            bmp?.recycle(); bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); canvas = Canvas(bmp!!); texW = w; texH = h
            if (tex != 0) { glDeleteTextures(1, intArrayOf(tex), 0); tex = 0 }
        }
        val c = canvas!!; texStyle = pn.style
        drawPanel(c, w.toFloat(), h.toFloat(), pn.style)
        if (tex == 0) {
            val ids = IntArray(1); glGenTextures(1, ids, 0); tex = ids[0]
            glBindTexture(GL_TEXTURE_2D, tex)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, bmp, 0)
        } else { glBindTexture(GL_TEXTURE_2D, tex); GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, bmp) }
    }

    private class Look(val bg: Int, val face: Int, val rim: Int, val ink: Int, val needle: Int, val accent: Int)
    private val looks = mapOf(
        Helms.S_STARTER to Look(Color.rgb(16, 17, 19), Color.rgb(240, 240, 236), Color.rgb(170, 174, 180), Color.rgb(20, 20, 24), Color.rgb(220, 40, 30), Color.rgb(30, 30, 34)),
        Helms.S_SPORT to Look(Color.rgb(10, 12, 16), Color.rgb(14, 16, 22), Color.rgb(40, 120, 230), Color.rgb(230, 236, 245), Color.rgb(255, 120, 40), Color.rgb(60, 150, 255)),
        Helms.S_RACE to Look(Color.rgb(22, 22, 24), Color.rgb(8, 8, 10), Color.rgb(200, 30, 26), Color.rgb(240, 240, 240), Color.rgb(255, 60, 30), Color.rgb(255, 210, 40)),
        Helms.S_GLASS to Look(Color.rgb(12, 13, 15), Color.rgb(6, 14, 24), Color.rgb(60, 64, 70), Color.rgb(220, 240, 255), Color.rgb(0, 200, 255), Color.rgb(0, 200, 255)),
        Helms.S_WORK to Look(Color.rgb(20, 20, 22), Color.rgb(18, 18, 20), Color.rgb(120, 122, 126), Color.rgb(235, 235, 230), Color.rgb(255, 150, 30), Color.rgb(255, 255, 255)),
        Helms.S_LUXURY to Look(Color.rgb(14, 14, 16), Color.rgb(20, 22, 26), Color.rgb(196, 200, 206), Color.rgb(230, 232, 236), Color.rgb(255, 255, 255), Color.rgb(90, 200, 255)),
        Helms.S_WHALER to Look(Color.rgb(18, 19, 21), Color.rgb(246, 246, 242), Color.rgb(200, 204, 210), Color.rgb(20, 40, 80), Color.rgb(230, 60, 30), Color.rgb(20, 60, 120)),
        Helms.S_OPEN to Look(Color.rgb(16, 16, 18), Color.rgb(10, 10, 12), Color.rgb(150, 154, 160), Color.rgb(240, 240, 240), Color.rgb(255, 80, 40), Color.rgb(255, 255, 255)),
        Helms.S_DIGITAL to Look(Color.rgb(10, 10, 12), Color.rgb(16, 6, 6), Color.rgb(70, 20, 20), Color.rgb(255, 230, 220), Color.rgb(255, 40, 30), Color.rgb(255, 50, 40)),
        Helms.S_CLASSIC to Look(Color.rgb(58, 34, 18), Color.rgb(236, 226, 196), Color.rgb(210, 200, 170), Color.rgb(40, 30, 20), Color.rgb(20, 20, 20), Color.rgb(170, 130, 60)),
        Helms.S_TAXI to Look(Color.rgb(18, 16, 14), Color.rgb(232, 226, 210), Color.rgb(200, 200, 196), Color.rgb(30, 26, 22), Color.rgb(200, 40, 30), Color.rgb(200, 160, 60)))

    private fun drawPanel(c: Canvas, W: Float, H: Float, style: Int) {
        val lk = looks[style] ?: looks[Helms.S_STARTER]!!
        val st = state
        c.drawColor(lk.bg)
        // a subtle texture of the panel: carbon for the race boat, wood grain for the topa, a sheen for the rest
        when (style) {
            Helms.S_RACE -> { fill.color = Color.rgb(32, 32, 34); var k = 0; var x = 0f; while (x < W + H) { if (k % 2 == 0) c.drawLine(x, 0f, x - H, H, line.apply { color = Color.rgb(34, 34, 36); strokeWidth = 4f }); x += 6f; k++ } }
            Helms.S_CLASSIC -> { line.strokeWidth = 1.5f; for (k in 0 until 40) { line.color = Color.argb(40, 120, 70, 30); val y = H * k / 40f + sin(k * 1.7f) * 3f; c.drawLine(0f, y, W, y + sin(k * 0.6f) * 6f, line) } }
            else -> { fill.shader = LinearGradient(0f, 0f, 0f, H, Color.argb(30, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, W, H, fill); fill.shader = null }
        }
        val u = min(W, H)
        val spd = st.kmh; val top = max(60f, st.topKmh); val sMax = ceil(top * 1.12f / 20f) * 20f
        val rk = (st.rpm / max(1f, st.rpmMax)).coerceIn(0f, 1.05f)
        fun speedo(x: Float, y: Float, r: Float) = analog(c, lk, x, y, r, spd / sMax, (top * 0.85f) / sMax, "KM/H", "${spd.roundToInt()}", (0..(sMax / 20).toInt()).map { "${it * 20}" }, true)
        fun tacho(x: Float, y: Float, r: Float) = analog(c, lk, x, y, r, rk / 1.05f, 0.86f, "RPM x1000", null, (0..(st.rpmMax / 1000).toInt()).map { "$it" }, true)
        fun fuelG(x: Float, y: Float, r: Float) = analog(c, lk, x, y, r, st.fuel, -0.25f, "FUEL", null, listOf("E", "", "½", "", "F"), false, fuel = true)
        fun tempG(x: Float, y: Float, r: Float) = analog(c, lk, x, y, r, ((st.temp - 40f) / 80f).coerceIn(0f, 1f), 0.75f, "TEMP", null, listOf("C", "", "H"), false)
        when (style) {
            Helms.S_STARTER, Helms.S_SPORT, Helms.S_WHALER -> {
                speedo(W * 0.19f, H * 0.5f, u * 0.36f); tacho(W * 0.81f, H * 0.5f, u * 0.36f)
                fuelG(W * 0.41f, H * 0.74f, u * 0.19f); tempG(W * 0.59f, H * 0.74f, u * 0.19f)
                lamps(c, W * 0.5f, H * 0.2f, u * 0.08f)
            }
            Helms.S_WORK -> {
                speedo(W * 0.2f, H * 0.5f, u * 0.38f); fuelG(W * 0.45f, H * 0.55f, u * 0.24f); tempG(W * 0.88f, H * 0.6f, u * 0.2f)
                lamps(c, W * 0.66f, H * 0.18f, u * 0.08f)
            }
            Helms.S_OPEN -> {
                speedo(W * 0.22f, H * 0.5f, u * 0.32f); tacho(W * 0.43f, H * 0.5f, u * 0.2f); fuelG(W * 0.64f, H * 0.5f, u * 0.2f); tempG(W * 0.88f, H * 0.62f, u * 0.17f)
                lamps(c, W * 0.5f, H * 0.12f, u * 0.07f)
            }
            Helms.S_CLASSIC, Helms.S_TAXI -> {
                if (style == Helms.S_TAXI) {
                    speedo(W * 0.12f, H * 0.5f, u * 0.44f); tacho(W * 0.28f, H * 0.5f, u * 0.44f); fuelG(W * 0.72f, H * 0.5f, u * 0.4f); tempG(W * 0.88f, H * 0.5f, u * 0.4f)
                    lamps(c, W * 0.5f, H * 0.5f, u * 0.14f)
                } else {
                    speedo(W * 0.25f, H * 0.48f, u * 0.3f); tacho(W * 0.56f, H * 0.48f, u * 0.22f); fuelG(W * 0.82f, H * 0.32f, u * 0.15f); tempG(W * 0.82f, H * 0.72f, u * 0.15f)
                    lamps(c, W * 0.42f, H * 0.88f, u * 0.06f)
                }
            }
            Helms.S_RACE -> {
                // the four race dials where the boat's gauges are, the shift lights across the top, a digital speed
                tempG(W * 0.06f, H * 0.56f, u * 0.4f); fuelG(W * 0.27f, H * 0.56f, u * 0.4f); tacho(W * 0.64f, H * 0.56f, u * 0.44f); speedo(W * 0.82f, H * 0.56f, u * 0.44f)
                val n = 10
                for (k in 0 until n) {
                    val on = rk > 0.5f + 0.05f * k
                    val col = if (k < 4) Color.rgb(40, 230, 90) else if (k < 8) Color.rgb(255, 200, 30) else Color.rgb(255, 40, 30)
                    val flash = rk > 0.95f && (System.currentTimeMillis() / 90) % 2 == 0L
                    fill.color = if (on || flash) col else Color.argb(60, Color.red(col), Color.green(col), Color.blue(col))
                    c.drawCircle(W * 0.38f + k * W * 0.022f, H * 0.12f, H * 0.06f, fill)
                }
                screen(c, lk, RectF(W * 0.38f, H * 0.3f, W * 0.52f, H * 0.85f)) { r -> big(c, "${spd.roundToInt()}", r.centerX(), r.centerY() + r.height() * 0.18f, r.height() * 0.5f, lk.accent); small(c, "KM/H", r.centerX(), r.bottom - r.height() * 0.06f, r.height() * 0.16f, lk.ink) }
                lamps(c, W * 0.95f, H * 0.5f, u * 0.12f, vertical = true)
            }
            Helms.S_GLASS, Helms.S_DIGITAL -> {
                val r = if (style == Helms.S_GLASS) RectF(W * 0.04f, H * 0.08f, W * 0.58f, H * 0.92f) else RectF(W * 0.18f, H * 0.06f, W * 0.62f, H * 0.62f)
                screen(c, lk, r) { rr -> mfd(c, lk, rr) }
                if (style == Helms.S_GLASS) { fuelG(W * 0.86f, H * 0.32f, u * 0.2f); tempG(W * 0.86f, H * 0.74f, u * 0.17f) }
                else {
                    fuelG(W * 0.86f, H * 0.6f, u * 0.17f); tempG(W * 0.64f, H * 0.82f, u * 0.13f)
                    // the START / STOP ring printed round the button (core/Helms: the Shadow's)
                    line.color = Color.rgb(200, 200, 200); line.strokeWidth = u * 0.012f
                    c.drawCircle(W * 0.09f, H * 0.89f, u * 0.09f, line)
                    small(c, "START", W * 0.09f, H * 0.89f - u * 0.11f, u * 0.05f, lk.ink); small(c, "STOP", W * 0.09f, H * 0.89f + u * 0.14f, u * 0.05f, lk.ink)
                }
                lamps(c, if (style == Helms.S_GLASS) W * 0.31f else W * 0.40f, if (style == Helms.S_GLASS) H * 0.04f + u * 0.02f else H * 0.72f, u * 0.06f)
            }
            Helms.S_LUXURY -> {
                screen(c, lk, RectF(W * 0.03f, H * 0.1f, W * 0.40f, H * 0.9f)) { rr -> engineScreen(c, lk, rr) }
                screen(c, lk, RectF(W * 0.70f, H * 0.1f, W * 0.97f, H * 0.9f)) { rr -> navScreen(c, lk, rr) }
                fuelG(W * 0.475f, H * 0.32f, u * 0.17f); tempG(W * 0.475f, H * 0.74f, u * 0.15f)
                lamps(c, W * 0.6f, H * 0.12f, u * 0.06f)
            }
        }
    }

    /** a round dial: [f] 0..1 of the sweep, the red from [red] on (negative: the low end, for fuel), its labels round it */
    private fun analog(c: Canvas, lk: Look, x: Float, y: Float, r: Float, f: Float, red: Float, title: String, digits: String?, labels: List<String>, major: Boolean, fuel: Boolean = false) {
        // the bezel and the face
        fill.shader = LinearGradient(x - r, y - r, x + r, y + r, Color.WHITE, lk.rim, Shader.TileMode.CLAMP); c.drawCircle(x, y, r, fill); fill.shader = null
        fill.color = lk.face; c.drawCircle(x, y, r * 0.88f, fill)
        val a0 = 135f; val sw = 270f
        rect.set(x - r * 0.78f, y - r * 0.78f, x + r * 0.78f, y + r * 0.78f)
        line.strokeCap = Paint.Cap.BUTT
        // the red (or the reserve for the fuel)
        line.strokeWidth = r * 0.09f
        if (fuel) {
            line.color = Color.rgb(230, 40, 30); c.drawArc(rect, a0, sw * 0.1f, false, line)
            line.color = Color.rgb(255, 150, 30); c.drawArc(rect, a0 + sw * 0.1f, sw * 0.15f, false, line)
        } else if (red in 0f..1f) { line.color = Color.rgb(220, 40, 30); c.drawArc(rect, a0 + sw * red, sw * (1f - red), false, line) }
        // ticks and numbers
        val n = labels.size - 1
        line.strokeCap = Paint.Cap.ROUND
        for (k in 0..n * (if (major) 2 else 1)) {
            val fr = k / (n * (if (major) 2f else 1f)); val a = Math.toRadians((a0 + sw * fr).toDouble()).toFloat()
            val big = !major || k % 2 == 0
            line.color = lk.ink; line.strokeWidth = r * (if (big) 0.045f else 0.025f)
            val r1 = r * 0.84f; val r2 = r * (if (big) 0.7f else 0.76f)
            c.drawLine(x + cos(a) * r1, y + sin(a) * r1, x + cos(a) * r2, y + sin(a) * r2, line)
            if (big) { val lab = labels[if (major) k / 2 else k]; if (lab.isNotEmpty() && r > 18f) small(c, lab, x + cos(a) * r * 0.55f, y + sin(a) * r * 0.55f + r * 0.06f, r * (if (n > 8) 0.14f else 0.17f), lk.ink) }
        }
        small(c, title, x, y + r * 0.36f, r * 0.13f, lk.ink)
        digits?.let { if (r > 30f) big(c, it, x, y + r * 0.66f, r * 0.24f, lk.ink) }
        // the needle and its cap
        val ff = f.coerceIn(0f, 1.02f)
        val a = Math.toRadians((a0 + sw * ff).toDouble()).toFloat()
        line.color = if (fuel && f < 0.1f) Color.rgb(255, 40, 30) else lk.needle; line.strokeWidth = r * 0.06f
        c.drawLine(x - cos(a) * r * 0.12f, y - sin(a) * r * 0.12f, x + cos(a) * r * 0.8f, y + sin(a) * r * 0.8f, line)
        fill.color = Color.rgb(30, 30, 32); c.drawCircle(x, y, r * 0.1f, fill)
        // the glass: a soft highlight
        fill.shader = RadialGradient(x - r * 0.35f, y - r * 0.45f, r * 0.8f, Color.argb(60, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * 0.88f, fill); fill.shader = null
    }
    private fun small(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int) { txt.textSize = size; txt.color = col; c.drawText(s, x, y, txt) }
    private fun big(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int) { txt.textSize = size; txt.color = col; c.drawText(s, x, y, txt) }
    /** the warning lamps: oil, temperature, battery (the engine off), fuel reserve; lit amber or red */
    private fun lamps(c: Canvas, x: Float, y: Float, r: Float, vertical: Boolean = false) {
        val st = state
        val list = listOf(st.oil to Color.rgb(255, 40, 30), (st.temp > 100f) to Color.rgb(255, 40, 30), (!st.running) to Color.rgb(255, 160, 30),
            (st.fuel < 0.25f) to (if (st.fuel < 0.1f) Color.rgb(255, 40, 30) else Color.rgb(255, 160, 30)))
        val blink = (System.currentTimeMillis() / 300) % 2 == 0L
        for ((i, l) in list.withIndex()) {
            val cx = if (vertical) x else x + (i - 1.5f) * r * 2.6f; val cy = if (vertical) y + (i - 1.5f) * r * 2.6f else y
            val on = l.first && (l.second != Color.rgb(255, 40, 30) || blink || i == 0)
            fill.color = if (on) l.second else Color.rgb(40, 40, 42); c.drawCircle(cx, cy, r, fill)
            if (on) { fill.color = Color.argb(90, Color.red(l.second), Color.green(l.second), Color.blue(l.second)); c.drawCircle(cx, cy, r * 1.5f, fill) }
            small(c, listOf("OIL", "°C", "BAT", "F")[i], cx, cy + r * 0.35f, r * 0.9f, if (on) Color.BLACK else Color.rgb(90, 90, 90))
        }
    }
    private fun screen(c: Canvas, lk: Look, r: RectF, body: (RectF) -> Unit) {
        fill.color = Color.rgb(28, 30, 34); c.drawRoundRect(RectF(r.left - 6f, r.top - 6f, r.right + 6f, r.bottom + 6f), 10f, 10f, fill)
        fill.color = lk.face; c.drawRoundRect(r, 6f, 6f, fill)
        val sv = c.save(); c.clipRect(r); body(r); c.restoreToCount(sv)
        fill.shader = LinearGradient(r.left, r.top, r.right, r.bottom, Color.argb(36, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP); c.drawRect(r, fill); fill.shader = null
    }
    /** a multifunction display: the speed big, the revs as an arc, fuel and temperature bars, the heading */
    private fun mfd(c: Canvas, lk: Look, r: RectF) {
        val st = state; val h = r.height(); val w = r.width()
        big(c, "${st.kmh.roundToInt()}", r.left + w * 0.3f, r.top + h * 0.55f, h * 0.38f, lk.ink)
        small(c, "km/h", r.left + w * 0.3f, r.top + h * 0.72f, h * 0.1f, lk.accent)
        rect.set(r.left + w * 0.06f, r.top + h * 0.1f, r.left + w * 0.54f, r.top + h * 0.1f + w * 0.48f)
        line.strokeWidth = h * 0.05f; line.strokeCap = Paint.Cap.BUTT
        line.color = Color.argb(50, 255, 255, 255); c.drawArc(rect, 160f, 220f, false, line)
        val rk = (st.rpm / max(1f, st.rpmMax)).coerceIn(0f, 1f)
        line.color = if (rk > 0.88f) Color.rgb(255, 50, 40) else lk.accent; c.drawArc(rect, 160f, 220f * rk, false, line)
        small(c, "%.1f x1000".format(st.rpm / 1000f), r.left + w * 0.3f, r.top + h * 0.88f, h * 0.09f, lk.ink)
        // the bars on the right
        fun bar(y: Float, label: String, f: Float, value: String, col: Int) {
            small(c, label, r.left + w * 0.66f, y, h * 0.08f, lk.ink)
            val br = RectF(r.left + w * 0.6f, y + h * 0.03f, r.right - w * 0.06f, y + h * 0.09f)
            fill.color = Color.argb(50, 255, 255, 255); c.drawRect(br, fill)
            fill.color = col; c.drawRect(br.left, br.top, br.left + br.width() * f.coerceIn(0f, 1f), br.bottom, fill)
            small(c, value, br.centerX(), br.bottom + h * 0.08f, h * 0.08f, lk.ink)
        }
        bar(r.top + h * 0.16f, "FUEL", st.fuel, "${st.litres.roundToInt()} L", if (st.fuel < 0.1f) Color.rgb(255, 40, 30) else if (st.fuel < 0.25f) Color.rgb(255, 160, 30) else Color.rgb(60, 210, 120))
        bar(r.top + h * 0.48f, "TEMP", ((st.temp - 40f) / 80f), "${st.temp.roundToInt()}°C", if (st.temp > 100f) Color.rgb(255, 40, 30) else lk.accent)
        val hd = ((90f - Math.toDegrees(st.heading.toDouble()).toFloat()) % 360f + 360f) % 360f
        small(c, "HDG %03d°".format(hd.roundToInt() % 360), r.left + w * 0.8f, r.bottom - h * 0.06f, h * 0.1f, lk.accent)
    }
    private fun engineScreen(c: Canvas, lk: Look, r: RectF) {
        val st = state; val h = r.height(); val w = r.width()
        small(c, "MOTORI", r.centerX(), r.top + h * 0.12f, h * 0.09f, lk.accent)
        val rk = (st.rpm / max(1f, st.rpmMax)).coerceIn(0f, 1f)
        for (e in 0..1) {
            val x = r.left + w * (0.28f + 0.44f * e)
            val br = RectF(x - w * 0.08f, r.top + h * 0.2f, x + w * 0.08f, r.top + h * 0.75f)
            fill.color = Color.argb(50, 255, 255, 255); c.drawRect(br, fill)
            fill.color = if (rk > 0.88f) Color.rgb(255, 50, 40) else lk.accent; c.drawRect(br.left, br.bottom - br.height() * rk, br.right, br.bottom, fill)
            small(c, "${(st.rpm / 10f).roundToInt() * 10}", x, r.top + h * 0.85f, h * 0.08f, lk.ink)
            small(c, if (e == 0) "SX" else "DX", x, r.top + h * 0.95f, h * 0.07f, lk.ink)
        }
    }
    private fun navScreen(c: Canvas, lk: Look, r: RectF) {
        val st = state; val h = r.height(); val w = r.width()
        // a compass rose turned with the boat, the speed and the heading
        val cx = r.centerX(); val cy = r.top + h * 0.42f; val rr = min(w, h) * 0.3f
        line.color = Color.argb(120, 255, 255, 255); line.strokeWidth = 2f; c.drawCircle(cx, cy, rr, line)
        val rot = -Math.toDegrees(st.heading.toDouble()).toFloat() + 90f
        for ((i, lab) in listOf("N", "E", "S", "O").withIndex()) {
            val a = Math.toRadians((rot - 90f + i * 90f).toDouble()).toFloat()
            small(c, lab, cx + cos(a) * rr * 0.78f, cy + sin(a) * rr * 0.78f + rr * 0.08f, rr * 0.25f, if (i == 0) Color.rgb(255, 80, 60) else lk.ink)
        }
        fill.color = lk.accent; path.reset(); path.moveTo(cx, cy - rr * 0.4f); path.lineTo(cx + rr * 0.2f, cy + rr * 0.3f); path.lineTo(cx - rr * 0.2f, cy + rr * 0.3f); path.close(); c.drawPath(path, fill)
        big(c, "${st.kmh.roundToInt()} km/h", cx, r.top + h * 0.88f, h * 0.12f, lk.ink)
    }

    companion object {
        // a unit cube (-0.5..0.5), a unit cylinder along z (radius 0.5, -0.5..0.5), a unit quad (-0.5..0.5 in x, y; its
        // uv with v down along +y)
        private fun v(o: ArrayList<Float>, x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, w: Float) { o.add(x); o.add(y); o.add(z); o.add(nx); o.add(ny); o.add(nz); o.add(u); o.add(w); o.add(-1.3f); o.add(1f); o.add(1f); o.add(1f) }
        fun unitCube(): FloatArray {
            val o = ArrayList<Float>()
            val f = arrayOf(floatArrayOf(1f, 0f, 0f), floatArrayOf(-1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, -1f, 0f), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 0f, -1f))
            for (n in f) {
                val a = if (abs(n[2]) < 0.5f) floatArrayOf(0f, 0f, 1f) else floatArrayOf(1f, 0f, 0f)
                val b = floatArrayOf(n[1] * a[2] - n[2] * a[1], n[2] * a[0] - n[0] * a[2], n[0] * a[1] - n[1] * a[0])
                fun p(s: Float, t: Float) = floatArrayOf(n[0] * 0.5f + a[0] * s + b[0] * t, n[1] * 0.5f + a[1] * s + b[1] * t, n[2] * 0.5f + a[2] * s + b[2] * t)
                val q = arrayOf(p(-0.5f, -0.5f), p(0.5f, -0.5f), p(0.5f, 0.5f), p(-0.5f, 0.5f))
                for (i in intArrayOf(0, 1, 2, 0, 2, 3)) v(o, q[i][0], q[i][1], q[i][2], n[0], n[1], n[2], 0f, 0f)
            }
            return o.toFloatArray()
        }
        fun unitCyl(n: Int): FloatArray {
            val o = ArrayList<Float>()
            for (k in 0 until n) {
                val a0 = 2 * PI.toFloat() * k / n; val a1 = 2 * PI.toFloat() * (k + 1) / n
                val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
                v(o, c0 * 0.5f, s0 * 0.5f, -0.5f, c0, s0, 0f, 0f, 0f); v(o, c1 * 0.5f, s1 * 0.5f, -0.5f, c1, s1, 0f, 0f, 0f); v(o, c1 * 0.5f, s1 * 0.5f, 0.5f, c1, s1, 0f, 0f, 0f)
                v(o, c0 * 0.5f, s0 * 0.5f, -0.5f, c0, s0, 0f, 0f, 0f); v(o, c1 * 0.5f, s1 * 0.5f, 0.5f, c1, s1, 0f, 0f, 0f); v(o, c0 * 0.5f, s0 * 0.5f, 0.5f, c0, s0, 0f, 0f, 0f)
                v(o, 0f, 0f, 0.5f, 0f, 0f, 1f, 0f, 0f); v(o, c0 * 0.5f, s0 * 0.5f, 0.5f, 0f, 0f, 1f, 0f, 0f); v(o, c1 * 0.5f, s1 * 0.5f, 0.5f, 0f, 0f, 1f, 0f, 0f)
                v(o, 0f, 0f, -0.5f, 0f, 0f, -1f, 0f, 0f); v(o, c1 * 0.5f, s1 * 0.5f, -0.5f, 0f, 0f, -1f, 0f, 0f); v(o, c0 * 0.5f, s0 * 0.5f, -0.5f, 0f, 0f, -1f, 0f, 0f)
            }
            return o.toFloatArray()
        }
        fun unitQuad(): FloatArray {
            val o = ArrayList<Float>()
            val q = arrayOf(floatArrayOf(-0.5f, -0.5f, 0f, 0f), floatArrayOf(0.5f, -0.5f, 1f, 0f), floatArrayOf(0.5f, 0.5f, 1f, 1f), floatArrayOf(-0.5f, 0.5f, 0f, 1f))
            for (i in intArrayOf(0, 1, 2, 0, 2, 3)) v(o, q[i][0], q[i][1], 0f, 0f, 0f, 1f, q[i][2], q[i][3])
            return o.toFloatArray()
        }
        private const val VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=1) in vec3 aNrm; layout(location=2) in vec2 aUv;
uniform mat4 uVP; uniform mat4 uModel;
out vec3 vN; out vec2 vUv;
void main() { vec4 w = uModel * vec4(aPos, 1.0); gl_Position = uVP * w; vN = normalize(mat3(uModel) * aNrm); vUv = aUv; }
"""
        private const val FS = """#version 300 es
precision mediump float;
in vec3 vN; in vec2 vUv;
uniform vec3 uCol; uniform vec3 uSunDir; uniform vec3 uSunCol; uniform vec3 uSky; uniform float uTex; uniform float uGlow;
uniform sampler2D uT;
out vec4 o;
void main() {
    vec3 n = normalize(vN);
    float d = abs(dot(n, normalize(uSunDir)));
    vec3 light = uSky * 0.9 + uSunCol * d * 0.8;
    if (uTex > 0.5) {
        // the instruments are backlit: never darker than the glow, lit by the day on top
        vec3 t = texture(uT, vUv).rgb;
        o = vec4(t * max(light, vec3(uGlow)), 1.0);
    } else o = vec4(uCol * light, 1.0);
}
"""
    }
}
