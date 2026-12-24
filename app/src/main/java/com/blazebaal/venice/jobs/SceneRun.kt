// The events with people in them (core/SceneEvent) in the running game: made for the radio, taken, shared with the others on duty, played from the boat moored by
// the quay, paid. Each has one phone that keeps its clock, the one that made it (when that leaves, the lowest number left takes over); what anybody does is told
// to all and adds up the same in any order. The GL thread's, but for the taps and what is marked volatile. Drawn by render/SceneArt, asked by ui/SceneHud.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import kotlin.math.*

object SceneRun {
    class Entry(val e: SceneEvent, @Volatile var owner: Int) { var incident: PatrolRadio.Incident? = null; /** players on it, by number */ val on = LinkedHashSet<Int>(); var overT = 0f; var paid = false; /** seconds since each fled */ val ran = HashMap<Int, Float>(); var near = false }
    private val book = LinkedHashMap<String, Entry>()
    /** all that are going on, for the picture */ @Volatile var all: List<Entry> = emptyList(); private set
    /** the one you have taken */ @Volatile var mine: Entry? = null; private set
    /** you are at it, talking */ @Volatile var open = false; private set
    /** you could be: the button */ @Volatile var offer = false; private set
    /** whom you look at, by number */ @Volatile var pick = -1
    @Volatile var tap: String? = null
    class Line(val who: String, val text: String, val until: Long, /** whose head it is over, -1 nobody's */ val n: Int); @Volatile var line: Line? = null; private set
    class Busy(val what: String, val from: Long, val until: Long, val then: String); @Volatile var busy: Busy? = null; private set
    class Done(val e: SceneEvent, val r: SceneEvent.Result, val eur: Float, val at: Long); @Volatile var done: Done? = null
    /** heads in the picture, from render/SceneArt: x, y (0..1), whose */ @Volatile var heads: List<FloatArray> = emptyList()
    /** the stories, how far each has got, for the shift board */ val told get() = director?.told?.toMap() ?: emptyMap()
    @Volatile private var director: SceneDirector? = null; private val ground = HashMap<CallPoint, List<FloatArray>?>(); private var world: WorldMap? = null; private var ctx: Context? = null; private var pts: List<CallPoint> = emptyList(); private var wired = false; private var saidT = 0f; private var sent = ""; private var lookAt = 0L
    /** closed today: for the end of the shift */ class Log(val title: String, val place: String, val stars: Int, val eur: Float, val truth: String, val who: List<Int>); private val logs = ArrayList<Log>(); val today: List<Log> get() = synchronized(logs) { logs.toList() }
    fun newDay() = synchronized(logs) { logs.clear() }

    private fun spots(p: CallPoint): List<FloatArray>? = synchronized(ground) { ground.getOrPut(p) { world?.let { SceneGround.find(it, p) } } }
    /** how practised you are, 0..1 */ private fun skill() = min(1f, JobStats.of("polizia").tasks / 60f)
    private fun setup(w: WorldMap, c: Context) {
        if (director != null) return; val l = JobPoints.points ?: return; world = w; ctx = c; pts = SceneGround.places(l)
        val d = SceneDirector(pts, ::spots, java.util.Random(System.nanoTime())); c.getSharedPreferences("venice", Context.MODE_PRIVATE).getString("police_stories", "")!!.split(' ').forEach { val q = it.split(':'); if (q.size == 2) d.told[q[0]] = q[1].toIntOrNull() ?: 0 }
        director = d; PatrolRadio.scenes = { x, y, night -> try { d.next(x, y, night, officers(), skill())?.also { add(it, Others.me) } } catch (e: Throwable) { android.util.Log.e("Venice", "scene", e); null } }
        if (!wired) { wired = true
            Others.on("ev") { from, b -> val p = String(b).split('\u001f'); if (p.size == 2) book[p[0]]?.let { q -> if (p[1].startsWith("take:")) q.on.add(from); did(q, p[1], false) } }
            Others.on("evs") { from, b -> heard(from, b) }
            Others.left { id -> val low = duty().minOrNull(); for (q in book.values) { q.on.remove(id); if (q.owner == id) q.owner = low ?: 0 } } }
    }
    /** the players on a police shift, by number, you too */
    private var dutyNs = 0L; private var dutyL: List<Int> = emptyList()
    private fun duty(): List<Int> { val now = System.nanoTime(); if (now < dutyNs) return dutyL; dutyNs = now + 400_000_000L; val l = Others.all("who").filter { Doing.of(it.value).what == Doing.What.POLICE }.keys.toMutableList(); if (PoliceRun.on && Others.me != 0) l.add(Others.me); dutyL = l; return l }
    fun officers() = max(1, duty().size)
    private fun owns(q: Entry) = q.owner == Others.me || q.owner !in Others.link.here
    private fun add(e: SceneEvent, owner: Int): Entry { val q = Entry(e, owner); book[e.id] = q; return q }
    private fun heard(from: Int, b: ByteArray) {
        if (world == null) return
        for (one in String(b).split('\u001e')) { if (one.isEmpty()) continue; val id = one.substringBefore('\u001f'); val q = book[id]
            if (q == null) { val e = SceneEvent.unpack(one.toByteArray(), pts, ::spots) ?: continue; if (!e.ended) { val n = add(e, from); for (a in e.log) if (a.startsWith("take:")) a.substring(5).toIntOrNull()?.let { n.on.add(it) } } }
            else { q.owner = from; for (a in one.substringAfterLast('\u001f').split(',')) if (a.isNotEmpty()) did(q, a, false) } }
    }
    /** something is done: here, and told to the others when it was here that it was done */
    private fun did(q: Entry, a: String, tell: Boolean = true): Boolean { if (a.startsWith("take:")) a.substring(5).toIntOrNull()?.let { q.on.add(it) }; if (!q.e.apply(a)) return false; if (tell) Others.send("ev", "${q.e.id}\u001f$a".toByteArray()); if (q.near) show(q, a); return true }

    /** what one sees and hears of it from the boat */
    private fun show(q: Entry, a: String) {
        val e = q.e; val n = a.substringAfter(':', "").toIntOrNull() ?: -1; val p = e.people.getOrNull(n); val at = floatArrayOf(e.at.x, e.at.y)
        when (a.substringBefore(':')) {
            "ill" -> if (p != null) { Events.post("QUALCUNO STA MALE", Events.WARN, "${p.looks.replaceFirstChar { it.uppercase() }} è crollat${if (p.woman) "a" else "o"} a terra: chiama i soccorsi", cooldownMs = 0); say("Aiuto! Un medico!", e.people.firstOrNull { it !== p && !e.gone(it) } ?: p) }
            "fled" -> if (p != null) { Events.post("SCAPPA!", Events.WARN, "${p.looks.replaceFirstChar { it.uppercase() }} si è mess${if (p.woman) "a" else "o"} a correre", cooldownMs = 0); if (q === mine && PoliceRun.run == null) PoliceRun.radio?.flee(e.at, p.looks.replaceFirstChar { it.uppercase() }) }
            "help" -> { Audio.event(Audio.EV_RADIO, 1f, at[0], at[1]); if (p != null) say(if (e.mood(p) == SceneEvent.Mood.DOWN) "Respira... Grazie." else "Grazie, mi serviva proprio un medico.", p) }
            "caught" -> if (q === mine || PoliceRun.on) Events.post("PRESO!", Events.GOOD, "Falco 1 l'ha trovato, una pattuglia l'ha fermato", cooldownMs = 0)
            "arrest" -> { Audio.event(Audio.EV_CUFFS, 1f, at[0], at[1]); if (p != null) say(if (p.guilty) CAUGHT[n % CAUGHT.size] else "State sbagliando persona! Non ho fatto niente!", p) }
            "fine" -> if (p != null) say(if (p.guilty) "Va bene, va bene. Pago." else "Una multa? E per cosa?!", p); "go" -> if (p != null) say(if (p.guilty) "Ah. Bene. Allora... buona serata." else "Grazie. Buon lavoro.", p)
        }
    }
    private val CAUGHT = listOf("E va bene. Avete vinto voi.", "Piano con quelle manette, vengo da solo.", "Lo sapevo che finiva così.", "Voglio un avvocato.")
    fun say(t: String, p: SceneEvent.Person) { line = Line(p.looks.replaceFirstChar { it.uppercase() }, t, System.currentTimeMillis() + 1800L + t.length * 62L, p.n); PoliceVoice.say(t, PoliceVoice.person(p.woman, p.seed, p.anziano), PoliceVoice.CALL) { floatArrayOf(p.x, p.y) } }
    private fun note(t: String) { line = Line("Tu", t, System.currentTimeMillis() + 1800L + t.length * 62L, -1) }

    /** a call is yours: from the radio, or because the control room sends you */
    fun take(q: Entry) { if (mine != null && mine !== q) leave(mine!!); mine = q; did(q, "take:${Others.me}"); q.incident?.state = PatrolRadio.State.YOURS; GameState.jobWaypoint(q.e.at.cx, q.e.at.cy, "${q.e.title} · ${q.e.place}") }
    private fun leave(q: Entry) { if (mine === q) { mine = null; open = false; offer = false; busy = null; pick = -1; if (GameState.wpJob && PoliceRun.run == null) GameState.clearWaypoint() } }
    /** something urgent: the others see to this one. false: there was none */ fun hand(): Boolean { val q = mine ?: return false; leave(q); q.on.remove(Others.me); q.incident?.let { if (!it.far && it.state == PatrolRadio.State.YOURS) { it.state = PatrolRadio.State.OPEN; it.t = 0f } }; return true }
    // ---- from the control room (jobs/Duty)
    /** you are sent to this one */ fun order(id: String) { val q = book[id] ?: return; Events.post("LA CENTRALE TI MANDA QUI", Events.INFO, "${q.e.title} · ${q.e.place}", cooldownMs = 0, life = 5000L); if (mine == null && PoliceRun.run == null && PoliceRun.on) take(q) }
    /** somebody who watches has seen it coming */ fun warned(id: String, who: String) { val q = book[id] ?: return; if (owns(q)) did(q, "warn"); if (mine === q) { val t = if (q.e.twist == Twist.RUNS) "Attento, sta per scappare!" else if (q.e.twist == Twist.COLLAPSE) "Attento, qualcuno sta per sentirsi male!" else "Occhi aperti."; line = Line(who, t, System.currentTimeMillis() + 4500L, -1); Events.post("AVVISO DALLA CENTRALE", Events.WARN, t, cooldownMs = 0) } }
    /** the archive has a name */ fun advise(id: String, a: String) { val q = book[id] ?: return; did(q, a) }
    /** found by the helicopter, taken by a patrol */ fun caught(id: String) { val q = book[id] ?: return; q.e.people.firstOrNull { q.e.fled(it) }?.let { did(q, "caught:${it.n}") } }
    fun hideout(x: Float, y: Float, seed: Long) = Hideout.of(pts, ::spots, x, y, seed)
    fun entry(i: PatrolRadio.Incident) = i.scene?.let { book[it.id] }

    /** once a frame, on the water and in a station. [free]: no chase, no stop, no big call; [afloat]: you are in your boat */
    fun tick(dt: Float, boat: Boat, w: WorldMap, c: Context, afloat: Boolean, free: Boolean) {
        val on = PoliceRun.on || Duty.on; if (director == null && (on || Others.all("evs").isNotEmpty())) setup(w, c); val rd = Duty.air()
        if (!PoliceRun.on && mine != null) leave(mine!!); if (book.isEmpty()) { if (all.isNotEmpty()) all = emptyList(); open = false; offer = false; share(dt); return }
        rd?.pace = 1f + 0.55f * (officers() - 1)
        val dead = ArrayList<String>()
        for (q in book.values) { val e = q.e; val i = q.incident; val d = hypot(e.at.cx - boat.x, e.at.cy - boat.y); q.near = d < SceneEvent.FAR
            // it stands on your radio's list, wherever it was made
            if (rd != null && !e.ended) { if (i == null || i !in rd.incidents) q.incident = rd.incidents.firstOrNull { it.scene === e } ?: rd.join(e) }
            q.incident?.let { x -> if (x.state == PatrolRadio.State.YOURS && mine !== q && !e.ended) take(q); if (x.state == PatrolRadio.State.TAKEN && !x.far && x.by != null && !e.did("npc:${x.by!!.n}")) did(q, "npc:${x.by!!.n}"); if (x.state == PatrolRadio.State.CLOSED && !e.ended && owns(q) && !x.far) did(q, "end:npc")
                if (x.far && x.state != PatrolRadio.State.YOURS) { val o = q.on.firstOrNull { it != Others.me }; x.who = o?.let { StationWatch.names[it] } ?: ""; x.state = if (e.arrived) PatrolRadio.State.THERE else if (o != null || e.log.any { it.startsWith("npc:") }) PatrolRadio.State.TAKEN else PatrolRadio.State.OPEN } }
            for (p in e.people) if (e.did("fled:${p.n}")) q.ran[p.n] = (q.ran[p.n] ?: 0f) + dt
            if (owns(q) && !e.ended) { val there = near(q, boat, afloat && PoliceRun.on); for (a in e.tick(dt, there > 0 || e.log.any { it.startsWith("npc:") }, max(0, there - 1))) did(q, a) }
            if (e.ended) { q.overT += dt; if (!q.paid) { q.paid = true; close(q, rd, boat) }; if (q.overT > (if (q.near) 14f else 4f)) dead.add(e.id) } }
        for (id in dead) { val q = book.remove(id) ?: continue; if (mine === q) leave(q) }
        all = book.values.toList(); play(dt, boat, afloat && PoliceRun.on && free); rd?.let { r -> if (r.caught != 0) { val k = r.caught; r.caught = 0; mine?.let { q -> q.e.people.firstOrNull { q.e.did("fled:${it.n}") }?.let { if (k > 0) did(q, "caught:${it.n}") } } } }
        share(dt)
    }
    /** how many of the police are there */
    private fun near(q: Entry, boat: Boat, me: Boolean): Int { val a = q.e.at; var n = if (me && hypot(a.cx - boat.x, a.cy - boat.y) < SceneEvent.NEAR * 1.6f) 1 else 0; val l = duty(); for (s in StationWatch.sailing) if (s[0].toRawBits() in l && hypot(s[1] - a.cx, s[2] - a.cy) < SceneEvent.NEAR * 1.6f) n++; return n }
    private fun share(dt: Float) { saidT -= dt; if (saidT > 0f) return; saidT = 0.8f; val t = book.values.filter { owns(it) && !it.e.ended }.map { String(it.e.pack()) }.let { l -> var k = 0; l.takeWhile { k += it.toByteArray().size + 1; k < 2800 } }.joinToString("\u001e"); if (t == sent) return; sent = t; Others.keep("evs", t.toByteArray()) }

    private fun play(dt: Float, boat: Boat, free: Boolean) {
        val q = mine; val now = System.currentTimeMillis(); line?.let { if (now > it.until) line = null }; if (q == null) { offer = false; open = false; return }
        val e = q.e; val d = hypot(e.at.cx - boat.x, e.at.cy - boat.y)
        if (PoliceRun.run == null && !e.ended) { if (!GameState.hasWaypoint()) GameState.jobWaypoint(e.at.cx, e.at.cy, "${e.title} · ${e.place}") }
        val there = d < SceneEvent.NEAR && free; if (there && !e.arrived && abs(boat.surge) < 5f) { did(q, "arrive"); PoliceRun.radio?.tell(PatrolRadio.YOU, "Centrale, siamo a ${e.place}.") }
        offer = there && !open && !e.ended && abs(boat.surge) < 2.2f; if (!there || e.ended) { open = false; busy = null }
        if (open && Controls.lever != 0f) { Controls.lever = 0f }
        busy?.let { b -> if (now >= b.until) { busy = null; finish(q, b.then) } }
        val a = tap ?: return; tap = null
        if (a == "open") { if (offer) { open = true; offer = false; Controls.lever = 0f; pick = e.people.firstOrNull { it.role == SceneEvent.Role.VICTIM }?.n ?: 0; if (!e.did("hello")) { did(q, "hello"); note(if (e.kind.armed) "Polizia! Mettiamoci calmi e parliamo." else "Buongiorno, Polizia locale. Cosa è successo?") } }; return }
        if (a == "shut") { open = false; busy = null; return }; if (a == "drop") { if (Others.together && q.on.size > 1 || !e.arrived) { leave(q); q.incident?.let { if (!it.far && it.state == PatrolRadio.State.YOURS) { it.state = PatrolRadio.State.OPEN; it.t = 0f } } } else did(q, "end:left"); return }
        if (!open || busy != null) return; val v = a.substringBefore(':'); val p = e.people.getOrNull(a.substringAfter(':', "-1").toIntOrNull() ?: -1)
        fun work(what: String, s: Float) { busy = Busy(what, now, now + (s * 1000f * deskHelp(v)).toLong(), a) }
        when (v) { "search" -> work("Perquisizione", 2.6f); "scan" -> { work("Controllo dei documenti", 2.0f); Audio.event(Audio.EV_BEEP, 0.7f, e.at.x, e.at.y) }; "look" -> work("Ti guardi intorno", 3.4f); "help" -> work("Chiami i soccorsi", 1.4f)
            "end" -> did(q, "end:done"); "backup" -> { did(q, "backup"); PoliceRun.radio?.tell(PatrolRadio.YOU, "Centrale, ci serve una pattuglia a ${e.place}."); PoliceRun.radio?.tell(PatrolRadio.ROOM, "Ricevuto, una pattuglia a terra vi raggiunge."); note("Centrale, mandate rinforzi.") }
            else -> if (p != null) finish(q, a) }
    }
    /** a colleague at the desk who has already looked them up makes it quicker */
    private fun deskHelp(v: String) = if (v == "scan" && Others.all("who").any { Doing.of(it.value).role == "indagini" }) 0.4f else 1f
    private fun finish(q: Entry, a: String) {
        val e = q.e; val v = a.substringBefore(':'); val p = e.people.getOrNull(a.substringAfter(':', "-1").toIntOrNull() ?: -1); if (p != null && v != "help" && v !in e.may(p)) return; did(q, a)
        when (v) {
            "talk" -> p?.let { say(it.says[0], it) }; "ask" -> p?.let { say(if (e.owns(it)) CONFESS[it.n % CONFESS.size] else it.asked, it) }
            "scan" -> p?.let { note("${it.name}, ${it.age} anni. " + if (it.record.isEmpty()) "Nessun precedente." else "Risulta: ${it.record}.") }
            "search" -> p?.let { note(if (it.has.isEmpty()) "Niente di strano addosso." else "Trovato: ${it.has}.") }
            "look" -> note("Trovato: ${e.trace}.")
        }
    }
    private val CONFESS = listOf("...Va bene. Tanto lo avete trovato. È stata un'idea mia.", "Basta, non ce la faccio più a mentire. L'ho fatto io.", "Avevo bisogno di soldi. Mi dispiace.")

    private fun close(q: Entry, rd: PatrolRadio?, boat: Boat) {
        val e = q.e; q.incident?.let { rd?.shut(it) }; if (e.how == "npc") return; val in_ = mine === q || Others.me != 0 && Others.me in q.on; if (!in_ || !PoliceRun.on) return
        val r = e.result(); val far = hypot(e.at.cx - Station.nearest(e.at.cx, e.at.cy).x, e.at.cy - Station.nearest(e.at.cx, e.at.cy).y); val eur = if (e.how == "late") 0f else JobRules.pay("polizia", far * 0.6f, 70f + 30f * e.kind.urgency, 0.25f + 0.2f * r.stars)
        if (eur > 0f) { Jobs.credit(eur); JobStats.task("polizia", eur, r.stars.toFloat()) }; done = Done(e, r, eur, System.currentTimeMillis()); synchronized(logs) { logs.add(Log(e.title, e.place, r.stars, eur, r.truth, q.on.toList())) }
        val s = when (r.stars) { 5 -> 0.18f; 4 -> 0.1f; 3 -> 0.02f; 2 -> -0.15f; else -> -0.35f }; rd?.rate(s, if (s < 0f) r.bad.firstOrNull() ?: "Intervento lasciato a metà" else "")
        rd?.tell(PatrolRadio.YOU, "Centrale, ${e.place}: ${if (r.stars >= 3) "intervento concluso" else "abbiamo finito, ma non è andata bene"}.")
        if (director?.close(e, r.stars) == true) { ctx?.getSharedPreferences("venice", Context.MODE_PRIVATE)?.edit()?.putString("police_stories", director!!.told.entries.joinToString(" ") { "${it.key}:${it.value}" })?.apply(); val g = e.saga!!; if (e.chapter == g.chapters.size - 1) Events.post("CASO CHIUSO: ${g.title.uppercase()}", Events.GOOD, g.chapters.last().after, cooldownMs = 0, life = 6000L) }
        open = false; busy = null; offer = false
    }
    /** the picture while you talk: from over the water by your bow, on whoever you talk to; null: your own */
    private val cam = FloatArray(6); private var had = false
    fun camera(dt: Float = 0.016f): FloatArray? {
        val q = mine; if (q == null || !open) { had = false; return null }; val e = q.e; val p = e.people.getOrNull(pick)?.takeIf { !e.gone(it) }; val tx = -e.at.ny; val ty = e.at.nx
        val mx = e.people.map { it.x }.average().toFloat(); val my = e.people.map { it.y }.average().toFloat(); val fx = p?.x ?: mx; val fy = p?.y ?: my; val s = if (p == null) 0f else ((p.x - mx) * tx + (p.y - my) * ty).coerceIn(-1.5f, 1.5f); val down = p != null && e.mood(p) == SceneEvent.Mood.DOWN
        val w = floatArrayOf(e.at.x + e.at.nx * 3.6f + tx * (s * 0.5f + 1.2f), e.at.y + e.at.ny * 3.6f + ty * (s * 0.5f + 1.2f), 3.05f, mx + (fx - mx) * 0.72f, my + (fy - my) * 0.72f, if (down) 1.5f else 2.15f); val k = if (had) 1f - exp(-dt * 4f) else 1f; for (i in 0..5) cam[i] += (w[i] - cam[i]) * k; had = true; return cam
    }
    /** the shift ends: what you had goes back to the others */ fun stop() { mine?.let { leave(it) }; line = null; done = null }
    /** the self-test: an event nobody has yet */ fun make(boat: Boat) = director?.next(boat.x, boat.y, false, 1, 0f)
    /** the self-test: this kind, at the nearest place, taken */
    fun test(k: SceneKind, boat: Boat): Entry? { val e = director?.next(boat.x, boat.y, false, 1, 1f, k) ?: return null; val q = add(e, Others.me); take(q); return q }
}
