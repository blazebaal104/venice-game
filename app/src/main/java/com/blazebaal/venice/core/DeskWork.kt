// The five desks of a control room: what each is asked to decide, against the clock, how well it was decided and what it is worth. What the questions are about is
// real (the calls, the boats, whoever is on an event) and comes from jobs/Duty; here is how they are put and judged. Pure logic: no Android, no GL.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

enum class Desk(val id: String, val title: String, val colleague: String, val short: String, /** the first time: what it is about */ val guide: List<String>) {
    DISPATCH("centrale", "Centralino", "Marta", "Ascolta le chiamate, decidi quanto sono gravi e manda la pattuglia giusta", listOf("Arriva una chiamata: leggila e di' quanto è urgente.", "Poi scegli chi mandare: conta chi è libero e chi è più vicino.", "Durante una fuga scegli dove mettere il blocco: davanti, mai dietro.")),
    CAMERAS("telecamere", "Telecamere", "Davide", "Cerca le barche segnalate e tienile d'occhio per chi è in acqua", listOf("Ti dicono che barca cercare.", "Apri le telecamere, girale e avvicina con due dita.", "Tocca la barca giusta: da quel momento le pattuglie la vedono.")),
    FALCO("falco", "Elicottero", "Falco 1", "Guida Falco 1: faro, visore termico, chi si nasconde al buio", listOf("Trascina per spostarti, usa i tasti per salire, scendere e girare.", "Il visore termico mostra il calore: le persone sono bianche.", "Tocca chi si nasconde: le pattuglie sapranno dov'è.")),
    BODYCAM("bodycam", "Bodycam", "Chiara", "Guarda gli agenti dal vivo e avvisali prima che succeda qualcosa", listOf("Scegli un agente e guarda quello che vede lui.", "Leggi i segnali: chi guarda le barche vuole scappare, chi si tiene il petto sta male.", "Avvisa in tempo: un avviso giusto cambia come va a finire.")),
    RECORDS("indagini", "Indagini", "Paolo", "Targhe, archivi, prove: trova il nome giusto tra quelli quasi giusti", listOf("Ti arrivano pochi indizi, a volte sbagliati.", "Confronta le schede: la percentuale del computer non ha sempre ragione.", "Quando sei sicuro scegli: un nome sbagliato costa tempo a tutti."));
    companion object { fun of(id: String) = values().firstOrNull { it.id == id } }
}
class DeskTask(val n: Int, val title: String, val text: String, val lines: List<String>, val options: List<Opt>, /** the best answer; others that will do */ val best: Int, val fair: Set<Int>, val secs: Float, /** what it is about, for whoever acts on it */ val ref: String, val why: String) {
    class Opt(val label: String, val sub: String = "", val key: String = "")
    /** who runs, for the map: x, y, heading */ var flight: FloatArray? = null
    var t = 0f; var answer = -1; val left get() = max(0f, secs - t); val over get() = answer >= 0 || t >= secs
}
/** a stretch of work at a desk: its questions, its score */
class DeskShift(val desk: Desk, seed: Long) {
    val r = Random(seed); private var n = 0; @Volatile var task: DeskTask? = null; private set; var score = 0; private set; var right = 0; private set; var wrong = 0; private set; var missed = 0; private set; var streak = 0; private set; var secs = 0f; private set
    /** what was made of the last answer */ class Said(val good: Int, val text: String); @Volatile var said: Said? = null; private set; var saidT = 0f; private set
    /** ready for another one */ val free get() = task == null && saidT <= 0f
    fun put(title: String, text: String, lines: List<String>, options: List<DeskTask.Opt>, best: Int, fair: Set<Int>, limit: Float, ref: String, why: String): DeskTask { val t = DeskTask(++n, title, text, lines, options, best, fair, limit * max(0.6f, 1f - 0.03f * right), ref, why); task = t; return t }
    /** true: the time has run out this very moment */
    fun tick(dt: Float): Boolean { secs += dt; if (saidT > 0f) { saidT -= dt; if (saidT <= 0f) said = null }; val t = task ?: return false; t.t += dt; if (t.t < t.secs) return false; missed++; streak = 0; task = null; tell(0, "Tempo scaduto. ${t.why}"); return true }
    /** 2 the best answer, 1 it will do, 0 no */
    fun answer(i: Int): Int { val t = task ?: return 0; if (i !in t.options.indices) return 0; t.answer = i; val g = if (i == t.best) 2 else if (i in t.fair) 1 else 0; val fast = t.left / t.secs
        if (g > 0) { right++; streak++; score += (if (g == 2) 60 else 35) + (40 * fast).roundToInt() + min(20, streak * 4) } else { wrong++; streak = 0; score = max(0, score - 20) }; task = null; tell(g, (if (g == 2) PRAISE[r.nextInt(PRAISE.size)] else if (g == 1) "Va bene, ma c'era di meglio." else "Non era la scelta giusta.") + " " + t.why); return g }
    fun drop() { task = null }
    private fun tell(g: Int, s: String) { said = Said(g, s); saidT = 2.6f + s.length * 0.03f }
    /** 1..5, 0 nothing done */ val stars get() = if (right + wrong + missed == 0) 0 else { val q = right.toFloat() / (right + wrong + missed); if (q >= 0.9f) 5 else if (q >= 0.75f) 4 else if (q >= 0.55f) 3 else if (q >= 0.3f) 2 else 1 }
    /** as the police on the water are paid: by the hour, by how well */ fun pay(eurHour: Float) = eurHour / 3600f * min(secs, (right + 0.3f * wrong) * 75f + 20f) * (0.35f + 0.17f * stars)
    companion object { private val PRAISE = listOf("Perfetto.", "Esatto.", "Ottimo occhio.", "Proprio così.") }
}
object DeskWork {
    class Unit(val id: String, val name: String, val x: Float, val y: Float, val free: Boolean, /** played by somebody */ val player: Boolean)
    private fun <T> List<T>.pick(r: Random) = this[r.nextInt(size)]
    fun urgency(s: DeskShift, text: String, right: Int, ref: String) = s.put("NUOVA CHIAMATA", "«${text.replaceFirstChar { it.uppercase() }}»", emptyList(), listOf(DeskTask.Opt("PUÒ ASPETTARE", "nessuno è in pericolo"), DeskTask.Opt("PRESTO", "prima che peggiori"), DeskTask.Opt("SUBITO", "ogni minuto conta")), right, emptySet(), 16f, ref, listOf("Nessuno era in pericolo.", "Poteva peggiorare.", "Qualcuno rischiava di farsi male.")[right])
    /** who goes: the nearest of the free; one hardly further will do. Null: nobody to send */
    fun send(s: DeskShift, title: String, x: Float, y: Float, units: List<Unit>, ref: String): DeskTask? {
        val l = units.sortedBy { hypot(it.x - x, it.y - y) }.let { a -> val f = a.filter { it.free }; if (f.isEmpty()) return null; (f.take(3) + a.filter { !it.free }.take(1)).shuffled(s.r) }; 
        fun d(u: Unit) = hypot(u.x - x, u.y - y)
        val best = l.filter { it.free }.minByOrNull { d(it) }!!
        return s.put("CHI MANDI?", title, emptyList(), l.map { u -> DeskTask.Opt(u.name, "${((d(u) * 1.35f / 50f).roundToInt() * 50).coerceAtLeast(50)} m · " + (if (u.free) "libera" else "occupata"), u.id) }, l.indexOf(best), l.indices.filter { l[it].free && l[it] !== best && d(l[it]) < d(best) * 1.3f + 80f }.toSet(), 18f, ref, "${best.name} era la più vicina tra quelle libere.")
    }
    /** where to stand in the way of somebody at [x], [y] who goes towards [h] */
    fun block(s: DeskShift, who: String, x: Float, y: Float, h: Float, places: List<CallPoint>, ref: String): DeskTask? {
        fun off(p: CallPoint): Float { var a = atan2(p.cy - y, p.cx - x) - h; while (a > PI) a -= 2f * PI.toFloat(); while (a < -PI) a += 2f * PI.toFloat(); return abs(a) }
        val near = places.filter { it.name.isNotBlank() && hypot(it.cx - x, it.cy - y) in 260f..950f }; val ahead = near.filter { off(it) < 0.5f }.ifEmpty { return null }.minByOrNull { off(it) }!!; val back = near.filter { off(it) > 1.7f && it.name != ahead.name }.shuffled(s.r).distinctBy { it.name }.take(1); val side = near.filter { off(it) in 0.9f..1.7f && it.name != ahead.name }.shuffled(s.r).distinctBy { it.name }.filter { q -> back.none { it.name == q.name } }.take(1); val l = (listOf(ahead) + back + side).shuffled(s.r); if (l.size < 2) return null
        val dir = listOf("est", "nord-est", "nord", "nord-ovest", "ovest", "sud-ovest", "sud", "sud-est")[((h / (PI.toFloat() / 4f)).roundToInt() % 8 + 8) % 8]
        return s.put("DOVE IL BLOCCO?", "$who fugge verso $dir. Dove gli tagli la strada?", emptyList(), l.map { p -> DeskTask.Opt(p.name, "${(hypot(p.cx - x, p.cy - y) / 50f).roundToInt() * 50} m da lui", "${p.cx},${p.cy}") }, l.indexOf(ahead), emptySet(), 12f, ref, "${ahead.name} era proprio sulla sua rotta.").also { it.flight = floatArrayOf(x, y, h) }
    }
    /** while a patrol is still on its way: what they are told about where they are going */
    fun brief(s: DeskShift, e: SceneEvent, officer: String): DeskTask {
        val sick = e.people.any { e.ill(it) }; val best = if (e.kind.armed) 0 else if (sick) 1 else 2
        return s.put("PRIMA CHE ARRIVINO", "$officer va a ${e.place}: ${e.text}. Che cosa dici?", emptyList(), listOf(DeskTask.Opt("Aspettate i rinforzi", "c'è un'arma di mezzo"), DeskTask.Opt("Pensate prima al ferito", "l'idroambulanza parte adesso"), DeskTask.Opt("Sentite tutti, uno alla volta", "nessuno in pericolo, ma qualcuno mente")), best, if (best == 2) setOf(1) else emptySet(), 16f, "brief:${e.id}",
            when (best) { 0 -> "Contro un'arma non si va da soli."; 1 -> "C'era una persona che stava male."; else -> "Bastava ascoltare con calma." })
    }
    /** what the picture from an officer shows, and what to tell them */
    fun watch(s: DeskShift, e: SceneEvent, officer: String): DeskTask {
        val c = e.culprits.firstOrNull { e.hand(it) == null && !e.fled(it) }; val ill = e.people.firstOrNull { !it.guilty && !it.hurt }; val k = if (e.twist == Twist.RUNS && c != null) 0 else if (e.twist == Twist.COLLAPSE && ill != null) 1 else if (e.kind.armed) 2 else 3
        val p = when (k) { 0 -> c!!; 1 -> ill!!; else -> e.people.last() }; val calm = listOf("${p.looks} aspetta con le braccia conserte", "${p.looks} risponde guardando l'agente negli occhi", "un gabbiano ruba un panino a un passante"); val sign = when (k) { 0 -> listOf("${p.looks} guarda le barche ormeggiate e conta i passi", "${p.looks} sposta il peso sulle punte e si allaccia le scarpe", "${p.looks} si avvicina al bordo a ogni domanda").pick(s.r); 1 -> listOf("${p.looks} si tiene il petto e respira a fatica", "${p.looks} è pallid${if (p.woman) "a" else "o"} e cerca un muro a cui appoggiarsi", "${p.looks} suda e non trova le parole").pick(s.r); 2 -> "una mano sotto la giacca, e un rigonfiamento alla cintura"; else -> calm[0] }
        return s.put("DALLA BODYCAM", "$officer è a ${e.place}, ${e.title.lowercase()}.", (listOf(sign) + calm.drop(1).shuffled(s.r).take(1)).shuffled(s.r).map { "• ${it.replaceFirstChar { q -> q.uppercase() }}" }, listOf(DeskTask.Opt("«STA PER SCAPPARE!»", "chiudetegli la strada", "run"), DeskTask.Opt("«QUALCUNO STA MALE!»", "chiamate i soccorsi", "ill"), DeskTask.Opt("«ATTENTO, È ARMATO!»", "state indietro", "gun"), DeskTask.Opt("TUTTO TRANQUILLO", "non disturbarli", "")), k, emptySet(), 17f, e.id, listOf("Stava per scappare.", "Stava per sentirsi male.", "Aveva qualcosa sotto la giacca.", "Non c'era niente da segnalare.")[k])
    }
    private val COL = listOf("bianca", "rossa", "blu", "verde", "nera", "gialla"); private val TYPE = listOf("topa", "cofano", "barchino", "lancia", "gommone", "sandolo"); private val JOB = listOf("pescatore", "tassista", "studente", "elettricista", "cameriere", "commerciante"); private val MEN = listOf("Zennaro A.", "Vianello M.", "Scarpa L.", "Busetto G.", "Ballarin T.", "Penso R.", "Rossi F.", "Memo P."); private val OLD = listOf("ricettazione, 2021", "contrabbando, 2019", "nessun precedente", "guida pericolosa, 2023", "furto, 2020", "nessun precedente")
    /** one card fits every clue that is certain; the machine's favourite needn't be it */
    fun records(s: DeskShift): DeskTask { val r = s.r; fun plate() = "VE ${100 + r.nextInt(900)}${"ABCDKLMR"[r.nextInt(8)]}"
        class Card(val plate: String, val col: String, val type: String, val man: String, val job: String, val old: String); val names = MEN.shuffled(r); val t = Card(plate(), COL.pick(r), TYPE.pick(r), names[0], JOB.pick(r), OLD.pick(r)); val hole = 4 + r.nextInt(2); val seen = t.plate.toCharArray().also { it[hole] = '?' }.concatToString()
        // each of the others is wrong in one thing one can see
        fun like(p: String) = p.toCharArray().also { it[hole] = '0' + (it[hole].digitToInt() + 1 + r.nextInt(8)) % 10 }.concatToString()
        val a = Card(like(t.plate), COL.filter { it != t.col }.pick(r), t.type, names[1], JOB.pick(r), OLD.pick(r)); val b = Card(like(t.plate).let { if (it == a.plate) plate() else it }, t.col, TYPE.filter { it != t.type }.pick(r), names[2], JOB.pick(r), OLD.pick(r)); val c = Card(plate().let { if (it.take(hole) == t.plate.take(hole)) "VE 111Z" else it }, t.col, t.type, names[3], JOB.pick(r), OLD.pick(r))
        val l = listOf(t, a, b, c).shuffled(r); val pc = l.map { (if (it === t) 58 + r.nextInt(30) else if (it === c) 35 + r.nextInt(25) else 60 + r.nextInt(33)) }
        return s.put("CHI È?", "Un testimone ha visto la barca allontanarsi.", listOf("• Targa letta a metà: $seen", "• Barca ${t.col}, era ${art(t.type)}", if (r.nextFloat() < 0.5f) "• Forse chi guidava era un ${JOB.pick(r)}, ma non è sicuro" else "• Il computer propone la scheda al ${pc.max()}%"), l.mapIndexed { i, q -> DeskTask.Opt("${q.man} · ${q.plate}", "${art(q.type)} ${q.col} · ${q.job} · ${q.old} · ${pc[i]}%") }, l.indexOf(t), emptySet(), 26f, "", "Targa, tipo e colore portavano tutti a ${t.man.removeSuffix(".")}.") }
    private fun art(t: String) = if (t in setOf("topa", "lancia")) "una $t" else "un $t"
    /** whom to look at twice, out of those on an event: what the archive says of them, some of it out of date */
    fun suspects(s: DeskShift, e: SceneEvent): DeskTask? { val c = e.culprits.firstOrNull { e.hand(it) == null } ?: return null; val l = (listOf(c) + e.people.filter { it !== c && it.role != SceneEvent.Role.VICTIM }.shuffled(s.r).take(3)).shuffled(s.r); if (l.size < 2) return null
        val hint = if (c.has.isNotEmpty()) "Un riscontro porta a chi ha addosso: ${c.has.substringBefore(',').lowercase()}" else "Il testimone ha descritto ${c.looks}"; return s.put("CHI TENERE D'OCCHIO?", "${e.title}, ${e.place}: la pattuglia chiede un nome.", listOf("• $hint", "• Visto l'ultima volta: ${c.looks}, ${if (c.age < 27) "meno di trent'anni" else if (c.age > 62) "più di sessanta" else "tra i trenta e i sessanta"}"), l.map { DeskTask.Opt("${it.name}, ${it.age}", (if (it.record.isEmpty()) "nessun precedente" else it.record), "scan:${it.n}") }, l.indexOf(c), emptySet(), 20f, e.id, "Era ${c.name}.") }
}
/** somebody in hiding whom only the helicopter's eye finds: at the foot of a wall, some way along the water from where they were last seen */
object Hideout { fun of(points: List<CallPoint>, spots: (CallPoint) -> List<FloatArray>?, x: Float, y: Float, seed: Long): FloatArray? { val r = Random(seed); for (p in points.filter { hypot(it.x - x, it.y - y) in 50f..240f }.shuffled(r).take(25)) { val s = spots(p) ?: continue; val q = s[s.size - 1 - r.nextInt(min(3, s.size))]; return floatArrayOf(q[0], q[1], q[2]) }; return null } }
