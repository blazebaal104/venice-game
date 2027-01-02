// What is left of your own boat: the sections of the starter's hull still on her, her windscreen. Blows and explosions take them, the yard puts them back. Only
// ever for the boat they belong to: in a job's boat (the police launch, a colleague's, the taxi, the gondola...) what flies about is a picture of a wreck, and
// your own boat is waiting at the pontoon as you left her. (The launch's explosion used to blow your own boat to bits, and the yard mended only the launch:
// after the shift there was an outboard, a wheel and nobody's hull.) Pure.
package com.blazebaal.venice.core

class HullParts {
    private var on = BooleanArray(0)
    /** every section is there */ var all = true; private set
    /** the windscreen is broken or gone: to be made again */ var glass = false
    fun made(n: Int) { on = BooleanArray(n) { true }; all = true }
    val size get() = on.size
    operator fun get(i: Int) = i in on.indices && on[i]
    /** a section comes off. [job]: this is a job's boat, hers stay on. True: it was there, and flies */
    fun off(i: Int, job: Boolean): Boolean { if (i !in on.indices) return false; if (job) return true; if (!on[i]) return false; on[i] = false; all = false; return true }
    /** the windscreen goes; true: yours did */
    fun smash(job: Boolean): Boolean { if (job) return false; glass = true; return true }
    fun mend() { on.fill(true); all = true }
    /** there is something of her to be seen */ val seen get() = on.isEmpty() || on.any { it }
    /** she lies in the water, nothing has happened to her just now, and there is no hull: that can't be, whatever brought it about. True: mended, and worth telling */
    fun check(wrecked: Boolean, job: Boolean): Boolean { if (wrecked || job || seen) return false; mend(); glass = true; return true }
}
