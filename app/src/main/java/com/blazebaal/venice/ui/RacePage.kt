// The GARE page: quick join, the open lobbies, making one's own; the lobby with its course on the satellite map (the line, the gates, a marker that flies along
// it and the navigator's bar as it will be), who is in with which boat; the race's standings, the podium. What it shows and asks for is jobs/RaceRun's.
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
    fun colour(r: RaceRoute) = if (r.night) NIGHT else LINE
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
    /** the course's marks: where one signs up */
    fun marks(): List<RaceRoute> = RaceRoute.all.filter { !it.night || RaceRun.nightNow() }
}

class RacePage(private val ctx: Context, private val ink: Ink, private val gui: Gui) {
    private val dp get() = ink.dp; private val c get() = ink.c
    var onClose: () -> Unit = {}; var onJobs: () -> Unit = {}; /** into the public lagoon */ var onOnline: () -> Unit = {}; var redraw: () -> Unit = {}
    private enum class View { HOME, CREATE, LOBBY, RACE, PODIUM }
    private var make = false; private var pick = ""; private var chosen = ""; private var paid = false; private var closedOne = false; private var scroll = 0f; private var friends = false; private var asked = 0L; private var last = View.HOME; private var kind = 0
    /** which course the page opens on (one drove up to its mark) */ fun openOn(id: String) { pick = id; make = true; kind = 0; scroll = 0f; mapOf_ = "" }
    fun reset() { make = false; chosen = ""; scroll = 0f; friends = false; mapOf_ = "" }
    fun back(): Boolean { if (friends) { friends = false; return true }; if (RaceRun.view.step == RaceRun.Step.NONE && RaceRun.result == null && make) { make = false; scroll = 0f; return true }; return false }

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
    private fun fit(r: RaceRoute, b: RectF, top: Float) { val w = max(120f, r.box[2] - r.box[0]); val h = max(120f, r.box[3] - r.box[1]); ms = min((b.width() - 54 * dp) / w, (b.height() - top - (if (b.height() < 190 * dp) 20 else 50) * dp) / h).coerceIn(0.03f * dp, 4f * dp); mx = (r.box[0] + r.box[2]) / 2; my = (r.box[1] + r.box[3]) / 2 + (top - 8 * dp) / 2 / ms; own = false }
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
        box.setEmpty(); ink.backdrop(W, H, 238); val v = RaceRun.view; val res = RaceRun.result
        val now = when { res != null && RaceRun.ended != null -> View.PODIUM; v.step == RaceRun.Step.LOBBY || v.step == RaceRun.Step.COUNT -> View.LOBBY; v.step == RaceRun.Step.RACE || v.step == RaceRun.Step.DONE && v.race?.live == true -> View.RACE; v.step == RaceRun.Step.DONE && v.race?.over == true && v.me != null -> View.PODIUM; make -> View.CREATE; else -> View.HOME }
        if (now != last) { last = now; scroll = 0f; gui.stopFling(); friends = false }
        if (gui.topBar(when (now) { View.HOME -> "Gare"; View.CREATE -> "Scegli il percorso"; View.LOBBY -> "In attesa"; View.RACE -> "In gara"; View.PODIUM -> "Arrivo" }, W, m, if (now == View.CREATE) "Indietro" else "Fine") && !friends) { if (now == View.CREATE) { make = false; scroll = 0f } else { if (now == View.PODIUM) RaceRun.closeResult(); onClose() }; return }
        if (now == View.HOME) { val x = m + 4 * dp + ink.width("Gare", 26f, Theme.black) + 18 * dp; val q = RectF(x, m + 2 * dp, x + 92 * dp, m + 34 * dp); ink.panel(q, q.height() / 2); ink.icon("jobs", q.left + 18 * dp, q.centerY(), Theme.ACCENT, 0.65f); ink.label("Lavori", q.left + 34 * dp, q.centerY() + 4.3f * dp, 12f, Theme.TEXT, face = Theme.black); if (gui.tapped(q)) { onJobs(); return } }
        val a = RectF(m, m + 46 * dp, W - m, H - m * 0.7f); val g = 12 * dp; val lw = (a.width() - g) * 0.46f; val L = RectF(a.left, a.top, a.left + lw, a.bottom); val R = RectF(L.right + g, a.top, a.right, a.bottom)
        if (RaceRoute.all.isEmpty()) { words("Carico i percorsi...", L.left, L.top + 20 * dp, lw, 30 * dp, 15f, 11f, Theme.TEXT_DIM); return }
        when (now) { View.HOME -> home(L, R, v); View.CREATE -> create(L, R, v); View.LOBBY -> lobby(L, R, v); View.RACE -> running(L, R, v); View.PODIUM -> podium(L, R, v) }
        if (friends) friendList(W, H)
    }
    private fun near() = RaceMap.marks().minByOrNull { hypot(it.mark[0] - GameState.x, it.mark[1] - GameState.y) } ?: RaceRoute.all[0]
    /** a list one can push: [n] rows of [rh]; draws those in sight */
    private fun list(b: RectF, n: Int, rh: Float, row: (Int, RectF) -> Unit) { val total = n * rh; scroll = (scroll + gui.consumeScrollIn(b)).coerceIn(min(0f, b.height() - total), 0f); val sv = c.save(); c.clipRect(b.left - 2 * dp, b.top, b.right + 2 * dp, b.bottom); for (i in 0 until n) { val y = b.top + scroll + i * rh; if (y + rh < b.top || y > b.bottom) continue; row(i, RectF(b.left, y, b.right, y + rh - 7 * dp)) }; c.restoreToCount(sv) }
    private fun visible(r: RectF, b: RectF) = r.centerY() > b.top && r.centerY() < b.bottom

    private fun home(L: RectF, R: RectF, v: RaceRun.View) {
        val bh = 48 * dp; val g = 9 * dp
        if (!v.ready) { // alone, or with a server that knows no races yet
            val on = Settings.online && Online.room.isNotEmpty()
            words(if (on && !v.linked) "Mi collego alla laguna..." else if (on) "Le gare con gli altri non sono ancora attive su questo server" else "Per correre con gli altri entra nella laguna", L.left, L.top + 2 * dp, L.width(), 38 * dp, 15f, 11f, Theme.TEXT, Theme.black)
            words(if (on && !v.linked) "Le gare aperte arrivano appena sei dentro. Intanto puoi provare un percorso da solo." else if (on) "Appena viene aggiornato le trovi qui. Intanto puoi provare tutti i percorsi da solo, contro il cronometro." else "Intanto puoi provare tutti i percorsi da solo, contro il cronometro: il tempo resta tuo.", L.left, L.top + 42 * dp, L.width(), 40 * dp, 12f, 9f, Theme.TEXT_DIM)
            if (!on && gui.button(RectF(L.left, L.top + 88 * dp, L.right, L.top + 88 * dp + bh), "GIOCA ONLINE", 1, "globe")) { onOnline(); return }
            val y = L.top + 88 * dp + (if (on) 0f else bh + g); if (gui.button(RectF(L.left, y, L.right, y + bh), "PROVA UN PERCORSO", if (on) 1 else 0, "flag")) { make = true; scroll = 0f; pick = near().id; return }
            map(R, RaceRoute.of(chosen) ?: near(), null); return }
        if (gui.button(RectF(L.left, L.top, L.centerX() - g / 2, L.top + bh), "GARA VELOCE", 1, "bolt")) { RaceRun.quick(); return }
        if (gui.button(RectF(L.centerX() + g / 2, L.top, L.right, L.top + bh), "CREA GARA", 0, "plus")) { make = true; scroll = 0f; pick = near().id; return }
        val l = v.list.filter { !it.over && (!it.private || it.men.any { m -> m.tag == v.me?.tag }) }.sortedWith(compareBy({ it.state }, { it.route?.hard ?: 9 })); ink.label(if (l.isEmpty()) "NESSUNA GARA APERTA" else "GARE APERTE", L.left + 2 * dp, L.top + bh + 22 * dp, 11f, Theme.TEXT_DIM, face = Theme.black, spacing = 0.1f)
        val b = RectF(L.left, L.top + bh + 30 * dp, L.right, L.bottom); val sel = RaceRoute.of(chosen)
        if (l.isEmpty()) { words("Creane una: chi è nella laguna la vede qui e può entrare. Si parte anche da soli.", b.left, b.top + 2 * dp, b.width(), 50 * dp, 13f, 10f, Theme.TEXT_DIM) }
        else list(b, l.size, 76 * dp) { i, r -> val q = l[i]; val rt = q.route; if (rt != null) { val on = chosen == rt.id; ink.panel(r, 14 * dp, if (on) RaceMap.colour(rt) else Theme.EDGE); val bt = RectF(r.right - 88 * dp, r.top + 16 * dp, r.right - 9 * dp, r.bottom - 16 * dp); val w = bt.left - r.left - 22 * dp
            words(rt.name, r.left + 13 * dp, r.top + 8 * dp, w, 20 * dp, 15f, 10f, Theme.TEXT, Theme.black); dots(r.left + 17 * dp, r.top + 34 * dp, rt.hard); ink.label("${RaceMap.len(rt.length)} · ${q.men.count { it.out.isEmpty() }}/${rt.seats} barche", r.left + 68 * dp, r.top + 38 * dp, 10.5f, Theme.TEXT_DIM)
            words((if (q.fee > 0) "Quota ${euro(q.fee)}" else "Gratis") + " · 1° ${euro(q.prize(1))} · di " + (q.men.firstOrNull { it.seat == q.host }?.name ?: "—"), r.left + 13 * dp, r.top + 47 * dp, w, 16 * dp, 10.5f, 8f, if (rt.night) RaceMap.NIGHT else Theme.YELLOW)
            if (q.lobby) { if (gui.button(bt, "ENTRA", 1) && visible(r, b)) { chosen = rt.id; RaceRun.join(q.id) } } else if (gui.button(bt, "GUARDA") && visible(r, b)) { val s = rt.crowd.minByOrNull { hypot(it[0] - GameState.x, it[1] - GameState.y) } ?: rt.start; GameState.setWaypoint(s[0], s[1], "Gara: ${rt.name}"); onClose() }
            if (visible(r, b) && gui.tapped(r)) { chosen = rt.id } } }
        val rt = sel ?: l.firstOrNull()?.route ?: near(); map(RectF(R.left, R.top, R.right, R.bottom - 40 * dp), rt, l.firstOrNull { it.routeId == rt.id }); info(RectF(R.left, R.bottom - 34 * dp, R.right, R.bottom), rt)
    }
    /** a course in two lines */
    private fun info(b: RectF, r: RaceRoute) { ink.label(r.name, b.left + 2 * dp, b.top + 13 * dp, 14f, Theme.TEXT, face = Theme.black); val w = ink.width(r.name, 14f, Theme.black); dots(b.left + w + 16 * dp, b.top + 8.5f * dp, r.hard); ink.label(RaceMap.HARD[r.hard], b.left + w + 64 * dp, b.top + 12.5f * dp, 10.5f, RaceMap.hard(r.hard))
        words("${r.kind.label} · ${r.where} · " + (if (r.laps > 1) "${r.laps} giri · " else "") + "${RaceMap.len(r.length)} · ${r.gates.size - (if (r.loop) 0 else 1)} porte" + (if (r.air < 90f) " · ponti ${String.format(java.util.Locale.ITALY, "%.1f", r.air)} m" else ""), b.left + 2 * dp, b.top + 18 * dp, b.width(), 15 * dp, 11f, 8f, Theme.TEXT_DIM) }

    private val kinds = listOf("Tutte", "Laguna", "Canali", "Sprint", "Notte")
    private fun create(L: RectF, R: RectF, v: RaceRun.View) {
        kind = gui.segmented(RectF(L.left, L.top, L.right, L.top + 32 * dp), kinds, kind).also { if (it != kind) scroll = 0f }
        val all = RaceRoute.all.filter { when (kind) { 1 -> !it.night && (it.kind == RaceRoute.Kind.CIRCUIT || it.kind == RaceRoute.Kind.RUN || it.kind == RaceRoute.Kind.ENDURANCE); 2 -> !it.night && it.kind == RaceRoute.Kind.CITY; 3 -> !it.night && it.kind == RaceRoute.Kind.SPRINT; 4 -> it.night; else -> true } }
        val night = RaceRun.nightNow(); val b = RectF(L.left, L.top + 40 * dp, L.right, L.bottom); if (RaceRoute.of(pick) == null) pick = near().id
        list(b, all.size, 58 * dp) { i, r -> val q = all[i]; val on = q.id == pick; val shut = q.night && !night || !RaceRun.fits(q); ink.panel(r, 13 * dp, if (on) RaceMap.colour(q) else Theme.EDGE, if (on) Theme.GLASS_HI else Theme.CARD); val w = r.width() - 112 * dp
            words(q.name, r.left + 12 * dp, r.top + 7 * dp, w, 18 * dp, 14f, 10f, if (shut) Theme.TEXT_DIM else Theme.TEXT, Theme.black); words(if (q.night && !night) "Clandestina: solo dalle 20 alle 6" else if (!RaceRun.fits(q)) "Ponti troppo bassi per la tua barca" else "${q.where} · ${RaceMap.len(q.length)}", r.left + 12 * dp, r.top + 27 * dp, w, 16 * dp, 10.5f, 8f, if (shut) Color.rgb(255, 150, 60) else if (q.night) RaceMap.NIGHT else Theme.TEXT_DIM)
            dots(r.right - 50 * dp, r.top + 15 * dp, q.hard); val best = RaceRun.best(q.id); ink.label(if (best > 0) "tuo ${RaceMap.time(best)}" else "mai corsa", r.right - 11 * dp, r.bottom - 11 * dp, 10f, if (best > 0) Theme.YELLOW else Theme.TEXT_FAINT, Paint.Align.RIGHT)
            if (visible(r, b) && gui.tapped(r)) { pick = q.id; paid = false } }
        val r = RaceRoute.of(pick) ?: return; val low = 146 * dp; map(RectF(R.left, R.top, R.right, R.bottom - low), r, null); val y = R.bottom - low + 7 * dp; info(RectF(R.left, y, R.right, y + 32 * dp), r)
        RaceRun.records(r.id); val fee = RacePrize.fee(r.par, r.hard, r.night); val half = R.width() * 0.5f; val y2 = y + 40 * dp
        // what it costs and what it gives, before anything is decided
        if (r.night) paid = true; val seg = RectF(R.left, y2, R.left + half - 8 * dp, y2 + 28 * dp)
        if (r.night) words("Quota ${euro(fee)} · se la polizia ti prende: multa ${euro(RacePrize.fine(r.par, r.hard))}", seg.left + 2 * dp, seg.top + 2 * dp, seg.width(), 28 * dp, 11f, 8.5f, RaceMap.NIGHT) else paid = gui.segmented(seg, listOf("Gratis", "Quota ${euro(fee)}"), if (paid) 1 else 0) == 1
        closedOne = gui.segmented(RectF(seg.left, seg.bottom + 6 * dp, seg.right, seg.bottom + 32 * dp), listOf("Aperta a tutti", "Solo invitati"), if (closedOne) 1 else 0) == 1
        prizes(RectF(R.left + half, y2 - 2 * dp, R.right, y2 + 60 * dp), r, if (paid) fee else 0L, r.seats, "Premi con ${r.seats} barche")
        val bh = 34 * dp; val by = R.bottom - bh; val can = v.ready && RaceRun.fits(r) && (!r.night || night)
        if (gui.button(RectF(R.left, by, R.left + half - 5 * dp, R.bottom), "PROVA DA SOLO", if (can) 0 else 1)) { if (RaceRun.fits(r) && (!r.night || night)) { RaceRun.practice(r.id); onClose() } else RaceRun.practice(r.id) }
        if (gui.button(RectF(R.left + half + 5 * dp, by, R.right, R.bottom), "CREA LA GARA", if (can) 1 else 0)) { if (!v.ready && !(Settings.online && Online.room.isNotEmpty())) onOnline() else RaceRun.create(r.id, paid, closedOne) }
    }
    private fun prizes(b: RectF, r: RaceRoute, fee: Long, n: Int, title: String) { ink.label(title, b.left, b.top + 9 * dp, 9.5f, Theme.TEXT_DIM); val rows = min(n, 6); val cw = b.width() / 3
        for (i in 0 until rows) { val x = b.left + (i % 3) * cw; val y = b.top + (27 + (i / 3) * 22) * dp; val col = when (i) { 0 -> Color.rgb(255, 214, 80); 1 -> Color.rgb(214, 224, 234); 2 -> Color.rgb(226, 156, 96); else -> Theme.TEXT_DIM }; ink.label("${i + 1}°", x, y, 11f, col, face = Theme.black); words(euro(RacePrize.prize(r.par, r.hard, r.night, fee, i + 1, n)), x + 17 * dp, y - 10 * dp, cw - 20 * dp, 14 * dp, 11.5f, 8f, Theme.TEXT, Theme.condensedBold) } }

    private fun left(ms: Double) = max(0, ceil(ms / 1000.0).toInt())
    private fun lobby(L: RectF, R: RectF, v: RaceRun.View) {
        val q = v.race ?: return; val r = q.route ?: return; val me = v.me ?: return; val now = Wire.now(); val go = v.step == RaceRun.Step.COUNT
        words(r.name, L.left + 2 * dp, L.top, L.width(), 22 * dp, 18f, 12f, if (r.night) RaceMap.NIGHT else Theme.TEXT, Theme.black)
        val say = if (go) "Si parte tra ${left(v.toGo * 1000.0)}" else if (q.waitUntil > 0) "Si parte tra ${left(q.waitUntil - now)} s, o appena siete tutti pronti" else if (q.men.size < 2) "Aspetto gli altri. Se sei pronto si parte anche da solo" else "Si parte appena siete tutti pronti"
        words(say, L.left + 2 * dp, L.top + 23 * dp, L.width(), 17 * dp, 12f, 9f, if (go) Theme.YELLOW else Theme.TEXT_DIM)
        val bh = 44 * dp; val b = RectF(L.left, L.top + 46 * dp, L.right, L.bottom - bh - 72 * dp); val men = q.men.filter { it.out.isEmpty() }
        list(b, men.size, 45 * dp) { i, w -> val p = men[i]; val mine = p.tag == me.tag; ink.panel(w, 12 * dp, if (p.ready) Color.argb(200, 90, 240, 150) else Theme.EDGE); ink.fill.style = Paint.Style.FILL; ink.fill.color = if (p.ready) Color.rgb(90, 240, 150) else Color.argb(90, 255, 255, 255); c.drawCircle(w.left + 15 * dp, w.centerY(), 5 * dp, ink.fill)
            words(p.name + (if (mine) " (tu)" else "") + (if (p.seat == q.host) " · ospite" else ""), w.left + 30 * dp, w.top + 5 * dp, w.width() * 0.52f, 16 * dp, 13f, 9f, if (mine) Theme.YELLOW else Theme.TEXT, Theme.black); words(boatName(p.boat) + " · ${p.top} km/h", w.left + 30 * dp, w.top + 21 * dp, w.width() * 0.6f, 14 * dp, 10f, 7.5f, Theme.TEXT_DIM); ink.label(if (p.ready) "PRONTO" else "NON PRONTO", w.right - 11 * dp, w.centerY() + 4 * dp, 10f, if (p.ready) Color.rgb(90, 240, 150) else Theme.TEXT_FAINT, Paint.Align.RIGHT, Theme.black) }
        prizes(RectF(L.left + 2 * dp, L.bottom - bh - 66 * dp, L.right, L.bottom - bh - 8 * dp), r, q.fee, max(1, men.size), (if (q.fee > 0) "Quota ${euro(q.fee)}, si paga alla partenza" else "Gara gratis") + " · premi in ${men.size}")
        val g = 8 * dp; val bw = (L.width() - 2 * g) / 3; val by = L.bottom - bh
        if (!go) { if (gui.button(RectF(L.left, by, L.left + bw, L.bottom), if (me.ready) "ASPETTA" else "PRONTO", if (me.ready) 0 else 1)) RaceRun.ready(!me.ready)
            if (gui.button(RectF(L.left + bw + g, by, L.left + 2 * bw + g, L.bottom), "INVITA")) { friends = true; asked = 0L } }
        if (gui.button(RectF(L.right - bw, by, L.right, L.bottom), "ESCI", 2)) { RaceRun.leave(); return }
        map(RectF(R.left, R.top, R.right, R.bottom - 40 * dp), r, null); info(RectF(R.left, R.bottom - 34 * dp, R.right, R.bottom), r)
    }
    private fun standings(b: RectF, l: List<Racer>, me: Racer?, r: RaceRoute, q: RaceInfo, first: Int = 1) { list(b, l.size, 36 * dp) { i, w -> val p = l[i]; val mine = p.tag == me?.tag; ink.panel(w, 10 * dp, if (mine) Theme.YELLOW else Theme.EDGE); val out = p.out.isNotEmpty(); val n = if (p.place > 0) p.place else i + first; ink.label(if (out) "—" else "$n°", w.left + 11 * dp, w.centerY() + 5 * dp, 14f, if (out) Theme.TEXT_FAINT else if (n == 1) Theme.YELLOW else Theme.TEXT, face = Theme.black)
            words(p.name, w.left + 38 * dp, w.top + 4 * dp, w.width() * 0.45f, 15 * dp, 12.5f, 9f, if (mine) Theme.YELLOW else if (out) Theme.TEXT_DIM else Theme.TEXT, Theme.black); ink.label(boatName(p.boat) + (if (p.pen > 0) " · +${p.pen / 1000} s" else ""), w.left + 38 * dp, w.bottom - 4.5f * dp, 8.5f, Theme.TEXT_DIM)
            ink.label(if (out) p.out else if (p.end > 0) RaceMap.time(p.end) else "porta ${min(p.done + 1, r.total)} di ${r.total}", w.right - 10 * dp, w.centerY() + 4 * dp, if (out) 9.5f else 12f, if (out) Theme.RED else if (p.end > 0) Theme.TEXT else Theme.TEXT_DIM, Paint.Align.RIGHT) } }
    private fun running(L: RectF, R: RectF, v: RaceRun.View) { val q = v.race ?: return; val r = q.route ?: return; words(r.name, L.left + 2 * dp, L.top, L.width(), 22 * dp, 18f, 12f, Theme.TEXT, Theme.black); val bh = 44 * dp; standings(RectF(L.left, L.top + 28 * dp, L.right, L.bottom - bh - 8 * dp), v.order, v.me, r, q)
        val g = 8 * dp; val bw = (L.width() - 2 * g) / 3; val by = L.bottom - bh; if (gui.button(RectF(L.left, by, L.left + bw, L.bottom), "CONTINUA", 1)) { onClose(); return }; if (v.step != RaceRun.Step.RACE) { map(R, r, q); return }; if (gui.button(RectF(L.left + bw + g, by, L.left + 2 * bw + g, L.bottom), "ALLA PORTA", 0, null, "+5 secondi")) { RaceRun.back(); onClose(); return }; if (gui.button(RectF(L.right - bw, by, L.right, L.bottom), "RITIRATI", 2, null, if (q.fee > 0) "perdi la quota" else null)) { RaceRun.leave(); onClose(); return }; map(R, r, q) }

    private fun podium(L: RectF, R: RectF, v: RaceRun.View) {
        val z = RaceRun.result; val q = RaceRun.ended ?: v.race ?: return; val r = q.route ?: return; val men = q.men.filter { it.slot >= 0 }.sortedWith(compareBy<Racer> { if (it.end > 0) 0 else if (it.out.isEmpty()) 1 else 2 }.thenBy { it.end }.thenByDescending { it.done }); val me = v.me ?: q.men.firstOrNull(); val solo = q.id.startsWith("solo")
        val t = if (z == null) r.name else if (z.fine > 0) "Fermato dalla polizia" else if (z.place > 0) (if (solo) RaceMap.time(z.ms) else "${z.place}° su ${max(1, q.n)}") else "Fuori gara"; words(t, L.left + 2 * dp, L.top - 2 * dp, L.width(), 32 * dp, 26f, 16f, if (z != null && z.place == 1) Theme.YELLOW else Theme.TEXT, Theme.black)
        val g0 = RaceRun.gain; words(if (z == null) "" else if (solo) (if (RaceRun.record) "È il tuo nuovo record su ${r.name}" else "Il tuo record: ${RaceMap.time(RaceRun.best(r.id))}") else if (z.fine > 0) "Multa ${euro(z.fine)}, premio perso" else if (z.prize > 0) "Hai vinto ${euro(z.prize)}" + (if (RaceRun.record) " · nuovo record tuo" else "") else "Nessun premio", L.left + 2 * dp, L.top + 32 * dp, L.width(), 18 * dp, 13f, 9f, if (g0 < 0) Theme.RED else Theme.YELLOW)
        val bh = 44 * dp; val g = 8 * dp; standings(RectF(L.left, L.top + 56 * dp, L.right, L.bottom - bh - 8 * dp), men, me, r, q); val bw = (L.width() - 2 * g) / 3; val by = L.bottom - bh
        if (gui.button(RectF(L.left, by, L.left + bw, L.bottom), "RIVINCITA", 1)) { RaceRun.again(); if (solo) onClose(); return }; if (RaceRun.hasHome && gui.button(RectF(L.left + bw + g, by, L.left + 2 * bw + g, L.bottom), "RIPORTAMI", 0, null, "dov'ero prima")) { RaceRun.home(); RaceRun.leave(); onClose(); return }; if (gui.button(RectF(L.right - bw, by, L.right, L.bottom), "ESCI")) { RaceRun.closeResult(); RaceRun.leave(); onClose(); return }
        // the three steps, then the best times ever
        val top = R.top; val h = R.height() * 0.52f; val sw = min(R.width() / 3.3f, 120 * dp); val cx = R.centerX(); ink.panel(RectF(R.left, top, R.right, top + h), 16 * dp)
        for ((i, p) in listOf(1, 0, 2).withIndex()) { val n = p; val x = cx + (i - 1) * sw; val hh = h * (if (n == 0) 0.50f else if (n == 1) 0.38f else 0.28f); val col = when (n) { 0 -> Color.rgb(255, 206, 60); 1 -> Color.rgb(196, 208, 220); else -> Color.rgb(212, 140, 84) }; val s = RectF(x - sw / 2 + 3 * dp, top + h - hh, x + sw / 2 - 3 * dp, top + h - 6 * dp); ink.fill.style = Paint.Style.FILL; ink.fill.color = col; c.drawRoundRect(s, 8 * dp, 8 * dp, ink.fill); ink.label("${n + 1}", x, s.top + 26 * dp, 22f, Theme.INK, Paint.Align.CENTER, Theme.black)
            men.getOrNull(n)?.takeIf { it.end > 0 }?.let { m -> words(m.name, x - sw / 2, s.top - 36 * dp, sw, 16 * dp, 13f, 9f, if (m.tag == me?.tag) Theme.YELLOW else Theme.TEXT, Theme.black, true); words(RaceMap.time(m.end), x - sw / 2, s.top - 19 * dp, sw, 15 * dp, 12f, 9f, Theme.TEXT_DIM, center = true) } }
        RaceRun.records(r.id); val b = RectF(R.left, top + h + 8 * dp, R.right, R.bottom); ink.panel(b, 16 * dp); ink.label("RECORD · ${r.name.uppercase()}", b.left + 14 * dp, b.top + 17 * dp, 10f, Theme.TEXT_DIM, face = Theme.black, spacing = 0.06f); val rec = RaceRun.board[r.id] ?: emptyList(); val rh = 17 * dp; val rows = ((b.height() - 30 * dp) / rh).toInt()
        if (rec.isEmpty()) ink.label("Nessun tempo ancora", b.left + 14 * dp, b.top + 38 * dp, 12f, Theme.TEXT_DIM); for (i in 0 until min(rows, rec.size)) { val e = rec[i]; val y = b.top + 35 * dp + i * rh; ink.label("${i + 1}", b.left + 14 * dp, y, 12f, if (i == 0) Theme.YELLOW else Theme.TEXT_DIM, face = Theme.black); ink.label(e.first, b.left + 34 * dp, y, 12f, Theme.TEXT); ink.label(boatName(e.second), b.left + b.width() * 0.45f, y, 10f, Theme.TEXT_DIM); ink.label(RaceMap.time(e.third), b.right - 14 * dp, y, 12f, Theme.TEXT, Paint.Align.RIGHT, Theme.black) }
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
