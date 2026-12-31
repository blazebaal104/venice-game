// What every job shares, read from assets/jobs/jobs.txt: each job's boat and its top speed (stock to fully upgraded),
// where its shift starts, how far its trips go, what a task is worth, the uniform. No job has a speed cap: the numbers
// here set the boat's own tuning (Boat.topK), so it accelerates up to its speed and runs out of push there.
package com.blazebaal.venice.core

import kotlin.math.*

object JobRules {
    /** a job on the loading screen: its name, a tip */
    fun card(id: String): Array<String> = when (id) {
        "taxi" -> arrayOf("Taxi d'acqua", "Guida morbida: ogni urto e ogni onda forte costa stelle e mance.")
        "pesca" -> arrayOf("Pescatore", "Quando il galleggiante affonda aspetta un attimo, poi ferra.")
        "traghetto" -> arrayOf("Traghetto da parada", "Il remo spinge e gira insieme: colpi lunghi e regolari tengono dritta la gondola.")
        "polizia" -> arrayOf("Polizia locale", "La radio propone, decidi tu: puoi accettare una chiamata o continuare la pattuglia.")
        "ambulanza" -> arrayOf("Idroambulanza", "Con la sirena le altre barche ti fanno strada: accendila appena parti.")
        "merci" -> arrayOf("Trasporto merci", "Il carico pesa: frena molto prima del pontile e gira largo nei canali.")
        else -> arrayOf("Fine turno", "Quello che hai guadagnato è già tuo. La tua barca è come l'hai lasciata.")
    }
    class BoatRule(val job: String, val model: String, val stock: Float, val max: Float, val thrust: Float, val turn: Float,
                   val beam: Float, val length: Float, val air: Float, val cruise: Float) {
        /** the job has a vessel of its own, that is neither yours nor the taxi's */
        val service get() = model != "own" && model != "taxi"
        fun topKmh(level: Int) = stock + (max - stock) * level.coerceIn(0, 5) / 5f
        fun topK(level: Int) = topKmh(level) / 3.6f / Boat.TOP_SPEED
        /** more push goes with more speed, or the stronger engine would take longer to get there */
        fun thrustK(level: Int) = thrust * (1f + 0.3f * level.coerceIn(0, 5) / 5f)
    }
    class Range(val min: Float, val max: Float, val special: Float, val specialMax: Float, val specialPay: Float)
    class Base(val job: String, val point: String, val label: String)
    class Uniform(val topStyle: Int, val top: Int, val bottomStyle: Int, val bottom: Int, val pattern: Int = 0) {
        /** the player's own face and body in the job's clothes */
        fun on(l: Look) = if (!Presets.byId(l.preset).canClothes) l else l.copy(topStyle = topStyle, top = top, topPattern = pattern, bottomStyle = bottomStyle,
            bottom = bottom, bottomPattern = pattern, topGarment = 0, bottomGarment = 0, shoeGarment = Wardrobe.shoes.indexOfFirst { it.id == "fab_boots" } + 1)
    }

    var eurHour = 2100f; private set
    val boats = HashMap<String, BoatRule>(); val ranges = HashMap<String, Range>()
    val bases = ArrayList<Base>(); val uniforms = HashMap<String, Uniform>()
    val loaded get() = boats.isNotEmpty()

    fun parse(text: String) {
        boats.clear(); ranges.clear(); bases.clear(); uniforms.clear()
        for (raw in text.lineSequence()) {
            val ln = raw.trim(); if (ln.isEmpty() || ln.startsWith("#")) continue
            val p = ln.split("|"); fun f(i: Int) = p[i].toFloat()
            when (p[0]) {
                "eurhour" -> eurHour = f(1)
                "boat" -> boats[p[1]] = BoatRule(p[1], p[2], f(3), f(4), f(5), f(6), f(7), f(8), f(9), f(10))
                "range" -> ranges[p[1]] = Range(f(2), f(3), f(4), f(5), f(6))
                "base" -> bases.add(Base(p[1], p[2], p[3]))
                "uniform" -> uniforms[p[1]] = Uniform(p[2].toInt(), p[3].toInt(), p[4].toInt(), p[5].toInt(), p.getOrNull(6)?.toInt() ?: 0)
            }
        }
    }

    /** what a task is worth: its par time (the trip at the job's cruising speed plus [handling] seconds of work) at the
     *  hourly rate, times how well it went ([skill]: 0.8 .. 1.2 around a good normal run) */
    fun pay(job: String, metres: Float, handling: Float, skill: Float) = eurHour / 3600f * parSeconds(job, metres, handling) * skill
    fun parSeconds(job: String, metres: Float, handling: Float) = metres / (boats.getValue(job).cruise / 3.6f) + handling

    /** a base is a call point by its name, or "@x;y": the berth standing there (the fondamente's have no name of their own) */
    fun at(b: Base, p: CallPoint): Boolean { if (!b.point.startsWith("@")) return p.name == b.point; val (x, y) = b.point.drop(1).split(";"); return hypot(p.x - x.toFloat(), p.y - y.toFloat()) < 3f }

    /** where a job's shift starts: the nearest of its bases - x, y, heading (along the berth, out on the water) and its name */
    class Start(val x: Float, val y: Float, val h: Float, val label: String)
    fun start(job: String, points: List<CallPoint>, x: Float, y: Float): Start? {
        var best: Start? = null; var bd = Float.MAX_VALUE
        for (b in bases) if (b.job == job) for (p in points) if (at(b, p)) {
            val d = hypot(p.cx - x, p.cy - y); if (d >= bd) continue
            bd = d
            // alongside, one boat's width off the beacon's middle, so nothing touches the pontoon
            val off = (boats[job]?.beam ?: 2f) / 2f + 1.6f
            best = Start(p.x + p.nx * (CallPoint.OUT + off), p.y + p.ny * (CallPoint.OUT + off), atan2(p.nx, -p.ny), b.label)
        }
        return best
    }
}

/** Whether a boat really fits along a route: the channel wide enough for its beam, every bridge high enough for it. */
object RouteFit {
    const val SIDE = 0.35f          // metres of water kept free on each side of the hull
    /** water left and right of (x, y) across the course (dx, dy), together, up to [most] */
    fun width(world: WorldMap, x: Float, y: Float, dx: Float, dy: Float, most: Float = 14f): Float {
        fun side(s: Float): Float { var d = 0f; while (d < most) { d += 0.5f; if (world.solid(x - dy * d * s, y + dx * d * s) > 0.5f) return d - 0.5f }; return most }
        return side(1f) + side(-1f)
    }
    /** null when the boat fits, else where it does not: x, y, the metres there are, 0 too narrow / 1 too low */
    fun problem(r: FloatArray, world: WorldMap, beam: Float, air: Float, bridges: List<FloatArray>): FloatArray? {
        for (i in 0 until r.size / 2 - 1) {
            val ax = r[i * 2]; val ay = r[i * 2 + 1]; val bx = r[i * 2 + 2]; val by = r[i * 2 + 3]
            val l = hypot(bx - ax, by - ay); if (l < 0.5f) continue
            val dx = (bx - ax) / l; val dy = (by - ay) / l
            var d = 0f
            while (d <= l) {
                val x = ax + dx * d; val y = ay + dy * d
                val w = width(world, x, y, dx, dy, beam)
                if (w < beam + 2 * SIDE) return floatArrayOf(x, y, w, 0f)
                d += 4f
            }
            for (b in bridges) {
                // does this leg pass under the span? (box: x, y, rotation, half length, half width, headroom)
                if (b[5] >= air) continue
                val t = (((b[0] - ax) * dx + (b[1] - ay) * dy) / l).coerceIn(0f, 1f)
                val qx = ax + (bx - ax) * t - b[0]; val qy = ay + (by - ay) * t - b[1]
                val c = cos(b[2]); val s = sin(b[2])
                if (abs(qx * c + qy * s) < b[3] && abs(-qx * s + qy * c) < b[4] + 1f) return floatArrayOf(b[0], b[1], b[5], 1f)
            }
        }
        return null
    }
}
