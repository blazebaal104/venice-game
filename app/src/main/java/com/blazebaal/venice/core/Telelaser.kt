// The police launch's marine speed scanner: a rugged screen that folds down from the cabin's ceiling when the officer presses
// its button. Here is what it knows and does, second by second - the way down, the start-up, looking for a boat, holding it,
// what the register says, the photograph, the archive - and where its parts are (tools/blender/jobs/police_cabin.py has the
// same numbers). Pure: render/TelelaserArt draws it, jobs/PoliceRun feeds it, the logic tests run it.
// It reads the speed, the plate and the public register. Who is at the wheel, what they drank, what was done to the engine:
// that takes a real check (core/PatrolCheck).
package com.blazebaal.venice.core

import kotlin.math.*

object Telelaser {
    // ---------------------------------------------------------------- the timetable of the start (s from the tap)
    const val T_PRESS = 0.80f; const val T_LIT = 1.10f; const val T_DOWN = 2.20f; const val T_LIGHT = 2.50f; const val T_EMBLEM = 3.00f; const val T_CHECK = 3.50f; const val T_READY = 4.00f
    const val CLOSE_S = 1.25f
    /** the reach before the finger is on the button */
    const val REACH = T_PRESS - 0.05f

    enum class State { SEARCH, ACQUIRE, CLEAN, SPEEDING, STOLEN }
    enum class Ev { BUTTON, MOTOR, LOCKED, BEEP, READY, SHUTTER, ALARM, KEY }

    /** what the scanner is pointed at, as the world has it this frame */
    class Target(val id: Int, val name: String, val model: String, val kmh: Float, val limit: Int, val water: String, val dist: Float, val seen: Boolean, val plate: String?, val hp: Int, val lengthM: Float,
                 /** the register: reported stolen, since when; insured */ val stolen: Boolean, val theft: String, val insured: Boolean, val heading: Float)
    /** a photograph with its data, kept for the shift */
    class Shot(val n: Int, val time: String, val name: String, val plate: String, val kmh: Float, val limit: Int, val water: String, val dist: Float, val stolen: Boolean)

    /** pressed and wanted down */ @Volatile var open = false; private set
    /** seconds since the request to open (or to close) */
    var t = 0f; private set
    private var closing = 0f
    /** 0 folded into the ceiling .. 1 in front of you */
    val deploy: Float get() = if (open) ((t - T_LIT) / (T_DOWN - T_LIT)).coerceIn(0f, 1f) else closing
    /** how far in the button is */
    val button: Float get() = if (open && t in T_PRESS..T_PRESS + 0.45f) sin((t - T_PRESS) / 0.45f * PI.toFloat()).coerceIn(0f, 1f) else if (!open && closeT in 0f..0.3f) sin(closeT / 0.3f * PI.toFloat()) else 0f
    private var closeT = 9f
    val lit get() = open && t > T_PRESS + 0.1f
    /** the backlight, 0..1 */
    val glow: Float get() = if (!open) closing * closing else ((t - T_DOWN) / (T_LIGHT - T_DOWN)).coerceIn(0f, 1f)
    @Volatile var ready = false; private set
    val shown get() = open || closing > 0f
    @Volatile var brightness = 2; private set            // 0..4
    @Volatile var archive = false; private set
    var state = State.SEARCH; private set
    var target: Target? = null; private set
    /** seconds on this boat */
    var held = 0f; private set
    private var lost = 0f; private var beeped = false; private var shot = false; private var alarm = false
    /** the check asked for by hand: seconds into it, -1 none; done */
    var verify = -1f; private set
    var verified = false; private set
    val shots = ArrayList<Shot>(); private var count = 0
    var shutter = 9f; private set
    val events = ArrayList<Ev>()

    fun reset() { open = false; t = 0f; closing = 0f; closeT = 9f; ready = false; archive = false; brightness = 2; shots.clear(); count = 0; events.clear(); clear() }
    private fun clear() { state = State.SEARCH; target = null; held = 0f; lost = 0f; beeped = false; shot = false; alarm = false; verify = -1f; verified = false; shutter = 9f }
    fun press() { if (open && t < T_DOWN) return; if (!open && closing > 0.02f) return; if (open) { open = false; closing = 1f; closeT = 0f; ready = false; archive = false; events.add(Ev.BUTTON); events.add(Ev.MOTOR); clear() } else { open = true; t = 0f } }
    fun bright(by: Int) { brightness = (brightness + by).coerceIn(0, 4); events.add(Ev.KEY) }
    fun toggleArchive() { archive = !archive; events.add(Ev.KEY) }
    fun check() { if (state != State.SEARCH && state != State.ACQUIRE && verify < 0f) { verify = 0f; events.add(Ev.KEY) } }

    /** the reading: jumps about while it settles, then is the boat's own */
    fun reading(time: Float): Float { val q = target ?: return 0f; val k = 1f - (held / SETTLE).coerceIn(0f, 1f); return max(0f, q.kmh + k * k * (14f * sin(time * 47f) + 9f * sin(time * 83f + 1f))) }
    /** how much of the wire model stands, 0..1 */
    val build get() = (held / 1.9f).coerceIn(0f, 1f)
    val signal: Int get() { val q = target ?: return 0; return (99.5f - q.dist * 0.055f - (if (q.seen) 0f else 55f) - 30f * (1f - (held / 0.8f).coerceIn(0f, 1f))).roundToInt().coerceIn(3, 99) }
    val identified get() = target?.plate != null && held > IDENT
    val over: Float get() = target?.let { if (held > SETTLE) Waterways.over(it.kmh, it.limit) else 0f } ?: 0f

    fun update(dt: Float, q: Target?, clock: String) {
        if (dt <= 0f) return
        shutter += dt; closeT += dt
        if (!open) { if (closing > 0f) closing = max(0f, closing - dt / CLOSE_S); return }
        val was = t; t += dt
        fun at(x: Float) = was < x && t >= x
        if (at(T_PRESS)) events.add(Ev.BUTTON); if (at(T_LIT)) events.add(Ev.MOTOR); if (at(T_DOWN)) events.add(Ev.LOCKED); if (at(T_READY)) events.add(Ev.READY)
        ready = t >= T_READY
        if (!ready) return
        val old = target
        if (q == null) { if (old != null) { lost += dt; if (lost > 1.4f) clear() }; return }
        lost = 0f
        if (old == null || old.id != q.id) clear()
        target = q
        if (q.seen) held += dt
        if (verify >= 0f) { verify += dt; if (verify > VERIFY_S) { verify = -1f; verified = true; events.add(Ev.BEEP) } }
        if (held > SETTLE && !beeped) { beeped = true; events.add(Ev.BEEP) }
        val known = identified
        state = if (held <= SETTLE) State.ACQUIRE else if (known && q.stolen) State.STOLEN else if (over > 0f) State.SPEEDING else if (known) State.CLEAN else State.ACQUIRE
        if (state == State.STOLEN && !alarm) { alarm = true; events.add(Ev.ALARM) }
        if (!shot && q.seen && held > IDENT + 0.3f && (over > 0f || state == State.STOLEN)) {
            shot = true; shutter = 0f; events.add(Ev.SHUTTER); count++
            shots.add(0, Shot(count, clock, q.name, q.plate ?: "non leggibile", q.kmh, q.limit, q.water, q.dist, state == State.STOLEN)); while (shots.size > 24) shots.removeAt(shots.size - 1)
        }
    }
    const val SETTLE = 1.15f; const val IDENT = 1.9f; const val VERIFY_S = 1.7f
    /** its lens reads a plate this far off, m */
    fun plateRange(dark: Boolean) = if (dark) 70f else 130f

    // ---------------------------------------------------------------- where it is (the boat's frame, m)
    val HINGE = floatArrayOf(1.25f, -0.17f, 1.800f); const val YAW = 0.48869f; const val DROP = 0.066f
    val BUTTON = floatArrayOf(0.92f, -0.30f, 1.836f)
    /** the glass in the screen's own frame (hinge at 0, hanging down -z, facing -x): x, its middle y and z, half its size */
    val GLASS = floatArrayOf(0.0040f, 0.018f, -0.108f, 0.144f, 0.090f)
    /** one of the hinge's parts: columns X, Y, Z and the place, 12 numbers; [turn]: the screen itself, not its arm */
    fun pose(turn: Boolean, o: FloatArray, d: Float = deploy) {
        val down = smooth(d / 0.38f); val u = ((d - 0.26f) / 0.74f).coerceIn(0f, 1f)
        // it swings down, goes a little too far, and settles
        val e = 1f - (1f - u).pow(3) + 0.05f * sin(u * PI.toFloat() * 2f) * u * (1f - u) * 4f
        val a = if (turn) (PI.toFloat() / 2f) * (1f - e) - 0.105f * e else 0f; val cy = cos(YAW); val sy = sin(YAW); val ca = cos(a); val sa = sin(a)
        o[0] = cy * ca; o[1] = sy * ca; o[2] = -sa; o[3] = -sy; o[4] = cy; o[5] = 0f; o[6] = cy * sa; o[7] = sy * sa; o[8] = ca
        o[9] = HINGE[0]; o[10] = HINGE[1]; o[11] = HINGE[2] + DROP * (1f - down)
    }
    private fun smooth(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3f - 2f * c) }
    /** a point of the screen, [u] 0..1 from its left edge as you look at it, [v] 0..1 from its top, in the boat's frame */
    fun point(u: Float, v: Float, m: FloatArray, o: FloatArray, out: Float = 0f) {
        val x = GLASS[0] - out; val y = GLASS[1] + GLASS[3] * (1f - 2f * u); val z = GLASS[2] + GLASS[4] * (1f - 2f * v)
        for (i in 0..2) o[i] = m[9 + i] + m[i] * x + m[3 + i] * y + m[6 + i] * z
    }
    /** what a touch at (u, v) of the glass means; beyond the right edge are the case's own six keys */
    enum class Key { OFF, UP, DOWN, NEXT, ARCHIVE, LEAVE, LEFT, MIDDLE, RIGHT }
    fun key(u: Float, v: Float): Key? {
        if (u in 1.02f..1.22f) { val i = floor((v - 0.115f) / 0.15f).toInt(); return if (i in 0..5) Key.values()[i] else null }
        if (u !in 0f..1f || v < 0.885f || v > 1.03f) return null
        return if (u < 0.30f) Key.LEFT else if (u < 0.60f) Key.MIDDLE else Key.RIGHT
    }
    /** (x, y) in the unit square of a quadrilateral seen in perspective: corners [q] x, y of (0,0), (1,0), (1,1), (0,1); null: no such place */
    fun unproject(q: FloatArray, x: Float, y: Float): FloatArray? {
        val dx1 = q[2] - q[4]; val dx2 = q[6] - q[4]; val sx = q[0] - q[2] + q[4] - q[6]; val dy1 = q[3] - q[5]; val dy2 = q[7] - q[5]; val sy = q[1] - q[3] + q[5] - q[7]
        val det = dx1 * dy2 - dx2 * dy1; if (abs(det) < 1e-9f) return null
        val g = (sx * dy2 - dx2 * sy) / det; val h = (dx1 * sy - sx * dy1) / det
        val a = q[2] - q[0] + g * q[2]; val b = q[6] - q[0] + h * q[6]; val c = q[0]; val d = q[3] - q[1] + g * q[3]; val e = q[7] - q[1] + h * q[7]; val f = q[1]
        // inverse of [a b c; d e f; g h 1]
        val u = (e - f * h) * x + (c * h - b) * y + (b * f - c * e); val v = (f * g - d) * x + (a - c * g) * y + (c * d - a * f); val w = (d * h - e * g) * x + (b * g - a * h) * y + (a * e - b * d)
        return if (abs(w) < 1e-9f) null else floatArrayOf(u / w, v / w)
    }

    // ---------------------------------------------------------------- the wire model
    /** the edges that make a boat's shape, from its triangles ([mesh]: [stride] numbers a corner, the place first): where two faces meet
     *  at an angle or a sheet ends. Longest first, at most [most]; ends as x, y, z pairs, centred, its length 1 */
    fun wire(mesh: FloatArray, stride: Int, most: Int = 1500): FloatArray {
        val n = mesh.size / stride; val ids = HashMap<Long, Int>(n); val px = ArrayList<FloatArray>(); val at = IntArray(n)
        for (i in 0 until n) { val o = i * stride; val x = (mesh[o] * 250f).roundToInt(); val y = (mesh[o + 1] * 250f).roundToInt(); val z = (mesh[o + 2] * 250f).roundToInt()
            val k = (x + 32768L shl 40) or (y + 32768L shl 20) or (z + 32768L); at[i] = ids.getOrPut(k) { px.add(floatArrayOf(mesh[o], mesh[o + 1], mesh[o + 2])); px.size - 1 } }
        class E(val a: Int, val b: Int, val nx: Float, val ny: Float, val nz: Float) { var sharp = false; var twice = false }
        val es = HashMap<Long, E>()
        for (f in 0 until n / 3) {
            val a = at[f * 3]; val b = at[f * 3 + 1]; val c = at[f * 3 + 2]; if (a == b || b == c || a == c) continue
            val p = px[a]; val q = px[b]; val r = px[c]; val ux = q[0] - p[0]; val uy = q[1] - p[1]; val uz = q[2] - p[2]; val vx = r[0] - p[0]; val vy = r[1] - p[1]; val vz = r[2] - p[2]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx; val l = sqrt(nx * nx + ny * ny + nz * nz); if (l < 1e-9f) continue; nx /= l; ny /= l; nz /= l
            for (k in 0..2) { val s = if (k == 0) a else if (k == 1) b else c; val e = if (k == 0) b else if (k == 1) c else a; val key = (min(s, e).toLong() shl 32) or max(s, e).toLong(); val g = es[key]
                if (g == null) es[key] = E(s, e, nx, ny, nz) else { g.twice = true; if (abs(g.nx * nx + g.ny * ny + g.nz * nz) < 0.90f) g.sharp = true } }
        }
        var x0 = 9e9f; var x1 = -9e9f; var y0 = 9e9f; var y1 = -9e9f; var z0 = 9e9f; var z1 = -9e9f
        for (p in px) { x0 = min(x0, p[0]); x1 = max(x1, p[0]); y0 = min(y0, p[1]); y1 = max(y1, p[1]); z0 = min(z0, p[2]); z1 = max(z1, p[2]) }
        val k = 1f / max(0.1f, x1 - x0); val mx = (x0 + x1) / 2; val my = (y0 + y1) / 2; val mz = (z0 + z1) / 2
        fun len(e: E): Float { val p = px[e.a]; val q = px[e.b]; return (p[0] - q[0]).pow(2) + (p[1] - q[1]).pow(2) + (p[2] - q[2]).pow(2) }
        val keep = es.values.filter { it.sharp || !it.twice }.map { it to len(it) }.sortedByDescending { it.second }.take(most)
        val out = FloatArray(keep.size * 6); var o = 0
        for ((e, _) in keep) for (i in intArrayOf(e.a, e.b)) { val p = px[i]; out[o++] = (p[0] - mx) * k; out[o++] = (p[1] - my) * k; out[o++] = (p[2] - mz) * k }
        return out
    }
}
