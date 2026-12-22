// The scanner's picture: what stands on its glass (painted on a worker, a dozen times a second, only while you sit in front of
// it), the glass itself with its reflections and fingerprints, the three status lamps, the photographs. What it knows and
// does is core/Telelaser's; the case, the hinge and the button are meshes (render/PoliceScene draws them).
package com.blazebaal.venice.render

import android.content.Context
import android.graphics.*
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import java.util.concurrent.Executors
import kotlin.math.*

class TelelaserArt(private val ctx: Context) {
    private val W = 960; private val H = 600
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "telelaser").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private var back: Bitmap? = null; private var front: Bitmap? = null
    @Volatile private var busy = false; @Volatile private var fresh = false
    private var tex = 0; private var prog: Program? = null; private var quad: DynMesh? = null; private var made = false; private var wait = 0f; private var time = 0f
    /** the scope's last picture (a texture), shown while the eyes come out of it; 0: none */
    var feed = 0

    fun lost() { feed = 0; tex = 0; prog = null; quad = null; made = false }
    fun release() { if (tex != 0) glDeleteTextures(1, intArrayOf(tex), 0); lost() }
    fun shutdown() { release(); worker.shutdownNow() }

    /** everything one picture needs, taken on the GL thread */
    private class Look(val t: Float, val time: Float, val clock: String, val ready: Boolean, val heading: Float, val water: String)
    /** a frame of time; asks for a new picture when the last one is done */
    fun update(dt: Float, seen: Boolean, clock: String, heading: Float, water: String) {
        time += dt; wait -= dt
        val s = Telelaser; if (!s.open || s.t < Telelaser.T_DOWN - 0.1f || !seen || busy || fresh || wait > 0f || feed != 0) return
        wait = 0.07f; busy = true; val k = Look(s.t, time, clock, s.ready, heading, water)
        worker.execute { try { if (back == null) back = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); paint(Canvas(back!!), k); fresh = true } catch (e: Throwable) { android.util.Log.e("Venice", "telelaser picture", e) } finally { busy = false } }
    }

    // ---------------------------------------------------------------- on the GPU
    private val m = FloatArray(12); private val a = FloatArray(3); private val v = FloatArray(6 * 4 * 8)
    /** the glass and the lamps; [vp], [me] the camera's and the boat's matrices, [k] the scale of light when the target isn't HDR */
    fun draw(vp: FloatArray, me: FloatArray, cam: FloatArray, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, k: Float, night: Float, aspect: Float) {
        val s = Telelaser; if (!s.shown) return
        val p = prog ?: Program(VS, FS, "telelaser").also { prog = it }
        if (tex == 0) { val t = IntArray(1); glGenTextures(1, t, 0); tex = t[0]; glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, tex); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE) }
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, tex)
        if (fresh) { val b = back!!; if (!made) { android.opengl.GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0); made = true } else android.opengl.GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, b); fresh = false }
        s.pose(true, m); var o = 0
        fun corner(u: Float, w: Float, out: Float, kind: Float) { s.point(u, w, m, a, out); for (i in 0..2) v[o++] = a[i]; v[o++] = u; v[o++] = w; v[o++] = kind }
        fun face(u0: Float, v0: Float, u1: Float, v1: Float, out: Float, kind: Float) { corner(u0, v0, out, kind); corner(u1, v0, out, kind); corner(u1, v1, out, kind); corner(u0, v0, out, kind); corner(u1, v1, out, kind); corner(u0, v1, out, kind) }
        face(0f, 0f, 1f, 1f, 0f, 0f)
        // the lamps on the case: green running, amber while it measures or finds a speeder, red for a stolen boat
        val run = s.open && s.t > Telelaser.T_LIT; val blink = (time * 3f) % 1f < 0.55f
        val on = floatArrayOf(if (run) 1f else 0f, if (s.ready && blink) 1f else 0f, if (Scope.stolen && Scope.active && blink) 1f else 0f)
        for (i in 0..2) { val u = 1.0855f + 0.0278f * i; val r = 0.0075f; face(u - r, 0.0165f - r * 1.6f, u + r, 0.0165f + r * 1.6f, 0.0062f, 1f + i + on[i] * 0.5f) }
        if (feed != 0) glBindTexture(GL_TEXTURE_2D, feed)
        val q = quad ?: DynMesh(6, intArrayOf(3, 2, 1), 24 * 6).also { quad = it }; q.upload(v, o)
        p.use(); p.mat4("uVP", vp); p.mat4("uModel", me); p.i("uTex", 0); p.vec3("uCam", cam[0], cam[1], cam[2]); p.vec3("uSun", sun); p.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); p.vec3("uSky", sky[0], sky[1], sky[2])
        val n = floatArrayOf(-m[0], -m[1], -m[2]); p.vec3("uN", me[0] * n[0] + me[4] * n[1] + me[8] * n[2], me[1] * n[0] + me[5] * n[1] + me[9] * n[2], me[2] * n[0] + me[6] * n[1] + me[10] * n[2])
        p.f("uFeed", if (feed != 0) (W.toFloat() / H) / aspect else 0f); p.f("uOn", if (made || feed != 0) s.glow * BRIGHT[s.brightness] * (1f - 0.55f * night) else 0f); p.f("uK", k); p.f("uTime", time); p.f("uFlash", exp(-s.shutter * 7f))
        glEnable(GL_DEPTH_TEST); glDisable(GL_BLEND); glDisable(GL_CULL_FACE); q.draw(GL_TRIANGLES)
        glBindTexture(GL_TEXTURE_2D, 0)
    }

    // ---------------------------------------------------------------- the display
    private val f = Paint(Paint.ANTI_ALIAS_FLAG); private val l = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }; private val tx = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bold = Typeface.create("sans-serif-condensed", Typeface.BOLD); private val reg = Typeface.create("sans-serif-condensed", Typeface.NORMAL); private val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); private val bmpP = Paint(Paint.FILTER_BITMAP_FLAG)
    private fun Canvas.say(t: String, x: Float, y: Float, size: Float, col: Int, face: Typeface = bold, right: Boolean = false, mid: Boolean = false, sp: Float = 0.04f, k: Float = 1f, most: Float = 9999f) {
        tx.typeface = face; tx.textSize = size; tx.letterSpacing = sp; tx.color = col; tx.alpha = (Color.alpha(col) * k.coerceIn(0f, 1f)).toInt(); tx.textAlign = if (right) Paint.Align.RIGHT else if (mid) Paint.Align.CENTER else Paint.Align.LEFT
        tx.textScaleX = 1f; val w = tx.measureText(t); if (w > most) tx.textScaleX = most / w; drawText(t, x, y, tx)
    }
    private fun a(col: Int, k: Float) = Color.argb((255 * k.coerceIn(0f, 1f)).toInt(), Color.red(col), Color.green(col), Color.blue(col))
    private fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return 1f - (1f - c).pow(3) }
    private fun it(v: Float, d: Int = 1) = String.format(java.util.Locale.ITALY, "%.${d}f", v)

    private fun paint(c: Canvas, k: Look) {
        c.drawColor(BG)
        if (!k.ready) { boot(c, k); if (k.t < Telelaser.T_CHECK) return }
        val e = if (k.ready) 9f else (k.t - Telelaser.T_CHECK) / (Telelaser.T_READY - Telelaser.T_CHECK) * 1.6f          // the parts of the page come in one after the other
        fun part(i: Int) = ease((e - i * 0.12f) / 0.6f)
        // ---- the head
        val h = part(0); c.save(); c.translate(0f, (h - 1f) * 50f)
        c.say("POLIZIA LOCALE", 24f, 33f, 25f, ICE, k = h); val hx = 24f + tx.measureText("POLIZIA LOCALE"); c.say("|", hx + 14f, 32f, 23f, DIM, k = h); c.say("VENEZIA", hx + 34f, 33f, 25f, ICE, reg, k = h, sp = 0.14f)
        c.say(k.clock, 936f, 33f, 25f, ICE, mono, right = true, sp = 0f, k = h); f.color = a(if ((k.time * 1.2f) % 1f < 0.6f) RED else DIM, h); c.drawCircle(762f, 25f, 6f, f); c.say("LIVE", 776f, 33f, 21f, ICE, k = h, sp = 0.1f); c.restore()
        l.strokeWidth = 1.6f; l.color = a(LINE, h); c.drawLine(24f, 48f, 24f + 912f * h, 48f, l)
        c.say("TELELASER MARINO", 24f, 78f, 20f, CYAN, sp = 0.12f, k = part(1)); c.say("${k.water.uppercase()}   ·   PRUA ${String.format("%03d", ((90f - Math.toDegrees(k.heading.toDouble()).toFloat()) % 360f + 360f).toInt() % 360)}°", 936f, 78f, 18f, DIM, right = true, k = part(1), sp = 0.08f)
        // the camera's page, about to open: a grid, the brackets, the cross
        val p = part(2); val x0 = 24f; val y0 = 92f; val x1 = 936f; val y1 = 560f; val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2; c.save(); c.clipRect(x0, y0, x0 + (x1 - x0) * p, y1); f.color = Color.rgb(8, 13, 19); c.drawRect(x0, y0, x1, y1, f)
        val off = (k.time * 14f) % 38f; l.strokeWidth = 1f; l.color = Color.argb(70, 90, 130, 165); var g = x0 - 38f + off; while (g < x1) { c.drawLine(g, y0, g, y1, l); g += 38f }; g = y0 - 38f + off * 0.5f; while (g < y1) { c.drawLine(x0, g, x1, g, l); g += 38f }
        val z = 8f * sin(k.time * 2.4f); l.color = ICE; l.strokeWidth = 4f; for (i in intArrayOf(-1, 1)) for (j in intArrayOf(-1, 1)) { val hw = 380f + z; val hh = 190f + z * 0.6f; c.drawLine(cx + i * hw, cy + j * hh, cx + i * (hw - 54f), cy + j * hh, l); c.drawLine(cx + i * hw, cy + j * hh, cx + i * hw, cy + j * (hh - 54f), l) }
        l.strokeWidth = 2f; c.drawCircle(cx, cy, 14f, l); for (i in intArrayOf(-1, 1)) { c.drawLine(cx + i * 8f, cy, cx + i * 34f, cy, l); c.drawLine(cx, cy + i * 8f, cx, cy + i * 34f, l) }
        c.say("OTTICA IN APERTURA", cx, cy + 92f, 28f, ICE, mid = true, sp = 0.14f); c.restore(); l.color = a(LINE, p); l.strokeWidth = 2f; c.drawRect(x0, y0, x1, y1, l)
    }

    /** backlight, the emblem, the checks */
    private fun boot(c: Canvas, k: Look) {
        val t = k.t
        if (t < Telelaser.T_LIGHT) { f.color = a(Color.rgb(20, 34, 48), (t - Telelaser.T_DOWN) / 0.3f); c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), f); return }
        if (t < Telelaser.T_CHECK) {
            val z = ease((t - Telelaser.T_LIGHT) / 0.35f); val up = ease((t - Telelaser.T_EMBLEM) / 0.25f)
            // a plain shield with the lagoon's waves: nobody's real badge
            c.save(); c.translate(W / 2f, 250f - 70f * up); val s = (0.82f + 0.18f * z) * (1f - 0.35f * up); c.scale(s, s)
            val p = Path(); p.moveTo(0f, -112f); p.cubicTo(34f, -92f, 66f, -90f, 92f, -92f); p.cubicTo(96f, 10f, 66f, 78f, 0f, 116f); p.cubicTo(-66f, 78f, -96f, 10f, -92f, -92f); p.cubicTo(-66f, -90f, -34f, -92f, 0f, -112f); p.close()
            f.color = a(Color.rgb(14, 48, 110), z); c.drawPath(p, f); l.color = a(ICE, z); l.strokeWidth = 5f; c.drawPath(p, l); c.save(); c.clipPath(p)
            for (i in 0..3) { val w = Path(); w.moveTo(-110f, -8f + i * 26f); var x = -110f; while (x < 110f) { w.rQuadTo(11f, -13f, 22f, 0f); w.rQuadTo(11f, 13f, 22f, 0f); x += 44f }; l.color = a(if (i == 0) Color.WHITE else CYAN, z * (1f - i * 0.2f)); l.strokeWidth = 5f; c.drawPath(w, l) }; c.restore()
            c.say("112", 0f, -34f, 44f, Color.WHITE, mid = true, k = z); c.restore()
            c.say("POLIZIA LOCALE", W / 2f, 428f - 126f * up, 44f - 8f * up, ICE, mid = true, k = z, sp = 0.18f); c.say("VENEZIA", W / 2f, 466f - 132f * up, 24f, CYAN, reg, mid = true, k = z, sp = 0.5f)
            if (t > Telelaser.T_EMBLEM) { val r = t - Telelaser.T_EMBLEM; val L = listOf("SORGENTE LASER 905 nm", "OTTICA E ZOOM", "GPS / BUSSOLA", "ANAGRAFE NATANTI", "CALIBRAZIONE")
                for ((i, n) in L.withIndex()) { val q = r - i * 0.075f; if (q < 0f) continue; val y = 388f + i * 31f; c.say(n, 250f, y, 21f, DIM, mono, sp = 0f); val ok = q > 0.10f; c.say(if (ok) "OK" else "...", 710f, y, 21f, if (ok) GREEN else AMBER, mono, right = true, sp = 0f) }
                f.color = LINE; c.drawRect(250f, 552f, 710f, 556f, f); f.color = CYAN; c.drawRect(250f, 552f, 250f + 460f * (r / 0.5f).coerceIn(0f, 1f), 556f, f) }
        }
    }

    companion object {
        private val BRIGHT = floatArrayOf(0.30f, 0.62f, 1.05f, 1.6f, 2.3f)
        val BG = Color.rgb(4, 7, 11); val ICE = Color.rgb(222, 236, 247); val DIM = Color.rgb(124, 146, 166); val LINE = Color.rgb(44, 60, 76); val CYAN = Color.rgb(94, 204, 255); val AMBER = Color.rgb(255, 178, 62); val RED = Color.rgb(255, 58, 48); val GREEN = Color.rgb(66, 226, 132)
        private const val VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=1) in vec2 aUv; layout(location=2) in float aKind;
uniform mat4 uVP; uniform mat4 uModel; out vec2 vUv; out vec3 vW; flat out float vKind;
void main() { vec4 w = uModel * vec4(aPos, 1.0); vW = w.xyz; vUv = aUv; vKind = aKind; gl_Position = uVP * w; }
"""
        private const val FS = """#version 300 es
precision highp float;
in vec2 vUv; in vec3 vW; flat in float vKind; uniform sampler2D uTex; uniform vec3 uCam; uniform vec3 uN; uniform vec3 uSun; uniform vec3 uSunCol; uniform vec3 uSky;
uniform float uOn; uniform float uFeed; uniform float uK; uniform float uTime; uniform float uFlash; out vec4 o;
float h(vec2 p) { return fract(sin(dot(p, vec2(41.3, 289.1))) * 43758.5); }
float n(vec2 p) { vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f); return mix(mix(h(i), h(i + vec2(1, 0)), f.x), mix(h(i + vec2(0, 1)), h(i + vec2(1, 1)), f.x), f.y); }
// a finger's print: ridges in a small oval
float print(vec2 p, vec2 c, float a) { p -= c; p = vec2(p.x * cos(a) - p.y * sin(a), p.x * sin(a) + p.y * cos(a)); float r = length(p * vec2(1.0, 0.72)); return smoothstep(0.050, 0.030, r) * (0.45 + 0.55 * sin(r * 620.0 + 2.5 * sin(p.x * 90.0))); }
void main() {
    if (vKind > 0.5) {
        float on = fract(vKind) > 0.25 ? 1.0 : 0.0; float i = floor(vKind); vec3 c = i < 1.5 ? vec3(0.05, 1.0, 0.25) : (i < 2.5 ? vec3(1.0, 0.45, 0.02) : vec3(1.0, 0.03, 0.02));
        o = vec4(c * mix(0.05, 2.4, on) * uK, 1.0); return;
    }
    vec3 v = normalize(uCam - vW); vec3 nn = normalize(uN); float c = max(dot(nn, v), 0.0); float fr = 0.03 + 0.55 * pow(1.0 - c, 5.0);
    vec3 col = pow(texture(uTex, uFeed > 0.0 ? vec2(vUv.x, 0.5 - (vUv.y - 0.5) / uFeed) : vUv).rgb, vec3(2.2)) * (uFeed > 0.0 && abs(vUv.y - 0.5) > 0.5 * uFeed ? 0.0 : 1.0); float edge = smoothstep(0.0, 0.03, min(min(vUv.x, 1.0 - vUv.x), min(vUv.y, 1.0 - vUv.y)));
    col = (col * 1.35 + vec3(0.0016, 0.0024, 0.0034)) * uOn * (0.94 + 0.06 * edge) * (0.985 + 0.015 * sin(vUv.y * 1885.0));
    // the windows behind you in the glass, and the smudges they show
    vec3 r = reflect(-v, nn); float win = smoothstep(0.04, 0.16, r.z) * (1.0 - smoothstep(0.30, 0.46, r.z)) * (0.55 + 0.45 * smoothstep(0.2, 0.3, fract(atan(r.y, r.x) * 1.9 + 0.1)));
    vec2 q = vUv * vec2(1.6, 1.0); float dirt = 0.5 * n(q * 9.0) * n(q * 3.0 + 7.0) + print(q, vec2(1.36, 0.86), 0.4) + 0.8 * print(q, vec2(1.18, 0.90), -0.3) + 0.7 * print(q, vec2(0.30, 0.91), 0.2) + 0.5 * print(q, vec2(0.74, 0.44), 0.9);
    vec3 sky = uSky * (0.35 + 0.65 * win); col += sky * fr * (1.0 + dirt * 1.1) * uK + sky * 0.010 * dirt * uK;
    col += uSunCol * pow(max(dot(r, normalize(uSun)), 0.0), 500.0) * 0.5 * uK;
    o = vec4(col + vec3(0.6) * uFlash * uOn * 0.3, 1.0);
}
"""
    }
}
