// What a race puts on the screen: top centre, where the jobs have their banner, the place, the lap, the gaps, the way to the next gate; the countdown; the button back
// to the last gate, only when it is of use. Off the way ahead always. Nothing at all when there is no race.
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.RaceRun
import kotlin.math.*

class RaceHud(private val ink: Ink) {
    private val back = RectF(); private val pill = RectF(); private val prev = RectF(); private val next = RectF(); private val exit = RectF(); private val how = RectF(); private val telly = RectF(); private val quit = RectF(); private val stay = RectF(); private var quitAt = 0L; private var rot = Float.NaN; /** where its bar ends, 0 none */ var bottom = 0f; private set; private var nearId = ""; private var openedAt = ""; /** the page is to open on this course */ @Volatile var openOn = ""
    private var place = 0; private var placeAt = 0L; private var said = ""; private var saidAt = 0L
    private fun clear() { bottom = 0f; for (q in listOf(quit, stay, back, pill, prev, next, exit, how, telly)) q.setEmpty() }
    fun draw(lay: HudSafe.Layout) {
        clear(); val c = ink.c; val v = RaceRun.view; val now = System.currentTimeMillis(); val r = v.race?.route
        if (v.step == RaceRun.Step.COUNT && RaceRun.film == RaceRun.Film.LINE) { if (r != null) line(lay, v, now); return }
        if (v.step == RaceRun.Step.RACE) { if (r != null) Hud.at("striscione") { bar(c, lay, v, r, now) }; return }
        if (v.step == RaceRun.Step.DONE || RaceRun.apart) return
        if ((v.step == RaceRun.Step.LOBBY || v.step == RaceRun.Step.COUNT) && r != null) { val q = v.race!!; one(lay, if (v.step == RaceRun.Step.LOBBY) "GARA IN ATTESA" else "SI PARTE", r.name + " · " + q.men.size + (if (q.men.size == 1) " barca" else " barche"), RaceMap.colour(r)); return }
        // the mark of an illegal one close by: one drives up to it, slowly, and its page opens; from a little farther a tap does it. (The others are entered from their page)
        if (!RaceRun.nightNow() || com.blazebaal.venice.jobs.JobBook.active != null || GameState.taxiOn || GameState.wrecked) return
        val m = RaceRoute.all.filter { it.night }.minByOrNull { hypot(it.mark[0] - GameState.x, it.mark[1] - GameState.y) } ?: return; val d = hypot(m.mark[0] - GameState.x, m.mark[1] - GameState.y); if (d > 60f) openedAt = ""; if (d > 45f) return
        nearId = m.id; if (d < 13f && GameState.speedKmh < 9f && openedAt != m.id && Controls.screen == Screen.NONE) { openedAt = m.id; openOn = m.id; Controls.screen = Screen.RACE; return }
        one(lay, "GARA CLANDESTINA", m.name + " · " + RaceMap.HARD[m.hard].lowercase(), RaceMap.colour(m))
    }
    private inline fun lit(s: Float, f: () -> Unit) { ink.text.setShadowLayer(8 * s, 0f, 2 * s, Color.argb(200, 0, 0, 0)); f(); ink.text.clearShadowLayer() }
    /** the way out of a race, always in sight: a small button that asks once before it does it */
    private fun way(x: Float, y: Float, s: Float, v: RaceRun.View, now: Long) {
        if (press) { press = false; quit.set(x, y, x + 60 * s, y + 30 * s); down(quit.centerX(), quit.centerY()) }
        if (now - quitAt < 5000L) { val lost = v.step == RaceRun.Step.RACE && (v.race?.fee ?: 0) > 0; quit.set(x, y, x + 128 * s, y + 40 * s); stay.set(quit.right + 6 * s, y, quit.right + 66 * s, y + 40 * s); ink.glass(quit, 14 * s, Color.argb(240, 176, 34, 36)); ink.label("SÌ, ABBANDONA", quit.centerX(), quit.centerY() + (if (lost) -1f else 4.5f) * s, 12f, Theme.TEXT, Paint.Align.CENTER, Theme.black); if (lost) ink.label("perdi la quota", quit.centerX(), quit.bottom - 7 * s, 9f, Theme.TEXT, Paint.Align.CENTER); ink.glass(stay, 14 * s); ink.label("NO", stay.centerX(), stay.centerY() + 4.5f * s, 13f, Theme.TEXT, Paint.Align.CENTER, Theme.black) }
        else { quit.set(x, y, x + 106 * s, y + 34 * s); ink.glass(quit, 14 * s); ink.icon("exit", quit.left + 17 * s, quit.centerY(), Theme.TEXT_DIM, 0.62f); ink.label("ABBANDONA", quit.left + 30 * s, quit.centerY() + 4 * s, 10.5f, Theme.TEXT, face = Theme.black) }
    }
    companion object { /** the filmed run presses the way out */ @Volatile var press = false }
    /** on the line, in one's own boat again: full throttle, then three, two, one */
    private fun line(lay: HudSafe.Layout, v: RaceRun.View, now: Long) {
        val s = lay.s; val cx = lay.w / 2; val cy = lay.h * 0.34f; val g = RaceRun.gas; val bx = lay.banner(true, true, false).box; Hud.at("striscione") { way(bx[0], bx[1], s, v, now) }
        if (g != null) { val p = 1f + 0.05f * sin(now / 110f); val mine = RaceRun.myGas; lit(s) { ink.label(if (mine) "MOTORE AL MASSIMO" else "GAS AL MASSIMO", cx, cy + 12 * s, (if (mine) 30f else 33f * p), if (mine) Color.rgb(110, 245, 150) else Theme.YELLOW, Paint.Align.CENTER, Theme.black, 0.02f)
                ink.label(if (mine) (if (g.first >= g.second) "si parte" else "tienilo giù: aspettiamo gli altri") else "leva tutta avanti: chi non lo fa parte più piano", cx, cy + 32 * s, 13f, Theme.TEXT, Paint.Align.CENTER) }
            if (g.second > 1) { val w = 13 * s; val x0 = cx - (g.second - 1) * w / 2; for (i in 0 until g.second) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(170, 0, 0, 0); ink.c.drawCircle(x0 + i * w, cy + 48 * s, 5.4f * s, ink.fill); ink.fill.color = if (i < g.first) Color.rgb(110, 245, 150) else Color.argb(120, 255, 255, 255); ink.c.drawCircle(x0 + i * w, cy + 48 * s, 4 * s, ink.fill) } } }
        else if (v.toGo < 3.2f) { val k = ceil(v.toGo).toInt().coerceIn(1, 3); val f = (1f - (k - v.toGo)).coerceIn(0f, 1f); lit(s) { ink.label("$k", cx, cy + 26 * s, 78f * (1f + 0.35f * f), Theme.YELLOW, Paint.Align.CENTER, Theme.black) } }
    }
    /** over a film: what it shows; for whoever watches, whom and how */
    fun film(lay: HudSafe.Layout) {
        clear(); val s = lay.s; val c = ink.c; val f = RaceRun.film; val v = RaceRun.view; val r = v.race?.route ?: RaceRun.showing ?: return; val now = System.currentTimeMillis(); val m = lay.margin; val dim = 1f - RaceRun.veil; if (Controls.screen != Screen.NONE || dim < 0.02f) return; fun fade(col: Int) = Color.argb((Color.alpha(col) * dim).toInt(), Color.red(col), Color.green(col), Color.blue(col))
        if (f == RaceRun.Film.LINE || f == RaceRun.Film.PREVIEW || f == RaceRun.Film.HOME) { val h = 30 * s; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.BLACK; c.drawRect(0f, 0f, lay.w, h * 0.55f, ink.fill); c.drawRect(0f, lay.h - h * 0.55f, lay.w, lay.h, ink.fill) }
        when (f) {
            RaceRun.Film.PREVIEW -> { val w = RaceRun.words; if (w != said) { said = w; saidAt = now }; val k = ((now - saidAt) / 420f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) }; lit(s) { ink.label(r.name.uppercase(), m + (k - 1f) * 30 * s, lay.h - m - 40 * s, 12f, fade(RaceMap.colour(r)), face = Theme.black, spacing = 0.12f); ink.label(w, m + (k - 1f) * 50 * s, lay.h - m - 16 * s, 27f, fade(Theme.TEXT), face = Theme.black) } }
            RaceRun.Film.LINE -> { lit(s) { ink.label((if (r.champ > 0) "EVENTO · " else "") + r.where.uppercase(), m, lay.h - m - 40 * s, 12f, fade(RaceMap.colour(r)), face = Theme.black, spacing = 0.12f); ink.label(r.name, m, lay.h - m - 16 * s, 27f, fade(Theme.TEXT), face = Theme.black); if (!RaceRun.skippable) Unit } }
            RaceRun.Film.HOME -> { val e = v.me?.end ?: 0; if (e > 0) lit(s) { val k = 1f + 0.4f * (1f - ((now - saidAt) / 300f).coerceIn(0f, 1f)); if (said != "home") { said = "home"; saidAt = now }; ink.label(if (v.order.size > 1) "${v.place}° POSTO" else "ARRIVO!", lay.w / 2, lay.h * 0.80f, 40f * k, fade(if (v.place == 1) Theme.YELLOW else Theme.TEXT), Paint.Align.CENTER, Theme.black); ink.label(RaceMap.time(e), lay.w / 2, lay.h * 0.80f + 22 * s, 18f, fade(Theme.TEXT), Paint.Align.CENTER, Theme.black) } }
            RaceRun.Film.WATCH -> watch(lay, v, r)
            else -> {}
        }
    }
    private fun watch(lay: HudSafe.Layout, v: RaceRun.View, r: RaceRoute) {
        val s = lay.s; val m = lay.margin; val c = ink.c; val q = v.list.lastOrNull(); val y = lay.h - m - 40 * s; val cx = lay.w / 2
        // who is where, at the left
        val men = v.list.lastOrNull { it.live }?.men?.filter { it.slot >= 0 }?.sortedWith(compareBy<Racer> { if (it.end > 0) 0 else if (it.out.isEmpty()) 1 else 2 }.thenBy { it.end }.thenByDescending { it.done }.thenBy { it.left }) ?: emptyList(); val top = m + 34 * s
        lit(s) { ink.label(r.name, m, m + 18 * s, 19f, Theme.TEXT, face = Theme.black) }; for ((i, p) in men.withIndex()) { val b = RectF(m, top + i * 23 * s, m + 176 * s, top + i * 23 * s + 21 * s); val on = p.name == RaceRun.watched; ink.glass(b, 7 * s, if (on) Color.argb(235, 90, 70, 12) else Theme.GLASS); ink.label("${i + 1}", b.left + 9 * s, b.centerY() + 4 * s, 11.5f, if (i == 0) Theme.YELLOW else Theme.TEXT_DIM, face = Theme.black); fit(p.name, b.left + 25 * s, b.centerY() + 4 * s, 92 * s, 11.5f, if (on) Theme.YELLOW else Theme.TEXT, Theme.black); ink.label(if (p.out.isNotEmpty()) "fuori" else if (p.end > 0) RaceMap.time(p.end) else "${p.done}/${r.total}", b.right - 8 * s, b.centerY() + 4 * s, 10.5f, Theme.TEXT_DIM, Paint.Align.RIGHT) }
        if (RaceRun.words.isNotEmpty()) lit(s) { ink.label(RaceRun.words, cx, lay.h * 0.2f, 22f, Theme.TEXT, Paint.Align.CENTER, Theme.black) }
        exit.set(lay.w - m - 92 * s, m, lay.w - m, m + 38 * s); ink.glass(exit, 12 * s); ink.label("ESCI", exit.centerX(), exit.centerY() + 4.5f * s, 13f, Theme.TEXT, Paint.Align.CENTER, Theme.black)
        if (q == null || !q.live) return; val name = RectF(cx - 92 * s, y, cx + 92 * s, y + 40 * s); prev.set(name.left - 50 * s, y, name.left - 6 * s, y + 40 * s); next.set(name.right + 6 * s, y, name.right + 50 * s, y + 40 * s); how.set(next.right + 10 * s, y, min(lay.w - m, next.right + 138 * s), y + 40 * s); for (b in listOf(name, prev, next, how)) ink.glass(b, 12 * s)
        ink.icon("back", prev.centerX(), prev.centerY(), Theme.TEXT, 0.9f); ink.icon("next", next.centerX(), next.centerY(), Theme.TEXT, 0.9f); fit(RaceRun.watched, name.centerX(), name.centerY() + 5 * s, name.width() - 16 * s, 15f, Theme.YELLOW, Theme.black, Paint.Align.CENTER); ink.icon("camera", how.left + 20 * s, how.centerY(), Theme.ACCENT, 0.8f); fit(RaceRun.way.label, how.left + 38 * s, how.centerY() + 4.5f * s, how.width() - 46 * s, 12.5f, Theme.TEXT, Theme.black)
    }
    private fun one(lay: HudSafe.Layout, a: String, b: String, col: Int) = Hud.at("striscione") { val s = lay.s; val g = lay.banner(false, false, false).box; val w = min(g[2] - g[0], 280 * s); val x = (g[0] + g[2]) / 2; pill.set(x - w / 2, g[1], x + w / 2, g[1] + 42 * s); ink.glass(pill, 16 * s); ink.badge(pill.left + 22 * s, pill.centerY(), 13 * s, col, "flag"); fit(a, pill.left + 42 * s, pill.top + 16 * s, w - 90 * s, 9.5f, col, Theme.black); fit(b, pill.left + 42 * s, pill.top + 32 * s, w - 90 * s, 13f, Theme.TEXT, Theme.black); ink.label("APRI", pill.right - 12 * s, pill.centerY() + 4 * s, 11f, Theme.YELLOW, Paint.Align.RIGHT, Theme.black); bottom = pill.bottom }
    private fun fit(t: String, x: Float, y: Float, w: Float, size: Float, col: Int, face: Typeface, al: Paint.Align = Paint.Align.LEFT) { var z = size; while (z > 6.5f && ink.width(t, z, face) > w) z -= 0.25f; ink.label(t, x, y, z, col, al, face) }

    private fun bar(c: Canvas, lay: HudSafe.Layout, v: RaceRun.View, r: RaceRoute, now: Long) {
        val s = lay.s; val g = lay.banner(true, true, false).box; val col = RaceMap.colour(r); val b = RectF(g[0], g[1], g[2], g[1] + 51 * s); ink.glass(b, 16 * s); bottom = b.bottom; val me = v.me ?: return; val go = v.step == RaceRun.Step.RACE
        // the place, big: it jumps a little when it changes
        if (v.place != place) { place = v.place; placeAt = now }; val j = 1f + 0.35f * (1f - ((now - placeAt) / 420f).coerceIn(0f, 1f)); val px = b.left + 30 * s
        if (v.solo) ink.icon("flag", px, b.centerY(), col, 1.2f) else { ink.label("${v.place}°", px, b.top + 29 * s, 24f * j, if (v.place == 1) Theme.YELLOW else Theme.TEXT, Paint.Align.CENTER, Theme.black); ink.label("su ${v.order.size}", px, b.bottom - 7 * s, 9.5f, Theme.TEXT_DIM, Paint.Align.CENTER) }
        ink.stroke.color = Theme.EDGE; ink.stroke.strokeWidth = 1 * s; c.drawLine(b.left + 60 * s, b.top + 9 * s, b.left + 60 * s, b.bottom - 9 * s, ink.stroke); c.drawLine(b.right - 62 * s, b.top + 9 * s, b.right - 62 * s, b.bottom - 9 * s, ink.stroke)
        val x0 = b.left + 69 * s; val w = b.right - 70 * s - x0; val n = r.gates.size; val split = now - RaceRun.passedAt < 1500L && RaceRun.passedMs > 0
        ink.label(if (go) RaceMap.time((v.time * 1000).toInt()) else "Pronti", x0, b.top + 22 * s, 17f, if (split) col else Theme.TEXT, face = Theme.black)
        ink.label((if (r.laps > 1) "GIRO ${v.lap}/${r.laps} · " else "") + "PORTA ${min(me.done + 1, r.total).let { if (r.loop && r.laps > 1) (it - 1) % n + 1 else it }}/${if (r.loop) n else r.total}", x0 + w, b.top + 15 * s, 9f, Theme.TEXT_DIM, Paint.Align.RIGHT, Theme.black); if (me.pen > 0) ink.label("+${me.pen / 1000} s", x0 + w, b.top + 27 * s, 9.5f, Theme.RED, Paint.Align.RIGHT, Theme.black)
        val miss = now - RaceRun.missedAt < 4200L; val cop = me.held > 0.02f
        if (cop) { fit("LA POLIZIA TI STA PRENDENDO", x0, b.bottom - 14 * s, w, 10.5f, if (now / 220 % 2 == 0L) Theme.RED else Color.rgb(110, 168, 255), Theme.black); val q = RectF(x0, b.bottom - 9 * s, x0 + w, b.bottom - 5 * s); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(70, 255, 255, 255); c.drawRoundRect(q, 2 * s, 2 * s, ink.fill); ink.fill.color = Theme.RED; c.drawRoundRect(RectF(q.left, q.top, q.left + q.width() * me.held.coerceIn(0f, 1f), q.bottom), 2 * s, 2 * s, ink.fill) }
        else if (miss) fit("PORTA SALTATA: torna a prenderla", x0, b.bottom - 11 * s, w, 12f, Theme.RED, Theme.black)
        else { fun gap(q: Pair<String, Float>?, sign: String, x: Float, al: Paint.Align, cl: Int) { if (q != null) fit(sign + " " + q.first + (if (q.second.isNaN()) "" else String.format(java.util.Locale.ITALY, " %.1f", abs(q.second))), x, b.bottom - 11 * s, w * 0.48f, 11f, cl, Theme.condensedBold, al) }; gap(v.ahead, "▲", x0, Paint.Align.LEFT, Color.rgb(255, 150, 110)); gap(v.behind, "▼", x0 + w, Paint.Align.RIGHT, Color.rgb(120, 226, 160)); if (v.ahead == null && v.behind == null && go) fit(r.name, x0, b.bottom - 11 * s, w, 11f, Theme.TEXT_DIM, Theme.condensedBold) }
        // the way to the next gate
        v.gate?.let { q -> val t = RaceMap.turn(q, GameState.x, GameState.y, GameState.heading); if (rot.isNaN()) rot = t.third; var d = t.third - rot; while (d > 180f) d -= 360f; while (d < -180f) d += 360f; rot += d * 0.3f; val ax = b.right - 31 * s; val sv = c.save(); c.translate(ax, b.top + 19 * s); c.rotate(rot); ink.path.reset(); ink.path.moveTo(0f, -13 * s); ink.path.lineTo(10 * s, 9 * s); ink.path.lineTo(0f, 4 * s); ink.path.lineTo(-10 * s, 9 * s); ink.path.close(); ink.fill.style = Paint.Style.FILL; ink.fill.color = col; c.drawPath(ink.path, ink.fill); c.restoreToCount(sv); ink.label(if (t.second < 1000f) "${t.second.roundToInt()} m" else RaceMap.len(t.second), ax, b.bottom - 8 * s, 11f, Theme.TEXT, Paint.Align.CENTER, Theme.black) }
        val cx = lay.w / 2; val cy = lay.h * 0.36f
        if (now - RaceRun.goAt < 1100L) { val f = (now - RaceRun.goAt) / 1100f; ink.text.setShadowLayer(8 * s, 0f, 2 * s, Color.argb(200, 0, 0, 0)); ink.label("VIA!", cx, cy + 20 * s, 74f + 20f * f, Color.argb((255 * (1f - f * f)).toInt(), 110, 245, 150), Paint.Align.CENTER, Theme.black); ink.text.clearShadowLayer() }
        if (go) { way(b.left, b.bottom + 8 * s, s, v, now); bottom = quit.bottom }
        // stuck, or a gate behind one's back: the way back to the last gate
        if (go && (RaceRun.stuck > 3f || miss)) { val bw = 176 * s; (b.right - bw).let { x -> back.set(x, b.bottom + 8 * s, b.right, b.bottom + 40 * s) }; ink.glass(back, 16 * s, Color.argb(225, 120, 34, 26)); ink.label("RIPARTI DALLA PORTA  +5 s", back.centerX(), back.centerY() + 4 * s, 11.5f, Theme.TEXT, Paint.Align.CENTER, Theme.black); bottom = back.bottom }
        // the television's picture, at the great events
        else if (go && r.champ > 0 && RaceRun.helis.isNotEmpty()) { telly.set(b.right - 60 * s, b.bottom + 8 * s, b.right, b.bottom + 44 * s); ink.glass(telly, 12 * s, if (RaceRun.tv) Color.argb(235, 170, 28, 36) else Theme.GLASS); ink.label("TV", telly.centerX(), telly.centerY() + 5 * s, 14f, Theme.TEXT, Paint.Align.CENTER, Theme.black) }
    }
    fun down(fx: Float, fy: Float): Boolean { val x = if (RaceRun.filming) fx else Hud.x("striscione", fx); val y = if (RaceRun.filming) fy else Hud.y("striscione", fy); if (!stay.isEmpty && stay.contains(x, y)) { quitAt = 0L; return true }
        if (!quit.isEmpty && quit.contains(x, y)) { val t = System.currentTimeMillis(); if (t - quitAt < 5000L) { if (t - quitAt > 350L) { quitAt = 0L; RaceRun.leave() } } else quitAt = t; return true }
        if (!back.isEmpty && back.contains(x, y)) { RaceRun.back(); return true }; if (!telly.isEmpty && telly.contains(x, y)) { RaceRun.tv = !RaceRun.tv; return true }; if (!exit.isEmpty && exit.contains(x, y)) { RaceRun.leave(); return true }
        if (!prev.isEmpty && prev.contains(x, y)) { RaceRun.whom--; return true }; if (!next.isEmpty && next.contains(x, y)) { RaceRun.whom++; return true }; if (!how.isEmpty && how.contains(x, y)) { RaceRun.way = RaceEye.Way.values()[(RaceRun.way.ordinal + 1) % 3]; return true }
        if (!pill.isEmpty && pill.contains(x, y)) { if (RaceRun.view.step == RaceRun.Step.NONE) { openedAt = nearId; openOn = nearId }; Controls.screen = Screen.RACE; return true }; return false }
}
