// What the boat workshops ("officine") sell and what it does to the boat: the engine catalogue, the options (one data
// file per category in assets/workshop: performance, custom, extras), the paint shop and the repair prices, the
// per-boat record of what is fitted (BoatMods, saved through BoatGarage) and the maths from a boat + its mods to the
// numbers on the menu and the physics. Pure Kotlin: the menu, the renderer, the physics and the logic tests all read
// the same numbers.
//
// The stats (all for the boat as fitted):
//   top speed    BoatModels' Crouch formula with the engine's real power and weight and every kilo added or saved,
//                then the options' percentages, then the engine's wear (up to -12 % on a worn-out engine)
//   0-50 km/h    BoatModels.secondsTo with the same power and weight, then the options' percentages
//   handling     the hull's rating plus the options' points (0..100)
//   hull HP      durability x 10, plus the options' percentages
//   weight       hull + engines + two people + half a tank, plus the options' kilos
//   fuel         litres an hour at cruise (2/3 throttle): 0.22 l per hp-hour x the engine's factor x the options'
//   range        tank / fuel x cruise speed
//   reliability  the engine's own figure, the options' points, minus the wear
//   noise        dB at the helm at cruise: 62 + 9 log2(hp / 25), plus the options'
package com.blazebaal.venice.core

import kotlin.math.*

object WorkshopCatalog {
    // ---------------------------------------------------------------- the engines
    class Engine(val id: String, val brand: String, val model: String, val hp: Int, val kg: Float, val inboard: Boolean,
                 val price: Int, val reliability: Int, val fuelK: Float, val cowl: FloatArray, val label: String) {
        val title get() = "$brand $model"
    }
    /** the engine a boat comes with (the dealer's, kept exactly as the physics had it): id "stock" */
    fun stockEngine(m: BoatModels.Model): Engine {
        val each = m.maxHp / max(1, m.engines)
        val kg = BoatModels.engineKg(m.maxHp, m.engines) / max(1, m.engines)
        return Engine("stock", "Yamaha", "di serie", each, kg, false, 0, 86, 1f, floatArrayOf(0.80f, 0.82f, 0.84f), "$each")
    }

    // ---------------------------------------------------------------- the options
    class Option(val id: String, val cat: String, val name: String, val blurb: String, val group: String, val levels: Int,
                 val price: IntArray, val fx: Map<String, FloatArray>, val needs: List<String>, val part: String, val visual: String) {
        /** the effect [key] at [level] (1-based; 0 = not fitted) */
        fun at(key: String, level: Int): Float { if (level <= 0) return 0f; val a = fx[key] ?: return 0f; return a[min(level, a.size) - 1] }
    }
    class Color(val name: String, val rgb: FloatArray)
    class Finish(val name: String, val price: Int, val gloss: Float)

    val engines = ArrayList<Engine>()
    val options = ArrayList<Option>()
    val colors = ArrayList<Color>()
    val finishes = ArrayList<Finish>()
    val paintPrice = HashMap<String, Int>()
    val repair = HashMap<String, Float>()
    var loaded = false; private set

    /** [read] gives the text of assets/workshop/<name> (the game: AssetManager; the tests: files) */
    fun load(read: (String) -> String) {
        engines.clear(); options.clear(); colors.clear(); finishes.clear(); paintPrice.clear(); repair.clear()
        for (raw in read("engines.txt").lines()) {
            val l = raw.substringBefore('#').trim(); if (l.isEmpty()) continue
            val p = l.split('|').map { it.trim() }
            engines.add(Engine(p[0], p[1], p[2], p[3].toInt(), p[4].toFloat(), p[5] == "IN", p[6].toInt(), p[7].toInt(), p[8].toFloat(),
                p[9].split(',').map { it.trim().toFloat() }.toFloatArray(), p[10]))
        }
        for (cat in listOf("performance", "custom", "extras")) parseOptions(cat, read("$cat.txt"))
        var sec = ""
        for (raw in read("paint.txt").lines()) {
            val l = raw.substringBefore('#').trim(); if (l.isEmpty()) continue
            if (l.startsWith("[")) { sec = l.trim('[', ']'); continue }
            when (sec) {
                "colors" -> { val p = l.split('|').map { it.trim() }; colors.add(Color(p[0], p[1].split(',').map { it.trim().toFloat() }.toFloatArray())) }
                "finishes" -> { val p = l.split('|').map { it.trim() }; finishes.add(Finish(p[0], p[1].toInt(), p[2].toFloat())) }
                "prices" -> { val (k, v) = l.split('=').map { it.trim() }; paintPrice[k] = v.toInt() }
            }
        }
        for (raw in read("repair.txt").lines()) {
            val l = raw.substringBefore('#').trim(); if (l.isEmpty() || !l.contains('=')) continue
            val (k, v) = l.split('=').map { it.trim() }; repair[k] = v.toFloat()
        }
        loaded = true
    }
    private fun parseOptions(cat: String, text: String) {
        var id: String? = null; val kv = LinkedHashMap<String, String>()
        fun flush() {
            val i = id ?: return
            val lv = kv["levels"]?.toInt() ?: 1
            val fx = HashMap<String, FloatArray>()
            for (k in listOf("top", "accel", "fuel", "hull", "handling", "reliability", "noise", "weight", "tank"))
                kv[k]?.let { v -> fx[k] = v.split(',').map { it.trim().toFloat() }.toFloatArray() }
            options.add(Option(i, cat, kv["name"] ?: i, kv["blurb"] ?: "", kv["group"] ?: i, lv,
                (kv["price"] ?: "0").split(',').map { it.trim().toInt() }.toIntArray(), fx,
                (kv["needs"] ?: "all").split(',').map { it.trim() }, kv["part"] ?: "hull", kv["visual"] ?: ""))
            kv.clear()
        }
        for (raw in text.lines()) {
            val l = raw.substringBefore('#').trim(); if (l.isEmpty()) continue
            if (l.startsWith("[")) { flush(); id = l.trim('[', ']'); continue }
            val e = l.indexOf('='); if (e > 0) kv[l.substring(0, e).trim()] = l.substring(e + 1).trim()
        }
        flush()
    }
    fun option(id: String) = options.firstOrNull { it.id == id }
    fun engine(id: String) = engines.firstOrNull { it.id == id }
    fun inCat(cat: String) = options.filter { it.cat == cat }

    // ---------------------------------------------------------------- what fits which boat
    fun isWood(m: BoatModels.Model) = m.id == "topa" || m.id == "topetta"
    /** twin engines: boats sold with two, and the wide hulls rated for 150 hp and more */
    fun canTwin(m: BoatModels.Model) = m.engines >= 2 || (m.beamM >= 2.2f && m.maxHp >= 150)
    /** the engine setups the workshop offers for the boat: (engine, count) */
    fun setupsFor(m: BoatModels.Model): List<Pair<Engine, Int>> {
        val out = ArrayList<Pair<Engine, Int>>()
        for (e in engines) {
            for (n in listOf(1, 2)) {
                if (n == 2 && (!canTwin(m) || e.inboard)) continue
                // Single outboards are unrestricted in the game; retain physical fit for twin installations.
                out.add(e to n)
            }
        }
        return out.sortedWith(compareBy({ it.first.hp * it.second }, { it.first.price }))
    }
    fun optionFits(o: Option, m: BoatModels.Model, mods: BoatMods): Boolean {
        val eng = engineOf(m, mods)
        if (o.group == "prop") return true // interchangeable gameplay propeller adapters
        for (n in o.needs) when {
            n == "all" -> {}
            n == "outboard" -> if (eng.first.inboard) return false
            n == "inboard" -> if (!eng.first.inboard) return false
            n == "wood" -> if (!isWood(m)) return false
            n == "glass" -> if (isWood(m)) return false
            n == "twin" -> if (eng.second < 2) return false
            n.startsWith("engine_hp>=") -> if (eng.first.hp * eng.second < n.substringAfter(">=").toInt()) return false
        }
        return true
    }
    fun engineOf(m: BoatModels.Model, mods: BoatMods): Pair<Engine, Int> =
        (if (mods.engine == "stock") null else engine(mods.engine))?.let { it to mods.engineCount } ?: (stockEngine(m) to max(1, m.engines))

    /** Gameplay conversion targets, not real-world modification instructions. */
    fun unlockHp(e: Engine): Int = when {
        e.inboard -> (e.hp * 1.15f).roundToInt()
        e.hp == 20 -> 30
        e.hp == 25 -> 40
        e.hp == 40 -> 60
        else -> (e.hp * 1.15f).roundToInt()
    }
    fun unlockPrice(e: Engine, n: Int) = max(250, (e.hp * 18 * n))
    /** Preserve original physical dimensions when unlocked; the new power is calibration, not displacement. */
    fun powerFamily(e: Engine) = when { e.inboard -> "diesel"; e.hp <= 40 -> "compact"; e.hp >= 200 -> "large"; else -> "mid" }
    fun effectiveHp(e: Engine, mods: BoatMods) = if (mods.unlocked) unlockHp(e) else e.hp

    // ---------------------------------------------------------------- the numbers
    class Stats(val topKmh: Float, val t50: Float, val handling: Float, val hullHp: Float, val weightKg: Float, val fuelLh: Float,
                val rangeKm: Float, val reliability: Float, val noiseDb: Float, val hp: Int, val tankL: Float)

    private fun sumFx(m: BoatModels.Model, mods: BoatMods, key: String): Float {
        var s = 0f
        for ((id, lv) in mods.levels) { val o = option(id) ?: continue; if (lv > 0) s += o.at(key, lv) }
        return s
    }
    fun stats(m: BoatModels.Model, mods: BoatMods): Stats {
        val (e, n) = engineOf(m, mods)
        val hp = effectiveHp(e, mods) * n
        // the engine's weight against the formula BoatModels counts for the hull's own power
        // loadedKg counts BoatModels' own engine weight for this power: swap it for the real engines
        val extra = e.kg * n - BoatModels.engineKg(hp, m.engines) + sumFx(m, mods, "weight") + sumFx(m, mods, "tank") * 0.75f * 0.5f
        val baseTop = BoatModels.gameTopKmh(m, hp, extra)
        val wear = mods.engineWear.coerceIn(0f, 100f) / 100f
        val top = baseTop * (1f + sumFx(m, mods, "top") / 100f) * (1f - 0.12f * wear)
        val t50raw = BoatModels.secondsTo(m, hp, 50f, extra)
        val t50 = if (t50raw < 0f) -1f else t50raw / max(0.3f, 1f + sumFx(m, mods, "accel") / 100f) * (1f + 0.1f * wear)
        val handling = (m.handling + sumFx(m, mods, "handling")).coerceIn(0f, 100f)
        val hull = m.durability * 10f * (1f + sumFx(m, mods, "hull") / 100f)
        val weight = BoatModels.loadedKg(m, hp, extra)
        val fuel = 0.22f * hp * 0.6f * e.fuelK * (1f + sumFx(m, mods, "fuel") / 100f) * (1f + 0.15f * wear)
        val tank = m.tankL + sumFx(m, mods, "tank")
        val range = tank / max(0.5f, fuel) * top * 0.6f
        val rel = (e.reliability - (if (mods.unlocked) 5f else 0f) + sumFx(m, mods, "reliability") - 30f * wear + (if (mods.serviced) 4f else 0f)).coerceIn(5f, 100f)
        val noise = 62f + 9f * ln(max(1f, hp / 25f)) / ln(2f) + sumFx(m, mods, "noise") + (if (e.inboard) -4f else 0f)
        return Stats(top, t50, handling, hull, weight, fuel, range, rel, noise, hp, tank)
    }

    /** what the physics uses, relative to the starter as it comes (all 1 for it): top speed, pull, turning, and how
     *  much of a knock the hull takes (1 = as built, lower = tougher) */
    class Physics(val topK: Float, val thrustK: Float, val turnK: Float, val hullK: Float)
    fun physics(m: BoatModels.Model, mods: BoatMods): Physics {
        val base = BoatModels.physicsOf(m)
        if (mods.isStock()) return Physics(base.topK, base.thrustK, base.turnK, 1f)
        val s0 = stats(m, BoatMods()); val s = stats(m, mods)
        val topK = base.topK * s.topKmh / max(1f, s0.topKmh)
        val thrustK = if (s.t50 > 0f && s0.t50 > 0f) base.thrustK * (s0.t50 / s.t50).pow(0.6f) else base.thrustK * (s.hp.toFloat() / max(1, s0.hp)).pow(0.4f) * (1f + sumFx(m, mods, "accel") / 100f).coerceAtLeast(0.3f).pow(0.6f)
        val turnK = base.turnK * (0.7f + 0.6f * s.handling / 100f) / (0.7f + 0.6f * m.handling / 100f)
        val hullK = s0.hullHp / max(1f, s.hullHp)
        return Physics(topK.coerceIn(0.3f, 2.2f), thrustK.coerceIn(0.3f, 3f), turnK.coerceIn(0.6f, 1.5f), hullK.coerceIn(0.4f, 1.5f))
    }

    // ---------------------------------------------------------------- prices
    fun classK(m: BoatModels.Model) = 1f + m.price / 100000f
    fun sizeK(m: BoatModels.Model) = max(0.7f, m.lengthM / 6f)
    /** the price of the next step of an option (0 if it can't go further) */
    fun nextPrice(o: Option, mods: BoatMods): Int { val lv = mods.levels[o.id] ?: 0; return if (lv >= o.levels) 0 else o.price[min(lv, o.price.size - 1)] }
    /** an engine setup: list price of the engines, minus 35 % of the list price of what comes off (trade-in) */
    fun enginePrice(m: BoatModels.Model, mods: BoatMods, e: Engine, n: Int): Int {
        val (cur, cn) = engineOf(m, mods)
        val tradeIn = if (cur.id == "stock") (m.maxHp * 95) else cur.price * cn
        return max(0, e.price * n - (tradeIn * 0.35f).roundToInt())
    }
    class Damage(val hits: Int, val dents: Int, val glass: Boolean, val cowl: Boolean)
    fun repairHull(m: BoatModels.Model, d: Damage): Int = ((d.hits * (repair["hit"] ?: 380f) + d.dents * (repair["dent"] ?: 60f) +
        (if (d.glass) repair["glass"] ?: 280f else 0f) + (if (d.cowl) repair["cowl"] ?: 420f else 0f)) * classK(m)).roundToInt()
    /** nothing to do (under half a percent of wear) costs nothing; otherwise the yard's call-out plus the work */
    fun repairScratches(m: BoatModels.Model, mods: BoatMods) = if (mods.hullWear < 0.5f) 0 else
        (((repair["scratch_base"] ?: 45f) + mods.hullWear * (repair["scratch"] ?: 7f)) * classK(m) * sizeK(m)).roundToInt()
    fun repairEngine(m: BoatModels.Model, mods: BoatMods) = if (mods.engineWear < 0.5f) 0 else
        (((repair["engine_base"] ?: 90f) + mods.engineWear * (repair["engine"] ?: 10f)) * classK(m)).roundToInt()
    fun serviceFull(m: BoatModels.Model, mods: BoatMods, d: Damage) =
        ((repairHull(m, d) + repairScratches(m, mods) + repairEngine(m, mods)) * 0.9f + (repair["service"] ?: 180f) * classK(m)).roundToInt()
    fun paintPrice(m: BoatModels.Model, what: String, finish: Int = 0): Int {
        val base = (paintPrice[what] ?: 300) * (if (what == "hull" || what == "deck" || what == "antifouling") sizeK(m) else 1f)
        val f = finishes.getOrNull(finish)?.price ?: 0
        return (base + if (what == "hull") f * sizeK(m) else 0f).roundToInt()
    }
}

/** What is fitted to one boat: option levels, the engine, the paint, the wear. Saved as one line ("k=v;k=v"). */
class BoatMods {
    val levels = LinkedHashMap<String, Int>()
    var engine = "stock"; var engineCount = 1; var unlocked = false
    /** paint: colour index or -1 = as built */
    var hullColor = -1; var deckColor = -1; var stripe = 0; var stripeColor = -1; var finish = 0; var antifouling = -1
    var number = -1; var name = ""
    /** 0..100: scrapes on the paint, wear of the engine */
    var hullWear = 0f; var engineWear = 0f
    var serviced = false

    fun isStock() = levels.values.all { it <= 0 } && engine == "stock" && !unlocked && hullWear <= 0f && engineWear <= 0f
    fun level(id: String) = levels[id] ?: 0
    /** what is in a group (the fitted option's id, or null) */
    fun inGroup(group: String): String? = levels.entries.firstOrNull { it.value > 0 && WorkshopCatalog.option(it.key)?.group == group }?.key

    fun encode(): String {
        val sb = StringBuilder()
        for ((k, v) in levels) if (v > 0) sb.append("o.").append(k).append('=').append(v).append(';')
        sb.append("eng=").append(engine).append(';').append("engn=").append(engineCount).append(';').append("unl=").append(if (unlocked) 1 else 0).append(';')
        sb.append("hc=").append(hullColor).append(";dc=").append(deckColor).append(";st=").append(stripe).append(";sc=").append(stripeColor)
        sb.append(";fi=").append(finish).append(";af=").append(antifouling).append(";no=").append(number)
        sb.append(";nm=").append(name.replace(";", "").replace("=", "")).append(";hw=").append("%.2f".format(java.util.Locale.ROOT, hullWear))
        sb.append(";ew=").append("%.2f".format(java.util.Locale.ROOT, engineWear)).append(";sv=").append(if (serviced) 1 else 0)
        return sb.toString()
    }
    fun copy(): BoatMods = decode(encode())
    /** everything the boat's LOOK depends on, in one number (asked every frame: no strings). The wear is left out: it
     *  creeps up all the time you drive and changes nothing you see */
    fun lookKey(): Long {
        var h = levels.hashCode().toLong()
        h = h * 1000003L + engine.hashCode(); h = h * 1000003L + engineCount
        h = h * 1000003L + hullColor; h = h * 1000003L + deckColor; h = h * 1000003L + stripe; h = h * 1000003L + stripeColor
        h = h * 1000003L + finish; h = h * 1000003L + antifouling; h = h * 1000003L + number; h = h * 1000003L + name.hashCode()
        return h * 1000003L + (if (unlocked) 1 else 0)
    }
    companion object {
        fun decode(s: String?): BoatMods {
            val m = BoatMods(); if (s.isNullOrBlank()) return m
            for (part in s.split(';')) {
                val e = part.indexOf('='); if (e <= 0) continue
                val k = part.substring(0, e); val v = part.substring(e + 1)
                try {
                    when {
                        k.startsWith("o.") -> m.levels[k.substring(2)] = v.toInt()
                        k == "eng" -> m.engine = v; k == "engn" -> m.engineCount = v.toInt().coerceIn(1, 2)
                        k == "unl" -> m.unlocked = v == "1"
                        k == "hc" -> m.hullColor = v.toInt(); k == "dc" -> m.deckColor = v.toInt(); k == "st" -> m.stripe = v.toInt()
                        k == "sc" -> m.stripeColor = v.toInt(); k == "fi" -> m.finish = v.toInt(); k == "af" -> m.antifouling = v.toInt()
                        k == "no" -> m.number = v.toInt(); k == "nm" -> m.name = v.take(16)
                        k == "hw" -> m.hullWear = v.toFloat().coerceIn(0f, 100f); k == "ew" -> m.engineWear = v.toFloat().coerceIn(0f, 100f)
                        k == "sv" -> m.serviced = v == "1"
                    }
                } catch (e: NumberFormatException) { }
            }
            return m
        }
    }
}

/** Buying at the workshop: every purchase checks the boat, the price and the wallet, then saves the boat's fitting. */
object WorkshopShop {
    enum class Result { OK, NO_MONEY, NOT_FITTING, MAXED, NOTHING_TO_DO }
    private fun pay(w: BoatGarage.Wallet, euros: Int): Boolean { if (euros <= 0) return true; val c = euros * 100L; return w.cents() >= c && w.spend(c) }

    /** the next level of an option (an option of a group takes the group's other one off) */
    fun buyOption(boatId: String, o: WorkshopCatalog.Option, w: BoatGarage.Wallet): Result {
        val m = BoatModels.byId(boatId) ?: return Result.NOT_FITTING
        val mods = BoatGarage.modsOf(boatId).copy()
        if (!WorkshopCatalog.optionFits(o, m, mods)) return Result.NOT_FITTING
        val lv = mods.level(o.id); if (lv >= o.levels) return Result.MAXED
        val price = WorkshopCatalog.nextPrice(o, mods)
        if (!pay(w, price)) return Result.NO_MONEY
        if (o.group != o.id) mods.inGroup(o.group)?.let { if (it != o.id) mods.levels.remove(it) }
        mods.levels[o.id] = lv + 1
        BoatGarage.setMods(boatId, mods); return Result.OK
    }
    /** takes an option off (free: the yard keeps the part) */
    fun remove(boatId: String, id: String): Result {
        val mods = BoatGarage.modsOf(boatId).copy(); if (mods.level(id) <= 0) return Result.NOTHING_TO_DO
        mods.levels.remove(id); BoatGarage.setMods(boatId, mods); return Result.OK
    }
    fun buyEngine(boatId: String, e: WorkshopCatalog.Engine, n: Int, w: BoatGarage.Wallet): Result {
        val m = BoatModels.byId(boatId) ?: return Result.NOT_FITTING
        val mods = BoatGarage.modsOf(boatId).copy()
        if (WorkshopCatalog.setupsFor(m).none { it.first.id == e.id && it.second == n }) return Result.NOT_FITTING
        if (mods.engine == e.id && mods.engineCount == n) return Result.NOTHING_TO_DO
        if (!pay(w, WorkshopCatalog.enginePrice(m, mods, e, n))) return Result.NO_MONEY
        mods.engine = e.id; mods.engineCount = n; mods.engineWear = 0f; mods.unlocked = false
        // options the new engine can't take come off (a race propeller on a small motor)
        for (id in mods.levels.keys.toList()) { val o = WorkshopCatalog.option(id) ?: continue; if (!WorkshopCatalog.optionFits(o, m, mods)) mods.levels.remove(id) }
        BoatGarage.setMods(boatId, mods); return Result.OK
    }
    // A three-step abstract diagnostic game. Incorrect steps damage the fitted engine;
    // no actual mechanical instructions are simulated.
    fun unlock(boatId: String, expectedEngine: String, expectedCount: Int, mistakes: Int, w: BoatGarage.Wallet): Result {
        val m = BoatModels.byId(boatId) ?: return Result.NOT_FITTING
        val mods = BoatGarage.modsOf(boatId).copy()
        if (mods.engine != expectedEngine || mods.engineCount != expectedCount) return Result.NOT_FITTING
        if (mods.unlocked) return Result.MAXED
        val (e, n) = WorkshopCatalog.engineOf(m, mods)
        if (!pay(w, WorkshopCatalog.unlockPrice(e, n))) return Result.NO_MONEY
        mods.engineWear = (mods.engineWear + mistakes.coerceIn(0, 3) * 12f).coerceIn(0f, 100f)
        if (mistakes == 0) mods.unlocked = true
        BoatGarage.setMods(boatId, mods)
        return Result.OK
    }
    /** paint: [what] hull, deck, stripe, number, name, antifouling; [apply] sets the new values on the copy */
    fun buyPaint(boatId: String, what: String, finish: Int, w: BoatGarage.Wallet, apply: (BoatMods) -> Unit): Result {
        val m = BoatModels.byId(boatId) ?: return Result.NOT_FITTING
        val mods = BoatGarage.modsOf(boatId).copy(); val before = mods.encode()
        apply(mods); if (mods.encode() == before) return Result.NOTHING_TO_DO
        if (!pay(w, WorkshopCatalog.paintPrice(m, what, finish))) return Result.NO_MONEY
        if (what == "hull") mods.hullWear = 0f
        BoatGarage.setMods(boatId, mods); return Result.OK
    }
    enum class Fix { HULL, SCRATCHES, ENGINE, SERVICE }
    fun repairPrice(boatId: String, fix: Fix, d: WorkshopCatalog.Damage): Int {
        val m = BoatModels.byId(boatId) ?: return 0; val mods = BoatGarage.modsOf(boatId)
        return when (fix) {
            Fix.HULL -> WorkshopCatalog.repairHull(m, d); Fix.SCRATCHES -> WorkshopCatalog.repairScratches(m, mods)
            Fix.ENGINE -> WorkshopCatalog.repairEngine(m, mods); Fix.SERVICE -> WorkshopCatalog.serviceFull(m, mods, d)
        }
    }
    /** a repair: true when paid (the caller then mends the live boat: dents, glass, cowl) */
    fun repair(boatId: String, fix: Fix, d: WorkshopCatalog.Damage, w: BoatGarage.Wallet): Result {
        val price = repairPrice(boatId, fix, d)
        val mods = BoatGarage.modsOf(boatId).copy()
        val nothing = when (fix) {
            Fix.HULL -> d.hits == 0 && d.dents == 0 && !d.glass && !d.cowl
            Fix.SCRATCHES -> mods.hullWear < 0.5f; Fix.ENGINE -> mods.engineWear < 0.5f
            Fix.SERVICE -> false
        }
        if (nothing) return Result.NOTHING_TO_DO
        if (!pay(w, price)) return Result.NO_MONEY
        when (fix) {
            Fix.SCRATCHES -> mods.hullWear = 0f; Fix.ENGINE -> mods.engineWear = 0f
            Fix.SERVICE -> { mods.hullWear = 0f; mods.engineWear = 0f; mods.serviced = true }
            Fix.HULL -> {}
        }
        BoatGarage.setMods(boatId, mods); return Result.OK
    }
}

