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
    private val thumbnails = HashMap<String, Bitmap?>()
    private fun thumbnail(mods: BoatMods?, m: BoatModels.Model): Bitmap? {
        val e = WorkshopCatalog.engineOf(m, mods ?: return null).first
        val color = when { e.cowl[0] < .25f -> "black"; e.cowl[0] > .85f -> "white"; else -> "silver" }
        val name = if (e.inboard) "diesel" else WorkshopCatalog.powerFamily(e) + "_" + color
        if (!thumbnails.containsKey(name)) thumbnails[name] = try {
            host.context.assets.open("workshop/engine_thumb_$name.png").use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) { null }
        return thumbnails[name]
    }
    private var toast = ""; private var toastT = 0L
    private var listScroll = 0f
    private var t0 = System.nanoTime()
    private var cat = 0
    private var sel = 0
    private var engineTab = 0
    private var scanStart = 0L
    private var scanMode = false
    private var unlockStarted = 0L
    private var unlockStep = 0
    private var unlockMistakes = 0
    private var unlockBoat = ""
    private var unlockEngine = ""
    private var unlockCount = 1
    private val engineCats = listOf(Cat("MOTORI", "engine", Theme.C_TEAL), Cat("ELICHE", "water", Theme.C_GOLD),
        Cat("COMPONENTI", "cog", Theme.C_PURPLE), Cat("SBLOCCO", "bolt", Theme.C_ORANGE))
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

    fun opened() { t0 = System.nanoTime(); confirm = null; cat = 0; engineTab = 0; Workshop.engineView = -1; Workshop.enginePropSeated = false; scanMode = false; scanStart = 0L; unlockStarted = 0L; sel = 0; listScroll = 0f; Controls.wsPreview = null; resetView(); pickColor = -1 }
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
    private var downX = 0f; private var downY = 0f; private var downT = 0L
    fun touch(e: MotionEvent): Boolean {
        if (confirm != null || unlockStarted != 0L) return false
        if (stripTouch(e)) return true
        if (stripDown) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (stage.contains(e.x, e.y)) {
                drag = true; lastX = e.x; lastY = e.y; lastT = e.eventTime; Controls.dealerDragging = true; Controls.dealerSpin = 0f
                downX = e.x; downY = e.y; downT = e.eventTime
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (drag && e.pointerCount == 2) { pinch0 = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); zoom0 = Controls.dealerZoom; lastTap = 0L; return true }
            MotionEvent.ACTION_MOVE -> if (drag) {
                if (e.pointerCount >= 2 && pinch0 > 0f) {
                    Controls.dealerZoom = (zoom0 * pinch0 / max(1f, hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)))).coerceIn(0.45f, 1.9f)
                } else {
                    val dt = max(8L, e.eventTime - lastT) / 1000f
                    val w = ((e.x - lastX) / dp * 0.009f / dt).coerceIn(-6f, 6f)
                    // the fling keeps turning the way the finger turned the boat (the sign was the other way round: let go and it
                    // sprang back like a spring)
                    Controls.dealerSpin = Controls.dealerSpin * 0.5f - w * 0.5f
                    Controls.dealerYaw -= (e.x - lastX) / dp * 0.009f
                    Controls.dealerPitch = (Controls.dealerPitch + (e.y - lastY) / dp * 0.005f).coerceIn(if (cat == 3) -.35f else .02f, 1.15f)
                }
                lastX = e.x; lastY = e.y; lastT = e.eventTime; return true
            }
            MotionEvent.ACTION_POINTER_UP -> if (drag) { pinch0 = 0f; val i = if (e.actionIndex == 0) 1 else 0; lastX = e.getX(i); lastY = e.getY(i); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (drag) {
                drag = false; pinch0 = 0f; Controls.dealerDragging = false
                // a double tap is two short taps that did not move; quick drags one after another are not (they reset the
                // view before, and the camera seemed to spring back unless you dragged slowly)
                val tap = e.actionMasked == MotionEvent.ACTION_UP && e.eventTime - downT < 220 && hypot(e.x - downX, e.y - downY) < 12 * dp
                if (tap) { if (e.eventTime - lastTap < 320) { resetView(); lastTap = 0L } else lastTap = e.eventTime } else lastTap = 0L
                return true
            }
        }
        return drag
    }
    /** Back: the confirmation first, then out (the boat drives out) */
    fun back(): Boolean {
        if (confirm != null) { confirm = null; return true }
        if (unlockStarted != 0L) {
            if (unlockStep > 0) { say("Completa la calibrazione"); return true }
            unlockStarted = 0L; return true
        }
        if (cat == 3) { cat = 0; engineTab = 0; Workshop.engineView = -1; sel = 0; listScroll = 0f; Controls.wsPreview = null; return true }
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
                if (engineTab == 3) {
                    val (e, n) = c.engineOf(m, mods)
                    val target = c.unlockHp(e)
                    return listOf(Item("Sblocco ${e.hp} → $target CV", "DIAGNOSI E CALIBRAZIONE",
                        "Tre prove di precisione. Un errore può usurare il motore; superale tutte per sbloccare la potenza.",
                        c.unlockPrice(e, n), if (mods.unlocked) "MONTATO" else "", mods.copy().also { it.unlocked = true }, "engine_open", action = { WorkshopShop.Result.NOTHING_TO_DO }))
                }
                if (engineTab == 1 || engineTab == 2) {
                    val opts = c.inCat("performance").filter { if (engineTab == 1) it.group == "prop" else it.id in setOf("ecu", "jack_plate", "exhaust") }
                    val result = ArrayList<Item>()
                    if (engineTab == 1) result.add(Item("Elica originale", "STANDARD", "Configurazione neutra di serie.", 0,
                        if (mods.inGroup("prop") == null) "MONTATO" else "", mods.copy().also { pv -> pv.inGroup("prop")?.let { pv.levels.remove(it) } }, "engine_prop", action = {
                            mods.inGroup("prop")?.let { WorkshopShop.remove(id, it) } ?: WorkshopShop.Result.NOTHING_TO_DO }))
                    for (o in opts.filter { c.optionFits(it, m, mods) }) {
                        val lv = mods.level(o.id)
                        val pv = mods.copy().also { if (lv < o.levels) { it.inGroup(o.group)?.let { g -> if (g != o.id) it.levels.remove(g) }; it.levels[o.id] = lv + 1 } }
                        result.add(Item(o.name, if (engineTab == 1) "ELICA" else "COMPONENTE", o.blurb, c.nextPrice(o, mods),
                            if (lv >= o.levels) "MONTATO" else "", pv, if (engineTab == 1) "engine_prop" else when (o.id) { "ecu" -> "engine_ecu"; "jack_plate" -> "engine_jack"; "exhaust" -> "engine_exhaust"; else -> "engine_open" }, action = { WorkshopShop.buyOption(id, o, wallet) }))
                    }
                    return result
                }
                val (e0, n0) = c.engineOf(m, mods)
                val stock = c.stockEngine(m)
                val list = ArrayList<Item>()
                list.add(Item("Di serie: ${if (m.engines > 1) "${m.engines} × " else ""}${stock.hp} cv", "MOTORE ORIGINALE", "Il motore con cui la barca è uscita dal cantiere.", 0,
                    if (mods.engine == "stock") "MONTATO" else "", mods.copy().also { it.engine = "stock"; it.engineCount = max(1, m.engines); if (mods.engine != "stock") { it.unlocked = false; it.engineWear = 0f } }, "motor", action = null))
                for ((e, n) in c.setupsFor(m)) {
                    val fitted = mods.engine == e.id && mods.engineCount == n
                    list.add(Item((if (n > 1) "2 × " else "") + e.title, if (e.inboard) "ENTROBORDO DIESEL" else "FUORIBORDO ${e.hp * n} CV",
                        "${e.hp} cv${if (n > 1) " ciascuno" else ""}, ${e.kg.roundToInt()} kg${if (n > 1) " ciascuno" else ""}, affidabilità ${e.reliability}. Ritiriamo il tuo motore.",
                        c.enginePrice(m, mods, e, n), if (fitted) "MONTATO" else "", mods.copy().also { it.engine = e.id; it.engineCount = n; if (!fitted) { it.engineWear = 0f; it.unlocked = false } }, "motor") {
                        WorkshopShop.buyEngine(m.id, e, n, wallet) })
                }
                list
            }
            else -> {
                val catId = when (cat) { 2 -> "custom"; 4 -> "performance"; else -> "extras" }
                c.inCat(catId).filter { c.optionFits(it, m, mods) && (cat != 4 || (it.group != "prop" && it.id !in setOf("ecu", "jack_plate", "exhaust"))) }.map { o ->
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
        Workshop.engineFrameH = (stage.height() / H).coerceIn(0.30f, 0.8f)
        // One soft scanning pass, over the scene but underneath the interface.
        val clock = System.nanoTime()
        if (scanMode != (cat == 3)) { scanMode = cat == 3; scanStart = clock }
        val scan = (clock - scanStart) / 650_000_000f
        if (scanStart != 0L && scan in 0f..1f) {
            val yScan = H * (scan * 1.4f - 0.2f)
            val band = H * 0.18f
            ink.fill.style = Paint.Style.FILL
            ink.fill.color = Color.argb((sin(scan * PI.toFloat()) * 42f).toInt(), 220, 239, 255)
            c.drawRect(0f, 0f, W, H, ink.fill)
            ink.fill.alpha = 255
            ink.fill.shader = LinearGradient(0f, yScan - band, 0f, yScan + band,
                intArrayOf(Color.TRANSPARENT, Color.argb(135, 231, 248, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawRect(0f, max(0f, yScan - band), W, min(H, yScan + band), ink.fill)
            ink.fill.shader = null
            ink.fill.alpha = 255
        }

        // ---- the title and the wallet
        ink.text.setShadowLayer(6 * dp, 0f, 2 * dp, Color.argb(140, 0, 0, 0))
        if (gui.iconButton(m + 22 * dp, m + 22 * dp, 20 * dp, "back")) { Audio.ui(); back() }
        ink.label(if (cat == 3) "OFFICINA / MOTORI" else (site?.name ?: "Officina").uppercase(), m + 52 * dp, m + 22 * dp, 20f, Theme.TEXT, face = Theme.black, spacing = 0.06f)
        ink.label(if (cat == 3) "CONFIGURAZIONE PROPULSIONE" else "OFFICINA NAUTICA · ${(site?.special ?: "").uppercase()}", m + 53 * dp, m + 38 * dp, 9f, Theme.YELLOW, face = Theme.condensedBold, spacing = 0.2f)
        ink.text.clearShadowLayer()
        ink.coinPill(W - m, m + 6 * dp, 34 * dp, Jobs.money())

        // ---- the categories
        var tx = m
        val engineMode = cat == 3
        val shownCats = if (engineMode) engineCats else cats
        for ((i, ct) in shownCats.withIndex()) {
            val tw = (panel.left - m - (shownCats.size - 1) * 6 * dp - 8 * dp) / shownCats.size
            val r = RectF(tx, tabsTop, tx + tw, tabsTop + tabsH)
            if (r.right > panel.left - 8 * dp) break
            val on = i == (if (engineMode) engineTab else cat)
            ink.panel(r, tabsH / 2, if (on) ct.color else Theme.EDGE, if (on) Color.argb(240, Color.red(ct.color) / 3, Color.green(ct.color) / 3, Color.blue(ct.color) / 3 + 20) else Color.argb(205, 16, 40, 70), Color.argb(220, 8, 22, 42))
            val labelSize = if (tw < 72 * dp) 8f else 10f
            val showIcon = tw > ink.width(ct.label, labelSize, Theme.condensedBold, 0.04f) + tabsH + 7 * dp
            if (showIcon) ink.ringBadge(r.left + tabsH / 2, r.centerY(), tabsH / 2 - 5 * dp, ct.color, ct.icon)
            ink.label(ct.label, if (showIcon) r.left + tabsH + 2 * dp else r.centerX(), r.centerY() + 4 * dp, labelSize, if (on) Theme.TEXT else Theme.TEXT_DIM, if (showIcon) Paint.Align.LEFT else Paint.Align.CENTER, Theme.condensedBold, 0.04f)
            if (gui.tapped(r) && !on && unlockStarted == 0L) {
                if (engineMode) engineTab = i else { cat = i; engineTab = 0 }
                Workshop.enginePropSeated = false; sel = if (cat == 3 && engineTab <= 1) -1 else 0; listScroll = 0f; pickColor = -1; Audio.ui()
            }
            tx = r.right + 6 * dp
        }

        Workshop.engineView = if (cat == 3) engineTab else -1
        val list = items(model, mods)
        if (sel < 0 && cat == 3 && engineTab <= 1) {
            sel = list.indexOfFirst { it.state == "MONTATO" }.coerceAtLeast(0)
            listScroll = -sel * 146 * dp
        }
        sel = sel.coerceIn(0, max(0, list.size - 1))
        val it = list.getOrNull(sel)
        // the camera: free round the whole boat while you repair or browse the extras; a fixed close-up of the part the
        // job is about in the other categories (no orbit there: the shot is the point)
        // the camera: a shot of the part the job is about (the bottom for the antifouling, the bow quarter for the number,
        // the stern quarter for the name...), the whole boat while you repair or look at the extras; you can always turn it
        Controls.wsPart = when {
            cat == 0 || cat == 5 || it == null -> "overview"
            cat == 1 -> when (it.paint) { "antifouling" -> "bottom"; "number" -> "number"; "name" -> "name"; "deck" -> "deck"; else -> "paint" }
            else -> it.part
        }
        Controls.wsPreview = if (cat == 3 && engineTab == 3) null else it?.preview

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
            ink.panel(r, 14 * dp, if (on) (if (cat == 3) engineCats[engineTab].color else cats[cat].color) else Theme.EDGE,
                if (cat == 3) Color.argb(225, 30, 32, 36) else if (on) Theme.GLASS_HI else Color.argb(215, 16, 40, 70),
                if (cat == 3) Color.argb(235, 8, 9, 12) else Color.argb(225, 8, 22, 42))
            val thumb = if (cat == 3 && engineTab == 0) thumbnail(e.preview, model) else null
            val thumbW = if (thumb != null) min(49 * dp, r.height() * 0.8f) else 0f
            if (thumb != null) {
                ink.fill.alpha = 255
                c.drawBitmap(thumb, null, RectF(r.right - thumbW - 1 * dp, r.centerY() - thumbW / 2, r.right - dp, r.centerY() + thumbW / 2), ink.fill)
            }
            var fs = 12f; while (fs > 8.5f && ink.width(e.title, fs) > cw - 20 * dp - thumbW) fs -= 0.5f
            ink.label(e.kicker.take(22), x + 10 * dp, r.top + 17 * dp, 7.5f, Theme.TEXT_FAINT, face = Theme.condensedBold, spacing = 0.12f)
            ink.label(if (thumb == null) e.title else e.title.take(17), x + 10 * dp, r.top + 35 * dp, fs, Theme.TEXT)
            val tag = if (cat == 0 && e.price <= 0) "A POSTO" else if (e.state.isNotEmpty() && (e.price <= 0 || e.state == "MONTATO")) e.state else if (e.price > 0) euro(e.price) else e.state.ifEmpty { "—" }
            ink.label(tag, x + 10 * dp, r.bottom - 11 * dp, 11f, if (e.state == "MONTATO" || e.state.startsWith("LIV") || (cat == 0 && e.price <= 0)) Theme.TEAL else Theme.YELLOW, face = Theme.condensedBold)
            val hit = RectF(max(r.left, lr.left), r.top, min(r.right, lr.right), r.bottom)
            if (unlockStarted == 0L && hit.width() > 8 * dp && gui.tapped(hit) && !on) { sel = i; if (cat == 3 && engineTab == 1) Workshop.enginePropSeated = false; Controls.dealerSpin = 0f; Audio.ui() }
        }
        ink.fill.style = Paint.Style.FILL; ink.fill.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        ink.fill.shader = LinearGradient(lr.left, 0f, lr.left + 22 * dp, 0f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(lr.left, lr.top - 1, lr.left + 22 * dp, lr.bottom + 1, ink.fill)
        ink.fill.shader = null; ink.fill.xfermode = null
        c.restoreToCount(sv)

        // ---- the card
        ink.panel(panel, 20 * dp, if (cat == 3) Color.LTGRAY else Theme.EDGE,
            if (cat == 3) Color.argb(235, 24, 26, 29) else Color.argb(232, 16, 40, 70),
            if (cat == 3) Color.argb(245, 7, 8, 10) else Color.argb(236, 8, 22, 42))
        val u = (panel.height() / (356 * dp)).coerceIn(0.7f, 1.15f)
        val px = panel.left + 16 * dp; val pw = panel.width() - 32 * dp
        var y = panel.top + 24 * dp * u
        ink.label("LA TUA BARCA · ${model.name.uppercase()}", px, y, 8.5f, Theme.TEAL, face = Theme.condensedBold, spacing = 0.16f)
        y += 22 * dp * u
        if (it == null) { ink.label("Niente da fare qui per questa barca.", px, y, 12f, Theme.TEXT_DIM, face = Theme.condensed); return }
        // the price: top right, on the title's line (never under the stats or a picker)
        val priceTxt = if (it.price <= 0) (if (cat == 0) "A POSTO" else "—") else euro(it.price)
        val priceW = ink.width(priceTxt, 18f, Theme.black)
        ink.label(priceTxt, px + pw, y, 18f, if (it.price <= 0) Theme.TEAL else Theme.YELLOW, Paint.Align.RIGHT, Theme.black)
        var ns = 19f; while (ns > 12f && ink.width(it.title, ns, Theme.black) > pw - priceW - 10 * dp) ns -= 0.5f
        ink.label(it.title, px, y, ns, Theme.TEXT, face = Theme.black)
        y += 15 * dp * u
        ink.label(it.kicker, px, y, 8.5f, cats[cat].color, face = Theme.condensedBold, spacing = 0.16f)
        y += 15 * dp * u
        // the blurb on two lines
        for (line in wrap(it.blurb, pw, 10f).take(2)) { ink.label(line, px, y, 10f, Theme.TEXT_DIM, face = Theme.condensed); y += 13 * dp * u }
        y += 6 * dp * u
        val bh = 44 * dp * min(1f, u + 0.1f)
        val btn = RectF(px, panel.bottom - 14 * dp - bh, px + pw, panel.bottom - 14 * dp)
        val bottomOfStats = btn.top - 20 * dp
        if (cat == 1) y = paintPicker(c, it, px, pw, y, bottomOfStats, u)
        // the numbers: now -> after
        val now = WorkshopCatalog.stats(model, mods)
        val after = it.preview?.let { pv -> WorkshopCatalog.stats(model, pv) } ?: now
        y = statBars(c, now, after, px, pw, y, bottomOfStats, u, a)
        // the price and the button
        if (unlockStarted != 0L) { drawUnlock(c, stage); return }
        val canPay = Jobs.cents >= it.price * 100L
        if (it.state.isNotEmpty()) ink.label(it.state, px + pw, btn.top - 8 * dp, 9f, Theme.TEAL, Paint.Align.RIGHT, Theme.condensedBold, 0.14f)
        val nothing = it.action == null || it.state == "MONTATO" || (it.price <= 0 && cat != 3) || (cat == 0 && (it.state == "OK" || it.state == "100%"))
        when {
            it.action == null && cat == 3 && engineTab == 0 && mods.engine != "stock" -> if (gui.button(btn, "RIMONTA L'ORIGINALE", 1, "engine", "gratis")) {
                Audio.ui(); val nm = mods.copy(); nm.engine = "stock"; nm.engineCount = max(1, model.engines); nm.unlocked = false; nm.engineWear = 0f; BoatGarage.setMods(model.id, nm); say("Motore originale rimontato") }
            nothing -> gui.button(btn, if (cat == 0) "TUTTO A POSTO" else if (it.state.isNotEmpty()) "GIÀ MONTATO" else "—", 0, "star")
            !canPay -> if (gui.button(btn, "SOLDI INSUFFICIENTI", 2, "shield", "Ti mancano " + euro(((it.price * 100L - Jobs.cents + 99) / 100).toInt()))) { Audio.ui(); say("Fai corse in taxi per guadagnare") }
            else -> if (gui.button(btn, if (cat == 0) "RIPARA" else if (cat == 1) "VERNICIA" else if (cat == 3 && engineTab == 3) "AVVIA SBLOCCO" else "MONTA", 1, "jobs", euro(it.price))) {
                Audio.ui()
                if (cat == 3 && engineTab == 3) {
                    unlockBoat = model.id; unlockEngine = mods.engine; unlockCount = mods.engineCount
                    unlockStep = 0; unlockMistakes = 0; unlockStarted = System.nanoTime()
                } else if (cat == 1 && it.paint == "name" && pendingName.isBlank()) askName() else confirm = it
            }
        }

        val ht = (System.nanoTime() - t0) / 1e9f
        val hintAge = if (cat == 3 && scanMode) (System.nanoTime() - scanStart) / 1e9f else ht
        if (hintAge < 6f) {
            val al = ((1f - ((hintAge - 4.5f) / 1.5f).coerceIn(0f, 1f)) * 200).toInt()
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
                    WorkshopShop.Result.OK -> { if (cat == 3 && engineTab == 1) Workshop.enginePropSeated = true; say("${cm.title}: fatto!"); Audio.event(Audio.EV_HORN, 0.6f); if (cm.paint == "name") pendingName = "" }
                    WorkshopShop.Result.NO_MONEY -> say("Soldi insufficienti")
                    WorkshopShop.Result.MAXED -> say("Già al massimo")
                    WorkshopShop.Result.NOT_FITTING -> say("Non si monta su questa barca")
                    WorkshopShop.Result.NOTHING_TO_DO -> say("Niente da cambiare")
                    null -> {}
                }
            }
        }
    }

    /** Timing challenges are fictional diagnostics; a miss increases wear, rather than describing real tuning. */
    private fun drawUnlock(c: Canvas, stage: RectF) {
        val w = min(stage.width() - 24 * dp, 320 * dp)
        val r = RectF(stage.centerX() - w / 2, stage.bottom - 110 * dp, stage.centerX() + w / 2, stage.bottom - 4 * dp)
        ink.panel(r, 12 * dp, Color.LTGRAY, Color.argb(245, 22, 24, 27), Color.BLACK)
        val labels = listOf("SINCRONIZZA", "CALIBRA", "VERIFICA")
        ink.label("${labels[unlockStep]}  ${unlockStep + 1}/3  ·  ERRORI $unlockMistakes", r.centerX(), r.top + 17 * dp, 10f, Color.WHITE, Paint.Align.CENTER)
        val bar = RectF(r.left + 12 * dp, r.top + 26 * dp, r.right - 12 * dp, r.top + 40 * dp)
        val t = ((System.nanoTime() - unlockStarted) / 1e9f * (0.65f + 0.18f * unlockStep)) % 2f
        val pos = if (t <= 1f) t else 2f - t
        val target = listOf(0.35f, 0.68f, 0.48f)[unlockStep]
        val half = 0.12f - unlockStep * 0.02f
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.DKGRAY; c.drawRect(bar, ink.fill)
        ink.fill.color = Color.rgb(45, 154, 98)
        c.drawRect(bar.left + (target - half) * bar.width(), bar.top, bar.left + (target + half) * bar.width(), bar.bottom, ink.fill)
        ink.fill.color = Color.WHITE
        val x = bar.left + pos * bar.width(); c.drawRect(x - 2 * dp, bar.top - 2 * dp, x + 2 * dp, bar.bottom + 2 * dp, ink.fill)
        if (gui.button(RectF(r.left + 12 * dp, r.top + 49 * dp, r.right - 12 * dp, r.bottom - 7 * dp), "BLOCCA NEL VERDE", 1)) {
            if (abs(pos - target) > half) unlockMistakes++
            Audio.ui(); unlockStep++
            if (unlockStep == 3) {
                val result = WorkshopShop.unlock(unlockBoat, unlockEngine, unlockCount, unlockMistakes, wallet)
                say(if (result != WorkshopShop.Result.OK) "Operazione annullata" else if (unlockMistakes == 0) "Sblocco riuscito" else "Sblocco fallito: motore usurato")
                unlockStarted = 0L
            } else unlockStarted = System.nanoTime()
        }
        host.invalidate()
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
    /** the boat's numbers, one row each: an icon, the name, the value (now -> after), and a thick bar of "how good"
     *  (a gain grows it in green, a loss shrinks it in red); the rows that the selected job changes come first */
    private fun statBars(c: Canvas, s0: WorkshopCatalog.Stats, s1: WorkshopCatalog.Stats, px: Float, pw: Float, y0: Float, maxY: Float, u: Float, a: Float): Float {
        fun acc(t: Float) = if (t < 0f) 0.05f else (1.05f - t / 9f).coerceIn(0.06f, 1f)
        class R(val label: String, val icon: String, val v0: Float, val v1: Float, val f0: Float, val f1: Float, val fmt: (Float) -> String, val higherBetter: Boolean)
        val rows = listOf(
            R("POTENZA", "engine", s0.hp.toFloat(), s1.hp.toFloat(), s0.hp / 450f, s1.hp / 450f, { "%.0f CV".format(it) }, true),
            R("VELOCITÀ MAX", "bolt", s0.topKmh, s1.topKmh, (s0.topKmh - 50f) / 170f, (s1.topKmh - 50f) / 170f, { "%.0f km/h".format(it) }, true),
            R("ACCELERAZIONE 0–50", "next", s0.t50, s1.t50, acc(s0.t50), acc(s1.t50), { if (it < 0f) "lenta" else "%.1f s".format(it) }, false),
            R("MANOVRABILITÀ", "boat", s0.handling, s1.handling, s0.handling / 100f, s1.handling / 100f, { "%.0f/100".format(it) }, true),
            R("SCAFO", "shield", s0.hullHp, s1.hullHp, s0.hullHp / 1300f, s1.hullHp / 1300f, { "%.0f".format(it) }, true),
            R("AFFIDABILITÀ", "star", s0.reliability, s1.reliability, s0.reliability / 100f, s1.reliability / 100f, { "%.0f/100".format(it) }, true),
            R("CONSUMO", "water", s0.fuelLh, s1.fuelLh, s0.fuelLh / 140f, s1.fuelLh / 140f, { "%.1f l/h".format(it) }, false),
            R("PESO", "box", s0.weightKg, s1.weightKg, s0.weightKg / 4500f, s1.weightKg / 4500f, { "%.0f kg".format(it) }, false),
            R("AUTONOMIA", "map", s0.rangeKm, s1.rangeKm, s0.rangeKm / 700f, s1.rangeKm / 700f, { "%.0f km".format(it) }, true),
            R("SERBATOIO", "pump", s0.tankL, s1.tankL, s0.tankL / 500f, s1.tankL / 500f, { "%.0f L".format(it) }, true),
            R("EFFICIENZA", "water", s0.rangeKm / max(1f, s0.tankL), s1.rangeKm / max(1f, s1.tankL), s0.rangeKm / max(1f, s0.tankL) / 6f, s1.rangeKm / max(1f, s1.tankL) / 6f, { "%.1f km/L".format(it) }, true),
        )
        fun changed(r: R) = abs(r.v1 - r.v0) > 1e-3f * max(1f, abs(r.v0))
        val order = if (cat == 3) rows.filter { it.label in setOf("POTENZA","VELOCITÀ MAX","ACCELERAZIONE 0–50","CONSUMO","EFFICIENZA","AFFIDABILITÀ") } else rows.sortedByDescending { if (changed(it)) 1 else 0 }
        val rowH = if (cat == 3) ((maxY - y0 - 2 * dp) / order.size).coerceIn(20 * dp, 31 * dp) else 31 * dp * u.coerceIn(0.85f, 1.05f)
        var y = y0 + 2 * dp
        for (r in order) {
            if (y + rowH > maxY) break
            val ch = changed(r)
            val gain = if (r.label == "ACCELERAZIONE 0–50") r.v1 >= 0f && (r.v0 < 0f || r.v1 < r.v0) else if (r.higherBetter) r.v1 > r.v0 else (r.v1 < r.v0 && r.v1 >= 0f)
            // the icon in a small round chip
            ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = Color.argb(60, 255, 255, 255)
            c.drawCircle(px + 11 * dp, y + 11 * dp, 11 * dp, ink.fill)
            ink.icon(r.icon, px + 11 * dp, y + 11 * dp, Color.WHITE, 0.55f)
            val tx = px + 28 * dp; val tw = pw - 28 * dp
            ink.label(r.label, tx, y + 9 * dp, 8.5f, Theme.TEXT_DIM, face = Theme.condensedBold, spacing = 0.12f)
            val txt = if (ch) "${r.fmt(r.v0)} → ${r.fmt(r.v1)}" else r.fmt(r.v0)
            ink.label(txt, tx + tw, y + 9 * dp, 11f, if (!ch) Theme.TEXT else if (gain) Theme.C_GREEN else Theme.RED, Paint.Align.RIGHT, Theme.condensedBold)
            val by = y + 15 * dp; val bh = 7 * dp
            val bar = RectF(tx, by, tx + tw, by + bh)
            ink.fill.color = Color.argb(55, 255, 255, 255); c.drawRoundRect(bar, bh / 2, bh / 2, ink.fill)
            val f0 = r.f0.coerceIn(0.03f, 1f) * ease(a * 1.2f); val f1 = r.f1.coerceIn(0.03f, 1f) * ease(a * 1.2f)
            val lo = min(f0, f1); val hi = max(f0, f1)
            ink.fill.shader = LinearGradient(tx, 0f, tx + tw, 0f, Theme.ACCENT_DK, Theme.ACCENT, Shader.TileMode.CLAMP)
            c.drawRoundRect(RectF(tx, by, tx + tw * (if (ch) lo else f0), by + bh), bh / 2, bh / 2, ink.fill); ink.fill.shader = null
            if (ch) { ink.fill.color = if (gain) Theme.C_GREEN else Theme.RED; c.drawRoundRect(RectF(tx + tw * lo - bh / 2, by, tx + tw * hi, by + bh), bh / 2, bh / 2, ink.fill) }
            y += rowH
        }
        return y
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

