// Every job besides the taxi (which keeps its own ladders and save in Jobs): its card, its three ladders of upgrades
// (the same Item / Track as the taxi's, the same page), its stats - and the one wallet, Jobs.cents, for all of them.
// A new job is one Def here plus its own logic in core/. The fisherman is the first.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.core.Fishing

object JobBook {
    class Def(val id: String, val title: String, val blurb: String, val color: Int, val dark: Int, val tracks: List<Jobs.Track>, val icons: List<String>)

    val FISHER = Def("pesca", "Pescatore", "Pesca nelle zone vere della laguna e vendi al mercato di Rialto.",
        android.graphics.Color.rgb(46, 170, 190), android.graphics.Color.rgb(8, 52, 66), listOf(
        Jobs.Track("motore", "Motore", "Più veloce tra le zone di pesca e il mercato.", listOf(
            Jobs.Item("Fuoribordo 15 cv", "Due tempi, avviamento a strappo", "Il motore del sandolo da pesca: lento ma ci arrivi.", 0f, 0, "fish_engine_0"),
            Jobs.Item("Fuoribordo 25 cv", "Quattro tempi", "Più spinta con la barca carica di pescato.", 1f, 700, "fish_engine_1"),
            Jobs.Item("Fuoribordo 40 cv", "Iniezione elettronica", "Arrivi in zona prima degli altri.", 2f, 1800, "fish_engine_2"),
            Jobs.Item("Entrobordo 60 cv", "Diesel marino", "Il motore dei pescatori di Burano.", 3f, 3600, "fish_engine_3"),
            Jobs.Item("Entrobordo 90 cv", "Diesel turbo", "Dalla laguna nord a Rialto in un lampo.", 4f, 6500, "fish_engine_4"),
            Jobs.Item("Entrobordo 120 cv", "Diesel common rail", "Il più veloce della flotta da pesca.", 5f, 11000, "fish_engine_5"))),
        Jobs.Track("attrezzatura", "Attrezzatura", "Canna, mulinello e lenza: lanci più lunghi, abboccate più facili.", listOf(
            Jobs.Item("Canna in vetroresina", "Mulinello di base · nylon 0,25", "Quello che serve per cominciare.", 0f, 0, "fish_gear_0"),
            Jobs.Item("Canna in carbonio", "Mulinello a frizione · nylon 0,28", "Più sensibile: senti l'abboccata prima.", 1f, 500, "fish_gear_1"),
            Jobs.Item("Mulinello a 5 cuscinetti", "Frizione regolabile · trecciato", "Recuperi più svelto, la lenza regge di più.", 2f, 1300, "fish_gear_2"),
            Jobs.Item("Canna da bolognese 6 m", "Galleggiante piombato", "Lanci lontano, dove stanno i pesci grossi.", 3f, 2600, "fish_gear_3"),
            Jobs.Item("Mulinello da spinning", "Trecciato 8 capi · fluorocarbon", "Per i branzini da record.", 4f, 4800, "fish_gear_4"),
            Jobs.Item("Attrezzatura da gara", "Canna e mulinello su misura", "Niente ti sfugge.", 5f, 8500, "fish_gear_5"))),
        Jobs.Track("stiva", "Stiva", "Più spazio per il pescato e più ghiaccio per tenerlo fresco.", listOf(
            Jobs.Item("Cassetta di polistirolo", "Ghiaccio in scaglie", "Poco spazio, il ghiaccio dura poco.", 0f, 0, "fish_hold_0"),
            Jobs.Item("Ghiacciaia da 50 litri", "Isolata", "Più spazio, il pesce resta fresco più a lungo.", 1f, 450, "fish_hold_1"),
            Jobs.Item("Due ghiacciaie", "Con vasca del vivo", "Spazio doppio.", 2f, 1200, "fish_hold_2"),
            Jobs.Item("Stiva coibentata", "Pannelli e scarico", "Una vera stiva da pescatore.", 3f, 2500, "fish_hold_3"),
            Jobs.Item("Stiva refrigerata", "Compressore a 12 V", "Il pescato tiene per ore.", 4f, 4500, "fish_hold_4"),
            Jobs.Item("Cella frigo di bordo", "Come i pescherecci", "Carichi una giornata intera di pesca.", 5f, 8000, "fish_hold_5"))),
    ), listOf("bolt", "fish", "box"))

    val ALL = listOf(FISHER)

    private val level = HashMap<String, IntArray>()
    private var ctx: Context? = null
    /** the fisherman's session (records, log, hold persist across shifts) */
    val fishing = Fishing()
    @Volatile var active: String? = null

    fun load(c: Context) {
        ctx = c.applicationContext
        val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE)
        for (d in ALL) level[d.id] = IntArray(d.tracks.size) { i -> p.getInt("job_${d.id}_${d.tracks[i].id}", 0).coerceIn(0, d.tracks[i].items.size - 1) }
        applyFishing()
    }
    fun loadFishing(c: Context) { c.getSharedPreferences("venice", Context.MODE_PRIVATE).getString("job_pesca_data", null)?.let { fishing.loadText(it) } }
    fun save() {
        val c = ctx ?: return
        val e = c.getSharedPreferences("venice", Context.MODE_PRIVATE).edit()
        for (d in ALL) for ((i, t) in d.tracks.withIndex()) e.putInt("job_${d.id}_${t.id}", lv(d, i))
        e.putString("job_pesca_data", fishing.saveText())
        e.apply()
    }
    fun lv(d: Def, track: Int) = (level[d.id] ?: IntArray(d.tracks.size).also { level[d.id] = it })[track]
    fun item(d: Def, track: Int) = d.tracks[track].items[lv(d, track)]
    fun next(d: Def, track: Int) = d.tracks[track].items.getOrNull(lv(d, track) + 1)
    fun canBuy(d: Def, track: Int): Boolean { val n = next(d, track) ?: return false; return Jobs.cents >= n.price * 100L }
    fun buy(d: Def, track: Int): Boolean {
        val n = next(d, track) ?: return false
        if (!Jobs.spend(n.price * 100L)) return false
        (level[d.id] ?: return false)[track]++
        applyFishing(); save(); return true
    }
    fun total(d: Def) = d.tracks.indices.sumOf { lv(d, it) }
    private fun applyFishing() { fishing.engineLv = lv(FISHER, 0); fishing.gearLv = lv(FISHER, 1); fishing.holdLv = lv(FISHER, 2) }
}
