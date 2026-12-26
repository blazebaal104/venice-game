// The control room's work while you are in a station (core/DeskWork): which desk you have, what it asks you now, and what your answers do out there - a patrol
// that really goes, a boat the others see marked, an officer warned in time. Whoever sits nowhere is replaced by a colleague of the house. Also what you are
// doing, for everybody's map. GL thread's, but for the taps and what is marked volatile. Shown by ui/DutyPage.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.core.net.Ping
import com.blazebaal.venice.core.net.Wire
import com.blazebaal.venice.render.CityCams
import com.blazebaal.venice.ui.Events
import kotlin.math.*

object Duty {
    /** the desk you have taken, "" none */ @Volatile var role = ""; private set
    @Volatile var desk: Desk? = null; private set; @Volatile var shift: DeskShift? = null; private set
    /** the control room's own radio while you have no shift on the water */ @Volatile var radio: PatrolRadio? = null; private set
    val on get() = desk != null
    @Volatile var tap: String? = null; /** the first time at each desk: its guide is up */ @Volatile var guide = false
    /** what a finger does to the helicopter: sideways, ahead (-1..1), turn, height */ @Volatile var stick = FloatArray(4)
    /** closed stretches of today, for the end of the shift */ class Log(val desk: Desk, val score: Int, val right: Int, val all: Int, val stars: Int, val eur: Float); private val logs = ArrayList<Log>(); val today: List<Log> get() = synchronized(logs) { logs.toList() }; fun newDay() = synchronized(logs) { logs.clear() }
    private var said = ""; private var room = -1; private var seat: StationPlan.Spot? = null; private var away: StationCrew.Person? = null; private var ctx: Context? = null; private var gapT = 3f; private var stage = 0; private var asked = HashSet<String>(); private var watching = 0; private var lookT = 0f
    // ---- Falco: where it is, and whom it looks for
    private val fly = floatArrayOf(0f, 0f, 78f, 0f); private val vel = FloatArray(3); private var hide: FloatArray? = null; private var hideOf = ""; private var castT = 0f
    /** the helicopter somebody flies from a desk, for the maps: x, y, heading; [falcoT]: when it was last heard of */ @Volatile var falco: FloatArray? = null; private var falcoT = 0L
    /** a boat of the traffic the cameras are to find */ private var wanted = -1; @Volatile var wantedType = ""

    /** GL thread, every frame: cheap while nothing changes */
    fun presence() {
        val site = if (StationVisit.on) StationVisit.id else ""; val hot = PoliceRun.on && (PoliceRun.run != null || PoliceRun.freeSiren); val job = JobBook.active
        val k = "$job|$role|$site|$hot"; if (k == said && room == Others.again) return; said = k; Wire.place = site; room = Others.again; Others.keep("who", Doing(Doing.job(job), role, site, hot).pack())
    }
    /** who has a desk now: you, another player, or a colleague of the house. In another station too: they are one room */
    fun holder(d: Desk): String? = if (desk == d) "Tu" else Others.all("who").entries.firstOrNull { Doing.of(it.value).role == d.id }?.let { StationWatch.names[it.key] ?: "Giocatore" }

    fun take(d: Desk): Boolean {
        val c = StationVisit.crew ?: return false; val p = StationVisit.plan ?: return false; if (holder(d) != null) { StationVisit.say("${d.title}: il posto è già occupato"); return false }; leave()
        val s = p.spots.filter { it.kind == "disp" && !StationVisit.mates.taken(it, Others.me, false) }.minByOrNull { hypot(it.x - StationVisit.you.x, it.y - StationVisit.you.y) }; if (s == null) { StationVisit.say("Tutte le postazioni sono occupate"); return false }
        c.people.firstOrNull { it.role == StationCrew.Role.DISPATCH && it.home0 === s }?.let { it.here = false; away = it; StationVisit.speak(it.name, "Prendo un caffè, grazie. È tutta tua.", null, floatArrayOf(s.x, s.y, 0.3f)) }; seat = s; StationVisit.you.sit(s)
        desk = d; role = d.id; shift = DeskShift(d, System.nanoTime()); gapT = 2.5f; stage = 0; asked.clear(); guide = ctx?.getSharedPreferences("venice", Context.MODE_PRIVATE)?.getBoolean("desk_${d.id}", false) != true
        if (d == Desk.DISPATCH) Wire.role = com.blazebaal.venice.core.net.Role.DISPATCHER else if (d == Desk.FALCO) { Wire.role = com.blazebaal.venice.core.net.Role.PILOT; /* it is up already, over the middle of the city */ fly[0] = -330f; fly[1] = 180f; fly[2] = 78f; fly[3] = 1.9f; vel.fill(0f); hide = null }
        return true
    }
    fun leave() {
        val s = shift; val d = desk; if (s != null && d != null && s.right + s.wrong > 0) { val eur = s.pay(JobRules.eurHour); Jobs.credit(eur); JobStats.task("polizia", eur, s.stars.toFloat()); synchronized(logs) { logs.add(Log(d, s.score, s.right, s.right + s.wrong + s.missed, s.stars, eur)) }; Events.post("${d.title.uppercase()}  € ${JobStats.euro(eur)}", Events.GOOD, "${s.right} decisioni giuste su ${s.right + s.wrong + s.missed} · ${s.score} punti", cooldownMs = 0) }
        away?.here = true; away = null; if (seat != null) { seat = null; StationVisit.you.stand() }; desk = null; role = ""; shift = null; radio = null; if (Wire.role == com.blazebaal.venice.core.net.Role.DISPATCHER || Wire.role == com.blazebaal.venice.core.net.Role.PILOT) Wire.role = com.blazebaal.venice.core.net.Role.NONE
        CityCams.fly = null; if (CityCams.pick == 6) CityCams.pick = -1; CityCams.hots = emptyList(); CityCams.thermal = false; CityCams.marked = -1; wanted = -1; wantedType = ""
    }
    /** the radio the room listens to: your shift's on the water, or its own */
    fun air(): PatrolRadio? = if (PoliceRun.on) PoliceRun.radio else radio

    private var world: WorldMap? = null
    fun tick(dt: Float, boat: Boat, w: WorldMap, c: Context) {
        ctx = c.applicationContext; world = w; if (!wired) { wired = true; Others.on("order") { _, b -> val p = String(b).split('\u001f'); if (p.size == 2 && p[1].toIntOrNull() == Others.me) SceneRun.order(p[0]) }; Others.on("falco") { _, b -> if (b.size == 12) { val q = java.nio.ByteBuffer.wrap(b); falco = floatArrayOf(q.float, q.float, q.float); falcoT = System.currentTimeMillis() } }
            Others.on("warn") { from, b -> SceneRun.warned(String(b), StationWatch.names[from] ?: "La centrale") }; Others.on("mark") { from, b -> val p = String(b).split('\u001f'); if (p.size == 3) mark(p[0].toFloatOrNull() ?: 0f, p[1].toFloatOrNull() ?: 0f, p[2], StationWatch.names[from] ?: "La centrale") } }
        if (desk != Desk.FALCO && falco != null && System.currentTimeMillis() - falcoT > 4000L) falco = null
        val d = desk ?: return; val s = shift ?: return; if (StationVisit.phase != StationVisit.Phase.IN) return; if (StationVisit.you.seat !== seat) { leave(); return }
        if (!PoliceRun.on && radio == null) JobPoints.points?.let { l -> radio = PatrolRadio(l.filter { it.name.isNotBlank() }, System.nanoTime()).also { it.begin(boat.x, boat.y); repeat(2) { _ -> it.happen(boat.x, boat.y, asked = false) } } }
        if (guide) { if (tap == "guide") { guide = false; c.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putBoolean("desk_${d.id}", true).apply() }; tap = null; return }
        val a = tap; tap = null; val t = s.task; val rd = air()
        if (a != null) { if (a.startsWith("a") && t != null) act(d, s, t, a.substring(1).toIntOrNull() ?: -1, rd, w) else if (a == "leave") { leave(); StationVisit.card = StationVisit.Card.NONE; return } else if (a == "heat") CityCams.thermal = !CityCams.thermal else if (a == "lamp") CityCams.lamp = !CityCams.lamp else if (a == "next") watching++ }
        if (s.tick(dt)) { Audio.event(Audio.EV_BEEP, 0.5f, boat.x, boat.y); stage = 0 }
        if (d == Desk.FALCO) helicopter(dt, w, s) else if (d == Desk.BODYCAM) bodycam(s)
        if (!s.free || d != Desk.BODYCAM) hint = ""; if (s.free) { gapT -= dt; if (gapT <= 0f) { gapT = 2.5f; ask(d, s, rd) } }
    }
    private var wired = false
    private fun officers(): List<DeskWork.Unit> { val l = ArrayList<DeskWork.Unit>(); val duty = Others.all("who").mapValues { Doing.of(it.value) }; for (q in StationWatch.sailing) { val id = q[0].toRawBits(); val o = duty[id] ?: continue; if (o.what == Doing.What.POLICE) l.add(DeskWork.Unit("$id", StationWatch.names[id] ?: "Giocatore", q[1], q[2], !o.hot && SceneRun.all.none { id in it.on }, true)) }; return l }
    private fun units(rd: PatrolRadio?) = officers() + (rd?.patrols?.map { DeskWork.Unit("P${it.n}", it.name, it.x, it.y, it.job == null, false) } ?: emptyList())

    /** what goes on while nothing is asked, "" nothing */ @Volatile var hint = ""; private var airNs = 0L
    /** at the bodycams with nobody on a quay: who is on the way to one; if nobody is, somebody is sent */
    private fun busyAir(rd: PatrolRadio?) { rd ?: return; val on = rd.incidents.filter { it.scene != null && it.by != null && it.state == PatrolRadio.State.TAKEN }.minByOrNull { hypot(it.at.cx - it.by!!.x, it.at.cy - it.by!!.y) }
        if (on != null) { hint = "${on.by!!.name} sta arrivando: ${on.label}, ${on.at.name}."; return }; hint = "Nessuno è sul posto."; val now = System.nanoTime(); if (now < airNs) return; airNs = now + 12_000_000_000L
        val p = rd.patrols.filter { it.job == null }.ifEmpty { return }; val i = rd.incidents.filter { it.scene != null && it.state == PatrolRadio.State.OPEN }.minByOrNull { q -> p.minOf { hypot(q.at.cx - it.x, q.at.cy - it.y) } } ?: run { val a = p.random(); rd.happen(a.x, a.y, PatrolRadio.Kind.SCENE, asked = false); return }
        rd.send(i, p.minByOrNull { hypot(i.at.cx - it.x, i.at.cy - it.y) }!!.n) }
    /** something real to decide about, if there is anything; else nothing for now */
    private fun ask(d: Desk, s: DeskShift, rd: PatrolRadio?) { when (d) {
        Desk.DISPATCH -> { val open = rd?.incidents?.filter { it.state == PatrolRadio.State.OPEN } ?: return; val inc = Wire.post.under("inc/").filter { it.topic.count { c -> c == '/' } == 1 }.mapNotNull { com.blazebaal.venice.core.net.Incident.read(it.data) }.firstOrNull { it.stage == com.blazebaal.venice.core.net.Incident.Stage.CHASE }
            // a chase somewhere: where to stand in the way
            if (inc != null && "b${inc.id}${(Wire.now() / 45000).toLong()}" !in asked) { val rb = RaidRun.raids?.cases?.toList()?.firstOrNull { it.id == inc.id }?.raid?.craft?.firstOrNull { !it.police && !it.empty }?.boat; val h = rb?.heading ?: heading(inc); if (!h.isNaN()) { val q = DeskWork.block(s, if (rb != null) "Il rapinatore" else "Il sospettato", rb?.x ?: inc.x, rb?.y ?: inc.y, h, JobPoints.points ?: return, "inc:${inc.id}"); if (q != null) { asked.add("b${inc.id}${(Wire.now() / 45000).toLong()}"); Audio.event(Audio.EV_RADIO, 0.8f, 0f, 0f); return } } }
            val i = open.maxByOrNull { it.urgency.ordinal * 100 + it.t }; if (i == null) { if (rd.incidents.count { it.state != PatrolRadio.State.CLOSED } < 3) rd.happen(Station.nearest(0f, 0f).x, Station.nearest(0f, 0f).y, asked = false); return }; val k = "${i.scene?.id ?: i.id}"
            if (stage == 0 || k !in asked) { asked.add(k); stage = 1; i.t = 0f; i.hold = true; Audio.event(Audio.EV_RADIO, 0.8f, 0f, 0f); DeskWork.urgency(s, i.text, i.urgency.ordinal, k) } else if (DeskWork.send(s, "${i.label} · ${i.at.name}", i.at.cx, i.at.cy, units(rd), k) == null) { stage = 0; i.hold = false } }
        Desk.CAMERAS -> { val l = CityCams.passing.filter { it.id !in seenBoats }.shuffled(s.r); val b = l.firstOrNull { q -> l.count { it.type == q.type && it.cam == q.cam } == 1 } ?: return; seenBoats.add(b.id); if (seenBoats.size > 40) seenBoats.remove(seenBoats.first()); wanted = b.id; wantedType = b.type; CityCams.marked = -1
            s.put("CERCA QUESTA BARCA", "${b.type.replaceFirstChar { it.uppercase() }}: segnalazione da ${CityCams.ALL[b.cam].name.lowercase().split(' ', '·').filter { it.isNotBlank() }.joinToString(" ") { q -> q.replaceFirstChar { it.uppercase() } }}", listOf("Apri la telecamera, trovala e toccala."), listOf(DeskTask.Opt("NON SI VEDE PIÙ", "segnala che è uscita"), DeskTask.Opt("TROVATA")), 1, emptySet(), 40f, "boat:${b.id}", "Era ${b.type}.") }
        Desk.BODYCAM -> { val q = SceneRun.all.firstOrNull { e -> !e.e.ended && e.e.arrived && !e.e.did("warn") && e.e.id !in asked } ?: rd?.incidents?.firstOrNull { it.state == PatrolRadio.State.THERE && it.scene != null && it.scene.id !in asked }?.scene?.let { sc -> SceneRun.all.firstOrNull { it.e === sc } } ?: run { val go = rd?.incidents?.firstOrNull { it.scene != null && it.by != null && it.state == PatrolRadio.State.TAKEN && "b" + it.scene.id !in asked }; if (go != null) { asked.add("b" + go.scene!!.id); DeskWork.brief(s, go.scene, go.by!!.name); return }; busyAir(rd); return }
            asked.add(q.e.id); val o = q.on.firstOrNull { it != Others.me }?.let { StationWatch.names[it] } ?: rd?.incidents?.firstOrNull { it.scene === q.e }?.by?.name ?: "Una pattuglia"; DeskWork.watch(s, q.e, o) }
        Desk.RECORDS -> { val q = SceneRun.all.firstOrNull { e -> !e.e.ended && e.e.id !in asked && e.e.culprits.isNotEmpty() && (e.e.arrived || e.on.isNotEmpty()) }; if (q != null) { asked.add(q.e.id); if (DeskWork.suspects(s, q.e) != null) return }; DeskWork.records(s) }
        Desk.FALCO -> { val f = SceneRun.all.firstOrNull { e -> !e.e.ended && e.e.people.any { p -> e.e.fled(p) } && "f${e.e.id}" !in asked }; val pts = JobPoints.points ?: return; val from = f?.e?.at ?: pts.filter { it.kind == 0 && hypot(it.x - fly[0], it.y - fly[1]) in 250f..1200f }.let { if (it.isEmpty()) return else it[s.r.nextInt(it.size)] }
            val h = SceneRun.hideout(from.x, from.y, s.r.nextLong()) ?: return; hide = h; hideOf = f?.e?.id ?: ""; if (f != null) asked.add("f${f.e.id}"); lookT = 0f
            s.put("CERCA CHI SI NASCONDE", if (f != null) "È scappato, zona ${from.name}: è a piedi, vicino alla riva." else "Una persona ricercata è stata vista in zona ${from.name}.", listOf("Vai in zona ${from.name} e usa il visore termico."), listOf(DeskTask.Opt("NON SI TROVA", "torna in pattuglia"), DeskTask.Opt("ECCOLO")), 1, emptySet(), 95f, "${from.x},${from.y},${from.name}", "Era accucciato contro un muro.") } } }
    private val seenBoats = LinkedHashSet<Int>(); private val headed = HashMap<Int, FloatArray>()
    private fun heading(i: com.blazebaal.venice.core.net.Incident): Float { val q = headed.getOrPut(i.id) { floatArrayOf(i.x, i.y, Float.NaN) }; val dx = i.x - q[0]; val dy = i.y - q[1]; if (hypot(dx, dy) > 25f) { q[2] = atan2(dy, dx); q[0] = i.x; q[1] = i.y }; return q[2] }

    /** an answer, and what comes of it out there */
    private fun act(d: Desk, s: DeskShift, t: DeskTask, i: Int, rd: PatrolRadio?, w: WorldMap) {
        val o = t.options.getOrNull(i) ?: return; val g = s.answer(i); Audio.event(if (g > 0) Audio.EV_BEEP else Audio.EV_FUEL_ALARM, 0.6f, 0f, 0f)
        when (d) {
            Desk.DISPATCH -> { val inc = rd?.incidents?.firstOrNull { (it.scene?.id ?: "${it.id}") == t.ref }
                if (t.title == "CHI MANDI?") { stage = 0; if (inc != null) { inc.hold = false; if (o.key.startsWith("P")) rd.send(inc, o.key.substring(1).toIntOrNull() ?: 0) else { Others.send("order", "${t.ref}\u001f${o.key}".toByteArray()); inc.who = o.label } } }
                else if (t.title == "DOVE IL BLOCCO?") { val p = o.key.split(','); val x = p[0].toFloat(); val y = p[1].toFloat(); Wire.post.event(Ping.TOPIC, Ping(Ping.Kind.BLOCK, x, y).write()); Others.send("mark", "$x\u001f$y\u001fBlocco a ${o.label}".toByteArray()) }
                else { stage = 1; gapT = 0.4f } }
            Desk.BODYCAM -> if (o.key == "run" || o.key == "ill") { if (g > 0) { SceneRun.warned(t.ref, "La centrale"); Others.send("warn", t.ref.toByteArray()) } }
            Desk.RECORDS -> if (g == 2 && o.key.startsWith("scan:")) SceneRun.advise(t.ref, o.key)
            else -> {} }
    }
    /** the cameras: a boat was tapped */
    fun spotted(id: Int, x: Float, y: Float) { val s = shift ?: return; val t = s.task ?: return; if (desk != Desk.CAMERAS || wanted < 0) return; val ok = id == wanted; s.answer(if (ok) 1 else 0); if (ok) { CityCams.marked = id; Others.send("mark", "$x\u001f$y\u001f${wantedType.replaceFirstChar { it.uppercase() }}, vista dalle telecamere".toByteArray()) }; wanted = -1; if (t.options.size > 2) return }
    /** from the helicopter: a warm spot was tapped */
    fun found() { val s = shift ?: return; if (desk != Desk.FALCO || s.task == null) return; val h = hide ?: return; s.answer(1); Others.send("mark", "${h[0]}\u001f${h[1]}\u001fFalco 1 lo vede qui".toByteArray()); if (hideOf.isNotEmpty()) SceneRun.caught(hideOf); hide = null }
    private fun mark(x: Float, y: Float, text: String, who: String) { if (!PoliceRun.on) return; Events.post(text.uppercase(), Events.INFO, "segnalato da $who", cooldownMs = 0, life = 5000L); marks = (marks + Mark(x, y, text, System.currentTimeMillis())).takeLast(4) }
    /** what the room has marked for those on the water */ class Mark(val x: Float, val y: Float, val text: String, val at: Long); @Volatile var marks: List<Mark> = emptyList(); private set

    private fun helicopter(dt: Float, w: WorldMap, s: DeskShift) {
        val k = stick; val c = cos(fly[3]); val n = sin(fly[3]); val v = 36f; val wx = (c * k[1] + n * k[0]) * v; val wy = (n * k[1] - c * k[0]) * v; val e = 1f - exp(-dt * 1.4f); vel[0] += (wx - vel[0]) * e; vel[1] += (wy - vel[1]) * e; vel[2] += (k[2] * 0.9f - vel[2]) * (1f - exp(-dt * 2.5f))
        fly[0] = (fly[0] + vel[0] * dt).coerceIn(StationMap.X0, StationMap.X1); fly[1] = (fly[1] + vel[1] * dt).coerceIn(-1500f, StationMap.Y1); fly[3] += vel[2] * dt; fly[2] = (fly[2] + k[3] * 14f * dt).coerceIn(48f, 120f)
        val t = s.task; CityCams.fly = floatArrayOf(fly[0], fly[1], fly[2], fly[3], -0.46f, 50f); val m = t?.ref?.split(','); CityCams.flyName = "FALCO 1  ·  quota ${fly[2].roundToInt()} m" + (if (m != null && m.size >= 3) "  ·  ${m[2]}: ${dir(m[0].toFloat(), m[1].toFloat())}" else ""); val h = hide; CityCams.hots = if (h != null && t != null) listOf(floatArrayOf(h[0], h[1], h[2] + 0.6f, 1f)) else emptyList()
        falco = floatArrayOf(fly[0], fly[1], fly[3]); castT -= dt; if (castT <= 0f) { castT = 0.5f; Others.cast("falco", java.nio.ByteBuffer.allocate(12).putFloat(fly[0]).putFloat(fly[1]).putFloat(fly[3]).array()) }
        if (t == null) hide = null
    }
    /** how far it is, and which way to turn */
    private fun dir(x: Float, y: Float): String { val d = hypot(x - fly[0], y - fly[1]); var a = atan2(y - fly[1], x - fly[0]) - fly[3]; while (a > PI) a -= 2f * PI.toFloat(); while (a < -PI) a += 2f * PI.toFloat(); return "${(d / 10f).roundToInt() * 10} m " + (if (d < 90f) "sotto di te" else if (abs(a) < 0.35f) "avanti" else if (a > 0f) "a sinistra" else "a destra") }
    private fun bodycam(s: DeskShift) {
        val u = officers() + (air()?.patrols?.map { DeskWork.Unit("P${it.n}", it.name, it.x, it.y, it.job == null, false) } ?: emptyList()); if (u.isEmpty()) { CityCams.fly = null; return }
        val e = s.task?.let { t -> SceneRun.all.firstOrNull { it.e.id == t.ref } }?.e
        if (e != null) { val a = e.at; CityCams.fly = floatArrayOf(a.x + a.nx * 4.6f, a.y + a.ny * 4.6f, 2.5f, atan2(-a.ny, -a.nx) + 0.10f * sin(s.secs * 0.7f), -0.04f + 0.02f * sin(s.secs * 1.9f), 62f); CityCams.flyName = "BODYCAM  ·  ${e.place}"; return }
        val q = u[Math.floorMod(watching, u.size)]; val h = StationWatch.sailing.firstOrNull { "${it[0].toRawBits()}" == q.id }?.get(3) ?: air()?.patrols?.firstOrNull { "P${it.n}" == q.id }?.h ?: 0f; 
        // one who has got there sees the people; one with a wall before his bow looks back over the water
        val near = air()?.patrols?.firstOrNull { "P${it.n}" == q.id }?.job?.takeIf { it.state == PatrolRadio.State.THERE }?.scene?.at
        if (near != null) CityCams.fly = floatArrayOf(near.x + near.nx * 4.6f, near.y + near.ny * 4.6f, 2.5f, atan2(-near.ny, -near.nx) + 0.10f * sin(s.secs * 0.7f), -0.04f, 62f) else { val w = world; val shut = w != null && (4..9).any { k -> w.solid(q.x + cos(h) * k, q.y + sin(h) * k) > 0.5f }; val g = if (shut) h + PI.toFloat() else h
            CityCams.fly = floatArrayOf(q.x + cos(g) * 2.5f, q.y + sin(g) * 2.5f, 2.1f, g + 0.06f * sin(s.secs * 0.5f), -0.05f, 66f) }; CityCams.flyName = "BODYCAM  ·  ${q.name}"
    }
}
