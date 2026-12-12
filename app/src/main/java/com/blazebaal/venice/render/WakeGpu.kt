// The wake simulation on the GPU: a 192 m x 192 m wave-equation heightfield (0.5 m cells) that follows the boat,
// stepped at a fixed 30 Hz in a fragment shader (ping-pong RGBA16F: height, previous height, foam, aeration).
// The CPU only describes the boat pose and the foam sources each step, so the simulation costs no CPU time and
// nothing is uploaded per frame (the old CPU version took several ms per step and stalled on a 1.6 MB upload).
package com.blazebaal.venice.render

import android.opengl.GLES30.*
import com.blazebaal.venice.core.Boat
import com.blazebaal.venice.core.WorldMap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class WakeGpu(private val tri: Mesh) {
    // 256 x 0.75 m cells at 20 Hz (was 384 x 0.5 m at 30 Hz): the same 192 m around the boat for about a third of the
    // GPU time - the wake you leave and the waves that keep going after you stop, less of the fine detail behind you
    val n = 256
    val cell = 0.75f
    val size = n * cell
    /** world position of the grid's (0,0) corner, always on whole cells */
    var ox = 0f; var oy = 0f
    var dirX = 1f; var dirY = 0f
    private val state = arrayOf(Target(n, n, true, false), Target(n, n, true, false))
    private var cur = 0
    val ok = state[0].isHdr && state[1].isHdr
    val tex get() = state[cur].tex
    private val prog = Program(Shaders.WAKESIM_VS, Shaders.WAKESIM_FS, "wakesim")
    private val solid = ByteArray(n * n)
    private val solidBuf = ByteBuffer.allocateDirect(n * n).order(ByteOrder.nativeOrder())
    private val solidTex: Int
    private var started = false
    private var acc = 0f
    private val stepDt = 1f / 20f
    private val c = 3.6f
    private val drv = com.blazebaal.venice.core.WakeDriver()
    // previous step's pose (for the hull's change of footprint)
    private val prevB = FloatArray(4); private val prevBb = FloatArray(4)
    /** the ACTV fleet, whose hulls disturb the same water */
    var fleet: LiveBoats? = null
    private val vPose = FloatArray(16); private val vInfo = FloatArray(16); private val vSize = FloatArray(8); private val vPrev = FloatArray(16)
    private val splats = FloatArray(64)
    private val fvPose = FloatArray(16); private val fvInfo = FloatArray(16); private val fvSize = FloatArray(8)
    /** the other players' boats this frame (net states: x, y, z, heading, .., speed [6], .., throttle [8]) */
    @Volatile var players: List<FloatArray> = emptyList()

    init {
        solidTex = Tex.create(n, n, GL_RED, solid, false, GL_R8)
        for (t in state) { t.bind(); glClearColor(0f, 0f, 0f, 0f); glClear(GL_COLOR_BUFFER_BIT) }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    private fun refreshSolid(world: WorldMap, i0: Int, i1: Int, j0: Int, j1: Int) {
        for (j in j0 until j1) for (i in i0 until i1)
            solid[j * n + i] = if (world.solid(ox + (i + 0.5f) * cell, oy + (j + 0.5f) * cell) > 0.5f) -1 else 0
    }

    /** Returns the shift (cells) the next step must apply when the window moved. */
    private fun recentre(b: Boat, world: WorldMap): IntArray {
        // most of the window behind the boat: the trail lasts much longer than the water ahead matters
        val bx = b.x - dirX * 45f; val by = b.y - dirY * 45f
        val nx = floor((bx - size / 2) / cell) * cell; val ny = floor((by - size / 2) / cell) * cell
        if (!started) {
            started = true; ox = nx; oy = ny; refreshSolid(world, 0, n, 0, n); uploadSolid(); return intArrayOf(0, 0)
        }
        val dx = ((nx - ox) / cell).roundToInt(); val dy = ((ny - oy) / cell).roundToInt()
        if (abs(dx) < 32 && abs(dy) < 32) return intArrayOf(0, 0)
        if (abs(dx) >= n || abs(dy) >= n) { ox = nx; oy = ny; refreshSolid(world, 0, n, 0, n); uploadSolid(); return intArrayOf(n, n) }
        // shift the land mask on the CPU, only compute the new strips
        val t = ByteArray(n * n)
        for (j in 0 until n) { val sj = j + dy; if (sj < 0 || sj >= n) continue
            for (i in 0 until n) { val si = i + dx; if (si in 0 until n) t[j * n + i] = solid[sj * n + si] } }
        t.copyInto(solid)
        ox += dx * cell; oy += dy * cell
        if (dx > 0) refreshSolid(world, n - dx, n, 0, n) else if (dx < 0) refreshSolid(world, 0, -dx, 0, n)
        if (dy > 0) refreshSolid(world, 0, n, n - dy, n) else if (dy < 0) refreshSolid(world, 0, n, 0, -dy)
        uploadSolid()
        return intArrayOf(dx, dy)
    }

    private fun uploadSolid() {
        solidBuf.position(0); solidBuf.put(solid); solidBuf.position(0)
        glBindTexture(GL_TEXTURE_2D, solidTex); glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, n, n, GL_RED, GL_UNSIGNED_BYTE, solidBuf)
    }

    /** Advance the simulation (fixed 30 Hz steps, at most 2 per frame). Leaves the default framebuffer bound. */
    fun update(dt: Float, b: Boat, throttle: Float, world: WorldMap) {
        if (!ok) return
        acc += min(dt, 0.1f)
        var steps = 0
        while (acc >= stepDt && steps < 2) { acc -= stepDt; step(b, throttle, world); steps++ }
        if (steps == 2) acc = 0f
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    private fun step(b: Boat, throttle: Float, world: WorldMap) {
        val dt = stepDt
        drv.prepare(b, throttle, dt)
        dirX = drv.dirX; dirY = drv.dirY
        val shift = recentre(b, world)
        if (prevB[0] == 0f && prevB[1] == 0f) { prevB[0] = b.x; prevB[1] = b.y; prevB[2] = b.heading }
        // ---- one step
        val dst = state[1 - cur]
        dst.bind()
        prog.use()
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, state[cur].tex); prog.i("uState", 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, solidTex); prog.i("uSolid", 1)
        prog.i("uN", n); prog.f("uCell", cell); glUniform2f(prog.loc("uOrigin"), ox, oy)
        glUniform2i(prog.loc("uShift"), shift[0], shift[1])
        prog.f("uDt", dt)
        prog.f("uK", (c * dt / cell).let { it * it })
        prog.f("uBeta", 0.10f * dt * dt / (cell * cell * cell * cell))
        prog.f("uNu", 0.18f * dt)
        prog.f("uDamp", 0.99505f)          // per 1/20 s step: the V fades over ~10 s
        prog.f("uSpongeMin", 0.86f)
        prog.f("uFoamDiff", 0.015f); prog.f("uAerDiff", 0.03f)
        glUniform4fv(prog.loc("uB0"), 1, drv.b0, 0); glUniform4fv(prog.loc("uB0b"), 1, drv.b0b, 0)
        glUniform4fv(prog.loc("uB1"), 1, prevB, 0); glUniform4fv(prog.loc("uB1b"), 1, prevBb, 0)
        glUniform2f(prog.loc("uHull"), Boat.HALF_LEN, Boat.HALF_BEAM)
        // ACTV boats in the window: hull displacement (their own V wake) + prop wash foam, astern = white churn
        // the other players first (their wake should look like ours), then the nearest vaporetti, 4 hulls in all
        var nv = 0
        for (q in players) {
            if (nv >= 4) break
            if (abs(q[0] - (ox + size / 2)) > size * 0.45f || abs(q[1] - (oy + size / 2)) > size * 0.45f) continue
            val sp = q[6]
            vPose[nv * 4] = q[0]; vPose[nv * 4 + 1] = q[1]; vPose[nv * 4 + 2] = q[3]
            vPose[nv * 4 + 3] = if (abs(sp) < 0.6f) 0f else 0.22f * min(1f, (abs(sp) - 0.6f) / 3f)
            vInfo[nv * 4] = q[8].coerceIn(-1f, 1f); vInfo[nv * 4 + 1] = 0f; vInfo[nv * 4 + 2] = sp; vInfo[nv * 4 + 3] = 0f
            vSize[nv * 2] = Boat.HALF_LEN; vSize[nv * 2 + 1] = Boat.HALF_BEAM
            nv++
        }
        if (nv < 4) {
            val m = fleet?.wakeHulls(ox + size / 2, oy + size / 2, size * 0.75f, fvPose, fvInfo, fvSize) ?: 0
            for (k in 0 until min(m, 4 - nv)) {
                for (j in 0 until 4) { vPose[nv * 4 + j] = fvPose[k * 4 + j]; vInfo[nv * 4 + j] = fvInfo[k * 4 + j] }
                vSize[nv * 2] = fvSize[k * 2]; vSize[nv * 2 + 1] = fvSize[k * 2 + 1]
                nv++
            }
        }
        drv.splats.copyInto(splats, 0, 0, drv.nSplat * 4)
        var ns = drv.nSplat
        for (k in 0 until nv) {
            val h = vPose[k * 4 + 2]; val sp = vInfo[k * 4 + 2]
            vPrev[k * 4] = vPose[k * 4] - cos(h) * sp * dt; vPrev[k * 4 + 1] = vPose[k * 4 + 1] - sin(h) * sp * dt
            vPrev[k * 4 + 2] = h; vPrev[k * 4 + 3] = vPose[k * 4 + 3]
            val thr = vInfo[k * 4]
            if (ns < 16 && abs(thr) > 0.15f) {
                val back = vSize[k * 2] + (if (thr < 0f) -1.5f else 1.5f)
                val o = ns * 4
                splats[o] = vPose[k * 4] - cos(h) * back; splats[o + 1] = vPose[k * 4 + 1] - sin(h) * back
                splats[o + 2] = vSize[k * 2 + 1] * (if (thr < 0f) 1.1f else 0.6f)
                splats[o + 3] = abs(thr) * dt * (if (thr < 0f) 1.6f else 0.45f) * (0.5f + 0.15f * sp)
                ns++
            }
        }
        glUniform4fv(prog.loc("uSplat"), 16, splats, 0); prog.i("uNSplat", ns)
        prog.i("uNV", nv)
        if (nv > 0) {
            glUniform4fv(prog.loc("uV0"), 4, vPose, 0); glUniform4fv(prog.loc("uV0b"), 4, vInfo, 0)
            glUniform4fv(prog.loc("uV1"), 4, vPrev, 0); glUniform2fv(prog.loc("uVH"), 4, vSize, 0)
        }
        glDisable(GL_DEPTH_TEST)
        tri.draw()
        glEnable(GL_DEPTH_TEST)
        cur = 1 - cur
        drv.b0.copyInto(prevB); drv.b0b.copyInto(prevBb)
    }
}
