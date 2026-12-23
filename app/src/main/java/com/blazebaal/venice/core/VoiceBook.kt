// The recorded voices' index (assets/jobs/voices.txt): whose voice | words | where in voices.ogg. A sentence is put together from the
// longest recorded pieces that fit it; words nobody recorded (a surname, a number plate) are passed over. Pure logic.
package com.blazebaal.venice.core

import java.text.Normalizer

class VoiceBook(lines: Sequence<String>) {
    /** [at], [size]: bytes in the file; [rest]: how long to breathe after it (s) */
    class Piece(val at: Int, val size: Int, val rest: Float, val words: Int)
    class Found(val pieces: List<Piece>, /** how much of the sentence has a voice, 0..1 */ val share: Float)
    private val books = HashMap<String, HashMap<String, IntArray>>(); private val longest = HashMap<String, Int>()
    init {
        for (l in lines) {
            val f = l.split('|'); if (f.size < 4) continue; val at = f[2].toIntOrNull() ?: continue; val n = f[3].toIntOrNull() ?: continue
            books.getOrPut(f[0]) { HashMap() }[f[1]] = intArrayOf(at, n); longest[f[0]] = maxOf(longest[f[0]] ?: 0, f[1].count { it == ' ' } + 1)
        }
    }
    val empty get() = books.isEmpty()
    fun has(who: String) = books.containsKey(who)
    fun exact(who: String, key: String): Piece? = books[who]?.get(key)?.let { Piece(it[0], it[1], 0f, 1) }
    fun find(who: String, text: String): Found {
        val b = books[who] ?: return Found(emptyList(), 0f); val w = ArrayList<String>(); val pause = ArrayList<Float>()
        for (m in WORD.findAll(plain(text))) { if (m.value[0].isLetterOrDigit()) { w.add(m.value); pause.add(0f) } else if (pause.isNotEmpty()) pause[pause.size - 1] = maxOf(pause.last(), if (m.value.any { it in ".!?" }) 0.24f else if (m.value.any { it in ",:;" }) 0.10f else 0f) }
        val out = ArrayList<Piece>(); var i = 0; var hit = 0; val most = longest[who] ?: 0
        while (i < w.size) {
            var n = minOf(most, w.size - i); var got: IntArray? = null
            while (n > 0) { got = b[w.subList(i, i + n).joinToString(" ")]; if (got != null) break; n-- }
            if (got == null) { i++; continue }
            out.add(Piece(got[0], got[1], pause[i + n - 1], n)); hit += n; i += n
        }
        return Found(out, if (w.isEmpty()) 0f else hit.toFloat() / w.size)
    }
    companion object {
        private val WORD = Regex("[a-z0-9]+|[^a-z0-9]+")
        /** small letters without accents (tools/audio/police_voices.py key) */
        fun plain(t: String) = Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
        fun key(t: String) = Regex("[a-z0-9]+").findAll(plain(t)).joinToString(" ") { it.value }
    }
}
