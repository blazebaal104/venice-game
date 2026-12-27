// The distance levels of a hand-built model: <name>.mesh, then <name>_lod, _lod2, _lod3... each made for the distance it is first
// drawn at, within a pixel of the full one there (tools/lod/levels.py; the station's own: tools/procedural/ferrovia.py). <name>.lods says from
// where. Two levels overlap for a few metres on complementary pixels, so no change can be seen. Pure.
package com.blazebaal.venice.core

import kotlin.math.*

class LodSteps(/** metres at which level 1, 2, 3... take over */ val at: FloatArray,
               /** the model's own rectangle (x0 y0 x1 y1, in its coordinates): distances count from its edge, not from a ball round it */ val box: FloatArray?,
               /** how near its close-up pieces are drawn, and those */ val detail: Float, val pieces: List<Piece>) {
    /** what only a visitor sees (handles, slats, seams), added to level 0 close by */
    class Piece(val name: String, /** x0 y0 x1 y1 z0 z1 */ val box: FloatArray)
    /** [level] and, while two overlap, the [next] one and how much of it (0..1) */
    class Pick { var level = 0; var next = -1; var mix = 0f }

    /** [d]: metres to the model; [k]: the distances of this phone's graphics against the full ones; [first]: where level 1 takes over (0: as the file says) */
    fun pick(d: Float, k: Float, first: Float, o: Pick): Pick {
        o.level = 0; o.next = -1; o.mix = 0f
        for (i in at.indices) {
            val a = max(if (i == 0 && first > 0f) first else at[i] * k, if (i > 0 && first > 0f) first * 1.2f else 0f); val h = a * BAND
            if (d >= a + h) { o.level = i + 1; continue }
            if (d > a - h) { o.level = i; o.next = i + 1; o.mix = (d - a + h) / (2 * h) }
            break
        }
        return o
    }
    companion object {
        const val BAND = 0.06f
        fun parse(lines: List<String>): LodSteps? {
            var at = FloatArray(0); var box: FloatArray? = null; var detail = 0f; val p = ArrayList<Piece>()
            for (l in lines) { val q = l.trim().split(Regex("\\s+")); fun nums(from: Int) = FloatArray(q.size - from) { q[from + it].toFloat() }
                when (q[0]) { "levels" -> at = nums(1); "box" -> box = nums(1); "detail" -> detail = q[1].toFloat(); "piece" -> p.add(Piece(q[1], nums(2))) } }
            return if (at.isEmpty()) null else LodSteps(at, box, detail, p)
        }
        /** metres from (x, y) to a rectangle, 0 inside */
        fun toBox(b: FloatArray, x: Float, y: Float): Float { val dx = max(0f, max(b[0] - x, x - b[2])); val dy = max(0f, max(b[1] - y, y - b[3])); return sqrt(dx * dx + dy * dy) }
        fun file(level: Int) = if (level == 1) "_lod" else "_lod$level"
    }
}
