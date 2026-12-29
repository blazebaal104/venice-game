// The light that belongs to the canals (docs/visual-guide 1.7, 2.6, 5.4): the shade of the clouds wandering over the city, the
// sun off the water dancing on walls and under bridges, and the water's dark edge at the foot of a wall. Two small pictures the
// shaders read: where the clouds are (core/CloudShade) and what is land within 48 m of the eye.
package com.blazebaal.venice.render

import android.opengl.GLES30.*
import com.blazebaal.venice.core.CloudShade
import com.blazebaal.venice.core.WorldMap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class CanalLight {
    companion object { const val CLOUDS = 14; const val SHORE = 15; private const val N = 192; private const val CELL = 0.5f }
    private var cloudT = 0; private var shoreT = 0; private var shade: CloudShade? = null
    private val shore = ByteArray(N * N); private val buf = ByteBuffer.allocateDirect(N * N).order(ByteOrder.nativeOrder())
    private var ox = Float.NaN; private var oy = 0f; private var rest = 0f
    /** how far the clouds have drifted, in the pattern's units (Shaders.SKY_FS): added up, so that a turn of the wind turns them and does not throw them about */
    var driftX = 0f; private set; var driftY = 0f; private set
    private val cloud = FloatArray(4); private var dance = 0f; private var edge = 0f
    fun lost() { cloudT = 0; shoreT = 0; ox = Float.NaN; shade?.let { rest = 0f } }

    private fun make(n: Int): Int { val t = IntArray(1); glGenTextures(1, t, 0); glBindTexture(GL_TEXTURE_2D, t[0]); glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, n, n, 0, GL_RED, GL_UNSIGNED_BYTE, null)
        for ((k, v) in listOf(GL_TEXTURE_MIN_FILTER to GL_LINEAR, GL_TEXTURE_MAG_FILTER to GL_LINEAR, GL_TEXTURE_WRAP_S to GL_CLAMP_TO_EDGE, GL_TEXTURE_WRAP_T to GL_CLAMP_TO_EDGE)) glTexParameteri(GL_TEXTURE_2D, k, v); return t[0] }
    private fun put(t: Int, b: ByteArray, n: Int) { buf.clear(); buf.put(b, 0, n * n); buf.position(0); glBindTexture(GL_TEXTURE_2D, t); glPixelStorei(GL_UNPACK_ALIGNMENT, 1); glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, n, n, 0, GL_RED, GL_UNSIGNED_BYTE, buf) }

    /** once a frame. [full]: Realistica with the switch on; otherwise only the clouds' drift goes on (the sky is fixed to the world in both looks) */
    fun update(dt: Float, world: WorldMap, cam: FloatArray, sun: FloatArray, sunLum: Float, wind: FloatArray, cover: Float, night: Float, wet: Float, full: Boolean, noise: () -> CloudShade?) {
        driftX += wind[0] * dt * 0.004f; driftY += wind[1] * dt * 0.004f
        if (!full) { cloud[3] = 0f; dance = 0f; edge = 0f; return }
        glActiveTexture(GL_TEXTURE0 + CLOUDS)
        if (cloudT == 0) cloudT = make(CloudShade.N)
        if (shoreT == 0) shoreT = make(N)
        val s = shade ?: noise().also { shade = it }; val z = max(sun[2], 0.2f)
        // from the ground up along the sun's ray to the clouds
        val sx = sun[0] / z * CloudShade.DECK * 1.1f + driftX; val sy = sun[1] / z * CloudShade.DECK * 1.1f + driftY
        if (s != null) {
            rest -= dt; if (rest <= 0f && s.step(cam[0] * CloudShade.PER_M + sx + wind[0] * 0.012f, cam[1] * CloudShade.PER_M + sy + wind[1] * 0.012f, cover, if (s.ready) 6 else CloudShade.N)) { put(cloudT, s.cells, CloudShade.N); rest = 3f }
            cloud[0] = (sx - s.ox) / CloudShade.SPAN; cloud[1] = (sy - s.oy) / CloudShade.SPAN; cloud[2] = CloudShade.PER_M / CloudShade.SPAN
            cloud[3] = if (s.ready) CloudShade.strength(sun[2], cover, night) else 0f
        }
        val nx = floor((cam[0] - N * CELL / 2) / CELL) * CELL; val ny = floor((cam[1] - N * CELL / 2) / CELL) * CELL
        if (ox.isNaN() || abs(nx - ox) > N * CELL * 0.4f || abs(ny - oy) > N * CELL * 0.4f) { ox = nx; oy = ny; world.sampleLand(shore, N, ox, oy, CELL, 0, N, 0, N); put(shoreT, shore, N) }
        else { val dx = ((nx - ox) / CELL).roundToInt(); val dy = ((ny - oy) / CELL).roundToInt(); if (abs(dx) >= 12 || abs(dy) >= 12) { ox += dx * CELL; oy += dy * CELL; world.moveLand(shore, N, ox, oy, CELL, dx, dy); put(shoreT, shore, N) } }
        fun st(a: Float, b: Float, v: Float) = ((v - a) / (b - a)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        dance = st(0.05f, 0.25f, sun[2]) * (1f - night) * (1f - st(0.6f, 0.95f, cover)) * (1f - st(0f, 0.3f, wet)) * (if (sunLum > 0f) 1f else 0f); edge = 1f
        glActiveTexture(GL_TEXTURE0)
    }
    /** the two pictures and their numbers for a program made with Shaders.COMMON (or, the clouds alone, COMMON_LOW) */
    fun bind(p: Program) {
        if (cloudT != 0) { glActiveTexture(GL_TEXTURE0 + CLOUDS); glBindTexture(GL_TEXTURE_2D, cloudT); glActiveTexture(GL_TEXTURE0 + SHORE); glBindTexture(GL_TEXTURE_2D, shoreT) }
        p.i("uClouds", CLOUDS); p.i("uShoreT", SHORE); p.vec4("uCloudAt", cloud[0], cloud[1], cloud[2], cloud[3])
        p.vec4("uShoreAt", if (ox.isNaN()) 0f else ox, oy, 1f / (N * CELL), edge); p.f("uDance", dance)
    }
}
