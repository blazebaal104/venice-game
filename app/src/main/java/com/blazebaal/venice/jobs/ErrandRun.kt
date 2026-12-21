// The errand jobs in the running game (cargo, water ambulance): starts and ends the shift, feeds core/Errand the boat,
// turns its events into banners, sounds and money, holds the boat while it is moored, tells the HUD what to show.
// One job at a time across all jobs (JobBook.active); the taxi has its own shift and excludes these.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState

object ErrandRun {
    @Volatile var run: Errand? = null; private set
    private var points: List<CallPoint>? = null
    private val counts = HashMap<String, Pair<Int, Float>>()
    @Volatile var lastPaid = ""; @Volatile var lastPaidAt = 0L

    val on get() = run != null && JobBook.active == run?.def?.id
    fun stats(id: String): Pair<Int, Float>? = counts[id]

    fun load(c: Context) {
        val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE)
        for (id in listOf("merci", "ambulanza")) counts[id] = p.getInt("job_${id}_done", 0) to p.getFloat("job_${id}_earned", 0f)
    }
    private fun save(c: Context, id: String) {
        val (n, e) = counts[id] ?: return
        c.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putInt("job_${id}_done", n).putFloat("job_${id}_earned", e).apply()
    }

    /** once a frame; returns the top speed (m/s) or NaN when no errand runs. [onRequest] is true when this tick took the
     *  job request (so the fisherman doesn't) */
    fun tick(dt: Float, x: Float, y: Float, h: Float, v: Float, impact: Float, world: WorldMap, assets: android.content.res.AssetManager, ctx: Context): Float {
        val req = GameState.jobRequest
        if (req != null && (req == "merci" || req == "ambulanza" || (req == "-" && on))) {
            GameState.jobRequest = null
            if (req == "-") stop(ctx) else start(req, world, assets, x, y)
        }
        val r = run
        if (r == null || !on) { GameState.errandPhase = -1; return Float.NaN }
        val d = JobBook.ALL.first { it.id == r.def.id }
        r.careLevel = JobBook.lv(d, 1); r.hullLevel = JobBook.lv(d, 2)
        if (GameState.errandMoor) { GameState.errandMoor = false; if (r.moor(x, y, h)) GameState.clearWaypoint() }
        for (e in r.update(dt, x, y, h, v, impact)) when (e) {
            is Errand.Ev.Info -> Events.post(e.text.uppercase(), if (e.good) Events.GOOD else Events.WARN, cooldownMs = 0)
            is Errand.Ev.Failed -> Events.post("MISSIONE FALLITA", Events.WARN, e.why, cooldownMs = 0)
            is Errand.Ev.Dock -> when (e.kind) {
                0 -> Audio.event(Audio.EV_DOCK, 1f, x, y)
                1 -> { Audio.event(Audio.EV_DOCK, 1f, x, y); Audio.event(Audio.EV_SCRAPE, 0.7f, x, y); Events.post("ORMEGGIO BRUSCO", Events.WARN, if (r.def.health) "il paziente ne risente" else "la merce ne risente", cooldownMs = 0) }
                else -> Audio.event(Audio.EV_DEPART, 1f, x, y)
            }
            is Errand.Ev.Paid -> {
                Jobs.credit(e.eur)
                val (n, earned) = counts[r.def.id] ?: (0 to 0f); counts[r.def.id] = (n + 1) to (earned + e.eur); save(ctx, r.def.id)
                lastPaid = "${String.format("%.2f", e.eur)}|${e.stars}|${e.line}"; lastPaidAt = System.currentTimeMillis()
                Events.post("PAGATO € ${String.format("%.2f", e.eur).replace('.', ',')}", Events.GOOD, e.line, cooldownMs = 0)
            }
        }
        // the beacon: the waypoint to where the job is now
        val tg = r.target
        if (tg != null && (r.phase == Errand.Phase.TO_A || r.phase == Errand.Phase.TO_B) && (GameState.wpName != tg.name)) { GameState.wpX = tg.cx; GameState.wpY = tg.cy; GameState.wpName = tg.name }
        GameState.errandPhase = r.phase.ordinal; GameState.errandCan = r.canMoor; GameState.errandHint = r.hint
        // the load slows the boat (cargo); the engine ladder sets the top speed
        var cap = ErrandData.lv(r.def.id, 0, JobBook.lv(d, 0)) / 3.6f
        if (r.def.kgMax > 0f && r.phase.ordinal >= Errand.Phase.TO_B.ordinal && r.phase != Errand.Phase.RESULT) cap *= 1f - 0.25f * r.kg / r.def.kgMax
        return cap
    }

    private fun start(id: String, world: WorldMap, assets: android.content.res.AssetManager, x: Float, y: Float) {
        if (ErrandData.defs.isEmpty()) ErrandData.parse(assets.open("jobs/errands.txt").bufferedReader().readText())
        val pts = points ?: CallPoint.onStops(CallPoint.parse(assets.open("taxi_points.txt").bufferedReader().readLines()), Ground.stops, world)
            .filter { CallPoint.usable(it, world) }.also { points = it }
        if (pts.isEmpty()) { Events.post("NESSUN PUNTO DISPONIBILE", Events.WARN, cooldownMs = 0); return }
        val r = Errand(world, ErrandData.def(id), pts, System.nanoTime())
        r.next(x, y)
        run = r; JobBook.active = id
        Events.post("TURNO INIZIATO: ${r.def.title.uppercase()}", Events.GOOD, "vai a ${r.a?.name}", cooldownMs = 0)
    }
    fun stop(ctx: Context) {
        run?.stop(); run = null
        if (JobBook.active == "merci" || JobBook.active == "ambulanza") JobBook.active = null
        GameState.errandPhase = -1; GameState.clearWaypoint()
        Events.post("TURNO FINITO", Events.GOOD, cooldownMs = 0)
    }
}
