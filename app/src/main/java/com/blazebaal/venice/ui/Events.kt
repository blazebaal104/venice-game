// Short coloured texts that tell you what is happening ("PLANATA", "SCIA BASSA", "URTO", "RETROMARCIA"...):
// posted from the GL thread, drawn by the HUD. The boat's own words stand big in the middle, high up: a new one replaces
// the one showing (the old one lifts away while the new one pops in from small to big). What somebody SAYS is another
// thing: on the left under the map (ui/Notice), one voice after the other. Each key has its own cooldown so the same
// message does not spam. The `sub` description is drawn only for a voice (who speaks).
package com.blazebaal.venice.ui

object Events {
    /** [speech]: a line someone says (a passenger): white, sentence case, the speech emoji beside it and who says it
     *  over it in small letters, wrapped to two lines if it is long */
    class E(val text: String, val color: Int, val sub: String, val t0: Long, val life: Long = LIFE_MS, val speech: Boolean = false)
    const val LIFE_MS = 1900L
    const val OUT_MS = 170L
    /** what is on show in one place, and what it is replacing (it started leaving at outT0) */
    private class Place { var cur: E? = null; var out: E? = null; var outT0 = 0L }
    /** the boat's own words, big, in the middle; what somebody says, under the map */
    private val word = Place(); private val voice = Place(); /** who has to wait for the voice before */ private val waiting = ArrayList<E>()
    /** someone is speaking on the screen now */
    val talking: Boolean get() = voice.cur?.let { System.currentTimeMillis() - it.t0 < it.life } == true
    /** whoever wants to hear what is posted (jobs/CrewLink, for those aboard) */ @Volatile var ear: ((String, Int, String, Long, Boolean) -> Unit)? = null
    private val last = HashMap<String, Long>()

    // colours by meaning
    val INFO = Theme.TEXT
    val GOOD = Theme.YELLOW
    val WATER = android.graphics.Color.rgb(140, 212, 255)      // light blue: what the water/hull is doing
    val WARN = android.graphics.Color.rgb(255, 150, 60)
    val BAD = Theme.RED

    fun post(text: String, color: Int, sub: String = "", key: String = text, cooldownMs: Long = 3000L, life: Long = LIFE_MS, speech: Boolean = false) {
        ear?.invoke(text, color, sub, life, speech)
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (now - (last[key] ?: 0L) < cooldownMs) return
            last[key] = now
            val p = if (speech) voice else word; val cur = p.cur; val e = E(text, color, sub, now, life, speech)
            if (cur != null && now - cur.t0 < cur.life) {
                if (cur.text == text) { p.cur = E(text, color, sub, cur.t0.coerceAtLeast(now - 250), life, speech); return }
                // a voice is let finish; a word of the boat's takes the place of the one before at once
                if (speech && now - cur.t0 < cur.life * 0.85f) { if (waiting.none { it.text == text }) { if (waiting.size >= 4) waiting.removeAt(0); waiting.add(e) }; return }
                p.out = cur; p.outT0 = now
            }
            p.cur = e
        }
    }

    /** (current, outgoing, outT0) as they should be drawn now: the voice's ([speech]) or the boat's words */
    fun snapshot(now: Long, speech: Boolean): Triple<E?, E?, Long> = synchronized(this) {
        val p = if (speech) voice else word
        if (p.cur != null && now - p.cur!!.t0 > p.cur!!.life) p.cur = null
        if (speech && p.cur == null && waiting.isNotEmpty()) { waiting.removeAll { now - it.t0 > 9000L }; if (waiting.isNotEmpty()) { val n = waiting.removeAt(0); p.cur = E(n.text, n.color, n.sub, now, n.life, n.speech) } }
        if (p.out != null && now - p.outT0 > OUT_MS) p.out = null
        Triple(p.cur, p.out, p.outT0)
    }
}
