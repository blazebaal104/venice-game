// An officer made of nothing but a link: he drives a launch and takes somebody aboard, or rides in somebody else's. The words between the two phones, the call and everything in it are the
// game's own (core/net/CrewWire, Pursuit, PatrolCheck, PatrolRadio). For the tests against a real room (tools/play/crew/CrewLive.kt) and the filmed ones on the phone (SelfTest); the game never makes one.
package com.blazebaal.venice.core

import com.blazebaal.venice.core.net.*
import kotlin.math.*

class CrewBot(val name: String, url: String, private val world: WorldMap, private val points: List<CallPoint>, private val build: Int, /** a look's code, for whoever sees him */ look: String = "") {
    val post = Post(); val net = NetSession(url, if (look.isEmpty()) name else name + Protocol.LOOK_SEP + look, Traffic.VERSION, post).also { it.start() }; fun now() = net.serverNow(); val crews = Crews(post) { now() }
    var x = 0f; var y = 0f; var h = 0f; var v = 0f; var turn = 0f; private var said: Card? = null; private var seq = 0; private var stT = 0f; private var atT = 0f; private var armT = 0f; val me get() = post.me
    fun mates() = post.under("p/").mapNotNull { Card.read(it.data) }.filter { it.who != me }
    /** his boat has just blown up */ var dead = false; /** what he keeps on the room's shelf for others (core/Others): topic, bytes */ val kept = HashMap<String, ByteArray>(); private var keptT = 0f; /** prisoners brought to his launch */ val took = ArrayList<String>()
    fun tell(topic: String, t: String) = post.event("b!$topic", t.toByteArray())
    // ---- at the wheel
    val radio = PatrolRadio(points, 5L); var run: Pursuit? = null; var gone: Pursuit? = null; var line: PatrolRadio.Ev.Say? = null; private var lineT = 0f; var gut: Instinct? = null; var hull = ""; var boarder = 0; var siren = false; var lamp: FloatArray? = null; private val ev = ArrayList<Pursuit.Ev>(); private val air = ArrayList<PatrolRadio.Ev>()
    /** what those aboard have asked for, in order */ val done = ArrayList<String>(); /** he waits with the boat while the handcuffs go on (there is no picture of his own to say when) */ var patient = 0f; /** words for those aboard */ private val words = java.io.ByteArrayOutputStream()
    init { post.on("b!took") { m -> took.add(String(m.data)) }; post.on("mate/") { m -> try { if (m.topic == CrewWire.topic(crew, "do") && crews.own.isNotEmpty() && m.who in crews.seats(crews.own).values) java.io.DataInputStream(java.io.ByteArrayInputStream(m.data)).run { does(m.who, CrewDo.values()[readUnsignedByte()], readInt(), readFloat(), readFloat()) }
        else if (m.topic == CrewWire.topic(crew, "st")) { inbox.piece(m.data, build, listOf(world))?.let { state = it; states++ } } else if (m.topic == CrewWire.topic(crew, "ev")) events++ } catch (e: Exception) { faults.add(e.toString()) } } }
    val faults = ArrayList<String>(); private val crew get() = crews.own.ifEmpty { crews.id }
    private fun does(who: Int, d: CrewDo, a: Int, f: Float, g: Float) { if (d != CrewDo.AIM) done.add("$d $a"); val r = run
        when (d) { CrewDo.ANSWER -> line?.incident?.let { i -> if (a == 1) radio.take(i, air) else radio.refuse(i, air); say("Tu alla radio", if (a == 1) "Ricevuto, andiamo noi." else "Non possiamo.") }; CrewDo.SIREN -> if (r != null) r.siren = !r.siren else siren = !siren; CrewDo.AIM -> lamp = floatArrayOf(f, g)
            CrewDo.ORDER -> r?.order(ev); CrewDo.BOARD -> if (r != null && r.board(x, y, h, v, ev)) boarder = who; CrewDo.ACT -> r?.check?.start(PatrolCheck.Act.values()[a]); CrewDo.REPLY -> r?.check?.answer(a)
            CrewDo.VERDICT -> if (r != null) { val q = PatrolCheck.Verdict.values()[a]; if (q == PatrolCheck.Verdict.ARREST) boarder = who; if (r.conclude(q, ev)) patient = if (q == PatrolCheck.Verdict.ARREST) 34f else 5f }; else -> { } } }
    /** a boat of the traffic is stopped: its number, its hull's name, its place in the catalogue and how it lies and who is on it */
    fun after(id: Int, v0: BoatCatalog.Variant, pose: FloatArray, c: Citizen, dark: Boolean) { val call = PoliceCalls.ofTraffic(id, c, "Barca", v0.hp.toInt(), v0.len, v0.beam, pose.copyOf(), pose[4], 0f); val p = Pursuit(world, call, points); p.begin(pose[0], pose[1], pose[2], hypot(pose[0] - x, pose[1] - y)); p.boat.surge = pose[4]; hull = v0.model
        p.checkOf = { q -> PatrolCheck(q.citizen!!, 2026, 12, q.overBy, dark, false, null).also { gut = Instinct(it, q.citizen.seed) } }; run = p; gone = null; boarder = 0; p.update(0.001f, x, y, h, v, ev) }
    fun say(who: String, t: String) { val o = java.io.DataOutputStream(words); o.writeByte(1); o.writeUTF(t); o.writeInt(-1); o.writeUTF(who); o.writeInt(3500); o.writeBoolean(true) }
    // ---- riding
    /** the lamp (1) and the laser (2) on his gun are lit */ @Volatile var lit = 0
    val inbox = CrewWire.Inbox(); var state: CrewState? = null; var states = 0; var events = 0; /** the gun in his hand, null none: which, how far up, where to (against the bow), what is on it */ var gun: Arm? = null; var up = 0f; var yaw = 0f; var fit = 0; /** how he holds himself (core/net/MateBody), null: he says nothing about it */ var body: MateBody? = null; private var bodyT = 0f
    fun act(d: CrewDo, a: Int = 0, f: Float = 0f, g: Float = 0f) = CrewWire.act(post, crew, d, a, f, g)

    /** once a frame */
    fun update(dt: Float) {
        keptT -= dt; if (keptT <= 0f) { keptT = 0.8f; for ((k, b) in kept) post.set("b/$k/" + Post.hex(me), b, ttl = 3) }; post.pump(); net.state(x, y, 0f, h, 0f, 0f, v, 0.2f, if (v > 0.5f) 0.5f else 0f, if (dead) 1 else 0)
        h = Pilot.wrap(h + turn * dt); x += cos(h) * v * dt; y += sin(h) * v * dt; for (e in crews.tick(dt) { w -> post.get(Card.topic(w)) != null }) if (e is Crews.Ev.Asked) crews.asks.firstOrNull { it.who == e.who }?.let { crews.reply(it, true, "Pattuglia prova", "polizia") }
        val c = Card(me, net.myId, name, Role.OFFICER, crews.id, "", "", 1f, 0f, 0f, build); if (post.ready && (said == null || said!!.seat != c.seat || said!!.crew != c.crew)) { said = c; post.set(c.topic, c.write(), ttl = 3) }
        if (crews.own.isNotEmpty() && crews.seats(crews.own).isNotEmpty()) {
            radio.on = true; air.clear(); radio.update(dt, x, y, air); radio.route(null); lineT += dt; for (e in air) if (e is PatrolRadio.Ev.Say) { line = e; lineT = 0f }
            run?.let { r -> r.update(dt, x, y, h, v, ev); r.auto?.let { a -> x = a.x; y = a.y; h = a.h; v = 0f }; if (patient > 0f) { patient -= dt; r.waiting = patient > 0f }; if (r.over) { gone = r; run = null } } ?: gone?.update(dt, x, y, h, v, ev); for (e in ev) if (e is Pursuit.Ev.Say) say(e.who, e.text); ev.clear()
            atT -= dt; if (atT <= 0f) { atT = 0.12f; CrewWire.places(post, crews.own, now(), listOfNotNull(run?.boat?.let { floatArrayOf(1f, it.x, it.y, it.heading, it.surge) }, gone?.boat?.let { floatArrayOf(2f, it.x, it.y, it.heading, it.surge) })) }
            if (words.size() > 0) { post.event(CrewWire.topic(crews.own, "ev"), words.toByteArray()); words.reset() }
            stT -= dt; if (stT <= 0f) { stT = 0.38f; seq = (seq + 1) and 0x7fff; bytes = max(bytes, CrewWire.state(post, crews.own, seq, build, CrewState(run, gone, null, null, gut).also { s -> line?.let { s.lineWho = it.who; s.lineText = it.text; s.lineOf = it.incident; s.lineAge = (lineT * 1000).toInt() }; s.siren = siren; s.canBoard = run?.canBoard(v) == true; s.hint = run?.hint(v) ?: ""; s.hull = hull; s.boarder = boarder; lamp?.let { s.lampYaw = it[0]; s.lampPitch = it[1] } })) }
        }
        if (crew.isNotEmpty()) { armT -= dt; if (armT <= 0f) { armT = 0.11f; val g = gun; post.cast("arm", Post.build { writeByte((g ?: Arm.PISTOL).ordinal); writeByte((if (g == null) 0f else up * 255f).toInt()); writeFloat(yaw); writeFloat(0f); writeFloat(-1f); writeFloat(0f); writeInt(fit); writeByte(lit) }) }
 }
        if (crew.isNotEmpty()) { bodyT -= dt; if (bodyT <= 0f) { bodyT = 0.1f; body?.let { post.cast("b!body", it.pack()) } } }
    }
    var bytes = 0; private set
    fun stop() { crews.leave(); net.stop() }
}
