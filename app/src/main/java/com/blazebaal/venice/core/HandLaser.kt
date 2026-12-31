// The speed gun in the hand of whoever rides: he raises it, holds a boat in its ring, and after a moment has its speed; the driver has it with him
// (jobs/CrewRun, jobs/CrewLink). The one over the wheel (core/Telelaser, core/Scope) stays the driver's own. Pure.
package com.blazebaal.venice.core

import kotlin.math.*

object HandLaser {
    /** a boat it can be pointed at: [id] ([CALL]: the one of the call), how far off the middle of the ring (rad), metres, how fast, whether it is in sight */
    class Seen(val id: Int, val off: Float, val dist: Float, val kmh: Float, val seen: Boolean)
    const val CALL = -7; const val HOLD_S = 1.35f; const val REACH = 230f
    @Volatile var open = false; private set
    /** 0 down .. 1 at the eye */ @Volatile var up = 0f; private set
    /** the boat in the ring, -1 none; how nearly it has it; its reading, 0 none yet */ @Volatile var id = -1; private set; @Volatile var hold = 0f; private set; @Volatile var kmh = 0f; private set; @Volatile var dist = 0f; private set
    private var lost = 0f; private var beep = 0f; private var clock = 0f
    /** 1 a beep while it settles, 2 it has it: for the ear, once */ var sound = 0
    fun toggle() { open = !open; if (!open) drop() }
    fun close() { open = false; drop() }
    fun reset() { close(); up = 0f }
    private fun drop() { id = -1; hold = 0f; kmh = 0f; lost = 0f }
    /** how wide the ring is at that distance (rad) */ fun cone(d: Float) = 0.035f + 1.9f / max(10f, d)
    /** one frame: true once when a boat has been measured ([id], [kmh]) */
    fun update(dt: Float, l: List<Seen>): Boolean {
        if (dt <= 0f) return false; clock += dt; up = (up + (if (open) dt else -dt) / 0.45f).coerceIn(0f, 1f); if (!open || up < 0.85f) return false
        val was = l.firstOrNull { it.id == id }?.takeIf { it.seen && it.dist < REACH && it.off < cone(it.dist) * 1.5f }; val q = was ?: l.filter { it.seen && it.dist < REACH && it.off < cone(it.dist) }.minByOrNull { it.off }
        if (q == null) { lost += dt; if (lost > 0.5f) { if (kmh <= 0f || lost > 4f) drop() else hold = 0f }; return false }
        if (q.id != id) { drop(); id = q.id }; lost = 0f; dist = q.dist; if (kmh > 0f) { return false }
        hold = min(1f, hold + dt / HOLD_S); beep -= dt; if (beep <= 0f) { beep = 0.30f - 0.20f * hold; sound = 1 }
        if (hold < 1f) return false; kmh = max(0.5f, q.kmh); sound = 2; return true
    }
    /** what the little window shows while it settles */ val reading: Float get() = if (kmh > 0f) kmh else 0f
}
