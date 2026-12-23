// Navigation lights after dark (COLREG, as Venetian boats carry them): red on the port bow, green on the starboard
// bow, each seen only across its own 112.5 degree arc (from dead ahead to just abaft the beam on its side); white
// astern, seen across the 135 degrees behind; an all-round white on a short pole on the small boats, a masthead light
// high up on the bigger ones. Drawn as small glowing sprites - a tight bright core and a soft halo, never smaller
// than a couple of pixels so a boat shows far off on a dark lagoon - and a short shimmering streak on the water under
// each one. One draw for all of them; nothing is lit by them (no light passes).
// Vertex: centre x, y, z; corner u, v; colour r, g, b; size (m, negative = water streak).
package com.blazebaal.venice.render

import kotlin.math.*

class NavLights {
    companion object {
        const val F = 9; const val MAX = 4000
        /** LED colours as they read at night: a deep red, a blue-green, a slightly warm white */
        val RED = floatArrayOf(1.0f, 0.07f, 0.04f); val GREEN = floatArrayOf(0.05f, 0.95f, 0.45f); val WHITE = floatArrayOf(1.0f, 0.92f, 0.78f)
        const val SIDE_ARC = 112.5f; const val STERN_ARC = 135f
    }
    val data = FloatArray(MAX * F); var n = 0; private set
    private var cx = 0f; private var cy = 0f

    fun begin(camX: Float, camY: Float) { n = 0; cx = camX; cy = camY }

    /** how much of a light the camera sees. Real sidelights are hidden outside their arcs, but the game's camera sits
     *  behind the boat: with the arcs the player never saw their own lights (only when swinging the camera round), so
     *  every light shows from every side, a little dimmer from behind its arc (the glow on the hull). */
    private fun seen(x: Float, y: Float, fx: Float, fy: Float, arc: Float): Float {
        if (arc >= 360f) return 1f
        return 0.55f + 0.45f * seenArc(x, y, fx, fy, arc)
    }
    private fun seenArc(x: Float, y: Float, fx: Float, fy: Float, arc: Float): Float {
        val dx = cx - x; val dy = cy - y; val d = hypot(dx, dy)
        if (d < 0.5f) return 1f
        val a = Math.toDegrees(acos(((dx * fx + dy * fy) / (d * hypot(fx, fy))).coerceIn(-1f, 1f).toDouble())).toFloat()
        return (1f - ((a - arc / 2f) / 6f)).coerceIn(0f, 1f)
    }

    /** an NPC boat: centre, heading, half length, half beam, height of its sidelights and of its white light above
     *  the water, and how strong the lights look (0 by day .. 1 at night) */
    fun boat(x: Float, y: Float, z: Float, h: Float, halfLen: Float, halfBeam: Float, sideZ: Float, whiteZ: Float, k: Float, bigWhite: Boolean = false) {
        if (k < 0.02f) return
        val c = cos(h); val s = sin(h)
        fun wx(lx: Float, ly: Float) = x + c * lx - s * ly
        fun wy(lx: Float, ly: Float) = y + s * lx + c * ly
        val bx = halfLen * 0.6f
        // the side lights face 56 degrees off the bow, each to its own side
        val pa = h + Math.toRadians(56.25).toFloat(); val sa = h - Math.toRadians(56.25).toFloat()
        lit(wx(bx, halfBeam * 0.8f), wy(bx, halfBeam * 0.8f), z + sideZ, RED, k * seen(wx(bx, halfBeam * 0.8f), wy(bx, halfBeam * 0.8f), cos(pa), sin(pa), SIDE_ARC), 0.1f)
        lit(wx(bx, -halfBeam * 0.8f), wy(bx, -halfBeam * 0.8f), z + sideZ, GREEN, k * seen(wx(bx, -halfBeam * 0.8f), wy(bx, -halfBeam * 0.8f), cos(sa), sin(sa), SIDE_ARC), 0.1f)
        if (bigWhite) {
            // a masthead light forward of amidships (225 degrees ahead) and a stern light
            val mx = wx(halfLen * 0.25f, 0f); val my = wy(halfLen * 0.25f, 0f)
            lit(mx, my, z + whiteZ + 1.2f, WHITE, k * seen(mx, my, c, s, 225f), 0.16f)
            val tx = wx(-halfLen * 0.9f, 0f); val ty = wy(-halfLen * 0.9f, 0f)
            lit(tx, ty, z + whiteZ, WHITE, k * seen(tx, ty, -c, -s, STERN_ARC), 0.13f)
        } else {
            // small boats: an all-round white on a short pole near the stern, clear of the engine
            val tx = wx(-halfLen * 0.7f, halfBeam * 0.5f); val ty = wy(-halfLen * 0.7f, halfBeam * 0.5f)
            lit(tx, ty, z + whiteZ + 0.35f, WHITE, k, 0.11f)
        }
    }

    /** the player's boat (and the others in the room): red and green fixed to the hull through its model matrix, so
     *  they rise, pitch and roll with it. Positions in the boat model's own coordinates. */
    fun ownBoat(m: FloatArray, k: Float) = hull(m, k)
    /** a boat with the player's model (yours, the other players'): lights fixed to the hull through its matrix */
    fun hull(m: FloatArray, k: Float) {
        if (k < 0.02f) return
        fun w(x: Float, y: Float, z: Float) = floatArrayOf(m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14])
        val fx = m[0]; val fy = m[1]                                      // the bow's direction
        val h = atan2(fy, fx)
        val pa = h + Math.toRadians(56.25).toFloat(); val sa = h - Math.toRadians(56.25).toFloat()
        // set into the topsides under the gunwale, forward, each on its own side (not on the bow rail); no white light
        val p = w(5.4f, 0.94f, 0.46f); val s = w(5.4f, -0.94f, 0.46f)
        lit(p[0], p[1], p[2], RED, k * seen(p[0], p[1], cos(pa), sin(pa), SIDE_ARC), 0.08f)
        lit(s[0], s[1], s[2], GREEN, k * seen(s[0], s[1], cos(sa), sin(sa), SIDE_ARC), 0.08f)
    }

    private fun lit(x: Float, y: Float, z: Float, c: FloatArray, k: Float, size: Float) {
        if (k < 0.01f) return
        light(x, y, z, c[0] * k, c[1] * k, c[2] * k, size)
    }

    fun light(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, size: Float) {
        if (n + 12 > MAX) return
        quad(x, y, z, r, g, b, size)
        // its reflection: a streak on the water below, dimmer the higher the light
        if (z > 9f) return          // up in the air (the helicopter): the mirror has it, no streak under it
        val zz = max(z, 0.2f)
        quad(x, y, 0.03f, r * 0.35f, g * 0.35f, b * 0.35f, -size * (2f + zz * 1.2f))
    }

    private fun quad(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, size: Float) {
        fun v(u: Float, w: Float) { val o = n * F; data[o] = x; data[o + 1] = y; data[o + 2] = z; data[o + 3] = u; data[o + 4] = w; data[o + 5] = r; data[o + 6] = g; data[o + 7] = b; data[o + 8] = size; n++ }
        v(-1f, -1f); v(1f, -1f); v(1f, 1f); v(-1f, -1f); v(1f, 1f); v(-1f, 1f)
    }
}
