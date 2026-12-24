// The boats of the forces of order that aren't the player's: which kinds there are (tools/procedural/police.py), where they lie tied up, which boats
// of the city's timetable are theirs, and who stands where aboard. The boat you drive yourself is another matter (render/PoliceScene).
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

    /** the timetable's boats that are theirs: loop -> model. Each is no longer and no wider than the hull the loop was sailed with, so it passes
     *  wherever that one did and nothing has to be made again */
    val patrols: Map<Int, String> = mapOf(93 to "polizia_locale", 68 to "polizia_locale", 196 to "polizia_locale", 145 to "polizia", 32 to "polizia", 41 to "carabinieri", 201 to "carabinieri",
        136 to "guardia_finanza", 189 to "polizia_rib", 22 to "polizia_moto", 110 to "polizia_moto", 71 to "polizia_tender")
    /** the police boat that sails loop [id] instead of [made], or null */
    fun sails(cat: BoatCatalog, id: Int, made: BoatCatalog.Variant): BoatCatalog.Variant? { val m = patrols[id] ?: return null; val v = cat.byModel(m) ?: return null; return if (v.len <= made.len + 0.01f && v.beam <= made.beam + 0.01f) v else null }

    /** where they stand or sit: stand (1) or sit (0), x, y, the deck's or the seat's height, heading */
    private val CREW = mapOf(
        "polizia_locale" to floatArrayOf(1f, -1.47f, -0.42f, 0.34f, 0f, 1f, -1.47f, 0.44f, 0.34f, 0f), "polizia" to floatArrayOf(1f, -1.78f, -0.38f, 0.42f, 0f, 1f, -1.78f, 0.46f, 0.42f, 0f),
        "carabinieri" to floatArrayOf(1f, -2.66f, -0.42f, 0.45f, 0f, 1f, -2.66f, 0.45f, 0.45f, 0f), "guardia_finanza" to floatArrayOf(1f, -5.0f, 0.35f, 1.10f, 0f, 1f, -5.1f, -0.45f, 1.10f, 0.5f),
        "polizia_rib" to floatArrayOf(0f, -0.76f, 0.36f, 0.93f, 0f, 0f, -0.76f, -0.36f, 0.93f, 0f, 0f, -1.56f, 0.36f, 0.93f, 0f), "polizia_moto" to floatArrayOf(0f, -0.42f, 0f, 0.80f, 0f), "polizia_tender" to floatArrayOf(0f, -0.62f, 0.12f, 0.38f, 0f, 0f, 0.55f, -0.1f, 0.38f, 0f))
    fun crew(v: BoatCatalog.Variant, who: List<NpcCatalog.Type>): List<NpcBoats.Rider>? { val c = CREW[v.model] ?: return null; return List(c.size / 5) { val o = it * 5; NpcBoats.Rider(c[o] > 0.5f, c[o + 1], c[o + 2], c[o + 3], c[o + 4], who[it % who.size]) } }
}
