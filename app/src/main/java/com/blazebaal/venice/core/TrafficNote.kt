package com.blazebaal.venice.core

/** what is told about a boat of the traffic. HOLD: whoever sends it runs the boat: a = x, b = y, c = heading, d = m/s. FREE: the same, by the police who have
 *  stopped it (they may take it from whoever runs it). BACK: nobody runs it any more, the nearest goes on. HIT: to whoever runs it: rammed, at c m/s. Far off the map: it is gone */
class TrafficNote(val id: Int, val op: Int, val stamp: Double, val a: Float, val b: Float, val c: Float, val d: Float, /** the player who has it, 0: nobody any more */ val owner: Int = 0) {
    companion object { const val HOLD = 1; const val BACK = 2; const val FREE = 3; const val HIT = 4 }
}
