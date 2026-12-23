// The shoals in the water as they are seen from the wheel (core/ShoalLife): the marker with its light, the rings of the
// fish at the surface, the one that jumps. Part of render/FishingScene, whose models and shaders it uses.
package com.blazebaal.venice.render

import com.blazebaal.venice.core.*
import com.blazebaal.venice.ui.Settings
import kotlin.math.*

class ShoalArt(private val s: FishingScene) {
    val life = ShoalLife()
    private var x = 0f; private var y = 0f; private var t = 0f; private var amp = 0f
    private val m = FloatArray(16); private val spot = FloatArray(3)
    private fun list() = com.blazebaal.venice.jobs.JobBook.fishing.zones.list

    fun update(dt: Float, bx: Float, by: Float, wt: Float, a: Float, away: Boolean, fx: Effects) {
        x = bx; y = by; t = wt; amp = a
        life.update(dt, list(), bx, by, Settings.simple, away)
        for (j in life.jumps) if (j.on) j.sp?.let { s.fish(it.id) }
        val k = life.splash; if (k[2] > 0f) fx.drops(k[0], k[1], Waves.height(k[0], k[1], t, amp) + 0.03f, (10 + 26 * k[2]).toInt(), 0.5f + 1.1f * k[2], 1.0f + 1.8f * k[2], 0.010f + 0.012f * k[2])
    }
    /** where the gulls circle: x, y, how wide; null: no shoal near */
    fun gulls(): FloatArray? { val n = life.near ?: return null; spot[0] = n.x; spot[1] = n.y; spot[2] = min(45f, n.r * 0.4f); return spot }

    /** the markers, riding the waves (the generic program, the gear's picture bound) */
    fun buoys(p: Program, camX: Float, camY: Float) {
        val l = list()
        for (i in l.indices) {
            val q = l[i]; if (q.show < 0.05f) continue
            val bx = ShoalLife.buoyX(q); val by = ShoalLife.buoyY(q); val d = hypot(bx - camX, by - camY); if (d > 420f) continue
            // it leans with the wave under it, and a little of its own
            val z = Waves.height(bx, by, t, amp); val ax = ((Waves.height(bx + 0.5f, by, t, amp) - z) * 1.4f + 0.05f * sin(t * 1.1f + i)).coerceIn(-0.4f, 0.4f); val ay = ((Waves.height(bx, by + 0.5f, t, amp) - z) * 1.4f + 0.05f * cos(t * 0.9f + i)).coerceIn(-0.4f, 0.4f)
            m.fill(0f); m[0] = 1f; m[2] = ax; m[5] = 1f; m[6] = ay; val u = 1f / sqrt(1f + ax * ax + ay * ay); m[8] = -ax * u; m[9] = -ay * u; m[10] = u; m[12] = bx; m[13] = by; m[14] = z - 0.9f * (1f - q.show); m[15] = 1f
            s.piece(p, m, FishingScene.BUOY, if (d < 9f) 0 else if (d < 30f) 1 else 2)
        }
    }
    /** their light: two short flashes, seen from far, by night and by day */
    fun lights(nav: NavLights, camX: Float, camY: Float, night: Float) {
        val l = list()
        for (i in l.indices) {
            val q = l[i]; val bx = ShoalLife.buoyX(q); val by = ShoalLife.buoyY(q); val d = hypot(bx - camX, by - camY); if (d > ShoalLife.LIGHT) continue
            val k = (0.10f + 0.90f * ShoalLife.flash(q, t)) * (0.55f + 0.75f * night) * q.show * (1f - 0.5f * d / ShoalLife.LIGHT)
            nav.light(bx, by, Waves.height(bx, by, t, amp) + 0.76f, 0.25f * k, 0.95f * k, 1.35f * k, 0.13f + 0.10f * ShoalLife.flash(q, t))
        }
    }
    /** the fish in the air (the fish's program in use) */
    fun jumpers(q: Program) { for (j in life.jumps) if (j.on) { val sp = j.sp ?: continue; val c = cos(j.pitch); s.fly(q, sp, j.px, j.py, Waves.height(j.px, j.py, t, amp) + j.z - 0.05f, cos(j.h) * c, sin(j.h) * c, sin(j.pitch), j.t * 5f, j.len) } }
    val jumping get() = life.jumps[0].on || life.jumps[1].on || life.jumps[2].on
}
