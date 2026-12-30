// A stop, once you are alongside: what you ask, look at and measure; what each thing takes, brings out and proves; and the
// decision, which has to stand on what you found - not on what is true. Whoever is stopped is a core/Citizen and stays the same
// person: they remember being asked, they get impatient, they lie about what they hide and tell the truth about the rest.
// Pure logic; the lines are in assets/jobs/police_lines.txt.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

object PatrolLines {
    private val map = HashMap<String, ArrayList<String>>(); val size get() = map.values.sumOf { it.size }
    val keys: Set<String> get() = map.keys
    fun parse(text: String) { map.clear(); for (l in text.lines()) { if (l.isBlank() || l.startsWith("#")) continue; val i = l.indexOf('|'); if (i > 0) map.getOrPut(l.substring(0, i).trim()) { ArrayList() }.add(l.substring(i + 1).trim()) } }
    /** a line for the first of [keys] that has any, never one of [said] while there are others */
    fun pick(r: Random, said: MutableSet<String>, vararg keys: String): String {
        for (k in keys) { val l = map[k] ?: continue; val fresh = l.filter { it !in said }; val t = (fresh.ifEmpty { l }).let { it[r.nextInt(it.size)] }; said.add(t); return t }
        return "..."
    }
}

class PatrolCheck(val c: Citizen, private val year: Int, month: Int, /** km/h measured over the limit, 0: not stopped for that */ val overBy: Float = 0f, val night: Boolean = false, /** they have met you before */ val again: Boolean = false, /** and how it ended then */ val before: Verdict? = null, private val rnd: Random = Random(c.seed xor 0x7a11L)) {
    enum class Act(val label: String, val group: Int, /** seconds */ val takes: Float, /** walk to: 0 the driver, 1 the stern, 2 anywhere aboard, 3 your own boat */ val where: Int) {
        REASON("Perché ti ho fermato", 0, 2.2f, 0), WHERE("Da dove viene?", 0, 2.4f, 0), WHOSE("Di chi è la barca?", 0, 2.4f, 0), DRINK("Ha bevuto?", 0, 2.4f, 0), MOTOR("E il motore?", 0, 2.4f, 0), PASSENGER("Parla col passeggero", 0, 3f, 2), /** what doesn't add up, put to them */ PRESS("Insisti", 0, 3f, 0),
        DOCUMENTS("Documenti", 1, 4.5f, 0), BREATH("Etilometro", 1, 7f, 0), JACKETS("Conta i giubbotti", 1, 3.5f, 2), LIGHTS("Prova le luci", 1, 2.5f, 2), PLATE("Targa e telaio", 1, 3.5f, 1), ENGINE("Apri la calandra", 1, 8f, 1), SEARCH("Perquisisci", 1, 9f, 2),
        PERSON("Persona in centrale", 2, 5f, 3), BOAT("Barca in centrale", 2, 5f, 3), EXAM("Esame tecnico del motore", 2, 3f, 3)
    }
    enum class Verdict(val label: String) { RELEASE("Lascia andare"), WARN("Avvertimento"), FINE("Verbale"), GROUND("Vieta di ripartire"), SEIZE("Sequestra la barca"), ARREST("Arresta") }
    /** something found: [proof] it stands up; without it, a suspicion to follow */
    class Finding(val trouble: Citizen.Trouble?, val text: String, val proof: Boolean, val at: Act) { /** put to them, and there was a good reason for it */ var cleared = false; internal var pressed = false }
    class Said(val who: String, val text: String, val you: Boolean = false, /** the line's key: what kind of thing it is (core/Demeanour) */ val topic: String = "")
    /** how you talk to them. It works differently on different people */
    enum class Tone(val label: String) { SOFT("Gentile"), PLAIN("Normale"), HARD("Duro") }
    var tone = Tone.PLAIN
    /** what weighs on them, -0.3 .. 0.7: your tone, and how much has come out */
    var pressure = 0f; private set
    /** something they, or somebody aboard, does or asks: you answer before going on */
    enum class Turn { BRIBE, LAWYER, HURRY, DUMP, FILM, CHILD, KNOWS, SICK }
    class Ask(val turn: Turn, val text: String, val options: List<String>) { var t = 0f }
    var ask: Ask? = null; private set
    private val turns = HashSet<Turn>(); private var manners = 0f
    /** you took the money */ var corrupt = false; private set
    /** for the ear, taken by the game: 1 something thrown in the water, 2 the blue lamps for a child */ var sound = 0
    /** what the documents show, for you to read and compare */
    class Paper(val title: String, val rows: List<Pair<String, String>>)

    val log = ArrayList<Said>(); val findings = ArrayList<Finding>(); val papers = ArrayList<Paper>(); val done = HashSet<Act>()
    private val said = HashSet<String>(); private val T = Citizen.Trouble.values().associateBy { it.name }; private val now = year * 12 + month - 1
    var doing: Act? = null; private set; var doingT = 0f; private set; /** on a friend's phone: only the hands go on */ fun drift(dt: Float) { if (doing != null) doingT += dt }
    /** 1 calm .. 0 has had enough */
    var patience = when (c.character) { Citizen.Character.POLITE -> 1.2f; Citizen.Character.GRUFF -> 0.75f; Citizen.Character.PROUD -> 0.85f; else -> 1f }; private set
    /** they are waiting for the technical exam: a clear answer comes later */
    var examAsked = false; private set
    var refusedBreath = false; private set
    var clock = 0f; private set
    private var idle = 0f; private var idles = 0
    fun has(t: Citizen.Trouble) = t in c.troubles
    fun proven(t: Citizen.Trouble) = findings.any { it.trouble == t && it.proof }

    private fun line(vararg k: String): String {
        val ch = c.character.name
        val ks = if (c.foreign) k.flatMap { listOf("${LANG[c.from] ?: "en"}.$it", "en.$it", "en.${it.substringBefore('.')}") } else k.flatMap { listOf("$it.$ch", it) }.let { l -> if (rnd.nextFloat() < 0.55f) l else l.filter { !it.endsWith(".$ch") } + l }
        return PatrolLines.pick(rnd, said, *ks.toTypedArray()).replace("{n}", c.fullName).replace("{o}", c.ownerName).replace("{c}", c.coming).replace("{g}", c.going).replace("{j}", c.job).replace("{a}", if (c.woman) "a" else "o")
    }
    private fun they(vararg k: String, who: String = c.name) { val t = line(*k); if (t != "..." && log.lastOrNull()?.text != t) log.add(Said(who, t, topic = k[0])) }
    private fun you(t: String) { log.add(Said("Tu", t, true)) }
    private fun find(t: Citizen.Trouble?, text: String, proof: Boolean, at: Act) { if (findings.none { it.trouble == t && it.text == text }) findings.add(Finding(t, text, proof, at)) }

    fun open() { you("Buongiorno, Polizia locale. Un controllo."); if (again) { if (before == null) they("again") else they("again.${if (before == Verdict.RELEASE) "free" else if (before == Verdict.WARN) "warned" else "fined"}", "again") } else they("hello"); if (rnd.nextFloat() < 0.4f) they("mood.${c.mood.name}"); if (c.dog && rnd.nextFloat() < 0.7f) they("dog") }
    /** what can be done now */
    fun can(a: Act) = doing == null && ask == null && when (a) {
        Act.PRESS -> toPress != null
        Act.PASSENGER -> c.aboard > 1 && a !in done; Act.PERSON -> Act.DOCUMENTS in done && a !in done; Act.BOAT -> c.readable || Act.PLATE in done; Act.EXAM -> Act.ENGINE in done && !examAsked && c.declaredHp <= 60
        Act.SEARCH -> a !in done; Act.BREATH -> a !in done && c.age(year) >= 14; else -> a !in done
    } && !(a == Act.BOAT && a in done)
    fun start(a: Act): Boolean {
        if (!can(a)) return false
        when (tone) { Tone.SOFT -> { patience = min(1.4f, patience + 0.035f); pressure = max(-0.3f, pressure - 0.03f) }; Tone.HARD -> { patience -= if (c.character == Citizen.Character.GRUFF || c.character == Citizen.Character.PROUD) 0.08f else 0.045f; pressure = min(0.7f, pressure + 0.09f) }; else -> { } }
        doing = a; doingT = 0f; idle = 0f
        you(when (a) {
            Act.REASON -> if (overBy > 0f) "L'ho fermata perché andava troppo forte: ${overBy.roundToInt()} chilometri orari oltre il limite." else "È un normale controllo, ci vuole poco."
            Act.WHERE -> "Da dove viene, e dove va?"; Act.WHOSE -> "Di chi è questa barca?"; Act.DRINK -> "Ha bevuto qualcosa oggi?"; Act.MOTOR -> "Che motore monta?"; Act.PASSENGER -> "E lei? È come dice ${c.name}?"
            Act.DOCUMENTS -> "Documenti suoi e della barca, per favore."; Act.BREATH -> "Le chiedo di soffiare qui dentro, forte e a lungo."; Act.JACKETS -> "Mi fa vedere i giubbotti di salvataggio?"; Act.LIGHTS -> "Mi accenda le luci di via."
            Act.PLATE -> "Controllo la targa e il telaio."; Act.ENGINE -> "Spenga il motore, per favore. Devo aprire la calandra."; Act.SEARCH -> "Devo controllare cosa trasporta."
            Act.PRESS -> put(toPress!!)
            Act.PERSON -> "Centrale, un controllo su ${c.fullName}, nato nel ${c.born}."; Act.BOAT -> "Centrale, controllo targa ${c.plate}."; Act.EXAM -> "Il motore va controllato dai tecnici in sede."
        }); return true
    }
    /** one frame; true when something new was said or found */
    fun update(dt: Float): Boolean {
        clock += dt; val a = doing
        ask?.let { q -> q.t += dt; if (q.t > 22f) { answer(q.options.size - 1); return true }; return false }
        if (a == null) {
            idle += dt; if (idle > 14f + idles * 9f) { idle = 0f; idles++; patience -= 0.08f; they("wait"); if (c.minor && rnd.nextFloat() < 0.4f) they("minor", who = "Bambino"); return true }; return false
        }
        doingT += dt; if (doingT < a.takes) return false
        doing = null; done.add(a); patience -= 0.03f + a.takes * 0.006f; result(a); turn(a); return true
    }
    private fun result(a: Act) {
        val drank = c.alcohol > 0f; val I = Citizen.Trouble.values()
        when (a) {
            Act.REASON -> { they(if (overBy > 0f) "reason.speed" else if (!c.lights && night) "reason.lights" else "reason.routine") }
            Act.WHERE -> { they("where"); if (c.worst >= 4) find(null, "Si contraddice sul percorso", false, a) else if (c.mood == Citizen.Mood.NERVOUS && rnd.nextFloat() < 0.3f) find(null, "Risponde a fatica, agitato", false, a) }
            Act.WHOSE -> { they("whose.${c.owner.name}"); if (c.owner == Citizen.Owner.NOBODY) find(null, "Non sa dire bene di chi è la barca", false, a) }
            Act.DRINK -> { they(if (c.overLimit) "drink.lie" else if (drank) "drink.little" else "drink.none"); if (c.overLimit) find(null, if (c.alcohol > 1.1f) "Parla impastato, odore forte di alcol" else "Un certo odore di alcol", false, a) else if (drank) find(null, "Ammette di aver bevuto poco", false, a) }
            Act.MOTOR -> { if (c.motor == Citizen.Motor.UNCAPPED && overBy > 6f) find(null, "Con ${c.declaredHp} CV non si va così forte", false, a); they(when (c.motor) { Citizen.Motor.STOCK -> "motor.stock"; Citizen.Motor.UNCAPPED -> "motor.lie"; Citizen.Motor.LEGAL_60 -> "motor.legal"; Citizen.Motor.REPAIRED -> "motor.repaired" }) }
            Act.PRESS -> press()
            Act.PASSENGER -> {
                val k = when { c.overLimit && rnd.nextFloat() < 0.7f -> "passenger.drink"; has(T.getValue("STOLEN")) -> "passenger.owner"; c.motor == Citizen.Motor.UNCAPPED && rnd.nextFloat() < 0.6f -> "passenger.motor"; c.worst >= 4 -> if (rnd.nextFloat() < 0.5f) "passenger.nervous" else "passenger.route"; else -> "passenger.agree" }
                they(k, who = "Passeggero"); if (k != "passenger.agree") find(null, "Il passeggero racconta un'altra versione", false, a)
            }
            Act.DOCUMENTS -> {
                they(if (!c.papersAboard) "docs.home" else if (has(T.getValue("FALSE_PAPERS")) || has(T.getValue("STOLEN"))) "docs.bad" else "docs.ok")
                if (!c.papersAboard) find(T["PAPERS_HOME"], "Documenti non a bordo", true, a)
                else {
                    val m = { x: Int -> "%02d/%d".format(x % 12 + 1, x / 12) }
                    papers.add(Paper("CARTA D'IDENTITÀ", listOf("Nome" to c.fullName, "Nato nel" to "${c.born}", "Residenza" to c.from, "Numero" to c.idNumber)))
                    papers.add(Paper("PATENTE NAUTICA", if (c.licence == Citizen.Licence.NOT_NEEDED) listOf("Motore dichiarato" to "${c.declaredHp} CV", "Patente" to "non richiesta fino a 40 CV") else if (c.licence == Citizen.Licence.MISSING) listOf("Patente" to "non presentata") else listOf("Intestata a" to c.fullName, "Valida fino a" to m(c.licenceTo))))
                    papers.add(Paper("DICHIARAZIONE DI POTENZA", listOf("Potenza" to "${c.declaredHp} CV", "Matricola motore" to c.bookSerial)))
                    papers.add(Paper("LIBRETTO E ASSICURAZIONE", listOf("Proprietario" to c.ownerName, "Targa" to c.bookPlate, "Assicurata fino a" to m(c.insuredTo), "Persone ammesse" to "${c.allowed}")))
                    if (has(T.getValue("INSURANCE"))) find(T["INSURANCE"], "Assicurazione scaduta (${m(c.insuredTo)})", true, a)
                    if (has(T.getValue("LICENCE_EXPIRED"))) find(T["LICENCE_EXPIRED"], "Patente scaduta (${m(c.licenceTo)})", true, a)
                    if (has(T.getValue("NO_LICENCE"))) find(T["NO_LICENCE"], "Serve la patente per ${c.declaredHp} CV e non c'è", true, a)
                    if (has(T.getValue("FALSE_PAPERS"))) find(null, "La carta sembra strana, i caratteri non sono uguali", false, a)
                }
                if (has(T.getValue("CROWD"))) find(T["CROWD"], "A bordo in ${c.aboard}, ammessi ${c.allowed}", true, a)
            }
            Act.BREATH -> {
                val refuse = c.overLimit && c.age(year) >= 18 && rnd.nextFloat() < (if (c.character == Citizen.Character.GRUFF || c.character == Citizen.Character.PROUD) 0.32f else 0.12f)
                if (refuse) { they("breath.refuse"); refusedBreath = true; find(T[if (has(T.getValue("DRUNK"))) "DRUNK" else "TIPSY"], "Ha rifiutato l'etilometro: vale come positivo", true, a) }
                else { if (c.overLimit && rnd.nextFloat() < 0.35f) { they("breath.fail"); you("Più forte, senza fermarsi. Ancora.") } else they(if (c.overLimit) "breath.bad" else "breath.ok")
                    val r = "%.2f".format(java.util.Locale.ITALY, c.alcohol); if (c.overLimit) find(T[if (has(T.getValue("DRUNK"))) "DRUNK" else "TIPSY"], "Etilometro: $r g/l, limite 0,50", true, a) else find(null, "Etilometro: $r g/l, nei limiti", true, a) }
            }
            Act.JACKETS -> { val b = has(T.getValue("JACKETS")); they(if (b) "jackets.bad" else "jackets.ok"); if (b) find(T["JACKETS"], "Giubbotti: ${c.jackets} per ${c.aboard} persone", true, a) else find(null, "Giubbotti per tutti", true, a); if (has(T.getValue("CONTRABAND")) || has(T.getValue("ARMED"))) find(null, "Un telo copre qualcosa a poppa, e lui lo guarda", false, a) }
            Act.LIGHTS -> { they(if (c.lights) "lights.ok" else "lights.bad"); if (!c.lights) find(T["LIGHTS"], "Luci di via guaste", true, a) else find(null, "Luci funzionanti", true, a) }
            Act.PLATE -> {
                if (!c.readable) find(T["PLATE_DIRTY"], "Targa illeggibile, ripulita: ${c.plate}", true, a) else find(null, "Targa sullo scafo: ${c.plate}", true, a)
                if (Act.DOCUMENTS in done && c.papersAboard && c.plate != c.bookPlate) find(T[if (has(T.getValue("STOLEN"))) "STOLEN" else "FALSE_PAPERS"], "La targa non è quella del libretto (${c.bookPlate})", true, a)
                find(null, "Matricola sul motore: ${c.serial}", true, a); if (Act.DOCUMENTS in done && c.papersAboard && c.serial != c.bookSerial) find(T["STOLEN"], "Matricola diversa dalla dichiarazione (${c.bookSerial})", true, a)
            }
            Act.ENGINE -> {
                they(if (c.motor == Citizen.Motor.UNCAPPED) "engine.bad" else "engine.yes")
                when (c.motor) {
                    Citizen.Motor.UNCAPPED -> { find(null, "Manca la flangia che limita l'aspirazione, viti segnate di fresco", false, a); if (c.realHp >= c.declaredHp * 1.5f) find(null, "Centralina senza sigillo", false, a) }
                    Citizen.Motor.REPAIRED -> { find(null, "Viti nuove e guarnizione rifatta: riparazione o modifica?", false, a) }
                    Citizen.Motor.LEGAL_60 -> find(null, "Targhetta 60 CV, sigilli al loro posto", true, a); else -> find(null, "Sigilli al loro posto, tutto originale", true, a)
                }
                they("engine.after")
            }
            Act.SEARCH -> {
                val hot = c.worst >= 4 || has(T.getValue("STOLEN")); they(if (hot) "search.bad" else "search.yes")
                if (has(T.getValue("CONTRABAND"))) find(T["CONTRABAND"], "Stecche di sigarette senza bollo sotto il telo", true, a); if (has(T.getValue("ARMED"))) find(T["ARMED"], "Una pistola nel gavone", true, a); if (!hot) find(null, "Niente di strano a bordo", true, a)
                if (!cause) patience -= 0.25f
            }
            Act.PERSON -> { log.add(Said("Centrale", if (has(T.getValue("WANTED"))) "Pattuglia uno, attenzione: ${c.surname} è ricercato. Procedete con cautela." else if (has(T.getValue("FALSE_PAPERS"))) "Il numero ${c.idNumber} non risulta. Documento non valido." else if (c.licence == Citizen.Licence.EXPIRED) "${c.fullName}: nessun precedente, ma la patente nautica è scaduta." else if (c.licence == Citizen.Licence.MISSING) "${c.fullName}: nessun precedente. Non risulta nessuna patente nautica." else "Nessuna segnalazione su ${c.fullName}."))
                if (has(T.getValue("LICENCE_EXPIRED"))) find(T["LICENCE_EXPIRED"], "Patente scaduta, confermato dalla centrale", true, a); if (has(T.getValue("NO_LICENCE"))) find(T["NO_LICENCE"], "Nessuna patente, confermato dalla centrale", true, a)
                if (has(T.getValue("WANTED"))) find(T["WANTED"], "Ricercato, confermato dalla centrale", true, a); if (has(T.getValue("FALSE_PAPERS"))) find(T["FALSE_PAPERS"], "Documento inesistente, confermato dalla centrale", true, a) }
            Act.BOAT -> { log.add(Said("Centrale", if (has(T.getValue("STOLEN"))) "La targa ${c.plate} risulta rubata tre giorni fa." else if (has(T.getValue("INSURANCE"))) "${c.plate}: proprietario ${c.ownerName}, assicurazione scaduta." else "${c.plate}: proprietario ${c.ownerName}, nessuna denuncia."))
                if (has(T.getValue("STOLEN"))) find(T["STOLEN"], "Barca rubata, confermato dalla centrale", true, a); if (has(T.getValue("INSURANCE"))) find(T["INSURANCE"], "Assicurazione scaduta, confermato", true, a) }
            Act.EXAM -> { examAsked = true; if (c.motor == Citizen.Motor.UNCAPPED) find(T["UNCAPPED"], "Esame tecnico: ${c.realHp} CV su ${c.declaredHp} dichiarati", true, a) else find(null, "Esame tecnico: motore regolare", true, a) }
        }
        if (I.isEmpty()) return
    }
    // ---------------------------------------------------------------- what doesn't add up, put to them
    /** the next thing to insist on; null: nothing left */
    val toPress get() = findings.firstOrNull { it.trouble == null && !it.proof && !it.pressed && !it.cleared }
    private fun put(f: Finding) = when (f.at) { Act.WHERE -> "Mi spieghi meglio: da dove viene, di preciso?"; Act.WHOSE -> "Mi dica bene di chi è questa barca."; Act.DRINK -> "Si sente l'odore da qui. Quanto ha bevuto?"; Act.MOTOR, Act.ENGINE -> "Questo motore non mi convince. Cosa avete fatto qui?"
        Act.PASSENGER -> "Il suo amico mi ha detto un'altra cosa."; Act.JACKETS -> "Che cosa c'è sotto quel telo?"; Act.DOCUMENTS -> "Questa carta ha qualcosa di strano. Me la spiega?"; else -> "C'è qualcosa che non torna. Mi aiuti a capire." }
    /** the truth a suspicion hides, null: nothing - an anxious person, an honest repair, one glass */
    private fun behind(f: Finding): Citizen.Trouble? {
        fun first(vararg n: Citizen.Trouble) = n.firstOrNull { it in c.troubles && !proven(it) }
        val A = Citizen.Trouble.values()
        return when (f.at) { Act.WHOSE -> first(Citizen.Trouble.STOLEN); Act.DRINK -> first(Citizen.Trouble.DRUNK, Citizen.Trouble.TIPSY); Act.MOTOR, Act.ENGINE -> first(Citizen.Trouble.UNCAPPED); Act.DOCUMENTS -> first(Citizen.Trouble.FALSE_PAPERS); Act.JACKETS -> first(Citizen.Trouble.CONTRABAND, Citizen.Trouble.ARMED)
            Act.PASSENGER, Act.WHERE -> first(Citizen.Trouble.DRUNK, Citizen.Trouble.TIPSY, Citizen.Trouble.STOLEN, Citizen.Trouble.UNCAPPED, Citizen.Trouble.CONTRABAND, Citizen.Trouble.WANTED, Citizen.Trouble.ARMED); else -> first(*A) } }
    private fun press() {
        val f = toPress ?: return; f.pressed = true; val h = behind(f); val ch = c.character
        if (h == null) { f.cleared = true; they("press.innocent.${f.at.name}", "press.innocent"); if (tone == Tone.HARD) patience -= 0.08f; return }
        // a kind word opens some, a hard one others; what costs them dearest comes out last
        val p = 0.30f + 0.45f * pressure + (when (tone) { Tone.SOFT -> if (ch == Citizen.Character.ANXIOUS || ch == Citizen.Character.POLITE || ch == Citizen.Character.TALKATIVE) 0.28f else 0.05f; Tone.HARD -> if (ch == Citizen.Character.ANXIOUS || ch == Citizen.Character.CHEEKY) 0.22f else -0.12f; else -> 0.08f }) - 0.13f * max(0, h.weight - 2)
        if (rnd.nextFloat() < p) { they("press.confess.${h.name}", "press.confess"); find(h, "Ammette: ${h.label.lowercase()}", true, Act.PRESS); patience += 0.05f }
        else if (tone == Tone.HARD && (ch == Citizen.Character.GRUFF || ch == Citizen.Character.PROUD || ch == Citizen.Character.CHEEKY)) { they("press.angry"); patience -= 0.15f; pressure = min(0.7f, pressure + 0.05f) }
        else { they("press.deny"); pressure = min(0.7f, pressure + 0.06f) }
    }

    // ---------------------------------------------------------------- what they come out with
    private fun ask(t: Turn, vararg o: String, who: String = c.name) { turns.add(t); they("turn.${t.name}", who = who); ask = Ask(t, log.last().text, o.toList()) }
    private fun turn(a: Act) {
        if (ask != null || turns.size >= 2 && a.where != 3) return
        fun odds(p: Float) = rnd.nextFloat() < p
        val w = c.worst; val ch = c.character; val goods = (Citizen.Trouble.CONTRABAND in c.troubles || Citizen.Trouble.ARMED in c.troubles) && Act.SEARCH !in done
        // your back is turned while you talk to the room
        if (a.where == 3 && goods && Turn.DUMP !in turns && odds(0.6f)) { turns.add(Turn.DUMP); sound = 1; log.add(Said("Collega", "Ha buttato qualcosa in acqua! Sta affondando piano.", topic = "colleague")); ask = Ask(Turn.DUMP, log.last().text, listOf("Recuperalo subito", "Lascia stare")); return }
        if (c.minor && Turn.CHILD !in turns && odds(0.28f)) { ask(Turn.CHILD, "Accendi i lampeggianti", "Un'altra volta", who = "Bambino"); return }
        if (Turn.BRIBE !in turns && proofs.any { it.weight >= 2 } && !c.foreign && ch != Citizen.Character.POLITE && odds(0.13f)) { ask(Turn.BRIBE, "Rifiuta", "Mettilo a verbale", "Prendi i soldi"); return }
        if (a == Act.DOCUMENTS && ch == Citizen.Character.PROUD && !c.foreign && Turn.KNOWS !in turns && odds(0.35f)) { ask(Turn.KNOWS, "Buon per lei. Continuiamo", "Allora può andare"); return }
        if (w >= 2 && a.group == 1 && (ch == Citizen.Character.PROUD || ch == Citizen.Character.GRUFF) && Turn.LAWYER !in turns && odds(0.2f)) { ask(Turn.LAWYER, "Certo, chiami pure", "Prima finiamo qui"); return }
        if (c.aboard > 1 && w == 0 && a.group == 0 && Turn.SICK !in turns && c.seed % 23L == 0L) { ask(Turn.SICK, "Chiama il 118", "Andate, subito!", "Prima i documenti"); return }
        if (c.aboard > 1 && patience < 0.8f && Turn.FILM !in turns && odds(0.06f)) { ask(Turn.FILM, "È un suo diritto", "Metta via il telefono", who = "Passeggero"); return }
        if (clock > 14f && patience < 0.95f && Turn.HURRY !in turns && odds(0.05f)) { ask(Turn.HURRY, "Faccio in fretta", "Deve aspettare") }
    }
    /** option [o] of what was asked */
    fun answer(o: Int): Boolean {
        val q = ask ?: return false; if (o !in q.options.indices) return false
        ask = null; idle = 0f
        when (q.turn) {
            Turn.BRIBE -> when (o) { 0 -> { you("Rimetta via quei soldi. E in fretta."); they("sorry"); pressure = min(0.7f, pressure + 0.1f) }
                1 -> { you("Questa è tentata corruzione, e finisce a verbale."); they("bribe.caught"); find(Citizen.Trouble.BRIBERY, "Ha offerto soldi per chiudere un occhio", true, Act.REASON); manners += 0.08f }
                else -> { you("...Va bene. Metta qui."); they("bribe.taken"); corrupt = true; patience = 1.2f } }
            Turn.LAWYER -> if (o == 0) { you("Certo, chiami pure. Intanto finisco qui."); they("thanks"); patience += 0.2f; manners += 0.03f } else { you("Dopo. Prima finiamo il controllo."); patience -= 0.12f }
            Turn.HURRY -> if (o == 0) { you("Ancora un minuto e abbiamo finito."); they("thanks"); patience += 0.18f } else { you("Il controllo dura quello che deve durare."); they("wait"); patience -= 0.12f; pressure = min(0.7f, pressure + 0.05f) }
            Turn.DUMP -> if (o == 0) { you("Prendi il mezzo marinaio, presto!"); val t = if (Citizen.Trouble.ARMED in c.troubles) Citizen.Trouble.ARMED else Citizen.Trouble.CONTRABAND
                find(t, if (t == Citizen.Trouble.ARMED) "Ripescata dall'acqua: una pistola in un sacchetto" else "Ripescato dall'acqua: un pacco di sigarette senza bollo", true, Act.SEARCH); they("search.bad"); manners += 0.05f } else { find(null, "Ha buttato qualcosa in acqua: non sapremo mai cosa", false, Act.JACKETS) }
            Turn.FILM -> if (o == 0) { you("Riprenda pure, stiamo facendo il nostro lavoro."); they("film.ok", who = "Passeggero"); patience += 0.1f; manners += 0.04f } else { you("Metta via quel telefono."); they("film.no", who = "Passeggero"); patience -= 0.15f; manners -= 0.08f }
            Turn.CHILD -> if (o == 0) { you("Guarda bene, eh? Pronto?"); sound = 2; they("child.yes", who = "Bambino"); patience = min(1.4f, patience + 0.35f); manners += 0.05f } else { you("Adesso devo lavorare, un'altra volta."); they("child.no", who = "Bambino") }
            Turn.KNOWS -> if (o == 0) { you("Buon per lei. Allora sa che i controlli li facciamo a tutti."); they("knows.ok"); manners += 0.05f; patience -= 0.04f } else { you("Ah... allora può andare."); they("knows.free"); manners -= 0.3f }
            Turn.SICK -> when (o) { 0 -> { you("Centrale, serve un'idroambulanza alla nostra posizione!"); they("sick.thanks"); manners += 0.2f }; 1 -> { you("Andate! Avviso io l'ospedale."); they("sick.thanks"); manners += 0.15f }; else -> { you("Prima mi serve un documento."); they("sick.no"); manners -= 0.35f; patience -= 0.3f } }
        }
        return true
    }

    /** a reason to search a boat: something already found or a gravely wrong answer */
    val cause get() = findings.any { it.trouble != null && it.trouble.weight >= 3 } || findings.count { it.trouble == null && !it.proof && !it.cleared } >= 2

    /** what is in hand (proofs), the worst first */
    val proofs get() = findings.filter { it.proof && it.trouble != null }.map { it.trouble!! }.distinct().sortedByDescending { it.weight }
    /** what the proofs allow; everything milder is allowed too, and shown */
    fun allowed(v: Verdict): Boolean { val w = proofs.firstOrNull()?.weight ?: 0; return when (v) { Verdict.RELEASE -> true; Verdict.WARN -> w >= 1 || overBy > 0f; Verdict.FINE -> w >= 1 || overBy > 0f; Verdict.GROUND -> w >= 2; Verdict.SEIZE -> w >= 2; Verdict.ARREST -> w >= 3 } }
    /** how well a decision fits: [score] -1..1 for the standing, [pay] 0.6..1.15 of the task's worth, and why */
    class Outcome(val score: Float, val pay: Float, val stars: Int, val why: String, val fine: Int, val missed: List<Citizen.Trouble>)
    fun decide(v: Verdict): Outcome {
        val p = proofs; val w = p.firstOrNull()?.weight ?: 0; val missed = c.troubles.filter { it !in p }
        val fine = if (v == Verdict.FINE || v == Verdict.GROUND || v == Verdict.SEIZE) p.sumOf { FINES[it] ?: 0 } + (if (overBy > 0f) (if (overBy > 20f) 220 else if (overBy > 10f) 140 else 80) else 0) else 0
        they(when (v) { Verdict.RELEASE -> "free"; Verdict.WARN -> "warn"; Verdict.FINE -> "fine"; Verdict.GROUND -> if (c.soberMate) "stop.mate" else "stop"; Verdict.SEIZE -> "seize"; Verdict.ARREST -> if (w >= 3) "arrest" else "arrest.wrong" })
        if (corrupt) return Outcome(-1f, 0.6f, 1, "Hai preso dei soldi, e in ufficio lo sanno già", 0, missed)
        if (!allowed(v)) return Outcome(if (v == Verdict.ARREST) -0.9f else -0.5f, 0.6f, 1, if (v == Verdict.ARREST) "Arresto senza prove" else "Decisione senza prove", 0, missed)
        val best = when (w) { 0 -> if (overBy > 0f) setOf(Verdict.FINE, Verdict.WARN) else setOf(Verdict.RELEASE); 1 -> if (p.size == 1 && overBy < 10f) setOf(Verdict.WARN, Verdict.FINE) else setOf(Verdict.FINE)
            2 -> if (Citizen.Trouble.UNCAPPED in p) setOf(Verdict.SEIZE) else setOf(Verdict.GROUND, Verdict.FINE); 3 -> if (Citizen.Trouble.DRUNK in p && Citizen.Trouble.STOLEN !in p) setOf(Verdict.GROUND, Verdict.SEIZE) else setOf(Verdict.ARREST); else -> setOf(Verdict.ARREST) }
        val worstMissed = missed.maxOfOrNull { it.weight } ?: 0; val good = v in best
        var s = if (good) 0.2f else if (v.ordinal > best.maxOf { it.ordinal }) -0.35f else -0.25f; if (good && worstMissed >= 3) s = -0.1f else if (good && worstMissed == 2) s = 0.05f; if (patience < 0f) s -= 0.1f; if (Act.SEARCH in done && w < 3 && !cause) s -= 0.2f
        s += manners
        val why = when { !good && v.ordinal > best.maxOf { it.ordinal } -> "Troppo severo per quello che hai trovato"; !good -> "Troppo poco per quello che hai trovato"; worstMissed >= 2 -> "Decisione giusta, ma ti è sfuggito: ${missed.maxByOrNull { it.weight }!!.label.lowercase()}"; w == 0 && overBy <= 0f -> "Controllo pulito, fatto bene"; else -> "Decisione giusta" }
        // thoroughness is worth something even when there is nothing to find; nothing is paid by the fine
        val care = min(1f, done.count { it != Act.REASON } / 5f)
        return Outcome(s, ((if (good) 0.85f else 0.7f) + 0.25f * care).coerceIn(0.6f, 1.15f), (if (good) (if (worstMissed >= 2) 3 else 4 + (if (care > 0.7f) 1 else 0)) else 2), why, fine, missed)
    }
    companion object { /** some speak their own language first */ private val LANG = mapOf("Germania" to "de", "Austria" to "de", "Francia" to "fr", "Spagna" to "es"); val FINES = mapOf(Citizen.Trouble.BRIBERY to 0, Citizen.Trouble.INSURANCE to 250, Citizen.Trouble.JACKETS to 150, Citizen.Trouble.LIGHTS to 120, Citizen.Trouble.PAPERS_HOME to 50, Citizen.Trouble.PLATE_DIRTY to 60, Citizen.Trouble.CROWD to 180, Citizen.Trouble.LICENCE_EXPIRED to 300, Citizen.Trouble.UNCAPPED to 500, Citizen.Trouble.TIPSY to 400, Citizen.Trouble.NO_LICENCE to 600, Citizen.Trouble.DRUNK to 900) }
}
