// Going out in a friend's launch (jobs/CrewRun), on the screen: who knocks, with yes and no; when you are carried, whose guest you are,
// which gun, the sight and the way off. And, on the police card of the jobs, the list of those on duty.
package com.blazebaal.venice.ui

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.blazebaal.venice.core.Arm
import com.blazebaal.venice.core.HudSafe
import com.blazebaal.venice.core.PoliceBoxes
import com.blazebaal.venice.core.net.Crew
import com.blazebaal.venice.jobs.CrewRun
import com.blazebaal.venice.jobs.RaidRun
import kotlin.math.*

class CrewHud(private val ink: Ink) {
    private var s = 1f; private val blue = Color.rgb(76, 141, 255); private val green = Color.rgb(96, 200, 128); private var yes: RectF? = null; private var no: RectF? = null; private var off: RectF? = null; private var gun: RectF? = null; private var sight: RectF? = null
    private fun fit(t: String, x: Float, y: Float, w: Float, z0: Float, col: Int, black: Boolean = false, al: Paint.Align = Paint.Align.LEFT) { val f = if (black) Theme.black else Theme.condensedBold; var z = z0; while (z > z0 * 0.7f && ink.width(t, z, f) > w) z -= 0.25f; val k = min(1f, w / max(1f, ink.width(t, z, f))); if (k < 1f) ink.text.textScaleX = k; ink.label(t, x, y, z, col, al, f); ink.text.textScaleX = 1f }
    private fun key(r: RectF, t: String, col: Int, z: Float = 11f) { ink.fill.style = Paint.Style.FILL; ink.fill.color = col; ink.c.drawRoundRect(r, 13 * s, 13 * s, ink.fill); fit(t, r.centerX(), r.centerY() + z * 0.36f * s, r.width() - 10 * s, z, Color.WHITE, true, Paint.Align.CENTER) }
    private var talk: RectF? = null; private val rows = ArrayList<RectF>(); private var open = false
    /** the preset words: a key by the map, six lines when it is open. For whoever has somebody to say them to, or a robbery on */
    private fun talk(lay: HudSafe.Layout) {
        talk = null; rows.clear(); if (CrewRun.mates.isEmpty() && CrewRun.aboard.isEmpty() && !CrewRun.riding && !RaidRun.busy || RaidRun.still) { open = false; return }
        val x = lay.margin; val y = lay.h * 0.42f; val r = RectF(x, y, x + 76 * s, y + 32 * s); talk = r; key(r, if (open) "CHIUDI" else "PARLA", if (open) Color.rgb(74, 60, 64) else Color.argb(210, 40, 52, 74), 10.5f); if (!open) return; val w = RaidRun.Word.values()
        for (i in w.indices) { val q = RectF(r.right + 8 * s + (i % 3) * 88 * s, y - 20 * s + (i / 3) * 38 * s, r.right + 8 * s + (i % 3) * 88 * s + 82 * s, y - 20 * s + (i / 3) * 38 * s + 33 * s); rows.add(q); key(q, w[i].short.uppercase(), if (w[i].ping == com.blazebaal.venice.core.net.Ping.Kind.HELP) Color.rgb(178, 52, 46) else blue, 10.5f) }
    }
    /** the sight of the rifle: everything black but a disc, and a thin cross */
    fun scope(lay: HudSafe.Layout) {
        val k = RaidRun.sight; if (k < 0.55f || RaidRun.gun?.arm != Arm.RIFLE) return; s = lay.s; val c = ink.c; val a = ((k - 0.55f) / 0.45f).coerceIn(0f, 1f); val x = lay.w / 2; val y = lay.h / 2; if (!RaidRun.fitted(RaidRun.Part.SCOPE)) return; val r = lay.h * 0.44f
        ink.path.reset(); ink.path.fillType = Path.FillType.EVEN_ODD; ink.path.addRect(0f, 0f, lay.w, lay.h, Path.Direction.CW); ink.path.addCircle(x, y, r, Path.Direction.CW); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb((255 * a).toInt(), 3, 3, 4); c.drawPath(ink.path, ink.fill); ink.path.fillType = Path.FillType.WINDING
        ink.stroke.color = Color.argb((235 * a).toInt(), 8, 8, 9); ink.stroke.strokeWidth = 1.3f * s; val g = 9 * s; c.drawLine(x - r, y, x - g, y, ink.stroke); c.drawLine(x + g, y, x + r, y, ink.stroke); c.drawLine(x, y + g, x, y + r, ink.stroke); for (i in 1..4) { val w = (6 - i) * 2 * s; c.drawLine(x - w, y + i * r * 0.13f, x + w, y + i * r * 0.13f, ink.stroke) }
        ink.stroke.strokeWidth = 4 * s; c.drawLine(x - r, y, x - r * 0.55f, y, ink.stroke); c.drawLine(x + r * 0.55f, y, x + r, y, ink.stroke); c.drawLine(x, y + r * 0.62f, x, y + r, ink.stroke); ink.fill.color = Color.argb((255 * a).toInt(), 255, 58, 44); c.drawCircle(x, y, 1.9f * s, ink.fill)
    }
    fun draw(lay: HudSafe.Layout, b: PoliceBoxes, top: Float) {
        s = lay.s; talk(lay); yes = null; no = null; off = null; gun = null; sight = null; val c = ink.c
        if (CrewRun.riding) {
            val y = lay.h - lay.margin; val x = lay.margin; val r = RectF(x, y - 50 * s, x + 214 * s, y); ink.glass(r, 14 * s, Color.argb(185, 10, 16, 26)); fit("A bordo con ${CrewRun.driver}", r.left + 12 * s, r.top + 19 * s, 118 * s, 11.5f, Theme.TEXT, true); fit(if (CrewRun.seat == Crew.Seat.GUNNER) "Tiratore, a poppa" else "Radar, in cabina", r.left + 12 * s, r.top + 35 * s, 118 * s, 9.5f, Theme.TEXT_DIM)
            off = RectF(r.right - 74 * s, r.top + 8 * s, r.right - 8 * s, r.bottom - 8 * s).also { key(it, "SCENDI", Color.rgb(150, 52, 46), 10.5f) }
            if (RaidRun.busy) { gun = RectF(x, y - 96 * s, x + 104 * s, y - 58 * s).also { key(it, if (RaidRun.arm == Arm.RIFLE) "PISTOLA" else "FUCILE", Color.argb(210, 40, 52, 74), 10.5f) } }
        } else if (CrewRun.aboard.isNotEmpty()) { val n = CrewRun.aboard.size; val r = RectF(lay.margin, lay.h * 0.42f - 30 * s, lay.margin + 118 * s, lay.h * 0.42f - 6 * s); ink.glass(r, 12 * s, Color.argb(150, 10, 16, 26)); fit(if (n == 1) "1 collega a bordo" else "$n colleghi a bordo", r.left + 10 * s, r.centerY() + 3.4f * s, r.width() - 20 * s, 9.5f, Theme.TEXT) }
        if (RaidRun.gun?.wanted == true) { val f = b.fire; sight = RectF(f[2] - 124 * s, f[1] - 44 * s, f[2], f[1] - 8 * s).also { key(it, if (RaidRun.aimed) "ABBASSA" else "MIRINO", Color.argb(210, 40, 52, 74), 10.5f) } }
        if (CrewRun.knock.isNotEmpty()) { val q = b.offer(top); val r = RectF(q[0], q[1], q[2], q[1] + 58 * s); ink.panel(r, 16 * s, blue); ink.fill.style = Paint.Style.FILL; ink.fill.color = blue; c.drawRoundRect(RectF(r.left + 16 * s, r.top + 2 * s, r.left + 16 * s + (r.width() - 32 * s) * (1f - CrewRun.knockT).coerceIn(0f, 1f), r.top + 4.5f * s), 2 * s, 2 * s, ink.fill)
            fit(CrewRun.knock, r.left + 16 * s, r.top + 27 * s, r.width() - 210 * s, 14f, Theme.TEXT, true); fit("vuole salire sulla tua lancia", r.left + 16 * s, r.top + 43 * s, r.width() - 210 * s, 10f, Theme.TEXT_DIM); yes = RectF(r.right - 100 * s, r.top + 12 * s, r.right - 12 * s, r.bottom - 10 * s).also { key(it, "SALI", green, 12.5f) }; no = RectF(r.right - 178 * s, r.top + 12 * s, r.right - 106 * s, r.bottom - 10 * s).also { key(it, "NO", Color.rgb(96, 104, 118), 12f) } }
    }
    fun down(x: Float, y: Float): Boolean {
        for (i in rows.indices) if (rows[i].contains(x, y)) { RaidRun.tapWord = i; open = false; return true }; if (talk?.contains(x, y) == true) { open = !open; return true }
        if (yes?.contains(x, y) == true) { CrewRun.tapYes = true; return true }; if (no?.contains(x, y) == true) { CrewRun.tapNo = true; return true }; if (off?.contains(x, y) == true) { CrewRun.tapOff = true; return true }
        if (gun?.contains(x, y) == true) { CrewRun.tapSeat = true; return true }; if (sight?.contains(x, y) == true) { RaidRun.aimed = !RaidRun.aimed; return true }; return false
    }
}
