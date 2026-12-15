// The jobs: the player's money and what each job's boat has been upgraded to. For now one job, the water taxi
// (core/TaxiPassengers has the rides); the other jobs will be added to JOBS and use the same wallet and the same kind
// of upgrade list. Pure logic + SharedPreferences, no drawing.
//
// Taxi upgrades: three tracks of 12 levels. A level costs the track's base price x 1.25 for every level already
// bought (rounded to 5 EUR): a whole track is about 6 500 EUR for the engine, and a taxi with everything about 17 000
// EUR - some 600 good rides. A better taxi is paid better: +2 % on every fare per level bought (up to +72 %).
package com.blazebaal.venice.jobs

import android.content.Context
import kotlin.math.*

object Jobs {
    class Job(val id: String, val name: String, val blurb: String, val color: Int)
    /** the jobs on the page; the colour is the one of the vehicle (taxi yellow) */
    val JOBS = listOf(Job("taxi", "TAXI ACQUEO", "Porta i passeggeri dove devono andare. Più guidi bene, più ti pagano.", android.graphics.Color.rgb(255, 199, 44)))

    class Track(val id: String, val name: String, val unit: String, val base: Float, val perLevel: Float, val price0: Int, val blurb: String)
    const val MAX_LEVEL = 12
    const val PRICE_GROWTH = 1.25f
    /** the taxi's three tracks. Engine: +1 km/h a level from 68 to 80. Fit-out: every 3rd level adds something you can
     *  see (see LOOK). Hull: stronger against knocks and steadier in the wake of others. */
    val TAXI = listOf(
        Track("motore", "MOTORE", "km/h", 68f, 1f, 120, "Velocità massima. Ogni livello +1 km/h."),
        Track("allestimento", "ALLESTIMENTO", "", 0f, 0f, 150, "Interni e aspetto: ogni 3 livelli aggiunge qualcosa che si vede."),
        Track("scafo", "SCAFO", "%", 0f, 6f, 100, "Regge meglio gli urti: ogni livello toglie il 6 % del danno e dello spavento ai clienti."),
    )
    /** what the fit-out shows at level 3, 6, 9, 12 */
    val LOOK = listOf("Sedili in pelle", "Luci interne calde", "Vetri oscurati", "Tendina sul tetto e finiture in ottone")

    private val level = IntArray(TAXI.size)
    @Volatile var cents = 0L; private set
    var rides = 0; private set
    var starSum = 0; private set
    private var ctx: Context? = null

    fun load(c: Context) {
        ctx = c.applicationContext
        val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE)
        cents = p.getLong("jobsCents", 0L)
        for ((i, t) in TAXI.withIndex()) level[i] = p.getInt("taxi_${t.id}", 0).coerceIn(0, MAX_LEVEL)
        rides = p.getInt("taxiRides", 0); starSum = p.getInt("taxiStars", 0)
    }
    private fun save() {
        val c = ctx ?: return
        val e = c.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putLong("jobsCents", cents).putInt("taxiRides", rides).putInt("taxiStars", starSum)
        for ((i, t) in TAXI.withIndex()) e.putInt("taxi_${t.id}", level[i])
        e.apply()
    }

    fun level(track: Int) = level[track]
    fun totalLevels() = level.sum()
    fun price(track: Int): Int? {
        val l = level[track]; if (l >= MAX_LEVEL) return null
        return ((TAXI[track].price0 * PRICE_GROWTH.toDouble().pow(l)) / 5.0).roundToInt() * 5
    }
    fun canBuy(track: Int): Boolean { val p = price(track) ?: return false; return cents >= p * 100L }
    fun buy(track: Int): Boolean {
        val p = price(track) ?: return false
        if (cents < p * 100L) return false
        cents -= p * 100L; level[track]++; save(); return true
    }

    // ---- what the levels give
    fun topSpeedKmh() = TAXI[0].base + TAXI[0].perLevel * level[0]
    /** share of a knock's damage the hull takes (1 = all of it) */
    fun hullTake() = 1f - TAXI[2].perLevel * level[2] / 100f
    /** how many things the fit-out shows (0..4) */
    fun lookStage() = level[1] / 3
    /** fares are multiplied by this */
    fun payMultiplier() = 1f + 0.02f * totalLevels()
    fun averageStars() = if (rides == 0) 0f else starSum.toFloat() / rides

    // ---- money
    fun euros() = cents / 100f
    fun money(c: Long = cents): String = String.format("€ %d,%02d", c / 100, c % 100)
    fun earn(amount: Float, stars: Int) {
        cents += (amount * 100f).roundToLong(); rides++; starSum += stars; save()
    }
}
