// A fine is a ticket with a reason and an amount: which reasons one can choose from for somebody at an event (one is right, if they did it), what
// they say when it is put in their hand, and what stays on their file for the next time. Pure.
package com.blazebaal.venice.core

import java.util.Random

object Ticket {
    class Reason(val label: String, val eur: Int, val of: Wrong?)
    private val ALL = listOf(Reason("Conduzione in stato di ebbrezza", 543, Wrong.DRUNK), Reason("Pesca abusiva in laguna", 1000, Wrong.POACH), Reason("Disturbo della quiete", 309, Wrong.NUISANCE), Reason("Danni a cose altrui", 420, Wrong.DAMAGE), Reason("Scarico abusivo di rifiuti", 600, Wrong.DUMP),
        Reason("Procurato allarme", 516, Wrong.HOAX), Reason("Navigazione pericolosa", 344, Wrong.RECKLESS), Reason("Bivacco sulla riva", 100, null), Reason("Occupazione della fondamenta", 173, null), Reason("Rifiuto di dare i documenti", 206, null))
    /** three to choose from for person [p] of [e], the same on every phone */
    fun reasons(e: SceneEvent, p: SceneEvent.Person): List<Reason> { val r = Random(p.seed * 131 + 7); val fit = ALL.filter { it.of != null && it.of == e.wrong }; val rest = ALL.filter { it !in fit }.shuffled(r); return (fit + rest).take(3).shuffled(r) }
    /** is it the one: they did it, and that is what it was */
    fun right(e: SceneEvent, p: SceneEvent.Person, k: Int) = p.guilty && reasons(e, p).getOrNull(k)?.of == e.wrong
    fun says(e: SceneEvent, p: SceneEvent.Person, k: Int): String { val q = reasons(e, p).getOrNull(k); val l = when { q == null || !p.guilty -> INNOCENT; q.of == e.wrong -> MEEK; else -> SLY }; return l[Math.floorMod(p.seed.toInt(), l.size)].replace("{e}", "${q?.eur ?: 0}") }
    private val INNOCENT = listOf("{e} euro? E per cosa? Io non ho fatto niente!", "Questa la porto dal giudice di pace, glielo dico subito.", "Ma è assurdo! Chieda in giro, chieda!")
    private val MEEK = listOf("{e} euro... Va bene. Me la sono cercata.", "D'accordo, pago. Non succederà più.", "{e} euro! Mia moglie mi ammazza. Va bene, va bene.")
    private val SLY = listOf("Ah. Solo questo? Va bene, buona serata.", "Come vuole lei... grazie, arrivederci.")
    /** one line for their file */ fun line(q: Reason, place: String) = "multa da ${q.eur} €: ${q.label.lowercase()}, $place"
}
