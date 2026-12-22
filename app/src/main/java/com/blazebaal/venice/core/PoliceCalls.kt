// What the radio sends the police to: who, in which boat, why, how good they are at the wheel, and the papers they carry.
// Everything about a call is made here from a seed, so the same seed is the same call. Pure logic and Italian texts.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

/** [cruise] m/s before it knows; [flees] false: it stops when told to */
class PoliceCall(val kind: Kind, val skill: Skill, /** BoatModels id */ val boat: String, /** its top, km/h */ val topKmh: Float, val cruise: Float,
                 val flees: Boolean, val crates: Int, val passenger: Boolean, val title: String, val text: String, val papers: Papers, val seed: Long) {
    enum class Kind(val title: String, val icon: String) { RUNAWAY("Fuga al controllo", "target"), STOLEN("Barca rubata", "shield"), SMUGGLE("Contrabbando", "box"),
        SPEED("Controllo velocità", "gauge"), PAPERS("Controllo documenti", "person") }
    /** how well they drive: how long they hold out, how often they get it wrong, what they try */
    enum class Skill(val label: String, val hold: Float, val least: Float, val errors: Float, val feints: Float, /** km/h under the police boat's own top */ val under: Float) {
        NOVICE("inesperto", 78f, 60f, 0.055f, 0.015f, 16f), EXPERT("esperto", 105f, 75f, 0.028f, 0.05f, 9f), PRO("professionista", 140f, 90f, 0.012f, 0.09f, 3f)
    }
    val model get() = BoatModels.byId(boat) ?: BoatModels.STARTER
}

/** the papers handed over at the check; what is wrong with them is there to be read */
class Papers(val name: String, val born: Int, val licence: String, val licenceTo: String, val hullPlate: String, val bookPlate: String, val insuredTo: String,
             val aboard: Int, val allowed: Int, val jackets: Int, /** what they say */ val says: String, val faults: List<Fault>, /** the radio's answer on the boat or the person */ val radio: String) {
    enum class Fault(val label: String, val fine: Int) { LICENCE("Patente nautica scaduta", 300), INSURANCE("Assicurazione scaduta", 250), PLATE("Targa diversa dal libretto", 0), CROWD("Troppe persone a bordo", 180),
        JACKETS("Mancano i giubbotti", 150), SPEEDING("Eccesso di velocità", 220), WANTED("Barca segnalata", 0), RAN("Fuga al controllo", 0), GOODS("Merce di contrabbando", 0) }
    enum class Verdict(val label: String) { GO("LASCIA ANDARE"), FINE("FAI IL VERBALE"), ARREST("ARRESTA") }
    /** what the law asks for: an arrest for what is a crime, a fine for what is against the rules */
    val right: Verdict get() = when { faults.any { it.fine == 0 } -> Verdict.ARREST; faults.isNotEmpty() -> Verdict.FINE; else -> Verdict.GO }
    val fine get() = faults.sumOf { it.fine }
}

object PoliceCalls {
    private val FIRST = listOf("Marco", "Luca", "Andrea", "Matteo", "Davide", "Nicola", "Alvise", "Giulio", "Simone", "Tommaso", "Pietro", "Enrico")
    private val LAST = listOf("Zanon", "Scarpa", "Vianello", "Busetto", "Dal Corso", "Ballarin", "Rossetti", "Furlan", "Marangon", "Penso", "Trevisan", "Gallo")
    private val MONTH = listOf("gen", "feb", "mar", "apr", "mag", "giu", "lug", "ago", "set", "ott", "nov", "dic")

    /** the next call. [done]: how many you have closed (the good drivers come with the experience); [policeTop]: your boat's
     *  top speed, km/h; [year], [month] (1-12): today, for what has run out; [last]: not the same kind twice in a row */
    fun next(seed: Long, done: Int, policeTop: Float, year: Int, month: Int, last: PoliceCall.Kind? = null): PoliceCall {
        val r = Random(seed * 7919L + 13L); repeat(3) { r.nextFloat() }
        val kinds = PoliceCall.Kind.values().filter { it != last }
        val kind = if (done == 0 && last == null) PoliceCall.Kind.RUNAWAY else kinds[r.nextInt(kinds.size)]
        val s = r.nextFloat() + (done / 40f).coerceAtMost(0.35f)
        val skill = if (done < 2 || s < 0.5f) PoliceCall.Skill.NOVICE else if (s < 1.02f) PoliceCall.Skill.EXPERT else PoliceCall.Skill.PRO
        val flees = when (kind) { PoliceCall.Kind.SPEED -> r.nextFloat() < 0.45f; PoliceCall.Kind.PAPERS -> r.nextFloat() < 0.35f; else -> true }
        val boat = when (kind) {
            PoliceCall.Kind.STOLEN -> listOf("shadow", "adriatic", "asmarine", "selemar", "montauk")
            PoliceCall.Kind.SMUGGLE -> listOf("montauk", "selemar", "cofano", "keylargo")
            PoliceCall.Kind.PAPERS -> listOf("cofano", "selemar", "montauk", "adriatic")
            else -> if (skill == PoliceCall.Skill.PRO) listOf("albatro", "shadow", "barchino") else listOf("barchino", "adriatic", "shadow", "barchino")
        }.let { it[r.nextInt(it.size)] }
        // a chase at 90 to 130: what the hull does, never quite what your boat does (you can always reach it)
        val top = min(policeTop - skill.under, 92f + 38f * r.nextFloat().pow(if (skill == PoliceCall.Skill.PRO) 0.5f else 1f)).coerceIn(90f, 130f)
        val crates = if (kind == PoliceCall.Kind.SMUGGLE) 3 + r.nextInt(2) else 0
        val passenger = BoatModels.byId(boat)!!.lengthM > 5.6f && r.nextFloat() < 0.5f
        val papers = papers(r, kind, flees, year, month, passenger)
        val nm = (BoatModels.byId(boat)!!.name)
        val text = when (kind) {
            PoliceCall.Kind.RUNAWAY -> "Non si è fermata al controllo e scappa a tutta velocità."
            PoliceCall.Kind.STOLEN -> "Rubata stanotte dall'ormeggio. Chi guida non è il proprietario."
            PoliceCall.Kind.SMUGGLE -> "Trasporta casse senza documenti. Attento: può buttarle in acqua."
            PoliceCall.Kind.SPEED -> "Segnalata a forte velocità. Misurala con il telelaser, poi fermala."
            PoliceCall.Kind.PAPERS -> "Controllo di routine: fagli cenno di accostare e guarda i documenti."
        }
        val cruise = when (kind) { PoliceCall.Kind.SPEED -> 14f + 6f * r.nextFloat(); PoliceCall.Kind.RUNAWAY -> 15f; PoliceCall.Kind.PAPERS -> 5f; else -> 8f }
        return PoliceCall(kind, skill, boat, top, cruise, flees, crates, passenger, nm, text, papers, seed)
    }

    private fun papers(r: Random, kind: PoliceCall.Kind, flees: Boolean, year: Int, month: Int, passenger: Boolean): Papers {
        val faults = ArrayList<Papers.Fault>()
        when (kind) {
            PoliceCall.Kind.RUNAWAY -> { faults.add(Papers.Fault.RAN); if (r.nextBoolean()) faults.add(Papers.Fault.LICENCE) }
            PoliceCall.Kind.STOLEN -> { faults.add(Papers.Fault.PLATE); faults.add(Papers.Fault.WANTED) }
            PoliceCall.Kind.SMUGGLE -> faults.add(Papers.Fault.GOODS)
            PoliceCall.Kind.SPEED -> faults.add(Papers.Fault.SPEEDING)
            PoliceCall.Kind.PAPERS -> if (r.nextFloat() < 0.7f) { val f = listOf(Papers.Fault.LICENCE, Papers.Fault.INSURANCE, Papers.Fault.CROWD, Papers.Fault.JACKETS); faults.add(f[r.nextInt(4)]); if (r.nextFloat() < 0.3f) f[r.nextInt(4)].let { if (it !in faults) faults.add(it) } }
        }
        if (flees && Papers.Fault.RAN !in faults) faults.add(Papers.Fault.RAN)
        fun date(over: Boolean): String { val m = (year * 12 + month - 1) + (if (over) -(2 + r.nextInt(14)) else 3 + r.nextInt(40)); return "${MONTH[m % 12]} ${m / 12}" }
        val plate = "VE ${10000 + r.nextInt(80000)}"
        val other = "VE ${10000 + r.nextInt(80000)}"
        val aboard = if (Papers.Fault.CROWD in faults) 7 + r.nextInt(3) else if (passenger) 2 else 1
        val allowed = if (Papers.Fault.CROWD in faults) 5 else 6
        val says = when {
            Papers.Fault.WANTED in faults -> "È la barca di un amico, me l'ha prestata..."
            Papers.Fault.GOODS in faults -> "Quali casse? Io non ho visto niente."
            Papers.Fault.RAN in faults -> "Non avevo sentito la sirena, giuro!"
            Papers.Fault.SPEEDING in faults -> "Ero in ritardo, non me ne sono accorto."
            faults.isEmpty() -> "Buongiorno agente, ecco tutto."
            else -> "Dovrebbe essere tutto a posto..."
        }
        val radio = when { Papers.Fault.WANTED in faults -> "Centrale: la targa risulta rubata."; Papers.Fault.GOODS in faults -> "Centrale: nome già noto per contrabbando."
            else -> "Centrale: nessuna segnalazione su persona e barca." }
        return Papers(FIRST[r.nextInt(FIRST.size)] + " " + LAST[r.nextInt(LAST.size)], year - 20 - r.nextInt(38), "NA ${100000 + r.nextInt(800000)}", date(Papers.Fault.LICENCE in faults),
            plate, if (Papers.Fault.PLATE in faults) other else plate, date(Papers.Fault.INSURANCE in faults), aboard, allowed, if (Papers.Fault.JACKETS in faults) 0 else max(aboard, 6), says, faults, radio)
    }
}
