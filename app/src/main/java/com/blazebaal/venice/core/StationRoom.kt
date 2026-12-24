// The insides of the police stations as places (tools/blender/rooms/stations.py makes them and their NAME.txt): the rooms, what you can't walk through, the
// doors and what they do, the windows, the places to sit, stand and do something. And you, walking in there: a circle that slides along walls and furniture,
// an eye that never comes nearer to a wall than its near plane. No Android, no GL.
//
// Frame: x into the building from the street door, y left, z up, metres; angles from +x, counter-clockwise.
package com.blazebaal.venice.core

import kotlin.math.*

class StationPlan(val id: String, text: List<String>) {
    class Room(val name: String, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val h: Float, /** its floor */ val z: Float = 0f) {
        fun has(x: Float, y: Float, m: Float = 0f) = x > x0 - m && x < x1 + m && y > y0 - m && y < y1 + m
        val cx get() = (x0 + x1) / 2f; val cy get() = (y0 + y1) / 2f
    }
    /** [x], [y]: its hinge; [a]: which way it looks (its frame's +y), as an angle of the frame's x; [w], [h] the leaf; [swing] 1: the leaf goes along the frame's +x from the hinge, -1: along -x */
    class Door(val name: String, val x: Float, val y: Float, deg: Float, val w: Float, val h: Float, val swing: Int, val to: String) {
        val a = Math.toRadians(deg.toDouble()).toFloat(); val c = cos(a); val s = sin(a)
        /** the middle of the opening */ val mx = x + c * swing * w / 2f; val my = y + s * swing * w / 2f
        /** 0 shut .. 1 open, and where it is going; [side]: to which side it opens (+1 its frame's +y) */
        @Volatile var open = 0f; @Volatile var want = false; @Volatile var side = 1f; @Volatile var locked = false; var rooms: Array<Room?> = arrayOf(null, null)
        /** how far you are out of its plane (its frame's y) and along it from the middle */
        fun out(px: Float, py: Float) = -(px - mx) * s + (py - my) * c
        fun along(px: Float, py: Float) = (px - mx) * c + (py - my) * s
        /** the leaf's turn about its hinge, radians */ val turn: Float get() { val e = open * open * (3f - 2f * open); return e * 1.62f * side * swing }
        /** the leaf's far edge now */
        fun tip(o: FloatArray) { val t = a + turn; o[0] = x + cos(t) * swing * w; o[1] = y + sin(t) * swing * w }
        val main get() = to == "out"
    }
    class Window(val view: Int, val p: FloatArray)
    /** where the city lies as one looks out of a side of the house: the plan's point p[0..2] is the world's p[3..5], turned by p[6]; the ground out there is at p[7] in the plan's own height */
    class Outlook(val p: FloatArray) {
        val ground get() = p[7]; private val c = cos(p[6]); private val s = sin(p[6])
        fun x(x: Float, y: Float) = p[3] + c * (x - p[0]) - s * (y - p[1])
        fun y(x: Float, y: Float) = p[4] + s * (x - p[0]) + c * (y - p[1])
        fun z(z: Float) = p[5] + z - p[2]
        fun yaw(a: Float) = a + p[6]
        /** a plane of the plan (nx ny nz d) as one of the world */
        fun plane(q: FloatArray): FloatArray { val nx = c * q[0] - s * q[1]; val ny = s * q[0] + c * q[1]; return floatArrayOf(nx, ny, q[2], q[3] + (q[0] * p[0] + q[1] * p[1] + q[2] * p[2]) - (nx * p[3] + ny * p[4] + q[2] * p[5])) }
    }
    /** how far along [nx] [ny] [nz] (out of the window [w], a direction of the plan) the city begins: past every pane on that side of the house (a room can lie further back than others) and past the real house's own front wall, or one sees the back of it */
    fun cityFrom(w: Window, nx: Float, ny: Float, nz: Float): Float {
        fun at(o: Window) = ((o.p[0] + o.p[6]) * nx + (o.p[1] + o.p[7]) * ny + (o.p[2] + o.p[8]) * nz) / 2f
        val here = at(w); var far = here; for (o in windows) if (o.view == w.view) { val g = at(o); if (g > far && g < here + 4f) far = g }; return far + (outlooks[w.view]?.p?.get(8) ?: 0.35f)
    }
    /** rooms with no wall between them, or one of glass: pairs of names */ private val links = HashSet<String>()
    /** the stairs: x0 y0 x1 y1, how high at the near and the far end, along x (0) or y (1) */ private val steps = ArrayList<FloatArray>()
    val outlooks = arrayOfNulls<Outlook>(VIEWS)
    /** the sides of the house one can see out of from [e] (x, y, z) looking along [yaw]: the window nearest the middle of the look for each, as (view, how well), best first */
    fun outOf(from: Room?, e: FloatArray, yaw: Float, pitch: Float): List<Pair<Window, Float>> {
        val dx = cos(yaw) * cos(pitch); val dy = sin(yaw) * cos(pitch); val dz = sin(pitch); val best = HashMap<Int, Pair<Window, Float>>()
        for (w in windows) { if (outlooks[w.view] == null || !sees(from, roomOf(w))) continue; var m = -1f
            for (i in 0..4) { val x = (if (i < 4) w.p[i * 3] else (w.p[0] + w.p[6]) / 2f) - e[0]; val y = (if (i < 4) w.p[i * 3 + 1] else (w.p[1] + w.p[7]) / 2f) - e[1]; val z = (if (i < 4) w.p[i * 3 + 2] else (w.p[2] + w.p[8]) / 2f) - e[2]; val d = max(0.05f, sqrt(x * x + y * y + z * z)); m = max(m, (x * dx + y * dy + z * dz) / d) }
            if (m > 0.42f && m > (best[w.view]?.second ?: 0f)) best[w.view] = Pair(w, m) }
        return best.values.sortedByDescending { it.second }
    }
    /** a real model standing somewhere (assets/jobs/station/props): its place as a matrix, the light that reaches it from +x -x +y -y above (lamps rgb, day), what it hangs on to be there at all (item_NAME) or "-" */
    class Prop(val name: String, val tag: String, a: FloatArray) { val m = floatArrayOf(a[0], a[4], a[8], 0f, a[1], a[5], a[9], 0f, a[2], a[6], a[10], 0f, a[3], a[7], a[11], 1f); val x get() = m[12]; val y get() = m[13]; val z get() = m[14]
        val cube = FloatArray(24).also { for (i in 0..19) it[i] = a[12 + i]; for (k in 0..3) it[20 + k] = (it[k] + it[4 + k] + it[8 + k] + it[12 + k]) * 0.11f } }
    val props = ArrayList<Prop>()
    class Spot(val kind: String, val x: Float, val y: Float, val z: Float, deg: Float, val kv: Map<String, Float>) { val a = Math.toRadians(deg.toDouble()).toFloat() }
    class Box(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val h: Float)
    val rooms = ArrayList<Room>(); val doors = ArrayList<Door>(); val windows = ArrayList<Window>(); val spots = ArrayList<Spot>(); val solids = ArrayList<Box>(); /** x y z, half sizes */ val lamps = ArrayList<FloatArray>()
    init {
        for (l in text) { val p = l.trim().split(' '); if (p.size < 2 || l.startsWith("#")) continue; fun f(i: Int) = p[i].toFloat()
            when (p[0]) {
                "room" -> rooms.add(Room(p[1], f(2), f(3), f(4), f(5), f(6), if (p.size > 7) f(7) else 0f))
                "link" -> links.add("${p[1]} ${p[2]}")
                "step" -> steps.add(FloatArray(7) { f(1 + it) })
                "door" -> doors.add(Door(p[1], f(2), f(3), f(4), f(5), f(6), p[7].toInt(), p[8]))
                "view" -> outlooks[p[1].toInt()] = Outlook(FloatArray(9) { if (p.size > 2 + it) f(2 + it) else 0.35f })
                "window" -> windows.add(Window(p[1].toInt(), FloatArray(12) { f(2 + it) }))
                "solid" -> solids.add(Box(f(1), f(2), f(3), f(4), f(5)))
                "lamp" -> lamps.add(FloatArray(5) { f(1 + it) })
                "prop" -> props.add(Prop(p[1], p[2], FloatArray(32) { f(3 + it) }))
                "spot" -> spots.add(Spot(p[1], f(2), f(3), f(4), f(5), p.drop(6).associate { val q = it.split('='); q[0] to q[1].toFloat() }))
            } }
        // the recess of a window (every one but the glass over the street door) is no place to stand in
        for (w in windows) { val x0 = min(w.p[0], w.p[3]); val x1 = max(w.p[0], w.p[3]); val y0 = min(w.p[1], w.p[4]); val y1 = max(w.p[1], w.p[4])
            val r = rooms.minByOrNull { max(max(it.x0 - x1, x0 - it.x1), max(it.y0 - y1, y0 - it.y1)) } ?: continue
            if (doors.any { it.main && it.mx > x0 - 0.6f && it.mx < x1 + 0.6f && it.my > y0 && it.my < y1 }) continue
            if (x1 - x0 < y1 - y0) { if (x1 <= r.x0) solids.add(Box(x0 - 0.1f, y0, r.x0, y1, 3f)) else if (x0 >= r.x1) solids.add(Box(r.x1, y0, x1 + 0.1f, y1, 3f)) }
            else if (y1 <= r.y0) solids.add(Box(x0, y0 - 0.1f, x1, r.y0, 3f)) else if (y0 >= r.y1) solids.add(Box(x0, r.y1, x1, y1 + 0.1f, 3f)) }
        for (d in doors) for (k in 0..1) { val q = if (k == 0) 0.45f else -0.45f; d.rooms[k] = roomAt(d.mx - d.s * q, d.my + d.c * q) }
        // a room without a floor of its own yet: its door stays shut
        for (d in doors) d.locked = !d.main && rooms.none { it.name == d.to }
    }
    /** the room at (x, y), or the one it is seen from: the shelves behind a counter's window are in no room one walks in */ fun nearest(x: Float, y: Float) = roomAt(x, y, 0.3f) ?: rooms.minByOrNull { max(max(it.x0 - x, x - it.x1), 0f) + max(max(it.y0 - y, y - it.y1), 0f) }!!
    fun roomAt(x: Float, y: Float, m: Float = 0.12f) = rooms.firstOrNull { it.has(x, y) } ?: rooms.firstOrNull { it.has(x, y, m) }
    private val winRoom = HashMap<Window, Room>()
    /** the room a window belongs to */
    fun roomOf(w: Window): Room = winRoom.getOrPut(w) { val x = (w.p[0] + w.p[3]) / 2f; val y = (w.p[1] + w.p[4]) / 2f; rooms.minByOrNull { max(max(it.x0 - x, x - it.x1), max(it.y0 - y, y - it.y1)) }!! }
    fun spot(kind: String) = spots.firstOrNull { it.kind == kind }
    fun update(dt: Float) { for (d in doors) { val v = dt / 0.75f; d.open = if (d.want) min(1f, d.open + v) else max(0f, d.open - v) } }
    /** can the eye in room [from] see into [to]: the same, or through an open door or one with a pane */
    fun sees(from: Room?, to: Room): Boolean {
        if (from == null || from === to) return true
        // through what is open, up to two openings on: an arch, a pane, a door ajar
        for (m in rooms) if (m !== from && joined(from, m) && (m === to || m !== to && joined(m, to))) return true
        return false
    }
    private fun joined(a: Room, b: Room): Boolean = "${a.name} ${b.name}" in links || "${b.name} ${a.name}" in links || doors.any { (it.rooms[0] === a && it.rooms[1] === b || it.rooms[1] === a && it.rooms[0] === b) && it.open > 0.01f }
    /** can one deal with something at [x], [y] from [ax], [ay]: in the same room, or with nothing but open floor in between (an arch, a door that stands open).
     *  A wall, a shut door or a pane of glass is in the way. Whoever sits behind bars or a counter has a place in front of them: see [window] */
    fun reaches(ax: Float, ay: Float, x: Float, y: Float): Boolean {
        val a = roomAt(ax, ay) ?: return false; val b = roomAt(x, y, 0.5f) ?: return false; if (abs(floor(ax, ay) - floor(x, y)) > 0.9f) return false; if (a === b) return true
        for (d in doors) { val u = d.out(ax, ay); val v = d.out(x, y); if (d.open <= 0.7f && u * v < 0f) { val k = u / (u - v); if (abs(d.along(ax + (x - ax) * k, ay + (y - ay) * k)) < d.w / 2f + 0.1f) return false } }
        val n = max(1, (hypot(x - ax, y - ay) / 0.05f).toInt())
        for (i in 0..n) { val px = ax + (x - ax) * i / n; val py = ay + (y - ay) * i / n; if (rooms.any { it.has(px, py, 0.001f) } || steps.any { px > it[0] && px < it[2] && py > it[1] && py < it[3] }) continue
            if (doors.any { it.open > 0.7f && abs(it.out(px, py)) < 0.45f && abs(it.along(px, py)) < it.w / 2f }) continue
            if (i == n || b.has(px, py, 0.5f) && hypot(px - x, py - y) < 0.5f) continue; return false }
        return true
    }
    /** the place in front of the bars or of the counter's window [s] sits behind, null: nothing in between */
    fun window(s: Spot): Spot? = when (s.kind) { "keeper" -> spot("hatch"); "held" -> spots.firstOrNull { it.kind == "bars" && it.kv["n"] == s.kv["n"] }; else -> null }
    /** how high the floor is here */
    fun floor(x: Float, y: Float): Float {
        for (q in steps) if (x > q[0] - 0.02f && x < q[2] + 0.02f && y > q[1] - 0.02f && y < q[3] + 0.02f) { val k = (if (q[6] < 0.5f) (x - q[0]) / (q[2] - q[0]) else (y - q[1]) / (q[3] - q[1])).coerceIn(0f, 1f); return q[4] + (q[5] - q[4]) * k }
        // behind bars or a counter's window there is no room of its own: the floor is that of the nearest one
        return (roomAt(x, y, 0.35f) ?: rooms.minByOrNull { max(max(it.x0 - x, x - it.x1), 0f) + max(max(it.y0 - y, y - it.y1), 0f) })?.z ?: 0f
    }

    // ---------------------------------------------------------------- not through things
    /** moves the circle ([r]) at p[0], p[1] out of whatever it is in; [people]: x, y, r of whoever stands about */
    fun push(p: FloatArray, r: Float, people: List<FloatArray> = emptyList()) {
        for (n in 0 until 4) {
            var hit = false
            for (b in solids) {
                val qx = p[0].coerceIn(b.x0, b.x1); val qy = p[1].coerceIn(b.y0, b.y1); val dx = p[0] - qx; val dy = p[1] - qy; val d2 = dx * dx + dy * dy
                if (d2 >= r * r) continue; hit = true
                if (d2 > 1e-8f) { val d = sqrt(d2); p[0] = qx + dx / d * r; p[1] = qy + dy / d * r }
                else { val l = p[0] - b.x0; val rr = b.x1 - p[0]; val u = p[1] - b.y0; val v = b.y1 - p[1]; val m = min(min(l, rr), min(u, v)); if (m == l) p[0] = b.x0 - r else if (m == rr) p[0] = b.x1 + r else if (m == u) p[1] = b.y0 - r else p[1] = b.y1 + r }
            }
            val o = FloatArray(2)
            for (d in doors) {     // the leaf where it is now, a line you can't cross; an open one gives way as it is pushed against the wall
                if (d.open > 0.55f) continue
                d.tip(o); val ex = o[0] - d.x; val ey = o[1] - d.y; val t = (((p[0] - d.x) * ex + (p[1] - d.y) * ey) / (ex * ex + ey * ey)).coerceIn(0f, 1f); val dx = p[0] - (d.x + ex * t); val dy = p[1] - (d.y + ey * t); val q = sqrt(dx * dx + dy * dy); val rr = r + 0.03f
                if (q < rr && q > 1e-5f) { hit = true; p[0] += dx / q * (rr - q); p[1] += dy / q * (rr - q) }
            }
            for (q in people) { val dx = p[0] - q[0]; val dy = p[1] - q[1]; val d = sqrt(dx * dx + dy * dy); val rr = r + q[2]; if (d < rr && d > 1e-5f) { hit = true; p[0] += dx / d * (rr - d); p[1] += dy / d * (rr - d) } }
            if (!hit) break
        }
        // the street door, open or shut, is where you leave (jobs/StationVisit): nobody is squeezed through it
        for (d in doors) if (d.main && abs(d.along(p[0], p[1])) < d.w / 2f + r) { val q = d.out(p[0], p[1]); val g = d.rooms.indexOfFirst { it != null }; if (g >= 0) { val e = if (g == 0) 1f else -1f; if (q * e < r) { p[0] += -d.s * (r * e - q); p[1] += d.c * (r * e - q) } } }
    }
    /** is the straight way free for somebody [r] wide (doors don't count: they are opened) */
    fun clear(ax: Float, ay: Float, bx: Float, by: Float, r: Float): Boolean {
        val n = max(1, (hypot(bx - ax, by - ay) / 0.06f).toInt())
        for (i in 0..n) { val x = ax + (bx - ax) * i / n; val y = ay + (by - ay) * i / n; if (roomAt(x, y, 0.3f) == null) return false; for (b in solids) { val dx = x - x.coerceIn(b.x0, b.x1); val dy = y - y.coerceIn(b.y0, b.y1); if (dx * dx + dy * dy < r * r) return false } }
        return true
    }
    // ---------------------------------------------------------------- ways: a grid of 12 cm, walked with A*, then pulled straight
    private val G = 0.12f; private val gx0 = (rooms.minOfOrNull { it.x0 } ?: 0f) - 0.4f; private val gy0 = (rooms.minOfOrNull { it.y0 } ?: 0f) - 0.4f
    private val gw = (((rooms.maxOfOrNull { it.x1 } ?: 1f) + 0.4f - gx0) / G).toInt() + 1; private val gh = (((rooms.maxOfOrNull { it.y1 } ?: 1f) + 0.4f - gy0) / G).toInt() + 1
    private val free: BooleanArray by lazy { BooleanArray(gw * gh) { i -> val x = gx0 + (i % gw) * G; val y = gy0 + (i / gw) * G; clear(x, y, x, y, 0.24f) && (rooms.any { it.has(x, y) } || steps.any { x > it[0] && x < it[2] && y > it[1] && y < it[3] } || doors.any { !it.locked && abs(it.out(x, y)) < 0.3f && abs(it.along(x, y)) < it.w / 2f - 0.2f }) } }
    private fun cell(x: Float, y: Float): Int { val cx = ((x - gx0) / G).roundToInt().coerceIn(0, gw - 1); val cy = ((y - gy0) / G).roundToInt().coerceIn(0, gh - 1); if (free[cy * gw + cx]) return cy * gw + cx
        var best = -1; var bd = Float.MAX_VALUE; for (dy in -8..8) for (dx in -8..8) { val i = cx + dx; val j = cy + dy; if (i in 0 until gw && j in 0 until gh && free[j * gw + i]) { val q = hypot(gx0 + i * G - x, gy0 + j * G - y); if (q < bd) { bd = q; best = j * gw + i } } }; return best }
    /** the way from a to b, the points after a; null: none. [who]: people to go round (x, y, how wide), unless one stands or sits right by them already */
    fun way(ax: Float, ay: Float, bx: Float, by: Float, who: List<FloatArray> = emptyList()): List<FloatArray>? {
        val s = cell(ax, ay); val e = cell(bx, by); if (s < 0 || e < 0) return null
        val round = who.filter { hypot(it[0] - ax, it[1] - ay) > it[2] + 0.26f && hypot(it[0] - bx, it[1] - by) > it[2] + 0.26f }; val taken = BooleanArray(if (round.isEmpty()) 0 else gw * gh)
        for (q in round) { val w = q[2] + 0.24f; val m = (w / G).toInt() + 1; val cx = ((q[0] - gx0) / G).roundToInt(); val cy = ((q[1] - gy0) / G).roundToInt(); for (j in cy - m..cy + m) for (i in cx - m..cx + m) if (i in 0 until gw && j in 0 until gh && hypot(gx0 + i * G - q[0], gy0 + j * G - q[1]) < w) taken[j * gw + i] = true }
        fun past(a: FloatArray, b: FloatArray): Boolean { val dx = b[0] - a[0]; val dy = b[1] - a[1]; val l = max(1e-6f, dx * dx + dy * dy); for (q in round) { val t = (((q[0] - a[0]) * dx + (q[1] - a[1]) * dy) / l).coerceIn(0f, 1f); if (hypot(a[0] + dx * t - q[0], a[1] + dy * t - q[1]) < q[2] + 0.23f) return false }; return true }
        val g = FloatArray(gw * gh) { Float.MAX_VALUE }; val from = IntArray(gw * gh) { -1 }; val shut = BooleanArray(gw * gh); val open = java.util.PriorityQueue<LongArray>(256, compareBy { java.lang.Float.intBitsToFloat(it[0].toInt()) }); g[s] = 0f; open.add(longArrayOf(0, s.toLong()))
        while (open.isNotEmpty()) { val c = open.poll()!![1].toInt(); if (shut[c]) continue; shut[c] = true; if (c == e) break; val cx = c % gw; val cy = c / gw
            for (dy in -1..1) for (dx in -1..1) { if (dx == 0 && dy == 0) continue; val i = cx + dx; val j = cy + dy; if (i !in 0 until gw || j !in 0 until gh) continue; val n = j * gw + i; if (taken.isNotEmpty() && taken[n] || !free[n] || shut[n] || dx != 0 && dy != 0 && (!free[cy * gw + i] || !free[j * gw + cx])) continue
                val q = g[c] + (if (dx != 0 && dy != 0) 1.414f else 1f); if (q < g[n]) { g[n] = q; from[n] = c; val h = hypot((i - e % gw).toFloat(), (j - e / gw).toFloat()); open.add(longArrayOf(java.lang.Float.floatToIntBits(q + h).toLong(), n.toLong())) } } }
        if (!shut[e]) return null
        val pts = ArrayList<FloatArray>(); var c = e; while (c >= 0) { pts.add(floatArrayOf(gx0 + (c % gw) * G, gy0 + (c / gw) * G)); c = from[c] }; pts.reverse(); pts[0] = floatArrayOf(ax, ay); pts.add(floatArrayOf(bx, by))
        val o = ArrayList<FloatArray>(); var i = 0; while (i < pts.size - 1) { var j = pts.size - 1; while (j > i + 1 && !(clear(pts[i][0], pts[i][1], pts[j][0], pts[j][1], 0.25f) && past(pts[i], pts[j]) && doorOk(pts[i], pts[j]))) j--; o.add(pts[j]); i = j }; return o
    }
    /** a straight line goes through a door by its middle, not by its frame */
    private fun doorOk(a: FloatArray, b: FloatArray): Boolean { for (d in doors) { val u = d.out(a[0], a[1]); val v = d.out(b[0], b[1]); if (u * v < 0f) { val k = u / (u - v); val at = d.along(a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k); if (abs(at) < d.w / 2f + 0.3f && abs(at) > d.w / 2f - 0.26f) return false } }; return true }

    // ---------------------------------------------------------------- you
    class You { var x = 0f; var y = 0f; var yaw = 0f; var pitch = 0f; /** the eye's height now */ var eye = EYE; /** the floor under you, as you climb it */ var ground = 0f; var vx = 0f; var vy = 0f; /** steps taken, for the sound and the sway */ var stride = 0f; var seat: Spot? = null; var sitK = 0f; var room: Room? = null
        private var fx = 0f; private var fy = 0f
        fun put(x: Float, y: Float, yaw: Float) { this.x = x; this.y = y; this.yaw = yaw; pitch = 0f; vx = 0f; vy = 0f; seat = null; sitK = 0f; ground = 0f; fresh = true; eye = EYE }
        private var fresh = true
        fun sit(s: Spot) { if (seat == null) { seat = s; fx = x; fy = y; vx = 0f; vy = 0f } }
        fun stand() { up = true }
        private var up = false
        /** [ahead], [left]: the stick, -1..1. Returns true on a footfall */
        fun update(p: StationPlan, dt: Float, ahead: Float, left: Float, people: List<FloatArray>): Boolean {
            if (fresh) { fresh = false; ground = p.floor(x, y); eye = ground + EYE }
            val s = seat
            if (s != null) {
                if (up) { sitK = max(0f, sitK - dt / 0.8f); if (sitK <= 0f) { seat = null; up = false; val q = floatArrayOf(fx, fy); p.push(q, R, people); x = q[0]; y = q[1] } } else { sitK = min(1f, sitK + dt / 0.9f); if (hypot(ahead, left) > 0.5f && sitK >= 1f) up = true }
                val k = sitK * sitK * (3f - 2f * sitK); if (seat != null) { x = fx + (s.x - fx) * k; y = fy + (s.y - fy) * k; if (!up) { var d = s.a - yaw; while (d > PI) d -= 2 * PI.toFloat(); while (d < -PI) d += 2 * PI.toFloat(); if (sitK < 1f) yaw += d * (1f - exp(-dt * 5f)) } }; eye = ground + EYE + (s.z - ground + 0.76f - EYE) * k; return false
            }
            val m = hypot(ahead, left); val v = SPEED * min(1f, m); val c = cos(yaw); val n = sin(yaw); val wx = if (m > 0.05f) (c * ahead - n * left) / m * v else 0f; val wy = if (m > 0.05f) (n * ahead + c * left) / m * v else 0f
            val k = 1f - exp(-dt * 9f); vx += (wx - vx) * k; vy += (wy - vy) * k; val q = floatArrayOf(x, y); var left_ = hypot(vx, vy) * dt; val steps = max(1, ceil(left_ / 0.05f).toInt()); repeat(steps) { q[0] += vx * dt / steps; q[1] += vy * dt / steps; p.push(q, R, people) }
            val mx = q[0] - x; val my = q[1] - y; val went = hypot(mx, my); x = q[0]; y = q[1]; if (dt > 0f) { val rv = went / dt; val nv = hypot(vx, vy); if (nv > 0.01f && rv < nv) { vx = mx / dt; vy = my / dt } }
            val old = floor(stride); stride += went / 0.74f; val sp = min(1f, hypot(vx, vy) / SPEED); ground += (p.floor(x, y) - ground) * (1f - exp(-dt * 14f)); eye = ground + EYE + 0.018f * sp * sin(stride * 2f * PI.toFloat()); room = p.roomAt(x, y) ?: room; return floor(stride) != old && went > 0.001f
        }
    }
    companion object { /** the pictures taken of the city: 0 out of the street front, 1 out of the side with the offices, 2 the sky over a courtyard, 3 another side */ const val VIEWS = 4
        const val EYE = 1.64f; /** your half width */ const val R = 0.27f; const val SPEED = 1.75f; /** the doors one can see through */ val GLASS = setOf("staff", "operativa", "interrogatori") }
}
