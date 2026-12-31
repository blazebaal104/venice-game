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
    class Entry(val e: SceneEvent, @Volatile var owner: Int) { var incident: PatrolRadio.Incident? = null; /** players on it, by number */ val on = LinkedHashSet<Int>(); var overT = 0f; var paid = false; /** nobody of it is left on the quay, as this phone sees it (render/SceneArt) */ @Volatile var clear = true; /** seconds since each fled */ val ran = HashMap<Int, Float>(); var near = false }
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
        if (director != null) return; val l = JobPoints.points ?: return; world = w; ctx = c.applicationContext; pts = SceneGround.places(l)
        val d = SceneDirector(pts, ::spots, java.util.Random(System.nanoTime())); c.getSharedPreferences("venice", Context.MODE_PRIVATE).getString("police_stories", "")!!.split(' ').forEach { val q = it.split(':'); if (q.size >= 2) { d.told[q[0]] = q[1].toIntOrNull() ?: 0; q.getOrNull(2)?.toIntOrNull()?.let { n -> d.last[q[0]] = n } } }
        director = d; PatrolRadio.scenes = { x, y, night -> try { d.next(x, y, night, officers(), skill())?.also { add(it, Others.me) } } catch (e: Throwable) { android.util.Log.e("Venice", "scene", e); null } }
        if (!wired) { wired = true
            Others.on("ev") { from, b -> val p = String(b).split('\u001f'); if (p.size == 2) book[p[0]]?.let { q -> if (p[1].startsWith("take:")) q.on.add(from); did(q, p[1], false) } }
            Others.on("foot") { from, b -> Foot.read(b)?.let { feet[from] = it } }
            Others.on("took") { from, b -> if (!CrewRun.riding && CrewRun.aboard.any { it.first == from }) { val p = String(b).split('\u001f'); if (p.size == 2) StationRun.take(p[0], true, -1, GameState.x, GameState.y, p[1]) } }
            Others.on("evs") { from, b -> heard(from, b) }
            Others.left { id -> feet.remove(id); val low = duty().minOrNull(); for (q in book.values) { q.on.remove(id); if (q.owner == id) q.owner = low ?: 0 } } }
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
    private fun did(q: Entry, a: String, tell: Boolean = true): Boolean { if (a.startsWith("take:")) a.substring(5).toIntOrNull()?.let { q.on.add(it) }; if (!q.e.apply(a)) return false; if (tell && a.startsWith("pickup:")) q.e.people.getOrNull(a.substring(7).toIntOrNull() ?: -1)?.let { call(q, it) }; if (tell) Others.send("ev", "${q.e.id}\u001f$a".toByteArray()); if (q.near) show(q, a); return true }

    /** what one sees and hears of it from the boat */
    private fun show(q: Entry, a: String) {
        val e = q.e; val n = a.substringAfter(':', "").toIntOrNull() ?: -1; val p = e.people.getOrNull(n); val at = floatArrayOf(e.at.x, e.at.y)
        when (a.substringBefore(':')) {
            "ill" -> if (p != null) { Events.post("QUALCUNO STA MALE", Events.WARN, "${p.looks.replaceFirstChar { it.uppercase() }} è crollat${if (p.woman) "a" else "o"} a terra: chiama i soccorsi", cooldownMs = 0); say("Aiuto! Un medico!", e.people.firstOrNull { it !== p && !e.gone(it) } ?: p) }
            "fled" -> if (p != null) { Events.post("SCAPPA!", Events.WARN, "${p.looks.replaceFirstChar { it.uppercase() }} si è mess${if (p.woman) "a" else "o"} a correre", cooldownMs = 0); if (q === mine && PoliceRun.run == null) PoliceRun.radio?.flee(e.at, p.looks.replaceFirstChar { it.uppercase() }) }
            "help" -> { Audio.event(Audio.EV_RADIO, 1f, at[0], at[1]); if (p != null && mine === q && pick == p.n) go(q, p); if (p != null) say(if (e.kind == SceneKind.ILL) "Va meglio... adesso mi alzo. Grazie." else "Grazie, mi serviva proprio un medico.", p) }
            "caught" -> if (q === mine || PoliceRun.on) Events.post("PRESO!", Events.GOOD, "Falco 1 l'ha trovato, una pattuglia l'ha fermato", cooldownMs = 0)
            "arrest" -> { Audio.event(Audio.EV_CUFFS, 1f, at[0], at[1]); if (p != null) say(if (p.guilty) CAUGHT[n % CAUGHT.size] else "State sbagliando persona! Non ho fatto niente!", p) }
            "go" -> if (p != null) say(if (p.guilty) "Ah. Bene. Allora... buona serata." else "Grazie. Buon lavoro.", p)
        }
    }
    private val CAUGHT = listOf("E va bene. Avete vinto voi.", "Piano con quelle manette, vengo da solo.", "Lo sapevo che finiva così.", "Voglio un avvocato.")
    fun say(t: String, p: SceneEvent.Person) { line = Line(p.looks.replaceFirstChar { it.uppercase() }, t, System.currentTimeMillis() + 1800L + t.length * 62L, p.n); PoliceVoice.say(t, PoliceVoice.person(p.woman, p.seed, p.anziano), PoliceVoice.CALL) { floatArrayOf(p.x, p.y) } }
    private fun note(t: String) { line = Line("Tu", t, System.currentTimeMillis() + 1800L + t.length * 62L, -1) }

    /** a call is yours: from the radio, or because the control room sends you */
    fun take(q: Entry) { if (mine != null && mine !== q) leave(mine!!); mine = q; did(q, "take:${Others.me}"); q.incident?.state = PatrolRadio.State.YOURS; GameState.jobWaypoint(q.e.at.cx, q.e.at.cy, "${q.e.title} · ${q.e.place}") }
    private fun leave(q: Entry) { if (mine === q) { mine = null; open = false; offer = false; busy = null; pick = -1; pend = null; writing = -1; if (GameState.wpJob && PoliceRun.run == null) GameState.clearWaypoint() } }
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
        if (!PoliceRun.on && mine != null) leave(mine!!); calls(dt, boat, w) /* also when the event is closed and forgotten: whoever waits in handcuffs is still fetched */
        if (book.isEmpty()) { if (all.isNotEmpty()) all = emptyList(); open = false; offer = false; ashore(dt, boat, w); share(dt); return }
        rd?.pace = 1f + 0.55f * (officers() - 1)
        val dead = ArrayList<String>()
        for (q in book.values) { val e = q.e; val i = q.incident; val d = hypot(e.at.cx - boat.x, e.at.cy - boat.y); q.near = d < SceneEvent.FAR
            // it stands on your radio's list, wherever it was made
            if (rd != null && !e.ended) { if (i == null || i !in rd.incidents) q.incident = rd.incidents.firstOrNull { it.scene === e } ?: rd.join(e) }
            q.incident?.let { x -> if (x.state == PatrolRadio.State.YOURS && mine !== q && !e.ended && !CrewRun.riding) take(q); if (x.state == PatrolRadio.State.TAKEN && !x.far && x.by != null && !e.did("npc:${x.by!!.n}")) did(q, "npc:${x.by!!.n}"); if (x.state == PatrolRadio.State.CLOSED && !e.ended && owns(q) && !x.far) did(q, "end:npc")
                if (x.far && x.state != PatrolRadio.State.YOURS) { val o = q.on.firstOrNull { it != Others.me }; x.who = o?.let { StationWatch.names[it] } ?: ""; x.state = if (e.arrived) PatrolRadio.State.THERE else if (o != null || e.log.any { it.startsWith("npc:") }) PatrolRadio.State.TAKEN else PatrolRadio.State.OPEN } }
            for (p in e.people) if (e.did("fled:${p.n}")) q.ran[p.n] = (q.ran[p.n] ?: 0f) + dt
            if (owns(q) && !e.ended) { val there = near(q, boat, afloat && PoliceRun.on); for (a in e.tick(dt, there > 0 || e.log.any { it.startsWith("npc:") }, max(0, there - 1))) did(q, a) }
            if (e.ended) { q.overT += dt; if (!q.paid) { q.paid = true; close(q, rd, boat) }; if (q.overT > (if (q.near) (if (q.clear) 14f else 150f) else 4f)) dead.add(e.id) } }
        for (id in dead) { val q = book.remove(id) ?: continue; if (mine === q) leave(q) }
        crew(boat); all = book.values.toList(); ashore(dt, boat, w); play(dt, boat, afloat && PoliceRun.on && (free || land != null || CrewRun.riding && PoliceRun.run == null && !RaidRun.busy)); rd?.let { r -> if (r.caught != 0) { val k = r.caught; r.caught = 0; mine?.let { q -> q.e.people.firstOrNull { q.e.did("fled:${it.n}") }?.let { if (k > 0) did(q, "caught:${it.n}") } } } }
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
        hint = ""; if (CrewRun.riding) { riding(q, e, there, boat, now); return }
        val miss = if (there && !e.ended && land == null) Mooring.missing(e.at.x, e.at.y, e.at.nx, e.at.ny, boat.x, boat.y, boat.heading, boat.surge, "Accosta alla riva, davanti a loro") else "-"
        val w0 = land?.step == GoAshore.Step.WAIT; offer = miss.isEmpty() || w0; if (miss.length > 1) hint = miss; val g = land; open = g != null && landOf === q && g.ashore && !e.ended && lead == null; if (!open) busy = null
        if (g != null && landOf === q && e.ended && q.overT > 2.5f && g.ashore && lead == null) g.leave(bodies(q))
        busy?.let { b -> if (now >= b.until) { busy = null; writing = -1; finish(q, b.then) } }
        if (open && !e.did("hello")) { did(q, "hello"); note(if (e.kind.armed) "Polizia! Mettiamoci calmi e parliamo." else "Buongiorno, Polizia locale. Cosa è successo?"); go(q, e.people.firstOrNull { it.role == SceneEvent.Role.VICTIM } ?: e.people.first()) }
        // what was asked for as you walked up to them
        pend?.let { (what, n) -> val p = e.people.getOrNull(n); if (!open || p == null || e.gone(p)) pend = null else if (g!!.still && busy == null) { pend = null; act(q, what, p, now) } }
        val a = tap ?: return; tap = null
        if (a == "open") { if (land?.step == GoAshore.Step.WAIT) land?.get() else if (offer) moor(q, boat); return }
        used(q, a, e, now)
    }
    /** what you asked for, on the quay */
    private fun used(q: Entry, a: String, e: SceneEvent, now: Long) {
        val g = land
        if (a == "shut") { busy = null; pend = null; g?.leave(bodies(q)); return }
        if (a.startsWith("pick:")) { val p = e.people.getOrNull(a.substringAfter(':').toIntOrNull() ?: -1) ?: return; if (open && busy == null) { val o = with(q, p.n); if (o != 0) { theirs(o, p); return }; go(q, p) }; return }; if (a == "drop") { if (Others.together && q.on.size > 1 || !e.arrived) { leave(q); q.incident?.let { if (!it.far && it.state == PatrolRadio.State.YOURS) { it.state = PatrolRadio.State.OPEN; it.t = 0f } } } else did(q, "end:left"); return }
        if (!open || busy != null) return; val v = a.substringBefore(':'); val p = e.people.getOrNull(a.substringAfter(':', "-1").substringBefore('.').toIntOrNull() ?: -1); if (p != null) { val o = with(q, p.n); if (o != 0) { theirs(o, p); return } }
        when (v) { "look" -> work("Ti guardi intorno", 3.4f, a, now); "help" -> work("Chiami i soccorsi", 1.4f, a, now)
            "end" -> did(q, "end:done"); "backup" -> { did(q, "backup"); PoliceRun.radio?.tell(PatrolRadio.YOU, "Centrale, ci serve una pattuglia a ${e.place}."); PoliceRun.radio?.tell(PatrolRadio.ROOM, "Ricevuto, una pattuglia a terra vi raggiunge."); note("Centrale, mandate rinforzi.") }
            // near enough for it, or first up to them
            else -> if (p != null && g != null) { val y = g.you(); if (hypot(y[0] - p.x, y[1] - p.y) > 2.1f && g.to(p.x, p.y, p.z + (if (e.mood(p) == SceneEvent.Mood.DOWN) 0.35f else 1.55f), p.yaw, bodies(q))) { pick = p.n; pend = a to p.n } else { go(q, p); act(q, a, p, now) } } }
    }
    private fun work(what: String, s: Float, then: String, now: Long) { busy = Busy(what, now, now + (s * 1000f * deskHelp(then.substringBefore(':'))).toLong(), then) }
    /** with somebody you stand in front of */
    private fun act(q: Entry, a: String, p: SceneEvent.Person, now: Long) {
        val e = q.e; when (val v = a.substringBefore(':')) {
            "search" -> work("Perquisizione", 2.6f, a, now)
            "scan" -> if (p.balks && !e.did("press:${p.n}")) { did(q, "press:${p.n}"); say(BALK[p.n % BALK.size], p) } else { work("Controllo dei documenti", 2.0f, a, now); Audio.event(Audio.EV_BEEP, 0.7f, e.at.x, e.at.y) }
            "ticket" -> { writing = p.n; work("Scrivi il verbale", 4.2f, a, now) }
            "aboard", "pickup" -> if (v in e.may(p)) { if (v == "aboard") { if (cuffs[p.n] == null && held.any { it.value.first == q.e.id && it.value.second == p.n }) note("Lo accompagna il collega.") else bring(q, p) } else { did(q, a); PoliceRun.radio?.tell(PatrolRadio.YOU, "Centrale, un fermato da prendere a ${e.place}."); PoliceRun.radio?.tell(PatrolRadio.ROOM, "Ricevuto, vi mando una pattuglia.") } }
            else -> finish(q, a) }
    }
    private val BALK = listOf("I documenti? E perché dovrei darveli?", "Non ho niente da farvi vedere.", "Prima mi dite di cosa mi accusate.")
    /** a colleague at the desk who has already looked them up makes it quicker */
    private fun deskHelp(v: String) = if (v == "scan" && Others.all("who").any { Doing.of(it.value).role == "indagini" }) 0.4f else 1f
    private fun finish(q: Entry, a: String) {
        val e = q.e; val v = a.substringBefore(':'); val p = e.people.getOrNull(a.substringAfter(':', "-1").toIntOrNull() ?: -1); if (v == "ticket") { val k = a.substringAfter('.').toIntOrNull() ?: 0; val who = e.people.getOrNull(a.substringAfter(':').substringBefore('.').toIntOrNull() ?: -1) ?: return; if ("fine" in e.may(who)) { did(q, a); did(q, "fine:${who.n}"); say(Ticket.says(e, who, k), who); Ticket.reasons(e, who).getOrNull(k)?.let { r -> file(who, Ticket.line(r, e.place)) } }; return }
        if (p != null && v != "help" && v !in e.may(p)) return; did(q, a)
        when (v) {
            "talk" -> p?.let { say(it.says[0], it) }; "ask" -> p?.let { say(if (e.owns(it)) CONFESS[it.n % CONFESS.size] else it.asked, it) }
            "scan" -> p?.let { val r = record(it); note("${it.name}, ${it.age} anni. " + if (r.isEmpty()) "Nessun precedente." else "Risulta: $r.") }
            "arrest" -> p?.let { cuff(q, it); file(it, "arresto: ${e.wrong.label.lowercase()}, ${e.place}") }
            "search" -> p?.let { note(if (it.has.isEmpty()) "Niente di strano addosso." else "Trovato: ${it.has}.") }
            "look" -> note("Trovato: ${e.trace}.")
        }
    }
    private val CONFESS = listOf("...Va bene. Tanto lo avete trovato. È stata un'idea mia.", "Basta, non ce la faccio più a mentire. L'ho fatto io.", "Avevo bisogno di soldi. Mi dispiace.")

    private fun close(q: Entry, rd: PatrolRadio?, boat: Boat) {
        val e = q.e; q.incident?.let { rd?.shut(it) }; if (e.how == "npc") return; val in_ = mine === q || Others.me != 0 && Others.me in q.on; if (!in_ || !PoliceRun.on) return
        val r = e.result(); val far = hypot(e.at.cx - Station.nearest(e.at.cx, e.at.cy).x, e.at.cy - Station.nearest(e.at.cx, e.at.cy).y); val eur = if (e.how == "late") 0f else JobRules.pay("polizia", far * 0.6f, 70f + 30f * e.kind.urgency, 0.25f + 0.2f * r.stars) * Briefing.worth(e.at.cx, e.at.cy)
        if (eur > 0f) { Jobs.credit(eur); JobStats.task("polizia", eur, r.stars.toFloat()) }; done = Done(e, r, eur, System.currentTimeMillis()); synchronized(logs) { logs.add(Log(e.title, e.place, r.stars, eur, r.truth, q.on.toList())) }
        val s = when (r.stars) { 5 -> 0.18f; 4 -> 0.1f; 3 -> 0.02f; 2 -> -0.15f; else -> -0.35f }; rd?.rate(s, if (s < 0f) r.bad.firstOrNull() ?: "Intervento lasciato a metà" else "")
        rd?.tell(PatrolRadio.YOU, "Centrale, ${e.place}: ${if (r.stars >= 3) "intervento concluso" else "abbiamo finito, ma non è andata bene"}.")
        val on = director?.close(e, r.stars) == true; if (e.saga != null) director?.let { d -> ctx?.getSharedPreferences("venice", Context.MODE_PRIVATE)?.edit()?.putString("police_stories", (d.told.keys + d.last.keys).joinToString(" ") { "$it:${d.told[it] ?: 0}:${d.last[it] ?: 0}" })?.apply() }
        if (on) { val g = e.saga!!; if (e.chapter == g.chapters.size - 1) Events.post("CASO CHIUSO: ${g.title.uppercase()}", Events.GOOD, g.chapters.last().after, cooldownMs = 0, life = 6000L) }
        open = false; busy = null; offer = false
    }
    // ---- off the launch and among them (core/GoAshore; the body and the eyes: render/PoliceScene, render/SceneArt)
    /** the way there, on foot among them, the way back; null: at the wheel */ @Volatile var land: GoAshore? = null; private set; private var landOf: Entry? = null; /** what is missing to moor, "" nothing */ @Volatile var hint = ""; private set
    val auto get() = land?.takeIf { it.held }?.let { hold.x = it.bx; hold.y = it.by; hold.h = it.bh; hold }; private val hold = Pursuit.Auto(0f, 0f, 0f)
    /** something asked for that wants you there first */ private var pend: Pair<String, Int>? = null; /** whose ticket you are writing, -1 nobody's */ @Volatile var writing = -1; private set
    private val paves = HashMap<CallPoint, java.util.concurrent.Future<Paving>>(); private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "paving").apply { priority = 3 } }
    fun <T> later(f: () -> T): java.util.concurrent.Future<T> = worker.submit(java.util.concurrent.Callable { f() })
    /** you stand still before the one you look at, or among them */ val close get() = land?.still == true && pend == null
    /** the ground round an event, read once; null: not yet */ fun paving(p: CallPoint): Paving? { val w = world ?: return null; val f = paves.getOrPut(p) { if (paves.size > 6) paves.clear(); worker.submit<Paving> { Paving(w, p.x, p.y) } }; return if (f.isDone) try { f.get() } catch (e: Exception) { null } else null }
    /** where everybody stands, but those who went: x y */ fun bodies(q: Entry): List<FloatArray> = q.e.people.filter { !q.e.gone(it) && cuffs[it.n]?.let { c -> c.c.step > Custody.Step.HELD } != true }.map { floatArrayOf(it.x, it.y) }
    // ---- two of one launch at the same event: each deals with whoever he is with, nobody is asked, fined or arrested twice
    /** by officer: which event, whom he is with, since when */ private val held = java.util.concurrent.ConcurrentHashMap<Int, Triple<String, Int, Long>>(); private var sinceT = 0L; private var heldSaid = ""
    /** the colleague who is with that person already, 0 nobody */ fun with(q: Entry, n: Int): Int = held.entries.firstOrNull { it.value.first == q.e.id && it.value.second == n && it.key in Others.link.here && (pick != n || !open || first(it.key, it.value.third)) }?.key ?: 0
    /** he was there before you (the one with the lower number when it was at the same moment) */ private fun first(who: Int, age: Long): Boolean { val mine = (System.nanoTime() - sinceT) / 1_000_000L; val his = System.currentTimeMillis() - age; return if (kotlin.math.abs(his - mine) < 700) who < Others.me else his > mine }
    fun nameOf(who: Int) = com.blazebaal.venice.core.net.Wire.of(who)?.name ?: StationWatch.names[who] ?: "un collega"
    private fun theirs(o: Int, p: SceneEvent.Person) { Events.post("CI PENSA ${nameOf(o).uppercase()}", Events.INFO, "tu occupati di un'altra persona", cooldownMs = 1200) }
    /** once a frame: whom I am with, told to the others; whose launch lies where, for whoever rides in it */
    private fun crew(boat: Boat) {
        val q = mine; val t = if (q != null && open && pick >= 0) "${q.e.id}\u001f$pick" else ""; if (t != heldSaid) { heldSaid = t; Others.keep("with", if (t.isEmpty()) null else t.toByteArray()) }
        val l = Others.all("with"); held.keys.retainAll(l.keys); for ((w, b) in l) { val p = String(b).split('\u001f'); val n = p.getOrNull(1)?.toIntOrNull() ?: continue; val h = held[w]; if (h == null || h.first != p[0] || h.second != n) held[w] = Triple(p[0], n, System.currentTimeMillis()) }
        // the launch lies alongside: where, and where one steps off
        val g = land; if (!CrewRun.riding) { val b = if (g != null && g.held && g.step != GoAshore.Step.GLIDE && g.step != GoAshore.Step.CAST) lies else null; val e = landOf?.e?.id; Others.keep("moor", if (b == null || e == null || CrewRun.aboard.isEmpty()) null else java.nio.ByteBuffer.allocate(40 + e.length).also { o -> for (v in floatArrayOf(b.x, b.y, b.h, b.side, b.footX, b.footY, b.z, b.edge, b.nx, b.ny)) o.putFloat(v); o.put(e.toByteArray()) }.array())
            g?.mate = CrewRun.aboard.any { afoot(it.first) }; if (tapMate) { tapMate = false; val m = mine; if (m != null && land == null && offer) moor(m, boat, true) } }
        else { if (wants <= 0f && land == null) CrewRun.rail = 0f; val w = CrewRun.driverWho; val m = mine; if (m == null || w !in m.on || m.e.ended) { val n = book.values.firstOrNull { w in it.on && !it.e.ended }; if (n !== m && (m == null || !m.e.ended && land == null || m.overT > 3f)) { if (m != null) leave(m); if (n != null) { mine = n; did(n, "take:${Others.me}") } } } }
    }
    /** somebody aboard wants to get off: the driver lays her alongside (jobs/CrewLink) */ @Volatile var tapMate = false; private var wants = 0f; private var lies: GoAshore.Berth? = null
    /** where the launch you ride in is tied, null: she isn't */
    private fun moored(id: String): GoAshore.Berth? { val b = Others.all("moor")[CrewRun.driverWho] ?: return null; if (b.size <= 40 || String(b, 40, b.size - 40) != id) return null; val q = java.nio.ByteBuffer.wrap(b); val v = FloatArray(10) { q.getFloat() }; return if (v.all { it.isFinite() }) GoAshore.Berth(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9]) else null }
    /** you ride: off the launch and among them as soon as she lies there; if the driver hasn't laid her alongside yet, he does when you ask */
    private fun riding(q: Entry, e: SceneEvent, there: Boolean, boat: Boat, now: Long) {
        val g = land; val b = if (there && !e.ended) moored(e.id) else null; val miss = if (b == null && there && !e.ended && g == null) Mooring.missing(e.at.x, e.at.y, e.at.nx, e.at.ny, boat.x, boat.y, boat.heading, boat.surge, "Aspetta che chi guida accosti") else "-"
        offer = g == null && (b != null || miss.isEmpty()) && wants <= 0f; if (g == null && miss.length > 1) hint = miss
        val o = g != null && landOf === q && g.ashore && !e.ended && lead == null; if (o && !open) { open = true; sinceT = System.nanoTime(); e.people.filter { !e.gone(it) && with(q, it.n) == 0 }.let { l -> l.firstOrNull { e.did("arrest:${it.n}").not() && it.role != SceneEvent.Role.VICTIM } ?: l.firstOrNull() }?.let { go(q, it) } }; open = o; if (!o) busy = null
        if (g != null && landOf === q && e.ended && q.overT > 2.5f && g.ashore && lead == null) g.leave(bodies(q))
        busy?.let { k -> if (now >= k.until) { busy = null; writing = -1; finish(q, k.then) } }
        pend?.let { (what, n) -> val p = e.people.getOrNull(n); if (!open || p == null || e.gone(p)) pend = null else if (g!!.still && busy == null) { pend = null; act(q, what, p, now) } }
        val a = tap; tap = null; if (a == "open" && offer) { wants = 20f; if (b == null) { CrewLink.send(com.blazebaal.venice.core.net.CrewDo.SHORE); note("Accosta, scendo io.") } }
        else if (a != null && a != "drop") used(q, a, e, now)
        if (wants > 0f) { wants -= 0.033f; if (!there || e.ended || g != null) wants = 0f else if (b != null && CrewRun.deck == null) { val pv = paving(e.at) ?: return; wants = 0f; cuffs.clear(); lead = null; val s = GoAshore.beside(b, pv, 0.95f); land = GoAshore(e.at, pv, s, b.x, b.y, b.h, 0f, emptyList(), rider = true); lies = s; landOf = q; offer = false; pick = -1 } else if (b != null) CrewRun.rail = b.side } else if (land == null) CrewRun.rail = 0f
    }
    private fun moor(q: Entry, boat: Boat, stay: Boolean = false) {
        val w = world ?: return; val e = q.e; val pv = try { paving(e.at) ?: paves[e.at]?.get() } catch (x: Exception) { null } ?: return; val boats = ArrayList<FloatArray>(); e.boat?.let { boats.add(floatArrayOf(it[0], it[1], it[2], 3.6f)) }; for (s in StationWatch.sailing) if (hypot(s[1] - e.at.x, s[2] - e.at.y) < 25f) boats.add(floatArrayOf(s[1], s[2], s[3], 4.8f))
        val b = GoAshore.berth(w, pv, e.at, boat.heading, bodies(q), boats) ?: GoAshore.berth(w, pv, e.at, boat.heading + PI.toFloat(), bodies(q), boats); if (b == null) { Events.post("NON C'È POSTO", Events.WARN, "Un'altra barca occupa la riva: aspetta che si sposti", cooldownMs = 0); return }
        val posts = ArrayList<FloatArray>(); w.posts(b.x, b.y, 9f, posts); cuffs.clear(); lead = null; land = GoAshore(e.at, pv, b, boat.x, boat.y, boat.heading, boat.surge, posts, stay = stay); lies = b; landOf = q; offer = false; Controls.lever = 0f; pick = -1; Audio.event(Audio.EV_DOCK, 0.6f, boat.x, boat.y); if (GameState.wpJob) GameState.clearWaypoint()
    }
    private fun go(q: Entry, p: SceneEvent.Person) { if (pick != p.n) sinceT = System.nanoTime(); pick = p.n; land?.to(p.x, p.y, p.z + (if (q.e.mood(p) == SceneEvent.Mood.DOWN) 0.35f else 1.55f), p.yaw, bodies(q)) }
    private var tiedWas = false; private var blackT = -1f; @Volatile var tapSkip = false; /** the way there or back can be skipped */ val moving get() = land?.let { it.held && (!it.ashore || lead != null) } == true
    private fun ashore(dt: Float, boat: Boat, w: WorldMap) {
        val g = land ?: run { tapSkip = false; blackT = -1f; return }; Controls.lever = 0f
        if (g.tied != tiedWas) { tiedWas = g.tied; Audio.event(Audio.EV_ROPE, 1f, boat.x, boat.y) }
        if (!g.held) { land = null; landOf = null; open = false; cuffs.clear(); lead = null; return }
        // something else needs you, or it is over: back aboard
        if (CrewRun.riding && (hypot(g.bx - boat.x, g.by - boat.y) > 5f || !CrewRun.riding)) { lead = null; land = null; landOf = null; open = false; cuffs.clear(); CrewRun.jump = true; Events.post("DI NUOVO A BORDO", Events.INFO, "la pilotina è ripartita", cooldownMs = 0); return }
        if (g.rider && !CrewRun.riding) { land = null; landOf = null; open = false; cuffs.clear(); lead = null; return }
        if (g.ashore && lead == null && (landOf !== mine || !PoliceRun.on)) g.leave(landOf?.let { bodies(it) } ?: emptyList())
        if (g.step == GoAshore.Step.WAIT && (landOf !== mine || !PoliceRun.on)) g.off()
        if (tapSkip) { tapSkip = false; if (moving && blackT < 0f) blackT = 0f }
        if (blackT >= 0f) { val was = blackT; blackT += dt; GameState.black = if (blackT < 0.3f) blackT / 0.3f else 1f; if (was < 0.3f && blackT >= 0.3f) { val l = lead; if (l != null) { l.c.skip() } else g.skip() }; if (blackT > 0.55f) blackT = -1f }
        for (c in cuffs.values) { if (c.c.step == Custody.Step.HELD) cuffYaw[c.p.seed] = c.c.him.yaw + g.heading; for (v in c.c.events) if (v == Custody.Ev.CLICK) Audio.event(Audio.EV_CUFFS, 0.8f, boat.x, boat.y); c.c.events.clear() }
        tellFoot(dt, g, landOf); val l = lead ?: return; val q = landOf ?: return
        if (l.c.step == Custody.Step.HELD) { if (!l.come) { lead = null } else if (g.still && hypot(g.walk.x - l.c.behind()[0], g.walk.y - l.c.behind()[1]) < 0.35f || g.still && l.wait++ > 90) { l.c.go(g.edgeFrom(g.world(l.c.him.x, l.c.him.y)[0], g.world(l.c.him.x, l.c.him.y)[1], bodies(q).filter { hypot(it[0] - l.p.x, it[1] - l.p.y) > 0.2f })) } }
        else if (l.c.step == Custody.Step.DONE) { lead = null; g.stand(); did(q, "aboard:${l.p.n}"); mineLook = l.look; if (CrewRun.riding) Others.send("took", "${l.p.name}\u001f${l.look}".toByteArray()) else StationRun.take(l.p.name, true, -1, boat.x, boat.y, l.look) }
    }
    // ---- the colleagues see you walk about, and whom you lead
    class Foot(/** x y z yaw, theirs too: the map's */ val v: FloatArray, /** of whom you hold, -1 nobody */ val lead: Int, val event: Int) { val at = System.nanoTime(); val fresh get() = System.nanoTime() - at < 1_500_000_000L
        fun bytes(): ByteArray = java.nio.ByteBuffer.allocate(40).also { b -> for (x in v) b.putFloat(x); b.putInt(lead); b.putInt(event) }.array()
        companion object { fun read(b: ByteArray): Foot? { if (b.size != 40) return null; val q = java.nio.ByteBuffer.wrap(b); val v = FloatArray(8) { q.getFloat() }; return if (v.all { it.isFinite() }) Foot(v, q.getInt(), q.getInt()) else null } } }
    val feet = java.util.concurrent.ConcurrentHashMap<Int, Foot>(); private var footT = 0f
    /** away from the wheel of their launch */ fun afoot(who: Int) = feet[who]?.fresh == true
    private fun tellFoot(dt: Float, g: GoAshore, q: Entry?) { footT -= dt; if (footT > 0f || !g.helm.away || !Others.together) return; footT = 0.1f; val y = if (g.step == GoAshore.Step.OUT || g.step == GoAshore.Step.IN) { if (g.helm.step == HelmWalk.Step.RISE || g.helm.step == HelmWalk.Step.SIT) return; g.world(g.helm.x, g.helm.y).let { floatArrayOf(it[0], it[1], Boarding.SOLE, g.heading + (if (g.step == GoAshore.Step.OUT) PI.toFloat() else 0f)) } } else g.you(); val l = lead?.takeIf { it.c.step >= Custody.Step.WALK }; val h = l?.let { g.world(it.c.him.x, it.c.him.y) }
        Others.cast("foot", Foot(floatArrayOf(y[0], y[1], y[2], y[3], h?.get(0) ?: 0f, h?.get(1) ?: 0f, l?.c?.him?.z ?: 0f, (l?.c?.him?.yaw ?: 0f) + g.heading), l?.p?.n ?: -1, q?.e?.id.hashCode()).bytes()) }
    // ---- in handcuffs
    /** how the one looks who has just sat down on your bench: render/PoliceScene takes them over */ @Volatile var mineLook = ""
    class Cuffed(val p: SceneEvent.Person, val c: Custody) { /** to the launch now */ var come = false; var wait = 0; /** how they look, for whoever has them next */ var look = "" }
    val cuffs = java.util.concurrent.ConcurrentHashMap<Int, Cuffed>(); /** whom you have by the arm, or are cuffing */ @Volatile var lead: Cuffed? = null; private set
    private fun cuff(q: Entry, p: SceneEvent.Person) { val g = land ?: return; val o = g.local(p.x, p.y); val c = Cuffed(p, Custody(g.walk, g.side, o[0], o[1], p.z, p.yaw - g.heading, true, StationRun.SEAT_Y[StationRun.free().coerceAtLeast(0)])); cuffs[p.n] = c; lead = c }
    private fun bring(q: Entry, p: SceneEvent.Person) {
        val g = land ?: return; val c = cuffs[p.n]; if (c == null) { did(q, "pickup:${p.n}"); return }; if (StationRun.full) { Events.post("LA PILOTINA È PIENA", Events.WARN, "Hai già tre fermati a bordo: chiama il trasporto", cooldownMs = 0); return }
        val b = c.c.behind(); val m = g.world(b[0], b[1]); if (!g.along(m[0], m[1], bodies(q).filter { hypot(it[0] - p.x, it[1] - p.y) > 0.2f })) g.along(m[0], m[1], emptyList()); g.face[0] = c.c.him.x; g.face[1] = c.c.him.y; g.face[2] = p.z + 1.4f; c.come = true; lead = c
    }
    /** another patrol fetches them: asked for until one is on its way (the quay may be full, all of them busy) */
    private class Call(val q: Entry, val p: SceneEvent.Person) { var t = 0f; var busy = false; var sent = false; var tries = 0 }
    private val calls = ArrayList<Call>(); /** journeys whose prisoner is drawn by the launch's own scene now (render/RaidScene) */ val fetched: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    fun fetchId(e: SceneEvent, p: SceneEvent.Person) = 700_000_000 + Math.floorMod(e.id.hashCode() * 31 + p.n, 99_999_999)
    /** how the last one asked for went, for the log and the self-test */ @Volatile var word = ""; private set
    private fun heard(s: String) { word = s; android.util.Log.i("Venice", s) }
    private fun call(q: Entry, p: SceneEvent.Person) { if (calls.none { it.p === p }) calls.add(Call(q, p)) }
    private fun calls(dt: Float, boat: Boat, w: WorldMap) {
        for (c in calls) { if (c.busy || c.sent) continue; c.t -= dt; if (c.t > 0f) continue; c.t = 6f; c.tries++; val e = c.q.e; val pv = paving(e.at) ?: continue; val boats = ArrayList<FloatArray>(); boats.add(floatArrayOf(boat.x, boat.y, boat.heading, 4.8f)); e.boat?.let { boats.add(floatArrayOf(it[0], it[1], it[2], 3.6f)) }; for (s in StationWatch.sailing) if (hypot(s[1] - e.at.x, s[2] - e.at.y) < 40f) boats.add(floatArrayOf(s[1], s[2], s[3], 4.8f))
            val o = bodies(c.q).filter { hypot(it[0] - c.p.x, it[1] - c.p.y) > 0.2f }; val b = GoAshore.berth(w, pv, e.at, boat.heading, o, boats, 45) ?: GoAshore.berth(w, pv, e.at, boat.heading + PI.toFloat(), o, boats, 45); if (b == null) { heard("collect at ${e.place}: no berth, try ${c.tries}"); if (c.tries == 1) PoliceRun.radio?.tell(PatrolRadio.ROOM, "Lì davanti non c'è posto: la pattuglia attracca appena ve ne andate."); continue }
            c.busy = true; RaidRun.collect(fetchId(e, c.p), (c.p.seed and 0x3fffffff).toInt(), looks[c.p.seed] ?: "", Fetch.pack(b, c.p.x, c.p.y, c.p.z, cuffYaw[c.p.seed] ?: c.p.yaw, o), w) { ok -> c.busy = false; c.sent = ok; heard("collect ${c.p.name} at ${e.place}: $ok ${if (ok) "" else RaidRun.tows?.why}, try ${c.tries}") } }
        calls.removeAll { it.sent && it.q.clear || it.tries >= 15 && !it.busy && it.q.e.id !in book } // nobody can come here, and everybody has gone: stop looking for a way
    }
    /** how somebody of an event looks (render/SceneArt), which way they stood when the cuffs closed */ val looks: MutableMap<Long, String> = java.util.concurrent.ConcurrentHashMap(); val cuffYaw = java.util.concurrent.ConcurrentHashMap<Long, Float>()
    // ---- what stays on file: by name, on this phone
    private fun files() = ctx?.getSharedPreferences("venice", Context.MODE_PRIVATE)
    private fun file(p: SceneEvent.Person, t: String) { val f = files() ?: return; val l = (f.getString("police_file", "") ?: "").split('\n').filter { it.isNotEmpty() }.takeLast(149) + "${p.name}\t$t"; f.edit().putString("police_file", l.joinToString("\n")).apply(); past = null }
    private var past: Map<String, String>? = null
    /** what the archive has on them, what you wrote there yourself too */
    fun record(p: SceneEvent.Person): String { val m = past ?: (files()?.getString("police_file", "") ?: "").split('\n').filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') }.also { past = it }; return listOf(p.record, m[p.name] ?: "").filter { it.isNotEmpty() }.joinToString("; ") }
    /** the shift ends: what you had goes back to the others */ fun stop() { land = null; landOf = null; cuffs.clear(); lead = null; mine?.let { leave(it) }; line = null; done = null }
    /** the self-test: an event nobody has yet */ fun make(boat: Boat) = director?.next(boat.x, boat.y, false, 1, 0f)
    /** the self-test: this kind, at the nearest place, taken */
    fun test(k: SceneKind, boat: Boat): Entry? { val e = director?.next(boat.x, boat.y, false, 1, 1f, k) ?: return null; val q = add(e, Others.me); take(q); return q }
}
