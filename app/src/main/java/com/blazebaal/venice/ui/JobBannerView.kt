// The one banner of every job, top centre, as the taxi's: an icon, then the job, what to do and where, each on its own
// line, and on the right a slot of its own for the arrow and the distance. Nothing ever overlaps: the texts are shrunk to
// their lines (core/HudSafe.Banner has the boxes, tried on every screen by the logic tests).
package com.blazebaal.venice.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.blazebaal.venice.core.HudSafe
import com.blazebaal.venice.jobs.Banner
import kotlin.math.*

class JobBannerView(private val ink: Ink) {
    /** where the banner ends (px), 0 when there is none: what hangs under it starts there */
    var bottom = 0f; private set
    private var rot = Float.NaN
    private var seen = ""; private var seenAt = 0L
    private val path = android.graphics.Path()

    private fun fit(t: String, x: Float, y: Float, w: Float, size: Float, least: Float, col: Int, face: android.graphics.Typeface, sp: Float = 0f) {
        var z = size; while (z > least && ink.width(t, z, face, sp) > w) z -= 0.25f
        // still too long at the smallest size: narrower letters, never a cut word
        val k = min(1f, w / max(1f, ink.width(t, z, face, sp)))
        if (k < 1f) ink.text.textScaleX = k
        ink.label(t, x, y, z, col, face = face, spacing = sp); ink.text.textScaleX = 1f
    }

    /** [rel]: degrees to turn (0 straight ahead), [dist] the distance's text */
    fun draw(c: Canvas, lay: HudSafe.Layout, b: Banner?, rel: Float, dist: String) {
        if (b == null) { bottom = 0f; rot = Float.NaN; return }
        val s = lay.s; val now = System.currentTimeMillis(); val t = (now % 100000L).toFloat()
        val g = lay.banner(b.way, b.place.isNotEmpty(), !b.meter.isNaN())
        val r = RectF(g.box[0], g.box[1], g.box[2], g.box[3]); bottom = r.bottom
        ink.glass(r, 18 * s)
        // a new instruction: the rim lights up in the job's colour for a moment
        if (b.instruction != seen) { seen = b.instruction; seenAt = now }
        val fresh = 1f - ((now - seenAt) / 1400f).coerceIn(0f, 1f)
        if (fresh > 0f) { ink.stroke.color = Color.argb((220 * fresh).toInt(), Color.red(b.color), Color.green(b.color), Color.blue(b.color)); ink.stroke.strokeWidth = 2 * s; c.drawRoundRect(r, 18 * s, 18 * s, ink.stroke) }
        // the badge
        val ix = (g.icon[0] + g.icon[2]) / 2; val iy = (g.icon[1] + g.icon[3]) / 2; val pulse = 0.5f + 0.5f * sin(t / 260f)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb((40 + 50 * pulse).toInt(), Color.red(b.color), Color.green(b.color), Color.blue(b.color)); c.drawCircle(ix, iy, 17 * s, ink.fill)
        ink.badge(ix, iy, 14 * s, b.color, b.icon)
        // the words
        val x = g.text[0]; val w = g.text[2] - x
        val sw = if (b.side.isEmpty()) 0f else ink.width(b.side, 9f, Theme.black) + 8 * s
        fit(b.job, x, g.lines[0], w - sw, 8.5f, 6.5f, b.color, Theme.condensedBold, 0.12f)
        if (b.side.isNotEmpty()) ink.label(b.side, g.text[2], g.lines[0], 9f, Theme.TEXT, Paint.Align.RIGHT, Theme.black)
        fit(b.instruction, x, g.lines[1], w, 13f, 9f, Theme.TEXT, Theme.black)
        if (b.place.isNotEmpty()) fit(b.place, x, g.lines[2], w, 10.5f, 7.5f, Theme.TEXT_DIM, Theme.condensedBold)
        g.meter?.let { m ->
            val mr = RectF(m[0], m[1], m[2], m[3]); val tw = min(ink.width(b.meterText, 8.5f, Theme.condensedBold), mr.width() * 0.62f)
            fit(b.meterText, mr.left, mr.bottom, tw, 8.5f, 6.5f, Theme.TEXT_DIM, Theme.condensedBold)
            val bar = RectF(mr.left + tw + 8 * s, mr.top + 1.5f * s, mr.right, mr.bottom - 0.5f * s); val rr = bar.height() / 2
            ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(bar, rr, rr, ink.fill)
            val k = b.meter.coerceIn(0f, 1f)
            if (k > 0.01f) { ink.fill.color = if (b.meterGood) b.color else if (pulse > 0.4f) Theme.RED else Color.rgb(150, 40, 34); c.drawRoundRect(RectF(bar.left, bar.top, bar.left + max(bar.height(), bar.width() * k), bar.bottom), rr, rr, ink.fill) }
        }
        // the way: the arrow, and under it how far
        g.way?.let { q ->
            if (rot.isNaN()) rot = rel
            var d = rel - rot; while (d > 180f) d -= 360f; while (d < -180f) d += 360f
            rot += d * 0.25f
            ink.stroke.color = Theme.EDGE; ink.stroke.strokeWidth = 1 * s; c.drawLine(q[0], r.top + 9 * s, q[0], r.bottom - 9 * s, ink.stroke)
            val ax = (q[0] + q[2]) / 2; val dy = q[3] - 1 * s; val ay = (q[1] + dy - 11 * s) / 2
            val sv = c.save(); c.translate(ax, ay); c.rotate(rot)
            path.reset(); path.moveTo(0f, -13 * s); path.lineTo(10 * s, 9 * s); path.lineTo(0f, 4 * s); path.lineTo(-10 * s, 9 * s); path.close()
            ink.fill.style = Paint.Style.FILL; ink.fill.color = b.color; c.drawPath(path, ink.fill); c.restoreToCount(sv)
            ink.label(dist, ax, dy, 11f, Theme.TEXT, Paint.Align.CENTER, Theme.black)
        } ?: run { rot = Float.NaN }
    }
}
