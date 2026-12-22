// Looking through the police launch's scanner: the officer presses the button, the screen comes down (core/Telelaser), the eyes
// go into it - and from there you see what it sees, over the water with your own boat gone. Every boat gets a square, a few
// times a second, as a machine would draw it; hold the sight on one and it takes it, follows it, comes closer and writes its
// file. Then you go after it or let it be; the picture shrinks back into the screen, the screen folds away, the hands work the
// switches while the boat already moves off, and take the wheel again.
// Pure: what happens when, where it looks, what is written when. render/PoliceScene and GameRenderer show it, ui/ScopeHud
// draws the machine's own marks, jobs/PoliceRun feeds it.
package com.blazebaal.venice.core

import kotlin.math.*

object Scope {
    enum class Step { NONE, /** the eyes go into the screen */ DIVE, /** looking about */ SEEK, /** it has one and holds on to it */ LOCK, /** its file is being written */ SCAN, /** all there; go after it or not */ FILE, /** out of the screen again */ RISE, /** the screen folds, the hand on the switches */ FOLD, /** hands back to the wheel */ GRIP }
    const val DIVE_S = 0.95f; const val LOCK_S = 2.5f; const val RISE_S = 1.15f; const val FOLD_S = 2.6f; const val GRIP_S = 0.95f; const val WIPE_S = 0.42f
    /** the machine's own pace: its squares are where the boats were at its last look */
    const val LOOK_S = 1f / 8f

    @Volatile var step = Step.NONE; private set
    /** seconds in this step, and since the picture came on */
    @Volatile var t = 0f; private set
    @Volatile var on = 0f; private set
    val active get() = step != Step.NONE
    /** you see through the machine: your boat isn't there */
    val outside get() = step == Step.SEEK || step == Step.LOCK || step == Step.SCAN || step == Step.FILE
    /** the boat is being driven for you */
    val driving get() = pursue && (step == Step.FOLD && t > 0.55f || step == Step.GRIP)
    @Volatile var pursue = false; private set

    /** where it looks (world, rad; + up) and how wide it sees (deg, up and down) */
    var yaw = 0f; private set; var pitch = 0f; private set; var fov = WIDE; private set
    const val WIDE = 50f; const val CLOSE = 7f
    private var vYaw = 0f; private var shift = 0f
    @Volatile private var dragX = 0f; @Volatile private var dragY = 0f; private var pull = 0f
    /** a finger moves the sight by (dx, dy), in screen heights */
    fun drag(dx: Float, dy: Float) { dragX += dx; dragY += dy }

    /** a boat as the machine knows it: [near] where it is now from the eye (yaw, pitch to its middle, metres), its size */
    class Seen(val id: Int, val yaw: Float, val pitch: Float, val dist: Float, val len: Float, val seen: Boolean, val plain: Boolean)
    /** the one it is on, -1 none */
    @Volatile var id = -1; private set
    private var hover = -1; private var hoverT = 0f; private var gone = 0f
    /** how nearly it has it, 0..1 */
    val hold: Float get() = when (step) { Step.LOCK -> (t / LOCK_S).coerceIn(0f, 1f); Step.SCAN, Step.FILE -> 1f; else -> 0f }

    enum class Ev { WIPE, LOCKING, LOCKED, LINE, OK, ALARM, OUT, FOLD, SWITCH, DONE }
    val events = ArrayList<Ev>()

    fun begin(heading: Float) { step = Step.DIVE; t = 0f; on = 0f; yaw = heading; pitch = -0.02f; fov = WIDE; vYaw = 0f; shift = 0f; pursue = false; drop(); events.clear(); dragX = 0f; dragY = 0f; pull = 0f; switches = 0; letGo = false }
    fun abort() { step = Step.NONE; t = 0f; pursue = false; drop(); events.clear() }
    private fun drop() { id = -1; hover = -1; hoverT = 0f; gone = 0f }
    private fun go(s: Step) { step = s; t = 0f }
    /** the finger on LASCIA, taken at the next frame */
    @Volatile var letGo = false
    /** let it be and look on */
    private fun leave() { if (step == Step.LOCK || step == Step.SCAN || step == Step.FILE) { spare = id; spareT = 2.2f; drop(); go(Step.SEEK) } }
    private var spare = -1; private var spareT = 0f
    /** out of the picture; [chase]: after the boat it is on */
    fun out(chase: Boolean) { if (!outside || chase && step != Step.FILE && step != Step.SCAN) return; pursue = chase; go(Step.RISE); events.add(Ev.OUT) }

    // ---------------------------------------------------------------- the file: what is written when (s into SCAN)
    const val BUILD_AT = 0.45f; const val BUILD_S = 3.4f
    /** the first line, the time between lines, how fast letters come */
    const val LINE_AT = 0.9f; const val LINE_EVERY = 0.36f; const val LETTERS = 46f
    fun lineAt(i: Int) = LINE_AT + LINE_EVERY * i
    /** the look into the reports of stolen boats, after [n] lines */
    fun checkAt(n: Int) = lineAt(n) + 0.35f
    const val CHECK_S = 1.7f
    fun verdictAt(n: Int) = checkAt(n) + CHECK_S
    var lines = 8
    @Volatile var stolen = false
    /** seconds of the file, running on once it is all there */
    val file: Float get() = if (step == Step.SCAN) t else if (step == Step.FILE) t + verdictAt(lines) else 0f

    private var switches = 0
    /** when the hand is at each switch (s into FOLD) */
    val HANDS = floatArrayOf(0.15f, 0.95f, 1.75f)

    /** one frame; [heading] the boat's; [boats] what is about; [aspect] of the picture; [handsBack]: nothing in the driver's hands but the wheel */
    fun update(dt: Float, heading: Float, boats: List<Seen>, aspect: Float, handsBack: Boolean) {
        if (step == Step.NONE || dt <= 0f) { dragX = 0f; dragY = 0f; return }
        if (letGo) { letGo = false; leave() }
        val was = t; t += dt
        val dx = dragX; val dy = dragY; dragX = 0f; dragY = 0f; val rad = PI.toFloat() / 180f
        when (step) {
            Step.DIVE -> if (t >= DIVE_S) { go(Step.SEEK); on = 0f; events.add(Ev.WIPE) }
            Step.SEEK, Step.LOCK, Step.SCAN, Step.FILE -> {
                on += dt; spareT -= dt; if (spareT <= 0f) spare = -1
                val q = if (id >= 0) boats.firstOrNull { it.id == id } else null
                if (step == Step.SEEK) {
                    // the finger turns it: finer the closer it looks
                    yaw = wrap(yaw - dx * fov * rad * 1.15f); pitch = (pitch - dy * fov * rad * 1.15f).coerceIn(-0.5f, 0.35f); fov += (WIDE - fov) * (1f - exp(-dt * 3.2f)); shift += (0f - shift) * (1f - exp(-dt * 4f))
                    // a boat in the sight (a little help: its square and a margin round it)
                    var best: Seen? = null; var bd = 9f
                    for (b in boats) { if (!b.seen || b.plain || b.id == spare) continue; val a = max(b.len * 0.5f / max(4f, b.dist), 0.5f * rad) + 1.1f * rad; val ey = abs(wrap(b.yaw - yaw)); val ep = abs(b.pitch - pitch); if (ey < a && ep < max(a * 0.6f, 2.2f * rad)) { val d = ey / a + ep; if (d < bd) { bd = d; best = b } } }
                    if (best == null) { hover = -1; hoverT = 0f } else { if (best.id != hover) { hover = best.id; hoverT = 0f }; hoverT += dt
                        if (hoverT > 0.10f) { id = best.id; gone = 0f; pull = 0f; go(Step.LOCK); events.add(Ev.LOCKING) } }
                } else {
                    // held: it follows by itself; the finger can pull it off
                    pull = max(0f, pull - dt * 0.5f) + hypot(dx, dy); if (pull > (if (step == Step.LOCK) 0.16f else 0.55f)) { yaw = wrap(yaw - dx * fov * rad); leave(); return }
                    if (q == null || !q.seen) { gone += dt; if (gone > (if (step == Step.LOCK) 1.1f else 6f)) { leave(); return } } else {
                        gone = max(0f, gone - dt * 2f)
                        // so near that it fills a third of the picture; to the left once its file stands beside it
                        val want = (2f * atan(q.len / max(6f, q.dist) / (0.70f * aspect)) / rad).coerceIn(CLOSE, WIDE); val s = if (step == Step.LOCK) smooth((t - 0.35f) / (LOCK_S - 0.7f)) else 1f
                        fov += (WIDE + (want - WIDE) * s - fov) * (1f - exp(-dt * 5f))
                        val side = if (step == Step.LOCK) 0f else 0.42f; shift += (side - shift) * (1f - exp(-dt * 3.5f))
                        val half = atan(tan(fov * rad / 2f) * aspect); val k = 1f - exp(-dt * (if (step == Step.LOCK) 4f + 8f * s else 14f))
                        yaw = wrap(yaw + wrap(q.yaw - atan(shift * tan(half)) - yaw) * k); pitch += (q.pitch - pitch) * k
                    }
                    if (step == Step.LOCK && t >= LOCK_S) { go(Step.SCAN); events.add(Ev.LOCKED) }
                    else if (step == Step.SCAN) { for (i in 0 until lines) if (was < lineAt(i) && t >= lineAt(i)) events.add(Ev.LINE); if (t >= verdictAt(lines)) { go(Step.FILE); events.add(if (stolen) Ev.ALARM else Ev.OK) } }
                }
            }
            Step.RISE -> if (t >= RISE_S) { go(Step.FOLD); events.add(Ev.FOLD) }
            Step.FOLD -> { for (i in HANDS.indices) if (pursue && was < HANDS[i] && t >= HANDS[i]) { switches = i; events.add(Ev.SWITCH) }; if (t >= (if (pursue) FOLD_S else 1.2f)) go(Step.GRIP) }
            Step.GRIP -> if (t >= GRIP_S && handsBack || t > (if (pursue) 4f else 2f)) { step = Step.NONE; events.add(Ev.DONE) }
            Step.NONE -> { }
        }
    }
    /** which of SWITCHES the hand is sent to by the last SWITCH */
    val switch get() = switches
    /** how far the eyes are in the screen: 0 the driver's own, 1 nothing but its glass */
    val lean: Float get() = when (step) { Step.DIVE -> smooth(t / DIVE_S); Step.RISE -> 1f - smooth(t / RISE_S); Step.NONE, Step.FOLD, Step.GRIP -> 0f; else -> 1f }
    /** the picture opening from a line as it comes on, 0..1 */
    val wipe: Float get() = if (outside) smooth(on / WIPE_S) else 1f
    /** the look down at the switches while the hand works them, 0..1 */
    val glance: Float get() = when (step) { Step.FOLD -> if (pursue) smooth(t / 0.6f) * (1f - smooth((t - FOLD_S + 0.45f) / 0.45f)) else 0f; else -> 0f }
    fun smooth(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3f - 2f * c) }
    fun wrap(a: Float): Float { var x = a; val p = PI.toFloat(); while (x > p) x -= 2f * p; while (x < -p) x += 2f * p; return x }

    /** its eye over the boat (boat frame, m): where the roof's camera is */
    val EYE = floatArrayOf(1.1f, 0f, 2.9f)
    /** the switches the hand works, on the dash low to the left of the wheel (tools/blender/jobs/police_cabin.py QUADRO), their panel's out and up */
    val SWITCHES = arrayOf(floatArrayOf(1.3023f, 0.110f, 1.1279f), floatArrayOf(1.3023f, 0.065f, 1.1279f), floatArrayOf(1.2486f, 0.065f, 1.0969f))
    val PANEL_N = floatArrayOf(-0.5f, 0f, 0.866f); val PANEL_U = floatArrayOf(0.866f, 0f, 0.5f)

    // ---------------------------------------------------------------- the solid model
    /** a boat in few flat facets with its own paint: 13 numbers a facet (three corners, then red, green, blue 0..1 and how far along it is 0..1 from the
     *  stern). Corners drawn together on a grid of [cells] along its length. [paint]: the six colours of its catalogue entry (code, r, g, b) */
    fun facets(mesh: FloatArray, stride: Int, paint: FloatArray?, cells: Int = 30, most: Int = 1100): FloatArray {
        val n = mesh.size / stride; if (n < 3) return FloatArray(0)
        val lo = FloatArray(3) { 9e9f }; val hi = FloatArray(3) { -9e9f }; for (i in 0 until n) for (q in 0..2) { val v = mesh[i * stride + q]; lo[q] = min(lo[q], v); hi[q] = max(hi[q], v) }
        val len = max(0.5f, hi[0] - lo[0]); val c = len / cells; val at = IntArray(n); val ids = HashMap<Long, Int>(); val sum = ArrayList<FloatArray>()
        for (i in 0 until n) { val o = i * stride; val gx = floor((mesh[o] - lo[0]) / c).toLong(); val gy = floor((mesh[o + 1] + 1000f * c + c * 0.5f) / c).toLong(); val gz = floor((mesh[o + 2] - lo[2]) / (c * 0.7f)).toLong()
            val k = ids.getOrPut((gx shl 42) or (gy shl 21) or gz) { sum.add(FloatArray(4)); sum.size - 1 }; at[i] = k; val s = sum[k]; for (q in 0..2) s[q] += mesh[o + q]; s[3] += 1f }
        for (s in sum) for (q in 0..2) s[q] /= s[3]
        val out = ArrayList<FloatArray>(); val done = HashSet<Long>(); val mx = (lo[0] + hi[0]) / 2; val my = (lo[1] + hi[1]) / 2; val mz = (lo[2] + hi[2]) / 2
        for (f in 0 until n / 3) {
            val a = at[f * 3]; val b = at[f * 3 + 1]; val d = at[f * 3 + 2]; if (a == b || b == d || a == d) continue
            val x = min(a, min(b, d)); val z = max(a, max(b, d)); val y = a + b + d - x - z; if (!done.add((x.toLong() shl 42) or (y.toLong() shl 21) or z.toLong())) continue
            val o = f * 3 * stride; var r = mesh[o + 9]; var g = mesh[o + 10]; var u = mesh[o + 11]; if (mesh[o + 8] > 199.5f) { r = 0.55f; g = 0.55f; u = 0.52f }
            if (paint != null) { val s = if (r > 0.99f && g < 0.01f && u > 0.99f) 0 else if (r < 0.01f && g > 0.99f && u > 0.99f) 1 else if (r > 0.99f && g > 0.99f && u < 0.01f) 2 else if (r < 0.01f && g < 0.01f && u > 0.99f) 3 else if (r > 0.99f && g < 0.01f && u < 0.01f) 4 else if (r < 0.01f && g > 0.99f && u < 0.01f) 5 else -1
                if (s >= 0) { r = paint[s * 4 + 1]; g = paint[s * 4 + 2]; u = paint[s * 4 + 3] } }
            val p = sum[a]; val q = sum[b]; val w = sum[d]; val k = 1f / len
            out.add(floatArrayOf((p[0] - mx) * k, (p[1] - my) * k, (p[2] - mz) * k, (q[0] - mx) * k, (q[1] - my) * k, (q[2] - mz) * k, (w[0] - mx) * k, (w[1] - my) * k, (w[2] - mz) * k, r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), u.coerceIn(0f, 1f), ((p[0] + q[0] + w[0]) / 3f - lo[0]) * k))
        }
        fun area(t: FloatArray): Float { val ux = t[3] - t[0]; val uy = t[4] - t[1]; val uz = t[5] - t[2]; val vx = t[6] - t[0]; val vy = t[7] - t[1]; val vz = t[8] - t[2]; return (uy * vz - uz * vy).pow(2) + (uz * vx - ux * vz).pow(2) + (ux * vy - uy * vx).pow(2) }
        if (out.size > most && cells > 12) return facets(mesh, stride, paint, (cells * 0.88f).toInt(), most)          // (too finely made: on a wider grid, never with holes)
        val keep = if (out.size > most) { val a = out.map { it to area(it) }.sortedByDescending { it.second }; a.take(most).map { it.first } } else out
        val r = FloatArray(keep.size * 13); for ((i, t) in keep.withIndex()) t.copyInto(r, i * 13); return r
    }

    /** the solid from [facets] turned by [turn] and seen from [tilt] above, [w] x [h] px, as far as it is built ([built] 0..1: a net runs along it from the stern,
     *  the paint follows). Corners of the painted facets in [xy] (6 each, far ones first) with their colours in [col] (ARGB, 3 each); the net's lines in [net] (4 each).
     *  Returns how many facets and lines */
    fun solid(f: FloatArray, turn: Float, tilt: Float, built: Float, w: Float, h: Float, xy: FloatArray, col: IntArray, net: FloatArray): IntArray {
        val n = f.size / 13; val c = cos(turn); val s = sin(turn); val ct = cos(tilt); val st = sin(tilt); var hz = 0f; var hr = 0f; for (i in 0 until n * 3) { val o = i / 3 * 13 + i % 3 * 3; hz = max(hz, abs(f[o + 2])); hr = max(hr, hypot(f[o], f[o + 1])) }
        val k = min(w * 0.46f / max(0.1f, hr), h * 0.52f / max(0.05f, hz * ct + hr * st * 0.85f)) / 1.12f; val far = built * 1.75f; val near = far - 0.62f
        val z = FloatArray(n); val p = FloatArray(n * 6); val li = FloatArray(n)
        for (i in 0 until n) { val o = i * 13; val v = FloatArray(9); for (j in 0..2) { val x = f[o + j * 3]; val y = f[o + j * 3 + 1]; val q = f[o + j * 3 + 2]; val a = x * c - y * s; val b = x * s + y * c; val d = 1f / (1f + (b * ct - q * st) * 0.28f)
                v[j * 3] = a; v[j * 3 + 1] = b; v[j * 3 + 2] = q; p[i * 6 + j * 2] = w / 2 + a * k * d; p[i * 6 + j * 2 + 1] = h / 2 - (q * ct + b * st) * k * d; z[i] += b * ct - q * st }
            val ux = v[3] - v[0]; val uy = v[4] - v[1]; val uz = v[5] - v[2]; val vx = v[6] - v[0]; val vy = v[7] - v[1]; val vz = v[8] - v[2]; var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx; val l = max(1e-9f, sqrt(nx * nx + ny * ny + nz * nz)); nx /= l; ny /= l; nz /= l
            if (ny * ct - nz * st > 0f) { nx = -nx; ny = -ny; nz = -nz }        // (its side towards the eye)
            li[i] = 0.42f + 0.62f * max(0f, -0.45f * nx - 0.45f * ny + 0.77f * nz) }
        val by = (0 until n).sortedByDescending { z[it] }; var a = 0; var b = 0
        for (i in by) { val o = i * 13; val at = f[o + 12]
            if (at < near && a * 6 + 6 <= xy.size) { p.copyInto(xy, a * 6, i * 6, i * 6 + 6); val hot = (1f - (near - at) / 0.16f).coerceIn(0f, 1f); fun ch(v: Float, g: Float) = ((v.coerceIn(0f, 1f).pow(1f / 2.2f) * li[i] + (g - v * li[i]) * hot * 0.8f).coerceIn(0f, 1f) * 255f).toInt()
                val q = (255 shl 24) or (ch(f[o + 9], 0.75f) shl 16) or (ch(f[o + 10], 0.95f) shl 8) or ch(f[o + 11], 1f); col[a * 3] = q; col[a * 3 + 1] = q; col[a * 3 + 2] = q; a++ }
            else if (at < far && b * 4 + 12 <= net.size) for (j in 0..2) { net[b * 4] = p[i * 6 + j * 2]; net[b * 4 + 1] = p[i * 6 + j * 2 + 1]; net[b * 4 + 2] = p[i * 6 + (j * 2 + 2) % 6]; net[b * 4 + 3] = p[i * 6 + (j * 2 + 3) % 6]; b++ } }
        return intArrayOf(a, b)
    }
}
