// At the Pescheria: "Ormeggia" (or what is missing for it, or when it opens), the way there and back to the shoals, the
// receipt that fills line by line while the fishmonger weighs, the total; and the fish finder's small screen at the wheel.
// Part of ui/FishingHud, which hands it the fingers.
package com.blazebaal.venice.ui

import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.blazebaal.venice.core.FishBoxes
import com.blazebaal.venice.core.FishData
import com.blazebaal.venice.core.HudSafe
import com.blazebaal.venice.core.MarketVisit
import com.blazebaal.venice.jobs.FishingRun
import com.blazebaal.venice.jobs.JobBook
import java.util.Locale
import kotlin.math.*

class MarketHud(private val ink: Ink, private val button: (RectF, String, Int, Boolean, Float, Float) -> Unit) {
    private val v get() = FishingRun.visit
    private val f get() = JobBook.fishing
    private val finder = FinderPaint()
    private fun rf(a: FloatArray) = RectF(a[0], a[1], a[2], a[3])
    private fun money(e: Float) = String.format(Locale.ITALY, "%,.2f", e)
    private val gold = Color.rgb(255, 204, 72); private val green = Color.rgb(80, 220, 140)

    /** at the wheel */
    fun wheel(b: FishBoxes, s: Float, pulse: Float) {
        val r = rf(b.sell); val near = GameState.fishMarket.isNotEmpty(); val some = f.hold.isNotEmpty()
        if (near) {
            if (!FishingRun.open) button(r, "APRE ALLE ${FishData.markets.first().open}:00", Color.GRAY, false, 0f, 12f)
            else if (some) { if (FishingRun.canMoor) button(rf(b.prepare), "ORMEGGIA", gold, true, pulse, 15f) else FishingRun.moorHint.let { h -> if (h.isNotEmpty() && h != MarketVisit.FAR) button(r, h, Color.GRAY, false, 0f, 11f) } }
        } else if (some) button(r, if (FishingRun.toMarket) "TORNA ALLE ZONE" else "VAI AL MERCATO", if (FishingRun.toMarket) Color.GRAY else green, !FishingRun.toMarket && f.nearlyFull, 0f, 11f)
        // the fish finder, if one is fitted: the same picture as on the dash
        if (f.finderLv > 0) {
            val q = rf(HudSafe.vitals(b.lay, com.blazebaal.venice.ui.Settings.damage)); ink.glass(q, 9 * s, Color.argb(235, 8, 14, 22)); q.inset(3 * s, 3 * s); val sv = ink.c.save(); ink.c.clipRect(q)
            finder.draw(ink.c, q.left, q.top, q.width(), q.height(), FishingRun.sounder, f.finderLv); ink.c.restoreToCount(sv)
        }
    }
    /** a finger at the wheel: true if one of these took it */
    fun wheelDown(b: FishBoxes, x: Float, y: Float): Boolean {
        fun on(a: FloatArray) = x >= a[0] && x <= a[2] && y >= a[1] && y <= a[3]
        if (GameState.fishMarket.isNotEmpty()) { if (FishingRun.canMoor && on(b.prepare)) { FishingRun.moor(); return true }; return false }
        if (f.hold.isNotEmpty() && on(b.sell)) { FishingRun.market(); return true }
        return false
    }

    private var shownFor: Any? = null; private var shift = 0f
    /** moored: the receipt */
    fun visit(b: FishBoxes, s: Float, top: Float, pulse: Float) {
        val ph = v.phase; val l = v.loads
        if (ph == MarketVisit.Phase.UNLOAD || ph == MarketVisit.Phase.WEIGH) { ink.text.setShadowLayer(4 * s, 0f, s, Color.BLACK); ink.label("Tocca per fare prima", b.arcX, b.lay.h - b.lay.margin - 12 * s, 12f, Theme.TEXT, Paint.Align.CENTER); ink.text.clearShadowLayer() }
        if (ph != MarketVisit.Phase.WEIGH && ph != MarketVisit.Phase.PAID || l.isEmpty()) return
        val c = ink.c; val r = rf(b.receipt(top)); val paid = ph == MarketVisit.Phase.PAID; val done = min(v.done, l.size)
        // paper with a torn foot
        val foot = r.bottom - (if (paid) 48 * s else 0f); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(90, 0, 0, 0); c.drawRoundRect(r.left + 2 * s, r.top + 4 * s, r.right + 2 * s, foot + 4 * s, 4 * s, 4 * s, ink.fill)
        ink.path.reset(); ink.path.moveTo(r.left, r.top); ink.path.lineTo(r.right, r.top); ink.path.lineTo(r.right, foot - 5 * s); val n = 22; for (i in 1..n) ink.path.lineTo(r.right - r.width() * i / n, foot - (if (i % 2 == 0) 5 * s else 0f)); ink.path.close()
        ink.fill.color = Color.rgb(250, 247, 236); c.drawPath(ink.path, ink.fill)
        val x0 = r.left + 12 * s; val x1 = r.right - 12 * s; val dark = Color.rgb(34, 36, 40); val dim = Color.rgb(112, 112, 108); val cx = r.centerX()
        ink.label("PESCHERIA DI RIALTO", cx, r.top + 18 * s, 14f, dark, Paint.Align.CENTER, Theme.black, 0.06f)
        val xk = x0 + (x1 - x0) * 0.60f; val xp = x0 + (x1 - x0) * 0.80f; val hy = r.top + 33 * s
        ink.label("SPECIE", x0, hy, 8.5f, dim); ink.label("KG", xk, hy, 8.5f, dim, Paint.Align.RIGHT); ink.label("€/KG", xp, hy, 8.5f, dim, Paint.Align.RIGHT); ink.label("EURO", x1, hy, 8.5f, dim, Paint.Align.RIGHT)
        ink.stroke.color = Color.argb(120, 60, 60, 60); ink.stroke.strokeWidth = s; c.drawLine(x0, hy + 4 * s, x1, hy + 4 * s, ink.stroke)
        // the lines: the newest always in sight, the older ones slide up under the head
        val a = hy + 6 * s; val z = foot - 40 * s; val row = 17 * s; val fits = max(1, ((z - a) / row).toInt()); if (shownFor !== l) { shownFor = l; shift = 0f }
        shift += (max(0, done - fits) - shift) * 0.18f; val sv = c.save(); c.clipRect(r.left, a, r.right, z)
        for (i in 0 until done) {
            val y = a + (i - shift) * row + 13 * s; if (y < a - row || y > z + row) continue
            val q = l[i]; val t = q.sp.it.substringBefore(" (") + if (q.n > 1) " ×${q.n}" else ""; var e = 12f; while (e > 8f && ink.width(t, e, Theme.condensedBold) > xk - x0 - 40 * s) e -= 0.5f
            if (i == done - 1 && !paid) { ink.fill.color = Color.rgb(255, 236, 170); c.drawRect(r.left, y - 13 * s, r.right, y + 4 * s, ink.fill) }
            ink.label(t, x0, y, e, dark); ink.label(String.format(Locale.ITALY, "%.3f", q.kg), xk, y, 11.5f, dark, Paint.Align.RIGHT, Theme.condensed); ink.label(money(q.perKg), xp, y, 11.5f, dark, Paint.Align.RIGHT, Theme.condensed); ink.label(money(q.eur), x1, y, 12f, dark, Paint.Align.RIGHT)
        }
        c.restoreToCount(sv); c.drawLine(x0, z + 2 * s, x1, z + 2 * s, ink.stroke)
        ink.label("TOTALE", x0, z + 23 * s, 15f, dark, face = Theme.black); ink.label("€ ${money(v.total)}", x1, z + 24 * s, if (paid) 20f else 17f, if (paid) Color.rgb(16, 120, 62) else dark, Paint.Align.RIGHT, Theme.black)
        if (paid && FishingRun.lastSpent > 0.005f) ink.label("esca e ghiaccio  − € ${money(FishingRun.lastSpent)}", x1, z + 36 * s, 9.5f, dim, Paint.Align.RIGHT, Theme.condensed)
        if (paid) button(rf(b.done(top)), "FATTO", green, true, pulse, 15f)
    }
    fun visitDown(b: FishBoxes, top: Float, x: Float, y: Float) { val d = b.done(top); if (v.phase == MarketVisit.Phase.PAID) { if (x >= d[0] && x <= d[2] && y >= d[1] && y <= d[3]) FishingRun.leave() } else FishingRun.tap() }
}
