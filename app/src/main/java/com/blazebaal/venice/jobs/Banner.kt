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
            "merci" -> {
                val r = ErrandRun.run ?: return null; val amb = r.def.health
                val name = if (amb) "IDROAMBULANZA" else "TRASPORTO MERCI"
                val left = clock(r.allowed - r.clock)
                val health = r.health / 100f; val goods = "${r.kg.toInt()} kg · merce intatta ${(r.intact * 100).toInt()}%"
                return when (r.phase.ordinal) {
                    0 -> b(name, if (r.canMoor) "Accosta e ormeggia" else if (amb) "Raggiungi il paziente" else "Vai a caricare la merce", (if (amb) "Indirizzo: " else "Deposito: ") + (r.a?.name ?: ""), true)
                    1, 4 -> b(name, "Ormeggio in corso", (if (r.phase.ordinal == 1) r.a else r.b)?.name ?: "")
                    2 -> b(name, if (amb) "Il paziente sale a bordo" else "Carico della merce", r.a?.name ?: "")
                    3 -> if (amb) b(name, if (r.canMoor) "Accosta e ormeggia" else "Porta il paziente in ospedale, senza urti", "Pronto soccorso, Ospedale Civile", true, health, "Salute del paziente ${(health * 100).toInt()}%", health > 0.35f, left)
                         else b(name, if (r.canMoor) "Accosta e ormeggia" else "Consegna la merce", "Destinazione: " + (r.b?.name ?: ""), true, r.intact, goods, r.intact > 0.6f, left)
                    5 -> b(name, if (amb) "Il paziente passa ai medici" else "Scarico della merce", r.b?.name ?: "")
                    6 -> b(name, "Fatto: arriva la prossima chiamata")
                    else -> b(name, if (amb) "In attesa di una chiamata" else "In attesa di un ordine")
                }
            }
            "polizia" -> {
                val r = PoliceRun.run; val job = "POLIZIA LOCALE"
                if (r == null) return PoliceRun.crate?.let { b(job, "Recupera le casse: passaci vicino piano", "Cassa in acqua", true) } ?: PoliceRun.going?.let { b(job, it.kind.label, it.at.name, true) } ?: b(job, "Pattugliamento libero", "vai dove vuoi", side = "★ ${String.format(java.util.Locale.ITALY, "%.1f", PoliceRun.standing)}")
                val c = r.call; val kmh = "${(kotlin.math.abs(r.boat.surge) * 3.6f).toInt()} km/h"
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
                    else -> b(job, "Servizio concluso", "")
                }
            }
            "traghetto" -> {
                val r = TraghettoRun.run ?: return null
                val who = com.blazebaal.venice.core.Italian.count(r.aboard, "passeggero", "passeggeri")
                return when (r.phase.ordinal) {
                    0 -> b("TRAGHETTO", if (r.canMoor) "Tocca APPRODA" else "Rema fino all'approdo", r.a?.name ?: "", true)
                    1, 4 -> b("TRAGHETTO", "Approdo in corso", (if (r.phase.ordinal == 1) r.a else r.b)?.name ?: "")
                    2 -> b("TRAGHETTO", "I passeggeri salgono: ${r.aboard} di ${r.want}", r.a?.name ?: "")
                    3 -> b("TRAGHETTO", if (r.canMoor) "Tocca APPRODA" else "Rema a tempo fino all'altra riva", r.b?.name ?: "", true, side = who)
                    5 -> b("TRAGHETTO", "I passeggeri scendono", r.b?.name ?: "", side = who)
                    else -> b("TRAGHETTO", "Traversata finita", "")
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
                    else -> b("PESCATORE", "Preso!", z)
                }
            }
        }
        return null
    }
}
