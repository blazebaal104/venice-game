// The performance test's plan ("Prova prestazioni"): where the boat goes, at what hour and in what weather, and the sums
// made on what was measured. The boat runs on rails (a fixed track at a fixed speed): the old test let an autopilot
// drive, it got stuck three to six times a minute and was put back on the canal, and those jumps were most of its worst
// frames. No Android here: all of it is checked by the tests.
package com.blazebaal.venice.core

import kotlin.math.*

object BenchPlan {
    /** [weather]: live/Weather.override (1 clear, 3 rain); [seconds] measured after the place has loaded */
    class Scene(val id: String, val label: String, val hour: Float, val weather: Int, val seconds: Float, val kmh: Float, val rail: Rail)

    /** a track on the water: straight legs, the corners rounded, walked by distance */
    class Rail(vararg xy: Float) {
        private val x: FloatArray; private val y: FloatArray; private val at: FloatArray
        val length: Float
        init {
            // points every 3 m, then averaged over about 18 m: the bow comes round like a boat's, not like a train's
            val px = ArrayList<Float>(); val py = ArrayList<Float>()
            for (i in 0 until xy.size / 2 - 1) {
                val ax = xy[i * 2]; val ay = xy[i * 2 + 1]; val bx = xy[i * 2 + 2]; val by = xy[i * 2 + 3]
                val n = max(1, (sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay)) / 3f).roundToInt())
                for (k in 0 until n) { px.add(ax + (bx - ax) * k / n); py.add(ay + (by - ay) * k / n) }
            }
            px.add(xy[xy.size - 2]); py.add(xy[xy.size - 1])
            val n = px.size; x = FloatArray(n); y = FloatArray(n); at = FloatArray(n)
            for (i in 0 until n) { val r = min(3, min(i, n - 1 - i)); var sx = 0f; var sy = 0f; for (k in -r..r) { sx += px[i + k]; sy += py[i + k] }; x[i] = sx / (2 * r + 1); y[i] = sy / (2 * r + 1) }
            for (i in 1 until n) at[i] = at[i - 1] + sqrt((x[i] - x[i - 1]).pow(2) + (y[i] - y[i - 1]).pow(2))
            length = at[n - 1]
        }
        private fun point(d: Float, out: FloatArray) {
            val q = d.coerceIn(0f, length); var a = 0; var b = at.size - 1
            while (b - a > 1) { val m = (a + b) / 2; if (at[m] <= q) a = m else b = m }
            val k = (q - at[a]) / max(1e-4f, at[b] - at[a]); out[0] = x[a] + (x[b] - x[a]) * k; out[1] = y[a] + (y[b] - y[a]) * k
        }
        private val p = FloatArray(2); private val q = FloatArray(2)
        /** x, y, heading at [d] metres (the heading over the boat's own length) */
        fun pose(d: Float, out: FloatArray) {
            val c = d.coerceIn(3f, length - 3f); point(c - 3f, p); point(c + 3f, q); out[2] = atan2(q[1] - p[1], q[0] - p[0])
            point(d, p); out[0] = p[0]; out[1] = p[1]
        }
    }

    private val CANAL = Rail(-312f, 372f, -772f, 165f, -892f, 95f, -917f, 10f, -892f, -125f)
    private val RIO = Rail(-911f, 86f, -776f, 166f, -716f, 231f, -766f, 286f, -776f, 306f, -791f, 381f, -826f, 431f, -851f, 456f, -881f, 536f, -891f, 551f)
    /** the tracks were planned on the game's own water map (core/RoutePlanner); a test keeps them on the water */
    val SCENES = listOf(
        Scene("canal", "Canal Grande", 13f, 1, 45f, 30f, CANAL),
        Scene("market", "Mercato di Rialto", 13f, 1, 12f, 25f, Rail(-376f, 692f, -239f, 561f, -224f, 471f, -269f, 406f)),
        Scene("basin", "Bacino San Marco", 13f, 1, 12f, 40f, Rail(-157f, -252f, 705f, -130f)),
        Scene("rio", "Rio stretto", 13f, 1, 12f, 12f, RIO),
        Scene("lagoon", "Laguna", 13f, 1, 12f, 60f, Rail(1251f, -1219f, 1714f, -1246f, 1944f, -1371f, 2059f, -1486f)),
        Scene("night", "Canal Grande, notte e pioggia", 22.5f, 3, 12f, 30f, CANAL))
    private val LUCIA = Rail(-1335f, 740f, -1360f, 710f, -1385f, 680f, -1420f, 620f, -1450f, 580f, -1510f, 560f)
    /** the two-minute test: the places that weigh most, ten seconds each, no measuring of the parts after it (a friend's phone, a friend's patience) */
    val SHORT = listOf(
        Scene("canal", "Canal Grande", 13f, 1, 15f, 30f, CANAL),
        Scene("lucia", "Santa Lucia", 13f, 1, 10f, 25f, LUCIA),
        Scene("liberta", "Ponte della Libertà", 13f, 1, 10f, 60f, Rail(-2182f, 1376f, -2542f, 1676f, -2942f, 2006f)),
        Scene("market", "Mercato di Rialto", 13f, 1, 10f, 25f, SCENES[1].rail),
        Scene("basin", "Bacino San Marco", 13f, 1, 10f, 40f, SCENES[2].rail),
        Scene("lucianight", "Santa Lucia, notte e pioggia", 22.5f, 3, 10f, 25f, LUCIA),
        Scene("night", "Canal Grande, notte e pioggia", 22.5f, 3, 10f, 30f, CANAL))
    /** where the boat lies while the parts are measured: on the Grand Canal, 300 m down the track, clear of the waterbus stops */
    const val HOLD_AT = 300f

    // ------------------------------------------------------------------ what each part costs
    /** The parts in turn, [rounds] times over, each beside the whole picture ("none") and the order turned round every
     *  time: what the phone's clocks and its heat do in the meantime falls on both alike. */
    fun ablation(parts: List<String>, rounds: Int): List<String> {
        val o = ArrayList<String>()
        for (r in 0 until rounds) for ((i, p) in (if (r % 2 == 0) parts else parts.reversed()).withIndex()) if ((i + r) % 2 == 0) { o.add("none"); o.add(p) } else { o.add(p); o.add("none") }
        return o
    }
    fun median(v: List<Double>): Double { if (v.isEmpty()) return Double.NaN; val s = v.sorted(); val n = s.size; return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2 }
    class Cost(val ms: Double, val spread: Double, val n: Int) {
        /** further from nothing than its own rounds are from each other */
        val sure get() = n >= 3 && abs(ms) > spread
    }
    /** [steps] as ablation() gave them, [ms] the frame time of each: per part the median of its pairs' differences, and how far apart they lie */
    fun costs(steps: List<String>, ms: List<Double>): Map<String, Cost> {
        val d = LinkedHashMap<String, ArrayList<Double>>()
        for (i in 0 until min(steps.size, ms.size) / 2) { val a = 2 * i; val b = a + 1; val p = if (steps[a] == "none") steps[b] else steps[a]
            val c = if (steps[a] == "none") ms[a] - ms[b] else ms[b] - ms[a]; if (c.isFinite()) d.getOrPut(p) { ArrayList() }.add(c) }
        return d.mapValues { (_, v) -> val m = median(v); Cost(m, max(0.8, median(v.map { abs(it - m) }) * 2.5), v.size) }
    }
    /** frame time = [0] + [1] a megapixel (least squares over the resolutions tried): what no lower resolution can take away, and what it can */
    fun fill(mpix: List<Double>, ms: List<Double>): DoubleArray? {
        val k = mpix.indices.filter { it < ms.size && ms[it].isFinite() }; if (k.size < 2) return null
        val mx = k.sumOf { mpix[it] } / k.size; val my = k.sumOf { ms[it] } / k.size; val v = k.sumOf { (mpix[it] - mx).pow(2) }; if (v < 1e-9) return null
        val b = k.sumOf { (mpix[it] - mx) * (ms[it] - my) } / v; return doubleArrayOf(my - b * mx, b)
    }

    // ------------------------------------------------------------------ why a frame was late
    /** the likeliest cause of a frame of [ms], from what the frame before it did: [sec] its CPU time by pass, [usual] the running average of the same */
    fun cause(ms: Double, gc: Boolean, retarget: Boolean, uploads: Int, sec: DoubleArray, usual: DoubleArray, names: Array<String>): String {
        var w = -1; var over = 0.0; for (i in names.indices) { val d = sec[i] - usual[i]; if (d > over) { over = d; w = i } }
        return when { retarget -> "retarget"; w >= 0 && over > ms * 0.3 -> "cpu:" + names[w] + (if (gc) "+gc" else if (uploads > 0) "+upload" else ""); gc -> "gc"; uploads > 0 -> "upload"; else -> "gpu/system" }
    }
}
