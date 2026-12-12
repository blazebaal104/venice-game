// Navigation lights after dark (COLREG, as Venetian boats carry them): red on the port bow, green on the starboard
// bow, white astern (a masthead / all-round light on the bigger boats). Drawn as small glowing sprites - a bright core
// and a soft halo, never smaller than a couple of pixels so a boat shows far off on a dark lagoon - and a short
// shimmering streak on the water under each one. One draw for all of them; nothing is lit by them (no light passes).
// Vertex: centre x, y, z; corner u, v; colour r, g, b; size (m, negative = water streak).
package com.blazebaal.venice.render

import kotlin.math.*

class NavLights {
    companion object { const val F = 9; const val MAX = 4000 }
    val data = FloatArray(MAX * F); var n = 0; private set

    fun begin() { n = 0 }

    /** a boat: centre, heading, half length, half beam, height of its sidelights and of its white light above the water,
     *  and how strong the lights look (0 by day .. 1 at night) */
    fun boat(x: Float, y: Float, z: Float, h: Float, halfLen: Float, halfBeam: Float, sideZ: Float, whiteZ: Float, k: Float, bigWhite: Boolean = false) {
        if (k < 0.02f) return
        val c = cos(h); val s = sin(h)
        fun at(lx: Float, ly: Float) = floatArrayOf(x + c * lx - s * ly, y + s * lx + c * ly)
        val bx = halfLen * 0.55f
        val port = at(bx, halfBeam * 0.85f); val star = at(bx, -halfBeam * 0.85f)
        light(port[0], port[1], z + sideZ, 0.9f * k, 0.06f * k, 0.04f * k, 0.22f)
        light(star[0], star[1], z + sideZ, 0.05f * k, 0.85f * k, 0.25f * k, 0.22f)
        val st = at(-halfLen * 0.92f, 0f)
        light(st[0], st[1], z + whiteZ, 0.95f * k, 0.9f * k, 0.8f * k, if (bigWhite) 0.32f else 0.2f)
        if (bigWhite) { val m = at(halfLen * 0.25f, 0f); light(m[0], m[1], z + whiteZ + 1.2f, 0.95f * k, 0.92f * k, 0.85f * k, 0.3f) }
    }

    fun light(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, size: Float) {
        if (n + 12 > MAX) return
        quad(x, y, z, r, g, b, size)
        // its reflection: a streak on the water below, dimmer
        quad(x, y, 0.03f, r * 0.45f, g * 0.45f, b * 0.45f, -size * (1.5f + z * 0.8f))
    }

    private fun quad(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, size: Float) {
        fun v(u: Float, w: Float) { val o = n * F; data[o] = x; data[o + 1] = y; data[o + 2] = z; data[o + 3] = u; data[o + 4] = w; data[o + 5] = r; data[o + 6] = g; data[o + 7] = b; data[o + 8] = size; n++ }
        v(-1f, -1f); v(1f, -1f); v(1f, 1f); v(-1f, -1f); v(1f, 1f); v(-1f, 1f)
    }
}
