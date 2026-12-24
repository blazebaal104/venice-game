// The robberies the police go after together, on the screen (jobs/RaidRun): the alert with its two answers, a mark on each of their boats,
// how you are, who is with you, the arrest and the hand to a colleague who is down. The gun's buttons are ArmedHud's.
package com.blazebaal.venice.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.blazebaal.venice.core.HudSafe
import com.blazebaal.venice.core.PoliceBoxes
import com.blazebaal.venice.core.Raid
import com.blazebaal.venice.jobs.PoliceRun
import com.blazebaal.venice.jobs.RaidRun
import kotlin.math.*

class RaidHud(private val ink: Ink, private val armed: ArmedHud) {
    private var s = 1f; private val blue = Color.rgb(76, 141, 255); private val red = Color.rgb(255, 84, 72); private val green = Color.rgb(120, 230, 150); private val amber = Color.rgb(255, 199, 44); private var card: RectF? = null; private var mate: RectF? = null; private var act: RectF? = null
    private fun rf(a: FloatArray) = RectF(a[0], a[1], a[2], a[3])
    private fun fit(t: String, x: Float, y: Float, w: Float, z0: Float, col: Int, black: Boolean = false, al: Paint.Align = Paint.Align.LEFT) { val f = if (black) Theme.black else Theme.condensedBold; var z = z0; while (z > z0 * 0.7f && ink.width(t, z, f) > w) z -= 0.25f; val k = min(1f, w / max(1f, ink.width(t, z, f))); if (k < 1f) ink.text.textScaleX = k; ink.label(t, x, y, z, col, al, f); ink.text.textScaleX = 1f }
    private fun button(r: RectF, t: String, col: Int, size: Float = 13f, fill: Float = -1f) { val c = ink.c; val q = min(r.height() / 2, 16 * s); ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, Color.rgb(min(255, Color.red(col) + 34), min(255, Color.green(col) + 34), min(255, Color.blue(col) + 34)), col, Shader.TileMode.CLAMP); c.drawRoundRect(r, q, q, ink.fill); ink.fill.shader = null
        if (fill >= 0f) { ink.fill.color = Color.argb(110, 0, 0, 0); val sv = c.save(); c.clipRect(r.left + r.width() * fill, r.top, r.right, r.bottom); c.drawRoundRect(r, q, q, ink.fill); c.restoreToCount(sv) }
        fit(t, r.centerX(), r.centerY() + size * 0.36f * s, r.width() - 12 * s, size, if (Color.red(col) * 0.3f + Color.green(col) * 0.59f + Color.blue(col) * 0.11f > 130f) Color.rgb(8, 16, 30) else Color.WHITE, true, Paint.Align.CENTER) }
    private fun yes(r: RectF) = RectF(r.centerX() - 16 * s, r.bottom - 42 * s, r.right - 12 * s, r.bottom - 10 * s)
    private fun no(r: RectF) = RectF(r.left + 12 * s, r.bottom - 42 * s, r.centerX() - 24 * s, r.bottom - 10 * s)

    /** true: a robbery has the middle of the screen, the rest of the police's things wait */
    fun draw(lay: HudSafe.Layout, b: PoliceBoxes, top: Float): Boolean {
        s = lay.s; card = null; act = null; mate = null; val o = RaidRun.offer; val now = System.currentTimeMillis(); val pk = 0.5f + 0.5f * sin((now % 100000L) / 210f)
        if (o != null) { val i = o.inc; if (i != null) { val q = rf(b.offer(top)); val r = RectF(q.left, q.top, q.right, q.top + 116 * s); card = r; val e = 1f - (1f - (RaidRun.offerT / 0.3f).coerceIn(0f, 1f)).pow(3); val c = ink.c; val sv = c.save(); c.translate(0f, (e - 1f) * 40 * s); ink.panel(r, 18 * s, if ((now / 260L) % 2L == 0L) blue else red)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = red; val k = (1f - RaidRun.offerT / RaidRun.OFFER_S).coerceIn(0f, 1f); c.drawRoundRect(RectF(r.left + 18 * s, r.top + 2 * s, r.left + 18 * s + (r.width() - 36 * s) * k, r.top + 4.5f * s), 2 * s, 2 * s, ink.fill)
            ink.badge(r.left + 27 * s, r.top + 30 * s, 14 * s, red, "target"); val x = r.left + 50 * s; val n = o.officers.size; ink.label("CENTRALE · A TUTTE LE PATTUGLIE", x, r.top + 20 * s, 8.5f, blue, spacing = 0.12f); fit("RAPINA IN CORSO", x, r.top + 38 * s, r.width() - 150 * s, 16f, Theme.TEXT, true)
            fit(i.place.replaceFirstChar { it.uppercase() }, x, r.top + 53 * s, r.width() - 150 * s, 10.5f, Theme.TEXT_DIM); fit(RaidRun.meters(hypot(i.x - GameState.x, i.y - GameState.y)), r.right - 14 * s, r.top + 34 * s, 92 * s, 15f, amber, true, Paint.Align.RIGHT)
            fit(if (n == 0) "nessuno ancora" else if (n == 1) "1 agente sta andando" else "$n agenti stanno andando", r.right - 14 * s, r.top + 49 * s, 100 * s, 9f, if (n > 0) green else Theme.TEXT_DIM, false, Paint.Align.RIGHT); button(yes(r), "ANDIAMO", red, 13.5f); button(no(r), "IGNORA", Color.rgb(96, 104, 118), 12f); c.restoreToCount(sv) }
            return true }
        val rd = RaidRun.raid ?: return false; val on = RaidRun.busy; if (!on) return false; val c = ink.c
        for (m in RaidRun.marks) mark(lay, m, top)
        // hurt: the edges of the picture, and gone dark when you are down
        val h = (1f - RaidRun.hurtT / 0.7f).coerceIn(0f, 1f); val low = if (RaidRun.down) 1f else ((0.5f - RaidRun.hp) * 1.4f).coerceIn(0f, 0.6f); val a = max(h * 0.55f, low * 0.75f); if (a > 0.01f) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.BLACK; ink.fill.alpha = 255; ink.fill.shader = RadialGradient(lay.w / 2, lay.h / 2, hypot(lay.w, lay.h) * 0.56f, intArrayOf(Color.argb(if (RaidRun.down) 120 else 0, 20, 0, 0), Color.argb((235 * a).toInt(), 120, 8, 4)), floatArrayOf(0.45f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, lay.w, lay.h, ink.fill); ink.fill.shader = null }
        if (RaidRun.down) { fit("SEI A TERRA", lay.w / 2, lay.h * 0.44f, lay.w * 0.6f, 26f, Color.WHITE, true, Paint.Align.CENTER); fit(if (RaidRun.help > 0f) "ti stanno rimettendo in piedi" else "resisti: arriva aiuto", lay.w / 2, lay.h * 0.44f + 22 * s, lay.w * 0.5f, 12f, Theme.TEXT_DIM, false, Paint.Align.CENTER); val r = RectF(lay.w / 2 - 80 * s, lay.h * 0.44f + 34 * s, lay.w / 2 + 80 * s, lay.h * 0.44f + 40 * s); bar(r, RaidRun.help, green); return true }
        // you, and those who are with you: one line under the banner
        val e = rf(b.escape(top)); ink.glass(e, e.height() / 2, Color.argb(170, 10, 16, 26)); ink.label("TU", e.left + 10 * s, e.centerY() + 3.2f * s, 9f, Theme.TEXT_DIM); bar(RectF(e.left + 28 * s, e.centerY() - 3 * s, e.left + 118 * s, e.centerY() + 3 * s), RaidRun.hp, if (RaidRun.hp < 0.35f) red else green)
        val free = rd.men.count { it.free }; val given = rd.men.count { it.does == Raid.Does.HANDS }; val out = rd.men.count { it.does == Raid.Does.CUFFED || it.does == Raid.Does.DOWN }; val n = RaidRun.case?.officers?.size ?: 1
        fit("In fuga $free · Arresi $given · Presi $out" + (if (n > 1) " · Agenti $n" else ""), e.left + 128 * s, e.centerY() + 3.4f * s, e.width() - 138 * s, 9.5f, Theme.TEXT)
        val f = rf(b.fire); try { armed.draw(c, f, s, lay.w, lay.h) } catch (q: Throwable) { android.util.Log.e("Venice", "raid gun hud", q) }
        // the one thing to do now, over the gun
        val r = if (armed.takes) RectF(f.left - 132 * s, f.bottom - 50 * s, f.left - 10 * s, f.bottom - 4 * s) else rf(b.main)
        if (RaidRun.canHelp.isNotEmpty()) { act = r; button(r, "RIANIMA ${RaidRun.canHelp.uppercase()}", green, 12f, if (RaidRun.help > 0f) RaidRun.help else -1f) } else if (RaidRun.boarding) fit("Accostiamo…", r.right, r.centerY(), 200 * s, 13f, Theme.TEXT, true, Paint.Align.RIGHT) else if (RaidRun.canCuff) { act = r; button(r, "ARRESTA", amber, 14f + pk); if (RaidRun.canMate) { val q = RectF(r.left, r.top - 46 * s, r.right, r.top - 8 * s); mate = q; button(q, "MANDA IL COLLEGA", blue, 10.5f) } }
        button(rf(b.siren), "SIRENA", if (PoliceRun.freeSiren) blue else Color.rgb(60, 68, 82), 10f); button(rf(b.lamp), "FARO", if (PoliceRun.search) Color.rgb(255, 226, 150) else Color.rgb(60, 68, 82), 10f); button(rf(b.scan), "LASCIA", Color.rgb(74, 60, 64), 9f)
        return true
    }
    private fun bar(r: RectF, k: Float, col: Int) { val c = ink.c; val q = r.height() / 2; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(70, 255, 255, 255); c.drawRoundRect(r, q, q, ink.fill); if (k > 0.01f) { ink.fill.color = col; c.drawRoundRect(RectF(r.left, r.top, r.left + max(2 * q, r.width() * k.coerceIn(0f, 1f)), r.bottom), q, q, ink.fill) } }
    private fun mark(lay: HudSafe.Layout, m: RaidRun.Mark, top: Float) {
        if (m.x < 0.02f || m.x > 0.98f || m.y < 0.05f || m.y > 0.95f || m.dist > 430f) return; val c = ink.c; val x = m.x * lay.w; val y = m.y * lay.h; val col = if (m.kind == 2) green else if (m.kind == 1) amber else red; val w = (900f / max(14f, m.dist)).coerceIn(9f, 34f) * s
        ink.stroke.color = col; ink.stroke.strokeWidth = 2 * s; if (m.dist > 26f) { c.drawLine(x - w * 0.5f, y - 6 * s, x, y, ink.stroke); c.drawLine(x + w * 0.5f, y - 6 * s, x, y, ink.stroke) }
        val t = if (m.kind == 2) "ARRESI" else if (m.kind == 1) "FERMI" else "${m.kmh.roundToInt()} km/h"; val d = "${m.dist.roundToInt()} m"; val tw = ink.width(t, 10f, Theme.black) + ink.width(d, 9f) + 20 * s; val p = RectF(x - tw / 2, y - 28 * s, x + tw / 2, y - 13 * s); if (p.top < top + 24 * s) return
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(150, 6, 12, 22); c.drawRoundRect(p, 7 * s, 7 * s, ink.fill); ink.label(t, p.left + 7 * s, p.bottom - 4 * s, 10f, col, face = Theme.black); ink.label(d, p.right - 7 * s, p.bottom - 4 * s, 9f, Theme.TEXT, Paint.Align.RIGHT); if (m.kind == 0 && m.motor < 0.99f) bar(RectF(p.left + 4 * s, p.top - 4 * s, p.right - 4 * s, p.top - 1.5f * s), m.motor, amber)
    }
    /** true: the touch was for this */
    fun down(x: Float, y: Float, b: PoliceBoxes): Boolean {
        card?.let { r -> if (yes(r).contains(x, y)) { RaidRun.tapAnswer = 1; return true }; if (no(r).contains(x, y)) { RaidRun.tapAnswer = 2; return true }; return r.contains(x, y) }
        if (!RaidRun.busy) return false; if (RaidRun.down || RaidRun.scene >= 0f || RaidRun.taking) return true; mate?.let { if (it.contains(x, y)) { RaidRun.tapMate = true; return true } }; act?.let { if (it.contains(x, y)) { if (RaidRun.canHelp.isNotEmpty()) RaidRun.tapHelp = true else RaidRun.tapCuff = true; return true } }
        if (rf(b.siren).contains(x, y)) { PoliceRun.tapSiren = true; return true }; if (rf(b.lamp).contains(x, y)) { PoliceRun.tapLamp = true; return true }; if (rf(b.scan).contains(x, y)) { RaidRun.tapLeave = true; return true }
        return armed.takes && armed.down(x, y)
    }
}
