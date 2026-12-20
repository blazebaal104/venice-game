// The boats you can own: the free starter and the eleven you can buy (Blender models in tools/blender/boats/venice,
// one script each), their prices, where they are sold and what the hull itself is like. Pure data + the performance
// maths, no drawing and no Android, so the shop, the physics and the tests all read the same numbers.
//
// The hull and the engine are separate things: a boat is sold without its outboard (motors are their own catalogue,
// to come), and its performance is worked out from the pair:
//   real top speed   Crouch's planing formula, mph = C / sqrt(lb per hp), C from the hull's type (heavy traditional
//                    wood ~125 .. racing step hull ~210), weight = hull + outboard(s) + two people + half the fuel
//   game top speed   the game is faster than life: game = 140 km/h x (real / starter real)^0.6, so the starter with its
//                    old 115 hp keeps today's 140 km/h and the others spread out around it without going silly
//                    (the Albatro with 800 hp lands near 210 km/h, not 280)
//   acceleration     a small time-stepped run: prop thrust (static pull, then power over speed) against drag that
//                    grows with the square of the speed and humps while the hull climbs onto the plane
// The ratings (0..100) are the hull's character and feed the physics later: handling = turn rate, stability = less
// roll and pitch, waves = less speed lost in chop, grip = less side-slip, durability = damage taken per knock.
package com.blazebaal.venice.core

import kotlin.math.*

object BoatModels {
    /** where a boat is sold: a quay on the water the player drives up to (game metres, x east, y north) */
    class Shop(val id: String, val name: String, val blurb: String, val x: Float, val y: Float)

    class Model(
        val id: String,
        val name: String,
        /** what it is, one line for the shop card */
        val blurb: String,
        /** euros, hull only (0 = the boat you start with) */
        val price: Int,
        val shop: String,
        /** tools/blender/boats/venice/<mesh>.py builds it ("" = the starter's boat.mesh) */
        val mesh: String,
        val lengthM: Float, val beamM: Float,
        /** dry hull, kg, without engine, people or fuel */
        val hullKg: Float,
        /** the most power the transom is rated for (two engines on the big ones) */
        val maxHp: Int,
        val engines: Int,
        /** Crouch constant of the hull type */
        val crouch: Float,
        val draftCm: Int, val tankL: Int,
        val handling: Int, val stability: Int, val waves: Int, val grip: Int, val durability: Int,
        /** 1..10, how big a wake it throws */
        val wake: Int,
        /** the outboard it can carry without a licence (40 hp in Italy), shown in the shop */
        val licenceFree: Boolean = maxHp <= 40,
    )

    val SHOPS = listOf(
        Shop("sacca_fisola", "Cantiere di Sacca Fisola", "Barche in legno, nuove e usate", -1802f, -556f),
        Shop("tronchetto", "Usato del Tronchetto", "Barche da lavoro e barchini", -2315f, 825f),
        Shop("murano", "Nautica Murano", "Open in vetroresina", 1208f, 2072f),
        Shop("sant_elena", "Marina di Sant'Elena", "Sportive e di lusso", 1698f, -956f),
    )

    val STARTER = Model("starter", "Runabout di partenza", "La barca con cui cominci.", 0, "", "",
        5.5f, 1.8f, 700f, 115, 1, 160f, 30, 70, 70, 60, 55, 65, 60, 5)

    /** in shop order: cheapest first */
    val FOR_SALE = listOf(
        Model("topetta", "Topetta (usata)", "Vecchia topa piccola in legno: costa poco, consuma poco, balla tanto.", 2500, "sacca_fisola", "topetta",
            5.6f, 1.55f, 420f, 25, 1, 135f, 20, 25, 72, 35, 30, 45, 40, 3),
        Model("cofano", "Cofano Spazio 520", "La \"macchina\" dei veneziani: larga, stabile, robusta.", 8500, "tronchetto", "cofano520",
            5.2f, 2.0f, 600f, 70, 1, 140f, 30, 50, 72, 70, 55, 65, 70, 5),
        Model("topa", "Topa", "Legno verniciato, verde inglese, salotto e prendisole: la più elegante dei rii.", 12000, "sacca_fisola", "topa",
            7.0f, 2.05f, 1150f, 40, 1, 125f, 25, 60, 58, 88, 62, 55, 68, 6),
        Model("montauk", "Boston Whaler Montauk 170", "Inaffondabile: la più robusta di tutte.", 15000, "murano", "montauk170",
            5.18f, 2.11f, 690f, 115, 1, 150f, 28, 75, 76, 85, 70, 70, 95, 5),
        Model("selemar", "Selemar 570 Open", "Open con consolle e bimini: comoda e onesta.", 17000, "murano", "selemar570",
            5.7f, 2.25f, 760f, 115, 1, 150f, 32, 90, 66, 80, 72, 70, 75, 6),
        Model("barchino", "Barchino veneziano", "Leggerissimo e nervoso: il razzo dei ragazzi della laguna.", 21000, "tronchetto", "barchino",
            5.1f, 1.75f, 380f, 115, 1, 160f, 25, 40, 88, 40, 40, 62, 55, 4),
        Model("adriatic", "Adriatic 19.5", "Sportiva da laguna, bianca e blu acciaio.", 25000, "murano", "adriatic195",
            5.9f, 2.2f, 800f, 150, 1, 155f, 35, 100, 74, 75, 72, 72, 70, 6),
        Model("shadow", "Ranieri Shadow 19", "Bowrider nero e rosso, aggressivo in curva.", 33000, "sant_elena", "shadow19",
            5.7f, 2.25f, 850f, 175, 1, 170f, 38, 110, 86, 65, 70, 82, 65, 7),
        Model("asmarine", "AS Marine 580", "Prua dritta, coperta in teak, prendisole enorme.", 45000, "sant_elena", "asmarine580",
            5.8f, 2.25f, 980f, 150, 1, 155f, 40, 120, 72, 82, 76, 75, 78, 6),
        Model("keylargo", "Sessa Key Largo 27", "La più comoda in mare aperto. Nei rii è larga e fa onde enormi.", 98000, "sant_elena", "keylargo27",
            7.8f, 2.64f, 2400f, 500, 2, 170f, 55, 400, 66, 92, 92, 80, 88, 9),
        Model("albatro", "Albatro 28 Race", "Barca da corsa: la più veloce che esista in laguna. Fragile.", 185000, "sant_elena", "albatro28race",
            8.5f, 2.3f, 2300f, 800, 2, 210f, 60, 450, 90, 60, 86, 92, 60, 10),
    )
    val ALL = listOf(STARTER) + FOR_SALE
    fun byId(id: String) = ALL.firstOrNull { it.id == id }
    fun shop(id: String) = SHOPS.first { it.id == id }
    fun soldAt(shopId: String) = FOR_SALE.filter { it.shop == shopId }

    // ---- performance with a given engine power
    /** outboard weight, kg (one engine, or the pair on twin-engine boats) */
    fun engineKg(hp: Int, engines: Int) = if (engines > 1) engines * (0.62f * hp / engines + 90f) else 0.62f * hp + 70f
    /** everything that floats: hull, engine(s), two people, half a tank of fuel */
    fun loadedKg(m: Model, hp: Int, extraKg: Float = 0f) = m.hullKg + engineKg(hp, m.engines) + 160f + m.tankL * 0.5f * 0.75f + extraKg
    /** real top speed, km/h (Crouch) */
    fun realTopKmh(m: Model, hp: Int = m.maxHp, extraKg: Float = 0f): Float {
        val lbPerHp = loadedKg(m, hp, extraKg) * 2.2046f / hp
        return m.crouch / sqrt(lbPerHp) * 1.609f
    }
    /** the game's top speed, km/h: the same spread, compressed round the starter's 140 */
    fun gameTopKmh(m: Model, hp: Int = m.maxHp, extraKg: Float = 0f): Float =
        140f * (realTopKmh(m, hp, extraKg) / realTopKmh(STARTER, STARTER.maxHp)).pow(0.6f)
    /** the speed the hull gets onto the plane, km/h */
    fun planingKmh(m: Model) = 0.85f * sqrt(9.81f * m.lengthM) * 3.6f
    /** seconds from rest to [kmh] (real scale), or -1 if it never gets there */
    fun secondsTo(m: Model, hp: Int, kmh: Float, extraKg: Float = 0f): Float {
        val mass = loadedKg(m, hp, extraKg)
        val vmax = realTopKmh(m, hp, extraKg) / 3.6f
        val p = hp * 745.7f * 0.55f
        val pull = hp * 2.6f * 9.81f
        val k = p / (vmax * vmax * vmax)
        val vp = planingKmh(m) / 3.6f
        val target = kmh / 3.6f
        var v = 0f; var t = 0f; val dt = 0.01f
        while (t < 60f) {
            if (v >= target) return t
            val thrust = min(pull * (1f + v / 4f), p / max(v, 0.1f))
            val hump = 1f + 0.7f * exp(-((v - vp * 0.8f) / (vp * 0.35f)).pow(2))
            val a = (thrust - k * v * v * hump) / mass
            if (a <= 1e-3f) return -1f
            v += a * dt; t += dt
        }
        return -1f
    }

    // ---- the shop's spec card and the physics of the boat you drive
    /** the class shown in the showroom */
    fun classOf(m: Model): String = when {
        m.id == "starter" -> "Runabout"
        m.id in setOf("topetta", "topa") -> "Tradizionale in legno"
        m.id == "cofano" -> "Barca da lavoro"
        m.id in setOf("montauk", "selemar") -> "Open da laguna"
        m.id == "barchino" -> "Barchino veneziano"
        m.id in setOf("adriatic", "shadow", "asmarine") -> "Sportiva"
        m.id == "keylargo" -> "Cabinato di lusso"
        else -> "Offshore da corsa"
    }
    /** people on board */
    fun seatsOf(m: Model): Int = when (m.id) {
        "topetta" -> 4; "cofano" -> 6; "topa" -> 6; "montauk" -> 6; "selemar" -> 6; "barchino" -> 4
        "adriatic" -> 7; "shadow" -> 7; "asmarine" -> 8; "keylargo" -> 10; "albatro" -> 6; else -> 5
    }
    /** what the transom carries in the game (shown, not sold separately yet) */
    fun engineOf(m: Model): String = if (m.engines > 1) "${m.engines} x ${m.maxHp / m.engines} cv fuoribordo" else "${m.maxHp} cv fuoribordo"
    /** seconds from rest to [kmh] in the game itself (core/Boat's thrust and drag with this boat's physics, trimmed
     *  right, flat water): what the showroom shows; -1 if it never gets there */
    fun gameSecondsTo(m: Model, kmh: Float): Float {
        val ph = physicsOf(m)
        val top = 38.9f * ph.topK
        val dragK = (9.4f * ph.thrustK * 0.8f - 0.06f * top) / (top * top)
        val target = kmh / 3.6f
        var v = 0f; var t = 0f; val dt = 1f / 120f
        while (t < 60f) {
            if (v >= target) return t
            val thrust = 9.4f * ph.thrustK * (1.15f - 0.35f * (v / top).coerceIn(0f, 1f))
            v += (thrust - dragK * v * v - 0.06f * v) * dt; t += dt
        }
        return -1f
    }
    /** game physics for a boat, relative to the starter (all 1 for it): top speed, thrust, turn rate */
    class Physics(val topK: Float, val thrustK: Float, val turnK: Float)
    fun physicsOf(m: Model): Physics {
        if (m.id == "starter") return Physics(1f, 1f, 1f)
        val topK = gameTopKmh(m) / 140f
        // pull: how much sooner (or later) it gets to 40 km/h than the starter, softened; slow old hulls that
        // never reach 40 compare at 20
        val t40 = secondsTo(m, m.maxHp, 40f)
        val thrustK = if (t40 > 0f) (secondsTo(STARTER, STARTER.maxHp, 40f) / t40).pow(0.6f)
            else (secondsTo(STARTER, STARTER.maxHp, 20f) / max(0.1f, secondsTo(m, m.maxHp, 20f))).pow(0.6f)
        val turnK = (0.7f + 0.6f * m.handling / 100f) / (0.7f + 0.6f * STARTER.handling / 100f)
        return Physics(topK, thrustK.coerceIn(0.45f, 2.4f), turnK.coerceIn(0.7f, 1.3f))
    }
}
