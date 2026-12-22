// Solid things in the water that are not part of the map's land mask (vaporetto pontoons, gangways).
package com.blazebaal.venice.core

object Obstacles {
    /** oriented boxes: x, y, rotation (rad), half length, half width */
    @Volatile var stops: List<FloatArray> = emptyList()
    /** bridge abutments and low arch ends over the water (core/BridgeBlocks), same box format: the hand-built
     *  bridges, and the landmark bridges (the Rialto) */
    @Volatile var bridges: List<FloatArray> = emptyList()
    @Volatile var landmarkBridges: List<FloatArray> = emptyList()
    /** every hand-built bridge's span and headroom (core/BridgeBlocks.headroom) */
    @Volatile var headroom: List<FloatArray> = emptyList()
    fun allBridges() = bridges + landmarkBridges
    /** live ACTV vaporetti, same box format, refreshed every frame */
    @Volatile var boats: List<FloatArray> = emptyList()
    /** boats moored along the quays near the player: same box format + what they're made of (Audio impact kind) */
    @Volatile var moored: List<FloatArray> = emptyList()
    /** boats under way driven by NPCs (core/NpcBoats), same format */
    @Volatile var npc: List<FloatArray> = emptyList()
}

/** Areas where a hand-built landmark replaces the map's generic buildings and street props (oriented rectangles:
 *  x, y, rotation rad, half length, half width). Filled from landmarks/landmarks.txt before any tile is meshed. */
object Exclusions {
    @Volatile var zones: List<FloatArray> = emptyList()
    fun inside(x: Float, y: Float): Boolean {
        for (z in zones) {
            val dx = x - z[0]; val dy = y - z[1]
            val c = kotlin.math.cos(z[2]); val s = kotlin.math.sin(z[2])
            if (kotlin.math.abs(dx * c + dy * s) < z[3] && kotlin.math.abs(-dx * s + dy * c) < z[4]) return true
        }
        return false
    }
}
