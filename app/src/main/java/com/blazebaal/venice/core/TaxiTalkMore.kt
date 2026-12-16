// More lines for the taxi's fares (core/TaxiTalk): per archetype, added to its own lists, plus a pool of Venetian
// small talk anyone may say. Pure Kotlin. {d} = the destination.
package com.blazebaal.venice.core

object TaxiTalkMore {
    class More(val ask: List<String> = emptyList(), val chatter: List<String> = emptyList(), val fast: List<String> = emptyList(),
               val slow: List<String> = emptyList(), val bump: List<String> = emptyList(), val happy: List<String> = emptyList(),
               val upset: List<String> = emptyList())

    /** anyone may say these while riding */
    val common = listOf(
        "Ma lei lo fa da tanto questo lavoro?", "Che silenzio, l'acqua, rispetto alla terraferma.", "Guardi che riflessi sui palazzi.",
        "Ho letto che il MOSE ha alzato le paratoie anche ieri.", "Lei abita qui in città?", "Che freddo, quest'umidità entra nelle ossa.",
        "Quanti ponti ci sono a Venezia, lo sa?", "Mi hanno detto che i gabbiani rubano i panini.", "Bella barca, è sua?",
        "Le gondole vanno sempre a destra o a sinistra?", "Stasera c'è nebbia, dicono.", "Il campanile si vede da ovunque.",
        "Mi piace l'odore di salso.", "Che pace, qui nei rii.", "Guardi, un vaporetto pieno zeppo.",
        "Chissà quanto costa vivere qui.", "Le barche hanno anche le targhe, vero?", "Ma la sera ci si perde, nelle calli?",
        "Mi consiglia un bacaro per stasera?", "Questo motore fa un bel rumore.",
    )

    val byId: Map<String, More> = mapOf(
        "nonna" to More(
            ask = listOf("Ciao caro, mi porti a {d}? Il mio ginocchio non ce la fa più.", "{d}, figliolo. E mi aiuti col carrello, che pesa.", "Mi lasci a {d}, che devo andare in farmacia."),
            chatter = listOf("Il pesce oggi costava un occhio.", "Mia nipote vive a Mestre, non viene mai.", "Una volta il latte arrivava in barca.", "Le calli sono piene di valigie con le ruote.", "Ho fatto il ragù per tutta la settimana.", "Lo sa che ho novant'anni? Non li dimostro, eh."),
            fast = listOf("Madonna santa, piano!", "Le mie arance rotolano!"), slow = listOf("Con calma, va benissimo così."),
            bump = listOf("Oh, il mio carrello!", "Gesù, Giuseppe e Maria!"),
            happy = listOf("Che caro ragazzo, le do un dolcetto.", "Lei sì che guida come una volta."), upset = listOf("Mi ha fatto ballare tutta la spesa.")),
        "famiglia" to More(
            ask = listOf("A {d}, grazie! Il passeggino entra, vero?", "Salve, {d}. Siamo stanchi morti, ma felici.", "Ci porta a {d}? Abbiamo camminato tutto il giorno."),
            chatter = listOf("Amore, hai preso il ciuccio?", "Domani andiamo a Murano a vedere il vetro.", "Il piccolo ha dormito tutto il viaggio in treno.", "Guarda, la barca dei pompieri!", "Abbiamo mangiato il gelato più buono del mondo.", "Ci hanno detto di vedere il Ponte dei Sospiri."),
            fast = listOf("Piano, per favore, si è appena addormentato."), slow = listOf("Va bene così, il bimbo dorme."),
            bump = listOf("Ha pianto! Ma cosa fa?", "Il passeggino!"),
            happy = listOf("Il bimbo rideva tutto il tempo, grazie!", "Lo diremo a tutti, che bravo!"), upset = listOf("Il piccolo adesso piange, grazie tante.")),
        "lavoro" to More(
            ask = listOf("{d}. Ho dieci minuti, ce la facciamo?", "Buongiorno, {d}, la prego. Il cliente mi aspetta.", "Mi porti a {d} e mi dica quanto ci vuole."),
            chatter = listOf("Sì, sì, arrivo, sono in taxi.", "Mandami le slide via mail.", "Mi sposti la call di un quarto d'ora.", "Ho dormito quattro ore.", "Questa città è bellissima ma lentissima.", "Mi fa la ricevuta, vero?"),
            fast = listOf("Così mi piace!", "Ottimo, ci siamo quasi."), slow = listOf("La riunione è già iniziata...", "Guardi che pago anche l'urgenza."),
            bump = listOf("Il caffè sulla camicia!", "Ma è impazzito?"),
            happy = listOf("Ce l'ho fatta. Lei è un mito.", "Le lascio il mio biglietto da visita."), upset = listOf("Recensione negativa in arrivo.")),
        "turista_foto" to More(
            ask = listOf("Hi! {d}, please, with the most beautiful views.", "Bonjour! {d}, s'il vous plaît.", "Guten Tag! {d}, bitte. Langsam, für Fotos."),
            chatter = listOf("Is that the famous bridge?", "This light is perfect for my photos.", "My Instagram will explode!", "Che cosa è quel palazzo?", "So many boats, like a water city!", "Can I sit on the back for a video?"),
            fast = listOf("Woohoo! Like a movie!", "Speedboat in Venice, yes!"), slow = listOf("Perfect speed for pictures."),
            bump = listOf("My lens!", "Whoa, what was that?"),
            happy = listOf("Best taxi in Venice, I'll tag you!", "Grazie! Wonderful ride!"), upset = listOf("My photos are all blurry.")),
        "coppia" to More(
            ask = listOf("Ci porti a {d}, vorremmo vedere il tramonto.", "{d}, per favore. È il nostro anniversario.", "Buonasera, {d}. Ci faccia passare dai canali più belli."),
            chatter = listOf("Mi sposeresti di nuovo, qui?", "Ricordati di comprare le maschere.", "Questa è la vacanza più bella della mia vita.", "Guarda, una gondola con la serenata!", "Stasera cena a lume di candela.", "Ti amo più di Venezia."),
            fast = listOf("Tienimi la mano!"), slow = listOf("Che bello andare piano, guarda le luci."),
            bump = listOf("Il mio vestito!", "Rovinato il momento..."),
            happy = listOf("Lo ricorderemo per sempre, grazie.", "Ci ha regalato un ricordo stupendo."), upset = listOf("Abbiamo litigato per colpa delle onde.")),
        "amici" to More(
            ask = listOf("Capo, a {d}! E metti un po' di musica.", "{d}! Chi arriva ultimo paga lo spritz.", "Ci porti a {d}? C'è una festa."),
            chatter = listOf("Spritz o ombra de vin?", "Chi ha il caricabatterie?", "Stasera si fa tardi, eh.", "Facciamo una diretta dal taxi!", "Ma quanto costa un taxi qui, mamma mia.", "Il prossimo anno torniamo per il Carnevale."),
            fast = listOf("Velocità massima!", "Siamo in un film d'azione!"), slow = listOf("Dai, che si chiude il bacaro!"),
            bump = listOf("Ahah, botta!", "Ho rovesciato la birra!"),
            happy = listOf("Sei un grande, questa è per te!", "Il miglior taxista di Venezia!"), upset = listOf("Era meglio a piedi, va'.")),
        "studente" to More(
            ask = listOf("{d}, grazie. Pago io il taxi, per una volta.", "A {d}, che ho l'esame orale.", "Mi porta a {d}? Ho perso l'ultimo vaporetto."),
            chatter = listOf("Il professore è severissimo.", "Divido la casa con quattro coinquilini.", "Ca' Foscari è bellissima, ma le aule sono fredde.", "Stasera spritz in campo Santa Margherita.", "Ho la tesi da consegnare.", "Mi mancano tre esami alla laurea."),
            fast = listOf("Oh, che spettacolo!"), slow = listOf("Tranquillo, il prof è sempre in ritardo."),
            bump = listOf("Il portatile!", "Ahi!"),
            happy = listOf("Grazie, mi ha salvato la giornata!", "Super, la consiglio ai miei amici."), upset = listOf("Arrivo all'esame già stressato.")),
        "signora" to More(
            ask = listOf("Buonasera. {d}, e tenga il motore basso.", "Mi conduca a {d}, prego.", "{d}, ho un invito a cena."),
            chatter = listOf("Questo cappotto è di sartoria, faccia attenzione.", "Il Teatro La Fenice stasera è tutto esaurito.", "Conosce il conte che abita qui?", "Le perle sono di mia nonna.", "Una volta si arrivava a Venezia solo in nave.", "Preferisco i taxi ai vaporetti, c'è troppa gente."),
            fast = listOf("Non sono un pacco postale!"), slow = listOf("Così va bene, con eleganza."),
            bump = listOf("Che maleducazione!", "Le mie scarpe!"),
            happy = listOf("Un vero gentiluomo dell'acqua.", "Le farò avere la mia stima."), upset = listOf("Mai più con lei.")),
        "residente" to More(
            ask = listOf("Ciò, {d}. Fa' presto che ho la pasta sul fuoco.", "Portime a {d}, grazie.", "A {d}, che oggi el vaporeto xe in sciopero."),
            chatter = listOf("Sti turisti fermi in mezo ai ponti, mamma mia.", "Mio cugino ha la barca qui vicino.", "Hai visto l'acqua alta dell'altro giorno?", "Una volta qui c'erano più botteghe.", "Stasera partita in TV, e chi se la perde.", "Il pane migliore è a Cannaregio, fidati."),
            fast = listOf("Bravo, vai!"), slow = listOf("Tanto non ho fretta, son in pension."),
            bump = listOf("Ostrega!", "Ma va' là!"),
            happy = listOf("Bravo fio, tien el resto.", "Se vedemo, ciao!"), upset = listOf("Ghe vol più manico, eh.")),
        "pellegrini" to More(
            ask = listOf("Ciao! Mi porti a {d}? Il mio papà dice che è bellissimo.", "{d}, grazie. Le prometto che la piccola sta seduta."),
            chatter = listOf("Papà, possiamo comprare un leoncino di peluche?", "Perché le case non affondano?", "Io da grande faccio il taxista!", "Guarda quanti piccioni!", "Il mare qui è verde, papà.", "Possiamo tornare domani?"),
            fast = listOf("Ancora, ancora!"), slow = listOf("Arriviamo presto?"),
            bump = listOf("Ahia, mi sono fatta male!", "Ho avuto paura!"),
            happy = listOf("È stato il giorno più bello!", "Grazie signor taxista!"), upset = listOf("Un po' troppi scossoni...")),
        "anziano" to More(
            ask = listOf("Ci porti a {d}, figliolo, con delicatezza.", "Buongiorno. A {d}, abbiamo il dottore."),
            chatter = listOf("Cinquant'anni di matrimonio, sa?", "Ci siamo conosciuti proprio su un vaporetto.", "Venezia è cambiata, ma resta la più bella.", "Hai preso le medicine, cara?", "Nostro figlio vive in America.", "Una volta andavamo a ballare al Lido."),
            fast = listOf("Rallenti, per carità!"), slow = listOf("Bravo, così si guida."),
            bump = listOf("La mia schiena!", "Oh santo cielo!"),
            happy = listOf("Lei è un ragazzo d'oro.", "Torneremo a chiamarla."), upset = listOf("Ci siamo spaventati moltissimo.")),
    )
}
