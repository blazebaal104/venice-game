// The fisherman's job: the shoals of the open lagoon, real lagoon species (Italian, scientific and Venetian names), one
// fishing session from the wheel to the ice box, and the catch sold at the Rialto fish market. Every number comes from
// assets/jobs/fishing.txt. Pure logic: the HUD draws it, core/FishStage says where the body, the rod and the camera
// are, the renderer draws them, the tests drive it. The physics is in core/FishPhysics.
//
//   FREE     driving. In a shoal and nearly stopped: READY.
//   READY    "Prepara la canna".
//   PREPARE  up from the wheel, to the gear, the rod, the bait, the reel, to the gunwale. A tap hurries it after the first.
//   STANCE   the rod in hand. Hold to charge:
//   CHARGE   the arc fills; sideways aims; letting go casts, a miss-touch of a tenth of a second does nothing.
//   FLIGHT   the bait in the air.        WAIT  the float rides the waves; nibbles.
//   BITE     the float goes down: swipe up in time.     FIGHT  core/FishFight.
//   LAND     the net, the lift, up to the lens.     CARD   keep it or let it go.
//   STOW     into the ice box (or back into the water).     REBAIT  fresh bait, and STANCE again.
//   PACK     the rod down and back to the wheel: FREE.
package com.blazebaal.venice.core

import kotlin.math.*

object FishData {
    class Species(val id: String, val it: String, val sci: String, val ven: String, val minCm: Float, val maxCm: Float,
                  val a: Float, val b: Float, val eurKg: Float, val fight: Float, val shape: String,
                  val hours: List<IntArray>, val months: Set<Int>, /** 1 common .. 4 very rare */ val rarity: Int) {
        var style = FightStyle(2f, 2f, 1f, 0f, 1f, 1f, 14f)
        /** the shortest you may keep (cm, 0: any); never to be kept; something that isn't a fish, and what is said about it */
        var legal = 0f; var guarded = false; var junk = false; var line = ""
        fun grams(cm: Float) = a * cm.pow(b)
        /** 0 the smallest .. 1 the biggest there is */
        fun size(cm: Float) = ((cm - minCm) / max(1f, maxCm - minCm)).coerceIn(0f, 1f)
        /** what it pulls with, at that size */
        fun strength(cm: Float) = fight * (0.62f + 0.55f * size(cm))
        /** how lively it is at this hour and month (0.25 .. 1) */
        fun activity(hour: Int, month: Int): Float {
            val inHours = hours.any { r -> if (r[0] <= r[1]) hour in r[0] until r[1] else hour >= r[0] || hour < r[1] }
            return (if (inHours) 1f else 0.45f) * (if (month in months) 1f else 0.55f)
        }
    }
    class Zone(val id: String, val name: String, val lat: Double, val lon: Double, val rMin: Float, val rMax: Float, val depth: Float,
               val difficulty: Int, val often: Float, val weights: List<Pair<String, Float>>) {
        var x = 0f; var y = 0f
        /** the likeliest first */
        val likely: List<Species> by lazy { weights.sortedByDescending { it.second }.map { sp(it.first) } }
    }
    class Market(val id: String, val name: String, val real: Boolean, val lat: Double, val lon: Double, val days: Set<Int>, val open: Int, val close: Int, val factor: Float) {
        var x = 0f; var y = 0f
        /** open on this weekday (1 Monday .. 7 Sunday) at this hour */
        fun isOpen(dow: Int, hour: Int) = dow in days && hour >= open && hour < close
        val hours get() = if (open == 0 && close == 24) "sempre aperto" else "aperto dalle $open alle $close" + if (days.size == 7) "" else ", ${dayNames(days)}"
    }
    val RARITY = arrayOf("", "Comune", "Non comune", "Raro", "Molto raro")
    val DIFFICULTY = arrayOf("", "Facile", "Media", "Difficile")

    val species = ArrayList<Species>(); val zones = ArrayList<Zone>(); val markets = ArrayList<Market>()
    /** what else hangs on a hook; how often, and what bringing it ashore is worth */
    val junk = ArrayList<Species>(); var junkOften = 0f; var junkEur = 2f
    var fine = 60f; var checks = 0.5f; var baitCost = 0.35f; var iceCost = 0.6f; var trophyOften = 0.03f; var trophyK = 1.5f
    var pay = 3f; var each = 3f
    var hold = floatArrayOf(12f); var ice = floatArrayOf(1f); var bite = floatArrayOf(1f); var line = floatArrayOf(1f)
    var reel = floatArrayOf(2.2f); var cast = floatArrayOf(18f); var finder = floatArrayOf(1f)
    var sweet0 = 0.8f; var sweet1 = 0.93f; var fillS = 1.5f
    var stillV = 0.83f; var marketR = 30f
    var loaded = false; private set

    fun parse(text: String, lat0: Double, lon0: Double) {
        species.clear(); zones.clear(); markets.clear(); junk.clear(); val legal = HashMap<String, Float>(); val guarded = HashSet<String>()
        fun fl(p: List<String>) = FloatArray(p.size - 1) { p[it + 1].trim().toFloat() }
        val fights = HashMap<String, FightStyle>()
        for (raw in text.lineSequence()) {
            val ln = raw.trim(); if (ln.isEmpty() || ln.startsWith("#")) continue
            val p = ln.split("|"); fun f(i: Int) = p[i].trim().toFloat()
            when (p[0]) {
                "pay" -> { pay = f(1); each = f(2) }
                "hold" -> hold = fl(p); "ice" -> ice = fl(p); "bite" -> bite = fl(p); "line" -> line = fl(p)
                "reel" -> reel = fl(p); "cast" -> cast = fl(p); "finder" -> finder = fl(p)
                "sweet" -> { sweet0 = f(1); sweet1 = f(2); fillS = f(3) }
                "legal" -> for (q in p[1].split(",")) { val v = q.split(":"); legal[v[0].trim()] = v[1].trim().toFloat() }
                "protected" -> for (q in p[1].split(",")) guarded.add(q.trim())
                "fine" -> { fine = f(1); checks = f(2) }; "cost" -> { baitCost = f(1); iceCost = f(2) }; "trophy" -> { trophyOften = f(1); trophyK = f(2) }; "junk" -> { junkOften = f(1); junkEur = f(2) }
                "rubbish" -> { val cm = f(3); junk.add(Species(p[1], p[2], "", "", cm, cm, f(4) * 1000f / cm, 1f, 0f, 0.18f, "junk", listOf(intArrayOf(0, 24)), (1..12).toSet(), 1).also { it.junk = true; it.line = p[5]; it.style = FightStyle(0.2f, 0.4f, 3f, 0f, 0f, 0.4f, 9f) }) }
                "still" -> { stillV = f(1) / 3.6f; marketR = f(2) }
                "market" -> markets.add(Market(p[1], p[2], p[3] == "real", p[4].toDouble(), p[5].toDouble(), p[6].split(",").map { it.trim().toInt() }.toSet(), p[7].toInt(), p[8].toInt(), f(9)))
                "zone" -> zones.add(Zone(p[1], p[2], p[3].toDouble(), p[4].toDouble(), f(5), f(6), f(7), p[8].toInt(), f(9), p[10].split(",").map { val q = it.split(":"); q[0].trim() to q[1].trim().toFloat() }))
                "species" -> species.add(Species(p[1], p[2], p[3], p[4], f(5), f(6), f(7), f(8), f(9), f(10), p[11],
                    p[15].split(",").map { r -> r.split("-").map { it.trim().toInt() }.toIntArray() }, p[16].split(",").map { it.trim().toInt() }.toSet(), p[17].toInt()))
                "fight" -> fights[p[1]] = FightStyle(f(2), f(3), f(4), f(5), f(6), f(7), f(8))
            }
        }
        for (s in species) { fights[s.id]?.let { s.style = it }; s.legal = legal[s.id] ?: 0f; s.guarded = s.id in guarded }
        for (z in zones) { val q = Places.project(z.lat, z.lon, lat0, lon0); z.x = q[0]; z.y = q[1] }
        for (m in markets) { val q = Places.project(m.lat, m.lon, lat0, lon0); m.x = q[0]; m.y = q[1] }
        loaded = true
    }
    fun sp(id: String) = species.firstOrNull { it.id == id } ?: junk.first { it.id == id }
    /** what a kind fetches today against its usual price: the market's mood, the same all day and for everybody (0.82 .. 1.2) */
    fun today(sp: Species, day: Long): Float { val h = (sp.id.hashCode() * 31L + day * 7919L).let { it xor (it ushr 13) } * 0x9E3779B97F4A7C15uL.toLong(); return 0.82f + 0.38f * ((h ushr 40) and 0xFFFF) / 65535f }
    fun marketAt(x: Float, y: Float) = markets.firstOrNull { sqrt((it.x - x) * (it.x - x) + (it.y - y) * (it.y - y)) < marketR }
    fun lv(a: FloatArray, level: Int) = a[level.coerceIn(0, a.size - 1)]
    fun dayNames(d: Set<Int>): String {
        val n = arrayOf("", "lunedì", "martedì", "mercoledì", "giovedì", "venerdì", "sabato", "domenica")
        val s = d.sorted()
        return if (s.size >= 2 && s.last() - s.first() == s.size - 1) "da ${n[s.first()]} a ${n[s.last()]}" else s.joinToString(", ") { n[it] }
    }
}

/** what the float does when a fish takes the bait, to be read without a word: [pull] 0..1 how far under, [drag] how fast it is led away (m/s) */
enum class BiteStyle { NIBBLE, DRAG, YANK;
    fun pull(t: Float): Float = when (this) {
        // tug, tug, tug, and then under
        NIBBLE -> if (t < 0.95f) 0.42f * max(0f, sin(t * 19.8f)).pow(2) else min(1f, 0.35f + (t - 0.95f) * 2.6f)
        DRAG -> min(0.85f, 0.10f + t * 0.75f)
        YANK -> min(1f, t * 9f) }
    fun drag(t: Float): Float = when (this) { NIBBLE -> 0f; DRAG -> 0.75f * min(1f, t * 2f); YANK -> if (t < 0.35f) 1.4f else 0.35f }
    companion object { fun of(s: FishData.Species, cm: Float): BiteStyle = if (s.junk || s.shape == "eel" || s.shape == "flat" || s.shape == "cuttle") DRAG else if (cm < 20f || s.shape == "crab" || s.shape == "mantis") NIBBLE else YANK }
}

class Fishing(seed: Long = System.nanoTime()) {
    enum class Phase { FREE, READY, PREPARE, STANCE, CHARGE, FLIGHT, WAIT, BITE, FIGHT, LAND, CARD, STOW, REBAIT, PACK }
    /** one fish caught: what, how big, when (ms, for the freshness), the ground, and how cleanly it was taken (1..5) */
    class Catch(val sp: FishData.Species, val cm: Float, val kg: Float, val at: Long, val zone: String, val quality: Int = 3) {
        /** ms spent with the game closed: they don't count for the freshness (Fishing.seen) */
        var closed = 0L
        /** too short, or a kind that must go back: nobody buys it, and it is fined if they look */
        val banned get() = !sp.junk && (sp.guarded || cm < sp.legal - 0.05f)
        /** among the biggest there are */
        val trophy get() = !sp.junk && sp.size(cm) >= 0.93f
        /** 1 just caught .. 0 spoilt: on ice it keeps "freschissimo" for [iceH] hours, then fades over as long again */
        fun fresh(now: Long, iceH: Float): Float {
            val h = (now - at - closed) / 3_600_000f
            return if (h <= iceH) 1f else (1f - (h - iceH) / max(0.5f, iceH)).coerceIn(0f, 1f)
        }
        fun value(now: Long, iceH: Float, factor: Float) = if (sp.junk || banned) 0f else (if (trophy) FishData.trophyK else 1f) * FishData.today(sp, now / 86_400_000L) * (FishData.each * sp.rarity + kg * sp.eurKg * FishData.pay) * (0.85f + 0.05f * quality) * factor * (0.35f + 0.65f * fresh(now, iceH))
        val place get() = FishData.zones.firstOrNull { it.id == zone }?.name ?: "Laguna di Venezia"
    }
    sealed class Ev {
        class Info(val text: String, val good: Boolean = true) : Ev()
        class Landed(val c: Catch, val record: Boolean, val first: Boolean) : Ev()
        class Lost(val why: String) : Ev()
        class Moved(val name: String) : Ev()
        class Sold(val eur: Float, val n: Int, val market: String, /** bait and ice, already taken off */ val spent: Float = 0f) : Ev()
        /** the coast guard looked into the boxes: [n] fish that shouldn't have been there */
        class Fined(val eur: Float, val n: Int) : Ev()
        /** rubbish taken out of the lagoon */
        class Ashore(val name: String, val eur: Float) : Ev()
        class Cue(val kind: What) : Ev()
    }
    /** what is heard and felt */
    enum class What { WHIP, PERFECT, PLOP, NIBBLE, BITE, STRIKE, SNAP, UNHOOK, SPLASH, NET, GRIP, BAIL, ICE, RELEASE }

    private val rnd = java.util.Random(seed)
    val zones = FishZones(rnd)
    /** the nets and the traps (core/SetGear) */
    val gear = SetGear()
    /** the net and the fish in it, while the fish is landed (core/Landing); which boat it is done from */
    val landing = Landing(rnd); var deckId = "starter"; private var aboard = false; /** how big the last splash was (0..1) */ var splashK = 0.5f; private set
    val fight = FishFight(rnd); val cast = Cast(); val float = FloatRide()
    @Volatile var phase = Phase.FREE; private set
    /** seconds into the phase (PREPARE, REBAIT, LAND, STOW and PACK follow FishStage's timeline, hurried by a tap) */
    var t = 0f; private set
    private var hurry = false
    /** the work's own clock; your body, the rod and the camera go by it (render/FishingScene) */ val pace = SceneClock(2.6f)
    var zone: FishZones.Shoal? = null; private set
    // gear (levels 0..5 of the ladders)
    var baitLv = 0; var gearLv = 0; var holdLv = 0; var finderLv = 0
    /** the arc 0..1, and where the cast is aimed against straight out from the side (rad, + to the left) */
    var power = 0f; private set
    private var up = true
    var aim = 0f
    var perfect = false; private set
    /** which side of the boat is fished: +1 port, -1 starboard; and the rod's tip in the world (the caller keeps it) */
    var side = 1f; var tipX = 0f; var tipY = 0f; var tipZ = 2.4f
    var floatX = 0f; private set; var floatY = 0f; private set
    private var baseX = 0f; private var baseY = 0f; private var castDir = 0f
    private var waitLeft = 0f; private var nibbleT = 0f; private var gaze = 0f
    var biteLeft = 0f; private set
    /** the last strike: 0 just in time .. 1 at once */
    private var strikeK = 0f
    var hooked: FishData.Species? = null; private set
    var hookedCm = 0f; private set
    var current: Catch? = null; private set
    var kept = true; private set
    /** the rod lies in the boat (you needed both hands for the fish): it is picked up again before the next bait */
    var rodDown = false; private set
    @Volatile var reeling = false
    /** the rod to the left (+1) .. right (-1) as the thumb holds it, and as it is by now */
    @Volatile var rodWant = 0f
    var rod = 0f; private set
    private var lastHour = 12; private var lastMonth = 6
    /** the lines out of the shoal: how often the preparation has been seen, so the first is never cut short */
    var prepared = 0; private set

    // ---- the ice boxes; records and the log (the caller saves them)
    val hold = ArrayList<Catch>()
    val best = HashMap<String, Float>()      // species id -> longest cm
    val count = HashMap<String, Int>()       // species id -> how many landed
    var landed = 0; var lost = 0; var earned = 0f
    /** the heaviest of each kind (kg) and the ground it came from; what this trip has cost; rubbish taken out, fish let go that had to */
    val heavy = HashMap<String, Float>(); val where = HashMap<String, String>(); var spent = 0f; var cleaned = 0; var freed = 0
    /** how willing they are in this water (the tide on the move, the weather): 0.6 .. 1.3, from the caller */
    var mood = 1f

    /** when the game last looked at the ice: the fish only ages while you play. Every frame; after a gap (the game was closed, or in the
     *  background) the time in between is taken off again. A clock put back counts the same way */
    var seenAt = 0L; private set
    fun seen(now: Long) { val gap = now - seenAt; if (seenAt > 0L && (gap > AWAY_MS || gap < 0L)) for (i in hold.indices) hold.getOrNull(i)?.let { it.closed += gap }; seenAt = now }

    val holdKg: Float get() { var k = 0f; for (i in hold.indices) k += hold.getOrNull(i)?.kg ?: 0f; return k }
    val holdCap get() = FishData.lv(FishData.hold, holdLv)
    val iceH get() = FishData.lv(FishData.ice, holdLv)
    val lineMax get() = FishData.lv(FishData.line, gearLv)
    val reach get() = FishData.lv(FishData.cast, gearLv)
    val upgrades get() = baitLv + gearLv + holdLv + finderLv
    /** away from the wheel: the boat lies still and every driving control is gone */
    val away get() = phase > Phase.READY
    val learning get() = landed == 0

    private fun go(p: Phase) { phase = p; t = 0f; hurry = false }

    /** each frame: the boat's position, heading, speed (m/s), the clock (hour, month 1..12), the waves (time, height) */
    fun update(dt: Float, x: Float, y: Float, h: Float, v: Float, hour: Int, month: Int, ev: MutableList<Ev>, waveT: Float = 0f, waveAmp: Float = 0f) {
        lastHour = hour; lastMonth = month
        val was = t
        val sec = pace.tick(dt, hurry); t += if (phase == Phase.PREPARE || phase == Phase.REBAIT || phase == Phase.STOW || phase == Phase.PACK) sec else dt
        if (zones.update(dt, x, y)) zones.list.lastOrNull()?.let { ev.add(Ev.Moved(it.ground.name)) }
        val here = zones.at(x, y)
        if (!away) {
            zone = here
            phase = if (here != null && abs(v) < FishData.stillV) Phase.READY else Phase.FREE
            return
        }
        rod += (rodWant - rod) * min(1f, dt * 6f)
        val out = h + side * PI.toFloat() / 2f
        // the hands' small noises, at FishStage's moments
        fun at(s: Float, w: What) { if (was < s && t >= s) ev.add(Ev.Cue(w)) }
        when (phase) {
            Phase.PREPARE -> { at(3.7f, What.GRIP); at(9.5f, What.BAIL) }
            Phase.REBAIT -> { if (rodDown) at(1.65f, What.GRIP); at(2.65f + (if (rodDown) FishStage.PICK_S else 0f), What.BAIL) }
            Phase.WAIT -> if (castT < RodTrack.WIND && castT + dt >= RodTrack.WIND) ev.add(Ev.Cue(What.BAIL))
            Phase.CHARGE -> castT = RodTrack.windUp(t)
            Phase.STOW -> if (kept) at(2.75f, What.ICE) else at(1.62f, What.RELEASE)
            else -> {}
        }
        when (phase) {
            Phase.CHARGE -> {
                // the arc fills the natural way, weak to strong, and slides back if it is held past the end
                power += (if (up) 1f else -0.6f) * dt / FishData.fillS
                if (power >= 1f) { power = 1f; up = false } else if (power <= 0.35f && !up) up = true
            }
            Phase.FLIGHT -> { castT = RodTrack.WHIP - whipS + t; if (t >= whipS) {
                if (!thrown) { thrown = true; cast.start(tipX, tipY, tipZ, baseX, baseY) }
                if (cast.update(dt)) {
                    floatX = baseX; floatY = baseY; float.reset(); ev.add(Ev.Cue(What.PLOP)); go(Phase.WAIT)
                    waitLeft = nextWait(hour, month) * (if (perfect) 0.72f else 1f); nibbleT = 1.5f + rnd.nextFloat() * 2f
                } else { floatX = cast.p[0]; floatY = cast.p[1] }
            } }
            Phase.WAIT -> run {
                drift(dt, waveT)
                if (castT < RodTrack.END) {
                    // the bail shut, the slack wound in: the float comes a little nearer. A tap leaves the rest of it out
                    castT += dt
                    if (castT > RodTrack.WIND && castT < RodTrack.WOUND) { val dx = tipX - floatX; val dy = tipY - floatY; val d = sqrt(dx * dx + dy * dy); if (d > 6f) { val k = WOUND_IN * dt * sin(PI.toFloat() * (castT - RodTrack.WIND) / (RodTrack.WOUND - RodTrack.WIND)) / d; floatX += dx * k; floatY += dy * k } }
                    waitLeft = max(waitLeft - dt, 1.6f); nibbleT = max(nibbleT, 0.8f); return@run
                }
                waitLeft -= dt; nibbleT -= dt
                if (waitLeft <= 0f) bite(ev, hour, month)
                else if (nibbleT <= 0f && waitLeft < 5.5f) { nibbleT = 0.5f + rnd.nextFloat() * 1.6f; float.peck(0.35f + 0.35f * rnd.nextFloat()); gaze = 0.8f; ev.add(Ev.Cue(What.NIBBLE)) }
                gaze = max(0f, gaze - dt)
            }
            Phase.BITE -> {
                biteLeft -= dt
                if (biteLeft <= 0f) { hooked = null; go(Phase.WAIT); waitLeft = nextWait(hour, month) * 0.8f; nibbleT = 2f; lost++; ev.add(Ev.Lost("Troppo tardi: il pesce ha lasciato l'esca")) }
            }
            Phase.FIGHT -> fightTick(dt, out, ev)
            Phase.PREPARE -> if (t >= FishStage.PREPARE_S) { prepared++; spent += FishData.baitCost; go(Phase.STANCE) }
            Phase.LAND -> {
                landing.update(dt, 0f)
                if (landing.splash > 0f) { splashK = landing.splash; ev.add(Ev.Cue(What.SPLASH)) }
                if (landing.step == Landing.Step.RAISE && landing.t - dt <= 0f) ev.add(Ev.Cue(What.NET))
                when (landing.taken()) {
                    Landing.Out.ABOARD -> aboard = true
                    // it got away from the net, still on the hook: out it goes again, with a little breath back
                    Landing.Out.AWAY -> { landing.abort(); fight.again(5.5f + 2f * rnd.nextFloat(), 0.16f + 0.10f * rnd.nextFloat()); ev.add(Ev.Info("È scappato dal guadino! Riportalo sotto", false)); go(Phase.FIGHT) }
                    Landing.Out.OFF -> { landing.abort(); lose("Il guadino l'ha urtato: si è slamato. Mettilo sotto il pesce, poi alza", What.UNHOOK, ev) }
                    Landing.Out.NONE -> if (aboard && landing.step == Landing.Step.DONE) card(ev)
                }
            }
            Phase.STOW -> if (t >= (if (kept) FishStage.ICE_S else FishStage.STOW_S)) { current = null; go(Phase.REBAIT) }
            Phase.REBAIT -> if (t >= FishStage.REBAIT_S + (if (rodDown) FishStage.PICK_S else 0f)) { rodDown = false; spent += FishData.baitCost; go(Phase.STANCE) }
            Phase.PACK -> if (t >= FishStage.PACK_S) { go(Phase.FREE); zone = here }
            else -> {}
        }
        if (phase == Phase.WAIT || phase == Phase.BITE) float.update(dt, floatX, floatY, waveT, waveAmp, if (phase == Phase.BITE) biteStyle.pull(t) * 0.62f else 0f)
        if (phase == Phase.BITE) biteStyle.drag(t).let { v -> if (v > 0f) { val a = castDir + 0.9f * sin(baseX); floatX += cos(a) * v * dt; floatY += sin(a) * v * dt } }
    }
    private var thrown = false
    /** where the cast's recording is (s); how long after the finger let go the line does: the arm first gets back and round, at its own pace */
    var castT = RodTrack.END; private set; var whipS = 0.5f; private set
    /** the float goes a little with the wind and the tide, held by its line */
    private fun drift(dt: Float, time: Float) { floatX += (0.03f * sin(time * 0.21f) + 0.012f) * dt; floatY += 0.03f * cos(time * 0.17f) * dt }

    private fun bite(ev: MutableList<Ev>, hour: Int, month: Int) {
        val z = zone ?: return
        // now and then it is no fish at all (never among your first)
        val rubbish = landed > 2 && FishData.junk.isNotEmpty() && rnd.nextFloat() < FishData.junkOften
        val s = if (rubbish) FishData.junk[rnd.nextInt(FishData.junk.size)] else pick(z.ground, hour, month); hooked = s
        // most fish are small, a few big; the far, perfect casts and a rich ground find the bigger ones
        val u = rnd.nextFloat().let { it * it }
        val d = sqrt((floatX - tipX) * (floatX - tipX) + (floatY - tipY) * (floatY - tipY))
        val luck = 0.10f * (d / FishData.cast.last()).coerceIn(0f, 1f) + (if (perfect) 0.06f else 0f) + 0.008f * baitLv + 0.03f * (z.ground.difficulty - 1)
        hookedCm = s.minCm + (s.maxCm - s.minCm) * (if (!rubbish && landed > 5 && rnd.nextFloat() < FishData.trophyOften) 0.94f + 0.06f * rnd.nextFloat() else (0.02f + 0.86f * u + luck * (0.25f + 0.9f * u)).coerceIn(0f, 0.91f))
        biteLeft = FishData.lv(FishData.bite, gearLv) * (1.08f - 0.08f * z.ground.difficulty) * (if (learning) 1.8f else 1f)
        biteAll = biteLeft; biteStyle = BiteStyle.of(s, hookedCm)
        go(Phase.BITE); float.peck(2.4f); ev.add(Ev.Cue(What.BITE))
    }
    private var biteAll = 1f
    /** how this one takes the bait: small and shy, slow and heavy, or all at once */
    @Volatile var biteStyle = BiteStyle.YANK; private set
    private var gaugeOver = 0f; private var fightT = 0f

    private fun fightTick(dt: Float, out: Float, ev: MutableList<Ev>) {
        val s = hooked ?: return
        fight.update(dt, reeling, FishData.lv(FishData.reel, gearLv), rod)
        fightT += dt; if (fight.gauge > 0.85f || fight.slackT > 0.6f) gaugeOver += dt
        val a = castDir + fight.ang
        floatX = tipX + cos(a) * fight.dist; floatY = tipY + sin(a) * fight.dist
        if (fight.splash > 0f) { splashK = fight.splash; ev.add(Ev.Cue(What.SPLASH)) }
        when (fight.end) {
            FishFight.End.LANDED -> { go(Phase.LAND); aboard = false; rodDown = true; reeling = false; val d = FishDeck.of(deckId); val e = FishDeck.side(deckId)
                landing.place(e[0], e[1], e[2], d.floor, d.sx, d.sy * side); landing.rest[0] = d.net[0]; landing.rest[1] = d.net[1] * side; landing.rest[2] = d.net[2] + 0.02f
                landing.start(hookedCm, max(1f, s.grams(hookedCm)) / 1000f, Landing.girth(s.shape), s.strength(hookedCm), learning) }
            FishFight.End.SNAPPED -> lose("Lenza spezzata! Molla quando la tensione va sul rosso", What.SNAP, ev)
            FishFight.End.UNHOOKED -> lose("Lenza lenta: il pesce si è slamato. Recupera quando non tira", What.UNHOOK, ev)
            else -> {}
        }
    }
    private fun lose(why: String, what: What, ev: MutableList<Ev>) {
        lost++; hooked = null; reeling = false; ev.add(Ev.Cue(what)); ev.add(Ev.Lost(why)); go(Phase.REBAIT)
        // a fight wakes the shoal: now and then it costs a fish even if lost
        if (rnd.nextFloat() < 0.5f) spend()
    }
    private fun spend() { zone?.let { zones.take(it) } }
    private fun card(ev: MutableList<Ev>) {
        val s = hooked ?: run { go(Phase.REBAIT); return }
        val cm = (hookedCm * 10f).roundToInt() / 10f; val kg = max(1f, s.grams(hookedCm)).roundToInt() / 1000f
        // how cleanly: a prompt strike, and the needle kept where it belongs
        val clean = 1f - (gaugeOver / max(3f, fightT) * 2.2f).coerceIn(0f, 1f)
        val q = (1f + 2.6f * clean + 1.0f * strikeK + (if (perfect) 0.6f else 0f)).roundToInt().coerceIn(1, 5)
        val c = Catch(s, cm, kg, System.currentTimeMillis(), zone?.ground?.id ?: "", q)
        if (s.junk) { current = c; hooked = null; go(Phase.CARD); ev.add(Ev.Landed(c, false, false)); return }
        if ((heavy[s.id] ?: 0f) < c.kg) { heavy[s.id] = c.kg; where[s.id] = c.zone }
        val old = best[s.id]; val record = old == null || old < c.cm
        if (record) best[s.id] = c.cm
        count[s.id] = (count[s.id] ?: 0) + 1; landed++
        current = c; hooked = null; go(Phase.CARD); spend()
        ev.add(Ev.Landed(c, record && old != null, old == null))
    }

    // ---- what the player does
    fun prepare(ev: MutableList<Ev>): Boolean {
        if (phase != Phase.READY) return false
        if (holdKg >= holdCap - 0.05f) { ev.add(Ev.Info("Ghiacciaia piena: vendi il pescato al mercato", false)); return false }
        aim = 0f; rodDown = false; go(Phase.PREPARE); return true
    }
    /** a tap while the body moves: it hurries, once the whole of it has been seen */
    fun hasten() { if (phase == Phase.WAIT && castT < RodTrack.END) { castT = RodTrack.END; return }; if (phase == Phase.REBAIT || phase == Phase.STOW || phase == Phase.PACK || phase == Phase.PREPARE && prepared > 0) hurry = true }
    val canHasten get() = !hurry && (phase == Phase.PREPARE && prepared > 0)
    fun charge() { if (phase == Phase.STANCE) { power = 0f; up = true; perfect = false; go(Phase.CHARGE) } }
    /** let go: away it flies ([h] the boat's heading) */
    fun release(h: Float, ev: MutableList<Ev>) {
        if (phase != Phase.CHARGE) return
        if (power < 0.10f) { go(Phase.STANCE); return }          // a touch, not a cast
        perfect = power >= FishData.sweet0 && power <= FishData.sweet1
        val k = if (perfect) 1f else if (power > FishData.sweet1) 0.80f else 0.22f + 0.72f * power / FishData.sweet0
        val d = reach * k * (0.97f + 0.06f * rnd.nextFloat())
        castDir = h + side * PI.toFloat() / 2f + aim.coerceIn(-AIM, AIM) + (rnd.nextFloat() - 0.5f) * (if (perfect) 0.01f else 0.09f)
        baseX = tipX + cos(castDir) * d; baseY = tipY + sin(castDir) * d; floatX = tipX; floatY = tipY; thrown = false
        whipS = RodTrack.WHIP - RodTrack.windUp(t); go(Phase.FLIGHT); ev.add(Ev.Cue(What.WHIP)); if (perfect) ev.add(Ev.Cue(What.PERFECT))
    }
    /** the swipe up: in time it hooks the fish; too soon it only frightens them */
    fun strike(ev: MutableList<Ev>) {
        when (phase) {
            Phase.BITE -> {
                strikeK = (biteLeft / max(0.1f, biteAll)).coerceIn(0f, 1f); val s = hooked ?: return
                val d = sqrt((floatX - tipX) * (floatX - tipX) + (floatY - tipY) * (floatY - tipY))
                castDir = atan2(floatY - tipY, floatX - tipX); rodWant = 0f; gaugeOver = 0f; fightT = 0f; reeling = false
                fight.start(max(5f, d), 0f, s.strength(hookedCm), s.style, lineMax, zone?.ground?.depth ?: 3f, 0.75f + 0.55f * strikeK, learning)
                go(Phase.FIGHT); ev.add(Ev.Cue(What.STRIKE))
            }
            Phase.WAIT -> if (gaze > 0f) { gaze = 0f; float.peck(-1.2f); waitLeft += 3f; ev.add(Ev.Info("Troppo presto! Aspetta che affondi", false)) }
            else -> {}
        }
    }
    /** wind the bait in for another cast */
    fun retrieve() { if (phase == Phase.WAIT) go(Phase.STANCE) }
    /** "Smetti di pescare": the rod down, back to the wheel. A fish on the line is let off first */
    fun stop(ev: MutableList<Ev>) {
        if (phase == Phase.READY || phase == Phase.FREE || phase == Phase.PACK || phase == Phase.LAND || phase == Phase.CARD || phase == Phase.STOW) return
        if (phase == Phase.FIGHT) { lost++; ev.add(Ev.Lost("Hai lasciato andare il pesce")) }
        hooked = null; reeling = false; go(Phase.PACK)
    }
    /** the shift is over, whatever was going on: nothing half done is kept, a fish on its card goes on ice if it fits */
    fun abort() { current?.let { if (holdKg + it.kg <= holdCap) hold.add(it) }; current = null; hooked = null; reeling = false; landing.abort(); go(Phase.FREE); zone = null; zones.close(); gear.abort() }

    /** the card's buttons: keep it (if there is room) or let it go */
    val fits get() = current?.let { it.sp.junk || holdKg + it.kg <= holdCap } ?: false
    fun keep(ev: MutableList<Ev>): Boolean {
        val c = current ?: return false
        if (phase != Phase.CARD) return false
        if (!fits) { ev.add(Ev.Info("Ghiacciaia piena: liberalo o vendi il pescato", false)); return false }
        if (c.sp.junk) { cleaned++; earned += FishData.junkEur; kept = true; go(Phase.STOW); ev.add(Ev.Ashore(c.sp.it, FishData.junkEur)); return true }
        hold.add(c); spent += c.kg * FishData.iceCost; kept = true; go(Phase.STOW); return true
    }
    /** what the net or a trap brought up and you keep: on ice and in the diary */
    fun stock(l: List<Catch>) { for (c in l) { val id = c.sp.id; hold.add(c); spent += c.kg * FishData.iceCost; count[id] = (count[id] ?: 0) + 1; if ((best[id] ?: 0f) < c.cm) best[id] = c.cm; if ((heavy[id] ?: 0f) < c.kg) { heavy[id] = c.kg; where[id] = c.zone } } }
    fun rubbish(n: Int) { cleaned += n; earned += n * FishData.junkEur }
    fun letGo() { if (phase == Phase.CARD) { if (current?.banned == true) freed++; kept = false; go(Phase.STOW) } }

    /** what each fish in the boxes fetches here and now */
    fun price(c: Catch, m: FishData.Market, now: Long) = c.value(now, iceH, m.factor) * (1f + BONUS * upgrades)
    /** the hold as it goes over the scale: what the receipt says, and exactly what [sell] pays */
    fun weigh(m: FishData.Market, now: Long) = MarketVisit.weighOut(hold.filter { !it.banned }) { price(it, m, now) }
    /** fish aboard that nobody may sell */
    val bannedAboard get() = hold.count { it.banned }
    /** you are at the market with some of those: now and then somebody in uniform looks. They are gone either way */
    fun inspect(ev: MutableList<Ev>): Float { val n = bannedAboard; if (n == 0) return 0f; hold.removeAll { it.banned }; if (rnd.nextFloat() >= FishData.checks) { ev.add(Ev.Info(if (n == 1) "Un pesce fuori regola: al banco non lo vogliono" else "$n pesci fuori regola: al banco non li vogliono", false)); return 0f }; val e = FishData.fine * n; ev.add(Ev.Fined(e, n)); return e }
    /** the ice boxes are getting full: time for the market */
    val nearlyFull get() = holdKg >= holdCap * 0.8f
    /** the boat is lost under you (sunk, or put somewhere else): what you had on ice stays, the shoals stay, you are at the wheel */
    fun drop() { if (!away) return; landing.abort(); current?.let { if (holdKg + it.kg <= holdCap) hold.add(it) }; current = null; hooked = null; reeling = false; rodDown = false; go(Phase.FREE) }
    /** at a market's dock, open: everything on ice sold, at its freshness. Returns the euros (0 = nothing sold) */
    fun sell(m: FishData.Market, dow: Int, hour: Int, now: Long, ev: MutableList<Ev>): Float {
        if (!m.isOpen(dow, hour)) { ev.add(Ev.Info("${m.name} chiuso: ${m.hours}", false)); return 0f }
        if (hold.isEmpty()) { ev.add(Ev.Info("Non hai pesce da vendere", false)); return 0f }
        val gross = MarketVisit.sum(weigh(m, now)); val cost = min(spent, gross * 0.5f); val eur = gross - cost; val n = hold.size; spent = 0f
        hold.clear(); earned += eur
        ev.add(Ev.Sold(eur, n, m.name, cost))
        return eur
    }

    /** the species that bites, from the ground's mix weighted by how lively each one is now */
    fun pick(z: FishData.Zone, hour: Int, month: Int): FishData.Species {
        val ws = z.weights.map { (id, w) -> val s = FishData.sp(id); s to w * s.activity(hour, month) }
        var r = rnd.nextFloat() * ws.sumOf { it.second.toDouble() }.toFloat()
        for ((s, w) in ws) { r -= w; if (r <= 0f) return s }
        return ws.last().first
    }
    /** seconds to a bite: sooner on a lively ground, with better bait, with the finder; long where nobody is left */
    fun nextWait(hour: Int, month: Int): Float {
        val s = zone ?: return 15f; val z = s.ground
        val life = z.weights.sumOf { (id, w) -> (w * FishData.sp(id).activity(hour, month)).toDouble() }.toFloat() / max(1f, z.weights.sumOf { it.second.toDouble() }.toFloat())
        val k = (1f - 0.08f * baitLv) * FishData.lv(FishData.finder, finderLv)
        return (4.5f + 6f * (1f - life)) * (0.7f + 0.6f * rnd.nextFloat()) * k * (if (s.leaving) 3f else 1f) / mood.coerceIn(0.6f, 1.3f) + 1.2f
    }

    /** the save: records, log, hold (as text, one item a line) */
    fun saveText(): String = buildString {
        append("n|$landed|$lost|$earned\n"); append("p|$prepared\n"); append("x|$spent|$cleaned|$freed\n"); for ((k, v) in heavy) append("k|$k|$v|${where[k] ?: ""}\n")
        for ((k, v) in best) append("b|$k|$v\n")
        for ((k, v) in count) append("c|$k|$v\n")
        for (c in hold) append("h|${c.sp.id}|${c.cm}|${c.kg}|${c.at}|${c.zone}|${c.quality}|${c.closed}\n")
        append("t|$seenAt\n")
        append(gear.saveText())
    }
    /** also reads the saves from before the job was rebuilt (no "p", no quality) */
    fun loadText(t: String) {
        best.clear(); count.clear(); hold.clear(); heavy.clear(); where.clear(); gear.set.clear(); seenAt = 0L
        for (ln in t.lineSequence()) {
            val p = ln.split("|"); if (p.size < 2) continue
            try { when (p[0]) {
                "n" -> { landed = p[1].toInt(); lost = p[2].toInt(); earned = p[3].toFloat() }
                "p" -> prepared = p[1].toInt()
                "x" -> { spent = p[1].toFloat(); cleaned = p[2].toInt(); freed = p[3].toInt() }
                "k" -> { heavy[p[1]] = p[2].toFloat(); where[p[1]] = p.getOrNull(3) ?: "" }
                "t" -> seenAt = p[1].toLong()
                "g" -> gear.load(ln)
                "b" -> best[p[1]] = p[2].toFloat()
                "c" -> count[p[1]] = p[2].toInt()
                "h" -> FishData.species.firstOrNull { it.id == p[1] }?.let { hold.add(Catch(it, p[2].toFloat(), p[3].toFloat(), p[4].toLong(), p[5], p.getOrNull(6)?.toInt() ?: 3).also { c -> c.closed = p.getOrNull(7)?.toLong() ?: 0L }) }
            } } catch (e: Exception) {}
        }
        // a save from before the fish knew when the game was closed: as fresh as when the last one came aboard
        if (seenAt == 0L) seenAt = hold.maxOfOrNull { it.at } ?: 0L
    }
    companion object {
        /** the slack: metres a second at its quickest */ private const val WOUND_IN = 0.9f
        /** how far the aim goes to each side (rad) */
        const val AIM = 0.85f
        /** longer than this between two looks at the ice (ms): you weren't in the game */ private const val AWAY_MS = 15_000L
        /** the pay goes up with every upgrade; less a step than in the other jobs, because better gear also catches more */
        const val BONUS = 0.015f
    }
}
