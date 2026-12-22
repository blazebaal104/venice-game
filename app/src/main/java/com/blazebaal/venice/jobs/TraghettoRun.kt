// The traghetto in the running game: while on shift you are a gondoliere da parada - your own boat is put away and
// you row a gondola (drawn as a catalog gondola, you standing at the stern with the oar, the passengers standing
// amidships), across the Canal Grande at the real crossings. The oar button rows (core/Traghetto); the stick steers.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.core.*
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState

object TraghettoRun {
    @Volatile var run: Traghetto? = null; private set
    private var count = 0; private var earned = 0f
    private var variant = -1
    private val rnd = java.util.Random(7)
    private var riders = ArrayList<FloatArray>()
    val on get() = run != null && JobBook.active == "traghetto"
    fun stats() = count to earned

    fun load(c: Context) { val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE); count = p.getInt("job_traghetto_done", 0); earned = p.getFloat("job_traghetto_earned", 0f) }
    private fun save(c: Context) { c.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putInt("job_traghetto_done", count).putFloat("job_traghetto_earned", earned).apply() }

    private val CROSSINGS = listOf("Ca' D'oro" to "Rialto Mercato", "San Tomà A" to "Sant'Angelo", "Santa Maria del Giglio" to "Salute", "San Samuele" to "Ca' Rezzonico", "San Marco Vallaresso B" to "Salute")

    /** once a frame; returns the speed the oar gives (m/s), NaN when not on shift */
    fun tick(dt: Float, x: Float, y: Float, h: Float, v: Float, world: WorldMap, assets: android.content.res.AssetManager, ctx: Context): Float {
        val req = GameState.jobRequest
        if (req != null && (req == "traghetto" || (req == "-" && on))) {
            GameState.jobRequest = null
            if (req == "-") { stop(); Events.post("TURNO FINITO", Events.GOOD, cooldownMs = 0) } else start(world, assets, x, y)
        }
        val r = run
        if (r == null || !on) { GameState.traghettoPhase = -1; return Float.NaN }
        val d = JobBook.ALL.first { it.id == "traghetto" }
        r.oarLevel = JobBook.lv(d, 0); r.boatLevel = JobBook.lv(d, 1); r.hullLevel = JobBook.lv(d, 2)
        val ev = ArrayList<Traghetto.Ev>()
        if (GameState.oarStroke) { GameState.oarStroke = false; r.stroke(ev) }
        if (GameState.errandMoor) { GameState.errandMoor = false; if (r.moor(x, y, h)) GameState.clearWaypoint() }
        ev.addAll(r.update(dt, x, y, h, v))
        for (e in ev) when (e) {
            is Traghetto.Ev.Info -> Events.post(e.text.uppercase(), if (e.good) Events.GOOD else Events.WARN, cooldownMs = 0)
            is Traghetto.Ev.Stroke -> com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_SPLASH, if (e.good) 0.22f else 0.12f, x, y)
            is Traghetto.Ev.Dock -> when (e.kind) { 0 -> com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_SLAP, 0.6f, x, y)
                1 -> { com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_SCRAPE, 0.5f, x, y); Events.post("APPRODO BRUSCO", Events.WARN, cooldownMs = 0) }
                else -> {} }
            is Traghetto.Ev.Paid -> { count++; earned += e.eur; Jobs.credit(e.eur); save(ctx)
                Events.post("TRAGHETTO: € ${String.format("%.2f", e.eur).replace('.', ',')}", Events.GOOD, "${e.n} passeggeri in ${e.seconds.toInt()} s", cooldownMs = 0) }
        }
        val tg = r.target
        if (tg != null && (r.phase == Traghetto.Phase.TO_A || r.phase == Traghetto.Phase.CROSS) && GameState.wpName != tg.name) { GameState.wpX = tg.cx; GameState.wpY = tg.cy; GameState.wpName = tg.name }
        GameState.traghettoPhase = r.phase.ordinal; GameState.errandCan = r.canMoor; GameState.errandHint = r.hint
        return r.rowSpeed
    }

    private fun start(world: WorldMap, assets: android.content.res.AssetManager, x: Float, y: Float) {
        val pts = CallPoint.onStops(CallPoint.parse(assets.open("taxi_points.txt").bufferedReader().readLines()), Ground.stops, world)
        val pairs = CROSSINGS.mapNotNull { (a, b) -> val pa = pts.firstOrNull { it.name == a }; val pb = pts.firstOrNull { it.name == b }; if (pa != null && pb != null) pa to pb else null }
        if (pairs.isEmpty()) { Events.post("NESSUN TRAGHETTO DISPONIBILE", Events.WARN, cooldownMs = 0); return }
        val r = Traghetto(world, pairs, System.nanoTime()); r.pick(x, y)
        run = r; JobBook.active = "traghetto"
        Events.post("SEI UN GONDOLIERE DA PARADA", Events.GOOD, "vai al traghetto ${r.a?.name}", cooldownMs = 0)
    }
    fun stop() { run?.stop(); run = null; if (JobBook.active == "traghetto") JobBook.active = null; GameState.traghettoPhase = -1; GameState.clearWaypoint() }

    /** the gondola as a traffic pose: x, y, heading, variant, speed, riders, then 9 floats a rider (the gondoliere first) */
    fun pose(x: Float, y: Float, h: Float, speed: Float, variants: List<BoatCatalog.Variant>?): FloatArray? {
        val r = run ?: return null
        if (!on) return null
        if (variant < 0 && variants != null) variant = variants.firstOrNull { it.base == "gondola" }?.id ?: -1
        if (variant < 0) return null
        val v = variants?.getOrNull(variant)
        val l2 = (v?.len ?: 10.85f) / 2
        // the people: picked once each, kept as they get on (no reshuffle while you watch)
        while (riders.size < 16) {
            val t = NpcCatalog.types[rnd.nextInt(NpcCatalog.types.size)]
            val k = riders.size - 1
            riders.add(floatArrayOf(1f, -2.6f + (k / 2) * 0.62f, if (k % 2 == 0) 0.28f else -0.28f, 0.32f, ((k * 37) % 7) * 0.4f, t.shirt.toFloat(), t.trousers.toFloat(), t.skin.toFloat(), t.hair.toFloat()))
        }
        val n = 1 + r.aboard
        val o = FloatArray(6 + n * 9)
        o[0] = x; o[1] = y; o[2] = h; o[3] = variant.toFloat(); o[4] = speed; o[5] = n.toFloat()
        // the gondoliere at the stern, standing (the rider pose of the NPC gondolas)
        val g = riders[0]; o[6] = 1f; o[7] = -l2 * 0.8f; o[8] = -0.2f; o[9] = 0.42f; o[10] = 0f; o[11] = g[5]; o[12] = g[6]; o[13] = g[7]; o[14] = g[8]
        for (k in 1 until n) System.arraycopy(riders[k], 0, o, 6 + k * 9, 9)
        return o
    }
}
