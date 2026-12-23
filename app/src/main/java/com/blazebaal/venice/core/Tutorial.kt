// The tutorial and the contextual hints. The first steps teach the boat one thing at a time (each done when you
// actually do it, never by a timer): start the engine, the throttle, steering, the map, the jobs. After that, hints
// come once each, the first time a situation arises (a fuel station near, the reserve, the first damage, a mooring
// refused, a fishing zone, the market's hours...). All of it can be replayed from Settings. Pure logic: the HUD feeds
// it the state and draws what it says.
package com.blazebaal.venice.core

object Tutorial {
    class Step(val id: String, val title: String, val text: String, val done: (State) -> Boolean)
    /** what the tutorial looks at, filled by the HUD each frame */
    class State {
        var engineOn = false; var lever = 0f; var steer = 0f; var kmh = 0f
        var mapOpened = false; var jobsOpened = false; var cameraChanged = false
    }
    val STEPS = listOf(
        Step("engine", "Accendi il motore", "Tocca la chiave in basso per avviare il motore.") { it.engineOn },
        Step("throttle", "Dai gas", "Spingi in su la leva a destra: più su, più veloce. In basso c'è la retromarcia.") { it.lever > 0.25f && it.kmh > 4f },
        Step("steer", "Sterza", "Usa i comandi a sinistra per girare. A bassa velocità la barca gira più stretta.") { kotlin.math.abs(it.steer) > 0.4f && it.kmh > 3f },
        Step("camera", "Cambia visuale", "Il tasto della telecamera passa dalla vista da dietro a quella dal posto di guida.") { it.cameraChanged },
        Step("map", "La mappa", "Apri la mappa (in alto a sinistra) e tocca un posto: il navigatore ti traccia la rotta nei canali.") { it.mapOpened },
        Step("jobs", "I lavori", "Apri Lavori: taxi, pesca, merci, idroambulanza, polizia e traghetto. Con i soldi compri barche e potenziamenti.") { it.jobsOpened })

    /** contextual hints: id, text; shown once each, the first time their situation arises */
    val HINTS = mapOf(
        "fuel_near" to "Distributore vicino: avvicinati piano al pontile e tocca il carburante per fare il pieno.",
        "fuel_low" to "Sei in riserva. Il distributore più vicino è indicato sull'indicatore del carburante.",
        "damage" to "Urto grave! Lo scafo ha quattro zone (riquadro DANNI): prua, fiancate e poppa. Ripara in officina.",
        "moor_angle" to "Per ormeggiare arriva piano e parallelo alla riva, con il fianco verso il molo.",
        "fish_zone" to "Sei in una zona di pesca: fermati e tocca Prepara la canna. Quando il galleggiante va sotto, tira!",
        "fish_reel" to "Tieni premuto il mulinello, ma molla quando la tensione va nel rosso o quando il pesce tira.",
        "market_closed" to "La Pescheria di Rialto è aperta ogni giorno dalle 6 alle 20. Di notte il pesce aspetta in ghiaccio.",
        "traghetto" to "Trascina il dito indietro per spingere il remo, alzalo per riportarlo avanti. Riparti quando l'anello si chiude.",
        "police" to "Resta vicino e in vista, con sirena e faro: più lo incalzi, prima si arrende. Puoi anche tagliargli la strada.",
        "tow" to "La barca è messa male: il SOCCORSO IN OFFICINA ti porta a riparare (gratis con l'assicurazione).")

    val done = HashSet<String>()            // steps and hints already seen
    @Volatile var step = 0; private set
    @Volatile var hint: String? = null; private set
    @Volatile var hintAt = 0L
    @Volatile var stepDoneAt = 0L
    val active get() = step < STEPS.size
    var version = 0; private set

    fun load(s: String?) {
        done.clear(); s?.split(",")?.filter { it.isNotBlank() }?.let { done.addAll(it) }
        step = STEPS.indexOfFirst { it.id !in done }.let { if (it < 0) STEPS.size else it }
    }
    fun save() = done.joinToString(",")
    fun restart() { done.clear(); step = 0; hint = null; version++ }
    fun skip() { for (st in STEPS) done.add(st.id); step = STEPS.size; version++ }

    /** once a frame from the HUD; returns true when something changed (to save) */
    fun update(st: State, now: Long): Boolean {
        if (!active) return false
        val cur = STEPS[step]
        if (cur.done(st)) { done.add(cur.id); step++; stepDoneAt = now; version++; return true }
        return false
    }
    /** a situation arose: its hint, if never shown (not while the first steps run, not over another hint) */
    fun situation(id: String, now: Long): Boolean {
        if (active || id in done || !HINTS.containsKey(id)) return false
        if (hint != null && now - hintAt < 9000L) return false
        done.add(id); hint = HINTS[id]; hintAt = now; version++
        return true
    }
    fun clearHint() { hint = null }
}
