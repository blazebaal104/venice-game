// The room's post: messages that arrive, once, and in the same order for everybody, and a shelf of entries everybody sees the same.
//  - event(topic, data)          something happened: to everybody here (you too), in the room's order; one who was cut off gets what he missed
//  - set(topic, data, expect)    an entry on the shelf; whoever comes later finds it. [expect]: only if it is still the revision you saw
//                                (0: only if there is none yet), so of two who take the same seat at once one is told no
//  - ttl                         an entry that goes with who set it: so many seconds after he is gone (0: it stays while anybody is here)
//  - cast(topic, data)           many times a second, never kept, never repeated: where something moving is now
// The rules are PostRoom's here (alone on the phone, and in the tests) and tools/play/room.js's in the online rooms: keep them in step.
// Everything is told to the listeners by [Post.pump], on the thread that calls it (the game's), never on the network's.
package com.blazebaal.venice.core.net

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.concurrent.ConcurrentLinkedQueue

/** what a listener hears. [who]: the player who sent it (Post.me, not the room's seat number), 0 the room itself; [rev] the entry's revision */
class Mail(val op: Int, val topic: String, val data: ByteArray, val who: Int, val rev: Int) {
    val isEvent get() = op == Post.EVENT; val isSet get() = op == Post.SET; val isGone get() = op == Post.DEL; val isCast get() = op == Post.CAST
}
class Shelf(val topic: String, val data: ByteArray, val rev: Int, /** who set it last */ val owner: Int, val ttl: Int)

class Post(/** proves it is you again after the link was cut */ val secret: Long = java.security.SecureRandom().nextLong()) {
    companion object {
        const val EVENT = 1; const val SET = 2; const val DEL = 3; const val CAST = 4
        const val ANY = -1; const val NONE = 0; const val TOPIC = 60; const val DATA = 3000
        // wire, after the first byte (Protocol): see each function
        const val POST = 8; const val MAIL = 21; const val CASTED = 22; const val ACK = 23; const val ALL = 24
        /** the public number of a player, from his secret: never 0 */
        fun number(secret: Long): Int { var h = -0x7ee3623b; for (i in 0 until 8) { h = h xor ((secret ushr (56 - i * 8)) and 255).toInt(); h *= 0x01000193 }; return if (h == 0) 1 else h }
        fun hex(who: Int): String = Integer.toHexString(who)
        internal inline fun build(f: DataOutputStream.() -> Unit): ByteArray { val b = ByteArrayOutputStream(64); DataOutputStream(b).f(); return b.toByteArray() }
    }
    val me = number(secret)
    /** which room (its life) and up to where we have heard it: told in the HELLO */
    @Volatile var epoch = 0; private set
    @Volatile var heard = 0; private set
    /** true while the shelf is this room's */
    @Volatile var ready = false; private set

    private class Sent(val n: Int, val bytes: ByteArray, val done: ((Boolean) -> Unit)?)
    private val lock = Any(); private var n = 0; private val pending = LinkedHashMap<Int, Sent>(); private var link: ((ByteArray) -> Unit)? = null
    private val inbox = ConcurrentLinkedQueue<ByteArray>()
    private val shelf = LinkedHashMap<String, Shelf>(); private val mine = HashMap<String, Pair<ByteArray, Int>>(); private var filling: LinkedHashMap<String, Shelf>? = null
    private class Ear(val prefix: String, val f: (Mail) -> Unit)
    private var ears = emptyList<Ear>()
    private val local = ArrayList<() -> Unit>()

    // ---- what the game calls (its own thread)
    /** hears everything whose topic starts with [prefix]; entries already on the shelf are told at once. Returns how to stop */
    fun on(prefix: String, f: (Mail) -> Unit): () -> Unit { val e = Ear(prefix, f); ears = ears + e; for (s in shelf.values.toList()) if (s.topic.startsWith(prefix)) f(Mail(SET, s.topic, s.data, s.owner, s.rev)); return { ears = ears - e } }
    fun get(topic: String): Shelf? = shelf[topic]
    fun under(prefix: String): List<Shelf> = shelf.values.filter { it.topic.startsWith(prefix) }
    fun event(topic: String, data: ByteArray = ByteArray(0), done: ((Boolean) -> Unit)? = null) = send(EVENT, topic, data, ANY, 0, done)
    fun set(topic: String, data: ByteArray, expect: Int = ANY, ttl: Int = 0, done: ((Boolean) -> Unit)? = null) = send(SET, topic, data, expect, ttl, done)
    /** yours if nobody has it: [done] says whether you got it */
    fun claim(topic: String, data: ByteArray = ByteArray(0), ttl: Int = 2, done: ((Boolean) -> Unit)? = null) = send(SET, topic, data, NONE, ttl, done)
    fun drop(topic: String, expect: Int = ANY, done: ((Boolean) -> Unit)? = null) { mine.remove(topic); send(DEL, topic, ByteArray(0), expect, 0, done) }
    fun owns(topic: String) = shelf[topic]?.owner == me
    fun cast(topic: String, data: ByteArray) { val l = synchronized(lock) { link } ?: return; l(build { writeByte(POST); writeByte(CAST); writeInt(0); writeUTF(topic); write(data) }) }

    private fun send(op: Int, topic: String, data: ByteArray, expect: Int, ttl: Int, done: ((Boolean) -> Unit)?) {
        require(topic.length in 1..TOPIC && data.size <= DATA) { "post: $topic, ${data.size} bytes" }
        if (op == SET && ttl > 0) mine[topic] = data to ttl
        val l: ((ByteArray) -> Unit)?; val b: ByteArray
        synchronized(lock) { n++; b = build { writeByte(POST); writeByte(op); writeInt(n); writeUTF(topic); if (op != EVENT) writeInt(expect); if (op == SET) writeShort(ttl); write(data) }; pending[n] = Sent(n, b, done); l = link }
        l?.invoke(b)
    }
    /** tells the listeners what came since; every frame */
    fun pump() {
        pumped = System.nanoTime()
        while (true) { val b = inbox.poll() ?: break; try { take(DataInputStream(ByteArrayInputStream(b))) } catch (e: java.io.IOException) { } }
    }
    @Volatile private var pumped = 0L
    /** nobody has looked at the post for a while: the phone is asleep, or the game is in the background */
    val asleep get() = pumped != 0L && System.nanoTime() - pumped > 12_000_000_000L
    private fun tell(m: Mail) { for (e in ears) if (m.topic.startsWith(e.prefix)) e.f(m) }

    // ---- the link (any thread)
    /** a link to a room, made right after its HELLO; what was not answered yet is sent again once the shelf is here */
    fun linked(send: ((ByteArray) -> Unit)?) { synchronized(lock) { link = null; up = send }; if (send == null) ready = false }
    private var up: ((ByteArray) -> Unit)? = null
    /** a message whose first byte is MAIL, CASTED, ACK or ALL */
    fun receive(b: ByteArray) { inbox.add(b) }

    private fun DataInputStream.rest(): ByteArray { val b = ByteArray(available()); readFully(b); return b }
    private fun take(d: DataInputStream) {
        when (d.readUnsignedByte()) {
            ALL -> all(d)
            // op, sequence, who, ttl, topic, data
            MAIL -> { val op = d.readUnsignedByte(); val seq = d.readInt(); val who = d.readInt(); val ttl = d.readUnsignedShort(); val topic = d.readUTF(); val data = d.rest()
                if (seq <= heard) return; heard = seq
                if (op == SET) { shelf[topic] = Shelf(topic, data, seq, who, ttl); if (who != me) mine.remove(topic) } else if (op == DEL) { shelf.remove(topic) ?: return; mine.remove(topic) }
                tell(Mail(op, topic, data, who, seq)) }
            CASTED -> { val who = d.readInt(); val topic = d.readUTF(); tell(Mail(CAST, topic, d.rest(), who, 0)) }
            ACK -> { val k = d.readInt(); val ok = d.readUnsignedByte() == 1; val s = synchronized(lock) { pending.remove(k) } ?: return
                if (!ok && s.bytes[1].toInt() == SET) { val t = DataInputStream(ByteArrayInputStream(s.bytes, 6, s.bytes.size - 6)).readUTF(); if (shelf[t]?.owner != me) mine.remove(t) }
                s.done?.invoke(ok) }
        }
    }
    // epoch, sequence, first, last, how many, then topic, revision, owner, ttl, data each
    private fun all(d: DataInputStream) {
        val ep = d.readInt(); val seq = d.readInt(); if (d.readUnsignedByte() == 1) filling = LinkedHashMap(); val end = d.readUnsignedByte() == 1; val f = filling ?: return
        repeat(d.readUnsignedShort()) { val t = d.readUTF(); val rev = d.readInt(); val o = d.readInt(); val ttl = d.readUnsignedShort(); val b = ByteArray(d.readUnsignedShort()); d.readFully(b); f[t] = Shelf(t, b, rev, o, ttl) }
        if (!end) return
        filling = null; val fresh = ep != epoch; epoch = ep; heard = seq
        val old = LinkedHashMap(shelf); shelf.clear(); shelf.putAll(f); ready = true
        for (o in old.values) if (o.topic !in f) tell(Mail(DEL, o.topic, ByteArray(0), 0, 0))
        for (s in f.values) if (fresh || old[s.topic]?.rev != s.rev) tell(Mail(SET, s.topic, s.data, s.owner, s.rev))
        // what was on its way when the link went (the room knows which of it it had already); then what is yours and isn't there any more
        val l: List<Sent>; val send: ((ByteArray) -> Unit)?
        synchronized(lock) { link = up; send = up; l = pending.values.toList() }
        for (s in l) send?.invoke(s.bytes)
        for ((t, v) in mine.toList()) { val s = shelf[t]; if (s == null) { if (l.none { topicOf(it.bytes) == t }) send(SET, t, v.first, NONE, v.second, null) } else if (s.owner != me) mine.remove(t) }
    }
    private fun topicOf(b: ByteArray) = DataInputStream(ByteArrayInputStream(b, 6, b.size - 6)).readUTF()
    /** what the HELLO carries: secret, epoch, heard */
    fun hello(o: DataOutputStream) { o.writeLong(secret); o.writeInt(epoch); o.writeInt(heard) }
}

/** the rules of a room's post, one of them for everybody in it (tools/play/room.js has the same) */
class PostRoom(private val now: () -> Double, val epoch: Int = (System.nanoTime().toInt() or 1)) {
    companion object { const val ENTRIES = 400; const val MISSED = 200; const val KEEP_MS = 120_000.0 }
    private class Peer(val who: Int, val send: (ByteArray) -> Unit)
    private class Known { var last = 0; val answers = LinkedHashMap<Int, Boolean>(); var goneAt = -1.0 }
    private class Entry(var data: ByteArray, var rev: Int, var owner: Int, var ttl: Int)
    private var seq = 0; private val peers = HashMap<Int, Peer>(); private val known = HashMap<Int, Known>(); private val shelf = LinkedHashMap<String, Entry>()
    private val events = ArrayDeque<Pair<Int, ByteArray>>()
    val size get() = shelf.size

    fun join(id: Int, secret: Long, epoch: Int, heard: Int, send: (ByteArray) -> Unit) {
        val who = Post.number(secret); peers[id] = Peer(who, send); known.getOrPut(who) { Known() }.goneAt = -1.0
        // the events he missed, then the shelf in pieces (which brings him up to now: anything older after it would be taken for old news)
        if (epoch == this.epoch) for ((s, b) in events) if (s > heard) send(b)
        val l = shelf.entries.toList(); var i = 0; var first = true
        do {
            var bytes = 0; val part = ArrayList<Map.Entry<String, Entry>>(); while (i < l.size && (part.isEmpty() || bytes + l[i].value.data.size < 16000)) { bytes += l[i].value.data.size + 40; part.add(l[i]); i++ }
            val f = first; first = false
            send(Post.build { writeByte(Post.ALL); writeInt(this@PostRoom.epoch); writeInt(seq); writeByte(if (f) 1 else 0); writeByte(if (i >= l.size) 1 else 0); writeShort(part.size)
                for ((t, e) in part) { writeUTF(t); writeInt(e.rev); writeInt(e.owner); writeShort(e.ttl); writeShort(e.data.size); write(e.data) } })
        } while (i < l.size)
    }
    fun leave(id: Int) { val p = peers.remove(id) ?: return; if (peers.values.none { it.who == p.who }) known[p.who]?.goneAt = now() }

    fun message(id: Int, b: ByteArray) {
        val p = peers[id] ?: return; val d = DataInputStream(ByteArrayInputStream(b)); d.readByte(); val op = d.readUnsignedByte(); val n = d.readInt(); val topic = d.readUTF()
        if (topic.isEmpty() || topic.length > Post.TOPIC || b.size > Post.DATA + 300) return
        if (op == Post.CAST) { val data = ByteArray(d.available()); d.readFully(data); val m = Post.build { writeByte(Post.CASTED); writeInt(p.who); writeUTF(topic); write(data) }; for ((i, q) in peers) if (i != id) q.send(m); return }
        val k = known.getOrPut(p.who) { Known() }; fun ack(ok: Boolean) = p.send(Post.build { writeByte(Post.ACK); writeInt(n); writeByte(if (ok) 1 else 0) })
        if (n <= k.last) { ack(k.answers[n] ?: true); return }                       // sent again after a cut: it was done already
        k.last = n
        val expect = if (op != Post.EVENT) d.readInt() else Post.ANY; val ttl = if (op == Post.SET) d.readUnsignedShort() else 0; val data = ByteArray(d.available()); d.readFully(data)
        val cur = shelf[topic]; var ok = expect == Post.ANY || expect == (cur?.rev ?: 0)
        if (op == Post.SET && cur == null && shelf.size >= ENTRIES || op == Post.DEL && cur == null || op !in Post.EVENT..Post.DEL) ok = false
        if (ok) put(op, topic, data, p.who, ttl)
        k.answers[n] = ok; if (k.answers.size > 64) k.answers.remove(k.answers.keys.first())
        ack(ok)
    }
    private fun put(op: Int, topic: String, data: ByteArray, who: Int, ttl: Int) {
        seq++
        if (op == Post.SET) { val e = shelf[topic]; if (e == null) shelf[topic] = Entry(data, seq, who, ttl) else { e.data = data; e.rev = seq; e.owner = who; e.ttl = ttl } } else if (op == Post.DEL) shelf.remove(topic)
        val m = Post.build { writeByte(Post.MAIL); writeByte(op); writeInt(seq); writeInt(who); writeShort(ttl); writeUTF(topic); write(data) }
        if (op == Post.EVENT) { events.addLast(seq to m); if (events.size > MISSED) events.removeFirst() }
        for (q in peers.values) q.send(m)
    }
    /** a few times a second: the entries of those who are gone */
    fun tick() {
        val t = now(); var gone: ArrayList<String>? = null
        for ((topic, e) in shelf) if (e.ttl > 0) { val k = known[e.owner]; if (k == null || k.goneAt >= 0 && t - k.goneAt >= e.ttl * 1000.0) { if (gone == null) gone = ArrayList(); gone.add(topic) } }
        gone?.forEach { put(Post.DEL, it, ByteArray(0), 0, 0) }
        known.entries.removeAll { (_, k) -> k.goneAt >= 0 && t - k.goneAt > KEEP_MS }
    }
}
