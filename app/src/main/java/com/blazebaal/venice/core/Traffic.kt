// The boats of the city, the same for everybody. Nobody runs them and nobody sends them: every boat lives in
// rounds of a number of seconds that divides the hour, each one of its trips from its berth back to it, or a while tied up, so where it is follows from
// the server's clock alone. The trips are made on the build machine (baker/TrafficBake.kt) by sailing them on the game's own
// map, clear of the banks, the piers, the bridges, the moored boats and of each other, and stored in assets/traffic/loops.bin.
//
// What a loop doesn't know is the players. A boat that has to mind one leaves its timetable by two numbers only: how late it
// is (tau, seconds) and how far to the right of its line (d, metres). It stays on water that was checked, whatever happens,
// and two numbers are little to send. Who decides them, and how a boat gets back into its timetable: core/NpcRunner.
package com.blazebaal.venice.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Random
import kotlin.math.*

class Traffic(val version: Int, val loops: Array<Loop>) {
    /** one trip of a boat, from its berth back to it: the way, one knot after the other ([t] s after casting off), and the moments ([waits], s into the round) at which it may leave */
    class Trip(val waits: FloatArray, val t: FloatArray, val x: FloatArray, val y: FloatArray, val h: FloatArray, val v: FloatArray, val left: FloatArray, val right: FloatArray) {
        private var hint = 0
        /** the knot before [u] seconds under way */
        fun at(u: Float): Int {
            var i = hint; val n = t.size - 1
            if (i >= n || t[i] > u || t[i + 1] < u) { if (i + 2 <= n && t[min(i + 1, n)] <= u && t[i + 2] >= u) i++ else { var a = 0; var b = n; while (b - a > 1) { val m = (a + b) ushr 1; if (t[m] <= u) a = m else b = m }; i = a } }
            hint = i; return i
        }
    }
    /** a boat. [variant]: the hull it was sailed with (BoatCatalog); [period]: its rounds, s, each a trip or a while at the berth; [phase] s; [seed]: with the round it
     *  decides what the boat does that time (plan). All its trips, at all their moments, keep clear of all those of all the others, so whatever each of them does they never meet */
    class Loop(val variant: Int, val period: Int, val phase: Float, val seed: Int, val speeder: Boolean, val trips: Array<Trip>) {
        var id = 0; /** every trip at every moment it may leave, in order: the trip, when it leaves, when it is home again */ val go = trips.indices.flatMap { t -> trips[t].waits.map { floatArrayOf(t.toFloat(), it, it + trips[t].t.last()) } }.sortedBy { it[1] }.toTypedArray()
        val minX = trips.minOf { it.x.min() }; val maxX = trips.maxOf { it.x.max() }; val minY = trips.minOf { it.y.min() }; val maxY = trips.maxOf { it.y.max() }
    }
    /** where a boat is: h its heading, v its speed (m/s), left and right the free water beside its middle line; active: under way today, else tied up with nobody aboard */
    class Pose { var x = 0f; var y = 0f; var h = 0f; var v = 0f; var left = 0f; var right = 0f; var active = false; var round = 0L; var tied = false }

    init { for ((i, l) in loops.withIndex()) l.id = i }

    /** boat [l] at [ms] (the server's clock), [tau] seconds behind its timetable and [d] metres to the right of its line */
    fun pose(l: Loop, ms: Double, tau: Double, d: Float, out: Pose) {
        val s = ms / 1000.0 - tau - l.phase; val r = floor(s / l.period); val c = (s - r * l.period).toFloat()
        out.round = r.toLong(); val p = plan(l, out.round); out.active = p.isNotEmpty(); var g = if (p.isEmpty()) null else l.go[p[0]]; for (i in p) if (l.go[i][1] <= c) g = l.go[i]
        along(l.trips[g?.get(0)?.toInt() ?: 0], if (g != null) c - g[1] else 0f, d, out)
    }
    /** [w] seconds into trip [l] */
    fun along(l: Trip, w: Float, d: Float, out: Pose) {
        val u = w.coerceIn(0f, l.t.last())
        val i = l.at(u); val j = min(i + 1, l.t.size - 1); val T = max(1e-3f, l.t[j] - l.t[i]); val k = ((u - l.t[i]) / T).coerceIn(0f, 1f)
        val k2 = k * k; val k3 = k2 * k; val a = 2 * k3 - 3 * k2 + 1; val b = (k3 - 2 * k2 + k) * T; val e = -2 * k3 + 3 * k2; val g = (k3 - k2) * T
        val hi = l.h[i]; val hj = l.h[j]
        out.x = a * l.x[i] + b * l.v[i] * cos(hi) + e * l.x[j] + g * l.v[j] * cos(hj); out.y = a * l.y[i] + b * l.v[i] * sin(hi) + e * l.y[j] + g * l.v[j] * sin(hj)
        out.h = wrap(hi + wrap(hj - hi) * k); out.tied = w <= 0f || w >= l.t.last(); out.v = if (out.tied) 0f else l.v[i] + (l.v[j] - l.v[i]) * k
        out.left = l.left[i] + (l.left[j] - l.left[i]) * k; out.right = l.right[i] + (l.right[j] - l.right[i]) * k
        if (d != 0f) { out.x += sin(out.h) * d; out.y -= cos(out.h) * d }
    }

    private class Said(val round: Long, val plan: IntArray); private val said = arrayOfNulls<Said>(loops.size)
    /** what boat [l] does in its [round]: which of its departures (Loop.go), one after the other; none: it stays in. Most go out in the rush, few in the night. The luck
     *  of the round is the same on every phone and never the same twice, so neither is the traffic */
    fun plan(l: Loop, round: Long): IntArray {
        val o = if (l.id < said.size) said[l.id] else null; if (o != null && o.round == round) return o.plan
        var z = (round * 1000003L + l.seed) * -7046029254386353131L; fun luck(): Float { z += -7046029254386353131L; var q = z; q = (q xor (q ushr 30)) * -4658895280553007687L; q = (q xor (q ushr 27)) * -7723592293110705685L; q = q xor (q ushr 31); return (q ushr 40).toInt() / 16777216f }
        val p = ArrayList<Int>()
        if (luck() < .92f * busy(hourOf(((round * l.period + l.phase) * 1000.0).toLong()))) { var c = 0f; while (true) { val a = l.go.indexOfFirst { it[1] >= c }; if (a < 0) break; var b = a; while (b + 1 < l.go.size && l.go[b + 1][1] < l.go[a][1] + 130f) b++; val k = a + (luck() * (b - a + 1)).toInt().coerceAtMost(b - a); p.add(k); c = l.go[k][2] + 14f } }
        val r = p.toIntArray(); if (l.id < said.size) said[l.id] = Said(round, r); return r
    }
    /** the loops that come within [r] metres of (x, y) at all: a quick sieve, by their boxes */
    fun around(x: Float, y: Float, r: Float, out: MutableList<Loop>) { for (l in loops) if (x > l.minX - r && x < l.maxX + r && y > l.minY - r && y < l.maxY + r) out.add(l) }

    fun write(o: DataOutputStream) {
        o.writeInt(MAGIC); o.writeInt(version); o.writeShort(loops.size)
        for (l in loops) {
            o.writeShort(l.variant); o.writeShort(l.period); o.writeFloat(l.phase); o.writeInt(l.seed); o.writeBoolean(l.speeder); o.writeByte(l.trips.size)
            // column by column: they pack better so
            for (k in l.trips) { o.writeByte(k.waits.size); for (q in k.waits) o.writeFloat(q); o.writeShort(k.t.size)
                var p = 0; for (q in k.t) { val n = (q * 50f).roundToInt(); o.writeShort(n - p); p = n }
                p = 0; for (q in k.x) { val n = (q * 32f).roundToInt(); o.writeInt(n - p); p = n }
                p = 0; for (q in k.y) { val n = (q * 32f).roundToInt(); o.writeInt(n - p); p = n }
                for (q in k.h) o.writeShort((wrap(q) * 10000f).roundToInt()); for (q in k.v) o.writeShort((q * 1000f).roundToInt()); for (q in k.left) o.writeByte((q * 8f).toInt().coerceIn(0, 255)); for (q in k.right) o.writeByte((q * 8f).toInt().coerceIn(0, 255)) }
        }
    }

    companion object {
        const val MAGIC = 0x54524633; const val HOUR = 3600
        const val ASSET = "traffic/loops.bin"
        fun read(i: DataInputStream): Traffic? {
            if (i.readInt() != MAGIC) return null; val ver = i.readInt(); val n = i.readUnsignedShort()
            return Traffic(ver, Array(n) {
                val va = i.readUnsignedShort(); val pe = i.readUnsignedShort(); val ph = i.readFloat(); val se = i.readInt(); val sp = i.readBoolean()
                Loop(va, pe, ph, se, sp, Array(i.readUnsignedByte()) { val w = FloatArray(i.readUnsignedByte()) { i.readFloat() }; val k = i.readUnsignedShort()
                    var p = 0; val t = FloatArray(k) { p += i.readUnsignedShort(); p / 50f }; p = 0; val x = FloatArray(k) { p += i.readInt(); p / 32f }; p = 0; val y = FloatArray(k) { p += i.readInt(); p / 32f }
                    Trip(w, t, x, y, FloatArray(k) { i.readShort() / 10000f }, FloatArray(k) { i.readShort() / 1000f }, FloatArray(k) { i.readUnsignedByte() / 8f }, FloatArray(k) { i.readUnsignedByte() / 8f }) }) })
        }
        fun wrap(a: Float): Float { var d = a; while (d > PI) d -= (2 * PI).toFloat(); while (d < -PI) d += (2 * PI).toFloat(); return d }
        private val ROME = java.util.TimeZone.getTimeZone("Europe/Rome")
        /** the hour in Venice, with its minutes: the same on every phone, wherever it is and whatever its own clock says */
        fun hourOf(ms: Long): Float { val l = ms + ROME.getOffset(ms); return ((l % 86_400_000L) / 3_600_000.0).toFloat() }
        private val RUSH = floatArrayOf(.45f, .45f, .45f, .45f, .45f, .5f, .75f, 1f, 1f, 1f, .87f, .85f, .85f, .85f, .85f, .87f, .95f, 1f, 1f, 1f, .75f, .7f, .65f, .55f)
        /** how much of the city's traffic is out at [h] o'clock: all of it in the morning and evening rush, under half in the night */
        fun busy(h: Float): Float { val i = h.toInt().coerceIn(0, 23); val f = h - i; return RUSH[i] + (RUSH[(i + 1) % 24] - RUSH[i]) * f }
        /** distance between two hulls (centre, heading, half length and beam each), as rounded boxes; below 0 they overlap */
        fun gap(x: Float, y: Float, h: Float, l: Float, b: Float, ox: Float, oy: Float, oh: Float, ol: Float, ob: Float): Float {
            val p = max(0f, l - b); val q = max(0f, ol - ob); val dx = ox - x; val dy = oy - y; val far = hypot(dx, dy) - p - q; if (far > 25f) return far - b - ob
            val ax = -cos(h) * p; val ay = -sin(h) * p; val cx = dx - cos(oh) * q; val cy = dy - sin(oh) * q; val ex = dx + cos(oh) * q; val ey = dy + sin(oh) * q
            fun ps(px: Float, py: Float, sx: Float, sy: Float, tx: Float, ty: Float): Float { val vx = tx - sx; val vy = ty - sy; val l2 = vx * vx + vy * vy; val k = if (l2 < 1e-6f) 0f else (((px - sx) * vx + (py - sy) * vy) / l2).coerceIn(0f, 1f); return hypot(px - sx - vx * k, py - sy - vy * k) }
            fun side(px: Float, py: Float, sx: Float, sy: Float, tx: Float, ty: Float) = (tx - sx) * (py - sy) - (ty - sy) * (px - sx)
            if (side(cx, cy, ax, ay, -ax, -ay) * side(ex, ey, ax, ay, -ax, -ay) < 0f && side(ax, ay, cx, cy, ex, ey) * side(-ax, -ay, cx, cy, ex, ey) < 0f) return -b - ob
            return min(min(ps(ax, ay, cx, cy, ex, ey), ps(-ax, -ay, cx, cy, ex, ey)), min(ps(cx, cy, ax, ay, -ax, -ay), ps(ex, ey, ax, ay, -ax, -ay))) - b - ob
        }
    }
}

/** Who is on a boat of the traffic today, and in which colours: from its number and the day, so everybody sees the same people. */
class TrafficFolk(private val catalog: BoatCatalog) {
    /** what is drawn and touched: the hull, its half length, and the pose's array (NpcBoats.pose layout) with everybody aboard already in it */
    class Crew(val round: Long, val variant: BoatCatalog.Variant, val pose: FloatArray)
    private val now = HashMap<Int, Crew>()
    fun of(t: Traffic, l: Traffic.Loop, round: Long): Crew {
        now[l.id]?.let { if (it.round == round) return it }
        // whoever takes it out keeps it until it has lain at its berth for a round with nobody aboard
        var since = round; var n = 0; while (n++ < 9 && t.plan(l, since).isNotEmpty()) since--
        val ms = ((round * l.period + l.phase) * 1000.0).toLong(); val day = (ms + 3_600_000L) / 86_400_000L; val r = Random(l.id * 7919L + day * 104729L + 17L); r.nextInt(); val made = catalog.variants[l.variant]
        // the same hull in another paint, never another size: it was measured for its way
        val same = catalog.variants.filter { it.model == made.model && !it.covered && abs(it.len - made.len) < 0.05f && abs(it.beam - made.beam) < 0.05f }; val police = PoliceFleet.sails(catalog, l.id, made); val v = police ?: if (same.isEmpty()) made else same[r.nextInt(same.size)]; r.setSeed(l.id * 7919L + since * 15485863L + 5L); r.nextInt()
        val hour = (Traffic.hourOf(ms)).toInt(); var type = NpcCatalog.pick(hour, r); var k = 0
        while (k++ < 60 && NpcCatalog.boatsFor(type.role).none { it.first == v.base }) type = NpcCatalog.pick((6 + k) % 24, r)
        val aboard = PoliceFleet.crew(v, listOf(type, NpcCatalog.pick(hour, r))) ?: NpcBoats.seat(v, type, r); val p = FloatArray(6 + aboard.size * NpcBoats.RIDER_F); p[3] = v.id.toFloat(); p[5] = aboard.size.toFloat()
        for ((i, q) in aboard.withIndex()) { val b = 6 + i * NpcBoats.RIDER_F; p[b] = if (q.stand) 1f else 0f; p[b + 1] = q.x; p[b + 2] = q.y; p[b + 3] = q.z; p[b + 4] = q.yaw; p[b + 5] = q.type.shirt.toFloat(); p[b + 6] = q.type.trousers.toFloat(); p[b + 7] = q.type.skin.toFloat(); p[b + 8] = q.type.hair.toFloat() }
        return Crew(round, v, p).also { now[l.id] = it }
    }
}
