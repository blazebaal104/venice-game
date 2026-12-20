// The boat's name (painted on the hull, seen by everyone online): no swearing, no slurs, no insults to anyone's origin,
// colour, faith, sex or body. The check works on a squashed form of the name - lower case, accents off, the usual
// look-alikes turned back into letters (4 -> a, 3 -> e, 0 -> o, $ -> s ...), everything else dropped and doubled
// letters folded - so "P0RC0 D1O", "n.e.g.r.o" or "fuuuck" are caught as well as the plain word.
package com.blazebaal.venice.core

object NameFilter {
    const val MAX = 16

    /** words that are offensive wherever they appear inside the name ("xxfuckxx") */
    private val ANYWHERE = listOf(
        // english
        "fuck", "fuk", "fck", "shit", "cunt", "bitch", "biatch", "whore", "slut", "dick", "cock", "pussy", "penis", "vagina",
        "bastard", "asshole", "arsehole", "wank", "jerkoff", "porn", "dildo", "tits", "jizz", "blowjob", "motherf",
        "nigger", "niger", "nigga", "niga", "negro", "nigr", "chink", "gook", "kike", "wetback", "beaner",
        "raghead", "towelhead", "faggot", "fagot", "dyke", "tranny", "retard", "hitler", "siegheil", "whitepower", "isis", "jihad",
        // italiano (e veneziano)
        "cazz", "minchi", "fregna", "fottut", "fotti", "vaffancul", "affancul", "fancul", "culo", "stronz",
        "merda", "puttan", "troia", "zoccol", "bagascia", "mignott", "baldracc", "porcodio", "porcamadonn", "diocan",
        "diobo", "dioporc", "porcod", "madonnaputt", "pompin", "segaiol", "coglion", "trombat",
        "inculat", "bocchin", "frocio", "froci", "finocch", "ricchion", "culatton", "travon",
        "negr", "terron", "zingar", "musogiall", "crucco", "giudeo",
        "handicappat", "mongoloid", "spastic", "fascist", "mussolin", "svastic", "nazist",
        "pezzodimerda", "figliodiputtana", "bastardo"
    ).map { squash(it) }.filter { it.length >= 3 }.distinct()

    /** short or everyday-looking words: only as a whole word of the name ("Magnifica", "Nazionale", "Canale" stay fine) */
    private val WHOLE = listOf("fica", "figa", "sega", "scopa", "anal", "rape", "cum", "fag", "nazi", "nazis", "duce", "paki", "spic", "coon",
        "cul", "tette", "sex", "suca", "pirla", "mona", "jap", "wop", "dago", "kys", "heil")
        .map { squash(it) }.distinct()

    /** names that contain a listed word but are fine (place names, drinks, common words) */
    private val ALLOWED = listOf("nigeria", "nigerian", "negroni", "scunthorpe", "cocktail", "cockpit", "peacock", "hancock", "dickens",
        "culottes", "ridicolo", "maniculo")
        .map { squash(it) }

    /** the squashed form the lists and the name are compared in */
    fun squash(s: String): String {
        val n = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        val sb = StringBuilder()
        for (ch in n) {
            val c = when (ch) {
                '4', '@' -> 'a'; '3', '€' -> 'e'; '1', '!', '|', 'í', 'ì' -> 'i'; '0' -> 'o'; '5', '$' -> 's'; '7', '+' -> 't'
                '8' -> 'b'; '9', '6' -> 'g'; '2' -> 'z'; 'ü', 'ù' -> 'u'; 'k' -> 'k'; 'y' -> 'i'; 'j' -> 'i'
                else -> ch
            }
            if (c in 'a'..'z' || c == ' ') sb.append(c)
        }
        // fold repeated letters ("fuuuck" -> "fuck", "cazzzo" -> "cazo"), the lists are folded the same way
        val out = StringBuilder()
        for (c in sb) if (out.isEmpty() || out.last() != c) out.append(c)
        return out.toString().trim()
    }

    /** true when the name may be painted on the boat */
    fun ok(name: String): Boolean {
        val t = name.trim()
        if (t.isEmpty() || t.length > MAX) return false
        val sq = squash(t)
        val joined = sq.replace(" ", "")
        if (ALLOWED.any { it.replace(" ", "") == joined }) return true
        val words = sq.split(' ').filter { it.isNotEmpty() }
        if (words.any { w -> WHOLE.any { it == w } }) return false
        // single letters spaced out ("n e g r o") are joined back
        return ANYWHERE.none { bad -> val b = bad.replace(" ", ""); joined.contains(b) && ALLOWED.none { ok -> ok.replace(" ", "").contains(b) && joined.contains(ok.replace(" ", "")) } }
    }

    /** the name as it may be stored: the characters the save format allows, trimmed, at most [MAX] */
    fun clean(name: String) = name.replace(";", "").replace("=", "").replace("\n", " ").trim().take(MAX)
}
