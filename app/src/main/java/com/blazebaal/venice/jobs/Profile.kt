// The player's profile: the numbers of every job in one place, the records, the achievements (core/Achievements),
// checked a couple of times a second and announced when one unlocks.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.core.Achievements
import com.blazebaal.venice.core.BoatGarage
import com.blazebaal.venice.core.FishData
import com.blazebaal.venice.core.Insurance
import com.blazebaal.venice.ui.Events

object Profile {
    private var loaded = false
    private var t = 0L

    fun snapshot(): Achievements.Snapshot {
        val s = Achievements.Snapshot()
        s.taxiRides = Jobs.rides; s.taxiStars = Jobs.averageStars()
        val f = JobBook.fishing
        s.fish = f.landed; s.species = f.count.size; s.speciesTotal = if (FishData.species.isNotEmpty()) FishData.species.size else 13
        s.bigBranzino = f.best["branzin"] ?: 0f
        s.cargo = ErrandRun.stats("merci")?.first ?: 0; s.ambulance = ErrandRun.stats("ambulanza")?.first ?: 0
        s.arrests = PoliceRun.stats().first; s.crossings = TraghettoRun.stats().first
        s.euros = Jobs.cents / 100; s.boats = BoatGarage.ownedIds().size; s.insured = Insurance.level > 0
        s.jobsTried = listOf(s.taxiRides, s.fish, s.cargo, s.ambulance, s.arrests, s.crossings).count { it > 0 }
        return s
    }
    /** the money each job has brought in, as far as it is known (the taxi's from its rides is not stored apart) */
    fun earnings(): List<Pair<String, Float>> = listOf(
        "Pesca" to JobBook.fishing.earned, "Merci" to (ErrandRun.stats("merci")?.second ?: 0f), "Idroambulanza" to (ErrandRun.stats("ambulanza")?.second ?: 0f),
        "Polizia" to PoliceRun.stats().second, "Traghetto" to TraghettoRun.stats().second)

    /** from the HUD, every frame: twice a second the goals are checked */
    fun tick(c: Context) {
        val now = System.currentTimeMillis()
        if (!loaded) { loaded = true; Achievements.load(c.getSharedPreferences("venice", Context.MODE_PRIVATE).getString("achievements", null)) }
        if (now - t < 500L) return
        t = now
        val got = Achievements.check(snapshot())
        if (got.isNotEmpty()) {
            c.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putString("achievements", Achievements.save()).apply()
            for (g in got) Events.post("TRAGUARDO: ${g.title.uppercase()}", Events.GOOD, g.text, cooldownMs = 0)
        }
    }
}
