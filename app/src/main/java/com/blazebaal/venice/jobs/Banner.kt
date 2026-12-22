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
                val c = PoliceRun.chase; val ph = GameState.policePhase
                return if (c == null || ph < 0 || ph >= 2) b("POLIZIA LOCALE", "In attesa di una chiamata")
                else if (c.lost > 1f) b("POLIZIA LOCALE", "Lo stai perdendo: avvicinati!", "Sospettato", true, c.bar, "Fermo", true, clock(c.limit - c.clock))
                else b("POLIZIA LOCALE", if (c.dist < 15f) "Affiancalo e tieni la sua velocità" else "Raggiungi il sospettato", "Barca in fuga a ${(c.speed * 3.6f).toInt()} km/h", true, c.bar, "Fermo", true, clock(c.limit - c.clock))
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
                val m = f.holdKg / f.holdCap
                return when (GameState.fishPhase) {
                    0 -> if (GameState.fishMarket.isNotEmpty()) b("PESCATORE", if (GameState.fishMarketOpen) "Fermati e vendi il pescato" else "Il mercato è chiuso", GameState.fishMarket, meter = m, mt = kg)
                         else if (z.isNotEmpty()) b("PESCATORE", "Fermati per lanciare la canna", z, meter = m, mt = kg)
                         else b("PESCATORE", "Raggiungi una zona di pesca", GameState.wpName, true, m, kg)
                    1 -> b("PESCATORE", "Tocca LANCIA", z, meter = m, mt = kg)
                    2 -> b("PESCATORE", "Tocca ancora per lanciare", z)
                    3 -> b("PESCATORE", "Aspetta che il pesce abbocchi", z)
                    4 -> b("PESCATORE", "Abbocca! Tocca FERRA", z)
                    5 -> b("PESCATORE", "Tieni premuto per recuperare", z)
                    else -> b("PESCATORE", "Preso!", z)
                }
            }
        }
        return null
    }
}
