package com.blazebaal.venice

/** The editor's stand-in for the game's benchmark counters (off: the shared GL helpers just skip them). */
object Bench {
    @JvmField var count = false
    @JvmField var draws = 0
    @JvmField var tris = 0L
    @JvmField var verts = 0L
    @JvmField var uploads = 0
    @JvmField var cat = 0
    @JvmField val byName = HashMap<String, Long>()
    @JvmField val catDraws = IntArray(16)
    @JvmField val catVerts = LongArray(16)
    fun cat(c: Int) { cat = c }
    fun on(pass: String) = true
}
