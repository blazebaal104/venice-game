// The fisherman's job: real fishing grounds of the lagoon, real lagoon species (Italian, scientific and Venetian
// names), a cast / bite / strike / reel sequence, a hold with ice, and the catch sold at the Rialto fish market at its
// real hours (Tuesday to Saturday, 7-14). Every number comes from assets/jobs/fishing.txt. Pure logic: the HUD draws
// it, the renderer draws the line and the float, the tests drive it.
//
// The sequence, as on a real lagoon boat with a rod:
//   FREE    driving. In a fishing zone and nearly stopped: READY.
//   READY   the LANCIA button. Pressed: AIM.
//   AIM     a power bar swings; the second press casts (how far: the bar times the rod's reach).
//   WAIT    the float sits out there. A bite comes after a while (how long: the zone, the hour, the season).
//   BITE    the float goes under: tap within the window (the rod's sensitivity) or the fish is gone.
//   REEL    hold to wind in: the line tightens; the fish runs now and then and pulls it tighter. Past the line's
//           strength it snaps; left slack too long the fish shakes the hook. The distance down to 0: landed.
//   CATCH   the card: species, length, weight, value. Keep (into the hold, on ice) or let it go.
package com.blazebaal.venice.core

import kotlin.math.*

object FishData {
    class Species(val id: String, val it: String, val sci: String, val ven: String, val minCm: Float, val maxCm: Float,
                  val a: Float, val b: Float, val eurKg: Float, val fight: Float, val shape: String,
                  val top: IntArray, val belly: IntArray, val pattern: String, val hours: List<IntArray>, val months: Set<Int>) {
        fun grams(cm: Float) = a * cm.pow(b)
        /** how lively it is at this hour and month (0.25 .. 1) */
        fun activity(hour: Int, month: Int): Float {
            val inHours = hours.any { r -> if (r[0] <= r[1]) hour in r[0] until r[1] else hour >= r[0] || hour < r[1] }
            return (if (inHours) 1f else 0.45f) * (if (month in months) 1f else 0.55f)
        }
    }
    class Zone(val id: String, val name: String, val lat: Double, val lon: Double, val depth: Float, val weights: List<Pair<String, Float>>) {
        var x = 0f; var y = 0f
    }
    class Market(val id: String, val name: String, val real: Boolean, val lat: Double, val lon: Double, val days: Set<Int>, val open: Int, val close: Int, val factor: Float) {
        var x = 0f; var y = 0f
        /** open on this weekday (1 Monday .. 7 Sunday) at this hour */
        fun isOpen(dow: Int, hour: Int) = dow in days && hour >= open && hour < close
    }

    val species = ArrayList<Species>(); val zones = ArrayList<Zone>(); val markets = ArrayList<Market>()
    var pay = 3f
    var hold = floatArrayOf(12f); var ice = floatArrayOf(1f); var speed = floatArrayOf(42f)
    var bite = floatArrayOf(0.55f); var line = floatArrayOf(1f); var reel = floatArrayOf(2.2f); var cast = floatArrayOf(18f)
    var zoneR = 170f; var stillV = 0.8f; var marketR = 30f
    var loaded = false; private set

    fun parse(text: String, lat0: Double, lon0: Double) {
        species.clear(); zones.clear(); markets.clear()
        fun fl(p: List<String>) = FloatArray(p.size - 1) { p[it + 1].trim().toFloat() }
        fun rgb(s: String) = s.split(",").map { it.trim().toInt() }.toIntArray()
        for (raw in text.lineSequence()) {
            val ln = raw.trim(); if (ln.isEmpty() || ln.startsWith("#")) continue
            val p = ln.split("|")
            when (p[0]) {
                "pay" -> pay = p[1].toFloat()
                "hold" -> hold = fl(p); "ice" -> ice = fl(p); "speed" -> speed = fl(p)
                "bite" -> bite = fl(p); "line" -> line = fl(p); "reel" -> reel = fl(p); "cast" -> cast = fl(p)
                "zonecfg" -> { zoneR = p[1].toFloat(); stillV = p[2].toFloat(); marketR = p[3].toFloat() }
                "market" -> markets.add(Market(p[1], p[2], p[3] == "real", p[4].toDouble(), p[5].toDouble(), p[6].split(",").map { it.trim().toInt() }.toSet(), p[7].toInt(), p[8].toInt(), p[9].toFloat()))
                "zone" -> zones.add(Zone(p[1], p[2], p[3].toDouble(), p[4].toDouble(), p[5].toFloat(), p[6].split(",").map { val q = it.split(":"); q[0].trim() to q[1].trim().toFloat() }))
                "species" -> species.add(Species(p[1], p[2], p[3], p[4], p[5].toFloat(), p[6].toFloat(), p[7].toFloat(), p[8].toFloat(), p[9].toFloat(), p[10].toFloat(), p[11],
                    rgb(p[12]), rgb(p[13]), p[14], p[15].split(",").map { r -> r.split("-").map { it.trim().toInt() }.toIntArray() }, p[16].split(",").map { it.trim().toInt() }.toSet()))
            }
        }
        for (z in zones) { val q = Places.project(z.lat, z.lon, lat0, lon0); z.x = q[0]; z.y = q[1] }
        for (m in markets) { val q = Places.project(m.lat, m.lon, lat0, lon0); m.x = q[0]; m.y = q[1] }
        loaded = true
    }
    fun sp(id: String) = species.first { it.id == id }
    fun zoneAt(x: Float, y: Float) = zones.firstOrNull { hypot(it.x - x, it.y - y) < zoneR }
    fun nearestZone(x: Float, y: Float) = zones.minByOrNull { hypot(it.x - x, it.y - y) }
    fun marketAt(x: Float, y: Float) = markets.firstOrNull { hypot(it.x - x, it.y - y) < marketR }
    fun lv(a: FloatArray, level: Int) = a[level.coerceIn(0, a.size - 1)]
}

class Fishing(seed: Long = System.nanoTime()) {
    enum class Phase { FREE, READY, AIM, WAIT, BITE, REEL, CATCH }
    /** one fish caught: what, how big, when (ms, for the freshness), and the zone */
    class Catch(val sp: FishData.Species, val cm: Float, val kg: Float, val at: Long, val zone: String) {
        /** 1 just caught .. 0 spoilt: on ice it keeps "freschissimo" for [iceH] hours, then fades over as long again */
        fun fresh(now: Long, iceH: Float): Float {
            val h = (now - at) / 3_600_000f
            return if (h <= iceH) 1f else (1f - (h - iceH) / max(0.5f, iceH)).coerceIn(0f, 1f)
        }
        fun value(now: Long, iceH: Float, factor: Float) = kg * sp.eurKg * FishData.pay * factor * (0.35f + 0.65f * fresh(now, iceH))
    }
    sealed class Ev {
        class Info(val text: String, val good: Boolean = true) : Ev()
        class Landed(val c: Catch, val record: Boolean) : Ev()
        class Lost(val why: String) : Ev()
        class Sold(val eur: Float, val n: Int, val market: String) : Ev()
        /** a sound cue: 0 cast swish, 1 plop, 2 bite (float under), 3 strike, 4 reel click, 5 line snap, 6 splash landed */
        class Cue(val kind: Int) : Ev()
    }

    private val rnd = java.util.Random(seed)
    var phase = Phase.FREE; private set
    var zone: FishData.Zone? = null; private set
    // gear (levels 0..5 of the three ladders)
    /** better bait: bites come sooner (-8 % of the wait a level) */ var baitLv = 0; var gearLv = 0; var holdLv = 0
    // the cast
    var power = 0f; private set          // the swinging bar 0..1
    private var powerDir = 1f
    var dist = 0f; private set           // metres out to the float / the fish
    var floatX = 0f; var floatY = 0f; private set
    private var waitLeft = 0f
    var biteLeft = 0f; private set
    // the fight
    var tension = 0f; private set        // 0..line strength (snaps above)
    var slack = 0f; private set          // seconds with the line slack
    var surge = 0f; private set          // the fish running (0..1)
    private var surgeT = 0f
    var hooked: FishData.Species? = null; private set
    private var hookedCm = 0f
    /** the hooked fish's length (cm), while it is on the line */
    val hookedLength get() = hookedCm
    var current: Catch? = null; private set
    var reeling = false
    private var lastHour = 12; private var lastMonth = 6
    // the hold
    val hold = ArrayList<Catch>()
    // records and the log (the caller saves them)
    val best = HashMap<String, Float>()      // species id -> longest cm
    val count = HashMap<String, Int>()       // species id -> how many landed
    var landed = 0; var lost = 0; var earned = 0f

    val holdKg get() = hold.sumOf { it.kg.toDouble() }.toFloat()
    val holdCap get() = FishData.lv(FishData.hold, holdLv)
    val iceH get() = FishData.lv(FishData.ice, holdLv)
    val lineMax get() = FishData.lv(FishData.line, gearLv)

    /** each frame: the boat's position, heading, speed (m/s), the clock (hour, month 1..12) */
    fun update(dt: Float, x: Float, y: Float, h: Float, v: Float, hour: Int, month: Int): List<Ev> {
        val ev = ArrayList<Ev>()
        lastHour = hour; lastMonth = month
        zone = FishData.zoneAt(x, y)
        val still = abs(v) < FishData.stillV
        // moving off loses whatever was out there
        if (phase in setOf(Phase.AIM, Phase.WAIT, Phase.BITE, Phase.REEL) && (!still && abs(v) > FishData.stillV * 2.5f || zone == null)) {
            if (phase == Phase.REEL || phase == Phase.BITE) { lost++; ev.add(Ev.Lost("La barca si è mossa: il pesce è scappato")) }
            phase = if (zone != null && still) Phase.READY else Phase.FREE; hooked = null; reeling = false
        }
        when (phase) {
            Phase.FREE -> if (zone != null && still) phase = Phase.READY
            Phase.READY -> if (zone == null || !still) phase = Phase.FREE
            Phase.AIM -> {
                power += powerDir * dt * 1.25f
                if (power >= 1f) { power = 1f; powerDir = -1f } else if (power <= 0f) { power = 0f; powerDir = 1f }
            }
            Phase.WAIT -> {
                waitLeft -= dt
                if (waitLeft <= 0f) {
                    hooked = pick(zone!!, hour, month)
                    val s = hooked!!
                    // the size: most fish small, a few big ones (bigger further out, in deeper water)
                    val u = rnd.nextFloat().let { it * it }
                    val far = (dist / FishData.lv(FishData.cast, 5)).coerceIn(0f, 1f) * 0.15f
                    hookedCm = s.minCm + (s.maxCm - s.minCm) * (u + far).coerceAtMost(1f)
                    biteLeft = FishData.lv(FishData.bite, gearLv)
                    phase = Phase.BITE; ev.add(Ev.Cue(2))
                }
            }
            Phase.BITE -> {
                biteLeft -= dt
                if (biteLeft <= 0f) { lost++; hooked = null; phase = Phase.WAIT; waitLeft = nextWait(zone!!, hour, month) * (1f - 0.08f * baitLv); ev.add(Ev.Lost("Troppo tardi: ha mangiato l'esca")) }
            }
            Phase.REEL -> fight(dt, ev)
            Phase.CATCH -> {}
        }
        val s = sin(h); val c = cos(h)
        // the float: out to the side of the boat (starboard), [dist] away
        floatX = x + s * dist; floatY = y - c * dist
        return ev
    }

    /** the one button: cast, release the cast, strike, (reel is held: [reeling]) */
    fun press(ev: MutableList<Ev>) {
        when (phase) {
            Phase.READY -> { phase = Phase.AIM; power = 0f; powerDir = 1f }
            Phase.AIM -> {
                dist = 4f + (FishData.lv(FishData.cast, gearLv) - 4f) * power
                phase = Phase.WAIT; waitLeft = nextWait(zone!!, lastHour, lastMonth) * (1f - 0.08f * baitLv) * (0.9f + 0.2f * rnd.nextFloat())
                ev.add(Ev.Cue(0)); ev.add(Ev.Cue(1))
            }
            Phase.BITE -> {
                phase = Phase.REEL; tension = 0.35f; slack = 0f; surge = 0f; surgeT = 1f + rnd.nextFloat() * 2f
                ev.add(Ev.Cue(3))
            }
            Phase.WAIT -> { phase = Phase.READY; dist = 0f }   // pulled in early: a new cast
            else -> {}
        }
    }

    private fun fight(dt: Float, ev: MutableList<Ev>) {
        val s = hooked ?: return
        val size = ((hookedCm - s.minCm) / max(1f, s.maxCm - s.minCm)).coerceIn(0f, 1f)
        val strength = s.fight * (0.6f + 0.6f * size)
        // the fish runs now and then
        surgeT -= dt
        if (surgeT <= 0f) { surge = 1f; surgeT = 1.6f + rnd.nextFloat() * 2.8f / (0.5f + strength) }
        surge = max(0f, surge - dt * 0.9f)
        val reel = FishData.lv(FishData.reel, gearLv)
        if (reeling) {
            dist -= reel * dt * (1f - 0.75f * surge)
            tension += dt * (0.55f + 1.6f * strength * surge)
            slack = 0f
        } else {
            tension -= dt * 0.7f
            dist += reel * dt * 0.55f * surge * strength
            if (tension < 0.15f) slack += dt else slack = max(0f, slack - dt)
        }
        tension = tension.coerceAtLeast(0f)
        dist = dist.coerceIn(0f, FishData.lv(FishData.cast, 5) + 5f)
        if (tension > lineMax) { lost++; phase = Phase.READY; hooked = null; reeling = false; dist = 0f; ev.add(Ev.Cue(5)); ev.add(Ev.Lost("Lenza spezzata! Molla quando il pesce tira")); return }
        if (slack > 2.6f) { lost++; phase = Phase.READY; hooked = null; reeling = false; dist = 0f; ev.add(Ev.Lost("Lenza troppo lenta: il pesce si è slamato")); return }
        if (dist <= 0.5f) {
            val kg = s.grams(hookedCm) / 1000f
            val c = Catch(s, (hookedCm * 10f).roundToInt() / 10f, (kg * 1000f).roundToInt() / 1000f, System.currentTimeMillis(), zone?.id ?: "")
            val record = (best[s.id] ?: 0f) < c.cm
            if (record) best[s.id] = c.cm
            count[s.id] = (count[s.id] ?: 0) + 1; landed++
            current = c; phase = Phase.CATCH; hooked = null; reeling = false; dist = 0f
            ev.add(Ev.Cue(6)); ev.add(Ev.Landed(c, record))
        }
    }

    /** the card's buttons: keep it (if there is room in the hold) or let it go */
    fun keep(ev: MutableList<Ev>): Boolean {
        val c = current ?: return false
        if (holdKg + c.kg > holdCap) { ev.add(Ev.Info("Stiva piena: vendi il pescato o liberalo", false)); return false }
        hold.add(c); current = null; phase = Phase.READY; return true
    }
    fun release() { current = null; phase = Phase.READY }

    /** at a market's dock, open: everything in the hold sold, at its freshness. Returns the euros (0 = nothing sold) */
    fun sell(m: FishData.Market, dow: Int, hour: Int, now: Long, ev: MutableList<Ev>): Float {
        if (!m.isOpen(dow, hour)) { ev.add(Ev.Info(closedText(m), false)); return 0f }
        if (hold.isEmpty()) { ev.add(Ev.Info("La stiva è vuota", false)); return 0f }
        val eur = hold.sumOf { it.value(now, iceH, m.factor).toDouble() }.toFloat() * (1f + 0.03f * (baitLv + gearLv + holdLv))   // +3 % an upgrade, as every job
        val n = hold.size
        hold.clear(); earned += eur
        ev.add(Ev.Sold(eur, n, m.name))
        return eur
    }
    fun closedText(m: FishData.Market) =
        "${m.name} chiusa: aperta ${dayNames(m.days)} dalle ${m.open} alle ${m.close}"

    private fun dayNames(d: Set<Int>): String {
        val n = arrayOf("", "lunedì", "martedì", "mercoledì", "giovedì", "venerdì", "sabato", "domenica")
        val s = d.sorted()
        return if (s.size >= 2 && s.last() - s.first() == s.size - 1) "da ${n[s.first()]} a ${n[s.last()]}" else s.joinToString(", ") { n[it] }
    }

    /** the species that bites, from the zone's mix weighted by how lively each one is now */
    fun pick(z: FishData.Zone, hour: Int, month: Int): FishData.Species {
        val ws = z.weights.map { (id, w) -> val s = FishData.sp(id); s to w * s.activity(hour, month) }
        var r = rnd.nextFloat() * ws.sumOf { it.second.toDouble() }.toFloat()
        for ((s, w) in ws) { r -= w; if (r <= 0f) return s }
        return ws.last().first
    }
    /** seconds to a bite: a lively zone bites sooner */
    fun nextWait(z: FishData.Zone, hour: Int, month: Int): Float {
        val life = z.weights.sumOf { (id, w) -> (w * FishData.sp(id).activity(hour, month)).toDouble() }.toFloat() / max(1f, z.weights.sumOf { it.second.toDouble() }.toFloat())
        return (4f + 10f * (1f - life)) * (0.7f + 0.6f * rnd.nextFloat())
    }

    /** the save: records, log, hold (as text, one item a line) */
    fun saveText(): String = buildString {
        append("n|$landed|$lost|$earned\n")
        for ((k, v) in best) append("b|$k|$v\n")
        for ((k, v) in count) append("c|$k|$v\n")
        for (c in hold) append("h|${c.sp.id}|${c.cm}|${c.kg}|${c.at}|${c.zone}\n")
    }
    fun loadText(t: String) {
        best.clear(); count.clear(); hold.clear()
        for (ln in t.lineSequence()) {
            val p = ln.split("|"); if (p.size < 2) continue
            try { when (p[0]) {
                "n" -> { landed = p[1].toInt(); lost = p[2].toInt(); earned = p[3].toFloat() }
                "b" -> best[p[1]] = p[2].toFloat()
                "c" -> count[p[1]] = p[2].toInt()
                "h" -> FishData.species.firstOrNull { it.id == p[1] }?.let { hold.add(Catch(it, p[2].toFloat(), p[3].toFloat(), p[4].toLong(), p[5])) }
            } } catch (e: Exception) {}
        }
    }
}
