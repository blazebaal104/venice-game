// The cargo job in the running game: starts and ends the shift, finds the depot and chalks up its orders on a worker, feeds
// core/CargoJob the boat, turns its events into banners, sounds, radio and money, dresses the people, passes the crane's
// levers on from the HUD. render/CargoArt draws it all, ui/CargoHud shows it.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.*

object CargoRun {
    const val ID = "merci"
    @Volatile var job: CargoJob? = null; private set
    val on get() = job != null && JobBook.active == ID
    /** taps of the HUD, taken on the game's thread; the crane's levers as the fingers hold them */
    @Volatile var moorTap = false; @Volatile var pick = -1; @Volatile var hurry = false; @Volatile var closeTap = false
    @Volatile var byHand = true; @Volatile var slew = 0f; @Volatile var reach = 0f; @Volatile var rope = 0f
    @Volatile var hudFault: Throwable? = null
    /** the result card is up for these seconds */
    @Volatile var resultT = 0f; private set
    /** the crane's pump is running (the switch over the driver's head) */
    var pump = false; private set
    @Volatile var radioOn = true
    var airT = 0f; private set; var airMe = false; private set
    /** the men, the boss of the depot, the customer (core/Look codes) */
    val men = arrayOf("", ""); var boss = ""; private set; var customer = ""; private set
    private val def get() = JobBook.CARGO
    private var room: CargoRoom? = null; private var planner: RoutePlanner? = null
    private var craneSound = 0f

    private fun someone(r: java.util.Random, dress: JobRules.Uniform? = null): String {
        val mine = try { Look.decode(com.blazebaal.venice.ui.Settings.character)?.preset } catch (e: Exception) { null }
        var l = Look.random(r); var n = 0
        while (n++ < 60 && (l.preset == mine || dress != null && !Presets.byId(l.preset).canClothes)) l = Look.random(r)
        return (dress?.on(l) ?: l).encode()
    }

    fun start(world: WorldMap, ctx: Context, built: (Float, Float) -> Boolean = { _, _ -> false }) {
        if (Cargo.kinds.isEmpty()) Cargo.parse(ctx.assets.open("jobs/cargo.txt").bufferedReader().use { it.readText() })
        drop(); hudFault = null; moorTap = false; pick = -1; hurry = false; closeTap = false; byHand = true; slew = 0f; reach = 0f; rope = 0f; resultT = 0f; pump = false; radioOn = true; airT = 0f
        val r = java.util.Random(); val u = JobRules.uniforms[ID]; for (i in 0..1) men[i] = someone(r, u); boss = someone(r); customer = someone(r)
        room = CargoRoom(world, built); planner = RoutePlanner(world); job = CargoJob(world); JobBook.active = ID; PoliceVoice.warm()
        Events.post("TURNO INIZIATO: TRASPORTO MERCI", Events.GOOD, "vai al deposito e scegli un ordine", cooldownMs = 0)
        radio("Qui il deposito. Ti aspettiamo in banchina, gli ordini sono sulla lavagna.", false)
    }
    private fun drop() { stops?.cancel(true); stops = null; board?.cancel(true); board = null; retry = 0f }
    fun stop() {
        if (job != null) PoliceVoice.hush(); job = null; drop(); hurry = false; pump = false; airT = 0f
        if (JobBook.active == ID) JobBook.active = null
        GameState.clearWaypoint()
    }
    private fun radio(t: String, me: Boolean) {
        if (radioOn) { Audio.event(Audio.EV_RADIO, if (me) 0.7f else 1f); PoliceVoice.say(t, if (me) PoliceVoice.OFFICER else PoliceVoice.RADIO) }
        airT = 1.2f + t.length * 0.055f; airMe = me
        Events.post(t, android.graphics.Color.rgb(255, 214, 150), if (me) "Tu, alla radio" else "Magazzino", cooldownMs = 0L, life = 4200L, speech = true)
    }

    /** once a frame; [boatM] the boat's matrix */
    fun tick(dt: Float, b: Boat, boatM: FloatArray?, world: WorldMap) {
        val j = job; if (j == null || !on) return
        j.loadLevel = JobBook.lv(def, 1); j.levels = JobBook.total(def); airT = max(0f, airT - dt)
        val rm = room!!
        look(j, rm, b, dt)
        if (pick >= 0) { val i = pick; pick = -1; if (j.choose(i, rm)) { pump = j.order!!.items.any { it.crane }; radio("Preso, ${j.order!!.load.title.lowercase()} per ${j.order!!.to.name}.", true) } }
        j.hurry = hurry
        if (moorTap) { moorTap = false; if (j.moor(b.x, b.y, b.heading)) GameState.clearWaypoint() }
        if (closeTap) { closeTap = false; resultT = 0f }
        resultT = max(0f, resultT - dt)
        j.work?.let { w -> w.manual = byHand && !hurry; w.inSlew = slew; w.inReach = reach; w.inRope = rope }
        val was = j.phase
        for (e in j.update(dt, b.x, b.y, b.heading, b.surge, b.sway, b.yawRate, b.roll, b.pitch, b.impact, boatM)) when (e) {
            is CargoJob.Ev.Info -> Events.post(e.text.uppercase(), if (e.good) Events.GOOD else Events.WARN, e.sub, cooldownMs = 0)
            is CargoJob.Ev.Dock -> when (e.kind) {
                0 -> Audio.event(Audio.EV_DOCK, 1f, b.x, b.y)
                1 -> { Audio.event(Audio.EV_DOCK, 1f, b.x, b.y); Audio.event(Audio.EV_SCRAPE, 0.7f, b.x, b.y); Events.post("ORMEGGIO BRUSCO", Events.WARN, if (j.hold.kg > 1f) "la merce ne risente" else "entra piano e parallelo alla riva", cooldownMs = 0) }
                else -> Audio.event(Audio.EV_DEPART, 1f, b.x, b.y)
            }
            is CargoJob.Ev.Sound -> when (e.kind) {
                0 -> Audio.event(Audio.EV_DOCK, 0.35f, b.x, b.y); 1 -> Audio.event(Audio.EV_KEY, 0.8f, b.x, b.y)
                2 -> Audio.event(Audio.EV_SCRAPE, 0.4f + 0.5f * e.k, b.x, b.y); 3 -> Audio.event(Audio.EV_CRASH, 0.3f + 0.5f * e.k, b.x, b.y)
                else -> { Audio.event(Audio.EV_CRASH, 0.9f, b.x, b.y); Audio.event(Audio.EV_SCRAPE, 1f, b.x, b.y) }
            }
            is CargoJob.Ev.Paid -> { Jobs.credit(e.eur); JobStats.task(ID, e.eur, e.stars.toFloat()); resultT = 9f; Events.post("PAGATO € ${String.format(java.util.Locale.ITALY, "%.2f", e.eur)}", Events.GOOD, e.line, cooldownMs = 0) }
        }
        if (j.phase != was) {
            if (j.phase == CargoJob.Phase.RUN) { pump = false; hurry = false; if (j.order!!.tall) radio("Occhio, il carico è alto ${String.format(java.util.Locale.ITALY, "%.1f", j.order!!.top)} metri: attento ai ponti bassi.", false) else if (j.order!!.fragile) radio("È roba fragile, vai piano sulle onde.", false) }
            if (j.phase == CargoJob.Phase.UNLOAD) pump = j.order!!.items.any { it.crane }
            if (j.phase == CargoJob.Phase.SIGN) { pump = false; hurry = false }
        }
        // the crane's motor and its joints
        if (pump && j.work?.crane?.levers?.any { abs(it) > 0.25f } == true) { craneSound -= dt; if (craneSound <= 0f) { craneSound = 0.7f; Audio.event(Audio.EV_PUMP, 0.35f, b.x, b.y) } }
        b.load(j.hold.mass, j.hold.sink, j.hold.list, j.hold.trim)
        j.target?.let { t -> if (j.phase != was || !GameState.hasWaypoint()) GameState.jobWaypoint(t.cx, t.cy, if (j.phase == CargoJob.Phase.RUN) "Consegna, ${t.name}" else j.depot?.name ?: "Deposito") }
    }
    /** 0 empty .. 1 the most this boat ever carries */
    fun loadK(): Float { val j = job; return if (j == null || !on) 0f else (j.hold.kg / 4600f).coerceIn(0f, 1f) }

    // ---- the worker: the nearest depot, the board's orders
    private val exec = Executors.newSingleThreadExecutor { q -> Thread(q, "cargo-orders").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private var stops: Future<Cargo.Stop?>? = null; private var board: Future<List<Cargo.Order>?>? = null; private var retry = 0f; private var last: CallPoint? = null
    private fun look(j: CargoJob, rm: CargoRoom, b: Boat, dt: Float) {
        retry -= dt; val pts = JobPoints.points ?: return; val pl = planner ?: return
        if (j.phase == CargoJob.Phase.IDLE) {
            val f = stops
            if (f == null) { if (retry <= 0f) { val x = b.x; val y = b.y; val not = last; stops = exec.submit<Cargo.Stop?> { try { Cargo.depot(pts, { rm.ok(it) }, x, y, pl, not) ?: Cargo.depot(pts, { rm.ok(it) }, x, y, pl, null) } catch (t: Throwable) { android.util.Log.e("Venice", "cargo depot", t); null } } } }
            else if (f.isDone) { stops = null; val s = try { f.get() } catch (e: Exception) { null }; if (s != null) { last = s.p; j.go(s, rm) } else retry = 5f }
        }
        if (j.phase == CargoJob.Phase.ORDERS && j.orders == null) {
            val f = board; val d = j.depot ?: return
            if (f == null) { if (retry <= 0f) { val lv = j.loadLevel; val all = j.levels; board = exec.submit<List<Cargo.Order>?> { try { Cargo.orders(d.p, d.way, pts, { rm.ok(it) }, pl, java.util.Random(), lv, all).also { l -> for (o in l) rm.depth(o.to) } } catch (t: Throwable) { android.util.Log.e("Venice", "cargo orders", t); null } } } }
            else if (f.isDone) { board = null; val l = try { f.get() } catch (e: Exception) { null }; if (!l.isNullOrEmpty()) { j.orders = l; Audio.ui() } else retry = 3f }
        }
    }

    /** the banner's words (jobs/Banner) */
    fun banner(): Banner? {
        val j = job ?: return null; val col = Banners.colors.getValue(ID); val icon = Banners.icons.getValue(ID); val o = j.order; val w = j.work
        fun clock(s: Float) = (if (s < 0f) "+" else "") + String.format(java.util.Locale.ROOT, "%d:%02d", (abs(s) / 60).toInt(), (abs(s) % 60).toInt())
        fun b(what: String, place: String = "", way: Boolean = false, meter: Float = Float.NaN, mt: String = "", good: Boolean = true, side: String = "") = Banner(icon, col, "TRASPORTO MERCI", what, place, way && GameState.hasWaypoint(), meter, mt, good, side)
        val whole = j.hold.whole(); val goods = "${j.hold.kg.roundToInt()} kg · merce intatta ${(whole * 100).roundToInt()}%"
        fun work(up: String) = if (w == null) up else if (w.craneOn && w.manual) when (w.stage) { 1 -> "Porta il gancio sulla merce"; 2 -> "Cala il gancio"; 3 -> "Imbragano il carico"; 4 -> "Solleva il carico"; 5 -> "Portalo sopra il segno giallo"; 6 -> "Calalo piano"; else -> "Sganciano le funi" } else up
        return when (j.phase) {
            CargoJob.Phase.IDLE -> b("Cerco il prossimo deposito")
            CargoJob.Phase.TO_DEPOT -> b(if (j.canMoor) "Accosta e ormeggia" else "Vai al deposito", j.depot?.name ?: "", true)
            CargoJob.Phase.MOOR_IN, CargoJob.Phase.MOOR_OUT -> b("Ormeggio in corso", if (j.phase == CargoJob.Phase.MOOR_IN) j.depot?.name ?: "" else o?.to?.name ?: "")
            CargoJob.Phase.ORDERS -> b(if (j.orders == null) "Il capo scrive gli ordini sulla lavagna" else "Scegli un ordine dalla lavagna", j.depot?.name ?: "")
            CargoJob.Phase.LOAD -> b(work("Carico della merce"), o!!.load.title, side = "${w?.done ?: 0}/${w?.total ?: 0}")
            CargoJob.Phase.RUN -> b(if (j.canMoor) "Accosta e ormeggia" else "Consegna: ${o!!.load.title.lowercase()}", o!!.to.name, true, whole, goods, whole > 0.6f, clock(o.allowed - j.clock))
            CargoJob.Phase.UNLOAD -> b(work("Scarico della merce"), o!!.to.name, side = "${w?.done ?: 0}/${w?.total ?: 0}")
            CargoJob.Phase.SIGN -> b("${o!!.load.who}: firma della bolla", o.to.name)
            CargoJob.Phase.RESULT -> b("Consegna completata", o?.to?.name ?: "")
        }
    }
    /** where the camera would like to look while the goods are handled (radians round the boat), NaN: wherever it is; at the
     *  crane's levers, out of your own eyes ([own]), at the hook */
    fun view(own: Boolean): Float {
        val j = job ?: return Float.NaN; if (!on || j.phase != CargoJob.Phase.LOAD && j.phase != CargoJob.Phase.UNLOAD) return Float.NaN
        val w = j.work ?: return Float.NaN; if (!own) return j.side * 0.75f
        return if (w.craneOn) atan2(w.crane.tip[1] - w.me.q * w.side, w.crane.tip[0] - w.me.x) else if (w.meAway) w.me.yaw * w.side else Float.NaN
    }
}
