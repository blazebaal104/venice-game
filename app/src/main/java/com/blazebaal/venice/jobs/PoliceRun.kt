// The police shift in the running game: a call comes in, the suspect boat appears 150-300 m away and runs; you chase
// it (core/Chase) with the siren light on, the suspect drawn as ordinary traffic (a real catalog boat). Routes for the
// suspect are planned on a worker thread (core/RoutePlanner), never on the render thread.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.core.*
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import java.util.concurrent.Executors
import kotlin.math.*

object PoliceRun {
    @Volatile var chase: Chase? = null; private set
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "police-route").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    @Volatile private var pending: java.util.concurrent.Future<FloatArray?>? = null
    private var planner: RoutePlanner? = null
    private var nextT = 0f; private var count = 0; private var earned = 0f
    var variant = -1
    val on get() = JobBook.active == "polizia"
    fun stats() = count to earned

    fun load(c: Context) { val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE); count = p.getInt("job_polizia_done", 0); earned = p.getFloat("job_polizia_earned", 0f) }
    private fun save(c: Context) { c.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putInt("job_polizia_done", count).putFloat("job_polizia_earned", earned).apply() }

    /** once a frame; the top speed (m/s) while on duty, NaN when not */
    fun tick(dt: Float, x: Float, y: Float, h: Float, v: Float, impact: Float, world: WorldMap, assets: android.content.res.AssetManager, ctx: Context): Float {
        val req = GameState.jobRequest
        if (req != null && (req == "polizia" || (req == "-" && on))) {
            GameState.jobRequest = null
            if (req == "-") { stop(); Events.post("TURNO FINITO", Events.GOOD, cooldownMs = 0) }
            else { if (ErrandData.defs.isEmpty()) ErrandData.parse(assets.open("jobs/errands.txt").bufferedReader().readText()); JobBook.active = "polizia"; nextT = 3f; chase = null
                Events.post("TURNO DI POLIZIA INIZIATO", Events.GOOD, "aspetta la prima chiamata", cooldownMs = 0) }
        }
        if (!on) { GameState.policePhase = -1; return Float.NaN }
        val d = JobBook.ALL.first { it.id == "polizia" }
        var c = chase
        if (c == null || c.phase == Chase.Phase.ARRESTED || c.phase == Chase.Phase.ESCAPED) {
            nextT -= dt
            if (nextT <= 0f) {
                // the call: a boat somewhere 150-300 m off, on the water
                val rnd = java.util.Random()
                for (k in 0 until 30) {
                    val a = rnd.nextFloat() * 6.283f; val r = 150f + 150f * rnd.nextFloat()
                    val sx = x + cos(a) * r; val sy = y + sin(a) * r
                    if (world.solid(sx, sy) < 0.3f && world.solid(sx + 6f, sy) < 0.3f && world.solid(sx - 6f, sy) < 0.3f && world.solid(sx, sy + 6f) < 0.3f && world.solid(sx, sy - 6f) < 0.3f) {
                        c = Chase(System.nanoTime()); c.solid = { qx, qy -> world.solid(qx, qy) }
                        c.begin(sx, sy, a, (count / 12f).coerceAtMost(1f)); chase = c
                        GameState.wpX = Float.NaN
                        Events.post("INSEGUIMENTO!", Events.WARN, "una barca non si è fermata al controllo", cooldownMs = 0)
                        break
                    }
                }
                nextT = 4f
            }
        }
        c = chase
        if (c != null) {
            c.gearLevel = JobBook.lv(d, 1); c.hullLevel = JobBook.lv(d, 2)
            pending?.let { f -> if (f.isDone) { pending = null; c.route(try { f.get() } catch (e: Exception) { null }) } }
            for (e in c.update(dt, x, y, v, impact)) when (e) {
                is Chase.Ev.NeedRoute -> if (pending == null) {
                    val pl = planner ?: RoutePlanner(world).also { planner = it }
                    pending = exec.submit<FloatArray?> { try { pl.plan(e.x, e.y, e.tx, e.ty, coarse = 1.5f) } catch (t: Throwable) { null } }
                }
                is Chase.Ev.Arrested -> {
                    count++; earned += e.eur; Jobs.credit(e.eur); save(ctx)
                    Events.post("ARRESTATO! € ${String.format("%.2f", e.eur).replace('.', ',')}", Events.GOOD, "in ${e.seconds.toInt()} s", cooldownMs = 0)
                    nextT = 8f
                }
                is Chase.Ev.Escaped -> { Events.post("È SCAPPATO", Events.WARN, e.why, cooldownMs = 0); nextT = 8f }
                is Chase.Ev.Info -> Events.post(e.text.uppercase(), if (e.good) Events.GOOD else Events.WARN, cooldownMs = 0)
            }
            if (c.phase == Chase.Phase.CHASE || c.phase == Chase.Phase.WAIT_ROUTE) { GameState.wpX = c.x; GameState.wpY = c.y; GameState.wpName = "Sospettato" }
            else if (GameState.wpName == "Sospettato") GameState.clearWaypoint()
        }
        GameState.policePhase = c?.phase?.ordinal ?: -1
        return ErrandData.lv("polizia", 0, JobBook.lv(d, 0)) / 3.6f
    }

    /** the suspect as a traffic pose (x, y, heading, variant, speed, riders) for the boat renderer; null when none */
    fun suspectPose(variants: List<BoatCatalog.Variant>?): FloatArray? {
        val c = chase ?: return null
        if (!on || c.phase == Chase.Phase.ESCAPED) return null
        if (variant < 0 && variants != null) variant = variants.firstOrNull { it.base == "barchino" && it.propulsion != "row" }?.id ?: variants.firstOrNull { it.propulsion != "row" }?.id ?: -1
        if (variant < 0) return null
        return floatArrayOf(c.x, c.y, c.h, variant.toFloat(), c.speed, 0f)
    }
    fun stop() { chase = null; pending = null; if (on) JobBook.active = null; GameState.policePhase = -1; if (GameState.wpName == "Sospettato") GameState.clearWaypoint() }
}
