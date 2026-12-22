// The profile's achievements ("traguardi"): goals across every job and the boats, each unlocked once from the
// player's own numbers (a snapshot the UI fills), shown on the profile page, announced the moment they unlock. Pure.
package com.blazebaal.venice.core

object Achievements {
    /** the numbers the achievements look at */
    class Snapshot {
        var taxiRides = 0; var taxiStars = 0f
        var fish = 0; var species = 0; var speciesTotal = 13; var bigBranzino = 0f
        var cargo = 0; var ambulance = 0; var arrests = 0; var crossings = 0
        var euros = 0L; var boats = 1; var insured = false
        var jobsTried = 0
    }
    class Goal(val id: String, val title: String, val text: String, val icon: String, val reached: (Snapshot) -> Boolean, val progress: (Snapshot) -> Float)
    private fun p(v: Number, of: Number) = (v.toFloat() / of.toFloat()).coerceIn(0f, 1f)
    val GOALS = listOf(
        Goal("taxi1", "Primo cliente", "Porta a destinazione il primo passeggero del taxi.", "jobs", { it.taxiRides >= 1 }, { p(it.taxiRides, 1) }),
        Goal("taxi50", "Tassista di Venezia", "50 corse in taxi.", "jobs", { it.taxiRides >= 50 }, { p(it.taxiRides, 50) }),
        Goal("taxi5star", "Cinque stelle", "Una media di 4,5 stelle dopo almeno 20 corse.", "star", { it.taxiRides >= 20 && it.taxiStars >= 4.5f }, { if (it.taxiRides < 20) p(it.taxiRides, 20) else p(it.taxiStars, 4.5f) }),
        Goal("fish1", "Il primo pesce", "Pesca il tuo primo pesce in laguna.", "fish", { it.fish >= 1 }, { p(it.fish, 1) }),
        Goal("fish100", "Pescatore di laguna", "100 pesci presi.", "fish", { it.fish >= 100 }, { p(it.fish, 100) }),
        Goal("species", "Tutta la laguna", "Pesca almeno una volta tutte le specie.", "fish", { it.species >= it.speciesTotal }, { p(it.species, it.speciesTotal) }),
        Goal("branzino", "Branzino da record", "Un branzino di almeno 70 cm.", "trophy", { it.bigBranzino >= 70f }, { p(it.bigBranzino, 70f) }),
        Goal("cargo25", "Mototopo", "25 consegne di merci.", "box", { it.cargo >= 25 }, { p(it.cargo, 25) }),
        Goal("amb10", "Angelo della laguna", "10 pazienti portati in ospedale.", "plus", { it.ambulance >= 10 }, { p(it.ambulance, 10) }),
        Goal("police10", "Nessuno scappa", "10 arresti.", "target", { it.arrests >= 10 }, { p(it.arrests, 10) }),
        Goal("trag20", "Gondoliere da parada", "20 traversate del Canal Grande in traghetto.", "person", { it.crossings >= 20 }, { p(it.crossings, 20) }),
        Goal("alljobs", "Tuttofare", "Prova tutti e sei i lavori.", "jobs", { it.jobsTried >= 6 }, { p(it.jobsTried, 6) }),
        Goal("rich", "Benestante", "Metti da parte 50.000 euro.", "tag", { it.euros >= 50_000 }, { p(it.euros, 50_000) }),
        Goal("fleet", "Armatore", "Possiedi quattro barche.", "boat", { it.boats >= 4 }, { p(it.boats, 4) }),
        Goal("insured", "Prudente", "Assicura la tua barca.", "shield", { it.insured }, { if (it.insured) 1f else 0f }))

    val unlocked = LinkedHashSet<String>()
    fun load(s: String?) { unlocked.clear(); s?.split(",")?.filter { it.isNotBlank() }?.let { unlocked.addAll(it) } }
    fun save() = unlocked.joinToString(",")
    /** the goals reached since last time (they are added to [unlocked]) */
    fun check(s: Snapshot): List<Goal> {
        val out = ArrayList<Goal>()
        for (g in GOALS) if (g.id !in unlocked && g.reached(s)) { unlocked.add(g.id); out.add(g) }
        return out
    }
}
