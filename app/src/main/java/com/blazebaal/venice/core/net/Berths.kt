// A berth at a station for every officer: which one is yours is decided by the room (one topic each, the first to ask has it), so two who
// start in the same second never lie in the same water; it is free again when you have gone, or when your line is dead. Pure.
//   berth/<site>/<n>      who lies there, or is about to
package com.blazebaal.venice.core.net

class Berths(private val post: Post, private val now: () -> Double) {
    class Spot(val site: Int, val n: Int)
    @Volatile var mine: Spot? = null; private set
    private var turn = 0; private var since = 0.0; private var left: (() -> Unit)? = null
    private fun topic(s: Int, n: Int) = "berth/$s/$n"
    /** who has it, 0 nobody */ fun holder(s: Int, n: Int) = post.get(topic(s, n))?.owner ?: 0
    fun held(s: Int, n: Int) = holder(s, n).let { it != 0 && it != post.me }
    /** the first of [order] that nobody has and nothing lies in ([blocked]); [done] gets it, null when none was to be had. A room that doesn't answer: the first that looks free */
    fun want(site: Int, order: List<Int>, blocked: (Int) -> Boolean, done: (Spot?) -> Unit) {
        val my = ++turn; since = now(); val l = order.filter { !held(site, it) && !blocked(it) }; var over = false
        fun end(s: Spot?) { if (over || my != turn) return; over = true; left = null; if (s != null) { val m = mine; if (m != null && (m.site != s.site || m.n != s.n)) post.drop(topic(m.site, m.n)); mine = s }; done(s) }
        left = { end(l.firstOrNull { !held(site, it) }?.let { Spot(site, it) }) }
        fun go(i: Int) { val n = l.getOrNull(i) ?: return end(null); if (holder(site, n) == post.me) return end(Spot(site, n)); post.claim(topic(site, n), ttl = GONE_S) { ok -> if (over || my != turn) { if (ok && mine?.let { it.site == site && it.n == n } != true) post.drop(topic(site, n)) } else if (ok) end(Spot(site, n)) else go(i + 1) } }
        go(0)
    }
    fun drop() { turn++; left = null; mine?.let { post.drop(topic(it.site, it.n)) }; mine = null }
    fun tick() { if (left != null && now() - since > WAIT_MS) left?.invoke() }
    companion object { const val GONE_S = 3; const val WAIT_MS = 2500.0 }
}
