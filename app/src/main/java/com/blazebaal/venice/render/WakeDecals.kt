// Pre-baked wakes and water columns (assets/water/kelvin.png, spray.png, baked by tools/water/wake_sprites.py):
// instead of simulating the water, each boat lays a textured mesh along the path it has just followed - the Kelvin
// pattern (divergent and transverse waves inside the cusp lines, the churned wash, the slick) stretched over it by the
// distance from the stern, so the wake bends when the boat turns. Its layers change with the boat in real time: a slow
// boat leaves a short, calm V of small waves and no foam; a planing boat a long, narrower wake with white water, and
// throws up a column of water behind the propeller and spray sheets at the bow (animated sprite loops). The mesh is
// fine enough (6 columns, pieces of at most 3 m) to follow the waves it lies on instead of cutting under them.
// Vertex: x, y, z, u, v, amplitude (waves) or alpha (spray), foam.
package com.blazebaal.venice.render

import kotlin.math.*
import com.blazebaal.venice.core.WorldMap

class WakeDecals {
    private class Track {
        val px = FloatArray(N); val py = FloatArray(N); var head = 0; var count = 0; var seen = 0f
        /** the speed the wake still carries: it decays over ~10 s after the boat slows, so the old wake fades out */
        var energy = 0f
        var distance = 0f
    }
    companion object { const val N = 48; const val STEP = 2.5f; const val F = 7; const val MAX_V = 24000; const val TRAIL_V = 9600; const val COLS = 6; const val SPRAY_V = 1200; const val NEAR_V = 20000 }
    private val tracks = HashMap<Int, Track>()
    val wake by lazy { FloatArray(MAX_V * F) }; var wakeN = 0; private set
    val spray = FloatArray(SPRAY_V * F); var sprayN = 0; private set
    /** the water right at the hull: the boil behind the transom and the wash peeling off the sides */
    val near by lazy { FloatArray(NEAR_V * F) }; var nearN = 0; private set
    private val normX = FloatArray(80); private val normY = FloatArray(80)
    private val ptsX = FloatArray(80); private val ptsY = FloatArray(80); private val ptsD = FloatArray(80)
    // nearField scratch (was: an ArrayList + a FloatArray per path point, per side and per cell
    // corner, for every boat every frame) and the strip's u coordinates, computed once per boat
    private val nfX = FloatArray(48); private val nfY = FloatArray(48)
    private val colU = FloatArray(COLS + 1)
    private var sideX = 0f; private var sideY = 0f
    /** "Semplice": coarser wake mesh (fewer rows/columns/cells), same texture and shape.
     *  Set by GameRenderer (the map editor shares this file and has no ui.Settings) */
    var simple = false

    fun begin() { wakeN = 0; sprayN = 0; nearN = 0 }

    private fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    /** a boat's wake: id (stable per boat), centre, heading, speed m/s, half length, beam, its top speed (m/s), and
     *  whether it planes (light, fast hulls) */
    fun boat(id: Int, x: Float, y: Float, heading: Float, speed: Float, halfLen: Float, beam: Float, top: Float, planing: Boolean, time: Float, foamOnly: Boolean = false, world: WorldMap? = null) {
        val ch = cos(heading); val sh = sin(heading)
        val sx = x - ch * halfLen; val sy = y - sh * halfLen
        val t = tracks.getOrPut(id) { Track() }
        val elapsed = time - t.seen
        val dtT = elapsed.coerceIn(0f, 0.5f)
        t.seen = time
        val tdx = sx - t.px[t.head]; val tdy = sy - t.py[t.head]; val td2 = tdx * tdx + tdy * tdy
        val spacing = if (foamOnly) 0.78f else STEP
        if (t.count == 0 || td2 > (if (foamOnly) 81f else 1600f) || elapsed !in 0f..2f) {
            t.count = 1; t.head = 0; t.px[0] = sx; t.py[0] = sy; t.energy = 0f; t.distance = 0f
        }
        else if (td2 > spacing * spacing) {
            t.head = (t.head + 1) % N; t.px[t.head] = sx; t.py[t.head] = sy; t.count = min(N, t.count + 1)
            t.distance = min(110f,t.distance+sqrt(td2))
        }
        t.energy = max(t.energy * exp(-dtT / 5f), abs(speed))
        val sp = max(abs(speed), t.energy * 0.55f)
        // fades in from a standstill (a hard cut at some tiny speed made the whole wake blink on and off)
        val vis = smooth(0.25f, 3.2f, sp)
        val budget = if (foamOnly) TRAIL_V else MAX_V
        if (vis < 0.02f || wakeN + 6 * COLS > budget) return
        val f = (sp / max(top, 1f)).coerceIn(0f, 1.2f)
        // each hull its own: a little wider or narrower, a little more or less lively
        val rnd = ((id * 2654435761L.toInt()) ushr 8 and 255) / 255f
        val vary = 0.9f + 0.22f * rnd
        // the regimes: slow, a calm V of small waves; over the hump (a third of top speed) the bow wave and the stern
        // wave are at their highest, the wake is wide and heavy with foam; on the plane it narrows and stretches out
        // white; flat out it is a thin long ribbon
        val hump = if (planing) smooth(0.12f, 0.3f, f) * (1f - smooth(0.42f, 0.62f, f)) else smooth(0.35f, 0.7f, f) * (1f - smooth(0.85f, 1.1f, f)) * 0.6f
        val foam = (if (planing) smooth(0.35f, 0.95f, f) * 0.9f + 0.3f * hump else 0.25f * smooth(0.6f, 1f, f)).coerceAtMost(1f) * vis
        val amp = ((sp / 4f).coerceIn(0.15f, 1f) * (1f + 0.45f * hump) * vary).coerceAtMost(1.25f) * vis
        val len = if (foamOnly) min(t.distance,(8f+4.4f*sp).coerceIn(8f,52f))
            else if (planing && foam > 0f) (8f + sp * 3f + foam * sp * 2.5f).coerceAtMost(110f) * (1f - 0.25f * hump) else (6f + sp * 5f).coerceAtMost(46f)
        val tanK = 0.354f * (1f - 0.55f * smooth(0.45f, 1f, f) * min(foam, 1f)) * (1f + 0.55f * hump) * (0.94f + 0.12f * rnd)
        // the path back from the stern: the track's points, newest first, then straight on past its end, in pieces
        // of at most 3 m
        // "Semplice": pieces of 4.5 m and 4 columns instead of 3 m / 6 -- over half the vertices
        val piece = if (simple) 4.5f else 3f
        val cols = if (foamOnly) 4 else if (simple) 4 else COLS
        if (foamOnly && len < 0.78f) return
        val trailStrength = if (foamOnly) (0.44f+0.38f*smooth(0.7f,8f,sp))*smooth(0.22f,2.1f,sp) else amp
        for (c in 0..cols) colU[c] = c.toFloat() / cols
        ptsX[0] = sx; ptsY[0] = sy; ptsD[0] = 0f
        var n = 1
        var k = 0; var dirx = -ch; var diry = -sh
        var guard = 0
        while (ptsD[n - 1] < len - 0.01f && n < ptsX.size && guard++ < 400) {
            val ax = ptsX[n - 1]; val ay = ptsY[n - 1]
            var bx: Float; var by: Float
            if (k < t.count) {
                val i = (t.head - k + N) % N
                bx = t.px[i]; by = t.py[i]
                val ddx = bx - ax; val ddy = by - ay
                if (ddx * ddx + ddy * ddy < 0.25f) { k++; continue }
            } else {
                if (foamOnly) break // no foam on water the prop has not crossed
                bx = ax + dirx * piece; by = ay + diry * piece
            }
            val el = hypot(bx - ax, by - ay)
            dirx = (bx - ax) / el; diry = (by - ay) / el
            val spacingHere = if (foamOnly && ptsD[n-1] < 4f) 0.50f else piece
            val step = min(min(el, spacingHere), len - ptsD[n - 1])
            ptsX[n] = ax + dirx * step; ptsY[n] = ay + diry * step; ptsD[n] = ptsD[n - 1] + step
            if (k < t.count && step >= el - 1e-3f) k++              // reached that track point: on to the next
            n++
        }
        // Adjacent rows share their cross-section even when a boat turns.
        for (i in 0 until n) {
            val lo = max(i-1, 0)
            val hi = min(i+1, n-1)
            val dx = ptsX[hi] - ptsX[lo]
            val dy = ptsY[hi] - ptsY[lo]
            val d = sqrt(dx*dx + dy*dy)
            if (i > 0 && (d < 0.001f || dx*normY[i-1] - dy*normX[i-1] < 0f)) {
                n = i
                break
            }
            normX[i] = -dy / max(0.001f,d)
            normY[i] = dx / max(0.001f,d)
        }
        for (i in 0 until n - 1) {
            if (wakeN + cols * 6 > budget) return
            val ax = ptsX[i]; val ay = ptsY[i]; val bx = ptsX[i + 1]; val by = ptsY[i + 1]
            if (foamOnly && world != null && world.solid((ax+bx)*0.5f,(ay+by)*0.5f)>0.5f) continue
            val nx = normX[i]; val ny = normY[i]
            val endX = normX[i+1]; val endY = normY[i+1]
            val d0 = ptsD[i]; val d1 = min(ptsD[i + 1], len)
            val base = (beam*0.47f).coerceIn(0.64f,1.42f)
            val w0 = if (foamOnly) base+0.57f*smooth(0f,9f,d0) else (beam*0.5f+d0*tanK)/0.94f
            val w1 = if (foamOnly) base+0.57f*smooth(0f,9f,d1) else (beam*0.5f+d1*tanK)/0.94f
            val reach = if (foamOnly) max(0.8f,ptsD[n-1]) else len
            val v0 = d0/reach; val v1 = d1/reach
            val info0 = if (foamOnly) d0 else foam; val info1 = if (foamOnly) d1 else foam
            for (c in 0 until cols) {
                val u0 = colU[c]; val u1 = colU[c + 1]
                val s0 = u0 * 2f - 1f; val s1 = u1 * 2f - 1f
                val x00 = ax + nx * w0 * s0; val y00 = ay + ny * w0 * s0
                val x10 = ax + nx * w0 * s1; val y10 = ay + ny * w0 * s1
                val x11 = bx + endX * w1 * s1; val y11 = by + endY * w1 * s1
                val x01 = bx + endX * w1 * s0; val y01 = by + endY * w1 * s0
                put(x00, y00, 0f, u0, v0, trailStrength, info0); put(x10, y10, 0f, u1, v0, trailStrength, info0); put(x11, y11, 0f, u1, v1, trailStrength, info1)
                put(x00, y00, 0f, u0, v0, trailStrength, info0); put(x11, y11, 0f, u1, v1, trailStrength, info1); put(x01, y01, 0f, u0, v1, trailStrength, info1)
            }
        }
    }

    private fun put(x: Float, y: Float, z: Float, u: Float, v: Float, a: Float, f: Float) {
        val o = wakeN * F; wake[o] = x; wake[o + 1] = y; wake[o + 2] = z; wake[o + 3] = u; wake[o + 4] = v; wake[o + 5] = a; wake[o + 6] = f; wakeN++
    }

    /** The water at the hull, where the far wake can't show it: the churned, boiling mound behind the transom (the
     *  propeller wash, bigger and whiter the harder the boat is pushed) and the white water peeling off both sides of
     *  the hull while it is still pushing water (over the hump); on the plane it is thin lines at the chines, not wings.
     *  Cut in small cells (`cell` metres) so the foam lies on the waves instead of cutting through them. Everything
     *  fades in from a standstill. Vertex: x, y, 0, u (0 at the hull .. 1 outer edge), v (0 forward .. 1 aft), strength,
     *  kind (0 boil, 1 side) */
    /** where each boat's transom has been in the last few seconds (one point every ~0.8 m): the boil behind it follows
     *  this, so in a turn the foam bends with the boat instead of standing out straight behind it like a board */
    private class Path { val x = FloatArray(40); val y = FloatArray(40); var head = 0; var count = 0; var seen = 0f }
    private val paths = HashMap<Int, Path>()
    private var pathTime = 0f

    /** one near-field vertex from boat-local (lx, ly): no local fun capturing nearN (that allocated) */
    private fun putNear(x: Float, y: Float, c: Float, s: Float, lx: Float, ly: Float, u: Float, v: Float, a: Float, k: Float) {
        val o = nearN * F; near[o] = x + c * lx - s * ly; near[o + 1] = y + s * lx + c * ly; near[o + 2] = 0f
        near[o + 3] = u; near[o + 4] = v; near[o + 5] = a; near[o + 6] = k; nearN++
    }
    /** a patch between four local points (hull side a-b at u 0..1 across, v 0 at a-d..1 at b-c), cut into cells */
    private fun patch(x: Float, y: Float, c: Float, s: Float, x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float,
                      u0: Float, u1: Float, v0: Float, v1: Float, a: Float, k: Float, nu: Int, nv: Int) {
        if (nearN + nu * nv * 6 > NEAR_V) return
        // corners: 0 = (u0, v0), 1 = (u1, v0), 2 = (u1, v1), 3 = (u0, v1)
        for (i in 0 until nv) for (j in 0 until nu) {
            val fu0 = j / nu.toFloat(); val fu1 = (j + 1) / nu.toFloat(); val fv0 = i / nv.toFloat(); val fv1 = (i + 1) / nv.toFloat()
            val uu0 = u0 + (u1 - u0) * fu0; val uu1 = u0 + (u1 - u0) * fu1
            val vv0 = v0 + (v1 - v0) * fv0; val vv1 = v0 + (v1 - v0) * fv1
            putNear(x, y, c, s, (x0 * (1 - fu0) + x1 * fu0) * (1 - fv0) + (x3 * (1 - fu0) + x2 * fu0) * fv0,
                (y0 * (1 - fu0) + y1 * fu0) * (1 - fv0) + (y3 * (1 - fu0) + y2 * fu0) * fv0, uu0, vv0, a, k)
            putNear(x, y, c, s, (x0 * (1 - fu1) + x1 * fu1) * (1 - fv0) + (x3 * (1 - fu1) + x2 * fu1) * fv0,
                (y0 * (1 - fu1) + y1 * fu1) * (1 - fv0) + (y3 * (1 - fu1) + y2 * fu1) * fv0, uu1, vv0, a, k)
            putNear(x, y, c, s, (x0 * (1 - fu1) + x1 * fu1) * (1 - fv1) + (x3 * (1 - fu1) + x2 * fu1) * fv1,
                (y0 * (1 - fu1) + y1 * fu1) * (1 - fv1) + (y3 * (1 - fu1) + y2 * fu1) * fv1, uu1, vv1, a, k)
            putNear(x, y, c, s, (x0 * (1 - fu0) + x1 * fu0) * (1 - fv0) + (x3 * (1 - fu0) + x2 * fu0) * fv0,
                (y0 * (1 - fu0) + y1 * fu0) * (1 - fv0) + (y3 * (1 - fu0) + y2 * fu0) * fv0, uu0, vv0, a, k)
            putNear(x, y, c, s, (x0 * (1 - fu1) + x1 * fu1) * (1 - fv1) + (x3 * (1 - fu1) + x2 * fu1) * fv1,
                (y0 * (1 - fu1) + y1 * fu1) * (1 - fv1) + (y3 * (1 - fu1) + y2 * fu1) * fv1, uu1, vv1, a, k)
            putNear(x, y, c, s, (x0 * (1 - fu0) + x1 * fu0) * (1 - fv1) + (x3 * (1 - fu0) + x2 * fu0) * fv1,
                (y0 * (1 - fu0) + y1 * fu0) * (1 - fv1) + (y3 * (1 - fu0) + y2 * fu0) * fv1, uu0, vv1, a, k)
        }
    }
    /** the across-direction at path point k (perpendicular to the path), into sideX/sideY */
    private fun sideInto(nPts: Int, k: Int, c: Float, s: Float) {
        val a0 = max(0, k - 1); val a1 = min(nPts - 1, k + 1)
        var dx = nfX[a0] - nfX[a1]; var dy = nfY[a0] - nfY[a1]
        if (k == 0) { dx = c; dy = s }
        val l = max(hypot(dx, dy), 1e-4f); sideX = -dy / l; sideY = dx / l
    }

    fun nearField(x: Float, y: Float, heading: Float, speed: Float, halfLen: Float, beam: Float, top: Float, planing: Boolean, cell: Float = 1.1f, id: Int = Int.MIN_VALUE) {
        val sp = abs(speed); val vis = smooth(0.3f, 4.5f, sp)
        if (vis < 0.02f || nearN + 400 > NEAR_V) return
        // "Semplice": bigger cells and 2 across instead of 3 (the foam texture is soft; it reads the same)
        val cellEff = if (simple) cell * 1.6f else cell; val across = if (simple) 2 else 3
        val f = (sp / max(top, 1f)).coerceIn(0f, 1.2f)
        val c = cos(heading); val s = sin(heading)
        val hb = beam * 0.5f
        // the boil: from the transom back, a little wider than the boat; it grows with the push of the prop and is
        // shorter on the plane than over the hump (the hull is lifted, the wash is thrown up into the column)
        val hump = if (planing) smooth(0.1f, 0.28f, f) * (1f - smooth(0.4f, 0.6f, f)) else 0f
        val boilA = (if (planing) 0.15f + 0.85f * smooth(0.1f, 0.7f, f) else 0.25f + 0.5f * smooth(0.3f, 1f, f)).coerceAtMost(1f) * vis
        val bl = (1.2f + sp * (if (planing) 0.22f else 0.8f)) * (1f + 0.4f * hump)
        val tx = x - c * halfLen; val ty = y - s * halfLen
        // the path behind the transom: this boat's own recent track, or straight back if it has none yet
        // (into scratch arrays: this used to allocate a list and a FloatArray per point, per boat, per frame)
        var nPts = 0; nfX[nPts] = tx; nfY[nPts] = ty; nPts++
        if (id != Int.MIN_VALUE) {
            val pa = paths.getOrPut(id) { Path() }
            val pdx = tx - pa.x[pa.head]; val pdy = ty - pa.y[pa.head]; val pd2 = pdx * pdx + pdy * pdy
            if (pa.count == 0 || pd2 > 36f || pathTime - pa.seen !in 0f..2f) { pa.count = 1; pa.head = 0; pa.x[0] = tx; pa.y[0] = ty }
            else if (pd2 > 0.64f) { pa.head = (pa.head + 1) % 40; pa.x[pa.head] = tx; pa.y[pa.head] = ty; pa.count = min(40, pa.count + 1) }
            pa.seen = pathTime
            var acc = 0f; var px = tx; var py = ty
            for (k in 0 until pa.count) {
                val i = (pa.head - k + 40) % 40
                val d = hypot(pa.x[i] - px, pa.y[i] - py)
                if (d < 0.3f) continue
                if (acc + d >= bl) { val ff = (bl - acc) / d; nfX[nPts] = px + (pa.x[i] - px) * ff; nfY[nPts] = py + (pa.y[i] - py) * ff; nPts++; acc = bl; break }
                nfX[nPts] = pa.x[i]; nfY[nPts] = pa.y[i]; nPts++; acc += d; px = pa.x[i]; py = pa.y[i]
            }
            if (acc < bl - 0.05f) { nfX[nPts] = px - c * (bl - acc); nfY[nPts] = py - s * (bl - acc); nPts++ }
        } else { nfX[nPts] = tx - c * bl; nfY[nPts] = ty - s * bl; nPts++ }
        // the strip: cells about `cell` long, three across (two in Semplice), widening aft; u 0..1 across, v 0..1 down the length
        var total = 0f; for (k in 1 until nPts) total += hypot(nfX[k] - nfX[k - 1], nfY[k] - nfY[k - 1])
        if (total > 0.05f && nearN + nPts * 30 < NEAR_V) {
            var vAcc = 0f
            sideInto(nPts, 0, c, s); var prevSx = sideX; var prevSy = sideY
            for (k in 1 until nPts) {
                val segL = hypot(nfX[k] - nfX[k - 1], nfY[k] - nfY[k - 1])
                val sub = max(1, ceil(segL / cellEff).toInt())
                sideInto(nPts, k, c, s); val skx = sideX; val sky = sideY
                for (q in 0 until sub) {
                    if (nearN + across * 6 > NEAR_V) return
                    val f0 = q / sub.toFloat(); val f1 = (q + 1) / sub.toFloat()
                    val v0 = (vAcc + segL * f0) / total; val v1 = (vAcc + segL * f1) / total
                    val cx0 = nfX[k - 1] + (nfX[k] - nfX[k - 1]) * f0; val cy0 = nfY[k - 1] + (nfY[k] - nfY[k - 1]) * f0
                    val cx1 = nfX[k - 1] + (nfX[k] - nfX[k - 1]) * f1; val cy1 = nfY[k - 1] + (nfY[k] - nfY[k - 1]) * f1
                    val nx0 = prevSx + (skx - prevSx) * f0; val ny0 = prevSy + (sky - prevSy) * f0
                    val nx1 = prevSx + (skx - prevSx) * f1; val ny1 = prevSy + (sky - prevSy) * f1
                    for (j in 0 until across) {
                        val u0 = j / across.toFloat(); val u1 = (j + 1) / across.toFloat()
                        val w00 = hb * (0.9f + 0.5f * v0) * (u0 * 2f - 1f); val w01 = hb * (0.9f + 0.5f * v0) * (u1 * 2f - 1f)
                        val w10 = hb * (0.9f + 0.5f * v1) * (u0 * 2f - 1f); val w11 = hb * (0.9f + 0.5f * v1) * (u1 * 2f - 1f)
                        var o = nearN * F
                        near[o] = cx0 + nx0 * w00; near[o + 1] = cy0 + ny0 * w00; near[o + 2] = 0f; near[o + 3] = u0; near[o + 4] = v0; near[o + 5] = boilA; near[o + 6] = 0f; o += F
                        near[o] = cx0 + nx0 * w01; near[o + 1] = cy0 + ny0 * w01; near[o + 2] = 0f; near[o + 3] = u1; near[o + 4] = v0; near[o + 5] = boilA; near[o + 6] = 0f; o += F
                        near[o] = cx1 + nx1 * w11; near[o + 1] = cy1 + ny1 * w11; near[o + 2] = 0f; near[o + 3] = u1; near[o + 4] = v1; near[o + 5] = boilA; near[o + 6] = 0f; o += F
                        near[o] = cx0 + nx0 * w00; near[o + 1] = cy0 + ny0 * w00; near[o + 2] = 0f; near[o + 3] = u0; near[o + 4] = v0; near[o + 5] = boilA; near[o + 6] = 0f; o += F
                        near[o] = cx1 + nx1 * w11; near[o + 1] = cy1 + ny1 * w11; near[o + 2] = 0f; near[o + 3] = u1; near[o + 4] = v1; near[o + 5] = boilA; near[o + 6] = 0f; o += F
                        near[o] = cx1 + nx1 * w10; near[o + 1] = cy1 + ny1 * w10; near[o + 2] = 0f; near[o + 3] = u0; near[o + 4] = v1; near[o + 5] = boilA; near[o + 6] = 0f
                        nearN += 6
                    }
                }
                vAcc += segL; prevSx = skx; prevSy = sky
            }
        }
        // the side wash: the bow wave breaking along the hull. Strongest while the hull pushes water (the hump), it
        // thins to lines at the chines as the boat comes up on the plane, and is almost gone flat out
        val sideA = if (planing) 0.7f * hump * smooth(0.08f, 0.2f, f) else 0.35f * smooth(0.2f, 1f, f)
        if (sideA * vis > 0.03f) {
            val out = (0.35f + sp * 0.05f) * (1f - 0.55f * smooth(0.5f, 1f, f))
            var sd = -1
            while (sd <= 1) {
                for (i in 0 until 4) {
                    val xa = when (i) { 0 -> halfLen * 0.45f; 1 -> halfLen * 0.1f; 2 -> -halfLen * 0.35f; else -> -halfLen * 0.75f }
                    val xb = when (i) { 0 -> halfLen * 0.1f; 1 -> -halfLen * 0.35f; 2 -> -halfLen * 0.75f; else -> -halfLen * 1.05f }
                    val v0 = i / 4f; val v1 = (i + 1) / 4f
                    val h0 = hb * (0.75f + 0.25f * v0); val h1 = hb * (0.75f + 0.25f * v1)
                    val o0 = out * (0.4f + 0.6f * v0); val o1 = out * (0.4f + 0.6f * v1)
                    val nvv = ceil(abs(xb - xa) / cellEff).toInt().coerceIn(1, 4)
                    patch(x, y, c, s, xa, sd * h0, xa, sd * (h0 + o0), xb, sd * (h1 + o1), xb, sd * h1, 0f, 1f, v0, v1, sideA * vis, 1f, if (simple) 1 else 2, nvv)
                }
                sd += 2
            }
        }
    }

    /** forget the tracks of boats not seen for a while */
    fun end(time: Float) { pathTime = time; if (tracks.size > 40) tracks.entries.removeAll { time - it.value.seen > 5f }; if (paths.size > 40) paths.entries.removeAll { time - it.value.seen > 5f } }

    /** The water a planing boat throws up: the rooster tail behind the propeller (column 0..1: how big) and the spray
     *  sheets along the bow (bow 0..1). Sprites turned to the camera about the vertical; an 8-frame loop. */
    fun throwUp(id: Int, x: Float, y: Float, heading: Float, halfLen: Float, halfBeam: Float, column: Float, bow: Float, camX: Float, camY: Float, time: Float, prop: Float = halfLen + 0.3f) {
        val c = cos(heading); val s = sin(heading)
        val frame = ((time * 14f).toInt() + id * 3) and 7
        if (column > 0.03f) {
            // a 115 hp runabout's rooster tail: long and low (up to ~2 m high, ~4 m long), not a geyser hiding the boat
            var h = 0.22f + column * 0.85f; val w = h * 1.35f
            run { val vx = camX - x; val vy = camY - y; val vl = max(hypot(vx, vy), 1e-3f); val side = abs((vx * -s + vy * c) / vl); h *= 0.5f + 0.5f * side }
            // the column starts at the propeller and leans back: its base a little astern of the transom
            val bx = x - c * prop; val by = y - s * prop
            var fx = camX - bx; var fy = camY - by; val fl = max(hypot(fx, fy), 1e-3f); fx /= fl; fy /= fl
            // screen-right on the sprite = astern: whether astern is to the right as seen from the camera
            val astRight = (-c) * (-fy) + (-s) * fx > 0f
            val rx = -fy * w; val ry = fx * w
            // the propeller sits at a third of the sprite's width from its left (u 0.32 in the bake)
            val l = 0.32f
            val ax: Float; val ay: Float; val ex: Float; val ey: Float
            if (astRight) { ax = bx - rx * l; ay = by - ry * l; ex = bx + rx * (1 - l); ey = by + ry * (1 - l) }
            else { ax = bx + rx * l; ay = by + ry * l; ex = bx - rx * (1 - l); ey = by - ry * (1 - l) }
            quad(ax, ay, ex, ey, -0.15f, h, frame, 0, min(0.5f, column * 0.64f))
        }
        if (bow > 0.05f) {
            var sd = -1; while (sd <= 1) {
                // a sheet of spray comes and goes (the hull meets a wave, lets go of it): irregular bursts per side,
                // never a fixed wing
                val ph = time * (1.7f + 0.37f * sd) + id * 1.3f + sd * 2.1f
                val pulse = (0.5f + 0.5f * sin(ph) * sin(ph * 0.61f + 1.7f) + 0.25f * sin(ph * 2.3f)).coerceIn(0f, 1f)
                val bb = bow * pulse * pulse
                if (bb < 0.05f) { sd += 2; continue }
                val h = 0.25f + bb * 0.8f; val l = 1.0f + bb * 2.0f
                // from a third of the hull back from the stem, outward and aft
                val ox = x + c * halfLen * 0.4f - s * halfBeam * sd; val oy = y + s * halfLen * 0.4f + c * halfBeam * sd
                val ex = ox - c * l * 0.85f - s * l * 0.5f * sd; val ey = oy - s * l * 0.85f + c * l * 0.5f * sd
                quad(ox, oy, ex, ey, -0.05f, h, (frame + 4 * (sd + 1) / 2) and 7, 1, min(1f, bb * 1.3f))
                sd += 2
            }
        }
    }

    /** The spray a slam throws: when the hull slaps back down (porpoising, or landing from a jump) the water under it
     *  is thrown out sideways in sheets along the hull, up to a couple of metres high. They stay where the hull hit
     *  (the boat runs on out of them): shoot up in a fifth of a second, spread out, fall back and thin away in about
     *  a second. A few per side, staggered along the hull and in time, so it never looks like one stamped sprite. */
    private class Burst(val x: Float, val y: Float, val heading: Float, val halfLen: Float, val halfBeam: Float, val power: Float, val t0: Float, val seed: Int)
    private val bursts = ArrayList<Burst>()
    fun slam(x: Float, y: Float, heading: Float, halfLen: Float, halfBeam: Float, power: Float, time: Float) {
        if (bursts.size > 6) bursts.removeAt(0)
        bursts.add(Burst(x, y, heading, halfLen, halfBeam, power.coerceIn(0.2f, 1.3f), time, (time * 1000f).toInt()))
    }
    fun bursts(time: Float) {
        bursts.removeAll { time - it.t0 > 1.3f }
        for (b in bursts) {
            val c = cos(b.heading); val s = sin(b.heading)
            var sd = -1; while (sd <= 1) { for (k in 0 until 3) {
                val tt = time - b.t0 - k * 0.05f - (if (sd > 0) 0.02f else 0f)
                if (tt <= 0f) continue
                val jit = ((b.seed * 7 + k * 13 + sd * 5) and 15) / 15f        // 0..1, fixed per sheet
                val along = b.halfLen * (0.45f - 0.4f * k)                    // bow, amidships, aft of amidships
                val rise = (tt / 0.18f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) }
                val hMax = b.power * (1.1f + 1.3f * (1f - k * 0.3f)) * (0.8f + 0.4f * jit)
                val h = hMax * rise
                val z0 = -0.05f - max(0f, tt - 0.35f).let { it * it } * 5f        // the sheet falls back
                val a = b.power * (1f - tt / 1.2f).coerceIn(0f, 1f) * (if (k == 0) 1f else 0.85f)
                if (a < 0.03f || h + z0 < 0.05f) continue
                val l = 0.8f + tt * (2.6f + jit) * b.power                     // spreading outward
                val ox = b.x + c * along - s * b.halfBeam * sd; val oy = b.y + s * along + c * b.halfBeam * sd
                val ex = ox - s * l * sd - c * l * 0.35f; val ey = oy + c * l * sd - s * l * 0.35f
                quad(ox, oy, ex, ey, z0, h, (b.seed + k * 3 + sd) and 7, 1, min(1f, a))
            }; sd += 2 }
        }
    }

    private fun quad(ax: Float, ay: Float, bx: Float, by: Float, z0: Float, h: Float, frame: Int, row: Int, alpha: Float) {
        if (sprayN + 6 > SPRAY_V) return
        val u0 = frame / 8f; val u1 = (frame + 1) / 8f
        val vTop = row * 0.5f; val vBot = row * 0.5f + 0.5f
        var o = sprayN * F
        spray[o] = ax; spray[o + 1] = ay; spray[o + 2] = z0; spray[o + 3] = u0; spray[o + 4] = vBot; spray[o + 5] = alpha; spray[o + 6] = 0f; o += F
        spray[o] = bx; spray[o + 1] = by; spray[o + 2] = z0; spray[o + 3] = u1; spray[o + 4] = vBot; spray[o + 5] = alpha; spray[o + 6] = 0f; o += F
        spray[o] = bx; spray[o + 1] = by; spray[o + 2] = z0 + h; spray[o + 3] = u1; spray[o + 4] = vTop; spray[o + 5] = alpha; spray[o + 6] = 0f; o += F
        spray[o] = ax; spray[o + 1] = ay; spray[o + 2] = z0; spray[o + 3] = u0; spray[o + 4] = vBot; spray[o + 5] = alpha; spray[o + 6] = 0f; o += F
        spray[o] = bx; spray[o + 1] = by; spray[o + 2] = z0 + h; spray[o + 3] = u1; spray[o + 4] = vTop; spray[o + 5] = alpha; spray[o + 6] = 0f; o += F
        spray[o] = ax; spray[o + 1] = ay; spray[o + 2] = z0 + h; spray[o + 3] = u0; spray[o + 4] = vTop; spray[o + 5] = alpha; spray[o + 6] = 0f
        sprayN += 6
    }
}
