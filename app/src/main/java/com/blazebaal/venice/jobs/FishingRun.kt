// The fisherman's shift in the running game: starts and ends it, feeds core/Fishing the boat and the real clock,
// turns its events into the HUD's banners, sounds and money, and tells the HUD what to show. The renderer only calls
// tick() and drawLine() (render/FishingLine); everything else is here.
package com.blazebaal.venice.jobs

import android.content.res.AssetManager
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.FishData
import com.blazebaal.venice.core.Fishing
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import java.util.Calendar

object FishingRun {
    val on get() = JobBook.active == JobBook.FISHER.id
    private val f get() = JobBook.fishing
    private var saveT = 0f
    private var reelT = 0f
    /** the catch card: what was just landed and whether it is a record (the HUD shows it while the phase is CATCH) */
    @Volatile var card: Fishing.Catch? = null; @Volatile var cardRecord = false; @Volatile var cardAt = 0L

    /** once a frame on the GL thread; returns the top speed (m/s) while fishing, NaN when not */
    fun tick(dt: Float, x: Float, y: Float, h: Float, v: Float, assets: AssetManager, lat0: Double, lon0: Double, taxiOn: Boolean, ctx: android.content.Context): Float {
        val req = GameState.jobRequest
        if (req != null) {
            GameState.jobRequest = null
            if (req == "-") stop(ctx)
            else if (req == JobBook.FISHER.id && !taxiOn) start(assets, lat0, lon0, x, y, ctx)
        }
        if (!on) { GameState.fishPhase = -1; return Float.NaN }
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY); val month = cal.get(Calendar.MONTH) + 1
        val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1          // 1 Monday .. 7 Sunday
        f.reeling = GameState.fishReel
        val ev = ArrayList<Fishing.Ev>()
        ev.addAll(f.update(dt, x, y, h, v, hour, month))
        if (GameState.fishPress) { GameState.fishPress = false; f.press(ev) }
        when (GameState.fishKeep) { 1 -> { GameState.fishKeep = 0; if (f.keep(ev)) Events.post("NELLA STIVA", Events.GOOD, "${String.format("%.1f", f.holdKg)} / ${f.holdCap.toInt()} kg", cooldownMs = 0) }
            2 -> { GameState.fishKeep = 0; f.release(); Events.post("LIBERATO", Events.GOOD, "torna in laguna", cooldownMs = 0) } }
        val m = FishData.marketAt(x, y)
        GameState.fishMarket = m?.name ?: ""; GameState.fishMarketOpen = m?.isOpen(dow, hour) == true
        if (GameState.fishSell) {
            GameState.fishSell = false
            if (m != null) {
                if (kotlin.math.abs(v) > 1.2f) Events.post("FERMA LA BARCA AL MOLO PER VENDERE", Events.WARN, cooldownMs = 0)
                else { val eur = f.sell(m, dow, hour, System.currentTimeMillis(), ev); if (eur > 0f) Jobs.credit(eur) }
            }
        }
        // the reel's ratchet while winding in
        if (f.phase == Fishing.Phase.REEL && f.reeling) { reelT -= dt; if (reelT <= 0f) { reelT = 0.11f; Audio.event(Audio.EV_REEL, 0.6f + 0.4f * (f.tension / f.lineMax).coerceIn(0f, 1f), x, y) } }
        GameState.fishPhase = f.phase.ordinal
        GameState.fishZone = f.zone?.name ?: ""
        for (e in ev) when (e) {
            is Fishing.Ev.Info -> Events.post(e.text.uppercase(), if (e.good) Events.GOOD else Events.WARN, cooldownMs = 0)
            is Fishing.Ev.Lost -> Events.post("PERSO!", Events.WARN, e.why, cooldownMs = 0)
            is Fishing.Ev.Landed -> { card = e.c; cardRecord = e.record; cardAt = System.currentTimeMillis() }
            is Fishing.Ev.Sold -> { Events.post("VENDUTO: € ${String.format("%.2f", e.eur).replace('.', ',')}", Events.GOOD, "${e.n} pesci a ${e.market}", cooldownMs = 0); save(ctx) }
            is Fishing.Ev.Cue -> when (e.kind) {
                0 -> Audio.ui()
                1 -> Audio.event(Audio.EV_SPLASH, 0.25f, f.floatX, f.floatY)
                2 -> Audio.event(Audio.EV_SLAP, 0.6f, f.floatX, f.floatY)
                3 -> Audio.ui()
                5 -> Audio.event(Audio.EV_SCRAPE, 0.8f, x, y)
                6 -> Audio.event(Audio.EV_SPLASH, 0.6f, x, y)
            }
        }
        saveT -= dt; if (saveT <= 0f) { saveT = 20f; save(ctx) }
        return f.topSpeedKmh / 3.6f
    }

    private fun start(assets: AssetManager, lat0: Double, lon0: Double, x: Float, y: Float, ctx: android.content.Context) {
        if (!FishData.loaded) {
            FishData.parse(assets.open("jobs/fishing.txt").bufferedReader().readText(), lat0, lon0)
            JobBook.loadFishing(ctx)
        }
        JobBook.active = JobBook.FISHER.id
        val z = FishData.nearestZone(x, y)
        if (z != null) { GameState.wpX = z.x; GameState.wpY = z.y; GameState.wpName = z.name }
        Events.post("TURNO DI PESCA INIZIATO", Events.GOOD, if (z != null) "zona più vicina: ${z.name}" else "", cooldownMs = 0)
    }
    fun stop(ctx: android.content.Context) {
        if (!on) return
        JobBook.active = null; GameState.fishPhase = -1; card = null
        save(ctx); GameState.clearWaypoint()
        Events.post("TURNO DI PESCA FINITO", Events.GOOD, "il pescato resta in stiva", cooldownMs = 0)
    }
    private fun save(ctx: android.content.Context) { JobBook.save() }
}
