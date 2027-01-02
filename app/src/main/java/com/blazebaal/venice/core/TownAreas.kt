// The parts of the lagoon whose quays are alive (tools/town): each its own plan of who walks where (assets/town/plan_*.bin), read when one comes near. Pure.
package com.blazebaal.venice.core

import kotlin.math.*

object TownAreas {
    /** metres: the corner, how wide, how high (a plan's places are in 1/24 m of 16 bits: 2.7 km at most) */
    class Area(val name: String, val x0: Float, val y0: Float, val w: Int, val h: Int) {
        fun holds(x: Float, y: Float, rim: Float = 0f) = x in x0 + rim..x0 + w - rim && y in y0 + rim..y0 + h - rim
        fun far(x: Float, y: Float) = hypot(max(0f, max(x0 - x, x - x0 - w)), max(0f, max(y0 - y, y - y0 - h)))
    }
    val ALL = listOf(Area("centro", -1500f, -760f, 2140, 2320), Area("giudecca", -1960f, -1240f, 2200, 620), Area("murano", 580f, 1860f, 1140, 1060), Area("lido", 2150f, -2080f, 750, 500), Area("nord", 4740f, 5200f, 2050, 2450))
    /** the middle of the Canale della Giudecca: south of it the island counts, north of it the city */
    private val MID = floatArrayOf(-1960f, -480f, -1440f, -485f, -1000f, -640f, -600f, -760f, -100f, -600f, 250f, -470f)
    private fun giudecca(x: Float, y: Float): Boolean { if (x < MID[0] || x > MID[MID.size - 2]) return false; var i = 0; while (i < MID.size - 4 && MID[i + 2] < x) i += 2; return y < MID[i + 1] + (MID[i + 3] - MID[i + 1]) * (x - MID[i]) / (MID[i + 2] - MID[i]) }
    /** the one round here, or none within [reach] */
    fun near(x: Float, y: Float, reach: Float): Area? = (if (giudecca(x, y)) ALL[1] else ALL.minByOrNull { it.far(x, y) })?.takeIf { it.far(x, y) < reach }
    /** what of an area is ours to fill: not the cemetery, not the Navy's Arsenal, not Piazzale Roma's garages */
    fun ours(x: Float, y: Float): Boolean = when { giudecca(x, y) -> true; ALL[0].holds(x, y) -> !(x > 200 && y > 1100) && !(x > 330 && y < -300) && !(x < -1380 && y > -330 && y < 560) && !(x > 200 && y > 1080 - 0.80f * (x - 60) - 190); else -> true }
}
