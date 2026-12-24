// The control room's radio on a free patrol. Things happen in the city whether you go or not: each is put out to every patrol,
// somebody takes it - you, if you want it, or one of the other boats, which then really sails there with its siren on - and is
// closed on the air. Now and then the room asks for YOU, the nearest: leaving that unanswered costs a little standing. The set
// can be turned down or off. Nothing here opens a window or interrupts anything: it is talk, and boats that move.
// Pure logic: jobs/PoliceRun speaks and draws it; ways are asked for through [want] and planned on a worker.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class PatrolRadio(private val places: List<CallPoint>, seed: Long) {
    enum class Urgency { ROUTINE, SOON, NOW }
    /** [say]: how the room puts it, %s the place; [end]: how it is closed */
    enum class Kind(val label: String, val urgency: Urgency, val weight: Int, val night: Float, val say: List<String>, val end: List<String>) {
        NOISE("Disturbo alla quiete", Urgency.ROUTINE, 10, 2.5f, listOf("segnalazione di disturbo alla quiete in zona %s", "residenti lamentano musica alta, %s", "schiamazzi da una barca ferma, %s"), listOf("musica abbassata, tutto rientrato", "richiamati e allontanati")),
        WAVES("Moto ondoso", Urgency.ROUTINE, 12, 0.3f, listOf("moto ondoso oltre i limiti, %s", "barca veloce segnalata a %s, onde alle rive", "un gondoliere segnala un motoscafo che corre, %s"), listOf("fermata e sanzionata", "nessuna traccia della barca")),
        MOORING("Ormeggio abusivo", Urgency.ROUTINE, 9, 0.5f, listOf("barca ormeggiata davanti a un accesso, %s", "ormeggio non autorizzato in zona %s", "un taxi non riesce ad accostare, posto occupato a %s"), listOf("proprietario rintracciato, barca spostata", "verbale fatto")),
        DRIFT("Barca alla deriva", Urgency.SOON, 8, 1f, listOf("barca alla deriva senza nessuno a bordo, %s", "natante che ha rotto gli ormeggi, zona %s"), listOf("recuperata e ormeggiata", "consegnata al proprietario")),
        BREAKDOWN("Barca in avaria", Urgency.SOON, 9, 0.8f, listOf("barca con motore in avaria, chiedono assistenza a %s", "famiglia ferma col motore spento, %s"), listOf("trainata a riva", "ripartiti da soli")),
        LIGHTS("Barca senza luci", Urgency.SOON, 4, 6f, listOf("natante a luci spente in zona %s", "un vaporetto segnala una barca al buio, %s"), listOf("fermata, fusibile sostituito", "sanzionato")),
        COLLISION("Urto fra barche", Urgency.NOW, 7, 0.9f, listOf("collisione fra due barche a %s, nessun ferito segnalato", "urto contro un pontile, %s", "una barca ha speronato un topo, zona %s"), listOf("rilievi fatti, constatazione firmata", "solo danni leggeri")),
        THEFT("Furto su barca", Urgency.SOON, 7, 1.8f, listOf("furto di un fuoribordo in corso, %s", "barca forzata all'ormeggio, zona %s", "rubata attrezzatura da un'imbarcazione, %s"), listOf("autori fuggiti a piedi", "raccolta la denuncia")),
        STOLEN("Barca rubata", Urgency.NOW, 6, 1.6f, listOf("barca rubata vista passare a %s", "natante rubato stanotte avvistato in zona %s"), listOf("barca ritrovata abbandonata", "persi di vista verso la laguna")),
        POACHING("Pesca di frodo", Urgency.ROUTINE, 5, 1.8f, listOf("raccolta abusiva di vongole, zona %s", "segnalate reti non consentite a %s"), listOf("sequestrate le ceste", "nessuno sul posto")),
        PICKPOCKET("Borseggio", Urgency.SOON, 7, 0.4f, listOf("borseggio alla fermata di %s, due persone si allontanano", "turisti derubati in zona %s"), listOf("fermate due persone", "raccolta la denuncia")),
        FIGHT("Lite", Urgency.NOW, 6, 2f, listOf("lite in corso sulla riva, %s", "due barcaioli vengono alle mani, zona %s"), listOf("divisi, si sono calmati", "identificati tutti")),
        ROBBERY("Rapina", Urgency.NOW, 2, 1.5f, listOf("rapina in un negozio a %s, fuga in barca", "colpo in una gioielleria, zona %s, attenzione: potrebbero essere armati"), listOf("inseguiti e fermati", "ricerche in corso")),
        FLOODED("Barca che affonda", Urgency.NOW, 3, 1f, listOf("barca che imbarca acqua a %s, persone a bordo", "natante semiaffondato in zona %s"), listOf("tutti in salvo", "intervenuti i vigili del fuoco")),
        INWATER("Persona in acqua", Urgency.NOW, 3, 1f, listOf("persona caduta in acqua a %s", "turista in acqua dalla riva, %s"), listOf("già a riva, sta bene", "affidata ai sanitari")),
        SWIM("Bagno in canale", Urgency.ROUTINE, 4, 0.6f, listOf("due ragazzi fanno il bagno in canale, %s", "tuffi da un ponte segnalati a %s"), listOf("usciti e sanzionati", "già andati via")),
        DUMP("Rifiuti in acqua", Urgency.ROUTINE, 4, 0.7f, listOf("scarico di macerie in canale, zona %s", "sacchi gettati in acqua a %s"), listOf("individuata l'impresa", "nessuno sul posto")),
        BRIDGE("Barca incastrata", Urgency.SOON, 3, 0.6f, listOf("barcone fermo sotto un ponte, %s, canale bloccato", "carico troppo alto, bloccato a %s"), listOf("canale liberato", "passato con la marea")),
        DOG("Animale in difficoltà", Urgency.ROUTINE, 3, 0.7f, listOf("un cane è finito in acqua a %s", "cigno ferito segnalato in zona %s"), listOf("recuperato, sta bene", "affidato ai volontari")),
        ESCORT("Scorta", Urgency.ROUTINE, 3, 0.3f, listOf("serve assistenza al passaggio di un trasporto eccezionale, %s", "viabilità acquea per un corteo a %s"), listOf("passaggio terminato", "viabilità ripristinata")),
        /** an event with people on the spot (core/SceneEvent): it says itself what it is; never drawn by lot here */ SCENE("Intervento", Urgency.SOON, 0, 0f, listOf("%s"), listOf("tutto risolto"));
        /** there is a boat to go after (jobs/PoliceRun): the others happen as events, with somebody there */ val afloat get() = this in setOf(NOISE, WAVES, BREAKDOWN, DRIFT, LIGHTS, THEFT, STOLEN, POACHING, ROBBERY)
    }
    enum class State { OPEN, /** you said you are going */ YOURS, /** another patrol is on its way */ TAKEN, /** somebody is there */ THERE, CLOSED }
    class Incident(val id: Int, val kind: Kind, val at: CallPoint, val text: String, /** asked of you by name */ val asked: Boolean, /** what is to be seen there, null: a boat to look for */ val scene: SceneEvent? = null, /** another player's phone keeps its clock */ val far: Boolean = false) { val label get() = scene?.title ?: kind.label; val urgency get() = scene?.let { Urgency.values()[it.kind.urgency] } ?: kind.urgency; @Volatile var state = State.OPEN; /** the control room has it in hand: nobody takes it by himself, for a while */ @Volatile var hold = false; /** who is on it, when it is another player */ @Volatile var who = ""; var t = 0f; var by: Patrol? = null; var work = 0f; internal var asks = 0 }
    /** another patrol boat: it lives on the water, cruising from place to place until it takes something */
    class Patrol(val n: Int, val name: String, var x: Float, var y: Float) { var h = 0f; var v = 0f; @Volatile var route: FloatArray? = null; internal var seg = 0; var job: Incident? = null; internal var waiting = false; internal var rest = 0f; internal var lost = 0; val siren get() = job != null && job!!.state == State.TAKEN && job!!.urgency != Urgency.ROUTINE }
    sealed class Ev { /** [who] speaks on the air */ class Say(val who: String, val text: String, val incident: Incident?) : Ev(); class Standing(val by: Float, val why: String) : Ev(); class Gone(val incident: Incident) : Ev() }

    private val rnd = Random(seed); private var next = 1; private var nextT = 25f
    val patrols = ArrayList<Patrol>(); val incidents = ArrayList<Incident>()
    /** the set: off, you hear nothing and nobody asks for you (the city goes on) */
    var on = true
    /** in the middle of a stop: only the gravest things are said, and nobody asks for you */
    var busy = false
    var night = false
    /** a way a patrol needs: x, y, x, y; answer it with [route] */
    @Volatile var want: FloatArray? = null; private set
    private var wantFor: Patrol? = null

    fun begin(x: Float, y: Float, n: Int = 4) {
        patrols.clear(); incidents.clear(); val far = places.filter { hypot(it.cx - x, it.cy - y) in 350f..2600f }.ifEmpty { places }
        if (far.isEmpty()) return
        for (i in 0 until n) { val p = far[rnd.nextInt(far.size)]; patrols.add(Patrol(i + 2, "Pattuglia ${NAMES[i % NAMES.size]}", p.cx, p.cy).also { it.rest = 5f + 20f * rnd.nextFloat() }) }
    }
    private fun kind(): Kind { var s = 0f; val w = Kind.values().map { k -> (k.weight * (if (night) k.night else 1f)).also { s += it } }; var u = rnd.nextFloat() * s; for ((i, k) in Kind.values().withIndex()) { u -= w[i]; if (u <= 0f) return k }; return Kind.NOISE }

    /** something happens near enough to matter; [asked]: put to you by name */
    fun happen(px: Float, py: Float, k: Kind? = null, asked: Boolean? = null): Incident? {
        // most of what happens is people: somebody has called, somebody is there
        val make = scenes; if (make != null && (k == null && rnd.nextFloat() < 0.6f || k != null && !k.afloat)) make(px, py, night)?.let { e -> val d = hypot(e.at.cx - px, e.at.cy - py); val near = patrols.none { it.job == null && hypot(it.x - e.at.cx, it.y - e.at.cy) < d }
            return Incident(next++, Kind.SCENE, e.at, e.text, asked ?: (near && on && !busy && d < 1500f && rnd.nextFloat() < 0.55f), e).also { incidents.add(it) } }
        @Suppress("NAME_SHADOWING") val k = k ?: kind().let { if (make == null || it.afloat) it else Kind.WAVES }
        val l = places.filter { it.name.isNotBlank() && hypot(it.cx - px, it.cy - py) in 250f..2200f && incidents.none { i -> i.at === it } }; if (l.isEmpty()) return null
        val at = l[rnd.nextInt(l.size)]; val d = hypot(at.cx - px, at.cy - py)
        val nearest = patrols.none { it.job == null && hypot(it.x - at.cx, it.y - at.cy) < d }
        val you = asked ?: (nearest && on && !busy && d < 1300f && rnd.nextFloat() < 0.45f)
        return Incident(next++, k, at, String.format(k.say[rnd.nextInt(k.say.size)], at.name), you).also { incidents.add(it) }
    }
    /** you take it */
    fun take(i: Incident, ev: MutableList<Ev>): Boolean {
        if (i.state != State.OPEN) return false
        i.state = State.YOURS; ev.add(Ev.Say(YOU, "Pattuglia uno, ricevuto. Andiamo noi.", i)); return i.scene == null      // (an event is jobs/SceneRun's from here on)
    }
    /** you say no, plainly: nobody minds much when others are free */
    fun refuse(i: Incident, ev: MutableList<Ev>) { if (i.state != State.OPEN) return; ev.add(Ev.Say(YOU, "Centrale, siamo impegnati. Passo.", i)); if (i.asked) ev.add(Ev.Standing(-0.3f, "Chiamata rifiutata: eri la pattuglia più vicina")); hand(i, ev) }
    /** yours no more, something urgent has come: another patrol goes on with it, and nobody minds */ fun pass(i: Incident, ev: MutableList<Ev>) { if (i.state == State.CLOSED) return; if (i === chase) chase = null; i.state = State.OPEN; i.t = 0f; hand(i, ev) }
    /** you are done with it, well ([good]) or not */
    fun done(i: Incident, good: Boolean, ev: MutableList<Ev>) { if (i === chase) { caught = if (good) 1 else -1; chase = null }; if (i.state != State.YOURS && i.state != State.THERE) return; ev.add(Ev.Say(YOU, "Centrale, a ${i.at.name} ${if (good) "tutto risolto" else "non c'è più nessuno"}.", i)); close(i, ev) }
    private fun close(i: Incident, ev: MutableList<Ev>) { i.state = State.CLOSED; i.t = 0f; i.by?.let { it.job = null; it.rest = 6f + 10f * rnd.nextFloat(); it.route = null }; ev.add(Ev.Gone(i)) }
    /** the nearest free patrol goes; false: none is free yet */
    private fun hand(i: Incident, ev: MutableList<Ev>): Boolean {
        val p = patrols.filter { it.job == null }.minByOrNull { hypot(it.x - i.at.cx, it.y - i.at.cy) } ?: return false
        i.state = State.TAKEN; i.by = p; i.t = 0f; p.job = i; p.route = null; p.waiting = false; p.rest = 0f; p.lost = 0
        if (heard(i)) ev.add(Ev.Say(p.name, listOf("ricevuto, andiamo noi.", "siamo in zona, ci pensiamo noi.", "arriviamo in pochi minuti.")[rnd.nextInt(3)], i)); return true
    }
    private fun heard(i: Incident) = on && (!busy || i.urgency == Urgency.NOW && i.scene?.kind?.armed == true || i.kind == Kind.ROBBERY || i.state == State.YOURS)

    fun update(dt: Float, px: Float, py: Float, ev: MutableList<Ev>) {
        if (dt <= 0f) return
        if (later.isNotEmpty()) { ev.addAll(later); later.clear() }
        nextT -= dt
        if (nextT <= 0f) {
            nextT = (40f + 70f * rnd.nextFloat()) * pace
            if (incidents.count { it.state != State.CLOSED } < 4) happen(px, py)?.let { i -> if (heard(i)) ev.add(Ev.Say(ROOM, if (i.asked) "Centrale a pattuglia uno: ${i.text}. Siete i più vicini, potete andare?" else "Centrale a tutte le pattuglie: ${i.text}.", i)) }
        }
        val it = incidents.iterator()
        while (it.hasNext()) {
            val i = it.next(); i.t += dt; if (i.far && i.state != State.CLOSED) continue
            when (i.state) {
                State.OPEN -> if (!i.hold || i.t > 75f) {
                    val wait = if (i.asked) 26f else if (i.urgency == Urgency.NOW) 14f else 16f
                    if (i.t > wait) {
                        if (i.asked && i.asks == 0 && on && !busy) { i.asks = 1; i.t = 12f; ev.add(Ev.Say(ROOM, "Pattuglia uno, mi ricevete? Serve qualcuno a ${i.at.name}.", i)) }
                        else { if (i.asked && i.asks < 2 && on && !busy) { i.asks = 2; ev.add(Ev.Standing(-0.5f, "Nessuna risposta alla centrale")) }; if (!hand(i, ev) && i.t > 150f) close(i, ev) }
                    }
                }
                State.TAKEN -> { val p = i.by!!; if (hypot(p.x - i.at.cx, p.y - i.at.cy) < 14f) { i.state = State.THERE; i.t = 0f; i.work = 25f + 50f * rnd.nextFloat(); if (heard(i)) ev.add(Ev.Say(p.name, "siamo sul posto, ${i.at.name}.", i)) } else if (i.t > 600f) close(i, ev) }
                State.THERE -> if (i.by != null && i.t > i.work) { if (heard(i)) ev.add(Ev.Say(i.by!!.name, "${i.at.name}: ${i.scene?.kind?.end?.replaceFirstChar { q -> q.lowercase() } ?: (i.kind.end[rnd.nextInt(i.kind.end.size)] + ".")}", i)); close(i, ev) }
                State.YOURS -> if (i.scene == null && i.t > 900f) close(i, ev)
                State.CLOSED -> if (i.t > 5f) it.remove()
            }
        }
        for (p in patrols) sail(p, dt)
    }
    fun route(r: FloatArray?) {
        val p = wantFor; val w = want; want = null; wantFor = null; if (p == null) return; p.waiting = false
        val j = p.job; if (j != null && w != null && hypot(w[2] - j.at.cx, w[3] - j.at.cy) > 1f) return      // it was given a job meanwhile: that way is no use now
        // no way there: it tries again, less and less often (a way costs a lot to look for)
        if (r == null || r.size < 4) { p.rest = min(60f, 4f * (1 shl min(4, p.lost))); p.lost++ } else { p.route = r; p.seg = 0; p.lost = 0 }
    }
    /** help is asked for at (x, y): the nearest patrol that isn't on a job goes there; null: they are all busy */
    fun backup(x: Float, y: Float): Patrol? {
        if (want != null) return null
        val p = patrols.filter { it.job == null }.minByOrNull { hypot(it.x - x, it.y - y) } ?: return null
        p.route = null; p.waiting = true; p.rest = 0f; wantFor = p; want = floatArrayOf(p.x, p.y, x, y); return p
    }
    private fun sail(p: Patrol, dt: Float) {
        val r = p.route
        if (r == null) {
            p.v = max(0f, p.v - 3f * dt); p.rest -= dt
            val i = p.job; if (i != null && i.state == State.THERE) return
            if (want == null && !p.waiting && p.rest <= 0f) {
                val q = i?.at ?: places.filter { hypot(it.cx - p.x, it.cy - p.y) in 300f..1500f }.let { l -> if (l.isEmpty()) null else l[rnd.nextInt(l.size)] } ?: return
                p.waiting = true; wantFor = p; want = floatArrayOf(p.x, p.y, q.cx, q.cy)
            }
            return
        }
        // along its way: fast with the siren, gently for the bends and into the berth
        val n = r.size / 2; val top = if (p.siren) 16f else if (p.job != null) 8f else 4.5f
        while (p.seg < n - 2 && hypot(r[p.seg * 2 + 2] - p.x, r[p.seg * 2 + 3] - p.y) < 1.2f + p.v * 0.10f) p.seg++
        val tx = r[p.seg * 2 + 2]; val ty = r[p.seg * 2 + 3]; val d = hypot(tx - p.x, ty - p.y); val a = atan2(ty - p.y, tx - p.x); val e = Pilot.wrap(a - p.h)
        val left = hypot(r[n * 2 - 2] - p.x, r[n * 2 - 1] - p.y); val goal = min(top, 1.2f + left * 0.22f) * (1f - 0.75f * min(1f, abs(e) / 0.9f))
        p.v += (goal - p.v).coerceIn(-6f * dt, 2.6f * dt); p.h += e * min(1f, dt * 3.2f); val m = min(p.v * dt, d)
        if (d > 1e-3f) { p.x += (tx - p.x) / d * m; p.y += (ty - p.y) / d * m }
        if (left < 5f && p.seg >= n - 2) { p.route = null; p.rest = 12f + 40f * rnd.nextFloat() }
    }
    // ---- what jobs/SceneRun has to say on the air, and to do to the list
    private val later = ArrayList<Ev>()
    /** how much slower things happen, when there are others on duty whose own phones make them happen too */ var pace = 1f
    fun tell(who: String, text: String, i: Incident? = null) { later.add(Ev.Say(who, text, i)) }
    /** the control room sends patrol [n] */ fun send(i: Incident, n: Int): Boolean { val p = patrols.firstOrNull { it.n == n } ?: return false; if (i.state != State.OPEN) return false; p.job?.let { j -> j.by = null; j.state = State.OPEN; j.t = 0f }; i.state = State.TAKEN; i.by = p; i.t = 0f; p.job = i; p.route = null; p.waiting = false; p.rest = 0f; p.lost = 0; later.add(Ev.Say(p.name, "ricevuto, andiamo noi.", i)); return true }
    fun rate(by: Float, why: String) { later.add(Ev.Standing(by, why)) }
    fun shut(i: Incident) { if (i.state == State.CLOSED) return; i.state = State.CLOSED; i.t = 0f; i.by?.let { it.job = null; it.rest = 6f; it.route = null }; later.add(Ev.Gone(i)) }
    /** another player's event, put on your list */
    fun join(e: SceneEvent): Incident = Incident(next++, Kind.SCENE, e.at, e.text, false, e, true).also { incidents.add(it) }
    /** whoever did it has got away in a boat: a boat to go after, if you want */
    fun flee(at: CallPoint, looks: String) { val i = Incident(next++, Kind.ROBBERY, at, "$looks è scappato in barca da ${at.name}", true); incidents.add(i); later.add(Ev.Say(ROOM, "Centrale a pattuglia uno: ${i.text}. Lo inseguite voi?", i)); chase = i }
    @Volatile var chase: Incident? = null; /** how that ended: 1 you have them, -1 not; read once */ @Volatile var caught = 0
    companion object { /** makes an event near (x, y); null while there is nobody to make them */ @Volatile var scenes: ((Float, Float, Boolean) -> SceneEvent?)? = null
        const val ROOM = "Centrale"; const val YOU = "Tu"; private val NAMES = listOf("due", "tre", "quattro", "cinque", "sei", "sette") }
}
