// Who is in the room, for the lines "is here" and "has left": a link that is cut and made again a moment later is neither of the two. By name, since whoever comes back gets
// another seat. Pure; tested in FixTests.
package com.blazebaal.venice.core.net

class Presence(private val patience: Double = 9.0) {
    private val here = LinkedHashMap<String, Double>()      // name -> last seen (s)
    fun start(names: Collection<String>) { here.clear(); for (n in names) here[n] = Double.NaN }
    /** [say]: name, true he has come, false he has really gone */
    fun tick(names: Collection<String>, t: Double, say: (String, Boolean) -> Unit) {
        for (n in names) { if (n !in here) say(n, true); here[n] = t }
        val i = here.entries.iterator(); while (i.hasNext()) { val e = i.next(); if (e.value.isNaN()) e.setValue(t); if (t - e.value > patience) { i.remove(); say(e.key, false) } }
    }
}
