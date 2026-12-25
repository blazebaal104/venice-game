// The boats tied up far away, a stretch of quay at a time in one mesh: one call to the GPU instead of one a boat. The same far hulls (hull_<model>_far),
// each in its own colours, at rest on the water; when any of a row is near enough to be seen moving they are all drawn one by one again (render/MooredBoats).
package com.blazebaal.venice.core

import kotlin.math.*

class FarRow(val boats: List<FloatArray>, /** the middle of it, and how far its boats' middles are from it */ val x: Float, val y: Float, val r: Float, /** the row belongs to this tile */ val tile: Long, val id: Int) {
    val key = "row $tile $id"
    companion object {
        /** how long and wide a stretch of quay is (m) */ const val CELL = 56f; private const val STRIDE = 12
        /** the boats of a tile in rows. Taxis are left out: each has a wood and a length of its own */
        fun of(tile: Long, placed: List<FloatArray>, variants: List<BoatCatalog.Variant>): List<FarRow> {
            val cells = LinkedHashMap<Long, ArrayList<FloatArray>>()
            for (b in placed) { val v = variants.getOrNull(b[3].toInt()) ?: continue; if (!takes(v)) continue
                cells.getOrPut((floor(b[0] / CELL).toLong() shl 32) or (floor(b[1] / CELL).toLong() and 0xffffffffL)) { ArrayList() }.add(b) }
            return cells.values.withIndex().filter { it.value.size > 1 }.map { (i, l) -> val x = (l.minOf { it[0] } + l.maxOf { it[0] }) / 2f; val y = (l.minOf { it[1] } + l.maxOf { it[1] }) / 2f
                FarRow(l, x, y, l.maxOf { hypot(it[0] - x, it[1] - y) }, tile, i) } }
        fun takes(v: BoatCatalog.Variant) = v.model != "taxi"
        /** the slot (0..5) of a colour that is painted boat by boat, -1: a colour of its own (render/Shaders, uPaint) */
        fun slot(d: FloatArray, o: Int): Int { if (d[o] >= 0f) return -1; val r = d[o + 1]; val g = d[o + 2]; val b = d[o + 3]
            fun on(q: Float): Boolean = q > 0.998f
            fun off(q: Float): Boolean = q < 0.002f
            return if (on(r) && off(g) && on(b)) 0 else if (off(r) && on(g) && on(b)) 1 else if (on(r) && on(g) && off(b)) 2 else if (off(r) && off(g) && on(b)) 3 else if (on(r) && off(g) && off(b)) 4 else if (off(r) && on(g) && off(b)) 5 else -1 }
    }
    /** all of them about (x, y), painted; [part]: a mesh by its name, null if there is none */
    fun mesh(variants: List<BoatCatalog.Variant>, read: (String) -> FloatArray?): FloatArray {
        val got = HashMap<String, FloatArray?>(); fun part(n: String) = got.getOrPut(n) { read(n) }
        val l = ArrayList<Triple<FloatArray, BoatCatalog.Variant, FloatArray>>(); var n = 0
        for (b in boats) { val v = variants[b[3].toInt()]; for (m in listOf(part("hull_${v.model}_far") ?: part("hull_${v.model}_lod"), if (v.covered) part("cover_${v.model}") else null)) if (m != null) { l.add(Triple(b, v, m)); n += m.size } }
        val o = FloatArray(n); var k = 0; val s = STRIDE
        for ((b, v, m) in l) { val c = cos(b[2]); val q = sin(b[2]); val dx = b[0] - x; val dy = b[1] - y; var i = 0
            while (i < m.size) { System.arraycopy(m, i, o, k, s)
                o[k] = dx + c * m[i] - q * m[i + 1]; o[k + 1] = dy + q * m[i] + c * m[i + 1]; o[k + 3] = c * m[i + 3] - q * m[i + 4]; o[k + 4] = q * m[i + 3] + c * m[i + 4]
                val t = slot(m, i + 8); if (t >= 0) System.arraycopy(v.paint, t * 4, o, k + 8, 4)
                i += s; k += s } }
        return o }
}
