// Where people are on each boat and what they steer with: assets/boats/layout.txt, one line a model, metres in the hull's own frame (x to the bow, y to
// port, z up, 0 the water at rest). Written from the hulls by baker/LayoutMake, corrected by hand where that is better, checked by baker/LayoutTests.
//   model max=6 helm=stand|sit,x,y,z,yaw[,floor[,stool]] [wheel=x,y,z,radius,tilt[,own]] [tiller=gx,gy,gz,rx,ry,rz] [oar=1] [lever=x,y,z] [horn=x,y,z]
//         seat=x,y,z,floor,yaw,kind ... stand=x,y,floor,yaw ... [board=x,y,z ...] [walk=x0,y0,x1,y1 ...] [motor=x,y,z ...] [prop=x,y,z] [low=z of a low ceiling] [row=x,y,floor,px,py,pz: where the rower stands, the forcola's mouth]
// kind 'stool' (a seat's or the helm's): the hull has nothing to sit on there and the game puts a pedestal seat.
// z of a standing place is its floor, of a seat the cushion's top. 'own' on a wheel: the hull has none of its own there and the game draws one.
package com.blazebaal.venice.core

import kotlin.math.*

class BoatLayout(val model: String, val max: Int, val helm: Spot, val wheel: FloatArray?, val wheelOwn: Boolean, val tiller: FloatArray?, val oar: Boolean, val lever: FloatArray?, val horn: FloatArray?,
                 val seats: List<Spot>, val board: List<FloatArray>, val walk: List<FloatArray>, val motors: List<FloatArray>, val prop: FloatArray?, /** a ceiling low enough to stoop under, over the helm and the seats beside it */ val low: Float = 99f, /** rowed on one's feet: x, y, floor, and the forcola's mouth x, y, z */ val row: FloatArray? = null) {
    /** a place for one: [z] the cushion's top (sitting) or the floor (standing), [floor] under the feet, [kind] bench, chair, tube, floor, stand */
    class Spot(val stand: Boolean, val x: Float, val y: Float, val z: Float, val floor: Float, val yaw: Float, val kind: String)

    companion object {
        @Volatile private var all: Map<String, BoatLayout> = emptyMap()
        fun of(model: String): BoatLayout? = all[model]; val models get() = all.keys
        fun load(lines: List<String>) { all = read(lines) }
        fun read(lines: List<String>): Map<String, BoatLayout> { val out = LinkedHashMap<String, BoatLayout>()
            for (l in lines) { if (l.isBlank() || l.startsWith("#")) continue; val w = l.substringBefore(" #").trim().split(Regex("\\s+")); val v = w.drop(1).mapNotNull { q -> val i = q.indexOf('='); if (i < 1) null else q.substring(0, i) to q.substring(i + 1).split(',') }
                fun nums(k: String) = v.filter { it.first == k }.map { q -> FloatArray(q.second.size) { i -> q.second[i].toFloatOrNull() ?: 0f } }
                val h = v.firstOrNull { it.first == "helm" }?.second ?: continue; if (h.size < 5) continue
                val st = h[0] == "stand"; val f = FloatArray(4) { h[it + 1].toFloatOrNull() ?: 0f }; val seats = ArrayList<Spot>()
                for ((k, q) in v) { fun n(i: Int) = q.getOrNull(i)?.toFloatOrNull() ?: 0f
                    if (k == "seat" && q.size >= 5) seats.add(Spot(false, n(0), n(1), n(2), n(3), n(4), q.getOrNull(5) ?: "bench")) else if (k == "stand" && q.size >= 4) seats.add(Spot(true, n(0), n(1), n(2), n(2), n(3), "stand")) }
                val wh = nums("wheel").firstOrNull()?.takeIf { it.size >= 5 }?.copyOf(5); val own = v.firstOrNull { it.first == "wheel" }?.second?.getOrNull(5) == "own"
                val floor = if (st) f[2] else h.getOrNull(5)?.toFloatOrNull() ?: (f[2] - 0.45f)
                out[w[0]] = BoatLayout(w[0], (nums("max").firstOrNull()?.get(0) ?: 1f).toInt().coerceIn(1, 1 + seats.size), Spot(st, f[0], f[1], f[2], floor, f[3], if (st) "stand" else h.getOrNull(6) ?: "chair"), wh, own, nums("tiller").firstOrNull()?.takeIf { it.size >= 6 }, v.any { it.first == "oar" }, nums("lever").firstOrNull(), nums("horn").firstOrNull(), seats, nums("board"), nums("walk"), nums("motor"), nums("prop").firstOrNull(), nums("low").firstOrNull()?.getOrNull(0) ?: 99f, nums("row").firstOrNull()?.takeIf { it.size >= 6 }) }
            return out }
        private fun n(x: Float) = String.format(java.util.Locale.US, "%.2f", x).let { if (it == "-0.00") "0.00" else it }
        fun write(b: BoatLayout): String = buildString { append(b.model).append(" max=").append(b.max); b.helm.let { append(" helm=${if (it.stand) "stand" else "sit"},${n(it.x)},${n(it.y)},${n(it.z)},${n(it.yaw)}"); if (!it.stand) { append(",${n(it.floor)}"); if (it.kind != "chair") append(",${it.kind}") } }
            b.wheel?.let { q -> append(" wheel=" + q.joinToString(",") { n(it) } + (if (b.wheelOwn) ",own" else "")) }; b.tiller?.let { q -> append(" tiller=" + q.joinToString(",") { n(it) }) }; if (b.oar) append(" oar=1"); b.lever?.let { q -> append(" lever=" + q.joinToString(",") { n(it) }) }; b.horn?.let { q -> append(" horn=" + q.joinToString(",") { n(it) }) }
            for (s in b.seats) if (s.stand) append(" stand=${n(s.x)},${n(s.y)},${n(s.floor)},${n(s.yaw)}") else append(" seat=${n(s.x)},${n(s.y)},${n(s.z)},${n(s.floor)},${n(s.yaw)},${s.kind}")
            for (q in b.board) append(" board=" + q.joinToString(",") { n(it) }); for (q in b.walk) append(" walk=" + q.joinToString(",") { n(it) }); for (q in b.motors) append(" motor=" + q.joinToString(",") { n(it) }); b.prop?.let { q -> append(" prop=" + q.joinToString(",") { n(it) }) }; if (b.low < 50f) append(" low=${n(b.low)}"); b.row?.let { q -> append(" row=" + q.joinToString(",") { n(it) }) } }
    }
}
