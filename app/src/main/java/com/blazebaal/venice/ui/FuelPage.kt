// The fuel station's page (core/Fuel): lighter than the dealer's and the workshop's - the city keeps running and the
// boat lies at the pump on the left, live, under the station's own camera; the card on the right has the tank, the
// pump (the boat's fuel, the price a litre, +10 L / +25 L / PIENO or a level of your choice, the total, the wallet) and
// the shop (prefilled jerry cans, engine oil). Filling runs the pump: the gauge climbs, the counter turns, the pump hums.
// The wrong fuel can't be chosen: the other nozzle is shown, greyed, with why (a diesel nozzle doesn't fit a petrol tank).
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.Jobs
import kotlin.math.*

class FuelPage(private val ink: Ink, private val gui: Gui) {
    private val dp = ink.baseDp
    private var t0 = System.nanoTime()
    private var tab = 0
    /** the litres chosen to fill (-1: not chosen yet = the full tank) */
    private var chosenL = -1f
    private var prevShown = -1f; private var frameNs = 0L; private var frameDt = 0f; private var lastBuy = 0L
    /** the buttons' little press: which one, when */
    private var popId = -1; private var popT = 0L
    private var toast = ""; private var toastT = 0L
    // the fill under way: from, to (litres), started at
    private var fillFrom = 0f; private var fillTo = 0f; private var fillT0 = 0L; private var fillPaid = 0L
    private var pumpTick = 0L

    val wallet = object : BoatGarage.Wallet {
        override fun cents() = Jobs.cents
        override fun spend(cents: Long) = Jobs.spend(cents)
    }
    fun opened() { t0 = System.nanoTime(); tab = 0; chosenL = -1f; fillT0 = 0L; prevShown = -1f; lastBuy = 0L }
    fun back() { if (!filling()) Controls.fuelLeave = true }
    private fun filling() = fillT0 != 0L
    private fun say(s: String) { toast = s; toastT = System.currentTimeMillis() }
    private fun eur(c: Long) = "€ %d,%02d".format(c / 100, c % 100)

    fun draw(c: Canvas, W: Float, H: Float) {
        val st = Fuel.Stop.station ?: return
        val id = GameState.fuelBoatId
        val now = System.nanoTime()
        frameDt = if (frameNs == 0L) 0f else ((now - frameNs) / 1e9f).coerceIn(0f, 0.1f); frameNs = now
        val a = ((now - t0) / 3.5e8f).coerceIn(0f, 1f)
        val e = 1f - (1f - a) * (1f - a)
        val m = 14 * dp
        // a soft shade on the right only: the boat stays in clear view on the left
        ink.fill.style = Paint.Style.FILL
        ink.fill.shader = LinearGradient(W * 0.4f, 0f, W, 0f, Color.argb(0, 6, 17, 34), Color.argb((190 * e).toInt(), 6, 17, 34), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W, H, ink.fill); ink.fill.shader = null

        // the station's name, top left over the view
        ink.label(st.name.uppercase(), m + 4 * dp, m + 22 * dp, 20f, Theme.TEXT, face = Theme.black)
        ink.label("${st.where} · ${st.kindName}${if (st.real) "" else " (immaginario)"}", m + 4 * dp, m + 40 * dp, 11.5f, Theme.TEXT_DIM, face = Theme.condensed)
        ink.coinPill(W - m, m + 6 * dp, 34 * dp, gui.rollingMoney(Jobs.cents))

        // the card
        val cw = min(W * 0.46f, 430 * dp)
        val card = RectF(W - m - cw + (1f - e) * 40 * dp, m + 50 * dp, W - m + (1f - e) * 40 * dp, H - m)
        ink.panel(card, 20 * dp)
        val px = card.left + 16 * dp; val pw = card.width() - 32 * dp
        var y = card.top + 14 * dp
        tab = gui.segmented(RectF(px, y, px + pw, y + 32 * dp), listOf("POMPA", "NEGOZIO"), tab); y += 44 * dp

        // the tank, always on top
        val cap = Fuel.capacity(id); val lit = shownLitres(id)
        ink.icon("pump", px + 10 * dp, y + 10 * dp, Theme.YELLOW)
        ink.label("SERBATOIO", px + 28 * dp, y + 14 * dp, 11f, Theme.TEXT_DIM, spacing = 0.15f)
        ink.label("%.0f / %.0f L".format(lit, cap), px + pw, y + 14 * dp, 14f, Theme.TEXT, Paint.Align.RIGHT, Theme.black)
        y += 24 * dp
        val bar = RectF(px, y, px + pw, y + 16 * dp)
        ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(bar, 8 * dp, 8 * dp, ink.fill)
        val f = (lit / cap).coerceIn(0f, 1f)
        // the blue preview of what you're about to fill: it grows and shrinks smoothly to the amount chosen
        val prevWant = if (tab == 0 && !filling()) ((Fuel.litres(id) + chosenL) / cap).coerceIn(f, 1f) else f
        val kk = 1f - exp(-frameDt * 9f)
        prevShown = if (prevShown < 0f) prevWant else prevShown + (prevWant - prevShown) * kk
        if (prevShown > f + 0.002f) {
            ink.fill.color = Color.argb(150, 70, 190, 245)
            c.drawRoundRect(RectF(bar.left, bar.top, bar.left + bar.width() * prevShown, bar.bottom), 8 * dp, 8 * dp, ink.fill)
        }
        ink.fill.color = levelColor(f); c.drawRoundRect(RectF(bar.left, bar.top, bar.left + max(bar.height(), bar.width() * f), bar.bottom), 8 * dp, 8 * dp, ink.fill)
        // the pump's flow: a bright edge running at the level while it fills
        if (filling()) { ink.fill.color = Color.argb(200, 255, 255, 255); val x = bar.left + bar.width() * f; c.drawRoundRect(RectF(x - 3 * dp, bar.top + 2 * dp, x + 1 * dp, bar.bottom - 2 * dp), 2 * dp, 2 * dp, ink.fill) }
        for (k in 1..3) { val x = bar.left + bar.width() * k / 4f; ink.stroke.color = Color.argb(90, 0, 0, 0); ink.stroke.strokeWidth = 1f * dp; c.drawLine(x, bar.top + 3 * dp, x, bar.bottom - 3 * dp, ink.stroke) }
        y += 28 * dp

        if (tab == 0) pumpTab(c, st, id, px, pw, y, card.bottom) else shopTab(c, st, id, px, pw, y, card.bottom)

        // the way out, bottom left over the view
        val out = RectF(m, H - m - 46 * dp, m + 170 * dp, H - m)
        if (!filling() && gui.button(out, "RIPARTI", 0, "back")) { Audio.ui(true); Controls.fuelLeave = true }
        if (toast.isNotEmpty() && System.currentTimeMillis() - toastT < 2600) {
            val tw = ink.width(toast, 13f) + 36 * dp; val tr = RectF(m, out.top - 52 * dp, m + tw, out.top - 14 * dp)
            ink.glass(tr, 19 * dp); ink.label(toast, tr.left + 18 * dp, tr.centerY() + 5 * dp, 13f, Theme.TEXT)
        }
        updateFill(id)
    }

    private fun levelColor(f: Float) = when {
        f < Fuel.warnHard -> Theme.RED
        f < Fuel.warnSoft -> Theme.YELLOW
        else -> Theme.C_GREEN
    }
    /** what the gauge shows: the real level, or the pump's counter while it runs */
    private fun shownLitres(id: String): Float {
        if (!filling()) return Fuel.litres(id)
        return fillFrom + (fillTo - fillFrom) * fillEase()
    }
    private fun fillK(): Float = ((System.nanoTime() - fillT0) / 1e9f / fillSecs()).coerceIn(0f, 1f)
    private fun fillSecs() = (1.4f + (fillTo - fillFrom) / 30f).coerceAtMost(4.5f)
    /** the counter turns smoothly: slow start, steady, slow finish */
    private fun fillEase(): Float { val k = fillK(); return k * k * (3f - 2f * k) }
    private fun updateFill(id: String) {
        if (!filling()) return
        val now = System.currentTimeMillis()
        if (now - pumpTick > 950) { pumpTick = now; Audio.event(Audio.EV_PUMP, 1f) }
        if (fillK() >= 1f) { fillT0 = 0L; Audio.event(Audio.EV_PUMP, 1f, kind = 2f); Audio.ui(); say("Fatto: %.0f litri, %s".format(fillTo - fillFrom, eur(fillPaid))) }
    }

    private fun pumpTab(c: Canvas, st: Fuel.Station, id: String, px: Float, pw: Float, y0: Float, bottom: Float) {
        var y = y0
        val kind = Fuel.kindOf(id); val day = Fuel.today()
        // the two nozzles: the boat's one lit, the other greyed (it doesn't fit)
        val hw = (pw - 10 * dp) / 2
        for ((i, k) in listOf(Fuel.Kind.PETROL, Fuel.Kind.DIESEL).withIndex()) {
            val r = RectF(px + i * (hw + 10 * dp), y, px + i * (hw + 10 * dp) + hw, y + 50 * dp)
            val mine = k == kind && k in st.fuels
            ink.panel(r, 12 * dp, if (mine) Theme.ACCENT else Theme.EDGE, if (mine) Theme.GLASS_HI else Theme.CARD, Theme.CARD_LO)
            val col = if (mine) (if (k == Fuel.Kind.PETROL) Theme.C_GREEN else Theme.C_GOLD) else Theme.TEXT_FAINT
            ink.fill.color = col; c.drawCircle(r.left + 16 * dp, r.top + 17 * dp, 5 * dp, ink.fill)
            ink.label(k.label.uppercase(), r.left + 28 * dp, r.top + 21 * dp, 13f, if (mine) Theme.TEXT else Theme.TEXT_FAINT)
            ink.label("€ %.3f / L".format(Fuel.price(st, k, day)).replace('.', ','), r.left + 12 * dp, r.top + 40 * dp, 12f, if (mine) Theme.YELLOW else Theme.TEXT_FAINT, face = Theme.condensed)
            if (!mine && gui.tapped(r)) { Audio.ui(true); say(if (kind == Fuel.Kind.PETROL) "Questa barca va a benzina: la pistola del gasolio non entra" else "Questa barca va a gasolio: la pistola della benzina non entra") }
        }
        y += 62 * dp
        val cap = Fuel.capacity(id); val have = Fuel.litres(id)
        val room = (cap - have).coerceAtLeast(0f)
        val price = Fuel.price(st, kind, day)
        val maxPay = (Jobs.cents / 100f / price)
        if (chosenL < 0f) chosenL = room
        chosenL = chosenL.coerceIn(0f, room)
        // the amounts: +10 L, +25 L (each tap adds, up to the full tank), PIENO; tapped again PIENO clears
        val qw = (pw - 20 * dp) / 3
        val quick = listOf("+10 L" to 10f, "+25 L" to 25f, "PIENO" to -1f)
        for ((i, q) in quick.withIndex()) {
            val r = RectF(px + i * (qw + 10 * dp), y, px + i * (qw + 10 * dp) + qw, y + 40 * dp)
            val sel = i == 2 && chosenL >= room - 0.05f && room > 0.05f
            if (pop(c, i, r) { gui.button(r, q.first, if (sel) 1 else 0) } && !filling()) {
                Audio.ui(); popId = i; popT = System.nanoTime()
                chosenL = if (q.second < 0f) (if (sel) 0f else room) else min(room, (if (chosenL >= room - 0.05f) 0f else chosenL) + q.second)
            }
        }
        y += 50 * dp
        // the bill, inside the card: litres x price on the left, the total on the right; what's left after it under
        val want = chosenL.coerceIn(0f, room)
        val canL = min(want, maxPay)
        val cost = Fuel.costOf(id, st, canL, day)
        ink.label("%.1f L × € %.3f".format(canL, price).replace('.', ','), px, y + 14 * dp, 12f, Theme.TEXT_DIM, face = Theme.condensed)
        ink.label(eur(cost), px + pw, y + 16 * dp, 18f, Theme.YELLOW, Paint.Align.RIGHT, Theme.black)
        y += 22 * dp
        val short = want > maxPay + 0.05f
        if (short) ink.label(if (canL < 0.5f) "Non hai abbastanza soldi" else "Con i tuoi soldi: %.0f L su %.0f".format(canL, want), px, y + 12 * dp, 11f, Theme.RED, face = Theme.condensed)
        else ink.label("Dopo: ${eur(Jobs.cents - cost)}", px, y + 12 * dp, 11f, Theme.TEXT_DIM, face = Theme.condensed)
        y += 20 * dp
        val gh = 46 * dp
        val go = RectF(px, min(y, bottom - 14 * dp - gh), px + pw, min(y, bottom - 14 * dp - gh) + gh)
        val label = when {
            filling() -> "EROGAZIONE…"
            room < 0.05f -> "SERBATOIO PIENO"
            want < 0.5f -> "SCEGLI QUANTI LITRI"
            canL < 0.5f -> "SOLDI INSUFFICIENTI"
            else -> "EROGA %.0f L".format(canL)
        }
        val ok = !filling() && room >= 0.05f && canL >= 0.5f && System.currentTimeMillis() - lastBuy > 700
        if (pop(c, 3, go) { gui.button(go, label, if (ok || filling()) 1 else 2, "pump") } && ok) {
            popId = 3; popT = System.nanoTime(); lastBuy = System.currentTimeMillis()
            val before = Fuel.litres(id)
            when (Fuel.buyFuel(id, st, kind, canL, wallet, day)) {
                Fuel.Buy.OK -> {
                    val after = Fuel.litres(id)
                    if (after < before + canL * 0.5f) {
                        // never charge for fuel that didn't go in: the money back, and say so
                        Jobs.refund(cost); android.util.Log.e("Venice", "fuel: paid but the tank went $before -> $after"); say("Pompa bloccata: soldi restituiti")
                    } else { fillFrom = before; fillTo = after; fillPaid = cost; fillT0 = System.nanoTime(); pumpTick = 0L; chosenL = 0f; Audio.ui() }
                }
                Fuel.Buy.NO_MONEY -> say("Non hai abbastanza soldi")
                Fuel.Buy.FULL -> say("Il serbatoio è già pieno")
                Fuel.Buy.WRONG_FUEL -> say("Carburante sbagliato")
                else -> {}
            }
        }
        if (filling()) ink.label("+%.1f L".format(shownLitres(id) - fillFrom).replace('.', ','), px + pw - 14 * dp, go.top - 8 * dp, 12f, Theme.TEXT, Paint.Align.RIGHT, Theme.black)
    }
    /** draws [body] (a button) a touch smaller for a moment after it was pressed: in to 94 %, back out */
    private inline fun pop(c: Canvas, id: Int, r: RectF, body: () -> Boolean): Boolean {
        val k = if (popId == id) ((System.nanoTime() - popT) / 2.2e8f).coerceIn(0f, 1f) else 1f
        val sc = 1f - 0.06f * sin(k * PI.toFloat())
        val sv = c.save(); c.scale(sc, sc, r.centerX(), r.centerY())
        val hit = try { body() } finally { c.restoreToCount(sv) }
        return hit
    }

    private fun shopTab(c: Canvas, st: Fuel.Station, id: String, px: Float, pw: Float, y0: Float, bottom: Float) {
        var y = y0
        val kind = Fuel.kindOf(id)
        ink.label("TANICHE PIENE (${kind.label.lowercase()})", px, y + 10 * dp, 10.5f, Theme.TEXT_DIM, spacing = 0.12f)
        ink.label("a bordo: ${Fuel.canLitres()} / ${Fuel.canLitresMax.toInt()} L", px + pw, y + 10 * dp, 10.5f, Theme.TEXT_DIM, Paint.Align.RIGHT)
        y += 20 * dp
        val rowH = 52 * dp
        for (i in 0 until 3) {
            if (y + rowH > bottom - 8 * dp) break
            val r = RectF(px, y, px + pw, y + rowH - 8 * dp)
            ink.panel(r, 12 * dp)
            ink.icon("can", r.left + 22 * dp, r.centerY(), Theme.RED, 1f + 0.12f * i)
            ink.label("Tanica ${Fuel.canSizes[i]} L", r.left + 48 * dp, r.centerY() - 2 * dp, 14f, Theme.TEXT)
            ink.label("hai ${Fuel.cans[i]} / ${Fuel.canMax(i)}", r.left + 48 * dp, r.centerY() + 14 * dp, 11f, Theme.TEXT_DIM, face = Theme.condensed)
            val p = Fuel.canPrice(st, i, kind)
            val b = RectF(r.right - 118 * dp, r.top + 6 * dp, r.right - 6 * dp, r.bottom - 6 * dp)
            if (gui.button(b, eur(p), 0)) {
                when (Fuel.buyCan(st, i, kind, wallet)) {
                    Fuel.Buy.OK -> { Audio.ui(); say("Tanica da ${Fuel.canSizes[i]} L a bordo") }
                    Fuel.Buy.NO_ROOM -> say("Non c'è più posto per le taniche")
                    Fuel.Buy.NO_MONEY -> say("Non hai abbastanza soldi")
                    else -> {}
                }
            }
            y += rowH
        }
        if (id != Fuel.TAXI && y + rowH <= bottom - 8 * dp) {
            val r = RectF(px, y, px + pw, y + rowH - 8 * dp)
            ink.panel(r, 12 * dp)
            ink.icon("engine", r.left + 22 * dp, r.centerY(), Theme.C_GOLD)
            ink.label("Olio motore 2 L", r.left + 48 * dp, r.centerY() - 2 * dp, 14f, Theme.TEXT)
            val wear = BoatGarage.modsOf(id).engineWear
            ink.label(if (wear < 1f) "motore in ordine" else "usura motore %.0f %% → -%.0f".format(wear, Fuel.k("oil_wear", 6f)), r.left + 48 * dp, r.centerY() + 14 * dp, 11f, Theme.TEXT_DIM, face = Theme.condensed)
            val b = RectF(r.right - 118 * dp, r.top + 6 * dp, r.right - 6 * dp, r.bottom - 6 * dp)
            if (gui.button(b, eur(Fuel.oilPrice()), 0)) {
                when (Fuel.buyOil(id, wallet)) {
                    Fuel.Buy.OK -> { Audio.ui(); say("Olio rabboccato") }
                    Fuel.Buy.NO_MONEY -> say("Non hai abbastanza soldi")
                    else -> say("Il motore non ne ha bisogno")
                }
            }
            y += rowH
        }
        if (y + 30 * dp < bottom) ink.label("Le taniche costano più della pompa: sono la tua scorta in laguna.", px, y + 14 * dp, 10.5f, Theme.TEXT_FAINT, face = Theme.condensed)
    }
}
