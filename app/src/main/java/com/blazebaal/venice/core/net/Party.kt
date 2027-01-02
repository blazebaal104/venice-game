// Who is in my boat with me, whatever boat it is: a friend's own one (core/net/Rides) or the police's launch (core/net/Crews). For everything that is between
// those in one boat: voices, names over the heads, looking at each other. The answers are got ready once a frame by Wire.frame and may be asked from any thread.
//   ids are the players' own numbers (Post.number), the same after a cut link; the room's seat number (the boats' id) is Wire.of(id)?.seat.
package com.blazebaal.venice.core.net

import java.util.concurrent.ConcurrentHashMap

object Party {
    data class Member(val id: Int, val name: String, val driver: Boolean)

    /** I'm in a boat with at least one other person */ val aboard: Boolean get() = now.isNotEmpty()
    /** the OTHER people in my boat; never the same list changed, always a new one */ fun members(): List<Member> = now
    /** where his head (between the eyes) is now, in the world. False: he isn't seen (gone, not loaded yet): [out] is left as it was */
    fun head(id: Int, out: FloatArray): Boolean { val h = heads[id] ?: return false; synchronized(h) { if (System.nanoTime() - h.at > 500_000_000L) return false; for (i in 0..2) out[i] = h.p[i] }; return true }

    /** a packet of my voice, 1000 bytes at most, for those in my boat and nobody else: the room looks who they are. Never waits; dropped when there is nobody */
    fun sendVoice(data: ByteArray, len: Int) { if (len in 1..VOICE_MAX && len <= data.size && aboard) Wire.voice(data, len) }
    /** (who, his packet): called on the network's thread, so take it and go */ @Volatile var onVoice: ((Int, ByteArray) -> Unit)? = null
    const val VOICE_MAX = 1000

    // ---- whoever draws the people says where their heads are; the net brings the voices
    private class Head { val p = FloatArray(3); var at = 0L }
    private val heads = ConcurrentHashMap<Int, Head>(); @Volatile private var now: List<Member> = emptyList()
    fun sees(id: Int, x: Float, y: Float, z: Float) { if (!(x + y + z).isFinite()) return; val h = heads.getOrPut(id) { Head() }; synchronized(h) { h.p[0] = x; h.p[1] = y; h.p[2] = z; h.at = System.nanoTime() } }
    internal fun heard(b: ByteArray) { if (b.size < 6) return; val who = java.nio.ByteBuffer.wrap(b, 1, 4).int; if (who != Wire.me) try { onVoice?.invoke(who, b.copyOfRange(5, b.size)) } catch (e: Exception) { } }
    /** once a frame */
    internal fun frame(post: Post) { val l = together(post, post.me).map { (w, d) -> Member(w, Wire.of(w)?.name ?: "", d) }.sortedBy { it.id }; if (l != now) { now = l; heads.keys.retainAll { k -> l.any { it.id == k } } } }

    /** everybody in the boat of [who] but himself, and whether he has the wheel. The same rule as room.js PostRoom.mates, which decides who hears whom: keep in step.
     *    host/<host> (his boat takes people), host/<host>/<place> (its owner sits there)      crew/<id>, crew/<id>/<seat> (Contract.Crew) */
    fun together(post: Post, who: Int): List<Pair<Int, Boolean>> {
        val boats = HashMap<String, MutableList<Pair<Int, Boolean>>>(); var mine: String? = null
        for (p in BOATS) for (s in post.under(p)) { val r = s.topic.substring(p.length); val i = r.indexOf('/'); if (i >= 0 && r.substring(i + 1) in NOT) continue
            val b = p + (if (i < 0) r else r.substring(0, i)); boats.getOrPut(b) { ArrayList() }.add(s.owner to (i < 0)); if (s.owner == who && (i >= 0 || mine == null)) mine = b }
        return boats[mine ?: return emptyList()]!!.filter { it.first != who }.distinctBy { it.first }
    }
    internal val BOATS = listOf("crew/", "host/"); /** under a boat, but no place in it */ internal val NOT = setOf("at")
}
