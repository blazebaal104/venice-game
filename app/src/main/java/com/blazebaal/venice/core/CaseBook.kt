// The cases you have closed: who was brought in, what for, what was taken from them. The stations show it (the cells, the commander's files, the shelves of
// what was seized). One line each, kept by jobs/Cases; pure, so that it can be tested.
package com.blazebaal.venice.core

class CaseBook {
    /** what may lie on the shelves of the evidence room; [piece] is its mesh there */
    enum class Goods(val label: String, val piece: String) { MOTORE("Motore fuoribordo", "motore"), CASSA("Cassa senza bolle", "cassa"), RETI("Reti e ceste vietate", "reti"), CHIAVI("Chiavi di una barca", "chiavi"), STEREO("Impianto stereo", "stereo"), BOTTIGLIE("Bottiglie", "bottiglie"), PISTOLA("Pistola, sigillata", "pistola"), DOCUMENTI("Documenti falsi", "documenti") }
    class Case(val n: Int, val at: Long, val name: String, /** a PoliceCalls.Kind's name, "ARMED", or "" */ val kind: String, val title: String, val cuffed: Boolean, val woman: Boolean, val site: Int, val look: String, /** -1 never asked, 0 said nothing, 1 told a part, 2 told everything */ var told: Int = -1, /** given back to whoever owns it */ var back: Boolean = false) {
        val goods get(): Goods? = when (kind) { "ENGINES" -> Goods.MOTORE; "SMUGGLE" -> Goods.CASSA; "POACH" -> Goods.RETI; "STOLEN" -> Goods.CHIAVI; "PARTY" -> Goods.STEREO; "DRUNK" -> Goods.BOTTIGLIE; "ARMED" -> Goods.PISTOLA; "PAPERS", "RUNAWAY" -> Goods.DOCUMENTI; else -> null }
    }
    val cases = ArrayList<Case>()
    fun add(at: Long, name: String, kind: String, title: String, cuffed: Boolean, woman: Boolean, site: Int, look: String): Case {
        val c = Case((cases.maxOfOrNull { it.n } ?: 0) + 1, at, clean(name).ifBlank { "Sconosciuto" }, kind, clean(title), cuffed, woman, site, clean(look)); cases.add(c); while (cases.size > KEEP) cases.removeAt(0); return c
    }
    /** who is still in the cells of station [site] at [now]: in handcuffs, brought in less than [HOURS] ago, the last [n] */
    fun held(site: Int, now: Long, n: Int): List<Case> = cases.filter { it.site == site && it.cuffed && now - it.at in 0..HOURS * 3600_000L }.takeLast(n).reversed()
    /** what lies on the shelves of [site]: the last case for each kind of thing, unless it went back */
    fun shelf(site: Int): Map<Goods, Case> { val o = LinkedHashMap<Goods, Case>(); for (c in cases) if (c.site == site) { val g = c.goods ?: continue; if (c.back) o.remove(g) else o[g] = c }; return o }
    fun save(): String = cases.joinToString("\n") { "${it.n}\t${it.at}\t${it.name}\t${it.kind}\t${it.title}\t${if (it.cuffed) 1 else 0}\t${if (it.woman) 1 else 0}\t${it.site}\t${it.look}\t${it.told}\t${if (it.back) 1 else 0}" }
    fun load(s: String) { cases.clear(); for (l in s.split('\n')) { val p = l.split('\t'); if (p.size < 11) continue; try { cases.add(Case(p[0].toInt(), p[1].toLong(), p[2], p[3], p[4], p[5] == "1", p[6] == "1", p[7].toInt(), p[8], p[9].toInt().coerceIn(-1, 2), p[10] == "1")) } catch (e: NumberFormatException) {} } }
    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').trim()
    companion object { const val KEEP = 60; const val HOURS = 24L }
}

/** the medals and commendations in the commander's office: what each asks for */
object Honours {
    class Rec(val shifts: Int, val tasks: Int, val earned: Float, val standing: Float, val cases: Int, val told: Int)
    class Honour(val piece: String, val name: String, val how: String, val has: (Rec) -> Boolean)
    val ALL = listOf(
        Honour("medaglia_0", "Primo turno", "finisci un turno", { it.shifts >= 1 }), Honour("medaglia_1", "Cinque interventi", "chiudi 5 interventi", { it.tasks >= 5 }), Honour("medaglia_2", "Venticinque interventi", "chiudi 25 interventi", { it.tasks >= 25 }),
        Honour("medaglia_3", "Custodia", "porta 5 persone in stazione", { it.cases >= 5 }), Honour("medaglia_4", "Fiducia della città", "reputazione 4,5 o più", { it.standing >= 4.5f && it.tasks >= 5 }), Honour("medaglia_5", "Cento interventi", "chiudi 100 interventi", { it.tasks >= 100 }),
        Honour("encomio_0", "Attestato di servizio", "finisci 10 turni", { it.shifts >= 10 }), Honour("encomio_1", "Encomio", "3 confessioni", { it.told >= 3 }), Honour("encomio_2", "Merito", "guadagna 5.000 euro in servizio", { it.earned >= 5000f }))
}

/** a talk across the steel table: three times you choose how to ask; what works depends on who sits there */
class Interview(val case: CaseBook.Case) {
    enum class Way(val label: String) { CALM("Con calma: racconta con parole tue"), FACTS("I fatti: ti ho visto, e lo sai"), SILENCE("Non dire niente, e aspetta") }
    private val r = java.util.Random(case.n * 7919L + case.name.hashCode()); /** which way opens them, and which one shuts them up */ private val opens = Way.values()[r.nextInt(3)]; private val shuts = Way.values().filter { it != opens }[r.nextInt(2)]
    var round = 0; private set; var trust = 0; private set
    val over get() = round >= 3
    /** 0 nothing, 1 a part, 2 everything */ val result get() = if (trust >= 2) 2 else if (trust >= 1) 1 else 0
    /** the answer to what you tried */
    fun ask(w: Way): String { round++; val d = if (w == opens) 1 else if (w == shuts) -1 else 0; trust = (trust + d).coerceIn(-2, 3); val l = if (over) END[result] else if (d > 0) WARM else if (d < 0) COLD else SO; return l[r.nextInt(l.size)] }
    companion object {
        val WARM = listOf("Va bene... non è andata proprio come ho detto.", "Lei almeno ascolta. Le dico una cosa.", "Mi serviva un momento. Ecco com'è andata.")
        val SO = listOf("L'ho già detto al suo collega.", "Posso avere un bicchiere d'acqua?", "Non so di che cosa parla.")
        val COLD = listOf("Così non le dico più niente.", "Voglio il mio avvocato.", "Se fa così, sto zitto.")
        val END = listOf(listOf("Non ho altro da dire. Aspetto l'avvocato."), listOf("D'accordo, c'ero anch'io. Ma il resto non lo so."), listOf("Le dico tutto: il posto, i nomi, tutto. Sono stanco di scappare."))
    }
}
