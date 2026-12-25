// What the radio sends the police to: who, in which boat, why, how good they are at the wheel, and the papers they carry.
// Everything about a call is made here from a seed, so the same seed is the same call. Pure logic and Italian texts.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

/** [cruise] m/s before it knows; [flees] false: it stops when told to */
class PoliceCall(val kind: Kind, val skill: Skill, /** BoatModels id */ val boat: String, /** its top, km/h */ val topKmh: Float, val cruise: Float,
                 val flees: Boolean, val crates: Int, val passenger: Boolean, val title: String, val text: String, val papers: Papers, val seed: Long,
                 /** its paint and what is bolted on to it: no two alike */ val fit: BoatMods = BoatMods(),
                 /** a boat of the traffic, stopped by the player: its people, its own measures, how it is drawn (NpcBoats.Npc.pose) and its id */
                 val citizen: Citizen? = null, private val own: BoatModels.Model? = null, val pose: FloatArray? = null, val npc: Int = -1, /** km/h measured over the limit */ val overBy: Float = 0f) {
    enum class Kind(val title: String, val icon: String) { RUNAWAY("Fuga al controllo", "target"), STOLEN("Barca rubata", "shield"), SMUGGLE("Contrabbando", "box"),
        SPEED("Controllo velocità", "gauge"), PAPERS("Controllo documenti", "person"),
        DRUNK("Guida pericolosa", "target"), WAKE("Moto ondoso", "gauge"), POACH("Pesca di frodo", "fish"), ENGINES("Furto di motori", "shield"), PARTY("Festa a bordo", "person"),
        LIGHTS("Barca a luci spente", "target"), TOW("Barca in avaria", "box");
        /** somebody to help, not to stop */ val help get() = this == TOW }
    /** how well they drive: how long they hold out, how often they get it wrong, what they try */
    enum class Skill(val label: String, val hold: Float, val least: Float, val errors: Float, val feints: Float, /** km/h under the police boat's own top */ val under: Float) {
        NOVICE("inesperto", 78f, 60f, 0.055f, 0.015f, 16f), EXPERT("esperto", 105f, 75f, 0.028f, 0.05f, 9f), PRO("professionista", 140f, 90f, 0.012f, 0.09f, 3f)
    }
    val model get() = own ?: BoatModels.byId(boat) ?: BoatModels.STARTER
}

/** the papers handed over at the check; what is wrong with them is there to be read */
class Papers(val name: String, val born: Int, val licence: String, val licenceTo: String, val hullPlate: String, val bookPlate: String, val insuredTo: String,
             val aboard: Int, val allowed: Int, val jackets: Int, /** what they say */ val says: String, val faults: List<Fault>, /** what was measured, for the reader */ val extra: Pair<String, String>? = null, /** the radio's answer on the boat or the person */ val radio: String) {
    enum class Fault(val label: String, val fine: Int) { LICENCE("Patente nautica scaduta", 300), INSURANCE("Assicurazione scaduta", 250), PLATE("Targa diversa dal libretto", 0), CROWD("Troppe persone a bordo", 180),
        JACKETS("Mancano i giubbotti", 150), SPEEDING("Eccesso di velocità", 220), WANTED("Barca segnalata", 0), RAN("Fuga al controllo", 0), GOODS("Merce di contrabbando", 0),
        DRUNK("Guida in stato di ebbrezza", 500), WAKE("Moto ondoso oltre il limite", 200), POACH("Vongole pescate di frodo", 400), LOOT("Motori rubati a bordo", 0), LIGHTS("Luci di via spente", 120) }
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
    fun next(seed: Long, done: Int, policeTop: Float, year: Int, month: Int, last: PoliceCall.Kind? = null, night: Boolean = false, /** this kind and no other */ only: PoliceCall.Kind? = null): PoliceCall {
        val r = Random(seed * 7919L + 13L); repeat(3) { r.nextFloat() }
        val kinds = PoliceCall.Kind.values().filter { it != last && (it != PoliceCall.Kind.LIGHTS || night) }
        val kind = if (only != null) only else if (done == 0 && last == null) PoliceCall.Kind.RUNAWAY else kinds[r.nextInt(kinds.size)]
        val s = r.nextFloat() + (done / 40f).coerceAtMost(0.35f)
        val skill = if (done < 2 || s < 0.5f) PoliceCall.Skill.NOVICE else if (s < 1.02f) PoliceCall.Skill.EXPERT else PoliceCall.Skill.PRO
        val flees = when (kind) { PoliceCall.Kind.SPEED -> r.nextFloat() < 0.45f; PoliceCall.Kind.PAPERS -> r.nextFloat() < 0.35f
            PoliceCall.Kind.DRUNK -> r.nextFloat() < 0.4f; PoliceCall.Kind.WAKE, PoliceCall.Kind.LIGHTS -> r.nextFloat() < 0.3f; PoliceCall.Kind.POACH -> r.nextFloat() < 0.6f
            PoliceCall.Kind.PARTY, PoliceCall.Kind.TOW -> false; else -> true }
        val boat = when (kind) {
            PoliceCall.Kind.STOLEN -> listOf("shadow", "adriatic", "asmarine", "selemar", "montauk")
            PoliceCall.Kind.SMUGGLE -> listOf("montauk", "selemar", "cofano", "keylargo")
            PoliceCall.Kind.PAPERS -> if (flees) listOf("cofano", "selemar", "montauk", "adriatic") else listOf("cofano", "selemar", "montauk", "adriatic", "topa", "topetta", "keylargo")
            PoliceCall.Kind.DRUNK -> listOf("barchino", "adriatic", "shadow", "selemar")
            PoliceCall.Kind.WAKE -> listOf("keylargo", "asmarine", "albatro", "shadow")
            PoliceCall.Kind.POACH -> if (flees) listOf("cofano", "montauk", "barchino") else listOf("topa", "topetta", "cofano")
            PoliceCall.Kind.ENGINES -> listOf("barchino", "cofano", "montauk")
            PoliceCall.Kind.PARTY -> listOf("keylargo", "selemar", "asmarine", "topa")
            PoliceCall.Kind.LIGHTS -> if (flees) listOf("barchino", "cofano", "adriatic") else listOf("topa", "cofano", "topetta", "selemar")
            PoliceCall.Kind.TOW -> listOf("topa", "topetta", "cofano", "selemar", "montauk", "adriatic", "asmarine", "keylargo", "barchino")
            else -> if (skill == PoliceCall.Skill.PRO) listOf("albatro", "shadow", "barchino", "asmarine") else listOf("barchino", "adriatic", "shadow", "selemar", "asmarine")
        }.let { it[r.nextInt(it.size)] }
        // a chase at 90 to 130: what the hull does, never quite what your boat does (you can always reach it)
        val top = min(policeTop - skill.under, 92f + 38f * r.nextFloat().pow(if (skill == PoliceCall.Skill.PRO) 0.5f else 1f)).coerceIn(90f, 130f)
        val crates = if (kind == PoliceCall.Kind.SMUGGLE) 3 + r.nextInt(2) else if (kind == PoliceCall.Kind.POACH && flees) 2 else 0
        val passenger = BoatModels.byId(boat)!!.lengthM > 5.6f && (kind == PoliceCall.Kind.PARTY || r.nextFloat() < 0.5f)
        val papers = papers(r, kind, flees, year, month, passenger)
        val fit = fitOut(Random(seed * 31L + 7L), boat); val paint = WorkshopCatalog.colors.getOrNull(outside(boat, fit))?.name
        val nm = BoatModels.byId(boat)!!.name + (if (paint != null) " · $paint" else "")
        val text = when (kind) {
            PoliceCall.Kind.RUNAWAY -> "Non si è fermata al controllo e scappa a tutta velocità."
            PoliceCall.Kind.STOLEN -> "Rubata stanotte dall'ormeggio. Chi guida non è il proprietario."
            PoliceCall.Kind.SMUGGLE -> "Trasporta casse senza documenti. Attento: può buttarle in acqua."
            PoliceCall.Kind.SPEED -> "Segnalata a forte velocità. Misurala con il telelaser, poi fermala."
            PoliceCall.Kind.PAPERS -> "Controllo di routine: fagli cenno di accostare e guarda i documenti."
            PoliceCall.Kind.DRUNK -> "Zigzaga tra le barche. Fermala prima che colpisca qualcuno."
            PoliceCall.Kind.WAKE -> "Passa troppo forte e le onde sbattono le barche contro le rive."
            PoliceCall.Kind.POACH -> "Raccoglie vongole dove è vietato. Potrebbe buttare tutto in acqua."
            PoliceCall.Kind.ENGINES -> "Ha appena staccato i motori da due barche ormeggiate."
            PoliceCall.Kind.PARTY -> "Musica alta e troppa gente a bordo: i residenti protestano."
            PoliceCall.Kind.LIGHTS -> "Naviga al buio senza luci di via: è un pericolo per tutti."
            PoliceCall.Kind.TOW -> "Motore in panne: raggiungila e trainala fino alla riva."
        }
        val cruise = when (kind) { PoliceCall.Kind.SPEED -> 14f + 6f * r.nextFloat(); PoliceCall.Kind.RUNAWAY -> 15f; PoliceCall.Kind.PAPERS -> 5f; PoliceCall.Kind.DRUNK -> 9f; PoliceCall.Kind.WAKE -> 12f; PoliceCall.Kind.PARTY -> 3f; PoliceCall.Kind.POACH -> 1.2f; PoliceCall.Kind.LIGHTS -> 6f; PoliceCall.Kind.TOW -> 0f; else -> 8f }
        return PoliceCall(kind, skill, boat, top, cruise, flees, crates, passenger, nm, text, papers, seed, fit)
    }

    /** a boat of somebody's own: 18 hull colours, the deck, the stripes, the finish, a flag, fenders, a bimini, a number, a
     *  name on the transom. Out of the workshops' own catalogue (core/WorkshopCatalog), so it looks as a player's would */
    fun fitOut(r: Random, boat: String): BoatMods {
        val m = BoatMods(); val n = WorkshopCatalog.colors.size
        if (n == 0) return m
        // the outside first: on some hulls it is the "stripe" or the deck that covers the topsides (measured on the meshes)
        val o = if (r.nextFloat() < 0.88f) r.nextInt(n) else -1
        if (r.nextFloat() < 0.5f) m.hullColor = r.nextInt(n)
        if (r.nextFloat() < 0.35f) m.deckColor = r.nextInt(n)
        if (r.nextFloat() < 0.55f) { m.stripe = 1 + r.nextInt(3); m.stripeColor = r.nextInt(n) }
        when (boat) { in STRIPED -> m.stripeColor = o; "albatro" -> m.deckColor = o; else -> m.hullColor = o }
        if (r.nextFloat() < 0.4f) m.antifouling = r.nextInt(n)
        m.finish = if (r.nextFloat() < 0.6f) 0 else r.nextInt(max(1, WorkshopCatalog.finishes.size))
        fun put(id: String, p: Float) { val o = WorkshopCatalog.option(id) ?: return; val b = BoatModels.byId(boat) ?: return; if (r.nextFloat() < p && WorkshopCatalog.optionFits(o, b, m)) m.levels[id] = 1 }
        put(listOf("flag_sanmarco", "flag_italia", "flag_regata")[r.nextInt(3)], 0.4f); put(listOf("fenders_blue", "fenders_white")[r.nextInt(2)], 0.4f); put("bimini", if (boat == "selemar") 0f else 0.18f)
        put(listOf("decal_flames", "decal_waves", "decal_checker")[r.nextInt(3)], 0.14f)
        if (r.nextFloat() < 0.14f) m.number = 1 + r.nextInt(99)
        if (r.nextFloat() < 0.4f) m.name = NAMES[r.nextInt(NAMES.size)]
        return m
    }
    private val STRIPED = setOf("cofano", "barchino", "asmarine", "keylargo")
    /** the colour you would call it by, an index of the catalogue's (-1: as it was built, or varnished wood) */
    fun outside(boat: String, m: BoatMods): Int = when (boat) { in STRIPED -> m.stripeColor; "albatro" -> m.deckColor; "topa" -> -1; else -> m.hullColor }
    private val NAMES = listOf("Marangona", "Bepi", "La Mora", "Nina", "Vento", "Serenissima", "Ciacola", "Zogia", "El Mato", "Stella", "Sirena", "Bora", "Alba", "Mona Lisa", "Furia", "Laguna Blu")

    /** the stop of a boat that was passing by. [hp], [length], [beam]: its own; [v] m/s now */
    fun ofTraffic(id: Int, c: Citizen, name: String, hp: Int, length: Float, beam: Float, pose: FloatArray, v: Float, overBy: Float): PoliceCall {
        Citizens.seen(c, (pose.size - 6) / NpcBoats.RIDER_F)
        val m = BoatModels.Model("traffico", name, "", 0, "", "", length, beam, 250f + 85f * length * beam, max(4, c.realHp), 1, 170f, 35, 60, 62, 60, 60, 60, 60, 5)
        // what the hull and the real power give: an opened-up 40 runs like the 60 it is
        val top = (18f + 5.6f * sqrt(c.realHp.toFloat()) * (5.5f / length).pow(0.35f)).coerceIn(12f, 98f)
        val p = Papers(c.fullName, c.born, c.idNumber, "", c.plate, c.bookPlate, "", c.aboard, c.allowed, c.jackets, "", emptyList(), null, "")
        val skill = if (c.worst >= 4) PoliceCall.Skill.EXPERT else PoliceCall.Skill.NOVICE
        return PoliceCall(PoliceCall.Kind.PAPERS, skill, "traffico", top, max(1.2f, abs(v)), c.reaction == Citizen.Reaction.FLEES, if (Citizen.Trouble.CONTRABAND in c.troubles) 2 else 0, c.aboard > 1, name, "", p, c.seed, BoatMods(), c, m, pose, id, overBy)
    }
    private fun papers(r: Random, kind: PoliceCall.Kind, flees: Boolean, year: Int, month: Int, passenger: Boolean): Papers {
        val faults = ArrayList<Papers.Fault>()
        when (kind) {
            PoliceCall.Kind.RUNAWAY -> { faults.add(Papers.Fault.RAN); if (r.nextBoolean()) faults.add(Papers.Fault.LICENCE) }
            PoliceCall.Kind.STOLEN -> { faults.add(Papers.Fault.PLATE); faults.add(Papers.Fault.WANTED) }
            PoliceCall.Kind.SMUGGLE -> faults.add(Papers.Fault.GOODS)
            PoliceCall.Kind.SPEED -> faults.add(Papers.Fault.SPEEDING)
            PoliceCall.Kind.PAPERS -> if (r.nextFloat() < 0.7f) { val f = listOf(Papers.Fault.LICENCE, Papers.Fault.INSURANCE, Papers.Fault.CROWD, Papers.Fault.JACKETS); faults.add(f[r.nextInt(4)]); if (r.nextFloat() < 0.3f) f[r.nextInt(4)].let { if (it !in faults) faults.add(it) } }
            PoliceCall.Kind.DRUNK -> faults.add(Papers.Fault.DRUNK)
            PoliceCall.Kind.WAKE -> faults.add(Papers.Fault.WAKE)
            PoliceCall.Kind.POACH -> faults.add(Papers.Fault.POACH)
            PoliceCall.Kind.ENGINES -> faults.add(Papers.Fault.LOOT)
            PoliceCall.Kind.PARTY -> { faults.add(Papers.Fault.CROWD); if (r.nextFloat() < 0.4f) faults.add(Papers.Fault.JACKETS) }
            PoliceCall.Kind.LIGHTS -> faults.add(Papers.Fault.LIGHTS)
            PoliceCall.Kind.TOW -> { }
        }
        // the breath test and the wave gauge are read whatever they say: now and then they clear somebody
        if (!flees && (kind == PoliceCall.Kind.DRUNK || kind == PoliceCall.Kind.WAKE) && r.nextFloat() < 0.2f) faults.clear()
        val extra = when (kind) {
            PoliceCall.Kind.DRUNK -> "Etilometro (limite 0,5)" to (if (Papers.Fault.DRUNK in faults) "1,${r.nextInt(9)} g/l" else "0,${1 + r.nextInt(3)} g/l")
            PoliceCall.Kind.WAKE -> "Onda misurata (limite 25)" to (if (Papers.Fault.WAKE in faults) "${32 + r.nextInt(30)} cm" else "${15 + r.nextInt(8)} cm")
            PoliceCall.Kind.POACH -> "Nelle ceste" to "${20 + r.nextInt(60)} kg di vongole"
            PoliceCall.Kind.ENGINES -> "Sotto il telo" to "2 fuoribordo, cavi tagliati"
            PoliceCall.Kind.LIGHTS -> "Luci di via" to "spente"
            else -> null
        }
        if (flees && Papers.Fault.RAN !in faults) faults.add(Papers.Fault.RAN)
        fun date(over: Boolean): String { val m = (year * 12 + month - 1) + (if (over) -(2 + r.nextInt(14)) else 3 + r.nextInt(40)); return "${MONTH[m % 12]} ${m / 12}" }
        val plate = "LV ${10000 + r.nextInt(80000)}"
        val other = "LV ${10000 + r.nextInt(80000)}"
        val aboard = if (Papers.Fault.CROWD in faults) 7 + r.nextInt(3) else if (passenger) 2 else 1
        val allowed = if (Papers.Fault.CROWD in faults) 5 else 6
        val says = when {
            Papers.Fault.WANTED in faults -> "È la barca di un amico, me l'ha prestata..."
            Papers.Fault.GOODS in faults -> "Quali casse? Io non ho visto niente."
            Papers.Fault.LOOT in faults -> "I motori? Li porto a riparare..."
            Papers.Fault.RAN in faults -> "Non avevo sentito la sirena, giuro!"
            Papers.Fault.SPEEDING in faults -> "Ero in ritardo, non me ne sono accorto."
            Papers.Fault.DRUNK in faults -> "Solo due spritz, agente. Forse tre."
            Papers.Fault.WAKE in faults -> "Ma se andavo pianissimo!"
            Papers.Fault.POACH in faults -> "Sono per casa mia, giuro."
            Papers.Fault.LIGHTS in faults -> "Si è bruciato un fusibile proprio adesso."
            kind == PoliceCall.Kind.PARTY -> "È il compleanno di mia cugina!"
            faults.isEmpty() -> "Buongiorno agente, ecco tutto."
            else -> "Dovrebbe essere tutto a posto..."
        }
        val radio = when { Papers.Fault.WANTED in faults -> "Centrale: la targa risulta rubata."; Papers.Fault.GOODS in faults -> "Centrale: nome già noto per contrabbando."; Papers.Fault.LOOT in faults -> "Centrale: due denunce per motori rubati stanotte."
            else -> "Centrale: nessuna segnalazione su persona e barca." }
        return Papers(FIRST[r.nextInt(FIRST.size)] + " " + LAST[r.nextInt(LAST.size)], year - 20 - r.nextInt(38), "NA ${100000 + r.nextInt(800000)}", date(Papers.Fault.LICENCE in faults),
            plate, if (Papers.Fault.PLATE in faults) other else plate, date(Papers.Fault.INSURANCE in faults), aboard, allowed, if (Papers.Fault.JACKETS in faults) 0 else max(aboard, 6), says, faults, extra, radio)
    }
}
