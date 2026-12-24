// The two police stations as places: the headquarters of the Polizia locale on the Tronchetto and the commissariato of San Marco on the
// Fondamenta San Lorenzo. Where they stand, their doors, the launch's berth, the berths of the seized boats, what a boat bumps into.
// The models are landmarks (assets/landmarks/landmarks.txt, tools/blender/jobs/police_stations.py); what happens there is up to the job.
//
// A site's frame is its pontoon's: x along the quay, y out to the water, the origin on the quay's edge, angles from x.
package com.blazebaal.venice.core

import kotlin.math.*

object Station {
    /** [launch]: x, y, turn of the launch alongside; [seized]: the same for each of the boats held there; [door]: the entrance, WORLD; [solid]: x, y, half
     *  length, half width of what stands in the water; [step]: where you step ashore from the launch */
    class Site(val id: String, val name: String, val where: String, val x: Float, val y: Float, deg: Float, val launch: FloatArray, val seized: List<FloatArray>, val door: FloatArray, val step: FloatArray, private val solid: List<FloatArray>) {
        val rot = Math.toRadians(deg.toDouble()).toFloat(); private val c = cos(rot); private val s = sin(rot)
        fun wx(lx: Float, ly: Float) = x + c * lx - s * ly
        fun wy(lx: Float, ly: Float) = y + s * lx + c * ly
        /** a berth in the world: x, y, heading */
        fun world(b: FloatArray) = floatArrayOf(wx(b[0], b[1]), wy(b[0], b[1]), rot + b[2])
        /** for the boats' collisions: [x, y, rotation, half length, half width] */
        fun blocks() = solid.map { floatArrayOf(wx(it[0], it[1]), wy(it[0], it[1]), rot, it[2], it[3]) }
    }
    private fun f(vararg v: Float) = v
    /** the launches' berths of a site, one for each officer: the launch's own, those off the pontoon's ends and along the quay, then whatever free water there is
     *  farther on ([world] tells). x, y, turn in the site's frame; the same list on every phone */
    fun berths(s: Site, world: WorldMap?): List<FloatArray> { spots[s]?.let { return it }; val l = ArrayList<FloatArray>(); l.add(s.launch); for (x in if (s === HQ) floatArrayOf(18.7f, -17.9f, 27.9f, -27.1f) else floatArrayOf(-15.5f, 33.2f, -24.8f, 42.4f)) l.add(f(x, if (s === HQ) 2.5f else if (x < -20f || x > 40f) 2.7f else 2.1f, 0f)); if (world == null) return l
        fun free(x: Float, y: Float): Boolean { for (i in -5..5) for (j in -1..1) { val a = s.wx(x + i, y + j * 1.5f); val b = s.wy(x + i, y + j * 1.5f); if (world.solid(a, b) > 0.05f || world.marsh(a, b) > 0.05f) return false }; return l.none { abs(it[0] - x) < 9.2f && abs(it[1] - y) < 3.6f } && s.seized.none { abs(it[0] - x) < 9f && abs(it[1] - y) < 8f } }
        for (y in floatArrayOf(2.2f, 7f, 11f, 15f)) for (k in 0..22) for (g in intArrayOf(1, -1)) { val x = g * (4f + k * 4.6f); if (l.size < 40 && free(x, y)) l.add(f(x, y, 0f)) }
        spots = spots + (s to l); return l }
    @Volatile private var spots: Map<Site, List<FloatArray>> = emptyMap()
    /** somebody's launch lies in the main berth of this site: the one painted there is away */
    @Volatile var used = BooleanArray(2)
    private val Q = PI.toFloat() / 2f
    val HQ = Site("police_hq", "Comando della Polizia locale", "Tronchetto", -2215.49f, 971.71f, -31f, f(8.5f, 5.95f, 0f), listOf(f(-3.4f, 8.2f, -Q), f(-7.2f, 8.2f, -Q), f(-11.0f, 8.2f, -Q)),
        f(-2288.4f, 992.1f), f(8.5f, 3.4f), listOf(f(-6.6f, 2.1f, 6.9f, 2.3f), f(7.1f, 2.1f, 6.9f, 2.3f), f(-13.1f, 11.7f, 0.5f, 0.5f), f(-9.1f, 11.7f, 0.5f, 0.5f), f(-5.1f, 11.7f, 0.5f, 0.5f), f(-1.4f, 11.7f, 0.5f, 0.5f)))
    val SAN_MARCO = Site("police_sl", "Commissariato San Marco", "Fondamenta San Lorenzo", 412.95f, 311f, -87.64f, f(-5f, 3.95f, 0f), listOf(f(9f, 1.45f, 0f), f(16.5f, 1.45f, 0f), f(24f, 1.45f, 0f)),
        f(408.6f, 317.8f), f(-5f, 1.5f), listOf(f(-5f, 1.1f, 6.1f, 1.25f), f(12.75f, 2.55f, 0.2f, 0.2f), f(20.25f, 2.55f, 0.2f, 0.2f)))
    val sites = listOf(HQ, SAN_MARCO)
    /** you are on duty: the launches are out (the renderer says so) */
    @Volatile var duty = false
    /** who lies there when nobody needs the berth: site, berth (-1 the launch's), the boat's model, which of its paints. The launches are out when you are on duty */
    class Guest(val site: Site, val berth: Int, val model: String, val nth: Int)
    /** the boat last seized and brought to each site: its variant in the catalogue, -1 none */
    @Volatile var keep = intArrayOf(-1, -1)
    /** the berth kept free for it */
    private val spare = intArrayOf(1, 2); fun spare(site: Int) = spare[site]
    /** a boat is being towed there (core/net/Tows): the berth is free for it */ @Volatile var due = BooleanArray(2)
    /** what a stopped boat is in the catalogue: its own when it came out of the traffic, else one of its make; -1: too long for the berths */
    fun variant(cat: BoatCatalog, pose: FloatArray?, model: String, seed: Long): Int { val v = pose?.getOrNull(3)?.toInt()?.let { cat.variants.getOrNull(it) } ?: cat.variants.filter { it.model == model || it.base == model }.let { l -> if (l.isEmpty()) null else l[Math.floorMod(seed, l.size.toLong()).toInt()] } ?: return -1; return if (v.len <= 7.2f && v.beam <= 2.7f && v.propulsion != "row") v.id else -1 }
    val guests = listOf(Guest(HQ, -1, "polizia_locale", 0), Guest(HQ, 0, "barchino", 3), Guest(HQ, 2, "rib", 2), Guest(SAN_MARCO, -1, "polizia", 0), Guest(SAN_MARCO, 0, "barchino", 11), Guest(SAN_MARCO, 1, "rib", 7))
    /** the guests as moored boats (x, y, heading, variant) */
    fun moored(cat: BoatCatalog, duty: Boolean): List<FloatArray> = guests.mapNotNull { g -> if (g.berth < 0 && (duty || used[sites.indexOf(g.site)])) return@mapNotNull null; val l = cat.variants.filter { it.model == g.model && (g.berth < 0 || it.len < 6.6f) }; if (l.isEmpty()) return@mapNotNull null
        val q = g.site.world(if (g.berth < 0) g.site.launch else g.site.seized[g.berth]); floatArrayOf(q[0], q[1], q[2], l[g.nth % l.size].id.toFloat()) } + sites.indices.mapNotNull { i -> val v = keep.getOrElse(i) { -1 }; if (due[i] || v < 0 || v >= cat.variants.size) null else { val q = sites[i].world(sites[i].seized[spare[i]]); floatArrayOf(q[0], q[1], q[2], v.toFloat()) } }
    fun nearest(x: Float, y: Float) = sites.minByOrNull { hypot(it.x - x, it.y - y) }!!
    fun blocks() = sites.flatMap { it.blocks() }
}
