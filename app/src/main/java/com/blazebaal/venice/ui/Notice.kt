// The one place where the game speaks to you while you sail: on the left, under the map (core/PoliceBoxes.slot). A card on top - a call, a
// voice on the radio, what you are at - and under it, over the steering, one short line at a time (ui/Events, which keeps the others
// waiting). Nothing of it ever stands in the middle of the picture, and the two never touch.
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.core.HudSafe
import com.blazebaal.venice.core.PoliceBoxes
import kotlin.math.*

class Notice(private val ink: Ink) {
    private var s = 1f; val yes = RectF(); val no = RectF()
    fun fit(t: String, x: Float, y: Float, w: Float, size: Float, col: Int, face: Typeface = Theme.condensedBold, al: Paint.Align = Paint.Align.LEFT, sp: Float = 0f) { var z = size; while (z > size * 0.72f && ink.width(t, z, face, sp) > w) z -= 0.25f; val k = min(1f, w / max(1f, ink.width(t, z, face, sp))); if (k < 1f) ink.text.textScaleX = k; ink.label(t, x, y, z, col, al, face, sp); ink.text.textScaleX = 1f }
    fun wrap(t: String, w: Float, z: Float, face: Typeface = Theme.condensed, most: Int = 9): List<String> { val o = ArrayList<String>(); var l = ""; for (q in t.split(" ")) { val n = if (l.isEmpty()) q else "$l $q"; if (ink.width(n, z, face) > w && l.isNotEmpty()) { o.add(l); l = q } else l = n }; if (l.isNotEmpty()) o.add(l); if (o.size > most) { val c = o.subList(0, most).toMutableList(); c[most - 1] = c[most - 1].trimEnd(',', '.', ' ') + "…"; return c }; return o }
    private fun key(r: RectF, t: String, col: Int, on: Boolean) { val q = 10 * s; ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = if (on) col else Color.argb(66, 255, 255, 255); ink.c.drawRoundRect(r, q, q, ink.fill); val light = Color.red(col) * 0.3f + Color.green(col) * 0.59f + Color.blue(col) * 0.11f > 130f; fit(t, r.centerX(), r.centerY() + 4.2f * s, r.width() - 10 * s, 11.5f, if (!on) Theme.TEXT else if (light) Color.rgb(8, 16, 30) else Color.WHITE, Theme.black, Paint.Align.CENTER) }
    /**
     * A call. [who] small on top, [title], [text] in two lines at most, [side] at the right of the title; [left] 0..1 of the time to answer (NaN: none); [age] s since it came
     * (it slides in from the edge); [a], [b]: yes and no ("" none). Gives back where it stands; the keys are in [yes] and [no].
     */
    fun card(lay: HudSafe.Layout, who: String, title: String, text: String, side: String, icon: String, col: Int, left: Float, age: Float, a: String, b: String, blink: Boolean = false): RectF {
        s = lay.s; yes.setEmpty(); no.setEmpty(); val q = PoliceBoxes(lay).offer(0f); val keys = a.isNotEmpty(); val rows = if (text.isEmpty()) emptyList() else wrap(text, q[2] - q[0] - 20 * s, 9.8f, most = if (keys) 2 else 4)
        val h = 36 * s + rows.size * 12 * s + (if (keys) 32 * s else 5 * s); val r = RectF(q[0], q[1], q[2], q[1] + h); Hud.at("avvisi") { val c = ink.c; val e = 1f - (1f - (age / 0.3f).coerceIn(0f, 1f)).pow(3); val sv = c.save(); c.translate((e - 1f) * (r.width() + 20 * s), 0f)
        ink.panel(r, 13 * s, if (blink && (System.currentTimeMillis() / 300L) % 2L == 0L) Color.WHITE else col)
        if (!left.isNaN()) { ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = col; c.drawRoundRect(RectF(r.left + 13 * s, r.top + 1.6f * s, r.left + 13 * s + (r.width() - 26 * s) * left.coerceIn(0f, 1f), r.top + 3.8f * s), 1.2f * s, 1.2f * s, ink.fill) }
        ink.badge(r.left + 18 * s, r.top + 19 * s, 10.5f * s, col, icon); val x = r.left + 34 * s; val w = r.right - 10 * s - x; val sw = if (side.isEmpty()) 0f else min(66 * s, ink.width(side, 11.5f, Theme.black) + 6 * s)
        fit(who.uppercase(), x, r.top + 14 * s, w - sw, 7.8f, col, Theme.black, sp = 0.08f); fit(title, x, r.top + 28.5f * s, w - sw, 12.8f, Theme.TEXT, Theme.black); if (sw > 0f) fit(side, r.right - 10 * s, r.top + 25 * s, sw, 11.5f, Theme.TEXT, Theme.black, Paint.Align.RIGHT)
        var y = r.top + 43 * s; for (l in rows) { ink.label(l, r.left + 10 * s, y, 9.8f, Theme.TEXT_DIM, face = Theme.condensed); y += 12 * s }
        if (keys) { val m = if (b.isEmpty()) r.left + 8 * s else r.left + r.width() * 0.42f; yes.set(m + 3 * s, r.bottom - 31 * s, r.right - 8 * s, r.bottom - 6 * s); key(yes, a, col, true); if (b.isNotEmpty()) { no.set(r.left + 8 * s, yes.top, m - 3 * s, yes.bottom); key(no, b, Color.GRAY, false) } }
        c.restoreToCount(sv) }; return r
    }
    /** a finger on one of the keys, with some room round it */
    fun hit(r: RectF, x: Float, y: Float) = !r.isEmpty && RectF(r.left - 3 * s, r.top - 6 * s, r.right + 3 * s, r.bottom + 6 * s).let { Hud.hit("avvisi", it, x, y) }

    /** one line of ui/Events, its foot at the slot's foot: the dot of its colour, who says it, the words in as many lines as they need */
    fun line(lay: HudSafe.Layout, e: Events.E, grow: Float, a: Float, most: Int) {
        if (a <= 0.01f) return; s = lay.s; Hud.at("avvisi") { val q = PoliceBoxes(lay).slot; val c = ink.c; val z = if (e.speech) 10.2f else 11f; val face = if (e.speech) Theme.condensedBold else Theme.black; val room = q[2] - q[0] - 30 * s
        val head = if (e.speech && e.sub.isNotEmpty()) e.sub else ""; val sub = if (!e.speech && e.sub.isNotEmpty() && most > 1) e.sub else ""; val rows = wrap(if (e.speech) e.text else e.text.uppercase(), room, z, face, most); val small = if (sub.isEmpty()) emptyList() else wrap(sub, room, 9f, Theme.condensed, 1)
        val h = (9f + rows.size * (z + 2.2f) + small.size * 11f + (if (head.isEmpty()) 0f else 10f)) * s; val w = min(q[2] - q[0], max(max(rows.maxOf { ink.width(it, z, face) }, small.maxOfOrNull { ink.width(it, 9f, Theme.condensed) } ?: 0f), if (head.isEmpty()) 0f else ink.width(head.uppercase(), 7.4f, Theme.black, 0.06f)) + 30 * s)
        val r = RectF(q[0], q[3] - h, q[0] + w, q[3]); val sv = c.saveLayerAlpha(r.left - 4 * s, r.top - 4 * s, r.right + 8 * s, r.bottom + 4 * s, (a * 255).toInt().coerceIn(0, 255)); c.translate((grow - 1f) * 26 * s, 0f)
        ink.glass(r, min(12 * s, h / 2), Color.argb(200, 10, 18, 32)); ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = if (e.speech) Color.WHITE else e.color; c.drawCircle(r.left + 11 * s, r.top + (if (head.isEmpty()) 4.5f + z * 0.62f else 9.5f) * s, 3f * s, ink.fill)
        var y = r.top + 4.5f * s; if (head.isNotEmpty()) { y += 8f * s; ink.label(head.uppercase(), r.left + 20 * s, y, 7.4f, Color.rgb(150, 190, 255), face = Theme.black, spacing = 0.06f); y += 1.5f * s }
        for (l in rows) { y += z * s; ink.label(l, r.left + 20 * s, y, z, if (e.speech) Theme.TEXT else e.color, face = face); y += 2.2f * s }
        for (l in small) { y += 8.5f * s; ink.label(l, r.left + 20 * s, y, 9f, Theme.TEXT_DIM, face = Theme.condensed) }
        c.restoreToCount(sv) }
    }
}
