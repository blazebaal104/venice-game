// Going out in a friend's launch (jobs/CrewRun), on the screen (who knocks: ui/KnockView): when you are carried, whose guest you are,
// which gun, the sight and the way off. And, on the police card of the jobs, the list of those on duty.
package com.blazebaal.venice.ui

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.blazebaal.venice.core.Arm
import com.blazebaal.venice.core.HudMode
import com.blazebaal.venice.core.HudSafe
import com.blazebaal.venice.core.PoliceBoxes
import com.blazebaal.venice.core.Spot
import com.blazebaal.venice.core.net.Crew
import com.blazebaal.venice.jobs.CrewRun
import com.blazebaal.venice.jobs.PoliceRun
import com.blazebaal.venice.jobs.RaidRun
import com.blazebaal.venice.jobs.SceneRun
import kotlin.math.*

class CrewHud(private val ink: Ink) {
    private var s = 1f; private val blue = Color.rgb(76, 141, 255); private val green = Color.rgb(96, 200, 128); private var off: RectF? = null; private var offOf = "bordo"; private var sight: RectF? = null
    private fun fit(t: String, x: Float, y: Float, w: Float, z0: Float, col: Int, black: Boolean = false, al: Paint.Align = Paint.Align.LEFT) { val f = if (black) Theme.black else Theme.condensedBold; var z = z0; while (z > z0 * 0.7f && ink.width(t, z, f) > w) z -= 0.25f; val k = min(1f, w / max(1f, ink.width(t, z, f))); if (k < 1f) ink.text.textScaleX = k; ink.label(t, x, y, z, col, al, f); ink.text.textScaleX = 1f }
    private fun key(r: RectF, t: String, col: Int, z: Float = 11f) { ink.fill.style = Paint.Style.FILL; ink.fill.color = col; ink.c.drawRoundRect(r, 13 * s, 13 * s, ink.fill); fit(t, r.centerX(), r.centerY() + z * 0.36f * s, r.width() - 10 * s, z, Color.WHITE, true, Paint.Align.CENTER) }
    private var talk: RectF? = null; private val rows = ArrayList<RectF>(); private var open = false
    /** the preset words: a key by the map, six lines when it is open. For whoever has somebody to say them to, or a robbery on */
    private fun talk(lay: HudSafe.Layout) {
        talk = null; rows.clear(); if (PoliceRun.checkOpen || PoliceRun.cuffing || CrewRun.mates.isEmpty() && CrewRun.aboard.isEmpty() && !CrewRun.riding && !RaidRun.busy || RaidRun.still) { open = false; return }
        val k = Hud.places["parla"] ?: return; if (!k.shown) return; val r = Hud.box("parla")!!; talk = r; Hud.at("parla") { key(it, if (open) "CHIUDI" else "PARLA" + (if (CrewRun.aboard.isNotEmpty()) " ${CrewRun.aboard.size}" else ""), if (open) Color.rgb(74, 60, 64) else Color.argb(210, 40, 52, 74), 10.5f) }; if (!open) return; val w = RaidRun.Word.values(); val wide = 2 * 88 * s; val tall = (w.size + 1) / 2 * 38 * s
        // the words hang under the key, or stand over it when it is low on the screen
        val y = if (r.bottom + 8 * s + tall < lay.h) r.bottom + 8 * s else r.top - 3 * s - tall; val x1 = r.right.coerceIn(wide + 4 * s, lay.w - 4 * s)
        for (i in w.indices) { val q = RectF(x1 - (i % 2 + 1) * 88 * s + 6 * s, y + (i / 2) * 38 * s, x1 - (i % 2) * 88 * s, y + (i / 2) * 38 * s + 33 * s); rows.add(q); key(q, w[i].short.uppercase(), if (w[i].ping == com.blazebaal.venice.core.net.Ping.Kind.HELP) Color.rgb(178, 52, 46) else blue, 10.5f) }
    }
    /** what one sees through the sight (assets/jobs/gun/ret_...): from three times on the lens fills the picture, black round it; under that the mark alone, small, in the middle */
    fun scope(lay: HudSafe.Layout) {
        val A = com.blazebaal.venice.jobs.Armory; val g = com.blazebaal.venice.jobs.ArmedRun.gun ?: return; val k = RaidRun.sight; if (k < 0.55f || !g.wanted) return; val scoped = A.scoped; val q = A.sightOf(g.arm); if (!scoped && q == null) return
        s = lay.s; val c = ink.c; val a = ((k - 0.55f) / 0.45f).coerceIn(0f, 1f); val x = lay.w / 2; val y = lay.h / 2; val r = if (scoped) lay.h * 0.44f else lay.h * (if (g.st.zoom > 1.5f) 0.20f else 0.13f)
        if (scoped) { ink.path.reset(); ink.path.fillType = Path.FillType.EVEN_ODD; ink.path.addRect(0f, 0f, lay.w, lay.h, Path.Direction.CW); ink.path.addCircle(x, y, r, Path.Direction.CW); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb((255 * a).toInt(), 3, 3, 4); c.drawPath(ink.path, ink.fill); ink.path.fillType = Path.FillType.WINDING
            // the edge of the lens: darker towards the tube
            ink.fill.shader = RadialGradient(x, y, r, intArrayOf(0, 0, Color.argb((190 * a).toInt(), 0, 0, 0)), floatArrayOf(0f, 0.86f, 1f), Shader.TileMode.CLAMP); ink.fill.color = Color.WHITE; c.drawCircle(x, y, r, ink.fill); ink.fill.shader = null }
        if (!A.reticleOn) return; val b = q?.let { GunPics.of(it.file) }
        if (b != null) { ink.fill.color = Color.WHITE; ink.fill.alpha = (255 * a).toInt(); ink.fill.isFilterBitmap = true; c.drawBitmap(b, null, RectF(x - r, y - r, x + r, y + r), ink.fill); ink.fill.alpha = 255 }
        else if (scoped) { ink.stroke.color = Color.argb((235 * a).toInt(), 8, 8, 9); ink.stroke.strokeWidth = 1.3f * s; c.drawLine(x - r, y, x + r, y, ink.stroke); c.drawLine(x, y - r, x, y + r, ink.stroke) }
    }
    fun draw(lay: HudSafe.Layout, b: PoliceBoxes, top: Float) {
        s = lay.s; talk(lay); cabin = null; lamp = null; loud = null; says.clear(); off = null; sight = null; val c = ink.c
        walk = null; val dw = CrewRun.deck; if (dw == null || dw.going) { stickId = -1; CrewRun.stickX = 0f; CrewRun.stickY = 0f }
        sideKey = null
        // (over the quay, or face to face with somebody, the launch's keys have nothing to do with you)
        if (CrewRun.riding && !(PoliceRun.busyBoarding || PoliceRun.checkOpen) && CrewRun.walk == null && SceneRun.land == null) {
            val k0 = Color.argb(210, 40, 52, 74); val go = dw?.going == true; val placed = CrewRun.spot != Spot.FEET; val guns = Hud.mode() == HudMode.GUNS
            // on your feet: the stick; where there is a place, its key; from a place, up again
            if (dw != null && CrewRun.mayWalk) Hud.at("passi") { stick = floatArrayOf(it.centerX(), it.centerY(), it.width() / 2); val rr = it.width() / 2; ink.glassCircle(it.centerX(), it.centerY(), rr, Color.argb(120, 10, 16, 26)); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(215, 236, 240, 246); c.drawCircle(it.centerX() - CrewRun.stickX * rr * 0.55f, it.centerY() - CrewRun.stickY * rr * 0.55f, rr * 0.36f, ink.fill) } else stick = null
            if (CrewRun.mayWalk) {
                val t = if (placed) "ALZATI" else if (go) "" else CrewRun.near?.what ?: ""; if (t.isNotEmpty()) Hud.at("cabina") { walk = RectF(it); key(it, t, blue, 12f) }
                if (!CrewRun.indoors && !go) Hud.at("lato") { sideKey = RectF(it); key(it, "LATO", k0, 10.5f) }
                // (from the seat one gets up first: then there is the way out. Getting off the boat altogether is SCENDI)
                if (!go && (CrewRun.indoors && !placed || CrewRun.nearDoor)) Hud.at("entra") { cabin = RectF(it); key(it, if (CrewRun.indoors) "SUL PONTE" else "IN CABINA", k0, 10.5f) } }
            // the launch's own things, for whoever isn't steering: the searchlight in your hand, the loudspeaker
            if (!RaidRun.busy && !guns) { val CL = com.blazebaal.venice.jobs.CrewLink; if (CL.holdLamp || com.blazebaal.venice.render.DayCycle.night > 0.3f) Hud.at("faromano") { lamp = RectF(it); key(it, if (CL.holdLamp) "LASCIA IL FARO" else "FARO A MANO", if (CL.holdLamp) Color.rgb(196, 160, 60) else k0, 10f) }; if (lines || PoliceRun.run != null || PoliceRun.mission != null) Hud.at("voce") { loud = RectF(it); key(it, if (lines) "CHIUDI" else "ALTOPARLANTE", if (lines) Color.rgb(74, 60, 64) else k0, 10f) }
                if (lines) for ((i, q) in CL.LOUD.withIndex()) says.add(rf(b.crew(i % 3, i / 3)).also { key(it, q.first.uppercase(), blue, 10.5f) }) } else lines = false
            val slow = GameState.speedKmh < 25f      // (nobody gets off at full speed)
            if (guns) { } else if (dw != null) { if (slow) { offOf = "scendi"; Hud.at("scendi") { off = RectF(it); key(it, "SCENDI", Color.rgb(150, 52, 46), 10.5f) } } }
            else { offOf = "bordo"; Hud.at("bordo") { r -> ink.glass(r, 14 * s, Color.argb(185, 10, 16, 26)); fit("A bordo con ${CrewRun.driver}", r.left + 12 * s, r.top + 19 * s, 118 * s, 11.5f, Theme.TEXT, true); fit(if (com.blazebaal.venice.jobs.CrewLink.odd) "Versione diversa: aggiornate" else if (CrewRun.seated) "In cabina, accanto a lui" else if (CrewRun.sitting) "Seduto a poppa" else "Appoggiato", r.left + 12 * s, r.top + 35 * s, 118 * s, 9.5f, Theme.TEXT_DIM)
                if (slow) off = RectF(r.right - 74 * s, r.top + 8 * s, r.right - 8 * s, r.bottom - 8 * s).also { key(it, "SCENDI", Color.rgb(150, 52, 46), 10.5f) } } }
        }
        rackKey = null; if (com.blazebaal.venice.jobs.Armory.atRack && !(PoliceRun.busyBoarding || PoliceRun.checkOpen) && Hud.mode() != HudMode.GUNS) Hud.at("rastrelliera") { rackKey = RectF(it); key(it, "ARMERIA", Color.rgb(150, 112, 40), 11f) }
        if (com.blazebaal.venice.jobs.ArmedRun.gun?.wanted == true) { Hud.at("mira") { sight = RectF(it); key(it, if (RaidRun.aimed) "ABBASSA" else "MIRINO", if (RaidRun.aimed) blue else Color.argb(210, 40, 52, 74), 11f) } }
    }
    // ---- walking about on her deck
    private var cabin: RectF? = null; private var lamp: RectF? = null; private var loud: RectF? = null; private var lines = false; private val says = ArrayList<RectF>(); private fun rf(a: FloatArray) = RectF(a[0], a[1], a[2], a[3])
    private var rackKey: RectF? = null; private var walk: RectF? = null; private var sideKey: RectF? = null; private var stick: FloatArray? = null; private var stickId = -1
    fun grab(id: Int, fx: Float, fy: Float): Boolean { val x = Hud.x("passi", fx); val y = Hud.y("passi", fy); val q = stick ?: return false; if (CrewRun.deck == null || stickId >= 0 || hypot(x - q[0], y - q[1]) > q[2] * 1.25f) return false; if (!Hud.shown("passi")) return false; stickId = id; move(id, fx, fy); return true }
    fun move(id: Int, fx: Float, fy: Float): Boolean { val x = Hud.x("passi", fx); val y = Hud.y("passi", fy); val q = stick; if (id != stickId || q == null) return false; val u = (q[0] - x) / (q[2] * 0.75f); val v = (q[1] - y) / (q[2] * 0.75f); val m = max(1f, hypot(u, v)); CrewRun.stickX = u / m; CrewRun.stickY = v / m; return true }
    fun up(id: Int) { if (id == stickId || id == -2) { stickId = -1; CrewRun.stickX = 0f; CrewRun.stickY = 0f } }
    fun down(x: Float, y: Float): Boolean {
        if (rackKey != null && Hud.hit("rastrelliera", x, y)) { com.blazebaal.venice.jobs.Armory.openRack(); return true }
        if (sideKey != null && Hud.hit("lato", x, y)) { CrewRun.tapSide = true; return true }; if (cabin != null && Hud.hit("entra", x, y)) { CrewRun.tapCabin = true; return true }; if (lamp != null && Hud.hit("faromano", x, y)) { com.blazebaal.venice.jobs.CrewLink.lampSwitch(); return true }; if (loud != null && Hud.hit("voce", x, y)) { lines = !lines; return true }
        for (i in says.indices) if (says[i].contains(x, y)) { com.blazebaal.venice.jobs.CrewLink.speaker(i); lines = false; return true }
        if (walk != null && Hud.hit("cabina", x, y)) { CrewRun.tapFeet = true; return true }
        for (i in rows.indices) if (rows[i].contains(x, y)) { RaidRun.tapWord = i; open = false; return true }; if (talk?.contains(x, y) == true) { open = !open; return true }
        if (off?.let { Hud.hit(offOf, it, x, y) } == true) { CrewRun.tapOff = true; return true }
        if (sight != null && Hud.near("mira", x, y, 2 * s)) { RaidRun.aimed = !RaidRun.aimed; return true }; return false
    }
}
