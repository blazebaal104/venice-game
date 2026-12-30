// Going out in a friend's launch (jobs/CrewRun), on the screen (who knocks: ui/KnockView): when you are carried, whose guest you are,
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
    private var s = 1f; private val blue = Color.rgb(76, 141, 255); private val green = Color.rgb(96, 200, 128); private var off: RectF? = null; private var sight: RectF? = null
    private fun fit(t: String, x: Float, y: Float, w: Float, z0: Float, col: Int, black: Boolean = false, al: Paint.Align = Paint.Align.LEFT) { val f = if (black) Theme.black else Theme.condensedBold; var z = z0; while (z > z0 * 0.7f && ink.width(t, z, f) > w) z -= 0.25f; val k = min(1f, w / max(1f, ink.width(t, z, f))); if (k < 1f) ink.text.textScaleX = k; ink.label(t, x, y, z, col, al, f); ink.text.textScaleX = 1f }
    private fun key(r: RectF, t: String, col: Int, z: Float = 11f) { ink.fill.style = Paint.Style.FILL; ink.fill.color = col; ink.c.drawRoundRect(r, 13 * s, 13 * s, ink.fill); fit(t, r.centerX(), r.centerY() + z * 0.36f * s, r.width() - 10 * s, z, Color.WHITE, true, Paint.Align.CENTER) }
    private var talk: RectF? = null; private val rows = ArrayList<RectF>(); private var open = false
    /** the preset words: a key by the map, six lines when it is open. For whoever has somebody to say them to, or a robbery on */
    private fun talk(lay: HudSafe.Layout) {
        talk = null; rows.clear(); if (CrewRun.mates.isEmpty() && CrewRun.aboard.isEmpty() && !CrewRun.riding && !RaidRun.busy || RaidRun.still) { open = false; return }
        val k = PoliceBoxes(lay).talk; val r = RectF(k[0], k[1], k[2], k[3]); val y = r.bottom + 8 * s; talk = r; key(r, if (open) "CHIUDI" else "PARLA" + (if (CrewRun.aboard.isNotEmpty()) " ${CrewRun.aboard.size}" else ""), if (open) Color.rgb(74, 60, 64) else Color.argb(210, 40, 52, 74), 10.5f); if (!open) return; val w = RaidRun.Word.values()
        for (i in w.indices) { val q = RectF(r.right - (i % 2 + 1) * 88 * s + 6 * s, y + (i / 2) * 38 * s, r.right - (i % 2) * 88 * s, y + (i / 2) * 38 * s + 33 * s); rows.add(q); key(q, w[i].short.uppercase(), if (w[i].ping == com.blazebaal.venice.core.net.Ping.Kind.HELP) Color.rgb(178, 52, 46) else blue, 10.5f) }
    }
    /** the sight of the rifle: everything black but a disc, and a thin cross */
    fun scope(lay: HudSafe.Layout) {
        val k = RaidRun.sight; if (k < 0.55f || !com.blazebaal.venice.jobs.Armory.scoped) return; s = lay.s; val c = ink.c; val a = ((k - 0.55f) / 0.45f).coerceIn(0f, 1f); val x = lay.w / 2; val y = lay.h / 2; val r = lay.h * 0.44f
        ink.path.reset(); ink.path.fillType = Path.FillType.EVEN_ODD; ink.path.addRect(0f, 0f, lay.w, lay.h, Path.Direction.CW); ink.path.addCircle(x, y, r, Path.Direction.CW); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb((255 * a).toInt(), 3, 3, 4); c.drawPath(ink.path, ink.fill); ink.path.fillType = Path.FillType.WINDING
        ink.stroke.color = Color.argb((235 * a).toInt(), 8, 8, 9); ink.stroke.strokeWidth = 1.3f * s; val g = 9 * s; c.drawLine(x - r, y, x - g, y, ink.stroke); c.drawLine(x + g, y, x + r, y, ink.stroke); c.drawLine(x, y + g, x, y + r, ink.stroke); for (i in 1..4) { val w = (6 - i) * 2 * s; c.drawLine(x - w, y + i * r * 0.13f, x + w, y + i * r * 0.13f, ink.stroke) }
        ink.stroke.strokeWidth = 4 * s; c.drawLine(x - r, y, x - r * 0.55f, y, ink.stroke); c.drawLine(x + r * 0.55f, y, x + r, y, ink.stroke); c.drawLine(x, y + r * 0.62f, x, y + r, ink.stroke); ink.fill.color = Color.argb((255 * a).toInt(), 255, 58, 44); c.drawCircle(x, y, 1.9f * s, ink.fill)
    }
    fun draw(lay: HudSafe.Layout, b: PoliceBoxes, top: Float) {
        s = lay.s; talk(lay); cabin = null; lamp = null; loud = null; says.clear(); off = null; sight = null; val c = ink.c
        walk = null; val dw = CrewRun.deck; if (dw == null || dw.going) { stickId = -1; CrewRun.stickX = 0f; CrewRun.stickY = 0f }
        if (CrewRun.riding && dw != null) {      // on your feet: the stick, your place, the way off
            val y = lay.h - lay.margin; val rr = 54 * s; val cx = lay.margin + rr; val cy = y - rr; if (!dw.going) { stick = floatArrayOf(cx, cy, rr); ink.glassCircle(cx, cy, rr, Color.argb(120, 10, 16, 26)); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(215, 236, 240, 246); c.drawCircle(cx - CrewRun.stickX * rr * 0.55f, cy - CrewRun.stickY * rr * 0.55f, rr * 0.36f, ink.fill) }
            if (!dw.going && CrewRun.nearDoor) cabin = RectF(cx + rr + 124 * s, y - 86 * s, cx + rr + 228 * s, y - 47 * s).also { key(it, "ENTRA", blue, 12f) }
            val x = cx + rr + 12 * s; walk = RectF(x, y - 86 * s, x + 104 * s, y - 47 * s).also { key(it, if (dw.going) "ARRIVO" else "AL POSTO", blue, 10.5f) }; off = RectF(x, y - 39 * s, x + 104 * s, y).also { key(it, "SCENDI", Color.rgb(150, 52, 46), 10.5f) }
        } else if (CrewRun.riding) {
            val k0 = Color.argb(210, 40, 52, 74); if (CrewRun.mayWalk && CrewRun.through == 0) { if (!CrewRun.seated) walk = rf(b.crew(0, 0)).also { key(it, "CAMMINA", k0, 10.5f) }; if (CrewRun.nearDoor || CrewRun.seated) cabin = rf(b.crew(1, 0)).also { key(it, if (CrewRun.seated) "ESCI" else "ENTRA", blue, 12f) } }
            // the launch's own things, for whoever isn't steering: the searchlight in your hand, the loudspeaker
            if (!RaidRun.busy) { lamp = rf(b.crew(0, 1)).also { key(it, if (com.blazebaal.venice.jobs.CrewLink.holdLamp) "LASCIA IL FARO" else "FARO A MANO", if (com.blazebaal.venice.jobs.CrewLink.holdLamp) Color.rgb(196, 160, 60) else k0, 10f) }; loud = rf(b.crew(1, 1)).also { key(it, if (lines) "CHIUDI" else "ALTOPARLANTE", if (lines) Color.rgb(74, 60, 64) else k0, 10f) }
                if (lines) for ((i, q) in com.blazebaal.venice.jobs.CrewLink.LOUD.withIndex()) says.add(rf(b.crew(i % 3, 2 + i / 3)).also { key(it, q.first.uppercase(), blue, 10.5f) }) } else lines = false
            val y = lay.h - lay.margin; val x = lay.margin; val r = RectF(x, y - 50 * s, x + 214 * s, y); ink.glass(r, 14 * s, Color.argb(185, 10, 16, 26)); fit("A bordo con ${CrewRun.driver}", r.left + 12 * s, r.top + 19 * s, 118 * s, 11.5f, Theme.TEXT, true); fit(if (com.blazebaal.venice.jobs.CrewLink.odd) "Versione diversa: aggiornate" else if (CrewRun.seated) "In cabina, accanto a lui" else "A poppa", r.left + 12 * s, r.top + 35 * s, 118 * s, 9.5f, Theme.TEXT_DIM)
            off = RectF(r.right - 74 * s, r.top + 8 * s, r.right - 8 * s, r.bottom - 8 * s).also { key(it, "SCENDI", Color.rgb(150, 52, 46), 10.5f) }
        }
        if (com.blazebaal.venice.jobs.ArmedRun.gun?.wanted == true) { val f = b.fire; sight = RectF(f[2] - 124 * s, f[1] - 44 * s, f[2], f[1] - 8 * s).also { key(it, if (RaidRun.aimed) "ABBASSA" else "MIRINO", Color.argb(210, 40, 52, 74), 10.5f) } }
    }
    // ---- walking about on her deck
    private var cabin: RectF? = null; private var lamp: RectF? = null; private var loud: RectF? = null; private var lines = false; private val says = ArrayList<RectF>(); private fun rf(a: FloatArray) = RectF(a[0], a[1], a[2], a[3])
    private var walk: RectF? = null; private var stick: FloatArray? = null; private var stickId = -1
    fun grab(id: Int, x: Float, y: Float): Boolean { val q = stick ?: return false; if (CrewRun.deck == null || stickId >= 0 || hypot(x - q[0], y - q[1]) > q[2] * 1.25f) return false; stickId = id; move(id, x, y); return true }
    fun move(id: Int, x: Float, y: Float): Boolean { val q = stick; if (id != stickId || q == null) return false; val u = (q[0] - x) / (q[2] * 0.75f); val v = (q[1] - y) / (q[2] * 0.75f); val m = max(1f, hypot(u, v)); CrewRun.stickX = u / m; CrewRun.stickY = v / m; return true }
    fun up(id: Int) { if (id == stickId || id == -2) { stickId = -1; CrewRun.stickX = 0f; CrewRun.stickY = 0f } }
    fun down(x: Float, y: Float): Boolean {
        if (cabin?.contains(x, y) == true) { CrewRun.tapCabin = true; return true }; if (lamp?.contains(x, y) == true) { com.blazebaal.venice.jobs.CrewLink.lampSwitch(); return true }; if (loud?.contains(x, y) == true) { lines = !lines; return true }
        for (i in says.indices) if (says[i].contains(x, y)) { com.blazebaal.venice.jobs.CrewLink.speaker(i); lines = false; return true }
        if (walk?.contains(x, y) == true) { CrewRun.tapFeet = true; return true }
        for (i in rows.indices) if (rows[i].contains(x, y)) { RaidRun.tapWord = i; open = false; return true }; if (talk?.contains(x, y) == true) { open = !open; return true }
        if (off?.contains(x, y) == true) { CrewRun.tapOff = true; return true }
        if (sight?.contains(x, y) == true) { RaidRun.aimed = !RaidRun.aimed; return true }; return false
    }
}
