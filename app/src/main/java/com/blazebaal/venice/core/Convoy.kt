// After a robbery: the patrol tows their boats to a police station, really, along the canals, with whoever was arrested aboard; it moors, the
// prisoners are walked in through the door, the boats go into the seized boats' berth. ALL of it follows from the time on the server and
// from what is in [write]: every phone works out the same journey by itself and sees the same boat in the same place, whoever comes later
// too. Nobody drives it, so nothing stops it when nobody is looking. Pure: core/net/Tows keeps it on the shelf, render/RaidScene draws it.
package com.blazebaal.venice.core

import com.blazebaal.venice.core.hypot
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.*

class Convoy(val id: Int, /** server time it sets off (ms) */ val t0: Double, /** which station, core/Station.sites; -1: just away, back on patrol */ val site: Int, /** its number among the robbery's boats; how it lies now: x, y, heading */ val tug: Int, val from: FloatArray,
    /** the way, world x, y: from where it lies to before the station */ val way: FloatArray, /** where it ends: x, y, heading (the berth, world) */ val berth: FloatArray, /** the boats it tows, the first right behind it */ val prizes: List<Prize>, /** the arrested it brings: number, and which boat they sit in (0 the tug, 1.. the towed) */ val men: List<IntArray>, val seed: Int, /** its way out again, once they are ashore; empty: it stays */ val out: FloatArray = FloatArray(0), /** first of all, to the boat it is to tow; empty: it lies by it */ val come: FloatArray = FloatArray(0),
    /** it collects somebody from a quay first (core/Fetch's numbers), and lies there for [wait] s */ val stop: FloatArray = FloatArray(0), val wait: Float = 0f) {
    /** a boat that is towed: its number, how it lies now, where it goes in the end (x, y, heading), its size */
    class Prize(val n: Int, val at: FloatArray, val to: FloatArray, val len: Float, val beam: Float)
    enum class Phase { /** on its way to the boat it is to tow */ COME, /** the line is made fast */ HITCH, WAY, /** into the berths */ MOOR, /** the prisoners are walked in */ ASHORE, /** off again, the berth is free */ OUT, DONE }

    private val dt = 0.2f; /** the line is long where they lie, and is hauled in on the way */ private val slack = FloatArray(prizes.size) { -1f }
    /** every [dt] s: x, y, heading, speed of the tug, then of each prize */ private val rows: FloatArray; private val w = 4 * (1 + prizes.size); private val n: Int
    /** s: it is by the boat; the line is fast and it pulls away; it is before the station; everybody lies in his berth; the last one is through the door */
    val there: Float; /** it lies by the quay (with [stop]) */ val laid: Float; val pulls: Float; val arrives: Float; val moored: Float; val leaves: Float; val ends: Float
    /** the way in for whoever sits in boat [k] */
    fun wayIn(k: Int): StationLife.Companion.In? { if (site < 0) return null; val s = Station.sites[site]; if (k == 0) return StationLife.wayIn(s); val z = prizes[k - 1]; val c = cos(s.rot); val q = sin(s.rot); val dx = z.to[0] - s.x; val dy = z.to[1] - s.y; return StationLife.wayOff(s, floatArrayOf(dx * c + dy * q, -dx * q + dy * c), z.len, z.beam, 0.36f, 0.72f) }
    /** the order they go in: a prisoner, the officer who has his arm, the other prisoners. Man's number, or -1 the officer from the stern; the driver stays aboard; and the boat he comes from */
    val file: List<IntArray> = ArrayList<IntArray>().also { l -> if (site >= 0 && men.isNotEmpty()) { val m = men.sortedBy { it[1] }; l.add(m[0]); l.add(intArrayOf(-1, 0)); l.addAll(m.drop(1)) } }
    /** when number [i] of the file gets up (s since it set off) */ fun rises(i: Int) = moored + RISE_S + i * GAP_S - (if (i == 1) GAP_S * 0.45f else 0f)

    init {
        val out = ArrayList<FloatArray>(1024); val p = FloatArray(w); p[0] = from[0]; p[1] = from[1]; p[2] = from[2]; for ((k, z) in prizes.withIndex()) { p[4 + k * 4] = z.at[0]; p[5 + k * 4] = z.at[1]; p[6 + k * 4] = z.at[2] }
        val hitch = if (prizes.isEmpty()) 2f else HITCH_S; var t = 0f; if (come.size >= 4) t = drive(come, p, out, t, false, 1); there = t
        if (stop.size >= 14) { val f = p.copyOf(); val b = floatArrayOf(stop[0], stop[1], stop[2]); val g = 5f + hypot(b[0] - f[0], b[1] - f[1]) / 1.5f; while (t < there + g) { t += dt; val x0 = p[0]; val y0 = p[1]; glide(f[0], f[1], f[2], b, (t - there) / g, p, 0); p[3] = min(3f, hypot(p[0] - x0, p[1] - y0) / dt); out.add(p.copyOf()) }; laid = t
            p[0] = b[0]; p[1] = b[1]; p[2] = Pilot.wrap(p[2]); p[3] = 0f; while (t < laid + wait) { out.add(p.copyOf()); t += dt }; val h0 = p[2]; val off = t; while (t < off + 3f) { t += dt; val u = ((t - off) / 3f).coerceIn(0f, 1f); val e = u * u * (3f - 2f * u); p[0] = b[0] + stop[3] * 2.6f * e; p[1] = b[1] + stop[4] * 2.6f * e; p[2] = h0; out.add(p.copyOf()) } }
        else laid = there
        val h1 = t; while (stop.isEmpty() && t < h1 + hitch) { p[3] *= 0.8f; out.add(p.copyOf()); t += dt }; pulls = t
        t = drive(way, p, out, t, prizes.isNotEmpty())
        arrives = t
        // the lines are let go: each goes into its own berth, the tug first
        val rest = p.copyOf(); val go = FloatArray(1 + prizes.size) { k -> val b = if (k == 0) berth else prizes[k - 1].to; val d = hypot(b[0] - rest[k * 4], b[1] - rest[k * 4 + 1]); if (site < 0) 0f else 5f + d / 1.5f }; val late = FloatArray(1 + prizes.size) { k -> if (k == 0) 0f else (0 until k).sumOf { (go[it] * 0.7f).toDouble() }.toFloat() }
        val all = if (site < 0) 0f else (go.indices).maxOf { go[it] + late[it] } + 0.5f; val a = t
        while (t < a + all) { t += dt; for (k in go.indices) { val b = if (k == 0) berth else prizes[k - 1].to; val o = k * 4; val u = ((t - a - late[k]) / go[k]).coerceIn(0f, 1f); val x0 = p[o]; val y0 = p[o + 1]; glide(rest[o], rest[o + 1], rest[o + 2], b, u, p, o); p[o + 3] = min(3f, hypot(p[o] - x0, p[o + 1] - y0) / dt) }; out.add(p.copyOf()) }
        moored = t
        // everybody who gets off is off, and well along the pontoon: then it goes, and the berth is free
        val off = if (site < 0) 0f else if (file.isEmpty()) 4f else file.indices.maxOf { RISE_S + it * GAP_S } + ONE_S + 6f; val quit = t + off; while (t < quit) { t += dt; p[3] = 0f; out.add(p.copyOf()) }; leaves = t
        if (site >= 0 && this.out.size >= 4) { val b = p.copyOf(); val g = floatArrayOf(this.out[0], this.out[1], b[2]); val d = hypot(g[0] - b[0], g[1] - b[1]); val go1 = 4f + d / 1.6f; val a1 = t; while (t < a1 + go1) { t += dt; val x0 = p[0]; val y0 = p[1]; glide(b[0], b[1], b[2], g, ((t - a1) / go1).coerceIn(0f, 1f), p, 0); p[3] = min(3f, hypot(p[0] - x0, p[1] - y0) / dt); out.add(p.copyOf()) }; t = drive(this.out, p, out, t, false) }
        n = out.size; rows = FloatArray(n * w); for ((k, r) in out.withIndex()) r.copyInto(rows, k * w)
        ends = max(t, moored + (if (file.isEmpty()) 1f else file.indices.maxOf { RISE_S + it * GAP_S + ONE_S + (wayIn(file[it][1])?.length ?: 0f) / WALK_V }))
    }
    /** along [way] from where [p] is; whatever is tied to it comes behind. How late it is at the end of it */
    private fun drive(way: FloatArray, p: FloatArray, out: ArrayList<FloatArray>, from: Float, tows: Boolean, fast: Int = 0): Float {
        // the way as a line of short steps that begins the way the boat points and has no corners
        var t = from; val l = smooth(way, p[0], p[1], p[2]); val m = l.size / 2; val len = FloatArray(m); for (i in 1 until m) len[i] = len[i - 1] + hypot(l[i * 2] - l[i * 2 - 2], l[i * 2 + 1] - l[i * 2 - 1])
        val far = len[m - 1]; var s = 0f; var v = 0f; var i = 0; val top = if (tows) TOW_V else if (fast > 0) 11f else 6.5f
        while (s < far - 0.05f && t < 3600f) {
            // slower in the bends and before the end
            var bend = 0f; val a0 = head(l, len, s + 1f); var q = 3f; while (q < 16f) { bend = max(bend, abs(Pilot.wrap(head(l, len, min(far, s + q)) - a0))); q += 3f }
            val goal = min(top * (1f - 0.62f * (bend / 1.2f).coerceIn(0f, 1f)), 0.5f + 0.16f * (far - s)); v = if (v < goal) min(goal, v + (if (fast > 0) 1.3f else 0.55f) * dt) else max(goal, v - 0.9f * dt); s = min(far, s + v * dt)
            while (i < m - 2 && len[i + 1] < s) i++; while (i > 0 && len[i] > s) i--; val f = ((s - len[i]) / max(1e-4f, len[i + 1] - len[i])).coerceIn(0f, 1f); val x = l[i * 2] + (l[i * 2 + 2] - l[i * 2]) * f; val y = l[i * 2 + 1] + (l[i * 2 + 3] - l[i * 2 + 1]) * f
            val h = head(l, len, min(far, s + 1.2f)); p[2] = Pilot.wrap(p[2] + Pilot.wrap(h - p[2]).coerceIn(-0.55f * dt, 0.55f * dt)); p[0] = x; p[1] = y; p[3] = v; if (tows) haul(p); out.add(p.copyOf()); t += dt
        }
        return t
    }
    private fun head(l: FloatArray, len: FloatArray, s: Float): Float { var a = 0; var b = len.size - 2; while (a < b) { val c = (a + b + 1) / 2; if (len[c] <= s) a = c else b = c - 1 }; return atan2(l[a * 2 + 3] - l[a * 2 + 1], l[a * 2 + 2] - l[a * 2]) }
    private fun smooth(way: FloatArray, x0: Float, y0: Float, h0: Float): FloatArray {
        // out of where it lies, a turn no tighter than a launch makes, then along the way
        val o = ArrayList<Float>(); var x = x0; var y = y0; var h = h0; o.add(x); o.add(y); val m = way.size / 2; if (m < 2) { o.add(x + cos(h)); o.add(y + sin(h)); return o.toFloatArray() }
        val len = FloatArray(m); for (i in 1 until m) len[i] = len[i - 1] + hypot(way[i * 2] - way[i * 2 - 2], way[i * 2 + 1] - way[i * 2 - 1]); val far = len[m - 1]; var k = 0; var g = 0
        // the way itself, its corners rounded, every half metre
        val step = 0.5f; val n = max(2, (far / step).toInt() + 1); var l = FloatArray(n * 2); run { var j = 0; for (i in 0 until n) { val q = far * i / (n - 1); while (j < m - 2 && len[j + 1] < q) j++; val f = ((q - len[j]) / max(1e-3f, len[j + 1] - len[j])).coerceIn(0f, 1f); l[i * 2] = way[j * 2] + (way[j * 2 + 2] - way[j * 2]) * f; l[i * 2 + 1] = way[j * 2 + 1] + (way[j * 2 + 3] - way[j * 2 + 1]) * f } }
        repeat(3) { val b = l.copyOf(); for (i in 1 until n - 1) { val r = min(4, min(i, n - 1 - i)); var u = 0f; var v = 0f; for (q in -r..r) { u += b[(i + q) * 2]; v += b[(i + q) * 2 + 1] }; l[i * 2] = u / (2 * r + 1); l[i * 2 + 1] = v / (2 * r + 1) } }
        // out of where it lies onto that line: it steers for a little ahead of it until it is on it and points along; the rest is the line
        while (g++ < 240 && k < n - 8) {
            var best = k; var bd = 9e9f; for (q in k until min(n, k + 24)) { val d = hypot(l[q * 2] - x, l[q * 2 + 1] - y); if (d < bd - 1e-3f) { bd = d; best = q } }; k = best; val t = min(n - 1, k + 6); val dir = atan2(l[t * 2 + 1] - l[k * 2 + 1], l[t * 2] - l[k * 2]); if (bd < 0.6f && abs(Pilot.wrap(dir - h)) < 0.3f) break
            val tx = l[t * 2]; val ty = l[t * 2 + 1]; val off = Pilot.wrap(atan2(ty - y, tx - x) - h); val r = if (abs(off) > 0.9f) 1.3f /* almost on the spot, with the engine */ else 3.2f; h = Pilot.wrap(h + off.coerceIn(-step / r, step / r)); x += cos(h) * step; y += sin(h) * step; o.add(x); o.add(y) }
        val ox = x - l[k * 2]; val oy = y - l[k * 2 + 1]; val soft = max(16f, hypot(ox, oy) * 8f); for (q in k + 1 until n) { val f = (1f - (q - k) / soft).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }; o.add(l[q * 2] + ox * f); o.add(l[q * 2 + 1] + oy * f) }
        return o.toFloatArray()
    }
    /** every boat is pulled by its bow along the line of the one before it, and swings in behind */
    private fun haul(p: FloatArray) { for (k in prizes.indices) { val a = k * 4; val o = a + 4; val z = prizes[k]; val back = if (k == 0) STERN else prizes[k - 1].len * 0.46f; val sx = p[a] - cos(p[a + 2]) * back; val sy = p[a + 1] - sin(p[a + 2]) * back
        val e = z.len * BOW; val bx = p[o] + cos(p[o + 2]) * e; val by = p[o + 1] + sin(p[o + 2]) * e; val d = hypot(sx - bx, sy - by); p[o + 3] *= 0.96f; if (slack[k] < 0f) slack[k] = max(LINE, d + 0.3f); if (p[a + 3] > 0.2f) slack[k] = max(LINE, slack[k] - 0.45f * dt); val line = slack[k]; if (d <= line) continue
        val nx = sx + (bx - sx) / d * line; val ny = sy + (by - sy) / d * line; val tx = p[o] - cos(p[o + 2]) * z.len * 0.30f; val ty = p[o + 1] - sin(p[o + 2]) * z.len * 0.30f; val h = atan2(ny - ty, nx - tx); val x = nx - cos(h) * e; val y = ny - sin(h) * e; p[o + 3] = min(8f, hypot(x - p[o], y - p[o + 1]) / dt); p[o] = x; p[o + 1] = y; p[o + 2] = h } }
    /** from there into the berth: straight on at first, slowly round, parallel at the end */
    private fun glide(x: Float, y: Float, h: Float, b: FloatArray, u: Float, p: FloatArray, o: Int) {
        val g = u * u * (3f - 2f * u); val d = hypot(b[0] - x, b[1] - y); val turn = Pilot.wrap(b[2] - h); val back = abs(turn) > PI.toFloat() * 0.6f; val h1 = if (back) Pilot.wrap(b[2] + PI.toFloat()) else b[2]; val k = d * 0.55f
        val a = 2f * g * g * g - 3f * g * g + 1f; val c = g * g * g - 2f * g * g + g; val e = -2f * g * g * g + 3f * g * g; val f = g * g * g - g * g
        p[o] = a * x + c * k * cos(h) + e * b[0] + f * k * 0.35f * cos(h1); p[o + 1] = a * y + c * k * sin(h) + e * b[1] + f * k * 0.35f * sin(h1); p[o + 2] = Pilot.wrap(h + Pilot.wrap(h1 - h) * g)
    }

    // ---------------------------------------------------------------- at a moment
    /** seconds since it set off at server time [now] (ms) */ fun time(now: Double) = ((now - t0) / 1000.0).toFloat()
    /** somebody is being collected */ fun collects(t: Float) = stop.isNotEmpty() && t in laid..laid + wait
    fun phase(t: Float) = when { t < there -> Phase.COME; t < pulls -> Phase.HITCH; t < arrives -> Phase.WAY; t < moored -> Phase.MOOR; t < leaves -> Phase.ASHORE; t < ends -> Phase.OUT; else -> Phase.DONE }
    /** boat [k] (0 the tug, 1.. the prizes) at [t]: x, y, heading, speed */
    fun pose(k: Int, t: Float, o: FloatArray) { val f = (t / dt).coerceIn(0f, n - 1f); val i = min(n - 2, f.toInt()).coerceAtLeast(0); val u = (f - i).coerceIn(0f, 1f); val a = i * w + k * 4; val b = a + w; o[0] = rows[a] + (rows[b] - rows[a]) * u; o[1] = rows[a + 1] + (rows[b + 1] - rows[a + 1]) * u; o[2] = Pilot.wrap(rows[a + 2] + Pilot.wrap(rows[b + 2] - rows[a + 2]) * u); o[3] = rows[a + 3] + (rows[b + 3] - rows[a + 3]) * u }
    /** the lines hold: not before they are thrown, not once the boats go to their berths */
    fun tied(t: Float) = t > there + 2.2f && t < arrives
    /** the berth's side and its end tell whether the boats lie turned round there */ val turned: Boolean get() { val o = FloatArray(4); pose(0, moored, o); return abs(Pilot.wrap(o[2] - berth[2])) > PI.toFloat() / 2f }
    fun write(): ByteArray { val o = ByteArrayOutputStream(400); DataOutputStream(o).run { writeByte(VERSION); writeInt(id); writeDouble(t0); writeByte(site); writeByte(tug); for (v in from) writeFloat(v); for (v in berth) writeFloat(v); writeByte(men.size); for (m in men) { writeByte(m[0]); writeByte(m[1]) }; writeInt(seed); writeByte(prizes.size); for (p in prizes) { writeByte(p.n); for (v in p.at) writeFloat(v); for (v in p.to) writeFloat(v); writeFloat(p.len); writeFloat(p.beam) }; writeFloat(wait); writeByte(stop.size); for (v in stop) writeFloat(v); for (w in listOf(way, out, come)) { val m = w.size / 2; writeShort(m); for (i in 0 until m) { writeShort((w[i * 2] - from[0]).times(4f).roundToInt().coerceIn(-32767, 32767)); writeShort((w[i * 2 + 1] - from[1]).times(4f).roundToInt().coerceIn(-32767, 32767)) } } }; return o.toByteArray() }
    companion object {
        const val VERSION = 2; const val HITCH_S = 4.4f; /** m/s with a boat behind */ const val TOW_V = 5.2f; /** m of line between the two; the stern bitt; where the line is fast on a bow, in lengths */ const val LINE = 5.2f; const val STERN = 4.0f; const val BOW = 0.46f
        /** s after mooring until the first gets up; between one and the next; how fast they walk */ const val RISE_S = 2.5f; const val GAP_S = 4.6f; const val WALK_V = 0.95f; /** getting up, over to the rail and ashore */ const val ONE_S = 9f
        fun read(b: ByteArray): Convoy? = try { DataInputStream(ByteArrayInputStream(b)).run { if (readUnsignedByte() != VERSION) null else { val id = readInt(); val t0 = readDouble(); val site = readByte().toInt(); val tug = readUnsignedByte(); val from = FloatArray(3) { readFloat() }; val berth = FloatArray(3) { readFloat() }; val men = List(readUnsignedByte()) { intArrayOf(readUnsignedByte(), readUnsignedByte()) }; val seed = readInt(); val pr = List(readUnsignedByte()) { Prize(readUnsignedByte(), FloatArray(3) { readFloat() }, FloatArray(3) { readFloat() }, readFloat(), readFloat()) }; val wait = readFloat(); val stop = FloatArray(readUnsignedByte()) { readFloat() }; val ws = List(3) { val m = readUnsignedShort(); FloatArray(m * 2) { i -> readShort() / 4f + from[i and 1] } }
            if (site >= Station.sites.size) null else Convoy(id, t0, site, tug, from, ws[0], berth, pr, men, seed, ws[1], ws[2], stop, wait) } } } catch (e: Exception) { null }
        /** a way with no more points than it needs, for the wire */
        fun thin(r: FloatArray, most: Int = 190): FloatArray { val m = r.size / 2; if (m <= 2) return r; var tol = 0.2f; while (true) { val o = ArrayList<Float>(); o.add(r[0]); o.add(r[1]); var a = 0; var i = 1
            while (i < m - 1) { val dx = r[i * 2 + 2] - r[a * 2]; val dy = r[i * 2 + 3] - r[a * 2 + 1]; val l = max(1e-3f, hypot(dx, dy)); var off = 0f; for (j in a + 1..i) off = max(off, abs((r[j * 2] - r[a * 2]) * dy - (r[j * 2 + 1] - r[a * 2 + 1]) * dx) / l); if (off > tol || l > 60f) { o.add(r[i * 2]); o.add(r[i * 2 + 1]); a = i }; i++ }
            o.add(r[m * 2 - 2]); o.add(r[m * 2 - 1]); if (o.size / 2 <= most || tol > 6f) return if (o.size / 2 <= most) o.toFloatArray() else { val k = o.size / 2; FloatArray(most * 2) { q -> val j = (q / 2) * (k - 1) / (most - 1); o[j * 2 + (q and 1)] } }; tol *= 1.35f } }
        /** the way like a rubber band among the boats moored along the canal ([core/Navigator].moored) and between the walls: it gives way to both sides, and keeps its two ends */
        fun band(r: FloatArray, world: WorldMap): FloatArray {
            val f = Navigator.moored ?: return r; val m = r.size / 2; if (m < 2) return r; val len = FloatArray(m); for (i in 1 until m) len[i] = len[i - 1] + hypot(r[i * 2] - r[i * 2 - 2], r[i * 2 + 1] - r[i * 2 - 1]); val n = max(3, (len[m - 1] / 1.5f).toInt() + 1); val x = FloatArray(n); val y = FloatArray(n); run { var j = 0; for (i in 0 until n) { val q = len[m - 1] * i / (n - 1); while (j < m - 2 && len[j + 1] < q) j++; val u = ((q - len[j]) / max(1e-3f, len[j + 1] - len[j])).coerceIn(0f, 1f); x[i] = r[j * 2] + (r[j * 2 + 2] - r[j * 2]) * u; y[i] = r[j * 2 + 1] + (r[j * 2 + 3] - r[j * 2 + 1]) * u } }
            val tiles = HashSet<Int>(); val boxes = ArrayList<FloatArray>(); for (i in 0 until n step 8) { val (a, b) = world.tileCoords(x[i], y[i]); for (v in -1..1) for (u in -1..1) if (tiles.add((b + v) * 4096 + a + u)) world.tile(a + u, b + v)?.let { boxes.addAll(f(it)) } }
            val near = Array(n) { i -> boxes.filter { hypot(it[0] - x[i], it[1] - y[i]) < it[3] + 9f } }; val px = FloatArray(n); val py = FloatArray(n)
            for (pass in 0 until 60) { for (i in 0 until n) { px[i] = 0f; py[i] = 0f; if (i == 0 || i == n - 1) continue; val e = min(1f, min(i, n - 1 - i) / 5f)
                for (b in near[i]) { val c = cos(b[2]); val s = sin(b[2]); val dx = x[i] - b[0]; val dy = y[i] - b[1]; val u = dx * c + dy * s; val v = -dx * s + dy * c; val ou = abs(u) - b[3]; val ov = abs(v) - b[4]; if (ou > ROOM || ov > ROOM) continue; val gap = if (ou > 0f && ov > 0f) hypot(ou, ov) else max(ou, ov); val k = ROOM - gap; if (k <= 0f) continue
                    // out by the side one passes on, not over the bow
                    val sv = if (v >= 0f) 1f else -1f; px[i] += -s * sv * k * 0.4f * e; py[i] += c * sv * k * 0.4f * e }
                var wx = 0f; var wy = 0f; for (q in 0 until 12) { val a = q * 0.5236f; val c = cos(a); val s = sin(a); for (d in floatArrayOf(1.2f, 1.9f)) if (world.solid(x[i] + c * d, y[i] + s * d) > 0.45f) { wx -= c * (2.3f - d); wy -= s * (2.3f - d) } }; val wl = hypot(wx, wy); if (wl > 0.01f) { val k = min(0.5f, wl * 0.16f) / wl; px[i] += wx * k * e; py[i] += wy * k * e }
                px[i] += ((x[i - 1] + x[i + 1]) / 2f - x[i]) * 0.45f; py[i] += ((y[i - 1] + y[i + 1]) / 2f - y[i]) * 0.45f }
                for (i in 1 until n - 1) { x[i] += px[i].coerceIn(-0.6f, 0.6f); y[i] += py[i].coerceIn(-0.6f, 0.6f) } }
            return FloatArray(n * 2) { if (it % 2 == 0) x[it / 2] else y[it / 2] }
        }
        /** half a launch and some water, m */ private const val ROOM = 2.0f
        /** open water before a station's berths, where the lines are let go (world x, y); null: nowhere */
        fun before(site: Int, world: WorldMap): FloatArray? { val s = Station.sites[site]; for (room in floatArrayOf(5f, 3.4f, 2.4f, 1.6f)) for (y in floatArrayOf(15f, 18f, 21f, 12f, 9.5f, 8f, 7f, 6f)) for (x in floatArrayOf(0f, 7f, -7f, 14f, -14f, 22f, -22f, 30f, -30f)) { val a = s.wx(x, y); val b = s.wy(x, y); if ((0 until 12).all { k -> world.solid(a + cos(k * 0.5236f) * room, b + sin(k * 0.5236f) * room) < 0.1f } && (1..6).all { k -> val g = k / 7f; world.solid(a + (s.wx(s.launch[0], s.launch[1]) - a) * g, b + (s.wy(s.launch[0], s.launch[1]) - b) * g) < 0.3f }) return floatArrayOf(a, b) }; return null }
        /** the way there: from where it lies, out of [plan]; round the boats it is to tow. null: there is none */
        fun route(from: FloatArray, prizes: List<Prize>, end: FloatArray, plan: (Float, Float, Float, Float) -> FloatArray?, world: WorldMap? = null, solid: (Float, Float) -> Float): FloatArray? {
            val r = plan(from[0], from[1], end[0], end[1]) ?: return null; if (r.size < 4) return null; val o = ArrayList<Float>(); var i = 0
            while (i < r.size / 2) { val x0 = if (i == 0) from[0] else r[i * 2 - 2]; val y0 = if (i == 0) from[1] else r[i * 2 - 1]; val l = hypot(r[i * 2] - x0, r[i * 2 + 1] - y0); val k = max(1, (l / 2f).toInt()); val near = hypot(x0 - from[0], y0 - from[1]) < 40f; for (j in 1..(if (near) k else 1)) { val f = if (near) j / k.toFloat() else 1f; o.add(x0 + (r[i * 2] - x0) * f); o.add(y0 + (r[i * 2 + 1] - y0) * f) }; i++ }
            for (z in prizes) for (j in 0 until o.size / 2) { val c = cos(z.at[2]); val s = sin(z.at[2]); val dx = o[j * 2] - z.at[0]; val dy = o[j * 2 + 1] - z.at[1]; val u = dx * c + dy * s; val v = -dx * s + dy * c; val room = z.beam / 2f + 2.1f; if (abs(u) < z.len / 2f + 3f && abs(v) < room) for (sd in floatArrayOf(if (v >= 0f) 1f else -1f, if (v >= 0f) -1f else 1f)) { val q = sd * room; val x = z.at[0] + c * u - s * q; val y = z.at[1] + s * u + c * q; if (solid(x, y) < 0.3f) { o[j * 2] = x; o[j * 2 + 1] = y; break } } }
            val all = floatArrayOf(from[0], from[1]) + o.toFloatArray(); return thin(if (world != null) band(all, world) else all, 400)
        }
    }
}

/** somebody who came in on one of the boats of a [Convoy], from his seat to behind the station's door: up, to the rail, ashore, along the pontoon, in. Site frame */
class Ashore(private val way: StationLife.Companion.In, x: Float, y: Float, z: Float, yaw: Float, /** behind this line he is inside */ private val door: Float, /** hands behind his back */ val tied: Boolean) {
    val walk = Boarding().also { it.reset(x, y, z, yaw) }; val act = Act(); var step = 0; private set; private var t = 0f; private var all = 0f; val inside get() = step == 4
    private val l = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.030f, Grip.Kind.WRAP, slips = false); private val r = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.030f, Grip.Kind.WRAP, slips = false)
    /** [since]: how long ago he got up, by the server's clock; whoever comes late finds him where he is by now */
    fun update(dt: Float, since: Float, body: BodyPose?) {
        var go = min(dt, 0.1f); if (since - all > 0.7f) while (all < since - 0.05f && !inside) { one(0.05f); all += 0.05f } else { if (since > all) go = min(0.12f, dt * 1.05f) else go = dt * 0.95f; one(go); all += go }
        val a = act; walk.pose(a, null, r); a.left = null; a.right = null; a.stance = 0.25f; a.bend = 0.04f; a.lean = 0f; a.side = 0f; a.twist = 0f; a.lookYaw = 0.15f * sin(all * 0.7f); a.lookPitch = if (tied) 0.32f else 0.05f; a.clip = null; a.clipLegs = 0f; a.clipBack = 0f; a.reach = if (tied) 0.7f else 0.35f; if (tied) Custody.behind(a, l, r, true, body)
    }
    private fun one(dt: Float) {
        t += dt
        when (step) {
            0 -> if (t > 1.0f) { walk.walk(Boarding.Place.OWN, listOf(floatArrayOf(way.x, way.y[0], way.z[0]))); step = 1; t = 0f }
            1 -> if (!walk.walking && t > 0.2f) { walk.step(way.x, floatArrayOf(way.y[0], way.z[0]), floatArrayOf(way.y[1], way.z[1]), floatArrayOf(way.y[2], way.z[2]), floatArrayOf(way.y[3], way.z[3])); step = 2; t = 0f }
            2 -> if (!walk.hopping && !walk.walking && t > 1f) { walk.walk(Boarding.Place.OWN, way.on); step = 3; t = 0f }
            3 -> if (walk.y < door - 0.35f || !walk.walking && t > 1f) { step = 4; t = 0f }
        }
        walk.update(if (step == 3) dt * 0.90f else dt, Float.NaN, 0f)
    }
}
