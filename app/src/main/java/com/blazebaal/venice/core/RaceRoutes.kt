// The races' courses (assets/race/routes.txt, made and checked by baker/RaceMake out of tools/race/courses.txt): the way through the water, the gates
// across it, the grid behind the start, which stretches are canals and are closed to the traffic. The room's referee (tools/play/race.js) has the same
// gates and lengths in tools/play/courses.js, written by the same tool, so nobody can bring his own.
package com.blazebaal.venice.core

import kotlin.math.*

class RaceRoute(val id: String, val name: String, val where: String, val blurb: String, val kind: Kind, /** 1 easy .. 5 */ val hard: Int, val laps: Int, /** boats on the grid at most */ val seats: Int,
                /** an illegal one, by night */ val night: Boolean, /** least headroom under its bridges, m (99: none) */ val air: Float, /** least width of free water, m */ val wide: Float,
                /** x, y, x, y ...; a circuit ends where it begins */ val path: FloatArray, /** x, y, course, half width; the first is the start (and a circuit's finish), the last one of a run the finish */ val gates: List<FloatArray>,
                /** x, y, heading */ val grid: List<FloatArray>, /** metres along the path, from - to */ val canals: List<FloatArray>,
                /** where one signs up: x, y, heading */ val mark: FloatArray, /** where people watch from their boats: x, y, heading */ val crowd: List<FloatArray>,
                /** one of the great events: how great, 1..3; 0 an ordinary race */ val champ: Int = 0, /** the hour it is run at, whatever the clock says; NaN: now */ val hour: Float = Float.NaN,
                /** free water on either side of the course, whole metres up to 9, a figure every 12 m */ val free: String = "") {
    /** m, at [s] metres of a lap */ fun freeAt(s: Float): Float { if (free.isEmpty()) return wide / 2f; val i = (s / 12f).toInt().coerceIn(0, free.length - 1); return min(free[i] - '0', free[min(i + 1, free.length - 1)] - '0').toFloat() }
    enum class Kind(val label: String) { CIRCUIT("Circuito in laguna"), RUN("Lunga"), CITY("Nei canali"), SPRINT("Sprint"), ENDURANCE("Resistenza") }
    val loop = hypot(path[0] - path[path.size - 2], path[1] - path[path.size - 1]) < 0.5f
    /** metres from the start to each point of the path */
    val at = FloatArray(path.size / 2).also { for (i in 1 until it.size) it[i] = it[i - 1] + hypot(path[i * 2] - path[i * 2 - 2], path[i * 2 + 1] - path[i * 2 - 1]) }
    /** one lap; the whole race */ val lap get() = at.last(); val length get() = lap * laps
    val start get() = gates[0]; val finish get() = if (loop) gates[0] else gates.last()
    /** how many gates have to be passed from the start to the end, the finish included */ val total get() = if (loop) gates.size * laps else gates.size - 1
    /** the k-th gate to be passed after the start (0: the first one after it) */ fun gate(k: Int) = gates[(k + 1) % gates.size]
    /** seconds a good driver of the first boat takes: what the prizes go by */ val par = RacePrize.par(length, hard, canals.sumOf { (it[1] - it[0]).toDouble() }.toFloat() * laps)

    /** what it costs, what a place gives */ val quota get() = RacePrize.fee(par, hard, night, champ > 0); fun prize(fee: Long, place: Int, n: Int) = RacePrize.prize(par, hard, night, fee, place, n, champ > 0)

    /** x, y, heading, [s] metres along the path */
    fun point(s: Float, out: FloatArray): FloatArray {
        val d = if (loop) ((s % lap) + lap) % lap else s.coerceIn(0f, lap); var lo = 0; var hi = at.size - 1; while (hi - lo > 1) { val m = (lo + hi) / 2; if (at[m] <= d) lo = m else hi = m }
        val l = max(1e-3f, at[hi] - at[lo]); val f = (d - at[lo]) / l; val dx = path[hi * 2] - path[lo * 2]; val dy = path[hi * 2 + 1] - path[lo * 2 + 1]; out[0] = path[lo * 2] + dx * f; out[1] = path[lo * 2 + 1] + dy * f; if (out.size > 2) out[2] = atan2(dy, dx); return out
    }
    /** metres along the path of each gate of a lap (the first is 0) */
    val gateAt: FloatArray by lazy { val o = FloatArray(3); var near = 0f; FloatArray(gates.size) { i -> if (i == 0) 0f else { val g = gates[i]; var bs = near; var bd = 1e9f; var s = near; while (s <= lap) { point(s, o); val d = hypot(o[0] - g[0], o[1] - g[1]); if (d < bd) { bd = d; bs = s }; if (bd < 6f && d > bd + 25f) break; s += 2f }; near = bs; bs } } }
    /** metres from the start to the k-th gate to be passed */ fun gateS(k: Int): Float { val i = min(k, total - 1) + 1; return if (loop) (i / gates.size) * lap + gateAt[i % gates.size] else gateAt[min(i, gates.size - 1)] }
    /** where along the path (x, y) is, m, and how far off it (out[1]); looked for near [near] m if that is known (NaN: anywhere) */
    fun along(x: Float, y: Float, near: Float, out: FloatArray): FloatArray {
        var bd = 1e12f; var bs = 0f
        for (i in 0 until at.size - 1) { if (!near.isNaN()) { val a = abs(at[i] - near); val q = if (loop) min(a, abs(lap - a)) else a; if (q > 260f) continue }
            val ax = path[i * 2]; val ay = path[i * 2 + 1]; val ex = path[i * 2 + 2] - ax; val ey = path[i * 2 + 3] - ay; val e2 = ex * ex + ey * ey; val k = if (e2 < 1e-3f) 0f else (((x - ax) * ex + (y - ay) * ey) / e2).coerceIn(0f, 1f)
            val dx = x - ax - ex * k; val dy = y - ay - ey * k; val d = dx * dx + dy * dy; if (d < bd) { bd = d; bs = at[i] + sqrt(e2) * k } }
        out[0] = bs; out[1] = sqrt(bd); return out
    }
    /** is (x, y) within [pad] m of a stretch closed to the traffic? */
    fun closed(x: Float, y: Float, pad: Float): Boolean { if (canals.isEmpty() || x < box[0] - pad || y < box[1] - pad || x > box[2] + pad || y > box[3] + pad) return false
        for (i in 0 until at.size - 1) { if (!shut[i]) continue; if (near(i, x, y, pad)) return true }; return false }
    /** is (x, y) within [pad] m of the course anywhere? */
    fun onCourse(x: Float, y: Float, pad: Float): Boolean { if (x < box[0] - pad || y < box[1] - pad || x > box[2] + pad || y > box[3] + pad) return false; for (i in 0 until at.size - 1) if (near(i, x, y, pad)) return true; return false }
    private fun near(i: Int, x: Float, y: Float, pad: Float): Boolean { val ax = path[i * 2]; val ay = path[i * 2 + 1]; val ex = path[i * 2 + 2] - ax; val ey = path[i * 2 + 3] - ay; if (min(abs(x - ax), abs(x - ax - ex)) > pad && (x - ax) * (x - ax - ex) > 0f || min(abs(y - ay), abs(y - ay - ey)) > pad && (y - ay) * (y - ay - ey) > 0f) return false
        val e2 = ex * ex + ey * ey; val k = if (e2 < 1e-3f) 0f else (((x - ax) * ex + (y - ay) * ey) / e2).coerceIn(0f, 1f); val dx = x - ax - ex * k; val dy = y - ay - ey * k; return dx * dx + dy * dy < pad * pad }
    /** which legs of the path are closed to the traffic */ val shut = BooleanArray(at.size) { i -> i < at.size - 1 && canals.any { c -> at[i + 1] > c[0] && at[i] < c[1] } }
    val box = floatArrayOf(1e9f, 1e9f, -1e9f, -1e9f).also { for (i in 0 until path.size / 2) { it[0] = min(it[0], path[i * 2]); it[1] = min(it[1], path[i * 2 + 1]); it[2] = max(it[2], path[i * 2]); it[3] = max(it[3], path[i * 2 + 1]) } }

    fun write() = buildString {
        append("route $id|$name|$where|$blurb|$kind|$hard|$laps|$seats|${if (night) 1 else 0}|${f(air)}|${f(wide)}|$champ|${if (hour.isNaN()) "-" else f(hour)}\n")
        append("path ").append((0 until path.size / 2).joinToString(" ") { "${f(path[it * 2])},${f(path[it * 2 + 1])}" }).append('\n')
        append("gates ").append(gates.joinToString(" ") { "${f(it[0])},${f(it[1])},${"%.3f".format(java.util.Locale.US, it[2])},${f(it[3])}" }).append('\n')
        append("grid ").append(grid.joinToString(" ") { "${f(it[0])},${f(it[1])},${"%.3f".format(java.util.Locale.US, it[2])}" }).append('\n')
        if (free.isNotEmpty()) append("free $free\n")
        if (canals.isNotEmpty()) append("canals ").append(canals.joinToString(" ") { "${it[0].toInt()},${it[1].toInt()}" }).append('\n')
        append("mark ${f(mark[0])},${f(mark[1])},${"%.2f".format(java.util.Locale.US, mark[2])}\n"); if (crowd.isNotEmpty()) append("crowd ").append(crowd.joinToString(" ") { "${f(it[0])},${f(it[1])},${"%.2f".format(java.util.Locale.US, it[2])}" }).append('\n')
    }
    companion object {
        private fun f(v: Float) = "%.1f".format(java.util.Locale.US, v)
        fun parse(lines: List<String>): List<RaceRoute> {
            val out = ArrayList<RaceRoute>(); var h: List<String>? = null; var p = FloatArray(0); var g: List<FloatArray> = emptyList(); var s: List<FloatArray> = emptyList(); var c: List<FloatArray> = emptyList(); var k0 = FloatArray(3); var w: List<FloatArray> = emptyList(); var e = ""
            fun nums(l: String) = l.split(' ').filter { it.isNotEmpty() }.map { q -> q.split(',').map { it.toFloat() }.toFloatArray() }
            fun done() { val q = h ?: return; out.add(RaceRoute(q[0], q[1], q[2], q[3], Kind.valueOf(q[4]), q[5].toInt(), q[6].toInt(), q[7].toInt(), q[8] == "1", q[9].toFloat(), q[10].toFloat(), p, g, s, c, k0, w, q.getOrNull(11)?.toIntOrNull() ?: 0, q.getOrNull(12)?.toFloatOrNull() ?: Float.NaN, e)); h = null; e = ""; c = emptyList(); w = emptyList() }
            for (l in lines) { if (l.isBlank() || l[0] == '#') continue; val k = l.substringBefore(' '); val v = l.substringAfter(' ')
                when (k) { "route" -> { done(); h = v.split('|') }; "path" -> { val q = nums(v); p = FloatArray(q.size * 2) { q[it / 2][it % 2] } }; "gates" -> g = nums(v); "grid" -> s = nums(v); "canals" -> c = nums(v); "mark" -> k0 = nums(v)[0]; "crowd" -> w = nums(v); "free" -> e = v.trim() } }
            done(); return out
        }
        /** every course of this version, in the page's order */ @Volatile var all: List<RaceRoute> = emptyList()
        fun of(id: String) = all.firstOrNull { it.id == id }
    }
}

/** What a race pays. The referee has the same rules (tools/play/race.js): the tests compare them. All in cents. */
object RacePrize {
    /** cents a second at the pace of the jobs (2,500 euro an hour) */ private const val PACE = 69.4f
    fun par(length: Float, hard: Int, canal: Float): Float { val open = max(0f, length - canal); return 10f + open / 25.5f + canal / (23.5f - 0.7f * hard) }
    /** the fee: about half of what the winner of the free one gets */
    fun fee(par: Float, hard: Int, night: Boolean, champ: Boolean = false): Long = round50(par * PACE * (0.85f + 0.15f * hard) * (if (night) 0.9f else 0.6f) * (if (champ) 1.8f else 1f))
    /** what [place] (1 is the winner) gets among [n] boats that started. Free: the organisers' money. With a fee: the same, and all the fees go to the first three */
    fun prize(par: Float, hard: Int, night: Boolean, fee: Long, place: Int, n: Int, champ: Boolean = false): Long {
        if (place < 1 || place > n) return 0L
        // alone against the clock: a little; the more boats, the more a place is worth
        val crowd = if (n <= 1) 0.35f else min(1f, 0.62f + 0.095f * n); val share = when (place) { 1 -> 1.5f; 2 -> 1.05f; 3 -> 0.75f; else -> 0.4f }
        val base = par * PACE * (0.85f + 0.15f * hard) * crowd * share * (if (night) 1.5f else 1f) * (if (champ) 1.8f else 1f)
        val pot = fee * n; val cut = if (n == 1) floatArrayOf(1f) else if (n == 2) floatArrayOf(0.7f, 0.3f) else floatArrayOf(0.5f, 0.3f, 0.2f)
        return round50(base) + (if (fee > 0 && place <= cut.size) floor(pot * cut[place - 1] / 100f).toLong() * 100L else 0L)
    }
    /** the fine of whoever is caught in an illegal one */
    fun fine(par: Float, hard: Int): Long = round50(par * PACE * (0.85f + 0.15f * hard) * 0.8f)
    /** to whole fives of euro */
    private fun round50(c: Float): Long = max(500L, floor(c / 500f + 0.5f).toLong() * 500L)
}
