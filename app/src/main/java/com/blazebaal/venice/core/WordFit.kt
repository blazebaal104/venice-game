// Words into a box: the biggest size at which they fit, broken only between words; never cut short.
package com.blazebaal.venice.core

import kotlin.math.max

object WordFit {
    const val LEAD = 1.16f          // from line to line, in letter sizes
    class Fit(val lines: List<String>, val size: Float)
    /** [w] in the measure's unit, [h] in the size's unit; [measure] the width of a string at a size.
     *  Goes under [least] rather than losing a word */
    fun fit(t: String, w: Float, h: Float, size: Float, least: Float, measure: (String, Float) -> Float): Fit {
        var z = size
        while (true) {
            val l = wrap(t, w) { measure(it, z) }
            if (l != null && l.size * z * LEAD <= max(h, z * LEAD) + 0.01f) return Fit(l, z)
            if (z <= least * 0.6f) return Fit(l ?: listOf(t), z)
            z -= 0.5f
        }
    }
    /** null when a single word is wider than the box */
    private fun wrap(t: String, w: Float, width: (String) -> Float): List<String>? {
        val out = ArrayList<String>(); var line = ""
        for (word in t.split(" ")) {
            if (width(word) > w) return null
            val q = if (line.isEmpty()) word else "$line $word"
            if (width(q) <= w) line = q else { out.add(line); line = word }
        }
        if (line.isNotEmpty()) out.add(line)
        return out
    }
}
