// What can be done in the rooms behind the corridor: your locker and what you take from it, the people in the cells and the talk across the table, the
// commander, the files and medals, the armoury's window and the shelves of what was seized. jobs/StationVisit walks you there and asks this what is in front of you.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.StationVisit.Aim
import com.blazebaal.venice.jobs.StationVisit.Card
import com.blazebaal.venice.jobs.StationVisit.Choice
import com.blazebaal.venice.ui.Events
import kotlin.math.*

object StationDeeds {
    private val V = StationVisit
    /** your locker's door: 0 shut .. 1 open */ @Volatile var locker = 0f; private set; private var want = false
    /** the talk going on across the table */ @Volatile var talk: Interview? = null; private set; private var guest: StationCrew.Person? = null; private var home: StationPlan.Spot? = null
    private var rec = Honours.Rec(0, 0, 0f, 0f, 0, 0); private var recT = 0f; private var shelf: Map<CaseBook.Goods, CaseBook.Case> = emptyMap()

    fun begin() { Briefing.left(); locker = 0f; want = false; talk = null; guest = null; home = null; recT = 0f; look() }
    private fun site() = Station.sites.indexOf(V.site)
    private fun look() { rec = Cases.record(); shelf = Cases.book.shelf(site()) }
    fun guests(): List<StationCrew.Guest> = Cases.book.held(site(), System.currentTimeMillis(), if (V.id == "hq") 2 else 1).map { StationCrew.Guest(it.n, it.name, it.woman, it.look) }
    fun tick(dt: Float) { Briefing.tick { t -> val q = V.crew?.people?.firstOrNull { it.role == StationCrew.Role.CHIEF }; if (q != null) told(q, if (V.id == "hq") "Comandante Zorzi" else "Commissario Dolfin", t) }; locker = if (want || Briefing.locker) min(1f, locker + dt / 0.7f) else max(0f, locker - dt / 0.7f); recT -= dt; if (recT <= 0f) { recT = 2f; look() } }
    /** is the thing there to be seen (render/StationRooms) */
    fun have(n: String): Boolean { val k = n.removePrefix("item_"); return if (k in Cases.KIT) k !in Cases.kit else Honours.ALL.firstOrNull { it.piece == k }?.has?.invoke(rec) ?: shelf.keys.any { it.piece == k } }
    fun swing(n: String): Float = if (n == "hinge_armadietto") locker.let { it * it * (3f - 2f * it) } * 1.9f else 0f

    // ---------------------------------------------------------------- what is in front of you
    /** the best of what [score] (x, y, z, reach) makes of the places here; null: nothing */
    fun target(p: StationPlan, score: (Float, Float, Float, Float) -> Float, put: (Float, () -> Aim) -> Unit) {
        if (talk != null) return
        for (s in p.spots) { val k = s.kind
            if (k.startsWith("item_")) { val n = k.substring(5); if (!have(k)) continue
                if (n in Cases.KIT) { if (locker > 0.8f) put(score(s.x, s.y, s.z, 1.7f) * 1.6f) { Aim(k, TAKE.getValue(n), s, null, null) } }
                else if (Honours.ALL.none { it.piece == n }) put(score(s.x, s.y, s.z + 0.05f, 2.2f) * 1.1f) { Aim(k, "GUARDA IL REPERTO", s, null, null) } }
            val l = when (k) { "locker" -> if (want) "CHIUDI L'ARMADIETTO" else "APRI L'ARMADIETTO"; "files" -> "LEGGI IL FASCICOLO"; "medals" -> "GUARDA LE MEDAGLIE"; "goods" -> "REPERTI"; else -> "" }; if (l.isEmpty()) continue
            put(score(s.x + cos(s.a) * 0.55f, s.y + sin(s.a) * 0.55f, Float.NaN, 1.75f) * (if (k == "locker" && want) 0.7f else 1f)) { Aim(k, l, s, null, null) } }
    }
    private val TAKE = mapOf("divisa" to "INDOSSA LA DIVISA", "radio" to "PRENDI LA RADIO", "torcia" to "PRENDI LA TORCIA", "manette" to "PRENDI LE MANETTE", "batteria" to "PRENDI LA BATTERIA")
    private val TAKEN = mapOf("divisa" to "Divisa indossata", "radio" to "Radio alla spalla", "torcia" to "Torcia in tasca", "manette" to "Manette alla cintura", "batteria" to "Batteria carica: il Telelaser aggancia prima")
    /** true: it was one of mine */
    fun act(a: Aim): Boolean {
        val k = a.kind
        when { k == "locker" -> { want = !want; Briefing.locker(want); V.sound("locker", a.spot!!.x, a.spot.y, 0.6f) }
            k.startsWith("item_") -> { val n = k.substring(5)
                if (n in Cases.KIT) { Cases.kit.add(n); Cases.save(); V.sound(if (n == "divisa") "paper" else "keys", a.spot!!.x, a.spot.y, 0.6f); V.say(TAKEN.getValue(n) + if (Cases.fullKit) ". Dotazione completa: a fine turno vale il 5% in più" else "  ·  ${Cases.kit.size} di ${Cases.KIT.size}") }
                else shelf.entries.firstOrNull { it.key.piece == n }?.let { (g, c) -> V.say("${g.label}  ·  caso ${c.n}, ${c.title}  ·  ${c.name}") } }
            k == "files" -> { V.file = 0; V.card = Card.FILE; V.sound("paper", a.spot!!.x, a.spot.y, 0.5f) }
            k == "medals" -> { V.file = 1; V.card = Card.FILE; Audio.ui() }
            k == "goods" -> V.say(if (shelf.isEmpty()) "Sugli scaffali non c'è ancora niente di tuo" else shelf.entries.joinToString("  ·  ") { "${it.key.label} (caso ${it.value.n})" })
            else -> return false }
        return true
    }

    // ---------------------------------------------------------------- who is in front of you
    private fun of(l: List<String>) = l[(Math.random() * l.size).toInt() % l.size]
    private fun told(q: StationCrew.Person, who: String, s: String) { V.crew?.talk(q, 1.4f + s.length * 0.06f); V.speak(who, s, q, floatArrayOf(q.x, q.y, 0.2f)) }
    /** true: somebody of mine */
    fun talkTo(q: StationCrew.Person): Boolean { when (q.role) { StationCrew.Role.HELD -> held(q); StationCrew.Role.CHIEF -> chief(q); StationCrew.Role.KEEPER -> keeper(q); else -> return false }; return true }
    private fun close() { V.card = Card.NONE }

    private fun held(q: StationCrew.Person) {
        val c = Cases.book.cases.firstOrNull { it.n == q.case } ?: return; told(q, q.name, of(if (c.told > 0) StationTalk.HELD_TOLD else StationTalk.HELD)); val l = ArrayList<Choice>()
        if (c.told < 0) l.add(Choice("Portalo a parlare", "Sala interrogatori: hai tre domande") { close(); interview(q, c) })
        l.add(Choice("Perché è qui?", "") { close(); V.say("Caso ${c.n}  ·  ${c.title}" + (c.goods?.let { "  ·  sequestrato: ${it.label.lowercase()}" } ?: "") + when (c.told) { 2 -> "  ·  ha confessato"; 1 -> "  ·  ha parlato, in parte"; 0 -> "  ·  non parla"; else -> "" }) })
        l.add(Choice("Lascialo stare", "") { close() }); V.ask(q.name, l)
    }
    private fun interview(q: StationCrew.Person, c: CaseBook.Case) {
        val p = V.plan ?: return; val a = p.spot("asked") ?: return; val b = p.spot("asker") ?: return
        V.cut { home = q.seat; guest = q; V.crew?.put(q, a); V.you.put(b.x - cos(b.a) * 0.55f, b.y - sin(b.a) * 0.55f, b.a); V.you.room = p.roomAt(b.x, b.y); V.you.sit(b); val t = Interview(c); talk = t; V.speak("Tu", StationTalk.ASK, null, floatArrayOf(b.x, b.y, 0.1f)); ways(q, t) }
    }
    private fun ways(q: StationCrew.Person, t: Interview): Unit = V.ask("${q.name}  ·  domanda ${t.round + 1} di 3", Interview.Way.values().map { w -> Choice(w.label, "") { val s = t.ask(w); told(q, q.name, s); if (t.over) done(q, t) else ways(q, t) } })
    private fun done(q: StationCrew.Person, t: Interview) {
        t.case.told = t.result; Cases.save(); val e = when (t.result) { 2 -> 120f; 1 -> 45f; else -> 0f }; if (e > 0f) { Jobs.credit(e); Events.post(if (t.result == 2) "CONFESSIONE  € ${JobStats.euro(e)}" else "HA PARLATO  € ${JobStats.euro(e)}", Events.GOOD, "caso ${t.case.n}, ${t.case.title}", cooldownMs = 0) }
        V.ask(if (t.result == 2) StationTalk.TOLD_ALL else q.name, listOf(Choice("Riportalo in cella", "") { close(); back() }))
    }
    /** out of the interview, by the door or by the button: everybody where they were */
    fun back() { val q = guest ?: return; val h = home; val p = V.plan ?: return; V.cut { talk = null; guest = null; home = null; if (h != null) V.crew?.put(q, h); val s = p.spots.filter { it.kind == "bars" }.minByOrNull { b -> h?.let { hypot(b.x - it.x, b.y - it.y) } ?: 0f }; if (s != null) { V.you.put(s.x, s.y, s.a); V.you.room = p.roomAt(s.x, s.y) } } }

    private fun chief(q: StationCrew.Person) {
        val who = if (V.id == "hq") "Comandante Zorzi" else "Commissario Dolfin"; val fresh = V.news(Honours.ALL.filter { it.has(rec) }.map { it.piece }); told(q, who, if (fresh) StationTalk.NEWS else of(StationTalk.CHIEF)); val v = PoliceRun.standing
        V.ask(who, listOf(
            Choice("Facciamo il briefing", if (Others.together) "per tutti gli agenti in stazione" else "le priorità di oggi e la tua zona") { close(); Briefing.call() },
            Choice("Come sto andando?", "") { told(q, who, of(if (rec.shifts == 0) StationTalk.NEW else if (v >= 4.2f) StationTalk.CHIEF_GOOD else if (v >= 3f) StationTalk.CHIEF_FAIR else StationTalk.CHIEF_POOR)); close() },
            Choice("Posso vedere il mio fascicolo?", "Il tuo servizio e i casi chiusi") { V.file = 0; V.card = Card.FILE }, Choice("Mi dia un consiglio", "") { told(q, who, of(StationTalk.ADVICE)); close() }, Choice("Buona giornata", "") { close() }))
    }
    private fun keeper(q: StationCrew.Person) {
        told(q, q.name, of(StationTalk.KEEPER)); val l = ArrayList<Choice>()
        l.add(Choice("Mi serve una batteria per il Telelaser", "") { close(); if ("batteria" in Cases.kit) told(q, q.name, StationTalk.BATTERY_HAVE) else { Cases.kit.add("batteria"); Cases.save(); told(q, q.name, StationTalk.BATTERY); V.say(TAKEN.getValue("batteria")) } })
        l.add(Choice("Cosa c'è in deposito?", "") { close(); told(q, q.name, if (shelf.isEmpty()) StationTalk.SHELF_EMPTY else StationTalk.SHELF) })
        val give = shelf.entries.filter { it.key != CaseBook.Goods.PISTOLA && it.key != CaseBook.Goods.DOCUMENTI }.toList()
        if (give.isNotEmpty()) l.add(Choice("Restituiamo qualcosa al proprietario", "€ 25 di riconoscenza") { V.ask(q.name, give.take(5).map { (g, c) -> Choice(g.label, "caso ${c.n}, ${c.title}") { close(); c.back = true; Cases.save(); look(); told(q, q.name, StationTalk.RETURNED); Jobs.credit(25f); Events.post("RESTITUITO  € 25", Events.GOOD, g.label, cooldownMs = 0) } } + Choice("Ci ripenso", "") { close() }) })
        l.add(Choice("Niente, grazie", "") { close() }); V.ask(q.name, l)
    }
}
