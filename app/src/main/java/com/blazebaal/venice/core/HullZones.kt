// Where the boat is hurt: four zones - the bow, the port and starboard sides, the stern with the engine - each with
// its own health. Every knock and crash lands on the zone it struck (from where the hull was hit, boat frame), and
// each zone hurts the boat in its own way, like a real one:
//   bow        a stove-in bow drags: less top speed (up to -25 %)
//   port/stbd  a holed or bent side pulls the boat towards it (a yaw bias that grows with speed)
//   stern      the engine and the drive: less power (up to -35 %), and it smokes
// Repaired at the workshop (with the hull) or after a wreck; insurance pays for the salvage and the tow
// (core/Insurance). Pure logic.
package com.blazebaal.venice.core

import kotlin.math.*

class HullZones {
    companion object { const val BOW = 0; const val PORT = 1; const val STBD = 2; const val STERN = 3
        val NAMES = arrayOf("Prua", "Fiancata sinistra", "Fiancata destra", "Poppa e motore") }
    /** 100 sound .. 0 wrecked, per zone */
    val health = floatArrayOf(100f, 100f, 100f, 100f)
    var version = 0; private set

    fun reset() { health.fill(100f); version++ }

    /** which zone a blow at (lx forward, ly to port) on a hull [halfLen] long and [halfBeam] wide lands on */
    fun zoneOf(lx: Float, ly: Float, halfLen: Float, halfBeam: Float): Int {
        val u = lx / max(0.5f, halfLen); val v = ly / max(0.3f, halfBeam)
        return when { u > 0.55f -> BOW; u < -0.6f -> STERN; v >= 0f -> PORT; else -> STBD }
    }
    /** a blow of [severity] (Damage.severity: ~2.5 a knock, 6.5 a crash) at (lx, ly); returns the zone */
    fun hit(lx: Float, ly: Float, halfLen: Float, halfBeam: Float, severity: Float): Int {
        val z = zoneOf(lx, ly, halfLen, halfBeam)
        val loss = if (severity < 2.5f) 0f else (severity - 2f) * 4.2f
        health[z] = (health[z] - loss).coerceAtLeast(0f)
        // a big blow shakes the neighbours a little too
        if (severity > 6.5f) for (k in 0 until 4) if (k != z) health[k] = (health[k] - loss * 0.12f).coerceAtLeast(0f)
        version++
        return z
    }
    /** top speed factor from the bow */
    val speedFactor get() = 1f - 0.25f * (1f - health[BOW] / 100f)
    /** engine power factor from the stern */
    val powerFactor get() = 1f - 0.35f * (1f - health[STERN] / 100f)
    /** yaw pull (rad/s per m/s of speed): positive turns to port */
    val pull get() = 0.004f * ((100f - health[PORT]) - (100f - health[STBD])) / 100f
    /** the worst zone's health */
    val worst get() = health.minOrNull() ?: 100f
    /** 0 sound .. 1 wrecked, the mean of the zones (for the repair price) */
    val wear get() = 1f - health.average().toFloat() / 100f

    fun save(): String = health.joinToString(",")
    fun load(s: String?) { val p = s?.split(",") ?: return; if (p.size == 4) for (i in 0 until 4) health[i] = p[i].toFloatOrNull()?.coerceIn(0f, 100f) ?: 100f; version++ }
}

/** The boat's insurance: none, third-party-and-salvage, or fully comprehensive (kasko). It pays the salvage after a
 *  wreck (the boat brought back and rebuilt) and the tow to a workshop when the boat can't go on. Prices are game
 *  balance, in euro, from the one wallet. */
object Insurance {
    class Plan(val id: Int, val name: String, val price: Int, val salvageCover: Float, val towFree: Boolean, val deductible: Int, val blurb: String)
    val PLANS = listOf(
        Plan(0, "Nessuna", 0, 0f, false, 0, "Paghi tu il recupero dopo un naufragio e il rimorchio."),
        Plan(1, "Responsabilità e recupero", 2500, 0.6f, true, 250, "Copre il 60% del recupero e il rimorchio in officina."),
        Plan(2, "Kasko", 9000, 1f, true, 150, "Copre tutto il recupero e il rimorchio: paghi solo la franchigia."))
    @Volatile var level = 0
    /** what a wreck costs: the salvage and the rebuild, from the boat's price */
    fun salvage(boatPrice: Int) = 300 + (boatPrice * 0.12f).roundToInt()
    /** what you pay for a wreck with your plan */
    fun youPay(boatPrice: Int, plan: Int = level): Int {
        val p = PLANS[plan.coerceIn(0, 2)]
        val s = salvage(boatPrice)
        return if (p.salvageCover <= 0f) s else max(p.deductible, (s * (1f - p.salvageCover)).roundToInt() + p.deductible)
    }
    /** the tow to a workshop [metres] away */
    fun tow(metres: Float, plan: Int = level) = if (PLANS[plan.coerceIn(0, 2)].towFree) 0 else (80 + metres / 100f * 2f).roundToInt()
}
