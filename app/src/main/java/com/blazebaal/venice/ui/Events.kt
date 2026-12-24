// Short coloured texts that tell you what is happening ("PLANATA", "SCIA BASSA", "URTO", "RETROMARCIA"...):
// posted from the GL thread, drawn by the HUD. Only ONE text is ever on screen, in one place (ui/Notice, on the
// left under the map); the next waits until a voice has finished. Each key has its own cooldown so the same
// message does not spam. The `sub` description stands small under it (over it, who speaks).
package com.blazebaal.venice.ui

object Events {
    /** [speech]: a line someone says (a passenger): white, sentence case, the speech emoji beside it and who says it
     *  over it in small letters, wrapped to two lines if it is long */
    class E(val text: String, val color: Int, val sub: String, val t0: Long, val life: Long = LIFE_MS, val speech: Boolean = false)
    const val LIFE_MS = 1900L
    const val OUT_MS = 170L
    private var current: E? = null; /** what came while somebody was speaking */ private val waiting = ArrayList<E>()
    /** someone is speaking on the screen now */
    val talking: Boolean get() = current?.let { it.speech && System.currentTimeMillis() - it.t0 < it.life } == true
    /** the text being replaced, and when it started leaving */
    private var outgoing: E? = null; private var outT0 = 0L
    private val last = HashMap<String, Long>()

    // colours by meaning
    val INFO = Theme.TEXT
    val GOOD = Theme.YELLOW
    val WATER = android.graphics.Color.rgb(140, 212, 255)      // light blue: what the water/hull is doing
    val WARN = android.graphics.Color.rgb(255, 150, 60)
    val BAD = Theme.RED

    fun post(text: String, color: Int, sub: String = "", key: String = text, cooldownMs: Long = 3000L, life: Long = LIFE_MS, speech: Boolean = false) {
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (now - (last[key] ?: 0L) < cooldownMs) return
            last[key] = now
            val cur = current
            if (cur != null && now - cur.t0 < cur.life) {
                // somebody is speaking, or it has only just come: this one waits. What only tells how the hull goes doesn't, it is old news by then
                val idle = color == WATER || color == INFO && !speech; if (cur.text != text && (cur.speech && now - cur.t0 < cur.life * 0.85f || now - cur.t0 < 900L)) { if (!idle && waiting.none { it.text == text }) { if (waiting.size >= 4) waiting.removeAt(waiting.indexOfFirst { !it.speech }.coerceAtLeast(0)); waiting.add(E(text, color, sub, now, life, speech)) }; return }
                if (cur.text == text) { current = E(text, color, sub, cur.t0.coerceAtLeast(now - 250), life, speech); return }
                outgoing = cur; outT0 = now
            }
            current = E(text, color, sub, now, life, speech)
        }
    }

    /** (current, outgoing, outT0) as they should be drawn now */
    fun snapshot(now: Long): Triple<E?, E?, Long> = synchronized(this) {
        if (current != null && now - current!!.t0 > current!!.life) current = null
        if (current == null && waiting.isNotEmpty()) { waiting.removeAll { now - it.t0 > 9000L }; if (waiting.isNotEmpty()) { val n = waiting.removeAt(0); current = E(n.text, n.color, n.sub, now, n.life, n.speech) } }
        if (outgoing != null && now - outT0 > OUT_MS) outgoing = null
        Triple(current, outgoing, outT0)
    }
}
