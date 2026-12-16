// Who gets into the taxi and what they say. An archetype is a kind of fare: who is in the group (an old lady with her
// shopping cart, a family with a pram, a businesswoman late for a meeting...), when they are about, where they want to
// go, how much of a hurry they are in, how rich and how touchy. Every line is built from an opening, the archetype's
// own sentence and a closing, with the destination put in, so the same people almost never say the same thing twice.
// Pure Kotlin (core/ is compiled on the JVM by the baker): no Android here.
package com.blazebaal.venice.core

import java.util.Random

object TaxiTalk {
    enum class Kind { ADULT, ELDER, CHILD, BABY }
    /** what a member of the group carries or pushes */
    enum class Carry { NONE, CART, STROLLER, BAG, CAMERA, SUITCASE }
    class Spec(val kind: Kind, val female: Boolean, val carry: Carry = Carry.NONE)

    class Arch(
        val id: String, val label: String, val weight: Float, val from: Int, val to: Int,
        /** who is in the group */
        val group: (Random) -> List<Spec>,
        /** straight-line metres wanted, weights of NpcCatalog.DEST_* (monument, station, island, stop) */
        val rideMin: Float, val rideMax: Float, val dest: FloatArray,
        /** 1 = a normal ride; under 1 they want it done faster (the time they allow is this x the ideal one) */
        val patience: Float,
        /** how well off they are: scales the fare (about 0.8 .. 1.6) and the tip */
        val rich: Float,
        /** how much a knock upsets them (1 normal) */
        val touchy: Float,
        /** a tourist who stops at the edge of the boat to take photos before getting in */
        val photos: Boolean,
        val ask: List<String>, val chatter: List<String>, val fast: List<String>, val slow: List<String>, val bump: List<String>,
        val happy: List<String>, val upset: List<String>,
        val pays: List<String>,
    ) { fun activeAt(h: Int) = if (from <= to) h in from..to else h >= from || h <= to }

    private fun adult(f: Boolean, c: Carry = Carry.NONE) = Spec(Kind.ADULT, f, c)

    val arches: List<Arch> get() = all
    private val all: List<Arch> by lazy { base.map { a -> val m = TaxiTalkMore.byId[a.id] ?: TaxiTalkMore.More()
        Arch(a.id, a.label, a.weight, a.from, a.to, a.group, a.rideMin, a.rideMax, a.dest, a.patience, a.rich, a.touchy, a.photos,
            a.ask + m.ask, toDriver[a.id] ?: toDriver.getValue("residente"), a.fast + m.fast, a.slow + m.slow, a.bump + m.bump, a.happy + m.happy, a.upset + m.upset, a.pays) } }
    private val base: List<Arch> = listOf(
        Arch("nonna", "Signora anziana col carrello", 9f, 7, 13, { r -> listOf(Spec(Kind.ELDER, true, Carry.CART)) },
            250f, 900f, floatArrayOf(0.2f, 0f, 0f, 1f), 1.6f, 0.9f, 1.3f, false,
            listOf("Buongiorno giovanotto, mi porta a {d}? Ho il carretto pieno.", "Oh, finalmente un taxi! Mi porta a {d}, per favore?", "Mi dia una mano col carrello, grazie. Si va a {d}."),
            listOf("Una volta qui era tutta un'altra Venezia.", "Piano, piano, che ho le uova nel carrello.", "Mio marito, buonanima, faceva il barcaiolo."),
            listOf("Non corra, che mi viene il mal di mare!"), listOf("Va bene, non ho fretta, io."),
            listOf("Ahi! Le mie uova!", "Santo cielo, che botta!"),
            listOf("Bravo, ragazzo. Tenga, per il caffè.", "Gentile, molto gentile."), listOf("Ai miei tempi si guidava meglio."),
            listOf("contanti, in monete", "contanti, banconota piccola", "contanti, con precisione")),
        Arch("famiglia", "Famiglia col passeggino", 10f, 9, 19, { r -> listOf(adult(false), adult(true, Carry.STROLLER), Spec(Kind.BABY, r.nextBoolean())) },
            400f, 2200f, floatArrayOf(0.2f, 0.3f, 0.2f, 0.3f), 1.3f, 1.0f, 1.4f, false,
            listOf("Ci porta all'hotel, quello vicino a {d}?", "Buongiorno! Andiamo verso {d}, il bimbo è stanco.", "Salve, ci porta a {d}? Con calma, c'è il piccolo."),
            listOf("Guarda amore, che bella la laguna!", "Shh, si sta addormentando.", "Quanto manca? Abbiamo la prenotazione per pranzo."),
            listOf("Più piano per favore, c'è il bambino!"), listOf("Ci metteremo molto? Il piccolo ha fame."),
            listOf("Attento! C'è il bambino!", "Ma cosa fa?!"),
            listOf("Grazie mille, è stato bellissimo!", "Ottimo servizio, grazie!"), listOf("Con un neonato a bordo, che spavento."),
            listOf("carta di credito", "Apple Pay", "contanti, banconota da 50")),
        Arch("lavoro", "Signora in ritardo", 8f, 8, 18, { r -> listOf(adult(true, Carry.BAG)) },
            600f, 2500f, floatArrayOf(0.1f, 0.5f, 0.0f, 0.4f), 0.7f, 1.5f, 0.8f, false,
            listOf("Mi porti a {d}, in fretta. Ho una riunione.", "{d}, e più veloce che può, per favore.", "Sono in ritardo: {d}. Faccia come se fosse un'emergenza."),
            listOf("Mi scusi, devo rispondere a una chiamata.", "Se arrivo tardi salta tutto.", "Ma è sempre così lento il traffico d'acqua?"),
            listOf("Perfetto, così, continui!"), listOf("Non può andare più veloce? Ho una riunione!", "Ho davvero poco tempo..."),
            listOf("Ma guarda dove va!", "Il mio telefono!"),
            listOf("Arrivata in tempo, ottimo. Tenga pure il resto.", "Efficiente. Grazie."), listOf("Sono arrivata tardi per colpa sua."),
            listOf("carta aziendale", "contactless", "Apple Pay")),
        Arch("turista_foto", "Turista fotografo", 9f, 8, 20, { r -> listOf(adult(r.nextBoolean(), Carry.CAMERA)) },
            700f, 2600f, floatArrayOf(0.6f, 0.05f, 0.25f, 0.1f), 1.5f, 1.2f, 0.9f, true,
            listOf("Hello! Take me to {d}, please? I want to see everything.", "Buongiorno! {d}, per favore. Posso fare qualche foto?", "To {d}, yes? Slowly, for the pictures!"),
            listOf("Amazing! Venice is so beautiful!", "Can you stop here a second? One photo!", "Bellissimo, bellissimo!"),
            listOf("Wow, fast! I like it."), listOf("No problem, I enjoy the view."),
            listOf("Oh my god!", "Careful, my camera!"),
            listOf("Fantastic, thank you! Five stars!", "Grazie mille, bellissimo giro!"), listOf("A bit rough, no?"),
            listOf("contanti, euro", "carta di credito", "dollari... forse accetta?")),
        Arch("coppia", "Coppia in luna di miele", 5f, 10, 23, { r -> listOf(adult(false), adult(true)) },
            600f, 2400f, floatArrayOf(0.5f, 0.0f, 0.3f, 0.2f), 1.6f, 1.5f, 1.1f, false,
            listOf("Ci porti dove è più romantico, per esempio {d}.", "Buonasera! {d}, e con calma, siamo in viaggio di nozze.", "Salve! Vorremmo andare a {d}."),
            listOf("Ti ricordi il primo bacio sull'acqua?", "Che luci, amore!", "Facciamo un selfie!"),
            listOf("Più piano, ci stiamo godendo il panorama."), listOf("Non abbiamo fretta, anzi."),
            listOf("Ehi! Piano!", "Ma che succede?"),
            listOf("Indimenticabile! Questa è per lei.", "Perfetto, grazie!"), listOf("Non proprio romantico..."),
            listOf("carta di credito", "Apple Pay", "contanti, banconota da 100")),
        Arch("amici", "Gruppo di amici", 7f, 14, 23, { r -> List(2 + r.nextInt(2)) { adult(r.nextBoolean()) } },
            500f, 2300f, floatArrayOf(0.3f, 0.1f, 0.2f, 0.4f), 1.0f, 1.0f, 0.8f, false,
            listOf("Oh, ci porta a {d}? Siamo in ritardo per la cena!", "A {d}, capo! E facci vedere cosa sa fare.", "{d}, grazie! Quanto costa fino a lì?"),
            listOf("Ahaha, ti ricordi ieri sera?", "Vai più veloce, dai!", "Ragazzi, foto di gruppo!"),
            listOf("Daiii, così si fa!", "Spingi, spingi!"), listOf("Eh, ma si va a passo d'uomo."),
            listOf("Ehi!! Ahahah, quasi!", "Ma va piano!"),
            listOf("Grande! Tenga, birra pagata.", "Ottimo giro, ragazzi!"), listOf("Eh, bel viaggio... mah."),
            listOf("Satispay, dividiamo", "contanti, facciamo alla romana", "carta, la paga uno solo")),
        Arch("studente", "Studente", 6f, 8, 22, { r -> listOf(adult(r.nextBoolean(), Carry.BAG)) },
            300f, 1500f, floatArrayOf(0.1f, 0.3f, 0.0f, 0.6f), 1.0f, 0.8f, 0.7f, false,
            listOf("Salve, mi porta a {d}? Ho lezione.", "Posso andare a {d}? Non ho molto budget...", "{d}, grazie. Sono un po' in ritardo."),
            listOf("Mi sa che mi hanno cambiato l'aula.", "Che bello arrivare così all'università, eh.", "Ho l'esame domani, ansia."),
            listOf("Oh, bene, cosi arrivo prima."), listOf("Sono un po' in ritardo, ma tranquillo."),
            listOf("Uh!", "Occhio!"),
            listOf("Grazie! Più di così non posso, scusi.", "Ottimo, grazie mille."), listOf("Un po' sballottato, eh."),
            listOf("carta prepagata", "Satispay", "contanti, spiccioli")),
        Arch("signora", "Signora elegante", 6f, 10, 22, { r -> listOf(adult(true, Carry.BAG)) },
            600f, 2300f, floatArrayOf(0.4f, 0.1f, 0.1f, 0.4f), 0.9f, 1.6f, 1.2f, false,
            listOf("Mi porti a {d}, per favore, con garbo.", "{d}. E faccia attenzione al mio cappotto.", "Buonasera, {d}. Non c'è tempo da perdere ma niente scossoni."),
            listOf("Venezia d'inverno, un incanto.", "Mi tenga informata se c'è traffico.", "Ha mai portato qualcuno di famoso?"),
            listOf("Va bene così."), listOf("Un po' più svelta, se non le dispiace."),
            listOf("Santo cielo, il mio cappotto!", "Ma insomma!"),
            listOf("Gentilissimo. Tenga, con piacere.", "Molto professionale, grazie."), listOf("Non è stata una bella corsa."),
            listOf("carta di credito", "contanti, banconota da 50", "Apple Pay")),
        Arch("residente", "Veneziano di ritorno", 12f, 6, 22, { r -> listOf(adult(r.nextBoolean(), if (r.nextFloat() < 0.4f) Carry.BAG else Carry.NONE)) },
            250f, 1400f, floatArrayOf(0.1f, 0.2f, 0.1f, 0.6f), 1.1f, 0.9f, 0.9f, false,
            listOf("Eh, ciao. A {d}, grazie.", "Mi porti a {d}, vengo dal mercato.", "{d}, per piacere."),
            listOf("Con tutti sti turisti non si cammina più.", "Ancora acqua alta stanotte, dicono.", "Ci vuole un taxi, i vaporetti sono pieni."),
            listOf("Così si va!"), listOf("Eh, con calma anche, va bene."),
            listOf("Eh, bel colpo!", "Ma insomma!"),
            listOf("Bravo. Tieni, per l'acqua.", "Grazie, tutto a posto."), listOf("Bah, mi aspettavo meglio."),
            listOf("contanti, al volo", "contanti, banconota da 10", "carta")),
        Arch("pellegrini", "Padre e figlia", 4f, 9, 18, { r -> listOf(adult(false), Spec(Kind.CHILD, true)) },
            400f, 1800f, floatArrayOf(0.5f, 0.1f, 0.3f, 0.1f), 1.3f, 1.0f, 1.3f, false,
            listOf("Buongiorno, mi porta a {d}? C'è mia figlia con me.", "Ci porti a {d}, grazie. La piccola vuole vedere le barche."),
            listOf("Papà, guarda il leone!", "Ci sono i gabbiani, papà!", "Posso guidare io?"),
            listOf("Che velocità! Ahahah!"), listOf("Manca tanto? La piccola è stanca."),
            listOf("Papààà!", "Fai piano!"),
            listOf("Grazie, la piccola si è divertita tantissimo!", "Ottimo, ecco la mancia."), listOf("Mia figlia si è spaventata."),
            listOf("contanti, banconota da 20", "carta di credito")),
        Arch("anziano", "Coppia di anziani", 5f, 9, 17, { r -> listOf(Spec(Kind.ELDER, false), Spec(Kind.ELDER, true)) },
            300f, 1500f, floatArrayOf(0.3f, 0.1f, 0.0f, 0.6f), 1.8f, 0.9f, 1.4f, false,
            listOf("Buongiorno, ci porta a {d}? Con calma, per favore.", "Giovanotto, {d}. Non corra, abbiamo una certa età."),
            listOf("Ti ricordi quando venivamo qui da giovani?", "Che bella giornata.", "Mi tenga d'occhio la borsa."),
            listOf("Piano! Piano!"), listOf("Non abbiamo fretta, ragazzo."),
            listOf("Oddio!", "Mi si ferma il cuore!"),
            listOf("Grazie caro, è stato un piacere.", "Che bravo ragazzo."), listOf("Ci ha fatto prendere un colpo."),
            listOf("contanti, tutte monete", "contanti, banconota da 20")),
    )

    /** What they say during the ride: only now and then, and only to you, the driver - never to each other. Short
     *  things a real fare says to a taxi driver on the way, nothing that needs an answer. */
    private val toDriver: Map<String, List<String>> = mapOf(
        "nonna" to listOf("Grazie, sa, con il carrello non ce la facevo più.", "Che bella giornata, oggi.", "Lei è proprio gentile.", "Si sta bene in barca, eh."),
        "famiglia" to listOf("Grazie, con il passeggino era un'impresa.", "Che bella vista da qui!", "Il piccolo si è calmato, guardi.", "Perfetto, così arriviamo in tempo."),
        "lavoro" to listOf("Ottimo, così ce la faccio.", "Grazie, mi ha salvato la giornata.", "Va benissimo questo passo."),
        "turista_foto" to listOf("Ah, grazie!", "Guarda che bello!", "Perfetto per la foto!", "Wow... che vista!", "Grazie, è bellissimo da qui."),
        "coppia" to listOf("Grazie, è bellissimo.", "Che vista, complimenti per il giro!", "Perfetto per una foto insieme!"),
        "amici" to listOf("Grande, capo!", "Che figata il taxi!", "Questa sì che è Venezia!", "Bella vista da qui, eh!"),
        "studente" to listOf("Grazie, mi salva.", "Che lusso, oggi.", "Bella vista, almeno."),
        "signora" to listOf("Molto bene, grazie.", "Un incanto, Venezia dall'acqua.", "Guida con garbo, lei."),
        "residente" to listOf("Grazie, va bene così.", "Bella giornata, almeno.", "Meglio del vaporetto, eh."),
        "pellegrini" to listOf("Grazie, le piacciono tanto le barche.", "Guarda che bello, eh?", "Grazie, ci voleva."),
        "anziano" to listOf("Grazie, ragazzo.", "Che bella giornata.", "Si va benissimo così."),
    )

    private val openers = listOf("Buongiorno!", "Salve.", "Ciao!", "Eccomi.", "Ehi, finalmente.", "")
    private val partings = listOf("", "", "Grazie.", "Perfetto.")

    /** the weighted pick, by the hour */
    fun pick(hour: Int, rnd: Random): Arch {
        val c = arches.filter { it.activeAt(hour) }.ifEmpty { arches }
        var tot = 0f; for (a in c) tot += a.weight
        var r = rnd.nextFloat() * tot
        for (a in c) { if (r < a.weight) return a; r -= a.weight }
        return c.last()
    }

    fun line(l: List<String>, rnd: Random, dest: String = ""): String = l[rnd.nextInt(l.size)].replace("{d}", dest)
    fun ask(a: Arch, rnd: Random, dest: String): String {
        val body = line(a.ask, rnd, dest)
        val o = openers[rnd.nextInt(openers.size)]
        // a normal opener only goes in front of a line that doesn't already greet
        return if (o.isEmpty() || body.startsWith("Buon") || body.startsWith("Hello") || body.startsWith("Salv") || body.startsWith("Oh") || body.startsWith("Eh")) body else "$o $body"
    }
    fun closing(rnd: Random) = partings[rnd.nextInt(partings.size)]
}
