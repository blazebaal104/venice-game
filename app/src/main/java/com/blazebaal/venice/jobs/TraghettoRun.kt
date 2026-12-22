// The gondola ferry in the running game: the shift (core/Traghetto) on the real crossing nearest to you, fed with the
// player's finger (ui/RowingHud), the world she can touch and the water's slope, and what comes of it: sounds, splashes,
// words, money. She has no engine: GameRenderer doesn't run the motorboat's physics while a shift is on, it takes her place
// from here.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import com.blazebaal.venice.ui.Settings
import kotlin.math.*

object TraghettoRun {
    @Volatile var run: Traghetto? = null; private set
    // ---- the finger (UI thread writes)
    @Volatile var finger = false; @Volatile var drag = 0f; @Volatile var side = 0f; @Volatile var land = false
    private var count = 0; private var earned = 0f; private var best = Float.MAX_VALUE; private var taught = false
    private var world: WorldMap? = null; private var near: Traghetto.World? = null
    private val boxes = ArrayList<FloatArray>(); private val pierB = ArrayList<FloatArray>(); private val pierP = ArrayList<FloatArray>(); private var boxT = 0f; private val drip = FloatArray(3); private var dripT = 0f
    val on get() = run != null && JobBook.active == "traghetto"
    val bestCross get() = best
    fun stats() = count to earned

    fun load(c: Context) { val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE); count = p.getInt("job_traghetto_done", 0); earned = p.getFloat("job_traghetto_earned", 0f); best = p.getFloat("job_traghetto_best", Float.MAX_VALUE); taught = p.getBoolean("job_traghetto_taught", false) }
    private fun save(c: Context) { c.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putInt("job_traghetto_done", count).putFloat("job_traghetto_earned", earned).putFloat("job_traghetto_best", best).putBoolean("job_traghetto_taught", taught).apply() }

    fun start(w: WorldMap, boat: Boat) {
        val (c, s) = FerryStops.nearest(boat.x, boat.y); FerryStops.find(c.a, w); FerryStops.find(c.b, w)
        val r = Traghetto(c, s, if (Settings.simple) 14 else 22, System.nanoTime()); if (!taught) r.lesson.begin()
        world = w; near = Traghetto.World(::solid, { x, y, h -> val dx = -sin(h) * 0.9f; val dy = cos(h) * 0.9f; ((WakeWaves.sample(x + dx, y + dy) - WakeWaves.sample(x - dx, y - dy)) / 1.8f).coerceIn(-0.25f, 0.25f) }, { Obstacles.boats })
        finger = false; drag = 0f; side = 0f; land = false; boxT = 0f; boxes.clear()
        run = r; JobBook.active = "traghetto"; r.auto?.let { place(boat, it.x, it.y, it.h, 0f, 0f) }
        Events.post("SEI IL GONDOLIERE DA PARADA", Events.GOOD, "${c.a.name} – ${c.b.name}", cooldownMs = 0)
    }
    fun stop() { run?.stop(); run = null; world = null; near = null; finger = false; if (JobBook.active == "traghetto") JobBook.active = null; GameState.traghettoPhase = -1; GameState.clearWaypoint() }

    private fun place(b: Boat, x: Float, y: Float, h: Float, v: Float, yaw: Float) {
        b.x = x; b.y = y; b.heading = h; b.surge = v; b.sway = 0f; b.yawRate = yaw; b.z = 0f; b.vz = 0f; b.pitch = 0f; b.pitchRate = 0f; b.roll = 0f; b.rollRate = 0f; b.airborne = false; b.splash = 0f; b.slam = 0f; b.impact = 0f; b.wallHit = 0f; b.bump = 0f }

    /** how far (x, y) is into something solid, 0 clear; the way out in [o] */
    private fun solid(x: Float, y: Float, o: FloatArray): Float {
        val w = world ?: return 0f; var d = 0f
        if (w.solid(x, y) > 0.5f) { val g = w.toWater(x, y); val l = hypot(g.first, g.second); if (l > 1e-4f) { o[0] = g.first / l; o[1] = g.second / l; d = 0.3f } }
        for (i in boxes.indices) { val b = boxes[i]; val dx = x - b[0]; val dy = y - b[1]; if (abs(dx) > b[3] + b[4] || abs(dy) > b[3] + b[4]) continue
            val c = cos(b[2]); val s = sin(b[2]); val lx = dx * c + dy * s; val ly = -dx * s + dy * c; val px = b[3] - abs(lx); val py = b[4] - abs(ly); if (px <= 0f || py <= 0f || min(px, py) <= d) continue
            if (px < py) { val q = if (lx >= 0f) 1f else -1f; o[0] = c * q; o[1] = s * q; d = px } else { val q = if (ly >= 0f) 1f else -1f; o[0] = -s * q; o[1] = c * q; d = py } }
        return min(d, 0.6f)
    }
    private fun gather(x: Float, y: Float) {
        boxes.clear(); world?.piers(x, y, pierB, pierP)
        fun all(l: List<FloatArray>) { for (b in l) if (abs(b[0] - x) < b[3] + 9f && abs(b[1] - y) < b[3] + 9f) boxes.add(b) }
        all(Obstacles.stops); all(Obstacles.bridges); all(Obstacles.landmarkBridges); all(Obstacles.moored); all(Obstacles.npc); all(Obstacles.boats); all(pierB)
        // poles in the water
        val w = world ?: return; w.posts(x, y, 8f, pierP); for (p in pierP) boxes.add(floatArrayOf(p[0], p[1], 0f, 0.16f, 0.16f))
    }

    /** once a frame (GL thread); [tip]: the oar blade's end in the world. False when no shift is on */
    fun tick(dt: Float, b: Boat, fx: Effects, tip: FloatArray, ctx: Context): Boolean {
        val r = run
        if (r == null || !on) { GameState.traghettoPhase = -1; return false }
        if (dt <= 0f) return true
        val d = JobBook.TRAGHETTO; r.oarLevel = JobBook.lv(d, 0); r.boatLevel = JobBook.lv(d, 1); r.hullLevel = JobBook.lv(d, 2)
        if (r.phase == Traghetto.Phase.ROW) { val o = r.rowing; o.held = finger; o.drag = drag; o.lateral = side; if (land) r.land() }
        land = false
        boxT -= dt; if (boxT <= 0f) { boxT = 0.1f; gather(b.x, b.y) }
        val ev = r.update(dt, b.x, b.y, b.heading, near ?: return false)
        val a = r.auto; if (a != null) place(b, a.x, a.y, a.h, 0f, 0f) else place(b, r.outX, r.outY, r.outH, r.rowing.v, r.rowing.yaw)
        // canals are calm: the same chop the motorboat would find here
        b.waveAmp += (0.045f * b.weatherWaves.coerceAtMost(1.6f) - b.waveAmp) * min(1f, dt * 0.5f)
        for (e in ev) when (e) {
            is Traghetto.Ev.Info -> Events.post(e.text.uppercase(), if (e.good) Events.GOOD else Events.WARN, e.sub, cooldownMs = 0)
            is Traghetto.Ev.Splash -> { val c = cos(b.heading); val s = sin(b.heading)
                if (e.out) { fx.oar(tip[0], tip[1], 0.05f, 0.35f + 0.4f * e.k, -c, -s, 10); dripT = 0.7f; Audio.event(Audio.EV_SLAP, 0.16f + 0.1f * e.k, tip[0], tip[1]) }
                else { fx.oar(tip[0], tip[1], 0.05f, 0.45f + 0.75f * e.k, s, -c, (12 + 16 * e.k).toInt()); Audio.event(Audio.EV_OAR, 0.75f + 0.4f * e.k, tip[0], tip[1]) } }
            is Traghetto.Ev.Stroke -> {}
            is Traghetto.Ev.Step -> Audio.event(Audio.EV_SLAP, 0.2f, b.x, b.y)
            is Traghetto.Ev.Coin -> Audio.event(Audio.EV_UI, 1f)
            is Traghetto.Ev.Dock -> when (e.kind) { 0 -> Audio.event(Audio.EV_ROPE, 0.8f, b.x, b.y); 1 -> { Audio.event(Audio.EV_SCRAPE, 0.5f, b.x, b.y); Events.post("APPRODO BRUSCO", Events.WARN, "arriva più piano, con la prua dritta", cooldownMs = 0) }; else -> Audio.event(Audio.EV_ROPE, 0.5f, b.x, b.y) }
            is Traghetto.Ev.Knock -> { Audio.event(Audio.EV_SCRAPE, 0.3f + 0.4f * e.k, b.x, b.y); Events.post(if (e.k > 0.9f) "URTO: -1 STELLA" else "URTO LIEVE", Events.WARN, "", cooldownMs = 900) }
            is Traghetto.Ev.Say -> Events.post(e.text, android.graphics.Color.WHITE, "Passeggero", cooldownMs = 0L, life = 3600L, speech = true)
            is Traghetto.Ev.Paid -> { count++; earned += e.eur; if (r.bestCross < best) best = r.bestCross; Jobs.credit(e.eur); JobStats.task("traghetto", e.eur, e.stars); if (r.lesson.on) { r.lesson.finish(); taught = true }; save(ctx)
                Events.post("€ ${String.format(java.util.Locale.ITALY, "%.2f", e.eur)} · ${"★".repeat(e.stars.toInt())}${if (e.stars % 1f > 0.4f) "½" else ""}", Events.GOOD, Italian.count(e.n, "passeggero", "passeggeri") + " in ${e.seconds.toInt()} s" + (if (e.why.isEmpty()) "" else " · ${e.why}"), cooldownMs = 0, life = 5200L) }
        }
<<<<<<< HEAD
        // slipping foam while the blade tears loose, drops off it on the way back
        val o = r.rowing
        if (o.slip > 0.3f && o.pushing) fx.oar(tip[0], tip[1], 0.08f, 0.8f, 0f, 0f, 3)
        dripT -= dt; if (dripT > 0f && o.depth < 0.3f) { drip[0] += dt; if (drip[0] > 0.05f) { drip[0] = 0f; fx.oar(tip[0], tip[1], max(0.05f, tip[2]), 0.10f, 0f, 0f, 1) } }
        val to = r.there; if (GameState.wpName != to.name || !GameState.hasWaypoint()) GameState.jobWaypoint(to.ringX, to.ringY, to.name)
        GameState.traghettoPhase = r.phase.ordinal
        return true
=======
        val tg = r.target
        if (tg != null && (r.phase == Traghetto.Phase.TO_A || r.phase == Traghetto.Phase.CROSS) ) GameState.jobWaypoint(tg.cx, tg.cy, tg.name)
        GameState.traghettoPhase = r.phase.ordinal; GameState.errandCan = r.canMoor; GameState.errandHint = r.hint
        return r.rowSpeed
    }

    fun start(world: WorldMap, x: Float, y: Float) {
        val pts = JobPoints.points ?: return
        val pairs = CROSSINGS.mapNotNull { (a, b) -> val pa = pts.firstOrNull { it.name == a }; val pb = pts.firstOrNull { it.name == b }; if (pa != null && pb != null) pa to pb else null }
        if (pairs.isEmpty()) { Events.post("NESSUN TRAGHETTO DISPONIBILE", Events.WARN, cooldownMs = 0); return }
        val r = Traghetto(world, pairs, System.nanoTime()); r.pick(x, y)
        run = r; JobBook.active = "traghetto"
        Events.post("SEI UN GONDOLIERE DA PARADA", Events.GOOD, "vai al traghetto ${r.a?.name}", cooldownMs = 0)
    }
    fun stop() { run?.stop(); run = null; if (JobBook.active == "traghetto") JobBook.active = null; GameState.traghettoPhase = -1; GameState.errandCan = false; GameState.errandHint = ""; GameState.errandMoor = false; GameState.clearWaypoint() }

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
>>>>>>> origin/main
    }
}
