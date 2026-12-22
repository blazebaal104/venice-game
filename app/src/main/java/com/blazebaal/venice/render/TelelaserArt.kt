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
    private val wires = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()
    /** photographs by their number */
    val photos = java.util.concurrent.ConcurrentHashMap<Int, Bitmap>()

    fun lost() { tex = 0; prog = null; quad = null; made = false }
    fun release() { if (tex != 0) glDeleteTextures(1, intArrayOf(tex), 0); lost(); photos.clear() }
    fun shutdown() { release(); worker.shutdownNow() }

    /** everything one picture needs, taken on the GL thread */
    private class Look(val t: Float, val time: Float, val clock: String, val ready: Boolean, val state: Telelaser.State, val q: Telelaser.Target?, val kmh: Float, val over: Float, val settled: Boolean, val build: Float, val signal: Int, val known: Boolean,
                       val verify: Float, val verified: Boolean, val archive: Boolean, val shots: List<Telelaser.Shot>, val shutter: Float, val heading: Float, val water: String, val canStop: Boolean, val stopping: String, val hint: Int)
    /** a frame of time; asks for a new picture when the last one is done. [hint]: 0 nothing, 1 the check button was just pressed .. */
    fun update(dt: Float, seen: Boolean, clock: String, heading: Float, water: String, canStop: Boolean, stopping: String) {
        time += dt; wait -= dt
        val s = Telelaser; if (!s.open || s.t < Telelaser.T_DOWN - 0.1f || !seen || busy || fresh || wait > 0f) return
        wait = 0.07f; busy = true
        val k = Look(s.t, time, clock, s.ready, s.state, s.target, s.reading(time), s.over, s.held > Telelaser.SETTLE, s.build, s.signal, s.identified, s.verify, s.verified, s.archive, ArrayList(s.shots), s.shutter, heading, water, canStop, stopping, 0)
        worker.execute { try { if (back == null) back = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); paint(Canvas(back!!), k); fresh = true } catch (e: Throwable) { android.util.Log.e("Venice", "telelaser picture", e) } finally { busy = false } }
    }

    // ---------------------------------------------------------------- on the GPU
    private val m = FloatArray(12); private val a = FloatArray(3); private val v = FloatArray(6 * 4 * 8)
    /** the glass and the lamps; [vp], [me] the camera's and the boat's matrices, [k] the scale of light when the target isn't HDR */
    fun draw(vp: FloatArray, me: FloatArray, cam: FloatArray, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, k: Float, night: Float) {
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
        val st = s.state; val run = s.open && s.t > Telelaser.T_LIT; val blink = (time * 3f) % 1f < 0.55f
        val on = floatArrayOf(if (run) 1f else 0f, if (s.ready && (st == Telelaser.State.SPEEDING || st == Telelaser.State.ACQUIRE && blink)) 1f else 0f, if (s.ready && st == Telelaser.State.STOLEN && blink) 1f else 0f)
        for (i in 0..2) { val u = 1.0855f + 0.0278f * i; val r = 0.0075f; face(u - r, 0.0165f - r * 1.6f, u + r, 0.0165f + r * 1.6f, 0.0062f, 1f + i + on[i] * 0.5f) }
        val q = quad ?: DynMesh(6, intArrayOf(3, 2, 1), 24 * 6).also { quad = it }; q.upload(v, o)
        p.use(); p.mat4("uVP", vp); p.mat4("uModel", me); p.i("uTex", 0); p.vec3("uCam", cam[0], cam[1], cam[2]); p.vec3("uSun", sun); p.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); p.vec3("uSky", sky[0], sky[1], sky[2])
        val n = floatArrayOf(-m[0], -m[1], -m[2]); p.vec3("uN", me[0] * n[0] + me[4] * n[1] + me[8] * n[2], me[1] * n[0] + me[5] * n[1] + me[9] * n[2], me[2] * n[0] + me[6] * n[1] + me[10] * n[2])
        p.f("uOn", if (made) s.glow * BRIGHT[s.brightness] * (1f - 0.55f * night) else 0f); p.f("uK", k); p.f("uTime", time); p.f("uFlash", exp(-s.shutter * 7f))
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
        if (k.archive) { archive(c, k); return }
        val q = k.q; val mainCol = when (k.state) { Telelaser.State.STOLEN -> RED; Telelaser.State.SPEEDING -> AMBER; Telelaser.State.CLEAN -> GREEN; else -> ICE }
        c.say("TELELASER MARINO", 24f, 78f, 20f, CYAN, sp = 0.12f, k = part(1)); c.say("${(q?.water ?: k.water).uppercase()}   ·   PRUA ${String.format("%03d", ((90f - Math.toDegrees(k.heading.toDouble()).toFloat()) % 360f + 360f).toInt() % 360)}°", 936f, 78f, 18f, DIM, right = true, k = part(1), sp = 0.08f)
        view(c, k, part(2), mainCol)
        // ---- the figures
        val g = part(3); c.save(); c.translate((1f - g) * 90f, 0f); val x = 594f
        c.say("VELOCITÀ", x, 112f, 18f, DIM, sp = 0.14f, k = g)
        val dig = if (q == null) "--.-" else it(k.kmh); c.say(dig, x + 214f, 186f, 82f, if (q == null) LINE else if (k.settled) mainCol else a(ICE, 0.7f + 0.3f * sin(k.time * 40f)), mono, right = true, sp = -0.05f, k = g, most = 212f); c.say("km/h", x + 226f, 186f, 26f, DIM, k = g)
        // how it compares with the limit: a bar with the limit's mark, filled by the boat's speed
        val bw = 340f; val top = max(30f, (q?.limit ?: 20) * 2.4f); f.color = a(LINE, g); c.drawRoundRect(x, 206f, x + bw, 218f, 6f, 6f, f)
        if (q != null) { val fw = (k.kmh / top).coerceIn(0f, 1f) * bw; val lx = q.limit / top * bw; f.color = a(ICE, 0.85f * g); c.drawRoundRect(x, 206f, x + min(fw, lx), 218f, 6f, 6f, f); if (fw > lx) { f.color = a(mainCol, (0.65f + 0.35f * sin(k.time * 7f)) * g); c.drawRoundRect(x + lx, 206f, x + fw, 218f, 6f, 6f, f) }
            f.color = a(Color.WHITE, g); c.drawRect(x + lx - 1.5f, 199f, x + lx + 1.5f, 225f, f) }
        fun row(y: Float, n: String, t: String, col: Int = ICE) { c.say(n, x, y, 20f, DIM, sp = 0.1f, k = g); c.say(t, x + bw, y, 27f, col, mono, right = true, sp = -0.02f, k = g); l.color = a(LINE, 0.6f * g); l.strokeWidth = 1f; c.drawLine(x, y + 11f, x + bw, y + 11f, l) }
        row(258f, "LIMITE", if (q == null) "--" else "${q.limit} km/h"); row(300f, "ECCESSO", if (q == null || !k.settled) "--" else if (q.kmh > q.limit) "+${it(q.kmh - q.limit)}" else "0", if (k.over > 0f) mainCol else ICE); row(342f, "DISTANZA", if (q == null) "--" else "${it(q.dist)} m"); row(384f, "SEGNALE", if (q == null) "--" else "${k.signal}%", if (q != null && k.signal < 45) AMBER else ICE)
        for (i in 0..5) { f.color = a(if (q != null && k.signal > i * 16) CYAN else LINE, g); c.drawRect(x + 128f + i * 9f, 383f - 4f - i * 3f, x + 134f + i * 9f, 383f, f) }
        c.restore()
        data(c, k, part(4), mainCol); band(c, k, part(5)); buttons(c, k, part(6))
        if (k.state == Telelaser.State.STOLEN) { val z = 0.35f + 0.65f * abs(sin(k.time * 4f)); for (i in 0..5) { l.color = a(RED, z * (1f - i / 6f)); l.strokeWidth = 4f; val d = 2f + i * 4f; c.drawRect(d, d, W - d, H - d, l) } }
        if (k.shutter < 0.35f) { f.color = a(Color.WHITE, (1f - k.shutter / 0.35f) * 0.75f); c.drawRect(24f, 92f, 562f, 404f, f) }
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

    /** the picture: a grid while it looks, then the boat in wires */
    private fun view(c: Canvas, k: Look, p: Float, col: Int) {
        val x0 = 24f; val y0 = 92f; val x1 = 562f; val y1 = 404f; val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2; val q = k.q
        c.save(); c.clipRect(x0, y0, x0 + (x1 - x0) * p, y1); f.color = Color.rgb(8, 13, 19); c.drawRect(x0, y0, x1, y1, f)
        val off = (k.time * (if (q == null) 14f else 5f)) % 32f; l.strokeWidth = 1f; l.color = Color.argb(if (q == null) 70 else 34, 90, 130, 165); var g = x0 - 32f + off; while (g < x1) { c.drawLine(g, y0, g, y1, l); g += 32f }; g = y0 - 32f + off * 0.5f; while (g < y1) { c.drawLine(x0, g, x1, g, l); g += 32f }
        if (q == null) {
            val s = (k.time * 0.45f) % 1f; val sx = x0 + (x1 - x0) * s; f.shader = LinearGradient(sx - 90f, 0f, sx, 0f, a(CYAN, 0f), a(CYAN, 0.22f), Shader.TileMode.CLAMP); c.drawRect(sx - 90f, y0, sx, y1, f); f.shader = null
            val n = "...".take(1 + ((k.time * 2.2f).toInt() % 3)); c.say("RICERCA NATANTE", cx, cy + 64f, 27f, ICE, mid = true, sp = 0.12f); val rw = tx.measureText("RICERCA NATANTE") / 2f; c.say(n, cx + rw + 4f, cy + 64f, 27f, ICE); c.say("inquadra una barca o toccala sull'acqua", cx, cy + 94f, 17f, DIM, reg, mid = true)
        } else wire(c, k, cx, cy, col)
        // the brackets: wide and breathing while it looks, shut round the boat when it has it
        val u = if (q == null) 0f else ease(k.build * 3.2f); val hw = 236f - 34f * u + (if (q == null) 8f * sin(k.time * 2.4f) else 0f); val hh = 134f - 22f * u + (if (q == null) 5f * sin(k.time * 2.4f) else 0f); val s = 40f
        l.color = if (q == null) DIM else col; l.strokeWidth = 4f; for (i in intArrayOf(-1, 1)) for (j in intArrayOf(-1, 1)) { c.drawLine(cx + i * hw, cy + j * hh, cx + i * (hw - s), cy + j * hh, l); c.drawLine(cx + i * hw, cy + j * hh, cx + i * hw, cy + j * (hh - s), l) }
        l.strokeWidth = 1.6f; l.color = a(ICE, 0.75f); c.drawCircle(cx, cy, 9f, l); for (i in intArrayOf(-1, 1)) { c.drawLine(cx + i * 5f, cy, cx + i * 20f, cy, l); c.drawLine(cx, cy + i * 5f, cx, cy + i * 20f, l) }
        if (q != null) { c.say(if (!q.seen) "SEGNALE COPERTO" else if (!k.settled) "ACQUISIZIONE" else "BERSAGLIO AGGANCIATO", x0 + 14f, y0 + 26f, 17f, if (!q.seen) AMBER else if (k.settled) col else ICE, sp = 0.1f); c.say("ZOOM ${it(max(1f, q.dist / 18f))}x", x1 - 14f, y0 + 26f, 17f, DIM, mono, right = true, sp = 0f); c.say("LUNGH. ${it(q.lengthM)} m", x1 - 14f, y1 - 14f, 17f, DIM, mono, right = true, sp = 0f)
            if (k.shots.isNotEmpty() && k.shutter < 4f) { c.say("● FOTO N. ${String.format("%03d", k.shots[0].n)} SALVATA", x0 + 14f, y1 - 14f, 17f, AMBER, sp = 0.08f) } }
        c.restore(); l.color = a(LINE, p); l.strokeWidth = 2f; c.drawRect(x0, y0, x1, y1, l)
    }
    private val seg = Array(3) { FloatArray(6000) }; private val cnt = IntArray(3)
    private fun wire(c: Canvas, k: Look, cx: Float, cy: Float, col: Int) {
        val w = model(k.q!!.model); val yaw = -2.2f + k.time * 0.38f; val pi = 0.36f; val cs = cos(yaw); val sn = sin(yaw); val cp = cos(pi); val sp = sin(pi); val size = 455f; cnt.fill(0)
        val front = -0.52f + 1.06f * k.build; var i = 0; var glow = 0
        while (i + 5 < w.size) {
            // built from the stern forward: what the beam hasn't passed isn't there yet
            val far = max(w[i], w[i + 3]); if (far > front) { i += 6; continue }
            fun X(o: Int): Float { val a = w[o] * cs - w[o + 1] * sn; val b = w[o] * sn + w[o + 1] * cs; val d = 2.6f + b * cp - w[o + 2] * sp; px = cx + a * size * 2.6f / d; py = cy - (w[o + 2] * cp + b * sp) * size * 2.6f / d + 8f; return d }
            val d0 = X(i); val ax = px; val ay = py; val d1 = X(i + 3); val b = if (k.build < 1f && front - far < 0.05f) 2 else if ((d0 + d1) * 0.5f < 2.6f) 1 else 0; val n = cnt[b]
            if (n + 4 <= 6000) { val s = seg[b]; s[n] = ax; s[n + 1] = ay; s[n + 2] = px; s[n + 3] = py; cnt[b] = n + 4 }; i += 6; glow++
        }
        val main = if (k.settled && k.state != Telelaser.State.ACQUIRE) blend(Color.WHITE, col, 0.35f) else Color.WHITE
        l.strokeCap = Paint.Cap.ROUND; l.strokeWidth = 1.1f; l.color = a(main, 0.30f); c.drawLines(seg[0], 0, cnt[0], l); l.strokeWidth = 3.6f; l.color = a(CYAN, 0.14f); c.drawLines(seg[1], 0, cnt[1], l); l.strokeWidth = 1.5f; l.color = a(main, 0.92f); c.drawLines(seg[1], 0, cnt[1], l); l.strokeWidth = 3f; l.color = CYAN; c.drawLines(seg[2], 0, cnt[2], l); l.strokeCap = Paint.Cap.BUTT
        // the water round it
        for (j in 1..3) { l.strokeWidth = 1f; l.color = a(CYAN, 0.20f / j); val r = 215f + 26f * j + 8f * ((k.time * 0.5f) % 1f); c.drawOval(cx - r, cy + 42f - r * 0.35f, cx + r, cy + 42f + r * 0.35f, l) }
    }
    private var px = 0f; private var py = 0f
    private fun blend(a: Int, b: Int, k: Float) = Color.rgb((Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt())
    /** the wires of one of the city's boats, made from its own hull and deck, once */
    private fun model(name: String): FloatArray = wires.getOrPut(name) {
        fun read(n: String) = try { FleetBake.readMesh(ctx.assets.open("boats/parts/$n.mesh")) } catch (e: Exception) { null }
        val a = read("hull_$name"); val b = if (name.isEmpty()) null else read("deck_$name")
        if (a == null) (read("hull_barchino")?.let { Telelaser.wire(it, STRIDE) } ?: FloatArray(0)) else Telelaser.wire(if (b != null) a + b else a, STRIDE)
    }

    private fun data(c: Canvas, k: Look, p: Float, col: Int) {
        val q = k.q; c.save(); c.translate(0f, (1f - p) * 40f)
        fun cell(x: Float, y: Float, n: String, t: String, tc: Int = ICE, w: Float = 260f) { c.say(n, x, y, 19f, DIM, sp = 0.1f, k = p); c.say(t, x + 118f, y, 24f, tc, k = p, most = w) }
        val known = q?.plate != null && k.known
        cell(24f, 438f, "TARGA", if (q == null) "--" else if (known) q.plate!! else if (q.plate == null && k.settled) (if (q.dist > 70f) "avvicinati" else "non leggibile") else "lettura...", if (known) (if (q!!.stolen) RED else ICE) else DIM)
        cell(24f, 470f, "MODELLO", if (q == null) "--" else q.name)
        val st = if (q == null) "" else if (k.state == Telelaser.State.STOLEN) "RUBATO DAL ${q.theft}" else if (known) "IDENTIFICATO" else ""
        if (st.isNotEmpty()) { f.color = a(if (k.state == Telelaser.State.STOLEN) RED else GREEN, p); c.drawCircle(440f, 431f, 7f, f); c.say(st, 456f, 438f, 21f, if (k.state == Telelaser.State.STOLEN) RED else GREEN, k = p, sp = 0.06f, most = 240f) }
        c.say("MOTORE", 440f, 470f, 19f, DIM, sp = 0.1f, k = p); c.say(if (q == null || !known) "--" else "${q.hp} CV dichiarati", 536f, 470f, 24f, ICE, k = p, most = 200f)
        if (k.verify >= 0f) { val u = k.verify / Telelaser.VERIFY_S; c.say("VERIFICA IN CORSO", 936f, 438f, 19f, CYAN, right = true, sp = 0.08f); f.color = LINE; c.drawRect(736f, 460f, 936f, 466f, f); f.color = CYAN; c.drawRect(736f, 460f, 736f + 200f * u, 466f, f) }
        else if (k.verified && known) { c.say("ASSICURAZIONE", 936f, 438f, 17f, DIM, right = true, sp = 0.08f); c.say(if (q!!.insured) "IN CORSO" else "SCADUTA", 936f, 470f, 23f, if (q.insured) GREEN else AMBER, right = true) }
        c.restore()
    }
    private fun band(c: Canvas, k: Look, p: Float) {
        val q = k.q; val t: String; val col: Int
        when {
            q == null -> { t = "NESSUN NATANTE NEL MIRINO"; col = DIM }
            k.stopping.isNotEmpty() -> { t = k.stopping; col = CYAN }
            k.state == Telelaser.State.STOLEN -> { t = "ATTENZIONE — NATANTE RUBATO"; col = RED }
            k.state == Telelaser.State.SPEEDING -> { t = "SUPERAMENTO LIMITE DI VELOCITÀ"; col = AMBER }
            k.state == Telelaser.State.CLEAN -> { t = "NESSUNA SEGNALAZIONE"; col = GREEN }
            else -> { t = if (!q.seen) "NATANTE COPERTO ALLA VISTA" else if (k.settled) "NEI LIMITI — LETTURA TARGA" else "MISURA IN CORSO"; col = ICE }
        }
        val hot = col == RED || col == AMBER; val y0 = 486f; val y1 = 524f; f.color = a(col, (if (hot) 0.18f + 0.10f * sin(k.time * 6f) else 0.07f) * p); c.drawRect(24f, y0, 936f, y1, f); l.color = a(if (hot) col else LINE, p); l.strokeWidth = 1.6f; c.drawLine(24f, y0, 936f, y0, l); c.drawLine(24f, y1, 936f, y1, l)
        if (hot) { val x = 46f; val r = Path(); r.moveTo(x, y0 + 7f); r.lineTo(x + 14f, y1 - 8f); r.lineTo(x - 14f, y1 - 8f); r.close(); f.color = a(col, p); c.drawPath(r, f); c.say("!", x, y1 - 11f, 20f, BG, mid = true, sp = 0f) }
        c.say(t, if (hot) 76f else 40f, y1 - 11f, 23f, col, sp = 0.08f, k = p, most = 640f); if (k.over > 0f && q != null) c.say("+${it(q.kmh - q.limit)} km/h", 920f, y1 - 11f, 23f, col, mono, right = true, sp = 0f, k = p)
    }
    private fun buttons(c: Canvas, k: Look, p: Float) {
        val stolen = k.state == Telelaser.State.STOLEN; val B = listOf(if (stolen) "RINFORZI" else "ARCHIVIO ${if (k.shots.isEmpty()) "" else "(${k.shots.size})"}", if (k.verified) "VERIFICATO" else "VERIFICA", "FERMA NATANTE"); val X = floatArrayOf(24f, 282f, 288f + 6f, 570f, 582f, 936f)
        for (i in 0..2) { val x0 = X[i * 2]; val x1 = X[i * 2 + 1]; val live = when (i) { 0 -> true; 1 -> k.known && k.verify < 0f && !k.verified; else -> k.canStop }; val col = if (i == 2) (if (stolen) RED else AMBER) else if (i == 0 && stolen) CYAN else ICE
            c.save(); c.translate(0f, (1f - p) * (30f + 14f * i)); f.color = a(col, (if (live) (if (i == 2) 0.24f else 0.12f) else 0.04f) * p); c.drawRoundRect(x0, 537f, x1, 590f, 7f, 7f, f); l.color = a(if (live) col else LINE, p); l.strokeWidth = 2f; c.drawRoundRect(x0, 537f, x1, 590f, 7f, 7f, l); c.say(B[i], (x0 + x1) / 2, 572f, 23f, if (live) col else DIM, mid = true, sp = 0.08f, k = p * (if (live) 1f else 0.55f), most = x1 - x0 - 16f); c.restore() }
    }
    private fun archive(c: Canvas, k: Look) {
        c.say("ARCHIVIO DEL TURNO", 24f, 80f, 22f, CYAN, sp = 0.12f); c.say("${k.shots.size} rilevamenti", 936f, 80f, 19f, DIM, right = true)
        if (k.shots.isEmpty()) c.say("Nessuna infrazione fotografata in questo turno.", W / 2f, 300f, 24f, DIM, reg, mid = true)
        for ((i, s) in k.shots.take(6).withIndex()) { val x = 24f + (i % 3) * 308f; val y = 98f + (i / 3) * 214f; val w = 296f; f.color = Color.rgb(9, 15, 22); c.drawRect(x, y, x + w, y + 202f, f); l.color = if (s.stolen) RED else LINE; l.strokeWidth = 2f; c.drawRect(x, y, x + w, y + 202f, l)
            val b = photos[s.n]; if (b != null) c.drawBitmap(b, null, RectF(x + 2f, y + 2f, x + w - 2f, y + 132f), bmpP) else c.say("foto non disponibile", x + w / 2, y + 72f, 17f, DIM, reg, mid = true)
            c.say("N. ${String.format("%03d", s.n)}  ${s.time}", x + 10f, y + 24f, 16f, Color.WHITE, mono, sp = 0f); c.say("${it(s.kmh)} km/h", x + 10f, y + 160f, 24f, if (s.stolen) RED else AMBER, mono, sp = -0.03f); c.say("limite ${s.limit}", x + w - 10f, y + 160f, 18f, DIM, right = true); c.say("${s.plate}  ·  ${s.name}", x + 10f, y + 188f, 18f, ICE, most = w - 20f) }
        f.color = a(ICE, 0.12f); c.drawRoundRect(24f, 537f, 282f, 590f, 7f, 7f, f); l.color = ICE; l.strokeWidth = 2f; c.drawRoundRect(24f, 537f, 282f, 590f, 7f, 7f, l); c.say("INDIETRO", 153f, 572f, 23f, ICE, mid = true, sp = 0.08f)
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
uniform float uOn; uniform float uK; uniform float uTime; uniform float uFlash; out vec4 o;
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
    vec3 col = pow(texture(uTex, vUv).rgb, vec3(2.2)); float edge = smoothstep(0.0, 0.03, min(min(vUv.x, 1.0 - vUv.x), min(vUv.y, 1.0 - vUv.y)));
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
