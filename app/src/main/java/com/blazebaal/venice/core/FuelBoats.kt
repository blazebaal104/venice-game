// The boats tied up at the fuel stations (tools/blender/fuel/moored.py): which one lies where, and how the water moves it. They float:
// up and down and leaning with the waves under their own length and beam, held by the lines and the fenders on the pier's side.
package com.blazebaal.venice.core

import kotlin.math.*

object FuelBoats {
    /** [model]: 0 the wooden topetta, 1 the open boat with a console, 2 the inflatable; [lx], [ly]: the middle, in the station's frame (core/Fuel); all with the bow to the quay */
    class Guest(val station: String, val model: Int, val lx: Float, val ly: Float, val half: Float, val beam: Float)
    val ALL = listOf(Guest("gasparini", 0, 8.97f, 2.02f, 2.4f, 0.70f), Guest("lido", 1, -17.95f, 4.35f, 2.7f, 1.05f), Guest("lido", 2, -17.87f, -2.25f, 2.2f, 0.95f))
    /** the self-test's camera: eye and look at (world); null: none */
    @Volatile var view: FloatArray? = null
    class Placed(val g: Guest, val x: Float, val y: Float, val yaw: Float) { val m = FloatArray(16) }
    fun place(stations: List<Fuel.Station>) = ALL.mapNotNull { g -> stations.firstOrNull { it.id == g.station }?.let { Placed(g, it.wx(g.lx, g.ly), it.wy(g.lx, g.ly), it.rot + PI.toFloat() / 2f) } }
    /** its place at [t] with the sea's [amp], into its own matrix */
    fun rock(b: Placed, t: Float, amp: Float) {
        val c = cos(b.yaw); val s = sin(b.yaw); val h = b.g.half * 0.7f; val w = b.g.beam * 0.8f
        val f = Waves.height(b.x + c * h, b.y + s * h, t, amp); val a = Waves.height(b.x - c * h, b.y - s * h, t, amp); val l = Waves.height(b.x - s * w, b.y + c * w, t, amp); val r = Waves.height(b.x + s * w, b.y - c * w, t, amp)
        // the lines and the pier take some of it, more of the roll than of the rest
        val up = (f + a + l + r) / 4f * 0.92f; val pitch = atan2(f - a, 2f * h) * 0.8f; val roll = atan2(l - r, 2f * w) * 0.55f
        val cp = cos(pitch); val sp = sin(pitch); val cr = cos(roll); val sr = sin(roll); val m = b.m
        // forward, left, up: the bow up with the pitch, port up with the roll
        val fx = c * cp; val fy = s * cp; val lx = -s * cr - c * sp * sr; val ly = c * cr - s * sp * sr; val lz = cp * sr
        m[0] = fx; m[1] = fy; m[2] = sp; m[3] = 0f; m[4] = lx; m[5] = ly; m[6] = lz; m[7] = 0f; m[8] = fy * lz - sp * ly; m[9] = sp * lx - fx * lz; m[10] = fx * ly - fy * lx; m[11] = 0f; m[12] = b.x; m[13] = b.y; m[14] = up; m[15] = 1f
    }
}
