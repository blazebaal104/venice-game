// The one place where what happens in the stations, on the duty board and at an event goes to the other players and comes from them. Behind it is a room's
// message channel (core/net) or nothing at all: alone, everything still works, only nobody hears it. Messages are short; [keep] leaves the last one of a topic
// with the room, for whoever comes later, until its sender goes. No Android, no GL.
package com.blazebaal.venice.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

object Others {
    interface Link {
        /** this player's number in the room, 0: not in one */ val me: Int
        /** everybody in the room now, me too */ val here: Set<Int>
        fun send(topic: String, data: ByteArray)
        fun cast(topic: String, data: ByteArray) = send(topic, data)
        fun keep(topic: String, data: ByteArray?)
    }
    object Alone : Link { override val me = 0; override val here: Set<Int> = emptySet(); override fun send(topic: String, data: ByteArray) {}; override fun keep(topic: String, data: ByteArray?) {} }
    @Volatile var link: Link = Alone; private set
    /** a new room, or none: what was kept is told again there, what was heard is forgotten */
    fun join(l: Link) { if (l === link) return; link = l; heard.clear(); last.clear(); kept.forEach { (t, d) -> l.keep(t, d) }; again++ }
    /** goes up with every new room: whoever sends little and often starts over */ @Volatile var again = 0; private set
    val me get() = link.me
    val together get() = link.me != 0 && link.here.size > 1

    private class In(val from: Int, val topic: String, val data: ByteArray)
    private val heard = ConcurrentLinkedQueue<In>(); private val kept = ConcurrentHashMap<String, ByteArray>(); private val last = ConcurrentHashMap<String, ConcurrentHashMap<Int, ByteArray>>()
    private val ears = ConcurrentHashMap<String, (Int, ByteArray) -> Unit>(); private val gone = ArrayList<(Int) -> Unit>(); private var were: Set<Int> = emptySet()
    fun on(topic: String, f: (Int, ByteArray) -> Unit) { ears[topic] = f }
    fun left(f: (Int) -> Unit) { synchronized(gone) { gone.add(f) } }
    fun send(topic: String, data: ByteArray) = link.send(topic, data)
    /** many times a second, lost if it is lost */ fun cast(topic: String, data: ByteArray) = link.cast(topic, data)
    fun keep(topic: String, data: ByteArray?) { val was = if (data == null) kept.remove(topic) else kept.put(topic, data); if (data == null && was != null || data != null && (was == null || !was.contentEquals(data))) link.keep(topic, data) }
    /** what the others keep under [topic], by player */
    fun all(topic: String): Map<Int, ByteArray> { val h = link.here; return last[topic]?.filterKeys { it in h && it != link.me } ?: emptyMap() }
    /** any thread: something came in from the room; empty [data]: taken back */
    fun hear(from: Int, topic: String, data: ByteArray, keptOne: Boolean) { if (keptOne) last.getOrPut(topic) { ConcurrentHashMap() }.let { if (data.isEmpty()) it.remove(from) else it[from] = data }; if (heard.size < 4000) heard.add(In(from, topic, data)) }
    /** GL thread, once a frame: hands out what came in, in order */
    fun pump() {
        var n = 0; while (n++ < 400) { val m = heard.poll() ?: break; if (m.from != link.me) try { ears[m.topic]?.invoke(m.from, m.data) } catch (_: Exception) { /* a broken message from another version is nobody's crash */ } }
        val h = link.here; if (h != were) { val out = were - h; were = h; for (id in out) { last.values.forEach { it.remove(id) }; synchronized(gone) { gone.toList() }.forEach { it(id) } } }
    }
}

/** what a player is doing just now, as the others' maps show it */
class Doing(val what: What, /** the desk or seat he has in a station, "" none */ val role: String = "", /** in a station, and in which: "" outside */ val station: String = "", /** a police shift: on it with a siren */ val hot: Boolean = false) {
    enum class What(val label: String) { FREE("In giro"), POLICE("Polizia"), TAXI("Taxi"), CARGO("Trasporto merci"), AMBULANCE("Idroambulanza"), FISHING("Pesca"), FERRY("Traghetto") }
    fun pack() = "${what.ordinal}\u001f$role\u001f$station\u001f${if (hot) 1 else 0}".toByteArray()
    companion object {
        fun of(b: ByteArray): Doing { val p = String(b).split('\u001f'); return Doing(What.values().getOrElse(p.getOrNull(0)?.toIntOrNull() ?: 0) { What.FREE }, (p.getOrNull(1) ?: "").take(20), (p.getOrNull(2) ?: "").take(20), p.getOrNull(3) == "1") }
        fun job(id: String?) = when (id) { "polizia" -> What.POLICE; "taxi" -> What.TAXI; "merci" -> What.CARGO; "ambulanza" -> What.AMBULANCE; "pesca" -> What.FISHING; "traghetto" -> What.FERRY; else -> What.FREE }
    }
}
