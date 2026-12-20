// The workshop's menu (core/Workshop, render/WorkshopScene): the dealer's page (ui/DealerPage) made into a boatyard's.
// The boat on the lift in the middle, live (drag to turn round it, pinch to zoom, double tap to put the view back); the
// card on the right with what you look at, its effect on every number (now -> after, bars with the gain in green and the
// loss in red), the price and the button; the categories along the top; the choices of the category along the bottom;
// the way out bottom left. Choosing previews it on the boat at once (Controls.wsPreview) and moves the camera to the
// part that changes (the stern for the engine, the hull for the paint, the bow for the lights). Paying asks first, checks
// the wallet (the taxi money, Jobs) and saves the boat's fitting (core/WorkshopShop -> BoatGarage).
package com.blazebaal.venice.ui

import android.graphics.*
import android.view.MotionEvent
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.Jobs
import kotlin.math.*
import kotlin.math.hypot

class WorkshopPage(private val ink: Ink, private val gui: Gui, private val host: android.view.View) {
    private val dp = ink.baseDp
    private val stage = RectF()
    private var toast = ""; private var toastT = 0L
    private var listScroll = 0f
    private var t0 = System.nanoTime()
    private var cat = 0
    private var sel = 0
    /** paint: the colour picked (index) and the finish */
    private var pickColor = -1; private var pickFinish = 0; private var pickStripe = 1; private var pickNumber = 7
    private var confirm: Item? = null

    val wallet = object : BoatGarage.Wallet {
        override fun cents() = Jobs.cents
        override fun spend(cents: Long) = Jobs.spend(cents)
    }

    private class Cat(val label: String, val icon: String, val color: Int)
    private val cats = listOf(Cat("RIPARA", "cog", Theme.C_RED), Cat("VERNICIA", "star", Theme.C_PINK), Cat("PERSONALIZZA", "seat", Theme.C_PURPLE),
        Cat("MOTORE", "engine", Theme.C_ORANGE), Cat("PRESTAZIONI", "bolt", Theme.C_GOLD), Cat("EXTRA", "box", Theme.C_TEAL))

    /** one choice of a category: what it is, what it costs, what the boat looks like with it, how to pay for it */
    private class Item(val title: String, val kicker: String, val blurb: String, val price: Int, val state: String,
                       val preview: BoatMods?, val part: String, val paint: String = "", val action: (() -> WorkshopShop.Result)?)

    fun opened() { t0 = System.nanoTime(); confirm = null; cat = 0; sel = 0; listScroll = 0f; Controls.wsPreview = null; resetView(); pickColor = -1 }
    private fun resetView() { Controls.dealerYaw = 0f; Controls.dealerPitch = 0.28f; Controls.dealerZoom = 1f; Controls.dealerSpin = 0f }

    // ---------------------------------------------------------------- touch (the dealer's: orbit, pinch, double tap; the strip scrolls)
    private var drag = false; private var lastX = 0f; private var lastY = 0f; private var lastT = 0L
    private var pinch0 = 0f; private var zoom0 = 1f; private var lastTap = 0L
    private val stripRect = RectF()
    private var stripDown = false; private var stripDrag = false; private var stripX = 0f; private var stripV = 0f; private var stripT = 0L
    private fun stripTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (stripRect.contains(e.x, e.y)) { stripDown = true; stripDrag = false; stripX = e.x; stripV = 0f; stripT = e.eventTime }
            MotionEvent.ACTION_MOVE -> if (stripDown) {
                if (!stripDrag && abs(e.x - stripX) > 8 * dp) {
                    stripDrag = true
                    val cancel = MotionEvent.obtain(e); cancel.action = MotionEvent.ACTION_CANCEL; gui.touch(cancel); cancel.recycle()
                    stripX = e.x
                }
                if (stripDrag) {
                    val dt = max(8L, e.eventTime - stripT) / 1000f
                    stripV = stripV * 0.5f + (e.x - stripX) / dt * 0.5f
                    listScroll += e.x - stripX; stripX = e.x; stripT = e.eventTime
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (stripDown) { stripDown = false; if (stripDrag) { stripDrag = false; return true } }
        }
        return false
    }
    fun touch(e: MotionEvent): Boolean {
        if (confirm != null) return false
        if (stripTouch(e)) return true
        if (stripDown) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (stage.contains(e.x, e.y)) {
                if (Controls.wsPart != "overview") return false
                drag = true; lastX = e.x; lastY = e.y; lastT = e.eventTime; Controls.dealerDragging = true
                if (e.eventTime - lastTap < 280) { resetView(); lastTap = 0L } else lastTap = e.eventTime
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (drag && e.pointerCount == 2) { pinch0 = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); zoom0 = Controls.dealerZoom; lastTap = 0L; return true }
            MotionEvent.ACTION_MOVE -> if (drag) {
                if (e.pointerCount >= 2 && pinch0 > 0f) {
                    Controls.dealerZoom = (zoom0 * pinch0 / max(1f, hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)))).coerceIn(0.45f, 1.9f)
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
    /** Back: the confirmation first, then out (the boat drives out) */
    fun back(): Boolean {
        if (confirm != null) { confirm = null; return true }
        Controls.wsPreview = null; Workshop.exit(); return true
    }

    // ---------------------------------------------------------------- the choices of each category
    private fun euro(v: Int) = "€ %,d".format(v).replace(',', '.')
    private fun items(m: BoatModels.Model, mods: BoatMods): List<Item> {
        val id = m.id
        val c = WorkshopCatalog
        return when (cat) {
            0 -> {
                val d = Workshop.damage
                val hullP = WorkshopShop.repairPrice(id, WorkshopShop.Fix.HULL, d)
                val hits = d.hits; val dents = d.dents
                val hullState = if (hits == 0 && dents == 0 && !d.glass && !d.cowl) "OK" else "${(100 - hits * 20).coerceAtLeast(0)}%"
                listOf(
                    Item("Danni allo scafo", "RIPARAZIONE", "Urti, ammaccature, parabrezza e cofano motore: lo scafo torna come nuovo.", hullP, hullState, null, "hull") {
                        WorkshopShop.repair(id, WorkshopShop.Fix.HULL, d, wallet).also { if (it == WorkshopShop.Result.OK) Workshop.mendRequest = true } },
                    Item("Graffi e vernice", "CARROZZERIA", "Carteggiatura e ritocchi: via i segni delle banchine e delle briccole.", WorkshopShop.repairPrice(id, WorkshopShop.Fix.SCRATCHES, d),
                        "${(100 - mods.hullWear).roundToInt()}%", mods.copy().also { it.hullWear = 0f }, "hull") { WorkshopShop.repair(id, WorkshopShop.Fix.SCRATCHES, d, wallet) },
                    Item("Revisione motore", "MECCANICA", "Candele, giranti, filtri, anodi: il motore torna a dare tutti i cavalli.", WorkshopShop.repairPrice(id, WorkshopShop.Fix.ENGINE, d),
                        "${(100 - mods.engineWear).roundToInt()}%", mods.copy().also { it.engineWear = 0f }, "motor") { WorkshopShop.repair(id, WorkshopShop.Fix.ENGINE, d, wallet) },
                    Item("Tagliando completo", "SERVICE", "Tutto quanto, più olio e prova in vasca: +4 di affidabilità.", WorkshopShop.repairPrice(id, WorkshopShop.Fix.SERVICE, d),
                        if (mods.serviced) "FATTO" else "", mods.copy().also { it.hullWear = 0f; it.engineWear = 0f; it.serviced = true }, "motor") {
                        WorkshopShop.repair(id, WorkshopShop.Fix.SERVICE, d, wallet).also { if (it == WorkshopShop.Result.OK) Workshop.mendRequest = true } },
                )
            }
            1 -> {
                fun col(i: Int) = c.colors.getOrNull(i)?.name ?: "Originale"
                listOf(
                    Item("Scafo", "VERNICIATURA", "Le murate nel colore che scegli, con la finitura che vuoi.", c.paintPrice(m, "hull", pickFinish), col(mods.hullColor),
                        mods.copy().also { if (pickColor >= 0) it.hullColor = pickColor; it.finish = pickFinish }, "hull", "hull") {
                        WorkshopShop.buyPaint(id, "hull", pickFinish, wallet) { it.hullColor = if (pickColor >= 0) pickColor else it.hullColor; it.finish = pickFinish } },
                    Item("Coperta", "VERNICIATURA", "La coperta e le sovrastrutture.", c.paintPrice(m, "deck"), col(mods.deckColor),
                        mods.copy().also { if (pickColor >= 0) it.deckColor = pickColor }, "deck", "deck") { WorkshopShop.buyPaint(id, "deck", 0, wallet) { if (pickColor >= 0) it.deckColor = pickColor } },
                    Item("Riga e bande", "GRAFICA", "Una riga, due, o la carena bicolore: nel colore che scegli.", c.paintPrice(m, "stripe"),
                        listOf("Nessuna", "Riga", "Doppia", "Bicolore")[mods.stripe.coerceIn(0, 3)],
                        mods.copy().also { it.stripe = pickStripe; if (pickColor >= 0) it.stripeColor = pickColor }, "hull", "stripe") {
                        WorkshopShop.buyPaint(id, "stripe", 0, wallet) { it.stripe = pickStripe; if (pickColor >= 0) it.stripeColor = pickColor } },
                    Item("Numero di gara", "GRAFICA", "Il numero sulle mure di prua, nel tondo bianco.", c.paintPrice(m, "number"), if (mods.number >= 0) "${mods.number}" else "—",
                        mods.copy().also { it.number = pickNumber }, "bow", "number") { WorkshopShop.buyPaint(id, "number", 0, wallet) { it.number = pickNumber } },
                    Item("Nome a poppa", "GRAFICA", "Il nome della barca sulle due murate di poppa (max 16 lettere).", c.paintPrice(m, "name"), mods.name.ifBlank { "—" },
                        mods.copy().also { it.name = pendingName.ifBlank { it.name } }, "stern", "name") {
                        if (pendingName.isBlank()) WorkshopShop.Result.NOTHING_TO_DO else WorkshopShop.buyPaint(id, "name", 0, wallet) { it.name = pendingName } },
                    Item("Antivegetativa", "CARENA", "La vernice della carena sott'acqua.", c.paintPrice(m, "antifouling"), col(mods.antifouling),
                        mods.copy().also { if (pickColor >= 0) it.antifouling = pickColor }, "hull", "antifouling") { WorkshopShop.buyPaint(id, "antifouling", 0, wallet) { if (pickColor >= 0) it.antifouling = pickColor } },
                )
            }
            3 -> {
                val (e0, n0) = c.engineOf(m, mods)
                val stock = c.stockEngine(m)
                val list = ArrayList<Item>()
                list.add(Item("Di serie: ${if (m.engines > 1) "${m.engines} × " else ""}${stock.hp} cv", "MOTORE ORIGINALE", "Il motore con cui la barca è uscita dal cantiere.", 0,
                    if (mods.engine == "stock") "MONTATO" else "", mods.copy().also { it.engine = "stock"; it.engineCount = max(1, m.engines) }, "motor", action = null))
                for ((e, n) in c.setupsFor(m)) {
                    val fitted = mods.engine == e.id && mods.engineCount == n
                    list.add(Item((if (n > 1) "2 × " else "") + e.title, if (e.inboard) "ENTROBORDO DIESEL" else "FUORIBORDO ${e.hp * n} CV",
                        "${e.hp} cv${if (n > 1) " ciascuno" else ""}, ${e.kg.roundToInt()} kg${if (n > 1) " ciascuno" else ""}, affidabilità ${e.reliability}. Ritiriamo il tuo motore.",
                        c.enginePrice(m, mods, e, n), if (fitted) "MONTATO" else "", mods.copy().also { it.engine = e.id; it.engineCount = n; it.engineWear = 0f }, "motor") {
                        WorkshopShop.buyEngine(m.id, e, n, wallet) })
                }
                list
            }
            else -> {
                val catId = when (cat) { 2 -> "custom"; 4 -> "performance"; else -> "extras" }
                c.inCat(catId).filter { c.optionFits(it, m, mods) }.map { o ->
                    val lv = mods.level(o.id)
                    val next = c.nextPrice(o, mods)
                    val state = when { lv >= o.levels -> if (o.levels > 1) "LIV. $lv/${o.levels}" else "MONTATO"; lv > 0 -> "LIV. $lv/${o.levels}"; else -> "" }
                    val pv = mods.copy().also { if (lv < o.levels) { if (o.group != o.id) it.inGroup(o.group)?.let { g -> if (g != o.id) it.levels.remove(g) }; it.levels[o.id] = lv + 1 } }
                    Item(o.name, if (o.levels > 1) "LIVELLO ${min(lv + 1, o.levels)} DI ${o.levels}" else o.group.uppercase().replace('_', ' '), o.blurb,
                        if (lv >= o.levels) 0 else next, state, pv, o.part) { WorkshopShop.buyOption(m.id, o, wallet) }
                }
            }
        }
    }
    private var pendingName = ""

    // ---------------------------------------------------------------- drawing
    private fun ease(x: Float) = x.coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) * (1f - it) }

    fun draw(c: Canvas, W: Float, H: Float) {
        val m = 18 * dp
        val site = Workshop.current
        val open = Workshop.menuOpen()
        val a = if (open) ease((System.nanoTime() - t0) / 1e9f / 0.45f) else 0f
        val bars = (1f - a) * 0.085f * H
        if (bars > 0.5f) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.BLACK; c.drawRect(0f, 0f, W, bars, ink.fill); c.drawRect(0f, H - bars, W, H, ink.fill) }
        if (!open) {
            if (Workshop.phase == Workshop.Phase.ARRIVING || Workshop.phase == Workshop.Phase.LIFTING) {
                val tt = if (Workshop.phase == Workshop.Phase.ARRIVING) Workshop.t else Workshop.t + Workshop.ARRIVE_S
                val k = (tt / 1.2f).coerceIn(0f, 1f) * (1f - ((tt - 5.2f) / 0.8f).coerceIn(0f, 1f))
                val al = (k * 255).toInt()
                ink.label((site?.name ?: "OFFICINA").uppercase(), W / 2, H * 0.80f, 30f, Color.argb(al, 255, 255, 255), Paint.Align.CENTER, Theme.black, 0.12f)
                ink.label("OFFICINA NAUTICA  ·  ${site?.where?.uppercase() ?: ""}", W / 2, H * 0.80f + 24 * dp, 11f, Color.argb(al, 255, 210, 120), Paint.Align.CENTER, Theme.condensedBold, 0.3f)
            }
            Controls.dealerShift = 0f; Controls.wsShiftY = 0f; Controls.wsStageK = 1f
            return
        }
        if (t0 == 0L) t0 = System.nanoTime()
        val slide = (1f - a) * 60 * dp
        val model = BoatGarage.activeModel()
        val mods = BoatGarage.modsOf(model.id)
        // ---- layout: the card on the right, the strip at the bottom, the categories at the top
        val panelW = min(340 * dp, W * 0.34f)
        val listH = min(74 * dp, H * 0.19f)
        val panel = RectF(W - m - panelW + slide, m + 48 * dp, W - m + slide, H - m)
        val tabsTop = m + 50 * dp; val tabsH = 34 * dp
        stage.set(0f, tabsTop + tabsH + 6 * dp, panel.left - 8 * dp, H - m - listH - 10 * dp)
        // the boat in the middle of the free stage (left of the card, between the tabs and the strip): the projection is
        // shifted by the stage's offset from the screen centre (NDC; WorkshopScene adds it to the projection)
        Controls.dealerShift = -(stage.centerX() - W / 2f) / (W / 2f)
        Controls.wsShiftY = -(H / 2f - stage.centerY()) / (H / 2f)
        Controls.wsStageK = (stage.width() / W).coerceIn(0.35f, 1f)

        // ---- the title and the wallet
        ink.text.setShadowLayer(6 * dp, 0f, 2 * dp, Color.argb(140, 0, 0, 0))
        if (gui.iconButton(m + 22 * dp, m + 22 * dp, 20 * dp, "back")) { Audio.ui(); back() }
        ink.label((site?.name ?: "Officina").uppercase(), m + 52 * dp, m + 22 * dp, 20f, Theme.TEXT, face = Theme.black, spacing = 0.06f)
        ink.label("OFFICINA NAUTICA · ${(site?.special ?: "").uppercase()}", m + 53 * dp, m + 38 * dp, 9f, Theme.YELLOW, face = Theme.condensedBold, spacing = 0.2f)
        ink.text.clearShadowLayer()
        ink.coinPill(W - m, m + 6 * dp, 34 * dp, Jobs.money())

        // ---- the categories
        var tx = m
        for ((i, ct) in cats.withIndex()) {
            val tw = ink.width(ct.label, 10f, Theme.condensedBold, 0.12f) + 44 * dp
            val r = RectF(tx, tabsTop, tx + tw, tabsTop + tabsH)
            if (r.right > panel.left - 8 * dp) break
            val on = i == cat
            ink.panel(r, tabsH / 2, if (on) ct.color else Theme.EDGE, if (on) Color.argb(240, Color.red(ct.color) / 3, Color.green(ct.color) / 3, Color.blue(ct.color) / 3 + 20) else Color.argb(205, 16, 40, 70), Color.argb(220, 8, 22, 42))
            ink.ringBadge(r.left + tabsH / 2, r.centerY(), tabsH / 2 - 5 * dp, ct.color, ct.icon)
            ink.label(ct.label, r.left + tabsH + 2 * dp, r.centerY() + 4 * dp, 10f, if (on) Theme.TEXT else Theme.TEXT_DIM, face = Theme.condensedBold, spacing = 0.12f)
            if (gui.tapped(r) && !on) { cat = i; sel = 0; listScroll = 0f; pickColor = -1; Audio.ui() }
            tx = r.right + 6 * dp
        }

        val list = items(model, mods)
        sel = sel.coerceIn(0, max(0, list.size - 1))
        val it = list.getOrNull(sel)
        // the camera: free round the whole boat while you repair or browse the extras; a fixed close-up of the part the
        // job is about in the other categories (no orbit there: the shot is the point)
        Controls.wsPart = when {
            cat == 0 || cat == 5 || it == null -> "overview"
            cat == 1 && it.part == "hull" -> "paint"
            else -> it.part
        }
        Controls.wsPreview = it?.preview

        // ---- the choices along the bottom
        val strip = RectF(m, H - m - listH, panel.left - 10 * dp, H - m)
        val exitW = 92 * dp
        if (gui.button(RectF(strip.left, strip.top, strip.left + exitW, strip.bottom), "ESCI", 0, "back", "EXIT")) { Audio.ui(); back() }
        val lr = RectF(strip.left + exitW + 10 * dp, strip.top, strip.right, strip.bottom)
        val cw = 138 * dp; val gap = 8 * dp
        val full = list.size * (cw + gap) - gap
        stripRect.set(lr)
        if (!stripDrag && abs(stripV) > 20f) { listScroll += stripV / 60f; stripV *= 0.92f } else if (!stripDrag) stripV = 0f
        listScroll = (listScroll + gui.consumeScrollIn(lr)).coerceIn(min(0f, lr.width() - full), 0f)
        // the cards run on under the card on the right (it covers them, they are not cut off), and fade in from the exit
        val sv = c.saveLayer(lr.left, lr.top, W, lr.bottom, null)
        for ((i, e) in list.withIndex()) {
            val x = lr.left + listScroll + i * (cw + gap)
            if (x > W || x + cw < lr.left) continue
            val r = RectF(x, lr.top, x + cw, lr.bottom)
            val on = i == sel
            ink.panel(r, 14 * dp, if (on) cats[cat].color else Theme.EDGE, if (on) Theme.GLASS_HI else Color.argb(215, 16, 40, 70), Color.argb(225, 8, 22, 42))
            var fs = 12f; while (fs > 8.5f && ink.width(e.title, fs) > cw - 20 * dp) fs -= 0.5f
            ink.label(e.kicker.take(22), x + 10 * dp, r.top + 17 * dp, 7.5f, Theme.TEXT_FAINT, face = Theme.condensedBold, spacing = 0.12f)
            ink.label(e.title, x + 10 * dp, r.top + 35 * dp, fs, Theme.TEXT)
            val tag = if (cat == 0 && e.price <= 0) "A POSTO" else if (e.state.isNotEmpty() && (e.price <= 0 || e.state == "MONTATO")) e.state else if (e.price > 0) euro(e.price) else e.state.ifEmpty { "—" }
            ink.label(tag, x + 10 * dp, r.bottom - 11 * dp, 11f, if (e.state == "MONTATO" || e.state.startsWith("LIV") || (cat == 0 && e.price <= 0)) Theme.TEAL else Theme.YELLOW, face = Theme.condensedBold)
            val hit = RectF(max(r.left, lr.left), r.top, min(r.right, lr.right), r.bottom)
            if (hit.width() > 8 * dp && gui.tapped(hit) && !on) { sel = i; Controls.dealerSpin = 0f; Audio.ui() }
        }
        ink.fill.style = Paint.Style.FILL; ink.fill.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        ink.fill.shader = LinearGradient(lr.left, 0f, lr.left + 22 * dp, 0f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(lr.left, lr.top - 1, lr.left + 22 * dp, lr.bottom + 1, ink.fill)
        ink.fill.shader = null; ink.fill.xfermode = null
        c.restoreToCount(sv)

        // ---- the card
        ink.panel(panel, 20 * dp, Theme.EDGE, Color.argb(232, 16, 40, 70), Color.argb(236, 8, 22, 42))
        val u = (panel.height() / (356 * dp)).coerceIn(0.7f, 1.15f)
        val px = panel.left + 16 * dp; val pw = panel.width() - 32 * dp
        var y = panel.top + 24 * dp * u
        ink.label("LA TUA BARCA · ${model.name.uppercase()}", px, y, 8.5f, Theme.TEAL, face = Theme.condensedBold, spacing = 0.16f)
        y += 22 * dp * u
        if (it == null) { ink.label("Niente da fare qui per questa barca.", px, y, 12f, Theme.TEXT_DIM, face = Theme.condensed); return }
        var ns = 19f; while (ns > 12f && ink.width(it.title, ns, Theme.black) > pw) ns -= 0.5f
        ink.label(it.title, px, y, ns, Theme.TEXT, face = Theme.black)
        y += 15 * dp * u
        ink.label(it.kicker, px, y, 8.5f, cats[cat].color, face = Theme.condensedBold, spacing = 0.16f)
        y += 15 * dp * u
        // the blurb on two lines
        for (line in wrap(it.blurb, pw, 10f).take(2)) { ink.label(line, px, y, 10f, Theme.TEXT_DIM, face = Theme.condensed); y += 13 * dp * u }
        y += 6 * dp * u
        val bh = 44 * dp * min(1f, u + 0.1f)
        val btn = RectF(px, panel.bottom - 14 * dp - bh, px + pw, panel.bottom - 14 * dp)
        val bottomOfStats = btn.top - 36 * dp
        if (cat == 1) y = paintPicker(c, it, px, pw, y, bottomOfStats, u)
        // the numbers: now -> after
        val now = WorkshopCatalog.stats(model, mods)
        val after = it.preview?.let { pv -> WorkshopCatalog.stats(model, pv) } ?: now
        y = statBars(c, now, after, px, pw, y, bottomOfStats, u, a)
        // the price and the button
        val canPay = Jobs.cents >= it.price * 100L
        ink.label(if (it.price <= 0) "—" else euro(it.price), px, btn.top - 10 * dp, 22f, Theme.YELLOW, face = Theme.black)
        if (it.state.isNotEmpty()) ink.label(it.state, px + pw, btn.top - 12 * dp, 9.5f, Theme.TEAL, Paint.Align.RIGHT, Theme.condensedBold, 0.14f)
        val nothing = it.action == null || it.state == "MONTATO" || (it.price <= 0 && cat != 3) || (cat == 0 && (it.state == "OK" || it.state == "100%"))
        when {
            it.action == null && cat == 3 && mods.engine != "stock" -> if (gui.button(btn, "RIMONTA L'ORIGINALE", 1, "engine", "gratis")) {
                Audio.ui(); val nm = mods.copy(); nm.engine = "stock"; nm.engineCount = max(1, model.engines); BoatGarage.setMods(model.id, nm); say("Motore originale rimontato") }
            nothing -> gui.button(btn, if (cat == 0) "TUTTO A POSTO" else if (it.state.isNotEmpty()) "GIÀ MONTATO" else "—", 0, "star")
            !canPay -> if (gui.button(btn, "SOLDI INSUFFICIENTI", 2, "shield", "Ti mancano " + euro(((it.price * 100L - Jobs.cents + 99) / 100).toInt()))) { Audio.ui(); say("Fai corse in taxi per guadagnare") }
            else -> if (gui.button(btn, if (cat == 0) "RIPARA" else if (cat == 1) "VERNICIA" else "MONTA", 1, "jobs", euro(it.price))) {
                Audio.ui(); if (cat == 1 && it.paint == "name" && pendingName.isBlank()) askName() else confirm = it }
        }

        val ht = (System.nanoTime() - t0) / 1e9f
        if (ht < 6f && Controls.wsPart == "overview") {
            val al = ((1f - ((ht - 4.5f) / 1.5f).coerceIn(0f, 1f)) * 200).toInt()
            ink.label("↔ Trascina per girare  ·  pizzica per lo zoom  ·  doppio tocco per tornare", stage.centerX(), stage.bottom - 10 * dp, 10f, Color.argb(al, 255, 255, 255), Paint.Align.CENTER, Theme.condensed)
        }
        // ---- the toast and the confirmation
        if (toast.isNotEmpty() && System.nanoTime() - toastT < 2_500_000_000L) {
            val tw = ink.width(toast, 13f) + 36 * dp
            val r = RectF(stage.centerX() - tw / 2, stage.top + 8 * dp, stage.centerX() + tw / 2, stage.top + 44 * dp)
            ink.glass(r, 18 * dp); ink.label(toast, r.centerX(), r.centerY() + 5 * dp, 13f, Theme.TEXT, Paint.Align.CENTER)
        }
        confirm?.let { cm ->
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(150, 4, 8, 14); c.drawRect(0f, 0f, W, H, ink.fill)
            val dw = min(440 * dp, W * 0.62f); val dh = 196 * dp
            val r = RectF(W / 2 - dw / 2, H / 2 - dh / 2, W / 2 + dw / 2, H / 2 + dh / 2)
            ink.panel(r, 22 * dp, Theme.ACCENT, Color.argb(245, 16, 40, 70), Color.argb(250, 8, 22, 42))
            ink.label(if (cat == 0) "CONFERMA LA RIPARAZIONE" else "CONFERMA IL LAVORO", r.left + 24 * dp, r.top + 34 * dp, 10f, Theme.YELLOW, face = Theme.condensedBold, spacing = 0.2f)
            var fs = 20f; while (fs > 12f && ink.width(cm.title, fs, Theme.black) > dw - 48 * dp) fs -= 0.5f
            ink.label(cm.title, r.left + 24 * dp, r.top + 62 * dp, fs, Theme.TEXT, face = Theme.black)
            val left = Jobs.cents - cm.price * 100L
            ink.label("${euro(cm.price)}   ·   dopo: ${Jobs.money(left)}", r.left + 24 * dp, r.top + 88 * dp, 12f, Theme.TEXT_DIM, face = Theme.condensed)
            val b1 = RectF(r.left + 24 * dp, r.bottom - 70 * dp, r.centerX() - 6 * dp, r.bottom - 22 * dp)
            val b2 = RectF(r.centerX() + 6 * dp, r.bottom - 70 * dp, r.right - 24 * dp, r.bottom - 22 * dp)
            if (gui.button(b1, "ANNULLA", 0)) { confirm = null; Audio.ui() }
            if (gui.button(b2, "CONFERMA", 1, "jobs")) {
                confirm = null
                when (cm.action?.invoke()) {
                    WorkshopShop.Result.OK -> { say("${cm.title}: fatto!"); Audio.event(Audio.EV_HORN, 0.6f); if (cm.paint == "name") pendingName = "" }
                    WorkshopShop.Result.NO_MONEY -> say("Soldi insufficienti")
                    WorkshopShop.Result.MAXED -> say("Già al massimo")
                    WorkshopShop.Result.NOT_FITTING -> say("Non si monta su questa barca")
                    WorkshopShop.Result.NOTHING_TO_DO -> say("Niente da cambiare")
                    null -> {}
                }
            }
        }
    }

    /** the paint shop's choices in the card: the colours, the finish (the hull), the stripe style, the number */
    private fun paintPicker(c: Canvas, it: Item, px: Float, pw: Float, y0: Float, maxY: Float, u: Float): Float {
        var y = y0
        val cols = WorkshopCatalog.colors
        if (it.paint in setOf("hull", "deck", "stripe", "antifouling")) {
            val n = 9; val s = (pw - (n - 1) * 5 * dp) / n
            for ((i, cc) in cols.withIndex()) {
                val r = RectF(px + (i % n) * (s + 5 * dp), y + (i / n) * (s + 5 * dp), px + (i % n) * (s + 5 * dp) + s, y + (i / n) * (s + 5 * dp) + s)
                ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.rgb((cc.rgb[0] * 255).toInt(), (cc.rgb[1] * 255).toInt(), (cc.rgb[2] * 255).toInt())
                c.drawRoundRect(r, 5 * dp, 5 * dp, ink.fill)
                if (i == pickColor) { ink.stroke.color = Theme.YELLOW; ink.stroke.strokeWidth = 2.5f * dp; c.drawRoundRect(r, 5 * dp, 5 * dp, ink.stroke) }
                if (gui.tapped(r)) { pickColor = i; Audio.ui() }
            }
            y += ((cols.size + n - 1) / n) * (s + 5 * dp) + 4 * dp
            ink.label(if (pickColor >= 0) cols[pickColor].name.uppercase() else "SCEGLI UN COLORE", px, y + 8 * dp, 9f, Theme.TEXT, face = Theme.condensedBold, spacing = 0.12f)
            y += 16 * dp
        }
        if (it.paint == "hull") {
            val fins = WorkshopCatalog.finishes; val fw = (pw - (fins.size - 1) * 4 * dp) / fins.size
            for ((i, f) in fins.withIndex()) {
                val r = RectF(px + i * (fw + 4 * dp), y, px + i * (fw + 4 * dp) + fw, y + 24 * dp)
                ink.panel(r, 8 * dp, if (i == pickFinish) Theme.YELLOW else Theme.EDGE, if (i == pickFinish) Theme.GLASS_HI else Color.argb(200, 16, 40, 70), Color.argb(220, 8, 22, 42))
                var fs = 8.5f; while (fs > 6.5f && ink.width(f.name, fs) > fw - 6 * dp) fs -= 0.5f
                ink.label(f.name, r.centerX(), r.centerY() + 3 * dp, fs, Theme.TEXT, Paint.Align.CENTER)
                if (gui.tapped(r)) { pickFinish = i; Audio.ui() }
            }
            y += 30 * dp
        }
        if (it.paint == "stripe") {
            val names = listOf("Nessuna", "Riga", "Doppia", "Bicolore"); val fw = (pw - 12 * dp) / 4
            for ((i, nm) in names.withIndex()) {
                val r = RectF(px + i * (fw + 4 * dp), y, px + i * (fw + 4 * dp) + fw, y + 24 * dp)
                ink.panel(r, 8 * dp, if (i == pickStripe) Theme.YELLOW else Theme.EDGE, if (i == pickStripe) Theme.GLASS_HI else Color.argb(200, 16, 40, 70), Color.argb(220, 8, 22, 42))
                ink.label(nm, r.centerX(), r.centerY() + 3 * dp, 9f, Theme.TEXT, Paint.Align.CENTER)
                if (gui.tapped(r)) { pickStripe = i; Audio.ui() }
            }
            y += 30 * dp
        }
        if (it.paint == "number") {
            if (gui.iconButton(px + 18 * dp, y + 18 * dp, 16 * dp, "minus")) { pickNumber = (pickNumber + 99) % 100; Audio.ui() }
            ink.label("$pickNumber", px + pw / 2, y + 28 * dp, 28f, Theme.TEXT, Paint.Align.CENTER, Theme.black)
            if (gui.iconButton(px + pw - 18 * dp, y + 18 * dp, 16 * dp, "plus")) { pickNumber = (pickNumber + 1) % 100; Audio.ui() }
            y += 44 * dp
        }
        if (it.paint == "name") {
            val r = RectF(px, y, px + pw, y + 34 * dp)
            ink.panel(r, 10 * dp, Theme.EDGE, Color.argb(200, 16, 40, 70), Color.argb(220, 8, 22, 42))
            ink.label(pendingName.ifBlank { "Tocca per scrivere il nome" }, r.left + 12 * dp, r.centerY() + 5 * dp, 13f, if (pendingName.isBlank()) Theme.TEXT_FAINT else Theme.TEXT)
            if (gui.tapped(r)) { Audio.ui(); askName() }
            y += 42 * dp
        }
        return y
    }

    /** the numbers of the boat: now and with the choice, the gain in green, the loss in red */
    /** the boat's numbers as a small chart: five columns of "how good" (speed, sprint, handling, hull, reliability), the
     *  change of the selected job drawn on each (green grows, red shrinks) with its delta on top; under them three
     *  chips with the running numbers (weight, consumption, range) */
    private fun statBars(c: Canvas, s0: WorkshopCatalog.Stats, s1: WorkshopCatalog.Stats, px: Float, pw: Float, y0: Float, maxY: Float, u: Float, a: Float): Float {
        fun acc(t: Float) = if (t < 0f) 0.05f else (1.05f - t / 9f).coerceIn(0.06f, 1f)
        class R(val label: String, val icon: String, val v0: Float, val v1: Float, val f0: Float, val f1: Float, val fmt: (Float) -> String,
                val delta: (Float) -> String, val higherBetter: Boolean, val col: Int)
        fun sgn(d: Float, f: String) = (if (d > 0) "+" else "−") + f.format(abs(d))
        val cols = listOf(
            R("VELOCITÀ", "bolt", s0.topKmh, s1.topKmh, (s0.topKmh - 50f) / 170f, (s1.topKmh - 50f) / 170f, { "%.0f".format(it) }, { sgn(it, "%.0f") }, true, Color.rgb(64, 170, 255)),
            R("0–50", "next", s0.t50, s1.t50, acc(s0.t50), acc(s1.t50), { if (it < 0f) "—" else "%.1fs".format(it) }, { sgn(it, "%.1f") }, false, Color.rgb(255, 150, 40)),
            R("MANOVRA", "boat", s0.handling, s1.handling, s0.handling / 100f, s1.handling / 100f, { "%.0f".format(it) }, { sgn(it, "%.0f") }, true, Color.rgb(170, 110, 255)),
            R("SCAFO", "shield", s0.hullHp, s1.hullHp, s0.hullHp / 1300f, s1.hullHp / 1300f, { "%.0f".format(it) }, { sgn(it, "%.0f") }, true, Color.rgb(60, 200, 150)),
            R("AFFIDAB.", "star", s0.reliability, s1.reliability, s0.reliability / 100f, s1.reliability / 100f, { "%.0f".format(it) }, { sgn(it, "%.0f") }, true, Color.rgb(255, 205, 60)),
        )
        fun changed(v0: Float, v1: Float) = abs(v1 - v0) > 1e-3f * max(1f, abs(v0))
        val chipH = 30 * dp
        val labelsH = 26 * dp
        val avail = maxY - y0
        if (avail < 60 * dp) return y0
        val chartH = (avail - chipH - labelsH - 18 * dp).coerceIn(34 * dp, 120 * dp)
        val top = y0 + 14 * dp; val bot = top + chartH
        val n = cols.size; val gap = 9 * dp; val cw = (pw - gap * (n - 1)) / n
        val grow = ease((a * 1.2f).coerceIn(0f, 1f))
        // faint guide lines behind the columns
        ink.stroke.color = Color.argb(28, 255, 255, 255); ink.stroke.strokeWidth = 1f * dp
        for (k in 1..3) { val gy = bot - chartH * k / 4f; c.drawLine(px, gy, px + pw, gy, ink.stroke) }
        for ((i, r) in cols.withIndex()) {
            val x = px + i * (cw + gap)
            val track = RectF(x, top, x + cw, bot)
            ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = Color.argb(34, 255, 255, 255)
            c.drawRoundRect(track, 7 * dp, 7 * dp, ink.fill)
            val f0 = r.f0.coerceIn(0.04f, 1f) * grow; val f1 = r.f1.coerceIn(0.04f, 1f) * grow
            val ch = changed(r.v0, r.v1)
            val lo = min(f0, f1); val hi = max(f0, f1)
            val gain = if (r.higherBetter) r.v1 > r.v0 else (r.v1 < r.v0 && r.v1 >= 0f)
            // the column (what you have), then the change of the job on top of it
            ink.fill.shader = LinearGradient(0f, bot, 0f, top, Color.rgb((Color.red(r.col) * 0.5f).toInt(), (Color.green(r.col) * 0.5f).toInt(), (Color.blue(r.col) * 0.5f).toInt()), r.col, Shader.TileMode.CLAMP)
            c.drawRoundRect(RectF(x, bot - chartH * (if (ch) lo else f0), x + cw, bot), 7 * dp, 7 * dp, ink.fill); ink.fill.shader = null
            if (ch) {
                val pulse = 0.75f + 0.25f * sin(System.nanoTime() / 2.2e8).toFloat()
                ink.fill.color = Color.argb((255 * pulse).toInt(), Color.red(if (gain) Theme.C_GREEN else Theme.RED), Color.green(if (gain) Theme.C_GREEN else Theme.RED), Color.blue(if (gain) Theme.C_GREEN else Theme.RED))
                c.drawRoundRect(RectF(x, bot - chartH * hi, x + cw, bot - chartH * lo + 6 * dp), 7 * dp, 7 * dp, ink.fill)
                // the delta just above the column
                val d = r.v1 - r.v0
                ink.label(r.delta(d), x + cw / 2, bot - chartH * hi - 4 * dp, 9f, if (gain) Theme.C_GREEN else Theme.RED, Paint.Align.CENTER, Theme.black)
            }
            // the icon in the column's foot, the value and the name under it
            ink.icon(r.icon, x + cw / 2, bot - 11 * dp, Color.argb(220, 255, 255, 255), 0.5f)
            ink.label(r.fmt(if (ch) r.v1 else r.v0), x + cw / 2, bot + 13 * dp, 11f, if (!ch) Theme.TEXT else if (gain) Theme.C_GREEN else Theme.RED, Paint.Align.CENTER, Theme.black)
            ink.label(r.label, x + cw / 2, bot + 24 * dp, 7f, Theme.TEXT_DIM, Paint.Align.CENTER, Theme.condensedBold, 0.1f)
        }
        // the running numbers
        val cy = bot + labelsH + 6 * dp
        class C(val label: String, val v0: Float, val v1: Float, val fmt: (Float) -> String, val higherBetter: Boolean)
        val chips = listOf(
            C("PESO", s0.weightKg, s1.weightKg, { "%.0f kg".format(it) }, false),
            C("CONSUMO", s0.fuelLh, s1.fuelLh, { "%.1f l/h".format(it) }, false),
            C("AUTONOMIA", s0.rangeKm, s1.rangeKm, { "%.0f km".format(it) }, true),
        )
        val cg = 6 * dp; val chw = (pw - cg * 2) / 3
        for ((i, ch) in chips.withIndex()) {
            val r = RectF(px + i * (chw + cg), cy, px + i * (chw + cg) + chw, cy + chipH)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(70, 0, 10, 30); c.drawRoundRect(r, 9 * dp, 9 * dp, ink.fill)
            ink.stroke.color = Color.argb(45, 255, 255, 255); ink.stroke.strokeWidth = 1f * dp; c.drawRoundRect(r, 9 * dp, 9 * dp, ink.stroke)
            val chg = changed(ch.v0, ch.v1)
            val good = if (ch.higherBetter) ch.v1 > ch.v0 else ch.v1 < ch.v0
            ink.label(ch.label, r.left + 8 * dp, r.top + 11 * dp, 6.5f, Theme.TEXT_DIM, face = Theme.condensedBold, spacing = 0.12f)
            var vs = 10.5f; val vt = ch.fmt(if (chg) ch.v1 else ch.v0)
            while (vs > 7.5f && ink.width(vt, vs, Theme.black) > chw - 16 * dp) vs -= 0.5f
            ink.label(vt, r.left + 8 * dp, r.bottom - 6 * dp, vs, if (!chg) Theme.TEXT else if (good) Theme.C_GREEN else Theme.RED, face = Theme.black)
        }
        return cy + chipH
    }

    private fun wrap(s: String, w: Float, size: Float): List<String> {
        val out = ArrayList<String>(); var line = ""
        for (word in s.split(' ')) {
            val t = if (line.isEmpty()) word else "$line $word"
            if (ink.width(t, size, Theme.condensed) > w && line.isNotEmpty()) { out.add(line); line = word } else line = t
        }
        if (line.isNotEmpty()) out.add(line)
        return out
    }
    private fun askName() {
        host.post {
            val ctx = host.context
            val et = android.widget.EditText(ctx); et.setSingleLine(); et.filters = arrayOf(android.text.InputFilter.LengthFilter(16)); et.setText(pendingName.ifBlank { BoatGarage.modsOf().name })
            android.app.AlertDialog.Builder(ctx).setTitle("Il nome della barca").setView(et)
                .setPositiveButton("OK") { _, _ ->
                    val n = com.blazebaal.venice.core.NameFilter.clean(et.text.toString())
                    if (n.isNotEmpty() && !com.blazebaal.venice.core.NameFilter.ok(n)) { pendingName = ""; say("Questo nome non si può scrivere sulla barca: scegline un altro") }
                    else pendingName = n
                }
                .setNegativeButton("Annulla", null).show()
        }
    }
    private fun say(s: String) { toast = s; toastT = System.nanoTime() }
}
