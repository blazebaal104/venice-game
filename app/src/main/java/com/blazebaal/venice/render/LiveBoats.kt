// The ACTV fleet on the water: where each boat is comes from ACTV (live GTFS-Realtime fixes every ~15 s, or the
// timetable when offline); *how* it gets there comes from a behaviour layer that sails it like a real vaporetto.
//
// Behaviour (per boat):
//   DOCKED      alongside the pontoon, engine idling ahead against it. It stays there until ACTV says it has left
//               (live: a fix away from the stop / not STOPPED_AT any more; offline: the timetable departure time).
//   DEPARTING   it never just slides away at speed: it turns its bow out from the pontoon on a short exit leg and
//               opens the throttle slowly (diesel smoke puffs as the load comes on).
//   CRUISING    following a water path (core/Navigator) to the next fix, at the speed that gets it there in time.
//   APPROACHING the next stop of its trip is ahead (live: INCOMING_AT / STOPPED_AT, offline: the next stop of the
//               trip): it slows down on a braking curve, goes astern for the last metres (white churn at the
//               stern) and comes alongside.
// Every boat has an engine model: throttle -> rpm (with lag) -> thrust against hull drag, so it accelerates and
// brakes like a 50-tonne displacement hull; rpm drives the smoke, the prop wash, the wake and the engine sound.
// Boats never physically collide with each other; overlaps (only possible through bad data) ease apart.
package com.blazebaal.venice.render

import com.blazebaal.venice.core.*
import com.blazebaal.venice.live.Vaporetti
import com.blazebaal.venice.ui.GameState
import java.util.Calendar
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.*

class LiveBoats(private val world: WorldMap) {
    /** "Semplice" graphics: set by GameRenderer (the map editor shares this file, no ui.Settings there) */
    var simple = false
    /** sizes match assets/live/fleet.txt (models: tools/blender/boats/vap_geo.py + build_vap.py, exported at 0.9 scale);
     *  ex* = exhaust outlet in boat space; accel = full-throttle acceleration from rest (m/s2) */
    enum class Kind(val len: Float, val beam: Float, val maxSpeed: Float, val yawRate: Float, val accel: Float,
                    val exX: Float, val exY: Float, val exZ: Float, val draft: Float) {
        BATTELLO(21.5f, 3.78f, 6.0f, 0.20f, 0.30f, -4.68f, 0.81f, 3.34f, 0.55f),
        SCAFO(19.0f, 3.38f, 6.4f, 0.24f, 0.36f, -5.4f, 0.68f, 1.86f, 0.45f),
        NAVE(27.9f, 4.95f, 7.0f, 0.14f, 0.22f, -6.12f, 0.0f, 4.4f, 0.70f),
        LANCIONE(19.0f, 3.38f, 6.6f, 0.26f, 0.38f, -5.4f, 0.68f, 1.86f, 0.45f)
    }
    enum class State { DOCKED, DEPARTING, UNDERWAY }


    class Boat(val id: String) {
        var kind = Kind.BATTELLO; var line = ""; var head = ""
        var x = 0f; var y = 0f; var h = 0f; var speed = 0f
        var offX = 0f; var offY = 0f
        /** a second boat at the same pontoon waits just behind the first (eased) */
        var slotX = 0f; var slotY = 0f
        var state = State.UNDERWAY; var stateT = 0f
        var trip: FleetPlan.Trip? = null; var stopIdx = -1; var berthIdx = -1
        var visible = false
        // schedule following: the boat's "effective timetable time" (seconds since midnight) and how late it runs
        var tEff = Float.NaN; var delay = 0f; var delayKnown = false; var fixTime = 0L; var matricola = ""
        // delay transitions run on the server sample's clock (delayAt = Rome secs when the server computed
        // it), so every phone eases from the same delay to the same delay over the same 20 s window,
        // whenever it happened to poll. No per-phone EMA history.
        var delayFrom = 0f; var delayAt = Float.NaN
        fun delayEff(now: Float): Float {
            if (delayAt.isNaN()) return delay
            val k = ((now - delayAt) / 20f).coerceIn(0f, 1f)
            return delayFrom + (delay - delayFrom) * (k * k * (3f - 2f * k))
        }
        // engine
        var cmd = 0f; var rpm = 0f; var rpmRise = 0f
        var seen = 0L
        var smokeAcc = 0f
        var wakePick = false
        // horn: cooldowns, the smoothed rate of turn; wake reaching the player
        // the driver: rate of yaw (rad/s), seconds held up by traffic
        var yawV = 0f; val drv = FleetPlan.Drive(); var far = false
        var hornCd = 0f; var hornTurnCd = 0f; var turnRate = 0f; var lastH = Float.NaN; var wakeCd = 0f; var blockT = 0f
        val trail = FloatArray(TRAIL_N * 4); var trailHead = 0; var trailCount = 0; var trailX = 0f; var trailY = 0f
        /** round a race's course (core/RaceWater): how far off its way; and gone from water closed for one, nobody saw it go */
        var dodX = 0f; var dodY = 0f; var shut = false
        val px get() = x + offX + slotX + dodX
        val py get() = y + offY + slotY + dodY
        val docked get() = state == State.DOCKED
        /** told by the phone that sails them for the room (core/net/SameBoats): drawn where he says, nothing decided here */ var told = false; var num = 0
    }

    val boats = HashMap<String, Boat>()
    /** the room's one fleet, null: alone, every boat is this phone's */ var same: com.blazebaal.venice.core.net.SameBoats? = null
    /** the other players on the water (x, y): whoever sails the fleet for the room minds them as he minds himself */ var players: List<FloatArray> = emptyList()
    private val strangers = HashMap<Int, Boat>(); private val byNum = HashMap<Int, String>(); private var byNumOf: Any? = null; private val toldAt = FloatArray(4)
    private fun numOf(id: String) = id.hashCode()
    /** nearest of everybody's distance to a boat: how carefully it is to be sailed */
    private fun looked(x: Float, y: Float): Float { var d = hypot(x - camX, y - camY); if (same?.boss == true) for (q in players) d = min(d, hypot(x - q[0], y - q[1])); return d }
    /** what the room's sailor says, instead of this phone's own near everybody: true when it holds */
    private fun follow(dt: Float): Boolean {
        val f = same ?: return false; if (!f.led) { if (strangers.isNotEmpty()) strangers.clear(); for (b in boats.values) b.told = false; return false }
        if (byNumOf !== tripById) { byNumOf = tripById; byNum.clear(); for (k in tripById.keys) byNum[numOf(k)] = k }
        val now = com.blazebaal.venice.core.net.Wire.now(); val secs = secsNow(); val seen = HashSet<Int>(); list.clear(); for (b in boats.values) b.told = false
        for (t in f.heard()) { seen.add(t.id); val id = byNum[t.id]; val b = (if (id != null) boats[id] else null) ?: strangers.getOrPut(t.id) { Boat(id ?: ("room:" + t.id)).also { it.num = t.id; it.trip = id?.let { k -> tripById[k] }; it.head = it.trip?.head ?: "" } }
            t.at(now, toldAt); val fresh = !b.visible; b.told = true; b.visible = true; b.far = false; b.kind = Kind.values().getOrElse(t.kind) { Kind.BATTELLO }; b.line = t.line; val dh = wrap(toldAt[2] - b.h); b.yawV = if (dt > 1e-4f) (dh / dt).coerceIn(-0.4f, 0.4f) else 0f
            b.x = toldAt[0]; b.y = toldAt[1]; b.h = toldAt[2]; b.speed = abs(toldAt[3]); b.cmd = t.cmd; b.offX = 0f; b.offY = 0f; b.slotX = 0f; b.slotY = 0f; b.dodX = 0f; b.dodY = 0f; b.drv.trip = null; b.stateT += dt
            val st = State.values().getOrElse(t.state) { State.UNDERWAY }; if (st != b.state) { if (!fresh) { if (st == State.DOCKED) cues.add(floatArrayOf(CUE_DOCK, b.x, b.y)) else if (b.state == State.DOCKED) cues.add(floatArrayOf(CUE_DEPART, b.x, b.y)) }; b.state = st; b.stateT = 0f }
            if (fresh) { b.rpm = abs(b.cmd); b.trailCount = 0; b.lastH = b.h }
            // his idea of how late it runs is the room's: whoever goes on after him goes on from there
            b.delay = t.late; b.delayFrom = t.late; b.delayAt = Float.NaN; b.delayKnown = true; b.tEff = secs - t.late; list.add(b) }
        strangers.keys.retainAll(seen)
        // this phone's own ones only where nobody can be: beyond what he tells
        for (b in boats.values) if (!b.told) { if (hypot(b.x - camX, b.y - camY) < com.blazebaal.venice.core.net.SameBoats.NEAR) b.visible = false else if (b.visible) list.add(b) }
        return true
    }
    private val vaps = ArrayList<com.blazebaal.venice.core.net.SameBoats.Vap>()
    private fun tellAll() { val f = same ?: return; if (!f.boss || players.isEmpty()) return; val secs = secsNow(); vaps.clear(); for (b in list) vaps.add(com.blazebaal.venice.core.net.SameBoats.Vap(numOf(b.id), b.px, b.py, b.h, if (b.cmd < 0f && b.drv.v < 0f) -b.speed else b.speed, b.kind.ordinal, b.state.ordinal, b.cmd, if (b.tEff.isNaN()) 0f else secs - b.tEff, b.line)); f.tell(vaps, players + floatArrayOf(camX, camY)) }
    /** the boats on the water this frame (planned, within their trip) */
    val visibleBoats: List<Boat> get() = if (away) emptyList() else list
    private val list = ArrayList<Boat>()
    /** the vaporetti as the wakes need them (see where Obstacles.boats is set) */
    @Volatile var wakes: List<FloatArray> = emptyList()
    private val prev = ArrayList<Boat>()        // last frame's boats: the traffic each driver looks out for
    private var berths: List<Berth> = emptyList()
    private val nav = Navigator(world)
    private var plan: FleetPlan? = null
    private var planFrom: Any? = null
    private var simClock = 0f
    private var publishClock = 0f; private var mapClock = 0f
    private val tmp2 = FloatArray(2)
    private val pose = FloatArray(9); private val look = FloatArray(9)
    private var time = 0f

    fun setStops(stops: List<StopLayout.Stop>) {
        berths = FleetBake.berths(stops, world)
        pontoons = FloatArray(stops.size * 2).also { a -> for ((i, st) in stops.withIndex()) { a[i * 2] = st.x; a[i * 2 + 1] = st.y } }
        nav.setBlockers(Obstacles.stops + Obstacles.allBridges())
        plan?.shutdown(); plan = FleetPlan(nav, berths, cacheDir, bundled); planFrom = null
    }

    /** The loading screen's part: today's timetable (waiting a little for it to be read), and every route it needs
     *  that isn't baked into the app or cached from an earlier day, planned now on all cores - so nothing is
     *  planned while playing. `progress` gets (done, total). */
    fun prepare(maxWaitMs: Long, progress: (Int, Int) -> Unit) {
        val p = plan ?: return
        val until = System.currentTimeMillis() + maxWaitMs
        while (Vaporetti.today.isEmpty() && Vaporetti.loading && System.currentTimeMillis() < until) try { Thread.sleep(50) } catch (_: InterruptedException) { break }
        // the server's routes, when the daily job has planned newer ones than this app carries (75 KB or so)
        try { serverLegs(p) } catch (_: Throwable) { }
        ensurePlan(background = false)
        val miss = p.missing(p.trips, secsNow())
        if (miss.isNotEmpty()) p.buildAll(miss, (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 4), progress)
    }

    // ================================================================ per frame
    private var lastWallNs = 0L
    /** dt: game time (0 while paused) for the effects. The fleet itself runs on the wall clock: nothing pauses it. */
    private var camX = 0f; private var camY = 0f
    fun update(dt: Float, camX: Float, camY: Float) {
        time += dt; this.camX = camX; this.camY = camY
        val wall = System.nanoTime(); val gap = if (lastWallNs == 0L) 0f else (wall - lastWallNs) / 1e9f; lastWallNs = wall
        val wdt = min(gap, 0.25f)
        // the game didn't run for a while (a page open, the app away): put the fleet where it is by now. Over half
        // a second already: the per-frame step below is capped at a quarter of one, which used to lose the rest
        if (gap > 0.5f) catchUp(gap)
        // in a room everybody has the same vaporetti, also who has them switched off for himself: they are solid for the others
        same?.lead(!away && Vaporetti.enabled && plan != null && berths.isNotEmpty())
        if (!Vaporetti.enabled) { boats.clear(); if (follow(wdt)) { for (b in list) { engine(b, wdt); trail(b, camX, camY); horns(b, dt) }; smoke(dt, camX, camY) } else list.clear(); publishClock -= wdt; if (publishClock <= 0f) { publishClock = 0.05f; publish() }; return }
        ensurePlan()
        // every boat is a trip of today's timetable on its planned route; ACTV's live positions only say which boat
        // is which and how late it runs (see schedule()). Its effective timetable time only ever moves forward: a
        // late boat waits at the pontoon or runs a little faster, it never turns round because of one odd report.
        val now = secsNow()
        for (b in boats.values) {
            if (b.tEff.isNaN()) continue
            val target = now - b.delayEff(now)
            b.tEff = target - gapAfter(target - b.tEff, wdt)
        }
        simClock -= wdt
        if (simClock <= 0f) { simClock = 2f; schedule() }        // ACTV reports every 15 s: matching more often is wasted
        prev.clear(); prev.addAll(list)
        val led = same?.led == true; list.clear(); for (b in boats.values) { if (led && hypot(b.x - camX, b.y - camY) < com.blazebaal.venice.core.net.SameBoats.NEAR) { if (!b.told) farOnly(b); continue }; drive(b, wdt); if (b.visible && !races(b, wdt)) list.add(b) }
        val led2 = follow(wdt)
        if (!led2) slots(wdt)
        for (b in list) { engine(b, wdt); trail(b, camX, camY); horns(b, dt) }
        if (!led2) separate(wdt); tellAll()
        smoke(dt, camX, camY)
        publishClock -= wdt
        if (publishClock <= 0f) { publishClock = 0.05f; publish() }      // collisions, minimap, audio: 20 Hz is plenty
        mapClock -= wdt
        if (mapClock <= 0f) { mapClock = 0.2f; publishMap(now) }
    }

    // ================================================================ the plan
    private val berthCache = HashMap<Long, Int>()
    /** the berth of a GTFS stop: the pontoon nearest to the stop's own coordinates (Rialto A, B, C... are separate) */
    private fun berthIdx(lat: Double, lon: Double): Int {
        if (lat.isNaN() || lon.isNaN()) return -1
        val key = ((lat * 1e5).roundToLong() shl 32) xor (lon * 1e5).roundToLong()
        return berthCache.getOrPut(key) { val p = Places.project(lat, lon, GameState.lat0, GameState.lon0); FleetBake.berthNear(berths, p[0], p[1]) }
    }

    /** today's timetable (or, never online, a built-in lines 1 and 2) as trips between the pontoons on the map */
    private fun serverLegs(p: FleetPlan) {
        val dir = cacheDir ?: return
        val f = java.io.File(dir, "fleet_server_legs.bin"); val h = java.io.File(dir, "fleet_server_legs.sha")
        val meta = http("${Vaporetti.SERVER}/meta")?.toString(Charsets.UTF_8)
        val sha = meta?.let { Regex(""""legs"\s*:\s*"([0-9a-f]+)"""").find(it)?.groupValues?.get(1) }
        if (sha != null && (!f.exists() || !h.exists() || h.readText() != sha)) {
            http("${Vaporetti.SERVER}/legs")?.let { b -> f.writeBytes(b); h.writeText(sha) }
        }
        if (f.exists()) f.inputStream().use { p.addLegs(it) }
    }
    private fun http(url: String): ByteArray? {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 6000; c.readTimeout = 15000
        return try { if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null } catch (_: Exception) { null } finally { c.disconnect() }
    }

    private fun ensurePlan(background: Boolean = true) {
        val p = plan ?: return
        val src: Any = if (Vaporetti.today.isNotEmpty()) Vaporetti.today else FALLBACK
        if (planFrom === src) return
        planFrom = src
        val trips = if (src === FALLBACK) fallbackTrips() else Vaporetti.today.mapNotNull { tripOf(it.id, it.line, it.headsign, it.stops, it.arr, it.dep) }
        // boats already on the water keep sailing (a reload must not make them jump): only the trip objects change
        val byId = trips.associateBy { it.id }
        boats.values.removeAll { b -> val nt = byId[b.id]; if (nt == null || nt.legKeys.contentEquals(b.trip?.legKeys ?: LongArray(0)).not()) true else { if (b.drv.trip === b.trip) b.drv.trip = nt; b.trip = nt; false } }
        p.setTrips(trips, secsNow(), background)
        tripById = trips.associateBy { it.id }
    }
    private var tripById: Map<String, FleetPlan.Trip> = emptyMap()

    private fun tripOf(id: String, line: String, head: String, stops: List<Vaporetti.StopRef>, arr: IntArray, dep: IntArray): FleetPlan.Trip? {
        val bi = ArrayList<Int>(); val a = ArrayList<Int>(); val d = ArrayList<Int>()
        for ((i, st) in stops.withIndex()) {
            val idx = berthIdx(st.lat, st.lon); if (idx < 0) continue
            if (bi.isNotEmpty() && bi.last() == idx) { d[d.size - 1] = max(d.last(), dep[i]); continue }
            bi.add(idx); a.add(arr[i]); d.add(max(dep[i], arr[i]))
        }
        if (bi.size < 2) return null
        return FleetPlan.Trip(id, line, head, bi.toIntArray(), a.toIntArray(), d.toIntArray()).also { sane(it) }
    }

    /** timetables round to the minute and often give no dwell: at least 20 s alongside, and never a leg faster than
     *  the boat can sail it (the time comes out of the dwell first, then the following times move on) */
    private fun sane(t: FleetPlan.Trip) {
        val vmax = kindFor(t.line).maxSpeed * 0.85f
        for (i in t.berth.indices) {
            if (t.dep[i] < t.arr[i] + 20) t.dep[i] = t.arr[i] + 20
            if (i + 1 < t.berth.size) {
                val need = (plan!!.legLength(t.berth[i], t.berth[i + 1]) / vmax).toInt() + 10
                if (t.arr[i + 1] - t.dep[i] < need) {
                    t.dep[i] = max(t.arr[i] + 15, t.arr[i + 1] - need)
                    if (t.arr[i + 1] - t.dep[i] < need) t.arr[i + 1] = t.dep[i] + need
                }
            }
        }
    }

    private fun fallbackTrips(): List<FleetPlan.Trip> {
        val out = ArrayList<FleetPlan.Trip>()
        fun line(name: String, head: String, stops: List<String>, headway: Int) {
            val ids = stops.mapNotNull { n -> val k = norm(n); berths.indices.firstOrNull { berths[it].key == k } ?: berths.indices.firstOrNull { berths[it].key.startsWith(k) } }
            if (ids.size < 2) return
            for (dir in 0..1) {
                val seq = if (dir == 0) ids else ids.reversed()
                val a = IntArray(seq.size); val d = IntArray(seq.size)
                d[0] = 25
                for (i in 1 until seq.size) {
                    val dist = hypot(berths[seq[i]].x - berths[seq[i - 1]].x, berths[seq[i]].y - berths[seq[i - 1]].y) * 1.15f
                    a[i] = d[i - 1] + (dist / 3.2f).toInt() + 35; d[i] = a[i] + 25
                }
                for (st in (6 * 3600 until 24 * 3600 step headway * 60).map { it + dir * headway * 30 })
                    out.add(FleetPlan.Trip("f:$name:$dir:$st", name, if (dir == 0) head else stops.first(), seq.toIntArray(),
                        IntArray(a.size) { a[it] + st }, IntArray(d.size) { d[it] + st }).also { sane(it) })
            }
        }
        line("1", "Lido", listOf("Piazzale Roma Santa Chiara", "Ferrovia", "Riva de Biasio", "San Marcuola", "San Stae", "Ca' D'oro", "Rialto Mercato", "Rialto",
            "San Silvestro", "Sant'Angelo", "San Tomà", "Ca' Rezzonico", "Accademia", "Santa Maria del Giglio", "Salute", "San Marco Vallaresso", "San Zaccaria", "Arsenale", "Giardini", "Sant'Elena", "Lido Santa Maria Elisabetta"), 12)
        line("2", "San Zaccaria", listOf("Tronchetto", "Piazzale Roma", "Ferrovia", "San Marcuola", "Rialto", "San Tomà", "San Samuele", "Accademia", "San Marco Giardinetti", "San Zaccaria"), 15)
        return out
    }

    // one Calendar per thread, reused: getInstance() allocates timezone machinery and
    // this is asked every frame (update) as well as from the matching worker
    private val calLocal = ThreadLocal.withInitial { Calendar.getInstance() }
    private val romeTz = java.util.TimeZone.getTimeZone("Europe/Rome")
    private fun secsNow(): Float {
        // Rome time on the server-synced clock: the timetable is Rome time, and friends in another
        // timezone (or with a skewed phone clock) must see the same vaporetto in the same place
        val c = calLocal.get(); if (c.timeZone !== romeTz) c.timeZone = romeTz
        c.timeInMillis = Vaporetti.syncedNowMs()
        return c.get(Calendar.HOUR_OF_DAY) * 3600 + c.get(Calendar.MINUTE) * 60 + c.get(Calendar.SECOND) + c.get(Calendar.MILLISECOND) / 1000f
    }

    // ================================================================ ACTV live reports -> how late each trip is
    private var matchedAt = -1L
    private val liveOf = HashMap<String, Vaporetti.Vessel>()

    /** the timetable time between t0 and t1 whose planned position best matches (x, y), preferring the one closest
     *  to `near`; NaN if nothing on the route comes within maxD */
    private fun bestTime(tr: FleetPlan.Trip, x: Float, y: Float, t0: Float, t1: Float, near: Float, maxD: Float): Float {
        val p = plan ?: return Float.NaN
        var best = Float.NaN; var bd = maxD; var t = t0
        while (t <= t1) {
            if (p.pose(tr, t, pose) >= 0) {
                val d = hypot(pose[0] - x, pose[1] - y)
                // ties (the dwell at a pontoon, where every second of the stop matches): the one nearest `near`
                if (d < bd - 6f || (d < bd + 6f && !best.isNaN() && abs(t - near) < abs(best - near))) { bd = min(bd, d); best = t }
            }
            t += 8f
        }
        return best
    }

    private fun schedule() {
        val p = plan ?: return
        if (berths.isEmpty()) return
        val now = secsNow()
        val live = Vaporetti.isLive() && Vaporetti.vessels.size >= 3
        val lat0 = GameState.lat0; val lon0 = GameState.lon0
        val trips = p.trips
        // ---- a new ACTV report: which trip is each vessel
        if (live && Vaporetti.updatedAt != matchedAt) {
            matchedAt = Vaporetti.updatedAt
            liveOf.clear()
            val unknown = ArrayList<Vaporetti.Vessel>()
            for (v in Vaporetti.vessels) {
                val r = tripById[v.tripId]
                if (r != null && now >= r.start - 1800 && now <= r.end + 3600) liveOf[r.id] = v else unknown.add(v)
            }
            // vessels with no trip in the report: every plausible (vessel, trip) pair of the same line, best first,
            // each vessel and each trip used once - so two boats passing each other can't become the same line
            val pairs = ArrayList<Triple<Float, Vaporetti.Vessel, FleetPlan.Trip>>()
            for (v in unknown) {
                val q = Places.project(v.lat, v.lon, lat0, lon0)
                for (r in trips) {
                    if (liveOf.containsKey(r.id) || now < r.start - 600 || now > r.end + 1800 || !p.ready(r)) continue
                    if (v.line != "?" && v.line.isNotEmpty() && v.line != r.line) continue
                    if (p.pose(r, now, pose) >= 0 && hypot(pose[0] - q[0], pose[1] - q[1]) > 2500f) continue      // cheap reject first
                    val t = bestTime(r, q[0], q[1], now - 900f, now + 300f, now, 300f)
                    if (t.isNaN()) continue
                    p.pose(r, t, pose)
                    var c = hypot(pose[0] - q[0], pose[1] - q[1])
                    // sailing the other way round (clockwise / anticlockwise circular lines share the water)
                    if (!v.bearing.isNaN() && v.speed > 1f) { val hd = PI.toFloat() / 2f - pose[2]; c += 260f * (1f - cos(Math.toRadians(v.bearing.toDouble()).toFloat() - hd)) / 2f }
                    pairs.add(Triple(c, v, r))
                }
            }
            pairs.sortBy { it.first }
            val usedV = HashSet<Vaporetti.Vessel>()
            for ((c, v, r) in pairs) if (c < 450f && v !in usedV && !liveOf.containsKey(r.id)) { liveOf[r.id] = v; usedV.add(v) }
        }
        // ---- the boats: every trip the timetable has on the water now. The timetable says which boat (line,
        // direction) is where; ACTV's reports - matched on the server for everyone, or here without it - only say
        // how late each one runs.
        val server = Vaporetti.serverFresh()
        val sl = if (server) Vaporetti.serverLive else emptyMap()
        if (server && Vaporetti.serverAt != matchedAt) {
            matchedAt = Vaporetti.serverAt
            for ((id, dl) in sl) boats[id]?.let { b ->
                b.matricola = dl.second; b.seen = System.currentTimeMillis()
                val at = Vaporetti.serverSampleSecs
                if (!b.delayKnown || at.isNaN()) { b.delay = dl.first; b.delayFrom = dl.first; b.delayAt = Float.NaN }
                else if (at != b.delayAt) { b.delayFrom = b.delayEff(at); b.delay = dl.first; b.delayAt = at }
                b.delayKnown = true
            }
        }
        val alive = HashSet<String>()
        for (r in trips) {
            val v = if (live && !server) liveOf[r.id] else null
            val existing = boats[r.id]
            val tGuess = existing?.tEff ?: (now - (sl[r.id]?.first ?: 0f))
            // docked at the terminus well before departure and after arrival: at +-60 s a vaporetto simply
            // appeared at the pontoon a minute before leaving, in front of whoever was watching it
            if (tGuess < r.start - 600 || tGuess > r.end + 600) continue
            if (!p.ready(r)) continue
            alive.add(r.id)
            val b = existing ?: Boat(r.id).also { it.trip = r; it.kind = kindFor(r.line); it.line = r.line; it.head = r.head; it.seen = System.currentTimeMillis(); boats[r.id] = it
                sl[r.id]?.let { d -> it.delay = d.first; it.delayKnown = true; it.matricola = d.second } }
            if (v != null) {
                b.matricola = v.id; b.seen = System.currentTimeMillis()
                if (v.time != b.fixTime) {
                    b.fixTime = v.time
                    val q = Places.project(v.lat, v.lon, lat0, lon0)
                    val fixAge = ((System.currentTimeMillis() - v.time) / 1000f).coerceIn(0f, 120f)
                    // never look back more than 2 minutes from where the boat already is: no U-turns on one odd fix
                    val from = if (b.tEff.isNaN()) now - 1800f else b.tEff - 120f
                    val t = bestTime(r, q[0], q[1], from, now + 600f, if (b.tEff.isNaN()) now else b.tEff, 220f)
                    if (!t.isNaN()) {
                        val d = now - (t + fixAge)
                        b.delay = if (!b.delayKnown) d else b.delay * 0.4f + d * 0.6f
                        b.delayKnown = true
                    }
                }
            }
            if (b.tEff.isNaN()) b.tEff = now - b.delayEff(now)
        }
        boats.values.removeAll { it.id !in alive }
    }

    // ================================================================ the boat on its route
    /** The timetable's planned route is the reference; the boat itself is driven like a hull: it moves where its
     *  bow points, the bow swings at a limited rate of turn towards a point some way ahead on the route (further
     *  the faster it goes), and the throttle closes the gap to where the timetable wants it. It slows for traffic
     *  (other vaporetti, the player) and lines up with the pontoon before coming alongside. */
    /** a race has its water: the vaporetti keep off its course in the open, and are not in a canal closed for it; they go and come back out of this phone's sight only. True: not there */
    private fun races(b: Boat, dt: Float): Boolean {
        val on = com.blazebaal.venice.core.RaceWater.courses.isNotEmpty(); if (!on && !b.shut && b.dodX == 0f && b.dodY == 0f) return false
        val closed = on && com.blazebaal.venice.core.RaceWater.closed(b.x, b.y, 14f)
        if (closed != b.shut && !seen(b)) b.shut = closed
        if (b.shut) { b.dodX = 0f; b.dodY = 0f; return true }
        var tx = 0f; var ty = 0f
        if (on && !closed) for (r in com.blazebaal.venice.core.RaceWater.courses) { if (!r.onCourse(b.x, b.y, 24f)) continue; r.along(b.x, b.y, Float.NaN, tmp2); val off = 24f - tmp2[1]; r.point(tmp2[0], look); val a = look[2]; var sd = if (-(b.x - look[0]) * sin(a) + (b.y - look[1]) * cos(a) >= 0f) 1f else -1f
            for (k in 0..1) { val x = b.x - sin(a) * off * sd; val y = b.y + cos(a) * off * sd; if (world.solid(x, y) < 0.2f && world.marsh(x, y) < 0.3f && world.solid(x + (x - b.x) * 0.4f, y + (y - b.y) * 0.4f) < 0.2f) { tx = -sin(a) * off * sd; ty = cos(a) * off * sd; break }; sd = -sd } }
        val k = (dt * 0.25f).coerceAtMost(1f); b.dodX += ((tx - b.dodX) * k).coerceIn(-1.6f * dt, 1.6f * dt); b.dodY += ((ty - b.dodY) * k).coerceIn(-1.6f * dt, 1.6f * dt); if (!on && abs(b.dodX) + abs(b.dodY) < 0.05f) { b.dodX = 0f; b.dodY = 0f }
        return false
    }
    /** can it be seen from here: near enough, and not a good piece of the city between */
    private fun seen(b: Boat): Boolean {
        val dx = b.x - camX; val dy = b.y - camY; val d = hypot(dx, dy); if (d > 640f) return false; if (d < 110f) return true
        var land = 0f; val n = (d / 6f).toInt(); for (i in 1 until n) { val k = i.toFloat() / n; if (world.solid(camX + dx * k, camY + dy * k) > 0.6f) { land += 6f; if (land > 40f) return false } }; return true
    }
    /** where the timetable has it, for a boat somebody else sails: known, not shown */
    private fun farOnly(b: Boat) { val p = plan ?: return; val tr = b.trip ?: return; if (b.tEff.isNaN()) return; b.visible = false; b.drv.trip = null; if (p.pose(tr, b.tEff, pose) >= 0) { b.x = pose[0]; b.y = pose[1]; b.h = pose[2]; b.speed = pose[3] } }
    private fun drive(b: Boat, dt: Float) {
        val p = plan; val tr = b.trip
        if (p == null || tr == null || b.tEff.isNaN()) { b.visible = false; return }
        val d = b.drv
        // far from the camera nobody can see how it steers: it simply sits on its planned route at its timetable
        // time (no driver, no traffic checks), and the driver takes over from there when it comes within sight
        val far = looked(b.x, b.y) > (if (b.far) 760f else 680f)
        b.far = far
        if (far) {
            val st = p.pose(tr, b.tEff, pose)
            if (st < 0) { b.visible = false; d.trip = null; return }
            d.trip = null
            b.visible = true; b.x = pose[0]; b.y = pose[1]; b.h = pose[2]; b.speed = pose[3]; b.yawV = 0f
            val stop = pose[6].toInt(); b.berthIdx = tr.berth[stop.coerceIn(0, tr.berth.size - 1)]; b.stopIdx = stop
            val ns = if (st == FleetPlan.DOCKED) State.DOCKED else State.UNDERWAY
            if (ns != b.state) { b.state = ns; b.stateT = 0f }
            b.cmd = if (st == FleetPlan.DOCKED) 0.12f else (b.speed / b.kind.maxSpeed).coerceIn(0.1f, 1f)
            return
        }
        val first = !b.visible || d.trip !== tr
        d.x = b.x; d.y = b.y; d.h = b.h; d.v = b.speed
        val st = p.drive(d, tr, b.tEff, dt, b.kind.yawRate, b.kind.accel, b.kind.maxSpeed, if (first) Float.MAX_VALUE else clearAhead(b), canSnap = false)
        if (st < 0) { b.visible = false; d.trip = null; return }
        b.visible = true
        b.x = d.x; b.y = d.y; b.h = d.h; b.speed = abs(d.v); b.yawV = d.yawV
        b.stateT += dt
        val oldState = b.state
        val stop = if (d.leg < 0) d.stop else d.leg + 1
        b.berthIdx = tr.berth[stop.coerceIn(0, tr.berth.size - 1)]
        if (st == FleetPlan.DOCKED) {
            if (oldState != State.DOCKED) { b.state = State.DOCKED; b.stateT = 0f; if (!first) cues.add(floatArrayOf(CUE_DOCK, b.x, b.y)) }
            b.cmd = 0.12f
        } else {
            if (oldState == State.DOCKED) { b.state = State.DEPARTING; b.stateT = 0f; if (!first) cues.add(floatArrayOf(CUE_DEPART, b.x, b.y)) }
            if (b.state == State.DEPARTING && b.stateT > 8f) b.state = State.UNDERWAY
            // the throttle that produces this motion: ahead to accelerate or hold speed, astern when braking or backing
            val acc = d.acc; val vmax = b.kind.maxSpeed; val rem = p.remaining(d)
            b.cmd = when {
                d.v < -0.1f -> -0.35f
                acc < -0.05f && rem < 45f && b.speed > 0.5f -> (-0.3f + acc * 1.2f).coerceIn(-1f, -0.2f)
                acc < -0.05f -> (-0.15f + acc * 0.5f).coerceIn(-0.5f, -0.1f)
                else -> (b.speed / vmax + acc * 2.2f).coerceIn(0.1f, 1f)
            }
        }
        if (first) { b.rpm = abs(b.cmd); b.trailCount = 0; b.lastH = b.h }
        b.stopIdx = stop
    }

    /** the speed at which the way ahead is clear: other vaporetti and the player's boat in a corridor along the bow */
    /** The speed at which the way ahead is clear (other vaporetti, the player's boat in a corridor along the bow),
     *  and the sideways offset the driver should take: to starboard for a boat coming the other way (keep right),
     *  to port to overtake a slower one - only where the water is wide enough (FleetPlan.steer checks the room). */
    private fun clearAhead(b: Boat): Float {
        var lim = Float.MAX_VALUE
        var kind = 0
        b.drv.waitLimit = 7f
        val c = cos(b.h); val s = sin(b.h)
        val half = b.kind.len / 2f
        var want = 0f
        fun cap(v: Float, k: Int) { if (v < lim) { lim = v; kind = k } }
        fun obstacle(ox: Float, oy: Float, r: Float, beam: Float, k: Int): Float {
            val dx = ox - b.x; val dy = oy - b.y
            val fwd = dx * c + dy * s; if (fwd <= 0f || fwd > 55f) return Float.MAX_VALUE
            if (abs(-dx * s + dy * c) > beam / 2f + b.kind.beam / 2f + 2f) return Float.MAX_VALUE
            val v = max(0f, (fwd - half - r - 5f) * 0.3f); cap(v, k); return v
        }
        for (o in prev) {
            if (o === b || !o.visible || o.far) continue
            if (o.docked && o.berthIdx == b.berthIdx) continue          // its own pontoon: slots() puts it behind
            val dx = o.px - b.x; val dy = o.py - b.y
            if (abs(dx) > 115f || abs(dy) > 115f) continue               // corridor is 110 m: no trig for boats beyond it
            val oc = cos(o.h); val os = sin(o.h)
            val head = oc * c + os * s
            val fwd = dx * c + dy * s; val side = -dx * s + dy * c
            val gap = o.kind.beam / 2f + b.kind.beam / 2f + 3f
            if (fwd > 0f && fwd < 110f && abs(side) < gap + 6f && !o.docked) {
                if (head < -0.3f) want = min(want, -(gap + 1f))                                // coming: keep right
                else if (head > 0.7f && o.speed < b.speed - 0.4f && fwd < 70f) want = max(want, gap + 2f)   // overtake on the left
            }
            // a boat going the same way and faster isn't in the way; one crossing, coming or slower is
            if (head > 0.7f && o.speed >= b.speed && !o.docked) continue
            val sameWay = head > 0.7f && !o.docked
            val v = obstacle(o.px, o.py, o.kind.len * 0.4f, o.kind.beam, if (sameWay) 1 else 2)
            // head-on / crossing: deterministic priority (both boats compute the same winner from the trip
            // ids) - the winner keeps creeping and passes on its right, the other waits offset to its own
            // right. Symmetric capping is what froze pairs of battelli facing each other forever
            if (!sameWay && !o.docked && v != Float.MAX_VALUE && kind == 2) {
                if (b.id.hashCode() < o.id.hashCode()) lim = max(lim, if (fwd > half + o.kind.len / 2f + 3f) 1.4f else 0.7f)
                else b.drv.waitLimit = 16f        // the yielder lets the winner pass before its own watchdog creeps
            }
        }
        // NPC boats: the vaporetto slows for one right ahead but never stops for it - the NPC yields
        // (NpcBoats backs/moves aside), the timetable does not wait on a barchino
        for (o in Obstacles.npc) {
            val v = obstacle(o[0], o[1], o[3], o[4] * 2f, 2)
            if (v != Float.MAX_VALUE && kind == 2) lim = max(lim, 1.2f)
        }
        if (!GameState.x.isNaN()) obstacle(GameState.x, GameState.y, 3f, 3f, 2)
        for (q in players) obstacle(q[0], q[1], 3f, 3f, 2)
        b.drv.latWant = want
        b.drv.clearKind = kind
        return lim
    }

    /** two boats alongside the same pontoon: the later one lies just behind the first */
    private val slotFirst = HashMap<Int, Boat>()
    private fun slots(dt: Float) {
        val k = 1f - exp(-dt * 0.5f)
        val first = slotFirst; first.clear()
        for (b in list) if (b.docked) { val o = first[b.berthIdx]; if (o == null || o.stateT < b.stateT) first[b.berthIdx] = b }
        for (b in list) {
            var tx = 0f; var ty = 0f
            if (b.docked && first[b.berthIdx] !== b) { val be = berths[b.berthIdx]; tx = -cos(b.h) * (b.kind.len + 2f); ty = -sin(b.h) * (b.kind.len + 2f); if (be.key.isEmpty()) { tx = 0f; ty = 0f } }
            else if (!b.docked) { tx = b.slotX * (1f - min(1f, b.stateT / 6f)); ty = b.slotY * (1f - min(1f, b.stateT / 6f)) }
            b.slotX += (tx - b.slotX) * k; b.slotY += (ty - b.slotY) * k
        }
    }

    /** diesel: rpm follows the throttle with lag (drives smoke, prop wash, wake and sound) */
    private fun engine(b: Boat, dt: Float) {
        val target = abs(b.cmd).coerceAtLeast(0.1f)
        val old = b.rpm
        b.rpm += (target - b.rpm).coerceIn(-0.45f * dt, 0.22f * dt)
        b.rpmRise = max(0f, (b.rpm - old) / max(dt, 1e-3f))
    }

    // ================================================================ the map: every trip, moving, even while nothing renders
    /** The full-screen map and the minimap show the same boats: the ones the game has on the water. The map is
     *  only open while the game is frozen behind it, so each boat is carried on from where it really was - its
     *  timetable time going on by the same law as in the game (catching up on a delay gradually), its offset from
     *  the planned line (traffic, a pontoon queue) kept - until the game runs again. */
    /** The timetable time that matches where the boat really is. Far boats sit on their route at their timetable
     *  time; a boat in sight is sailed by its driver, which keeps its own place on the route (it may have fallen
     *  behind in traffic or at a stop): its time is read back from that place. The maps carry boats on from this
     *  time, and a pause resumes from it - so the game, the minimap and the big map always agree. */
    private fun ownTime(b: Boat): Float {
        val tr = b.trip ?: return b.tEff
        val d = b.drv; val p = plan ?: return b.tEff
        if (b.far || d.trip !== tr) return b.tEff
        return if (d.leg >= 0) p.timeAt(tr, d.leg, d.s).takeUnless { it.isNaN() } ?: b.tEff
        else if (d.stop == 0) max(b.tEff, tr.dep[0] - 90f).coerceAtMost(tr.dep[0].toFloat())
        else b.tEff.coerceIn(tr.arr[d.stop].toFloat(), tr.dep[d.stop].toFloat())
    }

    private class MapBoat(val trip: FleetPlan.Trip, val tEff: Float, val target: Float, val offX: Float, val offY: Float, val line: String, val head: String)
    private class MapSnap(val plan: FleetPlan, val boats: List<MapBoat>, val atNs: Long)
    private fun publishMap(now: Float) {
        val p = plan ?: return
        val out = ArrayList<MapBoat>(list.size)
        for (b in list) {
            val tr = b.trip ?: continue
            if (b.tEff.isNaN()) continue
            val t = ownTime(b)
            if (p.pose(tr, t, pose) < 0) continue
            out.add(MapBoat(tr, t, now - b.delayEff(now), b.px - pose[0], b.py - pose[1], b.line, b.head))
        }
        mapSnap = MapSnap(p, out, System.nanoTime())
    }

    // ================================================================ effects: exhaust smoke and foam trails
    /** smoke particles: x, y, z, vx, vy, age, life, size0, dark (9 floats) */
    val smokeP = FloatArray(MAX_SMOKE * 9); var smokeN = 0

    private val windScratch = FloatArray(2)
    private fun smoke(dt: Float, camX: Float, camY: Float) {
        // "Semplice" never draws the exhaust smoke (GameRenderer.drawSmoke returns there):
        // don't simulate it either -- it was up to MAX_SMOKE particles a frame for nothing
        if (simple) { smokeN = 0; return }
        // age and drift (wind from the weather, slow rise, growing puffs)
        val w = com.blazebaal.venice.live.Weather.windVecInto(windScratch)
        val drag = exp(-dt * 0.6f); val wx = w[0] * 0.25f * (1f - drag); val wy = w[1] * 0.25f * (1f - drag)
        var i = 0
        while (i < smokeN) {
            val o = i * 9
            smokeP[o + 5] += dt
            if (smokeP[o + 5] >= smokeP[o + 6]) {
                val last = (smokeN - 1) * 9
                if (o != last) smokeP.copyInto(smokeP, o, last, last + 9)
                smokeN--; continue
            }
            smokeP[o + 3] = smokeP[o + 3] * drag + wx
            smokeP[o + 4] = smokeP[o + 4] * drag + wy
            smokeP[o] += smokeP[o + 3] * dt; smokeP[o + 1] += smokeP[o + 4] * dt
            smokeP[o + 2] += (0.55f / (1f + smokeP[o + 5])) * dt
            i++
        }
        for (b in list) {
            val dx = b.px - camX; val dy = b.py - camY
            if (dx * dx + dy * dy > 160f * 160f) continue
            // a thin haze at idle, more with rpm, dark puffs when the throttle opens (the diesel under load)
            val load = min(1f, b.rpmRise * 4f)
            val astern = if (b.cmd < -0.1f && b.speed > 0.3f) b.rpm else 0f
            b.smokeAcc += dt * (0.6f + 3.5f * b.rpm + 12f * load + 18f * astern)
            var c = 0f; var s = 0f; if (b.smokeAcc >= 1f) { c = cos(b.h); s = sin(b.h) }   // once per boat, not per puff
            while (b.smokeAcc >= 1f && smokeN < MAX_SMOKE) {
                b.smokeAcc -= 1f
                val o = smokeN * 9
                val j = rnd()
                smokeP[o] = b.px + c * b.kind.exX - s * b.kind.exY + (j - 0.5f) * 0.2f
                smokeP[o + 1] = b.py + s * b.kind.exX + c * b.kind.exY + (rnd() - 0.5f) * 0.2f
                smokeP[o + 2] = b.kind.exZ
                // left behind by the boat: starts with part of its velocity
                smokeP[o + 3] = c * b.speed * 0.3f; smokeP[o + 4] = s * b.speed * 0.3f
                smokeP[o + 5] = 0f; smokeP[o + 6] = 2.2f + 2f * b.rpm + rnd() * 1.0f
                smokeP[o + 7] = 0.3f + 0.3f * b.rpm
                smokeP[o + 8] = (0.15f + 0.85f * max(load, astern)).coerceIn(0f, 1f)
                if (astern > 0f) { smokeP[o + 6] += 1.5f * astern; smokeP[o + 7] += 0.25f * astern }   // bigger, longer-lived puffs
                smokeN++
            }
            if (b.smokeAcc > 1f) b.smokeAcc = 0f
        }
    }

    /** Foam trail: points dropped behind the stern as the boat moves (x, y, time, strength). */
    private fun trail(b: Boat, camX: Float, camY: Float) {
        val dx = b.px - camX; val dy = b.py - camY
        if (dx * dx + dy * dy > 700f * 700f) { b.trailCount = 0; return }
        val c = cos(b.h); val s = sin(b.h)
        val sx = b.px - c * b.kind.len * 0.5f; val sy = b.py - s * b.kind.len * 0.5f
        // in "Semplice" the trail ribbon isn't drawn (the wake is the decal); the points only feed
        // wakeHits, whose segment interpolation is fine with coarser points
        val step = if (simple) 3.6f else 2.2f
        val tdx = sx - b.trailX; val tdy = sy - b.trailY
        if (b.trailCount > 0 && tdx * tdx + tdy * tdy < step * step) return
        b.trailX = sx; b.trailY = sy
        val o = b.trailHead * 4
        b.trail[o] = sx; b.trail[o + 1] = sy; b.trail[o + 2] = time
        // white water from the prop: grows with rpm, strongest going astern; little at dead slow
        b.trail[o + 3] = (0.25f + 0.75f * b.rpm) * min(1f, 0.25f + abs(b.speed) / 3f) * (if (b.cmd < 0f) 1.4f else 1f)
        b.trailHead = (b.trailHead + 1) % TRAIL_N
        b.trailCount = min(TRAIL_N, b.trailCount + 1)
    }

    /** Triangle strip vertices for all foam trails into out (x, y, along 0..1 age, across -1..1, strength):
     *  returns the vertex count. Trails widen and fade with age; drawn as separate triangle lists. */
    fun buildTrails(out: FloatArray, maxDist: Float, camX: Float, camY: Float): Int {
        var n = 0
        for (b in list) {
            if (b.trailCount < 1) continue
            val dx = b.px - camX; val dy = b.py - camY
            if (dx * dx + dy * dy > maxDist * maxDist) continue
            // newest point = the stern now, then back through the history
            var prevX = b.px - cos(b.h) * b.kind.len * 0.5f; var prevY = b.py - sin(b.h) * b.kind.len * 0.5f
            var prevAge = 0f; var prevStr = b.trail[((b.trailHead - 1 + TRAIL_N) % TRAIL_N) * 4 + 3]
            val beamK = b.kind.beam * 0.35f
            for (k in 1..b.trailCount) {
                val o = ((b.trailHead - k + TRAIL_N * 2) % TRAIL_N) * 4
                val x = b.trail[o]; val y = b.trail[o + 1]; val age = time - b.trail[o + 2]; val str = b.trail[o + 3]
                if (age > TRAIL_LIFE) break
                if (n + 6 > out.size / 5) return n
                val ex = x - prevX; val ey = y - prevY; val l = max(hypot(ex, ey), 1e-3f)
                val nx = -ey / l; val ny = ex / l
                val w0 = beamK + prevAge * 0.35f; val w1 = beamK + age * 0.35f
                val a0 = prevAge / TRAIL_LIFE; val a1 = age / TRAIL_LIFE
                // the six vertices written out (a local fun capturing n allocates a Ref per boat)
                var q = n * 5
                out[q] = prevX - nx * w0; out[q + 1] = prevY - ny * w0; out[q + 2] = a0; out[q + 3] = -1f; out[q + 4] = prevStr; q += 5
                out[q] = prevX + nx * w0; out[q + 1] = prevY + ny * w0; out[q + 2] = a0; out[q + 3] = 1f; out[q + 4] = prevStr; q += 5
                out[q] = x + nx * w1; out[q + 1] = y + ny * w1; out[q + 2] = a1; out[q + 3] = 1f; out[q + 4] = str; q += 5
                out[q] = prevX - nx * w0; out[q + 1] = prevY - ny * w0; out[q + 2] = a0; out[q + 3] = -1f; out[q + 4] = prevStr; q += 5
                out[q] = x + nx * w1; out[q + 1] = y + ny * w1; out[q + 2] = a1; out[q + 3] = 1f; out[q + 4] = str; q += 5
                out[q] = x - nx * w1; out[q + 1] = y - ny * w1; out[q + 2] = a1; out[q + 3] = -1f; out[q + 4] = str
                n += 6
                prevX = x; prevY = y; prevAge = age; prevStr = str
            }
        }
        return n
    }

    /** Up to 4 hulls for the wake simulation (the ones nearest to (x, y)): x, y, heading, depth | throttle, 0, speed, 0 |
     *  half length, half beam. Returns how many. */
    fun wakeHulls(x: Float, y: Float, radius: Float, pose: FloatArray, info: FloatArray, size: FloatArray): Int {
        var n = 0
        val r2 = radius * radius
        // the 4 nearest (selection without allocating: the fleet is small)
        for (b in list) b.wakePick = false
        while (n < 4) {
            var best: Boat? = null; var bd = r2
            for (c in list) { if (c.wakePick) continue; val dx = c.px - x; val dy = c.py - y; val d = dx * dx + dy * dy; if (d < bd) { bd = d; best = c } }
            val b = best ?: break
            b.wakePick = true
            // a gentle displacement, only when actually under way: a soft V like a boat's, no pumping trains of waves
            pose[n * 4] = b.px; pose[n * 4 + 1] = b.py; pose[n * 4 + 2] = b.h
            pose[n * 4 + 3] = if (b.speed < 0.6f || b.docked) 0f else b.kind.draft * 0.3f * min(1f, (b.speed - 0.6f) / 3f)
            info[n * 4] = b.cmd.coerceIn(-1f, 1f) * b.rpm; info[n * 4 + 1] = 0f; info[n * 4 + 2] = b.speed; info[n * 4 + 3] = 0f
            size[n * 2] = b.kind.len / 2f; size[n * 2 + 1] = b.kind.beam / 2f
            n++
        }
        return n
    }

    // ================================================================ shared
    private fun nearestBerth(x: Float, y: Float, r: Float, stopName: String): Berth? {
        val k = norm(stopName)
        var best: Berth? = null; var bd = r
        for (b in berths) {
            var d = hypot(b.x - x, b.y - y)
            if (k.isNotEmpty() && b.key.startsWith(k)) d *= 0.5f
            if (d < bd) { bd = d; best = b }
        }
        return best
    }
    /** the berth of a named stop near (x, y) */
    private fun namedBerth(stopName: String, x: Float, y: Float, r: Float): Berth? {
        val k = norm(stopName); if (k.isEmpty()) return null
        var best: Berth? = null; var bd = r
        for (b in berths) if (b.key.startsWith(k) || k.startsWith(b.key)) { val d = hypot(b.x - x, b.y - y); if (d < bd) { bd = d; best = b } }
        return best
    }

    /** Moving boats that overlap (only possible through bad data) slide apart; docked ones stay put. */
    private val near = ArrayList<Boat>()
    private fun separate(dt: Float) {
        val decay = exp(-dt * 0.3f); for (b in list) { b.offX *= decay; b.offY *= decay }
        near.clear(); for (b in list) if (!b.far) near.add(b)            // only where anyone could see it
        for (i in near.indices) for (j in i + 1 until near.size) {
            val a = near[i]; val b = near[j]
            val dx = b.px - a.px; val dy = b.py - a.py
            val reach = (a.kind.len + b.kind.len) / 2f
            if (abs(dx) > reach || abs(dy) > reach) continue
            val d = segDist(a, b)
            val need = (a.kind.beam + b.kind.beam) / 2f + 0.6f
            if (d >= need) continue
            val l = max(hypot(dx, dy), 0.1f)
            val push = (need - d) * min(1f, dt * 1.2f)
            val wa = if (a.docked) 0f else if (b.docked) 1f else 0.5f
            val wb = 1f - wa
            a.offX -= dx / l * push * wa; a.offY -= dy / l * push * wa
            b.offX += dx / l * push * wb; b.offY += dy / l * push * wb
        }
    }
    private fun segDist(a: Boat, b: Boat): Float {
        var best = Float.MAX_VALUE
        val ux = cos(b.h); val uy = sin(b.h); val ca = cos(a.h); val sa = sin(a.h)
        for (k in 0..4) {
            val ta = (k / 4f - 0.5f) * a.kind.len * 0.9f
            val x = a.px + ca * ta; val y = a.py + sa * ta
            val t = ((x - b.px) * ux + (y - b.py) * uy).coerceIn(-b.kind.len * 0.45f, b.kind.len * 0.45f)
            best = min(best, hypot(b.px + ux * t - x, b.py + uy * t - y))
        }
        return best
    }


    private var seed = 12345
    private fun rnd(): Float { seed = seed * 1103515245 + 12345; return ((seed ushr 8) and 0xFFFF) / 65535f }

    private fun publish() {
        val list = if (away) emptyList() else this.list
        while (cues.size > 40) cues.poll()
        Obstacles.boats = list.map { floatArrayOf(it.px, it.py, it.h, it.kind.len / 2f, it.kind.beam / 2f, it.speed) }
        // for the pre-baked wakes: x, y, heading, speed, half length, beam, a stable id
        wakes = list.map { floatArrayOf(it.px, it.py, it.h, it.speed, it.kind.len / 2f, it.kind.beam, (it.id.hashCode() and 0xffff).toFloat()) }
        markers = list.map { Marker(it.px, it.py, it.h, it.line, it.head) }
        // x, y, speed, kind, docked, rpm
        audio = list.map { floatArrayOf(it.px, it.py, it.speed, it.kind.ordinal.toFloat(), if (it.docked) 1f else 0f, it.rpm, it.h, (it.id.hashCode() and 0xFFFFFF).toFloat(), it.cmd) }
        wakeHits()
    }

    /** Vaporetti use the horn like the real ones: one long blast swinging round a bend or a blind corner (once per
     *  turn), and when you sit in their way they don't stop - two warnings, then an angry burst, again and again
     *  while you stay there. */
    private fun horns(b: Boat, dt: Float) {
        if (dt <= 0f) return
        if (b.lastH.isNaN()) b.lastH = b.h
        var dh = b.h - b.lastH
        while (dh > PI.toFloat()) dh -= 2f * PI.toFloat()
        while (dh < -PI.toFloat()) dh += 2f * PI.toFloat()
        b.lastH = b.h
        b.turnRate += ((dh / dt).coerceIn(-1f, 1f) - b.turnRate) * min(1f, dt * 1.5f)
        b.hornCd -= dt; b.hornTurnCd -= dt
        val px = playerX; val py = playerY
        if (px.isNaN() || b.docked || b.speed < 1.2f) { b.blockT = 0f; return }
        if (b.hornCd > 0f) return
        val dx = px - b.px; val dy = py - b.py
        val d2 = dx * dx + dy * dy
        if (d2 > 350f * 350f) return
        val c = cos(b.h); val s = sin(b.h)
        val ahead = dx * c + dy * s; val side = -dx * s + dy * c
        val half = b.kind.len * 0.5f
        val reach = half + 12f + b.speed * 7f
        if (ahead > half - 1f && ahead < reach && abs(side) < b.kind.beam * 0.5f + 3.5f + (ahead - half) * 0.06f) {
            // crossing its bow is fine; sitting in its way is not: it only sounds once you've been blocking it a moment
            b.blockT += dt
            if (b.blockT < 1.6f) return
            val close = 1f - ((ahead - half) / (reach - half)).coerceIn(0f, 1f)
            val angry = close > 0.55f || b.blockT > 5f
            cues.add(floatArrayOf(CUE_HORN, b.px, b.py, if (angry) 3f else 2f, b.kind.ordinal.toFloat()))
            b.hornCd = if (angry) 3.8f else 4.5f
            return
        }
        b.blockT = max(0f, b.blockT - dt * 2f)
        if (abs(b.turnRate) > 0.09f && b.hornTurnCd <= 0f && d2 < 300f * 300f) {
            cues.add(floatArrayOf(CUE_HORN, b.px, b.py, 1f, b.kind.ordinal.toFloat()))
            b.hornTurnCd = 40f + rnd() * 30f; b.hornCd = 4f
        }
    }

    private var wakeCooldown = 0f
    private fun wakeHits() {
        wakeCooldown -= 0.05f
        val crest = WakeWaves.sample(playerX, playerY)
        if (wakeCooldown <= 0f && crest > 0.065f) {
            cues.add(floatArrayOf(CUE_WAKE, playerX, playerY, min(1f, crest*3f), 0f))
            wakeCooldown = 0.85f
        }
    }

    /** model matrix (translation * rotZ(heading) * rotY(squat)) written into out, no allocation */
    fun model(b: Boat, time: Float, waveAmp: Float, out: FloatArray) {
        val l = b.kind.len * 0.4f
        val dx = cos(b.h)*l; val dy = sin(b.h)*l
        val bow = WakeWaves.sample(b.px+dx,b.py+dy)
        val aft = WakeWaves.sample(b.px-dx,b.py-dy)
        val z = (bow+aft+WakeWaves.sample(b.px,b.py))*0.22f + Waves.height(b.px, b.py, time, waveAmp) * 0.5f
        val pitch = (aft-bow)*0.35f/l - 0.012f * b.rpm * min(1f, b.speed / 3f)      // squats by the stern under power
        val ch = cos(b.h); val sh = sin(b.h); val cp = cos(pitch); val sp = sin(pitch)
        out[0] = ch * cp; out[1] = sh * cp; out[2] = -sp; out[3] = 0f
        out[4] = -sh; out[5] = ch; out[6] = 0f; out[7] = 0f
        out[8] = ch * sp; out[9] = sh * sp; out[10] = cp; out[11] = 0f
        out[12] = b.px; out[13] = b.py; out[14] = z; out[15] = 1f
    }

    /** the app was away or a page was open: the fleet has kept its timetable time on the wall clock, so it only
     *  needs the trails and smoke of where it was cleared */
    private fun catchUp(gap: Float) {
        val now = secsNow()
        val p = plan
        for (b in boats.values) {
            b.trailCount = 0; b.lastH = Float.NaN
            if (b.tEff.isNaN()) continue
            val target = now - b.delayEff(now)
            val own = ownTime(b)                            // where it really was when the game stopped
            b.tEff = target - gapAfter(target - gap - own, gap)
            // near boats too (they used to sail flat out from where they had stopped): straight onto their route at
            // that time, heading and speed included; the driver picks up from there
            val tr = b.trip ?: continue
            if (p == null || p.pose(tr, b.tEff, pose) < 0) { b.visible = false; b.drv.trip = null; continue }
            b.x = pose[0]; b.y = pose[1]; b.h = pose[2]; b.speed = pose[3]; b.yawV = 0f
            b.offX = 0f; b.offY = 0f; b.blockT = 0f
            b.drv.trip = null; b.visible = false               // the driver starts fresh on its next step
        }
        smokeN = 0
        simClock = 0f; mapClock = 0f
    }

    fun shutdown() { plan?.shutdown() }

    class Marker(val x: Float, val y: Float, val h: Float, val line: String, val head: String)
    companion object {
        const val CUE_DEPART = 1f; const val CUE_DOCK = 2f; const val CUE_HORN = 3f; const val CUE_WAKE = 4f
        /** where the player's boat is (set by the renderer): vaporetti honk at you, their wakes reach you */
        @Volatile var playerX = Float.NaN; @Volatile var playerY = Float.NaN
        /** pontoon positions (x, y pairs): the pontoons creak and the ropes groan near them */
        @Volatile var pontoons = FloatArray(0)
        const val MAX_SMOKE = 260
        const val TRAIL_N = 32
        const val TRAIL_LIFE = 45f
        const val LEG_STEP = 2f
        @Volatile var markers: List<Marker> = emptyList()
        /** where the fleet plan's leg cache lives (the app's files dir) */
        @Volatile var cacheDir: java.io.File? = null
        /** the routes baked into the app (assets/fleet/legs.bin) */
        @Volatile var bundled: (() -> java.io.InputStream?)? = null
        private val FALLBACK = Any()
        @Volatile private var mapSnap: MapSnap? = null
        private val mapPose = FloatArray(9)
        /** Every vaporetto on its planned route right now, for the full-screen map. Computed from the plan and each
         *  trip's last known delay, so it keeps moving while the game itself is frozen behind the map. UI thread. */
        private var mapAt = 0L; private var mapLast: List<Marker> = emptyList()
        fun mapMarkers(): List<Marker> {
            val sn = mapSnap ?: return markers
            // 5 times a second is plenty for dots moving a few metres a second on a city map
            val ms = System.currentTimeMillis(); if (ms - mapAt < 200L) return mapLast
            mapAt = ms
            val el = ((System.nanoTime() - sn.atNs) / 1e9f).coerceAtLeast(0f)
            val keep = exp(-el / 6f)                      // the offset from the line fades as the boat would rejoin it
            val out = ArrayList<Marker>(sn.boats.size)
            for (mb in sn.boats) {
                val target = mb.target + el
                val t = target - gapAfter(mb.target - mb.tEff, el)
                if (sn.plan.pose(mb.trip, t, mapPose) < 0) continue
                out.add(Marker(mapPose[0] + mb.offX * keep, mapPose[1] + mb.offY * keep, mapPose[2], mb.line, mb.head))
            }
            mapLast = out
            return out
        }
        /** How far behind its timetable time (s) a boat still is `dt` seconds on, starting `gap` behind: a long way
         *  off it simply jumps; otherwise it runs up to twice as fast (or waits) until it is within 25 s, then
         *  closes the rest exponentially. The game and the map both move boats by this. */
        fun gapAfter(gap: Float, dt: Float): Float {
            if (abs(gap) > 240f) return 0f
            var g = gap; var t = dt
            if (g > 25f) { val d = min(t, g - 25f); g -= d; t -= d }
            else if (g < -25f) { val d = min(t, -25f - g); g += d; t -= d }
            return g * exp(-t / 25f)
        }
        /** x, y, speed, kind, docked, rpm, heading, id, throttle command - for the audio engine */
        @Volatile var audio: List<FloatArray> = emptyList()
        /** at a race in a place of its own there are no vaporetti: they run on, unseen and in nobody's way */ @Volatile var away = false
        /** one-shot sound cues (type, x, y) for the audio engine */
        val cues = ConcurrentLinkedQueue<FloatArray>()

        /** which boat type runs which line (ACTV assigns types by line: the big-bridge Grand Canal lines get the
         *  motobattelli, the circular lines under low bridges the motoscafi, the lagoon lines the motonavi,
         *  the island tourist lines the lancioni "Gran Turismo") */
        fun kindFor(line: String): Kind {
            val l = line.trim().uppercase()
            if (l in setOf("3", "4.1", "4.2", "5.1", "5.2", "6", "7", "10", "N.")) return Kind.SCAFO
            if (l in setOf("9", "20", "16", "19", "21")) return Kind.LANCIONE
            val n = l.toFloatOrNull()
            if (n != null && n >= 11f && n < 20f) return Kind.NAVE
            return Kind.BATTELLO
        }
        fun norm(s: String) = FleetBake.norm(s)
        fun wrap(a: Float): Float = FleetPlan.wrap(a)
    }
}
