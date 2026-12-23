// The four people of the control room: who they are, how they talk, what they remember of you. tools/audio/police_voices.py reads the
// lines from here and has each spoken in its own voice. Pure data and a little logic.
package com.blazebaal.venice.core

class PoliceDesk(val name: String, val first: String, val again: List<String>, /** last time together went well, or badly */ val afterGood: String, val afterBad: String, val good: List<String>, val bad: List<String>, val quiet: List<String>, val end: String) {
    /** [shifts]: how many you have done with them; [last]: how the last one ended, -1 badly .. 1 well */
    fun hello(shifts: Int, last: Int, r: java.util.Random) = if (shifts == 0) first else if (last > 0 && r.nextFloat() < 0.55f) afterGood else if (last < 0 && r.nextFloat() < 0.55f) afterBad else again[r.nextInt(again.size)]
    companion object {
        val ALL = listOf(
            PoliceDesk("Marta", "Buonasera pattuglia uno, qui Marta. Stasera ci sono io.",
                listOf("Ciao pattuglia uno, sono ancora Marta. Bentornati.", "Pattuglia uno, Marta. Vi stavo aspettando.", "Eccovi, finalmente due facce amiche. Sono Marta."),
                "Sono Marta. L'altra volta siete stati bravissimi, vediamo di ripeterci.", "Sono Marta. L'altra volta è andata storta, capita. Stasera ci rifacciamo.",
                listOf("Bel lavoro ragazzi. Il caffè lo offro io.", "Bravi. Adesso respirate un attimo.", "Lo sapevo che ce la facevate."), listOf("Oggi va così. Vi voglio interi, mi raccomando.", "Pazienza. L'importante è che state bene."),
                listOf("Tutto tranquillo da voi?", "Qui il telefono tace. Godetevi il giro."), "Fine turno. Buon riposo, ci sentiamo presto."),
            PoliceDesk("Giulia", "Pattuglia uno, centrale operativa. Qui Giulia, vi seguo io.",
                listOf("Pattuglia uno, di nuovo Giulia. Si ricomincia.", "Pattuglia uno, Giulia. Vi ho sullo schermo.", "Centrale operativa, Giulia. Canale libero, vi ascolto."),
                "Qui Giulia. L'ultimo rapporto era perfetto, continuiamo così.", "Qui Giulia. L'ultimo rapporto non mi è piaciuto. Stasera facciamo meglio.",
                listOf("Ottimo. Lo metto subito a rapporto.", "Pulito e veloce. Complimenti.", "Perfetto, intervento chiuso."), listOf("Ricevuto. Capita, passiamo oltre.", "Ricevuto. Lo segno, poi ne parliamo."),
                listOf("Nessuna chiamata in coda. Proseguite il pattugliamento.", "Rete tranquilla, per ora."), "Turno chiuso. Grazie, è stato un bel lavoro."),
            PoliceDesk("Sandro", "Uno, qui Sandro dalla centrale. Pronti?",
                listOf("Eccovi! Sandro in centrale. Come l'altra volta, ma meglio.", "Uno, sono Sandro! Ho il caffè e il telefono, sono a posto.", "Ciao ragazzi, Sandro. Dai che stasera ci divertiamo."),
                "Sandro! Oh, l'altra volta che spettacolo, ne parlano ancora tutti.", "Sandro. L'altra volta ci hanno fregati, eh. Stasera no.",
                listOf("Grandissimi! Questa la racconto a tutti.", "Ma siete dei fenomeni!", "Eh, quando ci siete voi si lavora bene."), listOf("Eh vabbè. La prossima li prendiamo.", "Dai, su, non ci pensate."),
                listOf("Oh, ma stasera dormono tutti?", "Se passate da un bar aperto, pensate a me."), "Io stacco, staccate anche voi. Buonanotte!"),
            PoliceDesk("Nicola", "Pattuglia uno, centrale. Sono Nicola. Occhi aperti, stasera.",
                listOf("Nicola in centrale. Bentornati, uno.", "Uno, Nicola. Si parte.", "Centrale, Nicola. Notte lunga, stanotte."),
                "Nicola. L'altra volta avete lavorato bene. Non montatevi la testa.", "Nicola. L'altra volta è andata male. Succede anche ai migliori.",
                listOf("Ricevuto. Ben fatto, davvero.", "Bene. Avanti così.", "In trent'anni ne ho visti pochi così."), listOf("Copiato. Meglio così che farsi male.", "Copiato. Domani è un altro giorno."),
                listOf("Troppo silenzio. Non mi piace.", "Tutto fermo. Restate svegli."), "Fine servizio. State attenti a rientrare."))
    }
}
