// The cargo job's own HUD: the depot's board with its orders, the crane's levers under the fingers while it works, the
// button to hurry the crew, the mooring button, the card at the end. What to do and where is the banner's (ui/JobBannerView).
package com.blazebaal.venice.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import com.blazebaal.venice.core.Cargo
import com.blazebaal.venice.core.CargoJob
import com.blazebaal.venice.core.HudSafe
import com.blazebaal.venice.core.WordFit
import com.blazebaal.venice.jobs.CargoRun
import kotlin.math.*

class CargoHud(private val ink: Ink) {
    private var s = 1f; private var w = 0f; private var h = 0f
    private val moor = RectF(); private val cards = Array(3) { RectF() }; private val fast = RectF(); private val auto = RectF(); private val padL = RectF(); private val padR = RectF(); private val card = RectF(); private val go = RectF()
    private var hurryId = -1; private var lId = -1; private var rId = -1; private val path = android.graphics.Path()

    private fun fit(t: String, x: Float, y: Float, wide: Float, size: Float, least: Float, col: Int, face: android.graphics.Typeface = Theme.condensedBold, align: Paint.Align = Paint.Align.LEFT) {
        var z = size; while (z > least && ink.width(t, z, face) > wide) z -= 0.25f
        val k = min(1f, wide / max(1f, ink.width(t, z, face))); if (k < 1f) ink.text.textScaleX = k
        ink.label(t, x, y, z, col, align, face); ink.text.textScaleX = 1f
    }
    private fun button(c: Canvas, r: RectF, t: String, hi: Int, lo: Int, col: Int, pulse: Boolean) {
        val pk = if (pulse) 0.5f + 0.5f * sin((System.nanoTime() / 1e6 % 1e7).toFloat() / 220f) else 0f; val sv = c.save(); c.scale(1f + 0.04f * pk, 1f + 0.04f * pk, r.centerX(), r.centerY())
        ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, hi, lo, Shader.TileMode.CLAMP); c.drawRoundRect(r, r.height() / 2, r.height() / 2, ink.fill); ink.fill.shader = null
        fit(t, r.centerX(), r.centerY() + 4 * s, r.width() - 14 * s, 12f, 7f, col, Theme.black, Paint.Align.CENTER); c.restoreToCount(sv)
    }
    private fun clear() { moor.setEmpty(); for (q in cards) q.setEmpty(); fast.setEmpty(); auto.setEmpty(); padL.setEmpty(); padR.setEmpty(); card.setEmpty(); go.setEmpty() }
    private val dimHi = Color.rgb(70, 84, 104); private val dimLo = Color.rgb(36, 46, 62); private val hot = Color.rgb(255, 196, 120); private val hot2 = Color.rgb(224, 124, 40); private val dark = Color.rgb(44, 20, 2)

    fun draw(c: Canvas, lay: HudSafe.Layout, bannerBottom: Float) {
        val j = CargoRun.job; clear(); if (j == null || !CargoRun.on) { hurryId = -1; free(-2); return }
        s = lay.s; w = lay.w; h = lay.h; val top = max(bannerBottom, lay.margin) + 8 * s; val bot = h - lay.margin
        when (j.phase) {
            CargoJob.Phase.TO_DEPOT, CargoJob.Phase.RUN -> {
                if (j.canMoor) Hud.at("lavoro") { moor.set(w / 2f - 60 * s, bot - 40 * s, w / 2f + 60 * s, bot); button(c, moor, "ORMEGGIA", Color.rgb(255, 222, 100), Color.rgb(240, 168, 18), Color.rgb(30, 22, 4), true) }
                else if (j.hint.isNotEmpty() && j.hint != "Avvicinati al punto") Hud.at("lavoro") { ink.label(j.hint.uppercase(), w / 2f, bot - 16 * s, 12f, Theme.TEXT, Paint.Align.CENTER, spacing = 0.06f) }
            }
            CargoJob.Phase.ORDERS -> j.orders?.let { board(c, it, top, j.loadLevel, lay) }
            CargoJob.Phase.LOAD, CargoJob.Phase.UNLOAD -> Hud.at("lavoro") { work(c, j, bot, lay) }
            else -> {}
        }
        if (CargoRun.resultT > 0f) j.result?.let { result(c, it, lay) }
        if (padL.isEmpty) free(-2)
    }

    // ------------------------------------------------------------------ the board
    private fun board(c: Canvas, l: List<Cargo.Order>, top: Float, lv: Int, lay: HudSafe.Layout) {
        // between the map with its buttons on the left and the lever on the right: nothing of the HUD is under it
        val la = HudSafe.lane(lay); val x0 = la[0] - 34 * s; val x1 = la[1]
        val gap = 8 * s; val cw = min((x1 - x0 - gap * (l.size - 1)) / l.size, 210 * s); val ch = min(178 * s, h - top - 40 * s); val u = ch / 178f; var x = (x0 + x1) / 2f - (cw * l.size + gap * (l.size - 1)) / 2f
        for ((i, o) in l.withIndex()) {
            if (i > 2) break
            val r = cards[i]; r.set(x, top, x + cw, top + ch); x += cw + gap
            // slate in a wooden frame
            ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = Color.rgb(122, 78, 40); c.drawRoundRect(r, 9 * s, 9 * s, ink.fill)
            val b = RectF(r.left + 5 * s, r.top + 5 * s, r.right - 5 * s, r.bottom - 5 * s); ink.fill.color = Color.rgb(32, 40, 38); c.drawRoundRect(b, 5 * s, 5 * s, ink.fill)
            val l0 = b.left + 9 * s; val wide = b.width() - 18 * s
            fit(o.load.title, l0, r.top + 25 * u, wide, 14.5f, 9f, Color.rgb(250, 246, 230), Theme.black)
            fit("riceve: ${o.load.who}", l0, r.top + 39 * u, wide, 10f, 7f, Theme.TEXT_DIM)
            val f = WordFit.fit(o.goods(), wide / s, 34 * u / s, 11.5f, 7.5f) { t, z -> ink.width(t, z, Theme.condensedBold) / s }; var y = r.top + 54 * u; for (q in f.lines) { ink.label(q, l0, y, f.size, Color.rgb(226, 232, 220)); y += f.size * WordFit.LEAD * s }
            fit("a ${o.to.name}", l0, r.top + 98 * u, wide, 11.5f, 7.5f, Theme.TEXT)
            fit("${o.kg.roundToInt()} kg su ${Cargo.capacity(lv).roundToInt()} · ${String.format(java.util.Locale.ITALY, "%.1f", o.run / 1000f)} km · entro ${(o.allowed / 60).toInt()}:${String.format(java.util.Locale.ROOT, "%02d", (o.allowed % 60).toInt())}", l0, r.top + 113 * u, wide, 10f, 6.5f, Theme.TEXT_DIM)
            val warn = ArrayList<String>(); if (o.special) warn.add("ORDINE SPECIALE"); if (o.fragile) warn.add("FRAGILE"); if (o.tall) warn.add("ALTO ${String.format(java.util.Locale.ITALY, "%.1f", o.top)} m"); if (o.items.any { it.crane }) warn.add("CON LA GRU")
            if (warn.isNotEmpty()) fit(warn.joinToString(" · "), l0, r.top + 128 * u, wide, 9.5f, 6.5f, Color.rgb(255, 178, 92), Theme.black)
            val g = RectF(b.left + 7 * s, r.bottom - 42 * u, b.right - 7 * s, r.bottom - 12 * u); button(c, g, "PRENDI · € ${o.pay.roundToInt()}", hot, hot2, dark, false)
        }
    }

    // ------------------------------------------------------------------ the work: the crane's levers, the hurry
    private fun work(c: Canvas, j: CargoJob, bot: Float, lay: HudSafe.Layout) {
        val la = HudSafe.lane(lay); val mid = (la[0] + la[1]) / 2f; val z = min(100 * s, (la[1] - la[0]) * 0.31f); val hw = min(60 * s, (la[1] - la[0]) / 2f - z - 8 * s)
        val k = j.work ?: return; val on = k.craneOn
        fast.set(mid - hw, bot - 36 * s, mid + hw, bot); val hu = CargoRun.hurry
        button(c, fast, if (hu) "VELOCE" else "TIENI PER ACCELERARE", if (hu) hot else dimHi, if (hu) hot2 else dimLo, if (hu) dark else Theme.TEXT, false)
        if (!on) return
        auto.set(mid - hw, bot - 80 * s, mid + hw, bot - 44 * s); val hand = CargoRun.byHand
        button(c, auto, if (hand) "GRU: LA MUOVI TU" else "GRU: AUTOMATICA", if (hand) hot else dimHi, if (hand) hot2 else dimLo, if (hand) dark else Theme.TEXT, false)
        if (!hand) return
        padL.set(la[0], bot - z, la[0] + z, bot); padR.set(la[1] - z, bot - z, la[1], bot)
        pad(c, padL, -CargoRun.slew, CargoRun.reach, "GIRA", "BRACCIO", true, k.stage == 1 || k.stage == 5); pad(c, padR, 0f, CargoRun.rope, "", "GANCIO", false, k.stage == 2 || k.stage == 4 || k.stage == 6)
        // how far the hook is from where it has to go
        if (k.stage == 1 || k.stage == 5) ink.label(String.format(java.util.Locale.ITALY, "%.1f m", k.aimOff), mid, bot - 88 * s, 15f, if (k.aimOff < 0.8f) Color.rgb(120, 235, 160) else Theme.YELLOW, Paint.Align.CENTER, Theme.black)
        else if (k.stage == 2 || k.stage == 6) ink.label("GIÙ", mid, bot - 88 * s, 15f, Theme.YELLOW, Paint.Align.CENTER, Theme.black) else if (k.stage == 4) ink.label("SU", mid, bot - 88 * s, 15f, Theme.YELLOW, Paint.Align.CENTER, Theme.black)
    }
    private fun pad(c: Canvas, r: RectF, x: Float, y: Float, across: String, up: String, both: Boolean, want: Boolean) {
        ink.glassCircle(r.centerX(), r.centerY(), r.width() / 2, Theme.GLASS)
        ink.stroke.color = if (want) Color.argb(230, 255, 190, 90) else Color.argb(90, 255, 255, 255); ink.stroke.strokeWidth = (if (want) 2.4f else 1.2f) * s; c.drawCircle(r.centerX(), r.centerY(), r.width() / 2 - 2 * s, ink.stroke)
        val m = r.width() / 2; fun tri(a: Float) { val cx = r.centerX() + cos(a) * m * 0.78f; val cy = r.centerY() + sin(a) * m * 0.78f; path.reset(); path.moveTo(cx + cos(a) * 6 * s, cy + sin(a) * 6 * s); path.lineTo(cx + cos(a + 2.2f) * 6 * s, cy + sin(a + 2.2f) * 6 * s); path.lineTo(cx + cos(a - 2.2f) * 6 * s, cy + sin(a - 2.2f) * 6 * s); path.close(); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(170, 255, 255, 255); c.drawPath(path, ink.fill) }
        tri(-PI.toFloat() / 2); tri(PI.toFloat() / 2); if (both) { tri(0f); tri(PI.toFloat()) }
        // the lever: a black stick with a red knob, leaning the way it is pushed
        val kx = r.centerX() + x * m * 0.45f; val ky = r.centerY() - y * m * 0.45f; ink.stroke.color = Color.rgb(20, 22, 26); ink.stroke.strokeWidth = 6 * s; c.drawLine(r.centerX(), r.centerY(), kx, ky, ink.stroke)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.rgb(208, 40, 34); c.drawCircle(kx, ky, 13 * s, ink.fill); ink.fill.color = Color.argb(120, 255, 255, 255); c.drawCircle(kx - 4 * s, ky - 4 * s, 3.5f * s, ink.fill)
        ink.label(up, r.centerX(), r.top - 4 * s, 8.5f, Theme.TEXT, Paint.Align.CENTER, Theme.black); if (across.isNotEmpty()) ink.label(across, r.left - 4 * s, r.centerY() + 3 * s, 8.5f, Theme.TEXT, Paint.Align.RIGHT, Theme.black)
    }

    // ------------------------------------------------------------------ the marks
    private fun result(c: Canvas, q: CargoJob.Result, lay: HudSafe.Layout) {
        // slides into the left corner, off the way ahead (as the ambulance's)
        val b = HudSafe.corner(lay, Settings.damage); val k = 1f - (1f - ((9f - CargoRun.resultT) / 0.4f).coerceIn(0f, 1f)).pow(3); val dx = (1f - k) * 90 * s
        card.set(b[0] + dx, b[1], b[2] + dx, min(b[3], b[1] + 104 * s)); val sv = c.saveLayerAlpha(card.left - 6 * s, card.top - 6 * s, card.right + 6 * s, card.bottom + 8 * s, (255 * k).toInt())
        val u = card.height() / 104f; val x = card.left + 10 * s; val rr = card.right - 10 * s
        ink.panel(card, 12 * s, rim = Color.argb(150, 255, 162, 74)); fit(q.order.load.title, x, card.top + 16 * u, rr - x, 11.5f, 8f, Theme.TEXT, Theme.black); fit("a ${q.order.to.name}", x, card.top + 27 * u, rr - x, 9f, 6.5f, Theme.TEXT_DIM)
        val n = ((8.7f - CargoRun.resultT) / 0.18f).toInt(); for (i in 0 until 5) star(c, x + 7 * s + i * 17 * s, card.top + 41 * u, 7.5f * s * min(1f, u + 0.1f), i < q.stars && i < n)
        fit("€ " + String.format(java.util.Locale.ITALY, "%.2f", q.eur), rr, card.top + 46 * u, 90 * s, 14.5f, 9f, Theme.YELLOW, Theme.black, Paint.Align.RIGHT)
        fun clock(v: Float) = "${(v / 60).toInt()}:${String.format(java.util.Locale.ROOT, "%02d", (v % 60).toInt())}"
        val rows = arrayOf(Triple("Merce intatta", "${(q.whole * 100).roundToInt()}%" + (if (q.broken > 0) " · " + com.blazebaal.venice.core.Italian.count(q.broken, "rotto", "rotti") else ""), q.whole > 0.9f), Triple("Tempo", "${clock(q.clock)} su ${clock(q.order.allowed)}", q.onTime))
        for ((i, t) in rows.withIndex()) { val y = card.top + (64 + 13 * i) * u; ink.label(t.first, x, y, 9f, Theme.TEXT_DIM); fit(t.second, rr, y, (rr - x) * 0.62f, 9.5f, 7f, if (t.third) Color.rgb(120, 235, 160) else Color.rgb(255, 170, 110), Theme.black, Paint.Align.RIGHT) }
        fit("tocca per chiudere", card.centerX(), card.top + 95 * u, rr - x, 7.5f, 5.5f, Theme.TEXT_DIM, align = Paint.Align.CENTER); c.restoreToCount(sv)
    }
    private fun star(c: Canvas, cx: Float, cy: Float, r: Float, on: Boolean) {
        path.reset(); for (i in 0 until 10) { val a = -PI.toFloat() / 2 + i * PI.toFloat() / 5; val q = if (i % 2 == 0) r else r * 0.44f; if (i == 0) path.moveTo(cx + cos(a) * q, cy + sin(a) * q) else path.lineTo(cx + cos(a) * q, cy + sin(a) * q) }; path.close()
        ink.fill.style = Paint.Style.FILL; ink.fill.color = if (on) Theme.YELLOW else Color.argb(60, 255, 255, 255); c.drawPath(path, ink.fill)
    }

    // ------------------------------------------------------------------ touches
    private fun pull(r: RectF, v: Float, c: Float): Float { val k = ((v - c) / (r.width() * 0.36f)).coerceIn(-1f, 1f); return if (abs(k) < 0.14f) 0f else k }
    fun down(id: Int, x: Float, y: Float): Boolean {
        val j = CargoRun.job; if (j == null || !CargoRun.on) return false
        if (!moor.isEmpty && Hud.hit("lavoro", moor, x, y)) { CargoRun.moorTap = true; return true }
        for (i in cards.indices) if (!cards[i].isEmpty && cards[i].contains(x, y)) { CargoRun.pick = i; return true }
        if (!auto.isEmpty && Hud.hit("lavoro", auto, x, y)) { CargoRun.byHand = !CargoRun.byHand; return true }
        if (!fast.isEmpty && Hud.hit("lavoro", fast, x, y)) { hurryId = id; CargoRun.hurry = true; return true }
        if (!padL.isEmpty && Hud.hit("lavoro", padL, x, y)) { lId = id; move(id, x, y); return true }
        if (!padR.isEmpty && Hud.hit("lavoro", padR, x, y)) { rId = id; move(id, x, y); return true }
        if (!card.isEmpty && card.contains(x, y)) { CargoRun.closeTap = true; return true }
        return false
    }
    /** a finger holding a lever moves; true: it is one of ours */
    fun move(id: Int, x0: Float, y0: Float): Boolean {
        val x = Hud.x("lavoro", x0); val y = Hud.y("lavoro", y0)
        if (id == lId && !padL.isEmpty) { CargoRun.slew = -pull(padL, x, padL.centerX()); CargoRun.reach = -pull(padL, y, padL.centerY()); return true }
        if (id == rId && !padR.isEmpty) { CargoRun.rope = -pull(padR, y, padR.centerY()); return true }
        return id == lId || id == rId
    }
    private fun free(id: Int) { if (id == lId || id == -2) { lId = -1; CargoRun.slew = 0f; CargoRun.reach = 0f }; if (id == rId || id == -2) { rId = -1; CargoRun.rope = 0f } }
    fun up(id: Int) { free(id); if (id == hurryId || id == -2) { hurryId = -1; CargoRun.hurry = false } }
}
