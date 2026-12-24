// The commander's briefing (core/Muster): asked for by one, heard by every officer in that station together; afterwards everybody has a zone, and
// what is done well in it is worth a tenth more until the shift ends. And the locker room: a colleague's open locker is open for you too.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.core.net.Wire
import com.blazebaal.venice.ui.Events

object Briefing {
    @Volatile var now: Muster? = null; private set; private var said = -1; private var wired = false
    /** yours until the end of the shift */ @Volatile var zone: Muster.Zone? = null; private set
    private val open = HashMap<Int, Long>()
    private fun wire() { if (wired) return; wired = true
        Others.on("brief") { _, b -> val p = String(b).split('#', limit = 2); if (p.size == 2 && StationVisit.inside && p[0] == StationVisit.id) Muster.read(p[1])?.let { if (now == null && Others.me in it.who) { now = it; said = -1 } } }
        Others.on("lock") { from, b -> if (String(b) == StationVisit.id + "1") open[from] = System.nanoTime() else open.remove(from) }; Others.left { open.remove(it) } }
    /** somebody else has the locker open in here */ val locker get() = open.values.any { System.nanoTime() - it < 60_000_000_000L }
    fun locker(o: Boolean) { wire(); Others.send("lock", (StationVisit.id + if (o) "1" else "0").toByteArray()) }
    fun call() { wire(); if (now != null) return; val here = (StationVisit.mates.all.map { it.who } + Others.me).distinct().take(8); val m = Muster(((System.nanoTime() / 1000) and 0xffffff).toInt(), here, Wire.now() + 600.0); now = m; said = -1; if (Others.together) Others.send("brief", "${StationVisit.id}#${m.write()}".toByteArray()) }
    /** once a frame inside a station; [say] one line of the commander's */
    fun tick(say: (String) -> Unit) { wire(); val m = now ?: return; val t = m.time(Wire.now()); val i = m.lines.indexOfLast { t >= it.at }; if (i > said) { said = i; say(m.lines[i].text) }
        if (t > m.length) { now = null; m.zone(Others.me)?.let { zone = it; Events.post("LA TUA ZONA", Events.INFO, "${it.name}: gli interventi qui valgono il 10% in più", cooldownMs = 0, life = 6000L) } } }
    /** what an event at ([x], [y]) is worth on top */ fun worth(x: Float, y: Float) = zone?.let { if (hypot(x - it.x, y - it.y) < Muster.R) 1f + Muster.BONUS else 1f } ?: 1f
    fun newDay() { zone = null; now = null }
    fun left() { now = null }
}
