// What each job's card says about you: shifts, tasks, average stars, everything ever earned; saved. The taxi keeps its own
// rides and stars (jobs/Jobs), its lifetime earnings are counted here too, from now on.
package com.blazebaal.venice.jobs

import android.content.Context
import kotlin.math.roundToInt

object JobStats {
    class S { var shifts = 0; var tasks = 0; var rated = 0; var stars = 0f; var earned = 0f; val average get() = if (rated == 0) 0f else stars / rated }
    private val all = HashMap<String, S>()
    private var ctx: Context? = null
    /** the shift you are on: money so far */
    @Volatile var shiftEarned = 0f; private set
    fun euro(v: Float): String = String.format(java.util.Locale.ITALY, "%,d", v.roundToInt())
    fun of(id: String) = all.getOrPut(id) { S() }
    fun load(c: Context) {
        ctx = c.applicationContext
        val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE)
        for (id in listOf("taxi", "pesca", "merci", "ambulanza", "polizia", "traghetto")) of(id).apply {
            shifts = p.getInt("js_${id}_shifts", 0); tasks = p.getInt("js_${id}_tasks", p.getInt("job_${id}_done", 0))
            rated = p.getInt("js_${id}_rated", 0); stars = p.getFloat("js_${id}_stars", 0f); earned = p.getFloat("js_${id}_earned", p.getFloat("job_${id}_earned", 0f))
        }
    }
    fun shift(id: String) { shiftEarned = 0f; of(id).shifts++; save(id) }
    /** a task done and paid; [stars] 0 = this job isn't rated */
    fun task(id: String, eur: Float, stars: Float = 0f) { shiftEarned += eur; of(id).apply { tasks++; earned += eur; if (stars > 0f) { rated++; this.stars += stars } }; save(id) }
    private fun save(id: String) {
        val s = of(id); val e = ctx?.getSharedPreferences("venice", Context.MODE_PRIVATE)?.edit() ?: return
        e.putInt("js_${id}_shifts", s.shifts).putInt("js_${id}_tasks", s.tasks).putInt("js_${id}_rated", s.rated).putFloat("js_${id}_stars", s.stars).putFloat("js_${id}_earned", s.earned).apply()
    }
    fun line(id: String): String {
        val s = of(id)
        val n = if (id == "taxi") Jobs.rides else if (id == "pesca") JobBook.fishing.landed else s.tasks
        val avg = if (id == "taxi") Jobs.averageStars() else s.average
        val bonus = 3 * (if (id == "taxi") Jobs.totalLevels() else JobBook.ALL.first { it.id == id }.let { JobBook.total(it) })
        val parts = ArrayList<String>()
        if (s.shifts > 0) parts.add(com.blazebaal.venice.core.Italian.count(s.shifts, "turno", "turni"))
        if (n > 0) parts.add(when (id) {
            "taxi" -> com.blazebaal.venice.core.Italian.count(n, "corsa", "corse"); "pesca" -> com.blazebaal.venice.core.Italian.count(n, "pesce", "pesci")
            "polizia" -> com.blazebaal.venice.core.Italian.count(n, "arresto", "arresti"); "traghetto" -> com.blazebaal.venice.core.Italian.count(n, "traversata", "traversate")
            "ambulanza" -> com.blazebaal.venice.core.Italian.count(n, "paziente", "pazienti"); else -> com.blazebaal.venice.core.Italian.count(n, "consegna", "consegne") })
        if (avg > 0f) parts.add("voto ${String.format(java.util.Locale.ITALY, "%.1f", avg)} ★")
        if (bonus > 0) parts.add("paga +$bonus%")
        val eur = if (id == "pesca") JobBook.fishing.earned else s.earned
        if (eur >= 1f) parts.add("€ ${euro(eur)} guadagnati")
        return parts.joinToString(" · ")
    }
}
