// A big call on the screen: the card it comes with, then one line of what to do, the clock, how it goes, and marks over whoever
// is in the water or must be sent away. Shows core/PoliceMission through jobs/PoliceRun; the places are core/PoliceBoxes'.
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.PoliceRun
import kotlin.math.*

class MissionHud(private val ink: Ink) {
    private val gold = Color.rgb(255, 199, 44); private val red = Color.rgb(255, 82, 70); private val green = Color.rgb(120, 230, 150); private var s = 1f; private var yes = RectF(); private var no = RectF(); private var quit = RectF(); private var sure = 0L
    private fun fit(t: String, x: Float, y: Float, w: Float, size: Float, col: Int, face: Typeface = Theme.condensedBold, align: Paint.Align = Paint.Align.LEFT) { var z = size; while (z > size * 0.7f && ink.width(t, z, face) > w) z -= 0.25f; val k = min(1f, w / max(1f, ink.width(t, z, face))); if (k < 1f) ink.text.textScaleX = k; ink.label(t, x, y, z, col, align, face); ink.text.textScaleX = 1f }
    private fun key(r: RectF, t: String, col: Int, on: Boolean) { val c = ink.c; val q = 13 * s; ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = if (on) col else Color.argb(60, 255, 255, 255); c.drawRoundRect(r, q, q, ink.fill); fit(t, r.centerX(), r.centerY() + 4.5f * s, r.width() - 12 * s, 12.5f, if (on) Color.rgb(8, 16, 30) else Theme.TEXT, Theme.black, Paint.Align.CENTER) }
    /** false: there is nothing of its own to show. The y its card ends at is [below] */
    var below = 0f; private set
    fun draw(lay: HudSafe.Layout, b: PoliceBoxes, top: Float): Boolean {
        s = lay.s; val c = ink.c; val now = System.currentTimeMillis(); val pk = 0.5f + 0.5f * sin((now % 100000L) / 210f); yes.setEmpty(); no.setEmpty(); quit.setEmpty(); below = top
        PoliceRun.missionOffer?.let { o -> val m = o.mission
            val age = (now - o.at) / 1000f; val r = notice.card(lay, "Urgente · intervento speciale", m.kind.title.uppercase(), String.format(m.kind.call, m.from.name), "", icon(m.kind), gold, 1f - age / PoliceRun.MISSION_S, age, "ANDIAMO", "NON POSSO", true); yes = RectF(notice.yes); no = RectF(notice.no); below = r.bottom; return true }
        val m = PoliceRun.mission ?: return false
        if (PoliceRun.run != null) return false
        // ---- who is where
        for (p in PoliceRun.marks) { val x = p.sx * lay.w; val y = p.sy * lay.h; val col = if (p.kind == 0) gold else if (p.kind == 1) red else green; val h = 9 * s + 2 * s * pk
            path.reset(); path.moveTo(x, y); path.lineTo(x - h * 0.7f, y - h); path.lineTo(x + h * 0.7f, y - h); path.close(); ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = col; c.drawPath(path, ink.fill); ink.label("${p.dist.roundToInt()} m", x, y - h - 4 * s, 9.5f, col, Paint.Align.CENTER, Theme.black)
            if (p.k > 0f) { ink.stroke.color = green; ink.stroke.strokeWidth = 3 * s; c.drawArc(RectF(x - 12 * s, y - h - 30 * s, x + 12 * s, y - h - 6 * s), -90f, 360f * p.k, false, ink.stroke) } }
        // ---- the line of what to do
        Hud.at("avvisi") {
        val q = b.radio(top); val hasBar = !m.bar.isNaN(); val r = RectF(q[0], q[1], q[2], q[1] + (if (hasBar) 58f else 44f) * s); val low = !m.left.isNaN() && m.left < 20f; ink.panel(r, 14 * s, if (low && pk > 0.5f) red else gold); ink.badge(r.left + 20 * s, r.top + 20 * s, 12 * s, gold, icon(m.kind))
        quit = RectF(r.right - 30 * s, r.top + 6 * s, r.right - 7 * s, r.top + 29 * s); if (now - sure > 3000L) sure = 0L; ink.label(if (sure > 0L) "?" else "×", quit.centerX(), quit.centerY() + 5 * s, 15f, if (sure > 0L) red else Theme.TEXT_DIM, Paint.Align.CENTER, Theme.black)
        val tw = if (m.left.isNaN()) 0f else 46 * s; val x = r.left + 38 * s; val w = quit.left - tw - 8 * s - x; ink.label(m.kind.title.uppercase(), x, r.top + 14 * s, 8.5f, gold, face = Theme.black, spacing = 0.1f); fit(m.todo, x, r.top + 29 * s, w, 12.5f, Theme.TEXT, Theme.black)
        if (tw > 0f) { val t = max(0, ceil(m.left).toInt()); ink.label("%d:%02d".format(t / 60, t % 60), quit.left - 6 * s, r.top + 26 * s, 16f, if (low) red else Theme.TEXT, Paint.Align.RIGHT, Theme.black) }
        if (hasBar) { val y = r.bottom - 10 * s; ink.label(m.barName.uppercase(), x, y + 3 * s, 8f, Theme.TEXT_DIM, face = Theme.black); val a = x + ink.width(m.barName.uppercase(), 8f, Theme.black) + 8 * s; val z = r.right - 14 * s; ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(RectF(a, y - 3 * s, z, y + 3 * s), 3 * s, 3 * s, ink.fill); ink.fill.color = if (m.bar < 0.3f && m.step != PoliceMission.Step.RESCUE && m.step != PoliceMission.Step.GUARD) red else green; c.drawRoundRect(RectF(a, y - 3 * s, a + (z - a) * m.bar.coerceIn(0.01f, 1f), y + 3 * s), 3 * s, 3 * s, ink.fill) }
        below = r.bottom }; return true
    }
    private val path = Path(); private val notice = Notice(ink)
    private fun icon(k: PoliceMission.Kind) = when (k) { PoliceMission.Kind.FIRE, PoliceMission.Kind.LOST, PoliceMission.Kind.ESCORT -> "person"; PoliceMission.Kind.ROBBERY, PoliceMission.Kind.BOMB -> "shield"; PoliceMission.Kind.ORGAN, PoliceMission.Kind.STAKEOUT -> "box"; else -> "gauge" }
    fun down(x: Float, y: Float): Boolean {
        if (yes.contains(x, y)) { PoliceRun.tapMission = 1; return true }; if (no.contains(x, y)) { PoliceRun.tapMission = 2; return true }
        if (!quit.isEmpty && RectF(quit.left - 6 * s, quit.top - 6 * s, quit.right + 6 * s, quit.bottom + 6 * s).let { Hud.hit("avvisi", it, x, y) }) { if (sure > 0L) { PoliceRun.tapMission = 3; sure = 0L } else sure = System.currentTimeMillis(); return true }; return false
    }
}
