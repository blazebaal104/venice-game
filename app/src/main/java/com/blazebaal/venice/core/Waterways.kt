// The speed limit where a boat is. The lagoon's regulation (art. 39) lets a stretch have 5, 7, 8, 9, 10, 11, 14 or 20 km/h and
// leaves which to the signs. The signs of every canal aren't published as data, so this is a SIMPLIFICATION, said as such in
// docs/police-sources.md: by how wide the water is, from the rii to the open lagoon. Pure, on the game's own map.
package com.blazebaal.venice.core

import kotlin.math.*

object Waterways {
    enum class Water(val label: String, val limit: Int) { RIO("Rio", 5), CANAL("Canale", 7), WIDE("Canale principale", 11), LAGOON("Laguna", 20) }
    /** the narrowest way across the water at (x, y), m, looked for up to [most] */
    fun across(world: WorldMap, x: Float, y: Float, most: Float = 160f): Float {
        var best = most
        for (k in 0 until 8) {
            val a = k * PI.toFloat() / 8f; val c = cos(a); val s = sin(a); var d = 0f
            for (g in intArrayOf(1, -1)) { var t = 1.5f; while (t < best && d + t < best) { if (world.solid(x + c * t * g, y + s * t * g) > 0.5f) break; t += if (t < 20f) 1.5f else 4f }; d += t }
            best = min(best, d)
        }
        return best
    }
    fun of(width: Float) = when { width < 16f -> Water.RIO; width < 75f -> Water.CANAL; width < 150f -> Water.WIDE; else -> Water.LAGOON }
    fun at(world: WorldMap, x: Float, y: Float) = of(across(world, x, y))
    /** what a reading is worth: 0 within the limit and the gauge's tolerance (5 %, at least 2 km/h), else km/h over */
    fun over(kmh: Float, limit: Int): Float = max(0f, kmh - max(2f, kmh * 0.05f) - limit)
}
