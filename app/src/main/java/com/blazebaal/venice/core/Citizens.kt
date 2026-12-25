// Who is at the wheel of every boat, before anybody asks: a fixed person with a fixed situation, made from the boat's own seed
// (the same seed is the same person, seen again or not). Nothing here shows from outside: nervous people may be innocent, calm
// ones guilty. How often what comes up is the patrol's design (LEVELS); the traits are drawn apart and then made to agree.
// The rules behind it: the lagoon's navigation regulation (docs/police-sources.md) - LV plates, 0.5 g/l, limits by canal.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class Citizen(val seed: Long, val level: Level) {
    /** how much there is to find at a random stop */
    enum class Level(val share: Int) { CLEAN(40), SMALL(30), INVESTIGATE(16), SERIOUS(9), HIGH_RISK(4), EXCEPTIONAL(1) }
    enum class Mood { CALM, FRIENDLY, NERVOUS, ANNOYED, TIRED, CHEERFUL }
    enum class Character { POLITE, TALKATIVE, GRUFF, ANXIOUS, CHEEKY, PROUD }
    enum class Owner(val says: String) { SELF("È mia, agente."), FATHER("È la barca di mio papà."), FRIEND("Me l'ha prestata un amico."), COMPANY("È della ditta per cui lavoro."), RENTAL("L'ho noleggiata stamattina."), NOBODY("È... di un conoscente.") }
    enum class Licence(val label: String) { NOT_NEEDED("Non richiesta"), VALID("Valida"), EXPIRED("Scaduta"), MISSING("Mai conseguita") }
    enum class Motor(val label: String) { STOCK("Originale"), /** opened up: a 40 that gives 60 */ UNCAPPED("Modificato"), /** a real 60 with its papers */ LEGAL_60("60 CV dichiarati"), /** odd bolts, an honest repair */ REPAIRED("Riparato") }
    /** what they do when the lights come on behind them */
    enum class Reaction { STOPS, LOOKS_FOR_A_SPOT, PRETENDS, COMPLAINS, BREAKS_DOWN, STOPS_THEN_BOLTS, FLEES }
    enum class Trouble(val label: String, val weight: Int) {
        INSURANCE("Assicurazione scaduta", 1), JACKETS("Mancano i giubbotti", 1), LIGHTS("Luci di via guaste", 1), PAPERS_HOME("Documenti dimenticati a casa", 1), PLATE_DIRTY("Targa illeggibile", 1), CROWD("Troppe persone a bordo", 1),
        LICENCE_EXPIRED("Patente nautica scaduta", 2), UNCAPPED("Motore modificato", 2), TIPSY("Alcol oltre il limite", 2), NO_LICENCE("Senza patente nautica", 2),
        STOLEN("Barca rubata", 3), DRUNK("Ubriaco al timone", 3), FALSE_PAPERS("Documenti falsi", 3), WANTED("Persona ricercata", 4), CONTRABAND("Merce di contrabbando", 4), ARMED("Arma a bordo", 5), /** done during the stop itself, never before it */ BRIBERY("Tentata corruzione", 3) }

    var name = ""; var surname = ""; var woman = false; var born = 1980; var from = ""; var foreign = false; var idNumber = ""
    var mood = Mood.CALM; var character = Character.POLITE; var owner = Owner.SELF; var ownerName = ""
    /** g/l */ var alcohol = 0f
    var plate = ""; var bookPlate = ""; var serial = ""; var bookSerial = ""; var declaredHp = 40; var realHp = 40; var motor = Motor.STOCK
    var licence = Licence.VALID; var licenceTo = 0; var insuredTo = 0          // months since year 0
    var aboard = 1; var allowed = 6; var jackets = 6; var lights = true; var readable = true; var papersAboard = true
    /** somebody aboard who could take the wheel */ var soberMate = false; var minor = false; var dog = false
    var going = ""; var coming = ""; var job = ""
    val troubles = ArrayList<Trouble>()
    var reaction = Reaction.STOPS
    val fullName get() = "$name $surname"
    val stolen get() = Trouble.STOLEN in troubles
    val wanted get() = Trouble.WANTED in troubles
    /** over the limit of the regulation (art. 35) */
    val overLimit get() = alcohol > LIMIT
    val worst get() = troubles.maxOfOrNull { it.weight } ?: 0
    fun age(year: Int) = year - born

    /** what doesn't hold together (empty: a person who could exist); the tests ask thousands */
    fun contradictions(year: Int, month: Int): List<String> {
        val o = ArrayList<String>(); val now = year * 12 + month - 1
        fun say(bad: Boolean, t: String) { if (bad) o.add(t) }
        say(age(year) !in 16..90, "${age(year)} years old"); say(name.isEmpty() || surname.isEmpty(), "no name")
        say((plate != bookPlate) != (stolen || Trouble.FALSE_PAPERS in troubles), "plates and story disagree"); say(stolen && owner == Owner.SELF, "stole their own boat")
        say(overLimit != (Trouble.TIPSY in troubles || Trouble.DRUNK in troubles), "alcohol $alcohol and $troubles"); say((motor == Motor.UNCAPPED) != (Trouble.UNCAPPED in troubles), "motor and troubles")
        say(motor == Motor.UNCAPPED && realHp <= declaredHp, "uncapped and no faster"); say(motor != Motor.UNCAPPED && realHp != declaredHp, "power out of nowhere")
        say(declaredHp <= 40 && licence != Licence.NOT_NEEDED && licence != Licence.VALID, "asked for a licence nobody needs"); say(declaredHp > 40 && licence == Licence.NOT_NEEDED, "no licence for $declaredHp hp")
        say((licence == Licence.EXPIRED) != (Trouble.LICENCE_EXPIRED in troubles), "licence"); say((licence == Licence.MISSING) != (Trouble.NO_LICENCE in troubles), "missing licence")
        say((insuredTo < now) != (Trouble.INSURANCE in troubles), "insurance"); say((aboard > allowed) != (Trouble.CROWD in troubles), "crowd"); say((jackets < aboard) != (Trouble.JACKETS in troubles), "jackets")
        say(minor && aboard < 2, "a child alone"); say(soberMate && aboard < 2, "a mate who isn't there"); say(foreign && owner == Owner.FATHER, "a tourist on father's boat")
        say(level == Level.CLEAN && troubles.isNotEmpty(), "clean, with $troubles"); say(level != Level.CLEAN && troubles.isEmpty(), "$level and nothing to find")
        say(level == Level.EXCEPTIONAL && Trouble.ARMED !in troubles, "exceptional without a weapon"); say(age(year) < 18 && (Trouble.WANTED in troubles || Trouble.ARMED in troubles || overLimit), "a minor in that")
        say(reaction == Reaction.FLEES && worst < 2, "flees from nothing"); return o
    }
    companion object { const val LIMIT = 0.5f }
}

object Citizens {
    /** the papers agree with the [n] people who are really seen on the boat */
    fun seen(c: Citizen, n: Int) { if (n < 1 || n == c.aboard) return; c.aboard = n; val T = Citizen.Trouble.JACKETS
        if (Citizen.Trouble.CROWD in c.troubles) { if (n > 1) c.allowed = max(1, n - 1) else { c.troubles.remove(Citizen.Trouble.CROWD); if (T !in c.troubles) c.troubles.add(T) } }; if (Citizen.Trouble.CROWD !in c.troubles) c.allowed = max(c.allowed, n)
        c.jackets = if (T in c.troubles) max(0, min(c.jackets, n - 1)) else max(c.jackets, n); if (n < 2) { c.minor = false; c.soberMate = false }; if (n < 3 && c.minor) c.soberMate = false }

    private val MEN = listOf("Marco", "Luca", "Andrea", "Matteo", "Davide", "Nicola", "Alvise", "Giulio", "Simone", "Tommaso", "Pietro", "Enrico", "Sebastiano", "Zaccaria", "Bepi", "Toni", "Francesco", "Lorenzo", "Riccardo", "Stefano", "Michele", "Paolo", "Giacomo", "Angelo", "Gino", "Leonardo")
    private val WOMEN = listOf("Giulia", "Chiara", "Marta", "Elena", "Francesca", "Silvia", "Anna", "Lucia", "Caterina", "Marina", "Sofia", "Beatrice", "Alessandra", "Paola", "Orsola", "Ilaria", "Valentina", "Teresa", "Irene", "Camilla")
    private val LAST = listOf("Zanon", "Scarpa", "Vianello", "Busetto", "Dal Corso", "Ballarin", "Rossetti", "Furlan", "Marangon", "Penso", "Trevisan", "Gallo", "Zennaro", "Costantini", "Tagliapietra", "Seno", "Rosada", "Barbini", "Moretti", "Nardo", "Bullo", "Boscolo", "Tiozzo", "D'Este", "Memo", "Padoan", "Vio", "Pavan", "Rizzo", "Favaretto", "Molin", "Santi", "Enzo", "Bognolo", "Salviato")
    private class Land(val from: String, val men: List<String>, val women: List<String>, val last: List<String>)
    private val ABROAD = listOf(Land("Germania", listOf("Lukas", "Jan", "Stefan"), listOf("Anna", "Katrin", "Lena"), listOf("Weber", "Schulz", "Becker")), Land("Francia", listOf("Julien", "Pierre", "Hugo"), listOf("Claire", "Camille"), listOf("Martin", "Lefevre", "Moreau")),
        Land("Regno Unito", listOf("James", "Oliver", "Tom"), listOf("Emily", "Kate"), listOf("Harris", "Walker", "Cooper")), Land("Stati Uniti", listOf("Mike", "Ryan", "David"), listOf("Ashley", "Megan"), listOf("Miller", "Johnson", "Davis")),
        Land("Austria", listOf("Florian", "Markus"), listOf("Eva", "Sabine"), listOf("Gruber", "Huber")), Land("Spagna", listOf("Pablo", "Javier"), listOf("Lucía", "Carmen"), listOf("García", "Navarro")))
    private val HOMES = listOf("Cannaregio", "Castello", "Dorsoduro", "Santa Croce", "San Polo", "Giudecca", "Murano", "Burano", "Lido", "Sant'Erasmo", "Pellestrina", "Mestre", "Mira", "Cavallino", "Chioggia", "Sacca Fisola")
    private val JOBS = listOf("pescatore", "falegname", "studente", "studentessa", "pensionato", "cameriere", "idraulico", "infermiera", "maestro d'ascia", "vetraio", "impiegato", "cuoco", "elettricista", "insegnante", "fotografo", "commerciante", "barcaiolo", "disoccupato")
    private val PLACES = listOf("Sant'Erasmo", "le Vignole", "Certosa", "il Lido", "Murano", "Burano", "la Giudecca", "Rialto", "San Francesco del Deserto", "Torcello", "la Sacca Fisola", "il cantiere", "l'Arsenale", "Fusina", "Campalto", "San Giuliano")

    fun level(u: Float): Citizen.Level { var a = u.coerceIn(0f, 0.99999f) * 100f; for (l in Citizen.Level.values()) { if (a < l.share) return l; a -= l.share }; return Citizen.Level.CLEAN }

    /** the person of boat [seed]. [hp]: the motor on the transom; [year], [month] 1-12; [force]: a level for the tests and the hidden menu */
    fun of(seed: Long, hp: Int, length: Float, year: Int, month: Int, night: Boolean = false, force: Citizen.Level? = null): Citizen {
        val r = Random(seed * 6364136223846793005L + 1442695040888963407L); repeat(4) { r.nextInt() }
        val c = Citizen(seed, force ?: level(r.nextFloat())); val now = year * 12 + month - 1; val T = Citizen.Trouble.values().associateBy { it.name }
        fun <A> pick(l: List<A>) = l[r.nextInt(l.size)]
        fun odds(p: Float) = r.nextFloat() < p
        val grave = c.level.ordinal >= Citizen.Level.SERIOUS.ordinal
        c.woman = odds(0.3f); c.foreign = !grave && odds(0.12f)
        if (c.foreign) { val a = pick(ABROAD); c.from = a.from; c.name = pick(if (c.woman) a.women else a.men); c.surname = pick(a.last) } else { c.from = pick(HOMES); c.name = pick(if (c.woman) WOMEN else MEN); c.surname = pick(LAST) }
        c.born = year - (if (grave || c.foreign) 19 + r.nextInt(50) else if (odds(0.06f)) 16 + r.nextInt(2) else 18 + (r.nextFloat().pow(1.3f) * 58).toInt())
        val age = c.age(year)
        c.job = pick(JOBS).let { if (age < 24 && !it.startsWith("stud")) (if (c.woman) "studentessa" else "studente") else if (age > 68) (if (c.woman) "pensionata" else "pensionato") else if (it == "studente" && c.woman) "studentessa" else if (it == "studentessa" && !c.woman) "studente" else it }
        c.idNumber = "C" + ('A' + r.nextInt(26)) + (10000 + r.nextInt(89999)) + ('A' + r.nextInt(26)) + ('A' + r.nextInt(26))
        c.mood = pick(Citizen.Mood.values().toList()); c.character = pick(Citizen.Character.values().toList())      // on purpose apart from everything they may be hiding
        c.going = pick(PLACES); do c.coming = pick(PLACES) while (c.coming == c.going)
        c.plate = "LV ${10000 + r.nextInt(85000)}"; c.bookPlate = c.plate
        c.serial = "${('A' + r.nextInt(26))}${100000 + r.nextInt(899999)}"; c.bookSerial = c.serial
        c.declaredHp = hp; c.realHp = hp
        c.owner = if (c.foreign) Citizen.Owner.RENTAL else pick(listOf(Citizen.Owner.SELF, Citizen.Owner.SELF, Citizen.Owner.SELF, if (age < 45) Citizen.Owner.FATHER else Citizen.Owner.SELF, Citizen.Owner.FRIEND, Citizen.Owner.COMPANY))
        c.allowed = max(2, (length * 1.05f).toInt()); c.aboard = 1 + (if (odds(0.45f)) 1 + r.nextInt(max(1, min(3, c.allowed - 1))) else 0); c.aboard = min(c.aboard, c.allowed); c.jackets = c.allowed
        c.insuredTo = now + r.nextInt(12); c.licenceTo = now + 3 + r.nextInt(100)
        c.licence = if (hp > 40) Citizen.Licence.VALID else if (age >= 18 && odds(0.35f)) Citizen.Licence.VALID else Citizen.Licence.NOT_NEEDED
        c.alcohol = if (age >= 18 && odds(if (night) 0.35f else 0.15f)) (0.05f + 0.4f * r.nextFloat()) else 0f
        c.minor = c.aboard >= 2 && age >= 24 && odds(0.18f); c.dog = odds(0.09f); c.soberMate = c.aboard >= 2 && (!c.minor || c.aboard >= 3) && odds(0.7f)
        if (hp == 60 && odds(0.5f)) c.motor = Citizen.Motor.LEGAL_60 else if (hp <= 60 && odds(0.12f)) c.motor = Citizen.Motor.REPAIRED

        // ---- what there is to find
        fun small(): Citizen.Trouble = pick(listOf("INSURANCE", "JACKETS", "PAPERS_HOME", "PLATE_DIRTY", "LIGHTS") + (if (length < 7.5f) listOf("CROWD") else emptyList())).let { T.getValue(it) }
        fun add(t: Citizen.Trouble) { if (t !in c.troubles) c.troubles.add(t) }
        when (c.level) {
            Citizen.Level.CLEAN -> { }
            Citizen.Level.SMALL -> { add(small()); if (odds(0.3f)) add(small()) }
            Citizen.Level.INVESTIGATE -> { val l = ArrayList<String>(); if (hp in 25..40) { l.add("UNCAPPED"); l.add("UNCAPPED") }; if (hp > 40) { l.add("LICENCE_EXPIRED"); l.add("NO_LICENCE") }; if (age >= 18) l.add("TIPSY"); if (l.isEmpty()) l.add("INSURANCE"); add(T.getValue(pick(l))); if (odds(0.25f)) add(small()) }
            Citizen.Level.SERIOUS -> { add(T.getValue(pick(listOf("STOLEN", "DRUNK", "FALSE_PAPERS")))); if (odds(0.3f)) add(small()) }
            Citizen.Level.HIGH_RISK -> { add(T.getValue(pick(listOf("WANTED", "CONTRABAND", "STOLEN")))); if (odds(0.4f)) add(Citizen.Trouble.FALSE_PAPERS) }
            Citizen.Level.EXCEPTIONAL -> { add(Citizen.Trouble.ARMED); add(if (odds(0.5f)) Citizen.Trouble.WANTED else Citizen.Trouble.STOLEN) }
        }
        // ---- made true
        for (t in c.troubles) when (t) {
            Citizen.Trouble.INSURANCE -> c.insuredTo = now - 1 - r.nextInt(14)
            Citizen.Trouble.CROWD -> { c.aboard = c.allowed + 1 + r.nextInt(3); c.jackets = max(c.jackets, c.aboard) }
            Citizen.Trouble.LIGHTS -> c.lights = false
            Citizen.Trouble.PAPERS_HOME -> c.papersAboard = false
            Citizen.Trouble.PLATE_DIRTY -> c.readable = false
            Citizen.Trouble.LICENCE_EXPIRED -> { c.licence = Citizen.Licence.EXPIRED; c.licenceTo = now - 1 - r.nextInt(30) }
            Citizen.Trouble.NO_LICENCE -> c.licence = Citizen.Licence.MISSING
            Citizen.Trouble.UNCAPPED -> { c.motor = Citizen.Motor.UNCAPPED; c.realHp = (hp * (1.35f + 0.2f * r.nextFloat())).roundToInt() }
            Citizen.Trouble.TIPSY -> c.alcohol = 0.55f + 0.5f * r.nextFloat()
            Citizen.Trouble.DRUNK -> c.alcohol = 1.2f + 1.2f * r.nextFloat()
            Citizen.Trouble.STOLEN -> { c.bookPlate = "LV ${10000 + r.nextInt(85000)}"; if (c.bookPlate == c.plate) c.bookPlate = "LV 99001"; c.owner = pick(listOf(Citizen.Owner.FRIEND, Citizen.Owner.NOBODY, Citizen.Owner.FATHER)); if (odds(0.5f)) c.bookSerial = "Z${100000 + r.nextInt(899999)}" }
            Citizen.Trouble.FALSE_PAPERS -> if (c.bookPlate == c.plate) c.bookPlate = "LV ${10 + r.nextInt(89)}001"
            else -> { }
        }
        if (Citizen.Trouble.JACKETS in c.troubles) c.jackets = max(0, c.aboard - 1 - r.nextInt(2))
        if (c.aboard < 2) { c.minor = false; c.soberMate = false }
        c.ownerName = when (c.owner) { Citizen.Owner.SELF -> c.fullName; Citizen.Owner.FATHER -> pick(MEN) + " " + c.surname; Citizen.Owner.COMPANY -> "Trasporti ${pick(LAST)} snc"; Citizen.Owner.RENTAL -> "Noleggio ${pick(LAST)}"; else -> pick(MEN) + " " + pick(LAST) }
        // ---- when the lights come on
        val u = r.nextFloat(); val R = Citizen.Reaction.values().associateBy { it.name }
        c.reaction = R.getValue(when (c.worst) {
            0, 1 -> if (u < 0.55f) "STOPS" else if (u < 0.78f) "LOOKS_FOR_A_SPOT" else if (u < 0.86f) "PRETENDS" else if (u < 0.97f) "COMPLAINS" else "BREAKS_DOWN"
            2 -> if (u < 0.40f) "STOPS" else if (u < 0.60f) "LOOKS_FOR_A_SPOT" else if (u < 0.76f) "PRETENDS" else if (u < 0.92f) "COMPLAINS" else if (u < 0.97f) "STOPS_THEN_BOLTS" else "FLEES"
            3 -> if (u < 0.34f) "STOPS" else if (u < 0.52f) "PRETENDS" else if (u < 0.64f) "COMPLAINS" else if (u < 0.80f) "STOPS_THEN_BOLTS" else "FLEES"
            else -> if (u < 0.16f) "STOPS" else if (u < 0.28f) "PRETENDS" else if (u < 0.52f) "STOPS_THEN_BOLTS" else "FLEES"
        })
        return c
    }
}
