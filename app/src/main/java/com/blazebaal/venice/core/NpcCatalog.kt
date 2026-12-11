// Who you meet on the water: 25 kinds of people (roles) and, for each, 10 different individuals = 250 NPC types.
// A role says WHEN the person is about (hours of the day), what they want from a ride (how far, to what kind of place)
// and what boat they use when they travel by themselves (the moored-boat hulls of core/BoatCatalog). A type is one
// individual of a role: name, clothes, what they carry, patience and generosity. Everything is derived from fixed
// seeds, so the catalogue is the same on every run (tools/npc_check/NpcSim.kt runs it all on the real map).
package com.blazebaal.venice.core

import java.util.Random

object NpcCatalog {
    /** what kind of place a passenger asks to be taken to */
    const val DEST_MONUMENT = 0; const val DEST_STATION = 1; const val DEST_ISLAND = 2; const val DEST_STOP = 3

    class Role(
        val id: String, val label: String,
        /** how common they are (relative) */
        val weight: Float,
        /** hours of the day (local) they are about, wrapping past midnight when from > to */
        val from: Int, val to: Int,
        /** seconds a passenger waits at the quay before giving up */
        val patience: Float,
        /** the ride they ask for: straight-line metres from pick-up to drop-off */
        val rideMin: Float, val rideMax: Float,
        /** weights of the four destination kinds (DEST_*) */
        val dest: FloatArray,
        /** generosity of the tip */
        val tip: Float,
        /** hulls they use when they drive their own boat (BoatCatalog bases and weights) */
        val bases: List<Pair<String, Float>>,
        /** cruising speed of their own boat, m/s */
        val cruiseLo: Float, val cruiseHi: Float,
        val things: List<String>,
        val greet: List<String>, val grumble: List<String>, val thanks: List<String>,
    ) {
        fun activeAt(hour: Int) = if (from <= to) hour in from..to else hour >= from || hour <= to
    }

    class Type(
        val id: Int, val role: Role, val name: String,
        val shirt: Int, val trousers: Int, val hair: Int, val skin: Int,
        val thing: String, val height: Float,
        /** multipliers on the role's patience and tip, on the speed of their own boat */
        val patienceMul: Float, val tipMul: Float, val speedMul: Float,
    ) {
        val label get() = "${role.label}: $name"
    }

    private fun r(id: String, label: String, w: Float, from: Int, to: Int, patience: Float, rideMin: Float, rideMax: Float,
                  monument: Float, station: Float, island: Float, stop: Float, tip: Float, bases: List<Pair<String, Float>>,
                  cruiseLo: Float, cruiseHi: Float, things: List<String>, greet: List<String>, grumble: List<String>, thanks: List<String>) =
        Role(id, label, w, from, to, patience, rideMin, rideMax, floatArrayOf(monument, station, island, stop), tip, bases, cruiseLo, cruiseHi, things, greet, grumble, thanks)

    val roles: List<Role> = listOf(
        r("turista", "Turista", 18f, 8, 22, 150f, 400f, 2200f, .6f, .1f, .15f, .15f, 1.0f,
            listOf("lancia" to 3f, "barchino" to 3f, "rib" to 2f, "motoscafo" to 1f), 6f, 9f,
            listOf("macchina fotografica", "zaino", "mappa", "cappello di paglia"),
            listOf("Buongiorno! Mi porta a vedere Venezia?", "Hello! Is it far?"), listOf("Non abbiamo molta fretta, ma insomma..."), listOf("Bellissimo, grazie!", "Fantastico, thank you!")),
        r("luna_di_miele", "Coppia in luna di miele", 4f, 9, 23, 200f, 500f, 2500f, .7f, 0f, .2f, .1f, 1.4f,
            listOf("gondola" to 3f, "lancia" to 1f), 1.2f, 1.6f,
            listOf("champagne", "rose", "fotocamera"), listOf("Ci porti dove è più romantico!"), listOf("Più piano, per favore, ci stiamo godendo il panorama."), listOf("Indimenticabile!", "È stato perfetto.")),
        r("famiglia", "Famiglia con bambini", 8f, 9, 20, 110f, 300f, 1800f, .4f, .1f, .3f, .2f, .9f,
            listOf("barchino" to 3f, "topa" to 1f, "lancia" to 1f), 4f, 7f,
            listOf("passeggino", "gonfiabile", "zaino", "secchiello"), listOf("Buongiorno, siamo in quattro più la nonna!"), listOf("Piano, i bambini si spaventano!"), listOf("Grazie, ai bambini è piaciuto tanto!")),
        r("amici", "Gruppo di amici", 6f, 11, 2, 120f, 500f, 3000f, .4f, 0f, .35f, .25f, 1.0f,
            listOf("barchino" to 2f, "rib" to 3f, "lancia" to 2f), 6f, 10f,
            listOf("cassa bluetooth", "zaino", "gelati"), listOf("Ehi capitano, andiamo!"), listOf("Dai, più veloce!"), listOf("Grande! Alla prossima!")),
        r("studente", "Studente", 6f, 7, 19, 90f, 300f, 1800f, .1f, .3f, .1f, .5f, .5f,
            listOf("sandolo" to 2f, "barchino" to 2f, "passera" to 3f, "dinghy" to 1f), 3f, 6f,
            listOf("zaino", "libri", "bici pieghevole"), listOf("Ciao, sono in ritardo a lezione!"), listOf("Faccio tardi, accelera un po'."), listOf("Grazie mille!", "Sei un grande.")),
        r("pendolare", "Pendolare", 10f, 6, 20, 60f, 500f, 2500f, .1f, .6f, 0f, .3f, 1.2f,
            listOf("motoscafo" to 3f, "lancia" to 3f, "rib" to 2f), 7f, 11f,
            listOf("ventiquattrore", "giornale", "caffè d'asporto"), listOf("Buongiorno. Ferrovia, e di corsa."), listOf("Ho un treno tra poco, non ho tempo."), listOf("Perfetto, tenga il resto.")),
        r("nonna", "Nonna con la spesa", 5f, 8, 13, 200f, 200f, 1200f, .1f, .2f, 0f, .7f, .6f,
            listOf("sandolo" to 2f, "sciopon" to 2f, "passera" to 1f, "topa" to 2f), 2f, 4f,
            listOf("borsa della spesa", "carrello", "ombrello"), listOf("Buongiorno, caro. Piano, eh?"), listOf("Mi gira la testa, vai più piano!"), listOf("Dio ti benedica, figliolo.")),
        r("sposa", "Sposa con i testimoni", 2f, 10, 18, 80f, 400f, 2000f, .9f, 0f, 0f, .1f, 2.0f,
            listOf("gondola" to 2f, "motoscafo" to 2f), 1.5f, 6f,
            listOf("bouquet", "strascico", "scarpe in mano"), listOf("Siamo in ritardo di venti minuti!"), listOf("Il vestito! Non bagni il vestito!"), listOf("È stato bellissimo, grazie!")),
        r("fotografo", "Fotografo", 3f, 5, 21, 140f, 400f, 2500f, .8f, 0f, .2f, 0f, 1.1f,
            listOf("puparin" to 2f, "lancia" to 2f, "rib" to 2f), 3f, 8f,
            listOf("treppiede", "teleobiettivo", "borsa fotografica"), listOf("C'è una luce splendida, andiamo!"), listOf("Non tremi, devo fare una foto."), listOf("Ho tre scatti bellissimi, grazie.")),
        r("artista", "Artista", 3f, 9, 19, 200f, 300f, 1800f, .5f, 0f, .4f, .1f, .8f,
            listOf("sandolo" to 2f, "puparin" to 2f, "passera" to 2f), 2f, 5f,
            listOf("cavalletto", "tela", "scatola dei colori"), listOf("Mi porti dove c'è bella luce."), listOf("Con questo dondolio non riesco a disegnare."), listOf("Una giornata ispirata, grazie.")),
        r("medico", "Medico", 2f, 0, 23, 30f, 600f, 3000f, 0f, .2f, .4f, .4f, 1.3f,
            listOf("lancia" to 3f, "motoscafo" to 2f, "rib" to 2f), 9f, 14f,
            listOf("valigetta", "stetoscopio"), listOf("Presto, mi aspettano all'ospedale."), listOf("Non c'è tempo, più veloce!"), listOf("Grazie, ha salvato la giornata.")),
        r("infermiera", "Infermiera di turno", 3f, 5, 23, 50f, 500f, 2500f, 0f, 0f, .4f, .6f, .9f,
            listOf("lancia" to 2f, "barchino" to 2f), 5f, 9f,
            listOf("borsa", "termos"), listOf("Ho il turno tra poco, grazie."), listOf("Sono già in ritardo."), listOf("Grazie, buona giornata.")),
        r("prete", "Prete", 2f, 7, 19, 160f, 300f, 1500f, .5f, 0f, .4f, .1f, .8f,
            listOf("sandolo" to 2f, "topa" to 1f, "barchino" to 1f), 3f, 6f,
            listOf("breviario", "borsa nera"), listOf("Pace e bene. Mi porti a San Michele?"), listOf("Con calma, figliolo."), listOf("Che il Signore la accompagni.")),
        r("suora", "Suora", 1.5f, 7, 19, 170f, 300f, 1500f, .5f, 0f, .3f, .2f, .8f,
            listOf("sandolo" to 2f, "passera" to 2f), 2f, 5f,
            listOf("borsa di stoffa", "rosario"), listOf("Buongiorno, che Dio la benedica."), listOf("Piano, per carità."), listOf("Grazie di cuore.")),
        r("cameriere", "Cameriere", 5f, 10, 1, 70f, 200f, 1200f, .3f, .2f, 0f, .5f, .6f,
            listOf("passera" to 2f, "sandolo" to 1f, "barchino" to 2f), 3f, 7f,
            listOf("grembiule", "vassoio", "zaino"), listOf("Mi scusi, attacco tra dieci minuti."), listOf("Il capo mi uccide se faccio tardi."), listOf("Grazie, passi a trovarci!")),
        r("cuoco", "Cuoco", 3f, 5, 23, 80f, 300f, 1800f, .2f, .2f, .1f, .5f, .7f,
            listOf("barchino" to 2f, "lancia" to 1f, "topa" to 1f), 4f, 8f,
            listOf("coltelli", "casacca bianca", "cassetta del pesce"), listOf("Mercato del pesce e poi cucina, via!"), listOf("Il pesce non può aspettare."), listOf("Venga a mangiare da noi.")),
        r("pescatore", "Pescatore", 5f, 4, 16, 100f, 800f, 3500f, 0f, 0f, .6f, .4f, .7f,
            listOf("sciopon" to 2f, "sandolo" to 2f, "topa" to 2f, "caorlina" to 1f, "bragozzo" to 1f), 2f, 5f,
            listOf("canna da pesca", "reti", "cassetta"), listOf("Mi porti fuori in laguna, che il pesce non aspetta."), listOf("Con questa marea si fa fatica."), listOf("Bravo, ci vediamo in laguna.")),
        r("corriere", "Corriere con pacco", 9f, 7, 18, 40f, 300f, 2000f, .2f, .3f, 0f, .5f, .7f,
            listOf("barge" to 2f, "topa" to 2f, "lancia" to 1f), 4f, 8f,
            listOf("pacco", "carrello", "scanner"), listOf("Consegna urgente, grazie!"), listOf("Devo ancora fare trenta consegne."), listOf("Firmi qui... scherzo. Grazie!")),
        r("musicista", "Musicista", 3f, 15, 23, 130f, 300f, 1800f, .6f, 0f, 0f, .4f, 1.0f,
            listOf("barchino" to 2f, "lancia" to 1f), 4f, 8f,
            listOf("violino", "fisarmonica", "tromba", "chitarra"), listOf("Stasera suono, mi porti in fretta!"), listOf("Attento allo strumento!"), listOf("Passi stasera al concerto.")),
        r("giornalista", "Giornalista", 2f, 8, 22, 45f, 500f, 2500f, .6f, .2f, .1f, .1f, 1.0f,
            listOf("lancia" to 2f, "rib" to 2f, "motoscafo" to 1f), 7f, 11f,
            listOf("registratore", "taccuino", "macchina fotografica"), listOf("C'è una notizia, mi porti subito!"), listOf("Così arrivo dopo la concorrenza."), listOf("Ottimo lavoro, mi ha fatto scrivere il pezzo.")),
        r("guida", "Guida turistica", 3f, 9, 18, 100f, 300f, 1800f, .9f, 0f, .1f, 0f, 1.0f,
            listOf("lancia" to 2f, "caorlina" to 2f), 4f, 7f,
            listOf("ombrellino colorato", "cartellino", "megafono"), listOf("Seguite l'ombrellino, signori!"), listOf("Il gruppo è già in ritardo."), listOf("Perfetto, il gruppo era felice.")),
        r("nonno", "Nonno col cane", 4f, 8, 19, 160f, 200f, 1200f, .1f, .1f, .2f, .6f, .7f,
            listOf("sandolo" to 2f, "sciopon" to 1f, "passera" to 1f), 2f, 4f,
            listOf("cane", "bastone", "giornale"), listOf("Buongiorno, il cane viene con me."), listOf("Il cane non ama il rumore."), listOf("Grazie, giovanotto.")),
        r("crocierista", "Crocierista", 6f, 8, 18, 120f, 1000f, 3000f, .8f, .1f, .1f, 0f, 1.1f,
            listOf("lancia" to 3f, "motoscafo" to 2f), 6f, 9f,
            listOf("badge della nave", "cappellino", "macchina fotografica"), listOf("Dobbiamo essere sulla nave alle cinque!"), listOf("Il traghetto parte senza di noi."), listOf("Che giornata, grazie!")),
        r("viaggiatore", "Viaggiatore con valigia", 8f, 5, 23, 70f, 500f, 2500f, 0f, .8f, 0f, .2f, 1.1f,
            listOf("motoscafo" to 2f, "lancia" to 3f), 6f, 10f,
            listOf("valigia grande", "trolley", "zaino e cuscino da viaggio"), listOf("Stazione, per favore. Ho un treno."), listOf("Il bagaglio, attenzione al bagaglio!"), listOf("Ce l'ho fatta, grazie!")),
        r("barista", "Barista", 3f, 5, 22, 60f, 200f, 1000f, .1f, .2f, 0f, .7f, .6f,
            listOf("passera" to 2f, "barchino" to 2f), 3f, 7f,
            listOf("grembiule", "zaino", "tazzine"), listOf("Mi porti al bar, apro io."), listOf("I clienti aspettano."), listOf("Passi a prendere un caffè.")),
    )

    /** the boats each kind of person really drives in Venice (veniceboats.com, insula.it): the mototopo and the topa
     *  carry the goods, the varnished motoscafo is the taxi, residents have a barchino or a sandolo with an outboard,
     *  fishermen the sandolo and the s'ciopon, newly-weds the gondola. Overrides the role lists above for the traffic. */
    private val REAL = mapOf(
        "turista" to listOf("motoscafo" to 5f, "lancia" to 1f), "luna_di_miele" to listOf("gondola" to 3f, "motoscafo" to 2f),
        "famiglia" to listOf("motoscafo" to 2f, "barchino" to 1f), "amici" to listOf("barchino" to 3f, "lancia" to 2f, "motoscafo" to 1f),
        "studente" to listOf("sandolo" to 2f, "barchino" to 2f), "pendolare" to listOf("motoscafo" to 2f, "barchino" to 2f, "lancia" to 1f),
        "nonna" to listOf("sandolo" to 3f, "topa" to 1f), "sposa" to listOf("gondola" to 2f, "motoscafo" to 3f),
        "fotografo" to listOf("barchino" to 2f, "lancia" to 1f, "sandolo" to 1f), "artista" to listOf("sandolo" to 2f, "sciopon" to 1f),
        "medico" to listOf("lancia" to 2f, "motoscafo" to 2f), "infermiera" to listOf("barchino" to 2f, "lancia" to 1f),
        "prete" to listOf("sandolo" to 2f, "barchino" to 1f), "suora" to listOf("sandolo" to 2f),
        "cameriere" to listOf("barchino" to 2f, "sandolo" to 2f), "cuoco" to listOf("topa" to 2f, "mototopo" to 2f, "barchino" to 1f),
        "pescatore" to listOf("sandolo" to 2f, "sciopon" to 2f, "topa" to 2f), "corriere" to listOf("mototopo" to 4f, "barge" to 1f, "topa" to 1f),
        "musicista" to listOf("barchino" to 2f, "sandolo" to 1f), "giornalista" to listOf("lancia" to 2f, "motoscafo" to 2f),
        "guida" to listOf("motoscafo" to 3f, "lancia" to 1f), "nonno" to listOf("sandolo" to 2f, "sciopon" to 1f, "topa" to 1f),
        "crocierista" to listOf("motoscafo" to 4f, "lancia" to 1f), "viaggiatore" to listOf("motoscafo" to 4f), "barista" to listOf("barchino" to 2f, "sandolo" to 1f))
    fun boatsFor(role: Role): List<Pair<String, Float>> = REAL[role.id] ?: role.bases

    private val first = listOf("Giulia", "Marco", "Chiara", "Luca", "Francesca", "Paolo", "Sofia", "Matteo", "Elena", "Andrea", "Anna", "Davide",
        "Greta", "Hans", "Claire", "Pierre", "Emma", "James", "Sarah", "Michael", "Yuki", "Hiro", "Mei", "Wei", "Carlos", "Lucía",
        "Ivan", "Olga", "Fatima", "Omar", "Priya", "Raj", "Ingrid", "Lars", "Aoife", "Sean", "Zoe", "Noah", "Amélie", "Jan")
    private val last = listOf("Rossi", "Bianchi", "Zanon", "Ferro", "Vianello", "Boscolo", "Scarpa", "Dal Pozzo", "Mazzucato", "Tagliapietra",
        "Schmidt", "Weber", "Dubois", "Martin", "Smith", "Taylor", "Brown", "Anderson", "Tanaka", "Sato", "Chen", "Li", "García",
        "Fernández", "Petrov", "Sokolova", "Haddad", "Khan", "Sharma", "Patel", "Johansson", "Nilsen", "Murphy", "Walsh", "Cohen",
        "Silva", "Costa", "Novak", "Kowalski", "Moretti")
    private val shirts = intArrayOf(0xd9d4c8, 0x2b4a7a, 0xa02a2a, 0x3d6b4a, 0xe3c34a, 0x6a3d7a, 0x1f1f24, 0xf2f2f0, 0xc9733a, 0x4aa3a8, 0x8a8f94, 0xb04a74)
    private val trousers = intArrayOf(0x1d2433, 0x3a3a3c, 0x5a4a3a, 0xb9a98a, 0x24354f, 0x111114, 0x6b6f73, 0x7a3f2a)
    private val hairs = intArrayOf(0x16120e, 0x3b2a1c, 0x6a4a2a, 0xa8832e, 0xc9c9c4, 0x7a2a1a)
    private val skins = intArrayOf(0xf1c9a5, 0xe0a97c, 0xc68a5e, 0x8d5a3b, 0x5c3a28)

    /** the 250 types: 10 individuals of each role, always the same ones */
    val types: List<Type> = run {
        val out = ArrayList<Type>()
        for ((ri, role) in roles.withIndex()) for (k in 0 until 10) {
            val rnd = Random(ri * 1000L + k * 7L + 11L)
            val name = first[(ri * 7 + k * 13 + rnd.nextInt(5)) % first.size] + " " + last[(ri * 11 + k * 17 + rnd.nextInt(7)) % last.size]
            out.add(Type(
                out.size, role, name,
                shirts[rnd.nextInt(shirts.size)], trousers[rnd.nextInt(trousers.size)], hairs[rnd.nextInt(hairs.size)], skins[rnd.nextInt(skins.size)],
                role.things[(k + rnd.nextInt(3)) % role.things.size], 1.55f + rnd.nextFloat() * 0.4f,
                0.7f + rnd.nextFloat() * 0.7f, 0.7f + rnd.nextFloat() * 0.8f, 0.85f + rnd.nextFloat() * 0.3f))
        }
        out
    }

    val byRole: Map<String, List<Type>> = types.groupBy { it.role.id }

    /** a random type that is about at `hour`, by role weight (a role that is off duty counts a tenth) */
    fun pick(hour: Int, rnd: Random): Type {
        var tot = 0f
        for (ro in roles) tot += ro.weight * (if (ro.activeAt(hour)) 1f else 0.1f)
        var x = rnd.nextFloat() * tot
        var role = roles.last()
        for (ro in roles) { val w = ro.weight * (if (ro.activeAt(hour)) 1f else 0.1f); if (x < w) { role = ro; break }; x -= w }
        val list = byRole[role.id]!!
        return list[rnd.nextInt(list.size)]
    }
}
