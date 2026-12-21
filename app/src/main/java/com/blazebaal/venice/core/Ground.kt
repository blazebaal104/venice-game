// Where a person's feet are: the height of what they stand on at (x, y). Venice's walkable surfaces are at three
// levels here: the fondamente and campi (CityMesher Z.GROUND, 1.1 m over the water), the decks of the wooden piers
// and pontoons (CityMesher's piers, 0.85) and the ACTV landing stages (their floating deck at 0.85, the gangway rising
// from it to 1.25 and down onto the quay). People used to walk at the quay's height everywhere, 25 cm over every
// pontoon and pier ("walking on air"). Pure logic: the taxi passengers and every job's people use it.
package com.blazebaal.venice.core

import kotlin.math.*

object Ground {
    const val QUAY = 1.1f
    const val DECK = 0.85f
    const val GANGWAY = 1.25f
    /** the ACTV stops (render: GameRenderer.loadStops) */
    @Volatile var stops: List<StopLayout.Stop> = emptyList()
    @Volatile var world: WorldMap? = null
    private val boxes = ArrayList<FloatArray>(); private val polys = ArrayList<FloatArray>()
    private var pierX = Float.NaN; private var pierY = Float.NaN

    /** the surface height at (x, y); [fallback] where nothing walkable is found (over open water: whatever it was) */
    fun at(x: Float, y: Float, fallback: Float = QUAY): Float {
        // a landing stage: its deck, its gangway
        for (st in stops) {
            val dx = x - st.x; val dy = y - st.y
            if (abs(dx) > 40f || abs(dy) > 40f) continue
            val c = cos(st.rot); val s = sin(st.rot)
            val lx = dx * c + dy * s; val ly = -dx * s + dy * c
            val half = st.len / 2f
            if (abs(lx) <= half + 0.2f && ly in -2.75f..2.75f) return DECK
            val gx = half - min(5f, st.len * 0.3f) + 1.4f
            if (abs(lx - gx) <= 1.6f && ly > 2.75f && ly < 40f) {
                // up the gangway's ramp, then level to the quay (where the mask turns to land it is the quay)
                val w = world
                if (w != null && w.solid(x, y) > 0.5f) return QUAY
                return DECK + (GANGWAY - DECK) * ((ly - 2.75f) / 5.05f).coerceIn(0f, 1f)
            }
        }
        val w = world ?: return fallback
        // the piers and pontoons of the map (re-read when the walker has moved a few metres)
        synchronized(this) {
            if (pierX.isNaN() || abs(x - pierX) > 6f || abs(y - pierY) > 6f) { w.piers(x, y, boxes, polys); pierX = x; pierY = y }
            for (b in boxes) {
                val dx = x - b[0]; val dy = y - b[1]; val c = cos(b[2]); val s = sin(b[2])
                if (abs(dx * c + dy * s) <= b[3] && abs(-dx * s + dy * c) <= b[4]) return DECK
            }
            for (p in polys) if (inside(p, x, y)) return DECK
        }
        if (w.solid(x, y) > 0.5f) return QUAY
        return fallback
    }

    private fun inside(p: FloatArray, x: Float, y: Float): Boolean {
        val n = p.size / 2; if (n < 3) return false
        var inn = false; var j = n - 1
        for (i in 0 until n) {
            val xi = p[i * 2]; val yi = p[i * 2 + 1]; val xj = p[j * 2]; val yj = p[j * 2 + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inn = !inn
            j = i
        }
        return inn
    }
    fun reset() { synchronized(this) { pierX = Float.NaN; boxes.clear(); polys.clear() } }
}
