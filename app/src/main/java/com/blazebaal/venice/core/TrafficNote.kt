package com.blazebaal.venice.core

/** what is told about a boat of the traffic that has left its timetable. HOLD: a = seconds late, b = its pace (1: as in the timetable), c = metres to the
 *  right, d = metres a second sideways. FREE: a boat somebody took off its way altogether (the police): a = x, b = y, c = heading, d = m/s. BACK: let go in the
 *  state of a HOLD. HIT: to whoever has it: rammed, pushed sideways at c m/s */
class TrafficNote(val id: Int, val op: Int, val stamp: Double, val a: Float, val b: Float, val c: Float, val d: Float, /** the player who has it, 0: nobody any more */ val owner: Int = 0) {
    companion object { const val HOLD = 1; const val BACK = 2; const val FREE = 3; const val HIT = 4 }
}
