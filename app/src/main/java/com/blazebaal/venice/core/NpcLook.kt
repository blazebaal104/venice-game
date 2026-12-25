// Who a boat of the traffic is: the hull, the paint, the people aboard and how they drive all follow from its number, so every phone sees the same
// boat without being told more than the number. A number belongs to an hour of the day (its remainder by 24): the people that hour has.
package com.blazebaal.venice.core

import java.util.Random

class NpcLook(val id: Int, val variant: BoatCatalog.Variant, /** what is drawn (NpcBoats' layout), place and speed left open */ val pose: FloatArray, /** 0 calm, 1 ordinary, 2 in a hurry */ val style: Int, val pace: Float, /** opens right up in the lagoon */ val flat: Boolean, val rowing: Boolean) {
    val halfLen = variant.len / 2; val halfBeam = variant.beam / 2; val speeds = NpcBoats.SPEED[variant.base] ?: NpcBoats.SPEED["barchino"]!!
    /** the speed it thinks fit where the water is [w] metres wide */
    fun speed(w: Float): Float {
        if (rowing) return 1.3f * pace
        val lagoon = if (flat) speeds.lagoon else speeds.lagoon * .55f + speeds.canal * .45f; val rio = speeds.rio * (if (style == 2) 1.2f else if (style == 0) .85f else 1f); val canal = speeds.canal * (if (style == 0) .8f else if (style == 2) 1.5f else 1f)
        return pace * when { w < 12f -> rio; w < 22f -> rio + (canal - rio) * (w - 12f) / 10f; w < 80f -> canal; w < 110f -> canal + (lagoon - canal) * (w - 80f) / 30f; else -> lagoon }
    }
    companion object {
        const val MOST = 60000
        private var usable: Map<String, List<BoatCatalog.Variant>> = emptyMap(); private var of: BoatCatalog? = null
        /** one boat in thirty or so belongs to the forces of order */
        fun make(cat: BoatCatalog, id: Int): NpcLook {
            val list = synchronized(this) { if (of !== cat) { of = cat; usable = cat.variants.filter { !it.covered && it.base in NpcBoats.SPEED && !PoliceFleet.isPolice(it.model) && (BoatLayout.of(it.model)?.let { l -> NpcBoats.steers(it, l) } ?: true) }.groupBy { it.base } }; usable }
            val r = Random(id * 7919L + 17L); r.nextInt(); val hour = id % 24; var type = NpcCatalog.pick(hour, r); var k = 0
            while (k++ < 60 && NpcCatalog.boatsFor(type.role).none { it.first in list }) type = NpcCatalog.pick((6 + k) % 24, r)
            val made = NpcCatalog.boatsFor(type.role).filter { it.first in list }; var x = r.nextFloat() * made.sumOf { (it.second * (NpcBoats.MIX[it.first] ?: .03f)).toDouble() }.toFloat(); var base = made.lastOrNull()?.first ?: "barchino"
            for ((b, w) in made) { x -= w * (NpcBoats.MIX[b] ?: .03f); if (x < 0f) { base = b; break } }
            val v = PoliceFleet.sails(cat, id) ?: list[base]!!.let { it[r.nextInt(it.size)] }
            val aboard = PoliceFleet.crew(v, listOf(type, NpcCatalog.pick(hour, r)), r) ?: NpcBoats.seat(v, type, r); val p = FloatArray(6 + aboard.size * NpcBoats.RIDER_F); p[3] = v.id.toFloat(); p[5] = aboard.size.toFloat()
            for ((i, q) in aboard.withIndex()) { val b = 6 + i * NpcBoats.RIDER_F; p[b] = if (q.stand) 1f else 0f; p[b + 1] = q.x; p[b + 2] = q.y; p[b + 3] = q.z; p[b + 4] = q.yaw; p[b + 5] = q.type.shirt.toFloat(); p[b + 6] = q.type.trousers.toFloat(); p[b + 7] = q.type.skin.toFloat(); p[b + 8] = q.type.hair.toFloat() }
            return NpcLook(id, v, p, r.nextFloat().let { if (it < .25f) 0 else if (it < .75f) 1 else 2 }, .85f + .25f * r.nextFloat(), r.nextFloat() < .7f, v.propulsion == "row" && v.hp <= 0f && v.base != "gondola")
        }
    }
}
