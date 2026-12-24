// Ties core/Others, through which the stations and the events talk, to the room's post (core/net/Wire): an event goes out as "b!<topic>", what is kept lies under
// "b/<topic>/<who>" until its owner has been gone for three seconds. And who is who: the boats go by their seat in the room, everything else by the player's own number.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.Others
import com.blazebaal.venice.core.net.NetSession
import com.blazebaal.venice.core.net.Post
import com.blazebaal.venice.core.net.Wire

object NetTie {
    @Volatile var names: Map<Int, String> = emptyMap(); private set
    private var seats: Map<Int, Int> = emptyMap(); private var wired = false; private var in_ = false; private var here: Set<Int> = emptySet()
    /** the player in seat [id]; a phone too old to say who it is: a number of its own */ fun who(id: Int) = seats[id] ?: (0x7000000 + id)
    fun seat(who: Int): Int = seats.entries.firstOrNull { it.value == who }?.key ?: -1
    private var looks: Map<Int, String> = emptyMap()
    /** how a player looks: as he made himself, in uniform when he is on a police shift */
    fun look(who: Int): String { val c = looks[seat(who)] ?: ""; val b = (if (c.isEmpty()) null else com.blazebaal.venice.core.Look.decode(c)) ?: com.blazebaal.venice.core.Look(preset = "mhp_bruce"); val d = Others.all("who")[who]?.let { com.blazebaal.venice.core.Doing.of(it) }
        return (if (d != null && (d.what == com.blazebaal.venice.core.Doing.What.POLICE || d.role.isNotEmpty())) com.blazebaal.venice.core.JobRules.uniforms["polizia"]?.on(b) ?: b else b).encode() }
    private object Link : Others.Link {
        override val me get() = Wire.me; override val here get() = NetTie.here
        override fun send(topic: String, data: ByteArray) { Wire.post.event("b!$topic", data) }
        override fun cast(topic: String, data: ByteArray) { Wire.post.cast("b!$topic", data) }
        override fun keep(topic: String, data: ByteArray?) { val t = "b/$topic/${Post.hex(Wire.me)}"; if (data == null || data.isEmpty()) Wire.post.drop(t) else Wire.post.set(t, data, ttl = 3) }
    }
    private var anew = false; private var nextNs = 0L
    private fun shelf(topic: String, d: ByteArray) { val p = topic.split('/'); if (p.size != 3) return; val w = try { Integer.parseUnsignedInt(p[2], 16) } catch (_: NumberFormatException) { 0 }; if (w != 0 && w != Wire.me) Others.hear(w, p[1], d, true) }
    /** GL thread, every frame, after the post has been read */
    fun refresh(n: NetSession?) {
        if (n == null || !Wire.shared) { if (in_) { in_ = false; names = emptyMap(); seats = emptyMap(); here = emptySet(); Others.join(Others.Alone) }; return }
        // (a few times a second is enough: it reads every card)
        val now = System.nanoTime(); if (in_ && now < nextNs) return; nextNs = now + 250_000_000L
        looks = n.looks; val l = Wire.others(); seats = l.associate { it.seat to it.who }; val m = HashMap<Int, String>(); for (c in l) m[c.who] = n.names[c.seat] ?: c.name; for ((id, nm) in n.names) if (id != n.myId && id !in seats) m[who(id)] = nm; names = m; here = m.keys + Wire.me
        if (!in_) { in_ = true; anew = true; Others.join(Link) }
        if (!wired) { wired = true
            Wire.post.on("b!") { m -> if (in_ && m.who != Wire.me) Others.hear(m.who, m.topic.substring(2), m.data, false) }
            Wire.post.on("b/") { m -> shelf(m.topic, if (m.isGone) ByteArray(0) else m.data) } }
        // a link made again: what lies there is read anew
        if (anew) { anew = false; for (q in Wire.post.under("b/")) shelf(q.topic, q.data) }
    }
}
