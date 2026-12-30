// What the banner at the top says at every step of every job: one shape for all of them (ui/JobBannerView draws it).
package com.blazebaal.venice.jobs

import com.blazebaal.venice.ui.GameState

class Banner(val icon: String, val color: Int, val job: String, val instruction: String, val place: String,
             /** the way is shown (arrow and distance in their own slot) */ val way: Boolean,
             /** 0..1, NaN none: health, how full the arrest is, the hold */ val meter: Float = Float.NaN, val meterText: String = "", val meterGood: Boolean = true,
             /** small, right of the job's name: the clock, the stars */ val side: String = "")

object Banners {
    val colors = mapOf("taxi" to 0xFFFFC72C.toInt(), "pesca" to 0xFF5ADCEB.toInt(), "merci" to 0xFFFFA24A.toInt(), "ambulanza" to 0xFFFF7A5C.toInt(), "polizia" to 0xFF7FB0FF.toInt(), "traghetto" to 0xFFE9D9A8.toInt())
    val icons = mapOf("taxi" to "jobs", "pesca" to "fish", "merci" to "box", "ambulanza" to "plus", "polizia" to "target", "traghetto" to "person")
    private fun clock(s: Float) = (if (s < 0f) "+" else "") + String.format(java.util.Locale.ROOT, "%d:%02d", (kotlin.math.abs(s) / 60).toInt(), (kotlin.math.abs(s) % 60).toInt())

    fun now(): Banner? {
        val id = if (GameState.taxiOn) "taxi" else JobBook.active ?: return null
        fun b(job: String, what: String, place: String = "", way: Boolean = false, meter: Float = Float.NaN, mt: String = "", good: Boolean = true, side: String = "") =
            Banner(icons.getValue(id), colors.getValue(id), job, what, place, way && GameState.hasWaypoint(), meter, mt, good, side)
        when (id) {
            "taxi" -> {
                val st = GameState.taxiStars
                val stars = if (GameState.taxiPhase == 4 || GameState.taxiPhase == 5) "★".repeat(st.toInt()) + (if (st % 1f > 0.4f) "½" else "") else ""
                val money = "€ " + String.format(java.util.Locale.ITALY, "%.2f", GameState.taxiEarned)
                return when (GameState.taxiPhase) {
                    1 -> b("TAXI", if (GameState.moorCan) "Accosta e ormeggia" else "Raggiungi il cliente", GameState.wpName, true, side = money)
                    2 -> b("TAXI", "Ormeggio in corso", side = money)
                    3 -> b("TAXI", "I clienti salgono a bordo", side = money)
                    4 -> b("TAXI", if (GameState.moorCan) "Accosta e ormeggia" else "Porta i clienti a destinazione", GameState.taxiDest, true, side = stars)
                    5 -> b("TAXI", "Ormeggio in corso", GameState.taxiDest, side = stars)
                    6 -> b("TAXI", "I clienti scendono", GameState.taxiDest, side = money)
                    7 -> b("TAXI", "Corsa finita: arriva la prossima chiamata", side = money)
                    else -> b("TAXI", "Cerco clienti vicino a te")
                }
            }
            "ambulanza" -> return AmbulanceRun.banner()
            "merci" -> return CargoRun.banner()
            "polizia" -> {
                val r = PoliceRun.run; val job = "POLIZIA LOCALE"
                if (RaidRun.busy) { val q = RaidRun.raid; val pl = RaidRun.case?.inc?.place?.replaceFirstChar { it.uppercase() } ?: ""; val S = com.blazebaal.venice.core.Raid.Stage.LOADING
                    return when { RaidRun.down -> b(job, "Agente a terra", pl); q == null || q.stage == S -> b(job, "Raggiungi la rapina", pl, true); RaidRun.taking || RaidRun.mateAway -> b(job, "Arresto in corso", pl); RaidRun.boarding -> b(job, "Accostiamo alla barca", pl); RaidRun.canCuff -> b(job, "Tocca ARRESTA", pl); q.men.any { it.does == com.blazebaal.venice.core.Raid.Does.HANDS } -> b(job, "Affianca piano chi si è arreso", pl, true)
                        q.stage == com.blazebaal.venice.core.Raid.Stage.CHASE -> b(job, "Stagli dietro", pl, true); q.stage == com.blazebaal.venice.core.Raid.Stage.SHOOTOUT -> b(job, if (RaidRun.gun?.wanted == true) "Mira al motore" else "Sono armati: estrai la pistola", pl, true); q.stage == com.blazebaal.venice.core.Raid.Stage.STOPPED -> b(job, "Sono fermi: attento, possono sparare", pl, true); else -> b(job, "Li avete presi", pl) } }
                if (r == null) return PoliceRun.crate?.let { b(job, "Recupera le casse: passaci vicino piano", "Cassa in acqua", true) } ?: PoliceRun.going?.let { b(job, it.kind.label, it.at.name, true) } ?: (if (StationRun.life?.busy == true && StationRun.dock == StationRun.Dock.TIED) b(job, "Il fermato passa ai colleghi", StationRun.site?.name ?: "") else null) ?: StationRun.aboard?.let { b(job, "Porta il fermato in stazione", StationRun.site?.name ?: "", true) } ?: b(job, "Pattugliamento libero", "vai dove vuoi", side = "★ ${String.format(java.util.Locale.ITALY, "%.1f", PoliceRun.standing)}")
                val c = r.call; val kmh = "${(kotlin.math.abs(r.boat.surge) * 3.6f).toInt()} km/h"
                r.armed?.let { a -> val S = com.blazebaal.venice.core.Armed.Step.FLIGHT; return when (a.step) {
                    S -> b(job, if (r.escape > 0.45f) "Lo stai perdendo: accorcia!" else if (r.dist > 90f) "Raggiungilo!" else "Stagli dietro", c.title, true, side = kmh)
                    com.blazebaal.venice.core.Armed.Step.FIGHT -> b(job, if (r.escape > 0.45f) "Lo stai perdendo: accorcia!" else if (!ArmedRun.canDraw) "Stagli dietro" else if (!a.gun.wanted) "Sono armati: estrai la pistola" else "Mira al motore", c.title, true, 1f - a.motor, "Motore", true, kmh)
                    com.blazebaal.venice.core.Armed.Step.BURST -> b(job, "Il motore è andato", c.title, true, side = kmh)
                    com.blazebaal.venice.core.Armed.Step.STOPPED -> b(job, if (r.dist > 55f) "Avvicinati" else "Resta vicino: arrivano i rinforzi", c.title, true)
                    com.blazebaal.venice.core.Armed.Step.SURRENDER -> b(job, "Si arrendono", c.title)
                    com.blazebaal.venice.core.Armed.Step.FAILED -> b(job, "Ritirata", "si riprova subito")
                    else -> b(job, "Armati fermati", "nessun ferito") } }
                return when (r.phase) {
                    com.blazebaal.venice.core.Pursuit.Phase.SPOT -> if (c.kind.help) b(job, "Raggiungi la barca in avaria", c.title, true, side = "SOCCORSO")
                        else if (c.kind == com.blazebaal.venice.core.PoliceCall.Kind.SPEED && r.measured == 0f) b(job, if (r.dist < r.laserReach && r.seen) "Tieni la prua verso la barca: misuro" else "Raggiungi la barca segnalata", c.title, true, r.laser, "Telelaser")
                        else b(job, if (PoliceRun.run!!.canOrder) "Ordinagli di accostare" else "Raggiungi la barca", c.title, true, side = c.kind.title.uppercase())
                    com.blazebaal.venice.core.Pursuit.Phase.ORDER -> b(job, "Gli hai ordinato di accostare...", c.title, true)
                    com.blazebaal.venice.core.Pursuit.Phase.FLEE -> b(job, when { r.escape > 0.45f -> "Lo stai perdendo: accorcia!"; r.dist > 90f -> "Raggiungilo!"; !r.siren -> "Accendi la sirena"; else -> "Incalzalo: resta vicino e in vista" }, c.title, true, r.arrest, "Si arrende", true, kmh)
                    com.blazebaal.venice.core.Pursuit.Phase.YIELD -> b(job, "Si sta fermando: rallenta", c.title, true, side = kmh)
                    com.blazebaal.venice.core.Pursuit.Phase.STOPPED -> b(job, if (PoliceRun.canBoard) "Tocca ACCOSTA" else "Affiancalo piano", c.title, true)
                    com.blazebaal.venice.core.Pursuit.Phase.BOARD -> b(job, "Affiancamento in corso", c.title)
                    com.blazebaal.venice.core.Pursuit.Phase.TOW -> b(job, if (r.strain > 0.35f) "Piano: la cima si tende" else "Portala a riva, sotto i 28 km/h", r.tow?.name ?: "", true, r.strain, "TENSIONE DELLA CIMA", good = false)
                    com.blazebaal.venice.core.Pursuit.Phase.CHECK -> b(job, "Leggi i documenti e decidi", c.papers.name)
                    else -> if (PoliceRun.overThere || r.custody) b(job, "In arresto", "Lo porti a bordo") else b(job, "Servizio concluso", "")
                }
            }
            "traghetto" -> {
                val r = TraghettoRun.run ?: return null; val n = r.aboard
                val who = com.blazebaal.venice.core.Italian.count(n, "passeggero", "passeggeri"); val st = r.stars
                return when (r.phase) {
                    com.blazebaal.venice.core.Traghetto.Phase.WALK -> b("TRAGHETTO", "Sali sulla gondola", r.here.name)
                    com.blazebaal.venice.core.Traghetto.Phase.OAR -> b("TRAGHETTO", "Metti il remo nella forcola", r.here.name)
                    com.blazebaal.venice.core.Traghetto.Phase.BOARD -> if (r.want > 0) b("TRAGHETTO", "Aiuta i passeggeri a salire", "Per ${r.there.name}", side = "$n di ${r.want}") else b("TRAGHETTO", "Arrivano i passeggeri", "Per ${r.there.name}")
                    com.blazebaal.venice.core.Traghetto.Phase.CAST -> b("TRAGHETTO", "Via dal pontile", r.there.name, true, side = who)
                    com.blazebaal.venice.core.Traghetto.Phase.ROW -> b("TRAGHETTO", if (r.canLand) "Tocca APPRODA" else if (r.hint.isNotEmpty()) r.hint else "Rema a tempo fino all'altra riva", "${r.there.name} · $who", true, side = "★".repeat(st.toInt()) + (if (st % 1f > 0.4f) "½" else ""))
                    com.blazebaal.venice.core.Traghetto.Phase.DOCK -> b("TRAGHETTO", "Approdo in corso", r.there.name, side = who)
                    com.blazebaal.venice.core.Traghetto.Phase.ALIGHT -> b("TRAGHETTO", "I passeggeri pagano e scendono", r.here.name, side = who)
                }
            }
            "pesca" -> {
                val f = JobBook.fishing; val z = GameState.fishZone; val kg = "${String.format(java.util.Locale.ITALY, "%.1f", f.holdKg)} di ${f.holdCap.toInt()} kg nella stiva"
                val m = f.holdKg / f.holdCap; val v = FishingRun.visit; val hours = com.blazebaal.venice.core.FishData.markets.firstOrNull()?.hours ?: ""
                if (v.busy) return when (v.phase) {
                    com.blazebaal.venice.core.MarketVisit.Phase.MOOR -> b("PESCATORE", "Ormeggio in corso", "Pescheria di Rialto")
                    com.blazebaal.venice.core.MarketVisit.Phase.UNLOAD -> b("PESCATORE", "Scarichi la cassetta", "Pescheria di Rialto")
                    com.blazebaal.venice.core.MarketVisit.Phase.WEIGH -> b("PESCATORE", "Il pescivendolo pesa il pesce", "Pescheria di Rialto")
                    com.blazebaal.venice.core.MarketVisit.Phase.PAID -> b("PESCATORE", "Venduto!", "Pescheria di Rialto")
                    else -> b("PESCATORE", "Molli gli ormeggi", "Pescheria di Rialto")
                }
                return when (GameState.fishPhase) {
                    0 -> if (GameState.fishMarket.isNotEmpty()) b("PESCATORE", if (!GameState.fishMarketOpen) "La Pescheria è chiusa" else if (f.hold.isEmpty()) "Non hai pesce da vendere" else if (FishingRun.canMoor) "Accosta e ormeggia" else FishingRun.moorHint.ifEmpty { "Accosta e ormeggia" }, if (GameState.fishMarketOpen) GameState.fishMarket else hours.replaceFirstChar { it.uppercase() }, way = FishingRun.toMarket, meter = m, mt = kg)
                         else if (FishingRun.toMarket) b("PESCATORE", "Porta il pescato a Rialto", if (FishingRun.open) "Mercato $hours" else "Ora è chiuso: $hours", true, m, kg)
                         else if (z.isNotEmpty()) b("PESCATORE", "Fermati per lanciare la canna", z, meter = m, mt = kg)
                         else b("PESCATORE", "Raggiungi una zona di pesca", GameState.wpName, true, m, kg)
                    1 -> b("PESCATORE", "Tocca Prepara la canna", z, meter = m, mt = kg)
                    2, 12 -> b("PESCATORE", "Prepari la canna", z)
                    3, 4 -> b("PESCATORE", "Tieni premuto e lascia per lanciare", z)
                    5, 6 -> b("PESCATORE", "Aspetta che il pesce abbocchi", z)
                    7 -> b("PESCATORE", "Abbocca! Tira!", z)
                    8 -> b("PESCATORE", "Recupera, ma molla sul rosso", z)
                    13 -> b("PESCATORE", "Torni al timone", z)
                    9 -> b("PESCATORE", when (JobBook.fishing.landing.step) { com.blazebaal.venice.core.Landing.Step.FETCH, com.blazebaal.venice.core.Landing.Step.AIM, com.blazebaal.venice.core.Landing.Step.LIFT -> "Porta il guadino sotto il pesce, poi alza"; com.blazebaal.venice.core.Landing.Step.BACK -> "Mancato: riprova"; com.blazebaal.venice.core.Landing.Step.RAISE -> "È nel guadino!"; else -> "Preso!" }, z)
                    else -> b("PESCATORE", "Preso!", z)
                }
            }
        }
        return null
    }
}
