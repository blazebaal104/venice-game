// The police stations in the running game (core/StationLife): when the officers are there, your launch brought alongside its own berth and
// held there, the prisoner handed over and paid, the boat you seized turning up in the free berth, the shift that starts and ends here.
// Drawn by render/StationScene, its buttons by ui/PoliceHud. The GL thread's, but for the taps.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.core.net.Berths
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import kotlin.math.*

object StationRun {
    @Volatile var life: StationLife? = null; private set
    /** who sits on your stern bench: up to [ROOM] of them, each in the place he was given until he is handed in, whatever call or robbery comes between.
     *  [seat] 0..2; [raid], [man]: the robbery he was taken in, 0 none; [look]: his clothes, "" until the scene knows them */
    class Held(val name: String, val cuffed: Boolean, val seat: Int, val raid: Int = 0, val man: Int = 0, @Volatile var look: String = "", val uid: Int = ++count) { /** his body is there, in his place (render/PoliceScene) */ @Volatile var shown = false; /** the officers of the station have him by now */ @Volatile var off = false }
    private var count = 0; const val ROOM = 3; /** across the stern bench */ val SEAT_Y = floatArrayOf(0.56f, -0.56f, 0f)
    /** the one whose turn it is to be fetched */ @Volatile var aboard: Held? = null; private set
    /** all of them, on your own launch */ val hold: List<Held> get() { val a = aboard; val w = waiting; return if (a == null) w else listOf(a) + w }
    /** and on the launch you are on, yours or the one of whoever carries you */ val seen: List<Held> get() = if (CrewRun.riding) theirs() else hold
    val full get() = seen.size >= ROOM
    /** the first place nobody has; -1 none */ fun free(l: List<Held> = seen): Int = (0 until ROOM).firstOrNull { n -> l.none { it.seat == n } } ?: -1
    // ---- told to whoever is aboard, and to those who look at her from outside
    private var told: ByteArray? = null; private var heard: Pair<ByteArray, List<Held>>? = null
    private fun tell() { val b = if (hold.isEmpty()) null else com.blazebaal.venice.core.net.Post.build { writeByte(hold.size); for (h in hold) { writeInt(h.uid); writeUTF(h.name.take(40)); writeByte((if (h.cuffed) 1 else 0) or (if (h === aboard && swapped) 2 else 0)); writeByte(h.seat); writeInt(h.raid); writeByte(h.man); writeUTF(h.look.take(900)) } }; if (b == null && told == null || b != null && told?.contentEquals(b) == true) return; told = b; Others.keep("hold", b) }
    private fun theirs(): List<Held> { val b = Others.all("hold")[CrewRun.driverWho] ?: return emptyList(); heard?.let { if (it.first === b) return it.second }; val l = try { java.io.DataInputStream(java.io.ByteArrayInputStream(b)).run { List(readUnsignedByte().coerceAtMost(ROOM)) { val u = readInt(); val n = readUTF(); val f = readUnsignedByte(); val s = readUnsignedByte().coerceAtMost(ROOM - 1); Held(n, f and 1 != 0, s, readInt(), readUnsignedByte(), readUTF(), u).also { it.off = f and 2 != 0 } } } } catch (e: Exception) { emptyList() }; heard = b to l; return l }
    /** their looks, from render/PoliceScene, and whether render/StationScene has taken over drawing them */
    @Volatile var hisLook = ""; @Volatile var swapped = false
    enum class Dock { OFF, IN, TIED, OUT }
    @Volatile var dock = Dock.OFF; private set
    /** where your boat is held, null: it is yours */
    @Volatile var auto: Pursuit.Auto? = null; private set
    // ---- the HUD: what the big button says (""; none), a line instead of it, may the shift end here
    @Volatile var button = ""; private set; @Volatile var hint = ""; private set; @Volatile var mayEnd = false; private set
    @Volatile var tap = false; @Volatile var tapEnd = false
    @Volatile var site: Station.Site? = null; private set
    private var freshAt: Station.Site? = null
    private var t = 0f; private var from = FloatArray(4); private var time = 1f; private var turned = false; private var atStart: Station.Site? = null; private val ev = ArrayList<StationLife.Ev>(); private var pinT = 0f; private var late: Pair<Station.Site, Int>? = null; private var lateT = 0f; private var given = false

    // ---- the picture turns to the pontoon while they get off; a finger on the view, or the throttle, and it is yours again
    private val cam = FloatArray(6); private val want = FloatArray(6); private var look = false; private var skip = false
    fun camera(): FloatArray? = if (look) cam else null; /** SALTA */ @Volatile var tapSkip = false
    private fun shoot(dt: Float, l: StationLife?) {
        if (l == null || !l.busy) { look = false; skip = false; return }
        if (tapSkip) { tapSkip = false; skip = true }
        if (Controls.camHeld || dock != Dock.TIED || abs(Controls.lever) > 0.22f) skip = true
        if (skip || !l.shot(want)) { look = false; return }
        val s = l.site; val ex = s.wx(want[0], want[1]); val ey = s.wy(want[0], want[1]); val tx = s.wx(want[3], want[4]); val ty = s.wy(want[3], want[4]); want[0] = ex; want[1] = ey; want[3] = tx; want[4] = ty
        val k = if (look) 1f - exp(-dt * 2.2f) else 1f; for (i in 0..5) cam[i] += (want[i] - cam[i]) * k; look = true
    }

    // ---- a berth each (core/net/Berths): asked for as the picture goes black, held while you lie in it, free again when you have gone
    @Volatile var world: WorldMap? = null
    val berths = Berths(com.blazebaal.venice.core.net.Wire.post) { com.blazebaal.venice.core.net.Wire.now() }
    private enum class Want { NO, ASKED, HERE } ; private var want0 = Want.NO; private var at = FloatArray(3); private var nth = 0
    private fun pose(s: Station.Site, n: Int): FloatArray = s.world(Station.berths(s, world).getOrElse(n) { s.launch })
    /** somebody or something lies there: another player off duty, the traffic, a moored boat */
    private fun taken(s: Station.Site, n: Int, x: Float, y: Float): Boolean { val q = pose(s, n); for (l in listOf(Obstacles.npc, Obstacles.moored, RaidRun.solids())) for (b in l) { val d = hypot(b[0] - q[0], b[1] - q[1]); if (d > 14f || hypot(b[0] - x, b[1] - y) < 0.5f) continue; if (n == 0 && l === Obstacles.moored && d < 1.5f) continue; if (overlap(q, b)) return true }; return false }
    private fun overlap(q: FloatArray, b: FloatArray): Boolean { fun hit(ax: Float, ay: Float, ah: Float, al: Float, aw: Float, bx: Float, by: Float, bh: Float, bl: Float, bw: Float): Boolean { for (i in -2..2) for (j in -1..1) { val x = bx + cos(bh) * bl * i / 2f - sin(bh) * bw * j - ax; val y = by + sin(bh) * bl * i / 2f + cos(bh) * bw * j - ay; if (abs(x * cos(ah) + y * sin(ah)) < al + 0.2f && abs(-x * sin(ah) + y * cos(ah)) < aw + 0.2f) return true }; return false }
        return hit(q[0], q[1], q[2], 4.1f, 1.28f, b[0], b[1], b[2], b[3], b[4]) || hit(b[0], b[1], b[2], b[3], b[4], q[0], q[1], q[2], 4.1f, 1.28f) }
    private fun order(s: Station.Site, x: Float, y: Float, near: Boolean): List<Int> { val n = Station.berths(s, world).size; val l = (0 until n).toList(); return if (!near) l else l.sortedBy { val q = pose(s, it); hypot(q[0] - x, q[1] - y) } }
    /** ask for a berth now; false until there is an answer */
    fun ready(x: Float, y: Float): Boolean { berths.tick(); if (want0 == Want.NO) { want0 = Want.ASKED; val s = Station.nearest(x, y); atStart = s; berths.want(Station.sites.indexOf(s), order(s, x, y, false), { taken(s, it, x, y) }) { b -> nth = b?.n ?: 0; at = pose(s, nth); want0 = Want.HERE } }; return want0 == Want.HERE }
    /** the start was given up: the berth is anybody's again */ fun unask() { if (want0 != Want.NO) { want0 = Want.NO; atStart = null; berths.drop() } }
    /** your shift begins at the nearer station, the launch in the berth that was given to it */
    fun start(x: Float, y: Float): JobRules.Start { val s = atStart ?: Station.nearest(x, y); if (want0 != Want.HERE) { nth = 0; at = pose(s, 0) }; want0 = Want.NO; atStart = s; return JobRules.Start(at[0], at[1], at[2], s.name) }
    fun begin(ctx: Context) { val keepAt = at.copyOf(); val s = atStart; SceneRun.newDay(); Duty.newDay(); Briefing.newDay(); reset(); at = keepAt; s?.let { site = it; tie(it, false); freshAt = it }; atStart = null; Station.keep = load(ctx) }
    /** a shift that begins aboard a colleague's launch */
    fun afloat(ctx: Context) { SceneRun.newDay(); Duty.newDay(); Briefing.newDay(); reset(); atStart = null; Station.keep = load(ctx) }
    fun stop() { reset(); life?.drop(); if (atStart == null) berths.drop() }
    private fun reset() { aboard = null; Others.keep("hold", null); told = null; swapped = false; hisLook = ""; dock = Dock.OFF; auto = null; button = ""; hint = ""; mayEnd = false; tap = false; tapEnd = false; late = null; given = false; look = false; waiting = emptyList(); toldOf = null }
    private fun tie(s: Station.Site, back: Boolean) { val q = at; turned = back; dock = Dock.TIED; t = 0f; auto = Pursuit.Auto(q[0], q[1], q[2] + (if (back) PI.toFloat() else 0f)) }

    /** somebody taken off their boat; [variant] of the boat catalogue, -1 none: what was seized with them */
    fun take(name: String, cuffed: Boolean, variant: Int, x: Float, y: Float, look: String = "", raid: Int = 0, man: Int = 0) {
        val n = free(hold); if (n < 0) return; val h = Held(name, cuffed, n, raid, man, look); if (aboard == null && waiting.isEmpty()) { if (life?.busy == true) life?.drop(); aboard = h; swapped = false; given = false } else waiting = waiting + h; val s = Station.nearest(x, y)
        Events.post("PORTALO IN STAZIONE", Events.INFO, "${s.name}: ti aspettano al pontile", cooldownMs = 0, life = 4200L)
        if (variant >= 0) { late = s to variant; lateT = 75f }
    }
    // ---- those taken in a robbery (jobs/RaidRun): they sit on my bench, render/RaidScene shows them there until each is fetched
    private var toldOf: Held? = null; @Volatile private var waiting: List<Held> = emptyList()
    /** he is one of those on the bench, and the launch's own scene shows him (render/PoliceScene) */ fun keeps(raid: Int, man: Int) = seen.any { it.raid == raid && it.man == man && it.shown }
    fun bring(id: Int, men: List<Pair<Int, Int>>, looks: List<String>, x: Float, y: Float) { for (i in men.indices) if (hold.none { it.raid == id && it.man == men[i].first }) take(called(men[i].second), true, -1, x, y, looks.getOrElse(i) { "" }, id, men[i].first) }
    private fun called(seed: Int): String { val r = java.util.Random(seed * 31L); repeat(3) { r.nextInt() }; return NAMES[r.nextInt(NAMES.size)] + " " + FAMILY[r.nextInt(FAMILY.size)] }
    private val NAMES = listOf("Marco", "Denis", "Luca", "Alvise", "Kevin", "Ivan", "Sandro", "Matteo", "Nicola", "Fabio"); private val FAMILY = listOf("Vianello", "Scarpa", "Zennaro", "Busetto", "Ballarin", "Rossi", "Bortoluzzi", "Memo", "Penzo", "Gregolin")
    /** a boat that was towed here lies there from now on */
    fun seized(si: Int, model: String, seed: Long) { val v = variantOf?.invoke(model, seed) ?: return; if (v < 0) return; Station.keep = Station.keep.copyOf().also { it[si] = v } }
    /** the catalogue's (the renderer's) */ @Volatile var variantOf: ((String, Long) -> Int)? = null
    /** once a frame; [free]: nothing else holds you (no chase, no stop, no big call) */
    fun tick(dt: Float, boat: Boat, duty: Boolean, free: Boolean, ctx: Context) {
        if (dt <= 0f) return
        tell(); aboard?.let { if (it.look.isNotEmpty()) hisLook = it.look }; val s = Station.nearest(boat.x, boat.y); site = s; val si = Station.sites.indexOf(s); berths.tick()
        // which berth we speak of: the one we lie in; with a prisoner the main one (they come to it); else the nearest nobody has
        if (dock == Dock.OFF && duty && !asking) { val main = pose(s, 0); if (hypot(main[0] - boat.x, main[1] - boat.y) < 90f) { val n = if (aboard != null && !berths.held(si, 0)) 0 else order(s, boat.x, boat.y, true).firstOrNull { !berths.held(si, it) && !taken(s, it, boat.x, boat.y) } ?: 0; if (n != nth || at[0] == 0f) nth = n; at = pose(s, nth) } else { nth = 0; at = main }
            berths.mine?.let { m -> val b = pose(Station.sites[m.site], m.n); if (hypot(b[0] - boat.x, b[1] - boat.y) > 13f) berths.drop() } }
        val u = BooleanArray(2) { berths.holder(it, 0) != 0 }; if (!u.contentEquals(Station.used)) Station.used = u
        val q = if (duty) at else pose(s, 0); val d = hypot(q[0] - boat.x, q[1] - boat.y)
        if (life?.site !== s && d < 170f) { if (life?.busy != true) life = StationLife(s, System.nanoTime()) } else if (life != null && hypot(life!!.site.x - boat.x, life!!.site.y - boat.y) > 240f) { life = null; swapped = false }
        val l = life; val c = cos(s.rot); val n = sin(s.rot); val dx = boat.x - s.x; val dy = boat.y - s.y; ev.clear()
        if (freshAt === s && l != null) { freshAt = null; l.fresh = true }
        l?.update(dt, dx * c + dy * n, -dx * n + dy * c, duty, abs(boat.surge), ev)
        for (e in ev) tell(e, l!!, ctx)
        late?.let { (st, v) -> lateT -= dt; if (lateT <= 0f && hypot(st.x - boat.x, st.y - boat.y) > 90f) { late = null; Station.keep = Station.keep.copyOf().also { it[Station.sites.indexOf(st)] = v }; save(ctx) } }
        if (!duty) { look = false; offDuty(boat, s, q, d); return }
        t += dt; val a = auto
        // the first of them is on his feet: from here on he is the station's to show; the next one when they have come back for him
        aboard?.let { if (swapped && it.raid != 0 && toldOf !== it) { toldOf = it; RaidRun.tows?.leaves(it.raid, it.man) } }
        if (aboard == null && waiting.isNotEmpty() && dock == Dock.TIED && l != null && !l.busy && l.officers.take(2).all { it.shown && it.home }) { aboard = waiting[0]; waiting = waiting.drop(1); swapped = false; given = false }
        // somebody else has moved the boat (an accident, a new start)
        if (dock != Dock.OFF && a != null && dock != Dock.IN && t > 0.2f && hypot(a.x - boat.x, a.y - boat.y) > 6f) { dock = Dock.OFF; auto = null; l?.let { if (it.busy && !given) it.drop() }; berths.drop() }
        val nx = -n; val ny = c; hint = ""; button = ""; mayEnd = false
        when (dock) {
            Dock.OFF -> if (free) {
                val miss = Mooring.missing(q[0], q[1], nx, ny, boat.x, boat.y, boat.heading, boat.surge, "")
                val out = (boat.x - q[0]) * nx + (boat.y - q[1]) * ny; val near = d < 11f && out < Mooring.NEAR_OUT && abs(-(boat.x - q[0]) * ny + (boat.y - q[1]) * nx) < Mooring.NEAR_ALONG
                if (near && miss.isEmpty()) { if (aboard != null && l != null) { if (!tugThere(si)) moor(boat, s, q) else hint = "Aspetta: c'è la pattuglia al pontile" } else { button = "ORMEGGIA"; if (tap) moor(boat, s, q) } }
                else if (near) hint = if (miss.startsWith("Troppo")) "Rallenta" else "Mettiti parallelo" else if (aboard != null && d < 45f) hint = if (tugThere(si)) "Aspetta: c'è la pattuglia al pontile" else "Affianca il pontile"
                // the way there, when nothing else has the map
                aboard?.let { pinT -= dt; if (pinT <= 0f) { pinT = 2f; if (!GameState.wpJob || GameState.wpName == s.name) GameState.jobWaypoint(q[0], q[1], s.name) } }
            }
            Dock.IN -> { val k = (t / time).coerceIn(0f, 1f); val o = FloatArray(3); Mooring.glide(k, from[0], from[1], from[2], q[0], q[1], q[2] + (if (turned) PI.toFloat() else 0f), nx, ny, o); a!!.x = o[0]; a.y = o[1]; a.h = o[2]
                if (k >= 1f) { tie(s, turned); Audio.event(Audio.EV_ROPE, 1f, boat.x, boat.y); if (GameState.wpName == s.name) GameState.clearWaypoint(); Controls.lever = 0f } }
            Dock.TIED -> {
                val w = Mooring.sway(t); a!!.x = q[0] + nx * w[0]; a.y = q[1] + ny * w[0]; a.h = q[2] + (if (turned) PI.toFloat() else 0f) + w[1]
                if (aboard != null && l != null && !l.busy && !given) { if (nth == 0) { if (l.bring(turned, aboard!!.cuffed, SEAT_Y[aboard!!.seat])) given = false } else if (t > 1.2f) { GameState.black = 1f; tell(StationLife.Ev.Ashore, l, ctx); given = false } }       // from another berth: a short black, they have them
                val held = aboard != null || waiting.isNotEmpty()
                if (!held) { button = "RIPARTI"; mayEnd = true } else hint = if (aboard == null) "Tornano a prendere l'altro" else "Il fermato scende"
                if (!held && t > 0.8f && (tap || abs(Controls.lever) > 0.22f)) { dock = Dock.OUT; t = 0f; from = floatArrayOf(q[0], q[1], a.h, 0f); Audio.event(Audio.EV_DEPART, 1f, boat.x, boat.y) }
                else if (tapEnd && mayEnd) { tapEnd = false; GameState.jobRequest = "-" }
            }
            Dock.OUT -> { val o = Mooring.pushOff((t / Mooring.PUSH_S).coerceIn(0f, 1f)); a!!.x = from[0] + nx * o[0]; a.y = from[1] + ny * o[0]; a.h = from[2] + (if (turned) -1f else 1f) * o[1]; if (t > Mooring.PUSH_S) { dock = Dock.OFF; auto = null; at = pose(s, nth) } }
        }
        shoot(dt, l); tap = false; tapEnd = false
    }
    private var asking = false
    /** a patrol with prisoners lies in the station's own berth, or is about to (core/Convoy): it leaves by itself */ private fun tugThere(si: Int): Boolean { val now = com.blazebaal.venice.core.net.Wire.now(); return RaidRun.tows?.jobs?.any { j -> j.ways.any { it.site == si && it.time(now).let { t -> t > it.arrives - 12f && t < it.leaves + 9f } } } == true }
    private fun moor(boat: Boat, s: Station.Site, q: FloatArray) { if (asking) return; asking = true; val n = nth; berths.want(Station.sites.indexOf(s), listOf(n), { false }) { b -> asking = false; if (b == null) Events.post("ORMEGGIO OCCUPATO", Events.WARN, "un collega è arrivato prima: ti do il prossimo libero", cooldownMs = 0) else if (dock == Dock.OFF) alongside(boat, q) } }
    private fun alongside(boat: Boat, q: FloatArray) { turned = cos(boat.heading - q[2]) < 0f; from = floatArrayOf(boat.x, boat.y, boat.heading, boat.surge); time = Mooring.glideTime(boat.x, boat.y, q[0], q[1], boat.surge); dock = Dock.IN; t = 0f; auto = Pursuit.Auto(boat.x, boat.y, boat.heading); Audio.event(Audio.EV_DOCK, 0.7f, boat.x, boat.y) }
    /** in your own boat by the pontoon: the shift can start here */
    private fun offDuty(boat: Boat, s: Station.Site, q: FloatArray, d: Float) {
        dock = Dock.OFF; auto = null; hint = ""; mayEnd = false; button = if (d < 16f && abs(boat.surge) < 2.5f && JobBook.active == null && !GameState.taxiOn) "INIZIA IL TURNO" else ""
        if (tap && button.isNotEmpty()) { GameState.jobRequest = "polizia"; button = "" }; tap = false; tapEnd = false
    }
    private fun tell(e: StationLife.Ev, l: StationLife, ctx: Context) {
        when (e) {
            is StationLife.Ev.Say -> { Events.post(e.text, android.graphics.Color.WHITE, e.who, cooldownMs = 0, life = 2600L + e.text.length * 45L, speech = true); val x = l.site.wx(e.x, e.y); val y = l.site.wy(e.x, e.y); PoliceVoice.say(e.text, PoliceVoice.AGENT, PoliceVoice.CALL) { floatArrayOf(x, y, 2.2f) } }
            StationLife.Ev.Ashore -> { val h = aboard; aboard = null; given = true; PoliceRun.handed(h?.name ?: "", h?.cuffed == true, ctx) }
            StationLife.Ev.Handed -> { given = false }
            is StationLife.Ev.Door -> { val f = l.leaf; Audio.event(Audio.EV_DOCK, if (e.open) 0.25f else 0.45f, l.site.wx(f[0], f[1]), l.site.wy(f[0], f[1])) }
        }
    }
    private fun load(c: Context): IntArray { val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE); return IntArray(Station.sites.size) { p.getInt("police_seized_$it", -1) } }
    private fun save(c: Context) { val e = c.getSharedPreferences("venice", Context.MODE_PRIVATE).edit(); for (i in Station.keep.indices) e.putInt("police_seized_$i", Station.keep[i]); e.apply() }
}
