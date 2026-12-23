// The threshold of every place one can be inside of (a workshop, the boat dealer, a police station): from when to when you have no boat in the lagoon for
// the others, and whether there is room for it to come out again. The others hear of it through core/net (Protocol.INSIDE). No Android, no GL.
package com.blazebaal.venice.core

import com.blazebaal.venice.core.net.Protocol
import kotlin.math.*

object Doorstep {
    /** what the others are told of it; the same object for as long as you are in the same place */
    @Volatile var at: Protocol.Indoors? = null; private set
    private var key = ""
    private fun be(k: String, make: () -> Protocol.Indoors): Protocol.Indoors { if (k != key) { key = k; at = make() }; return at!! }

    /** once a frame. [station]: the one you are in, null: none */
    fun update(station: Station.Site?): Protocol.Indoors? {
        val w = Workshop.current; val half = Workshop.boatLen / 2f
        // from when the bow goes under the shutter to when the stern is out from under it: never half a boat in a door
        if (w != null && Workshop.scripted() && (Workshop.inside() || w.depthOf(Workshop.pose[0], Workshop.pose[1]) > -half - 0.3f)) return be("w${w.id}") { Protocol.Indoors(Protocol.WORKSHOP, w.x, w.y, w.name) }
        if (Dealer.scripted() && (Dealer.inside() || Dealer.localX(Dealer.pose[0], Dealer.pose[1]) < Dealer.FRONT + 3.2f)) return be("dealer") { Protocol.Indoors(Protocol.DEALER, Dealer.zoneX, Dealer.zoneY, "Concessionaria") }
        if (station != null) return be(station.id) { Protocol.Indoors(Protocol.POLICE, station.door[0], station.door[1], station.name) }
        key = ""; at = null; return null
    }

    // ---- room to come out: a strip of water, from a point along a heading
    /** is one of [boats] (x, y, half length) in the way of coming out along the strip from [x], [y] towards [a], [run] metres long? */
    fun taken(x: Float, y: Float, a: Float, run: Float, boats: List<FloatArray>): Boolean {
        val c = cos(a); val s = sin(a)
        return boats.any { b -> val dx = b[0] - x; val dy = b[1] - y; val u = dx * c + dy * s; val v = abs(-dx * s + dy * c); val r = b[2]; u > -r - 3f && u < run + r && v < r + 1.6f }
    }
    /** how long one waits behind the door for somebody who won't move, s: after that you come out all the same, and pass through him until you are clear */
    const val PATIENCE = 20f
    private var waited = 0f
    /** asked every frame while you want out: true, go. [free]: is there room now */
    fun mayLeave(free: Boolean, dt: Float): Boolean { if (free) { waited = 0f; return true }; waited += dt; if (waited < PATIENCE) return false; waited = 0f; ghost = true; return true }
    fun stay() { waited = 0f }
    val waiting get() = waited > 0f
    /** you came out over somebody: he is no obstacle until you are apart */ @Volatile var ghost = false
    /** the boats one bumps into, less those one stands in while a ghost */
    fun solid(x: Float, y: Float, boats: List<FloatArray>): List<FloatArray> { if (!ghost) return boats; val out = boats.filter { hypot(it[0] - x, it[1] - y) > 9f }; if (out.size == boats.size) ghost = false; return out }
}
