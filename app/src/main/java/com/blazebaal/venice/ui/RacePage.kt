// The GARE page: the races as cards with their picture, the open ones first; the big buttons, quick join and making one's own; a course's own page (the satellite map with the navigator's
// bar as it will be, the prizes, the records, the film from the air), the lobby over the start itself, the standings, the results. What it shows and asks for is jobs/RaceRun's.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.core.net.Online
import com.blazebaal.venice.core.net.Wire
import com.blazebaal.venice.jobs.Jobs
import com.blazebaal.venice.jobs.RaceRun
import com.blazebaal.venice.online.Lobby
import kotlin.math.*

/** a race's course drawn on any map: on the page, on the big map, on the small one */
object RaceMap {
    val LINE = Color.rgb(255, 214, 60); val NIGHT = Color.rgb(255, 74, 158); private val DONE = Color.argb(120, 200, 214, 226); private val path = Path()
    val GOLD = Color.rgb(255, 176, 44); fun colour(r: RaceRoute) = if (r.night) NIGHT else if (r.champ > 0) GOLD else LINE
    fun hard(h: Int) = when (h) { 1 -> Color.rgb(96, 214, 128); 2 -> Color.rgb(170, 214, 80); 3 -> Color.rgb(255, 199, 44); 4 -> Color.rgb(255, 138, 48); else -> Color.rgb(255, 84, 72) }
    val HARD = arrayOf("", "Facile", "Media", "Impegnativa", "Difficile", "Estrema")
    fun time(ms: Int): String { val t = ms / 100; val m = t / 600; return "$m:${"%02d".format(t / 10 % 60)},${t % 10}" }
    fun len(m: Float) = if (m >= 1000f) String.format(java.util.Locale.ITALY, "%.1f km", m / 1000f) else "${m.roundToInt()} m"
    /** [u]: one dp; [sp]: from the world to the canvas; [from]: the gates below this are behind one already (-1: a course to look at) */
    fun draw(ink: Ink, r: RaceRoute, u: Float, from: Int, words: Boolean, sp: (Float, Float) -> PointF) {
        val c = ink.c; path.reset(); for (i in 0 until r.path.size / 2) { val q = sp(r.path[i * 2], r.path[i * 2 + 1]); if (i == 0) path.moveTo(q.x, q.y) else path.lineTo(q.x, q.y) }
        ink.stroke.strokeJoin = Paint.Join.ROUND; ink.stroke.strokeCap = Paint.Cap.ROUND; ink.stroke.color = Color.argb(210, 8, 22, 40); ink.stroke.strokeWidth = 6.5f * u; c.drawPath(path, ink.stroke); ink.stroke.color = colour(r); ink.stroke.strokeWidth = 3.4f * u; c.drawPath(path, ink.stroke)
        // which way: small chevrons, evenly on the screen
        val o = FloatArray(3); val a = sp(r.path[0], r.path[1]); val b = sp(r.path[0] + 100f, r.path[1]); val per = max(0.001f, hypot(b.x - a.x, b.y - a.y) / 100f); val step = max(60f, 58f * u / per); var s = step * 0.5f; var n = 0
        while (s < r.lap && n++ < 80) { r.point(s, o); val q = sp(o[0], o[1]); val w = sp(o[0] + cos(o[2]), o[1] + sin(o[2])); val an = atan2(w.y - q.y, w.x - q.x); val sv = c.save(); c.translate(q.x, q.y); c.rotate(Math.toDegrees(an.toDouble()).toFloat()); path.reset(); path.moveTo(-3.2f * u, -4.4f * u); path.lineTo(3.4f * u, 0f); path.lineTo(-3.2f * u, 4.4f * u); ink.stroke.color = Color.argb(230, 8, 22, 40); ink.stroke.strokeWidth = 2f * u; c.drawPath(path, ink.stroke); c.restoreToCount(sv); s += step }
        val big = words && per * r.lap / r.gates.size > 19f * u
        for (k in r.gates.indices) { val g = r.gates[k]; if (k == 0 || !r.loop && k == r.gates.size - 1) continue; val q = sp(g[0], g[1]); val next = from >= 0 && (from + 1) % r.gates.size == k; val gone = from >= 0 && k <= from % r.gates.size
            dot(ink, q, (if (next) 8f else if (big) 6.5f else if (words) 3.2f else 4.2f) * u, if (gone && !next) DONE else if (next) Color.WHITE else colour(r), if (big) "$k" else "", u) }
        val st = sp(r.start[0], r.start[1]); if (r.loop) flag(ink, st, "PARTENZA E ARRIVO", true, words, u) else { flag(ink, st, "PARTENZA", false, words, u); flag(ink, sp(r.finish[0], r.finish[1]), "ARRIVO", true, words, u) }
    }
    private fun dot(ink: Ink, q: PointF, rad: Float, col: Int, t: String, u: Float) { val c = ink.c; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(230, 8, 22, 40); c.drawCircle(q.x, q.y, rad + 1.5f * u, ink.fill); ink.fill.color = col; c.drawCircle(q.x, q.y, rad, ink.fill); if (t.isNotEmpty()) ink.label(t, q.x, q.y + 2.9f * u, 8f, Theme.INK, Paint.Align.CENTER, Theme.black) }
    private fun flag(ink: Ink, q: PointF, t: String, end: Boolean, words: Boolean, u: Float) { val c = ink.c; val rad = (if (words) 9f else 6f) * u; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.WHITE; c.drawCircle(q.x, q.y, rad + 1.6f * u, ink.fill); ink.fill.color = if (end) Theme.INK else Color.rgb(40, 170, 96); c.drawCircle(q.x, q.y, rad, ink.fill)
        if (end) { ink.fill.color = Color.WHITE; val e = rad * 0.42f; for (i in 0..2) for (j in 0..2) if ((i + j) % 2 == 0) c.drawRect(q.x + (i - 1.5f) * e, q.y + (j - 1.5f) * e, q.x + (i - 0.5f) * e, q.y + (j - 0.5f) * e, ink.fill) } else ink.icon("play", q.x + 0.5f * u, q.y, Color.WHITE, 0.55f)
        if (words) { ink.text.setShadowLayer(3 * u, 0f, 1 * u, Color.BLACK); ink.label(t, q.x, q.y - rad - 5 * u, 9.5f, Color.WHITE, Paint.Align.CENTER, Theme.black, 0.06f); ink.text.clearShadowLayer() } }
    /** what the navigator says of gate [g] from (x, y) going [h]: words, metres, degrees to turn (right is +) */
    fun turn(g: FloatArray, x: Float, y: Float, h: Float): Triple<String, Float, Float> { val d = hypot(g[0] - x, g[1] - y); var a = atan2(g[1] - y, g[0] - x) - h; while (a > PI) a -= 2f * PI.toFloat(); while (a < -PI) a += 2f * PI.toFloat(); val deg = -Math.toDegrees(a.toDouble()).toFloat()
        return Triple(if (abs(deg) > 130f) "torna indietro" else if (deg > 55f) "gira a destra" else if (deg < -55f) "gira a sinistra" else if (deg > 18f) "tieni la destra" else if (deg < -18f) "tieni la sinistra" else "sempre dritto", d, deg) }
    /** where one signs up out on the water: only for the illegal ones, at night; all the others are entered from their page */
    fun marks(): List<RaceRoute> = if (RaceRun.apart || !RaceRun.nightNow()) emptyList() else RaceRoute.all.filter { it.night }
}

class RacePage(private val ctx: Context, private val ink: Ink, private val gui: Gui) {
    private val dp get() = ink.dp; private val c get() = ink.c
    var onClose: () -> Unit = {}; var onJobs: () -> Unit = {}; /** into the public lagoon */ var onOnline: () -> Unit = {}; var redraw: () -> Unit = {}
    private enum class View { HOME, PICK, ROUTE, WAIT, LOBBY, RACE, PODIUM }
    /** choosing a course for one's own race (or another one for the lobby one is in) */ private var choose = false; private var change = false; /** the course whose page is open, "" none */ private var sel = ""
    private var paid = false; private var closedOne = false; private var scroll = 0f; private var friends = false; private var asked = 0L; private var last = View.HOME; private var kind = 0; private var turned = 0L
    /** which course the page opens on (one drove up to its mark) */ fun openOn(id: String) { sel = id; choose = false; change = false; mapOf_ = "" }
    fun reset() { if (!keep) { sel = ""; choose = false; change = false }; keep = false; scroll = 0f; friends = false; mapOf_ = ""; turned = System.nanoTime() }
    /** off to look at the course from the air: back on the same page after it */ private var keep = false
    fun back(): Boolean { if (friends) { friends = false; return true }; if (last == View.LOBBY || last == View.WAIT) { RaceRun.leave(); return true }; if (sel.isNotEmpty() && (last == View.ROUTE)) { sel = ""; return true }; if (choose || change) { choose = false; change = false; return true }; return last == View.PODIUM && run { RaceRun.leave(); true } }

    // ---- the pictures (assets/race/cards), read as they are wanted
    private val pics = java.util.concurrent.ConcurrentHashMap<String, Bitmap>(); private val none = HashSet<String>(); private val reader by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "race cards").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } } }
    private fun pic(id: String): Bitmap? { pics[id]?.let { return it }; if (none.add(id)) reader.execute { try { ctx.assets.open("race/cards/$id.webp").use { BitmapFactory.decodeStream(it) }?.let { pics[id] = it } } catch (e: Throwable) { } }; return null }
    private val clip = Path(); private val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val src = Rect()
    /** a course's picture in [b], cropped to fill it; its line over it, small, in the corner */
    private fun picture(b: RectF, r: RaceRoute, rad: Float, line: Boolean) {
        val sv = c.save(); clip.reset(); clip.addRoundRect(b, rad, rad, Path.Direction.CW); c.clipPath(clip); val p = pic(r.id)
        if (p != null) { val k = max(b.width() / p.width, b.height() / p.height); val w = b.width() / k; val h = b.height() / k; src.set(((p.width - w) / 2).toInt(), ((p.height - h) * 0.55f).toInt(), ((p.width + w) / 2).toInt(), ((p.height - h) * 0.55f + h).toInt()); c.drawBitmap(p, src, b, bp) }
        else { ink.fill.style = Paint.Style.FILL; ink.fill.shader = LinearGradient(b.left, b.top, b.right, b.bottom, if (r.night) Color.rgb(48, 16, 62) else if (r.champ > 0) Color.rgb(120, 74, 14) else Color.rgb(22, 92, 132), if (r.night) Color.rgb(10, 8, 28) else Color.rgb(8, 34, 60), Shader.TileMode.CLAMP); c.drawRect(b, ink.fill); ink.fill.shader = null }
        ink.fill.style = Paint.Style.FILL; ink.fill.shader = LinearGradient(0f, b.top, 0f, b.bottom, intArrayOf(Color.argb(70, 4, 12, 24), Color.argb(0, 4, 12, 24), Color.argb(205, 4, 12, 24)), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP); c.drawRect(b, ink.fill); ink.fill.shader = null
        if (line) { val q = min(44 * dp, b.height() * 0.62f); val bx = r.box; val k = q / max(120f, max(bx[2] - bx[0], bx[3] - bx[1])); val cx = b.right - q / 2 - 9 * dp; val cy = b.top + q / 2 + 8 * dp; clip.reset(); for (i in 0 until r.path.size / 2) { val x = cx + (r.path[i * 2] - (bx[0] + bx[2]) / 2) * k; val y = cy - (r.path[i * 2 + 1] - (bx[1] + bx[3]) / 2) * k; if (i == 0) clip.moveTo(x, y) else clip.lineTo(x, y) }
            ink.stroke.strokeJoin = Paint.Join.ROUND; ink.stroke.strokeCap = Paint.Cap.ROUND; ink.stroke.color = Color.argb(150, 4, 12, 24); ink.stroke.strokeWidth = 4.2f * dp; c.drawPath(clip, ink.stroke); ink.stroke.color = RaceMap.colour(r); ink.stroke.strokeWidth = 2f * dp; c.drawPath(clip, ink.stroke) }
        c.restoreToCount(sv)
    }
    private fun chip(x: Float, y: Float, t: String, bg: Int, fg: Int, size: Float = 9.5f): Float { val w = ink.width(t, size, Theme.black, 0.04f) + 12 * dp; val h = (size + 7.5f) * dp; val q = RectF(x, y, x + w, y + h); ink.fill.style = Paint.Style.FILL; ink.fill.color = bg; c.drawRoundRect(q, h / 2, h / 2, ink.fill); ink.label(t, q.centerX(), q.centerY() + size * 0.36f * dp, size, fg, Paint.Align.CENTER, Theme.black, 0.04f); return x + w + 5 * dp }

    // ---- the map
    private var mx = 0f; private var my = 0f; private var ms = 1f; private var mapOf_ = ""; private val box = RectF(); private var own = false; private var fly = 0f; private var flyAt = 0L; private var lx = 0f; private var ly = 0f; private var mine = false; private var moved = false; private var fx = 0f; private var fy = 0f; private val o3 = FloatArray(3)
    private val pinch = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean { fx = d.focusX; fy = d.focusY; return true }
        override fun onScale(d: ScaleGestureDetector): Boolean { mx -= (d.focusX - fx) / ms; my += (d.focusY - fy) / ms; val was = ms; ms = (ms * d.scaleFactor).coerceIn(0.03f * dp, 6f * dp); val ox = d.focusX - box.centerX(); val oy = d.focusY - box.centerY(); mx += ox / was - ox / ms; my -= oy / was - oy / ms; fx = d.focusX; fy = d.focusY; own = true; return true } }).apply { isQuickScaleEnabled = false }
    /** the map takes the fingers that start on it; false: they are the page's */
    fun touch(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { mine = box.contains(e.x, e.y) && !friends && RaceRun.invite == null; moved = false; lx = e.x; ly = e.y }
        if (!mine) return false; pinch.onTouchEvent(e)
        when (e.actionMasked) { MotionEvent.ACTION_MOVE -> if (e.pointerCount == 1 && !pinch.isInProgress) { if (moved || hypot(e.x - lx, e.y - ly) > 8 * dp) { moved = true; own = true; mx -= (e.x - lx) / ms; my += (e.y - ly) / ms; lx = e.x; ly = e.y } } else moved = true
            MotionEvent.ACTION_POINTER_UP -> { val i = if (e.actionIndex == 0) 1 else 0; lx = e.getX(i); ly = e.getY(i); moved = true }
            MotionEvent.ACTION_UP -> if (!moved) { val q = MotionEvent.obtain(e); q.action = MotionEvent.ACTION_DOWN; gui.touch(q); q.recycle(); gui.touch(e) } }
        return true
    }
    private fun fit(r: RaceRoute, b: RectF, top: Float) { val w = max(120f, r.box[2] - r.box[0]); val h = max(120f, r.box[3] - r.box[1]); ms = min((b.width() - 96 * dp) / w, (b.height() - top - (if (b.height() < 190 * dp) 20 else 50) * dp) / h).coerceIn(0.03f * dp, 4f * dp); mx = (r.box[0] + r.box[2]) / 2; my = (r.box[1] + r.box[3]) / 2 + (top - 8 * dp) / 2 / ms; own = false }
    /** the course on the satellite: [men]: who is racing on it now */
    private fun map(b: RectF, r: RaceRoute, live: RaceInfo?) {
        val u = dp; box.set(b); val low = b.height() < 190 * dp; val top = (if (low) 46 else 42) * dp; if (mapOf_ != r.id + b.width().toInt()) { mapOf_ = r.id + b.width().toInt(); fit(r, b, top); fly = 0f }
        val sv = c.save(); val clip = Path(); clip.addRoundRect(b, 16 * dp, 16 * dp, Path.Direction.CW); c.clipPath(clip); ink.fill.style = Paint.Style.FILL; ink.fill.color = MapPalette.WATER; c.drawRect(b, ink.fill); c.translate(b.centerX(), b.centerY())
        MapLayer.draw(ink, mx, my, ms, 0f, b.width() / 2 / ms, b.height() / 2 / ms) { redraw() }; fun sp(x: Float, y: Float) = MapLayer.toScreen(x, y, mx, my, ms, 0f)
        RaceMap.draw(ink, r, if (low) u * 0.85f else u, -1, true, ::sp)
        for (k in r.canals) { r.point(k[0], o3); val q = sp(o3[0], o3[1]); r.point(k[1], o3); if (ms * (k[1] - k[0]) > 90 * dp) { r.point((k[0] + k[1]) / 2, o3); val w = sp(o3[0], o3[1]); ink.text.setShadowLayer(3 * u, 0f, 1 * u, Color.BLACK); ink.label("chiuso al traffico", w.x, w.y + 20 * dp, 8.5f, Color.WHITE, Paint.Align.CENTER); ink.text.clearShadowLayer() } }
        // the marker that flies along the course; in a race, the boats themselves
        val now = System.nanoTime(); val dt = ((now - flyAt) / 1e9f).coerceIn(0f, 0.1f); flyAt = now; val v = r.lap / (r.lap / 170f).coerceIn(9f, 30f); fly += v * dt; if (fly > r.lap) fly = if (r.loop) fly - r.lap else if (fly > r.lap + v * 1.2f) 0f else fly
        val at = min(fly, r.lap); r.point(at, o3); val hx = o3[0]; val hy = o3[1]; val hh = o3[2]
        if (live == null || !live.live) boat(sp(hx, hy), hh, Color.WHITE, "")
        else for (p in GameState.players) if (live.men.any { it.name == p.name }) boat(sp(p.x, p.y), p.h, Color.rgb(64, 214, 255), p.name)
        boat(sp(GameState.x, GameState.y), GameState.heading, Theme.YELLOW, if (live?.live == true) "Tu" else "")
        c.restoreToCount(sv)
        // the navigator's bar, saying what it will say there
        var k = 1; while (k < r.gates.size && alongOf(r, k) < at + 2f) k++; val fin = k >= r.gates.size || !r.loop && k == r.gates.size - 1; val g = if (k >= r.gates.size) r.finish else r.gates[k]; val t = if (at >= r.lap - 1f) Triple("traguardo", 0f, 0f) else RaceMap.turn(g, hx, hy, hh)
        val bar = RectF(b.left + 8 * dp, b.top + 8 * dp, b.right - 8 * dp, b.top + (if (low) 30 else 42) * dp); ink.glass(bar, (if (low) 9 else 12) * dp, Color.argb(220, 10, 26, 46)); arrow(bar.left + (if (low) 16 else 20) * dp, bar.centerY(), t.third, RaceMap.colour(r), if (low) 0.62f else 0.9f)
        val name = if (fin) "Arrivo" else "Porta $k di ${r.gates.size - (if (r.loop) 1 else 2)}"
        if (low) { ink.label(name, bar.left + 30 * dp, bar.centerY() + 4 * dp, 11f, Theme.TEXT, face = Theme.black); ink.label(t.first, bar.left + 40 * dp + ink.width(name, 11f, Theme.black), bar.centerY() + 4 * dp, 10f, Theme.TEXT_DIM) } else { ink.label(name, bar.left + 40 * dp, bar.top + 14.5f * dp, 11.5f, Theme.TEXT, face = Theme.black); ink.label(t.first, bar.left + 40 * dp, bar.bottom - 6 * dp, 10f, Theme.TEXT_DIM) }; ink.label(RaceMap.len(t.second), bar.right - 12 * dp, bar.centerY() + 5 * dp, 14f, RaceMap.colour(r), Paint.Align.RIGHT, Theme.black)
        if (own) { val q = RectF(b.right - 108 * dp, b.bottom - 40 * dp, b.right - 8 * dp, b.bottom - 8 * dp); if (gui.button(q, "TUTTO", 0, "target")) fit(r, b, top) }
        if (Settings.mapSatellite) ink.label("Esri, Maxar", b.left + 10 * dp, b.bottom - 7 * dp, 7f, Theme.TEXT_DIM); ink.stroke.color = Theme.EDGE; ink.stroke.strokeWidth = 1.4f * dp; c.drawRoundRect(b, 16 * dp, 16 * dp, ink.stroke)
    }
    private val alongs = HashMap<String, FloatArray>(); private fun alongOf(r: RaceRoute, k: Int): Float = alongs.getOrPut(r.id) { val o = FloatArray(2); var near = 0f; FloatArray(r.gates.size) { i -> if (i == 0) 0f else { val g = r.gates[i]; var bs = near; var bd = 1e9f; var s = near; while (s < r.lap) { r.point(s, o3); val d = hypot(o3[0] - g[0], o3[1] - g[1]); if (d < bd) { bd = d; bs = s }; if (bd < 6f && d > bd + 25f) break; s += 4f }; near = bs; bs } } }[k]
    private fun boat(q: PointF, h: Float, col: Int, name: String) { val sv = c.save(); c.translate(q.x, q.y); c.rotate(-Math.toDegrees(h.toDouble()).toFloat() + 90f); ink.path.reset(); ink.path.moveTo(0f, -10 * dp); ink.path.lineTo(7 * dp, 8 * dp); ink.path.lineTo(0f, 3.5f * dp); ink.path.lineTo(-7 * dp, 8 * dp); ink.path.close(); ink.fill.style = Paint.Style.FILL; ink.fill.color = col; c.drawPath(ink.path, ink.fill); ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 1.4f * dp; c.drawPath(ink.path, ink.stroke); c.restoreToCount(sv)
        if (name.isNotEmpty()) { ink.text.setShadowLayer(3 * dp, 0f, 1 * dp, Color.BLACK); ink.label(name, q.x + 11 * dp, q.y + 4 * dp, 10.5f, col); ink.text.clearShadowLayer() } }
    private fun arrow(x: Float, y: Float, deg: Float, col: Int, k: Float) { val sv = c.save(); c.translate(x, y); c.rotate(deg); ink.path.reset(); ink.path.moveTo(0f, -11 * dp * k); ink.path.lineTo(8 * dp * k, 7 * dp * k); ink.path.lineTo(0f, 3 * dp * k); ink.path.lineTo(-8 * dp * k, 7 * dp * k); ink.path.close(); ink.fill.style = Paint.Style.FILL; ink.fill.color = col; c.drawPath(ink.path, ink.fill); c.restoreToCount(sv) }

    // ---- words
    private fun words(t: String, x: Float, y: Float, w: Float, h: Float, size: Float, least: Float, col: Int, face: Typeface = Theme.condensedBold, center: Boolean = false): Float { val f = WordFit.fit(t, w, h / dp, size, least) { s, z -> ink.width(s, z, face) }; for ((i, l) in f.lines.withIndex()) ink.label(l, if (center) x + w / 2 else x, y + (f.size * 0.86f + i * f.size * WordFit.LEAD) * dp, f.size, col, if (center) Paint.Align.CENTER else Paint.Align.LEFT, face); return f.lines.size * f.size * WordFit.LEAD * dp }
    private fun euro(v: Long) = if (v % 100L == 0L) "€ " + String.format(java.util.Locale.ITALY, "%,d", v / 100L) else Jobs.money(v)
    private fun dots(x: Float, y: Float, h: Int) { ink.fill.style = Paint.Style.FILL; for (i in 0 until 5) { ink.fill.color = if (i < h) RaceMap.hard(h) else Color.argb(60, 255, 255, 255); c.drawCircle(x + i * 9 * dp, y, 3.3f * dp, ink.fill) } }
    private fun boatName(id: String) = BoatModels.byId(id)?.name ?: "Barca"

    fun draw(W: Float, H: Float, m: Float, k: Float) {
        box.setEmpty(); val v = RaceRun.view; val res = RaceRun.result; val lobbyNow = v.step == RaceRun.Step.LOBBY || v.step == RaceRun.Step.COUNT
        val now = when { change && v.step == RaceRun.Step.LOBBY -> if (sel.isEmpty()) View.PICK else View.ROUTE; lobbyNow -> View.LOBBY; RaceRun.film == RaceRun.Film.PAGE || res != null && RaceRun.ended != null || v.step == RaceRun.Step.DONE && v.race != null && !RaceRun.ashore -> View.PODIUM; v.step == RaceRun.Step.RACE || v.step == RaceRun.Step.DONE -> View.RACE; RaceRun.apart && !RaceRun.watching -> View.WAIT; sel.isNotEmpty() -> View.ROUTE; choose -> View.PICK; else -> View.HOME }
        // the lobby stands over the start itself, the results on a page of their own
        ink.backdrop(W, H, when (now) { View.LOBBY -> 150; View.WAIT -> 175; View.PODIUM -> 255; else -> 240 })
        if (now != last) { last = now; scroll = 0f; gui.stopFling(); friends = false; turned = System.nanoTime(); if (now == View.LOBBY) change = false }
        // a page comes in with a short slide, like the others
        val e = ((System.nanoTime() - turned) / 1e9f / 0.26f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) }; val sv = c.save(); if (e < 1f) c.translate((1f - e) * 26 * dp, 0f)
        try { body(W, H, m, now, v) } finally { c.restoreToCount(sv) }
        if (e < 1f) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(((1f - e) * 150).toInt(), 6, 17, 34); c.drawRect(0f, 0f, W, H, ink.fill) }
    }
    private fun body(W: Float, H: Float, m: Float, now: View, v: RaceRun.View) {
        val sub = now == View.PICK || now == View.ROUTE
        if (now != View.PODIUM && gui.topBar(when (now) { View.HOME -> "Gare"; View.PICK -> if (change) "Cambia percorso" else "Scegli il percorso"; View.ROUTE -> RaceRoute.of(sel)?.name ?: "Percorso"; View.WAIT -> "Ci siamo quasi"; View.LOBBY -> "Alla partenza"; else -> "In gara" }, W, m, if (sub) "Indietro" else if (now == View.LOBBY || now == View.WAIT) "Esci" else "Fine") && !friends) { when (now) { View.ROUTE -> sel = ""; View.PICK -> { choose = false; change = false }; View.LOBBY, View.WAIT -> RaceRun.leave(); else -> onClose() }; return }
        if (now == View.HOME) { val x = m + 4 * dp + ink.width("Gare", 26f, Theme.black) + 18 * dp; val q = RectF(x, m + 2 * dp, x + 92 * dp, m + 34 * dp); ink.panel(q, q.height() / 2); ink.icon("jobs", q.left + 18 * dp, q.centerY(), Theme.ACCENT, 0.65f); ink.label("Lavori", q.left + 34 * dp, q.centerY() + 4.3f * dp, 12f, Theme.TEXT, face = Theme.black); if (gui.tapped(q)) { onJobs(); return } }
        val a = RectF(m, m + (if (now == View.PODIUM) 0f else 46 * dp), W - m, H - m * 0.7f); val g = 12 * dp
        if (RaceRoute.all.isEmpty()) { words("Carico i percorsi...", a.left, a.top + 20 * dp, a.width(), 30 * dp, 15f, 11f, Theme.TEXT_DIM); return }
        fun left(f: Float) = RectF(a.left, a.top, a.left + (a.width() - g) * f, a.bottom)
        fun right(f: Float) = RectF(a.left + (a.width() - g) * f + g, a.top, a.right, a.bottom)
        when (now) { View.HOME -> home(left(0.29f), right(0.29f)); View.PICK -> cards(a); View.ROUTE -> route(left(0.52f), right(0.52f), v); View.WAIT -> wait(a); View.LOBBY -> lobby(left(0.47f), right(0.47f), v); View.RACE -> running(left(0.46f), right(0.46f), v); View.PODIUM -> podium(a, v) }
        if (friends) friendList(W, H)
    }
    private val kinds = listOf("Tutte", "Gratis", "A pagamento", "Eventi"); private fun near() = RaceRoute.all.filter { !it.night }.minByOrNull { hypot(it.start[0] - GameState.x, it.start[1] - GameState.y) } ?: RaceRoute.all[0]
    /** a list one can push: [n] rows of [rh]; draws those in sight */
    private fun list(b: RectF, n: Int, rh: Float, gap: Float = 7f, row: (Int, RectF) -> Unit) { val total = n * rh; scroll = (scroll + gui.consumeScrollIn(b)).coerceIn(min(0f, b.height() - total), 0f); val sv = c.save(); c.clipRect(b.left - 2 * dp, b.top, b.right + 2 * dp, b.bottom); for (i in 0 until n) { val y = b.top + scroll + i * rh; if (y + rh < b.top || y > b.bottom) continue; row(i, RectF(b.left, y, b.right, y + rh - gap * dp)) }; c.restoreToCount(sv) }
    private fun visible(r: RectF, b: RectF) = r.centerY() > b.top && r.centerY() < b.bottom
    /** a tap on [r], if it is on the part of the list one sees */ private fun hit(r: RectF, b: RectF): Boolean = RectF(r).let { it.intersect(b) && gui.tapped(it) }

    private fun home(L: RectF, R: RectF) {
        RaceRun.look(); val g = 9 * dp; val h1 = min(62 * dp, L.height() * 0.2f); val h2 = h1 * 0.86f
        if (gui.button(RectF(L.left, L.top, L.right, L.top + h1), "GARA VELOCE", 1, "bolt", "la prima libera")) { RaceRun.quick(); return }
        if (gui.button(RectF(L.left, L.top + h1 + g, L.right, L.top + h1 + g + h2), "CREA GARA", 0, "plus")) { choose = true; scroll = 0f; return }
        // who is waiting now, who is out there
        val y = L.top + h1 + h2 + g * 2 + 13 * dp; val l = RaceRun.open.filter { it.route != null }.sortedWith(compareBy({ it.state }, { -it.n })); val up = RaceRun.serverUp
        ink.label(if (up < 0) "GARE ONLINE NON RAGGIUNGIBILI" else if (RaceRun.openAt == 0L) "CERCO LE GARE APERTE..." else if (l.isEmpty()) "NESSUNA GARA APERTA" else "ADESSO", L.left + 2 * dp, y, 10f, Theme.TEXT_DIM, face = Theme.black, spacing = 0.08f)
        val b = RectF(L.left, y + 8 * dp, L.right, L.bottom)
        if (l.isEmpty()) words(if (up < 0) "Intanto scegli un percorso: puoi correre contro il computer o da solo contro il cronometro." else "Creane una tu, oppure scegli un percorso e corri contro il computer: i premi valgono la metà.", b.left + 2 * dp, b.top, b.width(), min(70 * dp, b.height()), 12f, 9f, Theme.TEXT_DIM)
        else { val rh = 52 * dp; val n = max(1, (b.height() / rh).toInt()); for (i in 0 until min(n, l.size)) { val o = l[i]; val r = o.route!!; val w = RectF(b.left, b.top + i * rh, b.right, b.top + (i + 1) * rh - 6 * dp); ink.panel(w, 12 * dp, if (o.lobby) Color.argb(200, 90, 240, 150) else Theme.EDGE); val bt = RectF(w.right - 66 * dp, w.top + 8 * dp, w.right - 7 * dp, w.bottom - 8 * dp); val tw = bt.left - w.left - 18 * dp
            words(r.name, w.left + 11 * dp, w.top + 5 * dp, tw, 17 * dp, 12.5f, 8.5f, Theme.TEXT, Theme.black); words((if (o.lobby) "${o.n}/${r.seats} in attesa" else "in corso, ${o.n} barche") + (if (o.host.isNotEmpty()) " · ${o.host}" else ""), w.left + 11 * dp, w.top + 24 * dp, tw, 14 * dp, 10f, 7.5f, if (o.lobby) Color.rgb(120, 240, 170) else Theme.TEXT_DIM)
            if (gui.button(bt, if (o.lobby) "ENTRA" else "GUARDA", if (o.lobby) 1 else 0)) { if (o.lobby) RaceRun.join(o) else RaceRun.watch(o); return } } }
        cards(R)
    }
    /** the courses as cards: the ones somebody waits at first */
    private fun cards(b0: RectF) {
        RaceRun.look(); val was = kind; kind = gui.segmented(RectF(b0.left, b0.top, min(b0.right, b0.left + 460 * dp), b0.top + 32 * dp), kinds, kind); if (kind != was) { scroll = 0f; gui.stopFling() }
        val night = RaceRun.nightNow(); val open = RaceRun.open; fun waits(r: RaceRoute) = open.filter { it.routeId == r.id && it.lobby }.sumOf { it.n }
        val all = RaceRoute.all.filter { r -> (!change || !r.night) && when (kind) { 1 -> !r.night; 3 -> r.champ > 0; else -> true } }.sortedWith(compareByDescending<RaceRoute> { waits(it) }.thenByDescending { if (kind == 2) 0 else it.champ }.thenBy { it.night && !night })
        val b = RectF(b0.left, b0.top + 40 * dp, b0.right, b0.bottom); val g = 10 * dp; val cols = max(2, ((b.width() + g) / (196 * dp)).toInt()); val cw = (b.width() - g * (cols - 1)) / cols; val ch = 142 * dp
        list(b, (all.size + cols - 1) / cols, ch + g, 0f) { i, rr -> for (k in 0 until cols) { val r = all.getOrNull(i * cols + k) ?: continue; val q = RectF(rr.left + k * (cw + g), rr.top, rr.left + k * (cw + g) + cw, rr.top + ch); card(q, r, waits(r), night); if (hit(q, b)) { sel = r.id; paid = kind == 2; mapOf_ = "" } } }
    }
    private fun card(q: RectF, r: RaceRoute, waiting: Int, night: Boolean) {
        val shut = r.night && !night || !RaceRun.fits(r); ink.panel(q, 15 * dp, if (waiting > 0) Color.rgb(90, 240, 150) else if (r.champ > 0) RaceMap.GOLD else if (r.night) RaceMap.NIGHT else Theme.EDGE); val ph = q.height() * 0.53f; val p = RectF(q.left + 2 * dp, q.top + 2 * dp, q.right - 2 * dp, q.top + ph); picture(p, r, 13 * dp, true)
        var x = p.left + 7 * dp; if (r.champ > 0) x = chip(x, p.top + 7 * dp, "EVENTO", RaceMap.GOLD, Theme.INK) else if (r.night) x = chip(x, p.top + 7 * dp, "CLANDESTINA", RaceMap.NIGHT, Color.WHITE); if (waiting > 0) chip(x, p.top + 7 * dp, if (waiting == 1) "1 IN ATTESA" else "$waiting IN ATTESA", Color.rgb(90, 240, 150), Theme.INK)
        words(r.name, p.left + 9 * dp, p.bottom - 21 * dp, p.width() - 18 * dp, 19 * dp, 15f, 10f, Color.WHITE, Theme.black)
        val y = p.bottom + 14 * dp; val l = q.left + 11 * dp; val w = q.width() - 22 * dp; ink.label(RaceMap.HARD[r.hard], l, y, 11f, RaceMap.hard(r.hard), face = Theme.black); ink.label((if (r.laps > 1) "${r.laps} giri · " else "") + RaceMap.len(r.length), q.right - 11 * dp, y, 11f, Theme.TEXT, Paint.Align.RIGHT, Theme.black)
        val y2 = y + 17 * dp; ink.label(if (r.night) "Quota ${euro(r.quota)}" else if (kind == 2) "Quota ${euro(r.quota)}" else "Gratis o ${euro(r.quota)}", l, y2, 10.5f, Theme.TEXT_DIM); val best = RaceRun.best(r.id); ink.label(if (best > 0) "tuo ${RaceMap.time(best)}" else "mai corsa", q.right - 11 * dp, y2, 10.5f, if (best > 0) Theme.YELLOW else Theme.TEXT_FAINT, Paint.Align.RIGHT)
        // what the first three get
        val y3 = y2 + 19 * dp; val fee = if (r.night || kind == 2) r.quota else 0L; if (shut) words(if (!RaceRun.fits(r)) "Ponti troppo bassi per la tua barca" else "Solo dalle 20 alle 6", l, y3 - 11 * dp, w, 15 * dp, 11f, 8f, Color.rgb(255, 160, 70)) else for (i in 0..2) { val xx = l + i * w / 3; ink.label("${i + 1}°", xx, y3, 10f, MEDAL[i], face = Theme.black); words(euro(r.prize(fee, i + 1, min(5, r.seats))), xx + 14 * dp, y3 - 10 * dp, w / 3 - 16 * dp, 14 * dp, 11f, 7.5f, Theme.TEXT) }
    }
    private val MEDAL = intArrayOf(Color.rgb(255, 214, 80), Color.rgb(214, 224, 234), Color.rgb(226, 156, 96))

    /** a course's own page */
    private fun route(L: RectF, R: RectF, v: RaceRun.View) {
        val r = RaceRoute.of(sel) ?: return; RaceRun.records(r.id); RaceRun.look(); val bh = 42 * dp; val g = 9 * dp; map(RectF(L.left, L.top, L.right, L.bottom - bh - g), r, null)
        if (gui.button(RectF(L.left, L.bottom - bh, L.right, L.bottom), "GUARDALO DALL'ALTO", 0, "camera")) { keep = true; RaceRun.preview(r.id); return }
        val night = RaceRun.nightNow(); val can = RaceRun.fits(r) && (!r.night || night); var x = R.left; if (r.champ > 0) x = chip(x, R.top, "EVENTO", RaceMap.GOLD, Theme.INK, 10.5f); if (r.night) x = chip(x, R.top, "CLANDESTINA", RaceMap.NIGHT, Color.WHITE, 10.5f); x = chip(x, R.top, RaceMap.HARD[r.hard].uppercase(), RaceMap.hard(r.hard), Theme.INK, 10.5f); x = chip(x, R.top, RaceMap.len(r.length), Theme.CARD, Theme.TEXT, 10.5f); if (r.laps > 1) x = chip(x, R.top, "${r.laps} GIRI", Theme.CARD, Theme.TEXT, 10.5f); if (r.air < 90f) chip(x, R.top, "PONTI ${String.format(java.util.Locale.ITALY, "%.1f", r.air)} m", Theme.CARD, if (RaceRun.fits(r)) Theme.TEXT else Color.rgb(255, 160, 70), 10.5f)
        words(r.blurb, R.left + 2 * dp, R.top + 24 * dp, R.width(), 32 * dp, 12.5f, 9.5f, Theme.TEXT, Theme.condensedBold); val fee = r.quota; if (r.night) paid = true; val y = R.top + 62 * dp; val half = R.width() * 0.5f
        val seg = RectF(R.left, y, R.left + half - 7 * dp, y + 29 * dp); if (r.night) words("Quota ${euro(fee)}. Se la polizia ti prende: multa ${euro(RacePrize.fine(r.par, r.hard))}", seg.left + 2 * dp, seg.top, seg.width(), 30 * dp, 11f, 8.5f, RaceMap.NIGHT) else paid = gui.segmented(seg, listOf("Gratis", "Quota ${euro(fee)}"), if (paid) 1 else 0) == 1
        if (!change) closedOne = gui.segmented(RectF(seg.left, seg.bottom + 7 * dp, seg.right, seg.bottom + 36 * dp), listOf("Aperta a tutti", "Solo invitati"), if (closedOne) 1 else 0) == 1
        prizes(RectF(R.left + half + 3 * dp, y - 4 * dp, R.right, y + 62 * dp), r, if (paid) fee else 0L, r.seats, "Premi in ${r.seats}")
        val bot = R.bottom - (if (change) bh else bh * 2 + g); val t = RectF(R.left, y + 74 * dp, R.right, bot - g); if (t.height() > 34 * dp) best(t, r)
        if (change) { if (gui.button(RectF(R.left, R.bottom - bh, R.right, R.bottom), "CORRIAMO QUI", if (RaceRun.fits(r)) 1 else 0)) { RaceRun.change(r.id, paid); change = false; sel = "" }; return }
        val o = RaceRun.open.firstOrNull { it.routeId == r.id && it.lobby && it.n < r.seats }; val b1 = RectF(R.left, bot, R.right, bot + bh)
        if (o != null && !r.night) { val w = (R.width() - g) / 2; if (gui.button(RectF(b1.left, b1.top, b1.left + w, b1.bottom), "ENTRA", 1, "flag", "${o.n} in attesa" + (if (o.fee > 0) ", quota ${euro(o.fee)}" else ", gratis"))) { RaceRun.join(o); return }; if (gui.button(RectF(b1.right - w, b1.top, b1.right, b1.bottom), "CREA LA TUA", 0, "plus")) { RaceRun.create(r.id, paid, closedOne); return } }
        else { val live = v.list.firstOrNull { it.routeId == r.id && it.lobby }; if (r.night && live != null) { if (gui.button(b1, "ENTRA", 1, "flag", "${live.men.size} in attesa, quota ${euro(live.fee)}")) { RaceRun.join(live.id); return } } else if (gui.button(b1, if (r.night) "ORGANIZZALA QUI IN LAGUNA" else "CREA LA GARA", if (can) 1 else 0, "plus")) { if (r.night && !v.ready && !(Settings.online && Online.room.isNotEmpty())) onOnline() else RaceRun.create(r.id, paid, closedOne); return } }
        val w = (R.width() - g) / 2; val b2 = R.bottom - bh; if (gui.button(RectF(R.left, b2, R.left + w, R.bottom), "CONTRO IL COMPUTER", 0, null, "premi a metà")) { RaceRun.practice(r.id, 5); return }; if (gui.button(RectF(R.right - w, b2, R.right, R.bottom), "DA SOLO", 0, null, "contro il cronometro")) { RaceRun.practice(r.id); return }
    }
    private fun prizes(b: RectF, r: RaceRoute, fee: Long, n: Int, title: String) { ink.label(title, b.left, b.top + 9 * dp, 9.5f, Theme.TEXT_DIM); val rows = min(n, 6); val cw = b.width() / 3
        for (i in 0 until rows) { val x = b.left + (i % 3) * cw; val y = b.top + (27 + (i / 3) * 22) * dp; ink.label("${i + 1}°", x, y, 11f, if (i < 3) MEDAL[i] else Theme.TEXT_DIM, face = Theme.black); words(euro(r.prize(fee, i + 1, n)), x + 17 * dp, y - 10 * dp, cw - 20 * dp, 14 * dp, 11.5f, 8f, Theme.TEXT, Theme.condensedBold) } }
    /** the best times ever on it, and mine */
    private fun best(b: RectF, r: RaceRoute, mark: Int = 0) { ink.panel(b, 14 * dp); ink.label("RECORD", b.left + 13 * dp, b.top + 16 * dp, 10f, Theme.TEXT_DIM, face = Theme.black, spacing = 0.06f); val m = RaceRun.best(r.id); ink.label(if (m > 0) "Il tuo ${RaceMap.time(m)}" else "Tu non l'hai mai finita", b.right - 13 * dp, b.top + 16 * dp, 10.5f, if (m > 0) Theme.YELLOW else Theme.TEXT_FAINT, Paint.Align.RIGHT, Theme.black)
        val rec = RaceRun.board[r.id] ?: emptyList(); val rh = 16 * dp; val rows = ((b.height() - 26 * dp) / rh).toInt(); if (rec.isEmpty() && rows > 0) ink.label("Nessun tempo ancora: il primo resta il tuo", b.left + 13 * dp, b.top + 35 * dp, 11f, Theme.TEXT_DIM)
        for (i in 0 until min(rows, rec.size)) { val e = rec[i]; val y = b.top + 33 * dp + i * rh; val mine = mark > 0 && e.third == mark; ink.label("${i + 1}", b.left + 13 * dp, y, 11.5f, if (i < 3) MEDAL[i] else Theme.TEXT_DIM, face = Theme.black); words(e.first, b.left + 32 * dp, y - 11 * dp, b.width() * 0.36f, 14 * dp, 11.5f, 8f, if (mine) Theme.YELLOW else Theme.TEXT); words(boatName(e.second), b.left + b.width() * 0.47f, y - 10 * dp, b.width() * 0.3f, 13 * dp, 9.5f, 7.5f, Theme.TEXT_DIM); ink.label(RaceMap.time(e.third), b.right - 13 * dp, y, 11.5f, if (mine) Theme.YELLOW else Theme.TEXT, Paint.Align.RIGHT, Theme.black) } }

    private fun wait(a: RectF) { val t = System.nanoTime() / 1e9; val x = a.centerX(); val y = a.centerY() - 24 * dp; ink.stroke.style = Paint.Style.STROKE; ink.stroke.strokeWidth = 4 * dp; ink.stroke.color = Color.argb(60, 255, 255, 255); c.drawCircle(x, y, 22 * dp, ink.stroke); ink.stroke.color = Theme.YELLOW; c.drawArc(RectF(x - 22 * dp, y - 22 * dp, x + 22 * dp, y + 22 * dp), (t * 260 % 360).toFloat(), 90f, false, ink.stroke)
        ink.label("Preparo il campo di gara", x, y + 52 * dp, 17f, Theme.TEXT, Paint.Align.CENTER, Theme.black); ink.label("solo voi, senza traffico né vaporetti", x, y + 72 * dp, 12f, Theme.TEXT_DIM, Paint.Align.CENTER) }

    private fun left(ms: Double) = max(0, ceil(ms / 1000.0).toInt())
    private fun lobby(L: RectF, R: RectF, v: RaceRun.View) {
        val q = v.race ?: return; val r = q.route ?: return; val me = v.me ?: return; val now = Wire.now(); val go = v.step == RaceRun.Step.COUNT; val host = me.seat == q.host
        val pr = RectF(L.left, L.top, L.right, L.top + 62 * dp); picture(pr, r, 14 * dp, true); words(r.name, pr.left + 11 * dp, pr.bottom - 42 * dp, pr.width() * 0.72f, 22 * dp, 19f, 12f, Color.WHITE, Theme.black)
        val say = if (go) "Tutti pronti: si va sulla linea" else if (q.waitUntil > 0) "Si parte tra ${left(q.waitUntil - now)} s, o appena siete tutti pronti" else if (q.men.size < 2) "Aspetto gli altri. Se sei pronto si parte anche da soli" else "Si parte appena siete tutti pronti"
        words(say, pr.left + 11 * dp, pr.bottom - 19 * dp, pr.width() - 22 * dp, 15 * dp, 11.5f, 8.5f, if (go || q.waitUntil > 0) Theme.YELLOW else Theme.TEXT)
        val bh = 44 * dp; val b = RectF(L.left, pr.bottom + 8 * dp, L.right, L.bottom - bh - 8 * dp); val men = q.men.filter { it.out.isEmpty() }; val cols = if (r.seats > 4 && b.width() > 300 * dp) 2 else 1; val cw = (b.width() - (cols - 1) * 7 * dp) / cols
        list(b, (max(men.size, min(r.seats, men.size + 1)) + cols - 1) / cols, 44 * dp) { i, rw -> for (k in 0 until cols) { val n = i * cols + k; if (n >= r.seats) continue; val w = RectF(rw.left + k * (cw + 7 * dp), rw.top, rw.left + k * (cw + 7 * dp) + cw, rw.bottom); val p = men.getOrNull(n); if (p == null) { ink.stroke.color = Color.argb(70, 255, 255, 255); ink.stroke.strokeWidth = 1.2f * dp; c.drawRoundRect(w, 12 * dp, 12 * dp, ink.stroke); ink.label("posto libero", w.centerX(), w.centerY() + 4 * dp, 10.5f, Theme.TEXT_FAINT, Paint.Align.CENTER); continue }
            val mine = p.tag == me.tag; val ok = Color.rgb(90, 240, 150); ink.panel(w, 12 * dp, if (p.ready) ok else Theme.EDGE); ink.fill.style = Paint.Style.FILL; ink.fill.color = if (p.ready) ok else Color.argb(90, 255, 255, 255); c.drawCircle(w.left + 14 * dp, w.centerY(), 5 * dp, ink.fill); words(p.name + (if (mine) " (tu)" else ""), w.left + 27 * dp, w.top + 4 * dp, w.width() - 36 * dp, 16 * dp, 13f, 8.5f, if (mine) Theme.YELLOW else Theme.TEXT, Theme.black); words(boatName(p.boat) + " · ${p.top} km/h" + (if (p.seat == q.host) " · ospite" else ""), w.left + 27 * dp, w.top + 20 * dp, w.width() - 36 * dp, 13 * dp, 9.5f, 7f, Theme.TEXT_DIM) } }
        val g = 8 * dp; val by = L.bottom - bh; val bw = (L.width() - g) * 0.62f; val loaded = RaceRun.cityReady || !RaceRun.apart
        if (!go) { if (gui.button(RectF(L.left, by, L.left + bw, L.bottom), if (!loaded) "CARICO IL CAMPO..." else if (me.ready) "NON SONO PRONTO" else "SONO PRONTO", if (me.ready || !loaded) 0 else 1) && loaded) RaceRun.ready(!me.ready); if (gui.button(RectF(L.left + bw + g, by, L.right, L.bottom), "INVITA", 0, "person")) { friends = true; asked = 0L } }
        // the course, what it costs, what it gives; the host can take everybody somewhere else
        val low = 104 * dp; map(RectF(R.left, R.top, R.right, R.bottom - low - g), r, null); val y = R.bottom - low; prizes(RectF(R.left + 2 * dp, y, R.right, y + 52 * dp), r, q.fee, max(1, men.size), (if (q.fee > 0) "Quota ${euro(q.fee)}, si paga alla partenza" else "Gara gratis") + " · premi in ${max(1, men.size)}")
        val hw = (R.width() - g) / 2; if (gui.button(RectF(R.left, by, if (host && !r.night && !go) R.left + hw else R.right, R.bottom), "GUARDALO DALL'ALTO", 0, "camera") && !go) { keep = true; RaceRun.preview(r.id); return }; if (host && !r.night && !go && gui.button(RectF(R.right - hw, by, R.right, R.bottom), "CAMBIA PERCORSO", 0, "flag")) { change = true; sel = ""; scroll = 0f }
    }
    private fun standings(b: RectF, l: List<Racer>, me: Racer?, r: RaceRoute, q: RaceInfo) { val first = l.firstOrNull { it.end > 0 }?.end ?: 0; list(b, l.size, 37 * dp, 5f) { i, w -> val p = l[i]; val mine = p.tag == me?.tag; ink.panel(w, 10 * dp, if (mine) Theme.YELLOW else Theme.EDGE); val out = p.out.isNotEmpty(); val n = if (p.place > 0) p.place else i + 1; ink.label(if (out) "—" else "$n°", w.left + 11 * dp, w.centerY() + 5 * dp, 14f, if (out) Theme.TEXT_FAINT else if (n <= 3) MEDAL[n - 1] else Theme.TEXT, face = Theme.black)
            words(p.name, w.left + 40 * dp, w.top + 3 * dp, w.width() * 0.4f, 15 * dp, 12.5f, 8.5f, if (mine) Theme.YELLOW else if (out) Theme.TEXT_DIM else Theme.TEXT, Theme.black); ink.label(boatName(p.boat) + (if (p.pen > 0) " · +${p.pen / 1000} s" else ""), w.left + 40 * dp, w.bottom - 4 * dp, 8.5f, Theme.TEXT_DIM); val rx = w.right - 11 * dp
            if (out) ink.label(p.out, rx, w.centerY() + 4 * dp, 10f, Theme.RED, Paint.Align.RIGHT) else if (p.end > 0) { ink.label(RaceMap.time(p.end), rx, w.top + 15 * dp, 13f, Theme.TEXT, Paint.Align.RIGHT, Theme.black); val won = if (q.over && p.place > 0 && !q.id.startsWith("solo")) q.prize(p.place) else 0L; ink.label((if (p.end > first) "+" + String.format(java.util.Locale.ITALY, "%.1f s", (p.end - first) / 1000f) else "primo") + (if (won > 0) " · ${euro(won)}" else ""), rx, w.bottom - 5 * dp, 9f, Theme.TEXT_DIM, Paint.Align.RIGHT) } else ink.label("porta ${min(p.done + 1, r.total)} di ${r.total}", rx, w.centerY() + 4 * dp, 11.5f, Theme.TEXT_DIM, Paint.Align.RIGHT) } }
    private fun running(L: RectF, R: RectF, v: RaceRun.View) { val q = v.race ?: return; val r = q.route ?: return; words(r.name, L.left + 2 * dp, L.top, L.width(), 22 * dp, 18f, 12f, Theme.TEXT, Theme.black); val bh = 44 * dp; standings(RectF(L.left, L.top + 28 * dp, L.right, L.bottom - bh - 8 * dp), v.order, v.me, r, q)
        val g = 8 * dp; val bw = (L.width() - 2 * g) / 3; val by = L.bottom - bh; if (gui.button(RectF(L.left, by, L.left + bw, L.bottom), "RIPRENDI", 1)) { onClose(); return }; if (v.step != RaceRun.Step.RACE) { map(R, r, q); return }; if (gui.button(RectF(L.left + bw + g, by, L.left + 2 * bw + g, L.bottom), "ALLA PORTA", 0, null, "+5 secondi")) { RaceRun.back(); onClose(); return }; if (gui.button(RectF(L.right - bw, by, L.right, L.bottom), "ABBANDONA", 2, null, if (q.fee > 0) "perdi la quota" else null)) { RaceRun.leave(); return }; map(R, r, q) }

    /** the results: a page of their own, nothing of the water behind it */
    private fun podium(a: RectF, v: RaceRun.View) {
        val z = RaceRun.result; val q = RaceRun.ended ?: v.race ?: return; val r = q.route ?: return; val men = q.men.filter { it.slot >= 0 }.sortedWith(compareBy<Racer> { if (it.end > 0) 0 else if (it.out.isEmpty()) 1 else 2 }.thenBy { it.end }.thenByDescending { it.done }.thenBy { it.left }); val me = q.men.firstOrNull { it.tag == v.me?.tag } ?: v.me; val alone = q.men.size == 1; val n = max(1, max(q.n, q.men.size)); val left = men.count { it.racing }
        val g = 12 * dp; val bh = 50 * dp; val k = ((System.nanoTime() - turned) / 1e9f); val place = z?.place ?: me?.let { if (it.end > 0) men.indexOf(it) + 1 else 0 } ?: 0
        val head = if (z != null && z.fine > 0) "Fermato dalla polizia" else if (place > 0) (if (alone) RaceMap.time(z?.ms ?: me!!.end) else if (place == 1) "Hai vinto!" else "$place° su $n") else "Fuori gara"
        val sub = if (z == null) (if (left > 0) (if (left == 1) "Manca ancora una barca" else "Mancano ancora $left barche") else "Aspetto i risultati...") else if (z.fine > 0) "Multa ${euro(z.fine)}, premio perso" else if (alone) (if (RaceRun.record) "Nuovo record tuo!" else "Il tuo record: ${RaceMap.time(RaceRun.best(r.id))}") else (if (z.prize > 0) "Hai vinto ${euro(z.prize)}" else "Nessun premio") + (if (RaceRun.record) " · nuovo record tuo" else "")
        words(head, a.left + 2 * dp, a.top, a.width() * 0.55f, 40 * dp, 33f, 18f, if (place == 1) Theme.YELLOW else Theme.TEXT, Theme.black); words(sub, a.left + 2 * dp, a.top + 41 * dp, a.width() * 0.55f, 20 * dp, 15f, 10f, if (z != null && z.fine > 0) Theme.RED else Theme.YELLOW); words(r.name + " · " + RaceMap.len(r.length), a.right - a.width() * 0.4f, a.top + 6 * dp, a.width() * 0.4f, 18 * dp, 13f, 9f, Theme.TEXT_DIM, center = true)
        val top = a.top + 68 * dp; val bot = a.bottom - bh - g; val lw = (a.width() - g) * 0.47f; val L = RectF(a.left, top, a.left + lw, bot); val R = RectF(L.right + g, top - 34 * dp, a.right, bot); standings(L, men, me, r, q)
        // the steps come up one after the other, then the best times ever
        val h = if (alone) 0f else R.height() * 0.56f; if (!alone) { val sw = min(R.width() / 3.3f, 124 * dp); val cx = R.centerX(); ink.panel(RectF(R.left, R.top, R.right, R.top + h), 16 * dp); for ((i, p) in listOf(1, 0, 2).withIndex()) { val m = men.getOrNull(p)?.takeIf { it.end > 0 }; val e = RaceShow.smooth((k - 0.25f - (2 - p) * 0.28f) / 0.5f); val x = cx + (i - 1) * sw; val hh = h * (if (p == 0) 0.52f else if (p == 1) 0.40f else 0.30f) * e; if (hh < 9 * dp) continue; val s = RectF(x - sw / 2 + 3 * dp, R.top + h - hh, x + sw / 2 - 3 * dp, R.top + h - 6 * dp)
            ink.fill.style = Paint.Style.FILL; ink.fill.shader = LinearGradient(0f, s.top, 0f, s.bottom, MEDAL[p], Color.rgb(Color.red(MEDAL[p]) * 6 / 10, Color.green(MEDAL[p]) * 6 / 10, Color.blue(MEDAL[p]) * 6 / 10), Shader.TileMode.CLAMP); c.drawRoundRect(s, 8 * dp, 8 * dp, ink.fill); ink.fill.shader = null; if (hh > 30 * dp) ink.label("${p + 1}", x, s.top + 26 * dp, 22f, Theme.INK, Paint.Align.CENTER, Theme.black)
            if (m != null && e > 0.9f) { words(m.name, x - sw / 2, s.top - 36 * dp, sw, 16 * dp, 13f, 8.5f, if (m.tag == me?.tag) Theme.YELLOW else Theme.TEXT, Theme.black, true); words(RaceMap.time(m.end), x - sw / 2, s.top - 19 * dp, sw, 15 * dp, 12f, 9f, Theme.TEXT_DIM, center = true) } } }
        RaceRun.records(r.id); best(RectF(R.left, R.top + h + (if (alone) 0f else 8 * dp), R.right, R.bottom), r, z?.ms ?: 0)
        val bw = (a.width() - g) / 2; val by = a.bottom - bh; if (gui.button(RectF(a.left, by, a.left + bw, a.bottom), "CONTINUA A CORRERE", 1, "flag", if (alone || q.id.startsWith("solo")) "ancora qui" else if (left > 0) "appena arrivano gli altri" else "con gli stessi")) { RaceRun.again(); return }
        if (gui.button(RectF(a.right - bw, by, a.right, a.bottom), "TORNA IN LAGUNA", 0, "home", "dov'eri prima")) { RaceRun.leave(); return }
    }

    private fun friendList(W: Float, H: Float) {
        val codes = Settings.friends.split(';').mapNotNull { val q = it.split('='); if (Lobby.validCode(q[0])) q[0] to q.getOrElse(1) { "" } else null }; val t = System.currentTimeMillis(); if (t - asked > 8000L) { asked = t; Lobby.refreshFriends(codes.map { it.first }) }
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(190, 2, 8, 16); c.drawRect(0f, 0f, W, H, ink.fill); val l = codes.map { (k, n) -> Triple(k, n, Lobby.friends.firstOrNull { it.code == k }) }.sortedByDescending { it.third?.online == true }.take(5); val r = RectF(W / 2 - 220 * dp, H / 2 - (56 + l.size.coerceAtLeast(1) * 44) * dp / 2 - 8 * dp, W / 2 + 220 * dp, H / 2 + (56 + l.size.coerceAtLeast(1) * 44) * dp / 2); ink.panel(r, 22 * dp); ink.label("Invita un amico", r.left + 20 * dp, r.top + 29 * dp, 19f, Theme.TEXT, face = Theme.black)
        if (l.isEmpty()) words("Non hai ancora amici: aggiungili con il loro codice da Gioca online.", r.left + 20 * dp, r.top + 48 * dp, r.width() - 40 * dp, 36 * dp, 12.5f, 10f, Theme.TEXT_DIM)
        for ((i, f) in l.withIndex()) { val y = r.top + (48 + i * 44) * dp; val on = f.third?.online == true; ink.fill.color = if (on) Color.rgb(90, 240, 150) else Theme.TEXT_FAINT; c.drawCircle(r.left + 26 * dp, y + 17 * dp, 4.5f * dp, ink.fill); ink.label((f.third?.name ?: "").ifBlank { f.second.ifBlank { f.first } }, r.left + 40 * dp, y + 22 * dp, 14f, if (on) Theme.TEXT else Theme.TEXT_DIM, face = Theme.black)
            if (on) { val told = sent[f.first]?.let { t - it < 20_000L } == true; if (gui.button(RectF(r.right - 118 * dp, y, r.right - 16 * dp, y + 35 * dp), if (told) "INVITATO" else "INVITA", if (told) 0 else 1) && !told) { sent[f.first] = t; RaceRun.invite(f.first) } } else ink.label("non è online", r.right - 20 * dp, y + 21 * dp, 11f, Theme.TEXT_FAINT, Paint.Align.RIGHT) }
        gui.tappedAnywhere()?.let { if (!r.contains(it.x, it.y)) friends = false }
    }
    private val sent = HashMap<String, Long>()
}

/** a friend's call to a race, over whatever is on the screen */
class RaceInviteCard(private val ink: Ink) {
    private val yes = RectF(); private val no = RectF(); val on get() = RaceRun.invite != null && !RaceRun.locked
    fun draw(W: Float, H: Float, u: Float) {
        val v = RaceRun.invite; if (v == null || !on) { yes.setEmpty(); no.setEmpty(); return }; val r = RaceRoute.of(v.routeId); val was = ink.dp; ink.dp = u; val c = ink.c; val w = min(W - 24 * u, 440 * u); val k = ((System.currentTimeMillis() - RaceRun.inviteAt) / 260f).coerceIn(0f, 1f); val y = 10 * u - (1f - k) * 96 * u; val b = RectF(W / 2 - w / 2, y, W / 2 + w / 2, y + 82 * u)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(120, 0, 0, 0); c.drawRoundRect(RectF(b.left, b.top + 3 * u, b.right, b.bottom + 5 * u), 18 * u, 18 * u, ink.fill); ink.panel(b, 18 * u, if (r?.night == true) RaceMap.NIGHT else Theme.YELLOW); ink.badge(b.left + 27 * u, b.top + 25 * u, 15 * u, if (r?.night == true) RaceMap.NIGHT else Theme.YELLOW, "flag")
        fit("${v.from} ti sfida", b.left + 52 * u, b.top + 21 * u, w - 66 * u, 15f, Theme.TEXT, Theme.black); fit((r?.name ?: "Gara") + (r?.let { " · " + RaceMap.HARD[it.hard].lowercase() + " · " + RaceMap.len(it.length) } ?: "") + (if (v.fee > 0) " · quota ${Jobs.money(v.fee)}" else " · gratis"), b.left + 52 * u, b.top + 37 * u, w - 66 * u, 11.5f, Theme.TEXT_DIM, Theme.condensedBold)
        val busy = GameState.taxiOn || com.blazebaal.venice.jobs.JobBook.active != null; val h = 27 * u; val by = b.bottom - h - 8 * u; no.set(b.left + 14 * u, by, b.left + 14 * u + w * 0.3f, by + h); yes.set(no.right + 10 * u, by, b.right - 14 * u, by + h)
        ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(no, h / 2, h / 2, ink.fill); ink.label("NO, GRAZIE", no.centerX(), no.centerY() + 4 * u, 11f, Theme.TEXT, Paint.Align.CENTER, Theme.black); ink.fill.color = Theme.YELLOW; c.drawRoundRect(yes, h / 2, h / 2, ink.fill); fit(if (busy) "FINISCI IL TURNO ED ENTRA" else "ENTRA", yes.centerX(), yes.centerY() + 4 * u, yes.width() - 16 * u, 11.5f, Theme.INK, Theme.black, Paint.Align.CENTER); ink.dp = was
    }
    private fun fit(t: String, x: Float, y: Float, w: Float, size: Float, col: Int, face: Typeface, al: Paint.Align = Paint.Align.LEFT) { var z = size; while (z > 7f && ink.width(t, z, face) > w) z -= 0.25f; ink.label(t, x, y, z, col, al, face) }
    /** true: the tap was its own */ fun down(x: Float, y: Float): Int { if (!on) return 0; if (yes.contains(x, y)) { RaceRun.accept(); return 2 }; if (no.contains(x, y)) { RaceRun.decline(); return 1 }; return 0 }
}
