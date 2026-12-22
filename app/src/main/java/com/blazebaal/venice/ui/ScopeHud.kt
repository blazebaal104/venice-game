// What the police's scanner writes over its own picture (core/Scope), the whole screen: a square round every boat as often as the
// machine looks, the sight in the middle, the ring that shuts as it takes one; then that boat's file on the right - its lines
// drawn, its words typed, the hull rebuilt in flat facets with its own paint and turning, the look into the reports of stolen
// boats - and the choice, under the right thumb: after it, or let it be. It reads jobs/PoliceRun and writes the taps back.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.PoliceRun
import com.blazebaal.venice.render.PoliceScene
import java.util.concurrent.Executors
import kotlin.math.*

class ScopeHud(private val ink: Ink, private val ctx: Context) {
    private val ice = Color.rgb(170, 232, 255); private val dim = Color.rgb(120, 160, 180); private val green = Color.rgb(96, 240, 150); private val amber = Color.rgb(255, 196, 70); private val red = Color.rgb(255, 58, 52); private val sheet = Color.argb(214, 5, 12, 18)
    private var s = 1f; private var b: ScopeBoxes? = null; private var album = false; private var aim = -1; private var ax = 0f; private var ay = 0f
    private fun rf(a: FloatArray) = RectF(a[0], a[1], a[2], a[3])
    private fun a(c: Int, k: Float) = Color.argb((Color.alpha(c) * k.coerceIn(0f, 1f)).toInt(), Color.red(c), Color.green(c), Color.blue(c))
    private fun ease(x: Float) = Scope.smooth(x)

    // ---------------------------------------------------------------- the solid, painted beside the screen's own thread
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "police-solid").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 2 } }
    private val shapes = java.util.concurrent.ConcurrentHashMap<String, FloatArray>(); private var pics = arrayOfNulls<Bitmap>(2); @Volatile private var front = -1; @Volatile private var busy = false; private var shown = -1
    private val xy = FloatArray(1100 * 6); private val col = IntArray(1100 * 3); private val net = FloatArray(1100 * 12); private val sp = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun shape(r: PoliceRun.Record): FloatArray = shapes.getOrPut("${r.hull}/${r.paint.contentHashCode()}") {
        fun read(n: String) = try { FleetBake.readMesh(ctx.assets.open("boats/parts/$n.mesh")) } catch (e: Exception) { null }
        val h = read("hull_${r.hull}") ?: read("hull_barchino") ?: return@getOrPut FloatArray(0); val d = read("deck_${r.hull}"); Scope.facets(if (d != null) h + d else h, STRIDE, r.paint.takeIf { it.size >= 24 })
    }
    private fun ask(r: PoliceRun.Record, turn: Float, built: Float) {
        if (busy) return; busy = true
        worker.execute { try {
            if (shapes.size > 12) shapes.clear()
            val i = if (front == 0) 1 else 0; val p = pics[i] ?: Bitmap.createBitmap(520, 236, Bitmap.Config.ARGB_8888).also { pics[i] = it }; p.eraseColor(0); val c = Canvas(p); val n = Scope.solid(shape(r), turn, 0.36f, built, 520f, 236f, xy, col, net)
            sp.style = Paint.Style.FILL; sp.color = Color.WHITE; if (n[0] > 0) c.drawVertices(Canvas.VertexMode.TRIANGLES, n[0] * 6, xy, 0, null, 0, col, 0, null, 0, 0, sp)
            sp.style = Paint.Style.STROKE; sp.strokeWidth = 1.1f; sp.color = Color.argb(150, 120, 225, 255); if (n[1] > 0) c.drawLines(net, 0, n[1] * 4, sp); front = i
        } catch (e: Throwable) { android.util.Log.e("Venice", "scope solid", e) } finally { busy = false } }
    }

    // ---------------------------------------------------------------- the pen
    private fun line(x0: Float, y0: Float, x1: Float, y1: Float, k: Float, c: Int, w: Float = 1.2f) { if (k <= 0f) return; val q = ease(k); ink.stroke.color = c; ink.stroke.strokeWidth = w * s; ink.c.drawLine(x0, y0, x0 + (x1 - x0) * q, y0 + (y1 - y0) * q, ink.stroke) }
    /** a text as far as it is typed after [t] seconds, the cursor at its end; made to fit [w] */
    private fun type(q: String, x: Float, y: Float, size: Float, c: Int, t: Float, w: Float = 9e9f, face: Typeface = Theme.condensedBold, right: Boolean = false, speed: Float = Scope.LETTERS): Boolean {
        if (t <= 0f) return false; val n = min(q.length, (t * speed).toInt() + 1); val done = n >= q.length; val full = ink.width(q, size, face); val k = min(1f, w / max(1f, full)); val z = size * max(0.72f, k); val part = q.take(n) + if (done) "" else "▌"
        val m = ink.width(q, z, face); if (m > w) ink.text.textScaleX = w / m; ink.label(part, if (right) x - min(w, m) else x, y, z, c, face = face); ink.text.textScaleX = 1f; return done
    }
    private fun corners(r: RectF, q: Float, c: Int, w: Float) { ink.stroke.color = c; ink.stroke.strokeWidth = w * s; val k = ink.c; for (i in 0..1) for (j in 0..1) { val x = if (i == 0) r.left else r.right; val y = if (j == 0) r.top else r.bottom; val dx = if (i == 0) q else -q; val dy = if (j == 0) q else -q; k.drawLine(x, y, x + dx, y, ink.stroke); k.drawLine(x, y, x, y + dy, ink.stroke) } }
    private fun button(r: RectF, t: String, c: Int, full: Boolean, size: Float = 14f, sub: String = "") {
        val k = ink.c; ink.fill.shader = null; ink.fill.style = Paint.Style.FILL; ink.fill.color = if (full) c else Color.argb(190, 8, 18, 26); k.drawRoundRect(r, 5 * s, 5 * s, ink.fill); ink.stroke.color = a(c, if (full) 1f else 0.75f); ink.stroke.strokeWidth = 1.5f * s; k.drawRoundRect(r, 5 * s, 5 * s, ink.stroke)
        val tc = if (full) (if (Color.red(c) * 0.3f + Color.green(c) * 0.59f + Color.blue(c) * 0.11f > 120f) Color.rgb(4, 14, 20) else Color.WHITE) else c; ink.label(t, r.centerX(), r.centerY() + (if (sub.isEmpty()) size * 0.36f else 1f) * s, size, tc, Paint.Align.CENTER, Theme.black, 0.08f); if (sub.isNotEmpty()) ink.label(sub, r.centerX(), r.centerY() + 13f * s, 9f, tc, Paint.Align.CENTER)
    }

    fun draw(lay: HudSafe.Layout) {
        s = lay.s; if (b?.lay !== lay) b = ScopeBoxes(lay); if (!Scope.outside) { album = false; aim = -1; return }
        val now = (System.currentTimeMillis() % 1000000L) / 1000f; val in0 = ((Scope.on - Scope.WIPE_S) / 0.3f); if (in0 <= 0f) return
        val on = Scope.id; val file = Scope.step == Scope.Step.SCAN || Scope.step == Scope.Step.FILE; val boxes = PoliceRun.boxes; val c = ink.c; val mine = boxes.firstOrNull { it[4].toInt() == on }
        val alarm = file && Scope.stolen && Scope.file >= Scope.verdictAt(Scope.lines); val blink = (now * 1.5f) % 1f < 0.55f
        // the one it reads stands out: the rest goes dark
        if (file && mine != null) { val k = ease(Scope.file / 0.6f); val r = RectF(mine[0] * lay.w, mine[1] * lay.h, mine[2] * lay.w, mine[3] * lay.h); r.inset(-14 * s, -12 * s); ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = Color.argb((105 * k).toInt(), 2, 8, 12)
            c.drawRect(0f, 0f, lay.w, max(0f, r.top), ink.fill); c.drawRect(0f, max(0f, r.bottom), lay.w, lay.h, ink.fill); c.drawRect(0f, max(0f, r.top), max(0f, r.left), max(0f, r.bottom), ink.fill); c.drawRect(r.right, max(0f, r.top), lay.w, max(0f, r.bottom), ink.fill) }
        for (q in boxes) box(lay, q, q[4].toInt() == on, file, if (alarm) red else ice)
        sight(lay, mine, now)
        head(lay, now, file)
        if (file) PoliceRun.record?.let { dossier(it, Scope.file, now, blink) }
        if (alarm) alert(lay, PoliceRun.record, blink)
        // ---- the choice
        val q = b!!; button(rf(q.exit), "ESCI", ice, false)
        if (file) { val ready = Scope.step == Scope.Step.FILE; button(rf(q.leave), "LASCIA", ice, false); button(rf(q.pursue), "INSEGUI", if (alarm) red else amber, ready && PoliceRun.mayTake, 16f) }
        else if (Scope.step == Scope.Step.SEEK && Telelaser.shots.isNotEmpty()) button(rf(q.archive), if (album) "CHIUDI" else "ARCHIVIO ${Telelaser.shots.size}", ice, album, 12f)
        if (album && Scope.step == Scope.Step.SEEK) album(lay)
    }

    /** a boat as the machine sees it */
    private fun box(lay: HudSafe.Layout, q: FloatArray, on: Boolean, file: Boolean, hot: Int) {
        if (file && !on) return
        val r = RectF(q[0] * lay.w, q[1] * lay.h, q[2] * lay.w, q[3] * lay.h); if (r.width() < 9 * s) { r.left = r.centerX() - 4.5f * s; r.right = r.left + 9 * s }; if (r.height() < 7 * s) { r.top = r.centerY() - 3.5f * s; r.bottom = r.top + 7 * s }
        val plain = q[7] > 0f; val col = if (on) hot else if (plain) dim else green; val c = ink.c
        ink.stroke.color = a(col, if (on) 0.55f else 0.8f); ink.stroke.strokeWidth = 1.1f * s; c.drawRect(r, ink.stroke)
        if (on) corners(RectF(r).apply { val k = (1f - ease(Scope.hold)) * 26 * s; inset(-k - 5 * s, -k - 5 * s) }, 13 * s, hot, 2.4f)
        val t = "${if (plain) "GONDOLA" else "NATANTE"} ${(q[6] * 100f).toInt()}%  ${q[5].roundToInt()} m"; val w = ink.width(t, 8.5f) + 8 * s; if (r.width() < 26 * s && !on && q[5] > 160f) return
        ink.fill.shader = null; ink.fill.style = Paint.Style.FILL; ink.fill.color = a(col, 0.85f); c.drawRect(r.left - 0.5f * s, r.top - 12 * s, r.left + w, r.top, ink.fill); ink.label(t, r.left + 4 * s, r.top - 3.2f * s, 8.5f, Color.rgb(4, 14, 20))
    }
    private fun sight(lay: HudSafe.Layout, mine: FloatArray?, now: Float) {
        val c = ink.c; val lock = Scope.step == Scope.Step.LOCK; if (!lock && Scope.step != Scope.Step.SEEK) return
        val x = lay.w / 2; val y = lay.h / 2; val r = 26 * s; ink.stroke.color = ice; ink.stroke.strokeWidth = 1.6f * s; c.drawCircle(x, y, r, ink.stroke); for (i in 0..3) { val dx = if (i == 0) 1f else if (i == 1) -1f else 0f; val dy = if (i == 2) 1f else if (i == 3) -1f else 0f; c.drawLine(x + dx * (r - 6 * s), y + dy * (r - 6 * s), x + dx * (r + 12 * s), y + dy * (r + 12 * s), ink.stroke) }
        ink.fill.shader = null; ink.fill.color = ice; c.drawCircle(x, y, 1.6f * s, ink.fill)
        if (lock) { val k = Scope.hold; ink.stroke.color = amber; ink.stroke.strokeWidth = 3.4f * s; val e = r + 6 * s; c.drawArc(RectF(x - e, y - e, x + e, y + e), -90f, 360f * k, false, ink.stroke)
            ink.label("AGGANCIO ${(k * 100).toInt()}%", x, y + r + 30 * s, 12f, amber, Paint.Align.CENTER, Theme.black, 0.1f); ink.label(if (mine == null) "SEGNALE COPERTO" else "INSEGUIMENTO OTTICO", x, y + r + 44 * s, 9f, dim, Paint.Align.CENTER, spacing = 0.1f) }
        else { val n = PoliceRun.boxes.count { it[7] == 0f }; val dots = "...".take(1 + (now * 2.2f).toInt() % 3); if (!album) ink.label(if (n == 0) "NESSUN NATANTE IN VISTA$dots" else "TRASCINA IL MIRINO SU UNA BARCA", x, lay.h - lay.margin - 12 * s, 11f, a(ice, 0.85f), Paint.Align.CENTER, spacing = 0.08f) }
    }
    /** the strip along the top: the heading as on a tape, how close it looks, that it records */
    private fun head(lay: HudSafe.Layout, now: Float, file: Boolean) {
        val c = ink.c; val m = lay.margin; val left = b!!.exit[0]; if (now % 1f < 0.6f) { ink.fill.shader = null; ink.fill.color = red; c.drawCircle(left + 4 * s, m + 8 * s, 4 * s, ink.fill) }
        ink.label("REC", left + 13 * s, m + 12 * s, 11f, Theme.TEXT, face = Theme.black); ink.label("TELELASER MARINO  ·  VISTA ESTERNA", left + 40 * s, m + 12 * s, 10f, dim, spacing = 0.06f); ink.label("ZOOM ${String.format(java.util.Locale.ITALY, "%.1f", Scope.WIDE / Scope.fov)}x", left, m + 28 * s, 10f, ice)
        val mid = lay.w * (if (file) 0.40f else 0.5f); val hw = 110 * s; if (file) return
        val deg = (90f - Math.toDegrees(Scope.yaw.toDouble()).toFloat() + 720f) % 360f; ink.stroke.strokeWidth = 1.2f * s; var d = ceil((deg - 30f) / 5f) * 5f
        while (d <= deg + 30f) { val x = mid + (d - deg) / 30f * hw; val v = ((d + 360f) % 360f).roundToInt() % 360; val big = v % 15 == 0; ink.stroke.color = a(ice, 1f - abs(d - deg) / 34f); c.drawLine(x, m + 2 * s, x, m + (if (big) 10 else 6) * s, ink.stroke); if (big) ink.label(when (v) { 0 -> "N"; 90 -> "E"; 180 -> "S"; 270 -> "O"; else -> "$v" }, x, m + 21 * s, 9f, a(ice, 1f - abs(d - deg) / 34f), Paint.Align.CENTER); d += 5f }
        ink.path.reset(); ink.path.moveTo(mid, m + 25 * s); ink.path.lineTo(mid - 4 * s, m + 31 * s); ink.path.lineTo(mid + 4 * s, m + 31 * s); ink.path.close(); ink.fill.shader = null; ink.fill.color = amber; c.drawPath(ink.path, ink.fill)
    }

    // ---------------------------------------------------------------- the file
    private fun dossier(r: PoliceRun.Record, t: Float, now: Float, blink: Boolean) {
        val o = rf(b!!.file); val c = ink.c; val n = r.lines.size; val end = t >= Scope.verdictAt(n); val rim = if (end && r.stolen) red else ice; val x0 = o.left + 12 * s; val x1 = o.right - 12 * s; val w = x1 - x0
        // the sheet: its lines run out from the corner, then it fills
        ink.fill.shader = null; ink.fill.style = Paint.Style.FILL; ink.fill.color = a(sheet, ease((t - 0.18f) / 0.4f)); c.drawRect(o, ink.fill)
        line(o.left, o.top, o.right, o.top, t / 0.32f, rim, 1.8f); line(o.left, o.top, o.left, o.bottom, t / 0.4f, rim); line(o.right, o.top, o.right, o.bottom, (t - 0.25f) / 0.4f, rim); line(o.left, o.bottom, o.right, o.bottom, (t - 0.32f) / 0.32f, rim)
        type("REGISTRO DEI NATANTI", x0, o.top + 16 * s, 11.5f, ice, t - 0.28f, w * 0.6f, Theme.black); type("SCHEDA ${1000 + abs(r.id * 7919) % 9000}", x1, o.top + 16 * s, 9.5f, dim, t - 0.4f, w * 0.35f, right = true); line(x0, o.top + 22 * s, x1, o.top + 22 * s, (t - 0.4f) / 0.4f, a(ice, 0.45f), 1f)
        // how it all shares the height: the speed, the rows and the check keep theirs, the picture takes the rest
        val rowH = min(15f * s, (o.height() - (22 + 44 + 40 + 74) * s) / n); val top = o.top + 26 * s; val pic = RectF(x0, top, x1, o.bottom - 40 * s - n * rowH - 48 * s)
        // ---- the boat itself, put together from its drawings
        val built = ((t - Scope.BUILD_AT) / Scope.BUILD_S).coerceIn(0f, 1f); val gk = ((t - 0.35f) / 0.5f).coerceIn(0f, 1f)
        if (gk > 0f) { val sv = c.save(); c.clipRect(pic.left, pic.top, pic.left + pic.width() * ease(gk), pic.bottom); ink.stroke.color = a(ice, 0.13f); ink.stroke.strokeWidth = 1f; var g = pic.left; while (g < pic.right) { c.drawLine(g, pic.top, g, pic.bottom, ink.stroke); g += 14 * s }; g = pic.top; while (g < pic.bottom) { c.drawLine(pic.left, g, pic.right, g, ink.stroke); g += 14 * s }
            if (shown != r.id) { shown = r.id; front = -1 }; ask(r, 0.6f + t * 0.62f, built); if (built > 0f && front >= 0) pics[front]?.let { p -> val k = min(pic.width() / p.width, pic.height() / p.height); ink.fill.color = Color.WHITE; ink.fill.isFilterBitmap = true; c.drawBitmap(p, null, RectF(pic.centerX() - p.width * k / 2, pic.centerY() - p.height * k / 2, pic.centerX() + p.width * k / 2, pic.centerY() + p.height * k / 2), ink.fill) }
            c.restoreToCount(sv); corners(pic, 8 * s, a(ice, gk), 1.5f)
            ink.label(if (built < 1f) "RICOSTRUZIONE 3D  ${(built * 100).toInt()}%" else "MODELLO 3D DAL REGISTRO", pic.left + 6 * s, pic.bottom - 5 * s, 8.5f, if (built < 1f) amber else dim) }
        // ---- the laser: how fast it goes
        val k = PoliceRun.lock; val y = pic.bottom + 6 * s
        if (k != null && t > 0.55f) { val over = k.kmh - k.limit; val fast = k.over > 0f; val sc = if (fast) red else green; val settle = if (t < 1.4f) sin(t * 31f) * 2.5f * (1.4f - t) else 0f
            ink.label(if (k.seen) "${max(0f, k.kmh + settle).roundToInt()}" else "--", x0, y + 29 * s, 32f, if (fast && !blink) a(sc, 0.55f) else sc, face = Theme.black); val nw = ink.width(if (k.seen) "${k.kmh.roundToInt()}" else "--", 32f, Theme.black); ink.label("km/h", x0 + nw + 5 * s, y + 29 * s, 10f, dim)
            val lx = x0 + 104 * s; ink.fill.color = Color.WHITE; c.drawCircle(lx, y + 18 * s, 15 * s, ink.fill); ink.stroke.color = Color.rgb(210, 30, 30); ink.stroke.strokeWidth = 3.6f * s; c.drawCircle(lx, y + 18 * s, 13.4f * s, ink.stroke); ink.label("${k.limit}", lx, y + 22.8f * s, 13f, Color.BLACK, Paint.Align.CENTER, Theme.black)
            val tx = lx + 24 * s; type(if (!k.seen) "SEGNALE COPERTO" else if (fast) "OLTRE IL LIMITE  +${over.roundToInt()} km/h" else "VELOCITÀ REGOLARE", tx, y + 14 * s, 12f, if (!k.seen) amber else sc, t - 0.9f, x1 - tx, Theme.black)
            val brg = (90f - Math.toDegrees(k.pose.getOrElse(2) { 0f }.toDouble()).toFloat() + 720f) % 360f; type("${k.dist.roundToInt()} m  ·  prua ${String.format("%03d", brg.roundToInt() % 360)}°  ·  ${k.water}", tx, y + 29 * s, 9.5f, ice, t - 1.1f, x1 - tx) }
        // ---- the register, a line at a time
        val y0 = y + 42 * s
        for ((i, q) in r.lines.withIndex()) { val u = t - Scope.lineAt(i); if (u <= 0f) break; val yy = y0 + rowH * i; val z = min(10.5f, rowH / s * 0.74f); line(x0, yy + rowH - 1 * s, x1, yy + rowH - 1 * s, u / 0.3f, a(ice, 0.16f), 0.8f)
            type(q.first, x0, yy + rowH * 0.72f, z * 0.86f, dim, u, w * 0.36f); val vc = when (q.third) { 0 -> green; 1 -> amber; else -> Theme.TEXT }; if (type(q.second, x1 - (if (q.third < 2) 13 * s else 0f), yy + rowH * 0.72f, z, vc, u - 0.12f, w * 0.58f, Theme.black, true)) { if (q.third == 0) { ink.stroke.color = green; ink.stroke.strokeWidth = 1.8f * s; val cx = x1 - 6 * s; val cy = yy + rowH * 0.48f; c.drawLine(cx - 4 * s, cy, cx - 1.2f * s, cy + 3 * s, ink.stroke); c.drawLine(cx - 1.2f * s, cy + 3 * s, cx + 4 * s, cy - 3.4f * s, ink.stroke) } else if (q.third == 1) ink.label("!", x1 - 6 * s, yy + rowH * 0.74f, z + 1f, amber, Paint.Align.CENTER, Theme.black) } }
        // ---- the reports of stolen boats
        val u = t - Scope.checkAt(n); if (u <= 0f) return
        val f = RectF(o.left + 1 * s, o.bottom - 37 * s, o.right - 1 * s, o.bottom - 1 * s); val warn = r.lines.any { it.third == 1 }
        if (!end) { ink.fill.color = a(ice, 0.10f); c.drawRect(f, ink.fill); type("CONTROLLO DENUNCE DI FURTO", x0, f.top + 14 * s, 11f, ice, u, w * 0.7f, Theme.black); val g = (u / Scope.CHECK_S).coerceIn(0f, 1f); ink.label("${(g * 48213f).toInt()} / 48213", x1, f.top + 14 * s, 9.5f, dim, Paint.Align.RIGHT)
            ink.fill.color = a(ice, 0.2f); c.drawRect(x0, f.top + 21 * s, x1, f.top + 26 * s, ink.fill); ink.fill.color = ice; c.drawRect(x0, f.top + 21 * s, x0 + w * g, f.top + 26 * s, ink.fill) }
        else if (r.stolen) { ink.fill.color = if (blink) red else Color.rgb(110, 14, 14); c.drawRect(f, ink.fill); ink.label("DENUNCIA DI FURTO ATTIVA", x0, f.top + 15 * s, 12.5f, Color.WHITE, face = Theme.black); type("del ${r.theft}  ·  ${r.ago}", x0, f.top + 29 * s, 10.5f, Color.WHITE, t - Scope.verdictAt(n), w) }
        else { val vc = if (!r.readable) amber else green; val v = t - Scope.verdictAt(n); ink.fill.color = a(vc, 0.16f + 0.5f * (1f - v / 0.5f).coerceIn(0f, 1f)); c.drawRect(f, ink.fill); type(if (!r.readable) "TARGA ILLEGGIBILE: CONTROLLO IMPOSSIBILE" else "NESSUNA DENUNCIA TROVATA", x0, f.top + 15 * s, 12.5f, vc, v, w, Theme.black)
            type(if (!r.readable) "bisogna salire a bordo" else if (warn) "STATO: DA VERIFICARE" else "STATO: IN REGOLA", x0, f.top + 29 * s, 10.5f, if (warn) amber else vc, v - 0.3f, w) }
    }
    private fun alert(lay: HudSafe.Layout, r: PoliceRun.Record?, blink: Boolean) {
        r ?: return; val c = ink.c; val k = if (blink) 1f else 0.35f; ink.stroke.color = a(red, k); ink.stroke.strokeWidth = 9 * s; c.drawRect(0f, 0f, lay.w, lay.h, ink.stroke)
        val right = b!!.file[0] - 14 * s; val left = b!!.exit[0]; val m = (left + right) / 2; val w = min(right - left, 330 * s); val q = RectF(m - w / 2, lay.margin + 38 * s, m + w / 2, lay.margin + 96 * s); ink.fill.shader = null; ink.fill.style = Paint.Style.FILL; ink.fill.color = if (blink) red else Color.rgb(96, 10, 12); c.drawRect(q, ink.fill); ink.stroke.color = Color.WHITE; ink.stroke.strokeWidth = 1.6f * s; c.drawRect(q, ink.stroke)
        // the hazard stripes down its two ends
        val sv = c.save(); c.clipRect(q); ink.stroke.color = Color.argb(150, 20, 0, 0); ink.stroke.strokeWidth = 6 * s; for (e in 0..1) { c.save(); val x = if (e == 0) q.left else q.right - 22 * s; c.clipRect(x, q.top, x + 22 * s, q.bottom); var y = q.top - 20 * s; while (y < q.bottom + 20 * s) { c.drawLine(x - 4 * s, y + 24 * s, x + 26 * s, y, ink.stroke); y += 14 * s }; c.restore() }; c.restoreToCount(sv)
        ink.label("BARCA RUBATA", m, q.top + 32 * s, 28f, Color.WHITE, Paint.Align.CENTER, Theme.black, 0.08f); ink.label("denunciata ${r.ago}", m, q.top + 48 * s, 12f, Color.WHITE, Paint.Align.CENTER)
    }

    /** the last boats it photographed */
    private fun album(lay: HudSafe.Layout) {
        val l = Telelaser.shots.take(6); val w = min(560 * s, lay.w * 0.7f); val cw = (w - 16 * s) / 3; val ch = min(cw * 0.45f + 40 * s, (lay.h - 2 * lay.margin - 110 * s) / 2); val rows = (l.size + 2) / 3; val x0 = lay.w / 2 - w / 2; val y0 = lay.h / 2 - (rows * ch + (rows - 1) * 8 * s) / 2 - 8 * s; val c = ink.c
        for ((i, h) in l.withIndex()) { val r = RectF(x0 + (i % 3) * (cw + 8 * s), y0 + (i / 3) * (ch + 8 * s), 0f, 0f); r.right = r.left + cw; r.bottom = r.top + ch; val col = if (h.stolen) red else if (h.kmh > h.limit) amber else green; ink.fill.shader = null; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(235, 6, 14, 20); c.drawRect(r, ink.fill)
            PoliceScene.PHOTOS[h.n]?.let { p -> ink.fill.color = Color.WHITE; c.drawBitmap(p, null, RectF(r.left, r.top, r.right, r.bottom - 38 * s), ink.fill) }; ink.stroke.color = col; ink.stroke.strokeWidth = 1.4f * s; c.drawRect(r, ink.stroke)
            type("${h.kmh.roundToInt()} km/h  (max ${h.limit})", r.left + 6 * s, r.bottom - 24 * s, 11.5f, col, 9f, cw - 12 * s, Theme.black); type("${h.time}  ·  ${if (h.stolen) "RUBATA  ·  " else ""}${h.plate}  ·  ${h.name}", r.left + 6 * s, r.bottom - 9 * s, 9.5f, Theme.TEXT, 9f, cw - 12 * s) }
    }

    // ---------------------------------------------------------------- the finger. True: something was pressed
    fun touch(e: MotionEvent): Boolean {
        val i = e.actionIndex; val q = b ?: return false; if (!Scope.outside) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { val x = e.getX(i); val y = e.getY(i); val file = Scope.step == Scope.Step.SCAN || Scope.step == Scope.Step.FILE
                if (rf(q.exit).contains(x, y)) { PoliceRun.tapOut = 1; return true }
                if (file) { if (rf(q.leave).contains(x, y)) { Scope.letGo = true; return true }; if (rf(q.pursue).contains(x, y)) { if (Scope.step == Scope.Step.FILE && PoliceRun.mayTake) { PoliceRun.tapOut = 2; return true }; return false }; if (rf(q.file).contains(x, y)) return false }
                else if (Scope.step == Scope.Step.SEEK && Telelaser.shots.isNotEmpty() && rf(q.archive).contains(x, y)) { album = !album; return true }
                if (aim < 0) { aim = e.getPointerId(i); ax = x; ay = y } }
            MotionEvent.ACTION_MOVE -> { val k = e.findPointerIndex(aim); if (aim >= 0 && k >= 0) { val x = e.getX(k); val y = e.getY(k); if (!album) Scope.drag((x - ax) / q.lay.h, (y - ay) / q.lay.h); ax = x; ay = y } }
            MotionEvent.ACTION_CANCEL -> aim = -1
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(i) == aim) aim = -1
        }
        return false
    }
}
