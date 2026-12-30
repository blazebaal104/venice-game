// What the owner of a boat has fitted to it, on everybody's screen: his launch's engine, equipment and hull, the lights under it and round it. Aboard a friend's boat it is his that you
// see, not yours. Kept in the room (core/Others, "kit"), told anew when something changes.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.Others

object OwnerKit {
    /** the police launch's three ladders 0..5; the lights under the hull (0..1 each, null none); a beam at the bow, the navigation lights' glow, the deck strip */
    class Kit(val engine: Int, val gear: Int, val hull: Int, val led: FloatArray?, val spot: Boolean, val nav: Boolean, val strip: Boolean) {
        fun write() = ByteArray(7).also { it[0] = engine.toByte(); it[1] = gear.toByte(); it[2] = hull.toByte(); it[3] = ((if (led != null) 1 else 0) or (if (spot) 2 else 0) or (if (nav) 4 else 0) or (if (strip) 8 else 0)).toByte(); if (led != null) for (i in 0..2) it[4 + i] = (led[i] * 255f).toInt().coerceIn(0, 255).toByte() }
        companion object { fun read(b: ByteArray): Kit? = if (b.size < 7) null else { val f = b[3].toInt(); Kit(b[0].toInt().coerceIn(0, 5), b[1].toInt().coerceIn(0, 5), b[2].toInt().coerceIn(0, 5), if (f and 1 != 0) FloatArray(3) { (b[4 + it].toInt() and 255) / 255f } else null, f and 2 != 0, f and 4 != 0, f and 8 != 0) } } }
    @Volatile private var own = Kit(0, 0, 0, null, false, false, false); private val read = java.util.concurrent.ConcurrentHashMap<Int, Pair<ByteArray, Kit?>>()
    /** a player's (his number), null: not told yet, or an older game */ fun of(who: Int): Kit? { val b = Others.all("kit")[who] ?: return null; val q = read[who]; if (q != null && q.first === b) return q.second; val k = Kit.read(b); read[who] = b to k; return k }
    /** the one of the boat you are on */ val mine: Kit get() = if (CrewRun.riding) of(CrewRun.driverWho) ?: PLAIN else own
    private val PLAIN = Kit(0, 0, 0, null, false, false, false); private var told: ByteArray? = null
    /** your own, now and then: what your garage and your job say */
    fun tell(led: FloatArray?, spot: Boolean, nav: Boolean, strip: Boolean) { val d = JobBook.POLICE; val k = Kit(JobBook.lv(d, 0), JobBook.lv(d, 1), JobBook.lv(d, 2), led, spot, nav, strip); own = k; val b = k.write(); if (told?.contentEquals(b) != true || !Others.together) told = b; Others.keep("kit", b) }
}
