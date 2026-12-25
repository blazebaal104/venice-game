// The boats of the forces of order that aren't the player's: which kinds there are (tools/procedural/police.py), where they lie tied up, which kinds
// go about in the traffic, and who stands where aboard. The boat you drive yourself is another matter (render/PoliceScene).
package com.blazebaal.venice.core

import kotlin.math.*

object PoliceFleet {
    /** a model of the catalogue that belongs to them */
    fun isPolice(model: String) = model.startsWith("polizia") || model == "carabinieri" || model.startsWith("guardia_")

    /** a berth of their own: x, y, heading in the world (baker/PoliceBerths finds them, "police boats" in the tests holds them to it) */
    class Berth(val model: String, val x: Float, val y: Float, val h: Float, val where: String)
    val berths: List<Berth> = listOf(
        Berth("guardia_pattugliatore", 399.15f, -362.88f, 0.3805f, "San Giorgio"),          // at anchor in the basin
        Berth("polizia_squalo", -2081.07f, 105.11f, -2.2119f, "Santa Marta"),
        Berth("polizia_squalo", 892.92f, 128.68f, -1.9810f, "Arsenale"),
        Berth("carabinieri", 518.65f, -31.76f, -0.1415f, "Riva degli Schiavoni"),
        Berth("polizia", -1460.22f, 606.56f, 0.9141f, "Piazzale Roma"),
        Berth("polizia", 61.74f, 195.03f, -2.4898f, "San Marco"),
        Berth("guardia_finanza", -1481.82f, -622.50f, 2.7663f, "Giudecca"),
        Berth("polizia_rib", -2240.58f, 844.73f, 0.1366f, "Tronchetto"),
        Berth("polizia_moto", -2192.78f, 959.60f, 2.5932f, "Tronchetto"),
        Berth("polizia_tender", -2295.65f, 772.13f, -3.0716f, "Tronchetto"),
        Berth("polizia_moto", -2252.84f, 995.66f, 2.6559f, "Tronchetto"),
        Berth("polizia_tender", 425.97f, 331.16f, -1.5722f, "San Lorenzo"),
        Berth("polizia_locale", -242.87f, 479.64f, 1.1498f, "Rialto"),
        Berth("polizia_locale", 1313.49f, 2338.71f, 1.4439f, "Murano"),
        Berth("polizia_rib", 437.21f, -30.50f, -1.7116f, "San Zaccaria"),
        Berth("guardia_costiera", -1325.78f, -387.73f, -0.3610f, "Zattere"),
        Berth("carabinieri", 1889.91f, -1024.62f, -0.2206f, "Lido"))

    /** the kinds that go about in the traffic, the common ones more often */
    val patrols: List<String> = listOf("polizia_locale", "polizia_locale", "polizia_locale", "polizia", "polizia", "carabinieri", "carabinieri", "guardia_finanza", "polizia_rib", "polizia_moto", "polizia_moto", "polizia_tender")
    /** the police boat that is number [id] of the traffic, or null: one in thirty is theirs */
    fun sails(cat: BoatCatalog, id: Int): BoatCatalog.Variant? = if ((id * 31 + id / 24) % 30 != 7) null else cat.byModel(patrols[(id / 24) % patrols.size])

    /** where they stand or sit: stand (1) or sit (0), x, y, the deck's or the seat's height, heading */
    private val CREW = mapOf(
        "polizia_locale" to floatArrayOf(1f, -1.47f, -0.42f, 0.34f, 0f, 1f, -1.47f, 0.44f, 0.34f, 0f), "polizia" to floatArrayOf(1f, -1.78f, -0.38f, 0.42f, 0f, 1f, -1.78f, 0.46f, 0.42f, 0f),
        "carabinieri" to floatArrayOf(1f, -2.66f, -0.42f, 0.45f, 0f, 1f, -2.66f, 0.45f, 0.45f, 0f), "guardia_finanza" to floatArrayOf(1f, -5.0f, 0.35f, 1.10f, 0f, 1f, -5.1f, -0.45f, 1.10f, 0.5f),
        "polizia_rib" to floatArrayOf(0f, -0.76f, 0.36f, 0.93f, 0f, 0f, -0.76f, -0.36f, 0.93f, 0f, 0f, -1.56f, 0.36f, 0.93f, 0f), "polizia_moto" to floatArrayOf(0f, -0.42f, 0f, 0.80f, 0f), "polizia_tender" to floatArrayOf(0f, -0.62f, 0.12f, 0.38f, 0f, 0f, 0.55f, -0.1f, 0.38f, 0f))
    fun crew(v: BoatCatalog.Variant, who: List<NpcCatalog.Type>, r: java.util.Random): List<NpcBoats.Rider>? { if (isPolice(v.model)) BoatLayout.of(v.model)?.let { b -> val m = kotlin.math.min(b.max, NpcBoats.MOST); return NpcBoats.places(v, b, who, if (m < 3) 1 + r.nextInt(m) else 2 + r.nextInt(m - 1), r) }; val c = CREW[v.model] ?: return null; return List(c.size / 5) { val o = it * 5; NpcBoats.Rider(c[o] > 0.5f, c[o + 1], c[o + 2], c[o + 3], c[o + 4], who[it % who.size]) } }
}
