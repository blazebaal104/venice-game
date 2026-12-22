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

    /** once a frame; the next order is looked for on a worker (core/JobTrips) */
    fun tick(dt: Float, x: Float, y: Float, h: Float, v: Float, impact: Float, world: WorldMap, ctx: Context) {
        val r = run
        if (r == null || !on) { GameState.errandPhase = -1; return }
        val d = JobBook.ALL.first { it.id == r.def.id }
        if (r.phase == Errand.Phase.IDLE) order(r, world, x, y, dt)
        r.levels = JobBook.total(d); r.careLevel = JobBook.lv(d, 1); r.hullLevel = JobBook.lv(d, 2)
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
                Jobs.credit(e.eur); JobStats.task(r.def.id, e.eur, e.stars.toFloat())
                val (n, earned) = counts[r.def.id] ?: (0 to 0f); counts[r.def.id] = (n + 1) to (earned + e.eur); save(ctx, r.def.id)
                lastPaid = "${String.format("%.2f", e.eur)}|${e.stars}|${e.line}"; lastPaidAt = System.currentTimeMillis()
                Events.post("PAGATO € ${String.format("%.2f", e.eur).replace('.', ',')}", Events.GOOD, e.line, cooldownMs = 0)
            }
        }
        val tg = r.target
        if (tg != null && (r.phase == Errand.Phase.TO_A || r.phase == Errand.Phase.TO_B)) GameState.jobWaypoint(tg.cx, tg.cy, tg.name)
        GameState.errandPhase = r.phase.ordinal; GameState.errandCan = r.canMoor; GameState.errandHint = r.hint
    }
    /** how heavy the boat is with its load, 0 empty .. 1 full (the renderer makes it slower to start, stop and turn) */
    fun load(): Float { val r = run ?: return 0f; return if (on && r.def.kgMax > 0f && r.phase.ordinal in Errand.Phase.TO_B.ordinal..Errand.Phase.UNLOAD.ordinal) r.kg / r.def.kgMax else 0f }

    // ---- the next order
    private val exec = java.util.concurrent.Executors.newSingleThreadExecutor { q -> Thread(q, "job-orders").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private var pending: java.util.concurrent.Future<JobTrip?>? = null
    private var planner: RoutePlanner? = null
    private var retry = 0f
    private fun order(r: Errand, world: WorldMap, x: Float, y: Float, dt: Float) {
        val f = pending
        if (f == null) {
            retry -= dt; if (retry > 0f) return
            val pts = JobPoints.points ?: return
            val pl = planner ?: RoutePlanner(world).also { planner = it }
            pending = exec.submit<JobTrip?> { try { JobTrips.pick(r.def.id, pts, r.def.pickups, r.def.drops, x, y, pl, java.util.Random()) } catch (t: Throwable) { android.util.Log.e("Venice", "order", t); null } }
        } else if (f.isDone) {
            pending = null
            val t = try { f.get() } catch (e: Exception) { null }
            if (t != null) { r.assign(t); if (t.special) Events.post(if (r.def.health) "CHIAMATA SPECIALE" else "ORDINE SPECIALE", Events.GOOD, "più lontano, paga di più", cooldownMs = 0) }
            else { retry = 4f; Events.post("NESSUNA CHIAMATA IN ZONA", Events.INFO, "spostati verso il centro", cooldownMs = 20000) }
        }
    }

    fun start(id: String, world: WorldMap, assets: android.content.res.AssetManager) {
        if (ErrandData.defs.isEmpty()) ErrandData.parse(assets.open("jobs/errands.txt").bufferedReader().readText())
        pending?.cancel(true); pending = null; retry = 0f
        run = Errand(world, ErrandData.def(id), System.nanoTime()); JobBook.active = id
        Events.post("TURNO INIZIATO: ${run!!.def.title.uppercase()}", Events.GOOD, "aspetta la prima chiamata", cooldownMs = 0)
    }
    fun stop() {
        run?.stop(); run = null; pending?.cancel(true); pending = null
        if (JobBook.active == "merci" || JobBook.active == "ambulanza") JobBook.active = null
        GameState.errandPhase = -1; GameState.errandCan = false; GameState.errandHint = ""; GameState.errandMoor = false; GameState.clearWaypoint()
    }
}
