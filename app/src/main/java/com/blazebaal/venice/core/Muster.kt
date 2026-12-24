// The briefing at the start of a shift, for whoever is in the station then: what the commander says, line by line, and which part of the city
// each of the officers present gets. All of it follows from one number, who is there and when it began, so everybody hears the same at the same
// moment and nobody has to be told his part. Pure: jobs/Briefing plays it.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class Muster(val seed: Int, /** the officers there, by number */ val who: List<Int>, /** server time (ms) */ val t0: Double) {
    class Zone(val name: String, val x: Float, val y: Float)
    class Line(/** s after the start */ val at: Float, val text: String)
    private val r = Random(seed * 7919L + 17); private val deck = ZONES.shuffled(r); private val sorted = who.sorted()
    /** the zone of player [id]; alone you get one too */ fun zone(id: Int): Zone? { val i = sorted.indexOf(id); return if (i < 0) null else deck[i % deck.size] }
    val focus = FOCUS[r.nextInt(FOCUS.size)]
    val lines: List<Line>; val length: Float
    init { val l = ArrayList<String>(); l.add(HELLO[r.nextInt(HELLO.size)]); l.add("Priorità di oggi: $focus."); if (sorted.size == 1) l.add("Zona ${deck[0].name}. Se succede qualcosa lì, tocca a te.") else for ((i, z) in deck.take(sorted.size).withIndex()) l.add("${CALL[i % CALL.size]}: ${z.name}."); l.add(CARE[r.nextInt(CARE.size)]); l.add("Buon turno. Fuori.")
        var t = 0.4f; lines = l.map { s -> Line(t, s).also { t += 1.5f + s.length * 0.065f } }; length = t }
    fun time(now: Double) = ((now - t0) / 1000.0).toFloat()
    fun write() = "$seed|${sorted.joinToString(",")}|${t0.toLong()}"
    companion object {
        /** m round the zone's middle; what working in it is worth */ const val R = 700f; const val BONUS = 0.10f
        val ZONES = listOf(Zone("Canal Grande, da Rialto alla Salute", -420f, -120f), Zone("Bacino di San Marco e San Giorgio", 150f, -450f), Zone("Canale della Giudecca", -900f, -850f), Zone("Cannaregio e Fondamente Nove", -250f, 1050f), Zone("Castello e Arsenale", 1150f, 150f), Zone("Santa Croce e Piazzale Roma", -1650f, 480f))
        private val HELLO = listOf("Buongiorno a tutti. Due minuti e vi lascio andare.", "Seduti, comodi. Facciamo in fretta.", "Bene, ci siamo tutti. Ascoltate.")
        private val FOCUS = listOf("eccesso di velocità nei rii stretti", "borseggi agli imbarchi", "barche senza luci dopo il tramonto", "contrabbando ai pontili", "truffe ai turisti", "scarichi abusivi in laguna")
        private val CARE = listOf("Prima si parla, poi si decide. Le multe col motivo sbagliato me le ritrovo sulla scrivania.", "In due sul posto, se potete. Nessuno fa l'eroe da solo.", "Chi arrestate lo portate qui, o chiamate il trasporto. Nessuno resta su una riva.", "Date retta ai testimoni, ma controllate sempre anche loro.")
        private val CALL = listOf("Prima pattuglia", "Seconda pattuglia", "Terza pattuglia", "Quarta pattuglia", "Quinta pattuglia", "Sesta pattuglia")
        fun read(s: String): Muster? { val p = s.split('|'); if (p.size != 3) return null; val w = p[1].split(',').mapNotNull { it.toIntOrNull() }; return if (w.isEmpty() || w.size > 8) null else Muster(p[0].toIntOrNull() ?: return null, w, p[2].toDoubleOrNull() ?: return null) }
    }
}
