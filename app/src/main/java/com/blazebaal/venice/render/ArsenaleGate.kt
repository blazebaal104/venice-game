// The Arsenale's water gate towards the Bacini: the brick wall the wooden walkway hangs on, with merlons on top and a
// wide stone-ringed arch under it that the boats go through into the military base. Built from boxes (plain colours)
// in its own frame: x along the wall, y across (+ towards the lagoon, where the walkway is), z up from the water.
package com.blazebaal.venice.render

import com.blazebaal.venice.core.Mat4
import java.util.Random
import kotlin.math.*

object ArsenaleGate {
    /** the walkway's line (bridges.txt, the hung bridge_timber): its middle and direction */
    const val X = 997.1f; const val Y = 509.0f
    val ROT = Math.toRadians(-13.85).toFloat()
    /** the wall stands on the base's side of the walkway, its middle this far from the walkway's axis */
    const val OFF = -1.9f
    const val HALF_LEN = 38f          // into the quays at both ends (land starts ~33 m out)
    const val THICK = 1.2f
    const val TOP = 6.6f
    /** the arch: half its span at the water, its crown */
    const val SPAN = 11f; const val CROWN = 4.6f
    private val R = (SPAN * SPAN + CROWN * CROWN) / (2 * CROWN)
    private val ZC = CROWN - R
    /** the underside of the arch at x (the water's level where it meets the piers) */
    fun arch(x: Float): Float = if (abs(x) >= SPAN) -1f else ZC + sqrt(R * R - x * x)

    /** the hung walkway, in this frame: its axis (the wall is OFF from it), its width, its deck at the ends */
    private const val WALK_Y = -OFF; private const val WALK_W = 2.5f
    private const val DECK = 5.4f; private const val QUAY = 1.1f
    private const val RISE = 0.18f; private const val TREAD = 0.3f
    private val STEPS = ((DECK - QUAY) / RISE).toInt()
    /** where the stairs start, along the wall: the walkway's end */
    private const val STAIR_X0 = 31.2f

    val cx get() = X + sin(ROT) * -OFF          // the wall's middle (normal = (-sin, cos))
    val cy get() = Y - cos(ROT) * -OFF

    fun model(): FloatArray = Mat4.mul(Mat4.translation(X - sin(ROT) * OFF, Y + cos(ROT) * OFF, 0f), Mat4.rotZ(ROT))

    fun mesh(): Mesh {
        val b = Boxes(); val rnd = Random(1104L)
        fun brick(): FloatArray { val k = rnd.nextFloat() * 0.12f - 0.06f; return floatArrayOf(0.60f + k, 0.29f + k * 0.6f, 0.20f + k * 0.4f) }
        val stone = floatArrayOf(0.88f, 0.86f, 0.80f)
        // the brick in courses, staggered like a real bond, cut round the arch (the ring takes 0.55 m above it)
        var z = -0.8f; var course = 0
        while (z < TOP - 0.01f) {
            val z1 = min(TOP, z + 0.6f)
            var x = -HALF_LEN - (if (course % 2 == 1) 0.6f else 0f)
            while (x < HALF_LEN) {
                val x0 = max(x, -HALF_LEN); val x1 = min(x + 1.2f, HALF_LEN); val col = brick()
                // pieces 0.4 m wide so the cut follows the curve
                var px = x0
                while (px < x1 - 0.01f) {
                    val qx = min(px + 0.4f, x1); val mx = (px + qx) / 2
                    val bot = if (abs(mx) < SPAN + 0.3f) max(z, arch(mx).coerceAtLeast(-0.8f) + 0.55f) else z
                    val inGate = abs(mx) < SPAN && arch(mx) + 0.55f > z1
                    if (!inGate && bot < z1 - 0.02f) b.box(mx, 0f, (bot + z1) / 2, qx - px, THICK, z1 - bot, col[0], col[1], col[2])
                    px = qx
                }
                x += 1.2f
            }
            z = z1; course++
        }
        // the arch's stone ring
        var ax = -SPAN
        while (ax < SPAN - 0.01f) {
            val bx = min(ax + 0.4f, SPAN); val mx = (ax + bx) / 2; val a = arch(mx).coerceAtLeast(-0.8f)
            b.box(mx, 0f, a + 0.275f, bx - ax + 0.02f, THICK + 0.12f, 0.55f, stone[0], stone[1], stone[2])
            ax = bx
        }
        // keystone, the piers' stone dressing, a stone footing at the water, the coping and the merlons
        b.box(0f, 0f, CROWN + 0.45f, 0.9f, THICK + 0.2f, 0.9f, stone[0], stone[1], stone[2])
        for (sd in arrayOf(-1f, 1f)) b.box(sd * (SPAN + 0.45f), 0f, (TOP - 0.8f) / 2, 0.9f, THICK + 0.16f, TOP + 0.8f, stone[0], stone[1], stone[2])
        for (sd in arrayOf(-1f, 1f)) { val c = (SPAN + 0.9f + HALF_LEN) / 2 * sd; b.box(c, 0f, -0.2f, HALF_LEN - SPAN - 0.9f, THICK + 0.2f, 1.0f, stone[0], stone[1], stone[2]) }
        b.box(0f, 0f, TOP + 0.12f, HALF_LEN * 2, THICK + 0.24f, 0.24f, stone[0], stone[1], stone[2])
        var mxp = -HALF_LEN + 0.6f
        while (mxp < HALF_LEN - 0.5f) { val col = brick(); b.box(mxp, 0f, TOP + 0.24f + 0.45f, 1.0f, THICK - 0.2f, 0.9f, col[0], col[1], col[2]); mxp += 2.0f }
        // the walkway's ends come down to the quays: brick stairs against the wall, Istrian stone treads
        for (sd in arrayOf(-1f, 1f)) {
            for (k in 0 until STEPS) {
                val x0 = STAIR_X0 + k * TREAD; val top = DECK - (k + 1) * RISE
                val col = brick()
                b.box(sd * (x0 + TREAD / 2), WALK_Y, (top - 0.6f) / 2, TREAD, WALK_W, top + 0.6f, col[0], col[1], col[2])
                b.box(sd * (x0 + TREAD / 2), WALK_Y, top + 0.04f, TREAD + 0.04f, WALK_W + 0.06f, 0.08f, stone[0], stone[1], stone[2])
            }
            // a landing where the walkway ends, and a stone parapet on the stairs' open side
            b.box(sd * (STAIR_X0 - 0.4f), WALK_Y, (DECK - 0.6f) / 2, 0.8f, WALK_W, DECK + 0.6f, 0.60f, 0.29f, 0.20f)
            val run = STEPS * TREAD
            b.box(sd * (STAIR_X0 + run / 2), WALK_Y + WALK_W / 2 + 0.12f, (DECK + QUAY) / 2 + 0.5f, run, 0.24f, DECK - QUAY + 1.0f, stone[0], stone[1], stone[2])
        }
        return b.mesh()
    }

    /** where boats can't go: the wall either side of the arch, and the arch's low ends (under 1.7 m) - as
     *  Obstacles.bridges boxes (x, y, rotation, half length, half width) */
    fun blocks(out: MutableList<FloatArray>) {
        var free = 0f; while (free < SPAN && arch(free) >= 1.7f) free += 0.1f
        val c = cos(ROT); val s = sin(ROT); val ox = X - s * OFF; val oy = Y + c * OFF
        for (sd in arrayOf(-1f, 1f)) {
            val mid = sd * (free + HALF_LEN) / 2
            out.add(floatArrayOf(ox + c * mid, oy + s * mid, ROT, (HALF_LEN - free) / 2, THICK / 2 + 0.4f))
            // the stairs (on the walkway's line, off the wall)
            val run = STEPS * TREAD; val sm = sd * (STAIR_X0 + run / 2)
            out.add(floatArrayOf(ox + c * sm - s * WALK_Y, oy + s * sm + c * WALK_Y, ROT, run / 2 + 0.4f, WALK_W / 2 + 0.3f))
        }
    }
}
