// Fuel: the tank of every boat you own (and of the taxi), what the engine burns, the stations on the water where you fill
// it, the jerry cans you carry and the tow when you run dry. Pure logic, no Android and no OpenGL: the tests drive it all.
//
// The numbers live in assets/fuel/fuel.txt (one key = value a line) and the stations in assets/fuel/stations.txt (one per
// line, written by tools/blender/fuel/stations.py next to the models). Nothing else in the game ever adds fuel: the pump,
// a jerry can, the tow's courtesy litres when you're broke, and a new boat that comes from the dealer full.
//
// Consumption: a real engine at full throttle burns about 0.33 L/h per hp (petrol outboards) or 0.21 L/h per hp (diesel
// inboards); at idle a few percent of that; in between it climbs with the throttle to the power 1.7 (props load the
// engine roughly with the cube of the revs, the specific consumption improves towards the top). The game's lagoon is
// crossed in minutes, not hours, so the burn runs [burnScale] times faster than life: with the default 10 the starter's
// 70 L last ~11 min flat out and ~25 min of ordinary driving - a fill-up every couple of trips, never every two minutes.
package com.blazebaal.venice.core

import kotlin.math.*

object Fuel {
    enum class Kind(val label: String) { PETROL("Benzina"), DIESEL("Gasolio") }

    // ------------------------------------------------------------------ config (assets/fuel/fuel.txt)
    private val cfg = HashMap<String, Float>()
    fun k(key: String, def: Float) = cfg[key] ?: def
    val burnScale get() = k("burn_scale", 10f)
    val warnSoft get() = k("warn_soft", 0.25f)
    val warnHard get() = k("warn_hard", 0.10f)
    val sputterBelow get() = k("sputter_below", 0.03f)
    val canSizes = intArrayOf(5, 10, 20)
    /** the most of each size you can carry, and the most litres in cans all together (space and weight on board) */
    fun canMax(i: Int) = k("can_max_${canSizes[i]}", floatArrayOf(6f, 4f, 2f)[i]).toInt()
    val canLitresMax get() = k("can_litres_max", 60f)
    val canPourS get() = k("can_pour_s", 3.2f)

    class Station(val id: String, val kind: Int, val real: Boolean, val name: String, val brand: String, val where: String,
                  val x: Float, val y: Float, val rotDeg: Float, val length: Float, val depth: Float,
                  val pumpX: Float, val berthY: Float, val priceK: Float, val fuels: List<Kind>,
                  /** boats moored past the ends: local x, y, half along, half across */
                  val extras: List<FloatArray> = emptyList()) {
        val rot = Math.toRadians(rotDeg.toDouble()).toFloat()
        private val c = cos(rot); private val s = sin(rot)
        fun wx(lx: Float, ly: Float) = x + lx * c - ly * s
        fun wy(lx: Float, ly: Float) = y + lx * s + ly * c
        fun lx(px: Float, py: Float) = (px - x) * c + (py - y) * s
        fun ly(px: Float, py: Float) = -(px - x) * s + (py - y) * c
        /** where the boat lies at the pump: alongside, the bow along +x of the station */
        val berthX get() = wx(pumpX, berthY)
        val berthYw get() = wy(pumpX, berthY)
        val berthHeading get() = rot
        /** the zone you slow down in to be offered the pump: round the berth, out on the water */
        val zoneX get() = wx(pumpX, berthY - 3f)
        val zoneY get() = wy(pumpX, berthY - 3f)
        val zoneR get() = if (kind == 3) 16f else 11f
        val kindName get() = when (kind) { 1 -> "Pontile"; 2 -> "Banchina"; 3 -> "Marina"; else -> "Storica" }
        /** the station as solid blocks for the boats ([x, y, rotRad, halfLen, halfWidth], halves under 8 m): the pontoon
         *  from the quay out to the berth's inner edge */
        fun blocks(): List<FloatArray> {
            val out = ArrayList<FloatArray>()
            val y0 = berthY + 1.25f; val y1 = depth / 2f
            if (y1 <= y0) return out
            val n = ceil(length / 14f).toInt(); val st = length / n
            for (k in 0 until n) { val lx = -length / 2f + st * (k + 0.5f); out.add(floatArrayOf(wx(lx, (y0 + y1) / 2f), wy(lx, (y0 + y1) / 2f), rot, st / 2f, (y1 - y0) / 2f)) }
            for (e in extras) out.add(floatArrayOf(wx(e[0], e[1]), wy(e[0], e[1]), rot, e[2], e[3]))
            return out
        }
    }
    val stations = ArrayList<Station>()
    var loaded = false; private set

    /** [read] gives the text of assets/fuel/<name> (the game: AssetManager; the tests: files) */
    fun loadConfig(read: (String) -> String) {
        cfg.clear(); stations.clear()
        for (raw in read("fuel.txt").lines()) {
            val l = raw.substringBefore('#').trim(); val e = l.indexOf('='); if (e <= 0) continue
            l.substring(e + 1).trim().toFloatOrNull()?.let { cfg[l.substring(0, e).trim()] = it }
        }
        for (raw in read("stations.txt").lines()) {
            val l = raw.substringBefore('#').trim(); if (l.isEmpty()) continue
            val p = l.split('|').map { it.trim() }; if (p.size < 15) continue
            stations.add(Station(p[0], p[1].toInt(), p[2] == "real", p[3], p[4], p[5], p[6].toFloat(), p[7].toFloat(), p[8].toFloat(),
                p[9].toFloat(), p[10].toFloat(), p[11].toFloat(), p[12].toFloat(), p[13].toFloat(),
                p[14].split(',').map { if (it.trim() == "gasolio") Kind.DIESEL else Kind.PETROL },
                p.getOrNull(15)?.split(';')?.mapNotNull { e -> e.split(',').mapNotNull { it.trim().toFloatOrNull() }.takeIf { it.size == 4 }?.toFloatArray() } ?: emptyList()))
        }
        loaded = true
    }
    fun station(id: String) = stations.firstOrNull { it.id == id }
    fun nearest(x: Float, y: Float): Station? = stations.minByOrNull { hypot(it.berthX - x, it.berthYw - y) }

    // ------------------------------------------------------------------ the boats
    const val TAXI = "taxi"
    private var store: BoatGarage.Store? = null
    private val level = HashMap<String, Float>()
    /** litres in each size of jerry can carried */
    val cans = IntArray(3)
    /** turn the low-fuel hints (arrow, minimap marker) off: settings */
    var hints = true
    /** bumped on every change (the HUD and the pages redraw) */
    @Volatile var version = 0; private set

    fun load(s: BoatGarage.Store) {
        store = s; level.clear()
        val c = s.get("fuelCans")?.split(',')?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList()
        for (i in 0 until 3) cans[i] = (c.getOrNull(i) ?: 0).coerceIn(0, canMax(i))
        hints = s.get("fuelHints") != "0"
        version++
    }
    private var dirty = false; private var saveT = 0f
    fun save() {
        val s = store ?: return
        for ((id, l) in synchronized(level) { HashMap(level) }) s.put("fuel_$id", "%.3f".format(java.util.Locale.ROOT, l))
        s.put("fuelCans", cans.joinToString(",")); s.put("fuelHints", if (hints) "1" else "0")
        dirty = false
    }
    fun hintsOn(on: Boolean) { hints = on; save() }

    /** what the boat burns: a taxi is diesel, an inboard is diesel, an outboard petrol */
    fun kindOf(id: String): Kind {
        if (id == TAXI) return Kind.DIESEL
        val m = BoatModels.byId(id) ?: return Kind.PETROL
        if (!WorkshopCatalog.loaded) return Kind.PETROL
        return if (WorkshopCatalog.engineOf(m, BoatGarage.modsOf(id)).first.inboard) Kind.DIESEL else Kind.PETROL
    }
    /** the tank, litres (the workshop's bigger tank counts) */
    fun capacity(id: String): Float {
        if (id == TAXI) return k("taxi_tank", 320f)
        val m = BoatModels.byId(id) ?: return 70f
        if (!WorkshopCatalog.loaded) return m.tankL.toFloat()
        // the workshop's stats run a small acceleration simulation: worked out once per fitting, not every frame
        val key = BoatGarage.modsVersion
        capCache[id]?.let { if (it.first == key) return it.second }
        return WorkshopCatalog.stats(m, BoatGarage.modsOf(id)).tankL.also { capCache[id] = key to it }
    }
    private val capCache = HashMap<String, Pair<Int, Float>>()
    /** litres in the tank; a boat never seen before (an old save, a new boat) has a full one */
    // (the pump's page runs on the UI thread, the burn on the GL thread: every touch of the levels goes through one lock)
    fun litres(id: String): Float { val cap = capacity(id); return synchronized(level) { level.getOrPut(id) { store?.get("fuel_$id")?.toFloatOrNull() ?: cap } }.coerceIn(0f, cap) }
    fun fraction(id: String) = (litres(id) / max(1f, capacity(id))).coerceIn(0f, 1f)
    fun setLitres(id: String, l: Float) { val cap = capacity(id); synchronized(level) { level[id] = l.coerceIn(0f, cap) }; dirty = true; version++ }
    /** a new boat from the dealer: delivered with a full tank */
    fun delivered(id: String) { setLitres(id, capacity(id)); save() }

    /** real litres an hour at [throttle] for an engine of [hp] in all */
    fun lphOf(hp: Float, kind: Kind, fuelK: Float, throttle: Float): Float {
        val perHp = if (kind == Kind.DIESEL) k("diesel_lph_per_hp", 0.21f) else k("petrol_lph_per_hp", 0.33f)
        val idle = k("idle_frac", 0.05f)
        val t = abs(throttle).coerceIn(0f, 1f)
        return hp * perHp * fuelK * (idle + (1f - idle) * t.pow(k("curve_exp", 1.7f)))
    }
    /** the boat's engine as the burn sees it: total hp and the engine's and the fittings' fuel factor */
    fun engineOf(id: String): Pair<Float, Float> {
        if (id == TAXI) return k("taxi_hp", 240f) to k("taxi_burn_k", 0.35f)
        val m = BoatModels.byId(id) ?: return 115f to 1f
        if (!WorkshopCatalog.loaded) return m.maxHp.toFloat() to 1f
        val mods = BoatGarage.modsOf(id); val (e, n) = WorkshopCatalog.engineOf(m, mods)
        val s = WorkshopCatalog.stats(m, mods)
        // the stats' own fuel line carries the ECU, the hull coating, weight, the engine's wear: keep their ratio
        val plain = 0.22f * e.hp * n * 0.6f * e.fuelK
        return (e.hp * n).toFloat() to e.fuelK * (if (plain > 0f) s.fuelLh / plain else 1f).coerceIn(0.5f, 2f)
    }
    /** real litres an hour of boat [id] at [throttle] */
    fun lph(id: String, throttle: Float): Float { val (hp, k) = engineOf(id); return lphOf(hp, kindOf(id), k, throttle) }
    /** game minutes a full tank lasts at [throttle] */
    fun minutesAt(id: String, throttle: Float) = capacity(id) / max(0.01f, lph(id, throttle)) * 60f / burnScale

    // the engine's state on the boat you drive
    /** 1 full power .. 0 dead; dips while it sputters on the last drops */
    var power = 1f; private set
    var sputtering = false; private set
    var dry = false; private set
    private var phase = 0f
    private var cachedId = ""; private var cachedHp = 0f; private var cachedK = 1f; private var cachedKind = Kind.PETROL; private var cachedCap = 70f
    private var cacheVer = -1
    /** the burn of one frame on boat [id]: [engineOn] and [throttle] as the helm has them. Returns the power the engine
     *  can give (multiply the thrust with it). */
    fun tick(id: String, dt: Float, throttle: Float, engineOn: Boolean, modsVer: Int = 0): Float {
        if (id != cachedId || modsVer != cacheVer) {
            cachedId = id; cacheVer = modsVer
            val e = engineOf(id); cachedHp = e.first; cachedK = e.second; cachedKind = kindOf(id); cachedCap = capacity(id)
        }
        val burn = if (engineOn) lphOf(cachedHp, cachedKind, cachedK, throttle) * burnScale * dt / 3600f else 0f
        val l = litres(id)
        val left = synchronized(level) {
            val cur = level[id] ?: l
            if (burn > 0f && cur > 0f) { level[id] = max(0f, cur - burn); dirty = true }
            level[id] ?: cur
        }
        val f = left / max(1f, cachedCap)
        dry = left <= 0f
        phase += dt
        sputtering = !dry && f < sputterBelow && engineOn
        power = when {
            dry -> 0f
            sputtering -> {
                // the pump sucks air: the engine coughs, catches, coughs again - worse the less is left
                val worse = 1f - f / sputterBelow
                val n = sin(phase * 7.3f) + sin(phase * 3.1f + 1.7f) * 0.8f + sin(phase * 13.7f) * 0.5f
                if (n > 1.2f - 1.4f * worse) 0.08f else 1f - 0.35f * worse
            }
            else -> 1f
        }
        saveT += dt; if (dirty && saveT > 15f) { saveT = 0f; save() }
        return power
    }

    // ------------------------------------------------------------------ prices
    /** euros a litre of [kind] at [st] on day [day] (days since the epoch): the station's own level (islands dearer) and a
     *  small daily swing of its own */
    fun price(st: Station, kind: Kind, day: Long): Float {
        val base = if (kind == Kind.DIESEL) k("price_diesel", 1.95f) else k("price_petrol", 2.12f)
        val h = ((day * 2654435761L + st.id.hashCode() * 40503L) and 0xffff) / 65535f
        val swing = (h * 2f - 1f) * k("price_daily_var", 0.04f)
        return ((base * st.priceK * (1f + swing)) * 1000f).roundToInt() / 1000f
    }
    fun today(): Long = System.currentTimeMillis() / 86_400_000L
    fun cents(eur: Float) = (eur * 100f).roundToLong()

    enum class Buy { OK, NO_MONEY, FULL, WRONG_FUEL, NO_ROOM, NOTHING }
    /** fills [litres] of [kind] into boat [id] at [st]; the wrong fuel is refused at the nozzle (the pump knows) */
    fun buyFuel(id: String, st: Station, kind: Kind, litres: Float, w: BoatGarage.Wallet, day: Long = today()): Buy {
        if (kind != kindOf(id)) return Buy.WRONG_FUEL
        if (kind !in st.fuels) return Buy.WRONG_FUEL
        val room = capacity(id) - litres(id)
        if (room < 0.05f) return Buy.FULL
        val l = min(litres, room); if (l <= 0f) return Buy.NOTHING
        val c = cents(l * price(st, kind, day))
        if (w.cents() < c || !w.spend(c)) return Buy.NO_MONEY
        setLitres(id, litres(id) + l); save()
        return Buy.OK
    }
    /** the most you can pay for at [st] (litres), and what filling [l] would cost (cents) */
    fun affordable(id: String, st: Station, cents: Long, day: Long = today()) = (cents / 100f / price(st, kindOf(id), day)).coerceAtMost(capacity(id) - litres(id))
    fun costOf(id: String, st: Station, l: Float, day: Long = today()) = cents(l * price(st, kindOf(id), day))

    /** a prefilled jerry can of size index [i]: dearer than the pump (the can, the convenience) */
    fun canPrice(st: Station, i: Int, kind: Kind, day: Long = today()): Long =
        cents(canSizes[i] * price(st, kind, day) * k("can_price_k", 1.35f) + floatArrayOf(7f, 11f, 16f)[i])
    fun canLitres() = (0 until 3).sumOf { cans[it] * canSizes[it] }
    fun buyCan(st: Station, i: Int, kind: Kind, w: BoatGarage.Wallet, day: Long = today()): Buy {
        if (cans[i] >= canMax(i) || canLitres() + canSizes[i] > canLitresMax) return Buy.NO_ROOM
        val c = canPrice(st, i, kind, day)
        if (w.cents() < c || !w.spend(c)) return Buy.NO_MONEY
        cans[i]++; version++; save(); return Buy.OK
    }
    /** engine oil: tops up a tired engine a little (the workshop's full service does the rest) */
    fun oilPrice() = cents(k("oil_price", 19f))
    fun buyOil(id: String, w: BoatGarage.Wallet): Buy {
        if (id == TAXI) return Buy.NOTHING
        val mods = BoatGarage.modsOf(id); if (mods.engineWear < 1f) return Buy.NOTHING
        val c = oilPrice(); if (w.cents() < c || !w.spend(c)) return Buy.NO_MONEY
        BoatGarage.wear(0f, -k("oil_wear", 6f)); BoatGarage.saveWear(); return Buy.OK
    }

    // ------------------------------------------------------------------ pouring a jerry can (a short wait, not instant)
    var pourT = -1f; private set
    private var pourCan = -1
    /** which can the button would use: the biggest that fits whole, else the smallest you have */
    fun canToUse(id: String): Int {
        val room = capacity(id) - litres(id)
        if (room < 0.5f) return -1
        for (i in 2 downTo 0) if (cans[i] > 0 && canSizes[i] <= room + 0.01f) return i
        for (i in 0 until 3) if (cans[i] > 0) return i
        return -1
    }
    fun pouring() = pourT >= 0f
    fun startPour(id: String): Boolean {
        if (pouring()) return false
        val i = canToUse(id); if (i < 0) return false
        pourCan = i; pourT = 0f; return true
    }
    /** advances the pour; returns the litres added when it ends (0 before) */
    fun updatePour(id: String, dt: Float): Float {
        if (pourT < 0f) return 0f
        pourT += dt
        if (pourT < canPourS) return 0f
        val i = pourCan; pourT = -1f; pourCan = -1
        if (i < 0 || cans[i] <= 0) return 0f
        cans[i]--
        val add = min(canSizes[i].toFloat(), capacity(id) - litres(id))
        setLitres(id, litres(id) + add); save()
        return add
    }
    fun pourProgress() = if (pourT < 0f) 0f else (pourT / canPourS).coerceIn(0f, 1f)
    fun cancelPour() { pourT = -1f; pourCan = -1 }

    // ------------------------------------------------------------------ the tow
    class Tow(val station: Station, val fee: Long, val free: Boolean, val giftLitres: Float)
    /** what the nearest station's tow would be for a dry boat [id] at [x], [y]: paid when you can, free (and a few
     *  courtesy litres if you couldn't even buy those) when you're broke. Never null while there is a station. */
    fun towOffer(id: String, x: Float, y: Float, w: BoatGarage.Wallet): Tow? {
        val st = nearest(x, y) ?: return null
        val km = hypot(st.berthX - x, st.berthYw - y) / 1000f
        val fee = cents(min(k("tow_max", 240f), k("tow_base", 55f) + k("tow_per_km", 30f) * km))
        if (w.cents() >= fee) return Tow(st, fee, false, 0f)
        val gift = k("tow_gift_litres", 6f)
        val canBuy = w.cents() >= costOf(id, st, 5f)
        return Tow(st, 0L, true, if (canBuy) 0f else gift)
    }
    /** pays for the tow (or takes the free one); the caller moves the boat to the station's berth */
    fun takeTow(id: String, t: Tow, w: BoatGarage.Wallet): Boolean {
        if (!t.free && !w.spend(t.fee)) return false
        if (t.giftLitres > 0f) { setLitres(id, max(litres(id), min(capacity(id), t.giftLitres))); save() }
        return true
    }

    // ------------------------------------------------------------------ the taxi job: the cooperative's minimum
    /** starting a shift on a near-empty taxi: the cooperative leaves a minimum in it (once a shift) */
    fun taxiShiftStart() {
        val min = capacity(TAXI) * k("taxi_min_frac", 0.15f)
        if (litres(TAXI) < min) { setLitres(TAXI, min); save() }
    }

    // ------------------------------------------------------------------ stopping at a station (no map unload: the city keeps
    // running; a short autopilot lays the boat alongside the pump, the page opens over the live view, then it casts off)
    object Stop {
        enum class Phase { OUTSIDE, DOCKING, PUMP, LEAVING }
        var phase = Phase.OUTSIDE; private set
        var t = 0f; private set
        var station: Station? = null; private set
        /** the station on offer while you idle in its zone (the HUD's button), null if none */
        var offer: Station? = null; private set
        private var path: AutoPath? = null
        /** the boat's scripted pose: x, y, heading, speed */
        val pose = FloatArray(4)
        private var armedAt: Station? = null
        /** which way the bow lies at the berth (+1 along the station's +x, -1 the other way) */
        var bow = 1f; private set
        fun scripted() = phase != Phase.OUTSIDE
        fun pageOpen() = phase == Phase.PUMP
        const val OFFER_SPEED = 4.5f

        /** each frame while outside: offers the nearest station's pump when you're slow inside its zone */
        fun watch(x: Float, y: Float, speed: Float, can: Boolean) {
            if (phase != Phase.OUTSIDE) { offer = null; return }
            var best: Station? = null; var bd = Float.MAX_VALUE
            for (st in stations) { val d = hypot(x - st.zoneX, y - st.zoneY); if (d < st.zoneR && d < bd) { bd = d; best = st } }
            armedAt?.let { a -> if (hypot(x - a.zoneX, y - a.zoneY) > a.zoneR + 10f) armedAt = null }
            offer = if (can && best != null && best !== armedAt && abs(speed) < OFFER_SPEED) best else null
        }
        /** where along the berth the boat lies (station x), and its length */
        var berthLx = 0f; private set
        var boatLen = 5.5f; private set
        private var plan: Berthing.Plan? = null
        private val lp = FloatArray(4)
        /** takes the helm: lays the boat alongside the nearest stretch of the berth that takes it (core/Berthing: ahead,
         *  astern and the helm, from wherever it is - no slide, no spin) */
        fun dock(st: Station, x: Float, y: Float, heading: Float, speed: Float, len: Float = 5.5f, halfBeam: Float = 1.0f) {
            station = st; offer = null; boatLen = len
            val p = Berthing.plan(st.lx(x, y), st.ly(x, y), Berthing.wrap(heading - st.rot), speed, st.berthY, st.length, len, halfBeam)
            plan = p; bow = p.bow; berthLx = p.berthX
            path = null
            phase = Phase.DOCKING; t = 0f
            poseFromPlan(0f)
        }
        private fun poseFromPlan(time: Float) {
            val st = station ?: return; val p = plan ?: return
            p.at(time, lp)
            pose[0] = st.wx(lp[0], lp[1]); pose[1] = st.wy(lp[0], lp[1]); pose[2] = lp[2] + st.rot; pose[3] = lp[3]
        }
        /** a manoeuvre that had to fall back to a fade: how black the picture is now (0..1) */
        fun fadeK(): Float {
            val p = plan ?: return 0f
            if (phase != Phase.DOCKING || !p.fade) return 0f
            val d = p.duration.coerceAtLeast(0.1f); val f = t / d
            return (1f - abs(f - 0.5f) * 2f).coerceIn(0f, 1f).let { min(1f, it * 1.6f) }
        }
        /** how far the drive out has got (0..1), for the camera's handover */
        fun leaveK(): Float { val p = path ?: return 1f; return if (phase == Phase.LEAVING) (t / min(4.2f, p.duration).coerceAtLeast(0.1f)).coerceIn(0f, 1f) else 1f }
        /** casts off: ahead along the berth and out, picking up speed - the helm back in about four seconds */
        fun leave() {
            if (phase != Phase.PUMP) return
            val st = station ?: return
            val b = bow; val by = st.berthY; val bl = berthLx
            fun w(lx: Float, ly: Float) = floatArrayOf(st.wx(lx, ly), st.wy(lx, ly))
            val pts = w(bl, by) + w(bl + b * 3f, by - 0.25f) + w(bl + b * 7f, by - 1.6f) + w(bl + b * 12f, by - 4.2f) + w(bl + b * 16f, by - 6.2f)
            path = AutoPath(pts, 0.8f, cruise = 4.6f, brakeDist = 0.3f)
            phase = Phase.LEAVING; t = 0f
        }
        fun update(dt: Float) {
            val p = path
            when (phase) {
                Phase.DOCKING -> { t += dt; val pl = plan
                    if (pl != null) { poseFromPlan(t); if (t >= pl.duration) { phase = Phase.PUMP; t = 0f; pose[3] = 0f; station?.let { pose[2] = if (bow > 0f) it.rot else it.rot + PI.toFloat() } } }
                    else phase = Phase.PUMP }
                Phase.PUMP -> { t += dt; pose[3] = 0f }
                Phase.LEAVING -> { t += dt; if (p != null) { p.pose(t, pose); pose[3] = max(pose[3], 1.2f + 3f * min(1f, t / 2f)); if (p.done(t) || t > 4.2f) { armedAt = station; phase = Phase.OUTSIDE; pose[3] = max(pose[3], 4.0f); path = null } } }
                else -> {}
            }
        }
        /** the tow arrives: straight to the pump (the caller fades); the page opens */
        fun towedTo(st: Station) {
            station = st; bow = 1f; berthLx = st.pumpX; plan = null; phase = Phase.PUMP; t = 0f
            pose[0] = st.berthX; pose[1] = st.berthYw; pose[2] = st.rot; pose[3] = 0f
        }
        fun reset() { phase = Phase.OUTSIDE; t = 0f; station = null; offer = null; path = null; plan = null; armedAt = null }
    }

    /** tests */
    fun reset() { Stop.reset(); level.clear(); capCache.clear(); for (i in 0 until 3) cans[i] = 0; power = 1f; dry = false; sputtering = false; pourT = -1f; cachedId = ""; version++ }
}
