// What a race puts on the screen: top centre, where the jobs have their banner, the place, the lap, the gaps, the way to the next gate; the countdown; the button back
// to the last gate, only when it is of use. Off the way ahead always. Nothing at all when there is no race.
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.RaceRun
import kotlin.math.*

class RaceHud(private val ink: Ink) {
    private val back = RectF(); private val pill = RectF(); private var rot = Float.NaN; /** where its bar ends, 0 none */ var bottom = 0f; private set; private var nearId = ""; private var openedAt = ""; /** the page is to open on this course */ @Volatile var openOn = ""
    private var place = 0; private var placeAt = 0L
    fun draw(lay: HudSafe.Layout) {
        bottom = 0f; back.setEmpty(); pill.setEmpty(); val c = ink.c; val s = lay.s; val v = RaceRun.view; val now = System.currentTimeMillis(); val r = v.race?.route
        // home: a look at the water, then the podium
        if (RaceRun.result != null && RaceRun.ended != null && now - RaceRun.overAt > 2600L && Controls.screen == Screen.NONE) { Controls.screen = Screen.RACE; return }
        if (v.step == RaceRun.Step.COUNT || v.step == RaceRun.Step.RACE) { if (r != null) bar(c, lay, v, r, now); return }
        if (v.step == RaceRun.Step.DONE && r != null && v.race!!.live) { val n = v.race.men.count { it.racing }; one(lay, if ((v.me?.end ?: 0) > 0) "ARRIVATO: ${v.place}° IN ${RaceMap.time(v.me!!.end)}" else "SEI FUORI GARA", if (n == 1) "manca ancora una barca" else "mancano ancora $n barche", RaceMap.colour(r)); return }
        if (v.step == RaceRun.Step.LOBBY && r != null) { val q = v.race!!; one(lay, "GARA IN ATTESA", r.name + " · " + q.men.size + (if (q.men.size == 1) " barca" else " barche"), RaceMap.colour(r)); return }
        // a mark close by: one drives up to it, slowly, and its page opens; from a little farther a tap does it
        if (com.blazebaal.venice.jobs.JobBook.active != null || GameState.taxiOn || GameState.wrecked) return
        val m = RaceRoute.all.minByOrNull { hypot(it.mark[0] - GameState.x, it.mark[1] - GameState.y) } ?: return; val d = hypot(m.mark[0] - GameState.x, m.mark[1] - GameState.y); if (d > 60f) openedAt = ""; if (d > 45f || m.night && !RaceRun.nightNow()) return
        nearId = m.id; if (d < 13f && GameState.speedKmh < 9f && openedAt != m.id && Controls.screen == Screen.NONE) { openedAt = m.id; openOn = m.id; Controls.screen = Screen.RACE; return }
        one(lay, if (m.night) "GARA CLANDESTINA" else "GARA", m.name + " · " + RaceMap.HARD[m.hard].lowercase(), RaceMap.colour(m))
    }
    private fun one(lay: HudSafe.Layout, a: String, b: String, col: Int) { val s = lay.s; val g = lay.banner(false, false, false).box; val w = min(g[2] - g[0], 280 * s); val x = (g[0] + g[2]) / 2; pill.set(x - w / 2, g[1], x + w / 2, g[1] + 42 * s); ink.glass(pill, 16 * s); ink.badge(pill.left + 22 * s, pill.centerY(), 13 * s, col, "flag"); fit(a, pill.left + 42 * s, pill.top + 16 * s, w - 90 * s, 9.5f, col, Theme.black); fit(b, pill.left + 42 * s, pill.top + 32 * s, w - 90 * s, 13f, Theme.TEXT, Theme.black); ink.label("APRI", pill.right - 12 * s, pill.centerY() + 4 * s, 11f, Theme.YELLOW, Paint.Align.RIGHT, Theme.black); bottom = pill.bottom }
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
        // three, two, one
        val cx = lay.w / 2; val cy = lay.h * 0.36f
        if (!go && v.toGo < 10.2f) { val k = ceil(v.toGo).toInt(); val f = 1f - (k - v.toGo); val big = k <= 3; ink.text.setShadowLayer(8 * s, 0f, 2 * s, Color.argb(200, 0, 0, 0)); ink.label("$k", cx, cy + 20 * s, (if (big) 70f else 40f) * (1f + 0.25f * f), if (big) Theme.YELLOW else Theme.TEXT, Paint.Align.CENTER, Theme.black); ink.label(if (big) "chi parte prima del via prende 5 secondi" else "scalda il motore", cx, cy + 42 * s, 12f, Theme.TEXT, Paint.Align.CENTER); ink.text.clearShadowLayer() }
        else if (!go) { ink.text.setShadowLayer(6 * s, 0f, 2 * s, Color.argb(200, 0, 0, 0)); ink.label("Vi porto alla partenza tra ${ceil(v.toGo - 10f).toInt()}", cx, cy, 17f, Theme.TEXT, Paint.Align.CENTER, Theme.black); ink.text.clearShadowLayer() }
        else if (now - RaceRun.goAt < 1100L) { val f = (now - RaceRun.goAt) / 1100f; ink.text.setShadowLayer(8 * s, 0f, 2 * s, Color.argb(200, 0, 0, 0)); ink.label("VIA!", cx, cy + 20 * s, 74f + 20f * f, Color.argb((255 * (1f - f * f)).toInt(), 110, 245, 150), Paint.Align.CENTER, Theme.black); ink.text.clearShadowLayer() }
        // stuck, or a gate behind one's back: the way back to the last gate
        if (go && (RaceRun.stuck > 3f || miss)) { val bw = 176 * s; back.set(cx - bw / 2, b.bottom + 8 * s, cx + bw / 2, b.bottom + 40 * s); ink.glass(back, 16 * s, Color.argb(225, 120, 34, 26)); ink.label("RIPARTI DALLA PORTA  +5 s", back.centerX(), back.centerY() + 4 * s, 11.5f, Theme.TEXT, Paint.Align.CENTER, Theme.black); bottom = back.bottom }
    }
    fun down(x: Float, y: Float): Boolean { if (!back.isEmpty && back.contains(x, y)) { RaceRun.back(); return true }; if (!pill.isEmpty && pill.contains(x, y)) { if (RaceRun.view.step == RaceRun.Step.NONE) { openedAt = nearId; openOn = nearId }; Controls.screen = Screen.RACE; return true }; return false }
}
