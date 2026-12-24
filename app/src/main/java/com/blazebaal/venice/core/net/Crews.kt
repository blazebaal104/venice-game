// Several officers in one boat: asking to come aboard, yes or no, the seats (two never get the same one), getting off, and the wheel that
// goes to somebody aboard when whoever had it is gone. Pure: jobs/CrewRun moves the boats, the topics are Contract.kt's plus
//   ride/<who>        what one says to another: ASK, YES + the crew, NO (full or refused), BACK (I changed my mind)
package com.blazebaal.venice.core.net

import java.io.ByteArrayInputStream
import java.io.DataInputStream

class Crews(private val post: Post, private val now: () -> Double) {
    enum class State { ALONE, ASKED, SITTING, SEATED }
    sealed class Ev { class Asked(val who: Int) : Ev(); object Refused : Ev(); object Silence : Ev(); /** come aboard */ class Seat(val crew: Crew, val seat: Crew.Seat) : Ev(); /** yours is the wheel now */ class Wheel(val id: String) : Ev(); /** there is no boat any more */ object Over : Ev() }
    class Ask(val who: Int, val at: Double)
    var state = State.ALONE; private set; var to = 0; private set; private var since = 0.0
    /** the crew I sit in, and where; "" none */ var id = ""; private set; var seat: Crew.Seat? = null; private set
    /** the crew whose wheel I have, "" none yet */ var own = ""; private set
    val asks = ArrayList<Ask>(); private var lostT = 0f; private var wheel = false; private var wheelT = 0.0; private val ev = ArrayList<Ev>()
    private val stop = post.on("ride/" + Post.hex(post.me)) { m -> if (m.isEvent) hear(m) }
    fun crew(i: String = id): Crew? = post.get("crew/$i")?.let { Crew.read(it.data) }
    /** who sits where in a crew */ fun seats(i: String): Map<Crew.Seat, Int> { val o = HashMap<Crew.Seat, Int>(); for (s in SEATS) post.get(Crew.seat(i, s))?.let { o[s] = it.owner }; return o }
    fun free(i: String) = SEATS.size - seats(i).size
    private fun say(who: Int, what: Int, f: java.io.DataOutputStream.() -> Unit = {}) = post.event("ride/" + Post.hex(who), Post.build { writeByte(what); f() })

    fun ask(who: Int) { if (state != State.ALONE && state != State.ASKED) return; if (state == State.ASKED && to != who) say(to, BACK); state = State.ASKED; to = who; since = now(); say(who, ASK) }
    fun back() { if (state == State.ASKED) { say(to, BACK); state = State.ALONE } }
    /** [sign], [boat]: of the launch they come aboard */
    fun reply(a: Ask, yes: Boolean, sign: String, boat: String) {
        asks.remove(a); if (state == State.SEATED || !yes || own.isNotEmpty() && free(own) <= 0) { say(a.who, NO); return }
        if (own.isEmpty()) { own = Post.hex(post.me) + "-" + Integer.toHexString((now() / 1000).toLong().toInt() and 0xffff); post.set("crew/$own", Crew(own, post.me, sign, boat).write(), ttl = GONE_S) }; since = now(); val i = own; say(a.who, YES) { writeUTF(i) }
    }
    private fun hear(m: Mail) { try { DataInputStream(ByteArrayInputStream(m.data)).run { when (readUnsignedByte()) {
        ASK -> { asks.removeAll { it.who == m.who }; if (state == State.SEATED) say(m.who, NO) else { asks.add(Ask(m.who, now())); ev.add(Ev.Asked(m.who)) } }
        BACK -> asks.removeAll { it.who == m.who }
        NO -> if (state == State.ASKED && m.who == to) { state = State.ALONE; ev.add(Ev.Refused) }
        YES -> if (state == State.ASKED && m.who == to) { state = State.SITTING; since = now(); sit(readUTF(), 0) } } } } catch (e: Exception) { } }
    private fun sit(i: String, n: Int) {
        val s = SEATS.getOrNull(n) ?: run { state = State.ALONE; ev.add(Ev.Refused); return }
        post.claim(Crew.seat(i, s), ttl = GONE_S) { ok -> if (state != State.SITTING) { if (ok) post.drop(Crew.seat(i, s)) } else if (ok) { id = i; seat = s; state = State.SEATED; lostT = 0f; own = ""; for (a in asks) say(a.who, NO); asks.clear(); crew(i)?.let { ev.add(Ev.Seat(it, s)) } ?: over() } else sit(i, n + 1) }
    }
    private fun over() { seat?.let { post.drop(Crew.seat(id, it)) }; id = ""; seat = null; state = State.ALONE; ev.add(Ev.Over) }
    /** off the boat, or off the wheel for good (the end of the shift): whoever is aboard may take it */
    fun leave() { when (state) { State.SEATED -> { seat?.let { post.drop(Crew.seat(id, it)) }; id = ""; seat = null; state = State.ALONE }; State.ASKED -> back(); State.SITTING -> state = State.ALONE; else -> { } }; if (own.isNotEmpty()) { post.drop("crew/$own"); own = "" }; for (a in asks) say(a.who, NO); asks.clear() }

    /** once a frame; [here]: that officer is in the room and on duty. What happened comes back, once */
    fun tick(dt: Float, here: (Int) -> Boolean): List<Ev> {
        val t = now(); asks.removeAll { t - it.at > ASK_S * 1000 || !here(it.who) }
        if (state == State.ASKED && (t - since > ASK_S * 1000 + 1500 || !here(to))) { state = State.ALONE; ev.add(Ev.Silence) }; if (state == State.SITTING && t - since > 6000) { state = State.ALONE; ev.add(Ev.Silence) }
        if (own.isNotEmpty()) { val c = crew(own); if (c != null && c.driver != post.me) own = "" else if (c != null && seats(own).isEmpty() && t - since > 20000 && asks.isEmpty()) { post.drop("crew/$own"); own = "" } }
        if (state == State.SEATED && post.ready) {
            val c = crew(); val gone = c == null || !here(c.driver); lostT = if (gone) lostT + dt else 0f
            // whoever had the wheel is gone: the one at the gun takes it, else the one at the radar
            val first = SEATS.firstOrNull { it in seats(id) } == seat; if (gone && lostT > (if (first) 2.5f else 5f) && !wheel && t - wheelT > 1500) { wheel = true; wheelT = t; val i = id; val s = seat; val old = post.get("crew/$i")
                post.set("crew/$i", Crew(i, post.me, c?.sign ?: "", c?.boat ?: "").write(), expect = old?.rev ?: Post.NONE, ttl = GONE_S) { ok -> wheel = false; if (ok && state == State.SEATED && id == i) { s?.let { post.drop(Crew.seat(i, it)) }; id = ""; seat = null; state = State.ALONE; own = i; since = now(); ev.add(Ev.Wheel(i)) } } }
            if (gone && lostT > 25f) over()
        }
        if (ev.isEmpty()) return emptyList(); val l = ev.toList(); ev.clear(); return l
    }
    companion object { const val ASK = 0; const val YES = 1; const val NO = 2; const val BACK = 3; const val ASK_S = 25; const val GONE_S = 6; val SEATS = listOf(Crew.Seat.GUNNER, Crew.Seat.RADAR) }
}
