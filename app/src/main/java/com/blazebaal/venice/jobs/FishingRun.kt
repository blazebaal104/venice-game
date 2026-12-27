// The fisherman's shift in the running game: starts and ends it, feeds core/Fishing the boat, the water and the real
// clock, passes on what the player does, turns its events into notices, sounds and money. What it looks like is
// render/FishingScene. The HUD calls the functions under "what the player does" from its own thread.
package com.blazebaal.venice.jobs

import android.content.res.AssetManager
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.Boat
import com.blazebaal.venice.core.FishData
import com.blazebaal.venice.core.Fishing
import com.blazebaal.venice.core.MarketVisit
import com.blazebaal.venice.core.Pescheria
import com.blazebaal.venice.core.Sounder
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import java.util.Calendar
import kotlin.math.abs

object FishingRun {
    val on get() = JobBook.active == JobBook.FISHER.id
    /** you are away from the wheel: no driving control works, the boat lies where it is and sways */
    val away get() = on && (f.away || visit.busy || f.gear.busy)
    /** a card or the receipt is up */
    val reading get() = f.phase == Fishing.Phase.CARD || visit.ashore || f.gear.step == com.blazebaal.venice.core.SetGear.Step.SORT
    /** the player's own look about while there is nothing to do but wait (rad): it goes back by itself once the finger is off */
    @Volatile var peekYaw = 0f; @Volatile var peekPitch = 0f; @Volatile var peeking = false
    /** moored at the Pescheria: the crate ashore, the scale, the receipt (core/FishMarket) */
    val visit = MarketVisit()
    /** the market is open now; you can moor there, or what is missing; you are on your way there, with the catch */
    @Volatile var open = false; private set
    @Volatile var canMoor = false; private set; @Volatile var moorHint = ""; private set
    @Volatile var toMarket = false; private set
    private var full = false; private var way = 0; private var soldAt = 0L; private var soldH = 12; private var soldD = 1
    /** the fish finder's picture, and where it reads the land from */
    val sounder = Sounder(); @Volatile var solid: ((Float, Float) -> Float)? = null
    private val f get() = JobBook.fishing
    /** what bait and ice took off the last sale */ @Volatile var lastSpent = 0f; private set
    private var saveT = 0f; private var clickT = 0f; private var clockT = 0f; private var hour = 12; private var month = 6; private var dow = 1
    /** the catch card: what was just landed and whether it is a record (shown while the phase is CARD) */
    @Volatile var card: Fishing.Catch? = null; @Volatile var cardRecord = false; @Volatile var cardFirst = false; @Volatile var cardAt = 0L
    /** the card's window for the fish (left, top, right, bottom as parts of the screen; null: no card), how the player turned
     *  it (rad) and how near; [cardDrawn]: the renderer has the real fish in it (else the HUD shows its picture) */
    @Volatile var cardPic: FloatArray? = null; @Volatile var cardYaw = 0f; @Volatile var cardPitch = 0f; @Volatile var cardZoom = 1f; @Volatile var cardDrawn = false
    /** the last thing heard and felt, and how many there have been: the HUD vibrates when [cueN] goes up */
    @Volatile var cueLast: Fishing.What? = null; private set
    @Volatile var cueN = 0; private set
    private var cues = 0
    /** for the scene: a bit for each Fishing.What since it last asked (GL thread) */
    fun takeCues(): Int { val c = cues; cues = 0; return c }

    // ---- what the player does (any thread)
    private enum class Ask { PREPARE, TAP, CHARGE, RELEASE, STRIKE, RETRIEVE, STOP, KEEP, FREE, MOOR, LEAVE, MARKET, NET, TRAP, HAUL, TUG, GOOD, ALL, SCOOP }
    private val asks = java.util.concurrent.ConcurrentLinkedQueue<Ask>()
    private fun ask(a: Ask) { if (on) asks.add(a) }
    /** "Prepara la canna" */
    fun prepare() = ask(Ask.PREPARE)
    /** a tap anywhere while you move: it hurries */
    fun tap() = ask(Ask.TAP)
    /** the finger down in STANCE; then [aim] with the drag; the finger up */
    fun charge() { aim = 0f; ask(Ask.CHARGE) }
    /** sideways, rad, + to the left, up to Fishing.AIM */
    @Volatile var aim = 0f
    fun release() = ask(Ask.RELEASE)
    /** the swipe up */
    fun strike() = ask(Ask.STRIKE)
    /** the bait back in for another cast */
    fun retrieve() = ask(Ask.RETRIEVE)
    /** the fight: REEL held; the rod left (+1) .. right (-1) */
    fun reel(held: Boolean) { f.reeling = held }
    /** the net: where the hoop is wanted, moved by a drag (parts of the reach along the boat and outwards), and up with it */
    fun net(dx: Float, dy: Float) {
        // the hoop goes the way the finger goes in the picture, whichever side it is taken from
        val l = f.landing; val c = kotlin.math.cos(view); val s = kotlin.math.sin(view)
        l.aimX = (l.aimX + s * dx + c * dy).coerceIn(-0.95f, 0.95f); l.aimO = (l.aimO + (-c * dx + s * dy) * f.side).coerceIn(0f, 1f)
    }
    /** which way the picture looks, in the boat's frame (rad) */
    @Volatile var view = 0f
    fun scoop() = ask(Ask.SCOOP)
    fun rod(k: Float) { f.rodWant = k.coerceIn(-1f, 1f) }
    /** "Smetti di pescare" */
    fun quit() = ask(Ask.STOP)
    /** the card: "Tieni", "Rilascia" */
    fun keep() = ask(Ask.KEEP)
    fun letGo() = ask(Ask.FREE)
    /** "Ormeggia" at the Pescheria; the receipt read; "Vai al mercato" and back to the shoals */
    fun moor() = ask(Ask.MOOR)
    fun leave() = ask(Ask.LEAVE)
    fun market() = ask(Ask.MARKET)

    /** the nets and traps: the net out (and its end), a trap down, what is near taken up, one pull, what is kept */
    val gear get() = f.gear; @Volatile var nearGear: com.blazebaal.venice.core.SetGear.Kind? = null; private set
    fun net() = ask(Ask.NET); fun trap() = ask(Ask.TRAP); fun haul() = ask(Ask.HAUL); fun tug() = ask(Ask.TUG); fun sort(all: Boolean) = ask(if (all) Ask.ALL else Ask.GOOD)
    private val gv = ArrayList<com.blazebaal.venice.core.SetGear.Ev>()
    private fun depth(x: Float, y: Float) = solid?.let { com.blazebaal.venice.core.Sounder.bottom(x, y, it) } ?: 3f
    /** a net needs open water about it: across a canal it would only catch boats */
    private fun wide(x: Float, y: Float): Boolean { val s = solid ?: return true; for (i in 0 until 8) { val a = i * 0.7854f; if (s(x + kotlin.math.cos(a) * 14f, y + kotlin.math.sin(a) * 14f) > 0.5f) return false }; return true }
    private fun still(v: Float): Boolean { if (abs(v) < 1.2f) return true; Events.post("FERMA LA BARCA", Events.WARN, "prima di alzarti dal timone", cooldownMs = 0); return false }
    private fun gears(dt: Float, x: Float, y: Float, h: Float, v: Float, amp: Float) {
        val g = f.gear; g.nets = if (f.gearLv >= 3) 2 else 1; g.traps = 2 + f.gearLv; g.metres = 36f + 6f * f.gearLv
        if (!g.busy) { val e = com.blazebaal.venice.core.FishDeck.side(com.blazebaal.venice.core.BoatGarage.active); g.railX = com.blazebaal.venice.core.FishDeck.of(com.blazebaal.venice.core.BoatGarage.active).sx; g.railY = e[0] }
        g.update(dt, x, y, h, abs(v), System.currentTimeMillis(), gv); nearGear = if (g.busy || g.laying) null else g.near(x, y)?.kind
        for (i in gv.indices) when (val e = gv[i]) {
            is com.blazebaal.venice.core.SetGear.Ev.Info -> { Events.post(e.t.uppercase(), if (e.good) Events.GOOD else Events.WARN, cooldownMs = 0); save() }
            is com.blazebaal.venice.core.SetGear.Ev.Out -> Audio.event(Audio.EV_SLAP, 0.45f, x, y)
            com.blazebaal.venice.core.SetGear.Ev.Pull -> { Audio.event(Audio.EV_ROPE, 0.55f, x, y); cueLast = Fishing.What.GRIP; cueN++ }
            com.blazebaal.venice.core.SetGear.Ev.Splash -> { Audio.event(Audio.EV_SPLASH, 0.4f, x, y); splashAt = true }
            com.blazebaal.venice.core.SetGear.Ev.Grip -> Audio.event(Audio.EV_GRIP, 0.8f, x, y)
            is com.blazebaal.venice.core.SetGear.Ev.Kept -> { Audio.event(Audio.EV_ICE, 1f, x, y); Events.post(if (e.n == 0) "NIENTE DA TENERE" else "IN GHIACCIAIA: ${com.blazebaal.venice.core.Italian.count(e.n, "pesce", "pesci")}", if (e.n == 0) Events.INFO else Events.GOOD, "${kg(e.kg)} kg" + (if (e.freed > 0) " · ${e.freed} ributtati in acqua" else ""), cooldownMs = 0); save() }
            com.blazebaal.venice.core.SetGear.Ev.Torn -> { Audio.event(Audio.EV_SCRAPE, 0.8f, x, y); Events.post("HAI STRAPPATO LA TUA RETE", Events.WARN, "passaci largo: prende meno e va rammendata", cooldownMs = 0) }
        }
        gv.clear()
    }
    /** something fell in beside the boat: for the scene */ @Volatile var splashAt = false
    private fun sorted(all: Boolean) {
        val g = f.gear; if (g.step != com.blazebaal.venice.core.SetGear.Step.SORT) return; val junk = g.rubbish(); val torn = 1f - (g.piece?.whole ?: 1f)
        f.stock(g.sort(all, f.holdCap - f.holdKg, gv))
        if (junk > 0) { f.rubbish(junk); Jobs.credit(junk * FishData.junkEur); Events.post("LAGUNA PIÙ PULITA  +€ ${(junk * FishData.junkEur).toInt()}", Events.GOOD, "${f.cleaned} rifiuti raccolti finora", cooldownMs = 0) }
        if (torn > 0.05f) { f.spent += torn * 20f; toni("Quella rete va rammendata. Lo spago te lo segno sul conto.") }
    }

    private val ev = ArrayList<Fishing.Ev>()
    /** what went wrong in the HUD (its own thread): the next tick ends the shift with it */
    @Volatile var hudFault: Throwable? = null
    /** once a frame on the GL thread; [t], [amp]: the water's time and height */
    fun tick(dt: Float, x: Float, y: Float, h: Float, v: Float, t: Float, amp: Float, ctx: android.content.Context) {
        if (FishData.loaded) f.seen(System.currentTimeMillis())          // the fish ages only while you play
        if (!on) {
            GameState.fishPhase = -1; asks.clear(); hudFault = null
            // the game was closed in the middle of a shift: it goes on where the boat lies, the catch still on ice
            if (again && FishData.loaded && GameState.booted && JobBook.active == null) { again = false; start(ctx.assets, 0.0, 0.0, x, y, ctx); Events.post("TURNO DI PESCA RIPRESO", Events.GOOD, if (f.hold.isEmpty()) "" else "in ghiacciaia ${kg(f.holdKg)} kg", cooldownMs = 0) }
            return
        }
        hudFault?.let { hudFault = null; throw it }
        clockT -= dt
        if (clockT <= 0f) { val w = com.blazebaal.venice.live.Weather; f.mood = com.blazebaal.venice.core.Tide.mood(System.currentTimeMillis(), w.rainIntensity(), w.windKmh); clockT = 5f; val c = Calendar.getInstance(); hour = c.get(Calendar.HOUR_OF_DAY); month = c.get(Calendar.MONTH) + 1; dow = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1; if (com.blazebaal.venice.SelfTest.on) { hour = 10; dow = 3 } }          // 1 Monday .. 7 Sunday
        ev.clear()
        val rialto = FishData.markets.first(); val m = FishData.marketAt(x, y); open = rialto.isOpen(dow, hour)
        while (true) when (asks.poll() ?: break) {
            Ask.PREPARE -> if (!gear.busy && !gear.laying) f.prepare(ev); Ask.TAP -> if (visit.busy) visit.hasten() else f.hasten(); Ask.CHARGE -> f.charge(); Ask.RELEASE -> { f.aim = aim; f.release(h, ev) }; Ask.STRIKE -> f.strike(ev)
            Ask.RETRIEVE -> f.retrieve(); Ask.STOP -> f.stop(ev); Ask.KEEP -> if (f.keep(ev)) Events.post("IN GHIACCIAIA", Events.GOOD, "${kg(f.holdKg)} / ${f.holdCap.toInt()} kg", cooldownMs = 0)
            Ask.FREE -> f.letGo()
            Ask.MOOR -> if (!f.away && !gear.busy && !gear.laying && !visit.busy && open && f.hold.isNotEmpty()) {
                // the price is made now, at this hour: what the receipt says is what is paid
                soldAt = System.currentTimeMillis(); soldH = hour; soldD = dow; lastSpent = 0f; f.inspect(ev)
                if (visit.moor(x, y, h, v, com.blazebaal.venice.core.BoatGarage.active, f.weigh(rialto, soldAt))) GameState.clearWaypoint()
            }
            Ask.LEAVE -> visit.leave()
            Ask.NET -> if (gear.laying) gear.endNet(System.currentTimeMillis(), gv) else if (!away) { if (m != null || !wide(x, y)) Events.post("QUI È TROPPO STRETTO", Events.WARN, "la rete va calata in laguna aperta", cooldownMs = 0) else if (gear.lay(x, y, gv)) Events.post("RETE IN ACQUA", Events.INFO, "vai avanti piano, si stende dietro di te", cooldownMs = 0) }
            Ask.TRAP -> if (!away && !gear.laying && still(v)) { if (m != null) Events.post("NON AL MERCATO", Events.WARN, "cala la nassa sul bordo di un canale", cooldownMs = 0) else gear.drop(x, y, h, depth(x, y)) }
            Ask.HAUL -> if (!away && !gear.laying && still(v)) { if (f.holdKg >= f.holdCap - 0.05f) Events.post("GHIACCIAIA PIENA", Events.WARN, "vendi prima il pescato", cooldownMs = 0) else gear.haul(x, y, h, depth(x, y), System.currentTimeMillis(), hour, month, f.zones.nearest(x, y)?.ground) }
            Ask.SCOOP -> f.landing.lift(); Ask.TUG -> gear.tug(); Ask.GOOD -> sorted(false); Ask.ALL -> sorted(true)
            Ask.MARKET -> if (!f.away && !visit.busy) { toMarket = !toMarket; full = true }
        }
        if (f.phase == Fishing.Phase.CHARGE) f.aim = aim.coerceIn(-Fishing.AIM, Fishing.AIM)
        f.update(dt, x, y, h, v, hour, month, ev, t, amp); talk(dt); gears(dt, x, y, h, v, amp)
        moorHint = if (m == null || visit.busy || f.hold.isEmpty() || !open) "" else visit.missing(x, y, h, v); canMoor = m != null && open && !visit.busy && !f.away && f.hold.isNotEmpty() && moorHint.isEmpty()
        if (visit.update(dt) { market(it, x, y) }) {
            val eur = f.sell(rialto, soldD, soldH, soldAt, ev); if (eur > 0f) { Jobs.credit(eur); JobStats.task("pesca", eur) }
            toMarket = false; full = false
        }
        if (f.finderLv > 0) solid?.let { sounder.update(dt, x, y, f.zones, f.finderLv, it) }
        // the ice box nearly full: the way to the market, once; the player may turn it down
        if (!f.away && !visit.busy) {
            if (f.nearlyFull && !full) { full = true; if (open) toMarket = true; Events.post("GHIACCIAIA QUASI PIENA", Events.INFO, if (open) "porta il pescato a Rialto" else "la Pescheria apre alle ${rialto.open}", cooldownMs = 0) }
            if (f.hold.isEmpty()) toMarket = false
            val want = if (toMarket) 2 else 1
            if (want != way) { way = want; if (toMarket) { val p = Pescheria.point(); GameState.jobWaypoint(p.cx, p.cy, "Pescheria di Rialto") } else goto(x, y) }
        }
        GameState.fishMarket = m?.name ?: ""; GameState.fishMarketOpen = m?.isOpen(dow, hour) == true
        // the ratchet while winding in, the drag's faster clicks when the fish takes line
        if (f.phase == Fishing.Phase.FIGHT && (f.reeling || f.fight.drag)) { clickT -= dt; if (clickT <= 0f) { clickT = if (f.reeling) 0.11f else 0.055f; Audio.event(Audio.EV_REEL, 0.6f + 0.4f * f.fight.gauge.coerceIn(0f, 1f), x, y) } }
        GameState.fishPhase = f.phase.ordinal
        GameState.fishZone = f.zone?.ground?.name ?: ""
        for (i in ev.indices) when (val e = ev[i]) {
            is Fishing.Ev.Info -> Events.post(e.text.uppercase(), if (e.good) Events.GOOD else Events.WARN, cooldownMs = 0)
            is Fishing.Ev.Lost -> Events.post("PERSO!", Events.WARN, e.why, cooldownMs = 0)
            is Fishing.Ev.Landed -> { card = e.c; cardRecord = e.record; cardFirst = e.first; cardAt = System.currentTimeMillis(); save() }
            is Fishing.Ev.Moved -> if (!f.away && !toMarket && f.zone == null && (!GameState.hasWaypoint() || GameState.wpJob && f.zones.list.none { it.ground.name == GameState.wpName })) goto(x, y)
            is Fishing.Ev.Sold -> { lastSpent = e.spent; Events.post("VENDUTO: € ${String.format("%.2f", e.eur).replace('.', ',')}", Events.GOOD, "${com.blazebaal.venice.core.Italian.count(e.n, "pesce", "pesci")} · ${e.market}${if (e.spent >= 0.5f) " · tolti € ${String.format("%.2f", e.spent).replace('.', ',')} di esca e ghiaccio" else ""}", cooldownMs = 0); save() }
            is Fishing.Ev.Fined -> { Jobs.fine(e.eur); Events.post("CONTROLLO: MULTA DI € ${e.eur.toInt()}", Events.WARN, "${com.blazebaal.venice.core.Italian.count(e.n, "pesce", "pesci")} che non potevi tenere", cooldownMs = 0); toni("Te l'avevo detto: quelli si ributtano. Costa meno.") }
            is Fishing.Ev.Ashore -> { Jobs.credit(e.eur); Events.post("LAGUNA PIÙ PULITA  +€ ${e.eur.toInt()}", Events.GOOD, "${e.name}: ${f.cleaned} rifiuti raccolti finora", cooldownMs = 0) }
            is Fishing.Ev.Cue -> {
                cues = cues or (1 shl e.kind.ordinal); cueLast = e.kind; cueN++
                when (e.kind) {
                    Fishing.What.WHIP -> Audio.event(Audio.EV_ROPE, 0.7f, x, y)
                    Fishing.What.PLOP -> Audio.event(Audio.EV_SPLASH, 0.25f, f.floatX, f.floatY)
                    Fishing.What.BITE -> Audio.event(Audio.EV_SPLASH, 0.45f, f.floatX, f.floatY)
                    Fishing.What.SPLASH -> Audio.event(Audio.EV_SLAP, 0.6f, f.floatX, f.floatY)
                    Fishing.What.SNAP -> Audio.event(Audio.EV_SCRAPE, 0.8f, x, y)
                    Fishing.What.GRIP -> Audio.event(Audio.EV_GRIP, 0.8f, x, y)
                    Fishing.What.BAIL -> Audio.event(Audio.EV_BAIL, 0.8f, x, y)
                    Fishing.What.ICE -> Audio.event(Audio.EV_ICE, 1f, x, y)
                    Fishing.What.RELEASE -> Audio.event(Audio.EV_SPLASH, 0.5f, x, y)
                    Fishing.What.NET -> Audio.event(Audio.EV_SPLASH, 0.6f, x, y)
                    else -> {}
                }
            }
        }
        saveT -= dt; if (saveT <= 0f) { saveT = 20f; save() }
    }
    private fun market(c: MarketVisit.Cue, x: Float, y: Float) = when (c) {
        MarketVisit.Cue.DOCK -> Audio.event(Audio.EV_DOCK, 1f, x, y)
        MarketVisit.Cue.BUMP -> { Audio.event(Audio.EV_DOCK, 1f, x, y); Audio.event(Audio.EV_SCRAPE, 0.7f, x, y); Events.post("ORMEGGIO BRUSCO", Events.WARN, "entra piano e parallelo al pontile", cooldownMs = 0) }
        MarketVisit.Cue.STEP -> Audio.event(Audio.EV_DOCK, 0.35f, x, y)
        MarketVisit.Cue.CRATE -> Audio.event(Audio.EV_GRIP, 1f, x, y)
        MarketVisit.Cue.PAN -> Audio.event(Audio.EV_ICE, 0.7f, x, y)
        MarketVisit.Cue.TOTAL -> Audio.ui()
        MarketVisit.Cue.DEPART -> Audio.event(Audio.EV_DEPART, 1f, x, y)
    }
    // ---- Toni, who has fished here for forty years: he explains it the first time, afterwards he says what the water does
    private val words = ArrayDeque<String>(); private var wordT = 0f; private var saidLast = ""
    private fun toni(t: String) { words.addLast(t) }
    private fun talk(dt: Float) { wordT -= dt; if (wordT > 0f || visit.busy) return; val t = words.removeFirstOrNull() ?: return; wordT = 2.6f + t.length * 0.055f; Events.post(t, android.graphics.Color.WHITE, "Toni", cooldownMs = 0, life = 2400L + t.length * 52L, speech = true) }
    private fun greet(x: Float, y: Float) {
        words.clear(); wordT = 2.5f
        if (f.landed == 0 && f.prepared == 0) { for (t in FIRST) toni(t); return }
        val now = System.currentTimeMillis(); val z = f.zones.nearest(x, y)?.ground; val best = z?.weights?.maxByOrNull { (id, w) -> w * FishData.sp(id).activity(hour, month) }?.let { FishData.sp(it.first) }
        val l = ArrayList<String>(); when (com.blazebaal.venice.core.Tide.word(now)) { "crescente" -> { l.add("Acqua che cresce: entrano dal mare, stai sui canali."); l.add("La marea sale. Buona ora, vai.") }; "calante" -> { l.add("Acqua che cala: si raccolgono dove è fondo."); l.add("Cala la marea, il pesce si muove.") }; else -> { l.add("Acqua stanca, ci vuole pazienza."); l.add("La marea è ferma. Tra un po' riparte, e anche loro.") } }
        if (best != null) { l.add("Da quelle parti adesso gira ${best.it.substringBefore(" (").lowercase()}."); l.add("Io a quest'ora proverei per ${best.it.substringBefore(" (").lowercase()}, ${z.name.lowercase().let { if (it.startsWith("laguna")) "in $it" else it }}.") }
        if (f.hold.isNotEmpty()) l.add("Hai ancora roba in ghiaccio. Non farla invecchiare."); if (com.blazebaal.venice.live.Weather.rainIntensity() > 0.1f) l.add("Piove? Meglio, non ti vedono.")
        toni(l.filter { it != saidLast }.random().also { saidLast = it })
    }
    private val FIRST = listOf("Ciao, sono Toni. Quarant'anni di laguna. Oggi la barca la porti tu, io ti parlo per radio.", "Segui la rotta. Dove vedi cerchi sull'acqua e gabbiani bassi, là sotto c'è pesce. Lì ti fermi.", "Prepari la canna, tieni premuto per caricare il lancio e lasci andare. Quando il galleggiante va giù, dito in su, svelto.", "I piccoli si ributtano, l'anguilla sempre. Il resto in ghiaccio, e poi a Rialto prima che chiudano.")
    /** a shift was going on when the game was closed */
    @Volatile private var again = false
    private fun kg(k: Float) = String.format(java.util.Locale.ITALY, "%.1f", k)
    private var held = false; private var hx = 0f; private var hy = 0f; private var hh = 0f
    /** the boat stays where you got up, and still rises and rolls with the waves */
    fun hold(b: Boat) {
        if (!away) { held = false; return }
        if (visit.busy) { held = false; b.x = visit.bx; b.y = visit.by; b.heading = visit.bh; b.surge = 0f; b.sway = 0f; b.yawRate = 0f; return }
        if (gear.busy) { held = false; b.x = gear.bx; b.y = gear.by; b.heading = gear.bh; b.surge = 0f; b.sway = 0f; b.yawRate = 0f; return }
        if (!held) { held = true; hx = b.x; hy = b.y; hh = b.heading }
        b.x = hx; b.y = hy; b.heading = hh; b.surge = 0f; b.sway = 0f; b.yawRate = 0f
    }
    private fun goto(x: Float, y: Float) { f.zones.nearest(x, y)?.let { GameState.jobWaypoint(it.x, it.y, it.ground.name) } }

    /** the fish, the zones, your records: read once when the game opens (the diary can be read before any shift) */
    @Synchronized fun load(assets: AssetManager, lat0: Double, lon0: Double, ctx: android.content.Context) {
        if (FishData.loaded) return
        FishData.parse(assets.open("jobs/fishing.txt").bufferedReader().readText(), lat0, lon0)
        JobBook.loadFishing(ctx)
        val at = prefs(ctx).getLong("fish_shift", 0L); again = at > 0L && System.currentTimeMillis() - at < 12 * 3_600_000L
    }
    fun start(assets: AssetManager, lat0: Double, lon0: Double, x: Float, y: Float, ctx: android.content.Context) {
        load(assets, lat0, lon0, ctx)
        asks.clear(); cues = 0; held = false; visit.abort(); toMarket = false; full = false; way = 1; clockT = 0f; f.zones.open(x, y)
        JobBook.active = JobBook.FISHER.id; again = false; prefs(ctx).edit().putLong("fish_shift", System.currentTimeMillis()).apply()
        goto(x, y); greet(x, y)
        Events.post("TURNO DI PESCA INIZIATO", Events.GOOD, f.zones.nearest(x, y)?.let { "zona più vicina: ${it.ground.name}" } ?: "", cooldownMs = 0)
    }
    fun stop(ctx: android.content.Context) {
        if (!on) return
        visit.abort(); canMoor = false; toMarket = false; f.abort(); JobBook.active = null; GameState.fishPhase = -1; card = null; held = false
        words.clear(); prefs(ctx).edit().remove("fish_shift").apply(); save(); GameState.clearWaypoint()
    }
    /** the boat sinks, or is put somewhere else, while you are up from the wheel: back at it, nothing lost from the ice */
    fun wreck() { if (away) { visit.abort(); f.drop(); gear.abort(); held = false; asks.clear() } }
    private fun save() { JobBook.save() }
    private fun prefs(c: android.content.Context) = c.getSharedPreferences("venice", android.content.Context.MODE_PRIVATE)
}
