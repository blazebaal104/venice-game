package com.blazebaal.venice.core

import kotlin.math.*

/** Fictional workshops on service waterfronts, not named real businesses.
 * Positions are authored in game metres against the packaged shoreline. */
object GarageSites {
    data class Workshop(val entry: GarageSequence.Site, val name: String, val shell: Int) {
        private val c = cos(entry.insideHeading)
        private val s = sin(entry.insideHeading)
        fun x(depth: Float, across: Float) = entry.doorX + depth*c - across*s
        fun y(depth: Float, across: Float) = entry.doorY + depth*s + across*c
        fun box(d: Float, a: Float, halfD: Float, halfA: Float) =
            floatArrayOf(x(d,a),y(d,a),entry.insideHeading,halfD,halfA)
    }

    private fun site(id: String, x: Float, y: Float, oct: Int, z: Float) =
        GarageSequence.Site(id,x,y,oct*(PI/12).toFloat(),3.7f,12.6f,z)

    val workshops = listOf(
        Workshop(site("colombuola",-2891f,569f,22,2.1f),"Tronchetto Ovest · Darsena Colombuola",0),
        Workshop(site("mercato",-2357f,827f,6,2.2f),"Tronchetto Est · Mercato",1),
        Workshop(site("crea",-1747f,1304f,22,1.9f),"Ferrovia · Rio della Crea",2),
    )
    fun nearest(x: Float,y: Float, range: Float = 23f): Workshop? {
        var best: Workshop? = null
        var distance = range*range
        for (shop in workshops) {
            val a=x-shop.entry.doorX; val b=y-shop.entry.doorY
            val d=a*a+b*b
            if (d<distance) { best=shop; distance=d }
        }
        return best
    }
}
