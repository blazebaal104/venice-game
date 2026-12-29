// Who walks where on the quays of the Grand Canal. The whole coming and going was worked out beforehand (baker/TownMake): a play of ten minutes that starts again, in which
// nobody walks into a wall, into the water or into somebody else, and everybody enters and leaves where the boats cannot see. Here only the reading of it: where each one is
// and what they do follows from the time alone. So it costs nothing when nobody looks, and every player sees the same people. Who they are, what they wear and whether they come
// at all changes at every round, with the hour and the weather (core/TownLife). Pure.
package com.blazebaal.venice.core

import java.io.*
import kotlin.math.*

class TownPlan(input: InputStream) {
    /** a way over the ground: x y z of its corners, how it goes from there on, metres so far */
    class Way(val x: FloatArray, val y: FloatArray, val z: FloatArray, /** 0 level, 1 up steps, 2 down */ val gait: ByteArray, /** comes out of a shop's door; goes into one */ val doors: Int) {
        val n = x.size; val s = FloatArray(n); /** seconds at an ordinary pace, steps of the walk (cycles) */ val t = FloatArray(n); val c = FloatArray(n)
        init { for (i in 1 until n) { val d = hypot(x[i] - x[i - 1], y[i] - y[i - 1]); val g = gait[i - 1].toInt(); s[i] = s[i - 1] + d; t[i] = t[i - 1] + d / (if (g == 0) PACE else CLIMB); c[i] = c[i - 1] + (if (g == 0) d / STRIDE else max(abs(z[i] - z[i - 1]) / (2 * RISE), d / 1.6f)) } }
        val length get() = s[n - 1]
        fun seg(at: Float): Int { var a = 0; var b = n - 1; while (b - a > 1) { val m = (a + b) ushr 1; if (s[m] <= at) a = m else b = m }; return a }
        private fun part(i: Int, at: Float) = ((at - s[i]) / max(1e-5f, s[i + 1] - s[i])).coerceIn(0f, 1f)
        fun time(at: Float): Float { val i = seg(at); return t[i] + (t[i + 1] - t[i]) * part(i, at) }
        fun cycles(at: Float): Float { val i = seg(at); return c[i] + (c[i + 1] - c[i]) * part(i, at) }
        fun atTime(q: Float): Float { var a = 0; var b = n - 1; while (b - a > 1) { val m = (a + b) ushr 1; if (t[m] <= q) a = m else b = m }; return s[a] + (s[a + 1] - s[a]) * ((q - t[a]) / max(1e-5f, t[a + 1] - t[a])).coerceIn(0f, 1f) }
        /** x y z and the way it goes (unit) at [at] metres, [off] metres to its left */
        fun at(at: Float, off: Float, o: FloatArray) { val i = seg(at); val f = part(i, at); val p = max(0f, at - 0.45f); val q = min(length, at + 0.45f); val a = seg(p); val fa = part(a, p); val b = seg(q); val fb = part(b, q)
            var dx = x[b] + (x[b + 1] - x[b]) * fb - x[a] - (x[a + 1] - x[a]) * fa; var dy = y[b] + (y[b + 1] - y[b]) * fb - y[a] - (y[a + 1] - y[a]) * fa; val l = max(1e-5f, hypot(dx, dy)); dx /= l; dy /= l
            o[0] = x[i] + (x[i + 1] - x[i]) * f - dy * off; o[1] = y[i] + (y[i + 1] - y[i]) * f + dx * off; o[2] = z[i] + (z[i + 1] - z[i]) * f; o[3] = dx; o[4] = dy }
    }
    /** a halt: how far along, how long, which way they look meanwhile, what for (a [Doing]'s number); sitting: where the seat is */
    class Halt(val s: Float, val secs: Float, val yaw: Float, val what: Int, val sx: Float, val sy: Float, val sz: Float) { val sits get() = what in SITS }
    class Run(val id: Int, val way: Way, val off: Float, val t0: Float, /** of the ordinary pace */ val pace: Float, val man: Boolean, /** who comes first when there are few: 0..1 */ val rank: Float, /** whose hours they keep: core/TownLife.Hours */ val hours: Int, /** together with others: the same number, the same looks of the clock */ val group: Int, val load: Int, val halts: Array<Halt>) {
        /** what they do one after the other, four numbers each: which, from when, from which metre, to which */ val beats: FloatArray; /** seconds from coming to going */ val length: Float
        init { val b = ArrayList<Float>(); var t = 0f; var s = 0f; val rate = pace * PACE / 1.36f
            fun beat(k: Int, secs: Float, a: Float, e: Float) { b.add(k.toFloat()); b.add(t); b.add(a); b.add(e); t += secs }
            for ((i, h) in halts.withIndex()) { val stop = h.s - STOP_M; beat(MOVE, (way.time(stop) - way.time(s)) / pace, s, stop); beat(STOP, STOP_S / rate, stop, h.s); val o = FloatArray(5); way.at(h.s, off, o); val from = atan2(o[4], o[3]); val d = wrap(h.yaw - from)
                if (abs(d) > 0.12f) beat(TURN, turnSecs(d), from, from + d); if (h.sits) beat(SIT, SIT_S, i.toFloat(), h.yaw); beat(HOLD, h.secs, i.toFloat(), h.yaw); if (h.sits) beat(RISE_, SIT_S, i.toFloat(), h.yaw)
                if (abs(d) > 0.12f) beat(TURN, turnSecs(d), from + d, from); beat(START, START_S / rate, h.s, h.s + START_M); s = h.s + START_M }
            beat(MOVE, (way.time(way.length) - way.time(s)) / pace, s, way.length); length = t; beat(GONE, 0f, 0f, 0f); beats = b.toFloatArray() }
        var minX = 0f; var minY = 0f; var maxX = 0f; var maxY = 0f
        init { minX = way.x.min(); maxX = way.x.max(); minY = way.y.min(); maxY = way.y.max() }
    }
    /** how somebody stands at one moment; the two movements and how much of the second (names in [CLIPS]) */
    class Pose { var x = 0f; var y = 0f; var z = 0f; var yaw = 0f; var a = 0; var fa = 0f; var b = 0; var fb = 0f; var w = 0f; /** the halt they are at, -1 under way */ var halt = -1; /** seconds into it */ var since = 0f; var beat = 0; val o = FloatArray(5) }
    /** somebody who is there as long as the place is open: behind a stall, at a table */ class Post(val x: Float, val y: Float, val z: Float, val yaw: Float, val what: Int, val man: Boolean, val rank: Float, val hours: Int, val table: Int)
    val posts: Array<Post>; /** pigeons: x y z, how wide */ val flocks: Array<FloatArray>
    val period: Float; val runs: Array<Run>; val ways: Array<Way>
    /** from a vaporetto stop (its number in the layout) to the streets, for core/TownStops */ var exits: Map<Int, Way> = emptyMap()
    fun readExits(input: InputStream) { val d = DataInputStream(java.util.zip.InflaterInputStream(input).buffered()); val m = HashMap<Int, Way>(); repeat(d.readInt()) { val i = d.readInt(); val n = d.readUnsignedByte(); val x = FloatArray(n); val y = FloatArray(n); val z = FloatArray(n); val g = ByteArray(n); for (k in 0 until n) { x[k] = d.readFloat(); y[k] = d.readFloat(); z[k] = d.readFloat(); g[k] = d.readByte() }; m[i] = Way(x, y, z, g, 0) }; exits = m }
    init { val d = DataInputStream(java.util.zip.InflaterInputStream(input).buffered(1 shl 16)); require(d.readInt() == MAGIC) { "not a town plan" }; val x0 = d.readFloat(); val y0 = d.readFloat(); period = d.readFloat()
        ways = Array(d.readInt()) { val n = d.readUnsignedByte(); val dr = d.readUnsignedByte(); val x = FloatArray(n); val y = FloatArray(n); val z = FloatArray(n); val g = ByteArray(n); for (i in 0 until n) { x[i] = d.readUnsignedShort() / 24f + x0; y[i] = d.readUnsignedShort() / 24f + y0; z[i] = d.readUnsignedShort() / 2048f; g[i] = d.readByte() }; Way(x, y, z, g, dr) }
        runs = Array(d.readInt()) { id -> val w = ways[d.readUnsignedShort()]; val off = d.readByte() / 64f; val t0 = d.readUnsignedShort() / 100f; val pace = d.readUnsignedByte() / 160f; val f = d.readUnsignedByte(); val rank = d.readUnsignedByte() / 256f; val hours = d.readUnsignedByte(); val gr = d.readUnsignedShort()
            Run(id, w, off, t0, pace, f and 1 != 0, rank, hours, gr, f shr 4, Array((f shr 1) and 7) { val s = d.readUnsignedShort() / 100f; val secs = d.readUnsignedShort() / 100f; val yaw = d.readShort() / 10000f; val k = d.readUnsignedByte(); if (k in SITS) Halt(s, secs, yaw, k, d.readUnsignedShort() / 24f + x0, d.readUnsignedShort() / 24f + y0, d.readUnsignedShort() / 2048f) else Halt(s, secs, yaw, k, 0f, 0f, 0f) }) }
        posts = Array(d.readInt()) { val x = d.readUnsignedShort() / 24f + x0; val y = d.readUnsignedShort() / 24f + y0; Post(x, y, d.readUnsignedShort() / 2048f, d.readShort() / 10000f, d.readUnsignedByte(), d.readBoolean(), d.readUnsignedByte() / 256f, d.readUnsignedByte(), d.readUnsignedShort()) }
        flocks = Array(d.readInt()) { floatArrayOf(d.readUnsignedShort() / 24f + x0, d.readUnsignedShort() / 24f + y0, d.readUnsignedShort() / 2048f, d.readUnsignedByte() / 20f) } }

    /** which round of theirs is on at [now] (seconds since ever), and how far into it: null when they are not about */
    fun round(r: Run, now: Double): Long { val q = now - r.t0; return floor(q / period).toLong() }
    fun into(r: Run, now: Double): Float { val q = now - r.t0; return (q - floor(q / period) * period).toFloat() }
    /** false: not about. [t]: seconds since they came */
    fun pose(r: Run, t: Float, p: Pose): Boolean { if (t < 0f || t >= r.length) return false; val b = r.beats; var i = p.beat * 4; if (i + 4 >= b.size || b[i + 1] > t) i = 0; while (i + 5 < b.size && b[i + 5] <= t) i += 4; p.beat = i / 4
        val k = b[i].toInt(); val u = t - b[i + 1]; val end = b[i + 5]; val f = u / max(1e-4f, end - b[i + 1]); val o = p.o; p.w = 0f; p.halt = -1; p.b = 0; p.fb = 0f
        when (k) {
            MOVE -> { val s0 = b[i + 2]; val s1 = b[i + 3]; val s = r.way.atTime(r.way.time(s0) + u * r.pace); r.way.at(s, r.off, o); p.x = o[0]; p.y = o[1]; p.z = o[2]; p.yaw = atan2(o[4], o[3]); val j = r.way.seg(s); val g = r.way.gait[j].toInt()
                // the feet go with the ground; before a halt and after one the stride is stretched a little so that they arrive on the right foot
                val c0 = r.way.cycles(s0); val c1 = r.way.cycles(s1); val c = r.way.cycles(s) - c0; val first = i == 0; val last = i + 8 >= b.size; val all = c1 - c0; val q = if (last || all < 0.4f) 1f else max(1f, all.roundToInt().toFloat()) / all
                val ph = if (first && !last) 0.5f - (all - c) else 0.5f + c * q; p.a = g; p.fa = ph - floor(ph)
                val back = s - r.way.s[j]; val go = r.way.s[min(r.way.n - 1, j + 1)] - s; if (j > 0 && back < 0.3f && r.way.gait[j - 1].toInt() != g && s0 < r.way.s[j]) { p.b = r.way.gait[j - 1].toInt(); p.fb = p.fa; p.w = 0.5f - back / 0.6f } else if (go < 0.3f && j + 1 < r.way.n - 1 && r.way.gait[j + 1].toInt() != g && s1 > r.way.s[j + 1]) { p.b = r.way.gait[j + 1].toInt(); p.fb = p.fa; p.w = 0.5f - go / 0.6f } }
            STOP, START -> { val tr = if (k == STOP) STOPS else STARTS; val q = f * (tr.size - 1); val j = min(tr.size - 2, q.toInt()); val s = b[i + 2] + (tr[j] + (tr[j + 1] - tr[j]) * (q - j)); r.way.at(s, r.off, o); p.x = o[0]; p.y = o[1]; p.z = o[2]; p.yaw = atan2(o[4], o[3]); p.a = if (k == STOP) C_STOP else C_START; p.fa = f
                if (k == STOP && u < 0.2f) { p.b = 0; p.fb = (0.5f + u / 1.17f) % 1f; p.w = 1f - u / 0.2f } else if (k == START && end - t < 0.2f) { p.b = 0; p.fb = (0.5f - (end - t) / 1.17f + 1f) % 1f; p.w = 1f - (end - t) / 0.2f } else if (k == STOP && end - t < 0.25f) { p.b = C_IDLE; p.fb = 0f; p.w = 1f - (end - t) / 0.25f } else if (k == START && u < 0.25f) { p.b = C_IDLE; p.fb = 0f; p.w = 1f - u / 0.25f } }
            TURN -> { stand(r, p, i); val a = b[i + 2]; val e = b[i + 3]; val g = f * f * (3f - 2f * f); p.yaw = a + (e - a) * g; if (abs(e - a) > 0.5f) { p.a = if (e > a) C_LEFT else C_RIGHT; p.fa = f; val m = min(u, end - t); if (m < 0.15f) { p.b = C_IDLE; p.fb = 0f; p.w = 1f - m / 0.15f } } else { p.a = C_IDLE; p.fa = 0f } }
            else -> { val h = r.halts[b[i + 2].toInt()]; p.yaw = h.yaw; p.halt = b[i + 2].toInt(); if (h.sits) { p.x = h.sx; p.y = h.sy; p.z = h.sz; if (k == HOLD) { p.since = u; p.a = C_SITS; p.fa = 0f; val m = min(u, end - t); if (m < 0.35f) { p.b = if (u < m + 1e-3f) C_DOWN else C_UP; p.fb = if (p.b == C_DOWN) 1f else 0f; p.w = 1f - m / 0.35f } } else { p.since = if (k == SIT) 0f else h.secs; p.a = if (k == SIT) C_DOWN else C_UP; p.fa = f; val m = if (k == SIT) u else end - t; if (m < 0.25f) { p.b = C_IDLE; p.fb = 0f; p.w = 1f - m / 0.25f; /* the standing pose belongs in front of the seat, not on it */ p.x += cos(h.yaw) * SEAT_OUT * p.w; p.y += sin(h.yaw) * SEAT_OUT * p.w } } }
                else { stand(r, p, i); p.yaw = h.yaw; p.since = u; p.a = C_HOLD; p.fa = 0f; val m = min(u, end - t); if (m < 0.4f) { p.b = C_IDLE; p.fb = 0f; p.w = 1f - m / 0.4f } } }
        }
        return true }
    private fun stand(r: Run, p: Pose, i: Int) { var j = i; while (r.beats[j].toInt() != STOP) j -= 4; r.way.at(r.beats[j + 3], r.off, p.o); p.x = p.o[0]; p.y = p.o[1]; p.z = p.o[2] }

    companion object {
        const val MAGIC = 0x54504C33
        /** m/s at an ordinary pace, on steps; metres of two steps; a step's height */ const val PACE = 1.22f; const val CLIMB = 0.62f; const val STRIDE = 1.665f; const val RISE = 0.15f
        const val STOP_M = 1.38f; const val STOP_S = 1.533f; const val START_M = 1.585f; const val START_S = 1.867f; const val SIT_S = 2.233f; /** how far before the seat's middle they stand up */ const val SEAT_OUT = 0.44f
        const val MOVE = 0; const val STOP = 1; const val TURN = 2; const val HOLD = 3; const val START = 4; const val SIT = 5; const val RISE_ = 6; const val GONE = 7
        /** the movements a [Pose] names; what somebody at a halt does is for core/TownLife to say (C_HOLD, C_SITS) */
        val CLIPS = arrayOf("walk", "up", "down", "stop", "start", "idle", "turnl", "turnr", "sitdown", "situp", "", ""); const val C_STOP = 3; const val C_START = 4; const val C_IDLE = 5; const val C_LEFT = 6; const val C_RIGHT = 7; const val C_DOWN = 8; const val C_UP = 9; const val C_HOLD = 10; const val C_SITS = 11
        /** what a halt is for */ const val LOOK = 0; const val CHAT = 1; const val BUY = 2; const val WAIT = 3; const val SERVE = 4; const val LOADS = 5; const val SHOP = 6; const val EAT = 8; const val DRINK = 9; const val BENCH = 10; val SITS = EAT..BENCH
        /** what they carry along: core/TownLife shows it */ const val L_NONE = 0; const val L_BAG = 1; const val L_TROLLEY = 2; const val L_TRAY = 3
        /** metres come at even times through the clips that walk off and stop (tools/town/moves.py) */ val STOPS = floatArrayOf(0f, 0.068f, 0.148f, 0.229f, 0.313f, 0.398f, 0.479f, 0.550f, 0.617f, 0.680f, 0.742f, 0.814f, 0.885f, 0.962f, 1.042f, 1.105f, 1.158f, 1.198f, 1.232f, 1.263f, 1.294f, 1.326f, 1.356f, STOP_M)
        val STARTS = floatArrayOf(0f, 0.005f, 0.012f, 0.015f, 0.023f, 0.031f, 0.040f, 0.049f, 0.062f, 0.081f, 0.104f, 0.135f, 0.181f, 0.237f, 0.308f, 0.393f, 0.480f, 0.568f, 0.648f, 0.721f, 0.803f, 0.886f, 0.988f, 1.091f, 1.198f, 1.300f, 1.402f, 1.496f, START_M)
        fun wrap(a: Float): Float { var v = a; val p = PI.toFloat(); while (v > p) v -= 2 * p; while (v < -p) v += 2 * p; return v }
        fun turnSecs(d: Float) = if (abs(d) > 0.5f) 0.75f + 0.12f * abs(d) else 0.4f
    }
}
