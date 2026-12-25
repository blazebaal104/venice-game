// One event as it is on the spot: who stands where, who did it, who lies, what can be found, and what you have done about it. Everything follows from the
// event's own number and the set of what was done ("talk:2", "search:0", ...), so two phones that know both see the same, whatever came first; only one of them
// (the owner) decides what happens by the clock. There is always somebody or something there, and always an end: whoever drives off, or waits for ever, ends it too.
// Pure logic: jobs/SceneRun plays it, render/SceneArt draws it, ui/SceneHud asks. No Android, no GL.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class SceneEvent(val id: String, val kind: SceneKind, val seed: Long, /** the mooring point it is at */ val at: CallPoint, val spots: List<FloatArray>, val twist: Twist = Twist.NONE, val saga: Saga? = null, val chapter: Int = 0) {
    enum class Role(val label: String) { VICTIM("Ha chiamato"), CULPRIT("Presente"), WITNESS("Testimone"), OTHER("Presente"), HURT("Ferito") }
    /** how they carry themselves: which recording */
    enum class Mood { CALM, ANGRY, AFRAID, SAD, NERVOUS, HURT, DOWN, DRUNK, PHONE, HELD, LOOKING, THANKFUL }
    class Person(val n: Int, val role: Role, val woman: Boolean, val age: Int, val name: String, val guilty: Boolean, /** says what isn't so */ val lies: Boolean, val hurt: Boolean, val record: String, /** where they stand: x y z yaw */ val x: Float, val y: Float, val z: Float, val yaw: Float, val seed: Long) {
        /** how the others would describe them: no two alike in one event */ var looks = ""; var says = emptyList<String>(); var asked = ""; var has = ""; /** won't show their papers at first */ var balks = false
        val ragazzo get() = age < 27; val anziano get() = age > 62
    }
    val people: List<Person>
    /** what lies about, found by looking round: "" nothing */ val trace: String
    /** what lies on the ground: name, x, y, z, turn */ class Thing(val name: String, val x: Float, val y: Float, val z: Float, val a: Float); val things: List<Thing>
    /** a boat there: base, x, y, heading; its fire */ val boat: FloatArray?
    val text: String; val place = at.name; val title get() = if (saga != null) saga.title else kind.title
    val wrong: Wrong get() = if (twist == Twist.LIAR) Wrong.HOAX else kind.wrong
    val culprits get() = people.filter { it.guilty }
    /** nobody did anything: there is only somebody to help */ val help get() = wrong == Wrong.NONE

    init {
        val r = Random(seed * 6364136223846793005L + 1442695040888963407L); repeat(4) { r.nextInt() }
        text = String.format(kind.call[r.nextInt(kind.call.size)].replace("{p}", "%s"), at.name)
        // six ways to be described, dealt without repeating
        val deck = ArrayList<Pair<Boolean, Int>>(); for (w in listOf(true, false)) for (b in 0..2) deck.add(w to b); deck.shuffle(r)
        fun takeOf(ok: (Pair<Boolean, Int>) -> Boolean): Pair<Boolean, Int> { val i = deck.indexOfFirst(ok).let { if (it < 0) 0 else it }; return deck.removeAt(i) }
        val roles = ArrayList<Role>(); if (kind.victim) roles.add(Role.VICTIM)
        val did = kind.wrong != Wrong.NONE && twist != Twist.LIAR && twist != Twist.WITNESS; if (kind.wrong != Wrong.NONE) roles.add(Role.CULPRIT); if (twist == Twist.SECOND) roles.add(Role.CULPRIT)
        repeat(max(kind.witness, if (twist == Twist.WITNESS || twist == Twist.OVER || !kind.victim) 1 else 0)) { roles.add(Role.WITNESS) }; repeat(kind.others) { roles.add(Role.OTHER) }
        while (roles.size > 6) roles.removeAt(roles.lastIndex)
        val l = ArrayList<Person>(); val names = HashSet<String>(); val fighters = kind == SceneKind.FIGHT || kind == SceneKind.DEALER || kind == SceneKind.HOSTAGE
        for ((n, role) in roles.withIndex()) {
            val d = takeOf { (w, b) -> when { kind == SceneKind.OLDMAN && role == Role.VICTIM -> !w && b == 2; (kind == SceneKind.ILL || kind == SceneKind.ADRIFT) && role == Role.VICTIM -> !w && b > 0; kind == SceneKind.CHILD && role == Role.VICTIM -> w && b == 1; kind == SceneKind.STALKER && role == Role.VICTIM -> w && b == 0; kind == SceneKind.SNATCH && role == Role.VICTIM -> w && b == 2
                kind == SceneKind.DIVERS && role == Role.CULPRIT -> b == 0; role == Role.CULPRIT && fighters -> !w && b < 2; role == Role.CULPRIT -> b < 2; else -> true } }
            val age = when (d.second) { 0 -> 18 + r.nextInt(8); 1 -> 30 + r.nextInt(28); else -> 66 + r.nextInt(14) }
            var nm: String; do nm = (if (d.first) WOMEN[r.nextInt(WOMEN.size)] else MEN[r.nextInt(MEN.size)]) + " " + LAST[r.nextInt(LAST.size)] while (!names.add(nm))
            val guilty = when (role) { Role.CULPRIT -> did && twist != Twist.LIAR; Role.WITNESS -> twist == Twist.WITNESS && l.none { it.role == Role.WITNESS }; Role.VICTIM -> twist == Twist.LIAR; else -> false }
            val hurt = kind.hurt && (role == Role.VICTIM || !kind.victim && role == Role.OTHER); val rec = if (guilty && r.nextFloat() < 0.6f || !guilty && role != Role.VICTIM && r.nextFloat() < 0.13f) RECORDS[r.nextInt(RECORDS.size)] else ""
            val q = spots[n % spots.size]; l.add(Person(n, role, d.first, age, nm, guilty, guilty || twist == Twist.LIAR && role == Role.VICTIM, hurt, rec, q[0], q[1], q[2], q[3], seed + 31L * n + 7L).also { it.looks = describe(d.first, d.second) })
        }
        people = l; val c = l.filter { it.guilty }; val suspect = l.firstOrNull { it.role == Role.CULPRIT }; val thing = kind.thing.ifEmpty { "la giacca" }
        fun fill(t: String, who: Person?, not: Person?, me: Person? = null) = Said.fill(t, thing, who?.looks, who?.woman == true, not?.looks, me?.woman == true)
        val clues = kind.clue.shuffled(r).map { fill(it, suspect, null) }
        for (p in l) {
            val other = l.filter { it !== p && !it.guilty && it.role != Role.VICTIM }.let { if (it.isEmpty()) null else it[r.nextInt(it.size)] }; val blame = if (twist == Twist.LIAR || twist == Twist.WITNESS) suspect else c.firstOrNull()
            p.says = when {
                p.role == Role.VICTIM && kind.victimSays.isNotEmpty() -> kind.victimSays.shuffled(r).map { fill(it, blame, other, p) }
                p.guilty && p.role == Role.WITNESS -> if (kind.sawSays.isEmpty()) listOf(fill("È stato {c}, ve lo dico io.", suspect, null)) else listOf(fill(kind.sawSays[r.nextInt(kind.sawSays.size)], suspect, null))
                p.guilty -> listOf(fill(DENY[r.nextInt(DENY.size)], null, other, p))
                p.role == Role.CULPRIT -> listOf(fill(HONEST[r.nextInt(HONEST.size)], null, null, p))
                p.role == Role.WITNESS && kind.sawSays.isNotEmpty() -> if (twist == Twist.LIAR) listOf(fill("Io non ho visto niente di quello che racconta {i}.", null, l.firstOrNull { it.role == Role.VICTIM })) else kind.sawSays.shuffled(r).map { fill(it, if (twist == Twist.WITNESS) null else blame, null) }.let { if (twist == Twist.WITNESS) listOf(fill("Era buio... però {i} era proprio lì vicino.", null, c.first())) else it }
                else -> listOf(fill(NOTHING[r.nextInt(NOTHING.size)], null, null, p))
            }
            p.asked = fill(if (p.guilty) SHAKY[r.nextInt(SHAKY.size)] else if (p.role == Role.VICTIM) SURE_V[r.nextInt(SURE_V.size)] else if (p.role == Role.WITNESS && kind.sawSays.isNotEmpty() && twist != Twist.LIAR) SURE[r.nextInt(SURE.size)] else CALM[r.nextInt(CALM.size)], null, null, p)
            p.balks = Random(p.seed * 77 + 5).nextFloat() < (if (p.guilty) 0.4f else 0.07f)
            p.has = when { p.guilty && twist == Twist.LIAR -> if (kind.thing.isEmpty()) "un messaggio: «stasera lo rovino»" else fill("{o}, che diceva di non avere più", null, null); p.guilty && p === c.first() -> clues[0]; p.guilty -> "la parte del complice: ${LOOT[r.nextInt(LOOT.size)]}"; else -> "" }
        }
        trace = when { saga != null -> saga.chapters[chapter].find; help && kind.clue.isNotEmpty() -> clues[0]; twist == Twist.LIAR -> "nessun segno di quello che racconta chi ha chiamato"; twist == Twist.WITNESS -> fill("un'impronta che porta dritta a {c}", c.first(), null).replaceFirstChar { it.lowercase() }; twist == Twist.OVER || twist == Twist.HOAX -> clues[clues.size - 1]; clues.size > 1 -> clues[1] + (if (c.isNotEmpty()) Said.join(": è di ${c.first().looks}") else ""); else -> clues[0] }
        val put = ArrayList<Thing>(); for ((i, t) in kind.things.withIndex()) { val q = spots[(l.size + i) % spots.size]; put.add(Thing(t, q[0], q[1], q[2], r.nextFloat() * 6.28f)) }; things = put
        // alongside, along the quay, clear of where you moor
        boat = if (kind.boat.isEmpty() && !kind.inWater) null else { val tx = -at.ny; val ty = at.nx; val s = if (r.nextBoolean()) 1f else -1f; floatArrayOf(at.x + at.nx * 1.35f + tx * 12.5f * s, at.y + at.ny * 1.35f + ty * 12.5f * s, atan2(ty * s, tx * s)) }
    }

    // ---------------------------------------------------------------- what has been done
    private val done = LinkedHashSet<String>(); val log: List<String> get() = synchronized(done) { done.toList() }
    /** seconds since somebody came, and since it was called in */ var t = 0f; var age = 0f
    fun did(a: String) = synchronized(done) { a in done }
    /** a story remembers how the police did last time (its stars), 0: nothing to remember. Badly, or with a scrape: they are on their guard; without a mistake: people trust you */ val past get() = synchronized(done) { done.firstOrNull { it.startsWith("past:") } }?.substring(5)?.toIntOrNull() ?: 0
    /** ... and says so */ val before get() = when (past) { 0, 4 -> ""; in 1..2 -> "L'ultima volta è andata male: ora sanno che li cerchi e non collaborano."; 3 -> "L'ultima volta ti è sfuggito qualcosa: stavolta stanno in guardia."; else -> "L'ultima volta hai fatto tutto bene: qui la gente si fida di te." }
    /** true: that was new */ fun apply(a: String): Boolean { if (!put(a)) return false; if (a.startsWith("past:")) for (p in people) p.balks = if (past in 1..3) p.guilty else if (past >= 5) false else p.balks; return true }
    private fun put(a: String): Boolean = synchronized(done) { !ended && done.add(a) || a.startsWith("end:") && done.add(a) }
    val arrived get() = did("arrive"); val ended get() = done.any { it.startsWith("end:") }; val how get() = done.firstOrNull { it.startsWith("end:") }?.substring(4) ?: ""
    fun hand(p: Person): Hand? = when { did("arrest:${p.n}") -> Hand.ARREST; did("fine:${p.n}") -> Hand.FINE; did("go:${p.n}") -> Hand.GO; else -> null }
    /** which reason the ticket has, -1 none written */ fun ticket(p: Person) = synchronized(done) { done.firstOrNull { it.startsWith("ticket:${p.n}.") } }?.substringAfter('.')?.toIntOrNull() ?: -1
    fun fled(p: Person) = did("fled:${p.n}") && !did("caught:${p.n}"); fun helped(p: Person) = did("help:${p.n}")
    /** needs a doctor now */ fun ill(p: Person) = !helped(p) && (p.hurt || did("ill:${p.n}"))
    fun gone(p: Person) = fled(p) || away(p) || did("left:${p.n}")
    /** in cuffs and seen to: on somebody's launch, or fetched by another patrol */ fun away(p: Person) = did("aboard:${p.n}") || did("pickup:${p.n}")
    /** in cuffs and nobody has seen to them yet: nobody is left standing on a quay like that */ fun waits(p: Person) = hand(p) == Hand.ARREST && !away(p)
    /** what is known against somebody: found on them, or the trace that points at them */
    fun proof(p: Person) = (if (did("search:${p.n}") && p.has.isNotEmpty()) 1 else 0) + (if (did("look") && p.guilty) 1 else 0) + (if (did("ask:${p.n}") && p.guilty) 1 else 0) + (if (did("scan:${p.n}") && p.record.isNotEmpty()) 1 else 0)
    /** faced with what was found, they give up lying */ fun owns(p: Person) = p.guilty && did("ask:${p.n}") && (did("search:${p.n}") || did("look"))
    fun mood(p: Person): Mood = when {
        hand(p) == Hand.ARREST -> Mood.HELD; ill(p) && (did("ill:${p.n}") || kind == SceneKind.ILL) -> Mood.DOWN; ill(p) -> Mood.HURT
        owns(p) -> Mood.SAD; helped(p) -> Mood.THANKFUL; p.guilty && kind == SceneKind.DRUNK -> Mood.DRUNK
        p.role == Role.VICTIM -> when (kind) { SceneKind.CHILD, SceneKind.DOG, SceneKind.STALKER, SceneKind.HOSTAGE -> if (did("look") && kind != SceneKind.STALKER) Mood.THANKFUL else Mood.AFRAID; SceneKind.TOURIST, SceneKind.OLDMAN, SceneKind.ADRIFT -> Mood.SAD; else -> Mood.ANGRY }
        p.role == Role.CULPRIT -> if (did("ask:${p.n}") || kind == SceneKind.HOSTAGE) Mood.NERVOUS else if (kind.victim) Mood.ANGRY else Mood.CALM
        p.role == Role.OTHER && p.n % 2 == 0 -> Mood.PHONE; else -> Mood.LOOKING }

    /** the owner's clock: what happens by itself. [helpers]: officers there besides the first; [near]: somebody of the police is there. Returns what to apply */
    fun tick(dt: Float, here: Boolean, helpers: Int): List<String> {
        age += dt; if (ended) return emptyList(); val out = ArrayList<String>(2)
        if (!arrived) { if (age > PATIENCE) out.add("end:late"); return out }
        t += dt; away = if (here) 0f else away + dt; if (away > AWAY || t > LONGEST) { for (p in people) if (waits(p)) out.add("pickup:${p.n}"); out.add("end:left"); return out }
        val c = culprits.firstOrNull { hand(it) == null && !fled(it) }; val cover = did("warn") || did("backup") && t > (backT ?: t.also { backT = it }) + 18f
        if (twist == Twist.RUNS && c != null && c.role != Role.VICTIM && !did("fled:${c.n}") && !cover && helpers == 0 && (did("ask:${c.n}") || did("search:${c.n}") || t > 75f)) { runT += dt; if (runT > 1.2f) out.add("fled:${c.n}") }
        if (twist == Twist.COLLAPSE && t > 32f) people.firstOrNull { !it.guilty && !it.hurt && hand(it) == null }.let { it ?: people.firstOrNull { q -> !q.hurt } }?.let { if (!did("ill:${it.n}") && people.none { q -> did("ill:${q.n}") }) out.add("ill:${it.n}") }
        // help that never comes is an end too: somebody else calls the ambulance after a while
        for (p in people) if (ill(p) && t > 240f) out.add("help:${p.n}")
        for (p in people) if ((hand(p) == Hand.GO || hand(p) == Hand.FINE) && !did("left:${p.n}")) { val since = calm.getOrPut(p.n) { t }; if (t - since > (if (hand(p) == Hand.FINE) 5.5f else 2.2f)) out.add("left:${p.n}") }
        if (settled) { calmT += dt; if (calmT > 40f) out.add("end:done") } else calmT = 0f
        return out
    }
    private val calm = HashMap<Int, Float>(); private var away = 0f; private var runT = 0f; private var calmT = 0f; private var backT: Float? = null
    /** everybody has been decided about, and nobody is still waiting for a doctor */
    val settled get() = arrived && people.none { ill(it) || waits(it) } && people.all { hand(it) != null || fled(it) || it.role == Role.VICTIM && !it.guilty || it.role == Role.OTHER || it.role == Role.WITNESS && !it.guilty || help } && (!help || did("look") || people.any { helped(it) })
    /** what may be done to or with [p] now */
    fun may(p: Person): List<String> {
        if (ended || fled(p)) return emptyList(); val l = ArrayList<String>(); if (ill(p)) l.add("help"); if (mood(p) == Mood.DOWN) return l; val h = hand(p); if (h != null) { if (waits(p)) { l.add("aboard"); l.add("pickup") }; return l }
        l.add(if (!did("talk:${p.n}")) "talk" else "ask"); if (!did("scan:${p.n}")) l.add("scan"); if (!did("search:${p.n}")) l.add("search")
        if (did("talk:${p.n}")) { l.add("fine"); l.add("arrest"); l.add("go") }; return l
    }

    // ---------------------------------------------------------------- how it went
    class Result(val points: Int, val stars: Int, val line: String, /** what was behind it */ val truth: String, val good: List<String>, val bad: List<String>)
    fun result(): Result {
        var s = 0; val good = ArrayList<String>(); val bad = ArrayList<String>(); val c = culprits; val right = wrong.right
        if (c.isEmpty()) { val hit = people.filter { hand(it) == Hand.ARREST || hand(it) == Hand.FINE }; if (hit.isEmpty()) { s += 45; good.add("Nessuno accusato senza motivo") } else bad.add("Hai punito ${hit.first().looks}, che non aveva fatto niente") }
        else for (p in c) { val h = hand(p); val k = 45 / c.size; when { h == Hand.FINE && h == right && ticket(p) >= 0 && !Ticket.right(this, p, ticket(p)) -> { s += k / 2; bad.add("Verbale con il motivo sbagliato: sarà annullato") }; h == right -> { s += k; good.add("${p.looks.replaceFirstChar { it.uppercase() }}: ${h.of(p.woman)}, come doveva essere") }; did("fled:${p.n}") && did("caught:${p.n}") -> { s += k * 3 / 4; good.add("Fermato dopo la fuga") }; fled(p) -> bad.add("Il colpevole è scappato"); h == null -> bad.add("Il colpevole è rimasto senza conseguenze"); h == Hand.GO -> bad.add("Hai lasciato andare il colpevole: ${p.looks}"); else -> { s += k / 3; bad.add(if (h == Hand.FINE) "Una multa era troppo poco" else "L'arresto era troppo") } } }
        val poor = people.filter { !it.guilty && hand(it) != null && hand(it) != Hand.GO }; if (c.isNotEmpty()) { if (poor.isEmpty()) s += 15 else bad.add("Innocente punito: ${poor.first().looks}") }; s -= 12 * poor.size
        val need = people.filter { it.hurt || did("ill:${it.n}") }; val got = need.count { helped(it) }; if (need.isEmpty()) s += 15 else { s += 15 * got / need.size; if (got == need.size) good.add("Soccorsi chiamati in tempo") else bad.add("Qualcuno aveva bisogno di un medico") }
        val seen = (if (did("look")) 1 else 0) + people.count { did("search:${it.n}") && it.has.isNotEmpty() } + people.count { did("talk:${it.n}") }.coerceAtMost(2); s += min(15, seen * 5); if (seen >= 3) good.add("Indagine accurata") else if (c.isNotEmpty()) bad.add("Poche prove raccolte")
        if (t < 240f) s += 10; if (how == "left") { s = s * 6 / 10; bad.add("Te ne sei andato prima della fine") }; if (how == "late") s = 0
        s = s.coerceIn(0, 100); val stars = if (how == "late") 0 else 1 + (s >= 35).i + (s >= 55).i + (s >= 72).i + (s >= 88).i
        val truth = (if (twist.label.isNotEmpty()) twist.label + ". " else "") + when { c.isEmpty() && twist == Twist.HOAX -> "Nessuno era in pericolo." ; c.isEmpty() -> "Non c'era nessun colpevole."; c.size > 1 -> "Colpevoli: ${c.joinToString(" e ") { it.looks }}."; else -> "Colpevole: ${c[0].looks}, ${c[0].name}." }
        return Result(s, stars, if (how == "late") "Se n'è occupata un'altra pattuglia" else if (stars >= 4) (saga?.chapters?.get(chapter)?.after ?: kind.end) else if (stars >= 2) "Intervento chiuso, ma non tutto torna." else "Un intervento da dimenticare.", truth, good, bad)
    }
    private val Boolean.i get() = if (this) 1 else 0

    /** the one thing to do next, in a few words */
    fun goal(): String {
        if (ended) return "Torna in barca"; if (!arrived) return "Raggiungi $place"; val r = people.filter { !gone(it) }; fun n(p: Person) = p.looks
        r.firstOrNull { ill(it) }?.let { return Said.join("Chiama i soccorsi per ${n(it)}") }; r.firstOrNull { waits(it) }?.let { return "Porta in barca chi hai arrestato, o chiama il trasporto" }
        people.firstOrNull { fled(it) }?.let { if (r.none { q -> hand(q) == null && q.role != Role.OTHER }) return "Falco 1 lo sta cercando: aspetta sulla radio" }
        r.firstOrNull { it.role == Role.VICTIM && !did("talk:${it.n}") }?.let { return if (kind == SceneKind.ILL) Said.join("Chiedi come sta a ${n(it)}") else Said.join("Ascolta ${n(it)}: ha chiamato ${if (it.woman) "lei" else "lui"}") }
        r.firstOrNull { it.role == Role.WITNESS && !did("talk:${it.n}") }?.let { return "Senti il testimone: ${n(it)}" }
        if (!did("look")) return "Cerca indizi: guardati intorno"; r.firstOrNull { it.role == Role.CULPRIT && !did("talk:${it.n}") }?.let { return "Senti chi è accusato: ${n(it)}" }
        if (settled) return "Hai finito: torna in barca"; r.firstOrNull { it.role == Role.CULPRIT && hand(it) == null && !did("search:${it.n}") }?.let { return "Controlla ${n(it)}: documenti e perquisizione" }
        return if (help) "Controlla che stiano tutti bene" else "Decidi: multa, arresta o lascia andare"
    }
    /** who they are to you, over their head */ fun roleOf(p: Person) = when (p.role) { Role.VICTIM -> if (kind == SceneKind.ILL) (if (ill(p)) "STA MALE" else "STA MEGLIO") else "HA CHIAMATO"; Role.WITNESS -> "TESTIMONE"; Role.CULPRIT -> if (kind.victim) (if (p.woman) "ACCUSATA" else "ACCUSATO") else "DA CONTROLLARE"; Role.HURT -> "FERITO"; Role.OTHER -> if (ill(p)) "STA MALE" else "PASSANTE" }

    /** enough to make the same event on another phone */
    fun pack() = listOf(id, kind.name, seed.toString(), at.x.toString(), at.y.toString(), twist.name, saga?.id ?: "", chapter.toString(), log.joinToString(",")).joinToString("\u001f").toByteArray()

    companion object {
        /** seconds a call waits for somebody of yours; how long you may be away once there; the longest it can last */ const val PATIENCE = 900f; const val AWAY = 40f; const val LONGEST = 900f; /** m from the point: you are there */ const val NEAR = 34f; const val FAR = 170f
        fun unpack(b: ByteArray, points: List<CallPoint>, spots: (CallPoint) -> List<FloatArray>?): SceneEvent? {
            val p = String(b).split('\u001f'); if (p.size < 9) return null; val k = SceneKind.values().firstOrNull { it.name == p[1] } ?: return null; val x = p[3].toFloatOrNull() ?: return null; val y = p[4].toFloatOrNull() ?: return null
            val at = points.minByOrNull { hypot(it.x - x, it.y - y) } ?: return null; if (hypot(at.x - x, at.y - y) > 3f) return null; val s = spots(at) ?: return null
            val e = SceneEvent(p[0], k, p[2].toLongOrNull() ?: return null, at, s, Twist.values().firstOrNull { it.name == p[5] } ?: Twist.NONE, Saga.of(p[6]), p[7].toIntOrNull()?.coerceIn(0, 2) ?: 0); for (a in p[8].split(',')) if (a.isNotEmpty()) e.apply(a); return e
        }
        fun describe(woman: Boolean, band: Int) = when (band) { 0 -> if (woman) "la ragazza" else "il ragazzo"; 1 -> if (woman) "la donna" else "l'uomo"; else -> if (woman) "la signora anziana" else "l'uomo anziano" }
        private val MEN = listOf("Alvise", "Bepi", "Marco", "Toni", "Nane", "Piero", "Giacomo", "Sandro", "Lorenzo", "Matteo", "Fabio", "Dario"); private val WOMEN = listOf("Giulia", "Marta", "Nina", "Elena", "Chiara", "Lucia", "Zanetta", "Anna", "Silvia", "Teresa", "Bianca", "Irene")
        private val LAST = listOf("Vianello", "Scarpa", "Zennaro", "Ballarin", "Busetto", "Rossi", "Tagliapietra", "Memo", "Dal Corso", "Penso", "Moro", "Zane", "Costantini", "Furlan")
        private val RECORDS = listOf("due denunce per furto", "una condanna per truffa", "un precedente per lesioni", "ricettazione, 2021", "già fermato il mese scorso", "patente ritirata")
        private val DENY = listOf("Io non c'entro niente, passavo di qui.", "Ma che dite? Chiedete a {i}.", "Non ho fatto nulla! È stato {i}, l'ho visto.", "Sono appena arrivat@, non so di cosa parlate.", "Avete sbagliato persona.")
        private val HONEST = listOf("Giuro che non sono stat@ io. Controllate pure.", "Mi accusano perché ero qui vicino, tutto qua.", "Non ho niente da nascondere: guardate nelle tasche.", "Chi mi accusa sta mentendo.")
        private val NOTHING = listOf("Ho sentito gridare e mi sono fermat@ a guardare.", "Non ho visto niente, sono appena arrivat@.", "Io aspetto il vaporetto, non so nulla.", "Stavo telefonando, mi dispiace.")
        private val SHAKY = listOf("Ero... al bar. No, aspetti, a casa.", "Perché mi fate tutte queste domande? Sudo per il caldo.", "Alle otto? Alle nove? Non mi ricordo, va bene?", "Ve l'ho già detto! ...Cosa vi avevo detto?")
        private val SURE = listOf("Ero sedut@ lì da mezz'ora, potete chiedere al bar.", "Le ho già detto quello che ho visto, e lo ripeto uguale.", "Sì, sono sicur@. Era a tre metri da me.", "Ho anche lo scontrino, guardi l'ora.")
        private val CALM = listOf("Ero sedut@ lì da mezz'ora, potete chiedere al bar.", "Ho anche lo scontrino, guardi l'ora.", "Se posso aiutare resto volentieri.", "No, davvero: più di così non so.")
        private val SURE_V = listOf("Sono sicurissim@. Saprei riconoscere quella faccia tra mille.", "Glielo ripeto anche davanti al giudice.", "Tremo ancora, ma so quello che è successo.")
        private val LOOT = listOf("contanti piegati in quattro", "un guanto uguale all'altro", "la chiave della barca")
    }
}

/** Italian as it is said: articles and prepositions run together, participles after whoever they are about ({c}), or whoever speaks (@) */
object Said {
    private val JOIN = Regex("\\b([Aa]|[Dd]i|[Dd]a|[Ss]u|[Ii]n) (il|lo|la|i|gli|le|l') ?"); private val STEM = mapOf("a" to "a", "di" to "de", "da" to "da", "su" to "su", "in" to "ne"); private val END = mapOf("il" to "l ", "lo" to "llo ", "la" to "lla ", "i" to "i ", "gli" to "gli ", "le" to "lle ", "l'" to "ll'")
    private val PART = Regex("((?<!\\p{L})[Èè] )(\\p{L}+[ts])o(?!\\p{L})"); private val START = Regex("((?<!\\.\\.)[.!?] )(\\p{Ll})")
    fun join(t: String) = JOIN.replace(t) { m -> val a = m.groupValues[1]; val s = STEM.getValue(a.lowercase()) + END.getValue(m.groupValues[2]); if (a[0].isUpperCase()) s.replaceFirstChar { it.uppercase() } else s }
    fun fill(t: String, thing: String, who: String?, whoShe: Boolean, not: String?, sheSays: Boolean): String {
        var s = if (whoShe && "{c}" in t) PART.replace(t) { "${it.groupValues[1]}${it.groupValues[2]}a" } else t
        s = s.replace("@", if (sheSays) "a" else "o").replace("{o}", thing).replace("{c}", who ?: "qualcuno").replace("{i}", not ?: "quello lì"); s = join(s).trim(); return START.replace(s.replaceFirstChar { it.uppercase() }) { it.groupValues[1] + it.groupValues[2].uppercase() }
    }
}

/** where people can stand near a mooring point: on the quay or the pontoon by its edge, out of every wall */
object SceneGround {
    /** where something can happen: every quay one can moor at, called after the stop near it when all it has is the name of its part of the city; never a stop's own
     *  pontoon (the vaporetti come and go there, and would stand before everything) nor the cemetery, nor where a launch doesn't get to */
    fun places(all: List<CallPoint>): List<CallPoint> { val stops = all.filter { it.kind == 1 }; return all.filter { p -> p.kind == 0 && "imitero" !in p.name && p.name != "San Michele" && CUT.none { hypot(it[0] - p.x, it[1] - p.y) < 3f } }.mapNotNull { p ->
        if (p.name !in PARTS && p.name !in WATERS) return@mapNotNull p; val n = stops.minByOrNull { hypot(it.x - p.x, it.y - p.y) }?.takeIf { hypot(it.x - p.x, it.y - p.y) < 240f }
        val t = n?.let { called(it.name) } ?: if (p.name in WATERS) return@mapNotNull null else p.name; CallPoint(p.x, p.y, p.nx, p.ny, 0, t) } }
    private fun called(n: String): String { var t = n.replace(Regex(" \\(.*"), "").replace(" - Danieli", "").replace(" - Jolanda", "").replace(Regex(" (SX|DX|[A-G]|B1)$"), "").replace("F.te", "Fondamente").replace("D'oro", "d'Oro"); if (t.startsWith("Piazzale Roma")) t = "Piazzale Roma"; if (t.startsWith("San Marco")) t = "San Marco"; return t.trim() }
    private val PARTS = setOf("Castello", "Dorsoduro", "Giudecca", "Cannaregio", "Santa Croce", "San Polo", "San Marco"); private val WATERS = setOf("Laguna di Venezia", "Canale Della Giudecca", "Bacino Di San Marco", "Canal Grande")
    /** quays a launch has no way to (SceneTests says which) */
    private val CUT = listOf(floatArrayOf(-154.9f, 20.9f), floatArrayOf(1020.0f, -306.8f), floatArrayOf(-985.7f, -1172.1f), floatArrayOf(-1923.3f, -828.9f), floatArrayOf(-2400.5f, -869.2f), floatArrayOf(-765.7f, -579.0f), floatArrayOf(1889.4f, 465.1f), floatArrayOf(-851.1f, -1048.3f), floatArrayOf(-1562.7f, 1526.7f), floatArrayOf(1129.9f, -378.7f), floatArrayOf(-2610.3f, 1070.6f), floatArrayOf(-847.4f, -1174.1f), floatArrayOf(-2878.4f, 539.0f), floatArrayOf(-906.3f, 961.7f), floatArrayOf(1610.3f, -862.3f), floatArrayOf(-2241.6f, -276.0f), floatArrayOf(-786.2f, -979.2f), floatArrayOf(1527.3f, -53.5f), floatArrayOf(-125.1f, -96.4f), floatArrayOf(-487.0f, -1197.7f), floatArrayOf(1158.1f, 406.1f), floatArrayOf(357.4f, -846.1f), floatArrayOf(-4.6f, -64.1f), floatArrayOf(-867.9f, -114.2f), floatArrayOf(1342.7f, 350.9f), floatArrayOf(484.3f, -26.6f), floatArrayOf(1493.0f, 302.1f), floatArrayOf(392.5f, -917.4f), floatArrayOf(-239.9f, 110.2f), floatArrayOf(-227.6f, 1033.8f), floatArrayOf(281.0f, -453.3f), floatArrayOf(1297.9f, -500.5f), floatArrayOf(1471.5f, 8.2f), floatArrayOf(-882.6f, -45.6f), floatArrayOf(320.9f, -763.4f), floatArrayOf(1803.9f, -223.2f), floatArrayOf(1754.1f, -61.1f), floatArrayOf(-303.5f, -1210.4f), floatArrayOf(-466.2f, -601.4f), floatArrayOf(-37.7f, 1137.8f), floatArrayOf(-205.3f, -881.2f), floatArrayOf(-1128.9f, -790.0f), floatArrayOf(1697.6f, 371.3f))
    private fun walled(w: WorldMap, x: Float, y: Float): Boolean { val (tx, ty) = w.tileCoords(x, y); val t = w.tile(tx, ty) ?: return false; val px = x - t.ox; val py = y - t.oy
        for (b in t.buildings) { var o = 0; for (n in b.ringSizes) { var inn = false; var j = n - 1; var near = false
            for (i in 0 until n) { val xi = b.xy[(o + i) * 2]; val yi = b.xy[(o + i) * 2 + 1]; val xj = b.xy[(o + j) * 2]; val yj = b.xy[(o + j) * 2 + 1]; if ((yi > py) != (yj > py) && px < (xj - xi) * (py - yi) / (yj - yi) + xi) inn = !inn
                val dx = xj - xi; val dy = yj - yi; val l = dx * dx + dy * dy; if (l > 1e-4f) { val k = (((px - xi) * dx + (py - yi) * dy) / l).coerceIn(0f, 1f); if (hypot(px - xi - dx * k, py - yi - dy * k) < 0.42f) near = true }; j = i }
            if (inn || near) return true; o += n } }; return false }
    private fun floor(x: Float, y: Float) = Ground.at(x, y, Float.NaN)
    private fun free(w: WorldMap, x: Float, y: Float): Boolean { for (q in arrayOf(0f to 0f, 0.38f to 0f, -0.38f to 0f, 0f to 0.38f, 0f to -0.38f)) if (floor(x + q.first, y + q.second).isNaN()) return false; return !walled(w, x, y) }
    /** at least [least] places, the best first: spread out, near the edge, facing the middle of them all with a turn to the water; null: no room for anybody here */
    fun find(w: WorldMap, p: CallPoint, least: Int = 7): List<FloatArray>? {
        val nx = p.nx; val ny = p.ny; if (abs(nx) + abs(ny) < 0.5f) return null; val tx = -ny; val ty = nx; val l = ArrayList<FloatArray>()
        for (d in floatArrayOf(0.9f, 1.75f, 2.6f)) { var s = 0f; while (s < 6.4f) { for (q in if (s == 0f) floatArrayOf(0f) else floatArrayOf(s, -s)) { val o = q + (if (d == 1.75f) 0.55f else 0f); val x = p.x - nx * d + tx * o; val y = p.y - ny * d + ty * o; if (free(w, x, y)) l.add(floatArrayOf(x, y, floor(x, y), 0f, hypot(o, d * 0.8f))) }; s += 1.15f } }
        if (l.size < least) return null; l.sortBy { it[4] }; val few = l.take(12); val r = Random((p.x * 13f + p.y * 7f).toLong()); val out = few.shuffled(r).sortedBy { (it[4] / 2.4f).toInt() }
        val mx = out.take(6).sumOf { it[0].toDouble() }.toFloat() / 6f + nx * 1.6f; val my = out.take(6).sumOf { it[1].toDouble() }.toFloat() / 6f + ny * 1.6f
        for (q in out) q[3] = atan2(my - q[1], mx - q[0]) + (r.nextFloat() - 0.5f) * 0.5f; return out
    }
}
