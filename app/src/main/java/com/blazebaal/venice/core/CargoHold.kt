// The mototopo's hold: where each piece is stowed, what the sum of them does to the boat (deeper, listing, trimmed,
// slower to answer), and what hard turns and knocks do to them. A piece holds by friction; past it, it slides, runs into
// the bulwark or its neighbour, the ones on top fall off, the tall ones topple - and each blow costs what it breaks.
// Boat frame: metres, x to the bow, y to port, z from the light waterline (tools/blender/jobs/cargo_boat.py). Pure maths.
package com.blazebaal.venice.core

import kotlin.math.*

class CargoHold {
    companion object {
        const val FLOOR = 0.02f; const val AFT = -2.52f; const val FORE = 2.98f
        /** the stow leaves the aft end free: people come aboard there */
        const val GATE = -2.15f; const val STOW_AFT = -1.62f
        const val G = 9.81f
        /** the light boat (kg), the square metres it floats on, how stiff it is to heel and to trim (m) */
        const val LIGHT = 6500f; const val WATER = 24f; const val GM = 0.75f; const val GML = 13f
        /** the clear half breadth between the stringers */
        fun half(x: Float) = when { x < 1.2f -> 1.15f; else -> 1.15f - 0.235f * ((x - 1.2f) / 1.78f).coerceIn(0f, 1f).pow(1.4f) }
        fun stackTop(items: List<Cargo.Kind>): Float { var t = 0f; for ((k, n) in items.groupingBy { it }.eachCount()) t = max(t, k.h * min(k.stack, n)); return t }
        fun fits(items: List<Cargo.Kind>) = plan(items) != null

        /** the slots, in the order the pieces go aboard (crane goods first, from the bow aft): x, y, z of each one's foot, its yaw; null: too much */
        fun plan(items: List<Cargo.Kind>): List<FloatArray>? {
            class Col(val k: Cargo.Kind, val ids: List<Int>)
            val cols = ArrayList<Col>()
            for ((k, l) in items.withIndex().groupBy { it.value }) for (c in l.chunked(k.stack)) cols.add(Col(k, c.map { it.index }))
            cols.sortWith(compareByDescending<Col> { it.k.crane }.thenByDescending { it.k.kg * it.ids.size })
            // two files, port and starboard, a lane between. What the crane brings goes in pairs, one each side; a heavy odd
            // one in the middle, or the boat would list. What people carry goes aft of it, where the boat stays level
            val used = floatArrayOf(0f, 0f); val moment = floatArrayOf(0f, 0f); val put = ArrayList<Triple<Col, Int, Float>>(); val room = FORE - 0.10f - STOW_AFT
            fun kg(c: Col) = c.k.kg * c.ids.size
            var n = 0
            while (n < cols.size && cols[n].k.crane) {
                val c = cols[n]; val d = cols.getOrNull(n + 1)?.takeIf { it.k.crane && kg(it) > 0.6f * kg(c) }; val u = max(used[0], used[1])
                if (d == null && c.k.kg < 200f) break
                if (d != null) { put.add(Triple(c, 0, u)); put.add(Triple(d, 1, u)); used[0] = u + c.k.l + 0.06f; used[1] = u + d.k.l + 0.06f; moment[0] += kg(c); moment[1] += kg(d); n += 2 }
                else { put.add(Triple(c, 2, u)); used[0] = u + c.k.l + 0.06f; used[1] = used[0]; n++ }
            }
            for (c in cols.drop(n)) {
                val s = if (used[0] + c.k.l > room) 1 else if (used[1] + c.k.l > room) 0 else if (moment[0] <= moment[1]) 0 else 1
                put.add(Triple(c, s, used[s])); used[s] += c.k.l + 0.06f; moment[s] += kg(c)
            }
            if (max(used[0], used[1]) - 0.06f > room) return null
            val out = arrayOfNulls<FloatArray>(items.size)
            // the whole of it as near the middle as it goes
            val fore = min(FORE - 0.10f, 0.45f + max(used[0], used[1]) / 2f).coerceAtLeast(STOW_AFT + max(used[0], used[1]) - 0.06f)
            for ((c, s, u) in put) {
                val x = fore - u - c.k.l / 2f; val y = if (s == 2) 0f else (half(x + c.k.l / 2f) - c.k.w / 2f - 0.02f) * (if (s == 0) 1f else -1f)
                for ((q, i) in c.ids.withIndex()) out[i] = floatArrayOf(x, y, FLOOR + q * c.k.h, if (s == 1) PI.toFloat() else 0f)
            }
            return out.map { it!! }
        }
        fun matrix(x: Float, y: Float, z: Float, yaw: Float, tx: Float, ty: Float, hw: Float, hl: Float, out: FloatArray) {
            // R = Rx(tx) * Ry(-ty) * Rz(yaw); the foot's pivot: the edge on the low side
            val py = if (tx > 0f) -hw else if (tx < 0f) hw else 0f; val px = if (ty > 0f) -hl else if (ty < 0f) hl else 0f
            val ca = cos(tx); val sa = sin(tx); val cb = cos(-ty); val sb = sin(-ty); val c = cos(yaw); val s = sin(yaw)
            val m00 = cb; val m02 = sb; val m10 = sa * sb; val m11 = ca; val m12 = -sa * cb; val m20 = -ca * sb; val m21 = sa; val m22 = ca * cb
            out[0] = m00 * c; out[1] = m10 * c + m11 * s; out[2] = m20 * c + m21 * s; out[3] = 0f
            out[4] = -m00 * s; out[5] = -m10 * s + m11 * c; out[6] = -m20 * s + m21 * c; out[7] = 0f
            out[8] = m02; out[9] = m12; out[10] = m22; out[11] = 0f
            out[12] = x + px - m00 * px; out[13] = y + py - (m10 * px + m11 * py); out[14] = z - (m20 * px + m21 * py); out[15] = 1f
        }
    }

    class Piece(val kind: Cargo.Kind, val slot: FloatArray) {
        var x = slot[0]; var y = slot[1]; var z = slot[2]; var yaw = slot[3]
        var vx = 0f; var vy = 0f; var vz = 0f
        /** leaning over (rad): about the boat's length (+ the top goes to starboard) and across it (+ the top goes aft) */
        var tiltX = 0f; var tiltY = 0f; var toppled = 0; var fell = false
        /** 1 as new .. 0 ruined */
        var whole = 1f
        var aboard = false
        /** the one under it, null: the floor */
        var on: Piece? = null
        val hl get() = kind.l / 2f; val hw get() = kind.w / 2f
    }
    val pieces = ArrayList<Piece>()
    fun set(items: List<Cargo.Kind>) {
        pieces.clear(); val p = plan(items) ?: return
        for ((i, k) in items.withIndex()) pieces.add(Piece(k, p[i]))
        for (a in pieces) a.on = pieces.firstOrNull { it.kind === a.kind && it.slot[0] == a.slot[0] && it.slot[1] == a.slot[1] && abs(it.slot[2] + it.kind.h - a.slot[2]) < 0.01f }
    }

    // ---- what it weighs on the boat
    var kg = 0f; private set
    /** metres deeper, the list (+ port side up) and the trim (+ bow up) it settles at (rad) */
    var sink = 0f; private set; var list = 0f; private set; var trim = 0f; private set
    /** how much more there is to push, stop and turn (1 empty) */
    val mass get() = 1f + kg / LIGHT
    /** how high the load stands in the boat's own frame */
    var top = 0f; private set
    fun weigh() {
        var m = 0f; var mx = 0f; var my = 0f; var t = 0f
        for (p in pieces) if (p.aboard) { m += p.kind.kg; mx += p.kind.kg * p.x; my += p.kind.kg * p.y; t = max(t, p.z + p.kind.h * cos(p.tiltX) * cos(p.tiltY)) }
        kg = m; top = t; sink = m / (1000f * WATER)
        list = (-my / ((LIGHT + m) * GM)).coerceIn(-0.16f, 0.16f); trim = (-mx / ((LIGHT + m) * GML)).coerceIn(-0.05f, 0.05f)
    }
    /** how whole the load is, by the worth of each piece (what breaks easily is worth more) */
    fun whole(): Float { var a = 0f; var b = 0f; for (p in pieces) { val w = 0.3f + p.kind.fragile; a += w * p.whole; b += w }; return if (b == 0f) 1f else a / b }

    /** something moved this step (0..1: how badly), for the sound and the warning */
    var moved = 0f; private set
    /** the hardest blow of this step (m/s) */
    var blow = 0f; private set
    private fun hurt(p: Piece, v: Float, care: Float) {
        if (v < 0.35f) return
        blow = max(blow, v); p.whole = (p.whole - p.kind.fragile * care * 0.17f * (v - 0.35f)).coerceAtLeast(0f)
    }

    /** [ax], [ay]: the boat's acceleration in its own frame (m/s2), [roll] (+ port up), [pitch] (+ bow up); [knock]: a blow taken this step (m/s) */
    fun step(dt: Float, ax: Float, ay: Float, roll: Float, pitch: Float, knock: Float, grip: Float, care: Float) {
        moved = 0f; blow = 0f
        if (dt <= 0f || pieces.isEmpty()) return
        // what the goods feel: the opposite of what the boat does, and the slope
        val fx = -ax - G * pitch; val fy = -ay - G * roll; val f = hypot(fx, fy)
        for (p in pieces) if (p.aboard) {
            if (knock > 1.5f) hurt(p, 0.35f + (knock - 1.5f) * 0.10f, care)
            var mu = 0.42f + grip; if (p.on != null) mu *= 0.92f
            val hold = mu * G
            val v = hypot(p.vx, p.vy)
            if (p.toppled == 0) {
                if (v < 1e-3f) { if (f > hold) { p.vx = fx * (1f - hold / f) * dt; p.vy = fy * (1f - hold / f) * dt } else { p.vx = 0f; p.vy = 0f } }
                else {
                    p.vx += fx * dt; p.vy += fy * dt; val n = hypot(p.vx, p.vy); val k = max(0f, n - hold * dt) / max(n, 1e-4f); p.vx *= k; p.vy *= k
                }
            } else { p.vx = 0f; p.vy = 0f }
            p.x += p.vx * dt; p.y += p.vy * dt
            // the ones on top ride along
            var u = p; while (true) { val o = pieces.firstOrNull { it.on === u } ?: break; o.x += p.vx * dt; o.y += p.vy * dt; u = o }
            moved = max(moved, hypot(p.vx, p.vy))
            // give a little on their feet; a tall one goes over when the push beats its base (straps and stakes help)
            val sx = p.hl; val sy = p.hw; val hh = p.kind.h / 2f
            if (p.toppled == 0) {
                val slim = p.kind.h / (2f * sy)
                p.tiltX += ((-fy / G * 0.035f * slim).coerceIn(-0.09f, 0.09f) - p.tiltX) * min(1f, dt * 5f); p.tiltY += ((-fx / G * 0.02f * slim).coerceIn(-0.06f, 0.06f) - p.tiltY) * min(1f, dt * 5f)
                if (p.kind.h > 1.6f && abs(fy) > G * sy / hh * (1.7f + 2.8f * grip)) { p.toppled = if (fy > 0f) -1 else 1; hurt(p, 2.2f, care) }
            } else p.tiltX += (p.toppled * lean(p) - p.tiltX) * min(1f, dt * 3f)
            // falling
            if (p.fell) {
                p.vz -= G * dt; p.z += p.vz * dt
                if (p.z <= FLOOR) { hurt(p, -p.vz * 0.7f, care); p.z = FLOOR; p.vz = 0f; p.fell = false }
            }
            // the bulwarks and the bulkheads
            val lim = half(p.x + p.hl) - p.hw
            if (abs(p.y) > lim) { hurt(p, abs(p.vy), care); p.y = lim * sign(p.y); p.vy *= -0.15f }
            if (p.x + sx > FORE) { hurt(p, abs(p.vx), care); p.x = FORE - sx; p.vx *= -0.15f }
            if (p.x - sx < AFT) { hurt(p, abs(p.vx), care); p.x = AFT + sx; p.vx *= -0.15f }
        }
        // each other
        for (i in pieces.indices) for (j in i + 1 until pieces.size) {
            val a = pieces[i]; val b = pieces[j]; if (!a.aboard || !b.aboard || a.on === b || b.on === a) continue
            if (a.z + a.kind.h <= b.z + 0.02f || b.z + b.kind.h <= a.z + 0.02f) continue
            val ox = a.hl + b.hl - abs(a.x - b.x); val oy = a.hw + b.hw - abs(a.y - b.y); if (ox <= 0f || oy <= 0f) continue
            val wa = b.kind.kg / (a.kind.kg + b.kind.kg)
            if (ox < oy) {
                val s = if (a.x >= b.x) 1f else -1f; val rel = (b.vx - a.vx) * s; shove(a, s * ox * wa, 0f); shove(b, -s * ox * (1f - wa), 0f)
                if (rel > 0f) { hurt(a, rel, care); hurt(b, rel, care); val m = (a.vx * a.kind.kg + b.vx * b.kind.kg) / (a.kind.kg + b.kind.kg); a.vx = m; b.vx = m }
            } else {
                val s = if (a.y >= b.y) 1f else -1f; val rel = (b.vy - a.vy) * s; shove(a, 0f, s * oy * wa); shove(b, 0f, -s * oy * (1f - wa))
                if (rel > 0f) { hurt(a, rel, care); hurt(b, rel, care); val m = (a.vy * a.kind.kg + b.vy * b.kind.kg) / (a.kind.kg + b.kind.kg); a.vy = m; b.vy = m }
            }
        }
        // off the edge of the one below
        for (p in pieces) { val o = p.on ?: continue; if (p.aboard && (o.fell || abs(p.x - o.x) > o.hl * 0.9f || abs(p.y - o.y) > o.hw * 0.9f)) { p.on = null; p.fell = true; p.vz = 0f; moved = max(moved, 1f) } }
        for (p in pieces) if (p.aboard) { val l = half(p.x + p.hl) - p.hw; p.y = p.y.coerceIn(-l, l); p.x = p.x.coerceIn(AFT + p.hl, FORE - p.hl) }
        weigh()
    }
    private fun shove(p: Piece, dx: Float, dy: Float) { p.x += dx; p.y += dy; for (o in pieces) if (o.on === p) shove(o, dx, dy) }
    /** how far a toppled one leans: until its edge finds the bulwark's rail (.80 up) or the load across the lane */
    private fun lean(p: Piece): Float { val side = -p.toppled.toFloat(); val gap = (1.24f - side * p.y - p.hw).coerceIn(0.03f, 1.6f); return atan2(gap, 0.86f).coerceIn(0.05f, 0.75f) }

    /** the piece's matrix in the boat's frame, column-major: it turns about the edge it leans over */
    fun matrix(p: Piece, out: FloatArray) = matrix(p.x, p.y, p.z, p.yaw, p.tiltX, p.tiltY, p.hw, p.hl, out)
}
