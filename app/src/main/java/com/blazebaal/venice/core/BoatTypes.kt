package com.blazebaal.venice.core

/** what one would call a boat going by, from its hull in the catalogue */
object BoatTypes {
    private val N = mapOf("topa" to "una topa", "barchino" to "un barchino", "sandolo" to "un sandolo", "rib" to "un gommone", "sciopon" to "uno s'ciopòn", "mototopo" to "un mototopo", "gondola" to "una gondola", "dinghy" to "un gommoncino", "cruiser" to "un cabinato", "passera" to "una passera", "motoscafo" to "un motoscafo", "lancia" to "una lancia", "barge" to "una chiatta", "puparin" to "un puparin", "caorlina" to "una caorlina", "taxi" to "un taxi", "bragozzo" to "un bragozzo",
        "vigili_fuoco" to "una barca dei pompieri", "polizia" to "una barca della Polizia", "polizia_locale" to "una barca della Polizia locale", "idroambulanza" to "un'idroambulanza", "guardia_finanza" to "una barca della Finanza", "guardia_costiera" to "una barca della Guardia costiera", "carabinieri" to "una barca dei Carabinieri", "veritas" to "una barca della spazzatura", "corriere" to "una barca di un corriere", "poste" to "una barca della posta", "funebre" to "una barca funebre", "gommone_45" to "un gommone", "rib_80" to "un gommone grande", "vaporina" to "una vaporina", "kayak" to "un kayak", "peata" to "una peata", "rimorchiatore" to "un rimorchiatore")
    fun of(base: String): String { val m = base.substringAfter('/'); return N[m] ?: N[base.substringBefore('/')] ?: "una barca" }
}
