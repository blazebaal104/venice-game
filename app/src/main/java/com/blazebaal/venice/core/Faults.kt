// Parts of a frame that may fail without taking the rest with them. A part that throws is left out for a moment and tried again, longer each time it fails anew; it used to be
// shut for good, and with it everything of the police that had to do with other people (31 Dec 2026: no helicopter, no robbery, nobody aboard until the game was opened again).
// Pure; tested in FixTests.
package com.blazebaal.venice.core

class Faults(private val now: () -> Double = { System.nanoTime() / 1e9 }, private val tell: (String, Throwable) -> Unit) {
    private class S { var until = 0.0; var n = 0; var since = 0.0 }
    private val l = HashMap<String, S>()
    fun may(what: String): Boolean { val s = l[what] ?: return true; return now() >= s.until }
    fun well(what: String) { val s = l[what] ?: return; if (now() - s.since > 20.0) l.remove(what) }
    fun bad(what: String, e: Throwable) { val s = l.getOrPut(what) { S() }; val t = now(); s.n++; s.since = t; s.until = t + if (s.n <= 3) 0.0 else minOf(8.0, 0.25 * (1 shl minOf(6, s.n - 3))); if (s.n == 1 || s.n == 20) tell(what, e) }
}
