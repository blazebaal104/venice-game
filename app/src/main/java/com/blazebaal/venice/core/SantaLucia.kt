package com.blazebaal.venice.core

import java.io.DataInputStream
import kotlin.math.*

/** Seconds on the Venice clock. No simulation history or per-client random state. */
object SantaLucia {
    private const val COS = 0.62524277f; private const val SIN = 0.78043040f          // the building, turned by 51.3 degrees about (-1418.3, 756.2)
    /** is a ball behind the station for an eye on the canal's side, all of it? The sight lines to its two sides and its top have to cross the
     *  front, 110 m wide and higher than 9 m. (The trains were drawn behind it, the whole time one was before Santa Lucia) */
    fun hides(ex: Float, ey: Float, ez: Float, x: Float, y: Float, z: Float, r: Float): Boolean {
        val eu = (ex + 1418.3f) * COS + (ey - 756.2f) * SIN; val ev = -(ex + 1418.3f) * SIN + (ey - 756.2f) * COS
        val u = (x + 1418.3f) * COS + (y - 756.2f) * SIN; val v = -(x + 1418.3f) * SIN + (y - 756.2f) * COS
        if (ev > -1f || ez > 8.5f || v - r < 9f) return false
        for (k in -1..1 step 2) for (n in -1..1 step 2) { val t = (6f - ev) / (v + n * r - ev); if (eu + (u + k * r - eu) * t !in -13f..93f) return false }
        return max(z + r, ez) < 8.8f || ez + (z + r - ez) * (6f - ev) / (v - r - ev) < 8.8f
    }

    const val PERIOD = 1800
    const val DWELL = 900
    const val PITCH = 24.5f
    // Path index in rail/paths.bin. Alternate approaches so the simultaneous
    // inbound and outbound occupy different tracks on the lagoon.
    val tracks = intArrayOf(0, 1, 4, 2, 5, 3)
    val platforms = intArrayOf(13, 10, 16, 8, 20, 6)
    val destinations = arrayOf("VERONA", "MILANO", "TREVISO", "ROMA", "PADOVA", "UDINE")
    fun age(seconds: Double, slot: Int): Float =
        ((seconds + PERIOD - 300 * slot + 450) % PERIOD - 450).toFloat()

    fun running(time: Double, age: Float): Boolean {
        val arrival = time - age
        return arrival >= 4 * 3600 && arrival < 23 * 3600
    }

    /** 0.55 m/s² up to 22 m/s, symmetric braking into the terminal. */
    fun distance(age: Float): Float {
        val t = max(0f, max(-age, age - DWELL))
        return if (t <= 40f) .275f*t*t else 440f + 22f*(t-40f)
    }
    fun doors(age: Float): Float {
        val u = (min(age-2f, DWELL-4f-age)/2f).coerceIn(0f,1f)
        return u*u*(3f-2f*u)
    }

    /** Local metres in the station frame. NaN means the footprint is blocked.
     * Use the same boxes as the base mesh on both detail presets. */
    class Hall(input: DataInputStream) {
        private val count=input.readInt().also { require(it in 1..2048) }
        private val solids=FloatArray(count*5) { input.readFloat() }
        fun floor(x: Float,y: Float,radius: Float=.29f): Float {
            if (x< -20.9f+radius || x>92.9f-radius || y<6f+radius) return Float.NaN
            if (y>44.7f && (x< -19f+radius || x>91f-radius)) return Float.NaN
            val end=49f+5f*(x+20.9f)/113.8f
            if (y>end) return Float.NaN
            var height=0f
            for (i in solids.indices step 5) {
                if (abs(x-solids[i])>=solids[i+2]+radius || abs(y-solids[i+1])>=solids[i+3]+radius) continue
                if (solids[i+4]>2f || x !in -20f..-18f || y !in 15.8f..20f) return Float.NaN
                height=max(height,solids[i+4])
            }
            return 3.34f+height-.42f*((y-44.8f)/(end-44.8f)).coerceIn(0f,1f)
        }
    }

    class Point {
        var x = 0f
        var y = 0f
        var z = 0f
    }
    class Path(input: DataInputStream) {
        private val count = input.readInt().also { require(it in 2..4096) }
        private val xyz = FloatArray(count * 3) { input.readFloat() }
        private val s = FloatArray(count)
        init {
            for (i in 1 until count) {
                val k = i*3
                val d = hypot(xyz[k]-xyz[k-3],xyz[k+1]-xyz[k-2])
                require(d > .05f)
                s[i] = s[i-1]+d
            }
        }
        val length get() = s.last()
        fun sample(at: Float, out: Point) {
            var a = 0
            var b = count-1
            while (b-a > 1) {
                val m = (a+b)/2
                if (s[m] < at) a=m else b=m
            }
            val t = (at-s[a])/(s[b]-s[a])
            val j = 3*a
            out.x = xyz[j]+t*(xyz[j+3]-xyz[j])
            out.y = xyz[j+1]+t*(xyz[j+4]-xyz[j+1])
            out.z = xyz[j+2]+t*(xyz[j+5]-xyz[j+2])
        }
    }
}
