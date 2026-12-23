// What shows a shoal from the wheel: the marker float with its light, the rings the fish make at the surface, now and then
// one that jumps clean out of the water. Pure logic without garbage; render/ShoalArt draws it, the gulls circle over it.
package com.blazebaal.venice.core

import kotlin.math.*

class ShoalLife(seed: Long = 5L) {
    private val rnd = java.util.Random(seed)
    /** rings: x, y, age (s), size; a fish in the air: from where, which way, its speeds, its age, its length, which of the shoal's species */
    val ringX = FloatArray(RINGS); val ringY = FloatArray(RINGS); val ringT = FloatArray(RINGS) { 99f }; val ringK = FloatArray(RINGS); private var ringN = 0
    class Jump { var on = false; var x = 0f; var y = 0f; var h = 0f; var v = 0f; var up = 0f; var t = 0f; var len = 0.3f; var sp: FishData.Species? = null
        val time get() = 2f * up / G
        val px get() = x + cos(h) * v * t; val py get() = y + sin(h) * v * t; val z get() = up * t - G * t * t / 2f
        /** the way it points: up as it leaves, down as it comes back */
        val pitch get() = atan2(up - G * t, v) }
    val jumps = Array(JUMPS) { Jump() }
    private var ringLeft = 0f; private var jumpLeft = 2f
    /** a splash this frame: x, y, strength (0: none) */
    val splash = FloatArray(3)
    /** the shoal shown near by: the others are drawn only as a light */
    var near: FishZones.Shoal? = null; private set

    fun ring(x: Float, y: Float, k: Float) { ringX[ringN] = x; ringY[ringN] = y; ringT[ringN] = 0f; ringK[ringN] = k; ringN = (ringN + 1) % RINGS }
    /** ([x], [y]) the camera; [few]: the simple picture. [quiet]: somebody is fishing there, nothing jumps on the line */
    fun update(dt: Float, list: List<FishZones.Shoal>, x: Float, y: Float, few: Boolean, quiet: Boolean) {
        splash[2] = 0f
        for (i in 0 until RINGS) ringT[i] += dt
        for (j in jumps) if (j.on) { j.t += dt; if (j.t >= j.time) { j.on = false; ring(j.px, j.py, 1.5f); splash[0] = j.px; splash[1] = j.py; splash[2] = 0.5f + j.len } }
        var best: FishZones.Shoal? = null; var bd = REACH
        for (i in list.indices) { val s = list[i]; val d = sqrt((s.x - x) * (s.x - x) + (s.y - y) * (s.y - y)) - s.r; if (d < bd && s.show > 0.2f) { bd = d; best = s } }
        near = best; val s = best ?: return
        ringLeft -= dt; jumpLeft -= dt
        if (ringLeft <= 0f) { ringLeft = (if (few) 0.55f else 0.26f) * (0.6f + 0.8f * rnd.nextFloat()) / s.show; if (spot(s, x, y, 75f)) ring(at[0], at[1], 0.35f + 0.6f * rnd.nextFloat()) }
        if (jumpLeft <= 0f && !s.leaving) {
            jumpLeft = (if (quiet) 9f else 3.2f) * (0.5f + rnd.nextFloat())
            var j: Jump? = null; for (q in jumps) if (!q.on) { j = q; break }
            // not under your nose: between twelve metres and as far as it can be seen
            if (j != null && spot(s, x, y, 60f) && sqrt((at[0] - x) * (at[0] - x) + (at[1] - y) * (at[1] - y)) > 12f) {
                val sp = leaper(s); val k = 0.35f + 0.5f * rnd.nextFloat(); j.sp = sp; j.len = (sp.minCm + (sp.maxCm - sp.minCm) * k) / 100f; j.x = at[0]; j.y = at[1]; j.h = rnd.nextFloat() * 6.2832f
                j.up = 2.5f + 1.6f * rnd.nextFloat(); j.v = 1.0f + 1.6f * rnd.nextFloat(); j.t = 0f; j.on = true; ring(j.x, j.y, 1.0f); splash[0] = j.x; splash[1] = j.y; splash[2] = 0.25f + 0.5f * j.len
            }
        }
    }
    private val at = FloatArray(2)
    /** somewhere in the shoal within [reach] m of the camera */
    private fun spot(s: FishZones.Shoal, x: Float, y: Float, reach: Float): Boolean {
        for (k in 0..7) { val a = rnd.nextFloat() * 6.2832f; val r = s.r * sqrt(rnd.nextFloat()); at[0] = s.x + cos(a) * r; at[1] = s.y + sin(a) * r; if ((at[0] - x) * (at[0] - x) + (at[1] - y) * (at[1] - y) < reach * reach) return true }
        return false
    }
    companion object {
        const val RINGS = 28; const val JUMPS = 3; const val G = 9.81f; /** m from a shoal's edge: beyond it nothing of this lives */ const val REACH = 190f; const val RING_S = 2.6f
        /** the light over it: seen from here (m); its beat (s) */
        const val LIGHT = 2600f; const val BEAT = 2.4f
        /** the marker lies off the middle, where nobody stops */
        fun buoyX(s: FishZones.Shoal) = s.x + s.r * 0.62f * cos(angle(s)); fun buoyY(s: FishZones.Shoal) = s.y + s.r * 0.62f * sin(angle(s))
        private fun angle(s: FishZones.Shoal) = (s.ground.id.hashCode() and 1023) * 0.00614f
        /** the one that jumps here: the likeliest that has the shape for it (no eel, no flatfish, no crab does) */
        fun leaper(s: FishZones.Shoal): FishData.Species { val l = s.ground.likely; for (i in l.indices) if (l[i].style.jump > 0.8f && l[i].shape == "fish") return l[i]; return FishData.sp("volpina") }
        /** 0..1 at the time [t]: two short flashes, then dark */
        fun flash(s: FishZones.Shoal, t: Float): Float { val u = ((t + angle(s)) % BEAT); val a = if (u < 0.45f) u else u - 0.62f; return if (a < 0f || a > 0.45f) 0f else min(1f, a / 0.06f) * (1f - max(0f, a - 0.18f) / 0.27f).coerceAtLeast(0f) }
    }
}
