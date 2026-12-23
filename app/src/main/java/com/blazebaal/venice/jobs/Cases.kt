// The case book on the phone (core/CaseBook), and the kit you took from your locker. PoliceRun and StationRun only tell it what happened.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.core.CaseBook
import com.blazebaal.venice.core.Honours
import com.blazebaal.venice.core.Station

object Cases {
    val book = CaseBook(); private var prefs: android.content.SharedPreferences? = null
    fun load(c: Context) { if (prefs != null) return; val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE); prefs = p; book.load(p.getString("police_cases", "") ?: ""); kit.clear(); kit.addAll((p.getString("police_kit", "") ?: "").split(' ').filter { it in KIT }) }
    fun save() { prefs?.edit()?.putString("police_cases", book.save())?.putString("police_kit", kit.joinToString(" "))?.apply() }
    // ---- what they were stopped for is known when they are taken aboard, the rest when they are handed over
    private var kind = ""; private var title = ""; private var woman = false
    fun taken(kind: String, title: String, woman: Boolean) { this.kind = kind; this.title = title; this.woman = woman }
    fun handed(name: String, cuffed: Boolean, c: Context) { load(c); val s = StationRun.site ?: return; book.add(System.currentTimeMillis(), name, kind, title.ifBlank { "Fermo" }, cuffed, woman, Station.sites.indexOf(s), StationRun.hisLook); kind = ""; title = ""; save() }

    // ---- the locker: what you have on you until the end of the shift
    val KIT = listOf("divisa", "radio", "torcia", "manette", "batteria"); val kit: MutableSet<String> = java.util.concurrent.CopyOnWriteArraySet()
    val fullKit get() = kit.size == KIT.size
    /** the charged battery: the scanner is quicker to make up its mind */ val scan get() = if ("batteria" in kit) 1.25f else 1f
    private var on = false
    /** once a frame on the water: a shift done with everything on you is worth a twentieth more; then it all goes back into the locker */
    private var armed = false
    fun watch(duty: Boolean, c: Context) {
        // an armed crew that gave up goes with the other patrols: their gun ends up on the shelf all the same
        val over = duty && ArmedRun.a?.step == com.blazebaal.venice.core.Armed.Step.OVER; if (over && !armed) { load(c); val z = PoliceRun.run?.call?.citizen ?: PoliceRun.gone?.call?.citizen; book.add(System.currentTimeMillis(), z?.fullName ?: "Equipaggio armato", "ARMED", "Resistenza armata", true, z?.woman == true, Station.sites.indexOf(StationRun.site ?: Station.HQ), ""); save() }; armed = over
        if (duty == on) return; on = duty; load(c); if (duty || kit.isEmpty()) return
        if (fullKit && JobStats.shiftEarned > 0f) { val e = JobStats.shiftEarned * 0.05f; Jobs.credit(e); com.blazebaal.venice.ui.Events.post("DOTAZIONE COMPLETA  € ${JobStats.euro(e)}", com.blazebaal.venice.ui.Events.GOOD, "un ventesimo in più sul turno", cooldownMs = 0) }; kit.clear(); save()
    }
    fun record(): Honours.Rec { val s = JobStats.of("polizia"); return Honours.Rec(s.shifts, s.tasks, s.earned, PoliceRun.standing, book.cases.size, book.cases.count { it.told == 2 }) }
}
