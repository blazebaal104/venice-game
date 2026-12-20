// The showroom page of the boat dealer at Sant'Elena: the 3D hall behind it (render/DealerScene), the boat you look at
// on the left of the screen, its card on the right, the line-up along the bottom, the way out bottom left.
// Fingers on the boat: drag turns round it, pinch zooms, a double tap puts the view back. Buying asks first, checks
// the wallet (Jobs) and makes the boat yours and the one you drive (core/BoatGarage, saved at once).
package com.blazebaal.venice.ui

import android.graphics.*
import android.view.MotionEvent
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.BoatGarage
import com.blazebaal.venice.core.BoatModels
import com.blazebaal.venice.core.Dealer
import com.blazebaal.venice.jobs.Jobs
import kotlin.math.*

class DealerPage(private val ink: Ink, private val gui: Gui) {
    private val dp = ink.baseDp
    private val stage = RectF()
    private var confirm: BoatModels.Model? = null
    private var toast = ""; private var toastT = 0L
    private var listScroll = 0f
    private var t0 = System.nanoTime()

    /** the wallet the garage spends from */
    val wallet = object : BoatGarage.Wallet {
        override fun cents() = Jobs.cents
        override fun spend(cents: Long) = Jobs.spend(cents)
    }

    /** 0 = your boat at the dock, then the boats for sale (cheapest first) */
    fun modelAt(i: Int): BoatModels.Model = if (i <= 0) BoatGarage.activeModel() else BoatModels.FOR_SALE[(i - 1).coerceIn(0, BoatModels.FOR_SALE.size - 1)]
    private val count get() = BoatModels.FOR_SALE.size + 1

    fun opened() { t0 = System.nanoTime(); confirm = null; Controls.dealerSel = 1.coerceAtMost(count - 1); resetView() }
    private fun resetView() { Controls.dealerYaw = 0f; Controls.dealerPitch = 0.28f; Controls.dealerZoom = 1f; Controls.dealerSpin = 0f }

    // ---------------------------------------------------------------- touch: orbit, pinch, double tap
    private var drag = false; private var lastX = 0f; private var lastY = 0f; private var lastT = 0L
    private var pinch0 = 0f; private var zoom0 = 1f; private var lastTap = 0L
    fun touch(e: MotionEvent): Boolean {
        if (confirm != null) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (stage.contains(e.x, e.y)) {
                drag = true; lastX = e.x; lastY = e.y; lastT = e.eventTime; Controls.dealerDragging = true
                if (e.eventTime - lastTap < 280) { resetView(); lastTap = 0L } else lastTap = e.eventTime
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (drag && e.pointerCount == 2) {
                pinch0 = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); zoom0 = Controls.dealerZoom; lastTap = 0L; return true
            }
            MotionEvent.ACTION_MOVE -> if (drag) {
                if (e.pointerCount >= 2 && pinch0 > 0f) {
                    val d = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
                    Controls.dealerZoom = (zoom0 * pinch0 / max(1f, d)).coerceIn(0.45f, 1.9f)
                } else {
                    val dt = max(8L, e.eventTime - lastT) / 1000f
                    val w = ((e.x - lastX) / dp * 0.009f / dt).coerceIn(-6f, 6f)
                    Controls.dealerSpin = Controls.dealerSpin * 0.5f + w * 0.5f
                    Controls.dealerYaw -= (e.x - lastX) / dp * 0.009f
                    Controls.dealerPitch = (Controls.dealerPitch + (e.y - lastY) / dp * 0.005f).coerceIn(0.02f, 1.15f)
                    if (hypot(e.x - lastX, e.y - lastY) > 6 * dp) lastTap = 0L
                }
                lastX = e.x; lastY = e.y; lastT = e.eventTime; return true
            }
            MotionEvent.ACTION_POINTER_UP -> if (drag) { pinch0 = 0f; val i = if (e.actionIndex == 0) 1 else 0; lastX = e.getX(i); lastY = e.getY(i); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (drag) { drag = false; pinch0 = 0f; Controls.dealerDragging = false; return true }
        }
        return drag
    }

    /** Back: the confirmation first, then out of the dealer (the boat drives out) */
    fun back(): Boolean {
        if (confirm != null) { confirm = null; return true }
        Dealer.exit(); return true
    }

    // ---------------------------------------------------------------- drawing
    private fun ease(x: Float) = x.coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) * (1f - it) }

    fun draw(c: Canvas, W: Float, H: Float) {
        val m = 18 * dp
        val showroom = Dealer.showroomOpen()
        val a = if (showroom) ease((System.nanoTime() - t0) / 1e9f / 0.45f) else 0f
        // cinematic bars while the boat glides in or out; the page slides in once it is docked
        val bars = (1f - a) * 0.085f * H
        if (bars > 0.5f) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.BLACK; c.drawRect(0f, 0f, W, bars, ink.fill); c.drawRect(0f, H - bars, W, H, ink.fill) }
        if (!showroom) {
            if (Dealer.phase == Dealer.Phase.ARRIVING) {
                val k = (Dealer.t / 1.2f).coerceIn(0f, 1f) * (1f - ((Dealer.t - 2.6f) / 0.8f).coerceIn(0f, 1f))
                val al = (k * 255).toInt()
                ink.label("MARINA DI SANT'ELENA", W / 2, H * 0.80f, 30f, Color.argb(al, 255, 255, 255), Paint.Align.CENTER, Theme.black, 0.12f)
                ink.label("CONCESSIONARIO NAUTICO  ·  BOAT DEALER", W / 2, H * 0.80f + 24 * dp, 11f, Color.argb(al, 255, 210, 120), Paint.Align.CENTER, Theme.condensedBold, 0.3f)
            }
            Controls.dealerShift = 0f
            return
        }
        val slide = (1f - a) * 60 * dp
        // ---- the card on the right
        val panelW = min(340 * dp, W * 0.34f)
        val listH = min(74 * dp, H * 0.2f)
        val panel = RectF(W - m - panelW + slide, m + 50 * dp, W - m + slide, H - m - listH - 10 * dp)
        stage.set(0f, m + 46 * dp, panel.left - 8 * dp, H - m - listH - 10 * dp)
        // the boat sits in the middle of what the card leaves free (NDC shift for the renderer)
        Controls.dealerShift = -(panelW + m) / W
        val sel = Controls.dealerSel.coerceIn(0, count - 1)
        val mdl = modelAt(sel)

        // ---- the title and the wallet
        ink.text.setShadowLayer(6 * dp, 0f, 2 * dp, Color.argb(140, 0, 0, 0))
        if (gui.iconButton(m + 22 * dp, m + 22 * dp, 20 * dp, "back")) { Audio.ui(); back() }
        ink.label("MARINA DI SANT'ELENA", m + 52 * dp, m + 22 * dp, 20f, Theme.TEXT, face = Theme.black, spacing = 0.06f)
        ink.label("CONCESSIONARIO NAUTICO · BOAT DEALER", m + 53 * dp, m + 38 * dp, 9f, Theme.YELLOW, face = Theme.condensedBold, spacing = 0.22f)
        ink.text.clearShadowLayer()
        ink.coinPill(W - m, m + 6 * dp, 34 * dp, Jobs.money())

        ink.panel(panel, 20 * dp, Theme.EDGE, Color.argb(232, 16, 40, 70), Color.argb(236, 8, 22, 42))
        val px = panel.left + 18 * dp; val pw = panel.width() - 36 * dp
        var y = panel.top + 30 * dp
        val owned = BoatGarage.owns(mdl.id)
        val driving = BoatGarage.active == mdl.id
        val kicker = when { sel == 0 -> "LA TUA BARCA"; driving -> "LA STAI GUIDANDO"; owned -> "TUA"; else -> BoatModels.classOf(mdl).uppercase() }
        ink.label(kicker, px, y, 9.5f, if (owned || sel == 0) Theme.TEAL else Theme.YELLOW, face = Theme.condensedBold, spacing = 0.2f)
        y += 26 * dp
        var ns = 22f; while (ns > 13f && ink.width(mdl.name, ns, Theme.black) > pw) ns -= 0.5f
        ink.label(mdl.name, px, y, ns, Theme.TEXT, face = Theme.black)
        y += 18 * dp
        ink.label(BoatModels.classOf(mdl) + "  ·  " + mdl.blurb.substringBefore(':').substringBefore('.').take(40), px, y, 10f, Theme.TEXT_DIM, face = Theme.condensed)
        y += 20 * dp
        // the bars
        val top = BoatModels.gameTopKmh(mdl)
        val t50 = BoatModels.secondsTo(mdl, mdl.maxHp, 50f)
        val accScore = if (t50 < 0f) 8f else (100f - (t50 - 1f) * 9f).coerceIn(10f, 100f)
        val bars4 = listOf(Triple("VELOCITÀ MAX", "%.0f km/h".format(top), ((top - 60f) / 160f).coerceIn(0.05f, 1f)),
            Triple("ACCELERAZIONE", if (t50 < 0f) "0–50: —" else "0–50 in %.1f s".format(t50), accScore / 100f),
            Triple("MANOVRABILITÀ", "${mdl.handling}/100", mdl.handling / 100f),
            Triple("SCAFO (HP)", "${mdl.durability * 10} HP", mdl.durability / 100f))
        for ((lab, v, f) in bars4) {
            ink.label(lab, px, y, 9f, Theme.TEXT_DIM, face = Theme.condensedBold, spacing = 0.12f)
            ink.label(v, px + pw, y, 10.5f, Theme.TEXT, Paint.Align.RIGHT, Theme.condensedBold)
            y += 6 * dp
            val r = RectF(px, y, px + pw, y + 5 * dp)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(r, 3 * dp, 3 * dp, ink.fill)
            r.right = px + pw * f * ease(a * 1.2f)
            ink.fill.shader = LinearGradient(r.left, 0f, px + pw, 0f, Theme.ACCENT_DK, Theme.ACCENT, Shader.TileMode.CLAMP)
            c.drawRoundRect(r, 3 * dp, 3 * dp, ink.fill); ink.fill.shader = null
            y += 20 * dp
        }
        // the facts, two columns
        val kg = BoatModels.loadedKg(mdl, mdl.maxHp)
        val rows = listOf("Peso" to "%.0f kg".format(mdl.hullKg), "Dimensioni" to "%.1f × %.1f m".format(mdl.lengthM, mdl.beamM),
            "Posti" to "${BoatModels.seatsOf(mdl)}", "Pescaggio" to "${mdl.draftCm} cm",
            "Motore" to BoatModels.engineOf(mdl), "In acqua" to "%.0f kg".format(kg))
        val colW = pw / 2
        for ((i, rw) in rows.withIndex()) {
            val cx = px + (i % 2) * colW; val cy = y + (i / 2) * 30 * dp
            ink.label(rw.first.uppercase(), cx, cy, 8.5f, Theme.TEXT_FAINT, face = Theme.condensedBold, spacing = 0.14f)
            var fs = 12f; while (fs > 9f && ink.width(rw.second, fs) > colW - 6 * dp) fs -= 0.5f
            ink.label(rw.second, cx, cy + 14 * dp, fs, Theme.TEXT)
        }
        y += 3 * 30 * dp
        // the price and the button, at the bottom of the card
        val bh = 50 * dp
        val btn = RectF(px, panel.bottom - 18 * dp - bh, px + pw, panel.bottom - 18 * dp)
        if (btn.top > y) {
            ink.label(if (mdl.price == 0) "—" else "€ %,d".format(mdl.price).replace(',', '.'), px, btn.top - 12 * dp, 24f, Theme.YELLOW, face = Theme.black)
            if (mdl.licenceFree) ink.label("SENZA PATENTE", px + pw, btn.top - 14 * dp, 9f, Theme.TEAL, Paint.Align.RIGHT, Theme.condensedBold, 0.14f)
        }
        val canPay = Jobs.cents >= mdl.price * 100L
        when {
            driving || sel == 0 -> gui.button(btn, "LA STAI GUIDANDO", 0, "star")
            owned -> if (gui.button(btn, "GUIDA QUESTA", 1, "boat")) { BoatGarage.select(mdl.id); Audio.ui(); say("Ora guidi la ${mdl.name}") }
            !canPay -> if (gui.button(btn, "SOLDI INSUFFICIENTI", 2, "shield", "Ti mancano " + Jobs.money(mdl.price * 100L - Jobs.cents))) { Audio.ui(); say("Fai corse in taxi per guadagnare") }
            else -> if (gui.button(btn, "COMPRA", 1, "jobs", "€ %,d".format(mdl.price).replace(',', '.'))) { Audio.ui(); confirm = mdl }
        }

        // ---- the line-up along the bottom: your boat, then the boats for sale
        val strip = RectF(m, H - m - listH, W - m, H - m)
        val exitW = 104 * dp
        if (gui.button(RectF(strip.left, strip.top, strip.left + exitW, strip.bottom), "ESCI", 0, "back", "EXIT")) { Audio.ui(); back() }
        val lr = RectF(strip.left + exitW + 10 * dp, strip.top, strip.right, strip.bottom)
        val cw = 132 * dp; val gap = 8 * dp
        val full = count * (cw + gap) - gap
        listScroll = (listScroll + gui.consumeScrollIn(lr)).coerceIn(min(0f, lr.width() - full), 0f)
        val sv = c.save(); c.clipRect(lr)
        for (i in 0 until count) {
            val x = lr.left + listScroll + i * (cw + gap)
            if (x > lr.right || x + cw < lr.left) continue
            val r = RectF(x, lr.top, x + cw, lr.bottom)
            val mm = modelAt(i); val on = i == sel
            ink.panel(r, 14 * dp, if (on) Theme.ACCENT else Theme.EDGE, if (on) Theme.GLASS_HI else Color.argb(215, 16, 40, 70), Color.argb(225, 8, 22, 42))
            var fs = 12.5f; while (fs > 9f && ink.width(mm.name, fs) > cw - 20 * dp) fs -= 0.5f
            ink.label(if (i == 0) "LA TUA BARCA" else BoatModels.classOf(mm).uppercase(), x + 10 * dp, r.top + 18 * dp, 7.5f, if (i == 0) Theme.TEAL else Theme.TEXT_FAINT, face = Theme.condensedBold, spacing = 0.14f)
            ink.label(mm.name, x + 10 * dp, r.top + 36 * dp, fs, Theme.TEXT)
            val tag = when { i == 0 -> "%.0f km/h".format(BoatModels.gameTopKmh(mm)); BoatGarage.owns(mm.id) -> "✓ TUA"; else -> "€ %,d".format(mm.price).replace(',', '.') }
            ink.label(tag, x + 10 * dp, r.bottom - 12 * dp, 11f, if (i > 0 && BoatGarage.owns(mm.id)) Theme.TEAL else Theme.YELLOW, face = Theme.condensedBold)
            if (gui.tapped(r) && !on) { Controls.dealerSel = i; Controls.dealerSpin = 0f; Audio.ui() }
        }
        c.restoreToCount(sv)
        // arrows to page the selection
        if (sel > 0 && gui.iconButton(stage.left + 30 * dp, stage.centerY(), 18 * dp, "back")) { Controls.dealerSel = sel - 1; Audio.ui(); follow(lr, cw, gap) }
        if (sel < count - 1 && gui.iconButton(stage.right - 30 * dp, stage.centerY(), 18 * dp, "next")) { Controls.dealerSel = sel + 1; Audio.ui(); follow(lr, cw, gap) }
        // a hint the first seconds
        val ht = (System.nanoTime() - t0) / 1e9f
        if (ht < 6f) {
            val al = ((1f - ((ht - 4.5f) / 1.5f).coerceIn(0f, 1f)) * 200).toInt()
            ink.label("Trascina per girare  ·  pizzica per lo zoom  ·  doppio tocco per tornare", stage.centerX(), stage.bottom - 10 * dp, 10f, Color.argb(al, 255, 255, 255), Paint.Align.CENTER, Theme.condensed)
        }
        // ---- the toast and the confirmation
        if (toast.isNotEmpty() && System.nanoTime() - toastT < 2_500_000_000L) {
            val tw = ink.width(toast, 13f) + 36 * dp
            val r = RectF(stage.centerX() - tw / 2, stage.top + 8 * dp, stage.centerX() + tw / 2, stage.top + 44 * dp)
            ink.glass(r, 18 * dp); ink.label(toast, r.centerX(), r.centerY() + 5 * dp, 13f, Theme.TEXT, Paint.Align.CENTER)
        }
        confirm?.let { cm ->
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(150, 4, 8, 14); c.drawRect(0f, 0f, W, H, ink.fill)
            val dw = min(420 * dp, W * 0.6f); val dh = 190 * dp
            val r = RectF(W / 2 - dw / 2, H / 2 - dh / 2, W / 2 + dw / 2, H / 2 + dh / 2)
            ink.panel(r, 22 * dp, Theme.ACCENT, Color.argb(245, 16, 40, 70), Color.argb(250, 8, 22, 42))
            ink.label("CONFERMA L'ACQUISTO", r.left + 24 * dp, r.top + 34 * dp, 10f, Theme.YELLOW, face = Theme.condensedBold, spacing = 0.2f)
            ink.label(cm.name, r.left + 24 * dp, r.top + 62 * dp, 20f, Theme.TEXT, face = Theme.black)
            val after = Jobs.cents - cm.price * 100L
            ink.label("€ %,d   ·   dopo l'acquisto: %s".format(cm.price, Jobs.money(after)).replace(',', '.'), r.left + 24 * dp, r.top + 88 * dp, 12f, Theme.TEXT_DIM, face = Theme.condensed)
            val b1 = RectF(r.left + 24 * dp, r.bottom - 70 * dp, r.centerX() - 6 * dp, r.bottom - 22 * dp)
            val b2 = RectF(r.centerX() + 6 * dp, r.bottom - 70 * dp, r.right - 24 * dp, r.bottom - 22 * dp)
            if (gui.button(b1, "ANNULLA", 0)) { confirm = null; Audio.ui() }
            if (gui.button(b2, "COMPRA", 1, "jobs")) {
                confirm = null
                when (BoatGarage.buy(cm.id, wallet)) {
                    BoatGarage.Buy.OK -> { say("${cm.name}: è tua! La guidi all'uscita"); Audio.event(Audio.EV_HORN, 1f) }
                    BoatGarage.Buy.NO_MONEY -> say("Soldi insufficienti")
                    BoatGarage.Buy.OWNED -> say("È già tua")
                    BoatGarage.Buy.UNKNOWN -> {}
                }
            }
        }
    }
    private fun follow(lr: RectF, cw: Float, gap: Float) {
        val x = Controls.dealerSel * (cw + gap)
        if (x + listScroll < 0f) listScroll = -x
        if (x + cw + listScroll > lr.width()) listScroll = lr.width() - x - cw
    }
    private fun say(s: String) { toast = s; toastT = System.nanoTime() }
}
