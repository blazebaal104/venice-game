// The gondola's one control: the oar's grip in its groove, right under the thumb. Put the finger down anywhere on the right
// of the screen and drag it back: the grip, and the oar with it, follow one to one; lift it and the oar comes forward again. A
// ring closes on the grip: when it touches, the next push is best begun. Left and right steer. Beside it the balance, the
// landing button when she can be taken in, and the lines of the first lesson. No speed, no engine, no lever.
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.core.Rowing
import com.blazebaal.venice.core.Traghetto
import com.blazebaal.venice.jobs.TraghettoRun
import kotlin.math.*

class RowingHud(private val ink: Ink) {
    private val gold = Color.rgb(236, 206, 128); private val wood = Color.rgb(178, 118, 62); private val dark = Color.rgb(34, 24, 20)
    private var s = 1f; private var w = 0f; private var h = 0f; private var m = 0f
    private var id = -1; private var x0 = 0f; private var y0 = 0f
    private val box = RectF(); private val path = Path()
    /** the groove's length and the grip's size (px); how far to the side counts as all of it */
    private val travel get() = min(120 * s, h * 0.34f); private val grip get() = 33 * s; private val reach get() = 62 * s
    private val gx get() = w - m - 104 * s; private val gy get() = h - m - 54 * s - travel
    private fun landRect(): RectF { box.set(w * 0.5f - 78 * s, h - m - 58 * s, w * 0.5f + 78 * s, h - m - 14 * s); return box }

    fun draw(c: Canvas, width: Float, height: Float, scale: Float, marg: Float) {
        s = scale; w = width; h = height; m = marg
        if (GameState.traghettoPhase < 0) { if (id >= 0) up(id); return }
        val t = TraghettoRun.run ?: return; val r = t.rowing; val now = (System.nanoTime() / 1_000_000L % 10_000_000L).toFloat()
        if (t.phase != Traghetto.Phase.ROW) { if (id >= 0) up(id); return }
        ink.fill.style = Paint.Style.FILL; ink.fill.shader = null
        val gr = RectF(gx - 40 * s, gy - 42 * s, gx + 40 * s, gy + travel + 42 * s)
        Hud.at("remo") {
        // ---- the groove: dark walnut, a pale line down it, chevrons running back while nothing is held
        ink.fill.color = Color.argb(70, 0, 0, 0); c.drawRoundRect(RectF(gr.left, gr.top + 3 * s, gr.right, gr.bottom + 3 * s), 40 * s, 40 * s, ink.fill)
        ink.fill.shader = LinearGradient(gr.left, 0f, gr.right, 0f, intArrayOf(Color.argb(215, 24, 17, 15), Color.argb(215, 62, 42, 32), Color.argb(215, 24, 17, 15)), null, Shader.TileMode.CLAMP); c.drawRoundRect(gr, 40 * s, 40 * s, ink.fill); ink.fill.shader = null
        ink.stroke.strokeWidth = 1.5f * s; ink.stroke.color = Color.argb(120, 236, 206, 128); c.drawRoundRect(gr, 40 * s, 40 * s, ink.stroke)
        for (k in 0..3) { val f = ((now / 1300f + k / 4f) % 1f); val y = gy + travel * f; val a = (sin(PI.toFloat() * f) * (if (TraghettoRun.finger) 60 else 170)).toInt(); ink.stroke.strokeWidth = 3 * s; ink.stroke.color = Color.argb(a, 236, 206, 128)
            path.reset(); path.moveTo(gx - 9 * s, y - 5 * s); path.lineTo(gx, y + 4 * s); path.lineTo(gx + 9 * s, y - 5 * s); c.drawPath(path, ink.stroke) }
        // the arrows of the steering, brighter the way you pull
        for (q in intArrayOf(-1, 1)) { val on = (TraghettoRun.side * q).coerceIn(0f, 1f); val ax = gx + q * 56 * s; val ay = gy + travel * 0.5f; ink.stroke.strokeWidth = 4 * s; ink.stroke.color = Color.argb((90 + 165 * on).toInt(), 255, 244, 214)
            path.reset(); path.moveTo(ax - q * 4 * s, ay - 9 * s); path.lineTo(ax + q * 6 * s, ay); path.lineTo(ax - q * 4 * s, ay + 9 * s); c.drawPath(path, ink.stroke) }
        // ---- the grip, where the oar really is
        val px = gx + TraghettoRun.side * 22 * s; val py = gy + r.s * travel
        val off = r.offBeat(); val inTime = abs(r.since - r.beat) < r.window; val waiting = !r.pushing
        if (waiting && r.since < r.beat * 2.1f) {
            // the ring: closes on the grip exactly at the beat, gold while the moment is good
            val k = max(0f, -off); val rr = grip * (1f + 1.25f * k); val late = off.coerceIn(0f, 1f)
            ink.stroke.strokeWidth = (3f + 2.5f * (1f - k)) * s; ink.stroke.color = if (inTime) Color.rgb(255, 220, 120) else Color.argb((230 * (1f - late * 0.8f)).toInt(), 235, 240, 245); c.drawCircle(px, py, max(grip + 2 * s, rr), ink.stroke)
            if (inTime) { ink.fill.color = Color.argb(70, 255, 220, 120); c.drawCircle(px, py, grip + 9 * s, ink.fill) }
        } else if (waiting) { val k = 0.5f + 0.5f * sin(now / 260f); ink.stroke.strokeWidth = 3 * s; ink.stroke.color = Color.argb((120 + 110 * k).toInt(), 255, 220, 120); c.drawCircle(px, py, grip + (3 + 5 * k) * s, ink.stroke) }
        ink.fill.color = Color.argb(90, 0, 0, 0); c.drawCircle(px, py + 3 * s, grip, ink.fill)
        ink.fill.shader = RadialGradient(px - 9 * s, py - 11 * s, grip * 1.5f, Color.rgb(226, 170, 104), if (r.slip > 0.3f) Color.rgb(170, 60, 40) else wood, Shader.TileMode.CLAMP); c.drawCircle(px, py, grip, ink.fill); ink.fill.shader = null
        ink.stroke.strokeWidth = 2 * s; ink.stroke.color = Color.argb(200, 70, 40, 22); c.drawCircle(px, py, grip - 1 * s, ink.stroke); c.drawCircle(px, py, grip * 0.62f, ink.stroke); c.drawCircle(px, py, grip * 0.26f, ink.stroke)
        // the rhythm kept: an arc round the grip's place, filling with good strokes
        ink.stroke.strokeCap = Paint.Cap.ROUND; ink.stroke.strokeWidth = 5 * s; val ar = RectF(gx - 50 * s, gr.bottom - 92 * s, gx + 50 * s, gr.bottom + 8 * s)
        ink.stroke.color = Color.argb(70, 255, 255, 255); c.drawArc(ar, 30f, 120f, false, ink.stroke); if (r.rhythm > 0.02f) { ink.stroke.color = Color.rgb(126, 226, 154); c.drawArc(ar, 150f - 120f * r.rhythm, 120f * r.rhythm, false, ink.stroke) }
        // ---- how the last push went, in a word, over the groove
        val g = r.grade
        if (g != null && r.gradeAge < 1.1f) { val a = ((1.1f - r.gradeAge) / 0.4f).coerceIn(0f, 1f); val (tx, col) = when (g) { Rowing.Grade.PERFECT -> "PERFETTO" to Color.rgb(255, 220, 120); Rowing.Grade.GOOD -> "BENE" to Color.rgb(150, 236, 170); Rowing.Grade.EARLY -> "TROPPO PRESTO" to Color.rgb(255, 168, 120); Rowing.Grade.LATE -> "TARDI" to Color.rgb(190, 210, 230); Rowing.Grade.SLIP -> "PIÙ PIANO: SCIVOLA" to Color.rgb(255, 130, 110) }
            val wd = ink.width(tx, 13f, Theme.black, 0.06f); ink.label(tx, min(gx, w - m - wd / 2f), gr.top - (12 + 8 * r.gradeAge) * s, 13f, Color.argb((255 * a).toInt(), Color.red(col), Color.green(col), Color.blue(col)), Paint.Align.CENTER, Theme.black, 0.06f) }
        }
        Hud.at("equilibrio") { balance(c, t) }
        // ---- landing
        if (t.canLand) Hud.at("approda") { val b = landRect(); val k = 0.5f + 0.5f * sin(now / 220f); val sv = c.save(); c.scale(1f + 0.03f * k, 1f + 0.03f * k, b.centerX(), b.centerY())
            ink.fill.shader = LinearGradient(0f, b.top, 0f, b.bottom, Color.rgb(255, 226, 120), Color.rgb(226, 160, 34), Shader.TileMode.CLAMP); c.drawRoundRect(b, 22 * s, 22 * s, ink.fill); ink.fill.shader = null
            ink.label("APPRODA", b.centerX(), b.centerY() + 5.5f * s, 16f, Color.rgb(44, 28, 6), Paint.Align.CENTER, Theme.black, 0.1f); c.restoreToCount(sv) }
        val tip = t.lesson.text
        if (tip.isNotEmpty()) { val top = if (t.canLand) h - m - 104 * s else h - m - 54 * s; val room = gr.left - 24 * s - (m + 112 * s); var z = 13f; while (z > 8f && ink.width(tip, z, Theme.condensedBold) > room - 28 * s) z -= 0.25f
            val hw = ink.width(tip, z, Theme.condensedBold) / 2f + 14 * s; val cx = (m + 112 * s + gr.left - 24 * s) / 2f; ink.panel(RectF(cx - hw, top, cx + hw, top + 34 * s), 15 * s, Color.argb(210, 236, 206, 128)); ink.label(tip, cx, top + 21.5f * s, z, Theme.TEXT, Paint.Align.CENTER, Theme.condensedBold) }
    }
    /** her cross-section on the water, leaning as she leans: green steady, red when the people have to hold on */
    private fun balance(c: Canvas, t: Traghetto) {
        val cx = m + 50 * s; val cy = h - m - 40 * s; val r = t.rowing; val k = r.rough.coerceIn(0f, 1f); val col = Color.rgb((110 + 145 * k).toInt(), (226 - 130 * k).toInt(), (150 - 60 * k).toInt())
        ink.glassCircle(cx, cy, 38 * s, Theme.GLASS); ink.stroke.strokeWidth = 1.6f * s; ink.stroke.color = Color.argb(150, 130, 190, 220); c.drawLine(cx - 26 * s, cy + 5 * s, cx + 26 * s, cy + 5 * s, ink.stroke)
        val sv = c.save(); c.rotate(Math.toDegrees(r.tilt * 3.2).toFloat(), cx, cy + 5 * s); path.reset(); path.moveTo(cx - 19 * s, cy - 3 * s); path.lineTo(cx - 11 * s, cy + 10 * s); path.lineTo(cx + 11 * s, cy + 10 * s); path.lineTo(cx + 19 * s, cy - 3 * s); path.close(); ink.fill.color = dark; c.drawPath(path, ink.fill); ink.stroke.strokeWidth = 3 * s; ink.stroke.color = col; c.drawPath(path, ink.stroke)
        for (q in -1..1) { ink.fill.color = col; c.drawCircle(cx + q * 8 * s, cy - 11 * s, 2.6f * s, ink.fill); c.drawRoundRect(RectF(cx + q * 8 * s - 2.4f * s, cy - 8 * s, cx + q * 8 * s + 2.4f * s, cy + 2 * s), 2 * s, 2 * s, ink.fill) }
        c.restoreToCount(sv); ink.label("EQUILIBRIO", cx, cy + 27 * s, 7f, Theme.TEXT_DIM, Paint.Align.CENTER, spacing = 0.08f)
    }

    /** a finger down: true if it is ours. The whole lower right of the screen is the oar's */
    fun down(i: Int, x: Float, y: Float): Boolean {
        if (GameState.traghettoPhase != Traghetto.Phase.ROW.ordinal) return false
        val t = TraghettoRun.run ?: return false
        if (t.canLand && Hud.hit("approda", landRect(), x, y)) { TraghettoRun.land = true; return true }
        if (id < 0 && !Hud.near("mappa", x, y, 0f) && Hud.x("remo", x) > w * 0.56f && Hud.x("remo", x) < w * 1.2f && Hud.y("remo", y) > h * 0.34f) { id = i; x0 = x; y0 = y; TraghettoRun.drag = 0f; TraghettoRun.side = 0f; TraghettoRun.finger = true; return true }
        return false
    }
    fun move(i: Int, x: Float, y: Float): Boolean {
        if (i != id || id < 0) return false
        // pulled up past where it began: the groove comes along, so that the next push starts from there
        if (y < y0) y0 = y
        TraghettoRun.drag = ((y - y0) / travel).coerceIn(0f, 1f); val q = (x - x0) / reach; TraghettoRun.side = (sign(q) * max(0f, abs(q) - 0.10f) / 0.9f).coerceIn(-1f, 1f); return true
    }
    fun up(i: Int) { if (id >= 0 && (i == id || i == -2)) { id = -1; TraghettoRun.finger = false; TraghettoRun.side = 0f; TraghettoRun.drag = 0f } }
}
