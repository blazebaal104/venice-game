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
        Jobs.Track("esche", "Esche", "Esche migliori: aspetti meno l'abboccata.", listOf(
            Jobs.Item("Verme di terra", "Trovato in barena", "Ai pesci piace, ma ci mettono un po'.", 0f, 0, "fish_bait_0"),
            Jobs.Item("Coreano", "Verme da innesco vivo", "Si muove sull'amo: i pesci lo sentono prima.", 1f, 200, "fish_bait_1"),
            Jobs.Item("Arenicola", "Scavata a mano sulle velme", "L'esca preferita di orate e branzini.", 2f, 600, "fish_bait_2"),
            Jobs.Item("Gamberetti vivi", "Dalla vasca, freschi ogni turno", "Nessun pesce della laguna li ignora.", 3f, 1500, "fish_bait_3"),
            Jobs.Item("Granchio e cannolicchio", "Per i pesci più furbi", "Funziona anche nelle ore difficili.", 4f, 3000, "fish_bait_4"),
            Jobs.Item("Cassetta del maestro", "Ogni esca, per ogni pesce", "Scelta apposta per la zona e per l'ora.", 5f, 5500, "fish_bait_5"))),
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
        Jobs.Track("ecoscandaglio", "Ecoscandaglio", "Uno schermo in plancia: il fondo e i pesci sotto la barca. Cali l'esca dove sono.", listOf(
            Jobs.Item("Scandaglio a mano", "Piombo e sagola", "La profondità la senti, i pesci no.", 0f, 0, "fish_finder_0"),
            Jobs.Item("Ecoscandaglio 4 pollici", "Bianco e nero", "Il fondo e gli archi dei pesci sullo schermo.", 1f, 400, "fish_finder_1"),
            Jobs.Item("Ecoscandaglio a colori", "Due frequenze", "Il fondo duro in rosso, i pesci in giallo.", 2f, 1100, "fish_finder_2"),
            Jobs.Item("CHIRP 7 pollici", "Cono largo", "Vedi molti più pesci.", 3f, 2300, "fish_finder_3"),
            Jobs.Item("CHIRP con riconoscimento", "Ti dice la specie", "Sai che cosa c'è prima di calare.", 4f, 4200, "fish_finder_4"),
            Jobs.Item("Schermo da peschereccio", "Il più potente", "Nessun banco ti resta nascosto.", 5f, 7500, "fish_finder_5"))),
    ), listOf("hook", "fish", "box", "target"))

    private fun ladder(name: String, blurb: String, items: List<Triple<String, String, Int>>, img: String) =
        Jobs.Track(name.lowercase(), name, blurb, items.mapIndexed { i, (n, d, price) -> Jobs.Item(n, d.substringBefore(" · "), d.substringAfter(" · ", d), i.toFloat(), price, "${img}_$i") })

    val CARGO = Def("merci", "Trasporto merci", "Carica ai depositi veri e consegna lungo le fondamente. In orario e senza urti paga di più.",
        android.graphics.Color.rgb(214, 132, 52), android.graphics.Color.rgb(70, 34, 8), listOf(
        ladder("Motore", "Più veloce anche a pieno carico.", listOf(
            Triple("Diesel 80 cv", "Di serie · lento a pieno carico", 0), Triple("Diesel 110 cv", "Più coppia · regge il carico", 800), Triple("Diesel 150 cv", "Turbo · ripresa sotto carico", 2000),
            Triple("Diesel 190 cv", "Common rail · costante", 3800), Triple("Diesel 230 cv", "Il motore dei mototopi nuovi", 6800), Triple("Diesel 280 cv", "Il più potente da lavoro", 11500)), "cargo_engine"),
        ladder("Carico", "Portata, gru e fissaggio: più merce, e arriva intatta.", listOf(
            Triple("Stiva aperta", "Di serie · 2.000 kg, tutto si muove", 0), Triple("Cinghie di fissaggio", "2.300 kg · -12% danni", 500), Triple("Sponde a paletti", "2.700 kg · -24% danni", 1400),
            Triple("Gru potenziata", "3.300 kg, più veloce di un terzo · -36%", 2800), Triple("Telone e sponde", "3.900 kg · -48% danni", 5000), Triple("Fondo in gomma", "4.600 kg, niente scivola · -60%", 9000)), "cargo_load"),
        ladder("Scafo", "Parabordi e scafo rinforzato contro le rive.", listOf(
            Triple("Mototopo di serie", "Legno · ogni urto si sente", 0), Triple("Parabordi in gomma", "Tre per lato", 450), Triple("Bottazzo rinforzato", "Il bordo regge le rive", 1300),
            Triple("Carena in acciaio", "Robusta", 2700), Triple("Scafo in alluminio", "Leggero e duro", 4800), Triple("Scafo da cantiere", "Il più robusto della laguna", 8500)), "cargo_hull")),
        listOf("bolt", "box", "shield"))

    val AMBULANCE = Def("ambulanza", "Idroambulanza", "Soccorri i pazienti e portali al pronto soccorso dell'Ospedale Civile. Ogni urto fa male.",
        android.graphics.Color.rgb(222, 64, 70), android.graphics.Color.rgb(70, 10, 16), listOf(
        ladder("Motore", "Arrivi prima: ogni minuto conta.", listOf(
            Triple("Entrobordo 250 cv", "Di serie", 0), Triple("Entrobordo 300 cv", "Più spinta", 900), Triple("Entrobordo 350 cv", "Plana subito", 2200),
            Triple("Due motori da 220 cv", "Doppia elica", 4200), Triple("Due motori da 270 cv", "Il più veloce del Suem", 7500), Triple("Due motori da 320 cv", "Da competizione", 12500)), "amb_engine"),
        ladder("Medico", "Attrezzatura di bordo: il paziente regge più a lungo.", listOf(
            Triple("Barella e ossigeno", "Di serie", 0), Triple("Defibrillatore", "-12% calo della salute", 700), Triple("Monitor multiparametrico", "-24%", 1800),
            Triple("Ventilatore", "-36%", 3500), Triple("Infermiere a bordo", "-48%", 6000), Triple("Medico a bordo", "-60%: come un pronto soccorso", 10000)), "amb_med"),
        ladder("Sospensioni", "Lettiga ammortizzata e scafo: gli urti fanno meno male.", listOf(
            Triple("Lettiga fissa", "Di serie", 0), Triple("Lettiga sospesa", "-10% danni da urto", 600), Triple("Parabordi pneumatici", "-20%", 1500),
            Triple("Carena a V profonda", "-30%: taglia l'onda", 3000), Triple("Sedili ammortizzati", "-40%", 5200), Triple("Scafo da soccorso", "-50%", 9000)), "amb_susp")),
        listOf("bolt", "plus", "shield"))

    val POLICE = Def("polizia", "Polizia locale", "Rispondi alla centrale: controlli, inseguimenti tra i canali, barche rubate e contrabbando.",
        android.graphics.Color.rgb(52, 96, 200), android.graphics.Color.rgb(8, 20, 60), listOf(
        ladder("Motore", "Più veloce dei fuggitivi.", listOf(
            Triple("Entrobordo 250 cv", "Di serie · un piede poppiero", 0), Triple("Entrobordo 300 cv", "Scarichi in acciaio · più spinta", 1000), Triple("Entrobordo 360 cv", "Cofano rialzato con prese d'aria · plana subito", 2400),
            Triple("Due motori da 230 cv", "Due piedi poppieri · doppia elica", 4500), Triple("Due motori da 280 cv", "Flap e quattro scarichi · velocissima", 8000), Triple("Due motori da 330 cv", "Griglia da competizione · nessuno ti scappa", 13000)), "pol_engine"),
        ladder("Equipaggiamento", "Li convinci prima a fermarsi e li perdi più difficilmente.", listOf(
            Triple("Radio e radar di serie", "Di serie · schermo in plancia", 0), Triple("Altoparlante", "Sul tetto · si arrendono prima", 600), Triple("Barra di fari", "Sette fari a led · li vedi da più lontano", 1500),
            Triple("Radar ad antenna aperta", "Gira sull'albero · non spariscono dietro le case", 3000), Triple("Telecamera termica", "Sul tetto · si arrendono ancora prima", 5500), Triple("Drone di supporto", "Dalla piazzola sul tetto · non li perdi più", 9500)), "pol_gear"),
        ladder("Scafo", "Parabordi e scafo rinforzato per gli abbordaggi.", listOf(
            Triple("Scafo di serie", "Vetroresina", 0), Triple("Parabordi grandi", "Quattro per lato · abbordaggi sicuri", 500), Triple("Secondo bottazzo", "Gomma lungo le fiancate · urti attutiti", 1400),
            Triple("Dritto in acciaio", "Prua corazzata", 2800), Triple("Pannelli in kevlar", "Fiancate leggere e dure", 5000), Triple("Spintoni di prua", "Telaio da intervento · il più robusto", 9000)), "pol_hull")),
        listOf("bolt", "target", "shield"))

    val TRAGHETTO = Def("traghetto", "Traghetto", "Rema una gondola da parada attraverso il Canal Grande, ai traghetti veri, coi passeggeri in piedi.",
        android.graphics.Color.rgb(40, 40, 48), android.graphics.Color.rgb(6, 6, 10), listOf(
        ladder("Remo", "Remo e forcola: un ritmo più svelto, una gondola più veloce.", listOf(
            Triple("Remo d'abete", "Di serie", 0), Triple("Remo di faggio", "Più leggero", 400), Triple("Forcola di noce", "Fatta da un remèr", 1100),
            Triple("Remo bilanciato", "Contrappeso in ottone · ritmo più svelto", 2300), Triple("Forcola d'autore", "Scolpita a mano, collare d'ottone", 4200), Triple("Remo da regata", "Come alla Storica", 7500)), "trag_oar"),
        ladder("Gondola", "Una gondola più bella: passeggeri più contenti.", listOf(
            Triple("Gondola da parada", "Nera, spoglia", 0), Triple("Cuscini di velluto", "Rossi, bordati d'oro", 300), Triple("Ferro lucidato", "Brilla sul Canal Grande", 900),
            Triple("Vernice nuova", "Sette mani di nero", 2000), Triple("Cavalli in ottone", "I cavallucci marini sui fianchi", 3800), Triple("Intagli dorati", "Tappeto rosso e fiori a prua · dallo squero", 7000)), "trag_boat"),
        ladder("Scafo", "Lo scafo regge gli urti contro le rive.", listOf(
            Triple("Legno di serie", "Rovere e larice", 0), Triple("Parabordi di corda", "Contro le rive", 300), Triple("Fondo catramato", "Impermeabile", 800),
            Triple("Bottazzo in rovere", "Una fascia lungo i fianchi", 1700), Triple("Bordi in olmo", "Oliati, resistenti", 3200), Triple("Restauro completo", "Carena rossa, nero a specchio", 6000)), "trag_hull")),
        listOf("bolt", "person", "shield"))

    val ALL = listOf(FISHER, CARGO, AMBULANCE, POLICE, TRAGHETTO)

    private val level = HashMap<String, IntArray>()
    private var ctx: Context? = null
    /** the fisherman's session (records, log, hold persist across shifts) */
    val fishing = Fishing()
    @Volatile var active: String? = null

    fun load(c: Context) {
        ctx = c.applicationContext
        val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE)
        for (d in ALL) level[d.id] = IntArray(d.tracks.size) { i -> p.getInt("job_${d.id}_${d.tracks[i].id}", 0).coerceIn(0, d.tracks[i].items.size - 1) }
        // the old engine ladder did nothing but slow or free your own boat: its money comes back, once
        val old = p.getInt("job_pesca_motore", 0)
        if (old > 0) { Jobs.refund(intArrayOf(0, 700, 1800, 3600, 6500, 11000).take(old + 1).sum() * 100L); p.edit().remove("job_pesca_motore").apply() }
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
    /** the self test tries every job stock and fully upgraded without touching the save */
    @Volatile var testLevels = -1
    fun lv(d: Def, track: Int) = if (testLevels >= 0) testLevels else (level[d.id] ?: IntArray(d.tracks.size).also { level[d.id] = it })[track]
    fun item(d: Def, track: Int) = d.tracks[track].items[lv(d, track)]
    fun next(d: Def, track: Int) = d.tracks[track].items.getOrNull(lv(d, track) + 1)
    fun canBuy(d: Def, track: Int): Boolean { val n = next(d, track) ?: return false; return Jobs.cents >= n.price * 100L }
    fun buy(d: Def, track: Int): Boolean {
        val n = next(d, track) ?: return false
        if (!Jobs.spend(n.price * 100L)) return false
        if (testLevels >= 0) return false
        (level[d.id] ?: return false)[track]++
        applyFishing(); save(); return true
    }
    fun total(d: Def) = d.tracks.indices.sumOf { lv(d, it) }
    private fun applyFishing() { fishing.baitLv = lv(FISHER, 0); fishing.gearLv = lv(FISHER, 1); fishing.holdLv = lv(FISHER, 2); fishing.finderLv = lv(FISHER, 3) }
}
